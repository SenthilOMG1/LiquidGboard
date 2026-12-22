package com.liquidglass.kb;

/**
 * How much main-thread time the per-frame glass guard costs. One line in lkb.log at most once a minute,
 * only while frames are drawing: "frame guard: N frames, avg X us, max Y us". Cheap enough to stay on
 * (two nanoTime reads per frame); it is what tells a battery / jank report apart from a guess.
 */
final class FrameCost {
    private FrameCost() {}

    private static final long WINDOW_NS = 60_000_000_000L;
    private static long windowStart, total, max;
    private static int frames;

    static void add(long ns) {
        long now = System.nanoTime();
        if (frames == 0) windowStart = now;
        frames++;
        total += ns;
        if (ns > max) max = ns;
        if (now - windowStart >= WINDOW_NS) {
            L.d("frame guard: " + frames + " frames, avg " + (total / frames / 1000) + " us, max " + (max / 1000) + " us");
            frames = 0;
            total = 0;
            max = 0;
        }
    }
}
