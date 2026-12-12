package com.instrumentalist.krs.hacks.features.movement.fly.features;

import com.instrumentalist.krs.events.features.*;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyEvent;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyModule;
import com.instrumentalist.krs.utils.move.MovementUtil;
import com.instrumentalist.krs.utils.packet.PacketUtil;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.Set;

public class LibreCraftFly implements FlyEvent {

    public static int ticks;

    @Override
    public String getName() {
        return "Librecraft";
    }

    public static void enable() {
        ticks = 0;
        if (mc.options != null && mc.options.keyShift.isDown())
            mc.options.keyShift.setDown(false);
    }

    public static void disable() {
        if (mc.player == null) return;

        MovementUtil.stopXZ();
        if (mc.player.getDeltaMovement().y > 0.0)
            MovementUtil.setVelocityY(-0.0789);
    }

    private static void setMoveSpeed(MoveEvent event, double speed) {
        Vec3 movement = MovementUtil.getMovementVector(speed);
        event.x = movement.x;
        event.z = movement.z;
        MovementUtil.setVelocityXZ(movement.x, movement.z);
    }

    @Override
    public void onUpdate(UpdateEvent event) {
    }

    @Override
    public void onMotion(MotionEvent event) {
        if (mc.player == null || event.post) return;

        ticks++;
        if (ticks == 2) {
            event.y = 0.1;
        } else if (ticks > 2) {
            if (ticks >= 20 && ticks % 20 == 0) {
                event.y = 0.1;
            } else {
                event.cancel();
            }
        }

        event.forcePosition = true;
    }

    @Override
    public void onMove(MoveEvent event) {
        if (mc.player == null) return;

        if (ticks > 0) {
            event.y = 0.0;
            setMoveSpeed(event, 0.0);
        } else if (ticks == -1) {
            event.y = 0.299;
            MovementUtil.setVelocityY(event.y);
            setMoveSpeed(event, FlyModule.libreCraftSpeed.get());
        } else if (ticks == 0) {
            event.y = 0.0;
            MovementUtil.setVelocityY(event.y);
            setMoveSpeed(event, 0.35);
        }
    }

    @Override
    public void onTick(TickEvent event) {
        if (mc.options != null && mc.options.keyShift.isDown())
            mc.options.keyShift.setDown(false);
    }

    @Override
    public void onSendPacket(SendPacketEvent event) {
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
        if (mc.player == null) return;

        if (event.packet instanceof ClientboundPlayerPositionPacket packet) {
            if (ticks >= 1)
                ticks = -1;

            Set<Relative> relatives = EnumSet.noneOf(Relative.class);
            relatives.addAll(packet.relatives());
            relatives.remove(Relative.Y_ROT);
            relatives.remove(Relative.X_ROT);

            event.cancel();
            PacketUtil.handlePacket(new ClientboundPlayerPositionPacket(
                    packet.id(),
                    packet.change().withRotation(mc.player.getYRot(), mc.player.getXRot()),
                    relatives
            ));
        }
    }

    @Override
    public void onBlock(BlockEvent event) {
    }
}
