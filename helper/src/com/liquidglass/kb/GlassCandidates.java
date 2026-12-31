package com.liquidglass.kb;

import static com.liquidglass.kb.GlassCaps.Probe;
import static com.liquidglass.kb.GlassHeader.inHeader;
import static com.liquidglass.kb.GlassLabels.firstText;
import static com.liquidglass.kb.GlassStyle.TAG_CAP;
import static com.liquidglass.kb.GlassStyle.TAG_CAP_R;
import static com.liquidglass.kb.GlassStyle.headerDrop;
import static com.liquidglass.kb.GlassStyle.shiftContent;

import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

final class GlassCandidates {
    private GlassCandidates() {}

    /** Suggestion-strip cell inside Gboard’s candidates holder or header keyboard. */
    static boolean isCandidate(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            String n = p.getClass().getName();
            if (n.contains("ReadingText")) return false;   // number-pad operator column: real keys
            if (n.contains("CandidatesHolder")) return true;
        }
        // Gboard can also put anonymous text keys in the header keyboard.
        return v.getId() == View.NO_ID && v.getClass().getName().endsWith("SoftKeyView")
                && !HonorGlass.available() && inHeader(v) && firstText(v) != null;
    }

    static final int TAG_WORD = 0x6c6b001c;

    static void reconcileUniversal(View key, GlassCaps.KeyDrawable pill) {
        TextView label = PillContent.label(key);
        String word = PillContent.word(label);
        if (word.equals(key.getTag(TAG_WORD))) return;
        key.setTag(TAG_WORD, word);
        if (key instanceof ViewGroup) WordLines.hide((ViewGroup) key);
        if (word.trim().isEmpty()) {
            pill.setPill(new RectF());
            key.setTag(TAG_CAP, null);
            key.setTag(TAG_CAP_R, null);
            return;
        }
        float dp = key.getResources().getDisplayMetrics().density;
        float width = Math.max(0, Math.min(key.getWidth() - 8 * dp,
                Math.max(label.getPaint().measureText(word) + 36 * dp, 64 * dp)));
        float drop = inHeader(key) ? headerDrop(dp) : 0f;
        float cx = key.getWidth() / 2f, cy = key.getHeight() / 2f + drop;
        float[] box = WordRoom.of(key, label, word, cy, drop, dp);
        float height = Math.max(0, box[0]);
        shiftContent(key, box[1]);
        RectF shape = new RectF(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f);
        pill.setPill(shape);
        // like Honor's candidatePill: the pill's box + radius are what the liquid merge reads
        key.setTag(TAG_CAP, new RectF(shape));
        key.setTag(TAG_CAP_R, Math.min(width, height) / 2f);
    }

    /** Honor suggestion pill hugging its word (re-run from the frame guard when the word changes). */
    static void candidatePill(View k, TextView label, String word, boolean dark, float dp) {
        k.setTag(TAG_WORD, word);
        if (k instanceof ViewGroup) WordLines.hide((ViewGroup) k);
        if (word.trim().isEmpty()) {
            HonorGlass.clear(k);
            k.setTag(TAG_CAP, null);
            k.setBackground(new Probe(k, null, 0));
            return;
        }
        float tw = label.getPaint().measureText(word) + 36 * dp;
        float w = Math.min(k.getWidth() - 8 * dp, Math.max(tw, 64 * dp));
        float drop = inHeader(k) ? headerDrop(dp) : 0f;
        float[] box = WordRoom.of(k, label, word, k.getHeight() / 2f + drop, drop, dp);
        float h = Math.max(8 * dp, box[0]);
        RectF cap = new RectF((k.getWidth() - w) / 2f, (k.getHeight() - h) / 2f + drop, (k.getWidth() + w) / 2f, (k.getHeight() + h) / 2f + drop);
        if (box[1] != 0f) shiftContent(k, box[1]);
        HonorGlass.apply(k, HonorGlass.Kind.KEY, cap, h / 2f, dark, 0, 0, -1);
        k.setTag(TAG_CAP, cap);
        k.setTag(TAG_CAP_R, h / 2f);
        k.setBackground(new Probe(k, cap, h / 2f));
    }
}
