package com.cvc.client.ui;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.components.Renderable;

/**
 * 自适应缩放界面基类：GUI 缩放设为「自动」或较大倍率（如 6x 以上）时，
 * 可用虚拟分辨率可能小于界面设计尺寸，导致按钮被裁到屏幕外。
 * 本类在 init 阶段把 width/height 换算成不低于设计尺寸的虚拟坐标系，
 * 控件注册时按统一比例缩小实际矩形，自绘文本则通过画布姿态同步缩放，
 * 保证渲染、悬停判定与鼠标点击坐标一致。
 */
public abstract class ScaledScreen extends Screen {
	private static final int BASE_W = 480;
	private static final int BASE_H = 270;
	private final Set<AbstractWidget> scaledWidgets = Collections.newSetFromMap(new IdentityHashMap<>());
	private float uiScale = 1.0F;

	protected ScaledScreen(Component title) {
		super(title);
	}

	@Override
	protected final void init() {
		// Screen.init(int, int) 已写入真实分辨率；此处的 width/height 先作为真实值使用
		float scale = Math.min(this.width / (float) BASE_W, this.height / (float) BASE_H);
		if (scale < 0.999F) {
			uiScale = scale;
			this.width = Math.max(BASE_W, Math.round(this.width / uiScale));
			this.height = Math.max(BASE_H, Math.round(this.height / uiScale));
		} else {
			uiScale = 1.0F;
		}
		scaledWidgets.clear();
		// 布局必须在缩放换算之后执行；用 final init 强制走模板方法，避免子类覆写 init 时漏掉缩放
		initScreen();
	}

	/** 子类在此创建控件与布局；此时 width/height 已是设计坐标（不小于 480x270） */
	protected abstract void initScreen();

	@Override
	protected <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget) {
		if (uiScale < 0.999F && widget instanceof AbstractWidget w && scaledWidgets.add(w)) {
			// 注意：AbstractWidget#setRectangle 的参数顺序是 (width, height, x, y)，
			// 之前按 (x, y, width, height) 传参导致控件尺寸被设成坐标、位置被设成尺寸，界面错乱；
			// 这里改为显式调用 setSize / setX / setY，避免参数顺序歧义
			int sx = Math.round(w.getX() * uiScale);
			int sy = Math.round(w.getY() * uiScale);
			int sw = Math.max(1, Math.round(w.getWidth() * uiScale));
			int sh = Math.max(1, Math.round(w.getHeight() * uiScale));
			w.setSize(sw, sh);
			w.setX(sx);
			w.setY(sy);
		}
		return super.addRenderableWidget(widget);
	}

	/**
	 * 使用原版 ConfirmScreen 弹出确认框：确认或取消（含 Esc）后重新显示当前界面。
	 * 复用同一界面实例，Screen 重建控件时会按既有字段恢复搜索词、选中项、页码等状态。
	 */
	protected final void openNativeConfirm(String title, String message, Runnable onConfirm) {
		if (this.minecraft == null) {
			return;
		}
		Minecraft mc = this.minecraft;
		Screen self = this;
		mc.setScreenAndShow(new ConfirmScreen(confirmed -> {
			if (confirmed && onConfirm != null) {
				onConfirm.run();
			}
			mc.setScreenAndShow(self);
		}, Component.literal(title), Component.literal(message),
				Component.literal("确认"), Component.literal("取消")));
	}

	/** 鼠标真实坐标换算到设计坐标（自定义点击/滚轮区域判定使用） */
	protected final double virtualX(double x) {
		return x / uiScale;
	}

	protected final double virtualY(double y) {
		return y / uiScale;
	}

	/** 真实鼠标坐标换算为设计坐标（自绘悬停效果使用） */
	protected final int designMouseX(int realX) {
		return (int) Math.round(virtualX(realX));
	}

	protected final int designMouseY(int realY) {
		return (int) Math.round(virtualY(realY));
	}

	/** 把事件坐标换算到设计坐标（手动渲染、未注册的控件使用） */
	protected final MouseButtonEvent scaleEvent(MouseButtonEvent event) {
		if (uiScale == 1.0F) {
			return event;
		}
		return new MouseButtonEvent(virtualX(event.x()), virtualY(event.y()), event.buttonInfo());
	}

	// 以下辅助方法供自定义 AbstractWidget 使用：
	// 控件注册时矩形已被换算为真实坐标（用于原生悬停/点击判定），自绘内容需要自己还原到设计坐标系，
	// 否则文字不会随界面缩小，会溢出缩小的行高、按钮宽度。

	/** 自定义控件绘制前调用：平移到控件真实位置并按 uiScale 缩放，之后在 (0,0)-(设计宽,设计高) 内绘制 */
	protected final void pushWidgetOrigin(GuiGraphicsExtractor graphics, AbstractWidget widget) {
		graphics.pose().pushMatrix();
		graphics.pose().translate(widget.getX(), widget.getY());
		graphics.pose().scale(uiScale, uiScale);
	}

	protected final void popWidgetOrigin(GuiGraphicsExtractor graphics) {
		graphics.pose().popMatrix();
	}

	protected final int widgetDesignWidth(AbstractWidget widget) {
		return Math.max(1, Math.round(widget.getWidth() / uiScale));
	}

	protected final int widgetDesignHeight(AbstractWidget widget) {
		return Math.max(1, Math.round(widget.getHeight() / uiScale));
	}

	/** 真实鼠标坐标换算为相对控件左上角的设计坐标 */
	protected final int widgetMouseX(int realMouseX, AbstractWidget widget) {
		return (int) Math.round((realMouseX - widget.getX()) / uiScale);
	}

	protected final int widgetMouseY(int realMouseY, AbstractWidget widget) {
		return (int) Math.round((realMouseY - widget.getY()) / uiScale);
	}

	private void pushScale(GuiGraphicsExtractor graphics) {
		if (uiScale == 1.0F) {
			return;
		}
		graphics.pose().pushMatrix();
		graphics.pose().scale(uiScale, uiScale);
	}

	private void popScale(GuiGraphicsExtractor graphics) {
		if (uiScale == 1.0F) {
			return;
		}
		graphics.pose().popMatrix();
	}

	@Override
	//#if MC264
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		pushScale(graphics);
		renderContent(graphics);
		popScale(graphics);
	}
	//#else
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		pushScale(graphics);
		renderContent(graphics, mouseX, mouseY, partialTick);
		popScale(graphics);
	}
	//#endif

	//#if MC264
	protected abstract void renderContent(GuiGraphicsExtractor graphics);

	protected final void superRender(GuiGraphicsExtractor graphics) {
		// 原生控件的矩形已经是真实坐标，且悬停判定基于 graphics.mouseX()，需在无缩放姿态下渲染
		popScale(graphics);
		super.extractRenderState(graphics);
		pushScale(graphics);
	}
	//#else
	protected abstract void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick);

	protected final void superRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		popScale(graphics);
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		pushScale(graphics);
	}
	//#endif
}
