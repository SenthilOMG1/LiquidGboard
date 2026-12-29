package com.liquidglass.kb;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.SystemClock;

/** One blur pass on the graphics chip: something drawn, a softened picture of it out, which stays in graphics memory. One picture at a time. Android 13+. */
final class LiveBlur {
    private final RenderNode node = new RenderNode("liquid live blur");
    private HardwareRenderer renderer;
    private ImageReader reader;
    private final int most;
    private int width, height;
    private float sigma = -1f;

    /** {@code most}: how many of its pictures there can be at the same time, the one in the making counted. */
    LiveBlur(int most) { this.most = most; }

    interface Content { void draw(RecordingCanvas c); }

    /** Of a picture. Close the softened one once nothing draws with it any more. */
    Image run(Bitmap in, float sigma) throws java.io.IOException {
        begin(in.getWidth(), in.getHeight(), sigma, c -> c.drawBitmap(in, 0f, 0f, null), true);
        Image image = reader.acquireNextImage();
        if (image != null) image.getFence().awaitForever();
        return image;
    }

    /**
     * {@code sigma}: how soft, in this picture's own px. {@code wait}: until it has been handed over. Otherwise this only waits until
     * the drawing thread has taken the content over, and {@link #finish} gets the picture, on another thread. False: left out.
     */
    synchronized boolean begin(int w, int h, float sigma, Content what, boolean wait) {
        if (renderer == null || w != width || h != height) {
            close();
            width = w;
            height = h;
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, most,
                    HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
            renderer = new HardwareRenderer();
            renderer.setSurface(reader.getSurface());
            renderer.setOpaque(false);
            renderer.setContentRoot(node);
            node.setPosition(0, 0, w, h);
            this.sigma = -1f;
        }
        if (this.sigma != sigma) {
            this.sigma = sigma;
            float r = (sigma - 0.5f) / 0.57735f;                  // Android's own rule from radius to sigma, turned round
            node.setRenderEffect(r < 0.5f ? null : RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
        }
        RecordingCanvas c = node.beginRecording(w, h);
        c.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
        what.draw(c);
        node.endRecording();
        // its own time: Android leaves out a second drawing with the same one
        int done = renderer.createRenderRequest().setVsyncTime(System.nanoTime()).setWaitForPresent(wait).syncAndDraw();
        return (done & (HardwareRenderer.SYNC_FRAME_DROPPED | HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND | HardwareRenderer.SYNC_CONTEXT_IS_STOPPED)) == 0;
    }

    /** The picture that was begun; null when it has not come within {@code ms}. Every one has to be fetched. Not on the UI thread. */
    Image finish(int ms) throws java.io.IOException {
        for (long until = SystemClock.uptimeMillis() + ms; ; SystemClock.sleep(1)) {
            Image image;
            synchronized (this) {
                if (reader == null) return null;
                image = reader.acquireNextImage();
            }
            if (image != null) {
                image.getFence().awaitForever();
                return image;
            }
            if (SystemClock.uptimeMillis() > until) {
                close();                                          // it may still come, and must not be taken for the next one
                return null;
            }
        }
    }

    static Bitmap bitmap(Image image) {
        HardwareBuffer b = image.getHardwareBuffer();
        if (b == null) return null;
        Bitmap m = Bitmap.wrapHardwareBuffer(b, ColorSpace.get(ColorSpace.Named.SRGB));
        b.close();
        return m;
    }

    synchronized void close() {
        if (renderer != null) renderer.destroy();
        if (reader != null) reader.close();
        renderer = null;
        reader = null;
    }
}
