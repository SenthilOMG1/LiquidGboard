package com.liquidglass.kb;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;

import java.util.List;

/**
 * "The keyboard closed by itself": one log line at start saying how the previous keyboard process ended
 * (crash, low memory, app update...). Android keeps that record; no text or stack trace is read from it.
 */
final class ExitNote {
    private ExitNote() {}

    private static boolean done;

    static void log(Context c) {
        if (done) return;
        done = true;
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        L.init(app);
        new Thread(() -> {
            try {
                ActivityManager am = app.getSystemService(ActivityManager.class);
                List<ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(null, 0, 3);
                for (ApplicationExitInfo e : l)
                    L.d("previous keyboard process ended: " + name(e.getReason()) + " status=" + e.getStatus() + " importance=" + e.getImportance()
                            + " " + (System.currentTimeMillis() - e.getTimestamp()) / 1000 + " s ago");
            } catch (Throwable t) {
                L.d("exit history unavailable: " + t.getClass().getSimpleName());
            }
        }, "lkb-exit").start();
    }

    private static String name(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_CRASH: return "crash";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "native crash";
            case ApplicationExitInfo.REASON_ANR: return "not responding";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "low memory";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "excessive resource use";
            case ApplicationExitInfo.REASON_SIGNALED: return "killed by signal";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "stopped by user";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "exited itself";
            default: return "reason " + reason;
        }
    }
}
