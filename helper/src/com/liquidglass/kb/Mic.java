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

    /** Something is recording, whatever app and kind it is. */
    static boolean recording() { return recording; }

    /** When a recording of any kind was last seen running, in uptime. */
    static long heardAt() { return heardAt; }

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
            set(dictating(am.getActiveRecordingConfigurations()));   // same rule as every later change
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
        recording = configs != null && !configs.isEmpty();
        if (!recording) return false;
        heardAt = android.os.SystemClock.uptimeMillis();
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

    private static long heardAt, stoppedAt, expectedAt;
    private static boolean recording;
    private static boolean foreign;   // a speech session that started without the keyboard: not ours

    /**
     * Only the keyboard's own dictation counts. Android anonymises whose recording it is, but Gboard's
     * dictation always starts from a tap on the keyboard (its mic key): a speech session that starts
     * within START_MS of a keyboard touch is ours, and so is one restarting right after ours stopped
     * (the recogniser pauses between phrases). Another app's assistant or voice note, started while
     * the keyboard sat untouched, no longer lights the AI glow or plays the voice haptic.
     */
    private static final long START_MS = 3000, RESUME_MS = 2000;

    /** One of our own voice buttons was pressed: they lie outside Gboard's keys, so no touch on a key was noted. */
    static void expect() { expectedAt = android.os.SystemClock.uptimeMillis(); }

    private static void set(boolean speech) {
        long now = android.os.SystemClock.uptimeMillis();
        boolean on = speech;
        if (speech && !listening) {
            boolean touched = now - Math.max(Haptics.lastKeyboardTouchAt(), expectedAt) < START_MS;
            boolean resumed = stoppedAt != 0 && now - stoppedAt < RESUME_MS;
            on = touched || resumed;
            if (!on && !foreign) L.d("speech session not started from the keyboard: ignored");
            foreign = !on;
        }
        if (!speech) foreign = false;
        if (on == listening) return;
        if (!on) stoppedAt = now;
        listening = on;
        L.d("mic " + (on ? "listening" : "stopped"));
        Runnable r = onChange;
        if (r != null) try { r.run(); } catch (Throwable ignored) {}
    }
}
