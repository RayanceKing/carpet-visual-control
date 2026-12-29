package com.cvc.client.control;

//#if MC263
import java.nio.FloatBuffer;
//#endif
import java.util.Locale;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;

//#if MC263
import org.lwjgl.BufferUtils;
import org.lwjgl.sdl.SDLMouse;
//#else
import org.lwjgl.glfw.GLFW;
//#endif
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;


import com.cvc.client.CvcClient;
import com.cvc.client.fakeplayer.FakePlayerStore;

import fi.dy.masa.tweakeroo.config.FeatureToggle;
import fi.dy.masa.tweakeroo.util.CameraEntity;

/**
 * 借用 Tweakeroo 的灵魂出窍（Free Camera）同步在线假人的第一人称视野，
 * 并把键鼠输入翻译成 Carpet 的 /player 指令来操控假人行动。
 * 注意：本类引用了 Tweakeroo 的类，只能在确认已安装 tweakeroo 后再加载/调用。
 */
public final class FreeCamBotController {
	private static boolean active = false;
	private static String targetBase = "";

	private static int lookCooldown = 0;
	private static float lastSentYaw = Float.NaN;
	private static float lastSentPitch = Float.NaN;

	private static String curForward = "none";
	private static String curStrafe = "none";
	private static boolean curSneak = false;
	private static boolean curSprint = false;
	private static boolean attackHeld = false;
	private static boolean useHeld = false;
	private static boolean jumpHeld = false;
	private static final boolean[] hotbarHeld = new boolean[9];

	/** 攻击状态：Carpet 的 attack continuous 对实体只挥手不造成伤害，所以对实体需要用 attack once 按冷却重复下发 */
	private static int attackTimer = 0;
	private static boolean blockMiningActive = false;

	/** 双击 W 自动疾跑状态 */
	private static boolean prevUp = false;
	private static long lastUpTapMs = 0L;
	private static boolean doubleTapSprint = false;

	/** E 键（打开被控假人背包）按键边沿检测 */
	private static boolean eHeld = false;
	/** 上一 tick 结束时打开的界面，用于区分「原版 E 刚打开自己背包」和「按 E 关闭假人背包」 */
	private static Screen lastScreen = null;

	private FreeCamBotController() {
	}

	public static boolean isActive() {
		return active;
	}

	/**
	 * 从假人控制页面点击按钮进入控制模式。
	 * @return 失败原因；成功返回 null
	 */
	public static String startControl(String base) {
		if (!FabricLoader.getInstance().isModLoaded("tweakeroo")) {
			return "需要安装 Tweakeroo 才能使用灵魂出窍控制";
		}
		if (active) {
			return "已经在控制假人视角中（按 K 退出）";
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			return "请先进入世界";
		}
		if (base == null || base.isEmpty()) {
			return "请先输入假人名称";
		}
		String full = FakePlayerStore.resolveName(base);
		if (!FakePlayerStore.isOnline(base)) {
			return "假人不在线: " + base;
		}
		AbstractClientPlayer bot = findBot(full);
		if (bot == null) {
			return "附近找不到假人 " + full + "（需在同一维度且实体已加载）";
		}

		targetBase = base;
		FakePlayerStore.setLastSelected(base);
		if (!FeatureToggle.TWEAK_FREE_CAMERA.getBooleanValue()) {
			FeatureToggle.TWEAK_FREE_CAMERA.setBooleanValue(true);
		}
		CameraEntity camera = CameraEntity.getCamera();
		if (camera == null) {
			return "无法启动 Tweakeroo 自由视角";
		}
		camera.setCameraRotations(bot.getYRot(), bot.getXRot());
		syncCameraPos(camera, bot);

		BotViewState.setTarget(bot);
		active = true;
		resetInputState();
		lastSentYaw = Float.NaN;
		lastSentPitch = Float.NaN;
		lookCooldown = 0;
		chat("已进入假人视角控制: " + full + "（按 K 退出）");
		CvcClient.LOGGER.info("[CVC] 进入假人视角控制: {}", full);
		return null;
	}

	/** 退出控制模式（例如再次按 K 时调用） */
	public static void stop() {
		if (active) {
			exit(true, "已退出假人视角控制");
		}
	}

	/** 每个客户端 tick 调用（注册在 Tweakeroo 之后，保证覆盖它的自由视角移动结果） */
	public static void tick() {
		if (!active) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			exit(false, null);
			return;
		}
		CameraEntity camera = CameraEntity.getCamera();
		if (camera == null || !FeatureToggle.TWEAK_FREE_CAMERA.getBooleanValue()) {
			exit(false, "自由视角已关闭，退出假人控制");
			return;
		}
		String full = FakePlayerStore.resolveName(targetBase);
		AbstractClientPlayer bot = findBot(full);
		if (bot == null) {
			exit(true, "假人实体已消失，退出假人控制");
			return;
		}
		if (BotViewState.getTarget() != bot) {
			BotViewState.setTarget(bot);
		}
		BotViewState.keepHidden();

