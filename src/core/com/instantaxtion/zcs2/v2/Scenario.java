package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Everything that sets up one game before the player plans it: the town and the part of it played, the people, the
 * budget, what may be placed, patient zero, the clock, the targets and what happens on the way (mission events). A
 * mission is a fixed Scenario; a quick game makes one from the player's choices.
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
    /** More breaches than this: one star at most. */
    public int breachesAllowed = 5;
    /** The star that also needs the outbreak contained (3 normally; 2 makes containment the goal; 0 never). */
    public int containStars = 3;
    /** Three stars also need no more breaches than this (-1: only breachesAllowed counts). */
    public int breaches3 = -1;
    /** Which Plan kinds may be placed. */
    public boolean[] allowed = {true, true, true, true, true, true, true, true};
    /**
     * The force upgrades this game is played with (Progress.U_*, levels 0 to 3): set once when the game is set up and
     * saved with it, so a saved game or a replay plays the same whatever the player buys later. The budget upgrade is
     * already in budget.
     */
    public int[] upgrades = new int[Progress.UPGRADES];

    /** Something that happens at a set time in a mission. */
    public static final class Event {
        public static final int BUS = 1, BRIDGE = 2, EXIT_CLOSED = 3, FUNDS = 4, OUTBREAK = 5, REINFORCE = 6;
        public int type;
        /** Game seconds after the start. */
        public int at;
        public float x, y;
        /**
         * BUS: passengers, of whom m are infected. BRIDGE: the raised span's half width in meters; m its seconds up (0:
         * for good). FUNDS: dollars. OUTBREAK: new zombies (and twice as many bitten). REINFORCE: the Plan kind (police,
         * army) sent free to (x, y).
         */
        public int n, m;
        /** The news when it happens, and the warning a minute before (empty: none). */
        public String text = "", warn = "";

        public Event() {
        }

        public Event(int type, int at, float x, float y, int n, int m, String warn, String text) {
            this.type = type;
            this.at = at;
            this.x = x;
            this.y = y;
            this.n = n;
            this.m = m;
            this.warn = warn;
            this.text = text;
        }
    }

    public final List<Event> events = new ArrayList<Event>();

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
        o.writeInt(containStars);
        o.writeInt(breaches3);
        o.writeInt(Plan.KINDS);
        for (int i = 0; i < Plan.KINDS; i++) o.writeBoolean(allowed[i]);
        o.writeBoolean(pzHidden);
        o.writeInt(events.size());
        for (Event e : events) {
            o.writeInt(e.type);
            o.writeInt(e.at);
            o.writeFloat(e.x);
            o.writeFloat(e.y);
            o.writeInt(e.n);
            o.writeInt(e.m);
            o.writeUTF(e.warn);
            o.writeUTF(e.text);
        }
        o.writeInt(Progress.UPGRADES);
        for (int u = 0; u < Progress.UPGRADES; u++) o.writeByte(upgrades[u]);
    }

    public static Scenario read(DataInputStream in) throws IOException {
        return read(in, SaveIO.VERSION);
    }

    /** Reads a scenario written by save format version (2: before upgrades, read as none). */
    public static Scenario read(DataInputStream in, int version) throws IOException {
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
        s.containStars = in.readInt();
        s.breaches3 = in.readInt();
        int kinds = in.readInt();
        if (kinds < 0 || kinds > 64) throw new IOException("save is damaged");
        for (int i = 0; i < kinds; i++) {
            boolean a = in.readBoolean();
            if (i < Plan.KINDS) s.allowed[i] = a;
        }
        s.pzHidden = in.readBoolean();
        int ne = in.readInt();
        if (ne < 0 || ne > 64) throw new IOException("save is damaged");
        for (int k = 0; k < ne; k++) {
            Event e = new Event();
            e.type = in.readInt();
            e.at = in.readInt();
            e.x = in.readFloat();
            e.y = in.readFloat();
            e.n = in.readInt();
            e.m = in.readInt();
            e.warn = in.readUTF();
            e.text = in.readUTF();
            s.events.add(e);
        }
        if (version >= 3) {
            int nu = in.readInt();
            if (nu < 0 || nu > 64) throw new IOException("save is damaged");
            for (int u = 0; u < nu; u++) {
                int lv = in.readByte();
                if (lv < 0 || lv > Progress.TIERS) throw new IOException("save is damaged");
                if (u < Progress.UPGRADES) s.upgrades[u] = lv;
            }
        }
        return s;
    }

    /** A copy to play (missions hand out fresh copies, so a game never changes the list). */
    public Scenario copy() {
        Scenario s = new Scenario();
        s.id = id;
        s.title = title;
        s.brief = brief;
        s.mapId = mapId;
        s.genSeed = genSeed;
        s.genSideM = genSideM;
        s.centerX = centerX;
        s.centerY = centerY;
        s.areaM = areaM;
        s.population = population;
        s.budget = budget;
        s.seed = seed;
        s.pzFixed = pzFixed;
        s.pzX = pzX;
        s.pzY = pzY;
        s.pzCount = pzCount;
        s.timeLimit = timeLimit;
        s.stars = stars.clone();
        s.breachesAllowed = breachesAllowed;
        s.containStars = containStars;
        s.breaches3 = breaches3;
        s.allowed = allowed.clone();
        s.pzHidden = pzHidden;
        s.upgrades = upgrades.clone();
        for (Event e : events) s.events.add(new Event(e.type, e.at, e.x, e.y, e.n, e.m, e.warn, e.text));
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
