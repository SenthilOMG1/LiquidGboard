package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;

/** Gboard's own lines between the words of the suggestion bar: thick, and out of place beside glass pills or our thin ones. */
final class WordLines {
    private WordLines() {}

    /** Built anew with a word: asked for again whenever the word changes. In some bars the lines lie in a layer of their own beside the row. */
    static void hide(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            Object tag = v.getTag();
            if (tag instanceof String && ((String) tag).endsWith("divider.vertical.for-candidate-key")) Unseen.set(v, true);
            else if (v instanceof ViewGroup) hide((ViewGroup) v);
        }
    }
}
