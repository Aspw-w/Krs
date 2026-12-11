package com.instrumentalist.krs.hacks.features.world;

import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.utils.input.Keys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.SectionPos;

public class NoLoadingDelay extends Module {
    private static volatile boolean enabled;

    public NoLoadingDelay() {
        super("No Loading Delay", ModuleCategory.World, Keys.KEY_UNKNOWN, true, false);
    }

    @Override
    public void onEnable() {
        enabled = true;
    }

    @Override
    public void onDisable() {
        enabled = false;
    }

    public static boolean isActive() {
        return enabled;
    }

    public static boolean isHiddenLoading() {
        if (!enabled || mc.player == null)
            return false;
        ClientPacketListener connection = mc.getConnection();
        return connection != null && !connection.hasClientLoaded();
    }

    public static boolean consumeInputWhileLoading() {
        if (!isHiddenLoading())
            return false;
        for (KeyMapping keyMapping : mc.options.keyMappings) {
            while (keyMapping.consumeClick()) {
            }
        }
        return true;
    }

    public static boolean isPlayerChunkReceived() {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || player.level() != level)
            return false;
        return level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(player.getBlockX()), SectionPos.blockToSectionCoord(player.getBlockZ()));
    }
}
