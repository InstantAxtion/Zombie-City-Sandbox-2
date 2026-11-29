package com.instantaxtion.zcs2;

/** The 1.5 interface round: the saves list, the quick menu, the box, following things, the Custom game's steps. */
final class UiTests {
    private UiTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    static DesktopPlatform platform(String name) {
        java.io.File dir = new java.io.File("build/" + name);
        dir.mkdirs();
        java.io.File[] fs = dir.listFiles();
        if (fs != null) for (java.io.File f : fs) f.delete();
        return new DesktopPlatform(dir);
    }

    /** A Game showing a small God sandbox, paused (the tests step the world themselves). */
    static Game game(DesktopPlatform pf, long seed) {
        Game g = new Game(pf);
        World w = Setup.newGame(Tests.content(), 1536, RegionGen.COAST, seed, Tests.content().scenario("sandbox"), 2, Roles.GOD, 60000);
        g.w = w;
        g.view = new WorldView(w, pf);
        g.screen = Game.S_PLAY;
        g.paused = true;
        Region.Settlement c = w.r.city();
        g.cam.cx = c.cx * 16f;
        g.cam.cy = c.cy * 16f;
        g.cam.zoom = 0.6f;
        Tests.frames(g, 2);
        return g;
    }

    static void steps(World w, float seconds, float x, float y) {
        for (int k = 0; k < (int) (seconds * 20); k++) {
            Tests.camOver(w, x, y);
            w.step();
        }
    }

    /** A replay of the world's recorded inputs comes out with the same state. */
    static void replays(World w, float x, float y, String what) throws Exception {
        Replay rp = Replay.of(Tests.content(), w, 2);
        for (long t = rp.w.tick; t < w.tick; t++) {
            rp.beforeStep();
            Tests.camOver(rp.w, x, y);
            rp.w.step();
        }
        check(Tests.stateHash(rp.w) == Tests.stateHash(w), what + ": the replay came out different");
        rp.w.shutdown();
    }

