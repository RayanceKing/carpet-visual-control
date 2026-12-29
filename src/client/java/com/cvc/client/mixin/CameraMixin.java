package com.cvc.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.cvc.client.control.BotViewState;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 控制假人视角时，每帧把摄像机位置精确设置到假人插值后的眼睛位置，
 * 避免按 tick 同步造成的画面抖动。
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	protected abstract void setPosition(Vec3 position);

	//#if MC261
	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void cvc$lockToBotEyes(float partialTick, CallbackInfo ci) {
		Vec3 eye = BotViewState.getEyePosition(partialTick);
		if (eye != null) {
			setPosition(eye);
		}
	}
	//#else
	@Inject(method = "setup", at = @At("TAIL"))
	private void cvc$lockToBotEyes(Level level, Entity entity, boolean detached, boolean thirdPersonReverse,
			float partialTick, CallbackInfo ci) {
		Vec3 eye = BotViewState.getEyePosition(partialTick);
		if (eye != null) {
			setPosition(eye);
		}
	}
	//#endif
}
