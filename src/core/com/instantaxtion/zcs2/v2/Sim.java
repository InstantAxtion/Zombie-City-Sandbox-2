package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * The outbreak, live: people, zombies, police and soldiers on the town's 4 m grid, in fixed steps of a quarter of a
 * second of game time. Agents are kept as arrays (no object per person) and a step allocates nothing. Everything
 * random comes from one seeded generator and agents are updated in index order, so the same scenario, plan and
 * commands always give the same game (see hash()).
 */
public final class Sim {
    /** Game seconds per step, and steps per real second at 1x (game time runs 4x real time at 1x). */
    public static final float DT = 0.25f;
    public static final int TICKS_PER_SECOND = 16;
    /** The clock starts at 8:00 in the morning. */
    public static final int START_CLOCK = 8 * 3600;

    // agent kinds
    public static final byte NONE = 0, CIV = 1, ZOMBIE = 2, POLICE = 3, ARMY = 4;
    // civilian states
    public static final byte CALM = 0, FLEE = 1, EVAC = 2;
    // zombie states
    public static final byte WANDER = 0, CHASE = 1, INVESTIGATE = 2;
    // unit states
    public static final byte HOLD = 0, MOVE = 1;

    // tuning (meters, meters per second, game seconds)
    static final float CIV_WALK = 0.7f, CIV_EVAC = 1.5f, CIV_RUN = 3.2f, CIV_TIRED = 1.8f;
    static final float Z_WANDER = 0.8f, Z_HUNT = 2.0f, Z_INVESTIGATE = 2.2f, Z_CHASE = 3.1f;
    static final float UNIT_SPEED = 2.2f;
    static final float CIV_SEE = 18, PANIC_SPREAD = 12, Z_SEE = 30, Z_LOSE = 32, BITE_RANGE = 1.2f;
    static final float NOISE_Z = 120, NOISE_CIV = 80;
    static final float[] BITE_CHANCE = {0, 0.7f, 0, 0.35f, 0.15f};
    static final float[] RANGE = {0, 0, 0, 25, 40};
    static final float[] ACCURACY = {0, 0, 0, 0.5f, 0.75f};
    static final int[] FIRE_TICKS = {0, 0, 0, 6, 3};
    static final int BITE_TICKS = 6;
    static final int INCUBATION_MIN = 160, INCUBATION_RANGE = 200; // 40-90 s
    public static final int SQUAD_SIZE_POLICE = 4, SQUAD_SIZE_ARMY = 6;
    public static final int ZONE_CAPACITY = 250;
    /** The town can't be told to leave until the outbreak is confirmed: this many game seconds in. */
    public static final int ALARM_READY = 180;
    public static final float ZONE_RADIUS = 12;
    static final int ROADBLOCK_HP = 600;
    static final float ROADBLOCK_RADIUS = 7;

    // outcomes
    public static final int RUNNING = 0, CONTAINED = 1, TOWN_EMPTY = 2, TIME_UP = 3, ENDED = 4;

    public final Town town;
    public final Scenario scenario;
    final int W, H;

    // ------------------------------------------------------------------ agents
    public final int cap;
    public int n;
    public final float[] x, y, px, py;
    /** Home (civilians), the investigate point (zombies), the formation slot (units). */
    final float[] hx, hy;
    /** Where a calm civilian or a wandering zombie is walking to. */
    final float[] wx, wy;
    public final byte[] kind, state;
    /** Steps until an infected person turns (0: not infected). */
    public final int[] infect;
    /** The agent being chased (zombies) or fled from (civilians), or -1. */
    final int[] target;
    /** Steps until the next bite, shot or new wander goal. */
    final int[] cool;
    final float[] stamina;
    /** A chasing zombie's closest approach to its target so far (it gives up if it stops getting closer). */
    final float[] chaseBest;
    /** The squad of a police officer or soldier, or -1. */
    public final short[] squadOf;
    private final int[] free;
    private int freeTop;

    // ------------------------------------------------------------------ squads, roadblocks, safe zones
    public static final int MAX_SQUADS = 32, MAX_ROADBLOCKS = 64, MAX_ZONES = 8;
    public int squads;
    public final byte[] squadKind = new byte[MAX_SQUADS];
    public final float[] squadX = new float[MAX_SQUADS], squadY = new float[MAX_SQUADS];
    public final int[] squadAlive = new int[MAX_SQUADS];
    public final boolean[] squadMoving = new boolean[MAX_SQUADS];
    final int[] squadNoise = new int[MAX_SQUADS];
    private final short[][] squadField = new short[MAX_SQUADS][];

    public int roadblocks;
    public final float[] rbX = new float[MAX_ROADBLOCKS], rbY = new float[MAX_ROADBLOCKS];
    public final int[] rbHp = new int[MAX_ROADBLOCKS];
    /** The roadblock (index + 1) on each cell, or 0. */
    public final byte[] barrier;

    public static final int ZONE_OPEN = 0, ZONE_FULL = 1, ZONE_BREACHED = 2;
    public int zones;
    public final float[] zoneX = new float[MAX_ZONES];
    public final float[] zoneY = new float[MAX_ZONES];
    public final int[] zoneCount = new int[MAX_ZONES], zoneStatus = new int[MAX_ZONES];
    final int[] zoneClear = new int[MAX_ZONES], zoneCarriers = new int[MAX_ZONES];
    final int[][] zoneCarrierTick = new int[MAX_ZONES][ZONE_CAPACITY];
    public final boolean[] zoneDefended = new boolean[MAX_ZONES];
    public final int[] zoneZombies = new int[MAX_ZONES];
    /** Safe zone (index + 1) of each cell, or 0. */
    final byte[] zoneCell;

    // ------------------------------------------------------------------ the counts
    public int tick;
    public final Rng rng;
    public int budget;
    public boolean alarm;
    public int population, evacuated, breaches, killed, unitsLost, everInfected, shelteredLost, peakZombies;
    public int civs, zombies, units, infectedHumans;
    public int outcome = RUNNING;

    // ------------------------------------------------------------------ fields
    static final short FAR = Short.MAX_VALUE;
    /** Steps to the nearest open exit or safe zone, per cell. */
    public final short[] evac;
    boolean evacDirty;
    /** The zombies' scent: coarse 16 m cells, steps to the nearest person. */
    static final int COARSE = 4, HUNT_DEPTH = 150;
    final int CW, CH;
    /**
     * The scent is kept per region: the open cells of a coarse cell that join up (a stream or a wall can split a
     * coarse cell in two, and a zombie on one side can't use the way out of the other). nodeOf gives each open cell's
     * region (-1: solid, or a roadblock); a region's links (up to MAX_LINKS) lead to the regions next to it, through a
     * fine cell on the far side.
     */
    int[] nodeOf;
    int nodes;
    static final int MAX_LINKS = 12;
    int[] linkTo, linkCell;
    int[] linkN;
    short[] hunt;
    private final int[] queue;
    private final short[][] fieldPool = new short[4][];

    // ------------------------------------------------------------------ the spatial hash
    static final float BUCKET = 16;
    final int BW, BH;
    final int[] headH, headZ, next;

    // ------------------------------------------------------------------ commands
    public static final int C_MOVE = 1, C_ROADBLOCK = 2, C_POLICE = 3, C_ARMY = 4, C_ALARM = 5;
    private int[] pending = new int[64];
    private int pendingN;
    /** Every command applied: tick, type, squad, x bits, y bits. */
    public int[] log = new int[160];
    public int logN;

    // ------------------------------------------------------------------ for the screen (not part of the game state)
    public static final int FX = 128;
    public final float[] fxX0 = new float[FX], fxY0 = new float[FX], fxX1 = new float[FX], fxY1 = new float[FX];
    public final int[] fxTick = new int[FX];
    public int fxN;
    public static final int CORPSES = 512;
    public final float[] corpseX = new float[CORPSES], corpseY = new float[CORPSES];
    public final int[] corpseTick = new int[CORPSES];
    public int corpseN;
    /** News for the screen: what happened (E_*), and to which zone, squad or roadblock. */
    public static final int E_ZONE_FULL = 1, E_ZONE_BREACHED = 2, E_ROADBLOCK_DOWN = 3, E_SQUAD_LOST = 4, E_BREACH = 5,
            E_ZONE_REOPENED = 7;
    public final int[] events = new int[64];
    public int eventsN;

