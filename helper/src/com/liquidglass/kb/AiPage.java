package com.liquidglass.kb;

import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.LinearLayout;

/** Rambler voice typing and AI Writing Tools, with what each one needs in plain words. */
final class AiPage {
    private AiPage() {}

    static void build(final SettingsRows r) {
        LinearLayout v = r.section(-1, "Voice typing",
                "Rambler is Gboard's next-gen dictation. It needs the speech pack for your language.");
        r.toggle(v, Prefs.RAMBLER, "Rambler voice typing",
                "Automatic punctuation and spoken edits such as \"make this more formal\"");
        r.toggle(v, Prefs.RAMBLER_PRO, "Rambler Pro",
                "Custom instructions, Rambler dictionary, stop on silence, a toolbar at the cursor");
        r.action(v, "Rambler settings", "Custom instructions and dictionary, in Gboard > Voice typing", x -> openGboardSettings(r));
        r.action(v, "Offline speech languages", "Download speech packs to dictate without internet", x -> openSpeechLanguages(r));

        LinearLayout a = r.section(-1, "AI Writing Tools",
                "Proofread, rewrite and change tone from the Writing Tools button. Selected text is processed by Google's AI.");
        r.toggle(a, Prefs.AI_TOOLS, "AI Writing Tools", null);
        r.toggle(a, Prefs.AI_ALL_LANGS, "Every language", "Don't limit Writing Tools to Google's supported languages");
        r.segmented(a, Prefs.AI_BACKEND, "Engine", new String[]{"On-device", "Google cloud"}, null);
        r.note(a, aiStatus(r));

        LinearLayout ap = r.section(-1, "Apply", null);
        r.restartRow(ap, "Rambler and AI changes take effect after a restart");
    }

    private static String aiStatus(SettingsRows r) {
        try {
            r.act.getPackageManager().getPackageInfo("com.google.android.aicore", 0);
            return "On-device needs Google AICore, which this phone has. The first use may download the model.";
        } catch (Throwable t) {
            return "On-device needs Google AICore, which this phone doesn't have. Choose Google cloud.";
        }
    }

    /**
     * Gboard's own settings screen. Its class is asked from Android first (the keyboard declares it), so a
     * Gboard version that renamed it still opens; the known name is the fallback. Never a dead tap: if
     * nothing opens, say where to go.
     */
    private static void openGboardSettings(SettingsRows r) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        try {
            android.view.inputmethod.InputMethodManager im = r.act.getSystemService(android.view.inputmethod.InputMethodManager.class);
            for (android.view.inputmethod.InputMethodInfo m : im.getInputMethodList())
                if (r.act.getPackageName().equals(m.getPackageName()) && m.getSettingsActivity() != null) names.add(m.getSettingsActivity());
        } catch (Throwable t) { L.d("keyboard settings lookup: " + t.getClass().getSimpleName()); }
        names.add("com.google.android.apps.inputmethod.latin.preference.SettingsActivity");
        for (String n : names) {
            try {
                r.act.startActivity(new Intent().setClassName(r.act.getPackageName(), n).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Throwable t) { L.d("keyboard settings " + n + ": " + t.getClass().getSimpleName()); }
        }
        android.widget.Toast.makeText(r.act, "Couldn't open it here. On the keyboard, open the toolbar menu > Settings > Voice typing",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private static void openSpeechLanguages(SettingsRows r) {
        Intent[] tries = {
                new Intent().setClassName("com.google.android.tts",
                        "com.google.android.apps.speech.tts.googletts.settings.asr.voiceime.ui.VoiceImeSettingsActivity"),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:com.google.android.tts")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts"))};
        for (Intent i : tries) {
            try { r.act.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Throwable ignored) {}
        }
    }
}
