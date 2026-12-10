package com.instrumentalist.krs.hacks.features.render;

import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.utils.input.Keys;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.ItemClusterRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;

import java.util.Map;
import java.util.WeakHashMap;

public class ItemPhysics extends Module {

    private static final float FLAT_DEPTH_THRESHOLD = 0.0625f;
    private static final float GROUND_EPSILON = 0.002f;
    private static final float PILE_SPREAD = 0.15f;
    private static final float STEP = 1f / 240f;
    private static final float GROUND_STIFFNESS = 220f;
    private static final float GROUND_DAMPING = 0.55f;
    private static final float WATER_STIFFNESS = 30f;
    private static final float WATER_DAMPING = 0.9f;
    private static final float FLUTTER_STIFFNESS = 90f;
    private static final float FLUTTER_DAMPING = 0.6f;

    private static final Map<Entity, Motion> MOTIONS = new WeakHashMap<>();
    private static final Quaternionf ROTATION = new Quaternionf();
    private static final Quaternionf PILE_ROTATION = new Quaternionf();
    private static final Matrix3f MATRIX = new Matrix3f();

    public ItemPhysics() {
        super("Item Physics", ModuleCategory.Render, Keys.KEY_UNKNOWN, false, false);
    }

    public static boolean isActive() {
        return ModuleManager.getModuleState(ItemPhysics.class);
    }

    @Override
    public void onEnable() {
        MOTIONS.clear();
    }

    @Override
    public void onDisable() {
        MOTIONS.clear();
    }

    @Override
    public void onWorld(WorldEvent event) {
        MOTIONS.clear();
    }

    public static void update(ItemEntity entity, ItemClusterRenderState state, float partialTicks) {
        if (state.item.isEmpty())
            return;

        boolean flat = state.item.getModelBoundingBox().getZsize() <= FLAT_DEPTH_THRESHOLD;
        Motion motion = MOTIONS.computeIfAbsent(entity, ignored -> new Motion());
        long now = System.nanoTime();
        float dt = motion.lastNanos == 0L || mc.isPaused() ? 0f : Math.min(0.05f, (now - motion.lastNanos) / 1_000_000_000f);
        motion.lastNanos = now;

        if (!motion.initialized || motion.flat != flat)
            initialize(entity, motion, flat);

        boolean liquid = entity.isInWater() || entity.isInLava();
        float time = (entity.tickCount + partialTicks) / 20f;

        boolean airborne = !entity.onGround() && !liquid;
        if (flat) {
            updateFlat(motion, entity, airborne, liquid, time, dt);
            return;
        }

        if (airborne) {
            Vec3 velocity = entity.getDeltaMovement();
            float speed = (float) velocity.length() * 20f;
            float spin = Math.clamp(speed * 85f, 140f, 720f);
            float blend = 1f - (float) Math.exp(-6f * dt);
            motion.pitchVelocity += (spin * motion.direction - motion.pitchVelocity) * blend;
            motion.rollVelocity += (spin * 0.4f * motion.rollDirection - motion.rollVelocity) * blend;
            motion.pitch += motion.pitchVelocity * dt;
            motion.roll += motion.rollVelocity * dt;
        } else {
            float pitchTarget;
            float rollTarget;
            float stiffness;
            float damping;
            boolean freeRoll = flat;
            if (liquid) {
                float sway = motion.phase;
                pitchTarget = flat
                        ? nearest(motion.pitch, 90f, 180f) + Mth.sin(time * 1.6f + sway) * 10f
                        : nearest(motion.pitch, 0f, 90f) + Mth.sin(time * 1.3f + sway) * 8f;
                rollTarget = nearest(motion.roll, 0f, 90f) + Mth.cos(time * 1.1f + sway) * 8f;
                freeRoll = false;
                stiffness = WATER_STIFFNESS;
                damping = WATER_DAMPING;
            } else {
                pitchTarget = flat ? nearest(motion.pitch, 90f, 180f) : nearest(motion.pitch, 0f, 90f);
                rollTarget = nearest(motion.roll, 0f, 90f);
                stiffness = GROUND_STIFFNESS;
                damping = GROUND_DAMPING;
            }

            float remaining = dt;
            float criticalDamping = 2f * (float) Math.sqrt(stiffness) * damping;
            while (remaining > 0f) {
                float step = Math.min(STEP, remaining);
                remaining -= step;
                motion.pitchVelocity += ((pitchTarget - motion.pitch) * stiffness - motion.pitchVelocity * criticalDamping) * step;
                motion.pitch += motion.pitchVelocity * step;
                if (freeRoll)
                    motion.rollVelocity -= motion.rollVelocity * Math.min(1f, 8f * step);
                else
                    motion.rollVelocity += ((rollTarget - motion.roll) * stiffness - motion.rollVelocity * criticalDamping) * step;
                motion.roll += motion.rollVelocity * step;
            }
        }

        motion.pitch = wrap(motion.pitch);
        motion.roll = wrap(motion.roll);
    }

