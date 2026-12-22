package com.liquidgboard.engine;

import com.reandroid.apk.ApkBundle;
import com.reandroid.apk.ApkModule;

import java.io.File;
import java.nio.file.Files;

/** Desktop / Termux runner: Main <splits dir> <helper.dex> <out.apk> [package] [rambler source: .so / dictation split / .apkm]. */
public final class Main {
    public static void main(String[] a) throws Exception {
        long t0 = System.currentTimeMillis();
        String pkg = a.length > 3 ? a[3] : "com.liquidgboard.keyboard";
        Patcher p = new Patcher(pkg, System.out::println);
        // LiquidGboard's launcher icon layers (installer/app/assets/icon), when given
        String iconDir = System.getenv("LGB_ICON_DIR");
        if (iconDir != null && new File(iconDir, "fg.png").exists()) {
            File mono = new File(iconDir, "mono.png");
            File kbBg = new File(iconDir, "kb_bg.png");     // the keyboard: clear background, the launcher's surface shows
            p.setIcon(Files.readAllBytes((kbBg.exists() ? kbBg : new File(iconDir, "bg.png")).toPath()), Files.readAllBytes(new File(iconDir, "fg.png").toPath()),
                    mono.exists() ? Files.readAllBytes(mono.toPath()) : null);
        }
        java.util.Map<String, File> code = p.patchCode(new File(a[0], "base.apk"), Files.readAllBytes(new File(a[1]).toPath()),
                new File(a[2] + ".code"));
        ApkBundle bundle = new ApkBundle();
        bundle.loadApkDirectory(new File(a[0]));
        ApkModule m = bundle.mergeModules();
        bundle = null;
        System.out.println("merged " + m.getPackageName() + " in " + (System.currentTimeMillis() - t0) + " ms");
        p.patchApp(m, code);
        java.util.List<File> apks = new java.util.ArrayList<>();
        for (File f : new File(a[0]).listFiles()) if (f.getName().endsWith(".apk")) apks.add(f);
        String abi = NativeAbi.of(apks, new String[]{"arm64-v8a", "armeabi-v7a", "x86_64", "x86"});
        if (abi == null) abi = "arm64-v8a";
        if (Patcher.hasDictation(m, abi)) {
            System.out.println("Rambler: dictation library already in this Gboard");
        } else if (a.length > 4) {
            byte[] so = Patcher.findDictationLib(new File(a[4]), abi);
            if (so == null) System.out.println("Rambler: no " + Patcher.DICTATION_LIB + " for " + abi + " in " + a[4]);
            else p.addDictation(m, abi, so);
        } else {
            System.out.println("Rambler: dictation library missing (pass a dictation split / .apkm to enable voice typing)");
        }
        File raw = new File(a[2] + ".raw");
        m.writeApk(raw);
        File out = new File(a[2]);
        Patcher.align(raw, out);
        raw.delete();
        System.out.println("done in " + (System.currentTimeMillis() - t0) + " ms: " + out.length() / 1048576 + " MB");
    }
}
