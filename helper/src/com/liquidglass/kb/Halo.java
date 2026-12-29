package com.liquidglass.kb;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.BlendModeColorFilter;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.widget.TextView;

/**
 * Universal look: letters and icons are white and lie on whatever the app shows. The clearer the sheet, the stronger
 * the soft shadow round them; under a smoky sheet none is needed, and over a dark app it can't be seen. (Honor's
 * glass picks black or white letters itself.)
 */
final class Halo {
    private Halo() {}

    private static final int TAG = 0x6c6b008f;
    private static final float DP = 2.5f;

    /** Its colour, 0 = none needed. */
    private static int color(Context c) {
        if (HonorGlass.available() || !Prefs.b(c, Prefs.GLASS_ON) || !Prefs.b(c, Prefs.READABLE)) return 0;
        float a = (0.60f - GlassTune.smoke(c, true, 0f)) * 1.8f;
        return a < 0.05f ? 0 : Math.round(255 * Math.min(0.75f, a)) << 24;
    }

    static void text(TextView t, boolean on) {
        int want = on ? color(t.getContext()) : 0;
        Integer had = (Integer) t.getTag(TAG);
        if (had == null ? want == 0 || t.getShadowRadius() > 0f : had == want) return;   // a shadow of Gboard's own stays
        t.setTag(TAG, want == 0 ? null : (Object) want);
        t.setShadowLayer(want == 0 ? 0f : DP * t.getResources().getDisplayMetrics().density, 0f, 0f, want);
    }

    /** {@code unit}: how many of the paint's units make a dp. */
    static void paint(Paint p, Context c, float unit) {
        int want = color(c);
        if (want == 0) p.clearShadowLayer();
        else p.setShadowLayer(DP * unit, 0f, 0f, want);
    }

    private static RenderEffect effect;
    private static int effectColor;
    private static float effectRadius;

    /** The same for an icon view. */
    static void icon(View v, boolean on) {
        if (Build.VERSION.SDK_INT < 31) return;
        int want = on ? color(v.getContext()) : 0;
        Integer had = (Integer) v.getTag(TAG);
        if (had == null ? want == 0 : had == want) return;
        v.setTag(TAG, want == 0 ? null : (Object) want);
        if (want == 0) { v.setRenderEffect(null); return; }
        float r = DP * 0.6f * v.getResources().getDisplayMetrics().density;
        if (effect == null || effectColor != want || effectRadius != r) {
            RenderEffect shade = RenderEffect.createColorFilterEffect(new BlendModeColorFilter(want, BlendMode.SRC_IN),
                    RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL));
            effect = RenderEffect.createBlendModeEffect(shade, RenderEffect.createOffsetEffect(0f, 0f), BlendMode.SRC_OVER);
            effectColor = want;
            effectRadius = r;
        }
        v.setRenderEffect(effect);
    }
}
