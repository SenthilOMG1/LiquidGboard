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

    private static final int FEW = 5;                        // Gboard writes many more than this on its first start; we once wrote three

    private static SharedPreferences found;

    /** Null while neither place has them (a new install that hasn't started properly yet). */
    static SharedPreferences get(Context c) {
        if (found != null) return found;
        Context app = c.getApplicationContext();
        SharedPreferences best = null;
        int most = FEW;
        for (Context at : new Context[]{app.createDeviceProtectedStorageContext(), app}) {
            try {
                SharedPreferences p = at.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
                int n = p.getAll().size();
                if (n > most) { most = n; best = p; }
            } catch (Throwable locked) {
                // the ordinary place before the first unlock
            }
        }
        return found = best;
    }
}
