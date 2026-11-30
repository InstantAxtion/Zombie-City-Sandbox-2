package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Things to do and reasons to play: hand-made scenarios with a goal, a clock and a star rating; challenge modifiers
 * for any game; medals for feats; side missions that come up in the open sandbox; and the pacing of a scenario (a
 * quiet build-up, a rising threat, the final waves).
 *
 * A module only in games that ask for it: a scenario of its own (mode "ops", attached by Setup as the scenario's
 * start, like Script) or a game given modifiers or side missions (Actions.OPS, a recorded input). Every other game,
 * the golden games among them, and their saves are exactly as before. Everything it does is decided in update from
 * the world's own state and a hash of the seed; what it puts on the map goes through Actions.scripted, so a replay,
 * which rebuilds the scenario and replays the recorded inputs, does it again at the same step.
 *
 * Nothing here unlocks anything: every scenario and modifier is open from the start. Stars and medals are a
 * personal record (Game keeps the best per scenario), nothing more.
 */
public final class Ops extends Module {
    // ------------------------------------------------------------------ challenge modifiers
    public static final int M_FAST = 1, M_NOAIR = 2, M_FOG = 4, M_DOUBLE = 8, M_ONELIFE = 16, M_BUDGET = 32;
    public static final int MODS = 6;
    public static final String[] MOD_NAMES = {"Fast zombies", "No air support", "Fog", "Double hordes", "One life", "Budget cuts"};
    public static final String[] MOD_DESC = {
            "The dead move at their fastest.",
            "No air strikes can be called.",
            "Thick fog all game: nobody sees far.",
            "Every horde is twice the size.",
            "No undo: every order stands.",
            "Half the money and supplies, and no outside help."};

    // ------------------------------------------------------------------ the player's verbs (Actions.OPS: i[0])
    /** Sets the modifiers (i[1], a mask of M_*); turns side missions on or off (i[1]); drops a side mission (i[1], its id). */
    public static final int OP_MODS = 0, OP_MISSIONS = 1, OP_DROP = 2;

    // ------------------------------------------------------------------ scenarios
    /** What a scenario asks: clear the dead, hold a town, evacuate a town, escort a convoy, keep losses down, survive. */
    public static final int K_CLEAR = 0, K_HOLD = 1, K_EVAC = 2, K_ESCORT = 3, K_LOSSES = 4, K_SURVIVE = 5;
    /** Containment goals: save a share of everyone, keep the dead inside their first town, keep them out of the target town. */
    public static final int K_SAVE = 6, K_KEEP_IN = 7, K_NO_REACH = 8;
    /** Where its target is: the outbreak's own town, the capital, the biggest town on the coast. */
    public static final int T_ORIGIN = 0, T_CAPITAL = 1, T_COAST = 2;
    /** Extras a scenario's start does: a bridge to hold, the power cut, a convoy to escort. */
    public static final int X_BRIDGE = 1, X_BLACKOUT = 2, X_CONVOY = 4;

    /** One hand-made scenario. */
    public static final class Def {
        public final String id, name, intro, goal, origin, role, rules;
        public final int zombies, hordes, hordeSize, kind, target, extra;
        /** The time limit, in game minutes (an hour is 60). */
        public final int limit;
        /** K_HOLD: the share of the town that may be lost; K_EVAC: the share to get out; K_LOSSES: the most lost. */
        public final float cap;
        /** The final waves: how many hordes, how big. */
        public final int waves, waveSize;
        /** The share of everyone lost at most for three stars, for two. */
        public final float a3, a2;
        /** A containment mission (planned first: Plan): its budget ($M), map, and where and when patient zero comes. */
        public boolean contain;
        public int budget, preset, size, zeroMode, zeroDelay;
        public long seed;
        /** Mission picks: the zero comes in a town other than the capital (picked by the seed), or in the capital. */
        public boolean zeroInCapital;

        Def contain(int budget, int preset, int size, long seed, int zeroMode, int zeroDelay, boolean zeroInCapital) {
            this.contain = true;
            this.budget = budget;
            this.preset = preset;
            this.size = size;
            this.seed = seed;
            this.zeroMode = zeroMode;
            this.zeroDelay = zeroDelay;
            this.zeroInCapital = zeroInCapital;
            return this;
        }

        Def(String id, String name, String intro, String goal, String origin, String role, String rules, int zombies, int hordes, int hordeSize,
            int kind, int target, int extra, int limit, float cap, int waves, int waveSize, float a3, float a2) {
            this.id = id;
            this.name = name;
            this.intro = intro;
            this.goal = goal;
            this.origin = origin;
            this.role = role;
            this.rules = rules;
            this.zombies = zombies;
            this.hordes = hordes;
            this.hordeSize = hordeSize;
            this.kind = kind;
            this.target = target;
            this.extra = extra;
            this.limit = limit;
            this.cap = cap;
            this.waves = waves;
            this.waveSize = waveSize;
            this.a3 = a3;
            this.a2 = a2;
        }
    }

