package com.cvc.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;


import com.cvc.client.fakeplayer.FakePlayerStore;
import com.cvc.client.music.AllMusicStore;
import com.cvc.client.music.AllMusicStore.Song;

/**
 * AllMusic 点歌页面：
 * - 左侧：搜索框 + 搜索结果列表（点击确认点歌） + 翻页 / 点整页
 * - 右侧：当前歌单（点击申请插队）
 * - 底部：停止、投票、HUD、自定义指令与返回
 */
public class AllMusicScreen extends ScaledScreen {
	private static final int PANEL_W = 460;
	private static final int PANEL_H = 256;
	private static final int LEFT_W = 228;
	private static final int MAX_SEARCH_ROWS = 10;
	private static final int MAX_QUEUE_ROWS = 11;

	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GRAY = 0xFF9A9A9A;
	private static final int COLOR_HINT = 0xFFC0C0C0;
	private static final int COLOR_MESSAGE = 0xFFFFE08A;
	private static final int COLOR_INDEX = 0xFFFFD45A;
	private static final int COLOR_SCREEN_BG = 0xB0000000;
	private static final int COLOR_BORDER = 0xFF666666;
	private static final int COLOR_HOVER = 0x30FFFFFF;
	private static final int COLOR_LOG_BG = 0x33000000;

	private static final String BATCH_LOCK_MSG = "整页点歌进行中，其他操作已锁定";

	private static final int PENDING_NONE = 0;
	private static final int PENDING_SONG = 1;
	private static final int PENDING_PAGE = 2;
	private static final int PENDING_PUSH = 3;

	private int ox;
	private int oy;
	private int lx;
	private int rx;
	private int rw;

	private EditBox searchBox;
	private EditBox customBox;
	private Button pageAllBtn;
	private Button prevPageBtn;
	private Button nextPageBtn;
	private Button apiBtn;

	private String message = "";
	private long autoRefreshQueueAt = 0L;
	private boolean wasBatchActive = false;

	private final List<AbstractWidget> searchWidgets = new ArrayList<>();
	private final List<AbstractWidget> queueWidgets = new ArrayList<>();
	private final List<AbstractWidget> lockWidgets = new ArrayList<>();
	private String searchSig = "";
	private String queueSig = "";

	private int pendingType = PENDING_NONE;
	private int pendingIndex = 0;
	private String pendingDetail = "";

