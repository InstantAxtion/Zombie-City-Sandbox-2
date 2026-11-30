package com.instantaxtion.zcs2;

/**
 * A layer of big scaled pictures (the ground, the dark of the places with no power) kept as one picture the size of
 * the screen while nothing about it changes: on a software canvas scaling a picture over the whole screen is most of a
 * frame, and copying one at its own size a small part of it. Drawing goes through {@link #begin} (a Gfx that writes
 * the pictures down) and {@link #end}: the first frame they are the same as the last (and the pictures' generation
 * too), they're drawn once into the kept picture; from then on that is copied. Anything but pictures drawn through it
 * is passed straight on and the layer isn't kept. Off (the default, and on a phone's hardware canvas, where scaling is
 * nearly free and a screen-sized bitmap would only cost memory) it draws straight through.
 */
final class StillLayer implements Gfx {
    private final Platform pf;
    private Gfx g;
    /** This frame's pictures and the last frame's: each its picture and x, y, w, h, alpha, region (sx, sy, sw, sh or -1). */
    private GImage[] img = new GImage[32], lastImg = new GImage[32];
    private float[] r = new float[32 * 9], lastR = new float[32 * 9];
    private int n, lastN = -1;
    private long gen, lastGen;
    private int bg;
    private boolean opaque, through, foreign;
    private GImage kept;
    private boolean keptGood;
    private int[] zeros;
    /** Frames drawn from the kept picture, and drawn again into it (for the benches). */
    int copies, redraws;

    StillLayer(Platform pf) {
        this.pf = pf;
    }

    /**
     * Starts the layer over g. opaque: what's drawn covers the screen over bg (filled first); else it's laid over
     * what's there. gen: changes whenever any of the pictures' contents may have. on: false draws straight through.
     */
    Gfx begin(Gfx g, boolean on, boolean opaque, int bg, long gen) {
        this.g = g;
        this.opaque = opaque;
        this.bg = bg;
        this.gen = gen;
        through = !on;
        foreign = false;
        n = 0;
        if (through) drop();
        return through ? g : this;
    }

    /** Draws the layer (alpha: the whole layer faded, for one laid over; drawing straight through, it isn't applied). */
    void end(float alpha) {
        if (through) return;
        int W = g.width(), H = g.height();
        boolean stable = !foreign && n == lastN && gen == lastGen && sameAsLast();
        if (!stable || kept == null || kept.width() != W || kept.height() != H) keptGood = false;
        if (!stable) {
            // changing: drawn straight, and remembered to compare with the next frame
            if (!foreign) replay(g);
            remember();
            return;
        }
        if (!keptGood) {
            if (kept == null || kept.width() != W || kept.height() != H) {
                if (kept != null) kept.recycle();
                kept = pf.newImage(W, H);
                zeros = null;
            } else if (!opaque) {
                if (zeros == null) zeros = new int[W * H];
                kept.setPixels(zeros, W, H);
            }
            Gfx kg = kept.gfx();
            if (opaque) {
                kg.color(bg);
                kg.fillRect(0, 0, W, H);
            }
            replay(kg);
            keptGood = true;
            redraws++;
        } else copies++;
        remember();
        if (alpha >= 1) g.imageRegion(kept, 0, 0, W, H, 0, 0, W, H);
        else g.image(kept, 0, 0, W, H, alpha);
    }

    private boolean sameAsLast() {
        for (int i = 0; i < n; i++) {
            if (img[i] != lastImg[i]) return false;
            for (int k = 0; k < 9; k++) if (r[i * 9 + k] != lastR[i * 9 + k]) return false;
        }
        return true;
    }

    private void remember() {
        GImage[] ti = lastImg;
        lastImg = img;
        img = ti;
        float[] tr = lastR;
        lastR = r;
        r = tr;
        lastN = foreign ? -1 : n;
        lastGen = gen;
        for (int i = 0; i < n; i++) img[i] = null;
    }

