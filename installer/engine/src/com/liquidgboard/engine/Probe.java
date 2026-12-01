package com.liquidgboard.engine;

import com.reandroid.apk.ApkBundle;
import com.reandroid.apk.ApkModule;
import com.reandroid.dex.key.TypeKey;
import com.reandroid.dex.model.DexClass;
import com.reandroid.dex.model.DexDirectory;
import com.reandroid.dex.model.DexFile;
import com.reandroid.dex.smali.SmaliReader;

import java.io.File;

/** Prototype: merge splits, round-trip one class through smali, write the APK. */
public final class Probe {
    public static void main(String[] a) throws Exception {
        long t0 = System.currentTimeMillis();
        ApkBundle bundle = new ApkBundle();
        bundle.loadApkDirectory(new File(a[0]));
        ApkModule m = bundle.mergeModules();
        System.out.println("merged in " + (System.currentTimeMillis() - t0) + " ms, package " + m.getPackageName());

        long t1 = System.currentTimeMillis();
        DexDirectory dex = DexDirectory.fromZip(m.getZipEntryMap());
        System.out.println("dex loaded: " + dex.size() + " files in " + (System.currentTimeMillis() - t1) + " ms");
        TypeKey k = TypeKey.create("Lpny;");
        DexClass c = dex.getDexClass(k);
        String smali = c.toSmali();
        System.out.println("pny smali " + smali.length() + " chars; first lines:");
        String[] lines = smali.split("\n");
        for (int i = 0; i < Math.min(12, lines.length); i++) System.out.println("  | " + lines[i]);
        int idx = smali.indexOf(".method public final d(Landroid/view/View;I)V");
        System.out.println("  d() header: " + smali.substring(idx, Math.min(smali.length(), idx + 120)).replace("\n", "\\n"));

        com.reandroid.dex.model.DexLayout owner = c.getDexLayout();
        c.removeSelf();
        owner.fromSmali(SmaliReader.of(smali));
        DexClass back = dex.getDexClass(k);
        System.out.println("round-trip equal: " + smali.equals(back.toSmali()));

        long t2 = System.currentTimeMillis();
        dex.save();
        m.writeApk(new File(a[1]));
        System.out.println("written in " + (System.currentTimeMillis() - t2) + " ms; total " + (System.currentTimeMillis() - t0) + " ms; heap max "
                + Runtime.getRuntime().maxMemory() / 1048576 + " MB");
    }
}
