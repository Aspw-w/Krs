package com.instrumentalist.krs.hacks.features.movement.fly.features;

import com.instrumentalist.krs.events.features.*;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.movement.InventoryMove;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyEvent;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyModule;
import com.instrumentalist.krs.utils.ChatUtil;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.instrumentalist.krs.utils.move.InputUtil;
import com.instrumentalist.krs.utils.move.MovementUtil;
import com.instrumentalist.krs.utils.packet.BlinkUtil;
import com.instrumentalist.krs.utils.packet.PacketUtil;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class WatchdogLegacyFly implements FlyEvent {

    @Override
    public String getName() {
        return "Watchdog Legacy";
    }

    private enum State {
        HYPIXEL,
        FALL_VANILLA,
        FLAG_VANILLA
    }

    private static final float VANILLA_H_SPEED = 3.0f;
    private static final float FALL_V_SPEED = 0.42f;
    private static final float FLAG_V_SPEED = 2.0f;
    private static final long FLAG_WINDOW_MS = 6000L;
    private static final double FALL_THRESHOLD = 3.0;

    public static double moveSpeed = 0.0;
    private static volatile boolean flagged = false;
    private static boolean started = false;
    private static boolean airStart = false;
    private static long startTime = 0L;
    private static State state = State.HYPIXEL;
    private static final long PEARL_WINDOW_MS = 3000L;
    private static final long FLAG_FLY_MS = 3000L;
    private static long flagVanillaStartTime = 0L;
    private static volatile long lastPearlTime = 0L;
    private static volatile long pearlThrowTime = 0L;
    private static final long PEARL_PENDING_MS = 10000L;
    private static final long DAMAGE_TIMEOUT_MS = 5000L;
    private static boolean awaitingDamage = false;
    private static boolean blinking = false;
    private static boolean skipMotionTick = false;
    private static long damageRequestTime = 0L;

    public static void trackPearl(Packet<?> packet) {
        LocalPlayer player = mc.player;
        if (player == null || !(packet instanceof ServerboundUseItemPacket useItemPacket)) return;

        ItemStack stack = player.getItemInHand(useItemPacket.hand());
        if (stack.is(Items.ENDER_PEARL) && !player.getCooldowns().isOnCooldown(stack)) {
            lastPearlTime = System.currentTimeMillis();
            pearlThrowTime = lastPearlTime;
        }
    }

    private static boolean pearlPending() {
        return pearlThrowTime != 0L && System.currentTimeMillis() - pearlThrowTime <= PEARL_PENDING_MS;
    }

    private static boolean inPearlWindow() {
        return lastPearlTime != 0L && System.currentTimeMillis() - lastPearlTime <= PEARL_WINDOW_MS;
    }

    public static void enable() {
        releaseBlink(true);
        flagged = false;
        started = false;
        airStart = false;
        awaitingDamage = false;
        skipMotionTick = false;
        damageRequestTime = 0L;
        startTime = 0L;
        state = State.HYPIXEL;

        LocalPlayer player = mc.player;
        if (player != null && !player.onGround() && player.getDeltaMovement().y < 0 && player.fallDistance >= FALL_THRESHOLD) {
            state = State.FALL_VANILLA;
            started = true;
            TimerUtil.reset();
        }
    }

    private static boolean waitingForSelfDamage(LocalPlayer player) {
        return player != null && state == State.HYPIXEL && !started && !inPearlWindow()
                && player.onGround() && player.hurtTime > 0;
    }

    private static boolean start(LocalPlayer player) {
        if (player.onGround()) {
            if (player.hurtTime > 0)
                return false;

            startTime = System.currentTimeMillis();

            for (int i = 0; i < 65; i++) {
                PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(player.position().x, player.position().y + 0.049, player.position().z, false, false));
                PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(player.position().x, player.position().y, player.position().z, false, false));
            }
            PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(player.position().x, player.position().y, player.position().z, true, false));

            BlinkUtil.INSTANCE.doBlink();
            blinking = true;
            awaitingDamage = true;
            damageRequestTime = System.currentTimeMillis();
            moveSpeed = 0.0;
            TimerUtil.reset();
        } else {
            startTime = System.currentTimeMillis();
            airStart = true;
            skipMotionTick = true;
            moveSpeed = 0.25;
        }
        return true;
    }

    private static void boost(LocalPlayer player) {
        awaitingDamage = false;
        skipMotionTick = true;
        startTime = System.currentTimeMillis();
        player.jumpFromGround();
        moveSpeed = 1.6;
    }

    private static void releaseBlink(boolean flush) {
        if (!blinking) return;
        blinking = false;
        BlinkUtil.INSTANCE.sync(flush, true);
        BlinkUtil.INSTANCE.stopBlink();
    }

    public static void disable() {
        releaseBlink(!awaitingDamage);
        flagged = false;
        started = false;
        airStart = false;
        awaitingDamage = false;
        skipMotionTick = false;
        damageRequestTime = 0L;
        startTime = 0L;
        state = State.HYPIXEL;
        moveSpeed = 0.0;
        MovementUtil.stopMoving();
        MovementUtil.setVelocityY(0.0);
        TimerUtil.reset();
    }

    private static void vanillaMotion(float vSpeed) {
        float yMotion = 0f;

        if (InputConstants.isKeyDown(InputConstants.getKey(mc.options.keyJump.saveString()).getValue()) && InventoryMove.canMoveFreely())
            yMotion += vSpeed;

        if (InputConstants.isKeyDown(InputConstants.getKey(mc.options.keyShift.saveString()).getValue()) && InventoryMove.canMoveFreely())
            yMotion -= vSpeed;

        MovementUtil.setVelocityY(yMotion);
        MovementUtil.strafe(VANILLA_H_SPEED);
    }

    @Override
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null) return;

        if (inPearlWindow()) {
            flagged = false;
            TimerUtil.reset();
            vanillaMotion(FLAG_V_SPEED);
            return;
        }

        if (flagged) {
            flagged = false;

            if (state == State.HYPIXEL) {
                if (airStart && System.currentTimeMillis() - startTime <= FLAG_WINDOW_MS) {
                    state = State.FLAG_VANILLA;
                    flagVanillaStartTime = System.currentTimeMillis();
                    moveSpeed = 0.0;
                    TimerUtil.reset();
                } else {
                    FlyModule flyModule = ModuleManager.getModule(FlyModule.class);
                    if (flyModule != null)
                        flyModule.setState(false);
                    return;
                }
            }
        }

        if (awaitingDamage || waitingForSelfDamage(mc.player)) {
            LocalPlayer player = mc.player;
            TimerUtil.timerSpeed = 0.6f;
            InputUtil.stop(player.input);
            MovementUtil.setVelocityY(0.0);
            MovementUtil.stopMoving();
            return;
        }

        if (state == State.FLAG_VANILLA && System.currentTimeMillis() - flagVanillaStartTime > FLAG_FLY_MS) {
            FlyModule flyModule = ModuleManager.getModule(FlyModule.class);
            if (flyModule != null)
                flyModule.setState(false);
            return;
        }

        if (state == State.FALL_VANILLA)
            vanillaMotion(FALL_V_SPEED);
        else if (state == State.FLAG_VANILLA)
            vanillaMotion(FLAG_V_SPEED);
        else if (started) {
            if (skipMotionTick)
                skipMotionTick = false;
            else hypixelMotion(mc.player);
        }
    }

    private static void hypixelMotion(LocalPlayer player) {
        player.getAbilities().flying = false;
        MovementUtil.setVelocityY(0.0);

        if (!MovementUtil.isMoving() || player.horizontalCollision)
            moveSpeed = 0.25;

        for (int i = 0; i < 2; i++) {
            if (moveSpeed > 0.25)
                moveSpeed -= moveSpeed / 249;
        }

        if (moveSpeed >= 1.35) {
            TimerUtil.timerSpeed = 2.5f;
        } else {
            TimerUtil.timerSpeed = 1.1f;
        }

        MovementUtil.strafe((float) moveSpeed);
    }

    @Override
    public void onMotion(MotionEvent event) {
        var player = mc.player;
        if (player == null) return;

        if (state != State.HYPIXEL || inPearlWindow()) return;

        event.callInPost = true;

        if (!started) {
            if (waitingForSelfDamage(player)) {
                TimerUtil.timerSpeed = 0.6f;
                MovementUtil.stopMoving();
            }
            if (event.post)
                started = start(player);
            return;
        }

        if (awaitingDamage) {
            MovementUtil.stopMoving();
            if (!event.post) return;

            if (player.hurtTime > 0) {
                awaitingDamage = false;
                releaseBlink(true);
                boost(player);
            } else if (System.currentTimeMillis() - damageRequestTime > DAMAGE_TIMEOUT_MS) {
                FlyModule flyModule = ModuleManager.getModule(FlyModule.class);
                if (flyModule != null)
                    flyModule.setState(false);
            }
            return;
        }

        event.onGround = true;

        if (!event.post) {
            if (moveSpeed >= 1.1) {
                if (moveSpeed < 1.15 && player.tickCount % 3 == 0) {
                    PacketUtil.sendPacket(new ServerboundMovePlayerPacket.Pos(player.position().x, player.position().y, player.position().z, true, false));
                }
                player.setPos(player.getX(), player.position().y + 1.0E-10, player.getZ());
            } else {
                player.setPos(player.getX(), player.getY() - 8e-6, player.getZ());
            }
        }
    }

    @Override
    public void onMove(MoveEvent event) {
    }

    @Override
    public void onTick(TickEvent event) {
        if (mc.player == null) return;

        if (state != State.HYPIXEL || inPearlWindow()) {
            mc.options.keyShift.setDown(false);
            return;
        }

        if (moveSpeed > 0 || awaitingDamage || waitingForSelfDamage(mc.player))
            mc.options.keyJump.setDown(false);
    }

    @Override
    public void onSendPacket(SendPacketEvent event) {
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
        if (!(event.packet instanceof ClientboundPlayerPositionPacket)) return;

        if (pearlPending()) {
            pearlThrowTime = 0L;
            lastPearlTime = System.currentTimeMillis();
            return;
        }

        flagged = true;
    }

    @Override
    public void onBlock(BlockEvent event) {
    }
}
