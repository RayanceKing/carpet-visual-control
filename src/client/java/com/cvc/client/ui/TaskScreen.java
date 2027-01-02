package com.cvc.client.ui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import com.mojang.blaze3d.platform.InputConstants;

import com.cvc.client.fakeplayer.FakePlayerStore;
import com.cvc.client.task.TaskStore;
import com.cvc.client.task.TaskStore.Task;

/**
 * 指令任务页面：
 * - 左侧：任务列表（名称 + 按键），底部分两行：新建 / 删除、返回 / 执行
 * - 右侧从上到下分四个区域：任务设置（名称/间隔、关联假人/快捷键）、指令（含「等待」词条）、
 *   快速填充模板、步骤列表；面板右下角为步骤操作按钮与「加首页 / 移首页」按钮
 */
public class TaskScreen extends ScaledScreen {
	private static final int PANEL_W = 460;
	private static final int PANEL_H = 256;
	private static final int LEFT_W = 150;
	private static final int MAX_TASK_ROWS = 12;
	private static final int MAX_STEP_ROWS = 4;
	/** 右侧每行控件：上方说明文字高 9，控件 18，行距 30 */
	private static final int ROW_PITCH = 30;
	private static final int LABEL_OFFSET = 10;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_INDEX = 0xFFFFD45A;
	private static final int COLOR_WAIT = 0xFF8AD8FF;
	private static final int COLOR_SCREEN_BG = 0xB0000000;
	private static final int COLOR_SELECTED = 0x55FFFFFF;
	private static final int COLOR_HOVER = 0x30FFFFFF;
	private static final int COLOR_LOG_BG = 0x33000000;

	private int ox;
	private int oy;
	private int lx;
	private int rx;
	private int rw;
	private int stepsY;

	private EditBox nameBox;
	private EditBox intervalBox;
	private EditBox botBox;
	private EditBox commandBox;
	private CommandSuggestions commandSuggestions;
	private Button keyBtn;
	private Button pinBtn;
	private Button confirmBtn;

	private final List<AbstractWidget> editWidgets = new ArrayList<>();
	private final List<AbstractWidget> taskRows = new ArrayList<>();
	private final List<AbstractWidget> stepRows = new ArrayList<>();
	private String taskSig = "";
	private String stepSig = "";

	private String selectedId;
	private int selectedStep = -1;
	private int stepOffset = 0;
	private boolean capturing = false;
	private String message = "";
	private long messageAt = 0L;
	/** 打开页面时直接放进指令输入框的内容（从指令库跳转过来） */
	private final String pendingPrefill;

	/** 上次选中的任务，重新打开页面（例如从指令库回来）时沿用 */
	private static String lastSelectedId;

	public TaskScreen() {
		this(null);
	}

	public TaskScreen(String prefill) {
		super(Component.literal("指令任务"));
		this.pendingPrefill = prefill;
	}

