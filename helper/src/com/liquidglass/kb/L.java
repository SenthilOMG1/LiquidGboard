package com.liquidglass.kb;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Log to Android/data/com.liquidglass.keyboard/files/lkb.log (Honor drops app logcat output).
 * Read it with: rish -c 'cat /sdcard/Android/data/com.liquidglass.keyboard/files/lkb.log'
 */
public final class L {
    private static File file;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private L() {}

    public static void init(Context c) {
        if (file != null) return;
        try {
            File dir = c.getApplicationContext().getExternalFilesDir(null);
            if (dir == null) return;
            file = new File(dir, "lkb.log");
            if (file.length() > 512 * 1024) file.delete();
        } catch (Throwable ignored) {
        }
    }

    private static final int MAX_FILE = 512 * 1024, MAX_PENDING = 64 * 1024;

    private static android.os.Handler io;
    private static StringBuilder pending = new StringBuilder();   // lines waiting for the writer
    private static int dropped;                                   // lines refused while the storage was stalled

    /** Never blocks the caller: lines queue here and one background write takes them all. */
    public static void d(String msg) {
        if (Glass.DEBUG_TREES) Log.i("LiquidKb", msg);
        if (file == null) return;
        String ts;
        try { synchronized (FMT) { ts = FMT.format(new Date()); } } catch (Throwable t) { ts = "?"; }
        synchronized (L.class) {
            if (io == null) {
                android.os.HandlerThread t = new android.os.HandlerThread("lkb-log");
                t.start();
                io = new android.os.Handler(t.getLooper());
            }
            if (pending.length() > MAX_PENDING) { dropped++; return; }
            boolean first = pending.length() == 0;   // otherwise a write is already on its way
            pending.append(ts).append(' ').append(msg).append('\n');
            if (first) io.post(L::write);
        }
    }

    private static void write() {
        String batch;
        synchronized (L.class) {
            if (dropped > 0) pending.append("(").append(dropped).append(" log lines dropped: slow storage)\n");
            dropped = 0;
            batch = pending.toString();
            pending = new StringBuilder();
        }
        try {
            if (file.length() > MAX_FILE) file.delete();   // keep it small
        } catch (Throwable ignored) {}
        try (FileWriter w = new FileWriter(file, true)) {
            w.write(batch);
        } catch (Throwable ignored) {
        }
    }

    public static void e(String msg, Throwable t) {
        d(msg + ": " + Log.getStackTraceString(t));
    }
}
