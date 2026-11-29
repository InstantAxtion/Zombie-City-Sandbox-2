package com.instantaxtion.zcs2;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Makes one street-level chunk (64x64 tiles, the same square as a sector) of a real-scale map from the coarse national
 * layer, on demand: terrain from the coarse cover with tile-level detail, rivers and lakes, every road edge bucketed
 * into the chunk (at its width, as a bridge over water) and the railways, the large sites' rectangle operations, the
 * national buildings and facility blocks that touch it, then each lattice block filled by its district type and
 * density, farmsteads in the fields, doors, navigation cells, and the sector's residents shared out exactly.
 * <p>
 * generate() is a pure function of (nation, cx, cy): every random choice comes from a hash of the seed and a position
 * (a block's own stream is seeded by its corner), nothing is shared between calls, and the only state kept is a
 * read-only index of the nation built once. So any thread, in any order, makes the same bytes.
 * Floating point is plain float arithmetic and StrictMath (Java's float maths is strict on every VM we run on).
 */
public final class ChunkGen {
    private static final int S = Chunk.SIZE, AREA = Chunk.AREA;
    private static final int G = 16, GM = 6; // the local coarse-cell window: the chunk's 4 cells and 6 more each side

    // ------------------------------------------------------------------ the nation's index (built once, read-only)

    /** Per nation: the things that aren't already bucketed by chunk, as sorted (chunk << 32 | item) lists. */
    static final class Index {
        long[] rivers, rails, nats, ops, facs;
        float[] riverHalf; // per river: half its width in tiles
        Noise jitX, jitY, wob, trees;
    }

    private static final Map<Nation, Index> INDEX = new WeakHashMap<Nation, Index>();

    static Index index(Nation n) {
        synchronized (INDEX) {
            Index ix = INDEX.get(n);
            if (ix == null) {
                ix = build(n);
                INDEX.put(n, ix);
            }
            return ix;
        }
    }

    private static final class Pairs {
        long[] a = new long[1024];
        int n;
        final int sw;

        Pairs(int sw) {
            this.sw = sw;
        }

        /** Adds item to every chunk the tile rectangle touches. */
        void rect(float x0, float y0, float x1, float y1, int item) {
            int cx0 = clamp((int) StrictMath.floor(x0 / S), 0, sw - 1), cx1 = clamp((int) StrictMath.floor(x1 / S), 0, sw - 1);
            int cy0 = clamp((int) StrictMath.floor(y0 / S), 0, sw - 1), cy1 = clamp((int) StrictMath.floor(y1 / S), 0, sw - 1);
            for (int cy = cy0; cy <= cy1; cy++)
                for (int cx = cx0; cx <= cx1; cx++) {
                    if (n == a.length) a = Arrays.copyOf(a, n * 2);
                    a[n++] = ((long) (cy * sw + cx) << 32) | (item & 0xFFFFFFFFL);
                }
        }

        long[] done() {
            long[] out = Arrays.copyOf(a, n);
            Arrays.sort(out);
            return out;
        }
    }

    private static Index build(Nation n) {
        Index ix = new Index();
        int sw = n.sw;
        Pairs p = new Pairs(sw);
        ix.riverHalf = new float[n.rivers.size()];
        for (int r = 0; r < n.rivers.size(); r++) {
            float[] pts = n.rivers.get(r);
            float h = n.riverWidth.get(r) / 2;
            ix.riverHalf[r] = h;
            float m = h + 4 + 16 + GM * Nation.CELL + 8; // as far as the corridor test in terrain() reaches
            for (int i = 0; i + 3 < pts.length; i += 2)
                p.rect(StrictMath.min(pts[i], pts[i + 2]) - m, StrictMath.min(pts[i + 1], pts[i + 3]) - m,
                        StrictMath.max(pts[i], pts[i + 2]) + m, StrictMath.max(pts[i + 1], pts[i + 3]) + m, r << 20 | i / 2);
        }
        ix.rivers = p.done();
        p = new Pairs(sw);
        RoadGraph rl = n.rails;
        for (int e = 0; e < rl.edgeCount; e++) {
            float ax = rl.nx[rl.ea[e]] / 16, ay = rl.ny[rl.ea[e]] / 16, bx = rl.nx[rl.eb[e]] / 16, by = rl.ny[rl.eb[e]] / 16;
            float m = RAIL_VERGE / 16 + 2; // as far as the corridor reaches
            p.rect(StrictMath.min(ax, bx) - m, StrictMath.min(ay, by) - m, StrictMath.max(ax, bx) + m, StrictMath.max(ay, by) + m, e);
        }
        ix.rails = p.done();
        p = new Pairs(sw);
        for (int b = 0; b < n.bCount; b++) p.rect(n.bx[b], n.by[b], n.bx[b] + n.bw[b] - 1, n.by[b] + n.bh[b] - 1, b);
        ix.nats = p.done();
        p = new Pairs(sw);
        for (int o = 0; o < n.siteOpCount; o++) {
            int k = o * Nation.OP_INTS;
            p.rect(n.siteOps[k + 2], n.siteOps[k + 3], n.siteOps[k + 4], n.siteOps[k + 5], o);
        }
        ix.ops = p.done();
        p = new Pairs(sw);
        for (Region.Facility f : n.facilities)
            if (latticeFacility(n, f)) p.rect(f.bx0, f.by0, f.bx1, f.by1, f.id);
        ix.facs = p.done();
        ix.jitX = new Noise(n.seed + 0xC401);
        ix.jitY = new Noise(n.seed + 0xC402);
        ix.wob = new Noise(n.seed + 0xC403);
        ix.trees = new Noise(n.seed + 0xC404);
        return ix;
    }

    /** A facility on a lattice block of a town (not a site's own facility). */
    static boolean latticeFacility(Nation n, Region.Facility f) {
        if (f.settlement < 0 || f.bx1 <= f.bx0) return false;
        int k = n.settlements.get(f.settlement).kind;
        return k == Region.S_CITY || k == Region.S_TOWN || k == Region.S_VILLAGE;
    }

    /** The first position in sorted list a whose chunk is c (or where it would be). */
    static int first(long[] a, int c) {
        long key = (long) c << 32;
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < key) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    // ------------------------------------------------------------------ one chunk

    private final Nation n;
    private final Index ix;
    private final Chunk c;
    private final int cx, cy, X0, Y0, sec, kindOfSet;
    private final long seed;
    private final byte[] t;
    private final short[] bld;
    private final boolean[] wet = new boolean[AREA];
    private final byte[] mark = new byte[AREA]; // road marks: 1 street or avenue, 2 highway, 4 rail, 8 highway verge, 16 rail corridor
    private final boolean capital;

    private ChunkGen(Nation n, Index ix, int cx, int cy) {
        this.n = n;
        this.ix = ix;
        this.cx = cx;
        this.cy = cy;
        X0 = cx * S;
        Y0 = cy * S;
        sec = cy * n.sw + cx;
        seed = n.seed;
        c = new Chunk(cx, cy, sec, 64);
        t = c.tile;
        bld = c.bld;
        int set = n.secSettlement[sec];
        c.settlement = set;
        c.district = n.district[sec];
        c.density = n.density[sec];
        kindOfSet = set >= 0 ? n.settlements.get(set).kind : -1;
        capital = set >= 0 && n.settlements.get(set).capital;
    }

    /** The chunk at (cx, cy) in the nation's chunk grid (the same grid as its sectors). */
    public static Chunk generate(Nation n, int cx, int cy) {
        return generate(n, cx, cy, null);
    }

    /** The same, also copying which tiles are water (after rivers, before roads and buildings) into wetOut (tests). */
    static Chunk generate(Nation n, int cx, int cy, boolean[] wetOut) {
        if (cx < 0 || cy < 0 || cx >= n.sw || cy >= n.sw) throw new IllegalArgumentException("chunk " + cx + "," + cy + " off the map");
        ChunkGen g = new ChunkGen(n, index(n), cx, cy);
        g.terrain();
        g.rivers();
        if (wetOut != null) System.arraycopy(g.wet, 0, wetOut, 0, AREA);
        g.roadsAndRails();
        g.sites();
        g.facilityGround();
        g.nationalBuildings();
        g.blocks();
        g.farms();
        g.residents();
        g.doors();
        g.nav();
        g.c.trim();
        return g.c;
    }

    // ------------------------------------------------------------------ 1. terrain

    private void terrain() {
        int CX0 = cx * 4 - GM, CY0 = cy * 4 - GM;
        byte[] cov = new byte[G * G];
        boolean[] cwet = new boolean[G * G], corr = new boolean[G * G], sea = new boolean[G * G];
        for (int j = 0; j < G; j++)
            for (int i = 0; i < G; i++) {
                int k = n.coverAt((CX0 + i) * Nation.CELL, (CY0 + j) * Nation.CELL);
                cov[j * G + i] = (byte) k;
                cwet[j * G + i] = Nation.wet(k);
            }
        // river-carved cells: the coarse layer marks whole cells wet along a river, wider than the river itself;
        // those become land again (the river is drawn at its own width next) unless open water lies beside them
        long[] rv = ix.rivers;
        for (int p = first(rv, sec); p < rv.length && (int) (rv[p] >>> 32) == sec; p++) {
            int r = (int) (rv[p] >>> 20) & 0x7FF, seg = (int) rv[p] & 0xFFFFF;
            float[] pts = n.rivers.get(r);
            float ax = pts[seg * 2], ay = pts[seg * 2 + 1], bx = pts[seg * 2 + 2], by = pts[seg * 2 + 3];
            float lim = ix.riverHalf[r] + 4 + 16;
            for (int j = 0; j < G; j++)
                for (int i = 0; i < G; i++) {
                    int q = j * G + i;
                    if (!cwet[q] || corr[q]) continue;
                    if (segDist2((CX0 + i) * 16 + 8, (CY0 + j) * 16 + 8, ax, ay, bx, by) < lim * lim) corr[q] = true;
                }
        }
        for (int q = 0; q < G * G; q++) sea[q] = cwet[q] && (cov[q] == Nation.C_DEEP || !corr[q]);
        float[] K = new float[G * G], D = new float[G * G];
        byte[] dry = new byte[G * G];
        for (int j = 0; j < G; j++)
            for (int i = 0; i < G; i++) {
                int q = j * G + i;
                boolean keep = sea[q];
                if (cwet[q] && !keep)
                    for (int dj = -2; dj <= 2 && !keep; dj++)
                        for (int di = -2; di <= 2 && !keep; di++) {
                            int ii = i + di, jj = j + dj;
                            if (ii >= 0 && jj >= 0 && ii < G && jj < G && sea[jj * G + ii]) keep = true;
                        }
                K[q] = keep ? 1 : 0;
                D[q] = keep && cov[q] == Nation.C_DEEP ? 1 : 0;
                byte d = cov[q];
                if (cwet[q]) {
                    d = Nation.C_GRASS;
                    for (int dj = -1; dj <= 1; dj++)
                        for (int di = -1; di <= 1; di++) {
                            int ii = i + di, jj = j + dj;
                            if (ii < 0 || jj < 0 || ii >= G || jj >= G || cwet[jj * G + ii]) continue;
                            int k2 = cov[jj * G + ii];
                            if (k2 != Nation.C_ROCK && d == Nation.C_GRASS) d = (byte) k2;
                        }
                }
                dry[q] = d;
            }
        K = softWater(K, G);
        D = softWater(D, G);
        // noise on a 4-tile lattice (global positions, so neighbouring chunks agree), bilinear between
        int L = S / 4 + 1;
        float[] jx = new float[L * L], jy = new float[L * L], wn = new float[L * L];
        for (int j = 0; j < L; j++)
            for (int i = 0; i < L; i++) {
                float x = X0 + i * 4, y = Y0 + j * 4;
                // two octaves, so the edges between kinds of land wander both close up and over a few hundred metres
                jx[j * L + i] = ix.jitX.value(x / 11f, y / 11f) * 7 + ix.jitX.value(x / 29f + 70, y / 29f) * 9;
                jy[j * L + i] = ix.jitY.value(x / 11f, y / 11f) * 7 + ix.jitY.value(x / 29f + 70, y / 29f) * 9;
                wn[j * L + i] = ix.wob.value(x / 9f, y / 9f) * 0.6f + ix.wob.value(x / 3.1f + 40, y / 3.1f) * 0.25f;
            }
        long fs = seed ^ 0xF1E1D5L;
        for (int y = 0; y < S; y++) {
            int ly = y >> 2;
            float fy = (y & 3) / 4f;
            float cyf = (y + 0.5f) / 16 + (GM - 0.5f);
            int cj = (int) cyf;
            float ay = cyf - cj;
            int ty = Y0 + y;
            for (int x = 0; x < S; x++) {
                int lx = x >> 2;
                float fx = (x & 3) / 4f;
                int a = ly * L + lx;
                float nw = lerp2(wn[a], wn[a + 1], wn[a + L], wn[a + L + 1], fx, fy);
                float cxf = (x + 0.5f) / 16 + (GM - 0.5f);
                int ci = (int) cxf;
                float ax = cxf - ci;
                int q = cj * G + ci;
                float kw = smooth(K, G, q, ax, ay);
                int i = y * S + x, tx = X0 + x;
                if (kw > 0 && kw + nw * 0.35f > 0.5f) {
                    float kd = smooth(D, G, q, ax, ay);
                    t[i] = kd + nw * 0.35f > 0.5f ? Tile.DEEP : Tile.WATER;
                    continue;
                }
                // land: the cover of the cell under a jittered point, so edges between kinds wander
                float jxv = lerp2(jx[a], jx[a + 1], jx[a + L], jx[a + L + 1], fx, fy);
                float jyv = lerp2(jy[a], jy[a + 1], jy[a + L], jy[a + L + 1], fx, fy);
                int si = clamp(ifloor((x + jxv) / 16) + GM, 0, G - 1), sj = clamp(ifloor((y + jyv) / 16) + GM, 0, G - 1);
                int k = dry[sj * G + si];
                t[i] = landTile(k, tx, ty, fs);
            }
        }
    }

    private static final int[] BINOM = {1, 4, 6, 4, 1};

    /**
     * The coarse water (1 wet, 0 dry, a w-wide grid) blurred over 5 x 5 cells, so a coast at a shallow slant is one
     * line rather than a stair of whole cells; a wet cell stays at least 0.65 and a dry one at most 0.35, so every
     * cell's middle stays what it was. In 255ths, as NationPainter keeps it. Cells within two of the grid's edge are kept.
     */
    static float[] softWater(float[] k, int w) {
        float[] o = k.clone();
        for (int y = 2; y < w - 2; y++)
            for (int x = 2; x < w - 2; x++) o[y * w + x] = softCell(k, w, y * w + x);
        return o;
    }

    static float softCell(float[] k, int w, int q) {
        int s = 0;
        for (int j = -2; j <= 2; j++)
            for (int i = -2; i <= 2; i++) if (k[q + j * w + i] != 0) s += BINOM[i + 2] * BINOM[j + 2];
        s = k[q] != 0 ? Math.max(s, 166) : Math.min(s, 90);
        return Math.min(255, s) / 255f;
    }

    /**
     * The water share between coarse cells q (top-left of the four round the point) and its neighbours, at (ax, ay)
     * across them: Catmull-Rom over the 4 x 4 cells round, so a coast running at a slant is a smooth line, not the
     * steps of a bilinear blend (the cells' own values are kept: 1 at a wet cell's middle, 0 at a dry one's).
     * k is a w-wide grid with a cell on every side of the four.
     */
    static float smooth(float[] k, int w, int q, float ax, float ay) {
        float a = k[q], b = k[q + 1], c = k[q + w], d = k[q + w + 1];
        if (a == b && a == c && a == d) {
            // (all four alike: the ring round them decides whether there's a curve to follow at all)
            boolean same = true;
            for (int j = -1; j <= 2 && same; j++)
                for (int i = -1; i <= 2; i++)
                    if (k[q + j * w + i] != a) {
                        same = false;
                        break;
                    }
            if (same) return a;
        }
        float wx0 = ((-0.5f * ax + 1) * ax - 0.5f) * ax, wx1 = (1.5f * ax - 2.5f) * ax * ax + 1, wx2 = ((-1.5f * ax + 2) * ax + 0.5f) * ax, wx3 = (0.5f * ax - 0.5f) * ax * ax;
        float wy0 = ((-0.5f * ay + 1) * ay - 0.5f) * ay, wy1 = (1.5f * ay - 2.5f) * ay * ay + 1, wy2 = ((-1.5f * ay + 2) * ay + 0.5f) * ay, wy3 = (0.5f * ay - 0.5f) * ay * ay;
        float v = 0;
        for (int j = -1; j <= 2; j++) {
            int r = q + j * w;
            float row = k[r - 1] * wx0 + k[r] * wx1 + k[r + 1] * wx2 + k[r + 2] * wx3;
            v += row * (j == -1 ? wy0 : j == 0 ? wy1 : j == 1 ? wy2 : wy3);
        }
        return Math.max(0, Math.min(1, v));
    }

    private static float lerp2(float a, float b, float c2, float d, float fx, float fy) {
        float top = a + (b - a) * fx, bot = c2 + (d - c2) * fx;
        return top + (bot - top) * fy;
    }

    private final Fields fields = FIELDS.get();

    private byte landTile(int k, int tx, int ty, long fs) {
        if (k == Nation.C_FARM) return farmTile(fields, seed, tx, ty);
        float clump = k == Nation.C_GRASS || k == Nation.C_PARK || k == Nation.C_FOREST ? ix.trees.value(tx / 5f, ty / 5f) : 0;
        return land(n, ix, k, tx, ty, clump);
    }

    /**
     * The tile land of cover k becomes at (tx, ty), the tree clumps' noise there given: as the biome has it. The
     * temperate land's grass, woods and fields; the desert's sand with scrub, oases of trees for its woods; the swamp's
     * marsh with pools, swamp forest standing in water; the frozen north as the temperate land (its colours are snow).
     * NationPainter paints the same tiles from far.
     */
    static byte land(Nation n, Index ix, int k, int tx, int ty, float clump) {
        long seed = n.seed;
        int bio = n.biome;
        switch (k) {
            case Nation.C_SAND: return Tile.SAND;
            case Nation.C_FOREST:
                if (bio == Data.B_SWAMP && pool(ix, tx, ty, 0.5f)) return Tile.WATER;
                if (bio == Data.B_DESERT) return Rng.unit(seed ^ 0x7EE, tx, ty) < 0.35f * (1 + clump * 2.2f) ? Tile.TREE : Tile.GRASS;
                return Rng.unit(seed, tx, ty ^ 0x3F00000) < 0.04f ? Tile.GRASS : Tile.FOREST;
            case Nation.C_ROCK: return Tile.ROCK;
            case Nation.C_PARK: return Rng.unit(seed ^ 0x7EE, tx, ty) < 0.22f * (1 + clump * 2.2f) ? Tile.TREE : Tile.PARK;
            case Nation.C_FARM: return farmTile(seed, tx, ty);
            case Nation.C_GRASS:
                if (bio == Data.B_DESERT) {
                    float u = Rng.unit(seed ^ 0x7EE, tx, ty);
                    return u < 0.015f * (1 + clump * 2.2f) ? Tile.TREE : u < 0.12f * (1 + clump) ? Tile.GRASS : Tile.SAND;
                }
                if (bio == Data.B_SWAMP) {
                    if (pool(ix, tx, ty, 0.42f)) return Tile.WATER;
                    float u = Rng.unit(seed ^ 0x7EE, tx, ty);
                    return u < 0.09f * (1 + clump * 2.2f) ? Tile.TREE : clump > 0.1f ? Tile.GRASS : Tile.MARSH;
                }
                return Rng.unit(seed ^ 0x7EE, tx, ty) < 0.05f * (1 + clump * 2.2f) ? Tile.TREE : Tile.GRASS;
            default: // built-up, base and airfield cover: plain ground under what's built on it
                return Tile.GRASS;
        }
    }

    /** A swamp's pools: where a small-scale noise rises past the level. */
    static boolean pool(Index ix, int tx, int ty, float level) {
        return ix.trees.value(tx / 9f + 500, ty / 9f - 300) > level;
    }

    /**
     * Fields: blocks of farmland between hedges (bands of irregular height, blocks of their own widths along each
     * band), each block cut into parcels with one heading and depth of rows; every boundary wanders with a smooth
     * noise in world coordinates (no two hedges parallel for long, no repeating wave). Returns the parcel's hash with
     * flags in the low bits: F_EDGE where a hedge or track between fields runs, F_BOUND on a block's boundary (a
     * hedgerow), F_ALONG_Y when the parcel's rows run north-south, F_GATE where a hedgerow has a gap for a gate.
     */
    static long field(long seed, int tx, int ty) {
        return FIELDS.get().at(seed, tx, ty);
    }

    private static final ThreadLocal<Fields> FIELDS = new ThreadLocal<Fields>() {
        @Override
        protected Fields initialValue() {
            return new Fields();
        }
    };

    /** field()'s working: the hashes it needs, each kept for the next tile (neighbours mostly share them). */
    static final class Fields {
        private long fs = 1, k0 = Long.MIN_VALUE, h00, h10, h01, h11, k1 = Long.MIN_VALUE, g00, g10, g01, g11, bigK = Long.MIN_VALUE, bgh, bandK = Long.MIN_VALUE, bh;
        private long phK1 = Long.MIN_VALUE, phK2, ph, rhK1, rhK2 = Long.MIN_VALUE, rh, fhK1, fhK2 = Long.MIN_VALUE, fh;

        private int lastX = Integer.MIN_VALUE, lastY;
        private long last;

        long at(long seed, int tx, int ty) {
            long f0 = seed ^ 0xF1E1D5L;
            if (f0 != fs) {
                fs = f0;
                k0 = k1 = bigK = bandK = phK1 = rhK2 = fhK2 = Long.MIN_VALUE;
                lastX = Integer.MIN_VALUE;
            } else if (tx == lastX && ty == lastY) return last; // the tile asked for again (its tile, then its colour)
            lastX = tx;
            lastY = ty;
            return last = field(tx, ty);
        }

        /** The field at a point (tiles; not only a tile's corner): for drawing the fields' edges finer than tiles. */
        long fieldAt(long seed, float x, float y) {
            long f0 = seed ^ 0xF1E1D5L;
            if (f0 != fs) {
                fs = f0;
                k0 = k1 = bigK = bandK = phK1 = rhK2 = fhK2 = Long.MIN_VALUE;
                lastX = Integer.MIN_VALUE;
            }
            return field(x, y);
        }

        private long field(float tx, float ty) {
            // the warp: a smooth noise over 64-tile cells, about +-8 tiles each way (one hash a corner for both),
            // and a finer one over 20-tile cells, about +-2, so no edge runs dead straight for long
            float nx = tx / 64f, ny = ty / 64f;
            int gx = ifloor(nx), gy = ifloor(ny);
            long key = (long) gx << 32 ^ (gy & 0xFFFFFFFFL);
            if (key != k0) {
                k0 = key;
                h00 = Rng.hash(fs ^ 0xA1L, gx, gy);
                h10 = Rng.hash(fs ^ 0xA1L, gx + 1, gy);
                h01 = Rng.hash(fs ^ 0xA1L, gx, gy + 1);
                h11 = Rng.hash(fs ^ 0xA1L, gx + 1, gy + 1);
            }
            float fx = nx - gx, fy = ny - gy;
            fx = fx * fx * (3 - 2 * fx);
            fy = fy * fy * (3 - 2 * fy);
            float mx = tx / 20f, my = ty / 20f;
            int qx = ifloor(mx), qy = ifloor(my);
            long key1 = (long) qx << 32 ^ (qy & 0xFFFFFFFFL);
            if (key1 != k1) {
                k1 = key1;
                g00 = Rng.hash(fs ^ 0xA3L, qx, qy);
                g10 = Rng.hash(fs ^ 0xA3L, qx + 1, qy);
                g01 = Rng.hash(fs ^ 0xA3L, qx, qy + 1);
                g11 = Rng.hash(fs ^ 0xA3L, qx + 1, qy + 1);
            }
            float ex = mx - qx, ey = my - qy;
            ex = ex * ex * (3 - 2 * ex);
            ey = ey * ey * (3 - 2 * ey);
            float wx = tx + (bilerp(lo16(h00), lo16(h10), lo16(h01), lo16(h11), fx, fy) - 0.5f) * 17
                    + (bilerp(lo16(g00), lo16(g10), lo16(g01), lo16(g11), ex, ey) - 0.5f) * 4.5f;
            float wy = ty + (bilerp(hi16(h00), hi16(h10), hi16(h01), hi16(h11), fx, fy) - 0.5f) * 17
                    + (bilerp(hi16(g00), hi16(g10), hi16(g01), hi16(g11), ex, ey) - 0.5f) * 4.5f;
            // bands: 192-tile rows split in two or three at hashed heights
            int big = floorDiv(ifloor(wy), 192);
            if (big != bigK) {
                bigK = big;
                bgh = Rng.hash(fs, big, 0x71);
            }
            float in = wy - big * 192f;
            int c1 = 40 + (int) ((bgh >>> 5) % 70), c2 = c1 + 40 + (int) ((bgh >>> 13) % 70);
            int band;
            float v0;
            if (in < c1) {
                band = big * 3;
                v0 = in;
            } else if (in < c2 || c2 > 160) {
                band = big * 3 + 1;
                v0 = in - c1;
            } else {
                band = big * 3 + 2;
                v0 = in - c2;
            }
            if (band != bandK) {
                bandK = band;
                bh = Rng.hash(fs, band, 0x77);
            }
            // blocks of their own widths along the band
            int pw = 44 + (int) ((bh >>> 4) % 96), sh = (int) ((bh >>> 12) % pw);
            float ux = wx + sh;
            int px = ifloor(ux / pw);
            float u0 = ux - px * (float) pw;
            if (px != phK1 || band != phK2) {
                phK1 = px;
                phK2 = band;
                ph = Rng.hash(fs, px, band);
            }
            boolean vert = (ph & 1) != 0;
            float u = vert ? v0 : u0, v = vert ? u0 : v0;
            // parcels: strips across the heading, each cut into fields along it (small and large ones mixed)
            int depth = 10 + (int) ((ph >>> 1) % 28);
            int row = ifloor(v / depth);
            if (ph != rhK1 || row != rhK2) {
                rhK1 = ph;
                rhK2 = row;
                rh = Rng.hash(ph, row, 0x33);
            }
            int len = 12 + (int) ((rh >>> 3) % 50), off = (int) ((rh >>> 11) % len);
            float uu = u + off;
            int col = ifloor(uu / len);
            if (rh != fhK1 || col != fhK2) {
                fhK1 = rh;
                fhK2 = col;
                fh = Rng.hash(rh, col, 0x55);
            }
            // the block's hedgerows: each side its own (a full hedge, one with many gaps, a thick old one, or none:
            // just a margin between the crops), and gates now and then
            boolean side = u0 < v0; // the block's west side, else its north
            long sideH = side ? ph >>> 20 : bh >>> 40 ^ px * 0x9E37L;
            int style = (int) (sideH & 7);
            float bw = style == 7 ? 2.4f : 1.4f;
            boolean bound = style != 0 && (u0 < bw || v0 < bw);
            boolean edge = bound || uu - col * (float) len < 1.4f || v - row * (float) depth < 1.4f;
            boolean gate = false;
            if (bound) { // gaps: a gate now and then, many in a gappy hedge
                float along = side ? wy : wx;
                long gh = Rng.hash(fs ^ 0x6A7EL, ifloor(along / 5), px * 31 + band);
                gate = (gh & 15) < (style <= 2 ? 6 : 2);
            }
            return (fh & ~15L) | (edge ? F_EDGE : 0) | (bound ? F_BOUND : 0) | (vert ? F_ALONG_Y : 0) | (gate ? F_GATE : 0);
        }
    }

    private static float lo16(long h) {
        return ((h >>> 20) & 0xFFFF) / 65535f;
    }

    private static float hi16(long h) {
        return ((h >>> 44) & 0xFFFF) / 65535f;
    }

    private static float bilerp(float a, float b, float c, float d, float fx, float fy) {
        return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy;
    }

    /** a / b rounded down (Math.floorDiv isn't on Android 5). */
    /** v rounded down (as (int) StrictMath.floor(v), for the values here, without the call). */
    static int ifloor(float v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private static int floorDiv(int a, int b) {
        int q = a / b;
        return (a % b != 0 && (a < 0) != (b < 0)) ? q - 1 : q;
    }

    static final long F_EDGE = 1, F_BOUND = 2, F_ALONG_Y = 4, F_GATE = 8;

    /**
     * The tile of farmland at (tx, ty): crops in fields (pasture among them), hedgerows round the blocks (ragged:
     * a tree missing here and there, gaps at gates), between fields now and then now and then a hedge, mostly just the
     * change of crop.
     */
    static byte farmTile(long seed, int tx, int ty) {
        return farmTile(FIELDS.get(), seed, tx, ty);
    }

    /** The same, with this thread's Fields in hand (terrain() asks for every tile). */
    static byte farmTile(Fields fl, long seed, int tx, int ty) {
        long f = fl.at(seed, tx, ty);
        if ((f & F_EDGE) != 0) {
            int k = (int) ((f >>> 20) & 7);
            if ((f & F_BOUND) != 0) {
                // hedgerows, ragged, with gaps (the crop runs on through: no strips of grass)
                if ((f & F_GATE) != 0) return Tile.FARM;
                return Rng.unit(seed ^ 0x4ED6L, tx, ty) < 0.1f ? Tile.FARM : Tile.TREE;
            }
            return k < 2 ? Tile.TREE : Tile.FARM; // a hedge, or only the change of crop
        }
        return Tile.FARM;
    }

    /** Whether field f (field()'s hash) is pasture: grazed grass in a hedged field, not a crop. */
    static boolean pasture(long f) {
        return ((f >>> 8) & 7) == 0;
    }

    /** The field at a point in tiles (fields' edges drawn finer than the tiles). */
    static long fieldAt(long seed, float x, float y) {
        return FIELDS.get().fieldAt(seed, x, y);
    }

    /** A field's crop colour (farmland is one tile kind; the street picture tints it field by field). */
    static int fieldColour(long seed, int tx, int ty, int base, int biome) {
        return fieldColourOf(field(seed, tx, ty), base, biome);
    }

    /** The crop colour of field f (field()'s hash): ripe wheat, young green crops, ploughed earth, rape, stubble... */
    static int fieldColourOf(long f, int base, int biome) {
        int k = (int) ((f >>> 12) & 7);
        if (pasture(f)) return MapPainter.mix(base, PASTURE[k & 3], biome == Data.B_FROZEN ? 0.07f : 0.55f);
        return MapPainter.mix(base, CROPS[k], biome == Data.B_FROZEN ? 0.07f : 0.5f); // (under snow, hardly)
    }

    private static final int[] CROPS = {0xFFC8B062, 0xFF7E9A4E, 0xFF8E7656, 0xFFB8A85A, 0xFF6E8C4A, 0xFFC4B878, 0xFFA89458, 0xFF9AA052};
    /** Pasture's greens: lush, grazed short, rough, and going to hay. */
    private static final int[] PASTURE = {0xFF6A9450, 0xFF7A9C58, 0xFF5E8448, 0xFF8A9E5C};

    /** Trees in clumps: likelier where the clump noise is high. */
    private boolean treeAt(int tx, int ty, float p) {
        float v = ix.trees.value(tx / 5f, ty / 5f);
        return Rng.unit(seed ^ 0x7EE, tx, ty) < p * (1 + v * 2.2f);
    }

    // ------------------------------------------------------------------ 2. rivers

    private void rivers() {
        long[] rv = ix.rivers;
        for (int p = first(rv, sec); p < rv.length && (int) (rv[p] >>> 32) == sec; p++) {
            int r = (int) (rv[p] >>> 20) & 0x7FF, seg = (int) rv[p] & 0xFFFFF;
            float[] pts = n.rivers.get(r);
            float ax = pts[seg * 2], ay = pts[seg * 2 + 1], bx = pts[seg * 2 + 2], by = pts[seg * 2 + 3];
            float h = ix.riverHalf[r];
            int x0 = clamp((int) StrictMath.floor(StrictMath.min(ax, bx) - h) - X0, 0, S - 1), x1 = clamp((int) StrictMath.ceil(StrictMath.max(ax, bx) + h) - X0, 0, S - 1);
            int y0 = clamp((int) StrictMath.floor(StrictMath.min(ay, by) - h) - Y0, 0, S - 1), y1 = clamp((int) StrictMath.ceil(StrictMath.max(ay, by) + h) - Y0, 0, S - 1);
            if (x0 > x1 || y0 > y1) continue;
            if (StrictMath.max(ax, bx) + h < X0 || StrictMath.min(ax, bx) - h > X0 + S || StrictMath.max(ay, by) + h < Y0 || StrictMath.min(ay, by) - h > Y0 + S) continue;
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++) {
                    int i = y * S + x;
                    if (t[i] == Tile.DEEP) continue;
                    if (segDist2(X0 + x + 0.5f, Y0 + y + 0.5f, ax, ay, bx, by) <= h * h) t[i] = Tile.WATER;
                }
        }
        for (int i = 0; i < AREA; i++) wet[i] = Tile.water(t[i]);
    }

    /** Squared distance from (x, y) to segment a-b. */
    private static float segDist2(float x, float y, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        float u = l2 <= 0 ? 0 : ((x - ax) * dx + (y - ay) * dy) / l2;
        u = u < 0 ? 0 : u > 1 ? 1 : u;
        float px = ax + dx * u - x, py = ay + dy * u - y;
        return px * px + py * py;
    }

    // ------------------------------------------------------------------ 3. roads and railways

    private void roadsAndRails() {
        RoadGraph g = n.roads;
        if (g.chunkEdgeStart != null && g.chunkW == n.sw) {
            for (int k = g.chunkEdgeStart[sec]; k < g.chunkEdgeStart[sec + 1]; k++) {
                int e = g.chunkEdge[k];
                boolean hw = g.ekind[e] == RoadGraph.HIGHWAY;
                boolean band = band(g, e);
                draw(g.nx[g.ea[e]], g.ny[g.ea[e]], g.nx[g.eb[e]], g.ny[g.eb[e]], g.ehalf[e], hw ? 2 : 1, band);
                if (hw) draw(g.nx[g.ea[e]], g.ny[g.ea[e]], g.nx[g.eb[e]], g.ny[g.eb[e]], g.ehalf[e] + 16, 8, band); // its verge
                else if (g.ehalf[e] <= 40) { // a cul-de-sac's turning circle
                    if (bulb(n, g.ea[e])) drawCapsule(g.nx[g.ea[e]], g.ny[g.ea[e]], g.nx[g.ea[e]], g.ny[g.ea[e]], BULB, 1);
                    if (bulb(n, g.eb[e])) drawCapsule(g.nx[g.eb[e]], g.ny[g.eb[e]], g.nx[g.eb[e]], g.ny[g.eb[e]], BULB, 1);
                }
            }
        }
        RoadGraph rl = n.rails;
        long[] ra = ix.rails;
        for (int p = first(ra, sec); p < ra.length && (int) (ra[p] >>> 32) == sec; p++) {
            int e = (int) ra[p];
            drawCapsule(rl.nx[rl.ea[e]], rl.ny[rl.ea[e]], rl.nx[rl.eb[e]], rl.ny[rl.eb[e]], 13, 4);
            drawCapsule(rl.nx[rl.ea[e]], rl.ny[rl.ea[e]], rl.nx[rl.eb[e]], rl.ny[rl.eb[e]], RAIL_VERGE, 16); // its corridor
        }
        // what each tile becomes depends only on which roads cover it, never on their order
        for (int i = 0; i < AREA; i++) {
            int m = mark[i];
            if (m == 0) continue;
            if (m == 8 || m == 16 || m == 24) { // a highway's verge or a railway's corridor: grass banks, nothing built
                if (!wet[i]) t[i] = Tile.GRASS;
                continue;
            }
            if (wet[i]) t[i] = Tile.BRIDGE;
            else if ((m & 1) != 0) t[i] = Tile.ROAD;
            else if ((m & 2) != 0) t[i] = Tile.HIGHWAY;
            else t[i] = Tile.RAIL;
        }
    }

    /** How far (px) from a railway's middle its corridor reaches: grass banks no lot or building may take. */
    static final float RAIL_VERGE = 44;

    /** The radius (px) of a cul-de-sac's turning circle. */
    static final float BULB = 50;

    /** True if junction j is a dead end of a curving suburb's street (it gets a turning circle). */
    static boolean bulb(Nation n, int j) {
        RoadGraph g = n.roads;
        if (g.adjStart == null || g.adjStart[j + 1] - g.adjStart[j] != 1 || g.nset[j] < 0) return false;
        int tx = (int) (g.nx[j] / 16), ty = (int) (g.ny[j] / 16);
        if (tx < 0 || ty < 0 || tx >= n.size || ty >= n.size) return false;
        int o = n.organic[n.sector(tx, ty)];
        return o == Nation.O_SUBURB || o == Nation.O_FRINGE || o == Nation.O_OLD;
    }

    /**
     * Whether road edge e is marked as a square-ended band of whole tiles: a town's streets along the grid. Any other
     * road (out in the country, between places: even where a bend runs exactly along the grid for a stretch) is a
     * capsule, so its straight pieces join its curves without a step.
     */
    static boolean band(RoadGraph g, int e) {
        int a = g.ea[e], b = g.eb[e];
        return (g.nx[a] == g.nx[b] || g.ny[a] == g.ny[b]) && g.nset[a] >= 0 && g.nset[b] >= 0;
    }

    /** Marks a road edge (px): lattice edges along the grid as square-ended bands (band), others as capsules. */
    private void draw(float ax, float ay, float bx, float by, float half, int bit, boolean band) {
        if (band) {
            int lh = (int) (half / 16);
            int x0 = (int) StrictMath.floor(StrictMath.min(ax, bx) / 16) - lh, x1 = (int) StrictMath.floor(StrictMath.max(ax, bx) / 16) + lh;
            int y0 = (int) StrictMath.floor(StrictMath.min(ay, by) / 16) - lh, y1 = (int) StrictMath.floor(StrictMath.max(ay, by) / 16) + lh;
            x0 = StrictMath.max(x0 - X0, 0);
            x1 = StrictMath.min(x1 - X0, S - 1);
            y0 = StrictMath.max(y0 - Y0, 0);
            y1 = StrictMath.min(y1 - Y0, S - 1);
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++) mark[y * S + x] |= bit;
            return;
        }
        drawCapsule(ax, ay, bx, by, StrictMath.max(half - 4, 24), bit);
    }

    private void drawCapsule(float ax, float ay, float bx, float by, float r, int bit) {
        int x0 = clamp((int) StrictMath.floor((StrictMath.min(ax, bx) - r) / 16) - X0, 0, S), x1 = clamp((int) StrictMath.floor((StrictMath.max(ax, bx) + r) / 16) - X0, -1, S - 1);
        int y0 = clamp((int) StrictMath.floor((StrictMath.min(ay, by) - r) / 16) - Y0, 0, S), y1 = clamp((int) StrictMath.floor((StrictMath.max(ay, by) + r) / 16) - Y0, -1, S - 1);
        float r2 = r * r;
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++)
                if (segDist2((X0 + x) * 16 + 8, (Y0 + y) * 16 + 8, ax, ay, bx, by) <= r2) mark[y * S + x] |= bit;
    }

    // ------------------------------------------------------------------ 4. sites, facility blocks, national buildings

    private void sites() {
        long[] op = ix.ops;
        int[] so = n.siteOps;
        for (int p = first(op, sec); p < op.length && (int) (op[p] >>> 32) == sec; p++) {
            int o = (int) op[p] * Nation.OP_INTS;
            int mode = so[o + 1], ax = so[o + 2], ay = so[o + 3], bx = so[o + 4], by = so[o + 5];
            byte tk = (byte) so[o + 6], edge = (byte) so[o + 7];
            int x0 = StrictMath.max(ax - X0, 0), x1 = StrictMath.min(bx - X0, S - 1), y0 = StrictMath.max(ay - Y0, 0), y1 = StrictMath.min(by - Y0, S - 1);
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++) {
                    int i = y * S + x, gx = X0 + x, gy = Y0 + y;
                    boolean rim = gx == ax || gx == bx || gy == ay || gy == by;
                    switch (mode) {
                        case Nation.OP_FILL: t[i] = tk; break;
                        case Nation.OP_FRAME: t[i] = rim ? edge : tk; break;
                        case Nation.OP_OUTLINE: if (rim) t[i] = tk; break;
                        case Nation.OP_LAND: if (!Tile.water(t[i])) t[i] = tk; break;
                        case Nation.OP_WATER: if (Tile.water(t[i])) t[i] = tk; break;
                        default:
                    }
                }
        }
    }

    private void facilityGround() {
        long[] fa = ix.facs;
        for (int p = first(fa, sec); p < fa.length && (int) (fa[p] >>> 32) == sec; p++) {
            Region.Facility f = n.facilities.get((int) fa[p]);
            int x0 = f.bx0 - X0, y0 = f.by0 - Y0, x1 = f.bx1 - X0, y1 = f.by1 - Y0;
            int mx = (x0 + x1) / 2, my = (y0 + y1) / 2;
            int[] yd = f.kind == Region.F_STATION ? Nation.yard(new int[]{f.bx0, f.by0, f.bx1, f.by1}) : null;
            for (int y = StrictMath.max(0, y0); y <= StrictMath.min(S - 1, y1); y++)
                for (int x = StrictMath.max(0, x0); x <= StrictMath.min(S - 1, x1); x++) {
                    boolean ring = x == x0 || x == x1 || y == y0 || y == y1;
                    byte k;
                    if (ring) k = Tile.PAVEMENT;
                    else if (yd != null) k = yardTile(yd, X0 + x, Y0 + y);
                    else if (f.kind != Region.F_PARK) k = Tile.LOT;
                    else if (x == mx || y == my || x - x0 == y - y0 || x1 - x == y - y0) k = Tile.PLAZA;
                    else k = treeAt(X0 + x, Y0 + y, 0.2f) ? Tile.TREE : Tile.PARK;
                    int gi = y * S + x;
                    if (mark[gi] == 16 && !hard(t[gi])) t[gi] = k; // a yard reaches into the railway's corridor
                    else ground(x, y, k);
                }
        }
    }

    /** A station block's ground: the forecourt and platforms paved, the rest of the yard and the car park as lots. */
    static byte yardTile(int[] yd, int tx, int ty) {
        int x0 = yd[0], x1 = yd[1], first = yd[2], tracks = yd[3], gap = yd[4];
        int fan = x1 - x0 > 40 ? 9 : 5;
        if (ty >= first - 2 && ty < first) return Tile.PLAZA; // the forecourt along the station
        int rel = ty - first;
        if (rel >= 0 && rel < (tracks - 1) * gap && tx > x0 + fan && tx < x1 - fan && rel % gap != 0 && (rel % gap != 1 && rel % gap != gap - 1 || gap <= 3))
            return Tile.PLAZA; // the platforms between the tracks
        if (rel >= 0 && rel <= (tracks - 1) * gap) return Tile.GRASS; // ballast and verges between the tracks
        return Tile.LOT;
    }

    private void nationalBuildings() {
        long[] nb = ix.nats;
        for (int p = first(nb, sec); p < nb.length && (int) (nb[p] >>> 32) == sec; p++) {
            int b = (int) nb[p];
            int x0 = StrictMath.max(n.bx[b] - X0, 0), y0 = StrictMath.max(n.by[b] - Y0, 0);
            int x1 = StrictMath.min(n.bx[b] + n.bw[b] - 1 - X0, S - 1), y1 = StrictMath.min(n.by[b] + n.bh[b] - 1 - Y0, S - 1);
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++) {
                    t[y * S + x] = Tile.BUILDING;
                    bld[y * S + x] = (short) (-b - 1);
                }
        }
    }

    // ------------------------------------------------------------------ 5. lattice blocks

    /** Ground nothing is built on yet (roads, railways, water, buildings, walls and runways are kept). */
    private static boolean hard(int k) {
        return Tile.roadish(k) || k == Tile.RAIL || k == Tile.BRIDGE || Tile.water(k) || k == Tile.BUILDING || k == Tile.FENCE
                || k == Tile.WALL || k == Tile.RUNWAY || k == Tile.BASE;
    }

    /** Tiles a building may not touch (it may front a road, never stand in one). */
    private static boolean keepClear(int k) {
        return k == Tile.RAIL || k == Tile.BRIDGE || Tile.water(k) || k == Tile.FENCE || k == Tile.WALL || k == Tile.RUNWAY;
    }

    private void ground(int x, int y, byte k) {
        int i = y * S + x;
        if (!hard(t[i]) && mark[i] == 0) t[i] = k;
    }

    private void fill(int x0, int y0, int x1, int y1, byte k) {
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) ground(x, y, k);
    }

    /** Builds on chunk tiles (x, y, w, h) if they and the tiles round them allow it; returns the local index or -1. */
    private int build(int x, int y, int w, int h, int kind, int floors, int roof) {
        // a lot clipped by a road, railway or water loses the rows and columns in the way (not its middle)
        boolean trimmed = false;
        while (w >= (trimmed ? 3 : 2) && h >= (trimmed ? 3 : 2)) {
            int bad = badEdge(x, y, w, h);
            if (bad < 0) return c.addBuilding(x, y, w, h, kind, floors, roof);
            trimmed = true;
            if (bad == 0) {
                y++;
                h--;
            } else if (bad == 1) h--;
            else if (bad == 2) {
                x++;
                w--;
            } else if (bad == 3) w--;
            else return -1;
        }
        return -1;
    }

    /** -1 if (x, y, w, h) can be built on, else the side whose row or column is in the way (0 top, 1 bottom, 2 left, 3 right, 4 none). */
    private int badEdge(int x, int y, int w, int h) {
        if (x < 0 || y < 0 || x + w > S || y + h > S) return 4;
        for (int yy = y - 1; yy <= y + h; yy++)
            for (int xx = x - 1; xx <= x + w; xx++) {
                if (xx < 0 || yy < 0 || xx >= S || yy >= S) continue;
                boolean inside = xx >= x && yy >= y && xx < x + w && yy < y + h;
                int k = t[yy * S + xx];
                if (keepClear(k) || inside && (hard(k) || mark[yy * S + xx] != 0)) {
                    if (yy <= y) return 0;
                    if (yy >= y + h - 1) return 1;
                    if (xx <= x) return 2;
                    if (xx >= x + w - 1) return 3;
                    return 4;
                }
            }
        return -1;
    }

    private void blocks() {
        if (!n.built(sec)) return;
        if (n.organic[sec] != Nation.O_GRID) {
            organic();
            return;
        }
        int[] xs = n.lineOffsets(sec, true), ys = n.lineOffsets(sec, false);
        long[] fa = ix.facs;
        int f0 = first(fa, sec);
        for (int j = 0; j + 1 < ys.length; j++)
            for (int i = 0; i + 1 < xs.length; i++) {
                int[] b = Nation.block(X0, Y0, xs[i], xs[i + 1], ys[j], ys[j + 1]);
                boolean reserved = false;
                for (int p = f0; p < fa.length && (int) (fa[p] >>> 32) == sec && !reserved; p++) {
                    Region.Facility f = n.facilities.get((int) fa[p]);
                    reserved = f.bx0 <= b[2] && f.bx1 >= b[0] && f.by0 <= b[3] && f.by1 >= b[1];
                }
                if (reserved || n.landmarkBlock(b[0], b[1], b[2], b[3])) continue; // (a landmark's ground is its site's)
                fillBlock(b[0] - X0, b[1] - Y0, b[2] - X0, b[3] - Y0, new Rng(Rng.hash(seed ^ 0xB10CL, b[0], b[1])));
            }
    }

    // ------------------------------------------------------------------ 5b. curving streets: filled along the streets

    /** The margin of tiles round the chunk whose roads count for the distance to a road. */
    private static final int OM = 12;

    /**
     * Each tile's distance to the nearest road surface (chessboard tiles, capped at OM), counting roads in the
     * neighbouring chunks too, so it is the same on both sides of a seam.
     */
    private byte[] roadDistance() {
        int E = S + 2 * OM;
        byte[] m = new byte[E * E];
        RoadGraph g = n.roads;
        if (g.chunkEdgeStart != null && g.chunkW == n.sw)
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int qx = cx + dx, qy = cy + dy;
                    if (qx < 0 || qy < 0 || qx >= n.sw || qy >= n.sw) continue;
                    int q = qy * n.sw + qx;
                    for (int k = g.chunkEdgeStart[q]; k < g.chunkEdgeStart[q + 1]; k++) {
                        int e = g.chunkEdge[k];
                        markExt(m, E, g.nx[g.ea[e]], g.ny[g.ea[e]], g.nx[g.eb[e]], g.ny[g.eb[e]], g.ehalf[e]);
                    }
                }
        // two passes of a chessboard distance transform
        byte cap = OM;
        for (int i = 0; i < E * E; i++) m[i] = m[i] != 0 ? 0 : cap;
        for (int y = 0; y < E; y++)
            for (int x = 0; x < E; x++) {
                int i = y * E + x, v = m[i];
                if (v == 0) continue;
                if (x > 0) v = StrictMath.min(v, m[i - 1] + 1);
                if (y > 0) {
                    v = StrictMath.min(v, m[i - E] + 1);
                    if (x > 0) v = StrictMath.min(v, m[i - E - 1] + 1);
                    if (x < E - 1) v = StrictMath.min(v, m[i - E + 1] + 1);
                }
                m[i] = (byte) v;
            }
        for (int y = E - 1; y >= 0; y--)
            for (int x = E - 1; x >= 0; x--) {
                int i = y * E + x, v = m[i];
                if (v == 0) continue;
                if (x < E - 1) v = StrictMath.min(v, m[i + 1] + 1);
                if (y < E - 1) {
                    v = StrictMath.min(v, m[i + E] + 1);
                    if (x < E - 1) v = StrictMath.min(v, m[i + E + 1] + 1);
                    if (x > 0) v = StrictMath.min(v, m[i + E - 1] + 1);
                }
                m[i] = (byte) v;
            }
        byte[] out = new byte[AREA];
        for (int y = 0; y < S; y++) System.arraycopy(m, (y + OM) * E + OM, out, y * S, S);
        return out;
    }

    /** Marks a road edge into the margin-wide buffer, as draw() marks it into the chunk. */
    private void markExt(byte[] m, int E, float ax, float ay, float bx, float by, float half) {
        int ox = X0 - OM, oy = Y0 - OM;
        if (ax == bx || ay == by) {
            int lh = (int) (half / 16);
            int x0 = (int) StrictMath.floor(StrictMath.min(ax, bx) / 16) - lh - ox, x1 = (int) StrictMath.floor(StrictMath.max(ax, bx) / 16) + lh - ox;
            int y0 = (int) StrictMath.floor(StrictMath.min(ay, by) / 16) - lh - oy, y1 = (int) StrictMath.floor(StrictMath.max(ay, by) / 16) + lh - oy;
            for (int y = StrictMath.max(0, y0); y <= StrictMath.min(E - 1, y1); y++)
                for (int x = StrictMath.max(0, x0); x <= StrictMath.min(E - 1, x1); x++) m[y * E + x] = 1;
            return;
        }
        float r = StrictMath.max(half - 4, 24);
        int x0 = clamp((int) StrictMath.floor((StrictMath.min(ax, bx) - r) / 16) - ox, 0, E), x1 = clamp((int) StrictMath.floor((StrictMath.max(ax, bx) + r) / 16) - ox, -1, E - 1);
        int y0 = clamp((int) StrictMath.floor((StrictMath.min(ay, by) - r) / 16) - oy, 0, E), y1 = clamp((int) StrictMath.floor((StrictMath.max(ay, by) + r) / 16) - oy, -1, E - 1);
        float r2 = r * r;
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++)
                if (segDist2((ox + x) * 16 + 8, (oy + y) * 16 + 8, ax, ay, bx, by) <= r2) m[y * E + x] = 1;
    }

    private byte[] near;
    private boolean[] facTile;

    /** A curving sector: gardens, back land and paths laid by the distance to the streets, then buildings along them. */
    private void organic() {
        int st = n.organic[sec];
        near = roadDistance();
        // facility blocks keep their own ground
        facTile = new boolean[AREA];
        long[] fa = ix.facs;
        for (int p = first(fa, sec); p < fa.length && (int) (fa[p] >>> 32) == sec; p++) {
            Region.Facility f = n.facilities.get((int) fa[p]);
            for (int y = StrictMath.max(0, f.by0 - Y0 - 1); y <= StrictMath.min(S - 1, f.by1 - Y0 + 1); y++)
                for (int x = StrictMath.max(0, f.bx0 - X0 - 1); x <= StrictMath.min(S - 1, f.bx1 - X0 + 1); x++) facTile[y * S + x] = true;
        }
        // the land beyond a town's last houses (at its edge) or a green between the back gardens (inside it)
        boolean edge = false;
        for (int k = 0; k < 4; k++) {
            int qx = cx + (k == 0 ? -1 : k == 1 ? 1 : 0), qy = cy + (k == 2 ? -1 : k == 3 ? 1 : 0);
            if (qx < 0 || qy < 0 || qx >= n.sw || qy >= n.sw || !n.built(qy * n.sw + qx)) edge = true;
        }
        int outer = n.outerCover(sec);
        long fs = seed ^ 0xF1E1D5L;
        int reach = st == Nation.O_SUBURB ? 9 : st == Nation.O_OLD ? 10 : 8;
        for (int y = 0; y < S; y++)
            for (int x = 0; x < S; x++) {
                int i = y * S + x;
                if (hard(t[i]) || mark[i] != 0 || facTile[i]) continue;
                int d = near[i], tx = X0 + x, ty = Y0 + y;
                byte k;
                if (st == Nation.O_PARK) k = parkTile(tx, ty, d);
                else if (d <= 1 && st != Nation.O_FRINGE) k = Tile.PAVEMENT;
                else if (d <= reach) k = st == Nation.O_FRINGE && d <= 1 ? Tile.GRASS : Tile.YARD;
                else if (edge || st == Nation.O_FRINGE) k = landTile(outer, tx, ty, fs);
                else k = treeAt(tx, ty, 0.28f) ? Tile.TREE : Tile.PARK; // a green behind the gardens
                t[i] = k;
            }
        if (st != Nation.O_PARK) frontage(st);
        for (int i = 0; i < AREA; i++)
            if (t[i] == Tile.YARD && treeAt(X0 + i % S, Y0 + i / S, st == Nation.O_OLD ? 0.04f : 0.07f)) t[i] = Tile.TREE;
        near = null;
        facTile = null;
    }

    /** A park's ground: lawns, clumps of trees, winding paths (contours of a noise, so they run on across chunks), ponds. */
    private Park park;

    private byte parkTile(int tx, int ty, int d) {
        if (park == null) park = park(n, sec);
        return parkTileAt(n, ix, park, tx, ty, d);
    }

    /**
     * A park sector's layout: a few gently curved paths from its entrances (points on its sides, shared with the
     * neighbour across each, so paths run on from park to park and come in from the streets) to a small round plaza
     * near its middle, sometimes a pond beside it, and sometimes one straight walk from side to side lined with trees.
     * A pure function of the nation and the sector.
     */
    static final class Park {
        float[][] paths = new float[0][];
        float hubX, hubY, pondX, pondY, pondR = -1, walkAX, walkAY, walkBX, walkBY;
        boolean walk;
    }

    static Park park(Nation n, int s) {
        Park p = new Park();
        int sx = s % n.sw, sy = s / n.sw, X0 = sx * S, Y0 = sy * S;
        long seed = n.seed;
        p.hubX = X0 + 32 + (Rng.unit(seed, s, 0x9A1) - 0.5f) * 16;
        p.hubY = Y0 + 32 + (Rng.unit(seed, s, 0x9A2) - 0.5f) * 16;
        float[][] ent = new float[4][];
        int on = 0;
        for (int k = 0; k < 4; k++) {
            int qx = sx + (k == 1 ? -1 : k == 3 ? 1 : 0), qy = sy + (k == 0 ? -1 : k == 2 ? 1 : 0);
            if (qx < 0 || qy < 0 || qx >= n.sw || qy >= n.sw) continue;
            int t = qy * n.sw + qx;
            if (!n.built(t)) continue;
            boolean parkBoth = n.organic[t] == Nation.O_PARK;
            // the shared side's hash, the same from both sides
            long key = (long) Math.min(s, t) * 2 + (k == 1 || k == 3 ? 1 : 0);
            if (Rng.unit(seed ^ 0xE7EL, key, 1) >= (parkBoth ? 0.3f : 0.45f)) continue;
            float at = 18 + Rng.unit(seed ^ 0xE7EL, key, 2) * 28;
            ent[k] = k == 0 ? new float[]{X0 + at, Y0} : k == 2 ? new float[]{X0 + at, Y0 + S} : k == 1 ? new float[]{X0, Y0 + at} : new float[]{X0 + S, Y0 + at};
            on++;
        }
        if (on < 2) return p; // (a lawn and its trees: a path needs somewhere to go)
        // a straight walk, avenue of trees, between two entrances facing each other
        for (int k = 0; k < 2 && !p.walk; k++)
            if (ent[k] != null && ent[k + 2] != null && Rng.unit(seed, s, 0x9A3 + k) < 0.3f) {
                p.walk = true;
                p.walkAX = ent[k][0];
                p.walkAY = ent[k][1];
                p.walkBX = ent[k + 2][0];
                p.walkBY = ent[k + 2][1];
            }
        java.util.List<float[]> paths = new java.util.ArrayList<float[]>();
        for (int k = 0; k < 4; k++) {
            if (ent[k] == null) continue;
            float ax = ent[k][0], ay = ent[k][1], bx = p.hubX, by = p.hubY;
            // a quadratic curve, bowed gently to one side
            float mx = (ax + bx) / 2, my = (ay + by) / 2, dx = bx - ax, dy = by - ay, l = (float) StrictMath.sqrt(dx * dx + dy * dy);
            float bow = (Rng.unit(seed, s, 0x9B0 + k) - 0.5f) * 0.5f * l;
            float cx = mx - dy / Math.max(1, l) * bow, cy = my + dx / Math.max(1, l) * bow;
            float[] pts = new float[26];
            for (int i = 0; i <= 12; i++) {
                float u = i / 12f, a = (1 - u) * (1 - u), b2 = 2 * u * (1 - u), c = u * u;
                pts[i * 2] = a * ax + b2 * cx + c * bx;
                pts[i * 2 + 1] = a * ay + b2 * cy + c * by;
            }
            paths.add(pts);
        }
        if (p.walk) paths.add(new float[]{p.walkAX, p.walkAY, p.walkBX, p.walkBY});
        p.paths = paths.toArray(new float[0][]);
        if (Rng.unit(seed, s, 0x9A4) < 0.45f) {
            double ang = Rng.unit(seed, s, 0x9A5) * 6.283;
            p.pondR = 5 + Rng.unit(seed, s, 0x9A6) * 4;
            p.pondX = p.hubX + (float) StrictMath.cos(ang) * (p.pondR + 4);
            p.pondY = p.hubY + (float) StrictMath.sin(ang) * (p.pondR + 4);
        }
        return p;
    }

    /** Tiles from (x, y) to the nearest path's middle line (or 99 if there are none near). */
    static float parkPathDist(Park p, float x, float y) {
        float best = 99 * 99;
        for (float[] pts : p.paths)
            for (int i = 0; i + 3 < pts.length; i += 2) best = StrictMath.min(best, segDist2(x, y, pts[i], pts[i + 1], pts[i + 2], pts[i + 3]));
        float hub = (float) StrictMath.sqrt((x - p.hubX) * (x - p.hubX) + (y - p.hubY) * (y - p.hubY)) - 2.5f; // the plaza
        return StrictMath.min((float) StrictMath.sqrt(best), p.paths.length > 0 ? StrictMath.max(0, hub) : 99);
    }

    /** The tile a park has at (tx, ty), d tiles from the nearest road: paths, the pond, the walk's trees, lawns and clumps. */
    static byte parkTileAt(Nation n, Index ix, Park p, int tx, int ty, int d) {
        float x = tx + 0.5f, y = ty + 0.5f;
        float pd = parkPathDist(p, x, y);
        if (pd <= 0.95f) return Tile.PLAZA;
        if (p.pondR > 0 && d > 3) {
            float dx = (x - p.pondX) / p.pondR, dy = (y - p.pondY) / (p.pondR * 0.75f);
            if (dx * dx + dy * dy < 1) return Tile.WATER;
        }
        if (p.walk) {
            float wd = (float) StrictMath.sqrt(segDist2(x, y, p.walkAX, p.walkAY, p.walkBX, p.walkBY));
            if (wd > 2.2f && wd < 3.2f && ((tx + ty) % 3) == 0) return Tile.TREE; // the avenue's trees
        }
        if (pd < 2.2f) return Tile.PARK; // the path's verges clear
        return Rng.unit(n.seed ^ 0x7EE, tx, ty) < 0.12f * (1 + ix.trees.value(tx / 5f, ty / 5f) * 2.2f) ? Tile.TREE : Tile.PARK;
    }

    /** Buildings along every town street in the chunk, both sides, each street's lots from its own stream. */
    private void frontage(int st) {
        RoadGraph g = n.roads;
        if (g.chunkEdgeStart == null || g.chunkW != n.sw) return;
        for (int k = g.chunkEdgeStart[sec]; k < g.chunkEdgeStart[sec + 1]; k++) {
            int e = g.chunkEdge[k];
            if (g.ekind[e] == RoadGraph.HIGHWAY || g.ebridge[e]) continue;
            int a = g.ea[e], b = g.eb[e];
            if (g.nset[a] < 0 && g.nset[b] < 0) continue;
            float ax = g.nx[a] / 16, ay = g.ny[a] / 16, bx = g.nx[b] / 16, by = g.ny[b] / 16;
            float dx = bx - ax, dy = by - ay, len = (float) StrictMath.sqrt(dx * dx + dy * dy);
            if (len < 4) continue;
            float ux = dx / len, uy = dy / len;
            float rt = StrictMath.max(g.ehalf[e] - 4, 24) / 16f;
            Rng r = new Rng(Rng.hash(seed ^ 0xF407L, Float.floatToIntBits(ax) * 31L + Float.floatToIntBits(ay), Float.floatToIntBits(bx) * 31L + Float.floatToIntBits(by)));
            for (int side = -1; side <= 1; side += 2) {
                float nxv = -uy * side, nyv = ux * side;
                if (st == Nation.O_OLD) {
                    oldRow(r, ax, ay, bx, by, nxv, nyv, rt);
                    continue;
                }
                float pos = r.range(0.5f, 2.5f);
                while (pos < len - 1) {
                    pos += lot(st, r, ax + ux * pos, ay + uy * pos, nxv, nyv, rt, StrictMath.abs(ux) >= StrictMath.abs(uy));
                }
            }
        }
    }

    /**
     * An old town's street front on one side: buildings shoulder to shoulder along the street's main axis (so the
     * fronts stay continuous round gentle bends), shops, flats and offices of two to four floors, now and then a church.
     */
    private void oldRow(Rng r, float ax, float ay, float bx, float by, float nx, float ny, float rt) {
        boolean alongX = StrictMath.abs(bx - ax) >= StrictMath.abs(by - ay);
        float a0 = alongX ? StrictMath.min(ax, bx) : StrictMath.min(ay, by), a1 = alongX ? StrictMath.max(ax, bx) : StrictMath.max(ay, by);
        int cur = (int) StrictMath.ceil(a0 + 0.5f);
        float back = rt + 1.9f;
        while (cur < a1 - 1) {
            float k = r.nextFloat();
            int len = r.range(3, 6), deep = r.range(3, 5), kind, floors;
            if (k < 0.03f) {
                kind = Region.B_CHURCH;
                len = 6;
                deep = 7;
                floors = 2;
            } else if (k < 0.45f) {
                kind = Region.B_SHOP;
                floors = r.range(1, 3);
            } else if (k < 0.55f) {
                kind = Region.B_OFFICE;
                floors = r.range(2, 4);
            } else {
                kind = Region.B_APARTMENT;
                floors = r.range(2, 4);
            }
            for (int tryLen = len; tryLen >= 3; tryLen -= 2) {
                float mid = cur + tryLen / 2f;
                float t = alongX ? (mid - ax) / (bx - ax) : (mid - ay) / (by - ay);
                float cxl = ax + (bx - ax) * t, cyl = ay + (by - ay) * t;
                float across = alongX ? cyl + ny * back : cxl + nx * back; // the front, across the axis
                float dir = alongX ? ny : nx;
                int f0 = dir >= 0 ? (int) StrictMath.floor(across + 0.5f) : (int) StrictMath.floor(across + 0.5f) - deep;
                int x = alongX ? cur - X0 : f0 - X0, y = alongX ? f0 - Y0 : cur - Y0;
                int w = alongX ? tryLen : deep, h = alongX ? deep : tryLen;
                if (fits(x, y, w, h, true)) {
                    c.addBuilding(x, y, w, h, kind, floors, roof(kind, r));
                    len = tryLen;
                    break;
                }
                if (tryLen == len && kind == Region.B_CHURCH) break;
            }
            cur += len;
        }
    }

    /**
     * One lot facing the street at (px, py) (tiles), on the side the unit normal (nx, ny) points to: a building set
     * back from the road if it fits. Returns how far along the street the next lot starts.
     */
    private float lot(int st, Rng r, float px, float py, float nx, float ny, float rt, boolean alongX) {
        int along, deep, kind, floors;
        float back;
        boolean attached = false;
        float step;
        if (st == Nation.O_OLD) {
            float k = r.nextFloat();
            along = r.range(3, 6);
            deep = r.range(4, 6);
            if (k < 0.04f) {
                kind = Region.B_CHURCH;
                along = 6;
                deep = 8;
                floors = 2;
            } else if (k < 0.45f) {
                kind = Region.B_SHOP;
                floors = r.range(1, 3);
            } else if (k < 0.55f) {
                kind = Region.B_OFFICE;
                floors = r.range(2, 4);
            } else {
                kind = Region.B_APARTMENT;
                floors = r.range(2, 4);
            }
            back = rt + 1.6f;
            attached = true;
            step = along;
        } else if (st == Nation.O_FRINGE) {
            step = r.range(7f, 12f);
            if (r.chance(0.35f)) return step;
            along = r.range(3, 4);
            deep = r.range(3, 4);
            kind = r.chance(0.15f) ? Region.B_FARMHOUSE : Region.B_HOUSE;
            floors = r.chance(0.4f) ? 2 : 1;
            back = rt + r.range(2.5f, 4.5f);
        } else {
            float k = r.nextFloat();
            if (k < 0.012f) {
                kind = Region.B_SCHOOL;
                along = 11;
                deep = 7;
                floors = 2;
                back = rt + 3;
                step = 13;
            } else if (k < 0.022f) {
                kind = Region.B_CHURCH;
                along = 6;
                deep = 8;
                floors = 2;
                back = rt + 2.5f;
                step = 8;
            } else if (k < 0.04f) {
                kind = Region.B_SHOP;
                along = r.range(4, 6);
                deep = 4;
                floors = 1;
                back = rt + 1.6f;
                step = along + 1;
            } else {
                kind = Region.B_HOUSE;
                along = r.range(3, 4);
                deep = r.range(3, 4);
                floors = r.chance(0.4f) ? 2 : 1;
                back = rt + r.range(2.2f, 3.2f);
                step = r.range(5f, 6.5f);
            }
        }
        float cxp = px + nx * (back + deep / 2f), cyp = py + ny * (back + deep / 2f);
        int w = alongX ? along : deep, h = alongX ? deep : along;
        int x = (int) StrictMath.floor(cxp - w / 2f) - X0, y = (int) StrictMath.floor(cyp - h / 2f) - Y0;
        if (!fits(x, y, w, h, attached)) {
            // a smaller building where the lot is tight (a corner, a bend)
            if (kind == Region.B_SCHOOL || kind == Region.B_CHURCH || w <= 3 && h <= 3) return step;
            w = StrictMath.max(3, w - 1);
            h = StrictMath.max(3, h - 1);
            x = (int) StrictMath.floor(cxp - w / 2f) - X0;
            y = (int) StrictMath.floor(cyp - h / 2f) - Y0;
            if (!fits(x, y, w, h, attached)) return step;
        }
        int b = c.addBuilding(x, y, w, h, kind, floors, roof(kind, r));
        if (b < 0) return step;
        // a drive or a path from its front to the road
        if (!attached) {
            float fx = px + nx * (back - 0.5f), fy = py + ny * (back - 0.5f);
            for (float s = 0; s <= back + 1; s += 0.7f) {
                int qx = (int) StrictMath.floor(fx - nx * s) - X0, qy = (int) StrictMath.floor(fy - ny * s) - Y0;
                if (qx < 0 || qy < 0 || qx >= S || qy >= S) break;
                int q = qy * S + qx;
                if (t[q] == Tile.YARD || t[q] == Tile.GRASS) t[q] = Tile.LOT;
                else if (Tile.roadish(t[q]) || t[q] == Tile.PAVEMENT) break;
            }
        }
        if (kind == Region.B_SCHOOL) // its playing field behind it
            for (int yy = y - 3; yy < y + h + 3; yy++)
                for (int xx = x - 3; xx < x + w + 3; xx++)
                    if (xx >= 0 && yy >= 0 && xx < S && yy < S && t[yy * S + xx] == Tile.YARD) t[yy * S + xx] = Tile.PARK;
        return step;
    }

    /** True if a building may stand on chunk tiles (x, y, w, h): open ground off the street, clear of other buildings. */
    private boolean fits(int x, int y, int w, int h, boolean attached) {
        if (x < 0 || y < 0 || x + w > S || y + h > S) return false;
        for (int yy = y - 1; yy <= y + h; yy++)
            for (int xx = x - 1; xx <= x + w; xx++) {
                boolean inside = xx >= x && yy >= y && xx < x + w && yy < y + h;
                if (xx < 0 || yy < 0 || xx >= S || yy >= S) {
                    if (inside) return false;
                    continue;
                }
                int i = yy * S + xx, k = t[i];
                if (keepClear(k)) return false;
                if (inside) {
                    if (hard(k) || mark[i] != 0 || facTile[i] || near[i] < 2) return false;
                } else if (!attached && k == Tile.BUILDING) return false;
            }
        return true;
    }

    private void fillBlock(int x0, int y0, int x1, int y1, Rng r) {
        if (x1 - x0 < 4 || y1 - y0 < 4) return;
        int d = c.district;
        float dn = (c.density & 15) / 15f;
        // the sidewalk round the block
        byte ring = d == Nation.D_RURAL ? Tile.GRASS : Tile.PAVEMENT;
        for (int x = x0; x <= x1; x++) {
            ground(x, y0, ring);
            ground(x, y1, ring);
        }
        for (int y = y0; y <= y1; y++) {
            ground(x0, y, ring);
            ground(x1, y, ring);
        }
        int ix0 = x0 + 1, iy0 = y0 + 1, ix1 = x1 - 1, iy1 = y1 - 1;
        switch (d) {
            case Nation.D_CORE: core(ix0, iy0, ix1, iy1, r, dn); break;
            case Nation.D_DENSE: dense(ix0, iy0, ix1, iy1, r, dn); break;
            case Nation.D_MIXED: mixed(ix0, iy0, ix1, iy1, r, dn); break;
            case Nation.D_SUBURB: suburb(ix0, iy0, ix1, iy1, r, dn); break;
            case Nation.D_INDUSTRIAL: industrial(ix0, iy0, ix1, iy1, r, dn); break;
            case Nation.D_PARK: park(ix0, iy0, ix1, iy1, r); break;
            case Nation.D_CAMPUS: campus(ix0, iy0, ix1, iy1, r, dn); break;
            default: rural(ix0, iy0, ix1, iy1, r, dn);
        }
    }

    private boolean city() {
        return kindOfSet == Region.S_CITY;
    }

    /** Downtown: towers and office blocks on paved plazas, taller with density, tallest in the capital. */
    private void core(int x0, int y0, int x1, int y1, Rng r, float dn) {
        fill(x0, y0, x1, y1, Tile.PLAZA);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        if (r.chance(bw * bh > 400 ? 0.03f : 0.06f)) { // a square with trees
            for (int y = y0 + 1; y < y1; y++) for (int x = x0 + 1; x < x1; x++) if (treeAt(X0 + x, Y0 + y, 0.12f)) ground(x, y, Tile.TREE);
            return;
        }
        int top = capital ? 30 : city() ? 18 : 6;
        if (bw >= 20 && bh >= 20 && r.chance(0.45f)) {
            // a big block: towers at the corners, slabs between them, and a public plaza in the middle
            int m = r.range(5, 7);
            for (int cyc = 0; cyc < 2; cyc++)
                for (int cxc = 0; cxc < 2; cxc++) {
                    int tx = cxc == 0 ? x0 : x1 - m + 1, ty = cyc == 0 ? y0 : y1 - m + 1;
                    boolean tall = r.chance(0.6f + 0.3f * dn);
                    int kind = tall ? Region.B_TOWER : Region.B_OFFICE;
                    int floors = tall ? 14 + r.nextInt(1 + (int) (top * (0.5f + dn * 0.6f))) : r.range(6, 10 + (int) (dn * 6));
                    build(tx, ty, m, m, kind, floors, roof(kind, r));
                }
            int dep = Math.max(3, m - 2), gap = 2;
            if (r.chance(0.7f)) {
                build(x0 + m + gap, y0, bw - 2 * (m + gap), dep, Region.B_OFFICE, r.range(5, 9 + (int) (dn * 6)), roof(Region.B_OFFICE, r));
                build(x0 + m + gap, y1 - dep + 1, bw - 2 * (m + gap), dep, Region.B_OFFICE, r.range(5, 9 + (int) (dn * 6)), roof(Region.B_OFFICE, r));
            }
            if (r.chance(0.5f)) {
                build(x0, y0 + m + gap, dep, bh - 2 * (m + gap), Region.B_SHOP, r.range(2, 4), roof(Region.B_SHOP, r));
                build(x1 - dep + 1, y0 + m + gap, dep, bh - 2 * (m + gap), Region.B_SHOP, r.range(2, 4), roof(Region.B_SHOP, r));
            }
            // the plaza: a ring of trees round its middle
            int px0 = x0 + m + 2, py0 = y0 + m + 2, px1 = x1 - m - 2, py1 = y1 - m - 2;
            for (int y = py0; y <= py1; y++)
                for (int x = px0; x <= px1; x++)
                    if ((x == px0 || x == px1 || y == py0 || y == py1) && (x + y) % 3 == 0) ground(x, y, Tile.TREE);
            return;
        }
        float mode = r.nextFloat();
        if (mode < 0.12f + 0.12f * dn) { // one big building on the whole block, set back behind a plaza
            int in = r.chance(0.5f) ? 1 : 0;
            boolean tower = r.chance(0.5f + 0.4f * dn);
            int kind = tower ? Region.B_TOWER : Region.B_OFFICE;
            int floors = tower ? 15 + r.nextInt(1 + (int) (top * (0.5f + dn * 0.7f))) : r.range(6, 9 + (int) (dn * 8));
            build(x0 + in, y0 + in, x1 - x0 + 1 - 2 * in, y1 - y0 + 1 - 2 * in, kind, floors, roof(kind, r));
            return;
        }
        for (int[] lot : split(r, x0, y0, x1, y1, r.range(3, 5), r.range(1, 3))) {
            int lw = lot[2] - lot[0] + 1, lh = lot[3] - lot[1] + 1;
            if (lw < 3 || lh < 3 || r.chance(0.06f)) continue;
            boolean tower = lw * lh >= 25 && r.chance(0.3f + 0.45f * dn);
            int kind, floors;
            if (tower) {
                kind = Region.B_TOWER;
                floors = 12 + r.nextInt(1 + (int) (top * (0.4f + dn * 0.6f)));
                if (r.chance(0.12f * dn)) floors += r.range(10, top);
            } else if (lw * lh <= 16 && r.chance(0.4f)) {
                kind = Region.B_SHOP;
                floors = r.range(2, 5);
            } else {
                kind = Region.B_OFFICE;
                floors = r.range(5, 7 + (int) (dn * 9));
            }
            build(lot[0], lot[1], lw, lh, kind, floors, roof(kind, r));
        }
    }

    /** Dense residential: perimeter blocks of flats round a courtyard, shops and offices among them. */
    private void dense(int x0, int y0, int x1, int y1, Rng r, float dn) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        if (w < 9 || h < 9) {
            mixed(x0, y0, x1, y1, r, dn);
            return;
        }
        fill(x0, y0, x1, y1, Tile.YARD);
        int dep = r.range(3, 4);
        int lo = city() ? 4 : 2, hi = city() ? 5 + (int) (dn * 7) : 4;
        row(x0, y0, x1, y0 + dep - 1, true, r, lo, hi);
        row(x0, y1 - dep + 1, x1, y1, true, r, lo, hi);
        row(x0, y0 + dep, x0 + dep - 1, y1 - dep, false, r, lo, hi);
        row(x1 - dep + 1, y0 + dep, x1, y1 - dep, false, r, lo, hi);
        // the courtyard: gardens, and in a big block a building or two inside
        int ix0 = x0 + dep + 1, iy0 = y0 + dep + 1, ix1 = x1 - dep - 1, iy1 = y1 - dep - 1;
        if (ix1 - ix0 >= 8 && iy1 - iy0 >= 8) {
            for (int[] lot : split(r, ix0 + 1, iy0 + 1, ix1 - 1, iy1 - 1, 5, 2)) {
                int lw = lot[2] - lot[0] + 1, lh = lot[3] - lot[1] + 1;
                if (lw < 4 || lh < 4 || r.chance(0.45f)) continue;
                int kind = r.chance(0.12f) ? Region.B_SCHOOL : Region.B_APARTMENT;
                build(lot[0], lot[1], lw, lh, kind, kind == Region.B_SCHOOL ? 3 : r.range(lo, hi), roof(kind, r));
            }
        }
        for (int y = iy0; y <= iy1; y++)
            for (int x = ix0; x <= ix1; x++) if (t[y * S + x] == Tile.YARD && treeAt(X0 + x, Y0 + y, 0.08f)) t[y * S + x] = Tile.TREE;
    }

    /** A row of attached buildings filling (x0, y0)-(x1, y1) along its long side. */
    private void row(int x0, int y0, int x1, int y1, boolean horiz, Rng r, int lo, int hi) {
        int a = horiz ? x0 : y0, end = horiz ? x1 : y1;
        while (a <= end) {
            int len = r.range(4, 8);
            if (end - (a + len - 1) < 4) len = end - a + 1;
            int kind, floors;
            float k = r.nextFloat();
            if (k < 0.16f) {
                kind = Region.B_SHOP;
                floors = r.range(2, 3);
            } else if (k < 0.27f) {
                kind = Region.B_OFFICE;
                floors = r.range(lo, hi);
            } else {
                kind = Region.B_APARTMENT;
                floors = r.range(lo, hi);
            }
            if (horiz) build(a, y0, len, y1 - y0 + 1, kind, floors, roof(kind, r));
            else build(x0, a, x1 - x0 + 1, len, kind, floors, roof(kind, r));
            a += len;
        }
    }

    /** Mixed: flats, shops and the odd office, church or school on lots; a town's centre is lower and has more shops. */
    private void mixed(int x0, int y0, int x1, int y1, Rng r, float dn) {
        fill(x0, y0, x1, y1, Tile.PAVEMENT);
        boolean town = !city();
        int lo = town ? 2 : 3, hi = town ? 3 + (int) (dn * 2) : 4 + (int) (dn * 5);
        for (int[] lot : split(r, x0, y0, x1, y1, 3, 4)) {
            int lw = lot[2] - lot[0] + 1, lh = lot[3] - lot[1] + 1;
            if (lw < 3 || lh < 3) continue;
            if (r.chance(0.07f)) {
                for (int y = lot[1]; y <= lot[3]; y++) for (int x = lot[0]; x <= lot[2]; x++) ground(x, y, Tile.LOT);
                continue;
            }
            int kind, floors;
            float k = r.nextFloat();
            if (k < 0.03f && lw * lh > 30) { kind = Region.B_MALL; floors = 2; }
            else if (k < 0.07f) { kind = r.chance(0.5f) ? Region.B_CHURCH : Region.B_SCHOOL; floors = 2; }
            else if (k < (town ? 0.5f : 0.33f)) { kind = Region.B_SHOP; floors = r.range(1, town ? 2 : 3); }
            else if (k < (town ? 0.58f : 0.43f)) { kind = Region.B_OFFICE; floors = r.range(lo, hi); }
            else { kind = Region.B_APARTMENT; floors = r.range(lo, hi); }
            build(lot[0], lot[1], lw, lh, kind, floors, roof(kind, r));
        }
    }

    /** Suburbs: detached houses in rows along the long sides of the block, gardens behind, now and then a school or church. */
    private void suburb(int x0, int y0, int x1, int y1, Rng r, float dn) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        fill(x0, y0, x1, y1, Tile.YARD);
        float k = r.nextFloat();
        boolean village = kindOfSet == Region.S_VILLAGE;
        if (k < 0.05f) { // a playing field or small park
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) ground(x, y, treeAt(X0 + x, Y0 + y, 0.1f) ? Tile.TREE : Tile.PARK);
            return;
        }
        if (k < (village ? 0.12f : 0.08f) && w >= 8 && h >= 8) { // a school, church or corner shops
            int kind = village ? (r.chance(0.6f) ? Region.B_CHURCH : Region.B_SHOP) : (r.chance(0.5f) ? Region.B_SCHOOL : Region.B_CHURCH);
            int bw = StrictMath.min(w - 2, kind == Region.B_SCHOOL ? 12 : 7), bh = StrictMath.min(h - 2, kind == Region.B_SCHOOL ? 7 : 5);
            fill(x0, y0, x1, y1, Tile.LOT);
            build(x0 + 1, y0 + 1, bw, bh, kind, kind == Region.B_SHOP ? 1 : 2, roof(kind, r));
            if (kind == Region.B_SCHOOL) for (int y = y0 + bh + 2; y <= y1; y++) for (int x = x0; x <= x1; x++) ground(x, y, Tile.PARK);
            return;
        }
        boolean wide = w >= h;
        int len = wide ? w : h, dep = wide ? h : w;
        if (dep >= 19) { // a deep superblock: a lane down the middle with houses both sides of it
            int mid = (wide ? y0 + y1 : x0 + x1) / 2;
            if (wide) {
                for (int x = x0; x <= x1; x++) ground(x, mid, Tile.PAVEMENT);
                houses(x0, y0, x1, mid - 1, r, dn);
                houses(x0, mid + 1, x1, y1, r, dn);
            } else {
                for (int y = y0; y <= y1; y++) ground(mid, y, Tile.PAVEMENT);
                houses(x0, y0, mid - 1, y1, r, dn);
                houses(mid + 1, y0, x1, y1, r, dn);
            }
        } else houses(x0, y0, x1, y1, r, dn);
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) if (t[y * S + x] == Tile.YARD && treeAt(X0 + x, Y0 + y, 0.05f)) t[y * S + x] = Tile.TREE;
    }

    /** Detached houses in one or two rows along the long sides of (x0, y0)-(x1, y1), drives to the front. */
    private void houses(int x0, int y0, int x1, int y1, Rng r, float dn) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        boolean wide = w >= h;
        int len = wide ? w : h, dep = wide ? h : w;
        int lotW = dn > 0.6f ? r.range(4, 5) : r.range(5, 6);
        int rows = dep >= 9 ? 2 : 1;
        for (int rw = 0; rw < rows; rw++) {
            for (int p = 0; p + 4 <= len; p += lotW) {
                int hw = StrictMath.min(lotW - 1, r.range(3, 4)), hd = StrictMath.min(r.range(3, 4), dep / rows - 1);
                if (hd < 3) continue;
                int along = p + (lotW - 1 - hw) / 2;
                int across = rw == 0 ? 1 : dep - 1 - hd;
                int x, y, bw, bh;
                if (wide) { x = x0 + along; y = y0 + across; bw = hw; bh = hd; }
                else { x = x0 + across; y = y0 + along; bw = hd; bh = hw; }
                if (x + bw - 1 > x1 || y + bh - 1 > y1) continue;
                int b = build(x, y, bw, bh, Region.B_HOUSE, r.chance(0.35f + dn * 0.3f) ? 2 : 1, roof(Region.B_HOUSE, r));
                if (b < 0) continue;
                // a drive from the house to the street
                if (wide && x + bw <= x1) for (int yy = rw == 0 ? y0 : y; yy <= (rw == 0 ? y + bh - 1 : y1); yy++) driveway(x + bw, yy);
                else if (!wide && y + bh <= y1) for (int xx = rw == 0 ? x0 : x; xx <= (rw == 0 ? x + bw - 1 : x1); xx++) driveway(xx, y + bh);
            }
        }
    }

    private void driveway(int x, int y) {
        if (x < 0 || y < 0 || x >= S || y >= S) return;
        if (t[y * S + x] == Tile.YARD) t[y * S + x] = Tile.LOT;
    }

    /** Industry: warehouses and sheds with loading yards on big lots, a few offices. */
    private void industrial(int x0, int y0, int x1, int y1, Rng r, float dn) {
        fill(x0, y0, x1, y1, Tile.LOT);
        for (int[] lot : split(r, x0, y0, x1, y1, 6, 3)) {
            int lw = lot[2] - lot[0] + 1, lh = lot[3] - lot[1] + 1;
            if (lw < 4 || lh < 4) continue;
            float k = r.nextFloat();
            if (lw * lh > 160) k = 0.3f + k * 0.7f; // big lots get sheds
            if (k < 0.12f) continue; // a yard
            if (k < 0.24f) {
                int bw = StrictMath.min(lw, r.range(4, 7)), bh = StrictMath.min(lh, r.range(4, 6));
                build(lot[0], lot[1], bw, bh, Region.B_OFFICE, r.range(2, 3), roof(Region.B_OFFICE, r));
                continue;
            }
            // the shed leaves an apron on one long side for lorries
            int bw = lw, bh = lh;
            if (lw >= lh) bh = StrictMath.max(3, lh - r.range(2, 3));
            else bw = StrictMath.max(3, lw - r.range(2, 3));
            build(lot[0], lot[1], bw, bh, Region.B_WAREHOUSE, r.chance(0.2f) ? 3 : r.range(1, 2), roof(Region.B_WAREHOUSE, r));
        }
    }

    /** Parks: lawns, clumps of trees, paths, sometimes a pond. */
    private void park(int x0, int y0, int x1, int y1, Rng r) {
        int mx = (x0 + x1) / 2 + r.range(-3, 3), my = (y0 + y1) / 2 + r.range(-3, 3);
        boolean pond = (x1 - x0) >= 20 && (y1 - y0) >= 20 && r.chance(0.5f);
        float px = mx + r.range(-6f, 6f), py = my + r.range(-6f, 6f), pr = r.range(4f, 7f);
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) {
                byte k;
                if (x == mx || y == my) k = Tile.PLAZA;
                else if (pond && (x - px) * (x - px) + (y - py) * (y - py) * 1.4f < pr * pr) k = Tile.WATER;
                else k = treeAt(X0 + x, Y0 + y, 0.13f) ? Tile.TREE : Tile.PARK;
                ground(x, y, k);
            }
    }

    /** A campus: large teaching and office buildings on lawns, car parks. */
    private void campus(int x0, int y0, int x1, int y1, Rng r, float dn) {
        fill(x0, y0, x1, y1, Tile.PARK);
        for (int[] lot : split(r, x0, y0, x1, y1, 8, 3)) {
            int lw = lot[2] - lot[0] + 1, lh = lot[3] - lot[1] + 1;
            if (lw < 6 || lh < 6) continue;
            float k = r.nextFloat();
            if (k < 0.2f) {
                for (int y = lot[1] + 1; y < lot[3]; y++) for (int x = lot[0] + 1; x < lot[2]; x++) ground(x, y, Tile.LOT);
                continue;
            }
            if (k < 0.32f) continue;
            int kind = r.chance(0.55f) ? Region.B_SCHOOL : Region.B_OFFICE;
            build(lot[0] + 1, lot[1] + 1, lw - 2, lh - 2, kind, r.range(3, 4 + (int) (dn * 4)), roof(kind, r));
        }
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) if (t[y * S + x] == Tile.PARK && treeAt(X0 + x, Y0 + y, 0.08f)) t[y * S + x] = Tile.TREE;
    }

    /** The fringe: houses on big plots, smallholdings and fields. */
    private void rural(int x0, int y0, int x1, int y1, Rng r, float dn) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        if (r.chance(0.15f)) {
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) ground(x, y, Tile.FARM);
            return;
        }
        fill(x0, y0, x1, y1, Tile.GRASS);
        boolean wide = w >= h;
        int len = wide ? w : h, dep = wide ? h : w;
        int rows = dep >= 12 ? 2 : 1;
        for (int rw = 0; rw < rows; rw++)
            for (int p = r.range(0, 3); p + 5 <= len; p += r.range(6, 10)) {
                if (r.chance(0.25f)) continue;
                int hw = r.range(3, 4), hd = r.range(3, 4);
                int across = rw == 0 ? 1 : dep - 1 - hd;
                int x = wide ? x0 + p : x0 + across, y = wide ? y0 + across : y0 + p;
                int bw = wide ? hw : hd, bh = wide ? hd : hw;
                if (x + bw - 1 > x1 || y + bh - 1 > y1) continue;
                for (int yy = y - 1; yy <= y + bh; yy++)
                    for (int xx = x - 1; xx <= x + bw; xx++)
                        if (xx >= x0 && yy >= y0 && xx <= x1 && yy <= y1) ground(xx, yy, Tile.YARD);
                boolean farm = r.chance(0.15f);
                build(x, y, bw, bh, farm ? Region.B_FARMHOUSE : Region.B_HOUSE, r.chance(0.4f) ? 2 : 1, roof(farm ? Region.B_FARMHOUSE : Region.B_HOUSE, r));
            }
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) if (t[y * S + x] == Tile.GRASS && treeAt(X0 + x, Y0 + y, 0.06f)) t[y * S + x] = Tile.TREE;
    }

    /** Splits a rectangle into lots with a one-tile gap between them (RegionGen's split, on the block's own stream). */
    private static java.util.List<int[]> split(Rng r, int x0, int y0, int x1, int y1, int minSide, int depth) {
        java.util.List<int[]> out = new java.util.ArrayList<int[]>();
        splitInto(r, out, x0, y0, x1, y1, minSide, depth);
        return out;
    }

    private static void splitInto(Rng r, java.util.List<int[]> out, int x0, int y0, int x1, int y1, int minSide, int depth) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        if (depth <= 0 || (w < minSide * 2 + 1 && h < minSide * 2 + 1) || (depth < 3 && r.chance(0.15f))) {
            out.add(new int[]{x0, y0, x1, y1});
            return;
        }
        if (w >= h && w >= minSide * 2 + 1) {
            int cut = x0 + r.range(minSide, w - minSide - 1);
            splitInto(r, out, x0, y0, cut - 1, y1, minSide, depth - 1);
            splitInto(r, out, cut + 1, y0, x1, y1, minSide, depth - 1);
        } else if (h >= minSide * 2 + 1) {
            int cut = y0 + r.range(minSide, h - minSide - 1);
            splitInto(r, out, x0, y0, x1, cut - 1, minSide, depth - 1);
            splitInto(r, out, x0, cut + 1, x1, y1, minSide, depth - 1);
        } else out.add(new int[]{x0, y0, x1, y1});
    }

    /** A new building's roof on a national map: one of its kind's colours (content.ini's [building] roofs@national). */
    static int roof(int kind, Rng r) {
        return Data.roof(kind, r, true);
    }

    // ------------------------------------------------------------------ 6. farmsteads

    private boolean natural(int k) {
        return k == Tile.GRASS || k == Tile.FARM || k == Tile.FOREST || k == Tile.TREE || k == Tile.SAND;
    }

    private void farms() {
        int set = n.secSettlement[sec];
        if (set >= 0 && n.district[sec] == Nation.D_NONE) return; // a site
        if (n.built(sec)) return;
        for (int j = 0; j < 4; j++)
            for (int i = 0; i < 4; i++) {
                int gx = cx * 4 + i, gy = cy * 4 + j;
                int k = n.cover[gy * n.cw + gx];
                float p = k == Nation.C_FARM ? 0.09f : k == Nation.C_GRASS ? 0.03f : 0;
                if (p == 0 || Rng.unit(seed ^ 0xFA4L, gx, gy) >= p) continue;
                Rng r = new Rng(Rng.hash(seed ^ 0xFA5L, gx, gy));
                farmstead(i * 16 + r.range(1, 3), j * 16 + r.range(1, 5), r);
            }
    }

    /** A farmhouse and barn round a yard at chunk tile (x, y) (13 x 9 tiles), if the ground is open. */
    private boolean farmstead(int x, int y, Rng r) {
        if (x < 1 || y < 1 || x + 13 > S - 1 || y + 9 > S - 1) return false;
        for (int yy = y; yy < y + 9; yy++) for (int xx = x; xx < x + 13; xx++) if (!natural(t[yy * S + xx]) || mark[yy * S + xx] != 0) return false;
        // the yard with rounded corners, a windbreak of trees round it here and there
        for (int yy = y - 1; yy < y + 10; yy++)
            for (int xx = x - 1; xx < x + 14; xx++) {
                float dx = (xx - x - 6) / 6.6f, dy = (yy - y - 4) / 4.6f;
                float e = dx * dx * dx * dx + dy * dy * dy * dy;
                int i = yy * S + xx;
                if (e <= 1) t[i] = r.chance(0.12f) ? Tile.LOT : Tile.YARD;
                else if (natural(t[i]) && mark[i] == 0 && r.chance(0.3f)) t[i] = Tile.TREE;
            }
        // the house and the barn either way round, of their own sizes, and now and then a shed or a second barn
        boolean flip = r.chance(0.5f);
        int hw = r.range(3, 5), hh = r.range(3, 4), bw = r.range(4, 6), bh = r.range(4, 7);
        build(flip ? x + 13 - 1 - hw : x + 1, y + r.range(1, 9 - hh - 1), hw, hh, Region.B_FARMHOUSE, r.chance(0.5f) ? 2 : 1, roof(Region.B_FARMHOUSE, r));
        int bx = flip ? x + 1 : x + 13 - 1 - bw;
        build(bx, y + 1, bw, Math.min(bh, 7), Region.B_BARN, 2, roof(Region.B_BARN, r));
        if (r.chance(0.45f)) build(flip ? x + 13 - 1 - 3 : x + 1, y + 9 - 3, r.range(2, 3), 2, Region.B_WAREHOUSE, 1, roof(Region.B_WAREHOUSE, r));
        farmTrack(x, y);
        return true;
    }

    /**
     * A gravel track from a farmyard (13 x 9 from chunk tile x, y) to the nearest road in the chunk: out of the yard's
     * side facing the road, square to it, then bending gently round to meet the road the shortest way (a quadratic
     * curve), cutting a gap where it passes a hedge. Short (none if no road is within reach) and over open ground
     * only. The tiles keep their ground: the curve is kept on the chunk for drawing (Chunk.tracks).
     */
    private void farmTrack(int x, int y) {
        // the nearest point on a road through the chunk (not a highway), and how far its tarmac reaches (tiles)
        RoadGraph g = n.roads;
        if (g.chunkEdgeStart == null || g.chunkW != n.sw) return;
        float mx = x + 6.5f, my = y + 4.5f, wx = X0 + mx, wy = Y0 + my;
        float bd = 44 * 44, rx = 0, ry = 0, half = 0;
        for (int k = g.chunkEdgeStart[sec]; k < g.chunkEdgeStart[sec + 1]; k++) {
            int e = g.chunkEdge[k];
            if (g.ekind[e] == RoadGraph.HIGHWAY || g.ebridge[e]) continue;
            float ax = g.nx[g.ea[e]] / 16, ay = g.ny[g.ea[e]] / 16, ex = g.nx[g.eb[e]] / 16 - ax, ey = g.ny[g.eb[e]] / 16 - ay, l2 = ex * ex + ey * ey;
            float u = l2 <= 0 ? 0 : StrictMath.max(0, StrictMath.min(1, ((wx - ax) * ex + (wy - ay) * ey) / l2));
            float qx = ax + ex * u - wx, qy = ay + ey * u - wy, d2 = qx * qx + qy * qy;
            if (d2 < bd) {
                bd = d2;
                rx = qx + mx;
                ry = qy + my;
                half = g.ehalf[e] == NationGen.LANE_HALF && g.ekind[e] == RoadGraph.STREET ? 0.7f : g.ehalf[e] / 16f;
            }
        }
        if (half == 0) return;
        // it ends at the tarmac's edge
        float d0 = (float) Math.sqrt(bd);
        if (d0 <= half + 2) return;
        rx -= (rx - mx) / d0 * half;
        ry -= (ry - my) / d0 * half;
        // the sides in order of how squarely they face the road: the first a clear curve leaves by
        float dx = rx - mx, dy = ry - my;
        int[][] sides = Math.abs(dx) * 9 > Math.abs(dy) * 13
                ? new int[][]{{dx > 0 ? 1 : -1, 0}, {0, dy > 0 ? 1 : -1}, {0, dy > 0 ? -1 : 1}}
                : new int[][]{{0, dy > 0 ? 1 : -1}, {dx > 0 ? 1 : -1, 0}, {dx > 0 ? -1 : 1, 0}};
        float[] pts = new float[2 * 24];
        for (int[] sd : sides) {
            // from just inside the yard's rim, out of the middle of that side
            float sx = sd[0] != 0 ? mx + sd[0] * 5.5f : mx, sy = sd[1] != 0 ? my + sd[1] * 3.5f : my;
            float ex = rx - sx, ey = ry - sy, d = (float) Math.sqrt(ex * ex + ey * ey);
            if (ex * sd[0] + ey * sd[1] < 0.2f * d) continue; // the road lies behind that side
            float reach = Math.min(d * 0.5f, 9);
            float qx = Math.max(0.5f, Math.min(S - 0.5f, sx + sd[0] * reach)), qy = Math.max(0.5f, Math.min(S - 0.5f, sy + sd[1] * reach));
            int np = Math.max(3, Math.min(24, (int) (d / 2.5f) + 2));
            for (int k = 0; k < np; k++) {
                float u = k / (float) (np - 1), a0 = (1 - u) * (1 - u), a1 = 2 * u * (1 - u), a2 = u * u;
                pts[2 * k] = a0 * sx + a1 * qx + a2 * rx;
                pts[2 * k + 1] = a0 * sy + a1 * qy + a2 * ry;
            }
            if (!trackClear(pts, np, false)) continue;
            trackClear(pts, np, true); // gaps in the hedges it passes
            float[] old = c.tracks;
            int o = old == null ? 0 : old.length;
            float[] tr = old == null ? new float[1 + 2 * np] : java.util.Arrays.copyOf(old, o + 1 + 2 * np);
            tr[o] = np;
            System.arraycopy(pts, 0, tr, o + 1, 2 * np);
            c.tracks = tr;
            return;
        }
    }

    /**
     * Whether every tile a track's curve passes over is open ground, the yard or the road (with cut, it cuts the
     * gaps in the hedges instead).
     */
    private boolean trackClear(float[] pts, int np, boolean cut) {
        for (int k = 0; k + 1 < np; k++) {
            float ax = pts[2 * k], ay = pts[2 * k + 1], bx = pts[2 * k + 2], by = pts[2 * k + 3];
            int steps = (int) (Math.max(Math.abs(bx - ax), Math.abs(by - ay)) * 3) + 1;
            for (int q = 0; q <= steps; q++) {
                int tx = (int) (ax + (bx - ax) * q / steps), ty = (int) (ay + (by - ay) * q / steps);
                if (tx < 0 || ty < 0 || tx >= S || ty >= S) return false;
                int i = ty * S + tx, kk = t[i];
                if (cut) {
                    if (kk == Tile.TREE || kk == Tile.FOREST) t[i] = Tile.GRASS;
                    continue;
                }
                boolean ok = kk == Tile.YARD || kk == Tile.LOT || kk == Tile.ROAD || kk == Tile.GRASS || kk == Tile.FARM || kk == Tile.TREE || kk == Tile.FOREST;
                if (!ok || mark[i] != 0 && (mark[i] & 1) == 0 || bld[i] != 0) return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ 9. residents

    /** Residential weight per tile-floor, in thousandths, by building kind. */
    private static int weight(int kind) {
        switch (kind) {
            case Region.B_HOUSE:
            case Region.B_APARTMENT:
            case Region.B_FARMHOUSE: return 1000;
            case Region.B_TOWER: return 400;
            case Region.B_SHOP: return 250;
            case Region.B_OFFICE: return 40;
            default: return 0;
        }
    }

    private void residents() {
        int R = n.residents[sec];
        int set = n.secSettlement[sec];
        if (set >= 0 && n.district[sec] == Nation.D_NONE) { // a site: its people are in its national buildings
            c.elsewhere = R;
            return;
        }
        if (R <= 0) return;
        long[] w = new long[c.bCount];
        long sum = 0;
        for (int pass = 0; pass < 3 && sum == 0; pass++) {
            if (pass == 2) {
                // nowhere to live yet: a cottage on open ground
                if (!cottage()) {
                    c.elsewhere = R;
                    return;
                }
                w = new long[c.bCount];
            }
            for (int i = 0; i < c.bCount; i++) {
                long area = (long) c.bw[i] * c.bh[i] * c.bfloors[i];
                w[i] = area * (pass == 0 ? weight(c.bkind[i]) : 1);
                sum += w[i];
            }
        }
        // largest remainders, ties to the earlier building: exactly R in all
        int m = c.bCount;
        long given = 0;
        long[] rem = new long[m];
        for (int i = 0; i < m; i++) {
            long v = R * w[i];
            c.bres[i] = (int) (v / sum);
            given += c.bres[i];
            rem[i] = (v % sum) * 1024 + (1023 - StrictMath.min(1023, i)); // remainder, then the earlier first
        }
        int left = (int) (R - given);
        if (left > 0) {
            Integer[] order = new Integer[m];
            for (int i = 0; i < m; i++) order[i] = i;
            final long[] rr = rem;
            Arrays.sort(order, new java.util.Comparator<Integer>() {
                public int compare(Integer a, Integer b) {
                    if (rr[a] != rr[b]) return rr[a] > rr[b] ? -1 : 1;
                    return a - b;
                }
            });
            for (int k = 0; k < left; k++) c.bres[order[k % m]]++;
        }
    }

    /** A small house on the first open spot found (for a sector with people and nowhere for them). */
    private boolean cottage() {
        int start = Rng.hashInt(seed, sec, 0xC077, 64);
        for (int step : new int[]{8, 2})
            for (int k = 0; k < S * S / (step * step); k++) {
                int q = (k + start) % (S * S / (step * step));
                int x = (q % (S / step)) * step, y = (q / (S / step)) * step;
                if (x < 1 || y < 1 || x + 4 > S - 1 || y + 4 > S - 1) continue;
                boolean ok = true;
                for (int yy = y; yy < y + 4 && ok; yy++) for (int xx = x; xx < x + 4; xx++) if (hard(t[yy * S + xx]) || mark[yy * S + xx] != 0) ok = false;
                if (!ok) continue;
                if (build(x + 1, y + 1, 3, 3, Region.B_HOUSE, 1, 0xFF8C4A3C) >= 0) return true;
            }
        return false;
    }

    // ------------------------------------------------------------------ 7. doors, 8. nav

    private void doors() {
        for (int b = 0; b < c.bCount; b++) {
            int x0 = c.bx[b], y0 = c.by[b], x1 = x0 + c.bw[b] - 1, y1 = y0 + c.bh[b] - 1;
            int mx = (x0 + x1) / 2, my = (y0 + y1) / 2;
            int[][] cand = {{mx, y1 + 1}, {mx, y0 - 1}, {x0 - 1, my}, {x1 + 1, my}};
            float best = -1;
            for (int[] p : cand) {
                if (p[0] < 0 || p[1] < 0 || p[0] >= S || p[1] >= S) continue;
                int k = t[p[1] * S + p[0]];
                if (!Tile.walkable(k)) continue;
                float score = (k == Tile.PAVEMENT || k == Tile.LOT || k == Tile.PLAZA) ? 2 : 1;
                if (score > best) {
                    best = score;
                    c.doorX[b] = (byte) p[0];
                    c.doorY[b] = (byte) p[1];
                }
            }
            if (c.doorX[b] < 0)
                for (int y = y0 - 1; y <= y1 + 1 && c.doorX[b] < 0; y++)
                    for (int x = x0 - 1; x <= x1 + 1; x++)
                        if (x >= 0 && y >= 0 && x < S && y < S && Tile.walkable(t[y * S + x])) {
                            c.doorX[b] = (byte) x;
                            c.doorY[b] = (byte) y;
                            break;
                        }
        }
    }

    private void nav() {
        int N = Chunk.NAVS, R = Region.NAV;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int open = 0, road = 0;
                for (int dy = 0; dy < R; dy++)
                    for (int dx = 0; dx < R; dx++) {
                        int k = t[(y * R + dy) * S + x * R + dx];
                        if (Tile.walkable(k)) open++;
                        if (Tile.roadish(k)) road++;
                    }
                c.nav[y * N + x] = (byte) (open < 2 ? 0 : road >= 2 ? 2 : 1);
            }
    }
}
