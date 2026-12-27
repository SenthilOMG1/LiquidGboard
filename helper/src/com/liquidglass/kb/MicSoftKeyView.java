package com.liquidglass.kb;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/** The voice key {@link PureMic} adds to the row. The name matters: whatever ends like Gboard's own key class gets a key's glass. */
final class MicSoftKeyView extends FrameLayout {
    final View glyph;

    MicSoftKeyView(Context c) {
        super(c);
        glyph = new View(c);
        NavKeys.wire(glyph, NavIcon.MIC);
        addView(glyph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }
}
