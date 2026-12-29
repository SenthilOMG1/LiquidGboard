package com.liquidglass.kb;

/**
 * Universal look with a picture of the app behind the keyboard ({@link LiveScene}): the same slab and keys as in
 * {@link LensShader}, but they bend the app itself, as Honor's glass does. Where the app draws nothing (a launcher over
 * the wallpaper) the picture is empty and the glass stays see-through there.
 */
final class LiveShader {
    private LiveShader() {}

    /** The app under the sheet. White letters have to stay readable: what is brighter than that allows is dimmed as a whole and keeps its hue. */
    private static final String SCENE = ""
            + "uniform shader pic;       // the app behind the keyboard, as soft as Frost asks for\n"
            + "uniform float4 picAt;     // its left, top on the screen, and picture px per screen px\n"
            + "uniform float cap;        // the brightest grey left as it is\n"
            + "half4 scene(float2 q) {\n"
            + "  float2 at = (q - picAt.xy) * picAt.zw;\n"
            + "  at.y = abs(at.y);       // glass that has just grown upwards (emoji) is ahead of its picture: mirrored there, or its first line became stripes\n"
            + "  half4 app = pic.eval(at);\n"
            + "  float3 c = float3(app.rgb);\n"
            + "  c = max(mix(float3(dot(c, float3(0.2126, 0.7152, 0.0722))), c, 1.12), float3(0.0)) * (1.0 - smoke);\n"
            + "  float3 g = glow(q) + MILK * milk;\n"
            + "  float m = max(g.r, max(g.g, g.b));\n"
            + "  c = g + c * (1.0 - m);\n"
            + "  float l = dot(c, float3(0.2126, 0.7152, 0.0722));\n"
            + "  c *= min(1.0, (cap + (1.0 - cap) * 0.12 * smoothstep(cap, 1.0, l)) / max(l, 0.01));\n"
            + "  return half4(half3(c), half(1.0 - (1.0 - float(app.a)) * (1.0 - m)));\n"
            + "}\n";

    static final String SLAB = LensShader.HEAD + SCENE + LensShader.SLAB_MAIN
            + "  half4 c = scene(q);\n"
            + "  c.a = 1.0 - (1.0 - c.a) * half(1.0 - smoke);\n"
            + "  return half4(min(c.rgb, half3(c.a)), c.a);\n"
            + "}\n";

    static final String KEY = LensShader.HEAD + SCENE + LensShader.KEY_HEAD
            + "uniform float disp;       // rainbow at the edge, 0..1\n" + LensShader.KEY_MAIN
            + "  half4 s = scene(q);\n"
            + "  float3 c = float3(s.rgb);\n"
            + "  if (disp > 0.0 && i > 0.0) {\n"
            + "    c.r = float(scene(q + off * disp * 0.12).r);\n"
            + "    c.b = float(scene(q - off * disp * 0.12).b);\n"
            + "  }\n"
            + "  c = mix(c, float3(accent.rgb), float(accent.a));\n"
            + "  c = c * 1.05 + 0.014 + 0.09 * press;\n"
            + "  // the edge light carries the colour of what lies behind (white over grey and black), and rests on the sides\n"
            + "  float top = max(c.r, max(c.g, c.b));\n"
            + "  float3 hue = mix(float3(1.0), c / max(top, 0.05), 0.65 * smoothstep(0.05, 0.30, top));\n"
            + "  line *= 0.5 + 0.5 * min(1.0, 3.0 * (near * near * near + far * far * far));\n"
            + "  c = c + line * 1.15 * hue * (1.0 - c);\n"
            + "  float a = max(float(s.a), max(c.r, max(c.g, c.b)));\n"
            + "  return half4(half3(min(c, float3(a))) * half(aa), half(a * aa));\n"
            + "}\n";
}
