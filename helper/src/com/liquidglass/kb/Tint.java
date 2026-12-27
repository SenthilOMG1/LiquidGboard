package com.liquidglass.kb;

import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.hihonor.android.graphics.material.HnMaterialManager;

/**
 * Adaptive key labels, the MagicOS way: HWUI colour picking on the keyboard's glass root,
 * cross-layer (it samples the windows underneath). Over a bright app the labels turn black, over
 * a dark one white. Only the labels change: the glass itself never follows the backdrop.
 *
 * Honor's own recipe (ColorPickEffect): the listener goes on the GLASS view itself (the keyboard
 * root, whose material has layerBackdrop), mode 0 = average value 0..100 of what is behind it.
 * (A transparent probe view in domain mode returned the same bogus colour over every app.)
 */
final class Tint {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static boolean started;
    private static java.lang.ref.WeakReference<View> startedRoot;
    /** Smoothed backdrop brightness 0..1, or -1 before the first sample. */
    private static float value = -1f;
    /** Labels: true = black letters (bright app behind), false = white, null = not decided yet. */
    private static volatile Boolean blackLabels;
    private static int rawLogged;

    private Tint() {}

    static Boolean blackLabels() {
        return blackLabels;
    }

    /** Near-black behind the keys (Chrome's strip, dark apps): the glass gets a light frosted lift. */
    private static volatile boolean lifted;

    static boolean lifted() {
        return lifted;
    }

    /**
     * Dark enough that the keys have nothing to bend: only their rim says "glass", so it is lit brighter.
     * Wider than {@link #lifted}, which also greys the slab: Chrome's dark strip samples at 0.11 to 0.12.
     */
    private static volatile boolean bare;
    private static long bareSince;

    static boolean bare() {
        return bare;
    }

    /** Lift of dark-glass keys (alpha of the white mask): stronger over near-black so keys read as glass. */
    static int keyLift() {
        return lifted ? 0x5c : 0x34;
    }

    private static java.lang.ref.WeakReference<View> pickView;

