package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

/** 1.8: the battle arc (Battles): phases, the chain of response, digging in, waves. Names start "battle" (./test.sh battle). */
final class BattleTests {
    private BattleTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    /** An outbreak of n in a small country's capital, in fast-forward, played for some game hours. */
    static World war(int n, float hours) {
        World w = Balance.setup(Tests.content(), 768, 5, n);
        w.setStrategic(true);
        for (int k = 0; k < hours * 60 / World.STRATEGIC_DT; k++) w.step();
        return w;
    }

    static void define() {
        Tests.add("battle: a fight is followed as one battle, through its phases", new Tests.T() {
            public void run() {
                World w = war(4000, 12);
                java.util.List<Battles.Battle> all = new java.util.ArrayList<Battles.Battle>(w.battles.done);
                all.addAll(w.battles.live);
                check(!all.isEmpty(), "a battle was fought");
                boolean past = false;
                for (Battles.Battle b : all) {
                    check(b.peakZ >= Battles.MIN_Z && b.peakArmed > 0, "both sides counted: " + b.peakZ + " vs " + b.peakArmed);
                    if (b.phase != Battles.CONTACT || b.result != Battles.OPEN) past = true;
                }
                check(past, "a battle went past first contact");
                check(w.battles.longest() >= 60, "the fighting lasted at least a game hour: " + w.battles.longest());
            }
        });
        Tests.add("battle: police first, then the Guard, then the army", new Tests.T() {
            public void run() {
                World w = ArsenalTests.world(41);
                Battles b = w.battles;
                check(!b.begun() && b.stage() == 1, "no fighting yet: police only");
                b.firstT = (float) w.time;
                check(b.stage() == 1, "first contact: the police");
                b.firstT = (float) w.time - w.rule("guardDelay", 120) - 1;
                check(b.stage() == 2, "then the National Guard: " + b.stage() + " t=" + w.time + " first=" + b.firstT + " on=" + b.on());
                b.firstT = (float) w.time - w.rule("armyDelay", 360) - 1;
                check(b.stage() == 3, "then the army");
                Tests.content().setRule("battleArc", 0);
                b.firstT = (float) w.time;
                check(b.stage() == 3, "without the battle arc, everyone at once (as before)");
                Tests.content().setRule("battleArc", 1);
            }
        });
        Tests.add("battle: a big horde comes at a held line in waves", new Tests.T() {
            public void run() {
                World w = ArsenalTests.world(43);
                float[] p = ArsenalTests.spot(w);
                int s = w.r.sectorOfPx(p[0], p[1]);
                Battles.Battle bt = new Battles.Battle();
                bt.x = w.sec.cx(s);
                bt.y = w.sec.cy(s);
                bt.phase = Battles.FIREFIGHT;
                bt.armed = 200;
                w.battles.live.add(bt);
                Strategic.Horde h = new Strategic.Horde();
                h.count = 3000;
                int wave = w.battles.wave(h, s);
                check(wave < h.count && wave >= 200, "a wave, not the whole horde: " + wave);
                check(bt.waves == 1, "the wave counted");
                h.count = 300;
                check(w.battles.wave(h, s) == 300, "a small horde comes on all at once");
                h.count = 3000;
                Tests.content().setRule("battleArc", 0);
                check(w.battles.wave(h, s) == 3000, "without the battle arc, all at once");
                Tests.content().setRule("battleArc", 1);
                bt.phase = Battles.ROUT;
                check(w.battles.wave(h, s) == 3000, "a broken line is overrun at once");
            }
        });
        Tests.add("battle: far outnumbered lines are pressed harder", new Tests.T() {
            public void run() {
                check(Forces.pressure(100, 100) == 1, "even: as ever");
                check(Forces.pressure(2000, 100) > 1.5f, "twenty to one: pressed");
                check(Forces.pressure(1000000, 10) == 3, "capped");
            }
        });
        Tests.add("battle: troops in contact dig in and lose fewer", new Tests.T() {
            public void run() {
                World w = war(4000, 4);
                float best = 1;
                for (Region.Facility f : w.r.facilities) if (f.pool != null) best = Math.min(best, w.battles.lossMul(f));
                check(best < 0.8f, "someone dug in: loss multiplier " + best);
                // and the battle survives a save
                try {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    w.battles.save(new DataOutputStream(bo));
                    Battles copy = new Battles(w);
                    copy.load(new DataInputStream(new ByteArrayInputStream(bo.toByteArray())));
                    check(copy.live.size() == w.battles.live.size() && copy.firstT == w.battles.firstT, "saved and loaded");
                    for (int k = 0; k < copy.live.size(); k++)
                        check(copy.live.get(k).id == w.battles.live.get(k).id && copy.live.get(k).phase == w.battles.live.get(k).phase, "battle " + k + " the same");
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            }
        });
        Tests.add("battle: a big war lasts and keeps up", new Tests.T() {
            public void run() {
                // thousands of the dead against the army round the capital: a long fight, neither side gone at once,
                // each fast-forward step cheap
                World w = Balance.setup(Tests.content(), 768, 9, 8000);
                w.setStrategic(true);
                long t0 = System.nanoTime();
                int steps = (int) (12 * 60 / World.STRATEGIC_DT);
                for (int k = 0; k < steps; k++) w.step();
                double ms = (System.nanoTime() - t0) / 1e6 / steps;
                int dead = w.totalZombies() + w.strat.hordeTotal();
                check(dead > 0, "not over in twelve game hours");
                check(w.forces.total(Ents.SOLDIER) + w.forces.total(Ents.COP) > 0, "the armed are still fighting");
                check(ms < 50, "a fast-forward step takes " + ms + " ms");
            }
        });
        Tests.add("battle: a falling line picks a bridge, a river or the town's edge", new Tests.T() {
            public void run() {
                World w = ArsenalTests.world(47);
                RoadGraph g = w.r.roads;
                int e = -1;
                for (int k = 0; k < g.edgeCount && e < 0; k++) if (g.ebridge[k] && g.ealive[k]) e = k;
                check(e >= 0, "the map has a bridge");
                float mx = (g.nx[g.ea[e]] + g.nx[g.eb[e]]) / 2, my = (g.ny[g.ea[e]] + g.ny[g.eb[e]]) / 2;
                float dx = g.nx[g.eb[e]] - g.nx[g.ea[e]], dy = g.ny[g.eb[e]] - g.ny[g.ea[e]], l = (float) Math.hypot(dx, dy);
                dx /= l;
                dy /= l;
                // standing 600 px short of the bridge, falling back towards it
                float[] p = w.battles.lineBehind(mx - dx * 600, my - dy * 600, dx, dy, 1200);
                check(p[2] == 1 || p[2] == 3, "the line goes to the bridge or the far bank: kind " + p[2]);
                float[] open = w.battles.lineBehind(mx - dx * 600, my - dy * 600, -dx, -dy, 1200);
                check(open[2] != 1, "not to a bridge behind the dead");
            }
        });
        Tests.add("battle: ammunition goes up to the front by truck", new Tests.T() {
            public void run() {
                World w = ArsenalTests.world(53);
                Region.Facility depot = null, police = null;
                for (Region.Facility f : w.r.facilities) {
                    if (depot == null && (f.kind == Region.F_BASE || f.kind == Region.F_ARMORY)) depot = f;
                    if (police == null && f.kind == Region.F_POLICE) police = f;
                }
                check(depot != null && police != null, "a depot and a station");
                depot.ammo = 50000;
                float before = depot.ammo;
                boolean sent = w.logistics.ammoRun(depot, police, 6000);
                check(sent, "a convoy set off");
                check(!w.logistics.ammoRun(depot, police, 6000), "one at a time");
                check(depot.ammo < before, "the load left the depot");
            }
        });
    }
}
