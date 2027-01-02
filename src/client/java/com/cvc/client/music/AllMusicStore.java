package com.cvc.client.music;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

import com.cvc.client.CvcClient;
import com.cvc.client.command.CommandCompat;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * AllMusic 点歌界面状态：
 * - 发送 /music 系列指令
 * - 分别保存搜索结果与当前队列（从「序号->歌名 | 歌手 | 歌单」格式解析）
 * - 支持整页点歌（多次搜索 + 选择点歌）
 */
public final class AllMusicStore {
	public static final class Song {
		public final int index;
		public final String name;
		public final String artist;
		public final String playlist;

		Song(int index, String name, String artist, String playlist) {
			this.index = index;
			this.name = name;
			this.artist = artist;
			this.playlist = playlist;
		}
	}

	private enum Target {
		SEARCH, QUEUE
	}

	private static final Object LOCK = new Object();
	private static final Pattern INDEX_PATTERN = Pattern.compile("^(\\d+)\\s*(?:->|[.、])\\s*(.+)$");

	private static final List<Song> searchResults = new ArrayList<>();
	private static final List<Song> queue = new ArrayList<>();
	private static Target target = Target.SEARCH;
	private static String recentLine = "";
	private static long recentLineTime = 0L;
	private static volatile String status = "";
	private static volatile long captureUntil = 0L;
	private static String lastCommand = "";
	private static String searchKeyword = "";
	private static int searchPage = 0;
	/** 服务端是否还有下一页（收到「无法下一页」等提示后置灰） */
	private static boolean nextPageAvailable = true;

	// 整页点歌状态机
	private static final List<Integer> batchIndices = new ArrayList<>();
	private static final List<String> batchNames = new ArrayList<>();
	private static String batchKeyword = "";
	private static int batchPage = 0;
	private static int batchPos = 0;
	private static int batchState = 0; // 0空闲 1待搜索 2等搜索结果 3待选择 4选完等待 5待下一页 6等翻页结果
	private static int batchPagesLeft = 0;
	private static long batchNextAt = 0L;
	private static boolean batchResultsArrived = false;
	private static boolean batchRetried = false;
	// 整页点歌结束后静默恢复一次搜索状态，避免手动点歌提示“没有搜索音乐”
	private static long restoreSearchAt = 0L;
	private static boolean restoreSearchPending = false;

	// 搜索音源：id 为空表示用服务器默认音源（/music search），否则走 /music searchapi <id> <关键词>
	// 支持的音源不写死：进服后向服务端请求「music searchapi 」的 Tab 补全，自动拿到服务器已加载的音源 id
	private static final String[] FALLBACK_APIS = {"netapi", "qqmusic"};
	private static final List<String> detectedApis = new ArrayList<>();
	private static boolean detectDone = false;
	private static boolean detectFailed = false;
	private static ClientPacketListener lastConnection;
	private static CompletableFuture<Suggestions> pendingSuggestFuture;
	private static long pendingSince = 0L;
	private static int detectionAttempts = 0;
	private static long nextDetectAt = 0L;
	private static final int MAX_DETECT_ATTEMPTS = 3;
	private static final long DETECT_TIMEOUT_MS = 4000L;
	private static final long DETECT_RETRY_MS = 2000L;
	private static final Gson GSON = new Gson();
	private static final Path SETTINGS_FILE = FabricLoader.getInstance().getConfigDir().resolve("cvc")
			.resolve("allmusic.json");
	private static String searchApi = "";
	private static boolean settingsLoaded = false;

	private AllMusicStore() {
	}

	public static boolean isClientModLoaded() {
		return FabricLoader.getInstance().isModLoaded("allmusic_client");
	}

	/** 当前搜索音源的 id（空串 = 服务器默认） */
	public static String getSearchApi() {
		ensureSettingsLoaded();
		return searchApi;
	}

	/** 当前搜索音源的显示名 */
	public static String getSearchApiName() {
		ensureSettingsLoaded();
		if (!apiUsable(searchApi)) {
			return "默认";
		}
		return searchApi.isEmpty() ? "默认" : displayName(searchApi);
	}

	/** 当前可选音源列表：首项是默认（id 为空），后面是自动识别到的服务器音源 */
	public static List<String[]> getSearchApis() {
		ensureSettingsLoaded();
		List<String[]> list = new ArrayList<>();
		list.add(new String[]{"", "默认"});
		for (String id : availableApiIds()) {
			list.add(new String[]{id, displayName(id)});
		}
		return list;
	}