    /**
     * @param target the view whose backdrop is sampled: a glassed key in the middle of the board,
     *               so only what is BEHIND THE KEYS counts (the root spans the whole full-screen
     *               window and averaged the app above the keyboard in: Chrome's black strip under
     *               a white page gave mid values and black letters on black). null = the root.
     */
    static void start(final View rootView, View target) {
        final View want = target != null ? target : rootView;
        if (started) {
            View cur = pickView != null ? pickView.get() : null;
            View curRoot = startedRoot != null ? startedRoot.get() : null;
            if (cur == want) return;
            if (curRoot != rootView) {
                // never take the listener from a keyboard that is still on screen
                if (curRoot != null && curRoot.isAttachedToWindow() && curRoot.getWindowVisibility() == View.VISIBLE) return;
                if (!rootView.isShown()) return;
            } else if (cur != null && cur != rootView && cur.isAttachedToWindow() && cur.isShown()) {
                return;                      // keep a key that is still on screen: no re-register churn
            }
            stop(curRoot != rootView || cur == rootView); // same keyboard, key to key: keep the labels' state
        }
        if (!HonorGlass.available() || !Prefs.b(rootView.getContext(), Prefs.ADAPT_COLOR)) return;
        final View root = rootView;
        try {
            HnMaterialManager.ColorPickParams p = new HnMaterialManager.ColorPickParams();
            p.frameInterval = 7;            // ~12 samples/s at 120 Hz: follows Chrome repainting behind the keys
            p.crossLayer = true;             // what is BEHIND the keyboard window
            p.mode = HnMaterialManager.ColorPickParams.COLOR_PICK_MODE_VALUE;
            p.needCallback = true;
            HnMaterialManager.setColorPickListener(want, new HnMaterialManager.IColorPickListenerEx() {
                @Override public void colorChangedEx(long frame, HnMaterialManager.ColorPickResult r) {
                    final int v = r.avgValue;
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            try {
                                // a late sample from a view we already left: ignore
                                if (!started || pickView == null || pickView.get() != want) return;
                                if (rawLogged < 12) { rawLogged++; L.d("colour pick value=" + v); }
                                if (v < 0 || v > 100) return;            // Honor discards out-of-range samples too
                                onValue(root, v / 100f);
                            } catch (Throwable t) { L.e("tint", t); }
                        }
                    });
                }
            }, p);
            startedRoot = new java.lang.ref.WeakReference<>(rootView);
            pickView = new java.lang.ref.WeakReference<>(want);
            started = true;                  // only once the listener is really in place
            L.d("adaptive labels: sampling behind " + (want == rootView ? "the keyboard" : "a key"));
        } catch (Throwable t) {
            L.d("adaptive labels unavailable: " + t);
        }
    }

    static boolean running() {
        return started;
    }

    /** Adaptive labels or glass turned off, or the keyboard moved: stop sampling. */
    static void stop() {
        stop(true);
    }

    private static void stop(boolean reset) {
        if (reset) {
            blackLabels = null;       // the next app decides from its first sample, not a stale state
            value = -1f;
            settle();
            lifted = false;
            bare = false;
            bareSince = 0;
            liftSince = 0;            // a half-elapsed hold belongs to the old keyboard's backdrop
        }
        if (!started) return;
        View cur = pickView != null ? pickView.get() : null;
        try { if (cur != null) HnMaterialManager.removeColorPickListener(cur); } catch (Throwable ignored) {}
        started = false;
        startedRoot = null;
        pickView = null;
    }

    private static long liftSince;

    /**
     * Honor's own recipe (SystemUI uikit.transparency GrayscaleUpdateListener + ColorModeAnimator):
     * every sample decides at once against a wide hysteresis band, no median, no hold, no lockout;
     * the colour then glides there on a critically damped spring (stiffness 157.9, damping 25.1),
     * re-aimed mid-glide if the backdrop flips back. A one-sample spike only tints the labels a
     * few percent toward grey and back; a real change starts moving within one sample.
     * Band: Honor's width (18 points), centred where our key-backdrop sampling was calibrated.
     */
    private static final float WHITE_BELOW = 0.38f, BLACK_ABOVE = 0.56f;
    private static final float STIFFNESS = 157.9f, DAMPING = 25.1f;
    /** 0 = white labels, 1 = black: animated toward the decision. */
    private static float mix, vel;
    private static boolean animating;
    private static java.lang.ref.WeakReference<View> animRoot;

    /** The label colour right now (mid-glide greys included), or 0 before the first decision. */
    static int labelArgb() {
        if (blackLabels == null) return 0;
        int c = Math.round(255f * (1f - Math.max(0f, Math.min(1f, mix))));
        return 0xff000000 | (c << 16) | (c << 8) | c;
    }

    private static void onValue(View root, float v) {
        value = v;
        long now = android.os.SystemClock.uptimeMillis();
        boolean typing = now - Haptics.lastTouchAt() < 700 || Haptics.fingerDown();
        Boolean want = blackLabels == null ? Boolean.valueOf(v > (WHITE_BELOW + BLACK_ABOVE) / 2f)
                : v >= BLACK_ABOVE ? Boolean.TRUE : v <= WHITE_BELOW ? Boolean.FALSE : blackLabels;
        if (blackLabels == null) {
            blackLabels = want;                       // first sample: no glide from nothing
            mix = want ? 1f : 0f; vel = 0f;
            L.d("labels -> " + (want ? "black" : "white") + " value=" + String.format("%.2f", v));
            GlassLabels.recolor(root);
        } else if (!want.equals(blackLabels)) {
            blackLabels = want;
            L.d("labels -> " + (want ? "black" : "white") + " value=" + String.format("%.2f", v));
            glide(root);
        }
        // frosted lift over near-black restyles the glass (not just colours): keep its own hysteresis + hold
        boolean liftWant = lifted ? v < 0.18f : v < 0.10f;
        if (liftWant != lifted) {
            if (liftSince == 0) liftSince = now;
            if (now - liftSince < (typing ? 400 : 180)) liftWant = lifted;
        } else {
            liftSince = 0;
        }
        boolean bareWant = bare ? v < 0.22f : v < 0.16f;
        if (bareWant == bare) {
            bareSince = 0;
        } else if (bareSince == 0) {
            bareSince = now;
        } else if (now - bareSince >= (typing ? 400 : 180)) {
            bareSince = 0;
            bare = bareWant;
            L.d("bright rims " + (bare ? "on" : "off") + " value=" + String.format("%.2f", v));
            if (liftWant == lifted) Glass.contrastChanged(root);     // else the lift just below restyles both
        }
        if (liftWant != lifted) {
            liftSince = 0;
            lifted = liftWant;
            L.d("frosted lift " + (liftWant ? "on" : "off") + " value=" + String.format("%.2f", v));
            Glass.contrastChanged(root);     // restyle slab + keys with the new recipe
        }
    }

    private static long lastFrameNs;

    private static void glide(View root) {
        animRoot = new java.lang.ref.WeakReference<>(root);
        if (animating) return;                       // already gliding: the spring just re-aims
        animating = true;
        lastFrameNs = 0;
        android.view.Choreographer.getInstance().postFrameCallback(FRAME);
    }

    private static final android.view.Choreographer.FrameCallback FRAME = new android.view.Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!animating) return;                   // settled meanwhile: a stale callback must not repost
            try {
                View root = animRoot != null ? animRoot.get() : null;
                if (root == null || blackLabels == null || !root.isAttachedToWindow()) { settle(); return; }
                float dt = lastFrameNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastFrameNs) / 1e9f);
                lastFrameNs = ns;
                float target = blackLabels ? 1f : 0f;
                for (float rem = dt; rem > 0f; rem -= 0.004f) {     // small steps: stable spring
                    float h = Math.min(0.004f, rem);
                    float acc = -STIFFNESS * (mix - target) - DAMPING * vel;
                    vel += acc * h;
                    mix += vel * h;
                }
                boolean done = Math.abs(mix - target) < 0.004f && Math.abs(vel) < 0.05f;
                if (done) { mix = target; vel = 0f; }
                GlassLabels.recolor(root);
                if (done) { animating = false; return; }
                android.view.Choreographer.getInstance().postFrameCallback(this);
            } catch (Throwable t) {
                L.e("label glide", t);
                settle();
            }
        }
    };

    private static void settle() {
        animating = false;
        try { android.view.Choreographer.getInstance().removeFrameCallback(FRAME); }   // no second callback after a restart
        catch (RuntimeException ignored) {}       // not on a looper thread: nothing of ours is queued there
        if (blackLabels != null) mix = blackLabels ? 1f : 0f;
        vel = 0f;
    }
}
