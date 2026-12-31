package com.liquidglass.kb;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Design tokens for the settings UI, defined once.
 *
 * Spacing: 4 / 8 / 16 / 24 / 32 dp. Type: three sizes (title 24, row title 16, small 13) in the system font;
 * a section header is the small size in medium weight. One accent (the system's dynamic accent with a
 * fallback), one translucent surface style with one corner radius. Light / dark follow the system.
 */
final class SettingsTheme {
    static final int S1 = 4, S2 = 8, S3 = 16, S4 = 24, S5 = 32;   // dp
    static final int ROW_MIN = 56;                                 // dp
    static final int RADIUS = 16;                                  // dp, every surface and control
    static final int TITLE = 24, BODY = 16, SMALL = 13;            // sp
    static final int MAX_WIDTH = 640;                              // dp, content column on wide screens

    final float dp;
    final boolean dark;
    final int bg, surface, stroke, divider, text, sub, accent, onAccent, accentSoft, track, control;

    SettingsTheme(Context c) {
        dp = c.getResources().getDisplayMetrics().density;
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? 0xff0f1115 : 0xfff4f5f7;
        surface = dark ? 0x1fffffff : 0xb3ffffff;       // translucent, over the flat background
        stroke = dark ? 0x1fffffff : 0x14000000;
        divider = dark ? 0x14ffffff : 0x0f000000;
        text = dark ? 0xfff1f2f5 : 0xff17191e;
        sub = dark ? 0xffa7a8ac : 0xff707175;           // solid: see-through letters show every overlap of a joined font
        control = dark ? 0x1fffffff : 0x0f000000;       // unselected segments, value chips
        track = dark ? 0x4dffffff : 0x40000000;         // switch track, off
        int a = dark ? 0xff9db8ff : 0xff3b66d6;
        try {
            a = c.getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        } catch (Throwable ignored) {}
        accent = a;
        onAccent = luminance(a) > 0.55f ? 0xff101216 : 0xffffffff;
        accentSoft = (0x29 << 24) | (a & 0xffffff);
    }

    int dp(int v) { return Math.round(v * dp); }

    private static float luminance(int c) {
        return (0.2126f * ((c >> 16) & 255) + 0.7152f * ((c >> 8) & 255) + 0.0722f * (c & 255)) / 255f;
    }

    /** Translucent surface (cards). */
    Drawable surface() {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(RADIUS));
        d.setColor(surface);
        d.setStroke(Math.max(1, dp(1) / 2), stroke);
        return d;
    }

    /** Rounded fill with a ripple, used for segments, chips and buttons. */
    Drawable fill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(RADIUS) * 0.75f);
        d.setColor(color);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33ffffff : 0x1f000000), d, null);
    }

    /** Touch feedback for a whole row. */
    Drawable rowRipple() {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x26ffffff : 0x14000000), null,
                new GradientDrawable());
    }

    /** Text in one of the three sizes. */
    TextView text(Context c, String s, int sp, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (medium) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }
}
