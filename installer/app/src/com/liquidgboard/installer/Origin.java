package com.liquidgboard.installer;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import com.android.apksig.ApkVerifier;
import com.liquidgboard.engine.Patcher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Rambler's voice module is native code that will run inside the keyboard, so it is only accepted
 * from an APK signed by the same certificate as the Gboard installed on this phone (Google's).
 * A picked .apk is verified directly; in an .apkm/.apks bundle, the split that carries the module is.
 * A bare .so can't be verified and is refused.
 */
final class Origin {
    private Origin() {}

    /** null when the file is a genuine Gboard package (or bundle), else a message for the user. */
    static String check(Context c, File f, String abi) {
        try {
            byte[] want = gboardCert(c);
            if (want == null) return "Install Gboard from the Play Store first: its signature is what the voice module is checked against.";
            if (!isZip(f)) return "Pick the Gboard APK bundle (.apkm) or APK, not a loose library: a loose .so can't be checked.";
            String lib = "lib/" + abi + "/" + Patcher.DICTATION_LIB;
            libName = lib;
            synchronized (Origin.class) { Origin.lib = null; }
            try (ZipFile z = new ZipFile(f)) {
                if (z.getEntry(lib) != null) return verified(f, want);              // a plain APK holding the module
                for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                    ZipEntry en = e.nextElement();
                    if (!en.getName().endsWith(".apk") || !hasLib(z, en, lib)) continue;
                    File split = new File(c.getCacheDir(), "rambler-split.apk");
                    try (InputStream in = z.getInputStream(en); OutputStream out = new FileOutputStream(split)) {
                        byte[] b = new byte[1 << 16];
                        int n;
                        while ((n = in.read(b)) > 0) out.write(b, 0, n);
                    }
                    try { return verified(split, want); } finally { split.delete(); }
                }
            }
            return null;   // no module inside (takeLib() stays null): the caller reports it
        } catch (Throwable t) {
            return "Couldn't check that file's signature: " + (t.getMessage() != null ? t.getMessage() : t.toString());
        }
    }

    private static byte[] lib;
    private static String libName;

    /** The voice module read from the very APK that passed the signature check (once). */
    static synchronized byte[] takeLib() {
        byte[] b = lib;
        lib = null;
        return b;
    }

    private static String verified(File apk, byte[] want) throws Exception {
        ApkVerifier.Result r = new ApkVerifier.Builder(apk).build().verify();
        if (!r.isVerified()) return "That file's signature is broken or missing: download the bundle again from APKMirror.";
        for (X509Certificate x : r.getSignerCertificates())
            if (Arrays.equals(sha256(x.getEncoded()), want)) {
                try (ZipFile z = new ZipFile(apk)) {
                    ZipEntry e = z.getEntry(libName);
                    if (e == null || e.getSize() > (64L << 20)) return "That file's voice module is missing or too large.";
                    try (InputStream in = z.getInputStream(e)) {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        byte[] b = new byte[1 << 16];
                        int n;
                        while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > (64 << 20)) return "That file's voice module is too large."; }
                        byte[] so = out.toByteArray();
                        if (so.length < 4 || so[0] != 0x7f || so[1] != 'E' || so[2] != 'L' || so[3] != 'F') return "That file's voice module isn't a valid library.";
                        synchronized (Origin.class) { lib = so; }
                    }
                }
                return null;
            }
        return "That file isn't signed by Google like your Gboard, so its voice module won't be used. Download the official Gboard bundle from APKMirror.";
    }

    private static boolean hasLib(ZipFile z, ZipEntry apk, String lib) throws Exception {
        try (ZipInputStream in = new ZipInputStream(z.getInputStream(apk))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) if (e.getName().equals(lib)) return true;
        }
        return false;
    }

    private static byte[] gboardCert(Context c) throws Exception {
        android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(Patcher.GBOARD, PackageManager.GET_SIGNING_CERTIFICATES);
        if (pi.signingInfo == null) return null;
        Signature[] s = pi.signingInfo.hasMultipleSigners() ? pi.signingInfo.getApkContentsSigners() : pi.signingInfo.getSigningCertificateHistory();
        return s == null || s.length == 0 ? null : sha256(s[s.length - 1].toByteArray());
    }

    private static byte[] sha256(byte[] b) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(b);
    }

    private static boolean isZip(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (Throwable t) {
            return false;
        }
    }
}
