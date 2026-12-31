package com.liquidglass.kb;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.util.ArrayList;

/**
 * The round glass of the toolbar's buttons holds their icons. On a narrow screen (a large display size) Gboard's row
 * gets lower while its icons don't get smaller: the menu's squares and the microphone's star reached over the edge. When an icon
 * does not fit, all circles of the row get larger together, as far as their keys allow; an icon that is still too large
 * is drawn smaller. Where every icon fits, the circles keep their usual size. They never change it from one page to the next.
 */
final class HeaderFit {
    private HeaderFit() {}

    private static final int TAG = 0x6c6b009a;               // on an icon: {drawable, width, height, Gboard's scale, how far it reaches}
    private static final float CLOSE = 2.5f, EDGE = 3f;      // dp to the edge: too close, and how it should be

    private static float need;                               // the diameter this row asks for, px. 0: the usual one will do
    private static float needFor;                            // a row of this height and density
    private static Bitmap paper;

    static float need() { return need; }

    /** {@code keys}: the page's visible keys, before they are styled. */
    static void measure(ArrayList<View> keys, float dp) {
        ArrayList<View> round = new ArrayList<>();
        for (View k : keys)
            if (k instanceof ViewGroup && k.getWidth() > 0 && GlassHeader.inHeader(k) && !GlassCandidates.isCandidate(k)
                    && !GlassHeader.wideHeaderKey(k)) round.add(k);
        if (round.isEmpty()) return;
        float row = round.get(0).getHeight() * 1000f + dp;
        float want = row == needFor ? need : 0f;
        needFor = row;
        for (View k : round) {
            float usual = GlassGeometry.usualRound(k.getWidth(), k.getHeight(), dp) / 2f;
            for (ImageView v : icons((ViewGroup) k, new ArrayList<ImageView>())) {
                float far = reach((ViewGroup) k, v);
                if (far > usual - CLOSE * dp) want = Math.max(want, 2 * (far + EDGE * dp));
            }
        }
        if (Math.abs(want - need) > 0.5f) L.d("toolbar circles: icons ask for " + want + " px");
        need = want;
        for (View k : round) {
            if (Magnify.holds(k)) continue;                  // pressed right now: its icon is larger for the moment
            float room = GlassGeometry.roundSize(k.getWidth(), k.getHeight(), dp) / 2f - EDGE * dp;
            for (ImageView v : icons((ViewGroup) k, new ArrayList<ImageView>())) {
                float far = reach((ViewGroup) k, v);
                if (need == 0f || far <= room) { LabelFit.forget(v); continue; }
                Rect at = place((ViewGroup) k, v);
                LabelFit.fit(v, room / far, k.getWidth() / 2f - at.left, k.getHeight() / 2f - at.top);
            }
        }
    }

    private static ArrayList<ImageView> icons(ViewGroup g, ArrayList<ImageView> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v instanceof ImageView) { if (((ImageView) v).getDrawable() != null && v.getWidth() > 0 && v.getHeight() > 0) out.add((ImageView) v); }
            else if (v instanceof ViewGroup) icons((ViewGroup) v, out);
        }
        return out;
    }

    private static Rect place(ViewGroup key, View v) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        key.offsetDescendantRectToMyCoords(v, r);
        return r;
    }

    /** From the middle of the key to the farthest point the icon really draws, at Gboard's size for it. Looked at once per icon. */
    private static float reach(ViewGroup key, ImageView v) {
        Drawable d = v.getDrawable();
        int w = v.getWidth(), h = v.getHeight();
        Object o = v.getTag(TAG);
        Object[] a = o instanceof Object[] ? (Object[]) o : null;
        boolean same = a != null && a[0] == d && (Integer) a[1] == w && (Integer) a[2] == h;
        float own = same && Magnify.holds(key) ? (Float) a[3] : LabelFit.own(v);
        if (same && (Float) a[3] == own) return (Float) a[4];
        float far = 0f;
        if (w <= 400 && h <= 400) {
            if (paper == null || paper.getWidth() < w || paper.getHeight() < h) paper = Bitmap.createBitmap(Math.max(w, 160), Math.max(h, 160), Bitmap.Config.ARGB_8888);
            paper.eraseColor(0);
            Drawable bg = v.getBackground();
            if (bg != null) v.setBackground(null);
            try { v.draw(new Canvas(paper)); } finally { if (bg != null) v.setBackground(bg); }
            Rect at = place(key, v);
            float cx = key.getWidth() / 2f - at.left - w / 2f, cy = key.getHeight() / 2f - at.top - h / 2f;     // from the icon's middle
            int[] row = new int[w];
            for (int y = 0; y < h; y++) {
                paper.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) if ((row[x] >>> 24) > 60)
                    far = Math.max(far, (float) Math.hypot((x + 0.5f - w / 2f) * own - cx, (y + 0.5f - h / 2f) * own - cy));
            }
        }
        v.setTag(TAG, new Object[]{d, w, h, own, far});
        return far;
    }
}
