package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Pure mode's glyphs for the bottom bar and the keys beside the space bar, drawn as thin outlines on a 24-unit grid. */
final class NavIcon extends Drawable {
    static final int EMOJI = 0, MIC = 1, GLOBE = 2;

    final int kind;
    private final float size;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color;
    private boolean pressed, shaded;
    private GlassCaps.KeyDrawable pane;          // universal look: the keys' glass, round, behind the glyph

    NavIcon(int kind, float density) {
        this.kind = kind;
        size = 25f * density;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.7f);
    }

    void set(int color, boolean pressed) {
        if (this.color == color && this.pressed == pressed) return;
        this.color = color;
        this.pressed = pressed;
        invalidateSelf();
    }

    /** A soft shadow round the glyph: white on a see-through sheet over a white app. */
    void shade(boolean on) {
        if (shaded == on) return;
        shaded = on;
        if (on) p.setShadowLayer(GlassLabels.SHADE_DP * 24f / 25f, 0f, 0f, GlassLabels.SHADE);   // in grid units
        else p.clearShadowLayer();
        invalidateSelf();
    }

    /** Drawn glass: white on a see-through sheet needs a pane of its own over a white app. */
    void pane(android.view.View host) {
        boolean want = PureBand.wanted(host.getContext());
        if (want == (pane != null)) { if (want) pane.refreshTuning(); return; }
        pane = want ? new GlassCaps.KeyDrawable(host, Glass.dark(host.getContext()), host.getResources().getDisplayMetrics().density) : null;
        if (want) { pane.round = true; pane.setBounds(getBounds()); }
        invalidateSelf();
    }

    @Override protected void onBoundsChange(Rect b) { if (pane != null) pane.setBounds(b); }

    void press(boolean on) { set(color, on); }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        if (pane != null) pane.draw(c);
        p.setColor(color);
        if (pressed) p.setAlpha(p.getAlpha() / 2);
        float s = Math.min(size, Math.min(b.width(), b.height())) / 24f * (pressed ? 0.9f : 1f);
        c.save();
        c.translate(b.exactCenterX(), b.exactCenterY());
        c.scale(s, s);
        if (kind == EMOJI) {
            p.setStyle(Paint.Style.STROKE);
            c.drawCircle(0, 0, 9.4f, p);
            c.drawArc(-4.8f, -4.4f, 4.8f, 5.2f, 25, 130, false, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(-3.3f, -2.6f, 1.25f, p);
            c.drawCircle(3.3f, -2.6f, 1.25f, p);
        } else if (kind == GLOBE) {
            p.setStyle(Paint.Style.STROKE);
            c.drawCircle(0, 0, 9.4f, p);
            c.drawOval(-4.2f, -9.4f, 4.2f, 9.4f, p);
            c.drawLine(-9.4f, 0, 9.4f, 0, p);
        } else {
            p.setStyle(Paint.Style.STROKE);
            c.drawRoundRect(-3f, -9.6f, 3f, 2.4f, 3f, 3f, p);
            c.drawArc(-6.2f, -6.8f, 6.2f, 5.6f, 0, 180, false, p);
            c.drawLine(0, 5.6f, 0, 9.4f, p);
        }
        c.restore();
    }

    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
