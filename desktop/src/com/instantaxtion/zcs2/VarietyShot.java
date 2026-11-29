package com.instantaxtion.zcs2;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Shots of the variety of a real-scale map, through the real WorldView: for a preset and seed, the country, the
 * capital's centre (and its central station), a suburb of the capital, the biggest town and a small town, at
 * country, district, town and street zoom.
 *   java ... VarietyShot outDir [preset] [seed] [size] [width height density] [only]
 */
public final class VarietyShot {
    static int W, H;
    static WorldView view;
    static Camera cam;
    static ChunkCache cache;
    static Nation n;

    public static void main(String[] a) throws Exception {
        File out = new File(a.length > 0 ? a[0] : "build/variety");
        out.mkdirs();
        int preset = a.length > 1 ? Integer.parseInt(a[1]) : RegionGen.COAST;
        long seed = a.length > 2 ? Long.parseLong(a[2]) : 3;
        int size = a.length > 3 ? Integer.parseInt(a[3]) : 28672;
        W = a.length > 4 ? Integer.parseInt(a[4]) : 1200;
        H = a.length > 5 ? Integer.parseInt(a[5]) : 1200;
        float density = a.length > 6 ? Float.parseFloat(a[6]) : 2f;
        String only = a.length > 7 ? a[7] : null;
        long t0 = System.currentTimeMillis();
        n = NationGen.generate(size, preset, seed, 2);
        System.out.println(NationShot.summary(n) + " (" + (System.currentTimeMillis() - t0) + " ms)");
        DesktopPlatform pf = new DesktopPlatform(new File(System.getProperty("java.io.tmpdir"), "varietyshot"));
        pf.density = density;
        cache = new ChunkCache(n, ChunkCache.capacityFor(pf.maxMemory()));
        view = new WorldView(NationPainter.source(n, cache), pf);
        cam = new Camera();
        cam.dp = density;
        cam.setScreen(W, H, n.px());
        String p = "p" + preset + "_" + Data.presetName(preset).replace(' ', '_') + "_s" + seed + "_";
        Region.Settlement cap = n.capital(), town = null, small = null;
        for (Region.Settlement s : n.settlements)
            if (s.kind == Region.S_TOWN && (town == null || s.residents > town.residents)) town = s;
        for (Region.Settlement s : n.settlements)
            if (s.kind == Region.S_TOWN && s.residents < 12000 && (small == null || s.residents > small.residents)) small = s;
        if (small == null) small = town;
        Region.Settlement five = small;
        for (Region.Settlement s : n.settlements)
            if (s.kind == Region.S_TOWN && Math.abs(s.residents - 5000) < Math.abs(five.residents - 5000)) five = s;
        // a suburb of the capital: the suburb sector nearest a point 70% of the way out
        int sub = -1;
        float bd = Float.MAX_VALUE;
        for (int s = 0; s < n.sw * n.sw; s++) {
            if (n.secSettlement[s] != cap.id || n.district[s] != Nation.D_SUBURB) continue;
            float dx = (s % n.sw) * 64 + 32 - cap.cx, dy = (s / n.sw) * 64 + 32 - cap.cy;
            float d = Math.abs((float) Math.sqrt(dx * dx + dy * dy) - cap.radius * 0.7f);
            if (d < bd) {
                bd = d;
                sub = s;
            }
        }
        float sx = (sub % n.sw) * 64 * 16 + 512, sy = (sub / n.sw) * 64 * 16 + 512;
        float[] station = stationOf(cap);
        Object[][] views = {
                {"country", cam.minZoom, n.px() / 2f, n.px() / 2f},
                {"capital_region", 0.006f, cap.cx * 16f, cap.cy * 16f},
                {"capital_district", 0.03f, cap.cx * 16f, cap.cy * 16f},
                {"capital_town", 0.1f, cap.cx * 16f, cap.cy * 16f},
                {"capital_street", 0.45f, cap.cx * 16f + 200, cap.cy * 16f + 150},
                {"station_town", 0.12f, station[0], station[1]},
                {"station_street", 0.4f, station[0], station[1]},
                {"suburb_district", 0.03f, sx, sy},
                {"suburb_town", 0.1f, sx, sy},
                {"suburb_street", 0.4f, sx, sy},
                {"town_district", 0.035f, town.cx * 16f, town.cy * 16f},
                {"town_town", 0.1f, town.cx * 16f, town.cy * 16f},
                {"town_street", 0.4f, town.cx * 16f, town.cy * 16f},
                {"small_town", 0.08f, small.cx * 16f, small.cy * 16f},
                {"small_street", 0.35f, small.cx * 16f, small.cy * 16f},
                {"five_town", 0.1f, five.cx * 16f, five.cy * 16f},
        };
        java.util.List<Object[]> all = new java.util.ArrayList<Object[]>(java.util.Arrays.asList(views));
        if (!n.ferries.isEmpty()) {
            int[] f = n.ferries.get(0);
            float ax = n.roads.nx[f[0]], ay = n.roads.ny[f[0]], bx = n.roads.nx[f[1]], by = n.roads.ny[f[1]];
            all.add(new Object[]{"ferry_district", 0.02f, (ax + bx) / 2, (ay + by) / 2});
            all.add(new Object[]{"ferry_town", 0.1f, ax, ay});
            all.add(new Object[]{"shore_district", 0.04f, ax, ay});
            all.add(new Object[]{"shore_district2", 0.06f, ax, ay});
            all.add(new Object[]{"ferry_street", 0.4f, ax, ay});
        }
        for (Nation.Landmark l : n.landmarks) {
            if (l.settlement != cap.id && l.edge < 0) continue;
            all.add(new Object[]{"lm_" + l.id, l.edge >= 0 ? 0.12f : 0.3f, l.x, l.y});
        }
        all.add(new Object[]{"lm_capital_district", 0.022f, cap.cx * 16f, cap.cy * 16f});
        if (!n.powerLines.isEmpty()) {
            Nation.PowerLine best = n.powerLines.get(0);
            for (Nation.PowerLine l : n.powerLines) if (l.pts.length > best.pts.length && l.pts.length < 40) best = l;
            int m = best.pts.length / 4 * 2;
            all.add(new Object[]{"power_region", 0.007f, best.pts[m], best.pts[m + 1]});
            all.add(new Object[]{"power_town", 0.06f, best.pts[m], best.pts[m + 1]});
            all.add(new Object[]{"power_street", 0.4f, best.pts[m], best.pts[m + 1]});
        }
        for (Object[] v : extra) all.add(v);
        if (System.getenv("VIEW") != null) { // VIEW=tx,ty,zoom: one more view, at a tile
            String[] q = System.getenv("VIEW").split(",");
            all.add(new Object[]{"view_" + q[0] + "_" + q[1] + "_" + q[2], Float.parseFloat(q[2]), Float.parseFloat(q[0]) * 16, Float.parseFloat(q[1]) * 16});
        }
        for (Object[] v : all) {
            String name = (String) v[0];
            if (only != null && !name.matches(only)) continue;
            place((Float) v[1], (Float) v[2], (Float) v[3]);
            settle();
            File f = new File(out, p + name + ".png");
            ImageIO.write(frame(0), "png", f);
            System.out.println("  " + f);
        }
        cache.shutdown();
    }

