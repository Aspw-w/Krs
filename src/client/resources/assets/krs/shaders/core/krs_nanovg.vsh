#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform NanoVGFrag {
    vec4 NanoVGData[960];
};

layout(location = 0) in vec2 Position;
layout(location = 1) in vec2 UV0;

layout(location = 0) out vec2 ftcoord;
layout(location = 1) out vec2 fpos;
layout(location = 2) flat out int vCallBase;

void main() {
    int callBase = gl_InstanceIndex * 12;
    vec4 viewSize = NanoVGData[callBase];
    ftcoord = UV0;
    fpos = Position;
    vCallBase = callBase;
    gl_Position = vec4(2.0 * Position.x / viewSize.x - 1.0, 1.0 - 2.0 * Position.y / viewSize.y, 0.0, 1.0);
}
