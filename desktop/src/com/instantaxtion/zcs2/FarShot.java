package com.instantaxtion.zcs2;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * The far view of real-scale games (country, region and district zooms) on Coast, Archipelago, Desert and Frozen
 * North, calm (a sandbox at its first hour) and mid-outbreak ("evacuate", a game day and a half on), with the median
 * frame time at each zoom.
 *   java ... FarShot outDir [presets, e.g. 0,5,6,8] [hours of outbreak] [zooms]
 */
public final class FarShot {
    static int W = 720, H = 1600;
    static float density = 1.85f;

    public static void main(String[] a) throws Exception {
        File out = new File(a.length > 0 ? a[0] : "build/farshot");
        out.mkdirs();
        String[] ps = (a.length > 1 ? a[1] : "0,5,6,8").split(",");
        float hours = a.length > 2 ? Float.parseFloat(a[2]) : 30;
        String[] zs = (a.length > 3 ? a[3] : "0.0022,0.006,0.015,0.04,0.1").split(",");
        boolean calmOnly = System.getenv("CALM") != null, outOnly = System.getenv("OUTBREAK") != null;
        Content c = Content.load(new java.io.FileInputStream("assets/content.ini"));
        for (String p : ps) {
            int preset = Integer.parseInt(p.trim());
            String name = Data.presetName(preset).replace(' ', '_');
            for (int mode = 0; mode < 2; mode++) {
                if (mode == 0 && outOnly || mode == 1 && calmOnly) continue;
                long t0 = System.currentTimeMillis();
                World w = Setup.newGame(c, 20480, preset, 3, c.scenario(mode == 0 ? "sandbox" : System.getenv("SCEN") != null ? System.getenv("SCEN") : "retake"), 2);
                if (mode == 1) {
                    w.strategic = true;
                    double end = w.time + hours * 60;
                    while (w.time < end) w.step();
                    if (w.strat.hordes.isEmpty()) {
                        // hordes on the march, as a player paints them, then an hour for them to get going
                        float[] f = focus(w, true);
                        Actions.horde(w, f[0] + 6 * Nation.KM * 16, f[1] + 3 * Nation.KM * 16, 9000);
                        Actions.horde(w, f[0] - 8 * Nation.KM * 16, f[1] - 5 * Nation.KM * 16, 2500);
                        end = w.time + 60;
                        while (w.time < end) w.step();
                    }
                    w.strategic = false;
                } else {
                    // a calm day at 14:00
                    w.strategic = true;
                    while (w.hour() < 14 && w.hour() > 5) w.step();
                    w.strategic = false;
                }
                System.out.printf("%s %s ready in %d ms, %s, %d hordes%n", name, mode == 0 ? "calm" : "outbreak", System.currentTimeMillis() - t0, w.clock(), w.strat.hordes.size());
                float[] focus = focus(w, mode == 1);
                DesktopPlatform pf = new DesktopPlatform(new File(System.getProperty("java.io.tmpdir"), "farshot"));
                pf.density = density;
                WorldView view = new WorldView(w, pf);
                Camera cam = new Camera();
                cam.dp = density;
                cam.setScreen(W, H, w.r.px());
                for (String zt : zs) {
                    float z = Float.parseFloat(zt);
                    boolean whole = z <= cam.minZoom * 1.05f;
                    cam.cx = whole ? w.r.px() / 2f : focus[0];
                    cam.cy = whole ? w.r.px() / 2f : focus[1];
                    cam.zoom = Math.max(cam.minZoom, z);
                    cam.update(0, w.r.px());
                    BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                    for (int k = 0; k < 60; k++) {
                        Graphics2D g = img.createGraphics();
                        view.draw(new DesktopGfx(g, W, H), cam, 0.016f);
                        g.dispose();
                        if (w.r.cache != null && k < 50) w.r.cache.drain();
                    }
                    double[] t = new double[System.getenv("PERF") != null ? 61 : 15];
                    for (int k = 0; k < t.length; k++) {
                        Graphics2D g = img.createGraphics();
                        long f0 = System.nanoTime();
                        view.draw(new DesktopGfx(g, W, H), cam, 0.016f);
                        t[k] = (System.nanoTime() - f0) / 1e6;
                        g.dispose();
                    }
                    java.util.Arrays.sort(t);
                    File f = new File(out, name + "_" + (mode == 0 ? "calm" : "outbreak") + "_" + zt + ".png");
                    ImageIO.write(img, "png", f);
                    System.out.printf("  zoom %-7s %6.1f ms  %s%n", zt, t[t.length / 2], f.getPath());
                }
                w.shutdown();
            }
        }
    }

    /** Where to look: the capital when calm; the biggest horde (or the most dead) mid-outbreak. */
    static float[] focus(World w, boolean outbreak) {
        Region.Settlement cap = null;
        for (Region.Settlement s : w.r.settlements) if (s.capital) cap = s;
        float[] f = {cap.cx * 16f, cap.cy * 16f};
        if (!outbreak) return f;
        int best = 0;
        for (Region.Settlement s : w.r.settlements) {
            int z = w.stats.zBySettlement[s.id];
            if (z > best) {
                best = z;
                f[0] = s.cx * 16f;
                f[1] = s.cy * 16f;
            }
        }
        return f;
    }
}