    /** Where the capital's central station is (the rail node nearest its centre), or its centre. */
    /** More views, added by other tools (landmarks, power lines). */
    static java.util.List<Object[]> extra = new java.util.ArrayList<Object[]>();

    static float[] stationOf(Region.Settlement s) {
        for (Region.Facility f : n.facilities)
            if (f.kind == Region.F_STATION && f.settlement == s.id) return new float[]{f.x, f.y};
        RoadGraph rl = n.rails;
        float best = Float.MAX_VALUE, x = s.cx * 16f, y = s.cy * 16f;
        float[] out = {x, y};
        for (int i = 0; i < rl.nodeCount; i++) {
            float dx = rl.nx[i] - x, dy = rl.ny[i] - y, d = dx * dx + dy * dy;
            if (d < best) {
                best = d;
                out = new float[]{rl.nx[i], rl.ny[i]};
            }
        }
        return out;
    }

    static void place(float z, float x, float y) {
        cam.zoom = Math.max(cam.minZoom, z);
        cam.cx = x;
        cam.cy = y;
        cam.update(0, n.px());
    }

    static void settle() {
        int quiet = 0;
        for (int f = 0; f < 400 && quiet < 3; f++) {
            int a = view.np.painted, b = view.map.painted;
            long c = cache.generated;
            frame(0.016f);
            cache.drain();
            if (view.np.painted == a && view.map.painted == b && cache.generated == c) quiet++;
            else quiet = 0;
        }
    }

    static BufferedImage frame(float dt) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        view.draw(new DesktopGfx(g, W, H), cam, dt);
        g.dispose();
        return img;
    }
}
