package com.liquidglass.kb;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Words and signs that lie straight on the glass in Gboard's panels. Section titles, "Search", emoticons, the gear and the
 * page dots kept the theme colours made for Gboard's own solid panel; brown on dark glass could hardly be read. They take
 * the colour of the key labels, side matters a quieter tone of it.
 * This walk is the MagicOS look's; Universal has {@link GlassHeader#styleUniversalLabels} and takes the signs from here.
 */
final class PanelInk {
    private PanelInk() {}

    private static final int TAG_HERE = 0x6c6b009c;          // on a keyboard root that holds something of the kind: the colour it was given

    /** With every glass pass, and when the label colour changes. */
    static void sync(View root) {
        if (root.getTag(Glass.TAG_POPUP_ROOT) != null && root.getTag(FloatHost.TAG_HOST) == null) return;      // a key's popup
        int color = GlassLabels.labelColor(root.getContext());
        root.setTag(TAG_HERE, paint(root, color, false) ? color : null);
    }

    /** Before every frame: rows that have just scrolled in, a word Gboard has just set. Looks only at what is drawn anew. */
    static void follow(View root) {
        Object was = root.getTag(TAG_HERE);
        if (was == null) return;
        int color = GlassLabels.labelColor(root.getContext());
        if ((Integer) was == color) paint(root, color, true);
        else sync(root);
    }

    /** @return true if there was something of ours, or a list that may still bring some */
    private static boolean paint(View v, int color, boolean fresh) {
        if (v.getVisibility() != View.VISIBLE || fresh && !v.isDirty()) return false;
        String cls = v.getClass().getName();
        if (cls.endsWith("SoftKeyView") || GlassSkin.isCard(v) || v instanceof EditText || NoticeText.is(v)) return false;   // these have their own ways
        if (KeptFill.clashes(v, color)) {                                 // stands on a solid fill of its own
            GlassLabels.paintUniversal(v, 0);
            return false;
        }
        if (v instanceof TextView) {
            GlassLabels.paintUniversal(v, tagged(v, "emoji-inline-category") ? GlassLabels.quiet(v, color) : color);
            return true;
        }
        if (v instanceof ImageView) return sign(v, color);
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        boolean here = cls.endsWith("RecyclerView");
        for (int i = 0; i < g.getChildCount(); i++) here |= paint(g.getChildAt(i), color, fresh);
        return here;
    }

    /** Either look: the gear, the magnifying glass, a page dot (the open page's is the enabled one). @return false: none of them */
    static boolean sign(View v, int color) {
        if (tagged(v, "content-suggestion-primary-color")) GlassLabels.paintUniversal(v, GlassLabels.quiet(v, color));
        else if (tagged(v, "expression-search-entry-icon")) GlassLabels.paintUniversal(v, color);
        else if (tagged(v, "page-indicator")) GlassLabels.paintUniversal(v, color == 0 || v.isEnabled() ? color : color & 0x00ffffff | 0x60000000);
        else return false;
        return true;
    }

    private static boolean tagged(View v, String what) {
        return v.getTag() instanceof String && ((String) v.getTag()).contains(what);
    }
}
