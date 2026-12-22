package com.liquidglass.kb;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.File;

/**
 * Honor iAware / UniPerf scheduling boost for the keyboard's UI thread and RenderThread while it
 * animates — the same call SystemUI makes for its own animations (SystemUIUniPerf: event 4482,
 * "targetPid=<tid>", payload 0 = start, -1 = stop, auto-stop after 5 s).
 * If the system refuses (not whitelisted), it is disabled after the first attempt.
 */
final class Perf {
    private static final int EVENT_ANIM_BOOST = 4482;
    private static Object uni;
    private static java.lang.reflect.Method event;
    private static boolean tried, on;
    private static volatile boolean disabled;   // written on the worker, read on the UI thread
    private static Boolean present;             // UI thread: the UniPerf class exists at all (no binder call)
    private static String[] targets;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Runnable STOP = new Runnable() {
        @Override public void run() {
            on = false;
            if (disabled) return;                       // its worker is gone
            bg().post(new Runnable() { @Override public void run() { send(-1); } });
        }
    };

    private Perf() {}

    /** Keep the boost alive for the next {@code ms} milliseconds. */
    private static Handler bg;
    private static long stopAt;

    private static Handler bg() {
        if (bg == null) {
            android.os.HandlerThread t = new android.os.HandlerThread("lkb-perf");
            t.start();
            bg = new Handler(t.getLooper());
        }
        return bg;
    }

    static void hold(long ms) {
        if (disabled) return;
        if (present == null) {                          // not an Honor phone: no worker thread at all
            try { Class.forName("com.hihonor.android.iawareperf.UniPerfEx", false, Perf.class.getClassLoader()); present = true; }
            catch (Throwable t) { present = false; }
            if (!present) { disabled = true; return; }
        }
        long now = android.os.SystemClock.uptimeMillis();
        long until = now + Math.min(ms, 4500);
        if (!on) {
            on = true;
            bg().post(new Runnable() { @Override public void run() { send(0); } });   // binder calls: never on the key path
        } else if (until - stopAt < 100) {
            return;                                                  // timer already covers it
        }
        stopAt = until;
        H.removeCallbacks(STOP);
        H.postDelayed(STOP, until - now);
    }

    private static void send(int payload) {
        try {
            if (!tried) {
                tried = true;
                Class<?> c = Class.forName("com.hihonor.android.iawareperf.UniPerfEx");
                uni = c.getMethod("getInstance").invoke(null);
                event = c.getMethod("uniPerfEvent", int.class, String.class, int[].class);
                targets = new String[]{"targetPid=" + Process.myPid(), "targetPid=" + renderThreadTid()};
            }
            if (uni == null) { off(); return; }
            int ret = 0;
            for (String t : targets) ret |= (Integer) event.invoke(uni, EVENT_ANIM_BOOST, t, new int[]{payload});
            if (payload == 0 && !logged) {
                logged = true;
                L.d("uniperf boost " + java.util.Arrays.toString(targets) + " ret=" + ret);
                if (ret < 0) off();
            }
        } catch (Throwable t) {
            L.d("uniperf unavailable: " + t.getClass().getSimpleName());
            off();
        }
    }

    /** Refused for good (on the worker): stop asking, and let the worker thread end. */
    private static void off() {
        disabled = true;
        Looper l = Looper.myLooper();
        if (l != null && l != Looper.getMainLooper()) l.quitSafely();
    }

    private static boolean logged;

    private static int renderThreadTid() {
        try {
            File[] tasks = new File("/proc/self/task").listFiles();
            if (tasks != null) for (File f : tasks) {
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(new File(f, "comm")))) {
                    String n = r.readLine();
                    if (n != null && n.trim().equals("RenderThread")) return Integer.parseInt(f.getName());
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return Process.myPid();
    }
}
