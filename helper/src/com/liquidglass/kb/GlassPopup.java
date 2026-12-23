package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.TAG_DONE;
import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.dump;
import static com.liquidglass.kb.Glass.dumpedRoots;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.styled;
import static com.liquidglass.kb.GlassBody.lastPanel;
import static com.liquidglass.kb.GlassCaps.KeyDrawable;
import static com.liquidglass.kb.GlassGeometry.capRect;
import static com.liquidglass.kb.GlassLabels.paintLabels;
import static com.liquidglass.kb.GlassSkin.stripBackgrounds;
import static com.liquidglass.kb.GlassStyle.capRadius;
import static com.liquidglass.kb.GlassWindow.makeWindowTranslucent;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

final class GlassPopup {
    private GlassPopup() {}

    private static final int TAG_POPUP_LABEL_STYLE = 0x6c6b0056;

    /** Key preview bubbles, long-press accent pickers and other Gboard popups. */
    static void popup(final View v) {
        try {
            L.init(v.getContext());
            if (!Prefs.b(v.getContext(), Prefs.GLASS_ON) || !Prefs.b(v.getContext(), Prefs.POPUP_GLASS)) return;
            v.post(new Runnable() {
                @Override public void run() {
                    try { stylePopup(v); } catch (Throwable t) { L.e("popup failed", t); }
                }
            });
            if (v.getTag(TAG_DONE + 12) != null) return;
            PopupObserver observer = new PopupObserver(v);
            v.setTag(TAG_DONE + 12, observer);
            v.addOnAttachStateChangeListener(observer);
            if (v.isAttachedToWindow()) observer.onViewAttachedToWindow(v);
            v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View x, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                    if (r - l != or - ol || b - t != ob - ot) {
                        try { stylePopup(v); } catch (Throwable e) { L.e("popup relayout failed", e); }
                    }
                }
            });
        } catch (Throwable t) {
            L.e("popup hook failed", t);
        }
    }

    private static final class PopupObserver implements ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener {
        private final View view;
        private ViewTreeObserver tree;
        private Object visToken;
        private boolean showing;

        PopupObserver(View view) { this.view = view; }

        @Override public void onViewAttachedToWindow(View v) {
            if (!HonorGlass.available()) UniversalSurface.watch(v);
            ViewTreeObserver now = v.getViewTreeObserver();
            if (tree == now && now.isAlive()) return;              // already registered on this window
            tree = now;
            tree.addOnPreDrawListener(this);
            visToken = WindowWatch.add(tree, v, vis -> { if (vis != View.VISIBLE) exit(); });
        }

        @Override public void onViewDetachedFromWindow(View v) {
            if (tree != null && tree.isAlive()) {
                tree.removeOnPreDrawListener(this);
                WindowWatch.remove(tree, visToken);
            }
            tree = null;
            visToken = null;
            exit();
        }

        private void exit() {
            UnderPopup.clear(view);
            Object labels = view.getTag(TAG_POPUP_LABEL_STYLE);
            if (labels instanceof GlassPopupLabels) ((GlassPopupLabels) labels).reconcile(view, 0, false);
            Object target = view.getTag(0x6c6b0026);
            if (target instanceof View) {
                View bubble = (View) target;
                if (bubble.getBackground() instanceof KeyDrawable) ((KeyDrawable) bubble.getBackground()).resetBlur();
                if (!HonorGlass.available()) GlassPopupMarkers.restore(bubble);
            }
            showing = false;
        }

        @Override public boolean onPreDraw() {
            try {
                if (!view.isShown() || view.getWindowVisibility() != View.VISIBLE) {
                    if (showing) exit();
                    return true;
                }
                showing = true;
                if (HonorGlass.available()) {
                    View bubble = bubbleOf(view);
                    if (bubble != null && bubble.getBackground() != null && !ours(bubble.getBackground())) styled.remove(view);
                }
                stylePopup(view);
                coverText(view);
                if (HonorGlass.available() && !isPicker(view)) {
                    Context context = view.getContext();
                    boolean glassy = Prefs.b(context, Prefs.GLASS_ON) && Prefs.b(context, Prefs.POPUP_GLASS);
                    paintLabels(view, glassy ? GlassLabels.universalColor(dark(context)) : 0);
                }
            } catch (Throwable t) { L.e("popup predraw", t); }
            return true;
        }
    }

    private static void coverText(View v) {
        Object t = v.getTag(0x6c6b0026);
        if (!(t instanceof View) || !((View) t).isAttachedToWindow() || v.getAlpha() < 0.05f) return;
        View bubble = (View) t;
        if (isPicker(v)) { UnderPopup.cover(v, pickerPanel(bubble, null, pickerKey(v))); return; }
        RectF box = bubbleShape(bubble);
        int[] s = new int[2], w = new int[2];
        bubble.getLocationOnScreen(s);
        bubble.getLocationInWindow(w);
        box.offset(s[0] - w[0], s[1] - w[1]);
        UnderPopup.cover(v, box);
    }

    private static boolean isPicker(View v) {
        return v.getClass().getName().contains("Rectangular");
    }

    // ---------------------------------------------------------------- popups

    private static void stylePopup(View v) {
        if (v.getWidth() == 0 || !v.isShown() || v.getWindowVisibility() != View.VISIBLE) return;
        Context c = v.getContext();
        boolean honor = HonorGlass.available();
        if (!Prefs.b(c, Prefs.GLASS_ON) || !Prefs.b(c, Prefs.POPUP_GLASS)) {
            Object labels = v.getTag(TAG_POPUP_LABEL_STYLE);
            if (labels instanceof GlassPopupLabels) ((GlassPopupLabels) labels).reconcile(v, 0, false);
            Object t = v.getTag(0x6c6b0026);
            if (t instanceof View) {
                View tv = (View) t;
                GlassPopupMarkers.restore(tv);
                if (honor) { HonorGlass.clear(tv); HonorGlass.windowOff(v); }
                if (ours(tv.getBackground())) {
                    if (tv.getBackground() instanceof KeyDrawable) ((KeyDrawable) tv.getBackground()).resetBlur();
                    tv.setBackground(null);
                }
                if (tv != v) restoreOwned(tv, honor);   // the markers inside the bubble
            }
            restoreOwned(v, honor);                   // every background we took (bubble, fallback root, markers, keys) back
            v.setTag(0x6c6b0026, null);
            v.setTag(TAG_PREVIEW_SHAPE, null);
            styled.remove(v);
            return;
        }
        // popups wear the keyboard's own clear glass (smoky tint, white letters) whatever is
        // behind: the light recipe over bright apps came out milky, not liquid
        boolean dark = dark(c);
        float dp = c.getResources().getDisplayMetrics().density;
        String sig = (honor ? generation + ":" : dp + ":") + dark + ":" + v.getWidth() + "x" + v.getHeight();
        boolean isPicker = isPicker(v);
        Object curT = v.getTag(0x6c6b0026);
        if (!honor || isPicker) {
            GlassPopupLabels labels = (GlassPopupLabels) v.getTag(TAG_POPUP_LABEL_STYLE);
            if (labels == null) {
                labels = new GlassPopupLabels();
                v.setTag(TAG_POPUP_LABEL_STYLE, labels);
            }
            labels.reconcile(v, GlassLabels.universalColor(dark), isPicker);
        }
        if (!honor) {
            if (curT instanceof View) {
                View target = (View) curT;
                if (!isInside(target, v) || !(target.getBackground() instanceof KeyDrawable)) styled.remove(v);
            }
        }
        if (sig.equals(styled.get(v)) && curT instanceof View && !String.valueOf(((View) curT).getWidth() + "x" + ((View) curT).getHeight()).equals(v.getTag(TAG_TARGET_SIZE))) {
            styled.remove(v);                       // the bubble was resized (or laid out late): reshape everything
        }
        if (sig.equals(styled.get(v))) {
            // Gboard reuses the picker window: its blur is re-asserted on every show
            if (isPicker && HonorGlass.available()) {
                // once per show (a frame after a gap), not on every frame it is up
                long now = android.os.SystemClock.uptimeMillis();
                Object seen = v.getTag(TAG_PICKER_SEEN);
                if (!(seen instanceof Long) || now - (Long) seen > 250) {
                    setPickerKey(v);   // this show's key (the finger then slides)
                    v.setTag(TAG_PICKER_WIN, null);
                    v.setTag(0x6c6b0024, null);                        // a fresh show gets its own retries
                    pickerMaterial(v, dark, dp);
                }
                v.setTag(TAG_PICKER_SEEN, now);
                // Gboard pops the picker in with a scale animation: the window blur's shape (window
                // coordinates) follows it until it settles, or it froze offset and too small
                pickerWindowIfMoved(v, c, dark);
            } else if (honor) reshapePreview(v, c, dark, dp);
            else if (curT instanceof View && ((View) curT).getBackground() instanceof KeyDrawable) {
                View target = (View) curT;
                ((KeyDrawable) target.getBackground()).refreshTuning();
                if (isPicker) GlassPopupMarkers.update(target, dark, dp);
            }
            if (isPicker) { if (v.isShown()) Focus.on(v); LongPressEdit.onPicker(v); } else LongPressEdit.onPreview(v);
            return;
        }
        styled.put(v, sig);
        if (dumpedRoots.add("popup:" + v.getClass().getName())) {
            L.d("---- popup " + v.getClass().getName() + " ----");
            dump(v, 0);
        }
        // The visible bubble is the largest child carrying Gboard's frame drawable; the outer
        // view is padded for the shadow. Glass the bubble only.
        // the bubble found at the first style: its frame drawable is stripped then, so bubbleOf()
        // can't find it again and a restyle (theme / lift flip) glassed the whole padded window
        // round it: the "double" preview and the oversized picker box
        View bubble = null;
        Object prevT = v.getTag(0x6c6b0026);
        if (prevT instanceof View && prevT != v && isInside((View) prevT, v) && ((View) prevT).getWidth() > 0) bubble = (View) prevT;
        if (bubble == null) bubble = bubbleOf(v);
        if (prevT instanceof View && prevT != bubble && HonorGlass.available()) HonorGlass.clear((View) prevT);
        int screenArea = c.getResources().getDisplayMetrics().widthPixels * c.getResources().getDisplayMetrics().heightPixels;
        if (bubble == null && v.getWidth() * v.getHeight() > screenArea * 0.4f) {
            // full-screen overlay (toolbar tile drag): glass only the item being dragged
            bubble = smallestKey(v);
            if (bubble == null) bubble = framedItem(v, screenArea);
            if (bubble == null) {
                styled.remove(v);              // not styled: the dragged item may appear without a resize, look again
                L.d("drag overlay: nothing to glass");
                return;
            }
        }
        View root = v.getRootView();
        if (root != null && root != v) {
            if (honor || (root.getBackground() != null && !(root.getBackground() instanceof GlassBody.BodyDrawable))) {
                own(v, root, false);
                root.setBackground(null);
            }
            makeWindowTranslucent(root);
        }
        if (bubble != null) {
            own(v, bubble, false);                    // restored if popup glass is turned off
            if (honor) bubble.setBackground(null);
        }
        View target = bubble != null ? bubble : v;
        if (!honor && prevT instanceof View && prevT != target) GlassPopupMarkers.restore((View) prevT);
        if (bubble == null) { own(v, v, true); stripPopup(v, !honor && isPicker); }
        v.setTag(0x6c6b0026, target);                 // the visible bubble (long-press editing anchors to it too)
        v.setTag(TAG_TARGET_SIZE, target.getWidth() + "x" + target.getHeight());
        if (isPicker) { setPickerKey(v); v.setTag(TAG_PICKER_SEEN, android.os.SystemClock.uptimeMillis()); }
        if (HonorGlass.available()) {
            boolean picker = v.getClass().getName().contains("Rectangular"); // long-press accent / alternates picker
            float radius = Math.min(18 * dp, Math.min(target.getWidth(), target.getHeight()) / 2.4f);
            // the popup window's own glass takes the bubble's exact shape: unshaped, it drew a
            // second, bigger box with its own rim round the bubble (the "double" preview)
            v.setTag(0x6c6b0026, target);
            if (picker) { v.setTag(TAG_PICKER_WIN, null); pickerWindowIfMoved(v, c, dark); if (v.isShown()) Focus.on(v); LongPressEdit.onPicker(v); }
            else {
                RectF shape = bubbleShape(target);
                if (HonorGlass.window(v, c, dark, lastPanel, false, shape, radius)) v.setTag(TAG_PREVIEW_SHAPE, shape);
                LongPressEdit.onPreview(v);
            }
            if (picker) pickerMaterial(v, dark, dp);
            else HonorGlass.apply(target, HonorGlass.Kind.POPUP, null, radius, dark, 0, 0, -1);
            L.d("popup glass on " + target.getClass().getSimpleName() + " " + target.getWidth() + "x" + target.getHeight());
            if (target instanceof ViewGroup) glassHighlights((ViewGroup) target, dark, dp, picker);
        } else {
            // universal: the bubble is one glass panel (system blur + lens shader), denser than keys
            KeyDrawable kd = new KeyDrawable(target, dark, dp);
            kd.panel = true;
            kd.noBlur = true;   // the blur ignores Gboard's popup scale (a second, offset box) and never reaches the keys anyway
            kd.panelRadius = Math.min(18 * dp, Math.min(target.getWidth(), target.getHeight()) / 2.4f);
            target.setBackground(kd);
            if (isPicker) GlassPopupMarkers.update(target, dark, dp);
            if (isPicker && v.isShown()) Focus.on(v);
            L.d("popup universal glass on " + target.getClass().getSimpleName());
        }
    }

    private static int pickerLogs;

    private static final int TAG_PREVIEW_SHAPE = 0x6c6b0029;
    private static final int TAG_PICKER_SEEN = 0x6c6b002a;
    private static final int TAG_MARKER_LENS = 0x6c6b002b;
    private static final int TAG_PICKER_KEY = 0x6c6b002d;
    private static final int TAG_POPUP_ORIG_BG = 0x6c6b002c;
    private static final int TAG_TARGET_SIZE = 0x6c6b002e;
    private static final int TAG_PICKER_SHAPE = 0x6c6b002f;

    /** The key this picker show belongs to (captured when it opened), or null. */
    static View pickerKey(View popup) {
        // the finger is still on the long-pressed key while the picker is up: that key, live. The
        // tag from the show can be stale on Gboard's reused picker window (a cut-out over the
        // right-hand column while E was held)
        View live = Haptics.pressedKey();
        if (live != null && live.isShown()) return live;
        Object k = popup.getTag(TAG_PICKER_KEY);
        return k instanceof java.lang.ref.WeakReference ? (View) ((java.lang.ref.WeakReference<?>) k).get() : null;
    }

    /** This show's key, weakly: Gboard keeps its hidden picker across layout changes, and a strong tag
     *  kept the old keyboard's key (and its whole tree) alive with it. */
    private static void setPickerKey(View popup) {
        View k = Haptics.pressedKey();
        popup.setTag(TAG_PICKER_KEY, k != null ? new java.lang.ref.WeakReference<>(k) : null);
    }

    /** Corner radius of the picker panel in SCREEN pixels: the frost, the blur and the dim's
     *  cut-out all use it, so their corners sit exactly on each other (Gboard draws the picker scaled). */
    static float pickerRadius(View target, RectF scaledPanel) {
        float sc = 1f;
        for (View x = target; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) sc *= x.getScaleX();
        float dp = target.getResources().getDisplayMetrics().density;
        return Math.min(18 * dp * sc, Math.min(scaledPanel.width(), scaledPanel.height()) / 2.4f);
    }

    /** The key's glass cap on screen ({@code out}); returns its corner radius. */
    static float keyCapScreen(View k, RectF out) {
        float dp = k.getResources().getDisplayMetrics().density;
        RectF cap = capRect(k, dp);
        int[] q = new int[2];
        k.getLocationOnScreen(q);
        cap.offset(q[0], q[1]);
        out.set(cap);
        return capRadius(k, cap, dp);
    }

    private static final int TAG_PICKER_WIN = 0x6c6b0038;

    private static void pickerWindowIfMoved(View v, Context c, boolean dark) {
        Object tg = v.getTag(0x6c6b0026);
        View target = tg instanceof View ? (View) tg : v;
        if (target.getWidth() == 0) return;
        RectF panel = pickerPanel(target, null, pickerKey(v));
        String s = Math.round(panel.left) + "," + Math.round(panel.top) + "," + Math.round(panel.right) + "," + Math.round(panel.bottom);
        if (s.equals(v.getTag(TAG_PICKER_WIN))) return;
        float sc = 1f;
        for (View x = target; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) sc *= x.getScaleX();
        if (sc < 0.01f) return;                                    // collapsed: no shape at the origin
        v.setTag(TAG_PICKER_WIN, s);
        pickerWindow(v, c, dark);
        pickerMaterial(v, dark, target.getResources().getDisplayMetrics().density);
        if (pickerLogs < 16) {
            pickerLogs++;
            int[] sp = new int[2];
            target.getLocationOnScreen(sp);
            float sx = 1f;
            for (View x = target; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) sx *= x.getScaleX();
            L.d("picker panel " + s + " frame=" + sp[0] + "," + sp[1] + " " + target.getWidth() + "x" + target.getHeight() + " scale=" + sx);
        }
    }

    /** The picker's view glass on the accents panel only (not the key tab its view also spans). */
    private static void pickerMaterial(View v, boolean dark, float dp) {
        Object tg = v.getTag(0x6c6b0026);
        View target = tg instanceof View ? (View) tg : v;
        if (target.getWidth() == 0) return;
        // The frosted panel on exactly the accents: the measured panel (screen) mapped back into
        // the frame view's own coordinates (undoing its offset and Gboard's scale). On the frame's
        // own bounds it sat offset from the accents; with no view glass at all the keys read through.
        float sx = 1f, sy = 1f;
        for (View x = target; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) { sx *= x.getScaleX(); sy *= x.getScaleY(); }
        if (sx < 0.01f || sy < 0.01f) return;                      // collapsed (closing / not shown yet)
        int[] sp = new int[2];
        target.getLocationOnScreen(sp);
        RectF scr = pickerPanel(target, null, pickerKey(v));
        RectF local = new RectF((scr.left - sp[0]) / sx, (scr.top - sp[1]) / sy, (scr.right - sp[0]) / sx, (scr.bottom - sp[1]) / sy);
        String s = Math.round(local.left) + "," + Math.round(local.top) + "," + Math.round(local.right) + "," + Math.round(local.bottom) + (dark ? "d" : "l");
        if (s.equals(v.getTag(TAG_PICKER_SHAPE)) && target.getBackground() instanceof PickerFrost) return;   // already dressed
        v.setTag(TAG_PICKER_SHAPE, s);
        float radius = Math.min(18 * dp, Math.min(local.width(), local.height()) / 2.4f);
        if (!HonorGlass.apply(target, HonorGlass.Kind.PICKER, local, radius, dark, 0, 0, -1)) return;
        // frost on the glass: the picker is the keyboard's own sub-window, so the system blur
        // behind it only reaches the app, never the keys under it (the number row read through sharp)
        target.setBackground(new PickerFrost(local, radius, dark ? 0xe01a1d24 : 0xe0f6f7f9));   // 88 %: two-row panels sit over whole rows of letters
    }

    /** A background we put there ourselves (never stripped or saved as Gboard's). */
    private static final int TAG_OWNED = 0x6c6b0084;      // on a popup: the views whose backgrounds we took

    /**
     * Before popup glass first takes a view's background (or puts material on it), remember Gboard's own.
     * {@code deep}: the whole subtree too (the fallback strip clears every frame inside). A view is
     * recorded once, with what it had before we ever touched it; restoreOwned() puts it all back.
     * The record lives on {@code popup} (the popup view, or its bubble for the markers inside it: the
     * disable path reads both).
     */
    @SuppressWarnings("unchecked")
    private static void own(View popup, View x, boolean deep) {
        Object o = popup.getTag(TAG_OWNED);
        java.util.ArrayList<Object[]> list;
        if (o instanceof java.util.ArrayList) list = (java.util.ArrayList<Object[]>) o;
        else { list = new java.util.ArrayList<>(); popup.setTag(TAG_OWNED, list); }
        if (x.getTag(TAG_POPUP_ORIG_BG) == null) {
            Drawable bg = x.getBackground();
            Object[] e = {x, ours(bg) || bg instanceof AccentDot ? null : bg};
            x.setTag(TAG_POPUP_ORIG_BG, e);
            list.add(e);
        }
        if (deep && x instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) x;
            for (int i = 0; i < g.getChildCount(); i++) own(popup, g.getChildAt(i), true);
        }
    }

    /** Popup glass off: Gboard's own backgrounds back on every view we changed, our material off them. */
    @SuppressWarnings("unchecked")
    private static void restoreOwned(View popup, boolean honor) {
        Object o = popup.getTag(TAG_OWNED);
        if (!(o instanceof java.util.ArrayList)) return;
        for (Object[] e : (java.util.ArrayList<Object[]>) o) {
            View x = (View) e[0];
            if (honor) HonorGlass.clear(x);
            Drawable cur = x.getBackground();
            // ours, or emptied by us: put Gboard's back. Something new from Gboard since: leave it
            if (cur == null || ours(cur) || cur instanceof AccentDot) {
                if (cur instanceof KeyDrawable) ((KeyDrawable) cur).resetBlur();
                x.setBackground((Drawable) e[1]);
            }
            x.setTag(TAG_POPUP_ORIG_BG, null);
            x.setTag(TAG_DONE + 3, null);   // (TAG_MARKER_LENS stays: markerDot rewrites it before the marker watch acts again)
        }
        popup.setTag(TAG_OWNED, null);
    }

    static boolean ours(Drawable d) {
        return d instanceof KeyDrawable || d instanceof PickerFrost;
    }

    private static boolean isInside(View child, View ancestor) {
        for (View x = child; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) if (x == ancestor) return true;
        return false;
    }


    /**
     * Gboard reuses one preview window and moves the bubble inside it from key to key: the window
     * glass stayed where the first bubble was, a second glass square next to the letter (the
     * intermittent "double" while typing). Checked before every frame; re-shaped only on a move.
     */
    private static void reshapePreview(View v, Context c, boolean dark, float dp) {
        Object tg = v.getTag(0x6c6b0026);
        if (!(tg instanceof View)) return;
        View target = (View) tg;
        if (target.getWidth() == 0 || target.getHeight() == 0 || !target.isAttachedToWindow()) return;
        RectF shape = bubbleShape(target);
        Object had = v.getTag(TAG_PREVIEW_SHAPE);
        if (had instanceof RectF && Math.abs(((RectF) had).left - shape.left) < 1f && Math.abs(((RectF) had).top - shape.top) < 1f
                && Math.abs(((RectF) had).width() - shape.width()) < 1f && Math.abs(((RectF) had).height() - shape.height()) < 1f) return;
        float radius = Math.min(18 * dp, Math.min(target.getWidth(), target.getHeight()) / 2.4f);
        boolean ok = HonorGlass.window(v, c, dark, lastPanel, false, shape, radius);
        if (ok) v.setTag(TAG_PREVIEW_SHAPE, shape);
    }

    /** The bubble's rectangle in its window's coordinates (window glass shape). */
    /**
     * Gboard's accent picker view also spans the pressed key below the accents (it draws a tab
     * down to the key there). Glass over the whole view made a second, bigger box round the
     * bubble: this is the accents panel alone, in SCREEN coordinates (the whole view if the key
     * isn't under it). {@code tab} receives the key tab (empty if none).
     */
    static RectF pickerPanel(View target, RectF tab) {
        return pickerPanel(target, tab, Haptics.pressedKey());
    }

    /** @param k the long-pressed key (captured when the popup opened: the finger then slides over others) */
    static RectF pickerPanel(View target, RectF tab, View k) {
        RectF panel = new RectF();
        pickerPanel(target, tab, k, panel, new int[2], new float[1]);
        return panel;
    }

    static void pickerPanel(View target, RectF tab, View k, RectF panel, int[] position, float[] scale) {
        // Gboard draws the accents offset inside its frame view: the panel is where the accents
        // really are (their cells' union, a little margin), not the frame's own bounds
        // Layout positions only (no translation / scale): the selected accent animates as the
        // finger slides, and a panel built from drawn positions followed it around
        // Screen-space boxes of the accent cells: each cell's layout box mapped through its
        // parents' real transform (Gboard draws the picker scaled up), but never the cell's own
        // transform, which the selection animates: the panel stays put while you slide.
        panel.setEmpty();
        scale[0] = 0f;
        accentCells(target, panel, 0, scale, position);
        boolean fromCells = !panel.isEmpty();
        float dp = target.getResources().getDisplayMetrics().density;
        if (fromCells) {
            float m = 10 * dp * (scale[0] > 0 ? scale[0] : 1f);
            panel.inset(-m, -m);
        } else {
            target.getLocationOnScreen(position);
            panel.set(position[0], position[1], position[0] + target.getWidth(), position[1] + target.getHeight());
        }
        if (tab != null) tab.setEmpty();
        if (k == null || !k.isShown()) return;
        k.getLocationOnScreen(position);
        float kTop = position[1], kL = position[0], kR = position[0] + k.getWidth();
        if (fromCells) {
            if (tab != null && kTop >= panel.bottom - 4 * dp) keyCapScreen(k, tab);
            return;
        }
        if (kTop < panel.top + 24 * dp || kTop >= panel.bottom - 4 * dp || kR <= panel.left || kL >= panel.right) return;
        if (tab != null) tab.set(Math.max(kL, panel.left), kTop, Math.min(kR, panel.right), panel.bottom);
        panel.bottom = kTop;
    }

    /** Union of the visible accent letters' LAYOUT boxes under {@code v}, in v-root-local coordinates. */
    /** @param scale receives the parents' cumulative scale (for margins) */
    private static void accentCells(View v, RectF out, int depth, float[] scale, int[] pp) {
        if (v.getVisibility() != View.VISIBLE || depth > 8) return;
        if (v instanceof TextView) {
            CharSequence s = ((TextView) v).getText();
            if (s == null || s.length() == 0 || v.getWidth() == 0 || !(v.getParent() instanceof View)) return;
            View p = (View) v.getParent();
            p.getLocationOnScreen(pp);                 // the parent's origin, all real transforms applied
            float sx = 1f, sy = 1f;
            for (View x = p; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) { sx *= x.getScaleX(); sy *= x.getScaleY(); }
            float l = pp[0] + (v.getLeft() - p.getScrollX()) * sx, t = pp[1] + (v.getTop() - p.getScrollY()) * sy;
            float right = l + v.getWidth() * sx, bottom = t + v.getHeight() * sy;
            if (out.isEmpty()) out.set(l, t, right, bottom); else out.union(l, t, right, bottom);
            scale[0] = Math.max(scale[0], Math.min(sx, sy));
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) accentCells(g.getChildAt(i), out, depth + 1, scale, pp);
        }
    }

    private static RectF bubbleShape(View target) {
        int[] p = new int[2];
        target.getLocationInWindow(p);            // origin with every transform applied (pop-in scale)...
        float sx = 1f, sy = 1f;
        for (View x = target; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) { sx *= x.getScaleX(); sy *= x.getScaleY(); }
        return new RectF(p[0], p[1], p[0] + target.getWidth() * sx, p[1] + target.getHeight() * sy);   // ...so the size too
    }

    /**
     * The picker floats over the keys in its own window: only a window blur hides them. Its surface
     * may not exist yet when the popup is styled (the call failed silently and was never retried,
     * so the keys read straight through): retry for a few frames until it lands.
     */
    private static void pickerWindow(final View v, final Context c, final boolean dark) {
        Object tg = v.getTag(0x6c6b0026);
        View target = tg instanceof View ? (View) tg : v;
        float dp = v.getResources().getDisplayMetrics().density;
        float radius = Math.min(18 * dp, Math.min(target.getWidth(), target.getHeight()) / 2.4f);
        RectF panel = pickerPanel(target, null, pickerKey(v));
        int[] sp = new int[2], wp = new int[2];
        target.getLocationOnScreen(sp);
        target.getLocationInWindow(wp);
        panel.offset(wp[0] - sp[0], wp[1] - sp[1]);                // screen -> window
        radius = pickerRadius(target, panel);
        boolean ok = HonorGlass.window(v, c, dark, lastPanel, true, panel, radius);
        if (pickerLogs < 8) { pickerLogs++; L.d("picker window blur " + (ok ? "set" : "not ready")); }
        if (ok) { v.setTag(0x6c6b0024, null); return; }
        Object n = v.getTag(0x6c6b0024);
        int tries = n instanceof Integer ? (Integer) n : 0;
        if (tries >= 8) return;
        v.setTag(0x6c6b0024, tries + 1);
        v.postDelayed(new Runnable() { @Override public void run() { if (v.isAttachedToWindow() && v.isShown()) pickerWindow(v, c, dark); } }, 24);
    }

    /**
     * The picker's selection marker: a solid accent dot (the selected letter is white on it). The
     * glass lens version came out white under a white letter. Gboard re-sets the marker's own
     * drawable as you slide, so a pre-draw check puts the dot back before each frame.
     */
    static final class AccentDot extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        AccentDot(int color) { p.setColor(color); }
        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float r = Math.min(b.width(), b.height()) / 2f;
            c.drawCircle(b.exactCenterX(), b.exactCenterY(), r, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** The picker's selection marker: an accent-tinted liquid lens (Honor glass); a solid dot only if that fails. */
    private static void markerDot(final View ch) {
        final int col = (0xf0 << 24) | (HonorGlass.accent(ch.getContext()) & 0xffffff);
        boolean lens = HonorGlass.available() && HonorGlass.apply(ch, HonorGlass.Kind.SELECT, null,
                Math.min(ch.getWidth(), ch.getHeight()) / 2f, dark(ch.getContext()), 0, 0, -1);
        ch.setTag(TAG_MARKER_LENS, lens);
        if (lens) ch.setBackground(null);
        else {
            if (HonorGlass.available()) HonorGlass.clear(ch);
            if (!(ch.getBackground() instanceof AccentDot)) ch.setBackground(new AccentDot(col));
        }
        FrameWatch.install(ch, 0x6c6b0025, "picker marker", () -> {
            android.content.Context mc = ch.getContext();
            if (!Prefs.b(mc, Prefs.GLASS_ON) || !Prefs.b(mc, Prefs.POPUP_GLASS)) return;
            Drawable b = ch.getBackground();
            if (Boolean.TRUE.equals(ch.getTag(TAG_MARKER_LENS))) { if (b != null) ch.setBackground(null); }   // Gboard's solid dot under the lens
            else if (b != null && !(b instanceof AccentDot)) ch.setBackground(new AccentDot(col));
        });
    }

    /**
     * The accent picker's selection marker (a solid accent-colour circle Gboard slides under your
     * finger) becomes a bright liquid lens that magnifies the letter it sits on.
     */
    private static void glassHighlights(ViewGroup bubble, boolean dark, float dp, boolean picker) {
        // a single-key preview has no selection marker: its inner fill just goes (no glass inside glass).
        // Picker or preview comes from Gboard's popup class: counting letters took the "…" long-press
        // hint under a preview for a second letter and put a marker inside the preview
        for (int i = 0; i < bubble.getChildCount(); i++) {
            View ch = bubble.getChildAt(i);
            if (ch instanceof TextView || ch instanceof ImageView || ch instanceof ViewGroup && ((ViewGroup) ch).getChildCount() > 0) continue;
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0) continue;
            if (ch.getBackground() == null && ch.getTag(TAG_DONE + 3) == null) continue;
            own(bubble, ch, false);
            if (!(ch.getBackground() instanceof AccentDot)) ch.setBackground(null);
            ch.setTag(TAG_DONE + 3, Boolean.TRUE);
            if (!picker) { if (HonorGlass.available()) HonorGlass.clear(ch); continue; }
            markerDot(ch);
            L.d("picker marker dot " + ch.getWidth() + "x" + ch.getHeight());
        }
    }

    /**
     * Fallback for a drag overlay with no key in it: the outermost framed view (under 30 % of the screen)
     * in each branch, and of those the largest, so a tile wins over its own icon circle and a small badge.
     * (It was named "smallest", which it never was. Whether the absolute smallest is ever better needs a
     * real drag-overlay tree from a device: audit #52.)
     */
    private static View framedItem(View v, int screenArea) {
        View best = null;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0) continue;
                View r = ch.getBackground() != null && ch.getWidth() * ch.getHeight() < screenArea * 0.3f
                        && !(ch instanceof TextView) ? ch : framedItem(ch, screenArea);
                if (r != null && (best == null || r.getWidth() * r.getHeight() > best.getWidth() * best.getHeight())) best = r;
            }
        }
        return best;
    }

    private static View smallestKey(View v) {
        View best = null;
        if (v.getClass().getName().contains("SoftKeyView") && v.getVisibility() == View.VISIBLE && v.getWidth() > 0) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = smallestKey(g.getChildAt(i));
                if (r != null && (best == null || r.getWidth() * r.getHeight() < best.getWidth() * best.getHeight())) best = r;
            }
        }
        return best;
    }

    private static View bubbleOf(View v) {
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        View best = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getBackground() == null) continue;
            if (ch instanceof TextView || ch instanceof ImageView) continue;
            if (best == null || ch.getWidth() * ch.getHeight() > best.getWidth() * best.getHeight()) best = ch;
        }
        return best;
    }

    private static void stripPopup(View v, boolean keepMarker) {
        Drawable bg = v.getBackground();
        if (bg != null && !ours(bg)) v.setBackground(null);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getClass().getName().endsWith("SoftKeyView")) {
                    // accent keys inside the picker: their own small glass caps
                    stripBackgrounds(ch);
                    continue;
                }
                if (keepMarker && GlassPopupMarkers.canBeMarker(ch)) continue;
                if (!(ch instanceof TextView) && !(ch instanceof ImageView)) {
                    ch.setBackground(null);
                    stripPopup(ch, false);
                } else if (ch.getWidth() >= v.getWidth() * 0.8f) {
                    ch.setBackground(null);
                }
            }
        }
    }

}
