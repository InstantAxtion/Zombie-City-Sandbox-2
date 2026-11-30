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
}
