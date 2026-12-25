#version 300 es
precision highp float;
in vec2 vUv;               // (0,0) это левый верхний угол результата
out vec4 outColor;

uniform sampler2D uSrc;
uniform sampler2D uGlowTex;
uniform vec2 uOut;         // размер результата, пиксели
uniform vec4 uRect;        // где лежит фото: x, y, ширина, высота в долях результата
uniform float uAspect;     // ширина фото / высота
uniform int uFrame;        // 0 нет, 1 белая, 2 полароид, 3 плёнка

uniform float uExposure, uContrast, uWarmth, uSaturation, uShadows, uHighlights;
uniform float uGrain, uVignette, uGlow;

uniform float uLook;       // сила образа
uniform vec3 uLift, uGamma, uGain;
uniform float uLookSat, uLookCon, uFade, uMono;
uniform vec4 uShTint, uHiTint;   // цвет и сила в тенях и светах
uniform float uHalftone, uPaper;

const vec3 LUMA = vec3(0.299, 0.587, 0.114);

float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

vec3 softClip(vec3 c) {
    // Яркое плавно подходит к белому, а не обрубается.
    return mix(c, 1.0 - exp(-(c - 0.8) / 0.2) * 0.2, step(0.8, c));
}

vec3 contrast(vec3 c, float k) {
    vec3 s = c * c * (3.0 - 2.0 * c);
    return k >= 0.0 ? mix(c, s, k) : mix(c, 0.5 + (c - 0.5) * 0.45, -k);
}

vec3 saturation(vec3 c, float k) {
    return max(mix(vec3(dot(c, LUMA)), c, k), 0.0);
}

vec3 adjust(vec3 c) {
    if (uExposure != 0.0) c = pow(softClip(pow(c, vec3(2.2)) * exp2(uExposure * 1.6)), vec3(1.0 / 2.2));
    float l = dot(c, LUMA);
    float sh = pow(1.0 - l, 3.0) * uShadows;
    float hi = pow(l, 2.5) * uHighlights;
    float target = clamp(l + sh * (uShadows > 0.0 ? 0.42 * sqrt(l) + 0.02 : 0.5 * l) + hi * (uHighlights > 0.0 ? 0.35 * (1.0 - l) + 0.1 : 0.28), 0.0, 1.0);
    c = clamp(c * (target + 0.002) / (l + 0.002), 0.0, 1.0);
    c = contrast(c, uContrast * 0.85);
    if (uWarmth != 0.0) {
        float before = dot(c, LUMA);
        c *= vec3(1.0 + 0.2 * uWarmth, 1.0 + 0.03 * uWarmth, 1.0 - 0.24 * uWarmth);
        c *= (before + 0.001) / (dot(c, LUMA) + 0.001);
    }
    return clamp(saturation(c, 1.0 + uSaturation * (uSaturation > 0.0 ? 0.9 : 1.0)), 0.0, 1.0);
}

vec3 look(vec3 c, vec2 p) {
    vec3 o = c;
    o = pow(max(o * uGain + uLift * (1.0 - o), 0.0), 1.0 / uGamma);
    o = contrast(clamp(o, 0.0, 1.0), uLookCon);
    o = saturation(o, uLookSat);
    o = mix(o, vec3(dot(o, vec3(0.33, 0.55, 0.12))), uMono);
    float l = dot(o, LUMA);
    vec3 shaded = o + (uShTint.rgb - 0.5) * uShTint.a * (1.0 - l) * (1.0 - l);
    o = shaded + (uHiTint.rgb - 0.5) * uHiTint.a * l * (0.4 + 0.6 * l);
    o = clamp(o, 0.0, 1.0);
    o = o * (1.0 - uFade) + uFade * vec3(0.92, 0.88, 0.8) * (0.35 + 0.65 * o);

    if (uHalftone > 0.0) {
        // Газетный растр: точки под 45 градусов, размер зависит от темноты.
        const float CELLS = 118.0;
        vec2 g = mat2(0.7071, -0.7071, 0.7071, 0.7071) * p * CELLS;
        float wave = 0.5 + 0.25 * (cos(g.x * 6.28318) + cos(g.y * 6.28318));
        float ink = 1.0 - contrast(vec3(dot(c, LUMA)), 0.45).r;
        ink = clamp((ink - 0.07) * 1.16, 0.0, 1.0);
        float cell = fwidth(g.x) + fwidth(g.y);
        float aa = clamp(cell * 0.75, 0.05, 0.4);
        float dotInk = smoothstep(wave - aa, wave + aa, ink);
        // На миниатюре растр неразличим: показываем ровный тон вместо ряби.
        dotInk = mix(dotInk, ink, smoothstep(0.3, 0.75, cell));
        vec3 paper = vec3(0.93, 0.9, 0.83) - 0.05 * noise(p * 700.0) - 0.03 * noise(p * 60.0);
        o = mix(o, mix(paper, vec3(0.12, 0.11, 0.11), dotInk * 0.93), uHalftone);
    }
    if (uPaper > 0.0) {
        float n = 0.5 * noise(p * 420.0) + 0.3 * noise(p * 130.0) + 0.2 * noise(p * vec2(30.0, 900.0));
        o *= 1.0 + (n - 0.5) * 0.2 * uPaper;
    }
    return mix(c, clamp(o, 0.0, 1.0), uLook);
}

