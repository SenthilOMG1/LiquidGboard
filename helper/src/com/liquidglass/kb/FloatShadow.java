package com.liquidglass.kb;

import android.graphics.Color;
import android.view.View;

/**
 * The floating keyboard's drop shadow. Android leaves a hole in a shadow where its view covers it, a little
 * smaller than the view: invisible under Gboard's solid panel, but through glass it showed as a lighter box
 * inside a dark frame. The shadow is made transparent; elevation (stacking, clipping) stays Gboard's.
 */
final class FloatShadow {
    private FloatShadow() {}

    private static boolean logged;

    /** The floating frame and everything it sits in, up to the window's root. */
    static void clear(View frame, View root) {
        for (View v = frame; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            if (v.getOutlineSpotShadowColor() != Color.TRANSPARENT) {
                if (v.getZ() > 0f && !logged) { logged = true; L.d("floating shadow off: " + v.getClass().getSimpleName() + " z=" + v.getZ()); }
                v.setOutlineSpotShadowColor(Color.TRANSPARENT);
                v.setOutlineAmbientShadowColor(Color.TRANSPARENT);
            }
            if (v == root) break;
        }
    }
}
