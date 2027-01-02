package com.cvc.client.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;


import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import com.cvc.client.command.CommandCompat;
import com.cvc.client.command.CommandLibrary;
import com.cvc.client.command.CommandLibrary.Entry;
import com.cvc.client.command.CommandNotes;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * 指令库页面（与 Carpet 设置页同一形式）：
 * - 左侧：全部 + 按顶层指令分的组（两列按钮，可滚动）
 * - 中间：搜索框 + 该分组下的指令用法列表（翻页）
 * - 右侧：选中指令的详情（完整用法、参数、填入效果）+ 假人名 + 「填入任务」
 */
public class CommandLibraryScreen extends ScaledScreen {
	private static final int PANEL_W = 460;
	private static final int PANEL_H = 256;
	private static final int PAGE_SIZE = 10;
	private static final int GROUP_COLS = 2;
	private static final int GROUP_ROWS = 9;
	private static final int GROUP_PAGE_SIZE = GROUP_COLS * GROUP_ROWS;
	private static final int GROUP_W = 56;
	private static final int GROUP_H = 15;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_INDEX = 0xFFFFD45A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;
	private static final int COLOR_SELECTED = 0x55FFFFFF;
	private static final int COLOR_SELECTED_HOVER = 0x80FFFFFF;
	private static final int COLOR_HOVER = 0x30FFFFFF;

	private int ox;
	private int oy;
	private int bx;
	private int lx;
	private int dx;
	private int dw;

	private String selectedGroup = "";
	private String query = "";
	private int page = 0;
	private int groupPage = 0;
	private Entry selectedEntry = null;
	private String message = "点击指令查看详情，再点「填入任务」";

	private List<String> groups = new ArrayList<>();
	private Map<String, Integer> counts = new LinkedHashMap<>();
	private List<Entry> currentList = new ArrayList<>();
	private final List<AbstractWidget> groupWidgets = new ArrayList<>();
	private final List<AbstractWidget> entryWidgets = new ArrayList<>();
	private String groupSig = "";

	private static final int PARAMS_PER_PAGE = 2;

	private EditBox searchBox;
	private Button prevBtn;
	private Button nextBtn;
	private Button groupPrevBtn;
	private Button groupNextBtn;
	private Button paramPrevBtn;
	private Button paramNextBtn;

	/** 当前选中指令的参数名（按出现顺序） */
	private List<String> paramNames = new ArrayList<>();
	/** 参数名 -> 用户填写的值；默认全部为空 */
	private final Map<String, String> paramValues = new LinkedHashMap<>();
	private final List<AbstractWidget> paramWidgets = new ArrayList<>();
	private final Map<String, Button> boolButtons = new LinkedHashMap<>();
	private int paramPage = 0;
	/** 上一次构建参数控件对应的指令，切指令时清空已填的值 */
	private String lastParamEntry = "";
	/** 等待二次确认执行一次的指令；不为 null 时显示确认弹窗 */
	private String pendingRunCommand = null;
	/** 参数输入框 -> 参数名（用于 Tab 补全） */
	private final Map<EditBox, String> paramBoxParams = new LinkedHashMap<>();
	/** Tab 补全循环状态：记录上次补全的输入框、候选列表与序号 */
	private EditBox tabBox;
	private String tabParam = "";
	private String tabLastApplied = "";
	private List<String> tabOptions = new ArrayList<>();
	private int tabIndex = 0;

	public CommandLibraryScreen() {
		super(Component.literal("指令库"));
	}

