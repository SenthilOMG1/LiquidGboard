package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * The accent picker's 70 % frost, painted on its real glass (Honor). The picker is the keyboard's
 * own sub-window: the system blur behind it reaches the app, never the keys under it, so without
 * this the number row read through the accents sharp.
 */
final class PickerFrost extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r;
    private final float rad;

    PickerFrost(RectF r, float rad, int col) {
        this.r = new RectF(r);
        this.rad = rad;
        p.setColor(col);
    }

    @Override public void draw(Canvas c) { c.drawRoundRect(r, rad, rad, p); }
    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