	@Override
	protected void init() {
		FakePlayerStore.setLastPage("tasks");
		ox = Math.max(2, (this.width - PANEL_W) / 2);
		oy = Math.max(2, (this.height - PANEL_H) / 2);
		lx = ox + 8;
		rx = lx + LEFT_W + 10;
		rw = ox + PANEL_W - 8 - rx;
		taskSig = "";
		stepSig = "";
		taskRows.clear();
		stepRows.clear();
		editWidgets.clear();
		if (selectedId == null) {
			selectedId = lastSelectedId;
		}
		if (selected() == null) {
			selectedId = null;
			selectedStep = -1;
		}

		// 左侧底部两行：新建 / 删除；返回 / 执行（「返回」与其他二级页面同在左下角）
		int bgap = 4;
		int rowTop = oy + 210;
		int bwTop = (LEFT_W - bgap) / 2;
		addRenderableWidget(Button.builder(Component.literal("新建"), b -> createTask())
				.bounds(lx, rowTop, bwTop, 18).build());
		addRenderableWidget(Button.builder(Component.literal("删除"), b -> deleteTask())
				.bounds(lx + bwTop + bgap, rowTop, bwTop, 18).build());
		int backW = 44;
		int rowBottom = oy + PANEL_H - 20;
		addRenderableWidget(Button.builder(Component.literal("返回"), b -> goBack())
				.bounds(lx, rowBottom, backW, 18).build());
		addRenderableWidget(Button.builder(Component.literal("执行"), b -> runSelected())
				.bounds(lx + backW + bgap, rowBottom, LEFT_W - backW - bgap, 18).build());

		// 右侧编辑区（说明文字在 render 里画）
		int ry = oy + 15;
		int nameW = 136;
		int intervalW = 68;
		nameBox = new EditBox(this.font, rx, ry + LABEL_OFFSET, nameW, 18, Component.literal("任务名称"));
		nameBox.setMaxLength(32);
		nameBox.setHint(Component.literal("任务名称"));
		nameBox.setResponder(s -> {
			Task t = selected();
			if (t != null) {
				t.name = s.isBlank() ? "任务" : s;
				TaskStore.save();
			}
		});
		addEdit(nameBox);

		intervalBox = new EditBox(this.font, rx + nameW + 4, ry + LABEL_OFFSET, intervalW, 18, Component.literal("间隔"));
		intervalBox.setMaxLength(6);
		intervalBox.setHint(Component.literal("间隔ms"));
		intervalBox.setResponder(s -> {
			Task t = selected();
			if (t != null && s.matches("[0-9]+")) {
				long v = Long.parseLong(s);
				if (v >= 50L) {
					t.intervalMs = v;
					TaskStore.save();
				}
			}
		});
		addEdit(intervalBox);

		confirmBtn = addEdit(Button.builder(Component.literal("二次确认:关"), b -> toggleConfirm())
				.bounds(rx + nameW + intervalW + 8, ry + LABEL_OFFSET, rw - nameW - intervalW - 8, 18).build());

		ry += ROW_PITCH;
		botBox = new EditBox(this.font, rx, ry + LABEL_OFFSET, 104, 18, Component.literal("假人名"));
		botBox.setMaxLength(16);
		botBox.setHint(Component.literal("关联假人"));
		botBox.setResponder(s -> {
			String v = s.trim();
			if (!v.isEmpty()) {
				FakePlayerStore.setLastSelected(v);
			}
		});
		addEdit(botBox);

		keyBtn = addEdit(Button.builder(Component.literal("绑定按键"), b -> {
			capturing = true;
			keyBtn.setMessage(Component.literal("请按下按键..."));
		}).bounds(rx + 108, ry + LABEL_OFFSET, 92, 18).build());

		addEdit(Button.builder(Component.literal("清除按键"), b -> {
			Task t = selected();
			if (t != null) {
				t.key = "";
				TaskStore.rebindKeys();
				keyBtn.setMessage(Component.literal(keyLabel(t)));
			}
		}).bounds(rx + 204, ry + LABEL_OFFSET, rw - 204, 18).build());

		ry += ROW_PITCH;
		commandBox = new EditBox(this.font, rx, ry + LABEL_OFFSET, rw - 136, 18, Component.literal("指令"));
		commandBox.setMaxLength(200);
		commandBox.setHint(Component.literal("指令（Tab 补全）"));
		addEdit(commandBox);
		commandSuggestions = new CommandSuggestions(this.minecraft, this, commandBox, this.font,
				false, false, 1, 10, true, -805306368);
		// 默认 allowSuggestions 是 false，必须打开才会有补全候选项；并让 Tab 始终由补全逻辑处理，避免切换焦点
		commandSuggestions.setAllowSuggestions(true);
		commandSuggestions.setAllowHiding(false);
		commandBox.setResponder(s -> commandSuggestions.updateCommandInfo());

		// 指令行右侧按钮：等待 / 指令库 / 确定，依次靠右对齐，间距 4
		addEdit(Button.builder(Component.literal("等待"), b -> insertWait())
				.bounds(rx + rw - 132, ry + LABEL_OFFSET, 36, 18).build());
		addEdit(Button.builder(Component.literal("指令库"), b -> {
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(new CommandLibraryScreen());
			}
		}).bounds(rx + rw - 92, ry + LABEL_OFFSET, 46, 18).build());
		addEdit(Button.builder(Component.literal("确定"), b -> addStep())
				.bounds(rx + rw - 42, ry + LABEL_OFFSET, 42, 18).build());

