package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.LivingEntity;
import com.instrumentalist.mixin.oringo.ILegacySwing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.OldHitting;
import com.instrumentalist.krs.hacks.features.render.Camera;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.render.custommodel.CustomModelRenderer;
import java.util.Locale;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3fc;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import com.instrumentalist.krs.utils.render.FirstPersonItemOverrides;
import com.instrumentalist.krs.utils.render.FirstPersonItemScale;
import com.instrumentalist.krs.utils.render.LegacyItemTransform;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BeaconBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DragonEggBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.item.ItemUseAnimation;

@Mixin(value = FirstPersonHandsAndItemsRenderer.class, priority = 500)
public abstract class FirstPersonHandsAndItemsRendererMixin implements IMinecraft {
    @Shadow
    protected abstract void submitPlayerArm(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float inverseArmHeight, float attackValue, InteractionHand hand, HumanoidArm arm, PlayerRenderState playerState);

    @Shadow
    protected abstract void submitOneHandedMap(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float inverseArmHeight, InteractionHand hand, HumanoidArm arm, float attackValue, PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state);

    @Shadow
    protected abstract void submitTwoHandedMap(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float xRot, float inverseArmHeight, float attackValue, PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state);

    @ModifyExpressionValue(method = "submitHandsWithItems", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;swingAnimation:F"))
    private float krs$freecamCameraSwing(float original, float partialTicks) {
        return Freecam.hasCameraSwing() ? Freecam.getCameraSwing(partialTicks) : original;
    }

    @ModifyExpressionValue(method = "submitHandsWithItems", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;attackHand:Lnet/minecraft/world/InteractionHand;"))
    private InteractionHand krs$freecamCameraSwingHand(InteractionHand original) {
        return Freecam.hasCameraSwing() ? InteractionHand.MAIN_HAND : original;
    }

    @ModifyExpressionValue(method = {"submitOneHandedMap", "submitTwoHandedMap", "submitPlayerArm", "submitArmWithItem"},
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;currentSwing:Lnet/minecraft/world/entity/LivingEntity$SwingDescription;"))
    private LivingEntity.SwingDescription krs$freecamCameraSwingDescription(LivingEntity.SwingDescription original) {
        return Freecam.getCameraSwingDescription(original);
    }

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void legacyRendererFirstPersonHook(float partialTicks, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        AvatarRenderState avatar = playerState.avatarRenderState;
        if (avatar == null || !LegacyRenderer.isFirstPersonActive()) return;

        ci.cancel();

        if (state.isScoping) return;

        LocalPlayer player = Minecraft.getInstance().player;
        boolean cameraSwing = Freecam.hasCameraSwing();
        float f = cameraSwing ? Freecam.getCameraSwing(partialTicks) : player != null ? ((ILegacySwing) player).krs$getLegacySwing(partialTicks) : avatar.swingAnimation;
        InteractionHand enumhand = cameraSwing ? InteractionHand.MAIN_HAND : state.attackHand;
        float f1 = avatar.xRot;
        boolean flag = true;
        boolean flag1 = true;

        if (avatar.isUsingItem) {
            ItemStack itemstack = avatar.useItemHand == InteractionHand.MAIN_HAND ? state.mainHandItem : state.offHandItem;

            if (itemstack.is(Items.BOW)) {
                flag = avatar.useItemHand == InteractionHand.MAIN_HAND;
                flag1 = !flag;
            }
        }

        poseStack.rotateDegrees(Axis.XP, ((player != null ? player.getXRot() : state.viewXRot) - state.xBob) * 0.1F);
        poseStack.rotateDegrees(Axis.YP, ((player != null ? player.getYRot() : state.viewYRot) - state.yBob) * 0.1F);

        if (flag) {
            float f3 = enumhand == InteractionHand.MAIN_HAND ? f : 0.0F;
            float f5 = 1.0F - Mth.lerp(partialTicks, state.oldMainHandHeight, state.mainHandHeight);
            krs$renderItemInFirstPerson(playerState, state, avatar, partialTicks, f1, InteractionHand.MAIN_HAND, f3, state.mainHandItem, f5, poseStack, submitNodeCollector);
        }

        if (flag1) {
            float f4 = enumhand == InteractionHand.OFF_HAND ? f : 0.0F;
            float f6 = 1.0F - Mth.lerp(partialTicks, state.oldOffHandHeight, state.offHandHeight);
            krs$renderItemInFirstPerson(playerState, state, avatar, partialTicks, f1, InteractionHand.OFF_HAND, f4, state.offHandItem, f6, poseStack, submitNodeCollector);
        }
    }

    @Unique
    private void krs$renderItemInFirstPerson(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, AvatarRenderState avatar, float partialTicks, float pitch, InteractionHand hand, float swingProgress, ItemStack stack, float equippedProgress, PoseStack poseStack, SubmitNodeCollector submitNodeCollector) {
        boolean flag = hand == InteractionHand.MAIN_HAND;
        HumanoidArm side = flag ? avatar.mainArm : avatar.mainArm.getOpposite();
        int light = avatar.lightCoords;
        poseStack.pushPose();

        if (stack.isEmpty()) {
            if (flag && !avatar.isInvisible)
                this.submitPlayerArm(poseStack, submitNodeCollector, light, equippedProgress, swingProgress, hand, side, playerState);
        } else if (stack.has(DataComponents.MAP_ID)) {
            if (flag && state.offHandItem.isEmpty())
                this.submitTwoHandedMap(poseStack, submitNodeCollector, light, pitch, equippedProgress, swingProgress, playerState, state);
            else
                this.submitOneHandedMap(poseStack, submitNodeCollector, light, equippedProgress, hand, side, swingProgress, playerState, state);
        } else {
            boolean flag1 = side == HumanoidArm.RIGHT;
            int useDuration = flag ? state.mainHandUseDuration : state.offHandUseDuration;

            if (avatar.isUsingItem && state.useItemRemainingTicks > 0 && avatar.useItemHand == hand && !LegacyRenderer.isSwordBlock(stack)) {
                int j = flag1 ? 1 : -1;

                switch (stack.getUseAnimation()) {
                    case EAT, DRINK -> {
                        krs$transformEatFirstPerson(poseStack, partialTicks, side, state.useItemRemainingTicks, useDuration);
                        krs$transformSideFirstPerson(poseStack, side, equippedProgress);
                    }
                    case BOW -> {
                        krs$transformSideFirstPerson(poseStack, side, equippedProgress);
                        poseStack.translate((float) j * -0.2785682F, 0.18344387F, 0.15731531F);
                        poseStack.rotateDegrees(Axis.XP, -13.935F);
                        poseStack.rotateDegrees(Axis.YP, (float) j * 35.3F);
                        poseStack.rotateDegrees(Axis.ZP, (float) j * -9.785F);
                        float f5 = (float) useDuration - ((float) state.useItemRemainingTicks - partialTicks + 1.0F);
                        float f6 = f5 / 20.0F;
                        f6 = (f6 * f6 + f6 * 2.0F) / 3.0F;

                        if (f6 > 1.0F) f6 = 1.0F;

                        if (f6 > 0.1F) {
                            float f7 = Mth.sin((f5 - 0.1F) * 1.3F);
                            float f3 = f6 - 0.1F;
                            float f4 = f7 * f3;
                            poseStack.translate(f4 * 0.0F, f4 * 0.004F, f4 * 0.0F);
                        }

                        poseStack.translate(f6 * 0.0F, f6 * 0.0F, f6 * 0.04F);
                        poseStack.scale(1.0F, 1.0F, 1.0F + f6 * 0.2F);
                        poseStack.rotateDegrees(Axis.YN, (float) j * 45.0F);
                    }
                    default -> krs$transformSideFirstPerson(poseStack, side, equippedProgress);
                }
            } else {
                float f = -0.4F * Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                float f1 = 0.2F * Mth.sin(Mth.sqrt(swingProgress) * ((float) Math.PI * 2F));
                float f2 = -0.2F * Mth.sin(swingProgress * (float) Math.PI);
                int i = flag1 ? 1 : -1;
                poseStack.translate((float) i * f, f1, f2);
                krs$transformSideFirstPerson(poseStack, side, equippedProgress);
                krs$transformFirstPerson(poseStack, side, swingProgress);
            }

            (flag ? state.mainHandRenderState : state.offHandRenderState).submit(poseStack, submitNodeCollector, light, OverlayTexture.NO_OVERLAY, 0);
        }

        poseStack.popPose();
    }

    @Unique
    private static void krs$transformEatFirstPerson(PoseStack poseStack, float partialTicks, HumanoidArm side, int itemInUseCount, int maxItemUseDuration) {
        float f = (float) itemInUseCount - partialTicks + 1.0F;
        float f1 = f / (float) maxItemUseDuration;

        if (f1 < 0.8F) {
            float f2 = Mth.abs(Mth.cos(f / 4.0F * (float) Math.PI) * 0.1F);
            poseStack.translate(0.0F, f2, 0.0F);
        }

        float f3 = 1.0F - (float) Math.pow((double) f1, 27.0D);
        int i = side == HumanoidArm.RIGHT ? 1 : -1;
        poseStack.translate(f3 * 0.6F * (float) i, f3 * -0.5F, f3 * 0.0F);
        poseStack.rotateDegrees(Axis.YP, (float) i * f3 * 90.0F);
        poseStack.rotateDegrees(Axis.XP, f3 * 10.0F);
        poseStack.rotateDegrees(Axis.ZP, (float) i * f3 * 30.0F);
    }

    @Unique
    private static void krs$transformFirstPerson(PoseStack poseStack, HumanoidArm side, float swingProgress) {
        int i = side == HumanoidArm.RIGHT ? 1 : -1;
        float f = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        poseStack.rotateDegrees(Axis.YP, (float) i * (45.0F + f * -20.0F));
        float f1 = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        poseStack.rotateDegrees(Axis.ZP, (float) i * f1 * -20.0F);
        poseStack.rotateDegrees(Axis.XP, f1 * -80.0F);
        poseStack.rotateDegrees(Axis.YP, (float) i * -45.0F);
    }

    @Unique
    private static void krs$transformSideFirstPerson(PoseStack poseStack, HumanoidArm side, float equippedProgress) {
        int i = side == HumanoidArm.RIGHT ? 1 : -1;
        poseStack.translate((float) i * 0.56F, -0.52F + equippedProgress * -0.6F, -0.72F);
    }

    @Shadow
    protected abstract void submitPlayerHand(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, HumanoidArm arm, PlayerRenderState playerState);

    @Unique
    private void applyFirstPersonItem(PoseStack matrices, HumanoidArm arm, float equipProgress, float swingProgress) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        float realEquipProgress = equipProgress;

        if (Camera.shouldSkipEquipAnimation())
            realEquipProgress = 0f;

        matrices.translate(direction * 0.56F, -0.52F, -0.71999997F);
        matrices.translate(0.0F, realEquipProgress * -0.6F, 0.0F);
        this.applyCustomItemPosition(matrices, arm);
        matrices.translate(direction * -0.1F, 0.08F, 0.0F);
        matrices.rotate(Axis.YP.rotationDegrees(direction * 45.0F));
        float swingYaw = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        float swing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        matrices.rotate(Axis.YP.rotationDegrees(direction * swingYaw * -20.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * swing * -20.0F));
        matrices.rotate(Axis.XP.rotationDegrees(swing * -80.0F));
        matrices.scale(0.4F, 0.4F, 0.4F);
    }

    @Unique
    private void applyAvatarItem(PoseStack matrices, HumanoidArm arm, float equipProgress, float swingProgress) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        float realEquipProgress = Camera.shouldSkipEquipAnimation() ? 0.0F : equipProgress;

        matrices.translate(direction * 0.56F, -0.52F, -0.71999997F);
        matrices.translate(0.0F, realEquipProgress * -0.6F, 0.0F);
        this.applyCustomItemPosition(matrices, arm);
        matrices.translate(direction * -0.1F, 0.08F, 0.0F);
        matrices.rotate(Axis.YP.rotationDegrees(direction * 45.0F));
        float swingYaw = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        float swing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        matrices.rotate(Axis.YP.rotationDegrees(direction * swingYaw * -20.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * swing * -20.0F));
        matrices.rotate(Axis.XP.rotationDegrees(swing * -40.0F));
        matrices.scale(0.4F, 0.4F, 0.4F);
    }

    @Unique
    private void applyLegacyBlockingItem(PoseStack matrices, HumanoidArm arm, float equipProgress, float swingProgress) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        float realEquipProgress = Camera.shouldSkipEquipAnimation() ? 0.0F : equipProgress;
        float swing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        float swingYaw = Mth.sin(swingProgress * swingProgress * (float) Math.PI);

        matrices.translate(direction * 0.7F * 0.8F, -0.65F * 0.8F - realEquipProgress * 0.6F, -0.9F * 0.8F);
        this.applyCustomItemPosition(matrices, arm);
        matrices.rotate(Axis.YP.rotationDegrees(direction * 45.0F));
        matrices.rotate(Axis.YP.rotationDegrees(direction * -swingYaw * 20.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * -swing * 20.0F));
        matrices.rotate(Axis.XP.rotationDegrees(-swing * 80.0F));
        matrices.scale(0.4F, 0.4F, 0.4F);

        this.applyBlockTransformation(matrices, arm);

        matrices.translate(0.0F, -0.3F, 0.0F);
        matrices.scale(1.5F, 1.5F, 1.5F);
        matrices.rotate(Axis.YP.rotationDegrees(direction * 50.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * 335.0F));
        matrices.translate(direction * -0.9375F, -0.0625F, 0.0F);

        matrices.translate(direction * 0.5F, 0.5F, -0.03125F);
        matrices.rotate(Axis.YP.rotationDegrees(180.0F));
        matrices.scale(1.0F / 0.68F, 1.0F / 0.68F, 1.0F / 0.68F);
        this.applyModernDisplayInverse(matrices, arm);
    }

