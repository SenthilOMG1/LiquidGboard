package com.liquidglass.kb;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/** A key {@link PureKeys} adds to Gboard's row. The name matters: whatever ends like Gboard's own key class gets a key's glass. */
final class RowSoftKeyView extends FrameLayout {
    final int kind;                                          // one of NavIcon's
    final View glyph;
    /** Its width among Gboard's own keys, as a weight in the row. */
    float weight;

    RowSoftKeyView(Context c, int kind) {
        super(c);
        this.kind = kind;
        glyph = new View(c);
        NavKeys.wire(glyph, kind, kind != NavIcon.EMOJI);    // under the thumb while typing: holding emoji must not hide the keyboard
        addView(glyph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }
}
