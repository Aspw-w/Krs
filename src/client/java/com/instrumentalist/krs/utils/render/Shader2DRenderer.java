package com.instrumentalist.krs.utils.render;

import com.instrumentalist.krs.utils.render.vulkan.VulkanUiEffects;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;
import org.nvgu.util.GlyphAtlas;
import com.mojang.logging.LogUtils;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

public final class Shader2DRenderer {
    public static final Shader2DRenderer INSTANCE = new Shader2DRenderer();
    private static final int HUD_BLUR_BASE_DOWNSCALE = 2;
    private static final int EFFECT_BATCH_SIZE = 64;
    private static final int CONNECTED_BOX_LIMIT = 64;
    private static final int INDICATOR_BATCH_SIZE = 64;

    private static String rectVertexShader() {
        return """
            #version 330 core

            uniform vec4 uDrawRects[%d];
            uniform vec2 uScreenSize;

            out vec2 vPosition;
            out vec2 vScreenUv;
            flat out int vEffectIndex;

            const vec2 POSITIONS[6] = vec2[](
                vec2(0.0, 0.0),
                vec2(1.0, 0.0),
                vec2(1.0, 1.0),
                vec2(0.0, 0.0),
                vec2(1.0, 1.0),
                vec2(0.0, 1.0)
            );

            void main() {
                int effectIndex = gl_InstanceID;
                vec4 drawRect = uDrawRects[effectIndex];
                vec2 unitPosition = POSITIONS[gl_VertexID];
                vec2 pixelPosition = drawRect.xy + unitPosition * drawRect.zw;
                vPosition = pixelPosition;
                vScreenUv = pixelPosition / uScreenSize;
                vEffectIndex = effectIndex;

                vec2 ndc = vec2(
                    pixelPosition.x / uScreenSize.x * 2.0 - 1.0,
                    1.0 - pixelPosition.y / uScreenSize.y * 2.0
                );
                gl_Position = vec4(ndc, 0.0, 1.0);
            }
            """.formatted(EFFECT_BATCH_SIZE);
    }

    private static String fullscreenVertexShader() {
        return """
            #version 330 core

            out vec2 vUv;

            const vec2 POSITIONS[6] = vec2[](
                vec2(-1.0, -1.0),
                vec2( 1.0, -1.0),
                vec2( 1.0,  1.0),
                vec2(-1.0, -1.0),
                vec2( 1.0,  1.0),
                vec2(-1.0,  1.0)
            );

            const vec2 UVS[6] = vec2[](
                vec2(0.0, 0.0),
                vec2(1.0, 0.0),
                vec2(1.0, 1.0),
                vec2(0.0, 0.0),
                vec2(1.0, 1.0),
                vec2(0.0, 1.0)
            );

            void main() {
                gl_Position = vec4(POSITIONS[gl_VertexID], 0.0, 1.0);
                vUv = UVS[gl_VertexID];
            }
            """;
    }

    private static String triangleMaskVertexShader() {
        return """
            #version 330 core

            layout(location = 0) in vec3 aPosition;
            uniform vec2 uScreenSize;
            uniform float uDepthScale;
            uniform float uDepthOffset;

            void main() {
                vec2 ndc = vec2(
                    aPosition.x / uScreenSize.x * 2.0 - 1.0,
                    1.0 - aPosition.y / uScreenSize.y * 2.0
                );
                gl_Position = vec4(ndc, aPosition.z * uDepthScale + uDepthOffset, 1.0);
            }
            """;
    }

    private static String glyphVertexShader() {
        return """
            #version 330 core

            layout(location = 0) in vec4 aRect;
            layout(location = 1) in vec4 aUv;
            layout(location = 2) in vec4 aColor;
            layout(location = 3) in vec4 aClip;

            uniform vec2 uScreenSize;

            out vec2 vPosition;
            out vec2 vUv;
            out vec4 vColor;
            out vec4 vClip;

            const vec2 CORNERS[6] = vec2[](
                vec2(0.0, 0.0), vec2(1.0, 0.0), vec2(1.0, 1.0),
                vec2(0.0, 0.0), vec2(1.0, 1.0), vec2(0.0, 1.0)
            );

            void main() {
                vec2 corner = CORNERS[gl_VertexID];
                vec2 position = aRect.xy + aRect.zw * corner;
                vPosition = position;
                vUv = mix(aUv.xy, aUv.zw, corner);
                vColor = aColor;
                vClip = aClip;
                gl_Position = vec4(position.x / uScreenSize.x * 2.0 - 1.0, 1.0 - position.y / uScreenSize.y * 2.0, 0.0, 1.0);
            }
            """;
    }

    private static String glyphFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uAtlas;
            uniform float uPixelRatio;

            in vec2 vPosition;
            in vec2 vUv;
            in vec4 vColor;
            in vec4 vClip;
            out vec4 fragColor;

