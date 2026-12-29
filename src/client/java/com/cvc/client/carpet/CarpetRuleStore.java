package com.cvc.client.carpet;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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
		public String cat = "";
		public String name = "";
		public String desc = "";
		public String type = "string";
		@SerializedName("default")
		public String defaultVal = "";
		public List<String> options = new ArrayList<>();
	}

	/** 分类 key -> 短名（按钮显示） / 全名（标题显示） */
	public static final String[][] CATEGORIES = {
			{ "C1", "假人玩家", "假人与玩家管理" },
			{ "C2", "命令权限", "命令与权限" },
			{ "C3", "红石更新", "红石、更新与刻" },
			{ "C4", "刷怪生物", "刷怪、生物与实体" },
			{ "C5", "战斗附魔", "战斗、伤害与附魔/状态" },
			{ "C6", "村民农业", "村民、交易、繁殖与农业" },
			{ "C7", "物品合成", "物品、容器、背包与合成" },
			{ "C8", "方块交互", "方块交互、放置与破坏" },
			{ "C9", "世界载具", "世界、环境、传送门与载具" },
			{ "C10", "爆炸TNT", "爆炸与 TNT" },
			{ "C11", "性能区块", "性能优化与区块加载" },
			{ "C12", "生存机制", "生存便利与玩法机制" },
			{ "C13", "创造模式", "创造模式" },
			{ "C14", "旧版移植", "旧特性复刻与版本移植" },
			{ "C15", "修复兼容", "修复与兼容" },
			{ "C16", "调试显示", "调试、记录器与客户端显示" },
			{ "C17", "服务器其他", "服务器管理、协议与其他" },
			{ "CX", "扩展", "服务器扩展规则（自动识别）" },
	};

	/** 动态识别出的扩展规则分类 */
	public static final String EXT_CAT = "CX";

	private static List<Rule> rules = null;
	private static final Set<String> staticIds = new HashSet<>();
	private static final List<Rule> dynamicRules = new ArrayList<>();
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
						if (r.manager == null || r.manager.isBlank()) {
							r.manager = "carpet";
						}
						if (r.type == null) {
							r.type = "string";
						}
						if (r.defaultVal == null) {
							r.defaultVal = "";
						}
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
		r.cat = EXT_CAT;
		r.name = id;
		r.desc = "服务器端自动识别的 Carpet 扩展规则（暂无说明，可正常查询、设置和锁定）";
		r.type = "string";
		r.defaultVal = "";
		dynamicRules.add(r);
		if (manager.equals("carpet") && serverRuleIds != null) {
			serverRuleIds.add(id);
		}
		version++;
		return r;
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
		List<Rule> out = new ArrayList<>();
		for (Rule r : all()) {
			if (cat.equals(r.cat)) {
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
		for (String[] entry : CATEGORIES) {
			if (entry[0].equals(cat)) {
				return entry[1];
			}
		}
		return cat;
	}

	public static String categoryFullName(String cat) {
		for (String[] entry : CATEGORIES) {
			if (entry[0].equals(cat)) {
				return entry[2];
			}
		}
		return cat;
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
