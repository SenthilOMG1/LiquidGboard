package com.liquidglass.kb;

import android.content.Context;
import android.view.View;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/** Detached and hidden windows also reset blur through their normal view callbacks. */
final class UniversalSurface implements View.OnAttachStateChangeListener {
    private static final int TAG_BLUR_LISTENER = 0x6c6b005b;
    private static final int TAG_WATCHER = 0x6c6b0059;

    private final Object viewRoot;
    private final Method remove;
    private final Object callback;

    static void watch(View view) {
        View decor = view.getRootView();
        if (!decor.isAttachedToWindow()) return;
        watchBlurState(decor);
        if (decor.getTag(TAG_WATCHER) != null) return;
        try {
            UniversalSurface watcher = new UniversalSurface(decor);
            decor.setTag(TAG_WATCHER, watcher);
            decor.addOnAttachStateChangeListener(watcher);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // Some Android builds restrict the surface callback. Keep the visibility fallback.
            decor.setTag(TAG_WATCHER, Boolean.FALSE);
            L.d("window surface callback unavailable: " + e);
        }
    }

    private static void watchBlurState(View decor) {
        if (decor.getTag(TAG_BLUR_LISTENER) != null) return;
        try {
            WindowManager wm = (WindowManager) decor.getContext().getSystemService(Context.WINDOW_SERVICE);
            // Android calls this once right away with the current state: that first call changes nothing.
            // A real change (battery saver, developer option) resets every blur, panel keys included, so
            // each drawable picks its recipe for the new state instead of keeping its old one.
            final Boolean[] last = {null};
            Consumer<Boolean> listener = enabled -> {
                Boolean before = last[0];
                last[0] = enabled;
                if (before == null || before.equals(enabled) || HonorGlass.available()) return;
                GlassWindow.resetSurfaceBlur(decor, true);
            };
            wm.addCrossWindowBlurEnabledListener(decor.getContext().getMainExecutor(), listener);
            decor.setTag(TAG_BLUR_LISTENER, Boolean.TRUE);
            decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}

                @Override public void onViewDetachedFromWindow(View v) {
                    wm.removeCrossWindowBlurEnabledListener(listener);
                    v.removeOnAttachStateChangeListener(this);
                    v.setTag(TAG_BLUR_LISTENER, null);
                }
            });
        } catch (RuntimeException | LinkageError e) {
            decor.setTag(TAG_BLUR_LISTENER, Boolean.FALSE);
            L.d("cross-window blur listener unavailable: " + e);
        }
    }

    private UniversalSurface(View decor) throws ReflectiveOperationException {
        viewRoot = View.class.getMethod("getViewRootImpl").invoke(decor);
        if (viewRoot == null) throw new IllegalStateException("window root unavailable");
        Class<?> type = Class.forName("android.view.ViewRootImpl$SurfaceChangedCallback");
        remove = viewRoot.getClass().getMethod("removeSurfaceChangedCallback", type);
        callback = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "surfaceCreated":
                case "surfaceReplaced":
                    try {
                        if (!HonorGlass.available()) GlassWindow.resetSurfaceBlur(decor);
                    } catch (RuntimeException e) { L.e("surface blur reset", e); }
                    return null;
                case "equals": return proxy == args[0];
                case "hashCode": return System.identityHashCode(proxy);
                case "toString": return "LiquidGboard surface callback";
                default: return null;
            }
        });
        viewRoot.getClass().getMethod("addSurfaceChangedCallback", type).invoke(viewRoot, callback);
    }

    @Override public void onViewAttachedToWindow(View v) {}

    @Override public void onViewDetachedFromWindow(View v) {
        try {
            remove.invoke(viewRoot, callback);
        } catch (ReflectiveOperationException | RuntimeException e) {
            L.e("surface callback detach", e);
        }
        v.removeOnAttachStateChangeListener(this);
        v.setTag(TAG_WATCHER, null);
    }
}
