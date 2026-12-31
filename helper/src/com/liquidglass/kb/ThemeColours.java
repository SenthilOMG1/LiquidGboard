package com.liquidglass.kb;

import android.content.Context;

/**
 * The light in the Universal glass and Enter's tint take the colours of the phone's theme, which follows the wallpaper.
 * They were read once: with a new wallpaper the glass kept the old colours until the keyboard's process ended, which
 * can take days. So they are compared every time the keyboard opens. UI thread.
 */
final class ThemeColours {
    private ThemeColours() {}

    private static final int[] USED = {android.R.color.system_accent1_300, android.R.color.system_accent1_500,
            android.R.color.system_accent2_500, android.R.color.system_accent3_500};

    private static int last;
    private static boolean known;

    /** True when they are others than the last time it opened. */
    static boolean changed(Context c) {
        int now = 0;
        try {
            for (int res : USED) now = now * 31 + c.getColor(res);
        } catch (RuntimeException e) {
            return false;                                    // a phone without them: always the same ones of our own
        }
        boolean other = known && now != last;
        last = now;
        known = true;
        if (other) L.d("the theme has other colours");
        return other;
    }
}
