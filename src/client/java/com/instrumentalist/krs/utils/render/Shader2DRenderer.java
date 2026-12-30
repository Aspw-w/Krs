package com.instrumentalist.krs.utils.render;

import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.render.vulkan.VulkanUiEffects;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.BufferUtils;
import org.nvgu.util.GlyphAtlas;
import com.mojang.logging.LogUtils;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

public final class Shader2DRenderer {
    public static final Shader2DRenderer INSTANCE = new Shader2DRenderer();
    private static final int HUD_BLUR_BASE_DOWNSCALE = 2;
    static final int EFFECT_BATCH_SIZE = 64;
    static final int CONNECTED_BOX_LIMIT = 64;
    static final int INDICATOR_BATCH_SIZE = 64;

    private int vertexArray = 0;
    private int blurProgram = 0;
    private int roundedBlurProgram = 0;
    private int shadowProgram = 0;
    private int liquidGlassProgram = 0;
    private int connectedLiquidGlassProgram = 0;
    private int indicatorProgram = 0;
    private int glyphProgram = 0;
    private int glyphVertexArray = 0;
    private int glyphInstanceBuffer = 0;
    private int glyphScreenSizeUniform = -1;
    private int glyphAtlasUniform = -1;
    private int glyphPixelRatioUniform = -1;
    private boolean glyphRendererFailed = false;

    private int blurTextureUniform = -1;
    private int blurTexelSizeUniform = -1;
    private int blurDirectionUniform = -1;
    private int blurRadiusUniform = -1;
    private int roundedBlurDrawRectsUniform = -1;
    private int roundedBlurScreenSizeUniform = -1;
    private int roundedBlurBoxRectsUniform = -1;
    private int roundedBlurEffectParamsUniform = -1;
    private int roundedBlurTextureUniform = -1;
    private int shadowDrawRectsUniform = -1;
    private int shadowScreenSizeUniform = -1;
    private int shadowBoxRectsUniform = -1;
    private int shadowEffectParamsUniform = -1;
    private int shadowColorsUniform = -1;
    private int liquidGlassDrawRectsUniform = -1;
    private int liquidGlassScreenSizeUniform = -1;
    private int liquidGlassBoxRectsUniform = -1;
    private int liquidGlassBgTexUniform = -1;
    private int liquidGlassBlurTexUniform = -1;
    private int liquidGlass0Uniform = -1;
    private int liquidGlass1Uniform = -1;
    private int liquidGlass2Uniform = -1;
    private int liquidGlass3Uniform = -1;
    private int liquidGlassOccluderTexUniform = -1;
    private int liquidGlassMaskPassUniform = -1;
    private int connectedGlassOccluderTexUniform = -1;
    private int connectedGlassMaskPassUniform = -1;
    private int connectedGlassDrawRectsUniform = -1;
    private int connectedGlassScreenSizeUniform = -1;
    private int connectedGlassBgTexUniform = -1;
    private int connectedGlassBlurTexUniform = -1;
    private int connectedGlassBoxesUniform = -1;
    private int connectedGlassRadiiUniform = -1;
    private int connectedGlassBoxCountUniform = -1;
    private int connectedGlassSortedUniform = -1;
    private int connectedGlassBoundRectUniform = -1;
    private int connectedGlass0Uniform = -1;
    private int connectedGlass1Uniform = -1;
    private int connectedGlass2Uniform = -1;
    private int connectedGlass3Uniform = -1;
    private int indicatorTransformsUniform = -1;
    private int indicatorScreenSizeUniform = -1;
    private int indicatorParamsUniform = -1;
    private int indicatorColorsUniform = -1;

    private final GlRenderTexture sourceTexture = new GlRenderTexture(true);
    private final GlRenderTexture layerCopyTexture = new GlRenderTexture(false);
    private final GlRenderTexture glassOccluderTexture = new GlRenderTexture(true);
    private final float[] occluderClearColor = new float[4];
    private boolean glassOccluderCleared = false;
    private final GlRenderTexture blurPingTexture = new GlRenderTexture(true);
    private final GlRenderTexture blurPongTexture = new GlRenderTexture(true);
    private final ArrayList<BlurRequest> singleBlurRequest = new ArrayList<>(1);
    private final ArrayList<ShadowRequest> singleShadowRequest = new ArrayList<>(1);
    private final BlurRequest reusableSingleBlurRequest = new BlurRequest();
    private final ShadowRequest reusableSingleShadowRequest = new ShadowRequest();
    private final FloatBuffer effectDrawRects = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer effectBoxRects = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer effectParams = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer effectColors = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer glassParams0 = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer glassParams1 = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer glassParams2 = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer glassParams3 = BufferUtils.createFloatBuffer(EFFECT_BATCH_SIZE * 4);
    private final FloatBuffer connectedBoxes = BufferUtils.createFloatBuffer(CONNECTED_BOX_LIMIT * 4);
    private final FloatBuffer connectedRadii = BufferUtils.createFloatBuffer(CONNECTED_BOX_LIMIT * 4);
    private final ArrayList<GlassRequest> singleGlassRequest = new ArrayList<>(1);
    private final GlassRequest reusableSingleGlassRequest = new GlassRequest();
    private final ArrayList<ConnectedGlassRequest> singleConnectedGlassRequest = new ArrayList<>(1);
    private final ConnectedGlassRequest reusableConnectedGlassRequest = new ConnectedGlassRequest();
    private final FloatBuffer indicatorTransforms = BufferUtils.createFloatBuffer(INDICATOR_BATCH_SIZE * 4);
    private final FloatBuffer indicatorParams = BufferUtils.createFloatBuffer(INDICATOR_BATCH_SIZE * 4);
    private final FloatBuffer indicatorColors = BufferUtils.createFloatBuffer(INDICATOR_BATCH_SIZE * 4);
    private boolean sourceCaptured = false;
    private boolean blurCacheValid = false;
    private int cachedBlurWidth = 0;
    private int cachedBlurHeight = 0;
    private float cachedBlurRadius = -1f;

    private Shader2DRenderer() {
        singleBlurRequest.add(reusableSingleBlurRequest);
        singleShadowRequest.add(reusableSingleShadowRequest);
        singleGlassRequest.add(reusableSingleGlassRequest);
        singleConnectedGlassRequest.add(reusableConnectedGlassRequest);
    }

    private static boolean useVulkan() {
        return VulkanUiEffects.isActive() && !GraphicsApiCompatibility.isLayerActive();
    }

    public void beginFrame() {
        if (VulkanUiEffects.isActive())
            VulkanUiEffects.beginFrame();
        sourceCaptured = false;
        blurCacheValid = false;
        glassOccluderCleared = false;
    }

    public void invalidateBackdrop() {
        if (VulkanUiEffects.isActive())
            VulkanUiEffects.invalidateBackdrop();
        sourceCaptured = false;
        blurCacheValid = false;
        glassOccluderCleared = false;
        cachedBlurWidth = 0;
        cachedBlurHeight = 0;
        cachedBlurRadius = -1f;
    }

    public void drawBlurredRoundedRect(float frameWidth, float frameHeight, float x, float y, float width, float height, float radius, float blurRadius, float alpha) {
        reusableSingleBlurRequest.set(x, y, width, height, radius, blurRadius, alpha);
        drawBlurredRoundedRects(frameWidth, frameHeight, singleBlurRequest);
    }

