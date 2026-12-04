package com.liquidgboard.installer;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.liquidgboard.engine.Patcher;
import com.reandroid.apk.ApkBundle;
import com.reandroid.apk.ApkModule;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipFile;

/**
 * LiquidGboard Installer: patches the Gboard already installed on this phone, on this phone.
 * No Gboard code ever comes from us. Optional Rambler voice typing uses a file the user downloads.
 */
public final class MainActivity extends Activity {
    static final String TARGET_PACKAGE = "com.liquidgboard.keyboard";
    /** Version of the keyboard features this installer builds (helper code). Bump with every release. */
    static final String KEYBOARD_VERSION = "0.96";
    private LinearLayout updateCard;
    private TextView updateText;
    private static final String ACTION_INSTALL = "com.liquidgboard.installer.INSTALL_STATUS";
    private static final int PICK_RAMBLER = 41;

    private final Handler main = new Handler(Looper.getMainLooper());
    private float dp;
    private TextView gboardStatus, ramblerStatus, log;
    private Button installButton, unknownSources, enableKb, switchKb, star;
    private android.widget.Switch analytics;
    private LinearLayout ramblerSteps;
    private PackageInfo gboard;
    private boolean ramblerInGboard;
    // survive activity recreation (split screen, font change): one build at a time per process
    private static volatile boolean busy;
    private static volatile int sessionId = -1;