	/** 切换到下一个搜索音源 */
	public static void cycleSearchApi() {
		ensureSettingsLoaded();
		List<String[]> apis = getSearchApis();
		int idx = 0;
		for (int i = 0; i < apis.size(); i++) {
			if (apis.get(i)[0].equals(searchApi)) {
				idx = i;
				break;
			}
		}
		searchApi = apis.get((idx + 1) % apis.size())[0];
		saveSettings();
		CvcClient.LOGGER.info("[CVC] 搜索音源已切换为: {}", getSearchApiName());
	}

	/** 用当前音源搜索关键词，返回 /music 后面的参数 */
	public static String searchArgs(String keyword) {
		ensureSettingsLoaded();
		String kw = keyword == null ? "" : keyword.trim();
		String api = apiUsable(searchApi) ? searchApi : "";
		return api.isEmpty() ? "search " + kw : "searchapi " + api + " " + kw;
	}

	/** 自动识别结果可用时返回音源 id 列表；识别失败时退回常见音源 */
	private static List<String> availableApiIds() {
		if (detectDone) {
			return detectedApis;
		}
		if (detectFailed) {
			return List.of(FALLBACK_APIS);
		}
		return List.of();
	}

	/** 还没探测完时先沿用已保存的音源；探测完或失败后只认识别到的音源 */
	private static boolean apiUsable(String id) {
		if (id.isEmpty()) {
			return true;
		}
		if (!detectDone && !detectFailed) {
			return true;
		}
		return availableApiIds().contains(id);
	}

	/** 音源 id 的显示名 */
	private static String displayName(String id) {
		return switch (id.toLowerCase(Locale.ROOT)) {
			case "netapi", "netease" -> "网易云";
			case "qqmusic", "tencent", "qq" -> "QQ音乐";
			case "kugou" -> "酷狗";
			case "kuwo" -> "酷我";
			case "baidu" -> "百度";
			case "migu" -> "咪咕";
			case "bilibili" -> "B站";
			default -> id;
		};
	}

