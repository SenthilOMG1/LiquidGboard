package com.liquidglass.kb;

import android.widget.EditText;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Text fields inside the keyboard (Translate's "Type here to translate", emoji / GIF search) are
 * clear glass pills, so their text has to follow the same adaptive colour as the key labels: black
 * over bright apps, white over dark ones. It stayed Gboard's dark-theme white, unreadable over a
 * bright app. The typed text takes the label colour, the hint a softer version; 0 puts Gboard's
 * own colours back (adaptive labels or glass off).
 */
final class FieldColor {
    private FieldColor() {}

    private static final int TAG_ORIG = 0x6c6b0052;               // {text, hint} colour LISTS before ours (all states)
    private static final ArrayList<WeakReference<EditText>> fields = new ArrayList<>();

    static void track(EditText f) {
        for (WeakReference<EditText> w : fields) if (w.get() == f) return;
        fields.add(new WeakReference<>(f));
    }

    /** Every known field to {@code col} (the key label colour, 0 = restore). */
    static void paintAll(int col) {
        for (int i = fields.size() - 1; i >= 0; i--) {
            EditText f = fields.get(i).get();
            if (f == null) { fields.remove(i); continue; }
            paint(f, col);
        }
    }

    static void paint(EditText f, int col) {
        Object o = f.getTag(TAG_ORIG);
        if (col == 0) {
            if (o instanceof android.content.res.ColorStateList[]) {
                // the whole lists back: focused / disabled hint colours too, not the one state seen when styled
                android.content.res.ColorStateList[] l = (android.content.res.ColorStateList[]) o;
                if (l[0] != null) f.setTextColor(l[0]);
                f.setHintTextColor(l[1]);
                f.setTag(TAG_ORIG, null);
            }
            return;
        }
        if (!(o instanceof android.content.res.ColorStateList[]))
            f.setTag(TAG_ORIG, new android.content.res.ColorStateList[]{f.getTextColors(), f.getHintTextColors()});
        int hint = (col & 0x00ffffff) | 0x8c000000;
        if (f.getCurrentTextColor() != col) f.setTextColor(col);
        if (f.getCurrentHintTextColor() != hint) f.setHintTextColor(hint);
    }
}
