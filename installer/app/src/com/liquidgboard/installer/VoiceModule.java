package com.liquidgboard.installer;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;

import com.liquidgboard.engine.NativeAbi;
import com.liquidgboard.engine.Patcher;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Rambler's voice module on this phone: which processor type it must be (the installed Gboard's, not the
 * phone's first choice), whether Gboard already brings it, and where an imported one is kept.
 * Read from the APKs once per installed Gboard.
 */
final class VoiceModule {
    private static String key;
    private static VoiceModule cached;

    final String abi;
    final boolean inGboard;

    private VoiceModule(String abi, boolean inGboard) {
        this.abi = abi;
        this.inGboard = inGboard;
    }

    static synchronized VoiceModule of(PackageInfo gboard) {
        String first = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "arm64-v8a";
        if (gboard == null) return new VoiceModule(first, false);
        String k = gboard.getLongVersionCode() + ":" + gboard.lastUpdateTime;
        if (cached != null && k.equals(key)) return cached;
        try {
            List<File> apks = apks(gboard.applicationInfo);
            String abi = NativeAbi.of(apks, Build.SUPPORTED_ABIS);
            if (abi == null) abi = first;
            cached = new VoiceModule(abi, NativeAbi.hasDictation(apks, abi));
            key = k;
            return cached;
        } catch (Throwable t) {
            return new VoiceModule(first, false);     // not cached: Gboard may be updating right now
        }
    }

    private static List<File> apks(ApplicationInfo ai) {
        List<File> out = new ArrayList<>();
        out.add(new File(ai.sourceDir));
        if (ai.splitSourceDirs != null) for (String s : ai.splitSourceDirs) out.add(new File(s));
        return out;
    }

    /** The imported module. 64-bit ARM keeps its original name (files saved by earlier versions). */
    File imported(Context c) {
        return new File(c.getFilesDir(), "arm64-v8a".equals(abi) ? Patcher.DICTATION_LIB : abi + "-" + Patcher.DICTATION_LIB);
    }
}
