package com.liquidglass.kb;

import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;

/**
 * "This window was shown / hidden" on every Android version we support (12+).
 *
 * ViewTreeObserver.OnWindowVisibilityChangeListener is public only from Android 14 (API 34). A class that
 * implements it cannot even be loaded on Android 12/13, so no other file may reference it: they all go
 * through here. On 34+ the real listener is used (in {@link Api34}, loaded only there). Older versions get
 * the same callback from a pre-draw edge detector: the view root runs pre-draw on every traversal,
 * including the one that hides the window, so a change of getWindowVisibility() is seen there.
 *
 * Usage: token = add(observer, anchor, cb) when attached; remove(observer, token) on detach, on the SAME
 * observer the token was added to.
 */
final class WindowWatch {
    private WindowWatch() {}

    interface Callback { void changed(int visibility); }

    static Object add(ViewTreeObserver observer, View anchor, Callback cb) {
        if (Build.VERSION.SDK_INT >= 34) return Api34.add(observer, cb);
        Edge e = new Edge(anchor, cb);
        observer.addOnPreDrawListener(e);
        return e;
    }

    static void remove(ViewTreeObserver observer, Object token) {
        if (token == null || observer == null || !observer.isAlive()) return;
        if (token instanceof Edge) observer.removeOnPreDrawListener((Edge) token);
        else if (Build.VERSION.SDK_INT >= 34) Api34.remove(observer, token);
    }

    /** Android 12/13: fire when the window's visibility differs from the last value seen. */
    private static final class Edge implements ViewTreeObserver.OnPreDrawListener {
        private final View anchor;
        private final Callback cb;
        private int last;

        Edge(View anchor, Callback cb) {
            this.anchor = anchor;
            this.cb = cb;
            this.last = anchor.getWindowVisibility();
        }

        @Override public boolean onPreDraw() {
            int v = anchor.getWindowVisibility();
            if (v != last) {
                last = v;
                try { cb.changed(v); } catch (Throwable t) { L.e("window visibility", t); }
            }
            return true;
        }
    }

    /** Only loaded on API 34+, where the listener interface exists. */
    private static final class Api34 {
        static Object add(ViewTreeObserver observer, Callback cb) {
            Listener l = new Listener(cb);
            observer.addOnWindowVisibilityChangeListener(l);
            return l;
        }

        static void remove(ViewTreeObserver observer, Object token) {
            if (token instanceof Listener) observer.removeOnWindowVisibilityChangeListener((Listener) token);
        }

        private static final class Listener implements ViewTreeObserver.OnWindowVisibilityChangeListener {
            private final Callback cb;
            Listener(Callback cb) { this.cb = cb; }
            @Override public void onWindowVisibilityChanged(int visibility) {
                try { cb.changed(visibility); } catch (Throwable t) { L.e("window visibility", t); }
            }
        }
    }
}
