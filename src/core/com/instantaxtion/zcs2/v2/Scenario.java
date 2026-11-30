package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * One battle's setup: the town and the square played, the stage, how many people, the difficulty, any rule changes
 * (free play), what the player has unlocked, and the seed and attempt number the outbreak is drawn from. Saved with
 * the game; with the plan and the battle's commands it is the whole game.
 */
public final class Scenario {
    /** "c(campaign)s(stage)" for a campaign stage, "free" for free play. */
    public String id = "free";
    public String title = "", brief = "";
    public int campaign = -1;
    /** 1 to 5. */
    public int stage = 1;
    /** A real map (its id), or 0 for a made-up town from genSeed. */
    public long mapId;
    public long genSeed;
    public int genSideM = 3200;
    /** Where the square is centered, in the map's meters (below 0: the map's main place). */
    public float centerX = -1, centerY = -1;
    public int areaM = 1000;
    /** The civilians asked for (fewer if the town has few homes). */
    public int people = 1000;
    public long seed = 1;
    /** Retries so far (moves the outbreak). */
    public int attempt;
    public int difficulty = Rules.NORMAL;
    public boolean adaptive;
    public int assist;

    // ---- rule changes (free play): any change makes the game unranked
    public float moneyMul = 1, growthMul = 1, speedMul = 1;
    public int spBonus, capOverride, outbreakDelta;
    public boolean edgeWaves;
    public float quiet = Rules.QUIET, stragglers = Rules.STRAGGLERS;

    // ---- unlocks this game was set up with
    public final boolean[] units = new boolean[Rules.UNIT_KINDS];
    public final boolean[] hazards = new boolean[Rules.HAZARD_KINDS];
    public final boolean[] abilities = new boolean[Rules.ABILITIES];
    public final boolean[] edges = new boolean[Rules.EDGES];
    /** Lanes and rally points (always, but kept as flags for the tutorial). */
    public boolean lanes = true;
    /** The first stage's guided tour. */
    public boolean tutorial;

    public Scenario() {
        java.util.Arrays.fill(units, true);
        java.util.Arrays.fill(hazards, true);
        java.util.Arrays.fill(abilities, true);
        java.util.Arrays.fill(edges, true);
    }

    public boolean generated() {
        return mapId == 0;
    }

    public boolean free() {
        return campaign < 0;
    }

    /** Any rule changed from the standard game? */
    public boolean ruleChanged() {
        return moneyMul != 1 || growthMul != 1 || speedMul != 1 || spBonus != 0 || capOverride != 0 || outbreakDelta != 0
                || edgeWaves || quiet != Rules.QUIET || stragglers != Rules.STRAGGLERS;
    }

    public boolean ranked() {
        return !ruleChanged();
    }

    /** The townsfolk the money formula counts for this many people on the map (see {@link Rules#crowd}). */
    public int crowd(int civilians) {
        return Rules.crowd(civilians, areaM, people);
    }

    /** The stage's money for this many people on the map (with the rule change and the assist). */
    public int money(int civilians) {
        float m = Rules.money(crowd(civilians)) * moneyMul * (1 + 0.1f * assist);
        return Math.round(m);
    }

    public int skillPoints(int civilians) {
        return Math.max(0, Rules.skillPoints(civilians, stage) + spBonus);
    }

    public float growth() {
        return Rules.hpGrowth(difficulty) * growthMul * (1 - 0.1f * assist);
    }

    public float cap() {
        return capOverride > 0 ? capOverride : Rules.hpCap(difficulty);
    }

    public float minimum() {
        return Rules.minimum(stage);
    }

    public int outbreakPoints() {
        return Math.max(1, Rules.outbreaks(stage, difficulty) + outbreakDelta);
    }

    /** The seed the outbreak is drawn from: the game's seed and the attempt. */
    public long battleSeed() {
        return seed * 0x9E3779B97F4A7C15L + attempt * 0xD1B54A32D192ED03L + 1;
    }

