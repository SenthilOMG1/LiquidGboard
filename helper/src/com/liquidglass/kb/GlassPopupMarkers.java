package com.liquidglass.kb;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

final class GlassPopupMarkers {
    private static final int TAG_MARKER = 0x6c6b005a;

    private final Drawable original;
    private final GlassCaps.KeyDrawable lens;

    private GlassPopupMarkers(Drawable original, GlassCaps.KeyDrawable lens) {
        this.original = original;
        this.lens = lens;
    }

    static boolean canBeMarker(View view) {
        return !(view instanceof TextView || view instanceof ImageView)
                && (!(view instanceof ViewGroup) || ((ViewGroup) view).getChildCount() == 0);
    }

    static void update(View bubble, boolean dark, float dp) {
        if (!(bubble instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) bubble;
        for (int i = 0; i < group.getChildCount(); i++) {
            View marker = group.getChildAt(i);
            if (!canBeMarker(marker) || marker.getVisibility() != View.VISIBLE || marker.getWidth() == 0) continue;
            Drawable background = marker.getBackground();
            if (background == null) continue;
            GlassPopupMarkers owned = (GlassPopupMarkers) marker.getTag(TAG_MARKER);
            boolean ours = owned != null && owned.lens == background;
            if (ours && owned.lens.matches(dark, dp, true)) continue;
            if (!ours && background instanceof GlassCaps.KeyDrawable) continue;
            GlassCaps.KeyDrawable lens = new GlassCaps.KeyDrawable(marker, dark, dp);
            lens.round = true;
            lens.accent = (0x66 << 24) | (HonorGlass.accent(marker.getContext()) & 0xffffff);
            marker.setTag(TAG_MARKER, new GlassPopupMarkers(ours ? owned.original : background, lens));
            marker.setBackground(lens);
        }
    }

    static void restore(View bubble) {
        if (!(bubble instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) bubble;
        for (int i = 0; i < group.getChildCount(); i++) {
            View marker = group.getChildAt(i);
            GlassPopupMarkers owned = (GlassPopupMarkers) marker.getTag(TAG_MARKER);
            if (owned == null) continue;
            if (marker.getBackground() == owned.lens) marker.setBackground(owned.original);
            marker.setTag(TAG_MARKER, null);
        }
    }
}
