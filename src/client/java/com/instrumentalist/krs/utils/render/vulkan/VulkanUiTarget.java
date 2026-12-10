package com.instrumentalist.krs.utils.render.vulkan;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;

public final class VulkanUiTarget {
    private static Target override;

    private VulkanUiTarget() {
    }

    public static Target current() {
        if (override != null)
            return override;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gameRenderer == null)
            return null;
        RenderTarget target = minecraft.gameRenderer.mainRenderTarget();
        if (target == null || target.width <= 0 || target.height <= 0
                || target.getColorTexture() == null || target.getColorTextureView() == null)
            return null;
        return new Target(target.getColorTexture(), target.getColorTextureView(), target.width, target.height, null);
    }

    public static void runInto(Target target, Runnable renderer) {
        Target previous = override;
        override = target;
        try {
            renderer.run();
        } finally {
            override = previous;
        }
    }

    public record Target(GpuTexture colorTexture, GpuTextureView colorView, int width, int height, GpuTexture backdropTexture) {
        public boolean layered() {
            return backdropTexture != null;
        }
    }
}
