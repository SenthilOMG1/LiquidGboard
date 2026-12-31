package com.liquidglass.kb;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.SurfaceControl;
import android.view.View;

import com.hihonor.android.graphics.material.HnLiquidGlassMaterial;
import com.hihonor.android.graphics.material.HnMaterial;
import com.hihonor.android.graphics.material.HnMaterialManager;
import com.hihonor.android.graphics.material.HnMaterialOpt;
import com.hihonor.android.graphics.material.atomiceffect.BlurParamEx;
import com.hihonor.android.graphics.material.atomiceffect.EdgeLightParamEx;
import com.hihonor.android.graphics.material.atomiceffect.EnvironmentLightParamEx;
import com.hihonor.android.graphics.material.atomiceffect.GlassParamEx;
import com.hihonor.android.graphics.material.atomiceffect.ShapeParamEx;

/**
 * MagicOS 11 system liquid glass (framework-magic.jar, com.hihonor.android.graphics.material).
 *
 * Same recipe as Honor's own lock-screen widget glass (BaseGlassEffect, "window backdrop" strategy):
 * the window's SurfaceControl gets a downsampled blur material, and each glass view gets an
 * HnLiquidGlassMaterial with setLayerBackdrop(true), so HWUI refracts the real pixels behind the
 * window — the app you're typing in. Default numbers are Honor's own presets
 * (LiquidSmall/LargeOnHighGeneral): refraction 0.3, thickness 0.54-0.62, depth 0.52-0.54,
 * dispersion 0.1-0.2, edge light 235 deg.
 */
final class HonorGlass {
    private static Boolean available;
    private static boolean windowLogged;

    /** AI glow driven through Honor's own edge light on the keyboard slab (0 = off). */
    static volatile int aiEdgeColor;
    static volatile float aiEdgeAngle, aiEdgeThickness;

    private HonorGlass() {}

    /** Settings > "Preview universal glass": run the non-Honor look on a MagicOS 11 phone (testing). */
    static volatile boolean forceUniversal;

    /** MagicOS 11+ (Honor's system liquid glass material exists) -> Honor glass; otherwise universal glass. */
    static boolean available() {
        if (forceUniversal) return false;
        if (available == null) {
            try {
                Class.forName("com.hihonor.android.graphics.material.HnMaterialManager");
                Class.forName("android.graphics.material.LiquidGlassMaterial");
                linkProbe();
                available = true;
            } catch (Throwable t) {
                available = false;
                if (t instanceof LinkageError || t instanceof NoSuchMethodException)
                    L.d("honor glass API differs on this firmware (" + t.getClass().getSimpleName() + "): universal glass");
            }
            L.d("honor liquid glass available=" + available);
        }
        return available;
    }

    /**
     * Everything apply() / applyShape() / window() link against, resolved once, before Honor is chosen.
     * Two classes existing was the whole test: a firmware with the classes but another constructor or
     * setter failed every material call for the rest of the process, while the keyboard kept choosing
     * Honor and the universal renderer never ran. Throws if any piece is missing.
     */
    private static void linkProbe() throws Exception {
        new HnLiquidGlassMaterial();
        new HnMaterialOpt();
        Class<?>[] params = {BlurParamEx.class, EdgeLightParamEx.class, EnvironmentLightParamEx.class,
                GlassParamEx.class, ShapeParamEx.class, ShapeParamEx.Shape.class};
        if (params.length == 0) throw new IllegalStateException();
        HnMaterialManager.class.getMethod("setHnMaterial", View.class, HnMaterial.class, HnMaterialOpt.class);
        ShapeParamEx.class.getConstructor(ShapeParamEx.Shape.class, android.graphics.Path.class);
        ShapeParamEx.class.getConstructor(ShapeParamEx.Shape.class, float.class, RectF.class);
        ShapeParamEx.class.getConstructor(ShapeParamEx.Shape.class, float.class);
    }

    enum Kind { BODY, PANEL, KEY, ACCENT, POPUP, PICKER, HIGHLIGHT, SELECT, CHOSEN, GLOW }

