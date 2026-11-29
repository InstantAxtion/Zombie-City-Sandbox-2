package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Hold the base: one place on the map (a town square, a compound, a farm, a police station, a mall, a prison or an
 * island), a budget of supplies and a few defenders. Between waves the player builds (walls, barricades, gates,
 * sandbags, wire, machine guns, watchtowers, floodlights, generators, crates), repairs, sends scavengers out and
 * takes in survivors; then the dead come from the edges in growing waves, harder at night. A module only in games
 * of that mode (World.enableBase), so other games and their saves are exactly as before. Every change the player
 * makes is an Actions.BASE event, every wave comes from the seed and the wave's number: a game replays exactly.
 */
public final class Base extends Module {
    // ------------------------------------------------------------------ tuning

    /** Shooting in the dark (a base at night, away from a floodlight that has power). */
    public static final float DARK_AIM = 0.6f;
    /** On a watchtower: steadier (a marksman much more so) and further. */
    public static final float TOWER_AIM = 1.25f, TOWER_MARKSMAN = 1.5f, TOWER_RANGE = 1.4f;
    /** Game seconds to build before the first wave and between waves. */
    public static final float FIRST_BUILD = 240, BUILD_TIME = 150;
    /** A wave that goes on this long with few left ends: the stragglers drift off. */
    static final float WAVE_MAX = 260;
    /** How far out the dead gather (beyond the base's edge), and how long a wave takes to arrive. */
    static final float SPAWN_OUT = 560, SPAWN_SECONDS = 30;
    /** A scavenging trip, game seconds. */
    static final float TRIP = 100;
    /** A base's machine gun comes with a few belts, not a depot's worth: repairs bring more. */
    static final float MG_BELT = 900;

    static float full(int kind) {
        return kind == Defences.MG ? MG_BELT : Defences.STOCK[kind];
    }

    public static final int ARM_COST = 30, WAVES_DEFAULT = 10;

    // ------------------------------------------------------------------ the places

    public static final int SITE_TOWN = 0, SITE_COMPOUND = 1, SITE_FARM = 2, SITE_POLICE = 3, SITE_MALL = 4, SITE_PRISON = 5, SITE_ISLAND = 6, SITES = 7;
    public static final String[] SITE_IDS = {"town", "compound", "farm", "police", "mall", "prison", "island"};
    public static final String[] SITE_NAMES = {"Town square", "Compound", "Farm", "Police station", "Mall", "Prison", "Island"};
    static final int[] SITE_R = {170, 150, 150, 140, 180, 190, 160};
    static final int[] SITE_SUPPLIES = {400, 360, 440, 380, 400, 420, 370};
    /**
     * How big each place's waves are against the formula's, so every start lands near the same number of waves held
     * (the dead come at the walls and smash through them, so a ring holds the later waves only so long). The
     * difference grows from the fourth wave to the ninth, so the first nights are as hard everywhere.
     */
    static final float[] SITE_WAVE = {0.65f, 0.65f, 0.55f, 0.7f, 0.6f, 0.6f, 0.65f};

    /** Wave n's size at this place against the formula's (BaseTests.main is the probe that set the numbers). */
    float siteWave(int n) {
        float extra = SITE_WAVE[Math.max(0, site)] - 1;
        return 1 + extra * Math.max(0, Math.min(1, (n - 3) / 6f));
    }
    static final int[] SITE_PEOPLE = {6, 3, 5, 4, 6, 2, 4};
    /** Who holds it at the start: unit*count, by squad. */
    static final String[][] SITE_FORCE = {{"guard*3", "patrol*2"}, {"rifleman*3", "gunner*1"}, {"guard*4"}, {"patrol*4"},
            {"guard*2", "patrol*2"}, {"guard*4", "patrol*1"}, {"guard*3", "rifleman*1"}};
    static final String[] SITE_WHO = {"survivors and police", "soldiers", "armed survivors", "police officers", "survivors and police",
            "guards", "survivors and a soldier"};

    // ------------------------------------------------------------------ what can be built

    public static final int I_WALL = 0, I_BARRICADE = 1, I_GATE = 2, I_SANDBAGS = 3, I_WIRE = 4, I_MG = 5, I_TOWER = 6, I_LIGHT = 7,
            I_GENERATOR = 8, I_AMMO = 9, I_MEDKIT = 10, ITEMS = 11;
    public static final String[] ITEM_NAMES = {"Wall", "Barricade", "Gate", "Sandbags", "Razor wire", "MG nest", "Watchtower", "Floodlight",
            "Generator", "Ammo crate", "Medkit"};
    public static final String[] ITEM_IDS = {"wall", "barricade", "gate", "sandbags", "wire", "mg", "tower", "light", "generator", "ammo", "medkit"};
    /** Supplies: walls, barricades and gates per tile laid; the rest each. */
    public static final int[] COST = {3, 1, 2, 6, 8, 45, 35, 15, 30, 20, 15};
    static final int[] ITEM_DEF = {-1, -1, -1, Defences.SANDBAGS, Defences.WIRE, Defences.MG, Defences.TOWER, Defences.LIGHT,
            Defences.GENERATOR, Defences.AMMO, Defences.MEDKIT};
    public static final String[] ITEM_HELP = {
            "Drag to build a wall: zombies must smash through it (strong)",
            "Drag to build a barricade: cheap, zombies break it quicker",
            "Drag to build a gate: open between waves, shut during them",
            "Tap: sandbags, cover for defenders behind them",
            "Tap: razor wire slows and cuts zombies",
            "Tap: a machine-gun nest with its own gunner",
            "Tap: a watchtower; defenders on it see further and shoot better",
            "Tap: a floodlight lights the night (needs a generator near)",
            "Tap: a generator powers floodlights for a night",
            "Tap: an ammo crate restocks defenders near it",
            "Tap: a medkit patches up defenders near it"};

    // ------------------------------------------------------------------ the player's verbs (Actions.BASE)

    public static final int OP_BUILD = 1, OP_START = 2, OP_REPAIR = 3, OP_HOLD = 4, OP_FALLBACK = 5, OP_SORTIE = 6, OP_SCAVENGE = 7,
            OP_TAKE_IN = 8, OP_ARM = 9;

    public static final int BUILD = 0, WAVE = 1, OVER = 2;
    public static final int ORD_HOLD = 0, ORD_FALLBACK = 1, ORD_SORTIE = 2;

    public boolean enabled;
    public int site = -1;
    public float cx, cy, radius;
    public int supplies, people, wave, phase, goal = WAVES_DEFAULT, difficulty = 1;
    /** Game seconds to the next wave (build), or since the wave began. */
    public float timer, waveT;
    /** Where the next (or this) wave comes from: angles, and the places it gathers. */
    public int dirN;
    public final float[] dirA = new float[4], spawnX = new float[4], spawnY = new float[4];
    public int waveSize, waveAlive, spawnLeft;
    public boolean nightWave;
    private float spawnAcc;
    private int spawned;
    private int[] wEnt = new int[256], wUid = new int[256];
    private int wN;
    /** The defenders: squads by id and label (a dead squad's slot can be reused by another). */
    public final List<Integer> squads = new ArrayList<Integer>();
    public final List<String> squadLabels = new ArrayList<String>();
    public int order;
    /** Survivors waiting at the gate. */
    public int arrivals;
    /** The numbers for the HUD and the report. */
    public int defenders, startDefenders, defendersLost, peopleLost, saved, scavenged, kills, spentTotal, wavesHeld, trips, teamsLost;
    private int killsAtStart, lastDefenders;
    private float overrunT;
    /** How long, in a wave, none of the defenders has been on the base's ground (lost out there, or stranded far off). */
    private float awayT;
    /** Seconds with nobody home in a wave before the base is taken. */
    static final float AWAY_MAX = 30;
    /** Each wave as it ended: its number, size, defenders and people lost, night (1) or day (0). */
    public final List<int[]> history = new ArrayList<int[]>();
    private int lostAtWave;

