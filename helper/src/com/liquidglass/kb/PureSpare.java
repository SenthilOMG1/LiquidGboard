package com.liquidglass.kb;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;

/**
 * Pure mode, part 14: keys the letters' bottom row does without. Gboard's own switch for the comma key only counts in
 * some languages: Arabic, Persian and others bring theirs back. And a web or mail address has no emoji in it, so its
 * box gets / or @ in that place and nothing else.
 */
final class PureSpare {
    private PureSpare() {}

    /** Not the wide ones of Chinese and Japanese: those are typed all the time and have no other key close by. */
    private static final String COMMAS = ",\u060c\u1363";
    /** Gboard's place for the emoji key; the language key that can stand there too is off in Pure mode. */
    private static final String EMOJI = "key_pos_switch_to_next_language";

    private static final ArrayList<WeakReference<View>> hidden = new ArrayList<>();

    /** {@code keys}: the visible keys of the page, in every glass pass. */
    static void sync(ArrayList<View> keys) {
        // Gboard keeps a page's keys for the next text box: one we hid may be wanted there
        for (Iterator<WeakReference<View>> i = hidden.iterator(); i.hasNext(); ) {
            View k = i.next().get();
            if (k != null && k.isAttachedToWindow() && spare(k)) continue;
            i.remove();
            if (k == null || k.getVisibility() != View.GONE) continue;
            k.setVisibility(View.VISIBLE);
            PureFrame.changed();
        }
        ViewGroup row = null;
        for (View k : keys)
            if ("key_pos_switch_to_symbol".equals(Glass.idName(k)) && k.getParent() instanceof ViewGroup) row = (ViewGroup) k.getParent();
        if (row == null || !PurePrefs.on(row.getContext())) return;
        for (View k : keys) {
            if (k.getParent() != row || k instanceof RowSoftKeyView || k.getVisibility() != View.VISIBLE || !spare(k)) continue;
            k.setVisibility(View.GONE);                      // the space bar takes its room
            hidden.add(new WeakReference<>(k));
            PureFrame.changed();
            L.d("pure mode: spare key hidden: " + Glass.idName(k));
        }
    }

    private static boolean spare(View key) {
        Context c = key.getContext();
        if (!PurePrefs.on(c)) return false;
        TextView t = GlassLabels.mainText(key);
        CharSequence s = t != null ? t.getText() : null;
        boolean words = s != null && s.length() > 0;
        if (PureField.address(c)) return !words && EMOJI.equals(Glass.idName(key));
        return words && s.length() == 1 && COMMAS.indexOf(s.charAt(0)) >= 0;
    }
}
