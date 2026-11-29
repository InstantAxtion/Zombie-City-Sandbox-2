package com.instantaxtion.zcs2;

/**
 * A Gfx that counts the drawing calls made through it and passes them on: what a phone's canvas would be asked to
 * do each frame (on a hardware canvas the cost of a frame is mostly in how many things are drawn, not how big).
 * Shapes are the paths, circles, lines and rectangles; batches one call for many lines or points; pictures the
 * copies of images (sprites, glows, the ground's pictures).
 */
final class CountingGfx implements Gfx {
    final Gfx g;
    long shapes, batches, pictures, texts;

    CountingGfx(Gfx g) {
        this.g = g;
    }

    void reset() {
        shapes = batches = pictures = texts = 0;
    }

    public int width() { return g.width(); }
    public int height() { return g.height(); }
    public void color(int argb) { g.color(argb); }
    public void fillRect(float x, float y, float w, float h) { shapes++; g.fillRect(x, y, w, h); }
    public void strokeRect(float x, float y, float w, float h, float lw) { shapes++; g.strokeRect(x, y, w, h, lw); }
    public void fillRoundRect(float x, float y, float w, float h, float r) { shapes++; g.fillRoundRect(x, y, w, h, r); }
    public void line(float x1, float y1, float x2, float y2, float lw) { shapes++; g.line(x1, y1, x2, y2, lw); }
    public void lines(float[] xy, int n, float lw) { batches++; g.lines(xy, n, lw); }
    public void fillCircle(float cx, float cy, float r) { shapes++; g.fillCircle(cx, cy, r); }
    public void strokeCircle(float cx, float cy, float r, float lw) { shapes++; g.strokeCircle(cx, cy, r, lw); }
    public void fillPoly(float[] xy, int n) { shapes++; g.fillPoly(xy, n); }
    public void points(float[] xy, int n, float size) { batches++; g.points(xy, n, size); }
    public void text(String s, float x, float y, float size, int align, boolean bold) { texts++; g.text(s, x, y, size, align, bold); }
    public float textWidth(String s, float size, boolean bold) { return g.textWidth(s, size, bold); }
    public void image(GImage img, float dx, float dy, float dw, float dh) { pictures++; g.image(img, dx, dy, dw, dh); }
    public void image(GImage img, float dx, float dy, float dw, float dh, float alpha) { pictures++; g.image(img, dx, dy, dw, dh, alpha); }
    public void imageRegion(GImage img, int sx, int sy, int sw, int sh, float dx, float dy, float dw, float dh) { pictures++; g.imageRegion(img, sx, sy, sw, sh, dx, dy, dw, dh); }
    public void textHalo(String s, float x, float y, float size, int align, boolean bold, int halo, float hw) { texts++; g.textHalo(s, x, y, size, align, bold, halo, hw); }
    public void save() { g.save(); }
    public void restore() { g.restore(); }
    public void translate(float x, float y) { g.translate(x, y); }
    public void scale(float s) { g.scale(s); }
    public void rotate(float r) { g.rotate(r); }
    public void clip(float x, float y, float w, float h) { g.clip(x, y, w, h); }

    String summary(int frames) {
        return String.format("draw calls a frame: %d (%d shapes, %d batches, %d pictures, %d texts)", (shapes + batches + pictures + texts) / frames,
                shapes / frames, batches / frames, pictures / frames, texts / frames);
    }
}