	@Override
	protected void init() {
		FakePlayerStore.setLastPage("library");
		ox = Math.max(2, (this.width - PANEL_W) / 2);
		oy = Math.max(2, (this.height - PANEL_H) / 2);
		bx = ox + 8;
		lx = ox + 124;
		dx = ox + 276;
		dw = 178;
		groupWidgets.clear();
		entryWidgets.clear();
		groupSig = "";

		// 左侧：全部 + 各顶层指令分组（refreshGroups 里创建）
		addRenderableWidget(new GroupButton(bx, oy + 6, 116, 16, ""));

		// 左侧分组翻页按钮（按整页翻，避免一格格滚动时两列错位）
		groupPrevBtn = addRenderableWidget(Button.builder(Component.literal("上页"), b -> changeGroupPage(-1))
				.bounds(bx, oy + 196, 36, 15).build());
		groupNextBtn = addRenderableWidget(Button.builder(Component.literal("下页"), b -> changeGroupPage(1))
				.bounds(bx + 80, oy + 196, 36, 15).build());

		// 左下角：返回 / 重新同步（「返回」与其他二级页面同在左下角）
		addRenderableWidget(Button.builder(Component.literal("返回"), b -> goBack())
				.bounds(bx, oy + PANEL_H - 20, 44, 18).build());
		addRenderableWidget(Button.builder(Component.literal("重新同步"), b -> {
			String s = this.minecraft == null ? null : CommandLibrary.resync(this.minecraft);
			message = s == null ? "不在游戏内，无法同步" : s;
			groupSig = "";
			refreshGroups();
			refreshEntries();
		}).bounds(bx + 48, oy + PANEL_H - 20, 68, 18).build());

		// 中间：搜索框 + 翻页
		searchBox = new EditBox(this.font, lx, oy + 5, 146, 18, Component.literal("搜索"));
		searchBox.setMaxLength(40);
		searchBox.setHint(Component.literal("搜索指令，例如 attack"));
		searchBox.setValue(query);
		searchBox.setResponder(s -> {
			query = s.trim();
			page = 0;
			refreshEntries();
		});
		addRenderableWidget(searchBox);
		prevBtn = addRenderableWidget(Button.builder(Component.literal("上页"), b -> {
			if (page > 0) {
				page--;
				refreshEntries();
			}
		}).bounds(lx, oy + 222, 40, 16).build());
		nextBtn = addRenderableWidget(Button.builder(Component.literal("下页"), b -> {
			page++;
			refreshEntries();
		}).bounds(lx + 106, oy + 222, 40, 16).build());

		// 右侧参数区翻页按钮（参数多于 2 个时分页）
		paramPrevBtn = addRenderableWidget(Button.builder(Component.literal("<"), b -> changeParamPage(-1))
				.bounds(dx + dw - 46, oy + 99, 20, 14).build());
		paramNextBtn = addRenderableWidget(Button.builder(Component.literal(">"), b -> changeParamPage(1))
				.bounds(dx + dw - 24, oy + 99, 20, 14).build());
//#if MC264
		paramPrevBtn.setVisible(false);
		paramNextBtn.setVisible(false);
//#else
		paramPrevBtn.visible = false;
		paramNextBtn.visible = false;
//#endif

		// 右侧底部：执行一次（二次确认） / 填入任务
		addRenderableWidget(Button.builder(Component.literal("执行一次"), b -> askRunOnce())
				.bounds(dx, oy + 212, dw, 18).build());
		addRenderableWidget(Button.builder(Component.literal("填入任务"), b -> fillSelected())
				.bounds(dx, oy + 232, dw, 18).build());

		rebuildParamControls();
		refreshGroups();
		refreshEntries();
	}