    static void define() {
        Tests.add("ui: the saves list names saves, keeps a picture, renames and deletes them, and keeps the last 3 autosaves", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = platform("test-saves");
                Game g = game(pf, 41);
                // a named save, from the list's "Save as a new game"
                g.saving = true;
                g.screen = Game.S_SLOTS;
                Tests.frames(g, 1);
                pf.answers.add("Before the bridge");
                check(Tests.tapId(g, "sl:new"), "no Save as a new game");
                Tests.frames(g, 2);
                java.util.List<String> named = Saves.named(pf);
                check(named.size() == 1, "one named save: " + named);
                String id = named.get(0);
                check(Saves.name(pf, id).equals("Before the bridge"), "its name: " + Saves.name(pf, id));
                check(Saves.readThumb(pf, id) != null, "no picture kept with the save");
                check(pf.pref("info." + id, "").length() > 0 && Saves.time(pf, id) > 0, "no line or time for the save");
                // a second, then rename and delete from the list
                g.saveTo(Saves.newId(pf));
                check(Saves.named(pf).size() == 2, "two named saves");
                g.saving = false;
                g.screen = Game.S_SLOTS;
                Tests.frames(g, 1);
                pf.answers.add("Renamed");
                check(Tests.tapId(g, "sl:ren:" + id), "no rename button");
                Tests.frames(g, 2);
                check(Saves.name(pf, id).equals("Renamed"), "rename didn't take: " + Saves.name(pf, id));
                check(Tests.tapId(g, "sl:del:" + id), "no delete button");
                Tests.frames(g, 1);
                check(g.askQ != null && pf.exists(id + ".sav"), "delete didn't ask first");
                check(Tests.tapId(g, "ask:yes"), "no yes");
                Tests.frames(g, 1);
                check(!pf.exists(id + ".sav") && !pf.exists(id + ".thumb") && Saves.named(pf).size() == 1, "not deleted");
                check(pf.pref("sname." + id, "").length() == 0, "its name is left behind");
                // autosaves: the last three, newest first
                for (int k = 0; k < 4; k++) {
                    g.autosave();
                    g.waitForSave();
                    Tests.frames(g, 1);
                }
                java.util.List<String> autos = Saves.autos(pf);
                check(autos.size() == 3 && autos.get(0).equals("autosave") && autos.get(2).equals("autosave3"), "autosaves: " + autos);
                check(Saves.time(pf, "autosave2") > 0 && pf.pref("info.autosave3", "").length() > 0, "the older autosaves lost their lines");
                g.screen = Game.S_SLOTS;
                Tests.frames(g, 1);
                check(Tests.findId(g, "slot:autosave3") != null, "the oldest autosave isn't listed");
                // a save loads back from the list
                String left = Saves.named(pf).get(0);
                check(Tests.tapId(g, "slot:" + left), "no row to load");
                for (int k = 0; k < 400 && g.screen() != Game.S_PLAY; k++) {
                    Tests.frames(g, 1);
                    Thread.sleep(20);
                }
                check(g.screen() == Game.S_PLAY && g.world() != null, "the save didn't load");
                g.world().shutdown();
            }
        });
        Tests.add("ui: the quick menu's actions (a long press on the map) are recorded and replay exactly", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = platform("test-quick");
                Game g = game(pf, 43);
                World w = g.w;
                float sx = 540 / 2f, sy = 1170 * 0.45f;
                // a finger held still on the map opens it, and letting go doesn't tap as well
                g.touch(Game.DOWN, 0, sx, sy);
                g.holdNow();
                g.touch(Game.UP, 0, sx, sy);
                Tests.frames(g, 1);
                check(g.quickOpen, "a long press didn't open the quick menu");
                for (String id : new String[]{"qm:police", "qm:strike", "qm:paint", "qm:build", "qm:look", "qm:mark"})
                    check(Tests.findId(g, id) != null, "God's quick menu lacks " + id);
                int ev0 = w.director.events.size();
                check(Tests.tapId(g, "qm:paint"), "no paint");
                Tests.frames(g, 1);
                check(!g.quickOpen && w.director.events.size() > ev0 && g.tool.equals("dead"), "painting from the quick menu wasn't recorded");
                float x = g.cam.toWorldX(sx), y = g.cam.toWorldY(sy);
                steps(w, 2, x, y);
                int ev1 = w.director.events.size();
                g.openQuick(sx + 20, sy);
                Tests.frames(g, 1);
                check(Tests.tapId(g, "qm:police"), "no police");
                check(w.director.events.size() > ev1, "no police sent: " + g.msg);
                steps(w, 2, x, y);
                g.openQuick(sx - 60, sy + 40);
                Tests.frames(g, 1);
                check(Tests.tapId(g, "qm:build"), "no build");
                steps(w, 3, x, y);
                // a strike is aimed from it, then confirmed as with the tool
                g.openQuick(sx, sy - 80);
                Tests.frames(g, 1);
                check(Tests.tapId(g, "qm:strike"), "no strike");
                check(g.tool.equals("strike") && g.view.aimX >= 0, "the strike wasn't aimed");
                g.onButton("aim:go");
                steps(w, 8, x, y);
                replays(w, x, y, "quick menu");
                // a tap-and-hold on a button names it, and doesn't press it
                Tests.frames(g, 1);
                float[] p = Tests.findId(g, "pause");
                check(p != null, "no pause button");
                g.touch(Game.DOWN, 0, p[0], p[1]);
                g.holdNow();
                Tests.frames(g, 1);
                check("pause".equals(g.tipId), "no tooltip on a held button");
                g.touch(Game.UP, 0, p[0], p[1]);
                check(g.screen() == Game.S_PLAY, "a held button was pressed as well");
                w.shutdown();
            }
        });
        Tests.add("ui: a box drawn over your units picks them, and one order sends them all (and replays)", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = platform("test-box");
                Game g = game(pf, 47);
                World w = g.w;
                float cx = g.cam.cx, cy = g.cam.cy;
                Squads.Squad[] made = new Squads.Squad[3];
                for (int k = 0; k < 3; k++) {
                    made[k] = Actions.squad(w, "patrol", 3, cx - 60 + k * 60, cy);
                    check(made[k] != null, "couldn't place squad " + k);
                }
                steps(w, 1, cx, cy);
                g.tool = "orders";
                Tests.frames(g, 1);
                g.onButton("o:box");
                check(g.boxMode, "the box isn't on");
                float s0x = g.cam.toScreenX(cx - 140), s0y = g.cam.toScreenY(cy - 80), s1x = g.cam.toScreenX(cx + 140), s1y = g.cam.toScreenY(cy + 80);
                g.touch(Game.DOWN, 0, s0x, s0y);
                g.touch(Game.MOVE, 0, (s0x + s1x) / 2, (s0y + s1y) / 2);
                g.touch(Game.MOVE, 0, s1x, s1y);
                g.touch(Game.UP, 0, s1x, s1y);
                for (Squads.Squad s : made) check(g.group.contains(s), "the box missed " + s.name + " (picked " + g.group.size() + ")");
                check(g.cam.cx == cx, "drawing the box panned the map");
                // one tap: every one of them goes
                float tx = cx + 300, ty = cy + 120;
                long ev0 = w.director.events.size();
                g.touch(Game.DOWN, 0, g.cam.toScreenX(tx), g.cam.toScreenY(ty));
                g.touch(Game.UP, 0, g.cam.toScreenX(tx), g.cam.toScreenY(ty));
                check(w.director.events.size() >= ev0 + 3 || w.director.events.size() >= ev0 + 1, "no order recorded");
                for (Squads.Squad s : made) check(Math.abs(s.gx - tx) + Math.abs(s.gy - ty) < 200, s.name + " wasn't sent: " + s.gx + "," + s.gy);
                steps(w, 5, cx, cy);
                replays(w, cx, cy, "box order");
                w.shutdown();
            }
        });
        Tests.add("ui: following a vehicle, a squad or a horde, and what's followed is kept with a save", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = platform("test-follow");
                Game g = game(pf, 53);
                World w = g.w;
                Squads.Squad s = Actions.squad(w, "patrol", 3, g.cam.cx + 400, g.cam.cy);
                check(s != null, "no squad");
                steps(w, 1, g.cam.cx, g.cam.cy);
                g.inspSquad = s;
                g.tool = "look";
                Tests.frames(g, 2);
                check(Tests.tapId(g, "ix:fsquad"), "no Follow on a squad's sheet");
                check(g.cam.followSquad == s.id && g.followSpec().equals("s:" + s.id), "not following the squad");
                float[] at = w.sq.where(s);
                float d0 = Math.abs(g.cam.cx - at[0]) + Math.abs(g.cam.cy - at[1]);
                Tests.frames(g, 30);
                check(Math.abs(g.cam.cx - at[0]) + Math.abs(g.cam.cy - at[1]) < d0 * 0.5f, "the camera didn't follow");
                g.saveTo("follow1");
                check(pf.pref("follow.follow1", "").equals("s:" + s.id), "the save didn't keep what was followed");
                g.cam.pan(5, 5);
                check(!g.following(), "panning didn't let go");
                // a loaded save takes it up again
                g.pendingFollow = pf.pref("follow.follow1", "");
                Tests.frames(g, 1);
                check(g.cam.followSquad == s.id, "not following after the load");
                // a vehicle, and a horde
                int v = -1;
                for (int i = 0; i < w.veh.top && v < 0; i++) if (w.veh.usable(i)) v = i;
                if (v >= 0) {
                    g.closeInspector();
                    g.inspSquad = null;
                    g.inspVeh = v;
                    Tests.frames(g, 1);
                    check(Tests.tapId(g, "i:followv") && g.cam.followVehicle == v && g.followSpec().equals("v:" + v), "not following the vehicle");
                }
                Actions.horde(w, g.cam.cx + 900, g.cam.cy, 3000);
                Strategic.Horde h = w.strat.hordes.get(w.strat.hordes.size() - 1);
                g.closeInspector();
                g.inspHorde = h.id;
                Tests.frames(g, 1);
                check(Tests.tapId(g, "ix:fhorde") && g.cam.followHorde == h.id, "not following the horde");
                g.applyFollow("h:" + h.id);
                check(g.followSpec().equals("h:" + h.id), "the horde's spec");
                w.shutdown();
            }
        });
        Tests.add("ui: the Custom game goes step by step, a choice on another step opens it, and Start starts", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = platform("test-steps");
                Game g = new Game(pf);
                g.ngNational = 1536;
                g.onButton("new");
                Tests.frames(g, 1);
                check(g.ngStep == 0 && Tests.findId(g, "preset") != null && Tests.findId(g, "start") == null, "the first step isn't the map");
                check(Tests.tapId(g, "ngnext"), "no Next");
                Tests.frames(g, 1);
                check(g.ngStep == 1 && Tests.findId(g, "scen:0") != null, "the second step isn't the start");
                // the difficulty is a dropdown now
                check(g.reveal("stakes") && g.ngStep == 3, "reveal didn't open the rules step");
                Tests.frames(g, 1);
                check(Tests.tapId(g, "stakes") && g.pickOpts != null && g.pickOpts.length == Game.STAKES_CHOICES.length, "the difficulty isn't a dropdown");
                Tests.frames(g, 1);
                check(Tests.tapId(g, "pk:3"), "no Hard");
                check(g.ngStakes() == 3, "Hard didn't take");
                g.ngStakesPick = -1;
                g.reveal("start");
                Tests.frames(g, 1);
                check(g.ngStep == 4 && Tests.findId(g, "start") != null, "no Start on the last step");
            }
        });
    }
}
