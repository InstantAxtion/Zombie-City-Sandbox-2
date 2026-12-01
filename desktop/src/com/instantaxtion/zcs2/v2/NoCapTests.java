package com.instantaxtion.zcs2.v2;

import java.io.File;
import java.nio.file.Files;

/**
 * 3.0.2: no count limit on anything the player places (money is the limit): havens, lanes, rally points, working
 * precincts and loudspeakers, units, hazards, gates. Large counts must not break the battle, saves or the screen,
 * and must stay quick. Also: 3.0.1 saves still load, and a lasso makes a clean haven outline.
 */
final class NoCapTests {
    private NoCapTests() {
    }

    private static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    /** A grid of cols x rows square havens (plots), each with a gate on its streets, apart from each other. */
    static Plan havenGrid(Town t, int[] pop, int cols, int rows) {
        Plan p = new Plan();
        Layout l = new Layout(t, p, pop);
        int cw = l.PW / (cols + 1), ch = l.PH / (rows + 1), half = Math.max(3, Math.min(cw, ch) / 4);
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < cols; c++) {
                int cx = cw * (c + 1), cy = ch * (r + 1);
                int[] poly = {cx - half, cy - half, cx + half, cy - half, cx + half, cy + half, cx - half, cy + half};
                String why = l.canAddHaven(poly);
                if (why != null) throw new AssertionError("haven " + p.havens.size() + " refused: " + why);
                p.havens.add(poly);
                l = new Layout(t, p, pop);
            }
        for (int h = 0; h < l.hN; h++) {
            int gates = 0;
            for (int w = 0; w < l.wN && gates < 2; w++)
                if (l.wHaven[w] == h && !l.wUnder[w] && Tests.roadIn(l, l.wPlot[w])) {
                    p.gates.add(l.wPlot[w]);
                    gates++;
                    w += 6;
                }
        }
        return p;
    }

    /** Units on this many buildings (inside havens first), riflemen, marksmen and autoguns in turn. */
    static void addUnits(Town t, Plan p, Layout l, int count) {
        int[] kinds = {Rules.RIFLEMEN, Rules.MARKSMAN, Rules.AUTOGUN, Rules.RIFLEMEN};
        for (int pass = 0; pass < 2 && p.uBld.n < count; pass++)
            for (int b = 0; b < t.bN && p.uBld.n < count; b++) {
                if (t.bCellN[b] < 2 || p.unitOn(b) >= 0 || (pass == 0) != (l.bSupply[b] >= 0)) continue;
                p.addUnit(b, kinds[p.uBld.n % kinds.length], (b * 37) % 360);
            }
    }

    static void register() {
        Tests.test("nocap.havens", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = havenGrid(t, pop, 5, 4);
                Layout l = new Layout(t, p, pop);
                check(l.hN == 20, "20 havens, each one allowed: " + l.hN);
                check(l.costHavens == 19 * Rules.HAVEN_EXTRA_COST, "$100 for each after the first: " + l.costHavens);
                p.edge = Rules.EDGE_HAVENS;
                check(new Layout(t, p, pop).costHavens == 0, "Free havens: no extra cost");
                // havens inside havens inside havens: deeper than 3.0.1's 16 levels of nesting
                Plan nest = new Plan();
                Layout ln = new Layout(t, nest, pop);
                int c = ln.PW / 2;
                for (int k = 0; k < 20; k++) {
                    int half = 60 - 3 * k;
                    int[] poly = {c - half, c - half, c + half, c - half, c + half, c + half, c - half, c + half};
                    check(ln.canAddHaven(poly) == null, "nested haven " + k + " allowed: " + ln.canAddHaven(poly));
                    nest.havens.add(poly);
                    ln = new Layout(t, nest, pop);
                }
                check(ln.hDepth[19] == 19 && ln.havenAt[c * ln.PW + c] == 20, "20 deep: the middle is the innermost's, depth " + ln.hDepth[19]);
                // the refusals that stay: overlapping, too small
                int[] across = {c + 55, c - 10, c + 70, c - 10, c + 70, c + 10, c + 55, c + 10};
                check(ln.canAddHaven(across) != null, "overlapping walls are still refused");
                Sim s = new Sim(t, sc, nest, pop);
                // with the 19 inner ones breached, the outermost still shelters the middle (3.0.1 looked 16 deep)
                int mid = (c * 2 + 1) * t.W + c * 2 + 1;
                check(s.shelterOf(mid) == 19, "the innermost shelters the middle: " + s.shelterOf(mid));
                for (int h = 1; h < 20; h++) s.breached[h] = true;
                check(s.shelterOf(mid) == 0, "past 16 breached levels, the outermost: " + s.shelterOf(mid));
                for (int h = 1; h < 20; h++) s.breached[h] = false;
                Tests.run(s, 300);
                check(s.outcome == Sim.RUNNING || s.outcome == Sim.WON || s.outcome == Sim.LOST, "the battle runs");
                // a plan with any number of havens saves and reads back
                Plan back = Plan.fromBytes(nest.toBytes());
                check(back.havens.size() == 20, "a plan with 20 havens reads back");
            }
        });
        Tests.test("nocap.lanes-rallies", new Tests.Test() {
            public void run() throws Exception {
                Driver r = new Driver(1080, 2340, 3f);
                r.settle();
                r.mustTap(Game.A_CAMPAIGNS, 0);
                r.mustTap(Game.A_STAGE, 1);
                r.mustTap(Game.A_PLAN, 1);
                r.settle();
                Play p = r.game.play;
                float c = p.town.sizeM() / 2;
                r.look(c, c, 700);
                for (int k = 0; k < 12; k++) {
                    r.tool(Play.T_LANE);
                    float y = c - 280 + k * 45;
                    r.dragWorld(new float[]{c - 250, y, c - 120, y});
                }
                check(p.plan.lanes.size() == 12, "12 lanes (3.0.1 stopped at 8): " + p.plan.lanes.size());
                for (int k = 0; k < 9; k++) {
                    r.tool(Play.T_RALLY);
                    float x = c + 20 + (k % 3) * 110, y = c - 200 + (k / 3) * 130;
                    r.dragWorld(new float[]{x, y, x + 61, y});
                    check(p.plan.rallies.size() == k + 1, "rally point " + (k + 1) + ": " + r.game.toastText() + ", money left " + p.moneyLeft());
                }
                check(p.plan.rallies.size() == 9, "9 rally points (3.0.1 stopped at 6): " + p.plan.rallies.size());
                // and the battle follows every one of them
                Sim s = new Sim(p.town, p.sc, p.plan.copy(), Layout.spread(p.town, p.sc.people));
                int lastLane = 0, lastRally = 0;
                for (int k = 0; k < 400; k++) {
                    s.step();
                    for (int i = 0; i < s.n; i++) {
                        int g = s.gd[i];
                        if (s.kind[i] != Sim.K_CIV || g == 0 || g >= Sim.G_SPEAKER) continue;
                        if (g < Sim.G_RALLY) lastLane = Math.max(lastLane, g - Sim.G_LANE + 1);
                        else lastRally = Math.max(lastRally, g - Sim.G_RALLY + 1);
                    }
                }
                check(lastLane > 8, "people follow a lane past the old 8th: " + lastLane);
                check(lastRally > 6, "people follow a rally point past the old 6th: " + lastRally);
            }
        });
        Tests.test("nocap.precincts-speakers", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                // a haven round most of town, with 24 precincts and 12 loudspeakers in it (more than 3.0.1's 16 and 8)
                Plan p = new Plan();
                Layout l = new Layout(t, p, pop);
                p.havens.add(new int[]{4, 4, l.PW - 5, 4, l.PW - 5, l.PH - 5, 4, l.PH - 5});
                l = new Layout(t, p, pop);
                int pc = 0, spk = 0;
                for (int b = 0; b < t.bN && (pc < 24 || spk < 12); b++) {
                    if (l.bFull[b] < 0 || t.bClass[b] != 0) continue;
                    if (pc < 24) {
                        t.bClass[b] = Rules.CL_PRECINCT;
                        pc++;
                    } else {
                        t.bClass[b] = Rules.CL_SPEAKER;
                        spk++;
                    }
                }
                check(pc == 24 && spk == 12, "found buildings: " + pc + ", " + spk);
                Sim s = new Sim(t, sc, p, pop);
                int works = 0, speakers = 0;
                for (int b = 0; b < t.bN; b++) {
                    if (!l.classWorks(b)) continue;
                    if (l.effClass(b) == Rules.CL_PRECINCT) works++;
                    if (l.effClass(b) == Rules.CL_SPEAKER) speakers++;
                }
                check(s.PC == works && works >= 24, "every working precinct counts: " + s.PC + " of " + works);
                check(speakers >= 12, "loudspeakers: " + speakers);
                check(s.GROUPS >= s.PC, "a group for each precinct");
                Tests.run(s, 900);
                // 3.0.1's 16 precincts could field 480 officers at most
                check(s.officers > 16 * Rules.PRECINCT_CAP, "officers from them all: " + s.officers);
                // (no save here: a save rebuilds the town, which wouldn't have these made-up precincts)
            }
        });
        Tests.test("nocap.save-3.0.1", new Tests.Test() {
            public void run() throws Exception {
                // written by 3.0.1 mid-battle: lanes and rally points leading people (3.0.1's guide numbers)
                byte[] data = Files.readAllBytes(new File("desktop/testdata/save-3.0.1.zcs").toPath());
                SaveIO.Loaded l = SaveIO.fromBytes(data);
                check(l.sim != null && l.plan.lanes.size() == 4 && l.plan.rallies.size() == 4, "a 3.0.1 battle loads");
                int guided = 0;
                for (int i = 0; i < l.sim.n; i++)
                    if (l.sim.kind[i] == Sim.K_CIV && l.sim.gd[i] >= Sim.G_RALLY && l.sim.gd[i] < Sim.G_SPEAKER) guided++;
                check(guided == 490, "its people still follow their rally points: " + guided);
                Tests.run(l.sim, 300);
                // what 3.0.1 itself had 300 steps on
                check(l.sim.sheltered == 702 && l.sim.civs == 2489 && l.sim.zombies == 17,
                        "and plays on as 3.0.1 did: " + l.sim.sheltered + " sheltered, " + l.sim.civs + " civilians, " + l.sim.zombies + " zombies");
                byte[] again = SaveIO.toBytes(l.scenario, l.plan, l.sim);
                check(SaveIO.fromBytes(again).sim.hash() == l.sim.hash(), "saved again in the new format, it reads back");
            }
        });
        Tests.test("nocap.perf-20-havens-300-units", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario("Lindau", 21, 5);
                sc.moneyMul = 6; // a rule change: money enough for all of it (a battle over budget isn't loaded, 3.1)
                sc.spBonus = 10;
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                long l0 = System.nanoTime();
                Plan p = havenGrid(t, pop, 5, 4);
                Layout l = new Layout(t, p, pop);
                double layMs = (System.nanoTime() - l0) / 1e6 / 21;
                addUnits(t, p, l, 300);
                for (int k = 0; k < 400; k++) {
                    int b = (k * 7919) % t.bN, c = t.bDoor[b];
                    if (c >= 0 && t.cell[c] == Town.ROAD && p.hazardAt(c) < 0 && l.wallAt[l.plotOfCell(c)] == 0) {
                        p.hKind.add(k % 3 == 0 ? Rules.MINE : Rules.CALTROPS);
                        p.hCell.add(c);
                    }
                }
                for (int k = 0; k < 20; k++) p.lanes.add(new float[]{200 + k * 100, 300, 200 + k * 100, 600, 40});
                for (int k = 0; k < 20; k++) p.rallies.add(new float[]{300 + k * 110, 1500, 150});
                l0 = System.nanoTime();
                l = new Layout(t, p, pop);
                double lay2 = (System.nanoTime() - l0) / 1e6;
                check(l.hN == 20 && p.uBld.n == 300, "20 havens, 300 units: " + l.hN + ", " + p.uBld.n);
                l0 = System.nanoTime();
                Sim s = new Sim(t, sc, p, pop);
                double readyMs = (System.nanoTime() - l0) / 1e6;
                Tests.run(s, 300);
                final Sim fs = s;
                long bytes = Tests.allocatedBy(new Runnable() {
                    public void run() {
                        Tests.run(fs, 600);
                    }
                });
                check(bytes == 0, "nothing allocated a step with 300 units, 20 havens, 20 lanes, 20 rally points: " + bytes);
                long total = 0, worst = 0;
                int steps = 0;
                for (int k = 0; k < 1500 && s.outcome == Sim.RUNNING; k++) {
                    long t0 = System.nanoTime();
                    s.step();
                    long d = System.nanoTime() - t0;
                    total += d;
                    worst = Math.max(worst, d);
                    steps++;
                }
                double avg = total / 1e6 / Math.max(1, steps);
                // a save of it reads back
                byte[] data = SaveIO.toBytes(sc, p, s);
                check(SaveIO.fromBytes(data).sim.hash() == s.hash(), "a save with all that reads back");
                // the screen: planning and battle frames
                Driver r = new Driver(1080, 2340, 2.75f);
                r.settle();
                r.game.play = new Play(r.game, sc, t, p.copy(), null);
                r.game.screen = Game.S_PLAY;
                MapView v = r.game.play.view;
                v.allTilesNow = true;
                r.frame(1 / 60f);
                double planMs = frameMs(r, 20), planBytes = lastBytes;
                r.game.play.ready(true);
                Sim bs = r.game.play.sim;
                Tests.run(bs, 1200);
                r.game.play.speed = 0;
                v.fit();
                r.frame(1 / 60f);
                double battleMs = frameMs(r, 30), battleBytes = lastBytes;
                v.zoom = 3;
                v.clamp();
                r.frame(1 / 60f);
                double closeMs = frameMs(r, 30), closeBytes = lastBytes;
                System.out.printf("    20 havens, 300 units, %d hazards, 20 lanes, 20 rally points, %d agents: a layout %.1f ms (%.1f with it all),"
                                + " Ready %.0f ms, a step %.2f ms on average (worst %.1f), %d KB saved; a frame's own work: planning %.2f ms,"
                                + " battle %.2f ms, zoomed in %.2f ms (%.0f, %.0f, %.0f bytes)%n",
                        p.hKind.n, s.civs + s.zombies + s.officers, layMs, lay2, readyMs, avg, worst / 1e6, data.length / 1024,
                        planMs, battleMs, closeMs, planBytes, battleBytes, closeBytes);
                check(avg < 6, "a step under 6 ms on average: " + avg);
                check(lay2 < 400, "a layout under 400 ms: " + lay2);
                check(planMs < 8 && battleMs < 8 && closeMs < 8, "frames under 8 ms of the game's own work");
                check(battleBytes < 4096 && closeBytes < 4096, "next to nothing allocated a battle frame: " + battleBytes + ", " + closeBytes);
            }
        });
        Tests.test("nocap.lasso-clean", new Tests.Test() {
            public void run() throws Exception {
                int PW = 200, PH = 200;
                // a wobbly loop, as a finger draws it: a few clean sides, no crossing, no spur
                float[] xy = new float[2 * 90];
                for (int k = 0; k < 90; k++) {
                    double a = k * 2 * Math.PI / 90;
                    float rr = 220 + (float) Math.sin(k * 1.9) * 9 + (k % 7 == 0 ? 14 : 0);
                    xy[k * 2] = 800 + (float) Math.cos(a) * rr;
                    xy[k * 2 + 1] = 800 + (float) Math.sin(a) * rr * 0.75f;
                }
                int[] poly = Layout.snapLasso(xy, 90, PW, PH);
                check(poly != null && Layout.simple(poly), "a clean loop");
                int n = poly.length / 2;
                check(n >= 4 && n <= 16, "a few sides, not a staircase: " + n);
                for (int k = 0; k < n; k++) {
                    int k2 = (k + 1) % n, k0 = (k + n - 1) % n;
                    double ax = poly[k * 2] - poly[k0 * 2], ay = poly[k * 2 + 1] - poly[k0 * 2 + 1];
                    double bx = poly[k2 * 2] - poly[k * 2], by = poly[k2 * 2 + 1] - poly[k * 2 + 1];
                    double turn = Math.toDegrees(Math.acos((ax * bx + ay * by) / Math.hypot(ax, ay) / Math.hypot(bx, by)));
                    check(turn < 150, "no spur (a corner turning back on itself): " + turn);
                }
                // a square drawn by hand stays a square, sides straight
                float[] sq = {400, 400, 600, 405, 603, 600, 398, 598, 401, 410};
                int[] s = Layout.snapLasso(sq, 5, PW, PH);
                check(s != null && s.length == 8, "a square stays four corners: " + (s == null ? 0 : s.length / 2));
                for (int k = 0; k < 4; k++) {
                    int k2 = (k + 1) % 4;
                    check(s[k * 2] == s[k2 * 2] || s[k * 2 + 1] == s[k2 * 2 + 1], "its sides straight on the grid");
                }
                // the streets' direction: a square drawn on a 30 degree street grid turns to it
                double r30 = Math.toRadians(30);
                float[] tilt = new float[10];
                float[][] c4 = {{-100, -100}, {100, -94}, {98, 100}, {-101, 97}, {-100, -90}};
                for (int k = 0; k < 5; k++) {
                    double rx = c4[k][0] * Math.cos(r30 - Math.toRadians(4)) - c4[k][1] * Math.sin(r30 - Math.toRadians(4));
                    double ry = c4[k][0] * Math.sin(r30 - Math.toRadians(4)) + c4[k][1] * Math.cos(r30 - Math.toRadians(4));
                    tilt[k * 2] = 800 + (float) rx;
                    tilt[k * 2 + 1] = 800 + (float) ry;
                }
                int[] tp = Layout.snapLasso(tilt, 5, PW, PH, (float) r30);
                check(tp != null && tp.length == 8 && Layout.simple(tp), "the tilted square: four corners");
                double side = Math.toDegrees(Math.atan2(tp[3] - tp[1], tp[2] - tp[0]));
                double off = Math.abs(((side - 30) % 90 + 135) % 90 - 45);
                check(off < 4, "its sides along the streets (within the plot grid's rounding): " + side);
                // a figure eight never makes a crossing outline
                float[] eight = new float[2 * 60];
                for (int k = 0; k < 60; k++) {
                    double a = k * 2 * Math.PI / 60;
                    eight[k * 2] = 800 + (float) Math.sin(a) * 300;
                    eight[k * 2 + 1] = 800 + (float) Math.sin(2 * a) * 150;
                }
                int[] e = Layout.snapLasso(eight, 60, PW, PH);
                check(e == null || Layout.simple(e), "a figure eight: a clean loop or nothing");
                check(Layout.snapLasso(new float[]{10, 10, 12, 10, 11, 12}, 3, PW, PH) == null, "a scribble is too small");
            }
        });
    }

    private static double lastBytes;

    /** The game's own work in a frame (ms), with NullGfx, and the bytes it allocated a frame (lastBytes). */
    private static double frameMs(Driver r, int frames) {
        PolishTests.NullGfx ng = new PolishTests.NullGfx(r.w, r.h);
        for (int k = 0; k < 5; k++) {
            r.game.ui.begin(ng, 2.75f);
            r.game.play.draw(r.game.ui, ng);
        }
        long a0 = PolishTests.allocated(), t0 = System.nanoTime();
        for (int k = 0; k < frames; k++) {
            r.game.ui.begin(ng, 2.75f);
            r.game.play.draw(r.game.ui, ng);
        }
        double ms = (System.nanoTime() - t0) / 1e6 / frames;
        lastBytes = (PolishTests.allocated() - a0) / (double) frames;
        return ms;
    }
}
