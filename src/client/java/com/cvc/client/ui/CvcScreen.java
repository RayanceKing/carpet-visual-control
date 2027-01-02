package com.cvc.client.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.render.GuiContext;

import com.cvc.client.CvcClient;
import com.cvc.client.fakeplayer.FakePlayerStore;
import com.cvc.client.home.HomeLayoutStore;
import com.cvc.client.music.AllMusicStore;
import com.cvc.client.task.TaskStore;
import com.cvc.client.task.TaskStore.Task;

/**
 * 主界面：快捷指令入口（可拖动调整位置） + 首页任务按钮 + 相关模组版本信息。
 * 继承 GuiBase 以便注册到 MaLiLib 的配置界面切换下拉栏。
 */
public class CvcScreen extends GuiBase {
	private static final int BTN_W = 140;
	private static final int BTN_H = 20;
	/** 默认纵向间距：按 10px 网格对齐，按钮间留 10px（一格）间隙 */
	private static final int STEP = 30;
	/** 编辑布局时的网格大小（px），拖动会吸附到网格上 */
	private static final int GRID = 10;
	/** 按钮最小宽度（px） */
	private static final int MIN_BTN_W = 60;

	private static final String[][] RELATED_MODS = {
			{ "carpet-visual-control", "本模组" },
			{ "fabric-api", "Fabric API" },
			{ "malilib", "MaLiLib" },
			{ "litematica", "Litematica" },
			{ "minihud", "MiniHUD" },
			{ "tweakeroo", "Tweakeroo" },
			{ "itemscroller", "ItemScroller" },
			{ "carpet", "Carpet" }
	};

	private final List<String[]> versionLines = new ArrayList<>();
	/** 可拖动的按钮：key -> 按钮（key 用于持久化位置） */
	private final Map<String, ButtonGeneric> layoutButtons = new LinkedHashMap<>();
	/** 各按钮的原始文字（修改宽度后按新宽度重新截断） */
	private final Map<String, String> buttonLabels = new LinkedHashMap<>();
	/** 各按钮的默认位置（恢复默认时用） */
	private final Map<String, int[]> defaultPositions = new LinkedHashMap<>();
	/** 进入编辑模式时的位置快照（取消时恢复） */
	private final Map<String, int[]> editSnapshot = new LinkedHashMap<>();
	private ButtonGeneric adjustButton;
	private ToggleButton cancelButton;
	private ToggleButton resetButton;
	private boolean editMode = false;
	private String draggingKey = null;
	private double dragOffsetX;
	private double dragOffsetY;
	private String resizingKey = null;
	private double resizeStartX;
	private int resizeStartWidth;
	private String hint = "";

	/** 支持显示/隐藏的按钮（取消 / 恢复默认只在编辑布局时显示） */
	private static class ToggleButton extends ButtonGeneric {
		ToggleButton(int x, int y, int width, int height, String text) {
			super(x, y, width, height, text);
		}

		void setShown(boolean shown) {
			this.visible = shown;
		}
	}

	public CvcScreen() {
		setTitle("Carpet Visual Control");
	}

