package com.instrumentalist.krs.utils.render.vulkan;

import com.instrumentalist.krs.utils.render.GraphicsApiCompatibility;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.joml.Vector4f;
import org.slf4j.Logger;

import java.util.EnumMap;
import java.util.Map;

public final class VulkanCachedLayer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long MAX_FRAME_SAMPLE_NANOS = 100_000_000L;
    private static final float ENTER_LAYER_RATIO = 0.7f;
    private static final float LEAVE_LAYER_RATIO = 0.9f;
    private static final Vector4f TRANSPARENT = new Vector4f(0f, 0f, 0f, 0f);
    private static final Map<GraphicsApiCompatibility.Layer, VulkanCachedLayer> LAYERS = new EnumMap<>(GraphicsApiCompatibility.Layer.class);

    private GpuTexture colorTexture;
    private GpuTextureView colorView;
    private int width;
    private int height;
    private boolean failed;
    private boolean valid;
    private boolean empty = true;
    private int drawnLeft;
    private int drawnTop;
    private int drawnRight;
    private int drawnBottom;
    private boolean layerMode;
    private long lastFrameNanos;
    private float averageFrameNanos;
    private long nextRenderNanos;

    private VulkanCachedLayer() {
    }

    public static void render(GraphicsApiCompatibility.Layer layer, Runnable renderer, Runnable discard) {
        LAYERS.computeIfAbsent(layer, ignored -> new VulkanCachedLayer()).render(renderer, discard);
    }

    public static void destroyAll() {
        for (VulkanCachedLayer layer : LAYERS.values())
            layer.destroy();
        LAYERS.clear();
    }

    private void render(Runnable renderer, Runnable discard) {
        long now = System.nanoTime();
        boolean useLayer = updateMode(now);
        VulkanUiTarget.Target main = VulkanUiTarget.current();
        if (failed || !useLayer || main == null || main.layered()) {
            valid = false;
            renderer.run();
            return;
        }

        try {
            renderLayered(main, renderer, discard, now);
        } catch (RuntimeException exception) {
            failed = true;
            valid = false;
            if (discard != null)
                discard.run();
            LOGGER.error("Disabled a cached Vulkan NanoVG layer after a rendering failure", exception);
        }
    }

    private void renderLayered(VulkanUiTarget.Target main, Runnable renderer, Runnable discard, long now) {
        GpuDevice device = RenderSystem.getDevice();
        boolean resized = ensureTexture(device, main.width(), main.height());
        boolean redraw = resized || !valid || now >= nextRenderNanos;

        if (redraw) {
            VulkanUiPasses.closePending();
            device.createCommandEncoder().clearColorTexture(colorTexture, TRANSPARENT);
            valid = false;
            empty = true;
            VulkanUiPasses.beginTracking(colorView);
            try {
                VulkanUiTarget.runInto(new VulkanUiTarget.Target(colorTexture, colorView, width, height, main.colorTexture()), renderer);
            } finally {
                VulkanUiPasses.closePending();
                int[] bounds = VulkanUiPasses.endTracking();
                drawnLeft = bounds[0];
                drawnTop = bounds[1];
                drawnRight = bounds[2];
                drawnBottom = bounds[3];
            }
            empty = drawnRight <= drawnLeft || drawnBottom <= drawnTop;
            valid = true;
            scheduleNextRender(now);
        } else if (discard != null) {
            discard.run();
        }

        if (empty)
            return;
        RenderPassDescriptor.Builder builder = RenderPassDescriptor.builder(() -> "Krs cached NanoVG layer", RenderPassLayouts.COLOR_ONLY);
        builder.withAttachment(main.colorView());
        RenderPass.RenderArea area = new RenderPass.RenderArea(drawnLeft, height - drawnBottom, drawnRight - drawnLeft, drawnBottom - drawnTop);
        CommandEncoder encoder = device.createCommandEncoder();
        try (RenderPass pass = encoder.createRenderPass(builder.build(area))) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(VulkanUiEffects.LAYER_OVER_PIPELINE, pass.activeSubpass()));
            pass.setUniform("InSampler", colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }

    private boolean updateMode(long now) {
        if (lastFrameNanos != 0L) {
            long sample = Math.min(MAX_FRAME_SAMPLE_NANOS, now - lastFrameNanos);
            averageFrameNanos = averageFrameNanos == 0f ? sample : averageFrameNanos * 0.95f + sample * 0.05f;
        }
        lastFrameNanos = now;

        if (averageFrameNanos == 0f)
            return layerMode = false;

        long interval = GraphicsApiCompatibility.displayRefreshIntervalNanos(now);
        if (layerMode)
            layerMode = averageFrameNanos < interval * LEAVE_LAYER_RATIO;
        else
            layerMode = averageFrameNanos < interval * ENTER_LAYER_RATIO;
        return layerMode;
    }

    private void scheduleNextRender(long now) {
        long interval = GraphicsApiCompatibility.displayRefreshIntervalNanos(now);
        long next = nextRenderNanos;
        if (next == 0L || now - next > interval * 4L) {
            nextRenderNanos = now + interval;
            return;
        }

        do {
            next += interval;
        } while (next <= now);
        nextRenderNanos = next;
    }

    private boolean ensureTexture(GpuDevice device, int targetWidth, int targetHeight) {
        if (colorTexture != null && !colorTexture.isClosed() && width == targetWidth && height == targetHeight)
            return false;

        destroy();
        colorTexture = device.createTexture(
                "Krs cached NanoVG layer",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC,
                GpuFormat.RGBA8_UNORM,
                targetWidth,
                targetHeight,
                1,
                1
        );
        colorView = device.createTextureView(colorTexture);
        width = targetWidth;
        height = targetHeight;
        valid = false;
        return true;
    }

    private void destroy() {
        VulkanUiPasses.closePending();
        if (colorView != null)
            colorView.close();
        if (colorTexture != null)
            colorTexture.close();
        colorView = null;
        colorTexture = null;
        valid = false;
    }
}
