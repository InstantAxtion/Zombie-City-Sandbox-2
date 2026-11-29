package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The boats of an island country: the ferries (Nation.ferries), the small boats of its marinas and fishing harbours,
 * and the coast guard's cutters.
 * <p>
 * A ferry is a vessel on its way over the water (Nation.ferryRoutes: curved, round the headlands, never over land). It
 * ties up at a terminal (a pier, a ramp, a queue of cars and people on foot), loads for a dwell, sails on the
 * timetable, and unloads at the far side. In normal times islanders and visitors fill it both ways (they even out);
 * once the dead are in a town at either end, each sailing from it is packed with people getting away, and the hidden
 * bitten among them carry the infection across. At sea the bitten aboard can turn: a ferry the dead overrun drifts,
 * sinks, or comes in full of the dead. The President (or the player) stops ferries, reroutes them, or commandeers them
 * to take an island off; a ferry whose terminal the dead have reached stays tied up.
 * <p>
 * Small boats: fishing boats go out by day and come back; when the dead reach a harbour's town, people take every boat
 * there for another island, the bitten with them. Coast guard cutters patrol the crossings; under a blockade they
 * turn back ferries and small boats making for clean land.
 * <p>
 * The only way across open water: Sectors.land keeps everyone else to their own island. Every landing of the bitten or
 * the dead is marked in 'landed' (tests). Only in games on a nation with ferries (every other game is as before).
 */
public final class Ferries extends Module {
    public static final int DOCKED = 0, SAILING = 1, DRIFTING = 2, SUNK = 3;
    public static final String[] PHASES = {"Docked", "Sailing", "Adrift", "Sunk"};
    public static final int O_TIMETABLE = 0, O_COMMANDEER = 1;

    private final List<int[]> fs;
    private final List<float[]> routes;
    /** Per ferry: closed (by order), the phase, the end it's at or sailed from, seconds into the phase. */
    public final boolean[] closed;
    public final int[] phase, end;
    public final float[] t;
    /** Per ferry: aboard (people, cars, the hidden bitten, the dead). */
    public final int[] people, cars, inf, dead;
    /** Per ferry and end (i * 2 + e): waiting at the terminal (people on foot, cars, the hidden bitten among them). */
    public final int[] qPeople, qCars, qInf;
    /** Per ferry: its order (O_...), the end it evacuates when commandeered; inspected (the coast guard knows who's aboard). */
    public final int[] order, evacEnd;
    public final boolean[] inspected;
    /** Per ferry: rerouted to ferry j's far terminal (-1 none): its way there. */
    public final int[] reroute;
    private final float[][] alt;
    /** Where a ferry adrift is (px), and which way the sea takes it. */
    private final float[] dx, dy, driftX, driftY;
    /** Per ferry: sailings made, people carried and the hidden bitten among them. */
    public final int[] sailings, carried, bitten;
    /** Everyone a boat took away from the dead, and the bitten they took across, all told; ferries overrun, sunk, turned back; small boats out. */
    public int refugees, seeded, overrun, sunk, turnedBack, boatsFled, boatsLost, washedAshore;
    /** Sectors where a boat put the infected or the dead ashore (tests: the only way across open water). */
    public final java.util.BitSet landed = new java.util.BitSet();
    /** A blockade: the coast guard turns back every boat making for land the dead haven't reached. */
    public boolean blockade;

    /** A small boat: a fishing boat or a private one, at its berth, out fishing, or fleeing to another island. */
    public static final class Boat {
        public int marina, state, people, inf, dead, dest = -1, kind;
        public float d, x, y, hx = 1, hy, speed;
        public float[] path;
    }

    public static final int B_BERTH = 0, B_FISHING = 1, B_FLEEING = 2, B_ADRIFT = 3, B_GONE = 4;
    public final List<Boat> boats = new ArrayList<Boat>();
    /** The coast guard's cutters: {x, y, heading x, heading y, the crossing it watches, ...}. */
    public final List<float[]> cutters = new ArrayList<float[]>();
    private final java.util.Map<Long, float[]> paths = new java.util.HashMap<Long, float[]>();

    public Ferries(World w) {
        super(w);
        Nation na = w.r.nation;
        fs = na.ferries;
        routes = na.ferryRoutes;
        int n = fs.size();
        closed = new boolean[n];
        phase = new int[n];
        end = new int[n];
        t = new float[n];
        people = new int[n];
        cars = new int[n];
        inf = new int[n];
        dead = new int[n];
        qPeople = new int[n * 2];
        qCars = new int[n * 2];
        qInf = new int[n * 2];
        order = new int[n];
        evacEnd = new int[n];
        inspected = new boolean[n];
        reroute = new int[n];
        alt = new float[n][];
        dx = new float[n];
        dy = new float[n];
        driftX = new float[n];
        driftY = new float[n];
        sailings = new int[n];
        carried = new int[n];
        bitten = new int[n];
        java.util.Arrays.fill(reroute, -1);
        // their timetables don't all start together: some at sea, some at a terminal
        for (int i = 0; i < n; i++) {
            float u = Rng.unit(w.seed, i, 0xFE77);
            end[i] = Rng.unit(w.seed, i, 0xFE78) < 0.5f ? 0 : 1;
            if (u < 0.5f) {
                phase[i] = SAILING;
                t[i] = u * 2 * crossing(i);
            } else t[i] = (u - 0.5f) * 2 * dwell();
        }
        // the small boats: each harbour's berths, half of them fishing boats
        for (int m = 0; m < na.marinas.size(); m++) {
            float[] mr = na.marinas.get(m);
            for (int k = 0; k < (int) mr[3]; k++) {
                Boat b = new Boat();
                b.marina = m;
                b.kind = k % 2;
                b.x = mr[0] + (k - mr[3] / 2) * 40;
                b.y = mr[1];
                b.d = Rng.unit(w.seed, m * 31L + k, 0xB0A7) * 400;
                b.speed = 120 + Rng.unit(w.seed, m * 31L + k, 0xB0A8) * 80;
                boats.add(b);
            }
        }
        // a cutter for every two crossings, on station between them
        for (int i = 0; i < n; i += 2) {
            float[] p = Sea.at(routes.get(i), Sea.length(routes.get(i)) * 0.5f);
            cutters.add(new float[]{p[0], p[1], 1, 0, i, 0});
        }
    }

