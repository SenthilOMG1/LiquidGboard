package com.liquidglass.kb;

import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Universal look: an expression tab without Gboard's solid box (it sat on the glass as a dark patch) and with
 * a readable icon while selected. The selection itself is {@link TabLens} in the {@link TabBar} capsule.
 */
final class UniversalTab {
    private static final int TAG_LISTENER = 0x6c6b005c;

    private final View tab;
    private Drawable stock;      // Gboard's own box, back when glass goes off

    private UniversalTab(View tab) {
        this.tab = tab;
    }

    static void attach(View tab) {
        // ABC and backspace share the bar and Gboard's tab tag, but they are keys with their own cap and label colour
        if (tab.getClass().getName().endsWith("SoftKeyView")) return;
        FrameWatch.install(tab, TAG_LISTENER, "universal tab", new UniversalTab(tab)::sync);
    }

    private void sync() {
        TabIcon.sync(tab);
        if (HonorGlass.available() || !tab.isShown()) return;
        Drawable own = tab.getBackground();
        if (Prefs.b(tab.getContext(), Prefs.GLASS_ON)) {
            if (own == null) return;
            stock = own;
            tab.setBackground(null);
        } else if (own == null && stock != null) tab.setBackground(stock);
    }
}