    static final int H = 60, DAY = 1440;
    public static final Def[] SCENARIOS = {
            new Def("ops_patient_zero", "Patient Zero",
                    "One man came home from the hospital feeling ill. By morning his street was screaming. It is still only one town.",
                    "Put down every one of the dead before they spread: stop it in the first town.",
                    "random", "president", "", 14, 0, 0, K_CLEAR, T_ORIGIN, 0, DAY, 0.35f, 0, 0, 0.0005f, 0.004f),
            new Def("ops_last_ferry", "Last Ferry",
                    "A ship full of the dead ran aground at the harbour. The last ferries leave tonight.",
                    "Evacuate a third of the harbour town before the last ferry sails.",
                    "port", "president", "", 300, 0, 0, K_EVAC, T_COAST, 0, 10 * H, 0.33f, 2, 1500, 0.002f, 0.01f),
            new Def("ops_bridge", "Hold the Bridge",
                    "Hordes are crossing the country towards the capital, and one bridge stands between them and the city.",
                    "Hold the capital for eight hours: no more than a fifth of its people lost.",
                    "none", "military", "", 0, 0, 0, K_HOLD, T_CAPITAL, X_BRIDGE, 8 * H, 0.2f, 3, 2500, 0.003f, 0.02f),
            new Def("ops_night_hordes", "Night of the Hordes",
                    "The sun won't rise again in this game. The dead come in the dark, and they come in hordes.",
                    "Hold the capital through the night: lose no more than a quarter of it in ten hours.",
                    "none", "president", Rules.TIME + ":2", 0, 2, 1200, K_HOLD, T_CAPITAL, 0, 10 * H, 0.25f, 4, 2500, 0.004f, 0.03f),
            new Def("ops_siege", "Capital Under Siege",
                    "Six hordes are marching on the capital from every side. The army is stretched thin.",
                    "Keep at least two thirds of the capital alive for a day.",
                    "edges", "president", "", 18000, 0, 0, K_HOLD, T_CAPITAL, 0, DAY, 0.33f, 3, 3000, 0.01f, 0.05f),
            new Def("ops_lab", "Containment Breach",
                    "Alarms at the research lab downtown. The doors held for an hour; they won't hold for two.",
                    "Contain the breach: put down every one of the dead within twelve hours.",
                    "lab", "president", "", 40, 0, 0, K_CLEAR, T_ORIGIN, 0, 12 * H, 0.4f, 0, 0, 0.0008f, 0.006f),
            new Def("ops_convoy", "Convoy Escort",
                    "A column of soldiers carries the last vaccine samples to the next town. Hordes are on the roads.",
                    "Get the convoy to the next town alive within eight hours.",
                    "countryside", "military", "", 1200, 1, 800, K_ESCORT, T_CAPITAL, X_CONVOY, 8 * H, 0, 2, 900, 0.01f, 0.05f),
            new Def("ops_stadium", "Outbreak at the Stadium",
                    "Sixty thousand in the stands, and somebody in row F just bit his neighbour.",
                    "Keep the lives lost under 6,000 for eight hours.",
                    "stadium", "president", "", 220, 0, 0, K_LOSSES, T_CAPITAL, 0, 8 * H, 6000, 2, 1200, 0.0008f, 0.004f),
            new Def("ops_blackout", "Blackout",
                    "The power stations are gone and it is night. Retake one to bring back the light.",
                    "Hold the capital in the dark for eight hours, losing no more than a quarter of it.",
                    "hospital", "president", Rules.TIME + ":2", 120, 0, 0, K_HOLD, T_CAPITAL, X_BLACKOUT, 8 * H, 0.25f, 3, 1800, 0.004f, 0.03f),
            new Def("ops_survive7", "Survive 7 Days",
                    "You and a few friends against a country falling apart. Nobody is coming.",
                    "Stay alive for seven days.",
                    "random", "survivor", "", 400, 2, 2000, K_SURVIVE, T_ORIGIN, 0, 7 * DAY, 0, 3, 2000, 0, 0),
            new Def("ops_festival", "Festival Panic",
                    "Thirty thousand people at a summer festival, and the bites started in the crowd.",
                    "Put down every one of the dead within a day.",
                    "festival", "president", "", 30, 0, 0, K_CLEAR, T_ORIGIN, 0, DAY, 0.4f, 0, 0, 0.001f, 0.008f),
            new Def("ops_prison", "Prison Break",
                    "The county prison went quiet, then the gates opened. The nearest town hasn't heard yet.",
                    "Keep the lives lost under 3,000 for twelve hours.",
                    "prison", "president", "", 60, 0, 0, K_LOSSES, T_CAPITAL, 0, 12 * H, 3000, 2, 1000, 0.0006f, 0.003f)};

    /**
     * Containment missions: a budget and a planning phase first (Plan), then the outbreak. Each on its own map
     * (preset, size and seed), with a goal, a clock and a score: lives saved, money left over and time.
     */
    public static final Def[] CONTAIN = {
            new Def("ct_old_town", "Old Town", "A sick tourist in the old town. Its narrow lanes are packed tonight.",
                    "Keep the dead inside the old town for six hours.",
                    "none", "president", "", 6, 0, 0, K_KEEP_IN, T_ORIGIN, 0, 6 * H, 0, 0, 0, 0.0004f, 0.002f)
                    .contain(40, 0, 1536, 9101, Plan.Z_MISSION, 0, false),
            new Def("ct_capital_shield", "Shield the Capital", "Something is wrong in a town up the road. The capital doesn't know yet.",
                    "No infected may reach the capital for eight hours.",
                    "none", "president", "", 10, 0, 0, K_NO_REACH, T_CAPITAL, 0, 8 * H, 0, 0, 0, 0.0008f, 0.004f)
                    .contain(50, 1, 1536, 9102, Plan.Z_MISSION, 20, false),
            new Def("ct_save80", "Four in Five", "It will start somewhere in the city. Nobody knows where.",
                    "Save 80% of everyone for ten hours.",
                    "none", "president", "", 12, 0, 0, K_SAVE, T_CAPITAL, 0, 10 * H, 0.8f, 0, 0, 0.002f, 0.01f)
                    .contain(60, 2, 2304, 9103, Plan.Z_HIDDEN, 30, false),
            new Def("ct_choose", "Your Call", "You choose where it begins and when. Plan for it.",
                    "Put down every one of the dead within eight hours.",
                    "none", "president", "", 8, 0, 0, K_CLEAR, T_ORIGIN, 0, 8 * H, 0, 0, 0, 0.0003f, 0.002f)
                    .contain(35, 3, 1536, 9104, Plan.Z_PLAYER, 0, false),
            new Def("ct_island", "Island Cordon", "A fishing boat came in with a sick crew. The island is small.",
                    "Keep the dead inside the harbour town for eight hours.",
                    "none", "president", "", 8, 0, 0, K_KEEP_IN, T_ORIGIN, 0, 8 * H, 0, 0, 0, 0.0005f, 0.003f)
                    .contain(45, 4, 1536, 9105, Plan.Z_MISSION, 10, false),
            new Def("ct_desert", "Desert Crossroads", "A bus broke down at a desert town. Its passengers are ill.",
                    "No infected may reach the capital for twelve hours.",
                    "none", "president", "", 14, 0, 0, K_NO_REACH, T_CAPITAL, 0, 12 * H, 0, 0, 0, 0.001f, 0.005f)
                    .contain(55, 6, 2304, 9106, Plan.Z_HIDDEN, 0, false),
            new Def("ct_swamp", "Swamp Fever", "Bites reported at a swamp village. The roads are few.",
                    "Save 90% of everyone for twelve hours.",
                    "none", "president", "", 10, 0, 0, K_SAVE, T_CAPITAL, 0, 12 * H, 0.9f, 0, 0, 0.002f, 0.008f)
                    .contain(50, 7, 2304, 9107, Plan.Z_PLAYER, 0, false),
            new Def("ct_downtown", "Downtown", "It starts in the heart of the capital. You have the morning to get ready.",
                    "Save 70% of everyone for eight hours.",
                    "none", "president", "", 16, 0, 0, K_SAVE, T_CAPITAL, 0, 8 * H, 0.7f, 0, 0, 0.004f, 0.02f)
                    .contain(70, 0, 3072, 9108, Plan.Z_MISSION, 60, true),
            new Def("ct_north", "Northern Lights", "A sick miner in the northern hills. The cold slows no one.",
                    "Put down every one of the dead within ten hours.",
                    "none", "president", "", 10, 0, 0, K_CLEAR, T_ORIGIN, 0, 10 * H, 0, 0, 0, 0.0004f, 0.003f)
                    .contain(45, 8, 2304, 9109, Plan.Z_HIDDEN, 15, false),
            new Def("ct_lakes", "Lake District", "Somewhere by the lakes, someone is getting sick.",
                    "Keep the dead inside their first town for ten hours.",
                    "none", "president", "", 10, 0, 0, K_KEEP_IN, T_ORIGIN, 0, 10 * H, 0, 0, 0, 0.0005f, 0.003f)
                    .contain(50, 3, 3072, 9110, Plan.Z_HIDDEN, 0, false),
            new Def("ct_archipelago", "Ferry Line", "The ferries link every island. One of them carries a sick man.",
                    "No infected may reach the capital for ten hours.",
                    "none", "president", "", 8, 0, 0, K_NO_REACH, T_CAPITAL, 0, 10 * H, 0, 0, 0, 0.0008f, 0.004f)
                    .contain(45, 5, 2304, 9111, Plan.Z_PLAYER, 30, false),
            new Def("ct_valley", "Valley Road", "A big town in the valley, and a cheap budget.",
                    "Save 95% of everyone for a day.",
                    "none", "president", "", 12, 0, 0, K_SAVE, T_CAPITAL, 0, DAY, 0.95f, 0, 0, 0.003f, 0.012f)
                    .contain(30, 1, 3072, 9112, Plan.Z_MISSION, 0, false)};

