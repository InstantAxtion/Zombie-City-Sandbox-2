package com.instantaxtion.zcs2;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import com.instantaxtion.zcs2.v2.GImage;
import com.instantaxtion.zcs2.v2.Gfx;

/** An off-screen picture (a map tile) as an Android Bitmap; opaque ones use 16 bits a pixel, half the memory. */
final class AndroidImage implements GImage {
    Bitmap bitmap;
    private final AndroidGfx gfx = new AndroidGfx();

    AndroidImage(int w, int h, boolean opaque) {
        bitmap = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), opaque ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888);
    }

    public int width() { return bitmap != null ? bitmap.getWidth() : 1; }
    public int height() { return bitmap != null ? bitmap.getHeight() : 1; }

    public Gfx gfx() {
        return gfx.set(new Canvas(bitmap), bitmap.getWidth(), bitmap.getHeight());
    }

    public void setPixels(int[] argb, int w, int h) {
        if (bitmap != null && !bitmap.isRecycled()) bitmap.setPixels(argb, 0, w, 0, 0, w, h);
    }

    public void recycle() {
        // the hardware renderer may still be drawing it this frame: the garbage collector frees it
        bitmap = null;
    }
}
