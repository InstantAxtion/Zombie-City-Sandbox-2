package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * Tests of the planning phase (Plan) and the containment missions: a plan driven by hand (placing, paying,
 * selling back, patient zero, the delay, the start), a save and load in the middle of planning, a replay of it,
 * and every containment mission driven to a win and to a loss, with its stars and score.
 */
final class ContainTests {
    private ContainTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    /** A mission's game, on its own preset and seed (size: the mission's, or smaller for speed). */
    static World mission(Ops.Def d, int size) {
        Content.Scenario sc = Tests.content().scenario(d.id);
        check(sc != null && Ops.isOps(sc), d.id + " is not offered");
        World w = Setup.newGame(Tests.content(), size, d.preset, d.seed, sc, 2, -1, 60000);
        Tests.camOver(w, w.ops.tx, w.ops.ty);
        return w;
    }

    /** Starts the outbreak and brings patient zero out now. */
    static void go(World w) {
        check(Actions.planStart(w), "no start");
        if (!w.plan.zeroOut) w.plan.zeroAt = w.time;
        OpsTests.play(w, 2);
        check(w.plan.zeroOut, "patient zero didn't come");
    }

    /** A spot in a town other than this one (land), for the dead to get out to. */
    static float[] otherTown(World w, int not) {
        for (Region.Settlement s : w.r.settlements) {
            if (s.id == not || s.kind != Region.S_CITY && s.kind != Region.S_TOWN) continue;
            float[] p = Setup.landNear(w, s.cx * 16f, s.cy * 16f, 30, 5);
            if (w.sec.settlement[w.r.sectorOfPx(p[0], p[1])] == s.id) return p;
        }
        return null;
    }

    static void win(Ops.Def d) {
        World w = mission(d, 768);
        Ops o = w.ops;
        check(w.plan.enabled && w.plan.active && w.plan.budget == d.budget, d.id + ": no plan with the budget");
        check(w.totalZombies() == 0, d.id + ": the dead before the outbreak");
        long t0 = w.tick;
        OpsTests.play(w, 2);
        check(w.tick == t0, d.id + ": the world moved while planning");
        // a squad and a barricade by the target
        float[] p = Setup.landNear(w, o.tx, o.ty, 60, 3);
        check(Actions.planPlace(w, Plan.I_POLICE, p[0], p[1]) > 0, d.id + ": couldn't place police");
        Actions.planPlace(w, Plan.I_BARRICADE, p[0] + 20, p[1]);
        go(w);
        check(!w.ended, d.id + ": ended at once: " + w.endTitle);
        for (int k = 0; k < 90 && !w.ended; k++) {
            OpsTests.wipe(w);
            if (d.kind != Ops.K_CLEAR) o.start -= o.def.limit;
            OpsTests.play(w, 1);
        }
        check(w.ended && w.won, d.id + ": didn't win: " + w.endTitle + " / " + o.objective());
        check(o.finished && o.stars >= 1 && o.stars <= 3, d.id + ": stars " + o.stars);
        check(o.score > 1000, d.id + ": score " + o.score);
        check(w.plan.moneyLeft() < d.budget, d.id + ": nothing was paid");
        w.shutdown();
    }

    static void lose(Ops.Def d) {
        World w = mission(d, 768);
        Ops o = w.ops;
        go(w);
        switch (d.kind) {
            case Ops.K_SAVE:
                w.stats.civDeaths += (int) w.stats.startPeople;
                break;
            case Ops.K_KEEP_IN: {
                float[] p = otherTown(w, o.targetTown);
                check(p != null, d.id + ": no other town");
                Actions.paint(w, p[0], p[1], 30, 20, 0);
                break;
            }
            case Ops.K_NO_REACH: {
                float[] p = Setup.landNear(w, o.tx, o.ty, 30, 6);
                Actions.paint(w, p[0], p[1], 30, 20, 0);
                break;
            }
            default:
                Actions.paint(w, o.tx, o.ty, 30, 20, 0);
                o.start -= o.def.limit;
        }
        OpsTests.play(w, 4);
        w.step();
        check(w.ended && !w.won, d.id + ": didn't lose: " + w.endTitle + " / " + o.objective());
        check(o.finished && o.stars == 0, d.id + ": a loss with stars " + o.stars);
        w.shutdown();
    }

