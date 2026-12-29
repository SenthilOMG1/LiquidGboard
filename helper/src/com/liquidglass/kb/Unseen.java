package com.liquidglass.kb;

import android.view.View;

/**
 * Parts of Gboard that keep their place but are not drawn: the labels and lines Pure mode does without. Android's
 * transition opacity: Gboard sets the ordinary one and never sees this. Others who borrow it for a moment
 * ({@link UnderPopup}) ask here before they show a view again.
 */
final class Unseen {
    private Unseen() {}

    private static final int TAG = 0x6c6b0095;               // a view we hid: it may get another job later

    static boolean is(View v) { return v.getTag(TAG) != null; }

    static void set(View v, boolean on) {
        if (on != is(v)) v.setTag(TAG, on ? Boolean.TRUE : null);
        else if (!on) return;                                 // never ours: whoever hid it shows it again
        float a = on ? 0f : 1f;
        if (v.getTransitionAlpha() != a) v.setTransitionAlpha(a);
    }
}
