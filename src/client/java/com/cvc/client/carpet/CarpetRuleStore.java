package com.cvc.client.carpet;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import com.cvc.client.CvcClient;

/**
 * Carpet 系（Carpet 本体 + org/tis/gugle/ams 扩展）规则元数据，
 * 来自构建时从各模组 jar 提取生成的 assets/carpet-visual-control/rules.json。
 */
public final class CarpetRuleStore {
	public static class Rule {
		public String id = "";
		public String manager = "carpet";
		public String mod = "";
		public List<String> categories = new ArrayList<>();
		public String name = "";
		public String desc = "";
		public String type = "string";
		@SerializedName("default")
		public String defaultVal = "";
		public List<String> options = new ArrayList<>();
	}

	public record Category(String key, String manager, String name) {
	}

	private static List<Rule> rules = null;
	private static final Set<String> staticIds = new HashSet<>();
	private static final List<Rule> dynamicRules = new ArrayList<>();
	private static final Map<String, Category> serverCategories = new LinkedHashMap<>();
	private static final Map<String, String> serverCategoryLabels = new HashMap<>();
	private static final Map<String, String> originalDescriptions = new HashMap<>();
	private static final Map<String, String> originalTypes = new HashMap<>();
	private static final Map<String, List<String>> originalOptions = new HashMap<>();
	/** 服务器 Tab 补全返回的规则 id 集合；为 null 表示尚未拿到服务器规则列表，不做过滤 */
	private static Set<String> serverRuleIds = null;
	private static int version = 0;

	private CarpetRuleStore() {
	}

