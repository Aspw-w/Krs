package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
public abstract class FreecamKeyMappingMixin {

    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private static void krs$blockFreecamMovementPress(InputConstants.Key key, boolean state, CallbackInfo ci) {
        if (state && Freecam.blocksMovementKeyPress(key))
            ci.cancel();
    }
}
