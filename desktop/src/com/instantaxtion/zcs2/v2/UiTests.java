package com.instantaxtion.zcs2.v2;

import java.util.LinkedHashSet;

import static com.instantaxtion.zcs2.v2.Tests.check;

/** Tests of the screens: drawn on a desktop at phone size, driven with taps and drags. */
final class UiTests {
    private UiTests() {
    }

    static final String[] SCREENS = {"menu", "campaigns", "world", "world-card", "stage", "free", "pick", "pick-card", "unlocks",
            "settings", "help", "planning", "planning-units", "planning-hazards", "planning-people", "loadout", "ready-warn",
            "unit-card", "haven-card", "plan-pause", "battle", "battle-unit", "battle-group", "pause", "give-up", "result"};

    static Driver driver() {
        Driver r = new Driver(540, 1170, 1.5f);
        r.settle();
        return r;
    }

    /** A haven round the middle with gates and riflemen, through the screen. */
    static void plan(Driver r) {
        Play p = r.game.play;
        float c = p.town.sizeM() / 2;
        r.haven(c, c, 110);
        Layout l = p.lay;
        int gates = 0;
        for (int w = 0; w < l.wN && gates < 2; w += 11) {
            if (l.wUnder[w] || !Tests.roadIn(l, l.wPlot[w])) continue;
            int q = l.wPlot[w];
            r.tool(Play.T_GATE);
            r.tapWorld((q % l.PW + 0.5f) * Rules.PLOT, (q / l.PW + 0.5f) * Rules.PLOT);
            gates++;
        }
        int placed = 0;
        for (int b = 0; b < p.town.bN && placed < 3; b++)
            if (p.lay.bSupply[b] >= 0 && p.town.bCellN[b] > 4 && p.town.bClass[b] == 0) {
                r.unit(placed == 1 ? Rules.MARKSMAN : Rules.RIFLEMEN, b);
                placed++;
            }
        r.mustTap(Play.A_LOADOUT, 0);
        r.mustTap(Play.A_LV, Rules.AB_DROP * 2 + 1);
        r.mustTap(Play.A_LOADOUT_DONE, 0);
        if (p.tool >= 0) p.tool = -1;
        p.view.fit();
        r.frame(1 / 60f);
    }

    static int firstUnitBuilding(Play p) {
        return p.plan.uBld.n > 0 ? p.plan.uBld.a[0] : -1;
    }

    /** Gets a fresh driver to a screen the way a player would. */
    static void go(Driver r, String screen) {
        switch (screen) {
            case "menu": return;
            case "unlocks": r.mustTap(Game.A_UNLOCKS, 0); return;
            case "settings": r.mustTap(Game.A_SETTINGS, 0); return;
            case "help": r.mustTap(Game.A_HELP, 0); return;
            case "free": r.mustTap(Game.A_FREE, 0); return;
            case "pick":
            case "pick-card":
                r.mustTap(Game.A_FREE, 0);
                r.mustTap(Game.A_PICK, 0);
                if (screen.equals("pick-card")) {
                    World w = r.game.pickWorld;
                    r.tapAt(w.sx(-40), w.sy(42));
                    check(w.picked, "a place picked");
                }
                return;
            default:
        }
        r.mustTap(Game.A_CAMPAIGNS, 0);
        if (screen.equals("campaigns")) return;
        if (screen.startsWith("world")) {
            r.mustTap(Game.A_VIEW, 0);
            if (screen.equals("world-card")) r.mustTap(Game.A_PIN, 0);
            return;
        }
        r.mustTap(Game.A_STAGE, 1);
        if (screen.equals("stage")) return;
        r.mustTap(Game.A_PLAN, 1);
        r.settle();
        Play p = r.game.play;
        switch (screen) {
            case "planning": return;
            case "planning-units": r.mustTap(Play.A_TAB, 1); return;
            case "planning-hazards": r.mustTap(Play.A_TAB, 2); return;
            case "planning-people": r.mustTap(Play.A_TAB, 3); return;
            case "loadout": r.mustTap(Play.A_LOADOUT, 0); return;
            case "ready-warn": r.mustTap(Play.A_READY, 0); check(p.readyWarn, "a warning"); return;
            case "plan-pause": r.mustTap(Play.A_MENU, 0); return;
            default:
        }
        plan(r);
        if (screen.equals("unit-card")) {
            int b = firstUnitBuilding(p);
            r.look(p.town.bCx[b], p.town.bCy[b], 200);
            r.tapWorld(p.town.bCx[b], p.town.bCy[b]);
            check(p.selB == b, "a unit's card");
            return;
        }
        if (screen.equals("haven-card")) {
            int q = p.lay.wPlot[0];
            r.look((q % p.lay.PW + 0.5f) * 8, (q / p.lay.PW + 0.5f) * 8, 150);
            r.tapWorld((q % p.lay.PW + 0.5f) * 8, (q / p.lay.PW + 0.5f) * 8);
            check(p.selWall >= 0 || p.selHaven >= 0, "a wall's card");
            return;
        }
        r.mustTap(Play.A_READY, 0);
        if (p.readyWarn) r.mustTap(Play.A_READY_ANYWAY, 0);
        check(p.sim != null, "the battle starts");
        if (screen.equals("battle-group")) {
            p.sim.command(Sim.C_ABILITY, Rules.AB_DROP, -1, p.town.sizeM() / 2, p.town.sizeM() / 2, 0, 0);
            r.run(8);
            int o = SimTests.firstOf(p.sim, Sim.K_OFFICER);
            check(o >= 0, "troopers");
            r.look(p.sim.x[o], p.sim.y[o], 150);
            r.tapWorld(p.sim.x[o], p.sim.y[o]);
            check(p.selGroup >= 0, "their card");
            return;
        }
        r.run(2);
        if (screen.equals("battle")) return;
        if (screen.equals("battle-unit")) {
            int b = firstUnitBuilding(p);
            r.look(p.town.bCx[b], p.town.bCy[b], 200);
            r.tapWorld(p.town.bCx[b], p.town.bCy[b]);
            check(p.selB == b, "a unit's card in battle");
            return;
        }
        r.mustTap(Play.A_MENU, 0);
        if (screen.equals("pause")) return;
        r.mustTap(Play.A_GIVE_UP, 0);
        if (screen.equals("give-up")) return;
        r.mustTap(Play.A_CONFIRM_GIVE_UP, 0);
        check(r.game.screen == Game.S_RESULT, "the result");
    }

