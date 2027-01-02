package com.cvc.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.cvc.client.control.FgaPossessionController;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 假人控制页面：基于 Carpet 的 /player 指令，点击按钮直接发包生效。
 */
public class FakePlayerScreen extends ScaledScreen {
	private static final int PANEL_W = 460;
	private static final int PANEL_H = 256;
	private static final int MAX_LIST_ENTRIES = 10;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;
	private static final int COLOR_SELECTED = 0x55FFFFFF;
	private static final int COLOR_SELECTED_HOVER = 0x80FFFFFF;
	private static final int COLOR_HOVER = 0x30FFFFFF;

	private int ox;
	private int oy;

	private EditBox nameBox;
	private EditBox prefixBox;
	private EditBox attackTicksBox;
	private EditBox useTicksBox;
	private EditBox safeAfkBox;

	private Button spawnHereBtn;
	private Button spawnAtBtn;
	private Button spawnSavedBtn;
	private Button offlineBtn;
	private Button stopBtn;
	private Button saveStateBtn;
	private Button backpackBtn;
	private Button controlBtn;
	private Button listPrevBtn;
	private Button listNextBtn;

	private String message = "";
	/** 当前是否检测到 FGA 夺舍控制（指令树同步完成后可能变化，据此更新按钮） */
	private boolean fgaAvailable = false;
	/** 已显示过的安全挂机状态，避免 tick 重复覆盖消息 */
	private String shownSafeAfkStatus = "";
	private boolean waitingBackpack = false;
	private int listPage = 0;
	/** 待确认删除的假人名；不为 null 时显示二次确认弹窗 */
	private String pendingDeleteName = null;

	private final List<NameEntry> listEntries = new ArrayList<>();
	private List<String> shownNames = List.of();

	private final String initialName;
	private final String initialMessage;

	public FakePlayerScreen() {
		this(null, null);
	}

	public FakePlayerScreen(String initialName) {
		this(initialName, null);
	}

	public FakePlayerScreen(String initialName, String initialMessage) {
		super(Component.literal("假人控制"));
		this.initialName = initialName;
		this.initialMessage = initialMessage;
	}

