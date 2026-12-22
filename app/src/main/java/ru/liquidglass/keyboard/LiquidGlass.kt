package ru.liquidglass.keyboard

/**
 * AGSL-шейдер Liquid Glass (Android 13+).
 * Формула преломления: SDF скруглённого прямоугольника, градиент SDF = нормаль
 * кромки, в зоне bezel луч смещается по нормали с профилем pow(1-t, 2.4) —
 * линза по краю клавиши + хроматическая аберрация (R/G/B смещаются по-разному).
 */
object LiquidGlass {
    const val AGSL = """
uniform shader uBg;
uniform float2 uOffset;
uniform float2 uSize;
uniform float uRadius;
uniform float uBezel;
uniform float uRefract;
uniform float uPress;
uniform float uAlpha;
uniform float uTime;
uniform float uDm;
uniform float3 uTintA;
uniform float3 uTintB;

float sdRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 hb = uSize * 0.5;
    float2 p = coord - uOffset - hb;
    float r = min(uRadius, min(hb.x, hb.y));
    float d = -sdRR(p, hb, r);
    float aa = clamp(d + 0.6, 0.0, 1.0);
    if (aa <= 0.0) { return half4(0.0); }

    float2 e = float2(0.8, 0.0);
    float2 g = float2(
        sdRR(p + e.xy, hb, r) - sdRR(p - e.xy, hb, r),
        sdRR(p + e.yx, hb, r) - sdRR(p - e.yx, hb, r));
    float gl = length(g);
    float2 n = gl > 0.0001 ? g / gl : float2(0.0, -1.0);

    float t = clamp(d / max(uBezel, 1.0), 0.0, 1.0);
    float bend = pow(1.0 - t, 2.4);
    float2 drift = float2(sin(uTime * 0.35), cos(uTime * 0.27)) * 6.0 * uDm;
    float2 disp = -n * bend * uRefract * (1.0 + 0.45 * uPress);
    float2 uv = coord + drift;

    float3 env = float3(
        uBg.eval(uv + disp * 1.15).r,
        uBg.eval(uv + disp).g,
        uBg.eval(uv + disp * 0.85).b);

    float3 col = env * 0.62 + float3(0.030, 0.040, 0.085);
    float milk = 0.05 + 0.14 * uAlpha + 0.10 * uPress;
    col = mix(col, float3(1.0), milk);

    float sheen = clamp(0.5 - p.y / max(uSize.y, 1.0), 0.0, 1.0);
    col += float3(0.10, 0.11, 0.14) * sheen * sheen;

    float2 L = normalize(float2(-0.55, -0.85));
    float ring = (1.0 - t) * (1.0 - t);
    float face = clamp(dot(n, L), 0.0, 1.0);
    col += float3(1.0) * ring * (0.16 + 0.60 * face);
    float anti = clamp(dot(n, -L), 0.0, 1.0);
    col *= 1.0 - 0.22 * ring * anti;

    float hair = 1.0 - clamp(abs(d - 1.2) / 1.4, 0.0, 1.0);
    col += float3(0.85, 0.92, 1.0) * hair * 0.16;

    float3 acc = mix(uTintA, uTintB, 0.5 + 0.5 * sin(uTime * 0.8));
    col += acc * uPress * (0.16 + 0.55 * ring);

    col = clamp(col, 0.0, 1.0);
    float a = aa * clamp(0.42 + 0.42 * uAlpha + 0.20 * uPress, 0.0, 0.96);
    return half4(half3(col * a), half(a));
}
"""
}