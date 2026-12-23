package com.instrumentalist.krs.hacks.features.combat;

import com.instrumentalist.krs.events.features.AttackEvent;
import com.instrumentalist.krs.events.features.MotionEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.events.features.SendPacketEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyModule;
import com.instrumentalist.krs.hacks.features.movement.speed.SpeedModule;
import com.instrumentalist.krs.utils.ChatUtil;
import com.instrumentalist.krs.utils.packet.PacketUtil;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.krs.utils.value.IntValue;
import com.instrumentalist.krs.utils.value.ListValue;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.mixin.injector.MultiPlayerGameModeAccessor;

import java.util.HashMap;
import java.util.Map;

public class Criticals extends Module {
    @Setting
    private final ListValue mode = new ListValue("Mode", new String[]{"Packet", "Less Packet", "Watchdog Legacy", "Cubecraft"}, "Packet");

    @Setting
    private final BooleanValue cooldownCheck = new BooleanValue("Cooldown Check", false, () -> mode.get().equalsIgnoreCase("packet") || mode.get().equalsIgnoreCase("less packet"));

    @Setting
    private final IntValue delay = new IntValue("Delay", 150, 0, 1000, "ms", () -> !mode.get().equalsIgnoreCase("cubecraft"));

    private final double[] packetValues = new double[]{0.0625D, 0.0D, 0.05D, 0.0D};
    private final double[] lessPacketValues = new double[]{0.0625D, 0.0D};

    private final Map<Integer, Integer> watchdogLegacyCritted = new HashMap<>();

    private double hoverOffset;
    private double serverFallDistance;
    private boolean holdingSpoofedFall;
    private double lastMotionY = Double.NaN;
    private long lastAttackMillis;
    private long lastCritMillis;

    public Criticals() {
        super("Criticals", ModuleCategory.Combat, Keys.KEY_UNKNOWN, false, true);
    }

    @Override
    public String tag() {
        return mode.get();
    }

    @Override
    public void onDisable() {
        watchdogLegacyCritted.clear();
        resetNoGround();
    }

    @Override
    public void onWorld(WorldEvent event) {
        watchdogLegacyCritted.clear();
        resetNoGround();
    }

    @Override
    public void onMotion(MotionEvent event) {
        if (event.post)
            return;

        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !mode.get().equalsIgnoreCase("cubecraft")) {
            resetNoGround();
            return;
        }

        boolean canSpoof = canSpoofGround(player);
        if (canSpoof && player.onGround() && isInCombat() && !isDestroying() && !WeaponExploit.isDrawingInstantBow()
                && mc.level.noCollision(player, player.getBoundingBox().move(0.0D, 2.0, 0.0D))) {
            hoverOffset = hoverOffset < 1 + 0.1 ? 2.0 : hoverOffset - 0.1;
            event.y += hoverOffset;
            event.onGround = false;
            holdingSpoofedFall = true;
        } else {
            hoverOffset = 0.0D;
            if (canSpoof && holdingSpoofedFall && !event.onGround
                    && serverFallDistance + predictFallDistance(player, event.y) >= 2.5D)
                event.onGround = true;
        }

