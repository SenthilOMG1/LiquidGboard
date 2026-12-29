package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * What our own voice buttons start. Gboard has one event for standard voice typing and another for Rambler, and its
 * own microphone sends the one picked in its Voice typing settings; ours do the same.
 */
final class VoiceStart {
    private VoiceStart() {}

    private static final String CHOICE = "enable_jetson";    // Gboard's own setting: true = Rambler, false or missing = Standard
    /** Rambler says nothing when it can't run in this text box or language; its first start after a restart takes a moment. */
    private static final long ANSWER_MS = 2500;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable waiting;

    static boolean start(Context c) {
        if (waiting != null) MAIN.removeCallbacks(waiting);
        waiting = null;
        Mic.expect();
        boolean busy = Mic.recording() || GlassHeader.ramblerShowing();     // this press ends a session
        if (!rambler(c)) return GboardEvents.voice(c);
        if (!GboardEvents.rambler(c)) return GboardEvents.voice(c);
        L.d("voice button: Rambler" + (busy ? ", was on" : ""));
        if (busy) return true;
        final long asked = SystemClock.uptimeMillis();
        waiting = () -> {
            waiting = null;
            InputMethodService ims = GlassWindow.ims(c);
            if (Mic.heardAt() >= asked || GlassHeader.ramblerShowing() || ims == null || !ims.isInputViewShown()) return;
            L.d("voice button: no answer from Rambler, standard voice typing instead");
            Mic.expect();
            GboardEvents.voice(c);
        };
        MAIN.postDelayed(waiting, ANSWER_MS);
        return true;
    }

    private static boolean rambler(Context c) {
        try {
            if (!Prefs.b(c, Prefs.RAMBLER)) return false;
            SharedPreferences p = GboardPrefs.get(c);
            return p != null && p.getBoolean(CHOICE, false);
        } catch (Throwable t) {
            L.e("voice choice", t);
            return false;
        }
    }
}
