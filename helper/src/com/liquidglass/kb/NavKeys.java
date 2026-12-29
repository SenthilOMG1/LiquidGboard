package com.liquidglass.kb;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;

/**
 * Pure mode, part 2: the two buttons Android draws under the keyboard. The left one (hide keyboard)
 * opens the emoji panel and the right one (switch keyboard) starts voice typing; holding them does
 * what they did before. Android's own views stay: only their picture and touch handling change.
 * With two or more languages the left one is the globe instead, and emoji has a key beside ?123 ({@link PureKeys}).
 *
 * Phones with navigation buttons, and landscape, have no such bar: there the emoji key stays on the keyboard
 * and {@link PureKeys} puts a voice key beside it.
 */
final class NavKeys {
    private NavKeys() {}

    private static final int TAG_ICON = 0x6c6b0090;
    private static final String SEEN = "pure_nav_bar";       // "yes" / "no": this phone draws the bar
    private static long missingSince;
    private static java.lang.ref.WeakReference<View> known;                               // the bar last looked at while Pure mode is off

    /** The bar can carry emoji, so the keyboard doesn't need its own key. Asked while a keyboard is built. */
    static boolean carriesEmoji(Context c) {
        if (!Prefs.b(c, Prefs.GLASS_ON)) return false;       // the bar is only dressed on the glass keyboard
        if (c.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) return false;
        String seen = Prefs.s(c, SEEN, "");
        return seen.isEmpty() ? gestureNavigation() : "yes".equals(seen);
    }

    private static boolean gestureNavigation() {
        try {
            Resources r = Resources.getSystem();
            int id = r.getIdentifier("config_navBarInteractionMode", "integer", "android");
            return id != 0 && r.getInteger(id) == 2;
        } catch (Throwable t) {
            return false;
        }
    }

    /** What the left button under the keyboard is for. */
    static int left(Context c) { return Languages.many(c) ? NavIcon.GLOBE : NavIcon.EMOJI; }

    /** {@code frame}: Android's bar in the keyboard window, null when there is none. Cheap: runs before every frame. */
    static void sync(View decor, View frame) {
        Context c = decor.getContext();
        boolean pure = PurePrefs.on(c);
        if (!pure && frame != null && known != null && known.get() == frame) return;    // nothing to dress, and the bar is already noted
        boolean portrait = c.getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;
        if (frame == null || frame.getVisibility() != View.VISIBLE || frame.getHeight() == 0) {
            if (portrait && decor.isShown() && decor.getHeight() > 0) missing(decor);
            return;
        }
        missingSince = 0;
        known = new java.lang.ref.WeakReference<>(frame);
        if (!GboardEvents.available(frame.getContext())) { remember(c, "no"); return; }
        if (!pure) {                                         // learned beforehand: some makers misreport gesture navigation
            if (portrait) remember(c, named(frame, "input_method_nav_back") instanceof ImageView ? "yes" : "no");
            else known = null;
            return;
        }
        boolean emoji = dress(frame, "input_method_nav_back", left(c));
        dress(frame, "input_method_nav_ime_switcher", NavIcon.MIC);
        if (portrait) remember(c, emoji ? "yes" : "no");
    }

    /** Android adds the bar a moment after the window: only a lasting absence counts. */
    private static void missing(View decor) {
        long now = SystemClock.uptimeMillis();
        if (missingSince == 0) {
            missingSince = now;
            decor.postDelayed(decor::invalidate, 1600);      // a still keyboard draws no frame that would look again
        } else if (now - missingSince > 1500) remember(decor.getContext(), "no");
    }

    private static void remember(Context c, String seen) {
        if (seen.equals(Prefs.s(c, SEEN, ""))) return;
        Prefs.get(c).edit().putString(SEEN, seen).apply();
        L.d("pure mode: nav bar buttons " + seen);
    }

    private static boolean dress(View frame, String name, int kind) {
        View v = named(frame, name);
        if (!(v instanceof ImageView)) return false;
        int want = PureFloat.showing() ? View.INVISIBLE : View.VISIBLE;       // a floating keyboard has its own two
        if (v.getVisibility() != want) v.setVisibility(want);
        if (kind(v) != kind) wire(v, kind, true);
        // never setImageDrawable: Android casts its own drawable type back out of this view
        ImageView img = (ImageView) v;
        if (img.getImageAlpha() != 0) img.setImageAlpha(0);
        tint(v);
        return true;
    }

