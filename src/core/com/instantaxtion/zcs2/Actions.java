package com.instantaxtion.zcs2;

import java.util.Comparator;
import java.util.List;

/**
 * Every way the player changes the world goes through here: it's recorded (Director) and then carried out, and a
 * replay carries the same records out at the same ticks. One path, so a replay can't drift from the game.
 */
public final class Actions {
    public static final int PAINT = 1, HORDE = 2, SQUAD = 3, VEHICLE = 4, ERASE = 5, STRIKE = 6, BRIDGE = 7, ORDER = 8,
            RELEASE = 9, HOME = 10, FORM_ORDER = 11, FORM_RELEASE = 12, CURFEW = 13, EVAC = 14, LEVEL = 15, QUARANTINE = 16,
            DEPLOY = 17, ARTILLERY = 18, REQUEST_ARMY = 19, CAMERA = 20, STRATEGIC = 21, JOY = 22, FIRE = 23, MAX_IND = 24,
            WATCH = 25, ADD_PLAYER = 26, SWITCH_PLAYER = 27, GENERAL = 28, PRECINCT_CORDON = 29, PRECINCT_EVAC = 30,
            DEFENCE = 31, BUILD = 32, VEH_ORDER = 33, DRIVE = 34, POSSESS = 35, STANCE = 36, SQ_ORDER = 37, MOUNT = 38,
            POSTURE = 39, RULE = 40, CLEAR = 41, TEMPLATE = 42, MASS = 43, SURV = 44, SEND = 45, MESSAGE = 46,
            ENGINEER = 47, AIRPORT = 48, ADMIT = 49, CORRIDOR = 50, FERRIES = 51, FERRY = 52,
            UNDO = 53, DECIDE = 54, STAKES = 55, BASE = 56,
            // 1.7: the big tools and the world events (Arsenal)
            TOOL = 57, EVENT = 58,
            // 1.9: the planning phase before the outbreak (Plan): i = {Plan.P_*, ...}
            PLAN = 59;
    /**
     * Ops (scenarios, modifiers, side missions): i = {Ops.OP_*, argument}. Kinds 80-89 are this block's: keep them.
     */
    public static final int OPS = 80;

    /** How many of the player's last actions can be taken back. */
    public static final int UNDO_MAX = 8;
    /** What an undo puts back: placed things removed, a horde gone, a rule, curfew, evacuation or quarantine as it was, a squad sent back. */
    public static final int U_SPAWN = 0, U_HORDE = 1, U_RULE = 2, U_CURFEW = 3, U_EVAC = 4, U_QUAR = 5, U_MOVE = 6;

    /** One action the player can take back: what the undo event will carry, and its name ("Undo: zombies painted"). */
    public static final class Undo {
        public final String label;
        final float[] f;
        final int[] i;

        Undo(String label, float[] f, int[] i) {
            this.label = label;
            this.f = f;
            this.i = i;
        }
    }

    public static Object exec(World w, int kind, float[] f, int[] i, String s) {
        w.director.record(kind, f, i, s);
        Director.Event e = new Director.Event();
        e.kind = kind;
        e.f = f == null ? new float[0] : f;
        e.i = i == null ? new int[0] : i;
        e.s = s == null ? "" : s;
        Undo u = kind == UNDO ? null : before(w, e);
        int e0 = w.e.nextUid(), v0 = w.veh.nextUid();
        Object r = apply(w, e);
        if (u == null && kind != UNDO) u = spawned(w, e, r, e0, v0);
        if (u != null) {
            w.undo.add(u);
            while (w.undo.size() > UNDO_MAX) w.undo.remove(0);
        }
        return r;
    }

    /** What taking back this event will need, read before it's carried out (a value it changes), or null. */
    private static Undo before(World w, Director.Event e) {
        int[] i = e.i;
        switch (e.kind) {
            case RULE: return new Undo("rule changed", null, new int[]{U_RULE, i[0], w.rules.v[i[0]]});
            case CURFEW: return new Undo(w.gov.curfew ? "curfew lifted" : "curfew", null, new int[]{U_CURFEW, w.gov.curfew ? 1 : 0});
            case EVAC:
                if (i[0] < 0 || i[0] >= w.gov.evac.length) return null;
                return new Undo(w.gov.evac[i[0]] ? "evacuation stopped" : "evacuation", null, new int[]{U_EVAC, i[0], w.gov.evac[i[0]] ? 1 : 0});
            case QUARANTINE:
                if (i[0] < 0 || i[0] >= w.roles.quarantine.length) return null;
                return new Undo(w.roles.quarantine[i[0]] ? "quarantine lifted" : "quarantine", null, new int[]{U_QUAR, i[0], w.roles.quarantine[i[0]] ? 1 : 0});
            case ORDER: case HOME: case SQ_ORDER: {
                Squads.Squad s = squad(w, i[0]);
                if (s == null || s.n == 0) return null;
                int m = s.mem[0];
                return new Undo("squad order", new float[]{w.e.x[m], w.e.y[m]}, new int[]{U_MOVE, s.id});
            }
            case HORDE: return new Undo("horde placed", null, new int[]{U_HORDE, w.strat.hordes.size()});
            default: return null;
        }
    }

