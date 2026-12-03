package com.liquidglass.kb;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

/**
 * The keyboard always runs in night mode (with glass on): Gboard's own theme, drawables and colours
 * are the dark ones whatever the phone's setting, so the glass looks the same in light mode as in
 * dark mode. Gboard's light-theme layers made the keys area milky grey under the glass.
 *
 * Called by the patched keyboard service at the start of onCreate and onConfigurationChanged,
 * before Gboard reads the configuration to choose its theme.
 */
public final class DarkMode {
    private DarkMode() {}

    /** Keyboard service starting. */
    public static void force(Context c) {
        try {
            if (!on(c)) return;
            apply(c.getResources(), c.getResources().getConfiguration());
            Context app = c.getApplicationContext();
            if (app != null && app.getResources() != c.getResources()) apply(app.getResources(), app.getResources().getConfiguration());
        } catch (Throwable t) {
            L.e("dark mode", t);
        }
    }

    /** The phone's configuration changed (theme switch, rotation): keep night before Gboard sees it. */
    public static void force(Context c, Configuration incoming) {
        try {
            if (!on(c)) return;
            if (incoming != null) night(incoming);
            force(c);
        } catch (Throwable t) {
            L.e("dark mode change", t);
        }
    }

    private static boolean on(Context c) {
        return Prefs.b(c, Prefs.GLASS_ON);
    }

    private static void night(Configuration cfg) {
        cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
    }

    @SuppressWarnings("deprecation")
    private static void apply(Resources r, Configuration live) {   // live is only read, never changed
        if ((live.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return;
        Configuration cfg = new Configuration(live);
        night(cfg);
        r.updateConfiguration(cfg, r.getDisplayMetrics());   // resources (and their live configuration) go night
    }
}
