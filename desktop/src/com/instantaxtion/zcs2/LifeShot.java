package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import javax.imageio.ImageIO;

/**
 * Close-up frames of an outbreak's first minute, for watching how individual people and the dead behave: the dead
 * painted a little way off a street of ordinary life, the camera close in, a frame every few seconds.
 *   java -cp build/test com.instantaxtion.zcs2.LifeShot [outDir] [seed]
 */
public final class LifeShot {
    public static void main(String[] a) throws Exception {
        String out = a.length > 0 ? a[0] : "build/lifeshots";
        long seed = a.length > 1 ? Long.parseLong(a[1]) : 21;
        new File(out).mkdirs();
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        World w = Setup.newGame(c, 1024, RegionGen.COAST, seed, c.scenario("sandbox"), 2);
        DesktopPlatform pf = new DesktopPlatform(new File("build/desktop"));
        WorldView view = new WorldView(w, pf);
        Camera cam = new Camera();
        int W = 720, H = 1000;
        cam.setScreen(W, H, w.r.px());
        Region.Settlement cap = w.r.city();
        float ox = cap.cx * 16f, oy = cap.cy * 16f;
        cam.cx = ox;
        cam.cy = oy;
        cam.zoom = 1.5f;
        cam.update(0, w.r.px());
        int[] at = {3, 12, 20, 28, 40, 60, 90};
        int shot = 0;
        for (int s = 1; shot < at.length; s++) {
            w.camX0 = cam.x0() - 300; w.camY0 = cam.y0() - 300; w.camX1 = cam.x1() + 300; w.camY1 = cam.y1() + 300; w.camDetail = true;
            w.step();
            if (s == 20 * 2) Tools.paintZombies(w, ox + 200, oy, 250, 120, -1);
            if (s == at[shot] * 20) {
                BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                DesktopGfx g = new DesktopGfx(img.createGraphics(), W, H);
                for (int k = 0; k < 6; k++) view.draw(g, cam, 0.05f);
                ImageIO.write(img, "png", new File(out, String.format("t%03d.png", at[shot])));
                // and close in on whoever is nearest the dead (the figures' poses show from here)
                Camera close = new Camera();
                close.setScreen(W / 2, H / 2, w.r.px());
                float[] p = action(w, ox, oy);
                close.cx = p[0];
                close.cy = p[1];
                close.zoom = 3.2f; // (the game's closest)
                close.update(0, w.r.px());
                BufferedImage ci = new BufferedImage(W / 2, H / 2, BufferedImage.TYPE_INT_RGB);
                DesktopGfx cg = new DesktopGfx(ci.createGraphics(), W / 2, H / 2);
                for (int k = 0; k < 4; k++) view.draw(cg, close, 0.05f);
                // (twice the size, pixel for pixel, to see the poses)
                BufferedImage big = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                big.createGraphics().drawImage(ci, 0, 0, W, H, null);
                ImageIO.write(big, "png", new File(out, String.format("t%03d-close.png", at[shot])));
                System.out.println(out + "/" + String.format("t%03d.png", at[shot]) + "  " + Poses.census(w));
                shot++;
            }
        }
        w.shutdown();
    }

    /** The pose to close in on first: the rarer and more telling first. */
    static final int[] PRIORITY = {Ents.PO_FREEZE, Ents.PO_KNEEL, Ents.PO_BANG, Ents.PO_SEARCH, Ents.PO_TWITCH, Ents.PO_ALERT, Ents.PO_WAVE,
            Ents.PO_FEED, Ents.PO_AIM, Ents.PO_HURT, Ents.PO_IDLE, Ents.PO_PANIC};

    /** The middle of the action: someone in view doing the most telling thing, or else the living nearest the dead. */
    static float[] action(World w, float ox, float oy) {
        Ents e = w.e;
        for (int want : PRIORITY)
            for (int i = 0; i < e.top; i++) {
                if (e.loc[i] != Ents.FREE || e.pose[i] != want) continue;
                if (e.x[i] < w.camX0 || e.x[i] > w.camX1 || e.y[i] < w.camY0 || e.y[i] > w.camY1) continue;
                return new float[]{e.x[i], e.y[i]};
            }
        float best = Float.MAX_VALUE, bx = ox, by = oy;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] != Ents.CIV) continue;
            int z = w.sp.nearestZombie(e, e.x[i], e.y[i], 200);
            if (z < 0) continue;
            float zx = e.x[z] - e.x[i], zy = e.y[z] - e.y[i], d = zx * zx + zy * zy;
            if (d < best) {
                best = d;
                bx = (e.x[i] + e.x[z]) / 2;
                by = (e.y[i] + e.y[z]) / 2;
            }
        }
        return new float[]{bx, by};
    }
}
