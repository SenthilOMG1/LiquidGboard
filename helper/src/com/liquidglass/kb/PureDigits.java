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
                if (!marked(now)) continue;
                t.setTag(TAG_FULL, now.toString());
                t.setText(now.subSequence(1, now.length()));
            } else if (full instanceof String) {
                t.setTag(TAG_FULL, null);
                if (now.toString().equals(((String) full).substring(1))) t.setText((String) full);
            }
        }
    }

    private static boolean marked(CharSequence s) {
        return s.length() > 2 && (s.charAt(0) == '?' || s.charAt(0) == '\u061f') && Character.isDigit(s.charAt(1));
    }
}
