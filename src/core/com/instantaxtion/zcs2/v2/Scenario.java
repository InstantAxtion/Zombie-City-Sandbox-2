package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Everything that sets up one game before the player plans it: the town and the part of it played, the people, the
 * budget, what may be placed, patient zero, the clock and the targets. A mission is a fixed Scenario; a quick game
 * makes one from the player's choices.
 */
public final class Scenario {
    /** The mission's id, or "quick". */
    public String id = "quick";
    public String title = "Quick game";
    public String brief = "";
    /** A real town: its map id. 0 means a generated town from genSeed. */
    public long mapId;
    public long genSeed = 1;
    public int genSideM = 2560;
    /** The center of the play area in the map's meters (-1: the main town), and its side. */
    public float centerX = -1, centerY = -1;
    public int areaM = 2400;
    public int population = 2000;
    public int budget = 5000;
    public long seed = 1;
    /** Patient zero: fixed by the mission (pzX, pzY), or the player's pick (or random if they leave it). */
    public boolean pzFixed;
    public float pzX = -1, pzY = -1;
    public int pzCount = 1;
    /** Patient zero is somewhere random, not shown while planning (a quick game's choice). */
    public boolean pzHidden;
    /** The mission clock, in seconds of game time. */
    public int timeLimit = 1800;
    /** The share of the population to save for 1, 2 and 3 stars. */
    public float[] stars = {0.4f, 0.6f, 0.8f};
    public int breachesAllowed = 5;
    /** Which of Plan.POLICE, ARMY, ROADBLOCK, ZONE may be placed. */
    public boolean[] allowed = {true, true, true, true};

    public boolean generated() {
        return mapId == 0;
    }

    public void write(DataOutputStream o) throws IOException {
        o.writeUTF(id);
        o.writeUTF(title);
        o.writeUTF(brief);
        o.writeLong(mapId);
        o.writeLong(genSeed);
        o.writeInt(genSideM);
        o.writeFloat(centerX);
        o.writeFloat(centerY);
        o.writeInt(areaM);
        o.writeInt(population);
        o.writeInt(budget);
        o.writeLong(seed);
        o.writeBoolean(pzFixed);
        o.writeFloat(pzX);
        o.writeFloat(pzY);
        o.writeInt(pzCount);
        o.writeInt(timeLimit);
        for (int i = 0; i < 3; i++) o.writeFloat(stars[i]);
        o.writeInt(breachesAllowed);
        for (int i = 0; i < 4; i++) o.writeBoolean(allowed[i]);
        o.writeBoolean(pzHidden);
    }

    public static Scenario read(DataInputStream in) throws IOException {
        Scenario s = new Scenario();
        s.id = in.readUTF();
        s.title = in.readUTF();
        s.brief = in.readUTF();
        s.mapId = in.readLong();
        s.genSeed = in.readLong();
        s.genSideM = in.readInt();
        s.centerX = in.readFloat();
        s.centerY = in.readFloat();
        s.areaM = in.readInt();
        s.population = in.readInt();
        s.budget = in.readInt();
        s.seed = in.readLong();
        s.pzFixed = in.readBoolean();
        s.pzX = in.readFloat();
        s.pzY = in.readFloat();
        s.pzCount = in.readInt();
        s.timeLimit = in.readInt();
        for (int i = 0; i < 3; i++) s.stars[i] = in.readFloat();
        s.breachesAllowed = in.readInt();
        for (int i = 0; i < 4; i++) s.allowed[i] = in.readBoolean();
        s.pzHidden = in.readBoolean();
        return s;
    }

    /** Makes the town this scenario is played on. */
    public Town buildTown() throws IOException {
        if (generated()) {
            ZcmMap m = TownGen.generate(genSeed, genSideM);
            return Town.build(m, false, -1, -1, Math.min(areaM, genSideM));
        }
        ZcmMap m = Maps.load(mapId);
        return Town.build(m, true, centerX, centerY, areaM);
    }
}