    // noise this step
    private final float[] noiseX = new float[MAX_SQUADS], noiseY = new float[MAX_SQUADS];
    private int noiseN;

    // ------------------------------------------------------------------ setting up

    /** A fresh game: the town's people, then the plan's units, roadblocks and safe zones, then patient zero. */
    public Sim(Town town, Scenario sc, Plan plan) {
        this(town, sc, sc.population + plan.count(Plan.POLICE) * SQUAD_SIZE_POLICE + plan.count(Plan.ARMY) * SQUAD_SIZE_ARMY
                + 64 * SQUAD_SIZE_ARMY + 400);
        budget = sc.budget - plan.spent();
        for (Plan.Item it : plan.items) {
            if (it.kind == Plan.ZONE) addZone(it.x, it.y);
            else if (it.kind == Plan.ROADBLOCK) addRoadblock(it.x, it.y);
        }
        computeEvac();
        spawnCivilians(sc.population);
        for (Plan.Item it : plan.items) {
            if (it.kind == Plan.POLICE) addSquad(POLICE, it.x, it.y);
            else if (it.kind == Plan.ARMY) addSquad(ARMY, it.x, it.y);
        }
        float pzx = sc.pzFixed ? sc.pzX : plan.pzX, pzy = sc.pzFixed ? sc.pzY : plan.pzY;
        if (sc.pzFixed && pzx < 0) {
            float[] p = defaultPatientZero(town, sc.seed);
            pzx = p[0];
            pzy = p[1];
        }
        if (pzx < 0 && n > 0) {
            int h = rng.nextInt(n);
            pzx = x[h];
            pzy = y[h];
        }
        for (int k = 0; k < sc.pzCount; k++) {
            int best = -1;
            float bd = Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (kind[i] != CIV) continue;
                float d = d2(x[i], y[i], pzx, pzy);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            if (best < 0) break;
            civs--;
            turn(best);
            everInfected++;
        }
        // and a few already bitten nearby, who don't know it yet
        for (int k = 0; k < sc.pzCount * 2; k++) {
            int best = -1;
            float bd = 200 * 200;
            for (int i = 0; i < n; i++) {
                if (kind[i] != CIV || infect[i] != 0) continue;
                float d = d2(x[i], y[i], pzx, pzy);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            if (best < 0) break;
            infect[best] = INCUBATION_MIN + rng.nextInt(INCUBATION_RANGE);
            infectedHumans++;
            everInfected++;
        }
        computeHunt();
        System.arraycopy(x, 0, px, 0, n);
        System.arraycopy(y, 0, py, 0, n);
    }

    /** Empty arrays for a game of up to cap agents (a fresh game, or one being loaded). */
    private Sim(Town town, Scenario sc, int cap) {
        this.town = town;
        this.scenario = sc;
        W = town.W;
        H = town.H;
        this.cap = cap;
        x = new float[cap];
        y = new float[cap];
        px = new float[cap];
        py = new float[cap];
        hx = new float[cap];
        hy = new float[cap];
        wx = new float[cap];
        wy = new float[cap];
        kind = new byte[cap];
        state = new byte[cap];
        infect = new int[cap];
        target = new int[cap];
        cool = new int[cap];
        stamina = new float[cap];
        chaseBest = new float[cap];
        squadOf = new short[cap];
        next = new int[cap];
        free = new int[cap];
        Arrays.fill(target, -1);
        Arrays.fill(squadOf, (short) -1);
        rng = new Rng(sc.seed);
        barrier = new byte[W * H];
        zoneCell = new byte[W * H];
        evac = new short[W * H];
        queue = new int[W * H];
        CW = (W + COARSE - 1) / COARSE;
        CH = (H + COARSE - 1) / COARSE;
        nodeOf = new int[W * H];
        regions();
        BW = (int) Math.ceil(town.sizeM() / BUCKET);
        BH = BW;
        headH = new int[BW * BH];
        headZ = new int[BW * BH];
        population = sc.population;
    }

    /**
     * Where a mission's fixed patient zero is when it names no spot: the home nearest the town's main place
     * (downtown), or a home picked from the seed if the town has no named place.
     */
    public static float[] defaultPatientZero(Town t, long seed) {
        float tx = -1, ty = -1;
        for (ZcmMap.Place p : t.places)
            if (p.kind == ZcmMap.P_TOWN || p.kind == ZcmMap.P_CITY) {
                tx = p.x;
                ty = p.y;
                break;
            }
        if (t.homeCell.length == 0) return new float[]{t.sizeM() / 2, t.sizeM() / 2};
        int best = new Rng(seed ^ 0x9E37L).nextInt(t.homeCell.length);
        if (tx >= 0) {
            float bd = Float.MAX_VALUE;
            for (int k = 0; k < t.homeCell.length; k++) {
                int c = t.homeCell[k];
                float d = d2((c % t.W + 0.5f) * Town.CELL, (c / t.W + 0.5f) * Town.CELL, tx, ty);
                if (d < bd) {
                    bd = d;
                    best = k;
                }
            }
        }
        int c = t.homeCell[best];
        return new float[]{(c % t.W + 0.5f) * Town.CELL, (c / t.W + 0.5f) * Town.CELL};
    }

    private void spawnCivilians(int count) {
        int homes = town.homeCell.length;
        if (homes == 0) return;
        float[] cum = new float[homes];
        float sum = 0;
        for (int k = 0; k < homes; k++) {
            sum += town.homeWeight[k];
            cum[k] = sum;
        }
        int made = 0;
        for (int tries = 0; made < count && tries < count * 4; tries++) {
            float r = rng.nextFloat() * sum;
            int lo = 0, hi = homes - 1;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (cum[mid] < r) lo = mid + 1;
                else hi = mid;
            }
            int c = town.homeCell[lo];
            if (evac[c] == FAR) continue;
            int i = alloc();
            if (i < 0) break;
            kind[i] = CIV;
            state[i] = CALM;
            x[i] = (c % W + 0.5f) * Town.CELL + rng.signed() * 1.5f;
            y[i] = (c / W + 0.5f) * Town.CELL + rng.signed() * 1.5f;
            hx[i] = x[i];
            hy[i] = y[i];
            wx[i] = x[i];
            wy[i] = y[i];
            stamina[i] = 1;
            cool[i] = rng.nextInt(60);
            civs++;
            made++;
        }
        population = made;
    }

    private int alloc() {
        if (freeTop > 0) return free[--freeTop];
        if (n >= cap) return -1;
        return n++;
    }

    private void release(int i) {
        kind[i] = NONE;
        state[i] = 0;
        infect[i] = 0;
        target[i] = -1;
        squadOf[i] = -1;
        free[freeTop++] = i;
    }

    private int addSquad(byte k, float sx, float sy) {
        if (squads >= MAX_SQUADS) return -1;
        int s = squads++;
        squadKind[s] = k;
        squadX[s] = sx;
        squadY[s] = sy;
        int size = k == ARMY ? SQUAD_SIZE_ARMY : SQUAD_SIZE_POLICE;
        for (int m = 0; m < size; m++) {
            int i = alloc();
            if (i < 0) break;
            kind[i] = k;
            state[i] = HOLD;
            squadOf[i] = (short) s;
            slot(i, s, m);
            x[i] = hx[i];
            y[i] = hy[i];
            px[i] = x[i];
            py[i] = y[i];
            stamina[i] = 1;
            squadAlive[s]++;
            units++;
        }
        return s;
    }

    /** Formation: member m of a squad stands in a small ring round the post (or on it, if that spot is solid). */
    private static final float[] SLOT = {0, 0, 4, 0, -4, 0, 0, 4, 0, -4, 3, 3, -3, -3, 3, -3};

    private void slot(int i, int s, int m) {
        float sx = squadX[s] + SLOT[(m % 8) * 2], sy = squadY[s] + SLOT[(m % 8) * 2 + 1];
        if (town.solidAt(sx, sy)) {
            sx = squadX[s];
            sy = squadY[s];
        }
        hx[i] = sx;
        hy[i] = sy;
    }

    private void addRoadblock(float bx, float by) {
        if (roadblocks >= MAX_ROADBLOCKS) return;
        int r = roadblocks++;
        rbX[r] = bx;
        rbY[r] = by;
        rbHp[r] = ROADBLOCK_HP;
        markBarrier(r, (byte) (r + 1));
    }