    public Town buildTown() throws IOException {
        if (generated()) {
            ZcmMap m = TownGen.generate(genSeed, genSideM);
            return Town.build(m, false, -1, -1, Math.min(areaM, genSideM));
        }
        ZcmMap m = Maps.load(mapId);
        return Town.build(m, true, centerX, centerY, areaM);
    }

    public String townName() {
        if (generated()) return TownGen.nameFor(genSeed);
        Maps.Entry e = Maps.find(mapId);
        return e == null ? "A town" : e.name;
    }

    public Scenario copy() {
        try {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            write(o);
            o.flush();
            return read(new DataInputStream(new java.io.ByteArrayInputStream(b.toByteArray())));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    // ------------------------------------------------------------------ saving

    static final int VERSION = 1;

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(VERSION);
        o.writeUTF(id);
        o.writeUTF(title);
        o.writeUTF(brief);
        o.writeInt(campaign);
        o.writeInt(stage);
        o.writeLong(mapId);
        o.writeLong(genSeed);
        o.writeInt(genSideM);
        o.writeFloat(centerX);
        o.writeFloat(centerY);
        o.writeInt(areaM);
        o.writeInt(people);
        o.writeLong(seed);
        o.writeInt(attempt);
        o.writeInt(difficulty);
        o.writeBoolean(adaptive);
        o.writeInt(assist);
        o.writeFloat(moneyMul);
        o.writeFloat(growthMul);
        o.writeFloat(speedMul);
        o.writeInt(spBonus);
        o.writeInt(capOverride);
        o.writeInt(outbreakDelta);
        o.writeBoolean(edgeWaves);
        o.writeFloat(quiet);
        o.writeFloat(stragglers);
        writeFlags(o, units);
        writeFlags(o, hazards);
        writeFlags(o, abilities);
        writeFlags(o, edges);
        o.writeBoolean(lanes);
        o.writeBoolean(tutorial);
    }

    public static Scenario read(DataInputStream in) throws IOException {
        int v = in.readInt();
        if (v != VERSION) throw new IOException("This game is from another version.");
        Scenario s = new Scenario();
        s.id = in.readUTF();
        s.title = in.readUTF();
        s.brief = in.readUTF();
        s.campaign = in.readInt();
        s.stage = in.readInt();
        s.mapId = in.readLong();
        s.genSeed = in.readLong();
        s.genSideM = in.readInt();
        s.centerX = in.readFloat();
        s.centerY = in.readFloat();
        s.areaM = in.readInt();
        s.people = in.readInt();
        s.seed = in.readLong();
        s.attempt = in.readInt();
        s.difficulty = in.readInt();
        s.adaptive = in.readBoolean();
        s.assist = in.readInt();
        s.moneyMul = in.readFloat();
        s.growthMul = in.readFloat();
        s.speedMul = in.readFloat();
        s.spBonus = in.readInt();
        s.capOverride = in.readInt();
        s.outbreakDelta = in.readInt();
        s.edgeWaves = in.readBoolean();
        s.quiet = in.readFloat();
        s.stragglers = in.readFloat();
        readFlags(in, s.units);
        readFlags(in, s.hazards);
        readFlags(in, s.abilities);
        readFlags(in, s.edges);
        s.lanes = in.readBoolean();
        s.tutorial = in.readBoolean();
        if (s.stage < 1 || s.stage > Rules.STAGES || s.areaM < 64 || s.people < 0 || s.difficulty < 0 || s.difficulty > 2)
            throw new IOException("The game is damaged.");
        return s;
    }

    private static void writeFlags(DataOutputStream o, boolean[] f) throws IOException {
        o.writeInt(f.length);
        for (boolean b : f) o.writeBoolean(b);
    }

    private static void readFlags(DataInputStream in, boolean[] f) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 64) throw new IOException("The game is damaged.");
        for (int k = 0; k < n; k++) {
            boolean b = in.readBoolean();
            if (k < f.length) f[k] = b;
        }
    }
}
