package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.7: the big tools (a nuke, carpet bombing, gas, an EMP, a supply drop, a rescue helicopter, a decoy flare), the world
 * events (a prison break, a base overrun, a refugee convoy ambushed, a mutation wave, a stadium outbreak) and what the
 * new dead do (a bloater's burst, a screamer's shriek, a hidden crawler, riot plates, swimmers).
 *
 * Every tool and event is an Action (Actions.TOOL, Actions.EVENT), so it records and replays like any order. The module
 * joins the world only once one is used (enable), as Stakes and Base do: a game that never uses them, and its save, are
 * exactly as before. The dead's own behaviour needs no module: it comes with the content (Content.ZType's 1.7 flags).
 */
public final class Arsenal extends Module {
    /** The tools (Actions.TOOL's first int). */
    public static final int T_NUKE = 0, T_CARPET = 1, T_GAS = 2, T_EMP = 3, T_SUPPLY = 4, T_EXTRACT = 5, T_DECOY = 6, TOOLS = 7;
    public static final String[] TOOL_NAMES = {"Nuke", "Carpet bomb", "Gas", "EMP", "Supply drop", "Rescue helicopter", "Decoy flare"};
    /** One line on what each tool does, for the dropdown and the aim panel. */
    public static final String[] TOOL_HELP = {"Wipes out everything nearby. Fallout, fires and anger follow.",
            "A line of bombs across the spot.", "A cloud that kills the dead slowly, and hurts people.",
            "Stops every vehicle nearby for a while.", "Ammo and first aid for everyone near.",
            "Flies people out of the spot.", "A loud flare the dead walk to."};
    /** How often a role other than God may use each tool in a game (without stakes; with stakes they're paid for). */
    static final int[] LIMIT = {1, 2, 3, 2, 6, 4, 8};
    /** The radius each tool reaches (px), for the aim reticle too. */
    public static final float[] REACH = {520, 110, 160, 480, 120, 140, 0};

    /** The world events (Actions.EVENT's first int). */
    public static final int E_PRISON = 0, E_BASE = 1, E_CONVOY = 2, E_MUTATION = 3, E_STADIUM = 4, EVENTS = 5;
    public static final String[] EVENT_NAMES = {"Prison break", "Army base overrun", "Refugee convoy attacked", "Mutation wave", "Stadium outbreak"};

    // what lingers: gas, fallout, a flare, an EMP, a supply cache, bombs still falling, a helicopter on its way
    static final int Z_GAS = 0, Z_RAD = 1, Z_DECOY = 2, Z_EMP = 3, Z_SUPPLY = 4, Z_CARPET = 5, Z_EXTRACT = 6;

    static final class Zone {
        int kind;
        float x, y, r, t, a;
        int n;
        /** An EMP's dead vehicles: their slots, uids and where they died (they stay there till it wears off). */
        int[] vs = new int[0], vu = new int[0];
        float[] vx = new float[0], vy = new float[0];
    }

    final List<Zone> zones = new ArrayList<Zone>();
    /** A mutation wave came: the new dead join outbreaks from here on. */
    public boolean mutated;
    /** Uses of each tool so far (for the roles that have only so many). */
    final int[] used = new int[TOOLS];
    public boolean enabled;
    /** Why the last tool didn't go (for the interface), or null. */
    public String whyNot;
    /** Counts for the record and the tests. */
    public int extracted, gassed, bursts, screams;

    Arsenal(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "arsenal";
    }

    /** Uses left of a tool for this role (-1: as many as wanted). */
    public int left(int tool) {
        if (w.roles.role == Roles.GOD || w.stakes.on) return -1;
        return Math.max(0, LIMIT[tool] - used[tool]);
    }

    // ------------------------------------------------------------------ the tools

