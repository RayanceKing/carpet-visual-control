package com.cvc.client.task;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import com.cvc.client.CvcClient;
import com.cvc.client.fakeplayer.FakePlayerStore;
import com.cvc.client.ui.TaskConfirmScreen;

/**
 * 指令任务：
 * - 每个任务 = 自定义名称 + 可选快捷键 + 发送间隔 + 一组按顺序执行的指令
 * - 同一时间只运行一个任务；绑定了按键的任务在游戏中按该键即可启动，再按一次停止
 * - 配置持久化到 config/cvc/tasks.json
 */
public final class TaskStore {
	public static final class Task {
		public String id = "";
		public String name = "新任务";
		/** 快捷键：可选的 ctrl/shift/alt 修饰键 + 基础键名，如 ctrl+shift+key.keyboard.g；空串表示未绑定 */
		public String key = "";
		public long intervalMs = 1000L;
		public List<String> steps = new ArrayList<>();
		/** 是否显示在首页，可直接点击按钮运行 */
		public boolean pinned = false;
		/** 执行前是否需要二次确认 */
		public boolean confirm = false;
	}

	/** 一键填充模板：{显示名, 指令}，%b 替换为上线用基础名，%f 替换为完整假人名 */
	public static final List<String[]> FILL_TEMPLATES = List.of(
			new String[] {"上线", "/player %b spawn"},
			new String[] {"下线", "/player %f kill"},
			new String[] {"左键", "/player %f attack once"},
			new String[] {"右键", "/player %f use once"},
			new String[] {"停止动作", "/player %f stop"},
			new String[] {"跳跃", "/player %f jump once"},
			new String[] {"持续左键", "/player %f attack continuous"},
			new String[] {"持续右键", "/player %f use continuous"},
			new String[] {"持续攻击", "/player %f attack interval 12"},
			new String[] {"快速使用", "/player %f use interval 1"},
			new String[] {"保存位置上线", "/playerManager spawn %f"});

	private static final class Data {
		List<Task> tasks = new ArrayList<>();
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cvc").resolve("tasks.json");
	private static final long MIN_INTERVAL_MS = 50L;
	/** 等待词条：wait <毫秒>，执行到该步骤时暂停指定时间再继续下一步 */
	private static final Pattern WAIT_STEP = Pattern.compile("^wait\\s+(\\d+)\\s*(?:ms)?$", Pattern.CASE_INSENSITIVE);

	private static final List<Task> tasks = new ArrayList<>();
	/** 任务 id -> 按键映射，只包含已绑定按键的任务 */
	private static final Map<String, KeyMapping> keyMappings = new LinkedHashMap<>();
	private static boolean loaded = false;

	private static Task running = null;
	private static int runIndex = 0;
	private static long nextAt = 0L;
	private static String status = "";

	private TaskStore() {
	}