    public static Def def(String id) {
        if (id == null) return null;
        for (Def d : SCENARIOS) if (d.id.equals(id)) return d;
        for (Def d : CONTAIN) if (d.id.equals(id)) return d;
        return null;
    }

    public static int containIndex(Def d) {
        for (int k = 0; k < CONTAIN.length; k++) if (CONTAIN[k] == d) return k;
        return -1;
    }

    public static boolean isOps(Content.Scenario sc) {
        return sc != null && "ops".equals(sc.mode);
    }

    /** The scenarios as content's own (made in code, kept out of the fingerprint like Base's). */
    static void addScenarios(Content c) {
        addScenarios(c, SCENARIOS);
        addScenarios(c, CONTAIN);
    }

    private static void addScenarios(Content c, Def[] defs) {
        for (Def d : defs) {
            if (c.scenario(d.id) != null) continue;
            Content.Scenario sc = new Content.Scenario();
            sc.id = d.id;
            sc.name = d.name;
            sc.mode = "ops";
            sc.origin = d.origin;
            sc.goal = "ops";
            sc.desc = d.intro + " " + d.goal;
            sc.zombies = d.contain ? 0 : d.zombies; // (a containment mission's patient zero comes when the plan says: Plan)
            sc.hordes = d.hordes;
            sc.hordeSize = d.hordeSize;
            sc.days = Math.max(1, d.limit / DAY);
            sc.role = d.role;
            sc.rules = d.rules;
            c.addBuilt(sc);
        }
    }

    // ------------------------------------------------------------------ medals
    public static final int MD_SAVED = 0, MD_NO_TOWN = 1, MD_BRIDGE = 2, MD_KILLS = 3, MD_FIRST = 4, MD_FIVE = 5, MD_FLAWLESS = 6,
            MD_SPEED = 7, MD_IRON = 8, MD_HARD = 9, MD_NIGHT = 10, MD_STEADY = 11, MD_LIGHTS = 12, MD_HUNDRED = 13;
    public static final int MEDALS = 14;
    public static final String[] MEDAL_NAMES = {"Saved 1M", "No town lost", "Bridge holder", "Ten thousand down", "First responder",
            "Troubleshooter", "Flawless", "Against the clock", "Iron will", "Glutton for punishment", "Night watch", "Steady hand",
            "Lights on", "First hundred"};
    public static final String[] MEDAL_DESC = {"A million people evacuated to safety", "Won without a single town falling",
            "Held the bridge to the end", "Ten thousand of the dead put down", "A side mission done", "Five side missions done",
            "Three stars", "Won in under half the time", "Won with One life on", "Won with three or more modifiers",
            "Won a night scenario", "Won losing fewer than 100 people", "Power restored during the blackout", "A hundred of the dead put down"};

    // ------------------------------------------------------------------ side missions
    public static final int MS_RESCUE = 0, MS_HOSPITAL = 1, MS_HIGHWAY = 2;
    public static final String[] MISSION_KIND = {"Rescue", "Hold", "Clear"};

    public static final class Mission {
        public int id, kind, place = -1, state; // state: 0 open, 1 done, 2 failed, 3 dropped
        public float x, y, prog;
        public double at, due;
        public String title = "";
        int[] sectors = new int[0];
    }

    // ------------------------------------------------------------------ state
    public boolean enabled;
    public int mods;
    public boolean missionsOn;
    /** The scenario played (null in a game that only has modifiers or missions). */
    public Def def;
    /** The game minute the scenario started. */
    double start;
    public int targetTown = -1;
    public float tx, ty;
    /** A bridge to hold, the convoy's goal (X_BRIDGE, X_CONVOY). */
    public float bx = -1, by = -1, dx = -1, dy = -1;
    public int convoy = -1;
    /** 0 the quiet build-up, 1 the threat rising, 2 the final waves. */
    public int phase;
    public static final String[] PHASES = {"Quiet", "Rising threat", "Final waves"};
    public boolean finished;
    public int stars;
    public float endMinutes;
    public final boolean[] medals = new boolean[MEDALS];
    public final float[] medalAt = new float[MEDALS];
    public final List<Mission> missions = new ArrayList<Mission>();
    public int nextMission = 1, missionsDone, missionsFailed;
    double nextMissionAt;
    private int hordesSeen;
    private int seconds;
    private boolean lightsBack;

