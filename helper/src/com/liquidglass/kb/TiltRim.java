package com.liquidglass.kb;

import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Universal glass: the slab's rim (and the nav strip's, continuing it) is an edge light that
 * comes from the caps' fixed light, like Honor's directional edge light. Brightest on the side facing the
 * light (the same light the key caps use), fading to a quiet edge on the far side. The gradient is
 * laid out in SCREEN space over the slab, so the slab and the strip, two separate drawables, read
 * as one continuous rim. While AI / Rambler is active the rim takes the AI colour instead.
 */
final class TiltRim {
    /** The keyboard slab, screen coordinates (set by the body; the strip follows it). */
    private static final Rect slabScreen = new Rect();
    private static final ArrayList<WeakReference<Drawable>> lit = new ArrayList<>();

    private float keyX = Float.NaN, keyY, keyEdge;
    private final int[] hostAt = new int[2];
    private int keyOx, keyOy, keyL, keyT, keyR, keyB;
    private boolean keyDark;

    private static final int[] slabAt = new int[2];   // UI thread only: draw-time scratch, no allocation per frame

    static void slab(View host, android.graphics.RectF slab) {
        int[] p = slabAt;
        host.getLocationOnScreen(p);
        slabScreen.set(Math.round(slab.left) + p[0], Math.round(slab.top) + p[1], Math.round(slab.right) + p[0], Math.round(slab.bottom) + p[1]);
    }

    static Rect slabOnScreen() { return slabScreen; }

    /** Redrawn when the finger light or the AI colour changes. */
    static void register(Drawable d) {
        for (int i = lit.size() - 1; i >= 0; i--) {
            Drawable x = lit.get(i).get();
            if (x == d) return;
            if (x == null) lit.remove(i);
        }
        lit.add(new WeakReference<>(d));
    }

    static void redraw() {
        for (WeakReference<Drawable> w : lit) {
            Drawable d = w.get();
            if (d != null) d.invalidateSelf();
        }
    }

    /**
     * Sets {@code rim}'s colour / shader for this frame. {@code host} is the view the drawable
     * draws in; {@code fallback} its own bounds (used before the slab is known).
     * @return the stroke width to use (the AI glow is thicker)
     */
    float shade(Paint rim, View host, Rect fallback, boolean dark, float edgeK, float dp) {
        int ai = HonorGlass.aiEdgeColor;
        if (ai != 0) {
            rim.setShader(null);
            rim.setColor(ai);
            keyX = Float.NaN;                                 // rebuild the light when AI ends
            return Math.max(2f, HonorGlass.aiEdgeThickness) * dp * 0.55f;
        }
        int[] p = hostAt;
        host.getLocationOnScreen(p);
        Rect s = slabScreen.isEmpty() ? null : slabScreen;
        int l = s != null ? s.left : fallback.left + p[0], t = s != null ? s.top : fallback.top + p[1];
        int r = s != null ? s.right : fallback.right + p[0], b = s != null ? s.bottom : fallback.bottom + p[1];
        float lx = Universal.lightX, ly = Universal.lightY;
        if (rim.getShader() == null || lx != keyX || ly != keyY || edgeK != keyEdge || dark != keyDark
                || p[0] != keyOx || p[1] != keyOy || l != keyL || t != keyT || r != keyR || b != keyB) {
            keyX = lx; keyY = ly; keyEdge = edgeK; keyDark = dark; keyOx = p[0]; keyOy = p[1];
            keyL = l; keyT = t; keyR = r; keyB = b;
            // the lit side faces the light (the key shader's convention: lit normal = -light)
            float len = (float) Math.max(1e-3, Math.hypot(lx, ly));
            float nx = lx / len, ny = ly / len;
            float cx = (l + r) / 2f - p[0], cy = (t + b) / 2f - p[1];
            float hw = (r - l) / 2f, hh = (b - t) / 2f;
            float x0 = cx - nx * hw, y0 = cy - ny * hh, x1 = cx + nx * hw, y1 = cy + ny * hh;
            int bright = scale(dark ? 0x70ffffff : 0xe6ffffff, edgeK);
            int mid = scale(dark ? 0x30ffffff : 0x80ffffff, edgeK);
            int far = scale(dark ? 0x14ffffff : 0x40ffffff, edgeK);
            rim.setColor(Color.WHITE);
            rim.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{bright, mid, far},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        }
        return 1.2f * dp;
    }

    private static int scale(int color, float k) {
        int a = Math.min(255, Math.round((color >>> 24) * k));
        return (color & 0xffffff) | (a << 24);
    }
}
