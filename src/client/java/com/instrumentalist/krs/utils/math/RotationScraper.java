package com.instrumentalist.krs.utils.math;

import net.minecraft.client.Minecraft;

public final class RotationScraper {
    public static final RotationScraper INSTANCE = new RotationScraper();

    public final Minecraft mc = Minecraft.getInstance();

    private RotationScraper() {
    }

    public float simpleSnap(float yaw) {
        return Math.round(yaw / 45.0f) * 45.0f;
    }
}
