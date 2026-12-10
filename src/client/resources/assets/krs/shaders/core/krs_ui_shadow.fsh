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

layout(location = 0) in vec2 vPosition;
layout(location = 1) in vec2 vScreenUv;
layout(location = 2) flat in int vEffectIndex;

layout(location = 0) out vec4 fragColor;

float roundedBoxSdf(vec2 point, vec2 halfSize, float radius) {
    vec2 q = abs(point) - halfSize + vec2(radius);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

void main() {
    vec4 boxRect = BoxRects[vEffectIndex];
    vec4 effectParams = Params[vEffectIndex];
    vec4 color = Colors[vEffectIndex];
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
