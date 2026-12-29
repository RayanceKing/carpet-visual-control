package com.cvc.client.command;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import com.cvc.client.CvcClient;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 指令库：自动识别其他 mod 注册的指令
 * - 进入服务器后读取服务端下发的指令树，去掉原版指令，剩下的顶层指令都视为其他 mod 的指令
 * - 把每条指令展开成「指令 + 参数占位」的完整用法，保存到 config/cvc/commands/<服务器>.json
 * - 指令树变化（换服务器、权限变化、/reload）时自动重新同步
 */
public final class CommandLibrary {
	public static final class Entry {
		public String group = "";
		public String text = "";
		/** 参数类型为布尔（true/false）的参数名，界面里用点击切换而不是手动输入 */
		public List<String> boolParams = new ArrayList<>();
	}

	private static final Pattern PARAM = Pattern.compile("<([^<>]+)>");
	/** 指令树里是普通字符串参数、但语义上只接受 true/false 的参数名（界面同样用点击切换） */
	private static final Set<String> BOOL_PARAM_HINTS = Set.of(
			"untilfailed", "onlyrequiredtests", "load", "autologin", "dropother", "morecontainer",
			"pertick", "enabled", "enable", "silent", "force", "bool", "flag");

	private static final class Data {
		String updatedAt = "";
		List<Entry> entries = new ArrayList<>();
	}

	/** 1.21.11 原版的顶层指令（含别名）；不在这个名单里的顶层指令都算其他 mod 注册的 */
	private static final Set<String> VANILLA_COMMANDS = Set.of(
			"advancement", "attribute", "ban", "ban-ip", "banlist", "bossbar", "chase", "clear", "clone", "damage",
			"datapack", "debug", "debugconfig", "debugmobspawning", "debugpath", "defaultgamemode", "deop", "dialog",
			"difficulty", "effect", "enchant", "execute", "experience", "fetchprofile", "fill", "fillbiome",
			"forceload", "gamemode", "gamerule", "give", "help", "item", "jfr", "kick", "kill", "list", "locate",
			"loot", "me", "msg", "op", "pardon", "pardon-ip", "particle", "perf", "place", "playsound", "publish",
			"raid", "random", "recipe", "reload", "ride", "rotate", "save-all", "save-off", "save-on", "say",
			"schedule", "scoreboard", "seed", "serverpack", "setblock", "setidletimeout", "setworldspawn",
			"spawn_armor_trims", "spawnpoint", "spectate", "spreadplayers", "stop", "stopsound", "stopwatch",
			"summon", "tag", "team", "teammsg", "teleport", "tellraw", "tick", "time", "title", "transfer",
			"trigger", "version", "warden_spawn_tracker", "waypoint", "weather", "whitelist", "with",
			"worldborder",
			// 别名
			"tp", "tell", "w", "tm", "x", "xp");

	/** 单个顶层指令最多展开的条数，避免个别指令的子指令过多 */
	private static final int MAX_PER_GROUP = 300;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("cvc").resolve("commands");

	private static final List<Entry> entries = new ArrayList<>();
	private static int treeHash = 0;
	private static int version = 0;
	private static String summary = "进入服务器后自动同步";

	private CommandLibrary() {
	}

	/** 当前服务器已同步的指令条目 */
	public static List<Entry> getEntries() {
		return new ArrayList<>(entries);
	}

	public static String getSummary() {
		return summary;
	}

	/** 重新同步的次数，用于界面判断列表是否需要刷新 */
	public static int getVersion() {
		return version;
	}

	/** 每个客户端 tick 调用：指令树变化时自动重新同步 */
	public static void tick(Minecraft client) {
		CommandDispatcher<?> dispatcher = dispatcher(client);
		if (dispatcher == null) {
			treeHash = 0;
			return;
		}
		Collection<? extends CommandNode<?>> roots = dispatcher.getRoot().getChildren();
		int hash = roots.size();
		for (CommandNode<?> root : roots) {
			hash = hash * 31 + root.getName().hashCode();
			hash = hash * 31 + root.getChildren().size();
		}
		if (hash != treeHash) {
			treeHash = hash;
			resync(client);
		}
	}

	/** 扫描当前服务器的指令树并写入配置；不在游戏内时返回 null */
	public static String resync(Minecraft client) {
		CommandDispatcher<?> dispatcher = dispatcher(client);
		if (dispatcher == null) {
			return null;
		}
		List<Entry> found = new ArrayList<>();
		for (CommandNode<?> root : dispatcher.getRoot().getChildren()) {
			String name = root.getName();
			if (VANILLA_COMMANDS.contains(name)) {
				continue;
			}
			int[] count = { 0 };
			collect(root, "", name, new HashSet<>(), found, count);
			if (count[0] == 0) {
				Entry e = new Entry();
				e.group = name;
				e.text = name;
				found.add(e);
			}
		}
		entries.clear();
		entries.addAll(found);
		version++;
		int groups = (int) found.stream().map(e -> e.group).distinct().count();
		summary = "已同步 " + found.size() + " 条指令，来自 " + groups + " 个指令";
		save();
		CvcClient.LOGGER.info("[CVC] 指令库{}: {}", summary, FakePlayerStore.getContextKey());
		return summary;
	}

