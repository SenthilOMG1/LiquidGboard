package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import android.view.inputmethod.InputBinding;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Universal look, real refraction (off unless the user turns it on): a picture of what the app shows under the keyboard,
 * kept fresh while the keyboard is open. {@link LiveServer} takes it at half size or less, {@link LiveBlur} softens it as much as
 * Frost asks for, and the glass reads it through {@link LensPaint}.
 *
 * While the app stands still this costs a thumbnail eight times a second; pictures are taken only when that has
 * changed. They live in graphics memory and are gone when the keyboard closes.
 */
final class LiveScene {
    private LiveScene() {}

    private static final int LOOK_MS = 120;                  // still: how often to see whether something moved
    private static final int MOVE_MS = 220;                  // moving: until nothing changed for this long
    private static final int ANYWAY_MS = 1500;               // a thumbnail can miss something small
    private static final int FRAME_MS = 16;

    static final class Picture {
        final BitmapShader shader;
        final float left, top, scaleX, scaleY;
        private final LiveBlur.Soft soft;

        Picture(LiveBlur.Soft soft, Place p) {
            this.soft = soft;
            shader = new BitmapShader(soft.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            left = p.crop.left;
            top = p.crop.top;
            scaleX = soft.bitmap.getWidth() / (float) p.crop.width();
            scaleY = soft.bitmap.getHeight() / (float) p.crop.height();
        }
    }

    /** What to take a picture of. */
    static final class Place {
        final Rect crop = new Rect();                        // on the screen
        int display, app;                                    // app: its uid. Only its own windows, never the keyboard's
        boolean own;                                         // our settings page, see OwnPage
        android.os.PowerManager power;
        float scale, sigma;                                  // sigma in the picture's px
    }

    // ---- UI thread
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static final Set<Drawable> glass = Collections.newSetFromMap(new WeakHashMap<>());
    private static final ArrayDeque<Picture> old = new ArrayDeque<>();
    private static final Rect crop = new Rect();
    private static Picture shown;
    private static WeakReference<View> watched, open;

    static boolean on() { return shown != null; }

    static Picture picture() { return shown; }

    private static int serial;                               // of the picture shown
    private static boolean still;

    /** Nothing moves behind the glass: a piece of it can be drawn once and kept ({@link StillGlass}). While something does, that would be work for nothing. */
    static boolean still() { return shown == null || still; }

    /** Another number for every picture, 0 = none. */
    static int serial() { return shown == null ? 0 : serial; }

    private static void redraw() { for (Drawable d : new ArrayList<>(glass)) d.invalidateSelf(); }

    /** The app has come to rest under the picture shown: draw the glass once more, to keep. */
    private static void settle(Place of) {
        if (place != of || shown == null || still) return;
        still = true;
        redraw();
    }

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
        if (p != null && p.app != n.app) hide();                           // another app: its picture must not show the last one
        place = n;
        if (p == null) root.getRootView().invalidate();
        if (watched == null || watched.get() != root) {
            watched = new WeakReference<>(root);
            WindowWatch.add(root.getViewTreeObserver(), root, v -> { if (v != View.VISIBLE) stop(); });
        }
        Handler w = worker();
        w.removeCallbacks(STEP);
        w.removeCallbacks(REST);
        w.post(STEP);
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
        hide();
        worker().post(() -> {
            if (pictures > 0) L.d("live: " + pictures + " pictures, " + looks + " looks in " + (SystemClock.uptimeMillis() - openedAt) + " ms; a picture takes "
                    + busy / pictures + " ms, slowest " + slowest);
            pictures = looks = 0;
            busy = slowest = 0;
        });
        worker().postDelayed(REST, 4000);
    }

    private static void hide() {
        if (shown == null) return;
        Picture p = shown;
        shown = null;
        old.add(p);
        redraw();
        ui.postDelayed(() -> { while (shown == null && !old.isEmpty()) free(old.poll()); }, 300);
    }

