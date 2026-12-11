package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.world.NoLoadingDelay;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelLoadTracker.class)
public abstract class LevelLoadTrackerMixin {
    @Shadow
    public abstract Runnable getPlayerCompiledSectionCallback();

    @ModifyExpressionValue(
            method = "isLevelReady",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/multiplayer/LevelLoadTracker;closeDelayMs:J")
    )
    private long krs$noLoadingCloseDelay(long original) {
        return NoLoadingDelay.isActive() ? 0L : original;
    }

    @ModifyReturnValue(method = "isLevelReady", at = @At("RETURN"))
    private boolean krs$skipPlayerSectionCompileWait(boolean original) {
        if (original || !NoLoadingDelay.isActive() || getPlayerCompiledSectionCallback() == null)
            return original;
        return NoLoadingDelay.isPlayerChunkReceived();
    }
}