    @Unique
    private void applyBlockTransformation(PoseStack matrices, HumanoidArm arm) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        matrices.translate(direction * -0.5F, 0.2F, 0.0F);
        matrices.rotate(Axis.YP.rotationDegrees(direction * 30.0F));
        matrices.rotate(Axis.XP.rotationDegrees(-80.0F));
        matrices.rotate(Axis.YP.rotationDegrees(direction * 60.0F));
    }

    @Unique
    private void applyCrazyBlockTransformation(PoseStack matrices, HumanoidArm arm) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        matrices.translate(0.0F, -0.25F, -0.04F);

        this.applyBlockTransformation(matrices, arm);

        matrices.translate(direction * -0.55F, 0.2F, 0.1F);
        matrices.scale(0.85F, 0.85F, 0.85F);
        this.applyMirroredAxisRotation(matrices, arm, 1.0F, 0.0F, 0.0F, -1.0F);
        this.applyMirroredAxisRotation(matrices, arm, 1.0F, 0.25F, 0.0F, 0.0F);
        this.applyMirroredAxisRotation(matrices, arm, 2.0F, 0.0F, 2.0F, 0.0F);
    }

    @Unique
    private void applyMirroredAxisRotation(PoseStack matrices, HumanoidArm arm, float degrees, float x, float y, float z) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        this.applyAxisRotation(matrices, degrees, x, direction * y, direction * z);
    }

    @Unique
    private void applyAxisRotation(PoseStack matrices, float degrees, float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length == 0.0F)
            return;

        matrices.rotate(new Quaternionf().rotationAxis((float) Math.toRadians(degrees), x / length, y / length, z / length));
    }

    @Unique
    private void applyFirstPersonDisplayTransform(PoseStack matrices, HumanoidArm arm) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        matrices.translate(0.0F, 4.0F / 16.0F, 2.0F / 16.0F);
        matrices.rotate(Axis.YP.rotationDegrees(direction * -135.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * 25.0F));
        matrices.scale(2.2F, 2.2F, 2.2F);
        this.applyModernDisplayInverse(matrices, arm);
    }

    @Unique
    private void applyModernDisplayInverse(PoseStack matrices, HumanoidArm arm) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        matrices.rotate(new Quaternionf().rotationXYZ(
                0.0F,
                (float) Math.toRadians(direction * -90.0F),
                (float) Math.toRadians(direction * 25.0F)
        ).invert());
        matrices.translate(direction * -1.13F / 16.0F, -3.2F / 16.0F, -1.13F / 16.0F);
    }

    @Unique
    private void applySwingOffset(PoseStack matrices, HumanoidArm arm, float swingProgress, CallbackInfo ci) {
        if (ci != null)
            ci.cancel();

        int i = arm == HumanoidArm.RIGHT ? 1 : -1;
        float f = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        matrices.rotate(Axis.YP.rotationDegrees((float) i * (45.0F + f * -20.0F)));
        float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        matrices.rotate(Axis.ZP.rotationDegrees((float) i * g * -20.0F));
        matrices.rotate(Axis.XP.rotationDegrees(g * -80.0F));
        matrices.rotate(Axis.YP.rotationDegrees((float) i * -45.0F));
    }

    @Unique
    private void applyLeakedAnimation(PoseStack matrices, HumanoidArm arm, float equipProgress, float swingProgress) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        float swing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        float realEquipProgress = Camera.shouldSkipEquipAnimation() ? 0.0F : equipProgress;

        matrices.translate(direction * 0.56F, -0.52F, -0.72F);
        matrices.translate(0.0F, realEquipProgress * 0.5F * -0.6F, 0.0F);
        this.applyCustomItemPosition(matrices, arm);

        matrices.rotate(Axis.YP.rotationDegrees(direction * 77.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * -10.0F));
        matrices.rotate(Axis.XP.rotationDegrees(-80.0F));
        this.applyLegacyQuaternionRotation(matrices, swing * 10.0F, -4.0F, direction * -2.0F, direction * 5.0F);
        this.applyLegacyQuaternionRotation(matrices, swing * 30.0F, 1.0F, 0.0F, direction * -1.0F);
    }

    @Unique
    private void applyLegacyQuaternionRotation(PoseStack matrices, float degrees, float x, float y, float z) {
        float half = (float) Math.toRadians(degrees) * 0.5F;
        float sin = (float) Math.sin(half);
        float qx = x * sin;
        float qy = y * sin;
        float qz = z * sin;
        float qw = (float) Math.cos(half);

        float xx = 2.0F * qx * qx;
        float yy = 2.0F * qy * qy;
        float zz = 2.0F * qz * qz;
        float xy = qx * qy;
        float yz = qy * qz;
        float zx = qz * qx;
        float xw = qx * qw;
        float yw = qy * qw;
        float zw = qz * qw;

        Matrix4f matrix = new Matrix4f(
                1.0F - yy - zz, 2.0F * (xy + zw), 2.0F * (zx - yw), 0.0F,
                2.0F * (xy - zw), 1.0F - zz - xx, 2.0F * (yz + xw), 0.0F,
                2.0F * (zx + yw), 2.0F * (yz - xw), 1.0F - xx - yy, 0.0F,
                0.0F, 0.0F, 0.0F, 1.0F
        );
        matrices.mulPose(matrix);
    }

    @Unique
    private void applySwordAnimation(PoseStack matrices, HumanoidArm arm, float equipProgress, float swingProgress) {
        float swing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);

        switch (OldHitting.mode.get().toLowerCase(Locale.ROOT)) {
            case "push" -> {
                this.applyFirstPersonItem(matrices, arm, equipProgress / 2.5F, 0.0F);

                this.applyMirroredAxisRotation(matrices, arm, -swing * 40.0F / 2.0F, swing / 2.0F, 1.0F, 4.0F);
                this.applyMirroredAxisRotation(matrices, arm, -swing * 30.0F, 1.0F, swing / 3.0F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }

            case "dash" -> {
                this.applyFirstPersonItem(matrices, arm, equipProgress / 1.7F, 0.0F);

                this.applyMirroredAxisRotation(matrices, arm, -swing * 22.0F, swing / 2.0F, 0.0F, 9.0F);
                this.applyMirroredAxisRotation(matrices, arm, -swing * 50.0F, 0.8F, swing / 2.0F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }

            case "swang" -> {
                matrices.translate(0.0F, 0.1F, 0.0F);
                this.applyFirstPersonItem(matrices, arm, equipProgress / 1.7F, 0.0F);

                this.applyMirroredAxisRotation(matrices, arm, -swing * 74.0F / 2.0F, swing / 2.0F, 1.0F, 4.0F);
                this.applyMirroredAxisRotation(matrices, arm, -swing * 52.0F, 1.0F, swing / 3.0F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }

            case "swank" -> {
                matrices.translate(0.0F, 0.08F, 0.0F);
                this.applyFirstPersonItem(matrices, arm, equipProgress / 2.5F, swingProgress);

                this.applyMirroredAxisRotation(matrices, arm, swing * 30.0F / 2.0F, -swing, 0.0F, 9.0F);
                this.applyMirroredAxisRotation(matrices, arm, swing * 40.0F, 1.0F, -swing / 2.0F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }

            case "swonk" -> {
                this.applyFirstPersonItem(matrices, arm, equipProgress / 1.7F, 0.0F);

                this.applyMirroredAxisRotation(matrices, arm, -swing * -30.0F / 2.0F, swing / 2.0F, 1.0F, 4.0F);
                this.applyMirroredAxisRotation(matrices, arm, -swing * 7.5F, 1.0F, swing / 3.0F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }

            case "ethr" -> {
                matrices.translate((arm == HumanoidArm.RIGHT ? 1 : -1) * -0.08F, 0.1F, 0.0F);
                this.applyFirstPersonItem(matrices, arm, equipProgress / 1.4F, 0.0F);

                this.applyMirroredAxisRotation(matrices, arm, -swing * 65.0F / 2.0F, swing / 2.0F, 1.0F, 4.0F);
                this.applyMirroredAxisRotation(matrices, arm, -swing * 60.0F, 1.0F, swing / 3.0F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }

            case "sigma" -> {
                float swingSquared = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
                boolean sneaking = mc.player != null && mc.player.isShiftKeyDown();

                this.applyFirstPersonItem(matrices, arm, equipProgress * 0.5F, 0.0F);

                this.applyMirroredAxisRotation(matrices, arm, -swingSquared * 55.0F / 2.0F, -8.0F, -0.0F, 9.0F);
                this.applyMirroredAxisRotation(matrices, arm, -swingSquared * 45.0F, 1.0F, swingSquared / 2.0F, -0.0F);

                this.applyBlockTransformation(matrices, arm);

                matrices.translate((arm == HumanoidArm.RIGHT ? 1 : -1) * 0.2F, sneaking ? 0.2F : 0.1F, 0.7F);
            }

            case "avatar" -> {
                this.applyAvatarItem(matrices, arm, equipProgress, swingProgress);

                this.applyBlockTransformation(matrices, arm);
            }

            case "spin" -> {
                float spin = this.getSpinDegrees();

                matrices.rotate(Axis.ZP.rotationDegrees(-spin));
                matrices.translate((arm == HumanoidArm.RIGHT ? 1 : -1) * (-0.05F + 0.15F * 0.85F), 0.2F - 0.15F * 0.53F, 0.0F);

                this.applyFirstPersonItem(matrices, arm, equipProgress / 1.8F, 0.0F);

                this.applyBlockTransformation(matrices, arm);
            }
        }
    }

    @Unique
    private void applyHeldSpinAnimation(PoseStack matrices, HumanoidArm arm, float equipProgress, float swingProgress) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        float realEquipProgress = Camera.shouldSkipEquipAnimation() ? 0.0F : equipProgress;
        float tipOffset = 0.4375F * 0.68F;
        float thrust = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);

        matrices.translate(direction * 0.3F, -0.25F, -1.4F);
        matrices.translate(0.0F, realEquipProgress * -0.45F, 0.0F);
        matrices.translate(direction * -0.08F * thrust, 0.04F * thrust, -0.36F * thrust);
        this.applyCustomItemPosition(matrices, arm);

        matrices.rotate(Axis.YP.rotationDegrees(direction * (22.0F - thrust * 8.0F)));
        matrices.rotate(Axis.XP.rotationDegrees(25.0F - thrust * 10.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * -this.getSpinDegrees()));
        matrices.rotate(Axis.YP.rotationDegrees(direction * 90.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(direction * -45.0F));
        matrices.translate(direction * -tipOffset, -tipOffset, 0.0F);
        this.applyModernDisplayInverse(matrices, arm);
    }

    @Unique
    private float getSpinDegrees() {
        return (System.nanoTime() / 1_000_000L % 1000L) / (float) 1000L * 360.0F;
    }

    @Inject(method = "submitArmWithItem", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemArmTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V", ordinal = 0, shift = At.Shift.AFTER),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemArmTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V", ordinal = 1, shift = At.Shift.AFTER),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemArmTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V", ordinal = 2, shift = At.Shift.AFTER)
    })
    private void applyOldEatSwingAfterArmTransform(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float tickDelta, float pitch, InteractionHand hand, float swingProgress, ItemStack item, float equipProgress, PoseStack matrices, SubmitNodeCollector submitter, int light, CallbackInfo ci) {
        if (mc.player != null)
            this.customApplySwingOffset(mc.player, hand, item, swingProgress, matrices);
    }

    @Inject(method = "applyItemArmTransform", at = @At("HEAD"), cancellable = true)
    private void itemModifierHook(PoseStack matrices, HumanoidArm arm, float equipProgress, CallbackInfo ci) {
        if (this.shouldUseCustomEquipOffset())
            this.customApplyEquipOffset(matrices, arm, equipProgress, ci);
    }

    @Inject(method = "submitPlayerArm", at = @At("HEAD"), cancellable = true)
    private void armModifierHook(PoseStack matrices, SubmitNodeCollector submitter, int light, float equipProgress, float swingProgress, InteractionHand hand, HumanoidArm arm, PlayerRenderState playerState, CallbackInfo ci) {
        if (this.shouldUseCustomEquipOffset())
            this.customRenderArmHoldingItem(matrices, submitter, light, equipProgress, swingProgress, arm, playerState, ci);
    }

    @Inject(method = "submitPlayerHand", at = @At("HEAD"), cancellable = true)
    private void customModelHandHook(PoseStack matrices, SubmitNodeCollector submitter, int light, HumanoidArm arm, PlayerRenderState playerState, CallbackInfo ci) {
        if (playerState.avatarRenderState != null
                && CustomModelRenderer.trySubmitFirstPersonHand(playerState.avatarRenderState, matrices, submitter, light, arm))
            ci.cancel();
    }

    @Inject(method = "swingArmWithItem", at = @At("HEAD"), cancellable = true)
    private void fluxSwingHook(float swingProgress, PoseStack matrices, int armX, HumanoidArm arm, CallbackInfo ci) {
        if (ModuleManager.getModuleState(Camera.class) && Camera.fluxSwing.get())
            this.customFluxSwingArm(swingProgress, matrices, arm, ci);
    }

    @Unique
    private void customFluxSwingArm(float swingProgress, PoseStack matrices, HumanoidArm arm, CallbackInfo ci) {
        if (ci != null)
            ci.cancel();

        this.applySwingOffset(matrices, arm, swingProgress, null);
    }

    @Unique
    private void customSwingArm(float swingProgress, float equipProgress, PoseStack matrices, int armX, HumanoidArm arm, CallbackInfo ci) {
        if (ci != null)
            ci.cancel();

        if (!(ci != null && ModuleManager.getModuleState(Camera.class) && Camera.fluxSwing.get())) {
            float f = -0.4F * Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
            float g = 0.2F * Mth.sin(Mth.sqrt(swingProgress) * ((float) Math.PI * 2F));
            float h = -0.2F * Mth.sin(swingProgress * (float) Math.PI);
            matrices.translate((float) armX * f, g, h);
        }
        this.customApplyEquipOffset(matrices, arm, equipProgress, null);
        this.applySwingOffset(matrices, arm, swingProgress, null);
    }

    @Unique
    private void customApplyEquipOffset(PoseStack matrices, HumanoidArm arm, float equipProgress, CallbackInfo ci) {
        if (ci != null)
            ci.cancel();

        float realEquipProgress = equipProgress;

        if (Camera.shouldSkipEquipAnimation())
            realEquipProgress = 0f;

        int i = arm == HumanoidArm.RIGHT ? 1 : -1;
        matrices.translate((float)i * 0.56F, -0.52F + realEquipProgress * -0.6F, -0.72F);
        this.applyCustomItemPosition(matrices, arm);
    }

    @Unique
    private void applyCustomItemPosition(PoseStack matrices, HumanoidArm arm) {
        if (!ModuleManager.getModuleState(Camera.class))
            return;

        final int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        final float positionX = Camera.itemPositionX.get();
        final float positionY = Camera.itemPositionY.get();
        final float positionZ = Camera.itemPositionZ.get();

        if (positionX == 0.0F && positionY == 0.0F && positionZ == 0.0F)
            return;

        matrices.translate(direction * positionX, positionY, positionZ);
    }

    @Unique
    private void customRenderArmHoldingItem(PoseStack matrices, SubmitNodeCollector submitter, int light, float equipProgress, float swingProgress, HumanoidArm arm, PlayerRenderState playerState, CallbackInfo ci) {
        if (ci != null)
            ci.cancel();

        float realEquipProgress = equipProgress;

        if (Camera.shouldSkipEquipAnimation())
            realEquipProgress = 0f;

        boolean bl = arm != HumanoidArm.LEFT;
        float f = bl ? 1.0F : -1.0F;
        float g = Mth.sqrt(swingProgress);
        float h = -0.3F * Mth.sin(g * (float)Math.PI);
        float i = 0.4F * Mth.sin(g * ((float)Math.PI * 2F));
        float j = -0.4F * Mth.sin(swingProgress * (float)Math.PI);
        matrices.translate(f * (h + 0.64000005F), i + -0.6F + realEquipProgress * -0.6F, j + -0.71999997F);
        matrices.rotate(Axis.YP.rotationDegrees(f * 45.0F));
        float k = Mth.sin(swingProgress * swingProgress * (float)Math.PI);
        float l = Mth.sin(g * (float)Math.PI);
        matrices.rotate(Axis.YP.rotationDegrees(f * l * 70.0F));
        matrices.rotate(Axis.ZP.rotationDegrees(f * k * -20.0F));
        matrices.translate(f * -1.0F, 3.6F, 3.5F);
        matrices.rotate(Axis.ZP.rotationDegrees(f * 120.0F));
        matrices.rotate(Axis.XP.rotationDegrees(200.0F));
        matrices.rotate(Axis.YP.rotationDegrees(f * -135.0F));
        matrices.translate(f * 5.6F, 0.0F, 0.0F);
        this.submitPlayerHand(matrices, submitter, light, arm, playerState);

    }

    @Unique
    private void customApplySwingOffset(AbstractClientPlayer player, InteractionHand hand, ItemStack stack, float swingProgress, PoseStack matrices) {
        if (shouldApplyOldEatSwing(player, hand, stack)) {
            final HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
            applySwingOffset(matrices, arm, swingProgress, null);
        }
    }

    @Unique
    private boolean shouldApplyOldEatSwing(AbstractClientPlayer player, InteractionHand hand, ItemStack stack) {
        if (!ModuleManager.getModuleState(Camera.class) || !Camera.oldEatSwing.get())
            return false;
        if (!player.isUsingItem() || player.getUsedItemHand() != hand)
            return false;

        return isOldEatSwingUseAnimation(stack.getUseAnimation());
    }

    @Unique
    private boolean isOldEatSwingUseAnimation(ItemUseAnimation animation) {
        return animation != ItemUseAnimation.NONE;
    }

    @Unique
    private void applyOldItemPosition(AbstractClientPlayer player, InteractionHand hand, ItemStack stack, ItemStackRenderState renderState) {
        LegacyItemTransform.clear();

        if (!ModuleManager.getModuleState(Camera.class) || !Camera.oldItemPosition.get() || stack.isEmpty() || renderState.isEmpty())
            return;

        if (player.isAutoSpinAttack())
            return;

        if (player.isUsingItem() && player.getUsedItemHand() == hand) {
            ItemUseAnimation useAnimation = stack.getUseAnimation();
            if (useAnimation != ItemUseAnimation.EAT && useAnimation != ItemUseAnimation.DRINK)
                return;
        }

        final HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        final int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        final Matrix4f transform = new Matrix4f()
                .rotateY((float) Math.toRadians(direction * 45.0F))
                .scale(0.4F);

        if (!renderState.usesBlockLight()) {
            ItemStackRenderState.LayerRenderState layer = renderState.firstLayer();
            if (layer.specialRenderer != null)
                return;
            for (Vector3fc corner : layer.extents.get()) {
                if (Math.abs(corner.z() - 0.5F) > 0.04F)
                    return;
            }

            if (stack.is(Items.FISHING_ROD) || stack.is(Items.CARROT_ON_A_STICK) || stack.is(Items.WARPED_FUNGUS_ON_A_STICK))
                transform.rotateY((float) Math.PI);

            this.applyLegacyFlatItem(transform, direction);

            if (direction == -1 && layer.itemTransform.rotation().equals(0.0F, -90.0F, 25.0F))
                transform.rotateY((float) Math.PI);
        } else if (stack.getItem() instanceof BlockItem blockItem) {
            Block block = blockItem.getBlock();

            if (!(block instanceof StairBlock || block instanceof FenceBlock || block instanceof FenceGateBlock || block instanceof WallBlock
                    || block instanceof AnvilBlock || block instanceof CactusBlock || block instanceof DragonEggBlock || block instanceof BeaconBlock))
                transform.rotateY((float) Math.toRadians(direction * 90.0F));

            if (block instanceof StairBlock || block instanceof FenceGateBlock || block instanceof WallBlock)
                transform.rotateY((float) Math.toRadians(90.0F));
            else if (block instanceof FurnaceBlock || block instanceof DispenserBlock || block instanceof CarvedPumpkinBlock)
                transform.rotateY((float) Math.PI);
        } else {
            return;
        }

        LegacyItemTransform.set(transform);
    }

    @Unique
    private void applyLegacyFlatItem(Matrix4f transform, int direction) {
        transform.translate(0.0F, -0.3F, 0.0F)
                .scale(1.5F)
                .rotateY((float) Math.toRadians(direction * 50.0F))
                .rotateZ((float) Math.toRadians(direction * 335.0F))
                .translate(direction * -0.9375F, -0.0625F, 0.0F)
                .translate(direction * 0.5F, 0.5F, -0.03125F)
                .rotateY(direction == 1 ? (float) Math.PI : 0.0F);
    }

    @Unique
    private void submitLegacyBowPull(FirstPersonHandsAndItemsRenderState state, ItemStackRenderState renderState, HumanoidArm arm, float tickDelta, float swingProgress, float equipProgress, int useDuration, PoseStack matrices, SubmitNodeCollector submitter, int light) {
        int direction = arm == HumanoidArm.RIGHT ? 1 : -1;
        float realEquipProgress = Camera.shouldSkipEquipAnimation() ? 0.0F : equipProgress;
        float swing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        float swingYaw = Mth.sin(swingProgress * swingProgress * (float) Math.PI);

        matrices.pushPose();
        try {
            matrices.translate(direction * 0.7F * 0.8F, -0.65F * 0.8F - realEquipProgress * 0.6F, -0.9F * 0.8F);
            this.applyCustomItemPosition(matrices, arm);
            matrices.rotate(Axis.YP.rotationDegrees(direction * 45.0F));
            matrices.rotate(Axis.YP.rotationDegrees(direction * -swingYaw * 20.0F));
            matrices.rotate(Axis.ZP.rotationDegrees(direction * -swing * 20.0F));
            matrices.rotate(Axis.XP.rotationDegrees(-swing * 80.0F));
            matrices.scale(0.4F, 0.4F, 0.4F);

            matrices.rotate(Axis.ZP.rotationDegrees(direction * -18.0F));
            matrices.rotate(Axis.YP.rotationDegrees(direction * -12.0F));
            matrices.rotate(Axis.XP.rotationDegrees(-8.0F));
            matrices.translate(direction * -0.9F, 0.2F, 0.0F);

            float timeHeld = useDuration - (state.useItemRemainingTicks - tickDelta + 1.0F);
            float power = timeHeld / 20.0F;
            power = (power * power + power * 2.0F) / 3.0F;
            if (power > 1.0F)
                power = 1.0F;

            if (power > 0.1F)
                matrices.translate(0.0F, Mth.sin((timeHeld - 0.1F) * 1.3F) * 0.01F * (power - 0.1F), 0.0F);

            matrices.translate(0.0F, 0.0F, power * 0.1F);
            matrices.rotate(Axis.ZP.rotationDegrees(direction * -335.0F));
            matrices.rotate(Axis.YP.rotationDegrees(direction * -50.0F));
            matrices.translate(0.0F, 0.5F, 0.0F);
            matrices.scale(1.0F, 1.0F, 1.0F + power * 0.2F);
            matrices.translate(0.0F, -0.5F, 0.0F);
            matrices.rotate(Axis.YP.rotationDegrees(direction * 50.0F));
            matrices.rotate(Axis.ZP.rotationDegrees(direction * 335.0F));

            Matrix4f transform = new Matrix4f();
            this.applyLegacyFlatItem(transform, direction);
            LegacyItemTransform.set(transform);
            renderState.submit(matrices, submitter, light, OverlayTexture.NO_OVERLAY, 0);
        } finally {
            LegacyItemTransform.clear();
            matrices.popPose();
        }
    }

    @Unique
    private boolean tryLegacyBowPull(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float tickDelta, InteractionHand hand, float swingProgress, ItemStack item, float equipProgress, PoseStack matrices, SubmitNodeCollector submitter, int light) {
        AvatarRenderState avatar = playerState.avatarRenderState;
        if (avatar == null || state.isScoping || item.isEmpty() || item.is(Items.CROSSBOW)
                || !ModuleManager.getModuleState(Camera.class) || !Camera.oldItemPosition.get()
                || !avatar.isUsingItem || state.useItemRemainingTicks <= 0 || avatar.useItemHand != hand
                || item.getUseAnimation() != ItemUseAnimation.BOW)
            return false;

        boolean mainHand = hand == InteractionHand.MAIN_HAND;
        ItemStackRenderState renderState = mainHand ? state.mainHandRenderState : state.offHandRenderState;
        if (renderState.isEmpty())
            return false;

        HumanoidArm arm = mainHand ? avatar.mainArm : avatar.mainArm.getOpposite();
        this.submitLegacyBowPull(state, renderState, arm, tickDelta, swingProgress, equipProgress, mainHand ? state.mainHandUseDuration : state.offHandUseDuration, matrices, submitter, light);
        return true;
    }

    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V", ordinal = 1))
    private void hookOldItemPosition(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float tickDelta, float pitch, InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress, PoseStack matrices, SubmitNodeCollector submitter, int light, CallbackInfo ci) {
        if (mc.player != null)
            this.applyOldItemPosition(mc.player, hand, stack, hand == InteractionHand.MAIN_HAND ? state.mainHandRenderState : state.offHandRenderState);
    }

    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V", ordinal = 1, shift = At.Shift.AFTER))
    private void clearOldItemPosition(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float tickDelta, float pitch, InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress, PoseStack matrices, SubmitNodeCollector submitter, int light, CallbackInfo ci) {
        LegacyItemTransform.clear();
    }

    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void itemRendererHook(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float tickDelta, float pitch, InteractionHand hand, float swingProgress, ItemStack item, float equipProgress, PoseStack matrices, SubmitNodeCollector submitter, int light, CallbackInfo ci) {
        LocalPlayer player = mc.player;
        if (player == null)
            return;

        FirstPersonItemScale.set(getItemModelScale());
        boolean bl = hand == InteractionHand.MAIN_HAND;
        boolean animationBlocking = OldHitting.shouldBlock();
        boolean substituteMainHand = animationBlocking && shouldSubstituteBlockingMainHand(player, hand);
        HumanoidArm arm = bl || substituteMainHand ? player.getMainArm() : player.getMainArm().getOpposite();
        final int direction = arm == HumanoidArm.RIGHT ? 1 : -1;

        if (ModuleManager.getModuleState(Camera.class)) {
            float itemFovScale = bl || substituteMainHand ? Math.clamp(1f + Camera.itemFov.get(), 0.1F, 3.0F) : 1f;
            matrices.scale(1f, 1f, itemFovScale);
        }

        if (animationBlocking) {
            ci.cancel();
            if (bl || substituteMainHand) {
                PlayerUtil.INSTANCE.fullResetSpoofState();

                matrices.pushPose();
                try {
                    matrices.translate(direction * OldHitting.itemPositionX.get(), OldHitting.itemPositionY.get(), OldHitting.itemPositionZ.get());

                    float renderedEquipProgress = substituteMainHand
                            ? state.mainHandSwapScale * (1.0F - Mth.lerp(tickDelta, state.oldMainHandHeight, state.mainHandHeight))
                            : equipProgress;
                    float renderedSwingProgress = substituteMainHand ? 0.0F : swingProgress;

                    if (OldHitting.mode.get().equalsIgnoreCase("vanilla")) {
                        this.applyLegacyBlockingItem(matrices, arm, renderedEquipProgress, renderedSwingProgress);
                    } else if (OldHitting.mode.get().equalsIgnoreCase("held spin")) {
                        this.applyHeldSpinAnimation(matrices, arm, renderedEquipProgress, renderedSwingProgress);
                    } else if (OldHitting.mode.get().equalsIgnoreCase("leaked")) {
                        this.applyLeakedAnimation(matrices, arm, renderedEquipProgress, renderedSwingProgress);
                    } else {
                        matrices.translate(0.0F, 0.0F, -0.02F);
                        matrices.rotate(Axis.ZP.rotationDegrees(direction * -1.0F));
                        this.applySwordAnimation(matrices, arm, renderedEquipProgress, renderedSwingProgress);
                        this.applyFirstPersonDisplayTransform(matrices, arm);
                    }

                    FirstPersonItemScale.set(getItemModelScale() * Math.clamp(1.0F + OldHitting.itemSize.get(), 0.1F, 3.0F));
                    state.mainHandRenderState.submit(matrices, submitter, light, OverlayTexture.NO_OVERLAY, 0);
                } finally {
                    FirstPersonItemScale.reset();
                    matrices.popPose();
                }
            }
        } else if (PlayerUtil.INSTANCE.getSpoofSlot() != null) {
            if (hand == InteractionHand.MAIN_HAND) {
                ItemStack spoofedStack = this.getFirstPersonSpoofStack(player);
                if (!this.shouldRenderFirstPersonSpoof(player, spoofedStack))
                    return;

                ci.cancel();

                matrices.pushPose();

                ItemStackRenderState spoofedRenderState = FirstPersonItemOverrides.spoofRenderState(spoofedStack);
                if (spoofedStack != null && !spoofedStack.isEmpty() && spoofedRenderState != null) {
                    this.customSwingArm(swingProgress, equipProgress, matrices, direction, arm, ci);

                    this.applyOldItemPosition(player, hand, spoofedStack, spoofedRenderState);

                    try {
                        spoofedRenderState.submit(matrices, submitter, light, OverlayTexture.NO_OVERLAY, 0);
                    } finally {
                        LegacyItemTransform.clear();
                    }
                } else if (!player.isInvisible()) {
                    this.customRenderArmHoldingItem(matrices, submitter, light, equipProgress, swingProgress, arm, playerState, null);
                }

                matrices.popPose();
            } else if (this.tryLegacyBowPull(playerState, state, tickDelta, hand, swingProgress, item, equipProgress, matrices, submitter, light)) {
                ci.cancel();
            }
        } else if (this.tryLegacyBowPull(playerState, state, tickDelta, hand, swingProgress, item, equipProgress, matrices, submitter, light)) {
            ci.cancel();
        }

        if (ci.isCancelled())
            FirstPersonItemScale.reset();
    }

    @Inject(method = "submitArmWithItem", at = @At("RETURN"))
    private void resetFirstPersonItemScale(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float tickDelta, float pitch, InteractionHand hand, float swingProgress, ItemStack item, float equipProgress, PoseStack matrices, SubmitNodeCollector submitter, int light, CallbackInfo ci) {
        FirstPersonItemScale.reset();
        LegacyItemTransform.clear();
    }

    @Unique
    private boolean shouldSubstituteBlockingMainHand(AbstractClientPlayer player, InteractionHand renderedHand) {
        if (renderedHand != InteractionHand.OFF_HAND || player == null || !player.isUsingItem()
                || player.getUsedItemHand() != InteractionHand.OFF_HAND)
            return false;

        ItemUseAnimation useAnimation = player.getUseItem().getUseAnimation();
        return useAnimation == ItemUseAnimation.BOW || useAnimation == ItemUseAnimation.CROSSBOW;
    }

    @Unique
    private ItemStack getFirstPersonSpoofStack(LocalPlayer player) {
        Integer spoofSlot = PlayerUtil.INSTANCE.getSpoofSlot();
        if (player == null || spoofSlot == null || spoofSlot < 0 || spoofSlot > 8)
            return null;

        return player.getInventory().getItem(spoofSlot);
    }

    @Unique
    private boolean shouldRenderFirstPersonSpoof(LocalPlayer player, ItemStack spoofedStack) {
        if (player == null) {
            PlayerUtil.INSTANCE.fullResetSpoofState();
            return false;
        }
        if (spoofedStack == null)
            return false;

        if (PlayerUtil.INSTANCE.getSpoofing())
            return true;

        PlayerUtil.INSTANCE.finishSpoofReleaseIfReady();
        return PlayerUtil.INSTANCE.getSpoofSlot() != null;
    }

    @Unique
    private boolean shouldUseCustomEquipOffset() {
        return Camera.shouldSkipEquipAnimation() || ModuleManager.getModuleState(Camera.class) && hasCustomItemPosition();
    }

    @Unique
    private float getItemModelScale() {
        if (!ModuleManager.getModuleState(Camera.class))
            return 1.0F;

        return Math.clamp(1.0F + Camera.itemSize.get(), 0.1F, 3.0F);
    }

    @Unique
    private boolean hasCustomItemPosition() {
        if (!ModuleManager.getModuleState(Camera.class))
            return false;

        return Camera.itemPositionX.get() != 0.0F
                || Camera.itemPositionY.get() != 0.0F
                || Camera.itemPositionZ.get() != 0.0F;
    }
}
