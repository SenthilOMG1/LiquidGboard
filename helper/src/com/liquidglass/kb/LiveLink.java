package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/** The keyboard's line to {@link LiveServer}. */
final class LiveLink {
    private LiveLink() {}

    private static volatile IBinder server;

    static void offer(IBinder s) { server = s; }

    static boolean ready(Context c) {
        IBinder s = server;
        return s != null && s.isBinderAlive();
    }

    /** What the app shows there; null when there is nothing to show or the window is protected. */
    static Bitmap picture(LiveScene.Place p) {
        Parcel r = ask(LiveServer.PICTURE, p, p.scale);
        if (r == null) return null;
        try {
            HardwareBuffer b = HardwareBuffer.CREATOR.createFromParcel(r);
            Bitmap m = Bitmap.wrapHardwareBuffer(b, ColorSpace.get(r.readInt() != 0 ? ColorSpace.Named.DISPLAY_P3 : ColorSpace.Named.SRGB));
            b.close();
            return m;
        } finally {
            r.recycle();
        }
    }

    /** A number that changes when the app's picture does; 0 when there is none. */
    static long print(LiveScene.Place p) {
        Parcel r = ask(LiveServer.PRINT, p, 48f / p.crop.width());
        if (r == null) return 0;
        try { return r.readLong(); } finally { r.recycle(); }
    }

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
            good = s.transact(what, in, out, 0) && out.dataSize() >= 4 && out.readInt() == LiveServer.OK;
        } catch (RemoteException e) {
            server = null;
            L.d("live: the helper is gone");
        } finally {
            in.recycle();
            if (!good) out.recycle();
        }
        return good ? out : null;
    }
}
