package com.liquidgboard.installer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Update check: the installer (never the keyboard) asks GitHub for the latest release, on open and
 * once a day in the background, and shows a notification when a newer installer is out. Repatching
 * with the new installer brings the new features to the keyboard. Only the public release list is
 * read; nothing about the phone or the user is sent.
 */
public final class Updates extends JobService {
    static final String RELEASES = "https://api.github.com/repos/SenthilOMG1/LiquidGboard/releases/latest";
    static final String DOWNLOAD = "https://github.com/SenthilOMG1/LiquidGboard/releases/latest";
    private static final int JOB = 4021;
    private static final String CHANNEL = "updates";

    /** Latest release: {versionName, notes}, or null (offline, rate limited, no release). */
    static String[] latest() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(RELEASES).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "LiquidGboard-Installer");
            if (c.getResponseCode() != 200) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0 && out.size() < 512 * 1024) out.write(b, 0, n);
            }
            JSONObject j = new JSONObject(out.toString("UTF-8"));
            String tag = j.optString("tag_name", "");
            int v = tag.lastIndexOf('v');
            String ver = v >= 0 ? tag.substring(v + 1) : tag;
            return ver.isEmpty() ? null : new String[]{ver, j.optString("body", "")};
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** "1.10" > "1.9": numeric, part by part. */
    static boolean newer(String remote, String local) {
        if (remote == null || local == null) return false;
        String[] a = remote.split("\\."), b = local.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? num(a[i]) : 0, y = i < b.length ? num(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Throwable t) { return 0; }
    }

    static String installed(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Throwable t) { return "0"; }
    }

    /** Daily background check (needs a network, battery-friendly). Idempotent. */
    static void schedule(Context c) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null || js.getPendingJob(JOB) != null) return;
            js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, Updates.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(24L * 60 * 60 * 1000)
                    .setPersisted(true)
                    .build());
        } catch (Throwable ignored) {}
    }

    @Override public boolean onStartJob(final JobParameters p) {
        new Thread(() -> {
            String[] l = latest();
            if (l != null && newer(l[0], installed(this))) notifyOnce(this, l[0]);
            jobFinished(p, false);
        }, "lgb-update").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) {
        return true;
    }

    /** One notification per new version. */
    static void notifyOnce(Context c, String ver) {
        try {
            SharedPreferences sp = c.getSharedPreferences("updates", MODE_PRIVATE);
            if (ver.equals(sp.getString("notified", null))) return;
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return;
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            nm.notify(1, new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("LiquidGboard update available")
                    .setContentText("Installer " + ver + " is out: tap to update and repatch your keyboard")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
            sp.edit().putString("notified", ver).apply();
        } catch (Throwable ignored) {}
    }
}