    static void register() {
        Tests.test("ui.every-button", new Tests.Test() {
            public void run() throws Exception {
                int tapped = 0;
                for (String screen : SCREENS) {
                    Driver r = driver();
                    go(r, screen);
                    r.frame(1 / 60f);
                    Ui ui = r.game.ui;
                    int n = ui.count();
                    check(n > 0, screen + " has buttons");
                    int[][] targets = new int[n][];
                    for (int k = 0; k < n; k++) targets[k] = new int[]{ui.idAt(k), ui.argAt(k)};
                    java.util.HashSet<String> done = new java.util.HashSet<String>();
                    for (int k = 0; k < n; k++) {
                        if (targets[k][0] < 0) continue; // a card's body, which only stops taps going through
                        if (targets[k][0] == Game.A_DOWNLOAD) continue; // goes online: tested on its own
                        if (!done.add(targets[k][0] + "/" + targets[k][1])) continue;
                        Driver f = driver();
                        go(f, screen);
                        f.frame(1 / 60f);
                        f.mustTap(targets[k][0], targets[k][1]);
                        f.frame(1 / 60f);
                        check(f.game.unhandled == 0, screen + ": button " + targets[k][0] + "/" + targets[k][1] + " does nothing");
                        tapped++;
                    }
                }
                System.out.println("    " + tapped + " buttons on " + SCREENS.length + " screens, every one handled");
            }
        });
        Tests.test("ui.planning", new Tests.Test() {
            public void run() throws Exception {
                Driver r = driver();
                go(r, "planning");
                Play p = r.game.play;
                int money = p.moneyLeft();
                plan(r);
                check(p.lay.hN == 1, "a haven drawn with a finger");
                check(p.lay.hGates[0] >= 1, "gates tapped in");
                check(p.plan.uBld.n == 3, "units on buildings: " + p.plan.uBld.n);
                check(p.moneyLeft() == money - p.lay.total, "the money pays for it");
                check(p.plan.abilities[Rules.AB_DROP] == 1 && p.spLeft() == p.sp - 2, "an air drop bought with 2 SP");
                // undo takes back the last change
                int units = p.plan.uBld.n;
                r.mustTap(Play.A_UNDO, 0);
                check(p.plan.abilities[Rules.AB_DROP] == 0 || p.plan.uBld.n < units, "undo");
                // remove: a unit back for its price
                int b = firstUnitBuilding(p);
                int before = p.moneyLeft();
                int price = p.lay.unitPrice[0];
                r.tool(Play.T_REMOVE);
                r.look(p.town.bCx[b], p.town.bCy[b], 200);
                r.tapWorld(p.town.bCx[b], p.town.bCy[b]);
                check(p.moneyLeft() == before + price, "a full refund: " + price);
                // a lane and a rally point, by dragging
                float c = p.town.sizeM() / 2;
                r.look(c, c, 400);
                r.tool(Play.T_LANE);
                r.dragWorld(new float[]{c - 150, c, c - 20, c});
                check(p.plan.lanes.size() == 1, "a lane");
                r.tool(Play.T_RALLY);
                r.dragWorld(new float[]{c + 150, c + 150, c + 150, c + 250});
                check(p.plan.rallies.size() == 1 && p.plan.rallies.get(0)[2] >= 99, "a rally point, its size by the drag");
                // a barrier
                r.tool(Play.T_BARRIER);
                r.dragWorld(new float[]{c - 200, c + 200, c - 120, c + 200});
                check(p.plan.barriers.size() == 1, "a barrier");
                // overlays
                r.mustTap(Play.A_OVERLAY, MapArt.MODE_HEIGHT);
                check(p.view.mode == MapArt.MODE_HEIGHT, "the height overlay");
                r.mustTap(Play.A_OVERLAY, MapArt.MODE_CLASS);
                check(p.view.mode == MapArt.MODE_CLASS, "the class overlay");
                r.mustTap(Play.A_OVERLAY, MapArt.MODE_CLASS);
                check(p.view.mode == MapArt.MODE_PLAIN, "and off");
                // not enough money: refused, nothing changes
                Plan keep = p.plan.copy();
                for (int k = 0; k < 40; k++) p.plan.addUnit(k, Rules.AUTOGUN, 0);
                p.relayout();
                check(p.moneyLeft() < 0, "(over the budget)");
                p.plan = keep;
                p.relayout();
                r.tool(Play.T_UNIT + Rules.AUTOGUN);
                int spent = 0;
                for (int bb = 0; bb < p.town.bN && spent < 60; bb++) {
                    if (p.plan.unitOn(bb) >= 0 || p.town.bCellN[bb] < 3) continue;
                    p.action(Play.A_TOOL, Play.T_UNIT + Rules.AUTOGUN);
                    p.tool = Play.T_UNIT + Rules.AUTOGUN;
                    p.tapMap(p.view.sx(p.town.bCx[bb]), p.view.sy(p.town.bCy[bb]));
                    spent++;
                }
                check(p.moneyLeft() >= 0, "never over the budget: " + p.moneyLeft());
                check(r.game.unhandled == 0, "every tap handled");
            }
        });
        Tests.test("ui.save-resume", new Tests.Test() {
            public void run() throws Exception {
                Driver r = driver();
                go(r, "battle");
                Play p = r.game.play;
                r.mustTap(Play.A_SPEED, 4);
                r.run(5);
                long hash = p.sim.hash();
                r.game.onPause();
                check(p.speed == 0, "put away: paused");
                r.mustTap(Play.A_MENU, 0);
                r.mustTap(Play.A_SAVE_QUIT, 0);
                check(r.game.screen == Game.S_MENU, "saved and quit");
                Driver f = new Driver(540, 1170, 1.5f, r.pf);
                f.settle();
                f.mustTap(Game.A_CONTINUE, 0);
                f.settle();
                Play q = f.game.play;
                check(q != null && q.sim != null && q.sim.hash() == hash, "picked up where it was");
                check(q.speed == 0, "paused");
            }
        });
        Tests.test("ui.replan", new Tests.Test() {
            public void run() throws Exception {
                Driver r = driver();
                go(r, "result");
                Game.Result res = r.game.lastResult();
                check(res != null && !res.won, "gave up: lost");
                r.mustTap(Game.A_RETRY, 0);
                r.settle();
                Play p = r.game.play;
                check(p != null && p.sim == null && p.plan.havens.size() == 1, "retry: back to planning with the plan kept");
                check(p.sc.attempt == 1, "a new attempt: the outbreak moves");
            }
        });
        Tests.test("ui.labels-fit", new Tests.Test() {
            public void run() throws Exception {
                // a 360 dp wide phone (720 x 1480 at 2x), with the usual text size and the larger one
                LinkedHashSet<String> all = new LinkedHashSet<String>();
                int frames = 0;
                for (int large = 0; large < 2; large++)
                    for (int inset = 0; inset < 2; inset++) {
                        for (String screen : SCREENS) {
                            Driver r = new Driver(720, 1480, 2f);
                            r.game.largeText = large == 1;
                            if (inset == 1) {
                                r.game.progress = ProgressTests.with(0, 5, 4);
                                r.game.setInsets(64, 40);
                            }
                            r.settle();
                            go(r, screen);
                            frames += look(r);
                            if (screen.equals("help"))
                                for (int tab = 1; tab < 3; tab++) {
                                    r.mustTap(Game.A_TAB, tab);
                                    frames += look(r);
                                }
                            for (String pr : r.game.ui.problems) all.add((large == 1 ? "[large] " : "") + pr);
                        }
                    }
                // the tour, every step
                for (int large = 0; large < 2; large++) {
                    DesktopPlatform pf = new DesktopPlatform(null);
                    pf.setPref("tutorial", "");
                    Driver t = new Driver(720, 1480, 2f, pf);
                    t.game.largeText = large == 1;
                    t.settle();
                    frames += tour(t, true);
                    for (String pr : t.game.ui.problems) all.add("[tour] " + pr);
                }
                System.out.println("    " + frames + " frames checked at 360 dp, usual and larger text");
                for (String pr : all) System.out.println("    " + pr);
                check(all.isEmpty(), all.size() + " labels don't fit");
            }
        });
        Tests.test("ui.safe-area", new Tests.Test() {
            public void run() throws Exception {
                float top = 70, bottom = 48;
                for (String screen : new String[]{"menu", "campaigns", "stage", "free", "unlocks", "planning", "battle", "result"}) {
                    Driver f = new Driver(720, 1480, 2f);
                    f.game.setInsets(top, bottom);
                    f.settle();
                    go(f, screen);
                    f.frame(1 / 60f);
                    Ui ui = f.game.ui;
                    for (int k = 0; k < ui.count(); k++) {
                        if (ui.idAt(k) < 0) continue;
                        float y = ui.ry(k), y1 = y + ui.rh(k);
                        check(y >= top - 6 || y1 <= 0, screen + ": button " + ui.idAt(k) + " under the notch at " + y);
                        if (!screen.equals("campaigns") && !screen.equals("unlocks") && !screen.equals("result") && !screen.equals("stage") && !screen.equals("free"))
                            check(y1 <= f.h - bottom + 1, screen + ": button " + ui.idAt(k) + " in the bottom strip at " + y1);
                    }
                }
            }
        });
        Tests.test("ui.tutorial", new Tests.Test() {
            public void run() throws Exception {
                DesktopPlatform pf = new DesktopPlatform(null);
                pf.setPref("tutorial", "");
                Driver r = new Driver(540, 1170, 1.5f, pf);
                r.settle();
                tour(r, false);
                check(r.game.tutorial == null && "done".equals(pf.pref("tutorial", "")), "the tour finished and is remembered");
                check(r.game.play.sim != null, "and the battle is on");
                // skipping
                DesktopPlatform pf2 = new DesktopPlatform(null);
                pf2.setPref("tutorial", "");
                Driver s = new Driver(540, 1170, 1.5f, pf2);
                s.settle();
                s.mustTap(Game.A_CAMPAIGNS, 0);
                s.mustTap(Game.A_STAGE, 1);
                s.mustTap(Game.A_PLAN, 1);
                s.settle();
                check(s.game.tutorial != null, "the tour on the first stage");
                s.mustTap(Tutorial.A_SKIP, 0);
                check(s.game.tutorial == null, "skipped");
            }
        });
        Tests.test("ui.pick", new Tests.Test() {
            public void run() throws Exception {
                Driver r = driver();
                go(r, "pick");
                World w = r.game.pickWorld;
                // the United Kingdom: refused
                r.tapAt(w.sx(-1.5f), w.sy(52.5f));
                check(w.picked && Places.boxBlocked(w.pickLat, w.pickLon, Places.BOX_M), "a tap in England");
                check(!r.tap(Game.A_DOWNLOAD, 0), "can't be fetched");
                r.tapAt(w.sx(-74f), w.sy(40.7f));
                check(w.picked && !Places.blocked(w.pickLat, w.pickLon), "a tap in New York");
                check(r.game.ui.indexOf(Game.A_DOWNLOAD, 0) >= 0, "can be fetched");
                // a downloaded place shows as a pin: a tap plays it
                ZcmMap m = Places.convert(new java.io.ByteArrayInputStream(PlaceTests.fixture(40.71, -74.0).getBytes("UTF-8")),
                        Places.bbox(40.71, -74.0, Places.BOX_M));
                Places.keep(r.pf, m, 40.71, -74.0);
                for (int k = 0; k < 5 && r.game.screen != Game.S_MENU; k++) {
                    r.game.back();
                    r.settle();
                }
                r.mustTap(Game.A_FREE, 0);
                r.mustTap(Game.A_PICK, 0);
                World w2 = r.game.pickWorld;
                int pin = -1;
                for (int k = 0; k < w2.pins.size(); k++) if (w2.pins.get(k).mapId == m.id) pin = k;
                check(pin >= 0, "the place is a pin");
                r.game.action(Game.A_PIN, pin);
                r.settle();
                check(r.game.screen == Game.S_FREE && r.game.freeTownName(r.game.fTown).equals(m.name), "free play on it");
                r.mustTap(Game.A_FREE_PLAN, 0);
                r.settle();
                check(r.game.play != null && r.game.play.town.mapId == m.id, "planning on the downloaded place");
                Maps.scan(Tests.pf);
            }
        });
    }

