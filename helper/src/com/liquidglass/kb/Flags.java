package com.liquidglass.kb;

import android.app.Application;
import android.content.Context;

import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LiquidGboard's own Gboard feature flags (stock Gboard build).
 *
 * Hooked into Gboard's flag getter (odx.g(): name = odx.a, value = the computed flag value), so a
 * forced flag behaves exactly as if Google had rolled it out to this device:
 *  - Rambler: Gboard's next-gen voice typing (on-device dictation with auto punctuation).
 *  - AI Writing Tools: proofread / rewrite / tone, run on-device through Google AICore.
 * Both can be switched off in LiquidGboard settings. Must be fast and must never throw: this runs
 * for every flag read in the keyboard.
 */
public final class Flags {
    private Flags() {}

    private static final int RAMBLER = 1, AI = 2, RAMBLER_PRO = 3, AGENTIC = 4;
    /** Hidden Gboard features: flag -> the pref that switches it. */
    private static final HashMap<String, String> HIDDEN = new HashMap<>();
    private static final HashMap<String, Object[]> TABLE = new HashMap<>();

    private static void put(int group, Object value, String... names) {
        for (String n : names) TABLE.put(n, new Object[]{group, value});
    }

    static {
        // Rambler (next-gen voice typing)
        put(RAMBLER, Boolean.TRUE, "enable_nga", "enable_advanced_features_in_consolidated_sd_stack",
                "enable_dictation_feature_split_install", "handle_fallback_inside_sd_stack",
                "immediately_end_dictation_on_keyboard_hidden", "enable_soda_longform_experiment");
        // AI Writing Tools (on-device via AICore)
        put(AI, Boolean.TRUE, "enable_writing_tools_v2", "enable_writing_tools_v2_on_toolbar", "enable_writing_tools_suggest_style",
                "writing_tools_v2", "writing_tools_v2_enable_suggested_instructions",
                "writing_tools_v2_enable_suggested_instructions_in_draft_response",
                "writing_tools_v2_display_instruction_suggestions_in_zero_state", "writing_tools_v2_allow_empty_user_instruction",
                "writing_tools_v2_show_predefined_prompts", "enable_writing_tools_my_style", "enable_writing_tools_my_style_plus",
                "config_proofread", "writing_tools", "enable_writing_tools_cooperative_mode", "writing_helper_on_selected_text",
                "writing_helper_enable_text_stylization_internal", "writing_helper", "enable_writing_tools_for_minors",
                "enable_nga_lab_modeless_smartedit", "enable_writing_tools_voice_commands",
                "writing_tools_enable_hybrid", "enable_on_device_proofread");
        put(AI, 2L, "writing_tools_v2_backend_type");            // 2 = private inference on AICore
        // Rambler activation: without these Gboard lists Rambler as locked
        put(RAMBLER, 2L, "ad_activation_type");
        put(RAMBLER, Boolean.TRUE, "show_rambler_dict_settings");
        put(AGENTIC, Boolean.TRUE, "enable_agentic_dictation", "config_agentic_dictation", "enable_jetson_in_toolbar",
                "filter_rambler_contributed_input_view_session", "enable_rambler_toolbar_at_cursor_position",
                "enable_rambler_al_toolbar", "enable_rambler_al_toolbar_overflow_menu", "enable_hide_rambler_al_idling_state",
                "enable_rambler_al_show_hide_new_animation", "enable_rambler_al_teleporting_animation",
                "rambler_motion_with_gradient_color", "agentic_dictation_spot_light2", "agentic_dictation_new_gi_motion",
                "enable_jetson_s3_quota_experiment_override", "agentic_dictation_disable_pre_session_quota_check",
                "enable_pcm_audio_caching_for_offline_fallback", "agentic_dictation_enable_seamless_fallback",
                "agentic_dictation_enable_proactive_parallel_asr");
        // Rambler Pro: Gboard's own (hidden) Rambler settings and extras
        put(RAMBLER_PRO, Boolean.TRUE, "agentic_dictation_enable_custom_instruction",
                "show_personal_dict_biasing_settings_toggle", "show_clear_all_corrected_words_settings",
                "enable_audio_silence_callback", "enable_rambler_motion_dots");
        // hidden Gboard features, each with its own switch
        HIDDEN.put("enable_grammar_checker", Prefs.GRAMMAR);
        HIDDEN.put("enable_grammar_checker_on_webview", Prefs.GRAMMAR);
        HIDDEN.put("enable_inline_suggestions_on_client_side", Prefs.SMART_COMPOSE);
        HIDDEN.put("enable_inline_suggestions_on_decoder_side", Prefs.SMART_COMPOSE);
        HIDDEN.put("enable_autofill_ime_integration", Prefs.AUTOFILL);
        HIDDEN.put("enable_use_bluetooth_setting", Prefs.BT_MIC);
        HIDDEN.put("enable_close_proactive_suggestions_access_point", Prefs.CLOSE_PROACTIVE);
        HIDDEN.put("enable_split_keyboard_on_tablet_large", Prefs.SPLIT);
        HIDDEN.put("enable_extended_clipboard_history", Prefs.CLIP_HISTORY);
        put(AI, "v3", "nga_lab_modeless_smartedit_regex_version");
    }

