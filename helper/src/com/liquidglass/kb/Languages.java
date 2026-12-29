package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;

/** How many languages the user has set up in Gboard. */
final class Languages {
    private Languages() {}

    private static int count;                                // 0: not read yet
    private static boolean listening;
    /** Held here: Android keeps listeners weakly. */
    private static final SharedPreferences.OnSharedPreferenceChangeListener CHANGED = (p, key) -> {
        if (key == null || GboardPrefs.LANGUAGES.equals(key)) count = 0;
    };

    /** More than one, so there is something to switch to. Cheap: asked before every frame. */
    static boolean many(Context c) {
        if (count == 0) count = read(c);
        return count > 1;
    }

    /** Gboard's list: "en-US:qwerty;fr:azerty", one entry per language and layout. */
    private static int read(Context c) {
        SharedPreferences p = GboardPrefs.get(c);
        if (p == null) return 0;                             // not set up yet: ask again
        if (!listening) {
            listening = true;
            p.registerOnSharedPreferenceChangeListener(CHANGED);
        }
        int n = 0;
        try {
            for (String s : p.getString(GboardPrefs.LANGUAGES, "").split(";")) if (!s.trim().isEmpty()) n++;
        } catch (Throwable t) {
            L.e("languages", t);
        }
        n = Math.max(1, n);
        L.d("pure mode: " + n + " language" + (n > 1 ? "s" : ""));
        return n;
    }
}
