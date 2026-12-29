package com.liquidglass.kb;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Pure mode, part 3: the strip above the keys carries suggestions only. Gboard's toolbar buttons keep
 * their place (so suggestions stay centred and nothing is laid out again) but are neither drawn nor
 * touchable. Holding ?123 opens the toolbar menu, where the clipboard, translate and settings live;
 * while that menu is open its buttons are all there.
 */
final class PureHeader {
    private PureHeader() {}

    private static final String MENU = "key_pos_header_access_points_menu", MIC = "key_pos_header_power_key";

    private static ArrayList<WeakReference<View>> parts = new ArrayList<>();
    private static final ArrayList<WeakReference<View>> mics = new ArrayList<>();
    private static WeakReference<View> menu;
    private static final int TAG_WIDTH = 0x6c6b0093;         // Gboard's own width of a button we narrowed
    private static final long NO_KEYS_MS = 120;
    private static boolean hidden, typing;
    private static long noKeysSince;
    /** The way back to letters on a symbols page, if this page has one. */
    private static View letters;
    /** Our hold opened the menu / and it has been on screen since. */
    private static boolean held, heldShown;
    private static final long RETURN_MS = 1500;
    private static long returnUntil, nextTry;

    /** Any of these on the page: it is for typing (letters, symbols, a number pad), not the toolbar menu. */
    private static boolean typingKey(String id) {
        return id.equals("key_pos_space") || id.equals("key_pos_ime_action") || id.startsWith("key_pos_del");
    }

    /**
     * Before every frame: Gboard builds a new strip for each page (letters, ?123, symbols) and shows it
     * at once, so waiting for the next glass pass let its buttons appear for a moment, or stay.
     */
    static void sync(View root) {
        boolean pure = PurePrefs.on(root.getContext());
        if (!pure && !hidden) return;
        ArrayList<WeakReference<View>> old = parts;
        parts = new ArrayList<>();
        menu = null;
        typing = false;
        letters = null;
        mics.clear();
        boolean micKey = PureKeys.sync(root);
        if (pure) {
            collect(root);
            // Gboard's voice button goes when there is another one: under the keyboard, in the row, or (on a
            // symbols page) one tap back on the letters, where the strip coming up for it would be a jump
            if (micKey || NavKeys.carriesEmoji(root.getContext()) || PureFloat.showing()
                    || (letters != null && PureKeys.voice(root.getContext()))) parts.addAll(mics);
        }
        // told by what the page lacks, not by the menu's class: that differs between Gboard versions.
        // A page being swapped has no keys for a frame or two either, so it has to last
        long now = SystemClock.uptimeMillis();
        if (typing || !pure) noKeysSince = 0;
        else if (noKeysSince == 0) { noKeysSince = now; root.postInvalidateDelayed(NO_KEYS_MS + 20); }
        boolean menuOpen = noKeysSince != 0 && now - noKeysSince >= NO_KEYS_MS;
        if (menuOpen) parts.clear();
        hidden = pure && !menuOpen;
        backToLetters(root, menuOpen);
        for (WeakReference<View> r : old) if (!holds(r.get())) show(r.get(), true);
        for (WeakReference<View> r : parts) show(r.get(), false);
        PureStrip.sync(root, pure && menu != null ? menu.get() : null, hidden);
    }

    /**
     * Holding ?123 begins with Gboard's switch to the symbols (it acts on finger down), so closing the
     * menu came back to those. The hold started on letters: go back there.
     */
    private static void backToLetters(View root, boolean menuOpen) {
        if (menuOpen) { heldShown = held; return; }
        if (!typing) return;
        long now = SystemClock.uptimeMillis();
        if (heldShown) { held = heldShown = false; returnUntil = now + RETURN_MS; nextTry = now; }
        if (returnUntil == 0) return;
        final View key = letters;
        if (now > returnUntil || key == null) { returnUntil = 0; return; }
        // one-handed and floating build the keyboard anew and lose the first tap: look again until letters show
        if (now >= nextTry) {
            nextTry = now + 300;
            root.post(() -> { if (returnUntil != 0 && key.isAttachedToWindow() && key.isShown()) tap(root, key); });
        }
        root.postInvalidateDelayed(320);
    }

    static boolean isPart(View v) { return holds(v); }

    private static boolean holds(View v) {
        for (WeakReference<View> r : parts) if (r.get() == v) return true;
        return false;
    }

