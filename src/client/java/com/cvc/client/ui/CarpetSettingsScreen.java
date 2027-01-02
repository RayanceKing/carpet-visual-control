package com.cvc.client.ui;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.ChatFormatting;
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

import com.cvc.client.carpet.CarpetGlobalLockStore;
import com.cvc.client.carpet.CarpetRuleStore;
import com.cvc.client.carpet.CarpetRuleStore.Rule;
import com.cvc.client.carpet.CarpetStateStore;
import com.cvc.client.fakeplayer.FakePlayerStore;

/**
 * Carpet 设置页面：全部/收藏 + 服务器原生分类 + 搜索 + 规则列表（右侧显示状态） + 详情/设置/查询/锁定面板。
 */
public class CarpetSettingsScreen extends ScaledScreen {
	private static final int PANEL_W = 460;
	private static final int PANEL_H = 256;
	private static final int PAGE_SIZE = 10;
	private static final int CATEGORY_PAGE_SIZE = 18;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;
	private static final int COLOR_SELECTED = 0x55FFFFFF;
	private static final int COLOR_SELECTED_HOVER = 0x80FFFFFF;
	private static final int COLOR_HOVER = 0x30FFFFFF;
	private static final int COLOR_LOCKED = 0xFFFFD45A;
	private static final int COLOR_STATE_KNOWN = 0xFFFFFFFF;

	private int ox;
	private int oy;
	private int bx;
	private int lx;
	private int dx;
	private int dw;

	private String selectedCat = "ALL";
	private String query = "";
	private int page = 0;
	private int categoryPage = 0;
	private Rule selectedRule = null;
	private String message = "选择规则后可查询/设置/锁定";
	/** 修改规则前的二次确认弹窗内容 */
	private String confirmTitle = null;
	private String confirmDetail = null;
	private Runnable confirmAction = null;

	private List<Rule> currentList = new ArrayList<>();
	private final List<AbstractWidget> categoryWidgets = new ArrayList<>();
	private final List<AbstractWidget> ruleWidgets = new ArrayList<>();
	private final List<AbstractWidget> dynamicWidgets = new ArrayList<>();
	private int ruleVersion = -1;

	private EditBox searchBox;
	private EditBox valueBox;
	private Button prevBtn;
	private Button nextBtn;
	private Button categoryPrevBtn;
	private Button categoryNextBtn;
	private Button categoryPageIndicator;
	private Button lockBtn;
	private Button favBtn;

	private final ArrayDeque<Rule> queryQueue = new ArrayDeque<>();
	private boolean queryInFlight = false;
	private long querySentAt = 0L;
	private long nextQueryAt = 0L;
	private int queryDone = 0;
	private int queryTotal = 0;

	public CarpetSettingsScreen() {
		super(Component.literal("Carpet设置"));
	}

