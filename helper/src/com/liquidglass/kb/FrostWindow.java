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
final class FrostWindow implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnWindowVisibilityChangeListener {
    private final View host;
    private final GlassBody.BodyDrawable owner;
    private final Rect bounds = new Rect();
    private final int[] location = new int[2];
    private final Runnable show = this::show;
    private Dialog dialog;
    private int radius;
    private float corner;
    private boolean watching;
    private boolean failed;   // the system refused the window once: never retry it every frame

    FrostWindow(View host, GlassBody.BodyDrawable owner) {
        this.host = host;
        this.owner = owner;
    }

    void request(Rect bounds, int radius, float corner) {
        this.bounds.set(bounds);
        this.radius = radius;
        this.corner = corner;
        if (!watching && !failed && host.isAttachedToWindow()) {
            watching = true;
            host.addOnAttachStateChangeListener(this);
            host.getViewTreeObserver().addOnWindowVisibilityChangeListener(this);
            host.getViewTreeObserver().addOnPreDrawListener(this);
            host.post(show);
        }
    }

    private boolean visible() {
        return watching && host.isShown() && host.getWindowVisibility() == View.VISIBLE
                && host.getBackground() == owner && !bounds.isEmpty();
    }

    private void show() {
        if (!visible()) { close(); return; }
        try {
            dialog = new Dialog(host.getContext(), android.R.style.Theme_Translucent_NoTitleBar);
            Window w = dialog.getWindow();
            w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA);
            w.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(0);
            w.setDecorFitsSystemWindows(false);
            GradientDrawable background = new GradientDrawable();
            background.setColor(Color.TRANSPARENT);
            background.setCornerRadius(corner);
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
            dialog.show();
            host.invalidate();
        } catch (RuntimeException e) {
            L.d("bounded window blur unavailable: " + e);
            failed = true;
            close();
        }
    }

    private boolean position(WindowManager.LayoutParams a) {
        host.getLocationInWindow(location);   // a sub-window is placed relative to its parent window, not the screen
        int x = location[0] + bounds.left, y = location[1] + bounds.top;
        if (a.x == x && a.y == y && a.width == bounds.width() && a.height == bounds.height()) return false;
        a.x = x;
        a.y = y;
        a.width = bounds.width();
        a.height = bounds.height();
        return true;
    }

    boolean showing() { return dialog != null && dialog.isShowing(); }

    /** Closed (keyboard hidden, detached) but still usable: the next draw asks for it again. */
    boolean idle() { return !watching && !failed; }

    @Override public boolean onPreDraw() {
        if (!visible()) close();
        else if (showing()) {
            Window w = dialog.getWindow();
            WindowManager.LayoutParams a = w.getAttributes();
            if (position(a)) w.setAttributes(a);
        }
        return true;
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }
    @Override public void onWindowVisibilityChanged(int visibility) {
        if (visibility != View.VISIBLE) close();
    }

    void close() {
        if (!watching) return;
        watching = false;
        host.removeCallbacks(show);
        host.removeOnAttachStateChangeListener(this);
        ViewTreeObserver observer = host.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
            observer.removeOnWindowVisibilityChangeListener(this);
        }
        if (dialog != null) {
            try { dialog.dismiss(); } catch (IllegalArgumentException ignored) {}
            dialog = null;
        }
    }
}
