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

    /** One import's outcome: an error for the user, or the module's bytes from the verified APK (or neither: no module). */
    static final class Result {
        final String error;
        final byte[] lib;
        Result(String error, byte[] lib) { this.error = error; this.lib = lib; }
    }

    /**
     * Checks {@code f} (a private file only this import owns) and returns the module read from the very
     * APK that passed the check. Nothing is shared between imports: an earlier version kept the bytes in a
     * static field and the split under one fixed name, so two imports at once could swap them.
     */
    static Result check(Context c, File f, String abi) {
        File split = null;
        try {
            byte[] want = gboardCert(c);
            if (want == null) return new Result("Install Gboard from the Play Store first: its signature is what the voice module is checked against.", null);
            if (!isZip(f)) return new Result("Pick the Gboard APK bundle (.apkm) or APK, not a loose library: a loose .so can't be checked.", null);
            String lib = "lib/" + abi + "/" + Patcher.DICTATION_LIB;
            Budget budget = new Budget(MAX_SCAN);
            try (ZipFile z = new ZipFile(f)) {
                if (z.getEntry(lib) != null) return verified(f, want, lib);         // a plain APK holding the module
                for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                    ZipEntry en = e.nextElement();
                    if (!en.getName().endsWith(".apk") || !hasLib(z, en, lib, budget)) continue;
                    split = File.createTempFile("rambler-split", ".apk", c.getCacheDir());   // this import's own copy
                    try (InputStream in = z.getInputStream(en); OutputStream out = new FileOutputStream(split)) {
                        byte[] b = new byte[1 << 16];
                        int n;
                        Budget size = new Budget(MAX_SPLIT);
                        while ((n = in.read(b)) > 0) { size.take(n); out.write(b, 0, n); }
                    }
                    return verified(split, want, lib);
                }
            }
            return new Result(null, null);   // no module inside: the caller reports it
        } catch (Throwable t) {
            return new Result("Couldn't check that file's signature: " + (t.getMessage() != null ? t.getMessage() : t.toString()), null);
        } finally {
            if (split != null) split.delete();
        }
    }

    private static Result verified(File apk, byte[] want, String libName) throws Exception {
        ApkVerifier.Result r = new ApkVerifier.Builder(apk).build().verify();
        if (!r.isVerified()) return new Result("That file's signature is broken or missing: download the bundle again from APKMirror.", null);
        for (X509Certificate x : r.getSignerCertificates())
            if (Arrays.equals(sha256(x.getEncoded()), want)) {
                try (ZipFile z = new ZipFile(apk)) {
                    ZipEntry e = z.getEntry(libName);
                    if (e == null || e.getSize() > (64L << 20)) return new Result("That file's voice module is missing or too large.", null);
                    try (InputStream in = z.getInputStream(e)) {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        byte[] b = new byte[1 << 16];
                        int n;
                        while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > (64 << 20)) return new Result("That file's voice module is too large.", null); }
                        byte[] so = out.toByteArray();
                        if (so.length < 4 || so[0] != 0x7f || so[1] != 'E' || so[2] != 'L' || so[3] != 'F') return new Result("That file's voice module isn't a valid library.", null);
                        return new Result(null, so);
                    }
                }
            }
        return new Result("That file isn't signed by Google like your Gboard, so its voice module won't be used. Download the official Gboard bundle from APKMirror.", null);
    }

    // A real bundle unpacks to ~300 MB, its largest split to ~100 MB. A small file built to unpack without end
    // must fail early instead of filling the phone's storage or keeping the import busy for minutes.
    private static final long MAX_SPLIT = 400L << 20, MAX_SCAN = 1500L << 20;

    /** Unpacked bytes one step may still read. */
    private static final class Budget {
        private long left;
        Budget(long max) { left = max; }
        void take(long n) throws java.io.IOException {
            left -= n;
            if (left < 0) throw new java.io.IOException("it unpacks to far more than a Gboard bundle does");
        }
    }

    private static boolean hasLib(ZipFile z, ZipEntry apk, String lib, Budget budget) throws Exception {
        if (apk.getSize() > MAX_SPLIT) return false;
        byte[] b = new byte[1 << 16];
        try (ZipInputStream in = new ZipInputStream(z.getInputStream(apk))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (e.getName().equals(lib)) return true;
                for (int n; (n = in.read(b)) > 0; ) budget.take(n);   // read here, so skipped entries count too
            }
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