    /** For a placement: the things it put on the map (by their uids), so an undo can take exactly those away. */
    private static Undo spawned(World w, Director.Event e, Object r, int e0, int v0) {
        String what;
        switch (e.kind) {
            case PAINT: {
                int n = r instanceof Integer ? (Integer) r : e.i.length > 0 ? e.i[0] : 0;
                what = n == 1 ? "1 zombie painted" : n + " zombies painted";
                break;
            }
            case SQUAD: {
                Content.Unit u = w.c.unit(e.s);
                what = u == null ? "squad placed" : u.kind == Content.CIV ? "people placed" : u.kind == Content.COP ? "police squad placed"
                        : u.kind == Content.SOLDIER ? "army squad placed" : "squad placed";
                break;
            }
            case TEMPLATE: what = "formation placed"; break;
            case VEHICLE: what = "vehicle placed"; break;
            default: return null;
        }
        int e1 = w.e.nextUid(), v1 = w.veh.nextUid();
        int sector = -1, rest = 0;
        if (e.kind == PAINT && r instanceof Integer) {
            rest = (Integer) r - (e1 - e0);
            if (rest > 0) sector = w.r.sectorOfPx(e.f[0], e.f[1]);
        }
        if (e1 == e0 && v1 == v0 && rest <= 0) return null;
        return new Undo(what, null, new int[]{U_SPAWN, e0, e1, v0, v1, sector, rest});
    }

    /** Takes back the player's last action (one that can be). Returns its name, or null when there's nothing to undo. */
    public static String undo(World w) {
        if (w.undo.isEmpty() || w.ops.has(Ops.M_ONELIFE)) return null;
        Undo u = w.undo.remove(w.undo.size() - 1);
        exec(w, UNDO, u.f, u.i, null);
        return u.label;
    }

    /** The name of what Undo would take back now, or null. */
    public static String undoLabel(World w) {
        return w.undo.isEmpty() || w.ops.has(Ops.M_ONELIFE) ? null : w.undo.get(w.undo.size() - 1).label;
    }

    /** Carries out an undo from its own data alone (so a replay does exactly the same). */
    private static Object applyUndo(World w, float[] f, int[] i) {
        if (i.length == 0) return null;
        switch (i[0]) {
            case U_SPAWN: {
                int n = 0;
                Ents e = w.e;
                for (int k = 0; k < e.top; k++) {
                    if (e.loc[k] == Ents.NONE || k == w.playerEnt || e.uid[k] < i[1] || e.uid[k] >= i[2]) continue;
                    if (e.loc[k] == Ents.ABOARD && e.vehicle[k] >= 0) w.veh.dropCrew(e.vehicle[k], k);
                    if (e.loc[k] == Ents.ABOARD) e.loc[k] = Ents.FREE;
                    w.retire(k);
                    n++;
                }
                Vehicles v = w.veh;
                for (int k = 0; k < v.top; k++) {
                    if (v.state[k] == Vehicles.V_NONE || v.uid[k] < i[3] || v.uid[k] >= i[4]) continue;
                    if (v.squad[k] >= 0 && v.squad[k] < w.sq.list.size() && w.sq.get(v.squad[k]).vehicle == k) w.sq.get(v.squad[k]).vehicle = -1;
                    if (v.crewN[k] > 0) v.alightAll(k);
                    v.squad[k] = -1;
                    v.route[k] = null;
                    v.state[k] = Vehicles.V_NONE;
                    n++;
                }
                if (i[5] >= 0 && i[6] > 0) {
                    int t = w.sec.touch(i[5]);
                    w.sec.zIn[t] = Math.max(0, w.sec.zIn[t] - i[6]);
                }
                return n;
            }
            case U_HORDE:
                if (i[1] >= 0 && i[1] < w.strat.hordes.size()) w.strat.hordes.get(i[1]).count = 0;
                return null;
            case U_RULE: w.rules.set(i[1], i[2]); return null;
            case U_CURFEW: w.gov.setCurfew(i[1] != 0); return null;
            case U_EVAC: w.gov.setEvac(i[1], i[2] != 0); return null;
            case U_QUAR:
                w.roles.quarantine[i[1]] = i[2] != 0;
                w.command.setQuarantine(i[1], i[2] != 0);
                return null;
            case U_MOVE: {
                Squads.Squad s = squad(w, i[1]);
                if (s != null && f.length >= 2) {
                    w.orders.cancel(s);
                    Tools.orderSquad(w, s, f[0], f[1]);
                }
                return null;
            }
            default: return null;
        }
    }

    /**
     * Carries out an input of a scenario's script (Script): the same apply, but not recorded, because a replay
     * rebuilds the scenario and its script does it again at the same step.
     */
    public static Object scripted(World w, int kind, float[] f, int[] i, String s) {
        Director.Event e = new Director.Event();
        e.tick = w.tick;
        e.kind = kind;
        e.f = f == null ? new float[0] : f;
        e.i = i == null ? new int[0] : i;
        e.s = s == null ? "" : s;
        boolean was = w.stakes.free;
        w.stakes.free = true;
        try {
            return apply(w, e);
        } finally {
            w.stakes.free = was;
        }
    }

