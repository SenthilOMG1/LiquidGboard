package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;

/**
 * Pure mode, part 4: the bottom row as ?123, space, return in quarters (1 : 2 : 1). Gboard's row gives
 * whatever width is left to the space bar by itself, so only the two outer keys are set. Rows that
 * still carry other keys (@ and . in an email field, a language's own punctuation) keep Gboard's sizes,
 * also when those keys join a row that was in quarters before.
 */
final class PureRow {
    private PureRow() {}

    private static final float QUARTER = 0.25f;
    private static final int TAG_WEIGHT = 0x6c6b0092;        // Gboard's own weight of a key we resized

    static void sync(ArrayList<View> keys) {
        for (View k : keys) {
            if (!"key_pos_switch_to_symbol".equals(Glass.idName(k)) || !PurePrefs.on(k.getContext())) continue;
            if (k.getParent() instanceof LinearLayout) size((LinearLayout) k.getParent());
        }
    }

    private static void size(LinearLayout row) {
        if (!row.getClass().getName().endsWith("ExpandedChildLinearLayout") || row.getWeightSum() <= 0f) return;
        View symbols = null, action = null;
        boolean space = false, others = false;
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            String id = Glass.idName(v);
            if (id.equals("key_pos_switch_to_symbol")) symbols = v;
            else if (id.equals("key_pos_ime_action")) action = v;
            else if (id.equals("key_pos_space")) space = true;
            else others = true;
        }
        if (others) {
            if (restore(symbols) | restore(action)) row.requestLayout();
            return;
        }
        if (symbols == null || action == null || !space) return;
        float w = row.getWeightSum() * QUARTER;
        if (weigh(symbols, w) | weigh(action, w)) row.requestLayout();
    }

    private static boolean weigh(View v, float w) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (!(p instanceof LinearLayout.LayoutParams) || ((LinearLayout.LayoutParams) p).weight == w) return false;
        if (v.getTag(TAG_WEIGHT) == null) v.setTag(TAG_WEIGHT, ((LinearLayout.LayoutParams) p).weight);
        ((LinearLayout.LayoutParams) p).weight = w;
        return true;
    }

    private static boolean restore(View v) {
        Object own = v != null ? v.getTag(TAG_WEIGHT) : null;
        if (!(own instanceof Float) || !(v.getLayoutParams() instanceof LinearLayout.LayoutParams)) return false;
        v.setTag(TAG_WEIGHT, null);
        ((LinearLayout.LayoutParams) v.getLayoutParams()).weight = (Float) own;
        return true;
    }
}
