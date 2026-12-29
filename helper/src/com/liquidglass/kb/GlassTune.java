package com.liquidglass.kb;

import android.content.Context;
import android.content.res.Configuration;

/**
 * What the glass sliders mean for the universal (non-MagicOS 11) glass. The same sliders drive Honor's material in
 * {@link HonorGlass}; this file is only the universal side.
 *
 * The sheet has two parts: smoke (it darkens the app behind, evenly and without a colour of its own, so over a dark
 * app it can't be seen) and light (Frost's haze and the theme's glow, which lie over it).
 */
final class GlassTune {
    private GlassTune() {}

    /** A slider as a multiplier: 1 at its default. */
    private static float factor(Context c, String key) {
        int def = Prefs.defInt(key);
        if (def <= 0) return 1f;
        float f = Prefs.i(c, key) / (float) def;
        return Math.max(0f, Math.min(100f / def, f));
    }

    private static float share(Context c, String key) {
        return Math.max(0, Math.min(100, Prefs.i(c, key))) / 100f;
    }

    static float refraction(Context c) { return factor(c, Prefs.REFRACTION); }

    static float edge(Context c) { return factor(c, Prefs.EDGE); }

    /** Width of the lens along an edge, dp. */
    static float lensWide(Context c) { return Math.max(1f, LensShader.WIDE * share(c, Prefs.THICKNESS)); }

    /** Its strength: Refraction x Depth, as on Honor's glass. */
    static float lensPower(Context c) { return share(c, Prefs.REFRACTION) * share(c, Prefs.DEPTH); }

    static float frost01(Context c) { return share(c, Prefs.FROST); }

    private static float clear01(Context c) { return share(c, Prefs.CLEAR); }

    /** The blur behind the keyboard, px. Never quite off: the app's words would run into the letters on the keys. */
    static int blurPx(Context c) {
        float f = frost01(c);
        float dp = f < 0.4f ? 3f + 62.5f * f : 10f + 45f * f;
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    /**
     * How much the sheet darkens the app behind it, 0..1. {@code blurred}: the system blurs behind the keyboard. Many
     * phones can't (and none does in battery saver): the app would read straight through, so the sheet gets
     * thicker there and Frost thickens it further; both sliders do something on every phone.
     * {@code panel} 0..1: emoji and GIF pages have no keys, their pictures lie on the bare sheet.
     */
    static float smoke(Context c, boolean blurred, float panel) {
        float clear = clear01(c);
        float s = tone(c);
        // white letters over a white app. In dark mode white apps are the exception, and Halo helps there
        if (Prefs.b(c, Prefs.READABLE)) s = Math.max(s, night(c) ? 0.42f - 0.10f * clear : 0.52f - 0.08f * clear);
        if (!blurred) s += (0.97f - s) * (0.70f + 0.24f * frost01(c));
        return denser(c, s, panel);
    }

    static float denser(Context c, float smoke, float panel) {
        return 1f - (1f - smoke) * (1f - 0.40f * panel * (1f - 0.65f * clear01(c)));
    }

    /** Transparency alone: how dark the glass is by itself. */
    static float tone(Context c) { return 0.80f - 0.78f * clear01(c); }

    /** The phone's own dark mode (Gboard's theme can differ, apps follow the phone). */
    private static boolean night(Context c) {
        Context app = c.getApplicationContext();
        int mode = (app != null ? app : c).getResources().getConfiguration().uiMode;
        return (mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Frost's own haze: thin and near white, it lies over the smoke and shows at any Transparency. */
    static float milk(Context c) { return 0.20f * frost01(c); }

    /** Its colour, the same in the shaders (LensShader's MILK). */
    static final int MILK = 0xffc9d1e0;

    /** How much of the theme's light is caught in the glass. Clear glass has hardly any. */
    static float glow(Context c) { return 1f - 0.75f * clear01(c); }

    /** Smoke and haze as one plain colour, for phones without shaders. */
    static int film(float smoke, float milk) {
        float r = (MILK >> 16 & 255) / 255f * milk, g = (MILK >> 8 & 255) / 255f * milk, b = (MILK & 255) / 255f * milk;
        float a = 1f - (1f - smoke) * (1f - b);
        if (a <= 0f) return 0;
        return Math.round(255 * a) << 24 | Math.round(255 * r / a) << 16 | Math.round(255 * g / a) << 8 | Math.round(255 * b / a);
    }

    /** {@code color} (its alpha kept) seen under {@code share} of haze. */
    static int milky(int color, float share) {
        int r = Math.round((color >> 16 & 255) + ((MILK >> 16 & 255) - (color >> 16 & 255)) * share);
        int g = Math.round((color >> 8 & 255) + ((MILK >> 8 & 255) - (color >> 8 & 255)) * share);
        int b = Math.round((color & 255) + ((MILK & 255) - (color & 255)) * share);
        return color & 0xff000000 | r << 16 | g << 8 | b;
    }
}