		// 快速填充模板：两行 6 格，最后一个模板（保存位置上线）跨两格加宽
		int tplY = oy + 118;
		int tplGap = 2;
		int fw = (rw - tplGap * 5) / 6;
		int tplLeft = rx + (rw - (fw * 6 + tplGap * 5)) / 2;
		int tplCount = TaskStore.FILL_TEMPLATES.size();
		for (int i = 0; i < tplCount; i++) {
			String[] tpl = TaskStore.FILL_TEMPLATES.get(i);
			boolean firstRow = i < 6;
			int col = firstRow ? i : i - 6;
			// 第二行最后一个模板跨两格，按钮拉长一点
			int width = !firstRow && i == tplCount - 1 && col == 4 ? fw * 2 + tplGap : fw;
			addEdit(Button.builder(Component.literal(tpl[0]), b -> fill(tpl[1]))
					.bounds(tplLeft + col * (fw + tplGap), tplY + (firstRow ? 0 : 20), width, 18).build());
		}
		stepsY = oy + 174;

		// 步骤操作按钮 + 首页按钮：放在面板底部同一行，首页按钮在最右下角
		int sw = (rw - 12) / 4;
		int sy = oy + PANEL_H - 20;
		addEdit(Button.builder(Component.literal("删除步骤"), b -> deleteStep())
				.bounds(rx, sy, sw, 18).build());
		addEdit(Button.builder(Component.literal("上移"), b -> moveStep(-1))
				.bounds(rx + sw + 4, sy, sw, 18).build());
		addEdit(Button.builder(Component.literal("下移"), b -> moveStep(1))
				.bounds(rx + (sw + 4) * 2, sy, sw, 18).build());
		pinBtn = addEdit(Button.builder(Component.literal("加首页"), b -> togglePinned())
				.bounds(rx + (sw + 4) * 3, sy, sw, 18).build());

