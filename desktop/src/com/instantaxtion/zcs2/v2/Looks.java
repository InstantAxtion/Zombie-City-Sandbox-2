package com.instantaxtion.zcs2.v2;

import java.io.File;

/**
 * Close-ups of the map's own drawing (havens, walls, gates, people and zombies) at close, medium and far zoom, in
 * planning and in battle, on Mystic: for checking how they look.
 *   java -cp build/test com.instantaxtion.zcs2.v2.Looks dir
 */
public final class Looks {
    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "build/looks");
        int w = 1080, h = 2340;
        float density = 3f;
        Driver r = new Driver(w, h, density);
        r.settle();
        r.mustTap(Game.A_CAMPAIGNS, 0);
        r.mustTap(Game.A_STAGE, 1);
        r.mustTap(Game.A_PLAN, 1);
        r.settle();
        Play p = r.game.play;
        float c = p.town.sizeM() / 2;
        // a lasso half drawn: the preview
        r.look(c, c, 300);
        if (p.tab != 0) r.mustTap(Play.A_TAB, 0);
        if (p.tool != Play.T_HAVEN) r.mustTap(Play.A_TOOL, Play.T_HAVEN);
        MapView v = p.view;
        float[] wob = new float[64];
        int n = 0;
        for (int k = 0; k < 28; k++) {
            double a = k * 2 * Math.PI / 32;
            float rr = 110 + (float) Math.sin(k * 1.7) * 9;
            wob[n++] = c + (float) Math.cos(a) * rr;
            wob[n++] = c + (float) Math.sin(a) * rr * 0.8f;
        }
        r.game.touch(Game.DOWN, 0, v.sx(wob[0]), v.sy(wob[1]));
        for (int k = 2; k < n; k += 2) {
            for (int s = 1; s <= 4; s++) {
                float t = s / 4f;
                r.game.touch(Game.MOVE, 0, v.sx(wob[k - 2] + (wob[k] - wob[k - 2]) * t), v.sy(wob[k - 1] + (wob[k + 1] - wob[k - 1]) * t));
            }
        }
        r.shotNow(dir, "p1-drawing");
        r.game.touch(Game.MOVE, 0, v.sx(wob[0]), v.sy(wob[1] + 3));
        r.game.touch(Game.UP, 0, v.sx(wob[0]), v.sy(wob[1] + 3));
        r.settle();
        // gates on roads, a nested haven, a barrier
        Layout l = p.lay;
        int gates = 0;
        for (int q = 0; q < l.wN && gates < 3; q += 9) {
            if (l.wUnder[q] || !Tests.roadIn(l, l.wPlot[q])) continue;
            int pl = l.wPlot[q];
            r.tool(Play.T_GATE);
            r.tapWorld((pl % l.PW + 0.5f) * Rules.PLOT, (pl / l.PW + 0.5f) * Rules.PLOT);
            l = p.lay;
            gates++;
        }
        r.haven(c + 10, c, 40);
        r.tool(Play.T_BARRIER);
        r.dragWorld(new float[]{c + 160, c - 60, c + 160, c + 60});
        if (p.tool >= 0) p.tool = -1;
        p.clearSel();
        r.look(c, c, 180);
        r.shot(dir, "p2-haven-close");
        r.look(c, c, 420);
        r.shot(dir, "p3-haven-medium");
        r.look(c, c, 1200);
        r.shot(dir, "p4-far");
        // a battle on the same plan, until a wall is hurt or down
        r.mustTap(Play.A_READY, 0);
        if (p.readyWarn) r.mustTap(Play.A_READY_ANYWAY, 0);
        Sim s = p.sim;
        p.speed = 0;
        int hurt = -1, down = -1;
        for (int k = 0; k < 20000 && s.outcome == Sim.RUNNING; k++) {
            s.step();
            if (k % 50 != 0) continue;
            for (int q = 0; q < s.lay.wN; q++) {
                if (s.wallHp[q] <= 0 && down < 0) down = q;
                if (s.wallHp[q] > 0 && s.wallHp[q] < s.wallMax[q] * 0.6f && hurt < 0) {
                    hurt = q;
                    // a hurt wall, the moment one is found (it may fall soon after)
                    int pl = s.lay.wPlot[q];
                    r.look((pl % s.lay.PW + 0.5f) * Rules.PLOT, (pl / s.lay.PW + 0.5f) * Rules.PLOT, 140);
                    r.shot(dir, "b5a-wall-hurt-close");
                }
            }
            if (down >= 0 && k > 3000) break;
        }
        int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
        float fx = z >= 0 ? s.x[z] : c, fy = z >= 0 ? s.y[z] : c;
        r.look(c, c, 180);
        r.shot(dir, "b1-close");
        r.look(c, c, 420);
        r.shot(dir, "b2-medium");
        r.look(c, c, 1200);
        r.shot(dir, "b3-far");
        r.look(fx, fy, 200);
        r.shot(dir, "b4-zombies-close");
        int at = down >= 0 ? down : hurt;
        if (at >= 0) {
            int q = s.lay.wPlot[at];
            float wx = (q % s.lay.PW + 0.5f) * Rules.PLOT, wy = (q / s.lay.PW + 0.5f) * Rules.PLOT;
            r.look(wx, wy, 160);
            r.shot(dir, "b5-walls-close");
            r.look(wx, wy, 420);
            r.shot(dir, "b6-walls-medium");
        }
        r.game.colorBlind = true;
        r.look(fx, fy, 200);
        r.shot(dir, "b7-colorblind-close");
        System.out.println("looks in " + dir + " (hurt wall " + hurt + ", down " + down + ", outcome " + s.outcome + ")");
    }
}
