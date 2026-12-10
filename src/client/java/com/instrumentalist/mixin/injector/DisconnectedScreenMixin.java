package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.utils.ConnectionDetailsPanel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(DisconnectedScreen.class)
public abstract class DisconnectedScreenMixin extends Screen {

    @Shadow
    @Final
    private DisconnectionDetails details;

    protected DisconnectedScreenMixin(Component title) {
        super(title);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        super.extractRenderState(context);

        if (Client.nanoVgManager == null || !ConnectionDetailsPanel.hasSnapshot())
            return;

        boolean hideAddress = minecraft != null && minecraft.options != null && minecraft.options.hideServerAddress;
        Component reason = details == null ? null : details.reason();
        Client.nanoVgManager.load(vg -> ConnectionDetailsPanel.renderDisconnected(vg, hideAddress, reason));
    }
}
