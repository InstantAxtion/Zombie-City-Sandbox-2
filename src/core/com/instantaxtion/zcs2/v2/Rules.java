package com.instantaxtion.zcs2.v2;

/**
 * Every rule's number and formula in one place (docs/V3_DESIGN.md says where each comes from). Plain static
 * functions of their inputs, so the planning screen, the simulation, the bot and the tests all agree.
 */
public final class Rules {
    private Rules() {
    }

    // ------------------------------------------------------------------ time and space

    /** Game seconds in a step. */
    public static final float DT = 0.1f;
    public static final int STEPS_PER_SECOND = 10;
    /** Meters in a plot (the barricade grid): 2 x 2 cells. */
    public static final int PLOT = 8;

    public static int secs(float s) {
        return Math.round(s * STEPS_PER_SECOND);
    }

    // ------------------------------------------------------------------ money and skill points

    public static final float MONEY_BASE = 1000, MONEY_GRANT = 6000, MONEY_HALF = 15000;

    /** A stage's money: 1000 + 6000 C / (C + 15000). */
    public static int money(int civilians) {
        double c = Math.max(0, civilians);
        return (int) Math.round(MONEY_BASE + MONEY_GRANT * c / (c + MONEY_HALF));
    }

    /**
     * The townsfolk a stage's people stand for, which the money formula counts. Our people are a sample (a few
     * thousand at most, for the phone), and the ground grows faster than they do: stage 5 covers 16 times stage 1's
     * ground with under 5 times its people, and walls and guns are bought by the length of ground they hold. So each
     * person counts for the crowd the stage's ground would hold at stage 1's density: civilians x max(1, (side /
     * 700 m)^2 x 1,500 / people asked for). Skill points stay with the people on the map: an ability's reach doesn't
     * grow with the ground.
     */
    public static int crowd(int civilians, int areaM, int peopleAsked) {
        float side = areaM / (float) STAGE_SIDE[0];
        float f = Math.max(1, side * side * STAGE_PEOPLE[0] / Math.max(1f, peopleAsked));
        return Math.round(civilians * f);
    }

    /** Where the skill points' slope changes (the reference doesn't say: ours). */
    public static final int SP_SHIFT = 4000;

    /** A stage's skill points: 1 + sqrt(min(C, S)/10k) + 9 (sqrt(C/10k) - sqrt(S/10k))+, rounded up, + (stage - 1). */
    public static int skillPoints(int civilians, int stage) {
        double c = Math.max(0, civilians);
        double v = 1 + Math.sqrt(Math.min(c, SP_SHIFT) / 10000.0)
                + 9 * Math.max(0, Math.sqrt(c / 10000.0) - Math.sqrt(SP_SHIFT / 10000.0));
        return (int) Math.ceil(v - 1e-9) + Math.max(0, stage - 1);
    }

    // ------------------------------------------------------------------ havens and barricades

    /**
     * No count of havens (or of anything else the player places) is limited: money is. Every haven after the first
     * costs this much on top of its walls (nothing with the Free havens edge).
     */
    public static final int HAVEN_EXTRA_COST = 100;

    /** What the havens beyond the first cost: $100 each, or nothing with the Free havens edge. */
    public static int havensCost(int havens, int edge) {
        return edge == EDGE_HAVENS ? 0 : Math.max(0, havens - 1) * HAVEN_EXTRA_COST;
    }
    /** A wall costs $1 a 4 m cell of the grid: $2 a plot. */
    public static final int GATE_COST = 15, WALL_COST = 2;
    public static final int WALL_HP = 500, WALL_LEVELS = 5;

    public static int wallMaxHp(int level) {
        return WALL_HP << (Math.max(1, Math.min(WALL_LEVELS, level)) - 1);
    }

    /** The price of taking one plot from level to level + 1. */
    public static int wallLevelCost(int level) {
        return 2 * level;
    }

    /** Zombies' damage to a barricade, HP a second each. */
    public static final float ZOMBIE_WALL_DPS = 2;
    /** The most zombies that can batter one plot (8 m) of barricade at once (ours: the rest wait behind them). */
    public static final int WALL_REACH = 10;
    /** Under this share of the population protected at Ready, the game warns. */
    public static final float PROTECTED_WARN = 0.04f;
    /** A unit's building must be this much inside an intact haven for free reloads. */
    public static final float SUPPLY_SHARE = 0.5f;
    public static final float OUTSIDE_PRICE = 1.2f;
    public static final int OUTSIDE_RELOADS = 3;
    public static final float OUTSIDE_FIRST_SHOT = 12;

    // ------------------------------------------------------------------ units

