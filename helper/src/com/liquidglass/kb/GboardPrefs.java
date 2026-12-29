package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Gboard's own settings. It keeps them in the storage that can be read before the phone is unlocked the first time;
 * the ordinary place holds a file of the same name that Gboard never looks at.
 */
final class GboardPrefs {
    private GboardPrefs() {}

    static final String LANGUAGES = "enabled_input_method_entries";

    private static SharedPreferences found;

    /** Null when neither place has them yet (a new install before its setup). */
    static SharedPreferences get(Context c) {
        if (found != null) return found;
        Context app = c.getApplicationContext();
        for (Context at : new Context[]{app.createDeviceProtectedStorageContext(), app}) {
            try {
                SharedPreferences p = at.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
                if (p.contains(LANGUAGES)) return found = p;
            } catch (Throwable locked) {
                // the ordinary place before the first unlock
            }
        }
        return null;
    }
}
