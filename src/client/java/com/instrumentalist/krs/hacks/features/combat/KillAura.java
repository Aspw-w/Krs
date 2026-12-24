package com.instrumentalist.krs.hacks.features.combat;

import com.instrumentalist.krs.hacks.features.exploit.Teleportation;

import java.util.ArrayDeque;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.client.Minecraft;
import com.instrumentalist.krs.events.features.MotionEvent;
import com.instrumentalist.krs.events.features.MoveEvent;
import com.instrumentalist.krs.events.features.TickEvent;
import com.instrumentalist.krs.utils.render.RenderColors;
import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.HandleInputEvent;
import com.instrumentalist.krs.events.features.Render3DEvent;
import com.instrumentalist.krs.events.features.SendPacketEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.movement.NoSlow;
import com.instrumentalist.krs.utils.entity.EntityExtension;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.math.BehaviorUtils;
import com.instrumentalist.krs.utils.math.RandomUtil;
import com.instrumentalist.krs.utils.math.ToolUtil;
import com.instrumentalist.krs.utils.packet.BlinkUtil;
import com.instrumentalist.krs.utils.packet.PacketUtil;
import com.instrumentalist.krs.utils.pathfinder.MainPathFinder;
import com.instrumentalist.krs.utils.value.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.core.Direction;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.render.PathLines;
import com.instrumentalist.krs.utils.render.RenderUtil;

import java.util.*;

public class KillAura extends Module {
    private static final int RANDOM_TP_ATTEMPTS = 32;
    private static final int[] RANDOM_TP_VERTICAL_OFFSETS = {0, 1, -1, 2, -2};
    private static final double RANDOM_TP_COLLISION_MARGIN = 0.05D;
    private static final double WURST_TP_MAX_SEGMENT = 8.0D;
    private static final double WURST_TP_SWEEP_STEP = 0.25D;
    private static final double WURST_TP_REACH_RADIUS_MARGIN = 0.5D;
    private static final int WURST_TP_REACH_ANGLE_STEPS = 12;
    private static final double WURST_TP_REACH_ANGLE_STEP = Math.PI / 12.0D;
    private static final int WURST_TP_PATH_ATTEMPTS = 4;
    private static final int WURST_TP_MAX_DESTINATIONS = 24;
    private static final double[] SMART_ROTATION_OFFSETS = {
            0.0D, 0.03125D, 0.0625D, 0.09375D,
            0.125D, 0.15625D, 0.1875D, 0.21875D,
            0.25D, 0.28125D, 0.3125D, 0.34375D,
            0.375D, 0.40625D, 0.4375D, 0.46875D,
            0.5D, 0.53125D, 0.5625D, 0.59375D,
            0.625D, 0.65625D, 0.6875D, 0.71875D,
            0.75D, 0.78125D, 0.8125D, 0.84375D,
            0.875D, 0.90625D, 0.9375D, 0.96875D,
            1.0D
    };

    public KillAura() {
        super("Kill Aura", ModuleCategory.Combat, Keys.KEY_UNKNOWN, false, true);
    }

    @Setting
    private final ListValue targetMode = new ListValue(
            "Target Mode",
            new String[]{"Single", "Multi"},
            "Single"
    );

    @Setting
    private final IntValue maxTargets = new IntValue(
            "Max Targets",
            3,
            2,
            10,
            () -> targetMode.get().equalsIgnoreCase("multi")
    );

    @Setting
    private final FloatValue targetRange = new FloatValue(
            "Target Range",
            4f,
            0f,
            8f,
            "m"
    );

    @Setting
    public static final FloatValue attackRange = new FloatValue(
            "Attack Range",
            3f,
            0f,
            6f,
            "m"
    );

    @Setting
    private final ListValue apsMode = new ListValue(
            "APS Mode",
            new String[]{"Cooldown", "Randomized CPS", "Hurt Math", "No Delay"},
            "Cooldown"
    );

    @Setting
    private final BooleanValue quickCooldown = new BooleanValue(
            "Quick Cooldown",
            true,
            () -> apsMode.get().equalsIgnoreCase("cooldown")
    );

    @Setting
    private final IntValue maxCps = new IntValue(
            "Max CPS",
            12,
            1,
            20,
            () -> apsMode.get().equalsIgnoreCase("randomized cps")
    );

    @Setting
    private final IntValue minCps = new IntValue(
            "Min CPS",
            6,
            1,
            20,
            () -> apsMode.get().equalsIgnoreCase("randomized cps")
    );

    @Setting
    private final ListValue swingOrderMode = new ListValue(
            "Swing Order Mode",
            new String[]{"1.8", "1.9.x", "No Order"},
            "1.9.x"
    );

    @Setting
    public static final ListValue autoBlockMode = new ListValue(
            "Auto Block Mode",
            new String[]{"Vanilla", "Blink1", "Hypixel NCP", "Lag1", "Lag2", "Lag3", "Lag4", "Swap", "Legit", "Interact1", "Interact2", "Basic", "Spoof", "Delayed", "Post Attack", "1.8", "1.8 Full", "No Order"},
            "No Order"
    );

    @Setting
    private final IntValue lagBlockTicks = new IntValue(
            "Lag Block Ticks",
            1,
            1,
            20,
            () -> autoBlockMode.get().equalsIgnoreCase("lag4")
    );

    @Setting
    private final IntValue lagDelay = new IntValue(
            "Lag Delay",
            150,
            50,
            1000,
            "ms",
            () -> autoBlockMode.get().equalsIgnoreCase("lag4")
    );

    @Setting
    public static final BooleanValue rotations = new BooleanValue(
            "Rotations",
            true
    );

    @Setting
    private static final BooleanValue undetectableRotating = new BooleanValue(
            "Undetectable Rotating",
            false,
            rotations::get
    );

    @Setting
    private final FloatValue maxRotationSpeed = new FloatValue(
            "Max Rotation Speed",
            60f,
            1f,
            180f,
            () -> rotations.get() && !undetectableRotating.get()
    );

    @Setting
    private final FloatValue minRotationSpeed = new FloatValue(
            "Min Rotation Speed",
            40f,
            1f,
            180f,
            () -> rotations.get() && !undetectableRotating.get()
    );

    @Setting
    private final BooleanValue noHitCheck = new BooleanValue(
            "No Hit Check",
            false,
            rotations::get
    );

    @Setting
    private final BooleanValue throughWalls = new BooleanValue(
            "Through Walls",
            true
    );

    @Setting
    private final BooleanValue onlyPlayers = new BooleanValue(
            "Only Players",
            false
    );

    @Setting
    private final BooleanValue visualSwing = new BooleanValue(
            "Visual Swing",
            false
    );

    @Setting
    private final BooleanValue additionalParticles = new BooleanValue(
            "Additional Particles",
            true
    );

    @Setting
    private final BooleanValue targetPrediction = new BooleanValue(
            "Target Prediction",
            true
    );

    @Setting
    private final BooleanValue targetPredictionLines = new BooleanValue(
            "Target Prediction Lines",
            false,
            targetPrediction::get
    );

    @Setting
    private final BooleanValue shieldBreaker = new BooleanValue(
            "Shield Breaker",
            false
    );

    @Setting
    private final BooleanValue projectiles = new BooleanValue(
            "Projectiles",
            false
    );

    @Setting
    private final BooleanValue projectileThrowables = new BooleanValue(
            "Snowballs & Eggs",
            true,
            projectiles::get
    );

    @Setting
    private final BooleanValue projectileRod = new BooleanValue(
            "Fishing Rod",
            true,
            projectiles::get
    );

    @Setting
    private final BooleanValue projectileBow = new BooleanValue(
            "Bow",
            true,
            projectiles::get
    );

    @Setting
    private final FloatValue projectileRange = new FloatValue(
            "Projectile Range",
            20f,
            6f,
            50f,
            "m",
            projectiles::get
    );

    @Setting
    private final IntValue bowCharge = new IntValue(
            "Bow Charge",
            6,
            3,
            20,
            "ticks",
            () -> projectiles.get() && projectileBow.get()
    );

    @Setting
    public static final BooleanValue tpReach = new BooleanValue(
            "TP Reach",
            false
    );

    @Setting
    private final BooleanValue tpIgnoreVoidTargets = new BooleanValue(
            "TP Ignore Void Targets",
            false,
            tpReach::get
    );

    @Setting
    public static final BooleanValue wurstTpReach = new BooleanValue(
            "Wurst TP Reach",
            false,
            tpReach::get
    );

    @Setting
    public static final BooleanValue randomTp = new BooleanValue(
            "Random TP",
            false
    );

    @Setting
    public static final BooleanValue wurstRandomTp = new BooleanValue(
            "Wurst Random TP",
            false,
            randomTp::get
    );

    @Setting
    private final FloatValue tpExtendedReach = new FloatValue(
            "TP Extended Reach",
            40f,
            0f,
            200f,
            "m",
            tpReach::get
    );

    @Setting
    private final BooleanValue adaptiveTpTicks = new BooleanValue(
            "Adaptive TP Ticks",
            true,
            () -> tpReach.get() || randomTp.get()
    );

    @Setting
    private final IntValue tpTicks = new IntValue(
            "TP Ticks",
            0,
            0,
            60,
            "tick",
            () -> (tpReach.get() || randomTp.get()) && !adaptiveTpTicks.get()
    );

    @Setting
    private final BooleanValue tpBack = new BooleanValue(
            "TP Back",
            true,
            () -> usesPacketTpReach() || usesPacketRandomTp()
    );

    @Setting
    private final BooleanValue tpOnGroundPacket = new BooleanValue(
            "TP OnGround Packet",
            true,
            () -> usesPacketTpReach() || usesPacketRandomTp()
    );

    @Setting
    private final BooleanValue tpLines = new BooleanValue(
            "TP Lines",
            false,
            () -> usesPacketTpReach() || usesPacketRandomTp()
    );

    @Setting
    private final TextValue preferTargetId = new TextValue("Prefer Target ID", "1zun4");

    @Setting
    public static final BooleanValue targetStrafe = new BooleanValue("Target Strafe", false);

    @Setting
    public static final FloatValue strafeDistance = new FloatValue("Strafe Distance", 1f, 0.3f, 8f, "m", targetStrafe::get);

    @Setting
    public static final BooleanValue strafeJumpOnly = new BooleanValue("Strafe Jump Only", true, targetStrafe::get);

    @Setting
    public static final BooleanValue strafeTargetPrediction = new BooleanValue("Strafe Target Prediction", true, targetStrafe::get);

    @Setting
    public static final BooleanValue strafeRing = new BooleanValue("Strafe Ring", false, targetStrafe::get);

    public static Entity closestEntity = null;
    private static final Object PREDICTION_LINE = new Object();
    private static final int PREDICTION_TICKS = 10;
    private static final double PREDICTION_GRAVITY = 0.08D;
    private static final double PREDICTION_VERTICAL_DRAG = 0.98D;
    private static final double PREDICTION_MIN_DISTANCE_SQUARED = 0.15D * 0.15D;
    private static final double AIM_LEAD_TICKS = 2.0D;
    private static final double AIM_LEAD_MIN_VELOCITY_SQUARED = 0.01D * 0.01D;
    private static final float AIM_LEAD_MAX_DEGREES = 15.0f;
    private static final float[] AIM_LEAD_SCALES = {1.0f, 0.5f, 0.25f};
    private float appliedAimLeadYaw;
    private float appliedAimLeadPitch;
    private final ArrayList<Vec3> predictionPoints = new ArrayList<>(PREDICTION_TICKS + 1);
    public static final List<Entity> multiTargets = new ArrayList<>();
    private final ArrayList<TargetCandidate> targetCandidateBuffer = new ArrayList<>();
    private final ArrayList<TargetCandidate> targetCandidatePool = new ArrayList<>();
    private int targetCandidatePoolCursor;
    private PendingTeleportSequence pendingTeleportSequence;
    private boolean sendingTeleportSequencePacket;
    private ArrayList<Vec3> wurstRoute;
    private Entity wurstRouteTarget;
    private int wurstRouteTicksLeft;
    private boolean wurstHoldY;
    private static final int SHIELD_BREAK_RETRY_TICKS = 10;
    private int lastShieldBreakTargetId = -1;
    private final KillAuraProjectiles projectileAttacker = new KillAuraProjectiles();
    private int lastShieldBreakTick = Integer.MIN_VALUE;
    private int shieldBreakRestoreSlot = -1;
    private int shieldBreakerSlot = -1;
    private int shieldBreakSwapTick = Integer.MIN_VALUE;
    private static boolean localAttack;

    private long lastAttackTime = 0;
    private int randomDelay = 0;
    private int abTick = 0;
    private int blockTick = 0;
    private boolean wasBlinking = false;
    private boolean wasPacketBlocking = false;
    private boolean wasBlocking = false;
    private boolean heldLegacyBlock = false;
    public static boolean isBlocking = false;
    private final TimedBlockHandler timedBlock = new TimedBlockHandler();
    private boolean timedBlockActive = false;

    private static final class TargetCandidate {
        private Entity entity;
        private double squaredDistance;
        private boolean preferred;

        private TargetCandidate set(Entity entity, double squaredDistance, boolean preferred) {
            this.entity = entity;
            this.squaredDistance = squaredDistance;
            this.preferred = preferred;
            return this;
        }

        private Entity entity() {
            return entity;
        }

        private double squaredDistance() {
            return squaredDistance;
        }

        private boolean preferred() {
            return preferred;
        }
    }

    private record SmartRotationTarget(float yaw, float pitch) {
    }

    private interface TeleportStep {
    }

