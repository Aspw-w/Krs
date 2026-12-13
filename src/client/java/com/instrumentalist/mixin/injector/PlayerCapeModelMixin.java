package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.utils.render.custommodel.CustomModelRenderer;
import net.minecraft.client.model.player.PlayerCapeModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerCapeModel.class)
public abstract class PlayerCapeModelMixin extends PlayerModel {
    public PlayerCapeModelMixin(ModelPart root, boolean slim) {
        super(root, slim);
    }

    @Shadow @Final private ModelPart cape;

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void legacyRendererCapeModelHook(AvatarRenderState state, CallbackInfo ci) {
        if (LegacyRenderer.isPlayerAnimationsActive())
            LegacyRenderer.applyCapeModel(state, this.body, this.cape);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void krs$customModelCapeSize(AvatarRenderState state, CallbackInfo ci) {
        if (CustomModelRenderer.isActive(state)) {
            this.cape.xScale = 0.8F;
            this.cape.yScale = 0.85F;
        }
    }
}
