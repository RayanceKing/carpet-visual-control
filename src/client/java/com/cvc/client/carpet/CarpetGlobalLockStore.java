package com.cvc.client.carpet;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import com.cvc.client.ConfigPaths;
import com.cvc.client.CvcClient;
import com.cvc.client.carpet.CarpetRuleStore.Rule;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 全局 Carpet 锁定清单：Shift+点击「锁定」时把规则记入本清单并同步到当前存档，
 * 之后每次切换存档/服务器都会自动用 setDefault 重新应用，实现规则跨存档全局化。
 * 仅保存在客户端配置目录，不依赖服务端安装本模组。
 */
public final class CarpetGlobalLockStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = ConfigPaths.configDir().resolve("carpet_global_locks.json");
	/** 键为 manager:ruleId，值为锁定值 */
	private static Map<String, String> locks = null;
	private static String lastContext = null;
	private static boolean syncPending = false;
	private static long syncAt = 0L;

	private CarpetGlobalLockStore() {
	}

	private static synchronized void ensureLoaded() {
		if (locks != null) {
			return;
		}
		Map<String, String> loaded = new LinkedHashMap<>();
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
				Map<String, String> d = GSON.fromJson(reader, new TypeToken<Map<String, String>>() {
				}.getType());
				if (d != null) {
					loaded.putAll(d);
				}
			} catch (Exception e) {
				CvcClient.LOGGER.warn("[CVC] 读取全局锁定清单失败: {}", e.getMessage());
			}
		}
		locks = loaded;
	}

	private static synchronized void save() {
		if (locks == null) {
			return;
		}
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(locks, writer);
			}
		} catch (Exception e) {
			CvcClient.LOGGER.warn("[CVC] 保存全局锁定清单失败: {}", e.getMessage());
		}
	}

	public static String key(Rule rule) {
		return rule.manager + ":" + rule.id;
	}

	public static synchronized boolean has(Rule rule) {
		ensureLoaded();
		return locks.containsKey(key(rule));
	}

	public static synchronized String value(Rule rule) {
		ensureLoaded();
		return locks.get(key(rule));
	}

	public static synchronized void put(Rule rule, String value) {
		ensureLoaded();
		locks.put(key(rule), value);
		save();
	}

	public static synchronized void remove(Rule rule) {
		ensureLoaded();
		if (locks.remove(key(rule)) != null) {
			save();
		}
	}

	public static synchronized int size() {
		ensureLoaded();
		return locks.size();
	}

	private static synchronized Map<String, String> copy() {
		ensureLoaded();
		return new LinkedHashMap<>(locks);
	}

	/** 在客户端 tick 中调用：切到新存档/服务器后延迟发送全局锁定指令 */
	public static void tick() {
		String context = FakePlayerStore.getContextKey();
		if (context == null) {
			return;
		}
		if (!context.equals(lastContext)) {
			lastContext = context;
			syncPending = size() > 0;
			syncAt = System.currentTimeMillis() + 1500L;
			return;
		}
		if (syncPending && System.currentTimeMillis() >= syncAt) {
			syncPending = false;
			syncToCurrentContext();
		}
	}

	private static void syncToCurrentContext() {
		Map<String, String> snapshot = copy();
		if (snapshot.isEmpty()) {
			return;
		}
		int count = 0;
		for (Map.Entry<String, String> entry : snapshot.entrySet()) {
			int sep = entry.getKey().indexOf(':');
			if (sep <= 0 || sep == entry.getKey().length() - 1) {
				continue;
			}
			String manager = entry.getKey().substring(0, sep);
			String ruleId = entry.getKey().substring(sep + 1);
			FakePlayerStore.sendCommand(manager + " setDefault " + ruleId + " " + entry.getValue());
			CarpetStateStore.onSetDefault("carpet".equals(manager) ? ruleId : manager + ":" + ruleId,
					entry.getValue());
			count++;
		}
		if (count > 0) {
			CvcClient.LOGGER.info("[CVC] 已向当前存档同步 {} 条全局锁定规则", count);
		}
	}
}
