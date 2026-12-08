package com.liquidglass.kb;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.lang.ref.WeakReference;

/**
 * Who owns the keyboard glass while Gboard floats. Floating, Gboard hides the InputView and draws
 * the keyboard in a SIBLING layer of the same IME window (content > layer > frame tagged
 * ".keyboard-base-area"). That layer used to be taken for a popup window: the floating keyboard got
 * no body glass (universal: bare; Honor: the popup path blurred the whole full-screen window) and
 * two roots fought over the one window blur.
 *
 * Now the layer is a keyboard root of its own ("host"). Exactly one root owns the glass at a time:
 * the host while its floating frame shows (body, window blur shaped to the frame, glow, liquid
 * keys), the InputView otherwise. The root that is not the owner stands down: its own glass is
 * cleared and it never touches the window blur. While nothing floats the host only glasses its
 * keys (Gboard's apps-grid overlay lives there too), like a popup with no body.
 */
final class FloatHost {
    private FloatHost() {}

    static final int TAG_HOST = 0x6c6b0070;
    static final int TAG_STOOD = 0x6c6b0071;
    private static final int TAG_RETIRED = 0x6c6b0072;

    /** {@code k}'s layer when it lives in the keyboard's own window beside the InputView, else null. */
    static View layerOf(View k) {
        View main = mainIn(k.getRootView());
        if (main == null || contains(main, k)) return null;
        View prev = null;
        for (ViewParent p = k.getParent(); p instanceof View; p = p.getParent()) {
            View pv = (View) p;
            if (contains(pv, main)) return prev;              // the child of the shared ancestor, on k's side
            prev = pv;
        }
        return null;
    }

    static boolean retired(View root) {
        return root.getTag(TAG_RETIRED) != null;
    }

    /** The host while nothing floats: keys only, no body, hands off the window. */
    static boolean idle(View root) {
        return root.getTag(TAG_HOST) != null && root.getTag(Glass.TAG_POPUP_ROOT) != null;
    }

    /**
     * Runs first in every glass pass.
     * @param floatBox receives the floating frame (host roots)
     * @param floating receives whether the host floats
     * @return false: this root stands down this pass
     */
    static boolean gate(View root, Rect floatBox, boolean[] floating) {
        if (root.getTag(TAG_RETIRED) != null) return false;
        if (root.getTag(TAG_HOST) != null) {
            boolean f = Floating.detect(root, Floating.holder((ViewGroup) root), floatBox);
            boolean was = root.getTag(Glass.TAG_POPUP_ROOT) == null;
            root.setTag(Glass.TAG_POPUP_ROOT, f ? null : Boolean.TRUE);   // every main-keyboard check follows
            if (f && !was) {
                L.d("floating layer owns the keyboard glass");
                View main = mainIn(root.getRootView());
                if (main != null && main.getTag(TAG_STOOD) == null) { main.setTag(TAG_STOOD, Boolean.TRUE); clear(main); }
            }
            if (!f && was) {
                L.d("floating layer hands the glass back");
                clear(root);
                wake(mainIn(root.getRootView()));
            }
            floating[0] = f;
            return true;
        }
        if (root.getTag(Glass.TAG_POPUP_ROOT) == null && Floating.ownedByOther(root)) {
            if (root.getTag(TAG_STOOD) == null) {
                root.setTag(TAG_STOOD, Boolean.TRUE);
                L.d("keyboard view stands down (floating layer owns the glass)");
                clear(root);
                wake(Floating.owner());                         // its window shape may have been overwritten
            }
            return false;
        }
        root.setTag(TAG_STOOD, null);
        return true;
    }

    /**
     * The IME window's own root, taken for a popup before the InputView was known (Gboard opened
     * straight into floating mode): it would glass the whole window over the real roots. Off for good.
     */
    static void retire(View windowRoot) {
        if (windowRoot.getTag(TAG_RETIRED) != null) return;
        windowRoot.setTag(TAG_RETIRED, Boolean.TRUE);
        windowRoot.setTag(TAG_STOOD, Boolean.TRUE);          // no per-frame guard either
        L.d("ime window root retired as a popup");
        Object rs = windowRoot.getTag(Glass.TAG_SIG);
        if (rs instanceof Runnable) windowRoot.removeCallbacks((Runnable) rs);
        clear(windowRoot);
        wake(mainIn(windowRoot));
    }

    /**
     * Pre-draw of a stood-down root: its owner vanished without handing back (layer detached or
     * collapsed): take the glass back now.
     */
    static boolean recover(View root) {
        if (root.getTag(TAG_RETIRED) != null || root.getTag(TAG_HOST) != null) return false;
        if (Floating.ownedByOther(root)) return false;
        root.setTag(TAG_STOOD, null);
        L.d("keyboard view takes the glass back");
        wake(root);
        return true;
    }

    /**
     * The InputView's pass: if its window root was taken for a popup (cold start in floating mode,
     * keys hooked before the InputView was known), retire it and adopt the sibling layer now.
     */
    static void reconcile(View main) {
        View decor = main.getRootView();
        if (decor == main || decor.getTag(Glass.TAG_DONE) == null || decor.getTag(Glass.TAG_POPUP_ROOT) == null
                || decor.getTag(TAG_RETIRED) != null) return;
        retire(decor);
        View k = keyOutside(decor, main, 0);
        if (k != null) Glass.key(k);
    }

    private static View keyOutside(View v, View main, int depth) {
        if (v == main || depth > 30) return null;
        if (v.getClass().getName().endsWith("SoftKeyView")) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View k = keyOutside(g.getChildAt(i), main, depth + 1); if (k != null) return k; }
        }
        return null;
    }

    /** Drops this root's body glass and slab (never the window blur: the owner sets that). */
    private static void clear(View root) {
        root.setTag(Glass.TAG_SIG + 1, null);
        Glass.styled.remove(root);
        SlabClip.off(root);
        if (HonorGlass.available()) {
            HonorGlass.clear(root);
            HonorGlass.clear(GlassBody.bodyHost(root));
        } else if (root.getBackground() instanceof GlassBody.BodyDrawable) {
            ((GlassBody.BodyDrawable) root.getBackground()).resetBlur();
            root.setBackground(null);
        }
    }

    /** A full glass pass on {@code v} now. */
    private static void wake(View v) {
        if (v == null || !v.isAttachedToWindow()) return;
        Glass.styled.remove(v);
        v.setTag(Glass.TAG_SIG + 1, null);
        Object rs = v.getTag(Glass.TAG_SIG);
        if (rs instanceof Runnable) {
            v.removeCallbacks((Runnable) rs);
            v.post((Runnable) rs);
        }
    }

    private static View mainIn(View windowRoot) {
        for (WeakReference<View> w : Glass.roots) {
            View r = w.get();
            if (r != null && r.getTag(TAG_HOST) == null && r.getRootView() == windowRoot
                    && r.getClass().getName().endsWith(".InputView")) return r;
        }
        return null;
    }

    private static boolean contains(View group, View v) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) if (x == group) return true;
        return false;
    }
}
