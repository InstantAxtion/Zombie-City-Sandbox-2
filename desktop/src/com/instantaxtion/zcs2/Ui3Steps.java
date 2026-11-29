package com.instantaxtion.zcs2;

/** Ui3Shot's steps for the screens added in the 1.5 interface round. */
final class Ui3Steps {
    static Game g() {
        return UiShot.game;
    }

    static void customSteps() throws Exception {
        // c01 is the map step
        Ui3Shot.tap("ngnext");
        Ui3Shot.frames(2);
        Ui3Shot.shot("c02-custom-start");
        Ui3Shot.tap("ngnext");
        Ui3Shot.frames(2);
        Ui3Shot.shot("c03-custom-role");
        Ui3Shot.tap("ngnext");
        Ui3Shot.frames(2);
        Ui3Shot.shot("c04-custom-rules");
        Ui3Shot.tap("stakes");
        Ui3Shot.frames(2);
        Ui3Shot.shot("c04b-custom-difficulty-dropdown");
        UiShot.tapPick(3);
        Ui3Shot.tap("ngnext");
        Ui3Shot.frames(2);
        Ui3Shot.shot("c04c-custom-go");
        UiShot.tapPick(-1);
        g().ngStakesPick = 2;
        g().ngStep = 1;
        Ui3Shot.frames(2);
    }

    static void stakesDropdown() throws Exception {
        // the base: its goal, the difficulty and go
        g().ngStep = 3;
        Ui3Shot.frames(2);
        Ui3Shot.shot("c07-custom-base-difficulty");
        g().ngStep = 4;
        Ui3Shot.frames(2);
        Ui3Shot.shot("c08-custom-base-go");
    }

    static void start() throws Exception {
        g().ngStep = 4;
        Ui3Shot.frames(1);
        UiShot.tap("start");
    }

    static void playExtras() throws Exception {
        Game gm = g();
        World w = gm.w;
        // the pause hints, fast-forward's skip, the quick menu, the box, a tooltip, following a vehicle
        Ui3Extra.run(gm, w);
    }

    static void saves() throws Exception {
        Ui3Extra.saves(g());
    }

    static void reportOpen() throws Exception {
        Ui3Extra.reportSections(g(), "g09");
    }

    static void reportOpen2() throws Exception {
        Ui3Extra.reportSections(g(), "g12");
    }

    static void reportOpen3() throws Exception {
        Ui3Extra.reportSections(g(), "b03");
    }

    static void longAlert() throws Exception {
        Ui3Extra.longAlert(g());
    }
}
