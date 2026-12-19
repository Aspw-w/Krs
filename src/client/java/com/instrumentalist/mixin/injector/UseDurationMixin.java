package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.Camera;
import com.instrumentalist.krs.utils.render.LegacyItemTransform;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.UseDuration;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(UseDuration.class)
public abstract class UseDurationMixin {

    @Shadow
    @Final
    private boolean remaining;

    @ModifyReturnValue(method = "get", at = @At("RETURN"))
    private float krs$legacyBowPullIcon(float original, ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
        if (this.remaining
                || !LegacyItemTransform.isExtractingFirstPerson()
                || !stack.is(Items.BOW)
                || !ModuleManager.getModuleState(Camera.class)
                || !Camera.oldItemPosition.get())
            return original;

        if (original >= 18.0F)
            return original;

        if (original >= 14.0F)
            return 13.0F;

        return Math.min(original, 12.0F);
    }
}
