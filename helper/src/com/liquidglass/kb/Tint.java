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
            stop();
        }
        if (!HonorGlass.available() || !Prefs.b(rootView.getContext(), Prefs.ADAPT_COLOR)) return;
        final View root = rootView;
        try {
            HnMaterialManager.ColorPickParams p = new HnMaterialManager.ColorPickParams();
            p.frameInterval = 5;            // ~12 samples/s at 120 Hz: follows Chrome repainting behind the keys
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

    /** Adaptive labels or glass turned off, or the keyboard moved: stop sampling. */
    static void stop() {
        blackLabels = null;           // the next app decides from its first sample, not a stale state
        pendingSince = 0;
        lastWanted = null;
        if (!started) return;
        View cur = pickView != null ? pickView.get() : null;
        try { if (cur != null) HnMaterialManager.removeColorPickListener(cur); } catch (Throwable ignored) {}
        started = false;
        startedRoot = null;
        pickView = null;
        lifted = false;
        value = -1f;
    }

    private static long pendingSince, liftSince, lastFlipAt;
    private static Boolean lastWanted;

    private static void onValue(View root, float v) {
        // ease toward the new value so scrolling content doesn't strobe the labels
        value = value < 0 ? v : value + (v - value) * 0.7f;
        Boolean rawWant = value > 0.46f;
        // black over bright, white over dark; the switch points sit around the contrast crossover
        // (~0.46) with hysteresis so a mid-grey app doesn't make the labels flicker
        // switch points at the real black/white contrast crossover (~0.46): 0.43 / 0.49 (was 0.42 / 0.56:
        // white labels could stay white on a mid-grey page for good)
        Boolean want = blackLabels == null ? Boolean.valueOf(value > 0.46f)
                : blackLabels ? Boolean.valueOf(value > 0.43f) : Boolean.valueOf(value > 0.49f);
        // debounce: the text field behind the keyboard changes as you type (suggestions, new lines),
        // so a flip must hold for ~0.5 s and never happens mid-typing (was: labels flickering)
        long now = android.os.SystemClock.uptimeMillis();
        boolean typing = now - Haptics.lastTouchAt() < 700 || Haptics.fingerDown();
        if (blackLabels != null && !want.equals(blackLabels)) {
            // clearly bright / clearly dark behind: switch now, typing or not. Borderline: short hold
            // decisive = two samples in a row agree (a flashing video doesn't strobe the labels), and
            // at most one flip per 0.6 s
            boolean decisive = (value > 0.64f || value < 0.34f) && lastWanted != null && lastWanted.equals(want);
            if (pendingSince == 0) pendingSince = now;
            boolean dwell = now - lastFlipAt < 600;
            if (dwell || (!decisive && (now - pendingSince < (typing ? 400 : 180)))) want = blackLabels;
        } else {
            pendingSince = 0;
        }
        boolean liftWant = lifted ? value < 0.18f : value < 0.10f;
        if (liftWant != lifted) {
            if (liftSince == 0) liftSince = now;
            if (now - liftSince < (typing ? 400 : 180)) liftWant = lifted;
        } else {
            liftSince = 0;
        }
        lastWanted = rawWant;
        if (!want.equals(blackLabels)) {
            lastFlipAt = now;
            pendingSince = 0;
            blackLabels = want;
            L.d("labels -> " + (want ? "black" : "white") + " value=" + String.format("%.2f", value));
            Glass.recolor(root);
        }
        // frosted lift over near-black, with hysteresis (on < 0.10, off > 0.18) so it never flickers
        boolean lift = liftWant;
        if (lift != lifted) {
            liftSince = 0;
            lifted = lift;
            L.d("frosted lift " + (lift ? "on" : "off") + " value=" + String.format("%.2f", value));
            Glass.contrastChanged(root);     // restyle slab + keys with the new recipe
        }
    }
}
