package com.liquidglass.kb;

import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * The selected emoji category glows: its own glass chip turns white-tinted with a bright white
 * rim (Kind.GLOW). The slider's lens sits behind the chips and their glass hid it, so the
 * selection barely showed. The previous chip goes back to plain key glass.
 *
 * Called on every slider check (before each frame, cheap): when the header pass re-glasses the
 * chips (settings changed) the chip gets a new background, and the glow is put back.
 */
final class SelectGlow {
    private SelectGlow() {}

    private static WeakReference<View> cur;
    private static WeakReference<Drawable> curBg;
    private static int logs;

    static void select(View sel) {
        if (sel == null) return;
        if (!HonorGlass.available()) { selectUniversal(sel); return; }
        if (!Prefs.b(sel.getContext(), Prefs.GLASS_ON)) { PulseHalo.off(); return; }
        try { PulseHalo.on(sel); } catch (Throwable t) { L.e("halo", t); }   // the breathing ring outside it
        View was = cur != null ? cur.get() : null;
        Drawable wasBg = curBg != null ? curBg.get() : null;
        if (was == sel && sel.getBackground() == wasBg) return;        // already glowing
        boolean dark = Glass.dark(sel.getContext());
        if (was != null && was != sel) restore(was, dark);
        RectF cap = cap(sel);
        if (cap == null) {                                               // not glassed yet: next frame
            return;
        }
        boolean ok = HonorGlass.apply(sel, HonorGlass.Kind.GLOW, cap, radius(sel, cap), dark, 0, 0, -1);
        if (!ok && logs < 4) { logs++; L.d("category glow failed on " + sel.getClass().getSimpleName()); }
        cur = new WeakReference<>(sel);
        curBg = new WeakReference<>(sel.getBackground());
    }

    /**
     * Other phones: the selected chip's own drawn glass turns white-tinted (Kind.GLOW's tint), the
     * previous one goes back to plain glass. Like the Honor path it follows the chip's drawable, not
     * just the view: a header re-glass gives the chip a new KeyDrawable and the glow is put back.
     */
    private static void selectUniversal(View sel) {
        View was = cur != null ? cur.get() : null;
        Drawable bg = sel.getBackground();
        if (!(bg instanceof GlassCaps.KeyDrawable)) return;                // not glassed yet: next frame
        if (was != null && was != sel && was.getBackground() instanceof GlassCaps.KeyDrawable) {
            ((GlassCaps.KeyDrawable) was.getBackground()).accent = 0;
            was.getBackground().invalidateSelf();
        }
        GlassCaps.KeyDrawable kd = (GlassCaps.KeyDrawable) bg;
        int tint = Glass.dark(sel.getContext()) ? 0x26ffffff : 0x33ffffff;
        cur = new WeakReference<>(sel);
        curBg = new WeakReference<>(bg);
        if (kd.accent == tint) return;
        kd.accent = tint;
        kd.invalidateSelf();
    }

    private static void restore(View v, boolean dark) {
        RectF cap = cap(v);
        if (cap != null) HonorGlass.apply(v, HonorGlass.Kind.KEY, cap, radius(v, cap), dark, 0, 0, -1);
    }

    private static RectF cap(View v) {
        Object o = v.getTag(GlassStyle.TAG_CAP);
        return o instanceof RectF ? (RectF) o : null;
    }

    private static float radius(View v, RectF cap) {
        Object r = v.getTag(GlassStyle.TAG_CAP_R);
        return r instanceof Float ? (Float) r : cap.height() / 2f;
    }
}
