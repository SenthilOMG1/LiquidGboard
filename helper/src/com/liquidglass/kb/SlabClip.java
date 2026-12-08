package com.liquidglass.kb;

import android.graphics.Outline;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * The keyboard's content stops at the glass slab's rounded top corners. Scrolling rows (emoji
 * categories, toolbar) used to slide straight through the curve and stick out past the glass
 * over the app behind.
 *
 * The keyboard root is clipped to the slab's outline: a rounded rect whose bottom runs past the
 * screen when the keyboard is docked (the display's own corners cut it there), so only the top
 * corners round. The root is the IME window's full height, but nothing of ours draws above the
 * slab inside it (popups, shade and shortcut bubble live in other windows / the decor view).
 */
final class SlabClip extends ViewOutlineProvider {
    private static final int TAG = 0x6c6b0060;

    private final Rect slab = new Rect();
    private float radius;
    private ViewOutlineProvider origProvider;
    private boolean origClip;

    private SlabClip() {}

    /** Style pass: clip {@code root} to {@code slab} (root coordinates) with {@code radius} corners. */
    static void update(View root, Rect slab, float radius, boolean docked) {
        if (root == null) return;
        if (slab == null || slab.isEmpty()) { off(root); return; }
        Object t = root.getTag(TAG);
        SlabClip clip = t instanceof SlabClip ? (SlabClip) t : null;
        if (clip == null) {
            if (root.getOutlineProvider() != ViewOutlineProvider.BACKGROUND && root.getClipToOutline()) return;   // Gboard's own clip: leave it
            clip = new SlabClip();
            clip.origProvider = root.getOutlineProvider();
            clip.origClip = root.getClipToOutline();
            root.setTag(TAG, clip);
        }
        int bottom = docked ? slab.bottom + Math.round(radius) + 600 : slab.bottom;
        if (root.getOutlineProvider() == clip && clip.radius == radius && clip.slab.left == slab.left
                && clip.slab.top == slab.top && clip.slab.right == slab.right && clip.slab.bottom == bottom) return;
        clip.slab.set(slab.left, slab.top, slab.right, bottom);
        clip.radius = radius;
        if (root.getOutlineProvider() != clip) root.setOutlineProvider(clip);
        else root.invalidateOutline();
        root.setClipToOutline(true);
    }

    /** Glass off / no slab: Gboard's own (unclipped) keyboard back. */
    static void off(View root) {
        if (root == null || !(root.getTag(TAG) instanceof SlabClip)) return;
        SlabClip clip = (SlabClip) root.getTag(TAG);
        if (root.getOutlineProvider() == clip) {
            root.setClipToOutline(clip.origClip);
            root.setOutlineProvider(clip.origProvider);
        }
        root.setTag(TAG, null);
    }

    @Override public void getOutline(View view, Outline outline) {
        outline.setRoundRect(slab, radius);
        outline.setAlpha(0f);   // a clip, not a shadow caster
    }
}