    private void markBarrier(int r, byte v) {
        int c0x = (int) ((rbX[r] - ROADBLOCK_RADIUS) / Town.CELL), c1x = (int) ((rbX[r] + ROADBLOCK_RADIUS) / Town.CELL);
        int c0y = (int) ((rbY[r] - ROADBLOCK_RADIUS) / Town.CELL), c1y = (int) ((rbY[r] + ROADBLOCK_RADIUS) / Town.CELL);
        for (int cy = Math.max(0, c0y); cy <= Math.min(H - 1, c1y); cy++)
            for (int cx = Math.max(0, c0x); cx <= Math.min(W - 1, c1x); cx++) {
                int c = cy * W + cx;
                if (town.solid(c)) continue;
                if (d2((cx + 0.5f) * Town.CELL, (cy + 0.5f) * Town.CELL, rbX[r], rbY[r]) > ROADBLOCK_RADIUS * ROADBLOCK_RADIUS) continue;
                if (v != 0 && barrier[c] != 0) continue;
                if (v == 0 && barrier[c] != r + 1) continue;
                barrier[c] = v;
                regionsDirty = true;
            }
    }

    private void addZone(float zx, float zy) {
        if (zones >= MAX_ZONES) return;
        int z = zones++;
        zoneX[z] = zx;
        zoneY[z] = zy;
        zoneStatus[z] = ZONE_OPEN;
        int r = (int) Math.ceil(ZONE_RADIUS / Town.CELL);
        int ccx = (int) (zx / Town.CELL), ccy = (int) (zy / Town.CELL);
        for (int cy = Math.max(0, ccy - r); cy <= Math.min(H - 1, ccy + r); cy++)
            for (int cx = Math.max(0, ccx - r); cx <= Math.min(W - 1, ccx + r); cx++) {
                int c = cy * W + cx;
                if (town.solid(c)) continue;
                if (d2((cx + 0.5f) * Town.CELL, (cy + 0.5f) * Town.CELL, zx, zy) > ZONE_RADIUS * ZONE_RADIUS) continue;
                zoneCell[c] = (byte) (z + 1);
            }
    }

    /** Where the zones are, as x, y pairs (for checking a new one's place). */
    public float[] zoneXY() {
        float[] o = new float[zones * 2];
        for (int z = 0; z < zones; z++) {
            o[z * 2] = zoneX[z];
            o[z * 2 + 1] = zoneY[z];
        }
        return o;
    }

    public int sheltered() {
        int s = 0;
        for (int z = 0; z < zones; z++) s += zoneCount[z];
        return s;
    }

    // ------------------------------------------------------------------ fields

    private boolean zOpen(int f) {
        return !town.solid(f) && barrier[f] == 0;
    }

    boolean regionsDirty;

    /** Splits the coarse cells into regions and links them (again after a roadblock goes up or down). */
    void regions() {
        Arrays.fill(nodeOf, -1);
        int nn = 0;
        for (int cy = 0; cy < CH; cy++)
            for (int cx = 0; cx < CW; cx++) {
                int fx0 = cx * COARSE, fy0 = cy * COARSE, fx1 = Math.min(W, fx0 + COARSE), fy1 = Math.min(H, fy0 + COARSE);
                for (int fy = fy0; fy < fy1; fy++)
                    for (int fx = fx0; fx < fx1; fx++) {
                        int f = fy * W + fx;
                        if (nodeOf[f] >= 0 || !zOpen(f)) continue;
                        // flood this region within the coarse cell
                        int head = 0, tail = 0;
                        nodeOf[f] = nn;
                        queue[tail++] = f;
                        while (head < tail) {
                            int g = queue[head++], gx = g % W, gy = g / W;
                            for (int d = 0; d < 4; d++) {
                                int nx = gx + DX8[d], ny = gy + DY8[d];
                                if (nx < fx0 || ny < fy0 || nx >= fx1 || ny >= fy1) continue;
                                int h2 = ny * W + nx;
                                if (nodeOf[h2] < 0 && zOpen(h2)) {
                                    nodeOf[h2] = nn;
                                    queue[tail++] = h2;
                                }
                            }
                        }
                        nn++;
                    }
            }
        nodes = nn;
        if (linkN == null || linkN.length < nn) {
            int capN = nn + nn / 8 + 64;
            linkN = new int[capN];
            linkTo = new int[capN * MAX_LINKS];
            linkCell = new int[capN * MAX_LINKS];
            short[] old = hunt;
            hunt = new short[capN];
            Arrays.fill(hunt, FAR);
            if (old != null) System.arraycopy(old, 0, hunt, 0, Math.min(old.length, capN));
        }
        Arrays.fill(linkN, 0, nn, 0);
        // links: every open pair of cells across a coarse edge joins two regions
        for (int fy = 0; fy < H; fy++)
            for (int fx = 0; fx < W; fx++) {
                int f = fy * W + fx, a = nodeOf[f];
                if (a < 0) continue;
                if (fx + 1 < W && (fx + 1) % COARSE == 0) link(a, f, nodeOf[f + 1], f + 1);
                if (fy + 1 < H && (fy + 1) % COARSE == 0) link(a, f, nodeOf[f + W], f + W);
            }
        regionsDirty = false;
    }

    private void link(int a, int fa, int b, int fb) {
        if (b < 0 || a == b) return;
        addLink(a, b, fb);
        addLink(b, a, fa);
    }

    private void addLink(int a, int b, int far) {
        int base = a * MAX_LINKS, n0 = linkN[a];
        for (int k = 0; k < n0; k++)
            if (linkTo[base + k] == b) {
                // keep the crossing nearest the middle of the opening: the second of three, and so on
                if ((linkCell[base + k] >>> 30) == 0) linkCell[base + k] = far | (1 << 30);
                return;
            }
        if (n0 >= MAX_LINKS) return;
        linkTo[base + n0] = b;
        linkCell[base + n0] = far;
        linkN[a] = n0 + 1;
    }

    private static final int[] DX8 = {1, -1, 0, 0, 1, 1, -1, -1}, DY8 = {0, 0, 1, -1, 1, -1, 1, -1};

    /** Breadth-first steps (8 ways, no corner cutting) from the cells already at 0 in f, over open cells. */
    private void bfs(short[] f, int tail) {
        for (int head = 0; head < tail; head++) {
            int i = queue[head], cx = i % W, cy = i / W;
            short nd = (short) Math.min(FAR - 1, f[i] + 1);
            for (int d = 0; d < 8; d++) {
                int nx = cx + DX8[d], ny = cy + DY8[d];
                if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
                int j = ny * W + nx;
                if (f[j] != FAR || town.solid(j)) continue;
                if (d >= 4 && (town.solid(cy * W + nx) || town.solid(ny * W + cx))) continue;
                f[j] = nd;
                queue[tail++] = j;
            }
        }
    }

    /** Steps to the nearest open exit or open safe zone, from every cell. */
    void computeEvac() {
        Arrays.fill(evac, FAR);
        int tail = 0;
        for (Town.Exit e : town.exits)
            for (int c : e.cells)
                if (evac[c] == FAR) {
                    evac[c] = 0;
                    queue[tail++] = c;
                }
        for (int c = 0; c < W * H; c++) {
            int z = zoneCell[c] - 1;
            if (z >= 0 && zoneStatus[z] == ZONE_OPEN && evac[c] == FAR) {
                evac[c] = 0;
                queue[tail++] = c;
            }
        }
        bfs(evac, tail);
        evacDirty = false;
    }

    /** Steps (between regions) to the nearest region with a person in it, up to HUNT_DEPTH. */
    void computeHunt() {
        if (regionsDirty) regions();
        Arrays.fill(hunt, 0, nodes, FAR);
        int tail = 0;
        for (int i = 0; i < n; i++) {
            byte k = kind[i];
            // the scent of people where they stay put (not of those running past: that leads nowhere)
            if (k == NONE || k == ZOMBIE || infect[i] != 0 || (k == CIV && state[i] == FLEE)) continue;
            int c = nodeOf[town.cellAt(x[i], y[i])];
            if (c >= 0 && hunt[c] == FAR) {
                hunt[c] = 0;
                queue[tail++] = c;
            }
        }
        for (int head = 0; head < tail; head++) {
            int c = queue[head];
            if (hunt[c] >= HUNT_DEPTH) continue;
            short nd = (short) (hunt[c] + 1);
            int base = c * MAX_LINKS;
            for (int k = 0; k < linkN[c]; k++) {
                int b = linkTo[base + k];
                if (hunt[b] != FAR) continue;
                hunt[b] = nd;
                queue[tail++] = b;
            }
        }
    }

