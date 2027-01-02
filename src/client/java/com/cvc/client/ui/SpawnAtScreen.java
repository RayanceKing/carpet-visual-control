package com.cvc.client.ui;

import java.util.Locale;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 「坐标上线」次级页面：输入 X/Y/Z 后发送 /player <名> spawn at <x> <y> <z>。
 */
public class SpawnAtScreen extends ScaledScreen {
	private static final int PANEL_W = 250;
	private static final int PANEL_H = 120;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;

	private final String fakePlayerName;

	private int ox;
	private int oy;
	private EditBox xBox;
	private EditBox yBox;
	private EditBox zBox;
	private String message = "";

	public SpawnAtScreen(String fakePlayerName) {
		super(Component.literal("坐标上线"));
		this.fakePlayerName = fakePlayerName;
	}

	@Override
	protected void initScreen() {
		ox = (this.width - PANEL_W) / 2;
		oy = (this.height - PANEL_H) / 2;

		// 坐标默认填当前玩家坐标
		String defX = "0";
		String defY = "64";
		String defZ = "0";
		if (this.minecraft != null && this.minecraft.player != null) {
			defX = fmt2(this.minecraft.player.getX());
			defY = fmt2(this.minecraft.player.getY());
			defZ = fmt2(this.minecraft.player.getZ());
		}

		xBox = addCoordBox(ox + 34, oy + 44, defX, "X");
		yBox = addCoordBox(ox + 102, oy + 44, defY, "Y");
		zBox = addCoordBox(ox + 170, oy + 44, defZ, "Z");

		// 「返回」与其他二级页面同在面板左下角
		addRenderableWidget(Button.builder(Component.literal("返回"), b -> back())
				.bounds(ox + 8, oy + PANEL_H - 20, 44, 18).build());
		addRenderableWidget(Button.builder(Component.literal("上线"), b -> confirm())
				.bounds(ox + 56, oy + PANEL_H - 20, 68, 18).build());
	}

	private EditBox addCoordBox(int x, int y, String value, String hint) {
		EditBox box = new EditBox(this.font, x, y, 62, 16, Component.literal(hint));
		box.setMaxLength(16);
		box.setValue(value);
		box.setHint(Component.literal(hint));
		return addRenderableWidget(box);
	}

	private void confirm() {
		String x = coordValue(xBox);
		String y = coordValue(yBox);
		String z = coordValue(zBox);
		if (x == null || y == null || z == null) {
			message = "坐标格式不正确，请填写数字";
			return;
		}
		FakePlayerStore.addName(fakePlayerName);
		FakePlayerStore.spawnAt(fakePlayerName, x, y, z);
		back("已在坐标 " + x + " " + y + " " + z + " 上线: " + fakePlayerName);
	}

	private void back() {
		back(null);
	}

	private void back(String message) {
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new FakePlayerScreen(fakePlayerName, message));
		}
	}

	private static String coordValue(EditBox box) {
		String s = box.getValue().trim();
		if (s.isEmpty()) {
			return null;
		}
		try {
			double value = Double.parseDouble(s);
			if (Double.isNaN(value) || Double.isInfinite(value)) {
				return null;
			}
			return String.format(Locale.ROOT, "%.2f", value);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String fmt2(double value) {
		return String.format(Locale.ROOT, "%.2f", value);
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
		graphics.text(this.font, "假人: " + FakePlayerStore.resolveName(fakePlayerName), ox + 34, oy + 28, COLOR_HINT, false);
		graphics.text(this.font, "坐标", ox + 8, oy + 48, COLOR_HINT, false);

		if (!message.isEmpty()) {
			graphics.text(this.font, message, ox + 34, oy + 66, COLOR_MESSAGE, false);
		}

		graphics.text(this.font, "可用负数和小数", ox + 130, oy + PANEL_H - 17, COLOR_GRAY, false);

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
