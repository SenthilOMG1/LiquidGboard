package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;

/** All Liquid Glass settings. Stored in the keyboard's own process; the IME listens for changes. */
public final class Prefs {
    public static final String FILE = "liquid_glass";

    // Glass
    public static final String GLASS_ON = "glass_on";
    public static final String WINDOW_BLUR = "window_blur"; // real window-level blur behind the keyboard
    public static final String UNIVERSAL = "universal_preview"; // preview the non-Honor glass on MagicOS 11
    public static final String SWIPE_DISMISS = "swipe_dismiss"; // swipe down on the suggestion bar hides the keyboard
    public static final String REFRACTION = "refraction";   // 0..100 -> 0..1
    public static final String THICKNESS = "thickness";     // 0..100 -> 0..1
    public static final String DEPTH = "depth";             // 0..100 -> 0..1
    public static final String DISPERSION = "dispersion";   // 0..100 -> 0..1
    public static final String FROST = "frost";             // blur, 0..100
    public static final String TINT = "tint";               // body tint strength 0..100
    public static final String EDGE = "edge";               // edge light 0..100
    public static final String KEY_GLASS = "key_glass";     // glass on each key
    public static final String JELLY = "jelly";             // press squish 0..100
    public static final String POPUP_GLASS = "popup_glass";
    public static final String FOLLOW_SYSTEM = "follow_system"; // MagicOS transparency slider
    public static final String ADAPT_COLOR = "adapt_color";     // tint glass to the app behind
    public static final String CLEAR = "clear";                 // drawn glass: transparency 0..100, on any phone
    public static final String LIVE = "live_refraction";        // drawn glass bends the app itself (needs Shizuku or root)
    public static final String READABLE = "readable";           // drawn glass: shade behind the letters
    public static final String SMART_CLIP = "smart_clip";       // clipboard chips
    public static final String RAMBLER = "rambler";             // next-gen voice typing flags
    public static final String AI_TOOLS = "ai_tools";           // AI Writing Tools flags (AICore)
    public static final String AI_ALL_LANGS = "ai_all_langs";   // Writing Tools in every language
    public static final String AI_BACKEND = "ai_backend";       // 0 on-device (AICore), 1 Google cloud
    public static final String RAMBLER_PRO = "rambler_pro";     // Gboard's hidden Rambler settings/extras
    public static final String GRAMMAR = "hid_grammar";
    public static final String SMART_COMPOSE = "hid_smart_compose";
    public static final String AUTOFILL = "hid_autofill";
    public static final String BT_MIC = "hid_bt_mic";
    public static final String CLOSE_PROACTIVE = "hid_close_proactive";
    public static final String SPLIT = "hid_split";
    public static final String HIDE_SPACE_LABEL = "hide_space_label";   // no "English" on the space bar
    public static final String PURE = "pure_mode";              // the cleanest layout: letters, space, return
    public static final String PURE_WORDS = "pure_words";       // the old on/off switch; read only until PURE_BAR is set
    public static final String PURE_BAR = "pure_bar";           // suggestion bar in Pure mode: PureField.SMART / ALWAYS / NEVER
    public static final String PURE_LEARN = "pure_learn";       // Pure mode: remember the words messages start with (PureOpeners)
    public static final String LONG_EDIT = "long_edit";             // long-press A/C/X/V/Z/Y: editing shortcut bubble
    public static final String LONG_EDIT_FIRST = "long_edit_first"; // bubble before (left of) the accents
    public static final String LONG_EDIT_MAP = "long_edit_map";     // "a=1,c=4,..." letter -> Shortcuts action
    public static final String CLIP_HISTORY = "hid_clip_history";   // Gboard's hidden "Keep clipboard history for" setting

    // Haptics
    public static final String HAPTICS_ON = "haptics_on";
    public static final String STRENGTH = "strength";       // 0..100
    public static final String STYLE = "style";             // 0 crisp, 1 soft, 2 deep, 3 stock-honor
    public static final String HAPTIC_RELEASE = "haptic_release";
    public static final String HAPTIC_SPACE = "haptic_space";
    public static final String HAPTIC_DELETE = "haptic_delete";
    public static final String HAPTIC_ENTER = "haptic_enter";

    private Prefs() {}

    private static volatile boolean migrated;
    private static boolean handedOut;      // a preferences instance was given out before the move (locked start)
    private static long migrateFailedAt;

    /**
     * Device-protected storage: Gboard runs before the first unlock after a reboot (direct boot),
     * when normal (credential-encrypted) storage throws. Settings written by older versions are
     * moved over once, as soon as the user has unlocked.
     *
     * Android drops its cached preferences instance when a move happens, so anything handed out
     * before it (cached values, change listeners) belongs to a stale instance: all of it is rebound.
     */
    public static SharedPreferences get(Context c) {
        Context app = c.getApplicationContext();
        Context de = app.createDeviceProtectedStorageContext();
        if (!migrated) migrate(app, de);
        SharedPreferences sp = de.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        if (!migrated) handedOut = true;
        return sp;
    }

