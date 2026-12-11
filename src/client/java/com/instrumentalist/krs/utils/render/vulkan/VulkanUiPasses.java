package com.instrumentalist.krs.utils.render.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.RenderPassLayouts;

public final class VulkanUiPasses {
    static final RenderPassLayout STENCIL_LAYOUT = RenderPassLayout.simple("Krs UI stencil", GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT_S8_UINT);

    private static RenderPass pending;
    private static GpuTextureView pendingColor;
    private static GpuTextureView pendingStencil;
    private static int scopeDepth;
    private static GpuTextureView trackedColor;
    private static final int[] trackedBounds = new int[4];

    private VulkanUiPasses() {
    }

    public static void enterScope() {
        scopeDepth++;
    }

    public static void exitScope() {
        if (scopeDepth > 0)
            scopeDepth--;
        if (scopeDepth == 0)
            closePending();
    }

    public static void closePending() {
        RenderPass pass = pending;
        if (pass == null)
            return;
        pending = null;
        pendingColor = null;
        pendingStencil = null;
        pass.close();
    }

    static void release() {
        if (scopeDepth == 0)
            closePending();
    }

    static RenderPass color(VulkanUiTarget.Target target, int left, int top, int right, int bottom) {
        return begin(target, null, left, top, right, bottom);
    }

    static RenderPass begin(VulkanUiTarget.Target target, GpuTextureView stencil, int left, int top, int right, int bottom) {
        markDrawn(target, left, top, right, bottom);
        GpuTextureView color = target.colorView();
        if (pending != null && pendingColor == color && (stencil == null || pendingStencil == stencil))
            return pending;

        closePending();
        RenderPassDescriptor.Builder builder = RenderPassDescriptor.builder(() -> "Krs UI", stencil != null ? STENCIL_LAYOUT : RenderPassLayouts.COLOR_ONLY);
        builder.withAttachment(color);
        if (stencil != null)
            builder.withAttachmentDontStore(stencil, 1.0f, (byte) 0);
        RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(builder.build());
        pending = pass;
        pendingColor = color;
        pendingStencil = stencil;
        return pass;
    }

    static void beginTracking(GpuTextureView color) {
        trackedColor = color;
        trackedBounds[0] = 0;
        trackedBounds[1] = 0;
        trackedBounds[2] = 0;
        trackedBounds[3] = 0;
    }

    static int[] endTracking() {
        trackedColor = null;
        return trackedBounds;
    }

    private static void markDrawn(VulkanUiTarget.Target target, int left, int top, int right, int bottom) {
        if (trackedColor == null || trackedColor != target.colorView())
            return;
        int clampedLeft = Math.clamp(left, 0, target.width());
        int clampedTop = Math.clamp(top, 0, target.height());
        int clampedRight = Math.clamp(right, 0, target.width());
        int clampedBottom = Math.clamp(bottom, 0, target.height());
        if (clampedRight <= clampedLeft || clampedBottom <= clampedTop)
            return;
        int[] bounds = trackedBounds;
        if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) {
            bounds[0] = clampedLeft;
            bounds[1] = clampedTop;
            bounds[2] = clampedRight;
            bounds[3] = clampedBottom;
            return;
        }
        bounds[0] = Math.min(bounds[0], clampedLeft);
        bounds[1] = Math.min(bounds[1], clampedTop);
        bounds[2] = Math.max(bounds[2], clampedRight);
        bounds[3] = Math.max(bounds[3], clampedBottom);
    }

    static int pixelFloor(float value, float scale) {
        if (!Float.isFinite(value))
            return value > 0f ? Integer.MAX_VALUE / 2 : Integer.MIN_VALUE / 2;
        return (int) Math.clamp((long) Math.floor(value * scale) - 2L, Integer.MIN_VALUE / 2, Integer.MAX_VALUE / 2);
    }

    static int pixelCeil(float value, float scale) {
        if (!Float.isFinite(value))
            return value < 0f ? Integer.MIN_VALUE / 2 : Integer.MAX_VALUE / 2;
        return (int) Math.clamp((long) Math.ceil(value * scale) + 2L, Integer.MIN_VALUE / 2, Integer.MAX_VALUE / 2);
    }
}
