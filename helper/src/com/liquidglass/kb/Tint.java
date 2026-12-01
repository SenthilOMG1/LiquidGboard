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

    /** Lift of dark-glass keys (alpha of the white mask): constant, the glass never adapts. */
    static int keyLift() {
        return 0x34;
    }

    static void start(final View rootView) {
        if (started && startedRoot != null && startedRoot.get() != rootView) {
            View cur = startedRoot.get();
            // never take the listener from a keyboard that is still on screen
            if (cur != null && cur.isAttachedToWindow() && cur.getWindowVisibility() == View.VISIBLE) return;
            if (!rootView.isShown()) return;
            stop();
        }
        if (started || !HonorGlass.available() || !Prefs.b(rootView.getContext(), Prefs.ADAPT_COLOR)) return;
        final View root = rootView;
        try {
            HnMaterialManager.ColorPickParams p = new HnMaterialManager.ColorPickParams();
            p.frameInterval = 15;            // ~8 samples/s at 120 Hz: labels follow scrolling content
            p.crossLayer = true;             // what is BEHIND the keyboard window
            p.mode = HnMaterialManager.ColorPickParams.COLOR_PICK_MODE_VALUE;
            p.needCallback = true;
            HnMaterialManager.setColorPickListener(root, new HnMaterialManager.IColorPickListenerEx() {
                @Override public void colorChangedEx(long frame, HnMaterialManager.ColorPickResult r) {
                    final int v = r.avgValue;
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            try {
                                // a late sample from a keyboard we already left: ignore
                                if (!started || startedRoot == null || startedRoot.get() != root) return;
                                if (rawLogged < 12) { rawLogged++; L.d("colour pick value=" + v); }
                                if (v < 0 || v > 100) return;            // Honor discards out-of-range samples too
                                onValue(root, v / 100f);
                            } catch (Throwable t) { L.e("tint", t); }
                        }
                    });
                }
            }, p);
            startedRoot = new java.lang.ref.WeakReference<>(rootView);
            started = true;                  // only once the listener is really in place
            L.d("adaptive labels: colour pick listening");
        } catch (Throwable t) {
            L.d("adaptive labels unavailable: " + t);
        }
    }

    /** Adaptive labels or glass turned off, or the keyboard moved: stop sampling. */
    static void stop() {
        if (!started) return;
        View cur = startedRoot != null ? startedRoot.get() : null;
        try { if (cur != null) HnMaterialManager.removeColorPickListener(cur); } catch (Throwable ignored) {}
        started = false;
        startedRoot = null;
        value = -1f;
    }

    private static void onValue(View root, float v) {
        // ease toward the new value so scrolling content doesn't strobe the labels
        value = value < 0 ? v : value + (v - value) * 0.35f;
        // black over bright, white over dark; the switch points sit around the contrast crossover
        // (~0.46) with hysteresis so a mid-grey app doesn't make the labels flicker
        Boolean want = blackLabels == null ? Boolean.valueOf(value > 0.50f)
                : blackLabels ? Boolean.valueOf(value > 0.42f) : Boolean.valueOf(value > 0.56f);
        if (!want.equals(blackLabels)) {
            blackLabels = want;
            L.d("labels -> " + (want ? "black" : "white") + " value=" + String.format("%.2f", value));
            Glass.recolor(root);
        }
    }
}
