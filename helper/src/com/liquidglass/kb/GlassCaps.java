package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.key;
import static com.liquidglass.kb.GlassBody.createBlur;
import static com.liquidglass.kb.GlassGeometry.capRect;
import static com.liquidglass.kb.GlassHeader.accentKeys;
import static com.liquidglass.kb.GlassStyle.TAG_CAP;
import static com.liquidglass.kb.GlassStyle.capRadius;
import static com.liquidglass.kb.GlassStyle.isAccentKey;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

final class GlassCaps {
    private GlassCaps() {}

    // ---------------------------------------------------------------- press probe

    /**
     * Invisible, stateful key background. Gboard drives key pressed state through the background
     * drawable, so this is where we hear presses: it squishes the key like a droplet and moves
     * Honor's environment light to the touch.
     */
    static final class Probe extends Drawable {
        private final View key;
        private final RectF cap;
        private final float radius;
        private boolean pressed;
        private float press;
        private ValueAnimator anim;
        /** Set for a suggested word in Pure mode: it has no glass of its own, only this light while pressed. */
        PureWords.Flash flash;

        Probe(View key, RectF cap, float radius) {
            this.key = key;
            this.cap = cap;
            this.radius = radius;
        }

        boolean resetPress() {
            boolean changed = press != 0f || anim != null && anim.isRunning();
            if (anim != null) { anim.cancel(); anim = null; }
            press = 0f;
            pressed = false;
            if (flash != null) flash.reset();
            return changed;
        }

        boolean isBare() { return cap == null; }

        @Override public void draw(Canvas c) {
            RimLight.draw(key, c);
            if (flash != null) flash.draw(c, getBounds());
        }
        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            try { return stateChanged(state); } catch (Throwable t) { L.e("probe", t); return false; }
        }

        private boolean stateChanged(int[] state) {
            boolean p = false;
            for (int s : state) if (s == android.R.attr.state_pressed) p = true;
            if (p == pressed) return false;
            pressed = p;
            if (flash != null) { flash.press(p); return true; }
            if (Goo.owns(key)) return false; // finger-tracked spring handles it (time gate broke on >2 s holds)
            if (cap != null) {
                HonorGlass.apply(key, isAccentKey(key) || accentKeys.containsKey(key) ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY,
                        cap, radius, dark(key.getContext()), cap.centerX(), cap.top + cap.height() * 0.4f, p ? 0 : 1);
            }
            jelly(p);
            return false;
        }

