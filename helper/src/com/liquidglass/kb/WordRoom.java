package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * How high the pill round a suggestion has to be. It follows the row; with a large system font the words are higher
 * than that, and stood out above and below their glass. Then the pill grows round them, and the words move so that
 * tall letters and tails have the same room. All words of a row are treated alike: judged by the tallest letters, not
 * by the word.
 */
final class WordRoom {
    private WordRoom() {}

    private static final String TALL = "bdfhklgjpqy";
    private static final float LEAST = 1.5f, ROOM = 3f, KEY = 5f;   // dp above and below a word: at least, when it grows; left of the key

    private static float[] seen;                             // text size, typeface, label height -> the line below
    private static float line;

    /**
     * @param middle where the pill's middle lies, {@code drop}: how far the row's content is moved already
     * @return {pill height, how far the words move}
     */
    static float[] of(View key, TextView label, String word, float middle, float drop, float dp) {
        float usual = Math.min(key.getHeight() - 20 * dp, 44 * dp);
        Rect ink = new Rect(), own = new Rect();
        label.getPaint().getTextBounds(TALL, 0, TALL.length(), ink);
        label.getPaint().getTextBounds(word, 0, word.length(), own);
        ink.union(0, own.top, 1, own.bottom);
        if (!(key instanceof ViewGroup) || ink.height() + 2 * LEAST * dp <= usual) return new float[]{usual, drop};
        float high = Math.max(usual, Math.min(ink.height() + 2 * ROOM * dp, key.getHeight() - KEY * dp));
        float at = line((ViewGroup) key, label, own);
        return new float[]{high, Float.isNaN(at) ? drop : middle - at - (ink.top + ink.bottom) / 2f};
    }

    /** The line the word stands on, in the key's px before any move. NaN: not laid out yet. */
    private static float line(ViewGroup key, TextView label, Rect own) {
        Rect at = new Rect(0, 0, label.getWidth(), label.getHeight());
        key.offsetDescendantRectToMyCoords(label, at);
        if (label.getLayout() != null) return at.top + label.getTotalPaddingTop() + label.getLayout().getLineBaseline(0) - label.getScrollY();
        float[] now = {label.getTextSize(), System.identityHashCode(label.getTypeface()), label.getHeight()};
        if (seen == null || !java.util.Arrays.equals(seen, now)) {   // Gboard's own text view: only what it draws tells
            RectF drawn = GlassGeometry.renderedInk(key, label);
            if (drawn == null || own.height() == 0) return Float.NaN;
            line = drawn.bottom - own.bottom * drawn.height() / own.height() - at.top;
            seen = now;
        }
        return at.top + line;
    }
}