    /** Notes for the interface (a medal, a mission come up or done); drained by Game, not saved. */
    public final List<String> notes = new ArrayList<String>();
    public int medalSeq;

    public Ops(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "ops";
    }

    // ------------------------------------------------------------------ the start

    /** A scenario of ours: set up its target and extras (Setup, after the scenario's own start). */
    void setupScenario(Def d) {
        def = d;
        start = w.time;
        Region r = w.r;
        Region.Settlement cap = r.city();
        Region.Settlement t = cap;
        if (d.target == T_ORIGIN) {
            int s = w.sec.settlement[r.sectorOfPx(Setup.originX, Setup.originY)];
            if (s >= 0) t = r.settlements.get(s);
            else t = nearestTown(Setup.originX, Setup.originY, -1);
        } else if (d.target == T_COAST) {
            Region.Settlement best = null;
            for (Region.Settlement s : r.settlements) {
                if (s.kind != Region.S_CITY && s.kind != Region.S_TOWN || !w.roles.coastal(s)) continue;
                if (best == null || s.residents > best.residents) best = s;
            }
            // (the ship came in to the biggest town on the coast: the scenario's own start says where)
            int s = w.sec.settlement[r.sectorOfPx(Setup.originX, Setup.originY)];
            if (s >= 0) best = r.settlements.get(s);
            if (best != null) t = best;
        }
        if (t == null) t = cap;
        targetTown = t.id;
        tx = t.cx * 16f;
        ty = t.cy * 16f;
        if ((d.extra & X_BRIDGE) != 0) setupBridge();
        if ((d.extra & X_BLACKOUT) != 0) {
            for (Region.Facility f : r.facilities) {
                if (f.kind != Region.F_POWER) continue;
                w.strat.online[f.id] = false;
                if (f.grid >= 0 && f.grid < w.strat.gridOn.length) w.strat.gridOn[f.grid] = false;
            }
            w.news.headline("BLACKOUT: every power station is down", tx, ty);
        }
        if ((d.extra & X_CONVOY) != 0) setupConvoy();
        w.news.headline(d.name + ": " + d.goal, tx, ty);
    }

    /** The target moves to the town where patient zero is (a containment mission's T_ORIGIN, once it's known: Plan). */
    void retarget(float x, float y) {
        if (def == null || def.target != T_ORIGIN) return;
        int st = w.sec.settlement[w.r.sectorOfPx(x, y)];
        Region.Settlement t = st >= 0 ? w.r.settlements.get(st) : nearestTown(x, y, -1);
        if (t == null) return;
        targetTown = t.id;
        tx = t.cx * 16f;
        ty = t.cy * 16f;
    }

    private Region.Settlement nearestTown(float x, float y, int not) {
        Region.Settlement best = null;
        float bd = Float.MAX_VALUE;
        for (Region.Settlement s : w.r.settlements) {
            if (s.id == not || s.kind != Region.S_CITY && s.kind != Region.S_TOWN) continue;
            float ddx = s.cx * 16f - x, ddy = s.cy * 16f - y, dd = ddx * ddx + ddy * ddy;
            if (dd < bd) {
                bd = dd;
                best = s;
            }
        }
        return best;
    }

    /** The bridge nearest the capital, soldiers and sandbags on it, and the hordes to come from its far side. */
    private void setupBridge() {
        Region r = w.r;
        int cx = (int) (tx / 16), cy = (int) (ty / 16), best = Integer.MAX_VALUE;
        int lim = Math.min(400, Math.max(r.W, r.H));
        for (int y = cy - lim; y <= cy + lim; y += 3)
            for (int x = cx - lim; x <= cx + lim; x += 3) {
                if (x < 0 || y < 0 || x >= r.W || y >= r.H) continue;
                int d = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                if (d >= best || r.tileAtPx(x * 16 + 8, y * 16 + 8) != Tile.BRIDGE) continue;
                best = d;
                bx = x * 16 + 8;
                by = y * 16 + 8;
            }
        if (bx < 0) {
            // no bridge on this map: the main road into the capital stands for it
            bx = tx + r.px() * 0.08f;
            by = ty;
        }
        float[] p = Setup.landNear(w, bx + (tx - bx) * 0.1f, by + (ty - by) * 0.1f, 60, 81);
        Squads.Squad a = Tools.placeSquad(w, "rifleman", 8, p[0], p[1]);
        Squads.Squad b = Tools.placeSquad(w, "gunner", 4, p[0] + 20, p[1] + 10);
        if (a != null) a.player = true;
        if (b != null) b.player = true;
    }

    /** A column of soldiers at the capital, sent to the nearest town. */
    private void setupConvoy() {
        Region.Settlement to = nearestTown(tx, ty, targetTown);
        if (to == null) to = w.r.city();
        dx = to.cx * 16f;
        dy = to.cy * 16f;
        float[] p = Setup.landNear(w, tx, ty, 80, 83);
        Squads.Squad s = Tools.placeSquad(w, "rifleman", 10, p[0], p[1]);
        if (s != null) {
            s.player = true;
            s.label = "The convoy";
            convoy = s.id;
            Tools.orderSquad(w, s, dx, dy);
        }
    }

    // ------------------------------------------------------------------ the player's verbs

    Object act(int op, int arg) {
        switch (op) {
            case OP_MODS: {
                int was = mods;
                mods = arg & ((1 << MODS) - 1);
                applyMods(mods & ~was);
                return Boolean.TRUE;
            }
            case OP_MISSIONS:
                missionsOn = arg != 0;
                if (missionsOn && nextMissionAt <= 0) nextMissionAt = w.time + 20;
                return Boolean.TRUE;
            case OP_DROP:
                for (Mission m : missions)
                    if (m.id == arg && m.state == 0) {
                        m.state = 3;
                        return Boolean.TRUE;
                    }
                return Boolean.FALSE;
            default: return Boolean.FALSE;
        }
    }

