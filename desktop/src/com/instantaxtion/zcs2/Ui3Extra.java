package com.instantaxtion.zcs2;

/** Ui3Shot: the in-game pieces of the 1.5 interface round. */
final class Ui3Extra {
    static void run(Game gm, World w) throws Exception {
        int W = UiShot.W, H = UiShot.H;
        float sx = (gm.freeL + gm.freeR) / 2, sy = (gm.freeT + gm.freeB) / 2;
        // paused: the hints
        gm.paused = true;
        Ui3Shot.frames(3);
        Ui3Shot.shot("e01-pause-hints");
        // the quick menu
        gm.openQuick(sx, sy);
        Ui3Shot.frames(2);
        Ui3Shot.shot("e02-quick-menu");
        gm.quickOpen = false;
        // a tooltip on a held button
        float[] p = gm.ui.find("pause");
        if (p != null) {
            gm.touch(Game.DOWN, 0, p[0], p[1]);
            gm.holdNow();
            Ui3Shot.frames(1);
            Ui3Shot.shot("e03-tooltip");
            gm.touch(Game.UP, 0, p[0], p[1]);
        }
        // the box: drawn half way
        gm.tool = "orders";
        Ui3Shot.frames(1);
        gm.onButton("o:box");
        gm.touch(Game.DOWN, 0, sx - W * 0.25f, sy - H * 0.08f);
        gm.touch(Game.MOVE, 0, sx + W * 0.2f, sy + H * 0.08f);
        Ui3Shot.frames(1);
        Ui3Shot.shot("e04-box");
        gm.touch(Game.UP, 0, sx + W * 0.2f, sy + H * 0.08f);
        Ui3Shot.frames(2);
        gm.tool = "look";
        gm.group.clear();
        gm.inspSquad = null;
        // fast-forward: skip to the next event
        gm.paused = false;
        gm.speedIdx = 5;
        Ui3Shot.frames(3);
        Ui3Shot.shot("e05-fast-forward-skip");
        gm.speedIdx = 0;
        gm.paused = true;
        // a horde's sheet, followed
        Actions.horde(w, gm.cam.cx + 800, gm.cam.cy, 4000);
        Strategic.Horde h = w.strat.hordes.get(w.strat.hordes.size() - 1);
        gm.closeInspector();
        gm.inspHorde = h.id;
        gm.cam.zoom = 0.1f;
        Ui3Shot.frames(2);
        gm.onButton("ix:fhorde");
        Ui3Shot.frames(10);
        Ui3Shot.shot("e06-horde-follow");
        gm.unfollow();
        gm.closeInspector();
        Ui3Shot.frames(1);
    }

    static void saves(Game gm) throws Exception {
        gm.saveTo("save1");
        Saves.rename(gm.pf, "save1", "Before the bridge");
        gm.saveTo("save2");
        Saves.rename(gm.pf, "save2", "Day one, holding");
        gm.autosave();
        gm.waitForSave();
        Ui3Shot.frames(1);
        gm.autosave();
        gm.waitForSave();
        Ui3Shot.frames(1);
        gm.saving = true;
        gm.screen = Game.S_SLOTS;
        Ui3Shot.frames(2);
        Ui3Shot.shot("g06b-saves-save");
        gm.saving = false;
        Ui3Shot.frames(2);
        Ui3Shot.shot("g06c-saves-load");
    }

    /** The report: every section open, shot from the top and further down. */
    static void reportSections(Game gm, String prefix) throws Exception {
        for (int k = 0; k < gm.rsecOpen.length; k++) gm.rsecOpen[k] = k == 0 || k == 1 || k == 2 || k == 3;
        Ui3Shot.frames(2);
        Ui3Shot.shot(prefix + "a-report-open");
        gm.mainScroll.set(UiShot.H * 0.8f);
        Ui3Shot.frames(2);
        Ui3Shot.shot(prefix + "b-report-scrolled");
        gm.mainScroll.set(0);
        Ui3Shot.frames(1);
    }

    static void longAlert(Game gm) throws Exception {
        gm.alertText = "Railway station lost at New Black Springs Central as the dead come through the yards from the east";
        gm.alertShow = 8;
        gm.alertX = gm.cam.cx;
        gm.alertY = gm.cam.cy;
        Ui3Shot.frames(2);
        Ui3Shot.shot("g09c-long-alert");
        gm.alertShow = 0;
    }
}
