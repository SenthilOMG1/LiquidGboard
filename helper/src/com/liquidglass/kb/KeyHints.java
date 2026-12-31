package com.liquidglass.kb;

import static com.liquidglass.kb.GlassCandidates.isCandidate;
import static com.liquidglass.kb.GlassGeometry.renderedInk;
import static com.liquidglass.kb.GlassHeader.loggedFills;
import static com.liquidglass.kb.GlassLabels.mainText;
import static com.liquidglass.kb.GlassSkin.collectAll;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;

/** The small long-press symbols on the keys ("show symbols on keys"): where they stand, and the letter under them. */
final class KeyHints {
    private KeyHints() {}

    /** Symbol hints ("show symbols on keys") are on: caps use a tighter corner so they fit. */
    static volatile boolean on;

    static boolean detect(ArrayList<View> keys) {
        int seen = 0;
        for (View k : keys) {
            if (!(k instanceof ViewGroup) || isCandidate(k)) continue;
            if (has((ViewGroup) k)) return true;
            if (++seen > 30) break;
        }
        return false;
    }

    /** Two texts on one key: its letter and a symbol. */
    static boolean has(ViewGroup k) {
        int texts = 0;
        ArrayList<View> all = new ArrayList<>();
        collectAll(k, all);
        for (View v : all)
            if (v instanceof TextView && v.getVisibility() == View.VISIBLE && !PureHints.hidden(v) && ((TextView) v).getText() != null
                    && ((TextView) v).getText().length() > 0) texts++;
        return texts >= 2;
    }

    /**
     * Long-press symbol hints ("show symbols on keys"): Gboard draws them in the corner of the whole
     * key view, outside our inset glass cap (stray marks between keys). Move each one to the top
     * centre of its own cap, above the letter, like the original keyboard. Translation only: positions are recomputed from the untranslated
     * layout every time the key is styled.
     */
    static final int TAG_HINT = 0x6c6b001b;
    private static final int TAG_DROPPED = 0x6c6b0086;       // on a letter this code moved down
    /** Share of the cap's height where the symbol's middle sits. */
    private static final float HINT_AT = 0.18f;

    private static boolean logged;

    /** Ink box of a TextView's first line in key coordinates (layout position, no translation). */
    static RectF glyphBox(ViewGroup k, TextView t, Rect tmp) {
        if (t == null || t.getLayout() == null || t.getText() == null || t.getText().length() == 0) return null;
        android.text.Layout lay = t.getLayout();
        t.getDrawingRect(tmp);
        k.offsetDescendantRectToMyCoords(t, tmp);
        float ox = tmp.left + t.getTotalPaddingLeft() + lay.getLineLeft(0) - t.getScrollX();
        float base = tmp.top + t.getTotalPaddingTop() + lay.getLineBaseline(0) - t.getScrollY();
        CharSequence s = t.getText();
        int end = lay.getLineEnd(0);
        Rect ink = new Rect();
        t.getPaint().getTextBounds(s.toString(), 0, Math.max(1, Math.min(end, s.length())), ink);   // real glyph ink
        return new RectF(ox + ink.left, base + ink.top, ox + ink.right, base + ink.bottom);
    }