    /** What a modifier changes at once (the rest is read where it matters: undo, strikes, hordes, income). */
    private void applyMods(int added) {
        if ((added & M_FAST) != 0) w.rules.set(Rules.Z_SPEED, 4);
        if ((added & M_FOG) != 0) w.rules.set(Rules.WEATHER, 5);
        if ((added & M_DOUBLE) != 0) for (Strategic.Horde h : w.strat.hordes) if (h.alive) h.count *= 2;
        if ((added & M_BUDGET) != 0) {
            w.rules.set(Rules.OUTSIDE, 0);
            Stakes s = w.stakes;
            if (s.on) {
                s.money *= 0.5f;
                s.ammo *= 0.5f;
                s.fuel *= 0.5f;
                s.reserves /= 2;
            }
        }
        hordesSeen = w.strat.hordes.size();
    }

    public boolean has(int m) {
        return enabled && (mods & m) != 0;
    }

    /** An order this game's modifiers don't allow. */
    boolean refuses(int kind) {
        return kind == Actions.STRIKE && has(M_NOAIR);
    }

    /** The share of income left (budget cuts). */
    float income() {
        return has(M_BUDGET) ? 0.5f : 1f;
    }

    // ------------------------------------------------------------------ each game second

    @Override
    public void update(float dt) {
        seconds++;
        // (double hordes: each new horde is doubled where it forms, Strategic.formHorde and Tools.paintHorde)
        hordesSeen = w.strat.hordes.size();
        if (seconds % 5 == 0) feats();
        if (def != null && !finished) {
            if (w.ended) {
                finish(w.won, null, null);
            } else {
                pacing();
                judge();
            }
        }
        if (missionsOn && !w.ended) missions();
    }

    public double elapsed() {
        return w.time - start;
    }

    public double left() {
        return def == null ? 0 : Math.max(0, def.limit - elapsed());
    }

    // ------------------------------------------------------------------ pacing

    private void pacing() {
        double f = elapsed() / Math.max(1, def.limit);
        int want = f >= 0.72 ? 2 : f >= 0.3 ? 1 : 0;
        if (def.kind == K_CLEAR) want = Math.min(want, 1); // (to clear, the clock is the enemy: no hordes)
        while (phase < want) {
            phase++;
            if (phase == 1) {
                w.news.headline(def.kind == K_CLEAR ? "The clock is running: " + clock(left()) + " left" : "The threat is rising: hordes are forming", tx, ty);
                if (def.waveSize > 0) horde(0, def.waveSize / 2);
            } else {
                w.news.headline("THE FINAL WAVE: " + def.waves + (def.waves == 1 ? " horde is" : " hordes are") + " coming. Hold on!", tx, ty);
                for (int k = 0; k < def.waves; k++) horde(k + 1, def.waveSize);
            }
        }
    }

    /** A horde from a side of the target (a hash of the seed and its number picks which). */
    private void horde(int n, int size) {
        if (size <= 0) return;
        float px = w.r.px();
        double a = Rng.unit(w.seed, n, 801) * 6.283;
        float d = px * 0.28f;
        float x = tx + (float) Math.cos(a) * d, y = ty + (float) Math.sin(a) * d;
        if (bx >= 0) {
            // at the bridge: from its far side
            float ddx = bx - tx, ddy = by - ty, dl = (float) Math.sqrt(ddx * ddx + ddy * ddy) + 1;
            x = bx + ddx / dl * px * 0.15f + (float) Math.cos(a) * px * 0.04f;
            y = by + ddy / dl * px * 0.15f + (float) Math.sin(a) * px * 0.04f;
        }
        x = Math.max(px * 0.03f, Math.min(px * 0.97f, x));
        y = Math.max(px * 0.03f, Math.min(px * 0.97f, y));
        float[] p = Setup.landNear(w, x, y, px * 0.05f, 803 + n);
        Actions.scripted(w, Actions.HORDE, new float[]{p[0], p[1]}, new int[]{size}, null);
    }

    // ------------------------------------------------------------------ the scenario's goal

    /** People lost (bitten or killed, police and soldiers too), as Script counts them. */
    public long losses() {
        Stats s = w.stats;
        long n = s.civDeaths + s.civTurned;
        for (int v : s.armedDeaths) n += v;
        return n;
    }

    public float lossShare() {
        return losses() / (float) Math.max(1, w.stats.startPeople);
    }

    /** The share of the target town lost. */
    public float townLost() {
        if (targetTown < 0) return 0;
        Region.Settlement t = w.r.settlements.get(targetTown);
        return w.stats.lostBySettlement[targetTown] / (float) Math.max(1, t.residents);
    }

    /** The share of the target town got out (left the country or reached another town). */
    public float evacShare() {
        if (targetTown < 0) return 0;
        Strategic st = w.strat;
        long n = st.outBy[targetTown];
        for (int b = 0; b < st.refuge.length; b++) if (b != targetTown) n += st.refuge[targetTown][b];
        return n / (float) Math.max(1, w.r.settlements.get(targetTown).residents);
    }

    public Squads.Squad convoySquad() {
        if (convoy < 0 || convoy >= w.sq.list.size()) return null;
        Squads.Squad s = w.sq.get(convoy);
        return s.alive && s.n > 0 ? s : null;
    }

    /** The convoy's distance to its goal (pixels), or -1 when it's gone. */
    public float convoyLeft() {
        Squads.Squad s = convoySquad();
        if (s == null) return -1;
        float best = Float.MAX_VALUE;
        for (int k = 0; k < s.n; k++) {
            int m = s.mem[k];
            byte l = w.e.loc[m];
            if (l != Ents.FREE && l != Ents.ABOARD && l != Ents.INSIDE || w.e.kind[m] == Ents.ZOMBIE) continue;
            float ddx = w.e.x[m] - dx, ddy = w.e.y[m] - dy;
            best = Math.min(best, (float) Math.sqrt(ddx * ddx + ddy * ddy));
        }
        return best == Float.MAX_VALUE ? -1 : best;
    }