    /** The tour, step by step, through the screen; returns frames looked at (audit when audit). */
    static int tour(Driver t, boolean audit) {
        int n = 0;
        t.mustTap(Game.A_CAMPAIGNS, 0);
        t.mustTap(Game.A_STAGE, 1);
        t.mustTap(Game.A_PLAN, 1);
        t.settle();
        Tutorial tu = t.game.tutorial;
        check(tu != null && tu.step == Tutorial.WELCOME, "the tour starts");
        if (audit) n += look(t);
        t.mustTap(Tutorial.A_NEXT, 0);
        check(!t.tap(Play.A_READY, 0) || t.game.play.sim == null, "the rest waits");
        if (audit) n += look(t);
        t.mustTap(Play.A_TOOL, Play.T_HAVEN);
        check(tu.step == Tutorial.DRAW, "draw");
        if (audit) n += look(t);
        Play p = t.game.play;
        float c = p.town.sizeM() / 2;
        t.haven(c, c, 110);
        check(tu.step == Tutorial.GATE, "gate: " + tu.step);
        if (audit) n += look(t);
        Layout l = p.lay;
        for (int w = 0; w < l.wN && tu.step == Tutorial.GATE; w += 5) {
            if (l.wUnder[w]) continue;
            int q = l.wPlot[w];
            t.tapWorld((q % l.PW + 0.5f) * 8, (q / l.PW + 0.5f) * 8);
        }
        check(tu.step == Tutorial.UNITS_TAB, "units: " + tu.step);
        if (audit) n += look(t);
        t.mustTap(Play.A_TAB, 1);
        if (audit) n += look(t);
        t.mustTap(Play.A_TOOL, Play.T_UNIT);
        check(tu.step == Tutorial.PLACE, "place");
        if (audit) n += look(t);
        for (int b = 0; b < p.town.bN && tu.step == Tutorial.PLACE; b++)
            if (p.lay.bSupply[b] >= 0 && p.town.bCellN[b] > 4) t.tapWorld(p.town.bCx[b], p.town.bCy[b]);
        check(tu.step == Tutorial.LOADOUT, "loadout: " + tu.step);
        if (audit) n += look(t);
        t.mustTap(Play.A_LOADOUT, 0);
        if (audit) n += look(t);
        t.mustTap(Play.A_LV, Rules.AB_DROP * 2 + 1);
        if (audit) n += look(t);
        t.mustTap(Play.A_LOADOUT_DONE, 0);
        check(tu.step == Tutorial.READY, "ready: " + tu.step);
        if (audit) n += look(t);
        t.mustTap(Play.A_READY, 0);
        if (p.readyWarn) t.mustTap(Play.A_READY_ANYWAY, 0);
        t.frame(1 / 60f);
        check(tu.step == Tutorial.SPEED, "speed: " + tu.step);
        if (audit) n += look(t);
        t.mustTap(Tutorial.A_NEXT, 0);
        if (audit) n += look(t);
        t.mustTap(Tutorial.A_NEXT, 0);
        return n;
    }

    /** Checks the screen as it is now, and as the list scrolls to its end. */
    static int look(Driver r) {
        Ui ui = r.game.ui;
        int n = 0;
        for (int guard = 0; guard < 40; guard++) {
            ui.audit = true;
            r.frame(1 / 60f);
            ui.audit = false;
            n++;
            if (r.game.screen == Game.S_PLAY || r.game.scrollLeft() <= 0) break;
            r.game.wheel(-6, r.w / 2f, r.h / 2f);
        }
        if (r.game.screen != Game.S_PLAY) {
            r.game.wheel(10000, r.w / 2f, r.h / 2f);
            r.frame(1 / 60f);
        }
        return n;
    }
}
