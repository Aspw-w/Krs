package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.world.Nuker;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockItem.class)
public abstract class BlockItemMixin {

    @WrapOperation(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/BlockItem;placeBlock(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean krs$notifyPlacedBlock(BlockItem item, BlockPlaceContext context, BlockState state, Operation<Boolean> original) {
        boolean placed = original.call(item, context, state);
        if (placed && context.getLevel().isClientSide() && context.getPlayer() == Minecraft.getInstance().player)
            Nuker.onBlockPlaced(context.getClickedPos());
        return placed;
    }
}
