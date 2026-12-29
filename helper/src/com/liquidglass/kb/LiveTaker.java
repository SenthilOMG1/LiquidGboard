package com.liquidglass.kb;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Shader;
import android.media.Image;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

/**
 * A thread that fetches pictures for {@link LiveScene}. There are two of them: while one waits for its picture the other can ask for the
 * next, so that there is a new one for every picture a fast screen shows, also when fetching takes longer than that.
 */
final class LiveTaker {
    /** A softened picture of the app, and where on the screen it belongs. */
    static final class Picture {
        final BitmapShader shader;
        final float left, top, scaleX, scaleY;
        final int took;                                      // ms
        final boolean byHelper;
        private final Bitmap bitmap;
        private final Image image;                           // softened here, else null
        private final int loan;                              // softened by the helper: its number

        private final LiveScene.Place place;
        private int page;                                    // our own page: which of its frames

        /** Our own page has drawn nothing new since, and it is still about the same part of it. */
        boolean isLast(LiveScene.Place p) { return place == p && page == OwnPage.frames(); }

        private Picture(Bitmap bitmap, Image image, int loan, LiveScene.Place p, long since) {
            place = p;
            this.bitmap = bitmap;
            this.image = image;
            this.loan = loan;
            byHelper = loan != 0;
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            left = p.crop.left;
            top = p.crop.top;
            scaleX = bitmap.getWidth() / (float) p.crop.width();
            scaleY = bitmap.getHeight() / (float) p.crop.height();
            took = (int) (SystemClock.uptimeMillis() - since);
        }

        /** Nothing draws with it any more. */
        void close() {
            bitmap.recycle();
            if (image != null) image.close();
            if (loan != 0) LiveLink.back(loan);
        }
    }

    /** On the UI thread; null when there is nothing to show, the window is protected or the helper is gone. */
    interface Done { void done(Picture p); }

    // not held up by a drawing that is already planned: the picture still makes it into that one
    private static final Handler ui = Handler.createAsync(Looper.getMainLooper());

    private final Handler handler;
    private LiveBlur blur;                                   // when the helper leaves the softening to us
    private final LiveBlur own = new LiveBlur(16);           // for our own page; 5 are in use at most, the rest is room for what Android draws unasked
    private boolean busy;                                    // UI thread

    LiveTaker(String name) {
        HandlerThread t = new HandlerThread(name, Process.THREAD_PRIORITY_DISPLAY);
        t.start();
        handler = new Handler(t.getLooper());
    }

    boolean busy() { return busy; }

    void take(LiveScene.Place p, Done to) {
        busy = true;
        handler.post(() -> {
            Picture made = null;
            try { made = take(p); } catch (Throwable t) { L.e("live picture", t); }
            Picture m = made;
            ui.post(() -> {
                busy = false;
                to.done(m);
            });
        });
    }

    private Picture take(LiveScene.Place p) throws java.io.IOException {
        long since = SystemClock.uptimeMillis();
        LiveLink.Shot s = LiveLink.picture(p);
        if (s == null) return null;
        if (s.loan != 0) return new Picture(s.bitmap, null, s.loan, p, since);
        if (blur == null) blur = new LiveBlur(6);
        Image soft = blur.run(s.bitmap, p.sigma);
        s.bitmap.recycle();
        return picture(soft, p, since);
    }

    /** Of our settings page: as soon as the frame that is being made is done. {@code to} hears nothing when it is left out. */
    void takeOwn(LiveScene.Place p, boolean justDrawn, Done to) {
        busy = true;
        ui.postAtFrontOfQueue(() -> {
            long since = SystemClock.uptimeMillis();
            int page = OwnPage.frames();
            if (!OwnPage.draw(p, justDrawn, own)) { busy = false; return; }
            handler.post(() -> {
                Picture made = null;
                try { made = picture(own.finish(200), p, since); } catch (Throwable t) { L.e("live page", t); }
                Picture m = made;
                if (m != null) m.page = page;
                ui.post(() -> {
                    busy = false;
                    to.done(m);
                });
            });
        });
    }

    private static Picture picture(Image soft, LiveScene.Place p, long since) {
        Bitmap b = soft != null ? LiveBlur.bitmap(soft) : null;
        if (b != null) return new Picture(b, soft, 0, p, since);
        if (soft != null) soft.close();
        return null;
    }

    void rest() {
        handler.post(() -> {
            if (blur != null) blur.close();
            blur = null;
            own.close();
        });
    }
}
