package com.instrumentalist.krs.utils.render;

/** GLSL sources for {@link Shader2DRenderer}. */
final class Shader2DSources {
    private Shader2DSources() {
    }

    static String rectVertexShader() {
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
            """.formatted(Shader2DRenderer.EFFECT_BATCH_SIZE);
    }

    static String fullscreenVertexShader() {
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

    static String glyphVertexShader() {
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

    static String glyphFragmentShader() {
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

    static String blurFragmentShader() {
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

    static String roundedBlurFragmentShader() {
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
            """.formatted(Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE);
    }

    static String shadowFragmentShader() {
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
            """.formatted(Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE);
    }

    static String liquidGlassFragmentShader() {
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
            """.formatted(Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE, Shader2DRenderer.EFFECT_BATCH_SIZE,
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

    static String connectedLiquidGlassFragmentShader() {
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
            """.formatted(Shader2DRenderer.CONNECTED_BOX_LIMIT, Shader2DRenderer.CONNECTED_BOX_LIMIT, Shader2DRenderer.CONNECTED_BOX_LIMIT, Shader2DRenderer.CONNECTED_BOX_LIMIT,
                Shader2DRenderer.CONNECTED_BOX_LIMIT, glassLightingFunction());
    }

    static String indicatorVertexShader() {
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
            """.formatted(Shader2DRenderer.INDICATOR_BATCH_SIZE);
    }

    static String indicatorFragmentShader() {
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
            """.formatted(Shader2DRenderer.INDICATOR_BATCH_SIZE, Shader2DRenderer.INDICATOR_BATCH_SIZE);
    }
}
