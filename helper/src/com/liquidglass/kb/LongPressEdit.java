package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Long-press editing: hold A, C, X, V, Z or Y and a glass shortcut bubble appears next to the
 * accent picker (or above the key when it has none): select all, copy, cut, paste, undo, redo.
 * Slide onto it and let go; Gboard gets a cancel, so no accent or letter is typed. Letting go
 * anywhere else is Gboard's own long-press, untouched.
 */
final class LongPressEdit {
    private LongPressEdit() {}

    private static final long LONG_MS = 330;          // Gboard's default long-press delay is 300 ms

    private static boolean injecting, shown, selected;
    private static int act;
    private static View root, key;
    private static Bubble bubble;
    private static final RectF hit = new RectF();      // bubble, screen coordinates
    private static final RectF picker = new RectF();   // picker bubble, screen coordinates (empty: none)
    private static boolean first;                      // bubble on the picker's left
    private static boolean above;                      // bubble above a full-width picker
    private static View preview;                       // Gboard's key preview (popup) for this key
    private static final java.util.ArrayList<View> hiddenLabels = new java.util.ArrayList<>();
    private static final java.util.ArrayList<Float> hiddenAlpha = new java.util.ArrayList<>();   // each one's own alpha
    private static float keyTop, keyBottom;

    private static final Runnable SHOW = new Runnable() {
        @Override public void run() {
            try { if (root != null && key != null && !shown) show(); } catch (Throwable t) { L.e("long edit show", t); }
        }
    };

    /** Every keyboard touch, before Gboard. true = consumed. */
    static boolean onTouch(View r, MotionEvent ev) {
        if (injecting) return false;
        int a = ev.getActionMasked();
        try {
            if (a == MotionEvent.ACTION_DOWN) {
                reset();
                if (!Prefs.b(r.getContext(), Prefs.LONG_EDIT)) return false;
                View k = Haptics.keyAt(r, ev.getX(), ev.getY());
                int ac = k != null && !GlassCandidates.isCandidate(k) ? Shortcuts.letterAction(k, true) : 0;
                if (ac == 0) return false;
                root = r; key = k; act = ac;
                int[] p = new int[2];
                k.getLocationOnScreen(p);
                keyTop = p[1]; keyBottom = p[1] + k.getHeight();
                r.postDelayed(SHOW, LONG_MS);
                return false;
            }
            if (root == null) return false;
            float sx = ev.getRawX(), sy = ev.getRawY();
            if (a == MotionEvent.ACTION_POINTER_DOWN) { reset(); return false; }   // second finger: typing, not editing
            if (a == MotionEvent.ACTION_MOVE) {
                if (!shown) {
                    if (!onKey(sx, sy)) reset();                                     // slid off before the long press
                    return false;
                }
                boolean sel = wants(sx, sy);
                if (sel != selected) {
                    selected = sel;
                    bubble.setSelected(sel);
                    bubble.invalidate();
                    if (sel) Haptics.fx(root.getContext(), "camera.click_up", true);
                }
                return false;                                                        // Gboard keeps tracking its picker
            }
            if (a == MotionEvent.ACTION_UP) {
                // the lift point decides, not the last move: an UP can land back over an accent with no move between
                boolean take = shown && selected && wants(sx, sy);
                int ac = act;
                View r0 = root;
                if (take) {
                    // Gboard lets go of the key and its picker: no accent, no letter
                    MotionEvent c = MotionEvent.obtain(ev);
                    c.setAction(MotionEvent.ACTION_CANCEL);
                    injecting = true;
                    try { r0.dispatchTouchEvent(c); } finally { injecting = false; c.recycle(); }
                }
                reset();
                if (take) Shortcuts.perform(r0, ac);
                return take;
            }
            if (a == MotionEvent.ACTION_CANCEL) reset();
            return false;
        } catch (Throwable t) {
            L.e("long edit", t);
            reset();
            return false;
        }
    }

    static boolean showing() {
        return shown;
    }

