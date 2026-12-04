package com.liquidglass.kb;

import android.view.View;

/**
 * The emoji / GIF search box in the expression header (magnifier + "Search"). It is glassed as a
 * header pill hugging its content, but Gboard grows it from a magnifier-only circle to the full
 * pill (and back) with no pass of ours in between: the glass stayed a circle round the magnifier
 * and the word sat outside it. The box and the views inside it now re-hug the glass whenever
 * they change size.
 */
final class EmojiSearch {
    private EmojiSearch() {}

    private static final int TAG_FOLLOW = 0x6c6b0050;

    static boolean is(View v) {
        return ".expression-search-box".equals(v.getTag());
    }

    static void follow(final View box) {
        if (box.getTag(TAG_FOLLOW) != null) return;
        box.setTag(TAG_FOLLOW, Boolean.TRUE);
        L.d("emoji search box: glass follows its size");
        // checked before every frame while it is on screen: the word fades in after the box widens
        // (no layout change then), and pillRect skips nearly invisible text
        box.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                try {
                    if (box.isShown() && HonorGlass.available() && Prefs.b(box.getContext(), Prefs.GLASS_ON))
                        Glass.rehugPill(box, Glass.dark(box.getContext()), box.getResources().getDisplayMetrics().density);
                } catch (Throwable e) {
                    L.e("emoji search glass", e);
                }
                return true;
            }
        });
    }
}
