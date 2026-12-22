package com.liquidglass.kb;

import android.view.View;

/**
 * Icon of the emoji / GIF / sticker / emoticon tab that is open. Gboard draws it in a dark "on accent"
 * colour, made for the solid accent pill the glass lens replaced: navy on dark glass. While selected it
 * takes the key labels' colour; every other tab keeps Gboard's own.
 */
final class TabIcon {
    private TabIcon() {}

    private static final int TAG_PAINTED = 0x6c6b0085;

    /** Cheap when nothing changed (checked before every frame). */
    static void sync(View tab) {
        boolean on = (tab.isSelected() || tab.isActivated()) && Prefs.b(tab.getContext(), Prefs.GLASS_ON);
        if (!on) {
            // only our own paint comes off: the key-label pass colours views in this bar through the same tag
            if (tab.getTag(TAG_PAINTED) == null) return;
            tab.setTag(TAG_PAINTED, null);
            GlassLabels.paintUniversal(tab, 0);
            return;
        }
        int color = GlassLabels.labelColor(tab.getContext());               // MagicOS: follows the backdrop
        if (color == 0) color = GlassLabels.universalColor(Glass.dark(tab.getContext()));
        tab.setTag(TAG_PAINTED, Boolean.TRUE);
        GlassLabels.paintUniversal(tab, color);
    }
}
