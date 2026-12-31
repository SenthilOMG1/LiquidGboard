package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * The thin light on the rim of MagicOS glass, for keys, buttons, pills and the keyboard's sheet.
 *
 * The glass is the system's own. But the system works this light out on the processor, for every piece and in every
 * picture, and only follows the light's angle in its curved corner shape, which is slow as well: on a mid-range phone the
 * two cost more than all the rest of the glass (39 pictures a second while typing, 60 without them). In the plain corner
 * shape the glass looks the same ({@link HonorGlass#plainLens}), so these use that one and this line is painted here, the
 * way the system paints it: along the edge, brightest where the light's direction meets the rim and opposite, fading
 * evenly to both sides as seen from the middle. Its strength, width and reach are measured, on 160 sizes and corners.
 */
final class RimLight extends Drawable {
    /** Where the light comes from, in degrees (0 = right, clockwise). */
    static final int ANGLE = 235;

    private static final int TAG = 0x6c6b009e;              // on a view of glass: its light

    private final RectF shape, line = new RectF();
    private final float radius, thickness;
    private final int colour;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private View over;                                      // set: it lies over this view, not on a key's background

    private RimLight(RectF shape, float radius, int colour, float thickness) {
        this.shape = new RectF(shape);
        this.radius = radius;
        this.colour = colour;
        this.thickness = thickness;
        float wide = thickness / 2f;
        line.set(shape);
        line.inset(wide / 2f, wide / 2f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(wide);
        paint.setShader(fade(shape, radius, colour));
    }

    /**
     * Honor's own icon edge light (launcher: thickness 4, #99ffffff). Ours ran the colour to full white as the slider
     * rose: the lit arcs saturated and their ends read as hard cuts. The slider now mostly widens the light;
     * brightness stays below saturation.
     */
    static int colour(float edge, boolean dark) {
        return (int) Math.min(dark ? 0xc0 : 0xd8, (dark ? 0x99 : 0xb3) * Math.min(1f, 0.5f + 0.5f * edge / 0.7f)) << 24 | 0xffffff;
    }

    static float thickness(float edge) {
        return Math.min(7f, 4f * (0.6f + 0.4f * edge / 0.7f));
    }

    /** This piece's light is painted here. (The AI rainbow round the sheet stays the system's.) */
    static boolean paints(HonorGlass.Kind kind, RectF shape, float radius) {
        if (shape == null || shape.isEmpty() || radius < 1f) return false;
        if (kind == HonorGlass.Kind.KEY || kind == HonorGlass.Kind.ACCENT) return true;
        return (kind == HonorGlass.Kind.BODY || kind == HonorGlass.Kind.PANEL) && !HonorGlass.aiEdgeOn();
    }

    static void put(View v, HonorGlass.Kind kind, RectF shape, float radius, float edge, boolean dark) {
        if (edge <= 0.01f) { clear(v); return; }
        int colour = colour(edge, dark);
        float thickness = thickness(edge);
        Object o = v.getTag(TAG);
        if (o instanceof RimLight && ((RimLight) o).is(shape, radius, colour, thickness)) return;
        clear(v);
        RimLight light = new RimLight(shape, radius, colour, thickness);
        v.setTag(TAG, light);
        if (kind == HonorGlass.Kind.BODY || kind == HonorGlass.Kind.PANEL) over(v);
        else v.invalidate();                                // a key's background paints it: GlassCaps.Probe
    }

    /** For glass on a view that has no such background: its light lies over the view. */
    static void over(View v) {
        Object o = v.getTag(TAG);
        if (!(o instanceof RimLight) || ((RimLight) o).over != null) return;
        RimLight light = (RimLight) o;
        light.over = v;
        light.setBounds(0, 0, v.getWidth(), v.getHeight());
        v.getOverlay().add(light);
    }

    static void clear(View v) {
        Object o = v.getTag(TAG);
        if (!(o instanceof RimLight)) return;
        v.setTag(TAG, null);
        if (((RimLight) o).over != null) v.getOverlay().remove((RimLight) o);
        else v.invalidate();
    }

    static void draw(View key, Canvas c) {
        Object o = key.getTag(TAG);
        if (o instanceof RimLight) ((RimLight) o).draw(c);
    }

    private boolean is(RectF s, float r, int col, float t) {
        return radius == r && colour == col && thickness == t && shape.equals(s);
    }

    @Override public void draw(Canvas c) {
        float r = Math.max(0f, radius - paint.getStrokeWidth() / 2f);
        if (over == null) { c.drawRoundRect(line, r, r, paint); return; }
        int saved = c.save();
        c.clipRect(0, 0, over.getWidth(), over.getHeight());     // the strip below the keyboard: its shape starts far above it
        c.drawRoundRect(line, r, r, paint);
        c.restoreToCount(saved);
    }

    /**
     * The colour round the piece, by the angle seen from its middle: full in the light's direction and opposite, gone
     * {@link #reach} degrees on. A piece more than four times as wide as high (a row of tabs, the space bar in landscape)
     * has its whole upper and lower edge lit, up to where the corners turn away.
     */
    private static SweepGradient fade(RectF shape, float radius, int colour) {
        int full = Math.round((colour >>> 24) * PEAK) << 24 | colour & 0xffffff, none = colour & 0xffffff;
        float w = shape.width() / 2f, h = shape.height() / 2f, from;
        int[] colours;
        float[] at;
        if (w <= 4f * h) {
            float reach = reach(2f * w, 2f * h, radius) / 360f;
            from = ANGLE - 270;                             // the two bright spots at a quarter and three quarters: no seam in between
            colours = new int[]{none, none, full, none, none, full, none, none};
            at = new float[]{0f, 0.25f - reach, 0.25f, 0.25f + reach, 0.75f - reach, 0.75f, 0.75f + reach, 1f};
        } else {
            from = angle(w - radius * 0.19f, h - radius * 0.41f);           // on the corner's arc, 36 degrees from its side
            float lit = (angle(w - radius, h) - from) / 360f, dark = 0.5f - 2f * from / 360f;
            colours = new int[]{none, full, full, none, none, full, full, none, none};
            at = new float[]{0f, lit, dark - lit, dark, 0.5f, 0.5f + lit, 0.5f + dark - lit, 0.5f + dark, 1f};
        }
        SweepGradient g = new SweepGradient(shape.centerX(), shape.centerY(), colours, at);
        Matrix turn = new Matrix();
        turn.setRotate(from, shape.centerX(), shape.centerY());
        g.setLocalMatrix(turn);
        return g;
    }

    private static float angle(float x, float y) { return (float) Math.toDegrees(Math.atan2(y, x)); }

    /** The system's light is this much of its colour's strength. */
    private static final float PEAK = 0.68f;

    /** How far the light runs to each side of its brightest spot, in degrees seen from the middle. */
    static float reach(float w, float h, float radius) {
        if (radius >= Math.min(w, h) / 2f - 0.5f) return 32f;                  // a circle, and a pill of any length
        float wide = w / h, corner = Math.max(0f, radius / Math.min(w, h) - 0.1f);
        double r = Math.toDegrees(Math.atan(Math.pow(wide, 1.2))) - 32f * corner * Math.min(1f, Math.max(0f, (2f - wide) / 0.8f));
        return (float) Math.max(8.0, Math.min(89.0, r));
    }

    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
