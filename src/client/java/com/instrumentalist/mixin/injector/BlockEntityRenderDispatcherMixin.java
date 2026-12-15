package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.Chams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {

    @WrapOperation(
            method = "submit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;submit(Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V")
    )
    private void krs$chams(BlockEntityRenderer<?, ?> renderer, BlockEntityRenderState state, PoseStack matrices, SubmitNodeCollector submitter, CameraRenderState cameraState, Operation<Void> original) {
        float scale = Chams.depthScale(state);
        if (scale >= 1.0f) {
            original.call(renderer, state, matrices, submitter, cameraState);
            return;
        }

        Chams.pushDepthScale(matrices, cameraState.viewRotationMatrix, scale);
        try {
            original.call(renderer, state, matrices, submitter, cameraState);
        } finally {
            matrices.popPose();
        }
    }
}
