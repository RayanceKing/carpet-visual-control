package com.cvc.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
//#if MC12111
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
//#else
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//#endif
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

//#if MC12111
import org.lwjgl.glfw.GLFW;
//#endif
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cvc.client.carpet.CarpetDiscovery;
import com.cvc.client.carpet.CarpetGlobalLockStore;
import com.cvc.client.carpet.CarpetStateStore;
import com.cvc.client.command.CommandLibrary;
import com.cvc.client.control.BotViewState;
import com.cvc.client.control.FgaPossessionController;
import com.cvc.client.control.FreeCamBotController;
import com.cvc.client.fakeplayer.FakePlayerStore;
import com.cvc.client.music.AllMusicStore;
import com.cvc.client.task.TaskStore;
import com.cvc.client.ui.AllMusicScreen;
import com.cvc.client.ui.CarpetSettingsScreen;
import com.cvc.client.ui.CommandLibraryScreen;
import com.cvc.client.ui.FakePlayerScreen;
import com.cvc.client.ui.CvcScreen;
import com.cvc.client.ui.TaskScreen;
import com.mojang.blaze3d.platform.InputConstants;

import fi.dy.masa.malilib.registry.Registry;
import fi.dy.masa.malilib.util.data.ModInfo;

public class CvcClient implements ClientModInitializer {
	public static final String MOD_ID = "carpet-visual-control";
	public static final String MOD_NAME = "Carpet Visual Control";
	public static final Logger LOGGER = LoggerFactory.getLogger("CarpetVisualControl");

	public static final KeyMapping.Category KEY_CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

	private static KeyMapping openMenuKey;

	@Override
	public void onInitializeClient() {
		// 先把旧版配置目录迁移到 config/cvc，再加载各个 Store
		ConfigPaths.migrateLegacy();

		// 注册到 MaLiLib 的配置界面切换下拉栏
		try {
			Registry.CONFIG_SCREEN.registerConfigScreenFactory(
					new ModInfo(MOD_ID, MOD_NAME, CvcScreen::new));
		} catch (Throwable t) {
			LOGGER.warn("[CVC] 注册到 MaLiLib 配置切换下拉栏失败: {}", t.toString());
		}

//#if MC12111
		openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key." + MOD_ID + ".open_menu",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_K,
				KEY_CATEGORY));
//#else
		openMenuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key." + MOD_ID + ".open_menu",
//#if MC263
				InputConstants.Type.KEYBOARD,
//#else
				InputConstants.Type.KEYSYM,
//#endif
				InputConstants.KEY_K,
				KEY_CATEGORY));
//#endif

		// 读取指令任务并登记任务快捷键
		TaskStore.load();

		boolean hasTweakeroo = FabricLoader.getInstance().isModLoaded("tweakeroo");
		boolean hasAllMusic = AllMusicStore.isClientModLoaded();

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openMenuKey.consumeClick()) {
				if (client.player != null) {
					if (FgaPossessionController.isActive()) {
						// FGA 夺舍控制中再按 K：结束夺舍，回到本体
						FgaPossessionController.stop();
					} else if (hasTweakeroo && FreeCamBotController.isActive()) {
						// 控制假人视角中再按 K：退出控制，回到正常游戏画面
						FreeCamBotController.stop();
					} else if ("fake".equals(FakePlayerStore.getLastPage())) {
						// 回到上次关闭界面时所在的页面
						client.setScreenAndShow(new FakePlayerScreen());
					} else if ("carpet".equals(FakePlayerStore.getLastPage())) {
						client.setScreenAndShow(new CarpetSettingsScreen());
					} else if (hasAllMusic && "music".equals(FakePlayerStore.getLastPage())) {
						client.setScreenAndShow(new AllMusicScreen());
					} else if ("tasks".equals(FakePlayerStore.getLastPage())) {
						client.setScreenAndShow(new TaskScreen());
					} else if ("library".equals(FakePlayerStore.getLastPage())) {
						client.setScreenAndShow(new CommandLibraryScreen());
					} else {
						client.setScreenAndShow(new CvcScreen());
					}
				}
			}

			// 指令任务：快捷键启动/停止 + 逐步发送指令
			TaskStore.tick(client);
			// 指令库：服务器指令树变化时自动同步其他 mod 的指令
			CommandLibrary.tick(client);
			// 自动识别服务器上其他 Carpet 衍生模组的扩展规则
			CarpetDiscovery.tick(client);
			// 自动识别服务器假人前缀 / 在线假人
			if (client.player != null) {
				FakePlayerStore.tickAutoDetect();
				FakePlayerStore.tickSafeAfk();
			}
			// 跨存档同步全局锁定规则（同时负责离开世界时重置同步状态，需每 tick 调用）
			CarpetGlobalLockStore.tick();
			// 检测打开假人背包是否真的弹出界面
			FakePlayerStore.tickBackpackCheck();
			// 自动识别服务器点歌音源 + 推进 AllMusic 整页点歌流程
			AllMusicStore.tick(client);
			// FGA 夺舍状态清理与请求确认
			FgaPossessionController.tick();
			// 假人视角控制（未启用时立即返回）
			if (hasTweakeroo) {
				FreeCamBotController.tick();
			}
		});

		// 拦截服务器返回的玩家列表消息（/playerManager list all 的结果）以及 Carpet 规则查询回复
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			FakePlayerStore.handleServerMessage(message);
			CarpetStateStore.handleServerMessage(message);
			AllMusicStore.handleServerMessage(message);
			FgaPossessionController.handleServerMessage(message);
		});
		ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
			FakePlayerStore.handleServerMessage(message);
			CarpetStateStore.handleServerMessage(message);
			AllMusicStore.handleServerMessage(message);
			FgaPossessionController.handleServerMessage(message);
		});

		// 在所有模组初始化完成后再挂一个 tick 监听，确保排在 Tweakeroo 的自由视角移动逻辑之后执行
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
			if (hasTweakeroo) {
				ClientTickEvents.END_CLIENT_TICK.register(c -> FreeCamBotController.tick());
			}
		});

		// 假人视角控制时，接近操作范围边界（客户端实体追踪边界）的 HUD 提示
//#if MC264
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "range_warning"),
				graphics -> BotViewState.renderRangeWarning(graphics));
//#else
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "range_warning"),
				(graphics, deltaTracker) -> BotViewState.renderRangeWarning(graphics));
//#endif
	}

	public static void sendOverlayMessage(Component message) {
		var player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
//#if MC12111
		player.displayClientMessage(message, true);
//#else
		player.sendOverlayMessage(message);
//#endif
	}
}
