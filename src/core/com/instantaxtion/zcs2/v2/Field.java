package com.instantaxtion.zcs2.v2;

/**
 * A distance field on the 4 m grid: steps (4-neighbour) from the nearest seed, through cells a mover may enter.
 * Seeds may start at a level above 0 (a strong barricade is "farther" than a weak one). Built by a job that does a
 * fixed number of cells a step, level by level; the field in use stays the old one until the new one is done, so
 * the work is spread out and finishes on the same step everywhere.
 *
 * <p>The frontier arrays and the seed list are shared by every field (one job runs at a time), and handed in by
 * {@link Sim}; nothing is allocated once a field is made.
 */
final class Field {
    static final char INF = 65535;
    final int W, H;
    /** The field in use. */
    char[] d;
    /** The one being built. */
    char[] w;
    /** Which cells movers may enter ({@link Sim} pass bits). */
    final int mask;

    // ---- the job (only while it is the running one)
    int level, curN, curK, nextN, seedK;
    /** Budget spent on this build so far (a load replays it). */
    long spent;
    boolean started;

    Field(int W, int H, int mask) {
        this.W = W;
        this.H = H;
        this.mask = mask;
        d = new char[W * H];
        w = new char[W * H];
        java.util.Arrays.fill(d, INF);
    }

    /**
     * Starts a build from seeds (cells, levels sorted ascending, seedN of them). The shared buffers: cur, next
     * (frontiers).
     */
    void begin() {
        java.util.Arrays.fill(w, INF);
        level = 0;
        curN = curK = nextN = seedK = 0;
        spent = 0;
        started = true;
    }

    /**
     * Works up to budget cells. Returns the cells used; finished when {@link #started} turns false (the new field is
     * then in use).
     */
    int work(int budget, byte[] pass, int[] seedCell, int[] seedLvl, int seedN, int[] cur, int[] next) {
        int used = 0;
        while (used < budget) {
            if (curK >= curN) {
                // the level is done: the next frontier (plus seeds of the next level) becomes the current one
                if (nextN == 0 && seedK >= seedN) {
                    char[] t = d;
                    d = w;
                    w = t;
                    started = false;
                    spent += used;
                    return used;
                }
                if (curN > 0 || nextN > 0) level++;
                if (nextN == 0 && seedK < seedN && seedLvl[seedK] > level) level = seedLvl[seedK];
                System.arraycopy(next, 0, cur, 0, nextN);
                curN = nextN;
                curK = 0;
                nextN = 0;
                while (seedK < seedN && seedLvl[seedK] <= level) {
                    int c = seedCell[seedK++];
                    if (w[c] > level) {
                        w[c] = (char) Math.min(level, INF - 1);
                        cur[curN++] = c;
                    }
                }
                used++;
                continue;
            }
            int c = cur[curK++];
            if (w[c] != level) continue; // reached sooner by another way
            used++;
            int x = c % W, y = c / W;
            char nv = (char) Math.min(level + 1, INF - 1);
            if (x > 0) visit(c - 1, nv, pass, next);
            if (x < W - 1) visit(c + 1, nv, pass, next);
            if (y > 0) visit(c - W, nv, pass, next);
            if (y < H - 1) visit(c + W, nv, pass, next);
        }
        spent += used;
        return used;
    }

    private void visit(int n, char nv, byte[] pass, int[] next) {
        if (w[n] <= nv || (pass[n] & mask) == 0) return;
        w[n] = nv;
        next[nextN++] = n;
    }

    /** Builds it all at once (the start of a battle, loading). */
    void buildNow(byte[] pass, int[] seedCell, int[] seedLvl, int seedN, int[] cur, int[] next) {
        begin();
        while (started) work(1 << 30, pass, seedCell, seedLvl, seedN, cur, next);
    }

    // ------------------------------------------------------------------ guides' fields, cropped

    /**
     * A guide's field (a lane, a rally point, a loudspeaker) built once at Ready and kept only in the box round the
     * cells it reached within its reach: a lane, a rally point or a loudspeaker is only followed near it, and a whole
     * town's field each would not fit in a phone once the player places dozens. Outside the box it reads INF.
     */
    static final class Crop {
        final int ox, oy, cw, ch;
        final char[] d;

        Crop(int ox, int oy, int cw, int ch, char[] d) {
            this.ox = ox;
            this.oy = oy;
            this.cw = cw;
            this.ch = ch;
            this.d = d;
        }

        char at(int x, int y) {
            x -= ox;
            y -= oy;
            return x < 0 || y < 0 || x >= cw || y >= ch ? INF : d[y * cw + x];
        }
    }

    /** A whole-grid buffer for {@link #crop}, all INF (it is left all INF after each crop). */
    static char[] scratch(int W, int H) {
        char[] s = new char[W * H];
        java.util.Arrays.fill(s, INF);
        return s;
    }

    /**
     * The field from these seeds, as {@link #buildNow} makes it, out to maxLevel steps, cropped to the cells reached.
     * Every value up to maxLevel is the whole field's.
     */
    static Crop crop(int W, int H, int mask, byte[] pass, int[] seedCell, int[] seedLvl, int seedN, int[] cur, int[] next,
                     char[] s, int maxLevel) {
        int x0 = W, y0 = H, x1 = -1, y1 = -1;
        int level = 0, curN = 0, seedK = 0;
        while (true) {
            if (curN == 0 && seedK < seedN && seedLvl[seedK] > level) level = seedLvl[seedK];
            if (level > maxLevel) break;
            while (seedK < seedN && seedLvl[seedK] <= level) {
                int c = seedCell[seedK++];
                if (s[c] > level) {
                    s[c] = (char) Math.min(level, INF - 1);
                    cur[curN++] = c;
                }
            }
            if (curN == 0) break;
            int nextN = 0;
            char nv = (char) Math.min(level + 1, INF - 1);
            for (int k = 0; k < curN; k++) {
                int c = cur[k];
                if (s[c] != level) continue;
                int x = c % W, y = c / W;
                if (x < x0) x0 = x;
                if (x > x1) x1 = x;
                if (y < y0) y0 = y;
                if (y > y1) y1 = y;
                if (level == maxLevel) continue;
                if (x > 0 && s[c - 1] > nv && (pass[c - 1] & mask) != 0) { s[c - 1] = nv; next[nextN++] = c - 1; }
                if (x < W - 1 && s[c + 1] > nv && (pass[c + 1] & mask) != 0) { s[c + 1] = nv; next[nextN++] = c + 1; }
                if (y > 0 && s[c - W] > nv && (pass[c - W] & mask) != 0) { s[c - W] = nv; next[nextN++] = c - W; }
                if (y < H - 1 && s[c + W] > nv && (pass[c + W] & mask) != 0) { s[c + W] = nv; next[nextN++] = c + W; }
            }
            System.arraycopy(next, 0, cur, 0, nextN);
            curN = nextN;
            level++;
        }
        if (x1 < 0) return new Crop(0, 0, 0, 0, new char[0]);
        // every cell set was reached at maxLevel or before, so lies in the box: clearing it leaves the buffer all INF
        int cw = x1 - x0 + 1, ch = y1 - y0 + 1;
        char[] d = new char[cw * ch];
        for (int y = y0; y <= y1; y++) System.arraycopy(s, y * W + x0, d, (y - y0) * cw, cw);
        for (int y = y0; y <= y1; y++) java.util.Arrays.fill(s, y * W + x0, y * W + x1 + 1, INF);
        return new Crop(x0, y0, cw, ch, d);
    }
}
