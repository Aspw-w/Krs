package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.world.NoLoadingDelay;
import com.instrumentalist.krs.hacks.features.player.FastPlace;
import com.instrumentalist.krs.hacks.features.combat.WeaponExploit;
import com.instrumentalist.krs.hacks.features.combat.AutoHeal;
import com.instrumentalist.krs.hacks.features.combat.FastUse;
import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.instrumentalist.krs.utils.GuiInputBlocker;
import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.HandleInputEvent;
import com.instrumentalist.krs.events.features.TickEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.events.features.WorldLeaveEvent;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.component.SwingAnimation;
import com.instrumentalist.krs.hacks.features.render.Camera;
import com.instrumentalist.krs.hacks.features.dev.GhostHand;
import com.instrumentalist.krs.utils.world.QueuedMiner;
import com.instrumentalist.krs.utils.navigation.Navigator;
import com.instrumentalist.krs.hacks.features.dev.AutoMine;
import com.instrumentalist.krs.hacks.features.dev.AutoToolSaver;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.CameraType;
import com.instrumentalist.krs.screen.CustomTitleScreen;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.render.GraphicsApiCompatibility;
import com.mojang.blaze3d.platform.Window;
import org.nvgu.NVGU;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import com.instrumentalist.krs.utils.render.SelfRotationVisual;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.sounds.MusicManager;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.tutorial.Tutorial;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.TickRateManager;
import java.util.function.BooleanSupplier;
import com.instrumentalist.krs.screen.NanoVGClickGuiScreen;
import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.render.DebugOverlayRenderer;
import com.instrumentalist.krs.utils.render.OpenGlHudLayer;
import xyz.breadloaf.imguimc.imgui.ImguiLoader;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin implements IMinecraft {
    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z", ordinal = 0))
    private boolean legacyRendererEntityUseSwingHook(LocalPlayer player, InteractionHand hand, SwingAnimation animation, boolean sendToSwingingEntity, Operation<Boolean> original) {
        return LegacyRenderer.callWithoutSwing(() -> original.call(player, hand, animation, sendToSwingingEntity));
    }

    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z", ordinal = 1))
    private boolean legacyRendererSpawnEggSwingHook(LocalPlayer player, InteractionHand hand, SwingAnimation animation, boolean sendToSwingingEntity, Operation<Boolean> original) {
        if (!(player.getItemInHand(hand).getItem() instanceof SpawnEggItem))
            return original.call(player, hand, animation, sendToSwingingEntity);

        return LegacyRenderer.callWithoutSwing(() -> original.call(player, hand, animation, sendToSwingingEntity));
    }

    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z", ordinal = 2))
    private boolean legacyRendererItemUseSwingHook(LocalPlayer player, InteractionHand hand, SwingAnimation animation, boolean sendToSwingingEntity, Operation<Boolean> original) {
        if (player.getItemInHand(hand).getItem() instanceof FishingRodItem)
            return original.call(player, hand, animation, sendToSwingingEntity);

        return LegacyRenderer.callWithoutSwing(() -> original.call(player, hand, animation, sendToSwingingEntity));
    }

    @WrapOperation(method = "continueAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;continueDestroyBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
    private boolean legacyRendererCreativeHitParticlesHook(MultiPlayerGameMode instance, BlockPos pos, Direction direction, Operation<Boolean> original) {
        boolean result = original.call(instance, pos, direction);

        if (result && this.level != null && this.player != null && this.player.getAbilities().instabuild && LegacyRenderer.isHitParticlesActive())
            this.level.addBreakingBlockEffects(pos, direction, false);

        return result;
    }

    @Shadow @Nullable public LocalPlayer player;

    @Shadow protected int missTime;

    @Shadow @Nullable public HitResult hitResult;

    @Shadow @Nullable public Entity crosshairPickEntity;

    @Shadow @Nullable public ClientLevel level;

    @Shadow @Nullable public MultiPlayerGameMode gameMode;

    @Shadow @Final public ParticleEngine particleEngine;

    @Shadow public Options options;

    @Shadow private int rightClickDelay;

    @Shadow public abstract Window getWindow();

    @Unique
    private Boolean krs$lastAllowCursorChanges;

    @Unique
    private HitResult krs$airPlaceOriginalHitResult;

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;initRenderer(Lcom/mojang/renderpearl/api/device/GpuDevice;)V", shift = At.Shift.AFTER))
    private void initNanoVG(CallbackInfo ci) {
        GraphicsApiCompatibility.initialize();
        GraphicsApiCompatibility.runWithOpenGlContext(NVGU.INSTANCE::create);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void injectClient(CallbackInfo callback) {
        Client.inject();
        krs$syncAllowCursorChanges();
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void saveConfigOnClose(CallbackInfo ci) {
        CustomTitleScreen.stopMainMenuMusic();

        if (Client.loaded && Client.configManager != null)
            Client.configManager.saveCurrentIfFilesExist();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void shutdownClientResources(CallbackInfo ci) {
        Client.shutdown();
    }

    @Inject(at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;overlay()Lnet/minecraft/client/gui/screens/Overlay;", ordinal = 0), method = "tick()V", cancellable = true)
    private void handleInputEvent(CallbackInfo ci) {
        if (this.player == null)
            return;
        if (Client.eventManager == null || !Client.eventManager.hasListeners(HandleInputEvent.class))
            return;

        HandleInputEvent event = new HandleInputEvent();
        Client.eventManager.call(event);
        if (event.isCancelled())
            ci.cancel();
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void queuedMinerSuppressHook(boolean breaking, CallbackInfo ci) {
        if (QueuedMiner.shouldSuppressManualMining()
                || Navigator.suppressManualMining()
                || AutoMine.shouldSuppressManualMining()
                || breaking && AutoToolSaver.shouldBlockMining(this.hitResult))
            ci.cancel();
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void toolSaverStartAttackHook(CallbackInfoReturnable<Boolean> cir) {
        if (AutoToolSaver.shouldBlockMining(this.hitResult))
            cir.setReturnValue(false);
    }

    @Inject(method = "pick", at = @At("RETURN"))
    private void ghostHandPickHook(float partialTicks, CallbackInfo ci) {
        if (Freecam.isHotbarActive() && !Freecam.usesHeldItem()) {
            Vec3 camera = Freecam.getCamPos(partialTicks);
            this.hitResult = BlockHitResult.miss(camera, Direction.UP, BlockPos.containing(camera));
            this.crosshairPickEntity = null;
            return;
        }
        if (Freecam.isHotbarActive())
            return;
        this.hitResult = GhostHand.modifyHitResult(this.hitResult);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void handleBlockBreaking(boolean breaking, CallbackInfo ci) {
        if (this.missTime <= 0) {
            if (breaking && this.hitResult != null && this.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                BlockHitResult blockHitResult = (BlockHitResult)this.hitResult;
                BlockPos blockPos = blockHitResult.getBlockPos();
                if (this.level != null && !this.level.getBlockState(blockPos).isAir()) {
                    if (ModuleManager.getModuleState(Camera.class) && Camera.punchingABlockWhileDoingStuff.get() && this.player.isUsingItem() && mc.player.getUseItem().getUseAnimation() != ItemUseAnimation.NONE) {
                        ci.cancel();
                        this.level.addBreakingBlockEffects(blockPos, blockHitResult.getDirection(), false);
                        PlayerUtil.INSTANCE.swingHandWithoutPacket(InteractionHand.MAIN_HAND);
                    }
                }
            }
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void airPlaceBeforeItemUse(CallbackInfo ci) {
        if (FastUse.shouldBlockUse() || AutoHeal.shouldBlockUse() || WeaponExploit.shouldBlockUse()) {
            ci.cancel();
            return;
        }

        HitResult placementHit = FastPlace.createPlacementHit(this.hitResult, this.player);
        if (placementHit != this.hitResult) {
            this.krs$airPlaceOriginalHitResult = this.hitResult;
            this.hitResult = placementHit;
        }
    }

    @Inject(method = "startUseItem", at = @At("RETURN"))
    private void airPlaceAfterItemUse(CallbackInfo ci) {
        if (this.krs$airPlaceOriginalHitResult != null) {
            this.hitResult = this.krs$airPlaceOriginalHitResult;
            this.krs$airPlaceOriginalHitResult = null;
        }
    }

    @ModifyExpressionValue(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;cycle()Lnet/minecraft/client/CameraType;"))
    private CameraType cameraCycleHook(CameraType original) {
        return Camera.nextCameraType(this.options.getCameraType(), original);
    }

    @Redirect(method = "handleKeybinds", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;rightClickDelay:I", opcode = Opcodes.GETFIELD, ordinal = 0))
    private int noPlaceCooldown(Minecraft minecraft) {
        if (FastPlace.isNoPlaceCooldownActive())
            return 0;

        return this.rightClickDelay;
    }

    @Inject(method = "setLevel", at = @At("HEAD"), cancellable = true)
    private void worldEvent(ClientLevel world, CallbackInfo ci) {
        if (Client.eventManager == null || !Client.eventManager.hasListeners(WorldEvent.class))
            return;

        WorldEvent event = new WorldEvent(this.level, world);
        Client.eventManager.call(event);
        if (event.isCancelled())
            ci.cancel();
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
    private void worldLeaveOnDisconnect(Screen screen, boolean keepResourcePacks, boolean stopSound, CallbackInfo ci) {
        krs$callWorldLeave(true);
    }

    @Inject(method = "clearClientLevel", at = @At("HEAD"))
    private void worldLeaveOnClear(Screen screen, CallbackInfo ci) {
        krs$callWorldLeave(false);
    }

    @Unique
    private void krs$callWorldLeave(boolean disconnected) {
        if (this.level == null || Client.eventManager == null || !Client.eventManager.hasListeners(WorldLeaveEvent.class))
            return;

        Client.eventManager.call(new WorldLeaveEvent(this.level, disconnected));
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void tickEvent(CallbackInfo ci) {
        TimerUtil.beginClientTick();
        krs$syncAllowCursorChanges();
        GuiInputBlocker.syncScreenMovementKeys();

        if (!TimerUtil.selfTick || Client.eventManager == null || !Client.eventManager.hasListeners(TickEvent.class)
                || NoLoadingDelay.isHiddenLoading())
            return;

        TickEvent event = new TickEvent();
        Client.eventManager.call(event);
        if (event.isCancelled()) {
            TimerUtil.endClientTick();
            ci.cancel();
        }
    }

    @Unique
    private void krs$syncAllowCursorChanges() {
        if (this.options == null)
            return;

        Window window = this.getWindow();
        if (window == null)
            return;

        Boolean allowCursorChanges = (Boolean) this.options.allowCursorChanges().get();
        if (!Objects.equals(krs$lastAllowCursorChanges, allowCursorChanges)) {
            window.setAllowCursorChanges(Boolean.TRUE.equals(allowCursorChanges));
            krs$lastAllowCursorChanges = allowCursorChanges;
        }
    }

    @Shadow
    private long clientTickCount;

    @Unique
    private int krs$savedRightClickDelay;

    @Unique
    private int krs$savedMissTime;

    @Unique
    private long krs$savedClientTickCount;

    @Unique
    private void krs$saveTimerFields() {
        this.krs$savedRightClickDelay = this.rightClickDelay;
        this.krs$savedMissTime = this.missTime;
        this.krs$savedClientTickCount = this.clientTickCount;
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void krs$restoreTimerFields(CallbackInfo ci) {
        if (!TimerUtil.selfTick) {
            this.rightClickDelay = this.krs$savedRightClickDelay;
            this.missTime = this.krs$savedMissTime;
        }

        if (!TimerUtil.worldTick)
            this.clientTickCount = this.krs$savedClientTickCount;

        if (TimerUtil.worldTick)
            SelfRotationVisual.tick();

        TimerUtil.endClientTick();
    }

    @Inject(method = "tick", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;clientTickCount:J", ordinal = 0))
    private void krs$captureTimerFields(CallbackInfo ci) {
        this.krs$saveTimerFields();
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/TickRateManager;tick()V"))
    private boolean krs$worldTickRate(TickRateManager instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;tick()V"))
    private boolean krs$selfGameMode(MultiPlayerGameMode instance) {
        return TimerUtil.selfTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;pick(F)V"))
    private boolean krs$selfPick(Minecraft instance, float partialTicks) {
        return TimerUtil.selfTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;tick()V"))
    private boolean krs$worldGui(Gui instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;handleKeybinds()V"))
    private boolean krs$selfKeybinds(Minecraft instance) {
        if (NoLoadingDelay.consumeInputWhileLoading())
            return false;
        return TimerUtil.selfTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;tickBlockEntities()V"))
    private boolean krs$worldBlockEntities(ClientLevel instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;sendChanges()V"))
    private boolean krs$selfSendChanges(LocalPlayer instance) {
        return TimerUtil.selfTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/MusicManager;tick()V"))
    private boolean krs$worldMusic(MusicManager instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;tick(Z)V"))
    private boolean krs$worldSound(SoundManager instance, boolean paused) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/tutorial/Tutorial;tick()V"))
    private boolean krs$worldTutorial(Tutorial instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;tick(Ljava/util/function/BooleanSupplier;)V"))
    private boolean krs$worldLevel(ClientLevel instance, BooleanSupplier haveTime) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;animateTick(III)V"))
    private boolean krs$worldAnimateTick(ClientLevel instance, int x, int y, int z) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleEngine;tick()V"))
    private boolean krs$worldParticles(ParticleEngine instance) {
        return TimerUtil.worldTick;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private boolean krs$selfTickEndPacket(ClientPacketListener instance, Packet<?> packet) {
        return TimerUtil.selfTick;
    }

    @ModifyVariable(method = "pick(F)V", at = @At("HEAD"), argsOnly = true)
    private float krs$selfPickPartialTick(float partialTicks) {
        if (TimerUtil.inClientTick)
            return partialTicks;

        return TimerUtil.selfPartialTick(partialTicks);
    }

    @Inject(
            method = "renderFrame",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/api/device/GpuSurface;blitFromTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"
            )
    )
    private void krs$renderCompatibilityOverlaysBeforeSurfaceBlit(boolean renderLevel, CallbackInfo ci) {
        if (GraphicsApiCompatibility.usesCompatibilityRenderer())
            krs$renderLegacyOverlays();
    }

    @Inject(
            method = "renderFrame",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"
            )
    )
    private void krs$renderOpenGlOverlaysBeforePresent(boolean renderLevel, CallbackInfo ci) {
        if (!GraphicsApiCompatibility.usesCompatibilityRenderer())
            krs$renderLegacyOverlays();
    }

    private static void krs$renderLegacyOverlays() {
        NanoVGClickGuiScreen.renderDetachedIfNeeded();

        if (GraphicsApiCompatibility.usesCompatibilityRenderer()) {
            if (Client.nanoVgManager != null && Client.nanoVgManager.hasQueuedRenderers()) {
                GraphicsApiCompatibility.renderOffscreenLayer(
                        GraphicsApiCompatibility.Layer.NANO_VG,
                        Client.nanoVgManager::renderQueued,
                        Client.nanoVgManager::discardRenderQueue,
                        Client.nanoVgManager.hasWorldAnchoredRenderers()
                );
            }
        } else if (Client.nanoVgManager != null) {
            OpenGlHudLayer.render(Client.nanoVgManager);
        }

        if (NanoVGManager.shouldRenderBelowDebugOverlay() && mc.gameRenderer instanceof DebugOverlayRenderer debugOverlayRenderer) {
            debugOverlayRenderer.krs$renderDebugOverlayOnTop();
        }

        if (GraphicsApiCompatibility.usesCompatibilityRenderer()) {
            if (ImguiLoader.shouldRenderFrame())
                GraphicsApiCompatibility.renderOffscreenLayer(
                        GraphicsApiCompatibility.Layer.IMGUI,
                        ImguiLoader::onFrameRender
                );
        } else {
            ImguiLoader.onFrameRender();
        }
    }
}