    public static final int RIFLEMEN = 0, MARKSMAN = 1, AUTOGUN = 2, MORTAR = 3, LONGGUN = 4, ROCKETS = 5, UNIT_KINDS = 6;
    public static final String[] UNIT_NAME = {"Riflemen", "Marksman", "Autogun", "Mortar crew", "Long gun", "Rocket rack"};

    /** Height of a building in meters from its levels (at least 4 m). */
    public static float height(int levels) {
        return Math.max(4, levels * 3.2f);
    }

    /** A unit's price before modifiers. {@code already}: how many of its kind are placed already. */
    public static int basePrice(int kind, float area, int already) {
        switch (kind) {
            case RIFLEMEN: return 15 + (int) Math.ceil(area / 100f);
            case MARKSMAN: return 36;
            case AUTOGUN: return 90 + (int) Math.ceil(area / 50f);
            case MORTAR: return 270 + 30 * already;
            case LONGGUN: return 2000 + 400 * already;
            default: return 600 + 100 * already;
        }
    }

    /** The price with the haven, Market and Surplus modifiers, rounded to the dollar. */
    public static int price(int base, boolean outside, boolean market, boolean surplus) {
        float p = base;
        if (outside) p *= OUTSIDE_PRICE;
        if (market) p *= 0.8f;
        if (surplus) p *= 0.4f;
        return Math.max(1, Math.round(p));
    }

    public static final int[] LEVEL_COST = {20, 0, 60, 150, 800, 300};
    public static final int[] MAX_LEVEL = {3, 1, 3, 2, 2, 2};

    /** Range in meters (before relay masts). */
    public static float range(int kind, float area, float height) {
        switch (kind) {
            case RIFLEMEN: return Math.min(360, 90 + 3.5f * (float) Math.sqrt(area));
            case MARKSMAN: return Math.min(520, 220 + 8 * height);
            case AUTOGUN: return Math.min(250, 70 + 2.5f * (float) Math.sqrt(area));
            case MORTAR: return Math.min(630, 160 + 15 * height);
            case LONGGUN: return 4000;
            default: return 700;
        }
    }

    /** Ranges inside which a gun can't fire (artillery). */
    public static float minRange(int kind) {
        return kind == LONGGUN ? 200 : kind == ROCKETS ? 100 : kind == MORTAR ? 40 : 0;
    }

    /** Damage a shot (a shell's center, a rocket's center). */
    public static float damage(int kind, int level) {
        switch (kind) {
            case RIFLEMEN: return 5;
            case MARKSMAN: return 80;
            case AUTOGUN: return 4;
            case MORTAR: return level >= 2 ? 30 : 10;
            case LONGGUN: return level >= 2 ? 200 : 120;
            default: return level >= 2 ? 30 : 10;
        }
    }

    /** Seconds between shots (in a magazine). */
    public static float fireInterval(int kind, int level) {
        switch (kind) {
            case RIFLEMEN: return 0.25f;
            case MARKSMAN: return 0.4f;
            case AUTOGUN: return 0.05f;
            case MORTAR: return level >= 2 ? 2.5f / 3 : 2.5f;
            case LONGGUN: return 12;
            default: return 30;
        }
    }

    public static int magazine(int kind, int level) {
        switch (kind) {
            case RIFLEMEN: return 180 + 90 * (level - 1);
            case MARKSMAN: return 20;
            case AUTOGUN: return 1000 * level;
            case MORTAR: return 4;
            default: return 1;
        }
    }

    public static float reload(int kind, int level) {
        switch (kind) {
            case RIFLEMEN: return 6;
            case MARKSMAN: return 4;
            case MORTAR: return level >= 2 ? 20f / 3 : 20;
            default: return 0;
        }
    }

    /** Blast radius of a shell (0 for bullets). */
    public static float blast(int kind) {
        return kind == MORTAR ? 40 : kind == LONGGUN ? 70 : kind == ROCKETS ? 20 : 0;
    }

    public static final int ROCKET_SALVO = 12;
    public static final float ROCKET_SPREAD = 50;
    public static final float AUTOGUN_SPINUP = 3;
    public static final float MARKSMAN_CONE = (float) Math.toRadians(60);
    /** Shells' flight time, seconds. */
    public static final float SHELL_FLIGHT = 2;

    // ------------------------------------------------------------------ hazards

