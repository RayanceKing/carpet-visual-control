package com.cvc.client.command;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 指令库的注释生成：
 * 优先用内置的常见模组/指令词典给出中文说明，未收录的服务器自定义指令按子命令关键词和参数名自动拼接一句说明。
 */
public final class CommandNotes {
	private static final Pattern PARAM = Pattern.compile("<([^<>]+)>");

	private static final Map<String, String> GROUP_NOTES = new HashMap<>();
	private static final Map<String, String> GENERIC_ACTIONS = new HashMap<>();
	private static final Map<String, String> PARAM_NOTES = new HashMap<>();

	static {
		GROUP_NOTES.put("player", "Carpet 假人：控制假人的上线、动作、移动和物品栏");
		GROUP_NOTES.put("playerManager", "carpet-org-addition 假人管理：保存、上线、分组假人");
		GROUP_NOTES.put("bot", "服务器假人管理插件：增删假人、分组与批量上下线");
		GROUP_NOTES.put("carpet", "Carpet 规则：查询 / 设置 / 锁定规则");
		GROUP_NOTES.put("music", "AllMusic 点歌：搜索、点歌、歌单、投票与播放控制");
		GROUP_NOTES.put("musicapi", "AllMusic 点歌扩展接口");
		GROUP_NOTES.put("data", "原版 NBT 数据：读取 / 修改实体、方块、存储");
		GROUP_NOTES.put("script", "Carpet 脚本引擎：运行 / 加载表达式脚本");
		GROUP_NOTES.put("spawn", "Carpet 系刷怪调试：生成追踪、测试与刷怪率");
		GROUP_NOTES.put("test", "原版游戏测试框架：运行 / 重置 / 验证测试");
		GROUP_NOTES.put("playerAction", "carpet-org-addition 假人自动操作：整理、合成、交易等");
		GROUP_NOTES.put("audioplayer", "服务端音频播放器：通过 URL / 文件播放自定义音频");
		GROUP_NOTES.put("jech", "JEI 中文搜索扩展：拼音 / 汉字搜索");
		GROUP_NOTES.put("jade", "Jade 信息显示相关");
		GROUP_NOTES.put("jadec", "Jade 客户端选项相关");
		GROUP_NOTES.put("voicechat", "Simple Voice Chat 语音聊天管理");
		GROUP_NOTES.put("servux", "Servux 服务端数据同步（Litematica / MiniHUD 等）");
		GROUP_NOTES.put("syncmatica", "Syncmatica 投影共享同步");
		GROUP_NOTES.put("flashback", "Flashback 回放管理");
		GROUP_NOTES.put("voxy", "Voxy 远距离渲染相关");
		GROUP_NOTES.put("xpTransfer", "经验转移相关指令");
		GROUP_NOTES.put("mail", "离线邮件 / 留言相关指令");
		GROUP_NOTES.put("dictionary", "词典 / 词条查询相关");
		GROUP_NOTES.put("function", "服务器函数相关指令");
		GROUP_NOTES.put("loc", "位置 / 坐标记录相关");
		GROUP_NOTES.put("locations", "位置 / 地标管理相关");
		GROUP_NOTES.put("mail", "离线邮件相关指令");
		GROUP_NOTES.put("navigate", "寻路 / 导航相关");
		GROUP_NOTES.put("lifetime", "实体存活时间 / 统计相关");
		GROUP_NOTES.put("finder", "查找 / 定位工具");
		GROUP_NOTES.put("clientfinder", "客户端查找工具");
		GROUP_NOTES.put("todo", "待办列表相关");
		GROUP_NOTES.put("draw", "区域 / 图形绘制工具");
		GROUP_NOTES.put("info", "信息查询工具");
		GROUP_NOTES.put("refresh", "刷新 / 重载相关");
		GROUP_NOTES.put("sleep", "睡觉 / 跳过夜晚相关");
		GROUP_NOTES.put("spectator", "旁观模式相关");
		GROUP_NOTES.put("speedtest", "网络测速相关");
		GROUP_NOTES.put("tick", "游戏刻控制相关");
		GROUP_NOTES.put("highlight", "高亮显示相关");
		GROUP_NOTES.put("log", "日志记录相关");
		GROUP_NOTES.put("orange", "服务器自定义功能（orange）");
		GROUP_NOTES.put("profile", "玩家档案相关");
		GROUP_NOTES.put("track", "追踪相关");
		GROUP_NOTES.put("whereis", "查询玩家 / 实体位置");
		GROUP_NOTES.put("return", "返回 / 回溯相关");
		GROUP_NOTES.put("sit", "让玩家 / 假人坐下");
		GROUP_NOTES.put("removeentity", "移除指定实体");
		GROUP_NOTES.put("raycast", "射线检测调试");
		GROUP_NOTES.put("ruleSearch", "搜索 Carpet 规则");
		GROUP_NOTES.put("minimotd", "服务器 MOTD 相关");
		GROUP_NOTES.put("mhudparty", "MiniHUD 队伍相关");
		GROUP_NOTES.put("jecharacters", "JEI 中文字符搜索");
		GROUP_NOTES.put("fabric-command-api-v2:client", "Fabric 指令 API 客户端测试指令");
		GROUP_NOTES.put("fcc", "Fabric 客户端指令");
		GROUP_NOTES.put("killMe", "自杀 / 击杀自己");

		GENERIC_ACTIONS.put("add", "添加");
		GENERIC_ACTIONS.put("create", "创建");
		GENERIC_ACTIONS.put("remove", "移除");
		GENERIC_ACTIONS.put("delete", "删除");
		GENERIC_ACTIONS.put("clear", "清空");
		GENERIC_ACTIONS.put("reset", "重置");
		GENERIC_ACTIONS.put("list", "列出列表");
		GENERIC_ACTIONS.put("show", "显示信息");
		GENERIC_ACTIONS.put("info", "查看信息");
		GENERIC_ACTIONS.put("set", "设置");
		GENERIC_ACTIONS.put("get", "获取");
		GENERIC_ACTIONS.put("query", "查询");
		GENERIC_ACTIONS.put("search", "搜索");
		GENERIC_ACTIONS.put("load", "加载 / 上线");
		GENERIC_ACTIONS.put("unload", "卸载 / 下线");
		GENERIC_ACTIONS.put("save", "保存");
		GENERIC_ACTIONS.put("start", "开始");
		GENERIC_ACTIONS.put("stop", "停止");
		GENERIC_ACTIONS.put("enable", "开启");
		GENERIC_ACTIONS.put("disable", "关闭");
		GENERIC_ACTIONS.put("reload", "重新加载");
		GENERIC_ACTIONS.put("refresh", "刷新");
		GENERIC_ACTIONS.put("run", "运行");
		GENERIC_ACTIONS.put("sync", "同步");
		GENERIC_ACTIONS.put("send", "发送");
		GENERIC_ACTIONS.put("open", "打开");
		GENERIC_ACTIONS.put("close", "关闭");
		GENERIC_ACTIONS.put("spawn", "生成");
		GENERIC_ACTIONS.put("kill", "击杀 / 离线");
		GENERIC_ACTIONS.put("teleport", "传送");
		GENERIC_ACTIONS.put("tp", "传送");
		GENERIC_ACTIONS.put("join", "加入");
		GENERIC_ACTIONS.put("leave", "离开");
		GENERIC_ACTIONS.put("vote", "投票");
		GENERIC_ACTIONS.put("play", "播放");
		GENERIC_ACTIONS.put("pause", "暂停");
		GENERIC_ACTIONS.put("give", "给予");
		GENERIC_ACTIONS.put("help", "查看帮助");
		GENERIC_ACTIONS.put("test", "测试");
		GENERIC_ACTIONS.put("debug", "调试");

		PARAM_NOTES.put("player", "玩家名");
		PARAM_NOTES.put("name", "名称");
		PARAM_NOTES.put("target", "目标（实体/方块/坐标等，取决于指令）");
		PARAM_NOTES.put("source", "来源");
		PARAM_NOTES.put("ticks", "tick 数");
		PARAM_NOTES.put("delay", "延迟 tick");
		PARAM_NOTES.put("delayed", "延迟 tick");
		PARAM_NOTES.put("interval", "间隔 tick");
		PARAM_NOTES.put("pertick", "每 tick 执行");
		PARAM_NOTES.put("value", "取值");
		PARAM_NOTES.put("rule", "规则 id");
		PARAM_NOTES.put("tag", "标签过滤");
		PARAM_NOTES.put("args", "指令参数（原样传入）");
		PARAM_NOTES.put("page", "页码");
		PARAM_NOTES.put("count", "数量");
		PARAM_NOTES.put("amount", "数量");
		PARAM_NOTES.put("index", "序号 / 槽位");
		PARAM_NOTES.put("slot", "快捷栏 / 物品栏槽位");
		PARAM_NOTES.put("pos", "坐标");
		PARAM_NOTES.put("position", "坐标");
		PARAM_NOTES.put("origin", "原点坐标");
		PARAM_NOTES.put("from", "起点坐标");
		PARAM_NOTES.put("to", "终点坐标");
		PARAM_NOTES.put("start", "开始值 / 起点");
		PARAM_NOTES.put("end", "结束值 / 终点");
		PARAM_NOTES.put("item", "物品 id");
		PARAM_NOTES.put("item1", "合成栏物品 1");
		PARAM_NOTES.put("item2", "合成栏物品 2");
		PARAM_NOTES.put("item3", "合成栏物品 3");
		PARAM_NOTES.put("item4", "合成栏物品 4");
		PARAM_NOTES.put("item5", "合成栏物品 5");
		PARAM_NOTES.put("item6", "合成栏物品 6");
		PARAM_NOTES.put("item7", "合成栏物品 7");
		PARAM_NOTES.put("item8", "合成栏物品 8");
		PARAM_NOTES.put("item9", "合成栏物品 9");
		PARAM_NOTES.put("group", "分组名");
		PARAM_NOTES.put("bot", "假人名称");
		PARAM_NOTES.put("desc", "描述文字");
		PARAM_NOTES.put("filter", "过滤条件");
		PARAM_NOTES.put("keyword", "关键词");
		PARAM_NOTES.put("query", "关键词");
		PARAM_NOTES.put("comment", "备注");
		PARAM_NOTES.put("expr", "表达式");
		PARAM_NOTES.put("call", "函数名");
		PARAM_NOTES.put("arguments", "函数参数");
		PARAM_NOTES.put("url", "链接地址");
		PARAM_NOTES.put("type", "类型");
		PARAM_NOTES.put("mode", "模式");
		PARAM_NOTES.put("dimension", "维度");
		PARAM_NOTES.put("gamemode", "游戏模式");
		PARAM_NOTES.put("rotation", "朝向 / 旋转");
		PARAM_NOTES.put("direction", "方向");
		PARAM_NOTES.put("button", "鼠标按键");
		PARAM_NOTES.put("prefix", "前缀");
		PARAM_NOTES.put("autologin", "自动上线开关");
		PARAM_NOTES.put("threshold", "阈值");
		PARAM_NOTES.put("load", "是否上线");
		PARAM_NOTES.put("dropother", "其余物品是否丢弃");
		PARAM_NOTES.put("morecontainer", "是否搜索更多容器");
		PARAM_NOTES.put("this", "当前容器槽位");
		PARAM_NOTES.put("other", "目标容器槽位");
		PARAM_NOTES.put("targetpath", "目标 NBT 路径");
		PARAM_NOTES.put("sourcepath", "来源 NBT 路径");
		PARAM_NOTES.put("targetpos", "目标坐标");
		PARAM_NOTES.put("sourcepos", "来源坐标");
		PARAM_NOTES.put("path", "NBT 路径");
		PARAM_NOTES.put("nbt", "NBT 数据（SNBT）");
		PARAM_NOTES.put("scale", "缩放比例");
		PARAM_NOTES.put("tests", "测试名");
		PARAM_NOTES.put("numberoftimes", "重复次数");
		PARAM_NOTES.put("untilfailed", "失败是否继续");
		PARAM_NOTES.put("rotationsteps", "旋转步数");
		PARAM_NOTES.put("testsperrow", "每行测试数");
		PARAM_NOTES.put("onlyrequiredtests", "仅必需测试");
		PARAM_NOTES.put("number", "数值");
		PARAM_NOTES.put("min", "最小值");
		PARAM_NOTES.put("max", "最大值");
		PARAM_NOTES.put("maxima", "最大值列表");
		PARAM_NOTES.put("mu", "均值");
		PARAM_NOTES.put("sigma", "标准差");
		PARAM_NOTES.put("deviation", "偏差");
		PARAM_NOTES.put("lower_bound", "下界");
		PARAM_NOTES.put("upper_bound", "上界");
	}