        private void jelly(final boolean down) {
            final float amount = Prefs.i(key.getContext(), Prefs.JELLY) / 100f;
            if (amount <= 0.01f) return;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(press, down ? 1f : 0f);
            anim.setDuration(down ? 90 : 460);
            anim.setInterpolator(down ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                    : new PathInterpolator(0.3f, 1.35f, 0.6f, 1f));   // one soft overshoot, no snap-back
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    if (Goo.recentlyTouched(key)) { a.cancel(); return; }   // the finger spring took over
                    press = (Float) a.getAnimatedValue();
                    key.setScaleX(1f + 0.08f * amount * press);
                    key.setScaleY(1f - 0.1f * amount * press);
                    key.setTranslationY(-1.5f * key.getResources().getDisplayMetrics().density * amount * press);
                }
            });
            anim.start();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSPARENT; }
    }

    /** A glass key cap. Reacts to the pressed state with a jelly squish. */
    static final class KeyDrawable extends Drawable {
        /** Accent tint (ARGB) under the glass for action keys, 0 = none. */
        int accent;
        private Paint accentPaint;

        final boolean dark;
        private final View key;
        final float dp;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cap = new RectF();
        private boolean pressed;
        private float press; // 0..1 animated
        private ValueAnimator anim;

        KeyDrawable(View key, boolean dark, float dp) {
            this.key = key;
            this.dark = dark;
            this.dp = dp;
            rim.setStyle(Paint.Style.STROKE);
        }

        /** Toolbar buttons are round glass (like Honor's path), keys are rounded rects. */
        boolean round;
        /** Header buttons: the round cap (and its label, see shiftContent) sits this many px lower. */
        float drop;
        /** Popup / accent picker: the whole view is the glass, denser (it floats over other keys). */
        boolean panel;
        /** No system blur (popups: Gboard draws them scaled, the blur doesn't follow: a second box). */
        boolean noBlur;
        float panelRadius;
        RectF pill;
        private final FingerGlow finger = new FingerGlow();

        static KeyDrawable pill(View view, boolean dark, float dp, RectF shape) {
            KeyDrawable drawable = new KeyDrawable(view, dark, dp);
            drawable.setPill(shape);
            return drawable;
        }

        static KeyDrawable panel(View view, boolean dark, float dp, float radius) {
            KeyDrawable drawable = new KeyDrawable(view, dark, dp);
            drawable.panel = true;
            drawable.panelRadius = radius;
            return drawable;
        }

        void updateAccent(boolean enabled) {
            int color = enabled ? (0x66 << 24) | (HonorGlass.accent(key.getContext()) & 0xffffff) : 0;
            if (color == accent) return;
            accent = color;
            invalidateSelf();
        }

        /** The gliding highlight behind a row of chips: the row's background, but the row itself is not a glass pill. */
        boolean lens;

        void setPill(RectF shape) {
            if (shape.equals(pill)) return;
            if (pill == null) pill = new RectF(shape);
            else pill.set(shape);
            refreshCap();
        }
        private Drawable blur;
        private boolean blurTried;
        // liquid merge (universal path): neighbour cap in this cap's coordinates + blend radius
        private final RectF mergeRect = new RectF(), reach = new RectF();
        private boolean merged;
        private float mergeK, mergeRadius;
        private boolean hidden;

        void merge(RectF neighbour, float offsetX, float offsetY, float k, float radius) {
            if (neighbour == null) {
                if (!merged) return;
                merged = false;
                mergeK = mergeRadius = 0f;
            } else {
                float left = neighbour.left + offsetX, top = neighbour.top + offsetY;
                float right = neighbour.right + offsetX, bottom = neighbour.bottom + offsetY;
                if (merged && mergeK == k && mergeRadius == radius && mergeRect.left == left
                        && mergeRect.top == top && mergeRect.right == right && mergeRect.bottom == bottom) return;
                mergeRect.set(left, top, right, bottom);
                mergeK = k;
                mergeRadius = radius;
                merged = true;
            }
            invalidateSelf();
        }

        /** The neighbour of a merge: its cap is drawn by the dragged key as one body. */
        void hide(boolean h) {
            if (hidden == h) return;
            hidden = h;
            invalidateSelf();
        }

        RectF capRect() { return cap; }

        /**
         * Glass casts no shadow. Without this Android derives a plain dark rectangle from the
         * bounds, and the finger spring lifts the key (elevation) -> a black patch shows through
         * the see-through cap, worst while dragging a merge.
         */
        @Override public void getOutline(android.graphics.Outline o) {
            if (cap.isEmpty()) { o.setEmpty(); return; }
            o.setRoundRect((int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom, panel ? panelRadius : capRadius());
            o.setAlpha(0f);
        }

        /** A card in a list: its own corner radius (0: a key's). It is too large to swell under a finger. */
        float corner;

        float capRadius() {
            if (corner > 0f) return corner;
            return pill != null ? Math.min(cap.width(), cap.height()) / 2f : round ? cap.height() / 2f : GlassStyle.capRadius(cap, dp);
        }

        /** Already the glass of this popup, whatever its size. */
        boolean isPanel(View view, boolean dark, float dp) {
            return panel && noBlur && key == view && this.dark == dark && this.dp == dp;
        }

        void panelRadius(float r) {
            panelRadius = r;
            refreshCap();
        }

        boolean matches(boolean dark, float dp, boolean round) {
            return this.dark == dark && this.dp == dp && this.round == round && !panel && pill == null;
        }

        boolean resetPress() {
            boolean changed = press != 0f || anim != null && anim.isRunning();
            if (anim != null) { anim.cancel(); anim = null; }
            press = 0f;
            pressed = false;
            if (changed) invalidateSelf();
            return changed;
        }

        void refreshCap() {
            onBoundsChange(getBounds());
            key.invalidateOutline();
            invalidateSelf();
        }

        void resetBlur() {
            if (blur != null) blur.setVisible(false, false);
            blur = null;
            blurTried = false;
            invalidateSelf();
        }

        @Override protected void onBoundsChange(Rect b) {
            float ix = panel ? 0 : 3 * dp, iy = panel ? 0 : 5 * dp;
            cap.set(b.left + ix, b.top + iy, b.right - ix, b.bottom - iy);
            Object kc = key.getTag(TAG_CAP);
            if (!panel && !round && kc instanceof RectF) cap.set((RectF) kc);   // centred on the label (issue #1)
            if (round) {
                float d = GlassGeometry.roundSize(b.width(), b.height(), dp);
                cap.set(b.exactCenterX() - d / 2f, b.exactCenterY() - d / 2f + drop, b.exactCenterX() + d / 2f, b.exactCenterY() + d / 2f + drop);
            }
            if (pill != null) cap.set(pill);
            paintGeneration = -1;
        }

        private int paintGeneration = -1;

        /** Android 12 and GPUs without a working runtime shader: the same clear pane with a lit edge, from gradients. */
        private void updatePaints() {
            if (paintGeneration == generation) return;
            float edge = GlassTune.edge(key.getContext());
            rim.setStrokeWidth(0.9f * dp);
            outerEdge.set(cap);
            outerEdge.inset(0.5f * dp, 0.5f * dp);
            fill.setShader(new LinearGradient(0, cap.top, 0, cap.bottom,
                    new int[]{white(26, edge), white(13, 1f), white(13, 1f), white(20, edge)}, new float[]{0f, 0.22f, 0.8f, 1f}, Shader.TileMode.CLAMP));
            // the light comes from above, a little left, and leaves the glass again on the far side
            float nx = Universal.lightX, ny = Universal.lightY, hw = cap.width() / 2f, hh = cap.height() / 2f;
            rim.setShader(new LinearGradient(cap.centerX() - nx * hw, cap.centerY() - ny * hh, cap.centerX() + nx * hw, cap.centerY() + ny * hh,
                    new int[]{white(118, edge), white(36, edge), white(36, edge), white(98, edge)}, new float[]{0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP));
            paintGeneration = generation;
        }

        private static int white(int alpha, float factor) {
            return (Math.min(255, Math.round(alpha * factor)) << 24) | 0x00ffffff;
        }

        private Paint popupFrost;
        private int drawn = -1;               // the settings it was last drawn with
        private final int[] at = new int[2];
        private final RectF outerEdge = new RectF();

        void refreshTuning() {
            if (drawn >= 0 && drawn != generation) invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            if (cap.isEmpty() || hidden) return;
            drawn = generation;
            float r = panel ? panelRadius : capRadius();
            if (panel && !noBlur && !blurTried) {
                blurTried = true;
                blur = createBlur(key, Math.round(12 * dp), r, true);   // popups: the system blur behind the bubble, round all round
            }
            if (blur != null) {
                blur.setBounds((int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom);
                blur.draw(c);
            }
            if (panel) {
                // popup over the keys: the system blur behind a keyboard sub-window reaches only the
                // app, never the keys under it, so letters read straight through (long-press "."
                // symbols unreadable). The same frost as Honor's picker (PickerFrost); denser with no blur.
                if (popupFrost == null) popupFrost = new Paint(Paint.ANTI_ALIAS_FLAG);
                popupFrost.setColor(blur != null ? (dark ? 0xe01a1d24 : 0xe0f6f7f9) : (dark ? 0xeb1c1f27 : 0xf0eef0f4));
                popupFrost.setColor(GlassTune.milky(popupFrost.getColor(), GlassTune.milk(key.getContext())));
                c.drawRoundRect(cap, r, r, popupFrost);
            }
            float pressed = Math.min(1f, Math.max(press, Goo.pressOf(key)));
            if (!panel) LiveScene.join(this);
            if (!panel && !merged && pressed == 0f && c.isHardwareAccelerated() && LiveScene.still()) {
                Rect s = TiltRim.slabOnScreen();
                key.getLocationOnScreen(at);
                if (still == null) still = new StillGlass();
                // the light is laid out over the slab: a floating keyboard that is dragged keeps its glass
                if (still.stale(generation, accent >>> 16, accent & 0xffff, r, cap.left, cap.top, cap.right, cap.bottom,
                        at[0] - s.left, at[1] - s.top, s.width(), s.height(), Universal.shaders() ? 1 : 0, LiveScene.serial())) {
                    boolean made = false;
                    try { glass(still.begin(cap), r, 0f); made = true; }
                    finally { still.end(); if (!made) still.drop(); }
                }
                still.draw(c);
            } else glass(c, r, pressed);
            if (!panel && !merged) finger.draw(c, key, cap, r, dark, dp);   // Honor's fingertip light, drawn
        }

        private StillGlass still;

        private void pane(Canvas c, LensPaint glass, float r, float pressed) {
            glass.tune(key.getContext(), dp);
            glass.place(cap.left, cap.top, cap.width(), cap.height(), r, at[0] + cap.left, at[1] + cap.top);
            glass.key(pressed, accent, merged ? mergeRect : null, mergeRadius, mergeK);
            if (!merged) { c.drawRect(cap, glass.paint); return; }
            // the fused drop reaches over the neighbour: draw the union (ancestors are unclipped)
            reach.set(mergeRect);
            reach.offset(cap.left, cap.top);
            reach.union(cap);
            reach.inset(-mergeK, -mergeK);
            c.drawRect(reach, glass.paint);
        }

        /** The cap itself: glass from the shader, or its stand-in from gradients. */
        private void glass(Canvas c, float r, float pressed) {
            if (Universal.shaders() && c.isHardwareAccelerated()) {
                try {
                    key.getLocationOnScreen(at);
                    float live = panel ? 0f : LiveScene.strength();          // a popup lies over keys, which are not in the picture
                    if (live < 1f) pane(c, LensPaint.key(false), r, pressed);
                    if (live > 0f) {
                        LensPaint.key(true).strength(live);
                        pane(c, LensPaint.key(true), r, pressed);
                    }
                    Universal.failures = 0;                                  // "in a row": a good frame clears it
                    return;
                } catch (Throwable t) {
                    if (++Universal.failures >= 3) Universal.broken = true;  // this GPU can't run it: drawn glass from now on
                    L.e("glass shader disabled", t);
                }
            }
            if (accent != 0) {            // Enter / action key: lightly tinted glass, like Honor's ACCENT
                if (accentPaint == null) accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                accentPaint.setColor(accent);
                c.drawRoundRect(cap, r, r, accentPaint);
            }
            updatePaints();
            c.drawRoundRect(cap, r, r, fill);
            if (pressed > 0.01f) {
                glow.setColor(white(23, pressed));
                c.drawRoundRect(cap, r, r, glow);
            }
            c.drawRoundRect(outerEdge, r, r, rim);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean p = false;
            for (int s : state) if (s == android.R.attr.state_pressed) p = true;
            if (p == pressed) return false;
            pressed = p;
            animate(p);
            return true;
        }

        /**
         * Press jelly of drawn glass the finger spring doesn't drive (chips, tabs, side buttons): the
         * same swell / lift / wobble as the Honor path's Probe.jelly, so both paths feel alike.
         */
        private void animate(final boolean down) {
            if (corner > 0f) return;
            if (Goo.owns(key)) {           // the finger-tracked spring owns scale: never fight it
                if (!down) resetPress();   // and nothing of an earlier press animation may stay lit
                return;
            }
            final float amount = Prefs.i(key.getContext(), Prefs.JELLY) / 100f;
            if (amount <= 0.01f) return;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(press, down ? 1f : 0f);
            anim.setDuration(down ? 90 : 460);
            // Release overshoots and settles: the cap wobbles back like a droplet (Probe's curve)
            anim.setInterpolator(down ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                    : new PathInterpolator(0.3f, 1.35f, 0.6f, 1f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    if (Goo.recentlyTouched(key)) { press = 0f; a.cancel(); invalidateSelf(); return; }   // the finger spring took over
                    press = (Float) a.getAnimatedValue();
                    key.setScaleX(1f + 0.08f * amount * press);
                    key.setScaleY(1f - 0.1f * amount * press);
                    key.setTranslationY(-1.5f * dp * amount * press);
                    invalidateSelf();
                }
            });
            anim.start();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
