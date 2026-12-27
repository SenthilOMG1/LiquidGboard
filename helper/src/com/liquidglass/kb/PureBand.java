package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

/**
 * Pure mode, Universal look: one strip of the keys' glass behind the whole suggestion bar. Words without pills
 * were white on whatever the app shows, so over a white app they were gone. One piece, never a pill per word.
 */
final class PureBand extends View {
    private static WeakReference<PureBand> ref;

    private final float dp;
    private final GlassCaps.KeyDrawable glass;
    private final RectF shape = new RectF();

    private PureBand(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        glass = GlassCaps.KeyDrawable.pill(this, Glass.dark(c), dp, shape);
        setTranslationZ(-1f);                                // added last, drawn first: under Gboard's words
        setOutlineProvider(null);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Drawn glass is on, so bare text and icons need a pane. */
    static boolean wanted(Context c) {
        return !HonorGlass.available() && Prefs.b(c, Prefs.GLASS_ON) && Prefs.b(c, Prefs.KEY_GLASS);
    }

    /** Before every frame. {@code strip}: Gboard's bar, null when there is none. */
    static void sync(ViewGroup strip, boolean open) {
        PureBand v = ref != null ? ref.get() : null;
        boolean want = strip != null && wanted(strip.getContext());
        if (v != null && (!want || v.getParent() != strip)) {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
            ref = null;
            v = null;
        }
        if (!want) return;
        if (v == null) {
            if (!open) return;
            v = new PureBand(strip.getContext());
            strip.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref = new WeakReference<>(v);
        }
        int see = open ? VISIBLE : INVISIBLE;
        if (v.getVisibility() != see) v.setVisibility(see);
        v.glass.refreshTuning();
        if (v.generation != Glass.generation) { v.generation = Glass.generation; v.invalidate(); }
    }

    private int generation = -1;

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float tall = Math.max(0f, Math.min(h - 12 * dp, 40 * dp)), cy = h / 2f + GlassStyle.headerDrop(dp);
        shape.set(4 * dp, cy - tall / 2f, w - 4 * dp, cy + tall / 2f);
        glass.setPill(new RectF(shape));
        glass.setBounds(0, 0, w, h);
    }

    @Override protected void onDraw(Canvas c) { glass.draw(c); }
}
