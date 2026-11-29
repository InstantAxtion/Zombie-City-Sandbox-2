package com.instantaxtion.zcs2;

import java.io.File;

/**
 * Screenshots of the screens the 1.5 interface round changed: the Custom game steps, the report, the saves list,
 * the pause menu and settings, the sheets with their actions, the quick menu, the end screens of stakes and the base.
 *   java ... Ui3Shot outDir width height density
 */
public final class Ui3Shot {
    static Game game;

    public static void main(String[] a) throws Exception {
        String out = a[0];
        UiShot.out = out;
        UiShot.W = Integer.parseInt(a[1]);
        UiShot.H = Integer.parseInt(a[2]);
        float density = Float.parseFloat(a[3]);
        new File(out).mkdirs();
        File dir = new File("build/ui3shot-data-" + UiShot.W);
        UiShot.deleteAll(dir);
        DesktopPlatform pf = new DesktopPlatform(dir);
        pf.density = density;
        game = new Game(pf);
        UiShot.game = game;
        pf.setPref("tutorial.offered", "1");
        frames(3);
        step("custom", new Step() { public void run() throws Exception { custom(); } });
        step("play", new Step() { public void run() throws Exception { play(); } });
        step("base", new Step() { public void run() throws Exception { base(); } });
        System.out.println("ok");
        System.exit(0);
    }

    interface Step {
        void run() throws Exception;
    }

    static void step(String name, Step s) {
        try {
            s.run();
        } catch (Throwable t) {
            System.out.println("step " + name + " failed: " + t);
            t.printStackTrace(System.out);
        }
    }

    static void frames(int n) {
        UiShot.frames(n);
    }

    static void shot(String n) throws Exception {
        UiShot.shot(n);
    }

    static void tap(String id) {
        UiShot.tap(id);
        frames(1);
    }

    static boolean tryTap(String id) {
        if (game.ui.find(id) == null && !game.reveal(id)) return false;
        frames(1);
        if (game.ui.find(id) == null) return false;
        tap(id);
        return true;
    }

    static void waitPreview() throws Exception {
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 20000 && game.previewRegion() == null) {
            frames(1);
            Thread.sleep(50);
        }
        frames(3);
    }

    static void toMenu() {
        game.screen = Game.S_MENU;
        frames(2);
    }

    static void custom() throws Exception {
        tap("new");
        frames(2);
        game.applyCode("ZC2-1536-0-5-lab_leak");
        waitPreview();
        shot("c01-custom");
        Ui3Steps.customSteps();
        tryTap("mode:3");
        waitPreview();
        shot("c05-custom-base");
        game.ngScenario = 4;
        frames(2);
        tryTap("bs:2");
        float[] pv = game.ui.find("bpick");
        if (pv != null) UiShot.tapAt(pv[0] + 30, pv[1] + 20);
        frames(2);
        shot("c06-custom-pick-anywhere");
        Ui3Steps.stakesDropdown();
        toMenu();
    }

    static void play() throws Exception {
        tap("new");
        frames(2);
        game.applyCode("ZC2-1536-0-5-lab_leak");
        game.ngMode = 0;
        game.ngRole = Roles.PRESIDENT;
        game.ngStakesPick = 2;
        frames(2);
        Ui3Steps.start();
        UiShot.waitPlay();
        World w = game.w;
        while (w.stakes.card != null || game.cardPaused) {
            if (game.ui.find("dec:0") != null) tap("dec:0");
            else break;
        }
        game.speedIdx = 3;
        frames(240);
        while (w.stakes.card != null && game.ui.find("dec:0") != null) tap("dec:0");
        frames(10);
        shot("g01-play");
        Ui3Steps.playExtras();
        // the sheets: a town, a squad, a vehicle
        if (!w.r.settlements.isEmpty()) {
            game.closeInspector();
            game.inspSettle = w.r.city().id;
            frames(3);
            shot("g02-sheet-town");
        }
        game.closeInspector();
        Squads.Squad sq = null;
        for (Squads.Squad s : w.sq.list) if (s != null && s.alive && s.n > 0) { sq = s; break; }
        if (sq != null) {
            game.inspSquad = sq;
            game.cam.cx = w.e.x[sq.mem[0]];
            game.cam.cy = w.e.y[sq.mem[0]];
            game.cam.zoom = 0.8f;
            frames(3);
            shot("g03-sheet-squad");
        }
        game.closeInspector();
        for (int v = 0; v < w.veh.top; v++)
            if (w.veh.usable(v)) {
                game.inspVeh = v;
                game.cam.cx = w.veh.x[v];
                game.cam.cy = w.veh.y[v];
                frames(3);
                shot("g04-sheet-vehicle");
                break;
            }
        game.closeInspector();
        frames(2);
        // the pause menu, settings, the saves, the report
        tap("pause");
        frames(2);
        shot("g05-pause");
        tap("save");
        frames(2);
        shot("g06-saves-save");
        Ui3Steps.saves();
        game.screen = Game.S_PAUSE;
        frames(2);
        tap("settings");
        frames(2);
        shot("g07-settings");
        game.onButton("back");
        frames(2);
        game.screen = Game.S_PAUSE;
        frames(1);
        tap("report");
        frames(3);
        shot("g08-report");
        Ui3Steps.reportOpen();
        game.screen = Game.S_PLAY;
        game.paused = false;
        frames(2);
        // an alert with a long title, and the end with stakes
        Ui3Steps.longAlert();
        w.stakes.end(true, "Outbreak contained", "Every zombie is down and no one bitten is left to turn. " + News.num(w.stakes.lost) + " people were lost.");
        frames(4);
        shot("g10-stakes-end");
        tap("report");
        frames(3);
        shot("g11-report-end");
        Ui3Steps.reportOpen2();
        w.shutdown();
        toMenu();
    }

    static void base() throws Exception {
        tap("new");
        frames(2);
        game.applyCode("ZC2-1536-0-5-base_police");
        frames(3);
        Ui3Steps.start();
        UiShot.waitPlay();
        World w = game.w;
        game.baseUi.tip = -1;
        Base b = w.base;
        BaseTests.bot(w, true);
        b.goal = 1;
        Actions.base(w, Base.OP_START);
        int guard = 0;
        while (!w.ended && guard++ < 20 * 3000) {
            Tests.camOver(w, b.cx, b.cy);
            w.step();
        }
        game.recordBest();
        frames(20);
        shot("b01-base-end");
        tap("report");
        frames(4);
        shot("b02-base-report");
        Ui3Steps.reportOpen3();
        w.shutdown();
        toMenu();
    }
}