    /** Also what is not visible yet: Gboard may show it without another layout. */
    private static void collect(View v) {
        String cls = v.getClass().getName(), id = Glass.idName(v);
        if (MENU.equals(id)) {
            WeakReference<View> r = new WeakReference<>(v);
            if (menu == null || v.isShown()) menu = r;
            parts.add(r);
        } else if (MIC.equals(id)) {
            mics.add(new WeakReference<>(v));
        } else if (cls.endsWith("AccessPointsBar")) {
            parts.add(new WeakReference<>(v));
        } else if (cls.endsWith("SoftKeyView")) {
            boolean shown = v.getHeight() > 0 && (!typing || letters == null) && v.isShown();
            if (shown && typingKey(id)) typing = true;
            if (shown && id.equals("key_pos_back_to_prime")) letters = v;
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i));
        }
    }

    /** Android's transition opacity: Gboard animates the ordinary one and never sees this. */
    private static void show(View v, boolean on) {
        if (v == null) return;
        width(v, on);
        float a = on ? 1f : 0f;
        if (v.getTransitionAlpha() != a) v.setTransitionAlpha(a);
    }

    /** The two buttons at the ends give their room to the words between them (one pixel is left to press the menu by). */
    private static void width(View v, boolean on) {
        String id = Glass.idName(v);
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p == null || !(MENU.equals(id) || MIC.equals(id))) return;
        Object own = v.getTag(TAG_WIDTH);
        if (on ? !(own instanceof Integer) : p.width == 1) return;
        if (on) p.width = (Integer) own;
        else { v.setTag(TAG_WIDTH, p.width); p.width = 1; }
        if (on) v.setTag(TAG_WIDTH, null);
        v.setLayoutParams(p);
    }

    // ---- touch

    private static boolean blocking, tapping, taken;
    private static Runnable hold;
    private static float downX, downY;

    /** True: the gesture is ours. Gboard must not see a touch on a button nobody can see. */
    static boolean onTouch(View root, MotionEvent e) {
        if (tapping) return false;                               // our own tap on the hidden menu button
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_UP) PureOpeners.touched(root.getContext());
        if (a == MotionEvent.ACTION_DOWN) {
            stop(root);
            taken = blocking = false;
            PureStrip.touched();
            returnUntil = 0;                                     // the user is typing: whatever page they are on is theirs
        }
        if (PureKeys.onTouch(root, e) || PureIdle.onTouch(root, e)) return true;
        if (a == MotionEvent.ACTION_DOWN) {
            blocking = hidden && (PureStrip.folded() ? PureStrip.inGap(root, e.getY()) : overHidden(e.getX(), e.getY(), root));
            if (!blocking && hidden) arm(root, e);
        } else if (hold != null) {
            float slop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
            if (a != MotionEvent.ACTION_MOVE || Math.hypot(e.getX() - downX, e.getY() - downY) > slop) stop(root);
        }
        return blocking || taken;
    }

    /** This gesture began on a hidden button or one of our words: the swipe that hides the keyboard still counts. */
    static boolean onBar() { return blocking || PureIdle.touched(); }

    private static void arm(View root, MotionEvent e) {
        View key = Haptics.keyAt(root, e.getX(), e.getY());
        if (key == null || !"key_pos_switch_to_symbol".equals(Glass.idName(key))) return;
        downX = e.getX();
        downY = e.getY();
        hold = () -> {
            hold = null;
            // read now, not when the finger landed: Gboard shows the symbols as soon as ?123 goes down, with a new strip
            View m = menu != null ? menu.get() : null;
            if (m == null || !m.isAttachedToWindow() || !root.isAttachedToWindow()) { L.d("pure mode: no toolbar menu to open"); return; }
            send(root, MotionEvent.ACTION_CANCEL, downX, downY, SystemClock.uptimeMillis());   // Gboard forgets the ?123 press
            taken = true;                                        // the finger still down belongs to nobody now
            Haptics.pick(root.getContext());
            // a folded strip first gets its room back: until then its button lies under the keys
            PureStrip.open(1200);
            root.invalidate();
            root.postDelayed(() -> {
                View now = menu != null ? menu.get() : null;
                if (now != null && now.isShown() && !PureStrip.folded()) { held = true; heldShown = false; tap(root, now); }
            }, 120);
        };
        root.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
    }

    private static void stop(View root) {
        if (hold != null) root.removeCallbacks(hold);
        hold = null;
    }

    /** Presses Gboard's own menu button, the same in every version. */
    private static void tap(final View root, View key) {
        int[] k = new int[2], r = new int[2];
        key.getLocationInWindow(k);
        root.getLocationInWindow(r);
        final float x = k[0] - r[0] + key.getWidth() / 2f, y = k[1] - r[1] + key.getHeight() / 2f;
        final long at = SystemClock.uptimeMillis();
        send(root, MotionEvent.ACTION_DOWN, x, y, at);
        root.postDelayed(() -> send(root, MotionEvent.ACTION_UP, x, y, at), 40);
    }

    private static void send(View root, int action, float x, float y, long downTime) {
        MotionEvent e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0);
        tapping = true;
        try {
            root.dispatchTouchEvent(e);
        } finally {
            tapping = false;
            e.recycle();
        }
    }

    private static boolean overHidden(float x, float y, View root) {
        int[] r = new int[2], p = new int[2];
        root.getLocationInWindow(r);
        for (WeakReference<View> ref : parts) {
            View v = ref.get();
            if (v == null || !v.isShown()) continue;
            v.getLocationInWindow(p);
            float vx = x + r[0] - p[0], vy = y + r[1] - p[1];
            if (vx >= 0 && vy >= 0 && vx < v.getWidth() && vy < v.getHeight()) return true;
        }
        return false;
    }
}