    public static final int CALTROPS = 0, MINE = 1, OIL = 2, CHARGE = 3, HAZARD_KINDS = 4;
    public static final String[] HAZARD_NAME = {"Caltrops", "Mine", "Oil slick", "Charge"};
    public static final int[] HAZARD_COST = {1, 15, 40, 500};
    public static final int CALTROP_HITS = 60;
    public static final float CALTROP_DMG = 2, CALTROP_EVERY = 0.5f;
    public static final float MINE_TRIGGER = 3, MINE_FUSE = 3, MINE_BLAST = 15, MINE_DMG = 40, MINE_BRIDGE = 150;
    public static final float OIL_RADIUS = 14, OIL_BURN = 25, OIL_DPS = 8;
    public static final float CHARGE_BLAST = 25, CHARGE_DMG = 200, CHARGE_BRIDGE = 1500, CHARGE_WALL = 200;
    /** Detonate and Muster can't be used in the first seconds of a battle. */
    public static final float LOCK_SECONDS = 15;

    // ------------------------------------------------------------------ lanes and rally points

    public static final float LANE_WIDTH = 40, LANE_MIN_W = 20, LANE_MAX_W = 80;

    public static int laneCost(float length, float width) {
        return 30 + Math.round(0.0025f * length * width);
    }

    public static final float RALLY_MIN = 60, RALLY_MAX = 300;

    public static int rallyCost(float radius) {
        return 20 + Math.round(0.8f * radius);
    }

    // ------------------------------------------------------------------ building classes

    public static final int CL_NONE = 0, CL_PRECINCT = 1, CL_SPEAKER = 2, CL_ARMORY = 3, CL_RELAY = 4, CL_AIRLIFT = 5,
            CL_MARKET = 6, CL_SURPLUS = 7, CL_WORKSHOP = 8, CL_DEPOT = 9, CL_COMMAND = 10, CL_CLINIC = 11, CL_FUEL = 12,
            CL_CIVIC = 13, CLASSES = 14;
    public static final String[] CLASS_NAME = {"", "Precinct", "Loudspeaker", "Armory", "Relay mast", "Airlift", "Market",
            "Surplus", "Workshop", "Depot", "Command", "Clinic", "Fuel store", "Civic hall"};
    /** Group: 0 none, 1 civic, 2 economy, 3 support, 4 hazard. */
    public static final int[] CLASS_GROUP = {0, 1, 1, 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 1};
    public static final String[] CLASS_TEXT = {"",
            "An officer every 2 s (up to 30) while it's inside an intact haven",
            "Calm people within 400 m head for the nearest gate",
            "If its haven falls, 35% of the people inside take up arms",
            "Units within 300 m reach 50% farther",
            "Takes 5 people a second within 200 m out of town",
            "Units placed within 250 m cost 20% less",
            "The unit on it costs 60% less",
            "Barricades within 275 m mend 40 HP a second",
            "Guns within 250 m reload twice as fast",
            "Units within 250 m fire 25% faster",
            "Officers within 250 m survive their first bite",
            "Blows up when a blast reaches it",
            "Set it to work as a Precinct or a Loudspeaker"};
    public static final float PRECINCT_EVERY = 2;
    public static final int PRECINCT_CAP = 30;
    public static final float SPEAKER_RADIUS = 400, RELAY_RADIUS = 300, AIRLIFT_RADIUS = 200, AIRLIFT_RADIUS_BIG = 500,
            AIRLIFT_RATE = 5, MARKET_RADIUS = 250, WORKSHOP_RADIUS = 275, WORKSHOP_HPS = 40, DEPOT_RADIUS = 250,
            COMMAND_RADIUS = 250, CLINIC_RADIUS = 250, ARMORY_SHARE = 0.35f;

    public static float fuelRadius(float area) {
        return Math.min(200, 55 + 1.3f * (float) Math.sqrt(area));
    }

    // ------------------------------------------------------------------ abilities