    /** The scent where (ax, ay) is (for tests and probes). */
    public int huntAt(float ax, float ay) {
        int c = nodeOf[town.cellAt(ax, ay)];
        return c < 0 ? FAR : hunt[c];
    }

    /** A squad's way to its post: steps from the post over open cells (units walk through roadblocks). */
    private void computeSquadField(int s) {
        short[] f = squadField[s];
        if (f == null) {
            for (int k = 0; k < fieldPool.length && f == null; k++) {
                if (fieldPool[k] != null) {
                    f = fieldPool[k];
                    fieldPool[k] = null;
                }
            }
            if (f == null) f = new short[W * H];
            squadField[s] = f;
        }
        Arrays.fill(f, FAR);
        int c = town.cellAt(squadX[s], squadY[s]);
        f[c] = 0;
        queue[0] = c;
        bfs(f, 1);
    }

    private void releaseSquadField(int s) {
        short[] f = squadField[s];
        if (f == null) return;
        squadField[s] = null;
        for (int k = 0; k < fieldPool.length; k++)
            if (fieldPool[k] == null) {
                fieldPool[k] = f;
                return;
            }
    }

    // ------------------------------------------------------------------ the spatial hash

    private void rebuildHash() {
        Arrays.fill(headH, -1);
        Arrays.fill(headZ, -1);
        for (int i = n - 1; i >= 0; i--) {
            byte k = kind[i];
            if (k == NONE) continue;
            int b = bucketOf(x[i], y[i]);
            if (k == ZOMBIE) {
                next[i] = headZ[b];
                headZ[b] = i;
            } else {
                next[i] = headH[b];
                headH[b] = i;
            }
        }
    }

    private int bucketOf(float ax, float ay) {
        int bx = Math.max(0, Math.min(BW - 1, (int) (ax / BUCKET))), by = Math.max(0, Math.min(BH - 1, (int) (ay / BUCKET)));
        return by * BW + bx;
    }

    /** The nearest zombie within r of (ax, ay) (with a clear line from there, if los), or -1. */
    int nearestZombie(float ax, float ay, float r, boolean los) {
        int bx0 = Math.max(0, (int) ((ax - r) / BUCKET)), bx1 = Math.min(BW - 1, (int) ((ax + r) / BUCKET));
        int by0 = Math.max(0, (int) ((ay - r) / BUCKET)), by1 = Math.min(BH - 1, (int) ((ay + r) / BUCKET));
        int best = -1;
        float bd = r * r;
        for (int by = by0; by <= by1; by++)
            for (int bx = bx0; bx <= bx1; bx++)
                for (int j = headZ[by * BW + bx]; j >= 0; j = next[j]) {
                    if (kind[j] != ZOMBIE) continue;
                    float d = d2(x[j], y[j], ax, ay);
                    if (d < bd && (!los || clearLine(ax, ay, x[j], y[j]))) {
                        bd = d;
                        best = j;
                    }
                }
        return best;
    }

    /** The nearest uninfected person within r in sight (zombies can tell who's bitten), or -1. */
    int nearestHuman(float ax, float ay, float r) {
        int bx0 = Math.max(0, (int) ((ax - r) / BUCKET)), bx1 = Math.min(BW - 1, (int) ((ax + r) / BUCKET));
        int by0 = Math.max(0, (int) ((ay - r) / BUCKET)), by1 = Math.min(BH - 1, (int) ((ay + r) / BUCKET));
        int best = -1;
        float bd = r * r;
        for (int by = by0; by <= by1; by++)
            for (int bx = bx0; bx <= bx1; bx++)
                for (int j = headH[by * BW + bx]; j >= 0; j = next[j]) {
                    if (infect[j] != 0 || kind[j] == NONE || kind[j] == ZOMBIE) continue;
                    float d = d2(x[j], y[j], ax, ay);
                    if (d < bd && clearLine(ax, ay, x[j], y[j])) {
                        bd = d;
                        best = j;
                    }
                }
        return best;
    }

    /** No building or water on the line (sampled every 2 m). */
    boolean clearLine(float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        int steps = (int) len + 1;
        for (int s = 1; s < steps; s++) {
            float t = s / (float) steps;
            if (town.solidAt(ax + dx * t, ay + dy * t)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ commands

    /** Asks for something to happen at the start of the next step (from the screen, or a replay). */
    public void command(int type, int squad, float cx, float cy) {
        if (pendingN + 4 > pending.length) pending = Arrays.copyOf(pending, pending.length * 2);
        pending[pendingN++] = type;
        pending[pendingN++] = squad;
        pending[pendingN++] = Float.floatToIntBits(cx);
        pending[pendingN++] = Float.floatToIntBits(cy);
    }

    /** What a live placement costs. */
    public static int liveCost(int type) {
        return type == C_ROADBLOCK ? Plan.COST[Plan.ROADBLOCK] : type == C_POLICE ? Plan.COST[Plan.POLICE]
                : type == C_ARMY ? Plan.COST[Plan.ARMY] : 0;
    }

    private void apply(int type, int s, float cx, float cy) {
        switch (type) {
            case C_MOVE:
                if (s < 0 || s >= squads || squadAlive[s] == 0) return;
                if (town.solidAt(cx, cy) || town.reach[town.cellAt(cx, cy)] == 0) return;
                squadX[s] = cx;
                squadY[s] = cy;
                squadMoving[s] = true;
                computeSquadField(s);
                int m = 0;
                for (int i = 0; i < n; i++)
                    if (squadOf[i] == s && (kind[i] == POLICE || kind[i] == ARMY)) {
                        slot(i, s, m++);
                        state[i] = MOVE;
                    }
                break;
            case C_ROADBLOCK:
            case C_POLICE:
            case C_ARMY: {
                int cost = liveCost(type);
                if (budget < cost) return;
                int pk = type == C_ROADBLOCK ? Plan.ROADBLOCK : type == C_POLICE ? Plan.POLICE : Plan.ARMY;
                if (Plan.invalid(town, pk, cx, cy, null, null, 0) != null) return;
                if (type == C_ROADBLOCK) {
                    for (int r = 0; r < roadblocks; r++) if (rbHp[r] > 0 && d2(rbX[r], rbY[r], cx, cy) < 14 * 14) return;
                    if (roadblocks >= MAX_ROADBLOCKS) return;
                    addRoadblock(cx, cy);
                } else {
                    if (squads >= MAX_SQUADS) return;
                    addSquad(type == C_POLICE ? POLICE : ARMY, cx, cy);
                }
                budget -= cost;
                break;
            }
            case C_ALARM:
                if (alarm || seconds() < ALARM_READY) return;
                alarm = true;
                for (int i = 0; i < n; i++) if (kind[i] == CIV && state[i] == CALM) state[i] = EVAC;
                break;
            default:
        }
    }

    // ------------------------------------------------------------------ one step

    public void step() {
        if (outcome != RUNNING) return;
        for (int k = 0; k + 3 < pendingN; k += 4) {
            if (logN + 5 > log.length) log = Arrays.copyOf(log, log.length * 2);
            log[logN++] = tick;
            log[logN++] = pending[k];
            log[logN++] = pending[k + 1];
            log[logN++] = pending[k + 2];
            log[logN++] = pending[k + 3];
            apply(pending[k], pending[k + 1], Float.intBitsToFloat(pending[k + 2]), Float.intBitsToFloat(pending[k + 3]));
        }
        pendingN = 0;
        System.arraycopy(x, 0, px, 0, n);
        System.arraycopy(y, 0, py, 0, n);
        rebuildHash();
        if (tick % 8 == 0) computeHunt();
        noiseN = 0;
        for (int i = 0; i < n; i++) {
            switch (kind[i]) {
                case CIV: civ(i); break;
                case ZOMBIE: zombie(i); break;
                case POLICE:
                case ARMY: unit(i); break;
                default:
            }
        }
        for (int s = 0; s < squads; s++) if (squadNoise[s] > 0) squadNoise[s]--;
        noise();
        zonesStep();
        if (evacDirty) computeEvac();
        tick++;
        if (zombies > peakZombies) peakZombies = zombies;
        if (zombies == 0 && infectedHumans == 0) outcome = CONTAINED;
        else if (civs == 0 && pendingCarriers() == 0) outcome = TOWN_EMPTY;
        else if (tick * DT >= scenario.timeLimit) outcome = TIME_UP;
    }

    private int pendingCarriers() {
        int c = 0;
        for (int z = 0; z < zones; z++) c += zoneCarriers[z];
        return c;
    }

    /** The player ends the operation early. */
    public void end() {
        if (outcome == RUNNING) outcome = ENDED;
    }

    private void event(int type, int arg) {
        if (eventsN + 2 > events.length) return;
        events[eventsN++] = type;
        events[eventsN++] = arg;
    }

    // ------------------------------------------------------------------ people

    private void civ(int i) {
        if (infect[i] > 0 && --infect[i] == 0) {
            civs--;
            infectedHumans--;
            turn(i);
            return;
        }
        // look round every fourth step
        if (((tick + i) & 3) == 0) {
            int z = nearestZombie(x[i], y[i], CIV_SEE, false);
            // a calm person doesn't always notice at once
            if (z >= 0 && state[i] != FLEE && d2(x[i], y[i], x[z], y[z]) > 36 && rng.chance(0.5f)) z = -1;
            if (z >= 0) {
                target[i] = z;
                if (state[i] != FLEE) panic(i);
            } else if (target[i] >= 0 && (kind[target[i]] != ZOMBIE || d2(x[i], y[i], x[target[i]], y[target[i]]) > CIV_SEE * CIV_SEE)) {
                target[i] = -1;
            }
        }
        int c = town.cellAt(x[i], y[i]);
        float speed;
        float dx, dy;
        if (state[i] == CALM) {
            if (cool[i] > 0) {
                cool[i]--;
                return;
            }
            dx = wx[i] - x[i];
            dy = wy[i] - y[i];
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < 1) {
                newWander(i, hx[i], hy[i], 24);
                cool[i] = 20 + rng.nextInt(100);
                return;
            }
            if (!move(i, dx / d, dy / d, CIV_WALK, false)) {
                newWander(i, hx[i], hy[i], 24);
                cool[i] = 10 + rng.nextInt(40);
            }
            recover(i);
            return;
        }
        // fleeing or evacuating: along the way out, away from the nearest zombie
        boolean running = state[i] == FLEE && stamina[i] > 0;
        if (state[i] == FLEE) {
            if (stamina[i] > 0) {
                stamina[i] -= DT / 60f;
                if (stamina[i] <= 0) stamina[i] = -0.3f; // tired: walk until rested
            } else recover(i);
        } else recover(i);
        speed = running ? CIV_RUN : state[i] == FLEE ? CIV_TIRED : CIV_EVAC;
        dx = 0;
        dy = 0;
        if (evac[c] != FAR) {
            int nb = downhill(evac, c);
            if (nb >= 0) {
                dx = (nb % W + 0.5f) * Town.CELL - x[i];
                dy = (nb / W + 0.5f) * Town.CELL - y[i];
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (d > 0) {
                    dx /= d;
                    dy /= d;
                }
            }
        }
        int t = target[i];
        if (t >= 0 && kind[t] == ZOMBIE) {
            float ax = x[i] - x[t], ay = y[i] - y[t];
            float d = (float) Math.sqrt(ax * ax + ay * ay);
            if (d > 0.01f && d < 20) {
                float w = 1.2f * (1 - d / 20);
                dx += ax / d * w;
                dy += ay / d * w;
            }
        }
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) {
            // nowhere to go: mill about
            if (cool[i] > 0) cool[i]--;
            else {
                newWander(i, x[i], y[i], 12);
                cool[i] = 20;
            }
            dx = wx[i] - x[i];
            dy = wy[i] - y[i];
            len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 0.5f) return;
            speed = CIV_WALK;
        }
        move(i, dx / len, dy / len, speed, false);
        arrive(i);
    }

