package com.liquidglass.kb;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.WindowManager;

/**
 * The screen's size, for checks that run before every frame. On Android 12 and 13 asking the window manager means a
 * call to another process each time. The answer comes from the configuration, so it is asked again when that changes.
 */
final class ScreenBounds {
    private ScreenBounds() {}

    private static final Rect bounds = new Rect();
    private static Configuration asked;

    /** Not to be changed by the caller. UI thread. */
    static Rect of(Context c) {
        Configuration now = c.getResources().getConfiguration();
        if (asked == null || bounds.isEmpty() || asked.diff(now) != 0) {
            bounds.set(c.getSystemService(WindowManager.class).getCurrentWindowMetrics().getBounds());
            asked = new Configuration(now);
        }
        return bounds;
    }
}
