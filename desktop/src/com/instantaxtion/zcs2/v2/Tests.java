package com.instantaxtion.zcs2.v2;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * The game's tests, on a desktop JVM (the game has no Android code in it, so nothing is stubbed).
 *   ./test.sh            every test
 *   ./test.sh save       only the tests whose names start with "save"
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
        register();
        UiTests.register();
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

    static Scenario quick(String map, int area, int pop, long seed) {
        Scenario s = new Scenario();
        if (map == null) {
            s.mapId = 0;
            s.genSeed = seed;
            s.genSideM = area;
        } else s.mapId = Maps.byName(map).id;
        s.areaM = area;
        s.population = pop;
        s.seed = seed;
        s.budget = 8000;
        s.pzCount = 2;
        return s;
    }

    /** A plan: a few squads, roadblocks and a zone round the middle of the town. */
    static Plan somePlan(Town t) {
        Plan p = new Plan();
        float c = t.sizeM() / 2;
        int[][] tries = {{0, 0, 0}, {1, 120, 0}, {2, 0, 90}, {3, -300, -200}, {2, -90, 0}};
        for (int[] tr : tries) {
            for (int r = 0; r < 400; r += 8) {
                float x = c + tr[1] + r, y = c + tr[2];
                if (Plan.invalid(t, tr[0], x, y, p.items, null, 0) == null) {
                    p.items.add(new Plan.Item(tr[0], x, y));
                    break;
                }
            }
        }
        p.pzX = c + 200;
        p.pzY = c + 150;
        return p;
    }

    /** A spot near (x, y) where the planner would let this go. */
    static float[] spot(Town t, Plan p, int kind, float x, float y, float[] pz) {
        for (int r = 0; r < 300; r += 6)
            for (int a = 0; a < 16; a++) {
                float px = x + r * (float) Math.cos(a * Math.PI / 8), py = y + r * (float) Math.sin(a * Math.PI / 8);
                if (Plan.invalid(t, kind, px, py, p.items, null, 0, pz[0], pz[1]) == null) return new float[]{px, py};
            }
        return null;
    }

    static void play(Sim s, int ticks, boolean commands) {
        for (int k = 0; k < ticks; k++) {
            if (commands && s.tick == 800) s.command(Sim.C_ALARM, 0, 0, 0);
            if (commands && s.tick == 300 && s.squads > 0) s.command(Sim.C_MOVE, 0, s.squadX[0] + 60, s.squadY[0]);
            if (commands && s.tick == 500) s.command(Sim.C_ROADBLOCK, 0, s.squadX[0], s.squadY[0] + 40);
            s.step();
        }
    }

    // ------------------------------------------------------------------ the tests

    static void register() {
        test("town.bundled", new Test() {
            public void run() throws Exception {
                check(Maps.list().size() == 3, "three bundled towns, got " + Maps.list().size());
                for (Maps.Entry e : Maps.list()) {
                    check(!e.region.matches(".*(England|Scotland|Wales|United Kingdom).*"), "no British towns: " + e.name);
                    Scenario s = quick(e.name, 2400, 500, 1);
                    Town t = s.buildTown();
                    check(t.exits.size() >= 2, e.name + ": exits " + t.exits.size());
                    check(t.homeCell.length > 300, e.name + ": homes " + t.homeCell.length);
                    check(t.attribution.contains("OpenStreetMap"), "OSM credit");
                    int water = 0;
                    for (byte c : t.cell) if (c == Town.WATER) water++;
                    check(water > 1000, e.name + " has water");
                }
            }
        });
        test("town.generated", new Test() {
            public void run() throws Exception {
                Town a = quick(null, 2048, 500, 77).buildTown(), b = quick(null, 2048, 500, 77).buildTown();
                check(java.util.Arrays.equals(a.cell, b.cell), "same seed, same town");
                check(a.exits.size() >= 2, "exits");
                check(a.homeCell.length > 200, "homes " + a.homeCell.length);
                Town c = quick(null, 2048, 500, 78).buildTown();
                check(!java.util.Arrays.equals(a.cell, c.cell), "another seed, another town");
                for (long seed = 1; seed < 40; seed++) {
                    String n = TownGen.nameFor(seed);
                    check(!n.matches(".*(shire|borough|ham|chester|ford)$"), "US-style name: " + n);
                }
            }
        });
        test("sim.determinism", new Test() {
            public void run() throws Exception {
                Scenario sc = quick("Mystic", 2400, 2000, 9);
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                Sim a = new Sim(t, sc, p), b = new Sim(t, sc, p);
                check(a.hash() == b.hash(), "same start");
                for (int k = 0; k < 6; k++) {
                    play(a, 400, true);
                    play(b, 400, true);
                    check(a.hash() == b.hash(), "same after " + a.tick + " steps");
                }
                check(a.zombies + a.everInfected > 2, "the outbreak spread");
                Scenario sc2 = quick("Mystic", 2400, 2000, 10);
                Sim c = new Sim(t, sc2, p);
                play(c, 2400, true);
                check(c.hash() != a.hash(), "another seed plays out differently");
            }
        });
        test("sim.replay", new Test() {
            public void run() throws Exception {
                Scenario sc = quick(null, 2048, 1500, 5);
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                Sim a = new Sim(t, sc, p);
                play(a, 1600, true);
                check(a.logN == 15, "three commands logged, got " + a.logN / 5);
                // the same game again from the plan and the log alone
                Sim r = new Sim(t, sc, p);
                int k = 0;
                while (r.tick < a.tick) {
                    while (k < a.logN && a.log[k] == r.tick) {
                        r.command(a.log[k + 1], a.log[k + 2], Float.intBitsToFloat(a.log[k + 3]), Float.intBitsToFloat(a.log[k + 4]));
                        k += 5;
                    }
                    r.step();
                }
                check(r.hash() == a.hash(), "replay matches");
            }
        });
        test("save.midgame", new Test() {
            public void run() throws Exception {
                Scenario sc = quick("Kinsale", 2400, 2000, 3);
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                Sim straight = new Sim(t, sc, p);
                play(straight, 1600, true);
                Sim half = new Sim(t, sc, p);
                play(half, 800, true);
                half.command(Sim.C_ALARM, 0, 0, 0); // pending when saved: must survive
                straight = new Sim(t, sc, p);
                play(straight, 800, true);
                straight.command(Sim.C_ALARM, 0, 0, 0);
                byte[] bytes = SaveIO.toBytes(sc, p, half);
                SaveIO.Loaded l = SaveIO.fromBytes(bytes);
                check(l.sim != null && l.sim.tick == 800, "loaded at step 800");
                check(l.sim.hash() == half.hash(), "same state after loading");
                for (int k = 0; k < 800; k++) {
                    l.sim.step();
                    straight.step();
                }
                check(l.sim.hash() == straight.hash(), "saved, loaded and played on = played straight through");
                // the save on disk, through the slot
                SaveIO.write(pf, SaveIO.SLOT, bytes);
                check(SaveIO.header(SaveIO.read(pf, SaveIO.SLOT)).scenario.population == 2000, "header");
            }
        });
        test("save.planning", new Test() {
            public void run() throws Exception {
                Scenario sc = Missions.byId("river-crossing").scenario();
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                SaveIO.Loaded l = SaveIO.fromBytes(SaveIO.toBytes(sc, p, null));
                check(l.sim == null, "no outbreak yet");
                check(l.plan.items.size() == p.items.size(), "plan kept");
                check(l.scenario.id.equals("river-crossing"), "mission kept");
                check(java.util.Arrays.equals(l.town.cell, t.cell), "same town");
            }
        });
        test("save.damaged", new Test() {
            public void run() throws Exception {
                Scenario sc = quick(null, 2048, 300, 5);
                byte[] b = SaveIO.toBytes(sc, new Plan(), null);
                b[b.length / 2] ^= 0x55;
                try {
                    SaveIO.fromBytes(b);
                    check(false, "a damaged save is refused");
                } catch (java.io.IOException expected) {
                    check(expected.getMessage().contains("damaged"), expected.getMessage());
                }
            }
        });
        test("mission.all", new Test() {
            public void run() throws Exception {
                check(Missions.all().size() >= 3, "at least three missions");
                for (Missions.Mission m : Missions.all()) {
                    Scenario sc = m.scenario();
                    check(sc != null, m.id + " has its town");
                    Town t = sc.buildTown();
                    Sim s = new Sim(t, sc, new Plan());
                    check(s.population >= sc.population * 0.95f, m.id + ": people " + s.population);
                    check(s.zombies == sc.pzCount, m.id + ": patient zero");
                    check(sc.brief.length() > 40 && !sc.brief.contains("neighbour"), m.id + ": brief in US English");
                }
            }
        });
        test("mission.win", new Test() {
            public void run() throws Exception {
                // First Response, played the way the brief says: police round the outbreak (as close as the
                // planner allows), roadblocks on the streets out of it, the alarm as soon as it can be sounded
                Scenario sc = Missions.byId("first-response").scenario();
                Town t = sc.buildTown();
                float[] pz = Sim.defaultPatientZero(t, sc.seed);
                Plan p = new Plan();
                for (int a = 0; a < 8 && p.spent() + Plan.COST[Plan.POLICE] <= sc.budget - 3 * Plan.COST[Plan.ROADBLOCK]; a++) {
                    double ang = a * Math.PI / 4;
                    float[] s = spot(t, p, Plan.POLICE, pz[0] + 175 * (float) Math.cos(ang), pz[1] + 175 * (float) Math.sin(ang), pz);
                    if (s != null) p.items.add(new Plan.Item(Plan.POLICE, s[0], s[1]));
                }
                for (int a = 0; p.spent() + Plan.COST[Plan.ROADBLOCK] <= sc.budget && a < 12; a++) {
                    double ang = a * 0.9;
                    float[] s = spot(t, p, Plan.ROADBLOCK, pz[0] + 120 * (float) Math.cos(ang), pz[1] + 120 * (float) Math.sin(ang), pz);
                    if (s != null) p.items.add(new Plan.Item(Plan.ROADBLOCK, s[0], s[1]));
                }
                for (Plan.Item it : p.items) check(Plan.d2(it.x, it.y, pz[0], pz[1]) >= 1, "placed by the rules");
                Sim s = new Sim(t, sc, p);
                while (s.outcome == Sim.RUNNING) {
                    if (s.seconds() == Sim.ALARM_READY) s.command(Sim.C_ALARM, 0, 0, 0);
                    s.step();
                }
                System.out.println("    win: outcome " + s.outcome + ", saved " + s.saved() + "/" + s.population + " ("
                        + Math.round(s.savedShare() * 100) + "%), breaches " + s.breaches + ", zombies destroyed " + s.killed
                        + ", stars " + s.stars() + ", score " + s.score() + ", " + (int) s.seconds() + " s");
                check(s.alarm, "the alarm was sounded");
                check(s.won(), "a sound plan wins First Response");
            }
        });
        test("mission.loss", new Test() {
            public void run() throws Exception {
                Scenario sc = Missions.byId("first-response").scenario();
                Town t = sc.buildTown();
                Sim s = new Sim(t, sc, new Plan());
                while (s.outcome == Sim.RUNNING) s.step();
                System.out.println("    loss: outcome " + s.outcome + ", saved " + s.saved() + "/" + s.population + " ("
                        + Math.round(s.savedShare() * 100) + "%), zombies " + s.zombies + ", stars " + s.stars());
                check(!s.won(), "doing nothing loses First Response");
            }
        });
        test("perf.5000", new Test() {
            public void run() throws Exception {
                Scenario sc = quick("Lindau", 3000, 5000, 21);
                sc.pzCount = 12;
                sc.timeLimit = 100000;
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                Sim s = new Sim(t, sc, p);
                check(s.population == 5000, "5,000 people, got " + s.population);
                play(s, 1200, true); // warm up, and let the outbreak grow
                com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                long tid = Thread.currentThread().getId();
                long a0 = mx.getThreadAllocatedBytes(tid);
                long t0 = System.nanoTime();
                int steps = 1600;
                long worst = 0;
                for (int k = 0; k < steps; k++) {
                    long s0 = System.nanoTime();
                    s.step();
                    worst = Math.max(worst, System.nanoTime() - s0);
                }
                double ms = (System.nanoTime() - t0) / 1e6 / steps;
                long alloc = mx.getThreadAllocatedBytes(tid) - a0;
                int agents = s.civs + s.zombies + s.units;
                System.out.printf("    5,000 people: %.3f ms a step (worst %.2f ms), %d bytes allocated in %d steps, %d agents, %d zombies%n",
                        ms, worst / 1e6, alloc, steps, agents, s.zombies);
                System.out.printf("    at 4x (64 steps a second) that's %.1f ms of each second%n", ms * 64);
                check(ms < 2.0, "a step under 2 ms");
                check(alloc < 64 * 1024, "no allocation while stepping, got " + alloc + " bytes");
            }
        });
    }
}
