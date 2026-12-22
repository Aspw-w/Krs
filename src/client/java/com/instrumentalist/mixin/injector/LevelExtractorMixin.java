package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.Chams;
import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.hacks.features.render.NoRender;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {

    @ModifyExpressionValue(method = "extractBlockOutline", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape legacyRendererOutlineShapeHook(VoxelShape original) {
        return LegacyRenderer.outlineShape(original);
    }

    @ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker;getGameTimeDeltaPartialTick(Z)F"))
    private float krs$selfEntityPartialTicks(float original, @Local Entity entity) {
        var level = Minecraft.getInstance().level;
        if (level == null || level.tickRateManager().isEntityFrozen(entity))
            return original;

        return TimerUtil.partialTickFor(entity, original);
    }

    @ModifyExpressionValue(method = "extractPlayerState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker;getGameTimeDeltaPartialTick(Z)F"))
    private float krs$selfPlayerPartialTicks(float original) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.level().tickRateManager().isEntityFrozen(player))
            return original;

        return TimerUtil.selfPartialTick(original);
    }

    @ModifyVariable(method = "extractPlayerState", at = @At("HEAD"), argsOnly = true)
    private float krs$selfPlayerEffectPartialTicks(float worldPartialTicks) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.level().tickRateManager().isEntityFrozen(player))
            return worldPartialTicks;

        return TimerUtil.selfPartialTick(worldPartialTicks);
    }

    @Shadow
    @Final
    private LevelRenderState levelRenderState;

    @Inject(method = "extract", at = @At("RETURN"))
    private void legacyRendererCloudsHook(DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level == null || !LegacyRenderer.isCloudsActive() || ARGB.alpha(this.levelRenderState.cloudColor) <= 0) return;

        this.levelRenderState.cloudColor = LegacyRenderer.cloudColor(level, worldPartialTicks);
        this.levelRenderState.cloudHeight = LegacyRenderer.cloudHeight(level, this.levelRenderState.cloudHeight);
    }

    @Shadow
    @Final
    private LevelRenderer levelRenderer;

    @Inject(method = "extract", at = @At("RETURN"))
    private void krs$chamsHiddenChests(DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level != null)
            Chams.extractHiddenChests(level, this.levelRenderer.blockEntityRenderDispatcher(), camera.position(), camera.getCullFrustum(), worldPartialTicks, this.levelRenderState);
    }

    @ModifyReturnValue(method = "isEntityVisible", at = @At("RETURN"))
    private boolean krs$chamsEntityVisibility(boolean original, Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTicks, long chunkFadeDuration) {
        return original || Chams.isVisibleThroughWalls(entity, frustum, camX, camY, camZ, partialTicks);
    }

    @WrapOperation(method = {"extractVisibleEntities", "extractVisibleBlockEntities"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object legacyRendererChunkFadeHook(OptionInstance<?> instance, Operation<Object> original) {
        return LegacyRenderer.chunkSectionFadeInTime(instance, original.call(instance));
    }

    // Since 26.3 the portal effect intensity is interpolated while the player state is extracted.
    @WrapOperation(method = "extractPlayerState", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F", ordinal = 0))
    private float antiBlindHook(float delta, float start, float end, Operation<Float> original) {
        if (NoRender.active(NoRender.effects))
            return 0;

        return original.call(delta, start, end);
    }

    @Inject(method = "getViewBlockingState", at = @At("HEAD"), cancellable = true)
    private static void krs$eyeViewBlockingState(LocalPlayer player, Frustum frustum, CallbackInfoReturnable<BlockState> cir) {
        if (!com.instrumentalist.krs.hacks.features.render.Camera.isNoClipActive() && !(ModuleManager.getModuleState(Freecam.class) && Freecam.getCanFly()))
            return;

        if (player.noPhysics) {
            cir.setReturnValue(null);
            return;
        }

        AABB nearPlaneBB = frustum.getNearPlaneBounds().move(player.getEyePosition());
        BlockPos.MutableBlockPos testPos = new BlockPos.MutableBlockPos();

        for (int i = 0; i < 8; i++) {
            testPos.set(
                    player.getX() + ((i >> 0) % 2 - 0.5F) * player.getBbWidth() * 0.8F,
                    player.getEyeY() + ((i >> 1) % 2 - 0.5F) * 0.1F * player.getScale(),
                    player.getZ() + ((i >> 2) % 2 - 0.5F) * player.getBbWidth() * 0.8F
            );
            BlockState blockState = player.level().getBlockState(testPos);
            if (blockState.getRenderShape() != RenderShape.INVISIBLE && blockState.isViewBlocking(player.level(), testPos, nearPlaneBB)) {
                cir.setReturnValue(blockState);
                return;
            }
        }

        cir.setReturnValue(null);
    }
}