	@Override
	protected void initScreen() {
		ox = (this.width - PANEL_W) / 2;
		oy = (this.height - PANEL_H) / 2;
		if (ox < 2) {
			ox = 2;
		}
		if (oy < 2) {
			oy = 2;
		}
		bx = ox + 8;
		lx = ox + 124;
		dx = ox + 276;
		dw = 178;
		ruleWidgets.clear();
		dynamicWidgets.clear();
		categoryWidgets.clear();

		// 左侧：全部 / 收藏 + 分类按钮（两列分页，服务器分类变化时自动刷新）
		rebuildCategories();
		ruleVersion = CarpetRuleStore.getVersion();

		// 左下角：返回 / 一键查询（「返回」与其他二级页面同在左下角）
		addRenderableWidget(Button.builder(Component.literal("返回"), b -> goBack())
				.bounds(bx, oy + PANEL_H - 20, 44, 18).build());
		addRenderableWidget(Button.builder(Component.literal("一键查询"), b -> startQueryAll())
				.bounds(bx + 48, oy + PANEL_H - 20, 68, 18).build());

		// 搜索框
		searchBox = new EditBox(this.font, lx, oy + 5, 146, 18, Component.literal("搜索"));
		searchBox.setMaxLength(40);
		searchBox.setHint(Component.literal("搜索规则名/ID"));
		searchBox.setValue(query);
		searchBox.setResponder(s -> {
			query = s.trim();
			page = 0;
			refreshRules();
		});
		addRenderableWidget(searchBox);

		// 翻页
		prevBtn = addRenderableWidget(Button.builder(Component.literal("上页"), b -> {
			if (page > 0) {
				page--;
				refreshRules();
			}
		}).bounds(lx, oy + 222, 40, 16).build());
		nextBtn = addRenderableWidget(Button.builder(Component.literal("下页"), b -> {
			page++;
			refreshRules();
		}).bounds(lx + 106, oy + 222, 40, 16).build());

		// 右侧详情区的收藏/值输入与按钮
		favBtn = addRenderableWidget(Button.builder(Component.literal("收藏"), b -> toggleFavorite())
				.bounds(dx + dw - 34, oy + 6, 34, 16).build());
		valueBox = new EditBox(this.font, dx, oy + 214, 84, 18, Component.literal("值"));
		valueBox.setMaxLength(128);
		valueBox.setHint(Component.literal("输入值"));
		addRenderableWidget(valueBox);
		addRenderableWidget(Button.builder(Component.literal("设置"), b -> applyValue())
				.bounds(dx + 86, oy + 214, 30, 18).build());
		addRenderableWidget(Button.builder(Component.literal("查询"), b -> queryValue())
				.bounds(dx + 118, oy + 214, 30, 18).build());
		lockBtn = addRenderableWidget(Button.builder(Component.literal("锁定"), b -> toggleLock())
				.bounds(dx + 150, oy + 214, 28, 18).build());
		lockBtn.setTooltip(Tooltip.create(Component.literal("按住Shift点击实现存档规则同步锁定（仅单人存档）")));
		lockBtn.setTooltipDelay(Duration.ZERO);

		refreshRules();
		rebuildDynamic();
		updateLockButton();
		updateFavButton();
	}

	private void rebuildCategories() {
		for (AbstractWidget w : categoryWidgets) {
			removeWidget(w);
		}
		categoryWidgets.clear();
		CategoryButton allBtn = new CategoryButton(bx, oy + 6, 56, 16, "ALL", "全部");
		addRenderableWidget(allBtn);
		categoryWidgets.add(allBtn);
		CategoryButton favBtn = new CategoryButton(bx + 59, oy + 6, 56, 16, "FAV", "收藏");
		addRenderableWidget(favBtn);
		categoryWidgets.add(favBtn);
		List<CarpetRuleStore.Category> categories = CarpetRuleStore.categories();
		int pageCount = Math.max(1, (categories.size() + CATEGORY_PAGE_SIZE - 1) / CATEGORY_PAGE_SIZE);
		categoryPage = Math.max(0, Math.min(categoryPage, pageCount - 1));
		int start = categoryPage * CATEGORY_PAGE_SIZE;
		for (int i = 0; i < CATEGORY_PAGE_SIZE && start + i < categories.size(); i++) {
			CarpetRuleStore.Category entry = categories.get(start + i);
			int col = i % 2;
			int row = i / 2;
			CategoryButton btn = new CategoryButton(bx + col * 59, oy + 25 + row * 16, 56, 15,
					entry.key(), CarpetRuleStore.categoryShortName(entry.key()));
			addRenderableWidget(btn);
			categoryWidgets.add(btn);
		}
		categoryPrevBtn = Button.builder(Component.literal("<"), b -> changeCategoryPage(-1))
				.bounds(bx, oy + 215, 22, 16).build();
		categoryPrevBtn.active = categoryPage > 0;
		addRenderableWidget(categoryPrevBtn);
		categoryWidgets.add(categoryPrevBtn);
		categoryPageIndicator = Button.builder(Component.literal((categoryPage + 1) + "/" + pageCount), b -> {
		}).bounds(bx + 25, oy + 215, 66, 16).build();
		categoryPageIndicator.active = false;
		addRenderableWidget(categoryPageIndicator);
		categoryWidgets.add(categoryPageIndicator);
		categoryNextBtn = Button.builder(Component.literal(">"), b -> changeCategoryPage(1))
				.bounds(bx + 94, oy + 215, 22, 16).build();
		categoryNextBtn.active = categoryPage < pageCount - 1;
		addRenderableWidget(categoryNextBtn);
		categoryWidgets.add(categoryNextBtn);
	}

