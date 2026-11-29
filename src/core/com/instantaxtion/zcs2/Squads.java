package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.List;

/**
 * Squads: a team of police or soldiers with one order, one place to be, and (usually) one vehicle.
 * The squad decides where its members go and when to mount up, fall back or come home to restock;
 * each member then decides for itself how to get there and what to shoot (ArmedAI).
 */
public final class Squads {
    public static final int O_IDLE = 0, O_MOVE = 1, O_HOLD = 2, O_RESPOND = 3, O_CORDON = 4, O_RETURN = 5, O_PATROL = 6,
            O_GUARD = 7, O_DEMOLISH = 8;
    public static final String[] ORDER_NAMES = {"Standing by", "Moving", "Holding", "Responding", "On the cordon",
            "Returning to restock", "On patrol", "Guarding", "Demolition"};
    public static final int M_FOOT = 0, M_BOARD = 1, M_RIDE = 2;
    /** How a squad fights: as ever, holding its fire (unless the dead are on it), or closing in on the dead near it. */
    public static final int STANCE_NORMAL = 0, STANCE_HOLD = 1, STANCE_AGGRESSIVE = 2;
    public static final String[] STANCE_NAMES = {"Normal", "Hold fire", "Aggressive"};

    public static final class Squad {
        public int id, faction, n, vehicle = -1, home = -1, order, mode, incident = -1, task = -1;
        public int[] mem = new int[12];
        public float gx, gy, faceX, faceY, timer, boardT, fallT, replanT;
        public float[] path;
        public int pathI;
        public String name, label;
        public int kills, losses;
        public boolean alive = true, outside, player;
        public float hold = 40; // spread when holding
        public int template = -1; // the content squad it was made from
        public float idleT; // seconds idle at home (it stands down into the pool after a while)
        /** STANCE_*; and whether it stays in its vehicle when it gets there (the player's "mount up"). */
        public int stance;
        public boolean stayMounted;

        public int leader(Ents e) {
            for (int k = 0; k < n; k++) if (e.loc[mem[k]] == Ents.FREE) return mem[k];
            return n > 0 ? mem[0] : -1;
        }
    }

    private final World w;
    public final List<Squad> list = new ArrayList<Squad>();
    private final float[] tmp = new float[4];

    Squads(World w) {
        this.w = w;
    }

    public Squad get(int id) {
        return list.get(id);
    }

    public Squad create(int faction, int home, String label) {
        Squad s = new Squad();
        int reuse = w.forces != null ? w.forces.reuseSquadSlot() : -1;
        s.id = reuse >= 0 ? reuse : list.size();
        s.faction = faction;
        s.home = home;
        s.label = label;
        s.name = Names.callsign(faction, s.id);
        if (home >= 0) {
            Region.Facility f = w.r.facilities.get(home);
            s.gx = f.x;
            s.gy = f.y;
        }
        if (reuse >= 0) list.set(reuse, s);
        else list.add(s);
        return s;
    }

    public void add(Squad s, int ent) {
        if (s.n == s.mem.length) s.mem = java.util.Arrays.copyOf(s.mem, s.n * 2);
        s.mem[s.n++] = ent;
        w.e.squad[ent] = s.id;
    }

    void removeMember(int sid, int ent) {
        Squad s = list.get(sid);
        for (int k = 0; k < s.n; k++)
            if (s.mem[k] == ent) {
                s.mem[k] = s.mem[--s.n];
                break;
            }
        w.e.squad[ent] = -1;
        if (s.n == 0) disband(s);
    }

    private void disband(Squad s) {
        s.alive = false;
        if (w.forces != null) w.forces.squadDied(s);
        if (s.vehicle >= 0) {
            w.veh.release(s.vehicle);
            s.vehicle = -1;
        }
        w.disp.squadGone(s);
    }

    // ------------------------------------------------------------------ orders

