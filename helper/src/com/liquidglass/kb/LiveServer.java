package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Runs outside the keyboard with the rights of Android's shell, and only after the user has turned real refraction on
 * ({@link LiveLink} starts it). It answers one question, for the keyboard alone: what does this app show in this
 * rectangle of the screen? The answer is a picture in graphics memory. Nothing is stored, nothing is sent on, and a
 * window that forbids screenshots is never shown.
 */
public final class LiveServer extends Binder {
    /**
     * In: display, app uid, left, top, right, bottom, scale. PICTURE also: how soft, and the numbers of the pictures the keyboard is
     * done with. Out: state; PICTURE: see {@link LiveLoans#lend}; PRINT: a fingerprint. REST: the keyboard is closed.
     * (1 and 2 were those of keyboards up to 1.08.)
     */
    static final int PICTURE = 3, PRINT = 4, REST = 5;
    static final int NONE = 0, OK = 1, PROTECTED = 2;

    private static final int END = 16777115;

    private final int owner;
    private final LiveLoans loans = new LiveLoans();
    private Camera camera;

    /** Shizuku makes it this way. */
    public LiveServer(Context app) { this(app.getApplicationInfo().uid); }

    LiveServer(int owner) {
        this.owner = owner;
        new Thread(() -> {
            try {
                camera();
                loans.warm();
            } catch (Exception | LinkageError e) {
                android.util.Log.w("LiquidGboard", "not warmed up", e);
            }
        }, "warm").start();
    }

    @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws android.os.RemoteException {
        if (code == END) {                                   // Shizuku stops us this way
            int who = Binder.getCallingUid();
            if (who == 0 || who == 2000 || who == owner) System.exit(0);
            return true;
        }
        if (code != PICTURE && code != PRINT && code != REST) return super.onTransact(code, in, out, flags);
        if (Binder.getCallingUid() != owner) throw new SecurityException("not the keyboard");
        if (code == REST) { loans.rest(); return true; }
        int display = in.readInt(), uid = in.readInt();
        Rect crop = new Rect(in.readInt(), in.readInt(), in.readInt(), in.readInt());
        float scale = in.readFloat(), sigma = 0f;
        if (code == PICTURE) {
            sigma = in.readFloat();
            loans.back(in.createIntArray());
        }
        long id = Binder.clearCallingIdentity();
        try {
            Shot s = camera().take(display, uid, crop, scale);
            out.writeInt(s == null ? NONE : s.secure ? PROTECTED : OK);
            if (s == null) return true;
            if (!s.secure && code == PICTURE) loans.lend(s.buffer, s.wide, sigma, out);
            else if (!s.secure) out.writeLong(print(s));
            s.buffer.close();
        } catch (Exception e) {
            out.setDataPosition(0);
            out.setDataSize(0);
            out.writeInt(NONE);
            android.util.Log.w("LiquidGboard", "picture failed", e);
        } finally {
            Binder.restoreCallingIdentity(id);
        }
        return true;
    }

    /** Two pictures can be on their way at the same time, each on a thread of its own. */
    private synchronized Camera camera() throws Exception {
        if (camera == null) camera = new Camera();
        return camera;
    }

    /** Set in a fingerprint: the app fills the whole rectangle, nothing behind it shows through. */
    static final long SOLID = 1;

    /** Two pictures with the same number look the same. Never 0. */
    private static long print(Shot s) {
        Bitmap hard = Bitmap.wrapHardwareBuffer(s.buffer, ColorSpace.get(s.wide ? ColorSpace.Named.DISPLAY_P3 : ColorSpace.Named.SRGB));
        Bitmap soft = hard.copy(Bitmap.Config.ARGB_8888, false);
        hard.recycle();
        int[] px = new int[soft.getWidth() * soft.getHeight()];
        soft.getPixels(px, 0, soft.getWidth(), 0, 0, soft.getWidth(), soft.getHeight());
        soft.recycle();
        long h = 0xcbf29ce484222325L;
        int through = 0xff;
        for (int p : px) {
            h = (h ^ p & 0xfffefefeL) * 0x100000001b3L;
            through &= p >>> 24;
        }
        return h & ~SOLID | 2 | (through == 0xff ? SOLID : 0);
    }

    private static final class Shot {
        HardwareBuffer buffer;
        boolean secure, wide;
    }

    /** Android's own screenshot calls. Hidden ones, and they moved twice: SurfaceControl (12, 13), ScreenCapture (14 on), ScreenCaptureInternal (newest). */
    private static final class Camera {
        private Object windows;                      // IWindowManager, Android 14 on
        private Method display, listener;
        private Constructor<?> args;
        private Method token, old;                   // before
        private final Method crop, scale, uid, build;

        Camera() throws Exception {
            Class<?> a = null;
            if (Build.VERSION.SDK_INT >= 34) {
                Class<?> base;
                try { base = Class.forName("android.window.ScreenCaptureInternal"); }
                catch (ClassNotFoundException e) { base = Class.forName("android.window.ScreenCapture"); }
                IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "window");
                windows = Class.forName("android.view.IWindowManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
                a = Class.forName(base.getName() + "$CaptureArgs$Builder");
                display = windows.getClass().getMethod("captureDisplay", int.class, Class.forName(base.getName() + "$CaptureArgs"),
                        Class.forName(base.getName() + "$ScreenCaptureListener"));
                listener = base.getMethod("createSyncCaptureListener");
                args = a.getConstructor();
            } else {
                Class<?> sc = Class.forName("android.view.SurfaceControl");
                a = Class.forName("android.view.SurfaceControl$DisplayCaptureArgs$Builder");
                token = sc.getMethod("getInternalDisplayToken");
                old = sc.getMethod("captureDisplay", Class.forName("android.view.SurfaceControl$DisplayCaptureArgs"));
                args = a.getConstructor(IBinder.class);
            }
            crop = a.getMethod("setSourceCrop", Rect.class);
            scale = a.getMethod("setFrameScale", float.class);
            uid = a.getMethod("setUid", long.class);
            build = a.getMethod("build");
        }

        Shot take(int displayId, int app, Rect part, float size) throws Exception {
            Object b = token != null ? args.newInstance(token.invoke(null)) : args.newInstance();
            crop.invoke(b, part);
            scale.invoke(b, size);
            uid.invoke(b, (long) app);
            Object shot;
            if (windows != null) {
                Object wait = listener.invoke(null);
                display.invoke(windows, displayId, build.invoke(b), wait);
                Method get = wait.getClass().getMethod("getBuffer");
                get.setAccessible(true);
                shot = get.invoke(wait);
            } else {
                if (displayId != 0) return null;
                shot = old.invoke(null, build.invoke(b));
            }
            if (shot == null) return null;
            Shot s = new Shot();
            s.buffer = (HardwareBuffer) shot.getClass().getMethod("getHardwareBuffer").invoke(shot);
            s.secure = (Boolean) shot.getClass().getMethod("containsSecureLayers").invoke(shot);
            s.wide = ColorSpace.get(ColorSpace.Named.DISPLAY_P3).equals(shot.getClass().getMethod("getColorSpace").invoke(shot));
            return s.buffer == null ? null : s;
        }
    }
}
