package com.cvc.client.carpet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import com.cvc.client.CvcClient;

/**
 * 自动识别服务器上其他 Carpet 衍生模组的规则：
 * - 进服后向服务端请求「carpet 」的 Tab 补全，拿到所有规则 id（含 org/tis/gugle/ams 之外的扩展）
 * - 不在内置 rules.json 里的规则加入「扩展」分类
 * - 再逐条请求「carpet <规则> 」的补全，尽量拿到可选取值（如 true/false）
 * 全部基于服务器已有的 Tab 补全能力，不发聊天消息、不改服务端设置。
 */
public final class CarpetDiscovery {
	private static final Pattern RULE_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");
	private static final Set<String> NOT_RULES = Set.of("list", "setDefault", "removeDefault");
	private static final long TIMEOUT_MS = 4000L;
	private static final long RETRY_MS = 2000L;
	private static final int MAX_RULE_ATTEMPTS = 3;
	private static final int MAX_OPTION_QUERIES = 120;
	private static final int MAX_OPTIONS_PER_RULE = 24;

	private static ClientPacketListener lastConnection;
	/** 0 等待发规则补全请求，1 等规则补全结果，2 逐条查选项，3 完成 */
	private static int stage = 0;
	private static CompletableFuture<Suggestions> pending;
	private static long pendingSince = 0L;
	private static long nextAt = 0L;
	private static int attempts = 0;
	private static final ArrayDeque<String> optionQueue = new ArrayDeque<>();
	private static String currentOptionId = null;
	private static int optionRequested = 0;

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
		if (conn == null || client.player == null || stage == 3) {
			return;
		}
		if (conn.getCommands() == null || conn.getCommands().getRoot().getChildren().isEmpty()) {
			return; // 指令树还没同步下来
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
				handleRuleSuggestions(found, now);
			} else if (stage == 2) {
				handleOptionSuggestions(currentOptionId, found);
				currentOptionId = null;
				nextAt = 0L;
			}
			return;
		}
		if (now < nextAt) {
			return;
		}
		if (stage == 0) {
			startRuleRequest(conn, now);
		} else if (stage == 2) {
			if (optionQueue.isEmpty() || optionRequested >= MAX_OPTION_QUERIES) {
				finish();
				return;
			}
			String id = optionQueue.removeFirst();
			startOptionRequest(conn, id, now);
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
		optionQueue.clear();
		currentOptionId = null;
		optionRequested = 0;
		CarpetRuleStore.clearDynamic();
	}

	private static void finish() {
		stage = 3;
		nextAt = 0L;
		optionQueue.clear();
		currentOptionId = null;
	}

	private static void startRuleRequest(ClientPacketListener conn, long now) {
		CommandDispatcher<ClientSuggestionProvider> dispatcher = conn.getCommands();
		if (dispatcher == null || dispatcher.getRoot().getChild("carpet") == null) {
			finish();
			return;
		}
		try {
			pending = request(conn, "carpet ");
			pendingSince = now;
			stage = 1;
		} catch (RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 请求 Carpet 规则补全失败: {}", e.toString());
			onRequestFailed(now);
		}
	}

	private static void onRequestFailed(long now) {
		if (stage == 1) {
			attempts++;
			if (attempts >= MAX_RULE_ATTEMPTS) {
				finish();
				CvcClient.LOGGER.warn("[CVC] 自动识别 Carpet 扩展规则失败");
			} else {
				stage = 0;
				nextAt = now + RETRY_MS;
			}
		} else {
			// 某条规则的选项查不到就跳过它，继续下一条
			currentOptionId = null;
			nextAt = 0L;
		}
	}

	private static void handleRuleSuggestions(List<String> found, long now) {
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
		// 用服务器实际拥有的规则列表过滤内置规则库，去掉点进去会提示「未知的规则选项」的条目
		CarpetRuleStore.setServerRuleIds(serverIds);

		List<String> discovered = new ArrayList<>();
		for (String id : serverIds) {
			if (CarpetRuleStore.hasStaticId(id)) {
				continue;
			}
			if (CarpetRuleStore.addDynamic(id) != null) {
				discovered.add(id);
				optionQueue.add(id);
			}
		}
		if (discovered.isEmpty()) {
			CvcClient.LOGGER.info("[CVC] Carpet 扩展规则识别完成：服务器上没有内置规则库之外的新规则");
			finish();
			return;
		}
		CvcClient.LOGGER.info("[CVC] 自动识别到 {} 条 Carpet 扩展规则: {}", discovered.size(), discovered);
		stage = 2;
		nextAt = now;
	}

	private static void startOptionRequest(ClientPacketListener conn, String id, long now) {
		currentOptionId = id;
		optionRequested++;
		try {
			pending = request(conn, "carpet " + id + " ");
			pendingSince = now;
			stage = 2;
		} catch (RuntimeException e) {
			currentOptionId = null;
			nextAt = 0L;
		}
	}

	private static void handleOptionSuggestions(String id, List<String> found) {
		if (id == null || found == null || found.isEmpty()) {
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
		CarpetRuleStore.updateDynamicOptions(id, options);
	}

	private static CompletableFuture<Suggestions> request(ClientPacketListener conn, String input) {
		CommandDispatcher<ClientSuggestionProvider> dispatcher = conn.getCommands();
		ClientSuggestionProvider provider = conn.getSuggestionsProvider();
		ParseResults<ClientSuggestionProvider> parse = dispatcher.parse(input, provider);
		return dispatcher.getCompletionSuggestions(parse, input.length());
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
