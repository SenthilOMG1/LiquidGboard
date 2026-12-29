package com.liquidglass.kb;

import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;

/** Glass options: what is glass, how it follows the system, and the material sliders. */
final class GlassPage {
    private GlassPage() {}

    private static final String[] GLASS_SLIDERS = {Prefs.REFRACTION, Prefs.THICKNESS, Prefs.DEPTH, Prefs.DISPERSION,
            Prefs.FROST, Prefs.TINT, Prefs.CLEAR, Prefs.EDGE, Prefs.JELLY};

    static void build(final SettingsRows r) {
        LinearLayout t = r.section(-1, "Try it", null);
        r.tryIt(t);

        boolean honor = HonorGlass.available();
        LinearLayout g = r.section(-1, "Where glass appears", null);
        r.toggle(g, Prefs.GLASS_ON, "Liquid glass keyboard", "Keys, bar and popups become glass. Restarts the keyboard");
        r.toggle(g, Prefs.KEY_GLASS, "Glass keys", "Every key is its own lens");
        r.toggle(g, Prefs.POPUP_GLASS, "Glass popups", "Key previews and accent pickers");
        r.toggle(g, Prefs.WINDOW_BLUR, "Window blur", "A real blur behind the whole keyboard, shaped to the glass");
        if (honor || Prefs.b(r.act, Prefs.UNIVERSAL)) {
            r.toggle(g, Prefs.UNIVERSAL, "Preview universal glass",
                    "How LiquidGboard looks on phones without MagicOS 11. Restarts the keyboard");
        }

        if (honor) {
            LinearLayout s = r.section(-1, "Follow the system", null);
            r.toggle(s, Prefs.FOLLOW_SYSTEM, "Follow system transparency",
                    "Uses Settings > Display > Transparency. Now: " + SystemGlass.describe(r.act));
            r.toggle(s, Prefs.ADAPT_COLOR, "Adaptive key labels", "Black letters over bright apps, white over dark ones");
        }

        if (!honor) {
            if (Universal.shaders()) {
                LinearLayout b = r.section(-1, "Real refraction", null);
                r.toggle(b, Prefs.LIVE, "Bend the app behind the keys", "Needs Shizuku. While the keyboard is open it looks at the app under it. The picture never leaves the phone and is never saved");
                TextView state = r.live(b, LiveLink.state(r.act));
                LiveLink.listen(() -> state.setText(LiveLink.state(r.act)));
                state.setOnClickListener(v -> { if (Prefs.b(r.act, Prefs.LIVE)) LiveLink.turn(r.act, true); });     // Shizuku's question once more
            }
            LinearLayout l = r.section(-1, "Letters", null);
            r.toggle(l, Prefs.READABLE, "Keep letters readable", "Keys never get clearer than white letters can take");
        }

        LinearLayout m = r.section(-1, "Fine-tune", "Changes apply when you let go of a slider.");
        final ArrayList<SeekBar> bars = new ArrayList<>();
        if (honor || Universal.shaders()) {
            bars.add(r.slider(m, Prefs.REFRACTION, "Refraction", honor ? "How strongly the keys bend what's behind them"
                    : "How strongly the keys bend the glass behind them"));
        }
        bars.add(r.slider(m, Prefs.THICKNESS, "Thickness", null));
        bars.add(r.slider(m, Prefs.DEPTH, "Depth", null));
        if (honor) bars.add(r.slider(m, Prefs.DISPERSION, "Dispersion", "Rainbow fringe at the edges"));
        bars.add(r.slider(m, Prefs.FROST, "Frost", honor ? "Blur of the app behind" : "Blur and milkiness of the glass behind the keys"));
        if (honor) bars.add(r.slider(m, Prefs.TINT, "Tint", "Darkens or whitens the glass so letters stay readable"));
        else bars.add(r.slider(m, Prefs.CLEAR, "Transparency", "How much of the app shows through the keys and background"));
        bars.add(r.slider(m, Prefs.EDGE, "Edge light", null));
        bars.add(r.slider(m, Prefs.JELLY, "Press squish", "How much a key gives when you press it"));
        r.action(m, "Reset to defaults", null, v -> {
            SharedPreferences.Editor ed = r.sp.edit();
            for (String k : GLASS_SLIDERS) ed.remove(k);
            ed.apply();
            for (SeekBar sb : bars) sb.setProgress(Prefs.defInt((String) sb.getTag()));
            android.widget.Toast.makeText(r.act, "Glass reset", android.widget.Toast.LENGTH_SHORT).show();
        });
    }
}
