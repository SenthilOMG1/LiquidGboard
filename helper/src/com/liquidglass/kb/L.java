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

    private static android.os.Handler io;

    /** Never blocks the caller: the write happens on a background thread. */
    private static int lines;

    public static void d(String msg) {
        if (Glass.DEBUG_TREES) Log.i("LiquidKb", msg);
        if (file == null) return;
        String ts;
        try { synchronized (FMT) { ts = FMT.format(new Date()); } } catch (Throwable t) { ts = "?"; }
        final String line = ts + " " + msg + "\n";
        synchronized (L.class) {
            if (io == null) {
                android.os.HandlerThread t = new android.os.HandlerThread("lkb-log");
                t.start();
                io = new android.os.Handler(t.getLooper());
            }
        }
        io.post(new Runnable() {
            @Override public void run() {
                try {
                    if (++lines % 200 == 0 && file.length() > 512 * 1024) file.delete(); // keep it small
                } catch (Throwable ignored) {}
                try (FileWriter w = new FileWriter(file, true)) {
                    w.write(line);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    public static void e(String msg, Throwable t) {
        d(msg + ": " + Log.getStackTraceString(t));
    }
}
