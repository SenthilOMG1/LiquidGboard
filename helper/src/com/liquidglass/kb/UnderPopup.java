package com.liquidglass.kb;

import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Words and letters lying under a key preview or an accent picker step aside while it covers them.
 * A popup is glass: it blurs the app, but the keyboard's own text (a suggestion, the
 * number row) stayed sharp behind it and read straight through the letter you were typing.
 */
final class UnderPopup {
    private UnderPopup() {}

    private static final class Cover {
        final RectF box = new RectF();
        final ArrayList<WeakReference<View>> views = new ArrayList<>();
    }

    private static final WeakHashMap<View, Cover> covers = new WeakHashMap<>();

    /** Before each frame of the popup. {@code box}: its visible bubble, in screen pixels. */
    static void cover(View popup, RectF box) {
        View root = Haptics.touchRoot();
        if (root == null || box.isEmpty()) return;
        Cover c = covers.get(popup);
        if (c == null) covers.put(popup, c = new Cover());
        if (!c.box.isEmpty() && near(c.box, box)) return;
        ArrayList<WeakReference<View>> old = new ArrayList<>(c.views);
        c.views.clear();
        c.box.set(box);
        collect(root, popup, box, c.views, new int[2]);
        for (WeakReference<View> r : old) release(r.get());
        for (WeakReference<View> r : c.views) if (r.get() != null) r.get().setTransitionAlpha(0f);
    }

    static void clear(View popup) {
        Cover c = covers.remove(popup);
        if (c != null) for (WeakReference<View> r : c.views) release(r.get());
    }

    /** Shown again, unless another finger's popup lies over it too. */
    private static void release(View v) {
        if (v == null) return;
        for (Map.Entry<View, Cover> e : covers.entrySet())
            for (WeakReference<View> r : e.getValue().views) if (r.get() == v) return;
        v.setTransitionAlpha(1f);
    }

    private static boolean near(RectF a, RectF b) {
        return Math.abs(a.left - b.left) < 2f && Math.abs(a.top - b.top) < 2f
                && Math.abs(a.right - b.right) < 2f && Math.abs(a.bottom - b.bottom) < 2f;
    }

    private static void collect(View v, View popup, RectF box, ArrayList<WeakReference<View>> out, int[] at) {
        if (v == popup || v.getVisibility() != View.VISIBLE) return;   // some Gboards draw the popup in the keyboard's own window
        boolean leaf = v instanceof TextView || v instanceof ImageView;
        if (!leaf && v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), popup, box, out, at);
            return;
        }
        if (!leaf || v.getWidth() == 0 || v.getHeight() == 0) return;
        v.getLocationOnScreen(at);
        float w = v.getWidth(), h = v.getHeight();
        float over = Math.max(0f, Math.min(box.right, at[0] + w) - Math.max(box.left, at[0]))
                * Math.max(0f, Math.min(box.bottom, at[1] + h) - Math.max(box.top, at[1]));
        // its middle is covered, or a good part of it: a letter merely brushed by the edge stays
        if (box.contains(at[0] + w / 2f, at[1] + h / 2f) || over > 0.35f * w * h) out.add(new WeakReference<>(v));
    }
}
