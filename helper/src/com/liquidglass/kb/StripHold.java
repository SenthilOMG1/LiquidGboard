package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;

/**
 * Universal look: the strips under Gboard's own view (Android's bar background, the frame of its buttons) keep their
 * glass. Android paints its own colour back over them whenever Gboard names a new one, on every change between letters
 * and symbols. Waiting for the next glass pass left that colour on screen for a few frames: the bar flickered.
 */
final class StripHold {
    private StripHold() {}

    private static final int TAG = 0x6c6b0096;               // on a strip: the glass it is meant to have
    private static final int MANY = 40;                      // losses in a second: something else insists, leave it alone for that second
    private static final ArrayList<WeakReference<View>> strips = new ArrayList<>();
    private static int lost;
    private static long since;

    static void keep(View strip, GlassBody.BodyDrawable glass) {
        if (strip.getTag(TAG) == null) strips.add(new WeakReference<>(strip));
        strip.setTag(TAG, glass);
    }

    static void forget(View strip) { strip.setTag(TAG, null); }

    /** Before every frame, so the wrong colour is never drawn. */
    static void hold(View root) {
        for (Iterator<WeakReference<View>> i = strips.iterator(); i.hasNext(); ) {
            View v = i.next().get();
            Object glass = v != null ? v.getTag(TAG) : null;
            if (glass == null) { i.remove(); continue; }
            if (v.getBackground() == glass || v.getWidth() == 0 || v.getRootView() != root.getRootView()) continue;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - since > 1000) { since = now; lost = 0; }
            if (++lost > MANY) return;
            Glass.trace("strip lost");
            GlassBody.BodyDrawable d = (GlassBody.BodyDrawable) glass;
            v.setBackground(d);
            d.setSlab(new Rect(0, 0, v.getWidth(), v.getHeight()));
        }
    }
}
