package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Display;
import android.view.View;
import android.view.inputmethod.InputBinding;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Universal look, real refraction (off unless the user turns it on): a picture of what the app shows under the keyboard,
 * kept fresh while the keyboard is open. {@link LiveServer} takes it at half size or less and softens it as much as Frost asks
 * for, {@link LiveTaker} fetches it, and the glass reads it through {@link LensPaint}.
 *
 * While the app moves there is a new picture for every one the screen shows ({@link Pace}). While it stands still this costs a
 * thumbnail eight times a second. The pictures live in graphics memory and are gone when the keyboard closes.
 */
final class LiveScene {
    private LiveScene() {}

    private static final int LOOK_MS = 120;                  // still: how often to see whether something moved
    private static final int MOVING_LOOK_MS = 60;            // moving: whether it still does
    private static final int MOVE_MS = 220;                  // moving: until nothing changed for this long
    private static final int ANYWAY_MS = 1500;               // a thumbnail can miss something small
    private static final int KEEP = 3;                       // a late frame may still draw with the last ones
    private static final int QUICK_MS = 25;                  // a phone that needs longer for one picture never fetches two at a time

    /** What to take a picture of. */
    static final class Place {
        final Rect crop = new Rect();                        // on the screen
        int display, app;                                    // app: its uid. Only its own windows, never the keyboard's
        boolean own;                                         // our settings page, see OwnPage
        android.os.PowerManager power;
        float scale, sigma;                                  // sigma in the picture's px

        /** Its picture can be shown there too: it knows where on the screen it belongs. */
        boolean fits(Place p) { return p != null && p.app == app && p.display == display && p.own == own; }
    }

    // ---- UI thread
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static final Set<Drawable> glass = Collections.newSetFromMap(new WeakHashMap<>());
    private static final ArrayDeque<LiveTaker.Picture> old = new ArrayDeque<>();
    private static final Rect crop = new Rect();
    private static LiveTaker.Picture shown;
    private static WeakReference<View> watched, open;

    static boolean on() { return shown != null; }

    static LiveTaker.Picture picture() { return shown; }

    private static int serial;                               // of the picture shown
    private static boolean still;

    /** Nothing moves behind the glass: a piece of it can be drawn once and kept ({@link StillGlass}). While something does, that would be work for nothing. */
    static boolean still() { return shown == null || still; }

    /** Another number for every picture, 0 = none. */
    static int serial() { return shown == null ? 0 : serial; }

    private static void redraw() { for (Drawable d : glass) d.invalidateSelf(); }

    private static boolean wanted(Context c) {
        return Prefs.b(c, Prefs.LIVE) && !HonorGlass.available() && Universal.shaders() && LiveLink.ready(c);
    }

    /** A drawable that wants to be drawn again whenever the picture changes. Also before there is one: the helper may start after the keys are drawn. */
    static void join(Drawable d) { glass.add(d); }

