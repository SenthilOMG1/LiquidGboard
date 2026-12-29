package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/**
 * Pure mode, part 11: the thin lines between the words of the suggestion bar. They stay where they are and look
 * the same whether the bar is empty, offers first words ({@link PureIdle}) or shows Gboard's suggestions.
 * Gboard's own lines are thicker, stand elsewhere and are gone while it has nothing to say.
 */
final class PureLines extends View {
    private static final int IDLE = 3;                       // words the bar has room for while Gboard shows none
    private static final int COLOR = 0x59ffffff;
    private static final float TALL = 20f, ROOM = 8f;        // dp; ROOM: a word keeps this far from a line
    private static final int TAG_EVEN = 0x6c6b0094;
    private static final int[] NONE = {};

    private static WeakReference<PureLines> ref;

    private final float dp;
    private final Paint line = new Paint();
    private int[] at = NONE;                                 // the lines' middles, in px from the left
    private ViewGroup row;                                   // Gboard's words, in the same strip as this view

    private PureLines(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        line.setColor(COLOR);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Before every frame. {@code strip}: Gboard's bar, null when there is none. {@code empty}: nothing of Gboard's is in it. */
    static void sync(ViewGroup strip, boolean open, boolean empty) {
        PureLines v = ref != null ? ref.get() : null;
        if (v != null && v.getParent() != strip) {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
            ref = null;
            v = null;
        }
        if (strip == null) return;
        if (v == null) {
            if (!open) return;
            v = new PureLines(strip.getContext());
            strip.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref = new WeakReference<>(v);
        }
        int[] spots = open && strip.getWidth() > 0 ? v.spots(strip, empty) : NONE;
        if (Arrays.equals(v.at, spots)) return;
        v.at = spots;
        v.invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float cy = getHeight() / 2f + GlassStyle.headerDrop(dp), wide = Math.max(1, Math.round(dp));
        for (int x : at) {
            float left = Math.round(x - wide / 2f);
            c.drawRect(left, cy - TALL / 2f * dp, left + wide, cy + TALL / 2f * dp, line);
        }
    }

    /** Between Gboard's words where they are, in equal parts while there are none, nowhere next to a chip or a message. */
    private int[] spots(ViewGroup strip, boolean empty) {
        if (row == null || !row.isAttachedToWindow()) {
            row = row(strip);
            if (row != null) { even(row); hideOwn(strip); }
        }
        int words = 0, places = 0;
        View only = null;
        for (int i = 0; row != null && i < row.getChildCount(); i++) {
            View cell = row.getChildAt(i);
            if (cell.getVisibility() == GONE || cell.getWidth() == 0) continue;
            if (cell instanceof ViewGroup) hideOwn((ViewGroup) cell);       // built anew with a word
            places++;
            if (!cell.isShown() || word(cell) == null) continue;
            words++;
            only = cell;
        }
        int w = strip.getWidth();
        if (words == 0) return empty ? parts(strip) : NONE;
        if (places == 1) return fits(only, places(strip)[1]) ? parts(strip) : NONE;      // one word in the middle of the whole bar
        Rect r = new Rect();
        int[] found = new int[places + 1];
        int n = 0, end = -1;
        for (int i = 0; i < row.getChildCount(); i++) {
            View cell = row.getChildAt(i);
            if (cell.getVisibility() == GONE || cell.getWidth() == 0) continue;
            r.set(0, 0, cell.getWidth(), cell.getHeight());
            strip.offsetDescendantRectToMyCoords(cell, r);
            if (r.left > w / 10) found[n++] = end >= 0 ? (end + r.left) / 2 : r.left;
            end = r.right;
        }
        if (end >= 0 && end < w * 9 / 10) found[n++] = end;                 // the last place is free
        return Arrays.copyOf(found, n);
    }

    /**
     * Where the first of the bar's equal places begins and how wide each is, in px. Gboard's words stand in them and
     * ours ({@link PureIdle}) do too, so nothing moves when one kind takes over from the other.
     */
    static int[] places(ViewGroup strip) {
        PureLines v = ref != null ? ref.get() : null;
        ViewGroup row = v != null && v.getParent() == strip ? v.row : null;
        if (row == null || !row.isAttachedToWindow() || row.getWidth() < strip.getWidth() / 2) return new int[]{0, strip.getWidth() / IDLE};
        Rect r = new Rect(0, 0, row.getWidth(), row.getHeight());
        strip.offsetDescendantRectToMyCoords(row, r);
        return new int[]{r.left, r.width() / IDLE};
    }

    private static int[] parts(ViewGroup strip) {
        int[] at = places(strip), r = new int[IDLE - 1];
        for (int i = 0; i < r.length; i++) r[i] = at[0] + (i + 1) * at[1];
        return r;
    }

    private static boolean fits(View cell, int room) {
        TextView t = word(cell);
        return t != null && t.getPaint().measureText(t.getText().toString()) < room - 2 * ROOM * t.getResources().getDisplayMetrics().density;
    }

    private static TextView word(View cell) {
        TextView t = GlassLabels.mainText(cell);
        return t != null && t.getText() != null && t.getText().toString().trim().length() > 0 ? t : null;
    }

    /**
     * Gboard's row with a fixed number of words, also while it is still hidden: its first words have to be in place
     * already. Each child is one word's place; the last one is a box that can hold several emoji. Gboard's other
     * rows (Chinese, Japanese) have as many words as fit and keep their own lines.
     */
    private static ViewGroup row(ViewGroup g) {
        if (g.getClass().getName().endsWith("FixedCountCandidatesHolderView")) return g;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            ViewGroup f = v instanceof ViewGroup ? row((ViewGroup) v) : null;
            if (f != null) return f;
        }
        return null;
    }

    /** Gboard draws its line at the end of each word's place, in some of its bars in a layer of its own beside the row. */
    private static void hideOwn(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            Object tag = v.getTag();
            if (tag instanceof String && ((String) tag).endsWith("divider.vertical.for-candidate-key")) Unseen.set(v, true);
            else if (v instanceof ViewGroup) hideOwn((ViewGroup) v);
        }
    }

    /**
     * Gboard gives the middle word two fifths of the bar and keeps that share in the row's only float. An equal share
     * goes there instead and counts from the next word on. Pure mode restarts the keyboard when it is switched off.
     */
    private static void even(ViewGroup row) {
        int places = row.getChildCount();
        if (places < 2 || row.getTag(TAG_EVEN) != null) return;
        row.setTag(TAG_EVEN, Boolean.TRUE);
        try {
            Field share = null;
            for (Field f : row.getClass().getDeclaredFields()) {
                if (f.getType() != float.class || Modifier.isStatic(f.getModifiers())) continue;
                if (share != null) { L.d("pure mode: word widths left alone"); return; }        // another Gboard: not ours to guess
                share = f;
            }
            if (share == null) return;
            share.setAccessible(true);
            float was = share.getFloat(row);
            if (was <= 0f || was >= 1f) return;
            share.setFloat(row, 1f / places);
            L.d("pure mode: words in " + places + " equal parts, was " + was);
        } catch (Throwable t) {
            L.e("even words", t);
        }
    }
}