    /** Carries out a tool (Actions.TOOL): true if it went. */
    boolean tool(int t, float x, float y) {
        whyNot = null;
        if (t < 0 || t >= TOOLS) return false;
        if (left(t) == 0) {
            whyNot = "No " + TOOL_NAMES[t].toLowerCase() + " left";
            return false;
        }
        if (t == T_EXTRACT && w.c.vtype("rescue_heli") == null) return false;
        used[t]++;
        w.act.touchPx(x, y);
        switch (t) {
            case T_NUKE: nuke(x, y); break;
            case T_CARPET: zone(Z_CARPET, x, y, REACH[t], 0, 8).a = Rng.unit(w.seed, w.tick, 0xCA4) * 3.1416f; break;
            case T_GAS:
                zone(Z_GAS, x, y, REACH[t], 60, 0);
                w.fx.sound("gas", x, y);
                w.news.radio("Gas released", x, y, News.COMMAND);
                break;
            case T_EMP: emp(x, y); break;
            case T_SUPPLY:
                zone(Z_SUPPLY, x, y, REACH[t], 90, 0);
                w.fx.sound("whistle", x, y);
                w.news.radio("Supplies dropped", x, y, News.UNIT);
                break;
            case T_EXTRACT: extract(x, y); break;
            case T_DECOY:
                zone(Z_DECOY, x, y, 0, 60, 0);
                w.fx.sound("flare", x, y);
                break;
            default:
        }
        return true;
    }

    private Zone zone(int kind, float x, float y, float r, float t, int n) {
        Zone z = new Zone();
        z.kind = kind;
        z.x = x;
        z.y = y;
        z.r = r;
        z.t = t;
        z.n = n;
        zones.add(z);
        return z;
    }

    private void nuke(float x, float y) {
        float r = REACH[T_NUKE];
        w.fx.sound("nuke", x, y);
        w.combat.blast(x, y, r, 6000, -1, Ents.SOLDIER);
        // those indoors and the counted dead within reach: most are gone
        Sectors sec = w.sec;
        for (int s = 0; s < sec.n; s++) {
            float dx = sec.cx(s) - x, dy = sec.cy(s) - y;
            if (dx * dx + dy * dy > r * r) continue;
            int t = sec.touch(s);
            int people = (int) (sec.popIn[t] * 0.85f), dead = (int) (sec.zIn[t] * 0.9f);
            sec.popIn[t] -= people;
            sec.zIn[t] -= dead;
            w.stats.civDeaths += people;
            w.stats.killsBySide[2] += dead;
        }
        zone(Z_RAD, x, y, r * 1.3f, 900, 0);
        // the consequences: anger at home and abroad
        w.gov.trust = Math.max(5, w.gov.trust - 25);
        w.news.headline("A nuclear weapon was used on our own soil", x, y);
    }

    private void emp(float x, float y) {
        float r = REACH[T_EMP];
        w.fx.sound("emp", x, y);
        Vehicles v = w.veh;
        int n = 0;
        for (int k = 0; k < v.top; k++) {
            if (v.state[k] == Vehicles.V_NONE) continue;
            float dx = v.x[k] - x, dy = v.y[k] - y;
            if (dx * dx + dy * dy > r * r) continue;
            n++;
            v.spd[k] = 0;
            // aircraft come down hard
            if (v.type(k).flies && v.usable(k)) v.hp[k] = Math.max(0.01f, v.hp[k] * 0.4f);
        }
        Zone z = zone(Z_EMP, x, y, r, 45, 0);
        int m = 0;
        z.vs = new int[n];
        z.vu = new int[n];
        z.vx = new float[n];
        z.vy = new float[n];
        for (int k = 0; k < v.top && m < n; k++) {
            if (v.state[k] == Vehicles.V_NONE || v.type(k).flies) continue;
            float dx = v.x[k] - x, dy = v.y[k] - y;
            if (dx * dx + dy * dy > r * r) continue;
            z.vs[m] = k;
            z.vu[m] = v.uid[k];
            z.vx[m] = v.x[k];
            z.vy[m] = v.y[k];
            m++;
        }
        if (m < n) {
            z.vs = java.util.Arrays.copyOf(z.vs, m);
            z.vu = java.util.Arrays.copyOf(z.vu, m);
            z.vx = java.util.Arrays.copyOf(z.vx, m);
            z.vy = java.util.Arrays.copyOf(z.vy, m);
        }
        w.news.radio("EMP: " + n + (n == 1 ? " vehicle" : " vehicles") + " dead in the road", x, y, News.COMMAND);
    }