    /** Before every frame of the open keyboard. */
    static void watch(View root) {
        Context c = root.getContext();
        if (open == null || open.get() != root) open = new WeakReference<>(root);
        if (!wanted(c)) { if (place != null) stop(); return; }
        InputMethodService ims = GlassWindow.ims(c);
        InputBinding app = ims != null ? ims.getCurrentInputBinding() : null;
        Rect slab = TiltRim.slabOnScreen();
        Display d = root.getDisplay();
        boolean own = app != null && app.getUid() == Process.myUid();
        if (app == null || own && !OwnPage.showing() || d == null || slab.isEmpty()) { if (place != null) stop(); return; }
        Rect screen = ScreenBounds.of(c);
        float sigma = Math.max(1f, GlassTune.blurPx(c) / 2f);              // Android's blur of radius r is about a gaussian of r / 2
        int around = Math.round(2 * sigma);                                // the blur at the slab's edge needs what lies beside it
        if (Floating.active()) around += Math.round(40 * root.getResources().getDisplayMetrics().density);   // dragged: it is ahead of its picture
        crop.set(slab.left - around, slab.top - around, slab.right + around, Floating.active() ? slab.bottom + around : screen.bottom);
        if (!crop.intersect(screen)) return;
        Place p = place;
        float scale = Math.max(0.125f, Math.min(0.5f, 2.5f / sigma));
        if (p != null && p.crop.equals(crop) && p.app == app.getUid() && p.display == d.getDisplayId() && p.sigma == sigma * scale) return;
        Place n = new Place();
        n.crop.set(crop);
        n.power = c.getSystemService(android.os.PowerManager.class);
        n.app = app.getUid();
        n.own = own;
        n.display = d.getDisplayId();
        n.scale = scale;
        n.sigma = sigma * scale;
        if (p != null && !p.fits(n)) hide();                               // another app: its picture must not show the last one
        place = n;
        failed = 0;
        if (p == null) root.getRootView().invalidate();
        if (watched == null || watched.get() != root) {
            watched = new WeakReference<>(root);
            WindowWatch.add(root.getViewTreeObserver(), root, v -> { if (v != View.VISIBLE) stop(); });
        }
        move();
        worker().removeCallbacks(REST);
        if (!n.fits(p)) lookNow();                                         // just moved: the next look is soon enough
    }

    /** The helper has just come up. A keyboard that stands still draws no frame, so nothing else would notice. */
    static void wake() {
        ui.post(() -> {
            View root = open != null ? open.get() : null;
            if (root != null && root.isShown()) root.invalidate();
        });
    }

    static void stop() {
        if (place == null) return;
        place = null;
        rest();
        hide();
        if (pictures > 0) L.d("live: " + pictures + " pictures" + (byHelper == pictures ? "" : " (" + (pictures - byHelper) + " softened here)") + ", "
                + (movingMs > 0 ? movingPictures * 1000L / movingMs + " a second while it moved (" + movingMs + " ms)" : "nothing moved")
                + "; one takes " + busy / pictures + " ms, slowest " + slowest + (Pace.every() > 1 ? "; every " + Pace.every() + ". frame" : ""));
        pictures = byHelper = movingPictures = slowest = 0;
        busy = movingMs = 0;
        worker().postDelayed(REST, 4000);
    }

    // ---- UI thread: the pictures
    private static final Pace pace = new Pace();
    private static LiveTaker[] takers;
    private static boolean moving, ticking;                  // a picture for every frame
    private static int asked, latest;                        // numbers of the requests: the last one, the one shown
    private static int failed;                               // in a row
    private static long movingSince;
    private static int pictures, byHelper, movingPictures, slowest;   // of this opening, for the log
    private static long busy, movingMs;
    private static float usual;                              // ms for one picture
    private static boolean solid;                            // the app fills all that lies under the glass
    private static int inRow;                                // pictures since there last was none

    private static void move() {
        if (!moving) movingSince = SystemClock.uptimeMillis();
        moving = true;
        pace.start();
        if (ticking) return;
        ticking = true;
        Choreographer.getInstance().postFrameCallback(TICK);
    }

    private static void rest() {
        if (moving) movingMs += SystemClock.uptimeMillis() - movingSince;
        moving = false;
        pace.stop();
    }

