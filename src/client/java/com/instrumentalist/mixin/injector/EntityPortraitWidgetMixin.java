package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.render.GuiEntityRenderGuard;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(EntityPortraitWidget.class)
public abstract class EntityPortraitWidgetMixin {

    @WrapMethod(method = "extractEntityInInventoryFollowsMouse(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIIFFLnet/minecraft/world/entity/Entity;)V")
    private static void krs$guardInventoryEntityExtract(
            GuiGraphicsExtractor extractor,
            int x0,
            int y0,
            int x1,
            int y1,
            float scale,
            float extraY,
            Entity entity,
            Operation<Void> original
    ) {
        GuiEntityRenderGuard.run(() -> original.call(extractor, x0, y0, x1, y1, scale, extraY, entity));
    }
}
