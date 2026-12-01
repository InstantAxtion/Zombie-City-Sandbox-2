package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * The battle: people, zombies, officers, the units on buildings, havens' barricades, hazards, abilities and the
 * aircraft they bring, on the town's 4 m grid, in fixed steps of 0.1 s. See docs/V3_DESIGN.md for every rule.
 *
 * <p>Deterministic: one seeded generator, agents in index order, float math with + - * / and sqrt only (trig through
 * StrictMath, at commands only), distance fields built by jobs of a fixed size. Player actions are commands applied
 * at the start of the step they're stamped with and logged. Nothing is allocated in a step (arrays are sized at the
 * start; dead agents' slots are reused).
 */
public final class Sim {
    public static final float DT = Rules.DT;
    public static final int TICKS_PER_SECOND = Rules.STEPS_PER_SECOND;

    // ---- outcome
    public static final int RUNNING = 0, WON = 1, LOST = 2;
    public static final int END_NONE = 0, END_CLEARED = 1, END_STRAGGLERS = 2, END_LANDLOCKED = 3, END_TOO_FEW = 4,
            END_SAVED_TOO_FEW = 5, END_TIME = 6, END_HAVENS_FELL = 7;
    public int outcome = RUNNING, endReason;

    // ---- pass bits: who may enter a cell
    public static final int P_HUM = 1, P_ZOM = 2, P_DIV = 4;

    // ---- agent kinds and states
    public static final byte K_FREE = 0, K_CIV = 1, K_ZOMBIE = 2, K_TURNING = 3, K_OFFICER = 4, K_DEAD = 5, K_GONE = 6;
    public static final byte S_CALM = 0, S_WARY = 1, S_PANIC = 2, S_SHELTER = 3, S_GUIDED = 4;
    public static final byte R_TROOPER = 0, R_POLICE = 1, R_MILITIA = 2;
    public static final byte F_MEDIC = 1, F_WAS_OFFICER = 2, F_ATTACK = 4, F_WINDED = 8;
    /**
     * Guides (what a calm person follows): lanes from 1, rally points from 2^20, loudspeakers from 2 x 2^20, gates
     * 3 x 2^20 (room for any number of each: 3.0.1 and before had them 100 apart, with at most 8 lanes and 6 rally
     * points).
     */
    public static final int G_LANE = 1, G_RALLY = 1 << 20, G_SPEAKER = 2 << 20, G_GATE = 3 << 20;

    final Town town;
    public final Scenario sc;
    public final Plan plan;
    public final Layout lay;
    public final int W, H, PW, PH;
    /** Cell kinds as they are now (a fallen bridge is water). */
    public final byte[] g;
    public final byte[] pass;
    public int tick;
    public final Rng rng;
    public final int startPop;
    public int money, sp;
    public float hp = 1;

    // ---- agents
    public final int cap;
    public int n;
    public final float[] x, y, ox, oy, dmg, ax, ay;
    public final byte[] kind, st, fl;
    /** The haven a sheltered person is in (its index + 1), or 0: a short, as havens are as many as money buys. */
    public final short[] hv;
    public final int[] tm, cd, gd, grp, tg;
    private final int[] free;
    private int freeN;

    // ---- counts (after each step)
    public int civs, militia, zombies, turning, officers, sheltered, evacuated, dead, killedByUs, kills, landlocked;
    public final int[] mutants = new int[4];

    // ---- spatial hash (16 m buckets) and a coarse grid (64 m) of counts
    static final int BUCKET = 16, COARSE = 64;
    final int BW, BH, CW, CH;
    final int[] zHead, zNext, hHead, hNext, zCount, coarseZ, coarseH;
    final int[] noiseTick;
    final float[] noiseX, noiseY;

    // ---- havens and barricades
    public final boolean[] breached;
    public final float[] wallHp, wallMax;
    /** How many zombies have hit each barricade plot this step (and the step it counts for): only so many reach one. */
    private final int[] wallHitTick, wallHitN;
    public final int[] breachTick;
    public int breaches;
    public final float[] breachX = new float[8], breachY = new float[8];
    public int breachMarks;

    // ---- bridges
    public final float[] bridgeHp, bridgeMax;
    public final boolean[] bridgeDown;

    // ---- units on buildings
    public final int U;
    public final int[] uKind, uB, uLevel, uMag, uMagMax, uReloads, uReloadT, uDelay, uKills, uTarget, uMode;
    public final float[] uX, uY, uRange, uMinR, uCool, uAimX, uAimY, uRate;
    public final boolean[] uGone, uSupplied;
    public final int[] kindCount = new int[Rules.UNIT_KINDS];

    // ---- hazards
    public final int HZ;
    public final int[] hzKind, hzCell, hzState, hzT, hzHits, hzKills;
    public final float[] hzX, hzY;
    final int[] trapAt;

    // ---- building state
    public final boolean[] bDown;
    final boolean[] fuelGone;
    /** Precincts: building, group, spawn timer, officers from it alive. */
    public final int[] pcB, pcGroup, pcT, pcAlive;
    public final int PC;
    /** Loudspeakers that work (buildings) and their fields. */
    final int[] spB;
    final int SPK;
    final boolean[] spWorks;

    // ---- officer groups: stance (0 guard, 1 pursue), kind (0 precinct, 1 drop, 2 sortie, 3 muster, 4 armory)
    /**
     * Room for every group the battle can make: one a precinct, one an ability charge (drops, musters, sorties), one
     * an armory; sized at Ready (96 at least, as 3.0.1 had).
     */
    public final int GROUPS;
    public final int[] gStance, gKind, gKills, gAlive;
    public final float[] gX, gY;
    public int groupN;

    // ---- abilities
    public final int[] charges = new int[Rules.ABILITIES], abUsed = new int[Rules.ABILITIES], abKills = new int[Rules.ABILITIES];
    public int musterReady;
    /** Scheduled arrivals: ability, when, where, an argument, and what's left (drops land a few at a time). */
    /** Room for every charge the loadout can buy at once (10 abilities at level 5, Pinpoint 4 a level: 65). */
    public static final int EVTS = 96;
    public final int[] evA = new int[EVTS], evAt = new int[EVTS], evArg = new int[EVTS], evLeft = new int[EVTS];
    public final float[] evX0 = new float[EVTS], evY0 = new float[EVTS], evX1 = new float[EVTS], evY1 = new float[EVTS];
    public int evN;

    // ---- shells in flight and fires
    public static final int SHELLS = 512, FIRES = 64;
    public final float[] shX = new float[SHELLS], shY = new float[SHELLS], shR = new float[SHELLS], shDmg = new float[SHELLS],
            shFromX = new float[SHELLS], shFromY = new float[SHELLS];
    public final int[] shT = new int[SHELLS], shT0 = new int[SHELLS], shFlags = new int[SHELLS], shSrc = new int[SHELLS];
    public int shN;
    public final float[] fiX = new float[FIRES], fiY = new float[FIRES], fiR = new float[FIRES], fiDps = new float[FIRES];
    public final int[] fiT = new int[FIRES], fiFlags = new int[FIRES], fiSrc = new int[FIRES];
    public int fiN;
    /** Blast flags: hits people, hits barricades, hits bridges and fuel, is fire (ignores plating). */
    public static final int HIT_PEOPLE = 1, HIT_WALLS = 2, HIT_STRUCT = 4, FIRE = 8;
    /** Kill sources: units 0..U-1; abilities, hazards, groups and fuel after them. */
    final int SRC_AB, SRC_HZ, SRC_GROUP, SRC_FUEL;

    // ---- aircraft
    public static final int MAX_VEH = 16, V_NONE = 0, V_GUNCOPTER = 1, V_LIFT = 2, V_GUNSHIP = 3;
    public final int[] vType = new int[MAX_VEH], vState = new int[MAX_VEH], vT = new int[MAX_VEH], vAmmo = new int[MAX_VEH],
            vLoad = new int[MAX_VEH], vKills = new int[MAX_VEH], vCarried = new int[MAX_VEH];
    public final float[] vX = new float[MAX_VEH], vY = new float[MAX_VEH], vOx = new float[MAX_VEH], vOy = new float[MAX_VEH],
            vTx = new float[MAX_VEH], vTy = new float[MAX_VEH], vCx = new float[MAX_VEH], vCy = new float[MAX_VEH];

    // ---- outbreak, swarm knots, edge waves
    public static final int MAX_OUTBREAK = 12;
    public final float[] obX = new float[MAX_OUTBREAK], obY = new float[MAX_OUTBREAK];
    public int obN;
    public float knotX, knotY;
    public int knotT = -1, knotTimer, knots;
    int waveTimer;

    // ---- winning timers
    public int quietFor, countdown = -1, landTimer;
    /** Within this many cells of prey or a barricade, a zombie is in contact. */
    static final int CONTACT_CELLS = 37;
    /** A zombie had someone in sight this step (contact keeps the battle going). */
    private boolean contact;

    // ---- fields
    final Field scent, diver, gate, hunt;
    /**
     * What it costs the zombies' fields to cross each cell of a standing barrier (levels, 0 elsewhere): zombies whose
     * way to people or a haven runs through a barrier go round it if that is shorter, else break through it, the
     * stronger barriers counting as farther [O, 3.1: barriers read as unreachable, so zombies never touched them and
     * a ring of barriers made a haven untouchable].
     */
    final byte[] wallCost;
    /** Guides' fields, each kept only round where it is followed (so any number of lanes and rally points fit). */
    final Field.Crop[] laneF, rallyF, speakF;
    final int[] seedCell, seedLvl, frontier, frontier2;
    int seedN;
    /** The field jobs waiting, in order (the first is running). */
    final Field[] jobs = new Field[8];
    int jobN;
    static final int JOB_BUDGET = 60000;

    // ---- effects for drawing and sound (rings; drawing reads them, never writes)
    public static final int FX = 1024;
    public final float[] fxX0 = new float[FX], fxY0 = new float[FX], fxX1 = new float[FX], fxY1 = new float[FX];
    public final int[] fxKind = new int[FX], fxTick = new int[FX];
    public int fxN;
    public static final int FX_SHOT = 0, FX_SNIPE = 1, FX_AUTO = 2, FX_BLAST = 3, FX_BITE = 4, FX_DEATH = 5, FX_LAUNCH = 6,
            FX_SPLASH = 7, FX_CHOPPER = 8;
    // ---- news for the screen (cleared by it)
    public static final int E_BREACH = 1, E_BRIDGE_DOWN = 2, E_KNOT = 3, E_MUTATED = 4, E_STRAGGLERS = 5, E_LANDED = 6,
            E_DRY = 7, E_FUEL = 8, E_ARMORY = 9, E_WALL_HIT = 10, E_STRIKE = 11, E_OUTBREAK = 12, E_WAVE = 13,
            E_DEMOLISHED = 14, E_COUNTDOWN_OFF = 15;
    public final int[] events = new int[128];
    public int eventsN;

    // ---- commands
    public static final int C_ABILITY = 1, C_STANCE = 2, C_AIM = 3, C_MODE = 4, C_DETONATE = 5;
    public int[] logTick = new int[256], logType = new int[256], logA = new int[256], logB = new int[256];
    public float[] logX0 = new float[256], logY0 = new float[256], logX1 = new float[256], logY1 = new float[256];
    public int logN, applied;

    // ------------------------------------------------------------------ setting up

    public Sim(Town town, Scenario sc, Plan plan, int[] pop) {
        this(town, sc, plan, pop, STATE_VERSION);
    }

    /**
     * A battle at Ready. {@code version}: the save format it is set up for: for a 3.0.1 save (version 1), 3.0.1's
     * limits on working precincts (16) and loudspeakers (8) and its 96 officer groups, so it reads back as it was.
     */
    private Sim(Town town, Scenario sc, Plan plan, int[] pop, int version) {
        this.town = town;
        this.sc = sc;
        this.plan = plan;
        this.lay = new Layout(town, plan, pop);
        W = town.W;
        H = town.H;
        PW = lay.PW;
        PH = lay.PH;
        rng = new Rng(sc.battleSeed());
        g = town.cell.clone();
        pass = new byte[W * H];
        startPop = lay.population;
        money = sc.money(startPop);
        sp = sc.skillPoints(startPop);
        // walls
        breached = new boolean[lay.hN];
        breachTick = new int[lay.hN];
        wallHp = new float[lay.wN];
        wallMax = new float[lay.wN];
        wallHitTick = new int[lay.wN];
        wallHitN = new int[lay.wN];
        for (int w = 0; w < lay.wN; w++) wallHp[w] = wallMax[w] = Rules.wallMaxHp(lay.wLevel[w]);
        // bridges
        int nb = town.bridges + 1;
        bridgeHp = new float[nb];
        bridgeMax = new float[nb];
        bridgeDown = new boolean[nb];
        float bmul = plan.edge == Rules.EDGE_BRIDGES ? Rules.BRITTLE : 1;
        for (int b = 1; b < nb; b++) {
            bridgeMax[b] = Rules.BRIDGE_HP;
            bridgeHp[b] = Rules.BRIDGE_HP * bmul;
        }
        for (int c = 0; c < W * H; c++) passAt(c);
        // precincts and loudspeakers: as many as work (no limit since 3.0.2)
        int pc = 0, spk = 0, armories = 0;
        for (int b = 0; b < town.bN; b++) {
            if (town.bClass[b] == Rules.CL_ARMORY) armories++;
            if (!lay.classWorks(b)) continue;
            int c = lay.effClass(b);
            if (c == Rules.CL_PRECINCT) pc++;
            if (c == Rules.CL_SPEAKER) spk++;
        }
        boolean legacy = version < 2;
        PC = legacy ? Math.min(pc, 16) : pc;
        SPK = legacy ? Math.min(spk, 8) : spk;
        int chargeN = 0;
        for (int a = 0; a < Rules.ABILITIES; a++) chargeN += plan.abilities[a] * Rules.AB_PER_LEVEL[a];
        GROUPS = legacy ? 96 : Math.max(96, PC + chargeN + armories + 8);
        gStance = new int[GROUPS];
        gKind = new int[GROUPS];
        gKills = new int[GROUPS];
        gAlive = new int[GROUPS];
        gX = new float[GROUPS];
        gY = new float[GROUPS];
        // agents: the people, the outbreak, room for officers (every precinct's full strength) and troopers, waves
        int obMax = MAX_OUTBREAK * 3;
        int waves = sc.edgeWaves ? 3000 : 0;
        cap = startPop + obMax + 3000 + waves + (legacy ? 0 : PC * Rules.PRECINCT_CAP);
        x = new float[cap];
        y = new float[cap];
        ox = new float[cap];
        oy = new float[cap];
        dmg = new float[cap];
        ax = new float[cap];
        ay = new float[cap];
        kind = new byte[cap];
        st = new byte[cap];
        hv = new short[cap];
        fl = new byte[cap];
        tm = new int[cap];
        cd = new int[cap];
        gd = new int[cap];
        grp = new int[cap];
        tg = new int[cap];
        free = new int[cap];
        // hashes
        BW = (W * Town.CELL + BUCKET - 1) / BUCKET;
        BH = (H * Town.CELL + BUCKET - 1) / BUCKET;
        CW = (W * Town.CELL + COARSE - 1) / COARSE;
        CH = (H * Town.CELL + COARSE - 1) / COARSE;
        zHead = new int[BW * BH];
        hHead = new int[BW * BH];
        zCount = new int[BW * BH];
        zNext = new int[cap];
        hNext = new int[cap];
        coarseZ = new int[CW * CH];
        coarseH = new int[CW * CH];
        noiseTick = new int[CW * CH];
        noiseX = new float[CW * CH];
        noiseY = new float[CW * CH];
        java.util.Arrays.fill(noiseTick, -1000);
        // units
        U = plan.uBld.n;
        uKind = new int[U];
        uB = new int[U];
        uLevel = new int[U];
        uMag = new int[U];
        uMagMax = new int[U];
        uReloads = new int[U];
        uReloadT = new int[U];
        uDelay = new int[U];
        uKills = new int[U];
        uTarget = new int[U];
        uMode = new int[U];
        uX = new float[U];
        uY = new float[U];
        uRange = new float[U];
        uMinR = new float[U];
        uCool = new float[U];
        uAimX = new float[U];
        uAimY = new float[U];
        uRate = new float[U];
        uGone = new boolean[U];
        uSupplied = new boolean[U];
        // hazards
        HZ = plan.hKind.n;
        hzKind = new int[HZ];
        hzCell = new int[HZ];
        hzState = new int[HZ];
        hzT = new int[HZ];
        hzHits = new int[HZ];
        hzKills = new int[HZ];
        hzX = new float[HZ];
        hzY = new float[HZ];
        trapAt = new int[W * H];
        bDown = new boolean[town.bN];
        fuelGone = new boolean[town.bN];
        SRC_AB = U;
        SRC_HZ = U + Rules.ABILITIES;
        SRC_GROUP = SRC_HZ + HZ;
        SRC_FUEL = SRC_GROUP + GROUPS;
        pcB = new int[PC];
        pcGroup = new int[PC];
        pcT = new int[PC];
        pcAlive = new int[PC];
        spB = new int[SPK];
        spWorks = new boolean[SPK];
        pc = spk = 0;
        for (int b = 0; b < town.bN; b++) {
            if (!lay.classWorks(b)) continue;
            int c = lay.effClass(b);
            if (c == Rules.CL_PRECINCT && pc < PC) pcB[pc++] = b;
            if (c == Rules.CL_SPEAKER && spk < SPK) spB[spk++] = b;
        }
        // fields
        seedCell = new int[W * H];
        seedLvl = new int[W * H];
        frontier = new int[W * H];
        frontier2 = new int[W * H];
        scent = new Field(W, H, P_ZOM);
        diver = new Field(W, H, P_DIV);
        gate = new Field(W, H, P_HUM);
        hunt = new Field(W, H, P_HUM);
        wallCost = new byte[W * H];
        int barrierCells = 0;
        for (int w = 0; w < lay.wN; w++) if (lay.wHaven[w] < 0) barrierCells += 4;
        scent.costs(wallCost, barrierCells);
        diver.costs(wallCost, barrierCells);
        laneF = new Field.Crop[plan.lanes.size()];
        rallyF = new Field.Crop[plan.rallies.size()];
        speakF = new Field.Crop[SPK];
        setup(pop);
    }

