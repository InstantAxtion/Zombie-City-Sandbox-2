package com.instantaxtion.zcs2.v2;

import java.awt.image.BufferedImage;
import java.io.File;

/** Drives the game on a desktop like a finger would: draws frames off screen, taps buttons by what they do. */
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
        // the first-time tour is tested on its own; everywhere else it's been seen
        if (pf.pref("tutorial", null) == null) pf.setPref("tutorial", "done");
        // Missions opens the list (the world map has tests of its own)
        if (pf.pref("missions.view", null) == null) pf.setPref("missions.view", "list");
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
        // a town loads on its own thread: wait for it (a minute at most)
        long until = System.nanoTime() + 60_000_000_000L;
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
        if (!tap(id, arg)) throw new AssertionError("no button " + id + "/" + arg + " on screen " + game.screen);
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

    /** A valid spot for a plan item near (x, y), searching outward. */
    float[] spot(int kind, float x, float y) {
        Play p = game.play;
        for (int r = 0; r < 600; r += 6)
            for (int a = 0; a < 16; a++) {
                float px = x + r * (float) Math.cos(a * Math.PI / 8), py = y + r * (float) Math.sin(a * Math.PI / 8);
                if (Plan.invalid(p.town, kind, px, py, p.plan.items, null, 0, p.pzX, p.pzY) == null) return new float[]{px, py};
            }
        throw new AssertionError("no spot for " + kind);
    }

    /** Places a plan item near (x, y) through the screen: picks the tool, zooms there, taps. */
    void place(int kind, float x, float y) {
        float[] s = spot(kind, x, y);
        MapView v = game.play.view;
        v.cx = s[0];
        v.cy = s[1];
        v.zoom = Math.max(v.zoom, 1.2f);
        v.clamp();
        frame(1 / 60f);
        if (game.play.tool != kind) mustTap(Play.A_TOOL, kind);
        tapWorld(s[0], s[1]);
    }

    /** Draws a fence through the screen: the tool, then its two ends. */
    void fence(float x0, float y0, float x1, float y1) {
        MapView v = game.play.view;
        v.cx = (x0 + x1) / 2;
        v.cy = (y0 + y1) / 2;
        v.zoom = Math.max(v.zoom, 1.5f);
        v.clamp();
        frame(1 / 60f);
        if (game.play.tool != Plan.FENCE) mustTap(Play.A_TOOL, Plan.FENCE);
        tapWorld(x0, y0);
        tapWorld(x1, y1);
    }

    /** Runs the game for so many real seconds without drawing (the simulation at the chosen speed). */
    void run(float seconds) {
        float dt = 1 / 30f;
        for (float t = 0; t < seconds && game.screen == Game.S_PLAY; t += dt) game.play.update(dt);
        // a few frames as the player would see them (toasts fade)
        for (int k = 0; k < 100 && game.screen == Game.S_PLAY; k++) frame(dt);
        settle();
    }

    /** A screenshot of the screen as it settles (every animation run to its end). */
    void shot(File dir, String name) throws java.io.IOException {
        game.skipAnimations();
        shotNow(dir, name);
    }

    /** A screenshot of this very moment (an animation part way through). */
    void shotNow(File dir, String name) throws java.io.IOException {
        frame(1 / 60f);
        dir.mkdirs();
        javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
    }
}