    private void judge() {
        if (w.time < start + 1) return;
        if (def.contain && w.plan.enabled && !w.plan.zeroOut) {
            // (patient zero hasn't come yet: only the clock can end it)
            if (elapsed() >= def.limit) finish(true, "Nothing came", "Patient zero never showed up in time.");
            return;
        }
        boolean late = elapsed() >= def.limit;
        String town = targetTown >= 0 ? w.r.settlements.get(targetTown).name : "the town";
        switch (def.kind) {
            case K_CLEAR:
                if (seconds > 30 && w.totalZombies() == 0) finish(true, "Contained", "Every one of the dead is down in " + clock(elapsed()) + ".");
                else if (late) finish(false, "Out of time", News.num(w.totalZombies()) + " of the dead are still loose: it has spread beyond " + town + ".");
                break;
            case K_HOLD:
                if (townLost() > def.cap) finish(false, town + " has fallen", "More than " + pct(def.cap) + " of " + town + "'s people are lost, " + clock(elapsed()) + " in.");
                else if (late) finish(true, town + " held", "You held " + town + " to the end. " + pct(townLost()) + " of its people were lost.");
                break;
            case K_EVAC:
                if (evacShare() >= def.cap) finish(true, "Evacuated", pct(evacShare()) + " of " + town + " got out in time, " + clock(elapsed()) + " in.");
                else if (late) finish(false, "The last ferry sailed", "Only " + pct(evacShare()) + " of " + town + " got out.");
                break;
            case K_ESCORT: {
                float d = convoyLeft();
                if (d < 0) finish(false, "The convoy was lost", "The last of the convoy fell on the road, " + clock(elapsed()) + " in.");
                else if (d < 260) finish(true, "The convoy got through", "The samples reached safety in " + clock(elapsed()) + ".");
                else if (late) finish(false, "Too slow", "The convoy was still on the road when the clock ran out.");
                break;
            }
            case K_LOSSES:
                if (losses() > def.cap) finish(false, "Too many lost", News.num((int) Math.min(Integer.MAX_VALUE, losses())) + " lives lost, more than the " + News.num((int) def.cap) + " allowed.");
                else if (late) finish(true, "You kept it down", "Only " + News.num((int) losses()) + " lives lost in " + clock(def.limit) + ".");
                break;
            case K_SAVE: {
                float saved = 1 - lossShare();
                if (saved < def.cap) finish(false, "Too many lost", "Only " + pct(saved) + " saved. The goal was " + pct(def.cap) + ".");
                else if (late) finish(true, "People saved", pct(saved) + " of everyone saved.");
                break;
            }
            case K_KEEP_IN: {
                int out = outsideTown();
                if (out >= 0) finish(false, "It got out", "The dead reached " + w.r.settlements.get(out).name + ", " + clock(elapsed()) + " in.");
                else if (w.totalZombies() == 0) finish(true, "Contained", "Every one of the dead is down in " + clock(elapsed()) + ".");
                else if (late) finish(true, "Kept inside", "The dead never left " + town + ".");
                break;
            }
            case K_NO_REACH:
                if (targetTown >= 0 && w.stats.zBySettlement[targetTown] > 0) finish(false, "It reached " + town, "The dead got into " + town + ", " + clock(elapsed()) + " in.");
                else if (w.totalZombies() == 0) finish(true, "Contained", "Every one of the dead is down in " + clock(elapsed()) + ".");
                else if (late) finish(true, town + " is safe", "No infected reached " + town + ".");
                break;
            case K_SURVIVE:
                if (w.playerEnt >= 0 && !w.playerAlive()) finish(false, "You didn't make it", "You lasted " + clock(elapsed()) + ".");
                else if (late) finish(true, "You survived", "Seven days, and you're still standing.");
                break;
            default:
        }
    }

    /** K_KEEP_IN: a town other than the target with the dead in it, or -1. */
    int outsideTown() {
        int[] z = w.stats.zBySettlement;
        for (int k = 0; k < z.length; k++) if (k != targetTown && z[k] > 0) return k;
        return -1;
    }

    /** A containment mission's score (set at the end): lives saved, money left over, and time. */
    public int score;

    /** The score's parts: {saved share 0..1, money left $M, minutes}. */
    public float[] scoreParts() {
        return new float[]{1 - lossShare(), w.plan.enabled ? w.plan.moneyLeft() : 0, endMinutes};
    }

    int computeScore(boolean win) {
        float[] p = scoreParts();
        int sc = Math.round(p[0] * 1000) + Math.round(p[1] * 10);
        if (win && def != null) sc += Math.round(Math.max(0, def.limit - p[2]) / Math.max(1f, def.limit) * 300);
        return win ? sc : sc / 2;
    }

    /** The end of the scenario: the stars and the medals; title null when another part of the game ended it. */
    void finish(boolean win, String title, String text) {
        if (finished) return;
        finished = true;
        endMinutes = (float) elapsed();
        stars = win ? rate() : 0;
        if (def != null && def.contain) score = computeScore(win);
        if (title != null) {
            w.ended = true;
            w.won = win;
            w.endTitle = title;
            w.endText = text;
            w.news.headline(title, -1, -1);
        }
        if (win) {
            boolean anyFell = false;
            for (int k = 0; k < w.stats.rec.townHow.length; k++) if (w.stats.rec.townHow[k] != Records.T_NONE) anyFell = true;
            if (!anyFell) award(MD_NO_TOWN);
            if ((def.extra & X_BRIDGE) != 0) award(MD_BRIDGE);
            if (stars >= 3) award(MD_FLAWLESS);
            if (endMinutes < def.limit * 0.5f && def.kind != K_HOLD && def.kind != K_LOSSES && def.kind != K_SURVIVE) award(MD_SPEED);
            if (has(M_ONELIFE)) award(MD_IRON);
            if (Integer.bitCount(mods) >= 3) award(MD_HARD);
            if (def.rules.contains(Rules.TIME + ":2")) award(MD_NIGHT);
            if (losses() < 100) award(MD_STEADY);
        }
    }

    /** One to three stars for a win. */
    int rate() {
        if (def.kind == K_SURVIVE) {
            int p = w.playerEnt;
            if (p < 0 || !w.playerAlive()) return 1;
            boolean bitten = (w.e.flags[p] & Ents.F_INFECTED) != 0;
            return bitten ? 1 : w.e.hp[p] >= w.e.maxHp[p] * 0.5f ? 3 : 2;
        }
        float l = lossShare();
        int s = l <= def.a3 ? 3 : l <= def.a2 ? 2 : 1;
        if (def.kind == K_CLEAR && s == 3 && endMinutes > def.limit * 0.6f) s = 2; // (three stars for a quick job)
        if (def.kind == K_EVAC && s >= 2 && evacShare() < def.cap * 1.25f && endMinutes > def.limit * 0.8f) s--;
        return Math.max(1, s);
    }

    // ------------------------------------------------------------------ medals