    /** Scavengers out: how many, where to, how long they've been gone. */
    public static final class Team {
        public int n, id;
        public float x, y, t;
    }

    public final List<Team> teams = new ArrayList<Team>();

    /** The tiles the base built: index, kind (I_WALL, I_BARRICADE, I_GATE), what was there before. */
    private int[] tIdx = new int[256], tKind = new int[256];
    private byte[] tOrig = new byte[256];
    public int tileN;

    /** The latest thing worth telling the player, and when (game seconds). */
    public String note = "";
    public double noteAt = -1;
    /** Why it ended (for the report). */
    public String endWhy = "";

    public Base(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "base";
    }

    // ------------------------------------------------------------------ setting up

    /** The site kind named by a scenario's origin ("base:police", "base:any:farm@0.4,0.6"), or -1. */
    public static int siteOf(String origin) {
        if (origin == null || !origin.startsWith("base:")) return -1;
        String o = origin.substring(5);
        if (o.startsWith("any:")) o = o.substring(4);
        int at = o.indexOf('@');
        if (at >= 0) o = o.substring(0, at);
        for (int k = 0; k < SITES; k++) if (SITE_IDS[k].equals(o)) return k;
        return SITE_TOWN;
    }

    /** The scenarios of the mode: the preset starts and the pick-anywhere one. Added to content in code. */
    static void addScenarios(Content c) {
        String[][] p = {
                {"base_police", "Police station", "base:police", "Hold the town's police station with four of its officers. Brick walls round the yard, a good start for walls and sandbags."},
                {"base_farm", "Farm", "base:farm", "A farm in open fields with a few armed survivors and plenty of supplies. Nothing stops them but what you build."},
                {"base_mall", "Mall", "base:mall", "The mall on the edge of town: room for many people, survivors and two officers to hold it, and a lot of doors."},
                {"base_prison", "Prison", "base:prison", "A prison and its guards. The fence is already up, supplies are short, and the dead come from every side sooner."},
                {"base_any", "Pick anywhere", "base:any:town", "Choose the kind of place and tap the map below to choose where. Your defenders and supplies depend on the place."}};
        for (String[] s : p) {
            if (c.scenario(s[0]) != null) continue;
            Content.Scenario sc = new Content.Scenario();
            sc.id = s[0];
            sc.name = s[1];
            sc.mode = "base";
            sc.origin = s[2];
            sc.goal = "base";
            sc.desc = s[3];
            sc.days = WAVES_DEFAULT;
            sc.role = "base";
            sc.zombies = 1; // (the difficulty: 0 easy, 1 normal, 2 hard)
            c.addBuilt(sc);
        }
    }

    /** Sets the base up at the start of a game (Setup): the place, its people, its supplies, the first wave's plan. */
    void setup(Content.Scenario sc) {
        site = siteOf(sc.origin);
        goal = sc.days;
        difficulty = sc.zombies >= 0 && sc.zombies <= 2 ? sc.zombies : 1;
        float[] at = place(sc.origin);
        cx = at[0];
        cy = at[1];
        radius = SITE_R[site];
        supplies = (int) (SITE_SUPPLIES[site] * supplyMul(difficulty));
        people = SITE_PEOPLE[site];
        // the people who lived round here are gone (fled the country): the place is the base's alone
        float clear = radius + SPAWN_OUT + 500;
        for (int s = 0; s < w.sec.n; s++) {
            float dx = w.sec.cx(s) - cx, dy = w.sec.cy(s) - cy;
            if (dx * dx + dy * dy > clear * clear || w.sec.popIn[s] == 0) continue;
            w.strat.leftCountry(w.sec.settlement[s], w.sec.popIn[s]);
            w.sec.popIn[w.sec.touch(s)] = 0;
        }
        w.act.touchPx(cx, cy);
        String[] force = SITE_FORCE[site];
        for (int k = 0; k < force.length; k++) {
            String[] u = force[k].split("\\*");
            double a = k * 6.283 / force.length + 0.5;
            float px = cx + (float) Math.cos(a) * radius * 0.35f, py = cy + (float) Math.sin(a) * radius * 0.35f;
            addSquad(u[0], Integer.parseInt(u[1]), px, py, k == 0 ? "1st team" : k == 1 ? "2nd team" : (k + 1) + "th team");
        }
        defenders = lastDefenders = startDefenders = countDefenders();
        phase = BUILD;
        timer = FIRST_BUILD;
        killsAtStart = w.stats.zombieKills;
        plan();
        tell("Build your defences: the first wave comes in " + (int) (timer / 60) + " hours");
    }

    /** Where the base stands: the place of its kind nearest the chosen point (the capital's middle if none). */
    float[] place(String origin) {
        Region r = w.r;
        Region.Settlement city = r.city();
        float ox = city.cx * 16f, oy = city.cy * 16f;
        int at = origin.indexOf('@');
        if (at >= 0) {
            String[] xy = origin.substring(at + 1).split(",");
            try {
                ox = Float.parseFloat(xy[0]) * r.px();
                oy = Float.parseFloat(xy[1]) * r.px();
            } catch (RuntimeException ignored) {
            }
        }
        float[] p = null;
        switch (site) {
            case SITE_POLICE: p = facilityNear(Region.F_POLICE, ox, oy); break;
            case SITE_PRISON: p = facilityNear(Region.F_PRISON, ox, oy); break;
            case SITE_COMPOUND: {
                p = facilityNear(Region.F_DEPOT, ox, oy);
                if (p == null) p = facilityNear(Region.F_FOODW, ox, oy);
                if (p == null) p = facilityNear(Region.F_BASE, ox, oy);
                break;
            }
            case SITE_MALL: {
                Region.Facility f = Setup.landmarkSite(w, "mall");
                if (f != null && at < 0) p = new float[]{f.x, f.y};
                if (p == null) p = facilityNear(Region.F_FOODW, ox, oy);
                if (p == null) p = facilityNear(Region.F_HALL, ox, oy);
                break;
            }
            case SITE_FARM: {
                // the edge of a village, in the fields
                Region.Settlement v = settlementNear(Region.S_VILLAGE, ox, oy, false);
                if (v != null) {
                    double a = Rng.unit(w.seed, 91, 3) * 6.283;
                    float d = v.radius * 16f + 120;
                    p = new float[]{v.cx * 16f + (float) Math.cos(a) * d, v.cy * 16f + (float) Math.sin(a) * d};
                }
                break;
            }
            case SITE_ISLAND: {
                Region.Settlement v = settlementNear(-1, ox, oy, true);
                if (v != null) p = new float[]{v.cx * 16f, v.cy * 16f};
                break;
            }
            default: {
                Region.Settlement v = settlementNear(Region.S_TOWN, ox, oy, false);
                if (v != null && at < 0) p = new float[]{v.cx * 16f, v.cy * 16f};
                else if (at >= 0) p = new float[]{ox, oy};
            }
        }
        if (p == null) p = new float[]{ox, oy};
        float[] g = r.openGroundNear(p[0], p[1], false);
        return g != null ? g : p;
    }