	/** 当前服务端下发的指令树；不在游戏内时返回 null */
	private static CommandDispatcher<?> dispatcher(Minecraft client) {
		if (client.player == null || client.getConnection() == null) {
			return null;
		}
		return CommandCompat.dispatcher(client.getConnection());
	}

	/** 把指令树的一个分支展开成叶子路径；参数显示为 <参数名>，并记录布尔类型参数 */
	private static void collect(CommandNode<?> node, String path, String group, Set<String> bools,
			List<Entry> out, int[] count) {
		if (count[0] >= MAX_PER_GROUP) {
			return;
		}
		Set<String> currentBools = bools;
		if (node instanceof ArgumentCommandNode<?, ?> arg && arg.getType() instanceof BoolArgumentType) {
			currentBools = new HashSet<>(bools);
			currentBools.add(node.getName());
		}
		String self = node instanceof LiteralCommandNode<?> ? node.getName() : "<" + node.getName() + ">";
		String here = path.isEmpty() ? self : path + " " + self;
		if (node.getChildren().isEmpty()) {
			Entry e = new Entry();
			e.group = group;
			e.text = here;
			e.boolParams = new ArrayList<>(currentBools);
			out.add(e);
			count[0]++;
			return;
		}
		for (CommandNode<?> child : node.getChildren()) {
			collect(child, here, group, currentBools, out, count);
		}
	}

	/** 提取指令文本里的参数名（按出现顺序去重，不含尖括号） */
	public static List<String> paramNames(String text) {
		Set<String> names = new LinkedHashSet<>();
		if (text != null) {
			Matcher m = PARAM.matcher(text);
			while (m.find()) {
				String name = m.group(1).trim();
				if (!name.isEmpty()) {
					names.add(name);
				}
			}
		}
		return new ArrayList<>(names);
	}

	/** 该参数是否是 true/false 布尔参数（点击切换而不是手动输入） */
	public static boolean isBoolParam(Entry entry, String paramName) {
		if (paramName == null) {
			return false;
		}
		if (entry != null && entry.boolParams != null) {
			for (String b : entry.boolParams) {
				if (b.equalsIgnoreCase(paramName)) {
					return true;
				}
			}
		}
		return BOOL_PARAM_HINTS.contains(paramName.toLowerCase(Locale.ROOT));
	}

	/** 把指令库条目变成可直接填入任务的指令（旧入口，按第一条指令词推断分组） */
	public static String fill(String text, String bot) {
		String t = text == null ? "" : text.trim();
		int sp = t.indexOf(' ');
		String group = sp < 0 ? t : t.substring(0, sp);
		return fill(group, t, bot);
	}

	/**
	 * 把指令库条目变成可直接填入任务的指令：
	 * 只有假人相关指令（player / playerManager / bot / playerAction）才会把假人参数替换成指定假人，
	 * 其他指令的参数（<target>、<player>、<name> 等）不是假人，保持占位留给用户填写。
	 */
	public static String fill(String group, String text, String bot) {
		String result = text == null ? "" : text;
		String g = group == null ? "" : group;
		if (bot != null && !bot.isBlank()) {
			// 含 spawn 的指令用基础名（服务器自己加前缀），其他指令用完整假人名
			String name = result.contains("spawn") ? FakePlayerStore.spawnBaseName(bot) : FakePlayerStore.resolveName(bot);
			switch (g) {
				case "player", "playerAction" -> result = result.replace("<player>", name);
				case "playerManager" -> result = result.replace("<player>", name).replace("<name>", name);
				// bot 的 <name> 是分组名，只替换 <player>
				case "bot" -> result = result.replace("<player>", name);
				default -> {
					// 其他指令组：不替换任何参数
				}
			}
		}
		return "/" + result;
	}

	private static void save() {
		try {
			Files.createDirectories(DIR);
			Data d = new Data();
			d.updatedAt = LocalDateTime.now().withNano(0).toString();
			d.entries = entries;
			try (Writer writer = Files.newBufferedWriter(DIR.resolve(fileKey() + ".json"), StandardCharsets.UTF_8)) {
				GSON.toJson(d, writer);
			}
		} catch (IOException e) {
			CvcClient.LOGGER.warn("[CVC] 保存指令库失败: {}", e.getMessage());
		}
	}

	private static String fileKey() {
		String key = FakePlayerStore.getContextKey();
		return key == null ? "unknown" : key;
	}
}