    private static void updateFlat(Motion motion, ItemEntity entity, boolean airborne, boolean liquid, float time, float dt) {
        float speed = (float) entity.getDeltaMovement().length() * 20f;
        float pitchTarget = nearest(motion.pitch, 90f, 180f);
        float tiltXTarget = 0f;
        float tiltZTarget = 0f;
        float stiffness = GROUND_STIFFNESS;
        float damping = GROUND_DAMPING;

        motion.airborne = airborne;
        motion.frameDelta = dt;
        if (airborne) {
            float amplitude = Math.clamp(speed * 2f, 4f, 12f);
            tiltXTarget = Mth.sin(time * 5.1f + motion.phase) * amplitude;
            tiltZTarget = Mth.cos(time * 3.9f + motion.phase * 1.3f) * amplitude;
            float blend = 1f - (float) Math.exp(-5f * dt);
            float flip = Math.clamp(speed * 45f, 150f, 420f) * motion.direction;
            float spin = Math.clamp(speed * 30f, 60f, 260f) * motion.rollDirection;
            motion.pitchVelocity += (flip - motion.pitchVelocity) * blend;
            motion.spinVelocity += (spin - motion.spinVelocity) * blend;
            stiffness = FLUTTER_STIFFNESS;
            damping = FLUTTER_DAMPING;
        } else if (liquid) {
            tiltXTarget = Mth.sin(time * 1.6f + motion.phase) * 9f;
            tiltZTarget = Mth.cos(time * 1.2f + motion.phase) * 7f;
            motion.spinVelocity += (14f * motion.direction - motion.spinVelocity) * (1f - (float) Math.exp(-2f * dt));
            stiffness = WATER_STIFFNESS;
            damping = WATER_DAMPING;
        } else {
            motion.spinVelocity *= (float) Math.exp(-7f * dt);
        }

        float remaining = dt;
        float criticalDamping = 2f * (float) Math.sqrt(stiffness) * damping;
        while (remaining > 0f) {
            float step = Math.min(STEP, remaining);
            remaining -= step;
            if (!airborne)
                motion.pitchVelocity += ((pitchTarget - motion.pitch) * stiffness - motion.pitchVelocity * criticalDamping) * step;
            motion.pitch += motion.pitchVelocity * step;
            motion.tiltXVelocity += ((tiltXTarget - motion.tiltX) * stiffness - motion.tiltXVelocity * criticalDamping) * step;
            motion.tiltX += motion.tiltXVelocity * step;
            motion.tiltZVelocity += ((tiltZTarget - motion.tiltZ) * stiffness - motion.tiltZVelocity * criticalDamping) * step;
            motion.tiltZ += motion.tiltZVelocity * step;
        }

        motion.yaw = wrapRadians(motion.yaw + motion.spinVelocity * Mth.DEG_TO_RAD * dt);
        motion.pitch = wrap(motion.pitch);
    }

    public static boolean submit(ItemClusterRenderState state, Entity entity, PoseStack poseStack, SubmitNodeCollector collector, RandomSource random) {
        if (state.item.isEmpty() || entity == null)
            return false;

        Motion motion = MOTIONS.get(entity);
        if (motion == null || !motion.initialized)
            return false;

        AABB box = state.item.getModelBoundingBox();
        boolean flat = box.getZsize() <= FLAT_DEPTH_THRESHOLD;
        int amount = state.count;
        float centerX = (float) (box.minX + box.maxX) * 0.5f;
        float centerY = (float) (box.minY + box.maxY) * 0.5f;
        float centerZ = (float) (box.minZ + box.maxZ) * 0.5f;
        float halfX = (float) box.getXsize() * 0.5f;
        float halfY = (float) box.getYsize() * 0.5f;
        float halfZ = (float) box.getZsize() * 0.5f;
        if (amount > 1) {
            if (flat) {
                halfZ += (float) box.getZsize() * 1.5f * (amount - 1) * 0.5f;
            } else {
                halfX += PILE_SPREAD;
                halfZ += PILE_SPREAD;
            }
        }

        ROTATION.rotationX(motion.tiltX * Mth.DEG_TO_RAD)
                .rotateZ(motion.tiltZ * Mth.DEG_TO_RAD)
                .rotateY(motion.yaw)
                .rotateX(motion.pitch * Mth.DEG_TO_RAD)
                .rotateZ(motion.roll * Mth.DEG_TO_RAD);
        MATRIX.set(ROTATION);
        float lift = Math.abs(MATRIX.m01) * halfX + Math.abs(MATRIX.m11) * halfY + Math.abs(MATRIX.m21) * halfZ;
        if (flat) {
            float target = motion.airborne ? (float) Math.sqrt(halfX * halfX + halfY * halfY + halfZ * halfZ) : lift;
            if (motion.smoothedLift < 0f)
                motion.smoothedLift = target;
            else
                motion.smoothedLift += (target - motion.smoothedLift) * (1f - (float) Math.exp(-14f * motion.frameDelta));
            lift = motion.airborne ? motion.smoothedLift : Math.max(lift, motion.smoothedLift);
        }

        poseStack.pushPose();
        poseStack.translate(0f, lift + GROUND_EPSILON, 0f);
        poseStack.rotate(ROTATION);
        poseStack.translate(-centerX, -centerY, -centerZ);
        submitPile(state, poseStack, collector, random, box, flat, centerX, centerY, centerZ);
        poseStack.popPose();
        return true;
    }

