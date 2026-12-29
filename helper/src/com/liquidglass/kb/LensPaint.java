package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import java.util.Arrays;

/**
 * Universal look: the paint for the glass. It hands {@link LensShader} or {@link LiveShader} the sliders, the theme's
 * colours and where the piece lies, and only what changed: a uniform that is touched makes Android build the shader anew.
 *
 * One paint serves all pieces of a kind, a draw call keeps the values it was made with. (Every key used to compile a
 * shader of its own, some forty of them when the keyboard first opened.) UI thread only. Android 13+.
 */
final class LensPaint {
    private static final String[] NAME = {"size", "radius", "origin", "dp", "wide", "power", "edgeK", "smoke", "milk", "glowK",
            "area", "press", "merge", "rectB", "radiusB", "k", "picAt", "cap", "disp"};
    private static final int SIZE = 0, RADIUS = 1, ORIGIN = 2, DP = 3, WIDE = 4, POWER = 5, EDGE = 6, SMOKE = 7, MILK = 8, GLOW = 9,
            AREA = 10, PRESS = 11, MERGE = 12, RECT_B = 13, RADIUS_B = 14, K = 15, PIC_AT = 16, CAP = 17, DISPERSION = 18;

    private static LensPaint slab, key, liveSlab, liveKey;

    /** For the keyboard's slab. {@code live}: with the app bent in it, there must be a picture. */
    static LensPaint slab(boolean live) {
        if (live) return liveSlab != null ? liveSlab : (liveSlab = new LensPaint(LiveShader.SLAB, true, true));
        return slab != null ? slab : (slab = new LensPaint(LensShader.SLAB, true, false));
    }

    /** For what lies on it. */
    static LensPaint key(boolean live) {
        if (live) return liveKey != null ? liveKey : (liveKey = new LensPaint(LiveShader.KEY, false, true));
        return key != null ? key : (key = new LensPaint(LensShader.KEY, false, false));
    }

    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final boolean live;
    private final RuntimeShader shader;
    private final float[] was = new float[NAME.length * 4];
    private final int[] colors = new int[4];
    private final boolean[] colored = new boolean[4];
    private final Matrix at = new Matrix();
    private float atX, atY, glow, dp;
    private int generation = -1;
    private Shader picture;

    private LensPaint(String program, boolean slab, boolean live) {
        this.live = live;
        shader = new RuntimeShader(program);
        Arrays.fill(was, Float.NaN);
        paint.setShader(shader);
        if (!slab) put(RECT_B, 0f, 0f, 1f, 1f);
    }

    /** The sliders and the theme. */
    void tune(Context c, float density) {
        if (generation == Glass.generation && dp == density) return;
        generation = Glass.generation;
        dp = density;
        put(DP, dp);
        put(WIDE, GlassTune.lensWide(c) * dp);
        put(POWER, GlassTune.lensPower(c));
        put(EDGE, GlassTune.edge(c));
        glow = GlassTune.glow(c);
        color(0, "c1", theme(c, android.R.color.system_accent1_500, 0xff4f6bd8));
        color(1, "c2", theme(c, android.R.color.system_accent3_500, 0xff9a5bb8));
        color(2, "c3", theme(c, android.R.color.system_accent2_500, 0xff3a8f9c));
        if (!live) return;
        smoke(GlassTune.tone(c), GlassTune.milk(c));
        put(CAP, Prefs.b(c, Prefs.READABLE) ? 0.50f : 1f);
        if (this != liveSlab) put(DISPERSION, Prefs.i(c, Prefs.DISPERSION) / 100f);
    }

    /** Below 1 while plain glass turns into a picture or back: the plain glass shows through it. */
    void strength(float s) {
        int a = Math.round(255 * s);
        if (paint.getAlpha() != a) paint.setAlpha(a);
    }

    void smoke(float smoke, float milk) {
        put(SMOKE, smoke);
        put(MILK, milk);
    }

    /** Where the piece lies: on the canvas, and on the screen. */
    void place(float x, float y, float width, float height, float radius, float screenX, float screenY) {
        if (x != atX || y != atY) {
            atX = x;
            atY = y;
            at.setTranslate(x, y);
            shader.setLocalMatrix(at);
        }
        put(SIZE, width, height);
        put(RADIUS, radius);
        put(ORIGIN, screenX, screenY);
        Rect s = TiltRim.slabOnScreen();
        put(GLOW, s.isEmpty() ? 0f : glow);              // the light is laid out over the slab, which may not be known yet
        put(AREA, s.left, s.top, s.width(), s.height());
        if (!live) return;
        LiveTaker.Picture p = LiveScene.picture();
        if (picture != p.shader) shader.setInputShader("pic", picture = p.shader);
        put(PIC_AT, p.left, p.top, p.scaleX, p.scaleY);
    }

    /** {@code accent}: Enter's tint, 0 = none. {@code b}: the neighbour a dragged key has flowed together with, null = none. */
    void key(float press, int accent, RectF b, float radius, float k) {
        put(PRESS, press);
        color(3, "accent", accent);
        put(MERGE, b != null ? 1f : 0f);
        if (b == null) return;
        put(RECT_B, b.left, b.top, b.right, b.bottom);
        put(RADIUS_B, radius);
        put(K, k);
    }

    private void color(int i, String name, int argb) {
        if (colored[i] && colors[i] == argb) return;
        colored[i] = true;
        colors[i] = argb;
        shader.setColorUniform(name, argb);
    }

    private void put(int u, float a) {
        int i = u * 4;
        if (was[i] == a) return;
        was[i] = a;
        shader.setFloatUniform(NAME[u], a);
    }

    private void put(int u, float a, float b) {
        int i = u * 4;
        if (was[i] == a && was[i + 1] == b) return;
        was[i] = a;
        was[i + 1] = b;
        shader.setFloatUniform(NAME[u], a, b);
    }

    private void put(int u, float a, float b, float c, float d) {
        int i = u * 4;
        if (was[i] == a && was[i + 1] == b && was[i + 2] == c && was[i + 3] == d) return;
        was[i] = a;
        was[i + 1] = b;
        was[i + 2] = c;
        was[i + 3] = d;
        shader.setFloatUniform(NAME[u], a, b, c, d);
    }

    /** A colour of the phone's theme (it follows the wallpaper), lively enough to be seen as light. */
    private static int theme(Context c, int res, int fallback) {
        int color = fallback;
        try { color = c.getColor(res); } catch (RuntimeException ignored) {}
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] > 0.04f) hsv[1] = Math.max(0.45f, hsv[1]);   // muted themes turned to plain grey glass; true grey stays
        hsv[2] = Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }
}