    /** Gives a squad an order to be somewhere. */
    public void order(Squad s, int order, float x, float y) {
        if (!s.alive) return;
        s.order = order;
        s.gx = x;
        s.gy = y;
        s.path = null;
        s.pathI = 0;
        s.timer = 0;
        s.fallT = 0;
        Ents e = w.e;
        int lead = s.leader(e);
        if (lead < 0) return;
        float lx = e.loc[lead] == Ents.ABOARD && s.vehicle >= 0 ? w.veh.x[s.vehicle] : e.x[lead];
        float ly = e.loc[lead] == Ents.ABOARD && s.vehicle >= 0 ? w.veh.y[s.vehicle] : e.y[lead];
        float d = dist(lx, ly, x, y);
        boolean canRide = s.vehicle >= 0 && w.veh.usable(s.vehicle);
        // not with the dead between us and the vehicle: fight first (unless already aboard)
        if (canRide && aboardCount(s) == 0 && e.loc[lead] == Ents.FREE && deadNear(s, 90)) canRide = false;
        if (canRide && aboardCount(s) == 0 && parkedAway(s, lx, ly)) canRide = false;
        if (canRide && (d > 450 || aboardCount(s) > 0)) {
            if (aboardCount(s) == s.n) startRide(s);
            else {
                s.mode = M_BOARD;
                s.boardT = 0;
            }
        } else {
            if (aboardCount(s) > 0) dismount(s);
            s.mode = M_FOOT;
        }
    }

    /** The player's "mount up": everyone into the squad's vehicle, and they stay in it. False if it has none. */
    public boolean mount(Squad s) {
        if (!s.alive || s.vehicle < 0 || !w.veh.usable(s.vehicle)) return false;
        s.stayMounted = true;
        float vx = w.veh.x[s.vehicle], vy = w.veh.y[s.vehicle];
        s.gx = vx;
        s.gy = vy;
        s.path = null;
        if (aboardCount(s) == s.n) return true;
        s.mode = M_BOARD;
        s.boardT = 0;
        return true;
    }

    /** The player's "dismount": everyone out where the vehicle is, holding there. */
    public void dismountAll(Squad s) {
        if (!s.alive) return;
        s.stayMounted = false;
        if (aboardCount(s) == 0 && s.mode == M_FOOT) return;
        float[] p = where(s);
        dismount(s);
        s.mode = M_FOOT;
        s.path = null;
        s.order = O_HOLD;
        s.gx = p[0];
        s.gy = p[1];
    }

    private int aboardCount(Squad s) {
        int a = 0;
        for (int k = 0; k < s.n; k++) if (w.e.loc[s.mem[k]] == Ents.ABOARD) a++;
        return a;
    }

    private void startRide(Squad s) {
        // stop short of the dead: dismount where it's still quiet
        float tx = s.gx, ty = s.gy;
        if (w.veh.driveTo(s.vehicle, tx, ty, s.order == O_RETURN || s.order == O_IDLE ? 0 : 200)) s.mode = M_RIDE;
        else {
            dismount(s);
            s.mode = M_FOOT;
        }
    }

    private void dismount(Squad s) {
        if (s.vehicle >= 0) {
            w.veh.alightAll(s.vehicle);
            w.veh.halt(s.vehicle);
        }
    }