    private static void submitPile(ItemClusterRenderState state, PoseStack poseStack, SubmitNodeCollector collector, RandomSource random,
                                   AABB box, boolean flat, float centerX, float centerY, float centerZ) {
        int amount = state.count;
        int light = state.lightCoords;
        ItemStackRenderState item = state.item;
        random.setSeed(state.seed);

        if (flat) {
            float offsetZ = (float) box.getZsize() * 1.5f;
            poseStack.translate(0f, 0f, -(offsetZ * (amount - 1) / 2f));
            item.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
            poseStack.translate(0f, 0f, offsetZ);
            for (int i = 1; i < amount; i++) {
                poseStack.pushPose();
                float offsetX = (random.nextFloat() * 2f - 1f) * PILE_SPREAD * 0.5f;
                float offsetY = (random.nextFloat() * 2f - 1f) * PILE_SPREAD * 0.5f;
                poseStack.translate(offsetX, offsetY, 0f);
                PILE_ROTATION.rotationZ((random.nextFloat() * 2f - 1f) * 0.6f);
                poseStack.rotateAround(PILE_ROTATION, centerX, centerY, centerZ);
                item.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
                poseStack.popPose();
                poseStack.translate(0f, 0f, offsetZ);
            }
            return;
        }

        item.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
        for (int i = 1; i < amount; i++) {
            poseStack.pushPose();
            float offsetX = (random.nextFloat() * 2f - 1f) * PILE_SPREAD;
            float offsetZ = (random.nextFloat() * 2f - 1f) * PILE_SPREAD;
            poseStack.translate(offsetX, 0f, offsetZ);
            PILE_ROTATION.rotationY(random.nextFloat() * Mth.TWO_PI);
            poseStack.rotateAround(PILE_ROTATION, centerX, centerY, centerZ);
            item.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
            poseStack.popPose();
        }
    }

    private static void initialize(ItemEntity entity, Motion motion, boolean flat) {
        RandomSource seed = RandomSource.create(entity.getId() * 31L + Float.floatToIntBits(entity.bobOffs));
        motion.initialized = true;
        motion.flat = flat;
        motion.yaw = entity.bobOffs;
        motion.phase = seed.nextFloat() * Mth.TWO_PI;
        motion.direction = seed.nextBoolean() ? 1f : -1f;
        motion.rollDirection = seed.nextBoolean() ? 1f : -1f;
        motion.pitchVelocity = 0f;
        motion.rollVelocity = 0f;
        motion.spinVelocity = 0f;
        motion.smoothedLift = -1f;
        motion.tiltX = 0f;
        motion.tiltZ = 0f;
        motion.tiltXVelocity = 0f;
        motion.tiltZVelocity = 0f;
        if (flat) {
            motion.pitch = seed.nextBoolean() ? 90f : -90f;
            motion.roll = 0f;
            if (!entity.onGround()) {
                motion.tiltX = (seed.nextFloat() * 2f - 1f) * 25f;
                motion.tiltZ = (seed.nextFloat() * 2f - 1f) * 25f;
            }
        } else if (entity.onGround() || entity.isInWater() || entity.isInLava()) {
            motion.pitch = flat ? 90f : 0f;
            motion.roll = 0f;
        } else {
            motion.pitch = seed.nextFloat() * 360f - 180f;
            motion.roll = seed.nextFloat() * 360f - 180f;
        }
    }

    private static float nearest(float angle, float base, float period) {
        return base + Math.round((angle - base) / period) * period;
    }

    private static float wrap(float angle) {
        if (angle >= 180f || angle < -180f)
            return angle - (float) Math.floor((angle + 180f) / 360f) * 360f;
        return angle;
    }

    private static float wrapRadians(float angle) {
        return angle - (float) Math.floor(angle / Mth.TWO_PI) * Mth.TWO_PI;
    }

    private static final class Motion {
        private boolean initialized;
        private boolean flat;
        private long lastNanos;
        private float yaw;
        private float pitch;
        private float roll;
        private float pitchVelocity;
        private float rollVelocity;
        private float spinVelocity;
        private float tiltX;
        private boolean airborne;
        private float frameDelta;
        private float smoothedLift = -1f;
        private float tiltZ;
        private float tiltXVelocity;
        private float tiltZVelocity;
        private float direction;
        private float rollDirection;
        private float phase;
    }
}
