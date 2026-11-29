package com.instantaxtion.zcs2;

/**
 * Small pictures drawn once and then copied: people in each pose, vehicles at each heading. Each sprite is a square
 * cell in an atlas page (a big GImage), found by a 64-bit key that holds everything its look depends on, so a frame
 * full of the dead is a few thousand copies out of a handful of pages rather than tens of thousands of shapes.
 *
 * The cache has a memory budget in pages. When it is full the page used longest ago is emptied and its sprites are
 * drawn again when next wanted. Nothing is allocated on a hit; a miss draws into its cell (the caller draws, through
 * the Gfx {@link #begin} returns, centred on the cell's middle).
 */
final class SpriteAtlas {
    /** A page's side in pixels, and the biggest sprite it takes (bigger ones are drawn as shapes by the caller). */
    static final int PAGE = 512, MAX = 160;
    /** The empty cell under each sprite: neighbours never bleed into each other when the copy is filtered. */
    private static final int PAD = 1;

    private final Platform pf;
    private final GImage[] pages;
    private final int[] shelfY, shelfH, shelfX, pageUsed;
    private int pageCount, clock;
    // the sprites: key, page, x, y, side; an open-addressed table from key to sprite
    private long[] key = new long[1024];
    private int[] page = new int[1024], sx = new int[1024], sy = new int[1024], sw = new int[1024], sh = new int[1024];
    /** Each sprite's anchor (the point drawn at the given place), from its top left. */
    private float[] ax = new float[1024], ay = new float[1024];
    private int n;
    private int[] table = new int[4096];
    private int[] zeros = new int[0];
    /** Counters for the benches: copies and sprites drawn since made. */
    int hits, misses, evictions;
    /** Sprites drawn by what they are (the key's low bits: people, vehicles, bodies, flames, blood). */
    final int[] drawnBy = new int[5];

    SpriteAtlas(Platform pf, int maxPages) {
        this.pf = pf;
        pages = new GImage[Math.max(1, maxPages)];
        shelfY = new int[pages.length];
        shelfH = new int[pages.length];
        shelfX = new int[pages.length];
        pageUsed = new int[pages.length];
        java.util.Arrays.fill(table, -1);
    }

    /** Pages for this heap: a few MB on a small phone, more where there's room. */
    static int pagesFor(Platform pf) {
        long mb = pf.maxMemory() >> 20;
        return mb >= 400 ? 24 : mb >= 200 ? 14 : 8;
    }

    /** Called once a frame: what's used this frame is kept longest. */
    void frame() {
        clock++;
    }

    private static int hash(long k) {
        k ^= k >>> 33;
        k *= 0xff51afd7ed558ccdL;
        k ^= k >>> 33;
        return (int) k;
    }

    /** The sprite with this key, or -1. */
    int find(long k) {
        int mask = table.length - 1;
        for (int h = hash(k) & mask; ; h = (h + 1) & mask) {
            int s = table[h];
            if (s < 0) return -1;
            if (key[s] == k) {
                pageUsed[page[s]] = clock;
                hits++;
                return s;
            }
        }
    }

    /**
     * Makes room for a new square sprite of this side (at most MAX) under this key, anchored at its middle, and
     * returns it, its cell clear; -1 if it can't be had (too big, or every page is in use this frame).
     */
    int add(long k, int size) {
        return add(k, size, size, size / 2f, size / 2f);
    }

