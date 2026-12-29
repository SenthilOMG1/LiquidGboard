package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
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

/**
 * Pure mode, part 10: while Gboard has no words to suggest, the bar offers the words this user starts messages
 * with ({@link PureOpeners}, when switched on and the box is empty), otherwise the language's punctuation, which
 * has no key of its own in Pure mode. No word is ever made up here.
 *
 * Drawn over Gboard's strip, which knows nothing of it: touches come through {@link #onTouch}.
 */
final class PureIdle extends View {
    /** Gboard empties the strip for a moment between two words: the marks must not flash up then. */
    private static final long EMPTY_MS = 700;
    private static final long ANSWER_MS = 250, AGAIN_MS = 1500;

    private static WeakReference<PureIdle> ref;
    private static long emptySince;
    private static boolean ours;                             // the finger now down began on a mark

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LightGlass glass = new LightGlass();
    private final android.graphics.RectF press = new android.graphics.RectF();
    private final float dp;
    private int down = -1;
    private String[] cells = {};
    private boolean words, asking;                           // words: the cells are first words, not marks
    private int asked;
    private EditorInfo box;

    private PureIdle(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        light.setColor(0xffffffff);
        setAlpha(0f);
        setContentDescription("Punctuation");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);   // the symbols page has the same marks as real keys
    }

    /** Before every frame. {@code empty}: the bar is open and has nothing of Gboard's in it. {@code fresh}: the box just opened. */
    static void sync(ViewGroup strip, boolean open, boolean empty, boolean fresh) {
        PureIdle v = ref != null ? ref.get() : null;
        if (v != null && (strip == null || v.getParent() != strip)) { drop(v); v = null; }
        if (strip == null) return;
        long now = SystemClock.uptimeMillis();
        if (!open || !empty) {
            emptySince = 0;
            if (v != null) v.show(false);
            return;
        }
        if (emptySince == 0) emptySince = fresh ? now - EMPTY_MS : now;
        boolean opening = fresh;
        long empties = now - emptySince;
        if (empties < EMPTY_MS) { strip.postInvalidateDelayed(EMPTY_MS / 4); return; }
        if (v == null) {
            v = new PureIdle(strip.getContext());
            strip.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref = new WeakReference<>(v);
        }
        EditorInfo e = PureOpeners.box(v.getContext());
        if (!v.asking && (!v.shown || v.box != e)) { opening |= v.box != e; v.box = e; v.ask(opening); }
    }

    static boolean showing() {
        PureIdle v = ref != null ? ref.get() : null;
        return v != null && v.shown;
    }

    /** The text after a touch, null when unknown: first words are for an empty box only. */
    static void typed(String text) {
        PureIdle v = ref != null ? ref.get() : null;
        if (v != null && v.shown && !v.asking && text != null && text.isEmpty() != v.words) v.ask(false);
    }

    /** Fills the bar as soon as it is known whether the box is empty; the marks if the app takes too long to say. */
    private void ask(boolean fresh) {
        int n = ++asked;
        asking = true;
        PureOpeners.ask(getContext(), language(getContext()), fresh, (w, empty) -> {
            if (n != asked) return;
            asking = false;
            fill(w);
            // sending a message empties the box without a word to the keyboard: look again while the marks are up
            if (w != null || !PureOpeners.on(getContext())) return;
            postDelayed(() -> { if (n == asked && shown && isShown()) ask(false); }, AGAIN_MS);
        });
        if (asking) postDelayed(() -> { if (n == asked && asking && !shown) fill(null); }, ANSWER_MS);
    }

    private void fill(String[] w) {
        if (emptySince == 0) return;                         // Gboard has words by now
        boolean mine = w != null && w.length > 0;
        String[] next = mine ? w : PureMarks.of(language(getContext()));
        if (down < 0 && !java.util.Arrays.equals(next, cells)) { cells = next; words = mine; invalidate(); }
        show(true);
    }

    private static void drop(PureIdle v) {
        ref = null;
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    static boolean is(View v) { return v instanceof PureIdle; }

    private boolean shown;

    private void show(boolean on) {
        if (shown == on) return;
        shown = on;
        down = -1;
        if (!on) { asked++; asking = false; }
        animate().cancel();
        if (on) animate().alpha(1f).setDuration(120).start();
        else setAlpha(0f);                                   // a word is there now: never two texts on top of each other
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        int color = GlassLabels.labelColor(getContext());
        if (color == 0) color = GlassLabels.universalColor(Glass.dark(getContext()));
        text.setColor(color);
        if (GlassLabels.shaded(getContext())) text.setShadowLayer(GlassLabels.SHADE_DP * dp, 0f, 0f, GlassLabels.SHADE);
        else text.clearShadowLayer();
        if (cells.length == 0) return;
        float size = (words ? 18 : 22) * getResources().getDisplayMetrics().scaledDensity;
        float w = getWidth() / (float) cells.length, cy = getHeight() / 2f + GlassStyle.headerDrop(dp);
        for (int i = 0; i < cells.length; i++) {
            if (i == down) {
                float h = Math.max(0f, Math.min(getHeight() - 12 * dp, 40 * dp)) / 2f;
                press.set(i * w + 4 * dp, cy - h, (i + 1) * w - 4 * dp, cy + h);
                if (!glass.draw(c, press, h, dp, 0.14f, 1f)) {
                    light.setAlpha(0x2e);
                    press.inset(2 * dp, 0);
                    c.drawRoundRect(press, h, h, light);
                }
            }
            text.setTextSize(size);
            float room = w - 16 * dp, wide = text.measureText(cells[i]);
            if (wide > room) text.setTextSize(size * room / wide);
            if (words && i > 0) {
                light.setAlpha(0x59);
                c.drawRect(i * w - dp / 2, cy - 10 * dp, i * w + dp / 2, cy + 10 * dp, light);
            }
            c.drawText(cells[i], (i + 0.5f) * w, cy - (text.ascent() + text.descent()) / 2f, text);
        }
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

    /** True: this gesture began on one of the marks. */
    static boolean onTouch(View root, MotionEvent e) {
        PureIdle v = ref != null ? ref.get() : null;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) ours = false;
        if (v == null || !v.shown || !v.isShown()) {         // gone under the finger: the rest of the gesture is still not Gboard's
            if (v != null) v.down = -1;
            return ours;
        }
        int[] r = new int[2], p = new int[2];
        root.getLocationInWindow(r);
        v.getLocationInWindow(p);
        float x = e.getX() + r[0] - p[0], y = e.getY() + r[1] - p[1];
        if (a == MotionEvent.ACTION_DOWN) {
            if (x < 0 || y < 0 || x >= v.getWidth() || y >= v.getHeight()) return false;
            v.down = (int) (x * v.cells.length / v.getWidth());
            ours = true;
            Haptics.pick(v.getContext());
            v.invalidate();
            return true;
        }
        if (v.down < 0) return ours;
        if (a == MotionEvent.ACTION_MOVE) return true;
        int mark = v.down;
        v.down = -1;
        v.invalidate();
        boolean still = y > -v.getHeight() && y < v.getHeight() * 1.5f && (int) Math.floor(x * v.cells.length / v.getWidth()) == mark;
        if (a == MotionEvent.ACTION_UP && still) type(v.getContext(), v.cells[mark], v.words);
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

    /** Swallows the space Gboard put after a word: "hello ," is never what anyone meant. */
    private static void type(Context c, String s, boolean word) {
        InputMethodService ims = GlassWindow.ims(c);
        InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
        if (ic == null) return;
        if (word) { ic.commitText(s + " ", 1); return; }
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            CharSequence before = ic.getTextBeforeCursor(2, 0);
            boolean gap = before != null && before.length() == 2 && before.charAt(1) == ' ' && Character.isLetterOrDigit(before.charAt(0));
            if (gap) ic.deleteSurroundingText(1, 0);
            ic.commitText(gap ? s + " " : s, 1);
        } finally {
            ic.endBatchEdit();
        }
    }
}