	public AllMusicScreen() {
		super(Component.literal("AllMusic 点歌"));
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
		lx = ox + 8;
		rx = ox + 246;
		rw = ox + PANEL_W - 8 - rx;

		searchWidgets.clear();
		queueWidgets.clear();
		lockWidgets.clear();
		searchSig = "";
		queueSig = "";

		int topY = oy + 20;

		// 左上：搜索音源切换 + 搜索框 + 搜索
		apiBtn = addLocked(Button.builder(Component.literal(apiLabel()), b -> {
			if (batchLocked()) {
				return;
			}
			if (AllMusicStore.getSearchApis().size() <= 1) {
				message = "未识别到服务器音源，使用默认搜索";
				return;
			}
			AllMusicStore.cycleSearchApi();
			apiBtn.setMessage(Component.literal(apiLabel()));
			message = "搜索音源: " + AllMusicStore.getSearchApiName();
		}).bounds(lx, topY, 56, 18).build());
		searchBox = new EditBox(this.font, lx + 60, topY, 120, 18, Component.literal("搜索"));
		searchBox.setMaxLength(80);
		searchBox.setHint(Component.literal("歌名/歌手"));
		addLocked(searchBox);
		addLocked(Button.builder(Component.literal("搜索"), b -> search())
				.bounds(lx + 184, topY, 44, 18).build());

		// 右上：刷新当前歌单
		addLocked(Button.builder(Component.literal("刷新"), b -> {
			if (batchLocked()) {
				return;
			}
			AllMusicStore.send("list");
			message = "已刷新队列";
		}).bounds(rx + rw - 44, topY, 44, 18).build());

		// 左侧搜索结果下方：翻页 + 点整页
		int pageY = oy + 196;
		prevPageBtn = addLocked(Button.builder(Component.literal("上一页"), b -> sendCmd("lastpage", "上一页"))
				.bounds(lx, pageY, 50, 18).build());
		nextPageBtn = addLocked(Button.builder(Component.literal("下一页"), b -> sendCmd("nextpage", "下一页"))
				.bounds(lx + 54, pageY, 50, 18).build());
		pageAllBtn = addRenderableWidget(Button.builder(Component.literal("点整页"), b -> onPageAllClick())
				.bounds(lx + 108, pageY, 70, 18).build());

		// 底部第一行：播放与投票控制
		int rowA = oy + 216;
		addLocked(Button.builder(Component.literal("开始"), b -> sendCmd("join", "已开始播放"))
				.bounds(lx, rowA, 44, 18).build());
		addLocked(Button.builder(Component.literal("停止"), b -> sendCmd("stop", "已停止"))
				.bounds(lx + 48, rowA, 44, 18).build());
		addLocked(Button.builder(Component.literal("取消点歌"), b -> sendCmd("cancel", "已取消点歌"))
				.bounds(lx + 96, rowA, 56, 18).build());
		addLocked(Button.builder(Component.literal("切歌投票"), b -> sendCmd("vote", "已发起切歌投票"))
				.bounds(lx + 156, rowA, 58, 18).build());
		addLocked(Button.builder(Component.literal("取消投票"), b -> sendCmd("vote cancel", "已取消投票"))
				.bounds(lx + 218, rowA, 58, 18).build());
		addLocked(Button.builder(Component.literal("取消插队"), b -> sendCmd("push cancel", "已取消插队"))
				.bounds(lx + 280, rowA, 58, 18).build());
		addLocked(Button.builder(Component.literal("不再参与"), b -> sendCmd("mute", "已切换点歌参与状态"))
				.bounds(lx + 342, rowA, 56, 18).build());

		// 底部第二行：返回 / HUD / 自定义指令
		int rowB = oy + 236;
		addLocked(Button.builder(Component.literal("返回"), b -> goBack())
				.bounds(lx, rowB, 44, 18).build());
		addLocked(Button.builder(Component.literal("HUD开关"), b -> sendCmd("hud enable", "已切换HUD"))
				.bounds(lx + 48, rowB, 54, 18).build());
		addLocked(Button.builder(Component.literal("重置HUD"), b -> sendCmd("hud reset", "已重置HUD"))
				.bounds(lx + 106, rowB, 54, 18).build());
		addLocked(Button.builder(Component.literal("清空列表"), b -> {
			if (batchLocked()) {
				return;
			}
			AllMusicStore.clear();
			message = "已清空列表";
		}).bounds(lx + 164, rowB, 54, 18).build());
		customBox = new EditBox(this.font, lx + 222, rowB, 176, 18, Component.literal("自定义参数"));
		customBox.setMaxLength(100);
		customBox.setHint(Component.literal("自定义 /music 参数"));
		addLocked(customBox);
		addLocked(Button.builder(Component.literal("发送"), b -> sendCustom())
				.bounds(ox + PANEL_W - 8 - 42, rowB, 42, 18).build());

		refreshLists();
	}

	private <T extends AbstractWidget> T addLocked(T widget) {
		lockWidgets.add(widget);
		return addRenderableWidget(widget);
	}

	/** 整页点歌进行中时锁定其他操作 */
	private boolean batchLocked() {
		if (AllMusicStore.isBatchActive()) {
			message = BATCH_LOCK_MSG;
			return true;
		}
		return false;
	}

	// ---------------- 操作 ----------------

	private void sendCmd(String args, String msg) {
		if (batchLocked()) {
			return;
		}
		AllMusicStore.send(args);
		message = msg;
	}

	private String apiLabel() {
		return "API:" + AllMusicStore.getSearchApiName();
	}

	private void search() {
		if (batchLocked()) {
			return;
		}
		String text = searchBox.getValue().trim();
		if (text.isEmpty()) {
			message = "请先输入歌名或关键词";
			return;
		}
		AllMusicStore.send(AllMusicStore.searchArgs(text));
		message = "搜索中...";
	}

	private void sendCustom() {
		if (batchLocked()) {
			return;
		}
		String raw = customBox.getValue().trim();
		if (raw.startsWith("/")) {
			raw = raw.substring(1).trim();
		}
		String lower = raw.toLowerCase(Locale.ROOT);
		if (lower.equals("music")) {
			raw = "";
		} else if (lower.startsWith("music ")) {
			raw = raw.substring(6).trim();
		}
		if (raw.isEmpty()) {
			message = "请输入 /music 后面的参数";
			return;
		}
		AllMusicStore.send(raw);
		message = "已发送: /music " + raw;
	}

