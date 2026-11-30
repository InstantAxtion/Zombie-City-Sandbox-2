package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * A player for the balance pass: it plans a mission and plays it through the same commands as the screen, at one of
 * four levels. It only uses what a player can see: the brief (patient zero, the events and when they come), the map,
 * the budget, and where the zombies and squads are.
 *
 *   NOTHING    places nothing and does nothing.
 *   BASIC      a couple of squads near the outbreak, and the alarm as soon as it can be sounded.
 *   GOOD       a sound plan, left to play itself: a ring of squads and roadblocks round the outbreak, checkpoints on
 *              the nearest exits, a squad waiting where trouble is announced, and the alarm.
 *   EXCELLENT  a fuller plan (more checkpoints, army squads, snipers on the roofs, a supply point, a safe zone if
 *              there's money) and active play: supply trucks for squads running low, squads sent after the zombies
 *              and to new outbreaks, and reinforcements with the money it gets.
 */
final class Bot {
    static final int NOTHING = 0, BASIC = 1, GOOD = 2, EXCELLENT = 3;
    static final String[] NAME = {"nothing", "basic", "good", "excellent"};
    /**
     * Experiments with the excellent player (bits): 1 fences across the streets round patient zero, 2 hold the alarm while
     * the outbreak is small, 8 the fences closer in. The default (none) played best in the balance pass: quarantine fences
     * trap the people near patient zero in with the first zombies, and the alarm with checkpoints beats holding it.
     */
    static int variant = 0; // (4: a safe zone too)

    final int level;
    final Scenario sc;
    final Town t;
    final float pzX, pzY;
    private final float[] pz;

    Bot(int level, Scenario sc, Town t) {
        this.level = level;
        this.sc = sc;
        this.t = t;
        float[] p = sc.pzX >= 0 ? new float[]{sc.pzX, sc.pzY} : Sim.defaultPatientZero(t, sc.seed);
        pzX = p[0];
        pzY = p[1];
        pz = p;
    }

    // ------------------------------------------------------------------ planning

    /** A valid spot for kind near (x, y), searching outward, or null. */
    float[] spot(Plan p, int kind, float x, float y, int reach) {
        for (int r = 0; r < reach; r += 6)
            for (int a = 0; a < 16; a++) {
                float px = x + r * (float) Math.cos(a * Math.PI / 8), py = y + r * (float) Math.sin(a * Math.PI / 8);
                float[] s = Plan.snap(t, kind, px, py);
                if (Plan.invalid(t, kind, s[0], s[1], p.items, null, 0, pz[0], pz[1]) == null) return s;
            }
        return null;
    }

    private boolean add(Plan p, int kind, float x, float y, int reach) {
        if (!sc.allowed[kind] || p.spent() + Plan.COST[kind] > sc.budget) return false;
        float[] s = spot(p, kind, x, y, reach);
        if (s == null) return false;
        p.items.add(new Plan.Item(kind, s[0], s[1]));
        return true;
    }

    private int left(Plan p) {
        return sc.budget - p.spent();
    }

    /** The exits, nearest patient zero first. */
    private List<Town.Exit> exitsByDistance() {
        List<Town.Exit> l = new ArrayList<Town.Exit>(t.exits);
        Collections.sort(l, new Comparator<Town.Exit>() {
            public int compare(Town.Exit a, Town.Exit b) {
                return Float.compare(Plan.d2(a.x, a.y, pzX, pzY), Plan.d2(b.x, b.y, pzX, pzY));
            }
        });
        return l;
    }

    /** A fence across the street at (x, y), from wall to wall (or null if it isn't a street, or it's too wide). */
    float[] fenceAcross(float x, float y) {
        int c = t.cellAt(x, y);
        if (t.cell[c] != Town.ROAD) return null;
        int cx = c % t.W, cy = c / t.W;
        // the street runs the long way; the fence goes the short way
        int[] run = new int[4];
        int[][] dir = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int d = 0; d < 4; d++) {
            int k = 0;
            while (k < 20) {
                int nx = cx + dir[d][0] * (k + 1), ny = cy + dir[d][1] * (k + 1);
                if (nx < 0 || ny < 0 || nx >= t.W || ny >= t.H || t.cell[ny * t.W + nx] != Town.ROAD) break;
                k++;
            }
            run[d] = k;
        }
        boolean across = run[0] + run[1] < run[2] + run[3]; // narrow east-west: the street runs north-south
        int a = across ? 0 : 2;
        // out to the first solid cell on each side (buildings or water), a cell past the road's edge
        float[] end = new float[4];
        for (int side = 0; side < 2; side++) {
            int d = a + side, k = run[d] + 1;
            while (k < 16) {
                int nx = cx + dir[d][0] * k, ny = cy + dir[d][1] * k;
                if (nx < 0 || ny < 0 || nx >= t.W || ny >= t.H || t.solid(ny * t.W + nx)) break;
                k++;
            }
            end[side * 2] = (cx + 0.5f + dir[d][0] * k) * Town.CELL;
            end[side * 2 + 1] = (cy + 0.5f + dir[d][1] * k) * Town.CELL;
        }
        float len = (float) Math.sqrt(Plan.d2(end[0], end[1], end[2], end[3]));
        if (len > Plan.FENCE_MAX || len < 4) return null;
        return end;
    }

    Plan plan() {
        Plan p = new Plan();
        if (level == NOTHING) return p;
        boolean army = sc.allowed[Plan.ARMY];
        if (level == BASIC) {
            // two squads close to the outbreak (at the 150 m line)
            int squads = 0;
            for (int a = 0; a < 8 && squads < 2; a += 3) {
                int kind = army && sc.budget >= 4000 && squads == 0 ? Plan.ARMY : Plan.POLICE;
                double ang = a * Math.PI / 4;
                if (add(p, kind, pzX + 170 * (float) Math.cos(ang), pzY + 170 * (float) Math.sin(ang), 200)) squads++;
            }
            return p;
        }
        if (level == GOOD) {
            // a squad waiting where the brief says trouble will come
            for (Scenario.Event e : sc.events)
                if (e.type == Scenario.Event.BUS || e.type == Scenario.Event.OUTBREAK) add(p, Plan.POLICE, e.x + 50, e.y + 30, 200);
            // checkpoints on the three exits nearest the outbreak
            int cps = 3;
            for (Town.Exit e : exitsByDistance()) {
                if (cps == 0 || left(p) < sc.budget * 0.6f) break;
                if (add(p, Plan.CHECKPOINT, e.x, e.y, 30)) cps--;
            }
            ring(p, 600, false);
            roadblocks(p, 0);
            return p;
        }
        // excellent: checkpoints on the exits the outbreak will reach (a third of the money at most), then as many
        // squads as it can field (army where it can), snipers on the roofs, a couple more checkpoints, help waiting
        // where the brief warns of trouble, a supply point, a safe zone if there's money left, roadblocks, and a
        // reserve for supply trucks
        checkpoints(p, 4, sc.budget * 65 / 100);
        ring(p, Math.max(1000, sc.budget / 5), true);
        if (sc.allowed[Plan.SNIPER])
            for (int a = 0; a < 2 && left(p) >= Plan.COST[Plan.SNIPER] + 600; a++) {
                double ang = a * Math.PI + 0.7;
                add(p, Plan.SNIPER, pzX + 160 * (float) Math.cos(ang), pzY + 160 * (float) Math.sin(ang), 120);
            }
        if (sc.allowed[Plan.FENCE] && (variant & 1) != 0) fences(p, (variant & 8) != 0 ? 62 : 75, (variant & 8) != 0 ? 90 : 110);
        checkpoints(p, 2, 900);
        for (Scenario.Event e : sc.events)
            if ((e.type == Scenario.Event.BUS || e.type == Scenario.Event.OUTBREAK) && left(p) >= Plan.COST[Plan.POLICE] + 600)
                add(p, left(p) >= Plan.COST[Plan.ARMY] + 600 && sc.allowed[Plan.ARMY] ? Plan.ARMY : Plan.POLICE, e.x + 50, e.y + 30, 200);
        if (sc.allowed[Plan.DEPOT] && left(p) >= Plan.COST[Plan.DEPOT] + 600) add(p, Plan.DEPOT, pzX + 200, pzY, 200);
        if (sc.allowed[Plan.ZONE] && left(p) >= Plan.COST[Plan.ZONE] + 1200) zone(p);
        roadblocks(p, 600);
        return p;
    }

    /** Squads just outside the 150 m line round patient zero, until only 'keep' is left. */
    private void ring(Plan p, int keep, boolean mixArmy) {
        boolean army = sc.allowed[Plan.ARMY];
        int squads = 0;
        for (int a = 0; a < 8; a++) {
            double ang = a * Math.PI / 4 + 0.39;
            boolean useArmy = army && left(p) >= Plan.COST[Plan.ARMY] + keep && (mixArmy ? squads % 2 == 0 : squads == 0);
            int kind = useArmy ? Plan.ARMY : Plan.POLICE;
            if (left(p) < Plan.COST[kind] + keep) break;
            if (add(p, kind, pzX + 175 * (float) Math.cos(ang), pzY + 175 * (float) Math.sin(ang), 200)) squads++;
        }
    }

    private void roadblocks(Plan p, int keep) {
        for (int a = 0; a < 12 && left(p) >= Plan.COST[Plan.ROADBLOCK] + keep; a++) {
            double ang = a * 0.53;
            add(p, Plan.ROADBLOCK, pzX + 125 * (float) Math.cos(ang), pzY + 125 * (float) Math.sin(ang), 60);
        }
    }

    /** Fences across the streets round patient zero, about 90 m out. */
    private void checkpoints(Plan p, int count, int keep) {
        // the exits nearest the outbreak and anything the brief warns of
        List<Town.Exit> near = exitsByDistance();
        float first = (float) Math.sqrt(Plan.d2(near.get(0).x, near.get(0).y, pzX, pzY));
        for (Town.Exit e : near) {
            if (count == 0 || left(p) < Plan.COST[Plan.CHECKPOINT] + keep) break;
            if (Math.sqrt(Plan.d2(e.x, e.y, pzX, pzY)) > first * 1.8f + 200) break;
            if (add(p, Plan.CHECKPOINT, e.x, e.y, 30)) count--;
        }
    }

    private void fences(Plan p, int r0, int r1) {
        for (int a = 0; a < 24; a++) {
            double ang = a * Math.PI / 12;
            for (int r = r0; r <= r1; r += 5) {
                float x = pzX + r * (float) Math.cos(ang), y = pzY + r * (float) Math.sin(ang);
                float[] f = fenceAcross(x, y);
                if (f == null) continue;
                boolean dup = false;
                for (Plan.Item it : p.items)
                    if (it.kind == Plan.FENCE && Plan.d2((it.x + it.x2) / 2, (it.y + it.y2) / 2, (f[0] + f[2]) / 2, (f[1] + f[3]) / 2) < 30 * 30) dup = true;
                if (dup || Plan.invalidFence(t, f[0], f[1], f[2], f[3], pzX, pzY) != null) continue;
                if (Plan.fenceCost(f[0], f[1], f[2], f[3]) > left(p) - 1500) return;
                p.items.add(new Plan.Item(Plan.FENCE, f[0], f[1], f[2], f[3]));
                break;
            }
        }
    }

    /** A safe zone well away from the outbreak, where people live. */
    private void zone(Plan p) {
        float bx = pzX, by = pzY, bd = 0;
        for (int k = 0; k < t.homeCell.length; k += 37) {
            int c = t.homeCell[k];
            float x = (c % t.W + 0.5f) * Town.CELL, y = (c / t.W + 0.5f) * Town.CELL;
            float d = Plan.d2(x, y, pzX, pzY);
            if (d > 450 * 450 && d < 900 * 900 && (bd == 0 || Math.abs(d - 650 * 650) < Math.abs(bd - 650 * 650))) {
                bd = d;
                bx = x;
                by = y;
            }
        }
        if (bd > 0) add(p, Plan.ZONE, bx, by, 200);
    }

    // ------------------------------------------------------------------ playing

    private final float[] c2 = new float[2];
    private int[] zoneHits = new int[0];

    /** Called before each step: the bot's orders for it. */
    void act(Sim s) {
        if (level == NOTHING) return;
        // the alarm as soon as it can be sounded; the best player holds it while the outbreak is small
        boolean sound = level != EXCELLENT || (variant & 2) == 0 || s.zombies + s.infectedHumans >= 15 || s.seconds() >= 480;
        if (!s.alarm && s.seconds() >= Sim.ALARM_READY && sound) s.command(Sim.C_ALARM, 0, 0, 0);
        if (level != EXCELLENT || s.tick % 32 != 0) return; // a good plan is left to play itself
        // supply trucks for squads running low
        for (int q = 0; q < s.squads; q++) {
            if (s.squadAlive[q] == 0 || s.squadRole[q] == Sim.ROLE_GUARD) continue;
            if (s.squadAmmo[q] * 10 < s.squadAmmoMax[q] * 3 && s.budget >= Sim.RESUPPLY_COST + (level == EXCELLENT ? 0 : 400)
                    && !truckFor(s, q)) s.command(Sim.C_RESUPPLY, q, 0, 0);
        }
        // new cases announced: the nearest squads go
        for (int k = 0; k < s.evNext; k++) {
            Scenario.Event e = sc.events.get(k);
            if (e.type != Scenario.Event.OUTBREAK && e.type != Scenario.Event.BUS) continue;
            if (s.tick <= e.at / Sim.DT || s.tick > e.at / Sim.DT + 32) continue; // just after it, once
            int sent = 0;
            for (int q : nearestSquads(s, e.x, e.y, level == EXCELLENT ? 3 : 1)) {
                s.command(Sim.C_MOVE, q, e.x + (sent % 2) * 30 - 15, e.y + (sent / 2) * 30 - 15);
                sent++;
            }
        }
        if (level != EXCELLENT) return;
        // hunt: idle squads with rounds go after the nearest zombies
        hunt(s);
        // money to spend: reinforcements to the worst of it
        if (s.tick % 160 == 0 && s.budget >= Plan.COST[Plan.ARMY] + 400 && s.zombies > 0 && sc.allowed[Plan.ARMY]) {
            float[] hot = hotspot(s);
            if (hot != null) {
                float[] at = openNear(s, hot[0], hot[1]);
                if (at != null) s.command(Sim.C_ARMY, 0, at[0], at[1]);
            }
        } else if (s.tick % 160 == 0 && s.budget >= Plan.COST[Plan.POLICE] + 300 && s.zombies > 0 && sc.allowed[Plan.POLICE]) {
            float[] hot = hotspot(s);
            if (hot != null) {
                float[] at = openNear(s, hot[0], hot[1]);
                if (at != null) s.command(Sim.C_POLICE, 0, at[0], at[1]);
            }
        }
    }

    private boolean truckFor(Sim s, int q) {
        for (int v = 0; v < Sim.MAX_VEH; v++) if (s.vType[v] == Sim.V_TRUCK && s.vTarget[v] == q) return true;
        return false;
    }

    private List<Integer> nearestSquads(Sim s, float x, float y, int count) {
        List<Integer> l = new ArrayList<Integer>();
        for (int q = 0; q < s.squads; q++)
            if (s.squadAlive[q] > 0 && s.squadRole[q] == Sim.ROLE_FIELD && s.squadKind[q] != Sim.SNIPER && !s.squadMoving[q]) l.add(q);
        final float fx = x, fy = y;
        final Sim fs = s;
        Collections.sort(l, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return Float.compare(Plan.d2(fs.squadX[a], fs.squadY[a], fx, fy), Plan.d2(fs.squadX[b], fs.squadY[b], fx, fy));
            }
        });
        return l.subList(0, Math.min(count, l.size()));
    }

    /** The middle of the biggest bunch of zombies (64 m cells), or null. */
    private float[] hotspot(Sim s) {
        int g = (int) Math.ceil(t.sizeM() / 64);
        if (zoneHits.length < g * g) zoneHits = new int[g * g];
        java.util.Arrays.fill(zoneHits, 0);
        int best = -1;
        for (int i = 0; i < s.n; i++) {
            if (s.kind[i] != Sim.ZOMBIE) continue;
            int c = Math.min(g - 1, (int) (s.y[i] / 64)) * g + Math.min(g - 1, (int) (s.x[i] / 64));
            zoneHits[c]++;
            if (best < 0 || zoneHits[c] > zoneHits[best]) best = c;
        }
        if (best < 0) return null;
        return new float[]{(best % g + 0.5f) * 64, (best / g + 0.5f) * 64};
    }

    private float[] openNear(Sim s, float x, float y) {
        for (int r = 0; r < 120; r += 8)
            for (int a = 0; a < 8; a++) {
                float px = x + r * (float) Math.cos(a * Math.PI / 4), py = y + r * (float) Math.sin(a * Math.PI / 4);
                if (px < 0 || py < 0 || px >= t.sizeM() || py >= t.sizeM()) continue;
                if (!s.blockedAt(px, py) && t.reach[t.cellAt(px, py)] != 0) return new float[]{px, py};
            }
        return null;
    }

    private void hunt(Sim s) {
        for (int q = 0; q < s.squads; q++) {
            if (s.squadAlive[q] == 0 || s.squadRole[q] != Sim.ROLE_FIELD || s.squadKind[q] == Sim.SNIPER || s.squadMoving[q]) continue;
            if (s.squadAmmo[q] * 10 < s.squadAmmoMax[q] * 2 || s.squadAlive[q] * 2 < s.squadSize[q]) continue;
            if (s.squadCenter(q, c2) == null) continue;
            // the nearest zombie within 350 m, not already in range
            int best = -1;
            float bd = s.mopUp ? Float.MAX_VALUE : 600 * 600;
            for (int i = 0; i < s.n; i++) {
                if (s.kind[i] != Sim.ZOMBIE) continue;
                float d = Plan.d2(s.x[i], s.y[i], c2[0], c2[1]);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            float range = Sim.RANGE[s.squadKind[q]];
            if (best < 0 || bd < range * range * 0.5f) continue;
            // stop short of it, in range
            float dx = s.x[best] - c2[0], dy = s.y[best] - c2[1], d = (float) Math.sqrt(bd);
            float[] at = openNear(s, c2[0] + dx / d * (d - range * 0.6f), c2[1] + dy / d * (d - range * 0.6f));
            if (at != null) s.command(Sim.C_MOVE, q, at[0], at[1]);
        }
    }

    // ------------------------------------------------------------------ a whole game

    /** Plans and plays a mission to the end; the finished game. */
    static Sim play(int level, Scenario sc, Town t) {
        Bot b = new Bot(level, sc, t);
        Plan p = b.plan();
        Sim s = new Sim(t, sc, p);
        while (s.outcome == Sim.RUNNING) {
            b.act(s);
            s.step();
        }
        return s;
    }
}
