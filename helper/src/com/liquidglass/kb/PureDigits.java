package com.liquidglass.kb;

import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;

/** Pure mode, part 13: the ?123 key reads 123, also in the languages that write it with their own question mark and digits. */
final class PureDigits {
    private PureDigits() {}

    private static final int TAG_FULL = 0x6c6b0098;          // Gboard's own label, for when Pure mode goes off

    /** {@code keys}: the visible keys of the page, in every glass pass. */
    static void sync(ArrayList<View> keys) {
        for (View k : keys) {
            TextView t = GlassLabels.mainText(k);
            CharSequence now = t != null ? t.getText() : null;
            if (now == null) continue;
            Object full = t.getTag(TAG_FULL);
            if (PurePrefs.on(t.getContext())) {
                String digits = digits(now.toString());
                if (digits == null) continue;
                t.setTag(TAG_FULL, now.toString());
                t.setText(digits);
            } else if (full instanceof String) {
                t.setTag(TAG_FULL, null);
                if (now.toString().equals(digits((String) full))) t.setText((String) full);
            }
        }
    }

    /** The label without its question mark, which Arabic writes after the digits. Null: some other label. */
    private static String digits(String s) {
        int n = s.length();
        if (n < 3) return null;
        if (mark(s.charAt(0)) && Character.isDigit(s.charAt(1))) return s.substring(1);
        return mark(s.charAt(n - 1)) && Character.isDigit(s.charAt(n - 2)) ? s.substring(0, n - 1) : null;
    }

    private static boolean mark(char c) { return c == '?' || c == '\u061f'; }
}
