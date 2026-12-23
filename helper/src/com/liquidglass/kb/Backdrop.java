package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.os.Build;

/**
 * Universal look: something real for the glass to bend. An app can't read what is behind its own window, so drawn
 * keys had nothing to refract and looked like grey boxes. So the slab carries its own backdrop: deep, soft colour
 * from the phone's theme with a few folds of light, plus the light under a pressing finger. It is a function of the screen position,
 * so the key shader ({@link Universal#CAP}) can evaluate the same picture at the BENT position: true refraction,
 * no permission, no copy of the screen. The blurred app still shows through the slab.
 */
final class Backdrop {
    private Backdrop() {}

    /** {@link GlassTune#MILK} for the shaders. */
    static final String MILK = "const float3 MILK = float3(0.788, 0.820, 0.878);\n";

    /** Shared by the slab and the keys. {@code q}: screen px. Stays dark enough for white letters. */
    static final String FIELD = MILK
            + "uniform float4 area;      // the slab on the screen: left, top, width, height\n"
            + "uniform float4 touch;     // finger light: screen x, y, strength, reach px\n"
            + "layout(color) uniform half4 c1;\n"
            + "layout(color) uniform half4 c2;\n"
            + "layout(color) uniform half4 c3;\n"
            + "float3 back(float2 q) {\n"
            + "  float2 s = (q - area.xy) / area.z;\n"
            + "  float2 w = s + 0.030 * sin(s.yx * float2(9.0, 7.0));\n"
            + "  float3 col = mix(float3(0.140, 0.155, 0.190), float3(0.080, 0.090, 0.115), clamp(s.y * 1.3, 0.0, 1.0));\n"
            + "  float2 a = w - float2(0.12, 0.10), b = w - float2(0.92, 0.30), c = w - float2(0.38, 0.72);\n"
            + "  col += float3(c1.rgb) * exp(-dot(a, a) * 7.0) * 0.36;\n"
            + "  col += float3(c2.rgb) * exp(-dot(b, b) * 7.0) * 0.32;\n"
            + "  col += float3(c3.rgb) * exp(-dot(c, c) * 8.0) * 0.30;\n"
            + "  // folds of light, one broad and one fine: a lens needs detail about its own size, or nothing visibly bends\n"
            + "  float f = 0.5 + 0.5 * cos((w.x * 1.1 + w.y * 1.7) * 9.0);\n"
            + "  float g = 0.5 + 0.5 * cos((w.x * 1.0 + w.y * 1.25) * 23.0 + 1.3);\n"
            + "  f *= f; f *= f; f *= f;\n"
            + "  g *= g; g *= g; g *= g;\n"
            + "  col += (f * 0.17 + g * 0.09) * mix(float3(1.0), float3(c1.rgb), 0.45);\n"
            + "  float2 h = (q - touch.xy) / touch.w;\n"
            + "  col += touch.z * 0.17 * exp(-dot(h, h) * 3.0) * mix(float3(1.0), float3(c1.rgb), 0.6);\n"
            + "  return col * min(1.0, 0.54 / max(max(col.r, col.g), max(col.b, 0.01)));   // dimmed as a whole: cut per channel, blue light went yellow\n"
            + "}\n";

    private static final String SLAB = FIELD
            + "uniform float2 origin;\n"
            + "uniform float milk;        // 0..1: share of Frost's milky layer in the sheet's colour\n"
            + "half4 main(float2 xy) {\n"
            + "  float3 col = mix(back(xy + origin), MILK, milk);\n"
            + "  return half4(half3(col), 1.0);\n"
            + "}\n";

    /** The theme's three colours (Material You follows the wallpaper on any Android 12+ phone). */
    static void colors(RuntimeShader s, Context c) {
        s.setColorUniform("c1", theme(c, android.R.color.system_accent1_500, 0xff4f6bd8));
        s.setColorUniform("c2", theme(c, android.R.color.system_accent3_500, 0xff9a5bb8));
        s.setColorUniform("c3", theme(c, android.R.color.system_accent2_500, 0xff3a8f9c));
    }

    private static int theme(Context c, int res, int fallback) {
        int color = fallback;
        try { color = c.getColor(res); } catch (RuntimeException ignored) {}
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] > 0.04f) hsv[1] = Math.max(0.45f, hsv[1]);   // muted themes turned to plain grey glass; true grey stays
        hsv[2] = Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }

    /** Screen rectangle the picture is laid out on; false while the slab isn't known yet. */
    static boolean area(RuntimeShader s) {
        Rect r = TiltRim.slabOnScreen();
        if (r.isEmpty()) return false;
        s.setFloatUniform("area", r.left, r.top, r.width(), r.height());
        return true;
    }

    // ------------------------------------------------------------------ finger light

    private static float touchX, touchY, touchOn, touchReach = 1f;
    private static final int[] at = new int[2];
    private static java.lang.ref.WeakReference<android.view.View> lit;

    static void finger(RuntimeShader s) {
        s.setFloatUniform("touch", touchX, touchY, touchOn, touchReach);
    }

    /** The pressed key's spring moved: its light lies under the glass, so the keys near it bend it too. They stay put. */
    static void touch(android.view.View key, float amount) {
        if (!Universal.shaders()) return;
        amount = Math.max(0f, Math.min(1f, amount));
        android.view.View owner = lit != null ? lit.get() : null;
        if (owner == key && Math.abs(amount - touchOn) < 0.12f && amount > 0f) return;   // no redraw nobody could see
        if (owner != key && (amount == 0f || owner != null && amount < touchOn)) return;   // fast typing: the newest press leads
        if (amount == 0f && touchOn == 0f) return;
        if (amount > 0f) {
            if (owner != key) {
                if (touchOn > 0f) Universal.redraw(touchX, touchY, touchReach * 1.6f);   // the last key's neighbours go dark
                lit = new java.lang.ref.WeakReference<>(key);
            }
            key.getLocationOnScreen(at);
            touchX = at[0] + key.getWidth() * key.getScaleX() / 2f;
            touchY = at[1] + key.getHeight() * key.getScaleY() / 2f;
            touchReach = 62f * key.getResources().getDisplayMetrics().density;
        }
        touchOn = amount;
        Universal.redraw(touchX, touchY, touchReach * 1.6f);
        TiltRim.redraw();
    }

    /** The slab's (and the strip's) own fill. One per drawable. */
    static final class Fill {
        private RuntimeShader shader;
        private int generation = -1;
        private static boolean broken;
        private final int[] host0 = new int[2];

        /** @return true when {@code paint} now carries the backdrop; its alpha still applies */
        boolean set(Paint paint, android.view.View host, float milk) {
            if (broken || Build.VERSION.SDK_INT < 33 || !Universal.shaders()) return false;
            try {
                if (shader == null) shader = new RuntimeShader(SLAB);
                if (!area(shader)) return false;
                if (generation != Glass.generation) {
                    colors(shader, host.getContext());
                    generation = Glass.generation;
                }
                host.getLocationOnScreen(host0);
                shader.setFloatUniform("origin", host0[0], host0[1]);
                finger(shader);
                shader.setFloatUniform("milk", milk);
                paint.setShader(shader);
                return true;
            } catch (RuntimeException e) {
                broken = true;
                L.e("backdrop off", e);
                return false;
            }
        }
    }
}
