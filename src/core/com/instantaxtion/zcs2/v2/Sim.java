package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * The outbreak, live: people, zombies, police, soldiers and snipers on the town's 4 m grid, in fixed steps of a quarter
 * of a second of game time. Agents are kept as arrays (no object per person) and a step allocates nothing. Everything
 * random comes from one seeded generator and agents are updated in index order, so the same scenario, plan and
 * commands always give the same game (see hash()).
 *
 * Distance fields (the way to the exits, to each safe zone, and each moving squad's way to its post) are worked out
 * by jobs spread over several steps (a fixed number of cells a step), so no step stalls on a full rebuild. The
 * zombies' scent regions are rebuilt only where a barrier changed.
 */
public final class Sim {
    /** Game seconds per step, and steps per real second at 1x (game time runs 4x real time at 1x). */
    public static final float DT = 0.25f;
    public static final int TICKS_PER_SECOND = 16;
    /** The clock starts at 8:00 in the morning. */
    public static final int START_CLOCK = 8 * 3600;

    // agent kinds (POLICE and up are units)
    public static final byte NONE = 0, CIV = 1, ZOMBIE = 2, POLICE = 3, ARMY = 4, SNIPER = 5;
    // civilian states (QUEUE: waiting at a checkpoint)
    public static final byte CALM = 0, FLEE = 1, EVAC = 2, QUEUE = 3;
    // zombie states
    public static final byte WANDER = 0, CHASE = 1, INVESTIGATE = 2;
    // unit states
    public static final byte HOLD = 0, MOVE = 1;
    /** What a squad is for: a squad in the field, a checkpoint's staff, or a safe zone's guards. */
    public static final int ROLE_FIELD = 0, ROLE_CHECKPOINT = 1, ROLE_GUARD = 2;

    // tuning (meters, meters per second, game seconds)
    static final float CIV_WALK = 0.7f, CIV_EVAC = 1.5f, CIV_RUN = 3.2f, CIV_TIRED = 1.8f;
    static final float Z_WANDER = 0.8f, Z_HUNT = 2.0f, Z_INVESTIGATE = 2.2f, Z_CHASE = 3.1f;
    static final float UNIT_SPEED = 2.2f;
    static final float CIV_SEE = 18, PANIC_SPREAD = 12, Z_SEE = 30, Z_LOSE = 32, BITE_RANGE = 1.2f;
    static final float NOISE_Z = 120, NOISE_CIV = 80, NOISE_Z_QUIET = 50, NOISE_CIV_QUIET = 30;
    static final float[] BITE_CHANCE = {0, 0.7f, 0, 0.35f, 0.15f, 0.15f};
    public static final float[] RANGE = {0, 0, 0, 25, 40, 90};
    static final float[] ACCURACY = {0, 0, 0, 0.5f, 0.75f, 0.85f};
    static final int[] FIRE_TICKS = {0, 0, 0, 6, 3, 10};
    /** Rounds each officer, soldier and marksman carries. */
    public static final int[] AMMO = {0, 0, 0, 40, 90, 30};
    static final int BITE_TICKS = 6;
    static final int INCUBATION_MIN = 160, INCUBATION_RANGE = 200; // 40-90 s
    public static final int SQUAD_SIZE_POLICE = 4, SQUAD_SIZE_ARMY = 6, SQUAD_SIZE_SNIPER = 2, CHECKPOINT_STAFF = 3, ZONE_GUARDS = 3;
    public static final int ZONE_CAPACITY = 250;
    /** The town can't be told to leave until the outbreak is confirmed: this many game seconds in. */
    public static final int ALARM_READY = 180;
    public static final float ZONE_RADIUS = 12;
    static final int ROADBLOCK_HP = 600;
    static final float ROADBLOCK_RADIUS = 7;
    /** A fence's strength; only a crowd (this many zombies pushing at once) wears it down. */
    public static final int FENCE_HP = 1200;
    static final int FENCE_CROWD = 3;
    /** A checkpoint screens one person every SCREEN_TICKS / staff steps, and catches this share of the infected. */
    static final int SCREEN_TICKS = 15, QCAP = 2048;
    static final float SCREEN_CATCH = 0.95f;
    /** Safe zone buses: seats, the fewest people worth a trip, speed. Supply trucks: speed, rounds, cost. */
    public static final int BUS_SEATS = 60;
    static final int BUS_MIN = 10;
    static final float BUS_SPEED = 12, TRUCK_SPEED = 10, TRUCK_RANGE = 40, DEPOT_RANGE = 30;
    public static final int TRUCK_ROUNDS = 800, RESUPPLY_COST = 200, DEPOT_STOCK = 2500;
    /** How long reinforcements take to arrive (game seconds), by Plan kind (police, army, -, -, -, sniper). */
    public static final int[] REINFORCE_SECONDS = {45, 90, 0, 0, 0, 60, 0, 0};
    /** A safe zone's pull reaches this many steps (8 ways, 4 m cells): about 600 m. */
    static final int WIN_R = 150;

    // outcomes
    public static final int RUNNING = 0, CONTAINED = 1, TOWN_EMPTY = 2, TIME_UP = 3, ENDED = 4;

    public final Town town;
    public final Scenario scenario;
    /**
     * The force upgrades, worked out once from the scenario (fixed for the game): the rounds a unit of each kind
     * carries, the steps reinforcements of each Plan kind take to arrive, roadblocks' and fences' strength, and the
     * checkpoints' screening rate (100: normal).
     */
    public final int[] ammoMax = new int[6];
    final int[] reinforceTicks = new int[Plan.KINDS];
    public final int roadblockHp, fenceHp;
    final int screenRate;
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
    /** The agent being chased (zombies) or fled from (civilians), or -1; the checkpoint a queuing civilian waits at. */
    final int[] target;
    /** Steps until the next bite, shot or new wander goal. */
    final int[] cool;
    final float[] stamina;
    /** A chasing zombie's closest approach to its target so far (it gives up if it stops getting closer). */
    final float[] chaseBest;
    /** The squad of a unit, or -1. */
    public final short[] squadOf;
    /** Rounds left (units). */
    public final int[] ammo;
    private final int[] free;
    private int freeTop;

    // ------------------------------------------------------------------ squads
    public static final int MAX_SQUADS = 64, MAX_ROADBLOCKS = 64, MAX_ZONES = 8, MAX_FENCES = 48, MAX_SPANS = 4,
            MAX_CHECKPOINTS = 16, MAX_DEPOTS = 8, MAX_REINFORCEMENTS = 16;
    public int squads;
    public final byte[] squadKind = new byte[MAX_SQUADS];
    public final int[] squadRole = new int[MAX_SQUADS], squadRef = new int[MAX_SQUADS];
    public final float[] squadX = new float[MAX_SQUADS], squadY = new float[MAX_SQUADS];
    public final int[] squadAlive = new int[MAX_SQUADS], squadSize = new int[MAX_SQUADS];
    public final int[] squadAmmo = new int[MAX_SQUADS], squadAmmoMax = new int[MAX_SQUADS];
    public final boolean[] squadMoving = new boolean[MAX_SQUADS];
    /** A moving squad's way is worked out (until then it waits). */
    public final boolean[] squadReady = new boolean[MAX_SQUADS];
    final boolean[] squadLow = new boolean[MAX_SQUADS];
    final int[] squadNoise = new int[MAX_SQUADS];
    private final short[][] squadField = new short[MAX_SQUADS][];
    /** Where a moving squad's members stood when its way was asked for (its field stops once it reaches them all). */
    final int[] squadSnap = new int[MAX_SQUADS * 8], squadSnapN = new int[MAX_SQUADS];

    // ------------------------------------------------------------------ roadblocks, fences, raised bridges
    public int roadblocks;
    public final float[] rbX = new float[MAX_ROADBLOCKS], rbY = new float[MAX_ROADBLOCKS];
    public final int[] rbHp = new int[MAX_ROADBLOCKS];
    /** The roadblock (index + 1) on each cell, or 0. */
    public final byte[] barrier;

    public int fences;
    public final float[] fX0 = new float[MAX_FENCES], fY0 = new float[MAX_FENCES], fX1 = new float[MAX_FENCES], fY1 = new float[MAX_FENCES];
    public final int[] fHp = new int[MAX_FENCES];
    final int[] fPush = new int[MAX_FENCES];
    /** The fence (index + 1) on each cell, or 0. */
    final short[] fenceCell;

    public int spans;
    public final float[] spX = new float[MAX_SPANS], spY = new float[MAX_SPANS], spR = new float[MAX_SPANS];
    public final boolean[] spUp = new boolean[MAX_SPANS];
    public final int[] spUntil = new int[MAX_SPANS];
    final byte[] spanCell;
    /** 1 where nobody can go: buildings, water, fences and raised bridges. */
    final byte[] block;
    private boolean blocksDirty;
    /** The cells changed since the fields were last asked for (a box). */
    private int chgX0 = Integer.MAX_VALUE, chgY0 = Integer.MAX_VALUE, chgX1 = -1, chgY1 = -1;

    // ------------------------------------------------------------------ safe zones
    public static final int ZONE_OPEN = 0, ZONE_FULL = 1, ZONE_BREACHED = 2;
    public int zones;
    public final float[] zoneX = new float[MAX_ZONES];
    public final float[] zoneY = new float[MAX_ZONES];
    public final int[] zoneCount = new int[MAX_ZONES], zoneStatus = new int[MAX_ZONES];
    final int[] zoneClear = new int[MAX_ZONES];
    public final int[] zoneCarriers = new int[MAX_ZONES];
    final int[][] zoneCarrierTick = new int[MAX_ZONES][ZONE_CAPACITY];
    public final boolean[] zoneDefended = new boolean[MAX_ZONES];
    public final int[] zoneZombies = new int[MAX_ZONES];
    /** Each zone's guard squad and bus (vehicle), and how many it has sent out of town by bus. */
    public final int[] zoneGuard = new int[MAX_ZONES], zoneBus = new int[MAX_ZONES], zoneBused = new int[MAX_ZONES];
    /** Rounds a safe zone keeps for its guards. */
    public final int[] zoneStock = new int[MAX_ZONES];
    public static final int ZONE_STOCK = 1500;
    /** Safe zone (index + 1) of each cell, or 0. */
    final byte[] zoneCell;
    final int[] winX0 = new int[MAX_ZONES], winY0 = new int[MAX_ZONES], winW = new int[MAX_ZONES], winH = new int[MAX_ZONES];
    short[][] winF = new short[MAX_ZONES][], winBack = new short[MAX_ZONES][];

    // ------------------------------------------------------------------ checkpoints and exits
    public int checkpoints;
    public final int[] cpExit = new int[MAX_CHECKPOINTS], cpSquad = new int[MAX_CHECKPOINTS];
    public final float[] cpX = new float[MAX_CHECKPOINTS], cpY = new float[MAX_CHECKPOINTS];
    public final int[] cpScreened = new int[MAX_CHECKPOINTS], cpStopped = new int[MAX_CHECKPOINTS];
    final int[] cpHead = new int[MAX_CHECKPOINTS], cpTail = new int[MAX_CHECKPOINTS], cpTimer = new int[MAX_CHECKPOINTS];
    private final int[] cpQ = new int[MAX_CHECKPOINTS * QCAP];
    /** The checkpoint (index + 1) at each exit, or 0; exits closed by a mission event. */
    public final int[] exitCp;
    public final boolean[] exitClosed;
    /** The exit (index + 1) of each cell, or 0. */
    final short[] cellExit;

    // ------------------------------------------------------------------ supply points, vehicles, reinforcements
    public int depots;
    public final float[] depX = new float[MAX_DEPOTS], depY = new float[MAX_DEPOTS];
    public final int[] depStock = new int[MAX_DEPOTS];

    public static final int MAX_VEH = 16, PATH_MAX = 3072;
    public static final int V_BUS = 1, V_TRUCK = 2;
    static final int VS_IDLE = 0, VS_OUT = 1, VS_PAUSE = 2, VS_BACK = 3, VS_IN = 4;
    /** Vehicle kind (0: free slot), state, target (zone or squad), passengers, carriers among them, timer, rounds. */
    public final int[] vType = new int[MAX_VEH], vState = new int[MAX_VEH], vTarget = new int[MAX_VEH], vLoad = new int[MAX_VEH];
    public final int[] vCarr = new int[MAX_VEH];
    final int[] vTimer = new int[MAX_VEH], vRounds = new int[MAX_VEH], vLen = new int[MAX_VEH], vIdx = new int[MAX_VEH], vStuck = new int[MAX_VEH];
    final float[] vOff = new float[MAX_VEH];
    private final int[] vPath = new int[MAX_VEH * PATH_MAX];
    private final int[] vCarrTick = new int[MAX_VEH * BUS_SEATS];
    /** Where each vehicle is (and was a step ago, for drawing between steps). */
    public final float[] vX = new float[MAX_VEH], vY = new float[MAX_VEH], vPX = new float[MAX_VEH], vPY = new float[MAX_VEH];

    /** Reinforcements on the way: Plan kind, the step they arrive, and where they're going. */
    public int rfN;
    public final int[] rfKind = new int[MAX_REINFORCEMENTS], rfTick = new int[MAX_REINFORCEMENTS];
    public final float[] rfX = new float[MAX_REINFORCEMENTS], rfY = new float[MAX_REINFORCEMENTS];

    // ------------------------------------------------------------------ the counts
    public int tick;
    public final Rng rng;
    public int budget;
    public boolean alarm;
    public int population, evacuated, breaches, killed, unitsLost, everInfected, shelteredLost, peakZombies;
    /** Infected stopped at checkpoints; people taken out of town by safe zone buses. */
    public int detained, bused;
    public int civs, zombies, units, infectedHumans;
    public int outcome = RUNNING;
    /** The next mission event to happen, and the next to warn of. */
    public int evNext, evWarnNext;
    /** Everyone has left town (or is sheltered) and squads are still standing: clearing up what's left. */
    public boolean mopUp;

    // ------------------------------------------------------------------ fields
    static final short FAR = Short.MAX_VALUE;
    /** Steps to the nearest open exit, per cell. */
    public short[] exitF;
    private short[] exitBack;
    /** Steps to the nearest open safe zone, per cell (FAR beyond a zone's reach). */
    public final short[] zoneF;

    /** Field jobs: the exits, each zone, each squad. One runs at a time, JOB_BUDGET cells a step. */
    static final int J_EXIT = 0, J_WIN = 1, J_SQUAD = 1 + MAX_ZONES, JOBS = J_SQUAD + MAX_SQUADS;
    static final int JOB_BUDGET = 24000;
    private final int[] jobQ = new int[JOBS];
    private int jobQN;
    private final boolean[] jQueued = new boolean[JOBS], jComputed = new boolean[JOBS], jInit = new boolean[JOBS];
    private final int[] jDone = new int[JOBS], jTotal = new int[JOBS];
    private int jTail, jStopDepth, jReached;
    private boolean jFinished;
    private final int[] jq;

    /**
     * The zombies' scent is kept per region: the open cells of a 16 m coarse cell that join up (a stream or a wall can
     * split a coarse cell in two). Each coarse cell has up to RS region slots; slotOf gives each open cell its slot (-1:
     * solid, a barrier, or a fifth region). A region's links are a mask: bit dir*4+t joins it to slot t of the coarse
     * cell next to it in direction dir (east, west, south, north). Rebuilt only where something changed.
     */
    static final int COARSE = 4, HUNT_DEPTH = 150, RS = 4;
    final int CW, CH, nodes;
    final byte[] slotOf;
    final char[] rmask;
    short[] hunt;
    private final int[] hq;
    private final boolean[] coarseDirty;
    private final int[] dirtyList;
    private int dirtyN;

    // ------------------------------------------------------------------ the spatial hash
    static final float BUCKET = 16;
    final int BW, BH;
    final int[] headH, headZ, next;

    // ------------------------------------------------------------------ commands
    public static final int C_MOVE = 1, C_ROADBLOCK = 2, C_POLICE = 3, C_ARMY = 4, C_ALARM = 5, C_SNIPER = 6, C_CHECKPOINT = 7,
            C_FENCE = 8, C_RESUPPLY = 9;
    /** Ints per command: type, squad, x, y, x2, y2 (floats as bits); the log adds the step first. */
    public static final int CMD = 6, LOG = 7;
    private int[] pending = new int[96];
    private int pendingN;
    /** Every command applied: tick, type, squad, x, y, x2, y2 (floats as bits). */
    public int[] log = new int[224];
    public int logN;

    // ------------------------------------------------------------------ for the screen (not part of the game state)
    public static final int FX = 128;
    public final float[] fxX0 = new float[FX], fxY0 = new float[FX], fxX1 = new float[FX], fxY1 = new float[FX];
    public final int[] fxTick = new int[FX];
    /** Who fired each shot (POLICE, ARMY or SNIPER): the sound and the muzzle flash. */
    public final byte[] fxKind = new byte[FX];
    public int fxN;
    /** Where bites landed and the infected got out (MARK_*), for the marks on the map and the sounds. */
    public static final int MARKS = 256, MARK_BITE = 1, MARK_BREACH = 2;
    public final float[] markX = new float[MARKS], markY = new float[MARKS];
    public final int[] markTick = new int[MARKS];
    public final byte[] markType = new byte[MARKS];
    public int markN;
    public static final int CORPSES = 512;
    public final float[] corpseX = new float[CORPSES], corpseY = new float[CORPSES];
    public final int[] corpseTick = new int[CORPSES];
    public int corpseN;
    /** News for the screen: what happened (E_*), and to which zone, squad, roadblock, fence or mission event. */
    public static final int E_ZONE_FULL = 1, E_ZONE_BREACHED = 2, E_ROADBLOCK_DOWN = 3, E_SQUAD_LOST = 4, E_BREACH = 5,
            E_ZONE_REOPENED = 7, E_FENCE_DOWN = 8, E_LOW_AMMO = 9, E_CHECKPOINT_LOST = 10, E_MISSION = 11, E_ARRIVED = 12,
            E_RESUPPLIED = 13, E_BRIDGE_DOWN = 14, E_STOPPED = 15, E_WARN = 16, E_GUARDS_LOST = 17, E_ZONE_ROOM = 18, E_MOP_UP = 19;
    public final int[] events = new int[128];
    public int eventsN;

    // noise this step
    private final float[] noiseX = new float[MAX_SQUADS * 2], noiseY = new float[MAX_SQUADS * 2], noiseR = new float[MAX_SQUADS * 2];
    private int noiseN;

    // ------------------------------------------------------------------ setting up

    static int capacity(Scenario sc, Plan plan) {
        int c = sc.population + 64 * SQUAD_SIZE_ARMY + 400;
        c += plan.count(Plan.POLICE) * SQUAD_SIZE_POLICE + plan.count(Plan.ARMY) * SQUAD_SIZE_ARMY
                + plan.count(Plan.SNIPER) * SQUAD_SIZE_SNIPER + plan.count(Plan.CHECKPOINT) * CHECKPOINT_STAFF
                + plan.count(Plan.ZONE) * ZONE_GUARDS;
        for (Scenario.Event e : sc.events) if (e.type == Scenario.Event.BUS) c += e.n;
        return c;
    }

    /**
     * A fresh game: fences and roadblocks, the fields, safe zones, the town's people, then checkpoints, squads,
     * snipers, zone guards and buses and supply points, then patient zero.
     */
    public Sim(Town town, Scenario sc, Plan plan) {
        this(town, sc, capacity(sc, plan));
        budget = sc.budget - plan.spent();
        for (Plan.Item it : plan.items) {
            if (it.kind == Plan.FENCE && fences < MAX_FENCES) addFence(it.x, it.y, it.x2, it.y2);
            else if (it.kind == Plan.ROADBLOCK) addRoadblock(it.x, it.y);
        }
        regionsAll();
        clearChanges();
        computeNow(J_EXIT);
        for (Plan.Item it : plan.items) if (it.kind == Plan.ZONE) addZone(it.x, it.y);
        for (int z = 0; z < zones; z++) {
            computeNow(J_WIN + z);
            patchZone(z);
        }
        spawnCivilians(sc.population);
        for (Plan.Item it : plan.items) if (it.kind == Plan.CHECKPOINT) addCheckpoint(Plan.exitNear(town, it.x, it.y));
        for (Plan.Item it : plan.items) {
            if (it.kind == Plan.POLICE) addSquad(POLICE, it.x, it.y, ROLE_FIELD, -1);
            else if (it.kind == Plan.ARMY) addSquad(ARMY, it.x, it.y, ROLE_FIELD, -1);
            else if (it.kind == Plan.SNIPER) addSquad(SNIPER, it.x, it.y, ROLE_FIELD, -1);
            else if (it.kind == Plan.DEPOT && depots < MAX_DEPOTS) {
                depX[depots] = it.x;
                depY[depots] = it.y;
                depStock[depots++] = DEPOT_STOCK;
            }
        }
        for (int z = 0; z < zones; z++) {
            zoneGuard[z] = addSquad(POLICE, zoneX[z], zoneY[z], ROLE_GUARD, z);
            int v = freeVehicle();
            zoneBus[z] = v;
            if (v >= 0) {
                vType[v] = V_BUS;
                vTarget[v] = z;
                vState[v] = VS_IDLE;
                vTimer[v] = 40;
                vLen[v] = 0;
                vX[v] = vPX[v] = zoneX[z];
                vY[v] = vPY[v] = zoneY[z];
            }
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
        outbreak(pzx, pzy, sc.pzCount);
        computeHunt();
        System.arraycopy(x, 0, px, 0, n);
        System.arraycopy(y, 0, py, 0, n);
    }

    /** Empty arrays for a game of up to cap agents (a fresh game, or one being loaded). */
    private Sim(Town town, Scenario sc, int cap) {
        this.town = town;
        this.scenario = sc;
        int[] up = sc.upgrades;
        for (int k = 0; k < AMMO.length; k++) ammoMax[k] = AMMO[k] * (100 + Progress.U_STEP[Progress.U_AMMO] * up[Progress.U_AMMO]) / 100;
        for (int k = 0; k < Plan.KINDS; k++)
            reinforceTicks[k] = (int) (REINFORCE_SECONDS[k] / DT) * (100 - Progress.U_STEP[Progress.U_REINFORCE] * up[Progress.U_REINFORCE]) / 100;
        int tough = 100 + Progress.U_STEP[Progress.U_BARRIERS] * up[Progress.U_BARRIERS];
        roadblockHp = ROADBLOCK_HP * tough / 100;
        fenceHp = FENCE_HP * tough / 100;
        screenRate = 100 + Progress.U_STEP[Progress.U_SCREEN] * up[Progress.U_SCREEN];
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
        ammo = new int[cap];
        next = new int[cap];
        free = new int[cap];
        Arrays.fill(target, -1);
        Arrays.fill(squadOf, (short) -1);
        rng = new Rng(sc.seed);
        int cells = W * H;
        barrier = new byte[cells];
        zoneCell = new byte[cells];
        fenceCell = new short[cells];
        spanCell = new byte[cells];
        block = new byte[cells];
        for (int c = 0; c < cells; c++) block[c] = (byte) (town.solid(c) ? 1 : 0);
        cellExit = new short[cells];
        int ne = town.exits.size();
        exitCp = new int[ne];
        exitClosed = new boolean[ne];
        for (int e = 0; e < ne; e++) for (int c : town.exits.get(e).cells) cellExit[c] = (short) (e + 1);
        exitF = new short[cells];
        exitBack = new short[cells];
        zoneF = new short[cells];
        Arrays.fill(zoneF, FAR);
        jq = new int[cells];
        CW = (W + COARSE - 1) / COARSE;
        CH = (H + COARSE - 1) / COARSE;
        nodes = CW * CH * RS;
        slotOf = new byte[cells];
        rmask = new char[nodes];
        hunt = new short[nodes];
        Arrays.fill(hunt, FAR);
        hq = new int[nodes];
        coarseDirty = new boolean[CW * CH];
        dirtyList = new int[CW * CH];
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

    /** The first cases: zombies (the people nearest the spot) and twice as many bitten nearby, who don't know it yet. */
    private void outbreak(float ox, float oy, int count) {
        for (int k = 0; k < count; k++) {
            int best = -1;
            float bd = Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (kind[i] != CIV || state[i] == QUEUE) continue;
                float d = d2(x[i], y[i], ox, oy);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            if (best < 0) break;
            civs--;
            if (infect[best] > 0) infectedHumans--;
            turn(best);
            everInfected++;
        }
        for (int k = 0; k < count * 2; k++) {
            int best = -1;
            float bd = 200 * 200;
            for (int i = 0; i < n; i++) {
                if (kind[i] != CIV || infect[i] != 0 || state[i] == QUEUE) continue;
                float d = d2(x[i], y[i], ox, oy);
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
            if (ev(c) == FAR) continue;
            int i = alloc();
            if (i < 0) break;
            civAt(i, (c % W + 0.5f) * Town.CELL + rng.signed() * 1.5f, (c / W + 0.5f) * Town.CELL + rng.signed() * 1.5f);
            made++;
        }
        population = made;
    }

    private void civAt(int i, float ax, float ay) {
        kind[i] = CIV;
        state[i] = CALM;
        x[i] = px[i] = hx[i] = wx[i] = ax;
        y[i] = py[i] = hy[i] = wy[i] = ay;
        stamina[i] = 1;
        cool[i] = rng.nextInt(60);
        civs++;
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
        ammo[i] = 0;
        free[freeTop++] = i;
    }

    static int squadSize(byte k, int role) {
        if (role == ROLE_CHECKPOINT) return CHECKPOINT_STAFF;
        if (role == ROLE_GUARD) return ZONE_GUARDS;
        return k == ARMY ? SQUAD_SIZE_ARMY : k == SNIPER ? SQUAD_SIZE_SNIPER : SQUAD_SIZE_POLICE;
    }

    private int addSquad(byte k, float sx, float sy, int role, int ref) {
        if (squads >= MAX_SQUADS) return -1;
        int s = squads++;
        squadKind[s] = k;
        squadRole[s] = role;
        squadRef[s] = ref;
        squadX[s] = sx;
        squadY[s] = sy;
        int size = squadSize(k, role);
        squadSize[s] = size;
        for (int m = 0; m < size; m++) {
            int i = alloc();
            if (i < 0) break;
            kind[i] = k;
            state[i] = HOLD;
            squadOf[i] = (short) s;
            slot(i, s, m);
            x[i] = px[i] = hx[i];
            y[i] = py[i] = hy[i];
            stamina[i] = 1;
            ammo[i] = ammoMax[k];
            squadAmmo[s] += ammoMax[k];
            squadAmmoMax[s] += ammoMax[k];
            squadAlive[s]++;
            units++;
        }
        return s;
    }

    /** Formation: member m of a squad stands in a small ring round the post (or on it, if that spot is blocked). */
    private static final float[] SLOT = {0, 0, 4, 0, -4, 0, 0, 4, 0, -4, 3, 3, -3, -3, 3, -3};

    private void slot(int i, int s, int m) {
        float sx = squadX[s] + SLOT[(m % 8) * 2], sy = squadY[s] + SLOT[(m % 8) * 2 + 1];
        if (squadKind[s] == SNIPER || blockedAt(sx, sy)) {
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
        rbHp[r] = roadblockHp;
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
                dirty(c);
            }
    }

    // ------------------------------------------------------------------ fences and raised bridges

    private void addFence(float ax, float ay, float bx, float by) {
        int f = fences++;
        fX0[f] = ax;
        fY0[f] = ay;
        fX1[f] = bx;
        fY1[f] = by;
        fHp[f] = fenceHp;
        markFence(f, true);
    }

    /** The fence's cells: a 4-connected line (no gap a diagonal step could slip through). */
    private void markFence(int f, boolean on) {
        float dx = fX1[f] - fX0[f], dy = fY1[f] - fY0[f];
        int steps = (int) Math.sqrt(dx * dx + dy * dy) + 1;
        int prev = -1;
        for (int s = 0; s <= steps; s++) {
            int c = town.cellAt(fX0[f] + dx * s / steps, fY0[f] + dy * s / steps);
            if (c == prev) continue;
            if (prev >= 0 && prev % W != c % W && prev / W != c / W) fenceCell((prev / W) * W + c % W, f, on);
            fenceCell(c, f, on);
            prev = c;
        }
    }

    private void fenceCell(int c, int f, boolean on) {
        if (town.solid(c)) return;
        if (on) {
            if (fenceCell[c] != 0) return;
            fenceCell[c] = (short) (f + 1);
        } else {
            if (fenceCell[c] != f + 1) return;
            fenceCell[c] = 0;
        }
        updateBlock(c);
    }

    private void clearChanges() {
        blocksDirty = false;
        chgX0 = chgY0 = Integer.MAX_VALUE;
        chgX1 = chgY1 = -1;
    }

    private void updateBlock(int c) {
        byte b = (byte) (town.solid(c) || fenceCell[c] != 0 || spanCell[c] != 0 ? 1 : 0);
        if (b == block[c]) return;
        block[c] = b;
        dirty(c);
        blocksDirty = true;
        int cx = c % W, cy = c / W;
        chgX0 = Math.min(chgX0, cx);
        chgY0 = Math.min(chgY0, cy);
        chgX1 = Math.max(chgX1, cx);
        chgY1 = Math.max(chgY1, cy);
    }

    /** A crowd pushing on a fence wears it down; one or two zombies can't. */
    private void fencesStep() {
        for (int f = 0; f < fences; f++) {
            int p = fPush[f];
            fPush[f] = 0;
            if (fHp[f] <= 0 || p < FENCE_CROWD) continue;
            fHp[f] -= p;
            if (fHp[f] <= 0) {
                markFence(f, false);
                // a cell two fences shared goes back to the one still standing
                for (int g = 0; g < fences; g++) if (g != f && fHp[g] > 0) markFence(g, true);
                event(E_FENCE_DOWN, f);
            }
        }
    }

    private void raiseSpan(float sx, float sy, float r, int until) {
        if (spans >= MAX_SPANS) return;
        int s = spans++;
        spX[s] = sx;
        spY[s] = sy;
        spR[s] = r;
        spUntil[s] = until;
        markSpan(s, true);
    }

    private void markSpan(int s, boolean up) {
        spUp[s] = up;
        float r = spR[s];
        int c0x = (int) ((spX[s] - r) / Town.CELL), c1x = (int) ((spX[s] + r) / Town.CELL);
        int c0y = (int) ((spY[s] - r) / Town.CELL), c1y = (int) ((spY[s] + r) / Town.CELL);
        for (int cy = Math.max(0, c0y); cy <= Math.min(H - 1, c1y); cy++)
            for (int cx = Math.max(0, c0x); cx <= Math.min(W - 1, c1x); cx++) {
                int c = cy * W + cx;
                if (town.solid(c) || d2((cx + 0.5f) * Town.CELL, (cy + 0.5f) * Town.CELL, spX[s], spY[s]) > r * r) continue;
                spanCell[c] = (byte) (up ? 1 : 0);
                updateBlock(c);
            }
    }

    // ------------------------------------------------------------------ safe zones

    private void addZone(float zx, float zy) {
        if (zones >= MAX_ZONES) return;
        int z = zones++;
        zoneX[z] = zx;
        zoneY[z] = zy;
        zoneStatus[z] = ZONE_OPEN;
        zoneGuard[z] = -1;
        zoneBus[z] = -1;
        zoneStock[z] = ZONE_STOCK;
        int r = (int) Math.ceil(ZONE_RADIUS / Town.CELL);
        int ccx = (int) (zx / Town.CELL), ccy = (int) (zy / Town.CELL);
        for (int cy = Math.max(0, ccy - r); cy <= Math.min(H - 1, ccy + r); cy++)
            for (int cx = Math.max(0, ccx - r); cx <= Math.min(W - 1, ccx + r); cx++) {
                int c = cy * W + cx;
                if (town.solid(c)) continue;
                if (d2((cx + 0.5f) * Town.CELL, (cy + 0.5f) * Town.CELL, zx, zy) > ZONE_RADIUS * ZONE_RADIUS) continue;
                zoneCell[c] = (byte) (z + 1);
            }
        winX0[z] = Math.max(0, ccx - WIN_R);
        winY0[z] = Math.max(0, ccy - WIN_R);
        winW[z] = Math.min(W, ccx + WIN_R + 1) - winX0[z];
        winH[z] = Math.min(H, ccy + WIN_R + 1) - winY0[z];
        winF[z] = new short[winW[z] * winH[z]];
        winBack[z] = new short[winW[z] * winH[z]];
        Arrays.fill(winF[z], FAR);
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

    /** The pull of the open zones over zone z's reach: each cell, the nearest open zone covering it. */
    private void patchZone(int z) {
        int x0 = winX0[z], y0 = winY0[z], x1 = x0 + winW[z], y1 = y0 + winH[z];
        for (int cy = y0; cy < y1; cy++)
            for (int cx = x0; cx < x1; cx++) {
                short v = FAR;
                for (int w = 0; w < zones; w++) {
                    if (zoneStatus[w] != ZONE_OPEN) continue;
                    int lx = cx - winX0[w], ly = cy - winY0[w];
                    if (lx < 0 || ly < 0 || lx >= winW[w] || ly >= winH[w]) continue;
                    short f = winF[w][ly * winW[w] + lx];
                    if (f < v) v = f;
                }
                zoneF[cy * W + cx] = v;
            }
    }

    private void zoneStatus(int z, int status) {
        if (zoneStatus[z] == status) return;
        boolean wasOpen = zoneStatus[z] == ZONE_OPEN;
        zoneStatus[z] = status;
        if (wasOpen != (status == ZONE_OPEN)) patchZone(z);
    }

    // ------------------------------------------------------------------ checkpoints

    private int addCheckpoint(int e) {
        if (checkpoints >= MAX_CHECKPOINTS || e < 0 || exitClosed[e]) return -1;
        if (exitCp[e] != 0 && manned(exitCp[e] - 1)) return -1;
        int cp = checkpoints++;
        Town.Exit ex = town.exits.get(e);
        // the post: a few meters into town from the exit
        float ix = ex.edge == 1 ? -1 : ex.edge == 3 ? 1 : 0, iy = ex.edge == 0 ? 1 : ex.edge == 2 ? -1 : 0;
        int mid = ex.cells[ex.cells.length / 2];
        float bx = (mid % W + 0.5f) * Town.CELL, by = (mid / W + 0.5f) * Town.CELL;
        float qx = bx + ix * 10, qy = by + iy * 10;
        if (blockedAt(qx, qy)) {
            qx = bx;
            qy = by;
        }
        cpExit[cp] = e;
        cpX[cp] = qx;
        cpY[cp] = qy;
        cpTimer[cp] = SCREEN_TICKS * 10000 / screenRate;
        cpSquad[cp] = addSquad(POLICE, qx, qy, ROLE_CHECKPOINT, cp);
        if (cpSquad[cp] < 0) {
            checkpoints--;
            return -1;
        }
        exitCp[e] = cp + 1;
        return cp;
    }

    public boolean manned(int cp) {
        return squadAlive[cpSquad[cp]] > 0 && !exitClosed[cpExit[cp]];
    }

    /** People waiting at a checkpoint (an estimate: a few in the count may have left the line). */
    public int queued(int cp) {
        return cpTail[cp] - cpHead[cp];
    }

    private void checkpointsStep() {
        for (int cp = 0; cp < checkpoints; cp++) {
            if (!manned(cp)) {
                if (cpHead[cp] < cpTail[cp]) releaseQueue(cp);
                continue;
            }
            // the timer is in hundredths of a step, so faster screening (the upgrade) can be a fraction of a step
            if ((cpTimer[cp] -= 100) > 0) continue;
            cpTimer[cp] += Math.max(2, SCREEN_TICKS / squadAlive[cpSquad[cp]]) * 10000 / screenRate;
            while (cpHead[cp] < cpTail[cp]) {
                int i = cpQ[cp * QCAP + cpHead[cp] % QCAP];
                cpHead[cp]++;
                if (kind[i] == CIV && state[i] == QUEUE && target[i] == cp) {
                    screen(cp, i);
                    break;
                }
            }
        }
    }

    private void screen(int cp, int i) {
        cpScreened[cp]++;
        if (infect[i] > 0) {
            infectedHumans--;
            if (rng.chance(SCREEN_CATCH)) {
                detained++;
                cpStopped[cp]++;
                if (cpStopped[cp] == 1 || cpStopped[cp] % 10 == 0) event(E_STOPPED, cp);
            } else {
                breaches++;
                mark(MARK_BREACH, x[i], y[i]);
                event(E_BREACH, 0);
            }
        } else evacuated++;
        civs--;
        release(i);
    }

    /** The checkpoint can't screen any more: the line goes on its way. */
    private void releaseQueue(int cp) {
        for (int k = cpHead[cp]; k < cpTail[cp]; k++) {
            int i = cpQ[cp * QCAP + k % QCAP];
            if (kind[i] == CIV && state[i] == QUEUE && target[i] == cp) {
                state[i] = FLEE;
                target[i] = -1;
            }
        }
        cpHead[cp] = cpTail[cp];
    }

    // ------------------------------------------------------------------ the zombies' scent regions

    private boolean zOpen(int f) {
        return block[f] == 0 && barrier[f] == 0;
    }

    int coarseOf(int f) {
        return (f / W / COARSE) * CW + (f % W) / COARSE;
    }

    private void dirty(int f) {
        int c = coarseOf(f);
        if (coarseDirty[c]) return;
        coarseDirty[c] = true;
        dirtyList[dirtyN++] = c;
    }

    private final int[] localDist = new int[COARSE * COARSE], localQ = new int[COARSE * COARSE];

    /** Splits a coarse cell's open cells into regions (slots in scan order; a fifth region gets none). */
    private void rebuildCoarse(int cc) {
        int fx0 = (cc % CW) * COARSE, fy0 = (cc / CW) * COARSE, fx1 = Math.min(W, fx0 + COARSE), fy1 = Math.min(H, fy0 + COARSE);
        for (int fy = fy0; fy < fy1; fy++) for (int fx = fx0; fx < fx1; fx++) slotOf[fy * W + fx] = -1;
        int ns = 0;
        for (int fy = fy0; fy < fy1 && ns < RS; fy++)
            for (int fx = fx0; fx < fx1 && ns < RS; fx++) {
                int f = fy * W + fx;
                if (slotOf[f] >= 0 || !zOpen(f)) continue;
                slotOf[f] = (byte) ns;
                int head = 0, tail = 0;
                localQ[tail++] = f;
                while (head < tail) {
                    int g = localQ[head++], gx = g % W, gy = g / W;
                    for (int d = 0; d < 4; d++) {
                        int nx = gx + DX8[d], ny = gy + DY8[d];
                        if (nx < fx0 || ny < fy0 || nx >= fx1 || ny >= fy1) continue;
                        int h2 = ny * W + nx;
                        if (slotOf[h2] < 0 && zOpen(h2)) {
                            slotOf[h2] = (byte) ns;
                            localQ[tail++] = h2;
                        }
                    }
                }
                ns++;
            }
    }

    private int neighbor(int cc, int dir) {
        int cx = cc % CW, cy = cc / CW;
        switch (dir) {
            case 0: return cx + 1 < CW ? cc + 1 : -1;
            case 1: return cx > 0 ? cc - 1 : -1;
            case 2: return cy + 1 < CH ? cc + CW : -1;
            default: return cy > 0 ? cc - CW : -1;
        }
    }

    /** The fine cell pairs along a coarse cell's side: our cell k and the neighbor's (k from 0 to 3). */
    private int sideCell(int cc, int dir, int k, boolean far) {
        int fx0 = (cc % CW) * COARSE, fy0 = (cc / CW) * COARSE;
        int fx, fy;
        switch (dir) {
            case 0: fx = Math.min(W, fx0 + COARSE) - 1 + (far ? 1 : 0); fy = fy0 + k; break;
            case 1: fx = fx0 - (far ? 1 : 0); fy = fy0 + k; break;
            case 2: fx = fx0 + k; fy = Math.min(H, fy0 + COARSE) - 1 + (far ? 1 : 0); break;
            default: fx = fx0 + k; fy = fy0 - (far ? 1 : 0);
        }
        if (fx < 0 || fy < 0 || fx >= W || fy >= H) return -1;
        return fy * W + fx;
    }

    private void relink(int cc) {
        for (int s = 0; s < RS; s++) rmask[cc * RS + s] = 0;
        for (int dir = 0; dir < 4; dir++) {
            if (neighbor(cc, dir) < 0) continue;
            for (int k = 0; k < COARSE; k++) {
                int f = sideCell(cc, dir, k, false), g = sideCell(cc, dir, k, true);
                if (f < 0 || g < 0 || coarseOf(f) != cc) continue;
                int a = slotOf[f], b = slotOf[g];
                if (a >= 0 && b >= 0) rmask[cc * RS + a] |= (char) (1 << (dir * 4 + b));
            }
        }
    }

    /** Every region, from scratch (a new game, or one loaded). */
    void regionsAll() {
        for (int c = 0; c < CW * CH; c++) rebuildCoarse(c);
        for (int c = 0; c < CW * CH; c++) relink(c);
        for (int k = 0; k < dirtyN; k++) coarseDirty[dirtyList[k]] = false;
        dirtyN = 0;
    }

    /** The regions where a barrier, fence or raised bridge changed (and their neighbors' links). */
    void updateRegions() {
        if (dirtyN == 0) return;
        for (int k = 0; k < dirtyN; k++) rebuildCoarse(dirtyList[k]);
        for (int k = 0; k < dirtyN; k++) {
            int c = dirtyList[k];
            relink(c);
            for (int d = 0; d < 4; d++) {
                int nb = neighbor(c, d);
                if (nb >= 0) relink(nb);
            }
            coarseDirty[c] = false;
        }
        dirtyN = 0;
    }

    private static final int[] DX8 = {1, -1, 0, 0, 1, 1, -1, -1}, DY8 = {0, 0, 1, -1, 1, -1, 1, -1};

    /** Steps (between regions) to the nearest region with a person in it, up to HUNT_DEPTH. */
    void computeHunt() {
        Arrays.fill(hunt, FAR);
        int tail = 0;
        for (int i = 0; i < n; i++) {
            byte k = kind[i];
            // the scent of people where they stay put (not of those running past: that leads nowhere)
            // (squads at their posts are quiet: zombies find them by sight or by their gunfire, not by scent)
            if (k != CIV || infect[i] != 0 || state[i] == FLEE) continue;
            int f = town.cellAt(x[i], y[i]), s = slotOf[f];
            if (s < 0) continue;
            int c = coarseOf(f) * RS + s;
            if (hunt[c] == FAR) {
                hunt[c] = 0;
                hq[tail++] = c;
            }
        }
        for (int head = 0; head < tail; head++) {
            int c = hq[head];
            if (hunt[c] >= HUNT_DEPTH) continue;
            short nd = (short) (hunt[c] + 1);
            int m = rmask[c], cc = c / RS;
            for (int dir = 0; dir < 4; dir++) {
                int bits = (m >> (dir * 4)) & 15;
                if (bits == 0) continue;
                int nb = neighbor(cc, dir);
                for (int t = 0; t < RS; t++) {
                    if ((bits & (1 << t)) == 0) continue;
                    int b = nb * RS + t;
                    if (hunt[b] != FAR) continue;
                    hunt[b] = nd;
                    hq[tail++] = b;
                }
            }
        }
    }

    /** The scent where (ax, ay) is (for tests and probes). */
    public int huntAt(float ax, float ay) {
        int f = town.cellAt(ax, ay), s = slotOf[f];
        return s < 0 ? FAR : hunt[coarseOf(f) * RS + s];
    }

    // ------------------------------------------------------------------ distance fields, worked out over several steps

    /** Steps to the nearest open exit or open safe zone from a cell. */
    int ev(int c) {
        short a = exitF[c], b = zoneF[c];
        return a < b ? a : b;
    }

    private short[] jobOut(int j) {
        if (j == J_EXIT) return exitBack;
        if (j < J_SQUAD) return winBack[j - J_WIN];
        return squadField[j - J_SQUAD];
    }

    /** Starts a job's search: its field cleared and its sources (distance 0) queued. */
    private void jobInit(int j) {
        short[] out = jobOut(j);
        Arrays.fill(out, FAR);
        jTail = 0;
        jStopDepth = -1;
        jReached = 0;
        if (j == J_EXIT) {
            for (int e = 0; e < town.exits.size(); e++) {
                if (exitClosed[e]) continue;
                for (int c : town.exits.get(e).cells)
                    if (out[c] == FAR && block[c] == 0) {
                        out[c] = 0;
                        jq[jTail++] = c;
                    }
            }
        } else if (j < J_SQUAD) {
            int z = j - J_WIN;
            for (int ly = 0; ly < winH[z]; ly++)
                for (int lx = 0; lx < winW[z]; lx++) {
                    int c = (winY0[z] + ly) * W + winX0[z] + lx;
                    if (zoneCell[c] == z + 1 && block[c] == 0) {
                        out[ly * winW[z] + lx] = 0;
                        jq[jTail++] = c;
                    }
                }
        } else {
            int s = j - J_SQUAD;
            int c = town.cellAt(squadX[s], squadY[s]);
            out[c] = 0;
            jq[jTail++] = c;
            if (snapped(s, c)) jReached++;
            if (jReached >= squadSnapN[s]) jStopDepth = 6;
        }
        jInit[j] = true;
    }

    private boolean snapped(int s, int c) {
        for (int k = 0; k < squadSnapN[s]; k++) if (squadSnap[s * 8 + k] == c) return true;
        return false;
    }

    /**
     * Up to budget cells of job j's breadth-first search (8 ways, no corner cutting); returns the cells done. Sets
     * jFinished when the queue is empty, or a squad's search has passed the last of its members (and a few steps more).
     */
    private int jobRun(int j, int budget) {
        short[] out = jobOut(j);
        int bx0 = 0, by0 = 0, bw = W, bh = H, maxDepth = FAR - 1;
        int sq = -1;
        if (j >= J_WIN && j < J_SQUAD) {
            int z = j - J_WIN;
            bx0 = winX0[z];
            by0 = winY0[z];
            bw = winW[z];
            bh = winH[z];
            maxDepth = WIN_R;
        } else if (j >= J_SQUAD) sq = j - J_SQUAD;
        int head = jDone[j], pops = 0;
        jFinished = false;
        while (true) {
            if (head >= jTail) {
                jFinished = true;
                break;
            }
            int c = jq[head];
            int cx = c % W, cy = c / W;
            short dc = out[(cy - by0) * bw + cx - bx0];
            if (jStopDepth >= 0 && dc > jStopDepth) {
                jFinished = true;
                break;
            }
            if (pops >= budget) break;
            head++;
            pops++;
            if (dc >= maxDepth) continue;
            short nd = (short) (dc + 1);
            for (int d = 0; d < 8; d++) {
                int nx = cx + DX8[d], ny = cy + DY8[d];
                if (nx < bx0 || ny < by0 || nx >= bx0 + bw || ny >= by0 + bh) continue;
                int g = ny * W + nx, l = (ny - by0) * bw + nx - bx0;
                if (out[l] != FAR || block[g] != 0) continue;
                if (d >= 4 && (block[cy * W + nx] != 0 || block[ny * W + cx] != 0)) continue;
                out[l] = nd;
                jq[jTail++] = g;
                if (sq >= 0 && jStopDepth < 0 && snapped(sq, g) && ++jReached >= squadSnapN[sq]) jStopDepth = nd + 6;
            }
        }
        jDone[j] += pops;
        return pops;
    }

    /** Works a job out at once (a new game, or loading), as if it had run to the end. */
    private void computeNow(int j) {
        jDone[j] = 0;
        jobInit(j);
        jobRun(j, Integer.MAX_VALUE);
        jTotal[j] = jDone[j];
        jDone[j] = 0;
        jInit[j] = false;
        jobApply(j);
    }

    private void jobApply(int j) {
        if (j == J_EXIT) {
            short[] t = exitF;
            exitF = exitBack;
            exitBack = t;
        } else if (j < J_SQUAD) {
            int z = j - J_WIN;
            short[] t = winF[z];
            winF[z] = winBack[z];
            winBack[z] = t;
            patchZone(z);
        } else squadReady[j - J_SQUAD] = true;
    }

    /**
     * Asks for a job (again, from the start, if it's already waiting: its inputs have changed). A squad's way goes
     * ahead of field jobs not yet begun: a player waiting on an order matters more than a few seconds of routes.
     */
    private void enqueue(int j) {
        if (!jQueued[j]) {
            jQueued[j] = true;
            int at = jobQN;
            if (j >= J_SQUAD) {
                at = 0;
                while (at < jobQN && (jobQ[at] >= J_SQUAD || jInit[jobQ[at]] || jDone[jobQ[at]] > 0)) at++;
            }
            System.arraycopy(jobQ, at, jobQ, at + 1, jobQN - at);
            jobQ[at] = j;
            jobQN++;
        }
        jDone[j] = 0;
        jComputed[j] = false;
        jInit[j] = false;
    }

    private void dequeue(int j) {
        if (!jQueued[j]) return;
        int k = 0;
        while (jobQ[k] != j) k++;
        System.arraycopy(jobQ, k + 1, jobQ, k, jobQN - k - 1);
        jobQN--;
        jQueued[j] = false;
    }

    /** This step's share of the field work: JOB_BUDGET cells, jobs in the order they were asked for. */
    private void jobsStep() {
        int budget = JOB_BUDGET;
        while (jobQN > 0 && budget > 0) {
            int j = jobQ[0];
            boolean done;
            if (jComputed[j]) {
                // worked out already (on loading): count the cells off as the search would have
                int take = Math.min(budget, jTotal[j] - jDone[j]);
                jDone[j] += take;
                budget -= take;
                done = jDone[j] >= jTotal[j];
            } else {
                if (!jInit[j]) jobInit(j);
                budget -= jobRun(j, budget);
                done = jFinished;
            }
            if (!done) break;
            jQueued[j] = false;
            System.arraycopy(jobQ, 1, jobQ, 0, jobQN - 1);
            jobQN--;
            jobApply(j);
        }
    }

    /** Fences, bridges: the ways out, the zones' pull and moving squads' ways are worked out again. */
    private void blocksChanged() {
        blocksDirty = false;
        enqueue(J_EXIT);
        for (int z = 0; z < zones; z++)
            if (chgX1 >= winX0[z] && chgX0 < winX0[z] + winW[z] && chgY1 >= winY0[z] && chgY0 < winY0[z] + winH[z]) enqueue(J_WIN + z);
        chgX0 = chgY0 = Integer.MAX_VALUE;
        chgX1 = chgY1 = -1;
        for (int s = 0; s < squads; s++)
            if (squadMoving[s] && squadAlive[s] > 0) {
                snapshot(s);
                squadReady[s] = false;
                enqueue(J_SQUAD + s);
            }
    }

    private void snapshot(int s) {
        int k = 0;
        for (int i = 0; i < n && k < 8; i++) {
            if (squadOf[i] != s || kind[i] < POLICE) continue;
            int c = town.cellAt(x[i], y[i]);
            boolean dup = false;
            for (int q = 0; q < k; q++) dup |= squadSnap[s * 8 + q] == c;
            if (!dup) squadSnap[s * 8 + k++] = c;
        }
        squadSnapN[s] = k;
    }

    private final short[][] fieldPool = new short[6][];

    private void ensureField(int s) {
        if (squadField[s] != null) return;
        short[] f = null;
        for (int k = 0; k < fieldPool.length && f == null; k++) {
            if (fieldPool[k] != null) {
                f = fieldPool[k];
                fieldPool[k] = null;
            }
        }
        squadField[s] = f != null ? f : new short[W * H];
    }

    private void releaseSquadField(int s) {
        short[] f = squadField[s];
        if (f == null || jQueued[J_SQUAD + s]) return;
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

    /** No building or water on the line (sampled every 2 m; fences and raised bridges don't block the view). */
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

    boolean blockedAt(float ax, float ay) {
        if (ax < 0 || ay < 0 || ax >= town.sizeM() || ay >= town.sizeM()) return true;
        return block[((int) (ay / Town.CELL)) * W + (int) (ax / Town.CELL)] != 0;
    }

    // ------------------------------------------------------------------ commands

    /** Asks for something to happen at the start of the next step (from the screen, or a replay). */
    public void command(int type, int squad, float cx, float cy) {
        command(type, squad, cx, cy, cx, cy);
    }

    public void command(int type, int squad, float cx, float cy, float cx2, float cy2) {
        if (pendingN + CMD > pending.length) pending = Arrays.copyOf(pending, pending.length * 2);
        pending[pendingN++] = type;
        pending[pendingN++] = squad;
        pending[pendingN++] = Float.floatToIntBits(cx);
        pending[pendingN++] = Float.floatToIntBits(cy);
        pending[pendingN++] = Float.floatToIntBits(cx2);
        pending[pendingN++] = Float.floatToIntBits(cy2);
    }

    /** What a live placement costs. */
    public static int liveCost(int type, float cx, float cy, float cx2, float cy2) {
        switch (type) {
            case C_ROADBLOCK: return Plan.COST[Plan.ROADBLOCK];
            case C_POLICE: return Plan.COST[Plan.POLICE];
            case C_ARMY: return Plan.COST[Plan.ARMY];
            case C_SNIPER: return Plan.COST[Plan.SNIPER];
            case C_CHECKPOINT: return Plan.COST[Plan.CHECKPOINT];
            case C_FENCE: return Plan.fenceCost(cx, cy, cx2, cy2);
            case C_RESUPPLY: return RESUPPLY_COST;
            default: return 0;
        }
    }

    /** The live command that places a Plan kind (or 0 if it can't be placed live). */
    public static int commandFor(int planKind) {
        switch (planKind) {
            case Plan.ROADBLOCK: return C_ROADBLOCK;
            case Plan.POLICE: return C_POLICE;
            case Plan.ARMY: return C_ARMY;
            case Plan.SNIPER: return C_SNIPER;
            case Plan.CHECKPOINT: return C_CHECKPOINT;
            case Plan.FENCE: return C_FENCE;
            default: return 0;
        }
    }

    private void apply(int type, int s, float cx, float cy, float cx2, float cy2) {
        int cost = liveCost(type, cx, cy, cx2, cy2);
        if (cost > budget) return;
        switch (type) {
            case C_MOVE:
                if (s < 0 || s >= squads || squadAlive[s] == 0 || squadRole[s] != ROLE_FIELD || squadKind[s] == SNIPER) return;
                if (blockedAt(cx, cy) || town.reach[town.cellAt(cx, cy)] == 0) return;
                moveSquad(s, cx, cy);
                break;
            case C_ROADBLOCK:
                if (Plan.invalid(town, Plan.ROADBLOCK, cx, cy, null, null, 0) != null || blockedAt(cx, cy)) return;
                for (int r = 0; r < roadblocks; r++) if (rbHp[r] > 0 && d2(rbX[r], rbY[r], cx, cy) < 14 * 14) return;
                if (roadblocks >= MAX_ROADBLOCKS) return;
                addRoadblock(cx, cy);
                break;
            case C_POLICE:
            case C_ARMY:
            case C_SNIPER: {
                int pk = type == C_POLICE ? Plan.POLICE : type == C_ARMY ? Plan.ARMY : Plan.SNIPER;
                float[] p = Plan.snap(town, pk, cx, cy);
                if (Plan.invalid(town, pk, p[0], p[1], null, null, 0) != null || rfN >= MAX_REINFORCEMENTS) return;
                if (pk != Plan.SNIPER && blockedAt(p[0], p[1])) return;
                int pendingSquads = rfN;
                if (squads + pendingSquads >= MAX_SQUADS) return;
                rfKind[rfN] = pk;
                rfX[rfN] = p[0];
                rfY[rfN] = p[1];
                rfTick[rfN] = tick + reinforceTicks[pk];
                rfN++;
                break;
            }
            case C_CHECKPOINT:
                if (addCheckpoint(Plan.exitNear(town, cx, cy)) < 0) return;
                break;
            case C_FENCE:
                if (fences >= MAX_FENCES || Plan.invalidFence(town, cx, cy, cx2, cy2, -1, -1) != null) return;
                addFence(cx, cy, cx2, cy2);
                break;
            case C_RESUPPLY:
                if (!orderTruck(s)) return;
                break;
            case C_ALARM:
                if (alarm || seconds() < ALARM_READY) return;
                alarm = true;
                for (int i = 0; i < n; i++) if (kind[i] == CIV && state[i] == CALM) state[i] = EVAC;
                return;
            default:
                return;
        }
        budget -= cost;
    }

    private void moveSquad(int s, float cx, float cy) {
        squadX[s] = cx;
        squadY[s] = cy;
        squadMoving[s] = true;
        squadReady[s] = false;
        ensureField(s);
        int m = 0;
        for (int i = 0; i < n; i++)
            if (squadOf[i] == s && kind[i] >= POLICE) {
                slot(i, s, m++);
                state[i] = MOVE;
            }
        snapshot(s);
        enqueue(J_SQUAD + s);
    }

    // ------------------------------------------------------------------ one step

    public void step() {
        if (outcome != RUNNING) return;
        for (int k = 0; k + CMD - 1 < pendingN; k += CMD) {
            if (logN + LOG > log.length) log = Arrays.copyOf(log, log.length * 2);
            log[logN++] = tick;
            System.arraycopy(pending, k, log, logN, CMD);
            logN += CMD;
            apply(pending[k], pending[k + 1], Float.intBitsToFloat(pending[k + 2]), Float.intBitsToFloat(pending[k + 3]),
                    Float.intBitsToFloat(pending[k + 4]), Float.intBitsToFloat(pending[k + 5]));
        }
        pendingN = 0;
        missionEvents();
        reinforcementsStep();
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
                case ARMY:
                case SNIPER: unit(i); break;
                default:
            }
        }
        squadsStep();
        fencesStep();
        noise();
        zonesStep();
        checkpointsStep();
        depotsStep();
        vehiclesStep();
        updateRegions();
        if (blocksDirty) blocksChanged();
        jobsStep();
        tick++;
        if (zombies > peakZombies) peakZombies = zombies;
        if (zombies == 0 && infectedHumans == 0 && pendingCarriers() == 0 && !outbreaksAhead()) outcome = CONTAINED;
        else if (civs == 0 && pendingCarriers() == 0 && units == 0) outcome = TOWN_EMPTY;
        else if (civs == 0 && pendingCarriers() == 0 && !mopUp) {
            // everyone is out (or sheltered) and squads are still standing: the outbreak can still be ended
            mopUp = true;
            event(E_MOP_UP, 0);
        }
        else if (tick * DT >= scenario.timeLimit) outcome = TIME_UP;
    }

    /** Infected people sheltered in zones or on a bus, who will turn or get out later. */
    public int pendingCarriers() {
        int c = 0;
        for (int z = 0; z < zones; z++) c += zoneCarriers[z];
        for (int v = 0; v < MAX_VEH; v++) if (vType[v] != 0) c += vCarr[v];
        return c;
    }

    private boolean outbreaksAhead() {
        List<Scenario.Event> ev = scenario.events;
        for (int k = evNext; k < ev.size(); k++) {
            int t = ev.get(k).type;
            if (t == Scenario.Event.BUS || t == Scenario.Event.OUTBREAK) return true;
        }
        return false;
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

    // ------------------------------------------------------------------ mission events

    private void missionEvents() {
        List<Scenario.Event> ev = scenario.events;
        while (evWarnNext < ev.size() && tick >= (ev.get(evWarnNext).at - 60) / DT) {
            if (ev.get(evWarnNext).warn.length() > 0 && tick < ev.get(evWarnNext).at / DT) event(E_WARN, evWarnNext);
            evWarnNext++;
        }
        while (evNext < ev.size() && tick >= ev.get(evNext).at / DT) {
            Scenario.Event e = ev.get(evNext);
            switch (e.type) {
                case Scenario.Event.BUS: busArrives(e.x, e.y, e.n, e.m); break;
                case Scenario.Event.BRIDGE: raiseSpan(e.x, e.y, e.n, e.m > 0 ? tick + (int) (e.m / DT) : -1); break;
                case Scenario.Event.EXIT_CLOSED: closeExit(e.x, e.y); break;
                case Scenario.Event.FUNDS: budget += e.n; break;
                case Scenario.Event.OUTBREAK: outbreak(e.x, e.y, e.n); break;
                case Scenario.Event.REINFORCE:
                    if (rfN < MAX_REINFORCEMENTS) {
                        rfKind[rfN] = e.n;
                        rfX[rfN] = e.x;
                        rfY[rfN] = e.y;
                        rfTick[rfN] = tick;
                        rfN++;
                    }
                    break;
                default:
            }
            event(E_MISSION, evNext);
            evNext++;
        }
        for (int s = 0; s < spans; s++)
            if (spUp[s] && spUntil[s] >= 0 && tick >= spUntil[s]) {
                markSpan(s, false);
                event(E_BRIDGE_DOWN, s);
            }
    }

    /** A bus pulls in: its passengers get off near the stop, some of them bitten on the way. */
    private void busArrives(float bx, float by, int count, int sick) {
        for (int p = 0; p < count; p++) {
            float ax = bx, ay = by;
            for (int t = 0; t < 8; t++) {
                float qx = bx + rng.signed() * 14, qy = by + rng.signed() * 14;
                if (!blockedAt(qx, qy)) {
                    ax = qx;
                    ay = qy;
                    break;
                }
            }
            if (blockedAt(ax, ay)) continue;
            int i = alloc();
            if (i < 0) break;
            civAt(i, ax, ay);
            population++;
            if (p < sick) {
                infect[i] = 100 + rng.nextInt(200);
                infectedHumans++;
                everInfected++;
            }
        }
    }

    private void closeExit(float ax, float ay) {
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int e = 0; e < town.exits.size(); e++) {
            float d = d2(town.exits.get(e).x, town.exits.get(e).y, ax, ay);
            if (d < bd && !exitClosed[e]) {
                bd = d;
                best = e;
            }
        }
        if (best < 0) return;
        exitClosed[best] = true;
        if (exitCp[best] != 0) releaseQueue(exitCp[best] - 1);
        enqueue(J_EXIT);
    }

    // ------------------------------------------------------------------ reinforcements, supplies, vehicles

    private void reinforcementsStep() {
        for (int k = 0; k < rfN; k++) {
            if (rfTick[k] > tick) continue;
            int pk = rfKind[k];
            float tx = rfX[k], ty = rfY[k];
            rfN--;
            for (int q = k; q < rfN; q++) {
                rfKind[q] = rfKind[q + 1];
                rfTick[q] = rfTick[q + 1];
                rfX[q] = rfX[q + 1];
                rfY[q] = rfY[q + 1];
            }
            k--;
            int s;
            if (pk == Plan.SNIPER) s = addSquad(SNIPER, tx, ty, ROLE_FIELD, -1);
            else {
                int e = entryFor(tx, ty);
                if (e < 0) continue;
                s = addSquad(pk == Plan.ARMY ? ARMY : POLICE, (e % W + 0.5f) * Town.CELL, (e / W + 0.5f) * Town.CELL, ROLE_FIELD, -1);
                if (s >= 0) moveSquad(s, tx, ty);
            }
            if (s >= 0) event(E_ARRIVED, s);
        }
    }

    /** The exit cell where help for (tx, ty) comes in: the end of the way out from there, or the nearest open exit. */
    private int entryFor(float tx, float ty) {
        int c = town.cellAt(tx, ty);
        if (exitF[c] != FAR) {
            for (int guard = 0; exitF[c] > 0 && guard < W * 4; guard++) {
                int nb = downhill(exitF, c);
                if (nb < 0) break;
                c = nb;
            }
            if (exitF[c] == 0) return c;
        }
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int e = 0; e < town.exits.size(); e++) {
            Town.Exit ex = town.exits.get(e);
            int mid = ex.cells[ex.cells.length / 2];
            float d = d2(ex.x, ex.y, tx, ty);
            if (!exitClosed[e] && block[mid] == 0 && d < bd) {
                bd = d;
                best = mid;
            }
        }
        return best;
    }

    private int freeVehicle() {
        for (int v = 0; v < MAX_VEH; v++) if (vType[v] == 0) return v;
        return -1;
    }

    /** The way from a cell to the nearest exit along the exit field, into vehicle v's path; its length (0: none). */
    private int trace(int v, int start) {
        int c = start;
        if (exitF[c] == FAR) {
            // a rooftop or a corner: the nearest cell with a way out
            int best = -1, cx = c % W, cy = c / W;
            for (int r = 1; r <= 4 && best < 0; r++)
                for (int yy = Math.max(0, cy - r); yy <= Math.min(H - 1, cy + r); yy++)
                    for (int xx = Math.max(0, cx - r); xx <= Math.min(W - 1, cx + r); xx++) {
                        int g = yy * W + xx;
                        if (exitF[g] != FAR && (best < 0 || exitF[g] < exitF[best])) best = g;
                    }
            if (best < 0) return 0;
            c = best;
        }
        int base = v * PATH_MAX, len = 0;
        vPath[base + len++] = c;
        while (exitF[c] > 0 && len < PATH_MAX) {
            int nb = downhill(exitF, c);
            if (nb < 0) break;
            c = nb;
            vPath[base + len++] = c;
        }
        return len;
    }

    private boolean orderTruck(int s) {
        if (s < 0 || s >= squads || squadAlive[s] == 0) return false;
        int v = freeVehicle();
        if (v < 0) return false;
        float mx = 0, my = 0;
        int m = 0;
        for (int i = 0; i < n; i++)
            if (squadOf[i] == s && kind[i] >= POLICE) {
                mx += x[i];
                my += y[i];
                m++;
            }
        if (m == 0) return false;
        int len = trace(v, town.cellAt(mx / m, my / m));
        if (len < 1) return false;
        vType[v] = V_TRUCK;
        vTarget[v] = s;
        vRounds[v] = TRUCK_ROUNDS;
        vLen[v] = len;
        vIdx[v] = len - 1;
        vOff[v] = 0;
        vState[v] = VS_IN;
        vStuck[v] = 0;
        vLoad[v] = vCarr[v] = 0;
        place(v);
        vPX[v] = vX[v];
        vPY[v] = vY[v];
        return true;
    }

    private float segLen(int a, int b) {
        return a % W != b % W && a / W != b / W ? 5.656854f : 4f;
    }

    /** Along the path, forward (dir 1) or back (-1); true on reaching that end. */
    private boolean drive(int v, int dir, float speed) {
        int base = v * PATH_MAX, len = vLen[v];
        if (len <= 1) return true;
        int ahead = dir > 0 ? Math.min(len - 1, vIdx[v] + 1) : (vOff[v] > 0 ? vIdx[v] : Math.max(0, vIdx[v] - 1));
        if (spanCell[vPath[base + ahead]] != 0) {
            // a raised bridge: wait, then go round
            if (++vStuck[v] > 24) reroute(v);
            return false;
        }
        vStuck[v] = 0;
        float dist = speed * DT;
        if (dir > 0) {
            vOff[v] += dist;
            while (vIdx[v] < len - 1) {
                float seg = segLen(vPath[base + vIdx[v]], vPath[base + vIdx[v] + 1]);
                if (vOff[v] < seg) break;
                vOff[v] -= seg;
                vIdx[v]++;
            }
            if (vIdx[v] >= len - 1) {
                vIdx[v] = len - 1;
                vOff[v] = 0;
                return true;
            }
            return false;
        }
        vOff[v] -= dist;
        while (vOff[v] < 0 && vIdx[v] > 0) {
            vIdx[v]--;
            vOff[v] += segLen(vPath[base + vIdx[v]], vPath[base + vIdx[v] + 1]);
        }
        if (vIdx[v] == 0 && vOff[v] <= 0) {
            vOff[v] = 0;
            return true;
        }
        return false;
    }

    private void reroute(int v) {
        vStuck[v] = 0;
        int base = v * PATH_MAX;
        boolean out = vState[v] == VS_OUT;
        int start = out ? vPath[base + vIdx[v]]
                : vType[v] == V_BUS ? town.cellAt(zoneX[vTarget[v]], zoneY[vTarget[v]])
                : town.cellAt(squadX[vTarget[v]], squadY[vTarget[v]]);
        int len = trace(v, start);
        if (len < 1) return;
        vLen[v] = len;
        vIdx[v] = out ? 0 : len - 1;
        vOff[v] = 0;
    }

    private void place(int v) {
        int base = v * PATH_MAX, k = vIdx[v];
        int a = vPath[base + k];
        float ax = (a % W + 0.5f) * Town.CELL, ay = (a / W + 0.5f) * Town.CELL;
        if (k + 1 < vLen[v] && vOff[v] > 0) {
            int b = vPath[base + k + 1];
            float t = vOff[v] / segLen(a, b);
            ax += ((b % W + 0.5f) * Town.CELL - ax) * t;
            ay += ((b / W + 0.5f) * Town.CELL - ay) * t;
        }
        vX[v] = ax;
        vY[v] = ay;
    }

    private void vehiclesStep() {
        for (int v = 0; v < MAX_VEH; v++) {
            if (vType[v] == 0) continue;
            vPX[v] = vX[v];
            vPY[v] = vY[v];
            boolean bus = vType[v] == V_BUS;
            switch (vState[v]) {
                case VS_IDLE:
                    busIdle(v);
                    break;
                case VS_OUT:
                    if (drive(v, 1, bus ? BUS_SPEED : TRUCK_SPEED)) {
                        if (bus) unload(v);
                        else {
                            vType[v] = 0;
                            continue;
                        }
                    }
                    break;
                case VS_PAUSE:
                    if (--vTimer[v] <= 0) vState[v] = bus ? VS_BACK : VS_OUT;
                    break;
                case VS_BACK:
                    if (drive(v, -1, BUS_SPEED)) {
                        vState[v] = VS_IDLE;
                        vTimer[v] = 20;
                    }
                    break;
                default: // VS_IN: a truck on its way to a squad
                    if (drive(v, -1, TRUCK_SPEED)) {
                        refill(v);
                        vState[v] = VS_PAUSE;
                        vTimer[v] = 12;
                    }
            }
            if (vLen[v] > 0) place(v);
        }
    }

    /** A bus at its zone: when enough are waiting (and the zone isn't overrun), it fills up and goes. */
    private void busIdle(int v) {
        int z = vTarget[v];
        if (vTimer[v] > 0) {
            vTimer[v]--;
            return;
        }
        if (zoneStatus[z] == ZONE_BREACHED || zoneCount[z] < BUS_MIN) {
            vTimer[v] = 8;
            vRounds[v] = 0;
            return;
        }
        // a full bus goes at once; otherwise it waits half a minute for more
        if (zoneCount[z] < BUS_SEATS && zoneStatus[z] != ZONE_FULL && vRounds[v]++ < 120) return;
        vRounds[v] = 0;
        int len = trace(v, town.cellAt(zoneX[z], zoneY[z]));
        if (len < 2) {
            vTimer[v] = 40;
            return;
        }
        vLen[v] = len;
        vIdx[v] = 0;
        vOff[v] = 0;
        int seats = Math.min(BUS_SEATS, zoneCount[z]), carr = 0;
        for (int k = 0; k < seats; k++) {
            if (zoneCarriers[z] > 0 && rng.nextInt(zoneCount[z]) < zoneCarriers[z])
                vCarrTick[v * BUS_SEATS + carr++] = zoneCarrierTick[z][--zoneCarriers[z]];
            zoneCount[z]--;
        }
        vLoad[v] = seats - carr;
        vCarr[v] = carr;
        vState[v] = VS_OUT;
        if (zoneStatus[z] == ZONE_FULL && zoneCount[z] < ZONE_CAPACITY) {
            zoneStatus(z, ZONE_OPEN);
            event(E_ZONE_ROOM, z);
        }
    }

    /** A bus at the exit: its passengers are out of town (the infected among them stopped if the exit is screened). */
    private void unload(int v) {
        int end = vPath[v * PATH_MAX + vLen[v] - 1];
        int e = cellExit[end] - 1, cp = e >= 0 ? exitCp[e] - 1 : -1;
        boolean screened = cp >= 0 && manned(cp);
        evacuated += vLoad[v];
        bused += vLoad[v];
        zoneBused[vTarget[v]] += vLoad[v];
        for (int k = 0; k < vCarr[v]; k++) {
            if (screened && rng.chance(SCREEN_CATCH)) {
                detained++;
                cpStopped[cp]++;
                cpScreened[cp]++;
            } else {
                breaches++;
                mark(MARK_BREACH, vX[v], vY[v]);
                event(E_BREACH, 0);
            }
        }
        if (screened) cpScreened[cp] += vLoad[v];
        vLoad[v] = vCarr[v] = 0;
        vState[v] = VS_PAUSE;
        vTimer[v] = 8;
    }

    /** A supply truck hands out its rounds to every unit near it. */
    private void refill(int v) {
        float tx = vX[v], ty = vY[v];
        for (int i = 0; i < n && vRounds[v] > 0; i++) {
            byte k = kind[i];
            if (k < POLICE || d2(x[i], y[i], tx, ty) > TRUCK_RANGE * TRUCK_RANGE) continue;
            int give = Math.min(ammoMax[k] - ammo[i], vRounds[v]);
            if (give <= 0) continue;
            ammo[i] += give;
            squadAmmo[squadOf[i]] += give;
            vRounds[v] -= give;
        }
        event(E_RESUPPLIED, vTarget[v]);
    }

    private void depotsStep() {
        if (depots == 0 && zones == 0 || (tick & 3) != 0) return;
        for (int i = 0; i < n; i++) {
            byte k = kind[i];
            if (k < POLICE || ammo[i] >= ammoMax[k]) continue;
            int s = squadOf[i];
            if (squadRole[s] == ROLE_GUARD) {
                // a safe zone keeps rounds for its guards
                int z = squadRef[s];
                if (zoneStock[z] > 0 && d2(x[i], y[i], zoneX[z], zoneY[z]) < (ZONE_RADIUS + 8) * (ZONE_RADIUS + 8)) {
                    int give = Math.min(Math.min(ammoMax[k] - ammo[i], 6), zoneStock[z]);
                    ammo[i] += give;
                    squadAmmo[s] += give;
                    zoneStock[z] -= give;
                }
                continue;
            }
            for (int dp = 0; dp < depots; dp++) {
                if (depStock[dp] <= 0 || d2(x[i], y[i], depX[dp], depY[dp]) > DEPOT_RANGE * DEPOT_RANGE) continue;
                int give = Math.min(Math.min(ammoMax[k] - ammo[i], 6), depStock[dp]);
                ammo[i] += give;
                squadAmmo[squadOf[i]] += give;
                depStock[dp] -= give;
                break;
            }
        }
    }

    private void squadsStep() {
        for (int s = 0; s < squads; s++) {
            if (squadNoise[s] > 0) squadNoise[s]--;
            if (squadAlive[s] == 0) continue;
            if (!squadLow[s] && squadAmmo[s] * 4 < squadAmmoMax[s]) {
                squadLow[s] = true;
                event(E_LOW_AMMO, s);
            } else if (squadLow[s] && squadAmmo[s] * 2 >= squadAmmoMax[s]) squadLow[s] = false;
        }
    }

    // ------------------------------------------------------------------ people

    private void civ(int i) {
        if (infect[i] > 0 && --infect[i] == 0) {
            civs--;
            infectedHumans--;
            turn(i);
            return;
        }
        if (state[i] == QUEUE) return; // in line at a checkpoint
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
        if (ev(c) != FAR) {
            int nb = downhillEvac(c);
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
            if (len < 0.5f) {
                arrive(i);
                return;
            }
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
                    if (kind[j] == CIV && state[j] != FLEE && state[j] != QUEUE && d2(x[i], y[i], x[j], y[j]) < r * r) state[j] = FLEE;
    }

    /** Out through an exit (or into the line at its checkpoint), or into an open safe zone. */
    private void arrive(int i) {
        int c = town.cellAt(x[i], y[i]);
        int e = cellExit[c] - 1;
        if (e >= 0 && !exitClosed[e]) {
            int cp = exitCp[e] - 1;
            if (cp >= 0 && manned(cp)) {
                if (cpTail[cp] - cpHead[cp] < QCAP) {
                    cpQ[cp * QCAP + cpTail[cp] % QCAP] = i;
                    cpTail[cp]++;
                    state[i] = QUEUE;
                    target[i] = cp;
                }
                return;
            }
            if (infect[i] == 0) evacuated++;
            else {
                breaches++;
                infectedHumans--;
                mark(MARK_BREACH, x[i], y[i]);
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
                zoneStatus(z, ZONE_FULL);
                event(E_ZONE_FULL, z);
            }
        }
    }

    private void newWander(int i, float ax, float ay, float r) {
        for (int k = 0; k < 4; k++) {
            float gx = ax + rng.signed() * r, gy = ay + rng.signed() * r;
            if (!blockedAt(gx, gy)) {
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
            if (d >= 4 && (block[cy * W + nx] != 0 || block[ny * W + cx] != 0)) continue;
            bd = f[j];
            best = j;
        }
        return best;
    }

    /** The same over the way out: the nearer of an exit and an open safe zone. */
    private int downhillEvac(int c) {
        int cx = c % W, cy = c / W, best = -1;
        int bd = ev(c);
        for (int d = 0; d < 8; d++) {
            int nx = cx + DX8[d], ny = cy + DY8[d];
            if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
            int j = ny * W + nx;
            int v = ev(j);
            if (v >= bd) continue;
            if (d >= 4 && (block[cy * W + nx] != 0 || block[ny * W + cx] != 0)) continue;
            bd = v;
            best = j;
        }
        return best;
    }

    /**
     * Moves an agent along (dx, dy) (a unit vector) at a speed, sliding along walls. Zombies can't go through
     * roadblocks or fences: they batter them instead. Returns false if it couldn't move at all.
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
        if (block[c] != 0) return false;
        return !isZombie || barrier[c] == 0;
    }

    private void batter(float ax, float ay) {
        if (ax < 0 || ay < 0 || ax >= town.sizeM() || ay >= town.sizeM()) return;
        int c = town.cellAt(ax, ay);
        int f = fenceCell[c] - 1;
        if (f >= 0) {
            fPush[f]++;
            return;
        }
        int r = barrier[c] - 1;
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
        if (was >= POLICE) {
            int s = squadOf[i];
            if (s >= 0) {
                squadAlive[s]--;
                squadAmmo[s] -= ammo[i];
                squadAmmoMax[s] -= ammoMax[was];
                if (squadAlive[s] == 0) {
                    event(squadRole[s] == ROLE_CHECKPOINT ? E_CHECKPOINT_LOST : squadRole[s] == ROLE_GUARD ? E_GUARDS_LOST : E_SQUAD_LOST,
                            squadRole[s] == ROLE_FIELD ? s : squadRef[s]);
                    dequeue(J_SQUAD + s);
                    squadMoving[s] = false;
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
        ammo[i] = 0;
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

    private int crossFar, crossEntry;

    /** The crossing from slot s of coarse cell cc to slot t next door in direction dir: the second pair along, or the first. */
    private void crossing(int cc, int s, int dir, int t) {
        int found = 0;
        crossFar = crossEntry = -1;
        for (int k = 0; k < COARSE && found < 2; k++) {
            int f = sideCell(cc, dir, k, false), g = sideCell(cc, dir, k, true);
            if (f < 0 || g < 0 || coarseOf(f) != cc || slotOf[f] != s || slotOf[g] != t) continue;
            crossEntry = f;
            crossFar = g;
            found++;
        }
    }

    /** Follows the scent toward people, through the openings between coarse cells; false if there's none here. */
    private boolean followHunt(int i, float speed) {
        int here = town.cellAt(x[i], y[i]);
        int s = slotOf[here];
        if (s < 0) return false;
        int cc = coarseOf(here), node = cc * RS + s;
        short h = hunt[node];
        if (h == FAR || h == 0) return false;
        int m = rmask[node], bestDir = -1, bestT = -1;
        short bd = h;
        for (int dir = 0; dir < 4; dir++) {
            int bits = (m >> (dir * 4)) & 15;
            if (bits == 0) continue;
            int nb = neighbor(cc, dir);
            for (int t = 0; t < RS; t++) {
                if ((bits & (1 << t)) == 0) continue;
                if (hunt[nb * RS + t] < bd) {
                    bd = hunt[nb * RS + t];
                    bestDir = dir;
                    bestT = t;
                }
            }
        }
        if (bestDir < 0) return false;
        crossing(cc, s, bestDir, bestT);
        if (crossFar < 0) return false;
        // within the region, step by step (it may be bent round a corner) to the cell next to the crossing
        int goal = crossFar;
        if (crossEntry != here) {
            int st = localStep(cc, s, here, crossEntry);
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
        int s = slotOf[here];
        if (s < 0 || here == there || slotOf[there] != s || coarseOf(there) != coarseOf(here)) return false;
        int st = localStep(coarseOf(here), s, here, there);
        if (st < 0) return false;
        float dx = (st % W + 0.5f) * Town.CELL - x[i], dy = (st / W + 0.5f) * Town.CELL - y[i];
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        return d > 0.01f && move(i, dx / d, dy / d, speed, true);
    }

    /** The next cell from 'from' toward 'to' inside one region (4 ways), or -1. */
    private int localStep(int cc, int s, int from, int to) {
        int bx = (cc % CW) * COARSE, by = (cc / CW) * COARSE;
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
                if (localDist[nl] >= 0 || fx >= W || fy >= H || slotOf[fy * W + fx] != s) continue;
                localDist[nl] = localDist[l] + 1;
                localQ[tail++] = nl;
            }
        }
        int fl = (from / W - by) * COARSE + (from % W - bx);
        if (from % W < bx || from % W >= bx + COARSE || from / W < by || from / W >= by + COARSE || localDist[fl] < 0) return -1;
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
        mark(MARK_BITE, x[t], y[t]);
        infect[t] = INCUBATION_MIN + rng.nextInt(INCUBATION_RANGE);
        if (kind[t] != CIV) infect[t] = infect[t] / 2; // fighting at close quarters: a worse bite
        infectedHumans++;
        if (kind[t] == CIV && state[t] != FLEE && state[t] != QUEUE) panic(t);
        target[z] = -1;
        cool[z] = BITE_TICKS * 2;
    }

    // ------------------------------------------------------------------ police, soldiers and snipers

    private void unit(int i) {
        if (infect[i] > 0 && --infect[i] == 0) {
            infectedHumans--;
            turn(i);
            return;
        }
        int s = squadOf[i];
        byte k = kind[i];
        // shoot (snipers see over the roofs)
        if (cool[i] > 0) cool[i]--;
        else if (((tick + i) & 1) == 0 && ammo[i] > 0) {
            int z = nearestZombie(x[i], y[i], RANGE[k], k != SNIPER);
            if (z >= 0) {
                cool[i] = FIRE_TICKS[k];
                ammo[i]--;
                if (s >= 0) squadAmmo[s]--;
                float d = (float) Math.sqrt(d2(x[i], y[i], x[z], y[z]));
                float hit = ACCURACY[k] * (1 - 0.5f * d / RANGE[k]);
                int f = fxN++ & (FX - 1);
                fxX0[f] = x[i];
                fxY0[f] = y[i];
                fxX1[f] = x[z];
                fxY1[f] = y[z];
                fxTick[f] = tick;
                fxKind[f] = k;
                if (rng.chance(hit)) kill(z);
                if (s >= 0 && squadNoise[s] == 0 && noiseN < noiseX.length) {
                    squadNoise[s] = 8;
                    noiseX[noiseN] = x[i];
                    noiseY[noiseN] = y[i];
                    noiseR[noiseN] = k == SNIPER ? -1 : 1;
                    noiseN++;
                }
            }
        }
        if (k == SNIPER) return; // they keep to their roof
        // move
        float dx = hx[i] - x[i], dy = hy[i] - y[i];
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (state[i] == MOVE && s >= 0) {
            if (!squadReady[s]) return; // waiting for the way there
            if (squadField[s] != null && d > 8) {
                int c = town.cellAt(x[i], y[i]);
                int nb = downhill(squadField[s], c);
                if (nb >= 0) {
                    float mx = (nb % W + 0.5f) * Town.CELL - x[i], my = (nb / W + 0.5f) * Town.CELL - y[i];
                    float ml = (float) Math.sqrt(mx * mx + my * my);
                    if (ml > 0.01f) move(i, mx / ml, my / ml, UNIT_SPEED, false);
                    return;
                }
            }
        }
        if (d > 0.6f) {
            move(i, dx / d, dy / d, d > 3 ? UNIT_SPEED : 1.0f, false);
        } else if (state[i] == MOVE) {
            state[i] = HOLD;
            if (s >= 0) settle(s);
        }
    }

    /** Every member of a moving squad has arrived: drop its way there. */
    private void settle(int s) {
        for (int j = 0; j < n; j++) if (squadOf[j] == s && state[j] == MOVE && kind[j] >= POLICE) return;
        squadMoving[s] = false;
        squadReady[s] = false;
        releaseSquadField(s);
    }

    /** A mark for the screen (not part of the game state: never read by the game, not saved or hashed). */
    private void mark(int type, float mx, float my) {
        int m = markN++ & (MARKS - 1);
        markX[m] = mx;
        markY[m] = my;
        markTick[m] = tick;
        markType[m] = (byte) type;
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

    /** Gunfire: zombies near it come to look, calm people near it run (snipers' rifles carry less far). */
    private void noise() {
        for (int k = 0; k < noiseN; k++) {
            float ax = noiseX[k], ay = noiseY[k];
            boolean quiet = noiseR[k] < 0;
            float r = quiet ? NOISE_Z_QUIET : NOISE_Z, rc = quiet ? NOISE_CIV_QUIET : NOISE_CIV;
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
                        if (kind[j] != CIV || state[j] == FLEE || state[j] == QUEUE) continue;
                        if (d2(x[j], y[j], ax, ay) > rc * rc) continue;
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
                        if (kind[j] >= POLICE && d2(x[j], y[j], zoneX[z], zoneY[z]) < rd * rd) def = true;
                }
            zoneZombies[z] = zc;
            zoneDefended[z] = def;
            if (zc > 0 && !def) {
                if (zoneStatus[z] == ZONE_OPEN) event(E_ZONE_BREACHED, z);
                zoneStatus(z, ZONE_BREACHED);
                zoneClear[z] = 0;
                if (zoneCount[z] > 0 && (((tick + z) >> 2) & 1) == 0) {
                    // a bite inside: one more zombie among the sheltered
                    zoneCount[z]--;
                    shelteredLost++;
                    everInfected++;
                    if (zoneCarriers[z] > zoneCount[z]) zoneCarriers[z] = zoneCount[z];
                    spawnZombie(zoneX[z] + rng.signed() * 4, zoneY[z] + rng.signed() * 4);
                }
            } else if (zoneStatus[z] == ZONE_BREACHED && zc == 0) {
                if (++zoneClear[z] >= 10) {
                    zoneStatus(z, zoneCount[z] >= ZONE_CAPACITY ? ZONE_FULL : ZONE_OPEN);
                    event(E_ZONE_REOPENED, z);
                }
            }
        }
    }

    private void spawnZombie(float zx, float zy) {
        if (blockedAt(zx, zy)) return;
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
        for (int i = 0; i < n; i++) if (kind[i] >= POLICE && infect[i] > 0) c++;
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
        int cs = scenario.containStars;
        if (cs > 0 && st >= cs && outcome != CONTAINED) st = cs - 1;
        if (st == 3 && scenario.breaches3 >= 0 && breaches > scenario.breaches3) st = 2;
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

    /** Where squad s's members are on average (x, y), or null if none is left. */
    public float[] squadCenter(int s, float[] out) {
        float mx = 0, my = 0;
        int m = 0;
        for (int i = 0; i < n; i++)
            if (squadOf[i] == s && kind[i] >= POLICE) {
                mx += x[i];
                my += y[i];
                m++;
            }
        if (m == 0) return null;
        out[0] = mx / m;
        out[1] = my / m;
        return out;
    }

    /** Field jobs waiting or under way (for tests). */
    public int jobsPending() {
        return jobQN;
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
            h = mix(h, ammo[i]);
        }
        h = mix(h, evacuated);
        h = mix(h, breaches);
        h = mix(h, killed);
        h = mix(h, sheltered());
        h = mix(h, budget);
        h = mix(h, detained);
        h = mix(h, bused);
        h = mix(h, ammoMax[POLICE] * 31L + reinforceTicks[Plan.ARMY] * 7L + roadblockHp * 3L + fenceHp + screenRate * 101L);
        for (int r = 0; r < roadblocks; r++) h = mix(h, rbHp[r]);
        for (int f = 0; f < fences; f++) h = mix(h, fHp[f]);
        for (int v = 0; v < MAX_VEH; v++) h = mix(h, vType[v] == 0 ? 0 : Float.floatToIntBits(vX[v]) * 31 + vState[v]);
        for (int k = 0; k < jobQN; k++) h = mix(h, jobQ[k] * 1000003L + jDone[jobQ[k]]);
        h = mix(h, exitF[W * H / 2]);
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

    static final int STATE_VERSION = 3;

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(STATE_VERSION);
        o.writeInt(cap);
        o.writeInt(n);
        o.writeInt(tick);
        o.writeLong(rng.state);
        o.writeInt(budget);
        o.writeBoolean(alarm);
        int[] counts = {population, evacuated, breaches, killed, unitsLost, everInfected, shelteredLost, peakZombies, civs,
                zombies, units, infectedHumans, outcome, freeTop, detained, bused, evNext, evWarnNext, mopUp ? 1 : 0};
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
            o.writeInt(ammo[i]);
        }
        for (int k = 0; k < freeTop; k++) o.writeInt(free[k]);
        o.writeInt(squads);
        for (int s = 0; s < squads; s++) {
            o.writeByte(squadKind[s]);
            o.writeInt(squadRole[s]);
            o.writeInt(squadRef[s]);
            o.writeFloat(squadX[s]);
            o.writeFloat(squadY[s]);
            o.writeInt(squadAlive[s]);
            o.writeInt(squadSize[s]);
            o.writeInt(squadAmmo[s]);
            o.writeInt(squadAmmoMax[s]);
            o.writeBoolean(squadMoving[s]);
            o.writeBoolean(squadReady[s]);
            o.writeBoolean(squadLow[s]);
            o.writeInt(squadNoise[s]);
            o.writeInt(squadSnapN[s]);
            for (int k = 0; k < squadSnapN[s]; k++) o.writeInt(squadSnap[s * 8 + k]);
        }
        o.writeInt(roadblocks);
        for (int r = 0; r < roadblocks; r++) {
            o.writeFloat(rbX[r]);
            o.writeFloat(rbY[r]);
            o.writeInt(rbHp[r]);
        }
        o.writeInt(fences);
        for (int f = 0; f < fences; f++) {
            o.writeFloat(fX0[f]);
            o.writeFloat(fY0[f]);
            o.writeFloat(fX1[f]);
            o.writeFloat(fY1[f]);
            o.writeInt(fHp[f]);
        }
        o.writeInt(spans);
        for (int s = 0; s < spans; s++) {
            o.writeFloat(spX[s]);
            o.writeFloat(spY[s]);
            o.writeFloat(spR[s]);
            o.writeBoolean(spUp[s]);
            o.writeInt(spUntil[s]);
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
            o.writeInt(zoneGuard[z]);
            o.writeInt(zoneBus[z]);
            o.writeInt(zoneBused[z]);
            o.writeInt(zoneStock[z]);
        }
        o.writeInt(checkpoints);
        for (int cp = 0; cp < checkpoints; cp++) {
            o.writeInt(cpExit[cp]);
            o.writeInt(cpSquad[cp]);
            o.writeFloat(cpX[cp]);
            o.writeFloat(cpY[cp]);
            o.writeInt(cpScreened[cp]);
            o.writeInt(cpStopped[cp]);
            o.writeInt(cpHead[cp]);
            o.writeInt(cpTail[cp]);
            o.writeInt(cpTimer[cp]);
            for (int k = cpHead[cp]; k < cpTail[cp]; k++) o.writeInt(cpQ[cp * QCAP + k % QCAP]);
        }
        o.writeInt(exitCp.length);
        for (int e = 0; e < exitCp.length; e++) {
            o.writeInt(exitCp[e]);
            o.writeBoolean(exitClosed[e]);
        }
        o.writeInt(depots);
        for (int d = 0; d < depots; d++) {
            o.writeFloat(depX[d]);
            o.writeFloat(depY[d]);
            o.writeInt(depStock[d]);
        }
        for (int v = 0; v < MAX_VEH; v++) {
            o.writeInt(vType[v]);
            if (vType[v] == 0) continue;
            o.writeInt(vState[v]);
            o.writeInt(vTarget[v]);
            o.writeInt(vLoad[v]);
            o.writeInt(vCarr[v]);
            o.writeInt(vTimer[v]);
            o.writeInt(vRounds[v]);
            o.writeInt(vLen[v]);
            o.writeInt(vIdx[v]);
            o.writeInt(vStuck[v]);
            o.writeFloat(vOff[v]);
            o.writeFloat(vX[v]);
            o.writeFloat(vY[v]);
            for (int k = 0; k < vLen[v]; k++) o.writeInt(vPath[v * PATH_MAX + k]);
            for (int k = 0; k < vCarr[v]; k++) o.writeInt(vCarrTick[v * BUS_SEATS + k]);
        }
        o.writeInt(rfN);
        for (int k = 0; k < rfN; k++) {
            o.writeInt(rfKind[k]);
            o.writeInt(rfTick[k]);
            o.writeFloat(rfX[k]);
            o.writeFloat(rfY[k]);
        }
        o.writeInt(nodes);
        for (int c = 0; c < nodes; c++) o.writeShort(hunt[c]);
        // the field jobs under way, and the fields in use while they run (made from things as they were)
        o.writeInt(jobQN);
        for (int k = 0; k < jobQN; k++) {
            o.writeInt(jobQ[k]);
            o.writeInt(jDone[jobQ[k]]);
        }
        if (jQueued[J_EXIT]) for (int c = 0; c < W * H; c++) o.writeShort(exitF[c]);
        for (int z = 0; z < zones; z++) if (jQueued[J_WIN + z]) for (short v : winF[z]) o.writeShort(v);
        o.writeInt(logN);
        for (int k = 0; k < logN; k++) o.writeInt(log[k]);
        o.writeInt(pendingN);
        for (int k = 0; k < pendingN; k++) o.writeInt(pending[k]);
    }

    private static void check(boolean ok) throws IOException {
        if (!ok) throw new IOException("save is damaged");
    }

    public static Sim read(Town town, Scenario sc, DataInputStream in) throws IOException {
        int version = in.readInt();
        if (version < 2 || version > STATE_VERSION) throw new IOException("This save is from a different version of the game.");
        int cap = in.readInt();
        check(cap >= 0 && cap <= 1 << 20);
        Sim s = new Sim(town, sc, cap);
        s.n = in.readInt();
        check(s.n >= 0 && s.n <= cap);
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
        s.detained = in.readInt();
        s.bused = in.readInt();
        s.evNext = in.readInt();
        s.evWarnNext = in.readInt();
        s.mopUp = in.readInt() != 0;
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
            s.ammo[i] = in.readInt();
        }
        check(s.freeTop >= 0 && s.freeTop <= cap);
        for (int k = 0; k < s.freeTop; k++) s.free[k] = in.readInt();
        s.squads = in.readInt();
        check(s.squads >= 0 && s.squads <= MAX_SQUADS);
        for (int q = 0; q < s.squads; q++) {
            s.squadKind[q] = in.readByte();
            s.squadRole[q] = in.readInt();
            s.squadRef[q] = in.readInt();
            s.squadX[q] = in.readFloat();
            s.squadY[q] = in.readFloat();
            s.squadAlive[q] = in.readInt();
            s.squadSize[q] = in.readInt();
            s.squadAmmo[q] = in.readInt();
            s.squadAmmoMax[q] = in.readInt();
            s.squadMoving[q] = in.readBoolean();
            s.squadReady[q] = in.readBoolean();
            s.squadLow[q] = in.readBoolean();
            s.squadNoise[q] = in.readInt();
            s.squadSnapN[q] = in.readInt();
            check(s.squadSnapN[q] >= 0 && s.squadSnapN[q] <= 8);
            for (int k = 0; k < s.squadSnapN[q]; k++) s.squadSnap[q * 8 + k] = in.readInt();
        }
        s.roadblocks = in.readInt();
        check(s.roadblocks >= 0 && s.roadblocks <= MAX_ROADBLOCKS);
        for (int r = 0; r < s.roadblocks; r++) {
            s.rbX[r] = in.readFloat();
            s.rbY[r] = in.readFloat();
            s.rbHp[r] = in.readInt();
            if (s.rbHp[r] > 0) s.markBarrier(r, (byte) (r + 1));
        }
        s.fences = in.readInt();
        check(s.fences >= 0 && s.fences <= MAX_FENCES);
        for (int f = 0; f < s.fences; f++) {
            s.fX0[f] = in.readFloat();
            s.fY0[f] = in.readFloat();
            s.fX1[f] = in.readFloat();
            s.fY1[f] = in.readFloat();
            s.fHp[f] = in.readInt();
            if (s.fHp[f] > 0) s.markFence(f, true);
        }
        s.spans = in.readInt();
        check(s.spans >= 0 && s.spans <= MAX_SPANS);
        for (int q = 0; q < s.spans; q++) {
            s.spX[q] = in.readFloat();
            s.spY[q] = in.readFloat();
            s.spR[q] = in.readFloat();
            boolean up = in.readBoolean();
            s.spUntil[q] = in.readInt();
            if (up) s.markSpan(q, true);
        }
        int zn = in.readInt();
        check(zn >= 0 && zn <= MAX_ZONES);
        for (int z = 0; z < zn; z++) {
            float zx = in.readFloat(), zy = in.readFloat();
            s.addZone(zx, zy);
            s.zoneCount[z] = in.readInt();
            s.zoneStatus[z] = in.readInt();
            s.zoneClear[z] = in.readInt();
            s.zoneCarriers[z] = in.readInt();
            check(s.zoneCarriers[z] >= 0 && s.zoneCarriers[z] <= ZONE_CAPACITY);
            for (int k = 0; k < s.zoneCarriers[z]; k++) s.zoneCarrierTick[z][k] = in.readInt();
            s.zoneDefended[z] = in.readBoolean();
            s.zoneZombies[z] = in.readInt();
            s.zoneGuard[z] = in.readInt();
            s.zoneBus[z] = in.readInt();
            s.zoneBused[z] = in.readInt();
            s.zoneStock[z] = in.readInt();
        }
        s.checkpoints = in.readInt();
        check(s.checkpoints >= 0 && s.checkpoints <= MAX_CHECKPOINTS);
        for (int cp = 0; cp < s.checkpoints; cp++) {
            s.cpExit[cp] = in.readInt();
            s.cpSquad[cp] = in.readInt();
            s.cpX[cp] = in.readFloat();
            s.cpY[cp] = in.readFloat();
            s.cpScreened[cp] = in.readInt();
            s.cpStopped[cp] = in.readInt();
            s.cpHead[cp] = in.readInt();
            s.cpTail[cp] = in.readInt();
            s.cpTimer[cp] = in.readInt() * (version < 3 ? 100 : 1); // (2.1 counted whole steps)
            check(s.cpTail[cp] - s.cpHead[cp] >= 0 && s.cpTail[cp] - s.cpHead[cp] <= QCAP);
            for (int k = s.cpHead[cp]; k < s.cpTail[cp]; k++) s.cpQ[cp * QCAP + k % QCAP] = in.readInt();
        }
        check(in.readInt() == s.exitCp.length);
        for (int e = 0; e < s.exitCp.length; e++) {
            s.exitCp[e] = in.readInt();
            s.exitClosed[e] = in.readBoolean();
        }
        s.depots = in.readInt();
        check(s.depots >= 0 && s.depots <= MAX_DEPOTS);
        for (int d = 0; d < s.depots; d++) {
            s.depX[d] = in.readFloat();
            s.depY[d] = in.readFloat();
            s.depStock[d] = in.readInt();
        }
        for (int v = 0; v < MAX_VEH; v++) {
            s.vType[v] = in.readInt();
            if (s.vType[v] == 0) continue;
            s.vState[v] = in.readInt();
            s.vTarget[v] = in.readInt();
            s.vLoad[v] = in.readInt();
            s.vCarr[v] = in.readInt();
            s.vTimer[v] = in.readInt();
            s.vRounds[v] = in.readInt();
            s.vLen[v] = in.readInt();
            s.vIdx[v] = in.readInt();
            s.vStuck[v] = in.readInt();
            s.vOff[v] = in.readFloat();
            s.vX[v] = s.vPX[v] = in.readFloat();
            s.vY[v] = s.vPY[v] = in.readFloat();
            check(s.vLen[v] >= 0 && s.vLen[v] <= PATH_MAX && s.vCarr[v] >= 0 && s.vCarr[v] <= BUS_SEATS);
            for (int k = 0; k < s.vLen[v]; k++) s.vPath[v * PATH_MAX + k] = in.readInt();
            for (int k = 0; k < s.vCarr[v]; k++) s.vCarrTick[v * BUS_SEATS + k] = in.readInt();
        }
        s.rfN = in.readInt();
        check(s.rfN >= 0 && s.rfN <= MAX_REINFORCEMENTS);
        for (int k = 0; k < s.rfN; k++) {
            s.rfKind[k] = in.readInt();
            s.rfTick[k] = in.readInt();
            s.rfX[k] = in.readFloat();
            s.rfY[k] = in.readFloat();
        }
        s.regionsAll();
        s.clearChanges();
        check(in.readInt() == s.nodes);
        for (int c = 0; c < s.nodes; c++) s.hunt[c] = in.readShort();
        int jn = in.readInt();
        check(jn >= 0 && jn <= JOBS);
        for (int k = 0; k < jn; k++) {
            int j = in.readInt();
            check(j >= 0 && j < JOBS && !s.jQueued[j]);
            s.jobQ[k] = j;
            s.jQueued[j] = true;
            s.jDone[j] = in.readInt();
        }
        s.jobQN = jn;
        // the fields: those with a job under way as they were saved, the rest worked out again
        if (s.jQueued[J_EXIT]) for (int c = 0; c < s.W * s.H; c++) s.exitF[c] = in.readShort();
        else s.computeNow(J_EXIT);
        for (int z = 0; z < s.zones; z++) {
            if (s.jQueued[J_WIN + z]) for (int c = 0; c < s.winF[z].length; c++) s.winF[z][c] = in.readShort();
            else s.computeNow(J_WIN + z);
        }
        for (int z = 0; z < s.zones; z++) s.patchZone(z);
        for (int q = 0; q < s.squads; q++)
            if (s.squadMoving[q] && s.squadAlive[q] > 0) {
                s.ensureField(q);
                if (s.squadReady[q] && !s.jQueued[J_SQUAD + q]) s.computeNow(J_SQUAD + q);
            }
        // the jobs under way: worked out now; they still take effect at the step they would have
        for (int k = 0; k < jn; k++) {
            int j = s.jobQ[k], done = s.jDone[j];
            if (j >= J_SQUAD) s.ensureField(j - J_SQUAD);
            s.jDone[j] = 0;
            s.jobInit(j);
            s.jobRun(j, Integer.MAX_VALUE);
            s.jTotal[j] = s.jDone[j];
            s.jDone[j] = done;
            s.jComputed[j] = true;
        }
        s.logN = in.readInt();
        check(s.logN >= 0 && s.logN <= 1 << 24);
        s.log = new int[Math.max(224, s.logN + 224)];
        for (int k = 0; k < s.logN; k++) s.log[k] = in.readInt();
        int pn = in.readInt();
        check(pn >= 0 && pn <= 1 << 16);
        s.pending = new int[Math.max(96, pn + 96)];
        for (int k = 0; k < pn; k++) s.pending[k] = in.readInt();
        s.pendingN = pn;
        return s;
    }
}