    public static final int AB_DROP = 0, AB_MUSTER = 1, AB_SORTIE = 2, AB_BOMB = 3, AB_PINPOINT = 4, AB_FIRE = 5,
            AB_DEMOLISH = 6, AB_GUNCOPTER = 7, AB_LIFTCOPTER = 8, AB_GUNSHIP = 9, ABILITIES = 10;
    public static final String[] AB_NAME = {"Air drop", "Muster", "Sortie", "Bomb run", "Pinpoint strike", "Firebomb",
            "Demolish", "Gun chopper", "Lift chopper", "Orbit gunship"};
    public static final int[] AB_SP = {2, 2, 2, 2, 2, 2, 2, 3, 3, 4};
    /** Charges (or units) a level gives. */
    public static final int[] AB_PER_LEVEL = {1, 1, 1, 1, 4, 1, 1, 1, 1, 1};
    public static final int AB_MAX_LEVEL = 5;
    /** Arrival delay in seconds (halved by Quick deploy). */
    public static final float[] AB_DELAY = {3, 0, 0, 5, 3, 4, 2, 6, 6, 8};
    public static final String[] AB_TEXT = {
            "20 troopers land where you tap",
            "People near the tap take up arms",
            "Riflemen leave their post to hunt",
            "Six bombs in a strip: hits everyone",
            "One precise blast: hits everyone",
            "30 s of fire: hits everyone",
            "Drops a building on everyone under it",
            "Hunts the biggest crowds of zombies",
            "Flies street crowds to a haven",
            "Circles a spot, firing at the crowds"};
    public static final int DROP_TROOPERS = 20, SORTIE_TROOPERS = 8;
    public static final float DROP_RADIUS = 40, DROP_SPREAD = 10;
    public static final float MUSTER_RADIUS = 120, MUSTER_SHARE = 0.25f, MUSTER_COOLDOWN = 30;
    public static final float BOMB_STRIP = 240, BOMB_BLAST = 40, BOMB_DMG = 200;
    public static final int BOMBS = 6;
    public static final float PIN_BLAST = 25, PIN_DMG = 300;
    public static final float FIRE_RADIUS = 50, FIRE_SECONDS = 30, FIRE_DPS = 10;
    public static final float DEMOLISH_BRIDGE = 1500, DEMOLISH_REACH = 20;
    public static final int GUNCOPTER_ROUNDS = 200;
    /** The gun chopper's reach, speed and time away; on Brutal its bursts hit people within GUNCOPTER_SPLASH of its target. */
    public static final float GUNCOPTER_RANGE = 60, GUNCOPTER_SPEED = 30, GUNCOPTER_AWAY = 30, GUNCOPTER_SPLASH = 3;
    public static final int LIFT_SEATS = 60;
    public static final float LIFT_SPEED = 25;
    public static final float GUNSHIP_RADIUS = 150, GUNSHIP_ON = 60, GUNSHIP_OFF = 30, GUNSHIP_BARRAGE_EVERY = 6,
            GUNSHIP_MISSILE_DMG = 40, GUNSHIP_MISSILE_BLAST = 12;
    public static final int GUNSHIP_MISSILES = 12;

    // ------------------------------------------------------------------ edges (perks)

    /**
     * Edge 1 was "Extra havens" (three more havens than the two allowed) until 3.0.2 took away every count limit; it
     * is "Free havens" now (no $100 for each haven after the first) and keeps its number, so plans and progress that
     * name it load as they were.
     */
    public static final int EDGE_NONE = 0, EDGE_HAVENS = 1, EDGE_BRIDGES = 2, EDGE_QUICK = 3, EDGE_VOLATILE = 4, EDGES = 5;
    public static final String[] EDGE_NAME = {"None", "Free havens", "Brittle bridges", "Quick deploy", "Volatile officers"};
    public static final String[] EDGE_TEXT = {"", "Havens after the first cost no extra $100", "Bridges start at 28% HP",
            "Abilities arrive in half the time", "A bitten officer bursts, hurting zombies"};
    public static final float BRITTLE = 0.28f;

    // ------------------------------------------------------------------ zombies

    public static final int NORMAL = 0, HARD = 1, BRUTAL = 2;
    public static final String[] DIFF_NAME = {"Normal", "Hard", "Brutal"};

    public static float hpGrowth(int diff) {
        return diff == NORMAL ? 3 : diff == HARD ? 4 : 5;
    }

    public static float hpCap(int diff) {
        return diff == NORMAL ? 30 : diff == HARD ? 40 : 50;
    }

    /** Zombie hp after this many seconds of battle: min(cap, 1 + growth * minutes). */
    public static float zombieHp(float seconds, float growth, float cap) {
        return Math.min(cap, 1 + growth * seconds / 60f);
    }

    public static float mutantHp(float hp) {
        return Math.min(90, 3 * hp);
    }

    public static final int MUT_NONE = 0, BLOATER = 1, PLATED = 2, DIVER = 3;
    public static final String[] MUT_NAME = {"Zombie", "Bloater", "Plated", "Diver"};
    public static final float PLATE = 3;
    public static final float ZOMBIE_SPEED = 2.5f, PLATED_SPEED = 2.5f * 1.3f, DIVER_WATER = 0.6f;
    public static final float ZOMBIE_SIGHT = 50, BITE_RANGE = 1.5f, BITE_EVERY = 1, TURN_MIN = 1, TURN_MAX = 2;
    public static final float BLOATER_REACH = 9, BLOATER_WALL = 0.1f;
    public static final float BRIDGE_HP = 2000;

