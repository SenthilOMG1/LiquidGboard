package com.liquidglass.kb;

import android.view.View;
import android.view.ViewTreeObserver;

/**
 * A check that runs before every frame, for as long as its view is on screen.
 *
 * Registered on the view's current window while it is attached, removed when it detaches, registered
 * again when it comes back (a new window has a new tree observer). The old pattern (register once on
 * whatever observer the view had, mark the view with a permanent tag) kept removed views alive and
 * running their checks, and lost the checks when a tagged view moved to another window.
 *
 * One watch per view and tag: install() again with the same tag is a no-op.
 */
final class FrameWatch implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private final String what;
    private final Runnable check;
    private ViewTreeObserver observer;

    private FrameWatch(String what, Runnable check) {
        this.what = what;
        this.check = check;
    }

    /** @return true if a new watch was installed, false if this view already had one under {@code tag}. */
    static boolean install(View v, int tag, String what, Runnable check) {
        if (v.getTag(tag) instanceof FrameWatch) return false;
        FrameWatch w = new FrameWatch(what, check);
        v.setTag(tag, w);
        v.addOnAttachStateChangeListener(w);
        if (v.isAttachedToWindow()) w.onViewAttachedToWindow(v);
        return true;
    }

    @Override public void onViewAttachedToWindow(View v) {
        ViewTreeObserver now = v.getViewTreeObserver();
        if (observer == now && now.isAlive()) return;
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        observer = now;
        observer.addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View v) {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        observer = null;
    }

    @Override public boolean onPreDraw() {
        try { check.run(); } catch (Throwable t) { L.e(what, t); }
        return true;
    }
}
