package com.instrumentalist.krs.utils.render;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class TexturePixels {
    private static final Map<Identifier, NativeImage> PIXELS = new ConcurrentHashMap<>();

    private TexturePixels() {
    }

    public static void put(Identifier identifier, NativeImage image) {
        NativeImage previous = PIXELS.put(identifier, image);
        if (previous != null && previous != image)
            previous.close();
    }

    public static void putCopy(Identifier identifier, NativeImage image) {
        NativeImage copy = new NativeImage(image.format(), image.getWidth(), image.getHeight(), false);
        copy.copyFrom(image);
        put(identifier, copy);
    }

    public static NativeImage get(Identifier identifier) {
        return PIXELS.get(identifier);
    }

    public static void remove(Identifier identifier) {
        NativeImage previous = PIXELS.remove(identifier);
        if (previous != null)
            previous.close();
    }
}
