package com.liquidglass.kb;

import android.graphics.RectF;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.ArrayList;
import java.util.WeakHashMap;

/**
 * Finger-tracked liquid press for keys.
 *
 * Fed from InputView.dispatchTouchEvent (via Haptics.touch) with the real finger position, so it
 * knows where on the key you pressed and where your finger is dragging:
 *  - down:  the cap swells like a lens and pops with a slight overshoot
 *  - move:  the glass leans and stretches toward the finger like a pulled droplet, rubber-banded
 *           (it resists more the further you pull) and volume-preserving (thinner across the pull)
 *  - up:    it lets go and wobbles back, underdamped, like liquid settling
 * Honor's environment light follows the fingertip on the key's glass material.
 *
 * Each key is a small spring system integrated on the Choreographer in 4 ms substeps, so it stays
 * stable at 120 Hz and through dropped frames. Only keys that are moving are ticked.
 */
final class Goo {
    private static final int TAG_GOO = 0x6c6b0020;   // state lives on the key view itself: no leak
    private static final ArrayList<Goo> active = new ArrayList<>();
    private static boolean ticking;
    private static long lastFrameNs;

    private final View key;
    // springs: press amount, finger offset (normalised to key size, -1..1-ish)
    private final Spring press = new Spring(), ox = new Spring(), oy = new Spring();
    private boolean down;
    private float lx, ly;          // finger in key coordinates
    private View root;
    // liquid bridge to a neighbour
    private final Spring bridge = new Spring();
    private View partner;
    private boolean connected, bridgeShown;
    private float downLx, downLy, maxMoved;   // a merge needs a real drag, not a tap
    private long shownAt, lastDetentAt;
    private int lastDetent;
    private int bdirX, bdirY;
    private static final ArrayList<java.lang.ref.WeakReference<View>> keys = new ArrayList<>();

    static void setKeys(ArrayList<View> ks) {
        keys.clear();
        for (View k : ks) keys.add(new java.lang.ref.WeakReference<>(k));
    }
    private boolean lit, lightBehind;   // the fingertip light is on / the finger has moved on since
    long downAt;
    private long lastTouchAt;
    private int gesture;

    private Goo(View key) {
        this.key = key;
    }

    static Goo of(View key) {
        Object o = key.getTag(TAG_GOO);
        if (o instanceof Goo) return (Goo) o;
        Goo g = new Goo(key);
        key.setTag(TAG_GOO, g);
        return g;
    }

    private static Goo peek(View key) {
        Object o = key.getTag(TAG_GOO);
        return o instanceof Goo ? (Goo) o : null;
    }

    /** Current press amount of a key's spring (0 when idle): the universal glass glows with it. */
    static float pressOf(View key) {
        Goo g = peek(key);
        return g == null ? 0f : Math.max(0f, Math.min(1.2f, g.press.value));
    }

    /**
     * Finger position (key coordinates) and press amount of a key's spring, for the universal
     * glass's finger light. False while the key is idle (nothing to draw).
     */
    static boolean finger(View key, float[] out) {
        Goo g = peek(key);
        if (g == null) return false;
        float p = Math.max(0f, Math.min(1.2f, g.press.value));
        if (p < 0.03f) return false;
        out[0] = g.lx;
        out[1] = g.ly;
        out[2] = p;
        return true;
    }

    /** The finger-tracked spring has driven this key at some point: it owns its scale + press glass. */
    static boolean owns(View key) {
        return peek(key) != null;
    }

    static boolean recentlyTouched(View key) {
        Goo g = peek(key);
        return g != null && android.os.SystemClock.uptimeMillis() - g.downAt < 2000;
    }

    // ------------------------------------------------------------------ input

    static void down(View root, View key, float rx, float ry) {
        Goo g = of(key);
        float[] p = local(root, key, rx, ry);
        g.downAt = g.lastTouchAt = android.os.SystemClock.uptimeMillis();
        g.gesture++;
        g.down = true;
        g.root = root;
        g.lx = p[0];
        g.ly = p[1];
        g.downLx = p[0];
        g.downLy = p[1];
        g.maxMoved = 0;
        g.press.target = 1f;
        // a little kick so the swell overshoots: the "pop"
        g.press.velocity += 5f;
        g.setOffsetTarget();
        unclip(key, root);
        SlabClip.hold(root, key);
        g.light(0);
        g.start();
    }

    static void move(View root, View key, float rx, float ry) {
        Goo g = peek(key);
        if (g == null || !g.down) return;
        float[] p = local(root, key, rx, ry);
        g.lx = p[0];
        g.ly = p[1];
        g.maxMoved = Math.max(g.maxMoved, (float) Math.hypot(p[0] - g.downLx, p[1] - g.downLy));
        g.setOffsetTarget();
        g.lastTouchAt = android.os.SystemClock.uptimeMillis();
        g.lightBehind = true;                                 // the next frame takes the light along
        g.start();
    }

