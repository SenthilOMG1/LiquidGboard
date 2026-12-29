package com.liquidglass.kb;

import android.content.Context;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Keyboard haptics on Honor's Magic Haptics engine (com.hihonor.android.haptic, framework-magic.jar).
 *
 * Feel: a real key travel. Finger down = one firm, short click ("in"); finger up = a lighter,
 * sharper tick ("out"). Every effect is a single transient: no multi-pulse waves and no
 * low-sharpness slices, since those ring and feel like a spring.
 *
 * Gboard still decides WHEN to vibrate (its own vibration toggle is respected). If the engine is
 * missing, every call returns false and Gboard's original path runs.
 *
 * Hooks (smali, PressEffectPlayerImpl = pny):
 *  - every View.performHapticFeedback(I) in pny -> perform(View, int)
 *  - pny.d(View,int) start                      -> note(View)
 *  - pny.f(int) start                           -> vibrate(int)   (custom-strength path)
 * plus touch() -> release(View) when a key is let go (our own "out" click).
 */
public final class Haptics {
    private static final int TRANSIENT = 0;
    private static final int CHANNEL = 0;
    private static final int USAGE_GAME = 5; // proven in Orb; plays as UI feedback

    private static boolean triedInit;
    private static Object player;
    private static Object attributes;
    private static Constructor<?> channelBuilderCtor, waveCtor;
    private static Method setChannelId, addSlice, buildChannel, addChannel, setWave, play;
    private static View lastView;
    private static long lastDownAt;

    private Haptics() {}

    // ---- touch tracking (InputView.dispatchTouchEvent hook): which key each finger went down on
    private static final android.util.SparseArray<View> downKey = new android.util.SparseArray<>();

    /** A pointer is still tracked on this key. */
    static boolean isHeld(View k) {
        if (Shortcuts.holds(k)) return true;
        for (int i = 0; i < downKey.size(); i++) if (downKey.valueAt(i) == k) return true;
        return false;
    }
    private static final android.util.SparseArray<float[]> downAt = new android.util.SparseArray<>();
    private static View touchedKey;

    /** The key under the finger (the one a long-press popup belongs to), or null. */
    static View pressedKey() {
        return touchedKey;
    }
    private static long touchedAt;

    /** Called first thing in InputView.dispatchTouchEvent, before Gboard plays its haptic. */
    /** Patched hook (new installs): Haptics first, then editing shortcuts may take the gesture. */
    private static java.lang.ref.WeakReference<View> touchRoot;

    /** The keyboard view that last got a touch (any phone), or null. */
    static View touchRoot() {
        View r = touchRoot != null ? touchRoot.get() : null;
        return r != null && r.isAttachedToWindow() ? r : null;
    }

    static void cancel(View root) {
        LongPressEdit.cancel(root);
        if (touchRoot == null || touchRoot.get() != root) return;
        touchRoot = null;
        downKey.clear();
        downAt.clear();
        touchedKey = glideKey = lastView = null;
        touchedAt = deleteDownAt = 0;
        swipeArmed = glideOn = limitPlayed = false;
        deleteRun = 0;
        Focus.cancel(root);
    }

    static void expire(View key) {
        for (int i = downKey.size() - 1; i >= 0; i--) {
            if (downKey.valueAt(i) != key) continue;
            downAt.remove(downKey.keyAt(i));
            downKey.removeAt(i);
        }
        if (touchedKey == key) { touchedKey = null; touchedAt = 0; }
        if (glideKey == key) { glideKey = null; glideOn = false; }
        if (isDelete(key)) deleteDownAt = 0;
        LongPressEdit.expire(key);
    }

