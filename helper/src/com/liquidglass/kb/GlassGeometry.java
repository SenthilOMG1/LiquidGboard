package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.findById;
import static com.liquidglass.kb.GlassCandidates.isCandidate;
import static com.liquidglass.kb.GlassLabels.firstText;
import static com.liquidglass.kb.GlassLabels.mainText;
import static com.liquidglass.kb.GlassSkin.collectAll;
import static com.liquidglass.kb.GlassStyle.shiftContent;

import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.WeakHashMap;

final class GlassGeometry {
    private GlassGeometry() {}

    /** Gboard's own hint placement back (glass / key glass off). */
    static void resetHints(View k) {
        if (!(k instanceof ViewGroup)) return;
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        for (View v : all) {
            LabelFit.forget(v);
            if (!(v instanceof TextView)) continue;
            if (v.getTranslationX() != 0 || v.getTranslationY() != 0) { v.setTranslationX(0); v.setTranslationY(0); }
            if (v.getScaleX() != 1f) { v.setScaleX(1f); v.setScaleY(1f); }
        }
        shiftContent(k, 0f);                      // the header drop goes with the glass
        k.setTag(KeyHints.TAG_HINT, null);
    }

    /**
     * Diameter of a round toolbar button. The row's height decides, so every button in the row is the same
     * size: the first and last keys are a little narrower than the others and used to get smaller circles.
     * Only a key too narrow for that circle gets a smaller one (4 dp stay free between neighbours).
     */
    static float usualRound(float width, float height, float dp) {
        return Math.max(0f, Math.min(height - 10 * dp, width - 4 * dp));
    }

    /** The same, larger when the row's icons do not fit (a low row), as far as the key goes. */
    static float roundSize(float width, float height, float dp) {
        return Math.max(usualRound(width, height, dp), Math.min(HeaderFit.need(), Math.min(height - 5 * dp, width - dp)));
    }

    private static android.graphics.Bitmap inkBitmap;

