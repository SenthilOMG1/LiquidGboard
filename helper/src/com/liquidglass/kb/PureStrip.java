package com.liquidglass.kb;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Pure mode, part 5: the strip above the keys is there in text boxes for writing and folded away in the
 * others ({@link PureField}). It never comes or goes because of what is in it: that made the whole keyboard
 * jump while typing. The toolbar menu and other panels' headers always get it.
 *
 * Folding is a negative bottom margin: Gboard's strip keeps its full size and keeps working, the keyboard
 * is just shorter. The keys don't move, they hang from the bottom of the screen; a small gap stays above them.
 */
final class PureStrip {
    private PureStrip() {}

    private static final float GAP = 10f, GAP_LANDSCAPE = 5f;                // dp above the top row while folded
    private static final long TYPING_MS = 1500;

    private static WeakReference<View> strip;
    private static boolean folded, moved, offered;
    private static long openUntil, touchedAt;
    private static EditorInfo box;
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

    /** A finger landed on the keyboard: from now on nothing may change its height in this text box. */
    static void touched() { touchedAt = SystemClock.uptimeMillis(); }

    /** While folded, the top of Gboard's strip shows through the gap: nobody sees it, so nobody may press it. */
    static boolean inGap(View root, float y) {
        View s = strip != null ? strip.get() : null;
        if (!folded || s == null) return false;
        int[] r = new int[2], p = new int[2];
        root.getLocationInWindow(r);
        s.getLocationInWindow(p);
        float in = y + r[1] - p[1];
        return in >= 0 && in < gap(s);
    }

    /** Before every frame. {@code menu}: the toolbar's menu button, null when this strip is another panel's header. */
    static void sync(View root, View menu, boolean idle) {
        View s = menu != null ? holder(menu) : null;
        View last = strip != null ? strip.get() : null;
        boolean was = folded;
        if (last != null && last != s) { fold(last, false); last.setTransitionAlpha(1f); last = null; }
        if (s == null) { strip = null; folded = false; PureIdle.sync(null, false, false, false); PureLines.sync(null, false, false); return; }
        long now = SystemClock.uptimeMillis();
        boolean fresh = last == null;
        strip = new WeakReference<>(s);
        Context c = root.getContext();
        boolean bar = PureField.wantsBar(c);
        offer(root, s, now, bar);
        boolean close = idle && now > openUntil && !bar && !offered;
        String state = "strip " + (idle ? "idle" : "menu") + (bar ? " bar" : offered ? " offer" : " no bar") + (close ? " folded" : " open") + " h=" + s.getHeight();
        if (!state.equals(lastState)) { lastState = state; L.d("pure mode: " + state); }
        // not under a finger, except for our own hold on ?123: that one has let go of its key already
        if (fresh || close == folded || now < openUntil || !Haptics.fingerDown()) fold(s, close);   // again even if unchanged: Gboard may have set its own margins
        else root.postInvalidateDelayed(100);
        // shown only once it has its room back: until then it lies under the top row of keys
        float a = folded || s.isLayoutRequested() ? 0f : 1f;
        if (s.getTransitionAlpha() != a) s.setTransitionAlpha(a);
        View inner = s instanceof ViewGroup ? ((ViewGroup) s).getChildAt(0) : null;
        boolean room = inner instanceof FrameLayout && bar && idle && !folded;
        ViewGroup in = inner instanceof FrameLayout ? (ViewGroup) inner : null;
        boolean empty = room && !has(s, true);
        PureLines.sync(in, room, empty);
        PureIdle.sync(in, room, empty, fresh || was);
    }

    /**
     * A saved login or a copied code may open the bar of a box that has none, but only before the first
     * key is pressed; once open it stays for this box. Our own chip ({@link Chips}) always gets its row: it comes
     * from copying something, not from typing, and without the row it would lie over the letters.
     */
    private static void offer(View root, View s, long now, boolean bar) {
        Context c = root.getContext();
        InputMethodService ims = GlassWindow.ims(c);
        EditorInfo e = ims != null ? ims.getCurrentInputEditorInfo() : null;
        if (e != box) {
            box = e;
            if (now - touchedAt > TYPING_MS) { offered = false; touchedAt = 0; }     // apps also start the same box again mid-word
        }
        if (bar || PureField.mode(c) == PureField.NEVER) offered = false;
        else if (!offered) offered = Chips.showing(root) || touchedAt == 0 && has(s, false);
    }

    private static float gap(View s) {
        boolean land = s.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        return (land ? GAP_LANDSCAPE : GAP) * s.getResources().getDisplayMetrics().density;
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
        int margin = on ? Math.min(0, Math.round(gap(s)) - s.getHeight()) : 0;
        if (p.bottomMargin == margin) return;
        p.bottomMargin = margin;
        s.setLayoutParams(p);
        moved = true;
    }

    /** Anything to read or press but the buttons Pure mode hides. Without {@code words}: only what can be pasted or filled in. */
    private static boolean has(View v, boolean words) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || PureHeader.isPart(v)) return false;
        String cls = v.getClass().getName();
        if (!words && cls.contains("CandidatesHolder")) return false;
        if (cls.contains("InlineContentView")) return v.getWidth() > 0 && v.getHeight() > 0;    // autofill, drawn by another app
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
        for (int i = 0; i < g.getChildCount(); i++) if (has(g.getChildAt(i), words)) return true;
        return false;
    }
}
