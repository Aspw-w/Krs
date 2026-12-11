package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import com.instrumentalist.krs.hacks.features.world.Xray;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", remap = false)
public abstract class DefaultFluidRendererMixin {
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/world/LevelSlice;useAmbientOcclusion()Z"), require = 0)
    private boolean legacyRendererFluidLightingHook(boolean original) {
        return original && !LegacyRenderer.isShadingActive();
    }

    @Unique
    private static final int[] KRS$FULL_LIGHT = {LightCoordsUtil.FULL_BRIGHT, LightCoordsUtil.FULL_BRIGHT, LightCoordsUtil.FULL_BRIGHT, LightCoordsUtil.FULL_BRIGHT};

    @Unique
    private boolean krs$fullBright;

    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void krs$prepareXrayFluidFullBright(CallbackInfo ci, @Local(argsOnly = true) FluidState fluidState,
                                                @Local(argsOnly = true, ordinal = 0) BlockPos blockPos) {
        krs$fullBright = Xray.shouldFullBright(fluidState.createLegacyBlock(), blockPos, Minecraft.getInstance().level);
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/world/LevelSlice;useAmbientOcclusion()Z"),
            require = 0
    )
    private boolean krs$xrayFluidFlatLighting(boolean original) {
        return original && !krs$fullBright;
    }

    @ModifyExpressionValue(
            method = "writeQuad",
            at = @At(value = "FIELD", target = "Lnet/caffeinemc/mods/sodium/client/model/light/data/QuadLightData;lm:[I", opcode = Opcodes.GETFIELD),
            require = 0
    )
    private int[] krs$xrayFluidFullLight(int[] original) {
        return krs$fullBright ? KRS$FULL_LIGHT : original;
    }

    @ModifyReturnValue(
            method = "isFullBlockFluidSideVisible(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)Z",
            at = @At("RETURN"),
            require = 0
    )
    private boolean krs$xrayRevealFluidSide(boolean original, BlockGetter view, BlockPos selfPos, Direction facing, FluidState fluid) {
        if (original || !Xray.isActive())
            return original;
        BlockPos neighborPos = selfPos.relative(facing);
        return Xray.revealsFluidFace(fluid, selfPos, view.getBlockState(neighborPos), neighborPos, view);
    }

    @ModifyReturnValue(
            method = "isFluidSideExposed(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;F)Z",
            at = @At("RETURN"),
            require = 0
    )
    private boolean krs$xrayRevealFluidExposure(boolean original, BlockAndTintGetter world, BlockState ownBlockState, BlockPos neighborPos,
                                               Direction facing, float height) {
        if (original || height <= 0.0F || !Xray.isActive())
            return original;
        BlockPos neighbor = neighborPos.immutable();
        return Xray.revealsFluidFace(ownBlockState.getFluidState(), neighbor.relative(facing.getOpposite()), world.getBlockState(neighbor), neighbor, world);
    }

    @ModifyReturnValue(
            method = "getUpFaceExposureByNeighbors(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;)I",
            at = @At("RETURN"),
            require = 0
    )
    private int krs$xrayRevealFluidSurface(int original, BlockAndTintGetter level, BlockPos origin, FluidState fluidState) {
        if (original == 3 || !Xray.isActive())
            return original;
        BlockPos above = origin.above();
        return Xray.revealsFluidFace(fluidState, origin, level.getBlockState(above), above, level) ? 3 : original;
    }
}
