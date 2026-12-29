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
            "uniform float rbot;\n" +
            "uniform float alpha;\n" +
            "half3 hue(float h) {\n" +
            "  return half3(0.5 + 0.5 * cos(6.28318 * (h + float3(0.0, 0.33, 0.67))));\n" +
            "}\n" +
            "half4 main(float2 p) {\n" +
            "  float2 c = size * 0.5;\n" +
            // keyboard corners on top, the screen's own corners at the bottom
            "  float r = p.y < c.y ? radius : rbot;\n" +
            "  float2 q = abs(p - c) - (c - r);\n" +
            "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "  float inside = max(0.0, -d);\n" +
            "  float ang = atan(p.y - c.y, p.x - c.x);\n" +
            // a bright rim plus a wide soft bloom inward; breathing + travelling shimmer
            "  float breathe = 0.85 + 0.15 * sin(t * 2.2);\n" +
            "  float shimmer = 0.7 + 0.3 * sin(ang * 3.0 - t * 2.6) * sin(ang * 1.7 + t * 1.3);\n" +
            "  float rim = exp(-inside / (3.0 * dp));\n" +
            "  float bloom = exp(-inside / (22.0 * dp)) * 0.55;\n" +
            "  float top = 1.0 + 0.35 * (1.0 - smoothstep(0.0, c.y, p.y));\n" +
            // nothing outside the rounded shape: outside points counted as "on the rim" and lit the
            // corners at full strength, which made the glow a square
            "  float inShape = 1.0 - smoothstep(-0.75 * dp, 0.5 * dp, d);\n" +
            "  float g = (rim + bloom) * shimmer * breathe * top * alpha * inShape;\n" +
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
    private final Pace pace = new Pace();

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
            // drawn in the window's decor, not inside the keyboard view: the keyboard view ends above
            // the nav buttons, so the glow was a closed box round the keys ("a square")
            View rv = root.getRootView();
            final FrameLayout host = rv instanceof FrameLayout ? (FrameLayout) rv : (FrameLayout) root;
            if (instance != null && instance.getContext() != root.getContext()) {
                instance.retire(true);                // a new keyboard (service recreated): don't carry the old one's context
            }
            if (instance == null) {
                if (!aiActive || failed || android.os.Build.VERSION.SDK_INT < 33) return;   // RuntimeShader: API 33+
                GlassHeader.aiDiag(root);
                instance = new AiGlow(root.getContext());
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1, Gravity.TOP);
                host.addView(instance, lp);
                L.d("ai glow created");
            }
            AiGlow g = instance;
            g.kbRoot = new java.lang.ref.WeakReference<>(root);
            if (g.getParent() != host) { // keyboard view recreated: move the glow over
                g.moving = true;
                try {
                    if (g.getParent() instanceof ViewGroup) ((ViewGroup) g.getParent()).removeView(g);
                    host.addView(g, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1, Gravity.TOP));
                } finally { g.moving = false; }
            }
            if (slab != null && !slab.isEmpty()) {
                int top = slab.top, h = slab.height(), left = slab.left, w = slab.width();
                if (host != root && host.getHeight() > 0) {
                    int[] a = new int[2], b = new int[2];
                    root.getLocationInWindow(a);
                    host.getLocationInWindow(b);
                    top = slab.top + a[1] - b[1];
                    left = slab.left + a[0] - b[0];
                    // docked: down to the bottom of the screen (round the nav strip); floating: the frame only
                    h = Floating.active() ? slab.height() : host.getHeight() - top;
                }
                // one-handed / floating: the glow hugs the slab, not the whole screen width
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) g.getLayoutParams();
                if (h > 0 && w > 0 && (lp.topMargin != top || lp.height != h || lp.leftMargin != left || lp.width != w)) {
                    lp.topMargin = top;
                    lp.height = h;
                    lp.leftMargin = left;
                    lp.width = w;
                    lp.gravity = Gravity.TOP | Gravity.LEFT;
                    g.setLayoutParams(lp);
                }
            }
            if (host.indexOfChild(g) != host.getChildCount() - 1) g.bringToFront();
            float want = aiActive ? 1f : 0f;
            if (want != g.target) {
                g.target = want;
                boolean voice = Mic.listening() || GlassHeader.ramblerShowing();
                boolean wasVoice = g.voiceOn;             // read before it changes: voice_end needs the old state
                g.voiceOn = aiActive && voice;
                if (aiActive) {
                    if (g.voiceOn) Haptics.voice(root.getContext(), true);
                    L.d("ai glow on");
                } else {
                    if (wasVoice) Haptics.voice(root.getContext(), false);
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
    private java.lang.ref.WeakReference<View> kbRoot;
    private boolean voiceOn;

    private float bottomRadius = -1f;   // cached: recomputed when layout or insets change, not every frame

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        bottomRadius = -1f;
    }

    @Override public android.view.WindowInsets onApplyWindowInsets(android.view.WindowInsets in) {
        bottomRadius = -1f;
        return super.onApplyWindowInsets(in);
    }

    /** The display's bottom corner radius: the glass runs into the screen's own curve, the glow follows it. */
    private float screenBottomRadius(float dp) {
        if (bottomRadius < 0f) bottomRadius = measureBottomRadius(dp);
        return bottomRadius;
    }

    private float measureBottomRadius(float dp) {
        if (Floating.active()) return (honor ? 28 : 26) * dp;   // floating: the slab's own corners, wherever it sits
        try {
            // only when the glow really ends at the bottom of the screen (docked keyboard)
            int[] p = new int[2];
            getLocationOnScreen(p);
            android.view.WindowMetrics wm = getContext().getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
            if (wm == null || p[1] + getHeight() < wm.getBounds().bottom - 4) return (honor ? 28 : 26) * dp;   // floating: the slab's own corners
            if (getRootWindowInsets() != null) {
                android.view.RoundedCorner rc = getRootWindowInsets().getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT);
                return rc != null ? rc.getRadius() : 0f;     // square-cornered screen: square glow
            }
        } catch (Throwable ignored) {}
        return 28 * dp;
    }

    private View kb() {
        View r = kbRoot != null ? kbRoot.get() : null;
        return r != null ? r : getParent() instanceof View ? (View) getParent() : null;
    }


    private void start() {
        if (ticking) return;
        ticking = true;
        lastNs = 0;
        pace.start();
        FullRate.ask(this);                           // no finger on the screen: Android would let it go slower
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private void halt() {
        ticking = false;
        pace.stop();
        FullRate.done(this);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            try { frame(ns); } catch (Throwable e) { L.e("ai glow frame", e); halt(); }
        }
    };

    private void frame(long ns) {
        {
            if (!pace.due()) { Choreographer.getInstance().postFrameCallback(frame); return; }
            float dt = lastNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastNs) / 1e9f);
            lastNs = ns;
            t += dt;
            // fade: in over ~0.35 s, out over ~0.5 s
            float rate = target > prog ? 3f : 2f;
            prog += Math.signum(target - prog) * Math.min(Math.abs(target - prog), rate * dt);
            alpha = prog * prog * (3f - 2f * prog);       // smoothstep: eases in and out, no hard start/stop
            driveHonorEdge();                         // universal too: its slab / strip rim takes the colour
            invalidate();
            if (prog <= 0.001f && target == 0f) {
                alpha = 0f; prog = 0f;
                halt();
                HonorGlass.aiEdgeColor = 0;
                View kr = kb();
                if (kr != null && honor) GlassBody.refreshBody(kr);
                else TiltRim.redraw();                  // universal rim back to its own light
                invalidate();
                return;
            }
            if (target > 0f && !isShown()) { // keyboard hidden: stop until shown again
                halt();
                return;
            }
            Choreographer.getInstance().postFrameCallback(frame);
        }
    }

    /** Honor's renderer available: the glow is the glass's own edge light (rainbow, rotating). */
    private final boolean honor = HonorGlass.available();

    /** With every picture, like the light itself: one update of MagicOS's glass takes 0.1 ms (it is no system call). */
    private void driveHonorEdge() {
        float hue = (t * 0.18f) % 1f;
        int rgb = android.graphics.Color.HSVToColor(new float[]{hue * 360f, 0.75f, 1f}) & 0xffffff;
        int a = (int) (255 * Math.min(1f, alpha) * (0.85f + 0.15f * (float) Math.sin(t * 2.2f)));
        HonorGlass.aiEdgeColor = a <= 2 ? 0 : (a << 24) | rgb;
        HonorGlass.aiEdgeAngle = (t * 70f) % 360f;            // the light travels around the rim
        HonorGlass.aiEdgeThickness = 6f + 3f * (float) Math.sin(t * 2.6f);
        View kr = kb();
        if (!honor) TiltRim.redraw();                 // universal: the drawn rim just redraws in the new colour
        else if (kr != null) GlassBody.refreshBody(kr);
    }

    @Override protected void onDraw(Canvas c) {
        if (shader == null) return;
        if (alpha <= 0.001f || getWidth() == 0 || getHeight() < 4) return;
        float dp = getResources().getDisplayMetrics().density;
        shader.setFloatUniform("size", getWidth(), getHeight());
        shader.setFloatUniform("t", t);
        shader.setFloatUniform("dp", dp);
        shader.setFloatUniform("radius", (honor ? 28 : 26) * dp);   // the slab's own corners
        shader.setFloatUniform("rbot", Math.min(screenBottomRadius(dp), Math.min(getWidth(), getHeight()) / 2f));
        shader.setFloatUniform("alpha", alpha);
        c.drawRect(0, 0, getWidth(), getHeight(), paint);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (target > 0f) start();
    }

    private boolean moving;   // our own move to a recreated keyboard view: not a goodbye

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        // its window is gone: let it (and that window) go; a later AI surface makes a new one. Never touch
        // the hierarchy here: the parent is in the middle of detaching its children
        if (!moving) retire(false);
    }

    /** Stop and forget this glow: no frame loop, no rainbow left on the rim, no static reference to its window. */
    private void retire(boolean removeFromParent) {
        halt();
        try { Choreographer.getInstance().removeFrameCallback(frame); } catch (RuntimeException ignored) {}
        if (removeFromParent && getParent() instanceof ViewGroup && !moving) {
            moving = true;                       // removing it ourselves must not re-enter retire()
            try { ((ViewGroup) getParent()).removeView(this); } finally { moving = false; }
        }
        if (instance == this) {
            instance = null;
            if (HonorGlass.aiEdgeColor != 0) { HonorGlass.aiEdgeColor = 0; TiltRim.redraw(); }
        }
    }
}
