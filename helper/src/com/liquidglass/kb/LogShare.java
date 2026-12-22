package com.liquidglass.kb;

import android.app.Activity;

/** Device info and the log export (a private file, shared to the app you pick with a read grant). */
final class LogShare {
    private LogShare() {}

    static String deviceInfo(Activity act) {
        String gboard = "?";
        try { gboard = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName; } catch (Throwable ignored) {}
        return "LiquidGboard " + SettingsActivity.VERSION + "\n"
                + "Built from Gboard " + gboard + "\n"
                + "Device " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n"
                + "Android " + android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")\n"
                + "Build " + android.os.Build.DISPLAY + "\n"
                + "Honor glass " + HonorGlass.available();
    }

    /**
     * The log goes out as a FILE: sending up to 200 KB as message text failed silently (the share
     * sheet re-parcels the intent past Binder's limit) or flooded chat apps. The file is private
     * (files/share_content/lkb, exposed by Gboard's own FileProvider as "content/"): only the app the
     * user picks gets to read it, once. Nothing is left in Downloads when the chooser is cancelled
     * (audit #79); saving it there is the share sheet's own "save to Files" choice.
     */
    static void share(final Activity act) {
        final android.content.Context app = act.getApplicationContext();
        new Thread(() -> {
            String info = deviceInfo(act);
            byte[] body;
            try {
                java.io.File f = new java.io.File(app.getExternalFilesDir(null), "lkb.log");
                if (f.exists()) {
                    long len = f.length(), skip = Math.max(0, len - 512 * 1024);
                    try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
                        r.seek(skip);
                        body = new byte[(int) (len - skip)];
                        r.readFully(body);
                    }
                } else {
                    body = "(no log yet: use the keyboard first)".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (Throwable t) {
                body = ("(log unreadable: " + t.getClass().getSimpleName() + ")").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            android.net.Uri uri = null;
            java.io.File out = null;
            try {
                String name = "LiquidGboard-log-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".txt";
                java.io.File dir = new java.io.File(new java.io.File(app.getFilesDir(), "share_content"), "lkb");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("no share dir");
                java.io.File[] old = dir.listFiles();
                if (old != null) for (java.io.File f : old) f.delete();          // only the newest export is kept
                out = new java.io.File(dir, name);
                try (java.io.OutputStream o = new java.io.FileOutputStream(out)) {
                    o.write((info + "\n\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    o.write(body);
                }
                // FileProvider's URI for files/share_content/lkb/<name> under the "content" root
                uri = new android.net.Uri.Builder().scheme("content").authority(app.getPackageName() + ".fileprovider")
                        .appendPath("content").appendPath("lkb").appendPath(name).build();
            } catch (Throwable t) {
                L.e("log export", t);
                if (out != null) out.delete();                                   // never leave a partial export
                uri = null;
            }
            final android.net.Uri u = uri;
            final String tail = new String(body, Math.max(0, body.length - 48 * 1024), Math.min(body.length, 48 * 1024), java.nio.charset.StandardCharsets.UTF_8);
            act.runOnUiThread(() -> {
                try {
                    android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "LiquidGboard log");
                    if (u != null) {
                        i.putExtra(android.content.Intent.EXTRA_STREAM, u)
                                .putExtra(android.content.Intent.EXTRA_TEXT, info)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        i.setClipData(android.content.ClipData.newRawUri("LiquidGboard log", u));   // grant survives the chooser
                    } else {
                        i.putExtra(android.content.Intent.EXTRA_TEXT, info + "\n\n" + tail);   // no file: a small text tail
                    }
                    act.startActivity(android.content.Intent.createChooser(i, "Share LiquidGboard log"));
                } catch (Throwable t) {
                    L.e("log share", t);
                    android.widget.Toast.makeText(act, "Couldn't share the log", android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }, "lkb-log-share").start();
    }
}
