package com.liquidglass.kb;

import java.lang.ref.WeakReference;

import android.graphics.RenderNode;

/**
 * What our settings page shows under the keyboard. Page and keyboard are one app, so {@link LiveServer}, which picks windows by
 * app, would see the keyboard in its own glass. They also share the one thread that draws: copying the page off the screen held
 * it up for 7 ms and more, a picture at 120 Hz has 8. So the page is drawn a second time, small, from its own list
 * ({@link PageRoot}): 2 ms, and only when it has changed.
 */
final class OwnPage {
    private OwnPage() {}

    private static volatile WeakReference<PageRoot> page;    // the one in front
    private static volatile int frames;                      // that pages have drawn
    private static volatile boolean covers;                  // the page lies under all of the last picture
    private static volatile boolean broken;

    static void open(PageRoot r) { page = new WeakReference<>(r); }

    static void closed(PageRoot r) {
        if (root() == r) page = null;
    }

    private static PageRoot root() {
        WeakReference<PageRoot> r = page;
        return r != null ? r.get() : null;
    }

    static boolean showing() { return !broken && root() != null; }

    /** Another number for everything the page has drawn. */
    static int frames() { return frames; }

    /** The page is about to draw a frame. */
    static void draws(PageRoot r) {
        if (root() != r) return;
        frames++;
        LiveScene.pageDraws();
    }

    /** Changes when the page's picture does; 0 when there is none. Any thread. */
    static long print() { return showing() ? (long) frames << 2 | 2 | (covers ? LiveServer.SOLID : 0) : 0; }

    /** UI thread, between two frames. False: not now, the page has something to draw first. {@code justDrawn}: see {@link PageRoot#list}. */
    static boolean draw(LiveScene.Place p, boolean justDrawn, LiveBlur into) {
        PageRoot r = root();
        RenderNode list = r != null ? r.list(justDrawn) : null;
        if (list == null) return false;
        int[] at = new int[2];
        r.getLocationOnScreen(at);
        covers = at[0] <= p.crop.left && at[1] <= p.crop.top && at[0] + r.getWidth() >= p.crop.right && at[1] + r.getHeight() >= p.crop.bottom;
        try {
            return into.begin(size(p.crop.width(), p.scale), size(p.crop.height(), p.scale), p.sigma, c -> {
                c.drawColor(r.colour);
                c.scale(p.scale, p.scale);
                c.translate(at[0] - p.crop.left, at[1] - p.crop.top);
                c.drawRenderNode(list);
            }, false);
        } catch (RuntimeException | LinkageError e) {
            broken = true;                                   // plain glass over our pages from now on
            L.e("live page", e);
            return false;
        }
    }

    private static int size(int px, float scale) { return Math.max(1, Math.round(px * scale)); }
}