    private void setup(int[] pop) {
        // units
        for (int u = 0; u < U; u++) {
            int b = plan.uBld.a[u], k = plan.uKind.a[u], lv = plan.uLevel.a[u];
            uKind[u] = k;
            uB[u] = b;
            uLevel[u] = lv;
            uX[u] = town.bCx[b];
            uY[u] = town.bCy[b];
            uMagMax[u] = Rules.magazine(k, lv);
            uMag[u] = uMagMax[u];
            uMinR[u] = Rules.minRange(k);
            uCool[u] = 1;
            uMode[u] = plan.uMode.a[u];
            uTarget[u] = -1;
            double a = Math.toRadians(plan.uAim.a[u]);
            uAimX[u] = (float) StrictMath.cos(a);
            uAimY[u] = (float) StrictMath.sin(a);
            uSupplied[u] = supplied(b);
            uReloads[u] = uSupplied[u] ? -1 : Rules.OUTSIDE_RELOADS;
            uDelay[u] = uSupplied[u] ? 0 : Rules.secs(Rules.OUTSIDE_FIRST_SHOT);
            if (k == Rules.AUTOGUN) uDelay[u] = Math.max(uDelay[u], Rules.secs(Rules.AUTOGUN_SPINUP));
            kindCount[k]++;
        }
        unitBuffs();
        // hazards
        for (int h = 0; h < HZ; h++) {
            hzKind[h] = plan.hKind.a[h];
            int c = plan.hCell.a[h];
            hzCell[h] = c;
            hzX[h] = (c % W + 0.5f) * Town.CELL;
            hzY[h] = (c / W + 0.5f) * Town.CELL;
            if (hzKind[h] == Rules.CALTROPS) trapAt[c] = h + 1;
        }
        // abilities
        for (int a = 0; a < Rules.ABILITIES; a++) charges[a] = plan.abilities[a] * Rules.AB_PER_LEVEL[a];
        musterReady = Rules.secs(Rules.LOCK_SECONDS);
        // people
        n = 0;
        for (int b = 0; b < town.bN; b++) {
            int people = pop[b];
            if (people <= 0) continue;
            int h = lay.bSupply[b];
            for (int k = 0; k < people; k++) {
                int c = h >= 0 ? cellInside(b, h) : -1;
                boolean inside = c >= 0;
                if (!inside) c = openNear(town.bDoor[b]);
                if (c < 0) c = town.bDoor[b];
                int i = n++;
                kind[i] = K_CIV;
                place(i, c);
                grp[i] = b;
                tg[i] = -1;
                if (inside) {
                    st[i] = S_SHELTER;
                    hv[i] = (short) (h + 1);
                }
            }
        }
        // precinct groups
        for (int p = 0; p < PC; p++) {
            pcGroup[p] = newGroup(0, town.bCx[pcB[p]], town.bCy[pcB[p]]);
        }
        // static fields: lanes, rally points, loudspeakers (with the walls as built)
        char[] scratch = Field.scratch(W, H);
        for (int k = 0; k < laneF.length; k++) {
            float[] l = plan.lanes.get(k);
            seedCircle(l[2], l[3], 10);
            int reach = (int) ((Layout.len(l) + l[4]) * 2 / Town.CELL) + 60;
            laneF[k] = Field.crop(W, H, P_HUM, pass, seedCell, seedLvl, seedN, frontier, frontier2, scratch, reach);
        }
        for (int k = 0; k < rallyF.length; k++) {
            float[] r = plan.rallies.get(k);
            seedCircle(r[0], r[1], Math.max(8, r[2] / 3));
            int reach = (int) (r[2] * 2 / Town.CELL) + 60;
            rallyF[k] = Field.crop(W, H, P_HUM, pass, seedCell, seedLvl, seedN, frontier, frontier2, scratch, reach);
        }
        for (int k = 0; k < SPK; k++) {
            int b = spB[k];
            spWorks[k] = true;
            for (int j = 0; j < k; j++) {
                float dx = town.bCx[b] - town.bCx[spB[j]], dy = town.bCy[b] - town.bCy[spB[j]];
                if (spWorks[j] && dx * dx + dy * dy < 4 * Rules.SPEAKER_RADIUS * Rules.SPEAKER_RADIUS) spWorks[k] = false;
            }
            seedN = 0;
            if (town.bDoor[b] >= 0) {
                seedCell[0] = town.bDoor[b];
                seedLvl[0] = 0;
                seedN = 1;
            }
            int reach = (int) (Rules.SPEAKER_RADIUS * 2 / Town.CELL) + 60;
            speakF[k] = Field.crop(W, H, P_HUM, pass, seedCell, seedLvl, seedN, frontier, frontier2, scratch, reach);
        }
        // the outbreak
        outbreak();
        for (int i = 0; i < n; i++) {
            ox[i] = x[i];
            oy[i] = y[i];
        }
        hp = Rules.zombieHp(0, sc.growth(), sc.cap());
        rebuildHashes();
        barrierCosts();
        // dynamic fields, at once
        seedScent();
        scent.buildNow(pass, seedCell, seedLvl, seedN, frontier, frontier2);
        // (the divers' field waits for the first divers: built now, it led them for ever after to where people were
        // at the start, until its first rebuild, as it reads lower than the dry way)
        seedGate();
        gate.buildNow(pass, seedCell, seedLvl, seedN, frontier, frontier2);
        seedHunt();
        hunt.buildNow(pass, seedCell, seedLvl, seedN, frontier, frontier2);
        waveTimer = Rules.secs(60);
        count();
    }

    private void place(int i, int c) {
        x[i] = ox[i] = (c % W + 0.2f + 0.6f * rng.nextFloat()) * Town.CELL;
        y[i] = oy[i] = (c / W + 0.2f + 0.6f * rng.nextFloat()) * Town.CELL;
    }