    @Override
    public String id() {
        return "ferries";
    }

    public int count() {
        return fs.size();
    }

    // ------------------------------------------------------------------ the timetable

    /** Game seconds ferry i's crossing takes (one way, by its route). */
    public float crossing(int i) {
        return Math.max(w.c.rule("ferryCrossing", 60) * 0.5f, Sea.length(route(i)) / w.c.rule("ferrySpeed", 260));
    }

    /** Back-compatible: the first ferry's crossing. */
    public float crossing() {
        return fs.isEmpty() ? w.c.rule("ferryCrossing", 60) : crossing(0);
    }

    /** Seconds a ferry lies at a terminal loading. */
    public float dwell() {
        return w.c.rule("ferryDwell", 45);
    }

    public int capacity() {
        return (int) w.rule("ferryPassengers", 600);
    }

    public int carCapacity() {
        return (int) w.c.rule("ferryCars", 60);
    }

    /** Ferry i's two terminal junctions and the settlement each serves. */
    public int[] ferry(int i) {
        return fs.get(i);
    }

    /** Ferry i's way over the water from end 0 to end 1 (its rerouted way if it has one). */
    public float[] route(int i) {
        return alt[i] != null ? alt[i] : routes.get(i);
    }

    /** The settlement at ferry i's end e (the rerouted one at end 1). */
    public int settlementAt(int i, int e) {
        if (e == 1 && reroute[i] >= 0) return fs.get(reroute[i])[3];
        return fs.get(i)[2 + e];
    }

    /** The sector of ferry i's terminal at end e. */
    public int terminalSector(int i, int e) {
        float[] r = route(i);
        float x = e == 0 ? r[0] : r[r.length - 2], y = e == 0 ? r[1] : r[r.length - 1];
        int[] f = e == 1 && reroute[i] >= 0 ? fs.get(reroute[i]) : fs.get(i);
        RoadGraph g = w.r.roads;
        int node = e == 0 ? f[0] : f[1];
        // the landward side: the terminal's junction (the pier's end is over the water)
        if (node >= 0 && node < g.nodeCount) {
            x = g.nx[node];
            y = g.ny[node];
        }
        return sectorOfPx(x, y);
    }

    private int sectorOfPx(float x, float y) {
        int tx = (int) (x / Tile.SIZE), ty = (int) (y / Tile.SIZE);
        if (tx < 0 || ty < 0 || tx >= w.r.W || ty >= w.r.H) return -1;
        return (ty / w.r.sect) * w.sec.sw + tx / w.r.sect;
    }

    /**
     * Where ferry i is now (px), and which way it's heading: {x, y, dx, dy, tied up 1 / 0}. Between seconds it's
     * moved on smoothly (from the step within the second).
     */
    public float[] position(int i) {
        float frac = w.strategic ? 0 : (w.tick % 20) / 20f;
        float[] r = route(i);
        float len = Sea.length(r);
        if (phase[i] == DRIFTING || phase[i] == SUNK) return new float[]{dx[i], dy[i], driftX[i] + 1e-3f, driftY[i], 1};
        if (phase[i] == DOCKED) {
            float[] p = Sea.at(r, end[i] == 0 ? 0 : len);
            // alongside the pier, bow out
            float[] q = Sea.at(r, end[i] == 0 ? 40 : len - 40);
            return new float[]{p[0], p[1], (q[0] - p[0]) * (end[i] == 0 ? 1 : -1) + (end[i] == 0 ? 0 : 0), (q[1] - p[1]), 1};
        }
        float c = crossing(i), u = Math.min(1, (t[i] + frac) / c);
        u = u * u * (3 - 2 * u); // leaving and coming in slowly
        float d = end[i] == 0 ? u * len : (1 - u) * len;
        float[] p = Sea.at(r, d);
        float hx = p[2], hy = p[3];
        if (end[i] == 1) {
            hx = -hx;
            hy = -hy;
        }
        return new float[]{p[0], p[1], hx, hy, 0};
    }

    /** Tied up: closed by order, sunk or adrift, or the dead at a terminal. */
    public boolean stopped(int i) {
        if (phase[i] >= DRIFTING) return true;
        if (closed[i] && phase[i] == DOCKED) return true;
        // a patrol boat holding station across the crossing: she stays tied up
        if (phase[i] == DOCKED && w.fleet.blocking(i)) return true;
        return phase[i] == DOCKED && (overrunAt(i, 0) || overrunAt(i, 1));
    }

    private boolean overrunAt(int i, int e) {
        int s = terminalSector(i, e);
        return s >= 0 && w.sec.zIn[s] > 20;
    }

    /** Game seconds until ferry i next sails (-1: not on the timetable now). */
    public float nextDeparture(int i) {
        if (stopped(i)) return -1;
        if (phase[i] == DOCKED) return Math.max(0, dwell() - t[i]);
        return crossing(i) - t[i] + dwell();
    }

    // ------------------------------------------------------------------ orders

    /** Closes every ferry (or opens them again): the President's order, or the player's. */
    public void setClosed(boolean c, boolean player) {
        boolean any = false;
        for (int i = 0; i < closed.length; i++) {
            if (closed[i] != c) any = true;
            closed[i] = c;
            if (c) order[i] = O_TIMETABLE;
        }
        if (!any) return;
        Command.Official p = w.command.official(Command.PRESIDENT, -1);
        String who = player || p == null ? "Order" : w.command.name(p);
        w.news.headline(who + ": " + (c ? "the ferries are stopped. Nobody crosses to or from the islands." : "the ferries are running again."), -1, -1);
    }

