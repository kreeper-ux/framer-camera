#version 300 es
in vec2 aPos;
uniform mat4 uTex;
out vec2 vUv;
out vec2 vTex;
void main() {
    vUv = aPos * 0.5 + 0.5;
    vTex = (uTex * vec4(vUv, 0.0, 1.0)).xy;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
