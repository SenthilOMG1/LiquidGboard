package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Long-press focus: while a long-press popup (accent picker, shortcut card) is up, the keyboard
 * behind it dims, so the popup is what the eye lands on (iOS dims the same way). A drawn shade
 * over the keyboard slab, in the keyboard's own window: the popup window sits above it.
 */
final class Focus {
    private Focus() {}

    private static final int SHADE = 0x33000000;   // 20 % black at full fade
    private static Shade shade;
    private static final long FADE_IN = 160, FADE_OUT = 140;
    private static boolean on;

    private static java.lang.ref.WeakReference<View> popupRef, keyRef;

    /** Our own shortcut card is up (no Gboard popup). */
    static void on() {
        on(null);
    }

    /** A long-press popup is showing. Idempotent: Glass calls it every time it sees the picker. */
    static void on(View popup) {
        View kr = keyRef != null ? keyRef.get() : null;
        View live = Haptics.pressedKey();
        if (live != null && !Haptics.isHeld(live)) live = null;              // a finished tap, not the key held now
        if (live != null && live != kr) { keyRef = new java.lang.ref.WeakReference<>(live); kr = live; }   // the key held NOW
        if (popup != null && (popupRef == null || popupRef.get() != popup || kr == null || !kr.isShown())) {
            popupRef = new java.lang.ref.WeakReference<>(popup);
            View k = Haptics.pressedKey();
            keyRef = k != null ? new java.lang.ref.WeakReference<>(k) : null;
        }
        if (on && (shade == null || !shade.isAttachedToWindow())) { on = false; shade = null; NavDim.off(0); }   // window torn down under us
        if (on) { shade.wake(); return; }      // the picker / our card changed: follow it from this frame
        try {
            View root = GlassBody.bodyRoot();
            Rect body;
            body = root != null ? GlassBody.slabRect(root) : null;   // no slab yet: never the whole full-screen window
            if (body == null) {
                // no Honor body glass (other phones): the keyboard block holding the touched keys
                root = Haptics.touchRoot();
                if (root == null) return;
                body = keyboardRect(root);
                if (body == null) return;
            }
            if (!root.isShown()) return;
            View rv = root.getRootView();
            if (!(rv instanceof FrameLayout)) return;
            float dp = root.getResources().getDisplayMetrics().density;
            int[] r = new int[2], o = new int[2];
            root.getLocationOnScreen(r);
            rv.getLocationOnScreen(o);
            int left = r[0] - o[0] + body.left, top = r[1] - o[1] + body.top;
            // the shade stops at the nav-button strip: that strip is its own glass layer the shade
            // can't darken, so it gets the same black itself (NavDim), fading in step
            int height = body.height();
            View nav = GlassWindow.navFrame();
            if (nav != null && !Floating.active() && nav.isShown() && nav.getRootView() == rv && nav.getHeight() > 0) {
                int[] n = new int[2];
                nav.getLocationOnScreen(n);
                int navTop = n[1] - o[1];
                boolean under = navTop > top && navTop <= top + height + 1;             // overlapping or just touching
                if (under) height = Math.min(height, navTop - top);
                else nav = null;                               // not under this keyboard: leave it
            } else nav = null;
            int width = body.width();
            Rect drawn = TiltRim.slabOnScreen();
            if (!HonorGlass.available() && !drawn.isEmpty()) {
                // drawn glass is one sheet, strip included: shade exactly what it covers
                nav = null;
                left = drawn.left - o[0];
                top = drawn.top - o[1];
                width = drawn.width();
                height = drawn.height();
            }
            Shade s = new Shade(root.getContext(), (HonorGlass.available() ? 28 : 26) * dp, nav == null && Floating.active());   // the slab's own corners
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.LEFT);
            lp.leftMargin = left;
            lp.topMargin = top;
            // under our shortcut bubble if it is already up
            int at = ((ViewGroup) rv).getChildCount();
            for (int i = 0; i < ((ViewGroup) rv).getChildCount(); i++) {
                if (((ViewGroup) rv).getChildAt(i) instanceof LongPressEdit.Bubble) { at = i; break; }
            }
            ((FrameLayout) rv).addView(s, at, lp);
            s.setAlpha(0f);
            s.animate().alpha(1f).setDuration(FADE_IN).start();
            shade = s;
            on = true;
            if (nav != null) NavDim.on(nav, SHADE, FADE_IN);   // only once the shade is really up
            dropBeforeNextFrame(rv);
            s.postDelayed(WATCH, 60);
        } catch (Throwable t) {
            NavDim.off(0);
            L.e("focus on", t);
        }
    }

    /** Fades back once neither the popup nor our card is on screen any more. */
    private static final Runnable WATCH = new Runnable() {
        @Override public void run() {
            if (!on || shade == null) return;
            View p = popupRef != null ? popupRef.get() : null;
            boolean alive = p != null && p.isShown() && p.getWindowVisibility() == View.VISIBLE;
            if (alive || LongPressEdit.showing()) {
                dropGboardSheet(shade.getRootView(), shade.getWidth(), shade.getHeight() / 2, 0);
                shade.recheck();                // settled shade: one redraw to see whether anything moved
                shade.postDelayed(this, 60);
            } else off();
        }
    };

    /** The tallest ancestor of the pressed key that is still keyboard-sized, in root coordinates. */
    private static Rect keyboardRect(View root) {
        View k = Haptics.pressedKey();
        if (k == null || root.getHeight() == 0) return null;
        View best = null;
        for (View x = k; x != null && x != root; x = x.getParent() instanceof View ? (View) x.getParent() : null) {
            if (x.getHeight() < root.getHeight() * 0.6f && x.getWidth() >= root.getWidth() * 0.8f) best = x;
        }
        if (best == null) return null;
        int[] a = new int[2], b = new int[2];
        best.getLocationOnScreen(a);
        root.getLocationOnScreen(b);
        return new Rect(a[0] - b[0], a[1] - b[1], a[0] - b[0] + best.getWidth(), a[1] - b[1] + best.getHeight());
    }

    /**
     * Gboard lays its own dark sheet over the keys while a long-press popup is up. With ours on top the keys were
     * dimmed twice and the strip under them once. (The skin pass strips it too, but only when one happens to run while the popup is up.)
     */
    private static void dropGboardSheet(View v, int width, int minHeight, int depth) {
        if (depth > 8 || v == shade || v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dropGboardSheet(g.getChildAt(i), width, minHeight, depth + 1);
        } else if (v.getClass() == View.class && v.getBackground() != null
                && v.getWidth() >= width * 0.9f && v.getHeight() >= minHeight) {
            L.d("popup sheet dropped " + v.getWidth() + "x" + v.getHeight());
            v.setBackground(null);
        }
    }

    /**
     * Gboard puts its sheet up together with the popup, but the sheet has no size until the window is laid out for the
     * next frame: looked for right before that frame is drawn. WATCH alone found it 60 ms later, and until then the keys
     * were dimmed twice: a dark flash at the first long press after every new keyboard view.
     */
    private static void dropBeforeNextFrame(final View window) {
        window.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                window.getViewTreeObserver().removeOnPreDrawListener(this);
                try { if (shade != null) dropGboardSheet(window, shade.getWidth(), shade.getHeight() / 2, 0); } catch (Throwable t) { L.e("popup sheet", t); }
                return true;
            }
        });
    }

    static void cancel(View root) {
        if (shade == null || shade.getRootView() != root.getRootView()) return;
        off();
    }

    static void off() {
        if (shade != null) shade.removeCallbacks(WATCH);
        NavDim.off(FADE_OUT);
        on = false;
        popupRef = null;
        keyRef = null;
        final Shade s = shade;
        shade = null;
        if (s == null) return;
        try {
            s.animate().cancel();
            s.animate().alpha(0f).setDuration(FADE_OUT).withEndAction(new Runnable() {
                @Override public void run() { if (s.getParent() instanceof ViewGroup) ((ViewGroup) s.getParent()).removeView(s); }
            }).start();
        } catch (Throwable t) {
            if (s.getParent() instanceof ViewGroup) ((ViewGroup) s.getParent()).removeView(s);
        }
    }

    static final class Shade extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final RectF cutout = new RectF();
        private final RectF tab = new RectF();
        private final RectF bubble = new RectF();
        private final RectF panel = new RectF();
        private final int[] pickerPosition = new int[2];
        private final float[] pickerScale = new float[1];
        private final float[] corners;
        private final android.graphics.Path outline = new android.graphics.Path();

        Shade(android.content.Context c, float radius, boolean allRound) {
            super(c);
            float low = allRound ? radius : 0f;           // floating slab: rounded at the bottom too
            corners = new float[]{radius, radius, radius, radius, low, low, low, low};
            p.setColor(SHADE);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private final android.graphics.Path hole = new android.graphics.Path();
        private final int[] at = new int[2];

        // Redraw every frame only while the holes move (popup scaling in, the card appearing). Once they
        // held still for SETTLE frames, the 60 ms WATCH tick re-checks instead (a held, unmoving finger
        // drew 120 frames a second for nothing); any change, or Focus.on(), goes back to every frame.
        private static final int SETTLE = 30;
        private final float[] geom = new float[18], drawnGeom = new float[18];
        private int geomN, still;

        void wake() { still = 0; invalidate(); }
        void recheck() { if (still >= SETTLE) invalidate(); }

        private void note(float a, float b, float c, float d, float e) {
            if (geomN + 5 > geom.length) return;
            geom[geomN++] = a; geom[geomN++] = b; geom[geomN++] = c; geom[geomN++] = d; geom[geomN++] = e;
        }

        @Override protected void onDraw(Canvas c) {
            // the popups are glass: they show what is behind them, so the keyboard right under
            // them stays undimmed (a hole in the shade), or the popup itself reads dim
            getLocationOnScreen(at);
            geomN = 0;
            int saved = c.save();
            View pop = popupRef != null ? popupRef.get() : null;
            if (pop != null && pop.isShown()) {
                Object tg = pop.getTag(0x6c6b0026);
                View b = tg instanceof View ? (View) tg : pop;
                if (b.getWidth() > 0) {
                    View pk = GlassPopup.pickerKey(pop);
                    GlassPopup.pickerPanel(b, tab, pk != null ? pk : keyRef != null ? keyRef.get() : null,
                            panel, pickerPosition, pickerScale);
                    float rr = GlassPopup.pickerRadius(b, panel);                // the frost's own corners
                    if (!HonorGlass.available()) {
                        // universal: the glass is the bubble itself (KeyDrawable panel), not Honor's
                        // frost shape: that bigger hole left an undimmed ring round the popup
                        // Gboard scales the picker's parent (~1.13x): the hole takes every ancestor's
                        // scale, or it was the unscaled size, a bright box inside a dimmed popup
                        float sx = 1f, sy = 1f;
                        for (View x = b; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) { sx *= x.getScaleX(); sy *= x.getScaleY(); }
                        b.getLocationOnScreen(pickerPosition);
                        float bw = b.getWidth() * sx, bh = b.getHeight() * sy;
                        panel.set(pickerPosition[0], pickerPosition[1], pickerPosition[0] + bw, pickerPosition[1] + bh);
                        rr = Math.min(18 * getResources().getDisplayMetrics().density, Math.min(b.getWidth(), b.getHeight()) / 2.4f) * Math.min(sx, sy);
                    }
                    cut(c, panel.left - at[0], panel.top - at[1], panel.right - at[0], panel.bottom - at[1], rr);
                    View key = pk != null ? pk : keyRef != null ? keyRef.get() : null;
                    if (!tab.isEmpty() && key != null) {
                        float kr = GlassPopup.keyCapScreen(key, tab);           // the held key's own cap, its own corners
                        cut(c, tab.left - at[0], tab.top - at[1], tab.right - at[0], tab.bottom - at[1], kr);
                    }
                }
            }
            if (LongPressEdit.bubbleRect(bubble)) {
                float rr = LongPressEdit.bubbleRadius();
                cut(c, bubble.left - at[0], bubble.top - at[1], bubble.right - at[0], bubble.bottom - at[1], rr);
            }
            // rounded top corners like the slab; square bottom where it meets the nav strip's dim
            r.set(0, 0, getWidth(), getHeight());
            outline.reset();
            outline.addRoundRect(r, corners, android.graphics.Path.Direction.CW);
            c.drawPath(outline, p);
            c.restoreToCount(saved);
            java.util.Arrays.fill(geom, geomN, geom.length, Float.NaN);       // fewer holes than last time = a change
            boolean same = java.util.Arrays.equals(geom, drawnGeom);
            System.arraycopy(geom, 0, drawnGeom, 0, geom.length);
            still = same ? still + 1 : 0;
            if (on && isAttachedToWindow() && still < SETTLE) postInvalidateOnAnimation();   // popups appear / move under the finger
        }

        private void cut(Canvas c, float l, float t, float rt, float b, float rr) {
            note(l, t, rt, b, rr);
            hole.reset();
            cutout.set(l, t, rt, b);
            hole.addRoundRect(cutout, rr, rr, android.graphics.Path.Direction.CW);
            c.clipOutPath(hole);
        }
    }
}
