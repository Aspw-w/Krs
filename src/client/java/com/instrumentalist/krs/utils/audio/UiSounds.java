package com.instrumentalist.krs.utils.audio;

import com.instrumentalist.krs.configs.ConfigManager;
import com.instrumentalist.krs.utils.IMinecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

public final class UiSounds implements IMinecraft {

    private static final SoundEvent CLICK = event("ui.click");
    private static final SoundEvent MODULE_ON = event("ui.module_on");
    private static final SoundEvent MODULE_OFF = event("ui.module_off");
    private static final float VOLUME = 0.5f;

    private UiSounds() {
    }

    public static void playClick() {
        play(CLICK);
    }

    public static void playModuleToggle(boolean enabled) {
        play(enabled ? MODULE_ON : MODULE_OFF);
    }

    private static void play(SoundEvent sound) {
        if (mc == null || !ConfigManager.isToggleSoundsEnabled())
            return;

        mc.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), 1f, VOLUME));
    }

    private static SoundEvent event(String path) {
        return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("krs", path));
    }
}
