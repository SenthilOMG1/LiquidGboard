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

/** One blur pass on the graphics chip: a picture in, a softer one out, both stay in graphics memory. One thread only. Android 13+. */
final class LiveBlur {
    private final RenderNode node = new RenderNode("liquid live blur");
    private HardwareRenderer renderer;
    private ImageReader reader;
    private int width, height;
    private float sigma = -1f;

    /** The softened picture; close the image once nothing draws with it any more. */
    static final class Soft {
        final Image image;
        final Bitmap bitmap;

        Soft(Image image, Bitmap bitmap) {
            this.image = image;
            this.bitmap = bitmap;
        }

        void close() {
            bitmap.recycle();
            image.close();
        }
    }

    /** {@code sigma}: how soft, in this picture's own px. */
    Soft run(Bitmap in, float sigma) throws java.io.IOException {
        int w = in.getWidth(), h = in.getHeight();
        if (renderer == null || w != width || h != height) {
            close();
            width = w;
            height = h;
            // five: one drawn with, two that a late frame may still use, one being made, one spare
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 5,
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
        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
        Image image = reader.acquireNextImage();
        if (image == null) return null;
        image.getFence().awaitForever();
        HardwareBuffer b = image.getHardwareBuffer();
        Bitmap out = b != null ? Bitmap.wrapHardwareBuffer(b, ColorSpace.get(ColorSpace.Named.SRGB)) : null;
        if (b != null) b.close();
        if (out != null) return new Soft(image, out);
        image.close();
        return null;
    }

    void close() {
        if (renderer != null) renderer.destroy();
        if (reader != null) reader.close();
        renderer = null;
        reader = null;
    }
}