	private CommandNotes() {
	}

	/** 给指令库里的一条指令生成简短中文注释 */
	public static String note(CommandLibrary.Entry e) {
		return note(e == null ? "" : e.group, e == null ? "" : e.text);
	}

	public static String note(String group, String text) {
		String body = text == null ? "" : text.trim();
		String g = group == null ? "" : group;
		List<String> tokens = tokenize(body);
		Set<String> literals = new LinkedHashSet<>();
		for (String token : tokens) {
			if (!token.startsWith("<")) {
				literals.add(token.toLowerCase(Locale.ROOT));
			}
		}
		String base = GROUP_NOTES.getOrDefault(g, "服务器 /" + g + " 指令");
		Set<String> actions = new LinkedHashSet<>();
		switch (g) {
			case "player" -> playerActions(literals, actions);
			case "playerManager" -> playerManagerActions(literals, actions);
			case "bot" -> botActions(literals, actions);
			case "carpet" -> carpetActions(literals, actions);
			case "music" -> musicActions(literals, actions);
			case "data" -> dataActions(literals, actions);
			case "script" -> scriptActions(literals, actions);
			case "spawn" -> spawnActions(literals, actions);
			case "test" -> testActions(literals, actions);
			case "playerAction" -> playerActionActions(literals, actions);
			default -> genericActions(literals, actions);
		}
		StringBuilder sb = new StringBuilder(base);
		if (!actions.isEmpty()) {
			sb.append("：").append(String.join("、", actions));
		}
		String paramNote = paramNotes(g, body);
		if (!paramNote.isEmpty()) {
			sb.append("（").append(paramNote).append("）");
		}
		return sb.toString();
	}

