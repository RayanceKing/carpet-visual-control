package com.cvc.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.cvc.client.CvcClient;
import com.cvc.client.task.TaskStore;

/**
 * 任务执行二次确认页：
 * - 任务开启「二次确认」后，从任务页 / 首页按钮 / 快捷键启动时先弹此页
 * - 「确认」开始执行，「取消」或 Esc 返回来源界面（来源为空时直接回到游戏）
 */
public class TaskConfirmScreen extends ScaledScreen {
	private static final int MODAL_W = 300;
	private static final int MODAL_H = 84;
	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;

	private final String taskId;
	private final String taskName;
	/** 取消后返回的界面；null 表示直接回到游戏 */
	private final Screen cancelTarget;
	/** 确认开始后返回的界面；null 表示直接回到游戏 */
	private final Screen confirmTarget;

	public TaskConfirmScreen(String taskId, String taskName, Screen cancelTarget, Screen confirmTarget) {
		super(Component.literal("确认执行任务"));
		this.taskId = taskId;
		this.taskName = taskName == null ? "" : taskName;
		this.cancelTarget = cancelTarget;
		this.confirmTarget = confirmTarget;
	}

	private int modalX() {
		return this.width / 2 - MODAL_W / 2;
	}

	private int modalY() {
		return this.height / 2 - 42;
	}

	private int modalConfirmX() {
		return modalX() + 74;
	}

	private int modalCancelX() {
		return modalX() + 154;
	}

	private int modalButtonY() {
		return modalY() + 56;
	}

	@Override
	protected void initScreen() {
		// 页面全部为自绘弹窗，无需注册原生控件
	}

	@Override
	//#if MC264
	protected void renderContent(GuiGraphicsExtractor graphics) {
		int mouseX = designMouseX(graphics.mouseX());
		int mouseY = designMouseY(graphics.mouseY());
	//#else
	protected void renderContent(GuiGraphicsExtractor graphics, int rawMouseX, int rawMouseY, float partialTick) {
		int mouseX = designMouseX(rawMouseX);
		int mouseY = designMouseY(rawMouseY);
	//#endif
		// 与其他二级页面一致：半透明全屏背景，不画面板边框
		graphics.fill(0, 0, this.width, this.height, COLOR_SCREEN_BG);
		int mx = modalX();
		int my = modalY();
		graphics.fill(mx - 1, my - 1, mx + MODAL_W + 1, my + MODAL_H + 1, 0xFF666666);
		graphics.fill(mx, my, mx + MODAL_W, my + MODAL_H, 0xEE101010);
		graphics.centeredText(this.font, "确认执行任务？", mx + MODAL_W / 2, my + 9, COLOR_WHITE);
		graphics.text(this.font, trimToWidth("任务: " + taskName, MODAL_W - 16), mx + 8, my + 29,
				COLOR_MESSAGE, false);
		graphics.centeredText(this.font, "点击「确认」后开始执行", mx + MODAL_W / 2, my + 42, COLOR_GRAY);
		drawModalButton(graphics, "确认", modalConfirmX(), modalButtonY(), 72, 18, mouseX, mouseY);
		drawModalButton(graphics, "取消", modalCancelX(), modalButtonY(), 72, 18, mouseX, mouseY);
	}

	private void drawModalButton(GuiGraphicsExtractor graphics, String label, int x, int y, int w, int h,
			int mouseX, int mouseY) {
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		graphics.fill(x, y, x + w, y + h, hover ? 0xFF7A7A7A : 0xFF505050);
		graphics.fill(x, y, x + w, y + 1, 0xFF999999);
		graphics.centeredText(this.font, label, x + w / 2, y + (h - 8) / 2, hover ? COLOR_WHITE : COLOR_HINT);
	}

	private String trimToWidth(String text, int maxWidth) {
		if (text == null || maxWidth <= 0) {
			return "";
		}
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		String s = text;
		while (s.length() > 1 && this.font.width(s + "…") > maxWidth) {
			s = s.substring(0, s.length() - 1);
		}
		return s + "…";
	}

	private void confirm() {
		String error = TaskStore.start(taskId);
		if (this.minecraft != null && this.minecraft.player != null) {
			CvcClient.sendOverlayMessage(Component.literal(error != null ? error : "开始执行: " + taskName));
		}
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(confirmTarget);
		}
	}

	private void cancel() {
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(cancelTarget);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = virtualX(event.x());
		double my = virtualY(event.y());
		int by = modalButtonY();
		if (my >= by && my <= by + 18) {
			if (mx >= modalConfirmX() && mx <= modalConfirmX() + 72) {
				confirm();
				return true;
			}
			if (mx >= modalCancelX() && mx <= modalCancelX() + 72) {
				cancel();
				return true;
			}
		}
		// 模态弹窗：吞掉其他点击
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) {
			cancel();
			return true;
		}
		// 模态弹窗：屏蔽其他按键
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
