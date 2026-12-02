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
            pendingSince = 0;
            nRing = 0;
            value = -1f;
            lifted = false;
        }
        if (!started) return;
        View cur = pickView != null ? pickView.get() : null;
        try { if (cur != null) HnMaterialManager.removeColorPickListener(cur); } catch (Throwable ignored) {}
        started = false;
        startedRoot = null;
        pickView = null;
    }

    private static long pendingSince, liftSince, lastFlipAt;
    private static final float[] ring = new float[5];
    private static int nRing, iRing;

    /**
     * Median of the last 5 samples (~0.4 s): a spike behind one key (a cursor, a suggestion strip
     * redrawing, a video flash) never reaches the labels, while a real change shows in ~3 samples.
     * Then hysteresis (black > 0.54, white < 0.40 once decided) and at most one flip per 0.9 s.
     * (Was: an eased value that one 2-sample spike could flip: 7 flips in 35 s on a ChatGPT page.)
     */
    private static void onValue(View root, float v) {
        ring[iRing] = v;
        iRing = (iRing + 1) % ring.length;
        if (nRing < ring.length) nRing++;
        float[] s = java.util.Arrays.copyOf(ring, nRing);
        if (nRing < ring.length) for (int i = 0; i < nRing; i++) s[i] = ring[(iRing - nRing + i + ring.length) % ring.length];
        java.util.Arrays.sort(s);
        float med = s[nRing / 2];
        value = med;
        long now = android.os.SystemClock.uptimeMillis();
        boolean typing = now - Haptics.lastTouchAt() < 700 || Haptics.fingerDown();
        Boolean want = blackLabels == null ? Boolean.valueOf(med > 0.47f)
                : blackLabels ? Boolean.valueOf(med > 0.40f) : Boolean.valueOf(med > 0.54f);
        if (blackLabels != null && !want.equals(blackLabels)) {
            if (pendingSince == 0) pendingSince = now;
            boolean extreme = med > 0.66f || med < 0.30f;          // clearly bright / dark: right away
            long hold = extreme ? 100 : typing ? 450 : 220;
            if (now - pendingSince < hold || now - lastFlipAt < 900) want = blackLabels;
        } else {
            pendingSince = 0;
        }
        boolean liftWant = lifted ? med < 0.18f : med < 0.10f;
        if (liftWant != lifted) {
            if (liftSince == 0) liftSince = now;
            if (now - liftSince < (typing ? 400 : 180)) liftWant = lifted;
        } else {
            liftSince = 0;
        }
        if (!want.equals(blackLabels)) {
            lastFlipAt = now;
            pendingSince = 0;
            blackLabels = want;
            L.d("labels -> " + (want ? "black" : "white") + " median=" + String.format("%.2f", med));
            Glass.recolor(root);
        }
        // frosted lift over near-black, with hysteresis (on < 0.10, off > 0.18) so it never flickers
        if (liftWant != lifted) {
            liftSince = 0;
            lifted = liftWant;
            L.d("frosted lift " + (liftWant ? "on" : "off") + " median=" + String.format("%.2f", med));
            Glass.contrastChanged(root);     // restyle slab + keys with the new recipe
        }
    }
}
