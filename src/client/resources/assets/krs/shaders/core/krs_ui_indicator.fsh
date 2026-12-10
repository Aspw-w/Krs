#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform KrsIndicator {
    vec4 IndicatorScreen;
    vec4 Indicators[64];
    vec4 IndicatorParams[64];
    vec4 IndicatorColors[64];
};

layout(location = 0) in vec2 vLocalPosition;
layout(location = 1) flat in int vIndicatorIndex;

layout(location = 0) out vec4 fragColor;

float segmentDistance(vec2 point, vec2 start, vec2 end) {
    vec2 segment = end - start;
    float denominator = max(dot(segment, segment), 0.0001);
    float amount = clamp(dot(point - start, segment) / denominator, 0.0, 1.0);
    return length(point - (start + segment * amount));
}

void main() {
    vec4 params = IndicatorParams[vIndicatorIndex];
    vec4 color = IndicatorColors[vIndicatorIndex];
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
    float core = 1.0 - smoothstep(thickness - antialiasWidth, thickness + antialiasWidth, distanceToArrow);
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
