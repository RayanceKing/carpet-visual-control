package com.cvc.client.fakeplayer;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import com.cvc.client.CvcClient;

/**
 * 假人名字存储与指令封装：
 * - 上线/离线/动作走 Carpet 的 /player 指令
 * - 在保存位置上线 / 保存假人状态走 carpet-org-addition 的 /playerManager 指令
 * - 支持服务器假人前缀（如 carpet-ams-addition 的 fancyFakePlayerName，bot_xxx）：界面里显示/填写的是基础名，
 *   发指令时自动拼接为完整假人名；上线指令仍发基础名（服务器自己会加前缀）
 */
public final class FakePlayerStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("cvc");
	private static final Path LEGACY_FILE = CONFIG_DIR.resolve("fake_players.json");
	private static final Path SCOPED_DIR = CONFIG_DIR.resolve("fake_players");

	/** 持久化数据：已知假人基础名列表 + 服务器假人前缀 + 上次关闭界面的页面 */
	private static final class Data {
		List<String> names = new ArrayList<>();
		List<String> favorites = new ArrayList<>();
		String prefix = "";
		String lastPage = "main";
		String lastSelected = "";
	}

	private static Data data = new Data();
	private static boolean loaded = false;
	private static String activeKey = null;
	private static Path activeFile = null;

	/** 查询服务器假人列表（/playerManager list all）时的消息捕获状态 */
	private static long captureUntil = 0L;
	private static final Set<String> executedPageCommands = new HashSet<>();
	private static final int MAX_PAGE_FOLLOW = 50;

	/** 服务器假人背包指令（carpet-org-addition 的 /player <名> inventory）状态：0 未知，1 可用，2 未生效 */
	private static volatile int backpackRuleState = 0;
	private static long backpackCheckUntil = 0L;
	private static volatile String backpackReply = "";

	private FakePlayerStore() {
	}

	/** 供其它客户端缓存使用的当前服务器/存档标识 */
	public static String getContextKey() {
		return resolveContextKey();
	}

	/** 当前服务器/存档的标识：多人按服务器地址，单人按存档目录名，避免不同服务器或存档的假人数据互相串 */
	private static String resolveContextKey() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			return null;
		}
		String raw = null;
		try {
			if (mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null) {
				// 集成服务器的 getServerDirectory() 返回空路径，无法区分存档；
				// 必须用 getWorldPath(ROOT) 取 saves/<存档名>，否则所有单人存档会共用一个标识，
				// 导致跨存档同步锁定、按存档隔离状态等功能误判为同一存档。
				String worldName = null;
				try {
					Path worldDir = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT);
					// ROOT 的 id 是 "."，resolve 后带 "/." 后缀，必须先 normalize 才能取到存档目录名
					if (worldDir != null) {
						Path normalized = worldDir.normalize();
						if (normalized.getFileName() != null) {
							worldName = normalized.getFileName().toString();
						}
					}
				} catch (RuntimeException e) {
					CvcClient.LOGGER.warn("[CVC] 获取单人存档目录失败: {}", e.getMessage());
				}
				raw = "sp_" + (worldName == null || worldName.isEmpty() ? "world" : worldName);
			} else if (mc.getCurrentServer() != null) {
				raw = "mp_" + mc.getCurrentServer().ip;
			}
		} catch (RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 获取当前服务器标识失败: {}", e.getMessage());
		}
		if (raw == null || raw.isEmpty()) {
			return null;
		}
		String safe = raw.replaceAll("[^A-Za-z0-9._-]", "_");
		if (safe.length() > 48) {
			safe = safe.substring(0, 48);
		}
		return safe + "_" + Integer.toHexString(raw.hashCode());
	}

	private static void ensureLoaded() {
		String key = resolveContextKey();
		if (key == null) {
			return;
		}
		if (loaded && key.equals(activeKey)) {
			return;
		}
		if (loaded && activeFile != null) {
			save();
		}
		activeKey = key;
		activeFile = SCOPED_DIR.resolve(key + ".json");
		data = new Data();
		loaded = true;

		// 切换服务器/存档时清理临时状态
		captureUntil = 0L;
		executedPageCommands.clear();
		backpackRuleState = 0;
		backpackCheckUntil = 0L;
		backpackReply = "";
		safeAfkStage = 0;
		safeAfkPendingName = null;
		safeAfkStatus = "";

		if (Files.exists(activeFile)) {
			loadFrom(activeFile);
		} else if (Files.exists(LEGACY_FILE)) {
			// 旧版单一文件迁移：第一次进入时导入当前服务器/存档，然后改名为 .bak 避免继续串数据
			loadFrom(LEGACY_FILE);
			save();
			try {
				Files.move(LEGACY_FILE, LEGACY_FILE.resolveSibling("fake_players.json.bak"),
						java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				CvcClient.LOGGER.info("[CVC] 已迁移旧假人数据到当前服务器/存档: {}", activeFile.getFileName());
			} catch (IOException e) {
				CvcClient.LOGGER.warn("[CVC] 旧假人数据备份失败: {}", e.getMessage());
			}
		} else if (key.startsWith("sp_")) {
			// 旧版单人存档标识为空的 getServerDirectory()（即共用 sp__* 文件）；
			// 升级后首次进入某个单人存档时继承旧假人记录，避免列表丢失（旧文件保留）
			Path legacySp = SCOPED_DIR.resolve("sp_" + "_" + Integer.toHexString("sp_".hashCode()) + ".json");
			if (Files.exists(legacySp)) {
				loadFrom(legacySp);
				save();
			}
		}
	}

	private static void loadFrom(Path file) {
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Data d = GSON.fromJson(reader, Data.class);
			if (d != null) {
				data = d;
				if (data.names == null) {
					data.names = new ArrayList<>();
				}
				if (data.favorites == null) {
					data.favorites = new ArrayList<>();
				}
				if (data.prefix == null) {
					data.prefix = "";
				}
				if (data.lastPage == null) {
					data.lastPage = "main";
				}
				if (data.lastSelected == null) {
					data.lastSelected = "";
				}
			}
		} catch (IOException | RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 读取假人数据失败({}): {}", file.getFileName(), e.getMessage());
		}
	}

	private static void save() {
		if (activeFile == null) {
			return;
		}
		try {
			Files.createDirectories(activeFile.getParent());
			try (Writer writer = Files.newBufferedWriter(activeFile, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
		} catch (IOException e) {
			CvcClient.LOGGER.warn("[CVC] 保存假人数据失败: {}", e.getMessage());
		}
	}

	/** 已知假人列表：收藏假人最优先，其次在线假人，最后离线假人（各组内保持原顺序） */
	public static synchronized List<String> getNames() {
		ensureLoaded();
		List<String> favorites = new ArrayList<>();
		List<String> online = new ArrayList<>();
		List<String> offline = new ArrayList<>();
		for (String name : data.names) {
			if (data.favorites.contains(name)) {
				favorites.add(name);
			} else if (isOnline(name)) {
				online.add(name);
			} else {
				offline.add(name);
			}
		}
		favorites.addAll(online);
		favorites.addAll(offline);
		return favorites;
	}

	/** 是否收藏了该假人 */
	public static synchronized boolean isFavorite(String name) {
		ensureLoaded();
		return name != null && data.favorites.contains(name);
	}

	/** 切换假人收藏状态：收藏后显示在列表最前面 */
	public static synchronized void toggleFavorite(String name) {
		ensureLoaded();
		if (name == null || name.isEmpty()) {
			return;
		}
		if (!data.favorites.remove(name)) {
			data.favorites.add(name);
		}
		save();
	}

	public static synchronized void addName(String name) {
		ensureLoaded();
		if (!data.names.contains(name)) {
			data.names.add(name);
			save();
		}
	}

	/** 从列表删除一个假人记录（不影响服务器上的假人） */
	public static synchronized void removeName(String name) {
		ensureLoaded();
		if (data.names.remove(name)) {
			if (name.equals(data.lastSelected)) {
				data.lastSelected = "";
			}
			data.favorites.remove(name);
			save();
		}
	}

	public static synchronized String getPrefix() {
		ensureLoaded();
		return data.prefix;
	}

	public static synchronized void setPrefix(String prefix) {
		ensureLoaded();
		String p = prefix == null ? "" : prefix.trim();
		if (!p.equals(data.prefix)) {
			data.prefix = p;
			save();
			CvcClient.LOGGER.info("[CVC] 假人前缀已设置为: '{}'", p);
		}
	}

	/** 上次关闭界面时所在的页面：main / fake */
	public static synchronized String getLastPage() {
		ensureLoaded();
		return data.lastPage;
	}

	public static synchronized void setLastPage(String page) {
		ensureLoaded();
		if (page != null && !page.equals(data.lastPage)) {
			data.lastPage = page;
			save();
		}
	}

	/** 上次在假人控制页面选中/填写的假人基础名（供灵魂出窍控制快捷键使用） */
	public static synchronized String getLastSelected() {
		ensureLoaded();
		return data.lastSelected;
	}

	public static synchronized void setLastSelected(String name) {
		ensureLoaded();
		if (name != null && !name.equals(data.lastSelected)) {
			data.lastSelected = name;
			save();
		}
	}

	/** 基础名 -> 游戏内完整假人名（已带前缀则不再重复加） */
	public static String resolveName(String base) {
		String prefix = getPrefix();
		if (prefix.isEmpty() || base.startsWith(prefix)) {
			return base;
		}
		return prefix + base;
	}

	/** 发给 /player <name> spawn 的名字（服务器会自己加前缀，所以这里去掉已有前缀） */
	public static String spawnBaseName(String base) {
		String prefix = getPrefix();
		if (!prefix.isEmpty() && base.startsWith(prefix) && base.length() > prefix.length()) {
			return base.substring(prefix.length());
		}
		return base;
	}

	/** 该基础名对应的假人当前是否在线 */
	public static boolean isOnline(String base) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		return connection != null && connection.getPlayerInfoIgnoreCase(resolveName(base)) != null;
	}

	/**
	 * 每个客户端 tick 调用：
	 * 1. 前缀为空时，根据已知道的基础名和在线列表反推服务器前缀（如 shuaguai 在线为 bot_shuaguai -> bot_）
	 * 2. 前缀已知时，把在线列表中带前缀的玩家自动识别为假人并加入列表
	 */
	public static void tickAutoDetect() {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null) {
			return;
		}
		List<String> onlineNames = new ArrayList<>();
		for (PlayerInfo info : connection.getOnlinePlayers()) {
			onlineNames.add(info.getProfile().name());
		}
		if (onlineNames.isEmpty()) {
			return;
		}

		List<String> known = getNames();

		// 1. 尝试反推前缀：只接受常见的前缀形式（以 _ 或 - 结尾），避免把名字结尾碰巧相同的真人误认为前缀
		String prefix = getPrefix();
		if (prefix.isEmpty() && !known.isEmpty()) {
			for (String online : onlineNames) {
				for (String base : known) {
					if (online.length() > base.length() && online.endsWith(base)) {
						String candidate = online.substring(0, online.length() - base.length());
						if (candidate.length() <= 16 && (candidate.endsWith("_") || candidate.endsWith("-"))) {
							setPrefix(candidate);
							prefix = candidate;
							break;
						}
					}
				}
				if (!prefix.isEmpty()) {
					break;
				}
			}
		}

		// 2. 根据前缀自动识别在线假人
		if (!prefix.isEmpty()) {
			for (String online : onlineNames) {
				if (online.startsWith(prefix) && online.length() > prefix.length()) {
					addName(online.substring(prefix.length()));
				}
			}
		}
	}

	/** 请求服务器列出所有保存过的假人（含未上线），返回结果会自动解析进列表 */
	public static void requestServerList() {
		String prefix = getPrefix();
		if (prefix.isEmpty()) {
			return;
		}
		executedPageCommands.clear();
		captureUntil = System.currentTimeMillis() + 2500L;
		sendCommand("playerManager list all");
	}

	/** 收到聊天栏消息时调用：解析 playerManager 返回的假人列表，并跟随翻页按钮 */
	public static void handleServerMessage(Component message) {
		// 打开背包请求的窗口期内，记录服务器的错误回复（用于失败原因提示）
		if (backpackCheckUntil > 0L && System.currentTimeMillis() <= backpackCheckUntil) {
			backpackReply = message.getString();
		}
		if (System.currentTimeMillis() > captureUntil) {
			return;
		}
		String prefix = getPrefix();
		if (prefix.isEmpty()) {
			return;
		}

		// 1. 从消息文本里提取 前缀+名字
		Matcher matcher = Pattern.compile(Pattern.quote(prefix) + "[A-Za-z0-9_]+").matcher(message.getString());
		while (matcher.find()) {
			String fullName = matcher.group();
			if (fullName.length() > prefix.length()) {
				addName(fullName.substring(prefix.length()));
			}
		}

		// 2. 如果消息里带翻页按钮，自动执行下一页（每个翻页指令只执行一次）
		followPageButtons(message);
	}

	private static void followPageButtons(Component component) {
		ClickEvent click = component.getStyle().getClickEvent();
		if (click instanceof ClickEvent.RunCommand runCommand) {
			String command = runCommand.command();
			if (command.contains("pageturning")
					&& executedPageCommands.size() < MAX_PAGE_FOLLOW
					&& executedPageCommands.add(command)) {
				captureUntil = Math.max(captureUntil, System.currentTimeMillis() + 2500L);
				sendCommand(command.startsWith("/") ? command.substring(1) : command);
			}
		}
		for (Component sibling : component.getSiblings()) {
			followPageButtons(sibling);
		}
	}

	/** 通用：发送 /player <完整名> <subcommand>，subcommand 为 carpet 的其余子指令（sneak、look north 等） */
	public static void playerAction(String base, String subcommand) {
		sendCommand("player " + resolveName(base) + " " + subcommand);
	}

	// ---------------- 打开假人背包 ----------------

	/** 返回 0 未知 / 1 可用 / 2 未生效 */
	public static int getBackpackRuleState() {
		return backpackRuleState;
	}

	/** 切换假人时重置背包指令可用状态，允许重新尝试 */
	public static void resetBackpackRuleState() {
		backpackRuleState = 0;
		backpackCheckUntil = 0L;
		backpackReply = "";
	}

	/** 上次打开背包失败时服务器回复的原始文本 */
	public static String getBackpackReply() {
		return backpackReply;
	}

	/**
	 * 通过 carpet-org-addition 的 /player <完整名> inventory 指令打开假人背包：
	 * 是否可用由服务端规则 playerCommandOpenPlayerInventory / playerCommandOpenPlayerInventoryOption 控制，
	 * 打开成功时服务端会下发打开容器界面的包。
	 * @return 失败原因，正常发送返回 null
	 */
	public static String openBackpack(String base) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null || Minecraft.getInstance().player == null) {
			return "尚未进入世界";
		}
		String fullName = resolveName(base);
		backpackReply = "";
		backpackCheckUntil = System.currentTimeMillis() + 1200L;
		backpackRuleState = 0;
		sendCommand("player " + fullName + " inventory");
		return null;
	}

	private static net.minecraft.client.gui.screens.Screen currentScreen() {
		Minecraft mc = Minecraft.getInstance();
//#if MC262
		return mc.gui.screen();
//#else
		return mc.screen;
//#endif
	}

	/** 每个客户端 tick 调用：检查刚才的打开背包请求是否真的弹出了容器界面，从而判断服务器指令是否生效 */
	public static void tickBackpackCheck() {
		if (backpackCheckUntil <= 0L) {
			return;
		}
		if (currentScreen() instanceof AbstractContainerScreen<?>) {
			backpackRuleState = 1;
			backpackCheckUntil = 0L;
		} else if (System.currentTimeMillis() > backpackCheckUntil) {
			backpackRuleState = 2;
			backpackCheckUntil = 0L;
		}
	}

	/** 直接向服务端发送一条指令（不要带前导斜杠）；!! 开头的插件指令改按普通聊天发送 */
	public static void sendCommand(String command) {
		Minecraft mc = Minecraft.getInstance();
		ClientPacketListener connection = mc.getConnection();
		if (mc.player == null || connection == null) {
			return;
		}
		String cmd = command == null ? "" : command.trim();
		if (cmd.startsWith("/")) {
			cmd = cmd.substring(1).trim();
		}
		if (cmd.isEmpty()) {
			return;
		}
		if (cmd.startsWith("!!")) {
			// !! 开头的指令由服务端插件从聊天栏解析，若走指令包会被当成 /!!xxx 导致无法识别
			connection.sendChat(cmd);
			CvcClient.LOGGER.info("[CVC] 发送聊天: {}", cmd);
			return;
		}
		connection.sendCommand(cmd);
		CvcClient.LOGGER.info("[CVC] 发送指令: /{}", cmd);
	}

	// ---------------- Carpet /player 指令 ----------------

	public static void spawnHere(String base) {
		sendCommand("player " + spawnBaseName(base) + " spawn");
	}

	public static void spawnAt(String base, String x, String y, String z) {
		sendCommand("player " + spawnBaseName(base) + " spawn at " + x + " " + y + " " + z);
	}

	public static void kill(String base) {
		sendCommand("player " + resolveName(base) + " kill");
	}

	public static void stop(String base) {
		sendCommand("player " + resolveName(base) + " stop");
	}

	public static void attack(String base, String mode, int ticks) {
		action(base, "attack", mode, ticks);
	}

	public static void use(String base, String mode, int ticks) {
		action(base, "use", mode, ticks);
	}

	/** mode: once / continuous / interval */
	private static void action(String base, String action, String mode, int ticks) {
		String name = resolveName(base);
		if ("interval".equals(mode)) {
			sendCommand("player " + name + " " + action + " interval " + ticks);
		} else {
			sendCommand("player " + name + " " + action + " " + mode);
		}
	}

	// ---------------- carpet-org-addition /playerManager 指令 ----------------

	/** 在保存的位置上线 */
	public static void spawnFromSaved(String base) {
		sendCommand("playerManager spawn " + resolveName(base));
	}

	/** 保存假人状态 */
	public static void saveFakePlayer(String base) {
		sendCommand("playerManager save " + resolveName(base));
	}

	/** 安全挂机阈值：假人血量低于该值（生命值点数）时自动下线；true 表示永久保存 */
	public static void setSafeAfkThreshold(String base, int health) {
		sendCommand("playerManager safeafk set " + resolveName(base) + " " + health + " true");
	}

	/** 安全挂机设置流程状态：0 空闲，1 等待临时上线的假人上线，2 等待设置指令生效后下线 */
	private static String safeAfkPendingName = null;
	private static int safeAfkPendingHealth = 0;
	private static int safeAfkStage = 0;
	private static long safeAfkNextAt = 0L;
	private static String safeAfkStatus = "";

	/**
	 * 开始设置安全挂机阈值：
	 * - 假人已在线：直接发送永久设置指令
	 * - 假人离线：先在玩家位置临时上线，等上线后设置阈值，再自动下线
	 * @return 给界面显示的提示
	 */
	public static synchronized String startSafeAfkSetup(String base, int health) {
		ensureLoaded();
		if (isOnline(base)) {
			setSafeAfkThreshold(base, health);
			safeAfkStatus = "已设置 " + base + " 安全挂机阈值: " + health + " 血";
			return safeAfkStatus;
		}
		addName(base);
		safeAfkPendingName = base;
		safeAfkPendingHealth = health;
		safeAfkStage = 1;
		safeAfkNextAt = System.currentTimeMillis() + 5000L;
		spawnHere(base);
		safeAfkStatus = "正在上线 " + base + " 以设置安全挂机阈值...";
		return safeAfkStatus;
	}

	/** 最近一次安全挂机设置的提示文本 */
	public static String getSafeAfkStatus() {
		return safeAfkStatus;
	}

	/** 每个客户端 tick 调用：推进安全挂机的「上线 → 设置 → 下线」流程 */
	public static void tickSafeAfk() {
		if (safeAfkStage == 0 || safeAfkPendingName == null) {
			return;
		}
		long now = System.currentTimeMillis();
		String base = safeAfkPendingName;
		if (safeAfkStage == 1) {
			if (isOnline(base)) {
				setSafeAfkThreshold(base, safeAfkPendingHealth);
				safeAfkStage = 2;
				// 留一点时间让设置指令在服务端生效，再让临时上线的假人下线
				safeAfkNextAt = now + 600L;
			} else if (now > safeAfkNextAt) {
				safeAfkStatus = "设置失败: " + base + " 未能在玩家位置上线";
				safeAfkStage = 0;
				safeAfkPendingName = null;
				notifySafeAfk(safeAfkStatus);
			}
		} else if (safeAfkStage == 2 && now >= safeAfkNextAt) {
			sendCommand("player " + resolveName(base) + " kill");
			safeAfkStatus = "已设置 " + base + " 安全挂机阈值: " + safeAfkPendingHealth + " 血，已下线";
			safeAfkStage = 0;
			safeAfkPendingName = null;
			notifySafeAfk(safeAfkStatus);
		}
	}

	private static void notifySafeAfk(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.player != null) {
			CvcClient.sendOverlayMessage(Component.literal(text));
		}
	}
}