    /** Copy the visible bubble / card bounds for the focus shade. */
    static boolean bubbleRect(RectF out) {
        if (!shown || bubble == null || hit.isEmpty()) return false;
        out.set(hit);
        return true;
    }

    static float bubbleRadius() {
        if (bubble == null || root == null) return 0f;
        float d = Math.min(hit.width(), hit.height());
        return bubble.card ? Math.min(18 * root.getResources().getDisplayMetrics().density, d / 2.4f) : d / 2f;
    }

    /** Glass saw the accent picker (each show and each frame it is up): anchor the bubble to it. */
    static void onPicker(View v) {
        if (root == null || key == null) return;
        try {
            Object tg = v.getTag(0x6c6b0026);
            View b = tg instanceof View ? (View) tg : v;
            if (b.getWidth() == 0 || !b.isShown()) return;
            int[] kp = new int[2];
            RectF r = GlassPopup.pickerPanel(b, null, key);          // where the accents really are
            if (r.equals(picker)) return;
            // a picker still up from the previous key is not ours
            key.getLocationOnScreen(kp);
            float kc = kp[0] + key.getWidth() / 2f, kw = key.getWidth();
            if (kc < r.left - kw || kc > r.right + kw || r.top > keyBottom) return;
            boolean wasCard = picker.isEmpty();
            picker.set(r);
            if (shown && wasCard && selected) { selected = false; bubble.setSelected(false); }
            if (shown) place(); else { root.removeCallbacks(SHOW); show(); }
        } catch (Throwable t) {
            L.e("long edit picker", t);
        }
    }

    /** Glass saw a key preview while a long press may be building: our card takes its place. */
    static void onPreview(View v) {
        if (root == null || key == null) return;
        preview = v;
        if (shown && picker.isEmpty()) place();
    }

    /** The preview bubble of OUR key, in screen coordinates, or null. */
    private static RectF previewRect() {
        if (preview == null) return null;
        Object tg = preview.getTag(0x6c6b0026);
        View b = tg instanceof View ? (View) tg : preview;
        if (b.getWidth() == 0 || !b.isShown()) return null;
        int[] p = new int[2], k = new int[2];
        b.getLocationOnScreen(p);
        key.getLocationOnScreen(k);
        float cx = p[0] + b.getWidth() / 2f;
        if (Math.abs(cx - (k[0] + key.getWidth() / 2f)) > key.getWidth()) return null;   // another key's preview
        if (p[1] > keyBottom) return null;
        return new RectF(p[0], p[1], p[0] + b.getWidth(), p[1] + b.getHeight());
    }

