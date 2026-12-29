package com.liquidglass.kb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * The root of a settings page. It keeps what it shows as one list of drawing commands, so that the glass over the page can draw
 * that list once more ({@link OwnPage}) instead of copying the finished page off the screen.
 */
final class PageRoot extends FrameLayout {
    final int colour;
    private final RenderNode list = new RenderNode("liquid page");
    private final ViewTreeObserver.OnDrawListener draws = () -> OwnPage.draws(this);

    PageRoot(Context c, int colour) {
        super(c);
        this.colour = colour;
        setBackgroundColor(colour);
    }

    @Override protected void dispatchDraw(Canvas c) {
        if (!c.isHardwareAccelerated()) { super.dispatchDraw(c); return; }
        list.setPosition(0, 0, getWidth(), getHeight());
        RecordingCanvas r = list.beginRecording();
        try { super.dispatchDraw(r); } finally { list.endRecording(); }
        c.drawRenderNode(list);
    }

    /**
     * null when there is nothing to draw yet, or when the page has changes that are not on the screen: whoever draws the list first
     * takes them, and the page itself would go on showing the old state. {@code justDrawn}: it has drawn them this very moment.
     */
    RenderNode list(boolean justDrawn) { return list.hasDisplayList() && (justDrawn || !isDirty()) ? list : null; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnDrawListener(draws);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnDrawListener(draws);
        super.onDetachedFromWindow();
    }
}
