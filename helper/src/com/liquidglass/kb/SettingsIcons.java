package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Simple line icons drawn from paths on a 24 unit grid (no bitmaps, no emoji). */
final class SettingsIcons extends Drawable {
    static final int BACK = 0, CHEVRON = 1, GLASS = 2, FEEL = 3, AI = 4, EDIT = 5, INFO = 6, KEY = 7;

    private final int kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    SettingsIcons(int kind, int color) {
        this.kind = kind;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(1.75f);   // grid units: the canvas is scaled to the bounds
        p.setColor(color);
        build();
    }

    private void build() {
        switch (kind) {
            case BACK: path.moveTo(15, 5); path.lineTo(8, 12); path.lineTo(15, 19); break;
            case CHEVRON: path.moveTo(9, 5); path.lineTo(16, 12); path.lineTo(9, 19); break;
            case GLASS:   // lens: rounded square with a highlight arc
                path.addRoundRect(new RectF(4, 4, 20, 20), 5, 5, Path.Direction.CW);
                path.moveTo(8, 12); path.cubicTo(8, 9.8f, 9.8f, 8, 12, 8);
                break;
            case FEEL:    // device with vibration arcs
                path.addRoundRect(new RectF(9, 5, 15, 19), 2, 2, Path.Direction.CW);
                path.moveTo(5.5f, 9); path.lineTo(5.5f, 15);
                path.moveTo(18.5f, 9); path.lineTo(18.5f, 15);
                path.moveTo(2.5f, 10.5f); path.lineTo(2.5f, 13.5f);
                path.moveTo(21.5f, 10.5f); path.lineTo(21.5f, 13.5f);
                break;
            case AI:      // four-point sparkle
                path.moveTo(12, 3); path.cubicTo(12.6f, 8.4f, 15.6f, 11.4f, 21, 12);
                path.cubicTo(15.6f, 12.6f, 12.6f, 15.6f, 12, 21);
                path.cubicTo(11.4f, 15.6f, 8.4f, 12.6f, 3, 12);
                path.cubicTo(8.4f, 11.4f, 11.4f, 8.4f, 12, 3);
                break;
            case EDIT:    // text cursor
                path.moveTo(9, 4); path.lineTo(15, 4); path.moveTo(9, 20); path.lineTo(15, 20);
                path.moveTo(12, 4); path.lineTo(12, 20);
                break;
            case INFO:
                path.addCircle(12, 12, 8.5f, Path.Direction.CW);
                path.moveTo(12, 11); path.lineTo(12, 16.5f);
                path.moveTo(12, 7.8f); path.lineTo(12, 7.9f);
                break;
            default:      // KEY: a keyboard
                path.addRoundRect(new RectF(3, 6, 21, 18), 3, 3, Path.Direction.CW);
                path.moveTo(7, 10); path.lineTo(7, 10.1f);
                path.moveTo(12, 10); path.lineTo(12, 10.1f);
                path.moveTo(17, 10); path.lineTo(17, 10.1f);
                path.moveTo(8, 14); path.lineTo(16, 14);
        }
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f);
        c.scale(s, s);
        c.drawPath(path, p);
        c.restore();
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
