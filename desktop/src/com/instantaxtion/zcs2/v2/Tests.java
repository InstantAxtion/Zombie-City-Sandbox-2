package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;

/**
 * The game's tests, on a desktop JVM (the game has no Android code in it, so nothing is stubbed).
 *   ./test.sh            every test
 *   ./test.sh rules      only the tests whose names start with "rules"
 */
public final class Tests {
    interface Test {
        void run() throws Exception;
    }

    private static final List<String> names = new ArrayList<String>();
    private static final List<Test> tests = new ArrayList<Test>();
    static DesktopPlatform pf;

    static void test(String name, Test t) {
        names.add(name);
        tests.add(t);
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        pf = new DesktopPlatform(null);
        Maps.scan(pf);
        RuleTests.register();
        SimTests.register();
        PlaceTests.register();
        ProgressTests.register();
        UiTests.register();
        PolishTests.register();
        BalanceTests.register();
        NoCapTests.register();
        FixTests.register();
        RobustTests.register();
        String only = args.length > 0 ? args[0] : "";
        int passed = 0, failed = 0;
        for (int k = 0; k < tests.size(); k++) {
            if (!names.get(k).startsWith(only)) continue;
            long t0 = System.nanoTime();
            try {
                tests.get(k).run();
                passed++;
                System.out.printf("ok   %-34s %6.0f ms%n", names.get(k), (System.nanoTime() - t0) / 1e6);
            } catch (Throwable e) {
                failed++;
                System.out.printf("FAIL %-34s %s%n", names.get(k), e);
                e.printStackTrace(System.out);
            }
        }
        System.out.println(passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ helpers

    /** A scenario on a made-up town (seed) or a bundled map (name), at a stage's size. */
    static Scenario scenario(String map, long seed, int stage) {
        Scenario s = new Scenario();
        if (map == null) {
            s.mapId = 0;
            s.genSeed = seed;
            s.genSideM = 3200;
        } else s.mapId = Maps.byName(map).id;
        s.stage = stage;
        s.areaM = Rules.STAGE_SIDE[stage - 1];
        s.people = Rules.STAGE_PEOPLE[stage - 1];
        s.seed = seed;
        return s;
    }

    /** A square haven (plots) round the middle of town, half plots out, with a gate on each side if gates. */
    static Plan squareHaven(Town t, int[] pop, int half, boolean gates) {
        Plan p = new Plan();
        Layout l = new Layout(t, p, pop);
        int c = l.PW / 2;
        p.havens.add(new int[]{c - half, c - half, c + half, c - half, c + half, c + half, c - half, c + half});
        if (gates) {
            l = new Layout(t, p, pop);
            for (int side = 0; side < 4; side++) {
                int pick = -1;
                for (int w = 0; w < l.wN; w++) {
                    if (l.wSide[w] != side || l.wUnder[w] || l.openCells(l.wPlot[w]) < 4) continue;
                    pick = w;
                    if (roadIn(l, l.wPlot[w])) break;
                }
                if (pick >= 0) p.gates.add(l.wPlot[pick]);
            }
        }
        return p;
    }

    static boolean roadIn(Layout l, int q) {
        int px = q % l.PW, py = q / l.PW;
        for (int dy = 0; dy < 2; dy++)
            for (int dx = 0; dx < 2; dx++) {
                int x = px * 2 + dx, y = py * 2 + dy;
                if (x < l.town.W && y < l.town.H && l.town.cell[y * l.town.W + x] == Town.ROAD) return true;
            }
        return false;
    }

    static void run(Sim s, int steps) {
        for (int k = 0; k < steps && s.outcome == Sim.RUNNING; k++) s.step();
    }

    /** Runs r and returns the bytes it allocated (the JVM's counter costs a little itself: that's taken off). */
    static long allocatedBy(Runnable r) {
        long a = PolishTests.allocated(), b = PolishTests.allocated();
        long probe = b - a;
        r.run();
        long c = PolishTests.allocated();
        return Math.max(0, c - b - probe);
    }
}
