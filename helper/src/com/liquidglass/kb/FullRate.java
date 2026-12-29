package com.liquidglass.kb;

import android.os.Build;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;

/**
 * Asks the screen for its full rate while a piece of our glass moves: 120 pictures a second on a screen that shows 120. Android
 * slows such a screen down when it thinks little is going on. A finger speeds it up again, but not on every phone when that finger
 * is on a keyboard, and a glow or a key that swings back has no finger on it. The wish holds only for the frames the view is drawn
 * in, and the rate the user has set in the phone's settings stays the limit. Android 15+; before, a view has no say in it.
 */
final class FullRate {
    private FullRate() {}

    private static final int AGAIN_MS = 5000;

    private static float most;
    private static int of = -1;
    private static long readAt;

    static void ask(View v) {
        if (Build.VERSION.SDK_INT < 35 || v == null) return;
        Display d = v.getDisplay();
        if (d == null) return;
        long now = SystemClock.uptimeMillis();
        if (d.getDisplayId() != of || now - readAt > AGAIN_MS) {
            of = d.getDisplayId();
            readAt = now;
            most = most(d);
        }
        if (most > 0f && v.getRequestedFrameRate() != most) v.setRequestedFrameRate(most);
    }

    /** It rests: Android's own choice again. */
    static void done(View v) {
        if (Build.VERSION.SDK_INT < 35 || v == null || !(v.getRequestedFrameRate() > 0f)) return;
        v.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
    }

    /** The fastest it shows at the resolution it is running at. */
    private static float most(Display d) {
        Display.Mode now = d.getMode();
        float f = now.getRefreshRate();
        for (Display.Mode m : d.getSupportedModes())
            if (m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()) f = Math.max(f, m.getRefreshRate());
        return f;
    }
}
