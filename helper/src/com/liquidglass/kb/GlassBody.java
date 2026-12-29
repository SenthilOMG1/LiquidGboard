package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.DEBUG_TREES;
import static com.liquidglass.kb.Glass.TAG;
import static com.liquidglass.kb.Glass.TAG_POPUP_ROOT;
import static com.liquidglass.kb.Glass.TAG_SIG;
import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.dumpedRoots;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.idName;
import static com.liquidglass.kb.Glass.styled;
import static com.liquidglass.kb.GlassWindow.TAG_HOLD;
import static com.liquidglass.kb.GlassWindow.findIms;
import static com.liquidglass.kb.GlassWindow.imeNavFrame;
import static com.liquidglass.kb.GlassWindow.ims;
import static com.liquidglass.kb.GlassWindow.navBar;
import static com.liquidglass.kb.GlassWindow.universalNavColor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.lang.reflect.Method;
import java.util.ArrayList;

final class GlassBody {
    private GlassBody() {}

    /**
     * Universal path: the IME window's navigation-bar strip (below Gboard's view, Gboard paints it
     * in the theme colour: a white bar under the glass in light mode) gets the same glass, flat.
     */
    static void universalNavStrip(View root, boolean dark, float dp) {
        View decor = root.getRootView();
        if (decor == null || decor == root) return;
        GlassWindow.navBarViews(root);
        int[] rl = new int[2];
        root.getLocationInWindow(rl);
        ArrayList<View> strips = new ArrayList<>();
        collectOutside(decor, root, rl[1] + root.getHeight(), strips);
        for (View v : strips) {
            if (v.getClass().getName().endsWith("NavigationBarFrame")) continue;
            drawUniversalStrip(v, dark, dp);
        }
    }

    static void drawUniversalStrip(View v, boolean dark, float dp) {
        Drawable bg = v.getBackground();
        if (Floating.active()) {                           // floating: no glass strip (nor its rim) at the bottom
            StripHold.forget(v);
            if (bg instanceof BodyDrawable) { ((BodyDrawable) bg).resetBlur(); v.setBackground(null); }
            return;
        }
        BodyDrawable nav = bg instanceof BodyDrawable ? (BodyDrawable) bg : null;
        if (nav == null || nav.dark != dark) {
            nav = new BodyDrawable(v, dark, dp);
            nav.flat = true;
            v.setBackground(nav);
            StripHold.keep(v, nav);
        }
        nav.setSlab(new Rect(0, 0, v.getWidth(), v.getHeight()));
    }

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
            // the window's bottom edge in screen coordinates (its bounds need not start at y=0: windowed / offset displays)
            if (wm != null) screenH = wm.getBounds().bottom;
            return p[1] + slab.bottom >= screenH - 4;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Extend the body material through the navigation strip. */
    static boolean navStripGlass(View f, boolean dark) {
        if (Floating.active()) {
            // floating: the keyboard isn't down here, the strip is the app's (buttons over it, like stock)
            String sig = navSig(f, dark);
            if (!sig.equals(f.getTag(TAG_HOLD + 1))) { HonorGlass.clear(f); f.setTag(TAG_HOLD + 1, sig); }
            return true;
        }
        float dp = f.getResources().getDisplayMetrics().density;
        // its top sits on the keyboard's top with the body's own rounded corners (reaching -4000 left
        // square grey corners beside the body's round ones); clipped to the strip, no top rim shows
        RectF shape = new RectF(0, navTop(f), f.getWidth(), f.getHeight() + 600);
        String sig = navSig(f, dark);
        boolean ok = HonorGlass.apply(f, lastPanel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, shape, 28 * dp, dark, 0, 0, -1);
        // remember the shape only once it really took: a material surface that wasn't ready is retried by
        // the periodic nav check (~1/s), at most NAV_TRIES times for one shape (then the next change retries)
        Object n = f.getTag(TAG_NAV_FAILS);
        int fails = ok ? 0 : (n instanceof Integer ? (Integer) n : 0) + 1;
        boolean settle = ok || fails >= NAV_TRIES;          // done with this shape either way: the next one starts at 0
        f.setTag(TAG_NAV_FAILS, settle ? null : fails);
        f.setTag(TAG_HOLD + 1, settle ? sig : null);
        return ok;
    }

