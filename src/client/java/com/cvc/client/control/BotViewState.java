package com.cvc.client.control;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * 不依赖 Tweakeroo 类的最小状态：记录正在被视角同步的假人实体（供 Camera 渲染 mixin 读取），
 * 并在控制期间隐藏假人模型，避免相机处在假人头部模型内部挡视线。
 */
public final class BotViewState {
	private static AbstractClientPlayer target;
	private static boolean originalInvisible = false;

	private BotViewState() {
	}

	public static void setTarget(AbstractClientPlayer bot) {
		if (target == bot) {
			return;
		}
		if (target != null) {
			target.setInvisible(originalInvisible);
		}
		target = bot;
		if (bot != null) {
			originalInvisible = bot.isInvisible();
			bot.setInvisible(true);
		}
	}

	public static void clear() {
		if (target != null) {
			target.setInvisible(originalInvisible);
		}
		target = null;
	}

	public static AbstractClientPlayer getTarget() {
		return target;
	}

	/** 每 tick 保持假人隐藏（防止服务端实体数据刷新把它变回可见） */
	public static void keepHidden() {
		if (target != null && !target.isInvisible()) {
			target.setInvisible(true);
		}
	}

	/** 每帧渲染前取假人的插值眼睛位置（用于把相机精确锁到假人眼睛） */
	public static Vec3 getEyePosition(float partialTick) {
		if (target == null || target.isRemoved() || target.level() == null) {
			return null;
		}
		return target.getEyePosition(partialTick);
	}

	/** 距假人操作范围（客户端实体追踪边界）剩余 10 米开始黄色警告，剩余 3 米红色警告 */
	public static void renderRangeWarning(GuiGraphicsExtractor graphics) {
		AbstractClientPlayer bot = target;
		Minecraft mc = Minecraft.getInstance();
		if (bot == null || bot.isRemoved() || mc.player == null || mc.level == null || mc.options == null) {
			return;
		}
		// 服务端按视距追踪玩家实体：有效边界 = 视距区块数 * 16 格（上限 512 格），且只看水平距离
		int viewChunks = Math.max(1, mc.options.getEffectiveRenderDistance());
		double boundary = Math.min(512.0, viewChunks * 16.0);
		double dx = bot.getX() - mc.player.getX();
		double dz = bot.getZ() - mc.player.getZ();
		double dist = Math.sqrt(dx * dx + dz * dz);
		double remaining = boundary - dist;
		if (remaining > 10.0) {
			return;
		}
		boolean red = remaining <= 3.0;
		int color = red ? 0xFFFF5555 : 0xFFFFFF55;
		String text;
		if (remaining <= 0.0) {
			text = "已超出假人操作范围";
		} else {
			text = String.format(Locale.ROOT, "即将超出假人操作范围：剩余 %.1f 米", remaining);
		}
		int width = mc.font.width(text);
		int x = (graphics.guiWidth() - width) / 2;
		int y = 12;
		graphics.fill(x - 4, y - 3, x + width + 4, y + 10, 0x80000000);
		graphics.text(mc.font, text, x, y, color, true);
	}
}
