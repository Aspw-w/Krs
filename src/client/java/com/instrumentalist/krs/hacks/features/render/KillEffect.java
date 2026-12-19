package com.instrumentalist.krs.hacks.features.render;

import com.instrumentalist.krs.events.features.AttackEvent;
import com.instrumentalist.krs.events.features.ReceivedPacketEvent;
import com.instrumentalist.krs.events.features.TickEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.combat.KillAura;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.mixin.injector.LivingEntityAccessor;
import com.instrumentalist.mixin.injector.SwingStateAccessor;
import com.instrumentalist.mixin.oringo.ILegacyHeldItems;
import com.instrumentalist.mixin.oringo.ILegacySwing;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;
import com.instrumentalist.krs.utils.input.Keys;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public class KillEffect extends Module {
    @Setting
    private static final BooleanValue lightning = new BooleanValue("Lightning", true);

    @Setting
    private static final BooleanValue killSwing = new BooleanValue("Kill Swing", true);

    private static final AtomicInteger NEXT_CLIENT_ENTITY_ID = new AtomicInteger(-1);
    private static final float KILL_SWING_DELAY_TICKS = 2.0f;
    private boolean killSwingPending;
    private float killSwingDelay;
    private final Map<UUID, TrackedTarget> trackedTargets = new HashMap<>();
    private final Map<Integer, UUID> trackedEntityIds = new HashMap<>();

    public KillEffect() {
        super("Kill Effect", ModuleCategory.Render, Keys.KEY_UNKNOWN, false, false);
    }

    @Override
    public void onDisable() {
        killSwingPending = false;
        clearTrackedTargets();
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onWorld(WorldEvent event) {
        killSwingPending = false;
        clearTrackedTargets();
    }

    @Override
    public void onAttack(AttackEvent event) {
        if (mc.player == null || mc.level == null) return;

        Entity entity = event.entity;
        if (!(entity instanceof LivingEntity livingEntity) || entity == mc.player) return;

        TrackedTarget trackedTarget = new TrackedTarget(livingEntity);
        trackedTargets.put(trackedTarget.uuid, trackedTarget);
        trackedEntityIds.put(trackedTarget.entityId, trackedTarget.uuid);
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
        if (event == null || event.packet == null)
            return;

        Packet<?> packet = event.packet;
        if (mc.isSameThread()) {
            handleReceivedPacket(packet);
        } else {
            mc.execute(() -> handleReceivedPacket(packet));
        }
    }

    private void handleReceivedPacket(Packet<?> packet) {
        if (mc.level == null) return;

        if (packet instanceof ClientboundEntityEventPacket entityEventPacket
                && entityEventPacket.getEventId() == 3) {
            Entity entity = entityEventPacket.getEntity(mc.level);
            if (!(entity instanceof LivingEntity livingEntity)) return;

            TrackedTarget trackedTarget = removeTrackedTarget(livingEntity.getUUID());
            if (trackedTarget != null)
                onKilled(trackedTarget.currentPosition());
        } else if (packet instanceof ClientboundRemoveEntitiesPacket removeEntitiesPacket) {
            for (int entityId : removeEntitiesPacket.entityIds()) {
                TrackedTarget trackedTarget = removeTrackedTarget(entityId);
                if (trackedTarget == null) continue;

                Entity removedEntity = mc.level.getEntity(entityId);
                if (removedEntity != null)
                    trackedTarget.lastPosition = removedEntity.position();

                if (trackedTarget.trackedTicks <= 60)
                    onKilled(trackedTarget.currentPosition());
            }
        }
    }

    @Override
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            killSwingPending = false;
            clearTrackedTargets();
            return;
        }

        if (killSwingPending) {
            killSwingDelay -= TimerUtil.realTickStep();
            if (killSwingDelay <= 0.0f) {
                killSwingPending = false;
                playKillSwing();
            }
        }

        Iterator<Map.Entry<UUID, TrackedTarget>> iterator = trackedTargets.entrySet().iterator();
        while (iterator.hasNext()) {
            TrackedTarget trackedTarget = iterator.next().getValue();
            LivingEntity entity = trackedTarget.entity;

            if (!entity.isRemoved())
                trackedTarget.lastPosition = entity.position();

            if (isKilled(entity)) {
                onKilled(trackedTarget.currentPosition());
                iterator.remove();
                trackedEntityIds.remove(trackedTarget.entityId);
                continue;
            }

            trackedTarget.trackedTicks++;
            if (trackedTarget.trackedTicks > 80) {
                iterator.remove();
                trackedEntityIds.remove(trackedTarget.entityId);
            }
        }
    }

    private boolean isKilled(LivingEntity entity) {
        return entity.isDeadOrDying()
                || entity.getHealth() <= 0.0f
                || entity.getRemovalReason() == Entity.RemovalReason.KILLED;
    }

    private void onKilled(Vec3 position) {
        if (lightning.get())
            spawnLightning(position);

        if (killSwing.get()) {
            if (KILL_SWING_DELAY_TICKS <= 0.0f) {
                killSwingPending = false;
                playKillSwing();
            } else {
                killSwingDelay = KILL_SWING_DELAY_TICKS;
                killSwingPending = true;
            }
        }
    }

    private void playKillSwing() {
        LocalPlayer player = mc.player;
        if (player == null || !ModuleManager.getModuleState(KillAura.class) || !mc.options.getCameraType().isFirstPerson())
            return;

        SwingAnimation animation = player.getMainHandItem().getAttackAnimation();
        int duration = ((LivingEntityAccessor) player).krs$invokeGetModifiedSwingDuration(animation);
        ((SwingStateAccessor) ((LivingEntityAccessor) player).krs$getSwingState()).krs$invokeStart(InteractionHand.MAIN_HAND, animation, duration);
        ((ILegacySwing) player).krs$restartLegacySwing();
        ((ILegacyHeldItems) player.firstPersonHandsAndItems()).krs$restartMainHandEquip();
    }

    private void spawnLightning(Vec3 position) {
        if (!mc.isSameThread()) {
            mc.execute(() -> spawnLightning(position));
            return;
        }

        if (mc.level == null) return;

        LightningBolt lightningBolt = EntityTypes.LIGHTNING_BOLT.create(mc.level, EntitySpawnReason.TRIGGERED);
        if (lightningBolt == null) return;

        lightningBolt.setId(NEXT_CLIENT_ENTITY_ID.getAndDecrement());
        lightningBolt.setVisualOnly(true);
        lightningBolt.setSilent(true);
        lightningBolt.setPos(position);
        ThunderDetector.excludeLightningAt(position);
        mc.level.addEntity(lightningBolt);
    }

    private void clearTrackedTargets() {
        trackedTargets.clear();
        trackedEntityIds.clear();
    }

    private TrackedTarget removeTrackedTarget(UUID uuid) {
        TrackedTarget trackedTarget = trackedTargets.remove(uuid);
        if (trackedTarget != null)
            trackedEntityIds.remove(trackedTarget.entityId);

        return trackedTarget;
    }

    private TrackedTarget removeTrackedTarget(int entityId) {
        UUID uuid = trackedEntityIds.remove(entityId);
        if (uuid == null) return null;

        return trackedTargets.remove(uuid);
    }

    private static final class TrackedTarget {
        private final LivingEntity entity;
        private final UUID uuid;
        private final int entityId;
        private Vec3 lastPosition;
        private int trackedTicks;

        private TrackedTarget(LivingEntity entity) {
            this.entity = entity;
            this.uuid = entity.getUUID();
            this.entityId = entity.getId();
            this.lastPosition = entity.position();
        }

        private Vec3 currentPosition() {
            return entity.isRemoved() ? lastPosition : entity.position();
        }
    }
}
