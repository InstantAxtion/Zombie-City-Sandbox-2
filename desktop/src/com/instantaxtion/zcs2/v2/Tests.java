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
                check(a.logN == 3 * Sim.LOG, "three commands logged, got " + a.logN / Sim.LOG);
                // the same game again from the plan and the log alone
                Sim r = new Sim(t, sc, p);
                int k = 0;
                while (r.tick < a.tick) {
                    while (k < a.logN && a.log[k] == r.tick) {
                        r.command(a.log[k + 1], a.log[k + 2], Float.intBitsToFloat(a.log[k + 3]), Float.intBitsToFloat(a.log[k + 4]),
                                Float.intBitsToFloat(a.log[k + 5]), Float.intBitsToFloat(a.log[k + 6]));
                        k += Sim.LOG;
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
                check(Missions.all().size() >= 8 && Missions.all().size() <= 10, "8 to 10 missions, got " + Missions.all().size());
                java.util.Set<String> towns = new java.util.HashSet<String>();
                for (Missions.Mission m : Missions.all()) {
                    towns.add(m.town);
                    check(!m.town.matches(".*(England|Scotland|Wales|United Kingdom|UK|Britain).*"), "no British towns: " + m.town);
                    check(m.town.matches(".*(USA|Connecticut|Ireland|Germany).*") || m.scenario().generated(), "US, Irish or German: " + m.town);
                }
                check(towns.size() >= 6, "varied towns: " + towns);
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
        test("sim.checkpoint", new Test() {
            public void run() throws Exception {
                // the same outbreak with the alarm sounded: open exits, then a checkpoint at every exit
                Scenario sc = quick(null, 2048, 1500, 11);
                sc.pzCount = 4;
                sc.budget = 100000;
                Town t = sc.buildTown();
                Plan open = new Plan(), screened = new Plan();
                open.pzX = screened.pzX = t.sizeM() / 2;
                open.pzY = screened.pzY = t.sizeM() / 2;
                for (Town.Exit e : t.exits) screened.items.add(new Plan.Item(Plan.CHECKPOINT, e.x, e.y));
                Sim a = new Sim(t, sc, open), b = new Sim(t, sc, screened);
                check(b.checkpoints == t.exits.size(), "a checkpoint at every exit: " + b.checkpoints);
                int evA = -1, evB = -1;
                for (int k = 0; k < 4800; k++) {
                    if (k == 720) {
                        a.command(Sim.C_ALARM, 0, 0, 0);
                        b.command(Sim.C_ALARM, 0, 0, 0);
                    }
                    a.step();
                    b.step();
                    if (k == 1800) {
                        evA = a.evacuated;
                        evB = b.evacuated;
                    }
                }
                System.out.println("    open exits: " + a.breaches + " breaches, " + evA + " out by 8:07; checkpoints: " + b.breaches
                        + " breaches, " + b.detained + " stopped, " + evB + " out by 8:07");
                check(a.breaches >= 5, "without checkpoints the infected get out: " + a.breaches);
                check(b.detained > 0, "checkpoints stop the infected");
                check(b.breaches * 3 < a.breaches, "checkpoints cut breaches: " + b.breaches + " vs " + a.breaches);
                check(evB < evA, "screening slows the way out: " + evB + " vs " + evA);
            }
        });
        test("sim.fence", new Test() {
            public void run() throws Exception {
                Scenario sc = quick(null, 2048, 600, 12);
                sc.budget = 100000;
                Town t = sc.buildTown();
                // across the road into town from the first exit on the north edge, 60 m in
                Town.Exit ex = null;
                for (Town.Exit e : t.exits) if (e.edge == 0 && ex == null) ex = e;
                Plan p = new Plan(), none = new Plan();
                p.pzX = none.pzX = t.sizeM() / 2;
                p.pzY = none.pzY = t.sizeM() / 2 + 300;
                check(Plan.invalidFence(t, ex.x - 24, 60, ex.x + 24, 60, p.pzX, p.pzY) == null, "a valid fence");
                p.items.add(new Plan.Item(Plan.FENCE, ex.x - 24, 60, ex.x + 24, 60));
                check(p.spent() == 5 * Plan.COST[Plan.FENCE], "48 m of fence costs 5 sections: " + p.spent());
                Sim s = new Sim(t, sc, p), base = new Sim(t, sc, none);
                int c = t.cellAt(ex.x, 76);
                check(s.blockedAt(ex.x, 60), "the fence blocks the road");
                check(s.exitF[c] > base.exitF[c], "the way out goes round it: " + s.exitF[c] + " vs " + base.exitF[c]);
                // one or two zombies pushing do nothing; a crowd breaks it
                for (int k = 0; k < 100; k++) {
                    s.fPush[0] += 2;
                    s.step();
                }
                check(s.fHp[0] == Sim.FENCE_HP, "two zombies can't wear it down: " + s.fHp[0]);
                int k = 0;
                while (s.fHp[0] > 0 && k++ < 1000) {
                    s.fPush[0] += 10;
                    s.step();
                }
                check(s.fHp[0] <= 0 && !s.blockedAt(ex.x, 60), "a crowd of ten broke it in " + k + " steps");
                // the way out is worked out again over several steps, not all at once
                int steps = 0;
                while (s.jobsPending() > 0 && steps < 400) {
                    s.step();
                    steps++;
                }
                check(steps >= 3, "the field work was spread over " + steps + " steps");
                check(s.exitF[c] == base.exitF[c], "and the road is open again: " + s.exitF[c] + " vs " + base.exitF[c]);
            }
        });
        test("sim.ammo", new Test() {
            public void run() throws Exception {
                Scenario sc = quick(null, 2048, 1500, 13);
                sc.pzCount = 3;
                sc.budget = 100000;
                Town t = sc.buildTown();
                float c = t.sizeM() / 2;
                Plan p = new Plan();
                float[] at = spot(t, p, Plan.ARMY, c, c, new float[]{-1, -1});
                p.items.add(new Plan.Item(Plan.ARMY, at[0], at[1]));
                p.pzX = at[0] + 30;
                p.pzY = at[1];
                Sim s = new Sim(t, sc, p);
                int full = s.squadAmmo[0];
                check(full == Sim.SQUAD_SIZE_ARMY * Sim.AMMO[Sim.ARMY], "a full load: " + full);
                for (int k = 0; k < 2000 && s.squadAmmo[0] == full; k++) s.step();
                check(s.squadAmmo[0] < full, "shooting uses ammunition");
                // empty: no more shots
                for (int i = 0; i < s.n; i++) if (s.squadOf[i] == 0 && s.kind[i] >= Sim.POLICE) s.ammo[i] = 0;
                s.squadAmmo[0] = 0;
                s.step();
                int shots = s.fxN;
                for (int k = 0; k < 40; k++) s.step();
                check(s.fxN == shots, "out of ammunition, they can't shoot");
                // a supply truck from the nearest exit
                int budget = s.budget;
                s.command(Sim.C_RESUPPLY, 0, 0, 0);
                s.step();
                check(s.budget == budget - Sim.RESUPPLY_COST, "the truck is paid for");
                int k = 0;
                while (s.squadAmmo[0] == 0 && k++ < 4000 && s.squadAlive[0] > 0) s.step();
                check(s.squadAmmo[0] > 0, "the truck refilled them after " + k + " steps");
                System.out.println("    supply truck: " + k + " steps (" + (k / 4) + " s) to reach the squad");
                // a supply point refills units near it
                Plan q = new Plan();
                q.items.add(new Plan.Item(Plan.ARMY, at[0], at[1]));
                q.items.add(new Plan.Item(Plan.DEPOT, at[0] + 6, at[1]));
                q.pzX = c - 600;
                q.pzY = c - 600;
                Sim d = new Sim(t, sc, q);
                for (int i = 0; i < d.n; i++) if (d.squadOf[i] == 0 && d.kind[i] >= Sim.POLICE) d.ammo[i] = 0;
                d.squadAmmo[0] = 0;
                for (int j = 0; j < 80; j++) d.step();
                check(d.squadAmmo[0] == d.squadAmmoMax[0], "the supply point refilled them: " + d.squadAmmo[0]);
                check(d.depStock[0] == Sim.DEPOT_STOCK - d.squadAmmoMax[0], "from its stock");
            }
        });
        test("sim.reinforce", new Test() {
            public void run() throws Exception {
                Scenario sc = quick(null, 2048, 800, 14);
                sc.budget = 5000;
                Town t = sc.buildTown();
                float c = t.sizeM() / 2;
                Plan p = new Plan();
                p.pzX = 150;
                p.pzY = 150;
                Sim s = new Sim(t, sc, p);
                float[] to = spot(t, p, Plan.ARMY, c, c, new float[]{-1, -1});
                s.command(Sim.C_ARMY, 0, to[0], to[1]);
                s.step();
                check(s.budget == 4000 && s.rfN == 1 && s.squads == 0, "paid for, on the way");
                int k = 1;
                while (s.squads == 0 && k++ < 1000) s.step();
                check(k == Sim.REINFORCE_SECONDS[Plan.ARMY] * 4 + 1, "arrived after 90 s: " + k + " steps");
                float[] m = new float[2];
                s.squadCenter(0, m);
                boolean atExit = false;
                for (Town.Exit e : t.exits) atExit |= Plan.d2(e.x, e.y, m[0], m[1]) < 40 * 40;
                check(atExit, "they come in at an exit");
                while (s.squadMoving[0] && k++ < 6000) s.step();
                s.squadCenter(0, m);
                check(Plan.d2(m[0], m[1], to[0], to[1]) < 10 * 10, "and walk to where they were sent");
            }
        });
        test("sim.zonebus", new Test() {
            public void run() throws Exception {
                Scenario sc = quick(null, 2048, 1500, 15);
                sc.budget = 100000;
                Town t = sc.buildTown();
                float c = t.sizeM() / 2;
                Plan p = new Plan();
                float[] z = spot(t, p, Plan.ZONE, c, c, new float[]{-1, -1});
                p.items.add(new Plan.Item(Plan.ZONE, z[0], z[1]));
                p.pzX = z[0] + 400;
                p.pzY = z[1];
                Sim s = new Sim(t, sc, p);
                check(s.zoneGuard[0] >= 0 && s.squadAlive[s.zoneGuard[0]] == Sim.ZONE_GUARDS, "the zone has guards");
                check(s.zoneBus[0] >= 0 && s.vType[s.zoneBus[0]] == Sim.V_BUS, "and a bus");
                for (int k = 0; k < 4000 && s.outcome == Sim.RUNNING; k++) {
                    if (k == 720) s.command(Sim.C_ALARM, 0, 0, 0);
                    s.step();
                }
                System.out.println("    zone bus: " + s.bused + " taken out, " + s.sheltered() + " sheltered, " + s.evacuated + " evacuated");
                check(s.bused > 0 && s.zoneBused[0] == s.bused, "the bus took people out: " + s.bused);
                check(s.evacuated >= s.bused, "and they count as evacuated");
            }
        });
        test("mission.events", new Test() {
            public void run() throws Exception {
                int fired = 0;
                java.util.Set<Integer> kinds = new java.util.HashSet<Integer>();
                for (Missions.Mission m : Missions.all()) {
                    Scenario sc = m.scenario();
                    if (sc.events.isEmpty()) continue;
                    Town t = sc.buildTown();
                    Sim s = new Sim(t, sc, new Plan());
                    while (s.evNext < sc.events.size() && s.outcome == Sim.RUNNING) {
                        int k = s.evNext, pop = s.population, budget = s.budget, inf = s.everInfected, squads = s.squads + s.rfN, spans = s.spans;
                        int closed = 0;
                        for (boolean b : s.exitClosed) if (b) closed++;
                        s.step();
                        if (s.evNext == k) continue;
                        Scenario.Event e = sc.events.get(k);
                        check(Math.abs(s.seconds() - e.at) <= 0.5f, m.id + ": on time");
                        String what = m.id + " event " + k;
                        switch (e.type) {
                            case Scenario.Event.BUS: check(s.population >= pop + e.n * 9 / 10, what + ": the bus brought people"); break;
                            case Scenario.Event.FUNDS: check(s.budget == budget + e.n, what + ": money"); break;
                            case Scenario.Event.OUTBREAK: check(s.everInfected >= inf + e.n, what + ": new cases"); break;
                            case Scenario.Event.REINFORCE: check(s.squads + s.rfN > squads, what + ": help came"); break;
                            case Scenario.Event.EXIT_CLOSED: {
                                int now = 0;
                                for (boolean b : s.exitClosed) if (b) now++;
                                check(now == closed + 1, what + ": a road closed");
                                break;
                            }
                            default: {
                                check(s.spans == spans + 1 && s.spUp[spans], what + ": the bridge is up");
                                // it really is a bridge: road over water
                                int road = 0, water = 0;
                                float r = e.n + 12;
                                for (int y = (int) (e.y - r); y <= e.y + r; y += 2)
                                    for (int x = (int) (e.x - r); x <= e.x + r; x += 2) {
                                        if (x < 0 || y < 0 || x >= t.sizeM() || y >= t.sizeM()) continue;
                                        byte cl = t.cell[t.cellAt(x, y)];
                                        if (Plan.d2(x, y, e.x, e.y) < e.n * e.n && (cl == Town.ROAD || cl == Town.PATH)) road++;
                                        if (cl == Town.WATER) water++;
                                    }
                                check(road > 0 && water > 0, what + ": the raised span is on a bridge (road " + road + ", water " + water + ")");
                            }
                        }
                        kinds.add(e.type);
                        fired++;
                    }
                    check(s.evNext == sc.events.size(), m.id + ": every event happened");
                }
                System.out.println("    " + fired + " mission events, " + kinds.size() + " kinds");
                check(kinds.size() == 6, "every kind of event is used");
            }
        });
        test("perf.hitch", new Test() {
            public void run() throws Exception {
                // a big town with the slow kinds of change: zones filling and breached, roadblocks falling, a fence
                // broken, a bridge raised, a road closed; no step should stall on a full rebuild
                Scenario sc = quick("Lindau", 3000, 5000, 22);
                sc.pzCount = 12;
                sc.timeLimit = 100000;
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                float c = t.sizeM() / 2;
                float[] f = spot(t, p, Plan.ROADBLOCK, c - 200, c + 100, new float[]{-1, -1});
                p.items.add(new Plan.Item(Plan.FENCE, f[0] - 20, f[1], f[0] + 20, f[1]));
                float[] z2 = spot(t, p, Plan.ZONE, c + 300, c - 250, new float[]{-1, -1});
                p.items.add(new Plan.Item(Plan.ZONE, z2[0], z2[1]));
                float[] rb = spot(t, p, Plan.ROADBLOCK, c + 60, c + 60, new float[]{-1, -1});
                sc.events.add(new Scenario.Event(Scenario.Event.BRIDGE, 400, rb[0], rb[1], 16, 0, "", ""));
                sc.events.add(new Scenario.Event(Scenario.Event.EXIT_CLOSED, 420, 0, 0, 0, 0, "", ""));
                Sim s = new Sim(t, sc, p);
                play(s, 1200, true);
                com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                long tid = Thread.currentThread().getId();
                int steps = 2400, spread = 0;
                long[] times = new long[steps];
                long a0 = mx.getThreadAllocatedBytes(tid);
                for (int k = 0; k < steps; k++) {
                    if (k == 300) s.fPush[0] += 100000; // the fence goes down
                    long s0 = System.nanoTime();
                    s.step();
                    times[k] = System.nanoTime() - s0;
                    if (s.jobsPending() > 0) spread++;
                }
                long alloc = mx.getThreadAllocatedBytes(tid) - a0;
                long[] sorted = times.clone();
                java.util.Arrays.sort(sorted);
                double worst = sorted[steps - 1] / 1e6, p99 = sorted[steps * 99 / 100] / 1e6, mean = 0;
                for (long v : times) mean += v / 1e6 / steps;
                System.out.printf("    %d steps with field work spread out; step mean %.3f ms, 99th percentile %.2f ms, worst %.2f ms; %d bytes allocated%n",
                        spread, mean, p99, worst, alloc);
                check(s.fHp[0] <= 0 && s.spans == 1, "the fence fell and the bridge went up");
                check(spread >= 20, "field work spread over steps: " + spread);
                check(p99 < 3.0, "no slow steps: 99th percentile " + p99 + " ms");
                check(alloc < 64 * 1024, "no allocation while stepping, got " + alloc + " bytes");
            }
        });
        test("save.jobs", new Test() {
            public void run() throws Exception {
                // saved while field jobs are under way (a bridge just raised, a squad just ordered): loading and
                // playing on gives the same game as playing straight through
                Scenario sc = quick("Kinsale", 2400, 2000, 3);
                Town t = sc.buildTown();
                Plan p = somePlan(t);
                float c = t.sizeM() / 2;
                float[] rb = spot(t, p, Plan.ROADBLOCK, c - 100, c - 100, new float[]{-1, -1});
                sc.events.add(new Scenario.Event(Scenario.Event.BRIDGE, 200, rb[0], rb[1], 14, 100, "", ""));
                Sim straight = new Sim(t, sc, p), half = new Sim(t, sc, p);
                for (Sim s : new Sim[]{straight, half}) {
                    play(s, 796, true);
                    s.command(Sim.C_MOVE, 0, s.squadX[0] - 300, s.squadY[0] + 200);
                    play(s, 6, true);
                }
                check(half.jobsPending() > 0, "jobs under way when saved: " + half.jobsPending());
                SaveIO.Loaded l = SaveIO.fromBytes(SaveIO.toBytes(sc, p, half));
                check(l.sim.hash() == half.hash(), "the same state after loading");
                for (int k = 0; k < 900; k++) {
                    l.sim.step();
                    straight.step();
                    check(l.sim.hash() == straight.hash(), "the same game " + k + " steps on");
                }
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
