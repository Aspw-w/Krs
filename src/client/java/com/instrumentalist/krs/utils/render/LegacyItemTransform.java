package com.instrumentalist.krs.utils.render;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

public final class LegacyItemTransform {
    private static final Matrix4f transform = new Matrix4f();
    private static boolean active;
    private static boolean extractingFirstPerson;

    private LegacyItemTransform() {
    }

    public static void setExtractingFirstPerson(boolean value) {
        extractingFirstPerson = value;
    }

    public static boolean isExtractingFirstPerson() {
        return extractingFirstPerson;
    }

    public static void set(Matrix4fc matrix) {
        transform.set(matrix);
        active = true;
    }

    public static void clear() {
        active = false;
    }

    public static boolean isActive() {
        return active;
    }

    public static Matrix4fc get() {
        return transform;
    }
}
