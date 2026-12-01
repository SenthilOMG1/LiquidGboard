package com.liquidgboard.engine;

import com.reandroid.apk.ApkBundle;
import com.reandroid.apk.ApkModule;

import java.io.File;
import java.nio.file.Files;

/** Desktop / Termux runner: Main <splits dir> <helper.dex> <out.apk> [package]. */
public final class Main {
    public static void main(String[] a) throws Exception {
        long t0 = System.currentTimeMillis();
        ApkBundle bundle = new ApkBundle();
        bundle.loadApkDirectory(new File(a[0]));
        ApkModule m = bundle.mergeModules();
        System.out.println("merged " + m.getPackageName() + " in " + (System.currentTimeMillis() - t0) + " ms");
        String pkg = a.length > 3 ? a[3] : "com.liquidgboard.keyboard";
        new Patcher(pkg, System.out::println).patch(m, Files.readAllBytes(new File(a[1]).toPath()));
        File raw = new File(a[2] + ".raw");
        m.writeApk(raw);
        File out = new File(a[2]);
        Patcher.align(raw, out);
        raw.delete();
        System.out.println("done in " + (System.currentTimeMillis() - t0) + " ms: " + out.length() / 1048576 + " MB");
    }
}
