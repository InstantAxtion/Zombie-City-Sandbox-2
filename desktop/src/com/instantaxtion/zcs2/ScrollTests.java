package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;

/** The shared scroller and the lists that use it, driven by touch events over time on a desktop. */
final class ScrollTests {
    private ScrollTests() {
    }

    /** Drags the scroller like a finger: down at p0, moving by dy per sample every dt seconds, n samples, then up. */
    static void swipe(Scroller s, float p0, float step, int n, double dtTouch, double[] t) {
        s.down(p0, t[0]);
        float p = p0;
        // the first moves cross the slop (the caller's job in the game); here the drag begins at once
        s.beginDrag(p, t[0]);
        for (int k = 0; k < n; k++) {
            t[0] += dtTouch;
            p += step;
            s.drag(p, t[0]);
        }
        s.up(t[0]);
    }

    /** Runs frames at this rate until it stops (or a limit); returns the seconds it ran. */
    static float settle(Scroller s, float fps) {
        float t = 0;
        while ((s.moving() || s.dragging()) && t < 10) {
            s.update(1 / fps);
            t += 1 / fps;
        }
        return t;
    }

    static void define() {
        Tests.add("scroll: a fling coasts on after release and stops", new Tests.T() {
            public void run() {
                Scroller s = new Scroller();
                s.density(2);
                s.setMax(100000);
                s.set(0);
                double[] t = {1};
                swipe(s, 1000, -30, 8, 1 / 120.0, t); // 3600 px/s upwards
                float atRelease = s.pos;
                Tests.check(s.moving(), "no fling after a quick swipe");
                s.update(0.1f);
                Tests.check(s.pos > atRelease + 50, "the fling didn't carry on: " + atRelease + " -> " + s.pos);
                float secs = settle(s, 60);
                Tests.check(!s.moving() && secs < 6, "the fling never stopped (" + secs + " s)");
                float coast = s.pos - atRelease;
                // about as far as Android's OverScroller would coast at this speed and density
                float android = s.flingDistance(3600);
                Tests.check(Math.abs(coast - android) < android * 0.1f, "coasted " + coast + ", Android " + android);
                // a new touch stops a fling where it is
                swipe(s, 1000, -30, 8, 1 / 120.0, t);
                s.update(0.05f);
                float p = s.pos;
                Tests.check(s.down(500, t[0] + 0.05), "a touch during a fling didn't catch it");
                s.update(0.1f);
                Tests.check(s.pos == p, "the fling went on under the finger");
                // a slow drag that stops before lifting doesn't fling
                s.set(500);
                s.down(800, 10);
                s.beginDrag(800, 10);
                s.drag(700, 10.2);
                s.up(10.4);
                Tests.check(!s.moving(), "a drag that paused before lifting flung");
            }
        });
        Tests.add("scroll: the content follows the finger 1:1, stays in bounds and settles", new Tests.T() {
            public void run() {
                Scroller s = new Scroller();
                s.density(2);
                s.setMax(1000);
                s.set(400);
                s.down(500, 0);
                s.beginDrag(500, 0);
                s.drag(450, 0.016);
                Tests.check(Math.abs(s.pos - 450) < 0.01f, "not 1:1: " + s.pos);
                // pulled past the top: it stretches less than the finger, then springs back
                s.drag(1500, 0.032);
                Tests.check(s.pos < 0 && s.pos > -400, "rubber band: " + s.pos);
                s.drag(1500, 0.3);
                s.up(0.4);
                settle(s, 60);
                Tests.check(s.pos == 0, "didn't spring back to the top: " + s.pos);
                // a hard fling into the bottom overshoots a little and settles at the end
                double[] t = {1};
                s.set(300);
                swipe(s, 1000, -60, 6, 1 / 120.0, t);
                float most = s.pos;
                for (int k = 0; k < 600 && (s.moving()); k++) {
                    s.update(1 / 60f);
                    most = Math.max(most, s.pos);
                }
                Tests.check(most > 1000 && most < 1000 + 61 * 2 + 1, "overshoot " + (most - 1000));
                Tests.check(s.pos == 1000 && !s.moving(), "didn't settle at the end: " + s.pos);
                // a list that got shorter brings the offset back
                s.setMax(300);
                settle(s, 60);
                Tests.check(s.pos == 300, "offset past a shorter list: " + s.pos);
            }
        });
        Tests.add("scroll: the same fling goes the same distance at 30, 60 and 120 fps", new Tests.T() {
            public void run() {
                float[] dist = new float[3];
                float[] fps = {30, 60, 120};
                for (int r = 0; r < 3; r++) {
                    Scroller s = new Scroller();
                    s.density(2.5f);
                    s.setMax(100000);
                    s.set(1000);
                    double[] t = {5};
                    // the finger's samples come at the touch rate whatever the frame rate
                    swipe(s, 1500, -25, 10, 1 / 120.0, t);
                    float p0 = s.pos;
                    settle(s, fps[r]);
                    dist[r] = s.pos - p0;
                }
                for (int r = 1; r < 3; r++)
                    Tests.check(Math.abs(dist[r] - dist[0]) <= dist[0] * 0.05f, "distances " + dist[0] + " / " + dist[1] + " / " + dist[2]);
                // and into an end: the same place, the same settle
                for (int r = 0; r < 2; r++) {
                    Scroller s = new Scroller();
                    s.density(2.5f);
                    s.setMax(2000);
                    s.set(1500);
                    double[] t = {5};
                    swipe(s, 1500, -25, 10, 1 / 120.0, t);
                    settle(s, fps[r]);
                    Tests.check(s.pos == 2000, "into the end at " + fps[r] + " fps: " + s.pos);
                }
            }
        });
        Tests.add("scroll: the lists scroll with a fling, and a tap still picks", new Tests.T() {
            public void run() {
                java.io.File dir = new java.io.File("build/test-scroll");
                dir.mkdirs();
                DesktopPlatform pf = new DesktopPlatform(dir);
                pf.density = 1.5f;
                Game g = new Game(pf);
                g.fakeClock = 1;
                frames(g, 30);
                g.onButton("help");
                frames(g, 30);
                Tests.check(g.screen() == Game.S_HELP, "no help screen");
                // a quick swipe up: the page goes on after the finger lifts, then stops
                float x = 270, y = 900;
                g.touch(Game.DOWN, 0, x, y);
                for (int k = 1; k <= 8; k++) {
                    g.fakeClock += 1 / 120.0;
                    g.touch(Game.MOVE, 0, x, y - 40 * k);
                }
                g.touch(Game.UP, 0, x, y - 320);
                float atUp = g.mainScroll.pos;
                Tests.check(atUp > 250, "didn't follow the finger: " + atUp);
                frames(g, 6);
                Tests.check(g.mainScroll.pos > atUp + 50, "no momentum: " + atUp + " -> " + g.mainScroll.pos);
                for (int k = 0; k < 300 && g.scrolling(); k++) frames(g, 1);
                Tests.check(!g.scrolling(), "never stopped");
                Tests.check(g.mainScroll.pos >= 0 && g.mainScroll.pos <= g.mainScroll.max, "out of bounds " + g.mainScroll.pos);
                // a small wobble under the slop is still a tap: Back works
                float[] b = g.ui.find("back");
                g.touch(Game.DOWN, 0, b[0], b[1]);
                g.touch(Game.MOVE, 0, b[0] + 4, b[1] + 3);
                g.touch(Game.UP, 0, b[0] + 4, b[1] + 3);
                frames(g, 2);
                Tests.check(g.screen() == Game.S_MENU, "a tap with a small wobble didn't press Back");
                // the New Game cards: a fling, then a tap on a card picks it (and the tap that stops a fling doesn't)
                g.onButton("new");
                g.onButton("ngnext"); // the second step: how it starts
                frames(g, 10);
                float[] c = g.ui.find("scen:0");
                Tests.check(c != null, "no scenario card");
                float[] c2 = g.ui.find("scen:1");
                g.touch(Game.DOWN, 0, c2[0], c2[1]);
                g.touch(Game.UP, 0, c2[0], c2[1]);
                frames(g, 1);
                Tests.check(g.ngScenario == 1, "a tap on a card didn't pick it");
                if (g.mainScroll.max > 0) {
                    g.touch(Game.DOWN, 0, c2[0], c2[1]);
                    for (int k = 1; k <= 6; k++) {
                        g.fakeClock += 1 / 120.0;
                        g.touch(Game.MOVE, 0, c2[0], c2[1] - 15 * k);
                    }
                    g.touch(Game.UP, 0, c2[0], c2[1] - 90);
                    Tests.check(g.ngScenario == 1, "a drag picked a card");
                    frames(g, 2);
                    Tests.check(g.scrolling(), "the cards didn't fling");
                    float[] c0 = g.ui.find("scen:2");
                    if (c0 != null) {
                        g.touch(Game.DOWN, 0, c0[0], c0[1]);
                        g.touch(Game.UP, 0, c0[0], c0[1]);
                        Tests.check(g.ngScenario == 1, "the touch that stopped a fling picked a card");
                    }
                }
            }
        });
    }

    private static final BufferedImage SCREEN = new BufferedImage(540, 1170, BufferedImage.TYPE_INT_RGB);

    static void frames(Game g, int n) {
        for (int k = 0; k < n; k++) {
            g.frame(new DesktopGfx(SCREEN.createGraphics(), 540, 1170), 1 / 60f);
            g.fakeClock += 1 / 60.0;
        }
    }
}