vec3 photo(vec2 uv) {
    // p: координаты, одинаковые для превью и полного размера. Короткая сторона равна 1.
    vec2 size = uAspect > 1.0 ? vec2(uAspect, 1.0) : vec2(1.0, 1.0 / uAspect);
    vec2 p = uv * size;
    vec3 c = texture(uSrc, uv).rgb;
    if (uGlow > 0.0) {
        vec3 g = texture(uGlowTex, uv).rgb * uGlow * 1.15;
        c = 1.0 - (1.0 - c) * (1.0 - clamp(g, 0.0, 0.95));
    }
    c = adjust(c);
    c = look(c, p);
    if (uVignette > 0.0) {
        float r = length((uv - 0.5) * size / length(size) * 2.0);
        c *= 1.0 - uVignette * 0.72 * smoothstep(0.35, 1.08, r);
    }
    if (uGrain > 0.0) {
        float n = noise(p * 900.0) * 0.6 + noise(p * 520.0 + 17.0) * 0.4 - 0.5;
        float l = dot(c, LUMA);
        c += n * uGrain * 0.42 * (0.35 + 0.65 * (1.0 - abs(2.0 * l - 1.0)));
    }
    return clamp(c, 0.0, 1.0);
}

float roundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

vec3 frame(vec2 uv) {
    vec2 px = uv * uOut;
    vec2 a = uRect.xy * uOut, s = uRect.zw * uOut;
    float unit = min(s.x, s.y);
    if (uFrame == 1) return vec3(1.0);
    if (uFrame == 2) {
        vec3 c = vec3(0.972, 0.962, 0.938);
        c -= 0.022 * noise(px / unit * 380.0) + 0.012 * noise(px / unit * 40.0);
        float d = roundBox(px - a - s * 0.5, s * 0.5, 0.0);
        return c * (1.0 - 0.2 * exp(-max(d, 0.0) / (unit * 0.005)));
    }
    // Плёнка: перфорация идёт вдоль длинной стороны кадра.
    bool tall = s.y >= s.x;
    vec2 q = tall ? px : px.yx;
    vec2 total = tall ? uOut : uOut.yx;
    vec2 a2 = tall ? a : a.yx;
    float strip = a2.x;
    float count = floor(total.y / (strip * 0.78));
    float period = total.y / count;
    float side = min(q.x, total.x - q.x);
    vec2 h = vec2(side - strip * 0.5, (fract(q.y / period) - 0.5) * period);
    float d = roundBox(h, vec2(strip * 0.24, period * 0.29), strip * 0.09);
    vec3 base = vec3(0.045, 0.04, 0.038) + 0.012 * noise(px / unit * 300.0);
    return mix(vec3(0.93, 0.92, 0.89), base, smoothstep(-0.75, 0.75, d));
}

void main() {
    vec2 uv = (vUv - uRect.xy) / uRect.zw;
    if (uFrame == 0) {
        outColor = vec4(photo(vUv), 1.0);
        return;
    }
    vec2 px = (abs(uv - 0.5) - 0.5) * uRect.zw * uOut;
    float edge = clamp(0.5 - max(px.x, px.y), 0.0, 1.0);
    outColor = vec4(mix(frame(vUv), photo(clamp(uv, 0.0, 1.0)), edge), 1.0);
}
