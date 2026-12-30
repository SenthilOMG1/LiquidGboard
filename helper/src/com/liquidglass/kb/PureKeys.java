package com.liquidglass.kb;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;

/**
 * Pure mode, part 7: keys of our own in the bottom row. Keyboards without Android's bar under them (landscape,
 * phones with navigation buttons) get a voice key: Gboard's own voice button sits in the strip above the keys,
 * which could never fold away because of it. With two or more languages they get a globe too; where there is a
 * bar, the globe has taken the emoji button's place in it and emoji gets the key.
 *
 * They go right before the space bar: that is next to the emoji key in every language, and Gboard's row takes
 * their width from the space bar by itself.
 */
final class PureKeys {
    private PureKeys() {}

    private static final float LETTER = 0.1f;                // of the row, when there is no neighbour to copy
    /** A page being swapped has no space bar for a few frames: the strip must not come back for those. */
    private static final long GRACE_MS = 400;
    private static final int[] NONE = {}, VOICE = {NavIcon.MIC}, GLOBE_VOICE = {NavIcon.GLOBE, NavIcon.MIC}, EMOJI = {NavIcon.EMOJI};

    private static WeakReference<ViewGroup> rowRef;          // the row our keys stand in
    private static WeakReference<View> spaceRef;
    private static long seenAt;
    private static RowSoftKeyView down;

    /** What this keyboard has no other place for. */
    private static int[] wanted(Context c) {
        if (!PurePrefs.on(c) || !Prefs.b(c, Prefs.GLASS_ON) || !GboardEvents.available(c)) return NONE;
        boolean many = Languages.many(c), away = NavKeys.carriesEmoji(c);       // away: Gboard's own emoji key is not in the row
        if (away || PureFloat.showing()) return many && away && !PureField.address(c) ? EMOJI : NONE;
        return many ? GLOBE_VOICE : VOICE;
    }

    /** Voice typing belongs in the row here (on a symbols page it is one tap away, on the letters). */
    static boolean voice(Context c) { return has(wanted(c), NavIcon.MIC); }

    /** Before every frame. True: voice typing has its own key, the strip doesn't need one. */
    static boolean sync(View root) {
        Context c = root.getContext();
        int[] kinds = wanted(c);
        if (kinds.length == 0) {
            remove();
            seenAt = 0;
            return false;
        }
        long now = SystemClock.uptimeMillis();
        View space = spaceRef != null ? spaceRef.get() : null;
        if (space == null || !space.isShown() || space.getRootView() != root.getRootView()) {
            space = space(root);
            spaceRef = space != null ? new WeakReference<>(space) : null;
        }
        if (space == null || !place(space, kinds)) {
            boolean grace = seenAt != 0 && now - seenAt < GRACE_MS;
            if (grace) root.postInvalidateDelayed(GRACE_MS / 2);
            return grace && has(kinds, NavIcon.MIC);
        }
        seenAt = now;
        ViewGroup in = (ViewGroup) space.getParent();
        for (int i = 0; i < in.getChildCount(); i++) {
            if (!(in.getChildAt(i) instanceof RowSoftKeyView)) continue;
            RowSoftKeyView key = (RowSoftKeyView) in.getChildAt(i);
            NavKeys.tint(key.glyph);
            float[] row = GlassGeometry.ROW_CY.get(key);     // level with the row's other labels
            if (row == null || key.getHeight() == 0) continue;
            float off = row[0] - GlassGeometry.winTop(key) - key.getHeight() / 2f;
            if (Math.abs(off) < key.getHeight() / 4f && Math.abs(off - key.glyph.getTranslationY()) >= 0.5f) key.glyph.setTranslationY(off);
        }
        return has(kinds, NavIcon.MIC);
    }

    private static boolean has(int[] kinds, int kind) {
        for (int k : kinds) if (k == kind) return true;
        return false;
    }

    /** This row has exactly these keys of ours, in this order. */
    private static boolean placed(ViewGroup row, int[] kinds) {
        if (rowRef == null || rowRef.get() != row) return false;
        int n = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (!(row.getChildAt(i) instanceof RowSoftKeyView)) continue;
            if (n == kinds.length || ((RowSoftKeyView) row.getChildAt(i)).kind != kinds[n++]) return false;
        }
        return n == kinds.length;
    }

    private static boolean place(View space, int[] kinds) {
        if (!(space.getParent() instanceof LinearLayout)) return false;
        LinearLayout row = (LinearLayout) space.getParent();
        if (placed(row, kinds)) return true;
        // the one row whose space bar gives way to its neighbours; a number pad's space is an ordinary key
        if (!row.getClass().getName().endsWith("ExpandedChildLinearLayout") || row.getWeightSum() <= 0f
                || row.getOrientation() != LinearLayout.HORIZONTAL) return false;
        remove();
        int at = row.indexOfChild(space);
        View beside = null;
        for (int i = at - 1; i >= 0 && beside == null; i--) if (row.getChildAt(i).getVisibility() == View.VISIBLE) beside = row.getChildAt(i);
        View like = beside != null ? beside : space;
        if (!(like.getLayoutParams() instanceof LinearLayout.LayoutParams)) return false;
        String id = Glass.idName(like);
        boolean plain = like == space || id.equals("key_pos_switch_to_symbol") || id.equals("key_pos_back_to_prime");
        for (int kind : kinds) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams((LinearLayout.LayoutParams) like.getLayoutParams());
            if (plain) p.weight = row.getWeightSum() * LETTER;
            RowSoftKeyView key = new RowSoftKeyView(row.getContext(), kind);
            key.weight = p.weight;
            row.addView(key, at++, p);
            L.d("pure mode: key " + kind + " in the row, weight " + p.weight + " of " + row.getWeightSum());
        }
        rowRef = new WeakReference<>(row);
        PureRow.size(row);
        PureFrame.changed();
        return true;
    }

    private static void remove() {
        ViewGroup row = rowRef != null ? rowRef.get() : null;
        rowRef = null;
        for (int i = row != null ? row.getChildCount() - 1 : -1; i >= 0; i--) {
            if (!(row.getChildAt(i) instanceof RowSoftKeyView)) continue;
            row.removeViewAt(i);
            PureFrame.changed();
        }
        if (row instanceof LinearLayout) PureRow.size((LinearLayout) row);
    }

    private static View space(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v.getClass().getName().endsWith("SoftKeyView")) return "key_pos_space".equals(Glass.idName(v)) && v.isShown() ? v : null;
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View s = space(g.getChildAt(i));
            if (s != null) return s;
        }
        return null;
    }

    /** True: this gesture began on one of our keys. Gboard doesn't know them and would press a neighbour. */
    static boolean onTouch(View root, MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            View k = rowRef == null ? null : Haptics.keyAt(root, e.getX(), e.getY());
            down = k instanceof RowSoftKeyView ? (RowSoftKeyView) k : null;
        }
        RowSoftKeyView key = down;
        if (key == null) return false;
        boolean end = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL;
        if (a == MotionEvent.ACTION_DOWN || end) key.setPressed(!end);
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || end) {
            int[] r = new int[2], p = new int[2];
            root.getLocationInWindow(r);
            key.getLocationInWindow(p);
            MotionEvent own = MotionEvent.obtain(e);
            own.offsetLocation(r[0] - p[0], r[1] - p[1]);
            key.dispatchTouchEvent(own);
            own.recycle();
        }
        if (end) down = null;
        return true;
    }
}