	/**
	 * 该参数的占位是否表示假人/玩家名（且下方「关联假人」会自动替换它）。
	 * 只有假人相关指令组才是，其他指令里的 <name>/<player>/<target> 不代表假人。
	 */
	public static boolean isFakePlayerParam(String group, String paramName) {
		if (group == null || paramName == null) {
			return false;
		}
		String p = paramName.toLowerCase(Locale.ROOT);
		return switch (group) {
			case "player", "playerAction" -> p.equals("player");
			case "playerManager" -> p.equals("player") || p.equals("name");
			case "bot" -> p.equals("player");
			default -> false;
		};
	}

	/** 单个参数的要求说明（指令库参数区显示）；布尔参数提示点击选择 */
	public static String paramRequirement(String group, String paramName, boolean bool) {
		String name = paramName == null ? "" : paramName.trim();
		String key = name.toLowerCase(Locale.ROOT);
		String meaning;
		if (isFakePlayerParam(group, name)) {
			meaning = "playerManager".equals(group) ? "假人存档名" : "假人名";
		} else {
			meaning = PARAM_NOTES.get(key);
		}
		if (bool) {
			return (meaning != null ? meaning + "：" : "") + "true / false，点击切换";
		}
		return meaning != null ? meaning + "，手动输入" : "手动输入";
	}

