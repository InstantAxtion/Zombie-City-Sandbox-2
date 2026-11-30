package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import javax.imageio.ImageIO;

/**
 * The street-zoom frame-time bench: a busy night fight in the rain in the capital of a national map (thousands of
 * the dead, police and army squads, their vehicles, burning buildings), drawn on a phone-sized Canvas-like
 * DesktopGfx at zooms 0.6, 1.0 and 2.0, the world stepping between frames. Prints the median and p95 frame time
 * (thread CPU) at each zoom, and the mean time of each phase of the frame.
 *   java -Xmx2g -cp build/test com.instantaxtion.zcs2.StreetBench [frames per zoom] [outDir for pictures]
 */
public final class StreetBench {
    static final int W = 1080, H = 2280;

    public static void main(String[] a) throws Exception {
        int frames = a.length > 0 ? Integer.parseInt(a[0]) : 120;
        String out = a.length > 1 ? a[1] : null;
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        long t0 = System.currentTimeMillis();
        World w = Setup.newGame(c, 20480, RegionGen.COAST, 7, c.scenario("sandbox"), 2);
        System.out.printf("world in %.1f s%n", (System.currentTimeMillis() - t0) / 1000f);
        w.rules.v[Rules.WEATHER] = Weather.RAIN + 1;
        w.rules.v[Rules.TIME] = Integer.getInteger("zcs2.time", 2); // 2: 1 am (-Dzcs2.time= another of Rules.HOURS for a day shot)
        w.weather.state = Weather.RAIN;
        Region.Settlement cap = w.r.city();
        float ox = cap.cx * 16f, oy = cap.cy * 16f;
        int n = w.r.roads.nearestNode(ox, oy, 2000);
        if (n >= 0) { ox = w.r.roads.nx[n]; oy = w.r.roads.ny[n]; }
        DesktopPlatform pf = new DesktopPlatform(new File("build/bench-data"));
        pf.density = 2.75f;
        Camera cam = new Camera();
        cam.dp = 2.75f;
        cam.setScreen(W, H, w.r.px());
        cam.cx = ox; cam.cy = oy; cam.zoom = 1f;
        cam.update(0, w.r.px());
        setCam(w, cam);
        for (int k = 0; k < 40; k++) w.step(); // the streets come in
        java.util.Random rnd = new java.util.Random(5);
        int z = 0;
        for (int i = 0; i < 6000 && z < 2600; i++) {
            float x = ox + (rnd.nextFloat() - 0.5f) * 1400, y = oy + (rnd.nextFloat() - 0.5f) * 2000;
            // mostly walkers, then runners, a few of each of the rest
            int m = i % 20;
            Content.ZType t = c.ztypes.get(m < 14 ? 0 : m < 17 ? 1 : Math.min(c.ztypes.size() - 1, 2 + i % (c.ztypes.size() - 2)));
            if (w.r.walkablePx(x, y) && w.spawnZombie(x, y, t) >= 0) z++;
        }
        String[] cops = {"patrol", "swat", "patrol", "rifleman", "rifleman", "rifleman"};
        for (int i = 0; i < 18; i++) {
            float x = ox + (rnd.nextFloat() - 0.5f) * 900, y = oy + (rnd.nextFloat() - 0.5f) * 1400;
            Tools.placeSquad(w, cops[i % cops.length], 6, x, y);
        }
        String[] ids = {"patrol_car", "army_truck", "tank", "bus", "ambulance", "humvee", "apc", "fire_engine", "swat_van", "car", "car", "car"};
        for (int i = 0; i < 90; i++) {
            float x = ox + (rnd.nextFloat() - 0.5f) * 1400, y = oy + (rnd.nextFloat() - 0.5f) * 2000;
            Tools.placeVehicle(w, ids[i % ids.length], x, y);
        }
        if (Boolean.getBoolean("zcs2.ruin")) {
            // -Dzcs2.ruin=true: a street further gone, for pictures: doors barricaded, a few buildings collapsed
            java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>();
            int down = 0;
            for (int k = 0; k < 4000 && seen.size() < 40; k++) {
                float x = ox + (rnd.nextFloat() - 0.5f) * 700, y = oy + (rnd.nextFloat() - 0.5f) * 1000;
                int b = w.r.building((int) (x / Tile.SIZE), (int) (y / Tile.SIZE));
                if (b < 0 || !seen.add(b)) continue;
                if (down < 4 && seen.size() % 6 == 0) { w.r.destroyBuilding(b); down++; continue; }
                float dx = w.r.doorX(b), dy = w.r.doorY(b);
                if (dx >= 0 && seen.size() % 2 == 0) Tools.build(w, Tools.B_BARRICADE, dx, dy);
            }
        }
        for (int i = 0; i < 14; i++) w.fires.igniteNear(ox + (rnd.nextFloat() - 0.5f) * 900, oy + (rnd.nextFloat() - 0.5f) * 1400, 1);
        for (int k = 0; k < 150; k++) { w.weather.state = Weather.RAIN; w.step(); }
        System.out.println("entities " + w.e.live + ", vehicles " + w.veh.top + ", fires " + w.fires.count() + ", night " + w.daylight() + ", weather " + w.weather.state);
        WorldView view = new WorldView(w, pf);
        view.useSprites = !"shapes".equals(System.getProperty("zcs2.bench")); // -Dzcs2.bench=shapes: every shape drawn each frame
        view.setClean("clean".equals(System.getProperty("zcs2.style"))); // -Dzcs2.style=clean: the Clean map style
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), W, H);
        java.lang.management.ThreadMXBean mx = java.lang.management.ManagementFactory.getThreadMXBean();
        String zs = System.getProperty("zcs2.zooms", "0.6,1.0,2.0");
        String[] zp = zs.split(",");
        float[] zooms = new float[zp.length];
        for (int k = 0; k < zp.length; k++) zooms[k] = Float.parseFloat(zp[k]);
        float allMed = 0;
        for (float zoom : zooms) {
            cam.zoom = zoom;
            cam.update(0, w.r.px());
            setCam(w, cam);
            view.offline = true;
            for (int k = 0; k < 3; k++) view.draw(g, cam, 0.016f); // pictures painted
            view.offline = false;
            for (int k = 0; k < 40; k++) { w.step(); view.draw(g, cam, 0.016f); }
            view.spriteStats(); // (counted from here)
            long[] prof = new long[WorldView.PROF_NAMES.length];
            view.prof = prof;
            final java.lang.management.ThreadMXBean tmx = mx;
            view.profClock = new WorldView.ProfClock() {
                public long ns() {
                    return tmx.getCurrentThreadCpuTime();
                }
            };
            long paint0 = view.map.paintNs + (view.np != null ? view.np.paintNs : 0);
            float[] times = new float[frames];
            for (int k = 0; k < frames; k++) {
                w.weather.state = Weather.RAIN;
                if ((k & 1) == 0) w.step();
                long c0 = mx.getCurrentThreadCpuTime();
                view.draw(g, cam, 0.016f);
                times[k] = (mx.getCurrentThreadCpuTime() - c0) / 1e6f;
            }
            view.prof = null;
            long painted = view.map.paintNs + (view.np != null ? view.np.paintNs : 0) - paint0;
            if (out != null) {
                // the last frame timed, as it was drawn
                new File(out).mkdirs();
                ImageIO.write(img, "png", new File(out, "street_" + zoom + ".png"));
            }
            java.util.Arrays.sort(times);
            float med = times[frames / 2];
            allMed += med;
            System.out.printf("zoom %.1f: median %.2f ms, p95 %.2f ms  (on screen: %d people drawn)%n", zoom, med, times[frames * 95 / 100], w.e.live);
            StringBuilder sb = new StringBuilder("   ");
            for (int p = 0; p < prof.length; p++) sb.append(String.format(" %s %.2f", WorldView.PROF_NAMES[p], prof[p] / 1e6 / frames));
            System.out.println(sb);
            System.out.printf("    ground pictures painted: %.2f ms a frame%n", painted / 1e6 / frames);
            System.out.println("    " + view.spriteStats());
            // what a phone's canvas would be asked to do: the drawing calls of a few frames
            CountingGfx cg = new CountingGfx(g);
            for (int k = 0; k < 5; k++) view.draw(cg, cam, 0.016f);
            System.out.println("    " + cg.summary(5));
            if (Boolean.getBoolean("zcs2.calls")) {
                // -Dzcs2.calls=true: the costliest drawing calls, by the line that made them
                TimingGfx tg = TimingGfx.wrap(g);
                Gfx pg = tg.gfx();
                for (int k = 0; k < 10; k++) view.draw(pg, cam, 0.016f);
                System.out.print(tg.top(30, 10));
            }
            sb = new StringBuilder("    modules:");
            for (int m = 0; m < w.modules.size(); m++) {
                long t1 = System.nanoTime();
                for (int k = 0; k < 10; k++) w.modules.get(m).draw(g, cam, view);
                float ms = (System.nanoTime() - t1) / 1e7f;
                if (ms > 0.3f) sb.append(String.format(" %s %.2f", w.modules.get(m).getClass().getSimpleName(), ms));
            }
            System.out.println(sb);
        }
        System.out.printf("sum of medians %.2f ms%n", allMed);
        w.shutdown();
        System.exit(0);
    }

    static void setCam(World w, Camera cam) {
        w.camX0 = cam.x0(); w.camY0 = cam.y0(); w.camX1 = cam.x1(); w.camY1 = cam.y1();
        w.camDetail = true;
    }
}
