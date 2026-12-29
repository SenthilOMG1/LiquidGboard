package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * The moving part of the emoji / GIF / sticker tabs, built like MagicOS' own bottom tabs: at rest a faint flat
 * pill behind the icon; under the finger it turns into a clear lens that swells 8 dp past the bar on every
 * side, floats above the row bending what is under it, and magnifies the icons it passes. Width and height
 * have their own springs, so it wobbles like a drop. Stiffness, damping and growth are MagicOS' values.
 *
 * Gboard builds a new tab row for every tab, in the middle of the glide. So there is one lens per process, in
 * window coordinates, on top of the window; whichever {@link TabBar} is on screen is only its current row.
 */
final class TabLens {
    private TabLens() {}

    private static final float GROW = 8f, MAGNIFY = 0.2f;
    private static final long MIN_SHOWN = 180, HOLD = 700, REMEMBER = 1500;

    private static final Spring x = new Spring(0, 194.96f, 0.8f);
    private static final Spring zoomX = new Spring(1, 300f, 0.48f), zoomY = new Spring(1, 300f, 0.42f);
    private static final Spring pullX = new Spring(1, 194.96f, 0.3f), pullY = new Spring(1, 194.96f, 0.2f);
    private static final Spring show = new Spring(0, 438.65f, 1f);

    private static ViewGroup track;              // the row on screen
    private static View selected, held;          // held: just opened by the finger, Gboard hasn't switched yet
    private static long heldAt, downAt, seenAt;
    private static float y, w, h;                // the item under the lens, window pixels
    private static boolean touching, dragging, running;
    private static float lastDragX;
    private static long lastNs;

    private static View lens;
    private static ViewGroup lensHost;
    private static String lensSig;
    private static final int[] at = new int[2];

    /** Before each frame of a visible row. {@code sel}: its open tab. */
    static void follow(ViewGroup row, View sel, boolean appeared) {
        long now = SystemClock.uptimeMillis();
        boolean fresh = track == null || now - seenAt > REMEMBER;
        if (row != track) {
            if (!appeared && track != null && track.isShown()) return;       // an older row on its way out
            release(track);
            track = row;
            held = null;                                                     // the new row knows what is open
            if (touching && !dragging) { touching = false; }
        }
        seenAt = now;
        if (held != null && (sel == held || held.getParent() != row || now - heldAt > HOLD)) held = null;
        selected = sel;
        if (touching) return;
        aim(held != null ? held : sel, fresh);
    }

    private static void aim(View item, boolean jump) {
        track.getLocationInWindow(at);
        float cx = at[0] + item.getLeft() + item.getWidth() / 2f - track.getScrollX();
        float cy = at[1] + item.getTop() + item.getHeight() / 2f - track.getScrollY();
        boolean same = cx == x.to && cy == y && item.getWidth() == w && item.getHeight() == h;
        y = cy;
        w = item.getWidth();
        h = item.getHeight();
        if (jump) x.jump(cx);
        else x.to = cx;
        if (jump || (!same && !running)) place();
        if (x.x != x.to || (show.to != 0 && !touching)) start();
        else if (!running && !(track.getBackground() instanceof Pill)) place();     // new row, lens already there
    }

    static void press(View item) {
        if (track == null || item.getParent() != track) return;
        touching = true;
        dragging = false;
        held = null;
        downAt = SystemClock.uptimeMillis();
        x.tune(194.96f, 0.8f);
        aim(item, false);
        float grow = 2f * GROW * track.getResources().getDisplayMetrics().density;
        zoomX.to = (w + grow) / w;
        zoomY.to = (h + grow) / h;
        show.to = 1;
        if (item != selected) Haptics.land(track.getContext());
        start();
    }

    /** The finger carries the lens; {@code rowX} in the row's coordinates. */
    static void drag(float rowX) {
        if (track == null || !touching) return;
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (int i = 0; i < track.getChildCount(); i++) {
            View item = track.getChildAt(i);
            if (item.getVisibility() != View.VISIBLE) continue;
            float mid = item.getLeft() + item.getWidth() / 2f;
            min = Math.min(min, mid);
            max = Math.max(max, mid);
        }
        if (max < min) return;
        if (!dragging) {
            dragging = true;
            lastDragX = rowX;
            x.tune(986.96f, 0.5f);
        }
        track.getLocationInWindow(at);
        x.to = at[0] + Math.max(min, Math.min(max, rowX));
        // MagicOS' deformation: a small pull along the movement, half of it back across, and a kick of speed
        float dx = (rowX - lastDragX) / track.getResources().getDisplayMetrics().density;
        lastDragX = rowX;
        float pull = 0.05f * dx / (0.05f + Math.abs(dx));
        if (pull < 0) pull *= 0.6f;
        pullX.v = Math.max(-6f, Math.min(6f, pullX.v + 0.03f * dx));
        pullY.v = -pullX.v;
        pullX.to = 1f + pull;
        pullY.to = 1f - 0.5f * pull;
        start();
    }

    /** Let go. {@code open}: the tab it opens, null = back to the open one. */
    static void drop(View open) {
        if (!touching) return;
        touching = dragging = false;
        pullX.to = pullY.to = 1;
        x.tune(194.96f, 0.8f);
        held = open;
        heldAt = SystemClock.uptimeMillis();
        View to = open != null ? open : selected;
        if (track != null && to != null && to.getParent() == track) aim(to, false);
        if (track != null) track.postDelayed(track::invalidate, HOLD + 50);   // never opened: a frame to go back in
        start();
    }

    private static void start() {
        if (running) return;
        running = true;
        lastNs = 0;
        Perf.hold(700);
        FullRate.ask(track);
        Choreographer.getInstance().postFrameCallback(FRAME);
    }

