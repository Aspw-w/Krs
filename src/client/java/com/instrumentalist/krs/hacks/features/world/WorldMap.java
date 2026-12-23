package com.instrumentalist.krs.hacks.features.world;

import com.instrumentalist.krs.events.features.KeyboardEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.screen.MapScreen;
import com.instrumentalist.krs.utils.input.Keys;

public class WorldMap extends Module {

    public WorldMap() {
        super("World Map", ModuleCategory.World, Keys.KEY_HOME, false, false);
    }

    @Override
    public String description() {
        return "HOME = Code 74 (Default)";
    }

    @Override
    public boolean isBindable() {
        return true;
    }

    @Override
    public boolean isLocked() {
        return true;
    }

    @Override
    public void onKey(KeyboardEvent event) {
        if (mc.player == null || mc.level == null || event.key != key || event.action != Keys.PRESS) return;

        if (mc.gui.screen() instanceof MapScreen screen)
            screen.onClose();
        else if (mc.gui.screen() == null)
            mc.gui.setScreen(new MapScreen(mc.level, mc.player.getX(), mc.player.getZ()));
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
