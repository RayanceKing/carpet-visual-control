package com.cvc.client.control;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

import com.cvc.client.CvcClient;
import com.cvc.client.command.CommandCompat;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * Carpet FGA Addition（服务端 mod）的夺舍控制桥接：
 * - 通过服务端下发的指令树静默检测 FGA 是否安装，无需发探测指令
 * - FGA 可用时，假人控制改为 /fga possess <假人>，用原生输入直接操作假人，
 *   不再借用 Tweakeroo 自由视角和逐帧转译 /player 指令
 * - 按 K 或退出控制时发送 /fga possess stop
 */
public final class FgaPossessionController {
	private static final String MOD_ID = "carpet-fga-addition";

	private static boolean active = false;
	private static String targetBase = "";
	private static long pendingStart = 0L;

	private FgaPossessionController() {
	}

	/** 当前存档/服务器是否安装了 Carpet FGA Addition（本地已装或服务端指令树包含 FGA 指令） */
	public static boolean isAvailable() {
		if (FabricLoader.getInstance().isModLoaded(MOD_ID)) {
			return true;
		}
		Minecraft mc = Minecraft.getInstance();
		ClientPacketListener conn = mc == null ? null : mc.getConnection();
		CommandDispatcher<?> dispatcher = CommandCompat.dispatcher(conn);
		if (dispatcher == null) {
			return false;
		}
		CommandNode<?> root = dispatcher.getRoot();
		CommandNode<?> fga = root.getChild("fga");
		if (fga != null && (fga.getChild("possess") != null || fga.getChild("status") != null
				|| fga.getChild("controlPlayer") != null)) {
			return true;
		}
		return root.getChild("controlPlayer") != null;
	}

	public static boolean isActive() {
		return active;
	}

	/**
	 * 从假人控制页面进入 FGA 夺舍控制。
	 * @return 失败原因；成功返回 null
	 */
	public static String startControl(String base) {
		if (!isAvailable()) {
			return "未检测到 Carpet FGA Addition";
		}
		if (active) {
			return "已经在 FGA 夺舍控制中（按 K 退出）";
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			return "请先进入世界";
		}
		if (base == null || base.isEmpty()) {
			return "请先输入假人名称";
		}
		String full = FakePlayerStore.resolveName(base);
		if (!FakePlayerStore.isOnline(base)) {
			return "假人不在线: " + base;
		}

		targetBase = base;
		FakePlayerStore.setLastSelected(base);
		// FGA 的 playerPossession 规则默认关闭；单人世界自动打开，避免每次都要手动执行 /carpet
		if (mc.hasSingleplayerServer()) {
			FakePlayerStore.sendCommand("carpet playerPossession true");
		}
		active = true;
		pendingStart = System.currentTimeMillis();
		FakePlayerStore.sendCommand("fga possess " + full);
		chat("已发送 FGA 夺舍请求: " + full + "（按 K 退出）");
		CvcClient.LOGGER.info("[CVC] 请求 FGA 夺舍控制: {}", full);
		return null;
	}

	/** 退出 FGA 夺舍控制（例如再次按 K 时调用） */
	public static void stop() {
		if (!active) {
			return;
		}
		active = false;
		pendingStart = 0L;
		FakePlayerStore.sendCommand("fga possess stop");
		chat("已退出 FGA 夺舍控制");
	}

	/** 每客户端 tick 调用：离开世界或请求超时时清理状态 */
	public static void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (active && (mc.player == null || mc.getConnection() == null)) {
			reset();
			return;
		}
		if (pendingStart > 0L && System.currentTimeMillis() - pendingStart > 4000L) {
			pendingStart = 0L;
		}
	}

	public static void reset() {
		active = false;
		targetBase = "";
		pendingStart = 0L;
	}

	/** 收到服务器聊天/系统消息时调用：识别 FGA 夺舍的开始、失败与结束 */
	public static void handleServerMessage(Component message) {
		if (!active || message == null) {
			return;
		}
		String text = message.getString();
		if (text.contains("夺舍已结束") || text.contains("Possession ended")
				|| text.contains("fga.possession.ended")) {
			reset();
			return;
		}
		if (pendingStart <= 0L || System.currentTimeMillis() - pendingStart > 4000L) {
			return;
		}
		if (containsAny(text, "你没有夺舍该玩家的权限", "You are not allowed to possess",
				"目标玩家不在线", "The target player is not online", "双方必须在线且存活",
				"Both players must be alive and online", "不能夺舍自己", "You cannot possess yourself",
				"该玩家正在参与夺舍", "already participating in possession", "夺舍初始化失败",
				"Possession could not be initialized", "fga.possession.denied", "fga.possession.missing",
				"fga.possession.busy", "fga.possession.failed", "fga.possession.unavailable")) {
			reset();
			chat("FGA 夺舍失败：" + explainFailure(text));
			return;
		}
		if (containsAny(text, "交换状态", "Swapped state with", "fga.possession.started")) {
			pendingStart = 0L;
			chat("已通过 FGA 夺舍控制: " + FakePlayerStore.resolveName(targetBase) + "（按 K 退出）");
		}
	}

	private static String explainFailure(String text) {
		if (containsAny(text, "权限", "allowed", "denied")) {
			return "请确认服务端已开启 /carpet playerPossession true 且具有 /fga 权限";
		}
		if (containsAny(text, "不在线", "not online", "missing")) {
			return "目标假人不在线";
		}
		if (containsAny(text, "参与夺舍", "participating", "busy")) {
			return "目标已处于夺舍会话中";
		}
		return text.length() > 60 ? text.substring(0, 60) + "…" : text;
	}

	private static boolean containsAny(String text, String... keywords) {
		String lower = text.toLowerCase(java.util.Locale.ROOT);
		for (String keyword : keywords) {
			if (lower.contains(keyword.toLowerCase(java.util.Locale.ROOT))) {
				return true;
			}
		}
		return false;
	}

	private static void chat(String text) {
		if (Minecraft.getInstance().player != null) {
			CvcClient.sendOverlayMessage(Component.literal("[CVC] " + text));
		}
	}
}