	private void changeCategoryPage(int delta) {
		int categoryCount = CarpetRuleStore.categories().size();
		int pageCount = Math.max(1, (categoryCount + CATEGORY_PAGE_SIZE - 1) / CATEGORY_PAGE_SIZE);
		int nextPage = Math.max(0, Math.min(categoryPage + delta, pageCount - 1));
		if (nextPage != categoryPage) {
			categoryPage = nextPage;
			rebuildCategories();
		}
	}

	private void refreshRules() {
		for (AbstractWidget w : ruleWidgets) {
			removeWidget(w);
		}
		ruleWidgets.clear();

		if (!query.isEmpty()) {
			currentList = CarpetRuleStore.search(query);
		} else if ("FAV".equals(selectedCat)) {
			currentList = new ArrayList<>(CarpetStateStore.getFavoriteRules());
		} else if ("ALL".equals(selectedCat)) {
			currentList = new ArrayList<>(CarpetRuleStore.all());
		} else {
			currentList = CarpetRuleStore.byCategory(selectedCat);
		}

		int maxPage = Math.max(0, (currentList.size() - 1) / PAGE_SIZE);
		if (page > maxPage) {
			page = maxPage;
		}
		if (page < 0) {
			page = 0;
		}
		if (prevBtn != null) {
			prevBtn.active = page > 0;
		}
		if (nextBtn != null) {
			nextBtn.active = page < maxPage;
		}

		int ly = oy + 36;
		int start = page * PAGE_SIZE;
		for (int i = 0; i < PAGE_SIZE && start + i < currentList.size(); i++) {
			Rule rule = currentList.get(start + i);
			RuleEntry entry = new RuleEntry(lx, ly + i * 18, 146, 17, rule);
			addRenderableWidget(entry);
			ruleWidgets.add(entry);
		}
	}

	private void selectRule(Rule rule) {
		selectedRule = rule;
		message = "点击选项或输入值后点「设置」";
		if (valueBox != null) {
			valueBox.setValue(CarpetStateStore.getValue(rule));
		}
		rebuildDynamic();
		updateLockButton();
		updateFavButton();
	}

	private void updateLockButton() {
		if (lockBtn == null) {
			return;
		}
		boolean locked = selectedRule != null && CarpetStateStore.isLocked(selectedRule);
		lockBtn.setMessage(Component.literal(locked ? "解锁" : "锁定"));
		lockBtn.active = selectedRule != null;
	}

	private void updateFavButton() {
		if (favBtn == null) {
			return;
		}
		boolean fav = selectedRule != null && CarpetStateStore.isFavorite(selectedRule);
		favBtn.setMessage(Component.literal(fav ? "已藏" : "收藏"));
		favBtn.active = selectedRule != null;
	}

	private void toggleFavorite() {
		if (selectedRule == null) {
			message = "请先选择一条规则";
			return;
		}
		CarpetStateStore.toggleFavorite(selectedRule);
		boolean fav = CarpetStateStore.isFavorite(selectedRule);
		message = fav ? "已加入收藏" : "已取消收藏";
		updateFavButton();
		if ("FAV".equals(selectedCat) && query.isEmpty()) {
			refreshRules();
		}
	}

