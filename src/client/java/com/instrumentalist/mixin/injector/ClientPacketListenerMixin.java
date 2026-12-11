package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.combat.Velocity;
import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundAddEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import com.instrumentalist.krs.utils.network.ServerTps;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.Optional;
import com.instrumentalist.krs.hacks.features.world.NoLoadingDelay;
import com.instrumentalist.krs.utils.render.LoadingSnapshot;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @WrapOperation(method = "handleSwingAnimation", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z"))
    private boolean legacyRendererServerSwingHook(LivingEntity instance, InteractionHand hand, SwingAnimation animation, boolean sendToSwingingEntity, Operation<Boolean> original) {
        if (!(instance instanceof LocalPlayer))
            return original.call(instance, hand, animation, sendToSwingingEntity);

        return LegacyRenderer.callWithoutSwing(() -> original.call(instance, hand, animation, sendToSwingingEntity));
    }

    @Inject(method = "handleAddEntityMotion", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpMotion(Lnet/minecraft/world/phys/Vec3;)V"), cancellable = true)
    private void velocityExplosionHook(ClientboundAddEntityMotionPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && packet.id() == player.getId() && Velocity.hookExplosionKnockback(Optional.of(packet.impulse())).isEmpty())
            ci.cancel();
    }

    @WrapOperation(
            method = "startWaitingForNewLevel",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setScreenAndShow(Lnet/minecraft/client/gui/screens/Screen;)V")
    )
    private void krs$skipLoadingScreenFrame(Minecraft minecraft, Screen screen, Operation<Void> original) {
        if (!NoLoadingDelay.isActive()) {
            original.call(minecraft, screen);
            return;
        }
        minecraft.gui.setScreen(screen);
    }

    @Inject(
            method = "handleConfigurationStart",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;clearClientLevel(Lnet/minecraft/client/gui/screens/Screen;)V")
    )
    private void krs$captureLoadingSnapshot(CallbackInfo ci) {
        LoadingSnapshot.capture();
    }

    @Inject(method = "handleSetTime", at = @At("TAIL"))
    private void krs$trackServerTps(ClientboundSetTimePacket packet, CallbackInfo ci) {
        ServerTps.onTimeUpdate(packet.gameTime());
    }

    @Inject(method = "startWaitingForNewLevel", at = @At("TAIL"))
    private void krs$closeLoadingScreen(CallbackInfo ci) {
        if (NoLoadingDelay.isActive() && Minecraft.getInstance().gui.screen() instanceof LevelLoadingScreen loadingScreen)
            loadingScreen.onClose();
    }
}
