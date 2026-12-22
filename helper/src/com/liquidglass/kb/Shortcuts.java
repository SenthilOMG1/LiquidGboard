package com.liquidglass.kb;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

/**
 * Editing actions and the letter -> action mapping used by long-press editing ({@link LongPressEdit}).
 * The mapping is user-editable (Settings › Long-press editing), stored as "a=1,z=2,...".
 * (The old "hold the globe key and slide" gesture was removed: long-press is the one way now.)
 */
final class Shortcuts {
    private Shortcuts() {}

    static final int SELECT_ALL = 1, UNDO = 2, CUT = 3, COPY = 4, PASTE = 5, REDO = 6;
    /** Index = action id. */
    static final String[] NAMES = {"None", "Select all", "Undo", "Cut", "Copy", "Paste", "Redo"};
    static final String DEFAULT_MAP = "a=1,c=4,x=3,v=5,z=2,y=6";

    /** A key held by a shortcut gesture (Goo's watchdog must not release it). None any more. */
    static boolean holds(View k) {
        return false;
    }

    /** Letter -> action, in the user's order. */
    private static String lastStr;
    private static java.util.LinkedHashMap<Character, Integer> lastMap;

    /** Letter -> action (a fresh copy: callers may edit it). */
    static java.util.LinkedHashMap<Character, Integer> map(Context c) {
        return new java.util.LinkedHashMap<>(parsed(c));
    }

    /** Cached parse for the touch path (do not modify). */
    private static java.util.LinkedHashMap<Character, Integer> parsed(Context c) {
        String s = Prefs.s(c, Prefs.LONG_EDIT_MAP, DEFAULT_MAP);
        if (s.equals(lastStr) && lastMap != null) return lastMap;
        java.util.LinkedHashMap<Character, Integer> m = new java.util.LinkedHashMap<>();
        for (String part : s.split(",")) {
            int eq = part.indexOf('=');
            if (eq != 1) continue;
            char ch = Character.toLowerCase(part.charAt(0));
            try {
                int a = Integer.parseInt(part.substring(2).trim());
                if (a > 0 && a < NAMES.length && Character.isLetter(ch)) m.put(ch, a);
            } catch (NumberFormatException ignored) {}
        }
        lastMap = m;
        lastStr = s;
        return m;
    }

    static String encode(java.util.Map<Character, Integer> m) {
        StringBuilder b = new StringBuilder();
        for (java.util.Map.Entry<Character, Integer> e : m.entrySet()) {
            if (b.length() > 0) b.append(',');
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    /** The action mapped to this key's letter, or 0. */
    static int letterAction(View k, boolean useMap) {
        TextView t = mainLabel(k);
        if (t == null || t.getText() == null || t.getText().length() != 1) return 0;
        char ch = Character.toLowerCase(t.getText().charAt(0));
        if (!Character.isLetter(ch)) return 0;
        Integer a = parsed(k.getContext()).get(ch);
        return a != null ? a : 0;
    }

    private static TextView mainLabel(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (!(v instanceof android.view.ViewGroup)) return null;
        TextView best = null;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            TextView t = mainLabel(g.getChildAt(i));
            if (t != null && t.getVisibility() == View.VISIBLE && t.getText() != null && t.getText().length() > 0 && (best == null || t.getTextSize() > best.getTextSize())) best = t;
        }
        return best;
    }

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * Run an editing shortcut for the field the finger let go over. Not inside the touch event: copy and
     * cut wait on the app (selection, text), and a slow editor stalled the whole release. It runs right
     * after, only if the same field is still connected.
     */
    static void perform(View root, int act) {
        final InputMethodService ims = GlassWindow.ims(root.getContext());
        final InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
        if (ic == null) return;
        final Context c = root.getContext();
        MAIN.post(() -> {
            if (ims.getCurrentInputConnection() != ic) { L.d("editing shortcut " + act + ": field changed, dropped"); return; }
            try { perform0(c, ims, ic, act); }
            catch (Throwable t) { L.d("editing shortcut " + act + " failed: " + t.getClass().getSimpleName()); }   // the message could quote the text
        });
    }

    /** A password / PIN field. */
    private static boolean secret(InputMethodService ims) {
        android.view.inputmethod.EditorInfo ei = ims.getCurrentInputEditorInfo();
        if (ei == null) return true;
        int t = ei.inputType, cls = t & android.text.InputType.TYPE_MASK_CLASS, var = t & android.text.InputType.TYPE_MASK_VARIATION;
        if (cls == android.text.InputType.TYPE_CLASS_TEXT)
            return var == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD || var == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    || var == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        return cls == android.text.InputType.TYPE_CLASS_NUMBER && var == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }

    /** What the app told us about the field: whether something is selected, and its extraction if we asked. */
    private static final class Field {
        Boolean selected;                                     // null: the app can't tell
        android.view.inputmethod.ExtractedText et;            // kept so copyAll doesn't ask again
    }

    private static Field field(InputConnection ic) {
        Field f = new Field();
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null) { f.selected = sel.length() > 0; return f; }
        f.et = ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
        if (f.et != null) f.selected = f.et.selectionStart != f.et.selectionEnd;
        return f;
    }

