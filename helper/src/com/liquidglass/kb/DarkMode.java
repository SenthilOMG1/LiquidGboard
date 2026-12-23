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
        ExitNote.log(c);
        Flags.init(c);                         // the keyboard service's onCreate: the earliest hook we have
        GlassShare.start(c);
        try {
            appNight(c);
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
            appNight(c);                       // glass switched off: back to following the phone
            if (!on(c)) return;
            if (incoming != null) night(incoming);
            force(c);
        } catch (Throwable t) {
            L.e("dark mode change", t);
        }
    }

    /** The glass switch flipped while the keyboard runs (cheap: cached, acts only on a change). */
    static void sync(Context c) {
        appNight(c);
    }

    /**
     * The whole app in night mode, the official per-app way (Android 12+): Gboard's own settings
     * screens too. Changing only the resources left those screens half light (light page and
     * title, dark night cards). Glass off: back to following the phone.
     */
    private static void appNight(Context c) {
        try {
            android.app.UiModeManager um = c.getSystemService(android.app.UiModeManager.class);
            if (um == null) return;
            int want = on(c) ? android.app.UiModeManager.MODE_NIGHT_YES : android.app.UiModeManager.MODE_NIGHT_AUTO;
            if (lastApp == want) return;
            if (want != failedWant) { failedWant = -1; fails = 0; }
            long now = android.os.SystemClock.uptimeMillis();
            // a refused change is retried on later config changes, spaced out, and given up after 3
            if (fails >= 3 || (fails > 0 && now - failedAt < 5000)) return;
            try {
                um.setApplicationNightMode(want);
                lastApp = want;                       // only once the system took it
                fails = 0;
            } catch (Throwable t) {
                failedWant = want; failedAt = now; fails++;
                L.d("app night mode refused (" + t.getClass().getSimpleName() + "), try " + fails + "/3");
            }
        } catch (Throwable t) {
            L.e("app night mode", t);
        }
    }

    private static int failedWant = -1, fails;
    private static long failedAt;

    private static int lastApp = -1;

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
