package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.world.Xray;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FluidRenderer.class)
public abstract class XrayFluidRendererMixin {

    @WrapOperation(
            method = "tesselate",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/FluidRenderer;isFaceOccludedByNeighbor(Lnet/minecraft/core/Direction;FLnet/minecraft/world/level/block/state/BlockState;)Z")
    )
    private boolean krs$xrayRevealFluidFace(Direction direction, float height, BlockState neighborState, Operation<Boolean> original,
                                            BlockAndTintGetter level, BlockPos pos, FluidRenderer.Output output, BlockState blockState, FluidState fluidState) {
        boolean occluded = original.call(direction, height, neighborState);
        if (!occluded || !Xray.isActive())
            return occluded;
        BlockPos neighborPos = pos.relative(direction);
        return !Xray.revealsFluidFace(fluidState, pos, neighborState, neighborPos, level);
    }

    @WrapOperation(
            method = "tesselate",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/FluidRenderer;getLightCoords(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I")
    )
    private int krs$xrayFluidFullBright(FluidRenderer renderer, BlockAndTintGetter lightLevel, BlockPos lightPos, Operation<Integer> original,
                                        BlockAndTintGetter level, BlockPos pos, FluidRenderer.Output output, BlockState blockState, FluidState fluidState) {
        if (Xray.shouldFullBright(fluidState.createLegacyBlock(), pos, level))
            return LightCoordsUtil.FULL_BRIGHT;
        return original.call(renderer, lightLevel, lightPos);
    }
}
