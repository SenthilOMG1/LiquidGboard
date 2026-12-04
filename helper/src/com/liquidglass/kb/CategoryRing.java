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
        Object pt = ((View) v.getParent()).getTag();
        return pt instanceof String && ((String) pt).startsWith(".expression-category-item");
    }
}