    /** Stops (or runs again) ferry i alone. */
    public void setClosed(int i, boolean c) {
        if (i < 0 || i >= closed.length) return;
        closed[i] = c;
        if (c) order[i] = O_TIMETABLE;
        w.news.radio("Ferry " + name(i) + (c ? " is ordered to stay in port." : " is back on its timetable."), position(i)[0], position(i)[1], News.COMMAND);
    }

    /** Commandeers ferry i to take people off at end e (an island's evacuation): it sails full from there, back empty, without stopping. */
    public void commandeer(int i, int e) {
        if (i < 0 || i >= closed.length) return;
        order[i] = O_COMMANDEER;
        evacEnd[i] = e;
        closed[i] = false;
        int st = settlementAt(i, e);
        w.news.headline("The government commandeers the ferry " + name(i) + " to take people off " + (st >= 0 ? w.r.settlements.get(st).name : "the island") + ".", position(i)[0], position(i)[1]);
    }

    /** Back on the timetable. */
    public void release(int i) {
        if (i < 0 || i >= closed.length) return;
        order[i] = O_TIMETABLE;
    }

    /**
     * Reroutes ferry i's far end to ferry j's far terminal (j = i or -1: back to its own), from its next arrival at end
     * 0. Returns false if the water doesn't join them.
     */
    public boolean reroute(int i, int j) {
        if (i < 0 || i >= closed.length) return false;
        if (j < 0 || j == i) {
            reroute[i] = -1;
            alt[i] = null;
            return true;
        }
        float[] a = routes.get(i), b = routes.get(j);
        float[] r = Sea.route(w.r.nation, a[0], a[1], b[b.length - 2], b[b.length - 1]);
        if (r == null) return false;
        if (phase[i] == SAILING) {
            // (finishing the way it is on: the new way from the next time it leaves end 0)
            t[i] = 0;
            phase[i] = DOCKED;
            end[i] = 0;
        }
        reroute[i] = j;
        alt[i] = r;
        int st = settlementAt(i, 1);
        w.news.radio("Ferry " + name(i) + " rerouted to " + (st >= 0 ? w.r.settlements.get(st).name : "another terminal") + ".", a[0], a[1], News.COMMAND);
        return true;
    }

    /** Ferry i's end on the smaller piece of land (the island to take people off). */
    public int islandEnd(int i) {
        int a = terminalSector(i, 0), b = terminalSector(i, 1);
        if (a < 0 || b < 0) return 0;
        int la = w.sec.land[a], lb = w.sec.land[b], na = 0, nb = 0;
        for (int s = 0; s < w.sec.n; s++) {
            if (w.sec.land[s] == la) na++;
            if (w.sec.land[s] == lb) nb++;
        }
        return na <= nb ? 0 : 1;
    }

