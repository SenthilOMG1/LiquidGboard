package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Universal counterpart of Honor's fingertip light: a soft white pool inside a drawn glass cap that
 * follows the finger (the Goo spring's own finger position) and fades with its press amount. One
 * unit radial gradient per drawable, moved with the canvas: nothing is allocated per frame.
 * Draws nothing when the key has no Goo spring or is idle.
 */
final class FingerGlow {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF clipRect = new RectF();
    private final float[] at = new float[3];
    private float clipRadius = -1f, gradientRadius = -1f;
    private boolean gradientDark;

    void draw(Canvas c, View key, RectF cap, float radius, boolean dark, float dp) {
        if (!Goo.finger(key, at)) return;
        float amount = Math.min(1f, at[2]);
        float reach = Math.max(28f * dp, Math.max(cap.width(), cap.height()) * 0.5f);
        if (gradientRadius != reach || gradientDark != dark || paint.getShader() == null) {
            paint.setShader(new RadialGradient(0f, 0f, reach, dark ? 0x2cffffff : 0x73ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
            gradientRadius = reach;
            gradientDark = dark;
        }
        if (!clipRect.equals(cap) || clipRadius != radius) {
            clipRect.set(cap);
            clipRadius = radius;
            clip.reset();
            clip.addRoundRect(clipRect, radius, radius, Path.Direction.CW);
        }
        float x = Math.max(cap.left, Math.min(cap.right, at[0]));
        float y = Math.max(cap.top, Math.min(cap.bottom, at[1]));
        paint.setAlpha(Math.round(255 * amount));
        int saved = c.save();
        c.clipPath(clip);
        c.translate(x, y);
        c.drawCircle(0f, 0f, reach, paint);
        c.restoreToCount(saved);
    }
}
