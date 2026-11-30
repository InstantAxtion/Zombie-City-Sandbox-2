package com.instantaxtion.zcs2.v2;

import static com.instantaxtion.zcs2.v2.Tests.check;

import java.util.ArrayList;
import java.util.List;

/**
 * Balance and pacing (3.0.1): the rules that make a battle reach its end (every haven fallen, a broken horde, how many
 * zombies reach one plot of wall, people out of breath), and a fast subset of the balance run: the four bots on a few
 * stages of the two made-up towns, with the results each level must reach and no battle running to the hour's cap.
 * The whole table is {@code ./test.sh --balance 2}.
 */
final class BalanceTests {
    private BalanceTests() {
    }

    static void register() {
        Tests.test("balance.havens-fell", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                // too few taken out: lost the moment the only haven falls
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 20, true), pop);
                Tests.run(s, 3);
                s.damageWall(openWall(s), 1e6f);
                s.step();
                check(s.outcome == Sim.LOST && s.endReason == Sim.END_HAVENS_FELL, "every haven fell: lost at once, " + s.endReason);
                // enough flown out first: the stage is won there and then
                Sim w = new Sim(t, sc, Tests.squareHaven(t, pop, 20, true), pop);
                Tests.run(w, 3);
                int out = (int) (w.startPop * sc.minimum()) + 1;
                for (int i = 0; i < w.n && out > 0; i++)
                    if (w.kind[i] == Sim.K_CIV && w.st[i] != Sim.S_SHELTER) {
                        w.kind[i] = Sim.K_GONE;
                        w.evacuated++;
                        out--;
                    }
                w.damageWall(openWall(w), 1e6f);
                w.step();
                check(w.outcome == Sim.WON && w.endReason == Sim.END_HAVENS_FELL, "won on the ones flown out, " + w.endReason);
                check(Math.abs(w.savedShare() - w.evacuated / (float) w.startPop) < 1e-6, "the score is those flown out");
                // no haven at all: the battle plays on
                Sim n = new Sim(t, sc, new Plan(), pop);
                Tests.run(n, 20);
                check(n.outcome == Sim.RUNNING, "with no haven it plays on");
            }
        });
        Tests.test("balance.wall-reach", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 20, true), pop);
                Tests.run(s, 2);
                int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
                s.st[z] = Rules.MUT_NONE;
                int w = openWall(s);
                float before = s.wallHp[w];
                for (int k = 0; k < 40; k++) s.attackWallForTest(z, w);
                float hit = before - s.wallHp[w];
                float most = Rules.WALL_REACH * Rules.ZOMBIE_WALL_DPS * Rules.DT;
                check(Math.abs(hit - most) < 1e-3f, "40 at one plot hit it like " + Rules.WALL_REACH + ": " + hit);
                s.step();
                before = s.wallHp[w];
                s.attackWallForTest(z, w);
                check(before - s.wallHp[w] > 0, "the next step they hit again");
                check(Rules.wallMaxHp(1) == 500 && Rules.wallMaxHp(Rules.WALL_LEVELS) == 8000, "walls 500 to 8,000 HP");
            }
        });
        Tests.test("balance.broken-horde", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Sim s = new Sim(t, sc, Tests.squareHaven(t, pop, 25, true), pop);
                Tests.run(s, 600);
                check(s.outcome == Sim.RUNNING && s.zombies > 0, "a horde going: " + s.zombies);
                check(!s.brokenHorde(), "not broken yet");
                // as if the guns had cut down all but a twentieth of it
                s.kills = Math.max(Rules.BROKEN_MIN, s.zombies * 25);
                check(s.brokenHorde(), "broken: " + s.zombies + " left of " + (s.kills + s.zombies));
                int steps = 0;
                while (s.outcome == Sim.RUNNING && steps < 1000) {
                    s.kills = Math.max(s.kills, s.zombies * 25);
                    s.step();
                    steps++;
                }
                check(s.outcome == Sim.WON && s.endReason == Sim.END_STRAGGLERS, "the stragglers collapse: " + s.endReason);
                float secs = steps * Sim.DT;
                check(secs <= Rules.QUIET + Rules.STRAGGLERS + 1, "within 10 + 30 s whatever they do: " + secs);
                check(Rules.knotMax(1500) == 4 && Rules.knotMax(2500) == 6 && Rules.knotMax(7000) == 18, "knots by the crowd");
            }
        });
        Tests.test("balance.winded", new Tests.Test() {
            public void run() throws Exception {
                Sim s = SimTests.sim(Tests.scenario(null, 7, 1), new Plan());
                Tests.run(s, 2);
                int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
                int c = -1;
                for (int i = 0; i < s.n; i++) if (s.kind[i] == Sim.K_CIV) { c = i; break; }
                // the rest out of the way
                for (int i = 0; i < s.n; i++) {
                    if (i == c || i == z) continue;
                    if (s.kind[i] == Sim.K_CIV) {
                        s.kind[i] = Sim.K_GONE;
                        s.evacuated++;
                    } else if (s.kind[i] == Sim.K_ZOMBIE || s.kind[i] == Sim.K_TURNING) s.kind[i] = Sim.K_DEAD;
                }
                s.st[c] = Sim.S_PANIC;
                s.tm[c] = 1;
                s.x[z] = s.x[c] + 20;
                s.y[z] = s.y[c];
                s.st[z] = Rules.MUT_NONE;
                s.step();
                check(s.st[c] == Sim.S_WARY && (s.fl[c] & Sim.F_WINDED) != 0, "after the run: out of breath");
                boolean ranAgain = false;
                for (int k = 0; k < Rules.secs(Rules.WINDED_SECONDS) - 2 && s.kind[c] == Sim.K_CIV; k++) {
                    s.step();
                    if (s.st[c] == Sim.S_PANIC) ranAgain = true;
                }
                check(!ranAgain, "a winded person can't run again at once");
            }
        });
        Tests.test("balance.bots", new Tests.Test() {
            public void run() throws Exception {
                // Prairie Watch (1) and Twin Rivers (4): made-up towns, quick to build
                List<int[]> specs = new ArrayList<int[]>();
                int[] towns = {1, 4};
                for (int c : towns) {
                    specs.add(new int[]{c, 2, Bot.NOTHING, 0});
                    specs.add(new int[]{c, 1, Bot.BASIC, 0});
                    specs.add(new int[]{c, 2, Bot.BASIC, 0});
                    specs.add(new int[]{c, 3, Bot.GOOD, 0});
                    specs.add(new int[]{c, 3, Bot.EXCELLENT, 0});
                }
                long t0 = System.nanoTime();
                List<Balance.Game> games = Balance.play(specs, Rules.NORMAL);
                StringBuilder sb = new StringBuilder();
                for (Balance.Game g : games) {
                    String name = Campaign.all().get(g.campaign).title + " " + g.stage + " " + Bot.NAME[g.level];
                    sb.append(String.format("    %-30s %s %5.1f%% %s, %.1f min%n", name, g.won ? "won " : "lost", g.saved * 100,
                            Rules.BADGE[g.badge], g.minutes));
                    check(!g.capped, name + ": ran to the hour's cap");
                    check(g.minutes < 45, name + ": too long, " + g.minutes + " min");
                    if (g.level == Bot.NOTHING) {
                        check(!g.won, name + ": doing nothing must lose");
                        check(g.minutes < 25, name + ": the outbreak spreads in time, " + g.minutes + " min");
                    }
                    if (g.level == Bot.BASIC) check(g.won, name + ": the basic bot wins the first stages");
                    if (g.level == Bot.GOOD) check(g.won && g.badge >= 3, name + ": the good bot wins stage 3 (Honor at least)");
                    if (g.level == Bot.EXCELLENT) check(g.won && g.badge >= 5, name + ": the excellent bot wins with Laurel at least");
                }
                // on each stage played by both, the better player saves more
                for (Balance.Game a : games)
                    for (Balance.Game b : games)
                        if (a.campaign == b.campaign && a.stage == b.stage && a.level == Bot.EXCELLENT && b.level == Bot.GOOD)
                            check(a.saved > b.saved, "excellent saves more than good on " + a.stage + ": " + a.saved + " vs " + b.saved);
                System.out.print(sb);
                System.out.printf("    %d games in %.0f s%n", games.size(), (System.nanoTime() - t0) / 1e9);
            }
        });
    }

    /** A barricade plot of the first haven that zombies can hit. */
    private static int openWall(Sim s) {
        for (int w = 0; w < s.lay.wN; w++) if (s.lay.wHaven[w] == 0 && !s.lay.wUnder[w]) return w;
        return -1;
    }
}
