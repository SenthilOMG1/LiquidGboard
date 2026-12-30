package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.TAG_LBLOBJ;
import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.idName;
import static com.liquidglass.kb.Glass.styled;
import static com.liquidglass.kb.GlassCandidates.TAG_WORD;
import static com.liquidglass.kb.GlassCandidates.candidatePill;
import static com.liquidglass.kb.GlassCandidates.isCandidate;
import static com.liquidglass.kb.GlassCaps.KeyDrawable;
import static com.liquidglass.kb.GlassCaps.Probe;
import static com.liquidglass.kb.GlassGeometry.ROW_CY;
import static com.liquidglass.kb.GlassGeometry.capRect;
import static com.liquidglass.kb.GlassGeometry.renderedInk;
import static com.liquidglass.kb.GlassGeometry.resetHints;
import static com.liquidglass.kb.GlassGeometry.winTop;
import static com.liquidglass.kb.GlassHeader.accentKeys;
import static com.liquidglass.kb.GlassHeader.inHeader;
import static com.liquidglass.kb.GlassHeader.loggedFills;
import static com.liquidglass.kb.GlassHeader.wideHeaderKey;
import static com.liquidglass.kb.GlassLabels.mainText;
import static com.liquidglass.kb.GlassSkin.collectAll;
import static com.liquidglass.kb.GlassSkin.stripBackgrounds;
import static com.liquidglass.kb.GlassSkin.stripKeyForeground;

import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.ArrayList;

final class GlassStyle {
    private GlassStyle() {}

    /** Pick a central letter key for Honor backdrop sampling. */
    static View sampleKey(View root, ArrayList<View> keys, Rect slab) {
        if (slab.isEmpty()) return null;
        float cx = root.getWidth() / 2f, cy = slab.top + slab.height() * 0.55f;
        View best = null;
        float bestD = Float.MAX_VALUE;
        for (View k : keys) {
            if (k.getWidth() == 0 || k.getWidth() > root.getWidth() * 0.3f || isCandidate(k) || inHeader(k)) continue;
            Rect r = new Rect();
            k.getDrawingRect(r);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(k, r);
            float d = Math.abs(r.exactCenterX() - cx) + Math.abs(r.exactCenterY() - cy);
            if (d < bestD) { bestD = d; best = k; }
        }
        return best;
    }

    /** Glass recipe of a key: the action key and the sticky mic accent keep their accent tint. */
    static HonorGlass.Kind kindOf(View k) {
        return isAccentKey(k) || accentKeys.containsKey(k) ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY;
    }

    /** Put a key's own cap glass back (after a liquid merge was torn down). */
    static void reglass(View k) {
        Object c = k.getTag(TAG_CAP);
        if (!HonorGlass.available()) {      // universal: the drawn cap stands alone again
            if (k.getBackground() instanceof KeyDrawable) { ((KeyDrawable) k.getBackground()).merge(null, 0, 0, 0, 0); ((KeyDrawable) k.getBackground()).hide(false); }
            return;
        }
        if (!(c instanceof RectF)) return;
        RectF r = (RectF) c;
        float dp = k.getResources().getDisplayMetrics().density;
        HonorGlass.apply(k, kindOf(k), r, capRadius(k, r, dp), dark(k.getContext()), 0, 0, -1);
    }

    static final int TAG_CAP = 0x6c6b0010;

    private static final int TAG_REFRESH = 0x6c6b0012;

