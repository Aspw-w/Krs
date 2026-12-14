package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.dev.DevFeatures;
import com.instrumentalist.krs.hacks.features.render.WorldTime;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Level.class)
public abstract class LevelMixin implements LevelAccessor, AutoCloseable {

    @ModifyReturnValue(at = @At("RETURN"), method = "getRainLevel(F)F")
    private float worldTimeRainLevelHook(float original) {
        float value = WorldTime.shouldClearWeather() ? 0F : original;
        return ((Level) (Object) this).isClientSide() ? DevFeatures.modifyRainLevel(value) : value;
    }

    @ModifyReturnValue(at = @At("RETURN"), method = "getThunderLevel(F)F")
    private float worldTimeThunderLevelHook(float original) {
        float value = WorldTime.shouldClearWeather() ? 0F : original;
        return ((Level) (Object) this).isClientSide() ? DevFeatures.modifyThunderLevel(value) : value;
    }

    @ModifyReturnValue(at = @At("RETURN"), method = {"isRaining", "isThundering", "isRainingAt"})
    private boolean worldTimeWeatherStateHook(boolean original) {
        return original && !WorldTime.shouldClearWeather();
    }

    @ModifyReturnValue(at = @At("RETURN"), method = {"getDefaultClockTime", "getOverworldClockTime"})
    private long worldTimeClockHook(long original) {
        Long timeTicks = WorldTime.getActiveTimeTicks();
        long value = timeTicks != null ? timeTicks : original;
        return ((Level) (Object) this).isClientSide() ? DevFeatures.modifyClockTime(value) : value;
    }
}