	/** 参数说明提示，例如 "<rule>=规则 id，<value>=取值"；非假人指令不会把参数当成假人 */
	public static String paramHint(String group, String text) {
		String body = text == null ? "" : text.trim();
		String g = group == null ? "" : group;
		Matcher matcher = PARAM.matcher(body);
		Set<String> seen = new LinkedHashSet<>();
		List<String> parts = new ArrayList<>();
		while (matcher.find()) {
			String raw = matcher.group(1).trim();
			String token = matcher.group();
			if (raw.isEmpty() || !seen.add(token)) {
				continue;
			}
			String key = raw.toLowerCase(Locale.ROOT);
			String meaning = PARAM_NOTES.get(key);
			if (isFakePlayerParam(g, raw)) {
				meaning = g.equals("playerManager") ? "假人存档名（下方假人会替换）" : "假人名（下方假人会替换）";
			}
			if (parts.size() >= 6) {
				parts.add("...");
				break;
			}
			parts.add(meaning == null ? token : token + "=" + meaning);
		}
		if (parts.isEmpty()) {
			return "该指令没有参数";
		}
		return String.join("，", parts);
	}

	private static void playerActions(Set<String> tokens, Set<String> out) {
		if (tokens.contains("spawn")) {
			add(out, tokens.contains("at") ? "在指定坐标上线假人" : "上线假人");
		} else if (tokens.contains("kill")) {
			add(out, "让假人离线（击杀）");
		} else if (tokens.contains("rejoin")) {
			add(out, "让假人重新登录");
		} else if (tokens.contains("inventory")) {
			add(out, "打开假人背包");
		} else if (tokens.contains("enderchest")) {
			add(out, "打开假人末影箱");
		} else if (tokens.contains("stop")) {
			add(out, "停止假人的所有动作");
		} else if (tokens.contains("attack")) {
			add(out, "左键攻击" + modeSuffix(tokens));
		} else if (tokens.contains("use")) {
			add(out, "右键使用 / 放置" + modeSuffix(tokens));
		} else if (tokens.contains("drop")) {
			add(out, "丢弃手持物品" + modeSuffix(tokens));
		} else if (tokens.contains("jump")) {
			add(out, "跳跃" + modeSuffix(tokens));
		} else if (tokens.contains("move")) {
			if (tokens.contains("forward")) {
				add(out, "向前移动");
			} else if (tokens.contains("backward")) {
				add(out, "向后移动");
			} else if (tokens.contains("left")) {
				add(out, "向左平移");
			} else if (tokens.contains("right")) {
				add(out, "向右平移");
			} else {
				add(out, "停止移动");
			}
			add(out, "可叠加方向");
		} else if (tokens.contains("look")) {
			if (tokens.contains("at")) {
				add(out, "让假人看向指定坐标");
			} else {
				add(out, "转动假人视角");
			}
		} else if (tokens.contains("sneak")) {
			add(out, "潜行");
		} else if (tokens.contains("unsneak")) {
			add(out, "取消潜行");
		} else if (tokens.contains("sprint")) {
			add(out, "疾跑");
		} else if (tokens.contains("unsprint")) {
			add(out, "取消疾跑");
		} else if (tokens.contains("hotbar")) {
			add(out, "切换假人快捷栏槽位");
		} else if (tokens.contains("mount")) {
			add(out, "让假人骑乘");
		} else if (tokens.contains("dismount")) {
			add(out, "让假人下马");
		} else if (tokens.contains("swap")) {
			add(out, "交换主副手物品");
		} else if (tokens.contains("interact")) {
			add(out, "模拟右键交互");
		} else if (tokens.contains("shadow")) {
			add(out, "同位置生成旁观视角假人");
		} else if (tokens.contains("itemscroller")) {
			add(out, "打开假人背包并触发 ItemScroller 操作");
		}
	}

