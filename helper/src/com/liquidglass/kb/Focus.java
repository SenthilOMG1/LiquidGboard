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

    private static final int SHADE = 0x73000000;   // ~45 % black at full fade
    private static Shade shade;
    private static boolean on;

    private static java.lang.ref.WeakReference<View> popupRef;

    /** Our own shortcut card is up (no Gboard popup). */
    static void on() {
        on(null);
    }

    /** A long-press popup is showing. Idempotent: Glass calls it every time it sees the picker. */
    static void on(View popup) {
        if (popup != null) popupRef = new java.lang.ref.WeakReference<>(popup);
        if (on) return;
        try {
            View root = Glass.bodyRoot();
            if (root == null || !root.isShown()) return;
            View rv = root.getRootView();
            if (!(rv instanceof FrameLayout)) return;
            float dp = root.getResources().getDisplayMetrics().density;
            Rect body = Glass.bodyRect(root);
            int[] r = new int[2], o = new int[2];
            root.getLocationOnScreen(r);
            rv.getLocationOnScreen(o);
            int left = r[0] - o[0] + body.left, top = r[1] - o[1] + body.top;
            Shade s = new Shade(root.getContext(), 28 * dp);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(body.width(), body.height(), Gravity.TOP | Gravity.LEFT);
            lp.leftMargin = left;
            lp.topMargin = top;
            // under our shortcut bubble if it is already up
            int at = ((ViewGroup) rv).getChildCount();
            for (int i = 0; i < ((ViewGroup) rv).getChildCount(); i++) {
                if (((ViewGroup) rv).getChildAt(i) instanceof LongPressEdit.Bubble) { at = i; break; }
            }
            ((FrameLayout) rv).addView(s, at, lp);
            s.setAlpha(0f);
            s.animate().alpha(1f).setDuration(160).start();
            shade = s;
            on = true;
            s.postDelayed(WATCH, 60);
        } catch (Throwable t) {
            L.e("focus on", t);
        }
    }

    /** Fades back once neither the popup nor our card is on screen any more. */
    private static final Runnable WATCH = new Runnable() {
        @Override public void run() {
            if (!on || shade == null) return;
            View p = popupRef != null ? popupRef.get() : null;
            boolean alive = p != null && p.isShown() && p.getWindowVisibility() == View.VISIBLE;
            if (alive || LongPressEdit.showing()) shade.postDelayed(this, 60);
            else off();
        }
    };

    static void off() {
        on = false;
        popupRef = null;
        final Shade s = shade;
        shade = null;
        if (s == null) return;
        try {
            s.animate().cancel();
            s.animate().alpha(0f).setDuration(140).withEndAction(new Runnable() {
                @Override public void run() { if (s.getParent() instanceof ViewGroup) ((ViewGroup) s.getParent()).removeView(s); }
            }).start();
        } catch (Throwable t) {
            if (s.getParent() instanceof ViewGroup) ((ViewGroup) s.getParent()).removeView(s);
        }
    }

    static final class Shade extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius;
        private final RectF r = new RectF();

        Shade(android.content.Context c, float radius) {
            super(c);
            this.radius = radius;
            p.setColor(SHADE);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private final android.graphics.Path hole = new android.graphics.Path();
        private final int[] at = new int[2];

        @Override protected void onDraw(Canvas c) {
            // the popups are glass: they show what is behind them, so the keyboard right under
            // them stays undimmed (a hole in the shade), or the popup itself reads dim
            getLocationOnScreen(at);
            int saved = c.save();
            float dp = getResources().getDisplayMetrics().density;
            View pop = popupRef != null ? popupRef.get() : null;
            if (pop != null && pop.isShown()) {
                Object tg = pop.getTag(0x6c6b0026);
                View b = tg instanceof View ? (View) tg : pop;
                if (b.getWidth() > 0) {
                    int[] p2 = new int[2];
                    b.getLocationOnScreen(p2);
                    float rr = Math.min(18 * dp, Math.min(b.getWidth(), b.getHeight()) / 2.4f);
                    cut(c, p2[0] - at[0], p2[1] - at[1], p2[0] - at[0] + b.getWidth(), p2[1] - at[1] + b.getHeight(), rr);
                }
            }
            RectF lb = LongPressEdit.bubbleRect();
            if (lb != null) {
                float rr = LongPressEdit.bubbleRadius();
                cut(c, lb.left - at[0], lb.top - at[1], lb.right - at[0], lb.bottom - at[1], rr);
            }
            r.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(r, radius, radius, p);
            c.restoreToCount(saved);
            if (on) postInvalidateOnAnimation();       // popups appear / move under the finger
        }

        private void cut(Canvas c, float l, float t, float rt, float b, float rr) {
            hole.reset();
            hole.addRoundRect(new RectF(l, t, rt, b), rr, rr, android.graphics.Path.Direction.CW);
            c.clipOutPath(hole);
        }
    }
}
