package com.liquidglass.kb;

import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

/**
 * Editing shortcuts: press the language (globe) key and slide onto A, Z, X, C or V, then let go:
 * select all, undo, cut, copy, paste. Once the finger leaves the globe key Gboard gets a cancel, so
 * it neither switches language nor types a letter; a plain tap on the globe key is untouched.
 */
final class Shortcuts {
    private Shortcuts() {}

    private static boolean tracking, armed, injecting;
    private static View start, target;
    private static float sx, sy;

    /** Called for every touch on the keyboard view before Gboard sees it. true = consumed. */
    static boolean onTouch(View root, MotionEvent ev) {
        if (injecting) return false;
        int a = ev.getActionMasked();
        try {
            if (a == MotionEvent.ACTION_DOWN) {
                reset();
                if (!Prefs.b(root.getContext(), Prefs.EDIT_SHORTCUTS)) return false;
                View k = Haptics.keyAt(root, ev.getX(), ev.getY());
                if (k != null && isGlobe(k)) { tracking = true; start = k; sx = ev.getX(); sy = ev.getY(); }
                return false;
            }
            if (!tracking) return false;
            if (a == MotionEvent.ACTION_POINTER_DOWN || a == MotionEvent.ACTION_POINTER_UP) {
                if (armed) { cancelTarget(); return true; }        // Gboard already got its CANCEL: keep the gesture ours to the end
                reset();
                return false;
            }
            float dp = root.getResources().getDisplayMetrics().density;
            if (a == MotionEvent.ACTION_MOVE) {
                if (!armed) {
                    if (Math.hypot(ev.getX() - sx, ev.getY() - sy) < 28 * dp || inside(root, start, ev.getX(), ev.getY())) return false;
                    armed = true;
                    // Gboard lets go of the globe key: no language switch, no letter typed
                    MotionEvent c = MotionEvent.obtain(ev);
                    c.setAction(MotionEvent.ACTION_CANCEL);
                    injecting = true;
                    try { root.dispatchTouchEvent(c); } finally { injecting = false; c.recycle(); }
                }
                View k = Haptics.keyAt(root, ev.getX(), ev.getY());
                View t = k != null && action(k) != 0 ? k : null;
                if (t != null && t == target) Goo.move(root, t, ev.getX(), ev.getY());   // the press follows the finger
                if (t != target) {
                    cancelTarget();
                    target = t;
                    if (t != null) {
                        Goo.down(root, t, ev.getX(), ev.getY());            // the target key presses in, liquid
                        Haptics.fx(root.getContext(), "camera.click_up", true);
                    }
                }
                return true;
            }
            if (a == MotionEvent.ACTION_UP) {
                if (!armed) { reset(); return false; }
                View k = Haptics.keyAt(root, ev.getX(), ev.getY());
                int act = k != null ? action(k) : 0;
                cancelTarget();
                if (act != 0) perform(root, act);
                reset();
                return true;
            }
            if (a == MotionEvent.ACTION_CANCEL) {
                boolean was = armed;
                cancelTarget();
                reset();
                return was;
            }
            return armed;
        } catch (Throwable t) {
            L.e("shortcuts", t);
            reset();
            return false;
        }
    }

    /** The shortcut's target key is being held (Goo's watchdog must not release it). */
    static boolean holds(View k) {
        return k != null && k == target;
    }

    private static void cancelTarget() {
        if (target != null) { try { Goo.up(target); } catch (Throwable ignored) {} }
        target = null;
    }

    private static void reset() {
        cancelTarget();                                      // never leave a key pressed
        tracking = false;
        armed = false;
        start = null;
        target = null;
    }

    private static boolean inside(View root, View k, float x, float y) {
        if (k == null) return false;
        int[] r = new int[2], kk = new int[2];
        root.getLocationInWindow(r);
        k.getLocationInWindow(kk);
        float lx = x + r[0] - kk[0], ly = y + r[1] - kk[1];
        return lx >= 0 && ly >= 0 && lx < k.getWidth() && ly < k.getHeight();
    }

    /** The language switch key (globe). */
    private static boolean isGlobe(View k) {
        String id = "";
        try { if (k.getId() != View.NO_ID) id = k.getResources().getResourceEntryName(k.getId()).toLowerCase(java.util.Locale.ROOT); } catch (Throwable ignored) {}
        CharSequence cd = k.getContentDescription();
        String d = cd == null ? "" : cd.toString().toLowerCase(java.util.Locale.ROOT);
        return id.contains("language") || id.contains("globe") || d.contains("language") || d.contains("globe");
    }

    private static final int SELECT_ALL = 1, UNDO = 2, CUT = 3, COPY = 4, PASTE = 5;

    private static int action(View k) {
        TextView t = mainLabel(k);
        if (t == null || t.getText() == null || t.getText().length() != 1) return 0;
        switch (Character.toLowerCase(t.getText().charAt(0))) {
            case 'a': return SELECT_ALL;
            case 'z': return UNDO;
            case 'x': return CUT;
            case 'c': return COPY;
            case 'v': return PASTE;
            default: return 0;
        }
    }

    private static TextView mainLabel(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (!(v instanceof android.view.ViewGroup)) return null;
        TextView best = null;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            TextView t = mainLabel(g.getChildAt(i));
            if (t != null && t.getVisibility() == View.VISIBLE && t.getText() != null && t.getText().length() > 0 && (best == null || t.getTextSize() > best.getTextSize())) best = t;
        }
        return best;
    }

    private static void perform(View root, int act) {
        InputMethodService ims = Glass.ims(root.getContext());
        InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
        if (ic == null) return;
        switch (act) {
            case SELECT_ALL: ic.performContextMenuAction(android.R.id.selectAll); break;
            case CUT: ic.performContextMenuAction(android.R.id.cut); break;
            case COPY: ic.performContextMenuAction(android.R.id.copy); break;
            case PASTE: ic.performContextMenuAction(android.R.id.paste); break;
            case UNDO: {
                long now = SystemClock.uptimeMillis();
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON));
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON));
                break;
            }
        }
        Haptics.fx(root.getContext(), "camera.click_up", true);
        L.d("editing shortcut " + act);
    }
}