    public static boolean touchConsume(View root, android.view.MotionEvent ev) {
        if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && (touchRoot == null || touchRoot.get() != root))
            touchRoot = new java.lang.ref.WeakReference<>(root);
        try {
            if (PureHeader.onTouch(root, ev)) {              // Pure mode: a hidden toolbar button, a first word, or the hold on ?123
                if (PureHeader.onBar()) dismissOnly(root, ev);
                return true;
            }
        } catch (Throwable t) { L.e("pure header touch", t); }
        boolean consumed = false;
        try { consumed = LongPressEdit.onTouch(root, ev); } catch (Throwable t) { L.e("long edit touch", t); }
        if (!consumed) touch(root, ev);
        return consumed;
    }

    public static void touch(View root, android.view.MotionEvent ev) {
        try {
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) {
                touchRoot = new java.lang.ref.WeakReference<>(root);
                Chips.touched(root, ev.getX(), ev.getY());
            }
            int idx = ev.getActionIndex();
            int id = ev.getPointerId(idx);
            if (a == android.view.MotionEvent.ACTION_DOWN) dismissStart(root, ev.getX(), ev.getY());
            else if (a == android.view.MotionEvent.ACTION_MOVE && swipeArmed) dismissMove(root, ev.getX(), ev.getY());
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL
                    || a == android.view.MotionEvent.ACTION_POINTER_DOWN || a == android.view.MotionEvent.ACTION_POINTER_UP) swipeArmed = false;   // one finger only
            if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_POINTER_DOWN) {
                View k = keyAt(root, ev.getX(idx), ev.getY(idx));
                long now = SystemClock.uptimeMillis();
                if (k != null || a == android.view.MotionEvent.ACTION_DOWN) { touchedKey = k; touchedAt = now; }
                if (k != null) keyDown();
                fingerOnKeyboardAt = now;
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    // a new gesture: anything left from a lost UP is stale (watchdog / isHeld rely on this)
                    for (int i = 0; i < downKey.size(); i++) {         // release keys whose UP never came
                        View old = downKey.valueAt(i);
                        if (old != null && old != k) Goo.up(old);
                    }
                    downKey.clear(); downAt.clear();
                    glideKey = k; glideOn = false; deleteRun = 0; limitPlayed = false; deleteDownAt = 0;
                }
                View prev = downKey.get(id);
                downKey.put(id, k);
                if (prev != null && prev != k && downKey.indexOfValue(prev) < 0) Goo.up(prev);   // pointer id reused without an UP
                if (k != null) Goo.down(root, k, ev.getX(idx), ev.getY(idx));
                if (isDelete(k)) deleteDownAt = now;   // a second finger on a letter must not stop held-delete ticks
                downAt.put(id, new float[]{ev.getX(idx), ev.getY(idx), now});
            } else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_POINTER_UP) {
                View k = downKey.get(id);
                float[] d = downAt.get(id);
                downKey.remove(id);
                downAt.remove(id);
                // the key lets go only with its last finger (two thumbs on the space bar: lifting one kept
                // the other's press, its moves were ignored once the spring had been released)
                boolean stillHeld = k != null && downKey.indexOfValue(k) >= 0;
                if (k != null && !stillHeld) Goo.up(k);
                if (isDelete(k) && !stillHeld) deleteDownAt = 0;
                if (k == null || d == null || stillHeld) return;   // no "out" click while another finger is on it
                float dx = ev.getX(idx) - d[0], dy = ev.getY(idx) - d[1];
                float slop = 24 * root.getResources().getDisplayMetrics().density;
                long held = SystemClock.uptimeMillis() - (long) d[2];
                // no "out" click after a glide-typing swipe, a long-press or a cursor drag
                if (dx * dx + dy * dy > slop * slop || held > 450) return;
                release(k);
            } else if (a == android.view.MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < ev.getPointerCount(); i++) {
                    View k = downKey.get(ev.getPointerId(i));
                    if (k != null) Goo.move(root, k, ev.getX(i), ev.getY(i));
                }
                if (ev.getPointerCount() == 1) glide(root, ev);
            } else if (a == android.view.MotionEvent.ACTION_CANCEL) {
                for (int i = 0; i < downKey.size(); i++) if (downKey.valueAt(i) != null) Goo.up(downKey.valueAt(i));
                deleteDownAt = 0;
                downKey.clear();
                downAt.clear();
            }
        } catch (Throwable t) {
            L.e("touch", t);
        }
    }

    private static long deleteDownAt, lastTickAt, lastKeyFxAt;
    private static int deleteRun;
    private static long lastShiftAt, shiftPressAt;
    private static Kind shiftKind = Kind.SHIFT;

    /** The press played nothing (its category is switched off): no "out" click may follow it. */
    private static boolean silenced(Context c, Kind k) {
        switch (k) {
            case SPACE: return !Prefs.b(c, Prefs.HAPTIC_SPACE);
            case DELETE: case REPEAT: return !Prefs.b(c, Prefs.HAPTIC_DELETE);
            case ENTER: return !Prefs.b(c, Prefs.HAPTIC_ENTER);
            default: return false;
        }
    }

    private static boolean isDelete(View k) {
        return k != null && "delete".equals(kind(k));
    }

    private static final int TAG_KIND = 0x6c6b0030;

    /** What a key is, from its resource id / description; cached on the view (no lookup per touch). */
    static String kind(View k) {
        Object o = k.getTag(TAG_KIND);
        CharSequence cd = k.getContentDescription();
        String d = cd == null ? "" : cd.toString().toLowerCase(java.util.Locale.ROOT);
        if (o instanceof String[] && d.equals(((String[]) o)[1])) return ((String[]) o)[0];
        String id = "";
        try { if (k.getId() != View.NO_ID) id = k.getResources().getResourceEntryName(k.getId()).toLowerCase(java.util.Locale.ROOT); } catch (Throwable ignored) {}
        String r;
        if (id.contains("space") || d.equals("space")) r = "space";
        else if (id.contains("del") || d.contains("delete") || d.contains("backspace")) r = "delete";
        else if (id.contains("shift") || d.startsWith("shift") || d.contains("caps lock")) r = "shift";
        else if (id.contains("enter") || id.endsWith("ime_action") || d.equals("enter") || d.equals("search") || d.equals("send")
                || d.equals("done") || d.equals("next") || d.equals("go") || d.equals("previous")) r = "enter";
        else if (id.contains("switch") || id.contains("symbol") || id.contains("emoji") || id.contains("language")
                || d.contains("symbols") || d.equals("letters") || d.contains("emoji") || d.contains("switch to")
                || d.contains("next language") || d.contains("numbers")) r = "layout";
        else r = "key";
        k.setTag(TAG_KIND, new String[]{r, d});
        return r;
    }

    /**
     * IME onUpdateSelection hook (GoogleInputMethodService). While delete is held, each removed
     * character arrives here: tick like the camera zoom slider's detents. Bigger jumps (Gboard
     * speeds up to whole words) get a firmer detent.
     */
    /** As the installer hooks it: onUpdateSelection's first three arguments in a row (any register number works). */
    public static void selection(int oldStart, int oldEnd, int newStart) {
        selection(oldStart, newStart);
    }

    public static void selection(int oldStart, int newStart) {
        caret = newStart;
        try {
            if (deleteDownAt == 0 || newStart >= oldStart) return;
            long now = SystemClock.uptimeMillis();
            if (now - deleteDownAt < 300) return;   // the first delete already clicked
            if (now - lastTickAt < 14) return;      // driver min interval is 12 ms
            lastTickAt = now;
            View k = touchedKey;
            if (k == null || !enabled(k.getContext()) || !Prefs.b(k.getContext(), Prefs.HAPTIC_DELETE)) return;
            boolean word = oldStart - newStart > 1;
            deleteRun++;
            boolean ok;
            if (word) {
                ok = named(k.getContext(), "haptic.camera.common");
            } else {
                // the longer you hold, the firmer each detent: crisp (sharpness 100) all the way,
                // 3 ms transients ramping 38 -> 78 so the run builds up instead of buzzing flat
                int amp = 38 + Math.min(40, deleteRun * 3);
                ok = play(k.getContext(), 3, amp, 100) || named(k.getContext(), "haptic.camera.zooming");   // other phones: standard tick
            }
            if (deleteRun <= 2) L.d("hap slider " + (oldStart - newStart) + " ok=" + ok);
        } catch (Throwable t) {
            L.e("selection tick", t);
        }
    }

    // ---- swipe down on the suggestion bar: dismiss the keyboard
    private static boolean swipeArmed;
    private static float swipeX, swipeY;
    private static long swipeAt;
    private static final long SWIPE_AFTER_TYPING_MS = 700, SWIPE_MAX_MS = 600;

    /** The swipe down that hides the keyboard, for a gesture Gboard doesn't get. */
    private static void dismissOnly(View root, android.view.MotionEvent ev) {
        int a = ev.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) dismissStart(root, ev.getX(), ev.getY());
        else if (a == android.view.MotionEvent.ACTION_MOVE) { if (swipeArmed) dismissMove(root, ev.getX(), ev.getY()); }
        else swipeArmed = false;
    }

    private static void dismissStart(View root, float x, float y) {
        swipeArmed = false;
        if (!Prefs.b(root.getContext(), Prefs.SWIPE_DISMISS)) return;
        if (PureStrip.folded()) return;          // no strip to swipe: its place is the top row of keys
        if (Glass.toolbarEditing()) return;      // rearranging tools: dragging one down must not close the keyboard
        View hdr = GlassHeader.headerView();
        if (hdr == null || !hdr.isShown() || !(root instanceof android.view.ViewGroup)) return;
        android.graphics.Rect r = new android.graphics.Rect();
        hdr.getDrawingRect(r);
        try { ((android.view.ViewGroup) root).offsetDescendantRectToMyCoords(hdr, r); } catch (Throwable t) { return; }
        if (y < r.top || y > r.bottom) return;
        // mid-typing: a finger that lands a little high (the top letter row is right below the bar) and
        // slides down is a sloppy tap or a glide, not "hide". This touch is not counted yet, so it is the previous one
        if (android.os.SystemClock.uptimeMillis() - fingerOnKeyboardAt < SWIPE_AFTER_TYPING_MS) return;
        swipeArmed = true;
        swipeX = x;
        swipeY = y;
        swipeAt = android.os.SystemClock.uptimeMillis();
    }

    private static void dismissMove(View root, float x, float y) {
        float dp = root.getResources().getDisplayMetrics().density;
        float dy = y - swipeY, dx = Math.abs(x - swipeX);
        // a dismiss is a quick flick; a press held first is a long-press / drag (moving a toolbar item)
        long held = android.os.SystemClock.uptimeMillis() - swipeAt;
        if ((dy < 12 * dp && held > 300) || held > SWIPE_MAX_MS) { swipeArmed = false; return; }   // a slow drift never closes
        if (dy > 48 * dp && dx < dy * 0.6f) {
            swipeArmed = false;
            PureIdle.release();                      // the word it began on must not be typed when the finger lifts
            android.inputmethodservice.InputMethodService ims = GlassWindow.ims(root.getContext());
            if (ims != null) {
                fx(root.getContext(), "camera.click_up", true);
                L.d("swipe down: keyboard hidden");
                ims.requestHideSelf(0);
            }
        }
    }

    /** Generic light detent (kept for callers without a dedicated effect). */
    static void tick(Context c) {
        fx(c, "camera.zooming");
    }

    // ---- the keyboard's haptic language: every event its own Honor effect (odm slices table)
    static void connect(Context c)  { fx(c, "common.drag_into"); }    // liquid drops join: 4 ms, 80/80 thud
    static void detent(Context c)   { fx(c, "camera.gear_slip"); }    // neck stretching: gear detent 60/90
    static void pinchOff(Context c) { fx(c, "common.pinch"); }        // neck snaps: reversed 4 ms drive
    static void land(Context c)     { fx(c, "volume.change"); }       // tab lens lands on a new item
    static void notice(Context c)   { fx(c, "common.notice", true); } // smart chip appears
    static void pick(Context c)     { fx(c, "camera.click_up", true); } // chip / suggestion committed
    static void voice(Context c, boolean on) { fx(c, on ? "input.voice_enter" : "input.voice_end", true); }

    private static long lastFxAt;

    /** Non-key effect, gated so stacked events never cancel each other or smear (driver min ~12 ms). */
    /** Master gate for effects Gboard doesn't ask for: our toggle, and Gboard's key vibration seen on. */
    static boolean enabled(Context c) {
        return c != null && gboardVibrates && Prefs.b(c, Prefs.HAPTICS_ON);
    }

    /**
     * Gboard's "vibrate on keypress" as seen from what it does: it asks for a haptic on every key press
     * while that is on. Set by each request; cleared after MISS_LIMIT key presses in a row that got
     * none (it was switched off while the keyboard ran: before, our own effects carried on). Reading
     * its preference would need its private key name, which differs between Gboard versions.
     */
    private static boolean gboardVibrates;
    private static boolean awaitingAsk;
    private static int misses;
    private static final int MISS_LIMIT = 3;

    private static void gboardAsked() {
        gboardVibrates = true;
        awaitingAsk = false;
        misses = 0;
    }

    /** A key went down: did the previous key press get its haptic request? */
    private static void keyDown() {
        if (awaitingAsk && ++misses >= MISS_LIMIT && gboardVibrates) {
            gboardVibrates = false;
            L.d("gboard key vibration looks off: own effects paused");
        }
        awaitingAsk = true;
    }

    static boolean fx(Context c, String name) {
        return fx(c, name, false);
    }

    /** @param oneShot an event that happens once (voice on/off, chip): never dropped by the gate */
    static boolean fx(Context c, String name, boolean oneShot) {
        try {
            if (!enabled(c)) return false;
            long now = SystemClock.uptimeMillis();
            if (!oneShot && (now - lastFxAt < 16 || now - lastKeyFxAt < 12)) return false;
            lastFxAt = now;
            return named(c, "haptic." + name);
        } catch (Throwable t) {
            return false;
        }
    }

    // ---- glide typing texture: a fine tick each time the finger crosses into another letter
    private static View glideKey;
    private static boolean glideOn;
    private static long lastGlideAt, lastGlideScanAt;

    private static void glide(View root, android.view.MotionEvent ev) {
        View first = touchedKey;
        if (first == null || isDelete(first) || "space".equals(kind(first)) || GlassCandidates.isCandidate(first)) return; // cursor / swipe-delete / strip
        float[] d = downAt.get(ev.getPointerId(0));
        if (d == null) return;
        long now = SystemClock.uptimeMillis();
        if (!glideOn) {
            float dx = ev.getX() - d[0], dy = ev.getY() - d[1];
            float slop = 18 * root.getResources().getDisplayMetrics().density;
            if (dx * dx + dy * dy < slop * slop) return;
            glideOn = true;
        }
        if (now - lastGlideScanAt < 12) return;          // hit-test at most ~80 Hz
        lastGlideScanAt = now;
        View k = keyAt(root, ev.getX(), ev.getY());
        if (k == null || k == glideKey || now - lastGlideAt < 35) return;   // throttled crossings tick on the next scan
        glideKey = k;
        if (GlassCandidates.isCandidate(k)) return;
        lastGlideAt = now;
        if (enabled(k.getContext())) named(k.getContext(), "haptic.volume.change");
    }

    // ---- delete on an empty field: a boundary bump after the click
    private static boolean limitPlayed;

    /** Last caret position Gboard reported (onUpdateSelection), -1 unknown: no call to the app needed. */
    private static volatile int caret = -1;

    private static void checkEmpty(final View k) {
        if (limitPlayed || !enabled(k.getContext()) || !Prefs.b(k.getContext(), Prefs.HAPTIC_DELETE)) return;
        // nothing before the cursor = delete hits the wall. Uses the caret Gboard already told us
        // about instead of asking the app (a synchronous IPC per delete tap could stall typing)
        if (caret == 0) {
            limitPlayed = true;                                   // once per hold
            named(k.getContext(), "haptic.common.limit_light");   // 50 ms offset: lands after the click
        }
    }

    /** Deepest visible SoftKeyView under (x, y), in root coordinates. */
    static View keyAt(View root, float x, float y) {
        return root instanceof android.view.ViewGroup ? find((android.view.ViewGroup) root, x, y) : null;
    }

    private static View find(android.view.ViewGroup g, float x, float y) {
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            float cx = x + g.getScrollX() - c.getLeft() - c.getTranslationX();
            float cy = y + g.getScrollY() - c.getTop() - c.getTranslationY();
            if (cx < 0 || cy < 0 || cx >= c.getWidth() || cy >= c.getHeight()) continue;
            if (c.getClass().getName().endsWith("SoftKeyView")) return c;
            if (c instanceof android.view.ViewGroup) {
                View r = find((android.view.ViewGroup) c, cx, cy);
                if (r != null) return r;
            }
        }
        return null;
    }

    // ---- Honor's own tuned keyboard effects (odm/etc/vibrator/*slices_config*.xml, KEYBOARD category)
    private static Object vibEx;
    private static Method setHw;
    private static boolean triedEx;

    private static boolean named(Context c, String type) {
        if (!triedEx) {
            triedEx = true;
            try {
                Class<?> cls = Class.forName("com.hihonor.android.os.VibratorEx");
                vibEx = cls.getConstructor(Context.class).newInstance(c.getApplicationContext());
                setHw = cls.getMethod("setHwVibrator", String.class);
                boolean ok = (Boolean) cls.getMethod("isSupportHwVibrator", String.class).invoke(vibEx, "haptic.common.click_keyboard");
                L.d("honor VibratorEx ready, click_keyboard supported=" + ok);
                if (!ok) vibEx = null;
            } catch (Throwable t) {
                L.d("honor VibratorEx unavailable: " + t);
                vibEx = null;
            }
        }
        if (vibEx == null) return standard(c, type);
        try {
            setHw.invoke(vibEx, type);
            return true;
        } catch (Throwable t) {
            L.e("named haptic " + type, t);
            return standard(c, type);
        }
    }

    // ---- other phones: Honor's named effects mapped onto standard Android haptics
    private static android.os.Vibrator sysVib;
    private static Boolean primitives;

    /**
     * No Honor engine: play the closest standard effect (Android 12+ composition primitives, else
     * the predefined tick / click). Key presses never come here: they return false and Gboard's own
     * performHapticFeedback plays the phone's default key feel.
     */
    private static boolean standard(Context c, String type) {
        if (type.startsWith("haptic.common.click_keyboard") || type.contains("long_press") || type.contains("drag_cursor")
                || type.contains("double_click")) return false;
        try {
            if (sysVib == null) {
                sysVib = (android.os.Vibrator) c.getApplicationContext().getSystemService(Context.VIBRATOR_SERVICE);
                if (sysVib == null || !sysVib.hasVibrator()) { sysVib = null; return false; }
            }
            int prim; float scale; int fallback = android.os.VibrationEffect.EFFECT_TICK;
            switch (type) {
                case "haptic.common.drag_into":   prim = android.os.VibrationEffect.Composition.PRIMITIVE_THUD; scale = 0.5f; fallback = android.os.VibrationEffect.EFFECT_CLICK; break;
                case "haptic.common.pinch":       prim = android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK; scale = 0.8f; break;
                case "haptic.common.notice":      prim = android.os.VibrationEffect.Composition.PRIMITIVE_CLICK; scale = 0.6f; fallback = android.os.VibrationEffect.EFFECT_CLICK; break;
                case "haptic.camera.click_up":    prim = android.os.VibrationEffect.Composition.PRIMITIVE_CLICK; scale = 0.8f; fallback = android.os.VibrationEffect.EFFECT_CLICK; break;
                case "haptic.input.voice_enter":  prim = android.os.VibrationEffect.Composition.PRIMITIVE_QUICK_RISE; scale = 0.6f; fallback = android.os.VibrationEffect.EFFECT_CLICK; break;
                case "haptic.input.voice_end":    prim = android.os.VibrationEffect.Composition.PRIMITIVE_QUICK_FALL; scale = 0.6f; fallback = android.os.VibrationEffect.EFFECT_CLICK; break;
                case "haptic.common.limit_light": prim = android.os.VibrationEffect.Composition.PRIMITIVE_CLICK; scale = 0.4f; break;
                case "haptic.camera.common":      prim = android.os.VibrationEffect.Composition.PRIMITIVE_TICK; scale = 0.8f; break;
                default:                           prim = android.os.VibrationEffect.Composition.PRIMITIVE_TICK; scale = 0.45f; // detents, glide, slider, release
            }
            if (primitives == null) primitives = android.os.Build.VERSION.SDK_INT >= 31 && sysVib.areAllPrimitivesSupported(
                    android.os.VibrationEffect.Composition.PRIMITIVE_TICK, android.os.VibrationEffect.Composition.PRIMITIVE_CLICK,
                    android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK, android.os.VibrationEffect.Composition.PRIMITIVE_THUD,
                    android.os.VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, android.os.VibrationEffect.Composition.PRIMITIVE_QUICK_FALL);
            android.os.VibrationEffect e = primitives
                    ? android.os.VibrationEffect.startComposition().addPrimitive(prim, scale).compose()
                    : android.os.VibrationEffect.createPredefined(fallback);
            sysVib.vibrate(e);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    enum Kind { KEY, SPACE, DELETE, REPEAT, ENTER, RELEASE, HANDLE, LONG, SHIFT, CAPS, LAYOUT }

    /** Drop-in for View.performHapticFeedback(int) inside PressEffectPlayerImpl. */
    public static boolean perform(View v, int constant) {
        try {
            Context c = v.getContext();
            if (!Prefs.b(c, Prefs.HAPTICS_ON)) return v.performHapticFeedback(constant);
            Kind k;
            switch (constant) {
                case HapticFeedbackConstants.KEYBOARD_TAP:
                case HapticFeedbackConstants.VIRTUAL_KEY:
                    k = classify(v); break;
                case HapticFeedbackConstants.KEYBOARD_RELEASE:
                case HapticFeedbackConstants.VIRTUAL_KEY_RELEASE:
                    // touch() plays our own "out" click (or none when it is turned off): Gboard's is never wanted
                    return true;
                case HapticFeedbackConstants.TEXT_HANDLE_MOVE:
                case HapticFeedbackConstants.CLOCK_TICK:
                    k = Kind.HANDLE; break;
                case HapticFeedbackConstants.LONG_PRESS:
                    k = Kind.LONG; break;
                default:
                    k = null;
            }
            if (k != null && k != Kind.HANDLE) gboardAsked();
            if (k != null && duplicate(k)) return true;
            boolean ok = k != null && playKind(c, k, 100);
            if (ok) {
                if (k != Kind.RELEASE && k != Kind.HANDLE && !silenced(c, k)) lastDownAt = SystemClock.uptimeMillis();
                return true;
            }
            if (k != null && k != Kind.RELEASE && k != Kind.HANDLE) {
                // no engine effect for this one (other phones): Gboard's click, and our release click still follows
                boolean r = v.performHapticFeedback(constant);
                if (r && !silenced(c, k)) lastDownAt = SystemClock.uptimeMillis();
                return r;
            }
        } catch (Throwable t) {
            L.e("haptic perform failed", t);
        }
        return v.performHapticFeedback(constant);
    }

    private static long dupTouch = -1, dupAt;
    private static Kind dupKind;

    /** Gboard can ask twice for one press (perform + its custom vibration path): play it once. */
    private static boolean duplicate(Kind k) {
        long now = SystemClock.uptimeMillis();
        boolean dup = touchedAt == dupTouch && k == dupKind && now - dupAt < 30;
        dupTouch = touchedAt;
        dupKind = k;
        dupAt = now;
        return dup;
    }

    /** Last finger-down on the keyboard (uptime ms): Tint holds colour changes while typing. */
    static long lastTouchAt() {
        return touchedAt;
    }

    /** When a finger last went down on the keyboard. Never reset (touchedAt is, on hide / expiry). */
    private static volatile long fingerOnKeyboardAt;

    static long lastKeyboardTouchAt() {
        return fingerOnKeyboardAt;
    }

    /** Any finger still on the keyboard (long glide, held delete). */
    static boolean fingerDown() {
        return downKey.size() > 0;
    }

    public static void note(View v) {
        lastView = v;
    }

    /** Gboard's custom-vibration path; {@code strength} is its 0..100 slider. */
    public static boolean vibrate(int strength) {
        View v = lastView;
        if (v == null) return false;
        try {
            if (!Prefs.b(v.getContext(), Prefs.HAPTICS_ON)) return false;
            int scale = Math.max(30, Math.min(100, strength <= 0 ? 70 : strength));
            Kind kk = classify(v);
            gboardAsked();
            if (duplicate(kk)) return true;
            boolean ok = playKind(v.getContext(), kk, scale);
            if (ok && !silenced(v.getContext(), kk)) lastDownAt = SystemClock.uptimeMillis();
            return ok;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Key let go: the "out" half of the key travel. Only after a real haptic press. */
    public static void release(View key) {
        try {
            Context c = key.getContext();
            if (!Prefs.b(c, Prefs.HAPTICS_ON) || !Prefs.b(c, Prefs.HAPTIC_RELEASE)) return;
            long since = SystemClock.uptimeMillis() - lastDownAt;
            if (lastDownAt == 0 || since > 1500) return; // no press haptic was played (vibration off)
            lastDownAt = 0;
            String kk = kind(key);
            Kind k = "space".equals(kk) ? Kind.SPACE : "delete".equals(kk) ? Kind.DELETE : "enter".equals(kk) ? Kind.ENTER : null;
            if (k != null && silenced(c, k)) return;     // its press haptic is off: no out-click either
            // A very fast tap gets a slightly softer out-click so the pair doesn't blur together
            int scale = since < 45 ? 80 : 100;
            playKind(c, Kind.RELEASE, scale);
        } catch (Throwable t) {
            L.e("release haptic failed", t);
        }
    }

    static Kind classify(View v) {
        long now = SystemClock.uptimeMillis();
        View t = touchedKey;
        // the key this press went down on: fresh touch, or still held (delete auto-repeat). A glide
        // that started on space no longer turns every later letter into a space thock.
        View k = v != null && v.getClass().getName().endsWith("SoftKeyView") ? v : null;
        if (k == null) k = t != null && (now - touchedAt < 250 || isHeld(t)) ? t : null;
        if (k == null) return Kind.KEY;
        switch (kind(k)) {
            case "space": return Kind.SPACE;
            case "delete":
                if (now - touchedAt > 380) return Kind.REPEAT;
                checkEmpty(k);
                return Kind.DELETE;
            case "enter": return Kind.ENTER;
            case "shift": {
                // double tap = caps lock: a two-beat confirmation instead of a second click.
                // Counted per touch-down (Gboard may ask twice for one press: perform + vibrate)
                if (touchedAt == shiftPressAt) return shiftKind;
                boolean dbl = touchedAt - lastShiftAt < 350;
                lastShiftAt = dbl ? 0 : touchedAt;
                shiftPressAt = touchedAt;
                shiftKind = dbl ? Kind.CAPS : Kind.SHIFT;
                return shiftKind;
            }
            case "layout": return Kind.LAYOUT;
            default: return Kind.KEY;
        }
    }

    // Custom styles, modelled on Honor's keyboard effects: one transient, 3-6 ms drive,
    // high sharpness. {duration ms, intensity, sharpness}. Index 0 is unused (system effects).
    //                                   system      crisp          soft          deep          light
    private static final int[][] IN  = {{4, 100, 95}, {3, 90, 100}, {5, 70, 80}, {6, 100, 75}, {3, 60, 100}};
    // Lift-off: a short REVERSED pulse (negative drive, like Honor's click_keyboard_future):
    // the mass swings back the other way, which reads as the key springing out.
    private static final int[][] OUT = {{3, -45, 100}, {3, -45, 100}, {3, -32, 90}, {4, -50, 85}, {3, -28, 100}};

    /** Plays one effect so the settings screen can preview it. */
    public static boolean preview(Context c, String which) {
        if (!Prefs.b(c, Prefs.HAPTICS_ON)) return false;
        Kind k;
        switch (which) {
            case "space": k = Kind.SPACE; break;
            case "delete": k = Kind.DELETE; break;
            case "enter": k = Kind.ENTER; break;
            case "out": k = Kind.RELEASE; break;
            default: k = Kind.KEY;
        }
        return playKind(c, k, 100);
    }

    private static boolean playKind(Context c, Kind k, int scale) {
        if (k != Kind.RELEASE && k != Kind.HANDLE) lastKeyFxAt = SystemClock.uptimeMillis();
        int style = Math.max(0, Math.min(IN.length - 1, Prefs.i(c, Prefs.STYLE)));
        switch (k) {
            case SPACE: if (!Prefs.b(c, Prefs.HAPTIC_SPACE)) return true; break;
            case DELETE: if (!Prefs.b(c, Prefs.HAPTIC_DELETE)) return true; break;
            case ENTER: if (!Prefs.b(c, Prefs.HAPTIC_ENTER)) return true; break;
            default:
        }
        if (k == Kind.REPEAT) return true;   // held delete = slider ticks from selection(), every style
        if (style == 0) {
            // Exactly what Honor's own keyboards play; intensity follows the system keyboard
            // vibration setting (driver KEYBOARD category).
            String type;
            switch (k) {
                case SPACE: type = "haptic.common.click_keyboard_space"; break;
                case DELETE: type = "haptic.common.click_keyboard_delet"; break;
                case REPEAT: return true; // held delete = slider ticks from selection()
                // lift-off: Honor's lightest, sharpest tick (50 amp, 100 sharpness, feedback
                // category = about half the keyboard amplitude) -> a crisp "out"
                case RELEASE: type = "haptic.camera.zooming"; break;
                case ENTER: type = "haptic.common.click_keyboard_strong"; break;
                case LONG: type = "haptic.common.long_press_context_menu"; break;
                case HANDLE: type = "haptic.common.drag_cursor"; break;
                case SHIFT: type = "haptic.common.click_keyboard_2"; break;   // 3 ms 100/100: crisp, lighter than a letter
                case CAPS: type = "haptic.common.double_click"; break;        // two beats: locked
                case LAYOUT: type = "haptic.common.click_keyboard_5"; break;  // softer thock: a different "room"
                default: type = "haptic.common.click_keyboard";
            }
            if (named(c, type)) return true;
        }
        int[] e;
        int strength = Prefs.i(c, Prefs.STRENGTH);
        int[] in = IN[style];
        switch (k) {
            case RELEASE: e = OUT[style].clone(); break;
            case SPACE: e = new int[]{in[0] + 1, in[1], Math.max(40, in[2] - 35)}; break;   // deeper thock
            case DELETE: e = new int[]{in[0], in[1], Math.max(45, in[2] - 30)}; break;
            case REPEAT: e = new int[]{in[0], in[1] * 8 / 10, Math.max(60, in[2] - 15)}; break;
            case ENTER: e = new int[]{in[0] + 2, in[1], Math.max(50, in[2] - 15)}; break;
            case HANDLE: e = new int[]{3, 45, 85}; break;
            case LONG: e = new int[]{6, 95, 85}; break;
            case SHIFT: e = new int[]{in[0], in[1] * 85 / 100, 100}; break;
            case CAPS: e = new int[]{in[0] + 2, in[1], 90}; break;
            case LAYOUT: e = new int[]{in[0] + 1, in[1] * 85 / 100, Math.max(50, in[2] - 20)}; break;
            default: e = in.clone();
        }
        // strength 0..100 -> 0.35x..1.15x of the tuned value
        float gain = (0.35f + 0.8f * strength / 100f) * scale / 100f;
        int amp = Math.round(e[1] * gain);
        amp = amp < 0 ? Math.max(-100, Math.min(-1, amp)) : Math.max(1, Math.min(100, amp));
        if (play(c, e[0], amp, e[2])) return true;
        // Engine may refuse negative drive: fall back to a soft positive tick
        return amp < 0 && play(c, e[0], Math.max(1, -amp * 2 / 3), e[2]);
    }

    private static synchronized boolean play(Context ctx, int duration, int intensity, int sharpness) {
        if (!init(ctx)) return false;
        try {
            Object b = channelBuilderCtor.newInstance();
            setChannelId.invoke(b, CHANNEL);
            addSlice.invoke(b, 0, TRANSIENT, duration, intensity, sharpness);
            Object wave = waveCtor.newInstance();
            addChannel.invoke(wave, buildChannel.invoke(b));
            return (Boolean) setWave.invoke(player, attributes, wave) && (Integer) play.invoke(player, 0) >= 0;
        } catch (Throwable t) {
            L.e("magic haptic play failed", t);
            return false;
        }
    }

    private static boolean init(Context ctx) {
        if (triedInit) return player != null;
        triedInit = true;
        try {
            L.init(ctx);
            Class<?> playerCls = Class.forName("com.hihonor.android.haptic.HnHapticPlayer");
            Class<?> attrsCls = Class.forName("com.hihonor.android.haptic.HnHapticAttributes");
            Class<?> waveCls = Class.forName("com.hihonor.android.haptic.HnHapticWave");
            Class<?> channelCls = Class.forName("com.hihonor.android.haptic.HnHapticChannel");
            Class<?> cbCls = Class.forName("com.hihonor.android.haptic.HnHapticChannel$Builder");
            Class<?> i = int.class;
            setChannelId = cbCls.getMethod("setChannelId", i);
            addSlice = cbCls.getMethod("addSlice", i, i, i, i, i);
            buildChannel = cbCls.getMethod("build");
            addChannel = waveCls.getMethod("addHnHapticChannel", channelCls);
            setWave = playerCls.getMethod("setHapticWave", attrsCls, waveCls);
            play = playerCls.getMethod("play", i);
            channelBuilderCtor = cbCls.getConstructor();
            waveCtor = waveCls.getConstructor();
            Object a = attrsCls.getConstructor().newInstance();
            attrsCls.getMethod("setUsage", i).invoke(a, USAGE_GAME);
            attributes = a;
            player = playerCls.getConstructor(Context.class).newInstance(ctx.getApplicationContext());
            L.d("magic haptics ready");
        } catch (Throwable t) {
            L.d("magic haptics unavailable: " + t);
            player = null;
        }
        return player != null;
    }
}
