package com.liquidglass.kb;

import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;

import java.util.ArrayList;

/**
 * The keyboard's content stops at the glass slab's rounded top corners. Scrolling rows (emoji
 * categories, toolbar) used to slide straight through the curve and stick out past the glass
 * over the app behind.
 *
 * Only what can really cross the curve is clipped to the slab's outline, each view by itself: a row
 * that scrolls, a picture or line that reaches the corner, a button whose glass is larger than the
 * curve allows. A whole strip is clipped only while one of its buttons is pressed and swells. The
 * outline is a rounded rect whose bottom runs past the screen when the keyboard is docked (the
 * display's own corners cut it there), so only the top corners round.
 *
 * The clip used to sit on the whole keyboard all the time. As soon as a key moved (its row opens, so
 * the glass can swell over its neighbours) the renderer cut every single piece of glass to that
 * outline again, in every frame: a third of all the drawing work while typing.
 */
final class SlabClip extends ViewOutlineProvider {
    private static final int TAG = 0x6c6b0060;       // on the keyboard root: its clips
    /** More of them than this up there is no layout we know: one clip round everything, like before. */
    private static final int MANY = 8;

    private final View host;
    private final Rect slab = new Rect();            // the slab in the host's coordinates
    private float radius;
    private boolean needed;                          // it crosses the curve by itself, not only while pressed
    private ViewOutlineProvider origProvider;
    private boolean origClip, on;

    private SlabClip(View host) { this.host = host; }

    /** Style pass, after the keys have their glass: what crosses the corners of {@code slab} (root coordinates) stops there. */
    static void update(ViewGroup root, Rect slab, float radius, boolean docked) {
        if (root == null) return;
        if (slab == null || slab.isEmpty()) { off(root); return; }
        ArrayList<View> want = new ArrayList<>(), cross = new ArrayList<>();
        strips(root, root, slab, radius, want);
        for (int i = 0; i < root.getChildCount(); i++) crossing(root, root.getChildAt(i), slab, radius, cross);
        for (View v : cross) if (!want.contains(v)) want.add(v);
        if (want.size() > MANY) { want.clear(); want.add(root); cross = want; }
        ArrayList<SlabClip> clips = clips(root);
        if (clips == null) {
            if (want.isEmpty()) return;
            root.setTag(TAG, clips = new ArrayList<>());
        }
        for (int i = clips.size() - 1; i >= 0; i--)
            if (!want.contains(clips.get(i).host)) clips.remove(i).drop();
        for (View v : want) {
            SlabClip clip = null;
            for (SlabClip c : clips) if (c.host == v) clip = c;
            if (clip == null) clips.add(clip = new SlabClip(v));
            Rect at = rectIn(root, v);
            clip.needed = cross.contains(v);
            clip.set(slab.left - at.left, slab.top - at.top, slab.right - at.left,
                    (docked ? slab.bottom + Math.round(radius) + 600 : slab.bottom) - at.top, radius);
        }
    }

    // ---- which views

