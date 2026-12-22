package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Gboard's notices above the keys ("Bangla is now installed..."): their dark text and icons were made for
 * the light card the glass replaced, dark purple on dark glass. They take the key labels' colour.
 */
final class NoticeText {
    private NoticeText() {}

    static boolean is(View v) {
        String cls = v.getClass().getName();
        return cls.endsWith("NoticeHolderView") || cls.endsWith("AdditionalPaddingFrameLayout");   // the second: banners above the toolbar
    }

    private static java.lang.ref.WeakReference<View> last;

    /** The label colour flipped with the app behind: a notice still showing follows. */
    static void recolor() {
        View v = last != null ? last.get() : null;
        if (v != null && v.isShown()) sync(v);
    }

    static void sync(View notice) {
        last = new java.lang.ref.WeakReference<>(notice);
        int color = GlassLabels.labelColor(notice.getContext());            // MagicOS: follows the backdrop
        paint(notice, color != 0 ? color : GlassLabels.universalColor(Glass.dark(notice.getContext())));
    }

    private static void paint(View v, int color) {
        String cls = v.getClass().getName();
        if (cls.endsWith("SoftKeyView") || cls.contains("AccessPoint")) return;      // keys colour themselves
        if (KeptFill.clashes(v, color)) {                                    // a part that kept its own solid fill
            GlassLabels.paintUniversal(v, 0);
        } else if (v instanceof TextView || v instanceof ImageView) {
            GlassLabels.paintUniversal(v, color);
            if (v instanceof TextView && ((TextView) v).getLinkTextColors().getDefaultColor() != color) ((TextView) v).setLinkTextColor(color);   // "here": still underlined
        } else if (v instanceof ViewGroup && !GlassSkin.isCard(v)) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) paint(g.getChildAt(i), color);
        }
    }
}