    private float[] facilityNear(int kind, float x, float y) {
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
        return best == null ? null : new float[]{best.x, best.y};
    }

    /** The settlement of a kind (-1 any town or village) nearest (x, y); island: on other land than the capital's if any. */
    private Region.Settlement settlementNear(int kind, float x, float y, boolean island) {
        Region.Settlement best = null;
        float bd = Float.MAX_VALUE;
        int mainland = w.sec.land[w.r.sectorOfPx(w.r.city().cx * 16f, w.r.city().cy * 16f)];
        for (int pass = 0; pass < 2 && best == null; pass++)
            for (Region.Settlement s : w.r.settlements) {
                if (kind >= 0 ? s.kind != kind : s.kind != Region.S_TOWN && s.kind != Region.S_VILLAGE) continue;
                float sx = s.cx * 16f, sy = s.cy * 16f;
                if (island && pass == 0) {
                    int l = w.sec.land[w.r.sectorOfPx(sx, sy)];
                    if (l == mainland || l < 0) continue;
                }
                float d = (sx - x) * (sx - x) + (sy - y) * (sy - y);
                if (d < bd) {
                    bd = d;
                    best = s;
                }
            }
        return best;
    }

    private Squads.Squad addSquad(String unit, int n, float x, float y, String label) {
        Content.Unit u = w.c.unit(unit);
        if (u == null) u = w.c.unit("guard");
        if (u == null) return null;
        int faction = u.kind == Content.COP ? Ents.COP : Ents.SOLDIER;
        Squads.Squad s = w.sq.create(faction, -1, label);
        s.player = true;
        s.hold = 26;
        for (int k = 0; k < n; k++) {
            float[] p = w.r.openGroundNear(x + (k % 3) * 8 - 8, y + (k / 3) * 8, false);
            if (p == null) p = new float[]{x, y};
            int i = w.spawnUnit(u, p[0], p[1]);
            w.sq.add(s, i);
        }
        w.sq.order(s, Squads.O_HOLD, x, y);
        squads.add(s.id);
        squadLabels.add(label);
        return s;
    }

    /** The base's squad k if it is still standing, else null. */
    public Squads.Squad squad(int k) {
        int id = squads.get(k);
        if (id < 0 || id >= w.sq.list.size()) return null;
        Squads.Squad s = w.sq.get(id);
        return s.alive && squadLabels.get(k).equals(s.label) ? s : null;
    }

    /** Defenders standing (on the street, armed). */
    /** The defenders on the base's ground (not lost far out beyond it). */
    int defendersHome() {
        int n = 0;
        for (int k = 0; k < squads.size(); k++) {
            Squads.Squad s = squad(k);
            if (s == null) continue;
            for (int j = 0; j < s.n; j++) {
                int m = s.mem[j];
                if (w.e.loc[m] == Ents.FREE && w.e.armed(m) && inArea(w.e.x[m], w.e.y[m])) n++;
            }
        }
        return n;
    }

