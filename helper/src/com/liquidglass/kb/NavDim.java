package com.liquidglass.kb;

import android.animation.ValueAnimator;
import android.graphics.drawable.ColorDrawable;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * The long-press dim on the strip behind the navigation buttons (the hide-keyboard chevron).
 *
 * That strip is its own piece of Honor glass, drawn in its own layer: the keyboard's shade view
 * never darkened it, so the keyboard dimmed and the strip under it stayed light. The strip gets the
 * same black as its own foreground (a view's foreground draws over its glass, like a key's label),
 * fading in and out with the keyboard's shade.
 */
final class NavDim {
    private NavDim() {}

    private static WeakReference<View> ref;
    private static ColorDrawable fill;
    private static android.graphics.drawable.Drawable original;   // the strip's own foreground, put back after
    private static ValueAnimator anim;
    private static int level;   // 0..255 as passed to setAlpha (getAlpha() returns it already scaled by the colour's alpha)

    static void on(View nav, int color, long ms) {
        View cur = ref != null ? ref.get() : null;
        if (cur != nav) clearNow();
        if (fill == null || nav.getForeground() != fill) {
            original = nav.getForeground();
            fill = new ColorDrawable(color);
            fill.setAlpha(0);
            level = 0;
            nav.setForeground(fill);
        }
        ref = new WeakReference<>(nav);
        fade(255, ms, false);
    }

    static void off(long ms) {
        if (fill == null) return;
        fade(0, ms, true);
    }

    private static void fade(int to, long ms, final boolean removeAtEnd) {
        if (anim != null) anim.cancel();
        final ColorDrawable d = fill;
        if (d == null) return;
        anim = ValueAnimator.ofInt(level, to);
        anim.setDuration(ms);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                level = (Integer) a.getAnimatedValue();
                d.setAlpha(level);
                View v = ref != null ? ref.get() : null;
                if (v != null) v.invalidate();
            }
        });
        if (removeAtEnd) anim.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) { if (!cancelled && fill == d) clearNow(); }
        });
        anim.start();
    }

    private static void clearNow() {
        View v = ref != null ? ref.get() : null;
        if (v != null && fill != null && v.getForeground() == fill) v.setForeground(original);
        fill = null;
        original = null;
        ref = null;
    }
}