        trackServerFallDistance(player, event);
    }

    private void trackServerFallDistance(LocalPlayer player, MotionEvent event) {
        double deltaY = Double.isNaN(lastMotionY) ? 0.0D : event.y - lastMotionY;
        lastMotionY = event.y;
        if (event.onGround || player.isInWater() || player.isInLava() || player.onClimbable()) {
            serverFallDistance = 0.0D;
            holdingSpoofedFall = false;
        } else if (deltaY > 0.0D) {
            serverFallDistance = 0.0D;
        } else {
            serverFallDistance -= deltaY;
        }
    }

    private boolean canSpoofGround(LocalPlayer player) {
        return !player.isSpectator()
                && !player.getAbilities().flying
                && !player.isFallFlying()
                && !player.isPassenger()
                && !player.isInWater()
                && !player.isInLava()
                && !player.onClimbable()
                && !ModuleManager.getModuleState(FlyModule.class);
    }

    private boolean isInCombat() {
        return System.currentTimeMillis() - lastAttackMillis < 10000L
                || ModuleManager.getModuleState(KillAura.class) && KillAura.closestEntity != null;
    }

    private boolean isDestroying() {
        return mc.gameMode != null && ((MultiPlayerGameModeAccessor) mc.gameMode).krs$isDestroying();
    }

    private double predictFallDistance(LocalPlayer player, double y) {
        Vec3 start = new Vec3(player.getX(), y, player.getZ());
        BlockHitResult hit = mc.level.clip(new ClipContext(start, start.subtract(0.0D, 64.0D, 0.0D),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
        double drop = hit.getType() == HitResult.Type.MISS ? 64.0D : y - hit.getLocation().y;
        double upwardVelocity = Math.max(0.0D, player.getDeltaMovement().y);
        return Math.max(0.0D, drop) + upwardVelocity * upwardVelocity / (2.0D * 0.08D);
    }

    private boolean isWatchdogLegacyCritted(Entity entity) {
        Integer hurtTimeAtCrit = watchdogLegacyCritted.get(entity.getId());
        if (hurtTimeAtCrit == null)
            return false;

        if (!(entity instanceof LivingEntity living) || living.hurtTime > hurtTimeAtCrit) {
            watchdogLegacyCritted.remove(entity.getId());
            return false;
        }

        watchdogLegacyCritted.put(entity.getId(), living.hurtTime);
        return true;
    }

    private void resetNoGround() {
        hoverOffset = 0.0D;
        serverFallDistance = 0.0D;
        holdingSpoofedFall = false;
        lastMotionY = Double.NaN;
    }

    @Override
    public void onEnable() {
        lastCritMillis = 0L;
    }

    @Override
    public void onSendPacket(SendPacketEvent event) {
        if (mc.player == null) return;

        Packet<?> packet = event.packet;

    }

    @Override
    public void onAttack(AttackEvent event) {
        var player = mc.player;
        if (player == null) return;
        lastAttackMillis = System.currentTimeMillis();
        if (mode.get().equalsIgnoreCase("cubecraft")) return;
        if (!player.onGround()
                || player.getMainHandItem().getItem() instanceof MaceItem
                || ModuleManager.getModuleState(FlyModule.class)
                || (ModuleManager.getModuleState(KillAura.class)
                && KillAura.closestEntity != null
                && (KillAura.usesPacketRandomTp()
                || (KillAura.usesPacketTpReach()
                && mc.player.distanceTo(KillAura.closestEntity) >= KillAura.attackRange.get()))))
            return;
        if (cooldownCheck.get() && player.getAttackStrengthScale(0f) < 0.8) return;
        if (System.currentTimeMillis() - lastCritMillis < delay.get()) return;

        Vec3 pos = player.position();
        boolean horizontalCollision = player.horizontalCollision;

        switch (mode.get().toLowerCase()) {
            case "packet":
                for (double critY : packetValues) {
                    PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(pos.x, pos.y + critY, pos.z, false, horizontalCollision));
                }
                lastCritMillis = System.currentTimeMillis();
                break;

            case "less packet":
                for (double critY : lessPacketValues) {
                    PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(pos.x, pos.y + critY, pos.z, false, horizontalCollision));
                }
                lastCritMillis = System.currentTimeMillis();
                break;

            case "watchdog legacy":
                if (event.entity == null || isWatchdogLegacyCritted(event.entity) || ModuleManager.getModuleState(SpeedModule.class))
                    break;
                for (double critY : lessPacketValues) {
                    PacketUtil.sendPacketAsSilent(new ServerboundMovePlayerPacket.Pos(pos.x, pos.y + critY, pos.z, false, horizontalCollision));
                }
                watchdogLegacyCritted.put(event.entity.getId(), event.entity instanceof LivingEntity living ? living.hurtTime : 0);
                lastCritMillis = System.currentTimeMillis();
                break;
        }
    }
}
