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
    private static final int HOLD_MS = 400;                  // nothing to see for this long: only then plain glass
    private static final int RETRY_MS = 50;                  // after one that failed
    private static final int FADE_MS = 130;                  // from plain glass to a picture in it, and back
    private static final int UNSEEN_MS = 40;                 // a keyboard that has just opened is hardly on the screen yet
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

    static LiveTaker.Picture picture() { return shown; }

    private static int serial;                               // of the picture shown
    private static boolean still;

    /** Nothing moves behind the glass: a piece of it can be drawn once and kept ({@link StillGlass}). While something does, that would be work for nothing. */
    static boolean still() { return shown == null || still && !fading; }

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
        if (open == null || open.get() != root) open = new WeakReference<>(root);
        Place p = place, n = find(root, root.getContext(), p);
        if (n == null) { leave(); return; }
        if (n == p) return;
        if (p == null) root.getRootView().invalidate();
        if (watched == null || watched.get() != root) {
            watched = new WeakReference<>(root);
            WindowWatch.add(root.getViewTreeObserver(), root, v -> { if (v != View.VISIBLE) stop(); });
        }
        go(n);
    }

    /** What lies under the keyboard now: {@code p} while that is still right, null when there is nothing to show. */
    private static Place find(View root, Context c, Place p) {
        if (!wanted(c)) return null;
        InputMethodService ims = GlassWindow.ims(c);
        InputBinding app = ims != null ? ims.getCurrentInputBinding() : null;
        Rect slab = TiltRim.slabOnScreen();
        Display d = root.getDisplay();
        boolean own = app != null && app.getUid() == Process.myUid();
        if (app == null || own && !OwnPage.showing() || d == null || slab.isEmpty()) return null;
        Rect screen = ScreenBounds.of(c);
        float sigma = Math.max(1f, GlassTune.blurPx(c) / 2f);              // Android's blur of radius r is about a gaussian of r / 2
        int around = Math.round(2 * sigma);                                // the blur at the slab's edge needs what lies beside it
        if (Floating.active()) around += Math.round(40 * root.getResources().getDisplayMetrics().density);   // dragged: it is ahead of its picture
        crop.set(slab.left - around, slab.top - around, slab.right + around, Floating.active() ? slab.bottom + around : screen.bottom);
        if (!crop.intersect(screen)) return p;
        float scale = Math.max(0.125f, Math.min(0.5f, 2.5f / sigma));
        if (p != null && p.crop.equals(crop) && p.app == app.getUid() && p.display == d.getDisplayId() && p.sigma == sigma * scale) return p;
        Place n = new Place();
        n.crop.set(crop);
        n.power = c.getSystemService(android.os.PowerManager.class);
        n.app = app.getUid();
        n.own = own;
        n.display = d.getDisplayId();
        n.scale = scale;
        n.sigma = sigma * scale;
        return n;
    }

    /** Pictures of this from now on. What the glass shows stays until the first one is there, also when it is of another app: a gap would be a flash. */
    static void go(Place n) {
        Place p = place;
        long now = SystemClock.uptimeMillis();
        ui.removeCallbacks(GONE);
        if (!running) { running = true; openedAt = now; first = -1; pageFrom = OwnPage.frames(); saving = n.power.isPowerSaveMode(); }
        place = n;
        move();
        if (n.fits(p)) {                                                   // just moved
            if (n.own) take(n, false);                                     // else the next look is soon enough
            return;
        }
        solid = false;                                                     // that was said of what lay there before
        cover();
        arrivedAt = now;
        take(n, false);                                                    // not only with the next frame
        worker().removeCallbacks(REST);
        lookNow();
    }

    /** Nothing to take a picture of, maybe just for a moment: another text box, another page, or the keyboard is about to close. */
    static void leave() {
        if (place == null) return;
        place = null;
        rest();
        if (shown == null) return;
        holds++;
        still = true;
        redraw();
        ui.removeCallbacks(GONE);
        ui.postDelayed(GONE, HOLD_MS);
    }

    private static final Runnable GONE = LiveScene::gone;

    private static void gone() { if (place == null && shown != null) fade(false); }

    /**
     * A finger has come down on the app (that is all Android tells us, not where): it will probably scroll. At rest a look comes only
     * every {@link #LOOK_MS}: the glass stood still for the start of every scroll and then jumped.
     */
    static void touched() {
        if (place == null) return;
        touches++;
        if (!moving) move();
        worker().post(TOUCHED);
    }

    /** The helper has just come up. A keyboard that stands still draws no frame, so nothing else would notice. */
    static void wake() {
        ui.post(() -> {
            View root = open != null ? open.get() : null;
            if (root != null && root.isShown()) root.invalidate();
        });
    }

    /** The keyboard is closed. */
    static void stop() {
        if (!running) return;
        rest();
        tell();
        running = false;
        place = null;
        ui.removeCallbacks(GONE);
        drop();
        worker().postDelayed(REST, 4000);
    }

    /** One line in the log when the keyboard closes, and once a minute while it is open: an update or a crash leaves no time for it. */
    static void tell() {
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        if (moving) { movingMs += now - movingSince; movingSince = now; }
        if (pictures == 0) L.d("live: no picture" + (saving ? ", the phone saves power" : place == null ? ", nothing it can look at"
                : place.own ? " of our own page" : LiveLink.said == LiveServer.PROTECTED ? ", the app forbids it" : ", the helper found nothing (" + LiveLink.said + ")"));
        else L.d("live: " + pictures + " pictures" + (byHelper == pictures ? "" : " (" + (pictures - byHelper) + " softened here)") + ", "
                + (movingMs > 0 ? movingPictures * 1000L / movingMs + " a second while it moved (" + movingMs + " ms)" : "nothing moved")
                + "; first after " + first + " ms, one takes " + busy / pictures + ", slowest " + slowest
                + (Pace.every() > 1 ? "; every " + Pace.every() + ". frame" : "")
                + (OwnPage.frames() != pageFrom ? "; our own page drew " + (OwnPage.frames() - pageFrom) + " frames" : "")
                + "; held " + holds + "x, plain again " + losses + "x, " + touches + " touches, blur switched " + FrostWindow.switched() + "x");
        pictures = byHelper = movingPictures = slowest = holds = losses = touches = 0;
        pageFrom = OwnPage.frames();
        busy = movingMs = 0;
    }

    // ---- UI thread: the pictures
    private static final Pace pace = new Pace();
    private static LiveTaker[] takers;
    private static boolean moving, ticking;                  // a picture for every frame
    private static int asked, latest;                        // numbers of the requests: the last one, the one shown
    private static boolean running;                          // from the first request until the keyboard is closed
    private static long openedAt, arrivedAt, againAt;
    private static long movingSince;
    private static int pictures, byHelper, movingPictures, slowest;   // of this opening, for the log
    private static int first, holds, losses, touches, pageFrom;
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
            if (!p.own && pace.due() && SystemClock.uptimeMillis() >= againAt) take(p, false);
        }
    };

    /** Our settings page is drawing a frame. Right after it is the moment for a picture: the page has nothing left to draw then. */
    static void pageDraws() {
        Place p = place;
        if (p == null || !p.own) return;
        if (!moving) {
            move();
            worker().post(TOUCHED);
        }
        if (pace.due() && SystemClock.uptimeMillis() >= againAt) take(p, true);
    }

    /** {@code pageDrew}: our own page, in this very frame. */
    private static void take(Place p, boolean pageDrew) {
        if (saving || p.own && !pageDrew && shown != null && shown.isLast(p)) return;
        if (takers == null) takers = new LiveTaker[]{new LiveTaker("liquid-live-1"), new LiveTaker("liquid-live-2")};
        boolean two = usual <= QUICK_MS;
        LiveTaker t = !takers[0].busy() ? takers[0] : takers[1];
        if (t.busy() || !two && takers[0].busy() != takers[1].busy()) return;   // the phone is slower than its screen: with the next frame then
        int n = ++asked;
        LiveTaker.Done to = m -> arrived(m, p, n);
        if (p.own) t.takeOwn(p, pageDrew, to);
        else t.take(p, to);
    }

    private static void arrived(LiveTaker.Picture m, Place of, int n) {
        long now = SystemClock.uptimeMillis();
        if (m == null) {
            if (place != of) return;
            againAt = now + RETRY_MS;
            if (now - arrivedAt > HOLD_MS) lost(of);         // LOOK tries again after a while
            return;
        }
        if (saving || !of.fits(place) || n < latest) { m.close(); return; }   // closed, another app, or overtaken
        arrivedAt = now;
        latest = n;
        pictures++;
        if (m.byHelper) byHelper++;
        if (moving) movingPictures++;
        busy += m.took;
        slowest = Math.max(slowest, m.took);
        usual += (m.took - usual) / 4f;
        if (first < 0) first = (int) (now - openedAt);
        if (shown != null) old.add(shown);
        else strength = now - openedAt < UNSEEN_MS ? 1f : 0f;
        shown = m;
        if (strength < 1f || leaving) fade(true);
        still = !moving;
        serial = serial % 1_000_000 + 1;
        redraw();
        while (old.size() > KEEP) old.poll().close();
        inRow++;
        cover();
    }

    /** The picture is on the screen and nothing shows through it: Android needn't blur what lies under it. */
    private static void cover() { FrostWindow.cover(shown != null && solid && !leaving && strength == 1f && inRow > KEEP); }

    /** What the worker saw. */
    private static void seen(Place p, boolean moves, boolean full) {
        if (place != p) return;
        solid = full;
        cover();
        if (moves) { move(); return; }
        if (!moving) { take(p, false); return; }             // ANYWAY_MS
        rest();
        if (p.own) take(p, false);                           // its last frame, if there was no time for it
        if (shown == null || still) return;
        still = true;                                        // the app has come to rest under this picture: draw the glass once more, to keep
        redraw();
    }

    /** Nothing to see there any more: plain glass. */
    private static void lost(Place p) {
        if (place != p) return;
        rest();
        if (shown == null || leaving) return;
        losses++;
        fade(false);
    }

    private static void drop() {
        fading = leaving = false;
        strength = 0f;
        inRow = 0;
        if (shown == null) return;
        old.add(shown);
        shown = null;
        cover();
        redraw();
        ui.postDelayed(() -> { while (shown == null && !old.isEmpty()) old.poll().close(); }, 300);
    }

    // ---- UI thread: from plain glass to a picture in it, and back. At once it would be a flash
    private static float strength;
    private static boolean fading, leaving;                  // leaving: towards plain glass
    private static long fadeNs;

    /** 0: plain glass. 1: the app is bent in it. */
    static float strength() { return shown == null ? 0f : strength; }

    private static void fade(boolean in) {
        leaving = !in;
        cover();
        if (fading) return;
        fading = true;
        fadeNs = 0;
        Choreographer.getInstance().postFrameCallback(FADE);
    }

    private static final Choreographer.FrameCallback FADE = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!fading) return;
            float step = fadeNs == 0 ? 0f : (ns - fadeNs) / (FADE_MS * 1e6f);
            fadeNs = ns;
            strength = leaving ? Math.max(0f, strength - step) : Math.min(1f, strength + step);
            if (leaving && strength == 0f) { drop(); return; }
            fading = leaving || strength < 1f;
            if (fading) Choreographer.getInstance().postFrameCallback(this);
            else cover();
            redraw();
        }
    };

    // ---- worker thread: does anything move?
    private static volatile Place place;                     // null: the keyboard is closed
    private static volatile boolean saving;                  // the phone saves power: plain glass meanwhile
    private static Handler worker;
    private static Place looked;
    private static long movedAt, toldAt, goodAt, print;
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

    private static final Runnable TOUCHED = () -> {
        movedAt = SystemClock.uptimeMillis() + MOVE_MS;                      // a finger takes a moment before it moves
        LiveScene.LOOK.run();
    };

    private static final Runnable LOOK = new Runnable() {
        @Override public void run() {
            Place p = place;
            if (p == null) return;
            if (!p.power.isInteractive()) { again(1000); return; }           // screen off with the keyboard still open
            saving = p.power.isPowerSaveMode();
            long l = saving ? 0 : p.own ? OwnPage.print() : LiveLink.print(p);
            long now = SystemClock.uptimeMillis();
            if (l == 0) {                                                    // or a protected window, or the helper is gone
                if (!saving && now - goodAt <= HOLD_MS) { again(RETRY_MS); return; }
                looked = null;
                ui.post(() -> lost(p));
                again(saving ? 2000 : Math.min(2000, 200 * ++empty));
                return;
            }
            empty = 0;
            goodAt = now;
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
