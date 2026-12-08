package com.liquidglass.kb;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * Emoji / GIF / sticker grids scroll between the category row at the top and the bar at the bottom
 * (ABC, tabs, delete). Gboard hid the overflow with those bars' solid fills, which the glass
 * replaced, so emojis showed through (and over) both bars while scrolling.
 *
 * Every vertically scrolling panel is clipped to the band between the two bars. The bars are found
 * on the keyboard's style pass ({@link #update}); the clip itself is re-checked before every frame
 * while the panel is open, so a grid page that appears mid-scroll (jumping to a category) is
 * clipped at once instead of at the next style pass.
 */
final class PanelClip {
    private PanelClip() {}

    private static final int TAG_CLIPPED = 0x6c6b0014;
    private static final int TAG_WATCH = 0x6c6b0051;
    private static final ArrayList<WeakReference<View>> clipped = new ArrayList<>();
    private static final java.util.HashSet<String> logged = new java.util.HashSet<>();
    private static int headBottom = -1, barTop = Integer.MAX_VALUE;

    /** Style pass: find the bars (panel showing) or drop every clip (letters back). */
    static void update(final ViewGroup root, List<View> keys, List<ViewGroup> tracks, boolean panel) {
        int bar = Integer.MAX_VALUE, head = -1;
        if (panel) {
            int h = root.getHeight();
            for (ViewGroup t : tracks) {
                if (!t.isShown() || t.getHeight() == 0) continue;
                int top = topIn(root, t);
                if (top > h * 0.55f) bar = Math.min(bar, top);                 // bottom tabs
                else {                                                           // the category row up top: its whole header strip
                    View strip = t.getParent() instanceof View ? (View) t.getParent() : t;
                    head = Math.max(head, topIn(root, strip) + strip.getHeight());
                }
            }
            for (View k : keys) {
                if (!k.isShown() || k.getHeight() == 0) continue;
                int top = topIn(root, k);
                if (top > h * 0.55f) bar = Math.min(bar, top);                  // bottom-row keys (ABC, delete)
            }
        }
        barTop = bar;
        headBottom = head;
        if (bar == Integer.MAX_VALUE) { release(); return; }
        apply(root);
        if (root.getTag(TAG_WATCH) == null) {
            root.setTag(TAG_WATCH, Boolean.TRUE);
            root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    try { if (barTop != Integer.MAX_VALUE && root.isShown()) apply(root); } catch (Throwable t) { L.e("panel clip", t); }
                    return true;
                }
            });
        }
    }

    /** Glass turned off: every clip goes and the per-frame check stops acting. */
    static void off() {
        barTop = Integer.MAX_VALUE;
        headBottom = -1;
        release();
    }

    private static void release() {
        for (int i = clipped.size() - 1; i >= 0; i--) {
            View v = clipped.get(i).get();
            if (v != null) { v.setClipBounds(null); v.setTag(TAG_CLIPPED, null); }
            clipped.remove(i);
        }
    }

    private static void apply(ViewGroup root) {
        for (int i = clipped.size() - 1; i >= 0; i--) {
            View v = clipped.get(i).get();
            if (v == null || !v.isAttachedToWindow()) {
                if (v != null) { v.setClipBounds(null); v.setTag(TAG_CLIPPED, null); }
                clipped.remove(i);
            }
        }
        scrollers(root, root);
    }

    private static void scrollers(ViewGroup g, ViewGroup root) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE || v.getHeight() == 0) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) continue;
            if (v instanceof ViewGroup && v.getWidth() >= root.getWidth() * 0.6f
                    && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                int top = topIn(root, v), bottom = top + v.getHeight();
                int from = headBottom > top ? headBottom - top : 0;              // under the category row
                int to = barTop < bottom ? barTop - top : v.getHeight();         // above the bottom bar
                // clip only a grid that actually sits between the bars (never one up in the header)
                if (to > from && top < barTop && bottom > Math.max(headBottom, 0)) {
                    Rect want = new Rect(0, from, v.getWidth(), to);
                    if (!want.equals(v.getClipBounds())) v.setClipBounds(want);
                    if (v.getTag(TAG_CLIPPED) == null) {
                        v.setTag(TAG_CLIPPED, Boolean.TRUE);
                        clipped.add(new WeakReference<>(v));
                        if (logged.size() < 8 && logged.add(v.getClass().getName()))
                            L.d("panel clip " + v.getClass().getSimpleName() + " top=" + top + " bottom=" + bottom + " head=" + headBottom + " bar=" + barTop);
                    }
                } else if (v.getTag(TAG_CLIPPED) != null && v.getClipBounds() != null) {
                    v.setClipBounds(null);
                }
                continue;  // the scroller clips its own children
            }
            if (v instanceof ViewGroup) scrollers((ViewGroup) v, root);
        }
    }

    private static int topIn(ViewGroup root, View v) {
        Rect r = new Rect();
        v.getDrawingRect(r);
        root.offsetDescendantRectToMyCoords(v, r);
        return r.top;
    }
}
