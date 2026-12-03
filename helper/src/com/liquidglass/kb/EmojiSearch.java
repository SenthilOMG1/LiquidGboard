package com.liquidglass.kb;

import android.graphics.RectF;
import android.view.View;

/**
 * The emoji / GIF search box in the expression header (magnifier + "Search"). Gboard animates its
 * width (it grows and shrinks as the category row scrolls), but the glass was shaped once, at
 * whatever size it had then: a circle round the magnifier with the word sticking out. The glass
 * now follows the box's real size on every layout change.
 */
final class EmojiSearch {
    private EmojiSearch() {}

    private static final int TAG_FOLLOW = 0x6c6b0050;

    static boolean is(View v) {
        return ".expression-search-box".equals(v.getTag());
    }

    /** Glass the box now and keep it fitted from here on. */
    static void glass(View v, boolean dark) {
        shape(v, dark);
        if (v.getTag(TAG_FOLLOW) != null) return;
        v.setTag(TAG_FOLLOW, Boolean.TRUE);
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View b, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                if (r - l == or - ol && bt - t == ob - ot) return;           // moved, same size: the glass moves with it
                if (!HonorGlass.available() || !Prefs.b(b.getContext(), Prefs.GLASS_ON)) return;   // glass off since
                try { shape(b, Glass.dark(b.getContext())); } catch (Throwable e) { L.e("emoji search glass", e); }
            }
        });
    }

    private static void shape(View v, boolean dark) {
        if (v.getWidth() == 0 || v.getHeight() == 0) return;
        if (v.getBackground() != null) v.setBackground(null);
        float h = v.getHeight();
        RectF r = new RectF(0, h * 0.12f, v.getWidth(), h * 0.88f);
        HonorGlass.apply(v, HonorGlass.Kind.POPUP, r, r.height() / 2f, dark, 0, 0, -1);
    }
}