    private static synchronized void migrate(Context app, Context de) {
        if (migrated) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (migrateFailedAt != 0 && now - migrateFailedAt < 5000) return;   // a failed move: retried, spaced out
        try {
            android.os.UserManager um = (android.os.UserManager) app.getSystemService(Context.USER_SERVICE);
            if (um != null && !um.isUserUnlocked()) return;
            if (!de.moveSharedPreferencesFrom(app, FILE)) {                  // true also when nothing was there to move
                migrateFailedAt = now;
                return;
            }
            migrated = true;
            if (handedOut) rebind(de);
        } catch (Throwable t) {
            migrateFailedAt = now;
        }
    }

    /** After a move under a running keyboard: fresh values, and every listener on the new instance. */
    private static void rebind(Context de) {
        cache = new java.util.concurrent.ConcurrentHashMap<>();
        SharedPreferences fresh = de.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        listening = false;
        for (SharedPreferences.OnSharedPreferenceChangeListener l : external) {
            try { fresh.registerOnSharedPreferenceChangeListener(l); } catch (Throwable ignored) {}
        }
        for (SharedPreferences.OnSharedPreferenceChangeListener l : external) {
            try { l.onSharedPreferenceChanged(fresh, null); } catch (Throwable ignored) {}   // values may all differ
        }
    }

    /**
     * Read cache. Replaced whole on every change: a reader captures one map and stores into that map
     * only, so a value read before a change can never land in the map that is current after it.
     */
    private static volatile java.util.concurrent.ConcurrentHashMap<String, Object> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean listening;
    private static final java.util.concurrent.CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener> external =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Listen for changes on the right instance, also across the direct-boot move (use instead of registering on get()). */
    static void register(Context c, SharedPreferences.OnSharedPreferenceChangeListener l) {
        if (!external.contains(l)) external.add(l);
        get(c).registerOnSharedPreferenceChangeListener(l);
    }

    private static void listen(Context c) {
        if (listening) return;
        try {
            get(c).registerOnSharedPreferenceChangeListener(LISTENER);
            listening = true;      // only once it really worked: retried otherwise
        } catch (Throwable ignored) {}
    }

    private static final SharedPreferences.OnSharedPreferenceChangeListener LISTENER =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    cache = new java.util.concurrent.ConcurrentHashMap<>();
                }
            };

    public static int i(Context c, String k) {
        int r = rawInt(c, k);
        // system "remove animations": no swell / wobble. Applied on every read, never cached with the
        // value: it changes in Android's settings, not ours
        if (k.equals(JELLY) && reducedMotion(c)) r = 0;
        return r;
    }

    private static int rawInt(Context c, String k) {
        java.util.concurrent.ConcurrentHashMap<String, Object> m = cache;
        Object v = m.get(k);
        if (v instanceof Integer) return (Integer) v;
        listen(c);
        int r = get(c).getInt(k, defInt(k));
        m.put(k, r);
        return r;
    }

    public static String s(Context c, String k, String def) {
        java.util.concurrent.ConcurrentHashMap<String, Object> m = cache;
        Object v = m.get(k);
        if (v instanceof String) return (String) v;
        listen(c);
        String r = get(c).getString(k, def);
        if (r == null) r = def;
        m.put(k, r);
        return r;
    }

    public static boolean b(Context c, String k) {
        java.util.concurrent.ConcurrentHashMap<String, Object> m = cache;
        Object v = m.get(k);
        if (v instanceof Boolean) return (Boolean) v;
        listen(c);
        boolean r = get(c).getBoolean(k, defBool(k));
        m.put(k, r);
        return r;
    }

    private static volatile Boolean reduced;       // null: read again (changed, or never read)
    private static volatile boolean motionWatched;

    /** Settings > Accessibility > Remove animations (animator duration scale 0). Cached, kept current by an observer. */
    static boolean reducedMotion(Context c) {
        Boolean r = reduced;
        if (r != null) return r;
        watchMotion(c);
        try {
            r = android.provider.Settings.Global.getFloat(c.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Throwable t) {
            r = false;
        }
        if (motionWatched) reduced = r;            // cache only while the observer can clear it
        return r;
    }

    private static synchronized void watchMotion(Context c) {
        if (motionWatched) return;
        try {
            c.getApplicationContext().getContentResolver().registerContentObserver(
                    android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.ANIMATOR_DURATION_SCALE), false,
                    new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                        @Override public void onChange(boolean self) { reduced = null; }
                    });
            motionWatched = true;
        } catch (Throwable ignored) {}
    }

    static int defInt(String k) {
        switch (k) {
            case REFRACTION: return 30;   // Honor preset 0.3
            case THICKNESS: return 58;    // between small (0.54) and large (0.62) widget presets
            case DEPTH: return 53;
            case DISPERSION: return 15;
            case FROST: return 40;
            case TINT: return 45;
            case CLEAR: return 45;
            case EDGE: return 70;
            case JELLY: return 60;
            case STRENGTH: return 70;
            case STYLE: return 0;
            case AI_BACKEND: return 0;
            case PURE_BAR: return -1;     // never chosen: PureField.mode decides
            default: return 50;
        }
    }

    static boolean defBool(String k) {
        if (AI_ALL_LANGS.equals(k) || SPLIT.equals(k) || UNIVERSAL.equals(k) || HIDE_SPACE_LABEL.equals(k)
                || LONG_EDIT_FIRST.equals(k) || PURE.equals(k) || PURE_LEARN.equals(k)
                || LIVE.equals(k)) return false;
        return true;
    }
}
