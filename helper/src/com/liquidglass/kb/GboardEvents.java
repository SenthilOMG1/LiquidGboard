package com.liquidglass.kb;

import android.content.Context;
import android.inputmethodservice.InputMethodService;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Sends Gboard one of its own key events (open the emoji panel, start voice typing, next language), exactly as one of
 * its keys would. The names are scrambled in every Gboard build, so both halves are found by shape:
 * the keyboard service's public method taking a single event, and the event class's own factory
 * (int code, Object data) that returns an event.
 */
final class GboardEvents {
    private GboardEvents() {}

    /** Gboard's own key codes (its layout files name them; the same in 18.4, 18.6 and 18.8). */
    private static final int OPEN_EXTENSION = -10058, VOICE = -10042, RAMBLER = -10217, RAMBLER_DOWN = -10224, RAMBLER_UP = -10225,
            NEXT_LANGUAGE = -10011, KEYBOARD_PICKER = -10022;
    private static final String EMOJI = "com.google.android.apps.inputmethod.libs.expression.extension.IEmojiOrGifExtension";

    private static Method dispatch, make;
    private static boolean failed;

    static boolean emoji(Context c) { return send(c, OPEN_EXTENSION, EMOJI); }

    /** Standard voice typing. The buttons go through {@link VoiceStart}, which picks between the two. */
    static boolean voice(Context c) { return send(c, VOICE, ""); }

    /**
     * What a tap on Gboard's own Rambler key sends: finger down, finger up, click. Its newer mode (the one our flags
     * switch on) only listens to the first two and ignores the click, the older one only to the click.
     */
    static boolean rambler(Context c) {
        return send(c, RAMBLER_DOWN, null) && send(c, RAMBLER_UP, null) && send(c, RAMBLER, null);
    }

    /** What Gboard's globe key does when it is pressed, and when it is held. */
    static boolean nextLanguage(Context c) { return send(c, NEXT_LANGUAGE, "globe"); }

    static boolean languages(Context c) { return send(c, KEYBOARD_PICKER, "globe"); }

    /** The service can take our events: checked before a button that depends on it is shown. */
    static boolean available(Context c) {
        InputMethodService ims = GlassWindow.ims(c);
        return ims != null && find(ims);
    }

    private static boolean send(Context c, int code, Object data) {
        InputMethodService ims = GlassWindow.ims(c);
        if (ims == null || !find(ims)) return false;
        try {
            dispatch.invoke(ims, make.invoke(null, code, data));
            return true;
        } catch (Throwable t) {
            L.e("gboard event " + code, t);
            return false;
        }
    }

    private static boolean find(InputMethodService ims) {
        if (dispatch != null) return true;
        if (failed) return false;
        try {
            for (Class<?> k = ims.getClass(); k != null && k != InputMethodService.class; k = k.getSuperclass()) {
                for (Method m : k.getDeclaredMethods()) {
                    if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())
                            || m.getReturnType() != void.class || m.getParameterCount() != 1) continue;
                    Method f = factory(m.getParameterTypes()[0]);
                    if (f == null) continue;
                    m.setAccessible(true);
                    f.setAccessible(true);
                    make = f;
                    dispatch = m;
                    return true;
                }
            }
        } catch (Throwable t) {
            L.e("gboard events", t);
        }
        failed = true;
        L.d("gboard events: dispatcher not found");
        return false;
    }

    private static Method factory(Class<?> event) {
        if (event.isPrimitive() || event.isInterface() || event.getName().startsWith("android.")
                || event.getName().startsWith("java.")) return null;
        for (Method f : event.getDeclaredMethods()) {
            Class<?>[] p = f.getParameterTypes();
            if (Modifier.isStatic(f.getModifiers()) && f.getReturnType() == event
                    && p.length == 2 && p[0] == int.class && p[1] == Object.class) return f;
        }
        return null;
    }
}
