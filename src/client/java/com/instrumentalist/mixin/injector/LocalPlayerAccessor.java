package com.instrumentalist.mixin.injector;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LocalPlayer.class)
public interface LocalPlayerAccessor {
    @Accessor("lastSentInput")
    void krs$setLastSentInput(Input input);

    @Invoker("isSprintingPossible")
    boolean krs$invokeIsSprintingPossible(boolean isFlying);

    @Invoker("isSlowDueToUsingItem")
    boolean krs$invokeIsSlowDueToUsingItem();
}