    private void replay(Gfx to) {
        for (int i = 0; i < n; i++) {
            float[] q = r;
            int o = i * 9;
            if (q[o + 5] >= 0) to.imageRegion(img[i], (int) q[o + 5], (int) q[o + 6], (int) q[o + 7], (int) q[o + 8], q[o], q[o + 1], q[o + 2], q[o + 3]);
            else if (q[o + 4] >= 1) to.image(img[i], q[o], q[o + 1], q[o + 2], q[o + 3]);
            else to.image(img[i], q[o], q[o + 1], q[o + 2], q[o + 3], q[o + 4]);
        }
    }

    /** Lets the kept picture go (the layer off, or the view put away). */
    void drop() {
        if (kept != null) kept.recycle();
        kept = null;
        keptGood = false;
        zeros = null;
        lastN = -1;
    }

    private void add(GImage im, float x, float y, float w, float h, float a, int sx, int sy, int sw, int sh) {
        if (foreign) {
            // already passing through: keep the order
            if (sx >= 0) g.imageRegion(im, sx, sy, sw, sh, x, y, w, h);
            else if (a >= 1) g.image(im, x, y, w, h);
            else g.image(im, x, y, w, h, a);
            return;
        }
        if (n == img.length) {
            img = java.util.Arrays.copyOf(img, n * 2);
            lastImg = java.util.Arrays.copyOf(lastImg, n * 2);
            r = java.util.Arrays.copyOf(r, n * 18);
            lastR = java.util.Arrays.copyOf(lastR, n * 18);
        }
        int o = n * 9;
        img[n] = im;
        r[o] = x;
        r[o + 1] = y;
        r[o + 2] = w;
        r[o + 3] = h;
        r[o + 4] = a;
        r[o + 5] = sx;
        r[o + 6] = sy;
        r[o + 7] = sw;
        r[o + 8] = sh;
        n++;
    }

    /** Something other than a picture: what's written down is drawn now, and the rest passes straight on. */
    private Gfx pass() {
        if (!foreign) {
            replay(g);
            foreign = true;
            keptGood = false;
        }
        return g;
    }

    public int width() { return g.width(); }
    public int height() { return g.height(); }
    public void image(GImage i, float x, float y, float w, float h) { add(i, x, y, w, h, 1, -1, 0, 0, 0); }
    public void image(GImage i, float x, float y, float w, float h, float a) { if (a > 0) add(i, x, y, w, h, Math.min(1, a), -1, 0, 0, 0); }
    public void imageRegion(GImage i, int sx, int sy, int sw, int sh, float x, float y, float w, float h) { add(i, x, y, w, h, 1, sx, sy, sw, sh); }
    public void color(int argb) { pass().color(argb); }
    public void fillRect(float x, float y, float w, float h) { pass().fillRect(x, y, w, h); }
    public void strokeRect(float x, float y, float w, float h, float lw) { pass().strokeRect(x, y, w, h, lw); }
    public void fillRoundRect(float x, float y, float w, float h, float rr) { pass().fillRoundRect(x, y, w, h, rr); }
    public void line(float x1, float y1, float x2, float y2, float lw) { pass().line(x1, y1, x2, y2, lw); }
    public void lines(float[] xy, int k, float lw) { pass().lines(xy, k, lw); }
    public void fillCircle(float cx, float cy, float rr) { pass().fillCircle(cx, cy, rr); }
    public void strokeCircle(float cx, float cy, float rr, float lw) { pass().strokeCircle(cx, cy, rr, lw); }
    public void fillPoly(float[] xy, int k) { pass().fillPoly(xy, k); }
    public void points(float[] xy, int k, float size) { pass().points(xy, k, size); }
    public void text(String s, float x, float y, float size, int align, boolean bold) { pass().text(s, x, y, size, align, bold); }
    public float textWidth(String s, float size, boolean bold) { return g.textWidth(s, size, bold); }
    public void textHalo(String s, float x, float y, float size, int align, boolean bold, int halo, float hw) { pass().textHalo(s, x, y, size, align, bold, halo, hw); }
    public void save() { pass().save(); }
    public void restore() { pass().restore(); }
    public void translate(float x, float y) { pass().translate(x, y); }
    public void scale(float s) { pass().scale(s); }
    public void rotate(float rad) { pass().rotate(rad); }
    public void clip(float x, float y, float w, float h) { pass().clip(x, y, w, h); }
}
