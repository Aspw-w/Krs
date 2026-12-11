package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.network.EarlyPackFeedback;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.resources.server.DownloadedPackSource;
import net.minecraft.client.resources.server.PackLoadFeedback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DownloadedPackSource.class)
public abstract class DownloadedPackSourceMixin {

    @ModifyReturnValue(method = "createPackResponseSender", at = @At("RETURN"))
    private static PackLoadFeedback krs$reportPackLoadedEarly(PackLoadFeedback original) {
        return new EarlyPackFeedback(original);
    }
}
