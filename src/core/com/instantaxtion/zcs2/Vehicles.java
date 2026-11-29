package com.instantaxtion.zcs2;

import java.util.Arrays;

/**
 * Every vehicle and aircraft. Ground vehicles drive on the road graph (routes are junction lists, followed by
 * steering at a point a little ahead in their lane), queue behind each other, run the dead down, and get mobbed
 * when they stop among them. Aircraft fly straight, orbit over a fight, and come home to rearm.
 */
public final class Vehicles implements ActiveSet.Paged {
    public static final byte V_NONE = 0, V_PARKED = 1, V_DRIVE = 2, V_ARRIVED = 3, V_WRECK = 4, V_FLY = 5, V_ORBIT = 6,
            V_RTB = 7, V_STRIKE = 8, V_PARKING = 9, V_PULLIN = 10;
    /** A boat or train under way, or an attack jet on its run: Fleet moves it. */
    public static final byte V_SPECIAL = 11;
    public static final String[] STATE_NAMES = {"", "Parked", "Driving", "On scene", "Wrecked", "Flying", "Over the fight",
            "Returning", "Strike run", "Parking", "Pulling in", "Under way"};
    public static final byte R_SQUAD = 0, R_PATROL = 1, R_SUPPLY = 2, R_AIR = 3, R_STRIKE = 4, R_TRANSPORT = 5;
    /** The city's own traffic, parked cars and buses (Life): drawn from the counts near the camera, folded back away from it. */
    public static final byte R_LIFE = 6;

    private final World w;
    public int top;
    public float[] x = new float[64], y = new float[64], head = new float[64], spd = new float[64], hp = new float[64],
            destX = new float[64], destY = new float[64], homeX = new float[64], homeY = new float[64], fuel = new float[64],
            stuck = new float[64], wpnT = new float[64], wpn2T = new float[64], timer = new float[64], mobT = new float[64],
            seg = new float[64], orbitA = new float[64], ghost = new float[64], alt = new float[64];
    /** Where a vehicle is pulling in to (a place at the kerb), and how long it has waited for room to move. */
    public float[] slotX = new float[64], slotY = new float[64], slotH = new float[64], wait = new float[64];
    public short[] type = new short[64], kills = new short[64];
    public byte[] state = new byte[64], role = new byte[64];
    public int[] squad = new int[64], home = new int[64], ri = new int[64], crewN = new int[64], ammo = new int[64],
            cargo = new int[64], uid = new int[64], target = new int[64];
    public int[][] route = new int[64][], crew = new int[64][];
    public boolean[] siren = new boolean[64], returning = new boolean[64];
    /** Where each vehicle's gun last pointed (radians, world) and when (World.time): for drawing turrets only, not saved. */
    public float[] aim = new float[64], aimT = new float[64];
    private int nextUid = 1;

    // a grid for "which vehicle is near here", kept per active page (ActiveSet) as Spatial's is: 8x8 cells a page,
    // plus the row and column past the map's last page; gcell(cx, cy) finds a cell (0 is the empty one)
    private static final int GC = 128, GPS = ActiveSet.PX / GC;
    private final int gw;
    private int[] gStart, gList = new int[64], gEnd, gTouched = new int[64];
    private int gTouchedN;
    private final int[] slotOf;
    private final int gpw, gex, gey, gedgeW, gOff;
    private final boolean gdense;
    /** Ground vehicles in transit move at this speed along their routes (25 km/h, px/s; a content rule in P9). */
    static final float TRANSIT_SPEED = 1667f;
    /** Vehicle-steps spent in transit so far (for tests and probes). */
    public long transitSteps;
    /** Times a driving vehicle gave up waiting for room and stopped where it was, and squeezed past something (for probes). */
    public int giveUps, ghosts;
    /** Why each driving vehicle last went slow (probes only, not saved): 0 free, 1 queueing, 2 blocked, 3 the dead, 4 a wall, 5 a corner; whyO the other vehicle. */
    public byte[] why = new byte[64];
    public int[] whyO = new int[64];
    /**
     * Content rule trafficRules (0 is the driving before it, exactly): junction boxes at acute junctions and those a
     * traffic officer holds, footprints that touch never holding each other up, a turn that would swing the tail into
     * someone made straight on, the room a car ahead makes only as fast as it moves away, and the city's drivers
     * giving up after half a minute in a jam.
     */
    final boolean rulesOn;
    /** Ground vehicles per 512 px sector: a small table that answers "no car near here" for most of the dead. */
    private final int[] secCars;

    Vehicles(World w) {
        this.w = w;
        if (w.r.W != w.r.H) throw new IllegalStateException("the vehicle grid assumes a square map");
        gw = w.r.px() / GC + 1;
        secCars = new int[w.r.secW * w.r.secH];
        rulesOn = w.rule("trafficRules", 0) > 0;
        ActiveSet act = w.act;
        slotOf = act.slotOf;
        gpw = act.pw;
        gdense = !act.sparse;
        gex = Math.min(gw, act.pw * GPS);
        gey = Math.min(gw, act.ph * GPS);
        gedgeW = gw - gex;
        gOff = 1 + gedgeW * gw + (gw - gey) * gex;
        act.register(this);
    }

    static final String OFF = System.getProperty("zcs.off", "");

    boolean on(String f) {
        return rulesOn && !OFF.contains(f);
    }

    @Override
    public void slotsGrown(int cap) {
        // every page active, always (today's maps): the old grid, row by row (1 + cy * gw + cx), never paged
        int n = gdense ? 1 + gw * gw : gOff + cap * GPS * GPS;
        gStart = gStart == null ? new int[n] : Arrays.copyOf(gStart, n);
        gEnd = gEnd == null ? new int[n] : Arrays.copyOf(gEnd, n);
    }

    @Override
    public void slotAssigned(int s, int p) {
        if (gdense) return;
        int a = gOff + s * GPS * GPS;
        Arrays.fill(gStart, a, a + GPS * GPS, 0);
        Arrays.fill(gEnd, a, a + GPS * GPS, 0);
    }

    /** Grid cell (cx, cy): an index into gStart / gEnd (0, always empty, off the grid or on a page that isn't active). */
    private int gcell(int cx, int cy) {
        if (cx < 0 || cy < 0 || cx >= gw || cy >= gw) return 0;
        if (gdense) return 1 + cy * gw + cx;
        if (cx < gex && cy < gey) {
            int s = slotOf[(cy >> 3) * gpw + (cx >> 3)];
            return s < 0 ? 0 : gOff + (s << 6 | (cy & 7) << 3 | (cx & 7));
        }
        if (cx >= gex) return 1 + (cx - gex) * gw + cy;
        if (cy >= gey) return 1 + gedgeW * gw + (cy - gey) * gex + cx;
        int s = gdense ? (cy >> 3) * gpw + (cx >> 3) : slotOf[(cy >> 3) * gpw + (cx >> 3)];
        return s < 0 ? 0 : gOff + (s << 6 | (cy & 7) << 3 | (cx & 7));
    }

    public Content.VType type(int v) {
        return w.c.vtypes.get(type[v]);
    }

    public int add(Content.VType t, float px, float py, float heading, int homeFacility) {
        int v = -1;
        for (int i = 0; i < top; i++) if (state[i] == V_NONE) { v = i; break; }
        if (v < 0) {
            if (top == x.length) grow(top * 2);
            v = top++;
        }
        x[v] = px;
        y[v] = py;
        head[v] = heading;
        spd[v] = 0;
        hp[v] = t.hp;
        type[v] = (short) t.index;
        state[v] = t.flies ? V_PARKED : V_PARKED;
        role[v] = R_SQUAD;
        squad[v] = -1;
        home[v] = homeFacility;
        homeX[v] = px;
        homeY[v] = py;
        route[v] = null;
        ri[v] = 0;
        seg[v] = 0;
        crew[v] = new int[Math.max(1, t.seats)];
        crewN[v] = 0;
        fuel[v] = 1;
        stuck[v] = wpnT[v] = wpn2T[v] = timer[v] = mobT[v] = ghost[v] = 0;
        alt[v] = 0;
        ammo[v] = t.weapon != null ? t.weapon.ammo : 0;
        kills[v] = 0;
        // police cars and army trucks carry a couple of spare loads of ammunition for their squad
        cargo[v] = t.seats > 0 && !t.flies && ("police".equals(t.faction) || "army".equals(t.faction)) ? 2 : 0;
        target[v] = -1;
        siren[v] = false;
        returning[v] = false;
        uid[v] = nextUid++;
        slotX[v] = slotY[v] = slotH[v] = wait[v] = 0;
        // a car or truck put down where another already stands moves along the kerb to a free place
        if (onRoad(v) && !freeAt(v, px, py, heading, 2)) {
            int n = w.r.roads.nearestNode(px, py, 300);
            // the kerbs round the junction; when a crowded yard (a formation sending out a dozen squads at once) has
            // filled those, the streets further out: never on top of another vehicle
            if (n >= 0 && (findSlot(v, n, px, py, 400) || findSlot(v, n, px, py, 1500, 8))) {
                x[v] = homeX[v] = slotX[v];
                y[v] = homeY[v] = slotY[v];
                head[v] = slotH[v];
            }
        }
        return v;
    }

    /**
     * Life's vehicles: put down exactly at (px, py) with no search for a free place (Life has made sure there is room),
     * as the city's own (R_LIFE).
     */
    int addLife(Content.VType t, float px, float py, float heading) {
        int v = -1;
        for (int i = 0; i < top; i++) if (state[i] == V_NONE) { v = i; break; }
        if (v < 0) {
            if (top == x.length) grow(top * 2);
            v = top++;
        }
        x[v] = px;
        y[v] = py;
        head[v] = heading;
        spd[v] = 0;
        hp[v] = t.hp;
        type[v] = (short) t.index;
        state[v] = V_PARKED;
        role[v] = R_LIFE;
        squad[v] = -1;
        home[v] = -1;
        homeX[v] = px;
        homeY[v] = py;
        route[v] = null;
        ri[v] = 0;
        seg[v] = 0;
        if (crew[v] == null || crew[v].length < Math.max(1, t.seats)) crew[v] = new int[Math.max(1, t.seats)];
        crewN[v] = 0;
        fuel[v] = 1;
        stuck[v] = wpnT[v] = wpn2T[v] = timer[v] = mobT[v] = ghost[v] = 0;
        alt[v] = 0;
        ammo[v] = 0;
        kills[v] = 0;
        cargo[v] = 0;
        target[v] = -1;
        siren[v] = false;
        returning[v] = false;
        uid[v] = nextUid++;
        slotX[v] = slotY[v] = slotH[v] = wait[v] = 0;
        return v;
    }

    /** Is the footprint (half sizes hl, hw) at (px, py) facing h clear of every road vehicle in the grid (as of the last step)? */
    boolean clearAt(float px, float py, float h, float hl, float hw) {
        int cx = (int) (px / GC), cy = (int) (py / GC);
        for (int yy = cy - 1; yy <= cy + 1; yy++)
            for (int xx = cx - 1; xx <= cx + 1; xx++) {
                int c = gcell(xx, yy);
                for (int j = gStart[c]; j < gEnd[c]; j++) {
                    int o = gList[j];
                    if (!onRoad(o)) continue;
                    Content.VType to = type(o);
                    if (boxesOverlap(px, py, h, hl, hw, x[o], y[o], head[o], to.length * 0.5f, to.width * 0.5f)) return false;
                }
            }
        return true;
    }

    private void grow(int n) {
        x = Arrays.copyOf(x, n); y = Arrays.copyOf(y, n); head = Arrays.copyOf(head, n); spd = Arrays.copyOf(spd, n);
        hp = Arrays.copyOf(hp, n); destX = Arrays.copyOf(destX, n); destY = Arrays.copyOf(destY, n);
        homeX = Arrays.copyOf(homeX, n); homeY = Arrays.copyOf(homeY, n); fuel = Arrays.copyOf(fuel, n);
        stuck = Arrays.copyOf(stuck, n); wpnT = Arrays.copyOf(wpnT, n); wpn2T = Arrays.copyOf(wpn2T, n);
        timer = Arrays.copyOf(timer, n); mobT = Arrays.copyOf(mobT, n); seg = Arrays.copyOf(seg, n);
        orbitA = Arrays.copyOf(orbitA, n); ghost = Arrays.copyOf(ghost, n); alt = Arrays.copyOf(alt, n);
        slotX = Arrays.copyOf(slotX, n); slotY = Arrays.copyOf(slotY, n); slotH = Arrays.copyOf(slotH, n); wait = Arrays.copyOf(wait, n);
        type = Arrays.copyOf(type, n); kills = Arrays.copyOf(kills, n); state = Arrays.copyOf(state, n);
        role = Arrays.copyOf(role, n); squad = Arrays.copyOf(squad, n); home = Arrays.copyOf(home, n);
        ri = Arrays.copyOf(ri, n); crewN = Arrays.copyOf(crewN, n); ammo = Arrays.copyOf(ammo, n);
        cargo = Arrays.copyOf(cargo, n); uid = Arrays.copyOf(uid, n); target = Arrays.copyOf(target, n);
        route = Arrays.copyOf(route, n); crew = Arrays.copyOf(crew, n); siren = Arrays.copyOf(siren, n);
        returning = Arrays.copyOf(returning, n); aim = Arrays.copyOf(aim, n); aimT = Arrays.copyOf(aimT, n);
        why = Arrays.copyOf(why, n); whyO = Arrays.copyOf(whyO, n);
    }