    /**
     * SoftKeyView.setBackgroundDrawable hook. Gboard re-skins keys on every refresh; once a key wears
     * our glass, its own fills (the pill-shaped action key, state tints) are refused.
     * @return true to swallow Gboard's background
     */
    static boolean keyBackground(View k, Drawable d) {
        try {
            if (d instanceof Probe || d instanceof KeyDrawable) return false;
            if (k.getTag(TAG_CAP) == null && !(k.getBackground() instanceof Probe)
                    && (HonorGlass.available() || !(k.getBackground() instanceof KeyDrawable))) return false; // not styled yet
            // a glassed key: Gboard clearing it (null) would drop the glass until the guard repaints
            if (!Prefs.b(k.getContext(), Prefs.GLASS_ON)) return false;
            if (HonorGlass.available()) refreshBeforeDraw(k);
            // The root pre-draw guard already strips changed inner fills on the universal path.
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Gboard re-skins the key's inner holders together with the key. A posted runnable runs after
     * the next frame (Choreographer's async frame message jumps the queue), so the stock pill
     * flashed for a frame: strip it in a one-shot pre-draw of the same traversal instead.
     */
    private static void refreshBeforeDraw(final View k) {
        if (k.getTag(TAG_REFRESH) != null) return;
        k.setTag(TAG_REFRESH, Boolean.TRUE);
        final ViewTreeObserver vto = k.getViewTreeObserver();
        vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                try {
                    ViewTreeObserver o = vto.isAlive() ? vto : k.getViewTreeObserver();
                    o.removeOnPreDrawListener(this);
                } catch (Throwable ignored) {}
                k.setTag(TAG_REFRESH, null);
                keyRefreshed(k);
                return true;
            }
        });
        k.invalidate();
    }

    /** After Gboard refreshed a key: its inner holders lose their fills again, labels follow contrast. */
    static void keyRefreshed(View k) {
        try { stripKeyForeground(k); stripInner(k); } catch (Throwable t) { L.e("key refresh", t); }
    }

