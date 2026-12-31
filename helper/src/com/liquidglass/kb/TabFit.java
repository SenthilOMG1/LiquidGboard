package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * All emoji / GIF / sticker / emoticon tabs in sight, on any screen. Gboard shares its row out evenly but gives every
 * tab 48 dp at least: on a narrow screen (a small phone, a large display size, one-handed) that was more than the row
 * has. The last tab was cut off, its highlight ended in a hard edge, and a drag scrolled the row instead of taking the
 * glass along. Only that least width is lowered, on rows that are too full: the sharing out stays Gboard's.
 */
final class TabFit {
    private TabFit() {}

    private static final int TAG = 0x6c6b009b;                // on the row: done
    private static final float LEAST = 28f;                   // dp: a narrower tab has no room for its icon, then the row scrolls

    /**
     * Not all tabs are in sight. Gboard rounds each tab's share of the row, which adds up to a pixel or two too many on
     * every other screen width: that is no reason to scroll, and none to keep the glass from being dragged.
     */
    static boolean scrolls(ViewGroup row) {
        return (row.canScrollHorizontally(1) || row.canScrollHorizontally(-1))
                && hidden(row, "computeHorizontalScrollRange", "computeHorizontalScrollExtent") > row.getChildCount()
                || (row.canScrollVertically(1) || row.canScrollVertically(-1))
                && hidden(row, "computeVerticalScrollRange", "computeVerticalScrollExtent") > row.getChildCount();
    }

    private static int hidden(ViewGroup row, String range, String extent) {
        try { return ask(row, range) - ask(row, extent); } catch (Throwable t) { return Integer.MAX_VALUE; }
    }

    private static int ask(View v, String what) throws Exception {
        Method m = asked.get(what);
        if (m == null) { m = View.class.getDeclaredMethod(what); m.setAccessible(true); asked.put(what, m); }
        return (Integer) m.invoke(v);
    }

    private static final HashMap<String, Method> asked = new HashMap<>();

    /** Before a frame: the row is laid out again on the spot, so that frame already shows it. */
    static void sync(ViewGroup row) {
        if (row.getTag(TAG) != null || row.getWidth() == 0 || row.getChildCount() == 0 || !scrolls(row)) return;
        row.setTag(TAG, Boolean.TRUE);
        int own = row.getChildAt(0).getLayoutParams().width;
        float dp = row.getResources().getDisplayMetrics().density;
        boolean ok = own > LEAST * dp && lower(row, own, Math.round(LEAST * dp));
        if (ok) again(row);
        L.d("tabs: " + row.getChildCount() + " in " + row.getWidth() + " px, " + own + " wide" + (ok ? ", now " + row.getChildAt(0).getWidth() : ": Gboard's rule not found"));
    }

    /** The rule is one of the list's decorations: the one that keeps this very width. Gboard's names change, its shape doesn't. */
    private static boolean lower(ViewGroup row, int from, int to) {
        try {
            for (Class<?> c = row.getClass(); c != null && c != ViewGroup.class; c = c.getSuperclass())
                for (Field list : c.getDeclaredFields()) {
                    if (list.getType() != ArrayList.class) continue;
                    list.setAccessible(true);
                    Object all = list.get(row);
                    if (all instanceof ArrayList) for (Object rule : (ArrayList<?>) all) if (rule != null && lower(rule, from, to)) return true;
                }
        } catch (Throwable t) { L.e("tab width", t); }
        return false;
    }

    private static boolean lower(Object rule, int from, int to) throws IllegalAccessException {
        for (Field f : rule.getClass().getDeclaredFields()) {
            if (f.getType() != int.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            if (f.getInt(rule) != from) continue;
            f.setInt(rule, to);
            return true;
        }
        return false;
    }

    /** No requestLayout(): that would lay out the whole keyboard. The row keeps its size, only its tabs change. */
    private static void again(ViewGroup row) {
        for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).forceLayout();
        row.forceLayout();
        row.measure(View.MeasureSpec.makeMeasureSpec(row.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(row.getHeight(), View.MeasureSpec.EXACTLY));
        row.layout(row.getLeft(), row.getTop(), row.getRight(), row.getBottom());
    }
}