    void ensure(int n) {
        if (n > x.length) grow(n);
    }

    public int nextUid() {
        return nextUid;
    }

    public void setNextUid(int u) {
        nextUid = u;
    }

    // ------------------------------------------------------------------ queries used by squads and the AI

    public boolean usable(int v) {
        return v >= 0 && state[v] != V_NONE && state[v] != V_WRECK && hp[v] > 0;
    }

    public boolean arrived(int v) {
        return state[v] == V_ARRIVED || (state[v] == V_PARKED && route[v] == null && !type(v).flies && crewN[v] > 0 && timer[v] > 0.5f);
    }

    public boolean mobbed(int v) {
        return mobT[v] > 2.5f;
    }

    public boolean flying(int v) {
        return state[v] == V_FLY || state[v] == V_ORBIT || state[v] == V_RTB || state[v] == V_STRIKE || state[v] == V_SPECIAL && type(v).flies;
    }

    /** The nearest vehicle within rad (read-only; safe in the parallel phase). */
    public int near(float px, float py, float rad) {
        if (gTouchedN == 0) return -1;
        // any car in the sectors this search could reach? (cells are 128 px, the search covers one cell round)
        float cs = w.r.sect * Tile.SIZE;
        int sw = w.r.secW, sh = w.r.secH;
        int sx0 = Math.max(0, (int) (((int) (px / GC) - 1) * GC / cs)), sx1 = Math.min(sw - 1, (int) (((int) (px / GC) + 2) * GC / cs));
        int sy0 = Math.max(0, (int) (((int) (py / GC) - 1) * GC / cs)), sy1 = Math.min(sh - 1, (int) (((int) (py / GC) + 2) * GC / cs));
        boolean any = false;
        for (int sy = sy0; sy <= sy1 && !any; sy++)
            for (int sx = sx0; sx <= sx1; sx++)
                if (secCars[sy * sw + sx] > 0) {
                    any = true;
                    break;
                }
        if (!any) return -1;
        int cx = (int) (px / GC), cy = (int) (py / GC);
        int best = -1;
        float bd = rad * rad;
        for (int yy = cy - 1; yy <= cy + 1; yy++)
            for (int xx = cx - 1; xx <= cx + 1; xx++) {
                int c = gcell(xx, yy);
                for (int j = gStart[c]; j < gEnd[c]; j++) {
                    int v = gList[j];
                    float dx = x[v] - px, dy = y[v] - py, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        best = v;
                    }
                }
            }
        return best;
    }

    // ------------------------------------------------------------------ crews

    public boolean board(int v, int ent) {
        Ents e = w.e;
        if (!usable(v) || e.loc[ent] != Ents.FREE) return false;
        Content.VType t = type(v);
        if (crewN[v] >= t.seats) return false;
        e.board(ent, v);
        crew[v][crewN[v]++] = ent;
        return true;
    }

    /** Everyone aboard gets out round the vehicle. */
    public void alightAll(int v) {
        Ents e = w.e;
        for (int k = 0; k < crewN[v]; k++) {
            int m = crew[v][k];
            float[] p = outSpot(v, k);
            e.alight(m, p[0], p[1]);
        }
        crewN[v] = 0;
    }

    private float[] outSpot(int v, int k) {
        // (off a boat or a train: the shore or platform may be a little further off)
        int tries = type(v).boat || type(v).rail ? 40 : 10;
        for (int a = 0; a < tries; a++) {
            float ang = head[v] + 1.57f + (a + k) * 0.9f;
            float rad = 14 + (k % 4) * 4 + a * 3;
            float px = x[v] + (float) Math.cos(ang) * rad, py = y[v] + (float) Math.sin(ang) * rad;
            if (w.r.walkablePx(px, py)) return new float[]{px, py};
        }
        // nowhere open beside it: the road it's on
        float px = x[v], py = y[v];
        if (!w.r.walkablePx(px, py) && route[v] != null) {
            px = w.r.roads.nx[route[v][Math.min(ri[v], route[v].length - 1)]];
            py = w.r.roads.ny[route[v][Math.min(ri[v], route[v].length - 1)]];
        }
        return new float[]{px, py};
    }

    /** One crew member died aboard. */
    void dropCrew(int v, int ent) {
        for (int k = 0; k < crewN[v]; k++)
            if (crew[v][k] == ent) {
                crew[v][k] = crew[v][--crewN[v]];
                return;
            }
    }

    /** The squad is gone: the vehicle is left where it is (and towed back to its pool later). */
    public void release(int v) {
        squad[v] = -1;
        if (!usable(v)) return;
        if (crewN[v] > 0) alightAll(v);
        if (type(v).flies) {
            goHome(v);
            return;
        }
        state[v] = V_ARRIVED;
        route[v] = null;
        spd[v] = 0;
        siren[v] = false;
        timer[v] = 0;
    }

    /** Back into its home's pool of vehicles (off the map). */
    void toPool(int v) {
        if (home[v] >= 0 && home[v] < w.r.facilities.size() && usable(v)) {
            Region.Facility f = w.r.facilities.get(home[v]);
            if (f.vpool != null && type[v] < f.vpool.length) f.vpool[type[v]]++;
        }
        if (squad[v] >= 0 && squad[v] < w.sq.list.size()) {
            Squads.Squad s = w.sq.get(squad[v]);
            if (s.vehicle == v) s.vehicle = -1;
        }
        if (crewN[v] > 0) alightAll(v);
        squad[v] = -1;
        route[v] = null;
        state[v] = V_NONE;
    }

    /** A squad's car or truck with nobody in it and no squad that still means to use it. */
    private boolean abandoned(int v) {
        if (crewN[v] > 0 || role[v] != R_SQUAD) return false;
        Content.VType t = type(v);
        if (t.flies || t.tracked || t.seats == 0 || t.boat || t.rail || !"police".equals(t.faction) && !"army".equals(t.faction)) return false;
        if (squad[v] < 0 || squad[v] >= w.sq.list.size()) return true;
        Squads.Squad s = w.sq.get(squad[v]);
        return !s.alive || s.vehicle != v;
    }

    /** Stops (nobody left aboard to drive on): at the kerb close by if there is room, else where it is. */
    public void halt(int v) {
        if (state[v] == V_DRIVE || state[v] == V_PARKING) {
            state[v] = V_ARRIVED;
            route[v] = null;
            spd[v] = 0;
            siren[v] = false;
            timer[v] = 0;
            // not in the middle of the road: to the kerb if there's a place close by
            if (onRoad(v)) {
                int n = w.r.roads.nearestNode(x[v], y[v], 300);
                if (n >= 0 && findSlot(v, n, x[v], y[v], 90)) state[v] = V_PULLIN;
            }
        }
    }

    /**
     * An army truck put down at its formation's yard: into the vehicle park, a place at the kerb in a column along the
     * streets near the yard (never the middle of the junction it was put down on); that place is its home, where it
     * comes back to after dropping its squad.
     */
    public void stage(int v) {
        if (!onRoad(v)) return;
        int n = w.r.roads.nearestNode(x[v], y[v], 300);
        if (n < 0) return;
        if (findSlot(v, n, x[v], y[v], 400) || findSlot(v, n, x[v], y[v], 1500, 8)) {
            x[v] = homeX[v] = slotX[v];
            y[v] = homeY[v] = slotY[v];
            head[v] = slotH[v];
        }
    }

    /** Is v a soft-skinned army truck (no gun of its own), the kind that drops its squad and goes back to the park? */
    public boolean parkTruck(int v) {
        if (!usable(v)) return false;
        Content.VType t = type(v);
        return !t.flies && !t.tracked && t.weapon == null && t.seats > 0 && "army".equals(t.faction) && onRoad(v);
    }

    public void goHome(int v) {
        returning[v] = true;
        siren[v] = false;
        if (type(v).flies) {
            destX[v] = homeX[v];
            destY[v] = homeY[v];
            if (state[v] != V_PARKED) state[v] = V_RTB;
            return;
        }
        if (!driveTo(v, homeX[v], homeY[v], 0)) state[v] = V_PARKED;
    }

    public void refuel(int v, int facility) {
        if (w.strat.fuelOk(facility)) fuel[v] = 1;
    }

    /** Sends a vehicle by road (or air) to near (tx, ty), stopping stopShort px before it. */
    public boolean driveTo(int v, float tx, float ty, float stopShort) {
        Content.VType t = type(v);
        if (!usable(v)) return false;
        returning[v] = false;
        if (t.flies) {
            destX[v] = tx;
            destY[v] = ty;
            state[v] = V_FLY;
            timer[v] = 0;
            return true;
        }
        // a boat goes by water and a train by rail (Fleet)
        if (t.boat || t.rail) return w.fleet.goTo(v, tx, ty);
        if (fuel[v] <= 0.02f) return false;
        RoadGraph g = w.r.roads;
        int a = g.nearestNode(x[v], y[v], 1200);
        // aim for a junction short of the target, on the side we come from
        float dx = x[v] - tx, dy = y[v] - ty, dl = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
        float ax = tx, ay = ty;
        if (stopShort > 0 && dl > stopShort) {
            ax = tx + dx / dl * stopShort;
            ay = ty + dy / dl * stopShort;
        }
        int b = g.nearestNode(ax, ay, 1600);
        if (a < 0 || b < 0) return false;
        int[] rt = g.route(a, b);
        if (rt == null) return false;
        route[v] = rt;
        ri[v] = 0;
        seg[v] = 0;
        destX[v] = tx;
        destY[v] = ty;
        state[v] = V_DRIVE;
        siren[v] = t.siren && squad[v] >= 0;
        stuck[v] = 0;
        timer[v] = 0;
        return true;
    }

    /** A patrol car reached its spot: on to another one in its town. */
    public void patrolOn(int v) {
        // one of the patrols Life sent out to be seen: round its own district
        if (w.life.patrolOn(v)) return;
        RoadGraph g = w.r.roads;
        int homeSet = home[v] >= 0 ? w.r.facilities.get(home[v]).settlement : -1;
        // (a national map: picked from the town's own junctions, not a whole country's)
        int own = w.r.nation != null ? g.nodesOfCount(homeSet) : 0;
        for (int a = 0; a < 12; a++) {
            int n = own > 0 ? g.nodeOf(homeSet, Rng.hashInt(w.seed, uid[v] * 977L + w.tick, a, own)) : Rng.hashInt(w.seed, uid[v] * 977L + w.tick, a, g.nodeCount);
            if (g.nset[n] == homeSet && g.nodeLive(n)) {
                if (driveTo(v, g.nx[n], g.ny[n], 0)) {
                    siren[v] = false;
                    return;
                }
            }
        }
        state[v] = V_ARRIVED;
    }

    // ------------------------------------------------------------------ harm

    void claw(int v, int zombie) {
        if (!usable(v)) return;
        Content.VType t = type(v);
        hp[v] -= w.ztypeOf(zombie).bite * 0.35f * (1 - t.armor);
        if (hp[v] <= 0) wreck(v);
        // a broken window: someone inside gets dragged out
        else if (t.armor < 0.3f && crewN[v] > 0 && hp[v] < t.hp * 0.35f && w.rng.chance(0.05f)) {
            int m = crew[v][--crewN[v]];
            w.e.alight(m, w.e.x[zombie] + 4, w.e.y[zombie] + 4);
        }
    }

    /**
     * Pushed bodily up to dist px along (ux, uy) (one of the big dead shoving it): it goes a little at a time and
     * stops at the first vehicle (wrecks included) or wall in the way, so it never ends up on top of anything. A wreck
     * doesn't move at all: it stays where it burned out, an obstacle the others park round.
     */
    void shove(int v, float ux, float uy, float dist) {
        if (state[v] == V_WRECK || state[v] == V_NONE || flying(v)) return;
        float m = w.r.px();
        for (float done = 0; done < dist - 0.01f; ) {
            float s = Math.min(2, dist - done);
            float nx = x[v] + ux * s, ny = y[v] + uy * s;
            if (nx <= 1 || ny <= 1 || nx >= m - 1 || ny >= m - 1 || !w.r.walkablePx(nx, ny)) break;
            if (onRoad(v) && !roomFor(v, nx, ny, head[v])) break;
            x[v] = nx;
            y[v] = ny;
            done += s;
        }
    }

    void blast(float bx, float by, float rad, float dmg) {
        for (int v = 0; v < top; v++) {
            if (state[v] == V_NONE || flying(v)) continue;
            float dx = x[v] - bx, dy = y[v] - by, d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > rad) continue;
            hp[v] -= dmg * (1 - d / rad) * (1 - type(v).armor) * 0.6f;
            if (hp[v] <= 0 && state[v] != V_WRECK) wreck(v);
        }
    }

    /** Wrecked outright (a motorbike down, a train blown up). */
    void crash(int v) {
        if (state[v] != V_WRECK && state[v] != V_NONE) wreck(v);
    }

    private void wreck(int v) {
        if (crewN[v] > 0) alightAll(v);
        state[v] = V_WRECK;
        spd[v] = 0;
        timer[v] = 0;
        siren[v] = false;
        w.fx.add(Effects.BLAST, x[v], y[v], 30, 0, 0.6f);
        w.fx.sound("boom", x[v], y[v]);
        if (role[v] != R_LIFE) w.stats.vehiclesLost++;
        else w.life.wrecked(v);
        w.fires.igniteNear(x[v], y[v], 0.5f);
        if (type(v).flies) {
            w.news.radio(type(v).name + " down!", x[v], y[v], News.LOSS);
            alt[v] = 0;
        }
        if (squad[v] >= 0) {
            Squads.Squad s = w.sq.get(squad[v]);
            if (s.vehicle == v) s.vehicle = -1;
            squad[v] = -1;
        }
    }

    // ------------------------------------------------------------------ every step

    void update() {
        float dt = World.DT;
        if (on("box")) boxesBegin();
        for (int v = 0; v < top; v++) {
            if (state[v] != V_NONE && w.orders.drives(v)) {
                // driven with the stick (Orders.wheel); its guns fire by themselves
                w.orders.wheel(v, dt);
                weapons(v, dt);
                continue;
            }
            switch (state[v]) {
                case V_NONE: continue;
                case V_DRIVE:
                    // no active chunk under it: on along its route at road speed, with nothing to run into
                    if (w.act.sparse && !w.act.activePx(x[v], y[v])) transit(v, dt);
                    else drive(v, dt);
                    break;
                case V_PARKING: park(v, dt); break;
                case V_SPECIAL: w.fleet.move(v, dt); break;
                case V_PULLIN: pullIn(v, dt); break;
                case V_FLY:
                case V_RTB:
                case V_ORBIT:
                case V_STRIKE: fly(v, dt); break;
                case V_WRECK:
                    timer[v] += dt;
                    if (timer[v] % 1f < dt) w.fx.add(Effects.SMOKE, x[v], y[v], 20, 0, 4);
                    if (timer[v] > 300) state[v] = V_NONE; // towed away
                    continue;
                default:
                    // a parked car of the city's with nobody in it: nothing to do (Life sees to its alarm)
                    if (role[v] == R_LIFE && crewN[v] == 0) continue;
                    timer[v] += dt;
                    spd[v] = 0;
                    mobCheck(v, dt);
                    // left at a scene by a squad that's gone: towed back to its pool
                    if (state[v] == V_ARRIVED && timer[v] > 120 && abandoned(v)) {
                        toPool(v);
                        continue;
                    }
            }
            if (state[v] != V_NONE && state[v] != V_WRECK) weapons(v, dt);
        }
        // the grid reflects where vehicles are now (a save restores it exactly by rebuilding it)
        rebuildGrid();
    }

    void rebuildGrid() {
        // only the cells used last time are cleared (a country's grid is mostly empty)
        for (int k = 0; k < gTouchedN; k++) gStart[gTouched[k]] = gEnd[gTouched[k]] = 0;
        gTouchedN = 0;
        Arrays.fill(secCars, 0);
        int n = 0;
        for (int v = 0; v < top; v++) {
            if (state[v] == V_NONE || flying(v)) continue;
            int c = cell(v);
            if (c == 0) continue; // on a page that isn't active (in transit): in no cell
            if (gEnd[c] == 0) {
                if (gTouchedN == gTouched.length) gTouched = Arrays.copyOf(gTouched, gTouchedN * 2);
                gTouched[gTouchedN++] = c;
            }
            gEnd[c]++;
            secCars[w.r.sectorOfPx(Math.max(0, x[v]), Math.max(0, y[v]))]++;
            n++;
        }
        if (gList.length < n) gList = new int[n * 2];
        int p = 0;
        for (int k = 0; k < gTouchedN; k++) {
            int c = gTouched[k];
            gStart[c] = p;
            p += gEnd[c];
            gEnd[c] = gStart[c];
        }
        for (int v = 0; v < top; v++) {
            if (state[v] == V_NONE || flying(v)) continue;
            int c = cell(v);
            if (c != 0) gList[gEnd[c]++] = v;
        }
    }

    private int cell(int v) {
        return gcell(cellX(v), cellY(v));
    }

    private int cellX(int v) {
        return Math.max(0, Math.min(gw - 1, (int) (x[v] / GC)));
    }

    private int cellY(int v) {
        return Math.max(0, Math.min(gw - 1, (int) (y[v] / GC)));
    }

    private void drive(int v, float dt) {
        RoadGraph g = w.r.roads;
        int[] rt = route[v];
        Content.VType t = type(v);
        timer[v] += dt;
        if (rt == null || ri[v] >= rt.length - 1) {
            arrive(v);
            return;
        }
        int a = rt[ri[v]], b = rt[ri[v] + 1];
        int e = g.edgeBetween(a, b);
        if (e >= 0 && !g.ealive[e]) {
            // the road is gone (a blown bridge): find another way
            if (!driveTo(v, destX[v], destY[v], 0)) arrive(v);
            return;
        }
        float ax = g.nx[a], ay = g.ny[a], bx = g.nx[b], by = g.ny[b];
        float sx = bx - ax, sy = by - ay, len = (float) Math.sqrt(sx * sx + sy * sy) + 0.001f;
        float ux = sx / len, uy = sy / len;
        float lane = e >= 0 ? Math.min(g.ehalf[e] * 0.45f, 14) : 8;
        // squeezing past something stopped in the lane: out towards the middle of the road
        if (ghost[v] > 0) lane -= t.width + 4;
        float rx = -uy * lane, ry = ux * lane;
        // progress along this road
        float px = x[v] - ax, py = y[v] - ay;
        float along = px * ux + py * uy;
        // the next road, if there is one: its lane decides where the corner is
        boolean hasNext = ri[v] + 2 < rt.length;
        float u2x = 0, u2y = 0, lane2 = 8;
        int e2 = -1;
        if (hasNext) {
            int c2 = rt[ri[v] + 2];
            float cx2 = g.nx[c2] - bx, cy2 = g.ny[c2] - by, l2 = (float) Math.sqrt(cx2 * cx2 + cy2 * cy2) + 0.001f;
            u2x = cx2 / l2;
            u2y = cy2 / l2;
            e2 = g.edgeBetween(b, c2);
            lane2 = e2 >= 0 ? Math.min(g.ehalf[e2] * 0.45f, 14) : 8;
        }
        // on to the next road: at the corner of the two lanes (inside a right turn that's before the junction),
        // when close to the junction, or once already heading down the next road
        float toBx = bx - x[v], toBy = by - y[v];
        float dB = (float) Math.sqrt(toBx * toBx + toBy * toBy);
        boolean next = along >= len - Math.max(6, lane2 + 4) || dB < lane + 10;
        if (!next && hasNext && along >= len - 60) {
            float along2 = -toBx * u2x - toBy * u2y;
            if (along2 > -lane2 && dB < 60) next = true;
        }
        // a watchdog: moving but getting nowhere on this road for too long
        if (!next && spd[v] > 5) {
            seg[v] += dt;
            if (seg[v] > 8 + len / Math.max(20f, t.speed * 0.35f)) next = true;
        }
        if (next) {
            ri[v]++;
            seg[v] = 0;
            if (ri[v] >= rt.length - 1) arrive(v);
            return;
        }
        // steer at a point ahead in my lane
        float look = 22 + spd[v] * 0.15f;
        float tx, ty;
        float off = Math.abs(px * uy - py * ux - lane) ;
        if (along + look < len || !hasNext) {
            float s = Math.min(len, Math.max(0, along) + look);
            tx = ax + ux * s + rx;
            ty = ay + uy * s + ry;
        } else {
            float over = along + look - len;
            tx = bx + u2x * over - u2y * lane2;
            ty = by + u2y * over + u2x * lane2;
        }
        if (off > 60) {
            tx = ax + rx;
            ty = ay + ry;
        }
        float hx = tx - x[v], hy = ty - y[v];
        float want = (float) Math.atan2(hy, hx);
        float diff = angle(want - head[v]);
        float turnRate = 2.6f + 20f / (spd[v] + 10);
        // a barricade across the road: stop at it, and find a way round (the road is closed to routing)
        float ahead = t.length * 0.5f + 10;
        float hfx = (float) Math.cos(head[v]), hfy = (float) Math.sin(head[v]);
        boolean wallOnRoad = w.r.tileAtPx(x[v] + ux * ahead, y[v] + uy * ahead) == Tile.BARRICADE
                || w.r.tileAtPx(tx, ty) == Tile.BARRICADE;
        boolean wallInFront = w.r.tileAtPx(x[v] + hfx * ahead, y[v] + hfy * ahead) == Tile.BARRICADE;
        if (wallInFront && !wallOnRoad && Math.abs(diff) > 0.5f) {
            // facing a barricade but the road goes elsewhere: turn on the spot
            spd[v] = 0;
            head[v] += Math.max(-3 * dt, Math.min(3 * dt, diff));
            return;
        }
        why[v] = 0;
        if (wallOnRoad || wallInFront) {
            why[v] = 4;
            spd[v] = 0;
            stuck[v] += dt;
            if (stuck[v] > 1.5f) {
                stuck[v] = 0;
                // a fresh route that still starts at the wall, or no way round: get out here
                if (timer[v] < 6 && ri[v] == 0) arrive(v);
                else if (!driveTo(v, destX[v], destY[v], 0) || throughBarricade(v)) arrive(v);
            }
            return;
        }
        float oldHead = head[v];
        head[v] += Math.max(-turnRate * dt, Math.min(turnRate * dt, diff));
        // speed: road kind, corners, traffic ahead, the dead in the way
        float limit = t.speed * (g.ekind[e >= 0 ? e : 0] == RoadGraph.HIGHWAY ? 1f : g.ekind[e >= 0 ? e : 0] == RoadGraph.AVENUE ? 0.72f : 0.58f);
        if (siren[v]) limit *= 1.15f;
        if (Math.abs(diff) > 0.5f) limit *= 0.45f;
        if (hasNext && len - along < 50) {
            float dot = u2x * ux + u2y * uy;
            if (dot < 0.7f) limit *= 0.5f;
        }
        if (!hasNext && len - along < 60) limit *= 0.5f;
        float fx = (float) Math.cos(head[v]), fy = (float) Math.sin(head[v]);
        if (limit < 20) why[v] = 5;
        float gl = boxGate(v, b, e, e2, dB);
        if (gl < 0) return; // turned away and nowhere to go: pulled over
        if (gl < limit) {
            limit = gl;
            why[v] = 6;
        }
        int ldr = -1;
        if (ghost[v] > 0) ghost[v] -= dt;
        else {
            float tl = traffic(v, fx, fy, t);
            if (tl < limit) {
                limit = tl;
                ldr = leader;
                why[v] = 1;
                whyO[v] = ldr;
            }
        }
        float rl = runDown(v, fx, fy, t, dt);
        if (rl < limit) { limit = rl; why[v] = 3; }
        if (spd[v] < limit) spd[v] = Math.min(limit, spd[v] + 90 * dt);
        else spd[v] = Math.max(limit, spd[v] - 220 * dt);
        boolean keep = on("give");
        if (spd[v] < 2 || keep && stuck[v] > 0 && ghost[v] > 0) {
            stuck[v] += dt;
            // (waiting for a junction's box isn't being stuck: the wait counts towards going next)
            if (stuck[v] > 3.5f && why[v] != 6 && (!keep || ghost[v] <= 0)) {
                // waited long enough: squeeze past whatever is there (with the rules of the road the wait goes on
                // counting until it really moves: a knot of cars squeezing and stopping in turn never untied)
                ghost[v] = 2.5f;
                if (!keep) stuck[v] = 0;
                ghosts++;
            }
            // half a minute without getting anywhere (forty seconds for anyone else): a driver of the city's gives
            // up and parks, a squad's vehicle stops where it is and they go on on foot
            if (keep && stuck[v] > (role[v] == R_LIFE ? 30 : 40)) {
                stuck[v] = 0;
                giveUps++;
                arrive(v);
                return;
            }
        } else if (!keep) stuck[v] = 0;
        float nx = x[v] + fx * spd[v] * dt, ny = y[v] + fy * spd[v] * dt;
        // never into another vehicle: wait for room (after a long wait it gives up and stops where it is)
        int blk = blocker(v, nx, ny, head[v], oldHead);
        if (on("rot") && blk >= 0 && head[v] != oldHead && spd[v] > 0) {
            // the turn would swing its tail into someone (the car behind, or the one alongside): on straight for
            // now, turning when there's room
            float sx2 = x[v] + (float) Math.cos(oldHead) * spd[v] * dt, sy2 = y[v] + (float) Math.sin(oldHead) * spd[v] * dt;
            if (blocker(v, sx2, sy2, oldHead, oldHead) < 0) {
                blk = -1;
                head[v] = oldHead;
                nx = sx2;
                ny = sy2;
            }
        }
        if (blk >= 0) {
            why[v] = 2;
            whyO[v] = blk;
            head[v] = oldHead;
            spd[v] = 0;
            wait[v] += dt;
            stuck[v] += dt;
            // two vehicles in each other's way (at a corner, nose to nose): the newer one backs off a little
            if (wait[v] > 1 && state[blk] == V_DRIVE && wait[blk] > 0.5f && uid[v] > uid[blk]) {
                float bx2 = x[v] - fx * 12 * dt, by2 = y[v] - fy * 12 * dt;
                if (roomFor(v, bx2, by2, head[v])) {
                    x[v] = bx2;
                    y[v] = by2;
                }
            }
            // no way through for a long while: stop here (to the kerb if there's room) rather than drive over it
            if (wait[v] > 10) {
                wait[v] = 0;
                giveUps++;
                arrive(v);
            }
            return;
        }
        wait[v] = Math.max(0, wait[v] - dt * 2);
        // (moving: no longer stuck)
        if (keep && spd[v] >= 2) stuck[v] = 0;
        x[v] = nx;
        y[v] = ny;
        fuel[v] -= spd[v] * dt / 400000f;
        if (fuel[v] < 0) fuel[v] = 0;
    }

    /**
     * A vehicle on a page that isn't active is in transit: it follows its route junction to junction at
     * TRANSIT_SPEED, through nothing and nobody (none of that is simulated there), and drives normally again as soon
     * as it is on an active page. Arriving, it makes the chunk it stops in active first (it is about to use it).
     */
    private void transit(int v, float dt) {
        RoadGraph g = w.r.roads;
        int[] rt = route[v];
        timer[v] += dt;
        transitSteps++;
        float left = w.rule("transitSpeed", TRANSIT_SPEED) * dt;
        while (rt != null && ri[v] < rt.length - 1 && left > 0) {
            int a = rt[ri[v]], b = rt[ri[v] + 1];
            int e = g.edgeBetween(a, b);
            if (e >= 0 && !g.ealive[e]) {
                // the road is gone: find another way, from where it is
                w.act.touchPx(x[v], y[v]);
                if (!driveTo(v, destX[v], destY[v], 0)) arrive(v);
                return;
            }
            float dx = g.nx[b] - x[v], dy = g.ny[b] - y[v], d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d > 0.01f) head[v] = (float) Math.atan2(dy, dx);
            if (d <= left) {
                x[v] = g.nx[b];
                y[v] = g.ny[b];
                ri[v]++;
                seg[v] = 0;
                left -= d;
            } else {
                x[v] += dx / d * left;
                y[v] += dy / d * left;
                left = 0;
            }
        }
        spd[v] = w.rule("transitSpeed", TRANSIT_SPEED);
        stuck[v] = wait[v] = ghost[v] = 0;
        fuel[v] = Math.max(0, fuel[v] - (w.rule("transitSpeed", TRANSIT_SPEED) * dt - left) / 400000f);
        if (rt == null || ri[v] >= rt.length - 1) {
            w.act.touchPx(x[v], y[v]);
            arrive(v);
        }
    }

    private boolean throughBarricade(int v) {
        int[] rt = route[v];
        if (rt == null) return false;
        RoadGraph g = w.r.roads;
        for (int k = 0; k + 1 < rt.length; k++) {
            int e = g.edgeBetween(rt[k], rt[k + 1]);
            if (e >= 0 && g.epen[e] >= 1e6f) return true;
        }
        return false;
    }

    private static float angle(float a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    /** The vehicle whose room set traffic()'s last answer (for probes). */
    private int leader;

    /** The speed allowed by whoever is in front. */
    private float traffic(int v, float fx, float fy, Content.VType t) {
        float limit = Float.MAX_VALUE;
        leader = -1;
        int cx = (int) (x[v] / GC), cy = (int) (y[v] / GC);
        for (int yy = cy - 1; yy <= cy + 1; yy++)
            for (int xx = cx - 1; xx <= cx + 1; xx++) {
                int c = gcell(xx, yy);
                for (int j = gStart[c]; j < gEnd[c]; j++) {
                    int o = gList[j];
                    if (o == v) continue;
                    float dx = x[o] - x[v], dy = y[o] - y[v];
                    float along = dx * fx + dy * fy, lat = Math.abs(dx * fy - dy * fx);
                    float gap = (t.length + type(o).length) * 0.5f + 6;
                    // exactly alongside (started from the same place): the later one waits
                    if (along == 0 && o < v) along = 0.01f;
                    if (along > 0 && along < gap + 30 && lat < Math.max(11, (t.width + type(o).width) * 0.5f - 1)) {
                        float l = Math.max(0, (along - gap) * 3);
                        // the room it makes: only as fast as it moves away from me (one coming my way, or crossing in
                        // front, makes none: before, a car drove on at the other's speed straight at it)
                        if (state[o] == V_DRIVE && !on("away")) l = Math.max(l, Math.min(spd[o], l + spd[o]));
                        else if (state[o] == V_DRIVE) {
                            float away = spd[o] * ((float) Math.cos(head[o]) * fx + (float) Math.sin(head[o]) * fy);
                            if (away > 0) l = Math.max(l, Math.min(away, l + away));
                        }
                        if (l < limit) leader = o;
                        limit = Math.min(limit, l);
                    }
                }
            }
        return limit;
    }

    /** Running the dead down, or being stopped by them. Returns the speed they allow. */
    private float runDown(int v, float fx, float fy, Content.VType t, float dt) {
        Ents e = w.e;
        Spatial sp = w.sp;
        float frontX = x[v] + fx * t.length * 0.5f, frontY = y[v] + fy * t.length * 0.5f;
        float limit = Float.MAX_VALUE;
        int ccx = sp.cellX(frontX), ccy = sp.cellY(frontY);
        int around = 0;
        for (int yy = ccy - 1; yy <= ccy + 1; yy++)
            for (int xx = ccx - 1; xx <= ccx + 1; xx++) {
                if (xx < 0 || yy < 0 || xx >= sp.cw || yy >= sp.ch) continue;
                int c = sp.cell(xx, yy);
                for (int j = sp.zStart[c]; j < sp.zEnd[c]; j++) {
                    int z = sp.zList[j];
                    if (e.loc[z] != Ents.FREE) continue;
                    float dx = e.x[z] - frontX, dy = e.y[z] - frontY;
                    float d2 = dx * dx + dy * dy;
                    float cdx = e.x[z] - x[v], cdy = e.y[z] - y[v];
                    if (cdx * cdx + cdy * cdy < 26 * 26) around++;
                    if (d2 > t.width * t.width * 0.5f) continue;
                    if (spd[v] > 40) {
                        w.combat.killZombie(z, -1, t.faction.equals("army") ? Ents.SOLDIER : role[v] == R_LIFE ? Ents.CIV : Ents.COP, Combat.CAUSE_VEHICLE);
                        kills[v]++;
                        hp[v] -= 5 * (1 - t.armor);
                        spd[v] *= 0.9f;
                    } else {
                        e.vx[z] += fy * 30;
                        e.vy[z] -= fx * 30;
                        limit = Math.min(limit, 20);
                    }
                }
            }
        int mob = t.armor >= 0.5f ? 14 : 7;
        if (around >= mob) {
            mobT[v] += dt;
            limit = Math.min(limit, t.tracked ? 25 : 6);
        } else mobT[v] = Math.max(0, mobT[v] - dt);
        if (hp[v] <= 0 && state[v] != V_WRECK) wreck(v);
        return limit;
    }

    private void mobCheck(int v, float dt) {
        if (flying(v)) return;
        int around = w.sp.zombiesNear(w.e, x[v], y[v], 26, 20);
        int mob = type(v).armor >= 0.5f ? 14 : 7;
        if (around >= mob) mobT[v] += dt;
        else mobT[v] = Math.max(0, mobT[v] - dt);
    }

    private void arrive(int v) {
        spd[v] = 0;
        route[v] = null;
        siren[v] = false;
        timer[v] = 0;
        if (returning[v]) {
            state[v] = V_PARKING;
            // home, or the nearest free place to it at the kerb when another vehicle is standing there
            slotX[v] = homeX[v];
            slotY[v] = homeY[v];
            slotH[v] = head[v];
            if (onRoad(v) && !freeAt(v, homeX[v], homeY[v], head[v], 1)) {
                int n = w.r.roads.nearestNode(homeX[v], homeY[v], 300);
                if (n < 0 || !findSlot(v, n, homeX[v], homeY[v], 400)) {
                    slotX[v] = homeX[v];
                    slotY[v] = homeY[v];
                    slotH[v] = head[v];
                }
            }
            return;
        }
        if (role[v] == R_SUPPLY) {
            if (cargo[v] > 0 && target[v] >= 0) {
                w.strat.deliverAmmo(target[v], cargo[v]);
                cargo[v] = 0;
                goHome(v);
                return;
            }
        }
        state[v] = V_ARRIVED;
        // a place of its own at the kerb near where the route ended, so cars arriving together don't pile up
        if (onRoad(v)) {
            int n = w.r.roads.nearestNode(x[v], y[v], 200);
            if (n >= 0 && findSlot(v, n, x[v], y[v], 260)) state[v] = V_PULLIN;
            // (with the rules of the road: a place one junction further out rather than none, and failing that it
            // stands square to the road, not at whatever angle it stopped in: a battalion's trucks arriving together
            // stood all over the street at every angle)
            else if (n >= 0 && rulesOn && findSlot(v, n, x[v], y[v], 600, 2)) state[v] = V_PULLIN;
            else if (n >= 0 && rulesOn) squareUp(v, n);
        }
    }

    /** Turns v (stopped in the road near junction n) to the way the nearest of n's roads runs, if there's room to. */
    private void squareUp(int v, int n) {
        RoadGraph g = w.r.roads;
        float best = Float.MAX_VALUE, bh = head[v];
        for (int k = g.adjStart[n]; k < g.adjStart[n + 1]; k++) {
            int o = g.other(g.adjEdge[k], n);
            float a = (float) Math.atan2(g.ny[o] - g.ny[n], g.nx[o] - g.nx[n]);
            for (int s = 0; s < 2; s++) {
                float h = s == 0 ? a : angle(a + (float) Math.PI);
                float d = Math.abs(angle(h - head[v]));
                if (d < best) {
                    best = d;
                    bh = h;
                }
            }
        }
        if (best > 0.05f && roomFor(v, x[v], y[v], bh)) head[v] = bh;
    }

    /** The last few metres to its place at the kerb; then it's on scene. */
    private void pullIn(int v, float dt) {
        timer[v] += dt;
        if (moveToSlot(v, dt) || timer[v] > 15) {
            state[v] = V_ARRIVED;
            spd[v] = 0;
            timer[v] = 0;
        }
    }

    /** Creeps towards (slotX, slotY), turning to slotH at the end; true once there. */
    private boolean moveToSlot(int v, float dt) {
        float dx = slotX[v] - x[v], dy = slotY[v] - y[v], d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < 1.5f) {
            // there: the last of the turn into line, at the same rate as on the way in and only if there's room to
            // swing (snapping straight to slotH swept the footprint through whoever had pulled up alongside)
            float turn = angle(slotH[v] - head[v]);
            boolean last = Math.abs(turn) <= 3 * dt;
            float nh = last ? slotH[v] : head[v] + Math.signum(turn) * 3 * dt;
            spd[v] = 0;
            if (!roomFor(v, slotX[v], slotY[v], nh)) {
                wait[v] += dt;
                // no room to finish the turn: it stays as it is
                if (wait[v] > 3) {
                    wait[v] = 0;
                    return true;
                }
                return false;
            }
            wait[v] = 0;
            x[v] = slotX[v];
            y[v] = slotY[v];
            head[v] = nh;
            return last;
        }
        float s = Math.min(36, d * 2.5f + 4) * dt;
        if (s > d) s = d;
        float nx = x[v] + dx / d * s, ny = y[v] + dy / d * s;
        // facing the way it moves, and the way it will be parked over the last few metres
        float hh = d > 14 ? (float) Math.atan2(dy, dx) : slotH[v];
        float nh = head[v] + Math.max(-3 * dt, Math.min(3 * dt, angle(hh - head[v])));
        if (!roomFor(v, nx, ny, nh)) {
            spd[v] = 0;
            wait[v] += dt;
            // its way in is blocked: it stays where it is
            if (wait[v] > 3) {
                wait[v] = 0;
                return true;
            }
            return false;
        }
        wait[v] = 0;
        x[v] = nx;
        y[v] = ny;
        head[v] = nh;
        spd[v] = s / dt;
        return false;
    }

    // ------------------------------------------------------------------ junctions: acute ones, and the held ones

    /*
     * Where two roads meet at a sharp angle (a diagonal avenue or a highway running into the grid), their lanes lie
     * over each other for some way out from the junction: a car turning out of one and a car coming in along the
     * other meet head on 100-200 px out, and before this they stood nose to nose until one gave up. Each such
     * junction is a box reaching out along each of its roads as far as the lanes overlap; a car whose way through
     * uses one of the sharp pairs of roads waits at the box's edge until nothing going another way is in it, and
     * the one that has waited longest goes next. Nothing here is saved: the boxes come from the graph, and who is in
     * one from where the cars are (the wait is `stuck`, which is saved).
     */
    private static final float ACUTE = (float) Math.toRadians(70);
    private int boxVer = -1, boxNodes = -1;
    /**
     * Per junction: its box (made the first time a car comes near), -1 for none (a bend or a dead end), -2 not made
     * yet. Per box: the junction, a radius per road out of it (in adjacency order), and which ways through cross
     * which (made when first needed). A way through is the road in (its index at the junction) x 8 + the road out
     * + 1 (0: the route ends there), so a box has at most 7 roads.
     */
    private int[] boxOf = new int[0], boxNode = new int[16];
    private float[][] boxRad = new float[16][];
    private long[][] boxConf = new long[16][];
    private int boxN;
    /** Per box, this step: the ways through of those in it (bits); who has waited longest at its edge, which way and how long. */
    private long[] boxOcc = new long[16];
    private int[] boxWaiter = new int[16], boxWaitM = new int[16];
    private float[] boxWaitT = new float[16];
    /** Per box, this step: the traffic officer holding it (-1 none); a convoy or emergency vehicle coming up to it. */
    private int[] boxHeld = new int[16];
    private int[] boxPrio = new int[16];
    /** Per box: does it have a sharp pair of roads (and so hold cars back by itself)? */
    private boolean[] boxAcute = new boolean[16];
    /** The junctions held by traffic officers this step (for probes, tests and the picture). */
    public int[] heldNode = new int[8];
    public int heldN;
    /** Cars of the city's turned back at a closed junction, and held for a convoy or the other way's turn (for probes and tests). */
    public int turnedBack, heldForPriority, heldForPhase;
    /** Junction boxes made so far (for probes and tests). */
    public int boxCount() {
        return boxN;
    }

    /** Junction n's box, made now if it hasn't been; -1 if it has none. */
    private int box(int n) {
        RoadGraph g = w.r.roads;
        if (boxVer != g.version || boxNodes != g.nodeCount) {
            // the roads changed (a bridge blown, a barricade, a load): every box is made again as it's needed
            boxVer = g.version;
            boxNodes = g.nodeCount;
            if (boxOf.length < g.nodeCount) boxOf = new int[g.nodeCount + 64];
            Arrays.fill(boxOf, -2);
            boxN = 0;
        }
        if (n >= boxOf.length) return -1;
        int k = boxOf[n];
        if (k != -2) return k;
        int s = g.adjStart[n], deg = g.adjStart[n + 1] - s;
        boxOf[n] = -1;
        if (deg < 2 || deg > 7) return -1;
        float[] rad = new float[deg];
        boolean acute = false;
        float maxHalf = 0;
        for (int i = 0; i < deg; i++) maxHalf = Math.max(maxHalf, g.ehalf[g.adjEdge[s + i]]);
        for (int i = 0; i < deg; i++) {
            int ei = g.adjEdge[s + i];
            int oi = g.other(ei, n);
            float ai = (float) Math.atan2(g.ny[oi] - g.ny[n], g.nx[oi] - g.nx[n]);
            float leni = (float) Math.hypot(g.nx[oi] - g.nx[n], g.ny[oi] - g.ny[n]);
            // the box starts where the junction itself does (the stop line)
            rad[i] = Math.max(rad[i], Math.min(maxHalf + 6, leni * 0.45f));
            if (!g.ealive[ei]) continue;
            for (int j = 0; j < deg; j++) {
                int ej = g.adjEdge[s + j];
                if (j == i || !g.ealive[ej]) continue;
                int oj = g.other(ej, n);
                float aj = (float) Math.atan2(g.ny[oj] - g.ny[n], g.nx[oj] - g.nx[n]);
                float th = Math.abs(angle(ai - aj));
                if (th >= ACUTE) continue;
                // a sharp pair: out to where the inner lanes of the two are a car's width (and a little) apart
                float li = Math.min(g.ehalf[ei] * 0.45f, 14), lj = Math.min(g.ehalf[ej] * 0.45f, 14);
                float r = (li + lj + 18) / (2 * (float) Math.sin(Math.max(0.05f, th) * 0.5f));
                rad[i] = Math.max(rad[i], Math.min(r, Math.min(260, leni * 0.45f)));
                acute = true;
            }
        }
        // a plain bend needs no box; a junction, or a hairpin, does
        if (deg == 2 && !acute) return -1;
        if (boxN == boxNode.length) {
            int cap = boxN * 2;
            boxNode = Arrays.copyOf(boxNode, cap);
            boxRad = Arrays.copyOf(boxRad, cap);
            boxConf = Arrays.copyOf(boxConf, cap);
            boxOcc = Arrays.copyOf(boxOcc, cap);
            boxWaiter = Arrays.copyOf(boxWaiter, cap);
            boxWaitM = Arrays.copyOf(boxWaitM, cap);
            boxWaitT = Arrays.copyOf(boxWaitT, cap);
            boxHeld = Arrays.copyOf(boxHeld, cap);
            boxPrio = Arrays.copyOf(boxPrio, cap);
            boxAcute = Arrays.copyOf(boxAcute, cap);
        }
        k = boxN++;
        boxOf[n] = k;
        boxNode[k] = n;
        boxAcute[k] = acute;
        boxHeld[k] = -1;
        boxPrio[k] = 0;
        boxRad[k] = rad;
        boxConf[k] = null;
        boxOcc[k] = 0;
        boxWaiter[k] = -1;
        return k;
    }

    /**
     * Would a car (half width hw) standing at (px, py) beside road e be in the driving lanes of another road? On
     * national maps a highway runs on into a city across its grid with no junctions, over the kerbs of the streets
     * it crosses: cars were parked there in the highway's lane and everything on it queued behind them.
     */
    boolean inOtherLane(float px, float py, float hw, int e) {
        RoadGraph g = w.r.roads;
        if (g.chunkEdgeStart == null || g.chunkPx <= 0) return false;
        int cx = (int) (px / g.chunkPx), cy = (int) (py / g.chunkPx);
        if (cx < 0 || cy < 0 || cx >= g.chunkW || cy >= g.chunkW) return false;
        int c = cy * g.chunkW + cx;
        for (int k = g.chunkEdgeStart[c]; k < g.chunkEdgeStart[c + 1]; k++) {
            int o = g.chunkEdge[k];
            if (o == e || !g.ealive[o]) continue;
            float ax = g.nx[g.ea[o]], ay = g.ny[g.ea[o]], bx = g.nx[g.eb[o]], by = g.ny[g.eb[o]];
            float reach = Math.min(g.ehalf[o] * 0.45f, 14) + hw + 7;
            // a quick box test first: most of a chunk's roads are nowhere near
            if (px < Math.min(ax, bx) - reach || px > Math.max(ax, bx) + reach || py < Math.min(ay, by) - reach || py > Math.max(ay, by) + reach) continue;
            float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
            float t = l2 <= 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2));
            float qx = ax + dx * t - px, qy = ay + dy * t - py;
            if (qx * qx + qy * qy < reach * reach) return true;
        }
        return false;
    }

    /** For probes: why v waits at the box ahead (who is in it, and how they are doing). */
    public String boxExplain(int v) {
        if (route[v] == null || ri[v] + 1 >= route[v].length) return "no route";
        RoadGraph g = w.r.roads;
        int b = route[v][ri[v] + 1], k = boxOf.length > b ? boxOf[b] : -1;
        if (k < 0) return "no box";
        StringBuilder sb = new StringBuilder(String.format("box at node %d (deg %d) occ %x waiter %d (%.1f s, way %d)", b, g.adjStart[b + 1] - g.adjStart[b], boxOcc[k], boxWaiter[k], boxWaitT[k], boxWaitM[k]));
        for (int o = 0; o < top; o++) {
            if (state[o] != V_DRIVE || route[o] == null || ri[o] + 1 >= route[o].length || o == v) continue;
            int[] rt = route[o];
            boolean in = (rt[ri[o] + 1] == b || rt[ri[o]] == b) && Math.hypot(x[o] - g.nx[b], y[o] - g.ny[b]) < 300;
            if (!in) continue;
            sb.append(String.format("%n        %d %s d %.0f spd %.1f why %d whyO %d stuck %.1f", o, rt[ri[o] + 1] == b ? "->" : "<-", Math.hypot(x[o] - g.nx[b], y[o] - g.ny[b]), spd[o], why[o], whyO[o], stuck[o]));
        }
        return sb.toString();
    }

    /** The index of road e among junction n's roads. */
    private static int localEdge(RoadGraph g, int n, int e) {
        for (int k = g.adjStart[n]; k < g.adjStart[n + 1]; k++) if (g.adjEdge[k] == e) return k - g.adjStart[n];
        return -1;
    }

    /** Who is in each box, and who has waited longest at each one's edge: all from where the cars are now. */
    private void boxesBegin() {
        for (int k = 0; k < boxN; k++) {
            boxOcc[k] = 0;
            boxWaiter[k] = -1;
            boxHeld[k] = -1;
            boxPrio[k] = 0;
        }
        RoadGraph g = w.r.roads;
        // the junctions traffic officers are standing on (ArmedAI's "holding the junction", there in person)
        heldN = 0;
        Ents es = w.e;
        ArmedAI ai = w.aai;
        for (int q = 0; q < w.sq.list.size(); q++) {
            Squads.Squad s = w.sq.list.get(q);
            if (!s.alive || s.mode != Squads.M_FOOT) continue;
            for (int j = 0; j < s.n; j++) {
                int m = s.mem[j];
                if (es.loc[m] != Ents.FREE || !ai.has(m) || ai.act[m] != ArmedAI.A_JUNCTION) continue;
                int n = ai.aux[m];
                if (n < 0 || n >= g.nodeCount) continue;
                float dx = es.x[m] - g.nx[n], dy = es.y[m] - g.ny[n];
                if (dx * dx + dy * dy > 48 * 48) continue;
                int k = box(n);
                if (k < 0 || boxHeld[k] >= 0) continue;
                boxHeld[k] = m;
                if (heldN == heldNode.length) heldNode = Arrays.copyOf(heldNode, heldN * 2);
                heldNode[heldN++] = n;
            }
        }
        for (int v = 0; v < top; v++) {
            if (state[v] != V_DRIVE || route[v] == null || ri[v] >= route[v].length - 1) continue;
            if (w.act.sparse && !w.act.activePx(x[v], y[v])) continue;
            if (heldN > 0 && (siren[v] || role[v] != R_LIFE)) {
                // a convoy or an emergency vehicle coming up to a held junction: the officer stops the rest for it
                int nb = route[v][ri[v] + 1], kb = boxOf[nb];
                if (kb >= 0 && boxHeld[kb] >= 0) {
                    float dx = x[v] - g.nx[nb], dy = y[v] - g.ny[nb];
                    int li = dx * dx + dy * dy < 260 * 260 ? localEdge(g, nb, g.edgeBetween(route[v][ri[v]], nb)) : -1;
                    // (by the road it comes in on: those in front of it on that road go on, out of its way)
                    if (li >= 0) boxPrio[kb] |= 1 << li;
                }
            }
            int[] rt = route[v];
            int a = rt[ri[v]], b = rt[ri[v] + 1];
            int e = g.edgeBetween(a, b);
            int e2 = ri[v] + 2 < rt.length ? g.edgeBetween(b, rt[ri[v] + 2]) : -1;
            int kb = box(b);
            if (kb >= 0 && !occupy(v, g, b, e, e2, false) && spd[v] < 2 && e >= 0) {
                // waiting at its edge?
                int li = localEdge(g, b, e);
                float dx = x[v] - g.nx[b], dy = y[v] - g.ny[b];
                float room = (float) Math.sqrt(dx * dx + dy * dy) - (li >= 0 ? boxRad[kb][li] : 0) - type(v).length * 0.5f;
                if (li >= 0 && room < 40 && (boxWaiter[kb] < 0 || stuck[v] > boxWaitT[kb])) {
                    int l2 = e2 >= 0 ? localEdge(g, b, e2) : -1;
                    boxWaiter[kb] = v;
                    boxWaitT[kb] = stuck[v];
                    boxWaitM[kb] = li * 8 + l2 + 1;
                }
            }
            if (box(a) >= 0) occupy(v, g, a, ri[v] > 0 ? g.edgeBetween(rt[ri[v] - 1], a) : -1, e, true);
        }
    }

    /** Counts v in junction n's box if it is inside it (on road `on`, coming in by e1 and out by e2); true if it is. */
    private boolean occupy(int v, RoadGraph g, int n, int e1, int e2, boolean leaving) {
        int k = boxOf[n];
        int on = leaving ? e2 : e1;
        if (on < 0 || k < 0) return false;
        int li = localEdge(g, n, on);
        if (li < 0) return false;
        float dx = x[v] - g.nx[n], dy = y[v] - g.ny[n];
        // (its front in it, coming; its tail still in it, going)
        float r = boxRad[k][li] + type(v).length * 0.5f;
        if (dx * dx + dy * dy > r * r) return false;
        int l1 = e1 >= 0 ? localEdge(g, n, e1) : -1, l2 = e2 >= 0 ? localEdge(g, n, e2) : -1;
        // (one that started its route in the box: as if it came in along the road it leaves by)
        if (l1 < 0) l1 = l2;
        if (l1 < 0) return false;
        boxOcc[k] |= 1L << (l1 * 8 + l2 + 1);
        return true;
    }

    /** Which of box k's ways through cross which: two ways cross where their lanes pass within a car's width. */
    private long[] boxConflicts(int k) {
        if (boxConf[k] != null) return boxConf[k];
        RoadGraph g = w.r.roads;
        int n = boxNode[k], s = g.adjStart[n], deg = g.adjStart[n + 1] - s;
        float[] rad = boxRad[k];
        // each way's path as points: in along its lane to the junction, out along the other's
        float[][] px = new float[64][], py = new float[64][];
        float[] qx = new float[96], qy = new float[96];
        for (int i = 0; i < deg; i++)
            for (int j = -1; j < deg; j++) {
                if (j == i) continue;
                int m = i * 8 + j + 1;
                int q = 0;
                int ei = g.adjEdge[s + i];
                int oi = g.other(ei, n);
                float ux = g.nx[oi] - g.nx[n], uy = g.ny[oi] - g.ny[n], ul = (float) Math.sqrt(ux * ux + uy * uy) + 0.001f;
                ux /= ul;
                uy /= ul;
                float li = Math.min(g.ehalf[ei] * 0.45f, 14);
                // travelling towards the junction (-u): the lane is to the right of that
                // the way out (if any) and where the car turns: it leaves its lane short of the junction and cuts
                // across to the other's lane (Vehicles.drive steers at a point ahead, so it cuts the corner)
                float vx = 0, vy = 0, lj = 0, ci = 0, cj = 0;
                if (j >= 0) {
                    int ej = g.adjEdge[s + j];
                    int oj = g.other(ej, n);
                    vx = g.nx[oj] - g.nx[n];
                    vy = g.ny[oj] - g.ny[n];
                    float vl = (float) Math.sqrt(vx * vx + vy * vy) + 0.001f;
                    vx /= vl;
                    vy /= vl;
                    lj = Math.min(g.ehalf[ej] * 0.45f, 14);
                    ci = Math.min(rad[i], lj + 10);
                    cj = Math.min(rad[j], li + 10);
                }
                for (float d = rad[i]; d >= ci && q < 40; d -= 5) {
                    qx[q] = g.nx[n] + ux * d + uy * li;
                    qy[q] = g.ny[n] + uy * d - ux * li;
                    q++;
                }
                if (j >= 0) {
                    float x0 = g.nx[n] + ux * ci + uy * li, y0 = g.ny[n] + uy * ci - ux * li;
                    float x1 = g.nx[n] + vx * cj - vy * lj, y1 = g.ny[n] + vy * cj + vx * lj;
                    float cl = (float) Math.hypot(x1 - x0, y1 - y0);
                    for (float d = 0; d <= cl && q < 56; d += 4) {
                        qx[q] = x0 + (x1 - x0) * d / (cl + 0.001f);
                        qy[q] = y0 + (y1 - y0) * d / (cl + 0.001f);
                        q++;
                    }
                    for (float d = cj; d <= rad[j] && q < 96; d += 5) {
                        qx[q] = g.nx[n] + vx * d - vy * lj;
                        qy[q] = g.ny[n] + vy * d + vx * lj;
                        q++;
                    }
                }
                px[m] = Arrays.copyOf(qx, q);
                py[m] = Arrays.copyOf(qy, q);
            }
        long[] conf = new long[64];
        for (int a = 0; a < 64; a++) {
            if (px[a] == null) continue;
            for (int b = a + 1; b < 64; b++) {
                if (px[b] == null) continue;
                // the same road in: one behind the other in the same lane (the queue sees to that)
                if (a / 8 != b / 8 && near(px[a], py[a], px[b], py[b], 16)) {
                    conf[a] |= 1L << b;
                    conf[b] |= 1L << a;
                }
            }
        }
        boxConf[k] = conf;
        return conf;
    }

    private static boolean near(float[] ax, float[] ay, float[] bx, float[] by, float d) {
        for (int i = 0; i < ax.length; i++)
            for (int j = 0; j < bx.length; j++) {
                float dx = ax[i] - bx[j], dy = ay[i] - by[j];
                if (dx * dx + dy * dy < d * d) return true;
            }
        return false;
    }

    /**
     * The speed junction b lets v (on road e towards it, then on by e2, -1 at its route's end; dB from it) come on
     * at: unlimited once in the box, or when nobody in it goes a way that crosses v's and nobody whose way crosses
     * v's has waited longer at its edge (an emergency vehicle waits only for those in the box).
     */
    static final boolean NOBOX = Boolean.getBoolean("zcs.noBox");

    private float boxGate(int v, int b, int e, int e2, float dB) {
        if (e < 0 || NOBOX || !on("box")) return Float.MAX_VALUE;
        int k = box(b);
        if (k < 0) return Float.MAX_VALUE;
        RoadGraph g = w.r.roads;
        int li = localEdge(g, b, e);
        if (li < 0) return Float.MAX_VALUE;
        // (measured to its front)
        float r = boxRad[k][li] + type(v).length * 0.5f;
        if (dB <= r) {
            // in it: counted from now on (those after me this step see me)
            occupy(v, g, b, e, e2, false);
            return Float.MAX_VALUE;
        }
        float room = dB - r;
        if (room > 30 + spd[v] * spd[v] / 300f) return Float.MAX_VALUE;
        float stop = Math.max(0, (room - 3) * 3);
        int held = boxHeld[k];
        boolean prio = siren[v] || role[v] != R_LIFE;
        if (held >= 0 && !prio) {
            // a traffic officer on the junction directs the city's traffic
            int st = g.nset[b];
            if (st >= 0 && (w.command.quarantined(st) || w.gov.evacuating(st))) {
                // closed to it (a quarantine or an evacuation): stopped, and sent back the way it came
                if (stuck[v] > 2) {
                    turnedBack++;
                    if (!turnBack(v, b)) {
                        arrive(v);
                        return -1;
                    }
                }
                return stop;
            }
            if (boxPrio[k] != 0 && (boxPrio[k] & 1 << li) == 0) {
                // a convoy or an emergency vehicle is coming through: everyone else waits for it
                heldForPriority++;
                return stop;
            }
            // one way across at a time (14 s each, the last 2.5 s for those already in to clear); never in the way of
            // a convoy or an emergency vehicle behind
            long t = w.tick + b * 37L;
            int phase = (int) ((t / 280) & 1);
            boolean amber = t % 280 >= 230;
            if (boxPrio[k] == 0 && (axisOf(g, b, li) != phase || amber)) {
                heldForPhase++;
                return stop;
            }
        } else if (held < 0 && (!boxAcute[k] || stuck[v] > 10)) return Float.MAX_VALUE; // (ten seconds at an acute box: in, whoever is there)
        int l2 = e2 >= 0 ? localEdge(g, b, e2) : -1;
        int m = li * 8 + l2 + 1;
        long conf = boxConflicts(k)[m];
        boolean clear = (boxOcc[k] & conf) == 0;
        int wt = boxWaiter[k];
        // (an officer waves a convoy or an emergency vehicle straight through, and the others go on his signal: they
        // wait only for those in the box)
        boolean first = siren[v] || held >= 0 || wt < 0 || wt == v || boxWaitT[k] <= stuck[v] || (conf & 1L << boxWaitM[k]) == 0;
        // (after a few seconds into the box all the same, behind the queue: a jam that reaches round the block
        // and back would otherwise never clear)
        if (clear && first && (l2 < 0 || stuck[v] > 5 || held >= 0 && prio || exitRoom(v, g, b, e2, boxRad[k][l2]))) return Float.MAX_VALUE;
        return stop;
    }

    /** Which of the two ways across junction n road li runs: 0 along its first road, 1 across it. */
    private static int axisOf(RoadGraph g, int n, int li) {
        int s = g.adjStart[n];
        int o0 = g.other(g.adjEdge[s], n), oi = g.other(g.adjEdge[s + li], n);
        float a0 = (float) Math.atan2(g.ny[o0] - g.ny[n], g.nx[o0] - g.nx[n]), ai = (float) Math.atan2(g.ny[oi] - g.ny[n], g.nx[oi] - g.nx[n]);
        return Math.abs(Math.cos(ai - a0)) >= 0.7071f ? 0 : 1;
    }

    /**
     * Sends v (stopped short of junction b) back the way it came, somewhere a few km off that doesn't take it
     * through b; false if there is no such way.
     */
    private boolean turnBack(int v, int b) {
        RoadGraph g = w.r.roads;
        int a = route[v][ri[v]];
        float ux = x[v] - g.nx[b], uy = y[v] - g.ny[b], ul = (float) Math.sqrt(ux * ux + uy * uy) + 0.01f;
        ux /= ul;
        uy /= ul;
        float px = w.r.px() - 1;
        for (int t = 0; t < 3; t++) {
            float ang = (t == 0 ? 0 : t == 1 ? 0.7f : -0.7f);
            float c = (float) Math.cos(ang), s = (float) Math.sin(ang);
            float dx = ux * c - uy * s, dy = ux * s + uy * c;
            float tx = Math.max(1, Math.min(px, x[v] + dx * 2500)), ty = Math.max(1, Math.min(px, y[v] + dy * 2500));
            int n = g.nearestNode(tx, ty, 1600);
            if (n < 0 || n == b) continue;
            int[] rt = g.route(a, n);
            if (rt == null) continue;
            boolean through = false;
            for (int q : rt) through |= q == b;
            if (through) continue;
            route[v] = rt;
            ri[v] = 0;
            seg[v] = 0;
            destX[v] = tx;
            destY[v] = ty;
            stuck[v] = 0;
            return true;
        }
        return false;
    }

    /** Is there room for v in its lane just past junction b's box on road e2 (out to r)? Never into a box it can't leave. */
    private boolean exitRoom(int v, RoadGraph g, int b, int e2, float r) {
        int c = g.other(e2, b);
        float ux = g.nx[c] - g.nx[b], uy = g.ny[c] - g.ny[b], ul = (float) Math.sqrt(ux * ux + uy * uy) + 0.001f;
        ux /= ul;
        uy /= ul;
        Content.VType t = type(v);
        float lane = Math.min(g.ehalf[e2] * 0.45f, 14);
        float d = Math.min(ul - 4, r + t.length * 0.5f + 4);
        float px = g.nx[b] + ux * d - uy * lane, py = g.ny[b] + uy * d + ux * lane;
        float reach = t.length * 0.5f + 4;
        int cx = (int) (px / GC), cy = (int) (py / GC);
        for (int yy = cy - 1; yy <= cy + 1; yy++)
            for (int xx = cx - 1; xx <= cx + 1; xx++) {
                int cc = gcell(xx, yy);
                for (int j = gStart[cc]; j < gEnd[cc]; j++) {
                    int o = gList[j];
                    if (o == v || !onRoad(o) || (state[o] == V_DRIVE && spd[o] >= 2)) continue;
                    float dx = x[o] - px, dy = y[o] - py, rr = reach + type(o).length * 0.5f;
                    // standing in that lane, there or close in front of it
                    if (dx * dx + dy * dy < rr * rr && Math.abs(dx * uy - dy * ux) < t.width * 0.5f + type(o).width * 0.5f) return false;
                }
            }
        return true;
    }

    // ------------------------------------------------------------------ room on the road

    /** Would v at (px, py) facing h stay clear of every other road vehicle (or at least not get closer to one it's touching)? */
    private boolean roomFor(int v, float px, float py, float h) {
        return blocker(v, px, py, h, head[v]) < 0;
    }

    /** The road vehicle v (now facing oldH) would run into at (px, py) facing h, or -1. */
    private int blocker(int v, float px, float py, float h, float oldH) {
        Content.VType t = type(v);
        float hl = t.length * 0.5f, hw = t.width * 0.5f;
        int cx = (int) (px / GC), cy = (int) (py / GC);
        for (int yy = cy - 1; yy <= cy + 1; yy++)
            for (int xx = cx - 1; xx <= cx + 1; xx++) {
                int c = gcell(xx, yy);
                for (int j = gStart[c]; j < gEnd[c]; j++) {
                    int o = gList[j];
                    if (o == v || !onRoad(o)) continue;
                    Content.VType to = type(o);
                    if (!on("depth")) {
                        // (the old rule: already overlapping, moving apart is allowed, closer isn't)
                        if (!boxesOverlap(px, py, h, hl, hw, x[o], y[o], head[o], to.length * 0.5f, to.width * 0.5f)) continue;
                        float d0 = (x[o] - x[v]) * (x[o] - x[v]) + (y[o] - y[v]) * (y[o] - y[v]);
                        float d1 = (x[o] - px) * (x[o] - px) + (y[o] - py) * (y[o] - py);
                        if (d1 > d0 && boxesOverlap(x[v], y[v], oldH, hl - 1, hw - 1, x[o], y[o], head[o], to.length * 0.5f - 1, to.width * 0.5f - 1)) continue;
                        return o;
                    }
                    float ol = to.length * 0.5f, ow = to.width * 0.5f;
                    float dx1 = x[o] - px, dy1 = y[o] - py, rr = hl + hw + ol + ow;
                    if (dx1 * dx1 + dy1 * dy1 > rr * rr) continue;
                    float d1 = depth(dx1, dy1, h, hl, hw, head[o], ol, ow);
                    if (d1 <= 0) continue;
                    // already touching or overlapping (put down on top of each other, or nose to tail after a turn):
                    // any move that doesn't push further in is allowed (sliding apart, or the one in front driving
                    // off), so two that touch can never hold each other up for good
                    float d0 = depth(x[o] - x[v], y[o] - y[v], oldH, hl, hw, head[o], ol, ow);
                    if (d0 > 0 && d1 <= d0 + 0.01f) continue;
                    // side by side or meeting at an angle, each in the other's way: the one further ahead (by how far
                    // ahead of the other each is) may edge on while it stays within a pixel of it, and pulls clear
                    if (d1 <= 1f) {
                        // aV: how far ahead of me it is; aO: how far ahead of it I am
                        float aV = dx1 * (float) Math.cos(h) + dy1 * (float) Math.sin(h);
                        float aO = -(dx1 * (float) Math.cos(head[o]) + dy1 * (float) Math.sin(head[o]));
                        if (aO > aV + 0.01f || (Math.abs(aO - aV) <= 0.01f && uid[v] < uid[o])) continue;
                    }
                    return o;
                }
            }
        return -1;
    }

    /** For probes: what would stop v moving 0.5 px straight on, and how (the other's place in v's frame, the depths now and after). */
    public String explain(int v) {
        float fx = (float) Math.cos(head[v]), fy = (float) Math.sin(head[v]);
        int o = blocker(v, x[v] + fx * 0.5f, y[v] + fy * 0.5f, head[v], head[v]);
        if (o < 0) return "free straight on";
        Content.VType t = type(v), to = type(o);
        float dx = x[o] - x[v], dy = y[o] - y[v];
        float d0 = depth(dx, dy, head[v], t.length * 0.5f, t.width * 0.5f, head[o], to.length * 0.5f, to.width * 0.5f);
        float d1 = depth(dx - fx * 0.5f, dy - fy * 0.5f, head[v], t.length * 0.5f, t.width * 0.5f, head[o], to.length * 0.5f, to.width * 0.5f);
        return String.format("blocked by %d: along %.1f lat %.1f, dh %.2f, depth %.2f -> %.2f, its state %d spd %.1f why %d", o, dx * fx + dy * fy, dx * fy - dy * fx,
                angle(head[o] - head[v]), d0, d1, state[o], spd[o], why[o]);
    }

    /** Is there room for v at (px, py) facing h, with a margin, clear of every road vehicle and every place being pulled in to? */
    private boolean freeAt(int v, float px, float py, float h, float margin) {
        return freeAt(v, px, py, h, margin, null, top);
    }

    /**
     * As above, looking only at the vehicles in `only` (the first n), when given: findSlot gathers once the vehicles
     * that could stand in the way of any place it may try (within its reach), instead of every place it tries
     * looking at every vehicle (with hundreds parked round the camera, a car arriving tried up to a hundred places
     * against five hundred vehicles each). The answer is the same.
     */
    private boolean freeAt(int v, float px, float py, float h, float margin, int[] only, int n) {
        Content.VType t = type(v);
        float hl = t.length * 0.5f + margin, hw = t.width * 0.5f + margin;
        for (int i = 0; i < n; i++) {
            int o = only != null ? only[i] : i;
            if (o == v || !onRoad(o)) continue;
            Content.VType to = type(o);
            float reach = hl + hw + to.length;
            float dx = x[o] - px, dy = y[o] - py;
            if (dx * dx + dy * dy < reach * reach
                    && boxesOverlap(px, py, h, hl, hw, x[o], y[o], head[o], to.length * 0.5f, to.width * 0.5f)) return false;
            if (state[o] == V_PULLIN || state[o] == V_PARKING) {
                dx = slotX[o] - px;
                dy = slotY[o] - py;
                if (dx * dx + dy * dy < reach * reach
                        && boxesOverlap(px, py, h, hl, hw, slotX[o], slotY[o], slotH[o], to.length * 0.5f, to.width * 0.5f)) return false;
            }
        }
        return true;
    }

    /** Can a vehicle stand here (road, pavement or open ground under its whole footprint)? */
    private boolean standable(float px, float py, float h, float hl, float hw) {
        float c = (float) Math.cos(h), sn = (float) Math.sin(h);
        for (int k = 0; k < 5; k++) {
            float a = k == 0 ? 0 : (k & 1) == 0 ? hl : -hl, b = k == 0 ? 0 : k < 3 ? hw : -hw;
            float qx = px + c * a - sn * b, qy = py + sn * a + c * b;
            int tt = w.r.tileAtPx(qx, qy);
            if (!Tile.walkable(tt) && !Tile.roadish(tt)) return false;
        }
        return true;
    }

    /**
     * Finds v a free place at the kerb along the roads out of junction n (or the junctions next to it), nearest to
     * (px, py) and within maxDist of it: half on the pavement, facing the way its side of the road runs, clear of the
     * junction. Sets slotX, slotY, slotH; false if there's none.
     */
    private boolean findSlot(int v, int n, float px, float py, float maxDist) {
        return findSlot(v, n, px, py, maxDist, 1);
    }

    /**
     * As above, looking along the roads out of the junctions up to `rings` junctions away from n, nearest ring first:
     * the nearest free place in the first ring that has one.
     */
    private boolean findSlot(int v, int n, float px, float py, float maxDist, int rings) {
        RoadGraph g = w.r.roads;
        Content.VType t = type(v);
        float hl = t.length * 0.5f, hw = t.width * 0.5f;
        float best = maxDist * maxDist;
        boolean found = false;
        // the vehicles that could be in the way of a place within reach (every place tried is within maxDist)
        float reachAll = maxDist + hl + hw + 2 * 2 + maxLength() + 4;
        int nearN = 0;
        for (int o = 0; o < top; o++) {
            if (o == v || !onRoad(o)) continue;
            float dx = x[o] - px, dy = y[o] - py;
            boolean in = dx * dx + dy * dy < reachAll * reachAll;
            if (!in && (state[o] == V_PULLIN || state[o] == V_PARKING)) {
                dx = slotX[o] - px;
                dy = slotY[o] - py;
                in = dx * dx + dy * dy < reachAll * reachAll;
            }
            if (!in) continue;
            if (nearN == nearBuf.length) nearBuf = Arrays.copyOf(nearBuf, nearN * 2);
            nearBuf[nearN++] = o;
        }
        int[] near = nearBuf;
        java.util.ArrayList<Integer> ring = new java.util.ArrayList<Integer>();
        java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>();
        ring.add(n);
        seen.add(n);
        for (int r = 0; r <= rings && !found && !ring.isEmpty(); r++) {
            if (r > 0) {
                // the next ring: the junctions one road further out (along live roads past the first ring)
                java.util.ArrayList<Integer> next = new java.util.ArrayList<Integer>();
                for (int m : ring)
                    for (int k = g.adjStart[m]; k < g.adjStart[m + 1]; k++) {
                        int e = g.adjEdge[k];
                        if (r > 1 && !g.ealive[e]) continue;
                        int o = g.other(e, m);
                        if (seen.add(o)) next.add(o);
                    }
                ring = next;
            }
            for (int q = 0; q < ring.size(); q++) {
                int m = ring.get(q);
                float maxHalf = 0;
                for (int k = g.adjStart[m]; k < g.adjStart[m + 1]; k++) maxHalf = Math.max(maxHalf, g.ehalf[g.adjEdge[k]]);
                for (int k = g.adjStart[m]; k < g.adjStart[m + 1]; k++) {
                    int e = g.adjEdge[k];
                    if (!g.ealive[e]) continue;
                    int o = g.other(e, m);
                    float ux = g.nx[o] - g.nx[m], uy = g.ny[o] - g.ny[m], len = (float) Math.sqrt(ux * ux + uy * uy);
                    if (len < 1) continue;
                    ux /= len;
                    uy /= len;
                    float kerb = g.ehalf[e] + hw - 4;
                    float d0 = maxHalf + hl + 4, d1 = Math.min(len * 0.5f, 220);
                    // not in an acute junction's box (where another road's lanes run over this one's kerb)
                    int bk = on("box") ? box(m) : -1;
                    if (bk >= 0) d0 = Math.max(d0, boxRad[bk][k - g.adjStart[m]] + hl);
                    for (float d = d0; d <= d1; d += t.length + 5)
                        for (int side = -1; side <= 1; side += 2) {
                            float sx = g.nx[m] + ux * d - uy * kerb * side, sy = g.ny[m] + uy * d + ux * kerb * side;
                            float dx = sx - px, dy = sy - py, score = dx * dx + dy * dy;
                            if (score >= best) continue;
                            float h = side > 0 ? (float) Math.atan2(uy, ux) : (float) Math.atan2(-uy, -ux);
                            if (!standable(sx, sy, h, hl, hw) || !freeAt(v, sx, sy, h, 2, near, nearN) || (on("lane") && inOtherLane(sx, sy, hw, e))) continue;
                            best = score;
                            found = true;
                            slotX[v] = sx;
                            slotY[v] = sy;
                            slotH[v] = h;
                        }
                }
            }
        }
        return found;
    }

    private int[] nearBuf = new int[64];

    /** The longest vehicle in the game's content (px). */
    private float maxLength() {
        if (maxLen < 0) for (Content.VType t : w.c.vtypes) maxLen = Math.max(maxLen, t.length);
        return maxLen;
    }

    private float maxLen = -1;

    /** The last few metres from the road into a parking place. */
    private void park(int v, float dt) {
        float dx = slotX[v] - x[v], dy = slotY[v] - y[v], d = (float) Math.sqrt(dx * dx + dy * dy);
        returning[v] = false;
        if (d < 3) {
            state[v] = V_PARKED;
            spd[v] = 0;
            if (role[v] == R_SUPPLY) state[v] = V_NONE; // back in the depot
            else if (abandoned(v) || ("fire_engine".equals(type(v).id) && squad[v] < 0)) toPool(v); // back in the garage
            return;
        }
        float s = Math.min(40, d * 2);
        float nx = x[v] + dx / d * s * dt, ny = y[v] + dy / d * s * dt, nh = (float) Math.atan2(dy, dx);
        timer[v] += dt;
        if (onRoad(v) && !roomFor(v, nx, ny, nh)) {
            wait[v] += dt;
            // no way in: parked where it is
            if (wait[v] > 4) {
                wait[v] = 0;
                slotX[v] = x[v];
                slotY[v] = y[v];
            }
            return;
        }
        wait[v] = 0;
        x[v] = nx;
        y[v] = ny;
        head[v] = nh;
    }

    private void fly(int v, float dt) {
        Content.VType t = type(v);
        timer[v] += dt;
        alt[v] = Math.min(1, alt[v] + dt * 0.5f);
        float dx = destX[v] - x[v], dy = destY[v] - y[v], d = (float) Math.sqrt(dx * dx + dy * dy) + 0.001f;
        if (state[v] == V_STRIKE) {
            // a straight bombing run: release over the target, then fly on out
            float s = strikeSpeed(t) * dt;
            x[v] += (float) Math.cos(head[v]) * s;
            y[v] += (float) Math.sin(head[v]) * s;
            if (cargo[v] > 0 && d < strikeSpeed(t) * dt * 1.5f + 10) {
                // (the bombs fall on the map only where it is simulated: elsewhere the counted dead below take it)
                if (!w.national || w.act.activePx(destX[v], destY[v])) w.combat.blast(destX[v], destY[v], t.weapon != null ? t.weapon.blast : 120, t.weapon != null ? t.weapon.blastDmg : 900, -1, Ents.SOLDIER);
                cargo[v] = 0;
                w.stats.airStrikes++;
                // (a national map: most of the dead in a street are counts, not people on the map, and the bombs
                // only ever hit those on the map: the strike takes its share of the counted ones too)
                if (w.rule("strikeCounts", 0) > 0) {
                    int sc = w.r.sectorOfPx(destX[v], destY[v]);
                    int k = Math.min(w.sec.zIn[sc], (int) (w.sec.zIn[sc] * 0.25f) + (w.sec.zIn[sc] > 0 ? 60 : 0));
                    if (k > 0) {
                        w.sec.zIn[sc] -= k;
                        w.sec.bodies[sc] += k;
                        w.stats.killsBySide[2] += k;
                        w.stats.zombieKills += k;
                        w.stats.strikeKills += k;
                    }
                }
            }
            float m = w.r.px();
            if (x[v] < -400 || y[v] < -400 || x[v] > m + 400 || y[v] > m + 400) state[v] = V_NONE;
            return;
        }
        if (state[v] == V_ORBIT) {
            // (each aircraft on its own ring, from 150 to 330 px: several sent to one fight no longer fly one circle)
            float orbitR = rulesOn ? 150 + (uid[v] * 7 % 4) * 60 : 150;
            orbitA[v] += t.speed * 0.5f / orbitR * dt;
            float ox = destX[v] + (float) Math.cos(orbitA[v]) * orbitR, oy = destY[v] + (float) Math.sin(orbitA[v]) * orbitR;
            head[v] = (float) Math.atan2(oy - y[v], ox - x[v]);
            x[v] += (ox - x[v]) * Math.min(1, dt * 2);
            y[v] += (oy - y[v]) * Math.min(1, dt * 2);
            if (timer[v] > 75 || (t.weapon != null && ammo[v] <= 0) || fuel[v] <= 0.05f) goHome(v);
            fuel[v] -= dt / 600f;
            return;
        }
        head[v] = (float) Math.atan2(dy, dx);
        // (on national maps aircraft cross the country at airSpeed; today's maps keep each type's own speed)
        float s = Math.min(w.national ? w.rule("airSpeed", t.speed) : t.speed, d * 1.5f + 20) * dt;
        x[v] += dx / d * s;
        y[v] += dy / d * s;
        fuel[v] -= dt / 900f;
        if (d < 30) {
            if (state[v] == V_RTB) {
                state[v] = V_PARKED;
                alt[v] = 0;
                returning[v] = false;
                timer[v] = 0;
                fuel[v] = 1;
                if (t.weapon != null) ammo[v] = t.weapon.ammo;
            } else if (role[v] == R_TRANSPORT || t.seats > 0 && t.weapon == null) {
                state[v] = V_ARRIVED;
                alt[v] = 0;
            } else {
                state[v] = V_ORBIT;
                orbitA[v] = (float) Math.atan2(y[v] - destY[v], x[v] - destX[v]);
                timer[v] = 0;
            }
        }
    }

    /** Mounted guns: humvee machine guns, APC cannons, tank guns, door gunners. */
    private void weapons(int v, float dt) {
        Content.VType t = type(v);
        if (t.weapon == null || state[v] == V_STRIKE) return;
        if (state[v] == V_PARKED && !t.flies && squad[v] < 0 && t.seats > 0) return;
        if (t.flies && state[v] != V_ORBIT && state[v] != V_FLY) return;
        if (t.seats > 0 && crewN[v] == 0 && !t.flies && !t.boat && !t.rail) return;
        wpnT[v] -= dt;
        wpn2T[v] -= dt;
        if (wpnT[v] <= 0 && ammo[v] > 0) fire(v, t.weapon, true);
        if (t.weapon2 != null && wpn2T[v] <= 0) fire(v, t.weapon2, false);
    }

    private void fire(int v, Content.Weapon wp, boolean main) {
        Ents e = w.e;
        float range = wp.range;
        int z = w.sp.nearestZombie(e, x[v], y[v], range);
        float pause = 1f / wp.rof;
        if (z < 0 || (!type(v).flies && !w.r.lineOfSight(x[v], y[v], e.x[z], e.y[z]))) {
            if (main) wpnT[v] = 0.4f;
            else wpn2T[v] = 0.4f;
            return;
        }
        // a big gun waits for a pack worth the shell
        if (wp.blast > 30 && w.sp.zombiesNear(e, e.x[z], e.y[z], wp.blast * 0.6f, 4) < 4 && w.sp.zombiesNear(e, x[v], y[v], 60, 1) == 0) {
            wpnT[v] = 0.5f;
            return;
        }
        if (wp.blast > 0 && w.sp.livingNear(e, e.x[z], e.y[z], wp.blast + 8, 1) > 0) {
            if (main) wpnT[v] = 0.5f;
            else wpn2T[v] = 0.5f;
            return;
        }
        if (main) {
            wpnT[v] = pause * (0.85f + w.rng.nextFloat() * 0.3f);
            ammo[v]--;
        } else wpn2T[v] = pause * (0.85f + w.rng.nextFloat() * 0.3f);
        int faction = type(v).faction.equals("army") ? Ents.SOLDIER : Ents.COP;
        float tx = e.x[z], ty = e.y[z];
        aim[v] = (float) Math.atan2(ty - y[v], tx - x[v]);
        aimT[v] = (float) w.time;
        w.fx.add(Effects.FLASH, x[v], y[v], aim[v], 0, 0.06f);
        w.fx.sound(wp.sound, x[v], y[v]);
        w.fx.noise(x[v], y[v], wp.blast > 0 ? 44 : 34, 6);
        w.stats.shots++;
        if (wp.blast > 0) {
            w.fx.add(Effects.TRACER, x[v], y[v], tx, ty, 0.2f);
            int before = w.stats.zombieKills;
            w.combat.blast(tx, ty, wp.blast, wp.blastDmg, -1, faction);
            kills[v] += (short) (w.stats.zombieKills - before);
            return;
        }
        float dist = (float) Math.sqrt((tx - x[v]) * (tx - x[v]) + (ty - y[v]) * (ty - y[v]));
        float near = 1 - dist / range;
        boolean hit = w.rng.chance(0.75f * (0.6f + 0.4f * near));
        w.fx.add(Effects.TRACER, x[v], y[v], tx + (hit ? 0 : (w.rng.nextFloat() - 0.5f) * 20), ty + (hit ? 0 : (w.rng.nextFloat() - 0.5f) * 20), 0.08f);
        if (!hit) return;
        if (w.rng.chance(wp.head * (0.5f + 0.5f * near)) && (e.flags[z] & Ents.F_HELMET) == 0) {
            w.combat.killZombie(z, -1, faction, Combat.CAUSE_GUN);
            kills[v]++;
        } else {
            e.hp[z] -= wp.dmg * 0.25f;
            e.flags[z] &= ~Ents.F_HELMET;
            if (e.hp[z] <= 0) {
                w.combat.killZombie(z, -1, faction, Combat.CAUSE_GUN);
                kills[v]++;
            }
        }
    }

    /** Sends a strike jet in from the region's edge to bomb (tx, ty). */
    /** Game seconds until strike jet v is over its target (-1 if it isn't on a run). */
    public float strikeEta(int v) {
        if (v < 0 || state[v] != V_STRIKE || cargo[v] <= 0) return -1;
        return (float) Math.hypot(destX[v] - x[v], destY[v] - y[v]) / Math.max(1, strikeSpeed(type(v)));
    }

    /**
     * A strike jet's speed. Today's maps: its type's (620 px a game second). A national map: airSpeed (150 km/h), as
     * every aircraft there: at 620 a jet from an air base 100 km off took eleven game hours to arrive, so strikes
     * "never came" (and the target had moved on long before).
     */
    private float strikeSpeed(Content.VType t) {
        return w.national ? Math.max(t.speed, w.rule("airSpeed", t.speed)) : t.speed;
    }

    public int strike(float tx, float ty) {
        Content.VType jt = w.c.vtype("jet");
        if (jt == null) return -1;
        float m = w.r.px();
        // from the air base if it's still working, else in from the nearest edge
        float sx = tx < m / 2 ? -300 : m + 300, sy = ty + (w.rng.nextFloat() - 0.5f) * 800;
        float[] ab = w.navy.airBase();
        if (ab != null) {
            sx = ab[0];
            sy = ab[1];
        }
        int v = add(jt, sx, sy, 0, -1);
        role[v] = R_STRIKE;
        state[v] = V_STRIKE;
        destX[v] = tx;
        destY[v] = ty;
        head[v] = (float) Math.atan2(ty - sy, tx - sx);
        cargo[v] = 1;
        alt[v] = 1;
        w.fx.sound("jet", tx, ty);
        return v;
    }

    /** A road vehicle (not an aircraft, not a ship at sea, not off the map). */
    private boolean onRoad(int v) {
        if (state[v] == V_NONE || flying(v)) return false;
        Content.VType t = type(v);
        return !t.flies && !t.boat && !t.rail && t.length < 80;
    }

    /** Do the footprints of two road vehicles (rectangles length x width round their centres) overlap, with a margin? */
    boolean overlaps(int a, int b, float margin) {
        return boxesOverlap(x[a], y[a], head[a], type(a).length * 0.5f + margin, type(a).width * 0.5f + margin,
                x[b], y[b], head[b], type(b).length * 0.5f + margin, type(b).width * 0.5f + margin);
    }

    /** Separating axes for two rectangles given by centre, heading and half sizes. */
    static boolean boxesOverlap(float ax, float ay, float ah, float al, float aw, float bx, float by, float bh, float bl, float bw) {
        float dx = bx - ax, dy = by - ay;
        float r = al + aw + bl + bw;
        if (dx * dx + dy * dy > r * r) return false;
        return depth(dx, dy, ah, al, aw, bh, bl, bw) > 0;
    }

    /**
     * How far two rectangles (b's centre at (dx, dy) from a's) push into each other: the least overlap over the four
     * separating axes, 0 or less when they don't overlap. (No arrays: this is called for every vehicle near every
     * vehicle that moves.)
     */
    static float depth(float dx, float dy, float ah, float al, float aw, float bh, float bl, float bw) {
        float ca = (float) Math.cos(ah), sa = (float) Math.sin(ah), cb = (float) Math.cos(bh), sb = (float) Math.sin(bh);
        float m = Float.MAX_VALUE;
        for (int k = 0; k < 4; k++) {
            float ux = k == 0 ? ca : k == 1 ? -sa : k == 2 ? cb : -sb, uy = k == 0 ? sa : k == 1 ? ca : k == 2 ? sb : cb;
            float d = Math.abs(dx * ux + dy * uy);
            float ra = al * Math.abs(ca * ux + sa * uy) + aw * Math.abs(-sa * ux + ca * uy);
            float rb = bl * Math.abs(cb * ux + sb * uy) + bw * Math.abs(-sb * ux + cb * uy);
            float o = ra + rb - d;
            if (o <= 0) return o;
            if (o < m) m = o;
        }
        return m;
    }

    /** How many pairs of road vehicles overlap now (the footprints shrunk by a pixel, so touching doesn't count). */
    public int overlapPairs() {
        int n = 0;
        for (int k = 0; k < gTouchedN; k++) {
            int c = gTouched[k];
            for (int j = gStart[c]; j < gEnd[c]; j++) {
                int a = gList[j];
                if (!onRoad(a)) continue;
                int cx = cellX(a), cy = cellY(a);
                for (int yy = cy - 1; yy <= cy + 1; yy++)
                    for (int xx = cx - 1; xx <= cx + 1; xx++) {
                        int c2 = gcell(xx, yy);
                        for (int i = gStart[c2]; i < gEnd[c2]; i++) {
                            int b = gList[i];
                            if (b <= a || !onRoad(b)) continue;
                            if (overlaps(a, b, -1)) n++;
                        }
                    }
            }
        }
        return n;
    }

    public int countActive(String faction) {
        int n = 0;
        for (int v = 0; v < top; v++) if (state[v] != V_NONE && state[v] != V_WRECK && type(v).faction.equals(faction)) n++;
        return n;
    }
}