    /** What a refused order gives back (what its verb's callers expect for "it didn't happen"). */
    private static Object refusedResult(int kind) {
        switch (kind) {
            case STRIKE: case ARTILLERY: case BRIDGE: case FORM_ORDER: case ENGINEER: case DEFENCE: case CORRIDOR: case TOOL: case EVENT: return Boolean.FALSE;
            case VEHICLE: return Integer.valueOf(-1);
            default: return null;
        }
    }

    /** Carries one event out. Returns what it made (a squad, a vehicle id...), or null. */
    public static Object apply(World w, Director.Event e) {
        float[] f = e.f;
        int[] i = e.i;
        // with stakes, an order pays for itself first, and is refused if it can't (the refusal replays the same)
        if (w.ops.enabled && w.ops.refuses(e.kind)) return refusedResult(e.kind);
        if (w.stakes.on && !w.stakes.pay(e)) return refusedResult(e.kind);
        switch (e.kind) {
            case OPS:
                w.enableOps();
                return w.ops.act(i.length > 0 ? i[0] : -1, i.length > 1 ? i[1] : 0);
            case PLAN: return i.length > 0 ? w.plan.act(i[0], f, i) : Boolean.FALSE;
            case STAKES: w.stakes.enable(i.length > 0 ? i[0] : Stakes.NORMAL); return null;
            case DECIDE: return i.length >= 2 ? w.stakes.decide(i[0], i[1], false) : Boolean.FALSE;
            case PAINT: return Tools.paintZombies(w, f[0], f[1], i[0], f[2], i[1]);
            case HORDE: Tools.paintHorde(w, f[0], f[1], i[0]); return null;
            case SQUAD: {
                Content.Unit u = w.c.unit(e.s);
                // ordinary people aren't a squad: they go on the street one by one
                if (u != null && u.kind == Content.CIV) return Tools.placePeople(w, u, i[0], f[0], f[1]) > 0 ? Boolean.TRUE : null;
                return Tools.placeSquad(w, e.s, i[0], f[0], f[1]);
            }
            case VEHICLE: return Tools.placeVehicle(w, e.s, f[0], f[1]);
            case ERASE: return Tools.erase(w, f[0], f[1], f[2]);
            case STRIKE: return w.mil.callStrike(f[0], f[1], true);
            case BRIDGE: return i.length > 1 && i[1] == 1 ? w.strat.blowRailBridge(i[0], true) : w.strat.blowBridge(i[0], true);
            case ORDER: {
                Squads.Squad s = squad(w, i[0]);
                if (s != null) {
                    w.orders.cancel(s);
                    Tools.orderSquad(w, s, f[0], f[1]);
                }
                return null;
            }
            case RELEASE: Tools.releaseSquad(w, squad(w, i[0])); return null;
            case HOME: {
                Squads.Squad s = squad(w, i[0]);
                if (s != null) {
                    w.orders.cancel(s);
                    w.sq.goHome(s);
                    s.player = true;
                }
                return null;
            }
            case FORM_ORDER: {
                Forces.Formation fm = formation(w, i[0]);
                if (fm == null) return false;
                fm.player = true;
                fm.task = i.length > 1 ? i[1] : -1;
                return w.forces.order(fm, f[0], f[1]);
            }
            case FORM_RELEASE: {
                Forces.Formation fm = formation(w, i[0]);
                if (fm != null) {
                    fm.player = false;
                    fm.released = true;
                    fm.task = -1;
                    fm.job = Forces.JOB_NONE;
                }
                return null;
            }
            case CURFEW: w.gov.setCurfew(i[0] != 0); return null;
            case EVAC: w.gov.setEvac(i[0], i[1] != 0); return null;
            case LEVEL: w.gov.raiseTo(i[0]); return null;
            case QUARANTINE: {
                int st = i[0];
                if (st >= 0 && st < w.roles.quarantine.length) {
                    // one quarantine: the chain of command's (checkpoints, columns turned back)
                    w.roles.quarantine[st] = i[1] != 0;
                    w.command.setQuarantine(st, i[1] != 0);
                }
                return null;
            }
            case DEPLOY: {
                if (i[0] < 0 || i[0] >= w.r.facilities.size()) return null;
                Region.Facility fac = w.r.facilities.get(i[0]);
                Content.SquadT t = w.c.squadT(e.s);
                if (t == null || fac.pool == null) return null;
                Squads.Squad s = w.forces.deploy(fac, t);
                if (s != null) {
                    s.player = true;
                    if (f.length >= 2) Tools.orderSquad(w, s, f[0], f[1]);
                }
                return s;
            }
            case ARTILLERY: return w.forces.fireMission(f[0], f[1]);
            case REQUEST_ARMY: {
                if (i[0] < 0) return null;
                Region.Settlement st = w.r.settlements.get(i[0]);
                Forces.Formation best = null;
                float bd = Float.MAX_VALUE;
                for (Forces.Formation fm : w.forces.formations) {
                    if (!fm.alive || fm.faction != Ents.SOLDIER || fm.task == st.id || fm.state == Forces.BROKEN) continue;
                    float dx = fm.hq.x - st.cx * 16f, dy = fm.hq.y - st.cy * 16f, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        best = fm;
                    }
                }
                if (best == null) {
                    w.news.radio("No army unit is free to send to " + st.name, st.cx * 16f, st.cy * 16f, News.COMMAND);
                    return null;
                }
                float[] p = w.forces.infectionCentre(st);
                if (w.forces.order(best, p[0], p[1])) {
                    best.task = st.id;
                    w.news.radio(best.name + " is going to " + st.name + ", as you asked", p[0], p[1], News.COMMAND);
                }
                return best;
            }
            case CAMERA:
                w.camX0 = f[0];
                w.camY0 = f[1];
                w.camX1 = f[2];
                w.camY1 = f[3];
                w.camDetail = i[0] != 0;
                return null;
            case STRATEGIC: w.setStrategic(i[0] != 0); return w.strategic;
            case JOY:
                w.strat.playerJoyX = f[0];
                w.strat.playerJoyY = f[1];
                return null;
            case FIRE: w.strat.playerFire = i[0] != 0; return null;
            case MAX_IND: w.maxIndividuals = i[0]; return null;
            case ADD_PLAYER: return w.roles.addPlayer(i[0], f[0], f[1]);
            case SWITCH_PLAYER: w.roles.switchTo(i[0]); return null;
            case WATCH:
                // the game goes on as a sandbox with no goal (a campaign played as God too)
                w.watching = true;
                w.ended = false;
                w.mode = World.MODE_SANDBOX;
                return null;
            case GENERAL:
                w.forces.setGeneralCommands(i[0] != 0);
                return null;
            case PRECINCT_CORDON: w.roles.setCordon(i[0] != 0); return null;
            case PRECINCT_EVAC: w.roles.setDistrictEvac(i[0] != 0); return null;
            case DEFENCE: return Tools.placeDefence(w, i[0], f[0], f[1]) != null;
            case BUILD: return Tools.build(w, i[0], f[0], f[1]);
            case VEH_ORDER: {
                int v = i[0];
                if (v < 0 || v >= w.veh.top || w.veh.uid[v] != i[1]) return false;
                return w.orders.orderVehicle(v, i[2], f[0], f[1]);
            }
            case DRIVE: {
                int v = i[0];
                if (v >= 0 && (v >= w.veh.top || w.veh.uid[v] != i[1])) return false;
                w.orders.drive(v);
                return v < 0 || w.orders.driven == v;
            }
            case POSSESS: return w.orders.possess(i[0], i[1]);
            case STANCE: {
                Squads.Squad s = squad(w, i[0]);
                if (s == null) return null;
                Orders.SqOrder o = w.orders.of(s);
                if (o != null && o.kind == Orders.SO_FALLBACK) o.prevStance = i[1];
                else s.stance = i[1];
                s.player = true;
                return null;
            }
            case SQ_ORDER: {
                Squads.Squad s = squad(w, i[0]);
                if (s == null) return false;
                switch (i[1]) {
                    case Orders.SO_ROUTE: w.orders.route(s, f); break;
                    case Orders.SO_FALLBACK: w.orders.fallBack(s, f[0], f[1]); break;
                    case Orders.SO_CORDON: w.orders.cordon(s, f[0], f[1], f[2], f[3]); break;
                    case Orders.SO_CLEAR: w.orders.clearArea(s, f[0], f[1], f[2]); break;
                    case Orders.SO_ESCORT: {
                        boolean veh = i[2] != 0;
                        int t = i[3];
                        if (veh ? t < 0 || t >= w.veh.top || w.veh.uid[t] != i[4] : t < 0 || t >= w.e.top || w.e.uid[t] != i[4]) return false;
                        w.orders.escort(s, t, veh);
                        break;
                    }
                    default: return false;
                }
                return true;
            }
            case MOUNT: {
                Squads.Squad s = squad(w, i[0]);
                if (s == null) return false;
                s.player = true;
                if (i[1] != 0) return w.sq.mount(s);
                w.sq.dismountAll(s);
                return true;
            }
            case POSTURE: return w.orders.setPosture(formation(w, i[0]), i[1], f[0], f[1]);
            case RULE: w.rules.set(i[0], i[1]); return null;
            case CLEAR: return Tools.clear(w, i[0], i.length > 1 ? i[1] : -1);
            case TEMPLATE: return Tools.placeTemplate(w, e.s, f[0], f[1]);
            case MASS: return Tools.paintMass(w, f[0], f[1], i[0], i[1]);
            case SURV: return i.length > 0 ? w.surv.act(i[0], f, i) : Boolean.FALSE;
            case SEND: {
                // the nearest army formation that can go (a scenario's trigger, or the player): sent to (x, y)
                Forces.Formation best = null;
                float bd = Float.MAX_VALUE;
                for (Forces.Formation fm : w.forces.formations) {
                    if (!fm.alive || fm.faction != Ents.SOLDIER || fm.state == Forces.BROKEN) continue;
                    float dx = fm.hq.x - f[0], dy = fm.hq.y - f[1], d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        best = fm;
                    }
                }
                if (best == null || !w.forces.order(best, f[0], f[1])) return null;
                best.player = true;
                best.task = -1;
                w.news.radio("Command: " + best.name + " is on its way", f[0], f[1], News.COMMAND);
                return best;
            }
            case MESSAGE: w.news.headline(e.s, f.length >= 2 ? f[0] : -1, f.length >= 2 ? f[1] : -1); return null;
            case ENGINEER: return w.engineers.order(i[0], f[0], f[1]);
            case AIRPORT: w.services.setAirport(i[0] != 0, true); return null;
            case FERRIES: if (w.ferries != null) w.ferries.setClosed(i[0] != 0, true); return null;
            case FERRY: {
                Ferries fe = w.ferries;
                if (fe == null) return null;
                switch (i[1]) {
                    case FERRY_STOP: fe.setClosed(i[0], true); return null;
                    case FERRY_RUN: fe.release(i[0]); fe.setClosed(i[0], false); return null;
                    case FERRY_COMMANDEER: fe.commandeer(i[0], i[2]); return null;
                    case FERRY_REROUTE: return fe.reroute(i[0], i[2]);
                    case FERRY_BLOCKADE: fe.setBlockade(i[2] != 0, true); return null;
                    default: return null;
                }
            }
            case ADMIT: w.services.setAdmitBitten(i[0], i[1] != 0, true); return null;
            case CORRIDOR: return w.services.openCorridor(i[0], true);
            case UNDO: return applyUndo(w, f, i);
            case BASE: return i.length > 0 ? w.base.act(i[0], f, i) : Boolean.FALSE;
            case TOOL:
                if (i.length < 1 || f.length < 2) return Boolean.FALSE;
                w.enableArsenal();
                return w.arsenal.tool(i[0], f[0], f[1]);
            case EVENT:
                if (i.length < 1 || f.length < 2) return Boolean.FALSE;
                w.enableArsenal();
                return w.arsenal.event(i[0], f[0], f[1]);
            default:
                return null;
        }
    }

    private static Squads.Squad squad(World w, int id) {
        if (id < 0 || id >= w.sq.list.size()) return null;
        Squads.Squad s = w.sq.get(id);
        return s.alive ? s : null;
    }

    private static Forces.Formation formation(World w, int id) {
        if (id < 0 || id >= w.forces.formations.size()) return null;
        Forces.Formation f = w.forces.formations.get(id);
        return f.alive ? f : null;
    }

    // ------------------------------------------------------------------ the player's verbs

    public static int paint(World w, float x, float y, int count, float radius, int ztype) {
        return (Integer) exec(w, PAINT, new float[]{x, y, radius}, new int[]{count, ztype}, null);
    }

    public static void horde(World w, float x, float y, int count) {
        exec(w, HORDE, new float[]{x, y}, new int[]{count}, null);
    }

    public static Squads.Squad squad(World w, String unit, int size, float x, float y) {
        return (Squads.Squad) exec(w, SQUAD, new float[]{x, y}, new int[]{size}, unit);
    }

    public static int vehicle(World w, String type, float x, float y) {
        return (Integer) exec(w, VEHICLE, new float[]{x, y}, null, type);
    }

    public static int erase(World w, float x, float y, float r) {
        return (Integer) exec(w, ERASE, new float[]{x, y, r}, null, null);
    }

    public static boolean strike(World w, float x, float y) {
        return (Boolean) exec(w, STRIKE, new float[]{x, y}, null, null);
    }

    public static boolean bridge(World w, int edge) {
        return (Boolean) exec(w, BRIDGE, null, new int[]{edge}, null);
    }

    /** Blows a railway bridge (an edge of the rail graph). */
    public static boolean railBridge(World w, int edge) {
        return (Boolean) exec(w, BRIDGE, null, new int[]{edge, 1}, null);
    }

    public static void order(World w, Squads.Squad s, float x, float y) {
        exec(w, ORDER, new float[]{x, y}, new int[]{s.id}, null);
    }

    /** The living squads of s's side within r px of it (s first): a group to order together. */
    public static java.util.List<Squads.Squad> groupNear(World w, Squads.Squad s, float r) {
        java.util.List<Squads.Squad> out = new java.util.ArrayList<Squads.Squad>();
        if (s == null || !s.alive || s.n == 0) return out;
        out.add(s);
        float sx = w.e.x[s.mem[0]], sy = w.e.y[s.mem[0]];
        for (int k = 0; k < w.sq.list.size(); k++) {
            Squads.Squad o = w.sq.get(k);
            if (o == s || !o.alive || o.n == 0 || o.faction != s.faction) continue;
            float dx = w.e.x[o.mem[0]] - sx, dy = w.e.y[o.mem[0]] - sy;
            if (dx * dx + dy * dy <= r * r) out.add(o);
        }
        return out;
    }

    /**
     * One Move order to many squads: each gets its own spot on a small grid round (x, y) (the nearest open ground),
     * so they don't all stand on one point. Each is an ordinary recorded ORDER, so a replay does the same.
     */
    public static int orderAll(World w, java.util.List<Squads.Squad> squads, float x, float y) {
        int n = 0, alive = 0;
        for (Squads.Squad s : squads) if (s.alive) alive++;
        int cols = Math.max(1, (int) Math.ceil(Math.sqrt(alive)));
        for (Squads.Squad s : squads) {
            if (!s.alive) continue;
            float ox = (n % cols - (cols - 1) / 2f) * 48, oy = (n / cols - (cols - 1) / 2f) * 48;
            float px = x + ox, py = y + oy;
            if (!w.r.walkablePx(px, py)) {
                px = x;
                py = y;
            }
            order(w, s, px, py);
            n++;
        }
        return n;
    }

    public static void release(World w, Squads.Squad s) {
        if (s != null) exec(w, RELEASE, null, new int[]{s.id}, null);
    }

    public static void home(World w, Squads.Squad s) {
        if (s != null) exec(w, HOME, null, new int[]{s.id}, null);
    }

    public static boolean formation(World w, Forces.Formation f, float x, float y) {
        return (Boolean) exec(w, FORM_ORDER, new float[]{x, y}, new int[]{f.id, -1}, null);
    }

    /** The engineers: a wall (Engineers.J_WALL) or a forward base here, or blow the bridge here. False if they can't. */
    public static boolean engineer(World w, int kind, float x, float y) {
        return (Boolean) exec(w, ENGINEER, new float[]{x, y}, new int[]{kind}, null);
    }

    /** The President closes the airport to civilian flights (or opens it again). */
    public static void airport(World w, boolean closed) {
        exec(w, AIRPORT, null, new int[]{closed ? 1 : 0}, null);
    }

    /** The President stops the ferries to and from the islands (or lets them run again). */
    public static void ferries(World w, boolean closed) {
        exec(w, FERRIES, null, new int[]{closed ? 1 : 0}, null);
    }

    public static final int FERRY_STOP = 0, FERRY_RUN = 1, FERRY_COMMANDEER = 2, FERRY_REROUTE = 3, FERRY_BLOCKADE = 4;

    /**
     * An order about ferry i: stop it, run it on the timetable again, commandeer it to evacuate its end arg, reroute
     * its far end to ferry arg's terminal (-1: back), or (any i) put the coast guard's blockade on (arg 1) or off.
     */
    public static Object ferry(World w, int i, int op, int arg) {
        return exec(w, FERRY, null, new int[]{i, op, arg}, null);
    }

    /** Whether a town's ambulances take the bitten to its hospital. */
    public static void admitBitten(World w, int settlement, boolean admit) {
        exec(w, ADMIT, null, new int[]{settlement, admit ? 1 : 0}, null);
    }

    /** An escorted evacuation corridor out of a town. */
    public static boolean corridor(World w, int settlement) {
        return (Boolean) exec(w, CORRIDOR, null, new int[]{settlement}, null);
    }

    public static void releaseFormation(World w, Forces.Formation f) {
        if (f != null) exec(w, FORM_RELEASE, null, new int[]{f.id}, null);
    }

    public static boolean addPlayer(World w, int role, float x, float y) {
        Object r = exec(w, ADD_PLAYER, new float[]{x, y}, new int[]{role}, null);
        return r instanceof Boolean && (Boolean) r;
    }

    public static void switchPlayer(World w, int k) {
        exec(w, SWITCH_PLAYER, null, new int[]{k}, null);
    }

    public static void curfew(World w, boolean on) {
        exec(w, CURFEW, null, new int[]{on ? 1 : 0}, null);
    }

    public static void evac(World w, int settlement, boolean on) {
        exec(w, EVAC, null, new int[]{settlement, on ? 1 : 0}, null);
    }

    public static void level(World w, int level) {
        exec(w, LEVEL, null, new int[]{level}, null);
    }

    public static void quarantine(World w, int settlement, boolean on) {
        exec(w, QUARANTINE, null, new int[]{settlement, on ? 1 : 0}, null);
    }

    public static Squads.Squad deploy(World w, int facility, String template, float x, float y) {
        return (Squads.Squad) exec(w, DEPLOY, new float[]{x, y}, new int[]{facility}, template);
    }

    public static boolean artillery(World w, float x, float y) {
        return (Boolean) exec(w, ARTILLERY, new float[]{x, y}, null, null);
    }

    public static Forces.Formation requestArmy(World w, int settlement) {
        return (Forces.Formation) exec(w, REQUEST_ARMY, null, new int[]{settlement}, null);
    }

    public static boolean strategic(World w, boolean on) {
        return (Boolean) exec(w, STRATEGIC, null, new int[]{on ? 1 : 0}, null);
    }

    public static void joy(World w, float x, float y) {
        // quantised, so a held stick isn't a stream of events
        float qx = Math.round(x * 20) / 20f, qy = Math.round(y * 20) / 20f;
        if (qx == w.strat.playerJoyX && qy == w.strat.playerJoyY) return;
        exec(w, JOY, new float[]{qx, qy}, null, null);
    }

    public static void fire(World w, boolean on) {
        exec(w, FIRE, null, new int[]{on ? 1 : 0}, null);
    }

    public static void maxIndividuals(World w, int n) {
        if (w.maxIndividuals != n) exec(w, MAX_IND, null, new int[]{n}, null);
    }

    /** The President or Military commander hands the whole army to the AI general (or takes it back). */
    /** The precinct commander puts a police cordon round the edge of their district (or lifts it). */
    public static void precinctCordon(World w, boolean on) {
        exec(w, PRECINCT_CORDON, null, new int[]{on ? 1 : 0}, null);
    }

    /** The precinct commander evacuates their district (or stops). */
    public static void precinctEvac(World w, boolean on) {
        exec(w, PRECINCT_EVAC, null, new int[]{on ? 1 : 0}, null);
    }

    /** A defence (Defences.*) at a place: sandbags, wire, a machine-gun nest, a crate, a medkit, a command post. */
    public static boolean defence(World w, int kind, float x, float y) {
        return (Boolean) exec(w, DEFENCE, new float[]{x, y}, new int[]{kind}, null);
    }

    /** Builds (Tools.B_*) at a place; returns the tiles changed. */
    public static int build(World w, int what, float x, float y) {
        return (Integer) exec(w, BUILD, new float[]{x, y}, new int[]{what}, null);
    }

    /** A vehicle sent somewhere (Orders.VO_*). */
    public static boolean vehicleOrder(World w, int v, int kind, float x, float y) {
        return (Boolean) exec(w, VEH_ORDER, new float[]{x, y}, new int[]{v, w.veh.uid[v], kind}, null);
    }

    /** Takes the wheel of vehicle v (v = -1: lets go). */
    public static boolean drive(World w, int v) {
        return (Boolean) exec(w, DRIVE, null, new int[]{v, v >= 0 ? w.veh.uid[v] : 0}, null);
    }

    /** God controls person ent (ent = -1: lets go). */
    public static boolean possess(World w, int ent) {
        return (Boolean) exec(w, POSSESS, null, new int[]{ent, ent >= 0 ? w.e.uid[ent] : 0}, null);
    }

    public static void stance(World w, Squads.Squad s, int stance) {
        if (s != null) exec(w, STANCE, null, new int[]{s.id, stance}, null);
    }

    /** A route of waypoints (x, y pairs). */
    public static boolean route(World w, Squads.Squad s, float[] pts) {
        return (Boolean) exec(w, SQ_ORDER, pts.clone(), new int[]{s.id, Orders.SO_ROUTE}, null);
    }

    public static boolean fallBack(World w, Squads.Squad s, float x, float y) {
        return (Boolean) exec(w, SQ_ORDER, new float[]{x, y}, new int[]{s.id, Orders.SO_FALLBACK}, null);
    }

    public static boolean cordon(World w, Squads.Squad s, float ax, float ay, float bx, float by) {
        return (Boolean) exec(w, SQ_ORDER, new float[]{ax, ay, bx, by}, new int[]{s.id, Orders.SO_CORDON}, null);
    }

    public static boolean clearArea(World w, Squads.Squad s, float x, float y, float r) {
        return (Boolean) exec(w, SQ_ORDER, new float[]{x, y, r}, new int[]{s.id, Orders.SO_CLEAR}, null);
    }

    /** Escort a person (vehicle false) or a vehicle. */
    public static boolean escort(World w, Squads.Squad s, int target, boolean vehicle) {
        int uid = vehicle ? w.veh.uid[target] : w.e.uid[target];
        return (Boolean) exec(w, SQ_ORDER, null, new int[]{s.id, Orders.SO_ESCORT, vehicle ? 1 : 0, target, uid}, null);
    }

    public static boolean mount(World w, Squads.Squad s, boolean on) {
        return (Boolean) exec(w, MOUNT, null, new int[]{s.id, on ? 1 : 0}, null);
    }

    /** A formation's posture (Orders.FP_*), towards (x, y) where it moves. */
    public static boolean posture(World w, Forces.Formation f, int posture, float x, float y) {
        return (Boolean) exec(w, POSTURE, new float[]{x, y}, new int[]{f.id, posture}, null);
    }

    /** One line of the rules sheet (Rules.*). */
    public static void rule(World w, int key, int value) {
        if (w.rules.v[key] != value) exec(w, RULE, null, new int[]{key, value}, null);
    }

    /** Clears (Tools.CLEAR_*); settlement for a town's dead. Returns how many went. */
    public static int clear(World w, int what, int settlement) {
        return (Integer) exec(w, CLEAR, null, new int[]{what, settlement}, null);
    }

    /** A squad from content.ini's list, with its vehicle. */
    public static Squads.Squad template(World w, String id, float x, float y) {
        return (Squads.Squad) exec(w, TEMPLATE, new float[]{x, y}, null, id);
    }

    /** Ordinary people on the street; returns whether any could stand there. */
    public static boolean people(World w, String unit, int n, float x, float y) {
        return exec(w, SQUAD, new float[]{x, y}, new int[]{n}, unit) != null;
    }

    /** Tens of thousands of the dead: returns how many went down as individuals (the rest into the counts). */
    public static int mass(World w, float x, float y, int count, int ztype) {
        return (Integer) exec(w, MASS, new float[]{x, y}, new int[]{count, ztype}, null);
    }

    /** One of the survivor's verbs (Survival.ENTER...), with its argument and a second one (a target's uid). */
    public static boolean survival(World w, int op, int arg, int arg2) {
        Object r = exec(w, SURV, null, new int[]{op, arg, arg2}, null);
        return r instanceof Boolean && (Boolean) r;
    }

    public static boolean survival(World w, int op) {
        return survival(w, op, 0, 0);
    }

    /** Hold the base: one of the commander's verbs (Base.OP_*), with its argument (an item, a team's size) at a place. */
    public static Object base(World w, int op, int arg, float x, float y) {
        return exec(w, BASE, new float[]{x, y}, new int[]{op, arg}, null);
    }

    public static boolean base(World w, int op) {
        Object r = base(w, op, 0, 0, 0);
        return r instanceof Boolean ? (Boolean) r : r instanceof Integer && (Integer) r > 0;
    }

    /** One of 1.7's big tools (Arsenal.T_NUKE...) aimed at (x, y): true if it went. */
    public static boolean tool(World w, int tool, float x, float y) {
        return Boolean.TRUE.equals(exec(w, TOOL, new float[]{x, y}, new int[]{tool}, null));
    }

    /** One of 1.7's world events (Arsenal.E_PRISON...) set off nearest (x, y): true if it happened. */
    public static boolean event(World w, int event, float x, float y) {
        return Boolean.TRUE.equals(exec(w, EVENT, new float[]{x, y}, new int[]{event}, null));
    }

    public static void generalCommands(World w, boolean on) {
        exec(w, GENERAL, null, new int[]{on ? 1 : 0}, null);
    }

    /** The game is played with stakes at this difficulty (Stakes.EASY..HARD): at the start, before anything else. */
    public static void stakes(World w, int difficulty) {
        exec(w, STAKES, null, new int[]{difficulty}, null);
    }

    /** Answers the open decision card with choice opt. */
    public static boolean decide(World w, int card, int opt) {
        return Boolean.TRUE.equals(exec(w, DECIDE, null, new int[]{card, opt}, null));
    }

    /** Ops: one of its verbs (Ops.OP_MODS with a mask, OP_MISSIONS on or off, OP_DROP a mission's id). */
    /** The planning phase (Plan): begins it, places or sells back, picks patient zero and when, starts the outbreak. */
    public static Object plan(World w, int op, float[] f, int... args) {
        int[] i = new int[args.length + 1];
        i[0] = op;
        System.arraycopy(args, 0, i, 1, args.length);
        return exec(w, PLAN, f, i, null);
    }

    public static boolean planBegin(World w, int budget, int zeroMode, int count, float x, float y, int delay) {
        return Boolean.TRUE.equals(plan(w, Plan.P_BEGIN, new float[]{x, y}, budget, zeroMode, count, delay));
    }

    /** Places an item (Plan.I_*); its id, or -1 when it couldn't. */
    public static int planPlace(World w, int item, float x, float y) {
        Object r = plan(w, Plan.P_PLACE, new float[]{x, y}, item);
        return r instanceof Integer ? (Integer) r : -1;
    }

    public static boolean planSell(World w, int id) {
        return Boolean.TRUE.equals(plan(w, Plan.P_SELL, null, id));
    }

    public static boolean planZero(World w, float x, float y) {
        return Boolean.TRUE.equals(plan(w, Plan.P_ZERO, new float[]{x, y}));
    }

    public static boolean planWhen(World w, int minutes) {
        return Boolean.TRUE.equals(plan(w, Plan.P_WHEN, null, minutes));
    }

    public static boolean planStart(World w) {
        return Boolean.TRUE.equals(plan(w, Plan.P_START, null));
    }

    public static boolean ops(World w, int op, int arg) {
        return Boolean.TRUE.equals(exec(w, OPS, null, new int[]{op, arg}, null));
    }

    public static void watch(World w) {
        exec(w, WATCH, null, null, null);
    }

    // ------------------------------------------------------------------ replays

    /** Puts events in tick order (stable: same-tick events keep the order they happened in). */
    public static void sort(List<Director.Event> events) {
        java.util.Collections.sort(events, new Comparator<Director.Event>() {
            public int compare(Director.Event a, Director.Event b) {
                return a.tick < b.tick ? -1 : a.tick > b.tick ? 1 : 0;
            }
        });
    }
}
