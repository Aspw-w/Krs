package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.utils.render.LegacyAtmosphere;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin {

    @WrapOperation(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/CloudRenderer;render(Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
    private void legacyRendererCloudFogHook(CloudRenderer instance, RenderPass renderPass, RenderPipeline pipeline, Operation<Void> original) {
        if (!LegacyRenderer.isCloudsActive() || !LegacyRenderer.isFogActive()) {
            original.call(instance, renderPass, pipeline);
            return;
        }

        original.call(instance, renderPass, LegacyAtmosphere.cloudPipeline(pipeline, renderPass.activeSubpass()));
    }
}
