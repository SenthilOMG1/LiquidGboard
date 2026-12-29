package com.liquidglass.kb;

import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

/**
 * Universal look: the letter of a pressed key seen through its drop of glass, larger and pushed away from the finger.
 * Only the label is scaled. It used to be a shader over the whole key: that made the key an off-screen picture, cut
 * at its own box, and back again on every press, which some phones showed as a flicker.
 */
final class Magnify {
    private Magnify() {}

    private static final int TAG = 0x6c6b0097;               // on a key: its label while it is enlarged
    private static final float GROW = 0.17f;

    /** {@code strength} 0..1, {@code x} {@code y}: the finger in the key's own px, on the key or beyond it. */
    static void set(View key, float strength, float x, float y) {
        if (HonorGlass.available()) return;
        Object o = key.getTag(TAG);
        View label = o instanceof View ? (View) o : null;
        if (strength < 0.02f) {
            if (label == null) return;
            key.setTag(TAG, null);
            label.setScaleX(1f);
            label.setScaleY(1f);
            label.resetPivot();
            return;
        }
        if (label == null) {
            label = GlassLabels.mainText(key);
            if (label == null) label = icon(key);
            if (label == null || label == key || label.getScaleX() != 1f) return;      // scaled by somebody else: not ours
            key.setTag(TAG, label);
        }
        // measured from the middle of the glass and never far from it: at its edge the letter was pushed out of the glass
        Object c = key.getTag(GlassStyle.TAG_CAP);
        RectF cap = c instanceof RectF ? (RectF) c : new RectF(0, 0, key.getWidth(), key.getHeight());
        float px = near(x, cap.centerX(), cap.width()), py = near(y, cap.centerY(), cap.height());
        for (View v = label; v != key && v.getParent() instanceof View; v = (View) v.getParent()) { px -= v.getLeft(); py -= v.getTop(); }
        label.setPivotX(px);
        label.setPivotY(py);
        float s = 1f + GROW * Math.min(1f, strength) * Math.min(1.6f, GlassTune.refraction(key.getContext()));
        label.setScaleX(s);
        label.setScaleY(s);
    }

    private static float near(float finger, float middle, float size) {
        return middle + Math.max(-size / 4f, Math.min(size / 4f, finger - middle));
    }

    private static View icon(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof ImageView) return ((ImageView) v).getDrawable() != null ? v : null;
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View f = icon(g.getChildAt(i));
            if (f != null) return f;
        }
        return null;
    }
}
