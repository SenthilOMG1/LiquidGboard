package com.liquidglass.kb;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Long-press editing: on/off, where the bubble sits, and the letter -> action remap. */
final class LongEditPage {
    private LongEditPage() {}

    static void build(final SettingsRows r) {
        LinearLayout on = r.section(-1, "Long-press shortcuts",
                "Hold a letter: a glass shortcut appears next to its accents. Slide onto it and let go.");
        r.toggle(on, Prefs.LONG_EDIT, "Long-press shortcuts", "The shortcut bubble on mapped letters");
        final TextView[] pos = new TextView[1];
        pos[0] = r.valueRow(on, "Shortcut position", "Where it sits next to the accents",
                r.sp.getBoolean(Prefs.LONG_EDIT_FIRST, false) ? "First" : "Last", v -> {
                    boolean f = !r.sp.getBoolean(Prefs.LONG_EDIT_FIRST, false);
                    r.sp.edit().putBoolean(Prefs.LONG_EDIT_FIRST, f).apply();
                    pos[0].setText(f ? "First" : "Last");
                });

        final LinearLayout map = r.section(-1, "Letters", null);
        fill(r, map);

        LinearLayout more = r.section(-1, "Edit mappings", null);
        r.action(more, "Add a letter", "Map another letter to an action", v -> pickLetter(r, map));
        r.action(more, "Reset mappings", "A select all, C copy, X cut, V paste, Z undo, Y redo", v -> {
            r.sp.edit().putString(Prefs.LONG_EDIT_MAP, Shortcuts.DEFAULT_MAP).apply();
            fill(r, map);
        });
    }

    private static void fill(final SettingsRows r, final LinearLayout map) {
        map.removeAllViews();
        LinkedHashMap<Character, Integer> m = Shortcuts.map(r.act);
        if (m.isEmpty()) r.note(map, "No letters mapped. Add one below.");
        for (Map.Entry<Character, Integer> e : m.entrySet()) {
            final char ch = e.getKey();
            r.nav(map, "Hold " + Character.toUpperCase(ch), Shortcuts.NAMES[e.getValue()], v -> pickAction(r, map, ch));
        }
    }

    private static void save(SettingsRows r, LinearLayout map, LinkedHashMap<Character, Integer> m) {
        r.sp.edit().putString(Prefs.LONG_EDIT_MAP, Shortcuts.encode(m)).apply();
        fill(r, map);
    }

    private static void pickAction(final SettingsRows r, final LinearLayout map, final char ch) {
        final String[] items = new String[Shortcuts.NAMES.length];
        for (int i = 1; i < Shortcuts.NAMES.length; i++) items[i - 1] = Shortcuts.NAMES[i];
        items[items.length - 1] = "Remove " + Character.toUpperCase(ch);
        Integer cur = Shortcuts.map(r.act).get(ch);
        new AlertDialog.Builder(r.act)
                .setTitle(String.valueOf(Character.toUpperCase(ch)))
                .setSingleChoiceItems(items, cur != null ? cur - 1 : -1, (d, which) -> {
                    LinkedHashMap<Character, Integer> m = Shortcuts.map(r.act);
                    if (which == items.length - 1) m.remove(ch); else m.put(ch, which + 1);
                    save(r, map, m);
                    d.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void pickLetter(final SettingsRows r, final LinearLayout map) {
        LinkedHashMap<Character, Integer> m = Shortcuts.map(r.act);
        final ArrayList<String> free = new ArrayList<>();
        for (char ch = 'a'; ch <= 'z'; ch++) if (!m.containsKey(ch)) free.add(String.valueOf(Character.toUpperCase(ch)));
        if (free.isEmpty()) return;
        new AlertDialog.Builder(r.act)
                .setTitle("Letter")
                .setItems(free.toArray(new String[0]), (d, which) -> pickAction(r, map, Character.toLowerCase(free.get(which).charAt(0))))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