    private static final Choreographer.FrameCallback TICK = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            Place p = place;
            if (p == null || !moving) { ticking = false; return; }
            Choreographer.getInstance().postFrameCallback(this);
            if (pace.due()) take(p);
        }
    };

    private static void take(Place p) {
        if (takers == null) takers = new LiveTaker[]{new LiveTaker("liquid-live-1"), new LiveTaker("liquid-live-2")};
        boolean two = !p.own && usual <= QUICK_MS;           // our own page is read through the UI thread: one at a time
        LiveTaker t = !takers[0].busy() ? takers[0] : takers[1];
        if (t.busy() || !two && takers[0].busy() != takers[1].busy()) return;   // the phone is slower than its screen: with the next frame then
        int n = ++asked;
        t.take(p, m -> arrived(m, p, n));
    }

    private static void arrived(LiveTaker.Picture m, Place of, int n) {
        if (m == null) {                                     // see LOOK: it tries again after a while
            if (place == of && ++failed >= 3) lost(of);
            return;
        }
        failed = 0;
        if (!of.fits(place) || n < latest) { m.close(); return; }   // closed, another app, or overtaken
        latest = n;
        pictures++;
        if (m.byHelper) byHelper++;
        if (moving) movingPictures++;
        busy += m.took;
        slowest = Math.max(slowest, m.took);
        usual += (m.took - usual) / 4f;
        if (shown != null) old.add(shown);
        shown = m;
        still = !moving;
        serial = serial % 1_000_000 + 1;
        redraw();
        while (old.size() > KEEP) old.poll().close();
        inRow++;
        cover();
    }

    /** The picture is on the screen and nothing shows through it: Android needn't blur what lies under it. */
    private static void cover() { FrostWindow.cover(shown != null && solid && inRow > KEEP); }

    /** What the worker saw. */
    private static void seen(Place p, boolean moves, boolean full) {
        if (place != p) return;
        solid = full;
        cover();
        if (moves) { move(); return; }
        if (!moving) { take(p); return; }                    // ANYWAY_MS
        rest();
        if (shown == null || still) return;
        still = true;                                        // the app has come to rest under this picture: draw the glass once more, to keep
        redraw();
    }

    /** Nothing to see there any more: plain glass. */
    private static void lost(Place p) {
        if (place != p) return;
        rest();
        hide();
    }

    private static void hide() {
        if (shown == null) return;
        old.add(shown);
        shown = null;
        inRow = 0;
        cover();
        redraw();
        ui.postDelayed(() -> { while (shown == null && !old.isEmpty()) old.poll().close(); }, 300);
    }

    // ---- worker thread: does anything move?
    private static volatile Place place;                     // null: the keyboard is closed
    private static Handler worker;
    private static Place looked;
    private static long movedAt, toldAt, print;
    private static boolean told, toldFull;
    private static int empty;

    private static synchronized Handler worker() {
        if (worker == null) {
            HandlerThread t = new HandlerThread("liquid-live", Process.THREAD_PRIORITY_DISPLAY);
            t.start();
            worker = new Handler(t.getLooper());
        }
        return worker;
    }

    private static void lookNow() {
        Handler w = worker();
        w.removeCallbacks(LOOK);
        w.post(LOOK);
    }

    private static final Runnable REST = () -> {
        if (place != null) return;
        looked = null;
        LiveLink.rest();
        ui.post(() -> { if (place == null && takers != null) for (LiveTaker t : takers) t.rest(); });
    };

    private static final Runnable LOOK = new Runnable() {
        @Override public void run() {
            Place p = place;
            if (p == null) return;
            if (!p.power.isInteractive()) { again(1000); return; }           // screen off with the keyboard still open
            boolean saving = p.power.isPowerSaveMode();                      // plain glass while the phone saves power
            long l = saving ? 0 : p.own ? OwnPage.print(p) : LiveLink.print(p);
            long now = SystemClock.uptimeMillis();
            if (l == 0) {                                                    // or a protected window, or the helper is gone
                looked = null;
                ui.post(() -> lost(p));
                again(saving ? 2000 : Math.min(2000, 200 * ++empty));
                return;
            }
            empty = 0;
            boolean other = p != looked;
            if (other || l != print) { looked = p; print = l; movedAt = now; }
            boolean moves = now - movedAt <= MOVE_MS;
            boolean full = (l & LiveServer.SOLID) != 0;
            if (other || moves != told || full != toldFull || now - toldAt > ANYWAY_MS) {
                told = moves;
                toldFull = full;
                toldAt = now;
                ui.post(() -> seen(p, moves, full));
            }
            again(moves ? MOVING_LOOK_MS : LOOK_MS);
        }

        private void again(int ms) {
            worker.removeCallbacks(this);
            if (place != null) worker.postDelayed(this, ms);
        }
    };
}
