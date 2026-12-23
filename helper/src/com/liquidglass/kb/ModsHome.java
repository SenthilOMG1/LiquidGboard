package com.liquidglass.kb;

import android.widget.LinearLayout;

/**
 * The Mods home: one short, scannable list. Each section holds the main switches; longer detail
 * (glass options, haptics, Rambler and AI, hidden Gboard settings, editing shortcuts, about) is one tap away.
 */
final class ModsHome {
    private ModsHome() {}

    /** Returns the keyboard-status notice so the activity can refresh it on resume. */
    static KeyboardStatus build(SettingsRows r) {
        KeyboardStatus status = new KeyboardStatus(r);

        LinearLayout t = r.section(SettingsIcons.KEY, "Try it", "Type here to feel your changes.");
        r.tryIt(t);

        LinearLayout look = r.section(SettingsIcons.GLASS, "Glass look", "Makes Gboard's keys, bar and popups liquid glass.");
        r.toggle(look, Prefs.GLASS_ON, "Liquid glass keyboard", "Restarts the keyboard when switched");
        r.nav(look, "Glass options", "Transparency, blur, glass keys and popups, fine-tuning", r.goTo("glass"));

        r.toggle(look, Prefs.PURE, "Pure mode", "Just letters, space and return. Your Gboard settings come back when it is off");
        r.toggle(look, Prefs.PURE_WORDS, "Suggestions in Pure mode", "The bar above the keys appears only when there are words to pick. Off: it never does");

        LinearLayout feel = r.section(SettingsIcons.FEEL, "Feel", "Honor-style haptics for every key.");
        r.toggle(feel, Prefs.HAPTICS_ON, "Honor haptics",
                "Uses MagicOS's haptic engine. Needs Gboard's own vibration on");
        r.nav(feel, "Haptic options", "Strength, style, release click, per-key clicks", r.goTo("feel"));

        LinearLayout unlock = r.section(SettingsIcons.AI, "Unlocked in Gboard",
                "Gboard features Google hasn't switched on for you. Applied after a keyboard restart.");
        r.toggle(unlock, Prefs.RAMBLER, "Rambler voice typing", "Automatic punctuation and spoken edits");
        r.toggle(unlock, Prefs.AI_TOOLS, "AI Writing Tools", "Proofread, rewrite and change tone");
        r.nav(unlock, "Rambler and AI options", "Rambler Pro, every language, on-device or cloud", r.goTo("ai"));
        r.nav(unlock, "Hidden Gboard settings", "Grammar check, Smart Compose, autofill, split keyboard and more", r.goTo("hidden"));
        r.restartRow(unlock, "Apply the changes above now");

        LinearLayout typing = r.section(SettingsIcons.EDIT, "Typing and clipboard", null);
        r.toggle(typing, Prefs.SWIPE_DISMISS, "Swipe down to hide", "On the suggestion bar");
        r.toggle(typing, Prefs.HIDE_SPACE_LABEL, "Clean space bar", "Hides the language name");
        r.toggle(typing, Prefs.SMART_CLIP, "Smart clipboard chips", "Copied codes, numbers and links appear as a chip to paste");
        r.toggle(typing, Prefs.LONG_EDIT, "Long-press editing", "Hold A, C, X, V, Z or Y for select all, copy, cut, paste, undo, redo");
        r.nav(typing, "Editing shortcuts", "Choose the letters and their actions", r.goTo("longedit"));

        LinearLayout about = r.section(SettingsIcons.INFO, "About", null);
        r.nav(about, "LiquidGboard " + SettingsActivity.VERSION, "Updates, bug reports, log, licences and support", r.goTo("support"));
        return status;
    }
}
