package com.instrumentalist.mixin.injector;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.SwingState.class)
public interface SwingStateAccessor {
    @Accessor("animation")
    float krs$getAnimation();

    @Invoker("start")
    void krs$invokeStart(InteractionHand hand, SwingAnimation animation, int durationTicks);
}
