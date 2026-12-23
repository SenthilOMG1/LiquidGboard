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
        return Math.max(0f, Math.min(100f / def, f));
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

    /**
     * Drawn glass, the blur behind the keyboard in px. Never weaker than a real frost: a few px of blur is only
     * dirty glass, the app's text stays readable between the keys (Honor's material bends it away instead).
     */
    static int blurPx(Context c) {
        return Math.round((10f + 45f * frost01(c)) * c.getResources().getDisplayMetrics().density);
    }

    /**
     * How solid the sheet between the keys is, 0..1: Transparency's dark part with Frost's milk over it. Where the system has no blur (many
     * phones, battery saver) the app would read straight through, so Frost thickens the sheet there instead:
     * both sliders do something on every phone.
     */
    static float sheet(Context c, boolean blurred) { return sheet(c, blurred, false); }

    /** {@code panel}: emoji / GIF pages have no keys covering the app, so their dark part is a little thicker. */
    static float sheet(Context c, boolean blurred, boolean panel) {
        float through = 1f - dark(c, blurred);
        if (panel) through *= 1f - 0.40f * (1f - 0.65f * clear01(c));
        return 1f - through * (1f - milk(c));
    }

    /** The dark, coloured part of the sheet. */
    private static float dark(Context c, boolean blurred) {
        float a = 0.95f - 0.91f * clear01(c);
        return blurred ? a : a + (0.98f - a) * (0.74f + 0.22f * frost01(c));
    }

    /** Frost's own milky layer. It lies over the dark part, so it shows at any Transparency. */
    static float milk(Context c) { return 0.28f * frost01(c); }   // thin and near white: airy, not a grey coat

    /** The milk's colour, the same on every surface (Backdrop and Universal.CAP carry it as MILK). */
    static final int MILK = 0xffc9d1e0;

    /** {@code color} (its alpha kept) seen under {@code share} of milk. */
    static int milky(int color, float share) {
        int r = Math.round((color >> 16 & 255) + ((MILK >> 16 & 255) - (color >> 16 & 255)) * share);
        int g = Math.round((color >> 8 & 255) + ((MILK >> 8 & 255) - (color >> 8 & 255)) * share);
        int b = Math.round((color & 255) + ((MILK & 255) - (color & 255)) * share);
        return color & 0xff000000 | r << 16 | g << 8 | b;
    }

    /** How much of the finished sheet's colour is that milk, 0..1. */
    static float milkShare(Context c, boolean blurred, boolean panel) {
        return milk(c) / Math.max(0.001f, sheet(c, blurred, panel));
    }

    /** How much of a key is its own refracted picture; the rest is the sheet and the app behind it. */
    static float keyCover(Context c) {
        float cover = 0.88f - 0.78f * clear01(c);
        // white letters over a white app keep a 3:1 contrast while no more than half of it comes through sheet
        // and key together (the pane itself turns smoky as it clears, see Universal.CAP)
        if (Prefs.b(c, Prefs.READABLE)) cover = Math.max(cover, 1f - 0.50f / (1f - sheet(c, true) + 0.82f * milk(c)));
        return Math.max(0f, Math.min(0.96f, cover));
    }

    static float clear01(Context c) {
        return Math.max(0, Math.min(100, Prefs.i(c, Prefs.CLEAR))) / 100f;
    }

    static float frost01(Context c) {
        return Math.max(0, Math.min(100, Prefs.i(c, Prefs.FROST))) / 100f;
    }

    /** Tint belongs to Honor's material; drawn glass has Transparency for it. */
    static float tint(Context c) { return 1f; }
}
