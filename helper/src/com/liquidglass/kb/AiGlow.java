package com.liquidglass.kb;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Rainbow AI glow around the keyboard while Rambler voice / AI Writing Tools is active, in the
 * spirit of Apple Intelligence and Gemini: a soft luminous band hugging the glass edge, colours
 * flowing around it, shimmering. One AGSL shader on the GPU, drawn additively over the glass;
 * runs only while AI is active (plus the fade).
 */
final class AiGlow extends View {
    private static final String SHADER =
            "uniform float2 size;\n" +
            "uniform float t;\n" +
            "uniform float dp;\n" +
            "uniform float radius;\n" +
            "uniform float alpha;\n" +
            "half3 hue(float h) {\n" +
            "  return half3(0.5 + 0.5 * cos(6.28318 * (h + float3(0.0, 0.33, 0.67))));\n" +
            "}\n" +
            "half4 main(float2 p) {\n" +
            "  float2 c = size * 0.5;\n" +
            "  float2 q = abs(p - c) - (c - radius);\n" +
            "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;\n" +
            "  float inside = max(0.0, -d);\n" +
            "  float ang = atan(p.y - c.y, p.x - c.x);\n" +
            // a bright rim plus a wide soft bloom inward; breathing + travelling shimmer
            "  float breathe = 0.85 + 0.15 * sin(t * 2.2);\n" +
            "  float shimmer = 0.7 + 0.3 * sin(ang * 3.0 - t * 2.6) * sin(ang * 1.7 + t * 1.3);\n" +
            "  float rim = exp(-inside / (3.0 * dp));\n" +
            "  float bloom = exp(-inside / (22.0 * dp)) * 0.55;\n" +
            "  float top = 1.0 + 0.35 * (1.0 - smoothstep(0.0, c.y, p.y));\n" +
            "  float g = (rim + bloom) * shimmer * breathe * top * alpha;\n" +
            "  half3 col = hue(fract(ang / 6.28318 + t * 0.09));\n" +
            "  col = mix(col, half3(1.0), half(0.18 * rim));\n" +
            "  return half4(col * g, g);\n" +
            "}\n";

    private static AiGlow instance;

    private final RuntimeShader shader;
    private static boolean failed;
    private static int failures;

    private static boolean honorRender() {
        return HonorGlass.available();
    }
    private final Paint paint = new Paint();
    private float t, alpha, target;
    private long lastNs;
    private boolean ticking;

    private AiGlow(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        shader = new RuntimeShader(SHADER); // rainbow light on top; on Honor the glass edge glows too
        if (shader != null) paint.setShader(shader);
        paint.setBlendMode(BlendMode.PLUS); // light added on top of the glass: it glows
        setWillNotDraw(false);
    }

    /** Called after every glass pass with whether any AI surface is showing. */
    static void update(View root, Rect slab, boolean aiActive) {
        try {
            if (!(root instanceof FrameLayout)) return;
            if (instance == null) {
                if (!aiActive || failed || android.os.Build.VERSION.SDK_INT < 33) return;   // RuntimeShader: API 33+
                Glass.aiDiag(root);
                instance = new AiGlow(root.getContext());
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1, Gravity.TOP);
                ((FrameLayout) root).addView(instance, lp);
                L.d("ai glow created");
            }
            AiGlow g = instance;
            if (g.getParent() != root) { // keyboard view recreated: move the glow over
                if (g.getParent() instanceof ViewGroup) ((ViewGroup) g.getParent()).removeView(g);
                ((FrameLayout) root).addView(g, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1, Gravity.TOP));
            }
            if (slab != null && !slab.isEmpty()) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) g.getLayoutParams();
                if (lp.topMargin != slab.top || lp.height != slab.height()) {
                    lp.topMargin = slab.top;
                    lp.height = slab.height();
                    g.setLayoutParams(lp);
                }
            }
            if (root instanceof ViewGroup && ((ViewGroup) root).indexOfChild(g) != ((ViewGroup) root).getChildCount() - 1) g.bringToFront();
            float want = aiActive ? 1f : 0f;
            if (want != g.target) {
                g.target = want;
                if (aiActive) {
                    Haptics.voice(root.getContext(), true);
                    L.d("ai glow on");
                } else {
                    Haptics.voice(root.getContext(), false);
                    L.d("ai glow off");
                }
                g.start();
            }
            // shown again while AI is still on: the loop stopped when the keyboard hid, restart it
            if (want > 0f && !g.ticking && g.isShown()) g.start();
            failures = 0;   // only failures in a row count
        } catch (Throwable t) {
            failed = ++failures >= 3; // a transient failure may retry; a broken one stops after 3
            L.e("ai glow", t);
        }
    }

    private float prog;   // linear fade progress; alpha is its eased value

    private void start() {
        if (ticking) return;
        ticking = true;
        lastNs = 0;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            try { frame(ns); } catch (Throwable e) { L.e("ai glow frame", e); ticking = false; }
        }
    };

    private void frame(long ns) {
        {
            float dt = lastNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastNs) / 1e9f);
            lastNs = ns;
            t += dt;
            // fade: in over ~0.35 s, out over ~0.5 s
            float rate = target > prog ? 3f : 2f;
            prog += Math.signum(target - prog) * Math.min(Math.abs(target - prog), rate * dt);
            alpha = prog * prog * (3f - 2f * prog);       // smoothstep: eases in and out, no hard start/stop
            if (honor) driveHonorEdge(ns);
            invalidate();
            if (prog <= 0.001f && target == 0f) {
                alpha = 0f; prog = 0f;
                ticking = false;
                if (honor) {
                    HonorGlass.aiEdgeColor = 0;
                    if (getParent() instanceof View) Glass.refreshBody((View) getParent());
                }
                invalidate();
                return;
            }
            if (target > 0f && !isShown()) { // keyboard hidden: stop until shown again
                ticking = false;
                return;
            }
            Choreographer.getInstance().postFrameCallback(frame);
        }
    }

    /** Honor's renderer available: the glow is the glass's own edge light (rainbow, rotating). */
    private final boolean honor = HonorGlass.available();
    private long lastEdgeNs;

    private void driveHonorEdge(long ns) {
        if (ns - lastEdgeNs < 50_000_000L) return; // ~20 updates/s: each one rebuilds the slab material
        lastEdgeNs = ns;
        float hue = (t * 0.18f) % 1f;
        int rgb = android.graphics.Color.HSVToColor(new float[]{hue * 360f, 0.75f, 1f}) & 0xffffff;
        int a = (int) (255 * Math.min(1f, alpha) * (0.85f + 0.15f * (float) Math.sin(t * 2.2f)));
        HonorGlass.aiEdgeColor = a <= 2 ? 0 : (a << 24) | rgb;
        HonorGlass.aiEdgeAngle = (t * 70f) % 360f;            // the light travels around the rim
        HonorGlass.aiEdgeThickness = 6f + 3f * (float) Math.sin(t * 2.6f);
        if (getParent() instanceof View) Glass.refreshBody((View) getParent());
    }

    @Override protected void onDraw(Canvas c) {
        if (shader == null) return;
        if (alpha <= 0.001f || getWidth() == 0 || getHeight() < 4) return;
        float dp = getResources().getDisplayMetrics().density;
        shader.setFloatUniform("size", getWidth(), getHeight());
        shader.setFloatUniform("t", t);
        shader.setFloatUniform("dp", dp);
        shader.setFloatUniform("radius", 28 * dp);
        shader.setFloatUniform("alpha", alpha);
        c.drawRect(0, 0, getWidth(), getHeight(), paint);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (target > 0f) start();
    }
}
