package com.liquidglass.kb;

import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

/**
 * The emoji / GIF / sticker / emoticon tabs as MagicOS draws its bottom tabs: one glass capsule holding them
 * all, on the row's parent (glass renders behind a view's children). The selection is {@link TabLens}; it can
 * also be dragged along the row: it follows the finger, ticks over each tab and opens the one it is dropped on.
 * Everything is measured from the tabs, so any width, tab count or direction works.
 */
final class TabBar {
    private static final int TAG_BAR = 0x6c6b0087, TAG_WATCH = 0x6c6b0088, TAG_TOUCH = 0x6c6b0089;

    private final ViewGroup track;
    private boolean shown;
    private final RectF shape = new RectF(), drawn = new RectF();
    private String sig;
    private GlassCaps.KeyDrawable capsule;

    private TabBar(ViewGroup track) {
        this.track = track;
    }

    static void attach(ViewGroup track) {
        if (track.getTag(TAG_BAR) != null) return;
        TabBar bar = new TabBar(track);
        track.setTag(TAG_BAR, bar);
        FrameWatch.install(track, TAG_WATCH, "tab bar", bar::sync);
        bar.sync();
    }

    /** Before each frame, cheap when nothing moved. */
    private void sync() {
        View open = track.isShown() && track.getWidth() > 0 && Prefs.b(track.getContext(), Prefs.GLASS_ON) ? selected() : null;
        if (open == null || open.getWidth() == 0) {                  // hidden, glass off, or some other row
            if (shown) TabLens.gone(track);
            shown = false;
            return;
        }
        TabLens.follow(track, open, !shown);
        shown = true;
        for (int i = 0; i < track.getChildCount(); i++) {
            View tab = track.getChildAt(i);
            if (tab.getTag(TAG_TOUCH) != null) continue;
            tab.setTag(TAG_TOUCH, Boolean.TRUE);
            tab.setOnTouchListener(new Drag());
        }
        if (!(track.getParent() instanceof ViewGroup)) return;
        ViewGroup host = (ViewGroup) track.getParent();
        if (host.getTag(GlassStyle.TAG_CAP) != null || host == GlassBody.bodyRoot() || !measure(host)) return;
        boolean dark = Glass.dark(track.getContext());
        String now = Glass.generation + ":" + dark + ":" + host.getWidth() + "x" + host.getHeight();
        if (now.equals(sig) && shape.equals(drawn)) return;
        if (paint(host, dark)) {
            if (sig == null) L.d("tab capsule " + shape.toShortString() + " in " + host.getWidth() + "x" + host.getHeight()
                    + ", " + track.getChildCount() + " tabs");
            sig = now;
            drawn.set(shape);
        }
    }

    /** The visible tabs' box plus a small margin, in the parent's coordinates. */
    private boolean measure(ViewGroup host) {
        float left = Float.MAX_VALUE, right = 0f, top = Float.MAX_VALUE, bottom = 0f;
        for (int i = 0; i < track.getChildCount(); i++) {
            View tab = track.getChildAt(i);
            if (tab.getVisibility() != View.VISIBLE || tab.getWidth() == 0) continue;
            left = Math.min(left, tab.getLeft());
            right = Math.max(right, tab.getRight());
            top = Math.min(top, tab.getTop());
            bottom = Math.max(bottom, tab.getBottom());
        }
        if (right <= left) return false;
        float pad = 2 * track.getResources().getDisplayMetrics().density;
        shape.set(Math.max(0f, left), top, Math.min(track.getWidth(), right), bottom);   // tabs scrolled out don't count
        shape.offset(track.getLeft(), track.getTop());
        shape.inset(-pad, -pad);
        return shape.intersect(0f, 0f, host.getWidth(), host.getHeight());
    }

