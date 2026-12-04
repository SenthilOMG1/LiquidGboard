package com.liquidglass.kb;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.lang.ref.WeakReference;

/**
 * A soft white glow ring OUTSIDE the selected emoji category chip, breathing slowly. Honor's
 * material only draws inside a view's own shape, so the halo is drawn: an overlay on the header
 * row (above the bar, so it isn't clipped to the chips' height), clear in the middle so the chip's
 * real glass and its icon stay untouched. It follows the chip while the row scrolls, and stops
 * animating as soon as the header is off screen.
 */
final class PulseHalo extends Drawable {
    private static PulseHalo halo;
    private boolean universal;
    private int clipLeft, clipRight;

    private final View host;
    private WeakReference<View> chip;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator pulse = ValueAnimator.ofFloat(0f, 1f);
    private float phase;
    private final int[] hostAt = new int[2], chipAt = new int[2];

    private PulseHalo(View host) {
        this.host = host;
        pulse.setDuration(1300);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(new AccelerateDecelerateInterpolator());
        pulse.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                if (!PulseHalo.this.host.isShown()) { stop(); return; }   // panel closed: no idle animation
                phase = (Float) a.getAnimatedValue();
                invalidateSelf();
            }
        });
    }

    /** Glow round {@code sel} (a chip in the categories row). */
    static void on(View sel) {
        if (!(sel.getParent() instanceof View) || !(((View) sel.getParent()).getParent() instanceof ViewGroup)) return;
        ViewGroup host = (ViewGroup) ((View) sel.getParent()).getParent();     // chip -> row -> header (taller than the row)
        if (halo == null || halo.host != host) {
            if (halo != null) halo.remove();
            halo = new PulseHalo(host);
            host.getOverlay().add(halo);
        }
        View was = halo.chip != null ? halo.chip.get() : null;
        if (was != sel) halo.chip = new WeakReference<>(sel);
        if (halo.getBounds().width() != host.getWidth() || halo.getBounds().height() != host.getHeight())
            halo.setBounds(0, 0, host.getWidth(), host.getHeight());
        if (!halo.pulse.isStarted()) halo.pulse.start();               // its frames redraw the ring (called before every frame: no extra invalidate)
    }

    static PulseHalo showUniversal(PulseHalo current, View sel, int left, int right) {
        // Use the window overlay to escape both the scrolling track and the toolbar outline.
        View host = sel.getRootView();
        if (current == null || current.host != host) {
            if (current != null) current.clearUniversal();
            current = new PulseHalo(host);
            current.universal = true;
            current.phase = 0.5f;
            host.getOverlay().add(current);
        }
        if (current.clipLeft != left || current.clipRight != right) {
            current.clipLeft = left;
            current.clipRight = right;
            current.invalidateSelf();
        }
        current.host.getLocationInWindow(current.hostAt);
        sel.getLocationInWindow(current.chipAt);
        float x = current.chipAt[0] - current.hostAt[0] + sel.getWidth() / 2f;
        float y = current.chipAt[1] - current.hostAt[1] + sel.getHeight() / 2f;
        float radius = Math.min(sel.getWidth(), sel.getHeight()) / 2f;
        if (current.cx != x || current.cy != y || current.radius != radius) {
            current.invalidateSelf();  // old position
            current.updateRing(x, y, radius);
            float reach = current.reach;
            current.setBounds((int) Math.floor(x - reach), (int) Math.floor(y - reach),
                    (int) Math.ceil(x + reach), (int) Math.ceil(y + reach));
            current.invalidateSelf();
        }
        return current;
    }

    void clearUniversal() {
        remove();
    }

    private void stop() {
        pulse.cancel();
        remove();
        if (halo == this) halo = null;
    }

    private void remove() {
        pulse.cancel();
        try { host.getOverlay().remove(this); } catch (Throwable ignored) {}
    }

    @Override public void invalidateSelf() {
        super.invalidateSelf();
        if (!universal) host.invalidate();
    }

    private float cx, cy, radius, reach;

    @Override public void draw(Canvas c) {
        if (universal) {
            int saved = c.save();
            c.clipRect(clipLeft, getBounds().top, clipRight, getBounds().bottom);
            c.drawCircle(cx, cy, reach, p);
            c.restoreToCount(saved);
            return;
        }
        View k = chip != null ? chip.get() : null;
        if (k == null || !k.isShown() || k.getWidth() == 0) return;
        host.getLocationInWindow(hostAt);
        k.getLocationInWindow(chipAt);
        float r = Math.min(k.getWidth(), k.getHeight()) / 2f;
        float cx = chipAt[0] - hostAt[0] + k.getWidth() / 2f, cy = chipAt[1] - hostAt[1] + k.getHeight() / 2f;
        updateRing(cx, cy, r);
        c.drawCircle(cx, cy, reach, p);
    }

    private void updateRing(float cx, float cy, float r) {
        this.cx = cx;
        this.cy = cy;
        radius = r;
        float dp = host.getResources().getDisplayMetrics().density;
        reach = r + (7f + 5f * phase) * dp;                       // the ring breathes out and back
        int a = (int) (110 + 120 * phase);                              // and brightens with it
        float in = Math.max(0f, (r - 2f * dp) / reach), edge = Math.min(0.99f, r / reach);
        p.setShader(new RadialGradient(cx, cy, reach,
                new int[]{0x00ffffff, 0x00ffffff, (a << 24) | 0xffffff, 0x00ffffff},
                new float[]{0f, in, edge, 1f}, Shader.TileMode.CLAMP));
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