	private void onPageAllClick() {
		if (AllMusicStore.isBatchActive()) {
			AllMusicStore.cancelBatch();
			message = "已取消整页点歌";
			return;
		}
		List<Song> results = AllMusicStore.getSearchResults();
		if (results.isEmpty() || AllMusicStore.getSearchKeyword().isEmpty()) {
			message = "请先搜索歌曲";
			return;
		}
		pendingType = PENDING_PAGE;
		pendingIndex = 0;
		pendingDetail = "将点歌当前页 " + results.size() + " 首歌曲";
	}

	/** 点击左侧搜索结果：弹出确认点歌 */
	private void askConfirmSong(Song song, int pos) {
		if (batchLocked()) {
			return;
		}
		pendingType = PENDING_SONG;
		pendingIndex = song.index > 0 ? song.index : pos + 1;
		pendingDetail = song.name + (song.artist.isEmpty() ? "" : " - " + song.artist);
	}

	/** 点击右侧当前歌单：弹出确认申请插队 */
	private void requestPush(Song song, int pos) {
		if (batchLocked()) {
			return;
		}
		pendingType = PENDING_PUSH;
		pendingIndex = song.index > 0 ? song.index : pos + 1;
		pendingDetail = song.name + (song.artist.isEmpty() ? "" : " - " + song.artist);
	}

	private void confirmPending() {
		int type = pendingType;
		int index = pendingIndex;
		String detail = pendingDetail;
		pendingType = PENDING_NONE;
		if (type == PENDING_SONG) {
			String keyword = AllMusicStore.getSearchKeyword();
			AllMusicStore.send("select " + index);
			if (!keyword.isEmpty()) {
				// 服务端选歌后会清除搜索结果，这里自动重新搜索一次，方便继续点歌
				AllMusicStore.send(AllMusicStore.searchArgs(keyword));
				message = "已点歌: " + detail + "（已重新搜索）";
			} else {
				message = "已点歌: " + detail;
			}
			autoRefreshQueueAt = System.currentTimeMillis() + 2500L;
		} else if (type == PENDING_PAGE) {
			String error = AllMusicStore.startBatch();
			message = error != null ? error : "开始整页点歌";
			autoRefreshQueueAt = 0L;
		} else if (type == PENDING_PUSH) {
			AllMusicStore.send("push " + index);
			message = "已申请插队: " + detail;
		}
	}

	private void goBack() {
		FakePlayerStore.setLastPage("main");
		if (this.minecraft != null) {
			this.minecraft.setScreenAndShow(new CvcScreen());
		}
	}

	// ---------------- 列表刷新 ----------------

	@Override
	public void tick() {
		super.tick();
		refreshLists();
		boolean batchActive = AllMusicStore.isBatchActive();
		for (AbstractWidget w : lockWidgets) {
			w.active = !batchActive;
			if (w instanceof EditBox box) {
				box.setEditable(!batchActive);
			}
		}
		// 翻页按钮按可用性置灰
		if (prevPageBtn != null) {
			prevPageBtn.active = !batchActive && AllMusicStore.canGoPrevPage();
		}
		if (nextPageBtn != null) {
			nextPageBtn.active = !batchActive && AllMusicStore.canGoNextPage();
		}
		for (AbstractWidget w : searchWidgets) {
			w.active = !batchActive;
		}
		for (AbstractWidget w : queueWidgets) {
			w.active = !batchActive;
		}
		if (wasBatchActive && !batchActive) {
			// 整页点歌结束/失败/取消，把结果显示到状态栏
			String st = AllMusicStore.getStatus();
			if (!st.isEmpty()) {
				message = st;
			}
		}
		wasBatchActive = batchActive;
		if (pageAllBtn != null) {
			pageAllBtn.setMessage(Component.literal(batchActive ? "停止整页" : "点整页"));
		}
		if (apiBtn != null) {
			apiBtn.setMessage(Component.literal(apiLabel()));
		}
		if (autoRefreshQueueAt > 0L && System.currentTimeMillis() >= autoRefreshQueueAt) {
			autoRefreshQueueAt = 0L;
			if (!AllMusicStore.isBatchActive()) {
				AllMusicStore.send("list");
			}
		}
	}

