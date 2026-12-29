package com.liquidglass.kb;

import android.os.Build;

/**
 * Universal liquid glass: the look on phones without Honor's system material.
 *
 * An app can't read another app's pixels. So the system's cross-window blur does the background (the compositor
 * draws it, free for us), and shaders ({@link LensShader}, Android 13+) lay clear glass over it: smoke and light,
 * no picture of our own that would hide the app. Without shaders the same look comes from gradients.
 */
final class Universal {
    private Universal() {}

    /** Set when the glass shader failed on this GPU: drawn glass from then on, logged once. */
    static volatile boolean broken;
    static int failures;     // shader draw failures in a row (3 = broken)

    static boolean shaders() {
        return Build.VERSION.SDK_INT >= 33 && !broken;
    }

    // ------------------------------------------------------------------ light

    /** Light from the top, a little left. Fixed: it used to follow the phone's tilt (a gimmick, and it kept redrawing). */
    static final float lightX = 0.35f, lightY = 0.94f;
}