    /** Where ferry i would best go instead: the far terminal of another ferry nearest its own, clear of the dead if any is. */
    public int rerouteChoice(int i) {
        float[] r = routes.get(i);
        float x = r[r.length - 2], y = r[r.length - 1];
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int j = 0; j < fs.size(); j++) {
            if (j == i) continue;
            float[] q = routes.get(j);
            float d = (q[q.length - 2] - x) * (q[q.length - 2] - x) + (q[q.length - 1] - y) * (q[q.length - 1] - y);
            if (dirty(fs.get(j)[3])) d *= 100;
            if (d < bd) {
                bd = d;
                best = j;
            }
        }
        return best;
    }

    /** Puts the coast guard's blockade on the crossings (or lifts it). */
    public void setBlockade(boolean on, boolean player) {
        if (blockade == on) return;
        blockade = on;
        Command.Official p = w.command.official(Command.PRESIDENT, -1);
        String who = player || p == null ? "Order" : w.command.name(p);
        w.news.headline(who + ": " + (on ? "the coast guard blockades the islands. Boats making for them will be turned back." : "the blockade of the islands is lifted."), -1, -1);
    }

    public boolean allClosed() {
        for (boolean c : closed) if (!c) return false;
        return closed.length > 0;
    }

    /** A ferry's name: the two places it joins. */
    public String name(int i) {
        int a = settlementAt(i, 0), b = settlementAt(i, 1);
        return (a >= 0 ? w.r.settlements.get(a).name : "?") + " - " + (b >= 0 ? w.r.settlements.get(b).name : "?");
    }

    /** The ferry nearest (x, y) within r px, or -1. */
    public int nearest(float x, float y, float r) {
        int best = -1;
        float bd = r * r;
        for (int i = 0; i < fs.size(); i++) {
            float[] p = position(i);
            float d = (p[0] - x) * (p[0] - x) + (p[1] - y) * (p[1] - y);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    /** The lines of ferry i's sheet: route, next departure, passengers and cars, the infected aboard if known. */
    public String[] sheet(int i) {
        List<String> l = new ArrayList<String>();
        l.add("Ferry " + name(i));
        String st = PHASES[phase[i]];
        if (phase[i] == DOCKED) {
            int s = settlementAt(i, end[i]);
            st = (closed[i] ? "Held in port at " : "Loading at ") + (s >= 0 ? w.r.settlements.get(s).name : "the terminal");
        } else if (phase[i] == SAILING) {
            int s = settlementAt(i, 1 - end[i]);
            st = "Sailing for " + (s >= 0 ? w.r.settlements.get(s).name : "the far side") + ", in " + minutes(crossing(i) - t[i]);
        }
        l.add(st);
        if (order[i] == O_COMMANDEER) l.add("Commandeered: evacuating " + nameOf(settlementAt(i, evacEnd[i])));
        if (reroute[i] >= 0) l.add("Rerouted");
        float nd = nextDeparture(i);
        l.add(nd < 0 ? "No sailings" : "Next departure in " + minutes(nd) + " (every " + minutes(2 * (crossing(i) + dwell())) + ")");
        l.add("Passengers " + people[i] + " / " + capacity() + ", cars " + cars[i] + " / " + carCapacity());
        l.add("Waiting: " + qPeople[i * 2] + " + " + qCars[i * 2] + " cars at " + nameOf(settlementAt(i, 0)) + ", " + qPeople[i * 2 + 1] + " + " + qCars[i * 2 + 1] + " cars at "
                + nameOf(settlementAt(i, 1)));
        boolean known = inspected[i] || dead[i] > 0 || w.mode == World.MODE_SANDBOX;
        l.add(known ? (dead[i] > 0 ? "The dead aboard: " + dead[i] + ", bitten " + inf[i] : "Bitten aboard: " + inf[i]) : "Bitten aboard: not known (not inspected)");
        l.add(sailings[i] + " sailings, " + News.num(carried[i]) + " carried");
        return l.toArray(new String[l.size()]);
    }

    private String nameOf(int st) {
        return st >= 0 ? w.r.settlements.get(st).name : "?";
    }

    /** Game seconds as the game's minutes (a game second is a minute of the day). */
    private static String minutes(float s) {
        int m = Math.max(0, Math.round(s));
        return m >= 60 ? (m / 60) + " h " + (m % 60) + " min" : m + " min";
    }

    /** Everyone aboard a boat or waiting at a terminal (counted in the population). */
    public long aboard() {
        long n = 0;
        for (int i = 0; i < fs.size(); i++) n += people[i] + inf[i] + qPeople[i * 2] + qPeople[i * 2 + 1] + qInf[i * 2] + qInf[i * 2 + 1];
        for (Boat b : boats) n += b.people + b.inf;
        return n;
    }

    // ------------------------------------------------------------------ the second

    @Override
    public void update(float dt) {
        // the President stops them once the alert is high enough (unless the player makes that call)
        if (!w.roles.decidesNation() && !allClosed() && w.gov.level >= w.rule("closeFerriesAt", 3)) setClosed(true, false);
        if (!w.roles.decidesNation() && !blockade && w.gov.level >= w.rule("blockadeAt", 4)) setBlockade(true, false);
        for (int i = 0; i < fs.size(); i++) {
            // the queues grow at both terminals from their towns (packed once the dead are near)
            if (phase[i] <= SAILING) {
                queue(i, 0, dt);
                queue(i, 1, dt);
            }
            ferry(i, dt);
        }
        boats(dt);
        cutters(dt);
    }

    private void ferry(int i, float dt) {
        switch (phase[i]) {
            case DOCKED: {
                int e = end[i];
                boolean evac = order[i] == O_COMMANDEER;
                if (overrunAt(i, e) || overrunAt(i, 1 - e) && !evac) {
                    t[i] = 0;
                    return;
                }
                if (closed[i]) {
                    t[i] = Math.min(t[i], dwell() * 0.5f);
                    return;
                }
                // boarding, a share each second of the dwell; a commandeered ferry takes only people off its island
                if (!evac || e == evacEnd[i]) board(i, e, dt);
                t[i] += dt;
                if (t[i] >= dwell()) {
                    phase[i] = SAILING;
                    t[i] = 0;
                    inspected[i] = blockade; // (the coast guard checks who's aboard as she leaves)
                }
                return;
            }
            case SAILING: {
                atSea(i, dt);
                if (phase[i] != SAILING) return;
                t[i] += dt;
                // the blockade turns back a ferry making for land the dead haven't reached, with the bitten or dead aboard (or everyone, once it's on)
                if (blockade && t[i] < crossing(i) * 0.5f && t[i] + dt >= crossing(i) * 0.25f && !dirty(settlementAt(i, 1 - end[i])) && order[i] != O_COMMANDEER) {
                    turnedBack++;
                    inspected[i] = true;
                    float[] p = position(i);
                    w.news.tally("turnback", "Coast guard: the ferry " + name(i) + " is turned back|Coast guard: {n} more boats turned back", 1, 0, p[0], p[1], News.UNIT);
                    end[i] = 1 - end[i];
                    t[i] = crossing(i) - t[i];
                }
                if (t[i] >= crossing(i)) arrive(i);
                return;
            }
            case DRIFTING: {
                t[i] += dt;
                atSea(i, dt);
                float nx = dx[i] + driftX[i] * dt, ny = dy[i] + driftY[i] * dt;
                int cx = (int) (nx / Tile.SIZE / Nation.CELL), cy = (int) (ny / Tile.SIZE / Nation.CELL);
                if (!Sea.water(w.r.nation, cx, cy)) {
                    // aground: the dead aboard come ashore (some; the rest are lost in the surf)
                    aground(i, nx, ny);
                    return;
                }
                dx[i] = nx;
                dy[i] = ny;
                if (t[i] > w.c.rule("ferryAdrift", 900)) {
                    phase[i] = SUNK;
                    sunk++;
                    w.stats.civDeaths += people[i] + inf[i];
                    people[i] = inf[i] = cars[i] = dead[i] = 0;
                    w.news.headline("The ferry " + name(i) + " has sunk. There were no survivors.", dx[i], dy[i]);
                }
                return;
            }
            default:
        }
    }

    /** Whether settlement st has the dead or the known bitten in it. */
    private boolean dirty(int st) {
        if (st < 0 || st >= w.sec.idx.bySettlement.length) return false;
        for (int s : w.sec.idx.bySettlement[st]) if (w.sec.zIn[s] > 0) return true;
        return false;
    }

    private void queue(int i, int e, float dt) {
        int st = settlementAt(i, e), s = terminalSector(i, e);
        if (s < 0) return;
        int k = i * 2 + e, cap = capacity();
        int[] list = st >= 0 && st < w.sec.idx.bySettlement.length ? w.sec.idx.bySettlement[st] : new int[]{s};
        boolean flee = dirty(st) || order[i] == O_COMMANDEER && evacEnd[i] == e;
        // everyday: about half a sailing's worth comes down each dwell; fleeing: as many as can get there
        int want = flee ? cap * 3 : cap * 3 / 4;
        if (qPeople[k] + qInf[k] >= want || list.length == 0) return;
        int n = stoch((flee ? cap * 0.08f : cap * 0.6f / Math.max(1, 2 * (crossing(i) + dwell()))) * dt, i * 13L + e);
        for (int a = 0; a < 3 && n > 0; a++) {
            int src = list[Rng.hashInt(w.seed, w.tick + a, i * 7L + e, list.length)];
            if (!w.sec.sameLand(src, s)) continue;
            int m = Math.min(n, w.sec.popIn[src]);
            if (m <= 0) continue;
            // the hidden bitten among them, their share of the street (more when people flee: the bitten flee too)
            float share = w.sec.popIn[src] + w.sec.inf[src] > 0 ? w.sec.inf[src] / (w.sec.popIn[src] + w.sec.inf[src]) : 0;
            int b = Math.min((int) w.sec.inf[src], (int) Math.floor(m * share * (flee ? 2 : 1) + Rng.unit(w.seed, w.tick, i * 31L + e + a)));
            w.sec.idx.addPop(src, -m);
            if (b > 0) w.sec.inf[w.sec.touch(src)] -= b;
            qPeople[k] += m;
            qInf[k] += b;
            qCars[k] = Math.min(carCapacity() * 2, qCars[k] + stoch(m / 7f, i * 13L + e + 5));
            n -= m;
        }
    }

    private void board(int i, int e, float dt) {
        int k = i * 2 + e, cap = capacity();
        int room = cap - people[i] - inf[i];
        if (room <= 0) return;
        int n = Math.min(room, Math.max(1, (int) Math.ceil(cap * dt / Math.max(1, dwell() * 0.8f))));
        int all = qPeople[k] + qInf[k];
        if (all <= 0) return;
        n = Math.min(n, all);
        int b = (int) ((long) qInf[k] * n / all);
        qInf[k] -= b;
        qPeople[k] -= n - b;
        if (qPeople[k] < 0) {
            qInf[k] += qPeople[k];
            qPeople[k] = 0;
        }
        people[i] += n - b;
        inf[i] += b;
        int c = Math.min(qCars[k], Math.min(carCapacity() - cars[i], n / 8 + 1));
        if (c > 0) {
            qCars[k] -= c;
            cars[i] += c;
        }
    }

    /** At sea: the bitten aboard turn, the dead bite, and a ferry the dead have overrun is lost to her crew. */
    private void atSea(int i, float dt) {
        if (inf[i] > 0) {
            int turn = Math.min(inf[i], stoch(inf[i] * dt / w.c.rule("turnTime", 180) * 0.6f, i * 17L + 3));
            inf[i] -= turn;
            dead[i] += turn;
            w.stats.civTurned += turn;
            w.stats.zombiesMade += turn;
        }
        if (dead[i] > 0 && people[i] > 0) {
            int bite = Math.min(people[i], stoch(dead[i] * 0.04f * dt, i * 17L + 4));
            people[i] -= bite;
            inf[i] += bite;
            w.stats.infectedTotal += bite;
        }
        if (phase[i] == SAILING && dead[i] > 0 && dead[i] >= (people[i] + inf[i]) * 0.5f && dead[i] >= 10) {
            float[] p = position(i);
            overrun++;
            // close in, she comes in on her own (the dead aboard); far out, she drifts
            if (t[i] > crossing(i) * 0.7f) {
                w.news.headline("Radio silence from the ferry " + name(i) + ". She is still making for port.", p[0], p[1]);
                return;
            }
            phase[i] = DRIFTING;
            t[i] = 0;
            dx[i] = p[0];
            dy[i] = p[1];
            float a = Rng.unit(w.seed, i, overrun * 7L) * 6.283f;
            driftX[i] = (float) Math.cos(a) * 25;
            driftY[i] = (float) Math.sin(a) * 25;
            w.news.headline("Mayday from the ferry " + name(i) + ": the dead are loose aboard. She is drifting.", p[0], p[1]);
        }
    }

    /** A ferry adrift runs aground at (x, y): a few of the dead aboard come ashore, the rest are lost; the living get off. */
    private void aground(int i, float x, float y) {
        phase[i] = SUNK;
        sunk++;
        int s = sectorOfPx(x, y);
        if (s >= 0) {
            int ashore = (int) (dead[i] * w.c.rule("washAshore", 0.15f));
            if (ashore > 0) {
                w.sec.zIn[w.sec.touch(s)] += ashore;
                washedAshore += ashore;
                landed.set(s);
            }
            if (people[i] + inf[i] > 0) {
                w.sec.idx.addPop(s, people[i]);
                if (inf[i] > 0) {
                    w.sec.inf[w.sec.touch(s)] += inf[i];
                    landed.set(s);
                }
            }
            w.news.headline("The ferry " + name(i) + " has run aground. The dead are coming ashore.", x, y);
        }
        people[i] = inf[i] = cars[i] = dead[i] = 0;
        dx[i] = x;
        dy[i] = y;
    }

    /** A sailing of ferry i reaches its far side. */
    private void arrive(int i) {
        int to = 1 - end[i], from = end[i];
        sailings[i]++;
        int s = terminalSector(i, to);
        int src = settlementAt(i, from), dst = settlementAt(i, to);
        int n = people[i] + inf[i];
        carried[i] += n;
        if (s >= 0) {
            if (people[i] > 0) w.sec.idx.addPop(s, people[i]);
            if (inf[i] > 0) {
                w.sec.inf[w.sec.touch(s)] += inf[i];
                bitten[i] += inf[i];
                seeded += inf[i];
                landed.set(s);
            }
            if (dead[i] > 0) {
                // she comes in with the dead aboard
                w.sec.zIn[w.sec.touch(s)] += dead[i];
                landed.set(s);
                w.news.headline("The ferry from " + nameOf(src) + " has docked at " + nameOf(dst) + " full of the dead.", w.sec.cx(s), w.sec.cy(s));
            }
        }
        if (dirty(src) && n > cap10()) {
            refugees += n;
            if (refugees == n && dst >= 0) w.news.headline("Packed ferries are leaving " + nameOf(src) + " for " + nameOf(dst) + ".", w.sec.cx(Math.max(0, s)), w.sec.cy(Math.max(0, s)));
        }
        people[i] = inf[i] = dead[i] = cars[i] = 0;
        phase[i] = DOCKED;
        end[i] = to;
        t[i] = 0;
        inspected[i] = false;
    }

    private int cap10() {
        return capacity() / 10;
    }

    // ------------------------------------------------------------------ small boats

    private void boats(float dt) {
        Nation na = w.r.nation;
        float hour = w.hour();
        boolean day = hour > 5 && hour < 19;
        for (int k = 0; k < boats.size(); k++) {
            Boat b = boats.get(k);
            float[] mr = na.marinas.get(b.marina);
            int st = (int) mr[2];
            int home = sectorOfPx(mr[0], mr[1]);
            switch (b.state) {
                case B_BERTH: {
                    if (home >= 0 && dirty(st) && Rng.unit(w.seed, w.tick, k) < (b.kind == 0 ? 0.02f : 0.006f) * dt) {
                        flee(b, k, st);
                        break;
                    }
                    if (b.kind == 1 && day && !dirty(st) && Rng.unit(w.seed, w.tick / 20, k * 7L) < 0.01f * dt) {
                        // out to the fishing grounds and back
                        float[] p = fishingPath(b, k);
                        if (p != null) {
                            b.path = p;
                            b.d = 0;
                            b.state = B_FISHING;
                        }
                    }
                    break;
                }
                case B_FISHING:
                    b.d += b.speed * 0.6f * dt;
                    if (b.d >= Sea.length(b.path)) {
                        b.state = B_BERTH;
                        b.path = null;
                    }
                    break;
                case B_FLEEING: {
                    if (b.inf > 0) {
                        int turn = Math.min(b.inf, stoch(b.inf * dt / w.c.rule("turnTime", 180) * 0.6f, k * 19L + 1));
                        b.inf -= turn;
                        b.dead += turn;
                        w.stats.civTurned += turn;
                        w.stats.zombiesMade += turn;
                        if (b.dead > 0 && b.people > 0) {
                            int bite = Math.min(b.people, b.dead);
                            b.people -= bite;
                            b.inf += bite;
                            w.stats.infectedTotal += bite;
                        }
                    }
                    if (b.dead > 0 && b.dead >= b.people + b.inf) {
                        b.state = B_ADRIFT;
                        boatsLost++;
                        break;
                    }
                    float len = Sea.length(b.path);
                    float before = b.d;
                    b.d += b.speed * dt;
                    if (blockade && before < len * 0.4f && b.d >= len * 0.4f && b.dest >= 0 && !dirty((int) na.marinas.get(b.dest)[2])) {
                        // the coast guard turns them back
                        turnedBack++;
                        float[] p = Sea.at(b.path, b.d);
                        w.news.tally("turnback", "Coast guard: a boat from " + nameOf(st) + " is turned back|Coast guard: {n} more boats turned back", 1, 0, p[0], p[1], News.UNIT);
                        b.path = reverse(b.path);
                        b.d = len - b.d;
                        b.dest = -2; // (home again)
                        break;
                    }
                    if (b.d >= len) landBoat(b);
                    break;
                }
                case B_ADRIFT: {
                    b.d += b.speed * 0.1f * dt;
                    float[] p = Sea.at(b.path, b.d);
                    if (b.d >= Sea.length(b.path)) {
                        // washed up where it was going, a few of the dead with it
                        int s = landing(b.dest >= 0 ? b.dest : b.marina);
                        if (s >= 0 && b.dead > 0) {
                            int ashore = Math.max(1, (int) (b.dead * w.c.rule("washAshore", 0.15f)));
                            w.sec.zIn[w.sec.touch(s)] += ashore;
                            washedAshore += ashore;
                            landed.set(s);
                        }
                        if (s >= 0 && b.people + b.inf > 0) {
                            w.sec.idx.addPop(s, b.people);
                            if (b.inf > 0) {
                                w.sec.inf[w.sec.touch(s)] += b.inf;
                                landed.set(s);
                            }
                        }
                        b.people = b.inf = b.dead = 0;
                        b.state = B_GONE;
                    }
                    break;
                }
                default:
            }
        }
    }

    /** People take boat b from harbour st's town for the nearest harbour on other land. */
    private void flee(Boat b, int k, int st) {
        Nation na = w.r.nation;
        float[] mr = na.marinas.get(b.marina);
        int home = townSector(st);
        // the nearest harbours on other land, clean ones, the first the water reaches
        int best = -1;
        float[] p = null;
        boolean[] tried = new boolean[na.marinas.size()];
        for (int round = 0; round < 4 && p == null; round++) {
            best = -1;
            float bd = Float.MAX_VALUE;
            for (int m = 0; m < na.marinas.size(); m++) {
                float[] o = na.marinas.get(m);
                int s = townSector((int) o[2]);
                if (tried[m] || m == b.marina || s < 0 || w.sec.sameLand(home, s) || dirty((int) o[2])) continue;
                float d = (o[0] - mr[0]) * (o[0] - mr[0]) + (o[1] - mr[1]) * (o[1] - mr[1]);
                if (d < bd) {
                    bd = d;
                    best = m;
                }
            }
            if (best < 0) break;
            tried[best] = true;
            p = path(b.marina, best);
        }
        if (p == null) {
            b.state = B_GONE;
            return;
        }
        int[] list = w.sec.idx.bySettlement[st];
        int src = list.length > 0 ? list[Rng.hashInt(w.seed, w.tick, k, list.length)] : home;
        if (!w.sec.sameLand(src, home)) src = home;
        int n = Math.min(w.sec.popIn[src], 6 + Rng.hashInt(w.seed, w.tick, k * 3L, 8));
        float share = w.sec.popIn[src] + w.sec.inf[src] > 0 ? w.sec.inf[src] / (w.sec.popIn[src] + w.sec.inf[src]) : 0;
        int bi = Math.min((int) w.sec.inf[src], (int) Math.floor(n * share * 2 + Rng.unit(w.seed, w.tick, k * 5L)));
        if (n > 0) w.sec.idx.addPop(src, -n);
        if (bi > 0) w.sec.inf[w.sec.touch(src)] -= bi;
        b.people = n;
        b.inf = bi;
        b.path = p;
        b.d = 0;
        b.dest = best;
        b.state = B_FLEEING;
        boatsFled++;
        if (boatsFled == 1 || boatsFled % 25 == 0)
            w.news.headline("People are taking to the boats at " + nameOf(st) + ", making for " + nameOf((int) na.marinas.get(best)[2]) + ".", mr[0], mr[1]);
    }

    /** Where people from a boat come ashore at harbour m: the land by its berths, else the middle of its town. */
    private int landing(int m) {
        float[] o = w.r.nation.marinas.get(m);
        int s = sectorOfPx(o[0], o[1]);
        int town = townSector((int) o[2]);
        if (s >= 0 && w.sec.land[s] >= 0 && w.sec.sameLand(s, town)) return s;
        return town;
    }

    /** The sector at the middle of settlement st (a harbour's own pier is over the water). */
    private int townSector(int st) {
        Region.Settlement s = w.r.settlements.get(st);
        return sectorOfPx(s.cx * 16f, s.cy * 16f);
    }

    private void landBoat(Boat b) {
        Nation na = w.r.nation;
        float[] o = b.dest == -2 ? na.marinas.get(b.marina) : na.marinas.get(b.dest);
        int s = landing(b.dest == -2 ? b.marina : b.dest);
        if (s >= 0) {
            if (b.people > 0) w.sec.idx.addPop(s, b.people);
            refugees += b.dest == -2 ? 0 : b.people + b.inf;
            if (b.inf > 0) {
                w.sec.inf[w.sec.touch(s)] += b.inf;
                seeded += b.inf;
                landed.set(s);
            }
            if (b.dead > 0) {
                w.sec.zIn[w.sec.touch(s)] += b.dead;
                landed.set(s);
            }
        }
        b.people = b.inf = b.dead = 0;
        b.state = B_GONE;
    }

    /** Harbour a to harbour b over the water (worked out once a pair). */
    private float[] path(int a, int b) {
        long key = (long) a << 32 | b;
        if (paths.containsKey(key)) return paths.get(key);
        float[] ma = w.r.nation.marinas.get(a), mb = w.r.nation.marinas.get(b);
        float[] p = Sea.route(w.r.nation, ma[0], ma[1], mb[0], mb[1]);
        paths.put(key, p);
        return p;
    }

    /** A fishing trip: out to a spot of open water within a few km and back. */
    private float[] fishingPath(Boat b, int k) {
        long key = -1 - k;
        if (paths.containsKey(key)) return paths.get(key);
        Nation na = w.r.nation;
        float[] mr = na.marinas.get(b.marina);
        byte[] sh = Sea.shore(na);
        int cx = (int) (mr[0] / Tile.SIZE / Nation.CELL), cy = (int) (mr[1] / Tile.SIZE / Nation.CELL);
        float[] out = null;
        for (int a = 0; a < 12 && out == null; a++) {
            double ang = Rng.unit(w.seed, k, 0xF15 + a) * 6.283;
            int r = 8 + Rng.hashInt(w.seed, k, 0xF16 + a, 14);
            int x = cx + (int) (Math.cos(ang) * r), y = cy + (int) (Math.sin(ang) * r);
            if (!Sea.water(na, x, y) || sh[y * na.cw + x] < 3) continue;
            float px = (x + 0.5f) * Nation.CELL * Tile.SIZE, py = (y + 0.5f) * Nation.CELL * Tile.SIZE;
            float[] go = Sea.route(na, mr[0], mr[1], px, py);
            if (go == null) continue;
            float[] back = reverse(go);
            out = new float[go.length + back.length - 2];
            System.arraycopy(go, 0, out, 0, go.length);
            System.arraycopy(back, 2, out, go.length, back.length - 2);
        }
        paths.put(key, out);
        return out;
    }

    private static float[] reverse(float[] p) {
        float[] r = new float[p.length];
        for (int i = 0; i < p.length; i += 2) {
            r[p.length - 2 - i] = p[i];
            r[p.length - 1 - i] = p[i + 1];
        }
        return r;
    }

    /** Where small boat b is: {x, y, heading x, heading y}, or null at its berth. */
    public float[] boatAt(Boat b) {
        Nation na = w.r.nation;
        if (b.state == B_BERTH || b.state == B_GONE || b.path == null) {
            if (b.state == B_GONE && b.dest >= 0) return null;
            float[] mr = na.marinas.get(b.marina);
            int k = boats.indexOf(b);
            return new float[]{mr[0] + ((k % 6) - 2.5f) * 46, mr[1] + ((k / 6) % 2) * 60, 0, 1};
        }
        float frac = w.strategic ? 0 : (w.tick % 20) / 20f;
        float sp = b.state == B_FISHING ? b.speed * 0.6f : b.state == B_ADRIFT ? b.speed * 0.1f : b.speed;
        return Sea.at(b.path, b.d + sp * frac);
    }

    // ------------------------------------------------------------------ the coast guard

    private void cutters(float dt) {
        for (int k = 0; k < cutters.size(); k++) {
            float[] c = cutters.get(k);
            int i = (int) c[4];
            float[] r = route(i);
            float len = Sea.length(r);
            // on patrol: up and down the middle of the crossing; under a blockade, holding station across it
            c[5] += dt * (blockade ? 0.2f : 1);
            float u = 0.5f + 0.25f * (float) Math.sin(c[5] * 160 / Math.max(1, len) * 6.283f / 2);
            float[] p = Sea.at(r, len * u);
            float[] q = Sea.at(r, len * u + 30);
            c[0] = p[0];
            c[1] = p[1];
            c[2] = q[0] - p[0];
            c[3] = q[1] - p[1];
        }
    }

    private int stoch(float x, long salt) {
        int n = (int) x;
        if (Rng.unit(w.seed, w.tick, salt) < x - n) n++;
        return n;
    }

    // ------------------------------------------------------------------ drawing and the report

    @Override
    public void draw(Gfx g, Camera cam, WorldView view) {
        BoatPainter.draw(g, cam, view, this);
    }

    /** A line for the report: what the boats did. */
    public String story() {
        if (refugees == 0 && overrun == 0) return null;
        return "The boats took " + News.num(refugees) + " people away from the dead" + (seeded > 0 ? ", and " + News.num(seeded) + " of the hidden bitten with them" : "")
                + (overrun > 0 ? "; the dead overran " + overrun + " ferr" + (overrun == 1 ? "y" : "ies") + " at sea" : "")
                + (allClosed() ? " before they were stopped." : ".");
    }

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(-2); // (this layout; an older save starts with the ferry count)
        int n = fs.size();
        o.writeInt(n);
        for (int i = 0; i < n; i++) {
            o.writeBoolean(closed[i]);
            o.writeByte(phase[i]);
            o.writeByte(end[i]);
            o.writeFloat(t[i]);
            o.writeInt(people[i]);
            o.writeInt(cars[i]);
            o.writeInt(inf[i]);
            o.writeInt(dead[i]);
            for (int e = 0; e < 2; e++) {
                o.writeInt(qPeople[i * 2 + e]);
                o.writeInt(qCars[i * 2 + e]);
                o.writeInt(qInf[i * 2 + e]);
            }
            o.writeByte(order[i]);
            o.writeByte(evacEnd[i]);
            o.writeBoolean(inspected[i]);
            o.writeInt(reroute[i]);
            o.writeFloat(dx[i]);
            o.writeFloat(dy[i]);
            o.writeFloat(driftX[i]);
            o.writeFloat(driftY[i]);
            o.writeInt(sailings[i]);
            o.writeInt(carried[i]);
            o.writeInt(bitten[i]);
        }
        o.writeInt(boats.size());
        for (Boat b : boats) {
            o.writeByte(b.state);
            o.writeInt(b.people);
            o.writeInt(b.inf);
            o.writeInt(b.dead);
            o.writeInt(b.dest);
            o.writeFloat(b.d);
            o.writeBoolean(b.path != null);
        }
        o.writeBoolean(blockade);
        for (int v : new int[]{refugees, seeded, overrun, sunk, turnedBack, boatsFled, boatsLost, washedAshore}) o.writeInt(v);
        o.writeInt(landed.cardinality());
        for (int s = landed.nextSetBit(0); s >= 0; s = landed.nextSetBit(s + 1)) o.writeInt(s);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n >= 0) {
            // an older save: closed, seconds into the crossing, counts
            for (int i = 0; i < n; i++) {
                boolean c = in.readBoolean();
                in.readFloat();
                int s = in.readInt(), ca = in.readInt(), b = in.readInt();
                if (i >= closed.length) continue;
                closed[i] = c;
                sailings[i] = s;
                carried[i] = ca;
                bitten[i] = b;
            }
            refugees = in.readInt();
            seeded = in.readInt();
            return;
        }
        n = in.readInt();
        for (int i = 0; i < n; i++) {
            boolean c = in.readBoolean();
            int ph = in.readByte(), en = in.readByte();
            float tt = in.readFloat();
            int pe = in.readInt(), ca = in.readInt(), inn = in.readInt(), de = in.readInt();
            int[] q = new int[6];
            for (int k = 0; k < 6; k++) q[k] = in.readInt();
            int or = in.readByte(), ev = in.readByte();
            boolean insp = in.readBoolean();
            int rr = in.readInt();
            float a = in.readFloat(), b = in.readFloat(), cx = in.readFloat(), cy = in.readFloat();
            int sa = in.readInt(), cr = in.readInt(), bi = in.readInt();
            if (i >= closed.length) continue;
            closed[i] = c;
            phase[i] = ph;
            end[i] = en;
            t[i] = tt;
            people[i] = pe;
            cars[i] = ca;
            inf[i] = inn;
            dead[i] = de;
            for (int e = 0; e < 2; e++) {
                qPeople[i * 2 + e] = q[e * 3];
                qCars[i * 2 + e] = q[e * 3 + 1];
                qInf[i * 2 + e] = q[e * 3 + 2];
            }
            order[i] = or;
            evacEnd[i] = ev;
            inspected[i] = insp;
            if (rr >= 0 && rr < closed.length) {
                float[] ra = routes.get(i), rb = routes.get(rr);
                alt[i] = Sea.route(w.r.nation, ra[0], ra[1], rb[rb.length - 2], rb[rb.length - 1]);
                reroute[i] = alt[i] != null ? rr : -1;
            }
            dx[i] = a;
            dy[i] = b;
            driftX[i] = cx;
            driftY[i] = cy;
            sailings[i] = sa;
            carried[i] = cr;
            bitten[i] = bi;
        }
        int nb = in.readInt();
        for (int k = 0; k < nb; k++) {
            int st = in.readByte();
            int pe = in.readInt(), inn = in.readInt(), de = in.readInt(), dest = in.readInt();
            float d = in.readFloat();
            boolean hasPath = in.readBoolean();
            if (k >= boats.size()) continue;
            Boat b = boats.get(k);
            b.state = st;
            b.people = pe;
            b.inf = inn;
            b.dead = de;
            b.dest = dest;
            b.d = d;
            if (hasPath) {
                if (st == B_FISHING) b.path = fishingPath(b, k);
                else if (dest >= 0) b.path = path(b.marina, dest);
                else if (dest == -2) {
                    b.path = null;
                    b.state = B_BERTH;
                }
                if (b.path == null) b.state = B_BERTH;
            }
        }
        blockade = in.readBoolean();
        refugees = in.readInt();
        seeded = in.readInt();
        overrun = in.readInt();
        sunk = in.readInt();
        turnedBack = in.readInt();
        boatsFled = in.readInt();
        boatsLost = in.readInt();
        washedAshore = in.readInt();
        int nl = in.readInt();
        for (int k = 0; k < nl; k++) landed.set(in.readInt());
    }
}