    private static void perform0(Context ctx, InputMethodService ims, InputConnection ic, int act) {
        switch (act) {
            case SELECT_ALL: ic.performContextMenuAction(android.R.id.selectAll); break;
            case CUT:
            case COPY: {
                // nothing selected: the whole field (copying "nothing" looked like the shortcut did nothing)
                Field f = field(ic);
                Boolean has = f.selected;
                if (has != null && !has && secret(ims)) break;   // never put a password on the clipboard
                if (has == null) {
                    // unknown: the app's own action (never select-all + cut blind)
                    ic.performContextMenuAction(act == CUT ? android.R.id.cut : android.R.id.copy);
                } else if (!has) {
                    if (act == CUT) { ic.performContextMenuAction(android.R.id.selectAll); ic.performContextMenuAction(android.R.id.cut); }
                    else copyAll(ctx, ic, f.et);
                } else {
                    ic.performContextMenuAction(act == CUT ? android.R.id.cut : android.R.id.copy);
                }
                break;
            }
            case PASTE: ic.performContextMenuAction(android.R.id.paste); break;
            case UNDO: ctrlZ(ic, false); break;
            case REDO: ctrlZ(ic, true); break;   // Ctrl+Shift+Z: the framework's redo
        }
        Haptics.fx(ctx, "camera.click_up", true);
        L.d("editing shortcut " + act);
    }

    /** What we put on the clipboard ourselves (binder transaction limit); longer goes through the app. */
    private static final int CLIP_MAX = 200000, AROUND = 100000;

    /**
     * Copy the field's whole text without moving the cursor. When we can see the whole field and it is
     * small enough, we copy it ourselves. Otherwise (the app gave us only a window of it, or it is too
     * long for us to carry) the app's own select-all + copy does it, and the cursor goes back. Before,
     * a long field was cut to 200,000 characters without a word.
     */
    private static void copyAll(Context c, InputConnection ic, android.view.inputmethod.ExtractedText et) {
        if (et == null) et = ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
        CharSequence all = null;
        int cursor = -1;                                          // where to put the cursor back, -1: unknown
        if (et != null && et.text != null) {
            cursor = et.startOffset + et.selectionStart;
            if (et.startOffset == 0 && et.text.length() <= CLIP_MAX) all = et.text;   // a window from 0 is the field (no size hint asked)
        } else {
            CharSequence b = ic.getTextBeforeCursor(AROUND, 0), a = ic.getTextAfterCursor(AROUND, 0);
            if (b != null && a != null && b.length() < AROUND && a.length() < AROUND) {   // both ends reached: the whole field
                all = b.toString() + a;
                cursor = b.length();
            } else if (b != null && b.length() < AROUND) cursor = b.length();
        }
        if (all != null) {
            if (all.length() == 0) return;
            android.content.ClipboardManager cm = (android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("text", all));
            return;
        }
        // the app's own copy of everything; the cursor goes back where it was (if we know where)
        ic.beginBatchEdit();
        try {
            ic.performContextMenuAction(android.R.id.selectAll);
            ic.performContextMenuAction(android.R.id.copy);
            if (cursor >= 0) ic.setSelection(cursor, cursor);
        } finally {
            ic.endBatchEdit();
        }
        L.d("copy all: whole field through the app" + (cursor < 0 ? " (cursor position unknown, left selected)" : ""));
    }

    private static void ctrlZ(InputConnection ic, boolean shift) {
        long now = SystemClock.uptimeMillis();
        int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON | (shift ? KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON : 0);
        ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta));
        ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta));
    }
}