    /** @param panel emoji grid / toolbar panel showing: heavier backdrop so nothing reads through */
    static boolean window(View anyView, Context c, boolean dark, boolean panel) {
        return window(anyView, c, dark, panel, false, null, 0f);
    }

    static boolean window(View anyView, Context c, boolean dark, boolean panel, boolean picker) {
        return window(anyView, c, dark, panel, picker, null, 0f);
    }

    /**
     * Window-level blur (Honor's window liquid glass, same call as HnLiquidGlassWindowManger).
     * Until v0.41 this used setHnMaterial(SurfaceControl), which applies its transaction BEFORE
     * setting the material, so it never reached the compositor. The keyboard window is full-screen
     * tall, so the blur is shaped to the keyboard slab ({@code shape}, window coordinates).
     * @param picker accent picker window: it floats over keys, so its backdrop must blur them away
     */
    static boolean window(View anyView, Context c, boolean dark, boolean panel, boolean picker, RectF shape, float radius) {
        try {
            SurfaceControl sc = HnMaterialManager.getSurfaceControl(anyView);
            if (sc == null || !sc.isValid()) return false;          // released surface: popup window gone
            HnLiquidGlassMaterial m = new HnLiquidGlassMaterial();
            BlurParamEx b = new BlurParamEx();
            // the views refract this layer, so its blur caps how frosted any slab can look
            b.setRadius(bodyBlur(c) * 0.25f * (picker ? 4.0f : panel ? 1.7f : 1.4f));   // picker: frosted
            b.setScale(0.25f);
            if (picker) {
                // the picker has no view glass of its own: its window blur carries the smoky tint
                // (the keys underneath dissolve, the accents stay readable)
                if (dark) b.setMultiMaskColors(new int[]{0xcc1a1d24, 0x404d4d4d}, new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LUMINOSITY});
                else b.setMultiMaskColors(new int[]{0xdcf6f7f9, 0x50fcfcfc}, new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LIGHTEN});
            }
            m.setBlurParamEx(b);
            if (shape != null) {
                // the window's surface is larger than its content by the shadow insets (popups with
                // elevation): the blur shape counts from the surface, so shift by them
                Rect in = surfaceInsets(anyView);
                if (in != null && (in.left != 0 || in.top != 0)) { shape = new RectF(shape); shape.offset(in.left, in.top); }
                m.setShapeParamEx(picker ? rectShape(shape, radius) : sheetOutline(shape, radius));
            }
            boolean on = Prefs.b(c, Prefs.WINDOW_BLUR);
            HnMaterialManager.setWindowLiquidGlassEnable(sc, on, m);
            if (on != windowLogged) { windowLogged = on; L.d("window blur " + (on ? "on" : "off") + (shape != null ? " shape=" + shape.toShortString() : " (whole window)")); }
            return true;
        } catch (Throwable t) {
            L.e("window material failed", t); // transient (surface not ready): keep glass enabled
            return false;
        }
    }

    /**
     * Window glass off (a popup window whose bubble faded out or hid: the compositor's window
     * blur ignores view alpha, so it stayed as a ghost square).
     */
    static void windowOff(View anyView) {
        try {
            SurfaceControl sc = HnMaterialManager.getSurfaceControl(anyView);
            if (sc == null || !sc.isValid()) return;
            HnLiquidGlassMaterial m = new HnLiquidGlassMaterial();
            BlurParamEx b = new BlurParamEx();                    // the call logs the material: it needs a blur
            b.setRadius(0f);
            m.setBlurParamEx(b);
            HnMaterialManager.setWindowLiquidGlassEnable(sc, false, m);
        } catch (Throwable t) {
            L.d("window off failed: " + t);
        }
    }

    private static boolean insetsLogged;

    /** WindowManager.LayoutParams.surfaceInsets of the view's window (hidden field), or null. */
    static Rect surfaceInsets(View v) {
        try {
            View r = v.getRootView();
            Object lp = r != null ? r.getLayoutParams() : null;
            if (!(lp instanceof android.view.WindowManager.LayoutParams)) return null;
            java.lang.reflect.Field f = android.view.WindowManager.LayoutParams.class.getField("surfaceInsets");
            Object o = f.get(lp);
            Rect in = o instanceof Rect ? (Rect) o : null;
            if (in != null && !insetsLogged && (in.left != 0 || in.top != 0)) { insetsLogged = true; L.d("popup surface insets " + in.toShortString()); }
            return in;
        } catch (Throwable t) {
            if (!insetsLogged) { insetsLogged = true; L.d("surface insets unreadable: " + t); }
            return null;
        }
    }

    static float bodyBlur(Context c) {
        float f = Prefs.i(c, Prefs.FROST);
        if (Prefs.b(c, Prefs.FOLLOW_SYSTEM) && SystemGlass.read(c).frosted()) f = Math.max(f, 60);
        return 4f + f * 0.76f; // 4..80
    }

    /**
     * @param rect glass shape in the view's own coordinates, or null for the whole view
     * @param touch -1 none, else EnvironmentLight touch event (0 down, 1 up)
     */
    static boolean apply(View v, Kind kind, RectF rect, float radius, boolean dark, float tx, float ty, int touch) {
        if (!plainMissing && RimLight.paints(kind, rect, radius)) try {
            float r = Math.min(radius, Math.min(rect.width(), rect.height()) / 2f), lens = plainLens(rect, r);
            HnMaterialManager.setHnMaterial(v, build(v, kind, plainShape(rect, r, lens), dark, tx, ty, touch, CURVED * r / lens, true), opt());
            RimLight.put(v, kind, rect, r, Prefs.i(v.getContext(), Prefs.EDGE) / 100f, dark);
            return true;
        } catch (Throwable t) {
            plainMissing = true;                    // this firmware has no plain corner shape: the curved one for everything
            L.e("plain corner shape failed on " + v.getClass().getSimpleName(), t);
        }
        try {
            HnMaterialManager.setHnMaterial(v, build(v, kind, rectShape(rect, radius), dark, tx, ty, touch, 1f, false), opt());
            RimLight.clear(v);
            return true;
        } catch (Throwable t) {
            L.e("material failed on " + v.getClass().getSimpleName(), t);
            return false;
        }
    }

    private static boolean plainMissing;

    /** The system measures a lens (how wide and how deep it bends) by the corner's radius, and a curved corner counts this much larger. */
    private static final float CURVED = 1.6f;

    /**
     * The radius the quick, plain corner shape is given, so its lens gets the width of the curved one: the larger one, but
     * never more than the system takes (half the piece). {@link #plainShape} scales the corner itself back to its size.
     */
    private static float plainLens(RectF rect, float radius) {
        return Math.min(radius * CURVED, Math.min(rect.width(), rect.height()) / 2f);
    }

    private static ShapeParamEx plainShape(RectF rect, float radius, float lens) {
        ShapeParamEx shape = smooth(new ShapeParamEx(ShapeParamEx.Shape.RRect, lens, rect));
        if (lens > radius) shape.setScale(radius / lens, radius / lens);
        return shape;
    }

    /** For the blur behind the keyboard's sheet: the same corners as the sheet over it. */
    private static ShapeParamEx sheetOutline(RectF rect, float radius) {
        if (!plainMissing) try {
            return smooth(new ShapeParamEx(ShapeParamEx.Shape.RRect, radius, rect));
        } catch (Throwable t) {
            plainMissing = true;
        }
        return rectShape(rect, radius);
    }

    /** One glass body with an arbitrary outline (a merged liquid drop), in the view's coordinates. */
    static boolean applyShape(View v, Kind kind, android.graphics.Path outline, boolean dark, float tx, float ty, int touch) {
        try {
            ShapeParamEx ps = new ShapeParamEx(ShapeParamEx.Shape.Path, outline);
            try { ps.setEnableAA(true); } catch (Throwable ignored) {}
            HnMaterialManager.setHnMaterial(v, build(v, kind, ps, dark, tx, ty, touch, 1f, false), opt());
            RimLight.clear(v);                      // the merged drop has the system's light
            return true;
        } catch (Throwable t) {
            L.e("shape material failed", t);
            return false;
        }
    }

    /** The system (Material You) accent, which is what Gboard's own action key uses. */
    static int accent(Context c) {
        try {
            return c.getColor(Glass.dark(c) ? android.R.color.system_accent1_300 : android.R.color.system_accent1_500);
        } catch (Throwable t) {
            return 0x3f7cff;
        }
    }

    static ShapeParamEx rectShape(RectF rect, float radius) {
        return smooth(rect != null
                ? new ShapeParamEx(ShapeParamEx.Shape.G2Rect, radius, rect)
                : new ShapeParamEx(ShapeParamEx.Shape.G2Rect, radius));
    }

    private static ShapeParamEx smooth(ShapeParamEx shape) {
        try { shape.setEnableAA(true); } catch (Throwable ignored) {}
        try { shape.setHighQualitySdfEnabled(true); } catch (Throwable ignored) {}
        return shape;
    }

    private static HnMaterialOpt opt() {
        HnMaterialOpt opt = new HnMaterialOpt();
        opt.setLayerBackdrop(true);
        opt.setClearBackground(false);
        return opt;
    }

    private static HnLiquidGlassMaterial build(View v, Kind kind, ShapeParamEx shape, boolean dark, float tx, float ty, int touch,
                                               float deeper, boolean ownLight) {
        {
            Context c = v.getContext();
            float refraction = Prefs.i(c, Prefs.REFRACTION) / 100f;
            float thickness = Prefs.i(c, Prefs.THICKNESS) / 100f;
            float depth = Prefs.i(c, Prefs.DEPTH) / 100f;
            float dispersion = Prefs.i(c, Prefs.DISPERSION) / 100f;
            float tint = Prefs.i(c, Prefs.TINT) / 100f;
            float edge = Prefs.i(c, Prefs.EDGE) / 100f;
            float frost = Prefs.i(c, Prefs.FROST) / 100f;
            if (Prefs.b(c, Prefs.FOLLOW_SYSTEM)) {
                // Settings > Display > Transparency: same slider and material as the rest of MagicOS
                SystemGlass sys = SystemGlass.read(c);
                tint *= sys.tintFactor();
                if (sys.frosted()) { refraction = 0f; dispersion = 0f; frost = Math.max(frost, 0.6f); }
            }

            HnLiquidGlassMaterial m = new HnLiquidGlassMaterial();
            m.setShapeParamEx(shape);

            BlurParamEx blur = new BlurParamEx();
            float tintScale;
            switch (kind) {
                case BODY:
                    blur.setRadius(bodyBlur(c) * 0.25f * 1.4f);
                    blur.setScale(0.25f);
                    tintScale = 1.15f;
                    break;
                case PANEL:
                    // emoji grid / toolbar panels: no key caps cover the slab, so it must be
                    // properly frosted or the app behind reads through
                    blur.setRadius(bodyBlur(c) * 0.25f * 1.9f);
                    blur.setScale(0.25f);
                    tintScale = 1.45f;
                    break;
                case POPUP:
                    // Popups float over the keys themselves: much heavier frost + tint so the
                    // letters under them don't read through (iOS does the same).
                    blur.setRadius(Math.max(32f, 14f + 30f * frost));   // floor: low frost settings let letters read through
                    tintScale = 1.9f;
                    break;
                case PICKER:
                    // long-press accent picker: the keyboard's liquid glass with a denser smoky
                    // tint (it floats over other letters), not a milky frost
                    // blur hard enough that the letters underneath dissolve (readable accents),
                    // still clear glass: blur, not a milky tint
                    // frosted: heavy blur so whatever sits behind (keys, app text) turns to soft colour
                    blur.setRadius(Math.max(120f, bodyBlur(c) * 2.4f));
                    blur.setScale(0.25f);
                    tintScale = 2.6f;
                    break;
                case SELECT:
                    blur.setRadius(1f);
                    blur.setScale(0.25f);
                    tintScale = 0f;
                    break;
                case HIGHLIGHT:
                case CHOSEN:
                case GLOW:
                    blur.setRadius(0f);
                    tintScale = 0f;
                    break;
                default:
                    blur.setRadius(1f + 6f * frost);
                    tintScale = 0.45f;
            }
            blur.setSaturation(dark ? 1.1f : 1.5f);
            blur.setSigma(2f);
            blur.setBlurMode(2);
            int a0 = Math.min(235, (int) (153 * tint * tintScale)), a1 = Math.min(200, (int) (102 * tint * tintScale));
            if (dark && kind == Kind.KEY) {
                // dark keys sit a step ABOVE the base, like iOS: a faint grey lift, not more black
                blur.setMultiMaskColors(new int[]{(Math.min(90, a0 / 2) << 24) | 0x5a5f6b, (a1 << 24) | 0x4d4d4d},
                        new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LUMINOSITY});
            } else if (dark) {
                // smoky blue-grey instead of pure black, so dark glass still reads as glass
                int smoke = 0x14161c;
                int a0d = a0 * 3 / 4;
                if ((kind == Kind.BODY || kind == Kind.PANEL) && Tint.lifted()) {
                    // over near-black (Chrome's strip under the page) dark smoke reads as a hole:
                    // a lighter grey-blue frost makes the slab look like glass again
                    smoke = 0x3a3e4a;
                    a0d = Math.min(235, a0 * 9 / 10);
                }
                blur.setMultiMaskColors(new int[]{(a0d << 24) | smoke, (a1 << 24) | 0x4d4d4d},
                        new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LUMINOSITY});
            } else {
                int milk = 0xffffff;
                blur.setMultiMaskColors(new int[]{(a0 << 24) | milk, (a1 << 24) | 0xfcfcfc},
                        new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LIGHTEN});
            }
            if (kind == Kind.SELECT) {
                // the glass mask colour came out near-black: the hue goes in the blur's tint layer
                // (the one that makes light glass white), the glass on top stays clear
                int acc = accent(c) & 0xffffff;
                blur.setMultiMaskColors(new int[]{(0xc0 << 24) | acc, 0x2effffff},
                        new BlendMode[]{BlendMode.SRC_OVER, BlendMode.SRC_OVER});
            }
            m.setBlurParamEx(blur);

            GlassParamEx g = new GlassParamEx();
            float maskScale = kind == Kind.BODY ? 1f : kind == Kind.PANEL || kind == Kind.POPUP || kind == Kind.PICKER ? 1.5f : 0.6f;
            int mask = Math.min(0xd0, (int) ((dark ? 0x80 : 0x40) * tint * maskScale));
            int maskColor = mask << 24;
            if ((kind == Kind.BODY || kind == Kind.PANEL) && dark && Tint.lifted()) maskColor = 0x26ffffff; // light frost, not a black mask
            // selection lens: a dark smoky lens on dark glass, so the white letter on it stays
            // readable even when it magnifies a white app behind
            if (kind == Kind.HIGHLIGHT) maskColor = dark ? 0x58101318 : 0x24000000;
            // selected tab / emoji category: a soft white glow on clear glass, no ring
            else if (kind == Kind.CHOSEN) maskColor = dark ? 0x59ffffff : 0x80ffffff;
            else if (kind == Kind.GLOW) maskColor = dark ? 0x66ffffff : 0x99ffffff;     // selected category chip
            else if (kind == Kind.PICKER) maskColor = dark ? 0xcc1a1d24 : 0xdcf6f7f9; // frosted: nothing behind reads through
            else if (kind == Kind.POPUP) maskColor = dark ? 0xbc101318 : 0xccf4f5f8;  // key preview: no letters read through
            // selection: accent-tinted liquid lens (magnifies what it sits on), not a solid dot
            else if (kind == Kind.SELECT) maskColor = 0;
            else if (kind == Kind.ACCENT) maskColor = (0x50 << 24) | (accent(c) & 0xffffff); // lightly tinted glass, not a solid pill
            else if (kind == Kind.KEY && dark) maskColor = (Tint.keyLift() << 24) | 0xffffff; // lifted dark key: a step above the slab
            g.setMaskColor(maskColor);
            // the slab refracts gently, keys are lenses, the selection lens magnifies hardest. A letter's bubble is
            // flat: it lies over other keys, and a lens bent their outlines into a second square round the letter
            float boost = kind == Kind.POPUP ? 0f : kind == Kind.BODY || kind == Kind.PANEL ? 0.35f : kind == Kind.HIGHLIGHT || kind == Kind.SELECT || kind == Kind.CHOSEN ? 2.2f : 1f;
            g.setRefraction(Math.min(1f, refraction * boost));
            g.setThickness(thickness);
            g.setDepth(depth * deeper);
            g.setDispersion(Math.min(1f, dispersion * boost));
            m.setGlassParamEx(g);

            if (kind == Kind.GLOW) {
                // the selected chip's glow: a bright, thick white rim
                EdgeLightParamEx e = new EdgeLightParamEx(235, 9f);
                e.setColor(0xffffffff);
                m.setEdgeLightParamEx(e);
            } else if (suppressEdge || kind == Kind.CHOSEN) {
                // CHOSEN: the tint marks the selection; a rim read as a border round it
                // seamless pieces (the strip under the keyboard): no rim, or it reads as a line
            } else if ((kind == Kind.BODY || kind == Kind.PANEL) && aiEdgeColor != 0) {
                // Rambler / AI active: Honor's renderer draws a rainbow rim around the glass
                EdgeLightParamEx e = new EdgeLightParamEx((int) aiEdgeAngle, aiEdgeThickness);
                e.setColor(aiEdgeColor);
                m.setEdgeLightParamEx(e);
            } else if (edge > 0.01f && !ownLight) {
                // Honor's own icon edge light (launcher: maxLinearRatio 1.2, spread 0.65): the lit arcs
                // fade out round the shape instead of stopping dead
                EdgeLightParamEx e = new EdgeLightParamEx(RimLight.ANGLE, RimLight.thickness(edge));
                e.setColor(RimLight.colour(edge, dark));
                edgeFalloff(e, 1.2f, 0.65f);
                m.setEdgeLightParamEx(e);
            }
            if (touch >= 0) {
                m.setEnvironmentLightParamEx(new EnvironmentLightParamEx(tx, ty, touch));
            }
            return m;
        }
    }

    private static boolean falloffMissing;
    private static java.lang.reflect.Method setMaxLinear, setSpread;

    /** EdgeLightParamEx's falloff setters (on MagicOS 11, missing from our compile stub). */
    private static void edgeFalloff(EdgeLightParamEx e, float maxLinear, float spread) {
        if (falloffMissing) return;
        try {
            if (setMaxLinear == null) {
                setMaxLinear = EdgeLightParamEx.class.getMethod("setMaxLinearRatio", float.class);
                setSpread = EdgeLightParamEx.class.getMethod("setSpreadRatio", float.class);
            }
            setMaxLinear.invoke(e, maxLinear);
            setSpread.invoke(e, spread);
        } catch (Throwable t) {
            falloffMissing = true;
            L.d("edge light falloff unavailable: " + t);
        }
    }

    /** Set around an apply() for glass that continues another piece: no edge light (no seam line). */
    static volatile boolean suppressEdge;

    static boolean aiEdgeOn() {
        return aiEdgeColor != 0;
    }

    static void clear(View v) {
        try {
            RimLight.clear(v);
            HnMaterialManager.setHnMaterial(v, (HnMaterial) null, null);
        } catch (Throwable ignored) {
        }
    }
}
