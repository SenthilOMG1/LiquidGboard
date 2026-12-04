package com.liquidglass.kb;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.WeakHashMap;

/**
 * Liquid glass for Gboard.
 *
 * Hooks (smali): InputView / popup views / SoftKeyView get onAttachedToWindow -> attach/popup/key.
 *
 * On MagicOS 11 everything is Honor's own system liquid glass ({@link HonorGlass}): the keyboard
 * slab, every key and every popup (key previews, accent pickers) is an HnLiquidGlassMaterial that
 * refracts the app behind the keyboard. Gboard's own theme fills are removed, not covered. On
 * other systems it falls back to a blur + drawn glass look.
 */
public final class Glass {
    static final String TAG = "LiquidKb";
    private static final int TAG_DONE = 0x6c6b0001;
    private static final int TAG_SIG = 0x6c6b0002;
    private static final HashSet<String> dumpedRoots = new HashSet<>();
    private static final ArrayList<WeakReference<View>> roots = new ArrayList<>();
    private static int generation;
    private static SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    private Glass() {}

    // ---------------------------------------------------------------- entry points

    public static void attach(final View root) {
        try {
            L.init(root.getContext());
            HonorGlass.forceUniversal = Prefs.b(root.getContext(), Prefs.UNIVERSAL);
            privacyDefaults(root.getContext());
            listenPrefs(root.getContext());
            Mic.init(root.getContext(), MIC_CHANGED);
            if (root.getTag(TAG_DONE) == null) {
                root.setTag(TAG_DONE, Boolean.TRUE);
                // cold start: Gboard's stock look would draw for a few frames before the glass is
                // in place (first open flickered). Keep the new keyboard view invisible until the
                // first glass pass succeeds, at most 350 ms, then fade it in.
                if (root.getClass().getName().endsWith(".InputView") && Prefs.b(root.getContext(), Prefs.GLASS_ON)) {
                    root.setTag(TAG_HOLD, Boolean.TRUE);
                    root.setAlpha(0f);
                    root.postDelayed(new Runnable() { @Override public void run() { reveal(root); } }, 350);
                }
                for (int i = roots.size() - 1; i >= 0; i--) if (roots.get(i).get() == null) roots.remove(i);
                roots.add(new WeakReference<>(root));
                final Runnable restyle = new Runnable() {
                    @Override public void run() {
                        try { apply(root); } catch (Throwable t) { L.e("apply failed", t); }
                    }
                };
                root.setTag(TAG_SIG, restyle);
                root.getViewTreeObserver().addOnWindowVisibilityChangeListener(new ViewTreeObserver.OnWindowVisibilityChangeListener() {
                    @Override public void onWindowVisibilityChanged(int vis) {
                        try {
                        if (root.getTag(TAG_POPUP_ROOT) == null) Universal.light(root.getContext(), vis == View.VISIBLE);
                        if (!HonorGlass.available()) universalWindow(root, vis == View.VISIBLE);
                        if (vis != View.VISIBLE) return;
                        if (root.getTag(TAG_POPUP_ROOT) == null && Prefs.b(root.getContext(), Prefs.GLASS_ON)) {
                            navBar(root);                                   // window bar colour: once per show
                            root.postDelayed(new Runnable() { @Override public void run() { navBar(root); } }, 300);
                        }
                        if (root.getTag(TAG_POPUP_ROOT) == null) Chips.attach(root);
                        // the window surface (and with it the window blur layer) is recreated on
                        // every show: force a full glass pass now and twice more as it settles
                        styled.remove(root);
                        root.setTag(TAG_SIG + 1, null);
                        if (root.getTag(TAG_STALE) != null) {         // settings changed while hidden: every key is re-glassed
                            root.setTag(TAG_STALE, null);
                            Object ks = root.getTag(TAG_KEYS);
                            if (ks instanceof ArrayList) for (Object k : (ArrayList<?>) ks) styled.remove(k);
                        }
                        root.post(restyle);
                        root.postDelayed(new Runnable() { @Override public void run() { styled.remove(root); root.post(restyle); } }, 160);
                        root.postDelayed(new Runnable() { @Override public void run() { styled.remove(root); root.post(restyle); } }, 450);
                        } catch (Throwable t) { L.e("window visibility", t); }
                    }
                });
                root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {}
                    @Override public void onViewDetachedFromWindow(View v) {
                        try { if (v.getTag(TAG_POPUP_ROOT) == null) Universal.light(v.getContext(), false); } catch (Throwable ignored) {}
                        Chips.detach(v);
                    }
                });
                root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    @Override public boolean onPreDraw() {
                        try { guard(root, restyle); } catch (Throwable t) { L.e("frame guard", t); }
                        return true;
                    }
                });
                root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        // Freshly inflated keys (letters <-> ?123 <-> emoji, new header chips) would
                        // show Gboard's stock skin for the frames until the coalesced pass: global
                        // layout runs before this frame's draw, so glass them right now.
                        try {
                            if (!Prefs.b(root.getContext(), Prefs.GLASS_ON)) return;
                            long now = android.os.SystemClock.uptimeMillis();
                            // loop breaker: a pass that itself causes a layout (Gboard's resize
                            // overlay re-laid out every frame = the overlay jumped) backs off
                            if (now - layoutBurstAt > 500) { layoutBurstAt = now; layoutBurst = 0; }
                            boolean storm = layoutBurst > 10;
                            if (!storm && root.getWidth() > 0 && root.getWindowVisibility() == View.VISIBLE
                                    && hasFresh((ViewGroup) root, root.getWidth())) {
                                // freshly inflated keys would show Gboard's stock skin: glass them now
                                layoutBurst++;
                                root.removeCallbacks(restyle);
                                trace("layout");
                                restyle.run();
                                return;
                            }
                            if (storm && loggedFills.add("layout storm")) L.d("layout storm: glass passes throttled");
                            // only when the tree really changed since our last pass: our own pass
                            // re-lays out (backgrounds, materials) and used to schedule the next one
                            // forever (25 passes/s, keyboard <-> resize popup ping-pong = flicker)
                            int ls = layoutSig(root, 0);
                            Object last = root.getTag(TAG_DONE + 10);
                            if (last instanceof Integer && (Integer) last == ls) return;
                            root.setTag(TAG_DONE + 10, ls);
                            // resized keys / panel animations: coalesce to one pass per 40 ms
                            // (250 ms while a layout storm lasts), plus a trailing one
                            root.removeCallbacks(restyle);
                            long gap = storm ? 250 : 40;
                            long wait = Math.max(0, gap - (now - lastApplyAt));
                            root.postDelayed(restyle, wait);
                        } catch (Throwable t) { L.e("layout pass", t); }
                    }
                });
            }
            root.post((Runnable) root.getTag(TAG_SIG));
            if (root.getTag(TAG_POPUP_ROOT) == null) Chips.attach(root);
        } catch (Throwable t) {
            L.e("attach failed", t);
        }
    }

    /** Dictation started/stopped: re-run the glass pass (glow + header keys) on live keyboards. */
    private static final Runnable MIC_CHANGED = new Runnable() {
        @Override public void run() {
            for (WeakReference<View> r : roots) {
                View root = r.get();
                if (root == null || !root.isAttachedToWindow()) continue;
                Object restyle = root.getTag(TAG_SIG);
                if (restyle instanceof Runnable) { root.removeCallbacks((Runnable) restyle); root.post((Runnable) restyle); }
                Object slab = root.getTag(TAG_SIG + 1);
                if (slab instanceof Rect && !((Rect) slab).isEmpty()) AiGlow.update(root, (Rect) slab, aiSeen || ramblerShowing() || Mic.listening());
            }
        }
    };

    private static WeakReference<View> rambler;

    /** Gboard's Rambler widget (own window with the ✕ / ✓ keys): glass its keys, drive the AI glow. */
    public static void ramblerWidget(final View w) {
        try {
            rambler = new WeakReference<>(w);
            // before its very first frame: no flash of Gboard's own Rambler UI
            w.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (w.getWidth() == 0) return true;
                    w.getViewTreeObserver().removeOnPreDrawListener(this);
                    try { ramblerPass(w); } catch (Throwable t) { L.e("rambler pass", t); }
                    return true;
                }
            });
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper()); // runs even after detach
            h.post(new Runnable() { @Override public void run() { try { ramblerPass(w); } catch (Throwable t) { L.e("rambler pass", t); } } });
            h.postDelayed(new Runnable() { @Override public void run() { try { ramblerPass(w); } catch (Throwable t) { L.e("rambler pass", t); } } }, 250);
        } catch (Throwable t) {
            L.e("rambler hook", t);
        }
    }

    static boolean ramblerShowing() {
        View w = rambler != null ? rambler.get() : null;
        return w != null && w.isAttachedToWindow() && w.isShown() && w.getWidth() > 0;
    }

    private static int ramblerDumps;

    static void aiDiag(View root) {
        try { dumpForRambler(root.getRootView()); } catch (Throwable ignored) {}
    }

    /** Diagnostics (twice): every view with a fill or an animation-like class while Rambler is up. */
    private static void dumpForRambler(View top) {
        if (ramblerDumps >= 2) return;
        ramblerDumps++;
        ArrayList<View> all = new ArrayList<>();
        if (top instanceof ViewGroup) collectAll((ViewGroup) top, all);
        L.d("---- rambler dump " + ramblerDumps + " (" + all.size() + " views) ----");
        int n = 0;
        for (View v : all) {
            String cls = v.getClass().getName();
            Drawable bg = v.getBackground(), fg = v.getForeground();
            boolean anim = cls.matches("(?i).*(rambler|glow|aurora|gradient|shimmer|anim|lottie|wave|orb|spark|light|nga|jetson|voice|dictation).*");
            if (bg == null && fg == null && !anim) continue;
            if (n++ > 80) break;
            int[] l = new int[2];
            v.getLocationInWindow(l);
            L.d("rd " + cls.substring(cls.lastIndexOf('.') + 1) + " id=" + idName(v) + " at " + l[0] + "," + l[1] + " " + v.getWidth() + "x" + v.getHeight()
                    + " vis=" + v.getVisibility() + " a=" + v.getAlpha()
                    + " bg=" + (bg == null ? "-" : bg.getClass().getSimpleName()) + " fg=" + (fg == null ? "-" : fg.getClass().getSimpleName()));
        }
    }

    private static void ramblerPass(View w) {
        boolean on = ramblerShowing();
        L.d("rambler widget shown=" + on + " inInputView=" + isInInputView(w) + " root=" + w.getRootView().getClass().getSimpleName());
        if (on) dumpForRambler(w.getRootView());
        if (on && Prefs.b(w.getContext(), Prefs.GLASS_ON) && w instanceof ViewGroup) {
            ArrayList<View> ks = new ArrayList<>();
            collectKeys((ViewGroup) w, ks);
            boolean honor = HonorGlass.available(), dark = dark(w.getContext());
            float dp = w.getResources().getDisplayMetrics().density;
            View right = null;
            for (View k : ks) if (right == null || k.getX() > right.getX()) right = k;
            for (View k : ks) {
                if (k.getWidth() == 0) continue;
                stripBackgrounds(k);
                float d = Math.min(k.getWidth(), k.getHeight()) - 6 * dp;
                RectF cap = new RectF((k.getWidth() - d) / 2f, (k.getHeight() - d) / 2f, (k.getWidth() + d) / 2f, (k.getHeight() + d) / 2f);
                if (honor) {
                    HonorGlass.apply(k, k == right ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY, cap, d / 2f, dark, 0, 0, -1);
                    k.setTag(TAG_CAP, cap);
                    k.setTag(TAG_CAP_R, d / 2f);
                    k.setBackground(new Probe(k, cap, d / 2f));
                } else {
                    k.setBackground(new KeyDrawable(k, dark, dp));
                }
            }
        }
        // glow on the keyboard body
        for (WeakReference<View> r : roots) {
            View root = r.get();
            if (root == null || !root.isAttachedToWindow()) continue;
            Object slab = root.getTag(TAG_SIG + 1);
            if (slab instanceof Rect && !((Rect) slab).isEmpty()) AiGlow.update(root, (Rect) slab, on || aiSeen || Mic.listening());
        }
    }

    private static final HashSet<String> loggedFills = new HashSet<>();
    /** Header keys whose Gboard circle was replaced by accent circle glass (styleKey leaves them be). */
    private static final WeakHashMap<View, Boolean> accentKeys = new WeakHashMap<>();

    /**
     * Rambler mode swaps the header keys' icons; the confirm key paints its own filled circle that
     * covers the glass. Drop painted shape fills inside header keys and give that key accent glass.
     */
    private static WeakReference<View> headerRef;

    /** Gboard's suggestion / toolbar row of the main keyboard (last glass pass), or null. */
    static View headerView() {
        return headerRef != null ? headerRef.get() : null;
    }

    private static void headerFills(View root, boolean dark, float dp) {
        View hdr = findById(root, "keyboard_header_view_holder");
        if (hdr != null && root.getTag(TAG_POPUP_ROOT) == null) headerRef = new WeakReference<>(hdr);
        if (!(hdr instanceof ViewGroup)) return;
        headerPills(hdr, root.getWidth(), dark, dp, false);
        ArrayList<View> ks = new ArrayList<>();
        collectKeys((ViewGroup) hdr, ks);
        for (View k : ks) {
            if (k.getWidth() == 0) continue;
            StringBuilder desc = loggedFills.size() < 40 ? new StringBuilder(idName(k)).append(" bg=").append(dn(k.getBackground())) : null;
            boolean filled = fills(k, k, desc);
            if (desc != null && loggedFills.add(desc.toString())) L.d("header key " + desc + (filled ? " -> accent glass" : ""));
            // the mic / Rambler confirm key: Gboard's filled circle becomes accent circle glass
            if ((filled || accentKeys.containsKey(k)) && "key_pos_header_power_key".equals(idName(k)) && HonorGlass.available()) {
                accentKeys.put(k, Boolean.TRUE);
                String sig = "accent:" + k.getWidth() + "x" + k.getHeight() + ":" + dark + ":" + generation;
                if (sig.equals(styled.get(k)) && k.getBackground() instanceof Probe) continue;
                styled.put(k, sig);
                float d = Math.min(k.getWidth(), k.getHeight()) - 10 * dp;
                float drop = headerDrop(dp);
                RectF cap = new RectF((k.getWidth() - d) / 2f, (k.getHeight() - d) / 2f + drop, (k.getWidth() + d) / 2f, (k.getHeight() + d) / 2f + drop);
                shiftContent(k, drop);
                HonorGlass.apply(k, HonorGlass.Kind.ACCENT, cap, d / 2f, dark, 0, 0, -1);
                k.setTag(TAG_CAP, cap);
                k.setTag(TAG_CAP_R, d / 2f);
                k.setBackground(new Probe(k, cap, d / 2f));
            }
        }
    }

    private static final WeakHashMap<View, String> pillDone = new WeakHashMap<>();

    /**
     * Gboard's chips in the top row (proactive suggestions after Rambler: close, undo, clipboard
     * "Screenshot" chip...) paint their own solid pills. Turn every such pill into a glass pill; inside
     * an already glassed key just drop the paint.
     */
    static boolean hideSpaceLabel;

    /** Space bar without "English": the language name's text goes invisible (keeps its layout). */
    private static void hideLabel(View k, boolean hide) {
        if (!(k instanceof ViewGroup)) return;
        if (!hide && k.getTag(TAG_DONE + 14) == null) return;
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        for (View v : all) if (v instanceof TextView) v.setAlpha(hide ? 0f : 1f);
        k.setTag(TAG_DONE + 14, hide ? Boolean.TRUE : null);
    }

    /**
     * A chip's visible pill: what is actually drawn inside it (text, icons, the thumbnail) plus
     * padding. Measured from the drawn leaves, transforms included, skipping anything invisible or
     * fully transparent: Gboard animates chips in, and the direct children's boxes caught the
     * animation half way (glass round the ✕ only, or ✕ + thumbnail without the text).
     */
    /** A header pill's glass re-hugs its content (chip resized, new text, ✕ laid out later). */
    static void rehugPill(View v, boolean dark, float dp) {
        if (!pillDone.containsKey(v)) return;
        String sig = v.getWidth() + "x" + v.getHeight() + dark + generation + pillRect(v, dp).toShortString();
        if (sig.equals(pillDone.get(v))) return;
        RectF r = pillRect(v, dp);
        HonorGlass.apply(v, HonorGlass.Kind.KEY, r, r.height() / 2f, dark, 0, 0, -1);
        v.setTag(TAG_CAP, r);
        v.setTag(TAG_CAP_R, r.height() / 2f);
        v.setBackground(new Probe(v, r, r.height() / 2f));
        pillDone.put(v, sig);
    }

    private static RectF pillRect(View v, float dp) {
        RectF full = new RectF(0, 0, v.getWidth(), v.getHeight());
        if (!(v instanceof ViewGroup) || ((ViewGroup) v).getChildCount() == 0) return full;
        RectF u = new RectF();
        leafUnion((ViewGroup) v, 0f, 0f, u, 0);
        if (u.isEmpty()) return full;
        RectF r = new RectF(u.left - 8 * dp, u.top - 4 * dp, u.right + 8 * dp, u.bottom + 4 * dp);
        float minH = 30 * dp;
        if (r.height() < minH) { float cy = r.centerY(); r.top = cy - minH / 2f; r.bottom = cy + minH / 2f; }
        r.intersect(full);
        return r;
    }

    private static void leafUnion(ViewGroup g, float ox, float oy, RectF u, int depth) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0 || ch.getHeight() == 0 || ch.getAlpha() < 0.05f) continue;
            RectF b = new RectF(0, 0, ch.getWidth(), ch.getHeight());
            ch.getMatrix().mapRect(b);
            b.offset(ch.getLeft() + ox, ch.getTop() + oy);
            boolean leaf = ch instanceof TextView || ch instanceof android.widget.ImageView || ch.getClass().getName().endsWith("CardView")
                    || !(ch instanceof ViewGroup) || ((ViewGroup) ch).getChildCount() == 0 || depth > 6;
            if (leaf) {
                if (ch instanceof TextView) {          // the text's own width, not the stretched view
                    TextView t = (TextView) ch;
                    CharSequence tx = t.getText();
                    if (tx == null || tx.length() == 0) tx = t.getHint();   // a hint shows too (emoji "Search")
                    if (tx == null || tx.length() == 0) continue;
                    float w = t.getPaint().measureText(tx, 0, tx.length()) + t.getTotalPaddingLeft() + t.getTotalPaddingRight();
                    if (w < b.width()) {
                        int grav = t.getGravity() & android.view.Gravity.HORIZONTAL_GRAVITY_MASK;
                        if (grav == android.view.Gravity.CENTER_HORIZONTAL) b.inset((b.width() - w) / 2f, 0);
                        else if (grav == android.view.Gravity.RIGHT || grav == android.view.Gravity.END) b.left = b.right - w;
                        else b.right = b.left + w;
                    }
                }
                if (!(ch instanceof TextView) && !(ch instanceof android.widget.ImageView) && !ch.getClass().getName().endsWith("CardView")
                        && ch.getBackground() == null && ch.getForeground() == null) continue;   // an empty spacer / focus ring
                if (u.isEmpty()) u.set(b); else u.union(b);
            } else {
                leafUnion((ViewGroup) ch, b.left, b.top, u, depth + 1);
            }
        }
    }

    /** A header key much wider than tall that isn't a suggestion: a row of chips, not an icon button. */
    static boolean wideHeaderKey(View k) {
        // toolbar icon keys are ~1.4x as wide as tall (186x131): never a chip row
        return k.getWidth() > k.getHeight() * 2.2f && !isCandidate(k) && !k.getClass().getName().contains("AccessPoint");
    }

    /**
     * Text and icons on a glassed chip take the keyboard's label colour: Gboard's dark grey was made
     * for its own white chip and vanished on the glass. Photos (the screenshot thumbnail) stay as is.
     */
    private static void paintChip(View v, int col) {
        if (v.getClass().getName().endsWith("CardView")) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getCurrentTextColor() != col) t.setTextColor(col);
        } else if (v instanceof android.widget.ImageView) {
            android.widget.ImageView iv = (android.widget.ImageView) v;
            Drawable d = iv.getDrawable();
            boolean icon = d instanceof android.graphics.drawable.VectorDrawable
                    || d instanceof android.graphics.drawable.DrawableWrapper && ((android.graphics.drawable.DrawableWrapper) d).getDrawable() instanceof android.graphics.drawable.VectorDrawable;
            if (icon) {
                android.content.res.ColorStateList want = android.content.res.ColorStateList.valueOf(col);
                if (iv.getImageTintList() == null || iv.getImageTintList().getDefaultColor() != col) iv.setImageTintList(want);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) paintChip(g.getChildAt(i), col);
        }
    }

    private static long headerTickAt;
    private static String headerShape;
    private static int headerDumps;

    /** Every ~150 ms while drawing: Gboard swaps header chips in without a layout pass we hear about. */
    private static void headerTick(View root) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - headerTickAt < 150 || !HonorGlass.available()) return;
        headerTickAt = now;
        if (!sideDone.isEmpty()) {
            int sc = labelColor(root.getContext());
            if (sc != 0) for (View b : sideDone.keySet()) paintSide(b, sc);
        }
        View hdr = headerView();
        if (hdr == null || !hdr.isAttachedToWindow() || hdr.getRootView() != root.getRootView()) return;
        float dp = root.getResources().getDisplayMetrics().density;
        headerPills(hdr, root.getWidth(), dark(root.getContext()), dp, false);
        int col = labelColor(root.getContext());
        if (col != 0) for (View p : pillDone.keySet())
            if (p != null && p.isAttachedToWindow() && p.getBackground() instanceof Probe) paintChip(p, col);
        if (headerDumps < 30) {
            StringBuilder b = new StringBuilder();
            shapeOf(hdr, b, 0);
            String s = b.toString();
            if (!s.equals(headerShape)) {
                boolean first = headerShape == null;
                headerShape = s;
                if (!first) { headerDumps++; L.d("---- header changed ----"); hdump(hdr, 0, 0, 0); }
            }
        }
    }

    private static void hdump(View v, int depth, int ox, int oy) {
        if (depth > 7 || v.getVisibility() == View.GONE) return;
        int x = ox + v.getLeft(), y = oy + v.getTop();
        if (depth > 0) {
            StringBuilder b = new StringBuilder("hd ");
            for (int i = 1; i < depth; i++) b.append("  ");
            Drawable bg = v.getBackground();
            b.append(v.getClass().getSimpleName()).append(' ').append(x).append(',').append(y).append(' ')
                    .append(v.getWidth()).append('x').append(v.getHeight())
                    .append(v.getVisibility() == View.VISIBLE ? "" : " INVIS").append(v.getAlpha() < 1f ? String.format(" a=%.2f", v.getAlpha()) : "")
                    .append(v.getScaleX() != 1f ? String.format(" sx=%.2f", v.getScaleX()) : "")
                    .append(v.getTranslationX() != 0f ? String.format(" tx=%.0f", v.getTranslationX()) : "")
                    .append(" bg=").append(bg == null ? "-" : bg instanceof Probe ? "GLASS" : dn(bg));
            if (bg instanceof Probe && v.getTag(TAG_CAP) instanceof RectF) b.append(" cap=").append(((RectF) v.getTag(TAG_CAP)).toShortString());
            L.d(b.toString());
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) hdump(((ViewGroup) v).getChildAt(i), depth + 1, depth == 0 ? 0 : x, depth == 0 ? 0 : y);
    }

    private static void shapeOf(View v, StringBuilder b, int depth) {
        if (v.getVisibility() != View.VISIBLE || depth > 8) return;
        b.append(v.getClass().getSimpleName()).append(v.getWidth() / 20).append(',');
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) shapeOf(((ViewGroup) v).getChildAt(i), b, depth + 1);
    }

    private static void headerPills(View v, int rootW, boolean dark, float dp, boolean insideGlass) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0) return;
        String cls = v.getClass().getName();
        if (cls.contains("AccessPoint")) return;                 // toolbar icons: glassed elsewhere
        if (cls.endsWith("CardView") || v instanceof android.widget.ImageView) return; // thumbnails clip to their card
        Drawable bg = v.getBackground();
        boolean softKey = cls.endsWith("SoftKeyView");
        boolean chipRow = softKey && wideHeaderKey(v);
        if (chipRow) {
            // container of chips: its own paint goes, the chips inside become glass pills
            if (bg != null && !(bg instanceof Probe)) v.setBackground(null);
        } else if (bg instanceof Probe && (v.getTag(TAG_CAP) != null || !softKey) || bg instanceof KeyDrawable || accentKeys.containsKey(v) || softKey) {
            // already glass, or a key that styleKey glasses right after this pass: never a second
            // glass inside it (was: circle glass inside the ✨ / mic key's square on the first pass)
            insideGlass = true;
        } else if (hasShape(bg) && v.getHeight() >= 24 * dp && v.getHeight() <= 64 * dp && v.getWidth() <= rootW * 0.8f) {
            if (!insideGlass && !HonorGlass.available()) return;   // fallback: keep Gboard's chip paint (nothing replaces it)
            String desc = cls.substring(cls.lastIndexOf('.') + 1) + " " + idName(v) + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + dn(bg);
            if (loggedFills.size() < 60 && loggedFills.add(desc)) L.d("header pill " + desc + (insideGlass ? " (paint dropped)" : " -> glass"));
            v.setBackground(null);
            if (!insideGlass && HonorGlass.available()) {
                RectF r = pillRect(v, dp);
                HonorGlass.apply(v, HonorGlass.Kind.KEY, r, r.height() / 2f, dark, 0, 0, -1);
                v.setTag(TAG_CAP, r);
                v.setTag(TAG_CAP_R, r.height() / 2f);
                v.setBackground(new Probe(v, r, r.height() / 2f));
                pillDone.put(v, v.getWidth() + "x" + v.getHeight() + dark + generation + r.toShortString());
                insideGlass = true;
            }
        }
        if (bg instanceof Probe && pillDone.containsKey(v)) {
            rehugPill(v, dark, dp);
            if (EmojiSearch.is(v)) EmojiSearch.follow(v);          // Gboard animates its width between passes
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) headerPills(g.getChildAt(i), rootW, dark, dp, insideGlass);
        }
    }

    private static final java.util.HashMap<Class<?>, Boolean> effectCls = new java.util.HashMap<>();

    /**
     * A background that animates itself (runs a frame callback, an animator or a RuntimeShader), as
     * opposed to a skin fill. Gboard's Rambler dot band is one: stripping it as a "skin" killed it.
     */
    static boolean isEffect(Drawable d) {
        if (d == null) return false;
        if (d instanceof android.graphics.drawable.Animatable) return true;
        if (d instanceof android.graphics.drawable.DrawableWrapper)
            return isEffect(((android.graphics.drawable.DrawableWrapper) d).getDrawable()) || effectFields(d.getClass());
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) if (isEffect(l.getDrawable(i))) return true;
            return false;
        }
        return effectFields(d.getClass());
    }

    private static boolean effectFields(Class<?> k0) {
        Boolean b = effectCls.get(k0);
        if (b != null) return b;
        boolean fx = false;
        try {
            for (Class<?> k = k0; k != null && !k.getName().startsWith("android.") && !fx; k = k.getSuperclass())
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    Class<?> t = f.getType();
                    if (t == android.view.Choreographer.FrameCallback.class || t == android.graphics.RuntimeShader.class
                            || android.animation.Animator.class.isAssignableFrom(t)) { fx = true; break; }
                }
        } catch (Throwable ignored) {}
        effectCls.put(k0, fx);
        return fx;
    }

    private static String dn(Drawable d) {
        if (d == null) return "-";
        String n = d.getClass().getSimpleName();
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            StringBuilder b = new StringBuilder(n).append('[');
            for (int i = 0; i < l.getNumberOfLayers(); i++) b.append(i > 0 ? "," : "").append(dn(l.getDrawable(i)));
            return b.append(']').toString();
        }
        if (d instanceof android.graphics.drawable.DrawableWrapper) return n + "(" + dn(((android.graphics.drawable.DrawableWrapper) d).getDrawable()) + ")";
        if (d instanceof android.graphics.drawable.StateListDrawable || d instanceof android.graphics.drawable.DrawableContainer) return n + "(" + dn(d.getCurrent() == d ? null : d.getCurrent()) + ")";
        return n;
    }

    /** A painted fill anywhere inside (wrappers, layers, ripples, state lists): Gboard's old button look. */
    private static boolean hasShape(Drawable d) {
        if (d == null) return false;
        if (isShape(d)) return true;
        if (d instanceof android.graphics.drawable.DrawableWrapper) return hasShape(((android.graphics.drawable.DrawableWrapper) d).getDrawable());
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) if (hasShape(l.getDrawable(i))) return true;
            return false;
        }
        if (d instanceof android.graphics.drawable.DrawableContainer) return d.getCurrent() != d && hasShape(d.getCurrent());
        // Gboard's own wrapper classes (obfuscated, e.g. rhk / FocusRingDrawable) without the platform base
        String n = d.getClass().getName();
        return n.endsWith("FocusRingDrawable") || (!n.startsWith("android.") && !n.startsWith("com.liquidglass") && n.indexOf('.') < 0);
    }

    private static boolean isShape(Drawable d) {
        return d instanceof GradientDrawable || d instanceof android.graphics.drawable.ShapeDrawable;
    }

    /** Remove shape fills (circle backgrounds) from a key's inner views and layered icons. */
    private static boolean fills(View v, View key, StringBuilder desc) {
        boolean found = false;
        if (v != key) {
            Drawable bg = v.getBackground();
            if (bg != null && desc != null) desc.append(" | ").append(v.getClass().getSimpleName()).append(' ').append(v.getWidth()).append("x").append(v.getHeight()).append(" bg=").append(dn(bg));
            if (hasShape(bg)) { v.setBackground(null); found = true; }
            if (v instanceof android.widget.ImageView) {
                Drawable img = ((android.widget.ImageView) v).getDrawable();
                if (desc != null) desc.append(" | img ").append(v.getWidth()).append("x").append(v.getHeight()).append(' ').append(dn(img));
                if (img instanceof android.graphics.drawable.LayerDrawable) {
                    android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) img;
                    for (int i = 0; i < l.getNumberOfLayers(); i++) {
                        if (isShape(l.getDrawable(i)) && l.getDrawable(i).getAlpha() != 0) { l.getDrawable(i).setAlpha(0); found = true; }
                    }
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) found |= fills(g.getChildAt(i), key, desc);
        }
        return found;
    }

    private static void collectKeys(ViewGroup g, ArrayList<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) out.add(v);
            else if (v instanceof ViewGroup) collectKeys((ViewGroup) v, out);
        }
    }

    private static final int TAG_KEYS = 0x6c6b0013;
    private static long guardRanAt;

    /**
     * Last line of defence, before every frame: no key (or anything inside it) may draw Gboard's own
     * skin over the glass, whatever path Gboard used to set it (inner holders, state changes,
     * theme refresh, no layout pass). Inner fills are dropped on the spot; a key that lost its
     * glass entirely gets a synchronous glass pass (rate limited, so a stubborn view can't loop).
     */
    @SuppressWarnings("unchecked")
    private static void guard(View root, Runnable restyle) {
        if (root.getWidth() == 0 || root.getWindowVisibility() != View.VISIBLE) return;
        Context c = root.getContext();
        if (!Prefs.b(c, Prefs.GLASS_ON)) return;
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            // every frame: Gboard repaints the bar colour on each layout switch (letters <-> numbers),
            // a throttled check let it show for a few frames = flicker. The colour check is a field read.
            clearBottomFills(root, root, 0, root.getHeight() * 0.6f, 64 * root.getResources().getDisplayMetrics().density);
            // window attributes are NOT re-written per frame: Gboard re-applies its bar colour on every
            // layout and each window write re-laid out the keyboard: a ping-pong that made Gboard's
            // resize overlay jump. The strip itself is handled at view level (padding paint, spacer,
            // nav frame glass); the window colour is set on show only.
            Window nw = imeWindow != null ? imeWindow.get() : null;
            long nb = android.os.SystemClock.uptimeMillis();
            if (nw == null || nb - navBarAt > 1000) { navBarAt = nb; navBarViews(root); }
            else {
                // Gboard re-paints the bottom on layout changes: catch it before this frame draws
                View nf = imeNavFrame != null ? imeNavFrame.get() : null;
                if (nw.getNavigationBarColor() != Color.TRANSPARENT) navBar(root);
                else if (nf != null && nf.getBackground() != null) navBarViews(root);
            }
        }
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            try { headerTick(root); } catch (Throwable t) { L.e("header tick", t); }
        }
        Drawable rb = root.getBackground();
        if (rb != null && !(rb instanceof BodyDrawable) && !(rb instanceof HonorBodyDrawable) && HonorGlass.available()) root.setBackground(null);
        Object o = root.getTag(TAG_KEYS);
        if (!(o instanceof ArrayList)) return;
        boolean lost = false;
        int lc = labelColor(c);
        for (View k : (ArrayList<View>) o) {
            if (k.getWidth() == 0 || !k.isAttachedToWindow() || k.getVisibility() != View.VISIBLE) continue;
            Drawable bg = k.getBackground();
            if (!(bg instanceof Probe) && !(bg instanceof KeyDrawable)) {
                if (!lost) lostWhat = k.getClass().getSimpleName() + " " + idName(k) + " bg=" + (bg == null ? "null" : bg.getClass().getSimpleName());
                lost = true;
                continue;
            }
            if (k instanceof ViewGroup && (innerFill((ViewGroup) k) || (k.getForeground() != null && paintsShape(k.getForeground(), 0)))) { trace("strip " + idName(k)); stripBackgrounds(k); }
            Object ls = k.getTag(TAG_LBLOBJ);
            if (ls != null && k.getTag(TAG_CAP) != null) {
                TextView mt = mainText(k);
                Object now = mt != null ? mt.getText() : null;
                if (now != ls && (now == null || !now.toString().equals(ls.toString()))) {
                    styled.remove(k);                       // new label at the same key size: re-centre its cap
                    k.setTag(TAG_LBLOBJ, null);
                    relabel = true;
                }
            }
            Object kw = k.getTag(TAG_WORD);
            if (kw instanceof String && HonorGlass.available() && Prefs.b(c, Prefs.KEY_GLASS)) {      // suggestion changed: re-hug the new word
                TextView lt = firstText(k);
                String cur = lt != null && lt.getText() != null ? lt.getText().toString() : "";
                if (!cur.equals(kw) && lt != null) candidatePill(k, lt, cur, dark(c), k.getResources().getDisplayMetrics().density);
            }
            Object kc = k.getTag(TAG_CAP);
            if (kc instanceof RectF && !hintCurrent(k, (RectF) kc)) placeHints(k, (RectF) kc, k.getResources().getDisplayMetrics().density);
            if (lc != 0 || k.getTag(TAG_LBL) != null) labelCheck(k, lc);
        }
        if (relabel) {
            relabel = false;
            root.removeCallbacks(restyle);
            root.post(restyle);
        }
        if (lost) {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - guardRanAt < 120) return;
            guardRanAt = now;
            root.removeCallbacks(restyle);
            trace("guard lost " + lostWhat);
            restyle.run();
        }
    }

    private static String lostWhat;
    private static boolean relabel;
    private static final int TAG_LBLOBJ = 0x6c6b001f;
    private static int traceN;
    private static long traceAt;
    private static final java.util.HashMap<String, Integer> traceWhy = new java.util.HashMap<>();

    /** Diagnostics: how often and why the glass pass is re-run (logs once per second when busy). */
    private static void trace(String why) {
        traceN++;
        Integer c = traceWhy.get(why);
        traceWhy.put(why, c == null ? 1 : c + 1);
        long now = android.os.SystemClock.uptimeMillis();
        if (now - traceAt > 1000) {
            if (traceN > 3) L.d("churn x" + traceN + "/s " + traceWhy);
            traceN = 0;
            traceWhy.clear();
            traceAt = now;
        }
    }

    /** Cheap per-frame check: first label off colour -> repaint the key's labels. */
    private static void labelCheck(View k, int lc) {
        TextView t = firstText(k);
        boolean off = t != null && lc != 0 && t.getCurrentTextColor() != lc;
        if (off || (lc == 0 && k.getTag(TAG_LBL) != null)) {
            trace("label");
            paintLabels(k, lc);
            k.setTag(TAG_LBL, lc != 0 ? Boolean.TRUE : null);   // key-level marker: labels were recoloured
        } else if (lc != 0 && k.getTag(TAG_LBL) == null) {
            paintLabels(k, lc);                                     // icons-only keys (shift, delete, mic)
            k.setTag(TAG_LBL, Boolean.TRUE);
        }
    }

    private static boolean innerFill(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getBackground() != null && !ch.getClass().getName().endsWith("CardView")) return true;
            if (ch instanceof ViewGroup && !(ch instanceof TextView) && innerFill((ViewGroup) ch)) return true;
        }
        return false;
    }

    /** Gboard's toolbar row (access points / proactive chips), or null. */
    static View header(View root) {
        return findById(root, "keyboard_header_view_holder");
    }

    /** The glassed letter key nearest the middle of the board: its backdrop = what is behind the keys. */
    private static View sampleKey(View root, ArrayList<View> keys, Rect slab) {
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

    /**
     * Universal path: the IME window's navigation-bar strip (below Gboard's view, Gboard paints it
     * in the theme colour: a white bar under the glass in light mode) gets the same glass, flat.
     */
    private static void universalNavStrip(View root, boolean dark, float dp) {
        View decor = root.getRootView();
        if (decor == null || decor == root) return;
        universalNavColor(root, dark);
        int[] rl = new int[2];
        root.getLocationInWindow(rl);
        ArrayList<View> strips = new ArrayList<>();
        collectOutside(decor, root, rl[1] + root.getHeight(), strips);
        for (View v : strips) {
            if (v.getClass().getName().endsWith("NavigationBarFrame")) continue;
            Drawable bg = v.getBackground();
            if (bg instanceof BodyDrawable && ((BodyDrawable) bg).dark == dark) continue;
            BodyDrawable nav = new BodyDrawable(v, dark, dp);
            nav.flat = true;
            v.setBackground(nav);
            nav.setSlab(new Rect(0, 0, v.getWidth(), v.getHeight()));
        }
    }

    /**
     * The gesture-bar area below the keyboard is outside the IME window: the system paints it in
     * the IME window's navigation-bar colour, which Gboard sets to its light theme grey (a white bar
     * under dark glass). Match the glass instead, every show, with the contrast scrim off.
     */
    static void universalNavColor(View root, boolean dark) { navBar(root); }

    private static WeakReference<Window> imeWindow;

    /**
     * Seamless navigation bar (both paths): the strip with the hide / switch-keyboard buttons is the
     * window's navigation-bar colour, drawn by the decor ON TOP of the keyboard, and Gboard repaints
     * it with its theme colour on every show (a white bar under the glass). Keep it transparent so
     * the glass slab, which already reaches the bottom of the window, continues under the buttons,
     * and give the buttons the same colour as the key labels. Cheap: field reads unless changed.
     */
    private static WeakReference<View> imeNavFrame;

    /** The IME's nav-button strip (hide-keyboard chevron), if seen. */
    static View navFrame() {
        return imeNavFrame != null ? imeNavFrame.get() : null;
    }
    private static long navBarAt;
    private static final java.util.HashSet<String> navLogged = new java.util.HashSet<>();

    /**
     * Android's own IME navigation-bar frame (holds the hide-keyboard button) sits in the keyboard
     * window below Gboard's keys; the system / Gboard give it an opaque fill on show. Clear it, and
     * the fill of its children, so the glass behind shows through.
     */
    private static void clearImeNavFrame(View decor) {
        View f = imeNavFrame != null ? imeNavFrame.get() : null;
        if (f == null || f.getRootView() != decor) {
            f = findByClass(decor, "android.inputmethodservice.navigationbar.NavigationBarFrame");
            if (f == null) return;
            imeNavFrame = new WeakReference<>(f);
        }
        clearFills(f, 0);
        if (HonorGlass.available() && f.getWidth() > 0 && f.getHeight() > 0) {
            boolean dark = dark(f.getContext());
            String sig = generation + ":" + dark + ":" + f.getWidth() + "x" + f.getHeight() + ":" + HonorGlass.aiEdgeOn();
            // Honor's material can't draw in this strip (the IME window's nav-bar inset): a drawn layer
            // continues the glass there instead: matching tint over the window blur, and the keyboard's
            // rim running down the sides and round the bottom (the AI rainbow too)
            if (!navSig(f, dark).equals(f.getTag(TAG_HOLD + 1))) navStripGlass(f, dark);
            if (f.getBackground() != null) f.setBackground(null);
        }
    }

    /**
     * Gboard's InputView paints its bottom padding (the gesture-bar strip) with a solid theme colour
     * in onDraw, every frame: that is the white bar under the glass. Its Paint (the only Paint field
     * of InputView, found by type, so any Gboard version) gets a "keep destination" blend mode, so
     * the fill draws nothing and the glass slab continues under the navigation buttons.
     */
    /** Glass turned off: Gboard's own gesture-bar fill comes back. */
    static void restorePaddingFill(View root) {
        if (root.getTag(TAG_DONE + 8) == null) return;
        root.setTag(TAG_DONE + 8, null);
        try {
            for (Class<?> k = root.getClass(); k != null && k != android.widget.FrameLayout.class; k = k.getSuperclass())
                for (java.lang.reflect.Field fl : k.getDeclaredFields()) {
                    if (fl.getType() != android.graphics.Paint.class || java.lang.reflect.Modifier.isStatic(fl.getModifiers())) continue;
                    fl.setAccessible(true);
                    android.graphics.Paint p = (android.graphics.Paint) fl.get(root);
                    if (p != null) p.setXfermode(null);
                }
            root.invalidate();
        } catch (Throwable t) {
            L.e("padding fill restore", t);
        }
    }

    static void killPaddingFill(View root) {
        // re-checked on every call (at most ~1/s): Gboard may hand the view a fresh Paint
        int n = 0;
        try {
            for (Class<?> k = root.getClass(); k != null && k != android.widget.FrameLayout.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field fl : k.getDeclaredFields()) {
                    if (fl.getType() != android.graphics.Paint.class || java.lang.reflect.Modifier.isStatic(fl.getModifiers())) continue;
                    fl.setAccessible(true);
                    android.graphics.Paint pt = (android.graphics.Paint) fl.get(root);
                    if (pt == null || pt.getXfermode() != null) continue;
                    pt.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST));
                    n++;
                }
            }
            if (n > 0) { root.invalidate(); L.d("gesture-bar fill disabled (" + n + " paint)"); }
            root.setTag(TAG_DONE + 8, Boolean.TRUE);
        } catch (Throwable t) {
            L.e("padding fill", t);
        }
    }

    private static void clearFills(View v, int depth) {
        Drawable bg = v.getBackground();
        String cls = v.getClass().getSimpleName();
        if (bg != null && !(bg instanceof BodyDrawable) && !(bg instanceof StripDrawable) && !cls.equals("KeyButtonView")) {      // buttons keep their ripple
            String what = cls + " " + bg.getClass().getSimpleName()
                    + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : "");
            if (navLogged.add(what)) L.d("ime nav fill cleared: " + what);
            v.setBackground(null);
        }
        if (v instanceof ViewGroup && depth < 4)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) clearFills(((ViewGroup) v).getChildAt(i), depth + 1);
    }

    private static View findByClass(View v, String name) {
        if (v.getClass().getName().equals(name)) return v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                View r = findByClass(((ViewGroup) v).getChildAt(i), name);
                if (r != null) return r;
            }
        return null;
    }

    private static final java.util.HashSet<String> bottomLogged = new java.util.HashSet<>();

    /**
     * Every frame: Gboard briefly paints thin layout views at the bottom of the keyboard (the spacer
     * between the last key row and the navigation buttons) in its theme colour while switching
     * layouts (letters <-> numbers): a 1-3 frame white flash under the glass. Shallow layout views
     * only (keys are deeper and have their own guard); plain colour fills only.
     */
    private static void clearBottomFills(View root, View v, int depth, float minTop, float maxH) {
        if (depth > 0 && v.getHeight() > 0 && v.getHeight() < maxH && v.getTag(TAG_DONE) == null
                && v.getWidth() >= root.getWidth() * 0.9f && !(v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0)) {
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable && ((ColorDrawable) bg).getAlpha() > 0) {
                int[] l = new int[2];
                v.getLocationInWindow(l);
                int[] r = new int[2];
                root.getLocationInWindow(r);
                if (l[1] - r[1] >= minTop) {
                    String what = v.getClass().getSimpleName() + " " + idName(v) + " h=" + v.getHeight();
                    if (bottomLogged.add(what)) L.d("bottom fill cleared: " + what + String.format(" #%08x", ((ColorDrawable) bg).getColor()));
                    trace("bottomfill");
                    v.setBackground(null);
                }
            }
        }
        if (depth < 4 && v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) clearBottomFills(root, g.getChildAt(i), depth + 1, minTop, maxH);
        }
    }

    /** View-level part of the seamless bar (no window writes): safe every frame. */
    static void navBarViews(View root) {
        try {
            Window w = imeWindow != null ? imeWindow.get() : null;
            if (w == null) { navBar(root); return; }
            if (w.getDecorView() != root.getRootView()) return;
            clearImeNavFrame(w.getDecorView());
            if (root.getClass().getName().endsWith(".InputView")) killPaddingFill(root);
        } catch (Throwable t) {
            L.e("nav bar views", t);
        }
    }

    private static int navWrites;
    private static long navWritesAt;

    static void navBar(View root) {
        try {
            Window w = imeWindow != null ? imeWindow.get() : null;
            if (w == null) {
                InputMethodService ims = findIms(root.getContext());
                if (ims == null || ims.getWindow() == null || ims.getWindow().getWindow() == null) return;
                w = ims.getWindow().getWindow();
                imeWindow = new WeakReference<>(w);
            }
            if (w.getDecorView() != root.getRootView()) {
                // a popup window, or a new keyboard window after the IME restarted: re-resolve once
                InputMethodService ims = findIms(root.getContext());
                Window nw = ims != null && ims.getWindow() != null ? ims.getWindow().getWindow() : null;
                if (nw == null || nw.getDecorView() != root.getRootView()) return;
                w = nw;
                imeWindow = new WeakReference<>(w);
            }
            clearImeNavFrame(w.getDecorView());
            if (root.getClass().getName().endsWith(".InputView")) killPaddingFill(root);
            if ((w.getAttributes().flags & WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) == 0)
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            if (w.getNavigationBarColor() != Color.TRANSPARENT) {
                w.setNavigationBarColor(Color.TRANSPARENT);
                long now = android.os.SystemClock.uptimeMillis();
                navWrites++;
                if (now - navWritesAt > 2000) { L.d("nav bar colour re-set x" + navWrites); navWrites = 0; navWritesAt = now; }
            }
            if (w.getNavigationBarDividerColor() != Color.TRANSPARENT) w.setNavigationBarDividerColor(Color.TRANSPARENT);
            if (w.isNavigationBarContrastEnforced()) w.setNavigationBarContrastEnforced(false);
            android.view.WindowInsetsController ic = w.getInsetsController();
            if (ic != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                int lc = labelColor(root.getContext());
                boolean darkIcons = lc != 0 ? (lc & 0xff) < 0x80 : !dark(root.getContext());
                int want = darkIcons ? mask : 0;
                if ((ic.getSystemBarsAppearance() & mask) != want) ic.setSystemBarsAppearance(want, mask);
            }
        } catch (Throwable t) {
            L.e("nav bar", t);
        }
    }

    /** Universal path: shown -> retry the system blur; hidden -> no key may stay merged or hidden. */
    private static void universalWindow(View root, boolean shown) {
        try {
            if (shown) {
                if (root.getBackground() instanceof BodyDrawable) ((BodyDrawable) root.getBackground()).retryBlur();
                universalNavColor(root, dark(root.getContext()));
                return;
            }
            Object o = root.getTag(TAG_KEYS);
            if (!(o instanceof ArrayList)) return;
            for (Object k : (ArrayList<?>) o) {
                if (((View) k).getBackground() instanceof KeyDrawable) {
                    KeyDrawable kd = (KeyDrawable) ((View) k).getBackground();
                    kd.merge(null, 0, 0);
                    kd.hide(false);
                }
                Universal.lens((View) k, 0f, 0, 0);
            }
        } catch (Throwable t) {
            L.e("universal window", t);
        }
    }

    /** Put a key's own cap glass back (after a liquid merge was torn down). */
    static void reglass(View k) {
        Object c = k.getTag(TAG_CAP);
        if (!HonorGlass.available()) {      // universal: the drawn cap stands alone again
            if (k.getBackground() instanceof KeyDrawable) { ((KeyDrawable) k.getBackground()).merge(null, 0, 0); ((KeyDrawable) k.getBackground()).hide(false); }
            return;
        }
        if (!(c instanceof RectF)) return;
        RectF r = (RectF) c;
        float dp = k.getResources().getDisplayMetrics().density;
        HonorGlass.apply(k, kindOf(k), r, capRadius(k, r, dp), dark(k.getContext()), 0, 0, -1);
    }

    /** A visible key the glass pass would style that still wears Gboard's skin (or none of ours). */
    /** Cheap structural signature: views, visibility and sizes (not backgrounds / colours). */
    private static int layoutSig(View v, int depth) {
        int h = v.getVisibility() * 31 + v.getWidth() * 7 + v.getHeight();
        if (v instanceof ViewGroup && depth < 10) {
            ViewGroup g = (ViewGroup) v;
            h = h * 31 + g.getChildCount();
            for (int i = 0; i < g.getChildCount(); i++) h = h * 31 + layoutSig(g.getChildAt(i), depth + 1);
        }
        return h;
    }

    private static long layoutBurstAt;
    private static int layoutBurst;

    /** Keys still wearing Gboard's own skin (newly inflated), not merely resized. */
    private static boolean hasFresh(ViewGroup g, int rootW) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) {
                if (v.getWidth() == 0 || v.getHeight() == 0) continue;
                if (!(v.getWidth() < rootW * 0.7f || isCandidate(v))) continue;
                Drawable bg = v.getBackground();
                if (!(bg instanceof Probe) && !(bg instanceof KeyDrawable)) return true;
            } else if (v instanceof ViewGroup) {
                if (hasFresh((ViewGroup) v, rootW)) return true;
            }
        }
        return false;
    }

    private static boolean hasUnstyled(ViewGroup g, int rootW) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) {
                if (v.getWidth() == 0 || v.getHeight() == 0) continue;
                if (!(v.getWidth() < rootW * 0.7f || isCandidate(v))) continue;
                Drawable bg = v.getBackground();
                if (!(bg instanceof Probe) && !(bg instanceof KeyDrawable)) return true;
                if (bg instanceof Probe && sizeChanged(v)) return true;
            } else if (v instanceof ViewGroup) {
                if (hasUnstyled((ViewGroup) v, rootW)) return true;
            }
        }
        return false;
    }

    /** Key resized since its glass was shaped (Gboard reuses key views across layouts). */
    private static boolean sizeChanged(View k) {
        String s = styled.get(k);
        if (s == null) return true;
        int x = s.lastIndexOf(':' + "" + k.getWidth() + "x" + k.getHeight() + ":");
        return x < 0;
    }

    /** Key preview bubbles, long-press accent pickers and other Gboard popups. */
    public static void popup(final View v) {
        try {
            L.init(v.getContext());
            if (!Prefs.b(v.getContext(), Prefs.GLASS_ON) || !Prefs.b(v.getContext(), Prefs.POPUP_GLASS)) return;
            v.post(new Runnable() {
                @Override public void run() {
                    try { stylePopup(v); } catch (Throwable t) { L.e("popup failed", t); }
                }
            });
            if (v.getTag(TAG_DONE + 12) != null) return; // listeners already registered for this popup
            v.setTag(TAG_DONE + 12, Boolean.TRUE);
            v.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    try {
                        View b = bubbleOf(v);
                        if (b != null && b.getBackground() != null && !ours(b.getBackground())) { styled.remove(v); stylePopup(v); }
                        else stylePopup(v);   // no-op unless the backdrop flipped light/dark (sig check)
                        // the preview letter sits on a lens that shows the app behind: same black /
                        // white rule as the keys (white letter vanished on the lens over white apps)
                        // popup letters contrast with the popup's own glass, not the app behind it
                        Context pc = v.getContext();
                        boolean glassy = Prefs.b(pc, Prefs.GLASS_ON) && Prefs.b(pc, Prefs.POPUP_GLASS);
                        paintLabels(v, !glassy ? 0 : dark(pc) ? 0xffffffff : 0xff000000);
                    } catch (Throwable t) { L.e("popup predraw", t); }
                    return true;
                }
            });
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

    /** Every SoftKeyView: if it lives outside the main keyboard (a popup window), glass that window. */
    public static void key(View k) {
        try {
            View root = k.getRootView();
            if (root != null && root.getTag(TAG_DONE) == null && !(isInInputView(k))) {
                root.setTag(TAG_POPUP_ROOT, Boolean.TRUE);
                attach(root);
            }
        } catch (Throwable t) {
            L.e("key hook failed", t);
        }
    }

    private static boolean isInInputView(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            if (((View) p).getTag(TAG_DONE) != null) return true;
        }
        return false;
    }

    /** Smart contrast flipped: restyle everything and recolour the labels. */
    static void contrastChanged(View root) {
        generation++;
        root.removeCallbacks((Runnable) root.getTag(TAG_SIG));
        root.post((Runnable) root.getTag(TAG_SIG));
    }

    /** Re-apply only the body/panel glass (adaptive tint changed): no key restyle. */
    /**
     * The glass under the keyboard (behind the nav buttons): its shape reaches far above the view,
     * where it is clipped, so no top rim is drawn: its side and bottom rims continue the keyboard's
     * own, one U-shaped edge (and the Rambler / AI rainbow wraps around the bottom too).
     */
    /**
     * The keyboard body glass lives on the keyboard's parent container (the IME's inputArea, same
     * size, no padding) rather than on Gboard's InputView: Honor's material stops at the InputView's
     * bottom padding, which is the strip behind the nav buttons. On the parent it reaches the window's
     * bottom edge, under the keys and the nav buttons alike: one glass, its rim and the AI rainbow
     * wrap all the way round. Popups keep their own root.
     */
    /**
     * The strip behind the nav buttons: the same material and mode as the body right now (PANEL while
     * the emoji / toolbar panel is open), its shape reaching far above the view (clipped), so no top
     * rim: its sides and bottom continue the body's rim, the AI rainbow too.
     */
    /**
     * The keyboard reaches the bottom of the screen (docked, any phone): only then does the display's
     * own corner cut the glass. Floating / one-handed / tablet-raised keyboards keep their corners.
     */
    static boolean dockedAtBottom(View root, Rect slab) {
        try {
            if (slab == null || slab.bottom < root.getHeight() - 4) return false;
            int[] p = new int[2];
            root.getLocationOnScreen(p);
            int screenH = root.getResources().getDisplayMetrics().heightPixels;
            android.view.WindowMetrics wm = root.getContext().getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
            if (wm != null) screenH = wm.getBounds().height();
            return p[1] + slab.bottom >= screenH - 4;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean navStripGlass(View f, boolean dark) {
        float dp = f.getResources().getDisplayMetrics().density;
        // its top sits on the keyboard's top with the body's own rounded corners (reaching -4000 left
        // square grey corners beside the body's round ones); clipped to the strip, no top rim shows
        RectF shape = new RectF(0, navTop(f), f.getWidth(), f.getHeight() + 600);
        f.setTag(TAG_HOLD + 1, navSig(f, dark));
        return HonorGlass.apply(f, lastPanel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, shape, 28 * dp, dark, 0, 0, -1);
    }

    private static String navSig(View f, boolean dark) {
        return generation + ":" + dark + ":" + lastPanel + ":" + f.getWidth() + "x" + f.getHeight() + ":" + Math.round(navTop(f));
    }

    /** The keyboard slab's top in the strip's coordinates (far above it when unknown). */
    private static float navTop(View f) {
        View root = bodyRoot();
        if (root == null || root.getRootView() != f.getRootView()) return -4000;
        Object o = root.getTag(TAG_SIG + 1);
        if (!(o instanceof Rect) || ((Rect) o).isEmpty()) return -4000;
        int[] a = new int[2], b = new int[2];
        root.getLocationInWindow(a);
        f.getLocationInWindow(b);
        float top = a[1] + ((Rect) o).top - b[1];
        return top < 0 ? top : -4000;
    }

    static View bodyHost(View root) {
        if (root.getTag(TAG_POPUP_ROOT) != null || !(root.getParent() instanceof ViewGroup)) return root;
        View p = (View) root.getParent();
        if ("inputArea".equals(idName(p)) && p.getPaddingTop() == 0 && p.getPaddingBottom() == 0
                && p.getWidth() >= root.getWidth() && p.getHeight() >= root.getHeight()) return p;
        return root;
    }

    /**
     * The keyboard body on Honor: ONE drawn surface from the top of the keyboard to the bottom of the
     * screen, over the real window blur, using the BODY material's exact colour stack. (Honor's
     * material can't draw in the IME's nav-bar inset, so a material body always ended in a band
     * above the nav buttons.) Keys stay real liquid-glass lenses on top; the rim and the AI rainbow
     * are drawn round the whole shape.
     */
    /**
     * Keyboard body: Honor's real liquid-glass material on the InputView (the drawn surface lost the
     * material's own blur and frost). The strip behind the nav buttons, where this material can't
     * reach, gets its own piece of the SAME material and mode (navStripGlass): one look from the keys
     * to the screen edge, one rim, and the AI rainbow round both.
     */
    private static boolean applyBody(View root, boolean panel, RectF r, boolean dark, float dp) {
        if (root.getTag(0x6c6b0023) == null) {
            root.setTag(0x6c6b0023, Boolean.TRUE);
            View host = bodyHost(root);
            if (host != root) HonorGlass.clear(host);              // material briefly lived on inputArea
            if (root.getBackground() instanceof HonorBodyDrawable) root.setBackground(null);
        }
        if (root.getBackground() instanceof HonorBodyDrawable) root.setBackground(null);
        lastPanel = panel;
        if (root.getTag(TAG_POPUP_ROOT) == null) bodyRootRef = new java.lang.ref.WeakReference<>(root);   // the keyboard, never a popup's own root
        boolean ok = HonorGlass.apply(root, panel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, r, 28 * dp, dark, 0, 0, -1);
        View f = imeNavFrame != null ? imeNavFrame.get() : null;
        if (f != null && f.isAttachedToWindow() && f.getWidth() > 0 && f.getRootView() == root.getRootView()) navStripGlass(f, dark);
        return ok;
    }

    static void refreshBody(View root) {
        try {
            if (!Prefs.b(root.getContext(), Prefs.GLASS_ON)) return;
            Object r = root.getTag(TAG_SIG + 1);
            if (!(r instanceof Rect) || ((Rect) r).isEmpty()) return;
            float dp = root.getResources().getDisplayMetrics().density;
            boolean dark = dark(root.getContext());
            applyBody(root, lastPanel, new RectF((Rect) r), dark, dp);
        } catch (Throwable t) {
            L.e("tint refresh", t);
        }
    }

    private static boolean lastPanel;
    private static java.lang.ref.WeakReference<View> bodyRootRef;

    /** The keyboard root that wears the body glass (for {@link Focus}), or null. */
    static View bodyRoot() {
        View r = bodyRootRef != null ? bodyRootRef.get() : null;
        return r != null && r.isAttachedToWindow() ? r : null;
    }

    /** The glass slab in the root's own coordinates (the whole root when unknown). */
    static Rect bodyRect(View root) {
        Object r = root.getTag(TAG_SIG + 1);
        if (r instanceof Rect && !((Rect) r).isEmpty()) return new Rect((Rect) r);
        return new Rect(0, 0, root.getWidth(), root.getHeight());
    }

    private static void listenPrefs(Context c) {
        if (prefListener != null) return;
        prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                generation++;
                for (WeakReference<View> w : roots) {
                    View r = w.get();
                    if (r != null && r.isAttachedToWindow()) {
                        // a slider changed in the settings page: the keyboard window is hidden, its surface
                        // gone, so glass applied to the keys now never reaches the compositor, yet the keys
                        // are marked as styled for the new generation. Re-glass every key when it is shown.
                        if (r.getWindowVisibility() != View.VISIBLE) r.setTag(TAG_STALE, Boolean.TRUE);
                        r.removeCallbacks((Runnable) r.getTag(TAG_SIG));
                        r.post((Runnable) r.getTag(TAG_SIG));
                    }
                }
            }
        };
        Prefs.get(c).registerOnSharedPreferenceChangeListener(prefListener);
        try {
            android.database.ContentObserver obs = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                @Override public void onChange(boolean self) {
                    SystemGlass.invalidate();
                    L.d("system glass changed: " + SystemGlass.describe(appCtx));
                    prefListener.onSharedPreferenceChanged(null, "system");
                }
            };
            appCtx = c.getApplicationContext();
            for (String k : SystemGlass.KEYS) {
                c.getContentResolver().registerContentObserver(android.provider.Settings.System.getUriFor(k), false, obs);
            }
            L.d("system glass: " + SystemGlass.describe(c));
        } catch (Throwable t) {
            L.e("system glass observer failed", t);
        }
    }

    private static Context appCtx;

    static final int TAG_CAP = 0x6c6b0010;
    private static final int TAG_STALE = 0x6c6b0031;
    private static final int TAG_POPUP_ROOT = 0x6c6b0011;
    private static final int TAG_REFRESH = 0x6c6b0012;

    /**
     * SoftKeyView.setBackgroundDrawable hook. Gboard re-skins keys on every refresh; once a key wears
     * our glass, its own fills (the pill-shaped action key, state tints) are refused.
     * @return true to swallow Gboard's background
     */
    public static boolean keyBackground(View k, Drawable d) {
        try {
            if (d instanceof Probe || d instanceof KeyDrawable) return false;
            if (k.getTag(TAG_CAP) == null && !(k.getBackground() instanceof Probe)) return false; // not styled yet
            // a glassed key: Gboard clearing it (null) would drop the glass until the guard repaints
            if (!Prefs.b(k.getContext(), Prefs.GLASS_ON)) return false;
            refreshBeforeDraw(k);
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
    /** Set from the active Gboard theme's key label colour; null until a keyboard was seen. */
    private static Boolean themeDark;

    /**
     * Dark glass or light glass. Follows the Gboard theme actually in use (light letters -> dark
     * glass, dark letters -> light glass), so any theme stays readable; falls back to night mode.
     */
    private static boolean privacyDone;

    /** "Improve for everyone" (federated training) and usage statistics off. */
    private static void privacyDefaults(Context c) {
        if (privacyDone) return;
        try {
            SharedPreferences gp = c.getApplicationContext().getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            privacyDone = true;   // set only once Gboard's prefs were readable (not before first unlock)
            // once per install: a user who turns them back on keeps their choice
            if (!gp.getBoolean("lkb_privacy_defaults_done", false)) {
                gp.edit().putBoolean("user_enable_federated_training", false).putBoolean("enable_user_metrics", false)
                        .putBoolean("lkb_privacy_defaults_done", true).apply();
                L.d("privacy: federated training + usage metrics off");
            }
        } catch (Throwable t) {
            L.e("privacy defaults", t);
        }
    }

    static boolean dark(Context c) {
        // adaptive labels on: letters pick their own colour from the app behind, so the glass no
        // longer has to follow Gboard's light/dark theme. Always the clear (smoky) glass: Gboard's
        // light theme made it milky whenever system dark mode was off.
        if (Prefs.b(c, Prefs.ADAPT_COLOR) && HonorGlass.available()) return true;
        if (themeDark != null) return themeDark;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static final int TAG_ORIG_COLOR = 0x6c6b0015;
    private static final int TAG_LBL = 0x6c6b0016;
    private static final int TAG_RETRY = 0x6c6b0017;   // key's labels carry our adaptive colour

    /** Wanted label colour, or 0 to leave Gboard's own (adaptive colour off / backdrop unknown). */
    private static int labelColor(Context c) {
        if (!Prefs.b(c, Prefs.ADAPT_COLOR) || !Prefs.b(c, Prefs.GLASS_ON)) return 0;   // 0 = Gboard's own colours (restores)
        if (!HonorGlass.available()) return 0;   // no colour pick off MagicOS 11: keep the theme's own (readable) labels
        int a = Tint.labelArgb();                                   // gliding greys included (Honor-style spring)
        return a != 0 ? a : 0xffffffff;                             // white until the first sample: clear glass is dark
    }

    /** Backdrop flipped bright/dark: recolour every key label and icon now (no glass rebuild). */
    static void recolor(View root) {
        try {
            Object o = root.getTag(TAG_KEYS);
            if (!(o instanceof ArrayList)) return;
            int col = labelColor(root.getContext());
            for (Object k : (ArrayList<?>) o) { paintLabels((View) k, col); ((View) k).setTag(TAG_LBL, col != 0 ? Boolean.TRUE : null); }
            root.invalidate();
        } catch (Throwable t) {
            L.e("recolor", t);
        }
    }

    /** Text and icons inside a key take {@code col} (0 = restore Gboard's colours). */
    private static TextView paintMain;

    /** Adaptive label colour for a key: the main label full strength, hint labels softer. */
    private static void paintLabels(View v, int col) {
        paintMain = col != 0 && !(v instanceof TextView) ? mainText(v) : null;
        try { paintLabels0(v, col); } finally { paintMain = null; }
    }

    private static final int TAG_PAINTED = 0x6c6b0028;

    private static void paintLabels0(View v, int colIn) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            int col = colIn != 0 && paintMain != null && t != paintMain ? (colIn & 0x00ffffff) | 0x8c000000 : colIn;
            Object orig = t.getTag(TAG_ORIG_COLOR);
            int cur = t.getCurrentTextColor();
            if (col != 0) {
                Object mine = t.getTag(TAG_PAINTED);
                boolean ours = (mine instanceof Integer && cur == (Integer) mine)                 // last colour we set (mid-glide greys too)
                        || cur == 0xff000000 || cur == 0xffffffff || cur == 0x8c000000 || cur == 0x8cffffff;
                if (orig == null ? !ours || cur != col : (cur != col && !ours && cur != (Integer) orig)) t.setTag(TAG_ORIG_COLOR, cur);
                if (cur != col) { t.setTextColor(col); t.setTag(TAG_PAINTED, col); }
            } else if (orig != null) {
                if (cur != (Integer) orig) t.setTextColor((Integer) orig);
                t.setTag(TAG_ORIG_COLOR, null);
            }
        } else if (v instanceof ImageView) {
            ImageView iv = (ImageView) v;
            int col = colIn;
            Object had = iv.getTag(TAG_ORIG_COLOR);
            if (col != 0) {
                if (!Integer.valueOf(col).equals(had)) {
                    iv.setColorFilter(col, android.graphics.PorterDuff.Mode.SRC_IN);
                    iv.setTag(TAG_ORIG_COLOR, col);
                }
            } else if (had != null) {
                iv.clearColorFilter();
                iv.setTag(TAG_ORIG_COLOR, null);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getClass().getName().endsWith("CardView")) continue; // clipboard thumbnails keep their pixels
                paintLabels0(ch, colIn);
            }
        }
    }

    private static void detectTheme(ArrayList<View> keys) {
        // adaptive labels on: the colours on screen are ours, not the theme's. Keep the theme seen
        // before recolouring (was: black labels flipped the whole keyboard to milky light glass)
        if (themeDark != null && keys.size() > 0 && labelColor(keys.get(0).getContext()) != 0) return;
        // vote over the main (largest) label of up to 9 keys: one key's small hint label (other
        // scripts, e.g. Tamil) used to decide alone and flipped the glass to milky light
        int votesDark = 0, votes = 0, lastCol = 0;
        for (View k : keys) {
            TextView t = mainText(k);
            if (t == null || t.getText() == null || t.getText().length() == 0) continue;
            Object orig = t.getTag(TAG_ORIG_COLOR);   // our adaptive recolour must not flip the glass theme
            int col = orig instanceof Integer ? (Integer) orig : t.getCurrentTextColor();
            double lum = (0.2126 * Color.red(col) + 0.7152 * Color.green(col) + 0.0722 * Color.blue(col)) / 255.0;
            if (lum > 0.5) votesDark++;
            votes++;
            lastCol = col;
            if (votes >= 9) break;
        }
        if (votes == 0 || (themeDark != null && (votes < 3 || votesDark * 2 == votes))) return;   // too few / tie: keep
        boolean d = votesDark * 2 > votes;
        if (votes >= 3 && votesDark * 3 > votes && votesDark * 3 < votes * 2) return;   // no clear majority: keep the current theme
        if (themeDark == null || themeDark != d) {
            L.d("theme labels " + votesDark + "/" + votes + " light-coloured (e.g. #" + Integer.toHexString(lastCol) + ") -> " + (d ? "dark" : "light") + " glass");
            themeDark = d;
            generation++;
        }
    }

    /** The key's main label: its largest visible text (not the small hint / long-press label). */
    private static TextView mainText(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (!(v instanceof ViewGroup)) return null;
        TextView best = null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            TextView t = mainText(ch);
            if (t != null && t.getText() != null && t.getText().length() > 0
                    && (best == null || t.getTextSize() > best.getTextSize())) best = t;
        }
        return best;
    }

    private static TextView firstText(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = firstText(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- main keyboard

    private static final WeakHashMap<View, String> styled = new WeakHashMap<>();
    private static boolean panelShowing, aiSeen;

    /** Gboard's toolbar customise panel is open (tools are being rearranged by dragging). */
    static boolean toolbarEditing() {
        return panelShowing;
    }
    private static int treeSig;
    private static final ArrayList<WeakReference<View>> tabs = new ArrayList<>();
    private static final ArrayList<View> pills = new ArrayList<>();
    private static final ArrayList<View> lenses = new ArrayList<>();
    private static final ArrayList<ViewGroup> tracks = new ArrayList<>();
    private static final WeakHashMap<View, Boolean> tabState = new WeakHashMap<>();

    private static long lastApplyAt;

    private static void apply(View root) {
        trace(root.getTag(TAG_POPUP_ROOT) != null ? "apply popup" : "apply");
        if (!(root instanceof ViewGroup) || root.getWidth() == 0) return;
        lastApplyAt = android.os.SystemClock.uptimeMillis();
        if (root.getHeight() != lastRootH) {
            lastRootH = root.getHeight();
            L.d("root h=" + lastRootH + " padBottom=" + root.getPaddingBottom());
        }
        Context c = root.getContext();
        geometryCheck(root, c);
        String rootName = root.getClass().getName();
        if (dumpedRoots.add(rootName + root.getWidth())) {
            L.d("---- tree of " + rootName + " ----");
            dump(root, 0);
        }
        if (!Prefs.b(c, Prefs.GLASS_ON)) {
            // glass turned off: Gboard's own label colours back, no backdrop sampling
            Tint.stop();
            recolor(root);
            restorePaddingFill(root);
            Object ks = root.getTag(TAG_KEYS);
            if (ks instanceof ArrayList) for (Object k : (ArrayList<?>) ks) if (k instanceof View) {
                resetHints((View) k);
                if (HonorGlass.available()) HonorGlass.clear((View) k);
            }
            if (HonorGlass.available()) { HonorGlass.clear(root); HonorGlass.clear(bodyHost(root)); }
            styled.remove(root);
            if (ks instanceof ArrayList) for (Object k : (ArrayList<?>) ks) if (k instanceof View && "space".equals(Haptics.kind((View) k))) hideLabel((View) k, false);
            return;
        }
        if (!Prefs.b(c, Prefs.ADAPT_COLOR)) Tint.stop();
        float dp = c.getResources().getDisplayMetrics().density;
        boolean honor = HonorGlass.available();

        makeWindowTranslucent(root);

        Rect slab = new Rect();
        ArrayList<View> keys = new ArrayList<>();
        panelShowing = false;
        aiSeen = false;
        treeSig = 0;
        tabs.clear();
        pills.clear();
        lenses.clear();
        tracks.clear();
        hideSpaceLabel = Prefs.b(c, Prefs.HIDE_SPACE_LABEL);
        skinW = keyboardWidth(root);
        walk((ViewGroup) root, root, slab, keys, false);
        if (root.getTag(TAG_POPUP_ROOT) == null) detectTheme(keys);
        boolean dark = dark(c);
        // The glass slab hugs the keyboard: from just above the topmost key / toolbar icon to the
        // bottom. Gboard sometimes adds full-screen layers (expanded toolbar panel); those must
        // never pull the glass up over the app.
        // Gboard's keyboard_holder wraps whatever is showing (letters, emoji grid, panels); keys
        // alone miss the emoji grid. Union both, and never accept something near full screen.
        int screenH = root.getResources().getDisplayMetrics().heightPixels;
        Rect content = new Rect();
        keyBounds((ViewGroup) root, root, content);
        View holder = findById(root, "keyboard_holder");
        // the holder only when there are no keys to hug (emoji / GIF panels): in resize mode Gboard
        // stretches it above the keyboard, and the slab jumped between the two edges (flicker)
        if (holder != null && holder.getVisibility() == View.VISIBLE && holder.getHeight() > 0
                && holder.getHeight() < screenH * 0.8f) {
            Rect hr = new Rect();
            holder.getDrawingRect(hr);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(holder, hr);
            content.union(hr);
        }
        if (!content.isEmpty() && root.getHeight() - content.top > screenH * 0.8f && holder != null) {
            // a stray key far up (hidden placeholder): trust the holder only
            Rect hr = new Rect();
            holder.getDrawingRect(hr);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(holder, hr);
            content.set(hr);
        }
        if (!content.isEmpty() && root.getHeight() - content.top < screenH * 0.85f) {
            slab.set(0, Math.max(0, content.top), root.getWidth(), root.getHeight());   // no overhang above the keyboard
        } else if (!slab.isEmpty()) {
            slab.bottom = Math.max(slab.bottom, root.getHeight());
            if (slab.height() > screenH * 0.6f) slab.setEmpty();
        }
        stripSolidBars((ViewGroup) root);

        // few key caps (emoji grid, toolbar panel) = the slab itself must carry the frost
        boolean panel = keys.size() < 14 || panelShowing;
        if (root.getTag(TAG_POPUP_ROOT) == null) lastPanel = panel;
        if (root.getTag(TAG_POPUP_ROOT) == null) {     // adaptive tint follows the main keyboard only
            if (!panel) Tint.start(root, sampleKey(root, keys, slab));
            else if (!Tint.running()) Tint.start(root, null);    // keep the key's last reading while a panel covers the keys

        }
        boolean ai = aiSeen || ramblerShowing() || Mic.listening();
        try { headerFills(root, dark, dp); } catch (Throwable t) { L.e("header fills", t); }
        if (root.getTag(TAG_POPUP_ROOT) == null) {     // glow + chips live on the main keyboard only
            try { AiGlow.update(root, slab, ai); } catch (Throwable t) { L.e("ai glow", t); }
            try { Chips.attach(root); } catch (Throwable t) { L.e("chips", t); }
        }
        String sig = generation + ":" + dark + ":" + panel;
        if (DEBUG_TREES && dumpedRoots.size() < 60 && dumpedRoots.add("sig:" + treeSig)) {
            L.d("---- tree (structure changed, ai=" + aiSeen + ", " + keys.size() + " keys) ----");
            dump(root, 0);
        } else if (dumpedRoots.add("mode:" + panel + ":" + keys.size() / 5)) {
            L.d("---- tree (" + (panel ? "panel" : "keys") + " mode, " + keys.size() + " keys) ----");
            dump(root, 0);
        }
        if (honor) {
            if (!sig.equals(styled.get(root)) || slabChanged(root, slab)) {
                // bottom edge runs past the screen: the display's own rounded corner cuts it (no second,
                // tighter corner of ours inside the screen's curve)
                RectF ws = slab.isEmpty() ? null : new RectF(slab);
                if (ws != null && dockedAtBottom(root, slab)) ws.bottom += 600;   // floating keyboard keeps its own corners
                boolean win = HonorGlass.window(root, c, dark, panel, false, ws, 28 * dp);
                RectF r = slab.isEmpty() ? null : new RectF(slab);
                // the body reaches the screen's bottom edge (the keyboard window's): it covers the strip
                // behind the nav buttons too, and its rim (and the AI rainbow) wraps round the bottom
                boolean body = applyBody(root, panel, r, dark, dp);
                root.setTag(TAG_SIG + 1, new Rect(slab));
                if (win && body) { styled.put(root, sig); root.setTag(TAG_RETRY, null); reveal(root); }
                else {
                    // surface not ready: retry, but one pending retry at a time and at most 8 in a row
                    Object n = root.getTag(TAG_RETRY);
                    int tries = n instanceof Integer ? (Integer) n : 0;
                    if (tries < 8) {
                        root.setTag(TAG_RETRY, tries + 1);
                        root.postDelayed(new Runnable() { @Override public void run() { styled.remove(root); Object rs = root.getTag(TAG_SIG); if (rs instanceof Runnable) ((Runnable) rs).run(); } }, 120);
                    } else {
                        styled.put(root, sig);
                    }
                }
                glassOutsideRoot(root, dark, panel, dp);
                L.d("body glass slab=" + slab + " keys=" + keys.size());
            }
            if (root.getBackground() != null && !(root.getBackground() instanceof HonorBodyDrawable) && !(root.getBackground() instanceof ColorDrawable
                    && ((ColorDrawable) root.getBackground()).getColor() == Color.TRANSPARENT)) {
                root.setBackground(null);
            }
        } else {
            try { universalNavStrip(root, dark, dp); } catch (Throwable t) { L.e("nav strip", t); }
            Drawable bg = root.getBackground();
            BodyDrawable body = bg instanceof BodyDrawable ? (BodyDrawable) bg : null;
            if (body == null || body.dark != dark) {
                body = new BodyDrawable(root, dark, dp);
                root.setBackground(body);
            }
            if (!slab.isEmpty()) body.setSlab(slab);
            reveal(root);
        }

        try { glassPills(dark, dp, sig); } catch (Throwable t) { L.e("pills", t); }
        try { glassTabs(root, dark); } catch (Throwable t) { L.e("tabs", t); }
        try { if (HonorGlass.available()) for (ViewGroup t : tracks) attachSlider(t); } catch (Throwable t) { L.e("slider", t); }

        try { clipUnderBar((ViewGroup) root, keys, panel); } catch (Throwable t) { L.e("clip under bar", t); }

        boolean keyGlass = Prefs.b(c, Prefs.KEY_GLASS);
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            measureKeys(keys);
            measureRows(root, keys);
            if (!hintsOn && detectHints(keys)) { hintsOn = true; L.d("symbol hints on: tighter key corners"); }
        }
        final String ksigBase = sig + (hintsOn ? ":hints" : "");
        if (root.getTag(TAG_POPUP_ROOT) == null) { Goo.setKeys(keys); Universal.setKeys(keys); }   // a popup's keys must not replace the board's (liquid merge)
        for (View k : keys) {
            try { styleKey(k, honor && keyGlass, keyGlass, dark, dp, ksigBase); } catch (Throwable t) { L.e("style key", t); }
            int lc = labelColor(c);
            if (lc != 0) { paintLabels(k, lc); k.setTag(TAG_LBL, Boolean.TRUE); }
        }
        root.setTag(TAG_KEYS, keys);
    }

    private static final int TAG_CLIPPED = 0x6c6b0014;
    private static final ArrayList<WeakReference<View>> clipped = new ArrayList<>();

    /**
     * Emoji / GIF / sticker grids scroll on under the bottom bar (ABC, tabs, delete): Gboard hid
     * that with the bar's solid fill, which the glass replaced, so emojis showed through the bar.
     * Clip every vertically scrolling panel to end at the bar's top edge.
     */
    private static void clipUnderBar(ViewGroup root, ArrayList<View> keys, boolean panel) {
        int barTop = Integer.MAX_VALUE;
        if (panel) {
            int h = root.getHeight();
            for (ViewGroup t : tracks) {
                if (!t.isShown() || t.getHeight() == 0) continue;
                int top = topIn(root, t);
                if (top > h * 0.55f) barTop = Math.min(barTop, top);  // bottom tabs, not the category row up top
            }
            for (View k : keys) {
                if (!k.isShown() || k.getHeight() == 0) continue;
                int top = topIn(root, k);
                if (top > h * 0.55f) barTop = Math.min(barTop, top);  // bottom-row keys only (ABC, delete)
            }
        }
        // drop clips that no longer apply (letters showing again, panel closed)
        for (int i = clipped.size() - 1; i >= 0; i--) {
            View v = clipped.get(i).get();
            if (v == null) { clipped.remove(i); continue; }
            if (barTop == Integer.MAX_VALUE || !v.isAttachedToWindow()) {
                v.setClipBounds(null);
                v.setTag(TAG_CLIPPED, null);
                clipped.remove(i);
            }
        }
        if (barTop == Integer.MAX_VALUE) return;
        scrollers(root, root, barTop);
    }

    private static void scrollers(ViewGroup g, ViewGroup root, int barTop) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE || v.getHeight() == 0) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) continue;
            if (v instanceof ViewGroup && v.getWidth() >= root.getWidth() * 0.6f
                    && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                int top = topIn(root, v), bottom = top + v.getHeight();
                if (top < barTop && bottom > barTop + 2) {
                    Rect want = new Rect(0, 0, v.getWidth(), barTop - top);
                    if (!want.equals(v.getClipBounds())) v.setClipBounds(want);
                    if (v.getTag(TAG_CLIPPED) == null) {
                        v.setTag(TAG_CLIPPED, Boolean.TRUE);
                        clipped.add(new WeakReference<>(v));
                        if (loggedFills.add("clip:" + v.getClass().getName())) L.d("clip under bar " + v.getClass().getSimpleName() + " top=" + top + " bottom=" + bottom + " bar=" + barTop);
                    }
                } else if (v.getTag(TAG_CLIPPED) != null && v.getClipBounds() != null) {
                    v.setClipBounds(null);
                }
                continue;  // the scroller clips its own children
            }
            if (v instanceof ViewGroup) scrollers((ViewGroup) v, root, barTop);
        }
    }

    private static int topIn(ViewGroup root, View v) {
        Rect r = new Rect();
        v.getDrawingRect(r);
        root.offsetDescendantRectToMyCoords(v, r);
        return r.top;
    }

    /** Gboard paints a solid #181920 spacer under the keys (nav-bar padding); clear any such fill. */
    private static void stripSolidBars(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) > 0) v.setBackground(null);
            if (v instanceof ViewGroup && !v.getClass().getName().endsWith("SoftKeyView")) stripSolidBars((ViewGroup) v);
        }
    }

    private static View findById(View v, String name) {
        try {
            if (v.getId() != View.NO_ID && name.equals(idName(v))) return v;
        } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findById(g.getChildAt(i), name);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void keyBounds(ViewGroup g, View root, Rect out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0 || v.getAlpha() < 0.02f) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) {
                Rect r = new Rect();
                v.getDrawingRect(r);
                ((ViewGroup) root).offsetDescendantRectToMyCoords(v, r);
                out.union(r);
            } else if (v instanceof ViewGroup) {
                keyBounds((ViewGroup) v, root, out);
            }
        }
    }

    /**
     * The IME window's own navigation-bar strip (back/hide chevron) is a sibling of Gboard's
     * InputView inside the window decor, so the slab never covers it, and Gboard repaints its
     * colour on every show. Clear it every time and give it the same glass as the body.
     */
    private static void glassOutsideRoot(View root, boolean dark, boolean panel, float dp) {
        View decor = root.getRootView();
        if (decor == null || decor == root) return;
        InputMethodService ims = findIms(root.getContext());
        try {
            if (ims != null && ims.getWindow() != null && ims.getWindow().getWindow() != null) {
                Window w = ims.getWindow().getWindow();
                if (w.getNavigationBarColor() != Color.TRANSPARENT) w.setNavigationBarColor(Color.TRANSPARENT);
            }
        } catch (Throwable ignored) {}
        navBar(root);
        int[] rl = new int[2];
        root.getLocationInWindow(rl);
        int rootBottom = rl[1] + root.getHeight();
        if (dumpedRoots.add("strip")) {
            try { dumpStrip(decor, decor.getHeight() - 140); } catch (Throwable t) { L.e("strip dump", t); }
            final View dd = decor;
            decor.postDelayed(new Runnable() { @Override public void run() {
                try { L.d("---- strip later ----"); dumpStrip(dd, dd.getHeight() - 140); } catch (Throwable t) { L.e("strip dump", t); }
            } }, 1500);
        }
        if (dumpedRoots.add("decor")) {
            L.d("---- decor (root at y=" + rl[1] + " h=" + root.getHeight() + " bottom=" + rootBottom + ", window h=" + decor.getHeight() + ") ----");
            dumpDecor(decor, root, 0);
        }
        ArrayList<View> strips = new ArrayList<>();
        collectOutside(decor, root, rootBottom, strips);
        for (View v : strips) {
            if (v.getClass().getName().endsWith("NavigationBarFrame")) continue;   // owned by clearImeNavFrame
            String sig = generation + ":" + dark + ":" + panel + ":" + v.getWidth() + "x" + v.getHeight();
            if (sig.equals(styled.get(v)) && v.getBackground() == null) continue;
            v.setBackground(null);
            if (HonorGlass.available()) {
                HonorGlass.apply(v, panel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, null, 0f, dark, 0, 0, -1);
            }
            if (!sig.equals(styled.get(v))) L.d("nav strip glass " + v.getClass().getSimpleName() + " " + idName(v) + " " + v.getWidth() + "x" + v.getHeight());
            styled.put(v, sig);
        }
    }

    /** One-off: every view reaching into the bottom strip (gesture-bar area) of the IME window. */
    private static void dumpStrip(View v, int top) {
        int[] l = new int[2];
        v.getLocationInWindow(l);
        if (l[1] + v.getHeight() > top && v.getHeight() > 0) {
            Drawable bg = v.getBackground();
            L.d("strip " + v.getClass().getName() + " id=" + idName(v) + " y=" + l[1] + " " + v.getWidth() + "x" + v.getHeight()
                    + " pad=" + v.getPaddingBottom() + " vis=" + v.getVisibility()
                    + " bg=" + (bg == null ? "-" : bg.getClass().getName() + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : ""))
                    + " fg=" + (v.getForeground() == null ? "-" : v.getForeground().getClass().getSimpleName()));
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) dumpStrip(((ViewGroup) v).getChildAt(i), top);
    }

    private static void dumpDecor(View v, View root, int depth) {
        if (!DEBUG_TREES) return;
        if (v == root) { L.d("decor " + "  ".repeat(depth) + "[InputView]"); return; }
        int[] l = new int[2];
        v.getLocationInWindow(l);
        Drawable bg = v.getBackground();
        L.d("decor " + "  ".repeat(depth) + v.getClass().getName() + " id=" + idName(v) + " y=" + l[1] + " " + v.getWidth() + "x" + v.getHeight()
                + " bg=" + (bg == null ? "-" : bg.getClass().getSimpleName() + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : ""))
                + (v.getVisibility() == View.VISIBLE ? "" : " hidden"));
        if (v instanceof ViewGroup && depth < 8) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dumpDecor(g.getChildAt(i), root, depth + 1);
        }
    }

    private static void collectOutside(View v, View root, int rootBottom, ArrayList<View> out) {
        if (v == root || v.getVisibility() != View.VISIBLE) return;
        int[] l = new int[2];
        v.getLocationInWindow(l);
        boolean belowKeyboard = l[1] >= rootBottom - 4 && v.getHeight() > 0 && v.getHeight() < 400;
        if (belowKeyboard && v.getWidth() >= root.getWidth() * 0.9f) {
            out.add(v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectOutside(g.getChildAt(i), root, rootBottom, out);
        }
        // a container spanning the whole window: its fill would sit behind the strip too
        Drawable bg = v.getBackground();
        if (!belowKeyboard && bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) > 0 && !isAncestorOf(v, root)) {
            v.setBackground(null);
        }
    }

    private static boolean isAncestorOf(View a, View b) {
        for (Object p = b.getParent(); p instanceof View; p = ((View) p).getParent()) if (p == a) return true;
        return false;
    }

    /** Keys stay above the gesture bar: pad by its height; the glass slab still reaches the bottom. */
    private static int lastRootH;
    private static String lastGeometry;

    /**
     * Fold / unfold, rotation, display or window size change: Gboard re-lays its keys, often at the
     * same key size with labels and hints moved inside. Every per-key cache (caps measured from the
     * labels, hint placement, row levels) is keyed by size and stayed stale until a restart (period
     * and comma/emoji keys out of place on foldables). Start clean, as a restart would.
     */
    private static void geometryCheck(View root, Context c) {
        android.content.res.Configuration cf = c.getResources().getConfiguration();
        String g = root.getWidth() + ":" + cf.screenWidthDp + "x" + cf.screenHeightDp + ":" + cf.smallestScreenWidthDp
                + ":" + cf.densityDpi + ":" + cf.orientation;
        if (g.equals(lastGeometry)) return;
        boolean first = lastGeometry == null;
        lastGeometry = g;
        if (first) return;
        generation++;
        ROW_CY.clear();
        Object o = root.getTag(TAG_KEYS);
        if (o instanceof ArrayList) for (Object k : (ArrayList<?>) o) {
            if (!(k instanceof View)) continue;
            resetHints((View) k);
            ((View) k).setTag(TAG_HINT_TRIES, null);
        }
        L.d("geometry changed (" + g + "): per-key caches cleared, full restyle");
    }

    /** Translate bar, emoji search bar, one-handed side frame, header notices: glass pills/panels. */
    private static void glassPills(boolean dark, float dp, String sig) {
        if (!HonorGlass.available()) return;
        for (View v : pills) {
            if (v.getWidth() == 0 || v.getHeight() == 0) continue;
            String s2 = sig + ":" + v.getWidth() + "x" + v.getHeight();
            if (s2.equals(styled.get(v)) && v.getBackground() == null) continue;
            v.setBackground(null);
            if (v.getClass().getName().endsWith("TranslateLanguageBar")) {
                // its language buttons are glass already: no glass bar around glass buttons
                HonorGlass.clear(v);
                styled.put(v, s2);
                continue;
            }
            if (v.getTag(TAG_DONE + 13) != null) {                   // a text field: one clear glass pill
                RectF fr = new RectF(2 * dp, 3 * dp, v.getWidth() - 2 * dp, v.getHeight() - 3 * dp);
                HonorGlass.apply(v, HonorGlass.Kind.KEY, fr, fr.height() / 2f, dark, 0, 0, -1);
                // Gboard's blue focus ring (drawn by the field's frame) becomes the AI rainbow
                if (v.getParent() instanceof View) {
                    View pf = (View) v.getParent();
                    if (pf.getBackground() != null && pf.getWidth() <= v.getWidth() + 48 * dp && pf.getHeight() <= v.getHeight() + 48 * dp)
                        pf.setBackground(null);
                }
                killFieldOutline(v);
                if (!(v.getForeground() instanceof RainbowStroke)) v.setForeground(new RainbowStroke(v, dp));
                styled.put(v, s2);
                continue;
            }
            boolean side = v.getClass().getName().endsWith("KeyboardSideFrame") || v.getTag(TAG_DONE + 11) != null;
            if (side) {
                // one-handed column: no panel of its own (a slab inside the slab), just glass buttons on the body
                HonorGlass.clear(v);
                if (v instanceof ViewGroup) sideButtons((ViewGroup) v, dark, dp);
                styled.put(v, s2);
                continue;
            }
            // the visible pill is shorter than the view: keep the glass to that pill
            RectF r = side ? null : new RectF(0, v.getHeight() * 0.12f, v.getWidth(), v.getHeight() * 0.88f);
            if (side) r = new RectF(4 * dp, 6 * dp, v.getWidth() - 4 * dp, v.getHeight() - 6 * dp);
            HonorGlass.apply(v, side ? HonorGlass.Kind.PANEL : HonorGlass.Kind.POPUP, r,
                    side ? 18 * dp : v.getHeight() * 0.38f, dark, 0, 0, -1);
            if (side && v instanceof ViewGroup) sideButtons((ViewGroup) v, dark, dp);
            styled.put(v, s2);
        }
        for (View v : lenses) {
            if (v.getWidth() == 0 || v.getHeight() == 0) continue;
            String s2 = sig + ":" + v.getWidth() + "x" + v.getHeight();
            if (s2.equals(styled.get(v)) && v.getBackground() == null) continue;
            v.setBackground(null);
            HonorGlass.apply(v, HonorGlass.Kind.HIGHLIGHT, null, Math.min(v.getWidth(), v.getHeight()) / 2f, dark, 0, 0, -1);
            styled.put(v, s2);
        }
    }

    /** One-handed side column: each round control (expand, move, resize) is a glass button. */
    private static void sideButtons(ViewGroup frame, boolean dark, float dp) {
        ArrayList<View> all = new ArrayList<>();
        collectAll(frame, all);
        for (View b : all) {
            if (b == frame || b instanceof TextView || b.getWidth() == 0 || b.getHeight() == 0) continue;
            Drawable bg = b.getBackground();
            String size = b.getWidth() + "x" + b.getHeight();
            if (bg instanceof Probe) { if (size.equals(b.getTag(0x6c6b0027))) continue; }
            else if (bg == null || !hasShape(bg)) continue;
            if (b.getWidth() > frame.getWidth() * 0.95f) continue;           // an inner wrapper, not a button
            b.setTag(0x6c6b0027, size);
            b.setBackground(null);
            float d = Math.min(b.getWidth(), b.getHeight());
            RectF cap = new RectF((b.getWidth() - d) / 2f, (b.getHeight() - d) / 2f, (b.getWidth() + d) / 2f, (b.getHeight() + d) / 2f);
            HonorGlass.apply(b, HonorGlass.Kind.KEY, cap, d / 2f, dark, 0, 0, -1);
            b.setBackground(new Probe(b, cap, d / 2f));
            sideDone.put(b, Boolean.TRUE);
        }
        int col = labelColor(frame.getContext());
        if (col != 0) for (View b : sideDone.keySet()) paintSide(b, col);
    }

    /** Glassed one-handed buttons: their icons follow the key labels (Gboard's pale grey vanished on glass). */
    private static final WeakHashMap<View, Boolean> sideDone = new WeakHashMap<>();

    private static void paintSide(View v, int col) {
        if (v == null || !v.isAttachedToWindow()) return;
        if (v instanceof android.widget.ImageView) {
            android.widget.ImageView iv = (android.widget.ImageView) v;
            if (iv.getImageTintList() == null || iv.getImageTintList().getDefaultColor() != col)
                iv.setImageTintList(android.content.res.ColorStateList.valueOf(col));
        } else if (v instanceof TextView) {
            if (((TextView) v).getCurrentTextColor() != col) ((TextView) v).setTextColor(col);
        } else if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) paintSide(((ViewGroup) v).getChildAt(i), col);
        }
    }

    /** Emoji / GIF / sticker bottom-nav tabs: the selected one is a glass lens, not an accent pill. */
    private static void glassTabs(final View root, boolean dark) {
        if (tabs.isEmpty() || !HonorGlass.available()) return;
        for (WeakReference<View> w : tabs) {
            View t = w.get();
            if (t == null) continue;
            if (t.getBackground() != null) t.setBackground(null);
            boolean on = t.isActivated() || t.isSelected();
            if (Boolean.valueOf(on).equals(tabState.get(t))) continue;
            tabState.put(t, on);
            HonorGlass.clear(t);
            if (t.getParent() instanceof View) HonorGlass.clear((View) t.getParent()); // the slider draws the selection
        }
        if (root.getTag(TAG_DONE + 9) == null) {
            root.setTag(TAG_DONE + 9, Boolean.TRUE);
            // tab selection flips without a layout pass: check the few tabs before each frame
            root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    try {
                    if (!tabs.isEmpty()) {
                        for (WeakReference<View> w : tabs) {
                            View t = w.get();
                            if (t != null && !Boolean.valueOf(t.isActivated() || t.isSelected()).equals(tabState.get(t))) {
                                glassTabs(root, dark(root.getContext()));
                                break;
                            }
                        }
                    }
                    } catch (Throwable t) { L.e("tabs predraw", t); }
                    return true;
                }
            });
        }
    }

    private static void attachSlider(ViewGroup track) {
        if ("keyboard_expression_header_middle_element_container".equals(idName(track))) {
            // emoji categories: the item whose (hidden) selection circle is showing
            Slider.attach(track, new Slider.Picker() {
                @Override public View selected(ViewGroup g) {
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (c.isSelected() || c.isActivated()) return c;
                        if (c instanceof ViewGroup) {
                            ViewGroup cg = (ViewGroup) c;
                            for (int j = 0; j < cg.getChildCount(); j++) {
                                View ind = cg.getChildAt(j);
                                if (CategoryRing.is(ind) || "id_0x7f0b0274".equals(idName(ind))) {
                                    if (ind.getAlpha() != 0f) ind.setAlpha(0f);
                                    if (ind.getBackground() != null) ind.setBackground(null);
                                    if (ind.getVisibility() == View.VISIBLE) return c;
                                }
                            }
                        }
                    }
                    return null;
                }
            }, 0.0f, true);
        } else {
            // expression tabs (emoji / GIF / stickers / emoticons): the activated tab
            Slider.attach(track, new Slider.Picker() {
                @Override public View selected(ViewGroup g) {
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (c instanceof ViewGroup) {
                            ViewGroup cg = (ViewGroup) c;
                            for (int j = 0; j < cg.getChildCount(); j++) {
                                View t = cg.getChildAt(j);
                                Object tag = t.getTag();
                                if (tag instanceof String && ((String) tag).contains("scrollable-expression-tab")) {
                                    if (t.getBackground() != null) t.setBackground(null);
                                    if (t.isActivated() || t.isSelected()) return c;
                                }
                            }
                        }
                    }
                    return null;
                }
            }, 0.18f, false);
        }
    }

    private static boolean slabChanged(View root, Rect slab) {
        Object o = root.getTag(TAG_SIG + 1);
        return !(o instanceof Rect) || !o.equals(slab);
    }

    private static final java.util.regex.Pattern THEME_CD = java.util.regex.Pattern.compile("^themes?\\b.*");
    private static final java.util.regex.Pattern THEME_TXT = java.util.regex.Pattern.compile("^themes?$");

    static boolean isThemeButton(View v) {
        CharSequence cd = v.getContentDescription();
        if (cd != null && THEME_CD.matcher(cd.toString().trim().toLowerCase(java.util.Locale.ROOT)).matches()) return true;
        // panel tiles: the caption under the icon
        TextView t = firstText(v);
        return t != null && t.getText() != null && THEME_TXT.matcher(t.getText().toString().trim().toLowerCase(java.util.Locale.ROOT)).matches();
    }

    /** Suggestion-strip cell (inside Gboard's candidates holder). */
    static boolean isCandidate(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            String n = p.getClass().getName();
            if (n.contains("ReadingText")) return false;   // number-pad operator column: real keys
            if (n.contains("CandidatesHolder")) return true;
        }
        return false;
    }

    private static void styleKey(View k, boolean honor, boolean keyGlass, boolean dark, float dp, String sig) {
        if (honor && keyGlass && accentKeys.containsKey(k)) return;
        boolean cand = isCandidate(k);
        TextView label = cand ? firstText(k) : null;
        String word = label != null && label.getText() != null ? label.getText().toString() : "";
        float[] band = ROW_CY.get(k);
        // the row band (mapped into this key) is part of the look: a language switch that reuses a key
        // view at the same size but in a new row position re-measures its cap
        String ksig = sig + ":" + k.getWidth() + "x" + k.getHeight() + ":" + honor + (cand ? ":" + word : "")
                + (band != null ? ":r" + Math.round(band[0] - winTop(k)) + "/" + Math.round(band[1]) : "");
        if (ksig.equals(styled.get(k)) && (k.getBackground() instanceof Probe || k.getBackground() instanceof KeyDrawable)) return;
        styled.put(k, ksig);
        { TextView mt0 = mainText(k); k.setTag(TAG_LBLOBJ, mt0 != null && mt0.getText() != null ? mt0.getText().toString() : null); }
        stripBackgrounds(k);
        if (!keyGlass) {
            if (HonorGlass.available()) HonorGlass.clear(k);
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
            float d = Math.min(k.getWidth(), k.getHeight()) - 10 * dp;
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
            if (isAccentKey(k)) kd.accent = (0x66 << 24) | (HonorGlass.accent(k.getContext()) & 0xffffff);   // toolbar buttons: round glass, like the Honor path
            RectF ucap = capRect(k, dp);
            k.setTag(TAG_CAP, ucap);   // before attaching: the drawable sizes its cap from it; the merge reads it too
            placeHints(k, ucap, dp);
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

    private static void shiftContent(View k, float px) {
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

    private static boolean detectHints(ArrayList<View> keys) {
        int seen = 0;
        for (View k : keys) {
            if (!(k instanceof ViewGroup) || isCandidate(k)) continue;
            int texts = 0;
            ArrayList<View> all = new ArrayList<>();
            collectAll((ViewGroup) k, all);
            for (View v : all)
                if (v instanceof TextView && v.getVisibility() == View.VISIBLE && ((TextView) v).getText() != null
                        && ((TextView) v).getText().length() > 0) texts++;
            if (texts >= 2) return true;
            if (++seen > 30) break;
        }
        return false;
    }

    private static boolean inHeader(View k) {
        for (Object p = k.getParent(); p instanceof View; p = ((View) p).getParent()) {
            if ("keyboard_header_view_holder".equals(idName((View) p))) return true;
            if (((View) p).getTag(TAG_DONE) != null) return false;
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
     * key view, outside our inset glass cap (stray marks between keys). Move each one into the top
     * right corner of its own cap. Translation only: positions are recomputed from the untranslated
     * layout every time the key is styled.
     */
    private static final int TAG_HINT = 0x6c6b001b;
    private static final int TAG_WORD = 0x6c6b001c;

    /** Honor suggestion pill hugging its word (re-run from the frame guard when the word changes). */
    private static void candidatePill(View k, TextView label, String word, boolean dark, float dp) {
        k.setTag(TAG_WORD, word);
        if (word.trim().isEmpty()) {
            HonorGlass.clear(k);
            k.setTag(TAG_CAP, null);
            k.setBackground(new Probe(k, null, 0));
            return;
        }
        float tw = label.getPaint().measureText(word) + 36 * dp;
        float w = Math.min(k.getWidth() - 8 * dp, Math.max(tw, 64 * dp));
        float h = Math.max(8 * dp, Math.min(k.getHeight() - 20 * dp, 44 * dp));
        float drop = inHeader(k) ? headerDrop(dp) : 0f;
        RectF cap = new RectF((k.getWidth() - w) / 2f, (k.getHeight() - h) / 2f + drop, (k.getWidth() + w) / 2f, (k.getHeight() + h) / 2f + drop);
        if (drop > 0f) shiftContent(k, drop);
        HonorGlass.apply(k, HonorGlass.Kind.KEY, cap, h / 2f, dark, 0, 0, -1);
        k.setTag(TAG_CAP, cap);
        k.setTag(TAG_CAP_R, h / 2f);
        k.setBackground(new Probe(k, cap, h / 2f));
    }
    private static boolean hintLogged;

    /** Ink box of a TextView's first line in key coordinates (layout position, no translation). */
    private static RectF glyphBox(ViewGroup k, TextView t, Rect tmp) {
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

    private static void placeHints(View k, RectF cap, float dp) {
        if (!(k instanceof ViewGroup) || cap == null) return;
        boolean pending = false;
        try {
            TextView main = mainText(k);
            ArrayList<View> all = new ArrayList<>();
            collectAll((ViewGroup) k, all);
            Rect vr = new Rect();
            float rad = capRadius(k, cap, dp);
            float e = 2f * dp;                           // margin inside the glass edge
            float gap = 1f * dp;                         // clear space around the letter
            RectF letter = null;
            for (View v : all) {
                if (!(v instanceof TextView) || v == main || v.getVisibility() != View.VISIBLE || v.getWidth() == 0) continue;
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
                // the same spot on every key: the 45-degree point of the cap's inner corner (where
                // the eye reads "corner"), one uniform size; smaller only if it would touch the letter
                float l0 = cap.left + e, t0 = cap.top + e, r0 = cap.right - e;
                float rr = Math.max(0f, rad - e);
                float ax = (r0 - rr) + rr * 0.7071f - 0.5f * dp;
                float ay = (t0 + rr) - rr * 0.7071f + 0.5f * dp;
                float bestDx = ax - ink.right, bestDy = ay - ink.top, scale = 0.75f;
                boolean found = false;
                for (float sc : new float[]{0.75f, 0.66f, 0.58f}) {
                    scale = sc;
                    float bx0 = ax - (ink.right - ink.left) * sc, by1 = ay + (ink.bottom - ink.top) * sc;
                    boolean hit = letter != null && bx0 < letter.right && ax > letter.left && ay < letter.bottom && by1 > letter.top;
                    if (!hit && bx0 >= l0) { found = true; break; }
                }
                t.setPivotX(ink.right - vr.left);
                t.setPivotY(ink.top - vr.top);
                if (Math.abs(t.getScaleX() - scale) > 0.01f) { t.setScaleX(scale); t.setScaleY(scale); }
                if (Math.abs(t.getTranslationX() - bestDx) > 0.5f) t.setTranslationX(bestDx);
                if (Math.abs(t.getTranslationY() - bestDy) > 0.5f) t.setTranslationY(bestDy);
                if (!hintLogged) {
                    hintLogged = true;
                    L.d("hint '" + t.getText() + "' ink=" + ink.toShortString() + " letter=" + (letter != null ? letter.toShortString() : "-")
                            + " -> dx=" + bestDx + " dy=" + bestDy + " scale=" + scale + (found ? "" : " (no fit)"));
                }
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

    private static final int TAG_HINT_TRIES = 0x6c6b001d;

    /** Placement key (no allocation to compare): this cap, this letter text object, this corner mode. */
    private static Object[] hintSig(View k, RectF cap) {
        TextView m = mainText(k);
        return new Object[]{cap, m != null ? m.getText() : null, hintsOn};
    }

    private static boolean hintCurrent(View k, RectF cap) {
        Object o = k.getTag(TAG_HINT);
        if (!(o instanceof Object[])) return false;
        Object[] a = (Object[]) o;
        TextView m = mainText(k);
        return a[0] == cap && a[1] == (m != null ? m.getText() : null) && a[2].equals(hintsOn);
    }

    /**
     * A thin AI-rainbow outline (the colours of the AI glow) around a glass text field, slowly
     * turning while the field is on screen; still under Remove animations.
     */
    private static boolean fieldDumped;

    /**
     * Gboard's blue outline around keyboard text fields: the field's own background (re-applied on
     * focus), a framing parent, or a Material TextInputLayout box. Remove it at every source.
     */
    static void killFieldOutline(View v) {
        try {
            if (v.getBackground() != null) v.setBackground(null);
            View p = v.getParent() instanceof View ? (View) v.getParent() : null;
            for (int d = 0; p != null && d < 3; d++) {
                String cn = p.getClass().getName();
                if (!fieldDumped) L.d("field parent " + d + " " + cn + " " + p.getWidth() + "x" + p.getHeight()
                        + " bg=" + (p.getBackground() != null ? p.getBackground().getClass().getSimpleName() : "-")
                        + " fg=" + (p.getForeground() != null ? p.getForeground().getClass().getSimpleName() : "-"));
                if (cn.contains("TextInputLayout")) {
                    try { p.getClass().getMethod("setBoxBackgroundMode", int.class).invoke(p, 0); } catch (Throwable ignored) {}
                    try { p.getClass().getMethod("setBoxStrokeWidth", int.class).invoke(p, 0); } catch (Throwable ignored) {}
                    try { p.getClass().getMethod("setBoxStrokeWidthFocused", int.class).invoke(p, 0); } catch (Throwable ignored) {}
                    try { p.getClass().getMethod("setBoxStrokeColor", int.class).invoke(p, Color.TRANSPARENT); } catch (Throwable ignored) {}
                }
                // a frame hugging the field (not the whole keyboard): its outline goes too
                if (p.getBackground() != null && p.getHeight() <= v.getHeight() * 2.2f) p.setBackground(null);
                if (p.getForeground() != null && !(p.getForeground() instanceof RainbowStroke) && p.getHeight() <= v.getHeight() * 2.2f) p.setForeground(null);
                p = p.getParent() instanceof View ? (View) p.getParent() : null;
            }
            // Gboard's EditTextOnKeyboard draws its own outline in onDraw: its own Paint / Drawable
            // fields (not TextView's text paint) draw nothing
            for (Class<?> k = v.getClass(); k != null && k != android.widget.EditText.class && k != android.widget.TextView.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> ft = f.getType();
                    if (ft != android.graphics.Paint.class && !Drawable.class.isAssignableFrom(ft)) continue;
                    f.setAccessible(true);
                    Object o = f.get(v);
                    if (o instanceof android.graphics.Paint) {
                        ((android.graphics.Paint) o).setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST));
                        if (!fieldDumped) L.d("field outline paint off: " + k.getSimpleName() + "." + f.getName());
                    } else if (o instanceof Drawable && !(o instanceof RainbowStroke)) {
                        ((Drawable) o).setAlpha(0);
                        if (!fieldDumped) L.d("field outline drawable off: " + k.getSimpleName() + "." + f.getName() + " " + o.getClass().getSimpleName());
                    }
                }
            }
            v.invalidate();
            if (!fieldDumped) L.d("field " + v.getClass().getName() + " " + v.getWidth() + "x" + v.getHeight());
            fieldDumped = true;
        } catch (Throwable t) {
            L.e("field outline", t);
        }
    }

    /**
     * The strip behind the nav buttons, drawn (no system material there): the keyboard glass's tint
     * over the window blur, and its rim continued down both sides and round the bottom corners. While
     * AI / Rambler is active the rim takes the same colour and pulse as the glass's AI edge light.
     */
    static final class HonorBodyDrawable extends Drawable {
        private final View host;
        final boolean dark;
        boolean panel;
        float top;
        private final float dp;
        private final Paint l0 = new Paint(Paint.ANTI_ALIAS_FLAG), l1 = new Paint(Paint.ANTI_ALIAS_FLAG),
                mk = new Paint(Paint.ANTI_ALIAS_FLAG), extra = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final RectF rf = new RectF();
        private Boolean layersAt;

        HonorBodyDrawable(View host, boolean dark) {
            this.host = host;
            this.dark = dark;
            this.dp = host.getResources().getDisplayMetrics().density;
            rim.setStyle(Paint.Style.STROKE);
            extra.setColor(dark ? 0x2a101217 : 0x30ffffff);   // panels (emoji grid) a touch denser
        }

        private void layers() {
            layersAt = Tint.lifted();
            int[] L = HonorGlass.bodyLayers(host.getContext(), dark);
            l0.setColor(L[0]);
            l1.setColor(L[1]);
            l1.setBlendMode(L[2] == 1 ? android.graphics.BlendMode.LIGHTEN : android.graphics.BlendMode.LUMINOSITY);
            mk.setColor(L[3]);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            if (layersAt == null || layersAt != Tint.lifted()) layers();
            float R = 28 * dp;
            rf.set(b.left, Math.max(b.top, top), b.right, b.bottom);
            path.reset();
            path.addRoundRect(rf, R, R, android.graphics.Path.Direction.CW);
            c.drawPath(path, l0);
            c.drawPath(path, l1);
            c.drawPath(path, mk);
            if (panel) c.drawPath(path, extra);
            // rim round the whole shape, bottom included; the AI rainbow takes it over
            int ai = HonorGlass.aiEdgeColor;
            float in = 1.2f * dp;
            rf.inset(in, in);
            if (ai != 0) {
                float th = Math.max(2f, HonorGlass.aiEdgeThickness) * dp * 0.55f;
                rim.setColor(ai);
                rim.setAlpha((int) (Color.alpha(ai) * 0.35f));
                rim.setStrokeWidth(th * 2.2f);
                c.drawRoundRect(rf, R - in, R - in, rim);
                rim.setColor(ai);
                rim.setStrokeWidth(th);
                c.drawRoundRect(rf, R - in, R - in, rim);
            } else {
                rim.setColor(dark ? 0x40ffffff : 0x66ffffff);
                rim.setStrokeWidth(1.2f * dp);
                c.drawRoundRect(rf, R - in, R - in, rim);
            }
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static final class StripDrawable extends Drawable {
        private final View host;
        private final boolean dark;
        private final float dp;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint l1 = new Paint(Paint.ANTI_ALIAS_FLAG), mk = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        StripDrawable(View host, boolean dark) {
            this.host = host;
            this.dark = dark;
            this.dp = host.getResources().getDisplayMetrics().density;
            layers();
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float R = Math.min(28 * dp, b.height());
            // fill: the strip, bottom corners rounded like the screen
            path.reset();
            path.moveTo(b.left, b.top);
            path.lineTo(b.left, b.bottom - R);
            path.quadTo(b.left, b.bottom, b.left + R, b.bottom);
            path.lineTo(b.right - R, b.bottom);
            path.quadTo(b.right, b.bottom, b.right, b.bottom - R);
            path.lineTo(b.right, b.top);
            path.close();
            if (layersAt != Tint.lifted()) layers();
            c.drawPath(path, fill);                                  // the glass recipe's layers, in its order
            c.drawPath(path, l1);
            c.drawPath(path, mk);
            // rim: down the left, round the bottom, up the right (no top edge: no seam)
            int ai = HonorGlass.aiEdgeColor;
            float in = 1.2f * dp;
            path.reset();
            path.moveTo(b.left + in, b.top);
            path.lineTo(b.left + in, b.bottom - R);
            path.quadTo(b.left + in, b.bottom - in, b.left + R, b.bottom - in);
            path.lineTo(b.right - R, b.bottom - in);
            path.quadTo(b.right - in, b.bottom - in, b.right - in, b.bottom - R);
            path.lineTo(b.right - in, b.top);
            if (ai != 0) {
                float th = Math.max(2f, HonorGlass.aiEdgeThickness) * dp * 0.55f;
                rim.setColor(ai);
                rim.setAlpha((int) (Color.alpha(ai) * 0.35f));
                rim.setStrokeWidth(th * 2.2f);                       // soft glow
                c.drawPath(path, rim);
                rim.setColor(ai);
                rim.setStrokeWidth(th);                              // bright core
                c.drawPath(path, rim);
            } else {
                rim.setColor(dark ? 0x40ffffff : 0x66ffffff);        // the glass's own quiet edge light
                rim.setStrokeWidth(1.2f * dp);
                c.drawPath(path, rim);
            }
        }

        private boolean layersAt;

        /** Same colour stack as the keyboard's BODY glass (milk / smoke, lighten / luminosity, mask). */
        private void layers() {
            layersAt = Tint.lifted();
            int[] L = HonorGlass.bodyLayers(host.getContext(), dark);
            fill.setColor(L[0]);
            l1.setColor(L[1]);
            l1.setBlendMode(L[2] == 1 ? android.graphics.BlendMode.LIGHTEN : android.graphics.BlendMode.LUMINOSITY);
            mk.setColor(L[3]);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static final class RainbowStroke extends Drawable {
        private final View host;
        private final float dp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint comet = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Matrix m = new android.graphics.Matrix();
        private final android.graphics.Matrix mc = new android.graphics.Matrix();
        private final RectF r = new RectF();
        private android.graphics.SweepGradient grad, sparkle;
        private float gw, gh;
        private final long t0 = android.os.SystemClock.uptimeMillis();

        RainbowStroke(View host, float dp) {
            this.host = host;
            this.dp = dp;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            comet.setStyle(Paint.Style.STROKE);
            comet.setStrokeCap(Paint.Cap.ROUND);
        }

        private boolean killPosted;

        private static int hue(float h, int a) {
            float r = 0.5f + 0.5f * (float) Math.cos(6.28318 * (h));
            float g = 0.5f + 0.5f * (float) Math.cos(6.28318 * (h + 0.33f));
            float b = 0.5f + 0.5f * (float) Math.cos(6.28318 * (h + 0.67f));
            return Color.argb(a, (int) (r * 255), (int) (g * 255), (int) (b * 255));
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            if (host.getBackground() != null && !killPosted) {
                killPosted = true;
                host.post(new Runnable() { @Override public void run() { killPosted = false; killFieldOutline(host); } });
            }
            // View draws its foreground in scrolled coordinates: a long text scrolled the field and
            // dragged the ring sideways with it (Translate box). Pin it to the field itself.
            int saved = c.save();
            c.translate(host.getScrollX(), host.getScrollY());
            r.set(b.left + 2 * dp, b.top + 3 * dp, b.right - 2 * dp, b.bottom - 3 * dp);
            r.inset(1.2f * dp, 1.2f * dp);
            float cx = r.centerX(), cy = r.centerY();
            if (grad == null || gw != r.width() || gh != r.height()) {
                int[] cols = new int[13];
                for (int i = 0; i < 13; i++) cols[i] = hue(i / 12f, 255);
                grad = new android.graphics.SweepGradient(cx, cy, cols, null);
                // the travelling light: a bright head with a fading tail, transparent elsewhere
                sparkle = new android.graphics.SweepGradient(cx, cy,
                        new int[]{0x00ffffff, 0x00ffffff, 0x55ffffff, 0xeeffffff, 0x00ffffff},
                        new float[]{0f, 0.72f, 0.9f, 0.985f, 1f});
                gw = r.width();
                gh = r.height();
            }
            boolean still = Prefs.reducedMotion(host.getContext());
            long t = android.os.SystemClock.uptimeMillis() - t0;
            float base = still ? 0f : (t % 9000L) * (360f / 9000f);                    // rainbow turns slowly
            float pulse = still ? 0.8f : 0.62f + 0.38f * (0.5f + 0.5f * (float) Math.sin(t * (6.28318 / 1600.0)));   // breathes
            m.setRotate(base, cx, cy);
            grad.setLocalMatrix(m);
            p.setShader(grad);
            float rad = r.height() / 2f;
            // glow: wide and faint -> thin and bright
            float[] widths = {7f, 4f, 1.8f};
            float[] alphas = {0.16f, 0.32f, 0.95f};
            for (int i = 0; i < 3; i++) {
                p.setStrokeWidth(widths[i] * dp);
                p.setAlpha((int) (255 * alphas[i] * (i == 2 ? Math.max(0.75f, pulse) : pulse)));
                c.drawRoundRect(r, rad, rad, p);
            }
            if (!still) {
                mc.setRotate((t % 2400L) * (360f / 2400f), cx, cy);                    // the light runs around
                sparkle.setLocalMatrix(mc);
                comet.setShader(sparkle);
                comet.setStrokeWidth(3.2f * dp);
                comet.setAlpha((int) (255 * (0.55f + 0.45f * pulse)));
                c.drawRoundRect(r, rad, rad, comet);
                if (host.isShown()) invalidateSelf();
            }
            c.restoreToCount(saved);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Gboard's own hint placement back (glass / key glass off). */
    private static void resetHints(View k) {
        if (!(k instanceof ViewGroup)) return;
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        for (View v : all) {
            if (!(v instanceof TextView)) continue;
            if (v.getTranslationX() != 0 || v.getTranslationY() != 0) { v.setTranslationX(0); v.setTranslationY(0); }
            if (v.getScaleX() != 1f) { v.setScaleX(1f); v.setScaleY(1f); }
        }
        shiftContent(k, 0f);                      // the header drop goes with the glass
        k.setTag(TAG_HINT, null);
    }

    /** Point inside the rounded cap, at least {@code e} from its edge (corners included). */
    private static boolean inRound(float x, float y, RectF cap, float rad, float e) {
        float l = cap.left + e, t = cap.top + e, r = cap.right - e, b = cap.bottom - e;
        if (x < l || x > r || y < t || y > b) return false;
        float rr = Math.max(0f, rad - e);
        float cx = x < l + rr ? l + rr : (x > r - rr ? r - rr : x);
        float cy = y < t + rr ? t + rr : (y > b - rr ? b - rr : y);
        float ddx = x - cx, ddy = y - cy;
        return ddx * ddx + ddy * ddy <= rr * rr + 0.01f;
    }

    private static android.graphics.Bitmap inkBitmap;

    /**
     * Ink bounds of a label as Gboard actually draws it (its key letters are a custom view with no
     * text layout): render the view into a small offscreen bitmap and scan the alpha. Key coords.
     */
    private static RectF renderedInk(ViewGroup k, View label) {
        int w = label.getWidth(), h = label.getHeight();
        if (w <= 0 || h <= 0 || w > 2000 || h > 2000) return null;
        if (inkBitmap == null || inkBitmap.getWidth() < w || inkBitmap.getHeight() < h) {
            inkBitmap = android.graphics.Bitmap.createBitmap(Math.max(w, 160), Math.max(h, 200), android.graphics.Bitmap.Config.ARGB_8888);
        }
        inkBitmap.eraseColor(0);
        android.graphics.Canvas cv = new android.graphics.Canvas(inkBitmap);
        Drawable bg = label.getBackground();
        if (bg != null) label.setBackground(null);
        try { label.draw(cv); } finally { if (bg != null) label.setBackground(bg); }
        int minX = w, minY = h, maxX = -1, maxY = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            inkBitmap.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) > 60) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) return null;
        Rect pos = new Rect();
        label.getDrawingRect(pos);
        k.offsetDescendantRectToMyCoords(label, pos);
        return new RectF(pos.left + minX, pos.top + minY, pos.left + maxX + 1, pos.top + maxY + 1);
    }

    /**
     * One shared cap band per keyboard row, in WINDOW coordinates: {label-centre level, cap half-height}.
     * Every cap in a row gets exactly the same top and bottom on screen, whatever the language puts
     * in its keys (Urdu's comma with the emoji above it, a period with a hint, taller key views):
     * labels only vote on where the row's level is (median), they never move one cap on its own.
     */
    private static final WeakHashMap<View, float[]> ROW_CY = new WeakHashMap<>();

    /** A key's top in window coordinates without its own press/jelly translation. */
    private static float winTop(View k) {
        int[] p = new int[2];
        Object par = k.getParent();
        if (par instanceof View) { ((View) par).getLocationInWindow(p); return p[1] + k.getTop(); }
        k.getLocationInWindow(p);
        return p[1] - k.getTranslationY();
    }

    private static void measureRows(View root, ArrayList<View> keys) {
        ROW_CY.clear();
        ArrayList<View> list = new ArrayList<>();
        for (View k : keys) if (k.getHeight() > 0 && k.getWidth() > 0 && !isCandidate(k) && k.isShown()) list.add(k);
        final java.util.HashMap<View, Float> top = new java.util.HashMap<>();
        for (View k : list) top.put(k, winTop(k));
        java.util.Collections.sort(list, (a, b) -> Float.compare(top.get(a) + a.getHeight() / 2f, top.get(b) + b.getHeight() / 2f));
        // rows = runs of keys that overlap vertically by at least half of the shorter one
        ArrayList<ArrayList<View>> rows = new ArrayList<>();
        ArrayList<View> cur = null;
        float curTop = 0, curBottom = 0;
        for (View k : list) {
            float t = top.get(k), b = t + k.getHeight();
            float overlap = cur == null ? 0 : Math.min(b, curBottom) - Math.max(t, curTop);
            if (cur != null && overlap >= 0.5f * Math.min(k.getHeight(), curBottom - curTop)) {
                cur.add(k);
            } else {
                rows.add(cur = new ArrayList<>());
                cur.add(k);
                curTop = t; curBottom = b;                 // the row's band is its first key's
            }
        }
        float dp = root.getResources().getDisplayMetrics().density;
        for (ArrayList<View> row : rows) {
            if (row.size() < 2) continue;
            ArrayList<Float> cys = new ArrayList<>(), halves = new ArrayList<>();
            for (View k : row) {
                float[] c = labelCentre(k);
                if (c != null && c[1] > 0 && c[1] < k.getHeight()) cys.add(top.get(k) + c[1]);
                float h = k.getHeight(), iy = Math.min(5 * dp, h * 0.1f);
                halves.add((h - 2 * iy) / 2f);
            }
            if (cys.isEmpty()) continue;
            java.util.Collections.sort(cys);
            java.util.Collections.sort(halves);
            float[] band = {cys.get((cys.size() - 1) / 2), halves.get((halves.size() - 1) / 2)};
            for (View k : row) ROW_CY.put(k, band);
        }
        if (rowLogs < 12) {
            // diagnostic: each row's keys (label, window top, height, label centre) and its level
            StringBuilder b = new StringBuilder();
            for (ArrayList<View> row : rows) {
                b.append(" | n=").append(row.size());
                if (row.size() > 7) { float[] bd = ROW_CY.get(row.get(0)); b.append(" lv=").append(bd != null ? Math.round(bd[0]) : -1); continue; }
                for (View k : row) {
                    TextView t = mainText(k);
                    float[] c = labelCentre(k);
                    float[] bd = ROW_CY.get(k);
                    b.append(" [").append(t != null && t.getText() != null ? t.getText() : "-").append(" y=").append(Math.round(top.get(k))).append(" h=").append(k.getHeight())
                            .append(" cy=").append(c != null ? Math.round(top.get(k) + c[1]) : -1).append(" lv=").append(bd != null ? Math.round(bd[0]) : -1).append(']');
                }
            }
            String str = b.toString();
            if (!str.equals(lastRowLog)) { rowLogs++; lastRowLog = str; L.d("rows" + str); }
        }
    }
    private static int rowLogs;
    private static String lastRowLog;

    /** Typical letter-key width of the current layout (median), 0 unknown: edge keys use it. */
    private static float stdKeyW;

    static void measureKeys(ArrayList<View> keys) {
        ArrayList<Integer> ws = new ArrayList<>();
        for (View k : keys) {
            TextView t = firstText(k);
            if (t != null && t.getText() != null && !isCandidate(k)
                    && t.getText().toString().codePointCount(0, t.getText().length()) == 1) ws.add(k.getWidth());
        }
        if (ws.size() < 5) { stdKeyW = 0; return; }   // not this layout's width: never reuse another layout's
        java.util.Collections.sort(ws);
        stdKeyW = ws.get(ws.size() / 2);
    }

    /**
     * The glass cap of a key, centred on its LABEL, not on the key view (issue #1): Gboard places
     * labels by baseline, so the free space below lowercase letters pushed them visually above the
     * centre of an evenly inset cap. Edge keys stretched over the row's side gap ("a", "l") get the
     * normal key width, centred on their letter.
     */
    static RectF capRect(View k, float dp) {
        float w = k.getWidth(), h = k.getHeight();
        float ix = Math.min(3.5f * dp, w * 0.08f), iy = Math.min(5 * dp, h * 0.1f);
        RectF r = new RectF(ix, iy, w - ix, h - iy);
        try {
            float[] c = labelCentre(k);
            float[] band = ROW_CY.get(k);
            float half = r.height() / 2f;
            if (band != null) {
                // the row's shared band on screen, mapped into this key: same top and bottom as its neighbours
                c = new float[]{c != null ? c[0] : w / 2f, band[0] - winTop(k)};
                half = band[1];
            }
            if (c == null) return r;
            // vertical: the cap height, centred on the label (or the row level), kept inside the key
            float cy = c[1];
            float top = Math.max(0, cy - half), bottom = Math.min(h, cy + half);
            float half2 = Math.min(cy - top, bottom - cy);
            if (half2 > half * 0.7f) { r.top = cy - half2; r.bottom = cy + half2; }
            // horizontal: an edge key ("a", "l") is a wide view whose real key is an inner "host" box
            // (split / tablet layouts: 840 view, 630 host). Gboard's own key sits on that box: so does
            // the cap. The median guess below misfired there (narrow a / l caps on a foldable).
            View host = k instanceof ViewGroup ? findById(k, "host") : null;
            if (host != null && host != k && host.getWidth() > 0 && host.getWidth() < w * 0.92f) {
                Rect hr = new Rect();
                host.getDrawingRect(hr);
                ((ViewGroup) k).offsetDescendantRectToMyCoords(host, hr);
                r.left = Math.max(0, hr.left + ix);
                r.right = Math.min(w, hr.right - ix);
            } else if (stdKeyW > 0 && w > stdKeyW * 1.3f && Math.abs(c[0] - w / 2f) > w * 0.12f && singleLetter(k)) {
                float cw = stdKeyW - 2 * ix;
                float left = Math.max(0, Math.min(w - cw, c[0] - cw / 2f));
                r.left = left;
                r.right = left + cw;
            }
            // long-press symbol hints (Gboard's "show symbols on keys") sit in the corner of the whole
            // key view: the cap grows to hold them, so they read as part of the key, not stray marks
            // Vertically the cap keeps the row's height: a two-label key (comma with the emoji above it,
            // period with its symbol) grew to hold BOTH labels' glyphs and came out taller than its row
            // neighbours; placeHints moves the secondary label into the cap instead.
            float capTop = r.top, capBottom = r.bottom;
            includeHints(k, r, dp);
            r.top = capTop;
            r.bottom = capBottom;
        } catch (Throwable ignored) {}
        return r;
    }

    /** One-character main label: a letter key ("a", "l"), not a toolbar tile ("Floating", "Translate"). */
    private static boolean singleLetter(View k) {
        TextView t = mainText(k);
        CharSequence s = t != null ? t.getText() : null;
        return s != null && s.length() > 0 && Character.codePointCount(s, 0, s.length()) == 1;
    }

    /** Grow the cap to contain every secondary (hint) label's glyph, with a little margin. */
    private static void includeHints(View k, RectF r, float dp) {
        if (!(k instanceof ViewGroup)) return;
        TextView main = mainText(k);
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        Rect vr = new Rect();
        for (View v : all) {
            if (!(v instanceof TextView) || v == main || v.getVisibility() != View.VISIBLE || v.getWidth() == 0) continue;
            TextView t = (TextView) v;
            if (t.getText() == null || t.getText().length() == 0 || t.getLayout() == null) continue;
            android.text.Layout lay = t.getLayout();
            t.getDrawingRect(vr);
            ((ViewGroup) k).offsetDescendantRectToMyCoords(t, vr);
            float x0 = vr.left + t.getTotalPaddingLeft() + lay.getLineLeft(0) - t.getScrollX();
            float x1 = vr.left + t.getTotalPaddingLeft() + lay.getLineRight(0) - t.getScrollX();
            float base = vr.top + t.getTotalPaddingTop() + lay.getLineBaseline(0) - t.getScrollY();
            float size = t.getTextSize();
            RectF g = new RectF(x0, base - size * 0.78f, x1, base + size * 0.12f);
            g.inset(-2.5f * dp, -2f * dp);
            r.union(g);
        }
        r.left = Math.max(0, r.left);
        r.top = Math.max(0, r.top);
        r.right = Math.min(k.getWidth(), r.right);
        r.bottom = Math.min(k.getHeight(), r.bottom);
    }

    /** Visual centre of a key's label in key coordinates: text by baseline + size, icons by bounds. */
    private static float[] labelCentre(View k) {
        if (!(k instanceof ViewGroup)) return null;
        TextView best = null;
        ImageView icon = null;
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        for (View v : all) {
            if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0) continue;
            if (v instanceof TextView) {
                TextView t = (TextView) v;
                if (t.getText() == null || t.getText().length() == 0) continue;
                if (best == null || t.getTextSize() > best.getTextSize()) best = t;   // main label, not the hint
            } else if (v instanceof ImageView && ((ImageView) v).getDrawable() != null && icon == null) {
                icon = (ImageView) v;
            }
        }
        Rect lr = new Rect();
        if (best != null) {
            best.getDrawingRect(lr);
            ((ViewGroup) k).offsetDescendantRectToMyCoords(best, lr);
            // the centre of the label's content box: where Gboard centres its text. One rule for every
            // key (its letter view has no baseline: -1), so caps in a row line up in every layout
            float top = lr.top + best.getTotalPaddingTop(), bottom = lr.bottom - best.getTotalPaddingBottom();
            if (bottom - top < best.getTextSize() * 0.5f) { top = lr.top; bottom = lr.bottom; }
            return new float[]{lr.exactCenterX(), (top + bottom) / 2f};
        }
        if (icon != null) {
            icon.getDrawingRect(lr);
            ((ViewGroup) k).offsetDescendantRectToMyCoords(icon, lr);
            return new float[]{lr.exactCenterX(), lr.exactCenterY()};
        }
        return null;
    }

    private static void collectAll(ViewGroup g, ArrayList<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            out.add(v);
            if (v instanceof ViewGroup) collectAll((ViewGroup) v, out);
        }
    }

    /** Remove Gboard's painted fills inside a key, keep its label/icon. */
    private static void stripBackgrounds(View v) {
        if (!(v.getBackground() instanceof Probe) && !(v.getBackground() instanceof KeyDrawable)) v.setBackground(null);
        stripKeyForeground(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getBackground() instanceof Probe) HonorGlass.clear(ch);          // stale inner glass: one body per key
                if (!ch.getClass().getName().endsWith("CardView")) ch.setBackground(null); // thumbnails clip to their card
                if (ch instanceof ViewGroup && !(ch instanceof TextView)) stripBackgrounds(ch);
            }
        }
    }

    /**
     * Gboard's key skin is not only the background: the keys also carry a foreground LayerDrawable
     * (log: "bg=InsetDrawable fg=LayerDrawable"). Its painted shape layers (a key outline in the light
     * theme) were never removed, only the background was, so it stayed over the glass. Drop a
     * foreground that holds a painted shape; icons / our own strokes stay.
     */
    private static void stripKeyForeground(View v) {
        if (!v.getClass().getName().endsWith("SoftKeyView")) return;
        Drawable fg = v.getForeground();
        if (fg == null || fg instanceof RainbowStroke || !paintsShape(fg, 0)) return;
        if (loggedFills.add("key fg " + dn(fg))) L.d("key foreground stripped: " + idName(v) + " fg=" + dn(fg));
        if (isShape(fg)) { v.setForeground(null); return; }
        // hide only the painted shapes inside it: icon layers (the comma key's emoji) stay
        fg.mutate();
        hideShapes(fg, 0);
        fg.invalidateSelf();
    }

    private static void hideShapes(Drawable d, int depth) {
        if (d == null || depth > 6) return;
        if (d instanceof android.graphics.drawable.RippleDrawable || d.getClass().getName().endsWith("FocusRingDrawable")) return;
        if (isShape(d)) { d.setAlpha(0); return; }
        if (d instanceof android.graphics.drawable.DrawableWrapper) { hideShapes(((android.graphics.drawable.DrawableWrapper) d).getDrawable(), depth + 1); return; }
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) hideShapes(l.getDrawable(i), depth + 1);
            return;
        }
        if (d instanceof android.graphics.drawable.DrawableContainer && d.getCurrent() != d) hideShapes(d.getCurrent(), depth + 1);
    }

    private static boolean paintsShape(Drawable d, int depth) {
        if (d == null || depth > 6) return false;
        if (d instanceof android.graphics.drawable.RippleDrawable || d.getClass().getName().endsWith("FocusRingDrawable")) return false;
        if (isShape(d)) return d.getAlpha() > 0;              // already hidden by us: not a fill any more
        if (d instanceof android.graphics.drawable.DrawableWrapper) return paintsShape(((android.graphics.drawable.DrawableWrapper) d).getDrawable(), depth + 1);
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) if (paintsShape(l.getDrawable(i), depth + 1)) return true;
            return false;
        }
        if (d instanceof android.graphics.drawable.DrawableContainer) return d.getCurrent() != d && paintsShape(d.getCurrent(), depth + 1);
        return false;
    }

    /** Width a "skin" spans: the keyboard's own (one-handed / floating keyboards are narrower than the window). */
    private static int skinW;

    private static int keyboardWidth(View root) {
        int[] best = {0};
        boardWidth(root, best, 0);
        int w = root.getWidth();
        if (best[0] <= 0) return w;
        return Math.max((int) (w * 0.6f), Math.min(w, best[0]));
    }

    private static void boardWidth(View v, int[] best, int depth) {
        if (v.getVisibility() != View.VISIBLE || depth > 24) return;
        if (v.getClass().getName().endsWith(".SoftKeyboardView")) { best[0] = Math.max(best[0], v.getWidth()); return; }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) boardWidth(((ViewGroup) v).getChildAt(i), best, depth + 1);
    }

    private static void walk(ViewGroup g, View root, Rect slab, ArrayList<View> keys, boolean inKeyboard) {
        int rootW = root.getWidth();
        int sw = skinW > 0 ? skinW : rootW;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            String cls = v.getClass().getName();
            if (DEBUG_TREES) treeSig = treeSig * 31 + cls.hashCode() + v.getId();
            boolean isKey = cls.endsWith("SoftKeyView");
            boolean isBoard = cls.endsWith(".SoftKeyboardView");
            Drawable bg = v.getBackground();
            // the toolbar's own pill/panel fills (seen in edit mode): the glass replaces them
            if (cls.endsWith("AccessPointsPanel") && v.getHeight() > 0) panelShowing = true;
            // Rambler voice / AI Writing Tools (Jarvis) / Gboard's assistant glow on screen = AI active
            if (v.getWidth() > 0 && v.getHeight() > 0 && (cls.contains("Rambler") || cls.contains("Jarvis")
                    || cls.endsWith("VoiceSolidPulsatingAnimationView") || cls.endsWith("AssistantP6GlowView")
                    || cls.endsWith("TranslateLanguageBar"))) aiSeen = true;     // Translate is an AI surface too
            Object vt = v.getTag();
            if (vt instanceof String && ((String) vt).contains("scrollable-expression-tab")) {
                tabs.add(new WeakReference<>(v));
                // the bar holding the tabs (its id is obfuscated in current Gboard): tab -> item -> bar
                if (v.getParent() instanceof View && ((View) v.getParent()).getParent() instanceof ViewGroup) {
                    ViewGroup bar = (ViewGroup) ((View) v.getParent()).getParent();
                    if (!tracks.contains(bar)) tracks.add(bar);
                }
            }
            String vid = idName(v);
            if ((CategoryRing.is(v) || "id_0x7f0b0274".equals(vid)) && HonorGlass.available()) { // Gboard's selected-category ring (the slider replaces it)
                if (v.getBackground() != null) v.setBackground(null);
                v.setAlpha(0f);                                      // the liquid slider replaces it
            }
            if (v instanceof ViewGroup && ("keyboard_expression_header_middle_element_container".equals(vid)
                    || "id_0x7f0b02a9".equals(vid))) tracks.add((ViewGroup) v);
            if (cls.endsWith("ReadingTextCandidateHolderView") && v.getParent() instanceof View) {
                // number pad: the operator column's frame paints a solid slate panel
                View col = (View) v.getParent();
                col.setTag(TAG_DONE + 11, Boolean.TRUE);
                pills.add(col);
            }
            if (cls.endsWith("TranslateLanguageBar") || cls.endsWith("ExpressionSearchBar") || cls.endsWith("KeyboardSideFrame")
                    || cls.endsWith("NoticeHolderView")) pills.add(v);
            // text fields inside the keyboard (Translate's "Type here to translate", emoji / GIF search):
            // Gboard's stroked outline goes, a glass pill takes its place
            if (v instanceof android.widget.EditText && v.getWidth() > 0) {
                v.setTag(TAG_DONE + 13, Boolean.TRUE);
                if (!pills.contains(v)) pills.add(v);
            }
            if (!isKey && bg != null && (cls.endsWith("AccessPointsBar") || cls.endsWith("AccessPointsPanel"))) {
                v.setBackground(null);
                bg = null;
            }
            boolean wide = v.getWidth() >= sw * 0.9f && v.getHeight() > 0;
            if (!isKey && wide && (bg != null || isBoard)) {
                Rect r = new Rect();
                v.getDrawingRect(r);
                ((ViewGroup) root).offsetDescendantRectToMyCoords(v, r);
                slab.union(r);
                if (bg != null && isEffect(bg)) {
                    // Google's own animation (Rambler's dot band is a shader drawable): it stays
                    if (loggedFills.add("effect " + cls + " " + bg.getClass().getName()))
                        L.d("kept animated effect: " + cls + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + bg.getClass().getName());
                } else if (bg != null) {
                    if (loggedFills.add("skin " + cls + " " + bg.getClass().getName()))
                        L.d("skin stripped: " + cls + " id=" + idName(v) + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + bg.getClass().getName());
                    v.setBackground(null);
                }
            }
            if (isKey && "space".equals(Haptics.kind(v))) hideLabel(v, hideSpaceLabel);
            if (isKey && isThemeButton(v)) {        // Theme menu removed: hide its toolbar / panel button
                v.setVisibility(View.GONE);
                continue;
            }
            if (isKey && v.getWidth() > 0 && (v.getWidth() < rootW * 0.7f || isCandidate(v))) {
                keys.add(v);
                continue;
            }
            if (v instanceof ViewGroup) walk((ViewGroup) v, root, slab, keys, inKeyboard || isBoard);
        }
    }

    // ---------------------------------------------------------------- popups

    private static void stylePopup(View v) {
        if (v.getWidth() == 0) return;
        Context c = v.getContext();
        if (!Prefs.b(c, Prefs.GLASS_ON) || !Prefs.b(c, Prefs.POPUP_GLASS)) {
            Object t = v.getTag(0x6c6b0026);
            if (t instanceof View) {
                View tv = (View) t;
                if (HonorGlass.available()) { HonorGlass.clear(tv); HonorGlass.windowOff(v); }
                if (ours(tv.getBackground())) tv.setBackground(null);
                Object ob = tv.getTag(TAG_POPUP_ORIG_BG);
                if (ob instanceof Drawable && tv.getBackground() == null) tv.setBackground((Drawable) ob);   // Gboard's own bubble back
                tv.setTag(TAG_POPUP_ORIG_BG, null);
            }
            v.setTag(0x6c6b0026, null);
            v.setTag(TAG_PREVIEW_SHAPE, null);
            styled.remove(v);
            return;
        }
        // popups wear the keyboard's own clear glass (smoky tint, white letters) whatever is
        // behind: the light recipe over bright apps came out milky, not liquid
        boolean dark = dark(c);
        float dp = c.getResources().getDisplayMetrics().density;
        String sig = generation + ":" + dark + ":" + v.getWidth() + "x" + v.getHeight();
        boolean isPicker = v.getClass().getName().contains("Rectangular");
        Object curT = v.getTag(0x6c6b0026);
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
                    v.setTag(TAG_PICKER_KEY, Haptics.pressedKey());   // this show's key (the finger then slides)
                    v.setTag(TAG_PICKER_WIN, null);
                    v.setTag(0x6c6b0024, null);                        // a fresh show gets its own retries
                    pickerMaterial(v, dark, dp);
                }
                v.setTag(TAG_PICKER_SEEN, now);
                // Gboard pops the picker in with a scale animation: the window blur's shape (window
                // coordinates) follows it until it settles, or it froze offset and too small
                pickerWindowIfMoved(v, c, dark);
            } else if (HonorGlass.available()) reshapePreview(v, c, dark, dp);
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
            if (bubble == null) bubble = smallestWithBackground(v, screenArea);
            if (bubble == null) { L.d("drag overlay: nothing to glass"); return; }
        }
        View root = v.getRootView();
        if (root != null && root != v) {
            root.setBackground(null);
            makeWindowTranslucent(root);
        }
        if (bubble != null) {
            if (bubble.getBackground() != null && !ours(bubble.getBackground()) && bubble.getTag(TAG_POPUP_ORIG_BG) == null)
                bubble.setTag(TAG_POPUP_ORIG_BG, bubble.getBackground());   // restored if popup glass is turned off
            bubble.setBackground(null);
        }
        View target = bubble != null ? bubble : v;
        if (bubble == null) stripPopup(v);
        v.setTag(0x6c6b0026, target);                 // the visible bubble (long-press editing anchors to it too)
        v.setTag(TAG_TARGET_SIZE, target.getWidth() + "x" + target.getHeight());
        if (isPicker) { v.setTag(TAG_PICKER_KEY, Haptics.pressedKey()); v.setTag(TAG_PICKER_SEEN, android.os.SystemClock.uptimeMillis()); }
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
            kd.panelRadius = Math.min(18 * dp, Math.min(target.getWidth(), target.getHeight()) / 2.4f);
            target.setBackground(kd);
            if (target instanceof ViewGroup) universalHighlights((ViewGroup) target, dark, dp);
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
        return k instanceof View ? (View) k : null;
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
    private static boolean ours(Drawable d) {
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
        if (HonorGlass.window(v, c, dark, lastPanel, false, shape, radius)) v.setTag(TAG_PREVIEW_SHAPE, shape);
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
        int[] p = new int[2];
        target.getLocationOnScreen(p);
        RectF t = new RectF(p[0], p[1], p[0] + target.getWidth(), p[1] + target.getHeight());
        // Gboard draws the accents offset inside its frame view: the panel is where the accents
        // really are (their cells' union, a little margin), not the frame's own bounds
        // Layout positions only (no translation / scale): the selected accent animates as the
        // finger slides, and a panel built from drawn positions followed it around
        // Screen-space boxes of the accent cells: each cell's layout box mapped through its
        // parents' real transform (Gboard draws the picker scaled up), but never the cell's own
        // transform, which the selection animates: the panel stays put while you slide.
        RectF cells = new RectF();
        float[] sc = new float[1];
        accentCells(target, cells, 0, sc);
        boolean fromCells = cells.width() > 0 && cells.height() > 0;
        if (fromCells) {
            float m = 10 * target.getResources().getDisplayMetrics().density * (sc[0] > 0 ? sc[0] : 1f);
            cells.inset(-m, -m);
            t = cells;
            if (tab != null) tab.setEmpty();
        }
        if (tab != null && !fromCells) tab.setEmpty();
        if (k == null || !k.isShown()) return t;
        int[] q = new int[2];
        k.getLocationOnScreen(q);
        float dp = target.getResources().getDisplayMetrics().density;
        float kTop = q[1], kL = q[0], kR = q[0] + k.getWidth();
        if (!fromCells && (kTop < t.top + 24 * dp || kTop >= t.bottom - 4 * dp || kR <= t.left || kL >= t.right)) return t;
        if (fromCells) {
            if (tab != null && kTop >= t.bottom - 4 * dp) keyCapScreen(k, tab);
            return t;
        }
        if (tab != null) tab.set(Math.max(kL, t.left), kTop, Math.min(kR, t.right), t.bottom);
        return new RectF(t.left, t.top, t.right, kTop);
    }

    /** Union of the visible accent letters' LAYOUT boxes under {@code v}, in v-root-local coordinates. */
    /** @param scale receives the parents' cumulative scale (for margins) */
    private static void accentCells(View v, RectF out, int depth, float[] scale) {
        if (v.getVisibility() != View.VISIBLE || depth > 8) return;
        if (v instanceof TextView) {
            CharSequence s = ((TextView) v).getText();
            if (s == null || s.length() == 0 || v.getWidth() == 0 || !(v.getParent() instanceof View)) return;
            View p = (View) v.getParent();
            int[] pp = new int[2];
            p.getLocationOnScreen(pp);                 // the parent's origin, all real transforms applied
            float sx = 1f, sy = 1f;
            for (View x = p; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) { sx *= x.getScaleX(); sy *= x.getScaleY(); }
            float l = pp[0] + (v.getLeft() - p.getScrollX()) * sx, t = pp[1] + (v.getTop() - p.getScrollY()) * sy;
            RectF r = new RectF(l, t, l + v.getWidth() * sx, t + v.getHeight() * sy);
            if (out.isEmpty()) out.set(r); else out.union(r);
            scale[0] = Math.max(scale[0], Math.min(sx, sy));
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) accentCells(g.getChildAt(i), out, depth + 1, scale);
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
        if (ch.getTag(0x6c6b0025) != null) return;
        ch.setTag(0x6c6b0025, Boolean.TRUE);
        ch.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                Drawable b = ch.getBackground();
                if (Boolean.TRUE.equals(ch.getTag(TAG_MARKER_LENS))) { if (b != null) ch.setBackground(null); }   // Gboard's solid dot under the lens
                else if (b != null && !(b instanceof AccentDot)) ch.setBackground(new AccentDot(col));
                return true;
            }
        });
    }

    /** Universal path: the accent picker's selection marker becomes a round glass lens. */
    private static void universalHighlights(ViewGroup bubble, boolean dark, float dp) {
        for (int i = 0; i < bubble.getChildCount(); i++) {
            View ch = bubble.getChildAt(i);
            if (ch instanceof TextView || ch instanceof ImageView || ch instanceof ViewGroup && ((ViewGroup) ch).getChildCount() > 0) continue;
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0) continue;
            if (ch.getBackground() == null || ch.getBackground() instanceof KeyDrawable) continue;
            KeyDrawable lens = new KeyDrawable(ch, dark, dp);
            lens.round = true;
            lens.panel = false;
            ch.setBackground(lens);
        }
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
            if (!(ch.getBackground() instanceof AccentDot)) ch.setBackground(null);
            ch.setTag(TAG_DONE + 3, Boolean.TRUE);
            if (!picker) { if (HonorGlass.available()) HonorGlass.clear(ch); continue; }
            markerDot(ch);
            L.d("picker marker dot " + ch.getWidth() + "x" + ch.getHeight());
        }
    }

    /** The dragged toolbar tile when it isn't a key view: the smallest visible framed child. */
    private static View smallestWithBackground(View v, int screenArea) {
        View best = null;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0) continue;
                View r = ch.getBackground() != null && ch.getWidth() * ch.getHeight() < screenArea * 0.3f
                        && !(ch instanceof TextView) ? ch : smallestWithBackground(ch, screenArea);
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

    private static void stripPopup(View v) {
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
                if (!(ch instanceof TextView) && !(ch instanceof ImageView)) {
                    ch.setBackground(null);
                    stripPopup(ch);
                } else if (ch.getWidth() >= v.getWidth() * 0.8f) {
                    ch.setBackground(null);
                }
            }
        }
    }

    // ---------------------------------------------------------------- window

    private static void makeWindowTranslucent(View root) {
        InputMethodService ims = findIms(root.getContext());
        Window w = null;
        if (ims != null && ims.getWindow() != null) w = ims.getWindow().getWindow();
        if (w != null && w.getDecorView() == root.getRootView()) {
            if (w.getDecorView().getTag(TAG_DONE + 7) != null) return;
            w.getDecorView().setTag(TAG_DONE + 7, Boolean.TRUE);
            w.setFormat(PixelFormat.TRANSLUCENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            try {
                // let the keyboard window reach under the gesture bar (the glass continues there);
                // (Gboard pads its own keys above the gesture bar from the insets it receives)
                WindowManager.LayoutParams a = w.getAttributes();
                int fit = a.getFitInsetsTypes();
                int nav = android.view.WindowInsets.Type.navigationBars();
                if ((fit & nav) != 0) {
                    a.setFitInsetsTypes(fit & ~nav);
                    w.setAttributes(a);
                }
                // the decor fits system windows separately; without this the content still stops
                // above the gesture bar. Gboard pads its own keys from the insets it receives.
                w.setDecorFitsSystemWindows(false);
                L.d("ime window asked to extend under the navigation bar");
            } catch (Throwable t) { L.e("fit insets", t); }
            try {
                w.setNavigationBarColor(Color.TRANSPARENT);
                w.setNavigationBarContrastEnforced(false);
                w.getDecorView().setBackground(null);
            } catch (Throwable t) { L.e("nav bar", t); }
            L.d("ime window translucent, crossWindowBlur="
                    + ((WindowManager) ims.getSystemService(Context.WINDOW_SERVICE)).isCrossWindowBlurEnabled());
        } else {
            View r = root.getRootView();
            if (r != null && r.getBackground() != null) r.setBackground(null);
        }
    }

    private static final int TAG_HOLD = 0x6c6b0019;

    /** End of the cold-start hold: fade the keyboard in (once per keyboard view). */
    static void reveal(final View root) {
        if (root.getTag(TAG_HOLD) == null) return;
        root.setTag(TAG_HOLD, null);
        root.animate().alpha(1f).setDuration(110).start();
    }

    static InputMethodService ims(Context c) { return findIms(c); }

    private static InputMethodService findIms(Context c) {
        while (c != null) {
            if (c instanceof InputMethodService) return (InputMethodService) c;
            if (!(c instanceof ContextWrapper)) return null;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** Layout dumps for debugging only: off in normal use (they cost a main-thread walk per mode switch). */
    static boolean DEBUG_TREES = false;

    private static void dump(View v, int depth) {
        if (!DEBUG_TREES) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        Drawable bg = v.getBackground();
        sb.append(v.getClass().getName()).append(" id=").append(idName(v))
                .append(' ').append(v.getWidth()).append('x').append(v.getHeight())
                .append(" bg=").append(bg == null ? "-" : bg.getClass().getSimpleName()
                        + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : ""))
                .append(v.getVisibility() == View.VISIBLE ? "" : " hidden");
        if (v.getClass().getName().endsWith("SoftKeyView") && v.getContentDescription() != null)
            sb.append(" desc=").append(v.getContentDescription().toString().length() > 24 ? "?" : v.getContentDescription());
        // (no text / content descriptions: they can contain what the user typed)
        L.d("tree " + sb);
        if (v instanceof ViewGroup && depth < 16) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), depth > 6 ? 4 : 60);
            for (int i = 0; i < n; i++) dump(g.getChildAt(i), depth + 1);
        }
    }

    private static final java.util.HashMap<Integer, String> idNames = new java.util.HashMap<>();

    static String idName(View v) {
        int id = v.getId();
        if (id == View.NO_ID) return "-";
        String n = idNames.get(id);
        if (n != null) return n;
        try {
            n = v.getResources().getResourceEntryName(id);
        } catch (Throwable t) {
            n = Integer.toHexString(id);
        }
        idNames.put(id, n);
        return n;
    }

    // ---------------------------------------------------------------- press probe

    /**
     * Invisible, stateful key background. Gboard drives key pressed state through the background
     * drawable, so this is where we hear presses: it squishes the key like a droplet and moves
     * Honor's environment light to the touch.
     */
    static final class Probe extends Drawable {
        private final View key;
        private final RectF cap;
        private final float radius;
        private boolean pressed;
        private float press;
        private ValueAnimator anim;

        Probe(View key, RectF cap, float radius) {
            this.key = key;
            this.cap = cap;
            this.radius = radius;
        }

        @Override public void draw(Canvas c) {}
        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            try { return stateChanged(state); } catch (Throwable t) { L.e("probe", t); return false; }
        }

        private boolean stateChanged(int[] state) {
            boolean p = false;
            for (int s : state) if (s == android.R.attr.state_pressed) p = true;
            if (p == pressed) return false;
            pressed = p;
            if (Goo.owns(key)) return false; // finger-tracked spring handles it (time gate broke on >2 s holds)
            if (cap != null) {
                HonorGlass.apply(key, isAccentKey(key) || accentKeys.containsKey(key) ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY,
                        cap, radius, dark(key.getContext()), cap.centerX(), cap.top + cap.height() * 0.4f, p ? 0 : 1);
            }
            jelly(p);
            return false;
        }

        private void jelly(final boolean down) {
            final float amount = Prefs.i(key.getContext(), Prefs.JELLY) / 100f;
            if (amount <= 0.01f) return;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(press, down ? 1f : 0f);
            anim.setDuration(down ? 90 : 460);
            anim.setInterpolator(down ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                    : new PathInterpolator(0.3f, 1.35f, 0.6f, 1f));   // one soft overshoot, no snap-back
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    if (Goo.recentlyTouched(key)) { a.cancel(); return; }   // the finger spring took over
                    press = (Float) a.getAnimatedValue();
                    key.setScaleX(1f + 0.08f * amount * press);
                    key.setScaleY(1f - 0.1f * amount * press);
                    key.setTranslationY(-1.5f * key.getResources().getDisplayMetrics().density * amount * press);
                }
            });
            anim.start();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSPARENT; }
    }

    /** Real cross-window blur, or null when blur is off (battery saver) or not allowed. */
    static Drawable createBlur(View host, int radius, float corner) {
        try {
            WindowManager wm = (WindowManager) host.getContext().getSystemService(Context.WINDOW_SERVICE);
            if (!wm.isCrossWindowBlurEnabled()) return null;
            Object vri = View.class.getMethod("getViewRootImpl").invoke(host);
            if (vri == null) return null;
            Drawable d = (Drawable) vri.getClass().getMethod("createBackgroundBlurDrawable").invoke(vri);
            Class<?> c = d.getClass();
            c.getMethod("setBlurRadius", int.class).invoke(d, radius);
            Method cr = c.getMethod("setCornerRadius", float.class, float.class, float.class, float.class);
            cr.invoke(d, corner, corner, 0f, 0f);
            return d;
        } catch (Throwable t) {
            Log.w(TAG, "blur unavailable: " + t);
            return null;
        }
    }

    /** The glass slab behind the whole keyboard. */
    static final class BodyDrawable extends Drawable {
        final boolean dark;
        private final View host;
        private final float dp;
        private final RectF slab = new RectF();
        private Drawable blur;
        private boolean blurTried;
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Paint frost;
        private final Path clip = new Path();

        /** Window shown again: blur may be available now (battery saver off, surface recreated). */
        void retryBlur() {
            if (blur == null) { blurTried = false; invalidateSelf(); }
        }

        BodyDrawable(View host, boolean dark, float dp) {
            this.host = host;
            this.dark = dark;
            this.dp = dp;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.2f * dp);
        }

        void setSlab(Rect r) {
            if (slab.left == r.left && slab.top == r.top && slab.right == r.right && slab.bottom == r.bottom) return;
            slab.set(r);
            float top = slab.top, bottom = slab.bottom;
            int t1 = dark ? 0x3a101217 : 0x55e9ecf2;
            // the nav strip continues the slab's BOTTOM colour: restarting the gradient there drew a
            // faint light line where the two meet (reported on a foldable)
            tint.setShader(new LinearGradient(0, top, 0, bottom,
                    flat ? t1 : dark ? 0x261a1d24 : 0x40f6f7fb, t1, Shader.TileMode.CLAMP));   // see-through: the blur does the frosting
            rim.setShader(new LinearGradient(0, top, 0, top + 24 * dp,
                    dark ? 0x66ffffff : 0xe6ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
            sheen.setShader(new LinearGradient(0, top, 0, top + 90 * dp,
                    dark ? 0x14ffffff : 0x40ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
            invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            try { drawSlab(c); } catch (Throwable t) { L.e("body draw", t); }
        }

        /** Navigation-bar strip: flat glass continuing the slab (no corners, no top rim). */
        boolean flat;

        private void drawSlab(Canvas c) {
            if (slab.isEmpty()) return;
            float r = flat ? 0f : 26 * dp;
            if (!blurTried) {
                blurTried = true;
                blur = createBlur(host, 70, r);
                Log.i(TAG, "body blur=" + (blur != null) + " slab=" + slab);
            }
            if (blur != null) {
                blur.setBounds((int) slab.left, (int) slab.top, (int) slab.right, (int) slab.bottom);
                blur.draw(c);
            }
            clip.reset();
            clip.addRoundRect(slab, new float[]{r, r, r, r, 0, 0, 0, 0}, Path.Direction.CW);
            if (blur == null) {
                // no cross-window blur on this phone (or battery saver): a dense frost instead of a
                // faint see-through tint, so the keys stay readable over bright apps
                if (frost == null) {
                    frost = new Paint(Paint.ANTI_ALIAS_FLAG);
                    frost.setShader(new LinearGradient(0, slab.top, 0, slab.bottom,
                            flat ? (dark ? 0xf2121419 : 0xf5e6e9ef) : dark ? 0xe61c1f27 : 0xeef2f4f8, dark ? 0xf2121419 : 0xf5e6e9ef, Shader.TileMode.CLAMP));
                }
                c.drawPath(clip, frost);
            }
            c.drawPath(clip, tint);
            if (flat) return;
            c.drawPath(clip, sheen);
            RectF edge = new RectF(slab.left + 0.6f * dp, slab.top + 0.6f * dp, slab.right - 0.6f * dp, slab.bottom + r);
            c.drawRoundRect(edge, r, r, rim);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A glass key cap. Reacts to the pressed state with a jelly squish. */
    static final class KeyDrawable extends Drawable {
        /** Accent tint (ARGB) under the glass for action keys, 0 = none. */
        int accent;
        private Paint accentPaint;

        final boolean dark;
        private final View key;
        private final float dp;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint spec = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lip = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cap = new RectF();
        private boolean pressed;
        private float press; // 0..1 animated
        private ValueAnimator anim;

        KeyDrawable(View key, boolean dark, float dp) {
            this.key = key;
            this.dark = dark;
            this.dp = dp;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1f * dp);
            lip.setStyle(Paint.Style.STROKE);
            lip.setStrokeWidth(1.4f * dp);
        }

        /** Toolbar buttons are round glass (like Honor's path), keys are rounded rects. */
        boolean round;
        /** Header buttons: the round cap (and its label, see shiftContent) sits this many px lower. */
        float drop;
        /** Popup / accent picker: the whole view is the glass, denser (it floats over other keys). */
        boolean panel;
        float panelRadius;
        private Drawable blur;
        private boolean blurTried;
        // liquid merge (universal path): neighbour cap in this cap's coordinates + blend radius
        private RectF mergeRect;
        private float mergeK, mergeRadius;
        private boolean hidden;

        void merge(RectF neighbourInCap, float k, float radius) {
            mergeRect = neighbourInCap;
            mergeK = k;
            mergeRadius = radius;
            invalidateSelf();
        }

        /** The neighbour of a merge: its cap is drawn by the dragged key as one body. */
        void hide(boolean h) {
            if (hidden == h) return;
            hidden = h;
            invalidateSelf();
        }

        RectF capRect() { return cap; }

        /**
         * Glass casts no shadow. Without this Android derives a plain dark rectangle from the
         * bounds, and the finger spring lifts the key (elevation) -> a black patch shows through
         * the see-through cap, worst while dragging a merge.
         */
        @Override public void getOutline(android.graphics.Outline o) {
            if (cap.isEmpty()) { o.setEmpty(); return; }
            o.setRoundRect((int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom, panel ? panelRadius : capRadius());
            o.setAlpha(0f);
        }

        float capRadius() { return round ? cap.height() / 2f : Glass.capRadius(cap, dp); }

        @Override protected void onBoundsChange(Rect b) {
            float ix = panel ? 0 : 3 * dp, iy = panel ? 0 : 5 * dp;
            cap.set(b.left + ix, b.top + iy, b.right - ix, b.bottom - iy);
            Object kc = key.getTag(TAG_CAP);
            if (!panel && !round && kc instanceof RectF) cap.set((RectF) kc);   // centred on the label (issue #1)
            if (round) {
                float d = Math.min(b.width(), b.height()) - 10 * dp;
                cap.set(b.exactCenterX() - d / 2f, b.exactCenterY() - d / 2f + drop, b.exactCenterX() + d / 2f, b.exactCenterY() + d / 2f + drop);
            }
            fill.setShader(new LinearGradient(0, cap.top, 0, cap.bottom,
                    dark ? 0x2effffff : 0x8cffffff, dark ? 0x12ffffff : 0x59ffffff, Shader.TileMode.CLAMP));
            // Rim lit from the top-left, fading to a faint edge bottom-right: reads as a curved edge
            rim.setShader(new LinearGradient(cap.left, cap.top, cap.right, cap.bottom,
                    new int[]{dark ? 0x8cffffff : 0xffffffff, dark ? 0x1affffff : 0x66ffffff, dark ? 0x40ffffff : 0xb3ffffff},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            // Light caught inside the bottom edge, like a lens focusing it
            lip.setShader(new LinearGradient(0, cap.bottom - 8 * dp, 0, cap.bottom,
                    0x00ffffff, dark ? 0x33ffffff : 0x80ffffff, Shader.TileMode.CLAMP));
            float sr = Math.max(1f, Math.max(cap.width(), cap.height()) * 0.7f);   // radius must be > 0
            spec.setShader(new RadialGradient(cap.left + cap.width() * 0.3f, cap.top, sr,
                    dark ? 0x30ffffff : 0x73ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
            glow.setShader(new RadialGradient(cap.centerX(), cap.centerY(), Math.max(1f, Math.max(cap.width(), cap.height()) * 0.8f),
                    dark ? 0x40ffffff : 0x66ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
        }

        private android.graphics.RuntimeShader shader;
        private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Paint popupFrost;

        @Override public void draw(Canvas c) {
            if (cap.isEmpty() || hidden) return;
            float r = panel ? panelRadius : capRadius();
            if (panel && !blurTried) {
                blurTried = true;
                blur = createBlur(key, 40, r);   // popups: the system blur behind the bubble
            }
            if (blur != null) {
                blur.setBounds((int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom);
                blur.draw(c);
            } else if (panel) {
                // popup over the keys and no cross-window blur: the letters underneath read straight
                // through the bubble (long-press "." symbols unreadable). Dense frost instead.
                if (popupFrost == null) { popupFrost = new Paint(Paint.ANTI_ALIAS_FLAG); popupFrost.setColor(dark ? 0xeb1c1f27 : 0xf0eef0f4); }
                c.drawRoundRect(cap, r, r, popupFrost);
            }
            if (accent != 0) {                       // Enter / action key: lightly tinted glass, like Honor's ACCENT
                if (accentPaint == null) accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                accentPaint.setColor(accent);
                c.drawRoundRect(cap, r, r, accentPaint);
            }
            if (Universal.shaders()) {
                int saved = -1;
                try {
                    // one shader pass per key: SDF lens, compressed rim, dispersion, tilt-lit specular
                    if (shader == null) { shader = new android.graphics.RuntimeShader(Universal.CAP); glass.setShader(shader); }
                    shader.setFloatUniform("size", cap.width(), cap.height());
                    shader.setFloatUniform("radius", r);
                    shader.setFloatUniform("dark", dark ? 1f : 0f);
                    shader.setFloatUniform("light", Universal.lightX, Universal.lightY);
                    shader.setFloatUniform("press", Math.min(1f, Math.max(press, Goo.pressOf(key))));
                    shader.setFloatUniform("dp", dp);
                    shader.setFloatUniform("density", panel ? 2.4f : 1f);
                    RectF m = mergeRect;
                    shader.setFloatUniform("merge", m != null ? 1f : 0f);
                    shader.setFloatUniform("rectB", m != null ? m.left : 0f, m != null ? m.top : 0f, m != null ? m.right : 0f, m != null ? m.bottom : 0f);
                    shader.setFloatUniform("radiusB", mergeRadius);
                    shader.setFloatUniform("k", mergeK);
                    saved = c.save();
                    c.translate(cap.left, cap.top);
                    if (m != null) {
                        // the fused drop reaches over the neighbour: draw the union (ancestors are unclipped)
                        float pad = mergeK;
                        c.drawRect(Math.min(0, m.left) - pad, Math.min(0, m.top) - pad,
                                Math.max(cap.width(), m.right) + pad, Math.max(cap.height(), m.bottom) + pad, glass);
                    } else {
                        c.drawRect(0, 0, cap.width(), cap.height(), glass);
                    }
                    c.restore();
                    Universal.failures = 0;                                  // "in a row": a good frame clears it
                    return;
                } catch (Throwable t) {
                    if (saved >= 0) try { c.restoreToCount(saved); } catch (Throwable ignored) {}
                    if (++Universal.failures >= 3) Universal.broken = true;  // this GPU can't run it: drawn glass from now on
                    L.e("glass shader disabled", t);
                }
            }
            c.drawRoundRect(cap, r, r, fill);
            c.drawRoundRect(cap, r, r, spec);
            if (press > 0.01f) {
                glow.setAlpha((int) (255 * press));
                c.drawRoundRect(cap, r, r, glow);
            }
            RectF in = new RectF(cap);
            in.inset(1.5f * dp, 1.5f * dp);
            c.drawRoundRect(in, r - 1.5f * dp, r - 1.5f * dp, lip);
            RectF e = new RectF(cap);
            e.inset(0.5f * dp, 0.5f * dp);
            c.drawRoundRect(e, r, r, rim);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean p = false;
            for (int s : state) if (s == android.R.attr.state_pressed) p = true;
            if (p == pressed) return false;
            pressed = p;
            animate(p);
            return true;
        }

        private void animate(final boolean down) {
            if (Goo.owns(key)) return; // the finger-tracked spring owns scale: never fight it
            if (Prefs.i(key.getContext(), Prefs.JELLY) == 0) return;   // press squish off / Remove animations
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(press, down ? 1f : 0f);
            anim.setDuration(down ? 90 : 420);
            // Release overshoots below zero and settles: the cap wobbles back like a droplet
            anim.setInterpolator(down ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                    : new PathInterpolator(0.34f, 1.56f, 0.64f, 1f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    if (Goo.recentlyTouched(key)) { a.cancel(); return; }   // the finger spring took over
                    press = (Float) a.getAnimatedValue();
                    float sq = press;
                    key.setScaleX(1f + 0.06f * sq);
                    key.setScaleY(1f - 0.08f * sq);
                    invalidateSelf();
                }
            });
            anim.start();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