    private static final Choreographer.FrameCallback FRAME = TabLens::frame;

    private static void frame(long ns) {
        try {
            if (track == null || !Prefs.b(track.getContext(), Prefs.GLASS_ON)
                    || (!track.isShown() && SystemClock.uptimeMillis() - seenAt > 400)) { stop(); return; }
            float dt = lastNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastNs) / 1e9f);
            lastNs = ns;
            // a quick tap still shows the lens for a moment
            if (!touching && show.to != 0 && SystemClock.uptimeMillis() - downAt >= MIN_SHOWN) {
                zoomX.to = zoomY.to = 1;
                show.to = 0;
            }
            boolean moving = x.step(dt, 0.3f);
            moving |= zoomX.step(dt, 0.001f);
            moving |= zoomY.step(dt, 0.001f);
            moving |= pullX.step(dt, 0.001f);
            moving |= pullY.step(dt, 0.001f);
            moving |= show.step(dt, 0.004f);
            place();
            // a finger resting: nothing to animate until it moves; a tap still owes its way back
            if (moving || (!touching && show.to != 0)) Choreographer.getInstance().postFrameCallback(FRAME);
            else {
                running = false;
                FullRate.done(track);
                if (show.x == 0) hideLens();
            }
        } catch (Throwable t) {
            L.e("tab lens", t);
            stop();
        }
    }

    private static void stop() {
        running = touching = dragging = false;
        held = null;
        x.jump(x.to);
        zoomX.jump(1);
        zoomY.jump(1);
        pullX.jump(1);
        pullY.jump(1);
        show.jump(0);
        hideLens();
        FullRate.done(track);
        release(track);
        track = null;
    }

    /** The row is closed or glass went off: Gboard's own look back. */
    static void gone(ViewGroup row) {
        if (row == track && !running) stop();
        else if (row != track) release(row);
    }

    private static void release(ViewGroup row) {
        if (row == null) return;
        if (row == track) LensBend.noLens();
        if (row.getBackground() instanceof Pill) row.setBackground(null);
        for (int i = 0; i < row.getChildCount(); i++) {
            row.getChildAt(i).setScaleX(1f);
            row.getChildAt(i).setScaleY(1f);
        }
    }

    private static void place() {
        if (track == null || w <= 0 || h <= 0) return;
        track.getLocationInWindow(at);
        float sx = zoomX.x * pullX.x, sy = zoomY.x * pullY.x, a = Math.max(0f, Math.min(1f, show.x));
        // resting pill: the row's own background, behind the icons. Gboard's own background is never replaced
        Drawable bg = track.getBackground();
        if (bg == null) track.setBackground(bg = new Pill());
        if (bg instanceof Pill) ((Pill) bg).set(x.x - at[0], y - at[1], w * sx, h * sy,
                Glass.dark(track.getContext()), 1f - a);
        for (int i = 0; i < track.getChildCount(); i++) {
            View item = track.getChildAt(i);
            if (item.getWidth() == 0) continue;
            float d = Math.abs(x.x - at[0] - (item.getLeft() + item.getWidth() / 2f));
            float s = 1f + MAGNIFY * a * Math.max(0f, 1f - d / (0.9f * item.getWidth()));
            if (item.getScaleX() != s) { item.setScaleX(s); item.setScaleY(s); }
        }
        if (track.getParent() instanceof View) {        // drawn glass bends the row itself; Honor's lens does it alone
            View host = (View) track.getParent();
            LensBend.lens(host, x.x - at[0] + track.getLeft(), y - at[1] + track.getTop(), w * sx / 2f, h * sy / 2f, a);
        }
        if (a == 0f && show.to == 0f) return;
        if (!ensureLens()) return;
        lensHost.getLocationInWindow(at);
        lens.setTranslationX(x.x - at[0] - w / 2f);
        lens.setTranslationY(y - at[1] - h / 2f);
        lens.setScaleX(sx);
        lens.setScaleY(sy);
        lens.setAlpha(a);
    }

    /** A child of the keyboard window's root, on top of everything: Honor's glass bends what was drawn before it. */
    private static boolean ensureLens() {
        View root = track.getRootView();
        if (!track.isAttachedToWindow()) return lens != null;                  // row just replaced: keep going
        if (!(root instanceof FrameLayout)) return false;
        boolean dark = Glass.dark(track.getContext());
        int lw = Math.round(w), lh = Math.round(h);
        String sig = Glass.generation + ":" + dark + ":" + lw + "x" + lh;
        if (lens != null && lens.getParent() == root && sig.equals(lensSig)) {
            if (lens.getVisibility() != View.VISIBLE) lens.setVisibility(View.VISIBLE);
            return true;
        }
        if (lens != null && lens.getParent() instanceof ViewGroup) ((ViewGroup) lens.getParent()).removeView(lens);
        lens = new View(track.getContext());
        lens.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        lens.setPivotX(lw / 2f);
        lens.setPivotY(lh / 2f);
        lensHost = (ViewGroup) root;
        lensSig = sig;
        lensHost.addView(lens, new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.LEFT));
        LensGlass.put(lens, lw, lh, dark);
        L.d("tab lens " + lw + "x" + lh + " in " + root.getClass().getSimpleName());
        return true;
    }

    private static void hideLens() {
        if (lens != null) lens.setVisibility(View.INVISIBLE);      // kept: adding it again would lay the keyboard out again
    }

    /** MagicOS' resting tab: flat, 12% white on dark, 6% black on light. */
    private static final class Pill extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        void set(float cx, float cy, float w, float h, boolean dark, float alpha) {
            r.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
            paint.setColor(dark ? 0xffffff : 0);
            paint.setAlpha(Math.round((dark ? 31 : 15) * alpha));
            invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            if (paint.getAlpha() > 0) c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
