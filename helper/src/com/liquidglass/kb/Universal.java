package com.liquidglass.kb;

import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Universal liquid glass: the look on phones without Honor's system material (any Android 13+).
 *
 * An app can't read another app's pixels, so a keyboard can't refract the app behind it on stock
 * Android. Instead: the system's cross-window blur does the backdrop (composited by SurfaceFlinger,
 * free for us), and an AGSL shader draws each key as a glass lens over it: a flat clear
 * pane (rounded-rect SDF) with one hairline of light at its edge, like Honor's keys, under a
 * fixed light, that bends {@link Backdrop} by Snell's law. No painted rainbow: colour at
 * the edge with nothing bending behind it only looks like a sticker. Where we do own the pixels, the
 * refraction is real: a pressed key bends and magnifies its own letter.
 *
 * Shader maths adapted from QWEA0/Liquid-Glass-Android (MIT) and Honor's HnFusionView approach;
 * the idea of
 * lighting the edge by fresnel comes from liquid-glass-studio by iyinchao (MIT).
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

    static final String CAP = Backdrop.FIELD
            + "uniform float2 size;      // cap A size, px (coordinates: cap A's top-left = 0,0)\n"
            + "uniform float radius;     // corner radius, px\n"
            + "uniform float dark;       // 1 = dark glass\n"
            + "uniform float2 origin;    // this cap's top-left on the screen\n"
            + "uniform float refr;       // Refraction, 1 = default\n"
            + "uniform float clearK;     // Transparency 0..1\n"
            + "uniform float milkK;      // Frost's milk, for popups: nothing behind them shows it through\n"
            + "uniform float coverK;     // how much the pane hides of what is behind the keyboard\n"
            + "uniform float refracts;   // 0 = the slab is not known yet: plain glass\n"
            + "uniform float press;      // 0..1\n"
            + "uniform float dp;\n"
            + "uniform float density;    // 1 = key, >1 = popup / panel (denser over other keys)\n"
            + "uniform float merge;      // 1 = fused with a neighbour (liquid merge)\n"
            + "uniform float4 rectB;     // neighbour cap (l, t, r, b) in the same coordinates\n"
            + "uniform float radiusB;\n"
            + "uniform float k;          // smooth-min blend radius\n"
            + "uniform float tintK;      // fine-tune multipliers, 1 = default\n"
            + "uniform float edgeK;\n"
            + "uniform float depthK;\n"
            + "uniform float thickK;\n"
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
            + "  float2 n;\n"
            + "  if (merge < 0.5) {              // a plain key: the edge's direction straight from its shape, no extra samples\n"
            + "    float2 pq = xy - size * 0.5;\n"
            + "    float2 m = abs(pq) - size * 0.5 + radius;\n"
            + "    n = m.x > 0.0 && m.y > 0.0 ? normalize(m) : m.x > m.y ? float2(1.0, 0.0) : float2(0.0, 1.0);\n"
            + "    n *= float2(pq.x < 0.0 ? -1.0 : 1.0, pq.y < 0.0 ? -1.0 : 1.0);\n"
            + "  } else {\n"
            + "    float e = 0.5;\n"
            + "    n = normalize(float2(field(xy + float2(e, 0)) - field(xy - float2(e, 0)), field(xy + float2(0, e)) - field(xy - float2(0, e))) + 1e-5);\n"
            + "  }\n"
            + "  float v = clamp(xy.y / size.y, 0.0, 1.0);\n"
            + "  // Honor's key next to ours: a flat, even pane; all the light sits in a hairline at the edge, strongest where\n"
            + "  // it faces the light and where it leaves the glass again on the far side, almost gone in between\n"
            + "  const float2 ld = float2(-0.349, -0.937);\n"
            + "  float cs = dot(n, ld);\n"
            + "  // stays a hairline with every slider at 100 (they are shared with Honor's glass, where that looks right):\n"
            + "  float w = dp * mix(0.55, 0.85, clamp(thickK * 0.58, 0.0, 1.0));\n"
            + "  float line = exp(-(d * d) / (w * w));\n"
            + "  float near = max(cs, 0.0), far = max(-cs, 0.0);\n"
            + "  float edge = line * (0.12 + 0.50 * near * near * near + 0.26 * far * far * far);\n"
            + "  // the edge's light bleeds a little into the pane, no further than the corner's curve\n"
            + "  float inset = max(1.0, min(min(4.0 * dp * depthK, radius), min(size.x, size.y) * 0.4));\n"
            + "  float u = 1.0 - clamp(-d / inset, 0.0, 1.0);\n"
            + "  float bleed = u * u * u * 0.035 * near;\n"
            + "  float body = (0.115 + 0.08 * press) * density * tintK;\n"
            + "  if (dark < 0.5) body = min(0.9, (mix(0.50, 0.40, v) + 0.10 * press) * mix(1.0, density, 0.5) * tintK);\n"
            + "  // a popup over the keys: tint makes it denser, never white (white letters on it vanished at high tint)\n"
            + "  if (dark > 0.5 && density > 1.0) body = min(body, 0.16 + 0.08 * press);\n"
            + "  float glow = clamp(body + (edge + bleed) * min(edgeK, 1.2), 0.0, 1.0);\n"
            + "  float a = glow;\n"
            + "  float3 col = float3(glow);\n"
            + "  if (refracts > 0.5) {\n"
            + "    // Real refraction. The pane is flat on top and rounds off at its edge along a squircle; it lies a little above\n"
            + "    // the picture. A ray straight down hits the surface, turns by Snell's law (glass, 1.5) and lands further in:\n"
            + "    // clear in the middle, and at the rim the key's far side swings into view, squeezed.\n"
            + "    float rim = max(1.0, min(min(13.0 * dp * clamp(depthK, 0.6, 1.4), radius * 1.15), min(size.x, size.y) * 0.46));\n"
            + "    float t = clamp(-d / rim, 0.02, 1.0);\n"
            + "    float i1 = 1.0 - t, i3 = i1 * i1 * i1;\n"
            + "    float hgt = sqrt(sqrt(max(1.0 - i3 * i1, 1e-4)));\n"
            + "    float rise = i3 / (hgt * hgt * hgt) * clamp(thickK, 0.6, 1.5);\n"
            + "    float s1 = rise / sqrt(1.0 + rise * rise);\n"
            + "    float s2 = s1 / 1.5;\n"
            + "    float c1a = sqrt(max(1.0 - s1 * s1, 0.0)), c2a = sqrt(1.0 - s2 * s2);\n"
            + "    float bendT = (s1 * c2a - c1a * s2) / (c1a * c2a + s1 * s2);\n"
            + "    float2 q = origin + xy - n * bendT * (30.0 + 12.0 * hgt) * dp * refr * (1.0 + 0.35 * press);\n"
            + "    // where rays crowd together the glass gathers light\n"
            + "    float3 pane = back(q) * (1.20 + 0.55 * bendT + 0.08 * press) + 0.045 * tintK;\n"
            + "    // see-through glass has no colour of its own: a faint neutral film in the middle, and at the rim a narrow\n"
            + "    // band of bent light, strongest where the edge faces up or down and quiet along the sides\n"
            + "    float mid = 1.0 - smoothstep(0.10, 0.55, bendT);\n"
            + "    float grey = dot(pane, float3(0.2126, 0.7152, 0.0722));\n"
            + "    pane = mix(pane, float3(grey), 0.45 * clearK);\n"
            + "    float3 film = float3(0.17, 0.175, 0.19) + 0.10 * press;\n"
            + "    pane = mix(pane, film, 0.80 * clearK * mid);\n"
            + "    if (density > 1.0) pane = mix(pane, MILK, milkK);\n"
            + "    pane *= 1.0 - 0.45 * clearK * (1.0 - mid) * (1.0 - cs * cs);\n"
            + "    float cover = mix(density > 1.0 ? 0.90 : coverK, mix(0.96, 0.62, clearK), smoothstep(0.05, mix(0.35, 0.60, clearK), bendT));\n"
            + "    if (density > 1.0) cover = max(cover, 0.90);\n"
            + "    float hair = (edge + bleed) * min(edgeK, 1.2);\n"
            + "    pane *= min(1.0, 0.62 / max(max(pane.r, pane.g), max(pane.b, 0.01)));\n"
            + "    col = pane * cover;\n"
            + "    col = col + hair * (1.0 - col);\n"
            + "    a = cover + hair * (1.0 - cover);\n"
            + "  }\n"
            + "  col = min(col, float3(a));\n"
            + "  return half4(half3(col) * half(aa), half(a * aa));\n"
            + "}\n";

    // ------------------------------------------------------------------ pressed-key lens (real refraction)

    static final String LENS = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float2 at;       // lens centre (finger / key centre)\n"
            + "uniform float k;         // 0..1 strength\n"
            + "uniform float refr;      // fine-tune Refraction multiplier, 1 = default\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 d = xy - at;\n"
            + "  float r = length(d) / (min(size.x, size.y) * 0.55);\n"
            + "  float bulge = k * 0.20 * refr * exp(-r * r * 1.8);   // magnify toward the centre\n"
            + "  float2 base = at + d * (1.0 - bulge);\n"
            + "  return content.eval(base);\n"
            + "}\n";

    private static final int TAG_LENS = 0x6c6b0040;
    private static final int TAG_LENS_STATE = 0x6c6b0041;

    private static final class LensState {
        final RuntimeShader shader = new RuntimeShader(LENS);
        float strength = Float.NaN, x = Float.NaN, y = Float.NaN, refraction = Float.NaN;
        int width, height;
    }

    /** Pressed key: its own letter seen through a bulging drop (real refraction of our pixels). */
    /** The lens shader failed on this GPU: never retried (it ran per frame of every press). */
    private static volatile boolean lensBroken;

    static void lens(View key, float strength, float fx, float fy) {
        if (HonorGlass.available()) return;
        try {
            if (strength < 0.02f || !shaders() || lensBroken) {
                if (key.getTag(TAG_LENS) != null) { key.setRenderEffect(null); key.setTag(TAG_LENS, null); }
                return;
            }
            float k = Math.min(1f, strength);
            float refr = GlassTune.refraction(key.getContext());
            int width = Math.max(1, key.getWidth()), height = Math.max(1, key.getHeight());
            LensState state = (LensState) key.getTag(TAG_LENS_STATE);
            if (state == null) {
                state = new LensState();
                key.setTag(TAG_LENS_STATE, state);
            }
            boolean sameSize = state.width == width && state.height == height;
            boolean sameRefraction = state.refraction == refr;
            if (key.getTag(TAG_LENS) != null && sameSize && sameRefraction
                    && Math.abs(state.strength - k) < 0.03f
                    && Math.abs(state.x - fx) < 2f && Math.abs(state.y - fy) < 2f) return;

            if (!sameSize) state.shader.setFloatUniform("size", width, height);
            if (state.x != fx || state.y != fy) state.shader.setFloatUniform("at", fx, fy);
            if (state.strength != k) state.shader.setFloatUniform("k", k);
            if (!sameRefraction) state.shader.setFloatUniform("refr", refr);
            key.setRenderEffect(RenderEffect.createRuntimeShaderEffect(state.shader, "content"));
            state.width = width;
            state.height = height;
            state.x = fx;
            state.y = fy;
            state.strength = k;
            state.refraction = refr;
            key.setTag(TAG_LENS, Boolean.TRUE);
        } catch (Throwable t) {
            lensBroken = true;
            if (key.getTag(TAG_LENS) != null) {
                key.setTag(TAG_LENS, null);
                try { key.setRenderEffect(null); } catch (Throwable ignored) {}
            }
            L.e("lens disabled", t);
        }
    }

    // ------------------------------------------------------------------ light

    /** Light from the top, a little left. Fixed: it used to follow the phone's tilt (a gimmick, and it kept redrawing). */
    static final float lightX = 0.35f, lightY = 0.94f;
    private static final ArrayList<WeakReference<View>> keys = new ArrayList<>();

    static void setKeys(ArrayList<View> ks) {
        keys.clear();
        for (View k : ks) keys.add(new WeakReference<>(k));
    }

    /** Redraw the caps round a point on the screen (finger light), not the whole board. */
    static void redraw(float x, float y, float reach) {
        for (WeakReference<View> w : keys) {
            View k = w.get();
            if (k == null || k.getBackground() == null || !k.isShown()) continue;
            k.getLocationOnScreen(spot);
            float dx = Math.max(0f, Math.max(spot[0] - x, x - spot[0] - k.getWidth()));
            float dy = Math.max(0f, Math.max(spot[1] - y, y - spot[1] - k.getHeight()));
            if (dx * dx + dy * dy < reach * reach) k.getBackground().invalidateSelf();
        }
    }

    private static final int[] spot = new int[2];
}