	private void goBack() {
		FakePlayerStore.setLastPage("main");
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new CvcScreen());
		}
	}

	/** 选中一条指令：右侧显示详情，参数输入清空等待填写 */
	private void selectEntry(Entry e) {
		selectedEntry = e;
		rebuildParamControls();
		message = paramNames.isEmpty() ? "点「填入任务」把它放进指令任务的输入框" : "请先填写下方参数，再点「填入任务」";
	}

	private int paramPages() {
		return Math.max(1, (paramNames.size() + PARAMS_PER_PAGE - 1) / PARAMS_PER_PAGE);
	}

	private void changeParamPage(int delta) {
		int next = clamp(paramPage + delta, 0, paramPages() - 1);
		if (next != paramPage) {
			paramPage = next;
			rebuildParamControls();
		}
	}

	/** 根据选中指令的参数重建输入控件：布尔参数点击切换，其余手动输入；默认全部为空 */
	private void rebuildParamControls() {
		for (AbstractWidget w : paramWidgets) {
			removeWidget(w);
		}
		paramWidgets.clear();
		boolButtons.clear();
		paramBoxParams.clear();
		tabBox = null;
		tabOptions.clear();
		tabLastApplied = "";

		String key = selectedEntry == null ? "" : selectedEntry.group + "|" + selectedEntry.text;
		if (!key.equals(lastParamEntry)) {
			lastParamEntry = key;
			paramValues.clear();
			paramPage = 0;
		}
		paramNames = selectedEntry == null ? new ArrayList<>() : CommandLibrary.paramNames(selectedEntry.text);
		paramValues.keySet().removeIf(k -> !paramNames.contains(k));
		if (selectedEntry == null || paramNames.isEmpty()) {
			updateParamPageButtons();
			return;
		}
		int pages = paramPages();
		paramPage = clamp(paramPage, 0, pages - 1);
		int start = paramPage * PARAMS_PER_PAGE;
		for (int i = 0; i < PARAMS_PER_PAGE && start + i < paramNames.size(); i++) {
			String pname = paramNames.get(start + i);
			int ctrlY = oy + 123 + i * 28;
			if (CommandLibrary.isBoolParam(selectedEntry, pname)) {
				Button btn = Button.builder(Component.literal(boolLabel(pname)), b -> toggleBool(pname))
						.bounds(dx, ctrlY, dw, 18).build();
				paramWidgets.add(addRenderableWidget(btn));
				boolButtons.put(pname, btn);
			} else {
				EditBox box = new EditBox(this.font, dx, ctrlY, dw, 18, Component.literal(pname));
				box.setMaxLength(100);
				box.setHint(Component.literal("<" + pname + "> 手动输入"));
				box.setValue(paramValues.getOrDefault(pname, ""));
				box.setResponder(s -> paramValues.put(pname, s.trim()));
				paramWidgets.add(addRenderableWidget(box));
				paramBoxParams.put(box, pname);
			}
		}
		updateParamPageButtons();
	}

	private String boolLabel(String pname) {
		String v = paramValues.get(pname);
		return v == null || v.isEmpty() ? "点击选择: true / false" : v;
	}

	private void toggleBool(String pname) {
		String cur = paramValues.getOrDefault(pname, "");
		String next = cur.isEmpty() ? "true" : (cur.equals("true") ? "false" : "true");
		paramValues.put(pname, next);
		Button btn = boolButtons.get(pname);
		if (btn != null) {
			btn.setMessage(Component.literal(next));
		}
	}

	private void updateParamPageButtons() {
		int pages = paramPages();
		boolean show = selectedEntry != null && pages > 1;
		if (paramPrevBtn != null) {
//#if MC264
			paramPrevBtn.setVisible(show);
//#else
			paramPrevBtn.visible = show;
//#endif
			paramPrevBtn.active = paramPage > 0;
		}
		if (paramNextBtn != null) {
//#if MC264
			paramNextBtn.setVisible(show);
//#else
			paramNextBtn.visible = show;
//#endif
			paramNextBtn.active = paramPage < pages - 1;
		}
	}

	/** 用参数值拼出完整指令；未填写的参数保留 <xxx> 占位（用于预览） */
	private String buildCommand(Entry e, boolean keepPlaceholders) {
		String result = e.text;
		for (String pname : paramNames) {
			String v = paramValues.get(pname);
			if (v == null || v.isEmpty()) {
				if (keepPlaceholders) {
					continue;
				}
				v = "";
			}
			result = result.replace("<" + pname + ">", v);
		}
		return result.startsWith("/") ? result : "/" + result;
	}

	private void fillSelected() {
		if (selectedEntry == null) {
			message = "请先选择一条指令";
			return;
		}
		if (!checkParamsFilled()) {
			return;
		}
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new TaskScreen(buildCommand(selectedEntry, false)));
		}
	}

	/** 检查必填参数是否填写完整；未填时更新提示并返回 false */
	private boolean checkParamsFilled() {
		if (!paramNames.isEmpty()) {
			List<String> missing = new ArrayList<>();
			for (String pname : paramNames) {
				String v = paramValues.get(pname);
				if (v == null || v.isEmpty()) {
					missing.add("<" + pname + ">");
				}
			}
			if (!missing.isEmpty()) {
				message = trimToWidth("请先填写参数: " + String.join(" ", missing), dw);
				return false;
			}
		}
		return true;
	}

	/** 「执行一次」：校验参数后弹出二次确认 */
	private void askRunOnce() {
		if (selectedEntry == null) {
			message = "请先选择一条指令";
			return;
		}
		if (!checkParamsFilled()) {
			return;
		}
		pendingRunCommand = buildCommand(selectedEntry, false);
	}

	private void confirmRunOnce() {
		String cmd = pendingRunCommand;
		pendingRunCommand = null;
		if (cmd == null) {
			return;
		}
		FakePlayerStore.sendCommand(cmd);
		message = trimToWidth("已执行: " + cmd, dw);
	}

	private void cancelRunOnce() {
		pendingRunCommand = null;
		message = "已取消执行";
	}

	private int modalX() {
		return this.width / 2 - 170;
	}

	private int modalY() {
		return this.height / 2 - 42;
	}

	private int modalConfirmX() {
		return modalX() + 94;
	}

	private int modalCancelX() {
		return modalX() + 174;
	}

	private int modalButtonY() {
		return modalY() + 56;
	}

	/** 执行一次前的二次确认弹窗 */
	private void drawConfirmModal(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (pendingRunCommand == null) {
			return;
		}
		int mw = 340;
		int mh = 84;
		int mx = modalX();
		int my = modalY();
		graphics.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, 0xFF666666);
		graphics.fill(mx, my, mx + mw, my + mh, 0xEE101010);
		graphics.centeredText(this.font, "确认执行指令？", mx + mw / 2, my + 9, COLOR_WHITE);
		graphics.text(this.font, trimToWidth(pendingRunCommand, mw - 16), mx + 8, my + 29,
				COLOR_INDEX, false);
		graphics.centeredText(this.font, "点击「确认」后发送到服务器执行一次", mx + mw / 2, my + 42,
				COLOR_GRAY);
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

	// ---------------- 参数 Tab 补全 ----------------

	/** 拼出用于补全的输入：前面的参数换成已填写的值，只保留到当前参数为止 */
	private String buildCompletionInput(String pname, String typed) {
		if (selectedEntry == null || selectedEntry.text == null) {
			return null;
		}
		String[] tokens = selectedEntry.text.trim().split("\\s+");
		StringBuilder sb = new StringBuilder();
		for (String token : tokens) {
			List<String> names = CommandLibrary.paramNames(token);
			String replaced = token;
			boolean hasCurrent = false;
			for (String n : names) {
				if (n.equals(pname)) {
					hasCurrent = true;
					replaced = replaced.replace("<" + n + ">", typed);
				} else {
					String v = paramValues.get(n);
					if (v == null || v.isEmpty()) {
						return null;
					}
					replaced = replaced.replace("<" + n + ">", v);
				}
			}
			if (sb.length() > 0) {
				sb.append(' ');
			}
			sb.append(replaced);
			if (hasCurrent) {
				return sb.toString();
			}
		}
		return null;
	}

	/** 按 Tab：请求当前参数的补全候选；连续按 Tab 在候选中循环 */
	private void completeParam(EditBox box, String pname) {
		if (selectedEntry == null) {
			return;
		}
		String typed = box.getValue();
		if (box == tabBox && pname.equals(tabParam) && typed.equals(tabLastApplied) && !tabOptions.isEmpty()) {
			tabIndex = (tabIndex + 1) % tabOptions.size();
			applyParamSuggestion(box, pname, tabOptions.get(tabIndex));
			return;
		}
		if (this.minecraft == null || this.minecraft.getConnection() == null) {
			message = "不在游戏内，无法补全";
			return;
		}
		String input = buildCompletionInput(pname, typed);
		if (input == null) {
			message = "请先填写前面的参数";
			return;
		}
		try {
			ClientPacketListener conn = this.minecraft.getConnection();
			CompletableFuture<Suggestions> future = CommandCompat.request(conn, input);
			if (future == null) {
				message = "补全失败";
				return;
			}
			if (future.isDone()) {
				handleParamSuggestions(box, pname, typed, future.join());
			} else {
				future.thenAccept(s -> {
					if (this.minecraft != null) {
						this.minecraft.execute(() -> {
//#if MC262
							if (this.minecraft.gui.screen() == this) {
//#else
							if (this.minecraft.screen == this) {
//#endif
								handleParamSuggestions(box, pname, typed, s);
							}
						});
					}
				});
			}
		} catch (RuntimeException e) {
			message = "补全失败";
		}
	}

	private void handleParamSuggestions(EditBox box, String pname, String typed, Suggestions suggestions) {
		if (!box.getValue().equals(typed)) {
			return;
		}
		List<String> texts = new ArrayList<>();
		if (suggestions != null) {
			for (Suggestion s : suggestions.getList()) {
				String t = s.getText();
				if (t != null && !t.isEmpty() && !texts.contains(t)) {
					texts.add(t);
				}
			}
		}
		if (texts.isEmpty()) {
			message = "没有可补全的内容";
			return;
		}
		tabBox = box;
		tabParam = pname;
		tabOptions = texts;
		tabIndex = 0;
		applyParamSuggestion(box, pname, texts.get(0));
	}

	private void applyParamSuggestion(EditBox box, String pname, String value) {
		tabLastApplied = value;
		box.setValue(value);
		box.setCursorPosition(value.length());
		box.setHighlightPos(value.length());
		paramValues.put(pname, value.trim());
		message = "补全: " + value;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	// ---------------- 列表刷新 ----------------

	@Override
	public void tick() {
		super.tick();
		if (refreshGroups()) {
			refreshEntries();
		}
	}

	/** 分组列表变化（重新同步过）时重建左侧按钮；返回是否重建了 */
	private boolean refreshGroups() {
		List<Entry> all = CommandLibrary.getEntries();
		Map<String, Integer> nextCounts = new LinkedHashMap<>();
		for (Entry e : all) {
			nextCounts.merge(e.group, 1, Integer::sum);
		}
		String sig = CommandLibrary.getVersion() + "|" + String.join(",", nextCounts.keySet());
		if (sig.equals(groupSig)) {
			return false;
		}
		groupSig = sig;
		counts = nextCounts;
		groups = new ArrayList<>(counts.keySet());
		if (!selectedGroup.isEmpty() && !counts.containsKey(selectedGroup)) {
			selectedGroup = "";
		}
		if (selectedEntry != null && !containsText(all, selectedEntry.text)) {
			selectedEntry = null;
			rebuildParamControls();
		}
		rebuildGroupButtons();
		return true;
	}

	private int groupPages() {
		return Math.max(1, (groups.size() + GROUP_PAGE_SIZE - 1) / GROUP_PAGE_SIZE);
	}

	private void rebuildGroupButtons() {
		for (AbstractWidget w : groupWidgets) {
			removeWidget(w);
		}
		groupWidgets.clear();
		int pages = groupPages();
		groupPage = clamp(groupPage, 0, pages - 1);
		int start = groupPage * GROUP_PAGE_SIZE;
		for (int i = 0; i < GROUP_PAGE_SIZE && start + i < groups.size(); i++) {
			GroupButton btn = new GroupButton(bx + (i % GROUP_COLS) * (GROUP_W + 4), oy + 25 + (i / GROUP_COLS) * 16,
					GROUP_W, GROUP_H, groups.get(start + i));
			addRenderableWidget(btn);
			groupWidgets.add(btn);
		}
		if (groupPrevBtn != null) {
			groupPrevBtn.active = groupPage > 0;
//#if MC264
			groupPrevBtn.setVisible(pages > 1);
//#else
			groupPrevBtn.visible = pages > 1;
//#endif
		}
		if (groupNextBtn != null) {
			groupNextBtn.active = groupPage < pages - 1;
//#if MC264
			groupNextBtn.setVisible(pages > 1);
//#else
			groupNextBtn.visible = pages > 1;
//#endif
		}
	}

	private void changeGroupPage(int delta) {
		int pages = groupPages();
		int next = clamp(groupPage + delta, 0, pages - 1);
		if (next != groupPage) {
			groupPage = next;
			rebuildGroupButtons();
		}
	}

	private static boolean containsText(List<Entry> list, String text) {
		for (Entry e : list) {
			if (e.text.equals(text)) {
				return true;
			}
		}
		return false;
	}

	private void refreshEntries() {
		for (AbstractWidget w : entryWidgets) {
			removeWidget(w);
		}
		entryWidgets.clear();
		String filter = query.toLowerCase(Locale.ROOT);
		currentList = new ArrayList<>();
		for (Entry e : CommandLibrary.getEntries()) {
			boolean inGroup = selectedGroup.isEmpty() || e.group.equals(selectedGroup);
			if (inGroup && (filter.isEmpty() || e.text.toLowerCase(Locale.ROOT).contains(filter))) {
				currentList.add(e);
			}
		}
		int maxPage = Math.max(0, (currentList.size() - 1) / PAGE_SIZE);
		page = clamp(page, 0, maxPage);
		prevBtn.active = page > 0;
		nextBtn.active = page < maxPage;
		int start = page * PAGE_SIZE;
		for (int i = 0; i < PAGE_SIZE && start + i < currentList.size(); i++) {
			EntryRow row = new EntryRow(lx, oy + 36 + i * 18, 146, 17, currentList.get(start + i));
			addRenderableWidget(row);
			entryWidgets.add(row);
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

		// 左侧信息 + 分组页码
		int total = CommandLibrary.getEntries().size();
		graphics.text(this.font, "其他 mod 指令库", bx, oy + 172, COLOR_GRAY, false);
		graphics.text(this.font, "共 " + total + " 条用法，" + groups.size() + " 个指令", bx, oy + 184, COLOR_GRAY, false);
		graphics.centeredText(this.font, (groupPage + 1) + "/" + groupPages(), bx + 58, oy + 200, COLOR_HINT);

		// 列表标题 + 页码
		String header;
		if (!query.isEmpty()) {
			header = "搜索: " + query;
		} else {
			header = selectedGroup.isEmpty() ? "全部指令" : "/" + selectedGroup;
		}
		header += " (" + currentList.size() + ")";
		graphics.text(this.font, trimToWidth(header, 146), lx, oy + 25, COLOR_HINT, false);
		if (currentList.isEmpty()) {
			graphics.text(this.font, "没有匹配的指令", lx + 4, oy + 42, COLOR_GRAY, false);
		}
		int maxPage = Math.max(0, (currentList.size() - 1) / PAGE_SIZE);
		graphics.centeredText(this.font, (page + 1) + "/" + (maxPage + 1), lx + 73, oy + 226, COLOR_HINT);

		// 详情区背景
		graphics.fill(dx - 3, oy + 4, dx + dw + 2, oy + PANEL_H - 5, 0x33000000);

		if (selectedEntry == null) {
			graphics.text(this.font, "请从列表选择一条指令", dx, oy + 60, COLOR_GRAY, false);
		} else {
			Entry e = selectedEntry;
			graphics.text(this.font, trimToWidth("/" + e.group, dw - 4), dx, oy + 10, COLOR_WHITE, false);
			graphics.text(this.font, trimToWidth("该指令共 " + counts.getOrDefault(e.group, 0) + " 条用法", dw),
					dx, oy + 21, COLOR_GRAY, false);

			int ty = oy + 31;
			for (String line : wrapText("/" + e.text, dw - 4, 4)) {
				graphics.text(this.font, line, dx, ty, COLOR_HINT, false);
				ty += 10;
			}

			// 注释：这条指令大概是做什么的
			graphics.text(this.font, "注释:", dx, oy + 72, COLOR_GRAY, false);
			int ny = oy + 82;
			for (String line : wrapText(CommandNotes.note(e), dw - 4, 2)) {
				graphics.text(this.font, line, dx, ny, COLOR_HINT, false);
				ny += 10;
			}

			// 参数要求（每页最多显示 2 个参数的输入，分页查看）
			if (paramNames.isEmpty()) {
				graphics.text(this.font, "参数: 无", dx, oy + 102, COLOR_INDEX, false);
			} else {
				graphics.text(this.font, "参数 (" + (paramPage + 1) + "/" + paramPages() + " 页)",
						dx, oy + 102, COLOR_HINT, false);
				int start = paramPage * PARAMS_PER_PAGE;
				for (int i = 0; i < PARAMS_PER_PAGE && start + i < paramNames.size(); i++) {
					String pname = paramNames.get(start + i);
					boolean bool = CommandLibrary.isBoolParam(e, pname);
					String req = "<" + pname + "> " + CommandNotes.paramRequirement(e.group, pname, bool);
					graphics.text(this.font, trimToWidth(req, dw), dx, oy + 114 + i * 28,
							COLOR_INDEX, false);
				}
			}

			// 填入效果预览：未填写的参数保留 <xxx> 占位
			graphics.text(this.font, "填入效果:", dx, oy + 172, COLOR_GRAY, false);
			int fy = oy + 182;
			for (String line : wrapText(buildCommand(e, true), dw - 4, 2)) {
				graphics.text(this.font, line, dx, fy, COLOR_WHITE, false);
				fy += 10;
			}
		}

		if (!message.isEmpty()) {
			graphics.text(this.font, trimToWidth(message, dw), dx, oy + 202, COLOR_MESSAGE, false);
		}

		//#if MC264
		superRender(graphics);
		//#else
		superRender(graphics, rawMouseX, rawMouseY, partialTick);
		//#endif
		drawConfirmModal(graphics, mouseX, mouseY);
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

	private List<String> wrapText(String text, int maxWidth, int maxLines) {
		List<String> lines = new ArrayList<>();
		if (text == null) {
			return lines;
		}
		String rest = text;
		while (!rest.isEmpty() && lines.size() < maxLines) {
			int i = 0;
			while (i < rest.length() && this.font.width(rest.substring(0, i + 1)) <= maxWidth) {
				i++;
			}
			if (i == 0) {
				i = 1;
			}
			if (i < rest.length() && lines.size() == maxLines - 1) {
				lines.add(trimToWidth(rest, maxWidth));
				rest = "";
			} else {
				lines.add(rest.substring(0, i));
				rest = rest.substring(i);
			}
		}
		return lines;
	}

	// ---------------- 输入处理 ----------------

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (pendingRunCommand != null) {
			double mx = virtualX(event.x());
			double my = virtualY(event.y());
			int by = modalButtonY();
			if (my >= by && my <= by + 18) {
				if (mx >= modalConfirmX() && mx <= modalConfirmX() + 72) {
					confirmRunOnce();
					return true;
				}
				if (mx >= modalCancelX() && mx <= modalCancelX() + 72) {
					cancelRunOnce();
					return true;
				}
			}
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		mouseX = virtualX(mouseX);
		mouseY = virtualY(mouseY);
		if (pendingRunCommand != null) {
			return true;
		}
		int dir = scrollY < 0 ? 1 : -1;
		// 左侧分组按钮区域：滚轮整页翻分组
		if (mouseX >= bx && mouseX < lx && mouseY >= oy + 25 && mouseY < oy + 25 + GROUP_ROWS * 16) {
			changeGroupPage(dir);
			return true;
		}
		// 中间列表：滚轮翻页
		if (mouseX >= lx && mouseX < dx && mouseY >= oy + 36 && mouseY < oy + 216) {
			page += dir;
			refreshEntries();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (pendingRunCommand != null) {
			if (event.isEscape()) {
				cancelRunOnce();
			}
			return true;
		}
		// Tab 用于补全参数，不要跳转到下一个控件
		if (event.isCycleFocus() && this.getFocused() instanceof EditBox box) {
			String pname = paramBoxParams.get(box);
			if (pname != null) {
				completeParam(box, pname);
			}
			return true;
		}
		if (event.isEscape()) {
			FakePlayerStore.setLastPage("library");
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(null);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		FakePlayerStore.setLastPage("library");
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ---------------- 控件 ----------------

	/** 左侧分组按钮：全部 / 某个顶层指令 */
	private class GroupButton extends AbstractWidget {
		private final String key;

		GroupButton(int x, int y, int width, int height, String key) {
			super(x, y, width, height, Component.literal(key.isEmpty() ? "全部" : key));
			this.key = key;
		}

		private boolean isSelected() {
			return query.isEmpty() && selectedGroup.equals(this.key);
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int mouseX = graphics.mouseX();
			int mouseY = graphics.mouseY();
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			if (isSelected()) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(),
						isHovered() ? COLOR_SELECTED_HOVER : COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), COLOR_HOVER);
			}
			graphics.centeredText(CommandLibraryScreen.this.font, trimToWidth(getMessage().getString(), getWidth() - 6),
					getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, isSelected() ? COLOR_WHITE : COLOR_HINT);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			selectedGroup = this.key;
			page = 0;
			if (searchBox != null && !searchBox.getValue().isEmpty()) {
				searchBox.setValue("");
			} else {
				refreshEntries();
			}
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}

	/** 中间指令条目：完整用法，右侧灰色显示所属分组（仅「全部」视图） */
	private class EntryRow extends AbstractWidget {
		private final Entry entry;

		EntryRow(int x, int y, int width, int height, Entry entry) {
			super(x, y, width, height, Component.literal(entry.text));
			this.entry = entry;
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int mouseX = graphics.mouseX();
			int mouseY = graphics.mouseY();
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			boolean sel = selectedEntry == this.entry;
			if (sel) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(),
						isHovered() ? COLOR_SELECTED_HOVER : COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), COLOR_HOVER);
			}
			int x = getX() + 3;
			int y = getY() + (getHeight() - 8) / 2;
			graphics.text(CommandLibraryScreen.this.font, "/", x, y, COLOR_INDEX, false);
			int px = CommandLibraryScreen.this.font.width("/");
			int maxW = getWidth() - px - 8;
			if (selectedGroup.isEmpty()) {
				String group = CommandLibraryScreen.this.trimToWidth(this.entry.group, 42);
				int groupW = CommandLibraryScreen.this.font.width(group);
				graphics.text(CommandLibraryScreen.this.font, group, getX() + getWidth() - groupW - 3, y,
						COLOR_GRAY, false);
				maxW -= groupW + 4;
			}
			graphics.text(CommandLibraryScreen.this.font,
					CommandLibraryScreen.this.trimToWidth(this.entry.text, Math.max(10, maxW)), x + px, y,
					sel ? COLOR_WHITE : COLOR_HINT, false);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			// 只选中查看详情；不再支持双击直接填入任务
			selectEntry(this.entry);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}
}
