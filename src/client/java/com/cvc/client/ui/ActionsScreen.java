package com.cvc.client.ui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 「更多操作」次级页面：潜行/冲刺/跳跃/视角/转向/移动/载具/物品/快捷栏 等 carpet /player 子指令。
 */
public class ActionsScreen extends ScaledScreen {
	private static final int PANEL_W = 460;
	private static final int PANEL_H = 256;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;

	private final String fakePlayerName;
	private final List<Button> actionButtons = new ArrayList<>();

	private int ox;
	private int oy;
	private EditBox hotbarBox;
	private String message = "";

	public ActionsScreen(String fakePlayerName) {
		super(Component.literal("更多操作"));
		this.fakePlayerName = fakePlayerName;
	}

	@Override
	protected void initScreen() {
		ox = (this.width - PANEL_W) / 2;
		oy = (this.height - PANEL_H) / 2;
		int bx = ox + 54;

		// 潜行
		actionButton("蹲下", bx, oy + 40, 44, "sneak");
		actionButton("起身", bx + 48, oy + 40, 44, "unsneak");
		// 冲刺
		actionButton("冲刺", bx, oy + 62, 44, "sprint");
		actionButton("取消", bx + 48, oy + 62, 44, "unsprint");
		// 动作
		actionButton("跳跃", bx, oy + 84, 44, "jump once");
		actionButton("换手", bx + 48, oy + 84, 44, "swapHands once");
		actionButton("丢一个", bx + 96, oy + 84, 48, "drop once");
		actionButton("丢整组", bx + 148, oy + 84, 52, "dropStack once");
		// 视角
		String[] lookDirs = {"north", "south", "east", "west", "up", "down"};
		String[] lookNames = {"北", "南", "东", "西", "上", "下"};
		for (int i = 0; i < lookDirs.length; i++) {
			actionButton(lookNames[i], bx + i * 34, oy + 106, 30, "look " + lookDirs[i]);
		}
		// 转向
		actionButton("左转", bx, oy + 128, 40, "turn left");
		actionButton("右转", bx + 44, oy + 128, 40, "turn right");
		actionButton("向后", bx + 88, oy + 128, 40, "turn back");
		// 移动
		actionButton("前进", bx, oy + 150, 40, "move forward");
		actionButton("后退", bx + 44, oy + 150, 40, "move backward");
		actionButton("左移", bx + 88, oy + 150, 40, "move left");
		actionButton("右移", bx + 132, oy + 150, 40, "move right");
		// 载具
		actionButton("上载具", bx, oy + 172, 50, "mount");
		actionButton("骑任意", bx + 54, oy + 172, 50, "mount anything");
		actionButton("下车", bx + 108, oy + 172, 44, "dismount");
		// 快捷栏
		hotbarBox = new EditBox(this.font, bx, oy + 194, 26, 18, Component.literal("快捷栏"));
		hotbarBox.setMaxLength(1);
		hotbarBox.setValue("1");
		addRenderableWidget(hotbarBox);
		actionButton("切换", bx + 30, oy + 194, 44, null);

		// 「返回」与其他二级页面同在面板左下角
		addRenderableWidget(Button.builder(Component.literal("返回"), b -> back())
				.bounds(ox + 8, oy + PANEL_H - 20, 44, 18).build());
	}

	/** cmd 为 null 时表示按钮动作自定义（如快捷栏切换） */
	private Button actionButton(String label, int x, int y, int w, String cmd) {
		Button button = Button.builder(Component.literal(label), b -> {
			if (cmd != null) {
				FakePlayerStore.playerAction(fakePlayerName, cmd);
				message = "已发送: " + label;
			} else {
				switchHotbar();
			}
		}).bounds(x, y, w, 18).build();
		actionButtons.add(button);
		return addRenderableWidget(button);
	}

	private void switchHotbar() {
		String slot = hotbarBox.getValue().trim();
		if (!slot.matches("[1-9]")) {
			message = "快捷栏槽位需为 1-9";
			return;
		}
		FakePlayerStore.playerAction(fakePlayerName, "hotbar " + slot);
		message = "已切换到快捷栏 " + slot;
	}

	private void back() {
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new FakePlayerScreen(fakePlayerName));
		}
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
		// 1.21.11 原版会自动渲染背景（含模糊），这里不能再调用 renderBackground
		// 与 MaLiLib 界面一致：半透明全屏背景，不单独画面板边框
		graphics.fill(0, 0, this.width, this.height, COLOR_SCREEN_BG);

		graphics.centeredText(this.font, this.title, ox + PANEL_W / 2, oy + 7, COLOR_WHITE);

		boolean online = FakePlayerStore.isOnline(fakePlayerName);
		String fullName = FakePlayerStore.resolveName(fakePlayerName);
		graphics.text(this.font, "假人: " + fullName + (online ? "（在线）" : "（离线）"),
				ox + 16, oy + 24, online ? COLOR_WHITE : COLOR_GRAY, false);

		int lx = ox + 16;
		graphics.text(this.font, "潜行", lx, oy + 45, COLOR_HINT, false);
		graphics.text(this.font, "冲刺", lx, oy + 67, COLOR_HINT, false);
		graphics.text(this.font, "动作", lx, oy + 89, COLOR_HINT, false);
		graphics.text(this.font, "视角", lx, oy + 111, COLOR_HINT, false);
		graphics.text(this.font, "转向", lx, oy + 133, COLOR_HINT, false);
		graphics.text(this.font, "移动", lx, oy + 155, COLOR_HINT, false);
		graphics.text(this.font, "载具", lx, oy + 177, COLOR_HINT, false);
		graphics.text(this.font, "快捷栏", lx, oy + 199, COLOR_HINT, false);

		graphics.text(this.font, "持续移动需回主页面点「停止动作」", ox + 262, oy + 155, COLOR_GRAY, false);
		graphics.text(this.font, "槽位 1-9", ox + 130, oy + 199, COLOR_GRAY, false);

		if (!message.isEmpty()) {
			graphics.text(this.font, message, ox + 56, oy + PANEL_H - 17, COLOR_MESSAGE, false);
		}

		// 只有假人在线才能操作
		for (Button button : actionButtons) {
			button.active = online;
		}

		//#if MC264
		superRender(graphics);
		//#else
		superRender(graphics, rawMouseX, rawMouseY, partialTick);
		//#endif
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) {
			back();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
