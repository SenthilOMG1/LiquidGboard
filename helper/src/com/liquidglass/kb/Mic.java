package com.liquidglass.kb;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * "The keyboard is listening": Android reports this app's own active recordings (no audio is read,
 * only whether a recording session exists). Rambler and normal voice typing both record in the
 * keyboard process, so this is the exact start/stop of dictation, whatever the UI looks like.
 */
final class Mic {
    private Mic() {}

    private static volatile boolean listening;
    private static boolean registered;
    private static Runnable onChange;

    static boolean listening() { return listening; }

    static void init(Context c, Runnable changed) {
        onChange = changed;
        if (registered) return;
        registered = true;
        try {
            final AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            Handler main = new Handler(Looper.getMainLooper());
            am.registerAudioRecordingCallback(new AudioManager.AudioRecordingCallback() {
                @Override public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                    set(configs != null && !configs.isEmpty());
                }
            }, main);
            List<AudioRecordingConfiguration> now = am.getActiveRecordingConfigurations();
            listening = now != null && !now.isEmpty();
        } catch (Throwable t) {
            L.e("mic watch", t);
        }
    }

    private static void set(boolean on) {
        if (on == listening) return;
        listening = on;
        L.d("mic " + (on ? "listening" : "stopped"));
        Runnable r = onChange;
        if (r != null) try { r.run(); } catch (Throwable ignored) {}
    }
}