    private record TeleportMoveStep(Vec3 position) implements TeleportStep {
    }

    private record TeleportGoStep(Entity target, boolean preferRandom, boolean requiresPath,
                                 Vec3 plannedFrom, ArrayList<Vec3> plannedPath) implements TeleportStep {
    }

    private record TeleportReturnStep(int estimatedPackets) implements TeleportStep {
    }

    private record TeleportAttackStep(Entity target, boolean moveClientToArrival, boolean local) implements TeleportStep {
    }

    private record ResolvedTeleportPath(Vec3 arrivalPosition, ArrayList<Vec3> positions) {
    }

    private static final class PendingTeleportSequence {
        private final ArrayList<TeleportStep> steps;
        private final ArrayList<Vec3> sentPositions = new ArrayList<>();
        private int totalMovePackets;
        private final int totalTicks;
        private final String swingMode;
        private final String autoBlockMode;
        private final float yaw;
        private final float pitch;
        private final Entity blockTarget;
        private final boolean canAutoBlock;
        private final boolean onGround;
        private final boolean horizontalCollision;
        private Vec3 lastSentPosition;
        private Entity pathTarget;
        private ArrayList<Vec3> returnPath;
        private int returnPathIndex;
        private final int packetsPerTick;
        private int nextStep;
        private int sentMovePackets;
        private int tickStartPackets;
        private int elapsedTicks;

        private PendingTeleportSequence(ArrayList<TeleportStep> steps, int totalMovePackets, int totalTicks,
                                        int packetsPerTick,
                                        String swingMode, String autoBlockMode, float yaw, float pitch,
                                        Entity blockTarget, boolean canAutoBlock, boolean onGround,
                                        boolean horizontalCollision, Vec3 lastSentPosition) {
            this.steps = steps;
            this.totalMovePackets = totalMovePackets;
            this.totalTicks = totalTicks;
            this.packetsPerTick = packetsPerTick;
            this.swingMode = swingMode;
            this.autoBlockMode = autoBlockMode;
            this.yaw = yaw;
            this.pitch = pitch;
            this.blockTarget = blockTarget;
            this.canAutoBlock = canAutoBlock;
            this.onGround = onGround;
            this.horizontalCollision = horizontalCollision;
            this.lastSentPosition = lastSentPosition;
        }
    }

    private float getRealTargetReach() {
        float reach = targetRange.get();

        if (mc.player.isCreative() && reach <= 4.5f)
            reach += 1.5f;

        if (tpReach.get())
            reach += tpExtendedReach.get();

        return reach;
    }

    private float getRealAttackReach() {
        float reach = attackRange.get();

        if (mc.player.isCreative() && reach <= 4.5f)
            reach += 1.5f;

        if (tpReach.get())
            reach += tpExtendedReach.get();

        return reach;
    }

    private float getRotationSpeed() {
        if (usesRecordedRotation())
            return Client.rotationManager.aimHistory.speed();

        float min = Math.min(minRotationSpeed.get(), maxRotationSpeed.get());
        float max = Math.max(minRotationSpeed.get(), maxRotationSpeed.get());
        return RandomUtil.nextFloat(min, max);
    }

    private boolean usesRecordedRotation() {
        return undetectableRotating.get() && Client.rotationManager.aimHistory.isReady();
    }

    @Override
    public boolean isFunctional() {
        return super.isFunctional()
                && (!usesUndetectableRotating() || Client.rotationManager.aimHistory.isReady());
    }

    public static boolean usesUndetectableRotating() {
        return rotations.get() && undetectableRotating.get();
    }

    @Override
    public String tag() {
        if (apsMode.get().equalsIgnoreCase("randomized cps"))
            return minCps.get() + "-" + maxCps.get();
        else return apsMode.get();
    }

