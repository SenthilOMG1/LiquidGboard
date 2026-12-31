package com.liquidglass.kb;

import android.view.View;

/**
 * Icons of the emoji / GIF / sticker / emoticon tabs. Gboard colours them for its own solid bar: the open one in a dark
 * "on accent" colour (navy on dark glass), the others in a brown or grey of the theme that hardly showed. The open
 * tab takes the key labels' colour, the others a quieter tone of it.
 */
final class TabIcon {
    private TabIcon() {}

    private static final int TAG_PAINTED = 0x6c6b0085;

    /** Cheap when nothing changed (checked before every frame). */
    static void sync(View tab) {
        if (!Prefs.b(tab.getContext(), Prefs.GLASS_ON) || key(tab)) {
            // only our own paint comes off: the key-label pass colours views in this bar through the same tag
            if (tab.getTag(TAG_PAINTED) == null) return;
            tab.setTag(TAG_PAINTED, null);
            GlassLabels.paintUniversal(tab, 0);
            return;
        }
        int color = GlassLabels.labelColor(tab.getContext());               // MagicOS: follows the backdrop
        if (color == 0) color = GlassLabels.universalColor(Glass.dark(tab.getContext()));
        if (!tab.isSelected() && !tab.isActivated()) color = GlassLabels.quiet(tab, color);
        tab.setTag(TAG_PAINTED, Boolean.TRUE);
        GlassLabels.paintUniversal(tab, color);
    }

    /** ABC and backspace carry the tabs' tag too, but they are keys and coloured as such. */
    private static boolean key(View v) {
        if (v.getClass().getName().endsWith("SoftKeyView")) return true;
        return v.getParent() instanceof View && ((View) v.getParent()).getClass().getName().endsWith("SoftKeyView");
    }
}