    public int countDefenders() {
        int n = 0;
        for (int k = 0; k < squads.size(); k++) {
            Squads.Squad s = squad(k);
            if (s == null) continue;
            for (int j = 0; j < s.n; j++) {
                int m = s.mem[j];
                if (w.e.loc[m] == Ents.FREE && w.e.armed(m)) n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ the waves

    /** The supplies at the start against normal: more when easy, fewer when hard. */
    static float supplyMul(int difficulty) {
        return difficulty == 0 ? 1.3f : difficulty == 2 ? 0.8f : 1;
    }

    /** How many come in wave n (by day): grows faster than linearly. */
    public static int waveSizeFor(int n, int difficulty, boolean night) {
        float s = 10 + 5 * n + 1.1f * n * n + 0.09f * n * n * n;
        s *= difficulty == 0 ? 0.7f : difficulty == 2 ? 1.35f : 1;
        if (night) s *= 1.45f;
        return Math.max(4, Math.round(s));
    }

    /** The kind of the k-th of wave n's dead: walkers at first, then runners, dogs, brutes, the armoured and giants. */
    Content.ZType typeFor(int n, int k, int size, boolean night) {
        int giants = n >= 5 ? 1 + (n - 5) / 2 : 0;
        int brutes = n >= 3 ? n - 1 + (night ? 2 : 0) : 0;
        int dogs = n >= 3 ? 3 + n / 2 : 0;
        String id;
        if (k < giants) id = "giant";
        else if (k < giants + brutes) id = "brute";
        else if (k < giants + brutes + dogs) id = "dog";
        else {
            float r = Rng.unit(w.seed, n * 4099L + k, 77);
            float runners = Math.min(0.4f, 0.06f * (n - 1)) + (night ? 0.12f : 0);
            float armoured = n >= 6 ? 0.1f : 0, bruisers = n >= 5 ? 0.08f : 0;
            id = r < runners ? "runner" : r < runners + armoured ? "armoured" : r < runners + armoured + bruisers ? "bruiser" : "walker";
        }
        Content.ZType t = w.c.ztype(id);
        return t != null ? t : w.c.ztypes.get(0);
    }

    /** Works out where the next wave comes from (shown to the player while they build). */
    void plan() {
        int n = wave + 1;
        dirN = n <= 2 ? 1 : n <= 5 ? 2 : n <= 9 ? 3 : 4;
        float a0 = Rng.unit(w.seed, n, 51) * 6.283f;
        for (int k = 0; k < dirN; k++) {
            float a = a0 + k * 6.283f / dirN + (Rng.unit(w.seed, n * 7 + k, 52) - 0.5f) * 0.6f;
            // the first angle (turning round) where there is ground to stand on
            float px = cx, py = cy;
            boolean found = false;
            for (int t = 0; t < 16 && !found; t++) {
                float aa = a + (t % 2 == 0 ? 1 : -1) * (t / 2) * 0.35f;
                for (int d = 0; d < 4 && !found; d++) {
                    float dd = radius + SPAWN_OUT - d * 90;
                    float qx = cx + (float) Math.cos(aa) * dd, qy = cy + (float) Math.sin(aa) * dd;
                    if (qx < 40 || qy < 40 || qx > w.r.px() - 40 || qy > w.r.px() - 40) continue;
                    if (!w.r.walkablePx(qx, qy)) continue;
                    px = qx;
                    py = qy;
                    a = aa;
                    found = true;
                }
            }
            if (!found) {
                float[] g = w.r.openGroundNear(cx + (float) Math.cos(a) * (radius + 200), cy + (float) Math.sin(a) * (radius + 200), false);
                if (g != null) {
                    px = g[0];
                    py = g[1];
                }
            }
            dirA[k] = a;
            spawnX[k] = px;
            spawnY[k] = py;
        }
    }

    /** A compass word for an angle (screen y grows south). */
    public static String compass(float a) {
        String[] c = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
        int k = Math.round(a / (float) (Math.PI / 4));
        return c[((k % 8) + 8) % 8];
    }

    /** "the north and the east" */
    public String fromWhere() {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < dirN; k++) {
            if (k > 0) b.append(k == dirN - 1 ? " and " : ", ");
            b.append(compass(dirA[k]));
        }
        return b.toString();
    }

    /** Whether the wave about to start (or on now) comes in the dark. */
    public boolean nightNext() {
        if (phase == WAVE) return nightWave;
        double t = w.time + timer;
        float h = (float) ((World.START_HOUR + t / 60.0) % 24.0);
        return h >= 20.5f || h < 5.5f;
    }

    private void startWave() {
        wave++;
        phase = WAVE;
        waveT = 0;
        nightWave = w.night();
        waveSize = Math.max(4, Math.round(waveSizeFor(wave, difficulty, nightWave) * siteWave(wave)));
        spawnLeft = waveSize;
        spawned = 0;
        spawnAcc = 0;
        wN = 0;
        lostAtWave = defendersLost + peopleLost;
        gates(true);
        String kinds = wave >= 6 ? ", giants among them" : wave >= 3 ? ", brutes and dogs among them" : wave >= 2 ? ", runners among them" : "";
        tell("Wave " + wave + (nightWave ? " in the dark" : "") + ": " + waveSize + " zombies from the " + fromWhere() + kinds);
        w.news.headline("Wave " + wave + ": " + waveSize + " zombies from the " + fromWhere(), cx, cy);
    }

    private void endWave() {
        wavesHeld = wave;
        int lost = defendersLost + peopleLost - lostAtWave;
        history.add(new int[]{wave, waveSize, lost, nightWave ? 1 : 0});
        int salvage = 15 + 3 * wave;
        supplies += salvage;
        // survivors who saw the fight from afar make for the base
        int come = Rng.hashInt(w.seed, wave, 61, 4) + (wave % 3 == 0 ? 1 : 0);
        arrivals += come;
        if (goal > 0 && wave >= goal) {
            finish(true, "You held the base for all " + goal + " waves.");
            return;
        }
        phase = BUILD;
        timer = BUILD_TIME;
        gates(false);
        plan();
        tell("Wave " + wave + " held" + (lost > 0 ? " (" + lost + " lost)" : "") + ". +" + salvage + " supplies salvaged"
                + (come > 0 ? ", " + come + " survivor" + (come > 1 ? "s" : "") + " at the gate" : ""));
    }

    private void finish(boolean won, String why) {
        phase = OVER;
        w.ended = true;
        w.won = won;
        endWhy = why;
        w.endTitle = won ? "The base held" : goal == 0 ? "The base fell after " + wavesHeld + " waves" : "The base has fallen";
        w.endText = why + " " + summary();
        gates(false);
    }

    /** A line of the base's numbers. */
    public String summary() {
        return "Waves held: " + wavesHeld + ". People saved: " + saved + ". Lost: " + (defendersLost + peopleLost) + ". Zombies put down: " + kills
                + (goal == 0 ? ". Score: " + score() + "." : ".");
    }

    public int score() {
        return wavesHeld * 100 + saved * 20 + kills * 2 - (defendersLost + peopleLost) * 25;
    }

    void tell(String s) {
        note = s;
        noteAt = w.time;
        w.news.radio(s, cx, cy, News.COMMAND);
    }

    // ------------------------------------------------------------------ every second

    @Override
    public void update(float dt) {
        if (!enabled || phase == OVER || w.strategic) return;
        // the place stays awake: the dead out here stay the dead, not counts
        float hotR = radius + SPAWN_OUT + 200;
        int s0 = w.r.sectorOfPx(cx, cy);
        for (int s = 0; s < w.sec.n; s++) {
            float dx = w.sec.cx(s) - cx, dy = w.sec.cy(s) - cy;
            if (dx * dx + dy * dy < hotR * hotR) w.sec.hot[w.sec.touch(s)] = 25;
        }
        w.sec.hot[w.sec.touch(s0)] = 25;
        keepOthersOut();
        kills = w.stats.zombieKills - killsAtStart;
        defenders = countDefenders();
        if (defenders < lastDefenders) defendersLost += lastDefenders - defenders;
        lastDefenders = defenders;
        trips(dt);
        if (phase == BUILD) {
            timer -= dt;
            if (timer <= 0) startWave();
        } else {
            waveT += dt;
            spawn(dt);
            if (((int) waveT) % 6 == 0) w.fx.noise(cx, cy, 30, 4); // the base's sounds carry
            waveAlive = alive();
            boolean stragglers = waveT > WAVE_MAX && waveAlive <= Math.max(3, waveSize / 4) || waveT > WAVE_MAX * 2 && stragglersAway();
            if (spawnLeft == 0 && (waveAlive == 0 || stragglers)) {
                if (waveAlive > 0) {
                    tell("The last " + waveAlive + " of wave " + wave + " drift away");
                    driftAway();
                }
                endWave();
            }
            overrun(dt);
        }
        if (phase != OVER && defenders == 0 && (people == 0 || phase == WAVE || supplies < ARM_COST)) finish(false, "Nobody is left to defend the base.");
        // a defender stranded kilometres off, out of the waves' reach, doesn't hold the walls: with none of them on the
        // base's ground for a while in a wave, the dead take it
        awayT = phase == WAVE && defenders > 0 && defendersHome() == 0 ? awayT + dt : 0;
        if (phase != OVER && awayT >= AWAY_MAX) finish(false, "Nobody is left at the base: the last defenders are lost out there.");
    }

    /** Within the base's ground: the base, and the ring where the waves gather. */
    public boolean inArea(float x, float y) {
        if (!enabled) return false;
        float r = radius + SPAWN_OUT + 400, dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy < r * r;
    }

    /**
     * The base holds out alone: police and soldiers who aren't its own (a station's patrols, an army column passing)
     * are elsewhere, and leave its ground. (The machine-gun nests' gunners are the base's.) So do their armed vehicles:
     * a formation's tanks sent to the fighting have no crew to retire, and would hold the walls for an empty base.
     */
    private void keepOthersOut() {
        Vehicles vh = w.veh;
        for (int v = 0; v < vh.top; v++) {
            if (vh.state[v] == Vehicles.V_NONE || vh.state[v] == Vehicles.V_WRECK || vh.role[v] == Vehicles.R_LIFE) continue;
            Content.VType t = vh.type(v);
            if (t.weapon == null || !"police".equals(t.faction) && !"army".equals(t.faction)) continue;
            if (!inArea(vh.x[v], vh.y[v])) continue;
            if (vh.squad[v] >= 0 && squads.contains(vh.squad[v])) continue;
            vh.toPool(v);
        }
        Ents e = w.e;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || !e.armed(i) || i == w.playerEnt) continue;
            if (!inArea(e.x[i], e.y[i])) continue;
            int s = e.squad[i];
            if (s >= 0) {
                Squads.Squad q = w.sq.get(s);
                if ("MG nest".equals(q.label)) continue;
                boolean mine = false;
                for (int k = 0; k < squads.size() && !mine; k++) mine = squads.get(k) == s && squadLabels.get(k).equals(q.label);
                if (mine) continue;
            }
            w.retire(i);
        }
    }

