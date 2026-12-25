#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;
uniform sampler2D uSrc;
uniform vec2 uStep;
uniform float uBright;   // 1: первый проход, оставляем только яркое
void main() {
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int i = -8; i <= 8; i++) {
        float w = exp(-float(i * i) / 32.0);
        vec3 c = texture(uSrc, vUv + uStep * float(i)).rgb;
        if (uBright > 0.5) {
            float l = dot(c, vec3(0.299, 0.587, 0.114));
            c *= smoothstep(0.45, 0.95, l);
        }
        sum += c * w;
        total += w;
    }
    outColor = vec4(sum / total, 1.0);
}
