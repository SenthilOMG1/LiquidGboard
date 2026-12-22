package com.liquidgboard.installer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;

/**
 * Android's answer to "install the keyboard": confirm first, installed, or failed.
 *
 * Declared in the manifest and not exported, so it is delivered even when the installer's screen (or its
 * whole process) is gone, and no other app can reach it. The running session is kept on disk: whatever
 * happened while the screen was away is picked up by the next one ({@link #resume}).
 */
public final class InstallResult extends BroadcastReceiver {
    private static final String PREFS = "install", SESSION = "session", CONFIRM = "confirm", GBOARD = "gboard", KEYBOARD = "keyboard";
    private static final String CHANNEL = "install";
    private static final int NOTE = 41;

    /** The callback for one session. Explicit to this receiver; Android adds the result to it. */
    static PendingIntent callback(Context c, int session) {
        return PendingIntent.getBroadcast(c, session, new Intent(c, InstallResult.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int session(Context c) {
        return prefs(c).getInt(SESSION, -1);
    }

    /** A session was created: remembered with what it is built from, until its result arrives. */
    static void begin(Context c, int session, String gboardVersion, String keyboardVersion) {
        prefs(c).edit().clear().putInt(SESSION, session).putString(GBOARD, gboardVersion).putString(KEYBOARD, keyboardVersion).commit();
    }

    /** Forget the session and give its storage back (Android ignores this for a finished one). */
    static void abandon(Context c) {
        int id = session(c);
        prefs(c).edit().clear().commit();
        if (id >= 0) try { c.getPackageManager().getPackageInstaller().abandonSession(id); } catch (Throwable ignored) {}
        hideNote(c);
    }

    /**
     * The screen is showing (again): a confirmation that came while it was away, or null.
     * {@code building}: this process is still building or installing; otherwise a session that Android
     * never got (the process died half way) is cleaned up.
     */
    static Intent resume(Context c, boolean building) {
        int id = session(c);
        if (id < 0) return null;
        hideNote(c);
        PackageInstaller.SessionInfo info = null;
        try { info = c.getPackageManager().getPackageInstaller().getSessionInfo(id); } catch (Throwable ignored) {}
        String saved = prefs(c).getString(CONFIRM, null);
        if (saved != null && info != null) {
            prefs(c).edit().remove(CONFIRM).commit();       // shown once: a second prompt would be stale
            try {
                Intent confirm = Intent.parseUri(saved, Intent.URI_INTENT_SCHEME);
                if (InstallAuth.systemConfirm(c, confirm)) return confirm;
            } catch (Throwable ignored) {}
            abandon(c);
            return null;
        }
        if (!building && (info == null || !info.isCommitted())) abandon(c);
        return null;
    }

    @Override public void onReceive(Context c, Intent i) {
        int id = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2);
        if (id != session(c)) return;            // an older, abandoned session
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        MainActivity screen = MainActivity.live();
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (!InstallAuth.systemConfirm(c, confirm)) {
                abandon(c);
                MainActivity.finished(c, "\n✗ Android didn't offer its install confirmation. Tap Install to try again.");
                return;
            }
            if (screen != null && screen.confirm(confirm)) return;
            // apps can't open screens from the background: kept for the next time ours is opened
            prefs(c).edit().putString(CONFIRM, confirm.toUri(Intent.URI_INTENT_SCHEME)).commit();
            MainActivity.report("Almost done: come back to the installer to confirm the install.");
            note(c, "LiquidGboard is built", "Tap to confirm the install.");
            return;
        }
        SharedPreferences p = prefs(c);
        String gboard = p.getString(GBOARD, ""), keyboard = p.getString(KEYBOARD, "");
        p.edit().clear().commit();
        hideNote(c);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            c.getSharedPreferences("built", Context.MODE_PRIVATE).edit().putString("keyboard", keyboard).putString("gboard", gboard).commit();
            MainActivity.finished(c, "\n✓ LiquidGboard installed.\nNext: turn it on in keyboard settings, then switch to it (buttons below).\n"
                    + "If you like it, a ⭐ on GitHub helps other people find it.");
            return;
        }
        String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        String text = status == PackageInstaller.STATUS_FAILURE_ABORTED ? "\nInstall cancelled. Nothing was changed."
                : "\n✗ Install failed: " + (msg != null ? msg : "status " + status);
        if (msg != null && (msg.contains("signatures") || msg.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")))
            text += "\nA LiquidGboard signed with a different key is already installed. Uninstall it first, then try again.";
        MainActivity.finished(c, text);
    }

    // ---- the "come back" notification (only shown if the user allowed notifications)

    private static void note(Context c, String title, String text) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Installing", NotificationManager.IMPORTANCE_HIGH));
            PendingIntent open = PendingIntent.getActivity(c, NOTE, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            nm.notify(NOTE, new Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build());
        } catch (Throwable ignored) {}
    }

    private static void hideNote(Context c) {
        try { c.getSystemService(NotificationManager.class).cancel(NOTE); } catch (Throwable ignored) {}
    }
}
