package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import javax.imageio.ImageIO;

/**
 * Art review pictures and the street-zoom frame-time probe.
 *   java ... ArtShot outDir prefix       pictures: close/mid/far, day/night, a fight, traffic, the army, fire, a showcase
 *   java ... ArtShot perf                frame time at street zoom with 2,000 dead and 200 vehicles in view
 */
public final class ArtShot {
    static final int W = 900, H = 640;

    public static void main(String[] a) throws Exception {
        if (a.length > 0 && a[0].equals("perf")) { perf(); return; }
        String out = a.length > 0 ? a[0] : "build/art";
        String pre = a.length > 1 ? a[1] : "";
        new File(out).mkdirs();
        grid(out, pre, 3.2f, false);
        grid(out, pre, 3.2f, true);
        grid(out, pre, 0.7f, false);
        if (a.length > 2 && a[2].equals("grid")) return;
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        // the showcase: every vehicle and every kind of person, side by side, the world held still
        {
            World w = Setup.newGame(c, 1024, RegionGen.COAST, 7, c.scenario("lab_leak"), 4);
            WorldView view = new WorldView(w, new DesktopPlatform(new File("build/desktop")));
            float ox = Setup.originX, oy = Setup.originY;
            int n = 0;
            for (Content.VType t : c.vtypes) {
                if (t.id.equals("destroyer")) continue;
                float x = ox - 260 + (n % 6) * 90, y = oy - 120 + (n / 6) * 60;
                int v = w.veh.add(t, x, y, -0.35f + 0.12f * n, -1);
                w.veh.x[v] = x; w.veh.y[v] = y;
                w.veh.state[v] = t.flies ? Vehicles.V_FLY : Vehicles.V_ARRIVED;
                if (t.flies) w.veh.alt[v] = 1;
                if (t.siren) w.veh.siren[v] = true;
                n++;
            }
            for (int k = 0; k < 4; k++) {
                float x = ox - 260 + ((n + k) % 6) * 90, y = oy - 120 + ((n + k) / 6) * 60;
                int v = w.veh.add(c.vtype("car"), x, y, 0.4f * k, -1);
                w.veh.x[v] = x; w.veh.y[v] = y;
                w.veh.role[v] = Vehicles.R_LIFE;
                w.veh.state[v] = Vehicles.V_ARRIVED;
            }
            int v = w.veh.add(c.vtype("patrol_car"), ox + 280, oy + 120, 2.5f, -1);
            w.veh.x[v] = ox + 280; w.veh.y[v] = oy + 120;
            w.veh.state[v] = Vehicles.V_WRECK;
            int k = 0;
            for (Content.Unit u : c.units) {
                if (u.id.equals("drone")) continue;
                int e = w.spawnUnit(u, ox - 260 + k * 22, oy + 150);
                if (e >= 0) w.e.face[e] = (float) (Math.PI / 2);
                k++;
            }
            for (Content.ZType z : c.ztypes) {
                int e = w.spawnZombie(ox - 260 + k * 22, oy + 150, z);
                if (e >= 0) w.e.face[e] = (float) (Math.PI / 2);
                k++;
            }
            shot(w, view, ox + 20, oy + 20, 1.5f, out, pre + "showcase");
            shot(w, view, ox, oy, 0.5f, out, pre + "showcase_mid");
            shot(w, view, ox - 140, oy + 150, 3.2f, out, pre + "people_close");
            shot(w, view, ox + 140, oy + 150, 3.2f, out, pre + "people_close2");
            w.time = (23 - World.START_HOUR) * 60;
            shot(w, view, ox + 20, oy + 20, 1.5f, out, pre + "showcase_night");
            w.shutdown();
        }
        // the city running: close, mid and far, day and night, traffic
        World w = Setup.newGame(c, 1024, RegionGen.COAST, 7, c.scenario("lab_leak"), 4);
        WorldView view = new WorldView(w, new DesktopPlatform(new File("build/desktop")));
        float ox = Setup.originX, oy = Setup.originY;
        Tools.paintZombies(w, ox + 150, oy, 300, 250, -1);
        step(w, ox, oy, 900);
        shot(w, view, ox, oy, 1.8f, out, pre + "day_close");
        shot(w, view, ox, oy, 0.6f, out, pre + "day_mid");
        shot(w, view, ox, oy, 0.15f, out, pre + "day_far");
        // the army in a fight, a fire
        Tools.placeVehicle(w, "tank", ox + 60, oy + 40);
        Tools.placeVehicle(w, "apc", ox - 60, oy + 40);
        Tools.placeVehicle(w, "humvee", ox, oy - 60);
        Tools.placeSquad(w, "rifleman", 6, ox, oy);
        Tools.placeSquad(w, "swat", 4, ox + 30, oy - 20);
        Tools.paintZombies(w, ox + 120, oy + 20, 200, 120, -1);
        for (int b = 0; b < w.r.bCount; b++) {
            float bx = (w.r.bx[b] + w.r.bw[b] / 2f) * 16, by = (w.r.by[b] + w.r.bh[b] / 2f) * 16;
            if (Math.abs(bx - ox + 150) < 200 && Math.abs(by - oy) < 150) w.fires.ignite(b, 1);
        }
        step(w, ox, oy, 120);
        shot(w, view, ox, oy, 1.4f, out, pre + "fight_close");
        shot(w, view, ox + 60, oy + 20, 3.2f, out, pre + "fight_closest");
        shot(w, view, ox - 120, oy, 1.0f, out, pre + "fire");
        shot(w, view, ox, oy, 0.6f, out, pre + "fight_mid");
        w.time = (23 - World.START_HOUR) * 60 + w.time % 60;
        step(w, ox, oy, 30);
        shot(w, view, ox, oy, 1.4f, out, pre + "night_close");
        shot(w, view, ox, oy, 0.6f, out, pre + "night_mid");
        w.weather.state = Weather.RAIN;
        shot(w, view, ox, oy, 1.4f, out, pre + "night_rain");
        w.shutdown();
    }

