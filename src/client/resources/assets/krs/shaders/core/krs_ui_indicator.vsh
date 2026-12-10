#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform KrsIndicator {
    vec4 IndicatorScreen;
    vec4 Indicators[64];
    vec4 IndicatorParams[64];
    vec4 IndicatorColors[64];
};

layout(location = 0) out vec2 vLocalPosition;
layout(location = 1) flat out int vIndicatorIndex;

const vec2 POSITIONS[6] = vec2[](
    vec2(-1.0, -1.0),
    vec2( 1.0, -1.0),
    vec2( 1.0,  1.0),
    vec2(-1.0, -1.0),
    vec2( 1.0,  1.0),
    vec2(-1.0,  1.0)
);

void main() {
    int indicatorIndex = gl_InstanceIndex;
    vec4 indicator = Indicators[indicatorIndex];
    vec2 localPosition = POSITIONS[gl_VertexIndex] * indicator.z;
    float sine = sin(indicator.w);
    float cosine = cos(indicator.w);
    vec2 rotatedPosition = vec2(
        localPosition.x * cosine - localPosition.y * sine,
        localPosition.x * sine + localPosition.y * cosine
    );
    vec2 pixelPosition = indicator.xy + rotatedPosition;
    vLocalPosition = localPosition;
    vIndicatorIndex = indicatorIndex;
    gl_Position = vec4(pixelPosition.x / IndicatorScreen.x * 2.0 - 1.0, 1.0 - pixelPosition.y / IndicatorScreen.y * 2.0, 0.0, 1.0);
}
