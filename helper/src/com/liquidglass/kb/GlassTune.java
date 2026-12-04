package com.liquidglass.kb;

import android.content.Context;

/**
 * Fine-tune sliders as multipliers for the universal (non-MagicOS 11) glass.
 *
 * Each slider is stored 0..100 with a default (Prefs.defInt). Dividing by that default gives 1.0 at
 * the default position, so a phone that never touched the sliders draws exactly the same glass as
 * before. The same sliders drive Honor's material in HonorGlass; this file is only the universal side.
 */
final class GlassTune {
    private GlassTune() {}

    private static float factor(Context c, String key) {
        int def = Prefs.defInt(key);
        if (def <= 0) return 1f;
        float f = Prefs.i(c, key) / (float) def;
        return Math.max(0f, Math.min(4f, f));
    }

    /** Pressed-key bulge strength (Refraction). */
    static float refraction(Context c) { return factor(c, Prefs.REFRACTION); }

    /** Lens thickness: width of the dark edge band. */
    static float thickness(Context c) { return Math.max(0.01f, factor(c, Prefs.THICKNESS)); }

    /** Depth: how far the rim, glare and bevel reach into the cap. */
    static float depth(Context c) { return Math.max(0.1f, factor(c, Prefs.DEPTH)); }   // shader divides by it: never 0

    /** Dispersion: strength of the rainbow fringe. */
    static float dispersion(Context c) { return factor(c, Prefs.DISPERSION); }

    /** Edge light: fresnel rim and glare. */
    static float edge(Context c) { return factor(c, Prefs.EDGE); }

    /** Tint: body darkness / whiteness. */
    static float tint(Context c) { return factor(c, Prefs.TINT); }
}