	private void refreshLists() {
		List<Song> search = AllMusicStore.getSearchResults();
		String sSig = signature(search);
		if (!sSig.equals(searchSig)) {
			searchSig = sSig;
			if (!search.isEmpty() && "搜索中...".equals(message)) {
				message = "";
			}
			for (AbstractWidget w : searchWidgets) {
				removeWidget(w);
			}
			searchWidgets.clear();
			int startY = oy + 53;
			for (int i = 0; i < search.size() && i < MAX_SEARCH_ROWS; i++) {
				SongEntry entry = new SongEntry(lx, startY + i * 14, LEFT_W, 14, search.get(i), i, false);
				searchWidgets.add(entry);
				addRenderableWidget(entry);
			}
		}

		List<Song> queue = AllMusicStore.getQueue();
		String qSig = signature(queue);
		if (!qSig.equals(queueSig)) {
			queueSig = qSig;
			for (AbstractWidget w : queueWidgets) {
				removeWidget(w);
			}
			queueWidgets.clear();
			int startY = oy + 43;
			for (int i = 0; i < queue.size() && i < MAX_QUEUE_ROWS; i++) {
				SongEntry entry = new SongEntry(rx, startY + i * 14, rw, 14, queue.get(i), i, true);
				queueWidgets.add(entry);
				addRenderableWidget(entry);
			}
		}
	}

	private static String signature(List<Song> songs) {
		StringBuilder sb = new StringBuilder();
		for (Song s : songs) {
			sb.append(s.index).append('|').append(s.name).append('|').append(s.artist).append('|')
					.append(s.playlist).append('\n');
		}
		return sb.toString();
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
		graphics.fill(ox + 240, oy + 20, ox + 241, oy + 212, 0x55FFFFFF);

		// 左侧搜索结果标题 + 状态信息
		List<Song> search = AllMusicStore.getSearchResults();
		String resHeader = "搜索结果 (" + search.size() + ")";
		graphics.text(this.font, resHeader, lx, oy + 43, COLOR_HINT, false);
		String statusText = AllMusicStore.isBatchActive() ? AllMusicStore.getBatchText() : message;
		if (!statusText.isEmpty()) {
			int mx = lx + this.font.width(resHeader) + 6;
			graphics.text(this.font, trimToWidth(statusText, lx + LEFT_W - mx), mx, oy + 43, COLOR_MESSAGE, false);
		}
		if (search.isEmpty()) {
			graphics.text(this.font, "输入歌名后点「搜索」", lx + 2, oy + 58, COLOR_GRAY, false);
			graphics.text(this.font, "点击歌曲即可确认点歌", lx + 2, oy + 70, COLOR_GRAY, false);
		}

		// 右侧当前歌单
		// 列表背景
		graphics.fill(lx - 2, oy + 42, lx + LEFT_W + 2, oy + 195, COLOR_LOG_BG);
		graphics.fill(rx - 2, oy + 42, rx + rw + 2, oy + 198, COLOR_LOG_BG);

		List<Song> queue = AllMusicStore.getQueue();
		graphics.text(this.font, "当前歌单 (" + queue.size() + ")", rx, oy + 25, COLOR_HINT, false);
		if (queue.isEmpty()) {
			graphics.text(this.font, "队列为空或点「刷新」", rx + 2, oy + 50, COLOR_GRAY, false);
		}
		if (AllMusicStore.isBatchActive()) {
			graphics.text(this.font, trimToWidth(BATCH_LOCK_MSG, rw), rx, oy + 202, COLOR_MESSAGE, false);
		} else {
			graphics.text(this.font, "点击歌曲申请插队", rx, oy + 202, COLOR_GRAY, false);
		}

		int page = AllMusicStore.getSearchPage() + 1;
		graphics.text(this.font, "第" + page + "页", lx + 182, oy + 201, COLOR_GRAY, false);

		//#if MC264
		superRender(graphics);
		//#else
		superRender(graphics, rawMouseX, rawMouseY, partialTick);
		//#endif
		drawConfirmModal(graphics, mouseX, mouseY);
	}

