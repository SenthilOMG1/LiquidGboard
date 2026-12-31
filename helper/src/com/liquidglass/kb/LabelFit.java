package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * A key's label stays on its glass. Gboard shrinks a label to its own box, which is as wide as the whole key; our glass
 * is narrower, so with a large system font "?123" and "ABC" ran over both of its edges. Such a label is drawn a little
 * smaller, in the middle of the glass. One that fits is never touched.
 */
final class LabelFit {
    private LabelFit() {}

    private static final int TAG = 0x6c6b0099;               // on a label: its {size, pivot x, pivot y} at rest, and the size it had
    private static final float SIDE = 2.5f, SIDE_ONE = 1.5f; // dp left free at each side: of a word, of a single sign
    private static final float LEAST = 0.5f;

    /**
     * @param most the size this label may have at most (1: its own)
     * @param line the height it keeps while it shrinks, in the key's px; NaN: its own middle
     * @return false when the label is not laid out yet
     */
    static boolean fit(ViewGroup key, TextView label, RectF cap, float dp, float most, float line) {
        CharSequence s = label.getText();
        if (s == null || s.length() == 0) { forget(label); return true; }
        if (label.getWidth() == 0) return false;
        float room = cap.width() - 2 * dp * (Character.codePointCount(s, 0, s.length()) == 1 ? SIDE_ONE : SIDE);
        boolean wide = Math.min(label.getWidth(), label.getPaint().measureText(s, 0, s.length())) > room;
        if (room <= 0 || !wide && most >= 1f) { forget(label); return true; }
        RectF ink = GlassGeometry.renderedInk(key, label);
        if (ink == null) return false;
        float size = Math.max(LEAST, Math.min(most, room / ink.width()));
        if (size >= 0.995f) { forget(label); return true; }
        Rect at = new Rect();
        label.getDrawingRect(at);
        key.offsetDescendantRectToMyCoords(label, at);
        // the point that stays put, chosen so that the middle of the text lands in the middle of the glass
        float middle = ink.centerX(), px = middle + (cap.centerX() - middle) / (1f - size);
        float py = Float.isNaN(line) ? ink.centerY() : line;
        put(label, size, px - at.left, py - at.top);
        return true;
    }

    /** From now on this label lies at {@code size}, scaled about the point {@code px} {@code py} (its own px). */
    static void put(View label, float size, float px, float py) { put(label, size, px, py, 1f); }

    private static void put(View label, float size, float px, float py, float own) {
        float[] now = {size, px, py, own};
        Object o = label.getTag(TAG);
        // (Gboard sets an icon's size anew whenever it measures it)
        if (o instanceof float[] && java.util.Arrays.equals((float[]) o, now) && (!(label instanceof ImageView) || label.getScaleX() == size)) return;
        label.setTag(TAG, now);
        rest(label);
    }

    /** The size Gboard gave an icon. With a large system font it draws its icons larger too. */
    static float own(View icon) {
        Object o = icon.getTag(TAG);
        return o instanceof float[] && ((float[]) o)[0] == icon.getScaleX() ? ((float[]) o)[3] : icon.getScaleX();
    }

    /** An icon {@code size} times as large as Gboard drew it, about the point {@code fx} {@code fy} (its own px). */
    static void fit(View icon, float size, float fx, float fy) {
        float own = own(icon);
        float[] to = both(own, icon.getWidth() / 2f, icon.getHeight() / 2f, size, fx, fy);
        put(icon, to[0], to[1], to[2], own);
    }

    /** Back to the label's own size, if it was ever changed. */
    static void forget(View label) {
        Object o = label.getTag(TAG);
        if (!(o instanceof float[])) return;
        float own = label instanceof ImageView ? own(label) : 1f;
        label.setTag(TAG, null);
        label.resetPivot();
        label.setScaleX(own);
        label.setScaleY(own);
    }

    /** The size a label has while nothing presses its key. */
    static float size(View label) {
        Object o = label.getTag(TAG);
        return o instanceof float[] ? ((float[]) o)[0] : 1f;
    }

    /** The label as it lies at rest. */
    static void rest(View label) {
        Object o = label.getTag(TAG);
        float[] a = o instanceof float[] ? (float[]) o : null;
        if (a == null) label.resetPivot();
        else { label.setPivotX(a[1]); label.setPivotY(a[2]); }
        float s = a == null ? 1f : a[0];
        label.setScaleX(s);
        label.setScaleY(s);
    }

    /** The label {@code grow} times larger than at rest, pushed away from the point {@code fx} {@code fy} (its own px). */
    static void grow(View label, float grow, float fx, float fy) {
        Object o = label.getTag(TAG);
        float[] a = o instanceof float[] ? (float[]) o : null;
        float[] to = a == null ? new float[]{grow, fx, fy} : both(a[0], a[1], a[2], grow, fx, fy);
        label.setPivotX(to[1]);
        label.setPivotY(to[2]);
        label.setScaleX(to[0]);
        label.setScaleY(to[0]);
    }

    /** First {@code a} times about one point, then {@code b} times about another: together one scaling about a third. */
    private static float[] both(float a, float ax, float ay, float b, float bx, float by) {
        float s = a * b, d = 1f - s;
        if (Math.abs(d) < 0.002f) { d = d < 0 ? -0.002f : 0.002f; s = 1f - d; }
        return new float[]{s, (bx * (1f - b) + b * ax * (1f - a)) / d, (by * (1f - b) + b * ay * (1f - a)) / d};
    }
}