	@Override
	protected void initScreen() {
		ox = (this.width - PANEL_W) / 2;
		oy = (this.height - PANEL_H) / 2;
		int rx = ox + 150;
		if (initialMessage != null) {
			message = initialMessage;
		}
		shownSafeAfkStatus = FakePlayerStore.getSafeAfkStatus();

		List<String> names = FakePlayerStore.getNames();

		// 假人名称
		nameBox = new EditBox(this.font, rx + 34, oy + 22, 96, 18, Component.literal("假人名称"));
		nameBox.setMaxLength(16);
		nameBox.setHint(Component.literal("名称"));
		if (initialName != null && isValidName(initialName)) {
			nameBox.setValue(initialName);
		} else if (!names.isEmpty()) {
			nameBox.setValue(names.get(0));
		}
		nameBox.setResponder(s -> FakePlayerStore.resetBackpackRuleState());
		addRenderableWidget(nameBox);

		// 服务器假人前缀（如 bot_）：只读展示，由服务器在线假人自动识别
		prefixBox = new EditBox(this.font, rx + 204, oy + 22, 58, 18, Component.literal("前缀"));
		prefixBox.setMaxLength(16);
		prefixBox.setHint(Component.literal("自动"));
		prefixBox.setValue(FakePlayerStore.getPrefix());
		prefixBox.setEditable(false);
		prefixBox.setCanLoseFocus(false);
		prefixBox.setTextColorUneditable(0xFFB0B0B0);
		addRenderableWidget(prefixBox);

		// 上线（按钮左边缘与名称输入框对齐：rx + 34）
		spawnHereBtn = addRenderableWidget(Button.builder(Component.literal("玩家位置"), b -> spawnHere())
				.bounds(rx + 34, oy + 46, 60, 18).build());
		spawnAtBtn = addRenderableWidget(Button.builder(Component.literal("坐标上线"), b -> openCoordPage())
				.bounds(rx + 98, oy + 46, 60, 18).build());
		spawnSavedBtn = addRenderableWidget(Button.builder(Component.literal("保存位置上线"), b -> spawnSaved())
				.bounds(rx + 162, oy + 46, 84, 18).build());

		// 离线 / 停止 / 保存状态 / 打开背包
		offlineBtn = addRenderableWidget(Button.builder(Component.literal("离线"), b -> kill())
				.bounds(rx + 34, oy + 88, 40, 18).build());
		stopBtn = addRenderableWidget(Button.builder(Component.literal("停止动作"), b -> stop())
				.bounds(rx + 78, oy + 88, 52, 18).build());
		saveStateBtn = addRenderableWidget(Button.builder(Component.literal("保存假人状态"), b -> saveFakePlayerState())
				.bounds(rx + 134, oy + 88, 80, 18).build());
		backpackBtn = addRenderableWidget(Button.builder(Component.literal("打开背包"), b -> openBackpack())
				.bounds(rx + 218, oy + 88, 64, 18).build());

		// 左键
		addRenderableWidget(Button.builder(Component.literal("单次"), b -> action(true, "once", 0))
				.bounds(rx + 34, oy + 142, 34, 18).build());
		addRenderableWidget(Button.builder(Component.literal("持续"), b -> action(true, "continuous", 0))
				.bounds(rx + 72, oy + 142, 34, 18).build());
		addRenderableWidget(Button.builder(Component.literal("间隔"), b -> actionFromBox(true))
				.bounds(rx + 110, oy + 142, 34, 18).build());
		attackTicksBox = addTicksBox(rx + 148, oy + 142, "12");

		// 右键
		addRenderableWidget(Button.builder(Component.literal("单次"), b -> action(false, "once", 0))
				.bounds(rx + 34, oy + 162, 34, 18).build());
		addRenderableWidget(Button.builder(Component.literal("持续"), b -> action(false, "continuous", 0))
				.bounds(rx + 72, oy + 162, 34, 18).build());
		addRenderableWidget(Button.builder(Component.literal("间隔"), b -> actionFromBox(false))
				.bounds(rx + 110, oy + 162, 34, 18).build());
		useTicksBox = addTicksBox(rx + 148, oy + 162, "1");

		// 右侧：安全挂机阈值（默认 10 血），血量低于阈值时假人自动下线
		safeAfkBox = new EditBox(this.font, rx + 208, oy + 148, 34, 18, Component.literal("安全挂机阈值"));
		safeAfkBox.setMaxLength(2);
		safeAfkBox.setValue("10");
		addRenderableWidget(safeAfkBox);
		addRenderableWidget(Button.builder(Component.literal("设置"), b -> applySafeAfk())
				.bounds(rx + 246, oy + 148, 56, 18).build());

		// 右侧底部：更多操作 / 假人控制；安装 FGA 时自动切换为夺舍控制
		addRenderableWidget(Button.builder(Component.literal("更多操作"), b -> openActionsPage())
				.bounds(rx + 34, oy + 190, 60, 18).build());
		fgaAvailable = FgaPossessionController.isAvailable();
		controlBtn = addRenderableWidget(Button.builder(
				Component.literal(fgaAvailable ? "夺舍控制" : "出窍控制"), b -> enterFreeCamControl())
				.bounds(rx + 98, oy + 190, 72, 18).build());
		if (fgaAvailable) {
			controlBtn.setTooltip(Tooltip.create(
					Component.literal("调用 Carpet FGA Addition 夺舍假人（需服务端开启 playerPossession）")));
		}
		addRenderableWidget(Button.builder(Component.literal("返回"), b -> this.onClose())
				.bounds(ox + 8, oy + PANEL_H - 20, 44, 18).build());

		// 左侧假人列表翻页按钮（列表标题右侧）
		listPrevBtn = addRenderableWidget(Button.builder(Component.literal("<"), b -> changeListPage(-1))
				.bounds(ox + 72, oy + 20, 16, 15).build());
		listNextBtn = addRenderableWidget(Button.builder(Component.literal(">"), b -> changeListPage(1))
				.bounds(ox + 110, oy + 20, 16, 15).build());

		refreshList();
	}

