package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/**
 * Pure mode, part 10: while the text box is empty and Gboard has no words to suggest, the bar offers the words this
 * user starts messages with ({@link PureOpeners}, when switched on). Until it knows enough of them the bar shows
 * nothing but its lines ({@link PureLines}). No word is ever made up here.
 *
 * Drawn over Gboard's strip, which knows nothing of it: touches come through {@link #onTouch}.
 */
final class PureIdle extends View {
    /** Gboard empties the strip for a moment between two words: the first words must not flash up then. */
    private static final long EMPTY_MS = 700;
    private static final long AGAIN_MS = 1500, FADE_MS = 120;
    private static final String[] NONE = {};

    private static WeakReference<PureIdle> ref;
    private static long emptySince;
    private static boolean ours;                             // the finger now down began on a word

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LightGlass glass = new LightGlass();
    private final Paint.FontMetricsInt line = new Paint.FontMetricsInt();
    private final RectF press = new RectF();
    private final float dp;
    private int down = -1;
    private String[] words = NONE;
    private boolean on, asking;                              // on: the bar is ours for now, with or without words
    private int asked;
    private EditorInfo box;

    private PureIdle(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        light.setColor(0xffffffff);
        setAlpha(0f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);   // a shortcut for typing the same words on the keys
    }

    /** Before every frame. {@code empty}: the bar is open and has nothing of Gboard's in it. {@code fresh}: the box just opened. */
    static void sync(ViewGroup strip, boolean open, boolean empty, boolean fresh) {
        PureIdle v = ref != null ? ref.get() : null;
        if (v != null && (strip == null || v.getParent() != strip)) { drop(v); v = null; }
        if (strip == null) return;
        long now = SystemClock.uptimeMillis();
        if (!open || !empty) {
            emptySince = 0;
            if (v != null) v.off();
            return;
        }
        if (emptySince == 0) emptySince = fresh ? now - EMPTY_MS : now;
        boolean opening = fresh;
        if (now - emptySince < EMPTY_MS) { strip.postInvalidateDelayed(EMPTY_MS / 4); return; }
        if (v == null) {
            v = new PureIdle(strip.getContext());
            strip.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref = new WeakReference<>(v);
        }
        EditorInfo e = PureOpeners.box(v.getContext());
        if (!v.asking && (!v.on || v.box != e)) { opening |= v.box != e; v.box = e; v.ask(opening); }
    }

    static boolean showing() {
        PureIdle v = ref != null ? ref.get() : null;
        return v != null && v.on;
    }

    /** The text after a touch, null when unknown: first words are for an empty box only. */
    static void typed(String text) {
        PureIdle v = ref != null ? ref.get() : null;
        if (v != null && v.on && !v.asking && text != null && text.isEmpty() != v.words.length > 0) v.ask(false);
    }

    /** Fills the bar as soon as it is known that the box is empty. */
    private void ask(boolean fresh) {
        int n = ++asked;
        asking = true;
        PureOpeners.ask(getContext(), language(getContext()), fresh, (w, empty) -> {
            if (n != asked) return;
            asking = false;
            fill(w);
            // sending a message empties the box without a word to the keyboard: look again while the bar has nothing
            if (w != null || !PureOpeners.on(getContext())) return;
            postDelayed(() -> { if (n == asked && on && isShown()) ask(false); }, AGAIN_MS);
        });
    }

    private void fill(String[] w) {
        if (emptySince == 0) return;                         // Gboard has words by now
        on = true;
        String[] next = w != null ? w : NONE;
        if (down >= 0 || Arrays.equals(next, words) && getAlpha() > 0f) return;
        words = next;
        animate().cancel();
        setAlpha(0f);
        if (next.length > 0) animate().alpha(1f).setDuration(FADE_MS).start();
        invalidate();
    }

    /** At once: a word of Gboard's is there now, and two texts must never lie on top of each other. */
    private void off() {
        if (!on) return;
        on = asking = false;
        asked++;
        down = -1;
        animate().cancel();
        setAlpha(0f);
    }

