package com.instrumentalist.krs.utils.render;

public final class FirstPersonItemScale {
    private static float scale = 1.0F;

    private FirstPersonItemScale() {
    }

    public static void set(float value) {
        scale = value;
    }

    public static void reset() {
        scale = 1.0F;
    }

    public static float get() {
        return scale;
    }
}
