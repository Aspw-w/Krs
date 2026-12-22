package com.instrumentalist.krs.utils.render.vulkan;

import com.instrumentalist.krs.utils.render.Shader2DRenderer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.BlendOp;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;
import org.nvgu.util.GlyphAtlas;

import java.awt.Color;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Optional;

public final class VulkanUiEffects {
    private static final int BATCH_SIZE = 64;
    private static final int EFFECT_UBO_BYTES = 16 + BATCH_SIZE * 16 * 8;
    private static final int CONNECTED_UBO_BYTES = 16 * 6 + BATCH_SIZE * 16 * 2;
    private static final int INDICATOR_UBO_BYTES = 16 + BATCH_SIZE * 16 * 3;
    private static final int BLUR_UBO_BYTES = 32;
    private static final int GLYPH_UBO_BYTES = 16;
    private static final int GLYPH_INSTANCE_BYTES = 64;
    private static final float SHADOW_STRENGTH = 1.9f;
    private static final int HUD_BLUR_BASE_DOWNSCALE = 2;

    private static final BlendFunction EFFECT_BLEND = new BlendFunction(
            BlendFactor.SRC_ALPHA, BlendFactor.ONE_MINUS_SRC_ALPHA, BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_ALPHA
    );
    private static final BlendFunction MAX_BLEND = new BlendFunction(BlendFactor.ONE, BlendFactor.ONE, BlendOp.MAX);

