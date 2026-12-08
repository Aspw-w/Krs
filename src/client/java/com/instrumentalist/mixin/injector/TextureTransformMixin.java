package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.utils.render.LegacyGlint;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TextureTransform.class)
public abstract class TextureTransformMixin {

    @Inject(method = "setupGlintTexturing", at = @At("HEAD"), cancellable = true)
    private static void legacyRendererGlintHook(float scale, CallbackInfoReturnable<Matrix4f> cir) {
        if (LegacyRenderer.isGlintActive())
            cir.setReturnValue(LegacyGlint.matrix(scale));
    }
}