    // ------------------------------------------------------------------ UI

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(0xff0e1014);
        getWindow().setNavigationBarColor(0xff0e1014);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * dp);
        col.setPadding(pad, (int) (28 * dp), pad, (int) (40 * dp));

        col.addView(text("LiquidGboard", 32, 0xffffffff, true));
        col.addView(text("Installer", 18, 0xff9aa3b5, false));
        TextView intro = text("Turns the Gboard on this phone into LiquidGboard: liquid glass keys, liquid motion and Honor haptics. "
                + "Everything happens on your phone, from your own Gboard. LiquidGboard installs as a separate keyboard, "
                + "your normal Gboard stays as it is.", 14, 0xffc9cfdb, false);
        intro.setPadding(0, (int) (10 * dp), 0, (int) (6 * dp));
        col.addView(intro);

        // update available (filled in by the GitHub check below)
        updateCard = card(col, "Update available");
        updateText = text("", 14, 0xffe8ebf2, false);
        updateCard.addView(updateText);
        Button dl = button("Download the new installer", v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Updates.DOWNLOAD))); } catch (Throwable ignored) {}
        });
        dl.setBackground(round(0xff3d7bff, 14));
        updateCard.addView(dl);
        updateCard.setVisibility(View.GONE);
        checkUpdates();

        // 1. Gboard
        LinearLayout c1 = card(col, "1  ·  Your Gboard");
        gboardStatus = text("", 14, 0xffe8ebf2, false);
        c1.addView(gboardStatus);

        // 2. Rambler (optional)
        LinearLayout c2 = card(col, "2  ·  Rambler voice typing (optional)");
        ramblerStatus = text("", 14, 0xffe8ebf2, false);
        c2.addView(ramblerStatus);
        ramblerSteps = new LinearLayout(this);
        ramblerSteps.setOrientation(LinearLayout.VERTICAL);
        c2.addView(ramblerSteps);

        // 3. Install
        LinearLayout c3 = card(col, "3  ·  Install");
        unknownSources = button("Allow this app to install apps", v -> startActivity(
                new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))));
        c3.addView(unknownSources);
        analytics = new android.widget.Switch(this);
        analytics.setText("Block Google analytics (recommended)");
        analytics.setTextColor(0xffe8ebf2);
        analytics.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        analytics.setChecked(true);
        analytics.setPadding(0, (int) (4 * dp), 0, 0);
        c3.addView(analytics);
        TextView an = text("Stops Gboard's usage logging (Clearcut) from reaching Google. GIF search, voice typing, "
                + "Rambler and AI Writing Tools keep working: they use other channels.", 12, 0xff9aa3b5, false);
        an.setPadding(0, (int) (2 * dp), 0, (int) (4 * dp));
        c3.addView(an);
        installButton = button("Install LiquidGboard", v -> startInstall());
        installButton.setBackground(round(0xff3d7bff, 14));
        c3.addView(installButton);
        log = text("", 12, 0xffaab3c4, false);
        log.setTypeface(Typeface.MONOSPACE);
        log.setPadding(0, (int) (8 * dp), 0, 0);
        c3.addView(log);
        enableKb = button("Turn on LiquidGboard in keyboard settings", v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        switchKb = button("Switch to LiquidGboard", v -> ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker());
        star = button("⭐  Like it? Star LiquidGboard on GitHub", v -> startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://github.com/SenthilOMG1/LiquidGboard"))));
        star.setBackground(round(0xff3a3420, 14));
        enableKb.setVisibility(View.GONE);
        switchKb.setVisibility(View.GONE);
        star.setVisibility(View.GONE);
        c3.addView(enableKb);
        c3.addView(switchKb);
        c3.addView(star);

        TextView foot = text("Open source: github.com/SenthilOMG1/LiquidGboard  ·  Support it: ko-fi.com/senthil27\n"
                + "Unofficial project, not affiliated with Google or Honor.", 12, 0xff7d8596, false);
        foot.setPadding(0, (int) (18 * dp), 0, 0);
        foot.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);
        foot.setMovementMethod(LinkMovementMethod.getInstance());
        col.addView(foot);

        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        sv.setBackgroundColor(0xff0e1014);
        sv.addView(col);
        setContentView(sv);

        IntentFilter f = new IntentFilter(ACTION_INSTALL);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installStatus, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(installStatus, f);
    }

    private void checkUpdates() {
        Updates.schedule(this);
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        new Thread(() -> {
            String[] l = Updates.latest();
            if (l == null || !Updates.newer(l[0], Updates.installed(this))) return;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                String notes = l[1].length() > 600 ? l[1].substring(0, 600) + "…" : l[1];
                updateText.setText("Installer " + l[0] + " is out (you have " + Updates.installed(this) + "). Download and install it, "
                        + "then open it and tap Update LiquidGboard to get the new features."
                        + (notes.isEmpty() ? "" : "\n\nWhat's new:\n" + notes));
                updateCard.setVisibility(View.VISIBLE);
            });
        }, "lgb-update-check").start();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        // a build / install still running: keep listening so its result is recorded (and busy cleared)
        if (!busy) try { unregisterReceiver(installStatus); } catch (Throwable ignored) {}
    }

    /** The system's install confirmation, held when it arrived while we were in the background. */
    private static Intent pendingConfirm;
    private boolean resumed;

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (pendingConfirm != null) {
            Intent c = pendingConfirm;
            pendingConfirm = null;
            try { startActivity(c); } catch (Throwable t) { line("Couldn't open the install prompt: " + t); }
        }
        refresh();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    /** Only the system package installer may be launched from an install-status broadcast. */
    private boolean systemComponent(Intent i) {
        try {
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(i, 0);
            // package visibility can hide the system installer from us: then trust the session check
            // (the status came for our own session id) rather than silently dropping the prompt
            if (ri == null || ri.activityInfo == null) return true;
            return (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String why(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.toString();
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r * dp);
        return g;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * dp);
        c.setPadding(p, p, p, p);
        GradientDrawable g = round(0xff181b22, 20);
        g.setStroke((int) Math.max(1, dp), 0x22ffffff);
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (14 * dp);
        parent.addView(c, lp);
        TextView t = text(title, 16, 0xffffffff, true);
        t.setPadding(0, 0, 0, (int) (8 * dp));
        c.addView(t);
        return c;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(0xffffffff);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setBackground(round(0xff2a2f3a, 14));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (50 * dp));
        lp.topMargin = (int) (10 * dp);
        b.setLayoutParams(lp);
        return b;
    }

    private void step(String n, String s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (6 * dp), 0, 0);
        TextView num = text(n, 13, 0xff0e1014, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(round(0xff9fc0ff, 11));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams((int) (22 * dp), (int) (22 * dp));
        nl.rightMargin = (int) (10 * dp);
        row.addView(num, nl);
        TextView t = text(s, 14, 0xffd6dbe6, false);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ramblerSteps.addView(row);
    }

    // ------------------------------------------------------------------ state

    private String abi() {
        return Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "arm64-v8a";
    }

    private File ramblerLib() {
        return new File(getFilesDir(), Patcher.DICTATION_LIB);
    }

    private void refresh() {
        PackageManager pm = getPackageManager();
        try {
            gboard = pm.getPackageInfo(Patcher.GBOARD, 0);
        } catch (PackageManager.NameNotFoundException e) {
            gboard = null;
        }
        if (gboard == null) {
            gboardStatus.setText("Gboard is not installed. Install Gboard from the Play Store first, then come back.");
        } else {
            gboardStatus.setText("✓  Gboard " + gboard.versionName.replace("-release", "") + " found\n"
                    + "LiquidGboard finds Gboard's internals by fingerprint, so most Gboard versions work (tested on 18.4 and 18.6). "
                    + "If Google ever changes too much, the installer will tell you what it couldn't find.");
        }
        ramblerInGboard = gboard != null && gboardHasDictation(gboard.applicationInfo);
        ramblerSteps.removeAllViews();
        if (ramblerInGboard) {
            ramblerStatus.setText("✓  Rambler is ready: your Gboard already has its voice module.");
        } else if (ramblerLib().exists()) {
            ramblerStatus.setText("✓  Rambler is ready (voice module added from your download).");
            Button again = button("Use a different file", v -> pickRamblerFile());
            ramblerSteps.addView(again);
        } else {
            String v = gboard != null ? gboard.versionName.replace("-release-", " ").replace("-release", "") : "your version";
            ramblerStatus.setText("Rambler is Gboard's next-gen voice typing. It needs a voice module that the Play Store "
                    + "doesn't install by default. LiquidGboard can't ship it (it's Google's), but you can download it yourself "
                    + "in about a minute. Skip this if you don't use voice typing.");
            step("1", "Tap “Open APKMirror” below. It searches for your exact Gboard version (" + v + ").");
            step("2", "Open the result that matches that version number.");
            step("3", "Scroll to “Download”, pick the variant marked BUNDLE for " + abi() + ", then tap “Download APK Bundle”.");
            step("4", "Wait for the .apkm file to finish downloading (about 130 MB).");
            step("5", "Come back here and tap “Choose downloaded file”. The picker opens in Downloads: tap the Gboard .apkm.");
            step("6", "After installing, open LiquidGboard's keyboard settings → Voice typing → Dictation type → Rambler.");
            ramblerSteps.addView(button("Open APKMirror", v2 -> openApkMirror()));
            ramblerSteps.addView(button("Choose downloaded file", v2 -> pickRamblerFile()));
        }
        boolean canInstall = getPackageManager().canRequestPackageInstalls();
        unknownSources.setVisibility(canInstall ? View.GONE : View.VISIBLE);
        installButton.setEnabled(gboard != null && canInstall && !busy);
        installButton.setAlpha(installButton.isEnabled() ? 1f : 0.45f);
        boolean installed;
        try { pm.getPackageInfo(TARGET_PACKAGE, 0); installed = true; } catch (PackageManager.NameNotFoundException e) { installed = false; }
        if (installed && !busy) {
            android.content.SharedPreferences bp = getSharedPreferences("built", MODE_PRIVATE);
            String kb = bp.getString("keyboard", null), gb = bp.getString("gboard", null);
            boolean newFeatures = !KEYBOARD_VERSION.equals(kb);
            boolean gboardMoved = gb != null && gboard != null && !gb.equals(gboard.versionName);
            if (newFeatures || gboardMoved) {
                installButton.setText("Update LiquidGboard");
                installButton.setBackground(round(0xff3d7bff, 14));
                if (!busy && log.getText().length() == 0)
                    line(newFeatures ? "This installer has a newer LiquidGboard (" + KEYBOARD_VERSION + "): tap Update LiquidGboard to repatch with the new features. Your settings stay."
                            : "Gboard updated since LiquidGboard was built: tap Update LiquidGboard to rebuild it from the new Gboard.");
            } else {
                installButton.setText("Reinstall LiquidGboard");
            }
        }
        enableKb.setVisibility(installed ? View.VISIBLE : View.GONE);
        boolean enabled = false;
        try {
            for (android.view.inputmethod.InputMethodInfo im : ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).getEnabledInputMethodList())
                if (TARGET_PACKAGE.equals(im.getPackageName())) enabled = true;
        } catch (Throwable ignored) {}
        switchKb.setVisibility(installed && enabled ? View.VISIBLE : View.GONE);   // the picker lists enabled keyboards only
        star.setVisibility(installed && enabled ? View.VISIBLE : View.GONE);      // only once they've got it working
    }

    private static boolean gboardHasDictation(ApplicationInfo ai) {
        if (ai.splitSourceDirs != null) {
            for (String s : ai.splitSourceDirs) if (s.contains("dictation")) return true;
        }
        try (ZipFile z = new ZipFile(ai.sourceDir)) {
            return z.getEntry("lib/" + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "arm64-v8a") + "/" + Patcher.DICTATION_LIB) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ Rambler file

    private void openApkMirror() {
        String q = gboard != null ? "gboard " + gboard.versionName.replaceAll("-release.*", "") : "gboard";
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=" + Uri.encode(q))));
    }

    private void pickRamblerFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"));
        } catch (Throwable ignored) {}
        startActivityForResult(i, PICK_RAMBLER);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_RAMBLER || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        ramblerStatus.setText("Reading the file…");
        new Thread(() -> {
            String msg;
            File tmp = new File(getCacheDir(), "rambler-source");
            try {
                try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                    copyCapped(in, out, 1500L << 20);   // an APK bundle is ~130-300 MB; refuse anything absurd
                }
                String bad = Origin.check(this, tmp, abi());
                byte[] so = bad == null ? Origin.takeLib() : null;   // exactly the library whose APK was verified
                if (bad != null) {
                    msg = bad;
                } else if (so == null) {
                    msg = "That file doesn't contain Gboard's voice module for " + abi() + ". Pick the Gboard APK BUNDLE (.apkm) for " + abi() + ".";
                } else {
                    File part = new File(ramblerLib().getPath() + ".part");   // never leave a truncated library behind
                    try (OutputStream o = new FileOutputStream(part)) { o.write(so); }
                    if (!part.renameTo(ramblerLib())) throw new java.io.IOException("couldn't save the voice module");
                    msg = null;
                }
            } catch (Throwable t) {
                msg = "Couldn't read that file: " + why(t);
            } finally {
                tmp.delete();
            }
            final String m = msg;
            main.post(() -> {
                refresh();
                if (m != null) ramblerStatus.setText(m);
            });
        }).start();
    }

    private static void copyFile(File from, File to) throws java.io.IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) { copy(in, out); }
    }

    private static void copyCapped(InputStream in, OutputStream out, long max) throws java.io.IOException {
        byte[] buf = new byte[1 << 16];
        long total = 0;
        int r;
        while ((r = in.read(buf)) > 0) {
            total += r;
            if (total > max) throw new java.io.IOException("that file is too big to be a Gboard bundle");
            out.write(buf, 0, r);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[1 << 16];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
    }

    // ------------------------------------------------------------------ install

    private void line(String s) {
        main.post(() -> log.append(s + "\n"));
    }

    private static String builtFrom;   // Gboard version the running build read

    private void startInstall() {
        builtFrom = gboard != null ? gboard.versionName : null;
        if (busy || gboard == null) return;
        android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am != null && am.getLargeMemoryClass() < 384) {
            line("Heads-up: this phone gives apps " + am.getLargeMemoryClass() + " MB; the build needs about 400 MB and may fail.");
        }
        busy = true;
        installButton.setEnabled(false);
        installButton.setText("Working…");
        log.setText("");
        final ApplicationInfo ai = gboard.applicationInfo;
        final boolean analyticsOff = analytics.isChecked();
        new Thread(() -> {
            File work = new File(getCacheDir(), "build");
            try {
                deleteAll(work);
                work.mkdirs();
                long t0 = System.currentTimeMillis();
                line("Reading Gboard " + gboard.versionName.replace("-release", "") + "…");
                byte[] helper;
                try (InputStream in = getAssets().open("helper.dex")) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    copy(in, bo);
                    helper = bo.toByteArray();
                }
                Patcher p = new Patcher(TARGET_PACKAGE, this::line).setAnalyticsOff(analyticsOff);
                try { p.setIcon(asset("icon/kb_bg.png"), asset("icon/fg.png"), asset("icon/mono.png")); }
                catch (Exception e) { line("(keeping Gboard's icon: " + e.getMessage() + ")"); }
                // 1. code, straight from Gboard's base APK, one code file at a time (memory)
                java.util.Map<String, File> code = p.patchCode(new File(ai.sourceDir), helper, new File(work, "code"));
                helper = null;
                // 2. the app: all parts merged under their install names (ARSCLib finds the base by name)
                File parts = new File(work, "in");
                parts.mkdirs();
                copyFile(new File(ai.sourceDir), new File(parts, "base.apk"));
                if (ai.splitSourceDirs != null) for (String s : ai.splitSourceDirs) { File f = new File(s); copyFile(f, new File(parts, f.getName())); }
                ApkBundle bundle = new ApkBundle();
                bundle.loadApkDirectory(parts);
                ApkModule m = bundle.mergeModules();
                bundle = null;
                System.gc();
                line("Merged " + (1 + (ai.splitSourceDirs != null ? ai.splitSourceDirs.length : 0)) + " parts");
                p.patchApp(m, code);
                String abi = abi();
                if (Patcher.hasDictation(m, abi)) line("Rambler: voice module found in your Gboard");
                else if (ramblerLib().exists()) p.addDictation(m, abi, readAll(ramblerLib()));
                else line("Rambler: skipped (no voice module, see step 2)");

                line("Writing the app…");
                File raw = new File(work, "raw.apk"), aligned = new File(work, "aligned.apk"), signed = new File(work, "LiquidGboard.apk");
                m.writeApk(raw);
                Patcher.align(raw, aligned);
                raw.delete();
                line("Signing with this phone's own key…");
                Signer.sign(aligned, signed);
                aligned.delete();
                line("Built in " + (System.currentTimeMillis() - t0) / 1000 + " s, " + signed.length() / 1048576 + " MB. Installing…");
                install(signed);
            } catch (Throwable t) {
                line("\n✗ " + (t instanceof OutOfMemoryError ? "this phone ran out of memory for the build" : why(t)));
                line("Nothing was installed. If this keeps happening, report it on GitHub with this log.");
                if (sessionId >= 0) { try { getPackageManager().getPackageInstaller().abandonSession(sessionId); } catch (Throwable ignored) {} }
                deleteAll(new File(getCacheDir(), "build"));
                main.post(this::done);
            }
        }).start();
    }

    private void install(File apk) throws Exception {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(TARGET_PACKAGE);
        sp.setSize(apk.length());
        int id = pi.createSession(sp);
        sessionId = id;
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                copy(in, out);
                s.fsync(out);
            }
            Intent cb = new Intent(ACTION_INSTALL).setPackage(getPackageName());
            PendingIntent pend = PendingIntent.getBroadcast(this, id, cb, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(pend.getIntentSender());
        }
    }

    private final BroadcastReceiver installStatus = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            // only our own session's results (Android 12 can't make this receiver private)
            if (sessionId < 0 || i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != sessionId) return;
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null && systemComponent(confirm)) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (resumed) startActivity(confirm);
                    else {
                        // background activity starts are blocked: show it when the user comes back
                        if (!isDestroyed()) pendingConfirm = confirm;   // a closed screen's receiver: the live one handles it
                        line("Almost done: come back to the installer to confirm the install.");
                    }
                }
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) {
                line("\n✓ LiquidGboard installed.");
                getSharedPreferences("built", MODE_PRIVATE).edit()
                        .putString("keyboard", KEYBOARD_VERSION)
                        .putString("gboard", builtFrom != null ? builtFrom : (gboard != null ? gboard.versionName : ""))
                        .apply();
                line("Next: turn it on in keyboard settings, then switch to it (buttons below).");
                line("If you like it, a ⭐ on GitHub helps other people find it.");
            } else {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                line("\n✗ Install failed: " + (msg != null ? msg : "status " + status));
                if (msg != null && (msg.contains("signatures") || msg.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")))
                    line("A LiquidGboard signed with a different key is already installed. Uninstall it first, then try again.");
            }
            done();
            deleteAll(new File(getCacheDir(), "build"));
        }
    };

    private void done() {
        busy = false;
        if (isDestroyed()) try { unregisterReceiver(installStatus); } catch (Throwable ignored) {}
        installButton.setText("Install LiquidGboard");
        refresh();
    }

    private static byte[] readAll(File f) throws java.io.IOException {
        return java.nio.file.Files.readAllBytes(f.toPath());
    }

    private static void deleteAll(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteAll(x);
        f.delete();
    }

    private byte[] asset(String name) throws java.io.IOException {
        try (InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            copy(in, bo);
            return bo.toByteArray();
        }
    }

}