    /** An open cell inside haven h near building b (not on a barricade), or -1. */
    private int cellInside(int b, int h) {
        int cx = (int) (town.bCx[b] / Town.CELL), cy = (int) (town.bCy[b] / Town.CELL);
        for (int r = 0; r <= 24; r++)
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int px = cx + dx, py = cy + dy;
                    if (px < 0 || py < 0 || px >= W || py >= H) continue;
                    int c = py * W + px;
                    if ((pass[c] & P_HUM) == 0) continue;
                    int q = lay.plotOfCell(c);
                    if (lay.wallAt[q] != 0) continue;
                    if (lay.havenAt[q] - 1 == h) return c;
                }
        return -1;
    }

    /** The open cell (people may stand, not a barricade) nearest c, or -1. */
    private int openNear(int c) {
        if (c < 0) return -1;
        int cx = c % W, cy = c / W;
        for (int r = 0; r <= 12; r++)
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int px = cx + dx, py = cy + dy;
                    if (px < 0 || py < 0 || px >= W || py >= H) continue;
                    int k = py * W + px;
                    if ((pass[k] & P_HUM) != 0 && (pass[k] & P_ZOM) != 0 && lay.havenAt[lay.plotOfCell(k)] == 0) return k;
                }
        return -1;
    }

    /** The cell nearest c where a person may stand (inside a haven too, but not on a barricade), or -1. */
    private int standNear(int c) {
        if (c < 0) return -1;
        int cx = c % W, cy = c / W;
        for (int r = 0; r <= 12; r++)
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int px = cx + dx, py = cy + dy;
                    if (px < 0 || py < 0 || px >= W || py >= H) continue;
                    int k = py * W + px;
                    if ((pass[k] & P_HUM) != 0 && lay.wallAt[lay.plotOfCell(k)] == 0) return k;
                }
        return -1;
    }

    private void seedCircle(float cx, float cy, float r) {
        seedN = 0;
        int x0 = Math.max(0, (int) ((cx - r) / Town.CELL)), x1 = Math.min(W - 1, (int) ((cx + r) / Town.CELL));
        int y0 = Math.max(0, (int) ((cy - r) / Town.CELL)), y1 = Math.min(H - 1, (int) ((cy + r) / Town.CELL));
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++) {
                float dx = (xx + 0.5f) * Town.CELL - cx, dy = (yy + 0.5f) * Town.CELL - cy;
                if (dx * dx + dy * dy > r * r) continue;
                int c = yy * W + xx;
                if ((pass[c] & P_HUM) == 0) continue;
                seedCell[seedN] = c;
                seedLvl[seedN] = 0;
                seedN++;
            }
    }

    /** Where the outbreak starts: homes outside every haven, 60 m from barricades, from the seed and the attempt. */
    private void outbreak() {
        int want = Math.min(MAX_OUTBREAK, sc.outbreakPoints());
        double total = 0;
        for (int b = 0; b < town.bN; b++) if (outbreakOk(b)) total += town.bPop[b] + 1;
        if (total < 50) {
            // walled in nearly everywhere: they come in where the roads leave town, out of the guns' reach if they can
            for (int k = 0; k < want * 16 && obN < want && !town.exits.isEmpty(); k++) {
                Town.Exit e = town.exits.get(rng.nextInt(town.exits.size()));
                int c = e.cells[rng.nextInt(e.cells.length)];
                if ((pass[c] & P_ZOM) == 0 || inReach(c)) continue;
                obX[obN] = (c % W + 0.5f) * Town.CELL;
                obY[obN] = (c / W + 0.5f) * Town.CELL;
                obN++;
                spawnZombies(c, 1 + rng.nextInt(3));
            }
            if (obN > 0) return;
            // the guns reach every home: the least covered ones (within 50 m of the least cover), else anywhere
            float least = Float.MAX_VALUE;
            outbreakSlack = Float.MAX_VALUE;
            for (int b = 0; b < town.bN; b++) if (outbreakOk(b)) least = Math.min(least, coverOf(b));
            outbreakSlack = least < Float.MAX_VALUE ? least + 50 : 0;
            total = 0;
            for (int b = 0; b < town.bN; b++) if (outbreakOk(b)) total += town.bPop[b] + 1;
        }
        for (int k = 0; k < want && total > 0; k++) {
            int pick = -1;
            for (int tries = 0; tries < 8 && pick < 0; tries++) {
                double r = rng.nextFloat() * total;
                for (int b = 0; b < town.bN; b++) {
                    if (!outbreakOk(b)) continue;
                    r -= town.bPop[b] + 1;
                    if (r <= 0) {
                        pick = b;
                        break;
                    }
                }
                // keep outbreaks apart
                if (pick >= 0)
                    for (int j = 0; j < obN; j++) {
                        float dx = town.bCx[pick] - obX[j], dy = town.bCy[pick] - obY[j];
                        if (dx * dx + dy * dy < 120 * 120 && tries < 7) {
                            pick = -1;
                            break;
                        }
                    }
            }
            if (pick < 0) continue;
            int c = openNear(town.bDoor[pick]);
            if (c < 0) continue;
            obX[obN] = (c % W + 0.5f) * Town.CELL;
            obY[obN] = (c / W + 0.5f) * Town.CELL;
            obN++;
            spawnZombies(c, 1 + rng.nextInt(3));
        }
        // nowhere to start (havens everywhere): they come in where roads leave town
        int found = obN;
        for (int k = 0; obN - found < want - found && k < want * 8 && !town.exits.isEmpty(); k++) {
            Town.Exit e = town.exits.get(rng.nextInt(town.exits.size()));
            int c = e.cells[rng.nextInt(e.cells.length)];
            if ((pass[c] & P_ZOM) == 0) continue;
            obX[obN] = (c % W + 0.5f) * Town.CELL;
            obY[obN] = (c / W + 0.5f) * Town.CELL;
            obN++;
            spawnZombies(c, 1 + rng.nextInt(3));
        }
        if (obN == 0) lastResortOutbreak(Math.max(1, want));
    }

    /**
     * There is always an outbreak [O, 3.1: a plan walling in every home and every road out once started a battle with
     * no zombies at all, won on the first step]: anywhere open outside every haven (havens keep off the map's edge,
     * so there is such ground), else, for a plan from before that rule, the least covered home, inside a haven or not.
     */
    private void lastResortOutbreak(int want) {
        int open = 0;
        for (int c = 0; c < W * H; c++) if (openOutside(c)) open++;
        for (int k = 0; k < want && open > 0; k++) {
            int pick = rng.nextInt(open), c = 0;
            for (; c < W * H; c++) if (openOutside(c) && pick-- == 0) break;
            obX[obN] = (c % W + 0.5f) * Town.CELL;
            obY[obN] = (c / W + 0.5f) * Town.CELL;
            obN++;
            spawnZombies(c, 1 + rng.nextInt(3));
        }
        if (obN > 0) return;
        int best = -1, at = -1;
        float least = Float.MAX_VALUE;
        for (int b = 0; b < town.bN; b++) {
            int c = standNear(town.bDoor[b]);
            if (c < 0 || (pass[c] & P_ZOM) == 0) continue;
            float cov = coverOf(b);
            if (best < 0 || cov < least) {
                least = cov;
                best = b;
                at = c;
            }
        }
        if (at < 0)
            for (int c = 0; c < W * H && at < 0; c++) if ((pass[c] & P_ZOM) != 0) at = c;
        if (at < 0) return;
        obX[obN] = (at % W + 0.5f) * Town.CELL;
        obY[obN] = (at / W + 0.5f) * Town.CELL;
        obN++;
        spawnZombies(at, 1 + rng.nextInt(3));
    }

    private boolean openOutside(int c) {
        return (pass[c] & P_ZOM) != 0 && (pass[c] & P_HUM) != 0 && lay.havenAt[lay.plotOfCell(c)] == 0
                && lay.wallAt[lay.plotOfCell(c)] == 0;
    }

    private void spawnZombies(int c, int count) {
        {
            for (int z = 0; z < count; z++) {
                int i = spawn();
                if (i < 0) break;
                kind[i] = K_ZOMBIE;
                st[i] = Rules.MUT_NONE;
                place(i, c);
                tg[i] = -1;
            }
        }
    }

    private boolean inReach(int c) {
        float px = (c % W + 0.5f) * Town.CELL, py = (c / W + 0.5f) * Town.CELL;
        for (int u = 0; u < U; u++) {
            int k = uKind[u];
            if (k == Rules.MORTAR || k == Rules.LONGGUN || k == Rules.ROCKETS) continue;
            float r = uRange[u] + Rules.OUTBREAK_CLEAR;
            if (d2(uX[u], uY[u], px, py) < r * r) return true;
        }
        return false;
    }

    /** For tests: zombie i attacks barricade w now. */
    void attackWallForTest(int i, int w) {
        attackWall(i, w);
    }

    /** For tests: the nearest zombie / person the guns and zombies would pick now (the step's hash as it stands). */
    int nearestZombieForTest(float px, float py, float r) {
        return nearestZombie(px, py, r);
    }

    int nearestHumanForTest(float px, float py, float r) {
        return nearestHuman(px, py, r);
    }

    /** How far inside the guns' reach (meters, past the clearance) outbreaks may start: 0 unless every home is covered. */
    private float outbreakSlack;

    /** How deep a home's door is inside the planned guns' reach and clearance (meters; 0 or less: out of reach). */
    private float coverOf(int b) {
        int door = town.bDoor[b];
        float dx0 = (door % W + 0.5f) * Town.CELL, dy0 = (door / W + 0.5f) * Town.CELL;
        float worst = 0;
        for (int u = 0; u < U; u++) {
            int k = uKind[u];
            if (k == Rules.MORTAR || k == Rules.LONGGUN || k == Rules.ROCKETS) continue;
            float r = uRange[u] + Rules.OUTBREAK_CLEAR;
            float d = (float) Math.sqrt(d2(uX[u], uY[u], dx0, dy0));
            worst = Math.max(worst, r - d);
        }
        return worst;
    }

    private boolean outbreakOk(int b) {
        int door = town.bDoor[b];
        if (door < 0 || town.bPop[b] <= 0) return false;
        if (lay.havenOfCell(door) >= 0 || lay.bSupply[b] >= 0) return false;
        float dx0 = (door % W + 0.5f) * Town.CELL, dy0 = (door / W + 0.5f) * Town.CELL;
        // out of every planned gun's reach (artillery aside): the first minutes are the player's to answer
        if (outbreakSlack < Float.MAX_VALUE && coverOf(b) > outbreakSlack) return false;
        float clear = Rules.OUTBREAK_CLEAR;
        for (int w = 0; w < lay.wN; w++) {
            int q = lay.wPlot[w];
            float px = (q % PW + 0.5f) * Rules.PLOT, py = (q / PW + 0.5f) * Rules.PLOT;
            float dx = px - dx0, dy = py - dy0;
            if (dx * dx + dy * dy < clear * clear) return false;
        }
        return true;
    }

    /** A free agent slot, or -1. */
    int spawn() {
        int i;
        if (freeN > 0) i = free[--freeN];
        else if (n < cap) i = n++;
        else return -1;
        dmg[i] = 0;
        st[i] = 0;
        hv[i] = 0;
        fl[i] = 0;
        tm[i] = 0;
        cd[i] = 0;
        gd[i] = 0;
        grp[i] = 0;
        tg[i] = -1;
        ax[i] = ay[i] = 0;
        return i;
    }

    private void release(int i, byte k) {
        kind[i] = k;
        if (freeN < free.length) free[freeN++] = i;
    }

    private int newGroup(int kindOf, float gx, float gy) {
        if (groupN >= GROUPS) return GROUPS - 1;
        int k = groupN++;
        gKind[k] = kindOf;
        gStance[k] = kindOf == 2 ? 1 : 0;
        gX[k] = gx;
        gY[k] = gy;
        return k;
    }

    // ------------------------------------------------------------------ the grid and havens

    /** Recomputes who may enter cell c. */
    void passAt(int c) {
        byte v = g[c];
        int p;
        if (v == Town.BUILDING) p = 0;
        else if (v == Town.WATER) p = P_DIV;
        else p = P_HUM | P_ZOM | P_DIV;
        int w = lay.wallAt[lay.plotOfCell(c)] - 1;
        if (w >= 0 && wallHp[w] > 0 && p != 0) p = lay.wGate[w] && v != Town.WATER ? P_HUM : 0;
        pass[c] = (byte) p;
    }

    /** The price of crossing each standing barrier's cells, from its level (its full HP, so it is fixed while it stands). */
    private void barrierCosts() {
        java.util.Arrays.fill(wallCost, (byte) 0);
        for (int w = 0; w < lay.wN; w++) {
            if (lay.wHaven[w] >= 0 || lay.wUnder[w] || wallHp[w] <= 0) continue;
            int lv = BARRIER_COST + Math.min(40, (int) (wallMax[w] / 200)) / 2;
            int q = lay.wPlot[w], px = q % PW, py = q / PW;
            for (int dy = 0; dy < 2; dy++)
                for (int dx = 0; dx < 2; dx++) {
                    int cx = px * 2 + dx, cy = py * 2 + dy;
                    if (cx >= W || cy >= H) continue;
                    int c = cy * W + cx;
                    if (g[c] == Town.BUILDING || g[c] == Town.WATER) continue;
                    wallCost[c] = (byte) lv;
                }
        }
    }

    /** Levels (cells) a barrier cell costs the zombies' fields on top of its strength (a level 1 plot: 6 to cross). */
    static final int BARRIER_COST = 2;

    private void passPlot(int q) {
        int px = q % PW, py = q / PW;
        for (int dy = 0; dy < 2; dy++)
            for (int dx = 0; dx < 2; dx++) {
                int cx = px * 2 + dx, cy = py * 2 + dy;
                if (cx < W && cy < H) passAt(cy * W + cx);
            }
    }

    public boolean intact(int h) {
        return h >= 0 && !breached[h];
    }

    /** The intact haven sheltering a cell (walking up from the innermost haven whose interior it is in), or -1. */
    public int shelterOf(int c) {
        int h = lay.havenAt[lay.plotOfCell(c)] - 1;
        for (int d = 0; h >= 0 && d <= lay.hN; d++) {
            if (!breached[h]) return h;
            h = lay.hParent[h];
        }
        return -1;
    }

    /** Free reloads: half the building inside a haven that's intact (or an intact one around it). */
    boolean supplied(int b) {
        int h = lay.bSupply[b];
        for (int d = 0; h >= 0 && d <= lay.hN; d++) {
            if (!breached[h]) return true;
            h = lay.hParent[h];
        }
        return false;
    }

    /** Does a class building work now (wholly inside an intact haven, still standing)? */
    public boolean works(int b) {
        if (bDown[b] || town.bClass[b] == 0) return false;
        int h = lay.bFull[b];
        for (int d = 0; h >= 0 && d <= lay.hN; d++) {
            if (!breached[h]) return true;
            h = lay.hParent[h];
        }
        return false;
    }

    /** Ranges (relay masts) and fire rates (command), worked out again when a haven falls. */
    void unitBuffs() {
        for (int u = 0; u < U; u++) {
            int b = uB[u], k = uKind[u];
            int relays = 0;
            boolean command = false;
            for (int m = 0; m < town.bN; m++) {
                int c = town.bClass[m];
                if (c != Rules.CL_RELAY && c != Rules.CL_COMMAND) continue;
                if (!works(m)) continue;
                float dx = town.bCx[m] - town.bCx[b], dy = town.bCy[m] - town.bCy[b], d2 = dx * dx + dy * dy;
                if (c == Rules.CL_RELAY && d2 <= Rules.RELAY_RADIUS * Rules.RELAY_RADIUS) relays++;
                if (c == Rules.CL_COMMAND && d2 <= Rules.COMMAND_RADIUS * Rules.COMMAND_RADIUS) command = true;
            }
            float r = Rules.range(k, town.bArea[b], town.bHeight[b]);
            if (k != Rules.LONGGUN) r *= relays >= 2 ? 1.75f : relays == 1 ? 1.5f : 1;
            uRange[u] = r;
            uRate[u] = (command ? 1.25f : 1f) / Rules.fireInterval(k, uLevel[u]);
        }
    }

    private boolean nearClass(float px, float py, int cls, float radius) {
        for (int m = 0; m < town.bN; m++) {
            if (town.bClass[m] != cls || !works(m)) continue;
            float dx = town.bCx[m] - px, dy = town.bCy[m] - py;
            if (dx * dx + dy * dy <= radius * radius) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ commands

    /** Asks for a command now (applied at the start of the next step). Null if it can be done, else why not. */
    public String command(int type, int a, int b, float x0, float y0, float x1, float y1) {
        String why = check(type, a, b, x0, y0, x1, y1);
        if (why != null) return why;
        if (logN == logTick.length) growLog();
        logTick[logN] = tick;
        logType[logN] = type;
        logA[logN] = a;
        logB[logN] = b;
        logX0[logN] = x0;
        logY0[logN] = y0;
        logX1[logN] = x1;
        logY1[logN] = y1;
        logN++;
        return null;
    }

    private void growLog() {
        int m = logTick.length * 2;
        logTick = java.util.Arrays.copyOf(logTick, m);
        logType = java.util.Arrays.copyOf(logType, m);
        logA = java.util.Arrays.copyOf(logA, m);
        logB = java.util.Arrays.copyOf(logB, m);
        logX0 = java.util.Arrays.copyOf(logX0, m);
        logY0 = java.util.Arrays.copyOf(logY0, m);
        logX1 = java.util.Arrays.copyOf(logX1, m);
        logY1 = java.util.Arrays.copyOf(logY1, m);
    }

    /** Charges of an ability not yet used or asked for. */
    public int chargesLeft(int ab) {
        int c = charges[ab];
        for (int k = applied; k < logN; k++) if (logType[k] == C_ABILITY && logA[k] == ab) c--;
        return c;
    }

    public String check(int type, int a, int b, float x0, float y0, float x1, float y1) {
        if (outcome != RUNNING) return "The battle is over";
        switch (type) {
            case C_ABILITY: {
                if (a < 0 || a >= Rules.ABILITIES) return "No such ability";
                if (chargesLeft(a) <= 0) return Rules.AB_NAME[a] + ": none left";
                if (!inTown(x0, y0)) return "Pick a place in town";
                if (a == Rules.AB_MUSTER && tick < musterReady)
                    return "Muster is ready in " + ((musterReady - tick + 9) / 10) + " s";
                if (a == Rules.AB_SORTIE) {
                    if (b < 0 || b >= U || uGone[b] || uKind[b] != Rules.RIFLEMEN) return "Pick a Riflemen post";
                }
                if (a == Rules.AB_DEMOLISH) {
                    if (b < 0 || b >= town.bN || bDown[b]) return "Pick a building";
                }
                return null;
            }
            case C_STANCE:
                if (a < 0 || a >= groupN) return "No such group";
                return null;
            case C_AIM:
            case C_MODE:
                if (a < 0 || a >= U || uKind[a] != Rules.MARKSMAN || uGone[a]) return "Not a marksman";
                return null;
            case C_DETONATE:
                if (tick < Rules.secs(Rules.LOCK_SECONDS)) return "Charges can be set off after " + (int) Rules.LOCK_SECONDS + " s";
                if (a >= HZ) return "No such charge";
                if (a >= 0 && (hzKind[a] != Rules.CHARGE || hzState[a] != 0)) return "That charge is spent";
                if (a < 0) {
                    boolean any = false;
                    for (int h = 0; h < HZ; h++) if (hzKind[h] == Rules.CHARGE && hzState[h] == 0) any = true;
                    if (!any) return "No charges left";
                }
                return null;
            default:
                return "Unknown command";
        }
    }

    private boolean inTown(float px, float py) {
        return px >= 0 && py >= 0 && px < W * Town.CELL && py < H * Town.CELL;
    }

    private void apply(int k) {
        int type = logType[k], a = logA[k], b = logB[k];
        float x0 = logX0[k], y0 = logY0[k], x1 = logX1[k], y1 = logY1[k];
        if (check(type, a, b, x0, y0, x1, y1) != null && type != C_ABILITY) return;
        switch (type) {
            case C_ABILITY:
                if (charges[a] <= 0) return;
                if (a == Rules.AB_MUSTER && tick < musterReady) return;
                if (a == Rules.AB_SORTIE && (b < 0 || b >= U || uGone[b] || uKind[b] != Rules.RIFLEMEN)) return;
                if (a == Rules.AB_DEMOLISH && (b < 0 || b >= town.bN || bDown[b])) return;
                charges[a]--;
                abUsed[a]++;
                useAbility(a, b, x0, y0, x1, y1);
                break;
            case C_STANCE:
                gStance[a] = b != 0 ? 1 : 0;
                break;
            case C_AIM: {
                double ang = Math.toRadians(b);
                uAimX[a] = (float) StrictMath.cos(ang);
                uAimY[a] = (float) StrictMath.sin(ang);
                uTarget[a] = -1;
                break;
            }
            case C_MODE:
                uMode[a] = b;
                uTarget[a] = -1;
                break;
            case C_DETONATE:
                for (int h = 0; h < HZ; h++)
                    if (hzKind[h] == Rules.CHARGE && hzState[h] == 0 && (a < 0 || a == h)) {
                        hzState[h] = 2;
                        blast(hzX[h], hzY[h], Rules.CHARGE_BLAST, Rules.CHARGE_DMG, HIT_PEOPLE | HIT_WALLS | HIT_STRUCT,
                                SRC_HZ + h, Rules.CHARGE_BRIDGE, Rules.CHARGE_WALL);
                    }
                break;
            default:
        }
    }

    private int delay(int a) {
        float d = Rules.AB_DELAY[a];
        if (plan.edge == Rules.EDGE_QUICK) d /= 2;
        return Rules.secs(d);
    }

    private void schedule(int a, int at, float x0, float y0, float x1, float y1, int arg, int left) {
        if (evN >= EVTS) return;
        evA[evN] = a;
        evAt[evN] = at;
        evX0[evN] = x0;
        evY0[evN] = y0;
        evX1[evN] = x1;
        evY1[evN] = y1;
        evArg[evN] = arg;
        evLeft[evN] = left;
        evN++;
    }

    private void useAbility(int a, int b, float x0, float y0, float x1, float y1) {
        switch (a) {
            case Rules.AB_DROP:
                schedule(a, tick + delay(a), x0, y0, x0, y0, newGroup(1, x0, y0), Rules.DROP_TROOPERS);
                break;
            case Rules.AB_MUSTER: {
                musterReady = tick + Rules.secs(Rules.MUSTER_COOLDOWN);
                int grpId = newGroup(3, x0, y0);
                float r2 = Rules.MUSTER_RADIUS * Rules.MUSTER_RADIUS;
                for (int i = 0; i < n; i++) {
                    if (kind[i] != K_CIV) continue;
                    float dx = x[i] - x0, dy = y[i] - y0;
                    if (dx * dx + dy * dy > r2) continue;
                    if (rng.nextFloat() >= Rules.MUSTER_SHARE) continue;
                    arm(i, R_MILITIA, grpId);
                }
                break;
            }
            case Rules.AB_SORTIE: {
                int u = b;
                uGone[u] = true;
                int door = standNear(town.bDoor[uB[u]]);
                int grpId = newGroup(2, uX[u], uY[u]);
                for (int k = 0; k < Rules.SORTIE_TROOPERS && door >= 0; k++) {
                    int i = spawn();
                    if (i < 0) break;
                    kind[i] = K_OFFICER;
                    st[i] = R_TROOPER;
                    grp[i] = grpId;
                    place(i, door);
                    gAlive[grpId]++;
                    medic(i);
                }
                break;
            }
            case Rules.AB_BOMB: {
                float dx = x1 - x0, dy = y1 - y0, len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len < 1) {
                    x0 -= Rules.BOMB_STRIP / 2;
                    x1 = x0 + Rules.BOMB_STRIP;
                    y1 = y0;
                }
                schedule(a, tick + delay(a), x0, y0, x1, y1, 0, Rules.BOMBS);
                break;
            }
            case Rules.AB_DEMOLISH:
                schedule(a, tick + delay(a), x0, y0, x0, y0, b, 1);
                break;
            case Rules.AB_GUNCOPTER:
            case Rules.AB_LIFTCOPTER:
            case Rules.AB_GUNSHIP:
            default:
                schedule(a, tick + delay(a), x0, y0, x1, y1, b, 1);
        }
    }

    /** A civilian takes up arms (Muster, an Armory): an officer of this role in this group. */
    private void arm(int i, byte role, int grpId) {
        kind[i] = K_OFFICER;
        st[i] = role;
        hv[i] = 0;
        grp[i] = grpId;
        gd[i] = 0;
        tg[i] = -1;
        ax[i] = x[i];
        ay[i] = y[i];
        cd[i] = rng.nextInt(10);
        fl[i] = 0;
        gAlive[grpId]++;
        medic(i);
    }

    private void medic(int i) {
        if (nearClass(x[i], y[i], Rules.CL_CLINIC, Rules.CLINIC_RADIUS)) fl[i] |= F_MEDIC;
    }

    // ------------------------------------------------------------------ the step

    public void step() {
        if (outcome != RUNNING) return;
        while (applied < logN && logTick[applied] <= tick) apply(applied++);
        tick++;
        hp = Rules.zombieHp(tick * DT, sc.growth(), sc.cap());
        for (int i = 0; i < n; i++) {
            ox[i] = x[i];
            oy[i] = y[i];
        }
        for (int v = 0; v < MAX_VEH; v++) {
            vOx[v] = vX[v];
            vOy[v] = vY[v];
        }
        rebuildHashes();
        jobs();
        arrivals();
        shells();
        fires();
        hazards();
        units();
        aircraft();
        buildings();
        agents();
        knots();
        waves();
        count();
        ending();
    }

    // ------------------------------------------------------------------ hashes

    private void rebuildHashes() {
        java.util.Arrays.fill(zHead, -1);
        java.util.Arrays.fill(hHead, -1);
        java.util.Arrays.fill(zCount, 0);
        java.util.Arrays.fill(coarseZ, 0);
        java.util.Arrays.fill(coarseH, 0);
        for (int i = n - 1; i >= 0; i--) {
            byte k = kind[i];
            if (k != K_ZOMBIE && k != K_CIV && k != K_OFFICER) continue;
            int bx = Math.min(BW - 1, Math.max(0, (int) (x[i] / BUCKET))), by = Math.min(BH - 1, Math.max(0, (int) (y[i] / BUCKET)));
            int b = by * BW + bx;
            int cb = Math.min(CH - 1, (int) (y[i] / COARSE)) * CW + Math.min(CW - 1, (int) (x[i] / COARSE));
            if (k == K_ZOMBIE) {
                zNext[i] = zHead[b];
                zHead[b] = i;
                zCount[b]++;
                coarseZ[cb]++;
            } else {
                hNext[i] = hHead[b];
                hHead[b] = i;
                coarseH[cb]++;
            }
        }
    }

    private int bucketOf(float px, float py) {
        int bx = Math.min(BW - 1, Math.max(0, (int) (px / BUCKET))), by = Math.min(BH - 1, Math.max(0, (int) (py / BUCKET)));
        return by * BW + bx;
    }

    /** Any zombie (zombies true) or person in the coarse blocks within r of a point? */
    private boolean anyNear(float px, float py, float r, boolean zombies) {
        int[] c = zombies ? coarseZ : coarseH;
        int x0 = Math.max(0, (int) ((px - r) / COARSE)), x1 = Math.min(CW - 1, (int) ((px + r) / COARSE));
        int y0 = Math.max(0, (int) ((py - r) / COARSE)), y1 = Math.min(CH - 1, (int) ((py + r) / COARSE));
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++) if (c[yy * CW + xx] > 0) return true;
        return false;
    }

    /** The nearest zombie within r of a point, or -1 (found2: its squared distance). */
    private float found2;

    private int nearestZombie(float px, float py, float r) {
        found2 = r * r;
        int best = -1;
        if (!anyNear(px, py, r, true)) return -1;
        int x0 = Math.max(0, (int) ((px - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((px + r) / BUCKET));
        int y0 = Math.max(0, (int) ((py - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((py + r) / BUCKET));
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++)
                for (int j = zHead[yy * BW + xx]; j >= 0; j = zNext[j]) {
                    if (kind[j] != K_ZOMBIE) continue; // killed (or its slot reused) this step
                    float dx = x[j] - px, dy = y[j] - py, d2 = dx * dx + dy * dy;
                    if (d2 < found2) {
                        found2 = d2;
                        best = j;
                    }
                }
        return best;
    }

    private int nearestHuman(float px, float py, float r) {
        found2 = r * r;
        int best = -1;
        if (!anyNear(px, py, r, false)) return -1;
        int x0 = Math.max(0, (int) ((px - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((px + r) / BUCKET));
        int y0 = Math.max(0, (int) ((py - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((py + r) / BUCKET));
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++)
                for (int j = hHead[yy * BW + xx]; j >= 0; j = hNext[j]) {
                    if (kind[j] != K_CIV && kind[j] != K_OFFICER) continue; // bitten, killed or flown out this step
                    float dx = x[j] - px, dy = y[j] - py, d2 = dx * dx + dy * dy;
                    if (d2 < found2) {
                        found2 = d2;
                        best = j;
                    }
                }
        return best;
    }

    /** The bucket with most zombies within [rMin, rMax] of a point (cx, cy out: their middle), or -1. */
    private float denseX, denseY;

    private int densest(float px, float py, float rMin, float rMax) {
        int x0 = Math.max(0, (int) ((px - rMax) / BUCKET)), x1 = Math.min(BW - 1, (int) ((px + rMax) / BUCKET));
        int y0 = Math.max(0, (int) ((py - rMax) / BUCKET)), y1 = Math.min(BH - 1, (int) ((py + rMax) / BUCKET));
        int best = -1, bestN = 0;
        float lo = rMin * rMin, hi = rMax * rMax;
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++) {
                int b = yy * BW + xx, c = zCount[b];
                if (c <= bestN) continue;
                float dx = (xx + 0.5f) * BUCKET - px, dy = (yy + 0.5f) * BUCKET - py, d2 = dx * dx + dy * dy;
                if (d2 < lo || d2 > hi) continue;
                best = b;
                bestN = c;
            }
        if (best < 0) return -1;
        float sx = 0, sy = 0;
        int m = 0;
        for (int j = zHead[best]; j >= 0; j = zNext[j]) {
            if (kind[j] != K_ZOMBIE) continue; // killed this step
            sx += x[j];
            sy += y[j];
            m++;
        }
        if (m == 0) return -1;
        denseX = sx / m;
        denseY = sy / m;
        return best;
    }

    // ------------------------------------------------------------------ field jobs

    private void request(Field f) {
        for (int k = 0; k < jobN; k++) if (jobs[k] == f) return;
        if (jobN < jobs.length) jobs[jobN++] = f;
    }

    /** The walls or bridges changed: every field job starts again (and the gate field is asked for). */
    private void passChanged() {
        if (jobN > 0) jobs[0].started = false;
        request(gate);
        request(scent);
    }

    private void jobs() {
        if (tick % 10 == 0) request(scent);
        if (tick % 10 == 5 && anyPursuers()) request(hunt);
        if (tick % 20 == 7 && mutants[Rules.DIVER] > 0) request(diver);
        int budget = JOB_BUDGET;
        while (budget > 0 && jobN > 0) {
            Field f = jobs[0];
            if (!f.started) {
                seedFor(f);
                f.begin();
            }
            budget -= f.work(budget, pass, seedCell, seedLvl, seedN, frontier, frontier2);
            if (!f.started) {
                System.arraycopy(jobs, 1, jobs, 0, jobN - 1);
                jobs[--jobN] = null;
            }
        }
    }

    private boolean anyPursuers() {
        for (int k = 0; k < groupN; k++) if (gStance[k] == 1 && gAlive[k] > 0) return true;
        return false;
    }

    private void seedFor(Field f) {
        if (f == scent || f == diver) seedScent();
        else if (f == gate) seedGate();
        else seedHunt();
    }

    /** People out in the open (level 0) and havens' barricades (the weaker, the nearer). */
    private void seedScent() {
        seedN = 0;
        for (int i = 0; i < n; i++) {
            byte k = kind[i];
            if (!(k == K_CIV && st[i] != S_SHELTER) && k != K_OFFICER) continue;
            int c = cellOf(x[i], y[i]);
            seedCell[seedN] = c;
            // people already running from zombies count as farther: the rest of the horde fans out to the unaware
            // and people the horde has already reached count as farther by how many zombies are round them
            int lv = k == K_CIV && (st[i] == S_PANIC || st[i] == S_WARY) ? FLEEING_LEVEL : 0;
            seedLvl[seedN] = Math.min(SEED_MAX_LEVEL, lv + CLAIMED_LEVEL * zombiesAround(x[i], y[i]));
            seedN++;
        }
        int lvlN = 0;
        for (int w = 0; w < lay.wN; w++) {
            if (wallHp[w] <= 0 || lay.wUnder[w] || lay.wHaven[w] < 0 || breached[lay.wHaven[w]]) continue;
            int lv = Math.min(40, (int) (wallHp[w] / 200));
            int q = lay.wPlot[w], px = q % PW, py = q / PW;
            for (int dy = 0; dy < 2; dy++)
                for (int dx = 0; dx < 2; dx++) {
                    int cx = px * 2 + dx, cy = py * 2 + dy;
                    if (cx >= W || cy >= H) continue;
                    int c = cy * W + cx;
                    if (g[c] == Town.BUILDING) continue;
                    seedCell[seedN] = c;
                    seedLvl[seedN] = lv;
                    seedN++;
                }
        }
        sortSeeds(lvlN);
    }

    /** Scent levels (cells) added for a person running away, and for each zombie within a bucket of them. */
    static final int FLEEING_LEVEL = 25, CLAIMED_LEVEL = 4, SEED_MAX_LEVEL = 60;

    /** Zombies in the 3 x 3 buckets (48 m) round a point. */
    private int zombiesAround(float px, float py) {
        int bx = Math.min(BW - 1, Math.max(0, (int) (px / BUCKET))), by = Math.min(BH - 1, Math.max(0, (int) (py / BUCKET)));
        int n = 0;
        for (int yy = Math.max(0, by - 1); yy <= Math.min(BH - 1, by + 1); yy++)
            for (int xx = Math.max(0, bx - 1); xx <= Math.min(BW - 1, bx + 1); xx++) n += zCount[yy * BW + xx];
        return n;
    }

    /** Sorts the seeds from 'from' on by level (insertion into level runs: few distinct levels). */
    private void sortSeeds(int from) {
        // a counting sort over levels 0..60, in place through the frontier buffer
        int[] cnt = frontier2;
        int maxL = 0;
        for (int k = from; k < seedN; k++) maxL = Math.max(maxL, seedLvl[k]);
        if (maxL == 0) return;
        java.util.Arrays.fill(cnt, 0, maxL + 2, 0);
        for (int k = from; k < seedN; k++) cnt[seedLvl[k] + 1]++;
        for (int l = 1; l <= maxL + 1; l++) cnt[l] += cnt[l - 1];
        int m = seedN - from;
        for (int k = from; k < seedN; k++) {
            int l = seedLvl[k];
            frontier[cnt[l]++] = seedCell[k];
        }
        for (int k = 0; k < m; k++) seedCell[from + k] = frontier[k];
        // levels: rebuild from the counts
        java.util.Arrays.fill(cnt, 0, maxL + 2, 0);
        int k2 = from;
        for (int k = from; k < seedN; k++) cnt[seedLvl[k]]++;
        for (int l = 0; l <= maxL; l++)
            for (int j = 0; j < cnt[l]; j++) seedLvl[k2++] = l;
    }

    /** Intact havens' interiors (not their walls). */
    private void seedGate() {
        seedN = 0;
        for (int c = 0; c < W * H; c++) {
            if ((pass[c] & P_HUM) == 0) continue;
            int q = lay.plotOfCell(c);
            if (lay.havenAt[q] == 0 || lay.wallAt[q] != 0) continue;
            if (shelterOf(c) < 0) continue;
            seedCell[seedN] = c;
            seedLvl[seedN] = 0;
            seedN++;
        }
    }

    private void seedHunt() {
        seedN = 0;
        for (int i = 0; i < n; i++) {
            if (kind[i] != K_ZOMBIE) continue;
            seedCell[seedN] = cellOf(x[i], y[i]);
            seedLvl[seedN] = 0;
            seedN++;
        }
    }

    int cellOf(float px, float py) {
        int cx = (int) (px / Town.CELL), cy = (int) (py / Town.CELL);
        if (cx < 0) cx = 0;
        if (cy < 0) cy = 0;
        if (cx >= W) cx = W - 1;
        if (cy >= H) cy = H - 1;
        return cy * W + cx;
    }

    /**
     * The neighbour cell to step to down a field (8 neighbours; diagonals only past two open sides), or -1 at the
     * bottom. attackW out: a barricade that is lower than any open step (zombies), else -1.
     */
    private int attackW;

    private int down(char[] f, int c, int mask, boolean zombie) {
        int cx = c % W, cy = c / W;
        int best = -1;
        int bv = f[c];
        attackW = -1;
        int wallV = Field.INF;
        for (int d = 0; d < 8; d++) {
            int dx = DX[d], dy = DY[d];
            int nx = cx + dx, ny = cy + dy;
            if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
            int nc = ny * W + nx;
            int v = f[nc];
            if ((pass[nc] & mask) == 0) {
                if (zombie && dx * dy == 0 && v < wallV) {
                    int w = lay.wallAt[lay.plotOfCell(nc)] - 1;
                    if (w >= 0 && wallHp[w] > 0 && !lay.wUnder[w] && g[nc] != Town.BUILDING) {
                        wallV = v;
                        attackW = w;
                    }
                }
                continue;
            }
            if (dx != 0 && dy != 0 && ((pass[cy * W + nx] & mask) == 0 || (pass[ny * W + cx] & mask) == 0)) continue;
            if (v < bv) {
                bv = v;
                best = nc;
            }
        }
        if (attackW >= 0 && wallV >= bv) attackW = -1;
        if (attackW >= 0) return -1;
        return best;
    }

    static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1}, DY = {0, 0, 1, -1, 1, -1, 1, -1};

    /** {@link #down} for a person on a guide's cropped field. */
    private int downCrop(Field.Crop f, int c) {
        int cx = c % W, cy = c / W;
        int best = -1;
        int bv = f.at(cx, cy);
        for (int d = 0; d < 8; d++) {
            int dx = DX[d], dy = DY[d];
            int nx = cx + dx, ny = cy + dy;
            if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
            int nc = ny * W + nx;
            if ((pass[nc] & P_HUM) == 0) continue;
            if (dx != 0 && dy != 0 && ((pass[cy * W + nx] & P_HUM) == 0 || (pass[ny * W + cx] & P_HUM) == 0)) continue;
            int v = f.at(nx, ny);
            if (v < bv) {
                bv = v;
                best = nc;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ moving

    /** Moves agent i by (dx, dy) normalized times speed, sliding along what it may not enter. */
    private void move(int i, float dx, float dy, float speed, int mask) {
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-6f) return;
        float s = speed * DT / len;
        float nx = x[i] + dx * s, ny = y[i] + dy * s;
        if (ok(nx, ny, mask, i)) {
            x[i] = nx;
            y[i] = ny;
        } else if (ok(nx, y[i], mask, i)) x[i] = nx;
        else if (ok(x[i], ny, mask, i)) y[i] = ny;
    }

    private boolean ok(float px, float py, int mask, int i) {
        if (px < 0.5f || py < 0.5f || px >= W * Town.CELL - 0.5f || py >= H * Town.CELL - 0.5f) return false;
        int c = (int) (py / Town.CELL) * W + (int) (px / Town.CELL);
        // a cell it may not enter, unless it is the one it stands on (so one caught on a gate can step off)
        if ((pass[c] & mask) == 0 && c != (int) (y[i] / Town.CELL) * W + (int) (x[i] / Town.CELL)) return false;
        // people sheltered stay in their haven
        if (kind[i] == K_CIV && st[i] == S_SHELTER) {
            int q = lay.plotOfCell(c);
            int h = hv[i] - 1;
            if (lay.wallAt[q] != 0) return false;
            int in = lay.havenAt[q] - 1;
            boolean within = false;
            for (int d = 0; in >= 0 && d <= lay.hN; d++) {
                if (in == h) within = true;
                in = lay.hParent[in];
            }
            return within;
        }
        return true;
    }

    private void toward(int i, int c, float speed, int mask) {
        float tx = (c % W + 0.5f) * Town.CELL, ty = (c / W + 0.5f) * Town.CELL;
        move(i, tx - x[i], ty - y[i], speed, mask);
    }

    /** Is the straight line between two points open to this mask (every 4 m)? */
    private boolean clear(float x0, float y0, float x1, float y1, int mask) {
        float dx = x1 - x0, dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        int steps = (int) (len / 3.5f);
        for (int s = 1; s < steps; s++) {
            float t = s / (float) steps;
            int c = cellOf(x0 + dx * t, y0 + dy * t);
            if ((pass[c] & mask) == 0) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ agents

    private void agents() {
        for (int i = 0; i < n; i++) {
            switch (kind[i]) {
                case K_ZOMBIE: zombie(i); break;
                case K_CIV: civilian(i); break;
                case K_OFFICER: officer(i); break;
                case K_TURNING:
                    if (--tm[i] <= 0) {
                        boolean wasOfficer = (fl[i] & F_WAS_OFFICER) != 0;
                        kind[i] = K_ZOMBIE;
                        st[i] = Rules.MUT_NONE;
                        dmg[i] = 0;
                        tg[i] = -1;
                        cd[i] = 0;
                        fl[i] = 0;
                    }
                    break;
                default:
            }
        }
    }

    private float zSpeed(int i) {
        float s = st[i] == Rules.PLATED ? Rules.PLATED_SPEED : Rules.ZOMBIE_SPEED;
        return s * sc.speedMul;
    }

    private void zombie(int i) {
        int c = cellOf(x[i], y[i]);
        boolean diverK = st[i] == Rules.DIVER;
        int mask = diverK ? (P_ZOM | P_DIV) : P_ZOM;
        float speed = zSpeed(i);
        if (g[c] == Town.WATER) speed *= Rules.DIVER_WATER;
        // caltrops
        int tr = trapAt[c] - 1;
        if (tr >= 0 && hzState[tr] == 0) {
            speed *= 0.5f;
            if ((tick + i) % 5 == 0) {
                hzHits[tr]++;
                if (hurt(i, Rules.CALTROP_DMG, false, SRC_HZ + tr)) return;
                if (hzHits[tr] >= Rules.CALTROP_HITS) {
                    hzState[tr] = 2;
                    trapAt[c] = 0;
                }
            }
        }
        if (cd[i] > 0) cd[i]--;
        // on a cell zombies can't enter (bitten on a gate): step off it, the way the scent leads [O, 3.1: it stood
        // there for ever and kept the straggler countdown from starting]
        if ((pass[c] & mask) == 0) {
            int out = -1, bv = Integer.MAX_VALUE, cx = c % W, cy = c / W;
            for (int d = 0; d < 8; d++) {
                int nx = cx + DX[d], ny = cy + DY[d];
                if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
                int nc = ny * W + nx;
                if ((pass[nc] & mask) == 0) continue;
                if (scent.d[nc] < bv) {
                    bv = scent.d[nc];
                    out = nc;
                }
            }
            if (out >= 0) {
                toward(i, out, speed, mask);
                return;
            }
        }
        // look for someone every other step
        if (tg[i] < 0 || (i + tick) % 2 == 0) {
            int t = nearestHuman(x[i], y[i], Rules.ZOMBIE_SIGHT);
            if (t >= 0 && !clear(x[i], y[i], x[t], y[t], mask)) t = -1;
            tg[i] = t;
        }
        int t = tg[i];
        if (t >= 0 && (kind[t] == K_CIV || kind[t] == K_OFFICER)) {
            contact = true;
            float dx = x[t] - x[i], dy = y[t] - y[i], d2 = dx * dx + dy * dy;
            if (d2 <= Rules.BITE_RANGE * Rules.BITE_RANGE) {
                if (cd[i] == 0) bite(i, t);
                return;
            }
            move(i, dx, dy, speed, mask);
            return;
        }
        tg[i] = -1;
        // down the scent (divers: the swimming way when it's 20 m shorter or the dry way doesn't reach)
        char[] f = scent.d;
        if (diverK && (scent.d[c] == Field.INF || diver.d[c] + 5 < scent.d[c])) f = diver.d;
        // closing in on people or a haven counts as contact (stragglers far from anything don't); with nobody left
        // outside, a zombie on its way to a haven's walls does too, however far (only cut-off ones don't keep it going)
        if (f[c] <= CONTACT_CELLS || (f[c] != Field.INF && civs == sheltered)) contact = true;
        int nc = down(f, c, mask, true);
        if (attackW >= 0) {
            attackWall(i, attackW);
            return;
        }
        if (nc >= 0) {
            toward(i, nc, speed, mask);
            return;
        }
        // nowhere to go: drift
        if ((i + tick) % 40 == 0) {
            ax[i] = rng.signed();
            ay[i] = rng.signed();
        }
        move(i, ax[i], ay[i], speed * 0.4f, mask);
    }

    private void attackWall(int i, int w) {
        if (st[i] == Rules.BLOATER) {
            int q = lay.wPlot[w];
            float px = (q % PW + 0.5f) * Rules.PLOT, py = (q / PW + 0.5f) * Rules.PLOT;
            fx(FX_BLAST, px, py, Rules.BLOATER_REACH, 0);
            int r = (int) Math.ceil(Rules.BLOATER_REACH / Rules.PLOT) + 1;
            int qx = q % PW, qy = q / PW;
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    int nx = qx + dx, ny = qy + dy;
                    if (nx < 0 || ny < 0 || nx >= PW || ny >= PH) continue;
                    float ddx = dx * Rules.PLOT, ddy = dy * Rules.PLOT;
                    if (ddx * ddx + ddy * ddy > Rules.BLOATER_REACH * Rules.BLOATER_REACH) continue;
                    int w2 = lay.wallAt[ny * PW + nx] - 1;
                    if (w2 >= 0 && !lay.wUnder[w2]) damageWall(w2, wallMax[w2] * Rules.BLOATER_WALL);
                }
            kill(i, -1);
            activity();
            return;
        }
        if (scent.d[cellOf(x[i], y[i])] != Field.INF) activity();
        // only so many can get at one plot of wall at once; the rest wait their turn
        if (wallHitTick[w] != tick) {
            wallHitTick[w] = tick;
            wallHitN[w] = 0;
        }
        if (wallHitN[w] >= Rules.WALL_REACH) return;
        wallHitN[w]++;
        damageWall(w, Rules.ZOMBIE_WALL_DPS * DT);
    }

    void damageWall(int w, float d) {
        if (wallHp[w] <= 0 || lay.wUnder[w]) return;
        wallHp[w] -= d;
        if (wallHp[w] <= 0) {
            wallHp[w] = 0;
            passPlot(lay.wPlot[w]);
            int h = lay.wHaven[w];
            if (h >= 0 && !breached[h]) breach(h, w);
            if (h < 0) barrierCosts();
            passChanged();
        }
    }

    private void breach(int h, int w) {
        breached[h] = true;
        breachTick[h] = tick;
        breaches++;
        int q = lay.wPlot[w];
        float px = (q % PW + 0.5f) * Rules.PLOT, py = (q / PW + 0.5f) * Rules.PLOT;
        if (breachMarks < breachX.length) {
            breachX[breachMarks] = px;
            breachY[breachMarks] = py;
            breachMarks++;
        }
        event(E_BREACH, h);
        fx(FX_BLAST, px, py, 12, 1);
        // an Armory inside arms a share of the people there
        int armory = -1;
        for (int b = 0; b < town.bN; b++) {
            if (town.bClass[b] != Rules.CL_ARMORY || bDown[b]) continue;
            int f = lay.bFull[b];
            boolean inH = false;
            for (int d = 0; f >= 0 && d <= lay.hN; d++) {
                if (f == h) inH = true;
                f = lay.hParent[f];
            }
            if (inH) armory = b;
        }
        int grpId = armory >= 0 ? newGroup(4, town.bCx[armory], town.bCy[armory]) : -1;
        if (armory >= 0) event(E_ARMORY, h);
        // the people there scatter; those still in an intact inner haven stay put
        for (int i = 0; i < n; i++) {
            if (kind[i] != K_CIV || st[i] != S_SHELTER) continue;
            int c = cellOf(x[i], y[i]);
            int still = shelterOf(c);
            if (still >= 0) {
                hv[i] = (short) (still + 1);
                continue;
            }
            if (grpId >= 0 && rng.nextFloat() < Rules.ARMORY_SHARE) {
                arm(i, R_MILITIA, grpId);
                continue;
            }
            st[i] = S_PANIC;
            hv[i] = 0;
            tm[i] = Rules.secs(Rules.PANIC_SECONDS);
            ax[i] = rng.signed();
            ay[i] = rng.signed();
        }
        // units there lose their free reloads
        for (int u = 0; u < U; u++) {
            boolean s = supplied(uB[u]);
            if (uSupplied[u] && !s) uReloads[u] = Rules.OUTSIDE_RELOADS;
            uSupplied[u] = s;
        }
        unitBuffs();
        for (int k = 0; k < SPK; k++) if (!works(spB[k])) spWorks[k] = false;
    }

    private void bite(int z, int t) {
        cd[z] = Rules.secs(Rules.BITE_EVERY);
        activity();
        fx(FX_BITE, x[t], y[t], 0, 0);
        if (kind[t] == K_OFFICER) {
            if ((fl[t] & F_MEDIC) != 0) {
                fl[t] &= ~F_MEDIC;
                return;
            }
            int gId = grp[t];
            if (gId >= 0 && gId < GROUPS) gAlive[gId]--;
            if (plan.edge == Rules.EDGE_VOLATILE) {
                blast(x[t], y[t], 12, 40, sc.difficulty == Rules.BRUTAL ? HIT_PEOPLE | HIT_WALLS : 0, SRC_GROUP + Math.max(0, gId), 0, 0);
                if (kind[t] == K_OFFICER) {
                    dead++;
                    release(t, K_DEAD);
                }
                return;
            }
            fl[t] = F_WAS_OFFICER;
        }
        kind[t] = K_TURNING;
        tm[t] = Rules.secs(Rules.TURN_MIN) + rng.nextInt(Rules.secs(Rules.TURN_MAX - Rules.TURN_MIN) + 1);
        hv[t] = 0;
    }

    private void civilian(int i) {
        int c = cellOf(x[i], y[i]);
        // threats, every fourth step
        if ((i + tick) % 4 == 0) look(i, c);
        byte s = st[i];
        if (tm[i] > 0) tm[i]--;
        switch (s) {
            case S_SHELTER: {
                if ((i + tick) % 50 == 0) {
                    ax[i] = rng.signed();
                    ay[i] = rng.signed();
                }
                if ((i + tick) % 3 == 0) move(i, ax[i], ay[i], Rules.MILL_SPEED, P_HUM);
                return;
            }
            case S_PANIC: {
                if (tm[i] <= 0) {
                    // out of breath: they walk on, and can't run again for a while
                    st[i] = S_WARY;
                    fl[i] |= F_WINDED;
                    tm[i] = Rules.secs(Rules.WINDED_SECONDS);
                }
                float fx0 = ax[i], fy0 = ay[i];
                // a gate near enough, and not toward the zombie
                char gv = gate.d[c];
                if (gv != Field.INF && gv * Town.CELL <= Rules.PANIC_GATE) {
                    int nc = down(gate.d, c, P_HUM, false);
                    if (nc >= 0) {
                        float gx = (nc % W + 0.5f) * Town.CELL - x[i], gy = (nc / W + 0.5f) * Town.CELL - y[i];
                        if (gx * fx0 + gy * fy0 >= -0.3f * (float) Math.sqrt((gx * gx + gy * gy) * (fx0 * fx0 + fy0 * fy0))) {
                            toward(i, nc, Rules.PANIC_SPEED, P_HUM);
                            shelterCheck(i);
                            return;
                        }
                    }
                }
                move(i, fx0, fy0, Rules.PANIC_SPEED, P_HUM);
                shelterCheck(i);
                return;
            }
            case S_WARY: {
                if (tm[i] <= 0) {
                    st[i] = S_CALM;
                    fl[i] &= ~F_WINDED;
                    break;
                }
                // a lane they stand in leads them on (and through a gate near its end)
                int lg = gd[i];
                if (lg != 0 && (lg < G_RALLY || lg >= G_GATE)) {
                    if (guide(i, c, lg)) {
                        shelterCheck(i);
                        return;
                    }
                    gd[i] = 0;
                }
                move(i, ax[i], ay[i], (fl[i] & F_WINDED) != 0 ? Rules.WINDED_SPEED : Rules.WARY_SPEED, P_HUM);
                shelterCheck(i);
                return;
            }
            default:
        }
        // calm (or guided)
        int gid = gd[i];
        if (gid != 0) {
            if (guide(i, c, gid)) {
                shelterCheck(i);
                return;
            }
            gd[i] = 0;
            st[i] = S_CALM;
        }
        // mill near home
        if ((i + tick) % 60 == 0) {
            int door = town.bDoor[grp[i]];
            float hx = door >= 0 ? (door % W + 0.5f) * Town.CELL : x[i], hy = door >= 0 ? (door / W + 0.5f) * Town.CELL : y[i];
            ax[i] = hx + rng.signed() * 20 - x[i];
            ay[i] = hy + rng.signed() * 20 - y[i];
        }
        if ((i + tick) % 2 == 0) move(i, ax[i], ay[i], Rules.MILL_SPEED, P_HUM);
    }

    /** Follows a guide (lane, rally point, loudspeaker, a gate close by); false when it no longer leads anywhere. */
    private boolean guide(int i, int c, int gid) {
        if (gid >= G_GATE) {
            int nc = down(gate.d, c, P_HUM, false);
            if (nc < 0) return false;
            toward(i, nc, Rules.CALM_SPEED, P_HUM);
            return true;
        }
        if (gid >= G_SPEAKER) {
            int k = gid - G_SPEAKER;
            if (k >= SPK || !spWorks[k]) return false;
            boolean byGate = gate.d[c] != Field.INF;
            int nc = byGate ? down(gate.d, c, P_HUM, false) : downCrop(speakF[k], c);
            if (nc < 0) return byGate;
            toward(i, nc, Rules.GUIDE_SPEED, P_HUM);
            return true;
        }
        if (gid >= G_RALLY) {
            int k = gid - G_RALLY;
            float[] r = plan.rallies.get(k);
            float dx = x[i] - r[0], dy = y[i] - r[1];
            if (dx * dx + dy * dy <= (r[2] / 3) * (r[2] / 3)) {
                // at the middle: a gate close by takes them in
                if (gate.d[c] != Field.INF && gate.d[c] * Town.CELL <= Rules.GATE_WALK_IN) {
                    gd[i] = G_GATE;
                    return true;
                }
                if ((i + tick) % 50 == 0) {
                    ax[i] = rng.signed();
                    ay[i] = rng.signed();
                }
                move(i, ax[i], ay[i], Rules.MILL_SPEED * 0.5f, P_HUM);
                return true;
            }
            // gates on the way
            if (gate.d[c] != Field.INF && gate.d[c] * Town.CELL <= Rules.GATE_WALK_IN) {
                gd[i] = G_GATE;
                return true;
            }
            int nc = downCrop(rallyF[k], c);
            if (nc < 0) return false;
            toward(i, nc, Rules.GUIDE_SPEED * 0.8f, P_HUM);
            return true;
        }
        int k = gid - G_LANE;
        float[] l = plan.lanes.get(k);
        float dx = x[i] - l[2], dy = y[i] - l[3];
        if (dx * dx + dy * dy <= 12 * 12) {
            // the end: on to the next lane, or a gate close by, or stop here
            for (int j = 0; j < laneF.length; j++)
                if (j != k && inLane(j, x[i], y[i])) {
                    gd[i] = G_LANE + j;
                    return true;
                }
            if (gate.d[c] != Field.INF && gate.d[c] * Town.CELL <= Rules.GATE_WALK_IN * 1.5f) {
                gd[i] = G_GATE;
                return true;
            }
            return false;
        }
        int nc = downCrop(laneF[k], c);
        if (nc < 0) return false;
        toward(i, nc, Rules.GUIDE_SPEED, P_HUM);
        return true;
    }

    /** The first lane a point stands in, or -1. */
    private int laneAt(float px, float py) {
        for (int k = 0; k < laneF.length; k++) if (inLane(k, px, py)) return k;
        return -1;
    }

    boolean inLane(int k, float px, float py) {
        float[] l = plan.lanes.get(k);
        float dx = l[2] - l[0], dy = l[3] - l[1];
        float len2 = dx * dx + dy * dy;
        if (len2 < 1) return false;
        float t = ((px - l[0]) * dx + (py - l[1]) * dy) / len2;
        if (t < 0 || t > 1) return false;
        float qx = l[0] + dx * t - px, qy = l[1] + dy * t - py;
        return qx * qx + qy * qy <= l[4] * l[4] / 4;
    }

    /** Has a person outside stepped into an intact haven's interior? */
    private void shelterCheck(int i) {
        int c = cellOf(x[i], y[i]);
        int q = lay.plotOfCell(c);
        if (lay.havenAt[q] == 0 || lay.wallAt[q] != 0) return;
        int h = shelterOf(c);
        if (h < 0) return;
        st[i] = S_SHELTER;
        hv[i] = (short) (h + 1);
        gd[i] = 0;
        ax[i] = rng.signed();
        ay[i] = rng.signed();
    }

    /** A civilian looks around: zombies, fire, gunfire; and, if calm, what might guide them. */
    private void look(int i, int c) {
        byte s = st[i];
        int z = nearestZombie(x[i], y[i], Rules.WARY_SIGHT);
        if (z >= 0 && s != S_SHELTER) {
            float d2 = found2;
            float dx = x[i] - x[z], dy = y[i] - y[z];
            // away from it, zig-zagging a little
            float j = rng.signed() * Rules.ZIGZAG;
            ax[i] = dx - dy * j;
            ay[i] = dy + dx * j;
            gd[i] = 0;
            boolean winded = (fl[i] & F_WINDED) != 0;
            if (s == S_PANIC || winded) {
                // a panicked run lasts its time; a winded person can only walk away
            } else if (d2 <= Rules.PANIC_SIGHT * Rules.PANIC_SIGHT) {
                st[i] = S_PANIC;
                tm[i] = Rules.secs(Rules.PANIC_SECONDS);
            } else {
                st[i] = S_WARY;
                tm[i] = Rules.secs(4);
                // calm and wary people standing in a lane walk along it [R]
                int k = laneAt(x[i], y[i]);
                if (k >= 0) gd[i] = G_LANE + k;
            }
            return;
        }
        if (z >= 0 && s == S_SHELTER) {
            // zombies inside the haven (a breach next door): run from them inside
            float dx = x[i] - x[z], dy = y[i] - y[z];
            if (found2 < 15 * 15) {
                ax[i] = dx;
                ay[i] = dy;
            }
            return;
        }
        if (s == S_SHELTER) return;
        // fire
        for (int f = 0; f < fiN; f++) {
            float dx = x[i] - fiX[f], dy = y[i] - fiY[f], r = fiR[f] + 25;
            if (dx * dx + dy * dy < r * r) {
                st[i] = S_PANIC;
                tm[i] = Rules.secs(Rules.PANIC_SECONDS);
                ax[i] = dx;
                ay[i] = dy;
                gd[i] = 0;
                return;
            }
        }
        // gunfire
        int cb = Math.min(CH - 1, (int) (y[i] / COARSE)) * CW + Math.min(CW - 1, (int) (x[i] / COARSE));
        if (tick - noiseTick[cb] < 10 && s != S_PANIC) {
            float dx = x[i] - noiseX[cb], dy = y[i] - noiseY[cb];
            if (dx * dx + dy * dy < Rules.GUNFIRE_HEARD * Rules.GUNFIRE_HEARD) {
                if (s == S_CALM || s == S_GUIDED) {
                    st[i] = S_WARY;
                    tm[i] = Rules.secs(3);
                    ax[i] = dx;
                    ay[i] = dy;
                    int k = laneAt(x[i], y[i]);
                    gd[i] = k >= 0 ? G_LANE + k : 0;
                    return;
                }
            }
        }
        if (s == S_WARY) {
            // wary people follow a lane they stand in too (not rally points or loudspeakers: those are for the calm)
            if (gd[i] == 0) {
                int k = laneAt(x[i], y[i]);
                if (k >= 0) gd[i] = G_LANE + k;
            }
            return;
        }
        if (s != S_CALM && s != S_GUIDED) return;
        if (gd[i] != 0 && gd[i] < G_GATE) return;
        // guides: a lane they stand in, a rally point, a loudspeaker, a gate close by
        int lane = laneAt(x[i], y[i]);
        if (lane >= 0) {
            gd[i] = G_LANE + lane;
            st[i] = S_GUIDED;
            return;
        }
        for (int k = 0; k < rallyF.length; k++) {
            float[] r = plan.rallies.get(k);
            float dx = x[i] - r[0], dy = y[i] - r[1];
            if (dx * dx + dy * dy <= r[2] * r[2]) {
                gd[i] = G_RALLY + k;
                st[i] = S_GUIDED;
                return;
            }
        }
        for (int k = 0; k < SPK; k++) {
            if (!spWorks[k]) continue;
            int b = spB[k];
            float dx = x[i] - town.bCx[b], dy = y[i] - town.bCy[b];
            if (dx * dx + dy * dy <= Rules.SPEAKER_RADIUS * Rules.SPEAKER_RADIUS) {
                gd[i] = G_SPEAKER + k;
                st[i] = S_GUIDED;
                return;
            }
        }
        char gv = gate.d[c];
        if (gv != Field.INF && gv * Town.CELL <= Rules.GATE_WALK_IN) {
            gd[i] = G_GATE;
            st[i] = S_GUIDED;
        }
    }

    private void officer(int i) {
        int gId = grp[i];
        if (cd[i] > 0) cd[i]--;
        // precinct officers see and shoot farther than troopers and militia (the reference's police: ~120 m)
        float range = st[i] == R_POLICE ? Rules.POLICE_RANGE : Rules.OFFICER_RANGE;
        int z = -1;
        if ((i + tick) % 3 == 0 || tg[i] >= 0) {
            z = tg[i];
            if (z < 0 || kind[z] != K_ZOMBIE || d2(x[z], y[z], x[i], y[i]) > range * range)
                z = nearestZombie(x[i], y[i], range);
            tg[i] = z;
        }
        if (z >= 0 && cd[i] == 0) {
            cd[i] = Rules.secs(Rules.OFFICER_EVERY);
            fx(FX_SHOT, x[i], y[i], x[z], y[z]);
            noise(x[i], y[i]);
            hurt(z, Rules.OFFICER_DMG, false, SRC_GROUP + gId);
        }
        boolean pursue = gStance[gId] == 1;
        if (z >= 0) {
            float d2 = d2(x[z], y[z], x[i], y[i]);
            if (d2 < Rules.KITE * Rules.KITE) {
                move(i, x[i] - x[z], y[i] - y[z], Rules.OFFICER_SPEED, P_HUM);
                return;
            }
            if (!pursue) return;
        }
        if (pursue) {
            int c = cellOf(x[i], y[i]);
            int nc = down(hunt.d, c, P_HUM, false);
            if (nc >= 0 && z < 0) toward(i, nc, Rules.OFFICER_SPEED, P_HUM);
            return;
        }
        // guard: stay near the post
        float dx = ax[i] - x[i], dy = ay[i] - y[i];
        if (ax[i] == 0 && ay[i] == 0) {
            ax[i] = x[i];
            ay[i] = y[i];
            return;
        }
        if (dx * dx + dy * dy > Rules.GUARD_LEASH * Rules.GUARD_LEASH) move(i, dx, dy, Rules.OFFICER_SPEED, P_HUM);
    }

    static float d2(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return dx * dx + dy * dy;
    }

    // ------------------------------------------------------------------ damage

    /** Hurts zombie i; true if it died. */
    private boolean hurt(int i, float d, boolean fire, int src) {
        if (kind[i] != K_ZOMBIE) return false;
        byte m = st[i];
        if (m == Rules.PLATED && !fire) d = Math.max(0, d - Rules.PLATE);
        dmg[i] += d;
        float max = m == Rules.MUT_NONE ? hp : Rules.mutantHp(hp);
        if (dmg[i] >= max) {
            kill(i, src);
            return true;
        }
        return false;
    }

    private void kill(int i, int src) {
        fx(FX_DEATH, x[i], y[i], 0, st[i]);
        release(i, K_DEAD);
        kills++;
        activity();
        credit(src);
    }

    private void credit(int src) {
        if (src < 0) return;
        if (src < U) uKills[src]++;
        else if (src < SRC_HZ) abKills[src - SRC_AB]++;
        else if (src < SRC_GROUP) hzKills[src - SRC_HZ]++;
        else if (src < SRC_FUEL) gKills[src - SRC_GROUP]++;
    }

    private void activity() {
        // a broken horde: what its stragglers do no longer holds the countdown off
        if (brokenHorde()) return;
        if (countdown >= 0) event(E_COUNTDOWN_OFF, 0);
        quietFor = 0;
        countdown = -1;
    }

    /**
     * A person (civilian or officer) takes d damage; at {@link Rules#HUMAN_HP} in all they die. Blasts and fire both
     * add up [O, 3.1: blasts used to kill only with one hit of 20 or more and left no harm otherwise, so a 10-damage
     * mortar shell or rocket never hurt anyone even on Brutal, where the design says they hit people].
     */
    private void hurtPerson(int j, float d) {
        dmg[j] += d;
        if (dmg[j] < Rules.HUMAN_HP) return;
        if (kind[j] == K_OFFICER) {
            int gId = grp[j];
            if (gId >= 0 && gId < GROUPS) gAlive[gId]--;
        } else killedByUs++;
        dead++;
        fx(FX_DEATH, x[j], y[j], 0, 9);
        release(j, K_DEAD);
    }

    /**
     * A blast: zombies take dmg falling to 30% at the edge; with HIT_PEOPLE people too; with HIT_WALLS barricades
     * (wallDmg); with HIT_STRUCT bridges (bridgeDmg) and fuel stores. Oil slicks in it catch fire.
     */
    void blast(float bx, float by, float r, float dmgC, int flags, int src, float bridgeDmg, float wallDmg) {
        fx(FX_BLAST, bx, by, r, flags);
        boolean fire = (flags & FIRE) != 0;
        int x0 = Math.max(0, (int) ((bx - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((bx + r) / BUCKET));
        int y0 = Math.max(0, (int) ((by - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((by + r) / BUCKET));
        float r2 = r * r;
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++) {
                int b = yy * BW + xx;
                for (int j = zHead[b]; j >= 0; ) {
                    int nx = zNext[j];
                    if (kind[j] == K_ZOMBIE) {
                        float d2 = d2(x[j], y[j], bx, by);
                        if (d2 <= r2) hurt(j, dmgC * falloff(d2, r), fire, src);
                    }
                    j = nx;
                }
                if ((flags & HIT_PEOPLE) != 0)
                    for (int j = hHead[b]; j >= 0; j = hNext[j]) {
                        if (kind[j] != K_CIV && kind[j] != K_OFFICER) continue;
                        float d2 = d2(x[j], y[j], bx, by);
                        if (d2 > r2) continue;
                        hurtPerson(j, dmgC * falloff(d2, r));
                    }
            }
        // turning people are hit too
        if ((flags & HIT_PEOPLE) != 0)
            for (int j = 0; j < n; j++)
                if (kind[j] == K_TURNING && d2(x[j], y[j], bx, by) <= r2) {
                    dead++;
                    release(j, K_DEAD);
                }
        if ((flags & HIT_WALLS) != 0 && wallDmg > 0) {
            int q0x = Math.max(0, (int) ((bx - r) / Rules.PLOT)), q1x = Math.min(PW - 1, (int) ((bx + r) / Rules.PLOT));
            int q0y = Math.max(0, (int) ((by - r) / Rules.PLOT)), q1y = Math.min(PH - 1, (int) ((by + r) / Rules.PLOT));
            for (int qy = q0y; qy <= q1y; qy++)
                for (int qx = q0x; qx <= q1x; qx++) {
                    int w = lay.wallAt[qy * PW + qx] - 1;
                    if (w < 0) continue;
                    float d2 = d2((qx + 0.5f) * Rules.PLOT, (qy + 0.5f) * Rules.PLOT, bx, by);
                    if (d2 <= r2) damageWall(w, wallDmg * falloff(d2, r));
                }
        }
        if ((flags & HIT_STRUCT) != 0) {
            if (bridgeDmg > 0)
                for (int b = 1; b <= town.bridges; b++) {
                    if (bridgeDown[b]) continue;
                    float dx = town.bridgeX[b] - bx, dy = town.bridgeY[b] - by;
                    if (dx * dx + dy * dy > (r + 200) * (r + 200)) continue;
                    float best = Float.MAX_VALUE;
                    for (int c : town.bridgeCells[b]) {
                        float d2 = d2((c % W + 0.5f) * Town.CELL, (c / W + 0.5f) * Town.CELL, bx, by);
                        if (d2 < best) best = d2;
                    }
                    if (best <= r2) damageBridge(b, bridgeDmg * falloff(best, r));
                }
            for (int b = 0; b < town.bN; b++) {
                if (town.bClass[b] != Rules.CL_FUEL || fuelGone[b] || bDown[b]) continue;
                float d2 = d2(town.bCx[b], town.bCy[b], bx, by);
                if (d2 <= (r + 6) * (r + 6)) {
                    fuelGone[b] = true;
                    event(E_FUEL, b);
                    shell(town.bCx[b], town.bCy[b], town.bCx[b], town.bCy[b], 3, Rules.fuelRadius(town.bArea[b]), 300,
                            HIT_PEOPLE | HIT_WALLS | HIT_STRUCT | FIRE, SRC_FUEL);
                }
            }
        }
        for (int h = 0; h < HZ; h++) {
            if (hzKind[h] != Rules.OIL || hzState[h] != 0) continue;
            if (d2(hzX[h], hzY[h], bx, by) <= (r + 4) * (r + 4)) igniteOil(h);
        }
    }

    private static float falloff(float d2, float r) {
        float d = (float) Math.sqrt(d2);
        return 1 - 0.7f * Math.min(1, d / Math.max(1, r));
    }

    private void damageBridge(int b, float d) {
        if (bridgeDown[b]) return;
        bridgeHp[b] -= d;
        if (bridgeHp[b] > 0) return;
        bridgeHp[b] = 0;
        bridgeDown[b] = true;
        event(E_BRIDGE_DOWN, b);
        for (int c : town.bridgeCells[b]) {
            g[c] = Town.WATER;
            passAt(c);
        }
        // everyone on it drowns (divers swim)
        for (int i = 0; i < n; i++) {
            byte k = kind[i];
            if (k != K_CIV && k != K_ZOMBIE && k != K_OFFICER && k != K_TURNING) continue;
            int c = cellOf(x[i], y[i]);
            if (town.bridgeId[c] != b) continue;
            if (k == K_ZOMBIE && st[i] == Rules.DIVER) continue;
            fx(FX_SPLASH, x[i], y[i], 0, 0);
            if (k == K_ZOMBIE) {
                release(i, K_DEAD);
                kills++;
            } else {
                if (k == K_OFFICER) {
                    int gId = grp[i];
                    if (gId >= 0 && gId < GROUPS) gAlive[gId]--;
                } else if (k == K_CIV) killedByUs++;
                dead++;
                release(i, K_DEAD);
            }
        }
        passChanged();
    }

    // ------------------------------------------------------------------ shells and fires

    private void shell(float fromX, float fromY, float tx, float ty, int ticks, float r, float d, int flags, int src) {
        if (shN >= SHELLS) return;
        int k = shN++;
        shFromX[k] = fromX;
        shFromY[k] = fromY;
        shX[k] = tx;
        shY[k] = ty;
        shT[k] = ticks;
        shT0[k] = ticks;
        shR[k] = r;
        shDmg[k] = d;
        shFlags[k] = flags;
        shSrc[k] = src;
    }

    /** Which blasts self-aimed weapons may also do: on Brutal, people and barricades. */
    int selfFlags() {
        return sc.difficulty == Rules.BRUTAL ? HIT_PEOPLE | HIT_WALLS : 0;
    }

    private void shells() {
        for (int k = 0; k < shN; ) {
            if (--shT[k] > 0) {
                k++;
                continue;
            }
            float bx = shX[k], by = shY[k], r = shR[k], d = shDmg[k];
            int flags = shFlags[k], src = shSrc[k];
            // remove first (a blast may add shells)
            shN--;
            if (k != shN) {
                shX[k] = shX[shN];
                shY[k] = shY[shN];
                shT[k] = shT[shN];
                shT0[k] = shT0[shN];
                shR[k] = shR[shN];
                shDmg[k] = shDmg[shN];
                shFlags[k] = shFlags[shN];
                shSrc[k] = shSrc[shN];
                shFromX[k] = shFromX[shN];
                shFromY[k] = shFromY[shN];
            }
            float bridge = (flags & HIT_STRUCT) != 0 ? d * 4 : 0;
            if (src == SRC_FUEL) bridge = 600;
            if (src >= SRC_AB && src < SRC_HZ) {
                int ab = src - SRC_AB;
                if (ab == Rules.AB_BOMB || ab == Rules.AB_PINPOINT) bridge = d * 5;
            }
            blast(bx, by, r, d, flags, src, bridge, d);
            if (src == SRC_FUEL) fire(bx, by, r * 0.6f, 15, 6, HIT_PEOPLE | FIRE, SRC_FUEL);
        }
    }

    private void fire(float fx0, float fy0, float r, float secs, float dps, int flags, int src) {
        if (fiN >= FIRES) return;
        int k = fiN++;
        fiX[k] = fx0;
        fiY[k] = fy0;
        fiR[k] = r;
        fiT[k] = Rules.secs(secs);
        fiDps[k] = dps;
        fiFlags[k] = flags;
        fiSrc[k] = src;
    }

    private void fires() {
        for (int k = 0; k < fiN; ) {
            if (--fiT[k] <= 0) {
                fiN--;
                if (k != fiN) {
                    fiX[k] = fiX[fiN];
                    fiY[k] = fiY[fiN];
                    fiR[k] = fiR[fiN];
                    fiT[k] = fiT[fiN];
                    fiDps[k] = fiDps[fiN];
                    fiFlags[k] = fiFlags[fiN];
                    fiSrc[k] = fiSrc[fiN];
                }
                continue;
            }
            if ((tick + k) % 5 == 0) {
                // fire damage every half second
                float r = fiR[k], bx = fiX[k], by = fiY[k], d = fiDps[k] * 0.5f;
                int x0 = Math.max(0, (int) ((bx - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((bx + r) / BUCKET));
                int y0 = Math.max(0, (int) ((by - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((by + r) / BUCKET));
                for (int yy = y0; yy <= y1; yy++)
                    for (int xx = x0; xx <= x1; xx++) {
                        int b = yy * BW + xx;
                        for (int j = zHead[b]; j >= 0; ) {
                            int nx = zNext[j];
                            if (kind[j] == K_ZOMBIE && d2(x[j], y[j], bx, by) <= r * r) hurt(j, d, true, fiSrc[k]);
                            j = nx;
                        }
                        if ((fiFlags[k] & HIT_PEOPLE) != 0)
                            for (int j = hHead[b]; j >= 0; j = hNext[j]) {
                                if (kind[j] != K_CIV && kind[j] != K_OFFICER) continue;
                                if (d2(x[j], y[j], bx, by) > r * r) continue;
                                hurtPerson(j, d);
                            }
                    }
            }
            k++;
        }
    }

    // ------------------------------------------------------------------ hazards

    private void hazards() {
        for (int h = 0; h < HZ; h++) {
            int k = hzKind[h];
            if (k == Rules.MINE) {
                if (hzState[h] == 0) {
                    if (nearestZombie(hzX[h], hzY[h], Rules.MINE_TRIGGER) >= 0) {
                        hzState[h] = 1;
                        hzT[h] = Rules.secs(Rules.MINE_FUSE);
                    }
                } else if (hzState[h] == 1 && --hzT[h] <= 0) {
                    hzState[h] = 2;
                    blast(hzX[h], hzY[h], Rules.MINE_BLAST, Rules.MINE_DMG, selfFlags() | HIT_STRUCT, SRC_HZ + h,
                            Rules.MINE_BRIDGE, Rules.MINE_DMG);
                }
            } else if (k == Rules.OIL) {
                if (hzState[h] == 0) {
                    if (nearestZombie(hzX[h], hzY[h], 4) >= 0) igniteOil(h);
                } else if (hzState[h] == 1 && --hzT[h] <= 0) hzState[h] = 2;
            }
        }
    }

    private void igniteOil(int h) {
        hzState[h] = 1;
        hzT[h] = Rules.secs(Rules.OIL_BURN);
        fire(hzX[h], hzY[h], Rules.OIL_RADIUS, Rules.OIL_BURN, Rules.OIL_DPS, selfFlags() & HIT_PEOPLE | FIRE, SRC_HZ + h);
    }

    // ------------------------------------------------------------------ units on buildings

    private void units() {
        for (int u = 0; u < U; u++) {
            if (uGone[u]) continue;
            if (uDelay[u] > 0) {
                uDelay[u]--;
                continue;
            }
            int k = uKind[u];
            if (uReloadT[u] > 0) {
                if (--uReloadT[u] == 0) uMag[u] = uMagMax[u];
                continue;
            }
            if (uMag[u] <= 0) {
                if (k == Rules.AUTOGUN || k == Rules.LONGGUN || k == Rules.ROCKETS) {
                    if (k != Rules.AUTOGUN) {
                        // artillery: a reload between shots, always
                        uReloadT[u] = 1;
                    }
                    continue;
                }
                if (uReloads[u] == 0) continue;
                if (uReloads[u] > 0) uReloads[u]--;
                float t = Rules.reload(k, uLevel[u]);
                if (nearClass(uX[u], uY[u], Rules.CL_DEPOT, Rules.DEPOT_RADIUS)) t /= 2;
                uReloadT[u] = Math.max(1, Rules.secs(t));
                continue;
            }
            uCool[u] += uRate[u] * DT;
            if (uCool[u] < 1) continue;
            switch (k) {
                case Rules.RIFLEMEN:
                case Rules.AUTOGUN:
                    direct(u);
                    break;
                case Rules.MARKSMAN:
                    snipe(u);
                    break;
                default:
                    artillery(u);
            }
            if (uCool[u] > 1) uCool[u] = Math.min(uCool[u], 1.999f);
        }
    }

    private void direct(int u) {
        float r = uRange[u];
        int k = uKind[u];
        float d = Rules.damage(k, uLevel[u]);
        while (uCool[u] >= 1 && uMag[u] > 0) {
            int t = uTarget[u];
            if (t < 0 || kind[t] != K_ZOMBIE || d2(x[t], y[t], uX[u], uY[u]) > r * r) {
                t = nearestZombie(uX[u], uY[u], r);
                uTarget[u] = t;
            }
            if (t < 0) {
                uCool[u] = 1;
                return;
            }
            uCool[u] -= 1;
            uMag[u]--;
            if ((uMag[u] & (k == Rules.AUTOGUN ? 3 : 0)) == 0) fx(k == Rules.AUTOGUN ? FX_AUTO : FX_SHOT, uX[u], uY[u], x[t], y[t]);
            noise(uX[u], uY[u]);
            if (hurt(t, d, false, u)) uTarget[u] = -1;
            if (uMag[u] == 0 && k == Rules.AUTOGUN) event(E_DRY, u);
        }
    }

    private void snipe(int u) {
        float r = uRange[u];
        float d = Rules.damage(Rules.MARKSMAN, uLevel[u]);
        float cosHalf = COS_HALF;
        int t = uTarget[u];
        if (t < 0 || kind[t] != K_ZOMBIE || !inCone(u, x[t], y[t], r, cosHalf)) {
            // mutants first; then the nearest (or farthest)
            int best = -1;
            float bestD = uMode[u] == 1 ? -1 : Float.MAX_VALUE;
            boolean bestMut = false;
            int x0 = Math.max(0, (int) ((uX[u] - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((uX[u] + r) / BUCKET));
            int y0 = Math.max(0, (int) ((uY[u] - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((uY[u] + r) / BUCKET));
            for (int yy = y0; yy <= y1; yy++)
                for (int xx = x0; xx <= x1; xx++)
                    for (int j = zHead[yy * BW + xx]; j >= 0; j = zNext[j]) {
                        if (kind[j] != K_ZOMBIE || !inCone(u, x[j], y[j], r, cosHalf)) continue;
                        boolean mut = st[j] != Rules.MUT_NONE;
                        float dd = d2(x[j], y[j], uX[u], uY[u]);
                        boolean better = best < 0 || (mut && !bestMut)
                                || (mut == bestMut && (uMode[u] == 1 ? dd > bestD : dd < bestD));
                        if (better) {
                            best = j;
                            bestD = dd;
                            bestMut = mut;
                        }
                    }
            t = best;
            uTarget[u] = t;
        }
        if (t < 0) {
            uCool[u] = 1;
            return;
        }
        uCool[u] -= 1;
        uMag[u]--;
        fx(FX_SNIPE, uX[u], uY[u], x[t], y[t]);
        if (hurt(t, d, false, u)) uTarget[u] = -1;
    }

    static final float COS_HALF = (float) StrictMath.cos(Rules.MARKSMAN_CONE / 2);

    private boolean inCone(int u, float px, float py, float r, float cosHalf) {
        float dx = px - uX[u], dy = py - uY[u], d2 = dx * dx + dy * dy;
        if (d2 > r * r) return false;
        if (d2 < 1) return true;
        float dot = dx * uAimX[u] + dy * uAimY[u];
        return dot >= cosHalf * (float) Math.sqrt(d2);
    }

    private void artillery(int u) {
        int k = uKind[u];
        if (densest(uX[u], uY[u], uMinR[u], uRange[u]) < 0) {
            uCool[u] = 1;
            return;
        }
        uCool[u] -= 1;
        float tx = denseX, ty = denseY;
        float d = Rules.damage(k, uLevel[u]), r = Rules.blast(k);
        int flags = selfFlags() | (k == Rules.LONGGUN ? HIT_STRUCT : 0);
        int flight = Rules.secs(Rules.SHELL_FLIGHT);
        fx(FX_LAUNCH, uX[u], uY[u], tx, ty);
        if (k == Rules.ROCKETS) {
            for (int s = 0; s < Rules.ROCKET_SALVO; s++) {
                float ang = rng.nextFloat() * 6.2831855f;
                float rr = (float) Math.sqrt(rng.nextFloat()) * Rules.ROCKET_SPREAD;
                shell(uX[u], uY[u], tx + rr * (float) StrictMath.cos(ang), ty + rr * (float) StrictMath.sin(ang),
                        flight + s, r, d, flags, u);
            }
            uMag[u] = 0;
        } else {
            shell(uX[u], uY[u], tx, ty, flight, r, d, flags, u);
            uMag[u]--;
        }
        if (k != Rules.MORTAR) uMag[u] = 0;
        if (uMag[u] == 0) {
            if (k == Rules.MORTAR) {
                float t = Rules.reload(k, uLevel[u]);
                if (nearClass(uX[u], uY[u], Rules.CL_DEPOT, Rules.DEPOT_RADIUS)) t /= 2;
                if (uReloads[u] != 0) {
                    if (uReloads[u] > 0) uReloads[u]--;
                    uReloadT[u] = Rules.secs(t);
                }
            } else {
                float t = 1 / uRate[u];
                if (nearClass(uX[u], uY[u], Rules.CL_DEPOT, Rules.DEPOT_RADIUS)) t /= 2;
                uReloadT[u] = Math.max(1, Rules.secs(t));
                uCool[u] = 1;
            }
        }
    }

    private void noise(float px, float py) {
        int cb = Math.min(CH - 1, (int) (py / COARSE)) * CW + Math.min(CW - 1, (int) (px / COARSE));
        noiseTick[cb] = tick;
        noiseX[cb] = px;
        noiseY[cb] = py;
    }

    // ------------------------------------------------------------------ arrivals (abilities)

    private void arrivals() {
        for (int k = 0; k < evN; ) {
            if (evAt[k] > tick) {
                k++;
                continue;
            }
            int a = evA[k];
            boolean done = true;
            switch (a) {
                case Rules.AB_DROP: {
                    // two troopers a second over 10 s
                    int grpId = evArg[k];
                    for (int s = 0; s < 1 && evLeft[k] > 0; s++) {
                        float ang = rng.nextFloat() * 6.2831855f, rr = (float) Math.sqrt(rng.nextFloat()) * Rules.DROP_RADIUS;
                        int c = standNear(cellOf(evX0[k] + rr * (float) StrictMath.cos(ang), evY0[k] + rr * (float) StrictMath.sin(ang)));
                        evLeft[k]--;
                        if (c < 0) continue;
                        int i = spawn();
                        if (i < 0) break;
                        kind[i] = K_OFFICER;
                        st[i] = R_TROOPER;
                        grp[i] = grpId;
                        place(i, c);
                        ax[i] = x[i];
                        ay[i] = y[i];
                        gAlive[grpId]++;
                        medic(i);
                    }
                    if (evLeft[k] == Rules.DROP_TROOPERS - 1) event(E_LANDED, grpId);
                    if (evLeft[k] > 0) {
                        evAt[k] = tick + 5;
                        done = false;
                    }
                    break;
                }
                case Rules.AB_BOMB: {
                    int b = Rules.BOMBS - evLeft[k];
                    float t = Rules.BOMBS == 1 ? 0.5f : b / (float) (Rules.BOMBS - 1);
                    float bx = evX0[k] + (evX1[k] - evX0[k]) * t, by = evY0[k] + (evY1[k] - evY0[k]) * t;
                    blast(bx, by, Rules.BOMB_BLAST, Rules.BOMB_DMG, HIT_PEOPLE | HIT_WALLS | HIT_STRUCT, SRC_AB + a,
                            Rules.BOMB_DMG * 5, Rules.BOMB_DMG);
                    if (--evLeft[k] > 0) {
                        evAt[k] = tick + 3;
                        done = false;
                    }
                    event(E_STRIKE, a);
                    break;
                }
                case Rules.AB_PINPOINT:
                    blast(evX0[k], evY0[k], Rules.PIN_BLAST, Rules.PIN_DMG, HIT_PEOPLE | HIT_WALLS | HIT_STRUCT, SRC_AB + a,
                            Rules.PIN_DMG * 5, Rules.PIN_DMG);
                    event(E_STRIKE, a);
                    break;
                case Rules.AB_FIRE:
                    fire(evX0[k], evY0[k], Rules.FIRE_RADIUS, Rules.FIRE_SECONDS, Rules.FIRE_DPS, HIT_PEOPLE | FIRE, SRC_AB + a);
                    fx(FX_BLAST, evX0[k], evY0[k], Rules.FIRE_RADIUS, FIRE);
                    event(E_STRIKE, a);
                    break;
                case Rules.AB_DEMOLISH:
                    demolish(evArg[k]);
                    break;
                case Rules.AB_GUNCOPTER:
                case Rules.AB_LIFTCOPTER:
                case Rules.AB_GUNSHIP:
                    launch(a, evX0[k], evY0[k]);
                    break;
                default:
            }
            if (done) {
                evN--;
                if (k != evN) {
                    evA[k] = evA[evN];
                    evAt[k] = evAt[evN];
                    evX0[k] = evX0[evN];
                    evY0[k] = evY0[evN];
                    evX1[k] = evX1[evN];
                    evY1[k] = evY1[evN];
                    evArg[k] = evArg[evN];
                    evLeft[k] = evLeft[evN];
                }
            } else k++;
        }
    }

    private void demolish(int b) {
        if (bDown[b]) return;
        bDown[b] = true;
        event(E_DEMOLISHED, b);
        for (int u = 0; u < U; u++) if (uB[u] == b) uGone[u] = true;
        float r = (float) Math.sqrt(Math.max(16, town.bArea[b]) / Math.PI);
        blast(town.bCx[b], town.bCy[b], r + 6, 400, HIT_PEOPLE | HIT_WALLS, SRC_AB + Rules.AB_DEMOLISH, 0, 400);
        // the rubble lands on bridges close by
        float reach = r + Rules.DEMOLISH_REACH;
        for (int br = 1; br <= town.bridges; br++) {
            if (bridgeDown[br]) continue;
            for (int c : town.bridgeCells[br]) {
                if (d2((c % W + 0.5f) * Town.CELL, (c / W + 0.5f) * Town.CELL, town.bCx[b], town.bCy[b]) <= reach * reach) {
                    damageBridge(br, Rules.DEMOLISH_BRIDGE);
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ aircraft

    private void launch(int a, float tx, float ty) {
        int v = -1;
        for (int k = 0; k < MAX_VEH; k++) if (vType[k] == V_NONE) { v = k; break; }
        if (v < 0) return;
        vType[v] = a == Rules.AB_GUNCOPTER ? V_GUNCOPTER : a == Rules.AB_LIFTCOPTER ? V_LIFT : V_GUNSHIP;
        // they come in from the nearest edge
        float s = W * Town.CELL;
        float ex = tx < s - tx ? -20 : s + 20;
        vX[v] = vOx[v] = ex;
        vY[v] = vOy[v] = ty;
        vState[v] = 0;
        vT[v] = 0;
        vAmmo[v] = Rules.GUNCOPTER_ROUNDS;
        vLoad[v] = 0;
        vCx[v] = tx;
        vCy[v] = ty;
        vTx[v] = tx;
        vTy[v] = ty;
    }

    private boolean fly(int v, float tx, float ty, float speed) {
        float dx = tx - vX[v], dy = ty - vY[v], d = (float) Math.sqrt(dx * dx + dy * dy);
        float s = speed * DT;
        if (d <= s) {
            vX[v] = tx;
            vY[v] = ty;
            return true;
        }
        vX[v] += dx / d * s;
        vY[v] += dy / d * s;
        return false;
    }

    private void aircraft() {
        for (int v = 0; v < MAX_VEH; v++) {
            switch (vType[v]) {
                case V_GUNCOPTER: gunCopter(v); break;
                case V_LIFT: liftCopter(v); break;
                case V_GUNSHIP: gunship(v); break;
                default:
            }
        }
    }

    private void gunCopter(int v) {
        int ab = SRC_AB + Rules.AB_GUNCOPTER;
        if (vState[v] == 0) {
            // hunt the biggest crowd
            if (vT[v] <= 0) {
                if (densest(vX[v], vY[v], 0, 100000) >= 0) {
                    vTx[v] = denseX;
                    vTy[v] = denseY;
                }
                vT[v] = 20;
            }
            vT[v]--;
            fly(v, vTx[v], vTy[v], Rules.GUNCOPTER_SPEED);
            if ((tick + v) % 2 == 0) {
                int z = nearestZombie(vX[v], vY[v], Rules.GUNCOPTER_RANGE);
                if (z >= 0) {
                    vAmmo[v] -= 2;
                    fx(FX_CHOPPER, vX[v], vY[v], x[z], y[z]);
                    if (st[z] == Rules.PLATED) {
                        kill(z, ab);
                        vKills[v]++;
                    } else if (hurt(z, 12, false, ab)) vKills[v]++;
                    // on Brutal its bursts hit the people round its target too (self-aimed: everything but the
                    // gunship hits people there)
                    if ((selfFlags() & HIT_PEOPLE) != 0) burstOnPeople(x[z], y[z], Rules.GUNCOPTER_SPLASH, 12);
                }
            }
            if (vAmmo[v] <= 0) {
                vState[v] = 1;
                vT[v] = Rules.secs(Rules.GUNCOPTER_AWAY);
            }
        } else {
            float s = W * Town.CELL;
            float ex = vX[v] < s - vX[v] ? -30 : s + 30;
            fly(v, ex, vY[v], Rules.GUNCOPTER_SPEED);
            if (--vT[v] <= 0) {
                vState[v] = 0;
                vAmmo[v] = Rules.GUNCOPTER_ROUNDS;
            }
        }
    }

    /**
     * A lift chopper: lands by the biggest group of people outside havens, takes up to 60, drops them in the nearest
     * intact haven, repeats. With no intact haven it doesn't take anyone; if the haven it is making for falls on the
     * way, it makes for the nearest other intact one, and with none left its people stay aboard [O, 3.1: they were
     * counted as saved wherever they were dropped, even with every haven fallen].
     */
    /** People (and the turning) within r of a point take d (a gun chopper's burst on Brutal). */
    private void burstOnPeople(float px, float py, float r, float d) {
        int x0 = Math.max(0, (int) ((px - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((px + r) / BUCKET));
        int y0 = Math.max(0, (int) ((py - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((py + r) / BUCKET));
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++)
                for (int j = hHead[yy * BW + xx]; j >= 0; j = hNext[j]) {
                    if (kind[j] != K_CIV && kind[j] != K_OFFICER) continue;
                    if (d2(x[j], y[j], px, py) <= r * r) hurtPerson(j, d);
                }
    }

    private void liftCopter(int v) {
        switch (vState[v]) {
            case 0: { // find the biggest group of people out in the open
                if (vT[v] > 0) {
                    vT[v]--;
                    return;
                }
                if (nearestIntactHaven(vX[v], vY[v]) < 0) {
                    vT[v] = 20;
                    return;
                }
                int best = -1, bestN = 0;
                for (int b = 0; b < BW * BH; b++) {
                    int c = 0;
                    for (int j = hHead[b]; j >= 0; j = hNext[j]) if (kind[j] == K_CIV && st[j] != S_SHELTER) c++;
                    if (c > bestN) {
                        bestN = c;
                        best = b;
                    }
                }
                if (best < 0) {
                    vT[v] = 20;
                    return;
                }
                vTx[v] = (best % BW + 0.5f) * BUCKET;
                vTy[v] = (best / BW + 0.5f) * BUCKET;
                vState[v] = 1;
                break;
            }
            case 1: // fly there
                if (fly(v, vTx[v], vTy[v], Rules.LIFT_SPEED)) {
                    vState[v] = 2;
                    vT[v] = 0;
                }
                break;
            case 2: { // board: ten a second, off when full or after 5 s with no one
                boolean boarded = false;
                int to = nearestIntactHaven(vX[v], vY[v]);
                if (to >= 0 && vLoad[v] < Rules.LIFT_SEATS) {
                    int j = -1;
                    float r = 30;
                    int x0 = Math.max(0, (int) ((vX[v] - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((vX[v] + r) / BUCKET));
                    int y0 = Math.max(0, (int) ((vY[v] - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((vY[v] + r) / BUCKET));
                    for (int yy = y0; yy <= y1 && j < 0; yy++)
                        for (int xx = x0; xx <= x1 && j < 0; xx++)
                            for (int q = hHead[yy * BW + xx]; q >= 0; q = hNext[q])
                                if (kind[q] == K_CIV && st[q] != S_SHELTER && d2(x[q], y[q], vX[v], vY[v]) <= r * r) {
                                    j = q;
                                    break;
                                }
                    if (j >= 0) {
                        // aboard: no longer on the ground (counted as alive, and saved if the battle ends now)
                        release(j, K_FREE);
                        vLoad[v]++;
                        boarded = true;
                    }
                }
                if (boarded) vT[v] = 0;
                else vT[v]++;
                if (vLoad[v] >= Rules.LIFT_SEATS || (vT[v] > Rules.secs(5) && vLoad[v] > 0) || vT[v] > Rules.secs(8) || to < 0) {
                    if (vLoad[v] == 0) {
                        vState[v] = 0;
                        vT[v] = 20;
                    } else {
                        vState[v] = 3;
                        makeFor(v, to);
                    }
                }
                break;
            }
            case 3: { // fly to the haven
                int h = vCarried[v];
                if (h < 0 || breached[h]) {
                    // it fell on the way: the nearest other intact haven, or hold on with the people aboard
                    h = nearestIntactHaven(vX[v], vY[v]);
                    makeFor(v, h);
                    if (h < 0) break;
                }
                if (fly(v, vTx[v], vTy[v], Rules.LIFT_SPEED)) {
                    for (int k = 0; k < vLoad[v]; k++) {
                        int c = cellNear(vX[v], vY[v], h);
                        int i = c >= 0 ? spawn() : -1;
                        if (i >= 0) {
                            kind[i] = K_CIV;
                            st[i] = S_SHELTER;
                            hv[i] = (short) (h + 1);
                            place(i, c);
                            grp[i] = 0;
                            continue;
                        }
                        // no room on the ground in an intact haven: flown out of town instead
                        evacuated++;
                    }
                    vLoad[v] = 0;
                    vState[v] = 0;
                    vT[v] = 10;
                }
                break;
            }
            default:
        }
    }

    /** The intact haven (with an interior) whose middle is nearest a point, or -1. */
    private int nearestIntactHaven(float px, float py) {
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int h = 0; h < lay.hN; h++) {
            if (breached[h] || lay.hInterior[h] == 0) continue;
            float d = d2(lay.hCx[h], lay.hCy[h], px, py);
            if (d < bd) {
                bd = d;
                best = h;
            }
        }
        return best;
    }

    /** A lift chopper makes for haven h (or, with h -1, hovers where it is with its people aboard). */
    private void makeFor(int v, int h) {
        vCarried[v] = h;
        if (h >= 0) {
            vTx[v] = lay.hCx[h];
            vTy[v] = lay.hCy[h];
        } else {
            vTx[v] = vX[v];
            vTy[v] = vY[v];
        }
    }

    /** People aboard lift choppers (alive; saved if the battle ends while they are aboard). */
    public int aboard() {
        int s = 0;
        for (int v = 0; v < MAX_VEH; v++) if (vType[v] == V_LIFT) s += vLoad[v];
        return s;
    }

    /** The battle is over: the people aboard lift choppers are out of town, saved. */
    private void landAboard() {
        for (int v = 0; v < MAX_VEH; v++)
            if (vType[v] == V_LIFT && vLoad[v] > 0) {
                evacuated += vLoad[v];
                vLoad[v] = 0;
                vState[v] = 0;
            }
    }


    /** An open interior cell of haven h near a point, or -1. */
    private int cellNear(float px, float py, int h) {
        int cx = (int) (px / Town.CELL), cy = (int) (py / Town.CELL);
        for (int r = 0; r <= 40; r++)
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int qx = cx + dx, qy = cy + dy;
                    if (qx < 0 || qy < 0 || qx >= W || qy >= H) continue;
                    int c = qy * W + qx;
                    if ((pass[c] & P_HUM) == 0) continue;
                    int q = lay.plotOfCell(c);
                    if (lay.wallAt[q] == 0 && lay.havenAt[q] - 1 == h) return c;
                }
        return -1;
    }

    private void gunship(int v) {
        int ab = SRC_AB + Rules.AB_GUNSHIP;
        // states: 0 coming in / on station, 1 away
        vT[v]++;
        if (vState[v] == 0) {
            float ang = vT[v] * 0.02f;
            float tx = vCx[v] + Rules.GUNSHIP_RADIUS * (float) StrictMath.cos(ang), ty = vCy[v] + Rules.GUNSHIP_RADIUS * (float) StrictMath.sin(ang);
            fly(v, tx, ty, 60);
            if (vT[v] % Rules.secs(Rules.GUNSHIP_BARRAGE_EVERY) == 0) {
                if (densest(vCx[v], vCy[v], 0, Rules.GUNSHIP_RADIUS) >= 0)
                    for (int m = 0; m < Rules.GUNSHIP_MISSILES; m++) {
                        float a2 = rng.nextFloat() * 6.2831855f, rr = (float) Math.sqrt(rng.nextFloat()) * 20;
                        shell(vX[v], vY[v], denseX + rr * (float) StrictMath.cos(a2), denseY + rr * (float) StrictMath.sin(a2), 8 + m,
                                Rules.GUNSHIP_MISSILE_BLAST, Rules.GUNSHIP_MISSILE_DMG, 0, ab);
                    }
            }
            if (vT[v] >= Rules.secs(Rules.GUNSHIP_ON)) {
                vState[v] = 1;
                vT[v] = 0;
            }
        } else {
            float s = W * Town.CELL;
            fly(v, vCx[v] < s / 2 ? -60 : s + 60, vCy[v], 60);
            if (vT[v] >= Rules.secs(Rules.GUNSHIP_OFF)) {
                vState[v] = 0;
                vT[v] = 0;
            }
        }
    }

    // ------------------------------------------------------------------ buildings at work

    private void buildings() {
        // precincts: an officer every 2 s, up to 30 each
        for (int p = 0; p < PC; p++) {
            int b = pcB[p];
            if (!works(b)) continue;
            if (++pcT[p] < Rules.secs(Rules.PRECINCT_EVERY)) continue;
            pcT[p] = 0;
            int gId = pcGroup[p];
            if (gAlive[gId] >= Rules.PRECINCT_CAP) continue;
            int h = lay.bFull[b];
            int door = cellInside(b, h);
            if (door < 0) continue;
            int i = spawn();
            if (i < 0) continue;
            kind[i] = K_OFFICER;
            st[i] = R_POLICE;
            grp[i] = gId;
            place(i, door);
            gAlive[gId]++;
            // a post somewhere in the haven
            int post = cellNear(lay.hCx[h] + rng.signed() * 60, lay.hCy[h] + rng.signed() * 60, h);
            if (post >= 0) {
                ax[i] = (post % W + 0.5f) * Town.CELL;
                ay[i] = (post / W + 0.5f) * Town.CELL;
            } else {
                ax[i] = x[i];
                ay[i] = y[i];
            }
            medic(i);
        }
        // airlifts: 5 a second within 200 m
        for (int b = 0; b < town.bN; b++) {
            if (town.bClass[b] != Rules.CL_AIRLIFT || !works(b)) continue;
            if ((tick + b) % 2 != 0) continue;
            float r = sc.stage >= Rules.STAGES ? Rules.AIRLIFT_RADIUS_BIG : Rules.AIRLIFT_RADIUS;
            int j = nearestCiv(town.bCx[b], town.bCy[b], r);
            if (j >= 0) {
                release(j, K_GONE);
                evacuated++;
            }
        }
        // workshops mend barricades
        if (tick % 5 == 0)
            for (int b = 0; b < town.bN; b++) {
                if (town.bClass[b] != Rules.CL_WORKSHOP || !works(b)) continue;
                float r = Rules.WORKSHOP_RADIUS;
                for (int w = 0; w < lay.wN; w++) {
                    if (wallHp[w] <= 0 || wallHp[w] >= wallMax[w]) continue;
                    int q = lay.wPlot[w];
                    if (d2((q % PW + 0.5f) * Rules.PLOT, (q / PW + 0.5f) * Rules.PLOT, town.bCx[b], town.bCy[b]) > r * r) continue;
                    wallHp[w] = Math.min(wallMax[w], wallHp[w] + Rules.WORKSHOP_HPS * 0.5f);
                }
            }
    }

    /** The nearest civilian within r who isn't sheltered (an airlift takes people from outside), or -1. */
    private int nearestCiv(float px, float py, float r) {
        int x0 = Math.max(0, (int) ((px - r) / BUCKET)), x1 = Math.min(BW - 1, (int) ((px + r) / BUCKET));
        int y0 = Math.max(0, (int) ((py - r) / BUCKET)), y1 = Math.min(BH - 1, (int) ((py + r) / BUCKET));
        int best = -1;
        float bd = r * r;
        for (int yy = y0; yy <= y1; yy++)
            for (int xx = x0; xx <= x1; xx++)
                for (int j = hHead[yy * BW + xx]; j >= 0; j = hNext[j]) {
                    // people out in the streets (making for the haven or near it), not those already safe in it
                    if (kind[j] != K_CIV || st[j] == S_SHELTER) continue;
                    float d = d2(x[j], y[j], px, py);
                    if (d <= bd) {
                        bd = d;
                        best = j;
                    }
                }
        return best;
    }

    // ------------------------------------------------------------------ swarm knots (mutants)

    private void knots() {
        if (knotT >= 0) {
            if (--knotT > 0) return;
            knotT = -1;
            int made = 0;
            float r2 = Rules.KNOT_RADIUS * Rules.KNOT_RADIUS;
            int most = Rules.knotMax(startPop);
            for (int i = 0; i < n && made < most; i++) {
                if (kind[i] != K_ZOMBIE || st[i] != Rules.MUT_NONE) continue;
                if (d2(x[i], y[i], knotX, knotY) > r2) continue;
                float p = rng.nextFloat();
                st[i] = (byte) (p < 0.4f ? Rules.BLOATER : p < 0.6f ? Rules.PLATED : Rules.DIVER);
                dmg[i] = 0;
                made++;
            }
            if (made > 0) event(E_MUTATED, made);
            return;
        }
        if (tick % Rules.secs(Rules.KNOT_EVERY) != 0) return;
        float chance = Rules.knotChance(sc.stage, sc.difficulty);
        if (chance <= 0 || rng.nextFloat() >= chance) return;
        // the biggest crowd of zombies clear of havens
        int best = -1, bestN = 2;
        float clear = Rules.KNOT_CLEAR;
        for (int b = 0; b < BW * BH; b++) {
            int c = zCount[b];
            if (c <= bestN) continue;
            float bx = (b % BW + 0.5f) * BUCKET, by = (b / BW + 0.5f) * BUCKET;
            if (nearHaven(bx, by, clear)) continue;
            best = b;
            bestN = c;
        }
        if (best < 0) return;
        knotX = (best % BW + 0.5f) * BUCKET;
        knotY = (best / BW + 0.5f) * BUCKET;
        knotT = Rules.secs(Rules.KNOT_COUNTDOWN);
        knots++;
        event(E_KNOT, 0);
    }

    private boolean nearHaven(float px, float py, float r) {
        int q0x = Math.max(0, (int) ((px - r) / Rules.PLOT)), q1x = Math.min(PW - 1, (int) ((px + r) / Rules.PLOT));
        int q0y = Math.max(0, (int) ((py - r) / Rules.PLOT)), q1y = Math.min(PH - 1, (int) ((py + r) / Rules.PLOT));
        for (int qy = q0y; qy <= q1y; qy += 2)
            for (int qx = q0x; qx <= q1x; qx += 2) {
                int q = qy * PW + qx;
                if (lay.havenAt[q] != 0 || (lay.wallAt[q] != 0 && lay.wHaven[lay.wallAt[q] - 1] >= 0)) return true;
            }
        return false;
    }

    // ------------------------------------------------------------------ edge waves (a rule change)

    private void waves() {
        if (!sc.edgeWaves || town.exits.isEmpty()) return;
        if (--waveTimer > 0) return;
        waveTimer = Rules.secs(60);
        int count = 5 * sc.stage;
        for (int k = 0; k < count; k++) {
            Town.Exit e = town.exits.get(rng.nextInt(town.exits.size()));
            int c = e.cells[rng.nextInt(e.cells.length)];
            if ((pass[c] & P_ZOM) == 0) continue;
            int i = spawn();
            if (i < 0) break;
            kind[i] = K_ZOMBIE;
            st[i] = Rules.MUT_NONE;
            place(i, c);
        }
        event(E_WAVE, count);
    }

    // ------------------------------------------------------------------ counts and the end

    private void count() {
        civs = militia = zombies = turning = officers = sheltered = landlocked = 0;
        mutants[0] = mutants[1] = mutants[2] = mutants[3] = 0;
        for (int i = 0; i < n; i++) {
            switch (kind[i]) {
                case K_CIV:
                    civs++;
                    if (st[i] == S_SHELTER) sheltered++;
                    break;
                case K_ZOMBIE: {
                    zombies++;
                    mutants[st[i]]++;
                    int c = cellOf(x[i], y[i]);
                    boolean stuck = scent.d[c] == Field.INF && (st[i] != Rules.DIVER || diver.d[c] == Field.INF);
                    if (stuck) landlocked++;
                    break;
                }
                case K_TURNING: turning++; break;
                case K_OFFICER:
                    officers++;
                    if (st[i] == R_MILITIA) militia++;
                    break;
                default:
            }
        }
    }

    private void ending() {
        if (civs + militia + evacuated + aboard() < startPop * sc.minimum()) {
            end(LOST, END_TOO_FEW);
            return;
        }
        // every haven has fallen: nobody else can be saved (airlifts and lift choppers need an intact haven), so the
        // stage is decided: won if enough were taken out before, else lost
        if (lay.hN > 0 && breaches >= lay.hN) {
            finish(END_HAVENS_FELL);
            return;
        }
        if (zombies == 0 && turning == 0 && shN == 0) {
            finish(END_CLEARED);
            return;
        }
        // landlocked: no zombie can reach anyone or any haven
        if (zombies > 0 && landlocked == zombies && turning == 0) {
            if (++landTimer >= Rules.secs(Rules.LANDLOCKED)) {
                finish(END_LANDLOCKED);
                return;
            }
        } else landTimer = 0;
        // stragglers (not while every zombie is cut off: the landlocked rule decides then)
        if (contact) activity();
        contact = false;
        if (zombies > 0 && landlocked == zombies) {
            quietFor = 0;
            countdown = -1;
            return;
        }
        quietFor++;
        if (countdown < 0 && quietFor >= Rules.secs(sc.quiet)) {
            countdown = Rules.secs(sc.stragglers);
            event(E_STRAGGLERS, 0);
        } else if (countdown > 0 && --countdown == 0) {
            for (int i = 0; i < n; i++)
                if (kind[i] == K_ZOMBIE || kind[i] == K_TURNING) {
                    kills++;
                    release(i, K_DEAD);
                }
            finish(END_STRAGGLERS);
            return;
        }
        if (tick >= Rules.secs(3600)) finish(END_TIME);
    }

    /**
     * Is the horde broken: at least {@link Rules#BROKEN_MIN} zombies have walked, and those still up are a twentieth
     * of them or fewer? (Worked out from the kills and the count, so it needs nothing saved.)
     */
    public boolean brokenHorde() {
        int walked = kills + zombies;
        return walked >= Rules.BROKEN_MIN && zombies <= walked * Rules.BROKEN_SHARE;
    }

    /** The battle is won (unless too few were saved). */
    private void finish(int reason) {
        count();
        landAboard();
        int saved = saved();
        if (saved < startPop * sc.minimum()) end(LOST, reason == END_HAVENS_FELL ? reason : END_SAVED_TOO_FEW);
        else end(WON, reason);
    }

    private void end(int o, int reason) {
        landAboard();
        outcome = o;
        endReason = reason;
    }

    /** People saved: in an intact haven, or taken out of town. */
    public int saved() {
        int s = evacuated;
        for (int i = 0; i < n; i++) if (kind[i] == K_CIV && st[i] == S_SHELTER && shelterOf(cellOf(x[i], y[i])) >= 0) s++;
        return s;
    }

    public float savedShare() {
        return startPop == 0 ? 0 : saved() / (float) startPop;
    }

    public float aliveShare() {
        return startPop == 0 ? 0 : (civs + evacuated + aboard()) / (float) startPop;
    }

    // ------------------------------------------------------------------ effects and news

    private void fx(int k, float x0, float y0, float x1, float y1) {
        int f = fxN & (FX - 1);
        fxKind[f] = k;
        fxX0[f] = x0;
        fxY0[f] = y0;
        fxX1[f] = x1;
        fxY1[f] = y1;
        fxTick[f] = tick;
        fxN++;
    }

    private void event(int e, int a) {
        if (eventsN + 2 > events.length) return;
        events[eventsN++] = e;
        events[eventsN++] = a;
    }

    public void clearEvents() {
        eventsN = 0;
    }

    /** Seconds until the next arrival of an ability (or -1). */
    public float nextArrival(int a) {
        int best = Integer.MAX_VALUE;
        for (int k = 0; k < evN; k++) if (evA[k] == a && evAt[k] < best) best = evAt[k];
        return best == Integer.MAX_VALUE ? -1 : (best - tick) * DT;
    }

    // ------------------------------------------------------------------ the state's hash (determinism tests)

    public long hash() {
        long h = 0xCBF29CE484222325L;
        h = mix(h, tick);
        h = mix(h, rng.state);
        h = mix(h, n);
        for (int i = 0; i < n; i++) {
            h = mix(h, Float.floatToIntBits(x[i]));
            h = mix(h, Float.floatToIntBits(y[i]));
            h = mix(h, kind[i] * 31 + st[i] * 7 + hv[i]);
            h = mix(h, Float.floatToIntBits(dmg[i]));
            h = mix(h, tm[i] * 131 + cd[i] * 17 + gd[i]);
            h = mix(h, tg[i]);
        }
        for (int w = 0; w < wallHp.length; w++) h = mix(h, Float.floatToIntBits(wallHp[w]));
        for (int b = 0; b < bridgeHp.length; b++) h = mix(h, Float.floatToIntBits(bridgeHp[b]));
        for (int u = 0; u < U; u++) h = mix(h, uMag[u] * 977L + uReloadT[u] * 31L + uKills[u] + (uGone[u] ? 7 : 0) + Float.floatToIntBits(uCool[u]));
        for (int k = 0; k < HZ; k++) h = mix(h, hzState[k] * 1000L + hzT[k] + hzHits[k] * 7L);
        for (int k = 0; k < shN; k++) h = mix(h, Float.floatToIntBits(shX[k]) + shT[k]);
        for (int v = 0; v < MAX_VEH; v++) h = mix(h, Float.floatToIntBits(vX[v]) * 31L + Float.floatToIntBits(vY[v]) + vLoad[v]);
        for (int k = 0; k < groupN; k++) h = mix(h, gStance[k] + gAlive[k] * 3L);
        h = mix(h, kills * 31L + evacuated + quietFor * 7L + countdown + landTimer * 13L + knotT);
        for (char c : scent.d) h = h * 31 + c;
        // gunfire still heard (none adds nothing, so a save from before 3.1 keeps its hash)
        for (int cb = 0; cb < noiseTick.length; cb++)
            if (heard(cb)) h = mix(mix(h, cb * 7919L + noiseTick[cb]), Float.floatToIntBits(noiseX[cb]) * 31L + Float.floatToIntBits(noiseY[cb]));
        return h;
    }

    /** Is gunfire in coarse block cb still heard (fired within the last second, so people may react to it)? */
    private boolean heard(int cb) {
        return tick - noiseTick[cb] < 10;
    }

    private static long mix(long h, long v) {
        h ^= v;
        h *= 0x100000001B3L;
        return h;
    }

    // ------------------------------------------------------------------ saving

    /**
     * 3 since 3.1 (the gunfire people hear is saved); 2 since 3.0.2 (no count limits: a short for the haven, guides
     * farther apart); 1 (3.0 and 3.0.1) and 2 still read.
     */
    static final int STATE_VERSION = 3;

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(STATE_VERSION);
        o.writeInt(tick);
        o.writeLong(rng.state);
        o.writeInt(outcome);
        o.writeInt(endReason);
        o.writeFloat(hp);
        o.writeInt(n);
        for (int i = 0; i < n; i++) {
            o.writeFloat(x[i]);
            o.writeFloat(y[i]);
            o.writeFloat(ox[i]);
            o.writeFloat(oy[i]);
            o.writeFloat(dmg[i]);
            o.writeFloat(ax[i]);
            o.writeFloat(ay[i]);
            o.writeByte(kind[i]);
            o.writeByte(st[i]);
            o.writeShort(hv[i]);
            o.writeByte(fl[i]);
            o.writeInt(tm[i]);
            o.writeInt(cd[i]);
            o.writeInt(gd[i]);
            o.writeInt(grp[i]);
            o.writeInt(tg[i]);
        }
        o.writeInt(freeN);
        for (int k = 0; k < freeN; k++) o.writeInt(free[k]);
        o.writeInt(evacuated);
        o.writeInt(dead);
        o.writeInt(killedByUs);
        o.writeInt(kills);
        for (int h = 0; h < breached.length; h++) {
            o.writeBoolean(breached[h]);
            o.writeInt(breachTick[h]);
        }
        o.writeInt(breaches);
        o.writeInt(breachMarks);
        for (int k = 0; k < breachX.length; k++) {
            o.writeFloat(breachX[k]);
            o.writeFloat(breachY[k]);
        }
        for (int w = 0; w < wallHp.length; w++) o.writeFloat(wallHp[w]);
        for (int b = 0; b < bridgeHp.length; b++) {
            o.writeFloat(bridgeHp[b]);
            o.writeBoolean(bridgeDown[b]);
        }
        for (int u = 0; u < U; u++) {
            o.writeInt(uMag[u]);
            o.writeInt(uReloads[u]);
            o.writeInt(uReloadT[u]);
            o.writeInt(uDelay[u]);
            o.writeInt(uKills[u]);
            o.writeInt(uTarget[u]);
            o.writeInt(uMode[u]);
            o.writeFloat(uCool[u]);
            o.writeFloat(uAimX[u]);
            o.writeFloat(uAimY[u]);
            o.writeBoolean(uGone[u]);
            o.writeBoolean(uSupplied[u]);
        }
        for (int h = 0; h < HZ; h++) {
            o.writeInt(hzState[h]);
            o.writeInt(hzT[h]);
            o.writeInt(hzHits[h]);
            o.writeInt(hzKills[h]);
        }
        for (int c = 0; c < W * H; c++) if (trapAt[c] != 0) o.writeInt(c);
        o.writeInt(-1);
        for (int b = 0; b < town.bN; b++) {
            o.writeBoolean(bDown[b]);
            o.writeBoolean(fuelGone[b]);
        }
        for (int p = 0; p < PC; p++) {
            o.writeInt(pcT[p]);
            o.writeInt(pcGroup[p]);
        }
        for (int k = 0; k < SPK; k++) o.writeBoolean(spWorks[k]);
        o.writeInt(groupN);
        for (int k = 0; k < groupN; k++) {
            o.writeInt(gStance[k]);
            o.writeInt(gKind[k]);
            o.writeInt(gKills[k]);
            o.writeInt(gAlive[k]);
            o.writeFloat(gX[k]);
            o.writeFloat(gY[k]);
        }
        for (int a = 0; a < Rules.ABILITIES; a++) {
            o.writeInt(charges[a]);
            o.writeInt(abUsed[a]);
            o.writeInt(abKills[a]);
        }
        o.writeInt(musterReady);
        o.writeInt(evN);
        for (int k = 0; k < evN; k++) {
            o.writeInt(evA[k]);
            o.writeInt(evAt[k]);
            o.writeInt(evArg[k]);
            o.writeInt(evLeft[k]);
            o.writeFloat(evX0[k]);
            o.writeFloat(evY0[k]);
            o.writeFloat(evX1[k]);
            o.writeFloat(evY1[k]);
        }
        o.writeInt(shN);
        for (int k = 0; k < shN; k++) {
            o.writeFloat(shX[k]);
            o.writeFloat(shY[k]);
            o.writeFloat(shR[k]);
            o.writeFloat(shDmg[k]);
            o.writeFloat(shFromX[k]);
            o.writeFloat(shFromY[k]);
            o.writeInt(shT[k]);
            o.writeInt(shT0[k]);
            o.writeInt(shFlags[k]);
            o.writeInt(shSrc[k]);
        }
        o.writeInt(fiN);
        for (int k = 0; k < fiN; k++) {
            o.writeFloat(fiX[k]);
            o.writeFloat(fiY[k]);
            o.writeFloat(fiR[k]);
            o.writeFloat(fiDps[k]);
            o.writeInt(fiT[k]);
            o.writeInt(fiFlags[k]);
            o.writeInt(fiSrc[k]);
        }
        for (int v = 0; v < MAX_VEH; v++) {
            o.writeInt(vType[v]);
            o.writeInt(vState[v]);
            o.writeInt(vT[v]);
            o.writeInt(vAmmo[v]);
            o.writeInt(vLoad[v]);
            o.writeInt(vKills[v]);
            o.writeInt(vCarried[v]);
            o.writeFloat(vX[v]);
            o.writeFloat(vY[v]);
            o.writeFloat(vOx[v]);
            o.writeFloat(vOy[v]);
            o.writeFloat(vTx[v]);
            o.writeFloat(vTy[v]);
            o.writeFloat(vCx[v]);
            o.writeFloat(vCy[v]);
        }
        o.writeInt(obN);
        for (int k = 0; k < obN; k++) {
            o.writeFloat(obX[k]);
            o.writeFloat(obY[k]);
        }
        o.writeFloat(knotX);
        o.writeFloat(knotY);
        o.writeInt(knotT);
        o.writeInt(knots);
        o.writeInt(waveTimer);
        o.writeInt(quietFor);
        o.writeInt(countdown);
        o.writeInt(landTimer);
        for (int cb = 0; cb < noiseTick.length; cb++)
            if (heard(cb)) {
                o.writeInt(cb);
                o.writeInt(noiseTick[cb]);
                o.writeFloat(noiseX[cb]);
                o.writeFloat(noiseY[cb]);
            }
        o.writeInt(-1);
        // fallen bridges are water
        for (int b = 1; b < bridgeHp.length; b++) o.writeBoolean(bridgeDown[b]);
        // fields in use, and the job under way
        writeChars(o, scent.d);
        writeChars(o, diver.d);
        writeChars(o, gate.d);
        writeChars(o, hunt.d);
        o.writeInt(jobN);
        for (int k = 0; k < jobN; k++) o.writeInt(fieldId(jobs[k]));
        boolean running = jobN > 0 && jobs[0].started;
        o.writeBoolean(running);
        if (running) {
            o.writeLong(jobs[0].spent);
            o.writeInt(seedN);
            for (int k = 0; k < seedN; k++) {
                o.writeInt(seedCell[k]);
                o.writeInt(seedLvl[k]);
            }
        }
        // commands
        o.writeInt(logN);
        o.writeInt(applied);
        for (int k = 0; k < logN; k++) {
            o.writeInt(logTick[k]);
            o.writeInt(logType[k]);
            o.writeInt(logA[k]);
            o.writeInt(logB[k]);
            o.writeFloat(logX0[k]);
            o.writeFloat(logY0[k]);
            o.writeFloat(logX1[k]);
            o.writeFloat(logY1[k]);
        }
        o.writeLong(hash());
    }

    private int fieldId(Field f) {
        return f == scent ? 0 : f == diver ? 1 : f == gate ? 2 : 3;
    }

    private Field fieldOf(int id) {
        return id == 0 ? scent : id == 1 ? diver : id == 2 ? gate : hunt;
    }

    private static void writeChars(DataOutputStream o, char[] a) throws IOException {
        // runs of equal values (fields are smooth: many runs are short, INF areas are long)
        int k = 0;
        while (k < a.length) {
            char v = a[k];
            int run = 1;
            while (k + run < a.length && a[k + run] == v && run < 65535) run++;
            o.writeChar(v);
            o.writeChar(run);
            k += run;
        }
    }

    private static void readChars(DataInputStream in, char[] a) throws IOException {
        int k = 0;
        while (k < a.length) {
            char v = in.readChar();
            int run = in.readChar();
            if (run <= 0 || k + run > a.length) throw new IOException("The save is damaged.");
            java.util.Arrays.fill(a, k, k + run, v);
            k += run;
        }
    }

    /** A battle read back: set up from its town, scenario and plan as at Ready, then its state laid over. */
    public static Sim read(Town town, Scenario sc, Plan plan, DataInputStream in) throws IOException {
        int v = in.readInt();
        if (v < 1 || v > STATE_VERSION) throw new IOException("This save is from another version of the game.");
        Sim s = new Sim(town, sc, plan, Layout.spread(town, sc.people), v);
        String why = budgetProblem(sc, s.lay);
        if (why != null) throw new IOException("This battle's plan doesn't fit its stage. " + why);
        s.load(in, v);
        return s;
    }

    /**
     * Does the plan fit the stage's money and skill points? Null if so, else what is over. Ready is refused while it
     * doesn't [O, 3.1: a retry with less money (the adaptive assist going down) kept a plan it couldn't pay for].
     */
    public static String budgetProblem(Scenario sc, Layout lay) {
        int money = sc.money(lay.population), sp = sc.skillPoints(lay.population), used = lay.plan.spUsed();
        if (lay.total > money)
            return "The plan costs " + Ui.money(lay.total - money) + " more than the stage's " + Ui.money(money) + ": remove something first.";
        if (used > sp)
            return "The loadout uses " + (used - sp) + " skill point" + (used - sp == 1 ? "" : "s") + " more than the stage's " + sp + ": take some back first.";
        return null;
    }

    private void load(DataInputStream in, int version) throws IOException {
        tick = in.readInt();
        rng.state = in.readLong();
        outcome = in.readInt();
        endReason = in.readInt();
        hp = in.readFloat();
        int m = in.readInt();
        if (m < 0 || m > cap) throw new IOException("The save is damaged.");
        n = m;
        for (int i = 0; i < n; i++) {
            x[i] = in.readFloat();
            y[i] = in.readFloat();
            ox[i] = in.readFloat();
            oy[i] = in.readFloat();
            dmg[i] = in.readFloat();
            ax[i] = in.readFloat();
            ay[i] = in.readFloat();
            kind[i] = in.readByte();
            st[i] = in.readByte();
            hv[i] = version < 2 ? (short) (in.readByte() & 0xFF) : in.readShort();
            fl[i] = in.readByte();
            tm[i] = in.readInt();
            cd[i] = in.readInt();
            gd[i] = in.readInt();
            grp[i] = in.readInt();
            tg[i] = in.readInt();
        }
        freeN = in.readInt();
        if (freeN < 0 || freeN > cap) throw new IOException("The save is damaged.");
        for (int k = 0; k < freeN; k++) free[k] = in.readInt();
        evacuated = in.readInt();
        dead = in.readInt();
        killedByUs = in.readInt();
        kills = in.readInt();
        for (int h = 0; h < breached.length; h++) {
            breached[h] = in.readBoolean();
            breachTick[h] = in.readInt();
        }
        breaches = in.readInt();
        breachMarks = in.readInt();
        for (int k = 0; k < breachX.length; k++) {
            breachX[k] = in.readFloat();
            breachY[k] = in.readFloat();
        }
        for (int w = 0; w < wallHp.length; w++) wallHp[w] = in.readFloat();
        for (int b = 0; b < bridgeHp.length; b++) {
            bridgeHp[b] = in.readFloat();
            bridgeDown[b] = in.readBoolean();
        }
        for (int u = 0; u < U; u++) {
            uMag[u] = in.readInt();
            uReloads[u] = in.readInt();
            uReloadT[u] = in.readInt();
            uDelay[u] = in.readInt();
            uKills[u] = in.readInt();
            uTarget[u] = in.readInt();
            uMode[u] = in.readInt();
            uCool[u] = in.readFloat();
            uAimX[u] = in.readFloat();
            uAimY[u] = in.readFloat();
            uGone[u] = in.readBoolean();
            uSupplied[u] = in.readBoolean();
        }
        for (int h = 0; h < HZ; h++) {
            hzState[h] = in.readInt();
            hzT[h] = in.readInt();
            hzHits[h] = in.readInt();
            hzKills[h] = in.readInt();
        }
        java.util.Arrays.fill(trapAt, 0);
        for (int c = in.readInt(); c >= 0; c = in.readInt()) {
            if (c >= W * H) throw new IOException("The save is damaged.");
            for (int h = 0; h < HZ; h++) if (hzCell[h] == c && hzKind[h] == Rules.CALTROPS) trapAt[c] = h + 1;
        }
        for (int b = 0; b < town.bN; b++) {
            bDown[b] = in.readBoolean();
            fuelGone[b] = in.readBoolean();
        }
        for (int p = 0; p < PC; p++) {
            pcT[p] = in.readInt();
            pcGroup[p] = in.readInt();
        }
        for (int k = 0; k < SPK; k++) spWorks[k] = in.readBoolean();
        groupN = in.readInt();
        if (groupN < 0 || groupN > GROUPS) throw new IOException("The save is damaged.");
        for (int k = 0; k < groupN; k++) {
            gStance[k] = in.readInt();
            gKind[k] = in.readInt();
            gKills[k] = in.readInt();
            gAlive[k] = in.readInt();
            gX[k] = in.readFloat();
            gY[k] = in.readFloat();
        }
        for (int a = 0; a < Rules.ABILITIES; a++) {
            charges[a] = in.readInt();
            abUsed[a] = in.readInt();
            abKills[a] = in.readInt();
        }
        musterReady = in.readInt();
        evN = in.readInt();
        if (evN < 0 || evN > EVTS) throw new IOException("The save is damaged.");
        for (int k = 0; k < evN; k++) {
            evA[k] = in.readInt();
            evAt[k] = in.readInt();
            evArg[k] = in.readInt();
            evLeft[k] = in.readInt();
            evX0[k] = in.readFloat();
            evY0[k] = in.readFloat();
            evX1[k] = in.readFloat();
            evY1[k] = in.readFloat();
        }
        shN = in.readInt();
        if (shN < 0 || shN > SHELLS) throw new IOException("The save is damaged.");
        for (int k = 0; k < shN; k++) {
            shX[k] = in.readFloat();
            shY[k] = in.readFloat();
            shR[k] = in.readFloat();
            shDmg[k] = in.readFloat();
            shFromX[k] = in.readFloat();
            shFromY[k] = in.readFloat();
            shT[k] = in.readInt();
            shT0[k] = in.readInt();
            shFlags[k] = in.readInt();
            shSrc[k] = in.readInt();
        }
        fiN = in.readInt();
        if (fiN < 0 || fiN > FIRES) throw new IOException("The save is damaged.");
        for (int k = 0; k < fiN; k++) {
            fiX[k] = in.readFloat();
            fiY[k] = in.readFloat();
            fiR[k] = in.readFloat();
            fiDps[k] = in.readFloat();
            fiT[k] = in.readInt();
            fiFlags[k] = in.readInt();
            fiSrc[k] = in.readInt();
        }
        for (int v = 0; v < MAX_VEH; v++) {
            vType[v] = in.readInt();
            vState[v] = in.readInt();
            vT[v] = in.readInt();
            vAmmo[v] = in.readInt();
            vLoad[v] = in.readInt();
            vKills[v] = in.readInt();
            vCarried[v] = in.readInt();
            vX[v] = in.readFloat();
            vY[v] = in.readFloat();
            vOx[v] = in.readFloat();
            vOy[v] = in.readFloat();
            vTx[v] = in.readFloat();
            vTy[v] = in.readFloat();
            vCx[v] = in.readFloat();
            vCy[v] = in.readFloat();
        }
        obN = in.readInt();
        if (obN < 0 || obN > MAX_OUTBREAK) throw new IOException("The save is damaged.");
        for (int k = 0; k < obN; k++) {
            obX[k] = in.readFloat();
            obY[k] = in.readFloat();
        }
        knotX = in.readFloat();
        knotY = in.readFloat();
        knotT = in.readInt();
        knots = in.readInt();
        waveTimer = in.readInt();
        quietFor = in.readInt();
        countdown = in.readInt();
        landTimer = in.readInt();
        if (version >= 3)
            // gunfire people heard in the last second (3.1 on; before, a load forgot it)
            for (int cb = in.readInt(); cb >= 0; cb = in.readInt()) {
                if (cb >= noiseTick.length) throw new IOException("The save is damaged.");
                noiseTick[cb] = in.readInt();
                noiseX[cb] = in.readFloat();
                noiseY[cb] = in.readFloat();
            }
        for (int b = 1; b < bridgeHp.length; b++)
            if (in.readBoolean()) for (int c : town.bridgeCells[b]) g[c] = Town.WATER;
        for (int c = 0; c < W * H; c++) passAt(c);
        barrierCosts();
        readChars(in, scent.d);
        readChars(in, diver.d);
        readChars(in, gate.d);
        readChars(in, hunt.d);
        jobN = in.readInt();
        if (jobN < 0 || jobN > jobs.length) throw new IOException("The save is damaged.");
        for (int k = 0; k < jobN; k++) jobs[k] = fieldOf(in.readInt());
        for (Field f : new Field[]{scent, diver, gate, hunt}) f.started = false;
        if (in.readBoolean()) {
            long spent = in.readLong();
            seedN = in.readInt();
            if (seedN < 0 || seedN > seedCell.length) throw new IOException("The save is damaged.");
            for (int k = 0; k < seedN; k++) {
                seedCell[k] = in.readInt();
                seedLvl[k] = in.readInt();
            }
            Field f = jobs[0];
            f.begin();
            while (f.spent < spent && f.started) f.work((int) Math.min(Integer.MAX_VALUE, spent - f.spent), pass, seedCell, seedLvl, seedN, frontier, frontier2);
        }
        logN = in.readInt();
        applied = in.readInt();
        if (logN < 0 || applied < 0 || applied > logN) throw new IOException("The save is damaged.");
        while (logTick.length < logN) growLog();
        for (int k = 0; k < logN; k++) {
            logTick[k] = in.readInt();
            logType[k] = in.readInt();
            logA[k] = in.readInt();
            logB[k] = in.readInt();
            logX0[k] = in.readFloat();
            logY0[k] = in.readFloat();
            logX1[k] = in.readFloat();
            logY1[k] = in.readFloat();
        }
        unitBuffs();
        rebuildHashes();
        count();
        long want = in.readLong();
        if (want != hash()) throw new IOException("The save doesn't match this version of the game.");
        if (version < 2)
            // 3.0.x numbered the guides 100 apart
            for (int i = 0; i < n; i++) {
                int g0 = gd[i];
                if (g0 >= 300) gd[i] = G_GATE + (g0 - 300);
                else if (g0 >= 200) gd[i] = G_SPEAKER + (g0 - 200);
                else if (g0 >= 100) gd[i] = G_RALLY + (g0 - 100);
            }
    }
}
