#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform KrsBlur {
    vec4 TexelDirection;
    vec4 BlurRadius;
};

uniform sampler2D BlurSource;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float gaussian(float offset, float sigma) {
    return exp(-(offset * offset) / (2.0 * sigma * sigma));
}

void main() {
    float radius = clamp(BlurRadius.x, 0.0, 24.0);
    float sigma = max(radius * 0.5, 0.001);
    vec4 color = texture(BlurSource, texCoord) * gaussian(0.0, sigma);
    float weightSum = gaussian(0.0, sigma);
    for (int i = 1; i <= 24; i++) {
        if (float(i) > radius) {
            break;
        }
        float weight = gaussian(float(i), sigma);
        vec2 offset = TexelDirection.zw * TexelDirection.xy * float(i);
        color += texture(BlurSource, texCoord + offset) * weight;
        color += texture(BlurSource, texCoord - offset) * weight;
        weightSum += weight * 2.0;
    }
    fragColor = color / weightSum;
}
