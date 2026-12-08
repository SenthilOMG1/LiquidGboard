package com.liquidgboard.installer;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Update in the app: the newest installer is downloaded from the GitHub release and installed over
 * this one (Android shows its own "update this app?" confirmation). Before anything is installed
 * the download must be this same app, signed with this same key, and newer: anything else is
 * deleted and the browser fallback opens instead. Only the public release file is fetched.
 */
final class SelfUpdate {
    private SelfUpdate() {}

    static final String APK = "https://github.com/SenthilOMG1/LiquidGboard/releases/latest/download/LiquidGboard-Installer.apk";
    private static final String ACTION = "com.liquidgboard.installer.SELF_UPDATE_STATUS";
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static volatile boolean running;

    /** Download, verify and install. {@code status} shows progress; failures fall back to the browser. */
    static void start(final Activity a, final TextView status) {
        if (running) return;
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            status.setText("Allow this installer to install apps, then tap again.");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (Throwable ignored) {}
            return;
        }
        running = true;
        final Handler main = new Handler(Looper.getMainLooper());
        final Context app = a.getApplicationContext();
        status.setText("Downloading the update…");
        new Thread(() -> {
            File apk = new File(app.getCacheDir(), "update/LiquidGboard-Installer.apk");
            try {
                download(apk, pct -> main.post(() -> status.setText("Downloading the update… " + pct + " %")));
                String bad = verify(app, apk);
                if (bad != null) throw new SecurityException(bad);
                main.post(() -> status.setText("Installing the update…"));
                install(app, apk, main, status, a);
            } catch (Throwable t) {
                apk.delete();
                running = false;
                main.post(() -> fail(a, status, t));
            }
        }, "lgb-self-update").start();
    }

    private interface Progress { void at(int pct); }

    private static void download(File out, Progress p) throws Exception {
        out.getParentFile().mkdirs();
        HttpURLConnection c = (HttpURLConnection) new URL(APK).openConnection();   // https -> https redirects to GitHub's file host are followed
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "LiquidGboard-Installer");
            if (c.getResponseCode() != 200) throw new java.io.IOException("download failed (HTTP " + c.getResponseCode() + ")");
            long total = c.getContentLengthLong();
            if (total > MAX_BYTES) throw new java.io.IOException("download too large");
            long got = 0;
            int last = -1;
            try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(out)) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = in.read(b)) > 0) {
                    got += n;
                    if (got > MAX_BYTES) throw new java.io.IOException("download too large");
                    o.write(b, 0, n);
                    int pct = total > 0 ? (int) (got * 100 / total) : -1;
                    if (pct >= 0 && pct != last) { last = pct; p.at(pct); }
                }
            }
            if (total > 0 && got != total) throw new java.io.IOException("download incomplete");
        } finally {
            c.disconnect();
        }
    }

    /** null = safe to install; otherwise why not. */
    @SuppressWarnings("deprecation")
    private static String verify(Context c, File apk) throws Exception {
        PackageManager pm = c.getPackageManager();
        PackageInfo dl = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (dl == null) return "the download is not a valid app";
        if (!c.getPackageName().equals(dl.packageName)) return "the download is a different app";
        PackageInfo me = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (dl.getLongVersionCode() <= me.getLongVersionCode()) return "already up to date";
        if (dl.signingInfo == null || me.signingInfo == null) return "the download's signature could not be read";
        if (!sameSigners(me.signingInfo.getApkContentsSigners(), dl.signingInfo.getApkContentsSigners()))
            return "the download is not signed with LiquidGboard's key";
        return null;
    }

    private static boolean sameSigners(Signature[] a, Signature[] b) throws Exception {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return false;
        String[] x = digests(a), y = digests(b);
        Arrays.sort(x);
        Arrays.sort(y);
        return Arrays.equals(x, y);
    }

    private static String[] digests(Signature[] s) throws Exception {
        String[] out = new String[s.length];
        for (int i = 0; i < s.length; i++) {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s[i].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte v : d) sb.append(String.format("%02x", v));
            out[i] = sb.toString();
        }
        return out;
    }

    private static void install(final Context c, final File apk, final Handler main, final TextView status, final Activity a) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        sp.setSize(apk.length());
        final int id = pi.createSession(sp);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                if (i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != id) return;
                int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    // only Android's own install confirmation, and only for a session of ours: on
                    // Android 12 this receiver is reachable by other apps, so the nested intent is checked
                    Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    boolean ok = confirm != null && ownSession(x, id) && systemActivity(x, confirm);
                    if (ok) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try { x.startActivity(confirm); return; } catch (Throwable ignored) {}
                    }
                    try { x.unregisterReceiver(this); } catch (Throwable ignored) {}
                    try { x.getPackageManager().getPackageInstaller().abandonSession(id); } catch (Throwable ignored) {}
                    running = false;
                    apk.delete();
                    status.setText("Android didn't open the update confirmation. Tap the button to try again.");
                    return;
                }
                try { x.unregisterReceiver(this); } catch (Throwable ignored) {}
                running = false;
                apk.delete();
                if (st == PackageInstaller.STATUS_SUCCESS) status.setText("Updated. Reopen the installer and repatch your keyboard.");
                else {
                    String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    fail(a, status, new Exception(st == PackageInstaller.STATUS_FAILURE_ABORTED ? "update cancelled" : msg != null ? msg : "status " + st));
                }
            }
        };
        IntentFilter f = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else c.registerReceiver(r, f);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                s.fsync(out);
            }
            Intent cb = new Intent(ACTION).setPackage(c.getPackageName());
            PendingIntent pend = PendingIntent.getBroadcast(c, id, cb, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(pend.getIntentSender());
        } catch (Throwable t) {
            try { c.unregisterReceiver(r); } catch (Throwable ignored) {}
            try { pi.abandonSession(id); } catch (Throwable ignored) {}
            throw t;
        }
    }

    private static boolean ownSession(Context c, int id) {
        try {
            PackageInstaller.SessionInfo si = c.getPackageManager().getPackageInstaller().getSessionInfo(id);
            return si != null && c.getPackageName().equals(si.getInstallerPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    /** The intent opens a system app's activity (the package installer's confirmation). */
    private static boolean systemActivity(Context c, Intent i) {
        try {
            android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(i, 0);
            return ri != null && ri.activityInfo != null
                    && (ri.activityInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void fail(Activity a, TextView status, Throwable t) {
        String why = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        if ("already up to date".equals(why) || "update cancelled".equals(why)) { status.setText("Update: " + why + "."); return; }
        status.setText("In-app update failed (" + why + "). Opening the download page instead.");
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Updates.DOWNLOAD))); } catch (Throwable ignored) {}
    }
}
