package com.liquidgboard.installer;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;

import java.security.SecureRandom;

/**
 * Authenticates PackageInstaller status broadcasts.
 *
 * On Android 12 a runtime-registered receiver cannot be made private (RECEIVER_NOT_EXPORTED is
 * Android 13+), so any app could send our install-status action with a guessed session id and fake a
 * result or a confirmation intent. The status intent we hand to the installer carries a random token
 * that lives only in this process and in our PendingIntent; Android fills in the result and delivers it
 * with the token intact. A broadcast without the token did not come through our PendingIntent.
 */
final class InstallAuth {
    private InstallAuth() {}

    private static final String EXTRA = "com.liquidgboard.installer.STATUS_TOKEN";
    private static final String CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL";
    private static String token;

    private static synchronized String token() {
        if (token == null) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            StringBuilder s = new StringBuilder();
            for (byte x : b) s.append(String.format("%02x", x));
            token = s.toString();
        }
        return token;
    }

    /** The status-callback intent to wrap in the session's PendingIntent. */
    static Intent statusIntent(Context c, String action) {
        return new Intent(action).setPackage(c.getPackageName()).putExtra(EXTRA, token());
    }

    /** True only for a broadcast that came through our own PendingIntent. */
    static boolean authentic(Intent i) {
        try {
            return token().equals(i.getStringExtra(EXTRA));
        } catch (Throwable t) {               // a crafted extras bundle can throw while unparcelling
            return false;
        }
    }

    /**
     * The nested confirmation intent opens Android's own installer: it resolves to a system app, or,
     * when package visibility hides the resolution from us, it is the platform's confirm-install action.
     */
    static boolean systemConfirm(Context c, Intent confirm) {
        if (confirm == null) return false;
        try {
            ResolveInfo ri = c.getPackageManager().resolveActivity(confirm, 0);
            if (ri == null || ri.activityInfo == null) return CONFIRM_INSTALL.equals(confirm.getAction());
            return (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable t) {
            return false;
        }
    }
}
