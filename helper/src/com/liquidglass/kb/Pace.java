package com.liquidglass.kb;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Window;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * What moves by itself (the app behind the glass, the voice light) is drawn anew for every picture the screen shows, 120 times a
 * second at 120 Hz, for as long as the phone keeps up with it. When the keyboard's frames come late it moves with every second
 * one, then with every third and fourth, and faster again once there is room: typing goes first. The glass looks the same at
 * any pace. UI thread. Before Android 12 it always moves with every picture.
 */
final class Pace {
    private static final int FRAMES = 30;                    // between two decisions
    private static final int SLOWEST = 4, LONGEST = 64;
    /** A keyboard that has just opened is still being built: those frames are late whatever moves in them. */
    private static final int OPENING_MS = 1200;

    private static final ArrayList<Pace> moving = new ArrayList<>();
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static WeakReference<Window> watched;
    private static int every = 1;
    private static int frames, late, calm, patience = 4;     // calm: decisions in a row without a late frame to speak of
    private static boolean tried;                            // it was made faster and hasn't been too fast since
    private static long countFrom;

    private int waited;

    void start() {
        if (moving.contains(this)) return;
        moving.add(this);
        waited = SLOWEST;                                    // the first one at once
        if (Build.VERSION.SDK_INT < 31) return;              // no deadline in its frame times: every frame would count as late
        Window w = GlassWindow.imeWindow != null ? GlassWindow.imeWindow.get() : null;
        if (w == null || watched != null && watched.get() == w) return;
        unwatch();
        frames = late = 0;
        countFrom = SystemClock.uptimeMillis() + OPENING_MS;
        try {
            w.addOnFrameMetricsAvailableListener(FRAME, ui);
            watched = new WeakReference<>(w);
        } catch (RuntimeException e) {
            L.d("pace: no frame times here (" + e + ")");
        }
    }

    void stop() {
        if (moving.remove(this) && moving.isEmpty()) unwatch();
    }

    /** Once in every frame: draw it anew this time? */
    boolean due() {
        if (++waited < every) return false;
        waited = 0;
        return true;
    }

    /** 1: every picture the screen shows, 2: every second one ... */
    static int every() { return every; }

    private static void unwatch() {
        Window w = watched != null ? watched.get() : null;
        watched = null;
        if (w == null) return;
        try { w.removeOnFrameMetricsAvailableListener(FRAME); } catch (RuntimeException ignored) {}
    }

    private static final Window.OnFrameMetricsAvailableListener FRAME = (w, m, dropped) -> {
        if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) != 0 || SystemClock.uptimeMillis() < countFrom) return;
        frame(m.getMetric(FrameMetrics.TOTAL_DURATION) > m.getMetric(FrameMetrics.DEADLINE));
    };

    static void frame(boolean isLate) {
        frames++;
        if (isLate) late++;
        if (frames < FRAMES) return;
        if (late * 3 >= frames) {
            if (every < SLOWEST) {
                every++;
                if (tried) patience = Math.min(LONGEST, patience * 2);  // the last try was one too many: longer until the next
                tried = false;
                L.d("pace: " + late + " of " + frames + " frames late, every " + every + ". now");
            }
            calm = 0;
        } else if (late * 10 > frames) {
            calm = 0;
        } else if (++calm >= patience) {
            calm = 0;
            if (every > 1) { every--; tried = true; }
            else patience = Math.max(4, patience / 2);
        }
        frames = late = 0;
    }
}