    public void drawBlurredRoundedRects(float frameWidth, float frameHeight, List<BlurRequest> requests) {
        drawEffects(frameWidth, frameHeight, requests, null);
    }

    public void drawShadowRoundedRect(float frameWidth, float frameHeight, float x, float y, float width, float height, float radius, float blurRadius, float spread, float offsetX, float offsetY, Color color) {
        reusableSingleShadowRequest.set(x, y, width, height, radius, blurRadius, spread, offsetX, offsetY, color);
        drawShadowRoundedRects(frameWidth, frameHeight, singleShadowRequest);
    }

    public void drawShadowRoundedRects(float frameWidth, float frameHeight, List<ShadowRequest> requests) {
        drawEffects(frameWidth, frameHeight, null, requests);
    }

    public void drawLiquidGlassRoundedRect(float frameWidth, float frameHeight, GlassRequest request) {
        reusableSingleGlassRequest.copyFrom(request);
        drawLiquidGlassRoundedRects(frameWidth, frameHeight, singleGlassRequest);
    }

    public void drawLiquidGlassRoundedRects(float frameWidth, float frameHeight, List<GlassRequest> requests) {
        drawEffects(frameWidth, frameHeight, null, null, requests);
    }

    public void drawConnectedLiquidGlass(float frameWidth, float frameHeight, float[] boxes, float[] radii, int count, float radius, GlassRequest style) {
        reusableConnectedGlassRequest.set(boxes, radii, count, radius, style);
        singleConnectedGlassRequest.clear();
        singleConnectedGlassRequest.add(reusableConnectedGlassRequest);
        drawEffects(frameWidth, frameHeight, null, null, null, singleConnectedGlassRequest);
    }

