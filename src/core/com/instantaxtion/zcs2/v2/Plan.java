package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** What the player placed before the outbreak, and where patient zero is. */
public final class Plan {
    public static final int POLICE = 0, ARMY = 1, ROADBLOCK = 2, ZONE = 3, KINDS = 4;
    public static final int[] COST = {400, 1000, 150, 600};
    public static final String[] NAME = {"Police squad", "Army squad", "Roadblock", "Safe zone"};
    public static final String[] SHORT = {"Police", "Army", "Roadblock", "Safe zone"};

    public static final class Item {
        public int kind;
        public float x, y;

        public Item(int kind, float x, float y) {
            this.kind = kind;
            this.x = x;
            this.y = y;
        }
    }

    public final List<Item> items = new ArrayList<Item>();
    /** Patient zero, or x < 0 if not picked (a random home is used). */
    public float pzX = -1, pzY = -1;

    public int spent() {
        int s = 0;
        for (Item i : items) s += COST[i.kind];
        return s;
    }

    public int count(int kind) {
        int n = 0;
        for (Item i : items) if (i.kind == kind) n++;
        return n;
    }

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(items.size());
        for (Item i : items) {
            o.writeByte(i.kind);
            o.writeFloat(i.x);
            o.writeFloat(i.y);
        }
        o.writeFloat(pzX);
        o.writeFloat(pzY);
    }

    public static Plan read(DataInputStream in) throws IOException {
        Plan p = new Plan();
        int n = in.readInt();
        if (n < 0 || n > 10000) throw new IOException("save is damaged");
        for (int k = 0; k < n; k++) p.items.add(new Item(in.readByte(), in.readFloat(), in.readFloat()));
        p.pzX = in.readFloat();
        p.pzY = in.readFloat();
        return p;
    }

    /** How close to patient zero squads and safe zones may be planned (the first cases are already there). */
    public static final float PZ_CLEAR = 150;

    /**
     * Why an item can't go at (x, y) in this town with this plan, or null if it can. Shared by the planner and the
     * simulation (which checks live placements the same way).
     */
    public static String invalid(Town t, int kind, float x, float y, List<Item> others, float[] zoneXY, int zones) {
        return invalid(t, kind, x, y, others, zoneXY, zones, -1, -1);
    }

    public static String invalid(Town t, int kind, float x, float y, List<Item> others, float[] zoneXY, int zones, float pzX, float pzY) {
        if (x < 0 || y < 0 || x >= t.sizeM() || y >= t.sizeM()) return "Outside the area";
        int c = t.cellAt(x, y);
        if (t.solid(c)) return t.cell[c] == Town.WATER ? "That's water" : "That's a building";
        if (t.reach[c] == 0) return "Can't get there from the roads";
        if (pzX >= 0 && kind != ROADBLOCK && d2(pzX, pzY, x, y) < PZ_CLEAR * PZ_CLEAR) return "Too close to patient zero";
        if (kind == ROADBLOCK) {
            if (t.cell[c] != Town.ROAD && t.cell[c] != Town.PATH) return "Roadblocks go on a street";
            if (others != null) for (Item i : others) if (i.kind == ROADBLOCK && d2(i.x, i.y, x, y) < 14 * 14) return "Too close to another roadblock";
        }
        if (kind == ZONE) {
            if (others != null) for (Item i : others) if (i.kind == ZONE && d2(i.x, i.y, x, y) < 60 * 60) return "Too close to another safe zone";
            if (zoneXY != null) for (int k = 0; k < zones; k++) if (d2(zoneXY[k * 2], zoneXY[k * 2 + 1], x, y) < 60 * 60) return "Too close to another safe zone";
            for (Town.Exit e : t.exits) if (d2(e.x, e.y, x, y) < 80 * 80) return "Too close to an exit";
        }
        return null;
    }

    static float d2(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return dx * dx + dy * dy;
    }
}