    /** The floating keyboard just showed its own buttons: Android's go now, not at the next look at the bar. */
    static void floated() {
        View frame = GlassWindow.navFrame();
        if (frame == null || !frame.isAttachedToWindow()) return;
        for (String name : new String[]{"input_method_nav_back", "input_method_nav_ime_switcher"}) {
            View v = named(frame, name);
            if (v != null && v.getTag(TAG_ICON) instanceof NavIcon && v.getVisibility() == View.VISIBLE) v.setVisibility(View.INVISIBLE);
        }
    }

    /** Which of our buttons this view is, -1 for none. */
    static int kind(View v) {
        Object icon = v.getTag(TAG_ICON);
        return icon instanceof NavIcon ? ((NavIcon) icon).kind : -1;
    }

    /** Glyph, touch and TalkBack for one of our buttons. {@code holds}: holding it does something else. */
    static void wire(View v, int kind, boolean holds) {
        NavIcon icon = new NavIcon(kind, v.getResources().getDisplayMetrics().density);
        v.setTag(TAG_ICON, icon);
        Touch t = new Touch(kind, icon, holds);
        v.setOnTouchListener(t);
        v.setAccessibilityDelegate(t.talkBack);
        v.setContentDescription(kind == NavIcon.EMOJI ? "Emoji" : kind == NavIcon.GLOBE ? "Next language" : "Voice typing");
    }

    static void tint(View v) {
        NavIcon icon = (NavIcon) v.getTag(TAG_ICON);
        if (v.getForeground() != icon) v.setForeground(icon);
        int color = GlassLabels.labelColor(v.getContext());
        if (color == 0) color = GlassLabels.universalColor(Glass.dark(v.getContext()));
        icon.set(color, icon == Touch.down);
        Halo.icon(v, true);
    }

    private static View named(View v, String name) {
        if (name.equals(Glass.idName(v))) return v;
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View f = named(g.getChildAt(i), name);
            if (f != null) return f;
        }
        return null;
    }

    private static void tap(View v, int kind) {
        if (kind == NavIcon.EMOJI) GboardEvents.emoji(v.getContext());
        else if (kind == NavIcon.GLOBE) GboardEvents.nextLanguage(v.getContext());
        else GboardEvents.voice(v.getContext());
    }

    /** What Android's own button did; for the globe, what Gboard's does. */
    private static void hold(View v, int kind) {
        Context c = v.getContext();
        if (kind == NavIcon.EMOJI) {
            InputMethodService ims = GlassWindow.ims(c);
            if (ims != null) ims.requestHideSelf(0);
        } else if (kind != NavIcon.GLOBE || !GboardEvents.languages(c)) {
            InputMethodManager imm = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }
    }

    private static final class Touch implements View.OnTouchListener {
        static NavIcon down;                                 // the glyph under the finger
        private final int kind;
        private final NavIcon icon;
        private final boolean holds;
        private boolean pressed;
        private Runnable held;

        Touch(int kind, NavIcon icon, boolean holds) {
            this.kind = kind;
            this.icon = icon;
            this.holds = holds;
        }

        @Override public boolean onTouch(final View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    press(v, true);
                    if (!Haptics.fx(v.getContext(), "common.drag_into"))
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    pressed = true;
                    if (!holds) break;
                    held = () -> {
                        held = null;
                        pressed = false;
                        press(v, false);
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        hold(v, kind);
                    };
                    v.postDelayed(held, ViewConfiguration.getLongPressTimeout());
                    break;
                case MotionEvent.ACTION_UP: {
                    boolean fire = pressed && e.getX() >= 0 && e.getX() < v.getWidth() && e.getY() >= -v.getHeight() / 2f;
                    stop(v);
                    if (fire) tap(v, kind);
                    break;
                }
                case MotionEvent.ACTION_CANCEL:              // the system took it: the swipe up for home starts here
                    stop(v);
                    break;
                default:
            }
            return true;
        }

        private void stop(View v) {
            if (held != null) v.removeCallbacks(held);
            held = null;
            pressed = false;
            press(v, false);
        }

        private void press(View v, boolean on) {
            down = on ? icon : null;
            icon.press(on);
        }

        final View.AccessibilityDelegate talkBack = new View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View v, int action, Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_CLICK) { tap(v, kind); return true; }
                if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK && holds) { hold(v, kind); return true; }
                return super.performAccessibilityAction(v, action, args);
            }
        };
    }
}
