package com.liquidglass.kb;

import android.os.SystemClock;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * Universal look: which views the check before every frame has to look at. Android marks a view, and all that hold it,
 * as soon as anything in it has to be drawn anew. A view without the mark is on the screen as the last check left it.
 * Going through all forty keys for every frame of one key's movement is work a slow processor doesn't have time for.
 *
 * The others take turns all the same, a few in every frame. Everything at once is looked at when the settings have changed
 * and in the first frame after a rest: doing that five times a second held up one frame each time.
 */
final class GuardPace {
    private GuardPace() {}

    private static final int TURNS = 24, LABELS_MS = 200, REST_MS = 1000;

    private static WeakReference<View> last;
    private static long frameAt, labelsAt;
    private static int generation = -1, turn;
    private static boolean asked;

    /** This frame looks at everything. */
    static boolean all = true;
    /** This frame looks at all labels. */
    static boolean labels = true;

    /** Before the check of {@code root}'s next frame. */
    static void next(View root) {
        long now = SystemClock.uptimeMillis();
        boolean other = last == null || last.get() != root;
        if (other) last = new WeakReference<>(root);
        all = other || asked || now - frameAt > REST_MS || generation != Glass.generation;
        labels = all || now - labelsAt >= LABELS_MS;
        frameAt = now;
        if (labels) labelsAt = now;
        generation = Glass.generation;
        asked = false;
        turn = (turn + 1) % TURNS;
    }

    /** Something was found that couldn't be put right yet: the next frame looks at everything again. */
    static void again() { asked = true; }

    /** {@code i}: its number among the keys. */
    static boolean skip(View v, int i) { return !all && i % TURNS != turn && !v.isDirty(); }
}
