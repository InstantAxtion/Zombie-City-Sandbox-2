package com.instantaxtion.zcs2.v2;

/**
 * How long a frame of the live game takes to build and draw on the desktop (Java2D, software: slower than a phone's
 * GPU at filling pixels, so this is the game's own cost plus a pessimistic draw), with 5,000 people, zoomed out
 * and in, and how many draw calls a frame makes.
 *   java -cp build/test com.instantaxtion.zcs2.v2.FrameBench
 */
public final class FrameBench {
    /** Draws nothing (but measures text like a real one would, roughly). */
    static final class NullGfx implements Gfx {
        final int w, h;

        NullGfx(int w, int h) {
            this.w = w;
            this.h = h;
        }

        public int width() { return w; }
        public int height() { return h; }
        public void color(int argb) { }
        public void fillRect(float x, float y, float ww, float hh) { }
        public void strokeRect(float x, float y, float ww, float hh, float lw) { }
        public void fillRoundRect(float x, float y, float ww, float hh, float r) { }
        public void strokeRoundRect(float x, float y, float ww, float hh, float r, float lw) { }
        public void line(float x1, float y1, float x2, float y2, float lw) { }
        public void polyline(float[] xy, int n, float lw) { }
        public void fillCircle(float cx, float cy, float r) { }
        public void strokeCircle(float cx, float cy, float r, float lw) { }
        public void fillPoly(float[] xy, int n) { }
        public void fillRings(float[] xy, int[] starts, int rings) { }
        public void dots(float[] xy, int n, float d) { }
        public void text(String s, float x, float y, float size, int align, boolean bold) { }
        public float textWidth(String s, float size, boolean bold) { return s.length() * size * 0.55f; }
        public void image(GImage img, float dx, float dy, float dw, float dh) { }
        public void save() { }
        public void restore() { }
        public void translate(float x, float y) { }
        public void scale(float s) { }
        public void clip(float x, float y, float ww, float hh) { }
    }

    public static void main(String[] args) throws Exception {
        Driver r = new Driver(1080, 2340, 2.75f);
        r.settle();
        Scenario sc = Tests.quick("Lindau", 3000, 5000, 21);
        sc.pzCount = 12;
        sc.timeLimit = 100000;
        Town t = sc.buildTown();
        Plan p = Tests.somePlan(t);
        r.game.play = new Play(r.game, sc, t, p, null);
        r.game.screen = Game.S_PLAY;
        r.frame(1 / 60f);
        r.game.play.start();
        r.game.play.speed = 4;
        r.game.play.view.allTilesNow = true;
        for (float zoom : new float[]{0, 1, 3}) {
            MapView v = r.game.play.view;
            if (zoom == 0) v.fit();
            else {
                v.zoom = zoom;
                v.cx = v.cy = t.sizeM() / 2;
                v.clamp();
            }
            for (int k = 0; k < 30; k++) r.frame(1 / 60f); // warm: tiles made, JIT
            v.allTilesNow = false;
            long calls0 = 0, t0 = System.nanoTime(), simNs = 0;
            int frames = 120;
            for (int k = 0; k < frames; k++) {
                java.awt.Graphics2D g2 = r.img.createGraphics();
                DesktopGfx g = new DesktopGfx(g2, r.w, r.h);
                long s0 = System.nanoTime();
                r.game.play.update(1 / 60f);
                simNs += System.nanoTime() - s0;
                r.game.ui.begin(g, 2.75f);
                r.game.play.draw(r.game.ui, g);
                calls0 += g.calls;
                g2.dispose();
            }
            double ms = (System.nanoTime() - t0) / 1e6 / frames;
            // the game's own side of a frame: the same frames into a Gfx that draws nothing
            NullGfx ng = new NullGfx(r.w, r.h);
            long n0 = System.nanoTime();
            for (int k = 0; k < frames; k++) {
                r.game.play.update(1 / 60f);
                r.game.ui.begin(ng, 2.75f);
                r.game.play.draw(r.game.ui, ng);
            }
            double own = (System.nanoTime() - n0) / 1e6 / frames;
            System.out.printf("zoom %s: %.2f ms a frame in Java2D; the game's own work %.2f ms (simulation at 4x %.2f ms); %d draw calls; %d people%n",
                    zoom == 0 ? "whole town" : zoom + " px/m", ms, own, simNs / 1e6 / frames, calls0 / frames,
                    r.game.play.sim.civs + r.game.play.sim.zombies + r.game.play.sim.units);
            v.allTilesNow = true;
        }
    }
}
