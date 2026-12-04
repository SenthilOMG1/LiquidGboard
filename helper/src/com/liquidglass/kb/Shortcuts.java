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

    static void perform(View root, int act) {
        try { perform0(root, act); } catch (Throwable t) { L.e("editing shortcut " + act, t); }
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

    /** true / false, or null when the app can't tell us. */
    private static Boolean hasSelection(InputConnection ic) {
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null) return sel.length() > 0;
        android.view.inputmethod.ExtractedText et = ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
        if (et != null) return et.selectionStart != et.selectionEnd;
        return null;
    }

    private static void perform0(View root, int act) {
        InputMethodService ims = GlassWindow.ims(root.getContext());
        InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
        if (ic == null) return;
        switch (act) {
            case SELECT_ALL: ic.performContextMenuAction(android.R.id.selectAll); break;
            case CUT:
            case COPY: {
                // nothing selected: the whole field (copying "nothing" looked like the shortcut did nothing)
                Boolean has = hasSelection(ic);
                if (has != null && !has && secret(ims)) break;   // never put a password on the clipboard
                if (has == null) {
                    // unknown: the app's own action (never select-all + cut blind)
                    ic.performContextMenuAction(act == CUT ? android.R.id.cut : android.R.id.copy);
                } else if (!has) {
                    if (act == CUT) { ic.performContextMenuAction(android.R.id.selectAll); ic.performContextMenuAction(android.R.id.cut); }
                    else copyAll(root.getContext(), ic);
                } else {
                    ic.performContextMenuAction(act == CUT ? android.R.id.cut : android.R.id.copy);
                }
                break;
            }
            case PASTE: ic.performContextMenuAction(android.R.id.paste); break;
            case UNDO: ctrlZ(ic, false); break;
            case REDO: ctrlZ(ic, true); break;   // Ctrl+Shift+Z: the framework's redo
        }
        Haptics.fx(root.getContext(), "camera.click_up", true);
        L.d("editing shortcut " + act);
    }

    /** Copy the field's whole text without moving the cursor or the selection. */
    private static void copyAll(Context c, InputConnection ic) {
        CharSequence all = null;
        android.view.inputmethod.ExtractedText et = ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
        if (et != null && et.text != null) all = et.text;
        if (all == null) {
            CharSequence b = ic.getTextBeforeCursor(100000, 0), a = ic.getTextAfterCursor(100000, 0);
            all = (b != null ? b.toString() : "") + (a != null ? a.toString() : "");
        }
        if (all.length() == 0) return;
        if (all.length() > 200000) all = all.subSequence(0, 200000);   // binder limit for the clipboard
        android.content.ClipboardManager cm = (android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("text", all));
    }

    private static void ctrlZ(InputConnection ic, boolean shift) {
        long now = SystemClock.uptimeMillis();
        int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON | (shift ? KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON : 0);
        ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta));
        ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta));
    }
}