    static void up(View key) {
        Goo g = peek(key);
        if (g == null || !g.down) return;
        g.down = false;
        g.press.target = 0f;
        g.ox.target = 0f;
        g.oy.target = 0f;
        g.light(1);
        g.start();
    }

    private void setOffsetTarget() {
        float w = Math.max(1, key.getWidth()), h = Math.max(1, key.getHeight());
        // finger relative to the key centre, in half-key units; rubber band beyond the edge
        float nx = (lx - w / 2f) / (w / 2f), ny = (ly - h / 2f) / (h / 2f);
        ox.target = band(nx);
        oy.target = band(ny);
    }

    private static float band(float v) {
        // ~linear near the centre, saturating smoothly: pulling harder gives less and less
        return v / (1f + Math.abs(v) * 0.6f);
    }

    private void light(final int event) {
        lit = false;
        if (bridgeShown) return; // the bridge render carries the light while connected
        if (!HonorGlass.available()) return;
        // right after this touch event, so Gboard commits the key (and plays its haptic) first
        int current = gesture;
        key.post(() -> { if (current == gesture) lightNow(event); });
    }

    private void lightNow(int event) {
        if (bridgeShown || !key.isAttachedToWindow()) return;
        if (!HonorGlass.available()) return;
        Object cap = key.getTag(GlassStyle.TAG_CAP);
        if (!(cap instanceof RectF)) return;
        RectF r = (RectF) cap;
        float radius = GlassStyle.capRadius(key, r, key.getResources().getDisplayMetrics().density);
        HonorGlass.apply(key, GlassStyle.kindOf(key), r, radius, Glass.dark(key.getContext()),
                Math.max(r.left, Math.min(r.right, lx)), Math.max(r.top, Math.min(r.bottom, ly)), event);
        lit = event != 1;
    }

    // ------------------------------------------------------------------ physics

    static void cancel(View root) {
        for (int i = resting.size() - 1; i >= 0; i--) {   // held keys parked out of the frame loop
            Goo goo = resting.get(i);
            if (goo.root != root) continue;
            resting.remove(i);
            WATCH.removeCallbacks(goo.watchdog);
            try { goo.reset(); } catch (Throwable t) { L.e("goo cancel", t); }
        }
        for (int i = active.size() - 1; i >= 0; i--) {
            Goo goo = active.get(i);
            if (goo.root != root) continue;
            active.remove(i);
            try { goo.reset(); } catch (Throwable t) { L.e("goo cancel", t); }
        }
        if (active.isEmpty() && ticking) {
            Choreographer.getInstance().removeFrameCallback(FRAME);
            ticking = false;
        }
        reclipIfIdle();
    }

    private void reset() {
        gesture++;
        down = connected = false;
        downAt = 0;
        press.target = ox.target = oy.target = bridge.target = 0f;
        press.reset();
        ox.reset();
        oy.reset();
        bridge.reset();
        restoreTransform(key);
        if (bridgeShown || hidden != null)
            restoreHidden(Glass.dark(key.getContext()), key.getResources().getDisplayMetrics().density);
        GlassStyle.reglass(key);
        Magnify.set(key, 0f, 0, 0);
        key.invalidate();
        bridgeShown = false;
        partner = null;
        root = null;
    }

    static void restoreTransform(View key) {
        key.setScaleX(1f);
        key.setScaleY(1f);
        key.setTranslationX(0f);
        key.setTranslationY(0f);
        key.setTranslationZ(0f);
    }

    private void start() {
        WATCH.removeCallbacks(watchdog);   // in the frame loop again: it runs the lost-input check itself
        resting.remove(this);
        Perf.hold(900);
        FullRate.ask(key);
        if (!active.contains(this)) active.add(this);
        if (!ticking) {
            ticking = true;
            lastFrameNs = 0;
            Choreographer.getInstance().postFrameCallback(FRAME);
        }
    }

