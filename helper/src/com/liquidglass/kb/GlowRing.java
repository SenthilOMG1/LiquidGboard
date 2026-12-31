package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The drawing of {@link PulseHalo}: a thin white glow hugging a chip's outline, clear inside. A round chip
 * gets a ring; a wide one (a GIF category's word) the same ring cut in two halves, one round each end,
 * joined by straight bands. The gradients sit round the origin, so scrolling the row reuses them.
 */
final class GlowRing {
    /** Gradients per breath: a step is ~4 alpha units and <0.05 dp of reach, invisible. */
    private static final int LEVELS = 32;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shader[] ends = new Shader[LEVELS + 1], bands = new Shader[LEVELS + 1];
    private final float[] reaches = new float[LEVELS + 1];
    private float radius = Float.NaN, scale;

    /** @param chip the chip's glass shape, @param phase 0..1 of a breath, @param dp the display density, less for a finer ring */
    void draw(Canvas c, RectF chip, float phase, float dp) {
        float r = Math.min(chip.width(), chip.height()) / 2f;
        if (r <= 0f) return;
        if (r != radius || Math.abs(dp - scale) > 0.01f) {               // another chip size: new gradients
            java.util.Arrays.fill(ends, null);
            java.util.Arrays.fill(bands, null);
            radius = r;
            scale = dp;
        }
        int q = Math.max(0, Math.min(LEVELS, Math.round(phase * LEVELS)));
        if (ends[q] == null) make(q, r, dp);
        float reach = reaches[q];
        int half = Math.round(chip.width() / 2f - r);                    // whole pixels: no seam where the parts meet
        int saved = c.save();
        c.translate(half > 0 ? Math.round(chip.centerX()) : chip.centerX(), chip.centerY());
        p.setShader(ends[q]);
        if (half <= 0) {
            c.drawCircle(0f, 0f, reach, p);
        } else {
            c.translate(-half, 0f);
            c.drawRect(-reach, -reach, 0f, reach, p);
            c.translate(2 * half, 0f);
            c.drawRect(0f, -reach, reach, reach, p);
            c.translate(-half, 0f);
            p.setShader(bands[q]);
            c.drawRect(-half, -reach, half, reach, p);
        }
        c.restoreToCount(saved);
    }

    private void make(int q, float r, float dp) {
        float phase = q / (float) LEVELS;
        float reach = r + (2.5f + 1.5f * phase) * dp;                    // breathes a little
        int lit = ((int) (110 + 120 * phase) << 24) | 0xffffff, clear = 0x00ffffff;   // and brightens with it
        float in = Math.max(0f, (r - 2f * dp) / reach), edge = Math.min(0.99f, r / reach);
        ends[q] = new RadialGradient(0f, 0f, reach, new int[]{clear, clear, lit, clear},
                new float[]{0f, in, edge, 1f}, Shader.TileMode.CLAMP);
        // the same profile straight up and down from the middle line
        bands[q] = new LinearGradient(0f, -reach, 0f, reach, new int[]{clear, lit, clear, clear, lit, clear},
                new float[]{0f, (1f - edge) / 2f, (1f - in) / 2f, (1f + in) / 2f, (1f + edge) / 2f, 1f}, Shader.TileMode.CLAMP);
        reaches[q] = reach;
    }
}
