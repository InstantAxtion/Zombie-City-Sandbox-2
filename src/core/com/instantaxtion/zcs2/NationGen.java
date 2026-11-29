package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds the coarse national layer (a Nation) of a real-scale country from a seed: terrain on a 16-tile grid with
 * its features sized in km, rivers and the coast, settlements sized for their people with a district raster and
 * residents for every 64-tile sector, facilities in lattice blocks, large sites, highways and railways found by A*
 * on a 64-tile cost grid, and the street lattice of every settlement as a graph (no tiles).
 * The same size, preset and seed always build the same nation, on any number of threads.
 */
public final class NationGen {
    private static final float CKM = Nation.KM / Nation.CELL; // coarse cells per km
    private static final float SECTOR_KM2 = (Nation.SECT / Nation.KM) * (Nation.SECT / Nation.KM);
    private static final int MODE_ROAD = 0, MODE_RAIL = 1;

    private final Nation n;
    private final RoadGraph roads;
    private final Rng rng;
    private final Noise nBase, nRidge, nLake, nForest, nFarm, nDist, nInd, nPark, nWob;
    private final int W, CW, SW, preset, biome, islandCount;
    private final boolean archipelago;
    /** Offshore islands as (x, y, radius) in coarse cells, raised out of the sea. */
    private float[] isl = new float[0];
    private final long seed;
    private final int threads;
    private float[] hgt; // coarse heights while building
    private float[] farmMid; // farm noise on every other cell corner
    private int farmM;
    private int side;
    private float riverBias;

    // per sector, while building
    private int[] cWater, cDeep, cRock, cForest; // coarse cells of each kind (0..16)
    private float[] secD; // normalised distance from the settlement's nuclei (built sectors)
    private short[] reserved; // facility blocks taken in each sector (bit per block; -1 = the whole sector)
    private int[] roadNode; // a junction in the sector, for joining roads to
    private short[] roadOwner; // the settlement whose lattice that junction is (-1 highway, -2 country road)
    private boolean[] corridor, railCell;
    private boolean districtsDone;
    private RoadGraph.LongIntMap lat, hwNodeAt, railNodeAt;
    private final List<int[]> interstates = new ArrayList<int[]>(); // cell paths, then sa, sb appended
    private final List<List<Integer>> attach = new ArrayList<List<Integer>>(); // per settlement: nodes roads join at

    private NationGen(int size, int preset, long seed, int threads) {
        n = new Nation(size, preset, seed);
        roads = n.roads;
        this.preset = Data.terrain(preset); // (the kind of land: a preset of content.ini's may reuse one)
        Data.Preset dp = Data.preset(preset);
        biome = dp.biome;
        islandCount = dp.islands;
        archipelago = dp.archipelago;
        this.seed = seed;
        this.threads = Math.max(1, threads);
        rng = new Rng(seed * 131 + preset * 17 + size);
        nBase = new Noise(seed + 101);
        nRidge = new Noise(seed + 102);
        nLake = new Noise(seed + 103);
        nForest = new Noise(seed + 104);
        nFarm = new Noise(seed + 105);
        nDist = new Noise(seed + 106);
        nInd = new Noise(seed + 107);
        nPark = new Noise(seed + 108);
        nWob = new Noise(seed + 109);
        W = size;
        CW = n.cw;
        SW = n.sw;
    }

