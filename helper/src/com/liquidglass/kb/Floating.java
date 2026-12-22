package com.liquidglass.kb;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

/**
 * Gboard's floating keyboard. Its IME window stays full screen; the keyboard is a frame inside it
 * (tag ".keyboard-base-area", Gboard's own rounded background, the keys AND the drag handle bar
 * under them), placed with layout margins and moved with setX / setY while it is dragged or resized.
 *
 * Everything that assumes "docked at the bottom" must ask here first: the glass slab hugs this frame
 * (not the full width down to the screen's bottom: that blurred the whole screen on Honor), the nav
 * strip gets no glass, the AI glow and the long-press dim round all four corners.
 */
final class Floating {
    private Floating() {}

    private static final String BASE_TAG = "keyboard-base-area";
    private static volatile boolean active;
    private static WeakReference<View> frameRef;
    private static WeakReference<View> rootRef;

    /** The main keyboard floats (set by every glass pass of the main keyboard). */
    static boolean active() {
        return active;
    }

    /**
     * Finds the floating frame for this glass pass and records the state.
     * @param out receives the frame's box in {@code root}'s coordinates (transforms included)
     * @return true when the keyboard floats
     */
    static boolean detect(View root, View holder, Rect out) {
        View frame = null;
        boolean floats = false;
        if (holder != null && holder.isShown() && holder.getWidth() > 0 && holder.getHeight() > 0) {
            frame = baseOf(root, holder);
            if (box(root, frame, out)) {
                float dp = root.getResources().getDisplayMetrics().density;
                int padB = navInset(root);
                // docked (one-handed too): the base area is match_parent wide and sits on the bottom
                boolean narrow = out.width() < root.getWidth() - 8 * dp;
                boolean lifted = out.bottom < root.getHeight() - padB - 24 * dp;
                // without Gboard's base-area tag the frame may be a one-handed holder (narrow but docked):
                // only a frame off the bottom counts then
                floats = isTagged(frame) ? narrow || lifted : lifted;
                // the floating layer also hosts the apps grid: only Gboard's tagged frame counts there
                if (root.getTag(FloatHost.TAG_HOST) != null && !isTagged(frame)) floats = false;
            }
        }
        if (holder == null || floats || (out.width() > 0 && out.width() < root.getWidth())) diagnose(root, holder);
        if (floats) {
            if (!active || rootRef == null || rootRef.get() != root) L.d("keyboard floating " + out.toShortString() + " frame=" + frame.getClass().getSimpleName()
                    + " tag=" + frame.getTag() + " root=" + root.getClass().getSimpleName() + " " + root.getWidth() + "x" + root.getHeight());
            active = true;
            frameRef = new WeakReference<>(frame);
            FloatShadow.clear(frame, root);
            rootRef = new WeakReference<>(root);
        } else if (active && (rootRef == null || rootRef.get() == root || !ownerShowing())) {
            // only the floating root (or a vanished one) ends it: the hidden InputView sees nothing either way
            L.d("keyboard docked");
            drop();
        }
        if (!floats) out.setEmpty();
        return floats;
    }

    /**
     * The nav-bar inset under the keyboard, for this root's window now. The InputView carries it as
     * bottom padding (0 is a real value: nav at the side, gestures off); the floating layer has no padding
     * of its own and takes its window's InputView value. Was one process-wide value, kept from whichever
     * window last had a positive one (a stale 60 px reclassified a lifted keyboard as docked).
     */
    private static int navInset(View root) {
        View win = root.getRootView();
        if (root.getTag(FloatHost.TAG_HOST) == null) {
            windowPad.put(win, root.getPaddingBottom());
            return root.getPaddingBottom();
        }
        Integer p = windowPad.get(win);
        return p != null ? p : root.getPaddingBottom();
    }

    private static final java.util.WeakHashMap<View, Integer> windowPad = new java.util.WeakHashMap<>();

    private static void drop() {
        active = false;
        frameRef = null;
        rootRef = null;
    }

    /** The floating root, or null. */
    static View owner() {
        return active && rootRef != null ? rootRef.get() : null;
    }