	private void rebuildDynamic() {
		for (AbstractWidget w : dynamicWidgets) {
			removeWidget(w);
		}
		dynamicWidgets.clear();
		if (selectedRule == null) {
			return;
		}
		List<String> options = CarpetRuleStore.effectiveOptions(selectedRule);
		if (options.isEmpty()) {
			return;
		}
		int baseY = oy + 121;
		int count = Math.min(options.size(), 8);
		boolean twoCols = count > 2;
		Rule target = selectedRule;
		for (int i = 0; i < count; i++) {
			String value = options.get(i);
			int col = twoCols ? i % 2 : 0;
			int row = twoCols ? i / 2 : i;
			int w = twoCols ? 86 : 178;
			int x = dx + col * 90;
			int y = baseY + row * 16;
			boolean selected = value.equalsIgnoreCase(CarpetStateStore.getValue(target));
			Component label = selected
					? Component.literal(value).withStyle(ChatFormatting.GREEN)
					: Component.literal(value);
			Button btn = Button.builder(label, b -> {
				if (valueBox != null) {
					valueBox.setValue(value);
				}
				String cmd = CarpetStateStore.isLocked(target)
						? "/" + target.manager + " setDefault " + target.id + " " + value
						: "/" + target.manager + " " + target.id + " " + value;
				askConfirm("确认修改 Carpet 设置？", cmd, () -> sendSet(target, value));
			}).bounds(x, y, w, 15).build();
			addRenderableWidget(btn);
			dynamicWidgets.add(btn);
		}
	}

	private void applyValue() {
		if (selectedRule == null) {
			message = "请先选择一条规则";
			return;
		}
		String value = valueBox == null ? "" : valueBox.getValue().trim();
		if (value.isEmpty()) {
			message = "请输入要设置的值";
			return;
		}
		Rule rule = selectedRule;
		String cmd = CarpetStateStore.isLocked(rule)
				? "/" + rule.manager + " setDefault " + rule.id + " " + value
				: "/" + rule.manager + " " + rule.id + " " + value;
		askConfirm("确认修改 Carpet 设置？", cmd, () -> sendSet(rule, value));
	}

	private void askConfirm(String title, String detail, Runnable action) {
		confirmTitle = title;
		confirmDetail = detail;
		confirmAction = action;
	}

	private void cancelConfirm() {
		confirmTitle = null;
		confirmDetail = null;
		confirmAction = null;
	}

	private void confirmPending() {
		Runnable action = confirmAction;
		cancelConfirm();
		if (action != null) {
			action.run();
		}
	}

	private void sendSet(Rule rule, String value) {
		String stateKey = CarpetStateStore.stateKey(rule);
		if (CarpetStateStore.isLocked(rule)) {
			FakePlayerStore.sendCommand(rule.manager + " setDefault " + rule.id + " " + value);
			CarpetStateStore.onSetDefault(stateKey, value);
			if (CarpetGlobalLockStore.has(rule)) {
				// 全局锁定以配置文件为准：修改锁定值时写回 config，其他存档读取到新值
				CarpetGlobalLockStore.put(rule, value);
			}
			message = "已发送(永久): /" + rule.manager + " setDefault " + rule.id + " " + value;
		} else {
			FakePlayerStore.sendCommand(rule.manager + " " + rule.id + " " + value);
			CarpetStateStore.onSetValue(stateKey, value);
			message = "已发送: /" + rule.manager + " " + rule.id + " " + value;
		}
	}

	private void queryValue() {
		if (selectedRule == null) {
			message = "请先选择一条规则";
			return;
		}
		CarpetStateStore.beginQuery(selectedRule);
		FakePlayerStore.sendCommand(selectedRule.manager + " " + selectedRule.id);
		message = "已发送查询，回复后自动更新状态";
	}

