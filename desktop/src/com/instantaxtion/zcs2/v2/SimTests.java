package com.instantaxtion.zcs2.v2;

import static com.instantaxtion.zcs2.v2.Tests.check;

/**
 * The battle's rules: infection, water and bridges, havens (gates, breaches, nesting), resupply and ammunition, class
 * buildings, friendly fire, abilities, mutants, the ways a battle ends, the score, determinism, saving mid-battle,
 * allocation and speed.
 */
final class SimTests {
    private SimTests() {
    }

    static Sim sim(Scenario sc, Plan p) throws Exception {
        Town t = sc.buildTown();
        return new Sim(t, sc, p, Layout.spread(t, sc.people));
    }

    static int firstOf(Sim s, byte kind) {
        for (int i = 0; i < s.n; i++) if (s.kind[i] == kind) return i;
        return -1;
    }

    /** Every civilian taken out of town (counted as evacuated): no one left for the zombies. */
    static void evacuateAll(Sim s) {
        for (int i = 0; i < s.n; i++)
            if (s.kind[i] == Sim.K_CIV) {
                s.kind[i] = Sim.K_GONE;
                s.evacuated++;
            }
    }

    /** A plot square round a building, margin plots out. */
    static int[] squareRound(Town t, int b, int margin) {
        Town.Shape sh = t.buildings.get(b);
        int x0 = (int) (sh.x0 / Rules.PLOT) - margin, y0 = (int) (sh.y0 / Rules.PLOT) - margin;
        int x1 = (int) (sh.x1 / Rules.PLOT) + margin, y1 = (int) (sh.y1 / Rules.PLOT) + margin;
        return new int[]{x0, y0, x1, y0, x1, y1, x0, y1};
    }