    private void extract(float x, float y) {
        Content.VType t = w.c.vtype("rescue_heli");
        int home = Tools.nearestFacility(w, x, y, Ents.COP);
        float hx = x - 900, hy = y - 900;
        if (home >= 0) {
            Region.Facility f = w.r.facilities.get(home);
            hx = f.x;
            hy = f.y;
        }
        hx = Math.max(4, Math.min(w.r.px() - 4, hx));
        hy = Math.max(4, Math.min(w.r.px() - 4, hy));
        int v = w.veh.add(t, hx, hy, 0, home);
        w.veh.timer[v] = 99;
        w.veh.driveTo(v, x, y, 0);
        Zone z = zone(Z_EXTRACT, x, y, REACH[T_EXTRACT], 120, w.veh.uid[v]);
        z.a = v;
        w.news.radio("Rescue helicopter on its way", x, y, News.UNIT);
    }

    // ------------------------------------------------------------------ every second: what lingers

    @Override
    public void update(float dt) {
        Ents e = w.e;
        for (int k = zones.size() - 1; k >= 0; k--) {
            Zone z = zones.get(k);
            switch (z.kind) {
                case Z_GAS: case Z_RAD: {
                    boolean gas = z.kind == Z_GAS;
                    float r2 = z.r * z.r;
                    for (int i = 0; i < e.top; i++) {
                        if (e.loc[i] != Ents.FREE) continue;
                        float dx = e.x[i] - z.x, dy = e.y[i] - z.y;
                        if (dx * dx + dy * dy > r2) continue;
                        if (e.kind[i] == Ents.ZOMBIE) {
                            if (!gas) continue; // fallout doesn't trouble the dead
                            e.hp[i] -= 9 * dt;
                            if (e.hp[i] <= 0) {
                                gassed++;
                                w.combat.killZombie(i, -1, Ents.SOLDIER, Combat.CAUSE_BLAST);
                            }
                        } else {
                            if (hazmat(i)) continue;
                            float hurt = (gas ? (e.kind[i] == Ents.CIV ? 5 : 2) : 3) * dt;
                            e.hp[i] -= hurt;
                            if (e.hp[i] <= 0) w.combat.kill(i, Combat.CAUSE_BLAST, -1);
                        }
                    }
                    break;
                }
                case Z_DECOY:
                    w.fx.noise(z.x, z.y, 70, 2);
                    break;
                case Z_SUPPLY: supply(z); break;
                case Z_CARPET:
                    if (z.n > 0) {
                        float off = (z.n - 4.5f) * 90;
                        float bx = z.x + (float) Math.cos(z.a) * off, by = z.y + (float) Math.sin(z.a) * off;
                        w.combat.blast(bx, by, z.r, 1400, -1, Ents.SOLDIER);
                        z.n--;
                    }
                    if (z.n <= 0) z.t = 0;
                    break;
                case Z_EXTRACT: lift(z); break;
                default:
            }
            if (z.kind != Z_CARPET) z.t -= dt;
            if (z.t <= 0) zones.remove(k);
        }
    }

    /** Every step: no ground vehicle moves inside a working EMP. */
    @Override
    public void step() {
        for (int k = 0; k < zones.size(); k++) {
            Zone z = zones.get(k);
            if (z.kind != Z_EMP) continue;
            Vehicles v = w.veh;
            for (int q = 0; q < v.top; q++) {
                if (v.state[q] == Vehicles.V_NONE || v.type(q).flies) continue;
                float dx = v.x[q] - z.x, dy = v.y[q] - z.y;
                if (dx * dx + dy * dy < z.r * z.r) v.spd[q] = 0;
            }
            // those it caught stay where they died
            for (int m = 0; m < z.vs.length; m++) {
                int q = z.vs[m];
                if (q >= v.top || v.state[q] == Vehicles.V_NONE || v.uid[q] != z.vu[m]) continue;
                v.x[q] = z.vx[m];
                v.y[q] = z.vy[m];
                v.spd[q] = 0;
            }
        }
    }

