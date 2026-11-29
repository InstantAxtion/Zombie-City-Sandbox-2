package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import javax.imageio.ImageIO;

/**
 * A firefight and an air strike drawn frame by frame as the game plays them (the view sees every step, as on a
 * phone), saved at a few moments: for checking the feel of shots, blasts and bodies without a phone.
 *   java ... JuiceShot [out dir]
 */
public final class JuiceShot {
    public static void main(String[] a) throws Exception {
        String out = a.length > 0 ? a[0] : "build/juiceshots";
        new File(out).mkdirs();
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        World w = Setup.newGame(c, 1024, RegionGen.COAST, 7, c.scenario("lab_leak"), 4);
        DesktopPlatform pf = new DesktopPlatform(new File("build/desktop"));
        WorldView view = new WorldView(w, pf);
        Camera cam = new Camera();
        int W = 1080 / 2, H = 1400 / 2;
        cam.setScreen(W, H, w.r.px());
        float ox = Setup.originX, oy = Setup.originY;
        cam.cx = ox + 80;
        cam.cy = oy;
        cam.zoom = 0.9f;
        cam.update(0, w.r.px());
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        DesktopGfx g = new DesktopGfx(img.createGraphics(), W, H);
        for (int k = 0; k < 40; k++) view.draw(g, cam, 0.05f); // let the chunks paint
        Tools.paintZombies(w, ox + 160, oy, 120, 220, -1);
        Actions.squad(w, "rifleman", 8, ox - 120, oy);
        Actions.squad(w, "rifleman", 8, ox - 120, oy + 60);
        boolean struck = false;
        int strikeAt = -1;
        for (int step = 0; step < 1400; step++) {
            w.camX0 = cam.x0(); w.camY0 = cam.y0(); w.camX1 = cam.x1(); w.camY1 = cam.y1(); w.camDetail = true;
            w.step();
            view.draw(g, cam, World.DT);
            if (step == 60 || step == 140) ImageIO.write(img, "png", new File(out, "fight_" + step + ".png"));
            if (!struck && step == 200) {
                Tools.paintZombies(w, ox + 260, oy - 40, 200, 160, -1);
                struck = Actions.strike(w, ox + 260, oy - 40);
                System.out.println("strike called: " + struck);
            }
            if (struck && strikeAt < 0 && w.stats.airStrikes > 0) strikeAt = step;
            if (strikeAt >= 0 && (step == strikeAt + 3 || step == strikeAt + 12 || step == strikeAt + 60))
                ImageIO.write(img, "png", new File(out, "strike_" + (step - strikeAt) + ".png"));
            if (strikeAt >= 0 && step > strikeAt + 61) break;
        }
        System.out.println("strike landed at step " + strikeAt + "; images in " + out);
        w.shutdown();
    }
}
