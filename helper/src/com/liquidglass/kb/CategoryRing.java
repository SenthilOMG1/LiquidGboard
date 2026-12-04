package com.liquidglass.kb;

import android.view.View;

/**
 * Gboard's own "selected" ring on an emoji category: a bare View inside each category item
 * (tag ".expression-category-item-cn", next to the icon), shown only on the selected one. It was
 * found by resource id, but current Gboard ships obfuscated resource names, so the id never
 * matched: the ring stayed on screen as a border round the selected category. Found by structure
 * instead; the liquid slider's glow replaces it.
 */
final class CategoryRing {
    private CategoryRing() {}

    static boolean is(View v) {
        if (v.getClass() != View.class || !(v.getParent() instanceof View)) return false;
        return isItem((View) v.getParent());
    }

    static boolean isItem(View v) {
        Object tag = v.getTag();
        return tag instanceof String && ((String) tag).startsWith(".expression-category-item");
    }
}