		loadTask();
		if (pendingPrefill != null) {
			commandBox.setValue(pendingPrefill);
			hint("已从指令库填入指令，点「确定」加入步骤");
		}
	}

	private <T extends AbstractWidget> T addEdit(T widget) {
		editWidgets.add(widget);
		return addRenderableWidget(widget);
	}

	// ---------------- 任务操作 ----------------

	private Task selected() {
		return selectedId == null ? null : TaskStore.getTask(selectedId);
	}

	private String keyLabel(Task t) {
		String name = TaskStore.getKeyName(t == null ? "" : t.key);
		return name.isEmpty() ? "绑定按键" : name;
	}

	private void hint(String text) {
		message = text;
		messageAt = System.currentTimeMillis();
	}

	/** 把当前选中任务的内容填到右侧编辑控件 */
	private void loadTask() {
		Task t = selected();
		if (t == null) {
			nameBox.setValue("");
			intervalBox.setValue("1000");
			commandBox.setValue("");
			selectedStep = -1;
		} else {
			nameBox.setValue(t.name);
			intervalBox.setValue(String.valueOf(t.intervalMs));
			commandBox.setValue("");
			if (selectedStep >= t.steps.size()) {
				selectedStep = t.steps.size() - 1;
			}
		}
		keyBtn.setMessage(Component.literal(keyLabel(t)));
		updateConfirmButton(t);
		// 关联假人默认留空，由玩家自己填写
		botBox.setValue("");
	}

	/** 刷新「二次确认」开关按钮文字 */
	private void updateConfirmButton(Task t) {
		if (confirmBtn != null) {
			confirmBtn.setMessage(Component.literal(t != null && t.confirm ? "二次确认:开" : "二次确认:关"));
		}
	}

	private void toggleConfirm() {
		Task t = selected();
		if (t == null) {
			return;
		}
		t.confirm = !t.confirm;
		TaskStore.save();
		updateConfirmButton(t);
		hint(t.confirm ? "已开启：执行该任务前会弹出二次确认" : "已关闭：点击执行立即开始");
	}

	private void createTask() {
		selectedId = TaskStore.create().id;
		selectedStep = -1;
		stepOffset = 0;
		loadTask();
	}

	private void togglePinned() {
		Task t = selected();
		if (t == null) {
			hint("请先新建或选择一个任务");
			return;
		}
		t.pinned = !t.pinned;
		TaskStore.save();
		hint(t.pinned ? "已添加至首页，点击首页按钮可直接运行" : "已从首页移除");
	}

	private void deleteTask() {
		if (selectedId != null) {
			TaskStore.delete(selectedId);
			List<Task> rest = TaskStore.getTasks();
			selectedId = rest.isEmpty() ? null : rest.get(rest.size() - 1).id;
			selectedStep = -1;
			stepOffset = 0;
			loadTask();
		}
	}

	private void runSelected() {
		Task t = selected();
		if (t == null) {
			hint("请先新建或选择一个任务");
			return;
		}
		if (t.confirm && this.minecraft != null) {
			this.minecraft.setScreenAndShow(new TaskConfirmScreen(t.id, t.name, new TaskScreen(), new TaskScreen()));
			return;
		}
		String error = TaskStore.start(t.id);
		hint(error != null ? error : "开始执行: " + t.name);
	}

	private void goBack() {
		FakePlayerStore.setLastPage("main");
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new CvcScreen());
		}
	}

	private void fill(String template) {
		if (selected() == null) {
			hint("请先新建或选择一个任务");
			return;
		}
		if (template.contains("%b") || template.contains("%f")) {
			String bot = botBox.getValue().trim();
			if (bot.isEmpty()) {
				hint("请先填写假人名");
				return;
			}
			commandBox.setValue(TaskStore.fillCommand(template, bot));
		} else {
			// 不依赖假人的模板（如等待词条）直接填入
			commandBox.setValue(template);
		}
	}

	/** 「等待」按钮：把等待词条填进指令框，玩家改好毫秒数后点「确定」加入步骤 */
	private void insertWait() {
		if (selected() == null) {
			hint("请先新建或选择一个任务");
			return;
		}
		String wait = TaskStore.makeWaitStep(1000L);
		commandBox.setValue(wait);
		hint("等待词条 " + wait + "：把 1000 改成需要的毫秒数，再点「确定」");
	}

	private void addStep() {
		Task t = selected();
		if (t == null) {
			hint("请先新建或选择一个任务");
			return;
		}
		String cmd = commandBox.getValue().trim();
		if (cmd.isEmpty()) {
			hint("请输入指令");
			return;
		}
		t.steps.add(cmd);
		selectedStep = t.steps.size() - 1;
		commandBox.setValue("");
		TaskStore.save();
		hint("已加入步骤 " + t.steps.size());
	}

	private void deleteStep() {
		Task t = selected();
		if (t == null || selectedStep < 0 || selectedStep >= t.steps.size()) {
			hint("请先点击选择一个步骤");
			return;
		}
		t.steps.remove(selectedStep);
		selectedStep = Math.min(selectedStep, t.steps.size() - 1);
		TaskStore.save();
	}

	private void moveStep(int delta) {
		Task t = selected();
		int target = selectedStep + delta;
		if (t == null || selectedStep < 0 || target < 0 || target >= t.steps.size()) {
			return;
		}
		String step = t.steps.set(selectedStep, t.steps.get(target));
		t.steps.set(target, step);
		selectedStep = target;
		TaskStore.save();
	}

	// ---------------- 列表刷新 ----------------

	@Override
	public void tick() {
		super.tick();
		lastSelectedId = selectedId;
		refreshLists();
		Task selTask = selected();
		boolean has = selTask != null;
		for (AbstractWidget w : editWidgets) {
			w.active = has;
		}
		if (pinBtn != null) {
			pinBtn.active = has;
			pinBtn.setMessage(Component.literal(has && selTask.pinned ? "添加至首页" : "加首页"));
		}
		if (messageAt > 0L && System.currentTimeMillis() - messageAt > 3000L) {
			message = "";
			messageAt = 0L;
		}
	}

	private void refreshLists() {
		List<Task> tasks = TaskStore.getTasks();
		StringBuilder sb = new StringBuilder(String.valueOf(TaskStore.getRunningId()))
				.append(String.valueOf(selectedId));
		for (Task t : tasks) {
			sb.append(t.id).append('|').append(t.name).append('|').append(t.key).append('\n');
		}
		String tSig = sb.toString();
		if (!tSig.equals(taskSig)) {
			taskSig = tSig;
			for (AbstractWidget w : taskRows) {
				removeWidget(w);
			}
			taskRows.clear();
			for (int i = 0; i < tasks.size() && i < MAX_TASK_ROWS; i++) {
				TaskEntry entry = new TaskEntry(lx, oy + 32 + i * 14, LEFT_W, 14, tasks.get(i));
				taskRows.add(entry);
				addRenderableWidget(entry);
			}
		}

		Task t = selected();
		List<String> steps = t == null ? List.of() : t.steps;
		stepOffset = clamp(stepOffset, 0, Math.max(0, steps.size() - MAX_STEP_ROWS));
		if (selectedStep >= 0) {
			if (selectedStep < stepOffset) {
				stepOffset = selectedStep;
			} else if (selectedStep >= stepOffset + MAX_STEP_ROWS) {
				stepOffset = selectedStep - MAX_STEP_ROWS + 1;
			}
		}
		String sSig = selectedId + "#" + selectedStep + "@" + stepOffset + "\n" + String.join("\n", steps);
		if (!sSig.equals(stepSig)) {
			stepSig = sSig;
			for (AbstractWidget w : stepRows) {
				removeWidget(w);
			}
			stepRows.clear();
			int shown = Math.min(steps.size(), MAX_STEP_ROWS);
			for (int i = 0; i < shown; i++) {
				int index = stepOffset + i;
				StepEntry entry = new StepEntry(rx, stepsY + i * 14, rw, 14, steps.get(index), index);
				stepRows.add(entry);
				addRenderableWidget(entry);
			}
		}
	}

	// ---------------- 渲染 ----------------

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
		// 与 MaLiLib 界面一致：半透明全屏背景，不单独画面板边框
		graphics.fill(0, 0, this.width, this.height, COLOR_SCREEN_BG);
		graphics.centeredText(this.font, this.title, ox + PANEL_W / 2, oy + 5, COLOR_WHITE);
		graphics.fill(lx + LEFT_W + 4, oy + 18, lx + LEFT_W + 5, oy + 250, 0x55FFFFFF);

		List<Task> tasks = TaskStore.getTasks();
		String runningText = TaskStore.getRunningText();
		if (!runningText.isEmpty()) {
			String shown = trimToWidth(runningText, LEFT_W - 4);
			graphics.text(this.font, shown, lx + LEFT_W - this.font.width(shown), oy + 18, COLOR_MESSAGE, false);
		}
		graphics.fill(lx - 2, oy + 29, lx + LEFT_W + 2, oy + 204, COLOR_LOG_BG);
		if (tasks.isEmpty()) {
			graphics.text(this.font, "点击「新建」创建任务", lx + 2, oy + 33, COLOR_GRAY, false);
		}

		Task t = selected();
		int stepCount = t == null ? 0 : t.steps.size();
		String stepHeader = "步骤 (" + stepCount + ")";
		graphics.text(this.font, stepHeader, rx, oy + 160, COLOR_HINT, false);
		int stepDescX = rx + this.font.width(stepHeader) + 6;
		graphics.text(this.font, trimToWidth("从上到下依次执行，点击步骤后可删除或移动", rx + rw - stepDescX),
				stepDescX, oy + 160, COLOR_GRAY, false);
		graphics.fill(rx - 2, stepsY - 4, rx + rw + 2, stepsY + MAX_STEP_ROWS * 14 + 2, COLOR_LOG_BG);
		if (t != null && stepCount == 0) {
			graphics.text(this.font, trimToWidth("输入指令后点「确定」加入步骤，也可用「等待」或上方模板填入", rw - 8),
					rx + 2, stepsY + 2, COLOR_GRAY, false);
		}

		// 右侧每行上方的说明：标签 + 灰色解释
		int ly = oy + 15;
		drawLabel(graphics, "任务名称", "显示在列表中", rx, rx + 136, ly);
		drawLabel(graphics, "间隔(ms)", "毫秒", rx + 140, rx + 208, ly);
		drawLabel(graphics, "执行确认", "开关", rx + 212, rx + rw, ly);
		ly += ROW_PITCH;
		drawLabel(graphics, "关联假人", "填充模板用", rx, rx + 104, ly);
		drawLabel(graphics, "快捷键", "可带 Ctrl/Shift/Alt", rx + 108, rx + rw, ly);
		ly += ROW_PITCH;
		drawLabel(graphics, "指令", "输入后点「确定」加入步骤，支持 Tab 补全", rx, rx + rw, ly);
		drawLabel(graphics, "快速填充", "点按钮填入指令框", rx, rx + rw, oy + 108);

		if (!message.isEmpty()) {
			String shown = trimToWidth(message, PANEL_W / 2 - 60);
			graphics.text(this.font, shown, ox + PANEL_W - 8 - this.font.width(shown), oy + 5, COLOR_MESSAGE, false);
		}

		//#if MC264
		superRender(graphics);
		//#else
		superRender(graphics, rawMouseX, rawMouseY, partialTick);
		//#endif
		if (t == null) {
			// 没有选中任务时盖住右侧编辑区
			graphics.fill(rx - 4, oy + 13, rx + rw + 4, oy + 254, 0xE0000000);
			graphics.centeredText(this.font, "请先在左侧新建或选择一个任务", rx + rw / 2, oy + 130, COLOR_GRAY);
		}
		// 指令输入框的 Tab 补全提示
		if (commandSuggestions != null) {
//#if MC264
			commandSuggestions.extractRenderState(graphics);
//#else
			commandSuggestions.extractRenderState(graphics, mouseX, mouseY);
//#endif
		}
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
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

	/** 画一行说明：标签（亮）+ 解释（灰），超出 maxWidth 的部分省略 */
	private void drawLabel(GuiGraphicsExtractor graphics, String label, String desc, int x, int endX, int y) {
		graphics.text(this.font, label, x, y, COLOR_HINT, false);
		int dx = x + this.font.width(label) + 4;
		if (desc != null && dx < endX) {
			graphics.text(this.font, trimToWidth(desc, endX - dx), dx, y, COLOR_GRAY, false);
		}
	}

	/** 捕获快捷键时按键上的提示：已按住的修饰键（如 Ctrl+Shift+…） */
	private String captureLabel(boolean ctrl, boolean shift, boolean alt) {
		return TaskStore.modifiersPrefix(ctrl, shift, alt) + "请按下按键...";
	}

	private void bindKey(boolean ctrl, boolean shift, boolean alt, String baseKeyName) {
		Task t = selected();
		if (t != null) {
			t.key = TaskStore.formatKey(ctrl, shift, alt, baseKeyName);
			TaskStore.rebindKeys();
			hint("已绑定 " + TaskStore.getKeyName(t.key) + "：游戏中按一次启动，再按一次停止");
		}
	}

	private static boolean isModifierKey(InputConstants.Key key) {
		if (key.getType() == InputConstants.Type.MOUSE) {
			return false;
		}
		int v = key.getValue();
		return v == InputConstants.KEY_LSHIFT || v == InputConstants.KEY_RSHIFT
				|| v == InputConstants.KEY_LCONTROL || v == InputConstants.KEY_RCONTROL
				|| v == InputConstants.KEY_LALT || v == InputConstants.KEY_RALT
//#if MC263
				|| v == InputConstants.KEY_LGUI || v == InputConstants.KEY_RGUI;
//#else
				|| v == InputConstants.KEY_LSUPER || v == InputConstants.KEY_RSUPER;
//#endif
	}

	// ---------------- 输入处理 ----------------

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (capturing) {
			capturing = false;
			bindKey(event.hasControlDown(), event.hasShiftDown(), event.hasAltDown(),
					InputConstants.Type.MOUSE.getOrCreate(event.button()).getName());
			keyBtn.setMessage(Component.literal(keyLabel(selected())));
			return true;
		}
		if (commandSuggestions != null && commandSuggestions.mouseClicked(scaleEvent(event))) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		mouseX = virtualX(mouseX);
		mouseY = virtualY(mouseY);
		if (commandSuggestions != null && commandSuggestions.mouseScrolled(Math.max(-1.0, Math.min(1.0, scrollY)))) {
			return true;
		}
		Task t = selected();
		if (t != null && mouseX >= rx && mouseX < rx + rw && mouseY >= stepsY - 4
				&& mouseY < stepsY + MAX_STEP_ROWS * 14 + 2) {
			stepOffset = clamp(stepOffset + (scrollY < 0 ? 1 : -1), 0, Math.max(0, t.steps.size() - MAX_STEP_ROWS));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (capturing) {
			// 捕获快捷键：先按住的 Ctrl/Shift/Alt 与接下来的键组成组合键，Esc 取消
			if (event.isEscape()) {
				capturing = false;
				keyBtn.setMessage(Component.literal(keyLabel(selected())));
				return true;
			}
			InputConstants.Key key = InputConstants.getKey(event);
			if (key != null && isModifierKey(key)) {
				keyBtn.setMessage(Component.literal(captureLabel(event.hasControlDown(), event.hasShiftDown(),
						event.hasAltDown())));
				return true;
			}
			capturing = false;
			if (key != null && !key.equals(InputConstants.UNKNOWN)) {
				bindKey(event.hasControlDown(), event.hasShiftDown(), event.hasAltDown(), key.getName());
			}
			keyBtn.setMessage(Component.literal(keyLabel(selected())));
			return true;
		}
		if (commandBox != null && commandBox.isFocused() && commandSuggestions.keyPressed(event)) {
			return true;
		}
		if (event.isEscape()) {
			FakePlayerStore.setLastPage("tasks");
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(null);
			}
			return true;
		}
		if (event.isConfirmation()
				&& commandBox != null && commandBox.isFocused()) {
			addStep();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		FakePlayerStore.setLastPage("tasks");
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ---------------- 列表条目控件 ----------------

	/** 左侧任务条目：名称 + 按键，正在执行时带 ▶ */
	private class TaskEntry extends AbstractWidget {
		private final Task task;

		TaskEntry(int x, int y, int width, int height, Task task) {
			super(x, y, width, height, Component.literal(task.name));
			this.task = task;
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int mouseX = graphics.mouseX();
			int mouseY = graphics.mouseY();
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			boolean sel = task.id.equals(selectedId);
			if (sel) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), COLOR_HOVER);
			}
			int x = getX() + 3;
			int y = getY() + 3;
			if (task.id.equals(TaskStore.getRunningId())) {
				graphics.text(TaskScreen.this.font, "▶", x, y, COLOR_MESSAGE, false);
				x += TaskScreen.this.font.width("▶") + 2;
			}
			int maxW = getX() + getWidth() - x - 4;
			String key = TaskStore.getKeyName(task.key);
			if (!key.isEmpty()) {
				String badge = "[" + key + "]";
				int badgeW = TaskScreen.this.font.width(badge);
				graphics.text(TaskScreen.this.font, badge, getX() + getWidth() - badgeW - 3, y, COLOR_INDEX, false);
				maxW -= badgeW + 4;
			}
			graphics.text(TaskScreen.this.font, trimToWidth(task.name, maxW), x, y,
					sel ? COLOR_WHITE : COLOR_HINT, false);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (!task.id.equals(selectedId)) {
				selectedId = task.id;
				selectedStep = -1;
				stepOffset = 0;
				loadTask();
			}
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}

	/** 右侧步骤条目：序号 + 指令（等待词条显示为「等待 xxx ms」并高亮） */
	private class StepEntry extends AbstractWidget {
		private final int index;
		private final boolean waitStep;

		StepEntry(int x, int y, int width, int height, String command, int index) {
			super(x, y, width, height, Component.literal(TaskStore.stepDisplay(command)));
			this.index = index;
			this.waitStep = TaskStore.isWaitStep(command);
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int mouseX = graphics.mouseX();
			int mouseY = graphics.mouseY();
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			boolean sel = index == selectedStep;
			if (sel) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), COLOR_HOVER);
			}
			int x = getX() + 3;
			int y = getY() + 3;
			String prefix = (index + 1) + ". ";
			graphics.text(TaskScreen.this.font, prefix, x, y, COLOR_INDEX, false);
			int px = TaskScreen.this.font.width(prefix);
			graphics.text(TaskScreen.this.font, trimToWidth(getMessage().getString(), getWidth() - px - 6),
					x + px, y, waitStep && !sel ? COLOR_WAIT : (sel ? COLOR_WHITE : COLOR_HINT), false);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			selectedStep = index;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}
}
