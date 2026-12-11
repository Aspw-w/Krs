package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.features.render.Interface;
import com.instrumentalist.krs.utils.render.VanillaHudStyle;
import com.mojang.datafixers.util.Pair;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(DebugGroupContents.class)
public class DebugGroupContentsMixin {

    @Inject(method = "extract", at = @At("HEAD"), cancellable = true)
    private void krs$styledDebugLines(GuiGraphicsExtractor graphics, int top, Font font, DebugColumn.Side side, int scaledScreenWidth, CallbackInfoReturnable<Rect2i> cir) {
        if (!Interface.styleDebugScreen())
            return;

        DebugGroupContents contents = (DebugGroupContents) (Object) this;
        if (!contents.customRenderers().isEmpty())
            return;

        List<String> lines = new ArrayList<>();
        String title = contents.group().title().getString();
        if (!title.isEmpty())
            lines.add(title);
        for (Pair<String, Component> fact : contents.facts())
            lines.add(fact.getFirst() + ": " + fact.getSecond().getString());
        lines.addAll(contents.lines());

        boolean alignLeft = side == DebugColumn.Side.LEFT;
        graphics.pose().pushMatrix();
        graphics.pose().translate(0.0F, top - 2.0F);
        boolean styled = VanillaHudStyle.debugLines(graphics, lines, alignLeft, scaledScreenWidth);
        graphics.pose().popMatrix();
        if (!styled)
            return;

        int fullWidth = lines.stream().mapToInt(font::width).max().orElse(0);
        int fullHeight = lines.size() * 9;
        int left = alignLeft ? 3 : scaledScreenWidth - 3 - fullWidth;
        cir.setReturnValue(new Rect2i(left, top, fullWidth, fullHeight));
    }
}