	public static void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
				Data d = GSON.fromJson(reader, Data.class);
				if (d != null && d.tasks != null) {
					for (Task t : d.tasks) {
						if (t != null && t.id != null && !t.id.isEmpty()) {
							if (t.name == null || t.name.isBlank()) {
								t.name = "任务";
							}
							if (t.key == null) {
								t.key = "";
							}
							if (t.steps == null) {
								t.steps = new ArrayList<>();
							}
							if (t.intervalMs < MIN_INTERVAL_MS) {
								t.intervalMs = 1000L;
							}
							tasks.add(t);
						}
					}
				}
			} catch (IOException | RuntimeException e) {
				CvcClient.LOGGER.warn("[CVC] 读取指令任务失败: {}", e.getMessage());
			}
		}
		rebindKeys();
	}

	public static void save() {
		try {
			Files.createDirectories(FILE.getParent());
			Data d = new Data();
			d.tasks = tasks;
			try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(d, writer);
			}
		} catch (IOException e) {
			CvcClient.LOGGER.warn("[CVC] 保存指令任务失败: {}", e.getMessage());
		}
	}

	// ---------------- 任务增删改 ----------------

	public static List<Task> getTasks() {
		load();
		return new ArrayList<>(tasks);
	}

	public static Task getTask(String id) {
		for (Task t : tasks) {
			if (t.id.equals(id)) {
				return t;
			}
		}
		return null;
	}

	public static Task create() {
		Task t = new Task();
		t.id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
		t.name = "任务 " + (tasks.size() + 1);
		tasks.add(t);
		save();
		return t;
	}

	public static void delete(String id) {
		Task t = getTask(id);
		if (t == null) {
			return;
		}
		if (running == t) {
			running = null;
		}
		tasks.remove(t);
		rebindKeys();
		save();
	}

	/** 任务的按键变化后调用：为每个绑定了按键的任务准备按键映射 */
	public static void rebindKeys() {
		Map<String, KeyMapping> next = new LinkedHashMap<>();
		for (Task t : tasks) {
			KeyMapping km = keyMappings.remove(t.id);
			KeyBind bind = parseKeyBind(t.key);
			InputConstants.Key key = bind == null ? null : parseKey(bind.base);
			if (key == null) {
				if (km != null) {
					km.setKey(InputConstants.UNKNOWN);
				}
				continue;
			}
			if (km == null) {
				km = new KeyMapping("key." + CvcClient.MOD_ID + ".task." + t.id,
						key.getType(), key.getValue(), CvcClient.KEY_CATEGORY);
			} else {
				km.setKey(key);
			}
			next.put(t.id, km);
		}
		for (KeyMapping stale : keyMappings.values()) {
			stale.setKey(InputConstants.UNKNOWN);
		}
		keyMappings.clear();
		keyMappings.putAll(next);
		KeyMapping.resetMapping();
	}

	private static InputConstants.Key parseKey(String name) {
		if (name == null || name.isEmpty()) {
			return null;
		}
		try {
			InputConstants.Key key = InputConstants.getKey(name);
			return key == null || key.equals(InputConstants.UNKNOWN) ? null : key;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** 任务快捷键：基础键 + 可选的 Ctrl/Shift/Alt 修饰键 */
	public static final class KeyBind {
		public final String base;
		public final boolean ctrl;
		public final boolean shift;
		public final boolean alt;

		private KeyBind(String base, boolean ctrl, boolean shift, boolean alt) {
			this.base = base;
			this.ctrl = ctrl;
			this.shift = shift;
			this.alt = alt;
		}

		/** 当前是否正好按住了这组修饰键 */
		private boolean modifiersHeld(Minecraft client) {
			return this.ctrl == down(client, InputConstants.KEY_LCONTROL, InputConstants.KEY_RCONTROL)
					&& this.shift == down(client, InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT)
					&& this.alt == down(client, InputConstants.KEY_LALT, InputConstants.KEY_RALT);
		}
	}

	private static net.minecraft.client.gui.screens.Screen currentScreen(Minecraft client) {
//#if MC262
		return client.gui.screen();
//#else
		return client.screen;
//#endif
	}

	private static boolean down(Minecraft client, int left, int right) {
//#if MC263
		return InputConstants.isKeyDown(left) || InputConstants.isKeyDown(right);
//#else
		return InputConstants.isKeyDown(client.getWindow(), left) || InputConstants.isKeyDown(client.getWindow(), right);
//#endif
	}

	/** 修饰键 + 基础键名 -> 快捷键字符串（如 ctrl+shift+key.keyboard.g） */
	public static String formatKey(boolean ctrl, boolean shift, boolean alt, String baseKeyName) {
		return modifiersPrefix(ctrl, shift, alt).toLowerCase(Locale.ROOT) + baseKeyName;
	}

	/** 修饰键的显示前缀（如 Ctrl+Shift+），没有修饰键返回空串 */
	public static String modifiersPrefix(boolean ctrl, boolean shift, boolean alt) {
		StringBuilder sb = new StringBuilder();
		if (ctrl) {
			sb.append("Ctrl+");
		}
		if (shift) {
			sb.append("Shift+");
		}
		if (alt) {
			sb.append("Alt+");
		}
		return sb.toString();
	}

	/** 解析快捷键字符串；未绑定或无法识别返回 null */
	public static KeyBind parseKeyBind(String spec) {
		if (spec == null || spec.isEmpty()) {
			return null;
		}
		boolean ctrl = false;
		boolean shift = false;
		boolean alt = false;
		int idx = spec.lastIndexOf('+');
		if (idx >= 0) {
			for (String mod : spec.substring(0, idx).toLowerCase(Locale.ROOT).split("\\+")) {
				switch (mod) {
					case "ctrl", "control" -> ctrl = true;
					case "shift" -> shift = true;
					case "alt" -> alt = true;
					default -> {
						return null;
					}
				}
			}
		}
		String base = spec.substring(idx + 1);
		return parseKey(base) == null ? null : new KeyBind(base, ctrl, shift, alt);
	}

	/** 快捷键字符串 -> 游戏内显示名（如 G、Ctrl+Shift+G、左键）；未绑定返回空串 */
	public static String getKeyName(String spec) {
		KeyBind bind = parseKeyBind(spec);
		if (bind == null) {
			return "";
		}
		return modifiersPrefix(bind.ctrl, bind.shift, bind.alt) + parseKey(bind.base).getDisplayName().getString();
	}

	/** 一键填充：把模板里的假人名替换成指定假人 */
	public static String fillCommand(String template, String baseName) {
		String base = baseName == null ? "" : baseName.trim();
		return template.replace("%b", FakePlayerStore.spawnBaseName(base)).replace("%f", FakePlayerStore.resolveName(base));
	}

	// ---------------- 等待词条 ----------------

	/** 生成等待词条文本（毫秒） */
	public static String makeWaitStep(long ms) {
		return "wait " + Math.max(1L, ms);
	}

	/** 判断某一步是否是等待词条（格式：wait <毫秒>，如 wait 1000） */
	public static boolean isWaitStep(String step) {
		return step != null && WAIT_STEP.matcher(step.trim()).matches();
	}

	/** 等待词条的毫秒数；不是等待词条返回 0 */
	public static long getWaitMs(String step) {
		if (step == null) {
			return 0L;
		}
		Matcher m = WAIT_STEP.matcher(step.trim());
		if (!m.matches()) {
			return 0L;
		}
		try {
			return Math.max(1L, Long.parseLong(m.group(1)));
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	/** 步骤列表里的显示文本：等待词条显示为「等待 xxx ms」 */
	public static String stepDisplay(String step) {
		if (isWaitStep(step)) {
			return "等待 " + getWaitMs(step) + " ms";
		}
		return step == null ? "" : step;
	}

	// ---------------- 运行 ----------------

	/** 启动任务（若正在执行则从头重新开始）。返回错误提示，正常启动返回 null */
	public static String start(String id) {
		Task t = getTask(id);
		if (t == null) {
			return "任务不存在";
		}
		if (t.steps.isEmpty()) {
			return "任务里还没有指令";
		}
		running = t;
		runIndex = 0;
		nextAt = 0L;
		status = "执行中: " + t.name;
		CvcClient.LOGGER.info("[CVC] 开始指令任务: {} ({} 步)", t.name, t.steps.size());
		return null;
	}

	/** 快捷键按下：正在执行则停止；需要二次确认的任务先弹确认页，否则直接启动 */
	private static void toggle(Task t, Minecraft client) {
		if (running != null && running.id.equals(t.id)) {
			stop();
			return;
		}
		if (t.confirm) {
			client.setScreenAndShow(new TaskConfirmScreen(t.id, t.name, null, null));
			return;
		}
		start(t.id);
	}

	public static void stop() {
		if (running != null) {
			status = "已停止: " + running.name;
			CvcClient.LOGGER.info("[CVC] 停止指令任务: {}", running.name);
			running = null;
		}
	}

	public static String getRunningId() {
		return running == null ? null : running.id;
	}

	/** 正在运行的任务提示，空闲时返回空串 */
	public static String getRunningText() {
		if (running == null) {
			return "";
		}
		return "执行中: " + running.name + " (" + runIndex + "/" + running.steps.size() + ")";
	}

	/** 最近一次执行结束的提示 */
	public static String getStatus() {
		return status;
	}

	/** 每个客户端 tick 调用：处理任务快捷键，并逐步发送正在运行的任务指令 */
	public static void tick(Minecraft client) {
		for (Map.Entry<String, KeyMapping> e : keyMappings.entrySet()) {
			while (e.getValue().consumeClick()) {
				Task t = getTask(e.getKey());
				// 组合键：基础键按下时还要正好按住任务要求的修饰键
				KeyBind bind = t == null ? null : parseKeyBind(t.key);
				if (bind != null && currentScreen(client) == null && client.player != null && bind.modifiersHeld(client)) {
					toggle(t, client);
				}
			}
		}
		if (running == null) {
			return;
		}
		if (client.player == null) {
			running = null;
			return;
		}
		long now = System.currentTimeMillis();
		if (now < nextAt) {
			return;
		}
		if (runIndex >= running.steps.size()) {
			status = "已完成: " + running.name;
			CvcClient.LOGGER.info("[CVC] 指令任务完成: {}", running.name);
			running = null;
			return;
		}
		String cmd = running.steps.get(runIndex++);
		if (isWaitStep(cmd)) {
			// 等待词条：不发指令，暂停指定时间后继续下一步
			nextAt = now + getWaitMs(cmd);
			return;
		}
		if (!cmd.isBlank()) {
			FakePlayerStore.sendCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
		}
		nextAt = now + Math.max(MIN_INTERVAL_MS, running.intervalMs);
	}
}
