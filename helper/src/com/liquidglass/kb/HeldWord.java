package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

import java.lang.reflect.Field;

/**
 * A suggestion held down to be dragged away. Gboard paints a solid block over the word's place and lifts a
 * picture of it on a square of the same colour: right on a flat keyboard, a hole and a dark box on glass. Here
 * the block is clear, the word itself steps aside, and the picture lies on a rounded piece of dark glass.
 * Found by field type, not by name: Gboard's names change with every version.
 */
final class HeldWord {
    private HeldWord() {}

    private static boolean failed;

    static boolean is(View popup) { return popup.getClass().getName().endsWith("DragConfirmationPopupView"); }

    /** Before each frame it is up: Gboard sets its colours again on every hold. */
    static void dress(View popup) {
        Context c = popup.getContext();
        if (failed || !Prefs.b(c, Prefs.GLASS_ON) || !Prefs.b(c, Prefs.POPUP_GLASS)) return;
        try {
            for (Field f : popup.getClass().getDeclaredFields()) {
                boolean block = f.getType() == ColorDrawable.class, lifted = LayerDrawable.class.isAssignableFrom(f.getType());
                if (!block && !lifted) continue;
                f.setAccessible(true);
                Object o = f.get(popup);
                if (block && o != null) clear(popup, (ColorDrawable) o);
                else if (o != null) round((LayerDrawable) o, c.getResources().getDisplayMetrics().density);
            }
        } catch (Throwable t) {
            failed = true;
            L.e("held word", t);
        }
    }

    static void gone(View popup) { if (is(popup)) UnderPopup.clear(popup.getRootView()); }

    private static void clear(View popup, ColorDrawable block) {
        if (block.getColor() != 0) block.setColor(0);
        Rect b = block.getBounds();
        if (b.isEmpty()) return;
        int[] at = new int[2];
        popup.getLocationOnScreen(at);
        RectF box = new RectF(b);
        box.offset(at[0], at[1]);
        UnderPopup.cover(popup.getRootView(), box);          // the popup itself is the key of its other bubble
    }

    private static void round(LayerDrawable lifted, float dp) {
        if (lifted.getNumberOfLayers() < 2 || !(lifted.getDrawable(0) instanceof ColorDrawable)) return;
        lifted.setDrawable(0, new Pane((ColorDrawable) lifted.getDrawable(0), dp));
    }

    /** Under the picture. Gboard goes on colouring its own square: a colour other than the first one means "let go to remove". */
    private static final class Pane extends Drawable {
        private final ColorDrawable square;
        private int first;                                   // 0 = Gboard has not coloured it yet
        private final float dp;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int alpha = 255;

        Pane(ColorDrawable square, float dp) {
            this.square = square;
            this.dp = dp;
            first = square.getColor();
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float h = Math.max(0f, Math.min(b.height() - 12 * dp, 40 * dp)), cy = b.exactCenterY() + GlassStyle.headerDrop(dp);
            r.set(b.left + 4 * dp, cy - h / 2f, b.right - 4 * dp, cy + h / 2f);       // where PureWords' light is
            int color = square.getColor();
            if (first == 0) first = color;
            paint.setColor(color == first ? 0xe01a1d24 : color);
            paint.setAlpha(paint.getAlpha() * alpha / 255);
            c.drawRoundRect(r, h / 2f, h / 2f, paint);
        }

        @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
        @Override public int getAlpha() { return alpha; }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
