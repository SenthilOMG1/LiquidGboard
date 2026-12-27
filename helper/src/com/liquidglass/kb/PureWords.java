package com.liquidglass.kb;

import static com.liquidglass.kb.GlassStyle.TAG_CAP;
import static com.liquidglass.kb.GlassStyle.TAG_CAP_R;
import static com.liquidglass.kb.GlassStyle.headerDrop;
import static com.liquidglass.kb.GlassStyle.shiftContent;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Pure mode, part 9: suggested words without a pill round each. The whole cell lights up like glass while
 * it is pressed, which also shows how much of the bar belongs to the word. Same in both looks.
 */
final class PureWords {
    private PureWords() {}

    static boolean wanted(View cell) { return PurePrefs.on(cell.getContext()); }

    static void style(View cell, String sig, float dp) {
        String own = sig + ":" + cell.getWidth() + "x" + cell.getHeight() + ":plain word";
        Drawable b = cell.getBackground();
        if (own.equals(Glass.styled.get(cell)) && b instanceof GlassCaps.Probe && ((GlassCaps.Probe) b).flash != null) return;
        Glass.styled.put(cell, own);
        GlassSkin.stripBackgrounds(cell);
        if (HonorGlass.available()) HonorGlass.clear(cell);
        cell.setTag(TAG_CAP, null);                          // no shape: nothing for the neighbours' glass to melt into
        cell.setTag(TAG_CAP_R, null);
        cell.setTag(GlassCandidates.TAG_WORD, null);
        float drop = GlassHeader.inHeader(cell) ? headerDrop(dp) : 0f;
        shiftContent(cell, drop);
        GlassCaps.Probe probe = new GlassCaps.Probe(cell, null, 0);
        probe.flash = new Flash(probe, dp, drop);
        cell.setBackground(probe);
    }

    /** The light under a pressed word. */
    static final class Flash {
        private final Drawable host;
        private final float dp, drop;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF shape = new RectF();
        private ValueAnimator anim;
        private float light;
        private final LightGlass glass = new LightGlass();

        Flash(Drawable host, float dp, float drop) {
            this.host = host;
            this.dp = dp;
            this.drop = drop;
            fill.setColor(0xffffffff);
            rim.setColor(0xffffffff);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(dp);
        }

        void press(boolean down) {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(light, down ? 1f : 0f);
            anim.setDuration(down ? 60 : 260);
            anim.addUpdateListener(a -> { light = (Float) a.getAnimatedValue(); host.invalidateSelf(); });
            anim.start();
        }

        void reset() {
            if (anim != null) anim.cancel();
            anim = null;
            light = 0f;
        }

        void draw(Canvas c, Rect b) {
            if (light <= 0f) return;
            float h = Math.max(0f, Math.min(b.height() - 12 * dp, 40 * dp)), cy = b.exactCenterY() + drop;
            shape.set(b.left + 4 * dp, cy - h / 2f, b.right - 4 * dp, cy + h / 2f);
            if (glass.draw(c, shape, h / 2f, dp, 0.14f, light)) return;
            fill.setAlpha(Math.round(0x2e * light));
            rim.setAlpha(Math.round(0x4d * light));
            c.drawRoundRect(shape, h / 2f, h / 2f, fill);
            shape.inset(dp / 2f, dp / 2f);
            c.drawRoundRect(shape, h / 2f, h / 2f, rim);
        }
    }
}