    static void register() {
        Tests.test("sim.infection", new Tests.Test() {
            public void run() throws Exception {
                Sim s = sim(Tests.scenario(null, 7, 1), new Plan());
                int z = firstOf(s, Sim.K_ZOMBIE);
                check(z >= 0 && s.zombies >= 1, "the outbreak starts");
                check(s.obN >= 1 && s.obN <= Rules.outbreaks(1, Rules.NORMAL), "outbreak points: " + s.obN);
                check(s.zombies <= s.obN * 3 && s.zombies >= s.obN, "1 to 3 zombies a point");
                int c = -1;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV && s.st[i] != Sim.S_SHELTER) { c = i; break; }
                // nobody else near: the zombie has one person to go for
                for (int i = 0; i < s.n; i++)
                    if (i != c && s.kind[i] == Sim.K_CIV && Sim.d2(s.x[i], s.y[i], s.x[z], s.y[z]) < 80 * 80) {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    }
                s.x[c] = s.x[z] + 1;
                s.y[c] = s.y[z];
                int bitten = -1, turned = -1;
                for (int k = 1; k <= 40; k++) {
                    s.step();
                    if (bitten < 0 && s.kind[c] == Sim.K_TURNING) bitten = k;
                    if (turned < 0 && s.kind[c] == Sim.K_ZOMBIE) turned = k;
                }
                check(bitten >= 0 && bitten <= 3, "a bite at once: step " + bitten);
                check(turned > bitten && turned - bitten <= Rules.secs(Rules.TURN_MAX) + 1, "turned 1 to 2 s later: " + (turned - bitten));
                check(turned - bitten >= Rules.secs(Rules.TURN_MIN), "not before 1 s");
            }
        });
        Tests.test("sim.zombie-hp", new Tests.Test() {
            public void run() throws Exception {
                Sim s = sim(Tests.scenario(null, 7, 1), new Plan());
                Tests.run(s, 600);
                check(Math.abs(s.hp - 4) < 0.01f, "4 hp after a minute: " + s.hp);
                int z = firstOf(s, Sim.K_ZOMBIE);
                s.st[z] = Rules.PLATED;
                float before = s.dmg[z];
                s.blast(s.x[z], s.y[z], 0.5f, 3.5f, 0, -1, 0, 0);
                check(s.dmg[z] - before < 0.6f, "plated: 3 less a hit");
                s.blast(s.x[z], s.y[z], 0.5f, 3, Sim.FIRE, -1, 0, 0);
                check(s.dmg[z] - before > 2.5f, "fire ignores plating");
            }
        });
        Tests.test("sim.water", new Tests.Test() {
            public void run() throws Exception {
                Sim s = sim(Tests.scenario(null, 7, 3), new Plan());
                int water = 0;
                for (int c = 0; c < s.W * s.H; c++) if (s.g[c] == Town.WATER) water++;
                check(water > 1000, "the town has a river");
                for (int k = 0; k < 4000 && s.outcome == Sim.RUNNING; k++) {
                    s.step();
                    if (k % 10 != 0) continue;
                    for (int i = 0; i < s.n; i++) {
                        if (s.kind[i] != Sim.K_ZOMBIE && s.kind[i] != Sim.K_CIV && s.kind[i] != Sim.K_OFFICER) continue;
                        int c = s.cellOf(s.x[i], s.y[i]);
                        check(s.g[c] != Town.BUILDING, "nobody walks through buildings");
                        if (s.kind[i] == Sim.K_ZOMBIE && s.st[i] == Rules.DIVER) continue;
                        check(s.g[c] != Town.WATER, "nobody but divers in the water");
                    }
                }
                check(s.zombies + s.kills > 20, "the outbreak spread: " + s.zombies);
            }
        });
        Tests.test("sim.bridges", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Sim s = sim(sc, new Plan());
                Town t = s.town;
                int b = 1;
                for (int k = 1; k <= t.bridges; k++) if (t.bridgeCells[k].length > t.bridgeCells[b].length) b = k;
                check(t.bridgeCells[b].length > 4, "a real bridge");
                // two on the bridge: a zombie and a person
                int z = firstOf(s, Sim.K_ZOMBIE), c = firstOf(s, Sim.K_CIV);
                int cell = t.bridgeCells[b][t.bridgeCells[b].length / 2];
                s.x[z] = s.x[c] = (cell % s.W + 0.5f) * Town.CELL;
                s.y[z] = s.y[c] = (cell / s.W + 0.5f) * Town.CELL;
                s.blast(s.x[z], s.y[z], 5, 0, Sim.HIT_STRUCT, -1, Rules.BRIDGE_HP / 2, 0);
                check(!s.bridgeDown[b] && s.bridgeHp[b] < Rules.BRIDGE_HP, "a blast wears a bridge down");
                s.blast(s.x[z], s.y[z], 5, 0, Sim.HIT_STRUCT, -1, Rules.BRIDGE_HP, 0);
                check(s.bridgeDown[b], "and brings it down");
                for (int k : t.bridgeCells[b]) check(s.g[k] == Town.WATER && (s.pass[k] & Sim.P_ZOM) == 0, "water now");
                check(s.kind[z] != Sim.K_ZOMBIE && s.kind[c] != Sim.K_CIV, "everyone on it drowned");
                // brittle bridges
                Plan p = new Plan();
                p.edge = Rules.EDGE_BRIDGES;
                Sim w = sim(sc, p);
                check(Math.abs(w.bridgeHp[b] - Rules.BRIDGE_HP * Rules.BRITTLE) < 1, "Brittle bridges: 28%");
                // a mine on a bridge, set off by a zombie, hurts it
                int b2 = -1;
                for (int k = 1; k <= t.bridges; k++) if (k != b && t.bridgeCells[k].length > 4) b2 = k;
                if (b2 > 0) {
                    Plan mp = new Plan();
                    int mc = t.bridgeCells[b2][t.bridgeCells[b2].length / 2];
                    mp.hKind.add(Rules.MINE);
                    mp.hCell.add(mc);
                    Sim ms = sim(sc, mp);
                    int mz = firstOf(ms, Sim.K_ZOMBIE);
                    for (int k = 0; k < 50; k++) {
                        if (ms.kind[mz] == Sim.K_ZOMBIE) {
                            ms.x[mz] = (mc % ms.W + 0.5f) * Town.CELL + 1;
                            ms.y[mz] = (mc / ms.W + 0.5f) * Town.CELL;
                        }
                        ms.step();
                    }
                    check(ms.hzState[0] == 2, "the mine went off");
                    check(ms.bridgeHp[b2] < ms.bridgeMax[b2], "mines hurt bridges");
                }
            }
        });
        Tests.test("sim.landlocked", new Tests.Test() {
            public void run() throws Exception {
                Sim s = sim(Tests.scenario(null, 7, 2), new Plan());
                Tests.run(s, 5);
                evacuateAll(s);
                int steps = 0;
                boolean countdown = false;
                while (s.outcome == Sim.RUNNING && steps < 2000) {
                    s.step();
                    steps++;
                    if (s.countdown >= 0) countdown = true;
                }
                check(s.outcome == Sim.WON && s.endReason == Sim.END_LANDLOCKED, "cut off from everyone: won, " + s.endReason);
                check(!countdown, "the straggler countdown waits while the landlocked rule decides");
                float secs = steps * Sim.DT;
                check(secs >= Rules.LANDLOCKED && secs < Rules.LANDLOCKED + 5, "after 60 s: " + secs);
            }
        });
        Tests.test("sim.stragglers", new Tests.Test() {
            public void run() throws Exception {
                Sim s = sim(Tests.scenario(null, 7, 4), new Plan());
                Tests.run(s, 2);
                // a few people in one corner, the zombies far off in the other
                int keep = 0;
                int corner = -1;
                for (int c = s.W * 8 + 8; c < s.W * s.H; c++) if ((s.pass[c] & Sim.P_ZOM) != 0 && (s.pass[c] & Sim.P_HUM) != 0) { corner = c; break; }
                for (int i = 0; i < s.n; i++) {
                    if (s.kind[i] != Sim.K_CIV) continue;
                    if (keep < 10) {
                        s.x[i] = (corner % s.W + 0.5f) * Town.CELL;
                        s.y[i] = (corner / s.W + 0.5f) * Town.CELL;
                        keep++;
                    } else {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    }
                }
                Tests.run(s, 15);
                int far = -1;
                for (int c = 0; c < s.W * s.H; c++)
                    if ((s.pass[c] & Sim.P_ZOM) != 0 && s.scent.d[c] != Field.INF && (far < 0 || s.scent.d[c] > s.scent.d[far])) far = c;
                check(s.scent.d[far] > Sim.CONTACT_CELLS + 60, "far enough: " + (int) s.scent.d[far]);
                for (int i = 0; i < s.n; i++)
                    if (s.kind[i] == Sim.K_ZOMBIE || s.kind[i] == Sim.K_TURNING) { // the turning too: they walk soon
                        s.x[i] = (far % s.W + 0.1f + 0.2f * (i % 4)) * Town.CELL; // apart: the blast below hits one
                        s.y[i] = (far / s.W + 0.5f) * Town.CELL;
                    }
                int started = -1;
                for (int k = 0; k < 200 && started < 0; k++) {
                    s.step();
                    if (s.countdown > 0) started = k;
                }
                check(started >= 0 && started <= Rules.secs(Rules.QUIET) + 12, "10 quiet seconds start the countdown: " + started);
                // a kill resets it
                int z = firstOf(s, Sim.K_ZOMBIE);
                s.blast(s.x[z], s.y[z], 0.3f, 1000, 0, -1, 0, 0);
                check(s.countdown < 0, "a kill stops the countdown");
                int steps = 0;
                while (s.outcome == Sim.RUNNING && steps < 1000) {
                    s.step();
                    steps++;
                }
                check(s.outcome == Sim.WON && s.endReason == Sim.END_STRAGGLERS, "the stragglers collapse: " + s.endReason);
                float secs = steps * Sim.DT;
                check(secs >= Rules.QUIET + Rules.STRAGGLERS - 1 && secs < Rules.QUIET + Rules.STRAGGLERS + 3, "10 + 30 s: " + secs);
                check(s.zombies == 0, "all of them");
            }
        });
        Tests.test("sim.end", new Tests.Test() {
            public void run() throws Exception {
                // every zombie dead: won at once, the score is the share saved
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 25, true), pop);
                Tests.run(s, 3);
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_ZOMBIE || s.kind[i] == Sim.K_TURNING) s.kind[i] = Sim.K_DEAD;
                s.step();
                check(s.outcome == Sim.WON && s.endReason == Sim.END_CLEARED, "cleared: won");
                int saved = s.evacuated;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV && s.st[i] == Sim.S_SHELTER) saved++;
                check(saved == s.saved() && saved > 0, "saved: the sheltered and the evacuated, " + saved);
                check(Math.abs(s.savedShare() - saved / (float) s.startPop) < 1e-6, "the score is the share saved");
                int outside = 0;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV && s.st[i] != Sim.S_SHELTER) outside++;
                check(outside > 0 && saved < s.civs + s.evacuated, "people outside havens aren't saved");
                // too few alive: lost at once
                Sim l = sim(sc, new Plan());
                Tests.run(l, 3);
                int kill = (int) (l.civs - l.startPop * sc.minimum()) + 1;
                for (int i = 0; i < l.n && kill > 0; i++)
                    if (l.kind[i] == Sim.K_CIV) {
                        l.kind[i] = Sim.K_DEAD;
                        kill--;
                    }
                l.step();
                check(l.outcome == Sim.LOST && l.endReason == Sim.END_TOO_FEW, "under the minimum: lost");
                // cleared with too few saved: lost all the same
                Sim m = sim(sc, new Plan());
                Tests.run(m, 3);
                for (int i = 0; i < m.n; i++) if (m.kind[i] == Sim.K_ZOMBIE || m.kind[i] == Sim.K_TURNING) m.kind[i] = Sim.K_DEAD;
                m.step();
                check(m.outcome == Sim.LOST && m.endReason == Sim.END_SAVED_TOO_FEW, "no haven, nobody saved: lost");
            }
        });
        Tests.test("haven.gates", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                for (int gates = 0; gates < 2; gates++) {
                    Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 20, gates == 1), pop);
                    int start = s.sheltered;
                    check(start > 0 && start == s.lay.protectedPop, "people living inside start sheltered: " + start);
                    // only the people: the zombies taken away, so nobody panics
                    for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_ZOMBIE) s.kind[i] = Sim.K_DEAD;
                    s.countdown = -1;
                    int most = 0;
                    for (int k = 0; k < 1200; k++) {
                        s.outcome = Sim.RUNNING;
                        s.step();
                        most = Math.max(most, s.sheltered);
                        for (int i = 0; i < s.n; i++) {
                            if (s.kind[i] != Sim.K_CIV) continue;
                            int c = s.cellOf(s.x[i], s.y[i]);
                            int w = s.lay.wallAt[s.lay.plotOfCell(c)] - 1;
                            if (w >= 0) check(s.lay.wGate[w], "people only cross walls at gates");
                        }
                    }
                    if (gates == 0) check(most == start, "no gate: nobody outside gets in");
                    else check(most > start, "with gates, people nearby walk in: " + start + " -> " + most);
                }
            }
        });
        Tests.test("haven.breach", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = Tests.squareHaven(t, pop, 20, true);
                Layout l = new Layout(t, p, pop);
                int in = -1, out = -1;
                for (int b = 0; b < t.bN; b++) {
                    if (t.bCellN[b] < 3) continue;
                    if (l.bSupply[b] >= 0 && in < 0) in = b;
                    if (l.bSupply[b] < 0 && out < 0) out = b;
                }
                p.addUnit(in, Rules.RIFLEMEN, 0);
                p.addUnit(out, Rules.RIFLEMEN, 0);
                Sim s = new Sim(t, sc, p, pop);
                check(s.uReloads[0] < 0 && s.uDelay[0] == 0, "inside: free reloads, firing at once");
                check(s.uReloads[1] == Rules.OUTSIDE_RELOADS && s.uDelay[1] == Rules.secs(Rules.OUTSIDE_FIRST_SHOT), "outside: 3 reloads, 12 s to set up");
                int sheltered = s.sheltered;
                int w = -1;
                for (int k = 0; k < s.lay.wN; k++) if (!s.lay.wUnder[k] && !s.lay.wGate[k]) { w = k; break; }
                s.damageWall(w, 100);
                check(!s.breached[0] && s.wallHp[w] == s.wallMax[w] - 100, "a dent isn't a breach");
                s.damageWall(w, 1e6f);
                check(s.breached[0], "one wall plot down breaches the whole haven");
                check(s.wallHp[w] == 0 && (s.pass[s.lay.plotOfCell(0) >= 0 ? 0 : 0] >= 0), "a hole");
                int q = s.lay.wPlot[w];
                int hole = (q / s.PW * 2) * s.W + (q % s.PW) * 2;
                check(s.g[hole] == Town.BUILDING || (s.pass[hole] & Sim.P_ZOM) != 0, "zombies can get through the hole");
                int still = 0;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV && s.st[i] == Sim.S_SHELTER) still++;
                check(sheltered > 0 && still == 0, "its people scatter: " + still);
                check(!s.uSupplied[0] && s.uReloads[0] == Rules.OUTSIDE_RELOADS, "units there lose their free reloads");
                check(s.breaches == 1 && s.breachMarks == 1, "a flag where it fell");
            }
        });
        Tests.test("haven.nested", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = Tests.squareHaven(t, pop, 30, true);
                Layout l = new Layout(t, p, pop);
                int c = l.PW / 2;
                p.havens.add(new int[]{c - 10, c - 10, c + 10, c - 10, c + 10, c + 10, c - 10, c + 10});
                Sim s = new Sim(t, sc, p, pop);
                int innerPeople = 0, outerPeople = 0;
                for (int i = 0; i < s.n; i++) {
                    if (s.kind[i] != Sim.K_CIV || s.st[i] != Sim.S_SHELTER) continue;
                    if (s.hv[i] == 2) innerPeople++;
                    else outerPeople++;
                }
                check(innerPeople > 0 && outerPeople > 0, "people in both");
                int w = -1;
                for (int k = 0; k < s.lay.wN; k++) if (s.lay.wHaven[k] == 0 && !s.lay.wUnder[k]) { w = k; break; }
                s.damageWall(w, 1e6f);
                check(s.breached[0] && !s.breached[1], "the outer haven falls, the inner holds");
                int still = 0;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV && s.st[i] == Sim.S_SHELTER) {
                    still++;
                    check(s.hv[i] == 2, "only the inner haven's people are still sheltered");
                }
                check(still == innerPeople, "the inner haven's people stay safe: " + still);
                check(s.shelterOf(c * 2 * s.W + c * 2) == 1, "the middle is still a shelter");
            }
        });
        Tests.test("haven.zombies-attack", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 20, true), pop);
                // nobody left outside: the walls are all they can go for
                for (int i = 0; i < s.n; i++)
                    if (s.kind[i] == Sim.K_CIV && s.st[i] != Sim.S_SHELTER) {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    }
                float before = 0;
                for (int w = 0; w < s.lay.wN; w++) before += s.wallHp[w];
                Tests.run(s, 3000);
                float after = 0;
                for (int w = 0; w < s.lay.wN; w++) after += s.wallHp[w];
                check(after < before, "zombies batter the walls: " + before + " -> " + after);
            }
        });
        Tests.test("units.ammo", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = Tests.squareHaven(t, pop, 20, true);
                Layout l = new Layout(t, p, pop);
                int[] in = new int[3];
                int k = 0;
                for (int b = 0; b < t.bN && k < 3; b++) if (l.bSupply[b] >= 0 && t.bCellN[b] >= 3) in[k++] = b;
                p.addUnit(in[0], Rules.AUTOGUN, 0);
                p.addUnit(in[1], Rules.RIFLEMEN, 0);
                Sim s = new Sim(t, sc, p, pop);
                check(s.uMag[0] == 1000, "an autogun has 1,000 rounds");
                // a zombie in reach of both, tough enough to take every shot
                int z = firstOf(s, Sim.K_ZOMBIE);
                s.uMag[0] = 3;
                s.uMag[1] = 2;
                s.uDelay[0] = s.uDelay[1] = 0;
                for (int step = 0; step < 300; step++) {
                    if (s.kind[z] != Sim.K_ZOMBIE) {
                        z = firstOf(s, Sim.K_ZOMBIE);
                        if (z < 0) break;
                    }
                    s.x[z] = t.bCx[in[0]] + 20;
                    s.y[z] = t.bCy[in[0]];
                    s.dmg[z] = -1000;
                    s.step();
                }
                check(s.uMag[0] == 0, "the autogun ran dry and never reloads, even in a haven: " + s.uMag[0]);
                check(s.uMag[1] > 0 || s.uReloadT[1] > 0, "riflemen in a haven reload: " + s.uMag[1]);
                check(s.uReloads[1] < 0, "as often as they like");
                check(s.uKills[0] == 0, "(nothing killed: the zombie was made tough)");
            }
        });
        Tests.test("classes.work", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario("Mystic", 7, 4);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                int pc = -1;
                for (int b = 0; b < t.bN; b++) if (t.bClass[b] == Rules.CL_PRECINCT || t.bClass[b] == Rules.CL_CIVIC) { pc = b; break; }
                check(pc >= 0, "a precinct");
                Plan none = new Plan();
                Sim s0 = new Sim(t, sc, none, pop);
                check(!s0.works(pc) && s0.PC == 0, "no haven round it: it doesn't work");
                Plan p = new Plan();
                p.havens.add(squareRound(t, pc, 3));
                Layout l = new Layout(t, p, pop);
                for (int w = 0; w < l.wN; w += 7) if (!l.wUnder[w]) p.gates.add(l.wPlot[w]);
                l = new Layout(t, p, pop);
                check(l.bFull[pc] >= 0 && l.classWorks(pc), "wholly inside: it works");
                Sim s = new Sim(t, sc, p, pop);
                check(s.works(pc) && s.PC == 1, "in battle too");
                Tests.run(s, Rules.secs(Rules.PRECINCT_EVERY) * 5 + 2);
                check(s.officers >= 4, "an officer every 2 s: " + s.officers);
                int w = -1;
                for (int k = 0; k < s.lay.wN; k++) if (!s.lay.wUnder[k] && !s.lay.wGate[k]) { w = k; break; }
                s.damageWall(w, 1e6f);
                check(!s.works(pc), "a breach stops it");
                int had = s.officers;
                Tests.run(s, 60);
                check(s.officers <= had, "no more officers");
                // a relay mast reaches farther; a market and a surplus house cut prices
                int relay = -1;
                for (int b = 0; b < t.bN; b++) if (t.bClass[b] == Rules.CL_RELAY) relay = b;
                Plan r = new Plan();
                r.havens.add(squareRound(t, relay, 2));
                int near = -1;
                Layout lr = new Layout(t, r, pop);
                for (int b = 0; b < t.bN; b++)
                    if (b != relay && t.bCellN[b] > 3 && lr.bSupply[b] < 0 && Sim.d2(t.bCx[b], t.bCy[b], t.bCx[relay], t.bCy[relay]) < 200 * 200) near = b;
                check(lr.classWorks(relay) && near >= 0, "a relay mast and a building near it");
                r.addUnit(near, Rules.RIFLEMEN, 0);
                Sim sr = new Sim(t, sc, r, pop);
                float base = Rules.range(Rules.RIFLEMEN, t.bArea[near], t.bHeight[near]);
                check(Math.abs(sr.uRange[0] - base * 1.5f) < 0.01f, "+50% reach near a working relay mast");
            }
        });
        Tests.test("sim.friendly-fire", new Tests.Test() {
            public void run() throws Exception {
                for (int diff = 0; diff < 3; diff += 2) {
                    Scenario sc = Tests.scenario(null, 7, 2);
                    sc.difficulty = diff;
                    Town t = sc.buildTown();
                    int[] pop = Layout.spread(t, sc.people);
                    Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 20, true), pop);
                    int c = firstOf(s, Sim.K_CIV);
                    int w = 0;
                    while (s.lay.wUnder[w]) w++;
                    int q = s.lay.wPlot[w];
                    float wx = (q % s.PW + 0.5f) * Rules.PLOT, wy = (q / s.PW + 0.5f) * Rules.PLOT;
                    // a self-aimed blast (a mortar shell) on a person and a wall
                    s.blast(s.x[c], s.y[c], 40, 30, s.selfFlags(), 0, 0, 30);
                    s.blast(wx, wy, 40, 30, s.selfFlags(), 0, 0, 30);
                    if (diff == Rules.NORMAL) {
                        check(s.kind[c] == Sim.K_CIV, "Normal: mortars spare people");
                        check(s.wallHp[w] == s.wallMax[w], "and walls");
                    } else {
                        check(s.kind[c] != Sim.K_CIV, "Brutal: mortars hit people");
                        check(s.wallHp[w] < s.wallMax[w], "and walls");
                    }
                    // the gunship never hits people or walls
                    int c2 = -1;
                    for (int i = c + 1; i < s.n; i++) if (s.kind[i] == Sim.K_CIV) { c2 = i; break; }
                    float hp = s.wallHp[w];
                    s.blast(s.x[c2], s.y[c2], 12, 40, 0, 0, 0, 0);
                    check(s.kind[c2] == Sim.K_CIV, "the gunship spares people");
                    // a player-aimed strike hits everyone and everything, on every difficulty
                    s.blast(s.x[c2], s.y[c2], 40, 200, Sim.HIT_PEOPLE | Sim.HIT_WALLS | Sim.HIT_STRUCT, 0, 1000, 200);
                    s.blast(wx, wy, 40, 200, Sim.HIT_PEOPLE | Sim.HIT_WALLS | Sim.HIT_STRUCT, 0, 1000, 200);
                    check(s.kind[c2] != Sim.K_CIV && s.killedByUs >= 1, "a bomb kills people");
                    check(s.wallHp[w] < hp, "and breaks walls");
                }
            }
        });
        Tests.test("sim.abilities", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Plan p = new Plan();
                p.abilities[Rules.AB_DROP] = 1;
                p.abilities[Rules.AB_MUSTER] = 1;
                p.abilities[Rules.AB_PINPOINT] = 1;
                Sim s = sim(sc, p);
                check(s.charges[Rules.AB_PINPOINT] == 4, "4 pinpoint charges a level");
                float c = s.town.sizeM() / 2;
                check(s.command(Sim.C_ABILITY, Rules.AB_MUSTER, -1, c, c, c, c) != null, "Muster is locked for 15 s");
                check(s.command(Sim.C_DETONATE, -1, 0, 0, 0, 0, 0) != null, "and Detonate");
                check(s.command(Sim.C_ABILITY, Rules.AB_DROP, -1, c, c, c, c) == null, "an air drop");
                check(s.chargesLeft(Rules.AB_DROP) == 0, "its charge is spent");
                check(s.command(Sim.C_ABILITY, Rules.AB_DROP, -1, c, c, c, c) != null, "none left");
                check(s.command(Sim.C_ABILITY, Rules.AB_BOMB, -1, c, c, c, c) != null, "no levels, no bomb run");
                Tests.run(s, Rules.secs(Rules.AB_DELAY[Rules.AB_DROP]) + 2);
                check(s.officers >= 1 && s.officers < Rules.DROP_TROOPERS, "they land a few at a time: " + s.officers);
                Tests.run(s, Rules.secs(Rules.DROP_SPREAD) + 5);
                check(s.officers == Rules.DROP_TROOPERS || s.dead > 0, "20 troopers: " + s.officers);
                int g = s.grp[firstOf(s, Sim.K_OFFICER)];
                check(s.command(Sim.C_STANCE, g, 1, 0, 0, 0, 0) == null, "Pursue");
                s.step();
                check(s.gStance[g] == 1, "the stance is set");
                Tests.run(s, Rules.secs(Rules.LOCK_SECONDS));
                int civs = s.civs;
                check(s.command(Sim.C_ABILITY, Rules.AB_MUSTER, -1, c, c, c, c) == null, "Muster after 15 s");
                s.step();
                check(s.militia > 0 && s.civs < civs, "people take up arms: " + s.militia);
                check(s.saved() <= s.civs + s.evacuated, "militia aren't saved");
            }
        });
        Tests.test("sim.mutants", new Tests.Test() {
            public void run() throws Exception {
                check(Rules.knotChance(1, Rules.NORMAL) == 0, "no mutants on stage 1");
                check(Rules.knotChance(2, Rules.NORMAL) > 0 && Rules.knotChance(5, Rules.NORMAL) > Rules.knotChance(2, Rules.NORMAL), "more later");
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 25, true), pop);
                Tests.run(s, 900);
                int z = firstOf(s, Sim.K_ZOMBIE);
                check(z >= 0, "zombies");
                s.knotX = s.x[z];
                s.knotY = s.y[z];
                s.knotT = 1;
                s.step();
                check(s.mutants[1] + s.mutants[2] + s.mutants[3] > 0, "a knot mutates the zombies in it");
                // a bloater bursts on a wall: 10% of its walls' strength
                int w = 0;
                while (s.lay.wUnder[w] || s.wallHp[w] < s.wallMax[w]) w++;
                int b = -1;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_ZOMBIE) { b = i; break; }
                s.st[b] = Rules.BLOATER;
                float before = s.wallHp[w];
                s.attackWallForTest(b, w);
                check(Math.abs(s.wallHp[w] - (before - s.wallMax[w] * Rules.BLOATER_WALL)) < 0.01f, "a bloater takes 10%");
                check(s.kind[b] != Sim.K_ZOMBIE, "and is gone");
            }
        });
        Tests.test("sim.determinism", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario("Kinsale", 3, 3);
                Town t = sc.buildTown();
                Bot bot = new Bot(Bot.GOOD, sc, t);
                Plan p = bot.plan();
                Sim a = new Sim(t, sc, p, bot.pop), b = new Sim(t, sc, p.copy(), bot.pop);
                Bot ba = new Bot(Bot.GOOD, sc, t), bb = new Bot(Bot.GOOD, sc, t);
                for (int k = 0; k < 2000; k++) {
                    ba.act(a);
                    bb.act(b);
                    a.step();
                    b.step();
                }
                check(a.hash() == b.hash(), "same inputs, same battle");
                check(a.logN > 0, "commands were given");
                // replayed from the plan and the command log alone
                Sim r = new Sim(t, sc, p.copy(), bot.pop);
                int k = 0;
                while (r.tick < a.tick) {
                    while (k < a.logN && a.logTick[k] == r.tick) {
                        r.command(a.logType[k], a.logA[k], a.logB[k], a.logX0[k], a.logY0[k], a.logX1[k], a.logY1[k]);
                        k++;
                    }
                    r.step();
                }
                check(r.hash() == a.hash(), "the command log replays it");
                Scenario other = sc.copy();
                other.attempt = 1;
                Sim o = new Sim(t, other, p.copy(), bot.pop);
                check(o.obX[0] != a.obX[0] || o.obY[0] != a.obY[0], "a retry moves the outbreak");
            }
        });
        Tests.test("save.midbattle", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario("Lindau", 5, 4);
                Town t = sc.buildTown();
                Bot bot = new Bot(Bot.GOOD, sc, t);
                Plan p = bot.plan();
                Sim a = new Sim(t, sc, p, bot.pop);
                for (int k = 0; k < 900; k++) {
                    bot.act(a);
                    a.step();
                }
                // until a field job is part way
                while (!(a.jobN > 0 && a.jobs[0].started)) a.step();
                byte[] data = SaveIO.toBytes(sc, p, a);
                SaveIO.Loaded l = SaveIO.fromBytes(data);
                check(l.sim.hash() == a.hash(), "read back the same");
                for (int k = 0; k < 900; k++) {
                    a.step();
                    l.sim.step();
                }
                check(l.sim.hash() == a.hash(), "and plays on the same");
                System.out.println("    a saved battle: " + data.length / 1024 + " KB");
                // a damaged save is refused
                data[data.length / 2] ^= 0x55;
                boolean refused = false;
                try {
                    SaveIO.fromBytes(data);
                } catch (java.io.IOException e) {
                    refused = true;
                }
                check(refused, "a damaged save is refused");
                // planning saves too
                SaveIO.Loaded pl = SaveIO.fromBytes(SaveIO.toBytes(sc, p, null));
                check(pl.sim == null && pl.plan.havens.size() == 1 && pl.plan.uBld.n == p.uBld.n, "a plan saves");
            }
        });
        Tests.test("perf.alloc", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario("Mystic", 9, 4);
                Town t = sc.buildTown();
                Bot bot = new Bot(Bot.GOOD, sc, t);
                Sim s = new Sim(t, sc, bot.plan(), bot.pop);
                Tests.run(s, 1500);
                final Sim fs = s;
                long bytes = Tests.allocatedBy(new Runnable() {
                    public void run() {
                        Tests.run(fs, 1500);
                    }
                });
                check(bytes == 0, "nothing allocated in 1,500 steps: " + bytes);
            }
        });
        Tests.test("perf.5000", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario("Lindau", 11, 5);
                Town t = sc.buildTown();
                Bot bot = new Bot(Bot.GOOD, sc, t);
                Sim s = new Sim(t, sc, bot.plan(), bot.pop);
                check(s.startPop >= 5000, "5,000 people or more: " + s.startPop);
                Tests.run(s, 200);
                long worst = 0, total = 0;
                int steps = 0, most = 0;
                for (int k = 0; k < 3000 && s.outcome == Sim.RUNNING; k++) {
                    long t0 = System.nanoTime();
                    s.step();
                    long d = System.nanoTime() - t0;
                    total += d;
                    worst = Math.max(worst, d);
                    steps++;
                    most = Math.max(most, s.civs + s.zombies + s.officers);
                }
                double avg = total / 1e6 / steps;
                System.out.printf("    %d agents at most: a step %.2f ms on average, worst %.1f ms (at 4x, %d steps a second: %.0f%% of a core)%n",
                        most, avg, worst / 1e6, 40, avg * 40 / 10);
                check(avg < 3, "a step under 3 ms on average: " + avg);
            }
        });
    }
}
