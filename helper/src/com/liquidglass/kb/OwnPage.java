package com.liquidglass.kb;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * What our settings page shows under the keyboard. Page and keyboard are one app, so {@link LiveServer}, which picks windows by
 * app, would see the keyboard in its own glass. The page's window can be read alone, and without any extra rights.
 */
final class OwnPage {
    private OwnPage() {}

    private static volatile WeakReference<Activity> page;
    private static final Handler ui = Handler.createAsync(Looper.getMainLooper());   // not held up by a drawing already planned

    static void open(Activity a) { page = new WeakReference<>(a); }

    static void closed(Activity a) {
        if (activity() == a) page = null;
    }

    private static Activity activity() {
        WeakReference<Activity> r = page;
        return r != null ? r.get() : null;
    }

    static boolean showing() { return activity() != null; }

    /** Not on the UI thread. */
    static Bitmap picture(LiveScene.Place p, float scale) {
        Activity a = activity();
        View decor = a != null ? a.getWindow().peekDecorView() : null;
        if (decor == null || decor.getWidth() == 0) return null;
        int[] at = new int[2];
        decor.getLocationOnScreen(at);
        Rect part = new Rect(p.crop);
        if (!part.intersect(at[0], at[1], at[0] + decor.getWidth(), at[1] + decor.getHeight())) return null;
        Bitmap copy = Bitmap.createBitmap(size(part.width(), scale), size(part.height(), scale), Bitmap.Config.ARGB_8888);
        Rect from = new Rect(part);
        from.offset(-at[0], -at[1]);
        CountDownLatch done = new CountDownLatch(1);
        int[] result = {PixelCopy.ERROR_UNKNOWN};
        try {
            PixelCopy.request(a.getWindow(), from, copy, r -> { result[0] = r; done.countDown(); }, ui);
            if (!done.await(300, TimeUnit.MILLISECONDS) || result[0] != PixelCopy.SUCCESS) return null;
        } catch (IllegalArgumentException e) {               // the page has no surface (yet, or any more)
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        if (part.equals(p.crop)) return copy;
        Bitmap whole = Bitmap.createBitmap(size(p.crop.width(), scale), size(p.crop.height(), scale), Bitmap.Config.ARGB_8888);
        new Canvas(whole).drawBitmap(copy, (part.left - p.crop.left) * scale, (part.top - p.crop.top) * scale, null);
        copy.recycle();
        return whole;
    }

    /** Changes when the page's picture does; 0 when there is none. */
    static long print(LiveScene.Place p) {
        Bitmap b = picture(p, 48f / p.crop.width());
        if (b == null) return 0;
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        b.recycle();
        return java.util.Arrays.hashCode(px) & ~LiveServer.SOLID | 1L << 40;
    }

    private static int size(int px, float scale) { return Math.max(1, Math.round(px * scale)); }
}