    private static final int TAG_NAV_FAILS = 0x6c6b0080, NAV_TRIES = 5;

    static String navSig(View f, boolean dark) {
        return generation + ":" + dark + ":" + lastPanel + ":" + f.getWidth() + "x" + f.getHeight() + ":" + Math.round(navTop(f))
                + (Floating.active() ? ":float" : "");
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
    static boolean applyBody(View root, boolean panel, RectF r, boolean dark, float dp) {
        if (root.getTag(0x6c6b0023) == null) {
            root.setTag(0x6c6b0023, Boolean.TRUE);
            View host = bodyHost(root);
            if (host != root) HonorGlass.clear(host);              // material briefly lived on inputArea
        }
        if (root.getTag(TAG_POPUP_ROOT) == null) {      // the keyboard's state, never a popup's own root
            lastPanel = panel;
            bodyRootRef = new java.lang.ref.WeakReference<>(root);
        }
        boolean ok = HonorGlass.apply(root, panel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, r, 28 * dp, dark, 0, 0, -1);
        View f = imeNavFrame != null ? imeNavFrame.get() : null;
        if (f != null && f.isAttachedToWindow() && f.getWidth() > 0 && f.getRootView() == root.getRootView()) navStripGlass(f, dark);
        return ok;
    }

    /** Re-apply the Honor body when its adaptive tint or AI edge changes. */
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

    static boolean lastPanel;
    private static java.lang.ref.WeakReference<View> bodyRootRef;

    /** Universal path: the keyboard root and its slab, for {@link Focus}, the AI glow and the chips. */
    static void markBody(View root, Rect slab) {
        if (root.getTag(TAG_POPUP_ROOT) != null) return;
        bodyRootRef = new java.lang.ref.WeakReference<>(root);
        root.setTag(TAG_SIG + 1, new Rect(slab));
    }

    /** The keyboard root that wears the body glass (for {@link Focus}), or null. */
    static View bodyRoot() {
        View r = bodyRootRef != null ? bodyRootRef.get() : null;
        return r != null && r.isAttachedToWindow() ? r : null;
    }

    /** The glass slab in the root's own coordinates (the whole root when unknown). */
    static Rect bodyRect(View root) {
        Rect r = slabRect(root);
        return r != null ? r : new Rect(0, 0, root.getWidth(), root.getHeight());
    }

    /** The glass slab (root coordinates), or null when none is known yet. */
    static Rect slabRect(View root) {
        Object r = root.getTag(TAG_SIG + 1);
        return r instanceof Rect && !((Rect) r).isEmpty() ? new Rect((Rect) r) : null;
    }

    static void keyBounds(ViewGroup g, View root, Rect out) {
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
    static void glassOutsideRoot(View root, boolean dark, boolean panel, float dp) {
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
            if (Floating.active()) {                              // the keyboard floats: the strip is the app's
                if (styled.remove(v) != null && HonorGlass.available()) HonorGlass.clear(v);
                continue;
            }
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
        // a container spanning the window's width that reaches down behind the strip: its fill would show
        // through the strip's glass. Only those: an OEM overlay or divider above the keyboard keeps its colour.
        Drawable bg = v.getBackground();
        boolean behindStrip = v.getWidth() >= root.getWidth() * 0.9f && l[1] + v.getHeight() > rootBottom - 4;
        if (!belowKeyboard && behindStrip && bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) > 0
                && !isAncestorOf(v, root)) {
            v.setBackground(null);
        }
    }

    private static boolean isAncestorOf(View a, View b) {
        for (Object p = b.getParent(); p instanceof View; p = ((View) p).getParent()) if (p == a) return true;
        return false;
    }

    /** Real cross-window blur, or null when blur is off (battery saver) or not allowed. */
    static Drawable createBlur(View host, int radius, float corner) {
        return createBlur(host, radius, corner, false);
    }

    /** {@code roundBottom}: a popup (all four corners); the keyboard slab runs off the screen's bottom. */
    static Drawable createBlur(View host, int radius, float corner, boolean roundBottom) {
        Drawable d = null;
        try {
            if (android.os.Build.VERSION.SDK_INT < 31) return null;   // cross-window blur: Android 12+
            // A hidden system call, which most phones refuse. The preview on an Honor phone must not look better than
            // the phones it stands for: there the public blur window (FrostWindow) does the work.
            if (Prefs.b(host.getContext(), Prefs.UNIVERSAL)) return null;
            WindowManager wm = (WindowManager) host.getContext().getSystemService(Context.WINDOW_SERVICE);
            if (!wm.isCrossWindowBlurEnabled()) return null;
            Object vri = View.class.getMethod("getViewRootImpl").invoke(host);
            if (vri == null) return null;
            d = (Drawable) vri.getClass().getMethod("createBackgroundBlurDrawable").invoke(vri);
            Class<?> c = d.getClass();
            c.getMethod("setBlurRadius", int.class).invoke(d, radius);
            Method cr = c.getMethod("setCornerRadius", float.class, float.class, float.class, float.class);
            float bottom = roundBottom ? corner : 0f;
            cr.invoke(d, corner, corner, bottom, bottom);   // TL, TR, BL, BR
            return d;
        } catch (Throwable t) {
            if (d != null) d.setVisible(false, false);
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
        private final Paint plain = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int blurRadius = -1;
        private FrostWindow windowBlur;
        private final Rect blurBounds = new Rect();
        private final Path clip = new Path();
        private final RectF edge = new RectF();
        private static boolean slabBlurred;
        private float edgeFactor = -1f;
        private int tuned = -1;

        void resetBlur() {
            if (windowBlur != null) { windowBlur.close(); windowBlur = null; }
            if (blur != null) blur.setVisible(false, false);
            blur = null;
            blurTried = false;
            invalidateSelf();
        }

        BodyDrawable(View host, boolean dark, float dp) {
            this.host = host;
            this.dark = dark;
            this.dp = dp;
            rim.setStyle(Paint.Style.STROKE);
        }

        /** Docked at the screen's bottom: only the top corners round (the display's own cut the rest). */
        private boolean docked = true;

        void setDocked(boolean d) {
            if (docked == d) return;
            docked = d;
            slab.setEmpty();             // re-shape on the next setSlab
            resetBlur();                 // its corners follow
        }

        void setSlab(Rect r) {
            Context context = host.getContext();
            float edgeK = GlassTune.edge(context);
            int radiusPx = GlassTune.blurPx(context);
            boolean blurChanged = blurRadius != radiusPx;
            if (blurChanged) {
                blurRadius = radiusPx;
                // a frost window takes the new radius live (request below): rebuilt, it blinked at every step of the slider
                if (windowBlur == null || !windowBlur.showing() || radiusPx <= 0) resetBlur();
            }
            boolean sameBounds = slab.left == r.left && slab.top == r.top && slab.right == r.right && slab.bottom == r.bottom;
            if (sameBounds && !blurChanged && tuned == Glass.generation) return;
            tuned = Glass.generation;
            slab.set(r);
            if (!flat && !slab.isEmpty() && host.getTag(TAG_POPUP_ROOT) == null) TiltRim.slab(host, slab);
            if (!sameBounds) {
                float radius = flat ? 0f : 26 * dp;
                clip.rewind();
                float low = docked ? 0f : radius;   // floating / one-handed: all four round, like Honor
                clip.addRoundRect(slab, new float[]{radius, radius, radius, radius, low, low, low, low}, Path.Direction.CW);
                edge.set(slab.left + 0.6f * dp, slab.top + 0.6f * dp, slab.right - 0.6f * dp,
                        docked ? slab.bottom + radius : slab.bottom - 0.6f * dp);
            }
            if (slab.isEmpty()) resetBlur();
            else if (windowBlur != null) windowBlur.request(r, radiusPx, flat ? 0f : 26 * dp, docked);
            edgeFactor = edgeK;
            invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            try { drawSlab(c); } catch (Throwable t) { L.e("body draw", t); }
        }

        /** Navigation-bar strip: flat glass continuing the slab (no corners, no top rim). */
        boolean flat;

        /** Emoji / GIF panel: a denser layer, like Honor's PANEL material (the grid sits on it, not on the app). */
        private boolean panel;
        private float panelK;                                // 0 = keys, 1 = panel
        private android.animation.ValueAnimator panelAnim;

        void setPanel(boolean p) {
            if (panel == p) return;
            panel = p;
            // glides: the keys leave a moment before Gboard has its emoji ready, a jump to the thicker sheet then flashed
            if (panelAnim != null) panelAnim.cancel();
            if (!host.isShown()) { panelK = p ? 1f : 0f; invalidateSelf(); return; }
            panelAnim = android.animation.ValueAnimator.ofFloat(panelK, p ? 1f : 0f);
            panelAnim.setDuration(160);
            panelAnim.addUpdateListener(a -> { panelK = (Float) a.getAnimatedValue(); invalidateSelf(); });
            panelAnim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { invalidateSelf(); }     // once more, to keep
            });
            panelAnim.start();
        }

        private void drawSlab(Canvas c) {
            if (slab.isEmpty()) return;
            float r = flat ? 0f : 26 * dp;
            if (!blurTried) {
                blurTried = true;
                // "Window blur" off (universal honours it too): the drawn frost alone
                if (blurRadius > 0 && android.os.Build.VERSION.SDK_INT >= 31 && Prefs.b(host.getContext(), Prefs.WINDOW_BLUR)) {
                    blur = createBlur(host, blurRadius, r, !docked);
                    WindowManager wm = host.getContext().getSystemService(WindowManager.class);
                    if (blur == null && !flat && host.getTag(TAG_POPUP_ROOT) == null && host.isAttachedToWindow()
                            && wm != null && wm.isCrossWindowBlurEnabled()) {
                        windowBlur = new FrostWindow(host, this);
                        slab.round(blurBounds);
                        windowBlur.request(blurBounds, blurRadius, r, docked);
                    }
                }
                L.d("body blur=" + (blur != null ? "layer" : windowBlur != null ? "window" : "none") + " radius=" + blurRadius + (flat ? " strip" : ""));
            } else if (windowBlur != null && windowBlur.idle()) {
                // the frost window closes whenever the keyboard hides: reopen it on the next show
                slab.round(blurBounds);
                windowBlur.request(blurBounds, blurRadius, r, docked);
            }
            boolean blurred = blur != null || windowBlur != null && windowBlur.works()
                    || flat && slabBlurred;   // the slab's blur window runs on under this strip: same sheet, no seam
            if (!flat && host.getTag(TAG_POPUP_ROOT) == null && slabBlurred != blurred) {
                slabBlurred = blurred;
                host.post(TiltRim::redraw);   // the strip may have drawn first
            }
            if (blur != null) {
                boolean seen = !FrostWindow.covered();       // else the picture below hides all of it: Android needn't make it
                if (blur.isVisible() != seen) blur.setVisible(seen, false);
                blur.setBounds((int) slab.left, (int) slab.top, (int) slab.right, (int) slab.bottom);
                if (seen) blur.draw(c);
            }
            TiltRim.register(this);
            if (!flat && host.getTag(TAG_POPUP_ROOT) == null) TiltRim.slab(host, slab);   // follows a moved / floating keyboard
            if (!(flat && underSlab())) sheet(c, blurred);   // edge to edge the slab is here already: a second sheet showed as a darker strip
            float width = rimLight.shade(rim, host, getBounds(), dark, edgeFactor > 0 ? edgeFactor : 1f, dp);
            boolean ai = HonorGlass.aiEdgeColor != 0;
            if (flat) {
                // the strip continues the slab's rim: down both sides and round the screen's bottom corners
                float in = 0.6f * dp, R = Math.min(28 * dp, slab.height());
                stripRim.rewind();
                stripRim.moveTo(slab.left + in, slab.top);
                stripRim.lineTo(slab.left + in, slab.bottom - R);
                stripRim.quadTo(slab.left + in, slab.bottom - in, slab.left + R, slab.bottom - in);
                stripRim.lineTo(slab.right - R, slab.bottom - in);
                stripRim.quadTo(slab.right - in, slab.bottom - in, slab.right - in, slab.bottom - R);
                stripRim.lineTo(slab.right - in, slab.top);
                strokeRim(c, stripRim, null, 0f, width, ai);
                return;
            }
            strokeRim(c, null, edge, r, width, ai);
        }

        /** The sheet over the blur: smoke, Frost's haze and the light caught in the glass. */
        private void sheet(Canvas c, boolean blurred) {
            Context context = host.getContext();
            float smoke = GlassTune.smoke(context, blurred, panelK), milk = GlassTune.milk(context);
            if (Universal.shaders() && c.isHardwareAccelerated()) {
                try {
                    LiveScene.join(this);
                    host.getLocationOnScreen(stripAt);
                    float x = slab.left, y = slab.top, w = slab.width(), h = slab.height();
                    Rect s = TiltRim.slabOnScreen();
                    if (flat && !s.isEmpty()) {              // the strip is the slab going on: same light, same lens at the sides
                        x = s.left - stripAt[0];
                        y = s.top - stripAt[1];
                        w = s.width();
                        h = s.height();
                    }
                    if (flat || docked) h += 200 * dp;       // it runs off the screen: no edge down there, so no lens
                    if (flat) FrostWindow.strip(LiveScene.strength() > 0f ? stripAt[1] + Math.round(slab.bottom) : 0);
                    if (!LiveScene.still() || panelAnim != null && panelAnim.isRunning()) { panes(c, smoke, milk, x, y, w, h); return; }
                    if (still == null) still = new StillGlass();
                    if (still.stale(Glass.generation, smoke, x, y, w, h, stripAt[0] - s.left, stripAt[1] - s.top, s.width(), s.height(),
                            slab.left, slab.top, slab.right, slab.bottom, panelK, LiveScene.serial())) {
                        boolean made = false;
                        try { panes(still.begin(slab), smoke, milk, x, y, w, h); made = true; }
                        finally { still.end(); if (!made) still.drop(); }
                    }
                    still.draw(c);
                    return;
                } catch (RuntimeException e) {
                    Universal.broken = true;
                    L.e("slab shader off", e);
                }
            }
            plain.setColor(GlassTune.film(smoke, milk));
            c.drawPath(clip, plain);
        }

        /** The plain sheet or the one that bends the app, both while one turns into the other. */
        private void panes(Canvas c, float smoke, float milk, float x, float y, float w, float h) {
            Context context = host.getContext();
            float live = LiveScene.strength();
            for (int i = live < 1f ? 0 : 1; i <= (live > 0f ? 1 : 0); i++) {
                LensPaint glass = LensPaint.slab(i == 1);
                glass.tune(context, dp);
                glass.smoke(i == 1 ? GlassTune.denser(context, GlassTune.tone(context), panelK) : smoke, milk);
                glass.place(x, y, w, h, 26 * dp, stripAt[0] + x, stripAt[1] + y);
                glass.strength(i == 1 ? live : 1f);
                c.drawPath(clip, glass.paint);
            }
        }

        private StillGlass still;
        private final int[] stripAt = new int[2];

        /** The keyboard's slab reaches down behind this whole strip. */
        private boolean underSlab() {
            Rect s = TiltRim.slabOnScreen();
            host.getLocationOnScreen(stripAt);
            return !s.isEmpty() && s.top <= stripAt[1] && s.bottom >= stripAt[1] + host.getHeight() - 2;
        }

        private final TiltRim rimLight = new TiltRim();
        private final Path stripRim = new Path();

        /** The rim: a soft glow under a bright core while AI is on, else the lit edge. */
        private void strokeRim(Canvas c, Path path, RectF rect, float r, float width, boolean ai) {
            if (ai) {
                int col = rim.getColor();
                rim.setAlpha((int) (Color.alpha(col) * 0.35f));
                rim.setStrokeWidth(width * 2.2f);
                if (path != null) c.drawPath(path, rim); else c.drawRoundRect(rect, r, r, rim);
                rim.setColor(col);
            }
            rim.setStrokeWidth(width);
            if (path != null) c.drawPath(path, rim); else c.drawRoundRect(rect, r, r, rim);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