    private void feats() {
        long saved = (long) w.strat.evacuatedOut + w.strat.evacuatedArrived;
        if (saved >= 1000000) award(MD_SAVED);
        if (w.stats.zombieKills >= 10000) award(MD_KILLS);
        if (w.stats.zombieKills >= 100) award(MD_HUNDRED);
        if (missionsDone >= 1) award(MD_FIRST);
        if (missionsDone >= 5) award(MD_FIVE);
        if (def != null && (def.extra & X_BLACKOUT) != 0 && !lightsBack) {
            for (Region.Facility f : w.r.facilities)
                if (f.kind == Region.F_POWER && w.strat.online(f.id)) {
                    lightsBack = true;
                    award(MD_LIGHTS);
                }
        }
    }

    void award(int m) {
        if (medals[m]) return;
        medals[m] = true;
        medalAt[m] = (float) w.time;
        medalSeq++;
        notes.add("Medal: " + MEDAL_NAMES[m] + " (" + MEDAL_DESC[m].toLowerCase() + ")");
        w.stats.event("Medal: " + MEDAL_NAMES[m], -1, -1);
    }

    public int medalCount() {
        int n = 0;
        for (boolean b : medals) if (b) n++;
        return n;
    }

    // ------------------------------------------------------------------ side missions

    public int openMissions() {
        int n = 0;
        for (Mission m : missions) if (m.state == 0) n++;
        return n;
    }

    private void missions() {
        for (Mission m : missions) if (m.state == 0) check(m);
        if (w.time >= nextMissionAt && openMissions() < 2 && w.totalZombies() > 20) {
            int salt = nextMission;
            nextMissionAt = w.time + 25 + Rng.hashInt(w.seed, salt, 811, 30);
            int first = Rng.hashInt(w.seed, salt, 812, 3);
            for (int k = 0; k < 3; k++) if (offer((first + k) % 3)) break;
        }
        // (the list keeps the latest few)
        while (missions.size() > 12) {
            int drop = -1;
            for (int k = 0; k < missions.size() && drop < 0; k++) if (missions.get(k).state != 0) drop = k;
            if (drop < 0) break;
            missions.remove(drop);
        }
    }

    /** Zombies in a sector: those simulated one by one there and those counted indoors. */
    private int zIn(int s) {
        return w.sp.secZ[s] + w.sec.zIn[s];
    }

    private boolean offer(int kind) {
        Region r = w.r;
        int n = w.sec.n;
        int s0 = Rng.hashInt(w.seed, nextMission, 813, n);
        Mission m = new Mission();
        m.kind = kind;
        m.at = w.time;
        switch (kind) {
            case MS_RESCUE: {
                // a bus stranded among the dead in a town
                for (int k = 0; k < n; k++) {
                    int s = (s0 + k) % n;
                    int st = w.sec.settlement[s];
                    if (st < 0 || zIn(s) < 4 || w.sp.secCiv[s] + w.sec.popIn[s] < 20) continue;
                    float[] p = Setup.landNear(w, w.sec.cx(s), w.sec.cy(s), 80, 815 + nextMission);
                    m.x = p[0];
                    m.y = p[1];
                    m.place = s;
                    m.due = w.time + 120;
                    m.title = "Rescue the stranded bus in " + r.settlements.get(st).name;
                    Actions.scripted(w, Actions.VEHICLE, new float[]{p[0], p[1]}, null, "bus");
                    return add(m);
                }
                return false;
            }
            case MS_HOSPITAL: {
                for (int k = 0; k < r.facilities.size(); k++) {
                    Region.Facility f = r.facilities.get((s0 + k) % r.facilities.size());
                    if (f.kind != Region.F_HOSPITAL || !w.strat.online(f.id) || f.settlement < 0) continue;
                    if (w.stats.zBySettlement[f.settlement] < 5) continue;
                    m.place = f.id;
                    m.x = f.x;
                    m.y = f.y;
                    m.due = w.time + 120;
                    m.title = "Hold " + Names.readable(f.name) + " for 2 hours";
                    return add(m);
                }
                return false;
            }
            default: {
                // a stretch of road out of town where the dead gather
                for (int k = 0; k < n; k++) {
                    int s = (s0 + k) % n;
                    if (w.sec.settlement[s] >= 0 || zIn(s) < 6) continue;
                    m.place = s;
                    m.x = w.sec.cx(s);
                    m.y = w.sec.cy(s);
                    m.due = w.time + 180;
                    List<Integer> near = new ArrayList<Integer>();
                    float reach = Tile.SIZE * r.sect * 1.6f;
                    for (int q = 0; q < n; q++) {
                        float ddx = w.sec.cx(q) - m.x, ddy = w.sec.cy(q) - m.y;
                        if (ddx * ddx + ddy * ddy <= reach * reach) near.add(q);
                    }
                    m.sectors = new int[near.size()];
                    for (int q = 0; q < m.sectors.length; q++) m.sectors[q] = near.get(q);
                    Region.Settlement t = nearestTown(m.x, m.y, -1);
                    m.title = "Clear the highway" + (t == null ? "" : " near " + t.name);
                    return add(m);
                }
                return false;
            }
        }
    }

    private boolean add(Mission m) {
        m.id = nextMission++;
        missions.add(m);
        notes.add("Side mission: " + m.title);
        return true;
    }

    private void check(Mission m) {
        boolean late = w.time >= m.due;
        switch (m.kind) {
            case MS_RESCUE: {
                boolean reached = false;
                Ents e = w.e;
                for (int i = 0; i < e.top && !reached; i++) {
                    if (e.loc[i] != Ents.FREE && e.loc[i] != Ents.ABOARD || e.kind[i] != Ents.COP && e.kind[i] != Ents.SOLDIER) continue;
                    float ddx = e.x[i] - m.x, ddy = e.y[i] - m.y;
                    if (ddx * ddx + ddy * ddy < 160 * 160) reached = true;
                }
                m.prog = (float) ((w.time - m.at) / (m.due - m.at));
                if (reached) done(m);
                else if (late) failed(m);
                break;
            }
            case MS_HOSPITAL:
                m.prog = (float) ((w.time - m.at) / (m.due - m.at));
                if (!w.strat.online(m.place)) failed(m);
                else if (late) done(m);
                break;
            default: {
                int z = 0;
                for (int s : m.sectors) z += zIn(s);
                m.prog = z == 0 ? 1 : 0;
                if (z == 0) done(m);
                else if (late) failed(m);
            }
        }
    }

