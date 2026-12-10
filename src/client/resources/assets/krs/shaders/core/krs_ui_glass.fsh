#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform KrsEffect {
    vec4 ScreenSize;
    vec4 DrawRects[64];
    vec4 BoxRects[64];
    vec4 Params[64];
    vec4 Colors[64];
    vec4 Glass0[64];
    vec4 Glass1[64];
    vec4 Glass2[64];
    vec4 Glass3[64];
};

#ifndef MASK_PASS
uniform sampler2D BgTexture;
uniform sampler2D GlassBlurTexture;
uniform sampler2D OccluderTexture;
#endif

layout(location = 0) in vec2 vPosition;
layout(location = 1) in vec2 vScreenUv;
layout(location = 2) flat in int vEffectIndex;

layout(location = 0) out vec4 fragColor;

float rrSdf(vec2 point, vec2 halfSize, float radius) {
    vec2 q = abs(point) - halfSize + vec2(radius);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - radius;
}

#ifndef MASK_PASS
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
#endif

void main() {
    vec4 boxRect = BoxRects[vEffectIndex];
    vec4 glass0 = Glass0[vEffectIndex];

    vec2 halfSize = max(boxRect.zw * 0.5, vec2(0.5));
    vec2 localPx = vPosition - (boxRect.xy + boxRect.zw * 0.5);
    float radius = min(max(glass0.x, 0.0), min(halfSize.x, halfSize.y));
    float sdf = rrSdf(localPx, halfSize, radius);
    float mask = 1.0 - smoothstep(-1.5, 0.5, sdf);

#ifdef MASK_PASS
    if (mask <= 0.001) {
        discard;
    }
    fragColor = vec4(mask);
#else
    vec4 glass1 = Glass1[vEffectIndex];
    vec4 glass2 = Glass2[vEffectIndex];
    vec4 glass3 = Glass3[vEffectIndex];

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
            shadow *= 1.0 - texture(OccluderTexture, vec2(vScreenUv.x, 1.0 - vScreenUv.y)).r;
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

    vec2 pxToUv = vec2(1.0, -1.0) / max(ScreenSize.xy, vec2(1.0));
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
    vec2 absPxToUv = vec2(1.0) / max(ScreenSize.xy, vec2(1.0));
    vec2 micro = (vec2(hash(noiseSample), hash(noiseSample + vec2(37.0))) - 0.5) * glass1.w * 4.0 * absPxToUv;

    vec2 texUv = vec2(vScreenUv.x, 1.0 - vScreenUv.y);
    float chromaScale = glass0.w * 10.0 * edge;
    vec2 chromaOffset = normal.xy * chromaScale * pxToUv;
    vec2 baseUv = texUv + refraction + micro;

    vec3 sharp = sampleRgb(BgTexture, baseUv, chromaOffset);
    vec3 blur = sampleRgb(GlassBlurTexture, baseUv, chromaOffset);
    vec3 color = mix(sharp, blur, 1.0 - edge * 0.15);

    color *= 1.0 + glass2.w;
    float luminance = dot(color, vec3(0.299, 0.587, 0.114));
    color = mix(vec3(luminance), color, 1.0 + glass2.y);
    color = mix(color, color * vec3(0.92, 0.95, 1.05), glass2.z);

    float topBias = 0.5 + 0.5 * (-localPx.y / max(halfSize.y, 1.0));
    float thinFade = smoothstep(1.0, 4.0, min(boxRect.z, boxRect.w));
    color = applyGlassLighting(color, glass1, sdf, edge, depth, normal, topBias, thinFade);

    fragColor = vec4(color, mask * clamp(glass2.x, 0.0, 1.0));
#endif
}
