package com.liquidglass.kb;

import static com.liquidglass.kb.GlassCaps.KeyDrawable;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

/**
 * The clipboard page. Every clip there, and every tip of Gboard's, lies on a card that Gboard paints as a solid block.
 * Each card becomes a piece of glass with the same corners; what lies on it stays (text, picture, tick marks).
 * The list brings new cards while it scrolls, so it is looked at before every frame as well as with the glass pass.
 */
final class ClipCards {
    private ClipCards() {}

    private static final int TAG_LIST = 0x6c6b009f;          // on a keyboard root: the list of cards it is showing
    private static final int TAG_CARD = 0x6c6b00a0;          // on a card: its {@link Look}

    /** Gboard's own style name for these cards, the same in every version and language. */
    static boolean is(View v) {
        Object name = v.getTag();
        return v instanceof ViewGroup && name instanceof String && ((String) name).contains("keyboard-clipboard-item");
    }

    /** The glass pass came across a card in this list. */
    static void found(View root, ViewGroup list) {
        if (list(root) != list) root.setTag(TAG_LIST, new WeakReference<>(list));
    }

    /** A card that still wears Gboard's block: the glass pass runs before it is seen. */
    static boolean fresh(View v) {
        return is(v) && v.getWidth() > 0 && !(v.getTag(TAG_CARD) instanceof Look) && Prefs.b(v.getContext(), Prefs.KEY_GLASS);
    }

    /** With every glass pass and before every frame. */
    static void follow(View root) {
        ViewGroup list = list(root);
        if (list == null) return;
        if (!list.isAttachedToWindow()) { root.setTag(TAG_LIST, null); return; }
        Context c = root.getContext();
        if (!list.isShown() || !Prefs.b(c, Prefs.KEY_GLASS)) return;
        boolean dark = Glass.dark(c), honor = HonorGlass.available();
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            if (is(v) && v.getWidth() > 0 && v.getHeight() > 0) dress(v, dark, honor);
        }
    }

    private static ViewGroup list(View root) {
        Object o = root.getTag(TAG_LIST);
        return o instanceof WeakReference ? (ViewGroup) ((WeakReference<?>) o).get() : null;
    }

    private static void dress(View v, boolean dark, boolean honor) {
        Object o = v.getTag(TAG_CARD);
        Look was = o instanceof Look ? (Look) o : null;
        boolean ours = was != null && was.glass == v.getBackground();
        if (ours && was.width == v.getWidth() && was.height == v.getHeight() && was.dark == dark && was.generation == Glass.generation) return;
        Look now = new Look();
        now.width = v.getWidth();
        now.height = v.getHeight();
        now.dark = dark;
        now.generation = Glass.generation;
        float dp = v.getResources().getDisplayMetrics().density;
        now.radius = ours ? was.radius : corner(v.getBackground(), now.width, now.height, dp);
        RectF shape = new RectF(0, 0, now.width, now.height);
        if (honor) {
            if (!HonorGlass.apply(v, HonorGlass.Kind.KEY, shape, now.radius, dark, 0, 0, -1)) return;    // no glass: Gboard's block stays
            now.glass = new Pane(v, now.radius);
        } else {
            v.setTag(GlassStyle.TAG_CAP, shape);
            KeyDrawable drawn = new KeyDrawable(v, dark, dp);
            drawn.corner = now.radius;
            now.glass = drawn;
        }
        v.setTag(TAG_CARD, now);
        v.setBackground(now.glass);
    }

    /** The corner radius of the block Gboard paints; a key's where it doesn't tell. */
    private static float corner(Drawable block, int width, int height, float dp) {
        Outline o = new Outline();
        if (block != null) {
            block.setBounds(0, 0, width, height);
            block.getOutline(o);
        }
        float r = o.getRadius();
        return r > 0f ? Math.min(r, Math.min(width, height) / 2f) : GlassStyle.keyRadiusDp() * dp;
    }

    /** What a card's glass was made for. */
    private static final class Look {
        int width, height, generation;
        boolean dark;
        float radius;
        Drawable glass;
    }

    /** On MagicOS the glass is the system's: this paints its light, and gives the round outline a copied picture is cut to. */
    private static final class Pane extends Drawable {
        private final View card;
        private final float radius;

        Pane(View card, float radius) {
            this.card = card;
            this.radius = radius;
        }

        @Override public void draw(Canvas c) { RimLight.draw(card, c); }

        @Override public void getOutline(Outline o) {
            o.setRoundRect(getBounds(), radius);
            o.setAlpha(0f);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