    /** The emp's still working here: no vehicle moves (called by the tests). */
    public boolean empAt(float x, float y) {
        for (Zone z : zones) {
            if (z.kind != Z_EMP) continue;
            float dx = x - z.x, dy = y - z.y;
            if (dx * dx + dy * dy < z.r * z.r) return true;
        }
        return false;
    }

    private void supply(Zone z) {
        Ents e = w.e;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] == Ents.ZOMBIE) continue;
            float dx = e.x[i] - z.x, dy = e.y[i] - z.y;
            if (dx * dx + dy * dy > z.r * z.r) continue;
            Content.Unit u = w.unitOf(i);
            if (u.weapon != null) e.ammo[i] = (short) Math.min(Short.MAX_VALUE, Math.max(e.ammo[i], u.weapon.ammo));
            e.hp[i] = Math.min(e.maxHp[i], e.hp[i] + 4);
        }
    }

    private void lift(Zone z) {
        Vehicles v = w.veh;
        int h = (int) z.a;
        boolean ok = h >= 0 && h < v.top && v.state[h] != Vehicles.V_NONE && v.uid[h] == z.n && v.usable(h);
        if (!ok) {
            z.t = 0;
            return;
        }
        float dx = v.x[h] - z.x, dy = v.y[h] - z.y;
        if (dx * dx + dy * dy > 60 * 60 && z.t > 1) return;
        // over the spot: those close enough are lifted out (the bitten too: nobody checks on a roof)
        Ents e = w.e;
        int seats = v.type(h).seats, n = 0;
        for (int i = 0; i < e.top && n < seats; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] != Ents.CIV || i == w.playerEnt) continue;
            float ex = e.x[i] - z.x, ey = e.y[i] - z.y;
            if (ex * ex + ey * ey > z.r * z.r) continue;
            w.retire(i);
            n++;
        }
        extracted += n;
        w.strat.evacuatedOut += n;
        w.news.radio("Rescue helicopter: " + n + (n == 1 ? " person" : " people") + " lifted out", z.x, z.y, News.UNIT);
        if (v.crewN[h] > 0) v.alightAll(h);
        v.state[h] = Vehicles.V_NONE;
        z.t = 0;
    }

    private boolean hazmat(int i) {
        return "hazmat".equals(w.unitOf(i).role);
    }

    // ------------------------------------------------------------------ the world events

    /** Sets off a world event near (x, y) (Actions.EVENT): true if it happened. */
    boolean event(int ev, float x, float y) {
        Region.Facility f;
        switch (ev) {
            case E_PRISON: {
                f = nearest(Region.F_PRISON, x, y);
                float[] p = site(f, x, y);
                paint(p, 30, "walker", 40);
                paint(p, 6, "riotgear", 30);
                Tools.placePeople(w, w.c.unit("survivor"), 12, p[0] + 30, p[1]);
                w.news.headline("Prison break" + at(f) + ": the cells are open", p[0], p[1]);
                return true;
            }
            case E_BASE: {
                f = nearest(Region.F_BASE, x, y);
                float[] p = site(f, x, y);
                paint(p, 50, "walker", 70);
                paint(p, 12, "armoured", 50);
                paint(p, 8, "riotgear", 50);
                Tools.placeSquad(w, "rifleman", 6, p[0] + 60, p[1] + 20);
                w.news.headline("Army base overrun" + at(f) + ": the last soldiers hold the gate", p[0], p[1]);
                return true;
            }
            case E_CONVOY: {
                int nd = w.r.roads.nearestNode(x, y, 2000);
                float[] p = nd >= 0 ? new float[]{w.r.roads.nx[nd], w.r.roads.ny[nd]} : Setup.landNear(w, x, y, 100, 0xC0);
                Tools.placeVehicle(w, "bus", p[0], p[1]);
                Tools.placePeople(w, w.c.unit("civilian"), 20, p[0], p[1]);
                paint(new float[]{p[0] + 90, p[1]}, 16, "sprinter", 40);
                paint(new float[]{p[0] - 90, p[1]}, 14, "walker", 40);
                w.news.headline("A refugee convoy is under attack on the road", p[0], p[1]);
                return true;
            }
            case E_MUTATION: {
                mutated = true;
                // a share of the dead nearby change, there and then
                Ents e = w.e;
                int changed = 0;
                for (int i = 0; i < e.top; i++) {
                    if (e.loc[i] != Ents.FREE || e.kind[i] != Ents.ZOMBIE) continue;
                    float dx = e.x[i] - x, dy = e.y[i] - y;
                    if (dx * dx + dy * dy > 700 * 700 || Rng.unit(w.seed, e.uid[i], 0x307) > 0.3f) continue;
                    Content.ZType t = newDead(Rng.unit(w.seed, e.uid[i], 0x308));
                    if (t == null) continue;
                    e.type[i] = (short) t.index;
                    e.maxHp[i] = e.hp[i] = t.hp;
                    if (t.helmet) e.flags[i] |= Ents.F_HELMET;
                    changed++;
                }
                w.news.headline("The dead are changing: " + changed + " mutated, new kinds appear", x, y);
                return true;
            }
            case E_STADIUM: {
                f = Setup.landmarkSite(w, "stadium");
                if (f == null) f = nearest(Region.F_PARK, x, y);
                float[] p = site(f, x, y);
                paint(p, 120, null, 90);
                paint(p, 6, "screamer", 60);
                Tools.placePeople(w, w.c.unit("civilian"), 120, p[0] + 100, p[1] + 40);
                w.news.headline("Outbreak in the stadium: thousands run for the exits", p[0], p[1]);
                return true;
            }
            default: return false;
        }
    }

    /** The new dead (the 1.7 kinds), one picked by u in [0, 1). */
    Content.ZType newDead(float u) {
        String[] ids = {"sprinter", "bloater", "screamer", "riotgear", "crawler", "swimmer"};
        return w.c.ztype(ids[Math.min(ids.length - 1, (int) (u * ids.length))]);
    }

    private void paint(float[] p, int n, String type, float r) {
        Content.ZType t = type == null ? null : w.c.ztype(type);
        Tools.paintZombies(w, p[0], p[1], n, r, t == null ? -1 : t.index);
    }

    private Region.Facility nearest(int kind, float x, float y) {
        Region.Facility best = null;
        float bd = Float.MAX_VALUE;
        for (Region.Facility f : w.r.facilities) {
            if (f.kind != kind) continue;
            float d = (f.x - x) * (f.x - x) + (f.y - y) * (f.y - y);
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    private float[] site(Region.Facility f, float x, float y) {
        float[] p = f != null ? Setup.landNear(w, f.x, f.y, 40, 0xA45) : Setup.landNear(w, x, y, 60, 0xA46);
        w.act.touchPx(p[0], p[1]);
        return p;
    }

    private static String at(Region.Facility f) {
        return f == null || f.name == null ? "" : " at " + f.name;
    }

    // ------------------------------------------------------------------ the new dead's ways (no module needed)

    /** A bloater dies: it bursts, and those close by are spattered (bitten, as good as). */
    static void burst(World w, int z) {
        Ents e = w.e;
        float x = e.x[z], y = e.y[z];
        w.fx.sound("burst", x, y);
        w.fx.blood(x, y, 6);
        w.fx.add(Effects.SMOKE, x, y, 30, 0, 3f);
        w.fx.noise(x, y, 24, 3);
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] == Ents.ZOMBIE) continue;
            float dx = e.x[i] - x, dy = e.y[i] - y;
            if (dx * dx + dy * dy > 40 * 40) continue;
            Content.Unit u = w.unitOf(i);
            if ("hazmat".equals(u.role)) continue;
            e.hp[i] -= 12;
            if ((e.flags[i] & Ents.F_INFECTED) == 0 && Rng.unit(w.seed, e.uid[i], w.tick ^ 0xB10A7) < 0.7f * Math.max(0.15f, u.infect)) {
                e.flags[i] |= Ents.F_INFECTED;
                e.infT[i] = 30 + 30 * Rng.unit(w.seed, e.uid[i], 0xB10B);
                w.stats.infectedTotal++;
            }
            if (e.hp[i] <= 0) w.combat.kill(i, Combat.CAUSE_BITE, -1);
        }
        if (w.arsenal.enabled) w.arsenal.bursts++;
    }

    /** A screamer shrieks: the dead far round hear it and come, and those near work themselves into a frenzy. */
    static void scream(World w, int z) {
        Ents e = w.e;
        float x = e.x[z], y = e.y[z];
        w.fx.sound("shriek", x, y);
        w.fx.noise(x, y, 64, 8);
        Undead u = w.undead;
        float until = (float) w.time + 3;
        for (int i = 0; i < e.top; i++) {
            if (i == z || e.loc[i] != Ents.FREE || e.kind[i] != Ents.ZOMBIE || !u.has(i)) continue;
            float dx = e.x[i] - x, dy = e.y[i] - y;
            if (dx * dx + dy * dy < 200 * 200 && u.frenzyUntil[i] < until) u.frenzyUntil[i] = until;
        }
        if (w.arsenal.enabled) w.arsenal.screams++;
    }

    /** A crawler lying still with nobody after: hard to make out from afar. */
    static boolean hidden(World w, int z) {
        Ents e = w.e;
        return w.ztypeOf(z).hides && e.target[z] < 0 && e.vx[z] * e.vx[z] + e.vy[z] * e.vy[z] < 4;
    }

    /** One of the dead may stand here: dry land, or shallow water for a swimmer. */
    static boolean wades(World w, int i, float x, float y) {
        return w.e.kind[i] == Ents.ZOMBIE && w.ztypeOf(i).wade && w.r.tileResidentPx(x, y) == Tile.WATER;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeBoolean(mutated);
        for (int k = 0; k < TOOLS; k++) o.writeInt(used[k]);
        o.writeInt(extracted);
        o.writeInt(gassed);
        o.writeInt(bursts);
        o.writeInt(screams);
        o.writeInt(zones.size());
        for (Zone z : zones) {
            o.writeByte(z.kind);
            o.writeFloat(z.x);
            o.writeFloat(z.y);
            o.writeFloat(z.r);
            o.writeFloat(z.t);
            o.writeFloat(z.a);
            o.writeInt(z.n);
            o.writeInt(z.vs.length);
            for (int m = 0; m < z.vs.length; m++) {
                o.writeInt(z.vs[m]);
                o.writeInt(z.vu[m]);
                o.writeFloat(z.vx[m]);
                o.writeFloat(z.vy[m]);
            }
        }
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        mutated = in.readBoolean();
        for (int k = 0; k < TOOLS; k++) used[k] = in.readInt();
        extracted = in.readInt();
        gassed = in.readInt();
        bursts = in.readInt();
        screams = in.readInt();
        zones.clear();
        int n = in.readInt();
        for (int k = 0; k < n; k++) {
            Zone z = new Zone();
            z.kind = in.readByte();
            z.x = in.readFloat();
            z.y = in.readFloat();
            z.r = in.readFloat();
            z.t = in.readFloat();
            z.a = in.readFloat();
            z.n = in.readInt();
            int m = in.readInt();
            z.vs = new int[m];
            z.vu = new int[m];
            z.vx = new float[m];
            z.vy = new float[m];
            for (int q = 0; q < m; q++) {
                z.vs[q] = in.readInt();
                z.vu[q] = in.readInt();
                z.vx[q] = in.readFloat();
                z.vy[q] = in.readFloat();
            }
            zones.add(z);
        }
    }

    @Override
    public String status() {
        for (Zone z : zones) if (z.kind == Z_RAD) return "Fallout: keep people out of the blast zone";
        return null;
    }
}
