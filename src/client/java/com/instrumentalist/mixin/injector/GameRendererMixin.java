package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.Render3DEvent;
import com.instrumentalist.krs.events.features.RenderEvent;
import com.instrumentalist.krs.events.features.FrameBufferEvent;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.instrumentalist.krs.hacks.features.movement.speed.SpeedModule;
import com.instrumentalist.krs.hacks.features.render.*;
import com.instrumentalist.krs.utils.render.DebugOverlayRenderer;
import com.instrumentalist.krs.utils.render.GraphicsApiCompatibility;
import com.instrumentalist.krs.utils.render.MainTargetFramebuffer;
import com.instrumentalist.krs.utils.render.VanillaHudStyle;
import com.instrumentalist.krs.utils.render.RenderUtil;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.math.Axis;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import net.minecraft.world.level.CardinalLighting;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin implements DebugOverlayRenderer, IMinecraft {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private GameRenderState gameRenderState;

    @Shadow
    @Final
    private GuiRenderer guiRenderer;

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LightmapRenderStateExtractor;tick()V"))
    private boolean krs$worldLightmapTick(LightmapRenderStateExtractor instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;tick()V"))
    private boolean krs$selfCameraTick(net.minecraft.client.Camera instance) {
        return TimerUtil.selfTick;
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/TickRateManager;runsNormally()Z"))
    private boolean krs$selfScreenEffectsTick(boolean original) {
        return original && TimerUtil.selfTick;
    }

    @Unique
    private boolean cancelNextBobView;

    @Unique
    private float krs$currentCameraTickDelta;

    @Unique
    private PoseStack krs$levelBobStack;

    @ModifyReturnValue(method = "mainRenderTarget", at = @At("RETURN"))
    private RenderTarget frameBufferEvent(RenderTarget original) {
        if (Client.loaded && Client.eventManager != null && Client.eventManager.hasListeners(FrameBufferEvent.class))
            Client.eventManager.call(new FrameBufferEvent());

        return original;
    }

    // Since 26.3 renderLevel() only renders the extracted state; the camera partial tick is part of that state.
    @Inject(method = "renderLevel()V", at = @At("HEAD"))
    private void captureRenderTickDelta(CallbackInfo ci) {
        RenderUtil.INSTANCE.beginWorldProjectionFrame();
        krs$currentCameraTickDelta = this.gameRenderState.levelRenderState.cameraRenderState.cameraEntityPartialTicks;
        krs$levelBobStack = null;
        ESP.beginCapture();
    }

    @Inject(method = "renderLevel()V", at = @At("RETURN"))
    private void krs$endShaderEspCapture(CallbackInfo ci) {
        ESP.endCapture();
        krs$levelBobStack = null;
    }

    @WrapOperation(
            method = "renderLevel()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"
            )
    )
    private GpuBufferSlice krs$captureShaderEspProjection(ProjectionMatrixBuffer projectionMatrixBuffer, Matrix4f projectionMatrix, Operation<GpuBufferSlice> original, @Local PoseStack bobStack) {
        krs$levelBobStack = bobStack;
        Matrix4fc viewRotationMatrix = this.gameRenderState.levelRenderState.cameraRenderState.viewRotationMatrix;
        ESP.updateProjection(projectionMatrix, viewRotationMatrix);
        RenderUtil.INSTANCE.updateRenderedWorldProjection(projectionMatrix, viewRotationMatrix);
        return original.call(projectionMatrixBuffer, projectionMatrix);
    }

    @Override
    public void krs$renderDebugOverlayOnTop() {
        GuiGraphicsExtractor extractor = new GuiGraphicsExtractor(
                this.minecraft,
                this.gameRenderState.guiRenderState,
                (int) this.minecraft.mouseHandler.getScaledXPos(this.minecraft.getWindow()),
                (int) this.minecraft.mouseHandler.getScaledYPos(this.minecraft.getWindow())
        );
        VanillaHudStyle.setDebugOnTop(true);
        try {
            this.minecraft.getDebugOverlay().extractRenderState(extractor);
        } finally {
            VanillaHudStyle.setDebugOnTop(false);
        }
        this.guiRenderer.render();
    }

    @Inject(
            method = "render()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"
            )
    )
    private void krs$renderNanoVgBackgroundBeforeGui(CallbackInfo ci) {
        if (Client.nanoVgManager == null)
            return;

        if (Client.nanoVgManager.hasQueuedWorldRenderers())
            MainTargetFramebuffer.runLayer(GraphicsApiCompatibility.Layer.NANO_VG_WORLD,
                    Client.nanoVgManager::renderQueuedWorld, Client.nanoVgManager::discardWorldRenderQueue);

        if (GraphicsApiCompatibility.usesCompatibilityRenderer()) {
            if (Client.nanoVgManager.hasQueuedBeforeGuiRenderers())
                GraphicsApiCompatibility.renderOffscreenLayer(
                        GraphicsApiCompatibility.Layer.NANO_VG_BEFORE_GUI,
                        Client.nanoVgManager::renderQueuedBeforeGui,
                        Client.nanoVgManager::discardBeforeGuiRenderQueue
                );
        } else if (Client.nanoVgManager.hasQueuedBeforeGuiRenderers()) {
            MainTargetFramebuffer.run(Client.nanoVgManager::renderQueuedBeforeGui);
        }

        if (!VanillaHudStyle.hasHudSplit() && Client.nanoVgManager.hasQueuedHudLayerRenderers())
            MainTargetFramebuffer.runLayer(GraphicsApiCompatibility.Layer.NANO_VG_HUD,
                    Client.nanoVgManager::renderQueuedHudLayer, Client.nanoVgManager::discardHudLayerRenderQueue);
    }

    @Inject(
            method = "render()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V",
                    shift = At.Shift.AFTER
            )
    )
    private void krs$renderNanoVgScreenLayerFallback(CallbackInfo ci) {
        VanillaHudStyle.renderToastLayerFallback();
        VanillaHudStyle.endGuiFrame();
        if (Client.nanoVgManager == null)
            return;
        krs$renderLayerFallback(Client.nanoVgManager.hasQueuedHudLayerRenderers(), GraphicsApiCompatibility.Layer.NANO_VG_HUD,
                Client.nanoVgManager::renderQueuedHudLayer, Client.nanoVgManager::discardHudLayerRenderQueue);
        krs$renderLayerFallback(Client.nanoVgManager.hasQueuedScreenLayerRenderers(), GraphicsApiCompatibility.Layer.NANO_VG_SCREEN,
                Client.nanoVgManager::renderQueuedScreenLayer, Client.nanoVgManager::discardScreenLayerRenderQueue);
        krs$renderLayerFallback(Client.nanoVgManager.hasQueuedOverlayLayerRenderers(), GraphicsApiCompatibility.Layer.NANO_VG_OVERLAY,
                Client.nanoVgManager::renderQueuedOverlayLayer, Client.nanoVgManager::discardOverlayLayerRenderQueue);
    }

    @Unique
    private static void krs$renderLayerFallback(boolean queued, GraphicsApiCompatibility.Layer layer, Runnable render, Runnable discard) {
        if (queued)
            MainTargetFramebuffer.runLayer(layer, render, discard);
    }

    @Inject(at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", ordinal = 0), method = "renderLevel()V")
    private void cameraBobTransformHook(CallbackInfo ci) {
        cancelNextBobView = true;
    }

    @Inject(at = @At("HEAD"), method = "bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", cancellable = true)
    private void onViewBobbing(CameraRenderState cameraRenderState, PoseStack matrices, CallbackInfo ci) {
        if (SpeedModule.shouldDisableBobbing()) {
            cancelNextBobView = false;
            ci.cancel();
            return;
        }

        if (ModuleManager.getModuleState(Freecam.class) && Freecam.getCanFly()) {
            cancelNextBobView = false;
            ci.cancel();
            return;
        }

        if (cancelNextBobView) {
            if (ModuleManager.getModuleState(Freecam.class) && Freecam.getCanFly()
                    || com.instrumentalist.krs.hacks.features.render.Camera.shouldDisableCameraBobbing())
                ci.cancel();

            cancelNextBobView = false;
        }

        if (!ci.isCancelled() && Camera.isFpsBobbingActive()) {
            Entity cameraEntity = mc.getCameraEntity();
            if (cameraEntity instanceof AbstractClientPlayer player) {
                float tickDelta = krs$currentCameraTickDelta;
                float totalMovement = player.avatarState().getInterpolatedWalkDistance(tickDelta);
                float strideInterp = player.avatarState().getInterpolatedBob(tickDelta);

                float tiltStrength = 3.0f;
                float swingStrength = 5.0f;
                float bobStrength = 0.5f;

                float phase = totalMovement * (float) Math.PI;
                float phaseOffset = 0.2f;
                float verticalBob = -Math.abs(Mth.cos(phase) * strideInterp);
                float horizontalBob = Mth.sin(phase) * strideInterp;

                matrices.translate(horizontalBob * bobStrength, verticalBob * bobStrength, 0.0f);
                matrices.rotate(Axis.ZP.rotationDegrees(horizontalBob * tiltStrength));
                matrices.rotate(Axis.XP.rotationDegrees(Math.abs(Mth.cos(phase - phaseOffset) * strideInterp) * swingStrength));
            }
            ci.cancel();
        }
    }

    // The portal effect is now interpolated during extraction, see LevelExtractorMixin#antiBlindHook.

    // Since 26.3 the "hand" section moved from renderLevel into render3dHud.
    @Inject(method = "render3dHud", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = {"ldc=hand"}))
    private void krs$renderShaderEspBeforeDepthClear(CameraRenderState cameraState, PlayerRenderState playerState, OptionsRenderState optionsState, boolean consistentDepthRequired, CallbackInfo ci) {
        ESP.renderCapturedShadow();
    }

    @Inject(method = "render3dHud", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = {"ldc=hand"}))
    private void render3DEvent(CameraRenderState cameraState, PlayerRenderState playerState, OptionsRenderState optionsState, boolean consistentDepthRequired, CallbackInfo ci) {
        if (Client.eventManager == null || !Client.eventManager.hasListeners(Render3DEvent.class))
            return;

        RenderUtil.INSTANCE.beginWorldProjection();
        Render3DEvent event = new Render3DEvent(krs$eventPoseStack(), Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true), cameraState.cameraEntityPartialTicks);
        Client.eventManager.call(event);
    }

    @Inject(method = "render3dHud", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = {"ldc=hand"}))
    private void renderEvent(CameraRenderState cameraState, PlayerRenderState playerState, OptionsRenderState optionsState, boolean consistentDepthRequired, CallbackInfo ci) {
        if (Client.eventManager == null || !Client.eventManager.hasListeners(RenderEvent.class))
            return;

        RenderEvent event = new RenderEvent(krs$eventPoseStack(), cameraState.cameraEntityPartialTicks);
        Client.eventManager.call(event);
    }

    @Unique
    private PoseStack krs$eventPoseStack() {
        return krs$levelBobStack != null ? krs$levelBobStack : new PoseStack();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void hideHand(CameraRenderState cameraRenderState, PlayerRenderState playerState, GpuTextureView depthTextureView, CallbackInfo ci) {
        cancelNextBobView = false;

        if (Camera.shouldZoom())
            ci.cancel();
    }

    @Inject(at = @At("RETURN"), method = "bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V")
    private void legacyRendererCameraPitchHook(CameraRenderState cameraRenderState, PoseStack matrices, CallbackInfo ci) {
        if (!LegacyRenderer.isCameraActive() || !cameraRenderState.entityRenderState.isPlayer || mc.player == null || mc.getCameraEntity() != mc.player)
            return;

        matrices.rotate(Axis.XP.rotationDegrees(LegacyRenderer.cameraPitch(cameraRenderState.cameraEntityPartialTicks)));
    }

    @ModifyArg(method = "setLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Lighting;updateLevel(Lnet/minecraft/world/level/CardinalLighting$Type;)V"))
    private CardinalLighting.Type legacyRendererEntityLightingHook(CardinalLighting.Type type) {
        return LegacyRenderer.cardinalLightingType(type);
    }

    @Inject(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;extractRenderState(Lnet/minecraft/client/renderer/state/OptionsRenderState;)V", shift = At.Shift.AFTER))
    private void legacyRendererChunkFadeHook(CallbackInfo ci) {
        if (LegacyRenderer.isNoChunkFadeActive())
            this.gameRenderState.optionsRenderState.chunkSectionFadeInTime = 0.0D;

        if (LegacyRenderer.isCloudsActive() && LegacyRenderer.isFogActive()) {
            var options = this.gameRenderState.optionsRenderState;
            options.cloudRange = LegacyRenderer.cloudRange(options.cloudRange, options.renderDistance);
        }
    }

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void noHurtCamHook(CameraRenderState cameraRenderState, PoseStack matrixStack, CallbackInfo ci) {
        if (NoRender.active(NoRender.hurtCam)) {
            ci.cancel();
            return;
        }

        if (LegacyRenderer.isCameraActive()) {
            LegacyRenderer.applyHurtCamera(cameraRenderState, matrixStack);
            ci.cancel();
        }
    }
}
