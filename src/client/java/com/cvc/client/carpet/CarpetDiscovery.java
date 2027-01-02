package com.cvc.client.carpet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

import com.cvc.client.CvcClient;
import com.cvc.client.command.CommandCompat;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 自动识别服务器上的 Carpet 规则管理器和动态规则：
 * - 扫描服务器指令树，查找 carpet 根命令及含 setDefault/removeDefault 的标准管理器
 * - 用各管理器的 Tab 补全获取规则 id，并把未知规则加入「扩展」分类
 * - 再逐条查询补全，尽量获取可选取值（如 true/false）
 * 全部基于服务器已有的 Tab 补全能力，不发聊天消息、不改服务端设置。
 */
public final class CarpetDiscovery {
	private static final Pattern RULE_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");
	private static final Pattern MANAGER_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]*");
	private static final Set<String> NOT_RULES = Set.of("list", "setDefault", "removeDefault");
	private static final long TIMEOUT_MS = 4000L;
	private static final long RETRY_MS = 2000L;
	private static final int MAX_MANAGER_ATTEMPTS = 3;
	private static final int MAX_OPTION_QUERIES = 120;
	private static final int MAX_OPTIONS_PER_RULE = 24;

	private record RuleRef(String manager, String id) {
	}

	private static ClientPacketListener lastConnection;
	/** 0 扫描管理器，1 获取规则，4 获取原生分类，2 查询选项，3 完成 */
	private static int stage = 0;
	private static CompletableFuture<Suggestions> pending;
	private static long pendingSince = 0L;
	private static long nextAt = 0L;
	private static int attempts = 0;
	private static final ArrayDeque<String> managerQueue = new ArrayDeque<>();
	private static String currentManager = null;
	private static final ArrayDeque<String> categoryManagerQueue = new ArrayDeque<>();
	private static String currentCategoryManager = null;
	private static final ArrayDeque<RuleRef> optionQueue = new ArrayDeque<>();
	private static RuleRef currentOption = null;
	private static int optionRequested = 0;
	/** 本次连接是否已尝试过从缓存恢复（每个连接只判断一次） */
	private static boolean cacheChecked = false;
	/** 本次扫描发现的管理器集合，扫描完成后作为缓存内容保存 */
	private static final Set<String> scannedManagers = new LinkedHashSet<>();

	private CarpetDiscovery() {
	}

	public static void tick(Minecraft client) {
		if (client == null) {
			return;
		}
		ClientPacketListener conn = client.getConnection();
		if (conn != lastConnection) {
			reset(conn);
		}
		// 规则详情变更的延迟落盘
		CarpetRuleCache.tick();
		if (conn == null || client.player == null || stage == 3) {
			return;
		}
		CommandDispatcher<?> dispatcher = CommandCompat.dispatcher(conn);
		if (dispatcher == null || dispatcher.getRoot().getChildren().isEmpty()) {
			return; // 指令树还没同步下来
		}
		if (!cacheChecked) {
			cacheChecked = true;
			// 该服务器的规则管理器没变时直接恢复上次的扫描结果，不再请求 Tab 补全
			if (FakePlayerStore.getContextKey() != null
					&& CarpetRuleCache.tryRestore(findManagers(dispatcher.getRoot().getChildren()))) {
				stage = 3;
				return;
			}
		}
		long now = System.currentTimeMillis();
		if (pending != null) {
			if (!pending.isDone()) {
				if (now - pendingSince > TIMEOUT_MS) {
					pending.cancel(false);
					pending = null;
					onRequestFailed(now);
				}
				return;
			}
			CompletableFuture<Suggestions> future = pending;
			pending = null;
			List<String> found = null;
			try {
				found = extractTexts(future.join());
			} catch (RuntimeException e) {
				CvcClient.LOGGER.warn("[CVC] 解析 Carpet 规则补全失败: {}", e.toString());
			}
			if (stage == 1) {
				handleManagerSuggestions(found, now);
			} else if (stage == 4) {
				handleCategorySuggestions(currentCategoryManager, found, now);
			} else if (stage == 2) {
				handleOptionSuggestions(currentOption, found);
				currentOption = null;
				nextAt = 0L;
			}
			return;
		}
		if (now < nextAt) {
			return;
		}
		if (stage == 0) {
			discoverManagers(dispatcher.getRoot().getChildren(), now);
		} else if (stage == 2) {
			if (optionQueue.isEmpty() || optionRequested >= MAX_OPTION_QUERIES) {
				finish();
				return;
			}
			RuleRef rule = optionQueue.removeFirst();
			startOptionRequest(conn, rule, now);
		} else if (stage == 1) {
			startManagerRequest(conn, now);
		} else if (stage == 4) {
			startCategoryRequest(conn, now);
		}
	}

	private static void reset(ClientPacketListener conn) {
		lastConnection = conn;
		if (pending != null) {
			pending.cancel(false);
			pending = null;
		}
		stage = 0;
		attempts = 0;
		nextAt = 0L;
		managerQueue.clear();
		currentManager = null;
		categoryManagerQueue.clear();
		currentCategoryManager = null;
		optionQueue.clear();
		currentOption = null;
		optionRequested = 0;
		cacheChecked = false;
		scannedManagers.clear();
		// 切换连接前先把尚未落盘的规则详情保存到旧连接的缓存，再清空动态数据
		CarpetRuleCache.flushBeforeDisconnect();
		CarpetRuleStore.clearDynamic();
	}

	private static void finish() {
		stage = 3;
		nextAt = 0L;
		managerQueue.clear();
		categoryManagerQueue.clear();
		currentCategoryManager = null;
		optionQueue.clear();
		currentOption = null;
		// 扫描完成：把结果写入缓存，下次进入直接恢复
		CarpetRuleCache.saveCurrent(scannedManagers);
	}

	/** 从服务器指令树（本地数据，无需网络请求）找出所有 Carpet 规则管理器 */
	private static Set<String> findManagers(Iterable<? extends CommandNode<?>> roots) {
		Set<String> managers = new LinkedHashSet<>();
		for (CommandNode<?> root : roots) {
			String name = root.getName();
			if (!MANAGER_ID.matcher(name).matches()) {
				continue;
			}
			boolean standardManager = root.getChild("setDefault") != null && root.getChild("removeDefault") != null;
			if (name.equals("carpet") || standardManager) {
				managers.add(name);
			}
		}
		return managers;
	}

	private static void discoverManagers(Iterable<? extends CommandNode<?>> roots, long now) {
		Set<String> managers = findManagers(roots);
		scannedManagers.clear();
		scannedManagers.addAll(managers);
		managerQueue.addAll(managers);
		categoryManagerQueue.addAll(managers);
		if (managerQueue.isEmpty()) {
			finish();
			return;
		}
		CvcClient.LOGGER.info("[CVC] 从服务器指令树发现 {} 个 Carpet 规则管理器: {}", managers.size(), managers);
		advanceManager(now);
	}

	private static void advanceCategoryManager(long now) {
		if (categoryManagerQueue.isEmpty()) {
			currentCategoryManager = null;
			stage = 2;
			nextAt = now;
			return;
		}
		currentCategoryManager = categoryManagerQueue.removeFirst();
		stage = 4;
		nextAt = now;
	}

	private static void startCategoryRequest(ClientPacketListener conn, long now) {
		try {
			pending = request(conn, currentCategoryManager + " list ");
			pendingSince = now;
		} catch (RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 请求 Carpet 管理器 {} 的分类补全失败: {}",
					currentCategoryManager, e.toString());
			onRequestFailed(now);
		}
	}

	private static void handleCategorySuggestions(String manager, List<String> found, long now) {
		List<String> categories = new ArrayList<>();
		if (found != null) {
			for (String text : found) {
				String category = text.trim();
				if (!category.isEmpty() && !category.equalsIgnoreCase("defaults")
						&& !categories.contains(category)) {
					categories.add(category);
				}
			}
		}
		CarpetRuleStore.setServerCategories(manager, categories);
		advanceCategoryManager(now);
	}

	private static void advanceManager(long now) {
		if (managerQueue.isEmpty()) {
			currentManager = null;
			advanceCategoryManager(now);
			return;
		}
		currentManager = managerQueue.removeFirst();
		attempts = 0;
		stage = 1;
		nextAt = now;
	}

	private static void startManagerRequest(ClientPacketListener conn, long now) {
		try {
			pending = request(conn, currentManager + " ");
			pendingSince = now;
		} catch (RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 请求 Carpet 管理器 {} 的规则补全失败: {}", currentManager, e.toString());
			onRequestFailed(now);
		}
	}

	private static void onRequestFailed(long now) {
		if (stage == 1) {
			attempts++;
			if (attempts >= MAX_MANAGER_ATTEMPTS) {
				CvcClient.LOGGER.warn("[CVC] 自动识别 Carpet 规则管理器 {} 失败，跳过", currentManager);
				advanceManager(now);
			} else {
				nextAt = now + RETRY_MS;
			}
		} else if (stage == 4) {
			CvcClient.LOGGER.info("[CVC] 无法读取 Carpet 管理器 {} 的原生分类", currentCategoryManager);
			advanceCategoryManager(now);
		} else {
			// 某条规则的选项查不到就跳过它，继续下一条
			currentOption = null;
			nextAt = 0L;
		}
	}

	private static void handleManagerSuggestions(List<String> found, long now) {
		if (found == null || found.isEmpty()) {
			onRequestFailed(now);
			return;
		}
		Set<String> serverIds = new LinkedHashSet<>();
		for (String text : found) {
			String id = text.trim();
			if (RULE_ID.matcher(id).matches() && !NOT_RULES.contains(id)) {
				serverIds.add(id);
			}
		}
		if (serverIds.isEmpty()) {
			onRequestFailed(now);
			return;
		}
		if (currentManager.equals("carpet")) {
			// 用服务器实际拥有的规则列表过滤内置规则库，去掉不存在的静态规则。
			CarpetRuleStore.setServerRuleIds(serverIds);
		}

		List<String> discovered = new ArrayList<>();
		for (String id : serverIds) {
			if (currentManager.equals("carpet") && CarpetRuleStore.hasStaticId(id)) {
				continue;
			}
			if (CarpetRuleStore.addDynamic(currentManager, id) != null) {
				discovered.add(id);
				optionQueue.add(new RuleRef(currentManager, id));
			}
		}
		if (!discovered.isEmpty()) {
			CvcClient.LOGGER.info("[CVC] 管理器 {} 自动识别到 {} 条动态规则: {}",
					currentManager, discovered.size(), discovered);
		}
		advanceManager(now);
	}

	private static void startOptionRequest(ClientPacketListener conn, RuleRef rule, long now) {
		currentOption = rule;
		optionRequested++;
		try {
			pending = request(conn, rule.manager() + " " + rule.id() + " ");
			pendingSince = now;
		} catch (RuntimeException e) {
			currentOption = null;
			nextAt = 0L;
		}
	}

	private static void handleOptionSuggestions(RuleRef rule, List<String> found) {
		if (rule == null || found == null || found.isEmpty()) {
			return;
		}
		List<String> options = new ArrayList<>();
		for (String text : found) {
			String value = text.trim();
			if (!value.isEmpty() && !options.contains(value)) {
				options.add(value);
				if (options.size() >= MAX_OPTIONS_PER_RULE) {
					break;
				}
			}
		}
		CarpetRuleStore.updateDynamicOptions(rule.manager(), rule.id(), options);
	}

	private static CompletableFuture<Suggestions> request(ClientPacketListener conn, String input) {
		CompletableFuture<Suggestions> result = CommandCompat.request(conn, input);
		if (result == null) {
			throw new IllegalStateException("服务器指令补全当前不可用");
		}
		return result;
	}

	private static List<String> extractTexts(Suggestions suggestions) {
		List<String> out = new ArrayList<>();
		for (Suggestion suggestion : suggestions.getList()) {
			String text = suggestion.getText();
			if (text != null && !text.isBlank() && !out.contains(text)) {
				out.add(text);
			}
		}
		return out;
	}
}