	private void changeListPage(int delta) {
		int pages = Math.max(1, (FakePlayerStore.getNames().size() + MAX_LIST_ENTRIES - 1) / MAX_LIST_ENTRIES);
		int next = Math.max(0, Math.min(pages - 1, listPage + delta));
		if (next != listPage) {
			listPage = next;
			refreshList();
		}
	}

	private EditBox addTicksBox(int x, int y, String value) {
		EditBox box = new EditBox(this.font, x, y, 30, 18, Component.literal("tick"));
		box.setMaxLength(4);
		box.setValue(value);
		return addRenderableWidget(box);
	}

	private void refreshList() {
		for (NameEntry entry : listEntries) {
			removeWidget(entry);
		}
		listEntries.clear();

		List<String> names = FakePlayerStore.getNames();
		shownNames = names;
		int pages = Math.max(1, (names.size() + MAX_LIST_ENTRIES - 1) / MAX_LIST_ENTRIES);
		listPage = Math.max(0, Math.min(pages - 1, listPage));
		if (listPrevBtn != null) {
			listPrevBtn.active = listPage > 0;
		}
		if (listNextBtn != null) {
			listNextBtn.active = listPage < pages - 1;
		}
		int listX = ox + 12;
		int listY = oy + 38;
		int start = listPage * MAX_LIST_ENTRIES;
		for (int i = 0; i < MAX_LIST_ENTRIES && start + i < names.size(); i++) {
			NameEntry entry = new NameEntry(listX, listY + i * 18, 116, 17, names.get(start + i));
			listEntries.add(entry);
			addRenderableWidget(entry);
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		double mx = virtualX(mouseX);
		double my = virtualY(mouseY);
		// 左侧假人列表：滚轮翻页
		if (mx >= ox + 8 && mx <= ox + 132 && my >= oy + 20 && my <= oy + 222) {
			changeListPage(scrollY < 0 ? 1 : -1);
			return true;
		}
		// 控件矩形已是真实坐标，交给父类时必须传回事件原始坐标
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void updateControlButton() {
		if (controlBtn == null) {
			return;
		}
		boolean available = FgaPossessionController.isAvailable();
		if (available != fgaAvailable) {
			fgaAvailable = available;
			controlBtn.setMessage(Component.literal(available ? "夺舍控制" : "出窍控制"));
			controlBtn.setTooltip(available
					? Tooltip.create(Component.literal("调用 Carpet FGA Addition 夺舍假人（需服务端开启 playerPossession）"))
					: null);
		}
	}

	@Override
	public void tick() {
		super.tick();
		updateControlButton();
		// 同步自动识别出的前缀
		if (prefixBox != null) {
			String prefix = FakePlayerStore.getPrefix();
			if (!prefixBox.getValue().equals(prefix)) {
				prefixBox.setValue(prefix);
			}
		}
		// 在线假人自动识别后刷新列表
		if (!FakePlayerStore.getNames().equals(shownNames)) {
			refreshList();
		}
		// 打开背包尝试的结果反馈
		if (waitingBackpack && FakePlayerStore.getBackpackRuleState() == 2) {
			waitingBackpack = false;
			setMessage(explainBackpackFailure(FakePlayerStore.getBackpackReply()));
		}
		// 安全挂机设置流程的状态更新
		String afkStatus = FakePlayerStore.getSafeAfkStatus();
		if (afkStatus != null && !afkStatus.isEmpty() && !afkStatus.equals(shownSafeAfkStatus)) {
			shownSafeAfkStatus = afkStatus;
			setMessage(afkStatus);
		}
	}

	private void openBackpack() {
		if (!requireName()) {
			return;
		}
		String error = FakePlayerStore.openBackpack(targetName());
		if (error != null) {
			setMessage(error);
			return;
		}
		waitingBackpack = true;
		setMessage("正在尝试打开假人背包...");
	}

	/** 把服务端返回的失败信息转成简短原因 */
	private static String explainBackpackFailure(String reply) {
		String r = reply == null ? "" : reply.trim();
		String lower = r.toLowerCase(Locale.ROOT);
		if (r.isEmpty()) {
			return "未能打开背包：请确认服务端开启了 playerCommandOpenPlayerInventory 规则";
		}
		if (lower.contains("unknown") || lower.contains("incomplete") || r.contains("未知") || r.contains("不完整")) {
			return "服务端没有 inventory 指令（需要 carpet-org-addition 且开启规则）";
		}
		if (r.contains("权限") || lower.contains("permission")) {
			return "权限不足或规则选项不允许打开该假人背包";
		}
		if (r.contains("存储文件") || lower.contains("no_file_found")) {
			return "服务端没有该假人的存档文件（需先「保存假人状态」）";
		}
		if (r.contains("不存在") || r.contains("找不到") || lower.contains("not found") || lower.contains("notfound")) {
			return "服务器里找不到该假人";
		}
		return r.length() > 26 ? r.substring(0, 26) + "…" : r;
	}

	private String targetName() {
		return nameBox == null ? "" : nameBox.getValue().trim();
	}

	private boolean isValidName(String name) {
		return name.matches("[A-Za-z0-9_]{1,16}");
	}

	private void setMessage(String msg) {
		this.message = msg;
	}

	private boolean requireName() {
		String name = targetName();
		if (name.isEmpty()) {
			setMessage("请先输入假人名称");
			return false;
		}
		if (!isValidName(name)) {
			setMessage("假人名称只能包含字母、数字、下划线");
			return false;
		}
		return true;
	}

	// ---------------- 按钮动作 ----------------

	private void spawnHere() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (FakePlayerStore.isOnline(name)) {
			setMessage("假人已在线: " + name);
			return;
		}
		FakePlayerStore.addName(name);
		FakePlayerStore.spawnHere(name);
		setMessage("已上线: " + name);
		refreshList();
	}

	/** 打开「坐标上线」次级页面 */
	private void openCoordPage() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (FakePlayerStore.isOnline(name)) {
			setMessage("假人已在线: " + name);
			return;
		}
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new SpawnAtScreen(name));
		}
	}

	/**
	 * 点击假人控制按钮：
	 * - 已安装 Carpet FGA Addition 时改用 FGA 夺舍（/fga possess），直接以原生输入操作假人
	 * - 否则回退到 Tweakeroo 灵魂出窍 + /player 指令转译
	 */
	private void enterFreeCamControl() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		FakePlayerStore.setLastSelected(name);
		String error = FgaPossessionController.isAvailable()
				? FgaPossessionController.startControl(name)
				: com.cvc.client.control.FreeCamBotController.startControl(name);
		if (error != null) {
			setMessage(error);
			return;
		}
		FakePlayerStore.setLastPage("fake");
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(null);
		}
	}

	/** 打开「更多操作」次级页面 */
	private void openActionsPage() {
		if (!requireName()) {
			return;
		}
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new ActionsScreen(targetName()));
		}
	}

	private void spawnSaved() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (FakePlayerStore.isOnline(name)) {
			setMessage("假人已在线: " + name);
			return;
		}
		FakePlayerStore.addName(name);
		FakePlayerStore.spawnFromSaved(name);
		setMessage("已在保存位置上线: " + name);
		refreshList();
	}

	private void kill() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (!FakePlayerStore.isOnline(name)) {
			setMessage("假人不在线: " + name);
			return;
		}
		FakePlayerStore.kill(name);
		setMessage("已发送离线指令: " + name);
	}

	private void stop() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (!FakePlayerStore.isOnline(name)) {
			setMessage("假人不在线: " + name);
			return;
		}
		FakePlayerStore.stop(name);
		setMessage("已停止动作: " + name);
	}

	private void saveFakePlayerState() {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (!FakePlayerStore.isOnline(name)) {
			setMessage("假人不在线: " + name);
			return;
		}
		FakePlayerStore.saveFakePlayer(name);
		setMessage("已保存假人状态: " + name);
	}

	/** 安全挂机阈值：发 /playerManager safeafk set <假人> <血量> */
	private void applySafeAfk() {
		if (!requireName()) {
			return;
		}
		String raw = safeAfkBox == null ? "" : safeAfkBox.getValue().trim();
		int threshold;
		try {
			threshold = Integer.parseInt(raw);
		} catch (NumberFormatException e) {
			setMessage("安全挂机阈值格式不正确");
			return;
		}
		if (threshold < 1 || threshold > 20) {
			setMessage("安全挂机阈值需在 1-20 血之间");
			return;
		}
		String name = targetName();
		String status = FakePlayerStore.startSafeAfkSetup(name, threshold);
		shownSafeAfkStatus = status;
		setMessage(status);
	}

	private void action(boolean left, String mode, int ticks) {
		if (!requireName()) {
			return;
		}
		String name = targetName();
		if (!FakePlayerStore.isOnline(name)) {
			setMessage("假人不在线: " + name);
			return;
		}
		if (left) {
			FakePlayerStore.attack(name, mode, ticks);
		} else {
			FakePlayerStore.use(name, mode, ticks);
		}
		setMessage((left ? "左键" : "右键") + "已发送: " + describeAction(mode, ticks));
	}

	private void actionFromBox(boolean left) {
		if (!requireName()) {
			return;
		}
		EditBox box = left ? attackTicksBox : useTicksBox;
		int ticks;
		try {
			ticks = Integer.parseInt(box.getValue().trim());
		} catch (NumberFormatException e) {
			setMessage("tick 数格式不正确");
			return;
		}
		if (ticks < 1) {
			setMessage("tick 数必须不小于 1");
			return;
		}
		action(left, "interval", ticks);
	}

	private static String describeAction(String mode, int ticks) {
		switch (mode) {
			case "once":
				return "单次";
			case "continuous":
				return "持续";
			default:
				return "每 " + ticks + " tick 一次";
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
		// 1.21.11 原版会在调用 render 前自动渲染背景（含模糊），这里不能再调用 renderBackground
		// 与 MaLiLib 界面一致：半透明全屏背景，不单独画面板边框
		graphics.fill(0, 0, this.width, this.height, COLOR_SCREEN_BG);

		int rx = ox + 150;

		// 标题
		graphics.centeredText(this.font, this.title, ox + PANEL_W / 2, oy + 7, COLOR_WHITE);

		// 左侧假人列表
		graphics.text(this.font, "假人列表", ox + 12, oy + 24, COLOR_HINT, false);
		List<String> renderNames = FakePlayerStore.getNames();
		if (!renderNames.isEmpty()) {
			int pages = Math.max(1, (renderNames.size() + MAX_LIST_ENTRIES - 1) / MAX_LIST_ENTRIES);
			graphics.centeredText(this.font, (listPage + 1) + "/" + pages, ox + 99, oy + 24, COLOR_GRAY);
		}
		if (renderNames.isEmpty()) {
			graphics.text(this.font, "暂无假人", ox + 14, oy + 42, COLOR_GRAY, false);
			graphics.text(this.font, "右侧输入名字后", ox + 14, oy + 54, COLOR_GRAY, false);
			graphics.text(this.font, "点击上线", ox + 14, oy + 66, COLOR_GRAY, false);
		}

		String name = targetName();
		boolean hasName = !name.isEmpty();
		boolean validName = hasName && isValidName(name);
		boolean online = validName && FakePlayerStore.isOnline(name);

		// 名字与在线状态
		graphics.text(this.font, "名字", rx, oy + 27, COLOR_HINT, false);
		String status;
		int statusColor;
		if (!hasName) {
			status = "未选择";
			statusColor = COLOR_GRAY;
		} else if (!validName) {
			status = "不合法";
			statusColor = COLOR_MESSAGE;
		} else if (online) {
			status = "在线";
			statusColor = COLOR_WHITE;
		} else {
			status = "离线";
			statusColor = COLOR_GRAY;
		}
		graphics.text(this.font, status, rx + 134, oy + 27, statusColor, false);
		graphics.text(this.font, "前缀", rx + 174, oy + 27, COLOR_HINT, false);

		// 分区标签
		graphics.text(this.font, "上线", rx, oy + 51, COLOR_HINT, false);

		// 消息
		if (!message.isEmpty()) {
			graphics.text(this.font, message, rx + 34, oy + 116, COLOR_MESSAGE, false);
		}

		// 动作行标签
		graphics.text(this.font, "左键", rx, oy + 147, COLOR_HINT, false);
		graphics.text(this.font, "tick", rx + 182, oy + 147, COLOR_GRAY, false);
		graphics.text(this.font, "右键", rx, oy + 167, COLOR_HINT, false);
		graphics.text(this.font, "tick", rx + 182, oy + 167, COLOR_GRAY, false);

		graphics.text(this.font, "点击按钮直接发送指令", rx + 34, oy + 130, COLOR_GRAY, false);

		// 右侧安全挂机阈值说明
		graphics.text(this.font, "安全挂机阈值", rx + 208, oy + 136, COLOR_HINT, false);
		graphics.text(this.font, "低于阈值自动下线", rx + 208, oy + 183, COLOR_GRAY, false);

		// 按钮可用状态
		boolean canOperate = validName;
		spawnHereBtn.active = canOperate && !online;
		spawnAtBtn.active = canOperate && !online;
		spawnSavedBtn.active = canOperate && !online;
		offlineBtn.active = canOperate && online;
		stopBtn.active = canOperate && online;
		saveStateBtn.active = canOperate && online;
		// 背包指令未生效时按钮变灰
		backpackBtn.active = canOperate && FakePlayerStore.getBackpackRuleState() != 2;
		controlBtn.active = canOperate && online;

		//#if MC264
		superRender(graphics);
		//#else
		superRender(graphics, rawMouseX, rawMouseY, partialTick);
		//#endif
		drawConfirmModal(graphics, mouseX, mouseY);
	}

	private void drawConfirmModal(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (pendingDeleteName == null) {
			return;
		}
		int mw = 236;
		int mh = 76;
		int mx = this.width / 2 - mw / 2;
		int my = this.height / 2 - mh / 2;
		graphics.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, 0xFF666666);
		graphics.fill(mx, my, mx + mw, my + mh, 0xEE101010);
		graphics.centeredText(this.font, "确认从列表删除假人？", mx + mw / 2, my + 8, COLOR_WHITE);
		String detail = "假人: " + pendingDeleteName + "（不会影响服务器上的假人）";
		if (this.font.width(detail) > mw - 16) {
			detail = pendingDeleteName;
		}
		graphics.centeredText(this.font, detail, mx + mw / 2, my + 25, COLOR_MESSAGE);
		drawModalButton(graphics, "确认", modalConfirmX(), modalButtonY(), 72, 18, mouseX, mouseY);
		drawModalButton(graphics, "取消", modalCancelX(), modalButtonY(), 72, 18, mouseX, mouseY);
	}

	private int modalConfirmX() {
		return this.width / 2 - 80;
	}

	private int modalCancelX() {
		return this.width / 2 + 8;
	}

	private int modalButtonY() {
		return this.height / 2 - 38 + 48;
	}

	private void drawModalButton(GuiGraphicsExtractor graphics, String label, int x, int y, int w, int h,
			int mouseX, int mouseY) {
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		graphics.fill(x, y, x + w, y + h, hover ? 0xFF7A7A7A : 0xFF505050);
		graphics.fill(x, y, x + w, y + 1, 0xFF999999);
		graphics.centeredText(this.font, label, x + w / 2, y + (h - 8) / 2, hover ? COLOR_WHITE : COLOR_HINT);
	}

	private void confirmDelete() {
		String name = pendingDeleteName;
		pendingDeleteName = null;
		if (name == null) {
			return;
		}
		if (FakePlayerStore.isFavorite(name)) {
			setMessage("收藏中的假人不可删除，请先取消收藏");
			return;
		}
		FakePlayerStore.removeName(name);
		refreshList();
		setMessage("已从列表删除: " + name);
	}

	private void rememberSelection() {
		String name = targetName();
		if (isValidName(name)) {
			FakePlayerStore.setLastSelected(name);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (pendingDeleteName != null) {
			double mx = virtualX(event.x());
			double my = virtualY(event.y());
			int by = modalButtonY();
			if (my >= by && my <= by + 18) {
				if (mx >= modalConfirmX() && mx <= modalConfirmX() + 72) {
					confirmDelete();
					return true;
				}
				if (mx >= modalCancelX() && mx <= modalCancelX() + 72) {
					pendingDeleteName = null;
					return true;
				}
			}
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (pendingDeleteName != null) {
			if (event.isEscape()) {
				pendingDeleteName = null;
			}
			return true;
		}
		if (event.isEscape()) {
			// Esc：直接关闭整个界面，并记住下次按 K 回到假人控制页
			rememberSelection();
			FakePlayerStore.setLastPage("fake");
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(null);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	/** 「返回」按钮：回到主界面 */
	@Override
	public void onClose() {
		rememberSelection();
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new CvcScreen());
		} else {
			super.onClose();
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** 左侧假人列表条目：在线白名、离线灰名，点击选中 */
	private class NameEntry extends AbstractWidget {
		private final String name;

		NameEntry(int x, int y, int width, int height, String name) {
			super(x, y, width, height, Component.literal(name));
			this.name = name;
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int mouseX = graphics.mouseX();
			int mouseY = graphics.mouseY();
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			boolean selected = this.name.equals(targetName());
			int w = widgetDesignWidth(this);
			int h = widgetDesignHeight(this);
			int mx = widgetMouseX(mouseX, this);
			int my = widgetMouseY(mouseY, this);
			pushWidgetOrigin(graphics, this);
			if (selected) {
				graphics.fill(0, 0, w, h, isHovered() ? COLOR_SELECTED_HOVER : COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(0, 0, w, h, COLOR_HOVER);
			}

			// 在线白名，离线灰名；右侧留出收藏星标和删除按钮
			boolean online = FakePlayerStore.isOnline(this.name);
			boolean favorite = FakePlayerStore.isFavorite(this.name);
			String shown = this.name;
			int maxNameW = w - 30;
			while (shown.length() > 1 && FakePlayerScreen.this.font.width(shown) > maxNameW) {
				shown = shown.substring(0, shown.length() - 1);
			}
			graphics.centeredText(FakePlayerScreen.this.font, shown,
					(w - 28) / 2, (h - 8) / 2,
					online ? COLOR_WHITE : COLOR_GRAY);

			// 收藏星标（点击切换）
			int starX = w - 27;
			boolean hoverStar = mx >= starX && mx <= starX + 12 && my >= 0 && my <= h;
			graphics.text(FakePlayerScreen.this.font, favorite ? "★" : "☆", starX,
					(h - 8) / 2,
					favorite ? (hoverStar ? 0xFFFFF2A0 : 0xFFFFD45A) : (hoverStar ? COLOR_WHITE : COLOR_GRAY),
					false);

			int delX = w - 13;
			boolean hoverDel = mx >= delX && mx <= w && my >= 0 && my <= h;
			graphics.text(FakePlayerScreen.this.font, "×", delX, (h - 8) / 2,
					hoverDel ? 0xFFFF6666 : COLOR_GRAY, false);
			popWidgetOrigin(graphics);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (event.x() >= getX() + getWidth() - 14) {
				if (FakePlayerStore.isFavorite(this.name)) {
					FakePlayerScreen.this.setMessage("收藏中的假人不可删除，请先取消收藏");
					return;
				}
				pendingDeleteName = this.name;
				return;
			}
			if (event.x() >= getX() + getWidth() - 29) {
				boolean favorite = FakePlayerStore.isFavorite(this.name);
				FakePlayerStore.toggleFavorite(this.name);
				refreshList();
				FakePlayerScreen.this.setMessage((favorite ? "已取消收藏: " : "已收藏: ") + this.name);
				return;
			}
			selectName(this.name);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}

	private void selectName(String name) {
		nameBox.setValue(name);
	}
}
