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
        FrameWatch.install(root, TAG_WATCH, "panel clip", () -> {
            if (barTop != Integer.MAX_VALUE && root.isShown()) apply(root);
        });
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
            if (v != null) restore(v);
            clipped.remove(i);
        }
    }

    /** Our clip off, Gboard's own clip (if it had one) back. */
    private static void restore(View v) {
        Object o = v.getTag(TAG_CLIPPED);
        if (o instanceof Object[]) v.setClipBounds((Rect) ((Object[]) o)[0]);
        v.setTag(TAG_CLIPPED, null);
    }

    private static boolean inside(View v, View root) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) if (p == root) return true;
        return false;
    }

    private static final ArrayList<View> seen = new ArrayList<>();   // grids clipped in this pass

    private static void apply(ViewGroup root) {
        seen.clear();
        scrollers(root, root);
        // a grid we clipped that no longer qualifies (detached, stopped scrolling, moved out from between the
        // bars) gets its own clip back: before, a grid whose content came to fit kept cutting off its top.
        // Only views inside this root: a popup's pass must not undo the keyboard's clips.
        for (int i = clipped.size() - 1; i >= 0; i--) {
            View v = clipped.get(i).get();
            if (v == null) { clipped.remove(i); continue; }
            if (!v.isAttachedToWindow() || (inside(v, root) && !seen.contains(v))) { restore(v); clipped.remove(i); }
        }
        seen.clear();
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
                    if (v.getTag(TAG_CLIPPED) == null) {
                        v.setTag(TAG_CLIPPED, new Object[]{v.getClipBounds()});   // Gboard's own clip (usually none), put back later
                        if (!want.equals(v.getClipBounds())) v.setClipBounds(want);
                        clipped.add(new WeakReference<>(v));
                        if (logged.size() < 8 && logged.add(v.getClass().getName()))
                            L.d("panel clip " + v.getClass().getSimpleName() + " top=" + top + " bottom=" + bottom + " head=" + headBottom + " bar=" + barTop);
                    }
                    else if (!want.equals(v.getClipBounds())) v.setClipBounds(want);
                    seen.add(v);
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
