#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vUv;
in vec2 vTex;
out vec4 outColor;

uniform samplerExternalOES uCam;
uniform float uAspect;     // высота экрана / ширина
uniform float uPx;         // один пиксель в долях ширины
uniform float uDp;         // один dp в долях ширины
uniform float uGrid;
uniform vec4 uBox;         // центр x, y, ширина, наклон
uniform float uBoxOn;      // 0..1
uniform float uGuide;      // пунктир и крестик, 0..1
uniform float uAligned;    // 0 жёлтый, 1 зелёный
uniform float uHandles;    // уголки для изменения размера
uniform float uScan;       // 0..1
uniform float uTime;

const vec3 YELLOW = vec3(1.0, 0.788, 0.122);
const vec3 GREEN = vec3(0.29, 0.87, 0.5);

float roundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float stroke(float d, float w) {
    return 1.0 - smoothstep(w * 0.5 - uPx * 0.75, w * 0.5 + uPx * 0.75, abs(d));
}

float segment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
    return length(pa - ba * h);
}

void main() {
    vec3 col = texture(uCam, vTex).rgb;
    vec2 p = vec2(vUv.x - 0.5, (0.5 - vUv.y) * uAspect);

    // Сетка третей
    vec2 g = vec2(abs(abs(p.x) - 1.0 / 6.0), abs(abs(p.y) - uAspect / 6.0));
    float grid = 1.0 - smoothstep(0.0, uPx * 1.5, min(g.x, g.y));
    col = mix(col, vec3(1.0), grid * 0.34 * uGrid);

    // Сканирование: мягкая полоса и сетка точек вокруг неё
    if (uScan > 0.001) {
        float y = (abs(fract(uTime * 0.62) * 2.0 - 1.0) - 0.5) * uAspect;
        float band = exp(-pow((p.y - y) / 0.11, 2.0));
        float line = exp(-pow((p.y - y) / (uDp * 1.2), 2.0));
        vec2 cell = (fract(p / 0.05) - 0.5) * 0.05;
        float dots = 1.0 - smoothstep(uDp * 0.9, uDp * 0.9 + uPx * 1.5, length(cell));
        col = mix(col, YELLOW, uScan * clamp(band * 0.16 + line * 0.75 + dots * band * 0.85, 0.0, 1.0));
    }

    vec3 accent = mix(YELLOW, GREEN, uAligned);

    if (uBoxOn > 0.001) {
        float c = cos(uBox.w), s = sin(uBox.w);
        vec2 d = p - uBox.xy;
        vec2 l = vec2(d.x * c + d.y * s, -d.x * s + d.y * c);
        vec2 b = vec2(uBox.z, uBox.z * 4.0 / 3.0) * 0.5 - uDp * 1.5;
        float r = min(uDp * 14.0, b.x * 0.3);
        float sd = roundBox(l, b, r);
        col *= 1.0 - 0.42 * uBoxOn * smoothstep(-uPx, uPx, sd) * (1.0 - uAligned);
        col = mix(col, accent, stroke(sd, uDp * 2.0) * uBoxOn);
        // Утолщённые уголки: за них рамку можно тянуть
        vec2 q = b - abs(l);
        float corner = step(q.x, uDp * 26.0) * step(q.y, uDp * 26.0);
        col = mix(col, accent, stroke(sd, uDp * 4.5) * corner * uBoxOn * uHandles);
    }

    if (uGuide > 0.001) {
        float len = length(uBox.xy);
        float cross = uDp * 13.0;
        if (len > cross * 1.6) {
            vec2 dir = uBox.xy / len;
            float along = dot(p, dir);
            float across = abs(dot(p, vec2(-dir.y, dir.x)));
            float dash = uDp * 9.0;
            float ph = abs(fract((along + uTime * uDp * 14.0) / dash) - 0.5) * dash;
            float on = 1.0 - smoothstep(dash * 0.28 - uPx, dash * 0.28 + uPx, ph);
            float range = smoothstep(cross * 1.35, cross * 1.35 + uPx, along) * (1.0 - smoothstep(len - uDp * 5.0, len - uDp * 5.0 + uPx, along));
            float ln = 1.0 - smoothstep(uDp * 1.1 - uPx, uDp * 1.1 + uPx, across);
            col = mix(col, accent, ln * on * range * uGuide * (1.0 - uAligned));
            float dot_ = 1.0 - smoothstep(uDp * 4.0 - uPx, uDp * 4.0 + uPx, length(p - uBox.xy));
            col = mix(col, accent, dot_ * uGuide * (1.0 - uAligned));
        }
        float k = cross * (1.0 + 0.18 * uAligned);
        float plus = min(segment(p, vec2(-k, 0.0), vec2(k, 0.0)), segment(p, vec2(0.0, -k), vec2(0.0, k)));
        float shade = 1.0 - smoothstep(uDp * 1.2, uDp * 4.0, plus);
        col = mix(col, vec3(0.0), shade * 0.35 * uGuide);
        col = mix(col, accent, (1.0 - smoothstep(uDp * 1.3 - uPx, uDp * 1.3 + uPx, plus)) * uGuide);
        float ring = stroke(length(p) - k * 1.55, uDp * 2.0);
        col = mix(col, accent, ring * uAligned * uGuide);
    }

    // Скруглённые углы превью
    float mask = roundBox(p, vec2(0.5, uAspect * 0.5), uDp * 24.0);
    col *= 1.0 - smoothstep(-uPx, uPx * 0.5, mask);
    outColor = vec4(col, 1.0);
}