    /**
     * Ink bounds of a label as Gboard actually draws it (its key letters are a custom view with no
     * text layout): render the view into a small offscreen bitmap and scan the alpha. Key coords.
     */
    static RectF renderedInk(ViewGroup k, View label) {
        int w = label.getWidth(), h = label.getHeight();
        if (w <= 0 || h <= 0 || w > 2000 || h > 2000) return null;
        if (inkBitmap == null || inkBitmap.getWidth() < w || inkBitmap.getHeight() < h) {
            inkBitmap = android.graphics.Bitmap.createBitmap(Math.max(w, 160), Math.max(h, 200), android.graphics.Bitmap.Config.ARGB_8888);
        }
        inkBitmap.eraseColor(0);
        android.graphics.Canvas cv = new android.graphics.Canvas(inkBitmap);
        Drawable bg = label.getBackground();
        if (bg != null) label.setBackground(null);
        try { label.draw(cv); } finally { if (bg != null) label.setBackground(bg); }
        int minX = w, minY = h, maxX = -1, maxY = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            inkBitmap.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) > 60) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) return null;
        Rect pos = new Rect();
        label.getDrawingRect(pos);
        k.offsetDescendantRectToMyCoords(label, pos);
        return new RectF(pos.left + minX, pos.top + minY, pos.left + maxX + 1, pos.top + maxY + 1);
    }

    /**
     * One shared cap band per keyboard row, in WINDOW coordinates: {label-centre level, cap half-height}.
     * Every cap in a row gets exactly the same top and bottom on screen, whatever the language puts
     * in its keys (Urdu's comma with the emoji above it, a period with a hint, taller key views):
     * labels only vote on where the row's level is (median), they never move one cap on its own.
     */
    static final WeakHashMap<View, float[]> ROW_CY = new WeakHashMap<>();

    /** A key's top in window coordinates without its own press/jelly translation. */
    static float winTop(View k) {
        int[] p = new int[2];
        Object par = k.getParent();
        if (par instanceof View) { ((View) par).getLocationInWindow(p); return p[1] + k.getTop(); }
        k.getLocationInWindow(p);
        return p[1] - k.getTranslationY();
    }

    /** Runs of keys (sorted by height on screen) that overlap by at least half of the shorter one. */
    private static void splitRows(ArrayList<View> list, java.util.HashMap<View, Float> top, ArrayList<ArrayList<View>> rows) {
        ArrayList<View> cur = null;
        float curTop = 0, curBottom = 0;
        for (View k : list) {
            float t = top.get(k), b = t + k.getHeight();
            float overlap = cur == null ? 0 : Math.min(b, curBottom) - Math.max(t, curTop);
            if (cur != null && overlap >= 0.5f * Math.min(k.getHeight(), curBottom - curTop)) {
                cur.add(k);
            } else {
                rows.add(cur = new ArrayList<>());
                cur.add(k);
                curTop = t; curBottom = b;                 // the row's band is its first key's
            }
        }
    }

    static void measureRows(View root, ArrayList<View> keys) {
        ROW_CY.clear();
        ArrayList<View> list = new ArrayList<>();
        for (View k : keys) if (k.getHeight() > 0 && k.getWidth() > 0 && !isCandidate(k) && k.isShown()) list.add(k);
        final java.util.HashMap<View, Float> top = new java.util.HashMap<>();
        for (View k : list) top.put(k, winTop(k));
        java.util.Collections.sort(list, (a, b) -> Float.compare(top.get(a) + a.getHeight() / 2f, top.get(b) + b.getHeight() / 2f));
        // rows = runs of keys that overlap vertically by at least half of the shorter one
        ArrayList<ArrayList<View>> rows = new ArrayList<>();
        // the strip above the keys is never part of a key row, even folded away behind the first one
        ArrayList<View> strip = new ArrayList<>(), board = new ArrayList<>();
        for (View k : list) (GlassHeader.inHeader(k) || PureStrip.holds(k) ? strip : board).add(k);
        splitRows(strip, top, rows);
        splitRows(board, top, rows);
        float dp = root.getResources().getDisplayMetrics().density;
        for (ArrayList<View> row : rows) {
            if (row.size() < 2) continue;
            // a phone pad's digits report a label box far above where they are drawn: when others in the row
            // sit near their key's middle, only those vote
            ArrayList<Float> cys = new ArrayList<>(), sure = new ArrayList<>(), halves = new ArrayList<>();
            for (View k : row) {
                float[] c = labelCentre(k);
                if (c != null && c[1] > 0 && c[1] < k.getHeight()) {
                    cys.add(top.get(k) + c[1]);
                    if (Math.abs(c[1] - k.getHeight() / 2f) <= 0.15f * k.getHeight()) sure.add(top.get(k) + c[1]);
                }
                float h = k.getHeight(), iy = Math.min(5 * dp, h * 0.1f);
                halves.add((h - 2 * iy) / 2f);
            }
            if (!sure.isEmpty()) cys = sure;
            if (cys.isEmpty()) continue;
            java.util.Collections.sort(cys);
            java.util.Collections.sort(halves);
            float[] band = {cys.get((cys.size() - 1) / 2), halves.get((halves.size() - 1) / 2)};
            for (View k : row) ROW_CY.put(k, band);
        }
        if (rowLogs < 12) {
            // diagnostic: each row's keys (resource id, window top, height, label centre) and its level.
            // Never the label text: a short row can hold a suggestion, i.e. a word the user typed.
            StringBuilder b = new StringBuilder();
            for (ArrayList<View> row : rows) {
                b.append(" | n=").append(row.size());
                if (row.size() > 7) { float[] bd = ROW_CY.get(row.get(0)); b.append(" lv=").append(bd != null ? Math.round(bd[0]) : -1); continue; }
                for (View k : row) {
                    float[] c = labelCentre(k);
                    float[] bd = ROW_CY.get(k);
                    b.append(" [").append(Glass.idName(k)).append(" y=").append(Math.round(top.get(k))).append(" h=").append(k.getHeight())
                            .append(" cy=").append(c != null ? Math.round(top.get(k) + c[1]) : -1).append(" lv=").append(bd != null ? Math.round(bd[0]) : -1).append(']');
                }
            }
            String str = b.toString();
            if (!str.equals(lastRowLog)) { rowLogs++; lastRowLog = str; L.d("rows" + str); }
        }
    }
    private static int rowLogs;
    private static String lastRowLog;

    /** Typical letter-key width of the current layout (median), 0 unknown: edge keys use it. */
    private static float stdKeyW;

    static void measureKeys(ArrayList<View> keys) {
        ArrayList<Integer> ws = new ArrayList<>();
        for (View k : keys) {
            TextView t = firstText(k);
            if (t != null && t.getText() != null && !isCandidate(k)
                    && t.getText().toString().codePointCount(0, t.getText().length()) == 1) ws.add(k.getWidth());
        }
        if (ws.size() < 5) { stdKeyW = 0; return; }   // not this layout's width: never reuse another layout's
        java.util.Collections.sort(ws);
        stdKeyW = ws.get(ws.size() / 2);
    }

    /**
     * The glass cap of a key, centred on its LABEL, not on the key view (issue #1): Gboard places
     * labels by baseline, so the free space below lowercase letters pushed them visually above the
     * centre of an evenly inset cap. Edge keys stretched over the row's side gap ("a", "l") get the
     * normal key width, centred on their letter.
     */
    static RectF capRect(View k, float dp) {
        float w = k.getWidth(), h = k.getHeight();
        float ix = Math.min(3.5f * dp, w * 0.08f), iy = Math.min(5 * dp, h * 0.1f);
        RectF r = new RectF(ix, iy, w - ix, h - iy);
        try {
            float[] c = labelCentre(k);
            float[] band = ROW_CY.get(k);
            float half = r.height() / 2f;
            if (band != null) {
                // the row's shared band on screen, mapped into this key: same top and bottom as its neighbours
                c = new float[]{c != null ? c[0] : w / 2f, band[0] - winTop(k)};
                half = band[1];
            }
            if (c == null) return r;
            // vertical: the cap height, centred on the label (or the row level), kept inside the key
            float cy = c[1];
            float top = Math.max(0, cy - half), bottom = Math.min(h, cy + half);
            float half2 = Math.min(cy - top, bottom - cy);
            if (half2 > half * 0.7f) { r.top = cy - half2; r.bottom = cy + half2; }
            // horizontal: an edge key ("a", "l") is a wide view whose real key is an inner "host" box
            // (split / tablet layouts: 840 view, 630 host). Gboard's own key sits on that box: so does
            // the cap. The median guess below misfired there (narrow a / l caps on a foldable).
            View host = k instanceof ViewGroup ? findById(k, "host") : null;
            if (host != null && host != k && host.getWidth() > 0 && host.getWidth() < w * 0.92f) {
                Rect hr = new Rect();
                host.getDrawingRect(hr);
                ((ViewGroup) k).offsetDescendantRectToMyCoords(host, hr);
                r.left = Math.max(0, hr.left + ix);
                r.right = Math.min(w, hr.right - ix);
            } else if (stdKeyW > 0 && w > stdKeyW * 1.3f && Math.abs(c[0] - w / 2f) > w * 0.12f && singleLetter(k)) {
                float cw = stdKeyW - 2 * ix;
                float left = Math.max(0, Math.min(w - cw, c[0] - cw / 2f));
                r.left = left;
                r.right = left + cw;
            }
            // long-press symbol hints (Gboard's "show symbols on keys") sit in the corner of the whole
            // key view: the cap grows to hold them, so they read as part of the key, not stray marks
            // Vertically the cap keeps the row's height: a two-label key (comma with the emoji above it,
            // period with its symbol) grew to hold BOTH labels' glyphs and came out taller than its row
            // neighbours; KeyHints moves the secondary label into the cap instead.
            float capTop = r.top, capBottom = r.bottom;
            includeHints(k, r, dp);
            r.top = capTop;
            r.bottom = capBottom;
        } catch (Throwable ignored) {}
        return r;
    }

    /** Layout inputs used by capRect. Ignore label identity and key press transforms. */
    static long capInputs(View key) {
        TextView main = mainText(key);
        long signature = geometry(key, main, false);
        return 31 * signature + (singleLetter(key) ? 1 : 0);
    }

    static long hintInputs(View key) {
        return geometry(key, mainText(key), true);
    }

    private static long geometry(View v, TextView main, boolean hints) {
        long signature = v.getVisibility();
        if (v.getVisibility() != View.VISIBLE) return signature;
        signature = 31 * signature + v.getLeft();
        signature = 31 * signature + v.getTop();
        signature = 31 * signature + v.getWidth();
        signature = 31 * signature + v.getHeight();
        if (v instanceof TextView) {
            TextView text = (TextView) v;
            signature = 31 * signature + (text == main ? 1 : 0);
            signature = 31 * signature + Float.floatToIntBits(text.getTextSize());
            signature = 31 * signature + text.getTotalPaddingLeft();
            signature = 31 * signature + text.getTotalPaddingTop();
            signature = 31 * signature + text.getTotalPaddingBottom();
            signature = 31 * signature + text.getScrollX();
            signature = 31 * signature + text.getScrollY();
            CharSequence value = text.getText();
            if (hints && text != main && value != null) {
                signature = 31 * signature + System.identityHashCode(text);
                for (int i = 0; i < value.length(); i++) signature = 31 * signature + value.charAt(i);
            }
            android.text.Layout layout = text.getLayout();
            if (text != main && value != null && value.length() > 0 && layout != null && layout.getLineCount() > 0) {
                signature = 31 * signature + Float.floatToIntBits(layout.getLineLeft(0));
                signature = 31 * signature + Float.floatToIntBits(layout.getLineRight(0));
                signature = 31 * signature + layout.getLineBaseline(0);
            }
        } else if (v instanceof ImageView) {
            signature = 31 * signature + (((ImageView) v).getDrawable() != null ? 1 : 0);
        } else if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) signature = 31 * signature + geometry(group.getChildAt(i), main, hints);
        }
        return signature;
    }

    /** One-character main label: a letter key ("a", "l"), not a toolbar tile ("Floating", "Translate"). */
    private static boolean singleLetter(View k) {
        TextView t = mainText(k);
        CharSequence s = t != null ? t.getText() : null;
        return s != null && s.length() > 0 && Character.codePointCount(s, 0, s.length()) == 1;
    }

    /** Grow the cap to contain every secondary (hint) label's glyph, with a little margin. */
    private static void includeHints(View k, RectF r, float dp) {
        if (!(k instanceof ViewGroup)) return;
        TextView main = mainText(k);
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        Rect vr = new Rect();
        for (View v : all) {
            if (!(v instanceof TextView) || v == main || v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || PureHints.hidden(v)) continue;
            TextView t = (TextView) v;
            if (t.getText() == null || t.getText().length() == 0 || t.getLayout() == null) continue;
            android.text.Layout lay = t.getLayout();
            t.getDrawingRect(vr);
            ((ViewGroup) k).offsetDescendantRectToMyCoords(t, vr);
            float x0 = vr.left + t.getTotalPaddingLeft() + lay.getLineLeft(0) - t.getScrollX();
            float x1 = vr.left + t.getTotalPaddingLeft() + lay.getLineRight(0) - t.getScrollX();
            float base = vr.top + t.getTotalPaddingTop() + lay.getLineBaseline(0) - t.getScrollY();
            float size = t.getTextSize();
            RectF g = new RectF(x0, base - size * 0.78f, x1, base + size * 0.12f);
            g.inset(-2.5f * dp, -2f * dp);
            r.union(g);
        }
        r.left = Math.max(0, r.left);
        r.top = Math.max(0, r.top);
        r.right = Math.min(k.getWidth(), r.right);
        r.bottom = Math.min(k.getHeight(), r.bottom);
    }

    /** Visual centre of a key's label in key coordinates: text by baseline + size, icons by bounds. */
    static float[] labelCentre(View k) {
        if (!(k instanceof ViewGroup)) return null;
        TextView best = null;
        ImageView icon = null;
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        for (View v : all) {
            if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0) continue;
            if (v instanceof TextView) {
                TextView t = (TextView) v;
                if (t.getText() == null || t.getText().length() == 0) continue;
                if (best == null || t.getTextSize() > best.getTextSize()) best = t;   // main label, not the hint
            } else if (v instanceof ImageView && ((ImageView) v).getDrawable() != null && icon == null) {
                icon = (ImageView) v;
            }
        }
        Rect lr = new Rect();
        if (best != null) {
            best.getDrawingRect(lr);
            ((ViewGroup) k).offsetDescendantRectToMyCoords(best, lr);
            // the centre of the label's content box: where Gboard centres its text. One rule for every
            // key (its letter view has no baseline: -1), so caps in a row line up in every layout
            float top = lr.top + best.getTotalPaddingTop(), bottom = lr.bottom - best.getTotalPaddingBottom();
            if (bottom - top < best.getTextSize() * 0.5f) { top = lr.top; bottom = lr.bottom; }
            return new float[]{lr.exactCenterX(), (top + bottom) / 2f};
        }
        if (icon != null) {
            icon.getDrawingRect(lr);
            ((ViewGroup) k).offsetDescendantRectToMyCoords(icon, lr);
            return new float[]{lr.exactCenterX(), lr.exactCenterY()};
        }
        return null;
    }
}
