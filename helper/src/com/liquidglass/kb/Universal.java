package com.liquidglass.kb;

import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Universal liquid glass: the look on phones without Honor's system material (any Android 13+).
 *
 * An app can't read another app's pixels, so a keyboard can't refract the app behind it on stock
 * Android. Instead: the system's cross-window blur does the backdrop (composited by SurfaceFlinger,
 * free for us), and an AGSL shader draws each key as a glass lens over it: rounded-rect SDF, the
 * bright compressed rim of a thick lens, spectral dispersion at the edge and a specular highlight
 * lit by a light that follows the phone's tilt (gravity sensor). Where we do own the pixels, the
 * refraction is real: a pressed key bends and magnifies its own letter.
 *
 * Shader maths adapted from QWEA0/Liquid-Glass-Android (MIT) and Honor's HnFusionView approach;
 * the edge lighting (fresnel rim, angled glare + opposite glare, dark edge band) follows
 * liquid-glass-studio by iyinchao (MIT), minus the background refraction.
 */
final class Universal {
    private Universal() {}

    /** Set when the glass shader failed on this GPU: drawn glass from then on, logged once. */
    static volatile boolean broken;
    static int failures;     // shader draw failures in a row (3 = broken)

    static boolean shaders() {
        return Build.VERSION.SDK_INT >= 33 && !broken;
    }

    // ------------------------------------------------------------------ key cap (drawn glass)

