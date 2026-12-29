package com.cvc.client.carpet;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import com.cvc.client.CvcClient;
import com.cvc.client.carpet.CarpetRuleStore.Rule;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 客户端缓存的 Carpet 规则状态（当前值 / 是否已永久锁定）。
 * 初始值取规则元数据默认值；查询或修改后更新并按服务器/存档持久化。
 */
public final class CarpetStateStore {
	public static class State {
		public String value = "";
		public boolean known = false;
		public boolean locked = false;
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir()
			.resolve("cvc").resolve("carpet_states.json");
	private static final Path FAV_FILE = FabricLoader.getInstance().getConfigDir()
			.resolve("cvc").resolve("carpet_favorites.json");
	private static Set<String> favorites = null;
	private static final int COLOR_LOCKED = 0xFFFFD45A;
	private static final int COLOR_ON = 0xFF7CFC7C;
	private static final int COLOR_OFF = 0xFFD08080;
	private static final int COLOR_UNKNOWN = 0xFF9A9A9A;
	private static final int COLOR_VALUE = 0xFFE0E0E0;

	private static Map<String, Map<String, State>> allStates = null;
	private static String pendingQueryId = null;
	private static String pendingContext = null;
	private static long pendingQueryTime = 0L;

	private CarpetStateStore() {
	}