	public static synchronized void ensureLoaded() {
		if (rules != null) {
			return;
		}
		List<Rule> loaded = new ArrayList<>();
		try (InputStream in = CarpetRuleStore.class.getClassLoader().getResourceAsStream("assets/carpet-visual-control/rules.json")) {
			if (in != null) {
				Rule[] arr = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Rule[].class);
				if (arr != null) {
					for (Rule r : arr) {
						if (r == null) {
							continue;
						}
						if (r.options == null) {
							r.options = new ArrayList<>();
						}
						r.categories = new ArrayList<>();
						if (r.manager == null || r.manager.isBlank()) {
							r.manager = "carpet";
						}
						if (r.type == null) {
							r.type = "string";
						}
						if (r.defaultVal == null) {
							r.defaultVal = "";
						}
						String key = ruleKey(r.manager, r.id);
						originalDescriptions.put(key, r.desc);
						originalTypes.put(key, r.type);
						originalOptions.put(key, new ArrayList<>(r.options));
						staticIds.add(r.id);
						loaded.add(r);
					}
				}
			} else {
				CvcClient.LOGGER.warn("[CVC] 找不到规则数据 assets/carpet-visual-control/rules.json");
			}
		} catch (Exception e) {
			CvcClient.LOGGER.warn("[CVC] 读取规则数据失败: {}", e.getMessage());
		}
		rules = loaded;
	}

	/** 规则集合（内置规则 + 当前服务器动态识别出的扩展规则）变化次数，界面用来判断是否要刷新 */
	public static int getVersion() {
		return version;
	}

	/** 是否是内置规则库里已有的规则 id */
	public static boolean hasStaticId(String id) {
		ensureLoaded();
		return staticIds.contains(id);
	}

	public static boolean hasRule(Rule rule) {
		ensureLoaded();
		if (rule == null) {
			return false;
		}
		for (Rule r : rules) {
			if (r.manager.equals(rule.manager) && r.id.equals(rule.id)) {
				return !r.manager.equals("carpet") || serverRuleIds == null || serverRuleIds.contains(r.id);
			}
		}
		for (Rule r : dynamicRules) {
			if (r.manager.equals(rule.manager) && r.id.equals(rule.id)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 用服务器「carpet 」补全返回的规则 id 列表过滤内置规则库：
	 * 服务器上不存在的内置规则（版本不一致、未安装对应扩展等）不再显示，
	 * 避免点进去查询/设置时服务端回复「未知的规则选项」。
	 */
	public static void setServerRuleIds(Set<String> ids) {
		ensureLoaded();
		if (ids == null || ids.isEmpty()) {
			return;
		}
		int overlap = 0;
		for (String id : ids) {
			if (staticIds.contains(id)) {
				overlap++;
			}
		}
		if (overlap < 10) {
			// 补全结果不像完整规则列表（可能权限不足或服务端不提供规则补全），不启用过滤
			CvcClient.LOGGER.info("[CVC] Carpet 规则补全返回 {} 条、与内置库重合 {} 条，忽略按服务器过滤",
					ids.size(), overlap);
			return;
		}
		Set<String> next = new HashSet<>(ids);
		if (serverRuleIds != null && serverRuleIds.equals(next)) {
			return;
		}
		serverRuleIds = next;
		int hidden = 0;
		for (String id : staticIds) {
			if (!next.contains(id)) {
				hidden++;
			}
		}
		CvcClient.LOGGER.info("[CVC] 按服务器规则列表过滤：服务器识别 {} 条，隐藏 {} 条内置规则",
				overlap, hidden);
		version++;
		CarpetRuleCache.markDirty();
	}

	/** 动态识别出一条服务器上的扩展规则；已存在返回 null */
	public static Rule addDynamic(String manager, String id) {
		ensureLoaded();
		if (manager == null || manager.isBlank() || id == null || id.isBlank()
				|| (manager.equals("carpet") && staticIds.contains(id))) {
			return null;
		}
		for (Rule r : dynamicRules) {
			if (r.manager.equals(manager) && r.id.equals(id)) {
				return null;
			}
		}
		Rule r = new Rule();
		r.id = id;
		r.manager = manager;
		r.mod = manager.equals("carpet") ? "ext" : manager;
		r.name = id;
		r.desc = "服务器端自动识别的 Carpet 扩展规则（暂无说明，可正常查询、设置和锁定）";
		r.type = "string";
		r.defaultVal = "";
		dynamicRules.add(r);
		if (manager.equals("carpet") && serverRuleIds != null) {
			serverRuleIds.add(id);
		}
		version++;
		CarpetRuleCache.markDirty();
		return r;
	}

	public static List<Category> categories() {
		ensureLoaded();
		return Collections.unmodifiableList(new ArrayList<>(serverCategories.values()));
	}

	public static boolean isServerCategory(String categoryKey) {
		return serverCategories.containsKey(categoryKey);
	}

	public static void setServerCategoryLabel(String manager, String category, String label) {
		if (manager == null || manager.isBlank() || category == null || category.isBlank()
				|| label == null || label.isBlank()) {
			return;
		}
		String key = categoryKey(manager, category);
		Category item = new Category(key, manager, category);
		boolean changed = serverCategories.putIfAbsent(key, item) == null;
		String cleanLabel = label.trim();
		if (cleanLabel.startsWith("[") && cleanLabel.endsWith("]") && cleanLabel.length() > 2) {
			cleanLabel = cleanLabel.substring(1, cleanLabel.length() - 1).trim();
		}
		if (!cleanLabel.isEmpty() && !cleanLabel.equals(serverCategoryLabels.put(key, cleanLabel))) {
			changed = true;
		}
		if (changed) {
			version++;
			CarpetRuleCache.markDirty();
		}
	}

	public static void setServerCategories(String manager, List<String> categories) {
		Map<String, Category> next = new LinkedHashMap<>(serverCategories);
		next.entrySet().removeIf(entry -> entry.getValue().manager().equals(manager));
		if (categories != null) {
			for (String category : categories) {
				String value = category == null ? "" : category.trim();
				if (!value.isEmpty() && !value.equalsIgnoreCase("defaults")) {
					Category item = new Category(categoryKey(manager, value), manager, value);
					next.put(item.key(), item);
				}
			}
		}
		if (!serverCategories.equals(next)) {
			serverCategories.clear();
			serverCategories.putAll(next);
			version++;
			CarpetRuleCache.markDirty();
		}
	}

	/** 把 Carpet 分类列表中的规则行映射回服务器分类。 */
	public static void assignServerCategoryFromListing(String manager, String category, String text) {
		if (category == null || category.isBlank() || text == null || text.isBlank()) {
			return;
		}
		boolean changed = false;
		for (Rule rule : all()) {
			if (!rule.manager.equals(manager) || !containsRuleId(text, rule.id)) {
				continue;
			}
			if (!rule.categories.contains(category)) {
				rule.categories.add(category);
				changed = true;
			}
		}
		if (changed) {
			Category item = new Category(categoryKey(manager, category), manager, category);
			serverCategories.putIfAbsent(item.key(), item);
			version++;
			CarpetRuleCache.markDirty();
		}
	}

	/** 将 Carpet 规则详情回复中的描述、Tags 和选项合并到对应规则。 */
	public static void updateServerDetails(Rule rule, String description, List<String> categories,
			List<String> options) {
		if (rule == null) {
			return;
		}
		boolean changed = false;
		if (description != null && !description.isBlank() && !description.equals(rule.desc)) {
			rule.desc = description;
			changed = true;
		}
		if (categories != null) {
			List<String> next = new ArrayList<>();
			for (String category : categories) {
				String canonical = resolveCategoryName(rule.manager, category);
				if (canonical != null && !next.contains(canonical)) {
					next.add(canonical);
				}
			}
			if ((!next.isEmpty() || categories.isEmpty()) && !rule.categories.equals(next)) {
				rule.categories = next;
				changed = true;
			}
		}
		if (options != null) {
			List<String> next = new ArrayList<>();
			for (String option : options) {
				if (option != null && !option.isBlank() && !next.contains(option)) {
					next.add(option);
				}
			}
			String nextType = next.contains("true") && next.contains("false") ? "bool" : "string";
			if (!rule.options.equals(next) || !rule.type.equals(nextType)) {
				rule.options = next;
				rule.type = nextType;
				changed = true;
			}
		}
		if (changed) {
			version++;
			CarpetRuleCache.markDirty();
		}
	}

	private static String resolveCategoryName(String manager, String category) {
		if (category == null || category.isBlank()) {
			return null;
		}
		Category exact = serverCategories.get(categoryKey(manager, category));
		if (exact != null) {
			return exact.name();
		}
		for (Category known : serverCategories.values()) {
			if (known.manager().equals(manager) && category.equals(serverCategoryLabels.get(known.key()))) {
				return known.name();
			}
		}
		return null;
	}

	/** 把补全得到的可选取值写入动态规则（含 true/false 时按布尔规则处理） */
	public static void updateDynamicOptions(String manager, String id, List<String> options) {
		ensureLoaded();
		Rule target = null;
		for (Rule r : dynamicRules) {
			if (r.manager.equals(manager) && r.id.equals(id)) {
				target = r;
				break;
			}
		}
		if (target == null || options == null) {
			return;
		}
		List<String> cleaned = new ArrayList<>();
		for (String opt : options) {
			if (opt != null && !opt.isBlank() && !cleaned.contains(opt)) {
				cleaned.add(opt);
			}
		}
		boolean bool = cleaned.contains("true") && cleaned.contains("false");
		String newType = bool ? "bool" : "string";
		if (newType.equals(target.type) && target.options.equals(cleaned)) {
			return;
		}
		target.type = newType;
		target.options.clear();
		target.options.addAll(cleaned);
		version++;
		CarpetRuleCache.markDirty();
	}

	/** 导出当前扫描识别出的规则元数据，供 CarpetRuleCache 持久化 */
	static synchronized CarpetRuleCache.DiscoverySnapshot captureCacheSnapshot() {
		ensureLoaded();
		CarpetRuleCache.DiscoverySnapshot snapshot = new CarpetRuleCache.DiscoverySnapshot();
		snapshot.hasRuleFilter = serverRuleIds != null;
		if (serverRuleIds != null) {
			snapshot.serverRuleIds = new ArrayList<>(serverRuleIds);
		}
		for (Rule r : dynamicRules) {
			CarpetRuleCache.CachedRule cached = new CarpetRuleCache.CachedRule();
			cached.manager = r.manager;
			cached.id = r.id;
			cached.mod = r.mod;
			cached.name = r.name;
			cached.desc = r.desc;
			cached.type = r.type;
			cached.defaultVal = r.defaultVal;
			cached.options = new ArrayList<>(r.options);
			cached.categories = new ArrayList<>(r.categories);
			snapshot.dynamicRules.add(cached);
		}
		for (Category category : serverCategories.values()) {
			CarpetRuleCache.CachedCategory cached = new CarpetRuleCache.CachedCategory();
			cached.key = category.key();
			cached.manager = category.manager();
			cached.name = category.name();
			snapshot.categories.add(cached);
		}
		snapshot.categoryLabels.putAll(serverCategoryLabels);
		for (Rule r : rules) {
			String key = ruleKey(r.manager, r.id);
			String originalDesc = originalDescriptions.getOrDefault(key, r.desc);
			String originalType = originalTypes.getOrDefault(key, r.type);
			List<String> originalOptionList = originalOptions.getOrDefault(key, r.options);
			boolean changed = !r.desc.equals(originalDesc) || !r.type.equals(originalType)
					|| !r.options.equals(originalOptionList) || !r.categories.isEmpty();
			if (changed) {
				CarpetRuleCache.RuleOverride override = new CarpetRuleCache.RuleOverride();
				override.key = key;
				override.desc = r.desc;
				override.type = r.type;
				override.options = new ArrayList<>(r.options);
				override.categories = new ArrayList<>(r.categories);
				snapshot.ruleOverrides.add(override);
			}
		}
		return snapshot;
	}

	/** 用缓存的扫描结果恢复规则元数据（先回到内置默认状态再覆盖） */
	static synchronized void applyCacheSnapshot(CarpetRuleCache.DiscoverySnapshot snapshot) {
		ensureLoaded();
		if (snapshot == null) {
			return;
		}
		dynamicRules.clear();
		serverCategories.clear();
		serverCategoryLabels.clear();
		if (snapshot.categoryLabels != null) {
			for (Map.Entry<String, String> entry : snapshot.categoryLabels.entrySet()) {
				if (entry.getKey() != null && entry.getValue() != null) {
					serverCategoryLabels.put(entry.getKey(), entry.getValue());
				}
			}
		}
		if (snapshot.categories != null) {
			for (CarpetRuleCache.CachedCategory cached : snapshot.categories) {
				if (cached == null || cached.key == null || cached.key.isBlank()) {
					continue;
				}
				String manager = cached.manager == null || cached.manager.isBlank() ? "carpet" : cached.manager;
				String name = cached.name == null ? "" : cached.name;
				serverCategories.put(cached.key, new Category(cached.key, manager, name));
			}
		}
		for (Rule rule : rules) {
			String key = ruleKey(rule.manager, rule.id);
			rule.categories = new ArrayList<>();
			rule.desc = originalDescriptions.getOrDefault(key, rule.desc);
			rule.type = originalTypes.getOrDefault(key, rule.type);
			rule.options = new ArrayList<>(originalOptions.getOrDefault(key, Collections.emptyList()));
		}
		serverRuleIds = null;
		if (snapshot.hasRuleFilter && snapshot.serverRuleIds != null && !snapshot.serverRuleIds.isEmpty()) {
			Set<String> ids = new HashSet<>(snapshot.serverRuleIds);
			int overlap = 0;
			for (String id : ids) {
				if (staticIds.contains(id)) {
					overlap++;
				}
			}
			// 与扫描完成时的判定保持一致，避免异常缓存导致内置规则被全部隐藏
			if (overlap >= 10) {
				serverRuleIds = ids;
			}
		}
		if (snapshot.dynamicRules != null) {
			for (CarpetRuleCache.CachedRule cached : snapshot.dynamicRules) {
				if (cached == null || cached.manager == null || cached.manager.isBlank()
						|| cached.id == null || cached.id.isBlank()) {
					continue;
				}
				if (cached.manager.equals("carpet") && staticIds.contains(cached.id)) {
					continue;
				}
				Rule rule = new Rule();
				rule.manager = cached.manager;
				rule.id = cached.id;
				rule.mod = cached.mod == null || cached.mod.isBlank()
						? (cached.manager.equals("carpet") ? "ext" : cached.manager) : cached.mod;
				rule.name = cached.name == null || cached.name.isBlank() ? cached.id : cached.name;
				rule.desc = cached.desc == null ? "" : cached.desc;
				rule.type = cached.type == null || cached.type.isBlank() ? "string" : cached.type;
				rule.defaultVal = cached.defaultVal == null ? "" : cached.defaultVal;
				rule.options = cached.options == null ? new ArrayList<>() : new ArrayList<>(cached.options);
				rule.categories = cached.categories == null ? new ArrayList<>() : new ArrayList<>(cached.categories);
				dynamicRules.add(rule);
				if (rule.manager.equals("carpet") && serverRuleIds != null) {
					serverRuleIds.add(rule.id);
				}
			}
		}
		if (snapshot.ruleOverrides != null) {
			Map<String, Rule> byKey = new HashMap<>();
			for (Rule rule : rules) {
				byKey.put(ruleKey(rule.manager, rule.id), rule);
			}
			for (CarpetRuleCache.RuleOverride override : snapshot.ruleOverrides) {
				if (override == null || override.key == null) {
					continue;
				}
				Rule rule = byKey.get(override.key);
				if (rule == null) {
					continue;
				}
				if (override.desc != null) {
					rule.desc = override.desc;
				}
				if (override.type != null && !override.type.isBlank()) {
					rule.type = override.type;
				}
				if (override.options != null) {
					rule.options = new ArrayList<>(override.options);
				}
				if (override.categories != null) {
					rule.categories = new ArrayList<>(override.categories);
				}
			}
		}
		version++;
	}

	/** 切换服务器/重连时清空上次识别出的扩展规则和服务器规则过滤 */
	public static void clearDynamic() {
		boolean changed = false;
		if (!dynamicRules.isEmpty()) {
			dynamicRules.clear();
			changed = true;
		}
		if (serverRuleIds != null) {
			serverRuleIds = null;
			changed = true;
		}
		if (!serverCategories.isEmpty()) {
			serverCategories.clear();
			changed = true;
		}
		if (!serverCategoryLabels.isEmpty()) {
			serverCategoryLabels.clear();
			changed = true;
		}
		if (rules != null) {
			for (Rule rule : rules) {
				String key = ruleKey(rule.manager, rule.id);
				rule.categories.clear();
				rule.desc = originalDescriptions.getOrDefault(key, rule.desc);
				rule.type = originalTypes.getOrDefault(key, rule.type);
				rule.options = new ArrayList<>(originalOptions.getOrDefault(key, rule.options));
			}
		}
		if (changed) {
			version++;
		}
	}

	public static List<Rule> all() {
		ensureLoaded();
		List<Rule> out = new ArrayList<>(rules.size() + dynamicRules.size());
		for (Rule r : rules) {
			if (!r.manager.equals("carpet") || serverRuleIds == null || serverRuleIds.contains(r.id)) {
				out.add(r);
			}
		}
		out.addAll(dynamicRules);
		return Collections.unmodifiableList(out);
	}

	public static List<Rule> byCategory(String cat) {
		ensureLoaded();
		Category category = serverCategories.get(cat);
		if (category == null) {
			return Collections.emptyList();
		}
		List<Rule> out = new ArrayList<>();
		for (Rule r : all()) {
			if (r.manager.equals(category.manager()) && r.categories.contains(category.name())) {
				out.add(r);
			}
		}
		return out;
	}

	public static List<Rule> search(String query) {
		ensureLoaded();
		String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		if (q.isEmpty()) {
			return Collections.emptyList();
		}
		List<Rule> out = new ArrayList<>();
		for (Rule r : all()) {
			if (r.id.toLowerCase(Locale.ROOT).contains(q)
					|| r.name.toLowerCase(Locale.ROOT).contains(q)
					|| r.desc.toLowerCase(Locale.ROOT).contains(q)) {
				out.add(r);
			}
		}
		return out;
	}

	public static String categoryShortName(String cat) {
		Category category = serverCategories.get(cat);
		return category == null ? cat : categoryLabel(category);
	}

	public static String categoryFullName(String cat) {
		Category category = serverCategories.get(cat);
		return category == null ? cat : categoryLabel(category);
	}

	private static String categoryLabel(Category category) {
		String serverLabel = serverCategoryLabels.get(category.key());
		if (serverLabel != null && !serverLabel.isBlank()) {
			return serverLabel;
		}
		return category.manager().equals("carpet")
				? category.name()
				: modDisplayName(category.manager()) + " · " + category.name();
	}

	public static String categoryKey(String manager, String category) {
		return manager + ":" + category;
	}

	private static String ruleKey(String manager, String id) {
		return manager + ":" + id;
	}

	private static boolean containsRuleId(String text, String id) {
		return Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(id) + "(?![A-Za-z0-9_])")
				.matcher(text).find();
	}

	public static String modDisplayName(String mod) {
		switch (mod) {
			case "carpet":
				return "Carpet";
			case "org":
				return "Org";
			case "tis":
				return "TIS";
			case "gugle":
				return "GCA";
			case "ams":
				return "AMS";
			case "ext":
				return "扩展";
			default:
				return mod;
		}
	}

	/** 该规则可点击的选项（bool 未显式给出选项时默认 true/false） */
	public static List<String> effectiveOptions(Rule rule) {
		if (rule.options != null && !rule.options.isEmpty()) {
			return rule.options;
		}
		if ("bool".equals(rule.type)) {
			return Arrays.asList("true", "false");
		}
		return Collections.emptyList();
	}
}
