package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import java.util.ArrayList;

/** The keyboard's line to {@link LiveServer}: starts it through Shizuku when real refraction is on, and asks it for pictures. */
final class LiveLink {
    private LiveLink() {}

    private static final int RETRY_MS = 10000;
    private static volatile IBinder server;
    private static volatile Shizuku shizuku;
    private static volatile long triedAt;
    private static volatile Runnable changed;                // the open settings page wants to know

    /** Shizuku has announced itself. */
    static void shizuku(Context c, IBinder b) {
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        Shizuku z = shizuku;
        if (z == null || !z.is(b)) shizuku = new Shizuku(b, new Shizuku.Events() {
            @Override public void answered(boolean yes) { if (yes) connect(app, false); tell(); }
            @Override public void connected(IBinder s) { server = s; L.d("live: helper up"); LiveScene.wake(); tell(); }
            @Override public void died() { server = null; L.d("live: helper ended"); tell(); }
        });
        triedAt = 0;
        if (Prefs.b(app, Prefs.LIVE)) connect(app, false);
    }

    /** Turned on or off in the settings. Only here may Shizuku's own question come up. */
    static void turn(Context c, boolean on) {
        Context app = c.getApplicationContext();
        if (on) { connect(app, true); return; }
        IBinder was = server;
        Shizuku z = shizuku;
        server = null;
        if (was != null && z != null) run(() -> z.stop(app));
    }

    private static void connect(Context c, boolean mayAsk) {
        Shizuku z = shizuku;
        triedAt = SystemClock.uptimeMillis();
        if (z == null || !z.alive() || alive()) return;
        run(() -> {
            z.attach(c);
            boolean may = z.allowed();
            L.d("live: Shizuku " + (may ? "allows it" : mayAsk ? "asks the user" : "does not allow it yet"));
            if (may) z.start(c);
            else if (mayAsk) z.ask();
        });
    }

    private interface Job { void run() throws Exception; }

    private static void run(Job j) {
        new Thread(() -> {
            try { j.run(); } catch (Exception e) { L.e("live: shizuku", e); }
            tell();
        }, "liquid-shizuku").start();
    }

    private static boolean alive() {
        IBinder s = server;
        return s != null && s.isBinderAlive();
    }

    static boolean ready(Context c) {
        if (alive()) return true;
        if (shizuku != null && SystemClock.uptimeMillis() - triedAt > RETRY_MS) connect(c.getApplicationContext(), false);
        return false;
    }

    /** One line for the settings page. */
    static String state(Context c) {
        Shizuku z = shizuku;
        if (z == null || !z.alive()) return "Shizuku isn't running. Install and start it, then come back";
        if (!Prefs.b(c, Prefs.LIVE)) return "Shizuku is running";
        return alive() ? "Working" : "Shizuku hasn't allowed it yet. Tap here to be asked again";
    }

    static void listen(Runnable r) { changed = r; }

    private static void tell() {
        Runnable r = changed;
        if (r != null) new Handler(Looper.getMainLooper()).post(r);
    }

    /** A picture from the helper. {@code loan}: the number it is given back under, 0 = it still has to be softened here. */
    static final class Shot {
        final Bitmap bitmap;
        final int loan;

        Shot(Bitmap bitmap, int loan) {
            this.bitmap = bitmap;
            this.loan = loan;
        }
    }

    private static final ArrayList<Integer> done = new ArrayList<>();

    /** Nothing draws with this picture any more: the helper hears of it with the next request. */
    static void back(int loan) {
        synchronized (done) { done.add(loan); }
    }

    private static int[] takeDone() {
        synchronized (done) {
            int[] n = new int[done.size()];
            for (int i = 0; i < n.length; i++) n[i] = done.get(i);
            done.clear();
            return n;
        }
    }

    /** What the app shows there; null when there is nothing to show or the window is protected. */
    static Shot picture(LiveScene.Place p) {
        Parcel r = ask(LiveServer.PICTURE, p, p.scale);
        if (r == null) return null;
        try {
            int loan = r.readInt();
            HardwareBuffer b = HardwareBuffer.CREATOR.createFromParcel(r);
            Bitmap m = Bitmap.wrapHardwareBuffer(b, ColorSpace.get(r.readInt() != 0 ? ColorSpace.Named.DISPLAY_P3 : ColorSpace.Named.SRGB));
            b.close();
            if (m != null) return new Shot(m, loan);
            if (loan != 0) back(loan);
            return null;
        } finally {
            r.recycle();
        }
    }

    /** A number that changes when the app's picture does (see {@link LiveServer#SOLID}); 0 when there is none. */
    static long print(LiveScene.Place p) {
        Parcel r = ask(LiveServer.PRINT, p, 48f / p.crop.width());
        if (r == null) return 0;
        try { return r.readLong(); } finally { r.recycle(); }
    }

    /** The keyboard is closed: the helper can let its pictures go. */
    static void rest() {
        IBinder s = server;
        takeDone();
        if (s == null) return;
        Parcel in = Parcel.obtain();
        try { s.transact(LiveServer.REST, in, null, IBinder.FLAG_ONEWAY); } catch (RemoteException ignored) {}
        finally { in.recycle(); }
    }

    static volatile int said = -3;                           // the helper's last answer, for the log

    private static Parcel ask(int what, LiveScene.Place p, float scale) {
        IBinder s = server;
        if (s == null) return null;
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        boolean good = false;
        try {
            Rect r = p.crop;
            in.writeInt(p.display);
            in.writeInt(p.app);
            in.writeInt(r.left);
            in.writeInt(r.top);
            in.writeInt(r.right);
            in.writeInt(r.bottom);
            in.writeFloat(scale);
            if (what == LiveServer.PICTURE) {
                in.writeFloat(p.sigma);
                in.writeIntArray(takeDone());
            }
            int answer = s.transact(what, in, out, 0) && out.dataSize() >= 4 ? out.readInt() : -2;
            said = answer;
            good = answer == LiveServer.OK;
        } catch (RemoteException e) {
            if (server == s) server = null;
            L.d("live: the helper is gone");
        } finally {
            in.recycle();
            if (!good) out.recycle();
        }
        return good ? out : null;
    }
}