            void main() {
                vec2 inside = min(vPosition - vClip.xy, vClip.zw - vPosition) * uPixelRatio + 0.5;
                float clip = clamp(inside.x, 0.0, 1.0) * clamp(inside.y, 0.0, 1.0);
                float alpha = texture(uAtlas, vUv).r * vColor.a * clip;
                if (alpha <= 0.0) {
                    discard;
                }
                fragColor = vec4(vColor.rgb * alpha, alpha);
            }
            """;
    }

    private static String blurFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uTexture;
            uniform vec2 uTexelSize;
            uniform vec2 uDirection;
            uniform float uRadius;

            in vec2 vUv;
            out vec4 fragColor;

            float gaussian(float offset, float sigma) {
                return exp(-(offset * offset) / (2.0 * sigma * sigma));
            }

            void main() {
                float radius = clamp(uRadius, 0.0, float(%d));
                float sigma = max(radius * 0.5, 0.001);

                vec4 color = texture(uTexture, vUv) * gaussian(0.0, sigma);
                float weightSum = gaussian(0.0, sigma);

                for (int i = 1; i <= %d; i++) {
                    if (float(i) > radius) {
                        break;
                    }

                    float weight = gaussian(float(i), sigma);
                    vec2 offset = uDirection * uTexelSize * float(i);
                    color += texture(uTexture, vUv + offset) * weight;
                    color += texture(uTexture, vUv - offset) * weight;
                    weightSum += weight * 2.0;
                }

                fragColor = color / weightSum;
            }
            """.formatted(24, 24);
    }

    private static String maskFragmentShader() {
        return """
            #version 330 core

            out vec4 fragColor;

            void main() {
                fragColor = vec4(1.0);
            }
            """;
    }

    private static String occludedMaskFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uDepthTexture;
            uniform sampler2D uSelfDepthTexture;
            uniform sampler2D uArmorDepthTexture;
            uniform sampler2D uArmorMaskTexture;
            uniform vec2 uScreenSize;
            uniform float uDepthEpsilon;
            uniform float uSelfDepthEpsilon;
            uniform float uArmorDepthEpsilon;
            uniform float uArmorMaskDepthEpsilon;
            uniform float uArmorMaskPaddingPixels;
            uniform float uReversedDepth;

            out vec4 fragColor;

            float armorMaskAt(vec2 uv) {
                return texture(uArmorMaskTexture, clamp(uv, vec2(0.0), vec2(1.0))).a;
            }

            float armorDepthAt(vec2 uv) {
                return texture(uArmorDepthTexture, clamp(uv, vec2(0.0), vec2(1.0))).r;
            }

            bool isClearDepth(float depth) {
                return depth <= 0.0001 || depth >= 0.9999;
            }

            float mergeArmorDepth(float currentDepth, float sampleDepth, bool reversedDepth) {
                if (isClearDepth(sampleDepth)) {
                    return currentDepth;
                }
                if (isClearDepth(currentDepth)) {
                    return sampleDepth;
                }
                return reversedDepth ? max(currentDepth, sampleDepth) : min(currentDepth, sampleDepth);
            }

            void main() {
                vec2 uv = gl_FragCoord.xy / uScreenSize;
                float sceneDepth = texture(uDepthTexture, uv).r;
                float selfDepth = texture(uSelfDepthTexture, uv).r;
                float fragmentDepth = gl_FragCoord.z;
                bool reversedDepth = uReversedDepth > 0.5;
                vec2 armorPadding = vec2(max(uArmorMaskPaddingPixels, 0.0)) / uScreenSize;
                vec2 armorDiagonalPadding = armorPadding * 0.70710678;
                float armorDepth = armorDepthAt(uv);
                float armorMask = armorMaskAt(uv);
                armorMask = max(armorMask, armorMaskAt(uv + vec2( armorPadding.x, 0.0)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2( armorPadding.x, 0.0)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2(-armorPadding.x, 0.0)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2(-armorPadding.x, 0.0)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2(0.0,  armorPadding.y)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2(0.0,  armorPadding.y)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2(0.0, -armorPadding.y)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2(0.0, -armorPadding.y)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2( armorDiagonalPadding.x,  armorDiagonalPadding.y)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2( armorDiagonalPadding.x,  armorDiagonalPadding.y)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2(-armorDiagonalPadding.x,  armorDiagonalPadding.y)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2(-armorDiagonalPadding.x,  armorDiagonalPadding.y)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2( armorDiagonalPadding.x, -armorDiagonalPadding.y)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2( armorDiagonalPadding.x, -armorDiagonalPadding.y)), reversedDepth);
                armorMask = max(armorMask, armorMaskAt(uv + vec2(-armorDiagonalPadding.x, -armorDiagonalPadding.y)));
                armorDepth = mergeArmorDepth(armorDepth, armorDepthAt(uv + vec2(-armorDiagonalPadding.x, -armorDiagonalPadding.y)), reversedDepth);
                bool clearDepth = isClearDepth(sceneDepth);
                bool clearSelfDepth = isClearDepth(selfDepth);
                bool clearArmorDepth = isClearDepth(armorDepth);
                float armorDepthEpsilon = mix(uArmorDepthEpsilon, uArmorMaskDepthEpsilon, clamp(armorMask, 0.0, 1.0));
                bool sceneClearlyInFrontOfArmor = !clearArmorDepth && (
                    reversedDepth
                        ? sceneDepth > armorDepth + uDepthEpsilon
                        : sceneDepth < armorDepth - uDepthEpsilon
                );
                bool blockedBySelf = !clearSelfDepth && (
                    reversedDepth
                        ? sceneDepth <= selfDepth + uSelfDepthEpsilon
                        : sceneDepth >= selfDepth - uSelfDepthEpsilon
                );
                bool blockedByArmor = !clearArmorDepth && !sceneClearlyInFrontOfArmor && (
                    reversedDepth
                        ? sceneDepth <= armorDepth + armorDepthEpsilon
                        : sceneDepth >= armorDepth - armorDepthEpsilon
                );
                bool occluded = reversedDepth
                    ? fragmentDepth < sceneDepth - uDepthEpsilon
                    : fragmentDepth > sceneDepth + uDepthEpsilon;

                if (clearDepth || blockedBySelf || blockedByArmor || !occluded) {
                    discard;
                }

                fragColor = vec4(1.0);
            }
            """;
    }

    private static String roundedBlurFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uTexture;
            uniform vec4 uBoxRects[%d];
            uniform vec4 uEffectParams[%d];

            in vec2 vPosition;
            in vec2 vScreenUv;
            flat in int vEffectIndex;
            out vec4 fragColor;

            float roundedBoxSdf(vec2 point, vec2 halfSize, float radius) {
                vec2 q = abs(point) - halfSize + vec2(radius);
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
            }

            void main() {
                vec4 boxRect = uBoxRects[vEffectIndex];
                vec4 effectParams = uEffectParams[vEffectIndex];
                vec2 center = boxRect.xy + boxRect.zw * 0.5;
                vec2 halfSize = max(boxRect.zw * 0.5, vec2(0.0));
                float distanceToEdge = roundedBoxSdf(vPosition - center, halfSize, max(effectParams.x, 0.0));
                float mask = 1.0 - smoothstep(-1.0, 1.0, distanceToEdge);

                if (mask <= 0.001) {
                    discard;
                }

                vec4 color = texture(uTexture, vec2(vScreenUv.x, 1.0 - vScreenUv.y));
                fragColor = vec4(color.rgb, color.a * mask * clamp(effectParams.y, 0.0, 1.0));
            }
            """.formatted(EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE);
    }

    private static String shadowFragmentShader() {
        return """
            #version 330 core

            uniform vec4 uBoxRects[%d];
            uniform vec4 uEffectParams[%d];
            uniform vec4 uColors[%d];

            in vec2 vPosition;
            flat in int vEffectIndex;
            out vec4 fragColor;

            float roundedBoxSdf(vec2 point, vec2 halfSize, float radius) {
                vec2 q = abs(point) - halfSize + vec2(radius);
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
            }

            void main() {
                vec4 boxRect = uBoxRects[vEffectIndex];
                vec4 effectParams = uEffectParams[vEffectIndex];
                vec4 color = uColors[vEffectIndex];
                float spread = effectParams.z;
                vec2 center = boxRect.xy + boxRect.zw * 0.5;
                vec2 halfSize = max(boxRect.zw * 0.5 + vec2(spread), vec2(0.0));
                float radius = max(effectParams.x + spread, 0.0);
                float softness = max(effectParams.y, 0.001);
                float distanceToEdge = roundedBoxSdf(vPosition - center, halfSize, radius);
                float alpha = 1.0 - smoothstep(-softness, softness, distanceToEdge);

                if (alpha <= 0.001) {
                    discard;
                }

                fragColor = vec4(color.rgb, color.a * alpha);
            }
            """.formatted(EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE);
    }

    private static String liquidGlassFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uBgTex;
            uniform sampler2D uBlurTex;
            uniform vec2 uScreenSize;
            uniform vec4 uBoxRects[%d];
            uniform vec4 uGlass0[%d];
            uniform vec4 uGlass1[%d];
            uniform vec4 uGlass2[%d];
            uniform vec4 uGlass3[%d];
            uniform sampler2D uOccluderTex;
            uniform int uMaskPass;

            in vec2 vPosition;
            in vec2 vScreenUv;
            flat in int vEffectIndex;
            out vec4 fragColor;

            float rrSdf(vec2 point, vec2 halfSize, float radius) {
                vec2 q = abs(point) - halfSize + vec2(radius);
                return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - radius;
            }

            float bevelHeight(float distanceInside, float zRadius) {
                if (distanceInside <= 0.0) {
                    return 0.0;
                }
                if (distanceInside >= zRadius) {
                    return zRadius;
                }
                return sqrt(distanceInside * (2.0 * zRadius - distanceInside));
            }

            float hash(vec2 point) {
                return fract(sin(dot(point, vec2(127.1, 311.7))) * 43758.5453);
            }

            vec3 sampleRgb(sampler2D source, vec2 uv, vec2 chromaOffset) {
                vec2 clamped = clamp(uv, vec2(0.0), vec2(1.0));
                return vec3(
                    texture(source, clamp(uv + chromaOffset, vec2(0.0), vec2(1.0))).r,
                    texture(source, clamped).g,
                    texture(source, clamp(uv - chromaOffset, vec2(0.0), vec2(1.0))).b
                );
            }

            %s

            void main() {
                vec4 boxRect = uBoxRects[vEffectIndex];
                vec4 glass0 = uGlass0[vEffectIndex];
                vec4 glass1 = uGlass1[vEffectIndex];
                vec4 glass2 = uGlass2[vEffectIndex];
                vec4 glass3 = uGlass3[vEffectIndex];

                vec2 halfSize = max(boxRect.zw * 0.5, vec2(0.5));
                vec2 localPx = vPosition - (boxRect.xy + boxRect.zw * 0.5);
                float radius = min(max(glass0.x, 0.0), min(halfSize.x, halfSize.y));
                float sdf = rrSdf(localPx, halfSize, radius);
                float mask = 1.0 - smoothstep(-1.5, 0.5, sdf);

                if (uMaskPass == 1) {
                    if (mask <= 0.001) {
                        discard;
                    }
                    fragColor = vec4(mask);
                    return;
                }

                float shadowAlpha = max(glass3.x, 0.0);
                float shadow = 0.0;
                if (mask < 0.999 && shadowAlpha > 0.001) {
                    float shadowOffY = glass3.z;
                    float sdfShadow = rrSdf(localPx - vec2(0.0, shadowOffY), halfSize, radius);
                    float distanceOutside = max(sdfShadow, 0.0);
                    float spread = max(glass3.y, 1.0);
                    float falloff = 1.0 / (spread * spread);
                    shadow = exp(-distanceOutside * distanceOutside * falloff) * 0.55 * shadowAlpha * (1.0 - mask);
                }

                if (mask <= 0.001) {
                    if (shadow > 0.001) {
                        shadow *= 1.0 - texture(uOccluderTex, vec2(vScreenUv.x, 1.0 - vScreenUv.y)).r;
                    }
                    if (shadow <= 0.001) {
                        discard;
                    }
                    fragColor = vec4(0.0, 0.0, 0.0, shadow);
                    return;
                }

                float inside = -sdf;
                float edge = smoothstep(8.0, 0.0, inside);

                float zRadius = max(glass0.y, 1.0);
                float e = 2.0;
                float dR = -rrSdf(localPx + vec2(e, 0.0), halfSize, radius);
                float dL = -rrSdf(localPx - vec2(e, 0.0), halfSize, radius);
                float dU = -rrSdf(localPx + vec2(0.0, e), halfSize, radius);
                float dD = -rrSdf(localPx - vec2(0.0, e), halfSize, radius);
                float hC = bevelHeight(inside, zRadius);
                vec2 hGrad = vec2(
                    bevelHeight(dR, zRadius) - bevelHeight(dL, zRadius),
                    bevelHeight(dU, zRadius) - bevelHeight(dD, zRadius)
                ) / (2.0 * e);
                vec3 normal = normalize(vec3(-hGrad, 1.0));
                float depth = smoothstep(0.0, zRadius, inside);

                vec2 pxToUv = vec2(1.0, -1.0) / max(uScreenSize, vec2(1.0));
                float ior = 1.5;
                float refrPow = 1.0 - 1.0 / ior;
                float thickness = hC * 2.0;
                float thickNorm = thickness / max(zRadius * 2.0, 1.0);
                vec2 refrPx;
                if (glass3.w < 0.5) {
                    vec2 surfaceRefr = hGrad * refrPow;
                    vec2 throughRefr = surfaceRefr * thickNorm * 0.5;
                    refrPx = (surfaceRefr * 2.0 + throughRefr) * glass0.z * 30.0;
                    vec2 centerDir = -localPx / max(halfSize, vec2(1.0));
                    refrPx += centerDir * glass0.z * 4.0 * depth;
                } else {
                    refrPx = -localPx * glass0.z * depth * 0.35;
                }
                float refrLength = length(refrPx);
                float maxShift = max(zRadius * 0.8, 1.0);
                if (refrLength > maxShift) {
                    refrPx *= maxShift / refrLength;
                }
                vec2 refraction = refrPx * pxToUv;

                vec2 noiseSample = localPx * 0.08;
                vec2 absPxToUv = vec2(1.0) / max(uScreenSize, vec2(1.0));
                vec2 micro = (vec2(hash(noiseSample), hash(noiseSample + vec2(37.0))) - 0.5) * glass1.w * 4.0 * absPxToUv;

                vec2 texUv = vec2(vScreenUv.x, 1.0 - vScreenUv.y);
                float chromaScale = glass0.w * 10.0 * edge;
                vec2 chromaOffset = normal.xy * chromaScale * pxToUv;
                vec2 baseUv = texUv + refraction + micro;

                vec3 sharp = sampleRgb(uBgTex, baseUv, chromaOffset);
                vec3 blur = sampleRgb(uBlurTex, baseUv, chromaOffset);
                vec3 color = mix(sharp, blur, 1.0 - edge * 0.15);

                color *= 1.0 + glass2.w;
                float luminance = dot(color, vec3(0.299, 0.587, 0.114));
                color = mix(vec3(luminance), color, 1.0 + glass2.y);
                color = mix(color, color * vec3(0.92, 0.95, 1.05), glass2.z);

                float topBias = 0.5 + 0.5 * (-localPx.y / max(halfSize.y, 1.0));
                float thinFade = smoothstep(1.0, 4.0, min(boxRect.z, boxRect.w));
                color = applyGlassLighting(color, glass1, sdf, edge, depth, normal, topBias, thinFade);

                fragColor = vec4(color, mask * clamp(glass2.x, 0.0, 1.0));
            }
            """.formatted(EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE, EFFECT_BATCH_SIZE,
                glassLightingFunction());
    }

    private static String glassLightingFunction() {
        return """
            vec3 applyGlassLighting(vec3 color, vec4 glass1, float sdf, float edge, float depth,
                                    vec3 normal, float topBias, float thinFade) {
                float edgeHL = max(glass1.x, 0.0) * thinFade;
                float specAmt = max(glass1.y, 0.0);
                float fresnelAmt = max(glass1.z, 0.0);
                if (edgeHL <= 0.001 && specAmt <= 0.001 && fresnelAmt <= 0.001) {
                    return color;
                }

                vec3 n = vec3(normal.x, -normal.y, normal.z);
                color *= 1.0 + 0.06 * depth * clamp(specAmt + fresnelAmt, 0.0, 1.0);
                float fres = pow(1.0 - abs(n.z), 4.0) * fresnelAmt;
                float borderWidth = 1.5;
                float innerStroke = smoothstep(-borderWidth - 1.0, -borderWidth, sdf)
                        * (1.0 - smoothstep(-1.0, 0.0, sdf));
                innerStroke *= (0.4 + 0.6 * topBias);
                float rim = edge * edgeHL * 0.22 * (0.5 + 0.5 * topBias);
                float innerGlow = smoothstep(5.0, 0.0, -sdf) * edgeHL * 0.15 * (0.5 + 0.5 * topBias);
                float envRefl = (n.y * 0.5 + 0.5) * fres * 0.08;
                float totalSpec = 0.0;
                if (specAmt > 0.001) {
                    vec3 viewDir = vec3(0.0, 0.0, 1.0);
                    vec3 light1 = normalize(vec3(0.4, 0.7, 1.0));
                    vec3 half1 = normalize(light1 + viewDir);
                    float spec1 = pow(max(dot(n, half1), 0.0), 90.0);
                    vec3 light2 = normalize(vec3(-0.3, -0.5, 1.0));
                    vec3 half2 = normalize(light2 + viewDir);
                    float spec2 = pow(max(dot(n, half2), 0.0), 50.0) * 0.3;
                    vec3 light3 = normalize(vec3(0.1, 0.3, 1.0));
                    float specBroad = pow(max(dot(n, light3), 0.0), 6.0) * 0.1;
                    vec3 light4 = normalize(vec3(0.0, 0.9, 0.4));
                    vec3 half4 = normalize(light4 + viewDir);
                    float spec4 = pow(max(dot(n, half4), 0.0), 120.0) * 0.6;
                    totalSpec = (spec1 + spec2 + specBroad + spec4) * specAmt;
                }
                color += vec3(totalSpec);
                color += vec3(rim + innerGlow);
                color += vec3(innerStroke * edgeHL * 0.55);
                color += vec3(envRefl);
                return mix(color, vec3(1.0), fres * 0.2);
            }
            """;
    }

    private static String connectedLiquidGlassFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uBgTex;
            uniform sampler2D uBlurTex;
            uniform vec2 uScreenSize;
            uniform vec4 uBoxes[%d];
            uniform vec4 uRadii[%d];
            uniform int uBoxCount;
            uniform int uSorted;
            uniform vec4 uBoundRect;
            uniform vec4 uGlass0;
            uniform vec4 uGlass1;
            uniform vec4 uGlass2;
            uniform vec4 uGlass3;
            uniform sampler2D uOccluderTex;
            uniform int uMaskPass;

            in vec2 vPosition;
            in vec2 vScreenUv;
            out vec4 fragColor;

            float rrSdf(vec2 point, vec2 halfSize, float radius) {
                vec2 q = abs(point) - halfSize + vec2(radius);
                return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - radius;
            }

            float rrVarying(vec2 pos, vec4 box, vec4 radii) {
                vec2 halfSize = max(box.zw * 0.5, vec2(0.5));
                vec2 local = pos - (box.xy + halfSize);
                vec2 side = (local.x > 0.0) ? vec2(radii.y, radii.z) : vec2(radii.x, radii.w);
                float rad = (local.y > 0.0) ? side.y : side.x;
                rad = clamp(rad, 0.0, min(halfSize.x, halfSize.y));
                return rrSdf(local, halfSize, rad);
            }

            float bridgeSdf(vec2 pos, int i) {
                vec4 a = uBoxes[i];
                vec4 b = uBoxes[i + 1];
                float left = max(a.x, b.x);
                float right = min(a.x + a.z, b.x + b.z);
                float width = right - left;
                if (width <= 1.0) {
                    return 1.0e6;
                }
                bool aUpper = a.y <= b.y;
                vec4 upper = aUpper ? a : b;
                vec4 upperRadii = aUpper ? uRadii[i] : uRadii[i + 1];
                bool aLower = a.y + a.w >= b.y + b.w;
                vec4 lower = aLower ? a : b;
                vec4 lowerRadii = aLower ? uRadii[i] : uRadii[i + 1];
                float top = upper.y;
                float bottom = lower.y + lower.w;
                vec4 bridgeRadii = max(vec4(
                    upperRadii.x - (left - upper.x),
                    upperRadii.y - (upper.x + upper.z - right),
                    lowerRadii.z - (lower.x + lower.z - right),
                    lowerRadii.w - (left - lower.x)
                ), vec4(0.0));
                return rrVarying(pos, vec4(left, top, width, max(bottom - top, 1.0)), bridgeRadii);
            }

            float verticalGap(float y, vec4 box) {
                float halfHeight = max(box.w * 0.5, 0.5);
                return max(abs(y - (box.y + halfHeight)) - halfHeight, 0.0);
            }

            int findRow(float y) {
                int low = 0;
                int high = uBoxCount - 1;
                for (int step = 0; step < 8; step++) {
                    if (low >= high) {
                        break;
                    }
                    int mid = (low + high + 1) / 2;
                    if (uBoxes[mid].y <= y) {
                        low = mid;
                    } else {
                        high = mid - 1;
                    }
                }
                return low;
            }

            float unionSdf(vec2 pos) {
                float sdf = 1.0e6;
                if (uSorted == 0) {
                    for (int i = 0; i < %d; i++) {
                        if (i >= uBoxCount) {
                            break;
                        }
                        sdf = min(sdf, rrVarying(pos, uBoxes[i], uRadii[i]));
                    }
                    for (int i = 0; i < %d; i++) {
                        if (i + 1 >= uBoxCount) {
                            break;
                        }
                        sdf = min(sdf, bridgeSdf(pos, i));
                    }
                    return sdf;
                }

                int start = findRow(pos.y);
                for (int j = start; j >= 0; j--) {
                    if (verticalGap(pos.y, uBoxes[j]) > max(sdf, 0.0)) {
                        break;
                    }
                    sdf = min(sdf, rrVarying(pos, uBoxes[j], uRadii[j]));
                    if (j >= 1) {
                        sdf = min(sdf, bridgeSdf(pos, j - 1));
                    }
                    if (j + 1 < uBoxCount) {
                        sdf = min(sdf, bridgeSdf(pos, j));
                    }
                }
                for (int j = start + 1; j < uBoxCount; j++) {
                    if (verticalGap(pos.y, uBoxes[j]) > max(sdf, 0.0)) {
                        break;
                    }
                    sdf = min(sdf, rrVarying(pos, uBoxes[j], uRadii[j]));
                    sdf = min(sdf, bridgeSdf(pos, j - 1));
                    if (j + 1 < uBoxCount) {
                        sdf = min(sdf, bridgeSdf(pos, j));
                    }
                }
                return sdf;
            }

            float rowThickness(vec2 pos) {
                float thickness = -1.0;
                if (uSorted == 0) {
                    for (int i = 0; i < %d; i++) {
                        if (i >= uBoxCount) {
                            break;
                        }
                        vec4 box = uBoxes[i];
                        if (all(greaterThanEqual(pos, box.xy)) && all(lessThanEqual(pos, box.xy + box.zw))) {
                            thickness = max(thickness, min(box.z, box.w));
                        }
                    }
                    return thickness < 0.0 ? 1.0e6 : thickness;
                }

                int start = findRow(pos.y);
                for (int j = start; j >= 0; j--) {
                    vec4 box = uBoxes[j];
                    if (box.y + box.w < pos.y) {
                        break;
                    }
                    if (all(greaterThanEqual(pos, box.xy)) && all(lessThanEqual(pos, box.xy + box.zw))) {
                        thickness = max(thickness, min(box.z, box.w));
                    }
                }
                for (int j = start + 1; j < uBoxCount; j++) {
                    vec4 box = uBoxes[j];
                    if (box.y > pos.y) {
                        break;
                    }
                    if (all(greaterThanEqual(pos, box.xy)) && all(lessThanEqual(pos, box.xy + box.zw))) {
                        thickness = max(thickness, min(box.z, box.w));
                    }
                }
                return thickness < 0.0 ? 1.0e6 : thickness;
            }

            float bevelHeight(float distanceInside, float zRadius) {
                if (distanceInside <= 0.0) {
                    return 0.0;
                }
                if (distanceInside >= zRadius) {
                    return zRadius;
                }
                return sqrt(distanceInside * (2.0 * zRadius - distanceInside));
            }

            float hash(vec2 point) {
                return fract(sin(dot(point, vec2(127.1, 311.7))) * 43758.5453);
            }

            vec3 sampleRgb(sampler2D source, vec2 uv, vec2 chromaOffset) {
                vec2 clamped = clamp(uv, vec2(0.0), vec2(1.0));
                return vec3(
                    texture(source, clamp(uv + chromaOffset, vec2(0.0), vec2(1.0))).r,
                    texture(source, clamped).g,
                    texture(source, clamp(uv - chromaOffset, vec2(0.0), vec2(1.0))).b
                );
            }

            %s

            void main() {
                vec2 halfSize = max(uBoundRect.zw * 0.5, vec2(0.5));
                vec2 localPx = vPosition - (uBoundRect.xy + halfSize);
                float sdf = unionSdf(vPosition);
                float mask = 1.0 - smoothstep(-1.5, 0.5, sdf);

                if (uMaskPass == 1) {
                    if (mask <= 0.001) {
                        discard;
                    }
                    fragColor = vec4(mask);
                    return;
                }

                float shadowAlpha = max(uGlass3.x, 0.0);
                float shadow = 0.0;
                if (mask < 0.999 && shadowAlpha > 0.001) {
                    float sdfShadow = unionSdf(vPosition - vec2(0.0, uGlass3.z));
                    float distanceOutside = max(sdfShadow, 0.0);
                    float spread = max(uGlass3.y, 1.0);
                    float falloff = 1.0 / (spread * spread);
                    shadow = exp(-distanceOutside * distanceOutside * falloff) * 0.55 * shadowAlpha * (1.0 - mask);
                }

                if (mask <= 0.001) {
                    if (shadow > 0.001) {
                        shadow *= 1.0 - texture(uOccluderTex, vec2(vScreenUv.x, 1.0 - vScreenUv.y)).r;
                    }
                    if (shadow <= 0.001) {
                        discard;
                    }
                    fragColor = vec4(0.0, 0.0, 0.0, shadow);
                    return;
                }

                float inside = -sdf;
                float edge = smoothstep(8.0, 0.0, inside);

                float zRadius = max(uGlass0.y, 1.0);
                float e = 2.0;
                float hC = bevelHeight(inside, zRadius);
                vec2 hGrad = vec2(
                    bevelHeight(-unionSdf(vPosition + vec2(e, 0.0)), zRadius) - bevelHeight(-unionSdf(vPosition - vec2(e, 0.0)), zRadius),
                    bevelHeight(-unionSdf(vPosition + vec2(0.0, e)), zRadius) - bevelHeight(-unionSdf(vPosition - vec2(0.0, e)), zRadius)
                ) / (2.0 * e);
                vec3 normal = normalize(vec3(-hGrad, 1.0));
                float depth = smoothstep(0.0, zRadius, inside);

                vec2 pxToUv = vec2(1.0, -1.0) / max(uScreenSize, vec2(1.0));
                float ior = 1.5;
                float refrPow = 1.0 - 1.0 / ior;
                float thickness = hC * 2.0;
                float thickNorm = thickness / max(zRadius * 2.0, 1.0);
                vec2 refrPx;
                if (uGlass3.w < 0.5) {
                    vec2 surfaceRefr = hGrad * refrPow;
                    vec2 throughRefr = surfaceRefr * thickNorm * 0.5;
                    refrPx = (surfaceRefr * 2.0 + throughRefr) * uGlass0.z * 30.0;
                    vec2 centerDir = -localPx / max(halfSize, vec2(1.0));
                    refrPx += centerDir * uGlass0.z * 4.0 * depth;
                } else {
                    refrPx = -localPx * uGlass0.z * depth * 0.35;
                }
                float refrLength = length(refrPx);
                float maxShift = max(zRadius * 0.8, 1.0);
                if (refrLength > maxShift) {
                    refrPx *= maxShift / refrLength;
                }
                vec2 refraction = refrPx * pxToUv;

                vec2 noiseSample = localPx * 0.08;
                vec2 absPxToUv = vec2(1.0) / max(uScreenSize, vec2(1.0));
                vec2 micro = (vec2(hash(noiseSample), hash(noiseSample + vec2(37.0))) - 0.5) * uGlass1.w * 4.0 * absPxToUv;

                vec2 texUv = vec2(vScreenUv.x, 1.0 - vScreenUv.y);
                float chromaScale = uGlass0.w * 10.0 * edge;
                vec2 chromaOffset = normal.xy * chromaScale * pxToUv;
                vec2 baseUv = texUv + refraction + micro;

                vec3 sharp = sampleRgb(uBgTex, baseUv, chromaOffset);
                vec3 blur = sampleRgb(uBlurTex, baseUv, chromaOffset);
                vec3 color = mix(sharp, blur, 1.0 - edge * 0.15);

                color *= 1.0 + uGlass2.w;
                float luminance = dot(color, vec3(0.299, 0.587, 0.114));
                color = mix(vec3(luminance), color, 1.0 + uGlass2.y);
                color = mix(color, color * vec3(0.92, 0.95, 1.05), uGlass2.z);

                float topBias = 0.5 + 0.5 * (-localPx.y / max(halfSize.y, 1.0));
                float thinFade = smoothstep(1.0, 4.0, rowThickness(vPosition));
                color = applyGlassLighting(color, uGlass1, sdf, edge, depth, normal, topBias, thinFade);

                fragColor = vec4(color, mask * clamp(uGlass2.x, 0.0, 1.0));
            }
            """.formatted(CONNECTED_BOX_LIMIT, CONNECTED_BOX_LIMIT, CONNECTED_BOX_LIMIT, CONNECTED_BOX_LIMIT,
                CONNECTED_BOX_LIMIT, glassLightingFunction());
    }

    private static String indicatorVertexShader() {
        return """
            #version 330 core

            uniform vec4 uIndicators[%d];
            uniform vec2 uScreenSize;

            out vec2 vLocalPosition;
            flat out int vIndicatorIndex;

            const vec2 POSITIONS[6] = vec2[](
                vec2(-1.0, -1.0),
                vec2( 1.0, -1.0),
                vec2( 1.0,  1.0),
                vec2(-1.0, -1.0),
                vec2( 1.0,  1.0),
                vec2(-1.0,  1.0)
            );

            void main() {
                int indicatorIndex = gl_InstanceID;
                vec4 indicator = uIndicators[indicatorIndex];
                vec2 localPosition = POSITIONS[gl_VertexID] * indicator.z;
                float sine = sin(indicator.w);
                float cosine = cos(indicator.w);
                vec2 rotatedPosition = vec2(
                    localPosition.x * cosine - localPosition.y * sine,
                    localPosition.x * sine + localPosition.y * cosine
                );
                vec2 pixelPosition = indicator.xy + rotatedPosition;

                vLocalPosition = localPosition;
                vIndicatorIndex = indicatorIndex;

                vec2 ndc = vec2(
                    pixelPosition.x / uScreenSize.x * 2.0 - 1.0,
                    1.0 - pixelPosition.y / uScreenSize.y * 2.0
                );
                gl_Position = vec4(ndc, 0.0, 1.0);
            }
            """.formatted(INDICATOR_BATCH_SIZE);
    }

    private static String indicatorFragmentShader() {
        return """
            #version 330 core

            uniform vec4 uIndicatorParams[%d];
            uniform vec4 uIndicatorColors[%d];

            in vec2 vLocalPosition;
            flat in int vIndicatorIndex;
            out vec4 fragColor;

            float segmentDistance(vec2 point, vec2 start, vec2 end) {
                vec2 segment = end - start;
                float denominator = max(dot(segment, segment), 0.0001);
                float amount = clamp(dot(point - start, segment) / denominator, 0.0, 1.0);
                return length(point - (start + segment * amount));
            }

            void main() {
                vec4 params = uIndicatorParams[vIndicatorIndex];
                vec4 color = uIndicatorColors[vIndicatorIndex];
                float size = max(params.x, 1.0);
                float thickness = max(params.y, 0.75);
                float glowRadius = max(params.z, 0.0);
                float pulse = clamp(params.w, 0.0, 1.0);

                vec2 tip = vec2(0.0, -size * 0.66);
                vec2 leftWing = vec2(-size * 0.62, size * 0.08);
                vec2 rightWing = vec2(size * 0.62, size * 0.08);
                float distanceToArrow = min(
                    segmentDistance(vLocalPosition, tip, leftWing),
                    segmentDistance(vLocalPosition, tip, rightWing)
                );

                float antialiasWidth = max(fwidth(distanceToArrow), 0.7);
                float core = 1.0 - smoothstep(
                    thickness - antialiasWidth,
                    thickness + antialiasWidth,
                    distanceToArrow
                );
                float glow = 0.0;
                if (glowRadius > 0.01) {
                    glow = 1.0 - smoothstep(thickness, thickness + glowRadius, distanceToArrow);
                    glow *= glow;
                }

                float glowStrength = glow * (0.24 + pulse * 0.18) * (1.0 - core * 0.55);
                float alpha = clamp(core + glowStrength, 0.0, 1.0) * color.a;
                if (alpha <= 0.001) {
                    discard;
                }

                vec3 highlightedColor = mix(color.rgb, vec3(1.0), 0.16 + pulse * 0.10);
                fragColor = vec4(mix(color.rgb, highlightedColor, core), alpha);
            }
            """.formatted(INDICATOR_BATCH_SIZE, INDICATOR_BATCH_SIZE);
    }

    private static String silhouetteCompositeFragmentShader() {
        return """
            #version 330 core

            uniform sampler2D uBlurTexture;
            uniform sampler2D uMaskTexture;
            uniform sampler2D uArmorMaskTexture;
            uniform sampler2D uOccludedMaskTexture;
            uniform vec4 uColor;
            uniform vec2 uTexelSize;
            uniform float uInsetPixels;
            uniform float uLineAlpha;
            uniform float uArmoredLineAlpha;
            uniform float uThroughBlockLineAlpha;

            in vec2 vUv;
            out vec4 fragColor;

            float maskAt(vec2 uv) {
                return texture(uMaskTexture, clamp(uv, vec2(0.0), vec2(1.0))).a;
            }

            float blurredAt(vec2 uv) {
                return texture(uBlurTexture, clamp(uv, vec2(0.0), vec2(1.0))).a;
            }

            float armorMaskAt(vec2 uv) {
                return texture(uArmorMaskTexture, clamp(uv, vec2(0.0), vec2(1.0))).a;
            }

            float occludedMaskAt(vec2 uv) {
                return texture(uOccludedMaskTexture, clamp(uv, vec2(0.0), vec2(1.0))).a;
            }

            void main() {
                float blurredAlpha = blurredAt(vUv);
                float bodyAlpha = texture(uMaskTexture, vUv).a;
                vec2 inset = uTexelSize * max(uInsetPixels, 0.0);
                vec2 diagonalInset = inset * 0.70710678;

                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2( inset.x, 0.0)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2(-inset.x, 0.0)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2(0.0,  inset.y)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2(0.0, -inset.y)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2( diagonalInset.x,  diagonalInset.y)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2(-diagonalInset.x,  diagonalInset.y)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2( diagonalInset.x, -diagonalInset.y)));
                blurredAlpha = max(blurredAlpha, blurredAt(vUv + vec2(-diagonalInset.x, -diagonalInset.y)));

                float erodedBodyAlpha = bodyAlpha;
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2( inset.x, 0.0)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2(-inset.x, 0.0)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2(0.0,  inset.y)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2(0.0, -inset.y)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2( diagonalInset.x,  diagonalInset.y)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2(-diagonalInset.x,  diagonalInset.y)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2( diagonalInset.x, -diagonalInset.y)));
                erodedBodyAlpha = min(erodedBodyAlpha, maskAt(vUv + vec2(-diagonalInset.x, -diagonalInset.y)));

                float armorAlpha = armorMaskAt(vUv);
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2( inset.x, 0.0)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2(-inset.x, 0.0)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2(0.0,  inset.y)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2(0.0, -inset.y)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2( diagonalInset.x,  diagonalInset.y)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2(-diagonalInset.x,  diagonalInset.y)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2( diagonalInset.x, -diagonalInset.y)));
                armorAlpha = max(armorAlpha, armorMaskAt(vUv + vec2(-diagonalInset.x, -diagonalInset.y)));

                float occludedAlpha = occludedMaskAt(vUv);
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2( inset.x, 0.0)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2(-inset.x, 0.0)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2(0.0,  inset.y)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2(0.0, -inset.y)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2( diagonalInset.x,  diagonalInset.y)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2(-diagonalInset.x,  diagonalInset.y)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2( diagonalInset.x, -diagonalInset.y)));
                occludedAlpha = max(occludedAlpha, occludedMaskAt(vUv + vec2(-diagonalInset.x, -diagonalInset.y)));

                float outerAlpha = max(blurredAlpha - bodyAlpha, 0.0);
                float innerAlpha = max(bodyAlpha - erodedBodyAlpha, 0.0);
                float shadowAlpha = pow(clamp(outerAlpha, 0.0, 1.0), 1.35) * 0.65 * uColor.a;
                float baseLineStrength = mix(clamp(uLineAlpha, 0.0, 1.0), clamp(uArmoredLineAlpha, 0.0, 1.0), clamp(armorAlpha, 0.0, 1.0));
                float lineStrength = mix(baseLineStrength, clamp(uThroughBlockLineAlpha, 0.0, 1.0), clamp(occludedAlpha, 0.0, 1.0));
                float lineAlpha = innerAlpha * lineStrength;
                float finalAlpha = max(shadowAlpha, lineAlpha);

                if (finalAlpha <= 0.001) {
                    discard;
                }

                fragColor = vec4(uColor.rgb, finalAlpha);
            }
            """;
    }

    private int vertexArray = 0;
    private int triangleVertexArray = 0;
    private int triangleVertexBuffer = 0;
    private int triangleArmorVertexBuffer = 0;
    private int blurProgram = 0;
    private int roundedBlurProgram = 0;
    private int shadowProgram = 0;
    private int liquidGlassProgram = 0;
    private int connectedLiquidGlassProgram = 0;
    private int indicatorProgram = 0;
    private int maskProgram = 0;
    private int occludedMaskProgram = 0;
    private int silhouetteCompositeProgram = 0;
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
    private int connectedGlassRadiusUniform = -1;
    private int connectedGlassBoundRectUniform = -1;
    private int connectedGlass0Uniform = -1;
    private int connectedGlass1Uniform = -1;
    private int connectedGlass2Uniform = -1;
    private int connectedGlass3Uniform = -1;
    private int indicatorTransformsUniform = -1;
    private int indicatorScreenSizeUniform = -1;
    private int indicatorParamsUniform = -1;
    private int indicatorColorsUniform = -1;
    private int maskScreenSizeUniform = -1;
    private int maskDepthScaleUniform = -1;
    private int maskDepthOffsetUniform = -1;
    private int occludedMaskScreenSizeUniform = -1;
    private int occludedMaskDepthScaleUniform = -1;
    private int occludedMaskDepthOffsetUniform = -1;
    private int occludedDepthTextureUniform = -1;
    private int occludedDepthEpsilonUniform = -1;
    private int occludedSelfDepthTextureUniform = -1;
    private int occludedSelfDepthEpsilonUniform = -1;
    private int occludedArmorDepthTextureUniform = -1;
    private int occludedArmorDepthEpsilonUniform = -1;
    private int occludedArmorMaskTextureUniform = -1;
    private int occludedArmorMaskDepthEpsilonUniform = -1;
    private int occludedArmorMaskPaddingPixelsUniform = -1;
    private int occludedReversedDepthUniform = -1;
    private int silhouetteBlurTextureUniform = -1;
    private int silhouetteMaskTextureUniform = -1;
    private int silhouetteArmorMaskTextureUniform = -1;
    private int silhouetteOccludedMaskTextureUniform = -1;
    private int silhouetteColorUniform = -1;
    private int silhouetteTexelSizeUniform = -1;
    private int silhouetteInsetPixelsUniform = -1;
    private int silhouetteLineAlphaUniform = -1;
    private int silhouetteArmoredLineAlphaUniform = -1;
    private int silhouetteThroughBlockLineAlphaUniform = -1;

    private final RenderTexture sourceTexture = new RenderTexture(true);
    private final RenderTexture layerCopyTexture = new RenderTexture(false);
    private final RenderTexture glassOccluderTexture = new RenderTexture(true);
    private final float[] occluderClearColor = new float[4];
    private boolean glassOccluderCleared = false;
    private final RenderTexture blurPingTexture = new RenderTexture(true);
    private final RenderTexture blurPongTexture = new RenderTexture(true);
    private final RenderTexture silhouetteMaskTexture = new RenderTexture(true);
    private final RenderTexture silhouetteArmorMaskTexture = new RenderTexture(true);
    private final RenderTexture silhouetteOccludedMaskTexture = new RenderTexture(true);
    private final RenderTexture silhouetteSelfDepthTexture = new RenderTexture(true, true);
    private final RenderTexture silhouetteArmorDepthTexture = new RenderTexture(true, true);
    private final RenderTexture silhouetteBlurPingTexture = new RenderTexture(true);
    private final RenderTexture silhouetteBlurPongTexture = new RenderTexture(true);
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
    private boolean silhouetteClearFull = true;
    private int silhouetteClearX;
    private int silhouetteClearY;
    private int silhouetteClearWidth;
    private int silhouetteClearHeight;
    private boolean silhouetteDirtyValid = false;
    private int silhouetteDirtyX0;
    private int silhouetteDirtyY0;
    private int silhouetteDirtyX1;
    private int silhouetteDirtyY1;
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

        GLState state = GLState.capture();
        try {
            prepareCommonState();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
            GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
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

    public void drawSilhouetteShadow(float frameWidth, float frameHeight, float[] vertices, float blurRadius, float insetPixels, float lineAlpha, Color color) {
        drawSilhouetteShadow(frameWidth, frameHeight, vertices, null, blurRadius, insetPixels, lineAlpha, lineAlpha, lineAlpha, false, color);
    }

    public void drawSilhouetteShadow(float frameWidth, float frameHeight, float[] vertices, float[] armorVertices, float blurRadius, float insetPixels, float lineAlpha, float armoredLineAlpha, float throughBlockLineAlpha, Color color) {
        drawSilhouetteShadow(frameWidth, frameHeight, vertices, armorVertices, blurRadius, insetPixels, lineAlpha, armoredLineAlpha, throughBlockLineAlpha, false, color);
    }

    public void drawSilhouetteShadow(float frameWidth, float frameHeight, float[] vertices, float[] armorVertices, float blurRadius, float insetPixels, float lineAlpha, float armoredLineAlpha, float throughBlockLineAlpha, boolean reversedDepth, Color color) {
        drawSilhouetteShadow(frameWidth, frameHeight, vertices, armorVertices, blurRadius, insetPixels, lineAlpha, armoredLineAlpha, throughBlockLineAlpha, reversedDepth, color, 0, 0, 0, 0);
    }

    public void drawSilhouetteShadow(float frameWidth, float frameHeight, float[] vertices, float[] armorVertices, float blurRadius, float insetPixels, float lineAlpha, float armoredLineAlpha, float throughBlockLineAlpha, boolean reversedDepth, Color color, int targetFramebuffer, int targetWidth, int targetHeight, int sourceDepthTexture) {
        FloatBuffer vertexBuffer = directFloatBuffer(vertices);
        FloatBuffer armorVertexBuffer = directFloatBuffer(armorVertices);
        drawSilhouetteShadow(
                frameWidth,
                frameHeight,
                vertexBuffer,
                vertices == null ? 0 : vertices.length / 3,
                armorVertexBuffer,
                armorVertices == null ? 0 : armorVertices.length / 3,
                blurRadius,
                insetPixels,
                lineAlpha,
                armoredLineAlpha,
                throughBlockLineAlpha,
                reversedDepth,
                color,
                targetFramebuffer,
                targetWidth,
                targetHeight,
                sourceDepthTexture
        );
    }

    public void drawSilhouetteShadow(float frameWidth, float frameHeight, FloatBuffer vertices, int vertexCount, FloatBuffer armorVertices, int armorVertexCount, float blurRadius, float insetPixels, float lineAlpha, float armoredLineAlpha, float throughBlockLineAlpha, boolean reversedDepth, Color color, int targetFramebuffer, int targetWidth, int targetHeight, int sourceDepthTexture) {
        if (frameWidth <= 0f || frameHeight <= 0f || vertices == null || color == null || color.getAlpha() <= 0)
            return;

        if (vertexCount < 3)
            return;
        if (vertices.remaining() < vertexCount * 3)
            return;
        if (armorVertices == null || armorVertexCount < 3 || armorVertices.remaining() < armorVertexCount * 3) {
            armorVertices = null;
            armorVertexCount = 0;
        }

        ensureInitialized();

        GLState state = GLState.capture();
        GLState renderState = targetFramebuffer > 0 && targetWidth > 0 && targetHeight > 0
                ? state.withRenderTarget(targetFramebuffer, targetWidth, targetHeight)
                : state;
        try {
            int viewportWidth = Math.max(1, renderState.viewportWidth);
            int viewportHeight = Math.max(1, renderState.viewportHeight);
            float requestedRadius = Math.max(0f, blurRadius);
            int downscale = silhouetteDownscale(requestedRadius);
            int textureWidth = Math.max(1, (int) Math.ceil(viewportWidth / (float) downscale));
            int textureHeight = Math.max(1, (int) Math.ceil(viewportHeight / (float) downscale));
            float textureRadius = clamp(requestedRadius / downscale, 0f, 24);
            float[] bounds = silhouetteBounds(vertices, vertexCount, armorVertices, armorVertexCount);
            float padding = silhouettePadding(frameWidth, frameHeight, viewportWidth, viewportHeight, downscale, textureRadius, insetPixels);
            markSilhouetteRegion(frameWidth, frameHeight, bounds, padding);

            float regionU0 = 0f;
            float regionV0 = 0f;
            float regionU1 = 1f;
            float regionV1 = 1f;
            if (bounds != null) {
                regionU0 = clamp((bounds[0] - padding) / frameWidth, 0f, 1f);
                regionU1 = clamp((bounds[2] + padding) / frameWidth, 0f, 1f);
                regionV0 = clamp(1f - (bounds[3] + padding) / frameHeight, 0f, 1f);
                regionV1 = clamp(1f - (bounds[1] - padding) / frameHeight, 0f, 1f);
                if (regionU0 >= regionU1 || regionV0 >= regionV1)
                    return;
            }
            int insetTexelsX = (int) Math.ceil(Math.max(0f, insetPixels) / frameWidth * textureWidth) + 2;
            int insetTexelsY = (int) Math.ceil(Math.max(0f, insetPixels) / frameHeight * textureHeight) + 2;
            int radiusTexels = (int) Math.ceil(textureRadius) + 2;
            int pongX0 = Math.max(0, (int) Math.floor(regionU0 * textureWidth) - insetTexelsX);
            int pongX1 = Math.min(textureWidth, (int) Math.ceil(regionU1 * textureWidth) + insetTexelsX);
            int pongY0 = Math.max(0, (int) Math.floor(regionV0 * textureHeight) - insetTexelsY);
            int pongY1 = Math.min(textureHeight, (int) Math.ceil(regionV1 * textureHeight) + insetTexelsY);
            int pingY0 = Math.max(0, pongY0 - radiusTexels);
            int pingY1 = Math.min(textureHeight, pongY1 + radiusTexels);

            ensureSilhouetteTextures(viewportWidth, viewportHeight, textureWidth, textureHeight);
            prepareSilhouetteClearRegion(bounds, frameWidth, frameHeight, viewportWidth, viewportHeight);
            uploadTriangleBuffer(vertices, vertexCount, triangleVertexBuffer);
            uploadTriangleBuffer(armorVertices, armorVertexCount, triangleArmorVertexBuffer);
            renderSilhouetteMask(frameWidth, frameHeight, triangleVertexBuffer, vertexCount, viewportWidth, viewportHeight, silhouetteMaskTexture);
            renderSilhouetteMask(frameWidth, frameHeight, triangleArmorVertexBuffer, armorVertexCount, viewportWidth, viewportHeight, silhouetteMaskTexture, false);
            renderSilhouetteMask(frameWidth, frameHeight, triangleArmorVertexBuffer, armorVertexCount, viewportWidth, viewportHeight, silhouetteArmorMaskTexture);
            renderSelfDepthMask(frameWidth, frameHeight, triangleVertexBuffer, vertexCount, viewportWidth, viewportHeight, reversedDepth);
            renderArmorDepthMask(frameWidth, frameHeight, triangleArmorVertexBuffer, armorVertexCount, viewportWidth, viewportHeight, reversedDepth);
            renderOccludedSilhouetteMask(frameWidth, frameHeight, triangleVertexBuffer, vertexCount, triangleArmorVertexBuffer, armorVertexCount, viewportWidth, viewportHeight, reversedDepth, sourceDepthTexture);
            enableScissor(pongX0, pingY0, pongX1 - pongX0, pingY1 - pingY0);
            renderBlurPass(silhouetteMaskTexture.texture, silhouetteBlurPingTexture.framebuffer, textureWidth, textureHeight, textureRadius, 1f, 0f);
            enableScissor(pongX0, pongY0, pongX1 - pongX0, pongY1 - pongY0);
            renderBlurPass(silhouetteBlurPingTexture.texture, silhouetteBlurPongTexture.framebuffer, textureWidth, textureHeight, textureRadius, 0f, 1f);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            drawSilhouetteComposite(renderState, frameWidth, frameHeight, Math.max(0f, insetPixels), clamp(lineAlpha, 0f, 1f), clamp(armoredLineAlpha, 0f, 1f), clamp(throughBlockLineAlpha, 0f, 1f), color,
                    regionU0, regionV0, regionU1, regionV1);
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
        if (useVulkan()) {
            VulkanUiEffects.drawEffects(frameWidth, frameHeight, blurRequests, shadowRequests, glassRequests, connectedGlassRequests);
            return;
        }

        ensureInitialized();

        GLState state = GLState.capture();
        try {
            if (hasGlassRequests) {
                drawGlassRequests(frameWidth, frameHeight, state, glassRequests);
            }
            if (hasConnectedGlassRequests) {
                drawConnectedGlassRequests(frameWidth, frameHeight, state, connectedGlassRequests);
            }

            if (hasBlurRequests) {
                int viewportWidth = Math.max(1, state.viewportWidth);
                int viewportHeight = Math.max(1, state.viewportHeight);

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

    private void ensureSilhouetteTextures(int maskWidth, int maskHeight, int blurWidth, int blurHeight) {
        if (silhouetteMaskTexture.framebuffer != 0
                && silhouetteMaskTexture.width == maskWidth && silhouetteMaskTexture.height == maskHeight
                && silhouetteBlurPongTexture.framebuffer != 0
                && silhouetteBlurPongTexture.width == blurWidth && silhouetteBlurPongTexture.height == blurHeight)
            return;

        silhouetteDirtyValid = false;
        silhouetteMaskTexture.resize(maskWidth, maskHeight);
        silhouetteArmorMaskTexture.resize(maskWidth, maskHeight);
        silhouetteOccludedMaskTexture.resize(maskWidth, maskHeight);
        silhouetteSelfDepthTexture.resize(maskWidth, maskHeight);
        silhouetteArmorDepthTexture.resize(maskWidth, maskHeight);
        silhouetteBlurPingTexture.resize(blurWidth, blurHeight);
        silhouetteBlurPongTexture.resize(blurWidth, blurHeight);
    }

    private void renderSilhouetteMask(float frameWidth, float frameHeight, int vertexBuffer, int vertexCount, int viewportWidth, int viewportHeight, RenderTexture targetTexture) {
        renderSilhouetteMask(frameWidth, frameHeight, vertexBuffer, vertexCount, viewportWidth, viewportHeight, targetTexture, true);
    }

    private void prepareSilhouetteClearRegion(float[] bounds, float frameWidth, float frameHeight, int viewportWidth, int viewportHeight) {
        int x0 = 0;
        int y0 = 0;
        int x1 = viewportWidth;
        int y1 = viewportHeight;
        if (bounds != null) {
            float scaleX = viewportWidth / frameWidth;
            float scaleY = viewportHeight / frameHeight;
            x0 = Math.clamp((int) Math.floor(bounds[0] * scaleX) - 2, 0, viewportWidth);
            x1 = Math.clamp((int) Math.ceil(bounds[2] * scaleX) + 2, 0, viewportWidth);
            y0 = Math.clamp((int) Math.floor((frameHeight - bounds[3]) * scaleY) - 2, 0, viewportHeight);
            y1 = Math.clamp((int) Math.ceil((frameHeight - bounds[1]) * scaleY) + 2, 0, viewportHeight);
        }

        if (silhouetteDirtyValid) {
            int clearX0 = Math.min(x0, silhouetteDirtyX0);
            int clearY0 = Math.min(y0, silhouetteDirtyY0);
            int clearX1 = Math.max(x1, silhouetteDirtyX1);
            int clearY1 = Math.max(y1, silhouetteDirtyY1);
            silhouetteClearFull = false;
            silhouetteClearX = clearX0;
            silhouetteClearY = clearY0;
            silhouetteClearWidth = Math.max(0, clearX1 - clearX0);
            silhouetteClearHeight = Math.max(0, clearY1 - clearY0);
        } else {
            silhouetteClearFull = true;
        }

        silhouetteDirtyValid = true;
        silhouetteDirtyX0 = x0;
        silhouetteDirtyY0 = y0;
        silhouetteDirtyX1 = x1;
        silhouetteDirtyY1 = y1;
    }

    private void applySilhouetteClearScissor() {
        if (!silhouetteClearFull)
            enableScissor(silhouetteClearX, silhouetteClearY, silhouetteClearWidth, silhouetteClearHeight);
    }

    private void renderSilhouetteMask(float frameWidth, float frameHeight, int vertexBuffer, int vertexCount, int viewportWidth, int viewportHeight, RenderTexture targetTexture, boolean clear) {
        prepareCommonState();
        GL11.glDisable(GL11.GL_BLEND);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targetTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        applySilhouetteClearScissor();
        if (clear)
            clearColorAttachment();

        if (vertexBuffer == 0 || vertexCount < 3)
            return;

        GL20.glUseProgram(maskProgram);
        GL20.glUniform2f(maskScreenSizeUniform, frameWidth, frameHeight);
        setTriangleDepthTransform(maskDepthScaleUniform, maskDepthOffsetUniform, 1f, 0f);
        drawTriangleBuffer(vertexBuffer, vertexCount);
    }

    private void renderSelfDepthMask(float frameWidth, float frameHeight, int vertexBuffer, int vertexCount, int viewportWidth, int viewportHeight, boolean reversedDepth) {
        prepareCommonState();
        GL11.glDisable(GL11.GL_BLEND);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, silhouetteSelfDepthTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        applySilhouetteClearScissor();
        clearColorAttachment();
        clearDepthAttachment(reversedDepth ? 0f : 1f);

        if (vertexBuffer == 0 || vertexCount < 3)
            return;

        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(reversedDepth ? GL11.GL_GREATER : GL11.GL_LESS);
        GL20.glUseProgram(maskProgram);
        GL20.glUniform2f(maskScreenSizeUniform, frameWidth, frameHeight);
        setTriangleDepthTransform(maskDepthScaleUniform, maskDepthOffsetUniform, 1f, 0f);
        drawTriangleBuffer(vertexBuffer, vertexCount);
    }

    private void renderArmorDepthMask(float frameWidth, float frameHeight, int armorVertexBuffer, int armorVertexCount, int viewportWidth, int viewportHeight, boolean reversedDepth) {
        prepareCommonState();
        GL11.glDisable(GL11.GL_BLEND);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, silhouetteArmorDepthTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        applySilhouetteClearScissor();
        clearColorAttachment();
        clearDepthAttachment(reversedDepth ? 0f : 1f);

        if (armorVertexBuffer == 0 || armorVertexCount < 3)
            return;

        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(reversedDepth ? GL11.GL_GREATER : GL11.GL_LESS);
        GL20.glUseProgram(maskProgram);
        GL20.glUniform2f(maskScreenSizeUniform, frameWidth, frameHeight);
        setTriangleDepthTransform(maskDepthScaleUniform, maskDepthOffsetUniform, 4095f / 4096f, 0f);
        drawTriangleBuffer(armorVertexBuffer, armorVertexCount);
    }

    private void renderOccludedSilhouetteMask(float frameWidth, float frameHeight, int vertexBuffer, int vertexCount, int armorVertexBuffer, int armorVertexCount, int viewportWidth, int viewportHeight, boolean reversedDepth, int sceneDepthTexture) {
        prepareCommonState();
        GL11.glDisable(GL11.GL_BLEND);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, silhouetteOccludedMaskTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        applySilhouetteClearScissor();
        clearColorAttachment();

        if (sceneDepthTexture <= 0 || vertexCount < 3 && armorVertexCount < 3)
            return;

        GL20.glUseProgram(occludedMaskProgram);
        GL20.glUniform2f(occludedMaskScreenSizeUniform, frameWidth, frameHeight);
        setTriangleDepthTransform(occludedMaskDepthScaleUniform, occludedMaskDepthOffsetUniform, 1f, 0f);
        GL20.glUniform1i(occludedDepthTextureUniform, 0);
        GL20.glUniform1f(occludedDepthEpsilonUniform, 0.0005f);
        GL20.glUniform1i(occludedSelfDepthTextureUniform, 1);
        GL20.glUniform1f(occludedSelfDepthEpsilonUniform, 0.00075f);
        GL20.glUniform1i(occludedArmorDepthTextureUniform, 2);
        GL20.glUniform1f(occludedArmorDepthEpsilonUniform, 0.001f);
        GL20.glUniform1i(occludedArmorMaskTextureUniform, 3);
        GL20.glUniform1f(occludedArmorMaskDepthEpsilonUniform, 0.004f);
        GL20.glUniform1f(occludedArmorMaskPaddingPixelsUniform, 6f);
        GL20.glUniform1f(occludedReversedDepthUniform, reversedDepth ? 1f : 0f);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL33.glBindSampler(0, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sceneDepthTexture);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL33.glBindSampler(1, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteSelfDepthTexture.depthTexture);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL33.glBindSampler(2, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteArmorDepthTexture.depthTexture);
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        GL33.glBindSampler(3, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteArmorMaskTexture.texture);
        drawTriangleBuffer(vertexBuffer, vertexCount);
        setTriangleDepthTransform(occludedMaskDepthScaleUniform, occludedMaskDepthOffsetUniform, 4095f / 4096f, 0f);
        drawTriangleBuffer(armorVertexBuffer, armorVertexCount);
    }

    private void setTriangleDepthTransform(int scaleUniform, int offsetUniform, float scale, float offset) {
        GL20.glUniform1f(scaleUniform, scale);
        GL20.glUniform1f(offsetUniform, offset);
    }

    private void uploadTriangleBuffer(FloatBuffer vertices, int vertexCount, int vertexBuffer) {
        if (vertices == null || vertexBuffer == 0 || vertexCount < 3)
            return;

        FloatBuffer uploadVertices = vertices.duplicate();
        uploadVertices.limit(uploadVertices.position() + vertexCount * 3);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexBuffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, uploadVertices, GL15.GL_STREAM_DRAW);
    }

    private void drawTriangleBuffer(int vertexBuffer, int vertexCount) {
        if (vertexBuffer == 0 || vertexCount < 3)
            return;

        GL30.glBindVertexArray(triangleVertexArray);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexBuffer);
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 3 * Float.BYTES, 0L);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, vertexCount);
    }

    private void drawSilhouetteComposite(GLState state, float frameWidth, float frameHeight, float insetPixels, float lineAlpha, float armoredLineAlpha, float throughBlockLineAlpha, Color color,
                                         float regionU0, float regionV0, float regionU1, float regionV1) {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
        GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
        prepareCommonState();
        int scissorX0 = (int) Math.floor(regionU0 * state.viewportWidth);
        int scissorY0 = (int) Math.floor(regionV0 * state.viewportHeight);
        int scissorX1 = (int) Math.ceil(regionU1 * state.viewportWidth);
        int scissorY1 = (int) Math.ceil(regionV1 * state.viewportHeight);
        enableScissor(state.viewportX + scissorX0, state.viewportY + scissorY0, scissorX1 - scissorX0, scissorY1 - scissorY0);
        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL20.glUseProgram(silhouetteCompositeProgram);
        GL20.glUniform1i(silhouetteBlurTextureUniform, 0);
        GL20.glUniform1i(silhouetteMaskTextureUniform, 1);
        GL20.glUniform1i(silhouetteArmorMaskTextureUniform, 2);
        GL20.glUniform1i(silhouetteOccludedMaskTextureUniform, 3);
        GL20.glUniform2f(silhouetteTexelSizeUniform, 1f / frameWidth, 1f / frameHeight);
        GL20.glUniform1f(silhouetteInsetPixelsUniform, insetPixels);
        GL20.glUniform1f(silhouetteLineAlphaUniform, lineAlpha);
        GL20.glUniform1f(silhouetteArmoredLineAlphaUniform, armoredLineAlpha);
        GL20.glUniform1f(silhouetteThroughBlockLineAlphaUniform, throughBlockLineAlpha);
        GL20.glUniform4f(
                silhouetteColorUniform,
                color.getRed() / 255f,
                color.getGreen() / 255f,
                color.getBlue() / 255f,
                color.getAlpha() / 255f
        );

        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteBlurPongTexture.texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL33.glBindSampler(1, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteMaskTexture.texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL33.glBindSampler(2, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteArmorMaskTexture.texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        GL33.glBindSampler(3, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, silhouetteOccludedMaskTexture.texture);
        GL30.glBindVertexArray(vertexArray);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private static void enableScissor(int x, int y, int width, int height) {
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(x, y, Math.max(0, width), Math.max(0, height));
    }

    private static int silhouetteDownscale(float blurRadius) {
        if (blurRadius <= 24)
            return 1;

        return Math.max(1, Math.min(4, (int) Math.ceil(blurRadius / 24)));
    }

    private static void markLayerRect(float frameWidth, float frameHeight, float x, float y, float width, float height) {
        GraphicsApiCompatibility.markLayerRegion(frameWidth, frameHeight, x, y, x + width, y + height);
    }

    private static void markSilhouetteRegion(float frameWidth, float frameHeight, float[] bounds, float padding) {
        if (!GraphicsApiCompatibility.isRegionTrackingActive())
            return;

        if (bounds == null) {
            GraphicsApiCompatibility.markWholeLayer();
            return;
        }

        GraphicsApiCompatibility.markLayerRegion(frameWidth, frameHeight,
                bounds[0] - padding, bounds[1] - padding, bounds[2] + padding, bounds[3] + padding);
    }

    private static float silhouettePadding(float frameWidth, float frameHeight, int viewportWidth, int viewportHeight,
                                           int downscale, float textureRadius, float insetPixels) {
        float frameUnitsPerPixel = Math.max(frameWidth / viewportWidth, frameHeight / viewportHeight);
        float blurReach = (textureRadius + 4f) * downscale * frameUnitsPerPixel;
        return blurReach + Math.max(insetPixels, 0f) + 2f;
    }

    private static float[] silhouetteBounds(FloatBuffer vertices, int vertexCount,
                                            FloatBuffer armorVertices, int armorVertexCount) {
        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        includeTriangleBounds(vertices, vertexCount, bounds);
        includeTriangleBounds(armorVertices, armorVertexCount, bounds);
        if (!(bounds[0] <= bounds[2] && bounds[1] <= bounds[3]))
            return null;

        return bounds;
    }

    private static void includeTriangleBounds(FloatBuffer vertices, int vertexCount, float[] bounds) {
        if (vertices == null || vertexCount < 3)
            return;

        int start = vertices.position();
        float minX = bounds[0];
        float minY = bounds[1];
        float maxX = bounds[2];
        float maxY = bounds[3];
        for (int i = 0; i < vertexCount; i++) {
            int index = start + i * 3;
            float x = vertices.get(index);
            float y = vertices.get(index + 1);
            if (Float.isNaN(x) || Float.isNaN(y)) {
                bounds[0] = Float.NaN;
                return;
            }
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
        bounds[0] = minX;
        bounds[1] = minY;
        bounds[2] = maxX;
        bounds[3] = maxY;
    }

    private static FloatBuffer directFloatBuffer(float[] values) {
        if (values == null)
            return null;

        FloatBuffer buffer = BufferUtils.createFloatBuffer(values.length);
        buffer.put(values);
        buffer.flip();
        return buffer;
    }

    private void clearColorAttachment() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer clearColor = stack.floats(0f, 0f, 0f, 0f);
            GL30.glClearBufferfv(GL11.GL_COLOR, 0, clearColor);
        }
    }

    private void clearDepthAttachment(float depth) {
        GL11.glDepthMask(true);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer clearDepth = stack.floats(depth);
            GL30.glClearBufferfv(GL11.GL_DEPTH, 0, clearDepth);
        }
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

    private void ensureBlurTexture(GLState state, int viewportWidth, int viewportHeight, float blurRadius) {
        ensureBackgroundTextures(state, viewportWidth, viewportHeight, blurRadius);
    }

    private void ensureBackgroundTextures(GLState state, int viewportWidth, int viewportHeight, float blurRadius) {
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

    private void captureBackgroundSource(GLState state, int viewportWidth, int viewportHeight) {
        boolean compatibilityLayer = GraphicsApiCompatibility.isLayerActive();
        if (compatibilityLayer)
            GraphicsApiCompatibility.requestBackdrop();
        int backdropTexture = compatibilityLayer ? GraphicsApiCompatibility.getActiveBackdropTexture() : 0;

        prepareCommonState();
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        if (backdropTexture == 0) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceTexture.texture);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, state.viewportX, state.viewportY, viewportWidth, viewportHeight);
            return;
        }

        layerCopyTexture.resize(viewportWidth, viewportHeight);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, state.viewportX, state.viewportY, viewportWidth, viewportHeight);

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

    private void drawGlassRequests(float frameWidth, float frameHeight, GLState state, List<GlassRequest> requests) {
        int viewportWidth = Math.max(1, state.viewportWidth);
        int viewportHeight = Math.max(1, state.viewportHeight);
        float blurRadius = 0f;
        for (int i = 0, n = requests.size(); i < n; i++) {
            GlassRequest request = requests.get(i);
            if (isDrawableGlassRequest(request))
                blurRadius = Math.max(blurRadius, clamp(request.blurAmount * 24f, 0f, 24f));
        }

        ensureBackgroundTextures(state, viewportWidth, viewportHeight, blurRadius);
        prepareGlassOccluder(viewportWidth, viewportHeight);

        prepareCommonState();
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
        GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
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

    private void drawGlassWithOccluder(GLState state, int viewportWidth, int viewportHeight,
                                       int maskPassUniform, int instanceCount) {
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, glassOccluderTexture.framebuffer);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
        GL20.glBlendEquationSeparate(GL14.GL_MAX, GL14.GL_MAX);
        GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ONE);
        GL20.glUniform1i(maskPassUniform, 1);
        GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 6, instanceCount);

        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
        GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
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

    private void drawConnectedGlassRequests(float frameWidth, float frameHeight, GLState state, List<ConnectedGlassRequest> requests) {
        int viewportWidth = Math.max(1, state.viewportWidth);
        int viewportHeight = Math.max(1, state.viewportHeight);
        float blurRadius = 0f;
        for (int i = 0, n = requests.size(); i < n; i++) {
            ConnectedGlassRequest request = requests.get(i);
            if (isDrawableConnectedGlassRequest(request))
                blurRadius = Math.max(blurRadius, clamp(request.style.blurAmount * 24f, 0f, 24f));
        }

        ensureBackgroundTextures(state, viewportWidth, viewportHeight, blurRadius);
        prepareGlassOccluder(viewportWidth, viewportHeight);

        prepareCommonState();
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
        GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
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

    private static boolean isVerticallySorted(float[] boxes, int count) {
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

    private static int hudBlurDownscale(int viewportWidth, int viewportHeight) {
        long pixels = (long) viewportWidth * viewportHeight;
        if (pixels >= 7_000_000L)
            return 4;
        if (pixels >= 2_000_000L)
            return 3;
        return HUD_BLUR_BASE_DOWNSCALE;
    }

    private int drawBlurRequestBatch(float frameWidth, float frameHeight, GLState state,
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

        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
        GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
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
            glyphProgram = createProgram(glyphVertexShader(), glyphFragmentShader());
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

        GLState state = GLState.capture();
        try {
            prepareCommonState();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, state.drawFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, state.readFramebuffer);
            GL11.glViewport(state.viewportX, state.viewportY, state.viewportWidth, state.viewportHeight);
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
        if (maskProgram != 0) {
            GL20.glDeleteProgram(maskProgram);
            maskProgram = 0;
        }
        if (occludedMaskProgram != 0) {
            GL20.glDeleteProgram(occludedMaskProgram);
            occludedMaskProgram = 0;
        }
        if (silhouetteCompositeProgram != 0) {
            GL20.glDeleteProgram(silhouetteCompositeProgram);
            silhouetteCompositeProgram = 0;
        }
        resetUniformLocations();
        if (vertexArray != 0) {
            GL30.glDeleteVertexArrays(vertexArray);
            vertexArray = 0;
        }
        if (triangleVertexArray != 0) {
            GL30.glDeleteVertexArrays(triangleVertexArray);
            triangleVertexArray = 0;
        }
        if (triangleVertexBuffer != 0) {
            GL15.glDeleteBuffers(triangleVertexBuffer);
            triangleVertexBuffer = 0;
        }
        if (triangleArmorVertexBuffer != 0) {
            GL15.glDeleteBuffers(triangleArmorVertexBuffer);
            triangleArmorVertexBuffer = 0;
        }

        sourceTexture.destroy();
        layerCopyTexture.destroy();
        glassOccluderTexture.destroy();
        glassOccluderCleared = false;
        blurPingTexture.destroy();
        blurPongTexture.destroy();
        silhouetteMaskTexture.destroy();
        silhouetteArmorMaskTexture.destroy();
        silhouetteOccludedMaskTexture.destroy();
        silhouetteSelfDepthTexture.destroy();
        silhouetteArmorDepthTexture.destroy();
        silhouetteBlurPingTexture.destroy();
        silhouetteBlurPongTexture.destroy();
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
        if (triangleVertexArray == 0) {
            triangleVertexArray = GL30.glGenVertexArrays();
        }
        if (triangleVertexBuffer == 0) {
            triangleVertexBuffer = GL15.glGenBuffers();
        }
        if (triangleArmorVertexBuffer == 0) {
            triangleArmorVertexBuffer = GL15.glGenBuffers();
        }
        if (blurProgram == 0) {
            blurProgram = createProgram(fullscreenVertexShader(), blurFragmentShader());
        }
        if (roundedBlurProgram == 0) {
            roundedBlurProgram = createProgram(rectVertexShader(), roundedBlurFragmentShader());
        }
        if (shadowProgram == 0) {
            shadowProgram = createProgram(rectVertexShader(), shadowFragmentShader());
        }
        if (liquidGlassProgram == 0) {
            liquidGlassProgram = createProgram(rectVertexShader(), liquidGlassFragmentShader());
        }
        if (connectedLiquidGlassProgram == 0) {
            connectedLiquidGlassProgram = createProgram(rectVertexShader(), connectedLiquidGlassFragmentShader());
        }
        if (indicatorProgram == 0) {
            indicatorProgram = createProgram(indicatorVertexShader(), indicatorFragmentShader());
        }
        if (maskProgram == 0) {
            maskProgram = createProgram(triangleMaskVertexShader(), maskFragmentShader());
        }
        if (occludedMaskProgram == 0) {
            occludedMaskProgram = createProgram(triangleMaskVertexShader(), occludedMaskFragmentShader());
        }
        if (silhouetteCompositeProgram == 0) {
            silhouetteCompositeProgram = createProgram(fullscreenVertexShader(), silhouetteCompositeFragmentShader());
        }
        if (blurTextureUniform < 0 || roundedBlurTextureUniform < 0 || shadowColorsUniform < 0
                || liquidGlassBgTexUniform < 0 || connectedGlassBgTexUniform < 0 || indicatorColorsUniform < 0
                || occludedDepthTextureUniform < 0 || silhouetteColorUniform < 0) {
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

        maskScreenSizeUniform = uniform(maskProgram, "uScreenSize");
        maskDepthScaleUniform = uniform(maskProgram, "uDepthScale");
        maskDepthOffsetUniform = uniform(maskProgram, "uDepthOffset");

        occludedMaskScreenSizeUniform = uniform(occludedMaskProgram, "uScreenSize");
        occludedMaskDepthScaleUniform = uniform(occludedMaskProgram, "uDepthScale");
        occludedMaskDepthOffsetUniform = uniform(occludedMaskProgram, "uDepthOffset");
        occludedDepthTextureUniform = uniform(occludedMaskProgram, "uDepthTexture");
        occludedDepthEpsilonUniform = uniform(occludedMaskProgram, "uDepthEpsilon");
        occludedSelfDepthTextureUniform = uniform(occludedMaskProgram, "uSelfDepthTexture");
        occludedSelfDepthEpsilonUniform = uniform(occludedMaskProgram, "uSelfDepthEpsilon");
        occludedArmorDepthTextureUniform = uniform(occludedMaskProgram, "uArmorDepthTexture");
        occludedArmorDepthEpsilonUniform = uniform(occludedMaskProgram, "uArmorDepthEpsilon");
        occludedArmorMaskTextureUniform = uniform(occludedMaskProgram, "uArmorMaskTexture");
        occludedArmorMaskDepthEpsilonUniform = uniform(occludedMaskProgram, "uArmorMaskDepthEpsilon");
        occludedArmorMaskPaddingPixelsUniform = uniform(occludedMaskProgram, "uArmorMaskPaddingPixels");
        occludedReversedDepthUniform = uniform(occludedMaskProgram, "uReversedDepth");

        silhouetteBlurTextureUniform = uniform(silhouetteCompositeProgram, "uBlurTexture");
        silhouetteMaskTextureUniform = uniform(silhouetteCompositeProgram, "uMaskTexture");
        silhouetteArmorMaskTextureUniform = uniform(silhouetteCompositeProgram, "uArmorMaskTexture");
        silhouetteOccludedMaskTextureUniform = uniform(silhouetteCompositeProgram, "uOccludedMaskTexture");
        silhouetteColorUniform = uniform(silhouetteCompositeProgram, "uColor");
        silhouetteTexelSizeUniform = uniform(silhouetteCompositeProgram, "uTexelSize");
        silhouetteInsetPixelsUniform = uniform(silhouetteCompositeProgram, "uInsetPixels");
        silhouetteLineAlphaUniform = uniform(silhouetteCompositeProgram, "uLineAlpha");
        silhouetteArmoredLineAlphaUniform = uniform(silhouetteCompositeProgram, "uArmoredLineAlpha");
        silhouetteThroughBlockLineAlphaUniform = uniform(silhouetteCompositeProgram, "uThroughBlockLineAlpha");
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
        connectedGlassRadiusUniform = -1;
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
        maskScreenSizeUniform = -1;
        maskDepthScaleUniform = -1;
        maskDepthOffsetUniform = -1;
        occludedMaskScreenSizeUniform = -1;
        occludedMaskDepthScaleUniform = -1;
        occludedMaskDepthOffsetUniform = -1;
        occludedDepthTextureUniform = -1;
        occludedDepthEpsilonUniform = -1;
        occludedSelfDepthTextureUniform = -1;
        occludedSelfDepthEpsilonUniform = -1;
        occludedArmorDepthTextureUniform = -1;
        occludedArmorDepthEpsilonUniform = -1;
        occludedArmorMaskTextureUniform = -1;
        occludedArmorMaskDepthEpsilonUniform = -1;
        occludedArmorMaskPaddingPixelsUniform = -1;
        occludedReversedDepthUniform = -1;
        silhouetteBlurTextureUniform = -1;
        silhouetteMaskTextureUniform = -1;
        silhouetteArmorMaskTextureUniform = -1;
        silhouetteOccludedMaskTextureUniform = -1;
        silhouetteColorUniform = -1;
        silhouetteTexelSizeUniform = -1;
        silhouetteInsetPixelsUniform = -1;
        silhouetteLineAlphaUniform = -1;
        silhouetteArmoredLineAlphaUniform = -1;
        silhouetteThroughBlockLineAlphaUniform = -1;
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

    private static void restoreCapability(int capability, boolean enabled) {
        if (enabled) {
            GL11.glEnable(capability);
        } else {
            GL11.glDisable(capability);
        }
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

        public IndicatorRequest(float centerX, float centerY, float angle, float size,
                                float thickness, float glowRadius, float pulse, Color color) {
            set(centerX, centerY, angle, size, thickness, glowRadius, pulse, color);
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

        public BlurRequest(float x, float y, float width, float height, float radius, float blurRadius, float alpha) {
            set(x, y, width, height, radius, blurRadius, alpha);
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

        public ShadowRequest(float x, float y, float width, float height, float radius, float blurRadius, float spread, float offsetX, float offsetY, Color color) {
            set(x, y, width, height, radius, blurRadius, spread, offsetX, offsetY, color);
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

    private static final class RenderTexture {
        private final boolean hasFramebuffer;
        private final boolean hasDepth;
        private int texture = 0;
        private int depthTexture = 0;
        private int framebuffer = 0;
        private int width = 0;
        private int height = 0;

        private RenderTexture(boolean hasFramebuffer) {
            this(hasFramebuffer, false);
        }

        private RenderTexture(boolean hasFramebuffer, boolean hasDepth) {
            this.hasFramebuffer = hasFramebuffer;
            this.hasDepth = hasDepth;
        }

        private void resize(int width, int height) {
            if (texture == 0) {
                texture = GL11.glGenTextures();
            }

            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

            boolean sizeChanged = this.width != width || this.height != height;
            if (sizeChanged) {
                this.width = width;
                this.height = height;
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
            }

            if (hasFramebuffer) {
                if (framebuffer == 0) {
                    framebuffer = GL30.glGenFramebuffers();
                }

                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);

                if (hasDepth) {
                    boolean newDepthTexture = depthTexture == 0;
                    if (depthTexture == 0) {
                        depthTexture = GL11.glGenTextures();
                    }

                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                    if (sizeChanged || newDepthTexture) {
                        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, width, height, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, 0L);
                    }
                    GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTexture, 0);
                }

                int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
                if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                    throw new IllegalStateException("Incomplete 2D blur framebuffer: " + status);
                }
            }
        }

        private void destroy() {
            if (framebuffer != 0) {
                GL30.glDeleteFramebuffers(framebuffer);
                framebuffer = 0;
            }
            if (texture != 0) {
                GL11.glDeleteTextures(texture);
                texture = 0;
            }
            if (depthTexture != 0) {
                GL11.glDeleteTextures(depthTexture);
                depthTexture = 0;
            }
            width = 0;
            height = 0;
        }
    }

    private static final NanoVgFrameState ROOT_NANO_VG_FRAME_STATE = new NanoVgFrameState();
    private static NanoVgFrameState nanoVgFrameState;

    public static NanoVgFrameState enterNanoVgFrameState() {
        NanoVgFrameState previous = nanoVgFrameState;
        NanoVgFrameState state = previous == null ? ROOT_NANO_VG_FRAME_STATE : new NanoVgFrameState();
        state.invariantsCaptured = false;
        nanoVgFrameState = state;
        return previous;
    }

    public static void exitNanoVgFrameState(NanoVgFrameState previous) {
        nanoVgFrameState = previous;
    }

    public static final class NanoVgFrameState {
        private boolean invariantsCaptured;
        private int textureBinding1;
        private int sampler1;
        private int textureBinding2;
        private int sampler2;
        private int textureBinding3;
        private int sampler3;
        private int readFramebuffer;
        private int drawFramebuffer;
        private int depthFunc;
        private int viewportX;
        private int viewportY;
        private int viewportWidth;
        private int viewportHeight;
        private final int[] scissorBox = new int[4];

        private NanoVgFrameState() {
        }

        private void captureInvariants() {
            if (invariantsCaptured)
                return;

            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            textureBinding1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            sampler1 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            textureBinding2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            sampler2 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE3);
            textureBinding3 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            sampler3 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);

            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer viewport = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                viewportX = viewport.get(0);
                viewportY = viewport.get(1);
                viewportWidth = viewport.get(2);
                viewportHeight = viewport.get(3);
                IntBuffer scissor = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
                scissor.get(scissorBox);
            }

            readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            invariantsCaptured = true;
        }
    }

    private static final class GLState {
        private final int activeTexture;
        private final int textureBinding;
        private final int sampler;
        private final int textureBinding1;
        private final int sampler1;
        private final int textureBinding2;
        private final int sampler2;
        private final int textureBinding3;
        private final int sampler3;
        private final int program;
        private final int vertexArray;
        private final int arrayBuffer;
        private final int elementArrayBuffer;
        private final int readFramebuffer;
        private final int drawFramebuffer;
        private final int blendSrcRgb;
        private final int blendDstRgb;
        private final int blendSrcAlpha;
        private final int blendDstAlpha;
        private final int blendEquationRgb;
        private final int blendEquationAlpha;
        private final int depthFunc;
        private final int viewportX;
        private final int viewportY;
        private final int viewportWidth;
        private final int viewportHeight;
        private final boolean blend;
        private final boolean depthTest;
        private final boolean cullFace;
        private final boolean scissorTest;
        private final boolean depthMask;
        private final int[] scissorBox;

        private GLState(
                int activeTexture,
                int textureBinding,
                int sampler,
                int textureBinding1,
                int sampler1,
                int textureBinding2,
                int sampler2,
                int textureBinding3,
                int sampler3,
                int program,
                int vertexArray,
                int arrayBuffer,
                int elementArrayBuffer,
                int readFramebuffer,
                int drawFramebuffer,
                int blendSrcRgb,
                int blendDstRgb,
                int blendSrcAlpha,
                int blendDstAlpha,
                int blendEquationRgb,
                int blendEquationAlpha,
                int depthFunc,
                int viewportX,
                int viewportY,
                int viewportWidth,
                int viewportHeight,
                boolean blend,
                boolean depthTest,
                boolean cullFace,
                boolean scissorTest,
                boolean depthMask,
                int[] scissorBox
        ) {
            this.activeTexture = activeTexture;
            this.textureBinding = textureBinding;
            this.sampler = sampler;
            this.textureBinding1 = textureBinding1;
            this.sampler1 = sampler1;
            this.textureBinding2 = textureBinding2;
            this.sampler2 = sampler2;
            this.textureBinding3 = textureBinding3;
            this.sampler3 = sampler3;
            this.program = program;
            this.vertexArray = vertexArray;
            this.arrayBuffer = arrayBuffer;
            this.elementArrayBuffer = elementArrayBuffer;
            this.readFramebuffer = readFramebuffer;
            this.drawFramebuffer = drawFramebuffer;
            this.blendSrcRgb = blendSrcRgb;
            this.blendDstRgb = blendDstRgb;
            this.blendSrcAlpha = blendSrcAlpha;
            this.blendDstAlpha = blendDstAlpha;
            this.blendEquationRgb = blendEquationRgb;
            this.blendEquationAlpha = blendEquationAlpha;
            this.depthFunc = depthFunc;
            this.viewportX = viewportX;
            this.viewportY = viewportY;
            this.viewportWidth = viewportWidth;
            this.viewportHeight = viewportHeight;
            this.blend = blend;
            this.depthTest = depthTest;
            this.cullFace = cullFace;
            this.scissorTest = scissorTest;
            this.depthMask = depthMask;
            this.scissorBox = scissorBox;
        }

        private static GLState capture() {
            NanoVgFrameState frameState = nanoVgFrameState;
            if (frameState != null)
                return capture(frameState);

            int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int textureBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int sampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            int textureBinding1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int sampler1 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            int textureBinding2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int sampler2 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE3);
            int textureBinding3 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int sampler3 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(activeTexture);

            int viewportX;
            int viewportY;
            int viewportWidth;
            int viewportHeight;
            int[] scissorBox = new int[4];
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer viewport = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                viewportX = viewport.get(0);
                viewportY = viewport.get(1);
                viewportWidth = viewport.get(2);
                viewportHeight = viewport.get(3);
                IntBuffer scissor = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
                scissor.get(scissorBox);
            }

            return new GLState(
                    activeTexture,
                    textureBinding,
                    sampler,
                    textureBinding1,
                    sampler1,
                    textureBinding2,
                    sampler2,
                    textureBinding3,
                    sampler3,
                    GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                    GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING),
                    GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING),
                    GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING),
                    GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                    GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                    viewportX,
                    viewportY,
                    viewportWidth,
                    viewportHeight,
                    GL11.glIsEnabled(GL11.GL_BLEND),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    GL11.glIsEnabled(GL11.GL_CULL_FACE),
                    GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    scissorBox
            );
        }

        private static GLState capture(NanoVgFrameState frameState) {
            frameState.captureInvariants();

            return new GLState(
                    GL13.GL_TEXTURE0,
                    GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D),
                    0,
                    frameState.textureBinding1,
                    frameState.sampler1,
                    frameState.textureBinding2,
                    frameState.sampler2,
                    frameState.textureBinding3,
                    frameState.sampler3,
                    GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                    GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING),
                    GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING),
                    frameState.readFramebuffer,
                    frameState.drawFramebuffer,
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL14.GL_FUNC_ADD,
                    GL14.GL_FUNC_ADD,
                    frameState.depthFunc,
                    frameState.viewportX,
                    frameState.viewportY,
                    frameState.viewportWidth,
                    frameState.viewportHeight,
                    true,
                    false,
                    false,
                    false,
                    false,
                    frameState.scissorBox
            );
        }

        private GLState withRenderTarget(int framebuffer, int width, int height) {
            return new GLState(
                    activeTexture,
                    textureBinding,
                    sampler,
                    textureBinding1,
                    sampler1,
                    textureBinding2,
                    sampler2,
                    textureBinding3,
                    sampler3,
                    program,
                    vertexArray,
                    arrayBuffer,
                    elementArrayBuffer,
                    framebuffer,
                    framebuffer,
                    blendSrcRgb,
                    blendDstRgb,
                    blendSrcAlpha,
                    blendDstAlpha,
                    blendEquationRgb,
                    blendEquationAlpha,
                    depthFunc,
                    0,
                    0,
                    width,
                    height,
                    blend,
                    depthTest,
                    cullFace,
                    scissorTest,
                    depthMask,
                    scissorBox
            );
        }

        private void restore() {
            restoreCapability(GL11.GL_BLEND, blend);
            GL20.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
            GL14.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
            restoreCapability(GL11.GL_DEPTH_TEST, depthTest);
            GL11.glDepthFunc(depthFunc);
            restoreCapability(GL11.GL_CULL_FACE, cullFace);
            restoreCapability(GL11.GL_SCISSOR_TEST, scissorTest);
            GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
            GL11.glDepthMask(depthMask);
            GL11.glViewport(viewportX, viewportY, viewportWidth, viewportHeight);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GL20.glUseProgram(program);
            GL30.glBindVertexArray(vertexArray);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL33.glBindSampler(0, sampler);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL33.glBindSampler(1, sampler1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding1);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            GL33.glBindSampler(2, sampler2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding2);
            GL13.glActiveTexture(GL13.GL_TEXTURE3);
            GL33.glBindSampler(3, sampler3);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding3);
            GL13.glActiveTexture(activeTexture);
        }
    }
}
