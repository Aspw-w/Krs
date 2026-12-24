package com.instrumentalist.krs.hacks.features.player;

import com.instrumentalist.krs.events.features.ReceivedPacketEvent;
import com.instrumentalist.mixin.injector.ClientLevelAccessor;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import java.util.ArrayDeque;
import net.minecraft.world.inventory.InventoryMenu;
import com.instrumentalist.krs.utils.render.RenderColors;
import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.BlockEdgeEvent;
import com.instrumentalist.krs.events.features.TickEvent;
import com.instrumentalist.krs.events.features.UpdateEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.combat.AutoHeal;
import com.instrumentalist.krs.hacks.features.movement.MovementFix;
import com.instrumentalist.krs.hacks.features.movement.speed.SpeedModule;
import com.instrumentalist.krs.hacks.features.movement.Sprint;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.math.BehaviorUtils;
import com.instrumentalist.krs.utils.math.RandomUtil;
import com.instrumentalist.krs.utils.math.RotationScraper;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.instrumentalist.krs.utils.move.InputUtil;
import com.instrumentalist.krs.utils.move.MovementUtil;
import com.instrumentalist.krs.utils.render.BlockHighlight;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.krs.utils.value.FloatValue;
import com.instrumentalist.krs.utils.value.IntValue;
import com.instrumentalist.krs.utils.value.ListValue;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PlayerHeadItem;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.player.ClientInput;
import com.instrumentalist.krs.utils.input.Keys;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public class Scaffold extends Module {

    private static final double MATH_MOVEMENT_ALIGNMENT_WEIGHT = 1.35D;
    private static final double MATH_MOVEMENT_PATH_ALIGNMENT_WEIGHT = 0.24D;
    private static final double MATH_MOVEMENT_SWAY_WEIGHT = 0.32D;
    private static final float MATH_MOVEMENT_SECTOR_DEGREES = 45.0F;
    private static final float MATH_MOVEMENT_ALIGNMENT_EPSILON = 0.01F;
    private static final int MATH_MOVEMENT_PREDICTION_TICKS = 8;
    private static final double MATH_HUMAN_AIM_GROUND_RADIUS = 0.055D;
    private static final double MATH_HUMAN_AIM_AIR_RADIUS = 0.03D;
    private static final float MATH_HUMAN_AIM_ERROR_TOLERANCE = 1.25F;
    private static final float MATH_HUMAN_SPEED_BIAS = 0.08F;
    private static final int MATH_HUMAN_AIM_ATTEMPTS = 6;
    private static final float MATH_MAX_PITCH_SPEED = 18.0F;
    private static final int ROTATION_SPEED_JITTER_MIN_TICKS = 3;
    private static final int ROTATION_SPEED_JITTER_MAX_TICKS = 7;
    private static final double MATH_FACE_CENTER_WEIGHT = 0.12D;
    private static final double MATH_EDGE_HIT_PENALTY = 4.0D;
    private static final double MATH_SAFE_HIT_INSET = 0.0625D;
    private static final double MATH_ALIGNED_RAY_EPSILON = 1.0E-5D;
    private static final double MATH_SEARCH_BASE_ROTATION_SAVING_TICKS = 0.30D;
    private static final double MATH_SEARCH_DISTANCE_SAVING_TICKS = 0.42D;
    private static final double MATH_SEARCH_DISTANCE_SQUARED_SAVING_TICKS = 0.12D;
    private static final double MATH_SEARCH_ORIGIN_PRIORITY_TICKS = 0.30D;
    private static final double MATH_SEARCH_PATH_WEIGHT_TICKS = 0.24D;
    private static final double MATH_SEARCH_PLAYER_DISTANCE_WEIGHT_TICKS = 0.35D;
    private static final boolean[] SEARCH_PASSES = {true, false};
    private static final int MATH_FACE_SAMPLE_DIVISIONS = 16;

    @Setting
    private static final ListValue mode = new ListValue("Mode", new String[]{"Normal", "Telly"}, "Normal");

    @Setting
    private static final ListValue swingOrderMode = new ListValue("Swing Order Mode", new String[]{"Normal", "Packet"}, "Normal");

    @Setting
    private static final BooleanValue tower = new BooleanValue("Tower", true);

    @Setting
    private static final BooleanValue towerCenter = new BooleanValue("Tower Center", false, tower::get);

    @Setting
    private static final BooleanValue towerOnceAfter = new BooleanValue("Tower Once After", false, tower::get);

    @Setting
    private static final ListValue towerWhen = new ListValue("Tower When", new String[]{"Always", "Moving", "Standing"}, "Always", tower::get);

    @Setting
    private static final ListValue towerMode = new ListValue("Tower Mode", new String[]{"Vanilla", "NCP", "Hypixel"}, "Vanilla", tower::get);

    @Setting
    private static final FloatValue towerSpeed = new FloatValue("Tower Speed", 1f, 0.1f, 1f, () -> tower.get() && towerMode.get().equalsIgnoreCase("vanilla"));

    @Setting
    private static final ListValue tellyMode = new ListValue("Telly Mode", new String[]{"Normal", "Non Upwards"}, "Normal", Scaffold::canDisplayTellyMode);

    @Setting
    public static final ListValue rotationMode = new ListValue("Rotation Mode", new String[]{"Math", "Accure", "Simple", "Backwards", "None"}, "Math");

    @Setting
    private static final BooleanValue undetectableRotating = new BooleanValue("Undetectable Rotating", false, Scaffold::usesRotationSpeed);

    @Setting
    private static final FloatValue maxRotationSpeed = new FloatValue("Max Rotation Speed", 60f, 0f, 180f, () -> usesRotationSpeed() && !undetectableRotating.get());

    @Setting
    private static final FloatValue minRotationSpeed = new FloatValue("Min Rotation Speed", 40f, 0f, 180f, () -> usesRotationSpeed() && !undetectableRotating.get());

    @Setting
    private static final BooleanValue jitter = new BooleanValue("Jitter", true, () -> usesRotationSpeed() && !undetectableRotating.get());

    @Setting
    private static final FloatValue preRotationLead = new FloatValue("Pre Rotation Lead", 1.0f, 0.0f, 5.0f, Scaffold::usesMathPreRotation);

    @Setting
    private static final BooleanValue snapRotation = new BooleanValue("Snap Rotation", false, () -> rotationMode.get().equalsIgnoreCase("math") || rotationMode.get().equalsIgnoreCase("simple"));

    @Setting
    private static final BooleanValue noPlaceWhenSnapping = new BooleanValue("No Place when Snapping", false, () -> (rotationMode.get().equalsIgnoreCase("math") || rotationMode.get().equalsIgnoreCase("simple")) && snapRotation.get());

    @Setting
    private static final BooleanValue noHitCheck = new BooleanValue("No Hit Check", false, Scaffold::hasNoHitCheckOption);

    @Setting
    private static final BooleanValue tellyAfterPlaceNoHitCheck = new BooleanValue("Telly After Place No Hit Check", false, Scaffold::canDisplayTellyAfterPlaceNoHitCheck);

    @Setting
    private static final IntValue searchRange = new IntValue("Search Range", 2, 0, 5, "m");

    @Setting
    private static final BooleanValue customTimer = new BooleanValue("Custom Timer", false);

    @Setting
    private static final FloatValue towerTimerSpeed = new FloatValue("Tower Timer Speed", 1.5f, 0.1f, 10f, "x", () -> customTimer.get() && tower.get());

    @Setting
    private static final FloatValue normalTimerSpeed = new FloatValue("Normal Timer Speed", 1.5f, 0.1f, 10f, "x", customTimer::get);

    @Setting
    private static final BooleanValue keepY = new BooleanValue("KeepY", true);

    @Setting
    private static final BooleanValue keepYOnlySpeed = new BooleanValue("KeepY Only Speed", true, keepY::get);

    @Setting
    private static final BooleanValue intelligentPicker = new BooleanValue("Intelligent Picker", true);

    @Setting
    public static final BooleanValue noSprint = new BooleanValue("No Sprint", false);

    @Setting
    private static final ListValue edgeSafe = new ListValue("Edge Safe", new String[]{"None", "Safewalk", "Sneak", "Auto Input Fix"}, "None");

    @Setting
    private static final BooleanValue down = new BooleanValue("Down", true);

    @Setting
    private static final FloatValue expand = new FloatValue("Expand", 0f, 0f, 6f).step(0.1f);

    @Setting
    private static final BooleanValue showBlockHighlight = new BooleanValue("Block Highlight", false);

    private static boolean expandActive;

    private static int hotbarStackSize = 0;
    private static final long PENDING_PLACEMENT_TIMEOUT_MILLIS = 3_000L;
    private static final int OFFHAND_SLOT = -1;
    private static final int OFFHAND_INVENTORY_INDEX = 40;
    private static final ArrayDeque<PendingPlacement> pendingPlacements = new ArrayDeque<>();
    private static boolean wasTowering = false;

    private boolean once = false;
    private double jumpGround = 0.0;
    private boolean checkGround = false;
    private Integer launchY = null;
    private boolean waitingForAimHistory = false;
    private static boolean autoSneaking = false;
    private boolean placedScaffoldBlock = false;
    private BlockPos lastPlacedScaffoldBlock = null;
    private boolean snapRotationResetPending = false;
    private boolean tellyAfterPlaceNoHitCheckActive = false;
    private PlacementTarget lockedMathPlacementTarget = null;
    private int tellyStage = 0;
    private int tellyNormalJumpIndex = 0;
    private boolean suppressTellyNormalJumpSprint = false;
    private boolean tellyNormalJumpedThisTick = false;
    private boolean tellyJumpedThisTick = false;
    private boolean wasTellyKeepYOnGround = false;
    private boolean tellyJumpDownOnLastGround = false;
    private boolean tellyClutchMode = false;
    private boolean jumpKeyOverridden = false;
    private Integer lastSlot = null;
    private PlacementTarget humanizedMathAimTarget = null;
    private Vec3 humanizedMathAimPos = null;
    private int humanizedMathAimRefreshTick = Integer.MIN_VALUE;
    private int humanizedMathSpeedTick = Integer.MIN_VALUE;
    private int humanizedMathSpeedBiasRefreshTick = Integer.MIN_VALUE;
    private float humanizedMathYawSpeed = Float.NaN;
    private float humanizedMathPitchSpeed = Float.NaN;
    private float humanizedMathSpeedBias = 0.0F;
    private float accureYaw = 0.0F;
    private float accurePitch = 81.5F;
    private final RotationSpeedJitterState rotationSpeedJitter = new RotationSpeedJitterState();
    private final RotationSpeedJitterState mathPitchSpeedJitter = new RotationSpeedJitterState();

    private final Direction[] orderedHorizontalDirections = new Direction[4];
    private final Direction[] orderedPlaceDirections = new Direction[6];
    private final ArrayList<BlockPos> scaffoldCandidates = new ArrayList<>(64);
    private final ArrayList<BlockPos> scaffoldDistanceCandidates = new ArrayList<>(32);
    private final HashSet<BlockPos> scaffoldCandidateSet = new HashSet<>(64);
    private static final long HIGHLIGHT_HOLD_MILLIS = 900L;
    private final BlockHighlight blockHighlight = new BlockHighlight(0.45f, RenderColors.SCAFFOLD).visibleWhen(() -> showBlockHighlight.get());

    private record PlacementTarget(BlockPos pos, BlockPos neighbour, Vec3 hitPos, Direction side, int searchDistance) {
    }

    private record PlacementHit(Vec3 hitPos, double rotationScore, double distanceSqr) {
    }

    private static final class RotationSpeedJitterState {
        private int updateTick = Integer.MIN_VALUE;
        private int refreshTick = Integer.MIN_VALUE;
        private float speed = Float.NaN;
        private float targetSpeed = Float.NaN;

        private void reset() {
            updateTick = Integer.MIN_VALUE;
            refreshTick = Integer.MIN_VALUE;
            speed = Float.NaN;
            targetSpeed = Float.NaN;
        }
    }

    public Scaffold() {
        super("Scaffold", ModuleCategory.Player, Keys.KEY_UNKNOWN, false, true);
    }

    @Override
    public boolean isFunctional() {
        return super.isFunctional()
                && (!usesRotationSpeed() || !undetectableRotating.get() || Client.rotationManager.aimHistory.isReady());
    }

    @Override
    public String tag() {
        return mode.get();
    }

    @Override
    public void onDisable() {
        waitingForAimHistory = false;
        pendingPlacements.clear();
        var player = mc.player;
        if (player != null && mc.level != null) {
            if (wasTowering) {
                switch (towerMode.get().toLowerCase(Locale.ROOT)) {
                    case "vanilla" -> {
                        if (hasAroundBlock())
                            MovementUtil.setVelocityY(-0.4);
                    }
                    case "hypixel" -> launchY = player.blockPosition().getY() - 1;
                }
            }
            if (once) {
                Client.rotationManager.stopRotation();
                TimerUtil.reset();
                BehaviorUtils.noKillAura = false;
                if (lastSlot != null)
                    selectSlot(lastSlot);
            }
        }

        lastSlot = null;
        once = false;
        jumpGround = 0.0;
        wasTowering = false;
        checkGround = false;
        wasTowering = false;
        launchY = null;
        placedScaffoldBlock = false;
        lastPlacedScaffoldBlock = null;
        snapRotationResetPending = false;
        tellyAfterPlaceNoHitCheckActive = false;
        clearMathPlacementTarget();
        tellyStage = 0;
        tellyNormalJumpIndex = 0;
        suppressTellyNormalJumpSprint = false;
        tellyNormalJumpedThisTick = false;
        tellyJumpedThisTick = false;
        wasTellyKeepYOnGround = false;
        tellyJumpDownOnLastGround = false;
        tellyClutchMode = false;
        resetRotationHumanization();
        updateAutoSneak(false);
        restorePhysicalMovementKeys();
        PlayerUtil.INSTANCE.stopSpoof();
        blockHighlight.release();
    }

    private void restorePhysicalMovementKeys() {
        boolean screenClosed = mc.gui.screen() == null;
        mc.options.keyJump.setDown(screenClosed && isPhysicalJumpDown());
        mc.options.keyShift.setDown(screenClosed && isPhysicalKeyDown(mc.options.keyShift.saveString()));
        jumpKeyOverridden = false;
    }

    @Override
    public void onEnable() {
        pendingPlacements.clear();
        var player = mc.player;
        if (player == null || mc.level == null || !isFunctional()) return;

        launchY = player.blockPosition().getY();
        int autoPotSlot = AutoHeal.takeOriginalSlot();
        lastSlot = autoPotSlot != -1 ? autoPotSlot : player.getInventory().getSelectedSlot();
        placedScaffoldBlock = false;
        lastPlacedScaffoldBlock = null;
        snapRotationResetPending = false;
        tellyAfterPlaceNoHitCheckActive = false;
        clearMathPlacementTarget();
        tellyStage = 0;
        tellyNormalJumpIndex = 0;
        suppressTellyNormalJumpSprint = false;
        tellyNormalJumpedThisTick = false;
        tellyJumpedThisTick = false;
        wasTellyKeepYOnGround = player.onGround();
        tellyJumpDownOnLastGround = isTellyMode() && player.onGround() && isPhysicalJumpDown();
        tellyClutchMode = false;
        resetRotationHumanization();
        accureYaw = getScaffoldMovementDirection() - 180.0F;
        accurePitch = 81.5F;
        countBlockItems(player.getInventory());
    }

    @Override
    public void onBlockEdge(BlockEdgeEvent event) {
        if (mc.player == null || mc.level == null || !isFunctional()) return;

        if (edgeSafe.get().equalsIgnoreCase("safewalk") && (!down.get() || !isPhysicalKeyDown(mc.options.keyShift.saveString())))
            event.cancel();
    }

    @Override
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null || !isFunctional()) return;

        tellyJumpedThisTick = false;
        tellyNormalJumpedThisTick = false;
        boolean tellyGroundPhase = isTellyGroundPhase();

        if (tellyGroundPhase)
            faceTellyJumpRotation();

        if (down.get())
            mc.options.keyShift.setDown(false);

        if (tellyGroundPhase || wasTowering) {
            mc.options.keyJump.setDown(false);
            jumpKeyOverridden = true;
        } else if (isTellyUpwardJumpInputActive(mc.player) && !ModuleManager.getModuleState(SpeedModule.class)) {
            mc.options.keyJump.setDown(true);
            jumpKeyOverridden = true;
        } else if (jumpKeyOverridden) {
            mc.options.keyJump.setDown(mc.gui.screen() == null && isPhysicalJumpDown());
            jumpKeyOverridden = false;
        }
    }

    public static void hookTellyJumpInput(ClientInput input) {
        Scaffold scaffold = ModuleManager.getModule(Scaffold.class);
        if (scaffold == null || !scaffold.isFunctional())
            return;

        scaffold.handleTellyJumpInput(input);
    }

    private void handleTellyJumpInput(ClientInput input) {
        var player = mc.player;
        if (input == null || player == null || mc.level == null || player.input != input || !isTellyMode())
            return;

        updateTellyJumpGroundInput(player);
        updateTellyClutchMode(player);
        updateTellyNormalJumpIndex(player);
        if (shouldUseNormalScaffoldForTelly(player))
            return;

        if (shouldTowerBlockedTellyJump(player)) {
            InputUtil.setJumping(input, false);
            return;
        }

        boolean normalTellyJump = isTellyNormalJumpTiming(player);
        boolean suppressTellySprint = shouldSuppressTellyNormalJumpSprint();

        if ((normalTellyJump || suppressTellySprint) && player.isSprinting())
            player.setSprinting(false);

        if (isTellyMovementActive() && hotbarStackSize > 0 && !normalTellyJump && !suppressTellySprint)
            Sprint.tryStartSprinting(player, input.keyPresses == null ? Input.EMPTY : input.keyPresses, true);

        if (!isTellyGroundPhase(player))
            return;

        if (tellyStage <= 0) {
            InputUtil.setJumping(input, false);
            return;
        }

        faceTellyJumpRotation();
        if (!requestTellyJump(player, input))
            InputUtil.setJumping(input, false);
    }

    private boolean requestTellyJump(net.minecraft.client.player.LocalPlayer player, ClientInput input) {
        Input keyPresses = input.keyPresses == null ? Input.EMPTY : input.keyPresses;
        if (isTellyNormalJumpTiming(player))
            return requestNormalTellyJump(player, input, keyPresses);

        boolean sprinting = keyPresses.sprint() || player.isSprinting();
        if (Sprint.tryStartSprinting(player, keyPresses, true))
            sprinting = true;

        if (!sprinting && !player.horizontalCollision)
            return false;

        InputUtil.applyInput(input, new Input(
                keyPresses.forward(),
                keyPresses.backward(),
                keyPresses.left(),
                keyPresses.right(),
                true,
                keyPresses.shift(),
                sprinting
        ));
        tellyJumpedThisTick = true;
        suppressTellyNormalJumpSprint = false;
        tellyNormalJumpedThisTick = false;
        recordTellyJump();
        return true;
    }

    private boolean requestNormalTellyJump(net.minecraft.client.player.LocalPlayer player, ClientInput input, Input keyPresses) {
        player.setSprinting(false);
        InputUtil.applyInput(input, new Input(
                keyPresses.forward(),
                keyPresses.backward(),
                keyPresses.left(),
                keyPresses.right(),
                true,
                keyPresses.shift(),
                false
        ));
        tellyJumpedThisTick = true;
        suppressTellyNormalJumpSprint = true;
        tellyNormalJumpedThisTick = true;
        recordTellyJump();
        return true;
    }

    private void updateTellyStage(net.minecraft.client.player.LocalPlayer player) {
        if (!isTellyMovementActive() || hotbarStackSize <= 0 || shouldUseNormalScaffoldForTelly(player)) {
            tellyStage = 0;
            tellyNormalJumpIndex = 0;
            suppressTellyNormalJumpSprint = false;
            tellyNormalJumpedThisTick = false;
            return;
        }

        if (!player.onGround())
            return;

        if (tellyStage > 0)
            tellyStage--;
        else if (tellyStage < 0)
            tellyStage++;

        if (tellyStage == 0)
            tellyStage = 1;

        faceTellyJumpRotation();
    }

    private boolean shouldTellyAvoidAiming() {
        var player = mc.player;
        if (shouldUseNormalScaffoldForTelly(player))
            return false;

        if (isTellyGroundPhase(player))
            return !wasTowering;

        return player != null
                && isTellyMode()
                && MovementUtil.isMoving()
                && hotbarStackSize > 0
                && MovementUtil.fallTicks <= 0
                && !wasTowering;
    }

    private boolean isTellyGroundPhase() {
        return isTellyGroundPhase(mc.player);
    }

    private boolean isTellyGroundPhase(net.minecraft.client.player.LocalPlayer player) {
        return player != null
                && isTellyMovementActive()
                && hotbarStackSize > 0
                && player.onGround()
                && !shouldUseNormalScaffoldForTelly(player);
    }

    private boolean shouldUseNormalScaffoldForTelly(net.minecraft.client.player.LocalPlayer player) {
        return isTellyMode()
                && player != null
                && (player.onGround() && isTellyHeadBlocked(player) || isTellyClutchMode(player));
    }

    private void updateTellyClutchMode(net.minecraft.client.player.LocalPlayer player) {
        if (!isTellyMode() || player == null || player.onGround()) {
            tellyClutchMode = false;
            return;
        }

        if (isTellyClutchTrigger(player))
            tellyClutchMode = true;
    }

    private boolean isTellyClutchMode(net.minecraft.client.player.LocalPlayer player) {
        return tellyClutchMode && player != null && !player.onGround();
    }

    private boolean isTellyClutchTrigger(net.minecraft.client.player.LocalPlayer player) {
        return player.getDeltaMovement().y <= -0.65D
                || isFarFromLaunchY(player)
                || player.hurtTime != 0;
    }

    private boolean isFarFromLaunchY(net.minecraft.client.player.LocalPlayer player) {
        return launchY != null && Math.abs(player.getY() - launchY) >= 4.0D;
    }

    private boolean isTellyHeadBlocked(net.minecraft.client.player.LocalPlayer player) {
        var level = mc.level;
        if (player == null || level == null)
            return false;

        AABB jumpCheckBox = player.getBoundingBox().move(0.0D, 0.42D, 0.0D);
        return !level.noCollision(player, jumpCheckBox);
    }

    private boolean isTellyMovementActive() {
        return isTellyMode() && isTellyMoving();
    }

    private static boolean canDisplayTellyMode() {
        return isTellyMode() && !tower.get();
    }

    private boolean isTellyNormalJumpModeActive() {
        return !tellyMode.get().equalsIgnoreCase("normal")
                && canDisplayTellyMode()
                && isPhysicalJumpDown()
                && isTellyMovementActive()
                && hotbarStackSize > 0;
    }

    private void updateTellyNormalJumpIndex(net.minecraft.client.player.LocalPlayer player) {
        if (!isTellyNormalJumpModeActive() || shouldUseNormalScaffoldForTelly(player)) {
            tellyNormalJumpIndex = 0;
            suppressTellyNormalJumpSprint = false;
            return;
        }

        if (suppressTellyNormalJumpSprint && player != null && player.onGround() && !isTellyNormalJumpQueued())
            suppressTellyNormalJumpSprint = false;
    }

    private boolean isTellyNormalJumpQueued() {
        if (!isTellyNormalJumpModeActive())
            return false;

        return tellyMode.get().equalsIgnoreCase("non upwards");
    }

    private boolean isTellyNormalJumpTiming(net.minecraft.client.player.LocalPlayer player) {
        return isTellyNormalJumpQueued()
                && isTellyGroundPhase(player)
                && tellyStage > 0;
    }

    private boolean isTellyNormalJumpRotationTiming(net.minecraft.client.player.LocalPlayer player) {
        return isTellyNormalJumpTiming(player)
                || tellyNormalJumpedThisTick && isTellyNormalJumpModeActive() && player != null;
    }

    private boolean shouldSuppressTellyNormalJumpSprint() {
        return isTellyNormalJumpModeActive()
                && !shouldUseNormalScaffoldForTelly(mc.player)
                && suppressTellyNormalJumpSprint;
    }

    private void recordTellyJump() {
        if (isTellyNormalJumpModeActive())
            tellyNormalJumpIndex++;
        else
            tellyNormalJumpIndex = 0;
    }

    private static boolean isTellyMoving() {
        return MovementUtil.isMoving();
    }

    private boolean shouldFreezeTellyKeepY(net.minecraft.client.player.LocalPlayer player) {
        return isTellyMode()
                && player != null
                && !shouldUseNormalScaffoldForTelly(player)
                && !isTellyUpwardJumpInputActive(player)
                && (isTellyMoving() || !isPhysicalMovementInputDown());
    }

    private boolean shouldUpdateTellyGroundKeepY(net.minecraft.client.player.LocalPlayer player) {
        return keepY.get()
                && isTellyMode()
                && player != null
                && player.onGround()
                && isPhysicalMovementInputDown()
                && !shouldUseNormalScaffoldForTelly(player)
                && !wasTellyKeepYOnGround;
    }

    private void updateTellyKeepYGroundState(net.minecraft.client.player.LocalPlayer player) {
        wasTellyKeepYOnGround = player != null && player.onGround();
    }

    private void updateTellyJumpGroundInput(net.minecraft.client.player.LocalPlayer player) {
        if (!isTellyMode() || player == null) {
            tellyJumpDownOnLastGround = false;
            return;
        }

        if (player.onGround())
            tellyJumpDownOnLastGround = isPhysicalJumpDown();
    }

    private static boolean isPhysicalJumpDown() {
        return isPhysicalKeyDown(mc.options.keyJump.saveString());
    }

    private static boolean isPhysicalMovementInputDown() {
        return isPhysicalKeyDown(mc.options.keyUp.saveString())
                || isPhysicalKeyDown(mc.options.keyDown.saveString())
                || isPhysicalKeyDown(mc.options.keyLeft.saveString())
                || isPhysicalKeyDown(mc.options.keyRight.saveString());
    }

    private boolean isTowerJumpInputActive(net.minecraft.client.player.LocalPlayer player) {
        return isTellyUpwardJumpInputActive(player) && !isTellyJumpPriorityActive(player);
    }

    private boolean shouldTowerBlockedTellyJump(net.minecraft.client.player.LocalPlayer player) {
        return tower.get()
                && isTellyMode()
                && player != null
                && player.horizontalCollision
                && isPhysicalJumpDown()
                && isTellyMoving()
                && canTowerLift(player);
    }

    private boolean canTowerLift(net.minecraft.client.player.LocalPlayer player) {
        boolean modeAllowed = !towerMode.get().equalsIgnoreCase("hypixel")
                || !player.hasEffect(MobEffects.JUMP_BOOST) && !ModuleManager.getModuleState(SpeedModule.class)
                || player.hasEffect(MobEffects.SPEED);
        boolean timingAllowed = towerWhen.get().equalsIgnoreCase("always")
                || towerWhen.get().equalsIgnoreCase("standing") && !MovementUtil.isMoving()
                || towerWhen.get().equalsIgnoreCase("moving") && MovementUtil.isMoving();
        return modeAllowed && timingAllowed && hotbarStackSize > 0 && hasAroundBlock();
    }

    private boolean isTellyUpwardJumpInputActive(net.minecraft.client.player.LocalPlayer player) {
        if (!isPhysicalJumpDown())
            return false;
        if (!isTellyMode() || player == null || player.onGround())
            return true;

        return tellyJumpDownOnLastGround;
    }

    private boolean isTellyJumpPriorityActive(net.minecraft.client.player.LocalPlayer player) {
        return (isTellyGroundPhase(player) && !shouldTowerBlockedTellyJump(player)) || tellyJumpedThisTick;
    }

    private static boolean shouldAutoSneakAtEdge(ClientInput clientInput) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null) return false;
        if (down.get() && isPhysicalKeyDown(mc.options.keyShift.saveString())) return false;
        if (!player.onGround() || player.getAbilities().flying || player.isPassenger() || player.isSwimming() || player.isFallFlying())
            return false;

        Input input = clientInput != null && clientInput.keyPresses != null ? clientInput.keyPresses : Input.EMPTY;
        if (!isMovingInput(input))
            return false;

        Vec3 direction = getAutoInputDirection(input);
        if (direction.lengthSqr() <= 1.0E-6)
            return false;

        double distance = edgeCheckDistance();
        Vec3 position = player.position();
        return wouldBeCloseToFallOff(position)
                || wouldBeCloseToFallOff(position.add(direction.scale(distance)));
    }

    private static Vec3 getAutoInputDirection(Input input) {
        var player = mc.player;
        if (player == null || !isMovingInput(input)) return Vec3.ZERO;

        float movementYaw = MovementFix.shouldFixMovement() ? MovementFix.getMovementYaw() : player.getYRot();
        return MovementUtil.getHorizontalDirectionVector(MovementUtil.getMovementDirection(movementYaw, input));
    }

    private static double edgeCheckDistance() {
        var player = mc.player;
        if (player == null) return 0.45D;

        Vec3 motion = player.getDeltaMovement();
        double speed = MovementUtil.getSpeed(motion.x, motion.z);
        return Math.clamp(Math.max(speed + 0.1D, player.isSprinting() ? 0.45D : 0.4D), 0.1D, 0.6D);
    }

    private static boolean wouldBeCloseToFallOff(Vec3 position) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null) return false;

        AABB hitbox = player.getDimensions(Pose.STANDING)
                .makeBoundingBox(position)
                .inflate(-0.05D, 0.0D, -0.05D)
                .move(0.0D, player.fallDistance - player.maxUpStep(), 0.0D);
        return level.noCollision(player, hitbox);
    }

    public static void hookEdgeSafeSneakInput(ClientInput input) {
        if (input == null || mc.player == null || mc.level == null)
            return;

        if (!ModuleManager.getModuleState(Scaffold.class) || !edgeSafe.get().equalsIgnoreCase("sneak")) {
            autoSneaking = false;
            return;
        }

        boolean shouldSneak = shouldAutoSneakAtEdge(input);
        autoSneaking = shouldSneak;

        if (shouldSneak)
            setInputSneak(input, true);
        else if (down.get() && isPhysicalKeyDown(mc.options.keyShift.saveString()))
            setInputSneak(input, false);
    }

    public static void hookAutoInputFix(ClientInput input) {
        Scaffold scaffold = ModuleManager.getModule(Scaffold.class);
        if (scaffold == null || !scaffold.isFunctional())
            return;

        scaffold.handleAutoInputFix(input);
    }

    private void handleAutoInputFix(ClientInput clientInput) {
        var player = mc.player;
        var level = mc.level;
        if (clientInput == null || player == null || level == null)
            return;

        if (!edgeSafe.get().equalsIgnoreCase("auto input fix"))
            return;

        if (!player.onGround()
                || hotbarStackSize <= 0
                || player.getAbilities().flying
                || player.isPassenger()
                || player.isSwimming()
                || player.isFallFlying()
                || player.isSpectator())
            return;

        Input input = clientInput.keyPresses == null ? Input.EMPTY : clientInput.keyPresses;
        Vec3 position = player.position();
        double distance = autoInputFixDistance();
        if (!shouldApplyAutoInputFix(position, input, distance))
            return;

        InputUtil.applyInput(clientInput, stopAutoInputFixMovement(input));
    }

    private boolean shouldApplyAutoInputFix(Vec3 position, Input input, double distance) {
        if (isUnsupportedFallRisk(position))
            return true;

        if (isMovingInput(input) && isUnsupportedFallRisk(projectAutoInputFixPosition(position, input, distance)))
            return true;

        Vec3 motionPosition = projectAutoInputFixMotionPosition(position, distance);
        return !motionPosition.equals(position) && isUnsupportedFallRisk(motionPosition);
    }

    private boolean isUnsupportedFallRisk(Vec3 position) {
        return wouldBeCloseToFallOff(position) && !hasScaffoldSupportForPosition(position);
    }

    private Vec3 projectAutoInputFixPosition(Vec3 position, Input input, double distance) {
        Vec3 direction = getAutoInputDirection(input);
        if (direction.lengthSqr() <= 1.0E-6)
            return position;

        return position.add(direction.scale(distance));
    }

    private Vec3 projectAutoInputFixMotionPosition(Vec3 position, double distance) {
        var player = mc.player;
        if (player == null)
            return position;

        Vec3 motion = player.getDeltaMovement();
        double speed = MovementUtil.getSpeed(motion.x, motion.z);
        if (speed <= 1.0E-4)
            return position;

        Vec3 direction = MovementUtil.normalizeHorizontal(motion.x, motion.z);
        double motionDistance = Math.clamp(speed + 0.1D, 0.25D, distance);
        return position.add(direction.scale(motionDistance));
    }

    private static Input stopAutoInputFixMovement(Input source) {
        return new Input(
                false,
                false,
                false,
                false,
                source != null && source.jump(),
                source != null && source.shift(),
                source != null && source.sprint()
        );
    }

    private boolean hasScaffoldSupportForPosition(Vec3 position) {
        var level = mc.level;
        if (level == null)
            return false;

        BlockPos targetBlock = scaffoldTargetBlockAt(position);
        if (!isScaffoldReplaceable(targetBlock))
            return true;

        PlacementTarget target = findPlacementTarget(targetBlock);
        return target != null && isRotationReadyForPlacement(target);
    }

    private BlockPos expandedTargetBlock(BlockPos playerBlockPos, int y) {
        expandActive = false;
        BlockPos base = new BlockPos(playerBlockPos.getX(), y, playerBlockPos.getZ());
        var player = mc.player;
        float distance = expand.get();
        if (player == null || distance <= 0.001f || wasTowering || isScaffoldReplaceable(base))
            return base;
        if (down.get() && isPhysicalKeyDown(mc.options.keyShift.saveString()))
            return base;

        Vec3 motion = player.getDeltaMovement();
        Vec3 direction = new Vec3(motion.x, 0.0D, motion.z);
        if (direction.lengthSqr() <= 1.0E-4)
            return base;

        Vec3 step = direction.normalize();
        BlockPos previous = base;
        for (double travelled = 0.1D; travelled <= distance + 0.001D; travelled += 0.1D) {
            BlockPos candidate = BlockPos.containing(player.getX() + step.x * travelled, y, player.getZ() + step.z * travelled);
            if (candidate.equals(previous))
                continue;
            previous = candidate;
            if (isScaffoldReplaceable(candidate)) {
                expandActive = true;
                return candidate;
            }
        }
        return base;
    }

    private BlockPos scaffoldTargetBlockAt(Vec3 position) {
        var player = mc.player;
        double targetY = launchY != null ? launchY : player != null ? player.blockPosition().getY() : position.y;
        return new BlockPos.MutableBlockPos(Mth.floor(position.x), scaffoldTargetBlockY(targetY), Mth.floor(position.z));
    }

    private static int scaffoldTargetBlockY(double y) {
        return Mth.floor(y - 0.75D);
    }

    private static double autoInputFixDistance() {
        var player = mc.player;
        if (player == null)
            return 0.45D;

        Vec3 motion = player.getDeltaMovement();
        double speed = MovementUtil.getSpeed(motion.x, motion.z);
        return Math.clamp(Math.max(speed * 2.0D + 0.15D, player.isSprinting() ? 0.55D : 0.4D), 0.25D, 0.85D);
    }

    private static void updateAutoSneak(boolean shouldSneak) {
        if (mc.player == null) {
            autoSneaking = false;
            return;
        }

        if (shouldSneak || autoSneaking) {
            boolean physicalSneak = isPhysicalKeyDown(mc.options.keyShift.saveString());
            setSneakDown(shouldSneak || physicalSneak && !down.get());
        }

        autoSneaking = shouldSneak;
    }

    private static void setSneakDown(boolean sneaking) {
        mc.options.keyShift.setDown(sneaking);

        var player = mc.player;
        if (player == null || player.input == null)
            return;

        setInputSneak(player.input, sneaking);
    }

    private static void setInputSneak(ClientInput clientInput, boolean sneaking) {
        if (clientInput == null)
            return;

        Input input = clientInput.keyPresses == null ? Input.EMPTY : clientInput.keyPresses;
        if (input.shift() == sneaking)
            return;

        InputUtil.applyInput(clientInput, new Input(
                input.forward(),
                input.backward(),
                input.left(),
                input.right(),
                input.jump(),
                sneaking,
                input.sprint()
        ));
    }

    private static boolean isMovingInput(Input input) {
        return input != null && (input.forward() != input.backward() || input.left() != input.right());
    }

    public static boolean isScaffoldBlock(Block block) {
        if (block.defaultBlockState().isAir()) return false;

        var item = block.asItem();
        return !(block instanceof FallingBlock || block instanceof ChestBlock || block instanceof WebBlock || block instanceof CakeBlock || block instanceof CandleCakeBlock || block instanceof BrewingStandBlock || block instanceof EnderChestBlock || block instanceof ShulkerBoxBlock || block instanceof FurnaceBlock
                || block instanceof CraftingTableBlock || block instanceof CrafterBlock || block instanceof SmokerBlock || block instanceof BlastFurnaceBlock
                || block instanceof CartographyTableBlock || block instanceof AnvilBlock || block instanceof BellBlock || block instanceof BeaconBlock
                || block instanceof DragonEggBlock || block instanceof LeverBlock || block instanceof EnchantingTableBlock || block instanceof ButtonBlock
                || block instanceof GrindstoneBlock || block instanceof LoomBlock || block instanceof NoteBlock || block instanceof FenceGateBlock
                || block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof StonecutterBlock || block instanceof StandingSignBlock
                || block instanceof WallSignBlock || block instanceof CeilingHangingSignBlock || block instanceof WallHangingSignBlock || block instanceof RepeaterBlock
                || block instanceof ComparatorBlock || block instanceof DispenserBlock || block instanceof JigsawBlock || block instanceof CommandBlock
                || block instanceof StructureBlock || block instanceof HopperBlock || block instanceof BedBlock || block instanceof FenceBlock || block instanceof SlabBlock || block instanceof PressurePlateBlock || block instanceof WallBlock || block instanceof StairBlock || block instanceof LadderBlock || block instanceof ChainBlock || block instanceof CarpetBlock || block instanceof BarrelBlock || block instanceof RailBlock || block instanceof PoweredRailBlock || block instanceof DetectorRailBlock || block instanceof PistonBaseBlock || block instanceof TntBlock || block instanceof CactusBlock || block instanceof Fallable || block instanceof SoulSandBlock || item instanceof PlayerHeadItem || block instanceof HugeMushroomBlock || item == Items.TORCH || item == Items.REDSTONE || item == Items.REDSTONE_TORCH || item == Items.STRING || item == Items.TRIPWIRE_HOOK || item == Items.DECORATED_POT || item == Items.MELON_SEEDS || item == Items.WHEAT_SEEDS || item == Items.PUMPKIN_SEEDS || item == Items.BEETROOT_SEEDS || item == Items.TORCHFLOWER_SEEDS || item == Items.IRON_BARS);
    }

    public static int countUsableHotbarBlocks(Container inventory) {
        if (inventory == null) return 0;

        int stackSize = 0;
        if (inventory.getContainerSize() > OFFHAND_INVENTORY_INDEX)
            stackSize += predictedSlotCount(inventory, OFFHAND_SLOT);

        for (int i = 0; i < Math.min(9, inventory.getContainerSize()); i++)
            stackSize += predictedSlotCount(inventory, i);

        return stackSize;
    }

    public static int countUsableInventoryBlocks(Container inventory) {
        if (inventory == null) return 0;

        int stackSize = 0;
        if (inventory.getContainerSize() > OFFHAND_INVENTORY_INDEX)
            stackSize += predictedSlotCount(inventory, OFFHAND_SLOT);

        for (int i = 0; i < Math.min(36, inventory.getContainerSize()); i++)
            stackSize += predictedSlotCount(inventory, i);

        return stackSize;
    }

    private static int predictedSlotCount(Container inventory, int slot) {
        int index = slot == OFFHAND_SLOT ? OFFHAND_INVENTORY_INDEX : slot;
        if (inventory == null || index < 0 || index >= inventory.getContainerSize())
            return 0;

        var stack = inventory.getItem(index);
        if (!isUsableScaffoldStack(stack))
            return 0;

        int unconfirmed = 0;
        for (PendingPlacement placement : pendingPlacements) {
            if (placement.slot == slot && placement.overwritten)
                unconfirmed++;
        }
        return Math.max(0, stack.getCount() - unconfirmed);
    }

    private static void prunePendingPlacements() {
        long now = System.currentTimeMillis();
        pendingPlacements.removeIf(placement -> now - placement.createdMillis > PENDING_PLACEMENT_TIMEOUT_MILLIS);
    }

    private static void recordPendingPlacement(int slot) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null || player.getAbilities().instabuild)
            return;

        int sequence = ((ClientLevelAccessor) level).krs$getBlockStatePredictionHandler().currentSequence();
        pendingPlacements.addLast(new PendingPlacement(sequence, slot, System.currentTimeMillis()));
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
        if (pendingPlacements.isEmpty())
            return;

        if (event.packet instanceof ClientboundBlockChangedAckPacket ack) {
            pendingPlacements.removeIf(placement -> placement.sequence <= ack.sequence());
            return;
        }

        if (event.packet instanceof ClientboundContainerSetContentPacket contentPacket && contentPacket.containerId() == 0) {
            for (PendingPlacement placement : pendingPlacements)
                placement.overwritten = true;
            return;
        }

        Integer updatedSlot = null;
        if (event.packet instanceof ClientboundSetPlayerInventoryPacket inventoryPacket)
            updatedSlot = scaffoldSlotFromInventoryIndex(inventoryPacket.slot());
        else if (event.packet instanceof ClientboundContainerSetSlotPacket slotPacket && slotPacket.getContainerId() == 0)
            updatedSlot = scaffoldSlotFromMenuIndex(slotPacket.getSlot());

        if (updatedSlot == null)
            return;

        for (PendingPlacement placement : pendingPlacements) {
            if (placement.slot == updatedSlot)
                placement.overwritten = true;
        }
    }

    private static Integer scaffoldSlotFromInventoryIndex(int index) {
        if (index == OFFHAND_INVENTORY_INDEX)
            return OFFHAND_SLOT;
        if (index >= 0 && index < 9)
            return index;
        return null;
    }

    private static Integer scaffoldSlotFromMenuIndex(int index) {
        if (index == InventoryMenu.SHIELD_SLOT)
            return OFFHAND_SLOT;
        if (index >= InventoryMenu.USE_ROW_SLOT_START && index < InventoryMenu.USE_ROW_SLOT_END)
            return index - InventoryMenu.USE_ROW_SLOT_START;
        return null;
    }

    private static final class PendingPlacement {
        private final int sequence;
        private final int slot;
        private final long createdMillis;
        private boolean overwritten;

        private PendingPlacement(int sequence, int slot, long createdMillis) {
            this.sequence = sequence;
            this.slot = slot;
            this.createdMillis = createdMillis;
        }
    }

    private static boolean isUsableScaffoldStack(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) return false;
        return isScaffoldBlock(blockItem.getBlock());
    }

    private void countBlockItems(Container inventory) {
        prunePendingPlacements();
        hotbarStackSize = countUsableHotbarBlocks(inventory);
    }

    @Override
    public void onUpdate(UpdateEvent event) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null) return;

        if (!isFunctional()) {
            if (!waitingForAimHistory) {
                onDisable();
                waitingForAimHistory = true;
            }
            return;
        }
        if (waitingForAimHistory) {
            waitingForAimHistory = false;
            onEnable();
        }

        countBlockItems(player.getInventory());
        updateTellyClutchMode(player);
        updateTellyAfterPlaceNoHitCheckState(player);
        boolean updateTellyGroundKeepY = shouldUpdateTellyGroundKeepY(player);
        updateTellyKeepYGroundState(player);
        updateTellyJumpGroundInput(player);

        if (hotbarStackSize <= 0) {
            if (wasTowering) {
                switch (towerMode.get().toLowerCase(Locale.ROOT)) {
                    case "vanilla" -> {
                        if (hasAroundBlock())
                            MovementUtil.setVelocityY(-0.4);
                    }
                    case "hypixel" -> launchY = player.blockPosition().getY() - 1;
                }
            }
            jumpGround = 0.0;
            wasTowering = false;
            checkGround = false;
            wasTowering = false;
            if (once) {
                Client.rotationManager.stopRotation();
                TimerUtil.reset();
                BehaviorUtils.noKillAura = false;
                if (lastSlot != null) {
                    selectSlot(lastSlot);
                    PlayerUtil.INSTANCE.stopSpoof();
                    lastSlot = null;
                }
            }
            once = false;
            placedScaffoldBlock = false;
            lastPlacedScaffoldBlock = null;
            snapRotationResetPending = false;
            tellyAfterPlaceNoHitCheckActive = false;
            clearMathPlacementTarget();
            tellyStage = 0;
            tellyNormalJumpIndex = 0;
            suppressTellyNormalJumpSprint = false;
            tellyNormalJumpedThisTick = false;
            tellyJumpedThisTick = false;
            wasTellyKeepYOnGround = false;
            tellyJumpDownOnLastGround = false;
            tellyClutchMode = false;
            resetRotationHumanization();
            return;
        }

        updateTellyStage(player);

        if (lastSlot == null)
            lastSlot = player.getInventory().getSelectedSlot();

        once = true;
        boolean skipScaffoldActionThisTick = consumeSnapRotationReset();

        if (noSprint.get() && !isTellyJumpPriorityActive(player))
            player.setSprinting(false);

        boolean hypixelPlaced = false;

        if (customTimer.get())
            TimerUtil.timerSpeed = wasTowering ? towerTimerSpeed.get() : normalTimerSpeed.get();

        if (isTellyJumpPriorityActive(player) && wasTowering) {
            jumpGround = 0.0;
            wasTowering = false;
        }

        if (tower.get()
                && (!towerMode.get().equalsIgnoreCase("hypixel") || !player.hasEffect(MobEffects.JUMP_BOOST) && !ModuleManager.getModuleState(SpeedModule.class) || player.hasEffect(MobEffects.SPEED))
                && (towerWhen.get().equalsIgnoreCase("always") || towerWhen.get().equalsIgnoreCase("standing") && !MovementUtil.isMoving() || towerWhen.get().equalsIgnoreCase("moving") && MovementUtil.isMoving())) {
            if (isTowerJumpInputActive(player)) {
                if (player.onGround() || !towerOnceAfter.get() && !towerMode.get().equalsIgnoreCase("hypixel"))
                    wasTowering = true;
                if (hasAroundBlock() && wasTowering) {
                    if (towerWhen.get().equalsIgnoreCase("always") && !MovementUtil.isMoving() || towerWhen.get().equalsIgnoreCase("standing"))
                        MovementUtil.stopMoving();
                    if (towerCenter.get() && !MovementUtil.isMoving()) {
                        Vec3 center = Vec3.atCenterOf(player.blockPosition());
                        player.setPos(center.x, player.getY(), center.z);
                    }
                    switch (towerMode.get().toLowerCase(Locale.ROOT)) {
                        case "vanilla" -> {
                            if (MovementUtil.isMoving() && towerSpeed.get() >= 0.6)
                                MovementUtil.setVelocityY(0.5);
                            else MovementUtil.setVelocityY(towerSpeed.get().doubleValue());
                        }
                        case "ncp" -> {
                            if (player.onGround()) {
                                jumpGround = player.getY();
                                MovementUtil.setVelocityY(0.42);
                            }
                            if (player.getY() > jumpGround + 0.79f) {
                                player.setPos(player.getX(), Mth.floor(player.getY()), player.getZ());
                                MovementUtil.setVelocityY(0.42);
                                jumpGround = player.getY();
                            }
                        }
                        case "hypixel" -> {
                            if (MovementUtil.isMoving()) {
                                if (player.onGround())
                                    checkGround = true;
                                if (checkGround) {
                                    if (MovementUtil.fallTicks >= 18) {
                                        wasTowering = false;
                                        hypixelPlaced = true;
                                    } else {
                                        switch (MovementUtil.fallTicks % 3) {
                                            case 0 -> {
                                                var speedEffect = player.getEffect(MobEffects.SPEED);
                                                if (speedEffect != null)
                                                    MovementUtil.strafe(0.22f + ((speedEffect.getAmplifier() + 1) * (speedEffect.getAmplifier() == 0 ? 0.036f : 0.042f)));
                                                else MovementUtil.strafe(0.22f);
                                                MovementUtil.setVelocityY(0.42);
                                            }
                                            case 1 -> MovementUtil.setVelocityY(0.33);
                                            case 2 -> MovementUtil.setVelocityY((player.blockPosition().getY() + 1.0) - player.getY());
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (wasTowering) {
                    switch (towerMode.get().toLowerCase(Locale.ROOT)) {
                        case "vanilla" -> {
                            if (hasAroundBlock())
                                MovementUtil.setVelocityY(-0.4);
                        }
                        case "hypixel" -> launchY = player.blockPosition().getY() - 1;
                    }
                }
            } else if (wasTowering) {
                switch (towerMode.get().toLowerCase(Locale.ROOT)) {
                    case "vanilla" -> {
                        if (hasAroundBlock())
                            MovementUtil.setVelocityY(-0.4);
                    }
                    case "hypixel" -> launchY = player.blockPosition().getY() - 1;
                }
                jumpGround = 0.0;
                wasTowering = false;
            }
        } else if (wasTowering) {
            switch (towerMode.get().toLowerCase(Locale.ROOT)) {
                case "vanilla" -> {
                    if (hasAroundBlock())
                        MovementUtil.setVelocityY(-0.4);
                }
                case "hypixel" -> launchY = player.blockPosition().getY() - 1;
            }
            jumpGround = 0.0;
            wasTowering = false;
        }

        if (updateTellyGroundKeepY) {
            launchY = player.blockPosition().getY();
        } else if (!shouldFreezeTellyKeepY(player)) {
            if (keepY.get()) {
                if (keepYOnlySpeed.get()) {
                    if ((!ModuleManager.getModuleState(SpeedModule.class) || isTellyUpwardJumpInputActive(player))
                            && (wasTowering || MovementUtil.fallTicks >= 4))
                        launchY = player.blockPosition().getY();
                }
            } else if (wasTowering || MovementUtil.fallTicks >= 4) launchY = player.blockPosition().getY();
        }

        if (launchY == null)
            launchY = player.blockPosition().getY();

        if (player.distanceToSqr(player.getX(), launchY, player.getZ()) > 15)
            launchY = player.blockPosition().getY();

        if (down.get() && isPhysicalKeyDown(mc.options.keyShift.saveString()) && !wasTowering)
            launchY = player.blockPosition().getY() - 1;

        BlockPos playerBlockPos = player.blockPosition();
        BlockPos targetBlock = expandedTargetBlock(playerBlockPos, scaffoldTargetBlockY(launchY));

        BehaviorUtils.noKillAura = true;

        boolean targetBlockReplaceable = isScaffoldReplaceable(targetBlock);
        PlacementTarget placementTarget = targetBlockReplaceable ? findPlacementTarget(targetBlock) : null;
        PlacementTarget preRotationTarget = !skipScaffoldActionThisTick && !isSnapRotationActive() && placementTarget == null ? findPreRotationTarget(targetBlock) : null;
        if (!skipScaffoldActionThisTick) {
            faceScaffoldRotation(targetBlock, placementTarget, preRotationTarget, targetBlockReplaceable);

            if (targetBlockReplaceable && rotationMode.get().equalsIgnoreCase("math")) {
                PlacementTarget rotationTarget = findRotationPriorityPlacementTarget(targetBlock);
                placementTarget = selectAdaptiveMathSearchTarget(targetBlock, placementTarget, rotationTarget);
                lockedMathPlacementTarget = placementTarget;
            }
        }

        PlayerUtil.INSTANCE.doSpoof(lastSlot);

        if (skipScaffoldActionThisTick)
            return;

        if (isTellyGroundPhase())
            return;

        if (!targetBlockReplaceable || placementTarget == null || !isRotationReadyForPlacement(placementTarget))
            return;

        if (!hypixelPlaced) {
            placeBlock(placementTarget);
        }
    }

    private void placeBlock(PlacementTarget target) {
        var player = mc.player;
        if (player == null) return;
        Integer slot = findBlockSlot(player.getInventory());
        if (slot == null) return;

        selectSlot(slot);
        tryPlaceBlock(target, slot);
    }

    private PlacementTarget findPlacementTarget(BlockPos pos) {
        if (usesRayTracePlacementSearch())
            return findRayTracePlacementTarget(pos);

        clearMathPlacementTarget();
        for (boolean restricted : SEARCH_PASSES) {
            for (BlockPos candidate : buildScaffoldCandidates(pos, restricted)) {
                PlacementTarget target = findPlacementTargetForCandidate(pos, candidate, scaffoldSearchDistance(pos, candidate));
                if (target != null)
                    return target;
            }
        }

        return null;
    }

    private PlacementTarget findRayTracePlacementTarget(BlockPos pos) {
        PlacementTarget rotationTarget = findRotationPriorityPlacementTarget(pos);
        PlacementTarget lockedTarget = reusableMathPlacementTarget(pos);
        PlacementTarget nearestTarget = null;
        double bestScore = Double.MAX_VALUE;

        for (boolean restricted : SEARCH_PASSES) {
            for (BlockPos candidate : buildScaffoldCandidates(pos, restricted)) {
                int searchDistance = scaffoldSearchDistance(pos, candidate);
                if (nearestTarget != null && searchDistance > nearestTarget.searchDistance())
                    break;

                PlacementTarget target = findRayTracePlacementTargetForCandidate(pos, candidate, searchDistance);
                if (target == null)
                    continue;

                double score = placementTargetScore(pos, target);
                if (score < bestScore) {
                    nearestTarget = target;
                    bestScore = score;
                }
            }
            if (nearestTarget != null)
                break;
        }

        PlacementTarget positionTarget = selectMathPositionTarget(pos, lockedTarget, nearestTarget);
        PlacementTarget selectedTarget = selectAdaptiveMathSearchTarget(pos, positionTarget, rotationTarget);
        lockedMathPlacementTarget = selectedTarget;
        return selectedTarget;
    }

    private PlacementTarget findRotationPriorityPlacementTarget(BlockPos searchOrigin) {
        var level = mc.level;
        var player = mc.player;
        if (searchOrigin == null || level == null || player == null || !rotationMode.get().equalsIgnoreCase("math"))
            return null;

        BlockHitResult hit = Client.rotationManager.rayTraceBlocks(
                Client.rotationManager.getRotationYaw(),
                Client.rotationManager.getRotationPitch(),
                placementReach()
        );
        if (hit.getType() != HitResult.Type.BLOCK)
            return null;

        BlockPos neighbour = hit.getBlockPos();
        Direction sideToClick = hit.getDirection();
        BlockPos placementPos = neighbour.relative(sideToClick);
        if (placementPos.getY() != searchOrigin.getY())
            return null;

        int searchDistance = scaffoldSearchDistance(searchOrigin, placementPos);
        if (searchDistance > currentSearchRange()
                || !isScaffoldReplaceable(placementPos)
                || !isPlacementPositionClearForPlayer(placementPos)
                || !isScaffoldSupport(level.getBlockState(neighbour)))
            return null;

        Vec3 hitPos = hit.getLocation();
        if (player.getEyePosition().distanceToSqr(hitPos) > placementReachSqr() + 1.0E-4D)
            return null;

        return new PlacementTarget(placementPos, neighbour, hitPos, sideToClick, searchDistance);
    }

    private PlacementTarget reusableMathPlacementTarget(BlockPos currentTargetBlock) {
        PlacementTarget target = lockedMathPlacementTarget;
        var level = mc.level;
        var player = mc.player;
        if (target == null || currentTargetBlock == null || level == null || player == null)
            return null;
        if (!rotationMode.get().equalsIgnoreCase("math"))
            return null;
        if (target.pos().getY() != currentTargetBlock.getY())
            return null;

        int searchDistance = scaffoldSearchDistance(currentTargetBlock, target.pos());
        if (searchDistance > currentSearchRange())
            return null;
        if (!isScaffoldReplaceable(target.pos()))
            return null;

        var neighbourState = level.getBlockState(target.neighbour());
        if (!isScaffoldSupport(neighbourState))
            return null;
        if (player.getEyePosition().distanceToSqr(target.hitPos()) > placementReachSqr() + 1.0E-4D)
            return null;

        PlacementTarget updatedTarget = target.searchDistance() == searchDistance
                ? target
                : new PlacementTarget(target.pos(), target.neighbour(), target.hitPos(), target.side(), searchDistance);
        return isIdealPlacementHitReachable(updatedTarget) ? updatedTarget : null;
    }

    private PlacementTarget selectMathPositionTarget(BlockPos currentTargetBlock, PlacementTarget lockedTarget, PlacementTarget bestTarget) {
        if (lockedTarget == null)
            return bestTarget;
        if (bestTarget == null)
            return lockedTarget;
        if (samePlacementTarget(lockedTarget, bestTarget))
            return preferMovementAlignedTarget(lockedTarget, bestTarget);

        if (lockedTarget.searchDistance() != bestTarget.searchDistance())
            return bestTarget.searchDistance() < lockedTarget.searchDistance() ? bestTarget : lockedTarget;

        boolean lockedReady = currentPlacementHit(lockedTarget) != null;
        boolean bestReady = currentPlacementHit(bestTarget) != null;
        if (lockedReady && !bestReady)
            return lockedTarget;
        if (!lockedReady && bestReady)
            return bestTarget;

        double lockedScore = placementTargetScore(currentTargetBlock, lockedTarget);
        double bestScore = placementTargetScore(currentTargetBlock, bestTarget);
        return bestScore + 10.0D < lockedScore ? bestTarget : lockedTarget;
    }

    private PlacementTarget selectAdaptiveMathSearchTarget(BlockPos searchOrigin, PlacementTarget positionTarget, PlacementTarget rotationTarget) {
        if (positionTarget == null)
            return rotationTarget;
        if (rotationTarget == null)
            return positionTarget;
        if (samePlacementTarget(positionTarget, rotationTarget))
            return preferMovementAlignedTarget(rotationTarget, positionTarget);

        int distanceGap = rotationTarget.searchDistance() - positionTarget.searchDistance();
        if (distanceGap <= 0)
            return rotationTarget;

        if (!isStablePlacementHit(rotationTarget.hitPos(), rotationTarget.neighbour(), rotationTarget.side()))
            return positionTarget;

        double positionRotationTicks = placementRotationTicks(positionTarget);
        double rotationTargetTicks = placementRotationTicks(rotationTarget);
        double preRotationTicks = availablePreRotationTicks(searchOrigin, positionTarget);
        double rotationTimeSaving = Math.max(0.0D, positionRotationTicks - preRotationTicks)
                - rotationTargetTicks;

        double requiredRotationSavingTicks = MATH_SEARCH_BASE_ROTATION_SAVING_TICKS
                + distanceGap * MATH_SEARCH_DISTANCE_SAVING_TICKS
                + distanceGap * distanceGap * MATH_SEARCH_DISTANCE_SQUARED_SAVING_TICKS;

        if (positionTarget.searchDistance() == 0)
            requiredRotationSavingTicks += MATH_SEARCH_ORIGIN_PRIORITY_TICKS;

        requiredRotationSavingTicks += mathSearchPathPenaltyTicks(searchOrigin, rotationTarget.pos(), distanceGap);

        double playerDistanceLoss = horizontalDistanceToBlock(rotationTarget.pos())
                - horizontalDistanceToBlock(positionTarget.pos());
        if (playerDistanceLoss > 0.0D)
            requiredRotationSavingTicks += playerDistanceLoss * MATH_SEARCH_PLAYER_DISTANCE_WEIGHT_TICKS;

        var player = mc.player;
        if (player != null && !player.onGround() && player.getDeltaMovement().y < 0.0D)
            requiredRotationSavingTicks += distanceGap * MATH_SEARCH_PATH_WEIGHT_TICKS;

        return rotationTimeSaving >= requiredRotationSavingTicks ? rotationTarget : positionTarget;
    }

    private PlacementTarget preferMovementAlignedTarget(PlacementTarget currentTarget, PlacementTarget candidateTarget) {
        Float movementYaw = movementFixMathInputYaw();
        if (movementYaw == null)
            return currentTarget;

        float currentYaw = rotationsToHitPos(currentTarget.hitPos())[0];
        float candidateYaw = rotationsToHitPos(candidateTarget.hitPos())[0];
        double currentScore = mathMovementAlignmentError(currentYaw, movementYaw) * MATH_MOVEMENT_ALIGNMENT_WEIGHT
                + mathMovementTransitionScore(Client.rotationManager.getRotationYaw(), currentYaw, movementYaw);
        double candidateScore = mathMovementAlignmentError(candidateYaw, movementYaw) * MATH_MOVEMENT_ALIGNMENT_WEIGHT
                + mathMovementTransitionScore(Client.rotationManager.getRotationYaw(), candidateYaw, movementYaw);
        return candidateScore + MATH_MOVEMENT_ALIGNMENT_EPSILON < currentScore ? candidateTarget : currentTarget;
    }

    private double mathSearchPathPenaltyTicks(BlockPos origin, BlockPos candidate, int distanceGap) {
        if (origin == null || candidate == null || distanceGap <= 0)
            return 0.0D;

        Vec3 direction = getPreRotationDirection();
        double directionLength = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        if (directionLength <= 1.0E-6D)
            return distanceGap * MATH_SEARCH_PATH_WEIGHT_TICKS;

        double offsetX = candidate.getX() - origin.getX();
        double offsetZ = candidate.getZ() - origin.getZ();
        double offsetLength = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);
        if (offsetLength <= 1.0E-6D)
            return 0.0D;

        double alignment = (offsetX * direction.x + offsetZ * direction.z) / (offsetLength * directionLength);
        return (1.0D - Math.clamp(alignment, -1.0D, 1.0D))
                * distanceGap
                * MATH_SEARCH_PATH_WEIGHT_TICKS;
    }

    private double placementRotationTicks(PlacementTarget target) {
        float[] rotations = rotationsToHitPos(target.hitPos());
        float yawDiff = Math.abs(Mth.wrapDegrees(rotations[0] - Client.rotationManager.getRotationYaw()));
        float pitchDiff = Math.abs(rotations[1] - Client.rotationManager.getRotationPitch());
        double yawTicks = rotationTicks(yawDiff, expectedMathYawSpeed());
        double pitchTicks = rotationTicks(pitchDiff, expectedMathPitchSpeed());
        double movementAlignmentTicks = mathMovementAlignmentScore(rotations[0])
                / Math.max(1.0D, expectedMathYawSpeed());
        return Math.max(yawTicks, pitchTicks) + movementAlignmentTicks;
    }

    private double availablePreRotationTicks(BlockPos searchOrigin, PlacementTarget target) {
        if (!usesMathPreRotation() || searchOrigin == null || target == null || target.pos().equals(searchOrigin))
            return 0.0D;

        var player = mc.player;
        if (player == null)
            return 0.0D;

        double horizontalSpeed = MovementUtil.getSpeed(
                player.getDeltaMovement().x,
                player.getDeltaMovement().z
        );
        if (horizontalSpeed <= 1.0E-4D)
            return 0.0D;

        Vec3 direction = getPreRotationDirection();
        double directionLength = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        double offsetX = target.pos().getX() - searchOrigin.getX();
        double offsetZ = target.pos().getZ() - searchOrigin.getZ();
        double offsetLength = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);
        if (directionLength <= 1.0E-6D || offsetLength <= 1.0E-6D)
            return 0.0D;

        double alignment = (offsetX * direction.x + offsetZ * direction.z) / (offsetLength * directionLength);
        if (alignment <= 0.0D)
            return 0.0D;

        double leadDistance = mathPreRotationLeadDistance(horizontalSpeed);
        return Math.clamp(leadDistance / horizontalSpeed, 0.0D, 8.0D)
                * Math.clamp(alignment, 0.0D, 1.0D);
    }

    private static double rotationTicks(float angleDifference, double degreesPerTick) {
        if (angleDifference <= 1.0E-3F)
            return 0.0D;
        if (degreesPerTick <= 1.0E-3D)
            return Double.POSITIVE_INFINITY;
        return angleDifference / degreesPerTick;
    }

    private static double expectedMathYawSpeed() {
        double min = lowestRotationSpeed();
        double max = highestRotationSpeed();
        return (min + max) * 0.5D;
    }

    private static double expectedMathPitchSpeed() {
        double min = lowestRotationSpeed();
        double max = highestRotationSpeed();
        double safeMax = Math.min(max, MATH_MAX_PITCH_SPEED);
        if (safeMax <= 0.0D)
            return 0.0D;

        double safeMin = min > MATH_MAX_PITCH_SPEED
                ? Math.min(12.0D, safeMax)
                : Math.min(min, safeMax);
        safeMin = Math.max(Math.min(1.0D, safeMax), safeMin);
        return (safeMin + safeMax) * 0.5D;
    }

    private static double horizontalDistanceToBlock(BlockPos pos) {
        var player = mc.player;
        if (player == null || pos == null)
            return 0.0D;

        double xDistance = Math.max(Math.max(pos.getX() - player.getX(), player.getX() - (pos.getX() + 1.0D)), 0.0D);
        double zDistance = Math.max(Math.max(pos.getZ() - player.getZ(), player.getZ() - (pos.getZ() + 1.0D)), 0.0D);
        return Math.sqrt(xDistance * xDistance + zDistance * zDistance);
    }

    private boolean isIdealPlacementHitReachable(PlacementTarget target) {
        float[] rotations = rotationsToHitPos(target.hitPos());
        BlockHitResult hit = Client.rotationManager.rayTraceBlocks(rotations[0], rotations[1], placementReach());
        return isMatchingPlacementHit(hit, target);
    }

    private boolean shouldConserveMathTellyBlocks() {
        return rotationMode.get().equalsIgnoreCase("math")
                && isTellyMode()
                && !shouldUseNormalScaffoldForTelly(mc.player)
                && !isDownScaffoldActive();
    }

    private double mathTellyConservationScore(BlockPos origin, PlacementTarget target) {
        if (!shouldConserveMathTellyBlocks() || origin == null || target == null || target.pos().equals(origin))
            return 0.0D;

        double alignment = mathTellyFallbackAlignment(origin, target.pos());
        double directionPenalty = (1.0D - Math.clamp(alignment, -1.0D, 1.0D)) * 8.0D;
        return target.searchDistance() * 3.0D + directionPenalty;
    }

    private double mathTellyFallbackAlignment(BlockPos origin, BlockPos candidate) {
        Vec3 direction = getPreRotationDirection();
        double directionLength = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        if (directionLength <= 1.0E-6D)
            return -1.0D;

        double offsetX = candidate.getX() - origin.getX();
        double offsetZ = candidate.getZ() - origin.getZ();
        double offsetLength = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);
        if (offsetLength <= 1.0E-6D)
            return 1.0D;

        return (offsetX * direction.x + offsetZ * direction.z) / (offsetLength * directionLength);
    }

    private static boolean samePlacementTarget(PlacementTarget first, PlacementTarget second) {
        return first != null
                && second != null
                && first.pos().equals(second.pos())
                && first.neighbour().equals(second.neighbour())
                && first.side() == second.side();
    }

    private void clearMathPlacementTarget() {
        lockedMathPlacementTarget = null;
        humanizedMathAimTarget = null;
        humanizedMathAimPos = null;
        humanizedMathAimRefreshTick = Integer.MIN_VALUE;
    }

    private List<BlockPos> buildScaffoldCandidates(BlockPos pos, boolean restricted) {
        scaffoldCandidates.clear();
        scaffoldCandidateSet.clear();
        addScaffoldCandidate(pos);

        int range = currentSearchRange();
        float searchYaw = scaffoldSearchYaw();
        Direction[] searchDirections = orderedHorizontalDirections(searchYaw);
        if (range >= 1) {
            for (Direction side : searchDirections)
                addScaffoldCandidate(pos.relative(side));
        }

        if (range >= 2) {
            for (Direction side : searchDirections) {
                for (Direction side2 : searchDirections) {
                    if (side2 == side.getOpposite()) continue;
                    addScaffoldCandidate(pos.relative(side).relative(side2));
                }
            }
        }

        if (range > 2) {
            for (int distance = 3; distance <= range; distance++)
                addScaffoldCandidatesAtDistance(pos, distance, searchYaw);
        }

        if (restricted) {
            BlockPos anchor = usableLastPlacedScaffoldBlock(pos);
            scaffoldCandidates.removeIf(candidate -> !isUsefulSearchCandidate(pos, candidate, anchor, searchYaw));
        }
        return scaffoldCandidates;
    }

    private static boolean isUsefulSearchCandidate(BlockPos origin, BlockPos candidate, BlockPos anchor, float searchYaw) {
        if (candidate.equals(origin))
            return true;

        if (anchor != null && !anchor.equals(origin)) {
            int bridgeDistance = scaffoldSearchDistance(anchor, origin);
            return scaffoldSearchDistance(anchor, candidate) + scaffoldSearchDistance(candidate, origin) == bridgeDistance;
        }

        return scaffoldCandidateYawDistance(origin, candidate, searchYaw) <= 90.0F;
    }

    private void addScaffoldCandidatesAtDistance(BlockPos pos, int distance, float searchYaw) {
        scaffoldDistanceCandidates.clear();

        for (int x = -distance; x <= distance; x++) {
            for (int z = -distance; z <= distance; z++) {
                if (Math.abs(x) + Math.abs(z) != distance) continue;
                scaffoldDistanceCandidates.add(pos.offset(x, 0, z));
            }
        }

        scaffoldDistanceCandidates.sort((first, second) -> compareScaffoldCandidateDirection(pos, first, second, searchYaw));

        for (BlockPos candidate : scaffoldDistanceCandidates)
            addScaffoldCandidate(candidate);
    }

    private Direction[] orderedHorizontalDirections(float searchYaw) {
        Direction[] horizontalDirections = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        System.arraycopy(horizontalDirections, 0, orderedHorizontalDirections, 0, horizontalDirections.length);

        for (int i = 1; i < orderedHorizontalDirections.length; i++) {
            Direction direction = orderedHorizontalDirections[i];
            float directionScore = horizontalDirectionYawDistance(direction, searchYaw);
            int j = i - 1;

            while (j >= 0 && horizontalDirectionYawDistance(orderedHorizontalDirections[j], searchYaw) > directionScore) {
                orderedHorizontalDirections[j + 1] = orderedHorizontalDirections[j];
                j--;
            }

            orderedHorizontalDirections[j + 1] = direction;
        }

        return orderedHorizontalDirections;
    }

    private Direction[] orderedPlaceDirections(BlockPos searchOrigin, BlockPos candidate) {
        Direction preferredBridgeDirection = lastPlacedBridgeSupportDirection(searchOrigin, candidate);
        Direction[] horizontalDirections = orderedHorizontalDirections(scaffoldSearchYaw());
        int index = 0;

        if (preferredBridgeDirection != null)
            orderedPlaceDirections[index++] = preferredBridgeDirection;

        for (Direction direction : horizontalDirections) {
            if (direction == preferredBridgeDirection)
                continue;
            orderedPlaceDirections[index++] = direction;
        }

        orderedPlaceDirections[index++] = Direction.DOWN;
        orderedPlaceDirections[index] = Direction.UP;

        return orderedPlaceDirections;
    }

    private float scaffoldSearchYaw() {
        Float inputYaw = rotationMode.get().equalsIgnoreCase("math") && !isTellyMode()
                ? scaffoldInputDirection()
                : null;
        float movementYaw = inputYaw != null ? inputYaw : MovementUtil.getMotionDirection();
        return normalizeYaw(movementYaw + 180.0F);
    }

    private static float normalizeYaw(float yaw) {
        return (yaw % 360.0F + 360.0F) % 360.0F;
    }

    private static int compareScaffoldCandidateDirection(BlockPos origin, BlockPos first, BlockPos second, float searchYaw) {
        int yawCompare = Float.compare(scaffoldCandidateYawDistance(origin, first, searchYaw), scaffoldCandidateYawDistance(origin, second, searchYaw));
        if (yawCompare != 0)
            return yawCompare;

        int xCompare = Integer.compare(Math.abs(first.getX() - origin.getX()), Math.abs(second.getX() - origin.getX()));
        if (xCompare != 0)
            return xCompare;

        return Integer.compare(Math.abs(first.getZ() - origin.getZ()), Math.abs(second.getZ() - origin.getZ()));
    }

    private static float scaffoldCandidateYawDistance(BlockPos origin, BlockPos candidate, float searchYaw) {
        int x = candidate.getX() - origin.getX();
        int z = candidate.getZ() - origin.getZ();
        if (x == 0 && z == 0)
            return 0.0F;

        float yaw = blockOffsetYaw(x, z);
        return Math.abs(Mth.wrapDegrees(yaw - searchYaw));
    }

    private static float blockOffsetYaw(int x, int z) {
        return (float) ((Math.toDegrees(Math.atan2(-x, z)) + 360.0D) % 360.0D);
    }

    private Direction lastPlacedBridgeSupportDirection(BlockPos searchOrigin, BlockPos candidate) {
        BlockPos lastPlaced = usableLastPlacedScaffoldBlock(searchOrigin);
        if (lastPlaced == null || candidate == null || lastPlaced.getY() != candidate.getY())
            return null;

        return horizontalDirectionBetween(candidate, lastPlaced);
    }

    private double lastPlacedBridgePlacementScore(BlockPos searchOrigin, BlockPos candidate, BlockPos neighbour) {
        BlockPos lastPlaced = usableLastPlacedScaffoldBlock(searchOrigin);
        if (lastPlaced == null || candidate == null || neighbour == null)
            return 0.0D;

        double score = lastPlacedBridgePathPenalty(searchOrigin, candidate, lastPlaced);
        if (neighbour.equals(lastPlaced))
            score -= 1.0D;

        return score;
    }

    private double lastPlacedBridgePathPenalty(BlockPos origin, BlockPos candidate, BlockPos lastPlaced) {
        int bridgeDistance = scaffoldSearchDistance(lastPlaced, origin);
        if (bridgeDistance <= 1)
            return 0.0D;

        int distanceFromLastPlaced = scaffoldSearchDistance(lastPlaced, candidate);
        int detour = scaffoldSearchDistance(lastPlaced, candidate) + scaffoldSearchDistance(candidate, origin) - bridgeDistance;
        return (Math.max(0, distanceFromLastPlaced - 1) + Math.max(0, detour)) * 0.25D;
    }

    private BlockPos usableLastPlacedScaffoldBlock(BlockPos origin) {
        var level = mc.level;
        if (origin == null || lastPlacedScaffoldBlock == null || level == null)
            return null;
        if (lastPlacedScaffoldBlock.getY() != origin.getY())
            return null;
        if (scaffoldSearchDistance(origin, lastPlacedScaffoldBlock) > currentSearchRange() + 1)
            return null;

        return isScaffoldSupport(level.getBlockState(lastPlacedScaffoldBlock)) ? lastPlacedScaffoldBlock : null;
    }

    private static Direction horizontalDirectionBetween(BlockPos from, BlockPos to) {
        if (from == null || to == null || from.getY() != to.getY())
            return null;

        int x = to.getX() - from.getX();
        int z = to.getZ() - from.getZ();
        if (Math.abs(x) + Math.abs(z) != 1)
            return null;

        if (x > 0) return Direction.EAST;
        if (x < 0) return Direction.WEST;
        if (z > 0) return Direction.SOUTH;
        return Direction.NORTH;
    }

    private static float horizontalDirectionYawDistance(Direction direction, float searchYaw) {
        return Math.abs(Mth.wrapDegrees(horizontalDirectionYaw(direction) - searchYaw));
    }

    private static float horizontalDirectionYaw(Direction direction) {
        return switch (direction) {
            case SOUTH -> 0.0F;
            case WEST -> 90.0F;
            case NORTH -> 180.0F;
            case EAST -> 270.0F;
            default -> 0.0F;
        };
    }

    private void addScaffoldCandidate(BlockPos pos) {
        if (scaffoldCandidateSet.add(pos))
            scaffoldCandidates.add(pos);
    }

    private int currentSearchRange() {
        if (down.get() && isPhysicalKeyDown(mc.options.keyShift.saveString()))
            return 1;
        if (isPhysicalKeyDown(mc.options.keyJump.saveString()) && !MovementUtil.hasXZMotion() && MovementUtil.isBlockBelow())
            return 0;
        return searchRange.get();
    }

    private static int scaffoldSearchDistance(BlockPos origin, BlockPos candidate) {
        return Math.abs(candidate.getX() - origin.getX()) + Math.abs(candidate.getZ() - origin.getZ());
    }

    private static boolean isScaffoldReplaceable(BlockPos pos) {
        var level = mc.level;
        return level != null && isScaffoldReplaceable(level.getBlockState(pos));
    }

    private static boolean isScaffoldReplaceable(BlockState state) {
        if (state.getBlock() instanceof SnowLayerBlock)
            return state.getValue(SnowLayerBlock.LAYERS) == 1;
        return state.canBeReplaced();
    }

    private static boolean isScaffoldSupport(BlockState state) {
        return !state.isAir() && !state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    private PlacementTarget findPlacementTargetForCandidate(BlockPos searchOrigin, BlockPos pos, int searchDistance) {
        var level = mc.level;
        var player = mc.player;
        if (level == null || player == null) return null;

        if (!isScaffoldReplaceable(pos)) return null;
        if (!isPlacementPositionClearForPlayer(pos)) return null;

        Vec3 eyesPos = player.getEyePosition();
        Vec3 targetCenter = Vec3.atCenterOf(pos);

        for (Direction side : orderedPlaceDirections(searchOrigin, pos)) {
            BlockPos neighbour = pos.relative(side);
            Direction sideToClick = side.getOpposite();
            var neighbourState = level.getBlockState(neighbour);

            if (!isScaffoldSupport(neighbourState)) continue;

            Vec3 neighbourCenter = Vec3.atCenterOf(neighbour);

            if (!expandActive && !isDownwardsPlacementSupport(side) && eyesPos.distanceToSqr(targetCenter) >= eyesPos.distanceToSqr(neighbourCenter))
                continue;

            Vec3 hitPos = neighbourCenter.add(
                    sideToClick.getStepX() * 0.5,
                    sideToClick.getStepY() * 0.5,
                    sideToClick.getStepZ() * 0.5
            );

            PlacementTarget target = new PlacementTarget(pos, neighbour, hitPos, sideToClick, searchDistance);
            if (shouldSkipBackwardsPlacementTarget(target))
                continue;

            boolean centerInReach = eyesPos.distanceToSqr(hitPos) <= placementReachSqr();
            if (isNoHitCheckActive(target) || isRotationTargetHitCheckMode(target)) {
                if (centerInReach)
                    return target;
                continue;
            }

            PlacementHit rayTraceHit = findRayTraceablePlacementHit(neighbour, sideToClick);
            if (rayTraceHit != null)
                return new PlacementTarget(pos, neighbour, rayTraceHit.hitPos(), sideToClick, searchDistance);
        }

        return null;
    }

    private PlacementTarget findRayTracePlacementTargetForCandidate(BlockPos searchOrigin, BlockPos pos, int searchDistance) {
        var level = mc.level;
        var player = mc.player;
        if (level == null || player == null) return null;

        if (!isScaffoldReplaceable(pos)) return null;
        if (!isPlacementPositionClearForPlayer(pos)) return null;

        Vec3 eyesPos = player.getEyePosition();
        Vec3 targetCenter = Vec3.atCenterOf(pos);
        PlacementTarget bestTarget = null;
        double bestScore = Double.MAX_VALUE;

        for (Direction side : orderedPlaceDirections(searchOrigin, pos)) {
            BlockPos neighbour = pos.relative(side);
            Direction sideToClick = side.getOpposite();
            var neighbourState = level.getBlockState(neighbour);

            if (!isScaffoldSupport(neighbourState)) continue;

            Vec3 neighbourCenter = Vec3.atCenterOf(neighbour);
            if (expandActive) {
                Vec3 faceCenter = neighbourCenter.add(sideToClick.getStepX() * 0.5, sideToClick.getStepY() * 0.5, sideToClick.getStepZ() * 0.5);
                if (eyesPos.distanceToSqr(faceCenter) <= placementReachSqr())
                    return new PlacementTarget(pos, neighbour, faceCenter, sideToClick, searchDistance);
                continue;
            }
            PlacementHit rayTraceHit = findRayTraceablePlacementHit(neighbour, sideToClick);
            if (rayTraceHit == null)
                continue;

            double score = rayTraceHit.rotationScore()
                    + rayTraceHit.distanceSqr() * 0.01D
                    + Math.abs(eyesPos.distanceToSqr(targetCenter) - eyesPos.distanceToSqr(neighbourCenter)) * 0.001D
                    + placementSideScore(sideToClick)
                    + lastPlacedBridgePlacementScore(searchOrigin, pos, neighbour);
            if (score < bestScore) {
                bestTarget = new PlacementTarget(pos, neighbour, rayTraceHit.hitPos(), sideToClick, searchDistance);
                bestScore = score;
            }
        }

        return bestTarget;
    }

    private PlacementHit findRayTraceablePlacementHit(BlockPos neighbour, Direction sideToClick) {
        var player = mc.player;
        if (player == null || neighbour == null || sideToClick == null)
            return null;

        Vec3 eyesPos = player.getEyePosition();
        Vec3 faceCenter = placementFaceCenter(neighbour, sideToClick);
        double reach = placementReach();
        double reachSqr = reach * reach;
        float currentYaw = Client.rotationManager.getRotationYaw();
        float currentPitch = Client.rotationManager.getRotationPitch();
        float[] centerRotations = rotationsToHitPos(faceCenter);
        BlockHitResult currentHit = Client.rotationManager.rayTraceBlocks(currentYaw, currentPitch, reach);
        PlacementHit currentPlacementHit = null;
        Vec3 bestHitPos = null;
        double bestDistanceSqr = 0.0D;
        double bestScore = Double.MAX_VALUE;
        if (isMatchingPlacementHit(currentHit, neighbour, sideToClick)) {
            Vec3 hitPos = currentHit.getLocation();
            currentPlacementHit = new PlacementHit(hitPos, 0.0D, eyesPos.distanceToSqr(hitPos));
            if (isStablePlacementHit(hitPos, neighbour, sideToClick)) {
                bestHitPos = hitPos;
                bestDistanceSqr = currentPlacementHit.distanceSqr();
                bestScore = smartPlacementHitScore(
                        hitPos,
                        new float[]{currentYaw, currentPitch},
                        currentYaw,
                        currentPitch,
                        eyesPos,
                        faceCenter,
                        sideToClick,
                        true
                );
            }
        }

        PlacementHit movementAlignedHit = findMovementAlignedPlacementHit(
                neighbour,
                sideToClick,
                eyesPos,
                faceCenter,
                reach,
                currentYaw,
                currentPitch,
                currentPlacementHit != null
        );
        if (movementAlignedHit != null && movementAlignedHit.rotationScore() < bestScore) {
            bestHitPos = movementAlignedHit.hitPos();
            bestDistanceSqr = movementAlignedHit.distanceSqr();
            bestScore = movementAlignedHit.rotationScore();
        }

        BlockHitResult centerHit = Client.rotationManager.rayTraceBlocks(centerRotations[0], centerRotations[1], reach);
        if (isMatchingPlacementHit(centerHit, neighbour, sideToClick)) {
            Vec3 hitPos = centerHit.getLocation();
            double score = smartPlacementHitScore(hitPos, centerRotations, currentYaw, currentPitch, eyesPos, faceCenter, sideToClick, currentPlacementHit != null);
            if (score < bestScore) {
                bestHitPos = hitPos;
                bestDistanceSqr = eyesPos.distanceToSqr(hitPos);
                bestScore = score;
            }
        }

        int xCount = fixedOffsetCount(sideToClick, Direction.EAST, Direction.WEST);
        int yCount = fixedOffsetCount(sideToClick, Direction.UP, Direction.DOWN);
        int zCount = fixedOffsetCount(sideToClick, Direction.SOUTH, Direction.NORTH);
        for (int xIndex = 0; xIndex < xCount; xIndex++) {
            double dx = placementOffset(sideToClick, Direction.EAST, Direction.WEST, xIndex);
            for (int yIndex = 0; yIndex < yCount; yIndex++) {
                double dy = placementOffset(sideToClick, Direction.UP, Direction.DOWN, yIndex);
                for (int zIndex = 0; zIndex < zCount; zIndex++) {
                    double dz = placementOffset(sideToClick, Direction.SOUTH, Direction.NORTH, zIndex);
                    Vec3 hitPos = new Vec3(neighbour.getX() + dx, neighbour.getY() + dy, neighbour.getZ() + dz);
                    double distanceSqr = eyesPos.distanceToSqr(hitPos);
                    if (distanceSqr > reachSqr)
                        continue;

                    float[] rotations = rotationsToHitPos(hitPos);
                    BlockHitResult hit = Client.rotationManager.rayTraceBlocks(rotations[0], rotations[1], reach);
                    if (!isMatchingPlacementHit(hit, neighbour, sideToClick))
                        continue;

                    Vec3 actualHitPos = hit.getLocation();
                    double score = smartPlacementHitScore(actualHitPos, rotations, currentYaw, currentPitch, eyesPos, faceCenter, sideToClick, currentPlacementHit != null);
                    if (score < bestScore) {
                        bestScore = score;
                        bestDistanceSqr = eyesPos.distanceToSqr(actualHitPos);
                        bestHitPos = actualHitPos;
                    }
                }
            }
        }

        if (bestHitPos != null)
            return new PlacementHit(bestHitPos, bestScore, bestDistanceSqr);

        return currentPlacementHit;
    }

    private PlacementHit findMovementAlignedPlacementHit(BlockPos neighbour, Direction sideToClick, Vec3 eyesPos, Vec3 faceCenter,
                                                          double reach, float currentYaw, float currentPitch, boolean currentCanHit) {
        Float movementYaw = movementFixMathInputYaw();
        if (movementYaw == null)
            return null;

        PlacementHit bestHit = null;
        double bestScore = Double.MAX_VALUE;
        double reachSqr = reach * reach;
        for (int sector = 0; sector < 8; sector++) {
            float alignedYaw = Mth.wrapDegrees(movementYaw + sector * MATH_MOVEMENT_SECTOR_DEGREES);
            Vec3 targetHitPos = movementAlignedHitPos(neighbour, sideToClick, eyesPos, faceCenter, alignedYaw, currentPitch);
            if (targetHitPos == null || eyesPos.distanceToSqr(targetHitPos) > reachSqr)
                continue;

            float alignedPitch = rotationsToHitPos(targetHitPos)[1];
            BlockHitResult hit = Client.rotationManager.rayTraceBlocks(alignedYaw, alignedPitch, reach);
            if (!isMatchingPlacementHit(hit, neighbour, sideToClick))
                continue;

            Vec3 actualHitPos = hit.getLocation();
            if (!isStablePlacementHit(actualHitPos, faceCenter, sideToClick))
                continue;

            double distanceSqr = eyesPos.distanceToSqr(actualHitPos);
            double score = smartPlacementHitScore(
                    actualHitPos,
                    new float[]{alignedYaw, alignedPitch},
                    currentYaw,
                    currentPitch,
                    eyesPos,
                    faceCenter,
                    sideToClick,
                    currentCanHit
            );
            if (score < bestScore) {
                bestHit = new PlacementHit(actualHitPos, score, distanceSqr);
                bestScore = score;
            }
        }

        return bestHit;
    }

    private static Vec3 movementAlignedHitPos(BlockPos neighbour, Direction sideToClick, Vec3 eyesPos, Vec3 faceCenter,
                                              float yaw, float currentPitch) {
        double yawRadians = Math.toRadians(yaw);
        double directionX = -Math.sin(yawRadians);
        double directionZ = Math.cos(yawRadians);
        double safeInset = MATH_SAFE_HIT_INSET + MATH_ALIGNED_RAY_EPSILON;
        double minX = neighbour.getX() + safeInset;
        double maxX = neighbour.getX() + 1.0D - safeInset;
        double minY = neighbour.getY() + safeInset;
        double maxY = neighbour.getY() + 1.0D - safeInset;
        double minZ = neighbour.getZ() + safeInset;
        double maxZ = neighbour.getZ() + 1.0D - safeInset;
        double pitchTangent = Math.tan(Math.toRadians(currentPitch));

        if (sideToClick.getAxis() == Direction.Axis.X) {
            if (Math.abs(directionX) <= MATH_ALIGNED_RAY_EPSILON)
                return null;

            double planeX = sideToClick == Direction.EAST ? neighbour.getX() + 1.0D : neighbour.getX();
            double distance = (planeX - eyesPos.x) / directionX;
            if (distance <= MATH_ALIGNED_RAY_EPSILON)
                return null;

            double hitZ = eyesPos.z + directionZ * distance;
            if (hitZ < minZ || hitZ > maxZ)
                return null;

            double hitY = Math.clamp(eyesPos.y - pitchTangent * distance, minY, maxY);
            return new Vec3(planeX, hitY, hitZ);
        }

        if (sideToClick.getAxis() == Direction.Axis.Z) {
            if (Math.abs(directionZ) <= MATH_ALIGNED_RAY_EPSILON)
                return null;

            double planeZ = sideToClick == Direction.SOUTH ? neighbour.getZ() + 1.0D : neighbour.getZ();
            double distance = (planeZ - eyesPos.z) / directionZ;
            if (distance <= MATH_ALIGNED_RAY_EPSILON)
                return null;

            double hitX = eyesPos.x + directionX * distance;
            if (hitX < minX || hitX > maxX)
                return null;

            double hitY = Math.clamp(eyesPos.y - pitchTangent * distance, minY, maxY);
            return new Vec3(hitX, hitY, planeZ);
        }

        double[] xInterval = horizontalRayAxisInterval(eyesPos.x, directionX, minX, maxX);
        double[] zInterval = horizontalRayAxisInterval(eyesPos.z, directionZ, minZ, maxZ);
        if (xInterval == null || zInterval == null)
            return null;

        double minDistance = Math.max(MATH_ALIGNED_RAY_EPSILON, Math.max(xInterval[0], zInterval[0]));
        double maxDistance = Math.min(xInterval[1], zInterval[1]);
        if (minDistance > maxDistance)
            return null;

        double planeY = sideToClick == Direction.UP ? neighbour.getY() + 1.0D : neighbour.getY();
        double preferredDistance = (faceCenter.x - eyesPos.x) * directionX + (faceCenter.z - eyesPos.z) * directionZ;
        if (Math.abs(pitchTangent) > MATH_ALIGNED_RAY_EPSILON) {
            double currentPitchDistance = (eyesPos.y - planeY) / pitchTangent;
            if (Double.isFinite(currentPitchDistance) && currentPitchDistance > 0.0D)
                preferredDistance = currentPitchDistance;
        }

        double distance = Math.clamp(preferredDistance, minDistance, maxDistance);
        return new Vec3(
                eyesPos.x + directionX * distance,
                planeY,
                eyesPos.z + directionZ * distance
        );
    }

    private static double[] horizontalRayAxisInterval(double origin, double direction, double min, double max) {
        if (Math.abs(direction) <= MATH_ALIGNED_RAY_EPSILON)
            return origin >= min && origin <= max
                    ? new double[]{Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}
                    : null;

        double first = (min - origin) / direction;
        double second = (max - origin) / direction;
        return new double[]{Math.min(first, second), Math.max(first, second)};
    }

    private static int fixedOffsetCount(Direction sideToClick, Direction positive, Direction negative) {
        return sideToClick == positive || sideToClick == negative ? 1 : MATH_FACE_SAMPLE_DIVISIONS;
    }

    private static double placementOffset(Direction sideToClick, Direction positive, Direction negative, int index) {
        if (sideToClick == positive)
            return 1.0D;
        if (sideToClick == negative)
            return 0.0D;
        return (index + 0.5D) / MATH_FACE_SAMPLE_DIVISIONS;
    }

    private boolean usesRayTracePlacementSearch() {
        return rotationMode.get().equalsIgnoreCase("math") && !isNoHitCheckActive();
    }

    private static double placementReach() {
        return mc.player != null ? mc.player.blockInteractionRange() : 4.5D;
    }

    private static double placementReachSqr() {
        double reach = placementReach();
        return reach * reach;
    }

    private double placementRotationScore(float[] rotations, float currentYaw, float currentPitch) {
        float yawDiff = Math.abs(Mth.wrapDegrees(rotations[0] - currentYaw));
        float pitchDiff = Math.abs(rotations[1] - currentPitch);
        return yawDiff + pitchDiff + mathMovementAlignmentScore(rotations[0]);
    }

    private double smartPlacementHitScore(Vec3 hitPos, float[] rotations, float currentYaw, float currentPitch, Vec3 eyesPos, Vec3 faceCenter, Direction side, boolean currentCanHit) {
        double centerScore = normalizedFaceCenterDistanceSqr(hitPos, faceCenter, side);
        double score = placementRotationScore(rotations, currentYaw, currentPitch)
                + eyesPos.distanceToSqr(hitPos) * 0.001D
                + centerScore * MATH_FACE_CENTER_WEIGHT;

        if (!isStablePlacementHit(hitPos, faceCenter, side))
            score += MATH_EDGE_HIT_PENALTY;

        if (currentCanHit)
            score += centerScore * 1.5D;

        return score;
    }

    private double mathMovementAlignmentScore(float targetYaw) {
        Float movementYaw = movementFixMathInputYaw();
        if (movementYaw == null)
            return 0.0D;

        double targetAlignmentScore = mathMovementAlignmentError(targetYaw, movementYaw)
                * MATH_MOVEMENT_ALIGNMENT_WEIGHT;
        return targetAlignmentScore + mathMovementTransitionScore(
                Client.rotationManager.getRotationYaw(),
                targetYaw,
                movementYaw
        );
    }

    private Float movementFixMathInputYaw() {
        if (!ModuleManager.getModuleState(MovementFix.class))
            return null;

        return scaffoldInputDirection();
    }

    private static float mathMovementAlignmentError(float targetYaw, float movementYaw) {
        return Math.abs(mathMovementSignedAlignmentError(targetYaw, movementYaw));
    }

    private static float mathMovementSignedAlignmentError(float targetYaw, float movementYaw) {
        // Keep this tied to MovementFix's exact sector boundary behavior, including 22.5-degree ties.
        return MovementFix.getCorrectionDirectionError(movementYaw, targetYaw);
    }

    private double mathMovementTransitionScore(float currentYaw, float targetYaw, float movementYaw) {
        float yawDifference = Mth.wrapDegrees(targetYaw - currentYaw);
        if (Math.abs(yawDifference) <= MATH_MOVEMENT_ALIGNMENT_EPSILON)
            return 0.0D;
        if (usesHumanizedMathRotation())
            return humanizedMathMovementTransitionScore(currentYaw, yawDifference, movementYaw)
                    * mathMovementSpeedFactor();

        double minSpeed = lowestRotationSpeed();
        double maxSpeed = highestRotationSpeed();
        double averageSpeed = (minSpeed + maxSpeed) * 0.5D;
        double score = 0.0D;
        int samples = 0;

        if (minSpeed > MATH_MOVEMENT_ALIGNMENT_EPSILON) {
            score += mathMovementTransitionScoreAtSpeed(currentYaw, yawDifference, movementYaw, minSpeed);
            samples++;
        }
        if (averageSpeed > MATH_MOVEMENT_ALIGNMENT_EPSILON
                && Math.abs(averageSpeed - minSpeed) > MATH_MOVEMENT_ALIGNMENT_EPSILON) {
            score += mathMovementTransitionScoreAtSpeed(currentYaw, yawDifference, movementYaw, averageSpeed);
            samples++;
        }
        if (maxSpeed > MATH_MOVEMENT_ALIGNMENT_EPSILON
                && Math.abs(maxSpeed - averageSpeed) > MATH_MOVEMENT_ALIGNMENT_EPSILON) {
            score += mathMovementTransitionScoreAtSpeed(currentYaw, yawDifference, movementYaw, maxSpeed);
            samples++;
        }
        if (samples == 0)
            return 0.0D;

        return score / samples * mathMovementSpeedFactor();
    }

    private double humanizedMathMovementTransitionScore(float currentYaw, float yawDifference, float movementYaw) {
        if (!usesJitter())
            return mathMovementTransitionScoreAtHumanizedSpeed(
                    currentYaw, yawDifference, movementYaw, 0.0F
            );

        float biasSpread = MATH_HUMAN_SPEED_BIAS * 0.5F;
        double lowScore = mathMovementTransitionScoreAtHumanizedSpeed(
                currentYaw, yawDifference, movementYaw,
                Math.clamp(humanizedMathSpeedBias - biasSpread, -MATH_HUMAN_SPEED_BIAS, MATH_HUMAN_SPEED_BIAS)
        );
        double expectedScore = mathMovementTransitionScoreAtHumanizedSpeed(
                currentYaw, yawDifference, movementYaw, humanizedMathSpeedBias
        );
        double highScore = mathMovementTransitionScoreAtHumanizedSpeed(
                currentYaw, yawDifference, movementYaw,
                Math.clamp(humanizedMathSpeedBias + biasSpread, -MATH_HUMAN_SPEED_BIAS, MATH_HUMAN_SPEED_BIAS)
        );
        return (lowScore + expectedScore * 2.0D + highScore) * 0.25D;
    }

    private double mathMovementTransitionScoreAtHumanizedSpeed(float currentYaw, float yawDifference, float movementYaw,
                                                               float speedBias) {
        float minSpeed = lowestRotationSpeed();
        float maxSpeed = highestRotationSpeed();
        float acceleration = Math.max(1.5F, (maxSpeed - minSpeed) * 0.18F);
        float deceleration = Math.max(2.0F, (maxSpeed - minSpeed) * 0.26F);
        float speed = Float.isFinite(humanizedMathYawSpeed) ? humanizedMathYawSpeed : minSpeed;
        double yawDistance = Math.abs(yawDifference);
        double yawDirection = Math.signum(yawDifference);
        double travelledYaw = 0.0D;
        float previousError = mathMovementSignedAlignmentError(currentYaw, movementYaw);
        double alignmentError = 0.0D;
        double directionSway = 0.0D;
        int predictedTicks = 0;

        while (predictedTicks < MATH_MOVEMENT_PREDICTION_TICKS && travelledYaw < yawDistance) {
            float remainingYaw = (float) (yawDistance - travelledYaw);
            float desiredSpeed = humanizedDesiredRotationSpeed(
                    minSpeed, maxSpeed, remainingYaw, 90.0F, 0.18F, speedBias
            );
            speed = approachHumanizedSpeed(speed, desiredSpeed, minSpeed, acceleration, deceleration);
            if (speed <= MATH_MOVEMENT_ALIGNMENT_EPSILON)
                break;

            travelledYaw += Math.min(remainingYaw, speed);
            float predictedYaw = Mth.wrapDegrees((float) (currentYaw + yawDirection * travelledYaw));
            float predictedError = mathMovementSignedAlignmentError(predictedYaw, movementYaw);
            alignmentError += Math.abs(predictedError);
            directionSway += Math.abs(Mth.wrapDegrees(predictedError - previousError));
            previousError = predictedError;
            predictedTicks++;
        }

        if (predictedTicks == 0)
            return 0.0D;
        return alignmentError / predictedTicks * MATH_MOVEMENT_PATH_ALIGNMENT_WEIGHT
                + directionSway * MATH_MOVEMENT_SWAY_WEIGHT;
    }

    private static double mathMovementTransitionScoreAtSpeed(float currentYaw, float yawDifference, float movementYaw,
                                                              double degreesPerTick) {
        double yawDistance = Math.abs(yawDifference);
        double yawDirection = Math.signum(yawDifference);
        int predictedTicks = Math.min(
                MATH_MOVEMENT_PREDICTION_TICKS,
                Math.max(1, (int) Math.ceil(yawDistance / degreesPerTick))
        );
        float previousError = mathMovementSignedAlignmentError(currentYaw, movementYaw);
        double alignmentError = 0.0D;
        double directionSway = 0.0D;

        for (int tick = 1; tick <= predictedTicks; tick++) {
            double travelledYaw = Math.min(yawDistance, degreesPerTick * tick);
            float predictedYaw = Mth.wrapDegrees((float) (currentYaw + yawDirection * travelledYaw));
            float predictedError = mathMovementSignedAlignmentError(predictedYaw, movementYaw);
            alignmentError += Math.abs(predictedError);
            directionSway += Math.abs(Mth.wrapDegrees(predictedError - previousError));
            previousError = predictedError;
        }

        return alignmentError / predictedTicks * MATH_MOVEMENT_PATH_ALIGNMENT_WEIGHT
                + directionSway * MATH_MOVEMENT_SWAY_WEIGHT;
    }

    private static double mathMovementSpeedFactor() {
        var player = mc.player;
        if (player == null)
            return 1.0D;

        double horizontalSpeed = MovementUtil.getSpeed(
                player.getDeltaMovement().x,
                player.getDeltaMovement().z
        );
        double speedFactor = Math.clamp(horizontalSpeed / 0.28D, 0.35D, 1.5D);
        if (!player.onGround())
            speedFactor *= 1.15D;
        return speedFactor;
    }

    private static boolean isStablePlacementHit(Vec3 hitPos, BlockPos neighbour, Direction side) {
        return isStablePlacementHit(hitPos, placementFaceCenter(neighbour, side), side);
    }

    private static boolean isStablePlacementHit(Vec3 hitPos, Vec3 faceCenter, Direction side) {
        double xOffset = Math.abs(hitPos.x - faceCenter.x);
        double yOffset = Math.abs(hitPos.y - faceCenter.y);
        double zOffset = Math.abs(hitPos.z - faceCenter.z);
        double safeRadius = 0.5D - MATH_SAFE_HIT_INSET;

        return switch (side.getAxis()) {
            case X -> yOffset <= safeRadius && zOffset <= safeRadius;
            case Y -> xOffset <= safeRadius && zOffset <= safeRadius;
            case Z -> xOffset <= safeRadius && yOffset <= safeRadius;
        };
    }

    private static double normalizedFaceCenterDistanceSqr(Vec3 hitPos, Vec3 faceCenter, Direction side) {
        double x = (hitPos.x - faceCenter.x) * 2.0D;
        double y = (hitPos.y - faceCenter.y) * 2.0D;
        double z = (hitPos.z - faceCenter.z) * 2.0D;

        return switch (side.getAxis()) {
            case X -> y * y + z * z;
            case Y -> x * x + z * z;
            case Z -> x * x + y * y;
        };
    }

    private static Vec3 placementFaceCenter(BlockPos neighbour, Direction side) {
        return Vec3.atCenterOf(neighbour).add(
                side.getStepX() * 0.5D,
                side.getStepY() * 0.5D,
                side.getStepZ() * 0.5D
        );
    }

    private double placementTargetScore(PlacementTarget target) {
        float[] rotations = rotationsToHitPos(target.hitPos());
        return placementRotationScore(rotations, Client.rotationManager.getRotationYaw(), Client.rotationManager.getRotationPitch())
                + minimumPlacementTargetScore(target.searchDistance())
                + placementSideScore(target.side());
    }

    private double placementTargetScore(BlockPos currentTargetBlock, PlacementTarget target) {
        return placementTargetScore(target)
                + mathTellyConservationScore(currentTargetBlock, target)
                + lastPlacedBridgePlacementScore(currentTargetBlock, target.pos(), target.neighbour());
    }

    private static double minimumPlacementTargetScore(int searchDistance) {
        return searchDistance * 4.0D;
    }

    private static double placementSideScore(Direction side) {
        return side == Direction.UP ? 0.0D : side == Direction.NORTH || side == Direction.SOUTH || side == Direction.WEST || side == Direction.EAST ? 0.05D : 0.1D;
    }

    private boolean isDownwardsPlacementSupport(Direction side) {
        return side == Direction.UP && isDownScaffoldActive();
    }

    private boolean tryPlaceBlock(PlacementTarget target, int slot) {
        var level = mc.level;
        var player = mc.player;
        var gameMode = mc.gameMode;
        if (level == null || player == null || gameMode == null) return false;

        if (!isScaffoldReplaceable(target.pos())) return true;
        if (!isScaffoldSupport(level.getBlockState(target.neighbour()))) return false;

        try {
            InteractionHand hand = slot == -1 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            ItemStack stack = hand == InteractionHand.OFF_HAND ? player.getOffhandItem() : player.getInventory().getItem(slot);
            if (!canPlaceScaffoldStackAt(target.pos(), stack))
                return false;
            if (!player.getAbilities().instabuild && predictedSlotCount(player.getInventory(), slot) <= 0)
                return false;

            if (hand == InteractionHand.MAIN_HAND)
                selectSlot(slot);

            BlockHitResult bhr = new BlockHitResult(target.hitPos(), target.side(), target.neighbour(), false);
            if (!rotationMode.get().equalsIgnoreCase("none") && !isPlacementBypassRotationMode(target) && !isNoHitCheckActive(target)) {
                BlockHitResult currentHit = currentPlacementHit(target);
                if (currentHit == null)
                    return false;

                bhr = currentHit;
            }

            boolean placed = gameMode.useItemOn(player, hand, bhr).consumesAction();

            if (placed) {
                recordPendingPlacement(slot);
                placedScaffoldBlock = true;
                lastPlacedScaffoldBlock = new BlockPos(target.pos().getX(), target.pos().getY(), target.pos().getZ());
                blockHighlight.flash(lastPlacedScaffoldBlock, HIGHLIGHT_HOLD_MILLIS);
                if (shouldActivateTellyAfterPlaceNoHitCheck(player))
                    tellyAfterPlaceNoHitCheckActive = true;
                clearMathPlacementTarget();
                if (isSnapRotationActive())
                    snapRotationResetPending = true;
                PlayerUtil.INSTANCE.swingInteractHand(hand, swingOrderMode.get());
            }

            return placed;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean canPlaceScaffoldStackAt(BlockPos pos, ItemStack stack) {
        if (pos == null || stack == null || !(stack.getItem() instanceof BlockItem blockItem))
            return false;

        return canPlaceScaffoldStateAt(pos, blockItem.getBlock().defaultBlockState());
    }

    private boolean canPlaceScaffoldStateAt(BlockPos pos, BlockState state) {
        var level = mc.level;
        var player = mc.player;
        if (level == null || player == null || pos == null || state == null)
            return false;

        var shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty())
            return true;

        return !doesShapeIntersectBox(pos, shape.toAabbs(), player.getBoundingBox());
    }

    private static boolean isPlacementPositionClearForPlayer(BlockPos pos) {
        var player = mc.player;
        if (player == null || pos == null)
            return false;

        AABB blockBox = new AABB(pos);
        return !intersectsPlayerBox(blockBox, player.getBoundingBox());
    }

    private static boolean doesShapeIntersectBox(BlockPos pos, List<AABB> boxes, AABB playerBox) {
        if (boxes == null || playerBox == null)
            return true;

        for (AABB box : boxes) {
            if (intersectsPlayerBox(box.move(pos), playerBox))
                return true;
        }

        return false;
    }

    private static boolean intersectsPlayerBox(AABB blockBox, AABB playerBox) {
        return blockBox != null && playerBox != null && blockBox.intersects(playerBox.deflate(1.0E-7D));
    }

    private boolean isRotationReadyForPlacement(PlacementTarget target) {
        if (rotationMode.get().equalsIgnoreCase("none"))
            return true;
        if (isNoHitCheckActive(target))
            return true;
        if (isRotationTargetHitCheckMode(target))
            return Client.rotationManager.isRotating() && ModuleManager.rotTick > 1 && isFacingRotationTarget(target);

        return Client.rotationManager.isRotating() && ModuleManager.rotTick > 1 && currentPlacementHit(target) != null;
    }

    private boolean isNoHitCheckActive() {
        if (isDownScaffoldActive())
            return true;

        if (isTellyAfterPlaceNoHitCheckActive())
            return true;

        return hasNoHitCheckOption() && noHitCheck.get();
    }

    private boolean isNoHitCheckActive(PlacementTarget target) {
        return expandActive || isNoHitCheckActive() || isBackwardsMathNoHitCheckTarget(target);
    }

    private boolean consumeSnapRotationReset() {
        if (!snapRotationResetPending)
            return false;

        snapRotationResetPending = false;
        Client.rotationManager.stopRotation();
        return noPlaceWhenSnapping.get();
    }

    private static boolean usesRotationSpeed() {
        return rotationMode.get().equalsIgnoreCase("math")
                || rotationMode.get().equalsIgnoreCase("simple")
                || rotationMode.get().equalsIgnoreCase("backwards")
                || isAccureMode();
    }

    private static boolean isAccureMode() {
        return rotationMode.get().equalsIgnoreCase("accure");
    }

    private static boolean usesMathPreRotation() {
        return rotationMode.get().equalsIgnoreCase("math") && !isSnapRotationActive();
    }

    private static boolean hasNoHitCheckOption() {
        return usesRotationSpeed();
    }

    private static boolean canDisplayTellyAfterPlaceNoHitCheck() {
        return mode.get().equalsIgnoreCase("telly")
                && rotationMode.get().equalsIgnoreCase("math")
                && hasNoHitCheckOption()
                && !noHitCheck.get();
    }

    private boolean canUseTellyAfterPlaceNoHitCheck() {
        return tellyAfterPlaceNoHitCheck.get()
                && canDisplayTellyAfterPlaceNoHitCheck();
    }

    private void updateTellyAfterPlaceNoHitCheckState(net.minecraft.client.player.LocalPlayer player) {
        if (!canUseTellyAfterPlaceNoHitCheck() || player == null || player.onGround())
            tellyAfterPlaceNoHitCheckActive = false;
    }

    private boolean shouldActivateTellyAfterPlaceNoHitCheck(net.minecraft.client.player.LocalPlayer player) {
        return canUseTellyAfterPlaceNoHitCheck()
                && player != null
                && !player.onGround();
    }

    private boolean isTellyAfterPlaceNoHitCheckActive() {
        var player = mc.player;
        return tellyAfterPlaceNoHitCheckActive
                && canUseTellyAfterPlaceNoHitCheck()
                && player != null
                && !player.onGround();
    }

    private boolean isPlacementBypassRotationMode(PlacementTarget target) {
        return rotationMode.get().equalsIgnoreCase("simple")
                || rotationMode.get().equalsIgnoreCase("backwards") && !shouldBackwardsUseMathPlacement(target);
    }

    private boolean isRotationTargetHitCheckMode(PlacementTarget target) {
        return rotationMode.get().equalsIgnoreCase("simple")
                || rotationMode.get().equalsIgnoreCase("backwards") && !shouldBackwardsUseMathPlacement(target);
    }

    private boolean shouldBackwardsUseMathPlacement(PlacementTarget target) {
        return isBackwardsSearchMathPlacementTarget(target);
    }

    private boolean isBackwardsMathNoHitCheckTarget(PlacementTarget target) {
        return isBackwardsSearchMathPlacementTarget(target);
    }

    private boolean shouldSkipBackwardsPlacementTarget(PlacementTarget target) {
        return !expandActive && isBackwardsPlacementBehindRotation(target);
    }

    private static boolean isBackwardsSearchMathPlacementTarget(PlacementTarget target) {
        return target != null
                && rotationMode.get().equalsIgnoreCase("backwards")
                && target.searchDistance() >= 2;
    }

    private boolean isBackwardsPlacementBehindRotation(PlacementTarget target) {
        if (target == null || !rotationMode.get().equalsIgnoreCase("backwards"))
            return false;

        float placementYaw = rotationsToHitPos(target.hitPos())[0];
        float yawDiff = Math.abs(Mth.wrapDegrees(placementYaw - Client.rotationManager.getRotationYaw()));
        return yawDiff >= 90.0F;
    }

    private static boolean isSnapRotationActive() {
        return (rotationMode.get().equalsIgnoreCase("math") || rotationMode.get().equalsIgnoreCase("simple")) && snapRotation.get();
    }

    private static boolean usesJitter() {
        return jitter.get() && !undetectableRotating.get();
    }

    private static boolean usesRecordedRotation() {
        return undetectableRotating.get() && Client.rotationManager.aimHistory.isReady();
    }

    private static float lowestRotationSpeed() {
        return usesRecordedRotation()
                ? Client.rotationManager.aimHistory.averageSpeed()
                : Math.min(minRotationSpeed.get(), maxRotationSpeed.get());
    }

    private static float highestRotationSpeed() {
        return usesRecordedRotation()
                ? Client.rotationManager.aimHistory.averageSpeed()
                : Math.max(minRotationSpeed.get(), maxRotationSpeed.get());
    }

    private float getRotationSpeed() {
        if (usesRecordedRotation())
            return Client.rotationManager.aimHistory.speed();

        return getJitteredRotationSpeed(
                lowestRotationSpeed(),
                highestRotationSpeed(),
                rotationSpeedJitter
        );
    }

    private float getMathPitchRotationSpeed() {
        float[] bounds = mathPitchSpeedBounds();
        return getJitteredRotationSpeed(bounds[0], bounds[1], mathPitchSpeedJitter);
    }

    private float getJitteredRotationSpeed(float min, float max, RotationSpeedJitterState state) {
        float lowerBound = Math.clamp(Math.min(min, max), 0.0F, 180.0F);
        float upperBound = Math.clamp(Math.max(min, max), lowerBound, 180.0F);
        float midpoint = (lowerBound + upperBound) * 0.5F;
        if (!usesJitter() || upperBound - lowerBound <= MATH_MOVEMENT_ALIGNMENT_EPSILON) {
            state.reset();
            return midpoint;
        }

        var player = mc.player;
        int currentTick = player != null ? player.tickCount : 0;
        if (state.updateTick == currentTick && Float.isFinite(state.speed))
            return state.speed;

        state.speed = Float.isFinite(state.speed)
                ? Math.clamp(state.speed, lowerBound, upperBound)
                : midpoint;
        if (!Float.isFinite(state.targetSpeed) || currentTick >= state.refreshTick) {
            state.targetSpeed = (RandomUtil.nextFloat(lowerBound, upperBound)
                    + RandomUtil.nextFloat(lowerBound, upperBound)) * 0.5F;
            state.refreshTick = currentTick + RandomUtil.nextInt(
                    ROTATION_SPEED_JITTER_MIN_TICKS,
                    ROTATION_SPEED_JITTER_MAX_TICKS
            );
        } else {
            state.targetSpeed = Math.clamp(state.targetSpeed, lowerBound, upperBound);
        }

        float maxChange = Math.max(0.75F, (upperBound - lowerBound) * 0.12F);
        state.speed += Math.clamp(state.targetSpeed - state.speed, -maxChange, maxChange);
        state.updateTick = currentTick;
        return state.speed;
    }

    private static boolean isTellyMode() {
        return mode.get().equalsIgnoreCase("telly");
    }

    private static boolean isDownScaffoldActive() {
        return down.get() && isPhysicalKeyDown(mc.options.keyShift.saveString());
    }

    private void faceScaffoldRotation(BlockPos targetBlock, PlacementTarget placementTarget, PlacementTarget preRotationTarget, boolean targetBlockReplaceable) {
        if (rotationMode.get().equalsIgnoreCase("none"))
            return;

        if (shouldTellyAvoidAiming()) {
            faceTellyJumpRotation(placementTarget != null ? placementTarget : preRotationTarget);
            return;
        }

        if (rotationMode.get().equalsIgnoreCase("simple")) {
            if (isSnapRotationActive() && (!targetBlockReplaceable || placementTarget == null))
                return;

            faceSimpleRotation();
            return;
        }

        if (isAccureMode()) {
            faceAccureRotation(targetBlockReplaceable ? placementTarget : null);
            return;
        }

        if (rotationMode.get().equalsIgnoreCase("backwards")) {
            if (targetBlockReplaceable && placementTarget != null && shouldBackwardsUseMathPlacement(placementTarget))
                facePlacementTarget(placementTarget);
            else
                faceBackwardsRotation(targetBlockReplaceable ? placementTarget : null);
            return;
        }

        if (!isSnapRotationActive() && !placedScaffoldBlock && preRotationTarget == null && (!targetBlockReplaceable || placementTarget == null)) {
            faceSimpleRotation();
            return;
        }

        if (targetBlockReplaceable && placementTarget != null)
            facePlacementTarget(placementTarget);
        else if (preRotationTarget != null)
            facePlacementTarget(preRotationTarget);
    }

    private void faceAccureRotation(PlacementTarget target) {
        var player = mc.player;
        if (player == null) return;

        float backwardsYaw = getScaffoldMovementDirection() - 180.0F;
        if (target == null) {
            accureYaw = backwardsYaw;
            rotateScaffold(accureYaw, accurePitch, getRotationSpeed());
            return;
        }

        BlockPos neighbour = target.neighbour();
        Direction side = target.side();
        if (!accureHits(neighbour, side, true, accureYaw, accurePitch)) {
            accurePitch = accureScanPitch(neighbour, side, accureYaw, accurePitch);
            if ((!isAccureMovingDiagonally(player) || MovementUtil.fallTicks < 5)
                    && !accureHits(neighbour, side, true, accureYaw, accurePitch)) {
                accureYaw = backwardsYaw;
                if (!accureHits(neighbour, side, false, accureYaw, accurePitch))
                    accurePitch = accureScanPitch(neighbour, side, accureYaw, accurePitch);
            }
        }

        float[] closest = accureClosestRotation(neighbour, side, accureYaw, accurePitch);
        if (closest != null) {
            accureYaw = closest[0];
            accurePitch = closest[1];
            Client.rotationManager.startRotation(accureYaw, accurePitch, 180.0F, 180.0F);
            return;
        }

        rotateScaffold(accureYaw, accurePitch, getRotationSpeed());
    }

    private static boolean isAccureMovingDiagonally(net.minecraft.client.player.LocalPlayer player) {
        Vec3 motion = player.getDeltaMovement();
        return Math.abs(motion.x) > 0.05D && Math.abs(motion.z) > 0.05D;
    }

    private static boolean accureHits(BlockPos neighbour, Direction side, boolean requireFace, float yaw, float pitch) {
        BlockHitResult hit = Client.rotationManager.rayTraceBlocks(yaw, pitch, 4.5D);
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(neighbour))
            return false;

        return !requireFace || hit.getDirection() == side;
    }

    private static float accureScanPitch(BlockPos neighbour, Direction side, float yaw, float fallbackPitch) {
        float step = 0.1F + (float) (Math.random() / 10.0D - 0.02D);
        for (float pitch = 50.0F; pitch <= 90.0F; pitch += step) {
            if (accureHits(neighbour, side, true, yaw, pitch))
                return pitch;
        }

        return fallbackPitch;
    }

    private static float[] accureClosestRotation(BlockPos neighbour, Direction side, float currentYaw, float currentPitch) {
        var player = mc.player;
        if (player == null)
            return null;

        if (accureHits(neighbour, side, true, currentYaw, currentPitch))
            return new float[]{currentYaw, currentPitch};

        float[] closest = null;
        float closestDistance = Float.POSITIVE_INFINITY;
        double eyeY = player.getY() + player.getEyeHeight(player.getPose());
        double faceOffset = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0D : 0.0D;

        for (int index = 0; index < 256; index++) {
            double row = ((index / 16) + 0.5D) / 16.0D;
            double column = ((index % 16) + 0.5D) / 16.0D;
            Vec3 point = switch (side.getAxis()) {
                case X -> new Vec3(neighbour.getX() + faceOffset, neighbour.getY() + row, neighbour.getZ() + column);
                case Y -> new Vec3(neighbour.getX() + row, neighbour.getY() + faceOffset, neighbour.getZ() + column);
                case Z -> new Vec3(neighbour.getX() + row, neighbour.getY() + column, neighbour.getZ() + faceOffset);
            };

            float[] rotations = accureRotationsFrom(
                    point.x - player.getX(),
                    point.y - eyeY,
                    point.z - player.getZ(),
                    currentYaw,
                    currentPitch
            );
            if (!accureHits(neighbour, side, true, rotations[0], rotations[1]))
                continue;

            float distance = Math.abs(Mth.wrapDegrees(rotations[0] - currentYaw)) + Math.abs(rotations[1] - currentPitch);
            if (distance < closestDistance) {
                closestDistance = distance;
                closest = rotations;
            }
        }

        return closest;
    }

    private static float[] accureRotationsFrom(double deltaX, double deltaY, double deltaZ, float currentYaw, float currentPitch) {
        double horizontal = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
        float yawDelta = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(deltaZ, deltaX)) - 90.0F - currentYaw);
        float pitchDelta = Mth.wrapDegrees((float) -Math.toDegrees(Math.atan2(deltaY, horizontal)) - currentPitch);
        return new float[]{
                currentYaw + accureDampedDelta(yawDelta),
                currentPitch + accureDampedDelta(pitchDelta)
        };
    }

    private static float accureDampedDelta(float delta) {
        if (Math.abs(delta) <= 1.0F)
            return 0.0F;

        float clamped = Math.clamp(delta, -180.0F, 180.0F);
        float damping = Math.clamp(RandomUtil.nextFloat(-0.1F, 0.1F), 0.0F, 1.0F);
        return clamped * (1.0F - damping * 0.5F);
    }

    private PlacementTarget findPreRotationTarget(BlockPos currentTargetBlock) {
        if (!rotationMode.get().equalsIgnoreCase("math"))
            return null;

        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null)
            return null;

        Vec3 direction = getPreRotationDirection();
        if (direction.lengthSqr() <= 1.0E-6)
            return null;

        double speed = MovementUtil.getSpeed(player.getDeltaMovement().x, player.getDeltaMovement().z);
        double leadDistance = mathPreRotationLeadDistance(speed);
        if (leadDistance <= 1.0E-6D)
            return null;

        Vec3 predictedPosition = player.position().add(direction.normalize().scale(leadDistance));
        BlockPos predictedTargetBlock = new BlockPos.MutableBlockPos(
                Mth.floor(predictedPosition.x),
                scaffoldTargetBlockY(launchY),
                Mth.floor(predictedPosition.z)
        );

        if (predictedTargetBlock.equals(currentTargetBlock) || !isScaffoldReplaceable(predictedTargetBlock))
            return null;

        return usesRayTracePlacementSearch()
                ? findRayTracePlacementTargetForCandidate(predictedTargetBlock, predictedTargetBlock, 0)
                : findPlacementTargetForCandidate(predictedTargetBlock, predictedTargetBlock, 0);
    }

    private static double mathPreRotationLeadDistance(double speed) {
        double baseLeadDistance = Math.clamp(Math.max(0.35D, speed * 2.0D + 0.15D), 0.35D, 0.85D);
        return baseLeadDistance * Math.clamp((double) preRotationLead.get(), 0.0D, 2.0D);
    }

    private Vec3 getPreRotationDirection() {
        var player = mc.player;
        if (player == null)
            return Vec3.ZERO;

        Float inputYaw = !isTellyMode() ? scaffoldInputDirection() : null;
        if (inputYaw != null)
            return MovementUtil.getHorizontalDirectionVector(inputYaw);

        Vec3 motion = player.getDeltaMovement();
        Vec3 horizontalMotion = new Vec3(motion.x, 0.0D, motion.z);
        if (horizontalMotion.lengthSqr() > 1.0E-4)
            return horizontalMotion;

        inputYaw = scaffoldInputDirection();
        return inputYaw != null ? MovementUtil.getHorizontalDirectionVector(inputYaw) : Vec3.ZERO;
    }

    private void faceSimpleRotation() {
        var player = mc.player;
        if (player == null) return;

        float[] rotations = simpleRotationTarget();
        rotateScaffold(rotations[0], rotations[1], getRotationSpeed());
    }

    private void faceBackwardsRotation(PlacementTarget target) {
        var player = mc.player;
        if (player == null) return;

        float[] rotations = backwardsRotationTarget(target);
        rotateScaffold(rotations[0], rotations[1], getRotationSpeed());
    }

    private boolean isFacingRotationTarget(PlacementTarget placementTarget) {
        float[] rotations = scaffoldRotationTarget(placementTarget);
        if (rotations == null)
            return false;

        float yawDiff = Math.abs(Mth.wrapDegrees(Client.rotationManager.getRotationYaw() - rotations[0]));
        float pitchDiff = Math.abs(Client.rotationManager.getRotationPitch() - rotations[1]);
        return yawDiff <= 5.0F && pitchDiff <= 5.0F;
    }

    private float[] scaffoldRotationTarget(PlacementTarget placementTarget) {
        if (rotationMode.get().equalsIgnoreCase("simple"))
            return simpleRotationTarget();
        if (rotationMode.get().equalsIgnoreCase("backwards"))
            return backwardsRotationTarget(placementTarget);

        return null;
    }

    private float[] simpleRotationTarget() {
        var player = mc.player;
        float yaw = RotationScraper.INSTANCE.simpleSnap(getScaffoldMovementDirection() - 180f);
        float pitch = player != null && player.onGround() ? 70f : 80f;
        return new float[]{yaw, pitch};
    }

    private float[] backwardsRotationTarget(PlacementTarget target) {
        float yaw = Mth.wrapDegrees(getScaffoldMovementDirection() - 180f);
        float pitch = target != null ? rotationsToHitPos(target.hitPos())[1] : 85f;
        return new float[]{yaw, pitch};
    }

    private void faceTellyJumpRotation() {
        faceTellyJumpRotation(null);
    }

    private void faceTellyJumpRotation(PlacementTarget mathPitchTarget) {
        var player = mc.player;
        if (player == null || rotationMode.get().equalsIgnoreCase("none")) return;
        if (isTellyNormalJumpRotationTiming(player)) return;

        Float preparedPitch = mathTellyPreparationPitch(mathPitchTarget);
        if (preparedPitch != null)
            Client.rotationManager.startRotation(tellyJumpRotationYaw(), preparedPitch, 180f, getRotationSpeed());
        else
            Client.rotationManager.startRotation(tellyJumpRotationYaw(), Client.rotationManager.getRotationPitch(), 180f);
    }

    private Float mathTellyPreparationPitch(PlacementTarget target) {
        if (!rotationMode.get().equalsIgnoreCase("math") || isSnapRotationActive())
            return null;

        return target != null ? rotationsToHitPos(target.hitPos())[1] : simpleRotationTarget()[1];
    }

    private float tellyJumpRotationYaw() {
        float movementYaw = getScaffoldMovementDirection();
        if (!usesDiagonalTellyJumpRotation())
            return movementYaw;

        return Mth.wrapDegrees(movementYaw);
    }

    private static boolean usesDiagonalTellyJumpRotation() {
        return rotationMode.get().equalsIgnoreCase("simple")
                || rotationMode.get().equalsIgnoreCase("backwards");
    }

    private BlockHitResult currentPlacementHit(PlacementTarget target) {
        BlockHitResult hit = Client.rotationManager.rayTraceBlocks(
                Client.rotationManager.getRotationYaw(),
                Client.rotationManager.getRotationPitch(),
                mc.player != null ? mc.player.blockInteractionRange() : 4.5D
        );

        return isMatchingPlacementHit(hit, target) ? hit : null;
    }

    private boolean isMatchingPlacementHit(BlockHitResult hit, PlacementTarget target) {
        return isMatchingPlacementHit(hit, target.neighbour(), target.side());
    }

    private boolean isMatchingPlacementHit(BlockHitResult hit, BlockPos neighbour, Direction side) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK)
            return false;

        BlockPos hitPos = hit.getBlockPos();
        if (hitPos.equals(neighbour))
            return hit.getDirection() == side;

        var level = mc.level;
        return level != null
                && hitPos.equals(neighbour.relative(side))
                && isScaffoldReplaceable(level.getBlockState(hitPos));
    }

    private void facePlacementTarget(PlacementTarget target) {
        if (!usesHumanizedMathRotation()) {
            faceHitPos(target.hitPos(), getRotationSpeed());
            return;
        }

        Vec3 aimPos = getHumanizedMathAimPos(target);
        float[] rotations = rotationsToHitPos(aimPos);
        float[] speeds = humanizedMathRotationSpeeds(rotations[0], rotations[1]);
        rotateScaffold(rotations[0], rotations[1], speeds[0], speeds[1]);
    }

    private static boolean usesHumanizedMathRotation() {
        return rotationMode.get().equalsIgnoreCase("math")
                && !isSnapRotationActive()
                && !isDownScaffoldActive();
    }

    private Vec3 getHumanizedMathAimPos(PlacementTarget target) {
        var player = mc.player;
        if (player == null || target == null)
            return target != null ? target.hitPos() : Vec3.ZERO;

        int currentTick = player.tickCount;
        if (samePlacementTarget(humanizedMathAimTarget, target)
                && humanizedMathAimPos != null
                && currentTick < humanizedMathAimRefreshTick
                && isValidHumanizedMathAim(target, humanizedMathAimPos))
            return humanizedMathAimPos;

        double radius = humanizedMathAimRadius(player);
        for (int attempt = 0; attempt < MATH_HUMAN_AIM_ATTEMPTS; attempt++) {
            double offsetA = triangularRandomOffset(radius);
            double offsetB = triangularRandomOffset(radius);
            Vec3 candidate = clampedPlacementFaceHit(
                    offsetPlacementFaceHit(target.hitPos(), target.side(), offsetA, offsetB),
                    target.neighbour(),
                    target.side()
            );
            if (!isValidHumanizedMathAim(target, candidate))
                continue;

            humanizedMathAimTarget = target;
            humanizedMathAimPos = candidate;
            humanizedMathAimRefreshTick = currentTick + RandomUtil.nextInt(8, 17);
            return candidate;
        }

        humanizedMathAimTarget = target;
        humanizedMathAimPos = target.hitPos();
        humanizedMathAimRefreshTick = currentTick + RandomUtil.nextInt(6, 11);
        return target.hitPos();
    }

    private boolean isValidHumanizedMathAim(PlacementTarget target, Vec3 candidate) {
        var player = mc.player;
        if (player == null || target == null || candidate == null)
            return false;
        if (player.getEyePosition().distanceToSqr(candidate) > placementReachSqr() + 1.0E-4D)
            return false;
        if (!isStablePlacementHit(candidate, target.neighbour(), target.side()))
            return false;

        float[] baseRotations = rotationsToHitPos(target.hitPos());
        float[] candidateRotations = rotationsToHitPos(candidate);
        Float movementYaw = movementFixMathInputYaw();
        if (movementYaw != null) {
            float baseError = mathMovementSignedAlignmentError(baseRotations[0], movementYaw);
            float candidateError = mathMovementSignedAlignmentError(candidateRotations[0], movementYaw);
            if (Math.abs(Mth.wrapDegrees(candidateError - baseError)) > MATH_HUMAN_AIM_ERROR_TOLERANCE)
                return false;
        }

        BlockHitResult hit = Client.rotationManager.rayTraceBlocks(
                candidateRotations[0],
                candidateRotations[1],
                placementReach()
        );
        return isMatchingPlacementHit(hit, target);
    }

    private static Vec3 offsetPlacementFaceHit(Vec3 hitPos, Direction side, double offsetA, double offsetB) {
        return switch (side.getAxis()) {
            case X -> hitPos.add(0.0D, offsetA, offsetB);
            case Y -> hitPos.add(offsetA, 0.0D, offsetB);
            case Z -> hitPos.add(offsetA, offsetB, 0.0D);
        };
    }

    private static Vec3 clampedPlacementFaceHit(Vec3 hitPos, BlockPos neighbour, Direction side) {
        double inset = MATH_SAFE_HIT_INSET + MATH_ALIGNED_RAY_EPSILON * 2.0D;
        double x = Math.clamp(hitPos.x, neighbour.getX() + inset, neighbour.getX() + 1.0D - inset);
        double y = Math.clamp(hitPos.y, neighbour.getY() + inset, neighbour.getY() + 1.0D - inset);
        double z = Math.clamp(hitPos.z, neighbour.getZ() + inset, neighbour.getZ() + 1.0D - inset);

        if (side == Direction.EAST)
            x = neighbour.getX() + 1.0D;
        else if (side == Direction.WEST)
            x = neighbour.getX();
        else if (side == Direction.UP)
            y = neighbour.getY() + 1.0D;
        else if (side == Direction.DOWN)
            y = neighbour.getY();
        else if (side == Direction.SOUTH)
            z = neighbour.getZ() + 1.0D;
        else if (side == Direction.NORTH)
            z = neighbour.getZ();

        return new Vec3(x, y, z);
    }

    private static double humanizedMathAimRadius(net.minecraft.client.player.LocalPlayer player) {
        double radius = player.onGround() ? MATH_HUMAN_AIM_GROUND_RADIUS : MATH_HUMAN_AIM_AIR_RADIUS;
        double horizontalSpeed = MovementUtil.getSpeed(
                player.getDeltaMovement().x,
                player.getDeltaMovement().z
        );
        double movementScale = 1.0D - Math.clamp(horizontalSpeed / 0.28D, 0.0D, 1.0D) * 0.45D;
        if (isTellyMode())
            movementScale *= 0.75D;
        return radius * movementScale;
    }

    private static double triangularRandomOffset(double radius) {
        return (RandomUtil.nextDouble(-radius, radius) + RandomUtil.nextDouble(-radius, radius)) * 0.5D;
    }

    private float[] humanizedMathRotationSpeeds(float targetYaw, float targetPitch) {
        var player = mc.player;
        int currentTick = player != null ? player.tickCount : 0;
        if (humanizedMathSpeedTick == currentTick
                && Float.isFinite(humanizedMathYawSpeed)
                && Float.isFinite(humanizedMathPitchSpeed))
            return new float[]{humanizedMathYawSpeed, humanizedMathPitchSpeed};

        if (!usesJitter()) {
            humanizedMathSpeedBias = 0.0F;
            humanizedMathSpeedBiasRefreshTick = Integer.MIN_VALUE;
        } else if (currentTick >= humanizedMathSpeedBiasRefreshTick) {
            humanizedMathSpeedBias = (RandomUtil.nextFloat(0.0F, 1.0F)
                    + RandomUtil.nextFloat(0.0F, 1.0F) - 1.0F) * MATH_HUMAN_SPEED_BIAS;
            humanizedMathSpeedBiasRefreshTick = currentTick + RandomUtil.nextInt(5, 11);
        }

        float yawMin = lowestRotationSpeed();
        float yawMax = highestRotationSpeed();
        float yawDifference = Math.abs(Mth.wrapDegrees(targetYaw - Client.rotationManager.getRotationYaw()));
        float desiredYawSpeed = humanizedDesiredRotationSpeed(
                yawMin, yawMax, yawDifference, 90.0F, 0.18F, humanizedMathSpeedBias
        );
        humanizedMathYawSpeed = approachHumanizedSpeed(
                humanizedMathYawSpeed,
                desiredYawSpeed,
                yawMin,
                Math.max(1.5F, (yawMax - yawMin) * 0.18F),
                Math.max(2.0F, (yawMax - yawMin) * 0.26F)
        );

        float[] pitchBounds = mathPitchSpeedBounds();
        float pitchDifference = Math.abs(targetPitch - Client.rotationManager.getRotationPitch());
        float desiredPitchSpeed = humanizedDesiredRotationSpeed(
                pitchBounds[0], pitchBounds[1], pitchDifference, 35.0F, 0.25F, humanizedMathSpeedBias
        );
        humanizedMathPitchSpeed = approachHumanizedSpeed(
                humanizedMathPitchSpeed,
                desiredPitchSpeed,
                pitchBounds[0],
                Math.max(0.75F, (pitchBounds[1] - pitchBounds[0]) * 0.22F),
                Math.max(1.0F, (pitchBounds[1] - pitchBounds[0]) * 0.32F)
        );
        humanizedMathSpeedTick = currentTick;
        return new float[]{humanizedMathYawSpeed, humanizedMathPitchSpeed};
    }

    private static float humanizedDesiredRotationSpeed(float min, float max, float difference,
                                                       float fullSpeedDifference, float minimumFraction,
                                                       float speedBias) {
        if (max <= 0.0F)
            return 0.0F;

        float progress = Math.clamp(difference / fullSpeedDifference, 0.0F, 1.0F);
        float easedProgress = progress * progress * (3.0F - 2.0F * progress);
        float fraction = minimumFraction + (1.0F - minimumFraction) * easedProgress
                + speedBias;
        return Math.clamp(min + (max - min) * fraction, min, max);
    }

    private static float approachHumanizedSpeed(float current, float target, float initial,
                                                float acceleration, float deceleration) {
        if (!Float.isFinite(current))
            current = initial;
        float difference = target - current;
        return current + Math.clamp(difference, -deceleration, acceleration);
    }

    private static float[] mathPitchSpeedBounds() {
        float min = lowestRotationSpeed();
        float max = highestRotationSpeed();
        float safeMax = Math.min(max, MATH_MAX_PITCH_SPEED);
        if (safeMax <= 0.0F)
            return new float[]{0.0F, 0.0F};

        float safeMin = min > MATH_MAX_PITCH_SPEED
                ? Math.min(12.0F, safeMax)
                : Math.min(min, safeMax);
        safeMin = Math.max(Math.min(1.0F, safeMax), safeMin);
        return new float[]{safeMin, safeMax};
    }

    private void resetRotationHumanization() {
        humanizedMathAimTarget = null;
        humanizedMathAimPos = null;
        humanizedMathAimRefreshTick = Integer.MIN_VALUE;
        humanizedMathSpeedTick = Integer.MIN_VALUE;
        humanizedMathSpeedBiasRefreshTick = Integer.MIN_VALUE;
        humanizedMathYawSpeed = Float.NaN;
        humanizedMathPitchSpeed = Float.NaN;
        humanizedMathSpeedBias = 0.0F;
        rotationSpeedJitter.reset();
        mathPitchSpeedJitter.reset();
    }

    private float getScaffoldMovementDirection() {
        var player = mc.player;
        if (player == null) return 0.0f;

        if (MovementFix.shouldFixMovement())
            return MovementUtil.getMovementDirection(player.getYRot(), MovementFix.getRawInput());

        return MovementUtil.getPlayerDirection();
    }

    private Float scaffoldInputDirection() {
        var player = mc.player;
        if (player == null)
            return null;

        Input input;
        if (ModuleManager.getModuleState(MovementFix.class)) {
            input = MovementFix.getRawInput();
            if (!isMovingInput(input) && !MovementFix.shouldFixMovement())
                input = player.input != null ? player.input.keyPresses : Input.EMPTY;
        } else {
            input = player.input != null ? player.input.keyPresses : Input.EMPTY;
        }

        return isMovingInput(input) ? MovementUtil.getMovementDirection(player.getYRot(), input) : null;
    }

    private void rotateScaffold(float yaw, float pitch, float speed) {
        rotateScaffold(yaw, pitch, speed, speed);
    }

    private void rotateScaffold(float yaw, float pitch, float yawSpeed, float pitchSpeed) {
        if (usesRecordedRotation() && rotationMode.get().equalsIgnoreCase("math") && !isDownScaffoldActive())
            Client.rotationManager.startRecordedRotation(yaw, pitch, MATH_MAX_PITCH_SPEED);
        else if (usesRecordedRotation())
            Client.rotationManager.startRecordedRotation(yaw, pitch);
        else
            Client.rotationManager.startRotation(yaw, pitch, yawSpeed, pitchSpeed);
    }

    private void faceHitPos(Vec3 hitPos, float speed) {
        float[] rotations = rotationsToHitPos(hitPos);
        if (rotationMode.get().equalsIgnoreCase("math") && !isDownScaffoldActive())
            rotateScaffold(rotations[0], rotations[1], speed, getMathPitchRotationSpeed());
        else
            rotateScaffold(rotations[0], rotations[1], speed);
    }

    private float[] rotationsToHitPos(Vec3 hitPos) {
        var player = mc.player;
        if (player == null) return new float[]{0.0f, 0.0f};

        Vec3 diff = hitPos.subtract(player.getEyePosition());
        double xzDist = Math.sqrt(diff.x * diff.x + diff.z * diff.z);

        float yaw = (float) (Mth.atan2(-diff.x, diff.z) * (180.0 / Math.PI));
        float pitch = (float) (-(Mth.atan2(diff.y, xzDist) * (180.0 / Math.PI)));

        yaw = Mth.wrapDegrees(yaw);
        pitch = Math.clamp(pitch, -90.0f, 90.0f);

        return new float[]{yaw, pitch};
    }

    private void selectSlot(int slot) {
        var player = mc.player;
        if (player == null) return;
        if (slot < 0 || slot > 8 || player.getInventory().getSelectedSlot() == slot) return;
        player.getInventory().setSelectedSlot(slot);
    }

    private Integer findBlockSlot(Container inv) {
        var player = mc.player;
        if (player != null && predictedSlotCount(player.getInventory(), OFFHAND_SLOT) > 0)
            return OFFHAND_SLOT;

        Integer maxStackSlot = null;
        int maxStackSize = 0;

        for (int i = 0; i < Math.min(9, inv.getContainerSize()); i++) {
            int count = predictedSlotCount(inv, i);
            if (count > 0) {
                if (intelligentPicker.get()) {
                    if (count > maxStackSize) {
                        maxStackSize = count;
                        maxStackSlot = i;
                    }
                } else return i;
            }
        }

        return maxStackSlot;
    }

    private boolean hasAroundBlock() {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null) return false;
        BlockPos base = player.blockPosition();

        for (int dy = 0; dy >= -2; dy--) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (isScaffoldSupport(level.getBlockState(base.offset(dx, dy, dz))))
                        return true;
                }
            }
        }

        return false;
    }

    private static boolean isPhysicalKeyDown(String keyName) {
        return InputConstants.isKeyDown(InputConstants.getKey(keyName).getValue());
    }

    public static boolean shouldSuppressTellyNormalJumpSprintHook() {
        Scaffold scaffold = ModuleManager.getModule(Scaffold.class);
        return scaffold != null && scaffold.isFunctional() && scaffold.shouldSuppressTellyNormalJumpSprint();
    }

    public static boolean getWasTowering() {
        return wasTowering;
    }

}
