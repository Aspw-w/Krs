package com.instrumentalist.krs.utils.math;

import java.text.DecimalFormat;

public final class Interpolation {
    public static final Interpolation INSTANCE = new Interpolation();

    private DecimalFormat decimalFormat = new DecimalFormat("#.##");

    private Interpolation() {
    }

    public DecimalFormat getDecimalFormat() {
        return decimalFormat;
    }

    public float lerpWithTime(float start, float end, float delta, float deltaTime) {
        return start + (delta * deltaTime) * (end - start);
    }

    public float lerp(float start, float end, float delta) {
        return start + delta * (end - start);
    }
}