    private void done(Mission m) {
        m.state = 1;
        m.prog = 1;
        missionsDone++;
        w.gov.trust = Math.min(100, w.gov.trust + 4);
        String reward = "+4 trust";
        Stakes s = w.stakes;
        if (s.on) {
            s.money += 12;
            if (s.strikes < s.strikesMax) s.strikes++;
            reward += ", $12M and an air strike";
        }
        notes.add("Side mission done: " + m.title + " (" + reward + ")");
        w.stats.event("Side mission done: " + m.title, m.x, m.y);
    }

    private void failed(Mission m) {
        m.state = 2;
        missionsFailed++;
        notes.add("Side mission failed: " + m.title);
    }

    // ------------------------------------------------------------------ words for the interface

    public static String clock(double minutes) {
        int mins = (int) Math.max(0, minutes);
        int d = mins / DAY, h = mins % DAY / 60, m = mins % 60;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + (m < 10 ? "0" : "") + m + "m";
        return m + "m";
    }

    static String pct(float f) {
        return Math.round(f * 100) + "%";
    }

    /** The scenario's goal and how it stands, in a line (null without a scenario). */
    public String objective() {
        if (def == null) return null;
        String town = targetTown >= 0 ? w.r.settlements.get(targetTown).name : "";
        if (def.contain && w.plan.enabled && w.plan.active) return "Plan, then start the outbreak";
        if (def.contain && w.plan.enabled && !w.plan.zeroOut) return "Patient zero comes in " + clock(w.plan.zeroAt - w.time);
        switch (def.kind) {
            case K_CLEAR: return "Clear the dead: " + News.num(w.totalZombies()) + " left";
            case K_HOLD: return "Hold " + town + ": " + pct(townLost()) + " lost of " + pct(def.cap) + " allowed";
            case K_EVAC: return "Evacuate " + town + ": " + pct(evacShare()) + " of " + pct(def.cap);
            case K_ESCORT: {
                float d = convoyLeft();
                return d < 0 ? "The convoy is lost" : "Escort the convoy: " + Math.round(d * 1.5f / 1000f * 10) / 10f + " km to go";
            }
            case K_LOSSES: return "Keep losses down: " + News.num((int) losses()) + " of " + News.num((int) def.cap);
            case K_SAVE: return "Save " + pct(def.cap) + ": " + pct(1 - lossShare()) + " safe";
            case K_KEEP_IN: return w.plan.enabled && !w.plan.zeroOut ? "Waiting for patient zero" : "Keep it inside " + town;
            case K_NO_REACH: return "Keep it out of " + town;
            default: return "Stay alive: day " + (int) (elapsed() / DAY + 1) + " of 7";
        }
    }

    /** 0..1: how far along the objective is (for the tracker's bar). */
    public float objectiveProgress() {
        if (def == null) return 0;
        switch (def.kind) {
            case K_EVAC: return Math.min(1, evacShare() / Math.max(0.01f, def.cap));
            case K_HOLD: case K_LOSSES: case K_SURVIVE: return (float) Math.min(1, elapsed() / def.limit);
            default: return (float) Math.min(1, elapsed() / def.limit);
        }
    }

    @Override
    public String status() {
        String o = objective();
        return o == null ? null : o + " (" + clock(left()) + " left)";
    }

    // ------------------------------------------------------------------ save and load

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(2);
        o.writeInt(mods);
        o.writeBoolean(missionsOn);
        o.writeUTF(def == null ? "" : def.id);
        o.writeDouble(start);
        o.writeInt(targetTown);
        o.writeFloat(tx);
        o.writeFloat(ty);
        o.writeFloat(bx);
        o.writeFloat(by);
        o.writeFloat(dx);
        o.writeFloat(dy);
        o.writeInt(convoy);
        o.writeInt(phase);
        o.writeBoolean(finished);
        o.writeInt(stars);
        o.writeFloat(endMinutes);
        for (int k = 0; k < MEDALS; k++) {
            o.writeBoolean(medals[k]);
            o.writeFloat(medalAt[k]);
        }
        o.writeInt(nextMission);
        o.writeInt(missionsDone);
        o.writeInt(missionsFailed);
        o.writeDouble(nextMissionAt);
        o.writeInt(hordesSeen);
        o.writeInt(seconds);
        o.writeBoolean(lightsBack);
        o.writeInt(medalSeq);
        o.writeInt(missions.size());
        for (Mission m : missions) {
            o.writeInt(m.id);
            o.writeInt(m.kind);
            o.writeInt(m.place);
            o.writeInt(m.state);
            o.writeFloat(m.x);
            o.writeFloat(m.y);
            o.writeFloat(m.prog);
            o.writeDouble(m.at);
            o.writeDouble(m.due);
            o.writeUTF(m.title);
            o.writeInt(m.sectors.length);
            for (int s : m.sectors) o.writeInt(s);
        }
        o.writeInt(score);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        int ver = in.readInt();
        mods = in.readInt();
        missionsOn = in.readBoolean();
        String id = in.readUTF();
        def = def(id);
        start = in.readDouble();
        targetTown = in.readInt();
        tx = in.readFloat();
        ty = in.readFloat();
        bx = in.readFloat();
        by = in.readFloat();
        dx = in.readFloat();
        dy = in.readFloat();
        convoy = in.readInt();
        phase = in.readInt();
        finished = in.readBoolean();
        stars = in.readInt();
        endMinutes = in.readFloat();
        for (int k = 0; k < MEDALS; k++) {
            medals[k] = in.readBoolean();
            medalAt[k] = in.readFloat();
        }
        nextMission = in.readInt();
        missionsDone = in.readInt();
        missionsFailed = in.readInt();
        nextMissionAt = in.readDouble();
        hordesSeen = in.readInt();
        seconds = in.readInt();
        lightsBack = in.readBoolean();
        medalSeq = in.readInt();
        missions.clear();
        int n = in.readInt();
        for (int k = 0; k < n; k++) {
            Mission m = new Mission();
            m.id = in.readInt();
            m.kind = in.readInt();
            m.place = in.readInt();
            m.state = in.readInt();
            m.x = in.readFloat();
            m.y = in.readFloat();
            m.prog = in.readFloat();
            m.at = in.readDouble();
            m.due = in.readDouble();
            m.title = in.readUTF();
            m.sectors = new int[in.readInt()];
            for (int q = 0; q < m.sectors.length; q++) m.sectors[q] = in.readInt();
            missions.add(m);
        }
        score = ver >= 2 ? in.readInt() : 0;
    }
}
