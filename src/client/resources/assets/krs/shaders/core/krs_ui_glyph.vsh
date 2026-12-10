#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform KrsGlyph {
    vec4 GlyphScreen;
};

layout(location = 0) in vec4 GlyphRect;
layout(location = 1) in vec4 GlyphUv;
layout(location = 2) in vec4 GlyphColor;
layout(location = 3) in vec4 GlyphClip;

layout(location = 0) out vec2 vPosition;
layout(location = 1) out vec2 vUv;
layout(location = 2) out vec4 vColor;
layout(location = 3) out vec4 vClip;

const vec2 CORNERS[6] = vec2[](
    vec2(0.0, 0.0), vec2(1.0, 0.0), vec2(1.0, 1.0),
    vec2(0.0, 0.0), vec2(1.0, 1.0), vec2(0.0, 1.0)
);

void main() {
    vec2 corner = CORNERS[gl_VertexIndex];
    vec2 position = GlyphRect.xy + GlyphRect.zw * corner;
    vPosition = position;
    vUv = mix(GlyphUv.xy, GlyphUv.zw, corner);
    vColor = GlyphColor;
    vClip = GlyphClip;
    gl_Position = vec4(position.x / GlyphScreen.x * 2.0 - 1.0, 1.0 - position.y / GlyphScreen.y * 2.0, 0.0, 1.0);
}