    private static final Choreographer.FrameCallback FRAME = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            float dt = lastFrameNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastFrameNs) / 1e9f);
            lastFrameNs = ns;
            long now = android.os.SystemClock.uptimeMillis();
            for (int i = active.size() - 1; i >= 0; i--) {
                Goo g = active.get(i);
                try {
                    // watchdog: a lost UP/CANCEL must not keep a key pressed (and this loop alive)
                    if (g.down && now - g.lastTouchAt > 6000
                            && (!Haptics.isHeld(g.key) || now - g.downAt > 60000)) {
                        Haptics.expire(g.key);
                        up(g.key);
                    }
                    if (!g.step(dt)) active.remove(i);
                } catch (Throwable t) {
                    L.e("goo frame", t);
                    try { g.key.setScaleX(1f); g.key.setScaleY(1f); g.key.setTranslationX(0f); g.key.setTranslationY(0f); g.key.setTranslationZ(0f); } catch (Throwable ignored) {}
                    try {   // a fused merge must not leave the neighbour bare
                        if (g.bridgeShown) {
                            g.restoreHidden(Glass.dark(g.key.getContext()), g.key.getResources().getDisplayMetrics().density);
                            GlassStyle.reglass(g.key);
                        }
                        Magnify.set(g.key, 0f, 0, 0);
                        g.bridgeShown = false; g.connected = false; g.partner = null; g.bridge.target = 0f; g.bridge.reset();
                    } catch (Throwable ignored) {}
                    active.remove(i);
                }
            }
            if (active.isEmpty()) {
                ticking = false;
                reclipIfIdle();
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    /** @return false once everything has settled */
    private boolean step(float dt) {
        float amount = Prefs.i(key.getContext(), Prefs.JELLY) / 100f;
        // pressing: firm and quick with a small overshoot; letting go: softer, wobblier
        // (v0.38: release damping 0.32 -> 0.44 / 0.35 -> 0.5: one soft wobble instead of a
        // jelly that dips under its rest size and rings; the press keeps a ~10% pop)
        float kP = down ? 680f : 420f, zP = down ? 0.6f : 0.44f;
        float kO = down ? 520f : 320f, zO = down ? 0.72f : 0.5f;
        float rem = dt;
        while (rem > 0) {
            float h = Math.min(0.004f, rem);
            press.step(kP, zP, h);
            ox.step(kO, zO, h);
            oy.step(kO, zO, h);
            // the neck forms fast, but thins slowly when letting go: you see it stretch and snap
            if (bridge.target > 0) bridge.step(900f, 0.85f, h); else bridge.step(140f, 0.9f, h);
            rem -= h;
        }
        applyTransform(amount);
        if (lightBehind && lit && down) { lightBehind = false; lightNow(2); }
        try { updateBridge(amount); } catch (Throwable t) {
            L.e("bridge", t);
            try {
                if (bridgeShown) {
                    restoreHidden(Glass.dark(key.getContext()), key.getResources().getDisplayMetrics().density);
                    GlassStyle.reglass(key);
                }
            } catch (Throwable ignored) {}
            bridgeShown = false; connected = false; partner = null; bridge.target = 0f; bridge.reset();
        }
        if (down && resting()) {
            // held still (delete held down, a finger parked on a key): nothing moves, so no frames and no
            // redraws until the finger moves or lifts (move()/up() call start()). Only the lost-input
            // watchdog keeps running, once a second
            WATCH.removeCallbacks(watchdog);
            WATCH.postDelayed(watchdog, 1000);
            if (!resting.contains(this)) resting.add(this);
            return false;
        }
        boolean settled = !down && press.settled() && ox.settled() && oy.settled() && !bridgeShown && bridge.value < 0.02f;
        if (settled) {
            press.reset(); ox.reset(); oy.reset();
            key.setScaleX(1f); key.setScaleY(1f);
            key.setTranslationX(0f); key.setTranslationY(0f);
            key.setTranslationZ(0f);
            FullRate.done(key);
            if (!HonorGlass.available()) {
                Magnify.set(key, 0f, 0, 0);
                if (key.getBackground() instanceof GlassCaps.KeyDrawable) key.getBackground().invalidateSelf();
            }
            return false;
        }
        return true;
    }

    /**
     * A held key that has nothing left to animate. Not while any part of a merge is in play (the
     * partner's own spring moves the gap, detents follow it), and not in the first 300 ms (the drag
     * test waits 90 ms after down, and the press pop is still ringing).
     */
    private boolean resting() {
        return press.settled() && ox.settled() && oy.settled() && bridge.settled()
                && !connected && partner == null && !bridgeShown && bridge.value < 0.02f
                && android.os.SystemClock.uptimeMillis() - downAt > 300;
    }

    /** Held keys resting out of the frame loop (they come back through start()). */
    private static final ArrayList<Goo> resting = new ArrayList<>();

    private static final android.os.Handler WATCH = new android.os.Handler(android.os.Looper.getMainLooper());

    /** The frame loop's lost-UP check, for a key resting out of the loop. Not tied to the key's window. */
    private final Runnable watchdog = this::watch;

    private void watch() {
        if (!down || active.contains(this)) { resting.remove(this); return; }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastTouchAt > 6000 && (!Haptics.isHeld(key) || now - downAt > 60000)) {
            Haptics.expire(key);
            up(key);                            // starts the release spring through the frame loop
            return;
        }
        WATCH.postDelayed(watchdog, 1000);
    }

    // ------------------------------------------------------------------ liquid bridge

    private void updateBridge(float amount) {
        Object capO = key.getTag(GlassStyle.TAG_CAP);
        if (bridgeShown && (amount <= 0.01f || !(capO instanceof RectF) || root == null)) {
            // jelly turned off / key re-shaped mid-merge: drop the fused body, give the neighbour
            // its glass back (otherwise it stayed bare and this frame loop never settled)
            float dp0 = key.getResources().getDisplayMetrics().density;
            restoreHidden(Glass.dark(key.getContext()), dp0);
            bridgeShown = false; connected = false; partner = null;
            bridge.target = 0f; bridge.reset();
            if (capO instanceof RectF) GlassStyle.reglass(key);
            return;
        }
        if (root == null || amount <= 0.01f || !(HonorGlass.available() || Universal.shaders())) {
            if (connected) { connected = false; partner = null; bridge.target = 0f; }   // never leave the loop waiting on a neck
            return;
        }
        if (!(capO instanceof RectF)) return;
        RectF cap = (RectF) capO;
        float dp = key.getResources().getDisplayMetrics().density;

        if (down) {
            float mx = Math.abs(ox.value), my = Math.abs(oy.value);
            int dx = 0, dy = 0;
            if (Math.max(mx, my) > 0.22f) {
                if (mx >= my) dx = ox.value > 0 ? 1 : -1; else dy = oy.value > 0 ? 1 : -1;
            }
            // only a deliberate drag pulls a drop into its neighbour: finger travelled, held a moment
            boolean dragging = maxMoved > 10 * dp && android.os.SystemClock.uptimeMillis() - downAt > 90
                    && Math.max(mx, my) > 0.3f;
            if (!connected && dragging) {
                View n = (dx != 0 || dy != 0) ? neighbour(dx, dy) : null;
                if (n != null) {
                    float gap = gap(n, dx, dy) + swellReach(dx != 0), rest = restGap(n, dx, dy);
                    if (gap < rest * 0.35f) { // glass touched glass: they merge
                        partner = n; bdirX = dx; bdirY = dy; connected = true;
                        L.d("bridge connect gap=" + (int) gap);
                        bridge.target = 1f;
                        bridge.velocity += 4f;
                        lastDetent = 0;
                    }
                }
            } else if (partner != null) {
                float gap = gap(partner, bdirX, bdirY), rest = restGap(partner, bdirX, bdirY);
                if (gap > rest + 5 * dp) {
                    snap();
                } else {
                    // slider detents as the neck stretches thinner (and back): like held delete
                    float contact = rest * 0.35f, brk = rest + 5 * dp;
                    float t = Math.max(0f, Math.min(1f, (gap - contact) / Math.max(1f, brk - contact)));
                    int detent = (int) (t * 5f);
                    long now = android.os.SystemClock.uptimeMillis();
                    if (detent != lastDetent && now - lastDetentAt > 28) {
                        lastDetent = detent;
                        lastDetentAt = now;
                        Haptics.detent(key.getContext());   // other phones: Haptics maps it to a standard tick
                    }
                }
            }
        } else if (connected) {
            snap();
        }

        boolean want = partner != null && bridge.value > 0.02f;
        boolean honor = HonorGlass.available();
        want = want && drops(cap, dp);
        android.graphics.Path body = want && honor ? fusedOutline(cap, dp) : null;
        float radius = GlassStyle.capRadius(key, cap, dp);
        boolean dark = Glass.dark(key.getContext());
        if (honor ? body != null : want && touching(cap, radius)) {
            if (honor) {
                HonorGlass.applyShape(key, GlassStyle.kindOf(key), body, dark,
                        Math.max(cap.left, Math.min(cap.right, lx)), Math.max(cap.top, Math.min(cap.bottom, ly)), down ? 2 : 1);
            } else {
                universalShape(true);
            }
            if (!bridgeShown || hidden != partner) {
                // the neighbour is now part of our drop: hide its own glass so there's one body
                // (a quick re-merge into a different key first gives the previous one its glass back)
                if (hidden != null && hidden != partner) restoreHidden(dark, dp);
                if (honor) HonorGlass.clear(partner); else universalHide(partner, true);
                hidden = partner;
                shownAt = android.os.SystemClock.uptimeMillis();
                Haptics.connect(key.getContext()); // the drops join: a soft thud when you can see it (both paths draw the bridge)
                L.d("fused body visible");
            }
            bridgeShown = true;
        } else if (bridgeShown) {
            // the field split in two: the neck pinched off
            if (honor) HonorGlass.apply(key, GlassStyle.kindOf(key), cap, radius, dark, 0, 0, -1);
            else universalShape(false);
            restoreHidden(dark, dp);
            bridgeShown = false;
            if (connected) snap();
            pinch();
            partner = null;
        }
    }

    private View hidden;

    private void restoreHidden(boolean dark, float dp) {
        if (hidden == null) return;
        if (!HonorGlass.available()) { universalHide(hidden, false); hidden = null; return; }
        Object c = hidden.getTag(GlassStyle.TAG_CAP);
        if (c instanceof RectF) {
            RectF r = (RectF) c;
            HonorGlass.apply(hidden, GlassStyle.kindOf(hidden), r, GlassStyle.capRadius(hidden, r, dp), dark, 0, 0, -1);
        }
        hidden = null;
    }

    /** The last fused geometry (key coordinates): the universal path draws it with the cap shader. */
    private RectF lastN;
    private float lastK, lastRb;

    /** Universal path: the dragged key's drawn cap becomes the fused drop, or a lone cap again (null). */
    private void universalShape(boolean fused) {
        if (!(key.getBackground() instanceof GlassCaps.KeyDrawable)) return;
        GlassCaps.KeyDrawable kd = (GlassCaps.KeyDrawable) key.getBackground();
        if (fused && lastN != null) {
            RectF cap = kd.capRect();
            kd.merge(lastN, -cap.left, -cap.top, lastK, lastRb);
        } else {
            kd.merge(null, 0, 0, 0, 0);
        }
    }

    private static void universalHide(View v, boolean h) {
        if (v != null && v.getBackground() instanceof GlassCaps.KeyDrawable) ((GlassCaps.KeyDrawable) v.getBackground()).hide(h);
    }

    // ---- signed-distance fusion (same maths as Honor's HnFusionView: smooth-min of shape SDFs)

    private static float sdRoundRect(float px, float py, RectF r, float rad) {
        float cx = r.centerX(), cy = r.centerY();
        float qx = Math.abs(px - cx) - (r.width() / 2f - rad);
        float qy = Math.abs(py - cy) - (r.height() / 2f - rad);
        float ox = Math.max(qx, 0f), oy = Math.max(qy, 0f);
        return (float) Math.sqrt(ox * ox + oy * oy) + Math.min(Math.max(qx, qy), 0f) - rad;
    }

    /** Polynomial smooth minimum: blends two distance fields with radius k (0 = hard union). */
    private static float smin(float a, float b, float k) {
        if (k <= 0.0001f) return Math.min(a, b);
        float h = Math.max(0f, Math.min(1f, 0.5f + 0.5f * (b - a) / k));
        return b + (a - b) * h - k * h * (1f - h);
    }

    /** The two drops as they lie now: the partner's cap in this key's coordinates, its radius, and how far they reach for each other. */
    private boolean drops(RectF cap, float dp) {
        RectF pr = layoutCap(partner);
        if (pr == null) return false;
        float[] a = toLocal(pr.left, pr.top), b = toLocal(pr.right, pr.bottom);
        lastN = new RectF(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1]));
        lastRb = GlassStyle.capRadius(partner, lastN, dp);
        // blend radius grows with the bridge spring: the drops reach out, fuse, and on letting go
        // the shrinking k pinches the neck off by itself
        lastK = (Math.max(1f, restGap(partner, bdirX, bdirY)) * 3f + 4 * dp) * Math.max(0f, Math.min(1.15f, bridge.value));
        return true;
    }

    /**
     * Is there a neck between the two? All the universal look needs to know, its shader draws the shape itself: every step across the
     * gap must have a point inside. (Looking for the whole outline took fifty times as many.)
     */
    private boolean touching(RectF cap, float ra) {
        boolean hor = bdirX != 0;
        RectF n = lastN;
        float from = hor ? Math.min(cap.right, n.right) : Math.min(cap.bottom, n.bottom);
        float to = hor ? Math.max(cap.left, n.left) : Math.max(cap.top, n.top);
        float lo = hor ? Math.max(cap.top, n.top) : Math.max(cap.left, n.left);
        float hi = hor ? Math.min(cap.bottom, n.bottom) : Math.min(cap.right, n.right);
        for (float u = from; u <= to; u += 3f) {
            boolean in = false;
            for (int i = 0; i <= 8 && !in; i++) in = field(hor, u, lo + (hi - lo) * i / 8f, cap, ra, n, lastRb, lastK) < 0;
            if (!in) return false;
        }
        return true;
    }

    /**
     * Outline of the fused drop: the zero iso-line of smin(capA, capB, k), traced column by column
     * along the pull axis (the fused body is monotone along that axis). Returns null when the field
     * has split into two separate drops, which is exactly the pinch-off moment.
     */
    private android.graphics.Path fusedOutline(RectF cap, float dp) {
        RectF n = lastN;
        float ra = GlassStyle.capRadius(key, cap, dp), rb = lastRb, k = lastK;
        boolean hor = bdirX != 0;
        // a held, merged pair stops changing once its springs settle: same inputs (to a quarter pixel),
        // same outline. The scan below allocates and walks the whole field, in every frame of a drag
        if (outlineValid && hor == oHor && near(cap, oCap) && near(n, oN) && Math.abs(k - oK) < 0.25f
                && Math.abs(ra - oRa) < 0.25f && Math.abs(rb - oRb) < 0.25f) return oPath;
        oCap.set(cap); oN.set(n); oK = k; oRa = ra; oRb = rb; oHor = hor;
        oPath = scanOutline(hor, cap, ra, n, rb, k, dp);
        outlineValid = true;
        return oPath;
    }

    private final RectF oCap = new RectF(), oN = new RectF();
    private float oK, oRa, oRb;
    private boolean oHor, outlineValid;
    private android.graphics.Path oPath;   // treated as immutable once returned (Honor may hold it)

    private static boolean near(RectF a, RectF b) {
        return Math.abs(a.left - b.left) < 0.25f && Math.abs(a.top - b.top) < 0.25f
                && Math.abs(a.right - b.right) < 0.25f && Math.abs(a.bottom - b.bottom) < 0.25f;
    }

    /** The fused body's outline from the distance field, or null once the neck has pinched off. */
    private android.graphics.Path scanOutline(boolean hor, RectF cap, float ra, RectF n, float rb, float k, float dp) {
        RectF box = new RectF(cap);
        box.union(n);
        box.inset(-k * 0.5f, -k * 0.5f);
        float u0 = hor ? box.left : box.top, u1 = hor ? box.right : box.bottom;
        float v0 = hor ? box.top : box.left, v1 = hor ? box.bottom : box.right;
        float step = Math.max(3f, 1.4f * dp); // ~4 px columns: smooth after quad fitting, 2x cheaper
        int cols = (int) Math.ceil((u1 - u0) / step) + 1;
        float[] lo = new float[cols], hi = new float[cols], us = new float[cols];
        int count = 0, firstIn = -1, lastIn = -1;
        boolean gapInside = false;
        for (int i = 0; i < cols; i++) {
            float u = Math.min(u1, u0 + i * step);
            float vIn = Float.NaN;
            // coarse scan across for any inside point
            float vs = Math.max(1f, (v1 - v0) / 14f);
            for (float v = v0; v <= v1; v += vs) {
                if (field(hor, u, v, cap, ra, n, rb, k) < 0) { vIn = v; break; }
            }
            if (Float.isNaN(vIn)) {
                if (firstIn >= 0) gapInside = true; // inside, then outside, then (maybe) inside again
                continue;
            }
            if (gapInside) return null; // two separate drops: the neck has pinched off
            if (firstIn < 0) firstIn = i;
            lastIn = i;
            us[count] = u;
            lo[count] = edge(hor, u, v0, vIn, cap, ra, n, rb, k);
            // search the far edge from the far side
            float vFar = vIn;
            for (float v = v1; v >= vIn; v -= vs) {
                if (field(hor, u, v, cap, ra, n, rb, k) < 0) { vFar = v; break; }
            }
            hi[count] = edge(hor, u, v1, vFar, cap, ra, n, rb, k);
            count++;
        }
        if (count < 3) return null;
        // closed outline: one side forward, the other back; quads through midpoints keep it smooth
        android.graphics.Path p = new android.graphics.Path();
        float[] xs = new float[count * 2], ys = new float[count * 2];
        for (int i = 0; i < count; i++) { put(hor, xs, ys, i, us[i], lo[i]); }
        for (int i = 0; i < count; i++) { put(hor, xs, ys, count + i, us[count - 1 - i], hi[count - 1 - i]); }
        int m = count * 2;
        p.moveTo((xs[m - 1] + xs[0]) / 2f, (ys[m - 1] + ys[0]) / 2f);
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            p.quadTo(xs[i], ys[i], (xs[i] + xs[j]) / 2f, (ys[i] + ys[j]) / 2f);
        }
        p.close();
        return p;
    }

    private static void put(boolean hor, float[] xs, float[] ys, int i, float u, float v) {
        if (hor) { xs[i] = u; ys[i] = v; } else { xs[i] = v; ys[i] = u; }
    }

    private static float field(boolean hor, float u, float v, RectF a, float ra, RectF b, float rb, float k) {
        float x = hor ? u : v, y = hor ? v : u;
        return smin(sdRoundRect(x, y, a, ra), sdRoundRect(x, y, b, rb), k);
    }

    /** Bisect between an outside point and an inside point for the zero crossing. */
    private static float edge(boolean hor, float u, float vOut, float vIn, RectF a, float ra, RectF b, float rb, float k) {
        float o = vOut, in = vIn;
        for (int it = 0; it < 7; it++) {
            float mid = (o + in) / 2f;
            if (field(hor, u, mid, a, ra, b, rb, k) < 0) in = mid; else o = mid;
        }
        return (o + in) / 2f;
    }

    /** How far the press swell alone pushes our cap edge outward along the pull axis. */
    private float swellReach(boolean hor) {
        Object c = key.getTag(GlassStyle.TAG_CAP);
        if (!(c instanceof RectF)) return 0;
        RectF cap = (RectF) c;
        float half = hor ? cap.width() / 2f : cap.height() / 2f;
        float swell = 0.10f * press.value * Prefs.i(key.getContext(), Prefs.JELLY) / 100f;
        return half * swell;
    }

    /** Let go of the neighbour: the blend radius collapses and the neck pinches off by itself. */
    private void snap() {
        connected = false;
        bridge.target = 0f;
        L.d("bridge release");
    }

    /** The field split in two: the neighbour is tugged as the neck lets go, plus the detent tick. */
    private void pinch() {
        if (partner != null) {
            Goo n = of(partner);
            n.root = root;
            n.ox.velocity += -bdirX * 3.5f;
            n.oy.velocity += -bdirY * 3.5f;
            n.start();
        }
        Haptics.pinchOff(key.getContext());
        L.d("bridge pinched off");
    }

    private View neighbour(int dx, int dy) {
        RectF me = visualCap(key);
        if (me == null) return null;
        View best = null;
        float bestGap = Float.MAX_VALUE;
        for (java.lang.ref.WeakReference<View> w : keys) {
            View k = w.get();
            if (k == null || k == key || k.getVisibility() != View.VISIBLE || !k.isAttachedToWindow()) continue;
            RectF r = layoutCap(k);
            if (r == null) continue;
            float g;
            // the neighbour must lie in the direction of the pull, beyond our centre
            if (dx > 0 && r.centerX() <= me.centerX() || dx < 0 && r.centerX() >= me.centerX()) continue;
            if (dy > 0 && r.centerY() <= me.centerY() || dy < 0 && r.centerY() >= me.centerY()) continue;
            if (dx != 0) {
                float ov = Math.min(me.bottom, r.bottom) - Math.max(me.top, r.top);
                if (ov < Math.min(me.height(), r.height()) * 0.4f) continue;
                g = dx > 0 ? r.left - me.right : me.left - r.right;
            } else {
                float ov = Math.min(me.right, r.right) - Math.max(me.left, r.left);
                if (ov < Math.min(me.width(), r.width()) * 0.3f) continue;
                g = dy > 0 ? r.top - me.bottom : me.top - r.bottom;
            }
            // allow only a small overlap (our swell/pull reaching into it), never a far key
            float dp0 = key.getResources().getDisplayMetrics().density;
            if (g < -16 * dp0 || g > 40 * dp0) continue;
            if (g < bestGap) { bestGap = g; best = k; }
        }
        return best;
    }

    private float gap(View n, int dx, int dy) {
        RectF me = visualCap(key), r = layoutCap(n);
        if (me == null || r == null) return Float.MAX_VALUE;
        if (dx > 0) return r.left - me.right;
        if (dx < 0) return me.left - r.right;
        if (dy > 0) return r.top - me.bottom;
        return me.top - r.bottom;
    }

    /** Gap between the two caps at rest (no transforms). */
    private float restGap(View n, int dx, int dy) {
        RectF me = layoutCap(key), r = layoutCap(n);
        if (me == null || r == null) return 0;
        if (dx > 0) return r.left - me.right;
        if (dx < 0) return me.left - r.right;
        if (dy > 0) return r.top - me.bottom;
        return me.top - r.bottom;
    }

    /** A key's cap in root coordinates, ignoring its own transform. */
    private RectF layoutCap(View k) {
        Object c = k.getTag(GlassStyle.TAG_CAP);
        if (!(c instanceof RectF) || root == null) return null;
        float[] o = local(root, k, 0, 0); // = -origin
        RectF r = new RectF((RectF) c);
        r.offset(-o[0], -o[1]);
        return r;
    }

    /** A key's cap in root coordinates as currently drawn (scale + translation applied). */
    private RectF visualCap(View k) {
        Object c = k.getTag(GlassStyle.TAG_CAP);
        if (!(c instanceof RectF) || root == null) return null;
        RectF cap = (RectF) c;
        float[] o = local(root, k, 0, 0);
        float ox0 = -o[0], oy0 = -o[1], px = k.getPivotX(), py = k.getPivotY();
        float sx = k.getScaleX(), sy = k.getScaleY(), tx = k.getTranslationX(), ty = k.getTranslationY();
        return new RectF(ox0 + px + (cap.left - px) * sx + tx, oy0 + py + (cap.top - py) * sy + ty,
                ox0 + px + (cap.right - px) * sx + tx, oy0 + py + (cap.bottom - py) * sy + ty);
    }

    /** Root point -> this key's local coordinates, undoing its scale/translation. */
    private float[] toLocal(float rx, float ry) {
        float[] o = local(root, key, 0, 0);
        float ox0 = -o[0], oy0 = -o[1], px = key.getPivotX(), py = key.getPivotY();
        return new float[]{px + (rx - ox0 - px - key.getTranslationX()) / key.getScaleX(),
                py + (ry - oy0 - py - key.getTranslationY()) / key.getScaleY()};
    }

    private void applyTransform(float amount) {
        float w = key.getWidth(), h = key.getHeight();
        float p = press.value;
        // universal glass (no MagicOS 11): the drawn cap glows with the spring, the letter bends under the finger
        if (!HonorGlass.available()) {
            if (key.getBackground() instanceof GlassCaps.KeyDrawable) key.getBackground().invalidateSelf();
            Magnify.set(key, p * amount, lx, ly);
        }
        float ax = Math.abs(ox.value), ay = Math.abs(oy.value);
        // lens swell under the finger
        float swell = 1f + 0.10f * p * amount;
        // stretch along the pull, thin across it (keeps the drop's volume)
        float sx = swell * (1f + 0.16f * ax * amount - 0.07f * ay * amount);
        float sy = swell * (1f + 0.16f * ay * amount - 0.07f * ax * amount);
        key.setPivotX(w / 2f);
        key.setPivotY(h / 2f);
        key.setScaleX(sx);
        key.setScaleY(sy);
        // lean toward the finger: the glass follows it a little, then resists
        key.setTranslationX(ox.value * w * 0.16f * amount);
        key.setTranslationY(oy.value * h * 0.12f * amount - p * h * 0.04f * amount);
        // the lift (and its shadow) follows the swell instead of popping on at down / off at settle
        key.setTranslationZ(4f * key.getResources().getDisplayMetrics().density * Math.max(0f, Math.min(1.2f, p)));
    }

    private static final class Spring {
        float value, velocity, target;

        void step(float k, float zeta, float h) {
            float c = 2f * zeta * (float) Math.sqrt(k);
            float a = k * (target - value) - c * velocity;
            velocity += a * h;
            value += velocity * h;
        }

        boolean settled() {
            // what is left moves the key by under a fifth of a pixel: nobody sees it, but every frame of that
            // tail redrew the glass at full refresh rate after each key press
            return Math.abs(target - value) < 0.02f && Math.abs(velocity) < 0.4f;
        }

        void reset() {
            value = target;
            velocity = 0;
        }
    }

    // ------------------------------------------------------------------ geometry

    /** Root (InputView) coordinates -> the key's own coordinates. */
    static float[] local(View root, View key, float rx, float ry) {
        float x = rx, y = ry;
        View v = key;
        float ox = 0, oy = 0;
        while (v != null && v != root) {
            ox += v.getLeft() - (v.getParent() instanceof View ? ((View) v.getParent()).getScrollX() : 0);
            oy += v.getTop() - (v.getParent() instanceof View ? ((View) v.getParent()).getScrollY() : 0);
            // our own transform is not part of the hit position: use the untransformed layout box
            if (v != key) {
                ox += v.getTranslationX();
                oy += v.getTranslationY();
            }
            ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return new float[]{x - ox, y - oy};
    }

    /** Let a stretched key draw over its row neighbours instead of being clipped by its parents. */
    /** Containers we unclipped, with their own flags: {clipChildren, clipToPadding}. */
    private static final WeakHashMap<ViewGroup, boolean[]> unclipped = new WeakHashMap<>();

    /** A pressed key swells / leans past its row: the rows between it and the root stop clipping while it does. */
    static void unclip(View key, View root) {
        ViewParent p = key.getParent();
        while (p instanceof ViewGroup && p != root) {
            ViewGroup g = (ViewGroup) p;
            if ((g.getClipChildren() || g.getClipToPadding()) && !unclipped.containsKey(g))
                unclipped.put(g, new boolean[]{g.getClipChildren(), g.getClipToPadding()});
            if (g.getClipChildren()) g.setClipChildren(false);
            if (g.getClipToPadding()) g.setClipToPadding(false);
            p = g.getParent();
        }
    }

    /** Every spring has settled and no key is held: the containers clip as Gboard set them again. */
    private static void reclipIfIdle() {
        if (!active.isEmpty() || !resting.isEmpty()) return;
        SlabClip.release();
        if (unclipped.isEmpty()) return;
        for (java.util.Map.Entry<ViewGroup, boolean[]> e : unclipped.entrySet()) {
            ViewGroup g = e.getKey();
            if (g == null) continue;
            if (e.getValue()[0]) g.setClipChildren(true);
            if (e.getValue()[1]) g.setClipToPadding(true);
        }
        unclipped.clear();
    }
}