    @Override
    public void onDisable() {
        TargetStrafe.disable();
        projectileAttacker.reset(true);
        restoreShieldBreakSlot(true);
        cancelPendingTeleportSequence();
        PathLines.hide(this, PREDICTION_LINE);

        if (mc.player != null)
            resetPacketUnblocking();

        wasPacketBlocking = false;

        reset();
        timedBlock.reset(autoBlockMode.get().toLowerCase(Locale.ROOT));
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onWorld(WorldEvent event) {
        TargetStrafe.resetSteering();
        timedBlock.flushDelay();
    }

    @Override
    public void onTick(TickEvent event) {
        timedBlock.releaseDuePackets();
    }

    @Override
    public void onMotion(MotionEvent event) {
        if (event.post)
            return;
        String mode = autoBlockMode.get().toLowerCase(Locale.ROOT);
        if (!TimedBlockHandler.usesMotion(mode))
            return;
        boolean shouldBlock = closestEntity != null && timedBlockActive;
        timedBlock.tick(mode, shouldBlock, lagBlockTicks.get(), lagDelay.get());
    }

    @Override
    public void onMove(MoveEvent event) {
        if (!wurstHoldY || mc.player == null)
            return;

        if (closestEntity == null || !usesWurstRandomTp() && !usesWurstTpReach()) {
            wurstHoldY = false;
            return;
        }

        event.y = 0.0D;
        Vec3 motion = mc.player.getDeltaMovement();
        mc.player.setDeltaMovement(motion.x, 0.0D, motion.z);
    }

    @Override
    public void onSendPacket(SendPacketEvent event) {
        if (timedBlock.handleOutgoing(event.packet, autoBlockMode.get().toLowerCase(Locale.ROOT), closestEntity != null)) {
            event.cancel();
            return;
        }
        if (pendingTeleportSequence != null
                && !sendingTeleportSequencePacket
                && event.packet instanceof ServerboundMovePlayerPacket)
            event.cancel();
    }

    @Override
    public void onHandleInput(HandleInputEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            pendingTeleportSequence = null;
            sendingTeleportSequencePacket = false;
            return;
        }

        restoreShieldBreakSlot(false);

        if (!isFunctional()) {
            projectileAttacker.reset(true);
            reset();
            return;
        }

        if (mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            reset();
            return;
        }

        if (BehaviorUtils.noKillAura || mc.player.isSpectator()) {
            reset();
            return;
        }

        if (pendingTeleportSequence != null && !usesPacketTpReach() && !usesPacketRandomTp()) {
            reset();
            return;
        }

        boolean spreadingTeleport = pendingTeleportSequence != null;

        float realTargetReach = getRealTargetReach();
        float realAttackReach = getRealAttackReach();

        if (projectiles.get()) {
            if (!spreadingTeleport && !wasBlocking
                    && projectileAttacker.tick(projectileThrowables.get(), projectileBow.get(), projectileRod.get(), projectileRange.get(),
                    bowCharge.get(), realAttackReach, onlyPlayers.get(), throughWalls.get(), getRotationSpeed()))
                return;
        } else {
            projectileAttacker.reset(true);
        }
        double realTargetReachSquared = square(realTargetReach);
        double realAttackReachSquared = square(realAttackReach);
        double baseAttackReachSquared = square(attackRange.get());
        boolean multiMode = targetMode.get().equalsIgnoreCase("multi");
        boolean canAttackThroughWalls = throughWalls.get();
        String preferredTarget = preferTargetId.get();
        int multiTargetLimit = multiMode ? maxTargets.get() : 0;
        ArrayList<TargetCandidate> candidates = multiMode ? targetCandidateBuffer : null;
        if (candidates != null)
            candidates.clear();
        targetCandidatePoolCursor = 0;
        TargetCandidate closest = null;
        boolean antiBotEnabled = ModuleManager.getModuleState(AntiBot.class);
        boolean teamsEnabled = ModuleManager.getModuleState(Teams.class);

        boolean onlyPlayerTargets = onlyPlayers.get();
        boolean ignoreVoidTargets = tpReach.get() && tpIgnoreVoidTargets.get();
        double voidLevel = mc.level.getMinY();
        Vec3 playerEyePos = mc.player.getEyePosition();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity livingEntity)
                    || livingEntity.isDeadOrDying()
                    || entity instanceof ArmorStand
                    || entity instanceof LocalPlayer
                    || onlyPlayerTargets && !(entity instanceof Player)) continue;

            double squaredDistance = EntityExtension.squaredBoxedDistanceTo(entity, playerEyePos);
            if (squaredDistance > realTargetReachSquared
                    || BehaviorUtils.isBot(livingEntity, antiBotEnabled)
                    || BehaviorUtils.isTeammate(livingEntity, teamsEnabled)
                    || ignoreVoidTargets && !entity.onGround() && EntityExtension.isFallingToVoid(entity, voidLevel, 0.0)) continue;

            TargetCandidate candidate = acquireTargetCandidate(
                    entity,
                    squaredDistance,
                    entity.getName().getString().equalsIgnoreCase(preferredTarget)
            );

            if (isBetterTarget(candidate, closest))
                closest = candidate;
            if (multiMode)
                insertBoundedTarget(candidates, candidate, multiTargetLimit);
        }

        if (closest == null) {
            if (spreadingTeleport) {
                advancePendingTeleportSequence();
                return;
            }

            if (autoBlockMode.get().equalsIgnoreCase("vanilla"))
                resetPacketUnblocking();

            reset();
            return;
        }

        if (closestEntity != closest.entity())
            clearAimLead();
        closestEntity = closest.entity();
        TargetStrafe.tickPrediction();

        boolean wurstTeleported = false;
        if (wurstRoute != null && (wurstRouteTarget != closestEntity || spreadingTeleport
                || !usesWurstRandomTp() && !usesWurstTpReach()))
            clearWurstRoute();
        if (wurstRoute != null) {
            wurstTeleported = advanceWurstRoute();
        } else if (!spreadingTeleport) {
            if (usesWurstRandomTp())
                wurstTeleported = wurstTeleport(resolveRandomTeleport(mc.player.position(), closestEntity, true));
            if (!wurstTeleported && usesWurstTpReach())
                wurstTeleported = wurstTeleport(resolveWurstReachRoute(closestEntity));
        }
        if (wurstTeleported) {
            wurstHoldY = true;
            Vec3 motion = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(motion.x, 0.0D, motion.z);
        }
        double closestSquaredDistance = wurstTeleported
                ? EntityExtension.squaredBoxedDistanceTo(closestEntity, mc.player.getEyePosition())
                : closest.squaredDistance();

        if (multiMode) {
            multiTargets.clear();
            int targetLimit = candidates.size();
            Vec3 attackEyePos = mc.player.getEyePosition();
            for (int i = 0; i < targetLimit; i++) {
                TargetCandidate candidate = candidates.get(i);
                Entity target = candidate.entity();
                double squaredDistance = wurstTeleported
                        ? EntityExtension.squaredBoxedDistanceTo(target, attackEyePos)
                        : candidate.squaredDistance();
                if (squaredDistance <= realAttackReachSquared && (canAttackThroughWalls || mc.player.hasLineOfSight(target)))
                    multiTargets.add(target);
            }
        } else {
            multiTargets.clear();
        }

        boolean canHitTargetAtRotation = false;
        if (rotations.get())
            canHitTargetAtRotation = faceSmartRotation(closestEntity, getRotationSpeed(), realTargetReach, canAttackThroughWalls);

        if (spreadingTeleport) {
            playVisualSwing(closestEntity);
            advancePendingTeleportSequence();
            return;
        }

        String currentAutoBlockMode = autoBlockMode.get().toLowerCase(Locale.ROOT);
        boolean autoBlock = isAutoBlockMode(currentAutoBlockMode);
        float yaw = rotations.get() ? Client.rotationManager.getRotationYaw() : mc.player.getYRot();
        float pitch = rotations.get() ? Client.rotationManager.getRotationPitch() : mc.player.getXRot();
        boolean hasTargetVisibility = mc.player.hasLineOfSight(closestEntity)
                || canHitTargetAtRotation
                || Client.rotationManager.canHitEntityAtRotation(closestEntity, yaw, pitch, realTargetReach, false);
        boolean canAutoBlock = canAutoBlock(currentAutoBlockMode, canAttackThroughWalls || hasTargetVisibility);
        boolean canHitVisibleAtRotation = Client.rotationManager.canHitEntityAtRotation(
                closestEntity,
                yaw,
                pitch,
                realAttackReach,
                false
        );
        boolean canAttackTarget = closestSquaredDistance <= realAttackReachSquared
                && (canAttackThroughWalls || hasTargetVisibility || canHitVisibleAtRotation);

        if (TimedBlockHandler.isMode(currentAutoBlockMode)) {
            timedBlockActive = timedBlock.shouldBlock(true, Math.sqrt(closestSquaredDistance), realTargetReach);
            if (!TimedBlockHandler.usesMotion(currentAutoBlockMode))
                timedBlock.tick(currentAutoBlockMode, timedBlockActive, lagBlockTicks.get(), lagDelay.get());
            if (TimedBlockHandler.LAG_1.equals(currentAutoBlockMode) && canAttackTarget
                    && ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem()))
                timedBlock.lag1Swing();
        } else {
            timedBlockActive = false;
        }

        if (!autoBlock && wasBlocking || !skipsLegacyUnblock(currentAutoBlockMode) && heldLegacyBlock)
            resetAutoBlock();

        if (autoBlock) {
            isBlocking = canAutoBlock || wasBlocking;

            if (!canAutoBlock) {
                resetAutoBlock();
            } else if (wasBlocking) {
                if (!canAttackTarget || !shouldFinishAutoBlock(currentAutoBlockMode, closestEntity)) {
                    blockTick++;
                    if (canAttackTarget)
                        playVisualSwing(closestEntity);
                    return;
                }

                finishAutoBlock(currentAutoBlockMode, yaw, pitch);
                if ("1.8".equals(currentAutoBlockMode)) {
                    playVisualSwing(closestEntity);
                    return;
                }
            }
        } else {
            isBlocking = true;
        }

        if (!canAttackTarget) {
            switch (currentAutoBlockMode) {
                case "vanilla":
                    resetPacketUnblocking();
                    break;

                case "blink1":
                    if (wasBlinking) {
                        BlinkUtil.INSTANCE.sync(true, true);
                        BlinkUtil.INSTANCE.stopBlink();
                        wasBlinking = false;
                    }
                    break;

                case "hypixel ncp":
                case "swap":
                case "legit":
                case "interact1":
                case "basic":
                case "interact2":
                case "spoof":
                case "delayed":
                case "1.8":
                case "1.8 full":
                    if (canAutoBlock)
                        startAutoBlock(currentAutoBlockMode, yaw, pitch, closestEntity, false);
                    break;
            }

            return;
        }

        boolean legacyAutoBlock = isLegacyAutoBlockMode(currentAutoBlockMode);
        boolean fullLegacyAutoBlock = "1.8 full".equals(currentAutoBlockMode);
        boolean canHitAtRotation = !rotations.get() || noHitCheck.get() || tpReach.get() || randomTp.get();
        if (!canHitAtRotation) {
            canHitAtRotation = canAttackThroughWalls
                    ? Client.rotationManager.canHitEntityAtRotation(closestEntity, yaw, pitch, realAttackReach, true)
                    : canHitVisibleAtRotation;
        }

        boolean attackReady = legacyAutoBlock && !canHitAtRotation
                ? isAttackReady(closestEntity)
                : attackCooldownMath(closestEntity);
        if (TimedBlockHandler.LAG_1.equals(currentAutoBlockMode))
            attackReady = timedBlock.lag1AttackReady();
        boolean shieldBreakOnly = false;
        if (!attackReady && canBreakShield(closestEntity)) {
            attackReady = true;
            shieldBreakOnly = true;
        }

        if (autoBlock && canAutoBlock && (!attackReady || !canHitAtRotation)
                && (!legacyAutoBlock || !attackReady && (fullLegacyAutoBlock || hasLegacyBlockWindow(closestEntity)))) {
            startAutoBlock(currentAutoBlockMode, yaw, pitch, closestEntity, false);
            playVisualSwing(closestEntity);
            return;
        }

        if (canHitAtRotation) {
            if (attackReady) {
                abTick++;

                switch (currentAutoBlockMode) {
                    case "vanilla":
                        if (mc.player.getOffhandItem().getItem() instanceof ShieldItem)
                            PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.OFF_HAND, 0, yaw, pitch));
                        else if (ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem()) && !wasPacketBlocking)
                            PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, yaw, pitch));
                        break;

                    case "blink1":
                        if (ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem()) && abTick >= 1) {
                            BlinkUtil.INSTANCE.doBlink();
                            PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, yaw, pitch));
                            wasBlinking = true;
                        }
                        break;
                }

                ArrayList<Entity> attackTargets = new ArrayList<>(multiMode ? multiTargets.size() : 1);
                switch (targetMode.get().toLowerCase(Locale.ROOT)) {
                    case "single":
                        attackTargets.add(closestEntity);
                        break;

                    case "multi":
                        attackTargets.addAll(multiTargets);
                        break;
                }

                if (shieldBreakOnly)
                    attackTargets.removeIf(target -> !canBreakShield(target));
                else if (shieldBreaker.get())
                    attackTargets.sort(Comparator.comparing(this::canBreakShield));

                if (startSpreadTeleportSequence(
                        attackTargets,
                        baseAttackReachSquared,
                        currentAutoBlockMode,
                        yaw,
                        pitch,
                        closestEntity,
                        canAutoBlock
                )) return;

                for (Entity target : attackTargets) {
                    double squaredDistance = EntityExtension.squaredBoxedDistanceTo(target, mc.player);
                    boolean needsExtendedTeleport = squaredDistance >= baseAttackReachSquared;
                    attackToEntity(target, needsExtendedTeleport);
                }

                finishAttackCycle(currentAutoBlockMode, yaw, pitch, closestEntity, canAutoBlock);
            } else {
                playVisualSwing(closestEntity);
            }
        } else {
            playVisualSwing(closestEntity);
        }
    }

    private void playVisualSwing(Entity target) {
        if (!visualSwing.get())
            return;

        PlayerUtil.INSTANCE.swingHandWithoutPacket(InteractionHand.MAIN_HAND);
        renderParticles(target);
    }

    private void finishAttackCycle(String autoBlockMode, float yaw, float pitch, Entity blockTarget, boolean canAutoBlock) {
        switch (autoBlockMode) {
            case "vanilla":
                if (mc.player.getOffhandItem().getItem() instanceof ShieldItem)
                    PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.OFF_HAND, 0, yaw, pitch));
                else if (ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem()) && wasPacketBlocking)
                    PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, yaw, pitch));
                wasPacketBlocking = true;
                break;

            case "blink1":
                if (ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem()) && abTick >= 1) {
                    BlinkUtil.INSTANCE.sync(true, true);
                    PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, yaw, pitch));
                    BlinkUtil.INSTANCE.stopBlink();
                    abTick = 0;
                }
                break;

            case "hypixel ncp":
            case "swap":
            case "legit":
            case "interact1":
            case "basic":
            case "interact2":
            case "spoof":
            case "delayed":
            case "post attack":
                if (canAutoBlock)
                    startAutoBlock(autoBlockMode, yaw, pitch, blockTarget, true);
                break;

            case "1.8":
                if (canAutoBlock && hasLegacyBlockWindow(blockTarget))
                    startAutoBlock(autoBlockMode, yaw, pitch, blockTarget, true);
                break;

            case "1.8 full":
                if (canAutoBlock)
                    startAutoBlock(autoBlockMode, yaw, pitch, blockTarget, true);
                break;
        }
    }

    private boolean hasLegacyBlockWindow(Entity target) {
        return ticksUntilAttackReady(target) >= 2;
    }

    private int ticksUntilAttackReady(Entity target) {
        switch (apsMode.get().toLowerCase(Locale.ROOT)) {
            case "cooldown": {
                float threshold = quickCooldown.get() ? 0.8f : 1f;
                for (int ticks = 0; ticks < 100; ticks++) {
                    if (mc.player.getAttackStrengthScale(ticks) >= threshold)
                        return ticks;
                }
                return 100;
            }

            case "randomized cps": {
                if (lastAttackTime == 0)
                    return 0;

                long remaining = lastAttackTime + randomDelay - System.currentTimeMillis();
                return remaining <= 0 ? 0 : (int) ((remaining + 49L) / 50L);
            }

            case "hurt math":
                return target instanceof LivingEntity livingEntity ? Math.max(0, livingEntity.hurtTime - 5) : 0;

            default:
                return 0;
        }
    }

    private static int compareTargets(TargetCandidate first, TargetCandidate second) {
        if (first.preferred() != second.preferred())
            return first.preferred() ? -1 : 1;

        return Double.compare(first.squaredDistance(), second.squaredDistance());
    }

    public static double square(double value) {
        return value * value;
    }

    private static boolean isBetterTarget(TargetCandidate candidate, TargetCandidate currentBest) {
        return currentBest == null || compareTargets(candidate, currentBest) < 0;
    }

    private TargetCandidate acquireTargetCandidate(Entity entity, double squaredDistance, boolean preferred) {
        while (targetCandidatePool.size() <= targetCandidatePoolCursor)
            targetCandidatePool.add(new TargetCandidate());

        return targetCandidatePool.get(targetCandidatePoolCursor++).set(entity, squaredDistance, preferred);
    }

    private static void insertBoundedTarget(ArrayList<TargetCandidate> candidates, TargetCandidate candidate, int limit) {
        if (limit <= 0)
            return;

        int insertIndex = 0;
        int size = candidates.size();
        while (insertIndex < size && compareTargets(candidates.get(insertIndex), candidate) <= 0) {
            insertIndex++;
        }

        if (insertIndex >= limit)
            return;

        candidates.add(insertIndex, candidate);
        if (candidates.size() > limit)
            candidates.remove(candidates.size() - 1);
    }

    private void clearAimLead() {
        appliedAimLeadYaw = 0.0f;
        appliedAimLeadPitch = 0.0f;
    }

    private boolean faceSmartRotation(Entity target, float rotationSpeed, double maxRange, boolean ignoreBlocks) {
        float baseYaw = Mth.wrapDegrees(Client.rotationManager.getRotationYaw() - appliedAimLeadYaw);
        float basePitch = Math.clamp(Client.rotationManager.getRotationPitch() - appliedAimLeadPitch, -90.0f, 90.0f);
        clearAimLead();
        SmartRotationTarget rotationTarget = findSmartRotationTarget(target, maxRange, ignoreBlocks, baseYaw, basePitch);
        if (rotationTarget != null && targetPrediction.get())
            rotationTarget = applyAimLead(target, rotationTarget, maxRange, ignoreBlocks);

        if (rotationTarget == null) {
            Client.rotationManager.faceEntity(target, rotationSpeed, false, false, maxRange);
            return Client.rotationManager.canHitEntityAtRotation(
                    target,
                    Client.rotationManager.getRotationYaw(),
                    Client.rotationManager.getRotationPitch(),
                    maxRange,
                    ignoreBlocks
            );
        }

        if (usesRecordedRotation())
            Client.rotationManager.startRecordedRotation(rotationTarget.yaw(), rotationTarget.pitch());
        else
            Client.rotationManager.startRotation(rotationTarget.yaw(), rotationTarget.pitch(), rotationSpeed);
        return Client.rotationManager.canHitEntityAtRotation(
                target,
                Client.rotationManager.getRotationYaw(),
                Client.rotationManager.getRotationPitch(),
                maxRange,
                ignoreBlocks
        );
    }

    private SmartRotationTarget applyAimLead(Entity target, SmartRotationTarget rotationTarget, double maxRange, boolean ignoreBlocks) {
        var player = mc.player;
        if (player == null)
            return rotationTarget;

        double velocityX = target.getX() - target.xo;
        double velocityZ = target.getZ() - target.zo;
        if (velocityX * velocityX + velocityZ * velocityZ < AIM_LEAD_MIN_VELOCITY_SQUARED)
            return rotationTarget;

        Vec3 eyesPos = player.getEyePosition();
        AABB box = target.getBoundingBox();
        double centerX = (box.minX + box.maxX) * 0.5D;
        double centerY = (box.minY + box.maxY) * 0.5D;
        double centerZ = (box.minZ + box.maxZ) * 0.5D;
        double leadX = centerX + velocityX * AIM_LEAD_TICKS;
        double leadZ = centerZ + velocityZ * AIM_LEAD_TICKS;
        float leadYaw = Mth.wrapDegrees(rotationYawTo(leadX, leadZ, eyesPos.x, eyesPos.z)
                - rotationYawTo(centerX, centerZ, eyesPos.x, eyesPos.z));
        float leadPitch = rotationPitchTo(leadX, centerY, leadZ, eyesPos.x, eyesPos.y, eyesPos.z)
                - rotationPitchTo(centerX, centerY, centerZ, eyesPos.x, eyesPos.y, eyesPos.z);
        leadYaw = Math.clamp(leadYaw, -AIM_LEAD_MAX_DEGREES, AIM_LEAD_MAX_DEGREES);
        leadPitch = Math.clamp(leadPitch, -AIM_LEAD_MAX_DEGREES, AIM_LEAD_MAX_DEGREES);

        for (float scale : AIM_LEAD_SCALES) {
            float yaw = Mth.wrapDegrees(rotationTarget.yaw() + leadYaw * scale);
            float pitch = Math.clamp(rotationTarget.pitch() + leadPitch * scale, -90.0f, 90.0f);
            if (!Client.rotationManager.canHitEntityAtRotation(target, yaw, pitch, maxRange, ignoreBlocks))
                continue;

            appliedAimLeadYaw = Mth.wrapDegrees(yaw - rotationTarget.yaw());
            appliedAimLeadPitch = pitch - rotationTarget.pitch();
            return new SmartRotationTarget(yaw, pitch);
        }

        return rotationTarget;
    }

    private SmartRotationTarget findSmartRotationTarget(Entity target, double maxRange, boolean ignoreBlocks,
                                                        float currentYaw, float currentPitch) {
        var player = mc.player;
        if (player == null || target == null)
            return null;

        Vec3 eyesPos = player.getEyePosition();
        double eyeX = eyesPos.x;
        double eyeY = eyesPos.y;
        double eyeZ = eyesPos.z;
        AABB box = target.getBoundingBox().inflate(0.1D, 0.1D, 0.1D);
        double centerX = (box.minX + box.maxX) * 0.5D;
        double centerY = (box.minY + box.maxY) * 0.5D;
        double centerZ = (box.minZ + box.maxZ) * 0.5D;
        float centerYaw = rotationYawTo(centerX, centerZ, eyeX, eyeZ);
        float centerPitch = rotationPitchTo(centerX, centerY, centerZ, eyeX, eyeY, eyeZ);
        boolean currentCanHit = Client.rotationManager.canHitEntityAtRotation(target, currentYaw, currentPitch, maxRange, ignoreBlocks);
        if (currentCanHit && rotationScore(centerYaw, centerPitch, currentYaw, currentPitch) <= 6.0D)
            return new SmartRotationTarget(currentYaw, currentPitch);

        if (Client.rotationManager.canHitEntityAtRotation(target, centerYaw, centerPitch, maxRange, ignoreBlocks))
            return new SmartRotationTarget(centerYaw, centerPitch);

        float bestYaw = 0.0f;
        float bestPitch = 0.0f;
        double bestScore = Double.MAX_VALUE;
        boolean foundTarget = false;

        // Prime the exact search with each face center. A good early result lets the
        // score lower-bound reject most of the 1/32-grid points before ray tracing.
        for (int fixedAxis = 0; fixedAxis < 3; fixedAxis++) {
            for (int fixedSide = 0; fixedSide < 2; fixedSide++) {
                double x = fixedAxis == 0 ? (fixedSide == 0 ? box.minX : box.maxX) : centerX;
                double y = fixedAxis == 1 ? (fixedSide == 0 ? box.minY : box.maxY) : centerY;
                double z = fixedAxis == 2 ? (fixedSide == 0 ? box.minZ : box.maxZ) : centerZ;
                float yaw = rotationYawTo(x, z, eyeX, eyeZ);
                float pitch = rotationPitchTo(x, y, z, eyeX, eyeY, eyeZ);
                double score = smartRotationScore(
                        x, y, z,
                        yaw, pitch,
                        currentYaw, currentPitch,
                        eyeX, eyeY, eyeZ,
                        box, centerX, centerY, centerZ,
                        currentCanHit
                );

                if (score < bestScore && Client.rotationManager.canHitEntityAtRotation(target, yaw, pitch, maxRange, ignoreBlocks)) {
                    bestScore = score;
                    bestYaw = yaw;
                    bestPitch = pitch;
                    foundTarget = true;
                }
            }
        }

        for (int fixedAxis = 0; fixedAxis < 3; fixedAxis++) {
            for (int fixedSide = 0; fixedSide < 2; fixedSide++) {
                double fixedOffset = fixedSide;
                for (double offsetA : SMART_ROTATION_OFFSETS) {
                    for (double offsetB : SMART_ROTATION_OFFSETS) {
                        double x = fixedAxis == 0 ? lerp(box.minX, box.maxX, fixedOffset) : lerp(box.minX, box.maxX, offsetA);
                        double y = fixedAxis == 1 ? lerp(box.minY, box.maxY, fixedOffset) : lerp(box.minY, box.maxY, fixedAxis == 0 ? offsetA : offsetB);
                        double z = fixedAxis == 2 ? lerp(box.minZ, box.maxZ, fixedOffset) : lerp(box.minZ, box.maxZ, offsetB);
                        float yaw = rotationYawTo(x, z, eyeX, eyeZ);
                        float pitch = rotationPitchTo(x, y, z, eyeX, eyeY, eyeZ);
                        double score = smartRotationScore(
                                x, y, z,
                                yaw, pitch,
                                currentYaw, currentPitch,
                                eyeX, eyeY, eyeZ,
                                box, centerX, centerY, centerZ,
                                currentCanHit
                        );

                        if (score >= bestScore
                                || !Client.rotationManager.canHitEntityAtRotation(target, yaw, pitch, maxRange, ignoreBlocks))
                            continue;

                        bestScore = score;
                        bestYaw = yaw;
                        bestPitch = pitch;
                        foundTarget = true;
                    }
                }
            }
        }

        return foundTarget ? new SmartRotationTarget(bestYaw, bestPitch) : null;
    }

    private static double lerp(double start, double end, double delta) {
        return start + (end - start) * delta;
    }

    private static double rotationScore(float yaw, float pitch, float currentYaw, float currentPitch) {
        return Math.abs(Mth.wrapDegrees(yaw - currentYaw)) + Math.abs(pitch - currentPitch);
    }

    private static double normalizedBoxCenterDistanceSqr(double hitX, double hitY, double hitZ,
                                                         AABB box, double centerX, double centerY, double centerZ) {
        double halfX = Math.max(1.0E-3D, (box.maxX - box.minX) * 0.5D);
        double halfY = Math.max(1.0E-3D, (box.maxY - box.minY) * 0.5D);
        double halfZ = Math.max(1.0E-3D, (box.maxZ - box.minZ) * 0.5D);
        double x = (hitX - centerX) / halfX;
        double y = (hitY - centerY) / halfY;
        double z = (hitZ - centerZ) / halfZ;

        return x * x + y * y + z * z;
    }

    private static double smartRotationScore(double hitX, double hitY, double hitZ,
                                             float yaw, float pitch, float currentYaw, float currentPitch,
                                             double eyeX, double eyeY, double eyeZ,
                                             AABB box, double centerX, double centerY, double centerZ,
                                             boolean currentCanHit) {
        double dx = hitX - eyeX;
        double dy = hitY - eyeY;
        double dz = hitZ - eyeZ;
        double distanceSqr = dx * dx + dy * dy + dz * dz;
        double centerScore = normalizedBoxCenterDistanceSqr(hitX, hitY, hitZ, box, centerX, centerY, centerZ);
        double score = rotationScore(yaw, pitch, currentYaw, currentPitch)
                + distanceSqr * 0.001D
                + centerScore * 0.02D;
        return currentCanHit ? score + centerScore * 1.5D : score;
    }

    private static float rotationYawTo(double hitX, double hitZ, double eyeX, double eyeZ) {
        return Mth.wrapDegrees((float) (Mth.atan2(-(hitX - eyeX), hitZ - eyeZ) * (180.0D / Math.PI)));
    }

    private static float rotationPitchTo(double hitX, double hitY, double hitZ,
                                         double eyeX, double eyeY, double eyeZ) {
        double diffX = hitX - eyeX;
        double diffY = hitY - eyeY;
        double diffZ = hitZ - eyeZ;
        double xzDist = Math.sqrt(diffX * diffX + diffZ * diffZ);
        float pitch = (float) (-(Mth.atan2(diffY, xzDist) * (180.0D / Math.PI)));
        return Math.clamp(pitch, -90.0f, 90.0f);
    }

    private void renderParticles(Entity target) {
        if (additionalParticles.get()) {
            mc.player.magicCrit(target);
            if (mc.player.getDeltaMovement().y < -0.08)
                mc.player.crit(target);
        }
    }

    private boolean attackCooldownMath(Entity target) {
        switch (apsMode.get().toLowerCase(Locale.ROOT)) {
            case "cooldown":
                return mc.player.getAttackStrengthScale(0f) >= (quickCooldown.get() ? 0.8f : 1f);

            case "randomized cps":
                long currentTime = System.currentTimeMillis();
                if (lastAttackTime == 0 || currentTime - lastAttackTime >= randomDelay) {
                    lastAttackTime = currentTime;
                    randomDelay = nextRandomizedCpsDelay();
                    return true;
                }
                break;

            case "no delay":
                return true;

            case "hurt math":
                return ((LivingEntity) target).hurtTime <= 5;
        }

        return false;
    }

    private int nextRandomizedCpsDelay() {
        int min = minCps.get();
        int max = maxCps.get();
        int lower = Math.min(min, max);
        int upper = Math.max(min, max);
        int cps = RandomUtil.nextInt(lower, upper + 1);

        return 1000 / cps;
    }

    private static boolean isAutoBlockMode(String mode) {
        if (mode == null) return false;

        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "hypixel ncp", "swap", "legit", "interact1", "interact2", "basic", "spoof", "delayed", "post attack", "1.8", "1.8 full" -> true;
            default -> false;
        };
    }

    private static boolean isLegacyAutoBlockMode(String mode) {
        if (mode == null) return false;

        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "1.8", "1.8 full" -> true;
            default -> false;
        };
    }

    private static boolean skipsLegacyUnblock(String mode) {
        if (mode == null) return false;

        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "1.8 full" -> true;
            default -> false;
        };
    }

    public static boolean shouldCancelUseItemOnWhileBlinking() {
        String mode = autoBlockMode.get();
        return mode.equalsIgnoreCase("vanilla")
                || mode.equalsIgnoreCase("blink1")
                || usesBlink(mode);
    }

    public static boolean isServerBlocking() {
        KillAura killAura = ModuleManager.getModule(KillAura.class);
        return killAura != null
                && ModuleManager.getModuleState(KillAura.class)
                && killAura.wasBlocking
                && mc.player != null
                && !mc.player.isUsingItem();
    }

    public static boolean isSendingSpreadTeleportPacket() {
        KillAura killAura = ModuleManager.getModule(KillAura.class);
        return killAura != null
                && killAura.pendingTeleportSequence != null
                && killAura.sendingTeleportSequencePacket;
    }

    public static boolean shouldSuppressMovementDuringSpreadTeleport() {
        KillAura killAura = ModuleManager.getModule(KillAura.class);
        return killAura != null
                && killAura.pendingTeleportSequence != null
                && !killAura.sendingTeleportSequencePacket;
    }

    private boolean canAutoBlock(String mode, boolean targetVisible) {
        return mc.player != null
                && targetVisible
                && (usesItemInteractionMode(mode)
                ? findBlockableHand() != null
                : ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem()));
    }

    private boolean startAutoBlock(String mode, float yaw, float pitch, Entity target, boolean attacked) {
        if (mc.player == null || wasBlocking)
            return false;

        InteractionHand blockHand = InteractionHand.MAIN_HAND;
        if (usesItemInteractionMode(mode)) {
            if (mc.player.isUsingItem())
                return false;

            blockHand = findBlockableHand();
            if (blockHand == null)
                return false;
        } else if (!ToolUtil.INSTANCE.isSword(mc.player.getMainHandItem())) {
            return false;
        }

        if ("swap".equals(mode) && findSwordSlot(mc.player.getInventory().getSelectedSlot()) == -1)
            return false;

        if ("post attack".equals(mode) && !attacked)
            return false;

        switch (mode) {
            case "interact1":
                sendInteractAutoBlock(target, yaw, pitch);
                break;

            case "basic":
                useItemStrictAutoBlock(blockHand);
                break;

            case "interact2":
                interactWithFacingAutoBlock(yaw, pitch, blockHand);
                break;

            case "1.8":
            case "1.8 full":
                sendLegacyAutoBlock(yaw, pitch);
                break;

            default:
                sendUseItemAutoBlock(yaw, pitch);
                break;
        }

        if ("spoof".equals(mode))
            spoofAutoBlockSlot();

        wasPacketBlocking = true;
        wasBlocking = true;
        heldLegacyBlock = false;
        blockTick = 1;

        if (usesBlink(mode)) {
            BlinkUtil.INSTANCE.doBlink();
            wasBlinking = true;
        }
        return true;
    }

    private boolean shouldFinishAutoBlock(String mode, Entity target) {
        if ("1.8 full".equals(mode))
            return isAttackReady(target);

        if (isLegacyAutoBlockMode(mode))
            return blockTick >= 1 && ticksUntilAttackReady(target) <= 1;

        int minimumTicks = "delayed".equals(mode) ? 2 : 1;
        return blockTick >= minimumTicks && isAttackReady(target);
    }

    private boolean isAttackReady(Entity target) {
        return switch (apsMode.get().toLowerCase(Locale.ROOT)) {
            case "cooldown" -> mc.player.getAttackStrengthScale(0f) >= (quickCooldown.get() ? 0.8f : 1f);
            case "randomized cps" -> lastAttackTime == 0 || System.currentTimeMillis() - lastAttackTime >= randomDelay;
            case "no delay" -> true;
            case "hurt math" -> target instanceof LivingEntity livingEntity && livingEntity.hurtTime <= 5;
            default -> false;
        };
    }

    private void finishAutoBlock(String mode, float yaw, float pitch) {
        if (!wasBlocking) {
            blockTick = 0;
            return;
        }

        switch (mode) {
            case "hypixel ncp":
                if (NoSlow.isItemsActive())
                    spoofHypixelNoSlowSlot();
                releaseAutoBlock();
                break;

            case "legit":
            case "interact1":
            case "basic":
            case "interact2":
            case "spoof":
            case "delayed":
            case "post attack":
            case "1.8":
                releaseAutoBlock();
                break;

            case "1.8 full":
                clearAutoBlockState();
                heldLegacyBlock = true;
                break;

            case "swap":
                swapToAlternateSwordAndBlock(yaw, pitch);
                clearAutoBlockState();
                break;

            default:
                resetAutoBlock();
        }
    }

    private static boolean usesBlink(String mode) {
        if (mode == null) return false;

        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "hypixel ncp" -> true;
            default -> false;
        };
    }

    private static boolean usesItemInteractionMode(String mode) {
        if (mode == null) return false;

        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "basic", "interact2" -> true;
            default -> false;
        };
    }

    private void sendUseItemAutoBlock(float yaw, float pitch) {
        syncSelectedSlot();
        sendSwordBlockPackets(yaw, pitch);
    }

    private void sendInteractAutoBlock(Entity target, float yaw, float pitch) {
        syncSelectedSlot();
        if (target == null) {
            sendSwordBlockPackets(yaw, pitch);
            return;
        }

        PacketUtil.sendPacket(new ServerboundInteractPacket(
                target.getId(),
                InteractionHand.MAIN_HAND,
                interactionLocation(target, yaw, pitch),
                false
        ));
        sendSwordBlockPackets(yaw, pitch);
    }

    private void sendLegacyAutoBlock(float yaw, float pitch) {
        EntityHitResult entityHit = rayTraceEntity(yaw, pitch, mc.player.entityInteractionRange());
        if (entityHit != null) {
            Entity entity = entityHit.getEntity();
            PacketUtil.sendPacket(new ServerboundInteractPacket(
                    entity.getId(),
                    InteractionHand.MAIN_HAND,
                    entityHit.getLocation().subtract(entity.position()),
                    mc.player.isShiftKeyDown()
            ));
        }

        PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, yaw, pitch));
    }

    private String currentSwingOrder() {
        return isLegacyAutoBlockMode(autoBlockMode.get())
                ? "1.8"
                : swingOrderMode.get().toLowerCase(Locale.ROOT);
    }

    private void sendSwordBlockPackets(float yaw, float pitch) {
        PacketUtil.sendPacket(new ServerboundUseItemOnPacket(
                InteractionHand.MAIN_HAND,
                BlockHitResult.miss(new Vec3(-1.0D, -1.0D, -1.0D), Direction.DOWN, new BlockPos(-1, -1, -1)),
                0
        ));
        PacketUtil.sendPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, yaw, pitch));
    }

    private boolean interactWithFacingAutoBlock(float yaw, float pitch, InteractionHand blockHand) {
        double reach = getRealTargetReach();
        EntityHitResult entityHit = rayTraceEntity(yaw, pitch, reach);
        if (entityHit != null && interactEntityLikeUseItem(entityHit, blockHand))
            return true;

        if (entityHit != null)
            return useItemStrictAutoBlock(blockHand);

        BlockHitResult blockHit = Client.rotationManager.rayTraceBlocks(yaw, pitch, reach);
        if (blockHit.getType() != HitResult.Type.BLOCK)
            return useItemStrictAutoBlock(blockHand);

        return interactBlockLikeUseItem(blockHit, blockHand) || useItemStrictAutoBlock(blockHand);
    }

    private boolean interactEntityLikeUseItem(EntityHitResult hitResult, InteractionHand blockHand) {
        if (mc.player == null || mc.gameMode == null)
            return false;

        Entity entity = hitResult.getEntity();
        Boolean mainHandResult = interactEntityLikeUseItem(entity, hitResult, InteractionHand.MAIN_HAND, blockHand);
        if (mainHandResult != null) return mainHandResult;
        Boolean offHandResult = interactEntityLikeUseItem(entity, hitResult, InteractionHand.OFF_HAND, blockHand);
        return offHandResult != null && offHandResult;
    }

    private Boolean interactEntityLikeUseItem(Entity entity, EntityHitResult hitResult, InteractionHand hand, InteractionHand blockHand) {
        InteractionResult interactResult = mc.gameMode.interact(mc.player, entity, hitResult, hand);
        if (interactResult.consumesAction())
            return false;

        return useItemAutoBlock(hand) ? hand == blockHand : null;
    }

    private boolean interactBlockLikeUseItem(BlockHitResult hitResult, InteractionHand blockHand) {
        if (mc.player == null || mc.gameMode == null)
            return false;

        Boolean mainHandResult = interactBlockLikeUseItem(hitResult, InteractionHand.MAIN_HAND, blockHand);
        if (mainHandResult != null) return mainHandResult;
        Boolean offHandResult = interactBlockLikeUseItem(hitResult, InteractionHand.OFF_HAND, blockHand);
        return offHandResult != null && offHandResult;
    }

    private Boolean interactBlockLikeUseItem(BlockHitResult hitResult, InteractionHand hand, InteractionHand blockHand) {
        InteractionResult interactResult = mc.gameMode.useItemOn(mc.player, hand, hitResult);
        if (interactResult.consumesAction() || interactResult == InteractionResult.FAIL)
            return false;

        return useItemAutoBlock(hand) ? hand == blockHand : null;
    }

    private boolean useItemStrictAutoBlock(InteractionHand blockHand) {
        if (useItemAutoBlock(InteractionHand.MAIN_HAND))
            return blockHand == InteractionHand.MAIN_HAND;
        return useItemAutoBlock(InteractionHand.OFF_HAND) && blockHand == InteractionHand.OFF_HAND;
    }

    private boolean useItemAutoBlock(InteractionHand hand) {
        if (mc.player == null || mc.gameMode == null)
            return false;

        return mc.gameMode.useItem(mc.player, hand).consumesAction();
    }

    private InteractionHand findBlockableHand() {
        if (mc.player == null)
            return null;

        if (isBlockableStack(itemInHand(InteractionHand.MAIN_HAND)))
            return InteractionHand.MAIN_HAND;
        return isBlockableStack(itemInHand(InteractionHand.OFF_HAND)) ? InteractionHand.OFF_HAND : null;
    }

    private ItemStack itemInHand(InteractionHand hand) {
        if (mc.player == null)
            return ItemStack.EMPTY;

        return hand == InteractionHand.MAIN_HAND ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
    }

    private boolean isBlockableStack(ItemStack stack) {
        return mc.player != null
                && mc.level != null
                && !stack.isEmpty()
                && (stack.getUseAnimation() == ItemUseAnimation.BLOCK
                || ToolUtil.INSTANCE.isSword(stack)
                || stack.getItem() instanceof ShieldItem)
                && stack.isItemEnabled(mc.level.enabledFeatures())
                && !mc.player.getCooldowns().isOnCooldown(stack);
    }

    private EntityHitResult rayTraceEntity(float yaw, float pitch, double reach) {
        if (mc.player == null || mc.level == null || reach <= 0.0D || !Double.isFinite(reach))
            return null;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 lookVec = getLookVecFromRotations(yaw, pitch);
        Vec3 endPos = eyePos.add(lookVec.scale(reach));
        AABB searchBox = mc.player.getBoundingBox().expandTowards(lookVec.scale(reach)).inflate(1.0D);
        Entity closestEntity = null;
        Vec3 closestHit = null;
        double closestDistance = reach * reach;

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player || !entity.isPickable() || entity.isSpectator())
                continue;

            AABB box = entity.getBoundingBox().inflate(Math.max(0.0D, entity.getPickRadius()));
            if (!searchBox.intersects(box))
                continue;

            Vec3 hit = box.contains(eyePos)
                    ? eyePos
                    : box.clip(eyePos, endPos).orElse(null);
            if (hit == null)
                continue;

            double distance = eyePos.distanceToSqr(hit);
            if (distance <= closestDistance) {
                closestEntity = entity;
                closestHit = hit;
                closestDistance = distance;
            }
        }

        return closestEntity != null ? new EntityHitResult(closestEntity, closestHit) : null;
    }

    private void syncSelectedSlot() {
        if (mc.player == null) return;

        PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(mc.player.getInventory().getSelectedSlot()));
    }

    private Vec3 interactionLocation(Entity target, float yaw, float pitch) {
        Vec3 fallback = target.getBoundingBox().getCenter().subtract(target.position());
        if (mc.player == null) return fallback;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 lookVec = getLookVecFromRotations(yaw, pitch);
        return target.getBoundingBox()
                .inflate(0.1D)
                .clip(eyePos, eyePos.add(lookVec.scale(128.0D)))
                .map(vec3 -> vec3.subtract(target.position()))
                .orElse(fallback);
    }

    private Vec3 getLookVecFromRotations(float yaw, float pitch) {
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(pitch);
        float x = -Mth.cos(pitchRad) * Mth.sin(yawRad);
        float y = -Mth.sin(pitchRad);
        float z = Mth.cos(pitchRad) * Mth.cos(yawRad);
        return new Vec3(x, y, z).normalize();
    }

    private void releaseAutoBlock() {
        releaseUsingItem();
        clearAutoBlockState();
    }

    private void clearAutoBlockState() {
        wasPacketBlocking = false;
        wasBlocking = false;
        blockTick = 0;

        if (wasBlinking) {
            BlinkUtil.INSTANCE.sync(true, true);
            BlinkUtil.INSTANCE.stopBlink();
            wasBlinking = false;
        }
    }

    private void resetAutoBlock() {
        if (wasBlocking || heldLegacyBlock)
            releaseUsingItem();

        heldLegacyBlock = false;

        wasPacketBlocking = false;
        wasBlocking = false;
        blockTick = 0;

        if (wasBlinking) {
            BlinkUtil.INSTANCE.sync(true, true);
            BlinkUtil.INSTANCE.stopBlink();
            wasBlinking = false;
        }
    }

    private void releaseUsingItem() {
        if (mc.player != null && mc.gameMode != null && mc.player.isUsingItem()) {
            mc.gameMode.releaseUsingItem(mc.player);
            return;
        }

        PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                BlockPos.ZERO,
                Direction.DOWN
        ));
    }

    private void spoofHypixelNoSlowSlot() {
        if (mc.player == null) return;

        int oldSlot = mc.player.getInventory().getSelectedSlot();
        int spoofSlot = RandomUtil.nextInt(0, 9);
        if (spoofSlot == oldSlot)
            spoofSlot = (oldSlot + 1) % 9;

        PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(spoofSlot));
        PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(oldSlot));
    }

    private void spoofAutoBlockSlot() {
        if (mc.player == null) return;

        int oldSlot = mc.player.getInventory().getSelectedSlot();
        int spoofSlot = findEmptySlot(oldSlot);
        PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(spoofSlot));
        PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(oldSlot));
    }

    private void swapToAlternateSwordAndBlock(float yaw, float pitch) {
        if (mc.player == null) return;

        int swordSlot = findSwordSlot(mc.player.getInventory().getSelectedSlot());
        if (swordSlot == -1) return;

        PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(swordSlot));
        sendSwordBlockPackets(yaw, pitch);
    }

    private int findEmptySlot(int currentSlot) {
        if (mc.player == null) return Math.floorMod(currentSlot - 1, 9);

        for (int i = 0; i < 9; i++) {
            if (i != currentSlot && mc.player.getInventory().getItem(i).isEmpty())
                return i;
        }

        for (int i = 0; i < 9; i++) {
            if (i != currentSlot)
                return i;
        }

        return Math.floorMod(currentSlot - 1, 9);
    }

    private int findSwordSlot(int currentSlot) {
        if (mc.player == null) return -1;

        for (int i = 0; i < 9; i++) {
            if (i != currentSlot && ToolUtil.INSTANCE.isSword(mc.player.getInventory().getItem(i)))
                return i;
        }

        return -1;
    }

    private void resetPacketUnblocking() {
        if (wasBlocking || heldLegacyBlock) {
            resetAutoBlock();
            return;
        }

        if (wasPacketBlocking) {
            int oldSlot = mc.player.getInventory().getSelectedSlot();
            if (oldSlot == 0) {
                PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(oldSlot + 1));
                PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(oldSlot));
            } else {
                PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(oldSlot - 1));
                PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(oldSlot));
            }
            wasPacketBlocking = false;
        }
    }

    private boolean startSpreadTeleportSequence(List<Entity> attackTargets, double baseAttackReachSquared,
                                                String autoBlockMode, float yaw, float pitch,
                                                Entity blockTarget, boolean canAutoBlock) {
        boolean adaptive = adaptiveTpTicks.get();
        if (!adaptive && Math.clamp(tpTicks.get(), 0, 60) == 0 || attackTargets.isEmpty() || usesWurstRandomTp() || !usesPacketRandomTp() && !usesPacketTpReach())
            return false;

        boolean returnAfterAttack = tpBack.get();
        ArrayList<TeleportStep> steps = new ArrayList<>();
        Vec3 simulatedPosition = mc.player.position();
        Vec3 simulatedEyePosition = mc.player.getEyePosition();
        double eyeHeight = mc.player.getEyeHeight();
        int totalMovePackets = 0;

        for (Entity target : attackTargets) {
            boolean needsExtendedTeleport = EntityExtension.squaredBoxedDistanceTo(target, simulatedEyePosition)
                    >= baseAttackReachSquared;
            boolean teleport = usesPacketRandomTp() || (usesPacketTpReach() && needsExtendedTeleport);
            if (!teleport) {
                if (!needsExtendedTeleport || !tpReach.get())
                    steps.add(new TeleportAttackStep(target, false, true));
                continue;
            }

            ResolvedTeleportPath resolvedPath = resolveTeleportPath(simulatedPosition, target, usesPacketRandomTp());
            if (resolvedPath == null && usesPacketRandomTp() && usesPacketTpReach() && needsExtendedTeleport)
                resolvedPath = resolveTeleportPath(simulatedPosition, target, false);

            if (resolvedPath == null) {
                if (!needsExtendedTeleport)
                    steps.add(new TeleportAttackStep(target, false, true));
                continue;
            }

            ArrayList<Vec3> paths = resolvedPath.positions();
            Vec3 arrivalPosition = resolvedPath.arrivalPosition();
            steps.add(new TeleportGoStep(target, usesPacketRandomTp(), needsExtendedTeleport, simulatedPosition, paths));
            totalMovePackets += paths.size();
            steps.add(new TeleportAttackStep(target, !returnAfterAttack, false));

            if (returnAfterAttack) {
                steps.add(new TeleportReturnStep(paths.size()));
                totalMovePackets += paths.size();
            } else {
                simulatedPosition = arrivalPosition;
                simulatedEyePosition = arrivalPosition.add(0.0D, eyeHeight, 0.0D);
            }
        }

        if (totalMovePackets == 0)
            return false;

        int packetsPerTick = adaptive ? 1 : 0;
        int totalTicks = adaptive ? Integer.MAX_VALUE : Math.clamp(tpTicks.get(), 0, 60) + 1;

        if (wasBlinking)
            BlinkUtil.INSTANCE.sync(true, true);

        pendingTeleportSequence = new PendingTeleportSequence(
                steps,
                totalMovePackets,
                totalTicks,
                packetsPerTick,
                currentSwingOrder(),
                autoBlockMode,
                yaw,
                pitch,
                blockTarget,
                canAutoBlock,
                tpOnGroundPacket.get(),
                mc.player.horizontalCollision,
                mc.player.position()
        );
        advancePendingTeleportSequence();
        return true;
    }

    private void advancePendingTeleportSequence() {
        PendingTeleportSequence sequence = pendingTeleportSequence;
        if (sequence == null || mc.player == null || mc.gameMode == null)
            return;

        sequence.elapsedTicks = Math.min(sequence.elapsedTicks + 1, sequence.totalTicks);
        sequence.tickStartPackets = sequence.sentMovePackets;
        int movePacketTarget = movePacketTarget(sequence);

        while (sequence.nextStep < sequence.steps.size()) {
            TeleportStep step = sequence.steps.get(sequence.nextStep);
            if (step instanceof TeleportGoStep goStep) {
                expandGoStep(sequence, goStep);
                movePacketTarget = movePacketTarget(sequence);
                continue;
            }
            if (step instanceof TeleportReturnStep) {
                if (!advanceLiveReturn(sequence, movePacketTarget))
                    break;
                movePacketTarget = movePacketTarget(sequence);
                continue;
            }
            if (step instanceof TeleportMoveStep moveStep) {
                if (sequence.sentMovePackets >= movePacketTarget && !isLastSequenceTick(sequence))
                    break;

                sendTeleportMovePacket(moveStep.position(), sequence.onGround, sequence.horizontalCollision);
                sequence.lastSentPosition = moveStep.position();
                sequence.sentPositions.add(moveStep.position());
                sequence.sentMovePackets++;
            } else if (step instanceof TeleportAttackStep attackStep) {
                if (attackStep.moveClientToArrival() && sequence.lastSentPosition != null) {
                    mc.player.setPos(sequence.lastSentPosition);
                    sequence.sentPositions.clear();
                }
                boolean local = attackStep.local()
                        && (sequence.lastSentPosition == null || isSameExactPosition(sequence.lastSentPosition, mc.player.position()));
                performSpreadTeleportAttack(attackStep.target(), sequence.swingMode, local);
            }
            sequence.nextStep++;
        }

        if (sequence.nextStep < sequence.steps.size())
            return;

        if (tpBack.get())
            syncTeleportToCurrentPosition(sequence);

        pendingTeleportSequence = null;
        finishAttackCycle(
                sequence.autoBlockMode,
                sequence.yaw,
                sequence.pitch,
                sequence.blockTarget,
                sequence.canAutoBlock
        );
    }

    private static int movePacketTarget(PendingTeleportSequence sequence) {
        if (sequence.packetsPerTick > 0)
            return sequence.tickStartPackets + sequence.packetsPerTick;

        int totalMovePackets = Math.max(sequence.totalMovePackets, sequence.sentMovePackets);
        return (int) ((long) totalMovePackets * sequence.elapsedTicks / sequence.totalTicks);
    }

    private static boolean isLastSequenceTick(PendingTeleportSequence sequence) {
        return sequence.packetsPerTick <= 0 && sequence.elapsedTicks >= sequence.totalTicks;
    }

    private void cancelPendingTeleportSequence() {
        PendingTeleportSequence sequence = pendingTeleportSequence;
        if (sequence == null)
            return;

        try {
            if (mc.player == null || sequence.sentPositions.isEmpty())
                return;

            for (int i = sequence.sentPositions.size() - 1; i >= 0; i--)
                sendTeleportMovePacket(sequence.sentPositions.get(i), sequence.onGround, sequence.horizontalCollision);

            sendTeleportMovePacket(mc.player.position(), sequence.onGround, mc.player.horizontalCollision);
        } finally {
            pendingTeleportSequence = null;
            sendingTeleportSequencePacket = false;
        }
    }

    private void expandGoStep(PendingTeleportSequence sequence, TeleportGoStep goStep) {
        Vec3 from = sequence.lastSentPosition != null ? sequence.lastSentPosition : mc.player.position();
        ArrayList<Vec3> path = goStep.plannedPath();
        int plannedCount = path != null ? path.size() : 0;

        if (!isSameExactPosition(from, goStep.plannedFrom())) {
            ResolvedTeleportPath resolvedPath = resolveTeleportPath(from, goStep.target(), goStep.preferRandom());
            if (resolvedPath == null && goStep.preferRandom() && goStep.requiresPath())
                resolvedPath = resolveTeleportPath(from, goStep.target(), false);
            path = resolvedPath != null ? resolvedPath.positions() : null;
        }

        sequence.steps.remove(sequence.nextStep);
        if (path == null || path.isEmpty()) {
            sequence.totalMovePackets = Math.max(0, sequence.totalMovePackets - plannedCount);
            if (goStep.requiresPath())
                skipFollowingAttackAndReturn(sequence);
            else
                keepLocalAttackWithoutReturn(sequence);
            return;
        }

        sequence.pathTarget = goStep.target();
        if (tpLines.get())
            PathLines.show(this, goStep.target(), from, path, RenderColors.KILL_AURA_TELEPORT);
        sequence.totalMovePackets += path.size() - plannedCount;
        for (int i = 0; i < path.size(); i++)
            sequence.steps.add(sequence.nextStep + i, new TeleportMoveStep(path.get(i)));
    }

    private boolean advanceLiveReturn(PendingTeleportSequence sequence, int movePacketTarget) {
        Vec3 current = mc.player.position();
        boolean lastTick = isLastSequenceTick(sequence);

        if (sequence.returnPath == null) {
            if (isSameExactPosition(sequence.lastSentPosition, current)) {
                finishLiveReturn(sequence);
                return true;
            }

            ArrayList<Vec3> path = new ArrayList<>();
            Vec3 previous = sequence.lastSentPosition;
            for (Vec3 position : resolveReturnPath(sequence.lastSentPosition, current)) {
                if (position == null || isSameExactPosition(previous, position))
                    continue;
                path.add(position);
                previous = position;
            }
            if (path.isEmpty()) {
                finishLiveReturn(sequence);
                return true;
            }

            sequence.returnPath = path;
            sequence.returnPathIndex = 0;

            if (tpLines.get())
                PathLines.show(this, sequence.pathTarget != null ? sequence.pathTarget : this, sequence.lastSentPosition, path, RenderColors.KILL_AURA_TELEPORT);
        }

        ArrayList<Vec3> path = sequence.returnPath;
        while (sequence.returnPathIndex < path.size()) {
            if (!lastTick && sequence.sentMovePackets >= movePacketTarget)
                return false;

            Vec3 position = path.get(sequence.returnPathIndex++);
            sendTeleportMovePacket(position, sequence.onGround, sequence.horizontalCollision);
            sequence.lastSentPosition = position;
            sequence.sentPositions.add(position);
            sequence.sentMovePackets++;
            sequence.totalMovePackets = Math.max(sequence.totalMovePackets, sequence.sentMovePackets);
        }

        if (!isSameExactPosition(sequence.lastSentPosition, current)) {
            sendTeleportMovePacket(current, sequence.onGround, sequence.horizontalCollision);
            sequence.lastSentPosition = current;
            sequence.sentPositions.add(current);
            sequence.sentMovePackets++;
            sequence.totalMovePackets = Math.max(sequence.totalMovePackets, sequence.sentMovePackets);
        }

        finishLiveReturn(sequence);
        return true;
    }

    private void finishLiveReturn(PendingTeleportSequence sequence) {
        sequence.returnPath = null;
        sequence.returnPathIndex = 0;
        sequence.nextStep++;
        sequence.totalMovePackets = sequence.sentMovePackets + remainingPlannedPackets(sequence);
    }

    private static int remainingPlannedPackets(PendingTeleportSequence sequence) {
        int packets = 0;
        for (int i = sequence.nextStep; i < sequence.steps.size(); i++) {
            TeleportStep step = sequence.steps.get(i);
            if (step instanceof TeleportMoveStep)
                packets++;
            else if (step instanceof TeleportGoStep goStep && goStep.plannedPath() != null)
                packets += goStep.plannedPath().size();
            else if (step instanceof TeleportReturnStep returnStep)
                packets += returnStep.estimatedPackets();
        }
        return packets;
    }

    private void skipFollowingAttackAndReturn(PendingTeleportSequence sequence) {
        if (sequence.nextStep < sequence.steps.size()
                && sequence.steps.get(sequence.nextStep) instanceof TeleportAttackStep)
            sequence.steps.remove(sequence.nextStep);

        if (sequence.nextStep < sequence.steps.size()
                && sequence.steps.get(sequence.nextStep) instanceof TeleportReturnStep returnStep) {
            sequence.totalMovePackets = Math.max(0, sequence.totalMovePackets - returnStep.estimatedPackets());
            sequence.steps.remove(sequence.nextStep);
        }
    }

    private void keepLocalAttackWithoutReturn(PendingTeleportSequence sequence) {
        if (sequence.nextStep < sequence.steps.size()
                && sequence.steps.get(sequence.nextStep) instanceof TeleportAttackStep attackStep
                && attackStep.moveClientToArrival()) {
            sequence.steps.set(sequence.nextStep, new TeleportAttackStep(attackStep.target(), false, true));
        }

        int returnIndex = sequence.nextStep + 1;
        if (returnIndex < sequence.steps.size()
                && sequence.steps.get(returnIndex) instanceof TeleportReturnStep returnStep) {
            sequence.totalMovePackets = Math.max(0, sequence.totalMovePackets - returnStep.estimatedPackets());
            sequence.steps.remove(returnIndex);
        }
    }

    private ArrayList<Vec3> resolveReturnPath(Vec3 from, Vec3 to) {
        ArrayList<Vec3> path = new ArrayList<>();
        if (to == null)
            return path;

        if (from != null && !isSameExactPosition(from, to)) {
            ArrayList<Vec3> computed = MainPathFinder.computePath(from, to);
            if (computed != null)
                path.addAll(computed);
        }

        if (path.isEmpty() || !isSameExactPosition(path.getLast(), to))
            path.add(to);
        return path;
    }

    private void syncTeleportToCurrentPosition(PendingTeleportSequence sequence) {
        if (mc.player == null)
            return;

        Vec3 current = mc.player.position();
        if (isSameExactPosition(sequence.lastSentPosition, current))
            return;

        sendTeleportMovePacket(current, sequence.onGround, sequence.horizontalCollision);
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        TargetStrafe.render(event);

        Entity target = closestEntity;
        if (!targetPrediction.get() || !targetPredictionLines.get() || target == null || mc.player == null || mc.level == null || target.isRemoved() || !target.isAlive()) {
            PathLines.hide(this, PREDICTION_LINE);
            return;
        }

        predictionPoints.clear();
        Vec3 position = RenderUtil.INSTANCE.getLerpedPos(target, event.partialTicks);
        predictionPoints.add(position);
        double velocityX = target.getX() - target.xo;
        double velocityY = target.getY() - target.yo;
        double velocityZ = target.getZ() - target.zo;
        boolean grounded = target.onGround();
        if (grounded)
            velocityY = 0.0D;

        for (int tick = 0; tick < PREDICTION_TICKS; tick++) {
            if (!grounded)
                velocityY = (velocityY - PREDICTION_GRAVITY) * PREDICTION_VERTICAL_DRAG;

            Vec3 next = position.add(velocityX, velocityY, velocityZ);
            BlockHitResult hit = mc.level.clip(new ClipContext(position, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target));
            if (hit.getType() != HitResult.Type.MISS) {
                position = hit.getLocation();
                predictionPoints.add(position);
                if (hit.getDirection() != Direction.UP)
                    break;

                grounded = true;
                velocityY = 0.0D;
                continue;
            }

            position = next;
            predictionPoints.add(position);
        }

        if (predictionPoints.getLast().distanceToSqr(predictionPoints.getFirst()) < PREDICTION_MIN_DISTANCE_SQUARED) {
            PathLines.hide(this, PREDICTION_LINE);
            return;
        }

        PathLines.show(this, PREDICTION_LINE, null, predictionPoints, RenderColors.KILL_AURA_PREDICTION);
    }

    private static boolean isSameExactPosition(Vec3 first, Vec3 second) {
        return first != null
                && second != null
                && first.distanceToSqr(second) <= 1.0E-6D;
    }

    private void sendTeleportMovePacket(Vec3 position, boolean onGround, boolean horizontalCollision) {
        boolean wasSendingTeleportSequencePacket = sendingTeleportSequencePacket;
        sendingTeleportSequencePacket = true;
        try {
            PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(
                    position.x,
                    position.y,
                    position.z,
                    onGround,
                    horizontalCollision
            ));
        } finally {
            sendingTeleportSequencePacket = wasSendingTeleportSequencePacket;
        }
    }

    private void performSpreadTeleportAttack(Entity target, String currentSwingMode, boolean local) {
        boolean wasSendingTeleportSequencePacket = sendingTeleportSequencePacket;
        sendingTeleportSequencePacket = true;
        try {
            performAttack(target, currentSwingMode, local);
        } finally {
            sendingTeleportSequencePacket = wasSendingTeleportSequencePacket;
        }
    }

    private ResolvedTeleportPath resolveTeleportPath(Vec3 from, Entity target, boolean randomize) {
        if (!randomize) {
            ArrayList<Vec3> paths = MainPathFinder.computePath(from, target.position());
            if (paths == null || paths.isEmpty())
                return null;

            return new ResolvedTeleportPath(paths.getLast(), paths);
        }

        return resolveRandomTeleport(from, target, false);
    }

    private boolean wurstTeleport(ResolvedTeleportPath route) {
        if (route == null || route.positions().isEmpty())
            return false;

        int spreadTicks = resolveTpSpreadTicks(route.positions().size());
        if (spreadTicks > 0) {
            wurstRoute = new ArrayList<>(route.positions());
            wurstRouteTarget = closestEntity;
            wurstRouteTicksLeft = spreadTicks + 1;
            return advanceWurstRoute();
        }

        boolean onGround = mc.player.onGround();
        boolean horizontalCollision = mc.player.horizontalCollision;
        ArrayList<Vec3> hops = route.positions();
        for (int i = 0; i < hops.size() - 1; i++)
            sendTeleportMovePacket(hops.get(i), onGround, horizontalCollision);

        mc.player.setPos(route.arrivalPosition());
        return true;
    }

    private int resolveTpSpreadTicks(int pathCount) {
        return Teleportation.resolveSpreadTicks(adaptiveTpTicks.get(), tpTicks.get(), pathCount);
    }

    private boolean advanceWurstRoute() {
        ArrayList<Vec3> route = wurstRoute;
        if (route == null || route.isEmpty() || wurstRouteTicksLeft <= 0) {
            clearWurstRoute();
            return false;
        }

        Vec3 start = mc.player.position();
        double remaining = 0.0D;
        Vec3 previous = start;
        for (Vec3 point : route) {
            remaining += previous.distanceTo(point);
            previous = point;
        }

        double budget = remaining / wurstRouteTicksLeft;
        boolean onGround = mc.player.onGround();
        boolean horizontalCollision = mc.player.horizontalCollision;
        Vec3 current = start;
        while (!route.isEmpty()) {
            Vec3 next = route.getFirst();
            double distance = current.distanceTo(next);
            if (distance > budget + 1.0E-6D) {
                current = current.lerp(next, budget / distance);
                break;
            }

            budget -= distance;
            current = next;
            route.removeFirst();
            if (route.isEmpty() || budget <= 1.0E-6D)
                break;
            sendTeleportMovePacket(current, onGround, horizontalCollision);
        }

        if (wurstRoute != null && (--wurstRouteTicksLeft <= 0 || route.isEmpty()))
            clearWurstRoute();

        if (isSameExactPosition(current, start))
            return false;

        mc.player.setPos(current);
        return true;
    }

    private void clearWurstRoute() {
        wurstRoute = null;
        wurstRouteTarget = null;
        wurstRouteTicksLeft = 0;
    }

    private ResolvedTeleportPath resolveWurstReachRoute(Entity target) {
        double attackReach = attackRange.get();
        if (!Double.isFinite(attackReach) || attackReach <= 0.0D)
            return null;

        double attackReachSquared = square(attackReach);
        boolean needsSight = !throughWalls.get();
        Vec3 eyePosition = mc.player.getEyePosition();
        if (EntityExtension.squaredBoxedDistanceTo(target, eyePosition) <= attackReachSquared
                && (!needsSight || canSeeTargetFrom(target, eyePosition)))
            return null;

        Vec3 from = mc.player.position();
        ArrayList<Vec3> destinations = collectWurstReachDestinations(target, attackReach, attackReachSquared, needsSight);

        for (Vec3 destination : destinations)
            if (!isSameBlockPosition(from, destination) && isClearTeleportSegment(from, destination))
                return new ResolvedTeleportPath(destination, directWurstHop(destination));

        Vec3 partialStep = null;
        int attempts = 0;
        for (Vec3 destination : destinations) {
            if (attempts++ >= WURST_TP_PATH_ATTEMPTS)
                break;

            ArrayList<Vec3> points = MainPathFinder.computePath(from, destination);
            Vec3 step = findWurstPathStep(from, points);
            if (step == null)
                continue;

            if (reachesWurstDestination(points, destination))
                return new ResolvedTeleportPath(step, directWurstHop(step));
            if (partialStep == null)
                partialStep = step;
        }

        if (partialStep == null)
            partialStep = findWurstPathStep(from, MainPathFinder.computePath(from, target.position()));
        if (partialStep == null)
            return null;

        return new ResolvedTeleportPath(partialStep, directWurstHop(partialStep));
    }

    private ArrayList<Vec3> collectWurstReachDestinations(Entity target, double attackReach, double attackReachSquared,
                                                          boolean needsSight) {
        ArrayList<Vec3> destinations = new ArrayList<>();
        double minimumRadius = (target.getBbWidth() + mc.player.getBbWidth()) * 0.5D
                + RANDOM_TP_COLLISION_MARGIN;
        double maximumRadius = attackReach + target.getBbWidth() * 0.5D
                - RANDOM_TP_COLLISION_MARGIN;
        if (maximumRadius < minimumRadius)
            return destinations;

        double outerRadius = Math.max(minimumRadius, maximumRadius - WURST_TP_REACH_RADIUS_MARGIN);
        double innerRadius = Math.max(minimumRadius, (outerRadius + minimumRadius) * 0.5D);
        double[] radii = outerRadius - innerRadius > 0.5D
                ? new double[]{outerRadius, innerRadius}
                : new double[]{outerRadius};
        double baseAngle = Math.atan2(mc.player.getZ() - target.getZ(), mc.player.getX() - target.getX());
        int baseY = Mth.floor(target.getBoundingBox().minY);
        HashSet<Long> visited = new HashSet<>();

        for (int index = 0; index <= WURST_TP_REACH_ANGLE_STEPS * 2; index++) {
            int step = (index + 1) / 2;
            double angle = baseAngle + (index % 2 == 0 ? step : -step) * WURST_TP_REACH_ANGLE_STEP;

            for (double radius : radii) {
                int blockX = Mth.floor(target.getX() + Math.cos(angle) * radius);
                int blockZ = Mth.floor(target.getZ() + Math.sin(angle) * radius);

                for (int verticalOffset : RANDOM_TP_VERTICAL_OFFSETS) {
                    BlockPos blockPos = new BlockPos(blockX, baseY + verticalOffset, blockZ);
                    if (!visited.add(blockPos.asLong()))
                        continue;

                    Vec3 candidate = Vec3.atBottomCenterOf(blockPos);
                    if (!isValidRandomTeleportPosition(target, candidate, attackReachSquared))
                        continue;
                    if (needsSight && !canSeeTargetFrom(target, candidate.add(0.0D, mc.player.getEyeHeight(), 0.0D)))
                        continue;

                    destinations.add(candidate);
                    if (destinations.size() >= WURST_TP_MAX_DESTINATIONS)
                        return destinations;
                    break;
                }
            }
        }

        return destinations;
    }

    private boolean canSeeTargetFrom(Entity target, Vec3 eyePosition) {
        if (isUnobstructed(eyePosition, target.getEyePosition()))
            return true;
        return isUnobstructed(eyePosition, target.getBoundingBox().getCenter());
    }

    private boolean isUnobstructed(Vec3 from, Vec3 to) {
        return mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player))
                .getType() == HitResult.Type.MISS;
    }

    private static boolean reachesWurstDestination(ArrayList<Vec3> points, Vec3 destination) {
        if (points == null || points.isEmpty())
            return false;
        Vec3 last = points.getLast();
        return last != null && last.distanceToSqr(destination) <= 1.0D;
    }

    private static ArrayList<Vec3> directWurstHop(Vec3 to) {
        ArrayList<Vec3> hops = new ArrayList<>(1);
        hops.add(to);
        return hops;
    }

    private Vec3 findWurstPathStep(Vec3 from, ArrayList<Vec3> points) {
        if (points == null || points.isEmpty())
            return null;

        Vec3 firstStep = null;
        for (Vec3 point : points) {
            if (point == null || isSameExactPosition(from, point)
                    || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z))
                continue;
            firstStep = point;
            break;
        }
        if (firstStep == null)
            return null;

        for (int i = points.size() - 1; i >= 0; i--) {
            Vec3 point = points.get(i);
            if (point == firstStep)
                break;
            if (point != null && !isSameExactPosition(from, point) && isClearTeleportSegment(from, point))
                return point;
        }

        return firstStep;
    }

    private boolean isClearTeleportSegment(Vec3 from, Vec3 to) {
        if (from == null || to == null
                || !Double.isFinite(to.x) || !Double.isFinite(to.y) || !Double.isFinite(to.z))
            return false;

        double length = from.distanceTo(to);
        if (length > WURST_TP_MAX_SEGMENT)
            return false;

        AABB baseBox = mc.player.getBoundingBox().move(
                -mc.player.getX(),
                -mc.player.getY(),
                -mc.player.getZ()
        ).deflate(1.0E-7D);
        int steps = Math.max(1, Mth.ceil(length / WURST_TP_SWEEP_STEP));
        for (int step = 1; step <= steps; step++) {
            Vec3 position = from.lerp(to, (double) step / steps);
            if (!mc.level.noCollision(mc.player, baseBox.move(position)))
                return false;
        }

        return true;
    }

    private ResolvedTeleportPath resolveRandomTeleport(Vec3 from, Entity target, boolean wurst) {
        double attackReach = attackRange.get();
        if (mc.player == null || mc.level == null || !Double.isFinite(attackReach) || attackReach <= 0.0D)
            return null;

        double minimumRadius = (target.getBbWidth() + mc.player.getBbWidth()) * 0.5D
                + RANDOM_TP_COLLISION_MARGIN;
        double maximumRadius = attackReach + target.getBbWidth() * 0.5D
                - RANDOM_TP_COLLISION_MARGIN;
        if (maximumRadius < minimumRadius)
            return null;

        double minimumRadiusSquared = square(minimumRadius);
        double maximumRadiusSquared = square(maximumRadius);
        double attackReachSquared = square(attackReach);
        int baseY = Mth.floor(target.getBoundingBox().minY);

        for (int attempt = 0; attempt < RANDOM_TP_ATTEMPTS; attempt++) {
            double angle = RandomUtil.nextDouble(0.0D, Math.PI * 2.0D);
            double radius = Math.sqrt(RandomUtil.nextDouble(minimumRadiusSquared, maximumRadiusSquared));
            int blockX = Mth.floor(target.getX() + Math.cos(angle) * radius);
            int blockZ = Mth.floor(target.getZ() + Math.sin(angle) * radius);
            int verticalOffsetStart = RandomUtil.nextInt(0, RANDOM_TP_VERTICAL_OFFSETS.length);

            for (int index = 0; index < RANDOM_TP_VERTICAL_OFFSETS.length; index++) {
                int verticalOffset = RANDOM_TP_VERTICAL_OFFSETS[
                        (verticalOffsetStart + index) % RANDOM_TP_VERTICAL_OFFSETS.length
                ];
                Vec3 candidate = Vec3.atBottomCenterOf(new BlockPos(blockX, baseY + verticalOffset, blockZ));
                if (isSameBlockPosition(from, candidate)
                        || !isValidRandomTeleportPosition(target, candidate, attackReachSquared))
                    continue;

                if (wurst) {
                    if (from.distanceToSqr(candidate) > square(WURST_TP_MAX_SEGMENT))
                        continue;
                    if (isClearTeleportSegment(from, candidate))
                        return new ResolvedTeleportPath(candidate, directWurstHop(candidate));
                    continue;
                }

                ArrayList<Vec3> paths = MainPathFinder.computePath(from, candidate);
                if (paths == null || paths.isEmpty())
                    continue;

                Vec3 arrivalPosition = paths.getLast();
                if (isSameBlockPosition(from, arrivalPosition)
                        || !isValidRandomTeleportPosition(target, arrivalPosition, attackReachSquared))
                    continue;

                return new ResolvedTeleportPath(arrivalPosition, paths);
            }
        }

        return null;
    }

    private static boolean isSameBlockPosition(Vec3 first, Vec3 second) {
        return Mth.floor(first.x) == Mth.floor(second.x)
                && Mth.floor(first.y) == Mth.floor(second.y)
                && Mth.floor(first.z) == Mth.floor(second.z);
    }

    private boolean isValidRandomTeleportPosition(Entity target, Vec3 position, double attackReachSquared) {
        if (position == null
                || !Double.isFinite(position.x)
                || !Double.isFinite(position.y)
                || !Double.isFinite(position.z))
            return false;

        int blockX = Mth.floor(position.x);
        int blockY = Mth.floor(position.y);
        int blockZ = Mth.floor(position.z);
        if (!MainPathFinder.isValid(blockX, blockY, blockZ, false))
            return false;

        AABB playerBox = mc.player.getBoundingBox().move(
                position.x - mc.player.getX(),
                position.y - mc.player.getY(),
                position.z - mc.player.getZ()
        ).deflate(1.0E-7D);
        if (playerBox.intersects(target.getBoundingBox()) || !mc.level.noCollision(mc.player, playerBox))
            return false;

        Vec3 eyePosition = position.add(0.0D, mc.player.getEyeHeight(), 0.0D);
        return EntityExtension.squaredBoxedDistanceTo(target, eyePosition) <= attackReachSquared;
    }

    private void attackToEntity(Entity target, boolean needsExtendedTeleport) {
        ResolvedTeleportPath resolvedPath = null;

        boolean tpMode = usesPacketRandomTp() || (usesPacketTpReach() && needsExtendedTeleport);
        if (!tpMode && needsExtendedTeleport && tpReach.get())
            return;

        if (tpMode) {
            resolvedPath = resolveTeleportPath(mc.player.position(), target, usesPacketRandomTp());
            if (resolvedPath == null && usesPacketRandomTp() && usesPacketTpReach() && needsExtendedTeleport)
                resolvedPath = resolveTeleportPath(mc.player.position(), target, false);

            if (resolvedPath == null && needsExtendedTeleport)
                return;

            if (resolvedPath != null) {
                if (tpLines.get())
                    PathLines.show(this, target, mc.player.position(), resolvedPath.positions(), RenderColors.KILL_AURA_TELEPORT);
                for (Vec3 path : resolvedPath.positions()) {
                    PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(path.x, path.y, path.z, tpOnGroundPacket.get(), mc.player.horizontalCollision));
                }

                if (!tpBack.get())
                    mc.player.setPos(resolvedPath.arrivalPosition());
            }
        }

        performAttack(target, currentSwingOrder(), resolvedPath == null);

        if (resolvedPath != null && tpBack.get()) {
            Vec3 lastSent = resolvedPath.positions().isEmpty()
                    ? resolvedPath.arrivalPosition()
                    : resolvedPath.positions().getLast();
            ArrayList<Vec3> returnPath = resolveReturnPath(lastSent, mc.player.position());
            if (tpLines.get())
                PathLines.show(this, target, lastSent, returnPath, RenderColors.KILL_AURA_TELEPORT);
            for (Vec3 path : returnPath) {
                PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(
                        path.x,
                        path.y,
                        path.z,
                        tpOnGroundPacket.get(),
                        mc.player.horizontalCollision
                ));
            }
        }
    }

    public static boolean usesWurstRandomTp() {
        return randomTp.get() && wurstRandomTp.get();
    }

    public static boolean usesPacketRandomTp() {
        return randomTp.get() && !wurstRandomTp.get();
    }

    public static boolean usesWurstTpReach() {
        return tpReach.get() && wurstTpReach.get();
    }

    public static boolean usesPacketTpReach() {
        return tpReach.get() && !wurstTpReach.get();
    }

    public static boolean isLocalAttack() {
        return localAttack;
    }

    private void performAttack(Entity target, String currentSwingMode, boolean local) {
        localAttack = local;
        try {
            performAttack(target, currentSwingMode);
        } finally {
            localAttack = false;
        }
    }

    private boolean canBreakShield(Entity target) {
        if (!shieldBreaker.get() || mc.player == null || !(target instanceof LivingEntity living) || !living.isBlocking())
            return false;
        if (target.getId() == lastShieldBreakTargetId && mc.player.tickCount - lastShieldBreakTick < SHIELD_BREAK_RETRY_TICKS)
            return false;
        return findShieldBreakerSlot() != -1;
    }

    private int findShieldBreakerSlot() {
        Inventory inventory = mc.player.getInventory();
        int selected = inventory.getSelectedSlot();
        if (disablesShield(inventory.getItem(selected)))
            return selected;

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (disablesShield(inventory.getItem(slot)))
                return slot;
        }
        return -1;
    }

    private static boolean disablesShield(ItemStack stack) {
        Weapon weapon = stack.get(DataComponents.WEAPON);
        return weapon != null && weapon.disableBlockingForSeconds() > 0.0F;
    }

    private void performAttack(Entity target, String currentSwingMode) {
        if (!canBreakShield(target)) {
            performSwingAttack(target, currentSwingMode);
            return;
        }

        Inventory inventory = mc.player.getInventory();
        int originalSlot = inventory.getSelectedSlot();
        int breakerSlot = findShieldBreakerSlot();
        if (breakerSlot != originalSlot) {
            if (shieldBreakRestoreSlot == -1) {
                shieldBreakRestoreSlot = originalSlot;
                PlayerUtil.INSTANCE.doSpoof(originalSlot);
            }
            inventory.setSelectedSlot(breakerSlot);
            shieldBreakerSlot = breakerSlot;
            shieldBreakSwapTick = mc.player.tickCount;
        }

        lastShieldBreakTargetId = target.getId();
        lastShieldBreakTick = mc.player.tickCount;
        performSwingAttack(target, currentSwingMode);
    }

    private void restoreShieldBreakSlot(boolean force) {
        if (shieldBreakRestoreSlot == -1 || mc.player == null) {
            shieldBreakRestoreSlot = -1;
            return;
        }
        if (!force && mc.player.tickCount <= shieldBreakSwapTick)
            return;

        Inventory inventory = mc.player.getInventory();
        if (inventory.getSelectedSlot() == shieldBreakerSlot)
            inventory.setSelectedSlot(shieldBreakRestoreSlot);
        shieldBreakRestoreSlot = -1;
        shieldBreakerSlot = -1;
        PlayerUtil.INSTANCE.stopSpoof();
    }

    private void performSwingAttack(Entity target, String currentSwingMode) {
        switch (currentSwingMode) {
            case "1.8":
                PlayerUtil.INSTANCE.swingHand(InteractionHand.MAIN_HAND);
                mc.gameMode.attack(mc.player, target);
                break;

            case "1.9.x":
                mc.gameMode.attack(mc.player, target);
                PlayerUtil.INSTANCE.swingHand(InteractionHand.MAIN_HAND);
                break;

            case "no order":
                mc.gameMode.attack(mc.player, target);
                PlayerUtil.INSTANCE.swingHandWithoutPacket(InteractionHand.MAIN_HAND);
                break;
        }

        renderParticles(target);
    }

    private void reset() {
        clearWurstRoute();
        wurstHoldY = false;
        cancelPendingTeleportSequence();

        if (closestEntity != null)
            Client.rotationManager.stopRotation();

        if (wasBlocking || heldLegacyBlock) {
            resetAutoBlock();
        } else if (autoBlockMode.get().equalsIgnoreCase("blink1") && wasBlinking) {
            BlinkUtil.INSTANCE.sync(true, true);
            BlinkUtil.INSTANCE.stopBlink();
        }

        lastAttackTime = 0;
        randomDelay = 0;
        abTick = 0;
        blockTick = 0;

        closestEntity = null;
        TargetStrafe.tickPrediction();
        clearAimLead();
        multiTargets.clear();
        targetCandidateBuffer.clear();
        for (TargetCandidate candidate : targetCandidatePool)
            candidate.set(null, 0.0D, false);
        targetCandidatePoolCursor = 0;
        wasBlinking = false;
        wasBlocking = false;
        timedBlockActive = false;
        timedBlock.onNoTarget(autoBlockMode.get().toLowerCase(Locale.ROOT));

        isBlocking = false;
    }

    private static final class TimedBlockHandler {
        static final String LAG_1 = "lag1";
        static final String LAG_2 = "lag2";
        static final String LAG_3 = "lag3";
        static final String LAG_4 = "lag4";

        private static final long LAG_3_BLOCK_MS = 150L;
        private static final long LAG_3_DELAY_MS = 200L;
        private static final long LAG_1_ATTACK_DELAY_MS = 100L;

        private final Minecraft mc = Minecraft.getInstance();
        private final ArrayDeque<DelayedPacket> delayedPackets = new ArrayDeque<>();

        private boolean autoBlocking;
        private boolean blinking;
        private boolean packetDelayActive;
        private boolean delaying;
        private boolean forcingUseKey;
        private long delayMillis;
        private long blockStartTime;
        private long lastLag1Attack;
        private int blockTickCounter;

        private record DelayedPacket(Packet<?> packet, long releaseTime) {
        }

        static boolean isMode(String mode) {
            return LAG_1.equals(mode) || LAG_2.equals(mode) || LAG_3.equals(mode) || LAG_4.equals(mode);
        }

        static boolean usesMotion(String mode) {
            return LAG_2.equals(mode) || LAG_3.equals(mode);
        }

        boolean shouldBlock(boolean hasTarget, double targetDistance, float blockRange) {
            LocalPlayer player = mc.player;
            return player != null && hasTarget && targetDistance <= blockRange && ToolUtil.INSTANCE.isSword(player.getMainHandItem());
        }

        void tick(String mode, boolean shouldBlock, int lagBlockTicks, int lagDelayMillis) {
            if (shouldBlock)
                doAutoBlock(mode, lagBlockTicks, lagDelayMillis);
            else
                unblock(mode);
            applyUseKey(mode, shouldBlock);
        }

        void onNoTarget(String mode) {
            flushDelay();
            packetDelayActive = false;
            unblock(mode);
            applyUseKey(mode, false);
        }

        void reset(String mode) {
            onNoTarget(mode);
            lastLag1Attack = 0L;
        }

        boolean lag1AttackReady() {
            long now = System.currentTimeMillis();
            if (now - lastLag1Attack < LAG_1_ATTACK_DELAY_MS)
                return false;
            lastLag1Attack = now;
            return true;
        }

        void lag1Swing() {
            PlayerUtil.INSTANCE.swingHandWithoutPacket(InteractionHand.MAIN_HAND);
        }

        private void doAutoBlock(String mode, int lagBlockTicks, int lagDelayMillis) {
            LocalPlayer player = mc.player;
            if (player == null || mc.gameMode == null)
                return;

            switch (mode) {
                case LAG_1 -> {
                    if (!autoBlocking) {
                        mc.options.keyUse.setDown(true);
                        autoBlocking = true;
                    }
                }
                case LAG_2 -> {
                    if (blockTickCounter == 1) {
                        blockTickCounter = 0;
                        return;
                    }
                    if (player.isInWater() || player.isInLava()) {
                        unblock(mode);
                        return;
                    }
                    mc.startUseItem();
                    stopBlink();
                    BlinkUtil.INSTANCE.doBlink();
                    blinking = true;
                    autoBlocking = true;
                    blockTickCounter++;
                }
                case LAG_3 -> {
                    if (packetDelayActive) {
                        if (delaying)
                            return;
                        packetDelayActive = false;
                        autoBlocking = false;
                    }
                    if (!autoBlocking) {
                        mc.startUseItem();
                        autoBlocking = true;
                        blockStartTime = System.currentTimeMillis();
                        return;
                    }
                    if (System.currentTimeMillis() - blockStartTime < LAG_3_BLOCK_MS)
                        return;
                    mc.gameMode.releaseUsingItem(player);
                    autoBlocking = false;
                    startDelay(LAG_3_DELAY_MS);
                    packetDelayActive = true;
                }
                case LAG_4 -> {
                    if (packetDelayActive) {
                        unblock(mode);
                        if (blockTickCounter >= lagDelayMillis / 50.0) {
                            mc.options.keyUse.setDown(true);
                            autoBlocking = true;
                            flushDelay();
                            packetDelayActive = false;
                            blockTickCounter = 0;
                            return;
                        }
                        blockTickCounter++;
                        return;
                    }
                    if (blockTickCounter < lagBlockTicks) {
                        if (!autoBlocking) {
                            mc.options.keyUse.setDown(true);
                            autoBlocking = true;
                        }
                        blockTickCounter++;
                        return;
                    }
                    unblock(mode);
                    startDelay(lagDelayMillis);
                    packetDelayActive = true;
                    blockTickCounter = 0;
                }
                default -> {
                }
            }
        }

        private void unblock(String mode) {
            LocalPlayer player = mc.player;
            if (autoBlocking && player != null && ToolUtil.INSTANCE.isSword(player.getMainHandItem())) {
                if (LAG_1.equals(mode) || LAG_2.equals(mode) || LAG_4.equals(mode))
                    mc.options.keyUse.setDown(false);
                else if (mc.gameMode != null)
                    mc.gameMode.releaseUsingItem(player);
            }

            if (!packetDelayActive)
                blockTickCounter = 0;
            autoBlocking = false;
            if (blinking) {
                stopBlink();
                blinking = false;
            }
        }

        private void applyUseKey(String mode, boolean shouldBlock) {
            boolean press = shouldBlock && (!LAG_4.equals(mode) || blockTickCounter != 1) && !(LAG_4.equals(mode) && packetDelayActive);
            if (press) {
                mc.options.keyUse.setDown(true);
                forcingUseKey = true;
            } else if (forcingUseKey) {
                mc.options.keyUse.setDown(false);
                forcingUseKey = false;
            }
        }

        private void stopBlink() {
            if (!BlinkUtil.INSTANCE.getBlinking())
                return;
            BlinkUtil.INSTANCE.sync(true, true);
            BlinkUtil.INSTANCE.stopBlink();
        }

        boolean handleOutgoing(Packet<?> packet, String mode, boolean hasTarget) {
            if (LAG_3.equals(mode) && (packet instanceof ServerboundAttackPacket || packet instanceof ServerboundInteractPacket)
                    && packetDelayActive) {
                flushDelay();
                packetDelayActive = false;
                return false;
            }

            if (!delaying)
                return false;

            if (packet instanceof ServerboundAttackPacket
                    || packet instanceof ServerboundInteractPacket
                    || packet instanceof ServerboundContainerClickPacket
                    || packet instanceof ServerboundContainerClosePacket
                    || packet instanceof ServerboundChatPacket
                    || packet instanceof ServerboundChatCommandPacket)
                return false;

            if ((packet instanceof ServerboundPlayerActionPacket || packet instanceof ServerboundUseItemOnPacket)
                    && !hasTarget && !LAG_4.equals(mode)) {
                flushDelay();
                packetDelayActive = false;
                return false;
            }

            delayedPackets.addLast(new DelayedPacket(packet, System.currentTimeMillis() + delayMillis));
            return true;
        }

        void releaseDuePackets() {
            if (!delaying)
                return;
            long now = System.currentTimeMillis();
            while (!delayedPackets.isEmpty() && delayedPackets.peekFirst().releaseTime() <= now)
                PacketUtil.sendPacketAsSilent(delayedPackets.pollFirst().packet());
        }

        private void startDelay(long millis) {
            if (delaying)
                return;
            delayedPackets.clear();
            delayMillis = millis;
            delaying = true;
        }

        void flushDelay() {
            if (!delaying)
                return;
            delaying = false;
            while (!delayedPackets.isEmpty())
                PacketUtil.sendPacketAsSilent(delayedPackets.pollFirst().packet());
        }
    }
}