    static void define() {
        Tests.add("contain: at least ten missions on different maps, each with a budget, a goal and a limit", new Tests.T() {
            public void run() {
                check(Ops.CONTAIN.length >= 10, "only " + Ops.CONTAIN.length);
                java.util.Set<String> maps = new java.util.HashSet<String>();
                java.util.Set<Integer> presets = new java.util.HashSet<Integer>(), sizes = new java.util.HashSet<Integer>(), kinds = new java.util.HashSet<Integer>();
                for (Ops.Def d : Ops.CONTAIN) {
                    check(d.contain && d.budget > 0 && d.limit > 0 && d.goal.length() > 10 && d.intro.length() > 10, d.id + " incomplete");
                    check(Ops.def(d.id) == d && Tests.content().scenario(d.id) != null, d.id + " not in content");
                    maps.add(d.preset + "/" + d.size + "/" + d.seed);
                    presets.add(d.preset);
                    sizes.add(d.size);
                    kinds.add(d.kind);
                }
                check(maps.size() == Ops.CONTAIN.length && presets.size() >= 6 && sizes.size() >= 3 && kinds.size() >= 4, "not varied enough");
            }
        });
        Tests.add("contain: the planning phase places, pays, sells back, picks patient zero and starts", new Tests.T() {
            public void run() throws Exception {
                World w = Setup.newGame(Tests.content(), 768, RegionGen.COAST, 51, Tests.content().scenario("lab_leak"), 2, Roles.GOD, 60000);
                float ox = Setup.outbreakX, oy = Setup.outbreakY;
                Tests.camOver(w, ox, oy);
                check(!w.plan.enabled && !w.modules.contains(w.plan), "a plan in a plain game");
                int z0 = w.totalZombies();
                check(z0 > 0, "no outbreak to hide");
                check(Actions.planBegin(w, 40, Plan.Z_PLAYER, -1, ox, oy, 0), "couldn't begin");
                check(w.plan.active && w.modules.contains(w.plan), "not planning");
                check(w.totalZombies() == 0 && w.plan.zeroCount > 0, "the outbreak wasn't held back");
                long t = w.tick;
                Tests.steps(w, 3);
                check(w.tick == t, "time passed while planning");
                Region.Settlement cap = w.r.city();
                float[] p = Setup.landNear(w, cap.cx * 16f, cap.cy * 16f, 80, 1);
                float trust = w.gov.trust;
                int[] ids = new int[Plan.ITEMS];
                for (int k = 0; k < Plan.ITEMS; k++) {
                    float before = w.plan.money();
                    ids[k] = Actions.planPlace(w, k, p[0] + k * 30, p[1]);
                    if (ids[k] < 0 && k < Plan.I_QUARANTINE) ids[k] = Actions.planPlace(w, k, p[0], p[1] + k * 20);
                    if (ids[k] < 0 && k >= Plan.I_QUARANTINE) ids[k] = Actions.planPlace(w, k, cap.cx * 16f, cap.cy * 16f);
                    check(ids[k] > 0, Plan.ITEM_NAMES[k] + " couldn't be placed");
                    check(Math.abs(before - w.plan.money() - w.plan.cost(k)[0]) < 0.01f, Plan.ITEM_NAMES[k] + " cost wrong");
                }
                check(w.gov.trust < trust, "the evacuation cost no trust");
                check(w.roles.quarantine[cap.id], "no quarantine");
                for (int k = 0; k < 20; k++) Actions.planPlace(w, Plan.I_ARMY, p[0], p[1]);
                check(w.plan.money() >= -0.01f, "spent more than the budget");
                // selling back gives it all back
                int police = w.sq.count(Ents.COP);
                float m = w.plan.money();
                check(Actions.planSell(w, ids[Plan.I_POLICE]), "couldn't sell back");
                check(w.sq.count(Ents.COP) == police - 6, "the police stayed: " + police + " -> " + w.sq.count(Ents.COP));
                check(Math.abs(w.plan.money() - m - w.plan.cost(Plan.I_POLICE)[0]) < 0.01f, "not refunded");
                check(Actions.planSell(w, ids[Plan.I_EVAC]) && Math.abs(w.gov.trust - (trust - w.plan.trustSpent)) < 0.01f && !w.gov.evac[cap.id], "the evacuation wasn't called off");
                check(!Actions.planSell(w, 9999), "sold something that isn't there");
                // patient zero and when
                float[] zp = Setup.landNear(w, cap.cx * 16f + 300, cap.cy * 16f, 60, 2);
                check(Actions.planZero(w, zp[0], zp[1]) && w.plan.zeroSet, "couldn't pick patient zero");
                check(Actions.planWhen(w, 30) && w.plan.delay == 30, "couldn't pick when");
                check(Actions.planStart(w) && !w.plan.active, "couldn't start");
                check(Actions.planPlace(w, Plan.I_POLICE, p[0], p[1]) < 0, "placed after the start");
                Tests.steps(w, 2);
                check(w.tick > t && !w.plan.zeroOut && w.totalZombies() == 0, "patient zero came early");
                w.plan.zeroAt = w.time; // (rather than wait half an hour)
                Tests.steps(w, 2);
                check(w.plan.zeroOut && w.totalZombies() > 0, "patient zero never came");
                // the replay does it all again
                Replay r = Replay.of(Tests.content(), w, 2);
                r.runTo(w.tick);
                check(r.w.plan.items.size() == w.plan.items.size() && !r.w.plan.active, "the replay's plan differs");
                r.w.shutdown();
                w.shutdown();
            }
        });
        Tests.add("contain: a game saved in the middle of planning loads and plays on the same", new Tests.T() {
            public void run() throws Exception {
                Ops.Def d = Ops.def("ct_choose");
                World a = mission(d, 768);
                float[] p = Setup.landNear(a, a.r.city().cx * 16f, a.r.city().cy * 16f, 80, 4);
                check(Actions.planPlace(a, Plan.I_ARMY, p[0], p[1]) > 0, "couldn't place");
                check(Actions.planPlace(a, Plan.I_ROADBLOCK, p[0] + 30, p[1]) > 0 || Actions.planPlace(a, Plan.I_ROADBLOCK, p[0], p[1] + 30) > 0, "no roadblock");
                check(Actions.planZero(a, p[0] + 400, p[1]) || Actions.planZero(a, p[0], p[1] + 400) || Actions.planZero(a, p[0], p[1]), "no zero");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(a, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                // (the same view as the game saved: what is simulated in detail follows the camera)
                l.camX0 = a.camX0;
                l.camX1 = a.camX1;
                l.camY0 = a.camY0;
                l.camY1 = a.camY1;
                l.camDetail = a.camDetail;
                check(l.plan.enabled && l.plan.active && l.modules.contains(l.plan), "the plan was lost in the save");
                check(l.plan.items.size() == a.plan.items.size() && l.plan.money() == a.plan.money() && l.plan.zx == a.plan.zx, "the plan changed in the save");
                check(l.ops.def == d, "the mission was lost");
                long t = l.tick;
                l.step();
                check(l.tick == t, "the loaded game didn't wait for the plan");
                // the same plan from here on, in both
                for (World w : new World[]{a, l}) {
                    check(Actions.planSell(w, w.plan.items.get(0).id), "couldn't sell back after loading");
                    check(Actions.planWhen(w, 2), "no when");
                    check(Actions.planStart(w), "no start");
                }
                for (int k = 0; k < 20 * 20; k++) {
                    a.step();
                    l.step();
                }
                check(a.plan.zeroOut && l.plan.zeroOut, "no patient zero");
                check(Audit.hash(l) == Audit.hash(a), "diverged after loading");
                a.shutdown();
                l.shutdown();
            }
        });
        Tests.add("contain: a mission on its full-size map starts planning", new Tests.T() {
            public void run() {
                Ops.Def d = Ops.CONTAIN[0];
                World w = mission(d, d.size);
                check(w.plan.active && w.plan.zeroSet && w.ops.targetTown >= 0, "no plan on the full map");
                w.shutdown();
            }
        });
        Tests.add("contain: the Containment dropdown, briefing, planning panel and debrief draw and work", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = UiTests.platform("test-contain");
                Game g = new Game(pf);
                g.screen = Game.S_MENU;
                Tests.frames(g, 2);
                check(Tests.tapId(g, "ct:menu"), "no Containment button on the menu");
                Tests.frames(g, 1);
                check(g.pickOpts != null && g.pickOpts.length == Ops.CONTAIN.length, "the dropdown doesn't list the missions");
                check(Tests.tapId(g, "pk:2"), "couldn't pick a mission");
                Tests.frames(g, 2);
                check(g.screen == Game.S_OPS && g.opsUi.contain && g.opsUi.cpick == 2, "no briefing for the mission picked");
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/contain-brief.png")); // (to look at)
                check(Tests.findId(g, "ops:go") != null, "no Start on the briefing");
                // a mission on the screen, planning
                Ops.Def d = Ops.CONTAIN[3];
                World w = mission(d, 768);
                g.w = w;
                g.view = new WorldView(w, pf);
                g.screen = Game.S_PLAY;
                g.paused = false;
                g.cam.cx = w.ops.tx;
                g.cam.cy = w.ops.ty;
                g.cam.zoom = 0.4f;
                Tests.frames(g, 2);
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/contain-plan.png")); // (to look at)
                check(Tests.findId(g, "pl:start") != null && Tests.findId(g, "pl:items") != null, "no planning panel");
                long t = w.tick;
                Tests.frames(g, 3);
                check(w.tick == t, "time passed while planning on screen");
                check(Tests.tapId(g, "pl:items"), "no Place dropdown");
                Tests.frames(g, 1);
                check(g.pickOpts != null && g.pickOpts.length == Plan.ITEMS, "the dropdown doesn't list what can be placed");
                check(Tests.tapId(g, "pk:" + Plan.I_ARMY) && g.planUi.tool == Plan.I_ARMY, "couldn't pick Army");
                Tests.frames(g, 1);
                float[] p = Setup.landNear(w, w.ops.tx, w.ops.ty, 60, 8);
                check(g.planUi.tap(p[0], p[1]) && w.plan.items.size() == 1, "a tap didn't place the squad");
                check(Tests.tapId(g, "pl:zero"), "no Patient zero button");
                check(g.planUi.tap(p[0] + 200, p[1]) || g.planUi.tap(p[0], p[1] + 200), "a tap didn't hit the map");
                check(Tests.tapId(g, "pl:when") && w.plan.delay == PlanScreens.WHENS[1], "When didn't change");
                Actions.planWhen(w, 0);
                check(Tests.tapId(g, "pl:start") && !w.plan.active, "Start outbreak didn't start it");
                Tests.frames(g, 2);
                check(Tests.findId(g, "pl:start") == null, "the planning panel stayed");
                OpsTests.play(w, 2);
                for (int k = 0; k < 90 && !w.ended; k++) {
                    OpsTests.wipe(w);
                    OpsTests.play(w, 1);
                }
                check(w.ended && w.won, "didn't win");
                Tests.frames(g, 3);
                javax.imageio.ImageIO.write(Tests.SCREEN, "png", new java.io.File("build/contain-end.png")); // (to look at)
                check(Tests.findId(g, "report") != null && Tests.findId(g, "tomenu") != null, "no debrief");
                check(pf.pref("ct.score." + d.id, "").equals("" + w.ops.score), "the best score wasn't kept: " + pf.pref("ct.score." + d.id, ""));
                check(pf.pref("ops.best." + d.id, "").startsWith(w.ops.stars + ","), "the best stars weren't kept");
                g.w = null;
                g.screen = Game.S_MENU;
                Tests.frames(g, 1);
                check(Tests.tapId(g, "ops:records"), "no Records button");
                Tests.frames(g, 2);
                check(g.screen == Game.S_OPS && g.opsUi.records, "no records screen");
                w.shutdown();
            }
        });
        for (final Ops.Def d : Ops.CONTAIN) {
            Tests.add("contain: " + d.id + " can be won and lost", new Tests.T() {
                public void run() {
                    win(d);
                    lose(d);
                }
            });
        }
    }
}
