package com.liquidglass.kb;

/** One damped spring (mass 1), in the terms MagicOS and Android use: stiffness and damping ratio. */
final class Spring {
    float x, v, to;
    private float k, c;

    Spring(float x, float stiffness, float ratio) {
        this.x = to = x;
        tune(stiffness, ratio);
    }

    void tune(float stiffness, float ratio) {
        k = stiffness;
        c = 2f * ratio * (float) Math.sqrt(stiffness);
    }

    void jump(float x) {
        this.x = to = x;
        v = 0;
    }

    /** @return true while it still moves by more than {@code eps} */
    boolean step(float dt, float eps) {
        for (float rem = dt; rem > 0; rem -= 0.002f) {
            float s = Math.min(0.002f, rem);
            v += (k * (to - x) - c * v) * s;
            x += v * s;
        }
        if (Math.abs(to - x) < eps && Math.abs(v) < eps * 12f) {
            jump(to);
            return false;
        }
        return true;
    }
}
