package com.liquidglass.kb;

import android.content.Context;

/** For somebody who set a large system font: our small print follows it, step by step up to its largest settings. */
final class LargeText {
    private LargeText() {}

    private static final float FROM = 1.15f, TO = 1.45f;     // system font sizes: from here on, all the way

    /** {@code normal} at the usual font sizes, {@code large} at the largest. */
    static float of(Context c, float normal, float large) {
        float f = c.getResources().getConfiguration().fontScale;
        return normal + (large - normal) * Math.max(0f, Math.min(1f, (f - FROM) / (TO - FROM)));
    }
}
