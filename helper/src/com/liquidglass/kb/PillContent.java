package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Space;
import android.widget.TextView;

/**
 * Is there anything to read or see inside a glass pill right now? Gboard reuses the views of its
 * suggestion strip and clipboard chips: it empties, fades or hides what is inside and leaves the
 * container in place, so "the view exists" never means "there is a chip". A pill is only drawn
 * round content that is really showing.
 */
final class PillContent {
    private PillContent() {}

    private static final float FADED = 0.05f;

    /** Holds text or icon views, and none of them shows anything. A container we can't judge is never "empty". */
    static boolean empty(View v) {
        boolean[] found = new boolean[2];          // {something shows, has text / icon views at all}
        look(v, true, found, 0);
        return found[1] && !found[0];
    }

    private static void look(View v, boolean showing, boolean[] found, int depth) {
        if (found[0]) return;
        // the pill's own visibility is its parent's business; everything inside must be visible to count
        if (depth > 0) showing &= v.getVisibility() == View.VISIBLE && v.getAlpha() >= FADED;
        if (v instanceof TextView) {
            found[1] = true;
            found[0] = showing && (hasText(((TextView) v).getText()) || hasText(((TextView) v).getHint()));
        } else if (v instanceof ImageView) {
            found[1] = true;
            found[0] = showing && ((ImageView) v).getDrawable() != null;
        } else if (GlassSkin.isCard(v)) {
            found[0] = showing;
        } else if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount() && !found[0]; i++) look(g.getChildAt(i), showing, found, depth + 1);
        } else if (depth > 0 && v.getClass() != View.class && !(v instanceof Space) && !(v instanceof ViewGroup)) {
            found[0] = showing;                    // a view that draws itself (animations)
        }
    }

    private static boolean hasText(CharSequence s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) if (!Character.isWhitespace(s.charAt(i))) return true;
        return false;
    }

    /** The word a suggestion cell is showing: its largest visible, unfaded label, or null. */
    static TextView label(View cell) {
        if (cell instanceof TextView) return hasText(((TextView) cell).getText()) ? (TextView) cell : null;
        if (!(cell instanceof ViewGroup)) return null;
        TextView best = null;
        ViewGroup g = (ViewGroup) cell;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getAlpha() < FADED) continue;
            TextView t = label(ch);
            if (t != null && (best == null || t.getTextSize() > best.getTextSize())) best = t;
        }
        return best;
    }

    static String word(TextView label) {
        return label == null ? "" : label.getText().toString();
    }
}
