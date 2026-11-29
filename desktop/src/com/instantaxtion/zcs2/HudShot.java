package com.instantaxtion.zcs2;

import java.io.File;

/**
 * The play HUD at a busy moment, for God's sandbox and a President with stakes:
 * java HudShot out W H density. Shots: hud-god.png, hud-god-stakes.png (God, Normal picked), hud-president.png.
 */
public final class HudShot {
    public static void main(String[] a) throws Exception {
        UiShot.out = a[0];
        UiShot.W = Integer.parseInt(a[1]);
        UiShot.H = Integer.parseInt(a[2]);
        float density = Float.parseFloat(a[3]);
        new File(UiShot.out).mkdirs();
        File dir = new File("build/hudshot-data");
        UiShot.deleteAll(dir);
        DesktopPlatform pf = new DesktopPlatform(dir);
        pf.density = density;
        UiShot.game = new Game(pf);
        UiShot.frames(3);
        if (a.length > 4 && a[4].equals("mid")) {
            mid(a.length > 5 ? a[5] : "ZC2-28672-0-7-lab_leak");
            System.out.println("ok");
            System.exit(0);
        }
        one(Roles.GOD, -1, "hud-god");
        one(Roles.GOD, 2, "hud-god-stakes");
        one(Roles.PRESIDENT, -1, "hud-president");
        System.out.println("ok");
        System.exit(0);
    }

    /** A national game a day and a half in, the capital quarantined, at mid zoom: refugees, formations, rings, the radio. */
    static void mid(String code) throws Exception {
        Game game = UiShot.game;
        UiShot.tap("new");
        UiShot.frames(2);
        if (!game.applyCode(code)) throw new IllegalStateException("code refused: " + code);
        UiShot.frames(2);
        UiShot.tap("start");
        long t0 = System.currentTimeMillis();
        while (game.screen() != Game.S_PLAY) {
            UiShot.frames(1);
            Thread.sleep(50);
        }
        World w = game.world();
        game.speedIdx = game.maxSpeedIdx();
        while (w.time < 36 * 3600 && System.currentTimeMillis() - t0 < 900000) {
            if (w.stakes.card != null) UiShot.tap("dec:0");
            UiShot.frames(20);
        }
        game.speedIdx = 0;
        Region.Settlement cap = w.r.city();
        Actions.quarantine(w, w.r.settlements.indexOf(cap), true);
        Actions.paint(w, cap.cx * 16f, cap.cy * 16f, 10, 40, 0);
        w.news.radio("Juliet 12: on the ground, moving to the fight", cap.cx * 16f, cap.cy * 16f, News.UNIT);
        w.news.radio("Man down: Private Chen", cap.cx * 16f, cap.cy * 16f, News.LOSS);
        System.out.println("mid: " + w.clock() + ", " + w.strat.columns.size() + " columns, " + w.forces.formations.size() + " formations");
        UiShot.look(0.035f, cap.cx * 16f, cap.cy * 16f);
        UiShot.shot("mid-city");
        UiShot.look(0.12f, cap.cx * 16f, cap.cy * 16f);
        UiShot.shot("mid-city-closer");
        w.shutdown();
    }

    static void setStakes(int v) throws Exception {
        try {
            Game.class.getDeclaredField("ngStakesPick").setInt(UiShot.game, v);
        } catch (NoSuchFieldException e) {
            Game.class.getDeclaredField("ngStakes").setInt(UiShot.game, v < 0 ? 2 : v);
        }
    }

    static void one(int role, int stakes, String name) throws Exception {
        Game game = UiShot.game;
        if (game.screen() == Game.S_PLAY) {
            UiShot.tap("pause");
            UiShot.frames(2);
            UiShot.tap("tomenu");
            UiShot.frames(3);
        }
        UiShot.tap("new");
        UiShot.frames(2);
        UiShot.tap("mode:0");
        UiShot.frames(1);
        UiShot.tap("scen:1");
        game.ngRole = role;
        setStakes(stakes);
        UiShot.frames(2);
        UiShot.tap("start");
        UiShot.waitPlay();
        int n = 0;
        while (n++ < 400) {
            if (game.w.stakes.card != null) UiShot.tap("dec:0");
            UiShot.frames(1);
        }
        World w = game.w;
        if (w.stakes.on) w.gov.trust = 5;
        Actions.paint(w, game.cam.cx, game.cam.cy, 10, 40, 0);
        // a fight out of view on each side, and a long headline
        w.news.headline("Police: an escorted evacuation corridor is open from Uniondale to the Hempstead interchange", game.cam.cx, game.cam.cy);
        w.news.radio("Rescue: police and a bus are going in for people trapped in Port Blackburg", game.cam.cx, game.cam.cy, News.CALL);
        w.news.radio("Artillery: fire mission on a mass of the dead round New Fair Springs", game.cam.cx, game.cam.cy, News.COMMAND);
        w.news.radio("Mayor Lisa Allen (Silverridge): everyone in Silverridge is to shelter indoors", game.cam.cx, game.cam.cy, News.COMMAND);
        game.toast("Couldn't save: length=512; index=512");
        UiShot.frames(4);
        UiShot.shot(name);
    }
}
