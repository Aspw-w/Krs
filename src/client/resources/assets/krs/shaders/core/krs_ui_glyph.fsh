#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform KrsGlyph {
    vec4 GlyphScreen;
};

uniform sampler2D GlyphAtlasTexture;

layout(location = 0) in vec2 vPosition;
layout(location = 1) in vec2 vUv;
layout(location = 2) in vec4 vColor;
layout(location = 3) in vec4 vClip;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 inside = min(vPosition - vClip.xy, vClip.zw - vPosition) * GlyphScreen.z + 0.5;
    float clip = clamp(inside.x, 0.0, 1.0) * clamp(inside.y, 0.0, 1.0);
    float alpha = texture(GlyphAtlasTexture, vUv).r * vColor.a * clip;
    if (alpha <= 0.0) {
        discard;
    }
    fragColor = vec4(vColor.rgb * alpha, alpha);
}