		// 相机锁在假人眼睛位置；清掉自由视角的速度，防止它被 WASD 带跑
		camera.setDeltaMovement(Vec3.ZERO);
		syncCameraPos(camera, bot);
//#if MC262
		tickInventoryKey(mc, full, mc.gui.screen());

		if (mc.gui.screen() != null) {
			return;
		}
//#else
		tickInventoryKey(mc, full, mc.screen);

		if (mc.screen != null) {
			return;
		}
//#endif
		tickLook(camera, bot, full);
		tickMovement(mc, full);
		tickHeldKeys(mc, full);
		tickMouse(mc, bot, camera, full);
		tickHotbar(mc, full);
	}

	private static void syncCameraPos(CameraEntity camera, AbstractClientPlayer bot) {
		// 让 CameraEntity 的眼睛恰好落在假人的眼睛位置
		double dy = (bot.getEyeY() - bot.getY()) - camera.getEyeHeight();
		camera.setPos(bot.getX(), bot.getY() + dy, bot.getZ());
	}

	private static Vec3 viewDirection(float yaw, float pitch) {
		double yr = Math.toRadians(yaw);
		double pr = Math.toRadians(pitch);
		return new Vec3(-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr));
	}

	/** 立刻把假人的视线同步到当前相机朝向（攻击/使用前保证瞄准准确） */
	private static void sendLook(CameraEntity camera, AbstractClientPlayer bot, String full) {
		float yaw = camera.getYRot();
		float pitch = camera.getXRot();
		Vec3 target = bot.getEyePosition().add(viewDirection(yaw, pitch).scale(8.0));
		FakePlayerStore.sendCommand(String.format(Locale.ROOT,
				"player %s look at %.2f %.2f %.2f", full, target.x, target.y, target.z));
		lastSentYaw = yaw;
		lastSentPitch = pitch;
		lookCooldown = 2;
	}

	private static void tickLook(CameraEntity camera, AbstractClientPlayer bot, String full) {
		if (lookCooldown > 0) {
			lookCooldown--;
		}
		float yaw = camera.getYRot();
		float pitch = camera.getXRot();
		boolean changed = Float.isNaN(lastSentYaw)
				|| Math.abs(Mth.wrapDegrees(yaw - lastSentYaw)) >= 4.0F
				|| Math.abs(pitch - lastSentPitch) >= 3.0F;
		if (!changed || lookCooldown > 0) {
			return;
		}
		sendLook(camera, bot, full);
	}

	private static void tickMovement(Minecraft mc, String full) {
		boolean up = mc.options.keyUp.isDown();
		boolean down = mc.options.keyDown.isDown();
		boolean left = mc.options.keyLeft.isDown();
		boolean right = mc.options.keyRight.isDown();

		// 检测双击 W 自动疾跑（原版习惯）
		long now = System.currentTimeMillis();
		if (up && !prevUp) {
			if (now - lastUpTapMs <= 350L) {
				doubleTapSprint = true;
			}
			lastUpTapMs = now;
		}
		if (!up) {
			doubleTapSprint = false;
		}
		prevUp = up;

		String wantForward = up && !down ? "forward" : (!up && down ? "backward" : "none");
		String wantStrafe = left && !right ? "left" : (!left && right ? "right" : "none");
		if (wantForward.equals(curForward) && wantStrafe.equals(curStrafe)) {
			return;
		}
		FakePlayerStore.sendCommand("player " + full + " move");
		if (!"none".equals(wantForward)) {
			FakePlayerStore.sendCommand("player " + full + " move " + wantForward);
		}
		if (!"none".equals(wantStrafe)) {
			FakePlayerStore.sendCommand("player " + full + " move " + wantStrafe);
		}
		curForward = wantForward;
		curStrafe = wantStrafe;
		// Carpet 的 move（无参数）内部调用 stopMovement() 会清掉潜行/疾跑状态，
		// 这里清零记录，让紧随其后的 tickHeldKeys 重新下发仍按住的潜行/疾跑
		curSneak = false;
		curSprint = false;
	}

	private static void tickHeldKeys(Minecraft mc, String full) {
		boolean wantSneak = mc.options.keyShift.isDown();
		boolean wantSprint = !wantSneak && (mc.options.keySprint.isDown() || doubleTapSprint);

		// Carpet 里潜行和疾跑互斥（设置其中一个会清掉另一个），按最终状态下发
		if (wantSneak != curSneak) {
			FakePlayerStore.sendCommand("player " + full + (wantSneak ? " sneak" : " unsneak"));
			curSneak = wantSneak;
			if (wantSneak) {
				curSprint = false;
			}
		}
		if (wantSprint != curSprint) {
			FakePlayerStore.sendCommand("player " + full + (wantSprint ? " sprint" : " unsprint"));
			curSprint = wantSprint;
			if (wantSprint) {
				curSneak = false;
			}
		}

		boolean jump = mc.options.keyJump.isDown();
		if (jump && !jumpHeld) {
			FakePlayerStore.sendCommand("player " + full + " jump once");
		}
		jumpHeld = jump;
	}