    private static Rect rectIn(ViewGroup root, View v) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        root.offsetDescendantRectToMyCoords(v, r);
        return r;
    }

    /** Above the end of the curve, and not between the two corners. */
    private static boolean atCorner(Rect r, Rect slab, float radius) {
        return r.top < slab.top + radius && (r.left < slab.left + radius || r.right > slab.right - radius);
    }

    private static boolean gone(View v) {
        return v.getVisibility() == View.GONE || v.getWidth() == 0 || v.getHeight() == 0;
    }

    private static boolean scrolls(View v) {
        return v.isScrollContainer() || v.canScrollVertically(1) || v.canScrollVertically(-1)
                || v.canScrollHorizontally(1) || v.canScrollHorizontally(-1);
    }

    /** The rows at the corners that hold buttons, each as far down the tree as it goes without the rows of keys below it. */
    private static void strips(ViewGroup root, ViewGroup g, Rect slab, float radius, ArrayList<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (!(v instanceof ViewGroup) || gone(v) || scrolls(v) || !atCorner(rectIn(root, v), slab, radius)) continue;
            if (v.getHeight() <= slab.height() / 2) out.add(v);
            else strips(root, (ViewGroup) v, slab, radius, out);   // empty frames end here
        }
    }

    /**
     * What reaches over the curve while nothing is pressed, as deep in the tree as possible: a clip on a container of
     * buttons costs time for each of them. A list that scrolls is taken whole: any part of it can come up there.
     */
    private static void crossing(ViewGroup root, View v, Rect slab, float radius, ArrayList<View> out) {
        if (gone(v)) return;
        Rect r = rectIn(root, v);
        if (!atCorner(r, slab, radius)) return;
        boolean leaf = !(v instanceof ViewGroup), key = v.getClass().getName().endsWith("SoftKeyView");
        if (!scrolls(v) && (leaf || key) && v.getTag(GlassStyle.TAG_CAP) instanceof RectF) {
            RectF cap = (RectF) v.getTag(GlassStyle.TAG_CAP), c = new RectF(cap);
            c.offset(r.left, r.top);
            if (inside(c, GlassStyle.capRadius(v, cap, v.getResources().getDisplayMetrics().density), slab, radius)) return;
            out.add(v);
        } else if (leaf || scrolls(v) || v.getBackground() != null) out.add(v);
        else for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) crossing(root, ((ViewGroup) v).getChildAt(i), slab, radius, out);
    }

    /** A cap with corners of {@code cr} against the slab's two upper corners. */
    private static boolean inside(RectF c, float cr, Rect slab, float radius) {
        if (c.left < slab.left || c.right > slab.right || c.top < slab.top) return false;
        float side = Math.max(slab.left + radius - (c.left + cr), c.right - cr - (slab.right - radius));
        float up = slab.top + radius - (c.top + cr);
        return Math.hypot(Math.max(0f, side), Math.max(0f, up)) + cr <= radius;
    }

    // ---- a pressed button swells and follows the finger: its strip is clipped until it lies still

    private static final ArrayList<SlabClip> held = new ArrayList<>();

    static void hold(View root, View key) {
        ArrayList<SlabClip> clips = root == null ? null : clips(root);
        if (clips == null) return;
        for (SlabClip c : clips) {
            if (held.contains(c)) continue;
            for (ViewParent p = key.getParent(); p != null && p != root; p = p.getParent())
                if (p == c.host) { held.add(c); c.sync(); break; }
        }
    }

    static void release() {
        while (!held.isEmpty()) held.remove(held.size() - 1).sync();
    }

    // ---- the clip itself

    private void set(int left, int top, int right, int bottom, float r) {
        if (radius != r || slab.left != left || slab.top != top || slab.right != right || slab.bottom != bottom) {
            slab.set(left, top, right, bottom);
            radius = r;
            if (on) host.invalidateOutline();
        }
        sync();
    }

    private void sync() {
        boolean want = needed || held.contains(this);
        if (want == on) return;
        if (!want) { restore(); return; }
        if (host.getOutlineProvider() != ViewOutlineProvider.BACKGROUND && host.getClipToOutline()) return;   // Gboard's own clip: leave it
        origProvider = host.getOutlineProvider();
        origClip = host.getClipToOutline();
        on = true;
        String s = "corner clip: " + host.getClass().getSimpleName() + " " + host.getWidth() + "x" + host.getHeight() + (needed ? "" : " while pressed");
        if (GlassHeader.loggedFills.size() < 60 && GlassHeader.loggedFills.add(s)) L.d(s);
        host.setOutlineProvider(this);
        host.setClipToOutline(true);
    }

    /** This view is no strip any more. */
    private void drop() {
        needed = false;
        held.remove(this);
        restore();
    }

    private void restore() {
        if (!on) return;
        on = false;
        if (host.getOutlineProvider() != this) return;
        host.setClipToOutline(origClip);
        host.setOutlineProvider(origProvider);
    }

    @SuppressWarnings("unchecked")
    private static ArrayList<SlabClip> clips(View root) {
        Object t = root.getTag(TAG);
        return t instanceof ArrayList ? (ArrayList<SlabClip>) t : null;
    }

    /** Glass off / no slab: Gboard's own (unclipped) keyboard back. */
    static void off(View root) {
        ArrayList<SlabClip> clips = root == null ? null : clips(root);
        if (clips == null) return;
        for (SlabClip c : clips) c.drop();
        root.setTag(TAG, null);
    }

    @Override public void getOutline(View view, Outline outline) {
        outline.setRoundRect(slab, radius);
        outline.setAlpha(0f);   // a clip, not a shadow caster
    }
}
