package com.liquidglass.kb;

import android.os.SystemClock;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * Universal look: which views the check before every frame has to look at. Android marks a view, and all that hold it,
 * as soon as anything in it has to be drawn anew. A view without the mark is on the screen as the last check left it.
 * Going through all forty keys for every frame of one key's movement is work a slow processor doesn't have time for.
 * Five times a second, and when the settings have changed, everything is looked at all the same.
 */
final class GuardPace {
    private GuardPace() {}

    private static final int ALL_MS = 200;

    private static WeakReference<View> last;
    private static long allAt;
    private static int generation = -1;

    /** This frame looks at everything. */
    static boolean all = true;

    /** Before the check of {@code root}'s next frame. */
    static void next(View root) {
        long now = SystemClock.uptimeMillis();
        boolean other = last == null || last.get() != root;
        all = other || now - allAt >= ALL_MS || generation != Glass.generation;
        if (!all) return;
        if (other) last = new WeakReference<>(root);
        allAt = now;
        generation = Glass.generation;
    }

    /** Something was found that couldn't be put right yet: the next frame looks at everything again. */
    static void again() { allAt = 0; }

    static boolean skip(View v) { return !all && !v.isDirty(); }
}
