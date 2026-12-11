package com.instrumentalist.krs.utils.render;

import com.instrumentalist.krs.hacks.features.world.NoLoadingDelay;
import com.instrumentalist.krs.utils.IMinecraft;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;

import org.lwjgl.sdl.SDLMouse;

import java.lang.ref.WeakReference;

public final class LoadingSnapshot implements IMinecraft {
    private static final long MAX_SHOW_NANOS = 30_000_000_000L;

    private static GpuTexture texture;
    private static GpuTextureView textureView;
    private static long capturedNanos;
    private static WeakReference<ClientLevel> capturedLevel = new WeakReference<>(null);
    private static boolean cursorHidden;

    private LoadingSnapshot() {
    }

    public static void capture() {
        if (!NoLoadingDelay.isActive() || mc.level == null)
            return;

        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        GpuTexture source = target == null ? null : target.getColorTexture();
        if (source == null || source.isClosed())
            return;

        int width = source.getWidth(0);
        int height = source.getHeight(0);
        GpuDevice device = RenderSystem.getDevice();
        if (texture == null || texture.isClosed() || texture.getWidth(0) != width || texture.getHeight(0) != height
                || texture.getFormat() != source.getFormat()) {
            release();
            texture = device.createTexture("Krs loading snapshot", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    source.getFormat(), width, height, 1, 1);
            textureView = device.createTextureView(texture);
        }
        device.createCommandEncoder().copyTextureToTexture(source, texture, 0, 0, 0, 0, 0, width, height);
        capturedNanos = System.nanoTime();
        capturedLevel = new WeakReference<>(mc.level);
        updateCursor(true);
    }

    public static boolean isShowing() {
        return NoLoadingDelay.isActive() && textureView != null && !texture.isClosed()
                && (mc.level == null || mc.level == capturedLevel.get())
                && System.nanoTime() - capturedNanos < MAX_SHOW_NANOS;
    }

    public static void draw(GuiGraphicsExtractor graphics) {
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        graphics.fill(0, 0, width, height, 0xFF000000);
        graphics.blit(textureView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                0, 0, width, height, 0.0F, 1.0F, 1.0F, 0.0F);
    }

    public static void sync() {
        if (texture == null)
            return;
        if (!NoLoadingDelay.isActive() || mc.level != null && mc.level != capturedLevel.get()
                || System.nanoTime() - capturedNanos >= MAX_SHOW_NANOS)
            release();
    }

    public static void updateCursor(boolean hide) {
        if (hide == cursorHidden)
            return;
        cursorHidden = hide;
        if (hide)
            SDLMouse.SDL_HideCursor();
        else
            SDLMouse.SDL_ShowCursor();
    }

    private static void release() {
        if (textureView != null)
            textureView.close();
        if (texture != null)
            texture.close();
        textureView = null;
        texture = null;
        capturedLevel = new WeakReference<>(null);
    }
}
