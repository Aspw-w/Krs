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

layout(location = 0) out vec2 vPosition;
layout(location = 1) out vec2 vScreenUv;
layout(location = 2) flat out int vEffectIndex;

const vec2 POSITIONS[6] = vec2[](
    vec2(0.0, 0.0),
    vec2(1.0, 0.0),
    vec2(1.0, 1.0),
    vec2(0.0, 0.0),
    vec2(1.0, 1.0),
    vec2(0.0, 1.0)
);

void main() {
    int effectIndex = gl_InstanceIndex;
    vec4 drawRect = DrawRects[effectIndex];
    vec2 pixelPosition = drawRect.xy + POSITIONS[gl_VertexIndex] * drawRect.zw;
    vPosition = pixelPosition;
    vScreenUv = pixelPosition / ScreenSize.xy;
    vEffectIndex = effectIndex;
    gl_Position = vec4(pixelPosition.x / ScreenSize.x * 2.0 - 1.0, 1.0 - pixelPosition.y / ScreenSize.y * 2.0, 0.0, 1.0);
}