    private static volatile Context ctx;

    /** odx.g() hook: the flag named {@code name} computed {@code value}; return what Gboard should see. */
    public static Object value(String name, Object value) {
        try {
            if (name == null) return value;
            if ("writing_helper_supported_language_tags".equals(name) || "llm_pc_supported_language_tags".equals(name)) {
                Context c0 = context();
                return c0 != null && value instanceof String && Prefs.b(c0, Prefs.AI_TOOLS) && Prefs.b(c0, Prefs.AI_ALL_LANGS) ? "*" : value;
            }
            // Theme menu removed. Gboard must not list its button at all: it lays the toolbar menu out six to a
            // page, so hiding the finished tile left an empty cell on whichever page it was
            if ("config_theme_access_point".equals(name)) return value instanceof Boolean ? Boolean.FALSE : value;
            String hp = HIDDEN.get(name);
            if (hp != null) {
                Context ch = context();
                return value instanceof Boolean && ch != null && Prefs.b(ch, hp) ? Boolean.TRUE : value;
            }
            Object[] o = TABLE.get(name);
            if (o == null) return value;
            Object forced = o[1];
            if (value != null && forced.getClass() != value.getClass()) return value; // type must match the flag
            if (forced instanceof String && value instanceof String && !((String) value).isEmpty()) return value;
            Context c = context();
            if (c == null) { noContext(); return value; }   // too early to read the user's choices: Gboard's own value
            int group = (Integer) o[0];
            if (group == RAMBLER && !Prefs.b(c, Prefs.RAMBLER)) return value;
            if (group == RAMBLER_PRO && !(Prefs.b(c, Prefs.RAMBLER) && Prefs.b(c, Prefs.RAMBLER_PRO))) return value;
            // Gboard itself honours the Rambler / Standard choice (pref enable_jetson); these flags only make
            // Rambler selectable. Never gate them on that pref: it starts false, which would lock Rambler forever.
            if (group == AGENTIC && !Prefs.b(c, Prefs.RAMBLER)) return value;
            if (group == AI && !Prefs.b(c, Prefs.AI_TOOLS)) return value;
            if (group == AI && Prefs.i(c, Prefs.AI_BACKEND) == 1) {
                // Google cloud backend: no on-device inference
                if ("writing_tools_v2_backend_type".equals(name)) return 1L;
                if ("writing_tools_enable_hybrid".equals(name) || "enable_on_device_proofread".equals(name)) return Boolean.FALSE;
            }
            return forced;
        } catch (Throwable t) {
            return value;
        }
    }

    private static final ConcurrentHashMap<String, Long> REQUESTED = new ConcurrentHashMap<>();

    /**
     * Language-pack download hook (sqk.c): with Rambler forced on, Gboard can re-request the same
     * speech pack in a loop; let each (language, request) through once per process.
     */
    /**
     * Gboard's Google-signature check (patched): true only for the running keyboard's own package
     * (re-signed, so the real check would fail); every other package, Gboard's stock name included,
     * gets the real certificate check. (The stock name was trusted by name until audit #66: side by
     * side, any app installed under that name passed. Stock Gboard's only callers are its self-check,
     * with getPackageName(), and the debug bridge's allowlist, which doesn't hold the stock name.)
     */
    public static boolean trusted(android.content.Context c, String pkg) {
        try {
            return pkg != null && c != null && pkg.equals(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean skipDownload(String lang, Object req) {
        try {
            if (lang == null) return false;
            // dedupe only a request still in flight (30 s): a failed download can be retried
            long now = android.os.SystemClock.uptimeMillis();
            String key = lang + '|' + req;
            final boolean[] dup = {false};
            REQUESTED.compute(key, (kk, prev) -> {           // atomic: two threads can't both pass
                if (prev != null && now - prev < 30_000) { dup[0] = true; return prev; }
                return now;
            });
            if (REQUESTED.size() > 64) REQUESTED.clear();
            return dup[0];
        } catch (Throwable t) {
            return false;
        }
    }

    /** From the keyboard service's onCreate (DarkMode.force): an application context, no reflection needed. */
    static void init(Context c) {
        if (ctx == null && c != null) {
            Context app = c.getApplicationContext();
            ctx = app != null ? app : c;
            gotContext();
        }
    }

    private static volatile java.lang.reflect.Method currentApp;
    private static volatile boolean noReflection;
    private static volatile int earlyReads;

    /** Counted, not logged: logging here would load the whole helper during Gboard's own startup. */
    private static void noContext() {
        earlyReads++;
    }

    private static void gotContext() {
        int n = earlyReads;
        if (n > 0) { earlyReads = 0; L.d("flags: " + n + " read(s) before the app context kept Gboard's own values"); }
    }

    static Context context() {
        Context c = ctx;
        if (c != null || noReflection) return c;
        try {
            java.lang.reflect.Method m = currentApp;
            if (m == null) currentApp = m = Class.forName("android.app.ActivityThread").getMethod("currentApplication");
            Application a = (Application) m.invoke(null);
            if (a != null) ctx = a;
            return a;
        } catch (Throwable t) {
            noReflection = true;           // hidden API gone / blocked: don't retry on every flag read (init() still can)
            return null;
        }
    }
}