	private static synchronized void ensureLoaded() {
		if (allStates != null) {
			return;
		}
		Map<String, Map<String, State>> loaded = new HashMap<>();
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
				Map<String, Map<String, State>> d = GSON.fromJson(reader,
						new TypeToken<Map<String, Map<String, State>>>() {
						}.getType());
				if (d != null) {
					loaded = d;
				}
			} catch (Exception e) {
				CvcClient.LOGGER.warn("[CVC] 读取 Carpet 状态缓存失败: {}", e.getMessage());
			}
		}
		allStates = loaded;
	}

	private static synchronized Map<String, State> contextStates() {
		ensureLoaded();
		String key = FakePlayerStore.getContextKey();
		if (key == null) {
			return new HashMap<>();
		}
		return allStates.computeIfAbsent(key, k -> new HashMap<>());
	}

	private static synchronized void save() {
		if (allStates == null) {
			return;
		}
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(allStates, writer);
			}
		} catch (Exception e) {
			CvcClient.LOGGER.warn("[CVC] 保存 Carpet 状态缓存失败: {}", e.getMessage());
		}
	}

	private static State getOrCreate(String id) {
		return contextStates().computeIfAbsent(id, k -> new State());
	}

	/** 为独立 Carpet 设置管理器使用独立状态键，同时兼容现有 /carpet 状态缓存。 */
	public static String stateKey(Rule rule) {
		return rule.manager.equals("carpet") ? rule.id : rule.manager + ":" + rule.id;
	}

	/** 返回规则当前值（未同步过时回退到元数据默认值） */
	public static String getValue(Rule rule) {
		String key = FakePlayerStore.getContextKey();
		if (key == null) {
			return rule.defaultVal == null ? "" : rule.defaultVal;
		}
		Map<String, State> map = contextStates();
		State s = map.get(stateKey(rule));
		if (s != null && s.known && s.value != null && !s.value.isEmpty()) {
			return s.value;
		}
		return rule.defaultVal == null ? "" : rule.defaultVal;
	}

	public static boolean isKnown(Rule rule) {
		State s = contextStates().get(stateKey(rule));
		return s != null && s.known;
	}

	public static boolean isLocked(Rule rule) {
		State s = contextStates().get(stateKey(rule));
		return s != null && s.locked;
	}

	public static void onSetValue(String id, String value) {
		State s = getOrCreate(id);
		s.value = value;
		s.known = true;
		save();
	}

	public static void onSetDefault(String id, String value) {
		State s = getOrCreate(id);
		s.value = value;
		s.known = true;
		s.locked = true;
		save();
	}

	public static void onRemoveDefault(String id) {
		State s = getOrCreate(id);
		s.locked = false;
		save();
	}

	/** 发起查询，等待聊天栏的当前值回复 */
	public static void beginQuery(String id) {
		pendingQueryId = id;
		pendingContext = FakePlayerStore.getContextKey();
		pendingQueryTime = System.currentTimeMillis();
	}

	public static boolean isQueryPending() {
		return pendingQueryId != null;
	}

	public static void clearPendingQuery() {
		pendingQueryId = null;
		pendingQueryTime = 0L;
	}

	private static synchronized void ensureFavoritesLoaded() {
		if (favorites != null) {
			return;
		}
		Set<String> loaded = new HashSet<>();
		if (Files.exists(FAV_FILE)) {
			try (Reader reader = Files.newBufferedReader(FAV_FILE, StandardCharsets.UTF_8)) {
				Set<String> d = GSON.fromJson(reader, new TypeToken<Set<String>>() {
				}.getType());
				if (d != null) {
					loaded = d;
				}
			} catch (Exception e) {
				CvcClient.LOGGER.warn("[CVC] 读取 Carpet 收藏失败: {}", e.getMessage());
			}
		}
		favorites = loaded;
	}

	private static synchronized void saveFavorites() {
		if (favorites == null) {
			return;
		}
		try {
			Files.createDirectories(FAV_FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FAV_FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(favorites, writer);
			}
		} catch (Exception e) {
			CvcClient.LOGGER.warn("[CVC] 保存 Carpet 收藏失败: {}", e.getMessage());
		}
	}

	private static String favKey(Rule rule) {
		return rule.manager.equals("carpet") ? rule.mod + ":" + rule.id : rule.manager + ":" + rule.id;
	}

	public static boolean isFavorite(Rule rule) {
		ensureFavoritesLoaded();
		return favorites.contains(favKey(rule));
	}

	public static void toggleFavorite(Rule rule) {
		ensureFavoritesLoaded();
		String key = favKey(rule);
		if (!favorites.remove(key)) {
			favorites.add(key);
		}
		saveFavorites();
	}

	public static List<Rule> getFavoriteRules() {
		ensureFavoritesLoaded();
		List<Rule> out = new ArrayList<>();
		for (Rule r : CarpetRuleStore.all()) {
			if (favorites.contains(favKey(r))) {
				out.add(r);
			}
		}
		return out;
	}

	/** 处理聊天消息：解析规则查询返回的 "... value (default/modified value)" 行 */
	public static void handleServerMessage(Component message) {
		if (message == null || pendingQueryId == null) {
			return;
		}
		if (System.currentTimeMillis() - pendingQueryTime > 5000L) {
			pendingQueryId = null;
			return;
		}
		String currentCtx = FakePlayerStore.getContextKey();
		if (pendingContext == null || currentCtx == null || !pendingContext.equals(currentCtx)) {
			pendingQueryId = null;
			return;
		}
		String text = message.getString();
		int idx = text.indexOf("(default value)");
		boolean modified = false;
		if (idx < 0) {
			idx = text.indexOf("(modified value)");
			modified = idx >= 0;
		}
		if (idx < 0) {
			return;
		}
		String before = text.substring(0, idx).trim();
		before = before.replaceAll("\u00A7.", "");
		int colon = Math.max(before.lastIndexOf(':'), before.lastIndexOf('：'));
		if (colon >= 0) {
			before = before.substring(colon + 1).trim();
		}
		if (before.matches("^[a-zA-Z]{2}\\s+.*")) {
			before = before.substring(before.indexOf(' ') + 1).trim();
		}
		if (before.isEmpty()) {
			return;
		}
		State s = getOrCreate(pendingQueryId);
		String queriedId = pendingQueryId;
		s.value = before;
		s.known = true;
		pendingQueryId = null;
		pendingQueryTime = 0L;
		save();
		CvcClient.LOGGER.info("[CVC] 同步 Carpet 规则状态: {} = {} {}", queriedId, s.value,
				modified ? "(modified)" : "(default)");
	}

	/** 列表右侧显示的状态文本 */
	public static String statusText(Rule rule) {
		String value = getValue(rule);
		if (value == null) {
			value = "";
		}
		String display;
		if ("bool".equals(rule.type)) {
			if ("true".equalsIgnoreCase(value)) {
				display = "开";
			} else if ("false".equalsIgnoreCase(value)) {
				display = "关";
			} else if (value.isEmpty()) {
				display = "?";
			} else {
				display = value;
			}
		} else {
			display = value.isEmpty() ? "?" : value;
		}
		if (isLocked(rule)) {
			display += " 锁";
		}
		return display;
	}

	public static int statusColor(Rule rule) {
		if (isLocked(rule)) {
			return COLOR_LOCKED;
		}
		String value = getValue(rule);
		if ("bool".equals(rule.type)) {
			if ("true".equalsIgnoreCase(value)) {
				return isKnown(rule) ? COLOR_ON : COLOR_UNKNOWN;
			}
			if ("false".equalsIgnoreCase(value)) {
				return isKnown(rule) ? COLOR_OFF : COLOR_UNKNOWN;
			}
			return COLOR_UNKNOWN;
		}
		if (value == null || value.isEmpty()) {
			return COLOR_UNKNOWN;
		}
		return isKnown(rule) ? COLOR_VALUE : COLOR_UNKNOWN;
	}

	/** 详情面板中的状态文字（带同步来源说明） */
	public static String statusDetail(Rule rule) {
		String value = getValue(rule);
		String display;
		if ("bool".equals(rule.type)) {
			if ("true".equalsIgnoreCase(value)) {
				display = "开 (true)";
			} else if ("false".equalsIgnoreCase(value)) {
				display = "关 (false)";
			} else {
				display = value.isEmpty() ? "?" : value;
			}
		} else {
			display = value.isEmpty() ? "?" : value;
		}
		String suffix = isKnown(rule) ? " · 已同步" : " · 默认值";
		if (isLocked(rule)) {
			suffix += " · 已锁定";
		}
		return "状态: " + display + suffix;
	}
}
