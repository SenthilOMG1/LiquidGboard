package com.liquidglass.kb;

import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.view.View;

/**
 * Universal look: refraction where we own the pixels. An app can't bend what is behind its window without
 * Honor's material, but the tab row is ours: what lies under the edge of {@link TabLens}' lens bends. Android 13+. (Pushing the letters round a pressed key was tried and dropped: moving targets are hard
 * to type on.)
 */
final class LensBend {
    private LensBend() {}

    private static final String SDF = ""
            + "float sdRound(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "float2 normalAt(float2 p, float2 b, float r) {\n"
            + "  float2 g = float2(sdRound(p + float2(0.5, 0), b, r) - sdRound(p - float2(0.5, 0), b, r),\n"
            + "                    sdRound(p + float2(0, 0.5), b, r) - sdRound(p - float2(0, 0.5), b, r));\n"
            + "  return g / max(length(g), 1e-4);\n"
            + "}\n";

    private static final String BEND = ""
            + "uniform shader content;\n"
            + "uniform float2 at;\n"
            + "uniform float2 half_;\n"
            + "uniform float amount;      // px at the very edge\n"
            + "uniform float bezel;\n"
            + SDF
            + "half4 main(float2 xy) {\n"
            + "  float2 p = xy - at;\n"
            + "  float r = half_.y;\n"
            + "  float d = sdRound(p, half_, r);\n"
            + "  if (d >= 0.0) return content.eval(xy);\n"
            + "  float t = clamp(1.0 + d / bezel, 0.0, 1.0);\n"
            + "  float2 bend = normalAt(p, half_, r) * amount * t * t;\n"
            + "  return content.eval(xy - bend);\n"
            + "}\n";

    private static boolean broken;

    private static boolean on() {
        return !broken && !HonorGlass.available() && Universal.shaders();
    }

    private static RuntimeShader bend;
    private static View bent;

    /** The lens lies over {@code host} at (cx, cy), half its size (hw, hh); {@code amount} 0..1. */
    static void lens(View host, float cx, float cy, float hw, float hh, float amount) {
        if (amount < 0.02f || !on()) { noLens(); return; }
        try {
            if (bent != null && bent != host) bent.setRenderEffect(null);
            bent = host;
            float dp = host.getResources().getDisplayMetrics().density;
            if (bend == null) bend = new RuntimeShader(BEND);
            bend.setFloatUniform("at", cx, cy);
            bend.setFloatUniform("half_", hw, hh);
            bend.setFloatUniform("amount", 13f * dp * amount * (0.5f + 0.5f * Math.min(1.5f, GlassTune.refraction(host.getContext()))));
            bend.setFloatUniform("bezel", 15f * dp);
            host.setRenderEffect(RenderEffect.createRuntimeShaderEffect(bend, "content"));
        } catch (Throwable t) {
            fail(t);
        }
    }

    static void noLens() {
        if (bent == null) return;
        try { bent.setRenderEffect(null); } catch (Throwable ignored) {}
        bent = null;
    }

    private static void fail(Throwable t) {
        broken = true;
        L.e("lens bend off", t);
        noLens();
    }
}
