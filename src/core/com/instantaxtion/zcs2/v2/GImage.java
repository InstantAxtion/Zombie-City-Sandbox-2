package com.instantaxtion.zcs2.v2;

/** An off-screen picture (the town's cached map). */
public interface GImage {
    int width();

    int height();

    /** Something to draw into it with. */
    Gfx gfx();

    void recycle();

    /** Replaces the picture's pixels with these (ARGB, not premultiplied; w x h, the picture's own size). */
    void setPixels(int[] argb, int w, int h);
}
