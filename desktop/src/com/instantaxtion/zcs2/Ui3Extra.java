package com.instantaxtion.zcs2;

/** Ui3Shot: the in-game pieces of the 1.5 interface round. */
final class Ui3Extra {
    static void run(Game gm, World w) throws Exception {
    }

    static void saves(Game gm) throws Exception {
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
    }
}
