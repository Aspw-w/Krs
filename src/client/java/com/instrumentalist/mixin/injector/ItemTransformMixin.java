package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.render.FirstPersonItemScale;
import com.instrumentalist.krs.utils.render.LegacyItemTransform;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemTransform.class)
public abstract class ItemTransformMixin {

    @Inject(method = "apply", at = @At("HEAD"), cancellable = true)
    private void krs$legacyItemTransform(boolean applyLeftHandFix, PoseStack.Pose pose, CallbackInfo ci) {
        if (!LegacyItemTransform.isActive())
            return;

        ci.cancel();
        pose.mulPose(LegacyItemTransform.get());
        float scale = FirstPersonItemScale.get();
        if (scale != 1.0F)
            pose.scale(scale, scale, scale);
        pose.translate(-0.5F, -0.5F, -0.5F);
    }

    @Inject(method = "apply", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;scale(FFF)V", shift = At.Shift.AFTER))
    private void krs$scaleFirstPersonItem(boolean applyLeftHandFix, PoseStack.Pose pose, CallbackInfo ci) {
        float scale = FirstPersonItemScale.get();
        if (scale != 1.0F)
            pose.scale(scale, scale, scale);
    }
}
