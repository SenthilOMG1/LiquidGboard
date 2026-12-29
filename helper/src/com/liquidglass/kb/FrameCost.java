package com.liquidglass.kb;

/**
 * How much main-thread time the glass costs. One line in lkb.log when the keyboard closes, or once a minute while it
 * stays open: the check before every frame (when it looked at everything / only at what had changed) and the full glass
 * passes. Cheap enough to stay on; it is what tells a battery / jank report apart from a guess.
 */
final class FrameCost {
    private FrameCost() {}

    private static final long WINDOW_NS = 60_000_000_000L;
    private static final int FEW = 60;                       // fewer frames than this say nothing
    private static final int ALL = 0, CHANGED = 1, PASS = 2;

    private static final long[] total = new long[3], max = new long[3];
    private static final int[] count = new int[3];
    private static long since;

    static void add(long ns) {
        long now = System.nanoTime();
        if (count[ALL] + count[CHANGED] == 0) since = now;
        put(HonorGlass.available() || GuardPace.all ? ALL : CHANGED, ns);
        if (now - since < WINDOW_NS) return;
        tell();
        LiveScene.tell();
    }

    static void pass(long ns) { put(PASS, ns); }

    private static void put(int what, long ns) {
        count[what]++;
        total[what] += ns;
        if (ns > max[what]) max[what] = ns;
    }

    static void tell() {
        if (count[ALL] + count[CHANGED] >= FEW)
            L.d("frame guard: all " + line(ALL) + "; changed " + line(CHANGED) + "; glass passes " + line(PASS));
        for (int i = 0; i < 3; i++) { total[i] = max[i] = 0; count[i] = 0; }
    }

    private static String line(int what) {
        return count[what] == 0 ? "0" : count[what] + " avg " + total[what] / count[what] / 1000 + " max " + max[what] / 1000 + " us";
    }
}