//#if MC263
	private static boolean mouseButtonDown(int mask) {
		FloatBuffer x = BufferUtils.createFloatBuffer(1);
		FloatBuffer y = BufferUtils.createFloatBuffer(1);
		return (SDLMouse.SDL_GetMouseState(x, y) & mask) != 0;
	}
//#endif

	private static void tickMouse(Minecraft mc, AbstractClientPlayer bot, CameraEntity camera, String full) {
//#if MC263
		boolean attackDown = mouseButtonDown(SDLMouse.SDL_BUTTON_LMASK);
//#else
		long window = mc.getWindow().handle();
		boolean attackDown = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
//#endif
		if (attackDown != attackHeld) {
			attackHeld = attackDown;
			if (!attackDown) {
				stopAndResync(mc, full);
			} else {
				attackTimer = 0;
				blockMiningActive = false;
			}
		}
		if (attackHeld) {
			tickAttack(mc, bot, camera, full);
		}

//#if MC263
		boolean useDown = mouseButtonDown(SDLMouse.SDL_BUTTON_RMASK);
//#else
		boolean useDown = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
//#endif
		if (useDown != useHeld) {
			useHeld = useDown;
			if (useDown) {
				sendLook(camera, bot, full);
				FakePlayerStore.sendCommand("player " + full + " use continuous");
			} else {
				stopAndResync(mc, full);
			}
		}
	}

	/**
	 * Carpet 的 attack continuous 打实体时只会挥手（不调用 attack），所以：
	 * - 准星对着实体：按攻击冷却间隔重复下发 attack once
	 * - 准星对着方块/空处：下发 attack continuous（持续挖掘方块）
	 */
	private static void tickAttack(Minecraft mc, AbstractClientPlayer bot, CameraEntity camera, String full) {
		if (attackTimer > 0) {
			attackTimer--;
		}
		if (isAimingAtEntity(mc, bot, camera)) {
			if (attackTimer > 0) {
				return;
			}
			sendLook(camera, bot, full);
			FakePlayerStore.sendCommand("player " + full + " attack once");
			blockMiningActive = false;
			attackTimer = getAttackIntervalTicks(bot);
		} else {
			attackTimer = 0;
			if (!blockMiningActive) {
				FakePlayerStore.sendCommand("player " + full + " attack continuous");
				blockMiningActive = true;
			}
		}
	}

	/** 根据假人当前手持武器的攻击速度换算攻击冷却 tick 数（玩家空手 4.0 -> 5 tick，剑 1.6 -> 13 tick） */
	private static int getAttackIntervalTicks(AbstractClientPlayer bot) {
		double speed = bot.getAttributeValue(Attributes.ATTACK_SPEED);
		if (speed <= 0.0) {
			return 12;
		}
		return Math.max(1, (int) Math.ceil(20.0 / speed) + 1);
	}

	/** 客户端侧判断相机准星当前是否指向一个可攻击的实体（近似服务端 Carpet 的射线检测） */
	private static boolean isAimingAtEntity(Minecraft mc, AbstractClientPlayer bot, CameraEntity camera) {
		if (mc.level == null) {
			return false;
		}
		Vec3 eye = bot.getEyePosition();
		Vec3 dir = viewDirection(camera.getYRot(), camera.getXRot());
		double range = bot.isCreative() ? 5.0 : 4.5;
		Vec3 end = eye.add(dir.scale(range));
		double maxDistSq = range * range;

		BlockHitResult blockHit = mc.level.clip(
				new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
		if (blockHit.getType() != HitResult.Type.MISS) {
			maxDistSq = blockHit.getLocation().distanceToSqr(eye);
		}

		AABB search = bot.getBoundingBox().expandTowards(dir.scale(range)).inflate(1.0);
		for (Entity entity : mc.level.getEntities(bot, search,
				e -> !e.isSpectator() && e.isPickable() && e != bot)) {
			Optional<Vec3> hit = entity.getBoundingBox().inflate(0.15).clip(eye, end);
			if (hit.isPresent() && hit.get().distanceToSqr(eye) <= maxDistSq) {
				return true;
			}
		}
		return false;
	}

	/**
	 * E 键：打开/关闭被控假人的背包（carpet-org-addition 的 /player <名> inventory）。
	 * 原版 E 会先打开自己的背包（InventoryScreen），这里立即关闭并改发假人背包指令；
	 * 假人背包打开后再按 E 关闭它。
	 * 注意：按 E 关闭假人背包时，原版会在按键事件里先把界面关掉，等 END_CLIENT_TICK 轮询时
	 * mc.gui.screen() 已经是 null 了；这时如果还发 inventory 指令就会把背包重新打开，所以要用上一 tick
	 * 的界面状态判断这次「界面消失」是玩家刚关掉的。
	 */
	private static void tickInventoryKey(Minecraft mc, String full, Screen current) {
		boolean hadScreen = lastScreen != null;
		lastScreen = current;
//#if MC263
		boolean down = InputConstants.isKeyDown(InputConstants.KEY_E);
//#else
		boolean down = InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_E);
//#endif
		boolean edge = down && !eHeld;
		eHeld = down;
		if (!edge) {
			return;
		}
		if (current == null) {
			if (hadScreen) {
				// 上一 tick 还有界面，现在没了：这是按 E 刚把假人背包关掉，不再重新打开
				return;
			}
			FakePlayerStore.sendCommand("player " + full + " inventory");
		} else if (current instanceof InventoryScreen) {
			boolean wasOwnInventory = !hadScreen;
			mc.setScreenAndShow(null);
			if (wasOwnInventory) {
				// 原版 E 刚打开的自己背包：关掉并改开假人背包
				FakePlayerStore.sendCommand("player " + full + " inventory");
			}
		} else if (current instanceof AbstractContainerScreen<?>) {
			mc.setScreenAndShow(null);
		}
	}

	private static void tickHotbar(Minecraft mc, String full) {
		for (int i = 0; i < 9; i++) {
//#if MC263
			boolean down = InputConstants.isKeyDown(InputConstants.KEY_1 + i);
//#else
			boolean down = InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_1 + i);
//#endif
			if (down && !hotbarHeld[i]) {
				FakePlayerStore.sendCommand("player " + full + " hotbar " + (i + 1));
			}
			hotbarHeld[i] = down;
		}
	}

	/** stop 会清掉所有动作和移动状态，之后把仍按住的移动/潜行/冲刺/使用重新下发 */
	private static void stopAndResync(Minecraft mc, String full) {
		FakePlayerStore.sendCommand("player " + full + " stop");
		curForward = "none";
		curStrafe = "none";
		curSneak = false;
		curSprint = false;
		attackTimer = 0;
		blockMiningActive = false;
		lastSentYaw = Float.NaN;
		lastSentPitch = Float.NaN;
		lookCooldown = 0;
		if (useHeld) {
			FakePlayerStore.sendCommand("player " + full + " use continuous");
		}
		// 立即按当前按键状态重新下发移动 / 潜行 / 疾跑（避免松开鼠标时顿一下）
		tickMovement(mc, full);
		tickHeldKeys(mc, full);
	}

	private static void exit(boolean disableFreecam, String msg) {
		if (!active && msg == null) {
			return;
		}
		active = false;
		String full = FakePlayerStore.resolveName(targetBase);
		FakePlayerStore.sendCommand("player " + full + " stop");
		if (disableFreecam && FabricLoader.getInstance().isModLoaded("tweakeroo")
				&& FeatureToggle.TWEAK_FREE_CAMERA.getBooleanValue()) {
			FeatureToggle.TWEAK_FREE_CAMERA.setBooleanValue(false);
		}
		BotViewState.clear();
		resetInputState();
		if (msg != null) {
			chat(msg);
		}
	}

	private static void resetInputState() {
		curForward = "none";
		curStrafe = "none";
		curSneak = false;
		curSprint = false;
		attackHeld = false;
		useHeld = false;
		jumpHeld = false;
		attackTimer = 0;
		blockMiningActive = false;
		prevUp = false;
		lastUpTapMs = 0L;
		doubleTapSprint = false;
		eHeld = false;
		lastScreen = null;
		for (int i = 0; i < hotbarHeld.length; i++) {
			hotbarHeld[i] = false;
		}
	}

	private static AbstractClientPlayer findBot(String fullName) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) {
			return null;
		}
		for (AbstractClientPlayer player : mc.level.players()) {
			if (player.getScoreboardName().equalsIgnoreCase(fullName)) {
				return player;
			}
		}
		return null;
	}

	private static void chat(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			mc.player.sendOverlayMessage(Component.literal("[CVC] " + text));
		}
	}
}
