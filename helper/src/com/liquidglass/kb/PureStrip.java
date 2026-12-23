package com.liquidglass.kb;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Pure mode, part 5: the strip above the keys folds away while it has nothing to show and comes back
 * for word suggestions, a clipboard chip, the toolbar menu or any other panel's own header.
 *
 * Folding is a negative bottom margin: Gboard's strip keeps its full size and keeps working (it fills
 * itself with suggestions as always), the keyboard is just shorter by its height. The keys don't move,
 * they hang from the bottom of the screen; folding waits until no finger is on them.
 */
final class PureStrip {
    private PureStrip() {}

    /** Between two words Gboard empties the strip for a moment: it must not pump up and down. */
    private static final long EMPTY_MS = 900;

    private static WeakReference<View> strip;
    private static boolean folded, moved;
    private static long emptySince, openUntil;
    private static String lastState;

    static boolean folded() { return folded; }

    static boolean holds(View key) {
        View s = strip != null ? strip.get() : null;
        return s != null && holder(key) == s;
    }

    /** The keyboard's height changed because of us: the glass follows in the same frame. */
    static boolean takeMoved() {
        boolean m = moved;
        moved = false;
        return m;
    }

    /** Unfolds for a moment so Gboard's own menu button can be pressed. */
    static void open(long ms) { openUntil = SystemClock.uptimeMillis() + ms; }

    /** Before every frame. {@code menu}: the toolbar's menu button, null when this strip is another panel's header. */
    static void sync(View root, View menu, boolean idle) {
        View s = menu != null ? holder(menu) : null;
        View last = strip != null ? strip.get() : null;
        if (last != null && last != s) { fold(last, false); last.setTransitionAlpha(1f); last = null; }
        if (s == null) { strip = null; folded = false; emptySince = 0; return; }
        long now = SystemClock.uptimeMillis();
        boolean fresh = last == null;
        strip = new WeakReference<>(s);
        boolean empty = idle && now > openUntil && !hasContent(s);
        String state = "strip " + (idle ? "idle" : "menu") + (empty ? " empty" : " filled") + (folded ? " folded" : " open") + " h=" + s.getHeight() + " vis=" + s.getVisibility();
        if (!state.equals(lastState)) { lastState = state; L.d("pure mode: " + state); }
        if (!empty) {
            emptySince = 0;
            fold(s, false);
        } else if (!folded) {
            if (emptySince == 0) emptySince = now;
            if (fresh) fold(s, true);
            else if (now - emptySince >= EMPTY_MS && !Haptics.fingerDown()) fold(s, true);
            else root.postInvalidateDelayed(EMPTY_MS / 3);           // look again even if nothing else draws
        } else {
            fold(s, true);                                           // Gboard may have set its own margins again
        }
        // shown only once it has its room back: until then it lies under the top row of keys
        float a = folded || s.isLayoutRequested() ? 0f : 1f;
        if (s.getTransitionAlpha() != a) s.setTransitionAlpha(a);
    }

    private static View holder(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent())
            if (p.getClass().getName().endsWith("KeyboardViewHolder")) return (View) p;
        return null;
    }

    private static void fold(View s, boolean on) {
        folded = on;
        if (!(s.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) { folded = false; return; }
        ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) s.getLayoutParams();
        int margin = on ? -s.getHeight() : 0;
        if (p.bottomMargin == margin) return;
        p.bottomMargin = margin;
        s.setLayoutParams(p);
        moved = true;
    }

    /** Something to read or press, apart from the toolbar buttons Pure mode hides. */
    private static boolean hasContent(View v) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || PureHeader.isPart(v)) return false;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            return v.getWidth() > 0 && t != null && t.toString().trim().length() > 0;
        }
        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            return d != null && !(d instanceof ColorDrawable) && v.getWidth() > 0 && v.getHeight() > 0;
        }
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) if (hasContent(g.getChildAt(i))) return true;
        return false;
    }
}
