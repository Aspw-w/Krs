package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.Camera;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.pathways.HandRenderer", remap = false)
public abstract class HandRendererMixin {

    @Inject(method = "canRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void krs$hideHandWhileZooming(CallbackInfoReturnable<Boolean> cir) {
        if (Camera.shouldZoom())
            cir.setReturnValue(false);
    }

    @ModifyVariable(method = "renderSolid", at = @At("HEAD"), argsOnly = true, require = 0)
    private float krs$selfHandPartialTicks(float original, @Local(argsOnly = true) CameraRenderState cameraState) {
        return cameraState.cameraEntityPartialTicks;
    }
}
