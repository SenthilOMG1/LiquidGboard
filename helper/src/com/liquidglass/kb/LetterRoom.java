package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Where the letters stand on keys that carry a long-press symbol: a little under the middle, below the symbol. With a
 * large system font the tails of q, y and p reached the edge of the glass there. The letters then move down less, and
 * get smaller only if they need more height than there is. Worked out for all letters of the page together, so they
 * keep one size and stay on one line; a page whose letters have the room looks as it always did.
 */
final class LetterRoom {
    private LetterRoom() {}

    private static final float DROP = 0.11f;                 // share of the glass's height the letters move down
    private static final float BELOW = 2.5f, ABOVE = 0.5f;   // dp free under a tail, over a tall letter

    private static String letters = "";                      // of the page's keys with a symbol, small and capital
    private static float[] key, place;                       // the last answer, and what it was worked out from

    /** {@code keys}: the page's visible keys, before their labels are placed. */
    static void measure(ArrayList<View> keys) {
        StringBuilder b = new StringBuilder();
        for (View k : keys) {
            TextView t = k instanceof ViewGroup && KeyHints.has((ViewGroup) k) ? GlassLabels.mainText(k) : null;
            CharSequence s = t != null ? t.getText() : null;
            if (s != null && Character.codePointCount(s, 0, s.length()) == 1) b.append(s);
        }
        String all = b.toString(), both = all.toLowerCase(Locale.ROOT) + all.toUpperCase(Locale.ROOT);
        if (!both.equals(letters)) { letters = both; key = null; }
    }

    /**
     * @param ink the letter as drawn, in the key's px, before any move
     * @param from where the symbol above it ends
     * @return {the letters' size, how far they move down, the line they stand on}
     */
    static float[] of(TextView letter, RectF ink, RectF cap, float level, float from, float dp) {
        float drop = cap.height() * DROP;
        CharSequence s = letter.getText();
        if (letters.isEmpty() || s == null || s.length() == 0) return new float[]{1f, drop, ink.centerY()};
        float[] now = {letter.getTextSize(), System.identityHashCode(letter.getTypeface()), cap.height(), level - cap.top, from - cap.top};
        if (key != null && java.util.Arrays.equals(now, key)) return new float[]{place[0], place[1], cap.top + place[2]};
        Rect one = new Rect(), every = new Rect();
        letter.getPaint().getTextBounds(s.toString(), 0, s.length(), one);
        letter.getPaint().getTextBounds(letters, 0, letters.length(), every);
        if (one.height() == 0) return new float[]{1f, drop, ink.centerY()};
        float drawn = ink.height() / one.height();            // Gboard may draw it smaller than its text size
        float line = ink.bottom - one.bottom * drawn, up = -every.top * drawn, down = every.bottom * drawn;
        float end = cap.bottom - BELOW * dp;
        float size = Math.max(0.6f, Math.min(1f, (end - from - ABOVE * dp) / Math.max(1f, up + down)));
        place = new float[]{size, Math.min(drop, end - line - size * down), line - cap.top};
        key = now;
        if (size < 1f || place[1] < drop) L.d("letters under symbols: size " + size + " down " + place[1] + " of " + drop);
        return new float[]{place[0], place[1], line};
    }
}
