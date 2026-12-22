package com.liquidglass.kb;

import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Haptic options: engine switch, strength, style, which keys click, and test pads. */
final class FeelPage {
    private FeelPage() {}

    static void build(final SettingsRows r) {
        LinearLayout t = r.section(-1, "Try it", null);
        r.tryIt(t);

        LinearLayout h = r.section(-1, "Honor haptics", "Strength also follows Settings > Sounds and vibration.");
        r.toggle(h, Prefs.HAPTICS_ON, "Honor haptics", "MagicOS's haptic engine. Needs Gboard's own vibration on");
        r.slider(h, Prefs.STRENGTH, "Strength", null);
        r.segmented(h, Prefs.STYLE, "Style", new String[]{"Honor", "Crisp", "Soft", "Deep", "Light"}, idx -> {
            Haptics.preview(r.act, "key");
            r.page.postDelayed(() -> Haptics.preview(r.act, "out"), 110);
        });

        LinearLayout c = r.section(-1, "Which keys click", null);
        r.toggle(c, Prefs.HAPTIC_RELEASE, "Release click", "A lighter click when your finger lifts");
        r.toggle(c, Prefs.HAPTIC_SPACE, "Space bar", null);
        r.toggle(c, Prefs.HAPTIC_DELETE, "Delete", null);
        r.toggle(c, Prefs.HAPTIC_ENTER, "Enter", null);

        LinearLayout x = r.section(-1, "Test", "Press and lift: the same two-stage click as the keyboard.");
        String[] names = {"Key", "Space", "Delete", "Enter"};
        final String[] which = {"key", "space", "delete", "enter"};
        TextView[] pads = r.buttonRow(x, "Test pads", names);
        for (int i = 0; i < pads.length; i++) {
            final String w = which[i];
            final boolean[] touched = {false};   // a finger played it already: its click must not play it again
            pads[i].setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) { touched[0] = true; Haptics.preview(r.act, w); }
                else if (ev.getActionMasked() == MotionEvent.ACTION_UP && Prefs.b(r.act, Prefs.HAPTIC_RELEASE))
                    Haptics.preview(r.act, "out");
                // no click will follow a cancel or a lift outside the pad: don't swallow the next real one
                if (ev.getActionMasked() == MotionEvent.ACTION_CANCEL || (ev.getActionMasked() == MotionEvent.ACTION_UP
                        && (ev.getX() < 0 || ev.getY() < 0 || ev.getX() > v.getWidth() || ev.getY() > v.getHeight()))) touched[0] = false;
                return false;
            });
            // TalkBack double-tap / keyboard Enter: a click without touches. Same press + lift sequence
            pads[i].setOnClickListener(v -> {
                if (touched[0]) { touched[0] = false; return; }
                Haptics.preview(r.act, w);
                if (Prefs.b(r.act, Prefs.HAPTIC_RELEASE)) v.postDelayed(() -> Haptics.preview(r.act, "out"), 110);
            });
        }
    }
}