    /** Gboard's letter inside its preview would show through our card: hide it while we are up. */
    private static void hidePreviewLabel() {
        if (preview == null) return;
        Object tg = preview.getTag(0x6c6b0026);
        View b = tg instanceof View ? (View) tg : preview;
        if (!(b instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) b;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getAlpha() > 0f && !hiddenLabels.contains(ch)) { hiddenLabels.add(ch); hiddenAlpha.add(ch.getAlpha()); ch.setAlpha(0f); }
        }
    }

    private static boolean onKey(float sx, float sy) {
        int[] p = new int[2];
        key.getLocationOnScreen(p);
        float m = 6 * key.getResources().getDisplayMetrics().density;
        return sx >= p[0] - m && sx <= p[0] + key.getWidth() + m && sy >= p[1] - m && sy <= p[1] + key.getHeight() + m;
    }

    private static boolean wants(float sx, float sy) {
        float dp = root.getResources().getDisplayMetrics().density;
        if (!picker.isEmpty() && above) {
            return sy < picker.top + 4 * dp && Math.abs(sx - hit.centerX()) < hit.width();
        }
        if (!picker.isEmpty()) {
            // the finger stays on the key row and slides sideways, as it does for the accents
            boolean x = first ? sx <= hit.right + 4 * dp && sx < picker.left + 10 * dp
                              : sx >= hit.left - 4 * dp && sx > picker.right - 10 * dp;
            return x && sy > picker.top - 40 * dp && sy < keyBottom + (keyBottom - keyTop);
        }
        // no picker: the card sits above the key; chosen only once the finger slides up past the
        // key's top edge onto it (a slow tap / resting finger must still type the letter)
        float kh = keyBottom - keyTop;
        return sy < keyTop - kh * 0.15f && sy > hit.top - kh && Math.abs(sx - hit.centerX()) < Math.max(hit.width(), kh);
    }

    private static void show() {
        View rv = root.getRootView();
        if (!(rv instanceof FrameLayout)) return;
        Context c = root.getContext();
        bubble = new Bubble(c, act);
        int d = bubbleSize();
        ((FrameLayout) rv).addView(bubble, new FrameLayout.LayoutParams(d, d, Gravity.TOP | Gravity.LEFT));
        shown = true;
        Focus.on();
        place();
        selected = false;                            // never chosen by a resting finger: slide onto it
        bubble.setSelected(false);
        bubble.setAlpha(0f);
        bubble.setScaleX(0.6f);
        bubble.setScaleY(0.6f);
        bubble.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(new android.view.animation.PathInterpolator(0.34f, 1.56f, 0.64f, 1f)).start();
    }

    private static int bubbleSize() {
        float dp = root.getResources().getDisplayMetrics().density;
        float h = keyBottom - keyTop;
        return (int) Math.max(40 * dp, Math.min(52 * dp, h * 0.85f));
    }

    private static void place() {
        if (bubble == null) return;
        View rv = bubble.getParent() instanceof View ? (View) bubble.getParent() : null;
        if (rv == null) return;
        float dp = root.getResources().getDisplayMetrics().density;
        int d = bubbleSize();
        int[] o = new int[2];
        rv.getLocationOnScreen(o);
        // the window we draw in, in screen pixels: a narrow / offset keyboard window is not the display,
        // and a bubble placed outside it was clipped away while its hit area still took the lift
        float winL = o[0], winR = o[0] + rv.getWidth(), winT = o[1], winB = o[1] + rv.getHeight();
        float x, y;
        int w = d, h = d;
        RectF pv = picker.isEmpty() ? previewRect() : null;
        if (pv != null) {
            // exactly where Gboard's own preview is: our card replaces it
            x = pv.left; y = pv.top; w = Math.round(pv.width()); h = Math.round(pv.height());
            hidePreviewLabel();
        } else if (!picker.isEmpty()) {
            boolean wantFirst = Prefs.b(root.getContext(), Prefs.LONG_EDIT_FIRST);
            float right = picker.right + 6 * dp, left = picker.left - 6 * dp - d;
            boolean fitsL = left >= winL, fitsR = right + d <= winR;
            if (!fitsL && !fitsR) {
                // a full-width picker: above it, at the chosen end
                first = wantFirst;
                x = wantFirst ? picker.left : picker.right - d;
                y = picker.top - d - 6 * dp;
                above = true;
            } else {
                first = wantFirst ? fitsL : !fitsR;                                       // no room: the other side
                x = first ? left : right;
                float row = Math.min(picker.height(), d + 16 * dp);
                y = picker.top + (row - d) / 2f;                                         // level with the first row
                above = false;
            }
        } else {
            first = false;
            int[] p = new int[2];
            key.getLocationOnScreen(p);
            x = p[0] + (key.getWidth() - d) / 2f;
            y = keyTop - d - 6 * dp;                // where Gboard puts its own popup
        }
        bubble.card = picker.isEmpty();
        if (pv == null) {
            x = Math.max(winL + 4 * dp, Math.min(winR - w - 4 * dp, x));
            y = Math.max(winT, Math.min(winB - h, y));
        }
        hit.set(x, y, x + w, y + h);
        ViewGroup.LayoutParams lp = bubble.getLayoutParams();
        if (lp != null && (lp.width != w || lp.height != h)) { lp.width = w; lp.height = h; bubble.setLayoutParams(lp); }
        bubble.setX(x - o[0]);
        bubble.setY(y - o[1]);
        bubble.glass(w, h);
    }

    static void cancel(View keyboard) {
        if (root == keyboard) reset();
    }

    static void expire(View pressed) {
        if (key == pressed) reset();
    }

    private static void reset() {
        if (root != null) root.removeCallbacks(SHOW);
        if (bubble != null) {
            final Bubble b = bubble;
            b.animate().cancel();
            b.animate().alpha(0f).setDuration(120).withEndAction(new Runnable() {
                @Override public void run() { if (b.getParent() instanceof ViewGroup) ((ViewGroup) b.getParent()).removeView(b); }
            }).start();
        }
        bubble = null;
        shown = false;
        selected = false;
        root = null;
        key = null;
        act = 0;
        picker.setEmpty();
        for (int i = 0; i < hiddenLabels.size(); i++) {
            View v = hiddenLabels.get(i);
            if (v.getAlpha() == 0f) v.setAlpha(hiddenAlpha.get(i));   // still our 0: Gboard hasn't set its own since
        }
        hiddenLabels.clear();
        hiddenAlpha.clear();
        preview = null;
    }

    /** The shortcut bubble: glass circle, the action's icon; selected = solid accent, white icon. */
    static final class Bubble extends FrameLayout {
        private final int action;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF r = new RectF();
        private boolean honor;
        boolean card;
        /** The selection: a liquid accent lens (its own glass view, under the icon). */
        private final View lens;

        Bubble(Context c, int action) {
            super(c);
            this.action = action;
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
            setElevation(0f);
            lens = new View(c);
            lens.setVisibility(INVISIBLE);
            addView(lens, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
            setClickable(false);
            setFocusable(false);
        }

        private String glassSig;

        void glass(int w, int h) {
            boolean dark = Glass.dark(getContext());
            String sig = w + "x" + h + card + dark;
            if (sig.equals(glassSig)) return;
            glassSig = sig;
            int d = Math.min(w, h);
            float rr = card ? Math.min(18 * getResources().getDisplayMetrics().density, d / 2.4f) : d / 2f;
            honor = HonorGlass.available()
                    && HonorGlass.apply(this, HonorGlass.Kind.PICKER, new RectF(0, 0, w, h), rr, dark, 0, 0, -1);
            // the same frost as the accent picker: one look for every long-press popup (the keys
            // under it read through sharp otherwise: the system blur behind it only reaches the app)
            if (honor) setBackground(new PickerFrost(new RectF(0, 0, w, h), rr, dark ? 0xe01a1d24 : 0xe0f6f7f9));
            int ls = card ? Math.round(d * 0.78f) : d - Math.round(2 * getResources().getDisplayMetrics().density);
            lens.setLayoutParams(new FrameLayout.LayoutParams(ls, ls, Gravity.CENTER));
            if (!HonorGlass.available()) {
                float dp = getResources().getDisplayMetrics().density;
                setBackground(GlassCaps.KeyDrawable.panel(this, dark, dp, rr));
                GlassCaps.KeyDrawable selected = GlassCaps.KeyDrawable.pill(lens, dark, dp, new RectF(0, 0, ls, ls));
                selected.accent = (0x88 << 24) | (HonorGlass.accent(getContext()) & 0xffffff);
                lens.setBackground(selected);
                return;
            }
            boolean glassLens = HonorGlass.available()
                    && HonorGlass.apply(lens, HonorGlass.Kind.SELECT, new RectF(0, 0, ls, ls), ls / 2f, dark, 0, 0, -1);
            if (!glassLens) {
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                g.setColor((0x88 << 24) | (HonorGlass.accent(getContext()) & 0xffffff));
                g.setStroke(Math.max(1, Math.round(getResources().getDisplayMetrics().density)), 0x80ffffff);
                lens.setBackground(g);
            }
        }

        @Override public void setSelected(boolean s) {
            super.setSelected(s);
            if (lens == null) return;
            lens.setVisibility(s ? VISIBLE : INVISIBLE);
            if (s) {
                lens.setScaleX(0.7f); lens.setScaleY(0.7f);
                lens.animate().scaleX(1f).scaleY(1f).setDuration(180)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.34f, 1.56f, 0.64f, 1f)).start();
            }
        }

        @Override protected void dispatchDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            boolean dark = Glass.dark(getContext());
            float cx = w / 2f, cy = h / 2f, rad = Math.min(w, h) / 2f;
            if (!honor && (HonorGlass.available() || !(getBackground() instanceof GlassCaps.KeyDrawable))) { // Honor material fallback
                fill.setColor(dark ? 0xe62a2d34 : 0xf2f6f7fa);
                if (card) { float rr = Math.min(18 * dp, rad / 1.2f); r.set(1 * dp, 1 * dp, w - 1 * dp, h - 1 * dp); c.drawRoundRect(r, rr, rr, fill); }
                else c.drawCircle(cx, cy, rad - 1 * dp, fill);
            }
            super.dispatchDraw(c);                                   // the selection lens, under the icon
            int col = isSelected() ? 0xffffffff : dark ? 0xffffffff : 0xff111111;
            ink.setColor(col);
            ink.setStrokeWidth(1.8f * dp);
            ink.setPathEffect(null);
            float s = rad * 0.42f;                                 // icon half-size
            path.reset();
            switch (action) {
                case Shortcuts.SELECT_ALL:
                    ink.setPathEffect(new DashPathEffect(new float[]{2.6f * dp, 2.2f * dp}, 0));
                    r.set(cx - s, cy - s, cx + s, cy + s);
                    c.drawRoundRect(r, 2.5f * dp, 2.5f * dp, ink);
                    break;
                case Shortcuts.COPY:
                    r.set(cx - s * 0.55f, cy - s * 0.95f, cx + s * 0.95f, cy + s * 0.55f);
                    c.drawRoundRect(r, 2.5f * dp, 2.5f * dp, ink);
                    path.moveTo(cx - s * 0.95f, cy - s * 0.35f);
                    path.lineTo(cx - s * 0.95f, cy + s * 0.95f);
                    path.lineTo(cx + s * 0.35f, cy + s * 0.95f);
                    c.drawPath(path, ink);
                    break;
                case Shortcuts.PASTE:
                    r.set(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s);
                    c.drawRoundRect(r, 2.5f * dp, 2.5f * dp, ink);
                    r.set(cx - s * 0.38f, cy - s * 1.05f, cx + s * 0.38f, cy - s * 0.6f);
                    fill.setColor(col);
                    c.drawRoundRect(r, 1.5f * dp, 1.5f * dp, fill);
                    break;
                case Shortcuts.CUT: {
                    float cr = s * 0.32f;
                    c.drawCircle(cx - s * 0.5f, cy + s * 0.62f, cr, ink);
                    c.drawCircle(cx + s * 0.5f, cy + s * 0.62f, cr, ink);
                    path.moveTo(cx - s * 0.32f, cy + s * 0.36f);
                    path.lineTo(cx + s * 0.55f, cy - s * 0.95f);
                    path.moveTo(cx + s * 0.32f, cy + s * 0.36f);
                    path.lineTo(cx - s * 0.55f, cy - s * 0.95f);
                    c.drawPath(path, ink);
                    break;
                }
                case Shortcuts.UNDO:
                case Shortcuts.REDO: {
                    boolean redo = action == Shortcuts.REDO;
                    c.save();
                    if (redo) c.scale(-1f, 1f, cx, cy);
                    r.set(cx - s * 0.75f, cy - s * 0.55f, cx + s * 0.95f, cy + s * 0.95f);
                    path.addArc(r, 270f, 200f);                      // the turn back
                    path.moveTo(cx + s * 0.1f, cy - s * 0.55f);
                    path.lineTo(cx - s * 0.75f, cy - s * 0.55f);
                    path.moveTo(cx - s * 0.75f, cy - s * 0.55f);   // arrow head
                    path.lineTo(cx - s * 0.35f, cy - s * 0.95f);
                    path.moveTo(cx - s * 0.75f, cy - s * 0.55f);
                    path.lineTo(cx - s * 0.35f, cy - s * 0.15f);
                    c.drawPath(path, ink);
                    c.restore();
                    break;
                }
            }
        }
    }
}
