package com.instantaxtion.zcs2.v2;

import java.io.File;

/**
 * Screenshots of every screen, played through with taps like a player would (a phone-sized window).
 *   ./test.sh --shots                                 (build/shots)
 *   java -cp build/test com.instantaxtion.zcs2.v2.Shots dir [width height density]
 */
public final class Shots {
    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "build/shots");
        int w = args.length > 2 ? Integer.parseInt(args[1]) : 1080, h = args.length > 2 ? Integer.parseInt(args[2]) : 2340;
        float density = args.length > 3 ? Float.parseFloat(args[3]) : 3f;
        Driver r = new Driver(w, h, density);
        r.settle();
        r.shot(dir, "01-menu");
        r.mustTap(Game.A_CAMPAIGNS, 0);
        Thumbs.waitAll(60000);
        r.shot(dir, "02-campaigns");
        r.mustTap(Game.A_VIEW, 0);
        r.mustTap(Game.A_PIN, 0);
        r.shot(dir, "03-world-card");
        r.mustTap(Game.A_STAGE, 4);
        r.mustTap(Game.A_STAGE, 1);
        r.shot(dir, "04-stage");
        r.mustTap(Game.A_PLAN, 1);
        r.settle();
        r.shot(dir, "05-planning");
        Play p = r.game.play;
        UiTests.plan(r);
        r.shot(dir, "06-plan-haven");
        int b = UiTests.firstUnitBuilding(p);
        r.look(p.town.bCx[b], p.town.bCy[b], 300);
        r.tapWorld(p.town.bCx[b], p.town.bCy[b]);
        r.shot(dir, "07-unit-card");
        p.clearSel();
        p.view.fit();
        p.view.mode = MapArt.MODE_CLASS;
        r.shot(dir, "08-overlay-classes");
        p.view.mode = MapArt.MODE_HEIGHT;
        r.shot(dir, "09-overlay-height");
        p.view.mode = MapArt.MODE_PLAIN;
        r.mustTap(Play.A_LOADOUT, 0);
        r.shot(dir, "10-loadout");
        r.mustTap(Play.A_LOADOUT_DONE, 0);
        r.mustTap(Play.A_READY, 0);
        if (p.readyWarn) {
            r.shot(dir, "11-ready-warning");
            r.mustTap(Play.A_READY_ANYWAY, 0);
        }
        r.mustTap(Play.A_SPEED, 4);
        r.run(25);
        p.view.fit();
        r.shot(dir, "12-battle");
        // closer, where the zombies are
        int z = SimTests.firstOf(p.sim, Sim.K_ZOMBIE);
        if (z >= 0) {
            r.look(p.sim.x[z], p.sim.y[z], 250);
            r.shot(dir, "13-battle-close");
        }
        r.mustTap(Play.A_ABILITY, Rules.AB_DROP);
        r.shot(dir, "14-ability");
        if (z >= 0) r.tapWorld(p.sim.x[z], p.sim.y[z]);
        r.run(20);
        r.shot(dir, "15-battle-later");
        r.mustTap(Play.A_MENU, 0);
        r.shot(dir, "16-pause");
        r.mustTap(Play.A_RESUME, 0);
        while (r.game.screen == Game.S_PLAY) r.run(60);
        r.shot(dir, "17-result");
        // a later stage battle with mutants, heat on
        Driver m = new Driver(w, h, density);
        m.settle();
        Scenario sc = Campaign.all().get(3).stage(3, 4);
        Town t = sc.buildTown();
        Bot bot = new Bot(Bot.GOOD, sc, t);
        m.game.play = new Play(m.game, sc, t, bot.plan(), null);
        m.game.screen = Game.S_PLAY;
        m.game.play.ready(true);
        Sim s = m.game.play.sim;
        for (int k = 0; k < 5000 && s.outcome == Sim.RUNNING; k++) {
            bot.act(s);
            s.step();
        }
        m.game.play.view.allTilesNow = true;
        m.game.play.speed = 0;
        m.game.play.view.fit();
        m.shot(dir, "18-lindau-stage4");
        m.game.setHeat(true);
        m.shot(dir, "19-heat");
        m.game.setHeat(false);
        // free play and picking a place
        Driver f = new Driver(w, h, density);
        f.settle();
        f.mustTap(Game.A_FREE, 0);
        f.shot(dir, "20-free-play");
        f.mustTap(Game.A_PICK, 0);
        World pw = f.game.pickWorld;
        f.tapAt(pw.sx(4.83f), pw.sy(45.76f));
        f.shot(dir, "21-pick-place");
        f.tapAt(pw.sx(-1.5f), pw.sy(52.5f));
        f.shot(dir, "22-pick-uk");
        for (int k = 0; k < 5 && f.game.screen != Game.S_MENU; k++) {
            f.game.back();
            f.settle();
        }
        f.mustTap(Game.A_UNLOCKS, 0);
        f.shot(dir, "23-unlocks");
        f.game.back();
        f.settle();
        f.mustTap(Game.A_SETTINGS, 0);
        f.shot(dir, "24-settings");
        f.game.back();
        f.settle();
        f.mustTap(Game.A_HELP, 0);
        f.shot(dir, "25-help");
        // the tour
        DesktopPlatform pf = new DesktopPlatform(null);
        pf.setPref("tutorial", "");
        Driver tr = new Driver(w, h, density, pf);
        tr.settle();
        tr.mustTap(Game.A_CAMPAIGNS, 0);
        tr.mustTap(Game.A_STAGE, 1);
        tr.mustTap(Game.A_PLAN, 1);
        tr.settle();
        tr.mustTap(Tutorial.A_NEXT, 0);
        tr.shot(dir, "26-tour");
        System.out.println("screenshots in " + dir);
    }
}
