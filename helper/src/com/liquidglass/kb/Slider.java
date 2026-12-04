package com.liquidglass.kb;

import android.graphics.RectF;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.WeakHashMap;

/**
 * Liquid-glass selection slider for tab bars (emoji categories, expression tabs), MagicOS
 * "follow indicator" style: ONE glass lens that glides to the selected item, stretching with
 * speed like a drop being dragged, squashing slightly, then settling with a little wobble.
 *
 * The lens is a glass shape on the bar view itself (a material on a parent renders behind its
 * children), so the icons stay on top. Gboard's own solid selection fill is hidden.
 */
final class Slider {
    interface Picker { View selected(ViewGroup track); }

    private static final int TAG_SLIDER = 0x6c6b0021;

    private final ViewGroup track;
    private final Picker picker;
    private final float inset;           // fraction trimmed from the item box (visual pill size)
    private final boolean circle;
    // springs (track coordinates)
    private float cx = Float.NaN, cy, w, h, vx, vw;
    private float tx, ty, tw, th;
    private boolean running;
    private long lastNs;
    private View lastSel;

    private Slider(ViewGroup track, Picker picker, float inset, boolean circle) {
        this.track = track;
        this.picker = picker;
        this.inset = inset;
        this.circle = circle;
    }

    static void attach(ViewGroup track, Picker picker, float inset, boolean circle) {
        Object o = track.getTag(TAG_SLIDER);
        if (o instanceof Slider) {
            ((Slider) o).check();
            return;
        }
        final Slider s = new Slider(track, picker, inset, circle);
        track.setTag(TAG_SLIDER, s);
        track.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                try { s.check(); } catch (Throwable t) { L.e("slider check", t); }
                return true;
            }
        });
        s.check();
    }

    /** Selection or scroll moved? Retarget the lens. Cheap: a handful of children. */
    private void check() {
        if (!track.isShown() || track.getWidth() == 0) return;
        View sel = picker.selected(track);
        if (sel == null) return;
        if (circle) SelectGlow.select(sel);                 // emoji categories: the chip itself glows
        float bw = sel.getWidth(), bh = sel.getHeight();
        float iw = circle ? Math.min(bw, bh) * (1f - inset) : bw * (1f - inset);
        float ih = circle ? iw : bh * (1f - inset * 0.6f);
        float ncx = sel.getLeft() + sel.getTranslationX() + bw / 2f - track.getScrollX();
        float ncy = sel.getTop() + sel.getTranslationY() + bh / 2f - track.getScrollY();
        boolean moved = Math.abs(ncx - tx) > 0.5f || Math.abs(ncy - ty) > 0.5f || Math.abs(iw - tw) > 0.5f;
        if (!moved && !Float.isNaN(cx)) return;
        boolean newItem = sel != lastSel;
        lastSel = sel;
        tx = ncx; ty = ncy; tw = iw; th = ih;
        if (Float.isNaN(cx)) { // first time: appear in place
            cx = tx; cy = ty; w = tw; h = th;
            render();
            return;
        }
        if (newItem) Haptics.land(track.getContext());   // the slider's detent as it lands on a new item
        cy = ty; h = th;                                  // vertical follows instantly (single row)
        start();
    }

    private void start() {
        if (running) return;
        running = true;
        lastNs = 0;
        Perf.hold(700);
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            try { frame(ns); } catch (Throwable t) { L.e("slider frame", t); running = false; }
        }
    };

    private long lastRenderNs;

    private void frame(long ns) {
        {
            float dt = lastNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastNs) / 1e9f);
            lastNs = ns;
            float rem = dt;
            while (rem > 0) {
                float s = Math.min(0.004f, rem);
                // position: snappy with a small overshoot; width: softer, so it lags and stretches
                float ax = 420f * (tx - cx) - 2f * 0.62f * (float) Math.sqrt(420f) * vx;
                vx += ax * s;
                cx += vx * s;
                float aw = 300f * (tw - w) - 2f * 0.72f * (float) Math.sqrt(300f) * vw; // width: ~4% overshoot, not 16%
                vw += aw * s;
                w += vw * s;
                rem -= s;
            }
            boolean settled = Math.abs(tx - cx) < 0.3f && Math.abs(vx) < 4f && Math.abs(tw - w) < 0.3f && Math.abs(vw) < 4f;
            if (settled) {
                cx = tx; w = tw; vx = 0; vw = 0;
                render();
                running = false;
            } else {
                if (ns - lastRenderNs > 15_000_000L) { lastRenderNs = ns; render(); } // material rebuild <= ~60 Hz
                Choreographer.getInstance().postFrameCallback(frame);
            }
        }
    }

    private void render() {
        float dp = track.getResources().getDisplayMetrics().density;
        // liquid stretch: faster = longer and slightly thinner (volume-ish preserved)
        float speed = Math.min(1f, Math.abs(vx) / (1800f * dp / 2.6f));
        float sw = w * (1f + 0.55f * speed);
        float sh = h * (1f - 0.12f * speed);
        RectF r = new RectF(cx - sw / 2f, cy - sh / 2f, cx + sw / 2f, cy + sh / 2f);
        HonorGlass.apply(track, HonorGlass.Kind.CHOSEN, r, sh / 2f, Glass.dark(track.getContext()), 0, 0, -1);   // white glow, no ring
    }
}
