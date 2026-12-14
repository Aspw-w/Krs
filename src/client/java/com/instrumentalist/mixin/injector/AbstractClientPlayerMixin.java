package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.dev.DevFeatures;
import com.instrumentalist.krs.hacks.features.movement.LongJump;
import com.instrumentalist.krs.hacks.features.movement.fly.FlyModule;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin extends Player {

    public AbstractClientPlayerMixin(Level world, GameProfile gameProfile) {
        super(world, gameProfile);
    }

    @Inject(method = "updateBob", at = @At("HEAD"), cancellable = true)
    private void krs$airViewBobbing(CallbackInfo ci) {
        AbstractClientPlayer player = (AbstractClientPlayer) (Object) this;
        if (!this.shouldAirViewBobbing(player))
            return;

        float bob = Math.min(0.1F, (float) player.getDeltaMovement().horizontalDistance());
        player.avatarState().updateBob(bob);
        ci.cancel();
    }

    @ModifyReturnValue(method = "gameMode", at = @At("RETURN"))
    private GameType krs$devFeaturesGameModeHook(GameType original) {
        return DevFeatures.modifyPlayerGameMode((AbstractClientPlayer) (Object) this, original);
    }

    @Unique
    private boolean shouldAirViewBobbing(AbstractClientPlayer player) {
        boolean allowState = ModuleManager.getModuleState(FlyModule.class) && FlyModule.airViewBobbing.get() || ModuleManager.getModuleState(LongJump.class) && LongJump.airViewBobbing.get();
        return allowState && player instanceof LocalPlayer && !player.onGround() && !player.isDeadOrDying() && !player.isSwimming();
    }
}
