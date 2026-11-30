package com.instantaxtion.zcs2.v2;

/** Tests of the screens: drawn on a desktop at phone size, driven with taps. */
final class UiTests {
    private UiTests() {
    }

    static final String[] SCREENS = {"menu", "missions", "brief", "quick", "progress", "settings", "help", "planning", "live", "pause",
            "debrief", "world", "world-card"};

    static Driver driver() {
        Driver r = new Driver(540, 1170, 1.4f);
        r.settle();
        return r;
    }

    /** Gets a fresh driver to a screen the way a player would. */
    static void go(Driver r, String screen) {
        if (screen.equals("menu")) return;
        if (screen.equals("quick")) {
            r.mustTap(Game.A_QUICK, 0);
            return;
        }
        if (screen.equals("progress")) {
            r.mustTap(Game.A_PROGRESS, 0);
            return;
        }
        if (screen.equals("settings")) {
            r.mustTap(Game.A_SETTINGS, 0);
            return;
        }
        if (screen.equals("help")) {
            r.mustTap(Game.A_HELP, 0);
            return;
        }
        r.mustTap(Game.A_MISSIONS, 0);
        if (screen.equals("missions")) return;
        if (screen.startsWith("world")) {
            r.mustTap(Game.A_VIEW, 0);
            if (screen.equals("world-card")) r.mustTap(Game.A_PIN, 0);
            return;
        }
        r.mustTap(Game.A_MISSION, 0);
        if (screen.equals("brief")) return;
        r.mustTap(Game.A_PLAN, 0);
        r.settle();
        if (screen.equals("planning")) return;
        r.place(Plan.POLICE, 600, 600);
        r.mustTap(Play.A_START, 0);
        r.run(2);
        if (screen.equals("live")) return;
        r.mustTap(Play.A_MENU, 0);
        if (screen.equals("pause")) return;
        r.mustTap(Play.A_END, 0);
        r.mustTap(Play.A_CONFIRM_END, 0);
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
                    Tests.check(n > 0, screen + " has buttons");
                    int[][] targets = new int[n][];
                    for (int k = 0; k < n; k++) targets[k] = new int[]{ui.idAt(k), ui.argAt(k)};
                    for (int k = 0; k < n; k++) {
                        if (targets[k][0] < 0) continue; // a card's body, which only stops taps going through
                        Driver f = driver();
                        go(f, screen);
                        f.frame(1 / 60f);
                        f.mustTap(targets[k][0], targets[k][1]);
                        f.frame(1 / 60f);
                        Tests.check(f.game.unhandled == 0, screen + ": button " + targets[k][0] + "/" + targets[k][1] + " does nothing");
                        tapped++;
                    }
                }
                System.out.println("    " + tapped + " buttons on " + SCREENS.length + " screens, every one handled");
            }
        });
        Tests.test("ui.save-resume", new Tests.Test() {
            public void run() throws Exception {
                Driver r = driver();
                go(r, "live");
                r.mustTap(Play.A_SPEED, 4);
                r.run(4);
                Play p = r.game.play;
                int tick = p.sim.tick;
                long hash = p.sim.hash();
                r.game.onPause(); // the app is put away: saved
                // the app is started again (the same files and settings)
                Driver d2 = new Driver(540, 1170, 1.4f, r.pf);
                d2.settle();
                d2.mustTap(Game.A_CONTINUE, 0);
                d2.settle();
                Tests.check(d2.game.screen == Game.S_PLAY, "back in the game");
                Tests.check(d2.game.play.sim != null && d2.game.play.sim.tick == tick, "at the same moment");
                Tests.check(d2.game.play.sim.hash() == hash, "the same game");
                Tests.check(d2.game.play.speed == 0, "picked up paused");
            }
        });
        Tests.test("ui.planning-rules", new Tests.Test() {
            public void run() throws Exception {
                Driver r = driver();
                go(r, "planning");
                Play p = r.game.play;
                int before = p.plan.items.size();
                // a squad right on patient zero is refused
                p.view.cx = p.pzX;
                p.view.cy = p.pzY;
                p.view.zoom = 1.5f;
                r.frame(1 / 60f);
                r.mustTap(Play.A_TOOL, Plan.POLICE);
                r.tapWorld(p.pzX + 20, p.pzY + 10);
                Tests.check(p.plan.items.size() == before, "too close to patient zero");
                // spending: the budget goes down, and a tap on what was placed offers to remove it
                r.place(Plan.POLICE, 300, 300);
                Tests.check(p.plan.items.size() == before + 1, "placed");
                int spent = p.plan.spent();
                Plan.Item it = p.plan.items.get(p.plan.items.size() - 1);
                r.mustTap(Play.A_TOOL, Plan.POLICE); // put the tool down
                r.tapWorld(it.x, it.y);
                Tests.check(p.selItem == p.plan.items.size() - 1, "selected");
                r.mustTap(Play.A_REMOVE, 0);
                Tests.check(p.plan.spent() == spent - Plan.COST[Plan.POLICE], "refunded");
                // army isn't in the first mission
                r.frame(1 / 60f);
                Tests.check(!r.tap(Play.A_TOOL, Plan.ARMY), "no army in First Response");
            }
        });
        Tests.test("osm.import", new Tests.Test() {
            public void run() throws Exception {
                OsmImport imp = new OsmImport();
                imp.read(new java.io.File("desktop/testdata/sample-town.osm"));
                ZcmMap m = imp.convert("Sample", 16);
                byte[] data = m.toBytes();
                ZcmMap back = ZcmMap.read(data, false);
                Tests.check(back.name.equals("Sample") && back.buildings.size() == m.buildings.size(), "round trip");
                Tests.check(back.attribution.contains("OpenStreetMap"), "credit kept");
                Town t = Town.build(back, true, -1, -1, back.side * ZcmMap.M_PER_TILE);
                Tests.check(t.W > 0 && t.buildings.size() > 0, "a town from it");
            }
        });
    }
}