    private static float dist(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    // ------------------------------------------------------------------ every step

    void update() {
        Ents e = w.e;
        for (int q = 0; q < list.size(); q++) {
            Squad s = list.get(q);
            if (!s.alive) continue;
            // members who are gone: bodies, or turned
            for (int k = 0; k < s.n; ) {
                int m = s.mem[k];
                if ((e.loc[m] != Ents.FREE && e.loc[m] != Ents.ABOARD) || e.squad[m] != s.id || !e.armed(m)) {
                    s.mem[k] = s.mem[--s.n];
                    if (e.squad[m] == s.id) e.squad[m] = -1;
                } else k++;
            }
            if (s.n == 0) {
                disband(s);
                continue;
            }
            switch (s.mode) {
                case M_BOARD: boarding(s); break;
                case M_RIDE: riding(s); break;
                default: onFoot(s);
            }
        }
    }

    private void boarding(Squad s) {
        Ents e = w.e;
        int v = s.vehicle;
        if (v < 0 || !w.veh.usable(v)) {
            s.mode = M_FOOT;
            return;
        }
        s.boardT += World.DT;
        float vx = w.veh.x[v], vy = w.veh.y[v];
        // the dead come at us while we're getting in: those still out fight on foot
        if (((int) (s.boardT * 20) % 10) == 0 && deadNear(s, 70)) {
            if (aboardCount(s) > 0) startRide(s);
            else {
                s.mode = M_FOOT;
                s.path = null;
            }
            return;
        }
        boolean all = true;
        for (int k = 0; k < s.n; k++) {
            int m = s.mem[k];
            if (e.loc[m] != Ents.FREE) continue;
            all = false;
            e.gx[m] = vx;
            e.gy[m] = vy;
            e.state[m] = 1;
            if (dist(e.x[m], e.y[m], vx, vy) < 22) w.veh.board(v, m);
        }
        if (all || s.boardT > 20) {
            if (aboardCount(s) == 0) {
                // nobody made it to the vehicle: walk, and don't send it off empty
                s.mode = M_FOOT;
                s.path = null;
                if (w.veh.state[v] == Vehicles.V_PARKED && nearHome(w.veh.x[v], w.veh.y[v], s, 300)) w.veh.toPool(v);
                return;
            }
            // anyone who didn't make it walks
            startRide(s);
        }
    }

    /** Any of the dead within rad of a member on foot. */
    private boolean deadNear(Squad s, float rad) {
        Ents e = w.e;
        for (int k = 0; k < s.n; k++) {
            int m = s.mem[k];
            if (e.loc[m] == Ents.FREE && w.sp.nearestZombie(e, e.x[m], e.y[m], rad) >= 0) return true;
        }
        return false;
    }

    private boolean nearHome(float x, float y, Squad s, float rad) {
        if (s.home < 0) return false;
        Region.Facility f = w.r.facilities.get(s.home);
        return dist(x, y, f.x, f.y) < rad;
    }

    private void riding(Squad s) {
        Ents e = w.e;
        int v = s.vehicle;
        if (v < 0) {
            s.mode = M_FOOT;
            return;
        }
        // walkers left behind head for the goal on foot
        for (int k = 0; k < s.n; k++) {
            int m = s.mem[k];
            if (e.loc[m] == Ents.FREE) {
                e.gx[m] = s.gx;
                e.gy[m] = s.gy;
                e.state[m] = 1;
            }
        }
        if (!w.veh.usable(v) || w.veh.mobbed(v)) {
            // stopped by the dead or wrecked: everyone out and fight
            dismount(s);
            s.mode = M_FOOT;
            s.path = null;
            if (s.order == O_RETURN || s.order == O_IDLE) s.order = O_HOLD;
            s.gx = w.veh.x[v];
            s.gy = w.veh.y[v];
            return;
        }
        if (aboardCount(s) == 0) {
            // everyone's out (dragged out, or got off): the vehicle stops and the squad walks
            w.veh.halt(v);
            s.mode = M_FOOT;
            s.path = null;
            return;
        }
        if (w.veh.arrived(v)) {
            if (s.stayMounted) return;
            if (s.order == O_PATROL) {
                w.veh.patrolOn(v);
                return;
            }
            if (s.order == O_RETURN || s.order == O_IDLE) {
                // home: park, get out, restock
                dismount(s);
                s.mode = M_FOOT;
                s.path = null;
                return;
            }
            dismount(s);
            s.mode = M_FOOT;
            s.path = null;
            // (a national map: an army truck that has dropped its squad goes back to the formation's vehicle park,
            // not left in the street at whatever angle it stopped)
            if (w.rule("armyPark", 0) > 0 && w.veh.parkTruck(v) && s.home >= 0 && !nearHome(w.veh.x[v], w.veh.y[v], s, 300)) w.veh.goHome(v);
        }
    }

    /** The squad's truck waiting in the vehicle park away from it (a national map): it walks rather than fetch it. */
    private boolean parkedAway(Squad s, float lx, float ly) {
        int v = s.vehicle;
        if (w.rule("armyPark", 0) <= 0 || v < 0 || w.veh.crewN[v] > 0 || !w.veh.parkTruck(v)) return false;
        return dist(w.veh.x[v], w.veh.y[v], lx, ly) > 250 || w.veh.state[v] == Vehicles.V_DRIVE || w.veh.state[v] == Vehicles.V_PARKING;
    }

    private void onFoot(Squad s) {
        Ents e = w.e;
        int lead = s.leader(e);
        if (lead < 0 || e.loc[lead] != Ents.FREE) return;
        float lx = e.x[lead], ly = e.y[lead];
        float d = dist(lx, ly, s.gx, s.gy);
        boolean there = d < 50;
        if (!there) {
            // a path for the leader; everyone follows its waypoints
            s.replanT -= World.DT;
            if (s.path == null || s.replanT <= 0) {
                s.path = w.nav.find(lx, ly, s.gx, s.gy, 6000);
                s.pathI = 0;
                // (squads sent together don't all plan again in the same step)
                s.replanT = 5 + (s.id % 8) * 0.25f;
            }
            float wx = s.gx, wy = s.gy;
            if (s.path != null && s.pathI * 2 < s.path.length) {
                wx = s.path[s.pathI * 2];
                wy = s.path[s.pathI * 2 + 1];
                if (dist(lx, ly, wx, wy) < 24 && s.pathI * 2 + 2 < s.path.length) s.pathI++;
            }
            for (int k = 0; k < s.n; k++) {
                int m = s.mem[k];
                if (e.loc[m] != Ents.FREE) continue;
                if (m == lead) {
                    e.gx[m] = wx;
                    e.gy[m] = wy;
                } else {
                    // follow in a loose file
                    // (a national map: a body's width and more apart, not elbow to elbow)
                    float fs = w.rule("holdSpacing", 0) > 0 ? 1.5f : 1;
                    float ox = (k % 3 - 1) * 10 * fs, oy = (k / 3) * 9 * fs;
                    float fx = wx + ox, fy = wy + oy;
                    if (dist(e.x[m], e.y[m], lx, ly) > 90) {
                        // (catching up: to its own place by the leader, not all to the leader's one spot)
                        boolean own = fs > 1 && w.r.walkablePx(lx + ox, ly + oy);
                        fx = own ? lx + ox : lx;
                        fy = own ? ly + oy : ly;
                    }
                    if (!w.r.walkablePx(fx, fy)) {
                        fx = wx;
                        fy = wy;
                    }
                    e.gx[m] = fx;
                    e.gy[m] = fy;
                }
                e.state[m] = (byte) (s.order == O_RETURN || s.order == O_IDLE ? 0 : 1);
            }
            return;
        }
        // there: spread out to hold the place, facing the trouble
        if (s.order == O_MOVE) s.order = O_HOLD;
        if (s.order == O_RETURN || (s.order == O_IDLE && s.timer == 0)) arrivedHome(s);
        float fx = s.faceX, fy = s.faceY;
        if (fx == 0 && fy == 0) {
            fx = 0;
            fy = -1;
        }
        float px = -fy, py = fx;
        int slots = s.n;
        boolean spaced = w.rule("holdSpacing", 0) > 0;
        if (spaced) sharers(s);
        for (int k = 0; k < s.n; k++) {
            int m = s.mem[k];
            if (e.loc[m] != Ents.FREE) continue;
            if (spaced) {
                spacedSpot(s, k, fx, fy, px, py);
                e.gx[m] = spot[0];
                e.gy[m] = spot[1];
                e.state[m] = 0;
                continue;
            }
            float off = (k - (slots - 1) / 2f) * Math.max(8f, s.hold * 2 / Math.max(1, slots));
            float sx = s.gx + px * off - fx * ((k & 1) * 8), sy = s.gy + py * off - fy * ((k & 1) * 8);
            if (s.order == O_IDLE) {
                float ang = k * 2.4f;
                sx = s.gx + (float) Math.cos(ang) * (14 + k * 2);
                sy = s.gy + (float) Math.sin(ang) * (14 + k * 2);
            }
            if (!w.r.walkablePx(sx, sy)) {
                sx = s.gx;
                sy = s.gy;
            }
            e.gx[m] = sx;
            e.gy[m] = sy;
            e.state[m] = 0;
        }
    }

    private final float[] spot = new float[2];
    /** How many squads sent to the same spot come before this one (this step's squad), for spacedSpot. */
    private int shareRank;

    private void sharers(Squad s) {
        shareRank = 0;
        for (int q = 0; q < list.size(); q++) {
            Squad o = list.get(q);
            if (o == s || !o.alive || o.id > s.id || o.mode != M_FOOT) continue;
            if (Math.abs(o.gx - s.gx) < 40 && Math.abs(o.gy - s.gy) < 40) shareRank++;
        }
    }

    /**
     * (A national map) where member k of a squad holding stands: a line across the way it faces, a body's width and
     * more apart (a perimeter round the spot when idle), and behind cover where there is some: a wall or a car-sized
     * obstacle just in front of it. A place that isn't open ground moves along the line or back, never onto the
     * squad's centre with the others.
     */
    private void spacedSpot(Squad s, int k, float fx, float fy, float px, float py) {
        int n = s.n;
        float gap = Math.max(w.rule("holdSpacing", 14), s.hold * 2 / Math.max(1, n));
        float sx, sy;
        // squads sent to the same spot: side by side along one line (or ring by ring at home), not on top of each other
        int r = shareRank;
        float side = r == 0 ? 0 : ((r + 1) / 2) * ((r & 1) == 1 ? 1 : -1);
        if (s.order == O_IDLE) {
            float ang = k * 6.2832f / Math.max(1, n), rad = Math.max(18, gap * n / 6.2832f);
            float cx = s.gx + side * (rad * 2 + gap), cy = s.gy + (r / 5) * (rad * 2 + gap);
            sx = cx + (float) Math.cos(ang) * rad;
            sy = cy + (float) Math.sin(ang) * rad;
            fx = (float) Math.cos(ang);
            fy = (float) Math.sin(ang);
        } else {
            // two ranks when the line would be longer than the hold's width allows, the second staggered
            int perRank = Math.max(4, (int) (s.hold * 2.5f / gap) + 1);
            int rank = k / perRank, kk = k % perRank, inRank = Math.min(perRank, n - rank * perRank);
            float off = (kk - (inRank - 1) / 2f) * gap + (rank & 1) * gap * 0.5f + side * (Math.min(n, perRank) + 1) * gap;
            sx = s.gx + px * off - fx * rank * gap;
            sy = s.gy + py * off - fy * rank * gap;
        }
        // cover: a step forward or back to put something solid between it and the threat
        float bx = sx, by = sy;
        boolean found = false;
        float[] tries = {0, -6, 6, -12, 12, -18};
        for (float t : tries) {
            float cx = sx + fx * t, cy = sy + fy * t;
            if (!w.r.walkablePx(cx, cy)) continue;
            if (!found) {
                bx = cx;
                by = cy;
                found = true;
            }
            if (!w.r.walkablePx(cx + fx * 10, cy + fy * 10)) {
                bx = cx;
                by = cy;
                break;
            }
        }
        if (!found) {
            // along the line either way, then back
            for (int a = 1; a <= 6 && !found; a++)
                for (int sgn = -1; sgn <= 1 && !found; sgn += 2) {
                    float cx = sx + px * a * 6 * sgn - fx * a * 3, cy = sy + py * a * 6 * sgn - fy * a * 3;
                    if (w.r.walkablePx(cx, cy)) {
                        bx = cx;
                        by = cy;
                        found = true;
                    }
                }
            if (!found) {
                bx = s.gx;
                by = s.gy;
            }
        }
        spot[0] = bx;
        spot[1] = by;
    }

    private void arrivedHome(Squad s) {
        Ents e = w.e;
        s.order = O_IDLE;
        s.timer = 1;
        s.idleT = 0;
        if (s.home < 0) return;
        // restock and patch up at the station / base
        restock(s, true);
        if (s.vehicle >= 0) {
            w.veh.refuel(s.vehicle, s.home);
            w.veh.cargo[s.vehicle] = Math.max(w.veh.cargo[s.vehicle], 2);
        }
    }

    /** Full magazines for everyone from the home's stock; returns the rounds drawn. */
    private int restock(Squad s, boolean heal) {
        Ents e = w.e;
        int total = 0;
        for (int k = 0; k < s.n; k++) {
            int m = s.mem[k];
            Content.Unit u = w.unitOf(m);
            if (heal) e.hp[m] = Math.max(e.hp[m], e.maxHp[m] * 0.8f);
            if (u.weapon == null) continue;
            int need = u.weapon.ammo - e.ammo[m];
            if (need <= 0) continue;
            int got = w.strat.drawAmmo(s.home, need);
            e.ammo[m] = (short) (e.ammo[m] + got);
            total += got;
        }
        return total;
    }

    // ------------------------------------------------------------------ once a second

    void secondly() {
        Ents e = w.e;
        for (int q = 0; q < list.size(); q++) {
            Squad s = list.get(q);
            if (!s.alive || s.player) continue;
            // going home to a formation that has moved on: head for where it is now
            if (s.order == O_RETURN && s.home >= 0 && s.mode != M_BOARD) {
                Region.Facility hf = w.r.facilities.get(s.home);
                if (dist(s.gx, s.gy, hf.x, hf.y) > 150) {
                    goHome(s);
                    continue;
                }
            }
            if (s.mode != M_FOOT) continue;
            int lead = s.leader(e);
            if (lead < 0 || e.loc[lead] != Ents.FREE) continue;
            // walking a long way home, clear of the dead now, with a vehicle: get in it
            if (s.order == O_RETURN && s.vehicle >= 0 && w.veh.usable(s.vehicle) && ((int) s.idleT) % 5 == 4 && !parkedAway(s, e.x[lead], e.y[lead])
                    && dist(e.x[lead], e.y[lead], s.gx, s.gy) > 450 && !deadNear(s, 120)) {
                goHome(s);
                continue;
            }
            // low on ammunition: go and get more (if a home has any)
            int ammo = 0, max = 0;
            for (int k = 0; k < s.n; k++) {
                int m = s.mem[k];
                Content.Unit u = w.unitOf(m);
                if (u.weapon == null) continue;
                ammo += e.ammo[m];
                max += u.weapon.ammo;
            }
            if (max > 0 && ammo < max * 0.18f && s.order != O_RETURN && s.order != O_IDLE && s.home >= 0) {
                // the spare ammunition in the squad's own vehicle first, if it's close
                int v = s.vehicle;
                if (v >= 0 && w.veh.usable(v) && w.veh.cargo[v] > 0 && !w.veh.mobbed(v) && !w.veh.flying(v)) {
                    float vd = dist(e.x[lead], e.y[lead], w.veh.x[v], w.veh.y[v]);
                    if (vd < 60) {
                        if (restock(s, false) > 0) {
                            w.veh.cargo[v]--;
                            w.news.radio(s.name + ": restocked from the vehicle", e.x[lead], e.y[lead], News.UNIT);
                            continue;
                        }
                    } else if (vd < 600 && w.strat.online(s.home) && w.r.facilities.get(s.home).ammo >= 1) {
                        s.gx = w.veh.x[v];
                        s.gy = w.veh.y[v];
                        s.path = null;
                        for (int k = 0; k < s.n; k++) e.state[s.mem[k]] = 1;
                        continue;
                    }
                }
                w.news.radio(s.name + ": low on ammo, returning to restock", e.x[lead], e.y[lead], News.UNIT);
                goHome(s);
                continue;
            }
            // under too much pressure: fall back together, away from the dead
            if (s.order == O_HOLD || s.order == O_RESPOND || s.order == O_CORDON || s.order == O_GUARD) {
                s.fallT -= 1;
                int press = 0;
                float cx = 0, cy = 0;
                int cn = 0;
                for (int k = 0; k < s.n; k++) {
                    int m = s.mem[k];
                    if (e.loc[m] != Ents.FREE) continue;
                    int near = w.sp.zombiesNear(e, e.x[m], e.y[m], 110, 24);
                    press += near;
                    if (near > 0 && w.sp.zombieCentroid(e, e.x[m], e.y[m], 120, tmp)) {
                        cx += tmp[0];
                        cy += tmp[1];
                        cn++;
                    }
                }
                Content.Unit lu = w.unitOf(lead);
                float limit = s.n * (3.5f + w.aai.squadNerve(s, lu.nerve) * 4);
                // contact on the way: stop and fight here rather than walk on into them
                if (s.fallT <= 0 && dist(e.x[lead], e.y[lead], s.gx, s.gy) > 60 && w.sp.zombiesNear(e, e.x[lead], e.y[lead], 150, 12) >= 12) {
                    s.gx = e.x[lead];
                    s.gy = e.y[lead];
                    s.path = null;
                    s.fallT = 3;
                }
                if (cn > 0) {
                    cx /= cn;
                    cy /= cn;
                    float dx = s.gx - cx, dy = s.gy - cy, dl = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
                    s.faceX = -dx / dl;
                    s.faceY = -dy / dl;
                    if (press > limit && s.fallT <= 0) {
                        float nx = s.gx + dx / dl * 110, ny = s.gy + dy / dl * 110;
                        if (w.r.walkablePx(nx, ny)) {
                            s.gx = nx;
                            s.gy = ny;
                            s.path = null;
                            s.fallT = 5;
                            for (int k = 0; k < s.n; k++) e.state[s.mem[k]] = 1;
                        }
                    }
                }
                // answering a call, in place, and nothing in reach: close in on the nearest of the dead,
                // stopping well short of the pack
                if ((s.order == O_RESPOND || (s.order == O_HOLD && s.incident >= 0)) && press == 0 && s.fallT <= 0
                        && dist(e.x[lead], e.y[lead], s.gx, s.gy) < 60) {
                    float reach = lu.weapon != null ? lu.weapon.range : 100;
                    if (w.sp.nearestZombie(e, e.x[lead], e.y[lead], reach * 0.8f) < 0) {
                        int z = w.sp.nearestZombie(e, e.x[lead], e.y[lead], 400);
                        if (z >= 0) {
                            int pack = w.sp.zombiesNear(e, e.x[z], e.y[z], 100, 60);
                            float stand = Math.min(reach * 0.7f, 50 + 4 * (float) Math.sqrt(pack));
                            float dx = e.x[lead] - e.x[z], dy = e.y[lead] - e.y[z], dl = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
                            if (dl > stand + 30) {
                                float nx = e.x[z] + dx / dl * stand, ny = e.y[z] + dy / dl * stand;
                                if (w.r.walkablePx(nx, ny)) {
                                    s.gx = nx;
                                    s.gy = ny;
                                    s.faceX = -dx / dl;
                                    s.faceY = -dy / dl;
                                    s.path = null;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    public void goHome(Squad s) {
        if (s.home < 0) {
            order(s, O_HOLD, s.gx, s.gy);
            return;
        }
        Region.Facility f = w.r.facilities.get(s.home);
        s.incident = -1;
        s.task = -1;
        order(s, O_RETURN, f.x, f.y);
    }

    /** The share of the squad's full ammunition it still has. */
    public float ammoShare(Squad s) {
        int ammo = 0, max = 0;
        for (int k = 0; k < s.n; k++) {
            Content.Unit u = w.unitOf(s.mem[k]);
            if (u.weapon == null) continue;
            ammo += w.e.ammo[s.mem[k]];
            max += u.weapon.ammo;
        }
        return max == 0 ? 1 : ammo / (float) max;
    }

    /** Free = idle at home, ready to send. */
    public boolean free(Squad s) {
        return s.alive && !s.player && (s.order == O_IDLE || s.order == O_PATROL) && s.n > 0;
    }

    /** Where the squad is now (its vehicle while riding). */
    public float[] where(Squad s) {
        Ents e = w.e;
        int lead = s.leader(e);
        if (lead < 0) return new float[]{s.gx, s.gy};
        if (e.loc[lead] == Ents.ABOARD && s.vehicle >= 0) return new float[]{w.veh.x[s.vehicle], w.veh.y[s.vehicle]};
        return new float[]{e.x[lead], e.y[lead]};
    }

    public int count(int faction) {
        int n = 0;
        for (Squad s : list) if (s.alive && s.faction == faction) n += s.n;
        return n;
    }
}