    private boolean paint(ViewGroup host, boolean dark) {
        if (HonorGlass.available()) return HonorGlass.apply(host, HonorGlass.Kind.KEY, shape, shape.height() / 2f, dark, 0, 0, -1);
        Drawable bg = host.getBackground();
        if (bg != null && bg != capsule) return false;               // Gboard's own fill: never replaced
        float dp = host.getResources().getDisplayMetrics().density;
        if (capsule == null || capsule.dark != dark || capsule.dp != dp) {
            capsule = GlassCaps.KeyDrawable.pill(host, dark, dp, shape);
            capsule.lens = true;                                     // glass behind a row, the row is no pill itself
        } else capsule.setPill(shape);
        if (bg != capsule) host.setBackground(capsule);
        return true;
    }

    private View nearest(float x) {
        View best = null;
        float gap = Float.MAX_VALUE;
        for (int i = 0; i < track.getChildCount(); i++) {
            View tab = track.getChildAt(i);
            float d = Math.abs(tab.getLeft() + tab.getWidth() / 2f - x);
            if (tab.getVisibility() == View.VISIBLE && d < gap) { gap = d; best = tab; }
        }
        return best;
    }

    /** The open tab's item: Gboard marks the tagged tab inside it. */
    private View selected() {
        for (int i = 0; i < track.getChildCount(); i++) {
            View item = track.getChildAt(i);
            if (!(item instanceof ViewGroup)) continue;
            ViewGroup g = (ViewGroup) item;
            for (int j = 0; j < g.getChildCount(); j++) {
                View t = g.getChildAt(j);
                Object tag = t.getTag();
                if (!(tag instanceof String) || !((String) tag).contains("scrollable-expression-tab")) continue;
                if (HonorGlass.available() && t.getBackground() != null) t.setBackground(null);
                if (t.isActivated() || t.isSelected()) return item;
            }
        }
        return null;
    }

    /** Taps stay Gboard's (the lens only joins in); a sideways drag takes the lens along. */
    private final class Drag implements View.OnTouchListener {
        private float x0, y0;
        private boolean taken;
        private View over;

        @Override public boolean onTouch(View tab, MotionEvent e) {
            if (!Prefs.b(tab.getContext(), Prefs.GLASS_ON)) return false;
            float x = tab.getLeft() + e.getX();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = e.getRawX();
                    y0 = e.getRawY();
                    taken = false;
                    over = tab;
                    // more tabs than fit: the drag scrolls the row, as in stock Gboard
                    if (still()) track.requestDisallowInterceptTouchEvent(true);
                    TabLens.press(tab);
                    tab.onTouchEvent(e);         // still Gboard's press; the open tab ignores it, but the release must reach us
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!taken) {
                        float dx = Math.abs(e.getRawX() - x0), dy = Math.abs(e.getRawY() - y0);
                        if (dx <= ViewConfiguration.get(tab.getContext()).getScaledTouchSlop() || dx < dy || !still()) {
                            tab.onTouchEvent(e);
                            return true;
                        }
                        taken = true;
                        MotionEvent stop = MotionEvent.obtain(e);     // the tab forgets its press: no click, no ripple left on
                        stop.setAction(MotionEvent.ACTION_CANCEL);
                        tab.onTouchEvent(stop);
                        stop.recycle();
                    }
                    View now = nearest(x);
                    if (now != over) {
                        over = now;
                        Haptics.land(tab.getContext());
                    }
                    TabLens.drag(x);
                    return true;
                case MotionEvent.ACTION_UP: {
                    boolean in = e.getX() >= 0 && e.getX() < tab.getWidth() && e.getY() >= 0 && e.getY() < tab.getHeight();
                    View pick = taken ? nearest(x) : in ? tab : null;
                    TabLens.drop(pick);
                    if (!taken) {                                    // a tap: Gboard's own click opens it
                        tab.onTouchEvent(e);
                        return true;
                    }
                    taken = false;
                    if (pick != null && pick != selected()) pick.performClick();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    TabLens.drop(null);
                    if (!taken) tab.onTouchEvent(e);
                    taken = false;
                    return true;
                default:
                    return taken;
            }
        }

        private boolean still() {
            return !track.canScrollHorizontally(1) && !track.canScrollHorizontally(-1);
        }
    }
}
