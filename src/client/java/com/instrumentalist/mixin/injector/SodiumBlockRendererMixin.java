package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.world.Xray;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.util.TriState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer", remap = false)
public abstract class SodiumBlockRendererMixin extends SodiumAbstractBlockRenderContextMixin {
    @ModifyExpressionValue(
            method = "processQuad",
            at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;getRenderType()Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"),
            require = 0
    )
    private ChunkSectionLayer krs$xrayForceTranslucentLayer(ChunkSectionLayer original) {
        if (krs$shouldApplyXrayOpacity()) {
            return ChunkSectionLayer.TRANSLUCENT;
        }

        return original;
    }

    @ModifyExpressionValue(
            method = "processQuad",
            at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;emissive()Z"),
            require = 0
    )
    private boolean krs$xrayFullBright(boolean original) {
        return original || krs$shouldApplyXrayFullBright();
    }

    @ModifyExpressionValue(
            method = "processQuad",
            at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;ambientOcclusion()Lnet/minecraft/util/TriState;"),
            require = 0
    )
    private TriState krs$xrayFullBrightDirectionalShade(TriState original) {
        return krs$shouldApplyXrayFullBright() ? TriState.FALSE : original;
    }

    @ModifyExpressionValue(
            method = "bufferQuad(Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;[FLnet/caffeinemc/mods/sodium/client/render/chunk/terrain/material/Material;)V",
            at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;baseColor(I)I"),
            require = 0
    )
    private int krs$xrayModifyQuadColor(int original) {
        if (krs$shouldApplyXrayOpacity()) {
            return original & Xray.getOpacityColorMask();
        }

        return original;
    }
}
