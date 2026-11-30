package com.instantaxtion.zcs2.v2;

import java.awt.image.BufferedImage;
import java.io.File;

/** Drives the game on a desktop like a finger would: draws frames off screen, taps buttons by what they do, drags. */
final class Driver {
    final DesktopPlatform pf;
    final Game game;
    final int w, h;
    final BufferedImage img;

    Driver(int w, int h, float density) {
        this(w, h, density, new DesktopPlatform(null));
    }

    Driver(int w, int h, float density, DesktopPlatform platform) {
        this.w = w;
        this.h = h;
        pf = platform;
        pf.density = density;
        // the first-stage tour is tested on its own; everywhere else it's been seen
        if (pf.pref("tutorial", null) == null) pf.setPref("tutorial", "done");
        // Campaigns opens the list (the world map has tests of its own)
        if (pf.pref("campaigns.view", null) == null) pf.setPref("campaigns.view", "list");
        game = new Game(pf);
        img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }

    void frame(float dt) {
        java.awt.Graphics2D g2 = img.createGraphics();
        game.frame(new DesktopGfx(g2, w, h), dt);
        g2.dispose();
    }

    /** Frames until the loading screen is gone. */
    void settle() {
        for (int k = 0; k < 6; k++) frame(1 / 60f);
        long until = System.nanoTime() + 90_000_000_000L;
        while (game.screen == Game.S_LOADING && System.nanoTime() < until) {
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            frame(1 / 60f);
        }
        if (game.play != null) game.play.view.allTilesNow = true;
        game.skipAnimations();
        frame(1 / 60f);
    }

    /** Taps the button with this action (and arg, if >= 0); false if none is on screen. */
    boolean tap(int id, int arg) {
        Ui ui = game.ui;
        for (int k = ui.count() - 1; k >= 0; k--) {
            if (ui.idAt(k) != id || (arg >= 0 && ui.argAt(k) != arg)) continue;
            float[] r = ui.rect(k);
            tapAt(r[0] + r[2] / 2, r[1] + r[3] / 2);
            return true;
        }
        return false;
    }

    void mustTap(int id, int arg) {
        if (!tap(id, arg)) throw new AssertionError("no button " + id + "/" + arg + " on screen " + game.screenName());
    }

    void tapAt(float x, float y) {
        game.touch(Game.DOWN, 0, x, y);
        game.touch(Game.UP, 0, x, y);
        settle();
    }

    /** Taps the map at a place in the town (meters). */
    void tapWorld(float wx, float wy) {
        MapView v = game.play.view;
        tapAt(v.sx(wx), v.sy(wy));
    }

    /** A finger dragged through these town points (meters), with a few moves between each. */
    void dragWorld(float[] pts) {
        MapView v = game.play.view;
        game.touch(Game.DOWN, 0, v.sx(pts[0]), v.sy(pts[1]));
        for (int k = 2; k < pts.length; k += 2) {
            float ax = pts[k - 2], ay = pts[k - 1], bx = pts[k], by = pts[k + 1];
            for (int s = 1; s <= 6; s++) {
                float t = s / 6f;
                game.touch(Game.MOVE, 0, v.sx(ax + (bx - ax) * t), v.sy(ay + (by - ay) * t));
            }
        }
        game.touch(Game.UP, 0, v.sx(pts[pts.length - 2]), v.sy(pts[pts.length - 1]));
        settle();
    }

    /** Shows the town around a point at a zoom where a drag of this many meters fits on screen. */
    void look(float x, float y, float spanM) {
        MapView v = game.play.view;
        v.cx = x;
        v.cy = y;
        v.zoom = Math.min(MapView.MAX_ZOOM, Math.max(v.minZoom(), (w * 0.8f) / Math.max(40, spanM)));
        v.clamp();
        frame(1 / 60f);
    }

    /** Draws a square haven round (x, y), r meters out, through the screen (the tool, then a lasso). */
    void haven(float x, float y, float r) {
        look(x, y, r * 2.4f);
        if (game.play.tab != 0) mustTap(Play.A_TAB, 0);
        if (game.play.tool != Play.T_HAVEN) mustTap(Play.A_TOOL, Play.T_HAVEN);
        dragWorld(new float[]{x - r, y - r, x + r, y - r, x + r, y + r, x - r, y + r, x - r, y - r + 4});
    }

    /** Taps a tool by its number (switching tabs as needed). */
    void tool(int t) {
        Play p = game.play;
        if ((p.selB >= 0 || p.selHaven >= 0 || p.selWall >= 0) && p.tool < 0) mustTap(Play.A_CLOSE, 0);
        int tab = 0;
        for (int k = 0; k < Play.TABS.length; k++) for (int u : Play.TABS[k]) if (u == t) tab = k;
        if (game.play.tab != tab) mustTap(Play.A_TAB, tab);
        if (game.play.tool != t) mustTap(Play.A_TOOL, t);
    }

    /** A unit of this kind on building b, through the screen. */
    void unit(int kind, int b) {
        Town t = game.play.town;
        look(t.bCx[b], t.bCy[b], 200);
        tool(Play.T_UNIT + kind);
        tapWorld(t.bCx[b], t.bCy[b]);
    }

    /** Runs the game for so many real seconds without drawing (the simulation at the chosen speed). */
    void run(float seconds) {
        float dt = 1 / 30f;
        for (float t = 0; t < seconds && game.screen == Game.S_PLAY; t += dt) game.play.update(dt);
        for (int k = 0; k < 10 && game.screen == Game.S_PLAY; k++) frame(dt);
        settle();
    }

    void shot(File dir, String name) throws java.io.IOException {
        game.skipAnimations();
        game.clearToast();
        shotNow(dir, name);
    }

    void shotNow(File dir, String name) throws java.io.IOException {
        frame(1 / 60f);
        dir.mkdirs();
        javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
    }
}