    public static Nation generate(int size, int preset, long seed) {
        return generate(size, preset, seed, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
    }

    public static Nation generate(int size, int preset, long seed, int threads) {
        long t0 = System.nanoTime();
        NationGen g = new NationGen(size, preset, seed, threads);
        g.terrain();
        g.lap("terrain");
        g.rivers();
        g.lap("rivers");
        g.finishTerrain();
        g.landmasses();
        g.lap("finishTerrain");
        g.placeCities();
        g.lap("placeCities");
        g.interstatePaths();
        g.lap("interstatePaths");
        g.placeTowns();
        g.islandTowns();
        g.lap("placeTowns");
        g.placeSites();
        g.lap("placeSites");
        g.placeVillages();
        g.lap("placeVillages");
        g.districts();
        g.lap("districts");
        g.streetMasks();
        g.lap("streetMasks");
        g.facilities();
        g.landmarks();
        g.lap("facilities");
        g.lattice();
        g.lap("lattice");
        g.bridges();
        g.lap("bridges");
        g.hubs();
        g.lap("hubs");
        g.sites();
        g.lap("sites");
        g.interstateRoads();
        g.lap("interstateRoads");
        g.connectors();
        g.lap("connectors");
        g.exits();
        g.lap("exits");
        g.joinIslands();
        g.famousBridge();
        g.lanes();
        g.lap("joinIslands");
        g.railways();
        g.crossings();
        g.lap("railways");
        g.landUse();
        g.lap("landUse");
        g.finishGraphs();
        g.lap("finishGraphs");
        g.ferryTerminals();
        g.lap("ferryTerminals");
        g.summaries();
        g.lap("summaries");
        g.countryside();
        g.lap("countryside");
        g.statesAndNetworks();
        g.powerLines();
        g.lap("statesAndNetworks");
        g.doors();
        g.lap("doors");
        g.hgt = null;
        g.mass = null;
        g.farmMid = null;
        g.n.buildMs = (System.nanoTime() - t0) / 1000000;
        return g.n;
    }

    // ------------------------------------------------------------------ helpers

    private static final boolean PROFILE = System.getenv("NATION_PROFILE") != null;
    private long lapT = System.nanoTime();

    private void lap(String what) {
        long t = System.nanoTime();
        if (PROFILE) System.out.printf("  %-18s %6.0f ms%n", what, (t - lapT) / 1e6);
        lapT = t;
    }


    private interface Rows {
        void row(int y);
    }

    /** Runs job for every row in 0..count-1, split over the threads (each row depends only on its inputs). */
    private void rows(final int count, final Rows job) {
        if (threads <= 1) {
            for (int y = 0; y < count; y++) job.row(y);
            return;
        }
        Thread[] ts = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            final int t0 = t;
            ts[t] = new Thread(new Runnable() {
                public void run() {
                    for (int y = t0; y < count; y += threads) job.row(y);
                }
            });
            ts[t].start();
        }
        for (Thread t : ts) {
            try {
                t.join();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /** Octaves from..to-1 of fractal value noise (amplitude halving, frequency x2.03, like Noise.fbm). */
    private static float oct(Noise nz, float x, float y, int from, int to) {
        float sum = 0, amp = 1, f = 1;
        for (int i = 0; i < to; i++) {
            if (i >= from) sum += nz.value(x * f + i * 17.3f, y * f - i * 9.1f) * amp;
            amp *= 0.5f;
            f *= 2.03f;
        }
        return sum;
    }

    private static float norm(int octaves) {
        float s = 0, a = 1;
        for (int i = 0; i < octaves; i++) {
            s += a;
            a *= 0.5f;
        }
        return s;
    }

    private static float bilerp(float[] g, int gw, float gx, float gy) {
        int x0 = Math.min(gw - 2, (int) gx), y0 = Math.min(gw - 2, (int) gy);
        float ax = gx - x0, ay = gy - y0;
        int i = y0 * gw + x0;
        float top = g[i] + (g[i + 1] - g[i]) * ax, bot = g[i + gw] + (g[i + gw + 1] - g[i + gw]) * ax;
        return top + (bot - top) * ay;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private int cellAt(float tx, float ty) {
        return clamp((int) ty / Nation.CELL, 0, CW - 1) * CW + clamp((int) tx / Nation.CELL, 0, CW - 1);
    }

    private int secAt(float tx, float ty) {
        return clamp((int) ty / Nation.SECT, 0, SW - 1) * SW + clamp((int) tx / Nation.SECT, 0, SW - 1);
    }

    private float secCX(int s) {
        return (s % SW) * Nation.SECT + Nation.SECT / 2f;
    }

    private float secCY(int s) {
        return (s / SW) * Nation.SECT + Nation.SECT / 2f;
    }

    private boolean landCell(int c) {
        int k = n.cover[c];
        return k != Nation.C_DEEP && k != Nation.C_WATER && k != Nation.C_ROCK;
    }

    private float landShare(int s) {
        return (16 - cWater[s] - cRock[s]) / 16f;
    }

    // ------------------------------------------------------------------ terrain

    private void terrain() {
        side = rng.nextInt(4);
        riverBias = rng.range(0.35f, 0.65f);
        hgt = new float[CW * CW];
        final int G = SW + 1; // the low octaves, on sector corners (every 4 cells)
        final float[] lb = new float[G * G], lr = new float[G * G], ll = new float[G * G], lf = new float[G * G];
        final float sb = 1f / (22 * CKM), sr = 1f / (30 * CKM), sl = 1f / (12 * CKM), sf = 1f / (7 * CKM);
        rows(G, new Rows() {
            public void row(int y) {
                for (int x = 0; x < G; x++) {
                    float cx = x * 4f, cy = y * 4f;
                    int i = y * G + x;
                    lb[i] = oct(nBase, cx * sb, cy * sb, 0, 4);
                    if (preset == RegionGen.HIGHLANDS) lr[i] = oct(nRidge, cx * sr, cy * sr, 0, 4);
                    if (preset == RegionGen.LAKES) ll[i] = oct(nLake, cx * sl, cy * sl, 0, 3);
                    lf[i] = oct(nForest, cx * sf, cy * sf, 0, 2);
                }
            }
        });
        // the finer octaves (down to 0.6 km) on every other cell corner
        final int M = CW / 2 + 1;
        final float[] mb = new float[M * M], mf = new float[M * M];
        farmMid = new float[M * M];
        final float sfarm = 1f / (4 * CKM);
        rows(M, new Rows() {
            public void row(int y) {
                for (int x = 0; x < M; x++) {
                    float cx = x * 2f, cy = y * 2f;
                    int i = y * M + x;
                    mb[i] = oct(nBase, cx * sb, cy * sb, 4, 6);
                    mf[i] = oct(nForest, cx * sf, cy * sf, 2, 4);
                    farmMid[i] = nFarm.value(cx * sfarm, cy * sfarm) * 0.5f + nFarm.value(cx * sfarm * 3.1f + 7, cy * sfarm * 3.1f) * 0.25f;
                }
            }
        });
        farmM = M;
        placeIslands();
        final float nb6 = norm(6), nr4 = norm(4), nl3 = norm(3), nf4 = norm(4);
        rows(CW, new Rows() {
            public void row(int y) {
                for (int x = 0; x < CW; x++) {
                    float cx = x + 0.5f, cy = y + 0.5f, gx = cx / 4, gy = cy / 4;
                    float base = (bilerp(lb, G, gx, gy) + bilerp(mb, M, cx / 2, cy / 2)) / nb6;
                    float fx = cx / CW, fy = cy / CW, h;
                    switch (preset) {
                        case RegionGen.COAST: {
                            float d = side == 0 ? fx : side == 1 ? 1 - fx : side == 2 ? fy : 1 - fy;
                            h = 0.18f + base * 0.45f + Math.min(d - 0.2f, 0.22f) * 1.4f;
                            break;
                        }
                        case RegionGen.HIGHLANDS: {
                            float ridge = 1 - Math.abs(bilerp(lr, G, gx, gy) / nr4) * 2;
                            h = 0.3f + base * 0.5f + Math.max(0, ridge) * 0.45f;
                            break;
                        }
                        case RegionGen.LAKES: {
                            float lake = bilerp(ll, G, gx, gy) / nl3;
                            h = 0.25f + base * 0.4f - Math.max(0, lake - 0.22f) * 2.5f;
                            break;
                        }
                        default: {
                            float c = (side & 1) == 0 ? fx : fy;
                            h = 0.25f + base * 0.45f + Math.abs(c - riverBias) * 0.5f;
                        }
                    }
                    if (archipelago) h = base * 0.4f - 0.16f; // the sea everywhere, but for the islands
                    else if (preset == RegionGen.COAST && islandCount > 0) {
                        // a wider sea for the islands to stand in
                        float d = side == 0 ? fx : side == 1 ? 1 - fx : side == 2 ? fy : 1 - fy;
                        h -= Math.max(0, 0.46f - d) * 0.9f;
                    }
                    if (isl.length > 0) h = Math.max(h, islandHeight(cx, cy, base));
                    if (biome == Data.B_SWAMP) h = 0.04f + (h - 0.04f) * 0.55f; // low and flat
                    int i = y * CW + x;
                    hgt[i] = h;
                    byte t;
                    if (h < -0.1f) t = Nation.C_DEEP;
                    else if (h < 0) t = Nation.C_WATER;
                    else if (h > 0.92f) t = Nation.C_ROCK;
                    else t = Nation.C_GRASS;
                    if (t == Nation.C_GRASS && h < 0.85f) {
                        float f = (bilerp(lf, G, gx, gy) + bilerp(mf, M, cx / 2, cy / 2)) / nf4;
                        float thr = preset == RegionGen.LAKES ? 0.09f : 0.16f;
                        if (biome == Data.B_DESERT) thr = 0.42f; // a few oases of trees
                        else if (biome == Data.B_FROZEN) thr = 0.02f; // the taiga
                        else if (biome == Data.B_SWAMP) thr = 0.05f; // swamp forest
                        if (f + (h - 0.45f) * 0.4f > thr) t = Nation.C_FOREST;
                    }
                    if (t == Nation.C_ROCK && biome == Data.B_DESERT && h < 1.05f) t = Nation.C_SAND; // dunes, not crags
                    n.cover[i] = t;
                }
            }
        });
        // beaches: land next to open water
        byte[] c = n.cover;
        byte[] out = c.clone();
        for (int y = 1; y < CW - 1; y++)
            for (int x = 1; x < CW - 1; x++) {
                int i = y * CW + x;
                if (c[i] != Nation.C_GRASS && c[i] != Nation.C_FOREST) continue;
                if (Nation.wet(c[i - 1]) || Nation.wet(c[i + 1]) || Nation.wet(c[i - CW]) || Nation.wet(c[i + CW])) out[i] = Nation.C_SAND;
            }
        System.arraycopy(out, 0, c, 0, c.length);
    }

    /**
     * Where the islands stand: in the sea off a coast (Islands), or everywhere (Archipelago: a main island, several
     * large ones and smaller ones round them). Each island is a few overlapping lobes (a main body, headlands and
     * peninsulas), so no two look alike, and islandHeight bends its shore into bays and capes.
     */
    private void placeIslands() {
        int k = archipelago ? 10 + W / 9000 : islandCount;
        if (k <= 0 || preset != RegionGen.COAST && !archipelago) return;
        isl = new float[k * 3];
        Rng r = new Rng(seed * 977 + 31);
        List<float[]> lb = new ArrayList<float[]>();
        for (int i = 0; i < k; i++) {
            float x, y, rad;
            if (archipelago) {
                // the main island, four large ones, then smaller ones round them
                rad = (i == 0 ? r.range(0.16f, 0.19f) : i < 5 ? r.range(0.085f, 0.115f) : r.range(0.028f, 0.05f)) * CW;
                for (int t = 0; ; t++) {
                    // (the whole island inside the map: its headlands reach about 1.55 radii out, the shore's warp 0.05 more)
                    float m = Math.min(0.42f, rad / CW * 1.55f + 0.05f);
                    x = i == 0 ? r.range(0.4f, 0.6f) * CW : r.range(m, 1 - m) * CW;
                    y = i == 0 ? r.range(0.4f, 0.6f) * CW : r.range(m, 1 - m) * CW;
                    if (i == 1) {
                        // (one large island runs off the map's edge: the roads and the railway from abroad come in there)
                        float e = rad / CW * 0.4f;
                        if (side < 2) x = (side == 0 ? e : 1 - e) * CW;
                        else y = (side == 2 ? e : 1 - e) * CW;
                    }
                    if (i == 0 || t > 80 || clearOf(x, y, rad, i)) break;
                }
            } else {
                // in the band of sea along the coast, clear of the mainland: three large islands, then small ones
                rad = (i < 3 ? r.range(0.065f, 0.085f) : r.range(0.026f, 0.042f)) * CW;
                float along, out;
                for (int t = 0; ; t++) {
                    // (an island that would reach past the map's edge sinks there: islandHeight)
                    float lo = rad / CW + 0.03f, hi = Math.max(lo, 0.25f - rad / CW * 1.15f);
                    out = r.range(lo, hi);
                    along = r.range(0.12f, 0.88f);
                    float[] p = coastPoint(along, out);
                    x = p[0];
                    y = p[1];
                    if (t > 80 || clearOf(x, y, rad, i)) break;
                }
            }
            isl[i * 3] = x;
            isl[i * 3 + 1] = y;
            isl[i * 3 + 2] = rad;
            // the lobes: the main body, long or round, and headlands off it
            float ang = r.range(0, 6.2832f), el = r.range(1.0f, 1.9f);
            lb.add(new float[]{x, y, rad * 0.95f * (float) Math.sqrt(el), rad * 0.95f / (float) Math.sqrt(el), (float) Math.cos(ang), (float) Math.sin(ang)});
            int more = rad > 0.06f * CW ? r.range(3, 6) : r.range(1, 3);
            for (int m = 0; m < more; m++) {
                float a2 = r.range(0, 6.2832f), off = rad * r.range(0.45f, 0.95f), lr = rad * r.range(0.28f, 0.55f), e2 = r.range(1.0f, 2.6f);
                float a3 = a2 + r.range(-0.6f, 0.6f);
                lb.add(new float[]{x + (float) Math.cos(a2) * off, y + (float) Math.sin(a2) * off, lr * (float) Math.sqrt(e2), lr / (float) Math.sqrt(e2),
                        (float) Math.cos(a3), (float) Math.sin(a3)});
            }
        }
        lobes = lb.toArray(new float[lb.size()][]);
        nIsle = new Noise(seed + 977);
        warp = 0.045f * CW;
    }

    /** The islands' lobes: {x, y, long radius, short radius, cos, sin} in coarse cells. */
    private float[][] lobes = new float[0][];
    private Noise nIsle;
    private float warp;

    /** A point (coarse cells) 'out' of the way from the sea's edge of the map, 'along' it. */
    private float[] coastPoint(float along, float out) {
        switch (side) {
            case 0: return new float[]{out * CW, along * CW};
            case 1: return new float[]{(1 - out) * CW, along * CW};
            case 2: return new float[]{along * CW, out * CW};
            default: return new float[]{along * CW, (1 - out) * CW};
        }
    }

    private boolean clearOf(float x, float y, float rad, int upTo) {
        for (int j = 0; j < upTo; j++) {
            float dx = x - isl[j * 3], dy = y - isl[j * 3 + 1], min = archipelago ? (rad + isl[j * 3 + 2]) * 1.2f + 0.035f * CW : rad + isl[j * 3 + 2] + 0.02f * CW; // (headlands and the warp reach past the radius: a strait between islands)
            if (dx * dx + dy * dy < min * min) return false;
        }
        return true;
    }

    /**
     * The height the islands raise at coarse cell (cx, cy): domes over their lobes, the shore pushed in and out by a
     * smooth warp (bays, capes, sounds between headlands) and made ragged by the terrain's own noise.
     */
    private float islandHeight(float cx, float cy, float base) {
        float f = 1f / (0.11f * CW);
        float wx = cx + (nIsle.value(cx * f, cy * f) + 0.5f * nIsle.value(cx * f * 2.3f + 31, cy * f * 2.3f - 7)) * warp;
        float wy = cy + (nIsle.value(cx * f + 57, cy * f + 13) + 0.5f * nIsle.value(cx * f * 2.3f - 19, cy * f * 2.3f + 41)) * warp;
        float h = -1;
        for (float[] l : lobes) {
            float dx = wx - l[0], dy = wy - l[1], lim = l[2] * 1.6f;
            if (dx > lim || dx < -lim || dy > lim || dy < -lim) continue;
            float u = (dx * l[4] + dy * l[5]) / l[2], v = (-dx * l[5] + dy * l[4]) / l[3];
            float t = 1 - (float) Math.sqrt(u * u + v * v) + base * 0.9f;
            if (t <= -0.4f) continue;
            float hv = t > 0 ? 0.08f + Math.min(1, t) * 0.5f + base * 0.3f : t * 0.4f;
            h = Math.max(h, hv);
        }
        if (!archipelago && h > -1) {
            // an island off a coast stays inside the map: it sinks towards the edge (the Archipelago's one off the edge is meant)
            float e = Math.min(Math.min(cx, cy), Math.min(CW - cx, CW - cy));
            h = Math.min(h, (e - 4) / (0.06f * CW) * 0.6f - 0.02f);
        }
        return h;
    }

    private float hAt(int cx, int cy) {
        return hgt[clamp(cy, 0, CW - 1) * CW + clamp(cx, 0, CW - 1)];
    }

    private void rivers() {
        int mains = preset == RegionGen.VALLEY ? 1 : preset == RegionGen.LAKES ? 2 : preset == RegionGen.HIGHLANDS ? 1 : rng.range(1, 2);
        if (archipelago) mains = 0; // islands have streams, not rivers
        for (int i = 0; i < mains; i++) {
            float x, y, dx, dy;
            float width = preset == RegionGen.VALLEY && i == 0 ? rng.range(56f, 72f) : rng.range(26f, 40f);
            if (preset == RegionGen.COAST) {
                float along = rng.range(0.25f, 0.75f);
                if (side == 0) { x = W * 0.97f; y = W * along; dx = -1; dy = 0; }
                else if (side == 1) { x = W * 0.03f; y = W * along; dx = 1; dy = 0; }
                else if (side == 2) { x = W * along; y = W * 0.97f; dx = 0; dy = -1; }
                else { x = W * along; y = W * 0.03f; dx = 0; dy = 1; }
            } else if (preset == RegionGen.VALLEY && i == 0) {
                // down the valley the terrain made
                if ((side & 1) == 0) { x = W * riverBias; y = 0; dx = 0; dy = 1; }
                else { x = 0; y = W * riverBias; dx = 1; dy = 0; }
            } else {
                boolean vertical = rng.chance(0.5f);
                float along = rng.range(0.25f, 0.75f);
                if (vertical) { x = W * along; y = 0; dx = 0; dy = 1; }
                else { x = 0; y = W * along; dx = 1; dy = 0; }
            }
            List<float[]> pts = walkRiver(x, y, dx, dy, true);
            carve(pts, width);
        }
        int tribs = Math.round(W / 6000f) + (preset == RegionGen.VALLEY || preset == RegionGen.HIGHLANDS ? 2 : 0);
        int made = 0;
        for (int tries = 0; tries < tribs * 12 && made < tribs && !n.rivers.isEmpty(); tries++) {
            // traced upstream from a point on a river already there, so every tributary flows into something
            float[] main = n.rivers.get(rng.nextInt(n.rivers.size()));
            int np = main.length / 2;
            if (np < 20) continue;
            int at = rng.range(np / 8, np - np / 8 - 1);
            float x = main[at * 2], y = main[at * 2 + 1], tx = main[at * 2 + 2] - x, ty = main[at * 2 + 3] - y;
            float tl = (float) Math.sqrt(tx * tx + ty * ty);
            if (tl < 1e-3f) continue;
            float side = rng.chance(0.5f) ? 1 : -1;
            // leave at an angle, against the flow
            float dx = (-ty / tl * side) * 0.8f - tx / tl * 0.6f, dy = (tx / tl * side) * 0.8f - ty / tl * 0.6f;
            List<float[]> up = walkUp(x, y, dx, dy, rng.range(8f, 26f) * Nation.KM);
            if (up == null) continue;
            List<float[]> down = new ArrayList<float[]>();
            for (int i = up.size() - 1; i >= 0; i--) down.add(up.get(i));
            down.add(new float[]{x, y});
            carve(down, rng.range(14f, 22f));
            made++;
        }
    }

    /** A course uphill from (x, y) for up to len tiles; null if it ran into water or off the map too soon. */
    private List<float[]> walkUp(float x, float y, float dx, float dy, float len) {
        List<float[]> pts = new ArrayList<float[]>();
        float phase = rng.range(0f, 100f), meander = rng.range(150f, 350f);
        int steps = (int) (len / 8);
        float bx = x, by = y; // the course without its meanders
        final float dx0 = dx, dy0 = dy;
        for (int s = 0; s < steps; s++) {
            int cx = (int) (bx / 16), cy = (int) (by / 16);
            float gx = hAt(cx + 4, cy) - hAt(cx - 4, cy), gy = hAt(cx, cy + 4) - hAt(cx, cy - 4);
            float gl = (float) Math.sqrt(gx * gx + gy * gy);
            if (gl > 1e-4f) {
                float nx = dx * 0.98f + gx / gl * 0.02f, ny = dy * 0.98f + gy / gl * 0.02f;
                float dl = (float) Math.sqrt(nx * nx + ny * ny);
                nx /= dl;
                ny /= dl;
                if (nx * dx0 + ny * dy0 > 0.6f) { // never turning back on itself
                    dx = nx;
                    dy = ny;
                }
            }
            bx += dx * 8;
            by += dy * 8;
            // meanders grow from nothing at the mouth
            float wob = nWob.value(s * 8 / (3 * Nation.KM) + phase, phase) * meander * Math.min(1, s / 40f);
            x = bx - dy * wob;
            y = by + dx * wob;
            if (x < 64 || y < 64 || x > W - 64 || y > W - 64) break;
            int c = cellAt(x, y);
            if (s > 12 && Nation.wet(n.cover[c])) return pts.size() * 8 > 6 * Nation.KM ? pts : null;
            if (hgt[c] > 0.9f) break;
            pts.add(new float[]{x, y});
        }
        return pts.size() * 8 > 6 * Nation.KM ? pts : null;
    }

    private boolean nearWater(int cx, int cy, int r) {
        for (int y = cy - r; y <= cy + r; y += 3)
            for (int x = cx - r; x <= cx + r; x += 3) {
                if (x < 0 || y < 0 || x >= CW || y >= CW) continue;
                if (Nation.wet(n.cover[y * CW + x])) return true;
            }
        return false;
    }

    /** A river's course in tiles: a main river keeps its heading, a tributary runs downhill; null if it never got anywhere. */
    private List<float[]> walkRiver(float x, float y, float dx, float dy, boolean main) {
        List<float[]> pts = new ArrayList<float[]>();
        float phase = rng.range(0f, 100f);
        int steps = (int) (W * 1.8f / 8);
        float hx = dx, hy = dy;
        boolean reached = main;
        for (int s = 0; s < steps; s++) {
            float wob = nWob.value(s * 8 / (5 * Nation.KM) + phase, phase);
            int cx = (int) (x / 16), cy = (int) (y / 16);
            float gx = hAt(cx + 3, cy) - hAt(cx - 3, cy), gy = hAt(cx, cy + 3) - hAt(cx, cy - 3);
            float gl = (float) Math.sqrt(gx * gx + gy * gy);
            float ddx = gl > 1e-5f ? -gx / gl : 0, ddy = gl > 1e-5f ? -gy / gl : 0;
            float px = -hy, py = hx;
            float mx = hx + px * wob * 0.9f + ddx * (main ? 0.3f : 0.9f), my = hy + py * wob * 0.9f + ddy * (main ? 0.3f : 0.9f);
            float len = (float) Math.sqrt(mx * mx + my * my);
            mx /= len;
            my /= len;
            if (!main) {
                hx = hx * 0.8f + mx * 0.2f;
                hy = hy * 0.8f + my * 0.2f;
                float hl = (float) Math.sqrt(hx * hx + hy * hy);
                hx /= hl;
                hy /= hl;
            }
            x += mx * 8;
            y += my * 8;
            if (x < -8 || y < -8 || x > W + 8 || y > W + 8) {
                if (!main && s * 8 > 15 * Nation.KM) reached = true;
                break;
            }
            pts.add(new float[]{x, y});
            int k = n.cover[cellAt(x, y)];
            if (s > 30 && (k == Nation.C_DEEP || (!main && k == Nation.C_WATER))) {
                reached = true;
                break;
            }
        }
        if (!reached || pts.size() < 2 || (!main && pts.size() * 8 < 10 * Nation.KM)) return null;
        return pts;
    }

    private void carve(List<float[]> pts, float width) {
        if (pts == null) return;
        float[] line = new float[pts.size() * 2];
        for (int i = 0; i < pts.size(); i++) {
            line[i * 2] = pts.get(i)[0];
            line[i * 2 + 1] = pts.get(i)[1];
        }
        n.rivers.add(line);
        n.riverWidth.add(width);
        float rc = width / 2 + 4;
        for (float[] p : pts) {
            int x0 = (int) ((p[0] - rc) / 16), x1 = (int) ((p[0] + rc) / 16), y0 = (int) ((p[1] - rc) / 16), y1 = (int) ((p[1] + rc) / 16);
            for (int cy = y0; cy <= y1; cy++)
                for (int cx = x0; cx <= x1; cx++) {
                    if (cx < 0 || cy < 0 || cx >= CW || cy >= CW) continue;
                    float ddx = cx * 16 + 8 - p[0], ddy = cy * 16 + 8 - p[1];
                    boolean centre = cx == (int) (p[0] / 16) && cy == (int) (p[1] / 16);
                    if (!centre && ddx * ddx + ddy * ddy > rc * rc) continue;
                    int i = cy * CW + cx;
                    if (n.cover[i] != Nation.C_DEEP) n.cover[i] = Nation.C_WATER;
                    hgt[i] = Math.min(hgt[i], -0.03f);
                }
        }
    }

    /** Heights into bytes, and the per-sector counts the rest of the build reads. */
    private void finishTerrain() {
        for (int i = 0; i < hgt.length; i++) n.height[i] = (byte) clamp(Math.round((hgt[i] + Nation.H0) * Nation.HSCALE), 0, 255);
        int ns = SW * SW;
        cWater = new int[ns];
        cDeep = new int[ns];
        cRock = new int[ns];
        cForest = new int[ns];
        countCells();
        secD = new float[ns];
        reserved = new short[ns];
        roadNode = new int[ns];
        Arrays.fill(roadNode, -1);
        roadOwner = new short[ns];
        corridor = new boolean[ns];
        railCell = new boolean[ns];
    }

    private void countCells() {
        Arrays.fill(cWater, 0);
        Arrays.fill(cDeep, 0);
        Arrays.fill(cRock, 0);
        Arrays.fill(cForest, 0);
        for (int cy = 0; cy < CW; cy++)
            for (int cx = 0; cx < CW; cx++) {
                int k = n.cover[cy * CW + cx], s = (cy / 4) * SW + cx / 4;
                if (k == Nation.C_DEEP) {
                    cDeep[s]++;
                    cWater[s]++;
                } else if (k == Nation.C_WATER) cWater[s]++;
                else if (k == Nation.C_ROCK) cRock[s]++;
                else if (k == Nation.C_FOREST) cForest[s]++;
            }
    }

    // ------------------------------------------------------------------ settlements

    private float landFrac(int cx, int cy, int rad) {
        int land = 0, all = 0;
        int step = Math.max(16, rad / 10);
        for (int y = cy - rad; y <= cy + rad; y += step)
            for (int x = cx - rad; x <= cx + rad; x += step) {
                float dx = x - cx, dy = y - cy;
                if (dx * dx + dy * dy > (float) rad * rad) continue;
                all++;
                if (x >= 0 && y >= 0 && x < W && y < W && landCell(cellAt(x, y))) land++;
            }
        return all == 0 ? 0 : land / (float) all;
    }

    private float waterNear(int cx, int cy, int rad) {
        int water = 0;
        for (int a = 0; a < 24; a++) {
            double ang = a * Math.PI / 12;
            if (Nation.wet(n.coverAt(cx + (int) (Math.cos(ang) * rad), cy + (int) (Math.sin(ang) * rad)))) water++;
        }
        return water / 24f;
    }

    private boolean farFromOthers(int cx, int cy, int rad, int gap) {
        for (Region.Settlement s : n.settlements) {
            float dx = s.cx - cx, dy = s.cy - cy, need = s.radius + rad + gap;
            if (dx * dx + dy * dy < need * need) return false;
        }
        return true;
    }

    private Region.Settlement addSettlement(int kind, int cx, int cy, int rad, int pop) {
        Region.Settlement s = new Region.Settlement();
        s.id = n.settlements.size();
        s.kind = kind;
        s.cx = cx;
        s.cy = cy;
        s.radius = rad;
        s.name = Names.place(rng, kind);
        n.settlements.add(s);
        n.nuclei.add(new int[]{cx, cy, rad});
        n.targetPop.add(pop);
        attach.add(new ArrayList<Integer>());
        return s;
    }

    /** The radius in tiles of a round place of this many people at this density (people per km2). */
    private static int radiusFor(int pop, float density) {
        return Math.max(24, (int) (Math.sqrt(pop / density / Math.PI) * Nation.KM));
    }

    private float scaleArea() {
        return (W / 28672f) * (W / 28672f);
    }

    private void placeCities() {
        int cap = (int) rng.range(1050000f, 1350000f);
        int rc = radiusFor(cap, 5300);
        Region.Settlement c = placeCity(cap, (int) (rc * 1.2f), 0.3f, 0.7f, 0);
        if (c == null) c = addSettlement(Region.S_CITY, W / 2, W / 2, (int) (rc * 1.2f), cap);
        c.capital = true;
        n.name = Names.country(rng);
        int cities = W <= 20480 ? 3 : W <= 28672 ? 5 : 7;
        int[] pops = new int[cities];
        for (int i = 0; i < cities; i++) pops[i] = (int) rng.range(160000f, 440000f);
        Arrays.sort(pops);
        for (int i = cities - 1; i >= 0; i--) {
            int r = radiusFor(pops[i], 3800);
            // (a country of islands: the big cities on the large islands, one each, before anywhere else)
            int j = cities - i;
            if (archipelago && j < 5 && j * 3 < isl.length && placeCityOn(pops[i], (int) (r * 1.1f), j, (int) (9 * Nation.KM)) != null) continue;
            if (placeCity(pops[i], (int) (r * 1.1f), 0.07f, 0.93f, (int) (9 * Nation.KM)) == null)
                placeCity(pops[i], (int) (r * 1.1f), 0.05f, 0.95f, (int) (5 * Nation.KM));
        }
    }

    /** A city on island j (Archipelago), the best of the places on it with land all round. */
    private Region.Settlement placeCityOn(int pop, int rc, int j, int gap) {
        float ix = isl[j * 3] * Nation.CELL, iy = isl[j * 3 + 1] * Nation.CELL, ir = isl[j * 3 + 2] * Nation.CELL;
        int bestX = -1, bestY = -1;
        float best = -9;
        for (int i = 0; i < 200; i++) {
            float a = rng.range(0, 6.2832f), d = ir * (float) Math.sqrt(rng.nextFloat()) * 0.9f;
            int x = (int) (ix + Math.cos(a) * d), y = (int) (iy + Math.sin(a) * d);
            if (x < rc + 400 || y < rc + 400 || x > W - rc - 400 || y > W - rc - 400) continue;
            if (!farFromOthers(x, y, rc, gap)) continue;
            float lf = landFrac(x, y, rc);
            if (lf < 0.62f) continue;
            float score = lf + Math.min(0.25f, waterNear(x, y, (int) (rc * 1.2f))) * 1.2f + rng.nextFloat() * 0.15f;
            if (score > best) {
                best = score;
                bestX = x;
                bestY = y;
            }
        }
        if (bestX < 0) return null;
        return addSettlement(Region.S_CITY, bestX, bestY, rc, pop);
    }

    private Region.Settlement placeCity(int pop, int rc, float x0, float x1, int gap) {
        int bestX = -1, bestY = -1;
        float best = -9;
        for (int i = 0; i < 300; i++) {
            int x = rng.range((int) (W * x0), (int) (W * x1)), y = rng.range((int) (W * x0), (int) (W * x1));
            if (x < rc + 400 || y < rc + 400 || x > W - rc - 400 || y > W - rc - 400) continue;
            if (!farFromOthers(x, y, rc, gap)) continue;
            float lf = landFrac(x, y, rc);
            if (lf < 0.72f) continue;
            float score = lf + Math.min(0.25f, waterNear(x, y, (int) (rc * 1.2f))) * 1.2f + riverNear(x, y, rc / 2) * 0.3f + rng.nextFloat() * 0.15f;
            if (score > best) {
                best = score;
                bestX = x;
                bestY = y;
            }
        }
        if (bestX < 0) return null;
        return addSettlement(Region.S_CITY, bestX, bestY, rc, pop);
    }

    /** 1 if a river or shore is within rad tiles of (x, y), else 0 (sampled). */
    private float riverNear(int x, int y, int rad) {
        for (int a = 0; a < 16; a++) {
            double ang = a * Math.PI / 8;
            for (int k = 1; k <= 3; k++) {
                int px = x + (int) (Math.cos(ang) * rad * k / 3), py = y + (int) (Math.sin(ang) * rad * k / 3);
                if (Nation.wet(n.coverAt(px, py))) return 1;
            }
        }
        return 0;
    }

    /** Where the highways between the cities will run (cells), so towns can grow along them. */
    private void interstatePaths() {
        List<int[]> pairs = cityPairs();
        for (int[] p : pairs) {
            Region.Settlement a = n.settlements.get(p[0]), b = n.settlements.get(p[1]);
            int[] path = gridSearch(secAt(a.cx, a.cy), secAt(b.cx, b.cy), a.id, b.id, MODE_ROAD, 400000);
            if (path == null || seaRun(path) > SEA_BRIDGE) continue; // across open sea: a ferry, not a highway
            int[] rec = Arrays.copyOf(path, path.length + 2);
            rec[path.length] = a.id;
            rec[path.length + 1] = b.id;
            interstates.add(rec);
            for (int c : path) corridor[c] = true;
        }
    }

    /** A spanning tree over the capital and cities, plus every pair of cities not too far apart. */
    private List<int[]> cityPairs() {
        List<Integer> cs = new ArrayList<Integer>();
        for (Region.Settlement s : n.settlements) if (s.kind == Region.S_CITY) cs.add(s.id);
        int k = cs.size();
        boolean[] in = new boolean[k];
        in[0] = true;
        List<int[]> pairs = new ArrayList<int[]>();
        for (int added = 1; added < k; added++) {
            int ba = -1, bb = -1;
            float bd = Float.MAX_VALUE;
            for (int a = 0; a < k; a++) {
                if (!in[a]) continue;
                for (int b = 0; b < k; b++) {
                    if (in[b]) continue;
                    float d = dist2(cs.get(a), cs.get(b));
                    if (d < bd) {
                        bd = d;
                        ba = a;
                        bb = b;
                    }
                }
            }
            if (bb < 0) break;
            in[bb] = true;
            pairs.add(new int[]{cs.get(ba), cs.get(bb)});
        }
        for (int a = 0; a < k; a++)
            for (int b = a + 1; b < k; b++) {
                boolean have = false;
                for (int[] p : pairs) if ((p[0] == cs.get(a) && p[1] == cs.get(b)) || (p[1] == cs.get(a) && p[0] == cs.get(b))) have = true;
                if (!have && Math.sqrt(dist2(cs.get(a), cs.get(b))) < W * (a == 0 ? 0.6f : 0.42f)) pairs.add(new int[]{cs.get(a), cs.get(b)});
            }
        return pairs;
    }

    private float dist2(int a, int b) {
        Region.Settlement sa = n.settlements.get(a), sb = n.settlements.get(b);
        float dx = sa.cx - sb.cx, dy = sa.cy - sb.cy;
        return dx * dx + dy * dy;
    }

    /** Sector distances (in sectors, 8-neighbour steps) to the nearest sector marked in 'from'. */
    private int[] distanceField(boolean[] from) {
        int ns = SW * SW;
        int[] d = new int[ns];
        Arrays.fill(d, Integer.MAX_VALUE);
        int[] q = new int[ns];
        int h = 0, t = 0;
        for (int i = 0; i < ns; i++)
            if (from[i]) {
                d[i] = 0;
                q[t++] = i;
            }
        while (h < t) {
            int c = q[h++], cx = c % SW, cy = c / SW;
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int x = cx + dx, y = cy + dy;
                    if (x < 0 || y < 0 || x >= SW || y >= SW) continue;
                    int m = y * SW + x;
                    if (d[m] == Integer.MAX_VALUE) {
                        d[m] = d[c] + 1;
                        q[t++] = m;
                    }
                }
        }
        return d;
    }

    /**
     * Landmasses on the sector grid: land, and water within half a bridge's reach of it, joined; two places in
     * different ones are parted by open sea (a ferry's crossing). Searches for roads and railways keep to one.
     */
    private int[] mass;

    private void landmasses() {
        int ns = SW * SW;
        boolean[] land = new boolean[ns];
        for (int i = 0; i < ns; i++) land[i] = cWater[i] < 12;
        int[] d = distanceField(land);
        mass = new int[ns];
        Arrays.fill(mass, -1);
        int[] q = new int[ns];
        int label = 0;
        for (int i = 0; i < ns; i++) {
            if (mass[i] >= 0 || d[i] > SEA_BRIDGE / 2) continue;
            int h = 0, t = 0;
            q[t++] = i;
            mass[i] = label;
            while (h < t) {
                int c = q[h++], cx = c % SW, cy = c / SW;
                for (int k = 0; k < 8; k++) {
                    int x = cx + DX[k], y = cy + DY[k];
                    if (x < 0 || y < 0 || x >= SW || y >= SW) continue;
                    int m = y * SW + x;
                    if (mass[m] < 0 && d[m] <= SEA_BRIDGE / 2) {
                        mass[m] = label;
                        q[t++] = m;
                    }
                }
            }
            label++;
        }
    }

    private int[] waterDist() {
        boolean[] w = new boolean[SW * SW];
        for (int i = 0; i < w.length; i++) w[i] = cWater[i] >= 3;
        return distanceField(w);
    }

    /** Every island big enough has a town: one at its middle if the towns placed so far left it empty. */
    private void islandTowns() {
        // every island's middle, then every large headland's: a town on each that has none near
        float[] pts = new float[isl.length + lobes.length * 3];
        System.arraycopy(isl, 0, pts, 0, isl.length);
        for (int k = 0; k < lobes.length; k++) {
            pts[isl.length + k * 3] = lobes[k][0];
            pts[isl.length + k * 3 + 1] = lobes[k][1];
            pts[isl.length + k * 3 + 2] = (float) Math.sqrt(lobes[k][2] * lobes[k][3]) * 1.3f;
        }
        for (int j = 0; j < pts.length; j += 3) {
            float rad = pts[j + 2] * Nation.CELL;
            if (rad < 0.025f * W) continue;
            int x = (int) (pts[j] * Nation.CELL), y = (int) (pts[j + 1] * Nation.CELL);
            if (x < 400 || y < 400 || x > W - 400 || y > W - 400 || Nation.wet(n.coverAt(x, y))) continue;
            boolean has = false;
            for (Region.Settlement s : n.settlements) {
                float dx = s.cx - x, dy = s.cy - y;
                if (dx * dx + dy * dy < rad * rad) has = true;
            }
            if (has) continue;
            int pop = (int) rng.range(5000f, 16000f);
            addSettlement(Region.S_TOWN, x, y, radiusFor(pop, 2600), pop);
        }
    }

    private void placeTowns() {
        int towns = Math.round(50 * scaleArea() * (biome == Data.B_DESERT ? 0.6f : biome == Data.B_FROZEN ? 0.8f : 1));
        int[] pops = new int[towns];
        for (int i = 0; i < towns; i++) pops[i] = (int) (5000 * Math.pow(8, Math.pow(rng.nextFloat(), 1.6)));
        Arrays.sort(pops);
        int[] road = distanceField(corridor), water = waterDist();
        float sectKm = Nation.SECT / Nation.KM;
        for (int i = towns - 1; i >= 0; i--) {
            int rad = radiusFor(pops[i], 2600);
            int bx = -1, by = -1;
            float best = -9;
            for (int k = 0; k < 40; k++) {
                int x = rng.range(rad + 300, W - rad - 300), y = rng.range(rad + 300, W - rad - 300);
                if (!farFromOthers(x, y, rad, (int) (3.5f * Nation.KM))) continue;
                float lf = landFrac(x, y, rad);
                if (lf < 0.75f) continue;
                int s = secAt(x, y);
                float dRoad = road[s] * sectKm, dWater = water[s] * sectKm;
                float wet = biome == Data.B_DESERT ? (dWater < 2f ? 1.6f : -1.2f) : dWater < 2.5f ? 0.45f : 0; // the desert's towns keep to the water
                float score = lf + wet + (dRoad < 3f ? 0.6f * (1 - dRoad / 3f) : 0)
                        - (hgt[cellAt(x, y)] > 0.75f ? 0.4f : 0) + rng.nextFloat() * 0.45f;
                if (score > best) {
                    best = score;
                    bx = x;
                    by = y;
                }
            }
            if (bx >= 0) addSettlement(Region.S_TOWN, bx, by, rad, pops[i]);
        }
    }

    // site sizes (half width, half height) in tiles
    private static final int BASE_HW = 150, BASE_HH = 120, PRISON_HW = 48, PRISON_HH = 38, AIRBASE_HW = 400, AIRPORT_HW = 360, NAVAL_R = 100;

    private void placeSites() {
        List<Region.Settlement> cities = new ArrayList<Region.Settlement>();
        for (Region.Settlement s : n.settlements) if (s.kind == Region.S_CITY) cities.add(s);
        int bases = 1 + (cities.size() - 1) / 2;
        for (int b = 0; b < bases; b++) placeNear(Region.S_BASE, cities.get(b % cities.size()), BASE_HW, 1000, 4000, 600, 0.98f);
        placeNear(Region.S_AIRBASE, cities.get(Math.min(1, cities.size() - 1)), AIRBASE_HW, 1500, 5000, 600, 0.98f);
        placeNear(Region.S_AIRPORT, cities.get(0), AIRPORT_HW, 400, 2500, 300, 0.98f);
        if (preset == RegionGen.COAST || preset == RegionGen.LAKES) placeCoastal(Region.S_NAVAL, NAVAL_R);
        int prisons = 1 + W / 15000;
        for (int p = 0; p < prisons; p++) {
            for (int i = 0; i < 400; i++) {
                Region.Settlement t = n.settlements.get(1 + rng.nextInt(Math.max(1, n.settlements.size() - 1)));
                if (t.kind != Region.S_TOWN) continue;
                if (placeNear(Region.S_PRISON, t, PRISON_HW, 300, 1500, 250, 0.98f) != null) break;
            }
        }
    }

    private Region.Settlement placeNear(int kind, Region.Settlement near, int rad, float dmin, float dmax, int gap, float land) {
        for (int i = 0; i < 400; i++) {
            double ang = rng.range(0f, 6.283f);
            float dist = near.radius + rad + rng.range(dmin, dmax);
            int x = near.cx + (int) (Math.cos(ang) * dist), y = near.cy + (int) (Math.sin(ang) * dist);
            if (x < rad + 300 || y < rad + 300 || x > W - rad - 300 || y > W - rad - 300) continue;
            if (landFrac(x, y, rad + 16) < land || !farFromOthers(x, y, rad, gap) || onCorridor(x, y, rad)) continue;
            int pop = kind == Region.S_PRISON ? (int) rng.range(1500f, 2500f) : kind == Region.S_AIRPORT ? 400 : 0;
            return addSettlement(kind, x, y, rad, pop);
        }
        return null;
    }

    private boolean onCorridor(int x, int y, int rad) {
        for (int sy = (y - rad) / Nation.SECT; sy <= (y + rad) / Nation.SECT; sy++)
            for (int sx = (x - rad) / Nation.SECT; sx <= (x + rad) / Nation.SECT; sx++)
                if (sx >= 0 && sy >= 0 && sx < SW && sy < SW && corridor[sy * SW + sx]) return true;
        return false;
    }

    private Region.Settlement placeCoastal(int kind, int rad) {
        for (int i = 0; i < 1500; i++) {
            int x = rng.range(rad + 600, W - rad - 600), y = rng.range(rad + 600, W - rad - 600);
            float lf = landFrac(x, y, rad);
            if (lf < 0.5f || lf > 0.85f || !farFromOthers(x, y, rad, 500) || onCorridor(x, y, rad)) continue;
            if (waterNear(x, y, rad + 60) < 0.25f) continue;
            return addSettlement(kind, x, y, rad, 0);
        }
        return null;
    }

    private void placeVillages() {
        int villages = Math.round(250 * scaleArea() * (biome == Data.B_DESERT ? 0.45f : biome == Data.B_FROZEN ? 0.7f : 1));
        int[] pops = new int[villages];
        for (int i = 0; i < villages; i++) pops[i] = (int) (300 * Math.pow(2500 / 300.0, Math.pow(rng.nextFloat(), 1.3)));
        Arrays.sort(pops);
        int[] road = distanceField(corridor), water = waterDist();
        boolean[] town = new boolean[SW * SW];
        for (Region.Settlement s : n.settlements) if (s.kind == Region.S_TOWN || s.kind == Region.S_CITY) town[secAt(s.cx, s.cy)] = true;
        int[] townD = distanceField(town);
        float sectKm = Nation.SECT / Nation.KM;
        for (int i = villages - 1; i >= 0; i--) {
            int rad = radiusFor(pops[i], 1800);
            int bx = -1, by = -1;
            float best = -9;
            for (int k = 0; k < 14; k++) {
                int x = rng.range(rad + 200, W - rad - 200), y = rng.range(rad + 200, W - rad - 200);
                if (!farFromOthers(x, y, rad, (int) (1.4f * Nation.KM))) continue;
                float lf = landFrac(x, y, rad + 32);
                if (lf < 0.8f) continue;
                int s = secAt(x, y);
                float score = lf + (water[s] * sectKm < 1.5f ? (biome == Data.B_DESERT ? 1.5f : 0.35f) : biome == Data.B_DESERT ? -1f : 0) + (road[s] * sectKm < 2f ? 0.3f : 0)
                        + (townD[s] * sectKm < 9f ? 0.25f : 0) - (hgt[cellAt(x, y)] > 0.8f ? 0.5f : 0) + rng.nextFloat() * 0.5f;
                if (score > best) {
                    best = score;
                    bx = x;
                    by = y;
                }
            }
            if (bx >= 0) addSettlement(Region.S_VILLAGE, bx, by, rad, pops[i]);
        }
    }

    private static boolean town(int kind) {
        return kind == Region.S_CITY || kind == Region.S_TOWN || kind == Region.S_VILLAGE;
    }

    private boolean site(int id) {
        return id >= 0 && !town(n.settlements.get(id).kind);
    }

    // ------------------------------------------------------------------ districts and residents

    private void districts() {
        // nuclei: the capital has 3-5, a city 1-2, everything else 1
        for (Region.Settlement s : n.settlements) {
            if (!town(s.kind)) continue;
            int R = radiusFor(n.targetPop.get(s.id), s.kind == Region.S_CITY ? (s.capital ? 5300 : 3800) : s.kind == Region.S_TOWN ? 2600 : 1800);
            int subs = s.capital ? rng.range(2, 4) : s.kind == Region.S_CITY ? rng.range(0, 1) : 0;
            int[] nu = new int[3 + subs * 3];
            nu[0] = s.cx;
            nu[1] = s.cy;
            nu[2] = (int) (R * (subs > 0 ? 0.78f : 1f));
            double a0 = rng.range(0f, 6.283f);
            for (int k = 0; k < subs; k++) {
                double ang = a0 + k * 6.283 / subs + rng.range(-0.5f, 0.5f);
                float d = R * rng.range(0.6f, 0.95f);
                nu[3 + k * 3] = s.cx + (int) (Math.cos(ang) * d);
                nu[4 + k * 3] = s.cy + (int) (Math.sin(ang) * d);
                nu[5 + k * 3] = (int) (R * (s.capital ? rng.range(0.28f, 0.42f) : rng.range(0.25f, 0.35f)));
            }
            n.nuclei.set(s.id, nu);
        }
        // sites own the sectors under their fences
        for (Region.Settlement s : n.settlements) {
            if (town(s.kind)) continue;
            int[] r = siteRect(s);
            for (int sy = r[1] / Nation.SECT; sy <= r[3] / Nation.SECT; sy++)
                for (int sx = r[0] / Nation.SECT; sx <= r[2] / Nation.SECT; sx++) {
                    if (sx < 0 || sy < 0 || sx >= SW || sy >= SW) continue;
                    int c = sy * SW + sx;
                    if (n.secSettlement[c] < 0) n.secSettlement[c] = (short) s.id;
                }
            int c = secAt(s.cx, s.cy);
            if (n.secSettlement[c] == s.id) n.residents[c] += n.targetPop.get(s.id);
            s.residents = n.targetPop.get(s.id);
        }
        // claim sectors, biggest first, scaling the nuclei until the built land matches the people
        for (int kind = Region.S_CITY; kind <= Region.S_VILLAGE; kind++)
            for (Region.Settlement s : n.settlements) {
                if (s.kind != kind) continue;
                int pop = n.targetPop.get(s.id);
                float dens = s.kind == Region.S_CITY ? (s.capital ? 5300 : 3800) : s.kind == Region.S_TOWN ? 2600 : 1800;
                float want = pop / dens / SECTOR_KM2;
                float f = 1;
                List<Integer> claim = null;
                for (int it = 0; it < 5; it++) {
                    claim = claimSet(s, f);
                    float got = 0;
                    for (int c : claim) got += landShare(c);
                    if (got <= 0) f *= 1.5f;
                    else f *= (float) Math.sqrt(want / got);
                    f = Math.max(0.3f, Math.min(3f, f));
                }
                claim = claimSet(s, f);
                if (claim.isEmpty()) {
                    int c = secAt(s.cx, s.cy);
                    if (n.secSettlement[c] < 0 && landShare(c) > 0.2f) claim.add(c);
                }
                int[] nu = n.nuclei.get(s.id);
                for (int k = 2; k < nu.length; k += 3) nu[k] = (int) (nu[k] * f);
                float area = 0;
                for (int c : claim) {
                    n.secSettlement[c] = (short) s.id;
                    area += landShare(c);
                }
                s.radius = Math.max(32, (int) (Math.sqrt(Math.max(1, area) * SECTOR_KM2 / Math.PI) * Nation.KM));
                classify(s, claim);
                spreadResidents(s, claim, pop);
            }
        districtsDone = true;
    }

    private int[] siteRect(Region.Settlement s) {
        int hw, hh;
        switch (s.kind) {
            case Region.S_BASE: hw = BASE_HW; hh = BASE_HH; break;
            case Region.S_PRISON: hw = PRISON_HW; hh = PRISON_HH; break;
            case Region.S_AIRBASE: hw = AIRBASE_HW; hh = (int) (AIRBASE_HW * 0.55f); break;
            case Region.S_AIRPORT: hw = AIRPORT_HW; hh = (int) (AIRPORT_HW * 0.55f); break;
            default: hw = NAVAL_R; hh = NAVAL_R;
        }
        return new int[]{s.cx - hw, s.cy - hh, s.cx + hw, s.cy + hh};
    }

    /** The normalised distance from s's nuclei (below 1 is inside), with a ragged edge. */
    private float dEff(Region.Settlement s, int[] nu, float f, float x, float y) {
        float best = Float.MAX_VALUE;
        for (int k = 0; k < nu.length; k += 3) {
            float dx = x - nu[k], dy = y - nu[k + 1], r = nu[k + 2] * f;
            best = Math.min(best, (float) Math.sqrt(dx * dx + dy * dy) / r);
        }
        float rag = nDist.value(x / (1.6f * Nation.KM) + s.id * 3.1f, y / (1.6f * Nation.KM)) * 0.7f
                + nDist.value(x / (0.6f * Nation.KM) - s.id * 1.7f, y / (0.6f * Nation.KM)) * 0.3f;
        return best * (1 + 0.24f * rag);
    }

    private List<Integer> claimSet(Region.Settlement s, float f) {
        int[] nu = n.nuclei.get(s.id);
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int k = 0; k < nu.length; k += 3) {
            int r = (int) (nu[k + 2] * f * 1.35f) + Nation.SECT;
            x0 = Math.min(x0, nu[k] - r);
            y0 = Math.min(y0, nu[k + 1] - r);
            x1 = Math.max(x1, nu[k] + r);
            y1 = Math.max(y1, nu[k + 1] + r);
        }
        List<Integer> out = new ArrayList<Integer>();
        for (int sy = Math.max(0, y0 / Nation.SECT); sy <= Math.min(SW - 1, y1 / Nation.SECT); sy++)
            for (int sx = Math.max(0, x0 / Nation.SECT); sx <= Math.min(SW - 1, x1 / Nation.SECT); sx++) {
                int c = sy * SW + sx;
                if (n.secSettlement[c] >= 0 || landShare(c) < 0.4f) continue;
                if (dEff(s, nu, f, secCX(c), secCY(c)) < 1) out.add(c);
            }
        return out;
    }

    private void classify(Region.Settlement s, List<Integer> claim) {
        int[] nu = n.nuclei.get(s.id);
        boolean city = s.kind == Region.S_CITY;
        float kindBonus = s.capital ? 3 : city ? 1.5f : s.kind == Region.S_TOWN ? 0 : -2;
        float r0 = nu[2];
        for (int c : claim) {
            float x = secCX(c), y = secCY(c);
            float d = dEff(s, nu, 1, x, y);
            float d0 = (float) Math.sqrt((x - nu[0]) * (x - nu[0]) + (y - nu[1]) * (y - nu[1])) / r0;
            secD[c] = d;
            byte k;
            if (s.kind == Region.S_VILLAGE) k = d < 0.45f ? Nation.D_SUBURB : Nation.D_RURAL;
            else if (s.kind == Region.S_TOWN) k = d < 0.22f ? Nation.D_MIXED : d < 0.9f ? Nation.D_SUBURB : Nation.D_RURAL;
            else if (d0 < (s.capital ? 0.13f : 0.11f)) k = Nation.D_CORE;
            else if (d < 0.38f) k = Nation.D_DENSE;
            else if (d < 0.62f) k = Nation.D_MIXED;
            else if (d < 0.93f) k = Nation.D_SUBURB;
            else k = Nation.D_RURAL;
            if (k != Nation.D_CORE && s.kind != Region.S_VILLAGE) {
                float ind = nInd.value(x / (1.8f * Nation.KM) + s.id, y / (1.8f * Nation.KM));
                if (cWater[c] >= 2 || corridor[c]) ind += 0.12f;
                if (d > 0.35f && ind > (city ? 0.47f : 0.55f)) k = Nation.D_INDUSTRIAL;
                float park = nPark.value(x / (1.3f * Nation.KM) - s.id, y / (1.3f * Nation.KM));
                if (d > 0.1f && d < 0.95f && park > 0.62f) k = Nation.D_PARK;
                if (cWater[c] >= 6 && d < 0.9f && Rng.unit(seed, c, 0x51) < 0.5f) k = Nation.D_PARK;
            }
            n.district[c] = k;
            float dn = (1 - Math.min(1, d)) * 11 + 3 * nDist.value(x / 400f + 9, y / 400f) + kindBonus;
            n.density[c] = (byte) clamp(Math.round(dn), 1, 15);
        }
        // campuses: one for every 150,000 people, two-by-two sectors
        if (city) {
            int campuses = Math.max(1, n.targetPop.get(s.id) / 150000);
            for (int k = 0; k < campuses; k++)
                for (int t = 0; t < 30; t++) {
                    int c = claim.get(rng.nextInt(claim.size()));
                    if (secD[c] < 0.2f || secD[c] > 0.75f) continue;
                    if (n.district[c] != Nation.D_MIXED && n.district[c] != Nation.D_DENSE) continue;
                    int[] q = {c, c + 1, c + SW, c + SW + 1};
                    for (int m : q) if (m < SW * SW && n.secSettlement[m] == s.id && n.district[m] != Nation.D_CORE) n.district[m] = Nation.D_CAMPUS;
                    break;
                }
        }
    }

    /** People per km2 at density class 8, by district type. */
    private static final float[] DISTRICT_DENSITY = {0, 9000, 16000, 9000, 3500, 250, 0, 1500, 900};

    private void spreadResidents(Region.Settlement s, List<Integer> claim, int pop) {
        int m = claim.size();
        if (m == 0) {
            s.residents = 0;
            return;
        }
        double[] w = new double[m];
        double sum = 0;
        for (int i = 0; i < m; i++) {
            int c = claim.get(i);
            w[i] = DISTRICT_DENSITY[n.district[c]] * (0.5 + n.density[c] / 16.0) * landShare(c);
            sum += w[i];
        }
        if (sum <= 0) {
            Arrays.fill(w, 1);
            sum = m;
        }
        // largest remainders, ties by position, so the sum is exactly pop
        int given = 0;
        long[] frac = new long[m];
        for (int i = 0; i < m; i++) {
            double exact = pop * w[i] / sum;
            int fl = (int) Math.floor(exact);
            n.residents[claim.get(i)] = fl;
            given += fl;
            frac[i] = ((long) ((exact - fl) * 1e9) << 20) | (m - 1 - i);
        }
        Arrays.sort(frac);
        for (int k = 0; k < pop - given; k++) {
            int i = m - 1 - (int) (frac[m - 1 - k % m] & 0xFFFFF);
            n.residents[claim.get(i)]++;
        }
        s.residents = pop;
    }

    // ------------------------------------------------------------------ the street lattice

    /** Which minor streets each built sector keeps (superblocks merge lattice cells by dropping them). */
    private void streetMasks() {
        for (int c = 0; c < SW * SW; c++) {
            if (!n.built(c)) continue;
            float pv, ph;
            switch (n.district[c]) {
                // downtown keeps most streets, but not all: blocks of one, two and four lattice cells
                case Nation.D_CORE: pv = ph = 0.8f; break;
                case Nation.D_DENSE: pv = ph = 0.82f; break;
                case Nation.D_MIXED: pv = ph = 0.72f; break;
                case Nation.D_SUBURB: {
                    // a neighbourhood's streets run one way, evenly spaced; now and then one cross street
                    boolean ns = streetsRunNS(c);
                    pv = ns ? 1 : 0;
                    ph = ns ? 0 : 1;
                    int m = ns ? 7 : 7 << 3;
                    if (Rng.unit(seed, c, 0x2C5) < 0.3f) m |= ns ? 2 << 3 : 2;
                    n.lines[c] = (byte) m;
                    continue;
                }
                case Nation.D_INDUSTRIAL: pv = ph = 0.15f; break;
                case Nation.D_CAMPUS: pv = 0; ph = 0.25f; break;
                case Nation.D_RURAL: { // the fringe: a lane through the middle, the neighbourhood's way, or none
                    boolean ns = streetsRunNS(c);
                    n.lines[c] = (byte) (Rng.unit(seed, c, 0x2C6) < 0.75f ? (ns ? 2 : 2 << 3) : 0);
                    continue;
                }
                default: pv = ph = 0;
            }
            int m = 0;
            for (int i = 0; i < 3; i++) {
                if (Rng.unit(seed, c, 0x100 + i) < pv) m |= 1 << i;
                if (Rng.unit(seed, c, 0x200 + i) < ph) m |= 8 << i;
            }
            n.lines[c] = (byte) m;
        }
    }

    /** True if a neighbourhood's (3 x 3 sectors') residential streets run north-south. */
    private boolean streetsRunNS(int c) {
        return Rng.unit(seed, (c % SW) / 3 * 7919L + (c / SW) / 3, 0x61) < 0.5f;
    }

    private static long latKey(int X, int Y) {
        return ((long) (X / Nation.STREET) << 32) | (Y / Nation.STREET);
    }

    private int latNode(int X, int Y, int set) {
        long k = latKey(X, Y);
        int id = lat.get(k);
        if (id < 0) {
            float[] p = warp(X, Y);
            id = roads.addNode(p[0] * 16 + 8, p[1] * 16 + 8, set);
            lat.put(k, id);
            latOfNode(id, X, Y);
        }
        return id;
    }

    /** Each junction's lattice point (X << 16 | Y, in tiles), or -1 for junctions off the lattice. */
    private int[] nodeLat = new int[0];

    private void latOfNode(int id, int X, int Y) {
        if (id >= nodeLat.length) {
            int old = nodeLat.length;
            nodeLat = Arrays.copyOf(nodeLat, Math.max(id + 1, Math.max(1024, old * 2)));
            Arrays.fill(nodeLat, old, nodeLat.length, -1);
        }
        nodeLat[id] = X << 16 | Y;
    }

    /** The lattice point of a junction (tiles, packed X << 16 | Y), or -1. */
    private int latOf(int id) {
        return id < nodeLat.length ? nodeLat[id] : -1;
    }

    // ------------------------------------------------------------------ organic streets

    private Noise nWarpX, nWarpY;
    private RoadGraph.LongIntMap pinned; // lattice points round facility blocks: their streets stay straight

    /** How strongly each street style bends the lattice (0 keeps it straight). */
    private static float styleAmp(int style) {
        switch (style) {
            case Nation.O_SUBURB:
            case Nation.O_FRINGE:
            case Nation.O_PARK: return 1f;
            case Nation.O_OLD: return 0.55f;
            default: return 0;
        }
    }

    /** Which sectors bend their streets, and the lattice points that must stay put round facility blocks. */
    private void organicPlan() {
        nWarpX = new Noise(seed + 0x0A61);
        nWarpY = new Noise(seed + 0x0A62);
        pinned = new RoadGraph.LongIntMap(4096);
        for (int s = 0; s < SW * SW; s++) {
            if (!n.built(s) || reserved[s] == -1 || cWater[s] > 0) continue;
            int set = n.secSettlement[s], kind = n.settlements.get(set).kind;
            byte st;
            switch (n.district[s]) {
                case Nation.D_SUBURB: st = Nation.O_SUBURB; break;
                case Nation.D_RURAL: st = Nation.O_FRINGE; break;
                case Nation.D_PARK: st = Nation.O_PARK; break;
                case Nation.D_MIXED: st = kind == Region.S_CITY ? Nation.O_GRID : Nation.O_OLD; break;
                default: st = Nation.O_GRID;
            }
            n.organic[s] = st;
            if (st == Nation.O_GRID || reserved[s] == 0) continue;
            // a facility's block keeps the straight streets round it
            int X0 = (s % SW) * Nation.SECT, Y0 = (s / SW) * Nation.SECT;
            int[] xs = n.lineOffsets(s, true), ys = n.lineOffsets(s, false);
            int nx = xs.length - 1;
            for (int b = 0; b < 15; b++) {
                if ((reserved[s] >> b & 1) == 0) continue;
                int i = b % nx, j = b / nx;
                if (j + 1 >= ys.length) continue;
                for (int x = xs[i]; x <= xs[i + 1]; x += Nation.STREET) {
                    pinned.put(latKey(X0 + x, Y0 + ys[j]), 1);
                    pinned.put(latKey(X0 + x, Y0 + ys[j + 1]), 1);
                }
                for (int y = ys[j]; y <= ys[j + 1]; y += Nation.STREET) {
                    pinned.put(latKey(X0 + xs[i], Y0 + y), 1);
                    pinned.put(latKey(X0 + xs[i + 1], Y0 + y), 1);
                }
            }
        }
    }

    private float[] cornerA; // cornerAmp at every sector corner (fixed once the street styles are)

    /** The bend at a sector corner: the weakest of the built sectors round it (none built: 0). */
    private float cornerAmp(int CX, int CY) {
        float a = Float.MAX_VALUE;
        for (int dy = -1; dy <= 0; dy++)
            for (int dx = -1; dx <= 0; dx++) {
                int sx = CX + dx, sy = CY + dy;
                if (sx < 0 || sy < 0 || sx >= SW || sy >= SW) continue;
                int s = sy * SW + sx;
                if (!n.built(s)) continue;
                a = Math.min(a, cWater[s] > 0 ? 0 : styleAmp(n.organic[s]));
            }
        return a == Float.MAX_VALUE ? 0 : a;
    }

    /** How far the lattice bends at tile (X, Y): the corners' bends, bilinear across the sector; 0 where pinned. */
    private float ampAt(int X, int Y) {
        if (X % Nation.STREET == 0 && Y % Nation.STREET == 0) {
            if (pinned.get(latKey(X, Y)) >= 0) return 0;
        } else {
            // between two lattice points of a pinned side
            int xa = X - X % Nation.STREET, ya = Y - Y % Nation.STREET;
            int xb = X % Nation.STREET == 0 ? xa : xa + Nation.STREET, yb = Y % Nation.STREET == 0 ? ya : ya + Nation.STREET;
            if (pinned.get(latKey(xa, ya)) >= 0 && pinned.get(latKey(xb, yb)) >= 0) return 0;
        }
        int sx = Math.min(SW - 1, X / Nation.SECT), sy = Math.min(SW - 1, Y / Nation.SECT);
        float fx = (X - sx * Nation.SECT) / (float) Nation.SECT, fy = (Y - sy * Nation.SECT) / (float) Nation.SECT;
        if (cornerA == null) {
            cornerA = new float[(SW + 1) * (SW + 1)];
            for (int j = 0; j <= SW; j++) for (int i = 0; i <= SW; i++) cornerA[j * (SW + 1) + i] = cornerAmp(i, j);
        }
        int ci = sy * (SW + 1) + sx;
        float a = cornerA[ci], b = cornerA[ci + 1], c = cornerA[ci + SW + 1], d = cornerA[ci + SW + 2];
        if (a == 0 && b == 0 && c == 0 && d == 0) return 0;
        // smoothstep across the sector, so the bend's strength has no kink at a sector's edge
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        float top = a + (b - a) * fx, bot = c + (d - c) * fx;
        float amp = top + (bot - top) * fy;
        if (amp <= 0 || pinned.size() == 0) return amp;
        // fading out towards a facility block's straight streets, so the curve eases into them without a kink
        boolean any = false;
        for (int j = -1; j <= 1 && !any; j++)
            for (int i = -1; i <= 1 && !any; i++) {
                int qx = sx + i, qy = sy + j;
                any = qx >= 0 && qy >= 0 && qx < SW && qy < SW && reserved[qy * SW + qx] > 0;
            }
        if (!any) return amp;
        float near = 48;
        int bx = X - X % Nation.STREET, by = Y - Y % Nation.STREET;
        for (int j = -48; j <= 64; j += Nation.STREET)
            for (int i = -48; i <= 64; i += Nation.STREET) {
                int px = bx + i, py = by + j;
                if (pinned.get(latKey(px, py)) < 0) continue;
                near = Math.min(near, (float) Math.sqrt((px - X) * (px - X) + (py - Y) * (py - Y)));
            }
        float t = near / 48;
        return amp * t * t * (3 - 2 * t);
    }

    /** Where lattice point (X, Y) (tiles) really lies: bent by a smooth field, so streets curve and blocks go irregular. */
    private float[] warp(int X, int Y) {
        float a = ampAt(X, Y);
        if (a == 0) return new float[]{X, Y};
        // one slow field (a wavelength of about 450 m): streets bend in long, gentle arcs, neighbours bend together,
        // and crossings stay near square; no small-scale wobble
        float dx = nWarpX.value(X / 115f, Y / 115f) * 20;
        float dy = nWarpY.value(X / 115f, Y / 115f) * 20;
        // the arterials (every 768 m) stay straight: across one the bend fades to nothing, easing in over 256 m
        dx *= ease(Math.min(X % Nation.ARTERIAL, Nation.ARTERIAL - X % Nation.ARTERIAL) / 64f);
        dy *= ease(Math.min(Y % Nation.ARTERIAL, Nation.ARTERIAL - Y % Nation.ARTERIAL) / 64f);
        return new float[]{X + dx * a, Y + dy * a};
    }

    private static float ease(float t) {
        t = Math.min(1, t);
        return t * t * (3 - 2 * t);
    }

    // candidate lattice segments: xa, ya, xb, yb, settlement, flags
    private static final int SEG_AVENUE = 1, SEG_DROP = 2, SEG_BRIDGE = 4, SEG_BACK = 8, SEG_INTS = 6;
    private int[] cand = new int[SEG_INTS * 4096];
    private int lat0, latEnd; // the junctions the lattice made
    private int candN;

    /** Per sector: 1 + the side (0 top, 1 left, 2 bottom, 3 right) a loop street leaves and rejoins, or 0. */
    private byte[] loopSide;
    private java.util.HashMap<Integer, List<Integer>> loopEdges;

    private boolean loopOn(int s, int side) {
        return loopSide != null && loopSide[s] == side + 1;
    }

    /**
     * Crescents and loops: in about one interior suburb sector in five, a street that leaves the road along one side
     * and comes back to it in one smooth arc, instead of the sector's own streets. The road along that side stays,
     * split where the loop meets it.
     */
    private void planLoops() {
        loopSide = new byte[SW * SW];
        for (int c = 0; c < SW * SW; c++) {
            if (n.organic[c] != Nation.O_SUBURB || reserved[c] != 0) continue;
            int x = c % SW, y = c / SW;
            if (x < 1 || y < 1 || x >= SW - 1 || y >= SW - 1) continue;
            if (!n.built(c - 1) || !n.built(c + 1) || !n.built(c - SW) || !n.built(c + SW)) continue;
            if (Rng.unit(seed, c, 0x100B) >= 0.2f) continue;
            // the loop's road: across the neighbourhood's streets (a distributor), whichever of the two the hash says
            boolean ns = streetsRunNS(c);
            int side = ns ? (Rng.unit(seed, c, 0x100C) < 0.5f ? 0 : 2) : (Rng.unit(seed, c, 0x100C) < 0.5f ? 1 : 3);
            // not where a neighbour's loop shares the road, nor on an arterial
            int line = side == 0 ? y * Nation.SECT : side == 2 ? (y + 1) * Nation.SECT : side == 1 ? x * Nation.SECT : (x + 1) * Nation.SECT;
            if (line % Nation.ARTERIAL == 0) continue;
            int across = side == 0 ? c - SW : side == 2 ? c + SW : side == 1 ? c - 1 : c + 1;
            if (loopSide[across] == ((side + 2) % 4) + 1) continue;
            loopSide[c] = (byte) (side + 1);
            // the road's split points where the loop meets it (16 and 48 tiles along), seen by whichever sector draws it
            int m = n.lines[c];
            n.lines[c] = (byte) (side == 0 || side == 2 ? (m & ~7) | 5 : (m & ~(7 << 3)) | (5 << 3));
        }
    }

    private boolean[] hasCore; // per settlement: it has built sectors that aren't fringe

    /** A fringe sector of a small town that has a core of other districts (its fringe gets no streets of its own). */
    private boolean outerFringe(int s) {
        if (!n.built(s) || n.district[s] != Nation.D_RURAL || reserved[s] != 0) return false; // (a facility's block keeps its streets)
        int set = n.secSettlement[s];
        return set >= 0 && hasCore[set] && smallPlace(set);
    }

    private void lattice() {
        hasCore = new boolean[n.settlements.size()];
        for (int s = 0; s < SW * SW; s++)
            if (n.built(s) && n.district[s] != Nation.D_RURAL && n.secSettlement[s] >= 0) hasCore[n.secSettlement[s]] = true;
        lat = new RoadGraph.LongIntMap(1 << 18);
        lat0 = roads.nodeCount;
        organicPlan();
        planLoops();
        candN = 0;
        for (int s = 0; s < SW * SW; s++) {
            if (!n.built(s)) continue;
            int sx = s % SW, sy = s / SW, X0 = sx * Nation.SECT, Y0 = sy * Nation.SECT, set = n.secSettlement[s];
            int mv = n.lines[s] & 7, mh = (n.lines[s] >> 3) & 7;
            boolean up = sy > 0 && n.built(s - SW), left = sx > 0 && n.built(s - 1);
            boolean down = sy < SW - 1 && n.built(s + SW), right = sx < SW - 1 && n.built(s + 1);
            // a curving sector on the town's edge: its streets stop short of it, by a ragged distance
            boolean small = smallPlace(set);
            raggedSec = !small && n.organic[s] != Nation.O_GRID && n.organic[s] != Nation.O_PARK && !(up && left && down && right) ? s : -1;
            raggedSides = (up ? 0 : 1) | (left ? 0 : 2) | (down ? 0 : 4) | (right ? 0 : 8);
            int k0 = candN;
            if (small && outerFringe(s)) {
                // a small town's fringe: no streets of its own; its houses face the road round the town's edge
                if (up && !outerFringe(s - SW)) hLine(X0, Y0, n.lines[s - SW] & 7, set, true, 0);
                if (left && !outerFringe(s - 1)) vLine(X0, Y0, (n.lines[s - 1] >> 3) & 7, set, true, 0);
                continue;
            }
            hLine(X0, Y0, mv | (up ? n.lines[s - SW] & 7 : 0), set, true, edgeDrop(s, up ? s - SW : -1, Y0, 0));
            vLine(X0, Y0, mh | (left ? (n.lines[s - 1] >> 3) & 7 : 0), set, true, edgeDrop(s, left ? s - 1 : -1, X0, 1));
            if (!down) hLine(X0, Y0 + Nation.SECT, mv, set, true, edgeDrop(s, -1, Y0 + Nation.SECT, 2));
            if (!right) vLine(X0 + Nation.SECT, Y0, mh, set, true, edgeDrop(s, -1, X0 + Nation.SECT, 3));
            int st = n.organic[s];
            float ends = small ? 0 : st == Nation.O_SUBURB ? 0.3f : st == Nation.O_FRINGE ? 0.4f : st == Nation.O_OLD ? 0.12f : 0;
            if (loopSide[s] != 0) mh = mv = 0; // (the loop instead)
            for (int i = 0; i < 3; i++) {
                if ((mh >> i & 1) != 0) hLine(X0, Y0 + Nation.STREET * (i + 1), mv, set, false, ends <= 0 ? 0 : endDrop(s, i, ends));
                if ((mv >> i & 1) != 0) vLine(X0 + Nation.STREET * (i + 1), Y0, mh, set, false, ends <= 0 ? 0 : endDrop(s, 3 + i, ends));
            }
            if (st != Nation.O_GRID && st != Nation.O_PARK) {
                // a place keeps a street: a small village whose every street fell away gets one through its middle
                boolean any = false;
                for (int k = k0; k < candN && !any; k++) any = (cand[k * SEG_INTS + 5] & SEG_DROP) == 0;
                if (!any) {
                    int k1 = candN;
                    raggedSec = -1;
                    if ((sx + sy & 1) == 0) hLine(X0, Y0 + Nation.SECT / 2, 0, set, false, 0);
                    else vLine(X0 + Nation.SECT / 2, Y0, 0, set, false, 0);
                    if (candN == k1) for (int k = k0; k < candN; k++) cand[k * SEG_INTS + 5] &= ~SEG_DROP;
                }
            }
        }
        raggedSec = -1;
        keepConnected();
        pruneStubs();
        keepConnected(); // (a pruned piece some other piece still hung on is put back)
        dropLoneBridges();
        for (int k = 0; k < candN; k++) {
            int o = k * SEG_INTS;
            if ((cand[o + 5] & SEG_DROP) != 0) continue;
            segment(cand[o], cand[o + 1], cand[o + 2], cand[o + 3], cand[o + 4], (cand[o + 5] & SEG_AVENUE) != 0, (cand[o + 5] & SEG_BRIDGE) != 0);
        }
        loopEdges = new java.util.HashMap<Integer, List<Integer>>();
        for (int c = 0; c < SW * SW; c++)
            if (loopSide[c] != 0)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) loopEdges.put(c + dy * SW + dx, new ArrayList<Integer>());
        for (int e = 0; e < roads.edgeCount; e++)
            for (int end = 0; end < 2; end++) {
                int nd = end == 0 ? roads.ea[e] : roads.eb[e];
                List<Integer> l = loopEdges.get(secAt(roads.nx[nd] / 16, roads.ny[nd] / 16));
                if (l != null && (l.isEmpty() || l.get(l.size() - 1) != e)) l.add(e);
            }
        for (int c = 0; c < SW * SW; c++) if (loopSide[c] != 0) loop(c, loopSide[c] - 1);
        loopEdges = null;
        cand = null;
        latEnd = roads.nodeCount;
        for (int s = 0; s < SW * SW; s++) {
            if (!n.built(s) || roadNode[s] >= 0) continue;
            int id = lat.get(latKey((s % SW) * Nation.SECT, (s / SW) * Nation.SECT));
            if (id < 0) id = nearestCorner(s, secCX(s), secCY(s));
            if (id >= 0) {
                roadNode[s] = id;
                roadOwner[s] = n.secSettlement[s];
            }
        }
    }

    /**
     * Whether the avenue on sector s's edge (side 0 top, 1 left, 2 bottom, 3 right; shared with built sector t, or the
     * town's edge if t < 0) is left out: 1 if so. Only between curving sectors and never on an arterial.
     */
    private int edgeDrop(int s, int t, int line, int side) {
        if (line % Nation.ARTERIAL == 0) return 0;
        // a small town is laid out whole: a road round every block of sectors and round its edge, no street ending in the fields
        if (smallPlace(n.secSettlement[s]) && (t < 0 || smallPlace(n.secSettlement[t]))) return 0;
        int a = n.organic[s], b = t >= 0 ? n.organic[t] : -1;
        if (a == Nation.O_GRID || b == Nation.O_GRID) return 0;
        if (loopOn(s, side) || t >= 0 && loopOn(t, (side + 2) % 4)) return 0;
        float p;
        boolean vertical = side == 1 || side == 3;
        boolean parallel = vertical == streetsRunNS(s);
        if (b < 0) p = a == Nation.O_PARK ? 0.95f : a == Nation.O_OLD ? 0.4f : 0.8f;
        else if (a == Nation.O_PARK && b == Nation.O_PARK) p = 0.96f;
        else if (a == Nation.O_PARK || b == Nation.O_PARK) p = 0.7f;
        else if (a == Nation.O_OLD && b == Nation.O_OLD) p = 0.3f;
        else if (a == Nation.O_SUBURB && b == Nation.O_SUBURB && streetsRunNS(s) == streetsRunNS(t)) p = parallel ? 0.8f : 0; // (the distributors across the streets stay)
        else p = 0.55f;
        return Rng.unit(seed ^ 0xED6EL, (long) s * 4 + side, line) < p ? 1 : 0;
    }

    /** A village or a town of under 15,000: laid out as a whole (a main street, side streets, a tidy edge). */
    private boolean smallPlace(int set) {
        if (set < 0) return false;
        Region.Settlement st = n.settlements.get(set);
        return st.kind == Region.S_VILLAGE || st.kind == Region.S_TOWN && st.residents < 15000;
    }

    /** For a minor street (index i of sector s): 4 drops its first piece, 8 its last (a cul-de-sac). */
    private int endDrop(int s, int i, float p) {
        float u = Rng.unit(seed ^ 0xC0DL, s, i);
        return u < p * 0.5f ? 4 : u < p ? 8 : 0;
    }

    /** An east-west lattice line at Y across one sector from X0, split where the streets in 'split' meet it. */
    private void hLine(int X0, int Y, int split, int set, boolean avenue, int drop) {
        line(X0, Y, true, split, set, avenue, drop);
    }

    private void vLine(int X, int Y0, int split, int set, boolean avenue, int drop) {
        line(X, Y0, false, split, set, avenue, drop);
    }

    private void line(int X, int Y, boolean horiz, int split, int set, boolean avenue, int drop) {
        int a = 0, pieces = 0;
        for (int i = 0; i <= 3; i++) if (i == 3 || (split >> i & 1) != 0) pieces++;
        int k = 0;
        for (int i = 0; i <= 3; i++) {
            if (i < 3 && (split >> i & 1) == 0) continue;
            int b = Nation.STREET * (i + 1);
            boolean d = drop == 1 || (drop & 4) != 0 && k == 0 || (drop & 8) != 0 && k == pieces - 1;
            if (horiz) candidate(X + a, Y, X + b, Y, set, avenue, d);
            else candidate(X, Y + a, X, Y + b, set, avenue, d);
            a = b;
            k++;
        }
    }

    private void candidate(int xa, int ya, int xb, int yb, int set, boolean avenue, boolean drop) {
        boolean wet = segWet(xa, ya, xb, yb);
        if (wet && (!avenue || !shortCrossing(xa, ya, xb, yb))) return;
        // a street round a facility's block is never left out
        if (raggedSec >= 0 && !drop && (outside(xa, ya) || outside(xb, yb))) drop = true;
        if (drop && pinned.get(latKey(xa, ya)) >= 0 && pinned.get(latKey(xb, yb)) >= 0) drop = false;
        if (wet) drop = false;
        if ((candN + 1) * SEG_INTS > cand.length) cand = Arrays.copyOf(cand, cand.length * 2);
        int o = candN++ * SEG_INTS;
        cand[o] = xa;
        cand[o + 1] = ya;
        cand[o + 2] = xb;
        cand[o + 3] = yb;
        cand[o + 4] = set;
        cand[o + 5] = (avenue ? SEG_AVENUE : 0) | (drop ? SEG_DROP : 0) | (wet ? SEG_BRIDGE : 0);
    }

    private int raggedSec = -1, raggedSides;

    /** True if lattice point (X, Y) of the ragged sector lies beyond the town's edge, which wanders in and out. */
    private boolean outside(int X, int Y) {
        int X0 = (raggedSec % SW) * Nation.SECT, Y0 = (raggedSec / SW) * Nation.SECT;
        int d = Integer.MAX_VALUE;
        if ((raggedSides & 1) != 0) d = Math.min(d, Y - Y0);
        if ((raggedSides & 2) != 0) d = Math.min(d, X - X0);
        if ((raggedSides & 4) != 0) d = Math.min(d, Y0 + Nation.SECT - Y);
        if ((raggedSides & 8) != 0) d = Math.min(d, X0 + Nation.SECT - X);
        if (d == Integer.MAX_VALUE) return false;
        float v = nDist.value(X / 70f + 31.7f, Y / 70f - 12.1f) * 0.7f + nDist.value(X / 23f - 5, Y / 23f + 77) * 0.3f;
        float thr = 2 + 44 * Math.max(0, Math.min(1, 0.45f + 1.1f * v));
        return d < thr;
    }

    /** The lattice point a loop of sector c on 'side' meets its road at, 16 or 48 tiles along (k = 0, 1). */
    private int[] loopEnd(int c, int side, int k) {
        // a crescent between the two corners, or a horseshoe from 16 to 48 tiles along
        boolean wide = Rng.unit(seed, c, 0x100E) < 0.5f;
        int X0 = (c % SW) * Nation.SECT, Y0 = (c / SW) * Nation.SECT, a = k == 0 ? (wide ? 0 : 16) : (wide ? Nation.SECT : 48);
        switch (side) {
            case 0: return new int[]{X0 + a, Y0};
            case 2: return new int[]{X0 + a, Y0 + Nation.SECT};
            case 1: return new int[]{X0, Y0 + a};
            default: return new int[]{X0 + Nation.SECT, Y0 + a};
        }
    }

    /**
     * Sector c's loop: from the road on 'side', 16 tiles along, round in a half ellipse into the sector (a shallow
     * crescent or a deep horseshoe) and back to the road 48 tiles along; bent by the same field as everything round
     * it, sampled every 2 tiles and kept where the curve needs it.
     */
    private void loop(int c, int side) {
        int[] ea = loopEnd(c, side, 0), eb = loopEnd(c, side, 1);
        int na = lat.get(latKey(ea[0], ea[1])), nb = lat.get(latKey(eb[0], eb[1]));
        if (na < 0 || nb < 0) return; // (its road was cut by water)
        int set = n.secSettlement[c];
        float depth = Math.abs(eb[0] - ea[0]) + Math.abs(eb[1] - ea[1]) > 40 ? 30 : 34;
        // inward: away from the road
        float ix = side == 1 ? 1 : side == 3 ? -1 : 0, iy = side == 0 ? 1 : side == 2 ? -1 : 0;
        float mx = (ea[0] + eb[0]) / 2f, my = (ea[1] + eb[1]) / 2f, hx = (eb[0] - ea[0]) / 2f, hy = (eb[1] - ea[1]) / 2f;
        int steps = 28;
        float[] px = new float[steps + 1], py = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            double t = Math.PI * i / steps;
            float lx = mx - hx * (float) Math.cos(t) + ix * depth * (float) Math.sin(t);
            float ly = my - hy * (float) Math.cos(t) + iy * depth * (float) Math.sin(t);
            int rx = Math.round(lx), ry = Math.round(ly);
            float[] w = i == 0 ? new float[]{(roads.nx[na] - 8) / 16, (roads.ny[na] - 8) / 16} : i == steps
                    ? new float[]{(roads.nx[nb] - 8) / 16, (roads.ny[nb] - 8) / 16} : warp(rx, ry);
            px[i] = w[0] + (i == 0 || i == steps ? 0 : lx - rx);
            py[i] = w[1] + (i == 0 || i == steps ? 0 : ly - ry);
        }
        // a loop that would cross another street (or come within a road's width of one) isn't laid
        float lx0 = Float.MAX_VALUE, ly0 = Float.MAX_VALUE, lx1 = -Float.MAX_VALUE, ly1 = -Float.MAX_VALUE;
        for (int i = 0; i <= steps; i++) {
            lx0 = Math.min(lx0, px[i]);
            lx1 = Math.max(lx1, px[i]);
            ly0 = Math.min(ly0, py[i]);
            ly1 = Math.max(ly1, py[i]);
        }
        lx0 -= 5;
        ly0 -= 5;
        lx1 += 5;
        ly1 += 5;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                List<Integer> l = loopEdges.get(c + dy * SW + dx);
                if (l == null) continue;
                for (int e : l) {
                    int a = roads.ea[e], b = roads.eb[e];
                    if (a == na || b == na || a == nb || b == nb) continue;
                    float ax = (roads.nx[a] - 8) / 16, ay = (roads.ny[a] - 8) / 16, bx = (roads.nx[b] - 8) / 16, by = (roads.ny[b] - 8) / 16;
                    if (Math.max(ax, bx) < lx0 || Math.min(ax, bx) > lx1 || Math.max(ay, by) < ly0 || Math.min(ay, by) > ly1) continue;
                    for (int i = 1; i < steps; i++) {
                        float qx = px[i] - ax, qy = py[i] - ay, ex = bx - ax, ey = by - ay, l2 = ex * ex + ey * ey;
                        float u = l2 <= 0 ? 0 : Math.max(0, Math.min(1, (qx * ex + qy * ey) / l2));
                        float rx = ax + ex * u - px[i], ry = ay + ey * u - py[i];
                        if (rx * rx + ry * ry < 5 * 5) return;
                    }
                }
            }
        int prev = na, i = 0;
        while (i < steps) {
            int j = i + 1;
            while (j + 1 <= steps && fits(px, py, i, j + 1)) j++;
            int node = j == steps ? nb : roads.addNode(px[j] * 16 + 8, py[j] * 16 + 8, set);
            int e = roads.addEdge(prev, node, RoadGraph.STREET, 1.5f * 16);
            // (the loops laid later see this one: two loops never cross)
            if (e >= 0)
                for (int end = 0; end < 2; end++) {
                    List<Integer> l = loopEdges.get(secAt(roads.nx[end == 0 ? prev : node] / 16, roads.ny[end == 0 ? prev : node] / 16));
                    if (l != null && (l.isEmpty() || l.get(l.size() - 1) != e)) l.add(e);
                }
            prev = node;
            i = j;
        }
    }

    /**
     * Stubs: a dead end less than about two and a half blocks (40 tiles) from the nearest junction is cut back to it, leaf by leaf, so
     * no short spur pokes out of a street; a dead end that's left is a deliberate close (it gets a turning head).
     * A loop's two ends count as junctions. A piece that is all its place has is kept.
     */
    private void pruneStubs() {
        RoadGraph.LongIntMap idx = new RoadGraph.LongIntMap(candN);
        int cnt = 0;
        int[] ends = new int[candN * 2];
        for (int k = 0; k < candN; k++)
            for (int e = 0; e < 2; e++) {
                long key = latKey(cand[k * SEG_INTS + e * 2], cand[k * SEG_INTS + e * 2 + 1]);
                int id = idx.get(key);
                if (id < 0) {
                    id = cnt++;
                    idx.put(key, id);
                }
                ends[k * 2 + e] = id;
            }
        int[] deg = new int[cnt];
        for (int k = 0; k < candN; k++)
            if ((cand[k * SEG_INTS + 5] & SEG_DROP) == 0) {
                deg[ends[k * 2]]++;
                deg[ends[k * 2 + 1]]++;
            }
        for (int c = 0; c < SW * SW; c++)
            if (loopSide[c] != 0)
                for (int e = 0; e < 2; e++) {
                    int[] p = loopEnd(c, loopSide[c] - 1, e);
                    int id = idx.get(latKey(p[0], p[1]));
                    if (id >= 0) deg[id] += 2;
                }
        // the pieces at each point, to walk along
        int[] head = new int[cnt], next = new int[candN * 2];
        Arrays.fill(head, -1);
        for (int k = 0; k < candN; k++)
            for (int e = 0; e < 2; e++) {
                next[k * 2 + e] = head[ends[k * 2 + e]];
                head[ends[k * 2 + e]] = k * 2 + e;
            }
        int[] chain = new int[64];
        // the pieces kept in each sector (by their middles)
        java.util.HashMap<Integer, Integer> secPieces = new java.util.HashMap<Integer, Integer>();
        for (int k = 0; k < candN; k++) {
            int o = k * SEG_INTS;
            if ((cand[o + 5] & SEG_DROP) != 0) continue;
            int c = secAt((cand[o] + cand[o + 2]) / 2f, (cand[o + 1] + cand[o + 3]) / 2f);
            Integer v = secPieces.get(c);
            secPieces.put(c, v == null ? 1 : v + 1);
        }
        for (int pass = 0; pass < 2; pass++)
            for (int start = 0; start < cnt; start++) {
                if (deg[start] != 1) continue;
                // walk from the dead end to the first junction, adding up the length
                int at = start, from = -1, len = 0, m = 0;
                boolean junction = false, avenue = false;
                while (m < chain.length) {
                    int piece = -1;
                    for (int q = head[at]; q >= 0; q = next[q]) {
                        int k = q >> 1;
                        if ((cand[k * SEG_INTS + 5] & SEG_DROP) == 0 && k != from) {
                            piece = k;
                            break;
                        }
                    }
                    if (piece < 0) break;
                    int o = piece * SEG_INTS;
                    len += Math.abs(cand[o + 2] - cand[o]) + Math.abs(cand[o + 3] - cand[o + 1]);
                    if ((cand[o + 5] & SEG_AVENUE) != 0) avenue = true;
                    chain[m++] = piece;
                    from = piece;
                    at = ends[piece * 2] == at ? ends[piece * 2 + 1] : ends[piece * 2];
                    if (deg[at] != 2) {
                        junction = deg[at] >= 3;
                        break;
                    }
                }
                // (a dead-end avenue, the side of a sector going nowhere, goes whatever its length: closes are streets)
                // (and a fringe lane that ends in the fields: the fringe's houses stand along roads that go somewhere)
                int k0 = chain[0] * SEG_INTS;
                int ex = ends[chain[0] * 2] == start ? cand[k0] : cand[k0 + 2], ey = ends[chain[0] * 2] == start ? cand[k0 + 1] : cand[k0 + 3];
                boolean fringe = n.organic[secAt(Math.min(W - 1, ex), Math.min(W - 1, ey))] == Nation.O_FRINGE;
                if (!junction || len >= (avenue || fringe ? 130 : 40)) continue;
                // never a bridge, and never a sector's last street (its people need somewhere to live)
                boolean keep = false;
                for (int q = 0; q < m && !keep; q++) {
                    int o = chain[q] * SEG_INTS;
                    if ((cand[o + 5] & SEG_BRIDGE) != 0) keep = true;
                    int c = secAt((cand[o] + cand[o + 2]) / 2f, (cand[o + 1] + cand[o + 3]) / 2f);
                    int left = secPieces.get(c);
                    for (int r = 0; r < m; r++) {
                        int o2 = chain[r] * SEG_INTS;
                        if (secAt((cand[o2] + cand[o2 + 2]) / 2f, (cand[o2 + 1] + cand[o2 + 3]) / 2f) == c) left--;
                    }
                    if (left <= 0 && n.residents[c] > 0) keep = true;
                }
                if (keep) continue;
                for (int q = 0; q < m; q++) {
                    int k = chain[q];
                    int o = k * SEG_INTS;
                    int c = secAt((cand[o] + cand[o + 2]) / 2f, (cand[o + 1] + cand[o + 3]) / 2f);
                    secPieces.put(c, secPieces.get(c) - 1);
                    cand[k * SEG_INTS + 5] |= SEG_DROP;
                    deg[ends[k * 2]]--;
                    deg[ends[k * 2 + 1]]--;
                }
            }
    }

    /** A bridge left joined to nothing at either end (its streets went) goes too, over and over until none is left. */
    private void dropLoneBridges() {
        RoadGraph.LongIntMap deg = new RoadGraph.LongIntMap(candN);
        for (boolean changed = true; changed; ) {
            changed = false;
            deg = new RoadGraph.LongIntMap(candN);
            for (int k = 0; k < candN; k++) {
                int o = k * SEG_INTS;
                if ((cand[o + 5] & SEG_DROP) != 0) continue;
                for (int e = 0; e < 2; e++) {
                    long key = latKey(cand[o + e * 2], cand[o + e * 2 + 1]);
                    deg.put(key, Math.max(0, deg.get(key)) + 1);
                }
            }
            for (int k = 0; k < candN; k++) {
                int o = k * SEG_INTS;
                if ((cand[o + 5] & (SEG_DROP | SEG_BRIDGE)) != SEG_BRIDGE) continue;
                if (deg.get(latKey(cand[o], cand[o + 1])) <= 1 || deg.get(latKey(cand[o + 2], cand[o + 3])) <= 1) {
                    // (one end hanging over the water: a bridge to nowhere)
                    if (deg.get(latKey(cand[o], cand[o + 1])) <= 1 && deg.get(latKey(cand[o + 2], cand[o + 3])) <= 1 || wetEnd(o)) {
                        cand[o + 5] |= SEG_DROP;
                        changed = true;
                    }
                }
            }
        }
    }

    /** True if either end of candidate o stands on water. */
    private boolean wetEnd(int o) {
        return Nation.wet(n.coverAt(cand[o], cand[o + 1])) || Nation.wet(n.coverAt(cand[o + 2], cand[o + 3]));
    }

    /** Puts back the fewest left-out streets that keep everything the full lattice joined still joined (first come). */
    private void keepConnected() {
        RoadGraph.LongIntMap idx = new RoadGraph.LongIntMap(candN);
        int[] parent = new int[candN * 2 + 1];
        int cnt = 0;
        int[] ends = new int[candN * 2];
        for (int k = 0; k < candN; k++) {
            int o = k * SEG_INTS;
            for (int e = 0; e < 2; e++) {
                long key = latKey(cand[o + e * 2], cand[o + e * 2 + 1]);
                int id = idx.get(key);
                if (id < 0) {
                    id = cnt++;
                    idx.put(key, id);
                    parent[id] = id;
                }
                ends[k * 2 + e] = id;
            }
        }
        for (int k = 0; k < candN; k++) if ((cand[k * SEG_INTS + 5] & SEG_DROP) == 0) union(parent, ends[k * 2], ends[k * 2 + 1]);
        for (int k = 0; k < candN; k++) {
            int o = k * SEG_INTS;
            if ((cand[o + 5] & SEG_DROP) == 0) continue;
            if (find(parent, ends[k * 2]) != find(parent, ends[k * 2 + 1])) {
                cand[o + 5] &= ~SEG_DROP;
                cand[o + 5] |= SEG_BACK;
                union(parent, ends[k * 2], ends[k * 2 + 1]);
            }
        }
        // what was put back only to reach junctions nothing else uses goes again (leaf by leaf)
        int[] deg = new int[cnt];
        boolean[] kept = new boolean[cnt];
        for (int k = 0; k < candN; k++) {
            int f = cand[k * SEG_INTS + 5];
            if ((f & SEG_DROP) != 0) continue;
            deg[ends[k * 2]]++;
            deg[ends[k * 2 + 1]]++;
            if ((f & SEG_BACK) == 0) kept[ends[k * 2]] = kept[ends[k * 2 + 1]] = true;
        }
        for (boolean changed = true; changed; ) {
            changed = false;
            for (int k = 0; k < candN; k++) {
                int o = k * SEG_INTS, f = cand[o + 5];
                if ((f & SEG_BACK) == 0 || (f & SEG_DROP) != 0) continue;
                int a = ends[k * 2], b = ends[k * 2 + 1];
                if (deg[a] == 1 && !kept[a] || deg[b] == 1 && !kept[b]) {
                    cand[o + 5] |= SEG_DROP;
                    deg[a]--;
                    deg[b]--;
                    changed = true;
                }
            }
        }
    }

    /** A lattice street from a to b: straight on the grid, or bent through extra junctions every 4 tiles where it curves. */
    private void segment(int xa, int ya, int xb, int yb, int set, boolean avenue, boolean wet) {
        boolean horiz = ya == yb;
        int line = horiz ? ya : xa;
        int na = latNode(xa, ya, set), nb = latNode(xb, yb, set);
        byte kind = avenue ? RoadGraph.AVENUE : RoadGraph.STREET;
        float half = (Nation.lineHalf(line) + 0.5f) * 16;
        float aa = ampAt(xa, ya), ab = ampAt(xb, yb);
        // in a curving suburb an avenue that isn't an arterial is as narrow as its streets
        if (avenue && line % Nation.ARTERIAL != 0 && curvingBothSides(horiz, line, horiz ? (xa + xb) / 2 : (ya + yb) / 2)) half = 1.5f * 16;
        int len = horiz ? xb - xa : yb - ya, steps = len / 4;
        if (wet || steps < 2 || (aa == 0 && ab == 0 && ampAt((xa + xb) / 2, (ya + yb) / 2) == 0)) {
            int e = roads.addEdge(na, nb, kind, half);
            if (e >= 0) roads.ebridge[e] = wet;
            return;
        }
        // the bent points, then only those the street needs to follow its curve within 0.15 of a tile
        float[] px = new float[steps + 1], py = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float[] p = i == 0 ? new float[]{(roads.nx[na] - 8) / 16, (roads.ny[na] - 8) / 16} : i == steps
                    ? new float[]{(roads.nx[nb] - 8) / 16, (roads.ny[nb] - 8) / 16} : warp(horiz ? xa + i * 4 : xa, horiz ? ya : ya + i * 4);
            px[i] = p[0];
            py[i] = p[1];
        }
        int prev = na, i = 0;
        while (i < steps) {
            int j = i + 1;
            while (j + 1 <= steps && fits(px, py, i, j + 1)) j++;
            int node = j == steps ? nb : roads.addNode(px[j] * 16 + 8, py[j] * 16 + 8, set);
            roads.addEdge(prev, node, kind, half);
            prev = node;
            i = j;
        }
    }

    /** True if the built sectors either side of a lattice line (at position 'at' along it) all curve: the width of an avenue there. */
    private boolean curvingBothSides(boolean horiz, int line, int at) {
        int any = 0;
        for (int k = -1; k <= 0; k++) {
            int sx = horiz ? at / Nation.SECT : line / Nation.SECT + k, sy = horiz ? line / Nation.SECT + k : at / Nation.SECT;
            if (sx < 0 || sy < 0 || sx >= SW || sy >= SW) continue;
            int s = sy * SW + sx;
            if (!n.built(s)) continue;
            if (n.organic[s] == Nation.O_GRID) return false;
            any++;
        }
        return any > 0;
    }

    /** True if every point between i and j lies within 0.15 of a tile of the chord from i to j. */
    private static boolean fits(float[] px, float[] py, int i, int j) {
        float ax = px[i], ay = py[i], dx = px[j] - ax, dy = py[j] - ay, l2 = dx * dx + dy * dy;
        if (l2 <= 0) return true;
        for (int k = i + 1; k < j; k++) {
            float cr = (px[k] - ax) * dy - (py[k] - ay) * dx;
            if (cr * cr > 0.0225f * l2) return false; // (within 0.15 of a tile: each drawn piece turns very little)
        }
        return true;
    }

    /** True where the line runs over water: both coarse cells either side of it are wet somewhere along it. */
    private boolean segWet(int xa, int ya, int xb, int yb) {
        if (ya == yb) {
            int r1 = ya / Nation.CELL, r0 = r1 - 1;
            for (int cx = xa / Nation.CELL; cx < xb / Nation.CELL; cx++)
                if (wetCell(cx, r1) && (r0 < 0 || wetCell(cx, r0))) return true;
        } else {
            int c1 = xa / Nation.CELL, c0 = c1 - 1;
            for (int cy = ya / Nation.CELL; cy < yb / Nation.CELL; cy++)
                if (wetCell(c1, cy) && (c0 < 0 || wetCell(c0, cy))) return true;
        }
        return false;
    }

    private boolean wetCell(int cx, int cy) {
        if (cx < 0 || cy < 0 || cx >= CW || cy >= CW) return true;
        return Nation.wet(n.cover[cy * CW + cx]);
    }

    /** An avenue may bridge water only if dry land is near on both sides (a river, not the sea). */
    private boolean shortCrossing(int xa, int ya, int xb, int yb) {
        int max = 26; // cells: about 1.6 km of water at most
        boolean horiz = ya == yb;
        int a = (horiz ? xa : ya) / Nation.CELL, b = (horiz ? xb : yb) / Nation.CELL, line = horiz ? ya : xa;
        int len = b - a;
        for (int dir = -1; dir <= 1; dir += 2) {
            boolean dry = false;
            for (int k = 0; k < max && !dry; k++) {
                int c = dir < 0 ? a - 1 - k : b + k;
                if (!crossWet(horiz, line, c)) dry = true;
                else len++;
            }
            if (!dry) return false;
        }
        return len <= max;
    }

    /** Whether the lattice line at 'line' (tiles) is over water at coarse cell c along it. */
    private boolean crossWet(boolean horiz, int line, int c) {
        int r1 = line / Nation.CELL, r0 = r1 - 1;
        if (c < 0 || c >= CW) return true;
        return horiz ? wetCell(c, r1) && (r0 < 0 || wetCell(c, r0)) : wetCell(r1, c) && (r0 < 0 || wetCell(r0, c));
    }

    /** Bridges on avenues across water too wide to build on, between two parts of the same place. */
    private void bridges() {
        int maxGap = 8; // sectors (2 km)
        for (int pass = 0; pass < 2; pass++) {
            boolean horiz = pass == 0;
            for (int line = 1; line < SW; line++) {
                int Y = line * Nation.SECT;
                if (Y % (2 * Nation.AVENUE) != 0) continue; // every other avenue
                int k = 0;
                while (k < SW) {
                    // a built sector touching the line, then a gap of unbuilt ones, then another built
                    int s = horiz ? line * SW + k : k * SW + line;
                    if (!touchBuilt(horiz, line, k)) {
                        k++;
                        continue;
                    }
                    int g = k + 1;
                    while (g < SW && !touchBuilt(horiz, line, g)) g++;
                    if (g >= SW || g - k - 1 < 1 || g - k - 1 > maxGap) {
                        k = g;
                        continue;
                    }
                    int sa = owner(horiz, line, k), sb = owner(horiz, line, g);
                    if (sa != sb) {
                        k = g;
                        continue;
                    }
                    int a = horiz ? lat.get(latKey((k + 1) * Nation.SECT, Y)) : lat.get(latKey(Y, (k + 1) * Nation.SECT));
                    int b = horiz ? lat.get(latKey(g * Nation.SECT, Y)) : lat.get(latKey(Y, g * Nation.SECT));
                    boolean wetGap = horiz ? segWet((k + 1) * Nation.SECT, Y, g * Nation.SECT, Y) : segWet(Y, (k + 1) * Nation.SECT, Y, g * Nation.SECT);
                    if (a >= 0 && b >= 0 && wetGap) {
                        int e = roads.addEdge(a, b, RoadGraph.AVENUE, (Nation.lineHalf(Y) + 0.5f) * 16);
                        if (e >= 0) roads.ebridge[e] = true;
                    }
                    k = g;
                }
            }
        }
    }

    /** True if a built sector lies on either side of the line at position k along it. */
    private boolean touchBuilt(boolean horiz, int line, int k) {
        return owner(horiz, line, k) >= 0;
    }

    private int owner(boolean horiz, int line, int k) {
        int a = horiz ? (line - 1) * SW + k : k * SW + line - 1, b = horiz ? line * SW + k : k * SW + line;
        if (n.built(a)) return n.secSettlement[a];
        if (b < SW * SW && n.built(b)) return n.secSettlement[b];
        return -1;
    }

    /** The lattice junction on sector s's corners nearest (x, y) tiles, or -1. */
    private int nearestCorner(int s, float x, float y) {
        int X0 = (s % SW) * Nation.SECT, Y0 = (s / SW) * Nation.SECT;
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int pass = 0; pass < 2 && best < 0; pass++) // on the avenues, else anywhere in it (a curving suburb's edge may have none)
        for (int j = 0; j <= Nation.SECT; j += Nation.STREET)
            for (int i = 0; i <= Nation.SECT; i += Nation.STREET) {
                if (pass == 0 && i % Nation.SECT != 0 && j % Nation.SECT != 0) continue;
                int id = lat.get(latKey(X0 + i, Y0 + j));
                if (id < 0) continue;
                float dx = X0 + i - x, dy = Y0 + j - y, d = dx * dx + dy * dy;
                if (d < bd) {
                    bd = d;
                    best = id;
                }
            }
        return best;
    }

    /** Each place's central junction: the avenue junction nearest its centre. */
    private void hubs() {
        int ns = n.settlements.size();
        float[] bd = new float[ns];
        Arrays.fill(bd, Float.MAX_VALUE);
        for (int i = 0; i < roads.nodeCount; i++) {
            int s = roads.nset[i];
            if (s < 0) continue;
            int L = latOf(i);
            if (L < 0) continue;
            int X = L >>> 16, Y = L & 0xFFFF;
            Region.Settlement st = n.settlements.get(s);
            // an avenue junction, else (a curving village may have none) any of its junctions, a long way behind
            float dx = X - st.cx, dy = Y - st.cy, d = dx * dx + dy * dy + (X % Nation.SECT != 0 && Y % Nation.SECT != 0 ? 1e9f : 0);
            if (d < bd[s]) {
                bd[s] = d;
                st.hubNode = i;
            }
        }
    }

    // ------------------------------------------------------------------ facilities

    private static final int[] FAC_SIDE = new int[Region.FKINDS];

    static {
        Arrays.fill(FAC_SIDE, 13);
        FAC_SIDE[Region.F_HOSPITAL] = FAC_SIDE[Region.F_POWER] = FAC_SIDE[Region.F_WATER] = FAC_SIDE[Region.F_FOODW] = 29;
        FAC_SIDE[Region.F_STATION] = FAC_SIDE[Region.F_DEPOT] = FAC_SIDE[Region.F_LAB] = FAC_SIDE[Region.F_GOV] = 29;
        FAC_SIDE[Region.F_PARK] = 45;
    }

    /** Police per 40,000 people, hospitals per 100,000, fire stations per 30,000 (every town has at least one). */
    public static int policeFor(int pop) {
        return Math.max(1, Math.round(pop / 40000f));
    }

    public static int hospitalsFor(int pop) {
        return Math.max(pop >= 8000 ? 1 : 0, Math.round(pop / 100000f));
    }

    public static int fireFor(int pop) {
        return Math.max(1, Math.round(pop / 30000f));
    }

    private final List<List<Integer>> claimOf = new ArrayList<List<Integer>>();
    private final List<List<Region.Facility>> facOf = new ArrayList<List<Region.Facility>>();

    private void facilities() {
        for (int i = 0; i < n.settlements.size(); i++) {
            claimOf.add(new ArrayList<Integer>());
            facOf.add(new ArrayList<Region.Facility>());
        }
        for (int c = 0; c < SW * SW; c++) if (n.built(c) && n.district[c] != Nation.D_PARK) claimOf.get(n.secSettlement[c]).add(c);
        for (Region.Settlement s : n.settlements) {
            int pop = n.targetPop.get(s.id);
            if (s.kind == Region.S_CITY) {
                many(s, Region.F_POLICE, policeFor(pop), 0.05f, 0.95f);
                many(s, Region.F_HOSPITAL, hospitalsFor(pop), 0.05f, 0.95f);
                many(s, Region.F_FIRE, fireFor(pop), 0.03f, 0.98f);
                place(s, Region.F_POWER, 0.6f, 1.2f);
                place(s, Region.F_WATER, 0.55f, 1.2f);
                place(s, Region.F_PHONE, 0.15f, 0.6f);
                place(s, Region.F_FUEL, 0.6f, 1.2f);
                place(s, Region.F_FOODW, 0.5f, 1.2f);
                place(s, Region.F_HALL, 0f, 0.15f);
                place(s, Region.F_STATION, 0f, 0.1f); // the central station, a whole block of the centre
                if (s.capital) {
                    place(s, Region.F_LAB, 0.1f, 0.5f);
                    place(s, Region.F_GOV, 0f, 0.2f);
                }
                place(s, Region.F_DEPOT, 0.3f, 0.8f);
                place(s, Region.F_PARK, 0.15f, 0.5f);
            } else if (s.kind == Region.S_TOWN) {
                many(s, Region.F_POLICE, policeFor(pop), 0f, 0.8f);
                many(s, Region.F_HOSPITAL, hospitalsFor(pop), 0f, 0.7f);
                many(s, Region.F_FIRE, fireFor(pop), 0f, 0.9f);
                place(s, Region.F_FUEL, 0.4f, 1.2f);
                place(s, Region.F_ARMORY, 0.3f, 1.2f);
                place(s, Region.F_HALL, 0f, 0.4f);
                if (pop >= 20000) place(s, Region.F_STATION, 0.05f, 0.4f);
            }
        }
    }

    private void many(Region.Settlement s, int kind, int count, float dmin, float dmax) {
        for (int i = 0; i < count; i++) place(s, kind, dmin, dmax);
    }

    private Region.Facility place(Region.Settlement s, int kind, float dmin, float dmax) {
        List<Integer> cand = claimOf.get(s.id);
        if (cand.isEmpty()) return null;
        boolean big = FAC_SIDE[kind] > 13;
        if (yardWide(s, kind)) {
            // the central station: the free sector nearest the middle
            int best = -1;
            float bd = Float.MAX_VALUE;
            for (int c : cand) {
                if (reserved[c] != 0 || corridor[c] || bigBlock(c, kind) == null) continue; // (not under a highway)
                float d = (float) Math.hypot(secCX(c) - s.cx, secCY(c) - s.cy);
                if (d < bd) {
                    bd = d;
                    best = c;
                }
            }
            if (best >= 0) {
                reserved[best] = -1;
                n.lines[best] = 0;
                Region.Facility f = facility(s, Nation.block((best % SW) * Nation.SECT, (best / SW) * Nation.SECT, 0, Nation.SECT, 0, Nation.SECT), kind);
                facOf.get(s.id).add(f);
                rehouse(best, s.id);
                return f;
            }
        }
        for (int round = 0; round < 3; round++) {
            int best = -1;
            float bs = -Float.MAX_VALUE;
            int[] bestBlock = null;
            for (int t = 0; t < 48; t++) {
                int c = cand.get(rng.nextInt(cand.size()));
                float d = secD[c];
                if (round == 0 && (d < dmin || d > dmax)) continue;
                if (round < 2 && kind == Region.F_PARK && n.district[c] == Nation.D_INDUSTRIAL) continue;
                if (big ? reserved[c] != 0 : reserved[c] == -1) continue;
                int[] blk = big ? bigBlock(c, kind) : smallBlock(c);
                if (blk == null) continue;
                float x = (blk[0] + blk[2]) / 2f, y = (blk[1] + blk[3]) / 2f;
                float far = 1e5f;
                for (Region.Facility f : facOf.get(s.id)) {
                    float dx = f.x / 16 - x, dy = f.y / 16 - y, dd = (float) Math.sqrt(dx * dx + dy * dy);
                    far = Math.min(far, f.kind == kind ? dd : dd * 3);
                }
                float score = far + rng.nextFloat() * 40;
                int dk = n.district[c];
                if ((kind == Region.F_POWER || kind == Region.F_FUEL || kind == Region.F_FOODW || kind == Region.F_DEPOT || kind == Region.F_WATER) && dk == Nation.D_INDUSTRIAL) score += 2000;
                if ((kind == Region.F_HALL || kind == Region.F_GOV) && dk == Nation.D_CORE) score += 2000;
                if (kind == Region.F_STATION && s.kind == Region.S_CITY) // as near the middle as it gets
                    score = 1e6f - (float) Math.hypot(x - s.cx, y - s.cy);
                if (kind == Region.F_LAB && dk == Nation.D_CAMPUS) score += 2000;
                if (score > bs) {
                    bs = score;
                    best = c;
                    bestBlock = blk;
                }
            }
            if (best < 0) continue;
            if (big) {
                reserved[best] = -1;
                movePeople = best;
                if (kind == Region.F_PARK || yardWide(s, kind)) n.lines[best] = 0;
                else n.lines[best] &= ~(1 | 8);
                bestBlock = Nation.block((best % SW) * Nation.SECT, (best / SW) * Nation.SECT, 0, n.lineOffsets(best, true)[1], 0, n.lineOffsets(best, false)[1]);
            } else {
                reserved[best] |= (short) (1 << bestBlock[4]);
            }
            Region.Facility f = facility(s, bestBlock, kind);
            facOf.get(s.id).add(f);
            if (movePeople >= 0 && n.lineOffsets(movePeople, true).length == 2 && n.lineOffsets(movePeople, false).length == 2) rehouse(movePeople, s.id);
            movePeople = -1;
            return f;
        }
        return null;
    }

    private int movePeople = -1;

    /** A sector a facility or landmark takes whole: its people live in the nearest lived-in sector of the place. */
    private void rehouse(int c, int set) {
        int people = n.residents[c];
        for (int r = 1; r <= 4 && people > 0; r++)
            for (int dy = -r; dy <= r && people > 0; dy++)
                for (int dx = -r; dx <= r && people > 0; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int x = c % SW + dx, y = c / SW + dy;
                    if (x < 0 || y < 0 || x >= SW || y >= SW) continue;
                    int m = y * SW + x;
                    if (n.secSettlement[m] != set || !n.built(m) || reserved[m] == -1 || n.district[m] == Nation.D_PARK) continue;
                    n.residents[m] += people;
                    n.residents[c] = 0;
                    people = 0;
                }
    }

    /** A city's central station: a whole sector's block, for its tracks and platforms. */
    private static boolean yardWide(Region.Settlement s, int kind) {
        return kind == Region.F_STATION && s.kind == Region.S_CITY;
    }

    private Region.Settlement placing;

    /** The block a big facility would get in sector c (merging the first lattice cells), or null if it's wet. */
    private int[] bigBlock(int c, int kind) {
        int m = kind == Region.F_PARK || yardWide(n.settlements.get(n.secSettlement[c]), kind) ? 0 : n.lines[c] & ~(1 | 8);
        int xb = (m & 2) != 0 ? 32 : (m & 4) != 0 ? 48 : 64, yb = (m & 16) != 0 ? 32 : (m & 32) != 0 ? 48 : 64;
        int[] b = Nation.block((c % SW) * Nation.SECT, (c / SW) * Nation.SECT, 0, xb, 0, yb);
        return dryBlock(b) ? b : null;
    }

    /** A free, dry block in sector c, with its index in the sector as a fifth number, or null. */
    private int[] smallBlock(int c) {
        List<int[]> bl = n.blocks(c);
        int start = rng.nextInt(bl.size());
        for (int k = 0; k < bl.size(); k++) {
            int i = (start + k) % bl.size();
            if (i >= 15 || (reserved[c] >> i & 1) != 0) continue;
            int[] b = bl.get(i);
            if (!dryBlock(b)) continue;
            return new int[]{b[0], b[1], b[2], b[3], i};
        }
        return null;
    }

    private boolean dryBlock(int[] b) {
        for (int y = b[1] / Nation.CELL; y <= b[3] / Nation.CELL; y++)
            for (int x = b[0] / Nation.CELL; x <= b[2] / Nation.CELL; x++)
                if (!landCell(y * CW + x)) return false;
        return true;
    }

    /** The facility on block b, laid out as RegionGen lays out a facility's block. */
    private Region.Facility facility(Region.Settlement s, int[] b, int kind) {
        Region.Facility f = new Region.Facility();
        f.id = n.facilities.size();
        f.kind = kind;
        f.settlement = s.id;
        f.bx0 = b[0];
        f.by0 = b[1];
        f.bx1 = b[2];
        f.by1 = b[3];
        int w = b[2] - b[0] + 1, h = b[3] - b[1] + 1;
        int ix0 = b[0] + 1, iy0 = b[1] + 1, ix1 = b[2] - 1, iy1 = b[3] - 1;
        int bkind, floors, bwid, bhei;
        switch (kind) {
            case Region.F_POLICE: bkind = Region.B_POLICE; floors = 3; bwid = w / 2; bhei = h - 4; break;
            case Region.F_HOSPITAL: bkind = Region.B_HOSPITAL; floors = 7; bwid = w - 4; bhei = h / 2; break;
            case Region.F_POWER: bkind = Region.B_POWER; floors = 4; bwid = w / 2; bhei = h / 2; break;
            case Region.F_FUEL: bkind = Region.B_FUEL; floors = 2; bwid = w / 3; bhei = h / 3; break;
            case Region.F_LAB: bkind = Region.B_LAB; floors = 9; bwid = w - 4; bhei = h - 5; break;
            case Region.F_DEPOT: bkind = Region.B_DEPOT; floors = 2; bwid = w - 4; bhei = h / 3; break;
            case Region.F_ARMORY: bkind = Region.B_ARMORY; floors = 2; bwid = w / 2; bhei = h / 2; break;
            case Region.F_WATER: bkind = Region.B_WATER; floors = 2; bwid = w / 2; bhei = h / 2; break;
            case Region.F_PHONE: bkind = Region.B_PHONE; floors = 6; bwid = w / 2; bhei = h / 2; break;
            case Region.F_FOODW: bkind = Region.B_FOODW; floors = 2; bwid = w - 4; bhei = h / 2; break;
            case Region.F_FIRE: bkind = Region.B_FIRE; floors = 2; bwid = w / 2; bhei = h / 2; break;
            case Region.F_HALL: bkind = Region.B_HALL; floors = 5; bwid = w - 5; bhei = h - 6; break;
            case Region.F_STATION: bkind = Region.B_STATION; floors = 3; bwid = w - 4; bhei = Nation.yardHall(w); break;
            case Region.F_GOV: bkind = Region.B_GOV; floors = 6; bwid = w - 5; bhei = h - 6; break;
            case Region.F_PARK: bkind = -1; floors = 0; bwid = 0; bhei = 0; break;
            default: bkind = Region.B_OFFICE; floors = 3; bwid = w / 2; bhei = h / 2;
        }
        if (bkind >= 0) {
            bwid = Math.max(3, bwid);
            bhei = Math.max(3, bhei);
            int bx = ix0 + 1, by = iy0 + 1;
            int res = kind == Region.F_HOSPITAL ? 180 : kind == Region.F_LAB ? 90 : 0;
            f.building = n.addBuilding(bx, by, Math.min(bwid, ix1 - bx), Math.min(bhei, iy1 - by), bkind, floors, s.id, res, roof(bkind));
            if (kind == Region.F_POWER) n.addBuilding(ix1 - 5, iy1 - 5, 5, 5, Region.B_POWER, 6, s.id, 0, 0xFFB8B4AA);
        }
        f.x = ((ix0 + ix1) / 2f + (kind == Region.F_POLICE ? (ix1 - ix0) / 4f : 0)) * 16 + 8;
        f.y = (iy1 - 1) * 16 + 8;
        if (kind == Region.F_STATION) f.y = (Nation.yard(b)[2] - 2) * 16 + 8; // on the platform by the station
        if (kind == Region.F_PARK) {
            f.x = (ix0 + ix1) / 2f * 16 + 8;
            f.y = (iy0 + iy1) / 2f * 16 + 8;
        }
        f.name = s.name + " " + Region.FNAMES[kind];
        n.facilities.add(f);
        return f;
    }

    private static int roof(int kind) {
        switch (kind) {
            case Region.B_POLICE: return 0xFF4A5A7A;
            case Region.B_HOSPITAL: return 0xFFD8D8D4;
            case Region.B_POWER: return 0xFF8A7A6A;
            case Region.B_FUEL: return 0xFFB0A060;
            case Region.B_LAB: return 0xFFC8D0D4;
            case Region.B_BARRACKS: return 0xFF6A6E4E;
            case Region.B_HANGAR: return 0xFF7A7E6A;
            case Region.B_ARMORY: return 0xFF6E7250;
            case Region.B_DEPOT: return 0xFF8A8A70;
            case Region.B_CELLBLOCK: return 0xFF8E8A84;
            case Region.B_WATER: return 0xFF6A8AA0;
            case Region.B_PHONE: return 0xFF7A7090;
            case Region.B_FOODW: return 0xFF9A8A60;
            case Region.B_FIRE: return 0xFFA83A30;
            case Region.B_HALL: return 0xFFB8AC90;
            case Region.B_STATION: return 0xFF8A6A50;
            case Region.B_TERMINAL: return 0xFFB0B8C0;
            case Region.B_DOCK: return 0xFF7A8088;
            case Region.B_GOV: return 0xFFD0C8B0;
            default: return 0xFF888888;
        }
    }

    // ------------------------------------------------------------------ landmarks

    /**
     * The named landmarks content.ini's [landmark] sections ask for: each on a block of a sector of its own in a place
     * (the capital, every city, the towns), in a district type it likes and a band of distance from the middle,
     * laid out as its kind is (a stadium in its car parks, the capitol on its lawns, a cathedral's cross on a square,
     * twin towers, a university round its quad, a hospital campus, a mall in its car park, a port on the water).
     * The sector's people move next door; its streets go round it. The longest bridge is named after finishGraphs.
     */
    private void landmarks() {
        boolean[] taken = new boolean[SW * SW];
        for (Data.Landmark d : Data.landmarks()) {
            if (d.layout.equals("bridge")) continue;
            for (Region.Settlement s : n.settlements) {
                if (!landmarkIn(d, s)) continue;
                int best = -1;
                float bs = -Float.MAX_VALUE;
                long salt = d.id.hashCode();
                for (int c : claimOf.get(s.id)) {
                    if (reserved[c] != 0 || corridor[c] || taken[c] || cWater[c] > 0) continue;
                    if (!landmarkDistrict(d, c)) continue;
                    float dist = secD[c];
                    if (dist < d.near || dist > d.far) continue;
                    boolean clear = true;
                    for (int k = 0; k < 8 && clear; k++) {
                        int x = c % SW + DX[k], y = c / SW + DY[k];
                        if (x >= 0 && y >= 0 && x < SW && y < SW && taken[y * SW + x]) clear = false;
                    }
                    if (!clear) continue;
                    float score = -Math.abs(dist - (d.near + d.far) / 2) + Rng.unit(seed, c, salt) * 0.25f;
                    if (score > bs) {
                        bs = score;
                        best = c;
                    }
                }
                if (best < 0) continue;
                taken[best] = true;
                landmarkBlock(d, s, best);
            }
        }
    }

    private boolean landmarkIn(Data.Landmark d, Region.Settlement s) {
        for (String p : d.places) {
            if (p.equals("capital") && s.capital) return true;
            if (p.equals("cities") && s.kind == Region.S_CITY && !s.capital) return true;
            if (p.equals("towns") && s.kind == Region.S_TOWN) return true;
        }
        return false;
    }

    private boolean landmarkDistrict(Data.Landmark d, int c) {
        for (String k : d.districts) {
            if (k.equals("coast")) {
                for (int j = 0; j < 4; j++) {
                    int x = c % SW + DX[j], y = c / SW + DY[j];
                    if (x >= 0 && y >= 0 && x < SW && y < SW && cWater[y * SW + x] >= 10) return true;
                }
                continue;
            }
            for (int i = 0; i < Nation.DISTRICT_IDS.length; i++)
                if (Nation.DISTRICT_IDS[i].equals(k) && n.district[c] == i) return true;
        }
        return false;
    }

    /** Lays landmark d out on the block of sector c (a whole sector's block, its minor streets gone). */
    private void landmarkBlock(Data.Landmark d, Region.Settlement s, int c) {
        reserved[c] = -1;
        n.lines[c] = 0;
        int X0 = (c % SW) * Nation.SECT, Y0 = (c / SW) * Nation.SECT;
        int[] b = Nation.block(X0, Y0, 0, Nation.SECT, 0, Nation.SECT);
        int x0 = b[0], y0 = b[1], x1 = b[2], y1 = b[3], w = x1 - x0 + 1, h = y1 - y0 + 1, set = s.id;
        // its people live next door
        rehouse(c, set);
        Rng r = new Rng(Rng.hash(seed ^ 0x1A4DL, c, d.id.hashCode()));
        int kind = d.building, f = d.floors, main = -1;
        int mx = (x0 + x1) / 2, my = (y0 + y1) / 2;
        switch (d.layout) {
            case "stadium": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.PLAZA, Tile.PLAZA);
                for (int k = 0; k < 4; k++) // car parks in the corners
                    n.op(set, Nation.OP_FILL, k % 2 == 0 ? x0 + 1 : x1 - 12, k < 2 ? y0 + 1 : y1 - 8, k % 2 == 0 ? x0 + 12 : x1 - 1, k < 2 ? y0 + 8 : y1 - 1, Tile.LOT, Tile.LOT);
                main = n.addBuilding(x0 + 7, y0 + 10, w - 14, h - 20, kind, f, set, 0, roofOf(kind, r));
                break;
            }
            case "capitol": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.PARK, Tile.PARK);
                n.op(set, Nation.OP_FILL, mx - 3, y0, mx + 3, y1, Tile.PLAZA, Tile.PLAZA); // the mall up to its steps
                n.op(set, Nation.OP_FILL, x0 + 6, my - 2, x1 - 6, my + 2, Tile.PLAZA, Tile.PLAZA);
                main = n.addBuilding(mx - 17, y0 + 6, 35, 17, kind, f, set, 0, roofOf(kind, r));
                break;
            }
            case "cathedral": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.PLAZA, Tile.PLAZA);
                n.op(set, Nation.OP_FILL, x0 + 2, y1 - 12, x1 - 2, y1 - 2, Tile.PARK, Tile.PARK); // the close
                main = n.addBuilding(mx - 19, my - 7, 38, 12, kind, f, set, 0, roofOf(kind, r)); // the nave, west to east
                n.addBuilding(mx + 4, my - 17, 11, 10, kind, f, set, 0, roofOf(kind, r)); // the transept's arms
                n.addBuilding(mx + 4, my + 5, 11, 10, kind, f, set, 0, roofOf(kind, r));
                break;
            }
            case "towers": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.PLAZA, Tile.PLAZA);
                main = n.addBuilding(x0 + 6, y0 + 6, 16, 16, Region.B_TOWER, f, set, 0, 0xFF8EA4B8);
                n.addBuilding(x1 - 21, y1 - 21, 16, 16, Region.B_TOWER, Math.max(1, f - 3), set, 0, 0xFF8EA4B8);
                n.addBuilding(x0 + 6, y1 - 15, 22, 10, Region.B_OFFICE, 5, set, 0, Data.roof(Region.B_OFFICE, r, true));
                n.addBuilding(x1 - 27, y0 + 6, 22, 10, Region.B_OFFICE, 5, set, 0, Data.roof(Region.B_OFFICE, r, true));
                break;
            }
            case "university": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.PARK, Tile.PARK);
                n.op(set, Nation.OP_FILL, mx - 11, my - 8, mx + 11, my + 8, Tile.PLAZA, Tile.PLAZA); // the quad
                main = n.addBuilding(mx - 12, y0 + 4, 24, 10, kind, f, set, 0, 0xFFA86A50); // the great hall
                n.addBuilding(x0 + 3, y0 + 4, 12, 18, kind, f - 1, set, 0, 0xFF9A7A60);
                n.addBuilding(x1 - 14, y0 + 4, 12, 18, kind, f - 1, set, 0, 0xFF9A7A60);
                n.addBuilding(x0 + 3, y1 - 21, 12, 18, kind, f, set, 0, 0xFFA07258);
                n.addBuilding(x1 - 14, y1 - 21, 12, 18, kind, f, set, 0, 0xFFA07258);
                n.addBuilding(mx - 12, y1 - 13, 24, 10, kind, f + 1, set, 0, 0xFF8E8A84); // the library
                break;
            }
            case "hospital": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.LOT, Tile.LOT);
                n.op(set, Nation.OP_FILL, x0 + 1, y1 - 14, x1 - 1, y1 - 1, Tile.PARK, Tile.PARK);
                main = n.addBuilding(x0 + 6, y0 + 5, w - 12, 15, kind, f, set, 120, roofOf(kind, r));
                n.addBuilding(x0 + 6, y0 + 24, 14, 16, kind, f - 3, set, 60, roofOf(kind, r));
                n.addBuilding(x1 - 19, y0 + 24, 14, 16, kind, f - 3, set, 60, roofOf(kind, r));
                break;
            }
            case "mall": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.LOT, Tile.LOT);
                main = n.addBuilding(x0 + 8, y0 + 12, w - 16, h - 26, kind, f, set, 0, 0xFFC8C2B8);
                break;
            }
            case "port": {
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.LOT, Tile.LOT);
                // the water side: the neighbouring sector with most water
                int bestK = 0, bw = -1;
                for (int k = 0; k < 4; k++) {
                    int x = c % SW + DX[k], y = c / SW + DY[k];
                    if (x < 0 || y < 0 || x >= SW || y >= SW) continue;
                    if (cWater[y * SW + x] > bw) {
                        bw = cWater[y * SW + x];
                        bestK = k;
                    }
                }
                // the quay out over the water, the terminal on the land side, containers between
                int qd = 16;
                if (bestK == 0) n.op(set, Nation.OP_WATER, x1 + 1, y0 + 4, x1 + qd, y1 - 4, Tile.BRIDGE, Tile.BRIDGE);
                else if (bestK == 1) n.op(set, Nation.OP_WATER, x0 - qd, y0 + 4, x0 - 1, y1 - 4, Tile.BRIDGE, Tile.BRIDGE);
                else if (bestK == 2) n.op(set, Nation.OP_WATER, x0 + 4, y1 + 1, x1 - 4, y1 + qd, Tile.BRIDGE, Tile.BRIDGE);
                else n.op(set, Nation.OP_WATER, x0 + 4, y0 - qd, x1 - 4, y0 - 1, Tile.BRIDGE, Tile.BRIDGE);
                boolean alongX = bestK >= 2;
                int tx = bestK == 0 ? x0 + 3 : bestK == 1 ? x1 - 12 : mx - 12, ty = bestK == 2 ? y0 + 3 : bestK == 3 ? y1 - 12 : my - 12;
                main = n.addBuilding(tx, ty, alongX ? 24 : 10, alongX ? 10 : 24, kind, f, set, 0, roofOf(kind, r));
                int[] cont = {0xFFB8443A, 0xFF3A6EA8, 0xFF4E8A4A, 0xFFD08A3A, 0xFF8A8A8A, 0xFF6A4A8A};
                for (int row = 0; row < 4; row++)
                    for (int k = 0; k < 5; k++) {
                        int cx, cy, cw, ch;
                        if (alongX) {
                            cx = x0 + 4 + k * 10;
                            cy = (bestK == 2 ? y0 + 16 : y0 + 4) + row * 5;
                            cw = 8;
                            ch = 3;
                        } else {
                            cx = (bestK == 0 ? x0 + 16 : x0 + 4) + row * 5;
                            cy = y0 + 4 + k * 10;
                            cw = 3;
                            ch = 8;
                        }
                        if (cx + cw > x1 - 1 || cy + ch > y1 - 1 || r.chance(0.15f)) continue;
                        n.addBuilding(cx, cy, cw, ch, Region.B_WAREHOUSE, 1, set, 0, cont[r.nextInt(cont.length)]);
                    }
                break;
            }
            default:
                n.op(set, Nation.OP_FILL, x0, y0, x1, y1, Tile.PLAZA, Tile.PLAZA);
                main = n.addBuilding(mx - 10, my - 8, 20, 16, kind, f, set, 0, roofOf(kind, r));
        }
        Nation.Landmark l = new Nation.Landmark();
        l.id = d.id;
        l.name = d.name.replace("{place}", s.name).replace("{country}", n.name == null ? s.name : n.name);
        l.desc = d.desc;
        l.settlement = s.id;
        l.building = main;
        l.x0 = x0;
        l.y0 = y0;
        l.x1 = x1;
        l.y1 = y1;
        l.x = mx * 16 + 8;
        l.y = my * 16 + 8;
        n.landmarks.add(l);
    }

    private static int roofOf(int kind, Rng r) {
        return Data.roof(kind, r, true);
    }

    /** The famous bridge: the longest road bridge in the country, named after the city nearest it. */
    private void famousBridge() {
        Data.Landmark d = null;
        for (Data.Landmark l : Data.landmarks()) if (l.layout.equals("bridge")) d = l;
        if (d == null) return;
        int best = -1;
        float bl = 40 * 16; // at least 160 m
        for (int e = 0; e < roads.edgeCount; e++) {
            if (!roads.ebridge[e] || roads.ekind[e] == RoadGraph.STREET) continue;
            // the water it spans, not the edge's length
            float wet = wetAlong(roads.nx[roads.ea[e]] / 16, roads.ny[roads.ea[e]] / 16, roads.nx[roads.eb[e]] / 16, roads.ny[roads.eb[e]] / 16) * 16;
            if (wet > bl) {
                bl = wet;
                best = e;
            }
        }
        if (best < 0) return;
        float ax = roads.nx[roads.ea[best]], ay = roads.ny[roads.ea[best]], bx = roads.nx[roads.eb[best]], by = roads.ny[roads.eb[best]];
        Region.Settlement near = null;
        float nd = Float.MAX_VALUE;
        for (Region.Settlement s : n.settlements) {
            if (s.kind != Region.S_CITY && s.kind != Region.S_TOWN) continue;
            float dx = s.cx * 16f - (ax + bx) / 2, dy = s.cy * 16f - (ay + by) / 2, dd = dx * dx + dy * dy;
            if (dd < nd) {
                nd = dd;
                near = s;
            }
        }
        Nation.Landmark l = new Nation.Landmark();
        l.id = d.id;
        l.name = d.name.replace("{place}", near != null ? near.name : n.name).replace("{country}", n.name);
        l.desc = d.desc;
        l.settlement = near != null ? near.id : -1;
        l.building = -1;
        l.edge = best;
        l.x0 = (int) (Math.min(ax, bx) / 16);
        l.y0 = (int) (Math.min(ay, by) / 16);
        l.x1 = (int) (Math.max(ax, bx) / 16);
        l.y1 = (int) (Math.max(ay, by) / 16);
        l.x = (ax + bx) / 2;
        l.y = (ay + by) / 2;
        n.landmarks.add(l);
    }

    // ------------------------------------------------------------------ doors of the national buildings

    /**
     * Each national building's door, worked out from what the chunk generator will paint round it (the facility
     * blocks, the site operations and the other national buildings), so no chunk has to be made for it: the middle of
     * a side, the first with the best ground (pavement, lot or plaza before anything else walkable), as World's doors
     * pick. A side whose ground only the chunk knows (terrain, roads, lattice blocks) isn't a candidate; a building with
     * no known side keeps -1 and World works its door out from the tiles.
     */
    private void doors() {
        int nb = n.bCount;
        n.bdoor = new int[nb];
        // national buildings bucketed by chunk, to test "inside another building" cheaply
        int sw = n.sw;
        java.util.HashMap<Integer, List<Integer>> byChunk = new java.util.HashMap<Integer, List<Integer>>();
        for (int b = 0; b < nb; b++)
            for (int cy = n.by[b] >> 6; cy <= (n.by[b] + n.bh[b] - 1) >> 6; cy++)
                for (int cx = n.bx[b] >> 6; cx <= (n.bx[b] + n.bw[b] - 1) >> 6; cx++) {
                    Integer k = cy * sw + cx;
                    List<Integer> l = byChunk.get(k);
                    if (l == null) byChunk.put(k, l = new ArrayList<Integer>());
                    l.add(b);
                }
        List<Region.Facility> lat = new ArrayList<Region.Facility>();
        for (Region.Facility f : n.facilities) if (ChunkGen.latticeFacility(n, f)) lat.add(f);
        for (int b = 0; b < nb; b++) {
            int x0 = n.bx[b], y0 = n.by[b], x1 = x0 + n.bw[b] - 1, y1 = y0 + n.bh[b] - 1;
            int mx = (x0 + x1) / 2, my = (y0 + y1) / 2;
            int[][] cand = {{mx, y1 + 1}, {mx, y0 - 1}, {x0 - 1, my}, {x1 + 1, my}};
            int best = -1, door = -1;
            for (int[] p : cand) {
                int t = knownTile(p[0], p[1], byChunk, lat);
                if (t < 0 || !Tile.walkable(t)) continue;
                int score = (t == Tile.PAVEMENT || t == Tile.LOT || t == Tile.PLAZA) ? 2 : 1;
                if (score > best) {
                    best = score;
                    door = p[1] * n.size + p[0];
                }
            }
            n.bdoor[b] = door;
        }
    }

    /** The tile the chunk generator will paint at (x, y) as far as the nation knows it, or -1 if only the chunk knows. */
    private int knownTile(int x, int y, java.util.HashMap<Integer, List<Integer>> byChunk, List<Region.Facility> lat) {
        if (x < 0 || y < 0 || x >= n.size || y >= n.size) return -1;
        List<Integer> l = byChunk.get((y >> 6) * n.sw + (x >> 6));
        if (l != null)
            for (int b : l)
                if (x >= n.bx[b] && y >= n.by[b] && x < n.bx[b] + n.bw[b] && y < n.by[b] + n.bh[b]) return Tile.BUILDING;
        int t = -1;
        int[] so = n.siteOps;
        for (int o = 0; o < n.siteOpCount; o++) {
            int k = o * Nation.OP_INTS;
            int ax = so[k + 2], ay = so[k + 3], bx = so[k + 4], by = so[k + 5];
            if (x < ax || x > bx || y < ay || y > by) continue;
            boolean rim = x == ax || x == bx || y == ay || y == by;
            int tk = so[k + 6];
            switch (so[k + 1]) {
                case Nation.OP_FILL: t = tk; break;
                case Nation.OP_FRAME: t = rim ? so[k + 7] : tk; break;
                case Nation.OP_OUTLINE: if (rim) t = tk; break;
                case Nation.OP_LAND: t = t >= 0 && Tile.water(t) ? t : tk; break;
                case Nation.OP_WATER: if (t >= 0 && Tile.water(t)) t = tk; break;
                default:
            }
        }
        for (Region.Facility f : lat) {
            if (x < f.bx0 || x > f.bx1 || y < f.by0 || y > f.by1) continue;
            if (t >= 0 && t != Tile.GRASS) return t; // (facility ground doesn't cover hard ground)
            if (f.kind == Region.F_PARK) return -1;
            return x == f.bx0 || x == f.bx1 || y == f.by0 || y == f.by1 ? Tile.PAVEMENT : Tile.LOT;
        }
        return t;
    }

    // ------------------------------------------------------------------ large sites, as data

    private void sites() {
        for (Region.Settlement s : n.settlements) {
            switch (s.kind) {
                case Region.S_BASE: siteBase(s); break;
                case Region.S_PRISON: sitePrison(s); break;
                case Region.S_AIRBASE:
                case Region.S_AIRPORT: siteAirfield(s); break;
                case Region.S_NAVAL: siteNaval(s); break;
                default:
            }
        }
    }

    private int node(float tx, float ty, int set) {
        return roads.addNode(tx * 16 + 8, ty * 16 + 8, set);
    }

    private Region.Facility siteFacility(Region.Settlement s, int kind, float x, float y, int[] rect, String name) {
        Region.Facility f = new Region.Facility();
        f.id = n.facilities.size();
        f.kind = kind;
        f.settlement = s.id;
        f.x = x;
        f.y = y;
        if (rect != null) {
            f.bx0 = rect[0];
            f.by0 = rect[1];
            f.bx1 = rect[2];
            f.by1 = rect[3];
        }
        f.name = name;
        n.facilities.add(f);
        return f;
    }

    private void siteBase(Region.Settlement s) {
        int[] r = siteRect(s);
        int x0 = r[0], y0 = r[1], x1 = r[2], y1 = r[3], cx = s.cx, cy = s.cy;
        n.op(s.id, Nation.OP_FRAME, x0, y0, x1, y1, Tile.BASE, Tile.FENCE);
        n.op(s.id, Nation.OP_FILL, x0, cy - 2, x1, cy + 2, Tile.ROAD, 0);
        n.op(s.id, Nation.OP_FILL, cx - 2, y0, cx + 2, y1, Tile.ROAD, 0);
        int hub = node(cx, cy, s.id);
        int[][] ends = {{x0, cy}, {x1, cy}, {cx, y0}, {cx, y1}};
        for (int[] e : ends) {
            int g = node(e[0], e[1], s.id);
            roads.addEdge(hub, g, RoadGraph.AVENUE, 2.5f * 16);
            attach.get(s.id).add(g);
            s.edgeNodes.add(g);
        }
        s.hubNode = hub;
        // barracks to the north-west, the motor pool north-east, helipads south-west, the depot south-east
        for (int yy = y0 + 4; yy + 5 <= cy - 6; yy += 12)
            for (int xx = x0 + 4; xx + 11 <= cx - 6; xx += 16) n.addBuilding(xx, yy, 11, 5, Region.B_BARRACKS, 2, s.id, 0, roof(Region.B_BARRACKS));
        for (int xx = cx + 6; xx + 20 <= x1 - 4; xx += 26) n.addBuilding(xx, y0 + 4, 20, 12, Region.B_HANGAR, 2, s.id, 0, roof(Region.B_HANGAR));
        n.op(s.id, Nation.OP_FILL, cx + 6, y0 + 20, x1 - 4, cy - 6, Tile.LOT, 0);
        int pads = 0;
        for (int yy = cy + 8; yy + 8 <= y1 - 4 && pads < 6; yy += 24)
            for (int xx = x0 + 8; xx + 8 <= cx - 6 && pads < 6; xx += 24) {
                n.op(s.id, Nation.OP_FILL, xx, yy, xx + 7, yy + 7, Tile.PLAZA, 0);
                siteFacility(s, Region.F_HELIPAD, (xx + 4) * 16, (yy + 4) * 16, null, s.name + " Helipad");
                pads++;
            }
        n.addBuilding(cx + 8, cy + 8, 24, 12, Region.B_DEPOT, 2, s.id, 0, roof(Region.B_DEPOT));
        n.addBuilding(cx + 8, cy + 24, 8, 6, Region.B_FUEL, 1, s.id, 0, roof(Region.B_FUEL));
        siteFacility(s, Region.F_BASE, (cx + 8) * 16, (cy + 8) * 16, r, s.name);
    }

    private void sitePrison(Region.Settlement s) {
        int[] r = siteRect(s);
        int x0 = r[0], y0 = r[1], x1 = r[2], y1 = r[3], cx = s.cx, cy = s.cy;
        n.op(s.id, Nation.OP_FILL, x0, y0, x1, y1, Tile.YARD, 0);
        n.op(s.id, Nation.OP_OUTLINE, x0, y0, x1, y1, Tile.WALL, 0);
        n.op(s.id, Nation.OP_OUTLINE, x0 + 2, y0 + 2, x1 - 2, y1 - 2, Tile.FENCE, 0);
        n.op(s.id, Nation.OP_FILL, cx - 2, cy, cx + 2, y1 + 1, Tile.ROAD, 0);
        n.op(s.id, Nation.OP_FILL, cx - 10, cy - 4, cx + 10, cy + 4, Tile.PLAZA, 0);
        int hub = node(cx, cy, s.id), gate = node(cx, y1 + 1, s.id);
        roads.addEdge(hub, gate, RoadGraph.STREET, 2.5f * 16);
        s.hubNode = hub;
        s.edgeNodes.add(gate);
        attach.get(s.id).add(gate);
        int pop = n.targetPop.get(s.id);
        int[][] at = {{x0 + 6, y0 + 6}, {cx + 6, y0 + 6}, {x0 + 6, cy + 8}, {cx + 6, cy + 8}};
        for (int[] p : at) n.addBuilding(p[0], p[1], Math.min(18, cx - 10 - x0), 10, Region.B_CELLBLOCK, 3, s.id, pop / 4, roof(Region.B_CELLBLOCK));
        siteFacility(s, Region.F_PRISON, cx * 16 + 8, (cy + 1) * 16 + 8, r, s.name);
    }

    private void siteAirfield(Region.Settlement s) {
        boolean military = s.kind == Region.S_AIRBASE;
        int[] r = siteRect(s);
        int x0 = r[0], y0 = r[1], x1 = r[2], y1 = r[3], cx = s.cx, cy = s.cy, hh = cy - y0;
        n.op(s.id, Nation.OP_FRAME, x0, y0, x1, y1, military ? Tile.BASE : Tile.GRASS, Tile.FENCE);
        int ry = cy - hh / 2;
        n.op(s.id, Nation.OP_FILL, x0 + 24, ry - 6, x1 - 24, ry + 6, Tile.RUNWAY, 0);
        n.op(s.id, Nation.OP_FILL, x0 + 30, cy + 4, x1 - 30, cy + 30, Tile.LOT, 0);
        n.op(s.id, Nation.OP_FILL, cx - 4, ry + 7, cx + 4, cy + 4, Tile.LOT, 0);
        if (!military) n.addBuilding(cx - 40, cy + 34, 80, 20, Region.B_TERMINAL, 3, s.id, n.targetPop.get(s.id), roof(Region.B_TERMINAL));
        for (int bx = x0 + 30; bx + 30 <= x1 - 30; bx += 40) {
            if (!military && bx + 30 > cx - 44 && bx < cx + 44) continue;
            n.addBuilding(bx, cy + 34, 30, 20, Region.B_HANGAR, 2, s.id, 0, roof(Region.B_HANGAR));
        }
        n.op(s.id, Nation.OP_FILL, cx - 2, cy + 16, cx + 2, y1 + 1, Tile.ROAD, 0);
        int hub = node(cx, cy + 16, s.id), gate = node(cx, y1 + 1, s.id);
        roads.addEdge(hub, gate, RoadGraph.AVENUE, 2.5f * 16);
        s.hubNode = hub;
        s.edgeNodes.add(gate);
        attach.get(s.id).add(gate);
        siteFacility(s, military ? Region.F_AIRBASE : Region.F_AIRPORT, cx * 16 + 8, (cy + 16) * 16 + 8, r, s.name);
        if (military)
            for (int k = 0; k < 4; k++) {
                int hx = x0 + 40 + k * 20;
                n.op(s.id, Nation.OP_FILL, hx - 3, cy + 6, hx + 3, cy + 12, Tile.PLAZA, 0);
                siteFacility(s, Region.F_HELIPAD, hx * 16, (cy + 9) * 16, null, s.name + " Helipad");
            }
    }

    private void siteNaval(Region.Settlement s) {
        int rad = NAVAL_R, cx = s.cx, cy = s.cy;
        // the sea: the side with the most water
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int bd = 0, bw = -1;
        for (int d = 0; d < 4; d++) {
            int wc = 0;
            for (int k = 16; k <= rad + 400; k += 16) if (Nation.wet(n.coverAt(cx + dirs[d][0] * k, cy + dirs[d][1] * k))) wc++;
            if (wc > bw) {
                bw = wc;
                bd = d;
            }
        }
        int sx = dirs[bd][0], sy = dirs[bd][1];
        n.op(s.id, Nation.OP_LAND, cx - rad, cy - rad, cx + rad, cy + rad, Tile.BASE, 0);
        int shoreX = cx, shoreY = cy;
        for (int d = 0; d < rad + 400; d += 4) {
            int x = cx + sx * d, y = cy + sy * d;
            if (Nation.wet(n.coverAt(x, y))) {
                shoreX = x;
                shoreY = y;
                break;
            }
        }
        for (int p = -1; p <= 1; p++) {
            int ox = -sy * p * 24, oy = sx * p * 24;
            int ax = shoreX + ox - sx * 4, ay = shoreY + oy - sy * 4, bx = shoreX + ox + sx * 80, by = shoreY + oy + sy * 80;
            n.op(s.id, Nation.OP_WATER, Math.min(ax, bx) - (sx == 0 ? 3 : 0), Math.min(ay, by) - (sy == 0 ? 3 : 0),
                    Math.max(ax, bx) + (sx == 0 ? 3 : 0), Math.max(ay, by) + (sy == 0 ? 3 : 0), Tile.PLAZA, 0);
        }
        int lx = shoreX - sx * 50, ly = shoreY - sy * 50;
        n.addBuilding(lx - 26, ly - 8, 24, 16, Region.B_DOCK, 2, s.id, 0, roof(Region.B_DOCK));
        n.addBuilding(lx + 2, ly - 8, 24, 16, Region.B_DOCK, 2, s.id, 0, roof(Region.B_DOCK));
        int hub = node(shoreX - sx * 15, shoreY - sy * 15, s.id), gate = node(cx - sx * (rad + 2), cy - sy * (rad + 2), s.id);
        roads.addEdge(hub, gate, RoadGraph.STREET, 2f * 16);
        n.op(s.id, Nation.OP_LAND, Math.min(cx - sx * (rad + 2), shoreX - sx * 15) - 1, Math.min(cy - sy * (rad + 2), shoreY - sy * 15) - 1,
                Math.max(cx - sx * (rad + 2), shoreX - sx * 15) + 1, Math.max(cy - sy * (rad + 2), shoreY - sy * 15) + 1, Tile.ROAD, 0);
        s.hubNode = hub;
        s.edgeNodes.add(gate);
        attach.get(s.id).add(gate);
        Region.Facility f = siteFacility(s, Region.F_PORT, roads.nx[hub], roads.ny[hub], new int[]{cx - rad, cy - rad, cx + rad, cy + rad}, s.name);
        f.x = roads.nx[hub];
    }

    // ------------------------------------------------------------------ highways and roads

    private float[] gG;
    private int[] gPrev, gStamp, gClosed, gHeap;
    private float[] gKey;
    private int gCur;

    private short ownerOf(int c) {
        if (districtsDone) return n.secSettlement[c];
        float x = secCX(c), y = secCY(c);
        for (Region.Settlement s : n.settlements) {
            float dx = x - s.cx, dy = y - s.cy;
            if (dx * dx + dy * dy < (float) s.radius * s.radius) return (short) s.id;
        }
        return -1;
    }

    private float cellCost(int c, int sa, int sb, int mode) {
        float w = cWater[c] / 16f, d = cDeep[c] / 16f, r = cRock[c] / 16f, f = cForest[c] / 16f;
        float cost;
        if (mode == MODE_RAIL) {
            cost = 1.2f + f * 0.5f + r * 50;
            cost += w > 0.45f ? (d > 0.45f ? 70 : 25) : w * 6;
            if (railCell[c]) cost = Math.min(cost, 0.4f);
        } else {
            cost = 1 + f * 0.6f + r * 30;
            cost += w > 0.45f ? (d > 0.45f ? 60 : 16) : w * 4;
            if (laneMode && roadNode[c] >= 0 && roadOwner[c] == -1) cost += 30; // a lane crosses a highway only if it must
            else if (roadNode[c] >= 0 && roadOwner[c] == -1) cost = Math.min(cost, 0.35f);
        }
        int o = ownerOf(c);
        if (o >= 0 && o != sa && o != sb) {
            int k = n.settlements.get(o).kind;
            cost += k == Region.S_VILLAGE ? 5 : !town(k) ? 400 : k == Region.S_TOWN ? 20 : 30;
        }
        return cost;
    }

    /**
     * A* over sectors from start to goal; with goal < 0, Dijkstra to the nearest sector with a road that isn't sa's.
     * Returns the cells, start first, or null.
     */
    private int[] gridSearch(int start, int goal, int sa, int sb, int mode, int limit) {
        int ns = SW * SW;
        if (gG == null) {
            gG = new float[ns];
            gPrev = new int[ns];
            gStamp = new int[ns];
            gClosed = new int[ns];
            gHeap = new int[1024];
            gKey = new float[1024];
        }
        gCur++;
        int hn = 0;
        gG[start] = 0;
        gPrev[start] = -1;
        gStamp[start] = gCur;
        gHeap[++hn] = start;
        gKey[hn] = 0;
        int ex = goal >= 0 ? goal % SW : 0, ey = goal >= 0 ? goal / SW : 0;
        float hw = mode == MODE_RAIL ? 1.1f : 0.9f;
        int own = mass[start];
        if (goal >= 0 && own != mass[goal]) return null; // across open sea
        int found = -1, expanded = 0;
        while (hn > 0) {
            int c = gHeap[1];
            gHeap[1] = gHeap[hn];
            gKey[1] = gKey[hn];
            hn--;
            for (int i = 1; ; ) {
                int l = i * 2, rr = l + 1, m = i;
                if (l <= hn && gKey[l] < gKey[m]) m = l;
                if (rr <= hn && gKey[rr] < gKey[m]) m = rr;
                if (m == i) break;
                int t = gHeap[i]; gHeap[i] = gHeap[m]; gHeap[m] = t;
                float tk = gKey[i]; gKey[i] = gKey[m]; gKey[m] = tk;
                i = m;
            }
            if (gClosed[c] == gCur) continue;
            gClosed[c] = gCur;
            if (goal >= 0 ? c == goal : (roadNode[c] >= 0 && roadOwner[c] != sa && !(laneMode && roadOwner[c] == -1) && n.secSettlement[c] != sa && (roadOwner[c] < 0 || linked[roadOwner[c]]))) {
                found = c;
                break;
            }
            if (++expanded > limit) break;
            int cx = c % SW, cy = c / SW;
            for (int d = 0; d < 8; d++) {
                int nx = cx + DX[d], ny = cy + DY[d];
                if (nx < 0 || ny < 0 || nx >= SW || ny >= SW) continue;
                int ni = ny * SW + nx;
                if (gClosed[ni] == gCur || mass[ni] != own) continue;
                float ng = gG[c] + cellCost(ni, sa, sb, mode) * (d >= 4 ? 1.414f : 1f);
                if (gStamp[ni] != gCur || ng < gG[ni]) {
                    gStamp[ni] = gCur;
                    gG[ni] = ng;
                    gPrev[ni] = c;
                    float key = ng;
                    if (goal >= 0) {
                        float hx = nx - ex, hy = ny - ey;
                        key += (float) Math.sqrt(hx * hx + hy * hy) * hw;
                    }
                    if (hn + 2 >= gHeap.length) {
                        gHeap = Arrays.copyOf(gHeap, gHeap.length * 2);
                        gKey = Arrays.copyOf(gKey, gKey.length * 2);
                    }
                    gHeap[++hn] = ni;
                    gKey[hn] = key;
                    for (int i = hn; i > 1 && gKey[i >> 1] > gKey[i]; i >>= 1) {
                        int t = gHeap[i]; gHeap[i] = gHeap[i >> 1]; gHeap[i >> 1] = t;
                        float tk = gKey[i]; gKey[i] = gKey[i >> 1]; gKey[i >> 1] = tk;
                    }
                }
            }
        }
        if (found < 0) return null;
        int len = 0;
        for (int c = found; c >= 0; c = gPrev[c]) len++;
        int[] out = new int[len];
        for (int c = found, i = len - 1; c >= 0; c = gPrev[c]) out[i--] = c;
        return out;
    }

    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1}, DY = {0, 0, 1, -1, 1, -1, 1, -1};

    /** Smooths a polyline (Chaikin), keeping its ends. */
    private static List<float[]> smooth(List<float[]> pts, int times) {
        for (int it = 0; it < times; it++) {
            List<float[]> q = new ArrayList<float[]>();
            q.add(pts.get(0));
            for (int i = 0; i < pts.size() - 1; i++) {
                float[] p0 = pts.get(i), p1 = pts.get(i + 1);
                q.add(new float[]{p0[0] * 0.75f + p1[0] * 0.25f, p0[1] * 0.75f + p1[1] * 0.25f});
                q.add(new float[]{p0[0] * 0.25f + p1[0] * 0.75f, p0[1] * 0.25f + p1[1] * 0.75f});
            }
            q.add(pts.get(pts.size() - 1));
            pts = q;
        }
        return pts;
    }

    private List<float[]> cellPoints(int[] cells, int from, int to) {
        List<float[]> pts = new ArrayList<float[]>();
        for (int i = from; i <= to; i++) pts.add(new float[]{secCX(cells[i]), secCY(cells[i])});
        return pts;
    }

    /**
     * Lays a road along pts (tiles) from junction a to junction b: junctions about every 'spacing' tiles, bridges
     * where it crosses water. Returns the junctions laid, a first and b last.
     */
    private List<Integer> layRoad(RoadGraph g, List<float[]> pts, int a, int b, byte kind, float half, float spacing,
                                  RoadGraph.LongIntMap share, short owner) {
        pts.set(0, new float[]{g.nx[a] / 16, g.ny[a] / 16});
        pts.set(pts.size() - 1, new float[]{g.nx[b] / 16, g.ny[b] / 16});
        // the sectors' steps rounded off into gentle bends (four passes: a turn of the search's grid becomes an arc
        // some sectors long, never a point where two straight runs meet)
        pts = smooth(pts, 4);
        List<Integer> laid = new ArrayList<Integer>();
        laid.add(a);
        int prev = a;
        float acc = 0;
        int from = 0; // the point the last junction stands on
        for (int i = 1; i < pts.size(); i++) {
            float[] p0 = pts.get(i - 1), p1 = pts.get(i);
            float dx = p1[0] - p0[0], dy = p1[1] - p0[1];
            acc += (float) Math.sqrt(dx * dx + dy * dy);
            boolean last = i == pts.size() - 1;
            // a junction every 'spacing' along straight runs, and on a bend as soon as the straight edge from the
            // last junction would stray from the curve (by a fifth of a tile): so bends are many short edges
            if (!last && acc < spacing && (i + 1 >= pts.size() || !strays(pts, from, i + 1))) continue;
            from = i;
            int node = last ? b : shared(g, share, p1[0], p1[1], owner);
            if (node != prev) {
                int e = g.addEdge(prev, node, kind, half);
                if (e >= 0) g.ebridge[e] = crossesWater(g, prev, node);
                if (g == roads) mark(prev, node, owner);
                laid.add(node);
            }
            prev = node;
            acc = 0;
        }
        return laid;
    }

    /** Whether a straight edge from point i to point j would pass more than a fifth of a tile from the points between. */
    private static boolean strays(List<float[]> pts, int i, int j) {
        float[] a = pts.get(i), b = pts.get(j);
        float dx = b[0] - a[0], dy = b[1] - a[1], l2 = dx * dx + dy * dy;
        if (l2 < 1e-4f) return false;
        for (int k = i + 1; k < j; k++) {
            float[] p = pts.get(k);
            float c = (p[0] - a[0]) * dy - (p[1] - a[1]) * dx;
            if (c * c > 0.04f * l2) return true;
        }
        return false;
    }

    /** A junction at (tx, ty), or one already within 40 tiles (so roads that meet share it). */
    private int shared(RoadGraph g, RoadGraph.LongIntMap share, float tx, float ty, short owner) {
        int cx = (int) (tx / 64), cy = (int) (ty / 64);
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                int id = share.get(((long) (cx + dx) << 32) | ((cy + dy) & 0xFFFFFFFFL));
                if (id >= 0) {
                    float ddx = g.nx[id] / 16 - tx, ddy = g.ny[id] / 16 - ty;
                    if (ddx * ddx + ddy * ddy < 40 * 40) return id;
                }
            }
        int id = g.addNode(tx * 16, ty * 16, -1);
        long k = ((long) cx << 32) | (cy & 0xFFFFFFFFL);
        if (share.get(k) < 0) share.put(k, id);
        return id;
    }

    private boolean crossesWater(RoadGraph g, int a, int b) {
        float ax = g.nx[a] / 16, ay = g.ny[a] / 16, bx = g.nx[b] / 16, by = g.ny[b] / 16;
        float len = (float) Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay));
        int steps = Math.max(2, (int) (len / 8));
        for (int i = 0; i <= steps; i++)
            if (Nation.wet(n.coverAt((int) (ax + (bx - ax) * i / steps), (int) (ay + (by - ay) * i / steps)))) return true;
        return false;
    }

    /** Records the sectors a new road edge runs through, so later roads can join it. */
    private void mark(int a, int b, short owner) {
        float ax = roads.nx[a] / 16, ay = roads.ny[a] / 16, bx = roads.nx[b] / 16, by = roads.ny[b] / 16;
        float len = (float) Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay));
        int steps = Math.max(1, (int) (len / 32));
        for (int i = 0; i <= steps; i++) {
            int c = secAt(ax + (bx - ax) * i / steps, ay + (by - ay) * i / steps);
            if (roadNode[c] < 0) {
                roadNode[c] = i * 2 <= steps ? a : b;
                roadOwner[c] = owner;
            }
        }
    }

    /**
     * Where a highway meets town s: the avenue junction on the edge of its edge sector 'in' (the last of the town on
     * the highway's way out), on the side facing 'out', or -1.
     */
    private int gate(Region.Settlement s, int in, int out) {
        if (in < 0 || !n.built(in) || n.secSettlement[in] != s.id) return -1;
        return nearestCorner(in, secCX(out), secCY(out));
    }

    private boolean[] ramped; // places a highway has a ramp into
    private boolean[] linked; // places already joined to the capital's roads

    private void interstateRoads() {
        ramped = new boolean[n.settlements.size()];
        linked = new boolean[n.settlements.size()];
        linked[0] = true;
        hwNodeAt = new RoadGraph.LongIntMap(4096);
        for (int[] rec : interstates) {
            int len = rec.length - 2, sa = rec[len], sb = rec[len + 1];
            Region.Settlement a = n.settlements.get(sa), b = n.settlements.get(sb);
            if (a.hubNode < 0 || b.hubNode < 0) continue;
            // the highway stops at each city's edge (a junction on its avenues there), never cutting across its streets
            int i0 = 0, i1 = len - 1;
            while (i0 < i1 && n.built(rec[i0]) && n.secSettlement[rec[i0]] == sa) i0++;
            while (i1 > i0 && n.built(rec[i1]) && n.secSettlement[rec[i1]] == sb) i1--;
            int ga = gate(a, rec[Math.max(0, i0 - 1)], rec[i0]), gb = gate(b, rec[Math.min(len - 1, i1 + 1)], rec[i1]);
            if (ga < 0) {
                ga = a.hubNode;
                i0 = 0;
            }
            if (gb < 0) {
                gb = b.hubNode;
                i1 = len - 1;
            }
            List<float[]> hp = cellPoints(rec, i0, i1);
            if (hp.size() < 2) hp.add(0, new float[]{secCX(rec[i0]), secCY(rec[i0])});
            List<Integer> laid = layRoad(roads, hp, ga, gb, RoadGraph.HIGHWAY, 3.5f * 16, 128, hwNodeAt, (short) -1);
            linked[sa] = linked[sb] = true;
            interchanges(laid);
        }
    }

    /** Ramps from a highway to the avenues of every place it runs through, about every 2 km. */
    private void interchanges(List<Integer> laid) {
        int run = -1, k = 0, lastRamp = -1;
        for (int i = 1; i < laid.size() - 1; i++) {
            int id = laid.get(i), c = secAt(roads.nx[id] / 16, roads.ny[id] / 16);
            int set = n.built(c) ? n.secSettlement[c] : -1;
            if (set != run) {
                run = set;
                k = 0;
            }
            if (set < 0) continue;
            boolean nextOut = i + 1 >= laid.size() - 1 || ownerBuilt(laid.get(i + 1)) != set;
            if (k % 4 == 0 || (nextOut && i - lastRamp > 2)) {
                int to = nearestCorner(c, roads.nx[id] / 16, roads.ny[id] / 16);
                if (to >= 0) {
                    roads.addEdge(id, to, RoadGraph.AVENUE, 2.5f * 16);
                    attach.get(set).add(to);
                    ramped[set] = true;
                    linked[set] = true;
                    lastRamp = i;
                }
            }
            k++;
        }
    }

    private int ownerBuilt(int node) {
        int c = secAt(roads.nx[node] / 16, roads.ny[node] / 16);
        return n.built(c) ? n.secSettlement[c] : -1;
    }

    /** Every town, site and village joins the nearest road that isn't its own. */
    private void connectors() {
        List<Region.Settlement> order = new ArrayList<Region.Settlement>();
        for (int kind : new int[]{Region.S_TOWN, -1, Region.S_VILLAGE})
            for (Region.Settlement s : n.settlements)
                if (kind == -1 ? !town(s.kind) : s.kind == kind) order.add(s);
        for (Region.Settlement s : order) {
            if (s.hubNode < 0) continue;
            if (s.kind == Region.S_TOWN && ramped[s.id]) continue; // a highway runs through it
            boolean siteKind = !town(s.kind);
            int from = siteKind ? s.edgeNodes.get(0) : s.hubNode;
            int start = secAt(roads.nx[from] / 16, roads.ny[from] / 16);
            int[] path = gridSearch(start, -1, s.id, -1, MODE_ROAD, 60000);
            if (path == null || seaRun(path) > SEA_BRIDGE) continue; // an island: joined later, by ferry
            int i0 = 0;
            if (!siteKind) {
                while (i0 < path.length - 1 && n.secSettlement[path[i0]] == s.id) i0++;
                i0 = Math.max(0, i0 - 1);
                int c = path[i0];
                int corner = n.secSettlement[c] == s.id ? nearestCorner(c, secCX(path[Math.min(path.length - 1, i0 + 1)]), secCY(path[Math.min(path.length - 1, i0 + 1)])) : -1;
                if (corner >= 0) from = corner;
            }
            int t = path[path.length - 1];
            int to = roadNode[t];
            if (n.built(t)) {
                float px = path.length > 1 ? secCX(path[path.length - 2]) : secCX(t), py = path.length > 1 ? secCY(path[path.length - 2]) : secCY(t);
                int corner = nearestCorner(t, px, py);
                if (corner >= 0) to = corner;
                attach.get(n.secSettlement[t]).add(to);
            }
            if (to < 0 || to == from) continue;
            List<float[]> pts = cellPoints(path, i0, path.length - 1);
            if (pts.size() < 2) pts.add(new float[]{secCX(t), secCY(t)});
            float half = s.kind == Region.S_VILLAGE ? 1.5f * 16 : 2.5f * 16;
            layRoad(roads, pts, from, to, RoadGraph.AVENUE, half, 96, hwNodeAt, (short) -2);
            attach.get(s.id).add(from);
            linked[s.id] = true;
        }
    }

    /** Highways out of the country, where help from abroad comes in. */
    private void exits() {
        int[] sides = {0, 1, 2, 3};
        for (int i = 3; i > 0; i--) {
            int j = rng.nextInt(i + 1), t = sides[i];
            sides[i] = sides[j];
            sides[j] = t;
        }
        Region.Settlement cap = n.capital();
        int made = 0;
        for (int si = 0; si < 4 && made < 4; si++) {
            int side = sides[si];
            int bx = -1, by = -1;
            float bd = Float.MAX_VALUE;
            for (int k = 256; k < W - 256; k += 64) {
                int x = side == 0 ? 24 : side == 1 ? W - 25 : k, y = side == 2 ? 24 : side == 3 ? W - 25 : k;
                int cv = n.coverAt(x, y);
                if (Nation.wet(cv) || cv == Nation.C_ROCK || n.secSettlement[secAt(x, y)] >= 0) continue;
                float dx = x - cap.cx, dy = y - cap.cy, d = dx * dx + dy * dy + rng.nextFloat() * 4e6f;
                if (d < bd) {
                    bd = d;
                    bx = x;
                    by = y;
                }
            }
            if (bx < 0) continue;
            Region.Settlement from = null;
            float fd = Float.MAX_VALUE;
            for (Region.Settlement s : n.settlements) {
                if (s.kind != Region.S_CITY && s.kind != Region.S_TOWN || s.hubNode < 0) continue;
                float dx = bx - s.cx, dy = by - s.cy, d = dx * dx + dy * dy;
                if (d < fd) {
                    fd = d;
                    from = s;
                }
            }
            if (from == null) continue;
            int[] path = gridSearch(secAt(bx, by), secAt(from.cx, from.cy), -1, from.id, MODE_ROAD, 400000);
            if (path == null || seaRun(path) > SEA_BRIDGE) continue;
            int entry = roads.addNode(bx * 16 + 8, by * 16 + 8, -1);
            int j1 = path.length - 1;
            while (j1 > 0 && n.built(path[j1]) && n.secSettlement[path[j1]] == from.id) j1--;
            int gx = gate(from, path[Math.min(path.length - 1, j1 + 1)], path[j1]);
            if (gx < 0) {
                gx = from.hubNode;
                j1 = path.length - 1;
            }
            List<float[]> ep = cellPoints(path, 0, j1);
            if (ep.size() < 2) ep.add(new float[]{secCX(path[j1]), secCY(path[j1])});
            List<Integer> laid = layRoad(roads, ep, entry, gx, RoadGraph.HIGHWAY, 3.5f * 16, 128, hwNodeAt, (short) -1);
            interchanges(laid);
            n.entryNodes.add(entry);
            made++;
        }
    }

    /** Sectors of open water (most of a sector wet) a road may bridge in a row: 2 km. Beyond, a ferry crosses. */
    private static final int SEA_BRIDGE = 8;

    /** The longest run of mostly-wet sectors along a path. */
    private int seaRun(int[] path) {
        int run = 0, best = 0;
        for (int c : path) {
            run = cWater[c] >= 12 ? run + 1 : 0;
            best = Math.max(best, run);
        }
        return best;
    }

    /** Tiles of water along the straight line from a to b (sampled every 8 tiles). */
    private float wetAlong(float ax, float ay, float bx, float by) {
        float len = (float) Math.hypot(bx - ax, by - ay), wet = 0;
        int steps = Math.max(1, (int) (len / 8));
        for (int i = 0; i < steps; i++) {
            float t = (i + 0.5f) / steps;
            if (Nation.wet(n.coverAt((int) (ax + (bx - ax) * t), (int) (ay + (by - ay) * t)))) wet += len / steps;
        }
        return wet;
    }

    /**
     * A ferry from junction a (an island's) to junction b: terminals on the two shores where the straight crossing
     * leaves and reaches land, each joined to its junction by road. Returns false if there is no clear crossing.
     */
    private boolean ferry(int a, int b) {
        float ax = roads.nx[a] / 16, ay = roads.ny[a] / 16, bx = roads.nx[b] / 16, by = roads.ny[b] / 16;
        float len = (float) Math.hypot(bx - ax, by - ay);
        int steps = Math.max(2, (int) (len / 6));
        int firstWet = -1, lastWet = -1;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            if (Nation.wet(n.coverAt((int) (ax + (bx - ax) * t), (int) (ay + (by - ay) * t)))) {
                if (firstWet < 0) firstWet = i;
                lastWet = i;
            }
        }
        if (firstWet < 0) return false;
        // (a junction at the water's very edge: the pier starts from it)
        float ta = Math.max(0, firstWet - 1) / (float) steps, tb = Math.min(steps, lastWet + 1) / (float) steps;
        int sa = roads.nset[a], sb = roads.nset[b];
        int pa = roads.addNode((ax + (bx - ax) * ta) * 16 + 8, (ay + (by - ay) * ta) * 16 + 8, sa);
        int pb = roads.addNode((ax + (bx - ax) * tb) * 16 + 8, (ay + (by - ay) * tb) * 16 + 8, sb);
        for (int[] end : new int[][]{{a, pa}, {b, pb}}) {
            List<float[]> pts = new ArrayList<float[]>();
            pts.add(new float[]{roads.nx[end[0]] / 16, roads.ny[end[0]] / 16});
            pts.add(new float[]{roads.nx[end[1]] / 16, roads.ny[end[1]] / 16});
            layRoad(roads, pts, end[0], end[1], RoadGraph.AVENUE, 1.5f * 16, 48, hwNodeAt, (short) -2);
        }
        n.ferries.add(new int[]{pa, pb, sa, sb});
        return true;
    }

    /** Joins every piece of road cut off from the capital (an island of streets across a river) to the nearest piece that isn't. */
    private void joinIslands() {
        int nn = roads.nodeCount;
        int[] parent = new int[nn];
        for (int i = 0; i < nn; i++) parent[i] = i;
        for (int e = 0; e < roads.edgeCount; e++) union(parent, roads.ea[e], roads.eb[e]);
        // every junction that may take a link (not inside a block, not on the water), in a coarse grid
        int cell = 256, gw = W / cell + 1;
        boolean[] ok = new boolean[nn], dry = new boolean[nn];
        int[] cnt = new int[gw * gw + 1];
        for (int i = 0; i < nn; i++) {
            dry[i] = !Nation.wet(n.coverAt((int) (roads.nx[i] / 16), (int) (roads.ny[i] / 16)));
            ok[i] = dry[i] && !inBlock(i);
            if (ok[i]) cnt[gcell(i, cell, gw)]++;
        }
        int[] cellComp = new int[gw * gw];
        int[] start = new int[gw * gw + 1];
        for (int i = 0; i < gw * gw; i++) start[i + 1] = start[i] + cnt[i];
        int[] list = new int[start[gw * gw]];
        int[] fill = Arrays.copyOf(start, gw * gw);
        for (int i = 0; i < nn; i++) if (ok[i]) list[fill[gcell(i, cell, gw)]++] = i;
        // first the pieces join their neighbours over land (or a river), nearest first, round by round; then what
        // is left across open water joins the capital's network by ferry
        int[] bestFrom = new int[nn], bestTo = new int[nn];
        float[] bestD = new float[nn];
        for (int round = 0; round < 8; round++) {
            boolean last = round == 7;
            int main = find(parent, n.capital().hubNode);
            Arrays.fill(bestD, Float.MAX_VALUE);
            Arrays.fill(bestFrom, -1);
            // each cell's one piece (-1 none, -2 more than one), so a search skips cells of its own piece at once
            for (int b = 0; b < gw * gw; b++) {
                int c = -1;
                for (int k = start[b]; k < start[b + 1] && c != -2; k++) {
                    int rm = find(parent, list[k]);
                    c = c == -1 || c == rm ? rm : -2;
                }
                cellComp[b] = c;
            }
            RoadGraph.LongIntMap tried = new RoadGraph.LongIntMap(4096);
            for (int i = 0; i < nn; i++) {
                int r = find(parent, i);
                if (r == main || !dry[i]) continue;
                float x = roads.nx[i] / 16, y = roads.ny[i] / 16;
                int gx = (int) (x / cell), gy = (int) (y / cell);
                // one search for each piece in each cell (its junctions there would find much the same)
                long key = ((long) r << 32) | (gy * gw + gx);
                if (tried.get(key) >= 0) continue;
                tried.put(key, 1);
                int stopAt = Integer.MAX_VALUE;
                for (int ring = 0; ring <= gw && ring <= stopAt; ring++) {
                    if (ring >= 2 && (ring - 1f) * cell * (ring - 1f) * cell > bestD[r]) break;
                    boolean any = false;
                    for (int by = gy - ring; by <= gy + ring; by++)
                        for (int bx = gx - ring; bx <= gx + ring; bx++) {
                            if (Math.max(Math.abs(bx - gx), Math.abs(by - gy)) != ring || bx < 0 || by < 0 || bx >= gw || by >= gw) continue;
                            int b = by * gw + bx, cc = cellComp[b];
                            if (cc == -1 || cc == r || last && cc != -2 && cc != main) continue;
                            for (int k = start[b]; k < start[b + 1]; k++) {
                                int m = list[k], rm = find(parent, m);
                                if (rm == r || last && rm != main) continue;
                                any = true;
                                float ddx = roads.nx[m] / 16 - x, ddy = roads.ny[m] / 16 - y, d = ddx * ddx + ddy * ddy;
                                if (d < bestD[r]) {
                                    bestD[r] = d;
                                    bestFrom[r] = i;
                                    bestTo[r] = m;
                                }
                            }
                        }
                    if (any && stopAt == Integer.MAX_VALUE) stopAt = ring + 1;
                }
            }
            boolean joined = false;
            for (int r = 0; r < nn; r++) {
                if (bestFrom[r] < 0) continue;
                int a = bestFrom[r], b = bestTo[r];
                if (find(parent, a) == find(parent, b)) continue;
                boolean sea = wetAlong(roads.nx[a] / 16, roads.ny[a] / 16, roads.nx[b] / 16, roads.ny[b] / 16) > SEA_BRIDGE * Nation.SECT;
                if (sea && !last) continue; // only once nothing nearer is left
                if (sea) {
                    if (!ferry(a, b)) {
                        // no clear crossing for a ferry (a lake's shore too tangled): a long bridge, then
                        int e = roads.addEdge(a, b, RoadGraph.AVENUE, 2.5f * 16);
                        if (e >= 0) roads.ebridge[e] = true;
                    }
                    union(parent, a, b);
                    // (the ferry joins them for the purpose of joining, not by road)
                    joined = true;
                    continue;
                }
                int e = roads.addEdge(a, b, RoadGraph.AVENUE, 2.5f * 16);
                if (e >= 0) roads.ebridge[e] = crossesWater(roads, a, b);
                union(parent, a, b);
                joined = true;
            }
            if (!joined && !last) round = 6; // straight to the ferries
        }
    }

    /** A lattice junction off the avenues (only minor streets meet there). */
    private boolean inBlock(int node) {
        int L = latOf(node);
        if (L < 0) return false;
        int X = L >>> 16, Y = L & 0xFFFF;
        return X % Nation.AVENUE != 0 && Y % Nation.AVENUE != 0 && n.organic[secAt(X, Y)] == Nation.O_GRID;
    }

    private int gcell(int node, int cell, int gw) {
        return (int) (roads.ny[node] / 16 / cell) * gw + (int) (roads.nx[node] / 16 / cell);
    }

    private static int find(int[] p, int a) {
        while (p[a] != a) {
            p[a] = p[p[a]];
            a = p[a];
        }
        return a;
    }

    private static void union(int[] p, int a, int b) {
        a = find(p, a);
        b = find(p, b);
        if (a != b) p[Math.max(a, b)] = Math.min(a, b);
    }

    // ------------------------------------------------------------------ railways

    private boolean laneMode; // gridSearch for a country lane: around highways, not onto them

    /**
     * Country lanes: from a point in each block of 4 x 4 sectors (about a kilometre) of open country with no road in
     * reach, a narrow street to the nearest road that isn't a highway (an earlier lane, a road between places, a
     * town's streets), along the cheapest way over the sectors (round woods, water and towns), its bends jittered and
     * smoothed so it curves gently. Lanes are minor streets (level 2 only), so long routes don't search them.
     */
    private void lanes() {
        RoadGraph.LongIntMap laneAt = new RoadGraph.LongIntMap(1 << 14);
        long ls = seed ^ 0x1A4EL;
        laneMode = true;
        // each lane's dead end (where it began) and its first edge
        java.util.HashMap<Integer, Integer> headEdge = new java.util.HashMap<Integer, Integer>();
        for (int by = 0; by + 4 <= SW; by += 4)
            for (int bx = 0; bx + 4 <= SW; bx += 4) {
                long h = Rng.hash(ls, bx, by);
                int s = (by + 1 + (int) ((h >>> 8) & 1)) * SW + bx + 1 + (int) ((h >>> 9) & 1);
                if (n.built(s) || n.secSettlement[s] >= 0 || roadNode[s] >= 0) continue;
                if (cWater[s] > 2 || cRock[s] > 4 || cForest[s] > 10) continue;
                // no road already within a sector
                boolean near = false;
                for (int dy = -1; dy <= 1 && !near; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int q = s + dy * SW + dx;
                        if (q >= 0 && q < SW * SW && roadNode[q] >= 0) {
                            near = true;
                            break;
                        }
                    }
                if (near) continue;
                int[] path = gridSearch(s, -1, -5, -5, MODE_ROAD, 300);
                if (path == null || path.length < 2) continue;
                boolean wet = false;
                for (int c : path) if (cWater[c] > 6 || cDeep[c] > 0) wet = true;
                if (wet) continue;
                int t = path[path.length - 1];
                int to = roadNode[t];
                if (to < 0) continue;
                List<float[]> pts = new ArrayList<float[]>();
                for (int i = 0; i < path.length; i++) {
                    float jx = 0, jy = 0;
                    if (i > 0 && i < path.length - 1) {
                        long q = Rng.hash(ls, path[i], 0x2B);
                        jx = ((q & 0xFF) / 255f - 0.5f) * 30;
                        jy = (((q >>> 8) & 0xFF) / 255f - 0.5f) * 30;
                    }
                    pts.add(new float[]{secCX(path[i]) + jx, secCY(path[i]) + jy});
                }
                long q = Rng.hash(ls, s, 0x2C);
                int from = roads.addNode((secCX(s) + ((q & 0xFF) / 255f - 0.5f) * 30) * 16, (secCY(s) + (((q >>> 8) & 0xFF) / 255f - 0.5f) * 30) * 16, -1);
                // a lane that reaches another's dead end carries on into it as one lane: that lane's end moves a
                // little way along its first edge and the new one comes in through where it was, bending smoothly
                // (never two lanes meeting in a sharp V)
                Integer head = headEdge.remove(to);
                int end = to;
                if (head != null) {
                    int nx2 = roads.other(head, to);
                    float[] p = pts.get(Math.max(0, pts.size() - 2));
                    float tx = roads.nx[to] / 16, ty = roads.ny[to] / 16, ex = roads.nx[nx2] / 16, ey = roads.ny[nx2] / 16;
                    float v1x = tx - p[0], v1y = ty - p[1], v2x = ex - tx, v2y = ey - ty;
                    float dot = v1x * v2x + v1y * v2y, l1 = (float) Math.sqrt(v1x * v1x + v1y * v1y), l2 = (float) Math.sqrt(v2x * v2x + v2y * v2y);
                    if (dot > 0.1f * l1 * l2) {
                        float mx = tx + v2x * 0.45f, my = ty + v2y * 0.45f;
                        // (the sector it was found in stands for where that lane began: no doubling back through both)
                        pts.set(pts.size() - 1, new float[]{tx, ty});
                        pts.add(new float[]{mx, my});
                        roads.nx[to] = mx * 16;
                        roads.ny[to] = my * 16;
                        roads.elen[head] *= 0.55f;
                    } else end = nx2; // it comes in from the side or from ahead: it meets that lane past its start, as a T
                }
                List<Integer> laid = layRoad(roads, pts, from, end, RoadGraph.STREET, LANE_HALF, 80, laneAt, (short) -3);
                if (head != null && end != to) headEdge.put(to, head); // (that lane's dead end is still one)
                if (laid.size() >= 2 && laid.get(0) == from) headEdge.put(from, roads.addEdge(from, laid.get(1), RoadGraph.STREET, LANE_HALF));
            }
        laneMode = false;
    }

    /** A country lane's half width (px): narrower than a town's streets. */
    static final float LANE_HALF = 20;

    private void railways() {
        railNodeAt = new RoadGraph.LongIntMap(1024);
        List<Region.Facility> stations = new ArrayList<Region.Facility>();
        for (Region.Facility f : n.facilities) if (f.kind == Region.F_STATION) stations.add(f);
        if (stations.size() < 2) return;
        for (Region.Facility f : stations) yard(f);
        int k = stations.size();
        boolean[] in = new boolean[k];
        int first = 0;
        for (int i = 0; i < k; i++) if (n.settlements.get(stations.get(i).settlement).capital) first = i;
        in[first] = true;
        List<int[]> pairs = new ArrayList<int[]>();
        for (int added = 1; added < k; added++) {
            int ba = -1, bb = -1;
            float bd = Float.MAX_VALUE;
            for (int a = 0; a < k; a++) {
                if (!in[a]) continue;
                for (int b = 0; b < k; b++) {
                    if (in[b]) continue;
                    float dx = stations.get(a).x - stations.get(b).x, dy = stations.get(a).y - stations.get(b).y, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        ba = a;
                        bb = b;
                    }
                }
            }
            if (bb < 0) break;
            in[bb] = true;
            pairs.add(new int[]{ba, bb});
        }
        for (int i = 0; i < k; i++) {
            if (i == first || n.settlements.get(stations.get(i).settlement).kind != Region.S_CITY) continue;
            boolean have = false;
            for (int[] p : pairs) if ((p[0] == first && p[1] == i) || (p[1] == first && p[0] == i)) have = true;
            if (!have) pairs.add(new int[]{first, i});
        }
        for (int[] p : pairs) railRoute(stations.get(p[0]), stations.get(p[1]));
        // a city's station is a through station: a line leaves each end of its yard (to the nearest station that way)
        for (int i = 0; i < k; i++) {
            Region.Facility f = stations.get(i);
            if (n.settlements.get(f.settlement).kind != Region.S_CITY || throats.get(f) == null) continue;
            int[] th = throats.get(f);
            for (int side = 0; side < 2; side++) {
                if (railOut(th[side], f.settlement)) continue;
                // the nearest station that way
                Region.Facility to = null;
                float bd = Float.MAX_VALUE;
                for (int j = 0; j < k; j++) {
                    Region.Facility g = stations.get(j);
                    // (that way: roughly ahead of the throat, not round behind the city)
                    float dx = g.x - f.x, dy = g.y - f.y, d = dx * dx + dy * dy;
                    if (j == i || (side == 0 ? -dx : dx) < Math.abs(dy) * 0.5f) continue;
                    if (d < bd) {
                        bd = d;
                        to = g;
                    }
                }
                if (to == null || bd > (W * 16 * 0.25f) * (W * 16 * 0.25f)) {
                    // else a junction with the nearest line that way
                    RoadGraph rl = n.rails;
                    bd = (W * 16 * 0.25f) * (W * 16 * 0.25f);
                    for (int q = 0; q < rl.nodeCount; q++) {
                        if (rl.nset[q] == f.settlement) continue;
                        float dx = rl.nx[q] - f.x, dy = rl.ny[q] - f.y, d = dx * dx + dy * dy;
                        if ((side == 0 ? -dx : dx) < Math.abs(dy) * 0.5f || d >= bd || d < 200 * 200 * 16f) continue;
                        bd = d;
                        to = new Region.Facility();
                        to.settlement = -1;
                        to.x = rl.nx[q];
                        to.y = rl.ny[q];
                        to.railNode = q;
                    }
                }
                if (to != null && bd < (W * 16 * 0.4f) * (W * 16 * 0.4f)) railRoute(f, to, th[side]);
            }
        }
        // international lines from the capital and one other city to the border
        int lines = 0;
        for (int i = 0; i < k && lines < 2; i++) {
            Region.Facility st = stations.get(i == 0 ? first : i);
            if (i > 0 && (i == first || n.settlements.get(st.settlement).kind != Region.S_CITY)) continue;
            float[] edge = landEdge(st.x / 16, st.y / 16, lines);
            if (edge == null) continue;
            Region.Facility border = new Region.Facility();
            border.settlement = -1;
            border.x = edge[0] * 16 + 8;
            border.y = edge[1] * 16 + 8;
            border.railNode = n.rails.addNode(border.x, border.y, -1);
            int before = n.rails.edgeCount;
            railRoute(st, border);
            if (n.rails.edgeCount > before) {
                n.railEntries.add(border.railNode);
                lines++;
            }
        }
    }

    private float[] landEdge(float x, float y, int skip) {
        float[] best = null;
        float bd = Float.MAX_VALUE;
        for (int side = 0; side < 4; side++)
            for (int k = 256; k < W - 256; k += 64) {
                int ex = side == 0 ? 24 : side == 1 ? W - 25 : k, ey = side == 2 ? 24 : side == 3 ? W - 25 : k;
                int cv = n.coverAt(ex, ey);
                if (Nation.wet(cv) || cv == Nation.C_ROCK || n.secSettlement[secAt(ex, ey)] >= 0) continue;
                float dx = ex - x, dy = ey - y, d = dx * dx + dy * dy;
                if (skip > 0 && !n.railEntries.isEmpty()) {
                    int prev = n.railEntries.get(0);
                    float px = n.rails.nx[prev] / 16 - ex, py = n.rails.ny[prev] / 16 - ey;
                    if (px * px + py * py < W * (float) W / 9f) continue;
                }
                if (d < bd) {
                    bd = d;
                    best = new float[]{ex, ey};
                }
            }
        return best;
    }

    /** True if a line leaves throat node t for the world outside settlement set's yard. */
    private boolean railOut(int t, int set) {
        RoadGraph r = n.rails;
        for (int e = 0; e < r.edgeCount; e++)
            if ((r.ea[e] == t || r.eb[e] == t) && r.nset[r.other(e, t)] != set) return true;
        return false;
    }

    private void railRoute(Region.Facility fa, Region.Facility fb) {
        railRoute(fa, fb, -1);
    }

    private void railRoute(Region.Facility fa, Region.Facility fb, int fromThroat) {
        int sa = fa.settlement, sb = fb.settlement;
        int[] path = gridSearch(secAt(fa.x / 16, fa.y / 16), secAt(fb.x / 16, fb.y / 16), sa, sb, MODE_RAIL, 400000);
        if (path == null || fromThroat >= 0 && seaRun(path) > SEA_BRIDGE) return;
        for (int c : path) railCell[c] = true;
        int a = fromThroat >= 0 ? fromThroat : throat(fa, fb), b = throat(fb, fa);
        if (a == b) return;
        // through a town to its station, the line keeps to the grid: out of the yard along its blocks, then turning
        // square across the streets to the town's edge (it never runs across the grid at a slant)
        int i0 = 0, i1 = path.length - 1;
        if (throats.get(fa) != null) while (i0 < i1 && n.built(path[i0]) && n.secSettlement[path[i0]] == sa) i0++;
        if (throats.get(fb) != null) while (i1 > i0 && n.built(path[i1]) && n.secSettlement[path[i1]] == sb) i1--;
        int ea = i0 > 0 ? gridLeg(fa, a, path[i0]) : a, eb = i1 < path.length - 1 ? gridLeg(fb, b, path[i1]) : b;
        if (ea == eb) return;
        List<float[]> pts = cellPoints(path, i0, i1);
        if (pts.size() < 2) pts.add(new float[]{secCX(path[i1]), secCY(path[i1])});
        // leave the yard straight out of its throat, then follow the search's course
        if (i0 == 0) {
            pts.add(1, new float[]{n.rails.nx[a] / 16 + (n.rails.nx[a] < fa.x ? -12 : 12), n.rails.ny[a] / 16});
            if (fromThroat >= 0) pts.add(2, new float[]{n.rails.nx[a] / 16 + (n.rails.nx[a] < fa.x ? -40 : 40), n.rails.ny[a] / 16});
        }
        if (i1 == path.length - 1) pts.add(pts.size() - 1, new float[]{n.rails.nx[b] / 16 + (n.rails.nx[b] < fb.x ? -12 : 12), n.rails.ny[b] / 16});
        layRoad(n.rails, pts, ea, eb, RoadGraph.HIGHWAY, 16, 160, railNodeAt, (short) -1);
    }

    /**
     * The line from station f's throat t to its town's edge at sector 'exit', square to the grid: along the yard's
     * middle (between two streets) out of the throat, then across the streets, with eased corners. Returns its last node.
     */
    private int gridLeg(Region.Facility f, int t, int exit) {
        RoadGraph r = n.rails;
        float tx = (r.nx[t] - 8) / 16, ty = (r.ny[t] - 8) / 16, ex = secCX(exit), ey = secCY(exit);
        float dir = r.nx[t] < f.x ? -1 : 1;
        float x1 = (ex - tx) * dir > 32 ? mid(ex) : mid(tx + dir * 40), ye = mid(ey);
        List<float[]> p = new ArrayList<float[]>();
        p.add(new float[]{tx, ty});
        p.add(new float[]{x1, ty});
        p.add(new float[]{x1, ye});
        if (Math.abs(mid(ex) - x1) > 1) p.add(new float[]{mid(ex), ye});
        // eased corners: each cut back by up to 20 tiles either side
        List<float[]> q = new ArrayList<float[]>();
        q.add(p.get(0));
        for (int i = 1; i < p.size() - 1; i++) {
            float[] a = p.get(i - 1), c = p.get(i), b = p.get(i + 1);
            float la = (float) Math.hypot(c[0] - a[0], c[1] - a[1]), lb = (float) Math.hypot(b[0] - c[0], b[1] - c[1]);
            if (la < 1 || lb < 1) continue;
            float k = Math.min(20, Math.min(la, lb) / 2);
            float[] u = {c[0] + (a[0] - c[0]) / la * k, c[1] + (a[1] - c[1]) / la * k}, v = {c[0] + (b[0] - c[0]) / lb * k, c[1] + (b[1] - c[1]) / lb * k};
            q.add(u);
            q.add(new float[]{(u[0] + v[0]) / 4 + c[0] / 2, (u[1] + v[1]) / 4 + c[1] / 2});
            q.add(v);
        }
        q.add(p.get(p.size() - 1));
        int prev = t;
        for (int i = 1; i < q.size(); i++) {
            float[] a = q.get(i - 1), b = q.get(i);
            if (Math.hypot(b[0] - a[0], b[1] - a[1]) < 1) continue;
            int node = r.addNode(b[0] * 16 + 8, b[1] * 16 + 8, f.settlement);
            r.addEdge(prev, node, RoadGraph.HIGHWAY, 16);
            prev = node;
        }
        return prev;
    }

    /** The middle of the block (between two lattice streets) a tile coordinate is in. */
    private static float mid(float v) {
        return (float) Math.floor(v / Nation.STREET) * Nation.STREET + Nation.STREET / 2f;
    }

    /**
     * Where a railway or a highway meets a town's streets at a slant, the town's minor streets stop either side of it
     * (the grid bends round the line; the avenues still cross); a road between places that runs across a town's
     * streets meets each of them at a junction instead of passing through. Nothing that was joined comes apart.
     */
    private void crossings() {
        RoadGraph g = roads;
        int ne = g.edgeCount;
        // the town's streets by sector
        java.util.HashMap<Integer, List<Integer>> bySec = new java.util.HashMap<Integer, List<Integer>>();
        for (int e = 0; e < ne; e++) {
            if (g.ekind[e] == RoadGraph.HIGHWAY || g.ebridge[e] || g.nset[g.ea[e]] < 0 || g.nset[g.eb[e]] < 0) continue;
            for (int s : sectorsAlong(g.nx[g.ea[e]], g.ny[g.ea[e]], g.nx[g.eb[e]], g.ny[g.eb[e]])) {
                List<Integer> l = bySec.get(s);
                if (l == null) bySec.put(s, l = new ArrayList<Integer>());
                l.add(e);
            }
        }
        boolean[] drop = new boolean[ne];
        // what crosses: the railways, the highways, and the roads between places (avenues off the lattice)
        List<float[]> lines = new ArrayList<float[]>();
        RoadGraph r = n.rails;
        for (int e = 0; e < r.edgeCount; e++) lines.add(new float[]{r.nx[r.ea[e]], r.ny[r.ea[e]], r.nx[r.eb[e]], r.ny[r.eb[e]], -1, 0});
        for (int e = 0; e < ne; e++) {
            boolean hw = g.ekind[e] == RoadGraph.HIGHWAY, link = !hw && !g.ebridge[e] && (g.nset[g.ea[e]] < 0 || g.nset[g.eb[e]] < 0) && latOf(g.ea[e]) < 0 | latOf(g.eb[e]) < 0;
            if (hw || link) lines.add(new float[]{g.nx[g.ea[e]], g.ny[g.ea[e]], g.nx[g.eb[e]], g.ny[g.eb[e]], e, hw ? 0 : 1});
        }
        // splits: per crossed edge, the points (along it) where a road between places meets it
        java.util.TreeMap<Integer, List<float[]>> splits = new java.util.TreeMap<Integer, List<float[]>>();
        for (float[] ln : lines) {
            int self = (int) ln[4];
            boolean link = ln[5] == 1;
            java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>();
            for (int s : sectorsAlong(ln[0], ln[1], ln[2], ln[3])) {
                if (!n.built(s)) continue;
                List<Integer> l = bySec.get(s);
                if (l == null) continue;
                for (int f : l) {
                    if (f == self || drop[f] || !seen.add(f)) continue;
                    if (self >= 0 && (g.ea[f] == g.ea[self] || g.ea[f] == g.eb[self] || g.eb[f] == g.ea[self] || g.eb[f] == g.eb[self])) continue;
                    float ax = g.nx[g.ea[f]], ay = g.ny[g.ea[f]], bx = g.nx[g.eb[f]], by = g.ny[g.eb[f]];
                    float[] t = cross(ln[0], ln[1], ln[2], ln[3], ax, ay, bx, by);
                    if (t == null) continue;
                    if (link) {
                        // (both edges split there: a junction)
                        addSplit(splits, f, t[1], ax + (bx - ax) * t[1], ay + (by - ay) * t[1], g.nset[g.ea[f]]);
                        addSplit(splits, self, t[0], ax + (bx - ax) * t[1], ay + (by - ay) * t[1], g.nset[g.ea[f]]);
                    } else if (g.ekind[f] == RoadGraph.STREET) drop[f] = true;
                }
            }
        }
        // the splits: an edge cut at its points into pieces, joined at shared junctions
        java.util.HashMap<Long, Integer> at = new java.util.HashMap<Long, Integer>();
        for (java.util.Map.Entry<Integer, List<float[]>> en : splits.entrySet()) {
            int e = en.getKey();
            if (drop[e]) continue;
            List<float[]> pts = en.getValue();
            java.util.Collections.sort(pts, new java.util.Comparator<float[]>() {
                public int compare(float[] p, float[] q) {
                    return Float.compare(p[0], q[0]);
                }
            });
            int prev = g.ea[e];
            for (float[] p : pts) {
                long key = (long) Math.round(p[1] * 4) << 32 | (Math.round(p[2] * 4) & 0xFFFFFFFFL);
                Integer node = at.get(key);
                if (node == null) at.put(key, node = g.addNode(p[1], p[2], (int) p[3]));
                if (node != prev) g.addEdge(prev, node, g.ekind[e], g.ehalf[e]);
                prev = node;
            }
            if (prev != g.eb[e]) g.addEdge(prev, g.eb[e], g.ekind[e], g.ehalf[e]);
            drop[e] = true;
        }
        drop = Arrays.copyOf(drop, g.edgeCount);
        // a dropped street that held two parts together comes back
        int[] parent = new int[g.nodeCount];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (int e = 0; e < g.edgeCount; e++) if (!drop[e]) union(parent, g.ea[e], g.eb[e]);
        boolean[] split = new boolean[g.edgeCount];
        for (int e : splits.keySet()) split[e] = true;
        for (int e = 0; e < ne; e++)
            if (drop[e] && !split[e] && find(parent, g.ea[e]) != find(parent, g.eb[e])) {
                drop[e] = false;
                union(parent, g.ea[e], g.eb[e]);
            }
        int[] map = g.removeEdges(drop);
        for (Nation.Landmark l : n.landmarks) if (l.edge >= 0) l.edge = map[l.edge];
    }

    private static void addSplit(java.util.TreeMap<Integer, List<float[]>> splits, int e, float t, float x, float y, int set) {
        List<float[]> l = splits.get(e);
        if (l == null) splits.put(e, l = new ArrayList<float[]>());
        l.add(new float[]{t, x, y, set});
    }

    /** Where segments a-b and c-d cross strictly inside both: {t along a-b, u along c-d}, else null. */
    private static float[] cross(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
        float rx = bx - ax, ry = by - ay, sx = dx - cx, sy = dy - cy, den = rx * sy - ry * sx;
        if (Math.abs(den) < 1e-6f) return null;
        float t = ((cx - ax) * sy - (cy - ay) * sx) / den, u = ((cx - ax) * ry - (cy - ay) * rx) / den;
        if (t <= 0.001f || t >= 0.999f || u <= 0.001f || u >= 0.999f) return null;
        return new float[]{t, u};
    }

    /** The sectors a segment (px) passes through. */
    private List<Integer> sectorsAlong(float ax, float ay, float bx, float by) {
        List<Integer> out = new ArrayList<Integer>();
        float sp = Nation.SECT * 16;
        int st = (int) (Math.max(Math.abs(bx - ax), Math.abs(by - ay)) / (sp / 4)) + 1;
        int last = -1;
        for (int i = 0; i <= st; i++) {
            int x = clamp((int) ((ax + (bx - ax) * i / st) / sp), 0, SW - 1), y = clamp((int) ((ay + (by - ay) * i / st) / sp), 0, SW - 1);
            int s = y * SW + x;
            if (s != last && !out.contains(s)) out.add(s);
            last = s;
        }
        return out;
    }

    /** Each station's two throats: where its yard's tracks gather, west and east. */
    private final java.util.IdentityHashMap<Region.Facility, int[]> throats = new java.util.IdentityHashMap<Region.Facility, int[]>();

    /** The throat of station f's yard that faces 'to' (a station or a border point). */
    private int throat(Region.Facility f, Region.Facility to) {
        int[] t = throats.get(f);
        if (t == null) return f.railNode;
        float dx = to.x - f.x, dy = to.y - f.y;
        int side = dx < 0 ? 0 : 1;
        // (a line to the north or south may leave by either end: by the one fewer lines use, so trains run through)
        if (Math.abs(dx) < Math.abs(dy) && t.length > 2 && t[2 + (1 - side)] < t[2 + side]) side = 1 - side;
        if (t.length > 2) t[2 + side]++;
        return t[side];
    }

    /**
     * Station f's yard as rail: parallel tracks between the platforms (Nation.yard), fanning out to a throat at each
     * end of its block; trains stop at the middle of the main track (f.railNode).
     */
    private void yard(Region.Facility f) {
        if (f.bx1 <= f.bx0) {
            f.railNode = n.rails.addNode(f.x, f.y, f.settlement);
            return;
        }
        int[] y = Nation.yard(new int[]{f.bx0, f.by0, f.bx1, f.by1});
        int x0 = y[0], x1 = y[1], first = y[2], tracks = y[3], gap = y[4], mid = tracks / 2;
        int ym = first + mid * gap;
        RoadGraph r = n.rails;
        int tw = r.addNode((f.bx0 - 3) * 16 + 8, ym * 16 + 8, f.settlement), te = r.addNode((f.bx1 + 3) * 16 + 8, ym * 16 + 8, f.settlement);
        for (int k = 0; k < tracks; k++) {
            int ty = first + k * gap;
            int fan = x1 - x0 > 40 ? 9 : 5, a = r.addNode((x0 + fan) * 16 + 8, ty * 16 + 8, f.settlement), b = r.addNode((x1 - fan) * 16 + 8, ty * 16 + 8, f.settlement);
            r.addEdge(tw, a, RoadGraph.HIGHWAY, 16);
            r.addEdge(b, te, RoadGraph.HIGHWAY, 16);
            if (k == mid) {
                f.railNode = r.addNode((x0 + x1) / 2f * 16 + 8, ty * 16 + 8, f.settlement);
                r.addEdge(a, f.railNode, RoadGraph.HIGHWAY, 16);
                r.addEdge(f.railNode, b, RoadGraph.HIGHWAY, 16);
            } else r.addEdge(a, b, RoadGraph.HIGHWAY, 16);
        }
        throats.put(f, new int[]{tw, te, 0, 0}); // (the throats, then how many lines leave by each)
    }

    // ------------------------------------------------------------------ land use, summaries, people

    private void landUse() {
        // built-up land, parks, sites
        for (int c = 0; c < SW * SW; c++) {
            int set = n.secSettlement[c];
            if (set < 0) continue;
            byte k;
            if (n.built(c)) k = n.district[c] == Nation.D_PARK ? Nation.C_PARK : Nation.C_URBAN;
            else continue;
            fillSector(c, k);
        }
        for (Region.Settlement s : n.settlements) {
            if (town(s.kind)) continue;
            int[] r = siteRect(s);
            byte k = s.kind == Region.S_AIRBASE || s.kind == Region.S_AIRPORT ? Nation.C_AIRFIELD : Nation.C_BASE;
            for (int cy = Math.max(0, r[1] / 16); cy <= Math.min(CW - 1, r[3] / 16); cy++)
                for (int cx = Math.max(0, r[0] / 16); cx <= Math.min(CW - 1, r[2] / 16); cx++)
                    if (landCell(cy * CW + cx) || n.cover[cy * CW + cx] == Nation.C_ROCK) n.cover[cy * CW + cx] = k;
        }
        // farmland: lowland open country, most of all round the towns
        boolean[] towns = new boolean[SW * SW];
        for (int c = 0; c < SW * SW; c++) towns[c] = n.built(c);
        final int[] td = distanceField(towns), wd = waterDist();
        final float sectKm = Nation.SECT / Nation.KM;
        rows(CW, new Rows() {
            public void row(int y) {
                for (int x = 0; x < CW; x++) {
                    int i = y * CW + x, k = n.cover[i];
                    if (k != Nation.C_GRASS && k != Nation.C_FOREST) continue;
                    float h = hgt[i];
                    float dk = td[(y / 4) * SW + x / 4] * sectKm;
                    float near = Math.max(0, 1 - dk / 10f);
                    float f = bilerp(farmMid, farmM, (x + 0.5f) / 2, (y + 0.5f) / 2);
                    float v = f + near * 0.55f + (0.55f - h) * 0.9f - Math.max(0, h - 0.62f) * 3; // high ground stays pasture and wood
                    if (k == Nation.C_FOREST) v -= 0.45f - near * 0.3f;
                    float dw = wd[(y / 4) * SW + x / 4] * sectKm;
                    if (biome == Data.B_DESERT) v = dw < 1.6f ? v + 0.3f : -1; // irrigated, along the water only
                    else if (biome == Data.B_FROZEN) v -= 0.35f; // a short summer: a few fields near the towns
                    else if (biome == Data.B_SWAMP) v -= 0.15f;
                    if (v > 0.32f) n.cover[i] = Nation.C_FARM;
                }
            }
        });
    }

    private void fillSector(int c, byte k) {
        int x0 = (c % SW) * 4, y0 = (c / SW) * 4;
        for (int y = y0; y < y0 + 4; y++)
            for (int x = x0; x < x0 + 4; x++) {
                int i = y * CW + x;
                if (!Nation.wet(n.cover[i])) n.cover[i] = k;
            }
    }

    /**
     * Each ferry's two terminals: a terminal building on the shore beside where the road comes down to the water (off
     * every road), and a pier out over the water towards the other side.
     */
    private void ferryTerminals() {
        for (int[] f : n.ferries) {
            float[] tips = new float[4];
            for (int k = 0; k < 2; k++) {
                int a = f[k], b = f[1 - k];
                float ax = roads.nx[a] / 16, ay = roads.ny[a] / 16, bx = roads.nx[b] / 16, by = roads.ny[b] / 16;
                float len = (float) Math.hypot(bx - ax, by - ay);
                if (len < 1) continue;
                float ux = (bx - ax) / len, uy = (by - ay) / len;
                int set = f[2 + k];
                // the pier: a jetty three tiles wide, out along the crossing's heading over water only
                int pl = 14;
                float ex = ax + ux * pl, ey = ay + uy * pl;
                tips[k * 2] = ex * 16 + 8;
                tips[k * 2 + 1] = ey * 16 + 8;
                if (Math.abs(ux) >= Math.abs(uy)) n.op(set, Nation.OP_WATER, (int) Math.min(ax, ex), (int) ay - 1, (int) Math.max(ax, ex), (int) ay + 1, Tile.BRIDGE, Tile.BRIDGE);
                else n.op(set, Nation.OP_WATER, (int) ax - 1, (int) Math.min(ay, ey), (int) ax + 1, (int) Math.max(ay, ey), Tile.BRIDGE, Tile.BRIDGE);
                // the building: inland of the landing, to one side of the road, on dry ground clear of every road
                int bw = 7, bh = 5;
                for (int t = 0; t < 12; t++) {
                    float side = (t & 1) == 0 ? 1 : -1, back = 3 + (t / 2) * 2;
                    float cx = ax - ux * back - uy * side * 6, cy = ay - uy * back + ux * side * 6;
                    int x0 = Math.round(cx - bw / 2f), y0 = Math.round(cy - bh / 2f);
                    if (!clearForBuilding(x0, y0, bw, bh)) continue;
                    n.addBuilding(x0, y0, bw, bh, Region.B_TERMINAL, 2, set, 0, roof(Region.B_TERMINAL));
                    break;
                }
            }
            // its way over the water, round the headlands
            float[] rt = Sea.route(n, tips[0], tips[1], tips[2], tips[3]);
            n.ferryRoutes.add(rt != null ? rt : tips);
        }
        marinas();
    }

    /**
     * Marinas and fishing harbours: a berth line on the water by each town or city that has a shore near its middle
     * (and by every ferry terminal's town), where small boats tie up.
     */
    private void marinas() {
        for (Region.Settlement s : n.settlements) {
            if (s.kind != Region.S_CITY && s.kind != Region.S_TOWN) continue;
            int r = Math.max(6, s.radius / Nation.CELL + 4);
            int[] c = Sea.nearestWater(n, s.cx, s.cy, Math.min(r, 40));
            if (c == null || !Sea.ocean(n)[c[1] * CW + c[0]]) continue; // (the sea, not a lake)
            // only real sea or a big lake: open water some way out from the berth
            byte[] sh = Sea.shore(n);
            boolean open = false;
            for (int dy = -8; dy <= 8 && !open; dy++)
                for (int dx = -8; dx <= 8; dx++) {
                    int x = c[0] + dx, y = c[1] + dy;
                    if (x >= 0 && y >= 0 && x < CW && y < CW && sh[y * CW + x] >= 5) {
                        open = true;
                        break;
                    }
                }
            if (!open) continue;
            int berths = s.kind == Region.S_CITY ? 16 : 8;
            n.marinas.add(new float[]{(c[0] + 0.5f) * Nation.CELL * 16, (c[1] + 0.5f) * Nation.CELL * 16, s.id, berths});
        }
    }

    /** True if tiles (x0, y0, w, h) and a tile round them are dry and no road's surface comes within them. */
    private boolean clearForBuilding(int x0, int y0, int w, int h) {
        for (int y = y0 - 1; y <= y0 + h; y += 1)
            for (int x = x0 - 1; x <= x0 + w; x += 1)
                if (Nation.wet(n.coverAt(x, y)) || n.coverAt(x, y) == Nation.C_ROCK) return false;
        for (int b = 0; b < n.bCount; b++)
            if (n.bx[b] <= x0 + w && n.bx[b] + n.bw[b] >= x0 && n.by[b] <= y0 + h && n.by[b] + n.bh[b] >= y0) return false;
        for (Region.Facility f : n.facilities)
            if (f.bx1 > f.bx0 && f.bx0 <= x0 + w && f.bx1 >= x0 && f.by0 <= y0 + h && f.by1 >= y0) return false;
        RoadGraph g = roads;
        int c0x = Math.max(0, (x0 - 2) / Nation.SECT), c1x = Math.min(SW - 1, (x0 + w + 2) / Nation.SECT);
        int c0y = Math.max(0, (y0 - 2) / Nation.SECT), c1y = Math.min(SW - 1, (y0 + h + 2) / Nation.SECT);
        float px0 = (x0 - 1) * 16, py0 = (y0 - 1) * 16, px1 = (x0 + w + 1) * 16, py1 = (y0 + h + 1) * 16;
        for (int cy = c0y; cy <= c1y; cy++)
            for (int cx = c0x; cx <= c1x; cx++) {
                int c = cy * SW + cx;
                for (int k = g.chunkEdgeStart[c]; k < g.chunkEdgeStart[c + 1]; k++) {
                    int e = g.chunkEdge[k];
                    float r = Math.max(g.ehalf[e], 24) + 24;
                    float ax = g.nx[g.ea[e]], ay = g.ny[g.ea[e]], bx = g.nx[g.eb[e]], by = g.ny[g.eb[e]];
                    // the segment against the rectangle grown by the road's reach (sampled along it)
                    int steps = Math.max(2, (int) (Math.hypot(bx - ax, by - ay) / 8));
                    for (int i = 0; i <= steps; i++) {
                        float x = ax + (bx - ax) * i / steps, y = ay + (by - ay) * i / steps;
                        if (x > px0 - r && x < px1 + r && y > py0 - r && y < py1 + r) return false;
                    }
                }
            }
        return true;
    }

    private void finishGraphs() {
        roads.trim();
        roads.finish(n.px());
        roads.buildLevels();
        roads.buildEdgeBuckets(n.px(), Nation.SECT * Tile.SIZE);
        n.rails.trim();
        n.rails.finish(n.px());
        lat = null;
        hwNodeAt = null;
        railNodeAt = null;
        gG = null;
        gPrev = gStamp = gClosed = gHeap = null;
        gKey = null;
    }

    private void summaries() {
        int ns = SW * SW;
        int[][] cnt = new int[Nation.SUMS][ns];
        for (int cy = 0; cy < CW; cy++)
            for (int cx = 0; cx < CW; cx++) {
                int k = n.cover[cy * CW + cx], s = (cy / 4) * SW + cx / 4;
                if (k == Nation.C_DEEP) cnt[Nation.SUM_DEEP][s]++;
                if (k == Nation.C_DEEP || k == Nation.C_WATER) cnt[Nation.SUM_WATER][s]++;
                if (k == Nation.C_FOREST) cnt[Nation.SUM_FOREST][s]++;
                if (k == Nation.C_ROCK) cnt[Nation.SUM_ROCK][s]++;
                if (k == Nation.C_FARM) cnt[Nation.SUM_FARM][s]++;
                if (k == Nation.C_URBAN || k == Nation.C_BASE || k == Nation.C_AIRFIELD) cnt[Nation.SUM_BUILT][s]++;
            }
        // road: coarse cells a road runs through
        boolean[] road = new boolean[CW * CW];
        for (int e = 0; e < roads.edgeCount; e++) {
            float ax = roads.nx[roads.ea[e]] / 16, ay = roads.ny[roads.ea[e]] / 16, bx = roads.nx[roads.eb[e]] / 16, by = roads.ny[roads.eb[e]] / 16;
            int steps = Math.max(1, (int) (roads.elen[e] / 16 / 8));
            for (int i = 0; i <= steps; i++) road[cellAt(ax + (bx - ax) * i / steps, ay + (by - ay) * i / steps)] = true;
        }
        for (int i = 0; i < road.length; i++) if (road[i]) cnt[Nation.SUM_ROAD][((i / CW) / 4) * SW + (i % CW) / 4]++;
        for (int k = 0; k < Nation.SUMS; k++)
            for (int s = 0; s < ns; s++) n.sums[k][s] = (byte) Math.min(255, cnt[k][s] * 255 / 16);
    }

    /** People in the countryside: 20-50 per km2 on farmland and grass, a few in the woods. */
    private void countryside() {
        float[] perKm2 = new float[11];
        perKm2[Nation.C_FARM] = 45;
        perKm2[Nation.C_GRASS] = 28;
        perKm2[Nation.C_FOREST] = 6;
        perKm2[Nation.C_SAND] = 10;
        for (int s = 0; s < SW * SW; s++) {
            if (n.secSettlement[s] >= 0) continue;
            int x0 = (s % SW) * 4, y0 = (s / SW) * 4;
            float want = 0;
            for (int y = y0; y < y0 + 4; y++) for (int x = x0; x < x0 + 4; x++) want += perKm2[n.cover[y * CW + x]];
            want *= SECTOR_KM2 / 16;
            n.residents[s] = (int) Math.floor(want + Rng.unit(seed, s, 0x77));
        }
    }

    private void statesAndNetworks() {
        for (Region.Settlement s : n.settlements) {
            if (s.kind != Region.S_CITY) continue;
            Region.State st = new Region.State();
            st.id = n.states.size();
            st.capitalCity = s.id;
            st.name = Names.state(rng);
            n.states.add(st);
        }
        for (Region.Settlement s : n.settlements) {
            float bd = Float.MAX_VALUE;
            for (Region.State st : n.states) {
                Region.Settlement c = n.settlements.get(st.capitalCity);
                float dx = c.cx - s.cx, dy = c.cy - s.cy, d = dx * dx + dy * dy;
                if (d < bd) {
                    bd = d;
                    s.state = st.id;
                }
            }
        }
        n.gridCount = network(Region.F_POWER, 0);
        n.waterCount = network(Region.F_WATER, 1);
        n.phoneCount = network(Region.F_PHONE, 2);
        for (Region.Facility f : n.facilities) {
            f.node = roads.nearestNode(f.x, f.y, 16000);
            if (f.grid < 0 && f.settlement >= 0 && f.kind != Region.F_POWER) f.grid = n.settlements.get(f.settlement).grid;
        }
        for (Region.Settlement s : n.settlements) {
            for (int id : attach.get(s.id)) if (!s.edgeNodes.contains(id)) s.edgeNodes.add(id);
            if (s.edgeNodes.isEmpty() && s.hubNode >= 0) s.edgeNodes.add(s.hubNode);
        }
    }

    /**
     * Transmission lines: for each power station, a tree over the towns of its grid grown from the station (each town
     * fed from the nearest station or town already on the line), each line a run of pylons from the station or the
     * feeding town's edge to the edge of the town it feeds, bending a little between them.
     */
    private void powerLines() {
        int ns = n.settlements.size();
        n.feedLine = new int[ns];
        Arrays.fill(n.feedLine, -1);
        for (Region.Facility p : n.facilities) {
            if (p.kind != Region.F_POWER || p.grid < 0) continue;
            List<Region.Settlement> towns = new ArrayList<Region.Settlement>();
            for (Region.Settlement s : n.settlements) if (town(s.kind) && s.grid == p.grid && s.residents > 0) towns.add(s);
            int m = towns.size();
            boolean[] in = new boolean[m];
            int[] lineOf = new int[m];
            Arrays.fill(lineOf, -1);
            // the station's own town is fed straight from it
            for (int k = 0; k < m; k++) if (towns.get(k).id == p.settlement) in[k] = true;
            for (int added = 0; added < m; added++) {
                // the nearest town not yet on the line, to the station or to a town that is
                int bt = -1, bf = -2;
                float bd = Float.MAX_VALUE;
                for (int k = 0; k < m; k++) {
                    if (in[k]) continue;
                    Region.Settlement t = towns.get(k);
                    float dx = p.x / 16 - t.cx, dy = p.y / 16 - t.cy, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        bt = k;
                        bf = -1;
                    }
                    for (int j = 0; j < m; j++) {
                        if (!in[j]) continue;
                        Region.Settlement f = towns.get(j);
                        // a town feeds on only if it's no smaller than a village
                        float ex = f.cx - t.cx, ey = f.cy - t.cy, e = (ex * ex + ey * ey) * (f.kind == Region.S_VILLAGE ? 1.6f : 1);
                        if (e < bd) {
                            bd = e;
                            bt = k;
                            bf = j;
                        }
                    }
                }
                if (bt < 0) break;
                in[bt] = true;
                Region.Settlement t = towns.get(bt);
                float ax, ay;
                int parent = -1, from = -1;
                if (bf < 0) {
                    ax = p.x / 16;
                    ay = p.y / 16;
                } else {
                    Region.Settlement f = towns.get(bf);
                    // from the feeding town's substation on its edge, facing the new town
                    float dx = t.cx - f.cx, dy = t.cy - f.cy, l = (float) Math.max(1, Math.hypot(dx, dy));
                    float r = Math.min(f.radius * 0.85f, l * 0.4f);
                    ax = f.cx + dx / l * r;
                    ay = f.cy + dy / l * r;
                    parent = lineOf[bf];
                    from = f.id;
                }
                float dx = t.cx - ax, dy = t.cy - ay, l = (float) Math.max(1, Math.hypot(dx, dy));
                float r = Math.min(t.radius * 0.85f, l * 0.4f);
                float bx = t.cx - dx / l * r, by = t.cy - dy / l * r;
                Nation.PowerLine pl = new Nation.PowerLine();
                pl.grid = p.grid;
                pl.plant = p.id;
                pl.from = from;
                pl.to = t.id;
                pl.parent = parent;
                // a pylon every 300 m or so, along the way the line takes: round towns, along roads and field edges, never over the sea
                float[] way = powerWay(ax, ay, bx, by);
                float len = 0;
                for (int i = 0; i + 3 < way.length; i += 2) len += (float) Math.hypot(way[i + 2] - way[i], way[i + 3] - way[i + 1]);
                int k = Math.max(1, Math.round(len / 75));
                pl.pts = new float[(k + 1) * 2];
                pl.wet = new byte[k + 1];
                for (int i = 0; i <= k; i++) {
                    float[] q = alongWay(way, len * i / k);
                    pl.pts[i * 2] = q[0] * 16 + 8;
                    pl.pts[i * 2 + 1] = q[1] * 16 + 8;
                    pl.wet[i] = (byte) (Nation.wet(n.coverAt((int) q[0], (int) q[1])) ? 1 : 0);
                }
                lineOf[bt] = n.powerLines.size();
                n.feedLine[t.id] = lineOf[bt];
                n.powerLines.add(pl);
            }
        }
    }

    private float[] pwG, pwHk;
    private int[] pwFrom, pwHeap;
    private boolean[] pwDone;
    private byte[] powerCost; // per coarse cell: what a power line pays to cross it (0 = not worked out yet)

    /** Per sector: open land 4, along a country road 3, forest and rock dearer, a town 40, water about 12 a cell of it (a cable). */
    private void powerCosts() {
        powerCost = new byte[SW * SW];
        for (int c = 0; c < SW * SW; c++)
            powerCost[c] = (byte) Math.min(250, n.built(c) ? 40 : 4 + cWater[c] * 12 + cRock[c] * 2 + cForest[c] / 4);
        RoadGraph g = roads;
        float sp = Nation.SECT * 16;
        for (int e = 0; e < g.edgeCount; e++) {
            if (g.ekind[e] != RoadGraph.HIGHWAY && !(g.ekind[e] == RoadGraph.AVENUE && g.elen[e] > 70 * 16)) continue;
            float ax = g.nx[g.ea[e]] / sp, ay = g.ny[g.ea[e]] / sp, bx = g.nx[g.eb[e]] / sp, by = g.ny[g.eb[e]] / sp;
            int st = (int) (Math.max(Math.abs(bx - ax), Math.abs(by - ay)) * 2) + 1;
            for (int i = 0; i <= st; i++) {
                int x = (int) (ax + (bx - ax) * i / st), y = (int) (ay + (by - ay) * i / st);
                if (x >= 0 && y >= 0 && x < SW && y < SW && powerCost[y * SW + x] == 4) powerCost[y * SW + x] = 3;
            }
        }
    }

    /** The way (tiles, {x0, y0, x1, y1...}) a power line takes from a to b: a search on coarse cells, then smoothed. */
    private float[] powerWay(float ax, float ay, float bx, float by) {
        if (powerCost == null) powerCosts();
        int sx = clamp((int) (ax / Nation.SECT), 0, SW - 1), sy = clamp((int) (ay / Nation.SECT), 0, SW - 1);
        int gx = clamp((int) (bx / Nation.SECT), 0, SW - 1), gy = clamp((int) (by / Nation.SECT), 0, SW - 1);
        int m = 8 + (Math.abs(sx - gx) + Math.abs(sy - gy)) / 4;
        int x0 = Math.max(0, Math.min(sx, gx) - m), x1 = Math.min(SW - 1, Math.max(sx, gx) + m);
        int y0 = Math.max(0, Math.min(sy, gy) - m), y1 = Math.min(SW - 1, Math.max(sy, gy) + m);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1, nb = bw * bh;
        if (pwG == null || pwG.length < nb) {
            pwG = new float[nb];
            pwFrom = new int[nb];
            pwDone = new boolean[nb];
            pwHeap = new int[nb + 8];
            pwHk = new float[nb + 8];
        }
        float[] g = pwG;
        int[] from = pwFrom;
        boolean[] done = pwDone;
        int[] heap = pwHeap;
        float[] hk = pwHk;
        Arrays.fill(g, 0, nb, Float.MAX_VALUE);
        Arrays.fill(done, 0, nb, false);
        int hs = 0, start = (sy - y0) * bw + sx - x0, goal = (gy - y0) * bw + gx - x0;
        g[start] = 0;
        from[start] = start;
        heap[hs] = start;
        hk[hs++] = 0;
        while (hs > 0) {
            int c = heap[0];
            hs--;
            if (hs > 0) {
                int lc = heap[hs];
                float lk = hk[hs];
                int i = 0;
                while (true) {
                    int l = i * 2 + 1;
                    if (l >= hs) break;
                    if (l + 1 < hs && hk[l + 1] < hk[l]) l++;
                    if (hk[l] >= lk) break;
                    heap[i] = heap[l];
                    hk[i] = hk[l];
                    i = l;
                }
                heap[i] = lc;
                hk[i] = lk;
            }
            if (done[c]) continue;
            done[c] = true;
            if (c == goal) break;
            int cx = c % bw, cy = c / bw;
            for (int k = 0; k < 8; k++) {
                int dx = k < 3 ? k - 1 : k < 5 ? (k == 3 ? -1 : 1) : k - 6, dy = k < 3 ? -1 : k < 5 ? 0 : 1;
                int nx = cx + dx, ny = cy + dy;
                if (nx < 0 || ny < 0 || nx >= bw || ny >= bh) continue;
                int mi = ny * bw + nx;
                if (done[mi]) continue;
                float cost = g[c] + (dx != 0 && dy != 0 ? 1.414f : 1) * (powerCost[(ny + y0) * SW + nx + x0] & 255);
                if (cost >= g[mi]) continue;
                g[mi] = cost;
                from[mi] = c;
                float hx = nx - (gx - x0), hy = ny - (gy - y0);
                float key = cost + 3 * (float) Math.sqrt(hx * hx + hy * hy);
                if (hs >= heap.length) {
                    heap = pwHeap = Arrays.copyOf(heap, hs * 2);
                    hk = pwHk = Arrays.copyOf(hk, hs * 2);
                }
                int i = hs++;
                while (i > 0) {
                    int p = (i - 1) / 2;
                    if (hk[p] <= key) break;
                    heap[i] = heap[p];
                    hk[i] = hk[p];
                    i = p;
                }
                heap[i] = mi;
                hk[i] = key;
            }
        }
        if (!done[goal]) return new float[]{ax, ay, bx, by};
        int len = 1;
        for (int c = goal; c != start; c = from[c]) len++;
        float[] p = new float[len * 2];
        int q = len - 1;
        for (int c = goal; ; c = from[c]) {
            p[q * 2] = (c % bw + x0 + 0.5f) * Nation.SECT;
            p[q * 2 + 1] = (c / bw + y0 + 0.5f) * Nation.SECT;
            q--;
            if (c == start) break;
        }
        p[0] = ax;
        p[1] = ay;
        p[p.length - 2] = bx;
        p[p.length - 1] = by;
        // the cells' steps smoothed: each point to the mean of its neighbours, a few times (the ends stay)
        for (int it = 0; it < 4; it++) {
            float[] o = p.clone();
            for (int i = 1; i < len - 1; i++) {
                float mx = (p[i * 2 - 2] + p[i * 2] * 2 + p[i * 2 + 2]) / 4, my = (p[i * 2 - 1] + p[i * 2 + 1] * 2 + p[i * 2 + 3]) / 4;
                // (but never onto the water or into a town it went round)
                int c = clamp((int) (my / Nation.SECT), 0, SW - 1) * SW + clamp((int) (mx / Nation.SECT), 0, SW - 1);
                if ((powerCost[c] & 255) <= 16) {
                    o[i * 2] = mx;
                    o[i * 2 + 1] = my;
                }
            }
            p = o;
        }
        return p;
    }

    /** The point d tiles along polyline p. */
    private static float[] alongWay(float[] p, float d) {
        for (int i = 0; i + 3 < p.length; i += 2) {
            float l = (float) Math.hypot(p[i + 2] - p[i], p[i + 3] - p[i + 1]);
            if (d <= l || i + 4 >= p.length) {
                float u = l <= 0 ? 0 : Math.min(1, d / l);
                return new float[]{p[i] + (p[i + 2] - p[i]) * u, p[i + 1] + (p[i + 3] - p[i + 1]) * u};
            }
            d -= l;
        }
        return new float[]{p[0], p[1]};
    }

    private int network(int kind, int which) {
        List<Region.Facility> plants = new ArrayList<Region.Facility>();
        for (Region.Facility f : n.facilities) if (f.kind == kind) plants.add(f);
        for (int i = 0; i < plants.size(); i++) {
            plants.get(i).network = i;
            if (which == 0) plants.get(i).grid = i;
        }
        for (Region.Settlement s : n.settlements) {
            if (!town(s.kind)) continue;
            float bd = Float.MAX_VALUE;
            int best = -1;
            for (Region.Facility p : plants) {
                float dx = p.x / 16 - s.cx, dy = p.y / 16 - s.cy, d = dx * dx + dy * dy;
                if (d < bd) {
                    bd = d;
                    best = p.network;
                }
            }
            if (which == 0) s.grid = best;
            else if (which == 1) s.water = best;
            else s.phone = best;
        }
        return plants.size();
    }
}
