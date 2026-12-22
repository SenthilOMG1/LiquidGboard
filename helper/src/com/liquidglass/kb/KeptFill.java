package com.liquidglass.kb;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableContainer;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

/**
 * Text on a fill the glass did not replace: Gboard's own notices ("This app does not support images
 * here") sit on their own solid pill. Our label colour is chosen for the glass, so on a white notice in
 * dark mode it was white on white. Such text keeps Gboard's colour.
 */
final class KeptFill {
    private KeptFill() {}

    private static final int SOLID = 0xb0;            // see-through fills show the glass: our colour is right there
    private static final float MIN_DIFFERENCE = 0.4f;

    /** This view paints its own solid fill, and {@code label} would be hard to read on it. */
    static boolean clashes(View v, int label) {
        Drawable bg = v.getBackground();
        if (bg == null || label == 0 || bg instanceof GlassCaps.KeyDrawable || bg instanceof GlassCaps.Probe) return false;
        int fill = color(bg, 0);
        return Color.alpha(fill) >= SOLID && Math.abs(Color.luminance(fill) - Color.luminance(label)) < MIN_DIFFERENCE;
    }

    /** The topmost plain colour a drawable paints, or 0 (none, or not something we can read). */
    private static int color(Drawable d, int depth) {
        if (d == null || depth > 6 || d.getAlpha() == 0) return 0;
        if (d instanceof ColorDrawable) return ((ColorDrawable) d).getColor();
        if (d instanceof GradientDrawable) {
            android.content.res.ColorStateList c = ((GradientDrawable) d).getColor();
            return c != null ? c.getColorForState(d.getState(), c.getDefaultColor()) : 0;
        }
        if (d instanceof DrawableWrapper) return color(((DrawableWrapper) d).getDrawable(), depth + 1);
        if (d instanceof LayerDrawable) {
            LayerDrawable l = (LayerDrawable) d;
            for (int i = l.getNumberOfLayers() - 1; i >= 0; i--) {
                if (l.getId(i) == android.R.id.mask) continue;      // a ripple's mask is never drawn
                int c = color(l.getDrawable(i), depth + 1);
                if (Color.alpha(c) >= SOLID) return c;
            }
            return 0;
        }
        if (d instanceof DrawableContainer) return d.getCurrent() != d ? color(d.getCurrent(), depth + 1) : 0;
        return 0;
    }
}
