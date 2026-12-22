package com.liquidglass.kb;

import android.content.Context;
import android.provider.Settings;

/**
 * MagicOS 11 system transparency (Settings > Display > Transparency), Settings.System:
 *   system_current_transparent_mode  1 = transparency on
 *   transparency_material            2 = liquid glass, 1 = frosted glass
 *   transparency_value               0..100 slider
 * The keyboard follows these so it matches the rest of the system.
 */
final class SystemGlass {
    static final String[] KEYS = {"system_current_transparent_mode", "transparency_material", "transparency_value"};
    final int mode, material, value;

    private SystemGlass(int mode, int material, int value) {
        this.mode = mode;
        this.material = material;
        this.value = value;
    }

    private static volatile SystemGlass cached;

    /** Cached: the settings observer calls {@link #invalidate()}; no Settings lookups per frame. */
    static SystemGlass read(Context c) {
        SystemGlass s = cached;
        if (s == null) cached = s = readNow(c);
        return s;
    }

    static void invalidate() {
        cached = null;
    }

    private static SystemGlass readNow(Context c) {
        try {
            android.content.ContentResolver r = c.getContentResolver();
            return new SystemGlass(Settings.System.getInt(r, KEYS[0], 1),
                    Settings.System.getInt(r, KEYS[1], 2), Settings.System.getInt(r, KEYS[2], 100));
        } catch (Throwable t) {
            return new SystemGlass(1, 2, 100);
        }
    }

    boolean frosted() {
        return material == 1;
    }

    /** Multiplier on the tint: slider at 100 = clearest glass, 0 = most opaque; off = nearly solid. */
    float tintFactor() {
        if (mode == 0) return 2.0f;
        return 1.7f - 1.1f * Math.max(0, Math.min(100, value)) / 100f;
    }

    static String describe(Context c) {
        SystemGlass s = readNow(c);
        return s.mode == 0 ? "off" : (s.frosted() ? "frosted glass, " : "liquid glass, ") + s.value + "%";
    }
}
