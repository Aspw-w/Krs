package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.mixin.oringo.ILegacySwing;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.phys.Vec3;
import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.Capes;
import com.instrumentalist.krs.hacks.features.render.OldHitting;
import com.instrumentalist.krs.hacks.features.render.ServerRotations;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.render.GuiEntityRenderGuard;
import com.instrumentalist.mixin.oringo.IEntityRenderState;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.entity.ClientAvatarState;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public abstract class PlayerEntityRendererMixin implements IMinecraft {

    @Inject(method = "extractCapeState", at = @At("HEAD"), cancellable = true)
    private static void legacyRendererCapeHook(Avatar avatar, AvatarRenderState state, float tickDelta, CallbackInfo ci) {
        if (!LegacyRenderer.isPlayerAnimationsActive() || !(avatar instanceof ClientAvatarEntity clientAvatar)) return;

        ci.cancel();
        float bodyYaw = krs$getCapeBodyYaw(avatar, tickDelta, avatar.yBodyRotO + (avatar.yBodyRot - avatar.yBodyRotO) * tickDelta);
        LegacyRenderer.applyCape(state, avatar, clientAvatar.avatarState(), tickDelta, bodyYaw);
    }

    @Inject(method = "extractCapeState", at = @At("HEAD"), cancellable = true)
    private static void capeModifier(Avatar avatar, AvatarRenderState state, float tickDelta, CallbackInfo ci) {
        if (avatar instanceof LocalPlayer player && ModuleManager.getModuleState(Capes.class) && Capes.oldCapeMovement.get()) {
            ci.cancel();

            ClientAvatarState avatarState = player.avatarState();
            double d0 = avatarState.getInterpolatedCloakX(tickDelta)
                    - Mth.lerp((double)tickDelta, player.xo, player.getX());
            double d1 = avatarState.getInterpolatedCloakY(tickDelta)
                    - Mth.lerp((double)tickDelta, player.yo, player.getY());
            double d2 = avatarState.getInterpolatedCloakZ(tickDelta)
                    - Mth.lerp((double)tickDelta, player.zo, player.getZ());

            float angle = krs$getCapeBodyYaw(player, tickDelta, Mth.rotLerp(tickDelta, player.yBodyRotO, player.yBodyRot));
            double sin = Mth.sin(angle * ((float)Math.PI / 180F));
            double cos = -Mth.cos(angle * ((float)Math.PI / 180F));

            state.capeFlap = (float)d1 * 10.0F;
            state.capeFlap = Math.clamp(state.capeFlap, -6.0F, 32.0F);

            state.capeLean = (float)(d0 * sin + d2 * cos) * 100.0F;
            if (state.capeLean < 0.0F) {
                state.capeLean = 0.0F;
            }
            state.capeLean = Math.clamp(state.capeLean, 0.0F, 180.0F);

            state.capeLean2 = (float)(d0 * cos - d2 * sin) * 100.0F;

            float walkBob  = avatarState.getInterpolatedBob(tickDelta);
            float cameraBt = avatarState.getInterpolatedWalkDistance(tickDelta);
            state.capeFlap += Mth.sin(cameraBt * 6.0F) * 32.0F * walkBob;
        }
    }

    @ModifyExpressionValue(
            method = "extractCapeState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F")
    )
    private float krs$rotationCapeYaw(float original, Avatar avatar, AvatarRenderState state, float tickDelta) {
        return krs$getCapeBodyYaw(avatar, tickDelta, original);
    }

    @Unique
    private static float krs$getCapeBodyYaw(Avatar avatar, float tickDelta, float fallback) {
        if (GuiEntityRenderGuard.isActive()
                || avatar != mc.player
                || Client.rotationManager == null
                || !Client.rotationManager.isRotating()
                || !ModuleManager.getModuleState(ServerRotations.class)
                || !ServerRotations.capeMovementCorrection.get())
            return fallback;

        if (ServerRotations.vanillaBody.get())
            return Client.rotationManager.getInterpolatedBodyYaw(tickDelta);

        if (Client.rotationManager.isReturning())
            return Client.rotationManager.getInterpolatedReturningBodyYaw(tickDelta);

        return Client.rotationManager.getInterpolatedYaw(tickDelta);
    }

    @ModifyReturnValue(method = "getArmPose(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;", at = @At("RETURN"))
    private static HumanoidModel.ArmPose legacyRendererHideSwordBlock(HumanoidModel.ArmPose original, Avatar avatar, ItemStack stack, InteractionHand hand) {
        if (original == HumanoidModel.ArmPose.BLOCK && avatar instanceof LocalPlayer && LegacyRenderer.isSwordBlock(stack))
            return HumanoidModel.ArmPose.ITEM;
        return original;
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("RETURN"))
    private void legacyRendererSwimHook(Avatar avatar, AvatarRenderState state, float f, CallbackInfo info) {
        if (!LegacyRenderer.isPlayerAnimationsActive()) return;

        state.swimAmount = 0.0F;
        state.isVisuallySwimming = false;
        state.isCrouching = avatar.isShiftKeyDown();
        state.swingAnimation = ((ILegacySwing) avatar).krs$getLegacySwing(f);
    }

    @ModifyReturnValue(method = "getRenderOffset(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"))
    private Vec3 legacyRendererSneakOffsetHook(Vec3 original, AvatarRenderState state) {
        if (!state.isCrouching || !LegacyRenderer.isPlayerAnimationsActive() || mc.player == null || state.id != mc.player.getId())
            return original;

        return original.add(0.0, state.scale * 2.0F / 16.0, 0.0);
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("RETURN"))
    private void forceCustomCape(Avatar avatar, AvatarRenderState state, float f, CallbackInfo info) {
        if (avatar != mc.player || !Capes.isCustomCapeActive())
            return;

        state.skin = Capes.applyCustomCape(state.skin);
        if (state.skin.cape() != null && Capes.isCapeEnabledLocally())
            state.showCape = true;
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("RETURN"))
    private void clientSideRotations(Avatar avatar, AvatarRenderState state, float f, CallbackInfo info) {
        ((IEntityRenderState) state).client$setEntity(avatar);

        if (!(avatar instanceof AbstractClientPlayer player)) return;
        if (player != mc.player) return;
        if (GuiEntityRenderGuard.isActive()) return;

        applyEmptyHandSpoofArmPose(state);
        applyOldHittingUseState(state);

        if (Client.rotationManager.isRotating() && ModuleManager.getModuleState(ServerRotations.class) && !ServerRotations.vanillaBody.get()) {
            float headYaw = Client.rotationManager.getInterpolatedYaw(f);
            if (Client.rotationManager.isReturning()) {
                float bodyYaw = Client.rotationManager.getInterpolatedReturningBodyYaw(f);
                state.yRot = Mth.wrapDegrees(headYaw - bodyYaw);
                state.bodyRot = bodyYaw;
            } else {
                state.yRot = 0.0F;
                state.bodyRot = headYaw;
            }
            state.xRot = Client.rotationManager.getInterpolatedPitch(f);
        }
    }

    @Unique
    private void applyOldHittingUseState(AvatarRenderState state) {
        if (mc.options.getCameraType().isFirstPerson()
                || GuiEntityRenderGuard.isActive()
                || !OldHitting.shouldBlock())
            return;

        state.isUsingItem = true;
        state.useItemHand = InteractionHand.MAIN_HAND;
        state.ticksUsingItem = Math.max(state.ticksUsingItem, 1.0F);

        if (state.mainArm == HumanoidArm.RIGHT)
            state.rightArmPose = HumanoidModel.ArmPose.BLOCK;
        else
            state.leftArmPose = HumanoidModel.ArmPose.BLOCK;
    }

    @Unique
    private void applyEmptyHandSpoofArmPose(AvatarRenderState state) {
        Integer spoofSlot = PlayerUtil.INSTANCE.getSpoofSlot();
        if (!PlayerUtil.INSTANCE.getSpoofing() || spoofSlot == null || spoofSlot < 0 || spoofSlot > 8 || mc.player == null)
            return;

        ItemStack spoofedStack = mc.player.getInventory().getItem(spoofSlot);
        if (!spoofedStack.isEmpty())
            return;

        if (state.mainArm == HumanoidArm.RIGHT)
            state.rightArmPose = HumanoidModel.ArmPose.EMPTY;
        else
            state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
    }
}
