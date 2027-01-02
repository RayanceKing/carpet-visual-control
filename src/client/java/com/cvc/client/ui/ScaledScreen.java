package com.cvc.client.ui;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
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
	protected void init() {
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
	}

	@Override
	protected <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget) {
		if (uiScale < 0.999F && widget instanceof AbstractWidget w && scaledWidgets.add(w)) {
			w.setRectangle(Math.round(w.getX() * uiScale), Math.round(w.getY() * uiScale),
					Math.max(1, Math.round(w.getWidth() * uiScale)),
					Math.max(1, Math.round(w.getHeight() * uiScale)));
		}
		return super.addRenderableWidget(widget);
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
