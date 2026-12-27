package com.liquidglass.kb;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.hihonor.android.graphics.material.HnLiquidGlassMaterial;
import com.hihonor.android.graphics.material.HnMaterialManager;
import com.hihonor.android.graphics.material.atomiceffect.BlurParamEx;
import com.hihonor.android.graphics.material.atomiceffect.EdgeLightParamEx;
import com.hihonor.android.graphics.material.atomiceffect.GlassParamEx;
import com.hihonor.android.graphics.material.atomiceffect.ShadowParamEx;

/**
 * What the tab lens ({@link TabLens}) is made of. MagicOS: the recipe of its bottom tabs' "follow indicator"
 * (Gallery, Clock): clear, untinted glass that bends whatever is under it. Other phones: a clear drop of light
 * from our own shader ({@link LightGlass}), its icons bent by {@link LensBend}; painted plainly before Android 13.
 */
final class LensGlass {
    private LensGlass() {}

    static void put(View lens, int w, int h, boolean dark) {
        if (HonorGlass.available()) {
            try { honor(lens, w, h, dark); return; } catch (Throwable t) { L.e("tab lens glass", t); }
        }
        lens.setBackground(new Drop(dark, lens.getResources().getDisplayMetrics().density));
    }

    private static void honor(View lens, int w, int h, boolean dark) {
        Context c = lens.getContext();
        boolean frosted = Prefs.b(c, Prefs.FOLLOW_SYSTEM) && SystemGlass.read(c).frosted();
        HnLiquidGlassMaterial m = new HnLiquidGlassMaterial();
        m.setShapeParamEx(HonorGlass.rectShape(new RectF(0, 0, w, h), h / 2f));
        BlurParamEx blur = new BlurParamEx();
        blur.setRadius(0f);
        blur.setSaturation(1.2f);
        blur.setSigma(2f);
        blur.setBlurMode(2);
        blur.setMultiMaskColors(new int[]{0x1af7f7f7, 0x00ffffff}, new BlendMode[]{BlendMode.SRC_OVER, BlendMode.SRC_OVER});
        m.setBlurParamEx(blur);
        GlassParamEx g = new GlassParamEx();
        g.setMaskColor(0);
        g.setOpacity(0.3f);
        g.setRefraction(frosted ? 0f : 0.13f);          // Settings > Transparency "frosted": nothing bends anywhere
        g.setThickness(0.6f);
        g.setDepth(0.52f);
        g.setDispersion(frosted ? 0f : 0.2f);
        m.setGlassParamEx(g);
        EdgeLightParamEx e = new EdgeLightParamEx(248, 6f);
        e.setColor(((dark ? 128 : 230) << 24) | 0xffffff);
        m.setEdgeLightParamEx(e);
        java.util.ArrayList<ShadowParamEx> shadow = new java.util.ArrayList<>();
        shadow.add(new ShadowParamEx(0f, 4f, 30f, 0x1a000000, 2));
        try { m.setShadowParamExs(shadow); } catch (Throwable ignored) {}
        // A view that draws nothing gets no material at all: one invisible speck of colour keeps it alive.
        // No options: with "layer backdrop" the glass sees only the bar, without it the icons bend too.
        lens.setBackgroundColor(0x01808080);
        HnMaterialManager.setHnMaterial(lens, m, null);
    }

    /** Clear drop: almost no fill (the icons are under it), a lit rim, a hint of light at the top. */
    private static final class Drop extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float stroke;
        private final boolean dark;
        private final LightGlass light = new LightGlass();

        Drop(boolean dark, float dp) {
            this.dark = dark;
            stroke = 1.5f * dp;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(stroke);
        }

        @Override protected void onBoundsChange(android.graphics.Rect b) {
            fill.setShader(new LinearGradient(0, b.top, 0, b.bottom, new int[]{0x2effffff, 0x0affffff, 0x1affffff},
                    null, Shader.TileMode.CLAMP));
            // light glass over a white app: the rim needs a dark side or the drop disappears
            rim.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{0xd0ffffff, dark ? 0x30ffffff : 0x30000000, dark ? 0x90ffffff : 0x48000000},
                    null, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            r.set(getBounds());
            if (dark && light.draw(c, r, r.height() / 2f, stroke / 1.5f, 0.05f, 1f)) return;
            c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
            r.inset(stroke / 2f, stroke / 2f);
            c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, rim);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