    public void drawDirectionalIndicators(float frameWidth, float frameHeight, List<IndicatorRequest> requests) {
        if (frameWidth <= 0f || frameHeight <= 0f || requests == null || requests.isEmpty())
            return;
        if (useVulkan()) {
            VulkanUiEffects.drawIndicators(frameWidth, frameHeight, requests);
            return;
        }

        ensureInitialized();

        GlStateSnapshot state = GlStateSnapshot.capture();
        try {
            prepareCommonState();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
            GL11.glViewport(state.viewportX(), state.viewportY(), state.viewportWidth(), state.viewportHeight());
            GL11.glEnable(GL11.GL_BLEND);
            GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

            GL20.glUseProgram(indicatorProgram);
            GL20.glUniform2f(indicatorScreenSizeUniform, frameWidth, frameHeight);
            GL30.glBindVertexArray(vertexArray);

            int requestIndex = 0;
            while (requestIndex < requests.size()) {
                indicatorTransforms.clear();
                indicatorParams.clear();
                indicatorColors.clear();
                int batchCount = 0;

                while (requestIndex < requests.size() && batchCount < INDICATOR_BATCH_SIZE) {
                    IndicatorRequest request = requests.get(requestIndex++);
                    if (!isDrawableIndicatorRequest(request))
                        continue;

                    float size = Math.max(1f, request.size);
                    float thickness = Math.max(0.75f, request.thickness);
                    float glowRadius = Math.max(0f, request.glowRadius);
                    float halfExtent = size * 0.72f + thickness + glowRadius + 2f;
                    float reach = halfExtent * 1.4143f;
                    GraphicsApiCompatibility.markLayerRegion(frameWidth, frameHeight,
                            request.centerX - reach, request.centerY - reach,
                            request.centerX + reach, request.centerY + reach);
                    indicatorTransforms.put(request.centerX)
                            .put(request.centerY)
                            .put(halfExtent)
                            .put(request.angle);
                    indicatorParams.put(size)
                            .put(thickness)
                            .put(glowRadius)
                            .put(clamp(request.pulse, 0f, 1f));
                    Color color = request.color;
                    indicatorColors.put(color.getRed() / 255f)
                            .put(color.getGreen() / 255f)
                            .put(color.getBlue() / 255f)
                            .put(color.getAlpha() / 255f);
                    batchCount++;
                }

                if (batchCount <= 0)
                    continue;

                indicatorTransforms.flip();
                indicatorParams.flip();
                indicatorColors.flip();
                GL20.glUniform4fv(indicatorTransformsUniform, indicatorTransforms);
                GL20.glUniform4fv(indicatorParamsUniform, indicatorParams);
                GL20.glUniform4fv(indicatorColorsUniform, indicatorColors);
                GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, batchCount);
            }
        } finally {
            state.restore();
        }
    }

    public void drawEffects(float frameWidth, float frameHeight, List<BlurRequest> blurRequests, List<ShadowRequest> shadowRequests) {
        drawEffects(frameWidth, frameHeight, blurRequests, shadowRequests, null, null);
    }

    public void drawEffects(float frameWidth, float frameHeight, List<BlurRequest> blurRequests,
                            List<ShadowRequest> shadowRequests, List<GlassRequest> glassRequests) {
        drawEffects(frameWidth, frameHeight, blurRequests, shadowRequests, glassRequests, null);
    }

    public void drawEffects(float frameWidth, float frameHeight, List<BlurRequest> blurRequests,
                            List<ShadowRequest> shadowRequests, List<GlassRequest> glassRequests,
                            List<ConnectedGlassRequest> connectedGlassRequests) {
        if (frameWidth <= 0f || frameHeight <= 0f)
            return;

        boolean hasBlurRequests = blurRequests != null && !blurRequests.isEmpty();
        boolean hasShadowRequests = shadowRequests != null && !shadowRequests.isEmpty();
        boolean hasGlassRequests = glassRequests != null && !glassRequests.isEmpty();
        boolean hasConnectedGlassRequests = connectedGlassRequests != null && !connectedGlassRequests.isEmpty();
        if (!hasBlurRequests && !hasShadowRequests && !hasGlassRequests && !hasConnectedGlassRequests)
            return;

        float glassScale = GLASS_REFERENCE_UI_SCALE / NanoVGManager.getUiScale();
        if (hasGlassRequests) {
            for (GlassRequest request : glassRequests)
                request.scale(glassScale);
        }
        if (hasConnectedGlassRequests) {
            for (ConnectedGlassRequest request : connectedGlassRequests)
                request.scale(glassScale);
        }
        if (useVulkan()) {
            VulkanUiEffects.drawEffects(frameWidth, frameHeight, glassScale, blurRequests, shadowRequests, glassRequests, connectedGlassRequests);
            return;
        }

        ensureInitialized();

        GlStateSnapshot state = GlStateSnapshot.capture();
        try {
            if (hasGlassRequests) {
                drawGlassRequests(frameWidth * glassScale, frameHeight * glassScale, glassScale, state, glassRequests);
            }
            if (hasConnectedGlassRequests) {
                drawConnectedGlassRequests(frameWidth * glassScale, frameHeight * glassScale, glassScale, state, connectedGlassRequests);
            }

            if (hasBlurRequests) {
                int viewportWidth = Math.max(1, state.viewportWidth());
                int viewportHeight = Math.max(1, state.viewportHeight());

                int requestIndex = 0;
                while (requestIndex < blurRequests.size()) {
                    BlurRequest request = blurRequests.get(requestIndex);
                    if (!isDrawableBlurRequest(request)) {
                        requestIndex++;
                        continue;
                    }

                    float blurRadius = clamp(request.blurRadius, 0f, 24);
                    ensureBlurTexture(state, viewportWidth, viewportHeight, blurRadius);
                    requestIndex = drawBlurRequestBatch(
                            frameWidth,
                            frameHeight,
                            state,
                            blurRequests,
                            requestIndex,
                            blurRadius
                    );
                }
            }

            if (hasShadowRequests) {
                drawShadowRequests(frameWidth, frameHeight, shadowRequests);
            }
        } finally {
            state.restore();
        }
    }

    private static void markLayerRect(float frameWidth, float frameHeight, float x, float y, float width, float height) {
        GraphicsApiCompatibility.markLayerRegion(frameWidth, frameHeight, x, y, x + width, y + height);
    }

    private void drawShadowRequests(float frameWidth, float frameHeight, List<ShadowRequest> requests) {
        prepareCommonState();
        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL20.glUseProgram(shadowProgram);
        GL20.glUniform2f(shadowScreenSizeUniform, frameWidth, frameHeight);
        GL30.glBindVertexArray(vertexArray);

        int requestIndex = 0;
        while (requestIndex < requests.size()) {
            clearEffectBuffers();
            int batchCount = 0;

            while (requestIndex < requests.size() && batchCount < EFFECT_BATCH_SIZE) {
                ShadowRequest request = requests.get(requestIndex++);
                if (!isDrawableShadowRequest(request))
                    continue;

                float blurRadius = Math.max(0f, request.blurRadius);
                float spread = Math.max(0f, request.spread);
                float padding = blurRadius + spread + 2f;
                putRect(
                        effectDrawRects,
                        request.x + request.offsetX - padding,
                        request.y + request.offsetY - padding,
                        request.width + padding * 2f,
                        request.height + padding * 2f
                );
                markLayerRect(
                        frameWidth,
                        frameHeight,
                        request.x + request.offsetX - padding,
                        request.y + request.offsetY - padding,
                        request.width + padding * 2f,
                        request.height + padding * 2f
                );
                putRect(
                        effectBoxRects,
                        request.x + request.offsetX,
                        request.y + request.offsetY,
                        request.width,
                        request.height
                );
                effectParams.put(request.radius).put(blurRadius).put(spread).put(0f);
                Color color = request.color;
                effectColors.put(color.getRed() / 255f)
                        .put(color.getGreen() / 255f)
                        .put(color.getBlue() / 255f)
                        .put(color.getAlpha() / 255f);
                batchCount++;
            }

            if (batchCount > 0) {
                uploadEffectUniforms(
                        shadowDrawRectsUniform,
                        shadowBoxRectsUniform,
                        shadowEffectParamsUniform,
                        shadowColorsUniform
                );
                GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, batchCount);
            }
        }
    }

    private void ensureBlurTexture(GlStateSnapshot state, int viewportWidth, int viewportHeight, float blurRadius) {
        ensureBackgroundTextures(state, viewportWidth, viewportHeight, blurRadius);
    }

    private void ensureBackgroundTextures(GlStateSnapshot state, int viewportWidth, int viewportHeight, float blurRadius) {
        int blurDownscale = hudBlurDownscale(viewportWidth, viewportHeight);
        boolean sizeChanged = cachedBlurWidth != viewportWidth || cachedBlurHeight != viewportHeight;
        if (!sourceCaptured || sizeChanged) {
            int blurWidth = Math.max(1, (viewportWidth + blurDownscale - 1) / blurDownscale);
            int blurHeight = Math.max(1, (viewportHeight + blurDownscale - 1) / blurDownscale);
            sourceTexture.resize(viewportWidth, viewportHeight);
            blurPingTexture.resize(blurWidth, blurHeight);
            blurPongTexture.resize(blurWidth, blurHeight);

            captureBackgroundSource(state, viewportWidth, viewportHeight);

            sourceCaptured = true;
            blurCacheValid = false;
            cachedBlurWidth = viewportWidth;
            cachedBlurHeight = viewportHeight;
            cachedBlurRadius = -1f;
        }

        if (blurRadius <= 0.01f)
            return;

        if (!blurCacheValid || Math.abs(cachedBlurRadius - blurRadius) > 0.001f) {
            int blurWidth = Math.max(1, (viewportWidth + blurDownscale - 1) / blurDownscale);
            int blurHeight = Math.max(1, (viewportHeight + blurDownscale - 1) / blurDownscale);
            prepareCommonState();
            GL11.glDisable(GL11.GL_BLEND);
            renderBlurPass(
                    sourceTexture.texture,
                    blurPingTexture.framebuffer,
                    blurWidth,
                    blurHeight,
                    viewportWidth,
                    viewportHeight,
                    blurRadius,
                    1f,
                    0f
            );
            renderBlurPass(
                    blurPingTexture.texture,
                    blurPongTexture.framebuffer,
                    blurWidth,
                    blurHeight,
                    blurWidth,
                    blurHeight,
                    blurRadius / blurDownscale,
                    0f,
                    1f
            );

            blurCacheValid = true;
            cachedBlurRadius = blurRadius;
        }
    }

    private void captureBackgroundSource(GlStateSnapshot state, int viewportWidth, int viewportHeight) {
        boolean compatibilityLayer = GraphicsApiCompatibility.isLayerActive();
        if (compatibilityLayer)
            GraphicsApiCompatibility.requestBackdrop();
        int backdropTexture = compatibilityLayer ? GraphicsApiCompatibility.getActiveBackdropTexture() : 0;

        prepareCommonState();
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        if (backdropTexture == 0) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceTexture.texture);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, state.viewportX(), state.viewportY(), viewportWidth, viewportHeight);
            return;
        }

        layerCopyTexture.resize(viewportWidth, viewportHeight);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, state.viewportX(), state.viewportY(), viewportWidth, viewportHeight);

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, sourceTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        GL11.glColorMask(true, true, true, true);
        GL11.glClearColor(0f, 0f, 0f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColorMask(true, true, true, false);
        renderBlurPass(backdropTexture, sourceTexture.framebuffer, viewportWidth, viewportHeight, 0f, 1f, 0f);
        GL11.glColorMask(true, true, true, true);
        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        renderBlurPass(layerCopyTexture.texture, sourceTexture.framebuffer, viewportWidth, viewportHeight, 0f, 1f, 0f);
        GL11.glDisable(GL11.GL_BLEND);
    }

    private void drawGlassRequests(float frameWidth, float frameHeight, float glassScale, GlStateSnapshot state, List<GlassRequest> requests) {
        int viewportWidth = Math.max(1, state.viewportWidth());
        int viewportHeight = Math.max(1, state.viewportHeight());
        float blurRadius = 0f;
        for (int i = 0, n = requests.size(); i < n; i++) {
            GlassRequest request = requests.get(i);
            if (isDrawableGlassRequest(request))
                blurRadius = Math.max(blurRadius, glassBlurRadius(request, glassScale));
        }

        ensureBackgroundTextures(state, viewportWidth, viewportHeight, blurRadius);
        prepareGlassOccluder(viewportWidth, viewportHeight);

        prepareCommonState();
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
        GL11.glViewport(state.viewportX(), state.viewportY(), state.viewportWidth(), state.viewportHeight());
        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL20.glUseProgram(liquidGlassProgram);
        GL20.glUniform2f(liquidGlassScreenSizeUniform, frameWidth, frameHeight);
        GL20.glUniform1i(liquidGlassBgTexUniform, 0);
        GL20.glUniform1i(liquidGlassBlurTexUniform, 1);
        GL20.glUniform1i(liquidGlassOccluderTexUniform, 2);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL33.glBindSampler(0, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceTexture.texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL33.glBindSampler(1, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, blurCacheValid ? blurPongTexture.texture : sourceTexture.texture);
        GL30.glBindVertexArray(vertexArray);

        int requestIndex = 0;
        while (requestIndex < requests.size()) {
            clearGlassBuffers();
            int batchCount = 0;

            while (requestIndex < requests.size() && batchCount < EFFECT_BATCH_SIZE) {
                GlassRequest request = requests.get(requestIndex++);
                if (!isDrawableGlassRequest(request))
                    continue;

                float padding = glassPadding(request);
                putRect(
                        effectDrawRects,
                        request.x - padding,
                        request.y - padding,
                        request.width + padding * 2f,
                        request.height + padding * 2f
                );
                markLayerRect(
                        frameWidth,
                        frameHeight,
                        request.x - padding,
                        request.y - padding,
                        request.width + padding * 2f,
                        request.height + padding * 2f
                );
                putRect(effectBoxRects, request.x, request.y, request.width, request.height);
                float zRadius = request.zRadius > 0f
                        ? request.zRadius
                        : clamp(Math.min(request.width, request.height) * 0.22f, 4f, 18f);
                glassParams0.put(Math.max(request.radius, 0f))
                        .put(zRadius)
                        .put(request.refraction)
                        .put(request.chromAberration);
                glassParams1.put(request.edgeHighlight)
                        .put(request.specular)
                        .put(request.fresnel)
                        .put(request.distortion);
                glassParams2.put(clamp(request.alpha, 0f, 1f))
                        .put(request.saturation)
                        .put(request.tintStrength)
                        .put(request.brightness);
                glassParams3.put(glassShadowOpacity(request))
                        .put(Math.max(request.shadowSpread, 0f))
                        .put(request.shadowOffsetY)
                        .put(request.bevelMode);
                batchCount++;
            }

            if (batchCount <= 0)
                continue;

            uploadGlassUniforms();
            drawGlassWithOccluder(state, viewportWidth, viewportHeight, liquidGlassMaskPassUniform, batchCount);
        }

        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private void prepareGlassOccluder(int viewportWidth, int viewportHeight) {
        if (glassOccluderTexture.framebuffer == 0
                || glassOccluderTexture.width != viewportWidth
                || glassOccluderTexture.height != viewportHeight) {
            glassOccluderTexture.resize(viewportWidth, viewportHeight);
            glassOccluderCleared = false;
        }
        if (glassOccluderCleared)
            return;

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, glassOccluderTexture.framebuffer);
        GL11.glColorMask(true, true, true, true);
        GL30.glClearBufferfv(GL11.GL_COLOR, 0, occluderClearColor);
        glassOccluderCleared = true;
    }

    private void drawGlassWithOccluder(GlStateSnapshot state, int viewportWidth, int viewportHeight,
                                       int maskPassUniform, int instanceCount) {
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, glassOccluderTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        GL20.glBlendEquationSeparate(GL14.GL_MAX, GL14.GL_MAX);
        GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ONE);
        GL20.glUniform1i(maskPassUniform, 1);
        GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, instanceCount);

        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
        GL11.glViewport(state.viewportX(), state.viewportY(), state.viewportWidth(), state.viewportHeight());
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glassOccluderTexture.texture);
        GL20.glUniform1i(maskPassUniform, 0);
        GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, instanceCount);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private static float glassPadding(GlassRequest request) {
        return Math.max(request.shadowSpread, 1f) + Math.abs(request.shadowOffsetY) + 12f;
    }

    private void drawConnectedGlassRequests(float frameWidth, float frameHeight, float glassScale, GlStateSnapshot state, List<ConnectedGlassRequest> requests) {
        int viewportWidth = Math.max(1, state.viewportWidth());
        int viewportHeight = Math.max(1, state.viewportHeight());
        float blurRadius = 0f;
        for (int i = 0, n = requests.size(); i < n; i++) {
            ConnectedGlassRequest request = requests.get(i);
            if (isDrawableConnectedGlassRequest(request))
                blurRadius = Math.max(blurRadius, glassBlurRadius(request.style, glassScale));
        }

        ensureBackgroundTextures(state, viewportWidth, viewportHeight, blurRadius);
        prepareGlassOccluder(viewportWidth, viewportHeight);

        prepareCommonState();
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
        GL11.glViewport(state.viewportX(), state.viewportY(), state.viewportWidth(), state.viewportHeight());
        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL20.glUseProgram(connectedLiquidGlassProgram);
        GL20.glUniform2f(connectedGlassScreenSizeUniform, frameWidth, frameHeight);
        GL20.glUniform1i(connectedGlassBgTexUniform, 0);
        GL20.glUniform1i(connectedGlassBlurTexUniform, 1);
        GL20.glUniform1i(connectedGlassOccluderTexUniform, 2);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL33.glBindSampler(0, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceTexture.texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL33.glBindSampler(1, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, blurCacheValid ? blurPongTexture.texture : sourceTexture.texture);
        GL30.glBindVertexArray(vertexArray);

        for (int i = 0, n = requests.size(); i < n; i++) {
            ConnectedGlassRequest request = requests.get(i);
            if (!isDrawableConnectedGlassRequest(request))
                continue;

            GlassRequest style = request.style;
            float boundWidth = request.maxX - request.minX;
            float boundHeight = request.maxY - request.minY;
            float padding = glassPadding(style);
            clearEffectBuffers();
            putRect(effectDrawRects, request.minX - padding, request.minY - padding, boundWidth + padding * 2f, boundHeight + padding * 2f);
            markLayerRect(frameWidth, frameHeight, request.minX - padding, request.minY - padding, boundWidth + padding * 2f, boundHeight + padding * 2f);
            effectDrawRects.flip();
            GL20.glUniform4fv(connectedGlassDrawRectsUniform, effectDrawRects);

            connectedBoxes.clear();
            connectedRadii.clear();
            int boxCount = Math.min(request.boxCount, CONNECTED_BOX_LIMIT);
            connectedBoxes.put(request.boxes, 0, boxCount * 4);
            connectedRadii.put(request.radii, 0, boxCount * 4);
            connectedBoxes.flip();
            connectedRadii.flip();
            GL20.glUniform4fv(connectedGlassBoxesUniform, connectedBoxes);
            GL20.glUniform4fv(connectedGlassRadiiUniform, connectedRadii);
            GL20.glUniform1i(connectedGlassBoxCountUniform, boxCount);
            GL20.glUniform1i(connectedGlassSortedUniform, isVerticallySorted(request.boxes, boxCount) ? 1 : 0);
            GL20.glUniform4f(connectedGlassBoundRectUniform, request.minX, request.minY, boundWidth, boundHeight);

            float zRadius = style.zRadius > 0f
                    ? style.zRadius
                    : clamp(boundWidth * 0.16f, 12f, 22f);
            GL20.glUniform4f(connectedGlass0Uniform, request.radius, zRadius, style.refraction, style.chromAberration);
            GL20.glUniform4f(connectedGlass1Uniform, style.edgeHighlight, style.specular, style.fresnel, style.distortion);
            GL20.glUniform4f(connectedGlass2Uniform, clamp(style.alpha, 0f, 1f), style.saturation, style.tintStrength, style.brightness);
            GL20.glUniform4f(connectedGlass3Uniform, glassShadowOpacity(style), Math.max(style.shadowSpread, 0f), style.shadowOffsetY, style.bevelMode);
            drawGlassWithOccluder(state, viewportWidth, viewportHeight, connectedGlassMaskPassUniform, 1);
        }

        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    public static boolean isVerticallySorted(float[] boxes, int count) {
        for (int i = 0; i + 1 < count; i++) {
            int offset = i * 4;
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

    private static final float GLASS_REFERENCE_UI_SCALE = 2f;

    public static float glassBlurRadius(GlassRequest request, float glassScale) {
        return clamp(request.blurAmount * 24f / glassScale, 0f, 24f);
    }

    private static final float SHADOW_STRENGTH = 1.9f;

    private static float glassShadowOpacity(GlassRequest request) {
        return clamp(request.shadowOpacity * SHADOW_STRENGTH, 0f, 1f);
    }

    private static boolean isDrawableConnectedGlassRequest(ConnectedGlassRequest request) {
        return request != null
                && request.boxCount > 0
                && request.maxX > request.minX
                && request.maxY > request.minY
                && request.style != null
                && request.style.alpha > 0.001f;
    }

    public static int hudBlurDownscale(int viewportWidth, int viewportHeight) {
        long pixels = (long) viewportWidth * viewportHeight;
        if (pixels >= 7_000_000L)
            return 4;
        if (pixels >= 2_000_000L)
            return 3;
        return HUD_BLUR_BASE_DOWNSCALE;
    }

    private int drawBlurRequestBatch(float frameWidth, float frameHeight, GlStateSnapshot state,
                                     List<BlurRequest> requests, int requestIndex, float blurRadius) {
        clearEffectBuffers();
        int batchCount = 0;
        int index = requestIndex;

        while (index < requests.size() && batchCount < EFFECT_BATCH_SIZE) {
            BlurRequest request = requests.get(index);
            if (!isDrawableBlurRequest(request)) {
                index++;
                continue;
            }

            float requestBlurRadius = clamp(request.blurRadius, 0f, 24);
            if (Math.abs(requestBlurRadius - blurRadius) > 0.001f)
                break;

            putRect(effectDrawRects, request.x, request.y, request.width, request.height);
            putRect(effectBoxRects, request.x, request.y, request.width, request.height);
            markLayerRect(frameWidth, frameHeight, request.x, request.y, request.width, request.height);
            effectParams.put(request.radius).put(clamp(request.alpha, 0f, 1f)).put(0f).put(0f);
            batchCount++;
            index++;
        }

        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
        GL11.glViewport(state.viewportX(), state.viewportY(), state.viewportWidth(), state.viewportHeight());
        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL20.glUseProgram(roundedBlurProgram);
        GL20.glUniform2f(roundedBlurScreenSizeUniform, frameWidth, frameHeight);
        GL20.glUniform1i(roundedBlurTextureUniform, 0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, blurPongTexture.texture);
        GL30.glBindVertexArray(vertexArray);
        uploadEffectUniforms(
                roundedBlurDrawRectsUniform,
                roundedBlurBoxRectsUniform,
                roundedBlurEffectParamsUniform,
                -1
        );
        GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, batchCount);
        return index;
    }

    private static boolean isDrawableBlurRequest(BlurRequest request) {
        return request != null
                && request.width > 0f
                && request.height > 0f
                && request.alpha > 0f
                && clamp(request.blurRadius, 0f, 24) > 0.01f;
    }

    private static boolean isDrawableShadowRequest(ShadowRequest request) {
        return request != null
                && request.width > 0f
                && request.height > 0f
                && request.color != null
                && request.color.getAlpha() > 0;
    }

    private static boolean isDrawableGlassRequest(GlassRequest request) {
        return request != null
                && request.width > 0f
                && request.height > 0f
                && request.alpha > 0.001f;
    }

    private static boolean isDrawableIndicatorRequest(IndicatorRequest request) {
        return request != null
                && Float.isFinite(request.centerX)
                && Float.isFinite(request.centerY)
                && Float.isFinite(request.angle)
                && request.size > 0f
                && request.color != null
                && request.color.getAlpha() > 0;
    }

    private void clearEffectBuffers() {
        effectDrawRects.clear();
        effectBoxRects.clear();
        effectParams.clear();
        effectColors.clear();
    }

    private void clearGlassBuffers() {
        effectDrawRects.clear();
        effectBoxRects.clear();
        glassParams0.clear();
        glassParams1.clear();
        glassParams2.clear();
        glassParams3.clear();
    }

    private void uploadGlassUniforms() {
        effectDrawRects.flip();
        effectBoxRects.flip();
        glassParams0.flip();
        glassParams1.flip();
        glassParams2.flip();
        glassParams3.flip();
        GL20.glUniform4fv(liquidGlassDrawRectsUniform, effectDrawRects);
        GL20.glUniform4fv(liquidGlassBoxRectsUniform, effectBoxRects);
        GL20.glUniform4fv(liquidGlass0Uniform, glassParams0);
        GL20.glUniform4fv(liquidGlass1Uniform, glassParams1);
        GL20.glUniform4fv(liquidGlass2Uniform, glassParams2);
        GL20.glUniform4fv(liquidGlass3Uniform, glassParams3);
    }

    private static void putRect(FloatBuffer buffer, float x, float y, float width, float height) {
        buffer.put(x).put(y).put(width).put(height);
    }

    private void uploadEffectUniforms(int drawRectsUniform, int boxRectsUniform,
                                      int paramsUniform, int colorsUniform) {
        effectDrawRects.flip();
        effectBoxRects.flip();
        effectParams.flip();
        GL20.glUniform4fv(drawRectsUniform, effectDrawRects);
        GL20.glUniform4fv(boxRectsUniform, effectBoxRects);
        GL20.glUniform4fv(paramsUniform, effectParams);
        if (colorsUniform >= 0) {
            effectColors.flip();
            GL20.glUniform4fv(colorsUniform, effectColors);
        }
    }

    public boolean ensureGlyphRenderer() {
        if (useVulkan())
            return true;
        if (glyphRendererFailed)
            return false;
        if (glyphProgram != 0)
            return true;

        int previousVertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int previousArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        try {
            glyphProgram = createProgram(Shader2DSources.glyphVertexShader(), Shader2DSources.glyphFragmentShader());
            glyphScreenSizeUniform = uniform(glyphProgram, "uScreenSize");
            glyphAtlasUniform = uniform(glyphProgram, "uAtlas");
            glyphPixelRatioUniform = uniform(glyphProgram, "uPixelRatio");
            glyphVertexArray = GL30.glGenVertexArrays();
            glyphInstanceBuffer = GL15.glGenBuffers();
            GL30.glBindVertexArray(glyphVertexArray);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, glyphInstanceBuffer);
            for (int attribute = 0; attribute < 4; attribute++) {
                GL20.glEnableVertexAttribArray(attribute);
                GL20.glVertexAttribPointer(attribute, 4, GL11.GL_FLOAT, false, 16 * Float.BYTES, attribute * 4L * Float.BYTES);
                GL33.glVertexAttribDivisor(attribute, 1);
            }
            return true;
        } catch (RuntimeException exception) {
            glyphRendererFailed = true;
            LogUtils.getLogger().warn("Batched glyph renderer is unavailable, falling back to NanoVG text", exception);
            destroyGlyphRenderer();
            return false;
        } finally {
            GL30.glBindVertexArray(previousVertexArray);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousArrayBuffer);
            GL20.glUseProgram(previousProgram);
        }
    }

    public void drawGlyphQuads(float frameWidth, float frameHeight, float pixelRatio, GlyphAtlas atlas, FloatBuffer instances, int instanceCount,
                               float minX, float minY, float maxX, float maxY) {
        if (frameWidth <= 0f || frameHeight <= 0f || instanceCount <= 0 || atlas == null || !ensureGlyphRenderer())
            return;
        if (useVulkan()) {
            VulkanUiEffects.drawGlyphQuads(frameWidth, frameHeight, pixelRatio, atlas, instances, instanceCount);
            return;
        }

        GlStateSnapshot state = GlStateSnapshot.capture();
        try {
            prepareCommonState();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer());
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer());
            GL11.glViewport(state.viewportX(), state.viewportY(), state.viewportWidth(), state.viewportHeight());
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            atlas.bindForDraw();
            GL11.glEnable(GL11.GL_BLEND);
            GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
            GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL20.glUseProgram(glyphProgram);
            GL20.glUniform2f(glyphScreenSizeUniform, frameWidth, frameHeight);
            GL20.glUniform1i(glyphAtlasUniform, 0);
            GL20.glUniform1f(glyphPixelRatioUniform, Math.max(0.001f, pixelRatio));
            GL30.glBindVertexArray(glyphVertexArray);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, glyphInstanceBuffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, instances, GL15.GL_STREAM_DRAW);
            GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, instanceCount);
            markLayerRect(frameWidth, frameHeight, minX, minY, maxX - minX, maxY - minY);
        } finally {
            state.restore();
        }
    }

    private void destroyGlyphRenderer() {
        if (glyphProgram != 0) {
            GL20.glDeleteProgram(glyphProgram);
            glyphProgram = 0;
        }
        if (glyphVertexArray != 0) {
            GL30.glDeleteVertexArrays(glyphVertexArray);
            glyphVertexArray = 0;
        }
        if (glyphInstanceBuffer != 0) {
            GL15.glDeleteBuffers(glyphInstanceBuffer);
            glyphInstanceBuffer = 0;
        }
    }

    public void destroy() {
        if (VulkanUiEffects.isActive())
            VulkanUiEffects.destroy();
        destroyGlyphRenderer();
        glyphRendererFailed = false;
        if (blurProgram != 0) {
            GL20.glDeleteProgram(blurProgram);
            blurProgram = 0;
        }
        if (roundedBlurProgram != 0) {
            GL20.glDeleteProgram(roundedBlurProgram);
            roundedBlurProgram = 0;
        }
        if (shadowProgram != 0) {
            GL20.glDeleteProgram(shadowProgram);
            shadowProgram = 0;
        }
        if (liquidGlassProgram != 0) {
            GL20.glDeleteProgram(liquidGlassProgram);
            liquidGlassProgram = 0;
        }
        if (connectedLiquidGlassProgram != 0) {
            GL20.glDeleteProgram(connectedLiquidGlassProgram);
            connectedLiquidGlassProgram = 0;
        }
        if (indicatorProgram != 0) {
            GL20.glDeleteProgram(indicatorProgram);
            indicatorProgram = 0;
        }
        resetUniformLocations();
        if (vertexArray != 0) {
            GL30.glDeleteVertexArrays(vertexArray);
            vertexArray = 0;
        }

        sourceTexture.destroy();
        layerCopyTexture.destroy();
        glassOccluderTexture.destroy();
        glassOccluderCleared = false;
        blurPingTexture.destroy();
        blurPongTexture.destroy();
        sourceCaptured = false;
        blurCacheValid = false;
        cachedBlurWidth = 0;
        cachedBlurHeight = 0;
        cachedBlurRadius = -1f;
    }

    private void renderBlurPass(int sourceTexture, int targetFramebuffer, int width, int height, float radius, float directionX, float directionY) {
        renderBlurPass(sourceTexture, targetFramebuffer, width, height, width, height, radius, directionX, directionY);
    }

    private void renderBlurPass(int sourceTexture, int targetFramebuffer, int width, int height,
                                int sourceWidth, int sourceHeight, float radius, float directionX, float directionY) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targetFramebuffer);
        GL11.glViewport(0, 0, width, height);
        GL20.glUseProgram(blurProgram);
        GL20.glUniform1i(blurTextureUniform, 0);
        GL20.glUniform2f(blurTexelSizeUniform, 1f / sourceWidth, 1f / sourceHeight);
        GL20.glUniform2f(blurDirectionUniform, directionX, directionY);
        GL20.glUniform1f(blurRadiusUniform, radius);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceTexture);
        GL30.glBindVertexArray(vertexArray);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6);
    }

    private void prepareCommonState() {
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL33.glBindSampler(0, 0);
        GL33.glBindSampler(1, 0);
        GL33.glBindSampler(2, 0);
        GL33.glBindSampler(3, 0);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    private void ensureInitialized() {
        if (vertexArray == 0) {
            vertexArray = GL30.glGenVertexArrays();
        }
        if (blurProgram == 0) {
            blurProgram = createProgram(Shader2DSources.fullscreenVertexShader(), Shader2DSources.blurFragmentShader());
        }
        if (roundedBlurProgram == 0) {
            roundedBlurProgram = createProgram(Shader2DSources.rectVertexShader(), Shader2DSources.roundedBlurFragmentShader());
        }
        if (shadowProgram == 0) {
            shadowProgram = createProgram(Shader2DSources.rectVertexShader(), Shader2DSources.shadowFragmentShader());
        }
        if (liquidGlassProgram == 0) {
            liquidGlassProgram = createProgram(Shader2DSources.rectVertexShader(), Shader2DSources.liquidGlassFragmentShader());
        }
        if (connectedLiquidGlassProgram == 0) {
            connectedLiquidGlassProgram = createProgram(Shader2DSources.rectVertexShader(), Shader2DSources.connectedLiquidGlassFragmentShader());
        }
        if (indicatorProgram == 0) {
            indicatorProgram = createProgram(Shader2DSources.indicatorVertexShader(), Shader2DSources.indicatorFragmentShader());
        }
        if (blurTextureUniform < 0 || roundedBlurTextureUniform < 0 || shadowColorsUniform < 0
                || liquidGlassBgTexUniform < 0 || connectedGlassBgTexUniform < 0 || indicatorColorsUniform < 0) {
            loadUniformLocations();
        }
    }

    private void loadUniformLocations() {
        blurTextureUniform = uniform(blurProgram, "uTexture");
        blurTexelSizeUniform = uniform(blurProgram, "uTexelSize");
        blurDirectionUniform = uniform(blurProgram, "uDirection");
        blurRadiusUniform = uniform(blurProgram, "uRadius");

        roundedBlurDrawRectsUniform = uniform(roundedBlurProgram, "uDrawRects[0]");
        roundedBlurScreenSizeUniform = uniform(roundedBlurProgram, "uScreenSize");
        roundedBlurBoxRectsUniform = uniform(roundedBlurProgram, "uBoxRects[0]");
        roundedBlurEffectParamsUniform = uniform(roundedBlurProgram, "uEffectParams[0]");
        roundedBlurTextureUniform = uniform(roundedBlurProgram, "uTexture");

        shadowDrawRectsUniform = uniform(shadowProgram, "uDrawRects[0]");
        shadowScreenSizeUniform = uniform(shadowProgram, "uScreenSize");
        shadowBoxRectsUniform = uniform(shadowProgram, "uBoxRects[0]");
        shadowEffectParamsUniform = uniform(shadowProgram, "uEffectParams[0]");
        shadowColorsUniform = uniform(shadowProgram, "uColors[0]");

        liquidGlassDrawRectsUniform = uniform(liquidGlassProgram, "uDrawRects[0]");
        liquidGlassScreenSizeUniform = uniform(liquidGlassProgram, "uScreenSize");
        liquidGlassBoxRectsUniform = uniform(liquidGlassProgram, "uBoxRects[0]");
        liquidGlassBgTexUniform = uniform(liquidGlassProgram, "uBgTex");
        liquidGlassBlurTexUniform = uniform(liquidGlassProgram, "uBlurTex");
        liquidGlass0Uniform = uniform(liquidGlassProgram, "uGlass0[0]");
        liquidGlass1Uniform = uniform(liquidGlassProgram, "uGlass1[0]");
        liquidGlass2Uniform = uniform(liquidGlassProgram, "uGlass2[0]");
        liquidGlass3Uniform = uniform(liquidGlassProgram, "uGlass3[0]");
        liquidGlassOccluderTexUniform = uniform(liquidGlassProgram, "uOccluderTex");
        liquidGlassMaskPassUniform = uniform(liquidGlassProgram, "uMaskPass");

        connectedGlassDrawRectsUniform = uniform(connectedLiquidGlassProgram, "uDrawRects[0]");
        connectedGlassScreenSizeUniform = uniform(connectedLiquidGlassProgram, "uScreenSize");
        connectedGlassBgTexUniform = uniform(connectedLiquidGlassProgram, "uBgTex");
        connectedGlassBlurTexUniform = uniform(connectedLiquidGlassProgram, "uBlurTex");
        connectedGlassBoxesUniform = uniform(connectedLiquidGlassProgram, "uBoxes[0]");
        connectedGlassRadiiUniform = uniform(connectedLiquidGlassProgram, "uRadii[0]");
        connectedGlassBoxCountUniform = uniform(connectedLiquidGlassProgram, "uBoxCount");
        connectedGlassSortedUniform = uniform(connectedLiquidGlassProgram, "uSorted");
        connectedGlassBoundRectUniform = uniform(connectedLiquidGlassProgram, "uBoundRect");
        connectedGlass0Uniform = uniform(connectedLiquidGlassProgram, "uGlass0");
        connectedGlass1Uniform = uniform(connectedLiquidGlassProgram, "uGlass1");
        connectedGlass2Uniform = uniform(connectedLiquidGlassProgram, "uGlass2");
        connectedGlass3Uniform = uniform(connectedLiquidGlassProgram, "uGlass3");
        connectedGlassOccluderTexUniform = uniform(connectedLiquidGlassProgram, "uOccluderTex");
        connectedGlassMaskPassUniform = uniform(connectedLiquidGlassProgram, "uMaskPass");

        indicatorTransformsUniform = uniform(indicatorProgram, "uIndicators[0]");
        indicatorScreenSizeUniform = uniform(indicatorProgram, "uScreenSize");
        indicatorParamsUniform = uniform(indicatorProgram, "uIndicatorParams[0]");
        indicatorColorsUniform = uniform(indicatorProgram, "uIndicatorColors[0]");
    }

    private void resetUniformLocations() {
        blurTextureUniform = -1;
        blurTexelSizeUniform = -1;
        blurDirectionUniform = -1;
        blurRadiusUniform = -1;
        roundedBlurDrawRectsUniform = -1;
        roundedBlurScreenSizeUniform = -1;
        roundedBlurBoxRectsUniform = -1;
        roundedBlurEffectParamsUniform = -1;
        roundedBlurTextureUniform = -1;
        shadowDrawRectsUniform = -1;
        shadowScreenSizeUniform = -1;
        shadowBoxRectsUniform = -1;
        shadowEffectParamsUniform = -1;
        shadowColorsUniform = -1;
        liquidGlassDrawRectsUniform = -1;
        liquidGlassScreenSizeUniform = -1;
        liquidGlassBoxRectsUniform = -1;
        liquidGlassBgTexUniform = -1;
        liquidGlassBlurTexUniform = -1;
        liquidGlass0Uniform = -1;
        liquidGlass1Uniform = -1;
        liquidGlass2Uniform = -1;
        liquidGlass3Uniform = -1;
        connectedGlassDrawRectsUniform = -1;
        connectedGlassScreenSizeUniform = -1;
        connectedGlassBgTexUniform = -1;
        connectedGlassBlurTexUniform = -1;
        connectedGlassBoxesUniform = -1;
        connectedGlassRadiiUniform = -1;
        connectedGlassBoxCountUniform = -1;
        connectedGlassSortedUniform = -1;
        connectedGlassBoundRectUniform = -1;
        connectedGlass0Uniform = -1;
        connectedGlass1Uniform = -1;
        connectedGlass2Uniform = -1;
        connectedGlass3Uniform = -1;
        liquidGlassOccluderTexUniform = -1;
        liquidGlassMaskPassUniform = -1;
        connectedGlassOccluderTexUniform = -1;
        connectedGlassMaskPassUniform = -1;
        indicatorTransformsUniform = -1;
        indicatorScreenSizeUniform = -1;
        indicatorParamsUniform = -1;
        indicatorColorsUniform = -1;
    }

    private static int uniform(int program, String name) {
        int location = GL20.glGetUniformLocation(program, name);
        if (location < 0)
            throw new IllegalStateException("Missing 2D shader uniform " + name);

        return location;
    }

    private static int createProgram(String vertexSource, String fragmentSource) {
        int vertexShader = compileShader(GL20.GL_VERTEX_SHADER, vertexSource);
        int fragmentShader = compileShader(GL20.GL_FRAGMENT_SHADER, fragmentSource);
        int program = GL20.glCreateProgram();

        GL20.glAttachShader(program, vertexShader);
        GL20.glAttachShader(program, fragmentShader);
        GL20.glLinkProgram(program);

        int linkStatus = GL20.glGetProgrami(program, GL20.GL_LINK_STATUS);
        GL20.glDeleteShader(vertexShader);
        GL20.glDeleteShader(fragmentShader);

        if (linkStatus == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(program);
            GL20.glDeleteProgram(program);
            throw new IllegalStateException("Failed to link 2D shader program: " + log);
        }

        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);

        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException("Failed to compile 2D shader: " + log);
        }

        return shader;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    public static final class IndicatorRequest {
        public float centerX;
        public float centerY;
        public float angle;
        public float size;
        public float thickness;
        public float glowRadius;
        public float pulse;
        public Color color;

        public IndicatorRequest() {
        }

        public IndicatorRequest set(float centerX, float centerY, float angle, float size,
                                    float thickness, float glowRadius, float pulse, Color color) {
            this.centerX = centerX;
            this.centerY = centerY;
            this.angle = angle;
            this.size = size;
            this.thickness = thickness;
            this.glowRadius = glowRadius;
            this.pulse = pulse;
            this.color = color;
            return this;
        }
    }

    public static final class GlassRequest {
        public float x;
        public float y;
        public float width;
        public float height;
        public float radius;
        public float zRadius;
        public float refraction = 0.65f;
        public float chromAberration = 0.05f;
        public float edgeHighlight = 0.08f;
        public float specular = 0.42f;
        public float fresnel = 1f;
        public float distortion;
        public float alpha = 1f;
        public float saturation = 0.06f;
        public float tintStrength = 0.1f;
        public float brightness = -0.14f;
        public float shadowOpacity = 0.16f;
        public float shadowSpread = 12f;
        public float shadowOffsetY;
        public float bevelMode;
        public float blurAmount = 0.25f;

        public GlassRequest() {
        }

        public GlassRequest copyFrom(GlassRequest other) {
            if (other == null)
                return this;

            this.x = other.x;
            this.y = other.y;
            this.width = other.width;
            this.height = other.height;
            this.radius = other.radius;
            this.zRadius = other.zRadius;
            this.refraction = other.refraction;
            this.chromAberration = other.chromAberration;
            this.edgeHighlight = other.edgeHighlight;
            this.specular = other.specular;
            this.fresnel = other.fresnel;
            this.distortion = other.distortion;
            this.alpha = other.alpha;
            this.saturation = other.saturation;
            this.tintStrength = other.tintStrength;
            this.brightness = other.brightness;
            this.shadowOpacity = other.shadowOpacity;
            this.shadowSpread = other.shadowSpread;
            this.shadowOffsetY = other.shadowOffsetY;
            this.bevelMode = other.bevelMode;
            this.blurAmount = other.blurAmount;
            return this;
        }

        public GlassRequest applyGeometry(float x, float y, float width, float height, float radius, float alpha) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.radius = radius;
            this.alpha = alpha;
            return this;
        }

        private void scale(float factor) {
            x *= factor;
            y *= factor;
            width *= factor;
            height *= factor;
            radius *= factor;
            zRadius *= factor;
            refraction *= factor;
            chromAberration *= factor;
            shadowSpread *= factor;
            shadowOffsetY *= factor;
        }

        public static GlassRequest panel() {
            GlassRequest request = new GlassRequest();
            request.refraction = 1.3f;
            request.chromAberration = 0.02f;
            request.edgeHighlight = 0.2f;
            request.specular = 0f;
            request.fresnel = 0f;
            request.blurAmount = 0.32f;
            request.brightness = -0.22f;
            request.saturation = 0.08f;
            request.tintStrength = 0f;
            request.shadowOpacity = 0.2f;
            request.shadowSpread = 8f;
            request.shadowOffsetY = 3f;
            return request;
        }

        public static GlassRequest compact() {
            GlassRequest request = new GlassRequest();
            request.refraction = 1.12f;
            request.chromAberration = 0.015f;
            request.edgeHighlight = 0.18f;
            request.specular = 0f;
            request.fresnel = 0f;
            request.blurAmount = 0.26f;
            request.brightness = -0.18f;
            request.saturation = 0.05f;
            request.tintStrength = 0f;
            request.shadowOpacity = 0.14f;
            request.shadowSpread = 6f;
            request.shadowOffsetY = 2f;
            return request;
        }

        public static GlassRequest control() {
            GlassRequest request = new GlassRequest();
            request.refraction = 1.24f;
            request.chromAberration = 0.05f;
            request.edgeHighlight = 0.15f;
            request.specular = 0f;
            request.fresnel = 1f;
            request.blurAmount = 0.22f;
            request.brightness = 0f;
            request.saturation = 0f;
            request.tintStrength = 0f;
            request.shadowOpacity = 0.18f;
            request.shadowSpread = 5f;
            request.shadowOffsetY = 1.5f;
            request.zRadius = 40f;
            return request;
        }

        public static GlassRequest controlDark() {
            GlassRequest request = control();
            request.blurAmount = 0.25f;
            request.brightness = -0.3f;
            return request;
        }
    }

    public static final class ConnectedGlassRequest {
        public final float[] boxes = new float[CONNECTED_BOX_LIMIT * 4];
        public final float[] radii = new float[CONNECTED_BOX_LIMIT * 4];
        public int boxCount;
        public float radius;
        public float minX = Float.POSITIVE_INFINITY;
        public float minY = Float.POSITIVE_INFINITY;
        public float maxX = Float.NEGATIVE_INFINITY;
        public float maxY = Float.NEGATIVE_INFINITY;
        public final GlassRequest style = new GlassRequest();

        private void scale(float factor) {
            for (int i = 0; i < boxCount * 4; i++) {
                boxes[i] *= factor;
                radii[i] *= factor;
            }
            radius *= factor;
            minX *= factor;
            minY *= factor;
            maxX *= factor;
            maxY *= factor;
            style.scale(factor);
        }

        public ConnectedGlassRequest set(float[] source, float[] sourceRadii, int count, float radius, GlassRequest style) {
            this.boxCount = Math.max(0, Math.min(count, CONNECTED_BOX_LIMIT));
            if (source != null && this.boxCount > 0)
                System.arraycopy(source, 0, boxes, 0, this.boxCount * 4);
            if (sourceRadii != null && this.boxCount > 0)
                System.arraycopy(sourceRadii, 0, radii, 0, this.boxCount * 4);
            else
                java.util.Arrays.fill(radii, 0, this.boxCount * 4, radius);

            this.radius = radius;
            this.style.copyFrom(style);
            this.minX = Float.POSITIVE_INFINITY;
            this.minY = Float.POSITIVE_INFINITY;
            this.maxX = Float.NEGATIVE_INFINITY;
            this.maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < this.boxCount; i++) {
                int offset = i * 4;
                float x = boxes[offset];
                float y = boxes[offset + 1];
                float width = boxes[offset + 2];
                float height = boxes[offset + 3];
                this.minX = Math.min(this.minX, x);
                this.minY = Math.min(this.minY, y);
                this.maxX = Math.max(this.maxX, x + width);
                this.maxY = Math.max(this.maxY, y + height);
            }
            return this;
        }
    }

    public static final class BlurRequest {
        public float x;
        public float y;
        public float width;
        public float height;
        public float radius;
        public float blurRadius;
        public float alpha;

        public BlurRequest() {
        }

        public BlurRequest set(float x, float y, float width, float height, float radius, float blurRadius, float alpha) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.radius = radius;
            this.blurRadius = blurRadius;
            this.alpha = alpha;
            return this;
        }
    }

    public static final class ShadowRequest {
        public float x;
        public float y;
        public float width;
        public float height;
        public float radius;
        public float blurRadius;
        public float spread;
        public float offsetX;
        public float offsetY;
        public Color color;

        public ShadowRequest() {
        }

        public ShadowRequest set(float x, float y, float width, float height, float radius, float blurRadius, float spread, float offsetX, float offsetY, Color color) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.radius = radius;
            this.blurRadius = blurRadius;
            this.spread = spread;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.color = color;
            return this;
        }
    }
}
