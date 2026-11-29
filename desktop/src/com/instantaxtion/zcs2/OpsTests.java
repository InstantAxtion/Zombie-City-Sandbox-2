package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * Tests of Ops: every hand-made scenario driven quickly to a win and to a loss (the clock moved on, the dead
 * cleared, the target's losses or the convoy's place set, the survivor killed), with its stars and medals; the
 * challenge modifiers; side missions in the open sandbox; and a scenario game saved, loaded and replayed exactly.
 */
final class OpsTests {
    private OpsTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    static World game(String id, long seed) {
        Content.Scenario sc = Tests.content().scenario(id);
        check(sc != null, id + " is not offered");
        World w = Setup.newGame(Tests.content(), 768, RegionGen.COAST, seed, sc, 2, -1, 60000);
        Tests.camOver(w, Setup.originX, Setup.originY);
        return w;
    }

    /** Every one of the dead gone: on the street, indoors, in hordes, and the bitten who haven't turned yet. */
    static void wipe(World w) {
        Ents e = w.e;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] == Ents.NONE) continue;
            if (e.kind[i] == Ents.ZOMBIE) {
                if (e.loc[i] == Ents.ABOARD && e.vehicle[i] >= 0) w.veh.dropCrew(e.vehicle[i], i);
                if (e.loc[i] == Ents.ABOARD) e.loc[i] = Ents.FREE;
                w.retire(i);
            } else e.flags[i] &= ~Ents.F_INFECTED;
        }
        for (int s = 0; s < w.sec.n; s++) {
            w.sec.zIn[s] = 0;
            w.sec.inf[s] = 0;
        }
        for (Strategic.Horde h : w.strat.hordes) h.count = 0;
        w.strat.latent.clear();
    }

    static void play(World w, float seconds) {
        for (int k = 0; k < (int) (seconds * 20) && !w.ended; k++) w.step();
    }

    static void win(String id) {
        World w = game(id, 41);
        Ops o = w.ops;
        check(o.enabled && o.def != null && o.def.id.equals(id), id + ": no scenario module");
        check(w.modules.contains(o), id + ": not among the modules");
        check(o.objective() != null && o.status() != null, id + ": no objective line");
        play(w, 3);
        check(!w.ended, id + ": ended at once: " + w.endTitle);
        switch (o.def.kind) {
            case Ops.K_CLEAR:
                for (int k = 0; k < 90 && !w.ended; k++) {
                    wipe(w);
                    play(w, 1);
                }
                break;
            case Ops.K_EVAC:
                w.strat.outBy[o.targetTown] += (int) (w.r.settlements.get(o.targetTown).residents * o.def.cap) + 10;
                play(w, 2);
                break;
            case Ops.K_ESCORT: {
                Squads.Squad s = o.convoySquad();
                check(s != null, id + ": no convoy");
                int m = s.leader(w.e);
                o.dx = w.e.x[m];
                o.dy = w.e.y[m];
                play(w, 2);
                break;
            }
            default:
                wipe(w);
                o.start -= o.def.limit;
                play(w, 2);
        }
        check(w.ended && w.won, id + ": didn't win: " + w.endTitle + " / " + o.objective());
        check(o.finished && o.stars >= 1 && o.stars <= 3, id + ": stars " + o.stars);
        play(w, 1);
        w.shutdown();
    }

    static void lose(String id) {
        World w = game(id, 42);
        Ops o = w.ops;
        play(w, 3);
        switch (o.def.kind) {
            case Ops.K_HOLD:
                w.stats.lostBySettlement[o.targetTown] = w.r.settlements.get(o.targetTown).residents;
                break;
            case Ops.K_LOSSES:
                w.stats.civDeaths += (int) o.def.cap + 1;
                break;
            case Ops.K_SURVIVE:
                check(w.playerEnt >= 0, id + ": nobody to play");
                w.combat.kill(w.playerEnt, Combat.CAUSE_BLAST, -1);
                break;
            case Ops.K_ESCORT: {
                Squads.Squad s = o.convoySquad();
                int[] mem = java.util.Arrays.copyOf(s.mem, s.n);
                for (int m : mem) w.combat.kill(m, Combat.CAUSE_BLAST, -1);
                break;
            }
            default:
                o.start -= o.def.limit; // the clock runs out with the dead still loose / the town not out
        }
        play(w, 3);
        w.step(); // (the game steps on after the end: the stars are settled there when another part ended it)
        check(w.ended && !w.won, id + ": didn't lose: " + w.endTitle + " / " + o.objective());
        check(o.finished && o.stars == 0, id + ": a loss with stars " + o.stars);
        w.shutdown();
    }

    static void define() {
        Tests.add("ops: at least ten scenarios, each with an intro, a goal and a limit", new Tests.T() {
            public void run() {
                check(Ops.SCENARIOS.length >= 10, "only " + Ops.SCENARIOS.length);
                for (Ops.Def d : Ops.SCENARIOS) {
                    check(d.intro.length() > 20 && d.goal.length() > 10 && d.limit > 0, d.id + " incomplete");
                    Content.Scenario sc = Tests.content().scenario(d.id);
                    check(sc != null && Ops.isOps(sc), d.id + " not in content");
                }
            }
        });
        for (final Ops.Def d : Ops.SCENARIOS) {
            Tests.add("ops: " + d.id + " can be won and lost", new Tests.T() {
                public void run() {
                    win(d.id);
                    lose(d.id);
                }
            });
        }
        Tests.add("ops: modifiers are recorded and change the game", new Tests.T() {
            public void run() throws Exception {
                World w = Setup.newGame(Tests.content(), 768, RegionGen.COAST, 43, Tests.content().scenario("lab_leak"), 2, Roles.GOD, 60000);
                check(!w.ops.enabled && !w.modules.contains(w.ops), "ops on in a plain game");
                Actions.horde(w, Setup.originX + 2000, Setup.originY, 1000);
                Actions.ops(w, Ops.OP_MODS, Ops.M_FAST | Ops.M_NOAIR | Ops.M_DOUBLE | Ops.M_ONELIFE | Ops.M_FOG | Ops.M_BUDGET);
                check(w.ops.enabled && w.modules.contains(w.ops), "not enabled by the action");
                check(w.rules.v[Rules.Z_SPEED] == 4, "not fast");
                check(w.rules.v[Rules.WEATHER] == 5, "no fog");
                check(!w.rules.outsideHelp(), "outside help still on");
                check(w.strat.hordes.get(w.strat.hordes.size() - 1).count == 2000, "the horde wasn't doubled");
                check(!Actions.strike(w, Setup.originX, Setup.originY), "an air strike was allowed");
                Actions.squad(w, "patrol", 4, Setup.originX, Setup.originY);
                check(Actions.undoLabel(w) == null && Actions.undo(w) == null, "undo with one life");
                Actions.horde(w, Setup.originX - 2000, Setup.originY, 500);
                Tests.steps(w, 2);
                check(w.strat.hordes.get(w.strat.hordes.size() - 1).count >= 990, "a new horde wasn't doubled");
                boolean rec = false;
                for (Director.Event e : w.director.events) if (e.kind == Actions.OPS) rec = true;
                check(rec, "not recorded");
                Replay r = Replay.of(Tests.content(), w, 2);
                r.runTo(w.tick);
                check(Audit.hash(r.w) == Audit.hash(w) && r.w.ops.mods == w.ops.mods, "the replay differs");
                w.shutdown();
                r.w.shutdown();
            }
        });
        Tests.add("ops: side missions come up in the sandbox, save and load", new Tests.T() {
            public void run() throws Exception {
                World w = Setup.newGame(Tests.content(), 768, RegionGen.COAST, 44, Tests.content().scenario("lab_leak"), 2, Roles.GOD, 60000);
                Tests.camOver(w, Setup.originX, Setup.originY);
                Actions.ops(w, Ops.OP_MISSIONS, 1);
                // the dead in town and on the roads, for something to do
                Actions.paint(w, Setup.originX, Setup.originY, 200, 200, 0);
                for (int k = 0; k < 240 && w.ops.missions.isEmpty(); k++) Tests.steps(w, 1);
                check(!w.ops.missions.isEmpty(), "no side mission came up");
                check(!w.ops.notes.isEmpty(), "no note for the interface");
                Ops.Mission m = w.ops.missions.get(0);
                check(m.title.length() > 0 && m.due > m.at, "a mission without a title or a clock");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(w, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(l.ops.enabled && l.ops.missionsOn && l.ops.missions.size() == w.ops.missions.size(), "missions lost in the save");
                check(l.ops.missions.get(0).title.equals(m.title), "a mission changed in the save");
                for (int k = 0; k < 30 * 20; k++) {
                    w.step();
                    l.step();
                }
                check(Audit.hash(l) == Audit.hash(w), "diverged after loading");
                check(Actions.ops(w, Ops.OP_DROP, m.id) || m.state != 0, "couldn't drop a mission");
                l.shutdown();
                w.shutdown();
            }
        });
        Tests.add("ops: the Scenarios dropdown, briefing, tracker, end card and records draw and work", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = UiTests.platform("test-ops");
                Game g = new Game(pf);
                g.screen = Game.S_MENU;
                Tests.frames(g, 2);
                check(Tests.tapId(g, "ops:menu"), "no Scenarios button on the menu");
                Tests.frames(g, 1);
                check(g.pickOpts != null && g.pickOpts.length == Ops.SCENARIOS.length, "the dropdown doesn't list the scenarios");
                check(Tests.tapId(g, "pk:3"), "couldn't pick a scenario");
                Tests.frames(g, 2);
                check(g.screen == Game.S_OPS && g.opsUi.pick == 3, "no briefing for the scenario picked");
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/ops-brief.png")); // (to look at)
                check(Tests.findId(g, "ops:go") != null && Tests.findId(g, "ops:mods") != null, "no Start or Challenges on the briefing");
                check(Tests.tapId(g, "ops:mods"), "no Challenges button");
                Tests.frames(g, 1);
                check(Tests.tapId(g, "pk:2"), "couldn't toggle a challenge");
                check(g.opsUi.mods == Ops.M_FAST, "the challenge wasn't toggled: " + g.opsUi.mods);
                check(Tests.tapId(g, "pk:0"), "no Done");
                g.opsUi.mods = 0;
                // a scenario game on the screen: the tracker, a medal's note to the bell, the end card
                World w = game("ops_night_hordes", 47);
                g.w = w;
                g.view = new WorldView(w, pf);
                g.screen = Game.S_PLAY;
                g.paused = true;
                g.cam.cx = w.ops.tx;
                g.cam.cy = w.ops.ty;
                g.cam.zoom = 0.4f;
                Tests.frames(g, 2);
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/ops-hud.png")); // (to look at)
                check(Tests.findId(g, "ops:fly:-1") != null, "no objective tracker over the map");
                int bell = g.alerts.unread();
                w.ops.award(Ops.MD_HUNDRED);
                Tests.frames(g, 1);
                check(w.ops.notes.isEmpty() && g.alerts.unread() > bell, "the medal's note didn't go to the bell (pop-ups: important only)");
                wipe(w);
                w.ops.start -= w.ops.def.limit;
                play(w, 2);
                check(w.ended && w.won, "didn't win");
                Tests.frames(g, 3);
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/ops-end.png")); // (to look at)
                check(Tests.findId(g, "report") != null && Tests.findId(g, "tomenu") != null, "no end card");
                check(pf.pref("ops.best.ops_night_hordes", "").startsWith(w.ops.stars + ","), "the best wasn't kept: " + pf.pref("ops.best.ops_night_hordes", ""));
                check(pf.pref("ops.medal." + Ops.MD_HUNDRED, "").equals("1"), "the medal wasn't counted");
                g.w = null;
                g.screen = Game.S_MENU;
                Tests.frames(g, 1);
                check(Tests.tapId(g, "ops:records"), "no Records button");
                Tests.frames(g, 2);
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/ops-records.png")); // (to look at)
                check(g.screen == Game.S_OPS && g.opsUi.records, "no records screen");
                w.shutdown();
            }
        });
        Tests.add("ops: a scenario saves, loads and replays exactly", new Tests.T() {
            public void run() throws Exception {
                World a = game("ops_night_hordes", 45);
                a.ops.start -= a.ops.def.limit * 0.75; // into the final waves
                Tests.steps(a, 3);
                check(a.ops.phase == 2, "no final waves: phase " + a.ops.phase);
                check(a.strat.hordes.size() >= a.ops.def.waves, "the final waves didn't come");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(a, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(l.ops.def == a.ops.def && l.ops.phase == 2 && l.ops.targetTown == a.ops.targetTown, "the scenario was lost in the save");
                for (int k = 0; k < 20 * 20; k++) {
                    a.step();
                    l.step();
                }
                check(Audit.hash(l) == Audit.hash(a), "diverged after loading");
                l.shutdown();
                a.shutdown();
                World b = game("ops_patient_zero", 46);
                Actions.ops(b, Ops.OP_MODS, Ops.M_FAST);
                Tests.steps(b, 20);
                Replay r = Replay.of(Tests.content(), b, 2);
                r.runTo(b.tick);
                check(r.w.ops.def == b.ops.def && Audit.hash(r.w) == Audit.hash(b), "the replay of a scenario differs");
                r.w.shutdown();
                b.shutdown();
            }
        });
    }
}