    private void spawn(float dt) {
        if (spawnLeft <= 0) return;
        spawnAcc += dt * waveSize / SPAWN_SECONDS;
        int n = Math.min(spawnLeft, (int) spawnAcc);
        spawnAcc -= n;
        for (int k = 0; k < n; k++) {
            int d = spawned % dirN;
            Content.ZType t = typeFor(wave, spawned, waveSize, nightWave);
            float ang = Rng.unit(w.seed, wave * 100003L + spawned, 71) * 6.283f;
            float rr = 10 + Rng.unit(w.seed, wave * 100003L + spawned, 72) * 50;
            float px = spawnX[d] + (float) Math.cos(ang) * rr, py = spawnY[d] + (float) Math.sin(ang) * rr;
            if (!w.r.walkablePx(px, py)) {
                px = spawnX[d];
                py = spawnY[d];
            }
            int i = w.spawnZombie(px, py, t);
            w.e.flags[i] |= Ents.F_PLACED;
            if (wN == wEnt.length) {
                wEnt = java.util.Arrays.copyOf(wEnt, wN * 2);
                wUid = java.util.Arrays.copyOf(wUid, wN * 2);
            }
            wEnt[wN] = i;
            wUid[wN] = w.e.uid[i];
            wN++;
            spawned++;
            spawnLeft--;
        }
        for (int d = 0; d < dirN; d++) w.fx.noise(spawnX[d] + (cx - spawnX[d]) * 0.5f, spawnY[d] + (cy - spawnY[d]) * 0.5f, 26, 3);
    }

    /** None of the wave's dead left is at the walls (they are lost out there, or stuck). */
    private boolean stragglersAway() {
        Ents e = w.e;
        float r2 = radius * radius * 2.6f;
        for (int k = 0; k < wN; k++) {
            int i = wEnt[k];
            if (i >= e.top || e.uid[i] != wUid[k] || e.kind[i] != Ents.ZOMBIE || e.loc[i] != Ents.FREE) continue;
            float dx = e.x[i] - cx, dy = e.y[i] - cy;
            if (dx * dx + dy * dy < r2) return false;
        }
        return true;
    }

    /** The wave's last, out beyond the walls, wander off (into the country's counts, far from here). */
    private void driftAway() {
        Ents e = w.e;
        float r2 = radius * radius * 2.6f;
        for (int k = 0; k < wN; k++) {
            int i = wEnt[k];
            if (i >= e.top || e.uid[i] != wUid[k] || e.kind[i] != Ents.ZOMBIE || e.loc[i] != Ents.FREE) continue;
            float dx = e.x[i] - cx, dy = e.y[i] - cy;
            if (dx * dx + dy * dy >= r2) e.remove(i);
        }
        wN = 0;
    }

    /** The wave's dead still walking. */
    private int alive() {
        int n = 0;
        Ents e = w.e;
        for (int k = 0; k < wN; k++) {
            int i = wEnt[k];
            if (i < e.top && e.uid[i] == wUid[k] && e.kind[i] == Ents.ZOMBIE && e.loc[i] == Ents.FREE) n++;
        }
        return n;
    }

    /** The dead in the keep with nobody to stop them: the people sheltering there are lost one by one. */
    private void overrun(float dt) {
        float keep = radius * 0.4f;
        int z = 0, d = 0;
        Ents e = w.e;
        for (int k = 0; k < wN; k++) {
            int i = wEnt[k];
            if (i >= e.top || e.uid[i] != wUid[k] || e.kind[i] != Ents.ZOMBIE || e.loc[i] != Ents.FREE) continue;
            float dx = e.x[i] - cx, dy = e.y[i] - cy;
            if (dx * dx + dy * dy < keep * keep) z++;
        }
        if (z == 0 || people == 0) {
            overrunT = 0;
            return;
        }
        for (int k = 0; k < squads.size(); k++) {
            Squads.Squad s = squad(k);
            if (s == null) continue;
            for (int j = 0; j < s.n; j++) {
                int m = s.mem[j];
                float dx = e.x[m] - cx, dy = e.y[m] - cy;
                if (e.loc[m] == Ents.FREE && dx * dx + dy * dy < keep * keep * 2.25f) d++;
            }
        }
        if (d >= z) {
            overrunT = 0;
            return;
        }
        overrunT += dt;
        if (overrunT >= 6) {
            overrunT = 0;
            people--;
            peopleLost++;
            tell("Zombies are in the keep: one of our people is lost");
        }
    }

    private void trips(float dt) {
        for (int k = teams.size() - 1; k >= 0; k--) {
            Team t = teams.get(k);
            t.t += dt;
            if (t.t < TRIP) continue;
            teams.remove(k);
            // what they found, and who didn't come back: the further out and the later, the worse
            float dist = (float) Math.sqrt((t.x - cx) * (t.x - cx) + (t.y - cy) * (t.y - cy));
            float risk = 0.06f + 0.015f * wave + dist / 12000f + (w.night() ? 0.08f : 0);
            int lost = 0;
            for (int j = 0; j < t.n; j++) if (Rng.unit(w.seed, t.id * 31L + j, 81) < risk) lost++;
            int found = 0;
            float dry = 1f / (1 + t.id * 0.06f);
            for (int j = 0; j < t.n - lost; j++) found += (int) ((10 + Rng.unit(w.seed, t.id * 31L + j, 82) * 14) * dry);
            people += t.n - lost;
            peopleLost += lost;
            teamsLost += lost;
            supplies += found;
            scavenged += found;
            tell("Scavengers back with " + found + " supplies" + (lost > 0 ? ", " + lost + " didn't make it" : ", everyone safe"));
        }
    }

    // ------------------------------------------------------------------ the player's verbs

    /** Carries out one of the player's verbs (Actions.BASE). */
    public Object act(int op, float[] f, int[] i) {
        if (!enabled || phase == OVER) return Boolean.FALSE;
        switch (op) {
            case OP_BUILD: return build(i[1], f[0], f[1]);
            case OP_START:
                if (phase != BUILD) return Boolean.FALSE;
                timer = 0;
                startWave();
                return Boolean.TRUE;
            case OP_REPAIR: return repair();
            case OP_HOLD: return command(ORD_HOLD);
            case OP_FALLBACK: return command(ORD_FALLBACK);
            case OP_SORTIE: return command(ORD_SORTIE);
            case OP_SCAVENGE: return scavenge(i.length > 1 ? i[1] : 2);
            case OP_TAKE_IN: {
                if (arrivals <= 0) return Boolean.FALSE;
                people += arrivals;
                saved += arrivals;
                tell(arrivals + " survivor" + (arrivals > 1 ? "s" : "") + " taken in");
                arrivals = 0;
                return Boolean.TRUE;
            }
            case OP_ARM: return arm();
            default: return Boolean.FALSE;
        }
    }

