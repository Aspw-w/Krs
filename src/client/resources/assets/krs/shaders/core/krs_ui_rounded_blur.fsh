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

uniform sampler2D BlurTexture;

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
    vec2 center = boxRect.xy + boxRect.zw * 0.5;
    vec2 halfSize = max(boxRect.zw * 0.5, vec2(0.0));
    float distanceToEdge = roundedBoxSdf(vPosition - center, halfSize, max(effectParams.x, 0.0));
    float mask = 1.0 - smoothstep(-1.0, 1.0, distanceToEdge);
    if (mask <= 0.001) {
        discard;
    }
    vec4 color = texture(BlurTexture, vec2(vScreenUv.x, 1.0 - vScreenUv.y));
    fragColor = vec4(color.rgb, color.a * mask * clamp(effectParams.y, 0.0, 1.0));
}