    /** Outbreak points on a stage. */
    public static int outbreaks(int stage, int diff) {
        return 1 + stage + (diff == NORMAL ? 0 : 1);
    }

    public static final float OUTBREAK_CLEAR = 60;
    /** Swarm knots: how often one may form, its countdown, the share of each kind. */
    public static final float KNOT_EVERY = 15, KNOT_COUNTDOWN = 10, KNOT_RADIUS = 30, KNOT_CLEAR = 80;
    /**
     * The most zombies a knot turns: 150 in the reference's cities of tens of thousands; ours take the same share
     * of the stage's crowd, one in 400 of its people (about 4 on stage 1, 6 on stage 2, 18 on stage 5), at least 4.
     */
    public static int knotMax(int people) {
        return Math.max(4, Math.round(people / 400f));
    }

    public static float knotChance(int stage, int diff) {
        if (stage < 2) return 0;
        return 0.05f * (stage - 1) + (diff == NORMAL ? 0 : 0.05f);
    }

    // ------------------------------------------------------------------ people

    public static final float CALM_SPEED = 1.3f, MILL_SPEED = 0.8f, WARY_SPEED = 1.5f, PANIC_SPEED = 2.4f,
            GUIDE_SPEED = 1.3f;
    /** After a panicked run, a person is out of breath for this long: walking, unable to run again. */
    public static final float WINDED_SECONDS = 6, WINDED_SPEED = 1.0f;
    /** How far a panicked person's run swings sideways (as a share of straight away). */
    public static final float ZIGZAG = 0.7f;
    public static final float PANIC_SIGHT = 40, WARY_SIGHT = 70, GUNFIRE_HEARD = 60, PANIC_SECONDS = 10,
            GATE_WALK_IN = 60, PANIC_GATE = 150;
    public static final float OFFICER_RANGE = 70, OFFICER_DMG = 5, OFFICER_EVERY = 1, OFFICER_SPEED = 1.6f,
            GUARD_LEASH = 30, KITE = 12;
    /** A precinct's officers see and shoot this far (the reference's police reach ~120 m [R]; troopers and militia 70). */
    public static final float POLICE_RANGE = 120;
    public static final float HUMAN_HP = 20;

    // ------------------------------------------------------------------ winning

    public static final float QUIET = 10, STRAGGLERS = 30, LANDLOCKED = 60;
    /**
     * A broken horde (ours): once at least this many zombies have walked and no more than this share of them are
     * still up, kills, bites and blows no longer hold the straggler countdown off.
     */
    public static final int BROKEN_MIN = 100;
    public static final float BROKEN_SHARE = 0.05f;

    /** The stage's minimum share alive (4% to 8%). */
    public static float minimum(int stage) {
        return 0.04f + 0.01f * (Math.max(1, stage) - 1);
    }

    public static final String[] BADGE = {"None", "Grit", "Steel", "Honor", "Valor", "Laurel", "Legend"};
    public static final int[] BADGE_COLOR = {0xFF8A8F98, 0xFFB07A4A, 0xFF8C9BAB, 0xFFD9A520, 0xFF2E86C1, 0xFF27AE60, 0xFFC0392B};

    /** The badge for a share saved (0..1): 0 none, 1 Grit (> 0), 2 Steel (>= 8%), 3 Honor (> 17%), 4 Valor (> 25%), 5 Laurel (>= 40%), 6 Legend (>= 60%). */
    public static int badge(float saved) {
        if (saved >= 0.60f) return 6;
        if (saved >= 0.40f) return 5;
        if (saved > 0.25f) return 4;
        if (saved > 0.17f) return 3;
        if (saved >= 0.08f) return 2;
        if (saved > 0) return 1;
        return 0;
    }

    public static String badgeRange(int b) {
        switch (b) {
            case 1: return "over 0%";
            case 2: return "8% or more";
            case 3: return "over 17%";
            case 4: return "over 25%";
            case 5: return "40% or more";
            case 6: return "60% or more";
            default: return "";
        }
    }

    // ------------------------------------------------------------------ stages

    public static final int STAGES = 5;
    /** The side of each stage's square, meters. */
    public static final int[] STAGE_SIDE = {700, 1000, 1400, 2000, 2800};
    /** Civilians on each stage (most a town that size holds: fewer if it has fewer homes). */
    public static final int[] STAGE_PEOPLE = {1500, 2500, 3500, 5000, 7000};

    /** Adaptive difficulty: assist levels (0..3) each give 10% more money and 10% slower zombie growth. */
    public static final int ASSIST_MAX = 3;
}
