package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;

/**
 * Street and town zoom shots of the countryside and of towns crossed by railways, through the real WorldView, on
 * three presets: a suburb crossed by a railway, a level crossing, fields, a forest edge, a wide farmland view.
 * Also times chunk generation (p50/p95) and street-picture painting.
 *   java -Xmx2g ... RailShot outDir [presets] [seed]
 */
public final class RailShot {
    public static void main(String[] a) throws Exception {
        File out = new File(a.length > 0 ? a[0] : "build/railshot");
        out.mkdirs();
        String[] ps = (a.length > 1 ? a[1] : "1,0,2").split(",");
        long seed = a.length > 2 ? Long.parseLong(a[2]) : 3;
        NationView.W = 720;
        NationView.H = 1280;
        NationView.density = 2f;
        long paint = 0;
        for (String p : ps) {
            int preset = Integer.parseInt(p);
            Nation n = NationGen.generate(20480, preset, seed, 2);
            NationView.n = n;
            // chunk generation time over a spread of chunks (the JIT warmed first)
            int cn = n.size / 64;
            double[] t = new double[240];
            for (int k = 0; k < 300 + 240 * 3; k++) {
                long t0 = System.nanoTime();
                ChunkGen.generate(n, (k * 37 + 11) % cn, (k * 53 + 7) % cn);
                if (k >= 300) t[(k - 300) % 240] = Math.min((k - 300) / 240 == 0 ? 1e9 : t[(k - 300) % 240], (System.nanoTime() - t0) / 1e6); // best of three
            }
            Arrays.sort(t);
            System.out.printf("preset %d: chunk p50 %.2f ms p95 %.2f ms%n", preset, t[120], t[228]);
            if (System.getenv("TIMEONLY") != null) continue;
            DesktopPlatform pf = new DesktopPlatform(new File(System.getProperty("java.io.tmpdir"), "railshot"));
            pf.density = NationView.density;
            NationView.cache = new ChunkCache(n, ChunkCache.capacityFor(pf.maxMemory()));
            NationView.view = new WorldView(NationPainter.source(n, NationView.cache), pf);
            NationView.cam = new Camera();
            NationView.cam.dp = NationView.density;
            NationView.cam.setScreen(NationView.W, NationView.H, n.px());
            float[][] spots = {railTown(n, false), railTown(n, true), fields(n, false), fields(n, true)};
            String[] names = {"railtown", "crossing", "fields", "forestedge"};
            float[] zooms = {1f, 0.5f, 2f, 0.2f};
            for (int s = 0; s < spots.length; s++) {
                if (spots[s] == null) continue;
                for (float z : zooms) {
                    if (z == 2f && s >= 2) continue;
                    NationView.place(z, spots[s][0], spots[s][1]);
                    long p0 = NationView.view.map.paintNs;
                    NationView.settle();
                    paint += NationView.view.map.paintNs - p0;
                    NationView.save(out, "p" + preset + "_" + names[s] + "_z" + z, NationView.frame(0));
                }
            }
            NationView.place(0.1f, spots[2][0], spots[2][1]);
            NationView.settle();
            NationView.save(out, "p" + preset + "_countryside_wide_z0.1", NationView.frame(0));
            NationView.cache.shutdown();
        }
        System.out.printf("street pictures painted in %.0f ms%n", paint / 1e6);
    }

    /** The middle of a railway edge through a built sector (a suburb if there is one), or, with crossing, where it meets a road. */
    static float[] railTown(Nation n, boolean crossing) {
        RoadGraph rl = n.rails, g = n.roads;
        float[] best = null;
        float bv = -1;
        for (int e = 0; e < rl.edgeCount; e++) {
            float ax = rl.nx[rl.ea[e]], ay = rl.ny[rl.ea[e]], bx = rl.nx[rl.eb[e]], by = rl.ny[rl.eb[e]];
            for (int k = 1; k < 8; k++) {
                float x = ax + (bx - ax) * k / 8, y = ay + (by - ay) * k / 8;
                int s = n.sector((int) (x / 16), (int) (y / 16));
                if (!n.built(s)) continue;
                float v = (n.district[s] == Nation.D_SUBURB ? 10 : 1) + n.density[s];
                if (Math.abs(bx - ax) > 100 && Math.abs(by - ay) > 100) v += 15; // diagonal
                boolean yard = false;
                for (Region.Facility f : n.facilities)
                    if (f.kind == Region.F_STATION && Math.abs(f.bx0 * 16 - x) < 2500 && Math.abs(f.by0 * 16 - y) < 2500) yard = true;
                if (yard) continue;
                if (crossing) {
                    // where the line crosses a road edge in this chunk
                    int c = (int) (y / 1024) * n.sw + (int) (x / 1024);
                    float[] hit = null;
                    for (int q = g.chunkEdgeStart[c]; q < g.chunkEdgeStart[c + 1] && hit == null; q++) {
                        int r = g.chunkEdge[q];
                        if (g.ekind[r] == RoadGraph.HIGHWAY) continue;
                        hit = cross(ax, ay, bx, by, g.nx[g.ea[r]], g.ny[g.ea[r]], g.nx[g.eb[r]], g.ny[g.eb[r]]);
                    }
                    if (hit == null) continue;
                    x = hit[0];
                    y = hit[1];
                    v += 20;
                }
                v += Rng.unit(5, e, k);
                if (v > bv) {
                    bv = v;
                    best = new float[]{x, y};
                }
            }
        }
        return best;
    }

    static float[] cross(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
        float r1 = bx - ax, r2 = by - ay, s1 = dx - cx, s2 = dy - cy, den = r1 * s2 - r2 * s1;
        if (Math.abs(den) < 1e-6f) return null;
        float t = ((cx - ax) * s2 - (cy - ay) * s1) / den, u = ((cx - ax) * r2 - (cy - ay) * r1) / den;
        return t >= 0 && t <= 1 && u >= 0 && u <= 1 ? new float[]{ax + r1 * t, ay + r2 * t} : null;
    }

    /** Open farmland far from towns, or where farmland meets forest. */
    static float[] fields(Nation n, boolean forest) {
        float[] best = null;
        float bv = -1;
        for (int cy = 4; cy < n.cw - 4; cy++)
            for (int cx = 4; cx < n.cw - 4; cx++) {
                int q = cy * n.cw + cx;
                if (n.cover[q] != Nation.C_FARM) continue;
                int farm = 0, wood = 0;
                for (int dy = -3; dy <= 3; dy++)
                    for (int dx = -3; dx <= 3; dx++) {
                        int k = n.cover[q + dy * n.cw + dx];
                        if (k == Nation.C_FARM) farm++;
                        if (k == Nation.C_FOREST) wood++;
                    }
                float v = forest ? Math.min(wood, 49 - wood) : farm;
                v += Rng.unit(9, cx, cy);
                if (v > bv) {
                    bv = v;
                    best = new float[]{cx * Nation.CELL * 16f + 128, cy * Nation.CELL * 16f + 128};
                }
            }
        return best;
    }
}