    private static boolean ownerShowing() {
        View f = frameRef != null ? frameRef.get() : null;
        View r = rootRef != null ? rootRef.get() : null;
        return f != null && r != null && r.isAttachedToWindow() && r.getWindowVisibility() == View.VISIBLE
                && f.isShown() && f.getWidth() > 0;
    }

    /** Another root's floating frame is on screen (this root must leave the glass to it). */
    static boolean ownedByOther(View root) {
        if (!active) return false;
        if (!ownerShowing()) { L.d("keyboard docked (floating frame gone)"); drop(); return false; }
        View o = rootRef.get();
        return o != root && o.getRootView() == root.getRootView();
    }

    /** While floating: the frame's box now (it moves by translation while dragged, no layout pass). */
    static boolean current(View root, Rect out) {
        if (!active) return false;
        View f = frameRef != null ? frameRef.get() : null;
        View r = rootRef != null ? rootRef.get() : null;
        if (f == null || r != root || !f.isAttachedToWindow()) return false;
        return box(root, f, out);
    }

    /** Gboard's ".keyboard-base-area" frame round the holder; else the widest-reaching narrower ancestor. */
    private static View baseOf(View root, View holder) {
        View tagged = null, narrow = holder;
        for (View v = holder; v != null && v != root; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            Object t = v.getTag();
            if (t instanceof String && ((String) t).contains(BASE_TAG)) tagged = v;
            if (v.getWidth() > 0 && v.getWidth() < root.getWidth() && v.getBackground() != null) narrow = v;
        }
        return tagged != null ? tagged : narrow;
    }

    private static final int[] boxA = new int[2], boxB = new int[2];

    /** {@code v}'s drawn box in {@code root}'s coordinates: layout, margins, translation and scale. */
    private static boolean box(View root, View v, Rect out) {
        if (v == null || v.getWidth() == 0 || v.getHeight() == 0) return false;
        float sx = 1f, sy = 1f;
        for (View x = v; x != null && x != root; x = x.getParent() instanceof View ? (View) x.getParent() : null) {
            sx *= x.getScaleX();
            sy *= x.getScaleY();
        }
        int[] a = boxA, b = boxB;               // UI thread only: no allocation in the per-frame guard
        v.getLocationInWindow(a);
        root.getLocationInWindow(b);
        int l = a[0] - b[0], t = a[1] - b[1];
        out.set(l, t, l + Math.round(v.getWidth() * sx), t + Math.round(v.getHeight() * sy));
        return true;
    }

    private static boolean isTagged(View v) {
        Object t = v != null ? v.getTag() : null;
        return t instanceof String && ((String) t).contains(BASE_TAG);
    }

    static boolean isFrame(View v) {
        View f = frameRef != null ? frameRef.get() : null;
        return f != null && f == v;
    }

    /**
     * The keyboard holder that is ON SCREEN. Gboard keeps more than one (the docked layout stays,
     * hidden, while the floating one shows): the first match was the hidden one, so floating was
     * never seen. No holder id at all: the biggest shown keyboard view stands in.
     */
    static View holder(ViewGroup root) {
        View[] best = new View[1];
        int[] count = new int[1];
        findBase(root, best, 0);                 // Gboard's ".keyboard-base-area" frame itself, if shown
        if (best[0] != null) return best[0];
        find(root, best, count, 0);
        if (count[0] > 1 && !multiLogged) { multiLogged = true; L.d("floating: " + count[0] + " keyboard holders, using the shown one"); }
        return best[0];
    }

    private static boolean multiLogged;

    /** Of the shown ".keyboard-base-area" frames, the one holding the most shown keys (the docked one may stay "visible"). */
    private static void findBase(View v, View[] best, int depth) {
        java.util.ArrayList<View> found = new java.util.ArrayList<>();
        collectBase(v, found, depth);
        int bestKeys = 0;
        View cur = frameRef != null ? frameRef.get() : null;
        for (View f : found) {
            int k = countKeys(f, 0);
            if (k > bestKeys || (k == bestKeys && k > 0 && best[0] != null && f.getWidth() * f.getHeight() < best[0].getWidth() * best[0].getHeight())) {
                bestKeys = k;
                best[0] = f;
            }
        }
        if (best[0] == null && cur != null && found.contains(cur)) best[0] = cur;   // keys being rebuilt: same frame
    }

