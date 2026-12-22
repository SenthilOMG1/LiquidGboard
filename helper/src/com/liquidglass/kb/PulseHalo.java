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
    /** Widest the ring gets past the chip (dp): thin, so it never leaves the keyboard or gets cut by the row. */
    private static final float REACH = 4.5f;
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
                // panel closed: no idle animation. The host can be a shared ancestor that stays visible, so
                // the chip itself counts too (Honor ring; the universal one is cleared by its category track)
                View k = chip != null ? chip.get() : null;
                boolean chipGone = !universal && (k == null || !k.isShown() || !k.isAttachedToWindow());
                if (!PulseHalo.this.host.isShown() || chipGone) { stop(); return; }
                phase = (Float) a.getAnimatedValue();
                invalidateSelf();
            }
        });
    }

    /** Glow round {@code sel} (a chip in the categories row). */
    static void on(View sel) {
        if (!(sel.getParent() instanceof View) || !(((View) sel.getParent()).getParent() instanceof ViewGroup)) return;
        ViewGroup host = (ViewGroup) ((View) sel.getParent()).getParent();     // chip -> row -> header
        // the ring reaches ~4 dp past the chip: climb until a view holds all of it (the header strip
        // is only as tall as the row, so its bounds cut the glow off flat top and bottom)
        float need = Math.min(sel.getWidth(), sel.getHeight()) / 2f + REACH * sel.getResources().getDisplayMetrics().density;
        int[] at = new int[2], hat = new int[2];
        sel.getLocationInWindow(at);
        float cyWin = at[1] + sel.getHeight() / 2f;
        for (int i = 0; i < 6; i++) {
            host.getLocationInWindow(hat);
            if (cyWin - need >= hat[1] && cyWin + need <= hat[1] + host.getHeight()) break;
            if (!(host.getParent() instanceof ViewGroup)) break;
            host = (ViewGroup) host.getParent();
        }
        if (halo == null || halo.host != host) {
            if (halo != null) halo.remove();
            halo = new PulseHalo(host);
            host.getOverlay().add(halo);
        }
        View was = halo.chip != null ? halo.chip.get() : null;
        if (was != sel) halo.chip = new WeakReference<>(sel);
        if (halo.getBounds().width() != host.getWidth() || halo.getBounds().height() != host.getHeight())
            halo.setBounds(0, 0, host.getWidth(), host.getHeight());
        if (Prefs.reducedMotion(sel.getContext())) {                    // "remove animations": a still ring, like universal
            if (halo.pulse.isStarted()) halo.pulse.cancel();
            if (halo.phase != 0.5f) { halo.phase = 0.5f; halo.invalidateSelf(); }
        } else if (!halo.pulse.isStarted()) halo.pulse.start();         // its frames redraw the ring (called before every frame: no extra invalidate)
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
            current.attached = true;
        } else if (!current.attached) {                // its pulse stopped it while the keyboard hid: back on
            host.getOverlay().add(current);
            current.attached = true;
        }
        // the row's edges hide a chip scrolled out of view, but the ring itself reaches 13 dp past
        // its chip: clipped at the row, the first / last category's glow was cut flat on the outside
        int pad = Math.round(REACH * sel.getResources().getDisplayMetrics().density);
        left -= pad;
        right += pad;
        if (current.clipLeft != left || current.clipRight != right) {
            current.clipLeft = left;
            current.clipRight = right;
            current.invalidateSelf();
        }
        current.host.getLocationInWindow(current.hostAt);
        sel.getLocationInWindow(current.chipAt);
        float x = current.chipAt[0] - current.hostAt[0] + sel.getWidth() / 2f;
        float y = current.chipAt[1] - current.hostAt[1] + sel.getHeight() / 2f;
        float radius = chipRadius(sel);
        if (current.cx != x || current.cy != y || current.radius != radius) {
            current.invalidateSelf();  // old position
            current.updateRing(x, y, radius);
            // bounds hold the widest breath, so the pulse never clips
            float reach = radius + REACH * sel.getResources().getDisplayMetrics().density;
            current.setBounds((int) Math.floor(x - reach), (int) Math.floor(y - reach),
                    (int) Math.ceil(x + reach), (int) Math.ceil(y + reach));
            current.invalidateSelf();
        }
        // breathe like the Honor ring (it stops itself once the keyboard hides; Slider clears it with the panel)
        if (!current.pulse.isStarted() && !Prefs.reducedMotion(sel.getContext())) current.pulse.start();
        return current;
    }

    /** The ring starts at the chip's own glass edge. */
    private static float chipRadius(View chip) {
        float d = GlassHeader.chipSize(chip);
        return (d > 0f ? d : Math.min(chip.getWidth(), chip.getHeight())) / 2f;
    }

    void clearUniversal() {
        remove();
    }

    /** Glass turned off: no ring, no animation. */
    static void off() {
        if (halo != null) halo.stop();
    }

    private void stop() {
        pulse.cancel();
        remove();
        if (halo == this) halo = null;
    }

    private boolean attached;

    private void remove() {
        pulse.cancel();
        attached = false;
        try { host.getOverlay().remove(this); } catch (Throwable ignored) {}
    }

    @Override public void invalidateSelf() {
        super.invalidateSelf();
        if (!universal) host.invalidate();
    }

    private float cx, cy, radius, reach;

    @Override public void draw(Canvas c) {
        if (universal) {
            if (pulse.isRunning()) updateRing(cx, cy, radius);   // this frame's breath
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
        float r = chipRadius(k);
        float cx = chipAt[0] - hostAt[0] + k.getWidth() / 2f, cy = chipAt[1] - hostAt[1] + k.getHeight() / 2f;
        updateRing(cx, cy, r);
        c.drawCircle(cx, cy, reach, p);
    }

    // One gradient per breath step (LEVELS steps) for the current ring position: after one breath the
    // pulse allocates nothing. A step is ~4 alpha units and <0.05 dp of reach: invisible.
    private static final int LEVELS = 32;
    private final Shader[] ringCache = new Shader[LEVELS + 1];
    private final float[] reachCache = new float[LEVELS + 1];
    private float cacheX = Float.NaN, cacheY, cacheR;

    private void updateRing(float cx, float cy, float r) {
        if (cx != cacheX || cy != cacheY || r != cacheR) {            // the ring moved / resized: new gradients
            java.util.Arrays.fill(ringCache, null);
            cacheX = cx; cacheY = cy; cacheR = r;
        }
        this.cx = cx;
        this.cy = cy;
        radius = r;
        int q = Math.max(0, Math.min(LEVELS, Math.round(phase * LEVELS)));
        Shader sh = ringCache[q];
        if (sh == null) {
            float ph = q / (float) LEVELS;
            float dp = host.getResources().getDisplayMetrics().density;
            float rch = r + (2.5f + 1.5f * ph) * dp;                     // a thin ring hugging the chip, breathing a little
            int a = (int) (110 + 120 * ph);                              // and brightens with it
            float in = Math.max(0f, (r - 2f * dp) / rch), edge = Math.min(0.99f, r / rch);
            sh = ringCache[q] = new RadialGradient(cx, cy, rch,
                    new int[]{0x00ffffff, 0x00ffffff, (a << 24) | 0xffffff, 0x00ffffff},
                    new float[]{0f, in, edge, 1f}, Shader.TileMode.CLAMP);
            reachCache[q] = rch;
        }
        reach = reachCache[q];
        if (p.getShader() != sh) p.setShader(sh);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