	private static String modeSuffix(Set<String> tokens) {
		if (tokens.contains("once")) {
			return "（单次）";
		}
		if (tokens.contains("continuous")) {
			return "（持续）";
		}
		if (tokens.contains("interval")) {
			return "（按间隔重复）";
		}
		if (tokens.contains("randomly")) {
			return "（随机间隔重复）";
		}
		if (tokens.contains("after")) {
			return "（延迟一次）";
		}
		if (tokens.contains("pertick")) {
			return "（每 tick 重复）";
		}
		return "";
	}

	private static void playerManagerActions(Set<String> t, Set<String> out) {
		if (t.contains("save")) {
			add(out, "保存假人当前状态到存档");
		} else if (t.contains("spawn")) {
			add(out, "在保存的位置上线假人");
		} else if (t.contains("list")) {
			add(out, "列出服务器保存的假人");
		} else if (t.contains("modify")) {
			add(out, "修改假人存档（备注/启动动作/背包等）");
		} else if (t.contains("group")) {
			if (t.contains("add")) {
				add(out, "把假人加入分组");
			} else if (t.contains("remove")) {
				add(out, "把假人移出分组");
			} else if (t.contains("list")) {
				add(out, "列出分组");
			} else {
				add(out, "假人分组管理");
			}
		} else if (t.contains("remove") || t.contains("delete")) {
			add(out, "删除假人存档");
		} else if (t.contains("teleport") || t.contains("tp")) {
			add(out, "传送假人");
		} else if (t.contains("rename")) {
			add(out, "重命名假人存档");
		} else {
			genericActions(t, out);
		}
	}