    /** A sprite w x h (each at most MAX) anchored at (anchorX, anchorY) from its top left, as add(k, size). */
    int add(long k, int w, int h, float anchorX, float anchorY) {
        if (w > MAX || h > MAX || w < 1 || h < 1) return -1;
        int cw = w + PAD * 2, ch = h + PAD * 2;
        int p = -1;
        // a page with room on its current shelf or below it
        for (int q = 0; q < pageCount && p < 0; q++) if (fits(q, cw, ch)) p = q;
        if (p < 0 && pageCount < pages.length) {
            p = pageCount++;
            pages[p] = pf.newImage(PAGE, PAGE);
            shelfX[p] = shelfY[p] = shelfH[p] = 0;
        }
        if (p < 0) {
            // full: empty the page used longest ago, unless every page is in use this frame (more different sprites
            // in view than fit: the rest are drawn as shapes rather than each pushing out another)
            p = 0;
            for (int q = 1; q < pageCount; q++) if (pageUsed[q] - clock < pageUsed[p] - clock) p = q;
            if (pageUsed[p] == clock) return -1;
            empty(p);
        }
        if (shelfX[p] + cw > PAGE || shelfY[p] + ch > PAGE) {
            shelfY[p] += shelfH[p];
            shelfX[p] = 0;
            shelfH[p] = 0;
        }
        int x = shelfX[p], y = shelfY[p];
        shelfX[p] += cw;
        shelfH[p] = Math.max(shelfH[p], ch);
        pageUsed[p] = clock;
        if (n == key.length) {
            int m = n * 2;
            key = java.util.Arrays.copyOf(key, m);
            page = java.util.Arrays.copyOf(page, m);
            sx = java.util.Arrays.copyOf(sx, m);
            sy = java.util.Arrays.copyOf(sy, m);
            sw = java.util.Arrays.copyOf(sw, m);
            sh = java.util.Arrays.copyOf(sh, m);
            ax = java.util.Arrays.copyOf(ax, m);
            ay = java.util.Arrays.copyOf(ay, m);
        }
        int s = n++;
        key[s] = k;
        page[s] = p;
        sx[s] = x + PAD;
        sy[s] = y + PAD;
        sw[s] = w;
        sh[s] = h;
        ax[s] = anchorX;
        ay[s] = anchorY;
        if (n * 2 > table.length) rehash(table.length * 2);
        else put(s);
        misses++;
        drawnBy[(k & 1) != 0 ? 0 : (k & 6) != 0 ? (int) (k >> 1 & 3) : 4]++;
        return s;
    }

    private boolean fits(int p, int cw, int ch) {
        if (shelfX[p] + cw <= PAGE && shelfY[p] + ch <= PAGE) return true;
        return shelfY[p] + shelfH[p] + ch <= PAGE;
    }

    private void put(int s) {
        int mask = table.length - 1;
        int h = hash(key[s]) & mask;
        while (table[h] >= 0) h = (h + 1) & mask;
        table[h] = s;
    }

    private void rehash(int size) {
        table = new int[size];
        java.util.Arrays.fill(table, -1);
        for (int s = 0; s < n; s++) put(s);
    }

    /** Drops every sprite on page p and starts it again from its top. */
    private void empty(int p) {
        int m = 0;
        for (int s = 0; s < n; s++) {
            if (page[s] == p) continue;
            key[m] = key[s];
            page[m] = page[s];
            sx[m] = sx[s];
            sy[m] = sy[s];
            sw[m] = sw[s];
            sh[m] = sh[s];
            ax[m] = ax[s];
            ay[m] = ay[s];
            m++;
        }
        n = m;
        rehash(table.length);
        shelfX[p] = shelfY[p] = shelfH[p] = 0;
        // cleared once, all of it: a new cell is then clear without clearing it (a new page is clear to begin with)
        if (zeros.length < PAGE * PAGE) zeros = new int[PAGE * PAGE];
        pages[p].setPixels(zeros, PAGE, PAGE);
        evictions++;
    }

    /** Everything goes (the colours changed, memory is short). */
    void clear() {
        for (int p = 0; p < pageCount; p++) pages[p].recycle();
        java.util.Arrays.fill(pages, null);
        pageCount = 0;
        n = 0;
        java.util.Arrays.fill(table, -1);
    }

    /** A Gfx to draw sprite s with: the origin at its anchor, clipped to its cell. Call end() after. */
    Gfx begin(int s) {
        Gfx g = pages[page[s]].gfx();
        g.save();
        g.clip(sx[s], sy[s], sw[s], sh[s]);
        g.translate(sx[s] + ax[s], sy[s] + ay[s]);
        return g;
    }

    void end(Gfx g) {
        g.restore();
    }

    /** Copies sprite s with its anchor at (x, y), on whole pixels. */
    void draw(Gfx g, int s, float x, float y) {
        float x0 = Math.round(x - ax[s]), y0 = Math.round(y - ay[s]);
        g.imageRegion(pages[page[s]], sx[s], sy[s], sw[s], sh[s], x0, y0, sw[s], sh[s]);
    }

    /** Copies sprite s with its anchor at (x, y), scaled by k (through whatever turn the Gfx has). */
    void drawScaled(Gfx g, int s, float x, float y, float k) {
        g.imageRegion(pages[page[s]], sx[s], sy[s], sw[s], sh[s], x - ax[s] * k, y - ay[s] * k, sw[s] * k, sh[s] * k);
    }

    int pages() {
        return pageCount;
    }
}
