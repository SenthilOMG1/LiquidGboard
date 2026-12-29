package com.liquidglass.kb;

import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Pure mode, part 12: the symbols page without the key that opens the number pad. It stands between the comma and
 * the space bar, where it got pressed by mistake. Boxes for numbers bring the pad up by themselves.
 */
final class PurePad {
    private PurePad() {}

    /** Where Gboard's layouts put that key. No language has another key with only a picture there. */
    private static final String PLACE = "A03";

    /** {@code keys}: the visible keys of the page, in every glass pass. */
    static void sync(ArrayList<View> keys) {
        View letters = null, space = null, pad = null;
        for (View k : keys) {
            String id = Glass.idName(k);
            if (id.equals("key_pos_back_to_prime")) letters = k;
            else if (id.equals("key_pos_space")) space = k;
            else if (id.equals(PLACE)) pad = k;
        }
        if (letters == null || space == null || pad == null || !PurePrefs.on(pad.getContext())) return;
        if (Math.abs(middle(pad) - middle(space)) > space.getHeight() / 2 || worded(pad)) return;
        pad.setVisibility(View.GONE);                        // the space bar takes its room
        PureFrame.changed();
        L.d("pure mode: number pad key hidden");
    }

    private static boolean worded(View key) {
        TextView t = GlassLabels.mainText(key);
        return t != null && t.getText() != null && t.getText().length() > 0;
    }

    private static int middle(View v) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        return at[1] + v.getHeight() / 2;
    }
}