	private static void botActions(Set<String> t, Set<String> out) {
		if (t.contains("group")) {
			if (t.contains("add")) {
				add(out, "假人加入分组");
			} else if (t.contains("remove")) {
				add(out, "假人移出分组");
			} else if (t.contains("load")) {
				add(out, "批量上线分组假人");
			} else if (t.contains("unload")) {
				add(out, "批量下线分组假人");
			} else if (t.contains("generated")) {
				add(out, "批量生成分组假人");
			} else if (t.contains("list")) {
				add(out, "列出分组");
			} else {
				add(out, "假人分组管理");
			}
		} else if (t.contains("add")) {
			add(out, "添加假人到列表");
		} else if (t.contains("remove")) {
			add(out, "从列表移除假人");
		} else if (t.contains("load")) {
			add(out, "上线假人");
		} else if (t.contains("unload")) {
			add(out, "下线假人");
		} else if (t.contains("list")) {
			add(out, "分页列出假人");
		} else {
			genericActions(t, out);
		}
	}

	private static void carpetActions(Set<String> t, Set<String> out) {
		if (t.contains("setdefault")) {
			add(out, "永久锁定规则的默认值");
		} else if (t.contains("removedefault")) {
			add(out, "取消永久锁定，恢复默认");
		} else if (t.contains("list")) {
			add(out, "列出规则或默认值");
		} else {
			add(out, "查询规则的当前值 / 设置规则值");
		}
	}

	private static void musicActions(Set<String> t, Set<String> out) {
		if (t.contains("search") || t.contains("searchapi")) {
			add(out, "搜索歌曲");
		} else if (t.contains("select")) {
			add(out, "点选搜索结果中的歌曲");
		} else if (t.contains("nextpage") || t.contains("lastpage")) {
			add(out, "搜索结果翻页");
		} else if (t.contains("list")) {
			add(out, "查看当前歌单 / 队列");
		} else if (t.contains("push")) {
			add(out, "申请插队 / 取消插队");
		} else if (t.contains("vote")) {
			add(out, "切歌投票 / 取消投票");
		} else if (t.contains("hud")) {
			add(out, "开关 / 重置点歌 HUD");
		} else if (t.contains("join") || t.contains("start")) {
			add(out, "开始播放 / 加入点歌");
		} else if (t.contains("stop")) {
			add(out, "停止播放");
		} else if (t.contains("cancel")) {
			add(out, "取消当前点歌");
		} else if (t.contains("mute")) {
			add(out, "切换是否参与点歌");
		} else if (t.contains("args")) {
			add(out, "子指令由服务端 AllMusic 解析（搜索/点歌/队列等）");
		}
	}

	private static void dataActions(Set<String> t, Set<String> out) {
		if (t.contains("get")) {
			add(out, "读取 NBT 数据");
		} else if (t.contains("merge")) {
			add(out, "合并 NBT 数据");
		} else if (t.contains("modify")) {
			add(out, "修改 NBT 数据");
		} else if (t.contains("remove")) {
			add(out, "删除 NBT 数据");
		}
		if (t.contains("entity")) {
			add(out, "目标为实体");
		} else if (t.contains("block")) {
			add(out, "目标为方块");
		} else if (t.contains("storage")) {
			add(out, "目标为命令存储");
		}
	}

