package com.liquidglass.kb;

/**
 * Universal look: the shaders of the glass, for the keyboard's slab and for what lies on it (keys, pills, bubbles).
 * They are only light and smoke: the app shows through them, softened by the system's own blur.
 *
 * The lens has the same strength and width as the one on Honor's phones, measured from the outside with a page of
 * position-coded colours: a ray that enters s inside the edge comes from further in by
 * refraction x depth x (1-x)^2 (69 + 59 (1-x)^4) dp, x = s / (11 dp x thickness), straight along the edge's normal.
 */
final class LensShader {
    private LensShader() {}

    /** The lens is this wide at Thickness 100, in dp. */
    static final float WIDE = 11.1f;

    static final String HEAD = ""
            + "uniform float2 size;      // px (coordinates: top-left = 0,0)\n"
            + "uniform float radius;     // of the corners, px\n"
            + "uniform float2 origin;    // top-left on the screen\n"
            + "uniform float dp;\n"
            + "uniform float wide;       // the lens at the edge, px\n"
            + "uniform float power;      // refraction x depth, 0..1\n"
            + "uniform float edgeK;      // Edge light, 1 = default\n"
            + "uniform float smoke;      // how much the sheet darkens, 0..1\n"
            + "uniform float milk;       // Frost's haze, 0..1\n"
            + "uniform float glowK;      // light caught in the glass, 0..1\n"
            + "uniform float4 area;      // the slab on the screen: left, top, width, height\n"
            + "layout(color) uniform half4 c1;   // the theme's colours\n"
            + "layout(color) uniform half4 c2;\n"
            + "layout(color) uniform half4 c3;\n"
            + "const float3 MILK = float3(0.788, 0.820, 0.878);\n"
            + "const float2 LIGHT = float2(-0.349, -0.937);   // where it comes from: above, a little left\n"
            + "float sdRound(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "float2 outward(float2 xy) {   // the edge's direction straight from the shape, no extra samples\n"
            + "  float2 p = xy - size * 0.5;\n"
            + "  float2 m = abs(p) - size * 0.5 + radius;\n"
            + "  float2 n = m.x > 0.0 && m.y > 0.0 ? normalize(m) : m.x > m.y ? float2(1.0, 0.0) : float2(0.0, 1.0);\n"
            + "  return n * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);\n"
            + "}\n"
            + "float lens(float i, float k) {   // i: 1 at the edge, 0 where the lens ends; how far towards the middle, px\n"
            + "  float i2 = i * i;\n"
            + "  return power * k * dp * i2 * (69.0 + 59.0 * i2 * i2);\n"
            + "}\n"
            + "float hairline(float d, float w) { return exp(-(d + w) * (d + w) / (w * w)); }   // whole, just inside the edge\n"
            + "float3 glow(float2 q) {   // the theme's light, soft and wide, with two folds in it that a lens can bend\n"
            + "  float2 s = (q - area.xy) / max(area.z, 1.0);\n"
            + "  float2 w = s + 0.030 * sin(s.yx * float2(9.0, 7.0));\n"
            + "  float2 a = w - float2(0.10, 0.02), b = w - float2(0.95, 0.24), c = w - float2(0.40, 0.74);\n"
            + "  float3 col = float3(c1.rgb) * exp(-dot(a, a) * 6.0) * 0.22 + float3(c2.rgb) * exp(-dot(b, b) * 6.0) * 0.18\n"
            + "      + float3(c3.rgb) * exp(-dot(c, c) * 7.0) * 0.16;\n"
            + "  float f = 0.5 + 0.5 * cos((w.x + w.y * 1.45) * 11.0 + 0.6);\n"
            + "  f *= f; f *= f; f *= f;\n"
            + "  return (col + f * 0.07 * mix(float3(1.0), float3(c1.rgb), 0.35)) * glowK;\n"
            + "}\n";

    /** Light over smoke. Light hides nothing it doesn't outshine, smoke has no colour: over a dark app it can't be seen. */
    private static final String LIT = ""
            + "half4 lit(float3 light, float dark, float aa) {\n"
            + "  light = clamp(light, float3(0.0), float3(1.0));\n"
            + "  float l = max(light.r, max(light.g, light.b));\n"
            + "  return half4(half3(light) * half(aa), half((1.0 - (1.0 - dark) * (1.0 - l)) * aa));\n"
            + "}\n";

    static final String SLAB_MAIN = ""
            + "half4 main(float2 xy) {\n"
            + "  float d = sdRound(xy - size * 0.5, size * 0.5, radius);\n"
            + "  float2 n = outward(xy);\n"
            + "  float i = clamp(1.0 + d / (wide * 1.6), 0.0, 1.0);\n"
            + "  float2 q = origin + xy - n * lens(i, 0.6);\n";

    /** The slab: its outline is the path it is drawn with, its edge line is {@link TiltRim}'s. */
    static final String SLAB = HEAD + LIT + SLAB_MAIN
            + "  return lit(glow(q) + MILK * milk, smoke, 1.0);\n"
            + "}\n";

    static final String KEY_HEAD = ""
            + "uniform float press;      // 0..1\n"
            + "layout(color) uniform half4 accent;   // Enter's tint, alpha 0 = none\n"
            + "uniform float merge;      // 1 = fused with a neighbour (liquid merge)\n"
            + "uniform float4 rectB;     // that neighbour (l, t, r, b) in the same coordinates\n"
            + "uniform float radiusB;\n"
            + "uniform float k;          // how softly the two flow together\n"
            + "float field(float2 xy) {\n"
            + "  float dA = sdRound(xy - size * 0.5, size * 0.5, radius);\n"
            + "  if (merge < 0.5) return dA;\n"
            + "  float2 cb = (rectB.xy + rectB.zw) * 0.5;\n"
            + "  float dB = sdRound(xy - cb, (rectB.zw - rectB.xy) * 0.5, radiusB);\n"
            + "  if (k <= 0.0001) return min(dA, dB);\n"
            + "  float h = clamp(0.5 + 0.5 * (dB - dA) / k, 0.0, 1.0);\n"
            + "  return mix(dB, dA, h) - k * h * (1.0 - h);\n"
            + "}\n";

    static final String KEY_MAIN = ""
            + "half4 main(float2 xy) {\n"
            + "  float d = field(xy);\n"
            + "  float aa = 1.0 - smoothstep(-0.75, 0.75, d);\n"
            + "  if (aa <= 0.0) return half4(0);\n"
            + "  float2 n;\n"
            + "  if (merge < 0.5) n = outward(xy);\n"
            + "  else n = normalize(float2(field(xy + float2(0.5, 0)) - field(xy - float2(0.5, 0)), field(xy + float2(0, 0.5)) - field(xy - float2(0, 0.5))) + 1e-5);\n"
            + "  float i = clamp(1.0 + d / min(wide, min(size.x, size.y) * 0.46), 0.0, 1.0);\n"
            + "  float2 off = n * lens(i, min(1.0, min(size.x, size.y) / (29.0 * dp)) * (1.0 + 0.35 * press));\n"
            + "  float2 p = xy - off;\n"
            + "  if (merge < 0.5) p = clamp(p, float2(1.5), size - 1.5);\n"
            + "  float2 q = origin + p;\n"
            + "  float cs = dot(n, LIGHT), near = max(cs, 0.0), far = max(-cs, 0.0);\n"
            + "  // all the light sits in a hairline: strongest where the edge faces the light and where the light leaves again\n"
            + "  float line = hairline(d, dp * 0.42) * (0.13 + 0.36 * near * near * near + 0.28 * far * far * far) * min(edgeK, 1.4);\n";

    /** A clear drop on the slab: its own light, a little of the slab's bent light, and shade where the edge turns away. */
    static final String KEY = HEAD + LIT + KEY_HEAD + KEY_MAIN
            + "  float i2 = i * i;\n"
            + "  float3 l = glow(q) * (0.35 + 0.9 * i2) + 0.045 + 0.09 * press;\n"
            + "  l += i2 * (0.050 * near + 0.034 * far) * min(edgeK, 1.4) + line;\n"
            + "  half4 g = lit(l, i2 * (0.05 + 0.13 * (1.0 - cs * cs)), 1.0);\n"
            + "  return (g + half4(accent.rgb * accent.a, accent.a) * (1.0 - g.a)) * half(aa);\n"
            + "}\n";
}