    private void recover(int i) {
        if (stamina[i] < 1) stamina[i] = Math.min(1, stamina[i] + DT / 60f);
    }

    /** A person who has seen a zombie runs, and so do the calm people near them (but they don't spread it further). */
    private void panic(int i) {
        state[i] = FLEE;
        float r = PANIC_SPREAD;
        int bx0 = Math.max(0, (int) ((x[i] - r) / BUCKET)), bx1 = Math.min(BW - 1, (int) ((x[i] + r) / BUCKET));
        int by0 = Math.max(0, (int) ((y[i] - r) / BUCKET)), by1 = Math.min(BH - 1, (int) ((y[i] + r) / BUCKET));
        for (int by = by0; by <= by1; by++)
            for (int bx = bx0; bx <= bx1; bx++)
                for (int j = headH[by * BW + bx]; j >= 0; j = next[j])
                    if (kind[j] == CIV && state[j] != FLEE && d2(x[i], y[i], x[j], y[j]) < r * r) state[j] = FLEE;
    }

    /** Out through an exit, or into an open safe zone. */
    private void arrive(int i) {
        int c = town.cellAt(x[i], y[i]);
        if (town.exitCell[c] != 0) {
            if (infect[i] == 0) evacuated++;
            else {
                breaches++;
                infectedHumans--;
                event(E_BREACH, 0);
            }
            civs--;
            release(i);
            return;
        }
        int z = zoneCell[c] - 1;
        if (z >= 0 && zoneStatus[z] == ZONE_OPEN) {
            if (infect[i] > 0) {
                zoneCarrierTick[z][zoneCarriers[z]++] = tick + infect[i];
                infectedHumans--;
            }
            zoneCount[z]++;
            civs--;
            release(i);
            if (zoneCount[z] >= ZONE_CAPACITY) {
                zoneStatus[z] = ZONE_FULL;
                evacDirty = true;
                event(E_ZONE_FULL, z);
            }
        }
    }

    private void newWander(int i, float ax, float ay, float r) {
        for (int k = 0; k < 4; k++) {
            float gx = ax + rng.signed() * r, gy = ay + rng.signed() * r;
            if (!town.solidAt(gx, gy)) {
                wx[i] = gx;
                wy[i] = gy;
                return;
            }
        }
        wx[i] = x[i];
        wy[i] = y[i];
    }

    /** The neighboring cell lowest in a field (8 ways, no corner cutting), or -1 if none is lower. */
    private int downhill(short[] f, int c) {
        int cx = c % W, cy = c / W, best = -1;
        short bd = f[c];
        for (int d = 0; d < 8; d++) {
            int nx = cx + DX8[d], ny = cy + DY8[d];
            if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
            int j = ny * W + nx;
            if (f[j] >= bd) continue;
            if (d >= 4 && (town.solid(cy * W + nx) || town.solid(ny * W + cx))) continue;
            bd = f[j];
            best = j;
        }
        return best;
    }

    /**
     * Moves an agent along (dx, dy) (a unit vector) at a speed, sliding along walls. Zombies can't go through
     * roadblocks: they batter them instead. Returns false if it couldn't move at all.
     */
    private boolean move(int i, float dx, float dy, float speed, boolean isZombie) {
        float step = speed * DT;
        float nx = x[i] + dx * step, ny = y[i] + dy * step;
        if (open(nx, ny, isZombie)) {
            x[i] = nx;
            y[i] = ny;
            return true;
        }
        if (isZombie) batter(nx, ny);
        if (Math.abs(dx) > 0.05f && open(nx, y[i], isZombie)) {
            x[i] = nx;
            return true;
        }
        if (Math.abs(dy) > 0.05f && open(x[i], ny, isZombie)) {
            y[i] = ny;
            return true;
        }
        return false;
    }

    private boolean open(float ax, float ay, boolean isZombie) {
        if (ax < 0 || ay < 0 || ax >= town.sizeM() || ay >= town.sizeM()) return false;
        int c = ((int) (ay / Town.CELL)) * W + (int) (ax / Town.CELL);
        if (town.solid(c)) return false;
        return !isZombie || barrier[c] == 0;
    }

    private void batter(float ax, float ay) {
        if (ax < 0 || ay < 0 || ax >= town.sizeM() || ay >= town.sizeM()) return;
        int r = barrier[town.cellAt(ax, ay)] - 1;
        if (r < 0 || rbHp[r] <= 0) return;
        if (--rbHp[r] <= 0) {
            markBarrier(r, (byte) 0);
            event(E_ROADBLOCK_DOWN, r);
        }
    }

    // ------------------------------------------------------------------ zombies

