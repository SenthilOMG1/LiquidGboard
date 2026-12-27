package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;

/**
 * Universal look: a clear drop of light, for glass that lies OVER something which has to stay readable (the tab
 * lens over its icons, the flash over a pressed word). Same light as a key's edge in {@link Universal#CAP}: a
 * hairline, strongest where it faces the light and where it leaves the glass again, bleeding a little inwards.
 * Android 13+; {@link #draw} says no on anything else and the caller paints its plain version.
 */
final class LightGlass {
    private static final String LIGHT = ""
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float dp;\n"
            + "uniform float body;       // light in the middle, 0..1\n"
            + "uniform float light;      // everything, 0..1\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 p = xy - size * 0.5;\n"
            + "  float2 m = abs(p) - size * 0.5 + radius;\n"
            + "  float d = length(max(m, float2(0.0))) + min(max(m.x, m.y), 0.0) - radius;\n"
            + "  float aa = 1.0 - smoothstep(-0.75, 0.75, d);\n"
            + "  if (aa <= 0.0) return half4(0);\n"
            + "  float2 n = m.x > 0.0 && m.y > 0.0 ? normalize(m) : m.x > m.y ? float2(1.0, 0.0) : float2(0.0, 1.0);\n"
            + "  n *= float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);\n"
            + "  float cs = dot(n, float2(-0.349, -0.937));\n"
            + "  float near = max(cs, 0.0), far = max(-cs, 0.0);\n"
            + "  float w = dp * 0.9;\n"
            + "  float e = d + w * 0.6;     // the hairline sits just inside the edge, whole\n"
            + "  float line = exp(-(e * e) / (w * w));\n"
            + "  float edge = line * (0.22 + 0.58 * near * near + 0.34 * far * far);\n"
            + "  float u = 1.0 - clamp(-d / (8.0 * dp), 0.0, 1.0);\n"
            + "  float bleed = u * u * (0.10 * near + 0.06 * far);\n"
            + "  float a = clamp(body + edge + bleed, 0.0, 1.0) * light * aa;\n"
            + "  return half4(a, a, a, a);\n"
            + "}\n";

    private static boolean broken;
    private RuntimeShader shader;
    private Paint paint;

    /** False: nothing was drawn, use plain paint. Never on Honor's glass, which has its own light. */
    boolean draw(Canvas c, RectF r, float radius, float dp, float body, float light) {
        if (broken || HonorGlass.available() || !Universal.shaders() || !c.isHardwareAccelerated() || r.isEmpty()) return false;
        try {
            if (shader == null) {
                shader = new RuntimeShader(LIGHT);
                paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setShader(shader);
            }
            shader.setFloatUniform("size", r.width(), r.height());
            shader.setFloatUniform("radius", radius);
            shader.setFloatUniform("dp", dp);
            shader.setFloatUniform("body", body);
            shader.setFloatUniform("light", light);
        } catch (Throwable t) {
            broken = true;
            L.e("light glass off", t);
            return false;
        }
        int saved = c.save();
        c.translate(r.left, r.top);
        c.drawRect(0, 0, r.width(), r.height(), paint);
        c.restoreToCount(saved);
        return true;
    }
}
