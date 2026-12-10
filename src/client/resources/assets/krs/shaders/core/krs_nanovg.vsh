#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform NanoVGFrag {
    vec4 ViewSize;
    vec4 ScissorMat0;
    vec4 ScissorMat1;
    vec4 ScissorMat2;
    vec4 PaintMat0;
    vec4 PaintMat1;
    vec4 PaintMat2;
    vec4 InnerCol;
    vec4 OuterCol;
    vec4 ScissorExtScale;
    vec4 ExtentRadiusFeather;
    vec4 StrokeParams;
};

layout(location = 0) in vec2 Position;
layout(location = 1) in vec2 UV0;

layout(location = 0) out vec2 ftcoord;
layout(location = 1) out vec2 fpos;

void main() {
    ftcoord = UV0;
    fpos = Position;
    gl_Position = vec4(2.0 * Position.x / ViewSize.x - 1.0, 1.0 - 2.0 * Position.y / ViewSize.y, 0.0, 1.0);
}
