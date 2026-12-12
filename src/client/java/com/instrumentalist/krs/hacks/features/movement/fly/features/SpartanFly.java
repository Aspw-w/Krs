package com.instrumentalist.krs.hacks.features.movement.fly.features;

import com.instrumentalist.krs.events.features.*;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyEvent;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyModule;
import com.instrumentalist.krs.utils.move.MovementUtil;
import com.instrumentalist.krs.utils.packet.PacketUtil;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class SpartanFly implements FlyEvent {

    public static double startY = -10.0;
    public static boolean placed;
    public static boolean sneaking;

    @Override
    public String getName() {
        return "Spartan";
    }

    public static void enable() {
        placed = false;
        startY = -10.0;
        sneaking = mc.options != null && mc.options.keyShift.isDown();
        if (sneaking)
            mc.options.keyShift.setDown(false);
    }

    private static boolean isSneakKeyDown() {
        return InputConstants.isKeyDown(InputConstants.getKey(mc.options.keyShift.saveString()).getValue());
    }

    private static boolean isOnGround(double offset) {
        return !mc.level.noCollision(mc.player, mc.player.getBoundingBox().expandTowards(0.0, -offset, 0.0));
    }

    private static void setMoveSpeed(MoveEvent event, double speed) {
        Vec3 movement = MovementUtil.getMovementVector(speed);
        event.x = movement.x;
        event.z = movement.z;
        MovementUtil.setVelocityXZ(movement.x, movement.z);
    }

    private static double getStartY() {
        double y = mc.player.getY();
        if (mc.options.keyJump.isDown())
            return sneaking ? y : y + 1.0;
        return sneaking ? y - 1.0 : y;
    }

    private static int findBlockSlot() {
        int selected = mc.player.getInventory().getSelectedSlot();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem)
                return i == selected ? -2 : i;
        }
        return -1;
    }

    private static void jump(MoveEvent event) {
        mc.player.jumpFromGround();
        event.y = mc.player.getDeltaMovement().y;
        setMoveSpeed(event, 0.35);
        startY = getStartY();
    }

    @Override
    public void onUpdate(UpdateEvent event) {
    }

    @Override
    public void onMotion(MotionEvent event) {
        if (mc.player == null || event.post) return;

        if (FlyModule.spartanGroundSpoof.get() && placed) {
            placed = false;
            event.onGround = true;
        }
    }

    @Override
    public void onMove(MoveEvent event) {
        if (mc.player == null || mc.level == null) return;

        if (mc.player.onGround() || isOnGround(0.001)) {
            jump(event);
        } else if (event.y < 0.0) {
            if (startY == mc.player.getY()) {
                jump(event);
            } else if (mc.player.getY() + event.y < startY) {
                placed = true;
                int slot = findBlockSlot();
                if (slot >= 0)
                    PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(slot));

                if (slot >= 0 || mc.player.getMainHandItem().getItem() instanceof BlockItem) {
                    BlockHitResult hitResult = new BlockHitResult(
                            mc.player.position().add(0.0, -2.0, 0.0),
                            Direction.UP,
                            mc.player.blockPosition().offset(0, -2, 0),
                            false
                    );
                    PacketUtil.sendPacket(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hitResult, 0));
                }

                if (slot >= 0)
                    PacketUtil.sendPacket(new ServerboundSetCarriedItemPacket(mc.player.getInventory().getSelectedSlot()));

                event.y = startY - mc.player.getY();
            }
        }

        MovementUtil.setVelocity(event.x, event.y, event.z);
    }

    @Override
    public void onTick(TickEvent event) {
        if (mc.options == null) return;

        sneaking = isSneakKeyDown();
        if (mc.options.keyShift.isDown())
            mc.options.keyShift.setDown(false);
    }

    @Override
    public void onSendPacket(SendPacketEvent event) {
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
    }

    @Override
    public void onBlock(BlockEvent event) {
    }
}
