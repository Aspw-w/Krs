package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.dev.DevFeatures;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.Difficulty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientLevel.ClientLevelData.class)
public abstract class ClientLevelDataMixin {

    @ModifyReturnValue(method = "isHardcore", at = @At("RETURN"))
    private boolean krs$devFeaturesHardcoreHook(boolean original) {
        return DevFeatures.modifyHardcore(original);
    }

    @ModifyReturnValue(method = "getDifficulty", at = @At("RETURN"))
    private Difficulty krs$devFeaturesDifficultyHook(Difficulty original) {
        return DevFeatures.modifyDifficulty(original);
    }
}
