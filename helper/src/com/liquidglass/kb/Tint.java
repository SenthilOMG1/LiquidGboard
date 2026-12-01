package com.liquidglass.kb;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import com.hihonor.android.graphics.material.HnMaterialManager;

/**
 * Glass that adapts to the app behind it, the MagicOS way: HWUI colour picking on the keyboard's
 * render node, cross-layer (it samples the windows underneath), dominant-colour mode. The body
 * glass takes a subtle tint of that colour and gets denser over bright content so labels stay
 * readable. Changes are smoothed and throttled so the glass never flickers.
 */
final class Tint {
    private static volatile int domain = 0;      // 0 = unknown
    private static int applied = 0;
    private static long lastApply;
    private static boolean started;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Tint() {}

    /** Current dominant backdrop colour (opaque RGB) or 0. */
    static int color() {
        return domain;
    }

    /** The backdrop colour with its saturation halved: a hint of the app, never a colour cast. */
    static int neutral() {
        int c = domain;
        if (c == 0) return 0xff808080;
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[1] *= 0.5f;
        return Color.HSVToColor(hsv);
    }


    static Boolean contrastDark() {
        return null; // label/glass flipping removed: keys adapt their lift instead (see keyLift)
    }

    private static int lastBucket = -1;

    /** 0 = dark backdrop, 1 = mid, 2 = bright, -1 unknown. */
    static int bucket() {
        float l = luminance();
        if (l < 0) return -1;
        return l < 0.22f ? 0 : l > 0.62f ? 2 : 1;
    }

    /**
     * Light lift on dark-glass keys: over black the keys must read as lighter keys (iOS-like),
     * over white they get denser/darker so white labels keep contrast.
     */
    static int keyLift() {
        switch (bucket()) {
            case 0: return 0x4a;
            case 2: return 0x14;
            case 1: return 0x30;
            default: return 0x34;
        }
    }


    /** 0..1 luminance of the backdrop, or -1 if unknown. */
    static float luminance() {
        int c = domain;
        if (c == 0) return -1f;
        return (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f;
    }

    /** Kept for callers: the listener lives on the glass root, so there is nothing to place. */
    static void place(View root, int slabTop) {}

    private static java.lang.ref.WeakReference<View> startedRoot;

    private static int rawLogged;

    /**
     * Honor's own recipe (ColorPickEffect): the colour-pick listener goes on the GLASS view itself
     * (the keyboard root, whose material has layerBackdrop), cross-layer, mode 0 = average value
     * 0..100 of what is behind it. (v0.37-0.40 used a transparent probe + domain mode: it returned
     * the same bogus #ffff9c over black and white apps.) No view is added, so moving the listener
     * to a recreated keyboard never triggers a layout.
     */
    static void start(final View rootView) {
        if (started && startedRoot != null && startedRoot.get() != rootView) {
            View cur = startedRoot.get();
            if (cur != null && cur.isAttachedToWindow() && cur.getWindowVisibility() == View.VISIBLE) return;
            if (!rootView.isShown()) return;
            try { if (cur != null) HnMaterialManager.removeColorPickListener(cur); } catch (Throwable ignored) {}
            started = false;
        }
        if (started || !HonorGlass.available() || !Prefs.b(rootView.getContext(), Prefs.ADAPT_COLOR)) return;
        startedRoot = new java.lang.ref.WeakReference<>(rootView);
        started = true;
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
                    final int lum = r.avgLuminance, dom = r.domainColor;
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            try {
                                if (rawLogged < 25) { rawLogged++; L.d("colour pick raw value=" + v + " lumi=" + lum + " domain=#" + Integer.toHexString(dom)); }
                                if (v < 0 || v > 100) return;            // Honor discards out-of-range samples too
                                int g = Math.round(v * 2.55f);
                                onColor(root, Color.rgb(g, g, g));
                            } catch (Throwable t) { L.e("tint", t); }
                        }
                    });
                }
            }, p);
            L.d("adaptive tint: colour pick listening (value mode, on glass root)");
        } catch (Throwable t) {
            L.d("adaptive tint unavailable: " + t);
        }
    }

    /** Labels: true = black letters (bright app behind), false = white, null = leave Gboard's own. */
    private static volatile Boolean blackLabels;

    static Boolean blackLabels() {
        return blackLabels;
    }

    private static void onColor(View root, int c) {
        // ease toward the new colour so scrolling content doesn't strobe the glass
        domain = domain == 0 ? c : mix(domain, c, 0.35f);
        // letters follow the app behind: black over bright, white over dark (hysteresis: no flicker)
        float lum = luminance();
        Boolean want = blackLabels == null ? Boolean.valueOf(lum > 0.58f)
                : blackLabels ? Boolean.valueOf(lum > 0.48f) : Boolean.valueOf(lum > 0.62f);
        if (!want.equals(blackLabels)) {
            blackLabels = want;
            L.d("labels -> " + (want ? "black" : "white") + " lum=" + String.format("%.2f", lum));
            Glass.recolor(root);
        }
        long now = SystemClock.uptimeMillis();
        if (distance(applied, domain) < 18 || now - lastApply < 350) return;
        if (applied == 0) L.d("adaptive tint first colour #" + Integer.toHexString(domain));
        applied = domain;
        lastApply = now;
        int b = bucket();
        if (b != lastBucket) {
            // keys get a different light lift for dark / mid / bright backdrops: restyle once
            lastBucket = b;
            L.d("backdrop luminance bucket " + b + " lum=" + String.format("%.2f", luminance()));
            Glass.contrastChanged(root);
        } else {
            Glass.refreshBody(root);
        }
    }

    static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    private static int distance(int a, int b) {
        if (a == 0 || b == 0) return 255;
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b)) + Math.abs(Color.blue(a) - Color.blue(b));
    }
}
