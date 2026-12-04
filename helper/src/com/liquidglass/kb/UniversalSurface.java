package com.liquidglass.kb;

import android.view.View;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Detached and hidden windows also reset blur through their normal view callbacks. */
final class UniversalSurface implements View.OnAttachStateChangeListener {
    private static final int TAG_WATCHER = 0x6c6b0059;

    private final Object viewRoot;
    private final Method remove;
    private final Object callback;

    static void watch(View view) {
        View decor = view.getRootView();
        if (!decor.isAttachedToWindow() || decor.getTag(TAG_WATCHER) != null) return;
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
