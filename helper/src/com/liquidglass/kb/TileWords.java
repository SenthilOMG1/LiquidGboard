package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.text.BreakIterator;
import java.util.ArrayList;

/**
 * Captions of the toolbar menu's tiles. Gboard gives them one line between wide margins, whatever the font size; a longer one
 * ("One-handed" in large letters, many words in German) runs through that gap for ever and is never readable. When a caption
 * does not fit, the words of all tiles get the room first (narrower margins, then a second line) and only after that
 * smaller letters, the same size on every tile; before those get small, a long word is divided at a syllable
 * ("Redimen-sionner"). As long as they all fit, everything stays as Gboard made it.
 */
final class TileWords {
    private TileWords() {}

    private static final int TAG = 0x6c6b009d;                 // on a caption: its {@link Stock}
    private static final float EDGE = 8f, GAP = 6f, ARROW_EDGE = 2f, ABOVE = 3f;       // dp, once the room is short
    private static final float ONE_LINE = 0.88f, LEAST = 0.6f, STEP = 0.02f;           // size of the letters against Gboard's
    private static final float CLOSE = 0.82f;                  // two lines may move together this far
    private static final float WHOLE = 0.8f;                   // letters smaller than this: rather divide a word

    /** What Gboard gave a tile. */
    private static final class Stock {
        int start, end, gap;
        float letters;
        int done;                                              // the page this tile was last fitted for
    }

    /** One arrangement for all tiles. */
    private static final class Plan {
        final boolean narrow, twoLines, syllables;
        final float size, spacing;

        Plan(boolean narrow, boolean twoLines, boolean syllables, float size, float spacing) {
            this.narrow = narrow;
            this.twoLines = twoLines;
            this.syllables = syllables;
            this.size = size;
            this.spacing = spacing;
        }
    }

    private static int planFor;
    private static Plan plan;

    /** {@code keys}: the page's visible keys. */
    static void fit(ArrayList<View> keys, float dp) {
        ArrayList<Tile> tiles = null;
        for (View k : keys) {
            Tile t = Tile.of(k, dp);
            if (t == null) continue;
            if (tiles == null) tiles = new ArrayList<>();
            tiles.add(t);
        }
        if (tiles == null) return;
        int page = 1;
        for (Tile t : tiles) page = page * 31 + t.sum();
        if (page != planFor || plan == null) {
            plan = plan(tiles, dp);
            planFor = page;
            if (plan.narrow) L.d("menu captions: " + (plan.twoLines ? "two lines" : "one line") + (plan.syllables ? ", divided" : "") + ", letters " + plan.size + ", lines " + plan.spacing);
        }
        for (Tile t : tiles) if (t.stock.done != page || t.changed()) t.set(plan, dp, page);
    }

    private static Plan plan(ArrayList<Tile> tiles, float dp) {
        boolean fits = true;
        float one = 1f;
        for (Tile t : tiles) {
            float words = t.length();
            fits &= words <= t.room(false, dp);
            one = Math.min(one, t.room(true, dp) / Math.max(1f, words));
        }
        if (fits) return new Plan(false, false, false, 1f, 1f);
        if (one >= ONE_LINE) return new Plan(true, false, false, one, 1f);
        for (float size = 1f; size > LEAST; size -= STEP) {
            float spacing = spacing(tiles, size, dp, false);
            if (spacing >= CLOSE) return new Plan(true, true, false, size, spacing);
            if (size < WHOLE && (spacing = spacing(tiles, size, dp, true)) >= CLOSE) return new Plan(true, true, true, size, spacing);
        }
        return new Plan(true, true, true, LEAST, CLOSE);
    }

    private static float spacing(ArrayList<Tile> tiles, float size, float dp, boolean syllables) {
        float spacing = 1f;
        for (Tile t : tiles) if (spacing >= CLOSE) spacing = Math.min(spacing, t.spacing(size, dp, syllables));
        return spacing;
    }

