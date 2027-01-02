package com.cvc.client.carpet;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import net.minecraft.client.Minecraft;

import com.cvc.client.ConfigPaths;
import com.cvc.client.CvcClient;
import com.cvc.client.carpet.CarpetRuleStore.Rule;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 全局 Carpet 锁定清单：Shift+点击「锁定」时把规则记入本清单并同步到当前存档，
 * 之后每次切换存档/服务器都会自动用 setDefault 重新应用，实现规则跨存档全局化。
 * 仅保存在客户端配置目录，不依赖服务端安装本模组；
 * 该功能只在单人存档生效，进入多人服务器时不发送任何指令，也不读取配置中的锁定状态。
 */
public final class CarpetGlobalLockStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = ConfigPaths.configDir().resolve("carpet_global_locks.json");
	/** 进入存档后等待世界与指令树就绪再开始同步 */
	private static final long INITIAL_SYNC_DELAY_MS = 1500L;
	/** 相邻两条同步指令的间隔，避免同 tick 集中发送 */
	private static final long COMMAND_INTERVAL_MS = 100L;
	/** 键为 manager:ruleId，值为锁定值 */
	private static Map<String, String> locks = null;
	private static String lastContext = null;
	private static final Deque<PendingSync> pendingSyncs = new ArrayDeque<>();
	private static long nextSendAt = 0L;

	/** 一条待同步的规则锁定 */
	private static final class PendingSync {
		final String manager;
		final String ruleId;
		final String value;

		PendingSync(String manager, String ruleId, String value) {
			this.manager = manager;
			this.ruleId = ruleId;
			this.value = value;
		}
	}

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

	/** 全局同步锁定只在单人存档可用，多人服务器一律不生效 */
	public static boolean isAvailable() {
		Minecraft mc = Minecraft.getInstance();
		return mc != null && mc.hasSingleplayerServer();
	}

	public static String key(Rule rule) {
		return rule.manager + ":" + rule.id;
	}

	public static synchronized boolean has(Rule rule) {
		if (!isAvailable()) {
			return false;
		}
		ensureLoaded();
		return locks.containsKey(key(rule));
	}

	public static synchronized String value(Rule rule) {
		if (!isAvailable()) {
			return null;
		}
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

	/** 重置上次存档标识与待发队列（离开世界时调用，再次进入任意存档都会重新同步） */
	private static synchronized void resetContext() {
		lastContext = null;
		pendingSyncs.clear();
		nextSendAt = 0L;
	}

	/** 在客户端 tick 中调用：切到新存档/服务器后延迟发送全局锁定指令 */
	public static synchronized void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.player == null || mc.getConnection() == null || !mc.hasSingleplayerServer()) {
			// 已离开世界、断开连接或处于多人服务器：清空标识，绝不向服务器发送同步指令
			if (lastContext != null || !pendingSyncs.isEmpty()) {
				resetContext();
			}
			return;
		}
		String context = FakePlayerStore.getContextKey();
		if (context == null) {
			return;
		}
		long now = System.currentTimeMillis();
		if (!context.equals(lastContext)) {
			// 进入新存档/服务器：把全局锁定清单排入队列，等待片刻后逐条发送
			lastContext = context;
			pendingSyncs.clear();
			Map<String, String> snapshot = copy();
			Map<String, String> displayStates = new LinkedHashMap<>();
			for (Map.Entry<String, String> entry : snapshot.entrySet()) {
				int sep = entry.getKey().indexOf(':');
				if (sep <= 0 || sep == entry.getKey().length() - 1) {
					continue;
				}
				String manager = entry.getKey().substring(0, sep);
				String ruleId = entry.getKey().substring(sep + 1);
				pendingSyncs.add(new PendingSync(manager, ruleId, entry.getValue()));
				displayStates.put("carpet".equals(manager) ? ruleId : manager + ":" + ruleId, entry.getValue());
			}
			if (!pendingSyncs.isEmpty()) {
				// 先更新当前存档的客户端缓存，界面打开时即可看到“已锁定”，无需重新查询
				CarpetStateStore.onSetDefaultBatch(displayStates);
				nextSendAt = now + INITIAL_SYNC_DELAY_MS;
				CvcClient.LOGGER.info("[CVC] 存档 {} 待同步 {} 条全局锁定规则", context, pendingSyncs.size());
			}
			return;
		}
		if (!pendingSyncs.isEmpty() && now >= nextSendAt) {
			PendingSync task = pendingSyncs.poll();
			FakePlayerStore.sendCommand(task.manager + " setDefault " + task.ruleId + " " + task.value);
			nextSendAt = now + COMMAND_INTERVAL_MS;
			if (pendingSyncs.isEmpty()) {
				CvcClient.LOGGER.info("[CVC] 已完成当前存档的全局锁定规则同步");
			}
		}
	}
}
