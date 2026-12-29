package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Pure mode, part 13: holding Q to P types 1 to 0, and holding a letter its symbol for those who switched that on in
 * Gboard, without the small labels that announce it. Everything that makes room for those labels skips a hidden one.
 */
final class PureHints {
    private PureHints() {}

    private static final int TAG_HID = 0x6c6b0095;           // a label we hid: its view may get another job later

    static boolean hidden(View label) { return label.getTransitionAlpha() == 0f; }

    /** Before the keys are measured. */
    static void hide(ArrayList<View> keys) {
        if (keys.isEmpty()) return;
        boolean pure = PurePrefs.on(keys.get(0).getContext());
        for (View k : keys) if (k instanceof ViewGroup) hide(k, pure);
    }

    static void hide(View key, boolean pure) {
        TextView main = GlassLabels.mainText(key);
        if (main != null) labels(key, main, pure && letter(main));
    }

    private static void labels(View v, TextView main, boolean onLetter) {
        if (v instanceof TextView) {
            boolean off = onLetter && v != main && sign((TextView) v);
            if (off == (v.getTag(TAG_HID) != null)) return;
            v.setTag(TAG_HID, off ? Boolean.TRUE : null);
            v.setTransitionAlpha(off ? 0f : 1f);             // Gboard sets the ordinary opacity and never sees this one
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) labels(g.getChildAt(i), main, onLetter);
        }
    }

    private static boolean letter(TextView t) {
        int c = only(t);
        return c >= 0 && Character.isLetter(c);
    }

    /** A digit or a symbol. Another letter in the corner belongs to the language's own layout and stays. */
    private static boolean sign(TextView t) {
        int c = only(t);
        return c >= 0 && !Character.isLetter(c) && Character.getType(c) != Character.NON_SPACING_MARK
                && Character.getType(c) != Character.COMBINING_SPACING_MARK;
    }

    /** The text's one character, -1 when there are none or several. */
    private static int only(TextView t) {
        CharSequence s = t.getText();
        if (s == null || s.length() == 0 || Character.codePointCount(s, 0, s.length()) != 1) return -1;
        return Character.codePointAt(s, 0);
    }
}
