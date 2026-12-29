package com.cvc.client.command;

import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestions;

import net.minecraft.client.multiplayer.ClientPacketListener;
//#if MC264
import java.lang.reflect.Field;

import net.minecraft.commands.CommandBox;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
//#else
import com.mojang.brigadier.ParseResults;

import net.minecraft.client.multiplayer.ClientSuggestionProvider;
//#endif

/**
 * 跨版本兼容层：
 * - 26.1–26.3：客户端指令树在 ClientPacketListener.getCommands()，补全用 CommandDispatcher
 * - 26.4+：客户端指令树改为 SuggestionBox / SuggestionContext，照样提供查询与补全
 */
public final class CommandCompat {
//#if MC264
	private static Field dispatcherField;

	private CommandCompat() {
	}

	/** 当前服务端下发的指令树；连接为空或尚未同步时返回 null */
	public static CommandDispatcher<?> dispatcher(ClientPacketListener conn) {
		if (conn == null) {
			return null;
		}
		SuggestionBox box = conn.commandSuggestions();
		if (box == null || box == SuggestionBox.EMPTY) {
			return null;
		}
		try {
			if (dispatcherField == null) {
				dispatcherField = CommandBox.class.getDeclaredField("dispatcher");
				dispatcherField.setAccessible(true);
			}
			Object dispatcher = dispatcherField.get(box);
			return dispatcher instanceof CommandDispatcher<?> d ? d : null;
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	/** 请求指定输入的 Tab 补全结果；失败或不可用时返回 null */
	public static CompletableFuture<Suggestions> request(ClientPacketListener conn, String input) {
		if (conn == null) {
			return null;
		}
		SuggestionBox box = conn.commandSuggestions();
		if (box == null || box == SuggestionBox.EMPTY) {
			return null;
		}
		SuggestionContext context = conn.getSuggestionsProvider();
		SuggestionBox.Result result = box.parse(input, context);
		if (result == null) {
			return null;
		}
		return result.computeSuggestions(input.length());
	}
//#else
	private CommandCompat() {
	}

	/** 当前服务端下发的指令树；连接为空或尚未同步时返回 null */
	public static CommandDispatcher<?> dispatcher(ClientPacketListener conn) {
		return conn == null ? null : conn.getCommands();
	}

	/** 请求指定输入的 Tab 补全结果；失败或不可用时返回 null */
	public static CompletableFuture<Suggestions> request(ClientPacketListener conn, String input) {
		if (conn == null) {
			return null;
		}
		CommandDispatcher<ClientSuggestionProvider> dispatcher = conn.getCommands();
		if (dispatcher == null) {
			return null;
		}
		ClientSuggestionProvider provider = conn.getSuggestionsProvider();
		ParseResults<ClientSuggestionProvider> parse = dispatcher.parse(input, provider);
		return dispatcher.getCompletionSuggestions(parse, input.length());
	}
//#endif
}
