package com.liquidglass.kb;

import android.content.Context;

import java.util.Arrays;
import java.util.HashSet;

/**
 * Pure mode, part 1: the rows and keys Gboard itself can leave out.
 *
 * Hooked into Gboard's own settings reader (every on/off setting is read through one method). While
 * Pure mode is on, the settings below read as off. Nothing is written: Gboard's saved settings stay
 * exactly as the user left them and count again the moment Pure mode is switched off.
 */
public final class PurePrefs {
    private PurePrefs() {}

    /** The number row in password fields ("enable_number_row_in_password") stays the user's choice. */
    private static final HashSet<String> OFF = new HashSet<>(Arrays.asList(
            "enable_number_row", "enable_secondary_digits", "enable_secondary_symbols",
            "show_comma_key", "show_period_key", "show_emoji_switch_key", "show_language_switch_key"));

    /** Hook: true = Gboard sees this setting as off. Runs for every setting read: fast, never throws. */
    public static boolean off(String key) {
        try {
            if (key == null) return false;
            boolean words = "show_suggestions".equals(key);
            if (!words && !OFF.contains(key)) return false;
            Context c = Flags.context();
            if (!on(c)) return false;
            if (words) return !Prefs.b(c, Prefs.PURE_WORDS);
            return !"show_emoji_switch_key".equals(key) || NavKeys.carriesEmoji(c);   // no bar to hold it: the key stays
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean on(Context c) {
        return c != null && Prefs.b(c, Prefs.PURE);
    }
}
