package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.screen.CustomTitleScreen;
import com.instrumentalist.krs.screen.NanoVGClickGuiScreen;
import com.instrumentalist.krs.utils.GuiInputBlocker;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.nvgu.NVGU;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

@Mixin(Screen.class)
public abstract class ScreenMixin {

    @Unique
    private static final Consumer<NVGU> KRS_NOTIFICATION_RENDERER = vg -> Client.notificationManager.renderNotifications(vg);

    @Inject(method = "init(II)V", at = @At("RETURN"))
    private void krs$resetKeyboardInputType(int width, int height, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getLastInputType().isKeyboard() && GuiInputBlocker.shouldBlockKeyboardNavigation((Screen) (Object) this))
            minecraft.setLastInputType(InputType.MOUSE);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void krs$blockKeyboardNavigation(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (event.isEscape() || !GuiInputBlocker.shouldBlockKeyboardNavigation((Screen) (Object) this))
            return;

        int shortcut = event.shortcutKey();
        if (event.isSelection() || event.isCycleFocus() || event.isLeft() || event.isRight() || event.isUp() || event.isDown()
                || shortcut == 9 || shortcut == 1073741903 || shortcut == 1073741904 || shortcut == 1073741905 || shortcut == 1073741906)
            cir.setReturnValue(false);
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("TAIL"))
    private void krs$renderMenuNotifications(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        Object self = this;
        if (minecraft.level != null || Client.nanoVgManager == null || Client.notificationManager == null)
            return;
        if (self != minecraft.gui.screen() || self instanceof CustomTitleScreen || self instanceof NanoVGClickGuiScreen)
            return;

        Client.nanoVgManager.load(KRS_NOTIFICATION_RENDERER);
    }

    @WrapMethod(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V")
    private void blockRenderMouseWhenImguiCaptures(GuiGraphicsExtractor graphics, Operation<Void> original) {
        if (GuiInputBlocker.shouldBlockMinecraftMouse())
            graphics.extractWithoutMouse(() -> original.call(graphics));
        else
            original.call(graphics);
    }

    @ModifyReturnValue(method = "isMouseOver(DD)Z", at = @At("RETURN"))
    private boolean blockScreenHoverWhenImguiCaptures(boolean original) {
        return original && !GuiInputBlocker.shouldBlockMinecraftMouse();
    }
}
