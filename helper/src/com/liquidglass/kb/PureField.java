package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;

/**
 * Pure mode, part 8: does this text box get the suggestion bar? Told by what the app says the box is for,
 * never by what is in the bar, so the keyboard keeps one height for as long as the user is in the box.
 */
final class PureField {
    private PureField() {}

    static final int SMART = 0, ALWAYS = 1, NEVER = 2;

    private static EditorInfo known;
    private static boolean open = true;

    /** {@link #SMART}, {@link #ALWAYS} or {@link #NEVER}. Before this setting existed there was only an on/off switch. */
    static int mode(Context c) {
        int m = Prefs.i(c, Prefs.PURE_BAR);
        if (m >= SMART && m <= NEVER) return m;
        return Prefs.b(c, Prefs.PURE_WORDS) ? SMART : NEVER;
    }

    /** Writes the old switch's meaning into the new setting, so the settings page shows what really applies. */
    static void migrate(SharedPreferences sp) {
        if (sp.contains(Prefs.PURE_BAR)) return;
        sp.edit().putInt(Prefs.PURE_BAR, sp.getBoolean(Prefs.PURE_WORDS, true) ? SMART : NEVER).apply();
    }

    /** Runs before every frame: the box is only looked at again when Android hands the keyboard a new one. */
    static boolean wantsBar(Context c) {
        int m = mode(c);
        if (m != SMART) return m == ALWAYS;
        InputMethodService ims = GlassWindow.ims(c);
        EditorInfo e = ims != null ? ims.getCurrentInputEditorInfo() : null;
        if (e == null || e == known) return open;
        known = e;
        open = words(e.inputType, e.imeOptions);
        L.d("pure mode: box type 0x" + Integer.toHexString(e.inputType) + " options 0x" + Integer.toHexString(e.imeOptions)
                + " of " + e.packageName + (open ? ": bar" : ": no bar"));
        return open;
    }

    /** A box for a web or mail address: nobody types emoji there. */
    static boolean address(Context c) {
        InputMethodService ims = GlassWindow.ims(c);
        EditorInfo e = ims != null ? ims.getCurrentInputEditorInfo() : null;
        if (e == null || (e.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        int v = e.inputType & InputType.TYPE_MASK_VARIATION;
        return v == InputType.TYPE_TEXT_VARIATION_URI || v == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || v == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
    }

    /** A box for writing sentences in, as opposed to looking something up or filling something in. */
    static boolean words(int type, int options) {
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;   // numbers, dates, a terminal's raw keys
        if ((type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) return false;
        switch (type & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_URI:
            case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_FILTER:
                return false;
            default:
        }
        return (options & EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_SEARCH;
    }
}