    /** Can this be built at (x, y)? Near the base, on open ground. */
    public boolean canBuildAt(float x, float y) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= radius * radius * 2.6f && w.r.walkablePx(x, y);
    }

    private Object build(int item, float x, float y) {
        if (item < 0 || item >= ITEMS) return 0;
        float dx = x - cx, dy = y - cy;
        if (dx * dx + dy * dy > radius * radius * 2.6f) return 0;
        int cost = COST[item];
        if (ITEM_DEF[item] >= 0) {
            if (supplies < cost || !w.r.walkablePx(x, y)) return 0;
            Defences.Def d = Tools.placeDefence(w, ITEM_DEF[item], x, y);
            if (d == null) return 0;
            if (item == I_MG) d.stock = MG_BELT;
            if (item == I_MG && dirN > 0) {
                // the gun faces out, the way the next wave comes from the nearest
                float fx = x - cx, fy = y - cy, l = (float) Math.sqrt(fx * fx + fy * fy);
                if (l > 10) {
                    d.fx = fx / l;
                    d.fy = fy / l;
                    if (d.gunner >= 0 && w.e.squad[d.gunner] >= 0) {
                        Squads.Squad s = w.sq.get(w.e.squad[d.gunner]);
                        s.faceX = d.fx;
                        s.faceY = d.fy;
                    }
                }
            }
            supplies -= cost;
            spentTotal += cost;
            return 1;
        }
        // walls, barricades, gates: a plus of tiles, paid per tile laid (what can't be afforded isn't laid)
        Region r = w.r;
        int tx = (int) Math.floor(x / Tile.SIZE), ty = (int) Math.floor(y / Tile.SIZE);
        byte to = item == I_WALL ? Tile.WALL : Tile.BARRICADE;
        int changed = 0, x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1;
        int[][] plus = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] o : plus) {
            int ax = tx + o[0], ay = ty + o[1];
            if (!r.in(ax, ay) || supplies < cost) continue;
            int t = r.t(ax, ay);
            if (!Tile.walkable(t) || Tile.water(t) || t == Tile.BRIDGE) continue;
            // (not on top of a defender or a defence)
            if (w.defs.at(ax * Tile.SIZE + Tile.SIZE / 2f, ay * Tile.SIZE + Tile.SIZE / 2f, 10) != null) continue;
            boolean gateOpen = item == I_GATE && phase == BUILD;
            if (!gateOpen) {
                Tools.stepOff(w, ax, ay);
                r.set(ax, ay, to);
            }
            addTile(ay * r.W + ax, item, (byte) t);
            supplies -= cost;
            spentTotal += cost;
            changed++;
            x0 = Math.min(x0, ax);
            y0 = Math.min(y0, ay);
            x1 = Math.max(x1, ax);
            y1 = Math.max(y1, ay);
        }
        if (changed > 0) {
            w.act.touchPx(x, y);
            r.rebuildNav(x0 - 1, y0 - 1, x1 + 1, y1 + 1);
            w.sec.connectivity();
            r.closeBarricadedRoads(x0, y0, x1, y1);
        }
        return changed;
    }

    private void addTile(int idx, int kind, byte orig) {
        for (int k = 0; k < tileN; k++)
            if (tIdx[k] == idx) {
                tKind[k] = kind;
                return;
            }
        if (tileN == tIdx.length) {
            tIdx = java.util.Arrays.copyOf(tIdx, tileN * 2);
            tKind = java.util.Arrays.copyOf(tKind, tileN * 2);
            tOrig = java.util.Arrays.copyOf(tOrig, tileN * 2);
        }
        tIdx[tileN] = idx;
        tKind[tileN] = kind;
        tOrig[tileN] = orig;
        tileN++;
    }

    /** The gates: shut (a barricade) or open (the ground again). A broken gate stays broken until repaired. */
    private void gates(boolean shut) {
        Region r = w.r;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1;
        for (int k = 0; k < tileN; k++) {
            if (tKind[k] != I_GATE) continue;
            int tx = tIdx[k] % r.W, ty = tIdx[k] / r.W, t = r.t(tx, ty);
            if (shut && t == tOrig[k]) {
                Tools.stepOff(w, tx, ty);
                r.set(tx, ty, Tile.BARRICADE);
            } else if (!shut && t == Tile.BARRICADE) {
                r.set(tx, ty, tOrig[k]);
                w.undead.damage.remove(tIdx[k]);
            } else continue;
            x0 = Math.min(x0, tx);
            y0 = Math.min(y0, ty);
            x1 = Math.max(x1, tx);
            y1 = Math.max(y1, ty);
        }
        if (x1 >= 0) {
            r.rebuildNav(x0 - 1, y0 - 1, x1 + 1, y1 + 1);
            w.sec.connectivity();
            r.closeBarricadedRoads(x0, y0, x1, y1);
        }
    }

    /** What repairing everything would cost now: broken and battered walls, worn wire, empty guns, generators. */
    public int repairCost() {
        float c = 0;
        Region r = w.r;
        for (int k = 0; k < tileN; k++) {
            int tx = tIdx[k] % r.W, ty = tIdx[k] / r.W, t = r.t(tx, ty);
            int item = tKind[k];
            if (t == Tile.RUBBLE) c += COST[item];
            else {
                float dmg = w.undead.damageAt(tIdx[k]);
                if (dmg > 0) c += COST[item] * Math.min(1, dmg / Math.max(1, w.undead.tileHp(t)));
            }
        }
        for (Defences.Def d : w.defs.list) {
            if (!d.alive) continue;
            int item = itemOfDef(d.kind);
            if (item < 0) continue;
            float full = full(d.kind);
            if (d.kind == Defences.WIRE || d.kind == Defences.MG || d.kind == Defences.GENERATOR) c += COST[item] * 0.5f * (1 - d.stock / full);
            if (d.kind == Defences.MG && !gunnerHere(d)) c += COST[item] * 0.4f;
        }
        return (int) Math.ceil(c);
    }

    /** Repairs everything there are supplies for: returns how much was mended. */
    private Object repair() {
        int cost = repairCost();
        if (cost <= 0) return 0;
        if (supplies < cost) {
            tell("Not enough supplies to repair everything (" + cost + " needed)");
            return 0;
        }
        Region r = w.r;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1, n = 0;
        for (int k = 0; k < tileN; k++) {
            int tx = tIdx[k] % r.W, ty = tIdx[k] / r.W, t = r.t(tx, ty);
            w.undead.damage.remove(tIdx[k]);
            if (t != Tile.RUBBLE) continue;
            boolean openGate = tKind[k] == I_GATE && phase == BUILD;
            if (openGate) r.set(tx, ty, tOrig[k]);
            else {
                Tools.stepOff(w, tx, ty);
                r.set(tx, ty, tKind[k] == I_WALL ? Tile.WALL : Tile.BARRICADE);
            }
            n++;
            x0 = Math.min(x0, tx);
            y0 = Math.min(y0, ty);
            x1 = Math.max(x1, tx);
            y1 = Math.max(y1, ty);
        }
        if (x1 >= 0) {
            r.rebuildNav(x0 - 1, y0 - 1, x1 + 1, y1 + 1);
            w.sec.connectivity();
            r.closeBarricadedRoads(x0, y0, x1, y1);
        }
        for (Defences.Def d : w.defs.list) {
            if (!d.alive) continue;
            if (d.kind == Defences.WIRE || d.kind == Defences.MG || d.kind == Defences.GENERATOR) d.stock = full(d.kind);
            if (d.kind == Defences.MG && !gunnerHere(d)) {
                // a new gunner from the base's people, or the nest stays empty
                Squads.Squad s = Tools.placeSquad(w, w.c.unit("gunner") != null ? "gunner" : "rifleman", 1, d.x, d.y);
                if (s != null && s.n > 0) {
                    s.player = true;
                    s.label = "MG nest";
                    s.hold = 2;
                    s.faceX = d.fx;
                    s.faceY = d.fy;
                    d.gunner = s.mem[0];
                    d.gunnerUid = w.e.uid[d.gunner];
                }
            }
        }
        supplies -= cost;
        spentTotal += cost;
        tell("Repairs done: " + cost + " supplies" + (n > 0 ? ", " + n + " broken section" + (n > 1 ? "s" : "") + " rebuilt" : ""));
        return Math.max(1, n);
    }

    private boolean gunnerHere(Defences.Def d) {
        int g = d.gunner;
        return g >= 0 && g < w.e.top && w.e.loc[g] == Ents.FREE && w.e.uid[g] == d.gunnerUid;
    }

    static int itemOfDef(int kind) {
        for (int k = 0; k < ITEMS; k++) if (ITEM_DEF[k] == kind) return k;
        return -1;
    }

    /** Hold the walls, fall back to the keep, or sortie out towards where the dead come from. */
    private Object command(int ord) {
        order = ord;
        List<float[]> posts = new ArrayList<float[]>();
        if (ord == ORD_HOLD) {
            // towers first, then sandbags, then the edge facing the waves
            for (Defences.Def d : w.defs.list) if (d.alive && d.kind == Defences.TOWER && near(d.x, d.y)) posts.add(new float[]{d.x, d.y, 8});
            for (Defences.Def d : w.defs.list) if (d.alive && d.kind == Defences.SANDBAGS && near(d.x, d.y)) posts.add(new float[]{d.x, d.y, 18});
            for (int k = 0; k < dirN; k++) posts.add(new float[]{cx + (float) Math.cos(dirA[k]) * radius * 0.7f, cy + (float) Math.sin(dirA[k]) * radius * 0.7f, 26});
        }
        int n = 0;
        for (int k = 0; k < squads.size(); k++) {
            Squads.Squad s = squad(k);
            if (s == null) continue;
            w.orders.cancel(s);
            if (ord == ORD_FALLBACK) {
                s.hold = 22;
                Tools.orderSquad(w, s, cx, cy);
            } else if (ord == ORD_SORTIE) {
                int d = n % Math.max(1, dirN);
                float ox = cx + (float) Math.cos(dirA[d]) * radius * 1.8f, oy = cy + (float) Math.sin(dirA[d]) * radius * 1.8f;
                float[] g = w.r.openGroundNear(ox, oy, false);
                if (g != null) w.orders.clearArea(s, g[0], g[1], 150);
            } else {
                float[] p = posts.isEmpty() ? new float[]{cx, cy, 26} : posts.get(n % posts.size());
                s.hold = p[2];
                float[] g = w.r.openGroundNear(p[0], p[1], false);
                if (g == null) g = p;
                Tools.orderSquad(w, s, g[0], g[1]);
                float fx = p[0] - cx, fy = p[1] - cy, l = (float) Math.sqrt(fx * fx + fy * fy);
                if (l > 1) {
                    s.faceX = fx / l;
                    s.faceY = fy / l;
                }
            }
            n++;
        }
        if (n == 0) return Boolean.FALSE;
        tell(ord == ORD_HOLD ? "Defenders: hold the walls" : ord == ORD_FALLBACK ? "Defenders: fall back to the keep" : "Defenders: sortie, clear them out there");
        return Boolean.TRUE;
    }

    private boolean near(float x, float y) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy < radius * radius * 2.6f;
    }

    /** A team of n of the base's people out to the buildings round about. */
    private Object scavenge(int n) {
        n = Math.min(n, people);
        if (n <= 0) return Boolean.FALSE;
        if (phase == WAVE) {
            tell("Scavengers can't go out during a wave");
            return Boolean.FALSE;
        }
        Team t = new Team();
        t.n = n;
        t.id = trips++;
        float a = Rng.unit(w.seed, t.id, 83) * 6.283f;
        float d = radius + 220 + t.id * 45;
        float[] g = w.r.openGroundNear(cx + (float) Math.cos(a) * d, cy + (float) Math.sin(a) * d, false);
        t.x = g != null ? g[0] : cx;
        t.y = g != null ? g[1] : cy;
        people -= n;
        teams.add(t);
        tell(n + " scavenger" + (n > 1 ? "s" : "") + " out to the buildings to the " + compass((float) Math.atan2(t.y - cy, t.x - cx)));
        return Boolean.TRUE;
    }

    /** One of the base's people takes a gun (and becomes a defender). */
    private Object arm() {
        if (people <= 0 || supplies < ARM_COST) return Boolean.FALSE;
        Squads.Squad s = null;
        for (int k = 0; k < squads.size(); k++)
            if (squadLabels.get(k).equals("Volunteers") && squad(k) != null) s = squad(k);
        float[] p = w.r.openGroundNear(cx, cy, false);
        if (p == null) p = new float[]{cx, cy};
        Content.Unit u = w.c.unit("guard");
        if (u == null) return Boolean.FALSE;
        if (s == null) {
            s = w.sq.create(Ents.SOLDIER, -1, "Volunteers");
            s.player = true;
            s.hold = 24;
            squads.add(s.id);
            squadLabels.add("Volunteers");
            int i = w.spawnUnit(u, p[0], p[1]);
            w.sq.add(s, i);
            w.sq.order(s, Squads.O_HOLD, p[0], p[1]);
        } else w.sq.add(s, w.spawnUnit(u, p[0], p[1]));
        people--;
        supplies -= ARM_COST;
        spentTotal += ARM_COST;
        defenders = countDefenders();
        lastDefenders = defenders;
        tell("A volunteer takes up a rifle");
        return Boolean.TRUE;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void draw(Gfx g, Camera cam, WorldView view) {
        if (!enabled) return;
        float dp = cam.dp, z = cam.zoom;
        float sx = cam.toScreenX(cx), sy = cam.toScreenY(cy);
        // the base's edge (where building is allowed) and the keep
        float rr = radius * (float) Math.sqrt(2.6f) * z;
        int segs = 48;
        g.color(phase == WAVE ? 0x60FF7050 : 0x7080C0FF);
        for (int k = 0; k < segs; k += 2) {
            double a0 = k * 6.283 / segs, a1 = (k + 1) * 6.283 / segs;
            g.line(sx + (float) Math.cos(a0) * rr, sy + (float) Math.sin(a0) * rr, sx + (float) Math.cos(a1) * rr, sy + (float) Math.sin(a1) * rr, 1.6f * dp);
        }
        g.color(0x40FFE080);
        g.strokeCircle(sx, sy, radius * 0.4f * z, 1.4f * dp);
        if (z > 0.15f) view.label(g, "Keep", sx, sy - radius * 0.4f * z - 4 * dp, 11, 0xFFFFE8A0, Gfx.ALIGN_CENTER, true);
        // the gates, marked so they read as gates and not walls
        Region r = w.r;
        if (z > 0.2f)
            for (int k = 0; k < tileN; k++) {
                if (tKind[k] != I_GATE) continue;
                float gx = cam.toScreenX((tIdx[k] % r.W) * Tile.SIZE + Tile.SIZE / 2f), gy = cam.toScreenY((tIdx[k] / r.W) * Tile.SIZE + Tile.SIZE / 2f);
                boolean shut = r.t(tIdx[k] % r.W, tIdx[k] / r.W) == Tile.BARRICADE;
                g.color(shut ? 0xFFE0A040 : 0x9060E080);
                g.strokeRect(gx - Tile.SIZE * z / 2, gy - Tile.SIZE * z / 2, Tile.SIZE * z, Tile.SIZE * z, 1.5f * dp);
            }
        // where the next wave comes from: arrows towards the base, pulsing as it nears
        if (phase != OVER && (phase == WAVE && spawnLeft > 0 || phase == BUILD)) {
            float pulse = (float) (0.55 + 0.45 * Math.sin(w.time * 3));
            for (int k = 0; k < dirN; k++) {
                float px = cam.toScreenX(spawnX[k]), py = cam.toScreenY(spawnY[k]);
                float ax = cx - spawnX[k], ay = cy - spawnY[k], l = (float) Math.sqrt(ax * ax + ay * ay) + 0.01f;
                ax /= l;
                ay /= l;
                int col = phase == WAVE ? 0xFFFF5040 : MapPainter.alpha(0xFFFF7050, pulse);
                g.color(MapPainter.alpha(col, 0.25f));
                g.fillCircle(px, py, Math.max(10 * dp, 55 * z));
                g.color(col);
                float len = Math.max(26 * dp, 120 * z), hw = 9 * dp;
                float tx = px + ax * len, ty = py + ay * len;
                g.line(px, py, tx, ty, 3 * dp);
                g.fillPoly(new float[]{tx + ax * hw * 1.4f, ty + ay * hw * 1.4f, tx - ay * hw, ty + ax * hw, tx + ay * hw, ty - ax * hw}, 3);
                view.label(g, phase == WAVE ? "Wave " + wave : "Wave " + (wave + 1), px, py - 14 * dp, 12, 0xFFFFC0B0, Gfx.ALIGN_CENTER, true);
            }
        }
        // scavengers on their way (out, then back)
        for (Team t : teams) {
            float f = t.t / TRIP, k = f < 0.5f ? f * 2 : 2 - f * 2;
            float px = cam.toScreenX(cx + (t.x - cx) * k), py = cam.toScreenY(cy + (t.y - cy) * k);
            g.color(0x80FFFFFF);
            g.line(sx, sy, cam.toScreenX(t.x), cam.toScreenY(t.y), dp);
            g.color(0xFF101010);
            g.fillCircle(px, py, 5.5f * dp);
            g.color(0xFF60E0A0);
            g.fillCircle(px, py, 4.5f * dp);
        }
    }

    @Override
    public String status() {
        return enabled ? "Wave " + wave : null;
    }

    // ------------------------------------------------------------------ saves

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(1);
        o.writeInt(site);
        o.writeFloat(cx);
        o.writeFloat(cy);
        o.writeFloat(radius);
        o.writeInt(supplies);
        o.writeInt(people);
        o.writeInt(wave);
        o.writeInt(phase);
        o.writeInt(goal);
        o.writeInt(difficulty);
        o.writeFloat(timer);
        o.writeFloat(waveT);
        o.writeInt(dirN);
        for (int k = 0; k < 4; k++) {
            o.writeFloat(dirA[k]);
            o.writeFloat(spawnX[k]);
            o.writeFloat(spawnY[k]);
        }
        o.writeInt(waveSize);
        o.writeInt(waveAlive);
        o.writeInt(spawnLeft);
        o.writeBoolean(nightWave);
        o.writeFloat(spawnAcc);
        o.writeInt(spawned);
        o.writeInt(wN);
        for (int k = 0; k < wN; k++) {
            o.writeInt(wEnt[k]);
            o.writeInt(wUid[k]);
        }
        o.writeInt(squads.size());
        for (int k = 0; k < squads.size(); k++) {
            o.writeInt(squads.get(k));
            o.writeUTF(squadLabels.get(k));
        }
        o.writeInt(order);
        o.writeInt(arrivals);
        int[] nums = {defenders, startDefenders, defendersLost, peopleLost, saved, scavenged, kills, spentTotal, wavesHeld, trips, teamsLost,
                killsAtStart, lastDefenders, lostAtWave};
        for (int v : nums) o.writeInt(v);
        o.writeFloat(overrunT);
        o.writeFloat(awayT);
        o.writeInt(history.size());
        for (int[] h : history) for (int v : h) o.writeInt(v);
        o.writeInt(teams.size());
        for (Team t : teams) {
            o.writeInt(t.n);
            o.writeInt(t.id);
            o.writeFloat(t.x);
            o.writeFloat(t.y);
            o.writeFloat(t.t);
        }
        o.writeInt(tileN);
        for (int k = 0; k < tileN; k++) {
            o.writeInt(tIdx[k]);
            o.writeInt(tKind[k]);
            o.writeByte(tOrig[k]);
        }
        o.writeUTF(note);
        o.writeDouble(noteAt);
        o.writeUTF(endWhy);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        in.readInt();
        site = in.readInt();
        cx = in.readFloat();
        cy = in.readFloat();
        radius = in.readFloat();
        supplies = in.readInt();
        people = in.readInt();
        wave = in.readInt();
        phase = in.readInt();
        goal = in.readInt();
        difficulty = in.readInt();
        timer = in.readFloat();
        waveT = in.readFloat();
        dirN = in.readInt();
        for (int k = 0; k < 4; k++) {
            dirA[k] = in.readFloat();
            spawnX[k] = in.readFloat();
            spawnY[k] = in.readFloat();
        }
        waveSize = in.readInt();
        waveAlive = in.readInt();
        spawnLeft = in.readInt();
        nightWave = in.readBoolean();
        spawnAcc = in.readFloat();
        spawned = in.readInt();
        wN = in.readInt();
        wEnt = new int[Math.max(256, wN)];
        wUid = new int[wEnt.length];
        for (int k = 0; k < wN; k++) {
            wEnt[k] = in.readInt();
            wUid[k] = in.readInt();
        }
        squads.clear();
        squadLabels.clear();
        int ns = in.readInt();
        for (int k = 0; k < ns; k++) {
            squads.add(in.readInt());
            squadLabels.add(in.readUTF());
        }
        order = in.readInt();
        arrivals = in.readInt();
        defenders = in.readInt();
        startDefenders = in.readInt();
        defendersLost = in.readInt();
        peopleLost = in.readInt();
        saved = in.readInt();
        scavenged = in.readInt();
        kills = in.readInt();
        spentTotal = in.readInt();
        wavesHeld = in.readInt();
        trips = in.readInt();
        teamsLost = in.readInt();
        killsAtStart = in.readInt();
        lastDefenders = in.readInt();
        lostAtWave = in.readInt();
        overrunT = in.readFloat();
        awayT = in.readFloat();
        history.clear();
        int nh = in.readInt();
        for (int k = 0; k < nh; k++) history.add(new int[]{in.readInt(), in.readInt(), in.readInt(), in.readInt()});
        teams.clear();
        int nt = in.readInt();
        for (int k = 0; k < nt; k++) {
            Team t = new Team();
            t.n = in.readInt();
            t.id = in.readInt();
            t.x = in.readFloat();
            t.y = in.readFloat();
            t.t = in.readFloat();
            teams.add(t);
        }
        tileN = in.readInt();
        tIdx = new int[Math.max(256, tileN)];
        tKind = new int[tIdx.length];
        tOrig = new byte[tIdx.length];
        for (int k = 0; k < tileN; k++) {
            tIdx[k] = in.readInt();
            tKind[k] = in.readInt();
            tOrig[k] = in.readByte();
        }
        note = in.readUTF();
        noteAt = in.readDouble();
        endWhy = in.readUTF();
    }
}