	private void drawConfirmModal(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (pendingType == PENDING_NONE) {
			return;
		}
		int mw = 236;
		int mh = 76;
		int mx = this.width / 2 - mw / 2;
		int my = this.height / 2 - mh / 2;
		graphics.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, COLOR_BORDER);
		graphics.fill(mx, my, mx + mw, my + mh, 0xEE101010);

		String title = pendingType == PENDING_PAGE ? "确认点整页？"
				: (pendingType == PENDING_PUSH ? "确认申请插队？" : "确认点歌？");
		graphics.centeredText(this.font, title, mx + mw / 2, my + 8, COLOR_WHITE);
		graphics.centeredText(this.font, trimToWidth(pendingDetail, mw - 16), mx + mw / 2, my + 25, COLOR_MESSAGE);

		int bw = 72;
		int bh = 18;
		int bx1 = modalConfirmX();
		int bx2 = modalCancelX();
		int by = modalButtonY();
		drawModalButton(graphics, "确认", bx1, by, bw, bh, mouseX, mouseY);
		drawModalButton(graphics, "取消", bx2, by, bw, bh, mouseX, mouseY);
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

	// ---------------- 输入处理 ----------------

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (pendingType != PENDING_NONE) {
			double mx = virtualX(event.x());
			double my = virtualY(event.y());
			int bw = 72;
			int bh = 18;
			int by = modalButtonY();
			int bx1 = modalConfirmX();
			int bx2 = modalCancelX();
			if (mx >= bx1 && mx <= bx1 + bw && my >= by && my <= by + bh) {
				confirmPending();
				return true;
			}
			if (mx >= bx2 && mx <= bx2 + bw && my >= by && my <= by + bh) {
				pendingType = PENDING_NONE;
				return true;
			}
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (AllMusicStore.isBatchActive()) {
			// 整页点歌过程中禁止其他键盘操作，只能点击「停止整页」
			if (event.isEscape()) {
				message = BATCH_LOCK_MSG;
			}
			return true;
		}
		if (event.isEscape()) {
			if (pendingType != PENDING_NONE) {
				pendingType = PENDING_NONE;
				return true;
			}
			FakePlayerStore.setLastPage("music");
			if (this.minecraft != null) {
				this.minecraft.setScreenAndShow(null);
			}
			return true;
		}
		if (event.isConfirmation()) {
			if (pendingType != PENDING_NONE) {
				confirmPending();
				return true;
			}
			if (searchBox != null && searchBox.isFocused()) {
				search();
				return true;
			}
			if (customBox != null && customBox.isFocused()) {
				sendCustom();
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		FakePlayerStore.setLastPage("music");
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private String trimToWidth(String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (maxWidth <= 0) {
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

	// ---------------- 歌曲条目控件 ----------------

	private class SongEntry extends AbstractWidget {
		private final Song song;
		private final int pos;
		private final boolean isQueue;

		SongEntry(int x, int y, int width, int height, Song song, int pos, boolean isQueue) {
			super(x, y, width, height, Component.literal(song.name));
			this.song = song;
			this.pos = pos;
			this.isQueue = isQueue;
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
			if (isHovered()) {
				graphics.fill(0, 0, w, h, COLOR_HOVER);
			}
			int idx = song.index > 0 ? song.index : pos + 1;
			String prefix = idx + ". ";
			int x = 3;
			int y = 3;
			int maxW = w - 6;
			graphics.text(AllMusicScreen.this.font, prefix, x, y, COLOR_INDEX, false);
			int px = AllMusicScreen.this.font.width(prefix);
			String name = trimToWidth(song.name, Math.max(10, maxW - px));
			graphics.text(AllMusicScreen.this.font, name, x + px, y, COLOR_WHITE, false);
			int used = px + AllMusicScreen.this.font.width(name);
			String suffix = song.artist;
			if (song.playlist != null && !song.playlist.isEmpty()) {
				suffix += " · " + song.playlist;
			}
			if (!suffix.isEmpty() && used + 4 < maxW) {
				suffix = " - " + suffix;
				graphics.text(AllMusicScreen.this.font, trimToWidth(suffix, maxW - used),
						x + used, y, COLOR_GRAY, false);
			}
			popWidgetOrigin(graphics);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (isQueue) {
				requestPush(this.song, this.pos);
			} else {
				askConfirmSong(this.song, this.pos);
			}
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}
}