	private static void scriptActions(Set<String> t, Set<String> out) {
		if (t.contains("load")) {
			add(out, "加载脚本应用");
		} else if (t.contains("unload")) {
			add(out, "卸载脚本应用");
		} else if (t.contains("run")) {
			add(out, "运行表达式");
		} else if (t.contains("invoke")) {
			add(out, "调用脚本函数");
		} else if (t.contains("scan")) {
			add(out, "扫描区域方块");
		} else if (t.contains("fill")) {
			add(out, "扫描并按表达式填充方块");
		} else if (t.contains("outline")) {
			add(out, "描边显示区域");
		} else if (t.contains("stop")) {
			add(out, "停止当前脚本任务");
		} else if (t.contains("resume")) {
			add(out, "继续执行脚本");
		} else {
			genericActions(t, out);
		}
	}

	private static void spawnActions(Set<String> t, Set<String> out) {
		if (t.contains("tracking")) {
			add(out, "生成追踪：开始/停止/查看刷怪统计");
		} else if (t.contains("mobcaps")) {
			add(out, "查看或设置生物上限");
		} else if (t.contains("rates")) {
			add(out, "查看或重置刷怪率");
		} else if (t.contains("mocking")) {
			add(out, "生成模拟测试");
		} else if (t.contains("entities")) {
			add(out, "查看实体数量统计");
		} else if (t.contains("list")) {
			add(out, "列出附近可生成位置");
		} else if (t.contains("test")) {
			add(out, "生成测试");
		} else {
			genericActions(t, out);
		}
	}

	private static void testActions(Set<String> t, Set<String> out) {
		if (t.contains("run") || t.contains("runmultiple") || t.contains("runthese")
				|| t.contains("runclosest") || t.contains("runthat") || t.contains("runfailed")) {
			add(out, "运行测试");
		} else if (t.contains("verify")) {
			add(out, "验证测试通过条件");
		} else if (t.contains("locate")) {
			add(out, "定位测试结构");
		} else if (t.contains("resetclosest") || t.contains("resetthese") || t.contains("resetthat")) {
			add(out, "重置测试状态");
		} else {
			genericActions(t, out);
		}
	}

	private static void playerActionActions(Set<String> t, Set<String> out) {
		if (t.contains("craft")) {
			add(out, "让假人自动合成物品");
		} else if (t.contains("trade")) {
			add(out, "让假人自动与村民交易");
		} else if (t.contains("fill")) {
			add(out, "让假人把物品填入容器");
		} else if (t.contains("empty")) {
			add(out, "让假人清空容器");
		} else if (t.contains("sorting")) {
			add(out, "让假人自动分拣物品");
		} else if (t.contains("stop")) {
			add(out, "停止假人的自动操作");
		} else if (t.contains("info")) {
			add(out, "查看假人当前操作状态");
		} else {
			genericActions(t, out);
		}
	}

	private static void genericActions(Set<String> tokens, Set<String> out) {
		List<String> ordered = new ArrayList<>(tokens);
		for (String token : ordered) {
			String action = GENERIC_ACTIONS.get(token);
			if (action != null) {
				add(out, action);
			}
			if (out.size() >= 3) {
				break;
			}
		}
	}

	private static void add(Set<String> out, String text) {
		if (text != null && !text.isEmpty()) {
			out.add(text);
		}
	}

	private static List<String> tokenize(String text) {
		List<String> tokens = new ArrayList<>();
		if (text == null || text.isBlank()) {
			return tokens;
		}
		for (String token : text.trim().split("\\s+")) {
			if (!token.isEmpty()) {
				tokens.add(token);
			}
		}
		return tokens;
	}

	private static String paramNotes(String group, String text) {
		Matcher matcher = PARAM.matcher(text);
		Set<String> parts = new LinkedHashSet<>();
		while (matcher.find() && parts.size() < 3) {
			String name = matcher.group(1).trim();
			String meaning = isFakePlayerParam(group, name)
					? "假人名"
					: PARAM_NOTES.get(name.toLowerCase(Locale.ROOT));
			if (meaning != null) {
				parts.add("<" + name + ">=" + meaning);
			}
		}
		return String.join("，", parts);
	}
}
