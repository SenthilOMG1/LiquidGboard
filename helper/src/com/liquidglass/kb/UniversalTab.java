package com.liquidglass.kb;

import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;

/** Keeps the expression tab's selection lens in sync with Gboard's selection state. */
final class UniversalTab implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private static final int TAG_LISTENER = 0x6c6b005c;

    private final View tab;
    private ViewTreeObserver observer;
    private Drawable stock;
    private GlassCaps.KeyDrawable lens;

    private UniversalTab(View tab) {
        this.tab = tab;
    }

    static void attach(View tab) {
        if (tab.getTag(TAG_LISTENER) != null) return;
        UniversalTab selection = new UniversalTab(tab);
        tab.setTag(TAG_LISTENER, selection);
        tab.addOnAttachStateChangeListener(selection);
        if (tab.isAttachedToWindow()) selection.onViewAttachedToWindow(tab);
    }

    @Override public void onViewAttachedToWindow(View view) {
        observer = view.getViewTreeObserver();
        observer.addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        observer = null;
        clear();
    }

    @Override public boolean onPreDraw() {
        if (!tab.isShown() || tab.getWidth() <= 0 || tab.getHeight() <= 0
                || !(tab.isSelected() || tab.isActivated()) || HonorGlass.available()
                || !Prefs.b(tab.getContext(), Prefs.GLASS_ON)) {
            clear();
            return true;
        }
        Drawable current = tab.getBackground();
        if (lens == null || current != lens) stock = current;
        boolean dark = Glass.dark(tab.getContext());
        float dp = tab.getResources().getDisplayMetrics().density;
        float horizontal = tab.getWidth() * 0.09f;
        float vertical = tab.getHeight() * 0.054f;
        RectF shape = new RectF(horizontal, vertical, tab.getWidth() - horizontal, tab.getHeight() - vertical);
        if (lens == null || lens.dark != dark || lens.dp != dp) {
            lens = GlassCaps.KeyDrawable.pill(tab, dark, dp, shape);
            lens.accent = 0x33ffffff;
        } else lens.setPill(shape);
        if (tab.getBackground() != lens) tab.setBackground(lens);
        return true;
    }

    private void clear() {
        if (lens != null && tab.getBackground() == lens) tab.setBackground(stock);
        lens = null;
        stock = null;
    }
}