	private void startQueryAll() {
		queryQueue.clear();
		Set<String> seen = new LinkedHashSet<>();
		List<Rule> source = currentList.isEmpty() && query.isEmpty() && "ALL".equals(selectedCat)
				? CarpetRuleStore.all() : currentList;
		for (Rule r : source) {
			if (seen.add(CarpetStateStore.stateKey(r))) {
				queryQueue.add(r);
			}
		}
		queryTotal = queryQueue.size();
		queryDone = 0;
		queryInFlight = false;
		nextQueryAt = 0L;
		if (queryTotal == 0) {
			message = "当前列表没有可查询的规则";
		} else {
			message = "开始查询 " + queryTotal + " 条规则状态...";
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (ruleVersion != CarpetRuleStore.getVersion()) {
			// 自动识别到新的扩展规则或选项：刷新分类和列表
			ruleVersion = CarpetRuleStore.getVersion();
			rebuildCategories();
			if (!"ALL".equals(selectedCat) && !"FAV".equals(selectedCat)
					&& CarpetRuleStore.categories().stream().noneMatch(category -> category.key().equals(selectedCat))) {
				selectedCat = "ALL";
			}
			refreshRules();
			if (selectedRule != null && !CarpetRuleStore.hasRule(selectedRule)) {
				selectedRule = null;
			}
			rebuildDynamic();
			updateLockButton();
			updateFavButton();
		}
		long now = System.currentTimeMillis();
		if (queryInFlight) {
			boolean finished = !CarpetStateStore.isQueryPending() || now - querySentAt >= 1200L;
			if (!finished) {
				return;
			}
			if (CarpetStateStore.isQueryPending()) {
				CarpetStateStore.clearPendingQuery();
			}
			queryInFlight = false;
			nextQueryAt = now + 120L;
			if (queryQueue.isEmpty()) {
				message = "查询完成，共 " + queryTotal + " 条";
				if (selectedRule != null && valueBox != null) {
					valueBox.setValue(CarpetStateStore.getValue(selectedRule));
				}
				rebuildDynamic();
				updateLockButton();
				return;
			}
		}
		if (!queryQueue.isEmpty() && now >= nextQueryAt) {
			Rule rule = queryQueue.removeFirst();
			CarpetStateStore.beginQuery(rule);
			FakePlayerStore.sendCommand(rule.manager + " " + rule.id);
			queryInFlight = true;
			querySentAt = now;
			queryDone++;
			message = "正在查询 " + queryDone + "/" + queryTotal + " ...";
		}
	}

	private void toggleLock() {
		if (selectedRule == null) {
			message = "请先选择一条规则";
			return;
		}
		Rule rule = selectedRule;
		if (CarpetStateStore.isLocked(rule)) {
			askConfirm("确认取消永久锁定？", "/" + rule.manager + " removeDefault " + rule.id, () -> {
				FakePlayerStore.sendCommand(rule.manager + " removeDefault " + rule.id);
				CarpetStateStore.onRemoveDefault(CarpetStateStore.stateKey(rule));
				boolean wasGlobal = CarpetGlobalLockStore.has(rule);
				CarpetGlobalLockStore.remove(rule);
				message = wasGlobal ? "已取消永久锁定与全局锁定；重启后恢复默认值"
						: "已取消永久锁定；重启后恢复默认值";
				updateLockButton();
			});
			return;
		}
		String value = valueBox == null ? "" : valueBox.getValue().trim();
		if (value.isEmpty()) {
			value = CarpetStateStore.getValue(rule).trim();
		}
		if (value.isEmpty()) {
			message = "请先输入要锁定的值";
			return;
		}
		String finalValue = value;
		askConfirm("确认永久锁定该规则？", "/" + rule.manager + " setDefault " + rule.id + " " + finalValue, () -> {
			FakePlayerStore.sendCommand(rule.manager + " setDefault " + rule.id + " " + finalValue);
			CarpetStateStore.onSetDefault(CarpetStateStore.stateKey(rule), finalValue);
			if (valueBox != null) {
				valueBox.setValue(finalValue);
			}
			message = "已永久锁定: /" + rule.manager + " setDefault " + rule.id + " " + finalValue;
			updateLockButton();
		});
	}

	/** Shift+点击「锁定」：把规则加入全局锁定清单，之后切换存档/服务器时自动同步 setDefault */
	private void toggleGlobalLock() {
		if (selectedRule == null) {
			message = "请先选择一条规则";
			return;
		}
		if (!CarpetGlobalLockStore.isAvailable()) {
			message = "存档规则同步锁定仅在单人存档生效";
			return;
		}
		Rule rule = selectedRule;
		if (CarpetGlobalLockStore.has(rule)) {
			askConfirm("确认取消全局锁定？", "/" + rule.manager + " removeDefault " + rule.id,
					() -> {
						CarpetGlobalLockStore.remove(rule);
						FakePlayerStore.sendCommand(rule.manager + " removeDefault " + rule.id);
						CarpetStateStore.onRemoveDefault(CarpetStateStore.stateKey(rule));
						message = "已取消全局锁定，切换存档时不再同步该规则";
						updateLockButton();
					});
			return;
		}
		String value = valueBox == null ? "" : valueBox.getValue().trim();
		if (value.isEmpty()) {
			value = CarpetStateStore.getValue(rule).trim();
		}
		if (value.isEmpty()) {
			message = "请先输入要锁定的值";
			return;
		}
		String finalValue = value;
		askConfirm("确认全局锁定该规则？",
				"/" + rule.manager + " setDefault " + rule.id + " " + finalValue + "（同步到所有存档）",
				() -> {
					CarpetGlobalLockStore.put(rule, finalValue);
					FakePlayerStore.sendCommand(rule.manager + " setDefault " + rule.id + " " + finalValue);
					CarpetStateStore.onSetDefault(CarpetStateStore.stateKey(rule), finalValue);
					if (valueBox != null) {
						valueBox.setValue(finalValue);
					}
					message = "已全局锁定: " + rule.id + " = " + finalValue + "（写入配置，所有存档读取生效）";
					updateLockButton();
				});
	}

	private String trimToWidth(String text, int maxWidth) {
		if (text == null) {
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
		for (String paragraph : text.split("\n")) {
			String rest = paragraph;
			if (rest.isEmpty()) {
				lines.add("");
				continue;
			}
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
			if (lines.size() >= maxLines) {
				break;
			}
		}
		return lines;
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
		// 与 MaLiLib 界面一致：半透明全屏背景，不单独画面板边框
		graphics.fill(0, 0, this.width, this.height, COLOR_SCREEN_BG);

		// 左侧信息
		graphics.text(this.font, "Carpet 系列规则库", bx, oy + 174, COLOR_GRAY, false);
		graphics.text(this.font, "共 " + CarpetRuleStore.all().size() + " 条规则", bx, oy + 186, COLOR_GRAY, false);
		graphics.text(this.font, "详情页右上角可收藏", bx, oy + 198, COLOR_GRAY, false);

		// 列表标题 + 页码
		String listHeader;
		if (!query.isEmpty()) {
			listHeader = "搜索: " + query + " (" + currentList.size() + ")";
		} else if ("ALL".equals(selectedCat)) {
			listHeader = "全部规则 (" + currentList.size() + ")";
		} else if ("FAV".equals(selectedCat)) {
			listHeader = "收藏 (" + currentList.size() + ")";
		} else {
			listHeader = CarpetRuleStore.categoryFullName(selectedCat) + " (" + currentList.size() + ")";
		}
		graphics.text(this.font, trimToWidth(listHeader, 146), lx, oy + 25, COLOR_HINT, false);
		if (currentList.isEmpty()) {
			String empty = "FAV".equals(selectedCat) && query.isEmpty() ? "暂无收藏" : "没有匹配的规则";
			graphics.text(this.font, empty, lx + 4, oy + 42, COLOR_GRAY, false);
		}
		int maxPage = Math.max(0, (currentList.size() - 1) / PAGE_SIZE);
		graphics.centeredText(this.font, (page + 1) + "/" + (maxPage + 1), lx + 73, oy + 226, COLOR_HINT);

		// 详情区背景
		graphics.fill(dx - 3, oy + 4, dx + dw + 2, oy + PANEL_H - 5, 0x33000000);

		if (selectedRule == null) {
			graphics.text(this.font, "请从列表选择一条规则", dx, oy + 60, COLOR_GRAY, false);
		} else {
			Rule r = selectedRule;
			graphics.text(this.font, trimToWidth(r.name.isEmpty() ? r.id : r.name, dw - 40),
					dx, oy + 10, COLOR_WHITE, false);
			graphics.text(this.font, trimToWidth(r.id + " · " + CarpetRuleStore.modDisplayName(r.mod), dw),
					dx, oy + 21, COLOR_GRAY, false);

			List<String> descLines = wrapText(r.desc, dw - 4, 6);
			int ty = oy + 33;
			for (String line : descLines) {
				graphics.text(this.font, line, dx, ty, COLOR_HINT, false);
				ty += 10;
			}

			int stateColor;
			if (CarpetStateStore.isLocked(r)) {
				stateColor = COLOR_LOCKED;
			} else if (CarpetStateStore.isKnown(r)) {
				stateColor = COLOR_STATE_KNOWN;
			} else {
				stateColor = COLOR_GRAY;
			}
			String statusText = CarpetStateStore.statusDetail(r);
			graphics.text(this.font, trimToWidth(statusText, dw),
					dx, oy + 95, stateColor, false);

			String meta = "类型: " + r.type;
			if (r.defaultVal != null && !r.defaultVal.isEmpty()) {
				meta += "  默认: " + r.defaultVal;
			}
			graphics.text(this.font, trimToWidth(meta, dw), dx, oy + 106, COLOR_GRAY, false);
		}

		if (!message.isEmpty()) {
			graphics.text(this.font, trimToWidth(message, dw), dx, oy + 238, COLOR_MESSAGE, false);
		}

		//#if MC264
		superRender(graphics);
		//#else
		superRender(graphics, rawMouseX, rawMouseY, partialTick);
		//#endif
		drawConfirmModal(graphics, mouseX, mouseY);
	}

	private int modalX() {
		return this.width / 2 - 150;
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

	private void drawConfirmModal(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (confirmAction == null) {
			return;
		}
		int mx = modalX();
		int my = modalY();
		int mw = 300;
		int mh = 84;
		graphics.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, 0xFF666666);
		graphics.fill(mx, my, mx + mw, my + mh, 0xEE101010);
		graphics.centeredText(this.font, confirmTitle == null ? "确认修改？" : confirmTitle,
				mx + mw / 2, my + 9, COLOR_WHITE);
		String detail = confirmDetail == null ? "" : confirmDetail;
		graphics.text(this.font, trimToWidth(detail, mw - 16), mx + 8, my + 29, COLOR_MESSAGE, false);
		graphics.centeredText(this.font, "点击「确认」后发送到服务器",
				mx + mw / 2, my + 42, COLOR_GRAY);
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

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = virtualX(event.x());
		double my = virtualY(event.y());
		// Shift+点击「锁定」走全局锁定，普通点击维持当前存档锁定
		// 原生控件矩形已按缩放比例换算为真实坐标，这里必须用事件原始坐标做悬停判定
		if (confirmAction == null && event.hasShiftDown() && lockBtn != null && lockBtn.active
				&& lockBtn.isMouseOver(event.x(), event.y())) {
			toggleGlobalLock();
			return true;
		}
		if (confirmAction != null) {
			int by = modalButtonY();
			if (my >= by && my <= by + 18) {
				if (mx >= modalConfirmX() && mx <= modalConfirmX() + 72) {
					confirmPending();
					return true;
				}
				if (mx >= modalCancelX() && mx <= modalCancelX() + 72) {
					cancelConfirm();
					return true;
				}
			}
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		double mx = virtualX(mouseX);
		double my = virtualY(mouseY);
		if (mx >= bx && mx < lx && my >= oy + 25 && my < oy + 169
				&& CarpetRuleStore.categories().size() > CATEGORY_PAGE_SIZE) {
			changeCategoryPage(scrollY < 0 ? 1 : -1);
			return true;
		}
		// 控件矩形已是真实坐标，交给父类时必须传回事件原始坐标
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void goBack() {
		// 「返回」按钮：回到主界面
		FakePlayerStore.setLastPage("main");
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new CvcScreen());
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (confirmAction != null) {
			if (event.isEscape()) {
				cancelConfirm();
			}
			return true;
		}
		if (event.isEscape()) {
			// Esc：关闭界面，并记住下次按 K 回到 Carpet 设置页
			FakePlayerStore.setLastPage("carpet");
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(null);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		FakePlayerStore.setLastPage("carpet");
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private class CategoryButton extends AbstractWidget {
		private final String key;
		private final String label;

		CategoryButton(int x, int y, int width, int height, String key, String label) {
			super(x, y, width, height, Component.literal(label));
			this.key = key;
			this.label = label;
		}

		private boolean isSelected() {
			return query.isEmpty() && selectedCat.equals(this.key);
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			int w = widgetDesignWidth(this);
			int h = widgetDesignHeight(this);
			pushWidgetOrigin(graphics, this);
			if (isSelected()) {
				graphics.fill(0, 0, w, h, isHovered() ? COLOR_SELECTED_HOVER : COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(0, 0, w, h, COLOR_HOVER);
			}
			graphics.centeredText(CarpetSettingsScreen.this.font, trimToWidth(this.label, w - 2),
					w / 2, (h - 8) / 2, isSelected() ? COLOR_WHITE : COLOR_HINT);
			popWidgetOrigin(graphics);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			selectedCat = this.key;
			query = "";
			if (searchBox != null && !searchBox.getValue().isEmpty()) {
				searchBox.setValue("");
			}
			page = 0;
			CarpetRuleStore.Category category = CarpetRuleStore.categories().stream()
					.filter(item -> item.key().equals(this.key))
					.findFirst()
					.orElse(null);
			if (category != null && CarpetRuleStore.isServerCategory(this.key)) {
				CarpetStateStore.beginCategoryQuery(category.manager(), category.name());
				FakePlayerStore.sendCommand(category.manager() + " list " + category.name());
			}
			refreshRules();
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}

	private class RuleEntry extends AbstractWidget {
		private final Rule rule;

		RuleEntry(int x, int y, int width, int height, Rule rule) {
			super(x, y, width, height, Component.literal(rule.name));
			this.rule = rule;
		}

		@Override
		//#if MC264
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		//#endif
			boolean selected = selectedRule == this.rule;
			int w = widgetDesignWidth(this);
			int h = widgetDesignHeight(this);
			pushWidgetOrigin(graphics, this);
			if (selected) {
				graphics.fill(0, 0, w, h, isHovered() ? COLOR_SELECTED_HOVER : COLOR_SELECTED);
			} else if (isHovered()) {
				graphics.fill(0, 0, w, h, COLOR_HOVER);
			}
			String status = CarpetSettingsScreen.this.trimToWidth(CarpetStateStore.statusText(this.rule), 42);
			int statusW = CarpetSettingsScreen.this.font.width(status);
			String name = CarpetSettingsScreen.this.trimToWidth(
					this.rule.name.isEmpty() ? this.rule.id : this.rule.name,
					w - statusW - 8);
			graphics.text(CarpetSettingsScreen.this.font, name, 3, 4, COLOR_WHITE, false);
			graphics.text(CarpetSettingsScreen.this.font, status, w - statusW - 3,
					4, CarpetStateStore.statusColor(this.rule), false);
			popWidgetOrigin(graphics);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			selectRule(this.rule);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}

}