	private static void ensureSettingsLoaded() {
		if (settingsLoaded) {
			return;
		}
		settingsLoaded = true;
		if (!Files.exists(SETTINGS_FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(SETTINGS_FILE, StandardCharsets.UTF_8)) {
			Settings s = GSON.fromJson(reader, Settings.class);
			if (s != null && s.searchApi != null) {
				searchApi = s.searchApi;
			}
		} catch (IOException | RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 读取点歌设置失败: {}", e.getMessage());
		}
	}

	private static void saveSettings() {
		try {
			Files.createDirectories(SETTINGS_FILE.getParent());
			Settings s = new Settings();
			s.searchApi = searchApi;
			try (Writer writer = Files.newBufferedWriter(SETTINGS_FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(s, writer);
			}
		} catch (IOException e) {
			CvcClient.LOGGER.warn("[CVC] 保存点歌设置失败: {}", e.getMessage());
		}
	}

	private static final class Settings {
		String searchApi = "";
	}

	/** search / searchapi 指令里的关键词；不是搜索指令返回 null */
	private static String keywordOf(String trimmed) {
		String lower = trimmed.toLowerCase(Locale.ROOT);
		if (lower.equals("search")) {
			return "";
		}
		if (lower.startsWith("search ")) {
			return trimmed.substring(6).trim();
		}
		if (lower.startsWith("searchapi ")) {
			String rest = trimmed.substring(10).trim();
			int space = rest.indexOf(' ');
			return space < 0 ? "" : rest.substring(space + 1).trim();
		}
		return null;
	}

	/** 发送 /music 指令：args 为 music 后面的参数（不带前导斜杠） */
	public static void send(String args) {
		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty()) {
			return;
		}
		String command = "music " + trimmed;
		long now = System.currentTimeMillis();
		synchronized (LOCK) {
			if (batchState != 0) {
				resetBatchLocked();
			}
			restoreSearchAt = 0L;
			restoreSearchPending = false;
			String lower = trimmed.toLowerCase(Locale.ROOT);
			String keyword = keywordOf(trimmed);
			if (keyword != null) {
				searchKeyword = keyword;
				searchPage = 0;
				nextPageAvailable = true;
				target = Target.SEARCH;
				searchResults.clear();
				status = "正在搜索: " + keyword;
				resetRecentLocked();
			} else if (lower.equals("nextpage")) {
				target = Target.SEARCH;
				searchPage++;
				searchResults.clear();
				status = "正在翻页...";
				resetRecentLocked();
			} else if (lower.equals("lastpage")) {
				target = Target.SEARCH;
				searchPage = Math.max(0, searchPage - 1);
				// 往回翻页后，下一页重新可用
				nextPageAvailable = true;
				searchResults.clear();
				status = "正在翻页...";
				resetRecentLocked();
			} else if (lower.equals("list")) {
				target = Target.QUEUE;
				queue.clear();
				status = "正在获取队列...";
				resetRecentLocked();
			}
			lastCommand = "/" + command;
			captureUntil = now + 8000L;
		}
		FakePlayerStore.sendCommand(command);
	}

	public static String getLastCommand() {
		return lastCommand;
	}

	public static String getSearchKeyword() {
		synchronized (LOCK) {
			return searchKeyword;
		}
	}

	public static int getSearchPage() {
		synchronized (LOCK) {
			return searchPage;
		}
	}

	/** 下一页是否可用（未搜索、整页已到末尾时不可用） */
	public static boolean canGoNextPage() {
		synchronized (LOCK) {
			return nextPageAvailable && !searchKeyword.isEmpty() && !searchResults.isEmpty();
		}
	}

	/** 上一页是否可用（搜索结果已不在第一页） */
	public static boolean canGoPrevPage() {
		synchronized (LOCK) {
			return searchPage > 0;
		}
	}

	public static List<Song> getSearchResults() {
		synchronized (LOCK) {
			return new ArrayList<>(searchResults);
		}
	}

	public static List<Song> getQueue() {
		synchronized (LOCK) {
			return new ArrayList<>(queue);
		}
	}

	public static String getStatus() {
		return status;
	}

	public static void clear() {
		synchronized (LOCK) {
			searchResults.clear();
			queue.clear();
			searchKeyword = "";
			searchPage = 0;
			nextPageAvailable = true;
			status = "";
			resetRecentLocked();
			resetBatchLocked();
			restoreSearchAt = 0L;
			restoreSearchPending = false;
		}
		captureUntil = 0L;
	}

	// ---------------- 整页点歌 ----------------

	public static boolean isBatchActive() {
		synchronized (LOCK) {
			return batchState != 0;
		}
	}

	public static String getBatchText() {
		synchronized (LOCK) {
			if (batchState == 0 || batchIndices.isEmpty()) {
				return "";
			}
			return "整页点歌 " + Math.min(batchPos + 1, batchIndices.size()) + "/" + batchIndices.size();
		}
	}

	/** 开始整页点歌；成功返回 null，否则返回错误提示 */
	public static String startBatch() {
		synchronized (LOCK) {
			if (batchState != 0) {
				return "整页点歌已在进行中";
			}
			if (searchKeyword.isEmpty()) {
				return "请先搜索歌曲";
			}
			if (searchResults.isEmpty()) {
				return "当前没有搜索结果";
			}
			batchIndices.clear();
			batchNames.clear();
			for (int i = 0; i < searchResults.size(); i++) {
				Song s = searchResults.get(i);
				batchIndices.add(s.index > 0 ? s.index : i + 1);
				batchNames.add(s.name);
			}
			batchKeyword = searchKeyword;
			batchPage = searchPage;
			batchPos = 0;
			batchState = 1;
			batchNextAt = 0L;
			batchResultsArrived = false;
			batchRetried = false;
			status = "准备整页点歌...";
			CvcClient.LOGGER.info("[CVC] 开始整页点歌: {} 首, 关键词={}", batchIndices.size(), batchKeyword);
			return null;
		}
	}

	public static void cancelBatch() {
		synchronized (LOCK) {
			if (batchState != 0) {
				resetBatchLocked();
				status = "已取消整页点歌";
			}
		}
	}

	private static void resetBatchLocked() {
		batchState = 0;
		batchPos = 0;
		batchPagesLeft = 0;
		batchIndices.clear();
		batchNames.clear();
		batchResultsArrived = false;
		batchRetried = false;
		batchNextAt = 0L;
	}

	/**
	 * 自动识别服务器支持的点歌音源：
	 * 进服后读客户端命令树，向服务端发一次「music searchapi 」的 Tab 补全请求，
	 * 服务端会返回已加载的音源 id（如 netapi、qqmusic）。
	 */
	private static void tickDetect(Minecraft client) {
		if (client == null) {
			return;
		}
		ClientPacketListener conn = client.getConnection();
		if (conn != lastConnection) {
			// 换服务器/重连：清空旧结果重新探测
			lastConnection = conn;
			detectedApis.clear();
			detectDone = false;
			detectFailed = false;
			pendingSuggestFuture = null;
			detectionAttempts = 0;
			nextDetectAt = 0L;
		}
		if (conn == null || client.player == null || detectDone || detectFailed) {
			return;
		}
		long now = System.currentTimeMillis();
		if (pendingSuggestFuture != null) {
			if (pendingSuggestFuture.isDone()) {
				CompletableFuture<Suggestions> future = pendingSuggestFuture;
				pendingSuggestFuture = null;
				try {
					Suggestions result = future.join();
					List<String> found = new ArrayList<>();
					for (Suggestion suggestion : result.getList()) {
						String text = suggestion.getText() == null ? "" : suggestion.getText().trim();
						if (!text.isEmpty() && !found.contains(text)) {
							found.add(text);
						}
					}
					detectedApis.clear();
					detectedApis.addAll(found);
					detectDone = true;
					validateSearchApiAfterDetect();
					CvcClient.LOGGER.info("[CVC] 自动识别到服务器音源: {}", detectedApis);
				} catch (RuntimeException e) {
					detectionAttempts++;
					nextDetectAt = now + DETECT_RETRY_MS;
					CvcClient.LOGGER.warn("[CVC] 解析服务器音源补全失败: {}", e.toString());
				}
			} else if (now - pendingSince > DETECT_TIMEOUT_MS) {
				pendingSuggestFuture.cancel(false);
				pendingSuggestFuture = null;
				detectionAttempts++;
				nextDetectAt = now + DETECT_RETRY_MS;
			} else {
				return;
			}
			if (detectDone) {
				return;
			}
			if (detectionAttempts >= MAX_DETECT_ATTEMPTS) {
				detectFailed = true;
				validateSearchApiAfterDetect();
				CvcClient.LOGGER.warn("[CVC] 自动识别服务器音源失败，使用备用音源列表");
			}
			return;
		}
		if (now < nextDetectAt) {
			return;
		}
		CommandDispatcher<?> dispatcher = CommandCompat.dispatcher(conn);
		if (dispatcher == null || dispatcher.getRoot().getChildren().isEmpty()) {
			return; // 服务器指令树还没同步下来
		}
		if (dispatcher.getRoot().getChild("music") == null) {
			detectDone = true;
			detectedApis.clear();
			validateSearchApiAfterDetect();
			return; // 当前服务器没有 /music 指令（没装 AllMusic）
		}
		try {
			String input = "music searchapi ";
			pendingSuggestFuture = CommandCompat.request(conn, input);
			pendingSince = now;
		} catch (RuntimeException e) {
			detectionAttempts++;
			nextDetectAt = now + DETECT_RETRY_MS;
			CvcClient.LOGGER.warn("[CVC] 请求服务器音源补全失败: {}", e.toString());
		}
	}

	/** 识别完成后校验已保存的音源：服务器不支持就退回默认 */
	private static void validateSearchApiAfterDetect() {
		ensureSettingsLoaded();
		if (detectedApis.isEmpty() || searchApi.isEmpty() || detectedApis.contains(searchApi)) {
			return;
		}
		CvcClient.LOGGER.info("[CVC] 当前服务器不支持已保存的音源 {}，切回默认", searchApi);
		searchApi = "";
		saveSettings();
	}

	/** 每个客户端 tick 调用：自动识别服务器音源 + 推进整页点歌流程 */
	public static void tick(Minecraft client) {
		tickDetect(client);
		synchronized (LOCK) {
			long now = System.currentTimeMillis();
			if (batchState == 0) {
				if (restoreSearchAt > 0L && now >= restoreSearchAt && !batchKeyword.isEmpty()) {
					restoreSearchAt = 0L;
					restoreSearchPending = true;
					target = Target.SEARCH;
					captureUntil = now + 15000L;
					FakePlayerStore.sendCommand("music " + searchArgs(batchKeyword));
				}
				return;
			}
			boolean arrived = batchResultsArrived && (batchState == 2 || batchState == 6);
			if (now < batchNextAt && !arrived) {
				return;
			}
			switch (batchState) {
				case 1: {
					// 先搜索，让服务端准备好这一页的搜索结果
					CvcClient.LOGGER.info("[CVC] 整页点歌 {}/{}: 搜索 {}",
							batchPos + 1, batchIndices.size(), batchKeyword);
					FakePlayerStore.sendCommand("music " + searchArgs(batchKeyword));
					target = Target.SEARCH;
					captureUntil = now + 20000L;
					batchResultsArrived = false;
					batchState = 2;
					batchNextAt = now + 20000L;
					break;
				}
				case 2: {
					if (!batchResultsArrived) {
						// 超时仍未拿到搜索结果：重试一次，仍失败则停止
						if (!batchRetried) {
							batchRetried = true;
							batchState = 1;
							batchNextAt = now + 500L;
							status = "搜索超时，重试中...";
							CvcClient.LOGGER.info("[CVC] 整页点歌搜索超时，重试第 {}/{} 首",
									batchPos + 1, batchIndices.size());
						} else {
							CvcClient.LOGGER.info("[CVC] 整页点歌失败：搜索超时（第 {}/{} 首）",
									batchPos + 1, batchIndices.size());
							resetBatchLocked();
							status = "整页点歌失败：搜索无结果，已停止";
						}
						return;
					}
					if (batchPage > 0) {
						batchPagesLeft = batchPage;
						batchState = 5;
						batchNextAt = now + 200L;
					} else {
						batchState = 3;
						batchNextAt = now + 400L;
					}
					break;
				}
				case 5: {
					if (batchPagesLeft <= 0) {
						batchState = 3;
						batchNextAt = now + 120L;
						break;
					}
					FakePlayerStore.sendCommand("music nextpage");
					target = Target.SEARCH;
					captureUntil = now + 4000L;
					batchResultsArrived = false;
					batchPagesLeft--;
					batchState = 6;
					batchNextAt = now + 1200L;
					break;
				}
				case 6: {
					// 翻页结果已到或等待超时，继续翻页 / 进入选择
					batchState = 5;
					batchNextAt = now + 60L;
					break;
				}
				case 3: {
					int idx = batchIndices.get(batchPos);
					CvcClient.LOGGER.info("[CVC] 整页点歌 {}/{}: 选择序号 {}",
							batchPos + 1, batchIndices.size(), idx);
					FakePlayerStore.sendCommand("music select " + idx);
					captureUntil = now + 8000L;
					status = "整页点歌 " + (batchPos + 1) + "/" + batchIndices.size() + ": " + batchNames.get(batchPos);
					batchState = 4;
					batchNextAt = now + 2500L;
					break;
				}
				case 4: {
					batchPos++;
					if (batchPos >= batchIndices.size()) {
						int done = batchIndices.size();
						resetBatchLocked();
						// 全部点完，刷新右侧当前歌单
						queue.clear();
						target = Target.QUEUE;
						resetRecentLocked();
						captureUntil = now + 8000L;
						FakePlayerStore.sendCommand("music list");
						status = "整页点歌完成: " + done + " 首";
						// 稍后静默重新搜索一次，恢复服务端的搜索状态方便继续手动点歌
						restoreSearchAt = now + 1500L;
						CvcClient.LOGGER.info("[CVC] 整页点歌完成: {} 首", done);
					} else {
						batchRetried = false;
						batchState = 1;
						batchNextAt = now + 100L;
					}
					break;
				}
				default:
					break;
			}
		}
	}

	// ---------------- 消息接收与解析 ----------------

	/** 接收客户端聊天/系统消息，解析歌曲列表条目 */
	public static void handleServerMessage(Component message) {
		if (message == null) {
			return;
		}
		String text = message.getString();
		if (text == null || text.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now > captureUntil && !looksLikeMusic(text)) {
			return;
		}
		for (String line : text.split("\\r?\\n")) {
			String cleaned = line.trim();
			if (!cleaned.isEmpty()) {
				handleLine(cleaned, now);
			}
		}
	}

	private static boolean looksLikeMusic(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		// 只把独立的 music 词（如 /music、[AllMusic]、music 指令提示）当音乐消息，
		// 避免假人名/任务名里含 music（例如 newYearMusic）的其他插件输出被误判
		if (Pattern.compile("(?<![a-z])music(?![a-z])").matcher(lower).find()) {
			return true;
		}
		return text.contains("音乐") || text.contains("点歌") || text.contains("歌曲") || text.contains("歌名")
				|| text.contains("歌手") || text.contains("歌单") || text.contains("队列") || text.contains("投票")
				|| text.contains("网易云") || text.contains("切歌");
	}

	private static void handleLine(String raw, long now) {
		String line = raw.replaceFirst("^\\[AllMusic]\\s*", "").trim();
		if (line.isEmpty()) {
			return;
		}

		Song song = parseSong(line);
		if (song != null) {
			synchronized (LOCK) {
				if (batchState == 2 || batchState == 6) {
					// 整页点歌内部搜索/翻页的结果：只标记已到达，不改动界面列表
					batchResultsArrived = true;
					return;
				}
				if (batchState != 0) {
					return;
				}
				if (restoreSearchPending) {
					// 静默恢复搜索状态的结果，不改动界面列表
					restoreSearchPending = false;
					return;
				}
				// 同一行可能同时从 CHAT / GAME 通道到达，短时间内去重
				if (line.equals(recentLine) && Math.abs(now - recentLineTime) < 1500L) {
					return;
				}
				recentLine = line;
				recentLineTime = now;
				addSong(target == Target.QUEUE ? queue : searchResults, song);
			}
			return;
		}

		// 非列表消息只作为状态提示（例如排队搜歌、错误原因）；其他插件的任务输出不要覆盖状态
		if (!line.startsWith("输入/") && !line.startsWith("点我") && !line.startsWith("任务 ")) {
			synchronized (LOCK) {
				if (batchState == 0) {
					status = line;
					if (target == Target.SEARCH) {
						String lower = line.toLowerCase(Locale.ROOT);
						if (line.contains("无法下一页") || line.contains("没有下一页") || line.contains("最后一页")
								|| lower.contains("no next") || lower.contains("cannot next")) {
							nextPageAvailable = false;
							// 发送 nextpage 时已预先加过页码，失败要还原
							if (searchPage > 0) {
								searchPage--;
							}
						} else if (line.contains("无法上一页") || line.contains("没有上一页")
								|| line.contains("已是第一页")) {
							searchPage = 0;
						}
					}
				}
			}
		}
	}

	private static Song parseSong(String line) {
		if (line.startsWith("正在播放") || line.startsWith("音乐列表添加") || line.startsWith("你选择了")
				|| line.startsWith("输入/") || line.startsWith("点我")) {
			return null;
		}
		// AllMusic 的结果/队列行一定带序号前缀（如 "1->歌名 | 歌手 | 歌单" 或 "1. 歌名 | 歌手 | 歌单"）。
		// 必须要求序号，否则其他插件含 "|" 的普通提示行（如任务列表）会被误当成歌曲。
		Matcher matcher = INDEX_PATTERN.matcher(line);
		if (!matcher.matches()) {
			return null;
		}
		int index;
		try {
			index = Integer.parseInt(matcher.group(1));
		} catch (NumberFormatException e) {
			return null;
		}
		if (index <= 0) {
			return null;
		}
		String rest = matcher.group(2).trim();
		if (!rest.contains("|")) {
			return null;
		}
		String[] parts = rest.split("\\|");
		if (parts.length < 3) {
			return null;
		}
		String name = parts[0].trim();
		String artist = parts[1].trim();
		String playlist = parts[2].trim();
		if (name.isEmpty() || artist.isEmpty()) {
			return null;
		}
		// 排除明显不是歌曲的行：插件任务列表、以斜杠开头的指令字段、纯日期/时间的"歌手"
		if (name.startsWith("任务 ") || name.contains("一次性") || artist.matches("^\\d{4}-\\d{1,2}-\\d{1,2}.*")
				|| playlist.startsWith("/")) {
			return null;
		}
		// 搜索结果行末尾会附带可点击的 [点我选择] 之类提示，去掉它
		playlist = playlist.replaceFirst("\\s*\\[[^\\]]*]$", "").trim();
		// 过滤掉类似 "by: 玩家" 被拆进歌单的情况
		if (playlist.toLowerCase(Locale.ROOT).startsWith("by:")) {
			playlist = "";
		}
		return new Song(index, name, artist, playlist);
	}

	private static void addSong(List<Song> list, Song song) {
		// 新一轮列表总是从序号 1 开始
		if (song.index == 1 && !list.isEmpty()) {
			list.clear();
		}
		for (int i = 0; i < list.size(); i++) {
			if (song.index > 0 && list.get(i).index == song.index) {
				list.set(i, song);
				return;
			}
		}
		list.add(song);
	}

	private static void resetRecentLocked() {
		recentLine = "";
		recentLineTime = 0L;
	}
}
