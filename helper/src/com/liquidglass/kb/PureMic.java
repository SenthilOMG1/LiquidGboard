package com.liquidglass.kb;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;

/**
 * Pure mode, part 7: a voice key beside the emoji key, for keyboards without Android's bar under them
 * (landscape, phones with navigation buttons). Gboard's own voice button sits in the strip above the
 * keys, which could never fold away because of it.
 *
 * The key goes right before the space bar: that is next to the emoji key in every language, and
 * Gboard's row takes its width from the space bar by itself.
 */
final class PureMic {
    private PureMic() {}

    private static final float LETTER = 0.1f;                // of the row, when there is no neighbour to copy
    /** A page being swapped has no space bar for a few frames: the strip must not come back for those. */
    private static final long GRACE_MS = 400;
    private static final long SKIP_GAP_MS = 500;

    private static WeakReference<MicSoftKeyView> keyRef;
    private static WeakReference<View> spaceRef;
    private static long seenAt, skippedAt;
    private static boolean added;
    private static MicSoftKeyView down;

    /** This keyboard has no other place for a voice button of ours. */
    static boolean wanted(Context c) {
        return PurePrefs.on(c) && Prefs.b(c, Prefs.GLASS_ON) && !NavKeys.carriesEmoji(c) && !PureFloat.showing()
                && GboardEvents.available(c);
    }

    /** Before every frame. True: voice typing has its own key, the strip doesn't need one. */
    static boolean sync(View root) {
        Context c = root.getContext();
        if (!wanted(c)) {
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
        if (space == null || !place(space)) {
            boolean grace = seenAt != 0 && now - seenAt < GRACE_MS;
            if (grace) root.postInvalidateDelayed(GRACE_MS / 2);
            return grace;
        }
        seenAt = now;
        MicSoftKeyView key = keyRef.get();
        NavKeys.tint(key.glyph);
        float[] row = GlassGeometry.ROW_CY.get(key);         // level with the row's other labels
        if (row != null && key.getHeight() > 0) {
            float off = row[0] - GlassGeometry.winTop(key) - key.getHeight() / 2f;
            if (Math.abs(off) < key.getHeight() / 4f && Math.abs(off - key.glyph.getTranslationY()) >= 0.5f) key.glyph.setTranslationY(off);
        }
        return true;
    }

    /** The row changed shape in this very frame: better not drawn than drawn once with the old widths. */
    static boolean skipFrame() {
        if (!added) return false;
        added = false;
        long now = SystemClock.uptimeMillis();
        if (now - skippedAt < SKIP_GAP_MS) return false;     // never twice in a row: the keyboard must not freeze
        skippedAt = now;
        return true;
    }

    private static boolean place(View space) {
        MicSoftKeyView key = keyRef != null ? keyRef.get() : null;
        if (key != null && key.getParent() == space.getParent()) return true;
        if (!(space.getParent() instanceof LinearLayout)) return false;
        LinearLayout row = (LinearLayout) space.getParent();
        // the one row whose space bar gives way to its neighbours; a number pad's space is an ordinary key
        if (!row.getClass().getName().endsWith("ExpandedChildLinearLayout") || row.getWeightSum() <= 0f
                || row.getOrientation() != LinearLayout.HORIZONTAL) return false;
        remove();
        int at = row.indexOfChild(space);
        View beside = null;
        for (int i = at - 1; i >= 0 && beside == null; i--) if (row.getChildAt(i).getVisibility() == View.VISIBLE) beside = row.getChildAt(i);
        View like = beside != null ? beside : space;
        if (!(like.getLayoutParams() instanceof LinearLayout.LayoutParams)) return false;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams((LinearLayout.LayoutParams) like.getLayoutParams());
        String id = Glass.idName(like);
        if (like == space || id.equals("key_pos_switch_to_symbol") || id.equals("key_pos_back_to_prime")) p.weight = row.getWeightSum() * LETTER;
        key = new MicSoftKeyView(row.getContext());
        row.addView(key, at, p);
        keyRef = new WeakReference<>(key);
        added = true;
        L.d("pure mode: voice key in the row, weight " + p.weight + " of " + row.getWeightSum());
        return true;
    }

    private static void remove() {
        MicSoftKeyView key = keyRef != null ? keyRef.get() : null;
        if (key != null && key.getParent() instanceof ViewGroup) { ((ViewGroup) key.getParent()).removeView(key); added = true; }
        keyRef = null;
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

    /** True: this gesture began on the voice key. Gboard doesn't know that key and would press a neighbour. */
    static boolean onTouch(View root, MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            View k = keyRef != null && keyRef.get() != null ? Haptics.keyAt(root, e.getX(), e.getY()) : null;
            down = k instanceof MicSoftKeyView ? (MicSoftKeyView) k : null;
        }
        MicSoftKeyView key = down;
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
