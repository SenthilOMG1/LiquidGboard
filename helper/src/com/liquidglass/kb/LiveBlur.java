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

/** One blur pass on the graphics chip: a picture in, a softer one out, both stay in graphics memory. One caller at a time. Android 13+. */
final class LiveBlur {
    private final RenderNode node = new RenderNode("liquid live blur");
    private HardwareRenderer renderer;
    private ImageReader reader;
    private final int most;
    private int width, height;
    private float sigma = -1f;

    /** {@code most}: how many of its pictures there can be at the same time, the one in the making counted. */
    LiveBlur(int most) { this.most = most; }

    /** {@code sigma}: how soft, in this picture's own px. Close the softened picture once nothing draws with it any more. */
    Image run(Bitmap in, float sigma) throws java.io.IOException {
        int w = in.getWidth(), h = in.getHeight();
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
        c.drawBitmap(in, 0f, 0f, null);
        node.endRecording();
        // its own time: Android leaves out a second drawing with the same one
        renderer.createRenderRequest().setVsyncTime(System.nanoTime()).setWaitForPresent(true).syncAndDraw();
        Image image = reader.acquireNextImage();
        if (image != null) image.getFence().awaitForever();
        return image;
    }

    static Bitmap bitmap(Image image) {
        HardwareBuffer b = image.getHardwareBuffer();
        if (b == null) return null;
        Bitmap m = Bitmap.wrapHardwareBuffer(b, ColorSpace.get(ColorSpace.Named.SRGB));
        b.close();
        return m;
    }

    void close() {
        if (renderer != null) renderer.destroy();
        if (reader != null) reader.close();
        renderer = null;
        reader = null;
    }
}
