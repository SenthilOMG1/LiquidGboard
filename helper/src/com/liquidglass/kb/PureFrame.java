package com.liquidglass.kb;

import android.os.SystemClock;

/** Pure mode changed a row's keys in this very frame: better not drawn than drawn once with the old widths. */
final class PureFrame {
    private PureFrame() {}

    private static final long GAP_MS = 500;
    private static boolean changed;
    private static long skippedAt;

    static void changed() { changed = true; }

    /** Asked before every frame. Never twice in a row: the keyboard must not freeze. */
    static boolean skip() {
        if (!changed) return false;
        changed = false;
        long now = SystemClock.uptimeMillis();
        if (now - skippedAt < GAP_MS) return false;
        skippedAt = now;
        return true;
    }
}
