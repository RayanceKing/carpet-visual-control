package com.cvc.client.carpet;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import com.cvc.client.ConfigPaths;
import com.cvc.client.CvcClient;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * Carpet 规则扫描结果缓存：按服务器/单人存档保存自动识别出的规则管理器、
 * 规则 id 过滤、扩展规则、原生分类与规则详情，进入服务器时直接恢复，
 * 避免每次都要重新请求 Tab 补全扫描。
 * 管理器集合发生变化（例如服务端增删扩展模组）时自动失效并重新扫描。
 */
public final class CarpetRuleCache {
	public static final int SCHEMA = 1;
	private static final long SAVE_DEBOUNCE_MS = 1500L;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = ConfigPaths.configDir().resolve("carpet_rule_cache.json");

	/** 一条服务器动态识别的扩展规则 */
	public static class CachedRule {
		public String manager = "carpet";
		public String id = "";
		public String mod = "";
		public String name = "";
		public String desc = "";
		public String type = "string";
		public String defaultVal = "";
		public List<String> options = new ArrayList<>();
		public List<String> categories = new ArrayList<>();
	}

	/** 服务器原生分类（含标签） */
	public static class CachedCategory {
		public String key = "";
		public String manager = "carpet";
		public String name = "";
	}

	/** 内置静态规则被服务器详情覆盖后的结果 */
	public static class RuleOverride {
		public String key = "";
		public String desc = "";
		public String type = "string";
		public List<String> options = new ArrayList<>();
		public List<String> categories = new ArrayList<>();
	}

	/** 单个服务器/存档的扫描结果快照 */
	public static class DiscoverySnapshot {
		public int schema = SCHEMA;
		public long savedAt = 0L;
		public List<String> managers = new ArrayList<>();
		public boolean hasRuleFilter = false;
		public List<String> serverRuleIds = new ArrayList<>();
		public List<CachedRule> dynamicRules = new ArrayList<>();
		public List<CachedCategory> categories = new ArrayList<>();
		public Map<String, String> categoryLabels = new LinkedHashMap<>();
		public List<RuleOverride> ruleOverrides = new ArrayList<>();
	}

	private static Map<String, DiscoverySnapshot> cache = null;
	/** 当前连接正在使用的缓存键与对应管理器列表；为 null 表示处于扫描阶段或未连接 */
	private static String activeKey = null;
	private static List<String> activeManagers = new ArrayList<>();
	private static boolean dirty = false;
	private static long dirtySince = 0L;

	private CarpetRuleCache() {
	}

	private static synchronized void ensureLoaded() {
		if (cache != null) {
			return;
		}
		Map<String, DiscoverySnapshot> loaded = new LinkedHashMap<>();
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
				Map<String, DiscoverySnapshot> d = GSON.fromJson(reader,
						new TypeToken<Map<String, DiscoverySnapshot>>() {
						}.getType());
				if (d != null) {
					loaded.putAll(d);
				}
			} catch (Exception e) {
				CvcClient.LOGGER.warn("[CVC] 读取 Carpet 规则缓存失败: {}", e.getMessage());
			}
		}
		cache = loaded;
	}

	private static synchronized void save() {
		if (cache == null) {
			return;
		}
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(cache, writer);
			}
		} catch (Exception e) {
			CvcClient.LOGGER.warn("[CVC] 保存 Carpet 规则缓存失败: {}", e.getMessage());
		}
	}

	private static boolean sameManagers(List<String> cached, Set<String> current) {
		if (cached == null) {
			return false;
		}
		if (cached.size() != current.size()) {
			return false;
		}
		for (String manager : cached) {
			if (!current.contains(manager)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * 尝试用缓存恢复当前服务器/存档的规则元数据；缓存缺失、格式过期或
	 * 规则管理器集合与当前指令树不一致时返回 false，由调用方重新扫描。
	 */
	public static synchronized boolean tryRestore(Set<String> currentManagers) {
		String key = FakePlayerStore.getContextKey();
		if (key == null || currentManagers == null || currentManagers.isEmpty()) {
			return false;
		}
		ensureLoaded();
		DiscoverySnapshot snapshot = cache.get(key);
		if (snapshot == null || snapshot.schema != SCHEMA) {
			return false;
		}
		if (!sameManagers(snapshot.managers, currentManagers)) {
			CvcClient.LOGGER.info("[CVC] {} 的 Carpet 规则管理器与缓存不一致（缓存 {}，当前 {}），重新扫描",
					key, snapshot.managers, currentManagers);
			// 只从内存移除，重新扫描成功后覆盖写入；中途退出时旧缓存仍会在下次触发重新扫描
			cache.remove(key);
			return false;
		}
		CarpetRuleStore.applyCacheSnapshot(snapshot);
		activeKey = key;
		activeManagers = new ArrayList<>(snapshot.managers);
		dirty = false;
		CvcClient.LOGGER.info("[CVC] 已从缓存恢复 {} 的 Carpet 规则数据：{} 条扩展规则、{} 个分类",
				key, snapshot.dynamicRules == null ? 0 : snapshot.dynamicRules.size(),
				snapshot.categories == null ? 0 : snapshot.categories.size());
		return true;
	}

	/** 扫描完成后保存当前扫描结果；服务器未安装 Carpet 时不保存 */
	public static synchronized void saveCurrent(Set<String> managers) {
		String key = FakePlayerStore.getContextKey();
		if (key == null || managers == null || managers.isEmpty()) {
			return;
		}
		ensureLoaded();
		DiscoverySnapshot snapshot = CarpetRuleStore.captureCacheSnapshot();
		snapshot.managers = new ArrayList<>(managers);
		snapshot.savedAt = System.currentTimeMillis();
		cache.put(key, snapshot);
		activeKey = key;
		activeManagers = new ArrayList<>(managers);
		dirty = false;
		save();
		CvcClient.LOGGER.info("[CVC] 已缓存 {} 的 Carpet 规则扫描结果（{} 条扩展规则、{} 个分类）",
				key, snapshot.dynamicRules.size(), snapshot.categories.size());
	}

	/** 规则元数据有变化（如查询规则详情、读取分类列表）时标记待落盘 */
	public static synchronized void markDirty() {
		if (activeKey == null) {
			return;
		}
		if (!dirty) {
			dirtySince = System.currentTimeMillis();
		}
		dirty = true;
	}

	/** 每 tick 调用：变化后延迟落盘，避免频繁写磁盘 */
	public static synchronized void tick() {
		if (activeKey == null || !dirty) {
			return;
		}
		if (System.currentTimeMillis() - dirtySince < SAVE_DEBOUNCE_MS) {
			return;
		}
		flush();
	}

	/** 离开存档/切换服务器前：把尚未落盘的变更保存到旧连接对应的缓存，并解除当前缓存上下文 */
	public static synchronized void flushBeforeDisconnect() {
		if (activeKey != null && dirty) {
			flush();
		}
		activeKey = null;
		activeManagers = new ArrayList<>();
		dirty = false;
	}

	private static void flush() {
		if (activeKey == null || activeManagers.isEmpty()) {
			return;
		}
		ensureLoaded();
		DiscoverySnapshot snapshot = CarpetRuleStore.captureCacheSnapshot();
		snapshot.managers = new ArrayList<>(activeManagers);
		snapshot.savedAt = System.currentTimeMillis();
		cache.put(activeKey, snapshot);
		dirty = false;
		save();
	}
}
