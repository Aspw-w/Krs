#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform NanoVGFrag {
    vec4 NanoVGData[960];
};

uniform sampler2D NanoVGTexture;

layout(location = 0) in vec2 ftcoord;
layout(location = 1) in vec2 fpos;
layout(location = 2) flat in int vCallBase;

#define ViewSize NanoVGData[vCallBase + 0]
#define ScissorMat0 NanoVGData[vCallBase + 1]
#define ScissorMat1 NanoVGData[vCallBase + 2]
#define ScissorMat2 NanoVGData[vCallBase + 3]
#define PaintMat0 NanoVGData[vCallBase + 4]
#define PaintMat1 NanoVGData[vCallBase + 5]
#define PaintMat2 NanoVGData[vCallBase + 6]
#define InnerCol NanoVGData[vCallBase + 7]
#define OuterCol NanoVGData[vCallBase + 8]
#define ScissorExtScale NanoVGData[vCallBase + 9]
#define ExtentRadiusFeather NanoVGData[vCallBase + 10]
#define StrokeParams NanoVGData[vCallBase + 11]

layout(location = 0) out vec4 fragColor;

vec2 applyMatrix(vec4 column0, vec4 column1, vec4 column2, vec2 point) {
    return column0.xy * point.x + column1.xy * point.y + column2.xy;
}

float sdroundrect(vec2 point, vec2 extent, float radius) {
    vec2 innerExtent = extent - vec2(radius, radius);
    vec2 distance = abs(point) - innerExtent;
    return min(max(distance.x, distance.y), 0.0) + length(max(distance, 0.0)) - radius;
}

float scissorMask(vec2 point) {
    vec2 scissor = abs(applyMatrix(ScissorMat0, ScissorMat1, ScissorMat2, point)) - ScissorExtScale.xy;
    scissor = vec2(0.5, 0.5) - scissor * ScissorExtScale.zw;
    return clamp(scissor.x, 0.0, 1.0) * clamp(scissor.y, 0.0, 1.0);
}

float strokeMask() {
    return min(1.0, (1.0 - abs(ftcoord.x * 2.0 - 1.0)) * StrokeParams.x) * min(1.0, ftcoord.y);
}

vec4 sampleTexture(vec2 uv, int textureType) {
    vec4 color = texture(NanoVGTexture, uv);
    if (textureType == 1) {
        color = vec4(color.xyz * color.w, color.w);
    }
    if (textureType == 2) {
        color = vec4(color.x);
    }
    return color;
}

void main() {
    float scissor = scissorMask(fpos);
    float strokeAlpha = strokeMask();
    if (strokeAlpha < StrokeParams.y) {
        discard;
    }

    int textureType = int(StrokeParams.z + 0.5);
    int shaderType = int(StrokeParams.w + 0.5);
    vec4 result;
    if (shaderType == 0) {
        vec2 point = applyMatrix(PaintMat0, PaintMat1, PaintMat2, fpos);
        float feather = ExtentRadiusFeather.w;
        float distance = clamp((sdroundrect(point, ExtentRadiusFeather.xy, ExtentRadiusFeather.z) + feather * 0.5) / feather, 0.0, 1.0);
        result = mix(InnerCol, OuterCol, distance) * (strokeAlpha * scissor);
    } else if (shaderType == 1) {
        vec2 point = applyMatrix(PaintMat0, PaintMat1, PaintMat2, fpos) / ExtentRadiusFeather.xy;
        result = sampleTexture(point, textureType) * InnerCol * (strokeAlpha * scissor);
    } else if (shaderType == 2) {
        result = vec4(1.0);
    } else {
        result = sampleTexture(ftcoord, textureType) * scissor * InnerCol;
    }
    fragColor = result;
}
