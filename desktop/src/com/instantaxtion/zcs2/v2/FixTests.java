package com.instantaxtion.zcs2.v2;

import static com.instantaxtion.zcs2.v2.Tests.check;

import java.io.IOException;

/**
 * 3.1 fixes, each with the case that showed it: a haven round the whole map, barriers zombies never touched, gates on
 * 45 degree sides that led nowhere, lift choppers saving people with no haven, guns firing at the dead, gunfire lost
 * in a save, airlifts taking the sheltered, the adaptive assist stuck high and plans over budget, people aboard a
 * chopper counted nowhere, zombies frozen on gates, and the smaller ones (wary people and lanes, the gun chopper on
 * Brutal, blasts adding up on people).
 */
final class FixTests {
    private FixTests() {
    }

    static Sim sim(Scenario sc, Plan p) throws Exception {
        return SimTests.sim(sc, p);
    }

    static void register() {
        Tests.test("fix.haven-whole-map", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 1);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Layout l = new Layout(t, new Plan(), pop);
                int PW = l.PW, PH = l.PH;
                // a lasso round the whole map (and past it) keeps off the edge
                float s = t.sizeM();
                float[] xy = {-50, -50, s + 50, -50, s + 50, s + 50, -50, s + 50};
                int[] poly = Layout.snapLasso(xy, 4, PW, PH);
                check(poly != null && Layout.offEdge(poly, PW, PH), "the lasso is kept off the map's edge");
                check(l.canAddHaven(poly) == null, "and may be added: " + l.canAddHaven(poly));
                int[] edge = {0, 0, PW - 1, 0, PW - 1, PH - 1, 0, PH - 1};
                check(l.canAddHaven(edge) != null, "a haven on the edge plots is refused");
                // with it planned: an outbreak all the same, and no win on the first step
                Plan p = new Plan();
                p.havens.add(poly);
                Sim a = new Sim(t, sc, p, pop);
                check(a.obN > 0 && a.zombies > 0, "an outbreak outside the haven: " + a.obN);
                Tests.run(a, 3);
                check(a.outcome == Sim.RUNNING, "not over at once: " + a.endReason);
                // a plan from before the rule (walls on the edge plots, every home and road out walled in)
                Plan old = new Plan();
                old.havens.add(edge);
                Sim b = new Sim(t, sc, old, pop);
                check(b.obN > 0 && b.zombies > 0, "still an outbreak: " + b.obN);
                Tests.run(b, 3);
                check(b.outcome == Sim.RUNNING || b.endReason != Sim.END_CLEARED, "no instant clear");
                // every stage size and both difficulties: never zero outbreak points
                for (int stage = 1; stage <= 3; stage++) {
                    Scenario s2 = Tests.scenario(null, 11 + stage, stage);
                    Town t2 = s2.buildTown();
                    int[] pop2 = Layout.spread(t2, s2.people);
                    Layout l2 = new Layout(t2, new Plan(), pop2);
                    Plan p2 = new Plan();
                    p2.havens.add(new int[]{0, 0, l2.PW - 1, 0, l2.PW - 1, l2.PH - 1, 0, l2.PH - 1});
                    check(new Sim(t2, s2, p2, pop2).obN > 0, "stage " + stage + ": an outbreak");
                }
            }
        });
        Tests.test("fix.barriers-attacked", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = Tests.squareHaven(t, pop, 12, true);
                Layout l0 = new Layout(t, p, pop);
                int c = l0.PW / 2, r = 20;
                p.barriers.add(new int[]{c - r, c - r, c + r, c - r});
                p.barriers.add(new int[]{c + r, c - r, c + r, c + r});
                p.barriers.add(new int[]{c + r, c + r, c - r, c + r});
                p.barriers.add(new int[]{c - r, c + r, c - r, c - r});
                Sim s = new Sim(t, sc, p, pop);
                Layout l = s.lay;
                int barriers = 0;
                for (int w = 0; w < l.wN; w++) if (l.wHaven[w] < 0) barriers++;
                check(barriers > 100, "a ring of barriers: " + barriers);
                // nobody outside the haven: the zombies outside the ring can only want the haven
                for (int i = 0; i < s.n; i++)
                    if (s.kind[i] == Sim.K_CIV && s.st[i] != Sim.S_SHELTER) {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    }
                // zombies just outside the ring
                int out = -1;
                for (int d = r + 3; d < r + 12 && out < 0; d++)
                    for (int x = c - r; x <= c + r && out < 0; x++) {
                        int cell = (c - d) * 2 * s.W + x * 2;
                        if ((s.pass[cell] & Sim.P_ZOM) != 0) out = cell;
                    }
                check(out >= 0, "ground outside the ring");
                Tests.run(s, 12);
                for (int i = 0; i < s.n; i++)
                    if (s.kind[i] == Sim.K_ZOMBIE) {
                        s.x[i] = (out % s.W + 0.5f) * Town.CELL;
                        s.y[i] = (out / s.W + 0.5f) * Town.CELL;
                    }
                Tests.run(s, 25);
                check(s.scent.d[out] != Field.INF, "the haven's scent crosses the barriers (it read unreachable)");
                boolean hit = false;
                for (int k = 0; k < 3000 && !hit && s.outcome == Sim.RUNNING; k++) {
                    s.step();
                    for (int w = 0; w < l.wN; w++) if (l.wHaven[w] < 0 && s.wallHp[w] < s.wallMax[w]) hit = true;
                }
                check(hit, "zombies batter the barriers");
                // a bloater bursts on a barrier like on a haven's wall
                Sim b = new Sim(t, sc, p, pop);
                int w = -1;
                for (int k = 0; k < b.lay.wN && w < 0; k++) if (b.lay.wHaven[k] < 0 && !b.lay.wUnder[k]) w = k;
                int z = SimTests.firstOf(b, Sim.K_ZOMBIE);
                b.st[z] = Rules.BLOATER;
                b.attackWallForTest(z, w);
                check(Math.abs(b.wallHp[w] - b.wallMax[w] * (1 - Rules.BLOATER_WALL)) < 1, "a bloater bursts on it: " + b.wallHp[w]);
                check(b.kind[z] != Sim.K_ZOMBIE, "and is gone");
                // a fallen barrier opens the way
                b.damageWall(w, 1e9f);
                check(b.wallHp[w] == 0, "down");
            }
        });
        Tests.test("fix.gates-every-side", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Layout l0 = new Layout(t, new Plan(), pop);
                int c = l0.PW / 2, h = 14;
                float m = (c + 0.5f) * Rules.PLOT;
                int[][] shapes = new int[5][];
                shapes[0] = new int[]{c, c - h, c + h, c, c, c + h, c - h, c}; // a diamond: every side at 45 degrees
                shapes[1] = new int[]{c - h, c - h, c + h, c - h, c + h, c + h, c - h, c + h}; // a square
                float[] circle = new float[2 * 60];
                for (int k = 0; k < 60; k++) {
                    circle[k * 2] = m + 130 * (float) Math.cos(k * Math.PI / 30);
                    circle[k * 2 + 1] = m + 130 * (float) Math.sin(k * Math.PI / 30);
                }
                shapes[2] = Layout.snapLasso(circle, 60, l0.PW, l0.PH); // a real lasso: sides at 0 and 45 degrees
                shapes[3] = Layout.snapLasso(circle, 60, l0.PW, l0.PH, (float) Math.toRadians(30)); // streets at 30
                float[] blob = {m - 150, m - 60, m - 20, m - 140, m + 130, m - 90, m + 160, m + 40, m + 30, m + 150, m - 120, m + 90};
                shapes[4] = Layout.snapLasso(blob, 6, l0.PW, l0.PH);
                String[] names = {"diamond", "square", "lasso", "lasso at 30", "blob"};
                for (int sh = 0; sh < shapes.length; sh++) {
                    check(shapes[sh] != null, names[sh] + ": an outline");
                    Plan p = new Plan();
                    p.havens.add(shapes[sh]);
                    Layout l = new Layout(t, p, pop);
                    int accepted = 0, open = 0, wide = 0;
                    for (int w = 0; w < l.wN; w++) {
                        if (l.wUnder[w] || l.openCells(l.wPlot[w]) < 4) continue;
                        open++;
                        int q = l.wPlot[w];
                        if (l.gateProblem(q) != null) continue;
                        Plan g = Plan.fromBytes(p.toBytes());
                        g.gates.add(q);
                        Layout lg = new Layout(t, g, pop);
                        check(lg.hGates[0] == 1 && lg.costGates == Rules.GATE_COST, names[sh] + ": one gate, one price");
                        check(leadsOut(lg, 0), names[sh] + ": the gate at plot " + q + " lets people out and in");
                        check(scentReaches(lg, 0), names[sh] + ": zombies can reach the gate at plot " + q);
                        accepted++;
                        if (lg.gateOpening(q).length > 1) wide++;
                    }
                    check(accepted >= open * 3 / 4, names[sh] + ": most open wall plots take a working gate: " + accepted + " of " + open);
                    if (sh == 0) check(wide > accepted / 2, "on a diamond most gates need a second plot: " + wide);
                }
                // in battle: people walk out through a diamond's gates (the gate field reaches outside)
                Plan p = new Plan();
                p.havens.add(shapes[0]);
                Layout l = new Layout(t, p, pop);
                for (int w = 0; w < l.wN; w += 9) if (l.gateProblem(l.wPlot[w]) == null) p.gates.add(l.wPlot[w]);
                Sim s = new Sim(t, sc, p, pop);
                int reached = 0, gates = 0;
                for (int w = 0; w < s.lay.wN; w++) {
                    if (!s.lay.wGate[w] || s.lay.wGateOf[w] != s.lay.wPlot[w]) continue;
                    gates++;
                    if (outsideNeighbourReached(s, w)) reached++;
                }
                check(gates >= 4 && reached == gates, "every gate leads people in: " + reached + " of " + gates);
                // a barrier takes no gate; a refused plot says why
                check(s.lay.gateProblem(-1) != null, "no wall, no gate");
            }
        });
        Tests.test("fix.lift-chopper", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                // no haven: it takes nobody (it used to fly them out as saved)
                Sim a = new Sim(t, sc, new Plan(), pop);
                int civ = -1;
                for (int i = 0; i < a.n && civ < 0; i++) if (a.kind[i] == Sim.K_CIV) civ = i;
                a.vType[0] = Sim.V_LIFT;
                a.vState[0] = 2;
                a.vX[0] = a.x[civ];
                a.vY[0] = a.y[civ];
                Tests.run(a, 200);
                check(a.aboard() == 0 && a.evacuated == 0, "no haven: nobody boards (" + a.aboard() + " aboard, " + a.evacuated + " out)");
                // two havens: the one it makes for falls, it makes for the other
                Plan p = new Plan();
                Layout l0 = new Layout(t, p, pop);
                int c = l0.PW / 2;
                p.havens.add(new int[]{c - 30, c - 8, c - 14, c - 8, c - 14, c + 8, c - 30, c + 8});
                p.havens.add(new int[]{c + 14, c - 8, c + 30, c - 8, c + 30, c + 8, c + 14, c + 8});
                Sim s = new Sim(t, sc, p, pop);
                s.vType[0] = Sim.V_LIFT;
                s.vState[0] = 3;
                s.vLoad[0] = 10;
                s.vX[0] = s.lay.hCx[0];
                s.vY[0] = s.lay.hCy[0] - 300;
                s.vCarried[0] = 0;
                s.vTx[0] = s.lay.hCx[0];
                s.vTy[0] = s.lay.hCy[0];
                int alive0 = s.civs + s.evacuated;
                check(s.aboard() == 10, "ten aboard");
                check(Math.abs(s.aliveShare() - (alive0 + 10) / (float) s.startPop) < 1e-6f, "the people aboard count as alive");
                int w0 = -1;
                for (int w = 0; w < s.lay.wN && w0 < 0; w++) if (s.lay.wHaven[w] == 0 && !s.lay.wUnder[w]) w0 = w;
                s.damageWall(w0, 1e9f);
                check(s.breached[0], "the first haven falls");
                int ev0 = s.evacuated, in1 = 0;
                Tests.run(s, 1);
                check(s.vCarried[0] == 1, "it makes for the other haven");
                for (int k = 0; k < 2000 && s.vLoad[0] > 0 && s.outcome == Sim.RUNNING; k++) s.step();
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV && s.hv[i] == 2) in1++;
                check(s.vLoad[0] == 0 && s.evacuated == ev0, "set down, not flown out: " + s.evacuated + " vs " + ev0);
                check(in1 >= 10, "in the second haven: " + in1);
                // the battle ends with people aboard: they are saved
                Sim e = new Sim(t, sc, p, pop);
                e.vType[0] = Sim.V_LIFT;
                e.vState[0] = 3;
                e.vLoad[0] = 7;
                e.vX[0] = e.lay.hCx[0];
                e.vY[0] = e.lay.hCy[0] - 500;
                e.vCarried[0] = 0;
                e.vTx[0] = e.lay.hCx[0];
                e.vTy[0] = e.lay.hCy[0];
                int before = e.saved();
                for (int i = 0; i < e.n; i++) if (e.kind[i] == Sim.K_ZOMBIE) e.kind[i] = Sim.K_DEAD;
                Tests.run(e, 2);
                check(e.outcome != Sim.RUNNING && e.saved() == before + 7, "aboard at the end: saved (" + e.saved() + " vs " + before + ")");
            }
        });
        Tests.test("fix.no-shooting-the-dead", new Tests.Test() {
            public void run() throws Exception {
                Sim s = sim(Tests.scenario(null, 7, 2), new Plan());
                Tests.run(s, 2);
                int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
                float zx = s.x[z], zy = s.y[z];
                check(s.nearestZombieForTest(zx, zy, 5) >= 0, "a zombie there");
                // killed in the middle of a step: the hash still lists it until the next step
                for (int i = 0; i < s.n; i++)
                    if (s.kind[i] == Sim.K_ZOMBIE && Sim.d2(s.x[i], s.y[i], zx, zy) < 30 * 30) s.blast(s.x[i], s.y[i], 0.1f, 1e6f, 0, -1, 0, 0);
                int found = s.nearestZombieForTest(zx, zy, 30);
                check(found < 0 || s.kind[found] == Sim.K_ZOMBIE, "the dead aren't targets: " + found);
                // its slot reused (an officer) the same step
                int i = s.spawn();
                s.kind[i] = Sim.K_OFFICER;
                s.x[i] = zx;
                s.y[i] = zy;
                found = s.nearestZombieForTest(zx, zy, 30);
                check(found < 0 || s.kind[found] == Sim.K_ZOMBIE, "nor whoever took the slot");
                // a person bitten this step isn't the nearest person any more
                int c = SimTests.firstOf(s, Sim.K_CIV);
                s.kind[c] = Sim.K_TURNING;
                int h = s.nearestHumanForTest(s.x[c], s.y[c], 1);
                check(h < 0 || s.kind[h] == Sim.K_CIV || s.kind[h] == Sim.K_OFFICER, "the turning aren't people to chase: " + h);
                // riflemen after a kill this step: every shot at a live zombie
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = new Plan();
                int big = 0;
                for (int b = 1; b < t.bN; b++) if (t.bArea[b] > t.bArea[big]) big = b;
                p.addUnit(big, Rules.RIFLEMEN, 0);
                Sim u = new Sim(t, sc, p, pop);
                Tests.run(u, 1);
                int zz = SimTests.firstOf(u, Sim.K_ZOMBIE);
                u.x[zz] = u.uX[0] + 10;
                u.y[zz] = u.uY[0];
                u.uDelay[0] = 0;
                u.uTarget[0] = zz;
                u.kind[zz] = Sim.K_DEAD; // as if killed earlier this step
                int mag = u.uMag[0];
                u.step();
                check(u.uTarget[0] != zz, "no shots at a dead target");
                check(u.uMag[0] == mag || u.uTarget[0] < 0 || u.kind[u.uTarget[0]] == Sim.K_ZOMBIE || u.uTarget[0] == -1, "rounds only on the living");
            }
        });
        Tests.test("fix.gunfire-saved", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Sim s = sim(sc, new Plan());
                Tests.run(s, 5);
                int c = SimTests.firstOf(s, Sim.K_CIV);
                long quiet = s.hash();
                // gunfire just now next to someone calm
                int cb = Math.min(s.CH - 1, (int) (s.y[c] / Sim.COARSE)) * s.CW + Math.min(s.CW - 1, (int) (s.x[c] / Sim.COARSE));
                s.noiseTick[cb] = s.tick;
                s.noiseX[cb] = s.x[c] + 5;
                s.noiseY[cb] = s.y[c];
                check(s.hash() != quiet, "the hash covers gunfire still heard");
                byte[] data = SaveIO.toBytes(sc, s.plan, s);
                Sim r = SaveIO.fromBytes(data).sim;
                check(r.hash() == s.hash(), "read back the same");
                for (int k = 0; k < 40; k++) {
                    s.step();
                    r.step();
                }
                check(r.hash() == s.hash(), "and plays on the same (gunfire was forgotten by a load)");
            }
        });
        Tests.test("fix.airlift-outside-only", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                int b = -1;
                for (int k = 0; k < t.bN; k++)
                    if (pop[k] > 0 && t.bArea[k] > 200 && (b < 0 || Math.abs(t.bCx[k] - t.sizeM() / 2) + Math.abs(t.bCy[k] - t.sizeM() / 2)
                            < Math.abs(t.bCx[b] - t.sizeM() / 2) + Math.abs(t.bCy[b] - t.sizeM() / 2))) b = k;
                t.bClass[b] = Rules.CL_AIRLIFT;
                Plan p = new Plan();
                p.havens.add(SimTests.squareRound(t, b, 4));
                Sim s = new Sim(t, sc, p, pop);
                check(s.works(b), "the airlift works");
                // nobody outside: the sheltered stay
                for (int i = 0; i < s.n; i++)
                    if (s.kind[i] == Sim.K_CIV && s.st[i] != Sim.S_SHELTER) {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    }
                int ev = s.evacuated, sh = s.sheltered;
                check(sh > 0, "people in the haven");
                Tests.run(s, 40);
                check(s.evacuated == ev, "the sheltered aren't flown out: " + (s.evacuated - ev));
                // someone outside near it is
                int i = s.spawn();
                s.kind[i] = Sim.K_CIV;
                s.st[i] = Sim.S_CALM;
                int door = -1;
                Layout l = s.lay;
                for (int cell = 0; cell < s.W * s.H && door < 0; cell++) {
                    if ((s.pass[cell] & Sim.P_ZOM) == 0 || l.havenOfCell(cell) >= 0) continue;
                    if (Sim.d2((cell % s.W + 0.5f) * Town.CELL, (cell / s.W + 0.5f) * Town.CELL, t.bCx[b], t.bCy[b]) < 150 * 150) door = cell;
                }
                s.x[i] = (door % s.W + 0.5f) * Town.CELL;
                s.y[i] = (door / s.W + 0.5f) * Town.CELL;
                Tests.run(s, 4);
                check(s.evacuated == ev + 1, "someone outside is: " + (s.evacuated - ev));
            }
        });
        Tests.test("fix.adaptive-and-budget", new Tests.Test() {
            public void run() throws Exception {
                Progress pr = new Progress();
                Scenario sc = Tests.scenario(null, 7, 1);
                sc.id = "test:1";
                sc.adaptive = true;
                for (int k = 0; k < 6; k++) pr.record(sc, false, 0);
                check(pr.get(Progress.key(sc)).losses == Rules.ASSIST_MAX, "losses stop at the assist's top: " + pr.get(Progress.key(sc)).losses);
                pr.applyTo(sc);
                check(sc.assist == Rules.ASSIST_MAX, "assist 3");
                pr.record(sc, true, 0.3f);
                pr.applyTo(sc);
                check(sc.assist == Rules.ASSIST_MAX - 1, "a win after five losses lowers it: " + sc.assist);
                // a plan the stage can't pay for
                Scenario rich = Tests.scenario(null, 7, 1);
                rich.assist = 3;
                Town t = rich.buildTown();
                int[] pop = Layout.spread(t, rich.people);
                Plan p = Tests.squareHaven(t, pop, 20, true);
                Layout l = new Layout(t, p, pop);
                int moneyRich = rich.money(l.population);
                Scenario poor = Tests.scenario(null, 7, 1);
                int moneyPoor = poor.money(l.population);
                for (int k = 0; l.total <= moneyPoor && k < l.wN; k++) {
                    p.setLevel(l.wPlot[k], Rules.WALL_LEVELS);
                    l = new Layout(t, p, pop);
                }
                check(l.total > moneyPoor && l.total <= moneyRich, "a plan between the two: " + l.total + " " + moneyPoor + " " + moneyRich);
                check(Sim.budgetProblem(rich, l) == null, "affordable with the assist");
                check(Sim.budgetProblem(poor, l) != null, "over without it: refused");
                Plan sp = new Plan();
                sp.abilities[Rules.AB_DROP] = 5;
                check(Sim.budgetProblem(poor, new Layout(t, sp, pop)) != null, "skill points overspent: refused");
                // a battle saved with a plan its stage can't pay for doesn't load
                Sim s = new Sim(t, rich, p, pop);
                byte[] data = SaveIO.toBytes(poor, p, s);
                boolean refused = false;
                try {
                    SaveIO.fromBytes(data);
                } catch (IOException e) {
                    refused = e.getMessage() != null && e.getMessage().contains("more than");
                }
                check(refused, "an over-budget battle is refused on load");
            }
        });
        Tests.test("fix.ready-over-budget", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                UiTests.go(r, "planning");
                Play p = r.game.play;
                p.plan.abilities[Rules.AB_DROP] = Rules.AB_MAX_LEVEL;
                p.plan.abilities[Rules.AB_BOMB] = Rules.AB_MAX_LEVEL;
                p.relayout();
                check(p.spLeft() < 0, "skill points overspent: " + p.spLeft());
                r.frame(1 / 60f);
                r.mustTap(Play.A_READY, 0);
                if (p.readyWarn) r.mustTap(Play.A_READY_ANYWAY, 0);
                check(p.sim == null, "Ready refused");
                check(r.game.toastText() != null && r.game.toastText().contains("skill point"), "saying why: " + r.game.toastText());
                check(p.overBudgetAt != 0, "and the figure flashes");
                r.frame(1 / 60f);
            }
        });
        Tests.test("fix.gate-zombie-steps-off", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 15, true), pop);
                int gw = -1;
                for (int w = 0; w < s.lay.wN && gw < 0; w++) if (s.lay.wGate[w]) gw = w;
                int q = s.lay.wPlot[gw];
                int cell = -1;
                for (int k = 0; k < 4 && cell < 0; k++) {
                    int c = ((q / s.PW) * 2 + k / 2) * s.W + (q % s.PW) * 2 + k % 2;
                    if (s.pass[c] == Sim.P_HUM) cell = c;
                }
                check(cell >= 0, "a gate cell");
                // a person bitten on the gate turns there
                int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
                s.x[z] = (cell % s.W + 0.5f) * Town.CELL;
                s.y[z] = (cell / s.W + 0.5f) * Town.CELL;
                Tests.run(s, 30);
                int at = s.cellOf(s.x[z], s.y[z]);
                check(s.kind[z] != Sim.K_ZOMBIE || (s.pass[at] & Sim.P_ZOM) != 0, "it stepped off the gate");
            }
        });
        Tests.test("fix.small", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                // wary people follow a lane they stand in
                Sim base = new Sim(t, sc, new Plan(), pop);
                int c = -1;
                for (int i = 0; i < base.n && c < 0; i++) if (base.kind[i] == Sim.K_CIV && base.st[i] != Sim.S_SHELTER) c = i;
                float cx = base.x[c], cy = base.y[c];
                Plan lp = new Plan();
                lp.lanes.add(new float[]{cx - 100, cy, cx + 200, cy, 60});
                Sim s = new Sim(t, sc, lp, pop);
                // everyone else away; a zombie 55 m off (wary, not panicked)
                for (int i = 0; i < s.n; i++)
                    if (i != c && (s.kind[i] == Sim.K_CIV || s.kind[i] == Sim.K_ZOMBIE) && Sim.d2(s.x[i], s.y[i], cx, cy) < 200 * 200) {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    }
                int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
                s.x[c] = cx;
                s.y[c] = cy;
                s.x[z] = cx;
                s.y[z] = cy - 55;
                s.cd[z] = 1000;
                boolean wary = false;
                for (int k = 0; k < 8; k++) {
                    s.step();
                    if (s.st[c] == Sim.S_WARY && s.gd[c] == Sim.G_LANE) wary = true;
                    s.x[z] = s.x[c];
                    s.y[z] = s.y[c] - 55;
                }
                check(wary, "a wary person in a lane follows it: st " + s.st[c] + " gd " + s.gd[c]);
                // blasts add up on people: two 10-damage shells kill (one used to leave no mark)
                Sim f = new Sim(t, sc, new Plan(), pop);
                int p = SimTests.firstOf(f, Sim.K_CIV);
                f.blast(f.x[p], f.y[p], 5, 10, Sim.HIT_PEOPLE, -1, 0, 0);
                check(f.kind[p] == Sim.K_CIV && f.dmg[p] > 9, "hurt");
                f.blast(f.x[p], f.y[p], 5, 10, Sim.HIT_PEOPLE, -1, 0, 0);
                check(f.kind[p] != Sim.K_CIV, "and killed by the second");
                // the gun chopper hits people by its targets on Brutal only
                for (int diff = Rules.NORMAL; diff <= Rules.BRUTAL; diff += Rules.BRUTAL - Rules.NORMAL) {
                    Scenario sd = Tests.scenario(null, 7, 2);
                    sd.difficulty = diff;
                    Sim g = new Sim(t, sd, new Plan(), pop);
                    int gz = SimTests.firstOf(g, Sim.K_ZOMBIE), gc = SimTests.firstOf(g, Sim.K_CIV);
                    g.x[gc] = g.x[gz] + 1;
                    g.y[gc] = g.y[gz];
                    g.vType[0] = Sim.V_GUNCOPTER;
                    g.vX[0] = g.vTx[0] = g.x[gz];
                    g.vY[0] = g.vTy[0] = g.y[gz];
                    g.vAmmo[0] = Rules.GUNCOPTER_ROUNDS;
                    g.vT[0] = 1000;
                    Tests.run(g, 6);
                    boolean hurt = g.kind[gc] != Sim.K_CIV || g.dmg[gc] > 0;
                    check(hurt == (diff == Rules.BRUTAL), Rules.DIFF_NAME[diff] + ": the person by its target " + (hurt ? "hit" : "spared"));
                }
                check(Rules.POLICE_RANGE > Rules.OFFICER_RANGE, "precinct officers reach farther");
            }
        });
    }

    // ------------------------------------------------------------------ gate helpers

    /** Do the cells people may walk (as the battle makes them) lead from haven h's inside to its outside? */
    static boolean leadsOut(Layout l, int h) {
        Town t = l.town;
        int W = t.W, H = t.H;
        boolean[] seen = new boolean[W * H];
        int[] queue = new int[W * H];
        int qn = 0;
        for (int c = 0; c < W * H; c++) {
            int q = l.plotOfCell(c);
            if (walk(l, c) && l.wallAt[q] == 0 && l.insideHaven(q, h)) {
                seen[c] = true;
                queue[qn++] = c;
            }
        }
        for (int k = 0; k < qn; k++) {
            int c = queue[k], x = c % W, y = c / W;
            int q = l.plotOfCell(c);
            if (l.wallAt[q] == 0 && !l.insideHaven(q, h)) return true;
            int[] nb = {x > 0 ? c - 1 : -1, x < W - 1 ? c + 1 : -1, y > 0 ? c - W : -1, y < H - 1 ? c + W : -1};
            for (int n : nb)
                if (n >= 0 && !seen[n] && walk(l, n)) {
                    seen[n] = true;
                    queue[qn++] = n;
                }
        }
        return false;
    }

    private static boolean walk(Layout l, int c) {
        if (l.town.solid(c)) return false;
        int w = l.wallAt[l.plotOfCell(c)] - 1;
        return w < 0 || l.wGate[w];
    }

    /** Does some gate cell of haven h touch open ground outside it (where the zombies' scent reaches and they stand)? */
    static boolean scentReaches(Layout l, int h) {
        Town t = l.town;
        int W = t.W, H = t.H;
        for (int c = 0; c < W * H; c++) {
            int w = l.wallAt[l.plotOfCell(c)] - 1;
            if (w < 0 || !l.wGate[w] || l.wHaven[w] != h || t.solid(c)) continue;
            int x = c % W, y = c / W;
            int[] nb = {x > 0 ? c - 1 : -1, x < W - 1 ? c + 1 : -1, y > 0 ? c - W : -1, y < H - 1 ? c + W : -1};
            for (int n : nb) {
                if (n < 0 || t.solid(n)) continue;
                int q = l.plotOfCell(n);
                if (l.wallAt[q] == 0 && !l.insideHaven(q, h)) return true;
            }
        }
        return false;
    }

    /** Is an open cell just outside gate w (or the plot it opened with it) on the battle's gate field? */
    static boolean outsideNeighbourReached(Sim s, int w) {
        Layout l = s.lay;
        int owner = l.wPlot[w];
        for (int c = 0; c < s.W * s.H; c++) {
            int w2 = l.wallAt[l.plotOfCell(c)] - 1;
            if (w2 < 0 || !l.wGate[w2] || l.wGateOf[w2] != owner) continue;
            int x = c % s.W, y = c / s.W;
            int[] nb = {x > 0 ? c - 1 : -1, x < s.W - 1 ? c + 1 : -1, y > 0 ? c - s.W : -1, y < s.H - 1 ? c + s.W : -1};
            for (int n : nb) {
                if (n < 0 || (s.pass[n] & Sim.P_ZOM) == 0) continue;
                int q = l.plotOfCell(n);
                if (l.wallAt[q] == 0 && !l.insideHaven(q, l.wHaven[w]) && s.gate.d[n] != Field.INF) return true;
            }
        }
        return false;
    }
}