    private static final class Tile {
        final ViewGroup box;
        final View icon, arrow;                                // an arrow: the tile opens a page of its own
        final TextView words;
        final Stock stock;
        private float up, down;                                // from the middle of the box to the ends of the tile's glass

        private Tile(ViewGroup box, View icon, View arrow, TextView words) {
            this.box = box;
            this.icon = icon;
            this.arrow = arrow;
            this.words = words;
            Object o = words.getTag(TAG);
            if (o instanceof Stock) { stock = (Stock) o; return; }
            stock = new Stock();
            stock.start = box.getPaddingStart();
            stock.end = box.getPaddingEnd();
            stock.gap = ((ViewGroup.MarginLayoutParams) words.getLayoutParams()).getMarginStart();
            stock.letters = words.getTextSize();
            words.setTag(TAG, stock);
        }

        static Tile of(View key, float dp) {
            if (!(key instanceof ViewGroup) || ((ViewGroup) key).getChildCount() == 0) return null;
            View inner = ((ViewGroup) key).getChildAt(0);
            if (!(inner instanceof ViewGroup) || !tagged(inner, "access-point-item-background") || inner.getWidth() == 0) return null;
            ViewGroup box = (ViewGroup) inner;
            View icon = null, arrow = null;
            TextView words = null;
            for (int i = 0; i < box.getChildCount(); i++) {
                View v = box.getChildAt(i);
                if (v.getVisibility() != View.VISIBLE) continue;
                if (v instanceof TextView && tagged(v, "access-point-item")) words = (TextView) v;
                else if (v instanceof ImageView && icon == null) icon = v;
                else if (v instanceof ImageView && arrow == null) arrow = v;
            }
            // icon, caption and arrow side by side: another arrangement (the caption under its icon) has all the width it can get
            if (icon == null || words == null || words.length() == 0 || !(words.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                    || words.getTop() >= icon.getBottom()) return null;
            boolean mirrored = box.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            if (arrow != null && icon.getLeft() > arrow.getLeft() != mirrored) { View v = icon; icon = arrow; arrow = v; }
            Tile t = new Tile(box, icon, arrow, words);
            Rect at = new Rect(0, 0, box.getWidth(), box.getHeight());
            ((ViewGroup) key).offsetDescendantRectToMyCoords(box, at);
            RectF glass = GlassGeometry.capRect(key, dp);
            t.up = at.exactCenterY() - glass.top;
            t.down = glass.bottom - at.exactCenterY();
            return t;
        }

        int sum() {
            int s = ((words.getText().toString().hashCode() * 31 + box.getWidth()) * 31 + box.getHeight()) * 31
                    + Float.floatToIntBits(stock.letters) + (arrow != null ? 7 : 0) + stock.start;
            return (s * 31 + Math.round(up)) * 31 + Math.round(down);
        }

        /** Gboard gave the caption its own size back. */
        boolean changed() { return plan.narrow && Math.abs(words.getTextSize() - stock.letters * plan.size) > 0.5f; }

        private int start(boolean narrow, float dp) { return narrow ? Math.min(stock.start, Math.round(EDGE * dp)) : stock.start; }

        // (the arrow stands in a wide empty box of its own)
        private int end(boolean narrow, float dp) { return narrow ? Math.min(stock.end, Math.round((arrow != null ? ARROW_EDGE : EDGE) * dp)) : stock.end; }

        private int gap(boolean narrow, float dp) { return narrow ? Math.min(stock.gap, Math.round(GAP * dp)) : stock.gap; }

        int room(boolean narrow, float dp) {
            return box.getWidth() - start(narrow, dp) - icon.getWidth() - gap(narrow, dp) - (arrow != null ? arrow.getWidth() : 0) - end(narrow, dp);
        }

        /** The caption in one line, at Gboard's size. */
        float length() {
            CharSequence s = words.getText();
            return paint(1f).measureText(s, 0, s.length());
        }

        private TextPaint paint(float size) {
            TextPaint p = new TextPaint(words.getPaint());
            p.setTextSize(stock.letters * size);
            return p;
        }

        /** Android ends a line after a written hyphen ("One-handed") only where words may be divided. */
        private int hyphens(boolean syllables) {
            return syllables || TextUtils.indexOf(words.getText(), '-') > 0 ? Layout.HYPHENATION_FREQUENCY_NORMAL : Layout.HYPHENATION_FREQUENCY_NONE;
        }

        /** How close the lines have to be for this caption to fit at that size, 1: as usual, 0: it does not fit. */
        float spacing(float size, float dp, boolean syllables) {
            CharSequence s = words.getText();
            int room = room(true, dp);
            if (room <= 0) return 0f;
            TextPaint p = paint(size);
            StaticLayout.Builder b = StaticLayout.Builder.obtain(s, 0, s.length(), p, room).setIncludePad(false)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(hyphens(syllables));
            if (Build.VERSION.SDK_INT >= 28) b.setUseLineSpacingFromFallbacks(true);
            StaticLayout l = b.build();
            if (l.getLineCount() > 2) return 0f;
            for (int i = 0; i < l.getLineCount(); i++) if (l.getLineMax(i) > room) return 0f;
            if (l.getLineCount() < 2) return 1f;
            BreakIterator breaks = BreakIterator.getLineInstance(words.getTextLocale());
            breaks.setText(s.toString());
            int cut = l.getLineStart(1);
            // cut through a word: only where a hyphen was put in, so that the line is longer than its letters
            if (!breaks.isBoundary(cut) && l.getLineMax(0) < p.measureText(s, 0, cut) + p.measureText("-") / 2f) return 0f;
            // in height it counts what the letters cover, not the lines: handwriting of a phone's theme reaches far out of its line
            Rect ink = new Rect();
            p.getTextBounds(s.toString(), 0, cut, ink);
            float above = l.getLineBaseline(0) - l.getLineTop(0) + ink.top;
            p.getTextBounds(s.toString(), cut, s.length(), ink);
            float below = l.getLineBottom(1) - l.getLineBaseline(1) - ink.bottom;
            float free = 2 * (Math.min(up + above, down + below) - ABOVE * dp), first = l.getLineBottom(0) - l.getLineTop(0);
            return Math.min(1f, (free - (l.getLineBottom(1) - l.getLineTop(1))) / first);
        }

        void set(Plan p, float dp, int page) {
            stock.done = page;
            int start = start(p.narrow, dp), end = end(p.narrow, dp), gap = gap(p.narrow, dp);
            if (box.getPaddingStart() != start || box.getPaddingEnd() != end) box.setPaddingRelative(start, box.getPaddingTop(), end, box.getPaddingBottom());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) words.getLayoutParams();
            if (lp.getMarginStart() != gap) {
                lp.setMarginStart(gap);
                words.setLayoutParams(lp);
            }
            if (p.twoLines && words.getMaxLines() != 2) {
                boolean chosen = words.isSelected();
                words.setSelected(false);                      // ends the running text
                words.setSingleLine(false);
                words.setMaxLines(2);
                words.setIncludeFontPadding(false);
                words.setEllipsize(TextUtils.TruncateAt.END);
                words.setSelected(chosen);
            } else if (!p.twoLines && words.getMaxLines() == 2) {
                words.setSingleLine(true);
                words.setIncludeFontPadding(true);
                words.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            }
            if (p.twoLines) {
                words.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
                words.setHyphenationFrequency(hyphens(p.syllables));
            }
            words.setLineSpacing(0f, p.spacing);
            if (Math.abs(words.getTextSize() - stock.letters * p.size) > 0.5f) words.setTextSize(TypedValue.COMPLEX_UNIT_PX, stock.letters * p.size);
        }
    }

    private static boolean tagged(View v, String what) {
        return v.getTag() instanceof String && ((String) v.getTag()).contains(what);
    }
}