    private static void show(Picture p, Place of, boolean moving) {
        if (place != of) { free(p); return; }                              // closed or moved meanwhile
        if (shown != null) old.add(shown);
        shown = p;
        still = !moving;
        serial = serial % 1_000_000 + 1;
        redraw();
        while (old.size() > 2) free(old.poll());                           // a late frame may still draw with the last two
    }

    private static void free(Picture p) { worker().post(p.soft::close); }

    // ---- worker thread
    private static volatile Place place;                     // null: the keyboard is closed
    private static Handler worker;
    private static Place taken;
    private static long takenAt, lookedAt, movedAt, print;
    private static boolean moved;                            // the last picture was one of a movement
    private static LiveBlur blur;
    private static int empty;
    private static int pictures, looks;                      // of this opening, for the log
    private static long busy, slowest, openedAt;

    private static synchronized Handler worker() {
        if (worker == null) {
            HandlerThread t = new HandlerThread("liquid-live", Process.THREAD_PRIORITY_DISPLAY);
            t.start();
            worker = new Handler(t.getLooper());
        }
        return worker;
    }

    private static final Runnable REST = () -> {
        if (place != null || blur == null) return;
        blur.close();
        blur = null;
        taken = null;
    };

    private static final Runnable STEP = new Runnable() {
        @Override public void run() {
            Place p = place;
            if (p == null) return;
            if (!p.power.isInteractive()) { again(1000); return; }           // screen off with the keyboard still open
            if (p.power.isPowerSaveMode()) {                                 // plain glass while the phone saves power
                ui.post(() -> { if (place == p) hide(); });
                taken = null;
                again(2000);
                return;
            }
            long now = SystemClock.uptimeMillis();
            boolean fresh = p != taken || now - takenAt > ANYWAY_MS;
            if (!fresh && (now - movedAt > MOVE_MS || now - lookedAt > LOOK_MS / 2)) {
                lookedAt = now;
                looks++;
                long l = p.own ? OwnPage.print(p) : LiveLink.print(p);
                if (l != print) { print = l; movedAt = now; }
                else if (now - movedAt > MOVE_MS) {
                    if (moved) ui.post(() -> settle(p));
                    moved = false;
                    again(LOOK_MS);
                    return;
                }
            }
            Picture made = null;
            try { made = take(p); } catch (Throwable t) { L.e("live picture", t); }
            boolean dragged = taken != null && taken != p;   // the keyboard itself moved
            taken = p;
            takenAt = now;
            if (made == null) {                              // protected window, or the helper is gone: plain glass
                ui.post(() -> { if (place == p) hide(); });
                again(Math.min(2000, 200 * ++empty));
                return;
            }
            empty = 0;
            long took = SystemClock.uptimeMillis() - now;
            if (pictures++ == 0) openedAt = now;
            busy += took;
            slowest = Math.max(slowest, took);
            Picture m = made;
            boolean moving = moved = dragged || now - movedAt <= MOVE_MS;
            long pause = Math.max(FRAME_MS, took * 3 / 2);   // a slow graphics chip needs time for the typing too
            ui.post(() -> {                                  // the next one only when this one is on: a busy screen must not pile them up
                show(m, p, moving);
                again((int) Math.max(1, pause - (SystemClock.uptimeMillis() - now)));
            });
        }

        private void again(int ms) {
            worker.removeCallbacks(this);
            if (place != null) worker.postDelayed(this, ms);
        }
    };

    private static Picture take(Place p) throws java.io.IOException {
        Bitmap raw = p.own ? OwnPage.picture(p, p.scale) : LiveLink.picture(p);
        if (raw == null) return null;
        if (blur == null) blur = new LiveBlur();
        LiveBlur.Soft s = blur.run(raw, p.sigma);
        raw.recycle();
        return s != null ? new Picture(s, p) : null;
    }
}