    /** Gboard paints the action key's pill on an inner holder view, not on the key itself. */
    private static void stripInner(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (GlassSkin.isCard(ch)) continue;                    // a clipboard thumbnail clips to its card
            if (ch.getBackground() != null && !(ch instanceof ImageView) && !(ch instanceof TextView)) ch.setBackground(null);
            stripInner(ch);
        }
    }

    /** The action (enter / search / send) key: Gboard draws it as a solid accent pill. */
    static boolean isAccentKey(View k) {
        String id = idName(k);
        if (id != null && id.endsWith("ime_action")) return true;   // key_pos_ime_action, key_pos_candidates_ime_action
        Object t = k.getTag();
        return t instanceof String && ((String) t).contains("action-key");
    }

    private static final int TAG_CAP_INPUTS = 0x6c6b0053;

    static void styleUniversalLabels(View k, boolean dark) {
        GlassLabels.paintUniversalKey(k, GlassLabels.universalColor(dark));
    }

    static void reconcileUniversalKey(View key, KeyDrawable cap, boolean dark) {
        styleUniversalLabels(key, dark);
        if (cap == null) return;
        if (isCandidate(key)) {
            GlassCandidates.reconcileUniversal(key, cap);
            return;
        }
        if (cap.round) {
            cap.updateAccent(isAccentKey(key) || accentKeys.containsKey(key));
            shiftContent(key, cap.drop);
            return;
        }
        float dp = key.getResources().getDisplayMetrics().density;
        long inputs = GlassGeometry.capInputs(key);
        Object previous = key.getTag(TAG_CAP_INPUTS);
        RectF bounds = (RectF) key.getTag(TAG_CAP);
        if (bounds == null || !(previous instanceof Long) || (Long) previous != inputs) {
            key.setTag(TAG_CAP_INPUTS, inputs);
            RectF measured = capRect(key, dp);
            if (!measured.equals(bounds)) {
                bounds = measured;
                key.setTag(TAG_CAP, bounds);
                cap.refreshCap();
            }
        }
        if (!hintCurrent(key, bounds)) placeHints(key, bounds, dp);
    }

    static void styleKey(View k, boolean honor, boolean keyGlass, boolean dark, float dp, String sig) {
        if (honor && keyGlass && accentKeys.containsKey(k)) return;
        boolean cand = isCandidate(k);
        boolean honorAvailable = HonorGlass.available();
        if (cand && keyGlass && PureWords.wanted(k)) {
            PureWords.style(k, sig, dp);
            if (!honorAvailable) styleUniversalLabels(k, dark);
            return;
        }
        boolean bareHeader = !honorAvailable && inHeader(k) && wideHeaderKey(k);
        TextView label = cand && honorAvailable ? PillContent.label(k) : null;
        String word = PillContent.word(label);
        float[] band = bareHeader ? null : ROW_CY.get(k);
        // the row band (mapped into this key) is part of the look: a language switch that reuses a key
        // view at the same size but in a new row position re-measures its cap
        String ksig = sig + ":" + k.getWidth() + "x" + k.getHeight() + ":" + honor + (bareHeader ? ":bare" : cand ? ":" + word : "")
                + (band != null ? ":r" + Math.round(band[0] - winTop(k)) + "/" + Math.round(band[1]) : "");
        Drawable background = k.getBackground();
        if (!honorAvailable) {
            // Chip rows keep their transparent wrapper as the inner pills change.
            styleUniversalLabels(k, dark);
            if (bareHeader && background instanceof Probe && ((Probe) background).isBare()) {
                styled.put(k, ksig);
                return;
            }
        }
        if (!honorAvailable && keyGlass && cand) {
            KeyDrawable pill = background instanceof KeyDrawable ? (KeyDrawable) background : null;
            if (!ksig.equals(styled.get(k)) || pill == null || pill.dark != dark || pill.dp != dp) {
                stripBackgrounds(k);
                styled.put(k, ksig);
                k.setTag(TAG_CAP, null);
                k.setTag(TAG_CAP_R, null);
                k.setTag(TAG_WORD, null);
                resetHints(k);
                pill = new KeyDrawable(k, dark, dp);
                k.setBackground(pill);
            }
            GlassCandidates.reconcileUniversal(k, pill);
            return;
        }
        if (!honorAvailable && keyGlass && !bareHeader && background instanceof KeyDrawable
                && ((KeyDrawable) background).matches(dark, dp, inHeader(k))) {
            KeyDrawable cap = (KeyDrawable) background;
            if (!ksig.equals(styled.get(k))) {
                styled.put(k, ksig);
                k.setTag(TAG_CAP_INPUTS, null);
                k.setTag(TAG_HINT, null);
            }
            reconcileUniversalKey(k, cap, dark);
            cap.refreshTuning();
            return;
        }
        if (ksig.equals(styled.get(k)) && (background instanceof Probe || background instanceof KeyDrawable)) {
            return;
        }
        styled.put(k, ksig);
        if (honorAvailable) { TextView mt0 = mainText(k); k.setTag(TAG_LBLOBJ, mt0 != null && mt0.getText() != null ? mt0.getText().toString() : null); }
        if (bareHeader) stripKeyForeground(k);
        else stripBackgrounds(k);
        if (!keyGlass || bareHeader) {
            if (honorAvailable) HonorGlass.clear(k);
            else if (bareHeader) shiftContent(k, 0f);
            k.setTag(TAG_WORD, null);
            k.setTag(TAG_CAP_R, null);
            resetHints(k);
            k.setTag(TAG_CAP, null);
            k.setBackground(new Probe(k, null, dp));
            return;
        }
        if (honor && cand) {
            // a pill hugging the word, centred: wide single suggestions and long words included
            if (word.trim().isEmpty()) {
                HonorGlass.clear(k);
                shiftContent(k, 0f);
                k.setTag(TAG_WORD, "");            // the frame guard brings the pill back with the next word
                k.setTag(TAG_CAP, null);
                k.setBackground(new Probe(k, null, 0));
                return;
            }
            candidatePill(k, label, word, dark, dp);
            return;
        }
        if (honor && inHeader(k) && wideHeaderKey(k)) {
            // a chip row inside a header key (clipboard "Screenshot", proactive chips): no round cap
            // at one end; each chip inside gets its own glass pill (headerPills)
            HonorGlass.clear(k);
            k.setTag(TAG_CAP, null);
            k.setTag(TAG_CAP_R, null);
            shiftContent(k, 0f);
            k.setBackground(new Probe(k, null, 0));
            return;
        }
        if (honor && inHeader(k)) {
            // toolbar icon keys (✨, mic, menu...): one round glass button, like the mic accent
            float d = GlassGeometry.roundSize(k.getWidth(), k.getHeight(), dp);
            float drop = headerDrop(dp);
            RectF cap = new RectF((k.getWidth() - d) / 2f, (k.getHeight() - d) / 2f + drop, (k.getWidth() + d) / 2f, (k.getHeight() + d) / 2f + drop);
            shiftContent(k, drop);
            HonorGlass.apply(k, isAccentKey(k) ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY, cap, d / 2f, dark, 0, 0, -1);
            k.setTag(TAG_CAP, cap);
            k.setTag(TAG_CAP_R, d / 2f);
            k.setBackground(new Probe(k, cap, d / 2f));
            return;
        }
        if (honor) {
            RectF cap = capRect(k, dp);
            float radius = Math.min(keyRadiusDp() * dp, cap.height() / 2f);
            HonorGlass.apply(k, isAccentKey(k) ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY, cap, radius, dark, 0, 0, -1);
            k.setTag(TAG_CAP, cap);
            placeHints(k, cap, dp);
            k.setTag(TAG_CAP_R, null);
            k.setBackground(new Probe(k, cap, radius));
        } else {
            k.setTag(TAG_CAP_R, null);
            KeyDrawable kd = new KeyDrawable(k, dark, dp);
            kd.round = inHeader(k);
            if (kd.round) { kd.drop = headerDrop(dp); shiftContent(k, kd.drop); }
            kd.updateAccent(isAccentKey(k) || accentKeys.containsKey(k));
            k.setTag(TAG_CAP_INPUTS, GlassGeometry.capInputs(k));
            RectF ucap = capRect(k, dp);
            k.setTag(TAG_CAP, ucap);   // before attaching: the drawable sizes its cap from it; the merge reads it too
            placeHints(k, ucap, dp);
            if (kd.round) {   // round toolbar button: the merge must see the circle, not the rounded-rect box
                float d = GlassGeometry.roundSize(k.getWidth(), k.getHeight(), dp);
                k.setTag(TAG_CAP, new RectF((k.getWidth() - d) / 2f, (k.getHeight() - d) / 2f + kd.drop,
                        (k.getWidth() + d) / 2f, (k.getHeight() + d) / 2f + kd.drop));
                k.setTag(TAG_CAP_R, d / 2f);
            }
            k.setBackground(kd);
        }
    }

    /**
     * The toolbar / suggestion row sat visually high: the glass slab starts at the top of the header
     * keys, so its icons and pills had the cap inset (5 dp) above them but cap inset + the next row's
     * own inset (10 dp) below. The row's caps and their labels drop a few dp together (a
     * translation of the content: nothing is resized, the keyboard's height and the slab are
     * unchanged, and nothing can be clipped: the caps stay inside their key views).
     */
    static final float HEADER_DROP_DP = 2.5f;

    static float headerDrop(float dp) { return HEADER_DROP_DP * dp; }

    static void shiftContent(View k, float px) {
        if (!(k instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) k;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (Math.abs(ch.getTranslationY() - px) > 0.5f) ch.setTranslationY(px);
        }
    }

    /** Corner radius of a key cap: round buttons (square caps) stay circles, keys get 12 dp. */
    static float capRadius(RectF cap, float dp) {
        // no "square cap = round button" guess: split / tablet letter keys are near-square and
        // turned into circles (right-half "v" on a foldable). Round buttons carry TAG_CAP_R.
        return Math.min(keyRadiusDp() * dp, cap.height() / 2f);
    }

    /** Symbol hints ("show symbols on keys") are on: caps use a tighter corner so they fit. */
    static volatile boolean hintsOn;

    static float keyRadiusDp() {
        return hintsOn ? 9f : 12f;
    }

    static boolean detectHints(ArrayList<View> keys) {
        int seen = 0;
        for (View k : keys) {
            if (!(k instanceof ViewGroup) || isCandidate(k)) continue;
            int texts = 0;
            ArrayList<View> all = new ArrayList<>();
            collectAll((ViewGroup) k, all);
            for (View v : all)
                if (v instanceof TextView && v.getVisibility() == View.VISIBLE && !PureHints.hidden(v) && ((TextView) v).getText() != null
                        && ((TextView) v).getText().length() > 0) texts++;
            if (texts >= 2) return true;
            if (++seen > 30) break;
        }
        return false;
    }

    /** Corner radius stored with a key's cap (pills, circles), else the normal key radius. */
    static final int TAG_CAP_R = 0x6c6b0018;

    static float capRadius(View k, RectF r, float dp) {
        Object t = k != null ? k.getTag(TAG_CAP_R) : null;
        return t instanceof Float ? (Float) t : capRadius(r, dp);
    }

    /**
     * Long-press symbol hints ("show symbols on keys"): Gboard draws them in the corner of the whole
     * key view, outside our inset glass cap (stray marks between keys). Move each one to the top
     * centre of its own cap, above the letter, like the original keyboard. Translation only: positions are recomputed from the untranslated
     * layout every time the key is styled.
     */
    static final int TAG_HINT = 0x6c6b001b;
    private static final int TAG_DROPPED = 0x6c6b0086;       // on a letter this code moved down
    /** Share of the cap's height: where the symbol's middle sits, how far the letter moves down for it. */
    private static final float HINT_AT = 0.18f, LETTER_DROP = 0.11f;

    private static boolean hintLogged;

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

    static void placeHints(View k, RectF cap, float dp) {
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
                float scale = Math.max(0.55f, Math.min(0.75f, (want - cap.top - e) / (size * 0.42f)));   // short keys: smaller, inside the glass
                boolean found = letter == null || want + size * 0.42f * scale <= letter.top + cap.height() * LETTER_DROP;
                float bestDx = mid - (ink.left + ink.right) / 2f, bestDy = want - hintMid;
                hinted = true;
                t.setPivotX((ink.left + ink.right) / 2f - vr.left);
                t.setPivotY(hintMid - vr.top);
                if (Math.abs(t.getScaleX() - scale) > 0.01f) { t.setScaleX(scale); t.setScaleY(scale); }
                if (Math.abs(t.getTranslationX() - bestDx) > 0.5f) t.setTranslationX(bestDx);
                if (Math.abs(t.getTranslationY() - bestDy) > 0.5f) t.setTranslationY(bestDy);
                if (!hintLogged) {
                    hintLogged = true;
                    CharSequence hs = t.getText();          // a layout symbol ("@", "1"); anything longer is not logged
                    L.d("hint '" + (hs != null && Character.codePointCount(hs, 0, hs.length()) == 1 ? hs : "?") + "' ink=" + ink.toShortString() + " letter=" + (letter != null ? letter.toShortString() : "-")
                            + " -> dx=" + bestDx + " dy=" + bestDy + " scale=" + scale + (found ? "" : " (no fit)"));
                }
            }
            if (main != null && !pending) {                 // a key that lost its symbol gets its letter back in the middle
                float drop = hinted ? cap.height() * LETTER_DROP : LetterLevel.of(main);
                boolean moved = drop != 0f;
                if ((moved || main.getTag(TAG_DROPPED) != null) && Math.abs(main.getTranslationY() - drop) > 0.5f) main.setTranslationY(drop);
                main.setTag(TAG_DROPPED, moved ? Boolean.TRUE : null);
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
            k.setTag(TAG_HINT, tries + 1 >= 6 ? hintSig(k, cap) : null);
        } else {
            k.setTag(TAG_HINT_TRIES, null);
            k.setTag(TAG_HINT, hintSig(k, cap));
        }
    }

    static final int TAG_HINT_TRIES = 0x6c6b001d;

    /** Placement key (no allocation to compare): this cap, this letter text object, this corner mode. */
    private static Object[] hintSig(View k, RectF cap) {
        TextView m = mainText(k);
        CharSequence label = m != null ? m.getText() : null;
        if (!HonorGlass.available() && label != null) label = label.toString();
        return new Object[]{cap, label, hintsOn, HonorGlass.available() ? null : GlassGeometry.hintInputs(k), LetterLevel.of(m)};
    }

    static boolean hintCurrent(View k, RectF cap) {
        Object o = k.getTag(TAG_HINT);
        if (!(o instanceof Object[])) return false;
        Object[] a = (Object[]) o;
        TextView m = mainText(k);
        CharSequence label = m != null ? m.getText() : null;
        return a[0] == cap && a[2].equals(hintsOn) && a[4].equals(LetterLevel.of(m)) && (HonorGlass.available() ? a[1] == label
                : android.text.TextUtils.equals((CharSequence) a[1], label) && a[3] instanceof Long && (Long) a[3] == GlassGeometry.hintInputs(k));
    }
}
