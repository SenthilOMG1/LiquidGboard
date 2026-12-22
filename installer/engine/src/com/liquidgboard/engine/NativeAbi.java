package com.liquidgboard.engine;

import java.io.File;
import java.io.IOException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Which processor type the user's Gboard is built for. The voice library must match Gboard's own
 * libraries, not the phone's first choice: a 64-bit phone can carry a 32-bit Gboard, and the two
 * can't be loaded into one process.
 */
public final class NativeAbi {
    private NativeAbi() {}

    /** First of {@code supported} (best first) that Gboard's APKs hold native libraries for; null = none. */
    public static String of(List<File> apks, String[] supported) throws IOException {
        Set<String> found = new HashSet<>();
        for (File f : apks) {
            try (ZipFile z = new ZipFile(f)) {
                for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                    String n = e.nextElement().getName();
                    int slash = n.startsWith("lib/") ? n.indexOf('/', 4) : -1;
                    if (slash > 0 && n.endsWith(".so")) found.add(n.substring(4, slash));
                }
            }
        }
        for (String abi : supported) if (found.contains(abi)) return abi;
        return null;
    }

    /** One of these APKs already holds Rambler's voice library for {@code abi} (the same test the build makes). */
    public static boolean hasDictation(List<File> apks, String abi) throws IOException {
        for (File f : apks) {
            try (ZipFile z = new ZipFile(f)) {
                if (z.getEntry("lib/" + abi + "/" + Patcher.DICTATION_LIB) != null) return true;
            }
        }
        return false;
    }
}
