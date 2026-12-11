package com.instrumentalist.krs.events.guards;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BlockEventCollisionGuard {
    private static final ThreadLocal<Boolean> BYPASS_BLOCK_EVENT = ThreadLocal.withInitial(() -> false);

    private BlockEventCollisionGuard() {
    }

    public static boolean isBypassingBlockEvent() {
        return BYPASS_BLOCK_EVENT.get();
    }

    public static boolean isLocalPlayerContext(CollisionContext context) {
        if (!(context instanceof EntityCollisionContext entityContext))
            return false;
        Entity entity = entityContext.getEntity();
        if (entity == null)
            return false;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null)
            return false;
        return entity == player || entity == player.getRootVehicle();
    }

    public static VoxelShape getOriginalCollisionShape(BlockState blockState, CollisionGetter collisionGetter, BlockPos blockPos, CollisionContext context) {
        boolean previous = BYPASS_BLOCK_EVENT.get();
        BYPASS_BLOCK_EVENT.set(true);

        try {
            return context.getCollisionShape(blockState, collisionGetter, blockPos);
        } finally {
            BYPASS_BLOCK_EVENT.set(previous);
        }
    }
}
