package com.liquidglass.kb;

import android.widget.LinearLayout;

/** Gboard's own hidden settings, each with its own switch (see Flags.HIDDEN). */
final class HiddenPage {
    private HiddenPage() {}

    static void build(SettingsRows r) {
        LinearLayout h = r.section(-1, "Hidden Gboard settings",
                "Features already inside Gboard that Google keeps off for most people. They apply after a restart.");
        r.toggle(h, Prefs.GRAMMAR, "Grammar check", "Underlines grammar mistakes as you type, with suggestions");
        r.toggle(h, Prefs.SMART_COMPOSE, "Smart Compose", "Inline word and phrase predictions; swipe or tap space to accept");
        r.toggle(h, Prefs.AUTOFILL, "Inline autofill", "Passwords, addresses and cards as suggestion chips");
        r.toggle(h, Prefs.BT_MIC, "Bluetooth microphone", "Adds Voice typing > Use Bluetooth microphone");
        r.toggle(h, Prefs.CLOSE_PROACTIVE, "Close proactive suggestions", "A close button on the proactive suggestions bar");
        r.toggle(h, Prefs.SPLIT, "Split keyboard", "Gboard's split layout, for large screens and landscape");
        r.toggle(h, Prefs.CLIP_HISTORY, "Longer clipboard history", "Unlocks Gboard's \"Keep clipboard history for\" setting");
        LinearLayout a = r.section(-1, "Apply", null);
        r.restartRow(a, "These apply after the keyboard restarts");
    }
}
