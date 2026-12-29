package com.liquidglass.kb;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

/** A keyboard-sized background blur window for devices that restrict per-view blur drawables. */
final class FrostWindow implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private final View host;
    private final GlassBody.BodyDrawable owner;
    private final Rect bounds = new Rect();
    private final int[] location = new int[2];
    private final Runnable show = this::show;
    private Dialog dialog;
    private int radius;
    private float corner;
    private boolean watching;
    private ViewTreeObserver observer;   // the one we registered on: unregister from the same one
    private Object visToken;
    private boolean failed;   // the system refused the window once: never retry it every frame
    private boolean toBottom;  // docked keyboard: the blur runs on to the screen's bottom edge (the gesture-bar strip)
    private final int[] hostScreen = new int[2], decorScreen = new int[2];
    private int corrX, corrY;  // measured OEM offset between where a sub-window is asked for and where it lands
    private int settle, tries; // frames to wait for the relayout after a correction / corrections spent on this position
    private int lastWantX = Integer.MIN_VALUE, lastWantY = Integer.MIN_VALUE;
    private static java.lang.ref.WeakReference<FrostWindow> live;

    FrostWindow(View host, GlassBody.BodyDrawable owner) {
        this.host = host;
        this.owner = owner;
    }

    void request(Rect bounds, int radius, float corner, boolean docked) {
        this.bounds.set(bounds);
        this.toBottom = docked;
        boolean other = this.radius != radius;
        this.radius = radius;
        if (other && showing()) blur();
        this.corner = corner;
        if (!watching && !failed && host.isAttachedToWindow()) {
            watching = true;
            host.addOnAttachStateChangeListener(this);
            observer = host.getViewTreeObserver();
            visToken = WindowWatch.add(observer, host, v -> { if (v != View.VISIBLE) close(); });
            observer.addOnPreDrawListener(this);
            host.post(show);
        }
    }

    private void blur() {
        try { dialog.getWindow().setBackgroundBlurRadius(off ? 0 : radius); } catch (RuntimeException e) { L.e("frost radius", e); }
    }

    private static boolean covered;
    private static int stripEnd;                 // on the screen: how far down the gesture-bar strip shows the picture too
    private boolean off;

    /**
     * Real refraction: a picture of the app, softened already, hides all of the blur. Android would go on blurring under it all the
     * same, for every picture the app draws, and nobody could see it.
     */
    static void cover(boolean c) {
        if (covered == c) return;
        covered = c;
        TiltRim.redraw();                        // onPreDraw sees to it; a phone with a blur of its own, BodyDrawable
    }

    static boolean covered() { return covered; }

    private static int switched;                 // for the log

    static int switched() {
        int n = switched;
        switched = 0;
        return n;
    }

    static void strip(int end) { stripEnd = end; }

    /** There is a picture over all of this window, down to its last row. */
    private boolean hidden() {
        if (!covered) return false;
        if (!toBottom) return true;
        host.getLocationOnScreen(hostScreen);
        return Math.max(hostScreen[1] + bounds.bottom, stripEnd) >= screenBottom() - 2;
    }

    private boolean visible() {
        return watching && host.isShown() && host.getWindowVisibility() == View.VISIBLE
                && host.getBackground() == owner && !bounds.isEmpty();
    }

    private void show() {
        if (!visible()) { close(); return; }
        try {
            dialog = new Dialog(host.getContext(), android.R.style.Theme_Translucent_NoTitleBar);
            dialog.setCancelable(false);
            Window w = dialog.getWindow();
            w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA);
            w.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            // LAYOUT_IN_SCREEN must be OFF (and cleared explicitly: a full-size dialog theme turns it on). With it,
            // Android places this window from the top of the screen instead of from the keyboard's window, so the
            // blur sat one status bar too high wherever the keyboard's window starts below the status bar.
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR);
            if (Prefs.b(host.getContext(), Prefs.LIVE)) {     // real refraction wants to know when a finger comes down on the app
                w.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
                w.getDecorView().setOnTouchListener((v, e) -> {
                    if (e.getActionMasked() == android.view.MotionEvent.ACTION_OUTSIDE) LiveScene.touched();
                    return true;
                });
            }
            w.setWindowAnimations(0);
            w.setDecorFitsSystemWindows(false);
            GradientDrawable background = new GradientDrawable();
            background.setColor(Color.TRANSPARENT);
            if (toBottom) background.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});   // docked: the slab's own square bottom
            else background.setCornerRadius(corner);
            w.setBackgroundDrawable(background);
            WindowManager.LayoutParams a = w.getAttributes();
            a.token = host.getWindowToken();
            a.gravity = Gravity.TOP | Gravity.LEFT;
            a.setFitInsetsTypes(0);
            a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            a.setTitle("LiquidGboard frost");
            position(a);
            w.setAttributes(a);
            w.getDecorView().setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            w.setBackgroundBlurRadius(radius);
            off = false;
            dialog.show();
            live = new java.lang.ref.WeakReference<>(this);
            host.invalidate();
        } catch (RuntimeException e) {
            L.d("bounded window blur unavailable: " + e);
            failed = true;
            close();
            host.invalidate();   // no blur here: the sheet must thicken
        }
    }

    private boolean position(WindowManager.LayoutParams a) {
        host.getLocationInWindow(location);   // a sub-window is placed relative to its parent window, not the screen
        // corrX/Y: whatever offset this OEM's window manager adds (parent frame vs decor origin, insets)
        int x = location[0] + bounds.left + corrX, y = location[1] + bounds.top + corrY;
        int h = bounds.height();
        if (toBottom) {   // the gesture-bar strip under the slab gets the same blur, down to the screen's edge
            host.getLocationOnScreen(hostScreen);
            int screenBottom = screenBottom();
            if (screenBottom > 0) h = Math.max(h, screenBottom - (hostScreen[1] + bounds.top));
        }
        if (a.x == x && a.y == y && a.width == bounds.width() && a.height == h) return false;
        a.x = x;
        a.y = y;
        a.width = bounds.width();
        a.height = h;
        return true;
    }

    /** The window area's bottom edge in screen coordinates (bounds can start below y=0 on offset displays). */
    private int screenBottom() {
        try {
            return ScreenBounds.of(host.getContext()).bottom;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * The dialog's decor must land exactly on the slab. Compare where it really is on the screen with
     * where the slab is and fold the difference into the next position. Normally zero: a safety net for
     * an OEM that places sub-windows from an origin of its own.
     */
    private void correct(Window w, WindowManager.LayoutParams a) {
        View decor = w.getDecorView();
        if (settle > 0) { settle--; host.invalidate(); return; }   // the last move is still being laid out
        if (!decor.isAttachedToWindow() || decor.getWidth() <= 0) return;
        host.getLocationOnScreen(hostScreen);
        int wantX = hostScreen[0] + bounds.left, wantY = hostScreen[1] + bounds.top;
        if (wantX != lastWantX || wantY != lastWantY) { lastWantX = wantX; lastWantY = wantY; tries = 0; }
        decor.getLocationOnScreen(decorScreen);
        int dx = wantX - decorScreen[0], dy = wantY - decorScreen[1];
        if ((dx == 0 && dy == 0) || tries >= 4) return;   // a window the system clamps can't be moved: stop after a few tries
        tries++;
        corrX += dx;
        corrY += dy;
        L.d("frost window off by " + dx + "," + dy + ": corrected");
        position(a);
        w.setAttributes(a);
        settle = 12;          // the move takes several frames to land: measured sooner, it was corrected twice and jumped
        host.invalidate();
    }

    /** Asked for and not refused: the sheet over it may be thin. */
    boolean works() { return !failed; }

    boolean showing() { return dialog != null && dialog.isShowing(); }

    /** Closed (keyboard hidden, detached) but still usable: the next draw asks for it again. */
    boolean idle() { return !watching && !failed; }

    @Override public boolean onPreDraw() {
        if (!visible()) close();
        else if (showing()) {
            if (hidden() != off) { off = !off; switched++; blur(); }
            Window w = dialog.getWindow();
            WindowManager.LayoutParams a = w.getAttributes();
            if (position(a)) { w.setAttributes(a); settle = 3; host.invalidate(); }
            else correct(w, a);
        }
        return true;
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }

    void close() {
        if (!watching) return;
        watching = false;
        host.removeCallbacks(show);
        host.removeOnAttachStateChangeListener(this);
        if (observer != null && observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
            WindowWatch.remove(observer, visToken);
        }
        observer = null;
        visToken = null;
        if (dialog != null) {
            try { dialog.dismiss(); } catch (IllegalArgumentException ignored) {}
            dialog = null;
        }
        if (live != null && live.get() == this) live = null;
        settle = 0;
    }
}
