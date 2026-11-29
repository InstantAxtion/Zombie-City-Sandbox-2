package com.instantaxtion.zcs2;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Pictures of the boats of an island country in a real game: a ferry at its terminal and under way, the crossings
 * from the country view, the coast guard's blockade, people fleeing by boat, and the same at night.
 *   java ... BoatShot outDir [preset] [seed]
 */
public final class BoatShot {
    static int W = 540, H = 1000;
    static float density = 1.4f;
    static File out;

    public static void main(String[] a) throws Exception {
        out = new File(a.length > 0 ? a[0] : "build/boats");
        out.mkdirs();
        int preset = a.length > 1 ? Integer.parseInt(a[1]) : 5;
        long seed = a.length > 2 ? Long.parseLong(a[2]) : 1;
        Content c = Content.load(new java.io.FileInputStream("assets/content.ini"));
        World w = Setup.newGame(c, 20480, preset, seed, c.scenario("sandbox"), 2);
        Ferries fe = w.ferries;
        System.out.println(fe.count() + " ferries, " + fe.boats.size() + " small boats, " + w.r.nation.marinas.size() + " marinas, " + fe.cutters.size() + " cutters");
        String p = Data.presetName(preset).replace(' ', '_') + "_" + seed + "_";
        float mid = w.r.px() / 2f;
        shot(w, p + "1_country", mid, mid, 0);
        // a ferry at its terminal: wait for one to tie up
        int f = 0;
        for (int k = 0; k < 4000 && fe.phase[f] != Ferries.DOCKED; k++) step(w, fe.position(f));
        for (int k = 0; k < 4000 && fe.phase[f] == Ferries.DOCKED; k++) step(w, fe.position(f));
        for (int k = 0; k < 4000 && fe.phase[f] != Ferries.DOCKED; k++) step(w, fe.position(f));
        for (int k = 0; k < 300; k++) step(w, fe.position(f)); // (the queue builds and boarding starts)
        float[] q = fe.position(f);
        shot(w, p + "2_ferry_docked_street", q[0], q[1], 0.35f);
        shot(w, p + "3_ferry_docked_town", q[0], q[1], 0.1f);
        for (int k = 0; k < 4000 && fe.phase[f] != Ferries.SAILING; k++) step(w, fe.position(f));
        for (int k = 0; k < 300; k++) step(w, fe.position(f));
        q = fe.position(f);
        shot(w, p + "4_ferry_sailing_street", q[0], q[1], 0.25f);
        shot(w, p + "5_ferry_sailing_district", q[0], q[1], 0.04f);
        shot(w, p + "6_crossings_region", q[0], q[1], 0.008f);
        for (String line : fe.sheet(f)) System.out.println("  | " + line);
        // night
        w.strategic = true;
        while (w.daylight() > 0.2f) w.step();
        w.strategic = false;
        for (int k = 0; k < 1200 && fe.phase[f] != Ferries.SAILING; k++) step(w, fe.position(f));
        for (int k = 0; k < 200; k++) step(w, fe.position(f));
        q = fe.position(f);
        shot(w, p + "7_ferry_night", q[0], q[1], 0.25f);
        // the dead reach a harbour town: people take to the boats; the coast guard blockades
        float[] mr = null;
        for (float[] m : w.r.nation.marinas) {
            int st = (int) m[2];
            if (st != w.r.nation.ferries.get(f)[2] && st != w.r.nation.ferries.get(f)[3]) {
                mr = m;
                break;
            }
        }
        if (mr == null) mr = w.r.nation.marinas.get(0);
        int st = (int) mr[2];
        for (float[] o : w.r.nation.marinas) {
            Region.Settlement a2 = w.r.settlements.get(st), b2 = w.r.settlements.get((int) o[2]);
            System.out.println("  to " + b2.name + ": same land " + w.sec.sameLand(w.r.sectorOfPx(a2.cx * 16f, a2.cy * 16f), w.r.sectorOfPx(b2.cx * 16f, b2.cy * 16f))
                    + ", route " + (Sea.route(w.r.nation, mr[0], mr[1], o[0], o[1]) != null));
        }
        for (int s : w.sec.idx.bySettlement[st]) w.sec.zIn[w.sec.touch(s)] += 25;
        Actions.ferry(w, 0, Actions.FERRY_BLOCKADE, 1);
        for (int k = 0; k < 20 * 240; k++) step(w, mr);
 int[] states = new int[5];
        for (Ferries.Boat b : fe.boats) states[b.state]++;
        int z = 0;
        for (int s : w.sec.idx.bySettlement[st]) z += w.sec.zIn[s];
        System.out.println("  states " + java.util.Arrays.toString(states) + " dead in the town " + z);
        System.out.println("  boats fled " + fe.boatsFled + ", turned back " + fe.turnedBack + ", lost " + fe.boatsLost);
        float[] fl = null;
        for (Ferries.Boat b : fe.boats) if (b.state == Ferries.B_FLEEING) fl = fe.boatAt(b);
        if (fl == null) fl = mr;
        shot(w, p + "8_exodus", fl[0], fl[1], 0.03f);
        shot(w, p + "9_exodus_close", fl[0], fl[1], 0.18f);
        float[] cu = fe.cutters.get(0);
        shot(w, p + "10_blockade", cu[0], cu[1], 0.05f);
        shot(w, p + "11_blockade_close", cu[0], cu[1], 0.25f);
        w.shutdown();
    }

    static void step(World w, float[] at) {
        w.camX0 = at[0] - 500;
        w.camX1 = at[0] + 500;
        w.camY0 = at[1] - 900;
        w.camY1 = at[1] + 900;
        w.camDetail = false;
        w.step();
    }

    static void shot(World w, String name, float x, float y, float zoom) throws Exception {
        DesktopPlatform pf = new DesktopPlatform(new File(System.getProperty("java.io.tmpdir"), "boatshot"));
        pf.density = density;
        WorldView view = new WorldView(w, pf);
        Camera cam = new Camera();
        cam.dp = density;
        cam.setScreen(W, H, w.r.px());
        cam.cx = x;
        cam.cy = y;
        cam.zoom = Math.max(cam.minZoom, zoom);
        cam.update(0, w.r.px());
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), W, H);
        for (int k = 0; k < 40; k++) {
            if (w.r.cache != null) Thread.sleep(25);
            view.draw(g, cam, 0.05f);
        }
        File f = new File(out, name + ".png");
        ImageIO.write(img, "png", f);
        System.out.println("  shot " + f.getPath());
    }
}
