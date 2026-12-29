package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.lang.ref.WeakReference;

/**
 * Pure mode, part 6: a floating keyboard carries its emoji and voice buttons itself, in the free right
 * half of Gboard's drag bar. Android's two buttons stay at the bottom of the screen, far from the keys,
 * so {@link NavKeys} hides them for as long as these show.
 */
final class PureFloat {
    private PureFloat() {}

    private static final float SLOT = 48f, EDGE = 8f, HANDLE = 32f;      // dp; HANDLE: half of what the drag handle keeps free

    private static WeakReference<FrameLayout> barRef;
    private static final View[] buttons = new View[2];

    /** The floating keyboard on screen has its own buttons. */
    static boolean showing() {
        FrameLayout bar = barRef != null ? barRef.get() : null;
        return bar != null && Floating.active() && bar.isShown() && buttons[0] != null && buttons[0].getParent() == bar;
    }

    /** Before every frame of a keyboard root. */
    static void sync(View root) {
        if (Floating.owner() != root) {
            if (!Floating.active() && barRef != null) remove();
            return;
        }
        Context c = root.getContext();
        if (!PurePrefs.on(c) || !GboardEvents.available(c)) { if (barRef != null) remove(); return; }
        FrameLayout bar = barRef != null ? barRef.get() : null;
        if (bar == null || !bar.isShown() || bar.getRootView() != root.getRootView()) {
            bar = find(root);
            if (bar == null) { if (barRef != null) remove(); return; }   // this Gboard has no such bar: Android's buttons stay
            remove();
            barRef = new WeakReference<>(bar);
            L.d("pure mode: buttons in the floating bar " + bar.getWidth() + "x" + bar.getHeight());
        }
        float dp = c.getResources().getDisplayMetrics().density;
        int slot = (int) Math.min(SLOT * dp, (bar.getWidth() / 2f - (HANDLE + EDGE) * dp) / 2f);
        place(bar, 0, NavKeys.left(c), slot, (int) (EDGE * dp) + slot);
        place(bar, 1, NavIcon.MIC, slot, (int) (EDGE * dp));
        NavKeys.floated();
    }

    private static void place(FrameLayout bar, int i, int kind, int width, int fromRight) {
        View v = buttons[i];
        if (v == null || v.getParent() != bar) {
            v = new View(bar.getContext());
            bar.addView(v, new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT));
            buttons[i] = v;
        }
        if (NavKeys.kind(v) != kind) NavKeys.wire(v, kind, true);
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (p.width != width || p.rightMargin != fromRight) {
            p.width = width;
            p.rightMargin = fromRight;
            v.setLayoutParams(p);
        }
        float level = level(bar);
        if (v.getTranslationY() != level) v.setTranslationY(level);
        NavKeys.tint(v);
    }

    /** How far Gboard's own hide arrow sits from the bar's middle: ours stand on the same line. */
    private static float level(FrameLayout bar) {
        View arrow = image(bar);
        if (arrow == null) return 0f;
        Rect r = new Rect(0, 0, arrow.getWidth(), arrow.getHeight());
        bar.offsetDescendantRectToMyCoords(arrow, r);
        float off = r.exactCenterY() - (bar.getPaddingTop() + bar.getHeight() - bar.getPaddingBottom()) / 2f;
        return Math.abs(off) < bar.getHeight() / 3f ? off : 0f;
    }

    private static View image(View v) {
        if (v.getVisibility() != View.VISIBLE || v == buttons[0] || v == buttons[1]) return null;
        if (v instanceof ImageView && v.getHeight() > 0) return v;
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View f = image(g.getChildAt(i));
            if (f != null) return f;
        }
        return null;
    }

    private static void remove() {
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i] != null && buttons[i].getParent() instanceof ViewGroup) ((ViewGroup) buttons[i].getParent()).removeView(buttons[i]);
            buttons[i] = null;
        }
        barRef = null;
    }

    /** The column of key rows inside the floating frame. */
    private static View keys(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v.getClass().getName().endsWith(".KeyboardHolder")) return v.getHeight() > 0 ? v : null;
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View k = keys(g.getChildAt(i));
            if (k != null) return k;
        }
        return null;
    }

    /** The drag bar: the frame right below the keys. Found by place, its id has another number in every Gboard. */
    private static FrameLayout find(View root) {
        View base = root instanceof ViewGroup ? Floating.holder((ViewGroup) root) : null;
        View holder = base != null ? keys(base) : null;
        if (holder == null || !(holder.getParent() instanceof ViewGroup)) return null;
        ViewGroup column = (ViewGroup) holder.getParent();
        for (int i = column.indexOfChild(holder) + 1; i < column.getChildCount(); i++) {
            View v = column.getChildAt(i);
            if (v instanceof FrameLayout && v.isShown() && v.getHeight() > 0 && v.getTop() >= holder.getBottom() - 1
                    && v.getWidth() > holder.getWidth() / 2) return (FrameLayout) v;
        }
        return null;
    }
}