    /** A person becomes a zombie where they stand. */
    private void turn(int i) {
        byte was = kind[i];
        if (was == POLICE || was == ARMY) {
            int s = squadOf[i];
            if (s >= 0) {
                squadAlive[s]--;
                if (squadAlive[s] == 0) {
                    event(E_SQUAD_LOST, s);
                    releaseSquadField(s);
                }
            }
            units--;
            unitsLost++;
        }
        kind[i] = ZOMBIE;
        state[i] = WANDER;
        infect[i] = 0;
        target[i] = -1;
        squadOf[i] = -1;
        cool[i] = 4;
        wx[i] = x[i];
        wy[i] = y[i];
        zombies++;
    }

    private void zombie(int i) {
        if (cool[i] > 0) cool[i]--;
        int t = target[i];
        if (t >= 0 && (kind[t] == NONE || kind[t] == ZOMBIE || infect[t] != 0
                || d2(x[i], y[i], x[t], y[t]) > Z_LOSE * Z_LOSE)) {
            target[i] = t = -1;
        }
        if (((tick + i) & 3) == 0 && t < 0 && cool[i] == 0) {
            t = nearestHuman(x[i], y[i], Z_SEE);
            target[i] = t;
            if (t >= 0) {
                state[i] = CHASE;
                chaseBest[i] = d2(x[i], y[i], x[t], y[t]);
            }
        }
        if (t >= 0) {
            float dx = x[t] - x[i], dy = y[t] - y[i];
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < BITE_RANGE) {
                if (cool[i] == 0) bite(i, t);
                return;
            }
            boolean stuck = false;
            if (((tick + i) & 15) == 0) {
                // every 4 s: closer than before, or it's no use
                if (d * d < chaseBest[i] - 9) chaseBest[i] = d * d;
                else stuck = true;
            }
            if (stuck || !move(i, dx / d, dy / d, Z_CHASE, true) && !followHunt(i, Z_CHASE * 0.7f) && !stepToward(i, t, Z_CHASE * 0.7f)) {
                // can't get at them from here: give up for a while
                target[i] = -1;
                state[i] = WANDER;
                cool[i] = 40;
                newWander(i, x[i], y[i], 30);
            }
            return;
        }
        if (state[i] == CHASE) state[i] = WANDER;
        if (state[i] == INVESTIGATE) {
            float dx = hx[i] - x[i], dy = hy[i] - y[i];
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < 8) {
                state[i] = WANDER;
            } else if (!move(i, dx / d, dy / d, Z_INVESTIGATE, true) && !followHunt(i, Z_INVESTIGATE)) {
                state[i] = WANDER;
            }
            return;
        }
        if (followHunt(i, Z_HUNT)) return;
        float dx = wx[i] - x[i], dy = wy[i] - y[i];
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < 1 || cool[i] == 0 && ((tick + i) & 127) == 0) {
            newWander(i, x[i], y[i], 30);
            return;
        }
        if (!move(i, dx / d, dy / d, Z_WANDER, true)) newWander(i, x[i], y[i], 30);
    }

    /** Follows the scent toward people, through the openings between coarse cells; false if there's none here. */
    private boolean followHunt(int i, float speed) {
        int c = nodeOf[town.cellAt(x[i], y[i])];
        if (c < 0) return false;
        short h = hunt[c];
        if (h == FAR || h == 0) return false;
        int far = -1, base = c * MAX_LINKS;
        short bd = h;
        for (int k = 0; k < linkN[c]; k++) {
            int b = linkTo[base + k];
            if (hunt[b] < bd) {
                bd = hunt[b];
                far = linkCell[base + k] & 0x3FFFFFFF;
            }
        }
        if (far < 0) return false;
        // within the region, step by step (it may be bent round a corner) to the cell next to the crossing
        int here = town.cellAt(x[i], y[i]), goal = far;
        int entry = -1;
        for (int d = 0; d < 4 && entry < 0; d++) {
            int nx = far % W + DX8[d], ny = far / W + DY8[d];
            if (nx >= 0 && ny >= 0 && nx < W && ny < H && nodeOf[ny * W + nx] == c) entry = ny * W + nx;
        }
        if (entry >= 0 && entry != here) {
            int st = localStep(c, here, entry);
            if (st >= 0) goal = st;
        }
        float tx = (goal % W + 0.5f) * Town.CELL, ty = (goal / W + 0.5f) * Town.CELL;
        float dx = tx - x[i], dy = ty - y[i];
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < 0.01f) return false;
        if (move(i, dx / d, dy / d, speed, true)) return true;
        // stuck on a corner: a step sideways
        float sx = rng.signed(), sy = rng.signed();
        float sl = (float) Math.sqrt(sx * sx + sy * sy);
        if (sl > 0.01f) move(i, sx / sl, sy / sl, speed, true);
        return true;
    }

    /** Round a corner toward someone in the same region; false if they're in another one. */
    private boolean stepToward(int i, int t, float speed) {
        int here = town.cellAt(x[i], y[i]), there = town.cellAt(x[t], y[t]);
        int reg = nodeOf[here];
        if (reg < 0 || nodeOf[there] != reg || here == there) return false;
        int st = localStep(reg, here, there);
        if (st < 0) return false;
        float dx = (st % W + 0.5f) * Town.CELL - x[i], dy = (st / W + 0.5f) * Town.CELL - y[i];
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        return d > 0.01f && move(i, dx / d, dy / d, speed, true);
    }

    private final int[] localDist = new int[COARSE * COARSE], localQ = new int[COARSE * COARSE];

    /** The next cell from 'from' toward 'to' inside one region (4 ways), or -1. */
    private int localStep(int region, int from, int to) {
        int bx = (to % W) / COARSE * COARSE, by = (to / W) / COARSE * COARSE;
        Arrays.fill(localDist, -1);
        int t0 = (to / W - by) * COARSE + (to % W - bx);
        localDist[t0] = 0;
        localQ[0] = t0;
        int tail = 1;
        for (int head = 0; head < tail; head++) {
            int l = localQ[head], lx = l % COARSE, ly = l / COARSE;
            for (int d = 0; d < 4; d++) {
                int nx = lx + DX8[d], ny = ly + DY8[d];
                if (nx < 0 || ny < 0 || nx >= COARSE || ny >= COARSE) continue;
                int nl = ny * COARSE + nx, fx = bx + nx, fy = by + ny;
                if (localDist[nl] >= 0 || fx >= W || fy >= H || nodeOf[fy * W + fx] != region) continue;
                localDist[nl] = localDist[l] + 1;
                localQ[tail++] = nl;
            }
        }
        int fl = (from / W - by) * COARSE + (from % W - bx);
        if (fl < 0 || fl >= localDist.length || from % W < bx || from % W >= bx + COARSE || localDist[fl] < 0) return -1;
        int fx = fl % COARSE, fy = fl / COARSE;
        for (int d = 0; d < 4; d++) {
            int nx = fx + DX8[d], ny = fy + DY8[d];
            if (nx < 0 || ny < 0 || nx >= COARSE || ny >= COARSE) continue;
            int nl = ny * COARSE + nx;
            if (localDist[nl] >= 0 && localDist[nl] < localDist[fl]) return (by + ny) * W + bx + nx;
        }
        return -1;
    }

    private void bite(int z, int t) {
        cool[z] = BITE_TICKS;
        if (!rng.chance(BITE_CHANCE[kind[t]])) return;
        everInfected++;
        infect[t] = INCUBATION_MIN + rng.nextInt(INCUBATION_RANGE);
        if (kind[t] != CIV) infect[t] = infect[t] / 2; // fighting at close quarters: a worse bite
        infectedHumans++;
        if (kind[t] == CIV && state[t] != FLEE) panic(t);
        target[z] = -1;
        cool[z] = BITE_TICKS * 2;
    }

    // ------------------------------------------------------------------ police and soldiers

    private void unit(int i) {
        if (infect[i] > 0 && --infect[i] == 0) {
            infectedHumans--;
            turn(i);
            return;
        }
        int s = squadOf[i];
        byte k = kind[i];
        // shoot
        if (cool[i] > 0) cool[i]--;
        else if (((tick + i) & 1) == 0) {
            int z = nearestZombie(x[i], y[i], RANGE[k], true);
            if (z >= 0) {
                cool[i] = FIRE_TICKS[k];
                float d = (float) Math.sqrt(d2(x[i], y[i], x[z], y[z]));
                float hit = ACCURACY[k] * (1 - 0.5f * d / RANGE[k]);
                int f = fxN++ & (FX - 1);
                fxX0[f] = x[i];
                fxY0[f] = y[i];
                fxX1[f] = x[z];
                fxY1[f] = y[z];
                fxTick[f] = tick;
                if (rng.chance(hit)) kill(z);
                if (s >= 0 && squadNoise[s] == 0 && noiseN < noiseX.length) {
                    squadNoise[s] = 8;
                    noiseX[noiseN] = x[i];
                    noiseY[noiseN] = y[i];
                    noiseN++;
                }
            }
        }
        // move
        float dx = hx[i] - x[i], dy = hy[i] - y[i];
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (state[i] == MOVE && s >= 0 && squadField[s] != null && d > 8) {
            int c = town.cellAt(x[i], y[i]);
            int nb = downhill(squadField[s], c);
            if (nb >= 0) {
                float mx = (nb % W + 0.5f) * Town.CELL - x[i], my = (nb / W + 0.5f) * Town.CELL - y[i];
                float ml = (float) Math.sqrt(mx * mx + my * my);
                if (ml > 0.01f) move(i, mx / ml, my / ml, UNIT_SPEED, false);
            }
        } else if (d > 0.6f) {
            move(i, dx / d, dy / d, d > 3 ? UNIT_SPEED : 1.0f, false);
        } else if (state[i] == MOVE) {
            state[i] = HOLD;
            if (s >= 0) settle(s);
        }
    }

    /** Every member of a moving squad has arrived: drop its way there. */
    private void settle(int s) {
        for (int j = 0; j < n; j++) if (squadOf[j] == s && state[j] == MOVE && (kind[j] == POLICE || kind[j] == ARMY)) return;
        squadMoving[s] = false;
        releaseSquadField(s);
    }

    private void kill(int z) {
        killed++;
        zombies--;
        int c = corpseN++ & (CORPSES - 1);
        corpseX[c] = x[z];
        corpseY[c] = y[z];
        corpseTick[c] = tick;
        release(z);
    }

    /** Gunfire: zombies near it come to look, calm people near it run. */
    private void noise() {
        for (int k = 0; k < noiseN; k++) {
            float ax = noiseX[k], ay = noiseY[k];
            float r = NOISE_Z;
            int bx0 = Math.max(0, (int) ((ax - r) / BUCKET)), bx1 = Math.min(BW - 1, (int) ((ax + r) / BUCKET));
            int by0 = Math.max(0, (int) ((ay - r) / BUCKET)), by1 = Math.min(BH - 1, (int) ((ay + r) / BUCKET));
            for (int by = by0; by <= by1; by++)
                for (int bx = bx0; bx <= bx1; bx++) {
                    for (int j = headZ[by * BW + bx]; j >= 0; j = next[j]) {
                        if (kind[j] != ZOMBIE || state[j] != WANDER) continue;
                        if (d2(x[j], y[j], ax, ay) > r * r) continue;
                        state[j] = INVESTIGATE;
                        hx[j] = ax;
                        hy[j] = ay;
                    }
                    for (int j = headH[by * BW + bx]; j >= 0; j = next[j]) {
                        if (kind[j] != CIV || state[j] == FLEE) continue;
                        if (d2(x[j], y[j], ax, ay) > NOISE_CIV * NOISE_CIV) continue;
                        state[j] = FLEE;
                    }
                }
        }
    }

    // ------------------------------------------------------------------ safe zones

    private void zonesStep() {
        for (int z = 0; z < zones; z++) {
            // the sheltered who were bitten on the way turn inside
            for (int k = 0; k < zoneCarriers[z]; k++) {
                if (zoneCarrierTick[z][k] > tick) continue;
                zoneCarrierTick[z][k] = zoneCarrierTick[z][--zoneCarriers[z]];
                k--;
                zoneCount[z]--;
                spawnZombie(zoneX[z], zoneY[z]);
            }
            if (((tick + z) & 3) != 0) continue;
            // who's there: zombies inside, soldiers or police close by
            float r = ZONE_RADIUS + 2, rd = ZONE_RADIUS + 12;
            int zc = 0;
            boolean def = false;
            int bx0 = Math.max(0, (int) ((zoneX[z] - rd) / BUCKET)), bx1 = Math.min(BW - 1, (int) ((zoneX[z] + rd) / BUCKET));
            int by0 = Math.max(0, (int) ((zoneY[z] - rd) / BUCKET)), by1 = Math.min(BH - 1, (int) ((zoneY[z] + rd) / BUCKET));
            for (int by = by0; by <= by1; by++)
                for (int bx = bx0; bx <= bx1; bx++) {
                    for (int j = headZ[by * BW + bx]; j >= 0; j = next[j])
                        if (kind[j] == ZOMBIE && d2(x[j], y[j], zoneX[z], zoneY[z]) < r * r) zc++;
                    for (int j = headH[by * BW + bx]; j >= 0 && !def; j = next[j])
                        if ((kind[j] == POLICE || kind[j] == ARMY) && d2(x[j], y[j], zoneX[z], zoneY[z]) < rd * rd) def = true;
                }
            zoneZombies[z] = zc;
            zoneDefended[z] = def;
            if (zc > 0 && !def) {
                if (zoneStatus[z] == ZONE_OPEN) {
                    zoneStatus[z] = ZONE_BREACHED;
                    evacDirty = true;
                    event(E_ZONE_BREACHED, z);
                }
                zoneClear[z] = 0;
                if (zoneCount[z] > 0) {
                    // a bite inside: one more zombie among the sheltered
                    zoneCount[z]--;
                    shelteredLost++;
                    everInfected++;
                    if (zoneCarriers[z] > zoneCount[z]) zoneCarriers[z] = zoneCount[z];
                    spawnZombie(zoneX[z] + rng.signed() * 4, zoneY[z] + rng.signed() * 4);
                }
            } else if (zoneStatus[z] == ZONE_BREACHED && zc == 0) {
                if (++zoneClear[z] >= 10) {
                    zoneStatus[z] = zoneCount[z] >= ZONE_CAPACITY ? ZONE_FULL : ZONE_OPEN;
                    evacDirty = true;
                    event(E_ZONE_REOPENED, z);
                }
            }
        }
    }

    private void spawnZombie(float zx, float zy) {
        if (town.solidAt(zx, zy)) return;
        int i = alloc();
        if (i < 0) return;
        x[i] = px[i] = zx;
        y[i] = py[i] = zy;
        kind[i] = CIV; // (turn() counts it as a zombie)
        turn(i);
    }

    // ------------------------------------------------------------------ results

    /** Free people still in town, not bitten. */
    public int healthyInTown() {
        return civs - (infectedHumans - infectedUnits());
    }

    private int infectedUnits() {
        int c = 0;
        for (int i = 0; i < n; i++) if ((kind[i] == POLICE || kind[i] == ARMY) && infect[i] > 0) c++;
        return c;
    }

    /** Lives saved: out of town, safe in a zone, and (if the outbreak is over) still free in town. */
    public int saved() {
        int s = evacuated + sheltered();
        if (outcome == CONTAINED) s += healthyInTown();
        return s;
    }

    public float savedShare() {
        return population == 0 ? 0 : saved() / (float) population;
    }

    public int stars() {
        float s = savedShare();
        int st = 0;
        for (int k = 0; k < 3; k++) if (s >= scenario.stars[k]) st = k + 1;
        if (st == 3 && outcome != CONTAINED) st = 2;
        // too many infected got out: no more than one star
        if (breaches > scenario.breachesAllowed) st = Math.min(st, 1);
        return st;
    }

    public boolean won() {
        return stars() >= 1;
    }

    /** The score's parts: saved, containment bonus, money left, breaches, units lost; and the total. */
    public int[] scoreParts() {
        int saved = saved() * 10;
        int contained = outcome == CONTAINED ? 2000 : 0;
        int money = Math.max(0, budget) / 10;
        int br = -100 * breaches;
        int lost = -50 * unitsLost;
        return new int[]{saved, contained, money, br, lost, Math.max(0, saved + contained + money + br + lost)};
    }

    public int score() {
        return scoreParts()[5];
    }

    /** Game seconds since the outbreak began. */
    public float seconds() {
        return tick * DT;
    }

    // ------------------------------------------------------------------ determinism

    /** A hash of the whole game state: two games that played out the same have the same hash. */
    public long hash() {
        long h = 0xcbf29ce484222325L;
        h = mix(h, tick);
        h = mix(h, rng.state);
        h = mix(h, n);
        for (int i = 0; i < n; i++) {
            h = mix(h, kind[i]);
            if (kind[i] == NONE) continue;
            h = mix(h, Float.floatToIntBits(x[i]));
            h = mix(h, Float.floatToIntBits(y[i]));
            h = mix(h, state[i]);
            h = mix(h, infect[i]);
            h = mix(h, target[i]);
        }
        h = mix(h, evacuated);
        h = mix(h, breaches);
        h = mix(h, killed);
        h = mix(h, sheltered());
        h = mix(h, budget);
        for (int r = 0; r < roadblocks; r++) h = mix(h, rbHp[r]);
        return h;
    }

    private static long mix(long h, long v) {
        h ^= v;
        h *= 0x100000001b3L;
        return h ^ (h >>> 29);
    }

    static float d2(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return dx * dx + dy * dy;
    }

    // ------------------------------------------------------------------ saving

    static final int STATE_VERSION = 1;

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(STATE_VERSION);
        o.writeInt(cap);
        o.writeInt(n);
        o.writeInt(tick);
        o.writeLong(rng.state);
        o.writeInt(budget);
        o.writeBoolean(alarm);
        int[] counts = {population, evacuated, breaches, killed, unitsLost, everInfected, shelteredLost, peakZombies, civs,
                zombies, units, infectedHumans, outcome, freeTop};
        for (int v : counts) o.writeInt(v);
        for (int i = 0; i < n; i++) {
            o.writeByte(kind[i]);
            if (kind[i] == NONE) continue;
            o.writeFloat(x[i]);
            o.writeFloat(y[i]);
            o.writeFloat(hx[i]);
            o.writeFloat(hy[i]);
            o.writeFloat(wx[i]);
            o.writeFloat(wy[i]);
            o.writeByte(state[i]);
            o.writeInt(infect[i]);
            o.writeInt(target[i]);
            o.writeInt(cool[i]);
            o.writeFloat(stamina[i]);
            o.writeFloat(chaseBest[i]);
            o.writeShort(squadOf[i]);
        }
        for (int k = 0; k < freeTop; k++) o.writeInt(free[k]);
        o.writeInt(squads);
        for (int s = 0; s < squads; s++) {
            o.writeByte(squadKind[s]);
            o.writeFloat(squadX[s]);
            o.writeFloat(squadY[s]);
            o.writeInt(squadAlive[s]);
            o.writeBoolean(squadMoving[s]);
            o.writeInt(squadNoise[s]);
        }
        o.writeInt(roadblocks);
        for (int r = 0; r < roadblocks; r++) {
            o.writeFloat(rbX[r]);
            o.writeFloat(rbY[r]);
            o.writeInt(rbHp[r]);
        }
        o.writeInt(zones);
        for (int z = 0; z < zones; z++) {
            o.writeFloat(zoneX[z]);
            o.writeFloat(zoneY[z]);
            o.writeInt(zoneCount[z]);
            o.writeInt(zoneStatus[z]);
            o.writeInt(zoneClear[z]);
            o.writeInt(zoneCarriers[z]);
            for (int k = 0; k < zoneCarriers[z]; k++) o.writeInt(zoneCarrierTick[z][k]);
            o.writeBoolean(zoneDefended[z]);
            o.writeInt(zoneZombies[z]);
        }
        o.writeInt(nodes);
        for (int c = 0; c < nodes; c++) o.writeShort(hunt[c]);
        o.writeInt(logN);
        for (int k = 0; k < logN; k++) o.writeInt(log[k]);
        o.writeInt(pendingN);
        for (int k = 0; k < pendingN; k++) o.writeInt(pending[k]);
    }

    public static Sim read(Town town, Scenario sc, DataInputStream in) throws IOException {
        if (in.readInt() != STATE_VERSION) throw new IOException("This save is from a different version of the game.");
        int cap = in.readInt();
        if (cap < 0 || cap > 1 << 20) throw new IOException("save is damaged");
        Sim s = new Sim(town, sc, cap);
        s.n = in.readInt();
        if (s.n < 0 || s.n > cap) throw new IOException("save is damaged");
        s.tick = in.readInt();
        s.rng.state = in.readLong();
        s.budget = in.readInt();
        s.alarm = in.readBoolean();
        s.population = in.readInt();
        s.evacuated = in.readInt();
        s.breaches = in.readInt();
        s.killed = in.readInt();
        s.unitsLost = in.readInt();
        s.everInfected = in.readInt();
        s.shelteredLost = in.readInt();
        s.peakZombies = in.readInt();
        s.civs = in.readInt();
        s.zombies = in.readInt();
        s.units = in.readInt();
        s.infectedHumans = in.readInt();
        s.outcome = in.readInt();
        s.freeTop = in.readInt();
        for (int i = 0; i < s.n; i++) {
            s.kind[i] = in.readByte();
            if (s.kind[i] == NONE) continue;
            s.x[i] = s.px[i] = in.readFloat();
            s.y[i] = s.py[i] = in.readFloat();
            s.hx[i] = in.readFloat();
            s.hy[i] = in.readFloat();
            s.wx[i] = in.readFloat();
            s.wy[i] = in.readFloat();
            s.state[i] = in.readByte();
            s.infect[i] = in.readInt();
            s.target[i] = in.readInt();
            s.cool[i] = in.readInt();
            s.stamina[i] = in.readFloat();
            s.chaseBest[i] = in.readFloat();
            s.squadOf[i] = in.readShort();
        }
        if (s.freeTop < 0 || s.freeTop > cap) throw new IOException("save is damaged");
        for (int k = 0; k < s.freeTop; k++) s.free[k] = in.readInt();
        s.squads = in.readInt();
        if (s.squads < 0 || s.squads > MAX_SQUADS) throw new IOException("save is damaged");
        for (int q = 0; q < s.squads; q++) {
            s.squadKind[q] = in.readByte();
            s.squadX[q] = in.readFloat();
            s.squadY[q] = in.readFloat();
            s.squadAlive[q] = in.readInt();
            s.squadMoving[q] = in.readBoolean();
            s.squadNoise[q] = in.readInt();
        }
        s.roadblocks = in.readInt();
        if (s.roadblocks < 0 || s.roadblocks > MAX_ROADBLOCKS) throw new IOException("save is damaged");
        for (int r = 0; r < s.roadblocks; r++) {
            s.rbX[r] = in.readFloat();
            s.rbY[r] = in.readFloat();
            s.rbHp[r] = in.readInt();
            if (s.rbHp[r] > 0) s.markBarrier(r, (byte) (r + 1));
        }
        s.zones = in.readInt();
        if (s.zones < 0 || s.zones > MAX_ZONES) throw new IOException("save is damaged");
        for (int z = 0; z < s.zones; z++) {
            float zx = in.readFloat(), zy = in.readFloat();
            s.zones = z;
            s.addZone(zx, zy);
            s.zones = z + 1;
            s.zoneCount[z] = in.readInt();
            s.zoneStatus[z] = in.readInt();
            s.zoneClear[z] = in.readInt();
            s.zoneCarriers[z] = in.readInt();
            if (s.zoneCarriers[z] < 0 || s.zoneCarriers[z] > ZONE_CAPACITY) throw new IOException("save is damaged");
            for (int k = 0; k < s.zoneCarriers[z]; k++) s.zoneCarrierTick[z][k] = in.readInt();
            s.zoneDefended[z] = in.readBoolean();
            s.zoneZombies[z] = in.readInt();
        }
        if (s.regionsDirty) s.regions();
        if (in.readInt() != s.nodes) throw new IOException("save is damaged");
        for (int c = 0; c < s.nodes; c++) s.hunt[c] = in.readShort();
        s.logN = in.readInt();
        if (s.logN < 0 || s.logN > 1 << 24) throw new IOException("save is damaged");
        s.log = new int[Math.max(160, s.logN + 160)];
        for (int k = 0; k < s.logN; k++) s.log[k] = in.readInt();
        int pn = in.readInt();
        if (pn < 0 || pn > 1 << 16) throw new IOException("save is damaged");
        s.pending = new int[Math.max(64, pn)];
        for (int k = 0; k < pn; k++) s.pending[k] = in.readInt();
        s.pendingN = pn;
        s.computeEvac();
        for (int q = 0; q < s.squads; q++) if (s.squadMoving[q] && s.squadAlive[q] > 0) s.computeSquadField(q);
        return s;
    }
}
