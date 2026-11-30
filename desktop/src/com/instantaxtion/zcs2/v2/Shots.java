package com.instantaxtion.zcs2.v2;

import java.io.File;

/**
 * Screenshots of every screen, played through with taps like a player would (a phone-sized 720 x 1560 window).
 *   ./test.sh --shots                                 (build/shots)
 *   java -cp build/test com.instantaxtion.zcs2.v2.Shots dir [width height density]
 */
public final class Shots {
    static int missionIndex(String id) {
        for (int k = 0; k < Missions.all().size(); k++) if (Missions.all().get(k).id.equals(id)) return k;
        throw new AssertionError(id);
    }

    /** Points the camera at (x, y) at a zoom and draws a frame. */
    static void look(Driver r, float x, float y, float zoom) {
        MapView v = r.game.play.view;
        v.cx = x;
        v.cy = y;
        v.zoom = zoom;
        v.clamp();
        r.frame(1 / 60f);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "build/shots");
        int w = args.length > 2 ? Integer.parseInt(args[1]) : 720, h = args.length > 2 ? Integer.parseInt(args[2]) : 1560;
        float density = args.length > 3 ? Float.parseFloat(args[3]) : 1.85f;
        // a first start: one mission open, the rest locked
        Driver r = new Driver(w, h, density);
        r.settle();
        r.shot(dir, "01-menu");
        r.mustTap(Game.A_MISSIONS, -1);
        r.shot(dir, "02-missions-locked");
        // a quick game on a made-up town: the tools not unlocked yet, with the stars they take
        Driver qd = new Driver(w, h, density);
        qd.settle();
        qd.mustTap(Game.A_QUICK, 0);
        qd.mustTap(Game.A_QUICK_ROW, 1);
        qd.shot(dir, "03-quick-town-locked");
        qd.mustTap(Game.A_QUICK_ROW, 0);
        qd.mustTap(Game.A_QUICK_PLAN, 0);
        qd.settle();
        qd.mustTap(Play.A_LOCKED, Plan.FENCE);
        qd.shot(dir, "04-locked-tools");
        // First Response won with a good plan: the debrief shows what opened
        r.game.back();
        r.settle();
        r.mustTap(Game.A_MISSIONS, -1);
        r.mustTap(Game.A_MISSION, 0);
        r.mustTap(Game.A_PLAN, 0);
        r.settle();
        Play first = r.game.play;
        first.plan.items.addAll(new Bot(Bot.GOOD, first.sc, first.town).plan().items);
        r.mustTap(Play.A_START, 0);
        Bot bot = new Bot(Bot.GOOD, first.sc, first.town);
        while (first.sim.outcome == Sim.RUNNING) {
            bot.act(first.sim);
            first.sim.step();
        }
        r.game.debrief(first);
        r.settle();
        // the stars part way through their reveal, the score counting up
        r.game.debriefAt(Game.D_STAR0 + Game.D_STAR_GAP * 1.3f);
        r.shotNow(dir, "05a-debrief-reveal");
        r.shot(dir, "05-debrief-unlocked");
        r.mustTap(Game.A_TO_MENU, 0);
        r.mustTap(Game.A_PROGRESS, 0);
        r.shot(dir, "06-progress");
        r.game.wheel(-30, w / 2f, h / 2f);
        r.shot(dir, "07-progress-missions");
        r.game.back();
        r.settle();
        // further on: six missions won, a few upgrades bought
        r.game.progress = ProgressTests.with(3, 2, 2, 2, 1, 1);
        r.game.progress.buy(Progress.U_AMMO);
        r.game.progress.buy(Progress.U_AMMO);
        r.game.progress.buy(Progress.U_SCREEN);
        r.game.progress.buy(Progress.U_BUDGET);
        r.mustTap(Game.A_PROGRESS, 0);
        r.shot(dir, "08-progress-upgrades");
        r.game.back();
        r.settle();
        r.mustTap(Game.A_MISSIONS, -1);
        Thumbs.waitAll(60000);
        r.shot(dir, "09-missions");
        // the world map: a pin for each town, with the stars won there
        r.mustTap(Game.A_VIEW, 0);
        r.shot(dir, "09a-world-map");
        for (int k = 0; k < r.game.world.pins.size(); k++)
            if (r.game.world.pins.get(k).name.startsWith("Mystic")) r.mustTap(Game.A_PIN, k);
        r.shot(dir, "09b-world-card");
        r.mustTap(Game.A_VIEW, 1);
        int fair = missionIndex("county-fair");
        r.mustTap(Game.A_MISSION, fair);
        r.shot(dir, "10-brief");
        r.mustTap(Game.A_PLAN, fair);
        r.settle();
        r.shot(dir, "11-planning");
        Play p = r.game.play;
        // County Fair (Birch Landing): patient zero in Lakeview to the north, the fair bus due downtown at 8:05.
        // Squads and snipers south of the outbreak, checkpoints on the north roads, a fence across a street,
        // a supply point, roadblocks, and a safe zone south of the river.
        r.place(Plan.ARMY, 1350, 790);
        r.place(Plan.POLICE, 1130, 640);
        r.place(Plan.POLICE, 1570, 640);
        r.place(Plan.SNIPER, 1300, 800);
        r.place(Plan.CHECKPOINT, 1350, 2);
        r.place(Plan.CHECKPOINT, 976, 2);
        r.fence(1316, 380, 1384, 380);
        r.place(Plan.DEPOT, 1350, 900);
        r.place(Plan.ROADBLOCK, 1250, 700);
        r.place(Plan.ZONE, 1350, 1750);
        if (p.tool >= 0) r.mustTap(Play.A_TOOL, p.tool); // put the tool down
        look(r, 1350, 640, 1.0f);
        r.shot(dir, "12-plan-closeup");
        // a placed item, picked: what it is, and its refund
        Plan.Item sn = null;
        for (Plan.Item it : p.plan.items) if (it.kind == Plan.SNIPER) sn = it;
        look(r, sn.x, sn.y + 40, 1.6f);
        r.tapWorld(sn.x, sn.y);
        r.shot(dir, "13-plan-item");
        r.mustTap(Play.A_KEEP, 0);
        p.view.fit();
        r.shot(dir, "14-plan-overview");
        r.mustTap(Play.A_START, 0);
        r.mustTap(Play.A_SPEED, 4);
        r.run(9);
        p.view.fit();
        r.shot(dir, "15-live-overview");
        r.mustTap(Play.A_HEAT, 0);
        r.run(0.5f);
        r.shot(dir, "15a-live-heat");
        r.mustTap(Play.A_HEAT, 0);
        Sim s = p.sim;
        // the outbreak, close up
        float[] hot = hotspot(s, 1350, 585);
        look(r, hot[0], hot[1], 2.0f);
        r.mustTap(Play.A_SPEED, 1);
        r.run(1.5f);
        r.shot(dir, "16-live-closeup");
        r.game.colorBlind = true;
        r.shot(dir, "16a-live-colorblind");
        r.game.colorBlind = false;
        // the army squad: its card, with ammunition
        int army = -1;
        for (int q = 0; q < s.squads; q++) if (s.squadKind[q] == Sim.ARMY && s.squadAlive[q] > 0) army = q;
        float[] c = new float[2];
        if (army >= 0 && s.squadCenter(army, c) != null) {
            look(r, c[0], c[1], 2.5f);
            r.tapWorld(c[0], c[1]);
            r.shot(dir, "17-squad-card");
            r.mustTap(Play.A_DONE, 0);
        }
        // the fair bus: the warning chip, then the bus downtown
        while (s.seconds() < 262 && s.outcome == Sim.RUNNING) s.step();
        p.view.fit();
        r.mustTap(Play.A_SPEED, 1);
        r.run(0.2f);
        r.shot(dir, "18-event-coming");
        while (s.seconds() < 312 && s.outcome == Sim.RUNNING) s.step();
        look(r, 1350, 1200, 1.6f);
        r.run(0.3f);
        r.shot(dir, "19-bus-arrived");
        // a live tool: reinforcements
        if (r.tap(Play.A_TOOL, Plan.POLICE)) {
            r.shot(dir, "20-live-tool");
            r.tapWorld(1300, 1150);
            r.shot(dir, "21-reinforcements");
        }
        // a checkpoint and its line (the alarm sends everyone to the exits)
        r.mustTap(Play.A_SPEED, 4);
        r.run(3);
        r.mustTap(Play.A_ALARM, 0);
        r.run(3);
        int cp = 0;
        for (int k = 0; k < s.checkpoints; k++) if (s.queued(k) > s.queued(cp)) cp = k;
        look(r, s.cpX[cp], s.cpY[cp] + 60, 1.8f);
        r.tapWorld(s.cpX[cp], s.cpY[cp]);
        r.shot(dir, "22-checkpoint-card");
        r.mustTap(Play.A_DONE, 0);
        // the safe zone, its guards and its bus
        r.run(4);
        look(r, s.zoneX[0], s.zoneY[0] - 60, 1.4f);
        r.tapWorld(s.zoneX[0], s.zoneY[0]);
        r.shot(dir, "23-zone-card");
        r.mustTap(Play.A_DONE, 0);
        r.mustTap(Play.A_MENU, 0);
        r.shot(dir, "24-pause");
        r.mustTap(Play.A_END, 0);
        r.mustTap(Play.A_CONFIRM_END, 0);
        r.shot(dir, "25-debrief");
        // Drawbridge: the bridge goes up
        r.mustTap(Game.A_TO_MISSIONS, 0);
        int bridge = missionIndex("drawbridge");
        r.game.action(Game.A_MISSION, bridge);
        r.settle();
        r.shot(dir, "26-brief-drawbridge");
        r.mustTap(Game.A_PLAN, bridge);
        r.settle();
        p = r.game.play;
        r.place(Plan.ARMY, 1250, 1060);
        r.place(Plan.ZONE, 700, 1300);
        r.mustTap(Play.A_START, 0);
        s = p.sim;
        while (s.seconds() < 366 && s.outcome == Sim.RUNNING) s.step();
        look(r, 1198, 1199, 1.5f);
        r.mustTap(Play.A_SPEED, 1);
        r.run(0.3f);
        r.shot(dir, "27-bridge-up");
        r.mustTap(Play.A_MENU, 0);
        r.mustTap(Play.A_SAVE_QUIT, 0);
        r.shot(dir, "28-menu-continue");
        r.mustTap(Game.A_QUICK, 0);
        r.shot(dir, "29-quick");
        r.game.back();
        r.settle();
        r.mustTap(Game.A_HELP, 0);
        r.shot(dir, "30-help");
        r.mustTap(Game.A_TAB, 1);
        r.shot(dir, "31-whats-new");
        r.mustTap(Game.A_TAB, 2);
        r.shot(dir, "32-credits");
        r.game.back();
        r.settle();
        r.mustTap(Game.A_SETTINGS, 0);
        r.shot(dir, "33-settings");
        r.mustTap(Game.A_LARGE, 0);
        r.game.back();
        r.settle();
        r.mustTap(Game.A_MISSIONS, -1);
        r.shot(dir, "34-missions-large-text");
        // the tour, on a first start
        DesktopPlatform tp = new DesktopPlatform(null);
        tp.setPref("tutorial", "");
        Driver t = new Driver(w, h, density, tp);
        t.settle();
        t.mustTap(Game.A_MISSIONS, -1);
        t.mustTap(Game.A_MISSION, 0);
        t.mustTap(Game.A_PLAN, 0);
        t.settle();
        t.shot(dir, "35-tutorial-welcome");
        t.mustTap(Tutorial.A_NEXT, 0);
        t.shot(dir, "36-tutorial-tools");
        t.mustTap(Play.A_TOOL, Plan.POLICE);
        t.shot(dir, "37-tutorial-place");
        Play tpl = t.game.play;
        float[] sp = t.spot(Plan.POLICE, tpl.pzX + 220, tpl.pzY);
        tpl.view.cx = sp[0];
        tpl.view.cy = sp[1];
        t.frame(1 / 60f);
        t.tapWorld(sp[0], sp[1]);
        t.mustTap(Play.A_START, 0);
        t.shot(dir, "38-tutorial-speed");
        System.out.println("screenshots in " + dir + "; unhandled taps: " + r.game.unhandled);
    }

    /** Where the zombies are thickest (or near (x, y) if there are none). */
    static float[] hotspot(Sim s, float x, float y) {
        float zx = x, zy = y;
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
        return new float[]{zx, zy};
    }
}
