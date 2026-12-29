package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.RenderNode;

/**
 * Universal look: a piece of glass that isn't moving is drawn once into a layer on the graphics chip, and every later
 * frame only copies it. Without it Android runs the whole shader again for each piece a frame touches, also for the
 * keys nobody pressed; that is what slow phones couldn't keep up with. The picture is the same.
 */
final class StillGlass {
    private final RenderNode node = new RenderNode("liquid still glass");
    private final float[] made = new float[16];
    private int count = -1;                                  // values in made, -1 = nothing drawn yet
    private float left, top;

    StillGlass() { node.setUseCompositingLayer(true, null); }

    /** {@code now}: everything the picture depends on. True: it has to be drawn again, between begin and end. */
    boolean stale(float... now) {
        boolean same = count == now.length && node.hasDisplayList();
        for (int i = 0; same && i < now.length; i++) same = made[i] == now[i];
        if (same) return false;
        System.arraycopy(now, 0, made, 0, now.length);
        count = now.length;
        return true;
    }

    /** A canvas with the same coordinates as the one the piece belongs on. {@code area}: all it may draw on. */
    Canvas begin(RectF area) {
        left = (float) Math.floor(area.left);
        top = (float) Math.floor(area.top);
        int w = Math.max(1, (int) Math.ceil(area.right - left)), h = Math.max(1, (int) Math.ceil(area.bottom - top));
        node.setPosition(0, 0, w, h);
        Canvas c = node.beginRecording(w, h);
        c.translate(-left, -top);
        return c;
    }

    void end() { node.endRecording(); }

    /** The drawing failed halfway: don't show or keep it. */
    void drop() {
        count = -1;
        node.discardDisplayList();
    }

    void draw(Canvas c) {
        int saved = c.save();
        c.translate(left, top);
        c.drawRenderNode(node);
        c.restoreToCount(saved);
    }
}
