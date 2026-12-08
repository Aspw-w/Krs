package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class ItemStackFoilMixin {

    @Inject(method = "hasFoil", at = @At("RETURN"), cancellable = true)
    private void legacyRendererFoilHook(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(LegacyRenderer.legacyFoil((ItemStack) (Object) this, cir.getReturnValueZ()));
    }
}
