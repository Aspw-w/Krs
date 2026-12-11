package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.render.GraphicsApiCompatibility;
import com.instrumentalist.krs.utils.render.vulkan.VulkanUiPasses;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FrontendCommandEncoder.class)
public abstract class FrontendCommandEncoderMixin {

    @Inject(method = {
            "submit", "clearColorTexture", "clearColorAndDepthTextures", "clearDepthTexture", "clearStencilTexture",
            "writeToBuffer", "copyToBuffer", "writeToTexture*", "copyBufferToTexture*", "copyTextureToBuffer*",
            "copyTextureToTexture", "writeTimestamp"
    }, at = @At("HEAD"))
    private void krs$closeUiPassBeforeCommand(CallbackInfo ci) {
        VulkanUiPasses.closePending();
    }

    @Inject(method = {"createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;", "createFence"}, at = @At("HEAD"))
    private void krs$closeUiPassBeforeCreate(CallbackInfoReturnable<?> cir) {
        VulkanUiPasses.closePending();
    }

    // Synchronous compatibility layers record their uploads early and fill the staging data here.
    @Inject(method = "submit", at = @At("HEAD"))
    private void krs$completeCompatibilityReadbacks(CallbackInfo ci) {
        GraphicsApiCompatibility.completeDeferredReadbacks();
    }
}