    private static final BindGroupLayout BLUR_GROUP = BindGroupLayout.builder()
            .withUniform("KrsBlur", UniformType.UNIFORM_BUFFER)
            .withUniform("BlurSource", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
    private static final BindGroupLayout EFFECT_GROUP = BindGroupLayout.builder()
            .withUniform("KrsEffect", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout ROUNDED_BLUR_GROUP = BindGroupLayout.builder()
            .withUniform("KrsEffect", UniformType.UNIFORM_BUFFER)
            .withUniform("BlurTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
    private static final BindGroupLayout GLASS_GROUP = BindGroupLayout.builder()
            .withUniform("KrsEffect", UniformType.UNIFORM_BUFFER)
            .withUniform("BgTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GlassBlurTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("OccluderTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
    private static final BindGroupLayout CONNECTED_MASK_GROUP = BindGroupLayout.builder()
            .withUniform("KrsEffect", UniformType.UNIFORM_BUFFER)
            .withUniform("KrsConnectedGlass", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout CONNECTED_GROUP = BindGroupLayout.builder()
            .withUniform("KrsEffect", UniformType.UNIFORM_BUFFER)
            .withUniform("KrsConnectedGlass", UniformType.UNIFORM_BUFFER)
            .withUniform("BgTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GlassBlurTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("OccluderTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
    private static final BindGroupLayout INDICATOR_GROUP = BindGroupLayout.builder()
            .withUniform("KrsIndicator", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout GLYPH_GROUP = BindGroupLayout.builder()
            .withUniform("KrsGlyph", UniformType.UNIFORM_BUFFER)
            .withUniform("GlyphAtlasTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
    private static final VertexFormat GLYPH_FORMAT = VertexFormat.builder(1)
            .addAttribute("GlyphRect", GpuFormat.RGBA32_FLOAT)
            .addAttribute("GlyphUv", GpuFormat.RGBA32_FLOAT)
            .addAttribute("GlyphColor", GpuFormat.RGBA32_FLOAT)
            .addAttribute("GlyphClip", GpuFormat.RGBA32_FLOAT)
            .build();

    private static final RenderPipeline BLUR_PIPELINE = RenderPipeline.builder()
            .withLocation(location("pipeline/ui_blur"))
            .withVertexShader("core/screentriangle")
            .withFragmentShader(location("core/krs_ui_blur"))
            .withBindGroupLayout(BLUR_GROUP)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();
    static final RenderPipeline LAYER_OVER_PIPELINE = RenderPipeline.builder()
            .withLocation(location("pipeline/ui_layer_over"))
            .withVertexShader("core/screentriangle")
            .withFragmentShader("core/blit_screen")
            .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();
    private static final RenderPipeline ROUNDED_BLUR_PIPELINE = rectPipeline("pipeline/ui_rounded_blur", "core/krs_ui_rounded_blur", ROUNDED_BLUR_GROUP, EFFECT_BLEND, false);
    private static final RenderPipeline SHADOW_PIPELINE = rectPipeline("pipeline/ui_shadow", "core/krs_ui_shadow", EFFECT_GROUP, EFFECT_BLEND, false);
    private static final RenderPipeline GLASS_MASK_PIPELINE = rectPipeline("pipeline/ui_glass_mask", "core/krs_ui_glass", EFFECT_GROUP, MAX_BLEND, true);
    private static final RenderPipeline GLASS_PIPELINE = rectPipeline("pipeline/ui_glass", "core/krs_ui_glass", GLASS_GROUP, EFFECT_BLEND, false);
    private static final RenderPipeline CONNECTED_MASK_PIPELINE = rectPipeline("pipeline/ui_connected_glass_mask", "core/krs_ui_connected_glass", CONNECTED_MASK_GROUP, MAX_BLEND, true);
    private static final RenderPipeline CONNECTED_PIPELINE = rectPipeline("pipeline/ui_connected_glass", "core/krs_ui_connected_glass", CONNECTED_GROUP, EFFECT_BLEND, false);
    private static final RenderPipeline INDICATOR_PIPELINE = RenderPipeline.builder()
            .withLocation(location("pipeline/ui_indicator"))
            .withVertexShader(location("core/krs_ui_indicator"))
            .withFragmentShader(location("core/krs_ui_indicator"))
            .withBindGroupLayout(INDICATOR_GROUP)
            .withColorTargetState(new ColorTargetState(EFFECT_BLEND))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .build();
    private static final RenderPipeline GLYPH_PIPELINE = RenderPipeline.builder()
            .withLocation(location("pipeline/ui_glyph"))
            .withVertexShader(location("core/krs_ui_glyph"))
            .withFragmentShader(location("core/krs_ui_glyph"))
            .withBindGroupLayout(GLYPH_GROUP)
            .withVertexBinding(0, GLYPH_FORMAT)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .build();

    private static final ByteBuffer EFFECT_DATA = MemoryUtil.memCalloc(EFFECT_UBO_BYTES).order(ByteOrder.nativeOrder());
    private static final ByteBuffer CONNECTED_DATA = MemoryUtil.memCalloc(CONNECTED_UBO_BYTES).order(ByteOrder.nativeOrder());
    private static final ByteBuffer INDICATOR_DATA = MemoryUtil.memCalloc(INDICATOR_UBO_BYTES).order(ByteOrder.nativeOrder());
    private static final ByteBuffer SMALL_DATA = MemoryUtil.memCalloc(BLUR_UBO_BYTES).order(ByteOrder.nativeOrder());

    private static GpuTexture sourceTexture;
    private static GpuTextureView sourceView;
    private static GpuTexture pingTexture;
    private static GpuTextureView pingView;
    private static GpuTexture pongTexture;
    private static GpuTextureView pongView;
    private static GpuTexture occluderTexture;
    private static GpuTextureView occluderView;

    private static final int BACKDROP_MARGIN = 128;
    private static final int BLUR_REGION_LIMIT = 8;
    private static final int[] neededRegions = new int[BLUR_REGION_LIMIT * 4];
    private static final int[] blurredRegions = new int[BLUR_REGION_LIMIT * 4];
    private static int neededRegionCount;
    private static int blurredRegionCount;
    private static int nextBlurredRegion;
    private static boolean sourceCaptured;
    private static float boundsScaleX;
    private static float boundsScaleY;
    private static int boundsWidth;
    private static int boundsHeight;
    private static float drawMinX;
    private static float drawMinY;
    private static float drawMaxX;
    private static float drawMaxY;
    private static boolean blurCacheValid;
    private static boolean occluderCleared;
    private static int cachedWidth;
    private static int cachedHeight;
    private static float cachedBlurRadius = -1f;

    private VulkanUiEffects() {
    }

    private static Identifier location(String path) {
        return Identifier.fromNamespaceAndPath("krs", path);
    }

    private static RenderPipeline rectPipeline(String name, String fragment, BindGroupLayout group, BlendFunction blend, boolean maskPass) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(location(name))
                .withVertexShader(location("core/krs_ui_rect"))
                .withFragmentShader(location(fragment))
                .withBindGroupLayout(group)
                .withColorTargetState(new ColorTargetState(blend))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false);
        if (maskPass)
            builder.withShaderDefine("MASK_PASS");
        return builder.build();
    }

    public static boolean isActive() {
        return VulkanNanoVG.isActive();
    }

    public static void beginFrame() {
        sourceCaptured = false;
        blurCacheValid = false;
        occluderCleared = false;
    }

    public static void invalidateBackdrop() {
        beginFrame();
        cachedWidth = 0;
        cachedHeight = 0;
        cachedBlurRadius = -1f;
    }

    private static RenderPass mainPass(VulkanUiTarget.Target target, float frameWidth, float frameHeight) {
        float scaleX = target.width() / frameWidth;
        float scaleY = target.height() / frameHeight;
        return VulkanUiPasses.color(target,
                VulkanUiPasses.pixelFloor(drawMinX, scaleX), VulkanUiPasses.pixelFloor(drawMinY, scaleY),
                VulkanUiPasses.pixelCeil(drawMaxX, scaleX), VulkanUiPasses.pixelCeil(drawMaxY, scaleY));
    }

    private static void resetDrawBounds() {
        drawMinX = Float.POSITIVE_INFINITY;
        drawMinY = Float.POSITIVE_INFINITY;
        drawMaxX = Float.NEGATIVE_INFINITY;
        drawMaxY = Float.NEGATIVE_INFINITY;
    }

    private static void includeDrawBounds(float minX, float minY, float maxX, float maxY) {
        drawMinX = Math.min(drawMinX, minX);
        drawMinY = Math.min(drawMinY, minY);
        drawMaxX = Math.max(drawMaxX, maxX);
        drawMaxY = Math.max(drawMaxY, maxY);
    }

    private static GpuSampler linear() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    private static int alignment(GpuDevice device) {
        return Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
    }

    private static GpuBufferSlice upload(CommandEncoder encoder, GpuDevice device, ByteBuffer data, int bytes) {
        return encoder.transientMemory().uploadGpu(MemoryUtil.memByteBuffer(MemoryUtil.memAddress(data), bytes), alignment(device), GpuBuffer.USAGE_UNIFORM);
    }

    public static void drawEffects(float frameWidth, float frameHeight,
                                   List<Shader2DRenderer.BlurRequest> blurRequests,
                                   List<Shader2DRenderer.ShadowRequest> shadowRequests,
                                   List<Shader2DRenderer.GlassRequest> glassRequests,
                                   List<Shader2DRenderer.ConnectedGlassRequest> connectedGlassRequests) {
        if (frameWidth <= 0f || frameHeight <= 0f)
            return;
        VulkanUiTarget.Target target = VulkanUiTarget.current();
        if (target == null)
            return;

        try {
            if (glassRequests != null && !glassRequests.isEmpty())
                drawGlass(frameWidth, frameHeight, target, glassRequests);
            if (connectedGlassRequests != null && !connectedGlassRequests.isEmpty())
                drawConnectedGlass(frameWidth, frameHeight, target, connectedGlassRequests);
            if (blurRequests != null && !blurRequests.isEmpty())
                drawBlur(frameWidth, frameHeight, target, blurRequests);
            if (shadowRequests != null && !shadowRequests.isEmpty())
                drawShadows(frameWidth, frameHeight, target, shadowRequests);
        } finally {
            VulkanUiPasses.release();
        }
    }

    private static void drawBlur(float frameWidth, float frameHeight, VulkanUiTarget.Target target, List<Shader2DRenderer.BlurRequest> requests) {
        int requestIndex = 0;
        while (requestIndex < requests.size()) {
            Shader2DRenderer.BlurRequest request = requests.get(requestIndex);
            if (!isDrawableBlur(request)) {
                requestIndex++;
                continue;
            }

            float blurRadius = clamp(request.blurRadius, 0f, 24f);
            resetBounds(target, frameWidth, frameHeight);
            for (int index = requestIndex, size = requests.size(); index < size; index++) {
                Shader2DRenderer.BlurRequest candidate = requests.get(index);
                if (isDrawableBlur(candidate) && Math.abs(clamp(candidate.blurRadius, 0f, 24f) - blurRadius) <= 0.001f)
                    includeBounds(candidate.x, candidate.y, candidate.width, candidate.height);
            }
            ensureBackground(target, blurRadius);
            clearEffectData(frameWidth, frameHeight);
            int batchCount = 0;
            while (requestIndex < requests.size() && batchCount < BATCH_SIZE) {
                Shader2DRenderer.BlurRequest next = requests.get(requestIndex);
                if (!isDrawableBlur(next)) {
                    requestIndex++;
                    continue;
                }
                if (Math.abs(clamp(next.blurRadius, 0f, 24f) - blurRadius) > 0.001f)
                    break;
                putEffectVector(0, batchCount, next.x, next.y, next.width, next.height);
                putEffectVector(1, batchCount, next.x, next.y, next.width, next.height);
                putEffectVector(2, batchCount, next.radius, clamp(next.alpha, 0f, 1f), 0f, 0f);
                batchCount++;
                requestIndex++;
            }
            if (batchCount <= 0)
                continue;

            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            GpuBufferSlice slice = upload(encoder, device, EFFECT_DATA, EFFECT_UBO_BYTES);
            RenderPass pass = mainPass(target, frameWidth, frameHeight);
            pass.setPipeline(RenderSystem.getCompiledPipeline(ROUNDED_BLUR_PIPELINE, pass.activeSubpass()));
            pass.setUniform("KrsEffect", slice);
            pass.setUniform("BlurTexture", pongView, linear());
            pass.draw(6, batchCount, 0, 0);
        }
    }

    private static void drawShadows(float frameWidth, float frameHeight, VulkanUiTarget.Target target, List<Shader2DRenderer.ShadowRequest> requests) {
        int requestIndex = 0;
        while (requestIndex < requests.size()) {
            clearEffectData(frameWidth, frameHeight);
            int batchCount = 0;
            while (requestIndex < requests.size() && batchCount < BATCH_SIZE) {
                Shader2DRenderer.ShadowRequest request = requests.get(requestIndex++);
                if (!isDrawableShadow(request))
                    continue;
                float blurRadius = Math.max(0f, request.blurRadius);
                float spread = Math.max(0f, request.spread);
                float padding = blurRadius + spread + 2f;
                putEffectVector(0, batchCount,
                        request.x + request.offsetX - padding,
                        request.y + request.offsetY - padding,
                        request.width + padding * 2f,
                        request.height + padding * 2f);
                putEffectVector(1, batchCount, request.x + request.offsetX, request.y + request.offsetY, request.width, request.height);
                putEffectVector(2, batchCount, request.radius, blurRadius, spread, 0f);
                Color color = request.color;
                putEffectVector(3, batchCount, color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
                batchCount++;
            }
            if (batchCount <= 0)
                continue;

            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            GpuBufferSlice slice = upload(encoder, device, EFFECT_DATA, EFFECT_UBO_BYTES);
            RenderPass pass = mainPass(target, frameWidth, frameHeight);
            pass.setPipeline(RenderSystem.getCompiledPipeline(SHADOW_PIPELINE, pass.activeSubpass()));
            pass.setUniform("KrsEffect", slice);
            pass.draw(6, batchCount, 0, 0);
        }
    }

    private static void drawGlass(float frameWidth, float frameHeight, VulkanUiTarget.Target target, List<Shader2DRenderer.GlassRequest> requests) {
        float blurRadius = 0f;
        resetBounds(target, frameWidth, frameHeight);
        for (int index = 0, size = requests.size(); index < size; index++) {
            Shader2DRenderer.GlassRequest request = requests.get(index);
            if (isDrawableGlass(request)) {
                blurRadius = Math.max(blurRadius, clamp(request.blurAmount * 24f, 0f, 24f));
                float padding = glassPadding(request);
                includeBounds(request.x - padding, request.y - padding, request.width + padding * 2f, request.height + padding * 2f);
            }
        }
        ensureBackground(target, blurRadius);
        prepareOccluder(target);

        int requestIndex = 0;
        while (requestIndex < requests.size()) {
            clearEffectData(frameWidth, frameHeight);
            int batchCount = 0;
            while (requestIndex < requests.size() && batchCount < BATCH_SIZE) {
                Shader2DRenderer.GlassRequest request = requests.get(requestIndex++);
                if (!isDrawableGlass(request))
                    continue;
                float padding = glassPadding(request);
                putEffectVector(0, batchCount, request.x - padding, request.y - padding, request.width + padding * 2f, request.height + padding * 2f);
                putEffectVector(1, batchCount, request.x, request.y, request.width, request.height);
                float zRadius = request.zRadius > 0f
                        ? request.zRadius
                        : clamp(Math.min(request.width, request.height) * 0.22f, 4f, 18f);
                putEffectVector(4, batchCount, Math.max(request.radius, 0f), zRadius, request.refraction, request.chromAberration);
                putEffectVector(5, batchCount, request.edgeHighlight, request.specular, request.fresnel, request.distortion);
                putEffectVector(6, batchCount, clamp(request.alpha, 0f, 1f), request.saturation, request.tintStrength, request.brightness);
                putEffectVector(7, batchCount, glassShadowOpacity(request), Math.max(request.shadowSpread, 0f), request.shadowOffsetY, request.bevelMode);
                batchCount++;
            }
            if (batchCount <= 0)
                continue;

            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            GpuBufferSlice slice = upload(encoder, device, EFFECT_DATA, EFFECT_UBO_BYTES);
            try (RenderPass pass = encoder.createRenderPass(() -> "Krs UI glass mask", RenderPassLayouts.COLOR_ONLY, occluderView, Optional.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(GLASS_MASK_PIPELINE, pass.activeSubpass()));
                pass.setUniform("KrsEffect", slice);
                pass.draw(6, batchCount, 0, 0);
            }
            RenderPass pass = mainPass(target, frameWidth, frameHeight);
            pass.setPipeline(RenderSystem.getCompiledPipeline(GLASS_PIPELINE, pass.activeSubpass()));
            pass.setUniform("KrsEffect", slice);
            bindGlassTextures(pass);
            pass.draw(6, batchCount, 0, 0);
        }
    }

    private static void drawConnectedGlass(float frameWidth, float frameHeight, VulkanUiTarget.Target target,
                                           List<Shader2DRenderer.ConnectedGlassRequest> requests) {
        float blurRadius = 0f;
        resetBounds(target, frameWidth, frameHeight);
        for (int index = 0, size = requests.size(); index < size; index++) {
            Shader2DRenderer.ConnectedGlassRequest request = requests.get(index);
            if (isDrawableConnectedGlass(request)) {
                blurRadius = Math.max(blurRadius, clamp(request.style.blurAmount * 24f, 0f, 24f));
                float padding = glassPadding(request.style);
                includeBounds(request.minX - padding, request.minY - padding,
                        request.maxX - request.minX + padding * 2f, request.maxY - request.minY + padding * 2f);
            }
        }
        ensureBackground(target, blurRadius);
        prepareOccluder(target);

        for (int index = 0, size = requests.size(); index < size; index++) {
            Shader2DRenderer.ConnectedGlassRequest request = requests.get(index);
            if (!isDrawableConnectedGlass(request))
                continue;

            Shader2DRenderer.GlassRequest style = request.style;
            float boundWidth = request.maxX - request.minX;
            float boundHeight = request.maxY - request.minY;
            float padding = glassPadding(style);
            clearEffectData(frameWidth, frameHeight);
            putEffectVector(0, 0, request.minX - padding, request.minY - padding, boundWidth + padding * 2f, boundHeight + padding * 2f);

            int boxCount = Math.min(request.boxCount, BATCH_SIZE);
            MemoryUtil.memSet(MemoryUtil.memAddress(CONNECTED_DATA), 0, CONNECTED_UBO_BYTES);
            float zRadius = style.zRadius > 0f ? style.zRadius : clamp(boundWidth * 0.16f, 12f, 22f);
            putVector(CONNECTED_DATA, 0, frameWidth, frameHeight, boxCount, isVerticallySorted(request.boxes, boxCount) ? 1f : 0f);
            putVector(CONNECTED_DATA, 16, request.minX, request.minY, boundWidth, boundHeight);
            putVector(CONNECTED_DATA, 32, request.radius, zRadius, style.refraction, style.chromAberration);
            putVector(CONNECTED_DATA, 48, style.edgeHighlight, style.specular, style.fresnel, style.distortion);
            putVector(CONNECTED_DATA, 64, clamp(style.alpha, 0f, 1f), style.saturation, style.tintStrength, style.brightness);
            putVector(CONNECTED_DATA, 80, glassShadowOpacity(style), Math.max(style.shadowSpread, 0f), style.shadowOffsetY, style.bevelMode);
            long base = MemoryUtil.memAddress(CONNECTED_DATA);
            for (int box = 0; box < boxCount * 4; box++) {
                MemoryUtil.memPutFloat(base + 96 + box * 4L, request.boxes[box]);
                MemoryUtil.memPutFloat(base + 96 + BATCH_SIZE * 16L + box * 4L, request.radii[box]);
            }

            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            GpuBufferSlice effectSlice = upload(encoder, device, EFFECT_DATA, EFFECT_UBO_BYTES);
            GpuBufferSlice connectedSlice = upload(encoder, device, CONNECTED_DATA, CONNECTED_UBO_BYTES);
            try (RenderPass pass = encoder.createRenderPass(() -> "Krs UI connected glass mask", RenderPassLayouts.COLOR_ONLY, occluderView, Optional.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(CONNECTED_MASK_PIPELINE, pass.activeSubpass()));
                pass.setUniform("KrsEffect", effectSlice);
                pass.setUniform("KrsConnectedGlass", connectedSlice);
                pass.draw(6, 1, 0, 0);
            }
            RenderPass pass = mainPass(target, frameWidth, frameHeight);
            pass.setPipeline(RenderSystem.getCompiledPipeline(CONNECTED_PIPELINE, pass.activeSubpass()));
            pass.setUniform("KrsEffect", effectSlice);
            pass.setUniform("KrsConnectedGlass", connectedSlice);
            bindGlassTextures(pass);
            pass.draw(6, 1, 0, 0);
        }
    }

    private static void bindGlassTextures(RenderPass pass) {
        pass.setUniform("BgTexture", sourceView, linear());
        pass.setUniform("GlassBlurTexture", blurCacheValid ? pongView : sourceView, linear());
        pass.setUniform("OccluderTexture", occluderView, linear());
    }

    public static void drawIndicators(float frameWidth, float frameHeight, List<Shader2DRenderer.IndicatorRequest> requests) {
        if (frameWidth <= 0f || frameHeight <= 0f || requests == null || requests.isEmpty())
            return;
        VulkanUiTarget.Target target = VulkanUiTarget.current();
        if (target == null)
            return;

        try {
            drawIndicatorBatches(frameWidth, frameHeight, target, requests);
        } finally {
            VulkanUiPasses.release();
        }
    }

    private static void drawIndicatorBatches(float frameWidth, float frameHeight, VulkanUiTarget.Target target,
                                             List<Shader2DRenderer.IndicatorRequest> requests) {
        int requestIndex = 0;
        while (requestIndex < requests.size()) {
            MemoryUtil.memSet(MemoryUtil.memAddress(INDICATOR_DATA), 0, INDICATOR_UBO_BYTES);
            putVector(INDICATOR_DATA, 0, frameWidth, frameHeight, 0f, 0f);
            resetDrawBounds();
            int batchCount = 0;
            while (requestIndex < requests.size() && batchCount < BATCH_SIZE) {
                Shader2DRenderer.IndicatorRequest request = requests.get(requestIndex++);
                if (!isDrawableIndicator(request))
                    continue;
                float size = Math.max(1f, request.size);
                float thickness = Math.max(0.75f, request.thickness);
                float glowRadius = Math.max(0f, request.glowRadius);
                float halfExtent = size * 0.72f + thickness + glowRadius + 2f;
                putVector(INDICATOR_DATA, 16 + batchCount * 16, request.centerX, request.centerY, halfExtent, request.angle);
                float reach = halfExtent * 1.4143f;
                includeDrawBounds(request.centerX - reach, request.centerY - reach, request.centerX + reach, request.centerY + reach);
                putVector(INDICATOR_DATA, 16 + BATCH_SIZE * 16 + batchCount * 16, size, thickness, glowRadius, clamp(request.pulse, 0f, 1f));
                Color color = request.color;
                putVector(INDICATOR_DATA, 16 + BATCH_SIZE * 32 + batchCount * 16,
                        color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
                batchCount++;
            }
            if (batchCount <= 0)
                continue;

            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            GpuBufferSlice slice = upload(encoder, device, INDICATOR_DATA, INDICATOR_UBO_BYTES);
            RenderPass pass = mainPass(target, frameWidth, frameHeight);
            pass.setPipeline(RenderSystem.getCompiledPipeline(INDICATOR_PIPELINE, pass.activeSubpass()));
            pass.setUniform("KrsIndicator", slice);
            pass.draw(6, batchCount, 0, 0);
        }
    }

    public static void drawGlyphQuads(float frameWidth, float frameHeight, float pixelRatio, GlyphAtlas atlas, FloatBuffer instances, int instanceCount) {
        if (frameWidth <= 0f || frameHeight <= 0f || instanceCount <= 0 || atlas == null)
            return;
        VulkanUiTarget.Target target = VulkanUiTarget.current();
        if (target == null)
            return;

        try {
            drawGlyphBatch(frameWidth, frameHeight, pixelRatio, atlas, instances, instanceCount, target);
        } finally {
            VulkanUiPasses.release();
        }
    }

    private static void drawGlyphBatch(float frameWidth, float frameHeight, float pixelRatio, GlyphAtlas atlas, FloatBuffer instances, int instanceCount,
                                       VulkanUiTarget.Target target) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTextureView atlasView = atlas.prepareVulkanTexture();
        if (atlasView == null)
            return;

        resetDrawBounds();
        long instanceBase = MemoryUtil.memAddress(instances);
        for (int index = 0; index < instanceCount; index++) {
            long rect = instanceBase + (long) index * GLYPH_INSTANCE_BYTES;
            float x = MemoryUtil.memGetFloat(rect);
            float y = MemoryUtil.memGetFloat(rect + 4);
            float width = MemoryUtil.memGetFloat(rect + 8);
            float height = MemoryUtil.memGetFloat(rect + 12);
            includeDrawBounds(Math.min(x, x + width), Math.min(y, y + height), Math.max(x, x + width), Math.max(y, y + height));
        }

        CommandEncoder encoder = device.createCommandEncoder();
        putVector(SMALL_DATA, 0, frameWidth, frameHeight, Math.max(0.001f, pixelRatio), 0f);
        GpuBufferSlice uniform = upload(encoder, device, SMALL_DATA, GLYPH_UBO_BYTES);
        ByteBuffer instanceBytes = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(instances), instanceCount * GLYPH_INSTANCE_BYTES);
        GpuBufferSlice instanceSlice = encoder.transientMemory().uploadGpu(instanceBytes, 16, GpuBuffer.USAGE_VERTEX);
        RenderPass pass = mainPass(target, frameWidth, frameHeight);
        pass.setPipeline(RenderSystem.getCompiledPipeline(GLYPH_PIPELINE, pass.activeSubpass()));
        pass.setUniform("KrsGlyph", uniform);
        pass.setUniform("GlyphAtlasTexture", atlasView, linear());
        pass.setVertexBuffer(0, instanceSlice);
        pass.draw(6, instanceCount, 0, 0);
    }

    private static void ensureBackground(VulkanUiTarget.Target target, float blurRadius) {
        GpuDevice device = RenderSystem.getDevice();
        int width = target.width();
        int height = target.height();
        int downscale = blurDownscale(width, height);
        int blurWidth = Math.max(1, (width + downscale - 1) / downscale);
        int blurHeight = Math.max(1, (height + downscale - 1) / downscale);
        boolean sizeChanged = cachedWidth != width || cachedHeight != height;
        if (sourceTexture == null || sourceTexture.isClosed()
                || sourceTexture.getWidth(0) != width || sourceTexture.getHeight(0) != height) {
            closeBackgroundTextures();
            sourceTexture = device.createTexture("Krs UI backdrop", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            sourceView = device.createTextureView(sourceTexture);
            pingTexture = device.createTexture("Krs UI blur ping", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, blurWidth, blurHeight, 1, 1);
            pingView = device.createTextureView(pingTexture);
            pongTexture = device.createTexture("Krs UI blur pong", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, blurWidth, blurHeight, 1, 1);
            pongView = device.createTextureView(pongTexture);
            sourceCaptured = false;
        }
        if (!sourceCaptured || sizeChanged) {
            sourceCaptured = false;
            blurCacheValid = false;
            cachedWidth = width;
            cachedHeight = height;
            cachedBlurRadius = -1f;
        }
        if (neededRegionCount == 0)
            return;

        if (!sourceCaptured) {
            CommandEncoder copyEncoder = device.createCommandEncoder();
            if (target.layered()) {
                copyEncoder.copyTextureToTexture(target.backdropTexture(), sourceTexture, 0, 0, 0, 0, 0, width, height);
                try (RenderPass pass = copyEncoder.createRenderPass(() -> "Krs UI layered backdrop", RenderPassLayouts.COLOR_ONLY, sourceView, Optional.empty())) {
                    pass.setPipeline(RenderSystem.getCompiledPipeline(LAYER_OVER_PIPELINE, pass.activeSubpass()));
                    pass.setUniform("InSampler", target.colorView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                    pass.draw(3, 1, 0, 0);
                }
            } else {
                copyEncoder.copyTextureToTexture(target.colorTexture(), sourceTexture, 0, 0, 0, 0, 0, width, height);
            }
            sourceCaptured = true;
            blurCacheValid = false;
        }

        if (blurRadius <= 0.01f)
            return;
        boolean sameRadius = blurCacheValid && Math.abs(cachedBlurRadius - blurRadius) <= 0.001f;
        if (!sameRadius) {
            blurredRegionCount = 0;
            nextBlurredRegion = 0;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        for (int region = 0; region < neededRegionCount; region++) {
            int offset = region * 4;
            int left = neededRegions[offset];
            int top = neededRegions[offset + 1];
            int right = neededRegions[offset + 2];
            int bottom = neededRegions[offset + 3];
            if (isBlurred(left, top, right, bottom))
                continue;

            int blurLeft = left / downscale;
            int blurTop = top / downscale;
            int blurRight = Math.min(blurWidth, (right + downscale - 1) / downscale);
            int blurBottom = Math.min(blurHeight, (bottom + downscale - 1) / downscale);
            RenderPass.RenderArea blurArea = new RenderPass.RenderArea(blurLeft, blurHeight - blurBottom, blurRight - blurLeft, blurBottom - blurTop);
            renderBlurPass(encoder, device, sourceView, pingView, blurArea, width, height, blurRadius, 1f, 0f);
            renderBlurPass(encoder, device, pingView, pongView, blurArea, blurWidth, blurHeight, blurRadius / downscale, 0f, 1f);
            System.arraycopy(neededRegions, offset, blurredRegions, nextBlurredRegion * 4, 4);
            nextBlurredRegion = (nextBlurredRegion + 1) % BLUR_REGION_LIMIT;
            blurredRegionCount = Math.min(BLUR_REGION_LIMIT, blurredRegionCount + 1);
        }
        blurCacheValid = true;
        cachedBlurRadius = blurRadius;
    }

    private static void resetBounds(VulkanUiTarget.Target target, float frameWidth, float frameHeight) {
        boundsWidth = target.width();
        boundsHeight = target.height();
        boundsScaleX = boundsWidth / frameWidth;
        boundsScaleY = boundsHeight / frameHeight;
        neededRegionCount = 0;
    }

    private static void includeBounds(float x, float y, float width, float height) {
        int left = Math.clamp((long) Math.floor(x * boundsScaleX) - BACKDROP_MARGIN, 0, boundsWidth);
        int top = Math.clamp((long) Math.floor(y * boundsScaleY) - BACKDROP_MARGIN, 0, boundsHeight);
        int right = Math.clamp((long) Math.ceil((x + width) * boundsScaleX) + BACKDROP_MARGIN, 0, boundsWidth);
        int bottom = Math.clamp((long) Math.ceil((y + height) * boundsScaleY) + BACKDROP_MARGIN, 0, boundsHeight);
        if (right <= left || bottom <= top)
            return;

        while (neededRegionCount > 0) {
            int nearest = 0;
            long leastGrowth = Long.MAX_VALUE;
            for (int region = 0; region < neededRegionCount; region++) {
                int offset = region * 4;
                long growth = area(Math.min(left, neededRegions[offset]), Math.min(top, neededRegions[offset + 1]),
                        Math.max(right, neededRegions[offset + 2]), Math.max(bottom, neededRegions[offset + 3]))
                        - area(neededRegions[offset], neededRegions[offset + 1], neededRegions[offset + 2], neededRegions[offset + 3])
                        - area(left, top, right, bottom);
                if (growth < leastGrowth) {
                    leastGrowth = growth;
                    nearest = region;
                }
            }
            if (leastGrowth > 0L && neededRegionCount < BLUR_REGION_LIMIT)
                break;

            int offset = nearest * 4;
            left = Math.min(left, neededRegions[offset]);
            top = Math.min(top, neededRegions[offset + 1]);
            right = Math.max(right, neededRegions[offset + 2]);
            bottom = Math.max(bottom, neededRegions[offset + 3]);
            neededRegionCount--;
            System.arraycopy(neededRegions, neededRegionCount * 4, neededRegions, offset, 4);
        }

        int offset = neededRegionCount++ * 4;
        neededRegions[offset] = left;
        neededRegions[offset + 1] = top;
        neededRegions[offset + 2] = right;
        neededRegions[offset + 3] = bottom;
    }

    private static long area(int left, int top, int right, int bottom) {
        return (long) (right - left) * (bottom - top);
    }

    private static boolean isBlurred(int left, int top, int right, int bottom) {
        for (int region = 0; region < blurredRegionCount; region++) {
            int offset = region * 4;
            if (blurredRegions[offset] <= left && blurredRegions[offset + 1] <= top
                    && blurredRegions[offset + 2] >= right && blurredRegions[offset + 3] >= bottom)
                return true;
        }
        return false;
    }

    private static void renderBlurPass(CommandEncoder encoder, GpuDevice device, GpuTextureView source, GpuTextureView destination,
                                       RenderPass.RenderArea area, int sourceWidth, int sourceHeight, float radius, float directionX, float directionY) {
        putVector(SMALL_DATA, 0, 1f / sourceWidth, 1f / sourceHeight, directionX, directionY);
        putVector(SMALL_DATA, 16, radius, 0f, 0f, 0f);
        GpuBufferSlice slice = upload(encoder, device, SMALL_DATA, BLUR_UBO_BYTES);
        RenderPassDescriptor.Builder builder = RenderPassDescriptor.builder(() -> "Krs UI blur pass", RenderPassLayouts.COLOR_ONLY);
        builder.withAttachment(destination);
        try (RenderPass pass = encoder.createRenderPass(builder.build(area))) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(BLUR_PIPELINE, pass.activeSubpass()));
            pass.setUniform("KrsBlur", slice);
            pass.setUniform("BlurSource", source, linear());
            pass.draw(3, 1, 0, 0);
        }
    }

    static void precompile() {
        RenderPassLayout.Subpass color = RenderPassLayouts.COLOR_ONLY.subpass(0);
        for (RenderPipeline pipeline : new RenderPipeline[]{
                LAYER_OVER_PIPELINE, BLUR_PIPELINE, ROUNDED_BLUR_PIPELINE, SHADOW_PIPELINE, GLASS_MASK_PIPELINE, GLASS_PIPELINE,
                CONNECTED_MASK_PIPELINE, CONNECTED_PIPELINE, INDICATOR_PIPELINE, GLYPH_PIPELINE})
            RenderSystem.getCompiledPipeline(pipeline, color);
        RenderPassLayout.Subpass stencil = VulkanUiPasses.STENCIL_LAYOUT.subpass(0);
        for (RenderPipeline pipeline : new RenderPipeline[]{
                ROUNDED_BLUR_PIPELINE, SHADOW_PIPELINE, GLASS_PIPELINE, CONNECTED_PIPELINE, INDICATOR_PIPELINE, GLYPH_PIPELINE})
            RenderSystem.getCompiledPipeline(pipeline, stencil);
    }

    private static void prepareOccluder(VulkanUiTarget.Target target) {
        GpuDevice device = RenderSystem.getDevice();
        if (occluderTexture == null || occluderTexture.isClosed()
                || occluderTexture.getWidth(0) != target.width() || occluderTexture.getHeight(0) != target.height()) {
            if (occluderView != null)
                occluderView.close();
            if (occluderTexture != null)
                occluderTexture.close();
            occluderTexture = device.createTexture("Krs UI glass occluder",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM, target.width(), target.height(), 1, 1);
            occluderView = device.createTextureView(occluderTexture);
            occluderCleared = false;
        }
        if (occluderCleared)
            return;
        device.createCommandEncoder().clearColorTexture(occluderTexture, new Vector4f(0f, 0f, 0f, 0f));
        occluderCleared = true;
    }

    private static int blurDownscale(int width, int height) {
        long pixels = (long) width * height;
        if (pixels >= 7_000_000L)
            return 4;
        if (pixels >= 2_000_000L)
            return 3;
        return HUD_BLUR_BASE_DOWNSCALE;
    }

    private static void clearEffectData(float frameWidth, float frameHeight) {
        MemoryUtil.memSet(MemoryUtil.memAddress(EFFECT_DATA), 0, EFFECT_UBO_BYTES);
        putVector(EFFECT_DATA, 0, frameWidth, frameHeight, 0f, 0f);
        resetDrawBounds();
    }

    private static void putEffectVector(int array, int index, float x, float y, float z, float w) {
        putVector(EFFECT_DATA, 16 + array * BATCH_SIZE * 16 + index * 16, x, y, z, w);
        if (array == 0)
            includeDrawBounds(Math.min(x, x + z), Math.min(y, y + w), Math.max(x, x + z), Math.max(y, y + w));
    }

    private static void putVector(ByteBuffer buffer, int offset, float x, float y, float z, float w) {
        long address = MemoryUtil.memAddress(buffer) + offset;
        MemoryUtil.memPutFloat(address, x);
        MemoryUtil.memPutFloat(address + 4, y);
        MemoryUtil.memPutFloat(address + 8, z);
        MemoryUtil.memPutFloat(address + 12, w);
    }

    private static boolean isVerticallySorted(float[] boxes, int count) {
        for (int index = 0; index + 1 < count; index++) {
            int offset = index * 4;
            int next = offset + 4;
            float height = boxes[offset + 3];
            float nextHeight = boxes[next + 3];
            if (boxes[next + 1] < boxes[offset + 1]
                    || boxes[next + 1] + nextHeight < boxes[offset + 1] + height
                    || boxes[next + 1] + Math.max(nextHeight, 1f) < boxes[offset + 1] + Math.max(height, 1f))
                return false;
        }
        return true;
    }

    private static float glassPadding(Shader2DRenderer.GlassRequest request) {
        return Math.max(request.shadowSpread, 1f) + Math.abs(request.shadowOffsetY) + 12f;
    }

    private static float glassShadowOpacity(Shader2DRenderer.GlassRequest request) {
        return clamp(request.shadowOpacity * SHADOW_STRENGTH, 0f, 1f);
    }

    private static boolean isDrawableBlur(Shader2DRenderer.BlurRequest request) {
        return request != null && request.width > 0f && request.height > 0f && request.alpha > 0f
                && clamp(request.blurRadius, 0f, 24f) > 0.01f;
    }

    private static boolean isDrawableShadow(Shader2DRenderer.ShadowRequest request) {
        return request != null && request.width > 0f && request.height > 0f
                && request.color != null && request.color.getAlpha() > 0;
    }

    private static boolean isDrawableGlass(Shader2DRenderer.GlassRequest request) {
        return request != null && request.width > 0f && request.height > 0f && request.alpha > 0.001f;
    }

    private static boolean isDrawableConnectedGlass(Shader2DRenderer.ConnectedGlassRequest request) {
        return request != null && request.boxCount > 0 && request.maxX > request.minX && request.maxY > request.minY
                && request.style != null && request.style.alpha > 0.001f;
    }

    private static boolean isDrawableIndicator(Shader2DRenderer.IndicatorRequest request) {
        return request != null && Float.isFinite(request.centerX) && Float.isFinite(request.centerY)
                && Float.isFinite(request.angle) && request.size > 0f
                && request.color != null && request.color.getAlpha() > 0;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void closeBackgroundTextures() {
        if (sourceView != null)
            sourceView.close();
        if (sourceTexture != null)
            sourceTexture.close();
        if (pingView != null)
            pingView.close();
        if (pingTexture != null)
            pingTexture.close();
        if (pongView != null)
            pongView.close();
        if (pongTexture != null)
            pongTexture.close();
        sourceView = null;
        sourceTexture = null;
        pingView = null;
        pingTexture = null;
        pongView = null;
        pongTexture = null;
    }

    public static void destroy() {
        VulkanUiPasses.closePending();
        closeBackgroundTextures();
        if (occluderView != null)
            occluderView.close();
        if (occluderTexture != null)
            occluderTexture.close();
        occluderView = null;
        occluderTexture = null;
        invalidateBackdrop();
    }
}