    static void place(View k, RectF cap, float dp) {
        if (!(k instanceof ViewGroup) || cap == null) return;
        boolean pending = false;
        try {
            PureHints.hide(k, PurePrefs.on(k.getContext()));
            TextView main = mainText(k);
            ArrayList<View> all = new ArrayList<>();
            collectAll((ViewGroup) k, all);
            Rect vr = new Rect();
            boolean hinted = false;
            float e = 2f * dp;                           // margin inside the glass edge
            float gap = 1f * dp;                         // clear space around the letter
            RectF letter = null;
            float under = cap.top;                       // where the symbol ends
            for (View v : all) {
                if (!(v instanceof TextView) || v == main || v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || PureHints.hidden(v)) continue;
                TextView t = (TextView) v;
                if (t.getText() == null || t.getText().length() == 0) continue;
                if (t.getLayout() == null) { pending = true; continue; }        // not laid out yet: the guard retries
                RectF ink = glyphBox((ViewGroup) k, t, vr);                    // Gboard's own placement, untranslated
                if (ink == null) continue;
                if (letter == null && main != null) {
                    letter = renderedInk((ViewGroup) k, main);                  // the letter as actually drawn
                    if (letter == null) { pending = true; break; }
                    letter.inset(-gap, -gap);
                }
                // a phone pad's "ABC" next to its 2: Gboard's place beside the digit is already right
                if (letter != null && ink.left >= letter.right - 2 * gap && ink.centerY() > letter.top && ink.centerY() < letter.bottom
                        && main.getText() != null && main.getText().length() == 1 && Character.isDigit(main.getText().charAt(0))) {
                    if (t.getTranslationX() != 0f || t.getTranslationY() != 0f) { t.setTranslationX(0f); t.setTranslationY(0f); }
                    if (t.getScaleX() != 1f) { t.setScaleX(1f); t.setScaleY(1f); }
                    continue;
                }
                // Gboard's own look: the symbol centred at the top of the key, the letter a little under the
                // middle. Placed by text size and baseline, not by ink: "_" stays low and "'" high, as typed.
                float mid = letter != null ? letter.centerX() : cap.centerX();
                float size = t.getTextSize();
                float baseline = vr.top + t.getTotalPaddingTop() + t.getLayout().getLineBaseline(0) - t.getScrollY();
                float hintMid = baseline - size * 0.36f;                    // middle of a capital's height
                float want = cap.top + cap.height() * HINT_AT;
                float scale = Math.max(0.55f, Math.min(LargeText.of(k.getContext(), 0.75f, 1f), (want - cap.top - e) / (size * 0.42f)));   // short keys: smaller, inside the glass
                under = want + size * 0.36f * scale;
                float bestDx = mid - (ink.left + ink.right) / 2f, bestDy = want - hintMid;
                hinted = true;
                t.setPivotX((ink.left + ink.right) / 2f - vr.left);
                t.setPivotY(hintMid - vr.top);
                if (Math.abs(t.getScaleX() - scale) > 0.01f) { t.setScaleX(scale); t.setScaleY(scale); }
                if (Math.abs(t.getTranslationX() - bestDx) > 0.5f) t.setTranslationX(bestDx);
                if (Math.abs(t.getTranslationY() - bestDy) > 0.5f) t.setTranslationY(bestDy);
                if (!logged) {
                    logged = true;
                    CharSequence hs = t.getText();          // a layout symbol ("@", "1"); anything longer is not logged
                    L.d("hint '" + (hs != null && Character.codePointCount(hs, 0, hs.length()) == 1 ? hs : "?") + "' ink=" + ink.toShortString() + " letter=" + (letter != null ? letter.toShortString() : "-")
                            + " -> dx=" + bestDx + " dy=" + bestDy + " scale=" + scale);
                }
            }
            if (main != null && !pending) {                 // a key that lost its symbol gets its letter back in the middle
                float drop = LetterLevel.of(main), size = 1f, line = Float.NaN;
                if (hinted && letter != null) {
                    letter.inset(gap, gap);
                    float[] level = GlassGeometry.labelCentre(k), at = LetterRoom.of(main, letter, cap, level != null ? level[1] : cap.centerY(), under, dp);
                    size = at[0]; drop = at[1]; line = at[2];
                }
                boolean moved = drop != 0f;
                if ((moved || main.getTag(TAG_DROPPED) != null) && Math.abs(main.getTranslationY() - drop) > 0.5f) main.setTranslationY(drop);
                main.setTag(TAG_DROPPED, moved ? Boolean.TRUE : null);
                pending = !LabelFit.fit((ViewGroup) k, main, cap, dp, size, line);
            }
        } catch (Throwable t) {
            pending = true;
            if (loggedFills.add("hint error")) L.e("hint placement", t);
        }
        if (pending) {
            // not laid out / not drawable yet: retry a few times, then wait for the next real change
            Object n = k.getTag(TAG_HINT_TRIES);
            int tries = n instanceof Integer ? (Integer) n : 0;
            k.setTag(TAG_HINT_TRIES, tries + 1);
            k.setTag(TAG_HINT, tries + 1 >= 6 ? sig(k, cap) : null);
        } else {
            k.setTag(TAG_HINT_TRIES, null);
            k.setTag(TAG_HINT, sig(k, cap));
        }
    }

    static final int TAG_HINT_TRIES = 0x6c6b001d;

    /** Placement key (no allocation to compare): this cap, this letter text object, this corner mode. */
    private static Object[] sig(View k, RectF cap) {
        TextView m = mainText(k);
        CharSequence label = m != null ? m.getText() : null;
        if (!HonorGlass.available() && label != null) label = label.toString();
        return new Object[]{cap, label, on, HonorGlass.available() ? null : GlassGeometry.hintInputs(k), LetterLevel.of(m)};
    }

    static boolean current(View k, RectF cap) {
        Object o = k.getTag(TAG_HINT);
        if (!(o instanceof Object[])) return false;
        Object[] a = (Object[]) o;
        TextView m = mainText(k);
        CharSequence label = m != null ? m.getText() : null;
        return a[0] == cap && a[2].equals(on) && a[4].equals(LetterLevel.of(m)) && (HonorGlass.available() ? a[1] == label
                : android.text.TextUtils.equals((CharSequence) a[1], label) && a[3] instanceof Long && (Long) a[3] == GlassGeometry.hintInputs(k));
    }
}
