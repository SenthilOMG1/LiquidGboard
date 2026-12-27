package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/**
 * Pure mode, part 11: the words this user starts messages with, for a bar that has nothing from Gboard yet
 * (its predictor needs a word before the cursor). Off until switched on in the settings.
 *
 * Kept: the first word of a message and how often, per keyboard language, in this app's private storage
 * (no backup, no network, never in the log). Nothing else of the text is kept, and only boxes made for
 * messages are looked at: no forms, names, logins, searches or incognito.
 */
final class PureOpeners {
    private PureOpeners() {}

    interface Answer { void got(String[] words, boolean empty); }

    private static final String FILE = "liquid_openers";
    private static final int READ = 64;                      // enough for a first word; more text than this isn't a fresh message
    private static final long SETTLE_MS = 350;               // Gboard writes a swiped or corrected word a moment after the finger is up

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Handler reader;
    private static EditorInfo box;
    private static boolean started;                          // this message began in an empty box, its first word isn't counted yet
    private static String pending;                           // all of the message so far, while that is one unfinished word
    private static Runnable check;
    private static long touchedAt;
    private static final long DELETED_MS = 800;              // a box that empties this soon after a touch was cleared with the delete key

    static EditorInfo box(Context c) {
        InputMethodService ims = GlassWindow.ims(c);
        return ims != null ? ims.getCurrentInputEditorInfo() : null;
    }

    static boolean on(Context c) { return Prefs.b(c, Prefs.PURE_LEARN); }

    /** Message boxes have room for several lines or say what they are; a form's fields don't. */
    static boolean allowed(int type, int options) {
        if (!PureField.words(type, options) || (options & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return false;
        switch (type & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE:
            case InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE: return true;
            case InputType.TYPE_TEXT_VARIATION_PERSON_NAME:
            case InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT:
            case InputType.TYPE_TEXT_VARIATION_PHONETIC: return false;
            default: return (type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        }
    }

    /** What to offer in this box now. {@code fresh}: the box just opened. Answers on the main thread, at once when there is nothing to read. */
    static void ask(Context c, String lang, boolean fresh, Answer a) {
        EditorInfo e = enter(c);
        if (fresh) pending = null;
        if (e == null || !on(c) || !allowed(e.inputType, e.imeOptions)) { a.got(null, false); return; }
        boolean deleting = Haptics.fingerDown() || SystemClock.uptimeMillis() - touchedAt < DELETED_MS;
        read(c, e, text -> {
            learn(c, lang, text, deleting);
            boolean empty = text != null && text.isEmpty();
            boolean capital = (e.inputType & (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)) != 0;
            a.got(empty ? OpenerWords.top(saved(c, lang), lang, capital) : null, empty);
        });
    }

    /** A finger went down on the keyboard or left it. */
    static void touched(Context c) {
        touchedAt = SystemClock.uptimeMillis();
        if (!started && !PureIdle.showing()) return;
        EditorInfo e = enter(c);
        if (e == null || !on(c) || !allowed(e.inputType, e.imeOptions)) return;
        if (check != null) MAIN.removeCallbacks(check);
        check = () -> {
            check = null;
            if (box(c) == e) read(c, e, text -> { learn(c, PureIdle.language(c), text, true); PureIdle.typed(text); });
        };
        MAIN.postDelayed(check, SETTLE_MS);
    }

    /** Another box: whatever was going on in the last one is over. Apps also start the same box again mid-word. */
    private static EditorInfo enter(Context c) {
        EditorInfo e = box(c);
        if (e == box) return e;
        boolean same = e != null && box != null && e.fieldId == box.fieldId && e.packageName != null && e.packageName.equals(box.packageName);
        box = e;
        if (!same) { started = false; pending = null; }
        return e;
    }

    private interface Text { void got(String all); }

    /** Off the main thread: a hanging app must not hang the keyboard. Null: the app wouldn't say. */
    private static void read(Context c, EditorInfo e, Text t) {
        InputMethodService ims = GlassWindow.ims(c);
        InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
        if (ic == null) { t.got(null); return; }
        if (reader == null) {
            HandlerThread h = new HandlerThread("openers");
            h.start();
            reader = new Handler(h.getLooper());
        }
        reader.post(() -> {
            String s = null;
            try {
                CharSequence b = ic.getTextBeforeCursor(READ, 0), a = ic.getTextAfterCursor(1, 0);
                if (b != null && a != null) s = b.length() == 0 && a.length() > 0 ? null : b.toString();
            } catch (Throwable ignored) {}
            String all = s;
            MAIN.post(() -> t.got(box(c) == e ? all : null));
        });
    }

    /** {@code typing}: right after a touch. A box that empties without one was sent, not deleted. */
    private static void learn(Context c, String lang, String text, boolean typing) {
        if (text == null) return;
        if (text.isEmpty()) {
            if (!typing && pending != null) count(c, lang, pending);
            pending = null;
            started = true;
            return;
        }
        if (!started) return;
        if (text.length() >= READ) { started = false; pending = null; return; }
        String w = OpenerWords.first(text, lang);
        if (!OpenerWords.complete(text)) { pending = w; return; }
        if (w != null) count(c, lang, w);
        started = false;
        pending = null;
    }

    private static SharedPreferences store(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String saved(Context c, String lang) {
        try { return store(c).getString(lang, ""); } catch (Throwable locked) { return ""; }     // before the first unlock
    }

    private static void count(Context c, String lang, String word) {
        try {
            store(c).edit().putString(lang, OpenerWords.add(saved(c, lang), word)).apply();
            L.d("pure mode: learned a first word");
        } catch (Throwable ignored) {}
    }

    static void forget(Context c) {
        started = false;
        pending = null;
        try { store(c).edit().clear().commit(); } catch (Throwable t) { L.e("forget first words", t); }
    }
}
