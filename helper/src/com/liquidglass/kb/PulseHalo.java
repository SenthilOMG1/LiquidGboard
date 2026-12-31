package com.liquidglass.kb;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.lang.ref.WeakReference;

/**
 * A soft white glow ring OUTSIDE the selected emoji / GIF category chip, breathing slowly. Honor's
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
    private final GlowRing ring = new GlowRing();
    /** The lit chip's glass shape: view-local while measuring, then in the host's pixels. */
    private final RectF shape = new RectF(), next = new RectF();
    private final ValueAnimator pulse = ValueAnimator.ofFloat(0f, 1f);
    private float phase;
    private final int[] hostAt = new int[2], chipAt = new int[2], rowAt = new int[2];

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

    static PulseHalo showUniversal(PulseHalo current, View sel) {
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
        current.host.getLocationInWindow(current.hostAt);
        sel.getLocationInWindow(current.chipAt);
        chipShape(sel, current.next);
        current.next.offset(current.chipAt[0] - current.hostAt[0], current.chipAt[1] - current.hostAt[1]);
        if (!current.next.equals(current.shape)) {
            current.invalidateSelf();  // old position
            current.shape.set(current.next);
            // bounds hold the widest breath, so the pulse never clips
            float reach = REACH * sel.getResources().getDisplayMetrics().density;
            current.setBounds((int) Math.floor(current.shape.left - reach), (int) Math.floor(current.shape.top - reach),
                    (int) Math.ceil(current.shape.right + reach), (int) Math.ceil(current.shape.bottom + reach));
            current.invalidateSelf();
        }
        int left = current.clipLeft, right = current.clipRight;
        current.findRowEnds(sel, REACH * sel.getResources().getDisplayMetrics().density);
        if (current.clipLeft != left || current.clipRight != right) current.invalidateSelf();
        // breathe like the Honor ring (it stops itself once the keyboard hides; Slider clears it with the panel)
        if (!current.pulse.isStarted() && !Prefs.reducedMotion(sel.getContext())) current.pulse.start();
        return current;
    }

    /**
     * What can be seen of the chip's row, left and right in the host's px. The row may run on behind the button beside it, and
     * there the ring of a chip that is cut off stops with it. Past a chip that is whole there is room for its ring.
     */
    private void findRowEnds(View chip, float reach) {
        clipLeft = Integer.MIN_VALUE / 2;
        clipRight = Integer.MAX_VALUE / 2;
        View v = chip;
        for (int i = 0; i < 4 && v.getParent() instanceof View; i++) {
            v = (View) v.getParent();
            v.getLocationInWindow(rowAt);
            clipLeft = Math.max(clipLeft, rowAt[0] - hostAt[0]);
            clipRight = Math.min(clipRight, rowAt[0] - hostAt[0] + v.getWidth());
        }
        if (shape.left >= clipLeft) clipLeft -= Math.round(reach);
        if (shape.right <= clipRight) clipRight += Math.round(reach);
    }

    /** On a low row the glass sheet's edge is nearer than the ring reaches: a finer ring then, not one that runs over it. */
    private float fine(float dp) {
        View body = GlassBody.bodyRoot();
        android.graphics.Rect sheet = body == null ? null : GlassBody.slabRect(body);
        if (sheet == null || sheet.isEmpty()) return dp;
        body.getLocationInWindow(rowAt);
        float room = hostAt[1] + shape.top - rowAt[1] - sheet.top;
        return room <= 0f ? dp : dp * Math.max(0.5f, Math.min(1f, room / (REACH * dp)));
    }

    /** The ring starts at the chip's own glass edge: a circle for an icon, a wide pill for a word (GIF categories). */
    private static void chipShape(View chip, RectF out) {
        float w = chip.getWidth(), h = chip.getHeight(), d = GlassHeader.chipSize(chip);
        Object cap = chip.getTag(GlassStyle.TAG_CAP);
        if (d > 0f) out.set((w - d) / 2f, (h - d) / 2f, (w + d) / 2f, (h + d) / 2f);
        else if (chip.getBackground() instanceof GlassCaps.KeyDrawable && ((GlassCaps.KeyDrawable) chip.getBackground()).pill != null)
            out.set(((GlassCaps.KeyDrawable) chip.getBackground()).pill);
        else if (cap instanceof RectF) out.set((RectF) cap);
        else out.set(0f, 0f, w, h);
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

    @Override public void draw(Canvas c) {
        float dp = host.getResources().getDisplayMetrics().density;
        if (universal) {
            int saved = c.save();
            c.clipRect(clipLeft, getBounds().top, clipRight, getBounds().bottom);
            ring.draw(c, shape, phase, fine(dp));
            c.restoreToCount(saved);
            return;
        }
        View k = chip != null ? chip.get() : null;
        if (k == null || !k.isShown() || k.getWidth() == 0) return;
        host.getLocationInWindow(hostAt);
        k.getLocationInWindow(chipAt);
        chipShape(k, shape);
        shape.offset(chipAt[0] - hostAt[0], chipAt[1] - hostAt[1]);
        findRowEnds(k, REACH * dp);
        int saved = c.save();
        c.clipRect(clipLeft, shape.top - REACH * dp, clipRight, shape.bottom + REACH * dp);
        ring.draw(c, shape, phase, fine(dp));
        c.restoreToCount(saved);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