    private static void drop(PureIdle v) {
        ref = null;
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    static boolean is(View v) { return v instanceof PureIdle; }

    @Override protected void onDraw(Canvas c) {
        if (words.length == 0) return;
        int color = GlassLabels.labelColor(getContext());
        if (color == 0) color = GlassLabels.universalColor(Glass.dark(getContext()));
        text.setColor(color);
        if (GlassLabels.shaded(getContext())) text.setShadowLayer(GlassLabels.SHADE_DP * dp, 0f, 0f, GlassLabels.SHADE);
        else text.clearShadowLayer();
        float size = 18 * getResources().getDisplayMetrics().scaledDensity;
        int[] places = PureLines.places((ViewGroup) getParent());
        float w = places[1], cy = getHeight() / 2f + GlassStyle.headerDrop(dp);
        for (int i = 0; i < words.length; i++) {
            float left = places[0] + i * w;
            if (i == down) light(c, left, w, cy);
            text.setTextSize(size);
            float room = w - 16 * dp, wide = text.measureText(words[i]);
            if (wide > room) text.setTextSize(size * room / wide);
            text.getFontMetricsInt(line);                     // the line with its padding: where Gboard's own labels put the letters
            c.drawText(words[i], left + w / 2f, Math.round(cy - (line.top + line.bottom) / 2f), text);
        }
    }

    /** Under a pressed word. */
    private void light(Canvas c, float left, float w, float cy) {
        float h = Math.max(0f, Math.min(getHeight() - 12 * dp, 40 * dp)) / 2f;
        press.set(left + 4 * dp, cy - h, left + w - 4 * dp, cy + h);
        if (glass.draw(c, press, h, dp, 0.14f, 1f)) return;
        light.setAlpha(0x2e);
        press.inset(2 * dp, 0);
        c.drawRoundRect(press, h, h, light);
    }

    /** The word whose place is at {@code x}: the first and the last reach to the bar's ends. */
    private int at(float x) {
        int[] places = PureLines.places((ViewGroup) getParent());
        return Math.max(0, Math.min(words.length - 1, (int) ((x - places[0]) / Math.max(1, places[1]))));
    }

    /** The gesture going on, or the last one, began on one of the words. */
    static boolean touched() { return ours; }

    /** Lets go of the pressed word without typing it. */
    static void release() {
        PureIdle v = ref != null ? ref.get() : null;
        if (v == null || v.down < 0) return;
        v.down = -1;
        v.invalidate();
    }

    /** True: this gesture began on one of the words. */
    static boolean onTouch(View root, MotionEvent e) {
        PureIdle v = ref != null ? ref.get() : null;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) ours = false;
        if (v == null || !v.on || !v.isShown()) {            // gone under the finger: the rest of the gesture is still not Gboard's
            if (v != null) v.down = -1;
            return ours;
        }
        int[] r = new int[2], p = new int[2];
        root.getLocationInWindow(r);
        v.getLocationInWindow(p);
        float x = e.getX() + r[0] - p[0], y = e.getY() + r[1] - p[1];
        if (a == MotionEvent.ACTION_DOWN) {
            if (v.words.length == 0 || x < 0 || y < 0 || x >= v.getWidth() || y >= v.getHeight()) return false;
            v.down = v.at(x);
            ours = true;
            Haptics.pick(v.getContext());
            v.invalidate();
            return true;
        }
        if (v.down < 0) return ours;
        if (a == MotionEvent.ACTION_MOVE) return true;
        int word = v.down;
        release();
        boolean still = y > -v.getHeight() && y < v.getHeight() * 1.5f && x >= 0 && x < v.getWidth() && v.at(x) == word;
        if (a == MotionEvent.ACTION_UP && still) type(v.getContext(), v.words[word]);
        return true;
    }

    static String language(Context c) {
        try {
            InputMethodManager imm = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
            InputMethodSubtype t = imm != null ? imm.getCurrentInputMethodSubtype() : null;
            String tag = t == null ? "" : !t.getLanguageTag().isEmpty() ? t.getLanguageTag() : t.getLocale();
            int cut = tag.replace('_', '-').indexOf('-');
            return (cut > 0 ? tag.substring(0, cut) : tag).toLowerCase(java.util.Locale.ROOT);
        } catch (Throwable e) {
            return "";
        }
    }

    private static void type(Context c, String word) {
        InputMethodService ims = GlassWindow.ims(c);
        InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
        if (ic != null) ic.commitText(word + " ", 1);
    }
}
