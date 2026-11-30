package com.instantaxtion.zcs2.v2;

import java.io.File;

/**
 * Screenshots of every screen, played through with taps like a player would (a phone-sized 720 x 1560 window).
 *   ./test.sh --shots                                 (build/shots)
 *   java -cp build/test com.instantaxtion.zcs2.v2.Shots dir [width height density]
 */
public final class Shots {
    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "build/shots");
        int w = args.length > 2 ? Integer.parseInt(args[1]) : 720, h = args.length > 2 ? Integer.parseInt(args[2]) : 1560;
        float density = args.length > 3 ? Float.parseFloat(args[3]) : 1.85f;
        Driver r = new Driver(w, h, density);
        r.settle();
        r.shot(dir, "01-menu");
        r.mustTap(Game.A_MISSIONS, -1);
        r.shot(dir, "02-missions");
        r.mustTap(Game.A_MISSION, 1);
        r.shot(dir, "03-brief");
        r.mustTap(Game.A_PLAN, 1);
        r.settle();
        r.shot(dir, "04-planning");
        Play p = r.game.play;
        float c = p.town.sizeM() / 2;
        // the river crossing: squads on the bridges, roadblocks on the west bank, a safe zone east
        r.place(Plan.ARMY, 1340, 1460);
        r.place(Plan.POLICE, 1700, 1330);
        r.place(Plan.POLICE, 900, 1150);
        r.place(Plan.ROADBLOCK, 950, 1450);
        r.place(Plan.ROADBLOCK, 1000, 1600);
        r.place(Plan.ZONE, 1900, 1500);
        r.shot(dir, "05-plan-closeup");
        p.view.fit();
        r.shot(dir, "06-plan-overview");
        r.mustTap(Play.A_START, 0);
        r.mustTap(Play.A_SPEED, 4);
        r.run(18);
        p.view.fit();
        r.shot(dir, "07-live-overview");
        // look at the outbreak: where the zombies are thickest
        Sim s = p.sim;
        float zx = c, zy = c;
        int most = -1;
        for (int i = 0; i < s.n; i++) {
            if (s.kind[i] != Sim.ZOMBIE) continue;
            int near = 0;
            for (int j = 0; j < s.n; j++)
                if (s.kind[j] != Sim.NONE && Sim.d2(s.x[i], s.y[i], s.x[j], s.y[j]) < 80 * 80) near += s.kind[j] == Sim.ZOMBIE ? 3 : 1;
            if (near > most) {
                most = near;
                zx = s.x[i];
                zy = s.y[i];
            }
        }
        p.view.cx = zx;
        p.view.cy = zy;
        p.view.zoom = 2.0f;
        p.view.clamp();
        r.mustTap(Play.A_SPEED, 1);
        r.run(1.5f);
        r.shot(dir, "08-live-closeup");
        // pick squad 1 and send it
        float mx = 0, my = 0;
        int m = 0;
        for (int i = 0; i < s.n; i++)
            if (s.squadOf[i] == 0 && s.kind[i] == Sim.ARMY) {
                mx += s.x[i];
                my += s.y[i];
                m++;
            }
        if (m > 0) {
            p.view.cx = mx / m;
            p.view.cy = my / m;
            p.view.zoom = 2.5f;
            p.view.clamp();
            r.frame(1 / 60f);
            r.tapWorld(mx / m, my / m);
            r.shot(dir, "09-squad-selected");
            r.mustTap(Play.A_DONE, 0);
        }
        r.mustTap(Play.A_MENU, 0);
        r.shot(dir, "10-pause");
        r.mustTap(Play.A_END, 0);
        r.mustTap(Play.A_CONFIRM_END, 0);
        r.shot(dir, "11-debrief");
        r.mustTap(Game.A_TO_MENU, 0);
        r.mustTap(Game.A_QUICK, 0);
        r.shot(dir, "12-quick");
        r.mustTap(Game.A_QUICK_PLAN, 0);
        r.settle();
        r.shot(dir, "13-quick-planning");
        r.mustTap(Play.A_MENU, 0);
        r.mustTap(Play.A_SAVE_QUIT, 0);
        r.shot(dir, "14-menu-continue");
        r.mustTap(Game.A_HELP, 0);
        r.shot(dir, "15-help");
        r.mustTap(Game.A_TAB, 1);
        r.shot(dir, "16-whats-new");
        r.mustTap(Game.A_TAB, 2);
        r.shot(dir, "17-credits");
        r.game.back();
        r.settle();
        r.mustTap(Game.A_SETTINGS, 0);
        r.shot(dir, "18-settings");
        System.out.println("screenshots in " + dir + "; unhandled taps: " + r.game.unhandled);
    }
}