    private static void collectBase(View v, java.util.ArrayList<View> out, int depth) {
        if (depth > 30 || v.getVisibility() != View.VISIBLE) return;
        Object t = v.getTag();
        if (t instanceof String && ((String) t).contains(BASE_TAG) && !((String) t).contains("divider")
                && v.isShown() && v.getWidth() > 0 && v.getHeight() > 0) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectBase(g.getChildAt(i), out, depth + 1);
        }
    }

    private static int countKeys(View v, int depth) {
        if (depth > 30 || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.02f) return 0;
        if (v.getClass().getName().endsWith("SoftKeyView")) return v.getWidth() > 0 ? 1 : 0;
        int n = 0;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += countKeys(g.getChildAt(i), depth + 1);
        }
        return n;
    }

    private static void find(View v, View[] best, int[] count, int depth) {
        if (depth > 30) return;
        if (v.getId() != View.NO_ID && "keyboard_holder".equals(Glass.idName(v))) {
            count[0]++;
            if (v.isShown() && v.getWidth() > 0 && v.getHeight() > 0
                    && (best[0] == null || v.getWidth() * v.getHeight() > best[0].getWidth() * best[0].getHeight())) best[0] = v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) find(g.getChildAt(i), best, count, depth + 1);
        }
    }

    private static final java.util.HashSet<String> windowsSeen = new java.util.HashSet<>();

    /** A popup window as big as the screen (floating keyboard / its resize overlay): what is in it, once. */
    static void diagnoseWindow(View root, int keys) {
        String sig = root.getClass().getSimpleName() + root.getWidth() + "x" + root.getHeight() + ":" + keys;
        if (!windowsSeen.add(sig)) return;
        StringBuilder sb = new StringBuilder("big popup window " + sig + " holder=" + (holder((ViewGroup) root) != null));
        tree(root, root, 0, sb);
        L.d(sb.toString());
    }

    private static void tree(View root, View v, int depth, StringBuilder sb) {
        if (depth > 9 || v.getVisibility() != View.VISIBLE) return;
        Rect r = new Rect();
        box(root, v, r);
        sb.append("\n");
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(v.getClass().getSimpleName()).append(" id=").append(Glass.idName(v)).append(" tag=").append(v.getTag())
                .append(' ').append(r.toShortString()).append(" a=").append(v.getAlpha())
                .append(" bg=").append(v.getBackground() == null ? "-" : v.getBackground().getClass().getSimpleName());
        if (v instanceof ViewGroup && !v.getClass().getName().endsWith("SoftKeyView")) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < Math.min(g.getChildCount(), 12); i++) tree(root, g.getChildAt(i), depth + 1, sb);
        }
    }

    private static String lastDiag;

    /** One line per view from the holder up to the root (box, tag, background): logged once per layout. */
    static void diagnose(View root, View holder) {
        if (holder == null) { if (!"none".equals(lastDiag)) { lastDiag = "none"; L.d("floating diag: no shown keyboard_holder"); } return; }
        StringBuilder sb = new StringBuilder();
        Rect r = new Rect();
        for (View v = holder; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            box(root, v, r);
            sb.append("\n  ").append(v.getClass().getSimpleName()).append(" id=").append(Glass.idName(v))
                    .append(" tag=").append(v.getTag()).append(' ').append(r.toShortString())
                    .append(" t=").append(Math.round(v.getTranslationX())).append('/').append(Math.round(v.getTranslationY()))
                    .append(" bg=").append(v.getBackground() == null ? "-" : v.getBackground().getClass().getSimpleName());
            if (v == root) break;
        }
        String d = sb.toString();
        if (d.equals(lastDiag)) return;
        lastDiag = d;
        L.d("floating diag root=" + root.getWidth() + "x" + root.getHeight() + " padB=" + root.getPaddingBottom() + " active=" + active + d);
    }
}