    /** Every vehicle style side by side on asphalt, drawn straight by VehicleArt at a scale (px per world px). */
    static void grid(String out, String pre, float k, boolean wrecks) throws Exception {
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        String[] ids = {"car", "car", "car", "car", "car", "patrol_car", "patrol_car", "patrol_car", "swat_van", "riot_van", "ambulance",
                "fire_engine", "bus", "army_truck", "supply_truck", "humvee", "apc", "tank", "police_heli", "gunship", "transport_heli", "jet", "transport_plane"};
        int[] civ = {VehicleArt.SEDAN, VehicleArt.HATCH, VehicleArt.SUV, VehicleArt.PICKUP, VehicleArt.VAN};
        int[] cols = {0xFFC23B22, 0xFF3D6FA8, 0xFF16181B, 0xFFE8E8E6, 0xFF2E5E3A};
        int cols_n = 6, cellW = (int) (60 * k), cellH = (int) (34 * k);
        int iw = cols_n * cellW, ih = ((ids.length + cols_n - 1) / cols_n) * cellH;
        BufferedImage img = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), iw, ih);
        g.color(0xFF505357);
        g.fillRect(0, 0, iw, ih);
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 4000; i++) {
            g.color(r.nextBoolean() ? 0x10FFFFFF : 0x14000000);
            g.fillRect(r.nextInt(iw), r.nextInt(ih), 2, 2);
        }
        DesktopPlatform pf = new DesktopPlatform(new File("build/desktop"));
        GImage soft = pf.newImage(64, 64);
        int[] px = new int[64 * 64];
        for (int y = 0; y < 64; y++)
            for (int x = 0; x < 64; x++) {
                float dx = (x + 0.5f - 32) / 32, dy = (y + 0.5f - 32) / 32, d = (float) Math.sqrt(dx * dx + dy * dy);
                px[y * 64 + x] = ((int) ((d >= 1 ? 0 : Math.pow(1 - d, 1.2)) * 255) << 24);
            }
        soft.setPixels(px, 64, 64);
        VehicleArt art = new VehicleArt();
        art.time = 0.05f;
        for (int i = 0; i < ids.length; i++) {
            Content.VType t = c.vtype(ids[i]);
            int style = VehicleArt.style(t.id), variant = 0, col = t.color;
            float lf = 1, wf = 1;
            if (i < 5) {
                style = civ[i];
                col = cols[i];
                lf = VehicleArt.lengthOf(style);
                wf = VehicleArt.widthOf(style);
            }
            if (i == 6) variant = VehicleArt.V_K9;
            if (i == 7) variant = VehicleArt.V_TRAFFIC;
            float L = t.length * k * lf, W = t.width * k * wf;
            if (style == VehicleArt.PLANE) { L *= 0.5f; W *= 0.5f; }
            float cx = (i % cols_n + 0.5f) * cellW, cy = (i / cols_n + 0.5f) * cellH;
            boolean air = VehicleArt.aircraft(style);
            float lift = air ? 10 * k : L * 0.05f + 1;
            g.save();
            g.translate(cx + lift, cy + lift * (air ? 1.3f : 1.6f));
            g.rotate(-0.2f);
            art.shadow(g, soft, style, L, W);
            g.restore();
            g.save();
            g.translate(cx, cy);
            g.rotate(-0.2f);
            art.draw(g, style, variant, col, t.stripe, L, W, wrecks, t.siren && !wrecks, style == VehicleArt.TANK || style == VehicleArt.APC ? 0.8f : style == VehicleArt.HUMVEE ? -0.6f : 0, 0, L >= 18);
            g.restore();
        }
        String name = pre + "grid_" + (wrecks ? "wrecks" : k > 2 ? "close" : "mid");
        ImageIO.write(img, "png", new File(out, name + ".png"));
        System.out.println(out + "/" + name + ".png");
    }

    static void step(World w,float cx, float cy, int n) {
        Camera cam = new Camera();
        cam.setScreen(W, H, w.r.px());
        cam.cx = cx; cam.cy = cy; cam.zoom = 1;
        cam.update(0, w.r.px());
        for (int s = 0; s < n; s++) {
            w.camX0 = cam.x0(); w.camY0 = cam.y0(); w.camX1 = cam.x1(); w.camY1 = cam.y1(); w.camDetail = true;
            w.step();
        }
    }

    static void shot(World w, WorldView view, float cx, float cy, float z, String out, String name) throws Exception {
        Camera cam = new Camera();
        cam.setScreen(W, H, w.r.px());
        cam.zoom = z; cam.cx = cx; cam.cy = cy;
        cam.update(0, w.r.px());
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), W, H);
        for (int k = 0; k < 40; k++) view.draw(g, cam, 0.03f);
        ImageIO.write(img, "png", new File(out, name + ".png"));
        System.out.println(out + "/" + name + ".png");
    }

    static void perf() throws Exception {
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        World w = Setup.newGame(c, 1024, RegionGen.COAST, 7, c.scenario("lab_leak"), 4);
        WorldView view = new WorldView(w, new DesktopPlatform(new File("build/desktop")));
        float ox = Setup.originX, oy = Setup.originY;
        int pw = 1600, ph = 1000;
        Camera cam = new Camera();
        cam.setScreen(pw, ph, w.r.px());
        cam.zoom = 1.0f; cam.cx = ox; cam.cy = oy;
        cam.update(0, w.r.px());
        java.util.Random rnd = new java.util.Random(5);
        for (int i = 0; i < 2000; i++) w.spawnZombie(ox + (rnd.nextFloat() - 0.5f) * 1500, oy + (rnd.nextFloat() - 0.5f) * 950, c.ztypes.get(0));
        String[] ids = {"car", "patrol_car", "army_truck", "tank", "bus", "ambulance", "humvee", "apc", "fire_engine", "swat_van"};
        for (int i = 0; i < 200; i++) {
            Content.VType t = c.vtype(ids[i % ids.length]);
            float x = ox + (rnd.nextFloat() - 0.5f) * 1500, y = oy + (rnd.nextFloat() - 0.5f) * 950;
            int v = w.veh.add(t, x, y, rnd.nextFloat() * 6.28f, -1);
            w.veh.x[v] = x; w.veh.y[v] = y;
            w.veh.state[v] = Vehicles.V_DRIVE;
            if (t.siren) w.veh.siren[v] = (i & 1) == 0;
        }
        BufferedImage img = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), pw, ph);
        for (int k = 0; k < 60; k++) view.draw(g, cam, 0.03f);
        for (int pass = 0; pass < 2; pass++) {
            float[] times = new float[150];
            for (int k = 0; k < times.length; k++) {
                java.lang.management.ThreadMXBean mx = java.lang.management.ManagementFactory.getThreadMXBean();
                long t0 = mx.getCurrentThreadCpuTime();
                view.draw(g, cam, 0.016f);
                times[k] = (mx.getCurrentThreadCpuTime() - t0) / 1e6f;
            }
            java.util.Arrays.sort(times);
            float sum = 0;
            for (float t : times) sum += t;
            System.out.printf("pass %d (thread cpu): mean %.2f ms, median %.2f ms, p90 %.2f ms%n", pass, sum / times.length, times[times.length / 2], times[times.length * 9 / 10]);
        }
        ImageIO.write(img, "png", new File("build/perf.png"));
        w.shutdown();
    }
}
