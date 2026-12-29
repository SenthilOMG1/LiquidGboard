package com.liquidglass.kb;

import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.os.Parcel;
import android.util.SparseArray;

/**
 * In the helper: softens the pictures and lends them to the keyboard. The keyboard used to soften them itself, on the one
 * thread that also draws its keys: a step of 2 ms waited up to 30 there, and the typing waited for it in turn.
 *
 * A picture stays as it is until the keyboard has given it back; then its memory is used for another one.
 */
final class LiveLoans {
    private static final int MOST = 8;                       // one shown, three that late frames may still use, two on their way, one in the making

    private final SparseArray<Image> lent = new SparseArray<>();
    private LiveBlur blur;
    private boolean broken;
    private int last = new java.util.Random().nextInt(1 << 30);   // the numbers of a helper that has died must not mean anything here

    /** Out: its number, buffer, wide colours. Number 0: not softened, the keyboard has to do that. */
    synchronized void lend(HardwareBuffer raw, boolean wide, float sigma, Parcel out) {
        Image soft = soften(raw, wide, sigma);
        HardwareBuffer b = soft != null ? soft.getHardwareBuffer() : null;
        if (b == null) {
            if (soft != null) soft.close();
            out.writeInt(0);
            raw.writeToParcel(out, 0);
            out.writeInt(wide ? 1 : 0);
            return;
        }
        lent.put(++last, soft);
        out.writeInt(last);
        b.writeToParcel(out, 0);
        out.writeInt(0);
        b.close();
    }

    /** Setting the graphics up takes a fifth of a second the first time: better before the first keyboard opens than while it does. */
    synchronized void warm() {
        Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.HARDWARE, false);
        HardwareBuffer raw = b.getHardwareBuffer();
        Image i = soften(raw, false, 2.5f);
        if (i != null) i.close();
        raw.close();
        b.recycle();
    }

    private Image soften(HardwareBuffer raw, boolean wide, float sigma) {
        if (broken || lent.size() >= MOST - 1) return null;
        Bitmap in = Bitmap.wrapHardwareBuffer(raw, ColorSpace.get(wide ? ColorSpace.Named.DISPLAY_P3 : ColorSpace.Named.SRGB));
        if (in == null) return null;
        try {
            if (blur == null) blur = new LiveBlur(MOST);
            return blur.run(in, sigma);
        } catch (Exception | LinkageError e) {
            broken = true;
            android.util.Log.w("LiquidGboard", "softening is left to the keyboard", e);
            return null;
        } finally {
            in.recycle();
        }
    }

    /** The keyboard draws with these no more. */
    synchronized void back(int[] numbers) {
        if (numbers == null) return;
        for (int n : numbers) {
            Image i = lent.get(n);
            if (i == null) continue;
            lent.remove(n);
            i.close();
        }
    }

    /** The keyboard is closed. */
    synchronized void rest() {
        for (int i = 0; i < lent.size(); i++) lent.valueAt(i).close();
        lent.clear();
        if (blur != null) blur.close();
        blur = null;
    }
}
