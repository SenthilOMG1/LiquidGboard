package com.liquidglass.kb;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * "The keyboard is listening": Android reports active recording sessions (no audio is read, only
 * that a session exists and its source). Speech-recognition sessions = dictation (Rambler / voice
 * typing), whatever the UI looks like.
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
                    set(dictating(configs));
                }
            }, main);
            listening = dictating(am.getActiveRecordingConfigurations());
        } catch (Throwable t) {
            L.e("mic watch", t);
        }
    }

    private static String lastSources = "";

    /**
     * Speech capture only. The callback reports every app's recordings (anonymised), so a screen
     * recorder with its mic on looked like dictation and lit the AI glow. Voice typing records as
     * VOICE_RECOGNITION (or UNPROCESSED); screen recorders use MIC / CAMCORDER / REMOTE_SUBMIX.
     */
    private static boolean dictating(List<AudioRecordingConfiguration> configs) {
        if (configs == null || configs.isEmpty()) return false;
        boolean speech = false;
        StringBuilder src = new StringBuilder();
        for (AudioRecordingConfiguration c : configs) {
            int s = c.getClientAudioSource();
            src.append(s).append(' ');
            if (s == android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION
                    || s == android.media.MediaRecorder.AudioSource.UNPROCESSED) speech = true;
        }
        String now = src.toString().trim();
        if (!now.equals(lastSources)) { lastSources = now; L.d("recording sources [" + now + "] speech=" + speech); }
        return speech;
    }

    private static void set(boolean on) {
        if (on == listening) return;
        listening = on;
        L.d("mic " + (on ? "listening" : "stopped"));
        Runnable r = onChange;
        if (r != null) try { r.run(); } catch (Throwable ignored) {}
    }
}
