package com.cvc.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import com.cvc.client.CvcClient;
import com.cvc.client.task.TaskStore;

/**
 * 任务执行二次确认页：
 * - 任务开启「二次确认」后，从任务页 / 首页按钮 / 快捷键启动时先弹原版确认框
 * - 「确认」开始执行，「取消」或 Esc 返回来源界面（为空时直接回到游戏）
 */
public class TaskConfirmScreen extends ConfirmScreen {
	public TaskConfirmScreen(String taskId, String taskName, Screen cancelTarget, Screen confirmTarget) {
		super(confirmed -> handle(confirmed, taskId, taskName, cancelTarget, confirmTarget),
				Component.literal("确认执行任务？"),
				Component.literal("任务: " + (taskName == null ? "" : taskName) + "\n点击「确认」后开始执行"),
				Component.literal("确认"), Component.literal("取消"));
	}

	/** ConfirmScreen 构造期间会调用父类 init 注册按钮，回调只使用构造参数与静态方法 */
	private static void handle(boolean confirmed, String taskId, String taskName,
			Screen cancelTarget, Screen confirmTarget) {
		Minecraft mc = Minecraft.getInstance();
		if (confirmed) {
			String error = TaskStore.start(taskId);
			if (mc != null && mc.player != null) {
				CvcClient.sendOverlayMessage(Component.literal(error != null ? error : "开始执行: " + taskName));
			}
			if (mc != null) {
				mc.setScreenAndShow(confirmTarget);
			}
		} else if (mc != null) {
			mc.setScreenAndShow(cancelTarget);
		}
	}
}