	@Override
	public void initGui() {
		super.initGui();
		FakePlayerStore.setLastPage("main");
		editMode = false;
		draggingKey = null;
		resizingKey = null;
		hint = "";
		layoutButtons.clear();
		buttonLabels.clear();
		defaultPositions.clear();
		editSnapshot.clear();
		cancelButton = null;
		resetButton = null;

		// 默认布局全部对齐到 10px 网格：列间距 10px，行间距 30px（20px 高按钮 + 一格间隙）
		int totalW = BTN_W * 2 + GRID;
		int startX = snapDown(Math.max(GRID, (this.width - totalW) / 2));
		int leftX = startX;
		int rightX = startX + BTN_W + GRID;
		int y0 = snapDown(Math.max(30, this.height / 2 - 85));

		addLayoutButton("fake", leftX, y0, "假人控制", () -> {
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(new FakePlayerScreen());
			}
		});
		addLayoutButton("carpet", leftX, y0 + STEP, "Carpet设置", () -> {
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(new CarpetSettingsScreen());
			}
		});
		if (AllMusicStore.isClientModLoaded()) {
			addLayoutButton("music", leftX, y0 + STEP * 2, "点歌", () -> {
				if (this.minecraft != null) {
					this.minecraft.setScreenAndShow(new AllMusicScreen());
				}
			});
		}
		addLayoutButton("tasks", leftX, y0 + STEP * 3, "指令任务", () -> {
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(new TaskScreen());
			}
		});
		addLayoutButton("library", leftX, y0 + STEP * 4, "指令库", () -> {
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(new CommandLibraryScreen());
			}
		});

		// 首页任务按钮：在任务页点「加首页」后出现在这里，点击直接运行
		int py = y0;
		for (Task t : TaskStore.getTasks()) {
			if (!t.pinned) {
				continue;
			}
			String id = t.id;
			String name = t.name;
			addLayoutButton("task:" + id, rightX, py, name, () -> runTask(id, name));
			py += STEP;
		}

		// 调整 UI 按钮固定在右上角，不参与拖动；编辑时左上角显示 取消 / 恢复默认
		adjustButton = addButton(new ButtonGeneric(Math.max(2, this.width - 74), 8,
				Math.min(66, Math.max(40, this.width - 4)), 18, "调整UI"),
				(button, mouseButton) -> {
					toggleEditMode();
//#if MC264
					return true;
//#endif
				});
		cancelButton = addButton(new ToggleButton(6, 8, 62, 18, "取消"),
				(button, mouseButton) -> {
					cancelEdit();
//#if MC264
					return true;
//#endif
				});
		resetButton = addButton(new ToggleButton(72, 8, 76, 18, "恢复默认"),
				(button, mouseButton) -> {
					restoreDefaults();
//#if MC264
					return true;
//#endif
				});
		cancelButton.setShown(false);
		resetButton.setShown(false);

		versionLines.clear();
		FabricLoader loader = FabricLoader.getInstance();
		for (String[] entry : RELATED_MODS) {
			Optional<ModContainer> container = loader.getModContainer(entry[0]);
			String version = container
					.map(c -> c.getMetadata().getVersion().getFriendlyString())
					.orElse("未安装");
			versionLines.add(new String[]{ entry[1], version });
		}
	}

	private void addLayoutButton(String key, int defaultX, int defaultY, String label, Runnable action) {
		int dx = clamp(defaultX, 0, Math.max(0, this.width - BTN_W));
		int dy = clamp(defaultY, 0, Math.max(0, this.height - BTN_H));
		defaultPositions.put(key, new int[]{ dx, dy });
		int w = BTN_W;
		int x = dx;
		int y = dy;
		int[] saved = HomeLayoutStore.get(key);
		if (saved != null) {
			if (saved.length > 2 && saved[2] > 0) {
				w = snapWidth(saved[2], Math.max(MIN_BTN_W, this.width - 4));
			}
			// 读取旧布局时也吸附到网格，保证按钮都在格子里
			x = snapX(saved[0], w);
			y = snapY(saved[1]);
		}
		ButtonGeneric button = new ButtonGeneric(x, y, w, BTN_H, fitLabel(label, w - 10));
		ButtonGeneric added = addButton(button, (b, mouseButton) -> {
			if (!editMode) {
				action.run();
			}
//#if MC264
			return true;
//#endif
		});
		layoutButtons.put(key, added);
		buttonLabels.put(key, label);
	}

	private String fitLabel(String label, int maxWidth) {
		if (label == null) {
			return "";
		}
		if (this.font.width(label) <= maxWidth) {
			return label;
		}
		String s = label;
		while (s.length() > 1 && this.font.width(s + "…") > maxWidth) {
			s = s.substring(0, s.length() - 1);
		}
		return s + "…";
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static int snapDown(int value) {
		return Math.floorDiv(value, GRID) * GRID;
	}

	private void runTask(String id, String name) {
		Task task = TaskStore.getTask(id);
		if (task != null && task.confirm && this.minecraft != null) {
			this.minecraft.setScreenAndShow(new TaskConfirmScreen(id, name, new CvcScreen(), null));
			return;
		}
		String error = TaskStore.start(id);
		if (this.minecraft != null && this.minecraft.player != null) {
			CvcClient.sendOverlayMessage(Component.literal(error != null ? error : "开始执行: " + name));
		}
		if (error == null && this.minecraft != null) {
			FakePlayerStore.setLastPage("main");
			this.minecraft.setScreenAndShow(null);
		}
	}

	private void toggleEditMode() {
		if (editMode) {
			finishEdit();
		} else {
			enterEdit();
		}
	}

	private void enterEdit() {
		editMode = true;
		draggingKey = null;
		resizingKey = null;
		editSnapshot.clear();
		for (Map.Entry<String, ButtonGeneric> e : layoutButtons.entrySet()) {
			ButtonGeneric btn = e.getValue();
			editSnapshot.put(e.getKey(), new int[]{ btn.getX(), btn.getY(), btn.getWidth() });
		}
		if (adjustButton != null) {
			adjustButton.setDisplayString("完成");
		}
		if (cancelButton != null) {
			cancelButton.setShown(true);
		}
		if (resetButton != null) {
			resetButton.setShown(true);
		}
		hint = "左键拖动移动，右键拖动改宽度，自动吸附网格，点「完成」保存";
	}

	private void leaveEdit() {
		editMode = false;
		draggingKey = null;
		resizingKey = null;
		editSnapshot.clear();
		if (adjustButton != null) {
			adjustButton.setDisplayString("调整UI");
		}
		if (cancelButton != null) {
			cancelButton.setShown(false);
		}
		if (resetButton != null) {
			resetButton.setShown(false);
		}
	}

	private void finishEdit() {
		if (!editMode) {
			return;
		}
		saveLayout();
		leaveEdit();
		hint = "首页布局已保存";
	}

	private void cancelEdit() {
		if (!editMode) {
			return;
		}
		for (Map.Entry<String, int[]> e : editSnapshot.entrySet()) {
			ButtonGeneric btn = layoutButtons.get(e.getKey());
			if (btn != null) {
				int[] snap = e.getValue();
				btn.setPosition(snap[0], snap[1]);
				if (snap.length > 2) {
					btn.setWidth(snap[2]);
					updateButtonLabel(e.getKey(), snap[2]);
				}
			}
		}
		leaveEdit();
		hint = "已取消修改";
	}

	private void restoreDefaults() {
		if (!editMode) {
			return;
		}
		for (Map.Entry<String, ButtonGeneric> e : layoutButtons.entrySet()) {
			int[] pos = defaultPositions.get(e.getKey());
			if (pos != null) {
				ButtonGeneric btn = e.getValue();
				btn.setWidth(BTN_W);
				btn.setPosition(snapX(pos[0], BTN_W), snapY(pos[1]));
				updateButtonLabel(e.getKey(), BTN_W);
			}
		}
		hint = "已恢复默认位置和宽度，点「完成」保存";
	}

	private void updateButtonLabel(String key, int width) {
		ButtonGeneric btn = layoutButtons.get(key);
		String label = buttonLabels.get(key);
		if (btn != null && label != null) {
			btn.setDisplayString(fitLabel(label, width - 10));
		}
	}

	private int snapX(int value, int btnWidth) {
		int snapped = Math.round(value / (float) GRID) * GRID;
		return clamp(snapped, 0, Math.max(0, this.width - btnWidth));
	}

	private int snapY(int value) {
		int snapped = Math.round(value / (float) GRID) * GRID;
		return clamp(snapped, 0, Math.max(0, this.height - BTN_H));
	}

	private int snapWidth(int value, int maxWidth) {
		int snapped = Math.round(value / (float) GRID) * GRID;
		return clamp(snapped, MIN_BTN_W, Math.max(MIN_BTN_W, maxWidth));
	}

	private void saveLayout() {
		for (Map.Entry<String, ButtonGeneric> e : layoutButtons.entrySet()) {
			ButtonGeneric btn = e.getValue();
			HomeLayoutStore.put(e.getKey(), btn.getX(), btn.getY(), btn.getWidth());
		}
		HomeLayoutStore.save();
	}

	@Override
	public boolean onMouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (editMode && (event.button() == 0 || event.button() == 1)) {
			int mx = (int) event.x();
			int my = (int) event.y();
			if (event.button() == 0
					&& ((adjustButton != null && adjustButton.isMouseOver(mx, my))
							|| (cancelButton != null && cancelButton.isMouseOver(mx, my))
							|| (resetButton != null && resetButton.isMouseOver(mx, my)))) {
				return super.onMouseClicked(event, doubleClick);
			}
			List<Map.Entry<String, ButtonGeneric>> entries = new ArrayList<>(layoutButtons.entrySet());
			for (int i = entries.size() - 1; i >= 0; i--) {
				Map.Entry<String, ButtonGeneric> e = entries.get(i);
				ButtonGeneric btn = e.getValue();
				if (btn.isMouseOver(mx, my)) {
					if (event.button() == 0) {
						draggingKey = e.getKey();
						dragOffsetX = event.x() - btn.getX();
						dragOffsetY = event.y() - btn.getY();
					} else {
						// 右键按住拖动：调整按钮宽度
						resizingKey = e.getKey();
						resizeStartX = event.x();
						resizeStartWidth = btn.getWidth();
					}
					return true;
				}
			}
		}
		return super.onMouseClicked(event, doubleClick);
	}

	@Override
	public boolean onMouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (editMode && resizingKey != null) {
			ButtonGeneric btn = layoutButtons.get(resizingKey);
			if (btn != null) {
				int rawWidth = resizeStartWidth + (int) Math.round(event.x() - resizeStartX);
				int maxWidth = Math.max(MIN_BTN_W, this.width - btn.getX());
				int nw = snapWidth(rawWidth, maxWidth);
				btn.setWidth(nw);
				updateButtonLabel(resizingKey, nw);
			}
			return true;
		}
		if (editMode && draggingKey != null) {
			ButtonGeneric btn = layoutButtons.get(draggingKey);
			if (btn != null) {
				int nx = snapX((int) Math.round(event.x() - dragOffsetX), btn.getWidth());
				int ny = snapY((int) Math.round(event.y() - dragOffsetY));
				btn.setPosition(nx, ny);
			}
			return true;
		}
		return super.onMouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean onMouseReleased(MouseButtonEvent event) {
		if (editMode && (resizingKey != null || draggingKey != null)) {
			resizingKey = null;
			draggingKey = null;
			saveLayout();
			hint = "首页布局已保存";
			return true;
		}
		return super.onMouseReleased(event);
	}

	@Override
	//#if MC264
	protected void drawTitle(GuiContext ctx) {
	//#else
	protected void drawTitle(GuiContext ctx, int mouseX, int mouseY, float partialTick) {
	//#endif
		if (editMode) {
			// 网格参考线：每 10px 一条细线，每 50px 一条稍亮的线
			for (int x = 0; x < this.width; x += GRID) {
				ctx.fill(x, 0, x + 1, this.height, x % 50 == 0 ? 0x33FFFFFF : 0x18FFFFFF);
			}
			for (int y = 0; y < this.height; y += GRID) {
				ctx.fill(0, y, this.width, y + 1, y % 50 == 0 ? 0x33FFFFFF : 0x18FFFFFF);
			}
		}
		ctx.drawCenteredString(this.font, Component.literal(fitLabel(this.getTitleString(), this.width - 4)),
				this.width / 2, 8, 0xFFFFFFFF);
		if (!hint.isEmpty()) {
			ctx.drawCenteredString(this.font, Component.literal(fitLabel(hint, this.width - 4)), this.width / 2, 21,
					editMode ? 0xFFFFE08A : 0xFF9A9A9A);
		}

		if (versionLines.isEmpty()) {
			return;
		}
		int rows = (versionLines.size() + 1) / 2;
		int blockHeight = 14 + rows * 11;
		int startY = this.height - blockHeight - 6;
		if (startY < 34) {
			startY = 34;
		}
		ctx.drawCenteredString(this.font, Component.literal("相关模组版本"), this.width / 2, startY, 0xFFC0C0C0);
		int colW = Math.min(116, Math.max(40, this.width / 2 - 6));
		int x0 = Math.max(2, this.width / 2 - colW);
		int x1 = this.width / 2 + 4;
		for (int i = 0; i < versionLines.size(); i++) {
			String[] line = versionLines.get(i);
			boolean installed = !"未安装".equals(line[1]);
			String text = fitLabel(line[0] + ": " + line[1], colW - 4);
			int lx = (i % 2 == 0) ? x0 : x1;
			int ly = startY + 14 + (i / 2) * 11;
			ctx.drawString(this.font, text, lx, ly, installed ? 0xFFE0E0E0 : 0xFF9A9A9A, false);
		}
	}

	@Override
	public void onClose() {
		// 编辑布局时按 Esc / 关闭界面：视为取消修改，不保存
		if (editMode) {
			cancelEdit();
		}
		// 记住上次关闭时在主界面，下次按 K 仍回到主界面
		FakePlayerStore.setLastPage("main");
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