    static final String CAP = ""
            + "uniform float2 size;      // cap A size, px (coordinates: cap A's top-left = 0,0)\n"
            + "uniform float radius;     // corner radius, px\n"
            + "uniform float dark;       // 1 = dark glass\n"
            + "uniform float2 light;     // light direction (from tilt)\n"
            + "uniform float press;      // 0..1\n"
            + "uniform float dp;\n"
            + "uniform float density;    // 1 = key, >1 = popup / panel (denser over other keys)\n"
            + "uniform float merge;      // 1 = fused with a neighbour (liquid merge)\n"
            + "uniform float4 rectB;     // neighbour cap (l, t, r, b) in the same coordinates\n"
            + "uniform float radiusB;\n"
            + "uniform float k;          // smooth-min blend radius\n"
            + "float sdRound(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "float sminf(float a, float b, float kk) {\n"
            + "  if (kk <= 0.0001) return min(a, b);\n"
            + "  float h = clamp(0.5 + 0.5 * (b - a) / kk, 0.0, 1.0);\n"
            + "  return mix(b, a, h) - kk * h * (1.0 - h);\n"
            + "}\n"
            + "float field(float2 xy) {\n"
            + "  float dA = sdRound(xy - size * 0.5, size * 0.5, radius);\n"
            + "  if (merge < 0.5) return dA;\n"
            + "  float2 cb = (rectB.xy + rectB.zw) * 0.5;\n"
            + "  float dB = sdRound(xy - cb, (rectB.zw - rectB.xy) * 0.5, radiusB);\n"
            + "  return sminf(dA, dB, k);\n"
            + "}\n"
            + "half4 main(float2 xy) {\n"
            + "  float d = field(xy);\n"
            + "  float aa = 1.0 - smoothstep(-0.75, 0.75, d);\n"
            + "  if (aa <= 0.0) return half4(0);\n"
            + "  float e = 0.5;\n"
            + "  float2 g = float2(field(xy + float2(e, 0)) - field(xy - float2(e, 0)), field(xy + float2(0, e)) - field(xy - float2(0, e)));\n"
            + "  float2 n = normalize(g + 1e-5);\n"
            + "  float2 c = size * 0.5;\n"
            + "  float2 p = xy - c;\n"
            + "  float v = clamp(xy.y / size.y, 0.0, 1.0);\n"
            + "  float depth = max(-d, 0.0);\n"
            + "  float body = (mix(0.15, 0.10, v) + 0.08 * press) * density;\n"
            + "  if (dark < 0.5) body = min(0.9, (mix(0.50, 0.40, v) + 0.10 * press) * mix(1.0, density, 0.5));\n"
            + "  float2 ld = -normalize(light + 1e-5);\n"
            + "  float cs = dot(n, ld);\n"
            + "  float facing = max(cs, 0.0);\n"
            + "  // fresnel rim (liquid-glass-studio refFresnel): crisp thin edge, brighter on the lit side\n"
            + "  float fres = pow(1.0 - clamp(depth / (1.3 * dp), 0.0, 1.0), 3.0);\n"
            + "  float rimLit = fres * (0.16 + 0.34 * facing);\n"
            + "  // glare (liquid-glass-studio glare): angled streak on the lit side + weaker opposite reflection\n"
            + "  float lobe = pow(cs * cs, 1.4);\n"
            + "  float side = mix(0.30, 1.0, smoothstep(-0.15, 0.15, cs));\n"
            + "  float glareGeo = pow(1.0 - clamp(depth / (3.2 * dp), 0.0, 1.0), 2.2);\n"
            + "  float glare = lobe * side * glareGeo * (0.62 - 0.14 * dark) * (1.0 - 0.35 * press);\n"
            + "  // soft lit bevel under the rim\n"
            + "  float bevel = smoothstep(0.0, 1.0, 1.0 - clamp(depth / (6.0 * dp), 0.0, 1.0)) * facing * 0.06;\n"
            + "  float ang = atan(n.y, n.x);\n"
            + "  float3 spectrum = 0.5 + 0.5 * cos(ang * 2.0 + float3(0.0, 2.094, 4.188));\n"
            + "  float fringe = fres * facing * 0.07;\n"
            + "  float pool = press * exp(-dot(p / c, p / c) * 1.6) * 0.16;\n"
            + "  float glow = clamp(body + rimLit + glare + bevel + pool, 0.0, 1.0);\n"
            + "  // dark inner edge band (liquid-glass-studio darkEdge): thin shade just inside the rim, softer on the lit side\n"
            + "  float bandIn = smoothstep(0.6 * dp, 1.4 * dp, depth);\n"
            + "  float bandOut = 1.0 - smoothstep(2.2 * dp, 4.2 * dp, depth);\n"
            + "  float band = bandIn * bandOut * (0.07 + 0.07 * dark) * (1.0 - 0.6 * facing);\n"
            + "  float3 col = float3(1.0) * glow + (spectrum - 0.5) * fringe;\n"
            + "  float a = clamp(glow + fringe * 0.5 + band * (1.0 - glow), 0.0, 1.0);\n"
            + "  col = clamp(col, float3(0.0), float3(a));\n"
            + "  return half4(half3(col) * half(aa), half(a * aa));\n"
            + "}\n";

    // ------------------------------------------------------------------ pressed-key lens (real refraction)

    static final String LENS = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float2 at;       // lens centre (finger / key centre)\n"
            + "uniform float k;         // 0..1 strength\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 d = xy - at;\n"
            + "  float r = length(d) / (min(size.x, size.y) * 0.55);\n"
            + "  float bulge = k * 0.20 * exp(-r * r * 1.8);          // magnify toward the centre\n"
            + "  float2 base = at + d * (1.0 - bulge);\n"
            + "  // a touch of chromatic dispersion where the lens bends hardest\n"
            + "  float2 disp = d * k * 0.012 * smoothstep(0.2, 0.9, r);\n"
            + "  half4 m = content.eval(base);\n"
            + "  half4 sr = content.eval(base + disp);\n"
            + "  half4 sb = content.eval(base - disp);\n"
            + "  // premultiplied-safe: colour never exceeds its own alpha (no dark / garbage pixels at edges)\n"
            + "  half a = max(m.a, max(sr.a, sb.a));\n"
            + "  return half4(min(half3(sr.r, m.g, sb.b), half3(a)), a);\n"
            + "}\n";

    private static final int TAG_LENS = 0x6c6b0040;
    private static final int TAG_LENS_SHADER = 0x6c6b0041;

    /** Pressed key: its own letter seen through a bulging drop (real refraction of our pixels). */
    /** The lens shader failed on this GPU: never retried (it ran per frame of every press). */
    private static volatile boolean lensBroken;

    static void lens(View key, float strength, float fx, float fy) {
        if (!shaders() || lensBroken || HonorGlass.available()) return;
        try {
            if (strength < 0.02f) {
                if (key.getTag(TAG_LENS) != null) { key.setRenderEffect(null); key.setTag(TAG_LENS, null); }
                return;
            }
            Object cached = key.getTag(TAG_LENS_SHADER);
            RuntimeShader s = cached instanceof RuntimeShader ? (RuntimeShader) cached : new RuntimeShader(LENS);
            key.setTag(TAG_LENS_SHADER, s);   // one shader per key, uniforms updated per frame
            s.setFloatUniform("size", Math.max(1, key.getWidth()), Math.max(1, key.getHeight()));
            s.setFloatUniform("at", fx, fy);
            float k = Math.min(1f, strength);
            Object last = key.getTag(TAG_LENS);
            if (last instanceof float[]) {
                float[] l = (float[]) last;   // unchanged enough: keep the current effect
                if (Math.abs(l[0] - k) < 0.03f && Math.abs(l[1] - fx) < 2f && Math.abs(l[2] - fy) < 2f) return;
            }
            s.setFloatUniform("k", k);
            key.setRenderEffect(RenderEffect.createRuntimeShaderEffect(s, "content"));
            key.setTag(TAG_LENS, new float[]{k, fx, fy});
        } catch (Throwable t) {
            lensBroken = true;
            try { key.setRenderEffect(null); } catch (Throwable ignored) {}
            L.e("lens disabled", t);
        }
    }

    // ------------------------------------------------------------------ tilt light

    static volatile float lightX = 0.35f, lightY = 0.94f;   // default: light from the top, a bit left
    private static SensorManager sm;
    private static boolean listening;
    private static long lastInvalidate;
    private static final ArrayList<WeakReference<View>> keys = new ArrayList<>();

    static void setKeys(ArrayList<View> ks) {
        keys.clear();
        for (View k : ks) keys.add(new WeakReference<>(k));
    }

    private static final SensorEventListener GRAVITY = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            // gravity in the screen plane -> the light sits "above" the phone and slides as you tilt
            float gx = -e.values[0] / 9.81f, gy = e.values[1] / 9.81f;
            float nx = 0.8f * lightX + 0.2f * Math.max(-1f, Math.min(1f, gx * 1.4f + 0.2f));
            float ny = 0.8f * lightY + 0.2f * (0.75f + 0.25f * Math.max(-1f, Math.min(1f, gy)));   // flat phone: light still from the top
            float moved = Math.abs(nx - lightX) + Math.abs(ny - lightY);
            lightX = nx;
            lightY = ny;
            long now = android.os.SystemClock.uptimeMillis();
            if (moved > 0.03f && now - lastInvalidate > 50) {      // <= 20 Hz, only on a real tilt
                lastInvalidate = now;
                for (WeakReference<View> w : keys) {
                    View k = w.get();
                    if (k != null && k.isShown() && k.getBackground() != null) k.getBackground().invalidateSelf();
                }
            }
        }
        @Override public void onAccuracyChanged(Sensor s, int a) {}
    };

    /** Tilt light only while the keyboard is on screen (no battery cost when hidden). */
    static void light(Context c, boolean on) {
        if (!shaders() || HonorGlass.available()) on = false;
        try {
            if (sm == null) sm = (SensorManager) c.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
            if (sm == null) return;
            if (on && !listening) {
                Sensor g = sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (g != null) listening = sm.registerListener(GRAVITY, g, SensorManager.SENSOR_DELAY_UI);
            } else if (!on && listening) {
                sm.unregisterListener(GRAVITY);
                listening = false;
            }
        } catch (Throwable t) {
            L.e("tilt light", t);
        }
    }
}
