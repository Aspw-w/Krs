package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.Chams;
import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    @ModifyExpressionValue(method = "submitBlockOutline", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/state/WindowRenderState;appropriateLineWidth:F"))
    private float legacyRendererOutlineWidthHook(float original) {
        return LegacyRenderer.outlineWidth(original);
    }

    @Inject(method = "submitEntities", at = @At("HEAD"))
    private void krs$prepareChams(PoseStack poseStack, LevelRenderState levelRenderState, SubmitNodeCollector output, CallbackInfo ci) {
        Chams.prepareFrame(levelRenderState);
    }
}
