package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;

/**
 * Letters in the middle of their keys, in every script. Gboard centres a line of text, not what is drawn in it: right
 * for A to Z, but Arabic, Persian or Urdu letters hang from that line and ended up in the lower half of the glass.
 * All letters of a keyboard move by the same amount, so they stay on one line.
 */
final class LetterLevel {
    private LetterLevel() {}

    private static final int ENOUGH = 8;                     // letters on a page before their middle means anything
    private static final float MOST = 0.3f;                  // of the text size

    private static float lift;                               // share of the text size, negative is up

    /** {@code keys}: the visible keys of the page, before their labels are placed. */
    static void measure(ArrayList<View> keys) {
        ArrayList<Float> off = new ArrayList<>();
        Rect tmp = new Rect();
        float size = 0f;
        for (View k : keys) {
            TextView t = k instanceof ViewGroup ? GlassLabels.mainText(k) : null;
            if (!hanging(t)) continue;
            RectF ink = GlassStyle.glyphBox((ViewGroup) k, t, tmp);
            float[] middle = GlassGeometry.labelCentre(k);
            if (ink == null || middle == null) continue;
            off.add(middle[1] - ink.centerY());
            size = t.getTextSize();
        }
        lift = 0f;
        if (off.size() < ENOUGH) return;
        Collections.sort(off);
        float mid = off.get(off.size() / 2), most = MOST * size;
        if (Math.abs(mid) >= 1f) lift = Math.max(-most, Math.min(most, mid)) / size;
    }

    /** How far this key's letter has to move to stand in the middle. */
    static float of(TextView letter) { return lift != 0f && hanging(letter) ? lift * letter.getTextSize() : 0f; }

    /** One letter of a script without capitals. Those with capitals are drawn around the middle of the line already. */
    private static boolean hanging(TextView t) {
        CharSequence s = t != null ? t.getText() : null;
        if (s == null || s.length() == 0 || Character.codePointCount(s, 0, s.length()) != 1) return false;
        return Character.getType(Character.codePointAt(s, 0)) == Character.OTHER_LETTER;
    }
}
