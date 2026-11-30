package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import javax.imageio.ImageIO;

/**
 * A battle watched at normal speed, in full detail: the dead painted at the capital's edge and a horde walking in on
 * it, the camera on the fight, played for some game minutes at 1x. Prints the step and frame times (thread CPU),
 * the most people on screen, and what the battle did (phases, sandbags, waves, fall-backs, ammunition trucks), and
 * saves a picture every few game minutes.
 *   java -Xmx3g ... FrontProbe [map] [seed] [minutes] [dead] [horde] [outDir]
 */
public final class FrontProbe {
    static final int W = 1080, H = 2280;

    public static void main(String[] a) throws Exception {
        int map = a.length > 0 ? Integer.parseInt(a[0]) : 1536;
        long seed = a.length > 1 ? Long.parseLong(a[1]) : 7;
        float minutes = a.length > 2 ? Float.parseFloat(a[2]) : 10;
        int dead = a.length > 3 ? Integer.parseInt(a[3]) : 2500;
        int horde = a.length > 4 ? Integer.parseInt(a[4]) : 5000;
        String out = a.length > 5 ? a[5] : null;
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        if (System.getenv("BATTLE_OFF") != null) c.setRule("battleArc", 0);
        World w = Setup.newGame(c, map, RegionGen.COAST, seed, c.scenario("sandbox"), 2);
        // the capital's police station nearest its edge: the line
        Region.Settlement cap = w.r.city();
        Region.Facility st = null;
        float bd = -1;
        for (Region.Facility f : w.r.facilities) {
            if (f.kind != Region.F_POLICE || f.settlement != cap.id) continue;
            float d = (float) Math.hypot(f.x - cap.cx * 16f, f.y - cap.cy * 16f);
            if (d > bd) {
                bd = d;
                st = f;
            }
        }
        float ox = st != null ? st.x : cap.cx * 16f, oy = st != null ? st.y : cap.cy * 16f;
        float ux = ox - cap.cx * 16f, uy = oy - cap.cy * 16f, ul = (float) Math.hypot(ux, uy) + 0.01f;
        ux /= ul;
        uy /= ul;
        DesktopPlatform pf = new DesktopPlatform(new File("build/bench-data"));
        pf.density = 2.75f;
        Camera cam = new Camera();
        cam.dp = 2.75f;
        cam.setScreen(W, H, w.r.px());
        cam.cx = ox + ux * 300;
        cam.cy = oy + uy * 300;
        cam.zoom = 0.6f;
        cam.update(0, w.r.px());
        StreetBench.setCam(w, cam);
        for (int k = 0; k < 40; k++) w.step();
        Tools.paintZombies(w, ox + ux * 600, oy + uy * 600, dead, 350, -1);
        if (horde > 0) w.strat.addHorde(ox + ux * 3500, oy + uy * 3500, horde);
        WorldView view = new WorldView(w, pf);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), W, H);
        java.lang.management.ThreadMXBean mx = java.lang.management.ManagementFactory.getThreadMXBean();
        int steps = (int) (minutes * 60 * 20);
        float[] st1 = new float[steps];
        java.util.List<Float> frames = new java.util.ArrayList<Float>();
        int maxLive = 0, maxZ = 0, maxArmed = 0, convoys = 0, phaseSeen = 0;
        java.util.Set<String> said = new java.util.LinkedHashSet<String>();
        int defs0 = w.defs.list.size();
        for (int k = 0; k < steps; k++) {
            StreetBench.setCam(w, cam);
            long c0 = mx.getCurrentThreadCpuTime();
            w.step();
            st1[k] = (mx.getCurrentThreadCpuTime() - c0) / 1e6f;
            if (k % 10 == 0) {
                long f0 = mx.getCurrentThreadCpuTime();
                view.draw(g, cam, 0.5f);
                frames.add((mx.getCurrentThreadCpuTime() - f0) / 1e6f);
            }
            if (k % 20 == 0) {
                int z = 0, arm = 0;
                for (int i = 0; i < w.e.top; i++) {
                    if (w.e.loc[i] != Ents.FREE) continue;
                    if (w.e.kind[i] == Ents.ZOMBIE) z++;
                    else if (w.e.kind[i] == Ents.COP || w.e.kind[i] == Ents.SOLDIER) arm++;
                }
                maxLive = Math.max(maxLive, w.e.live);
                maxZ = Math.max(maxZ, z);
                maxArmed = Math.max(maxArmed, arm);
                for (Logistics.Convoy cv : w.logistics.convoys) if (cv.alive && cv.ammo > 0) convoys = Math.max(convoys, 1);
                for (Battles.Battle b : w.battles.live) phaseSeen |= 1 << b.phase;
            }
            if (out != null && k % (20 * 120) == 0) {
                new File(out).mkdirs();
                ImageIO.write(img, "png", new File(out, "front_" + (k / 1200) + "min.png"));
            }
        }
        for (News.Item it : w.news.log) if (it.text.contains("line") || it.text.contains("surge") || it.text.contains("contact") || it.text.contains("falls back") || it.text.contains("Reinforce") || it.text.contains("fighting") || it.text.contains("ammunition")) said.add(it.text);
        float[] sorted = st1.clone();
        java.util.Arrays.sort(sorted);
        float[] fr = new float[frames.size()];
        for (int k = 0; k < fr.length; k++) fr[k] = frames.get(k);
        java.util.Arrays.sort(fr);
        double mean = 0;
        for (float v : st1) mean += v;
        mean /= steps;
        StringBuilder ph = new StringBuilder();
        for (int p = 0; p < Battles.PHASES.length; p++) if ((phaseSeen & (1 << p)) != 0) ph.append(ph.length() > 0 ? ", " : "").append(Battles.PHASES[p]);
        int waves = 0, fb = 0;
        for (Battles.Battle b : w.battles.live) { waves += b.waves; fb += b.fallbacks; }
        for (Battles.Battle b : w.battles.done) { waves += b.waves; fb += b.fallbacks; }
        System.out.printf("seed %d, %.0f real minutes at 1x (as many game hours): step mean %.2f ms, p95 %.2f ms, worst %.1f ms; frame median %.2f ms, p95 %.2f ms%n", seed, minutes, mean,
                sorted[steps * 95 / 100], sorted[steps - 1], fr[fr.length / 2], fr[fr.length * 95 / 100]);
        System.out.printf("  most on the map %d (dead %d, armed %d); phases seen: %s; sandbags/wire put up %d; waves %d; fall-backs %d; ammo convoy seen %s%n",
                maxLive, maxZ, maxArmed, ph, w.defs.list.size() - defs0, waves, fb, convoys > 0);
        for (String s : said) System.out.println("  radio: " + s);
    }
}
