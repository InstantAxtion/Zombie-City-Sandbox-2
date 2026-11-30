package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** What the player placed before the outbreak, and where patient zero is. */
public final class Plan {
    public static final int POLICE = 0, ARMY = 1, ROADBLOCK = 2, ZONE = 3, CHECKPOINT = 4, SNIPER = 5, FENCE = 6, DEPOT = 7,
            KINDS = 8;
    /** What each costs (a fence: per FENCE_STEP meters, started). */
    public static final int[] COST = {400, 1000, 150, 700, 500, 700, 50, 400};
    public static final String[] NAME = {"Police squad", "Army squad", "Roadblock", "Safe zone", "Checkpoint", "Sniper team",
            "Quarantine fence", "Supply point"};
    public static final String[] SHORT = {"Police", "Army", "Roadblock", "Safe zone", "Checkpoint", "Sniper", "Fence", "Supplies"};
    /** One line on what each does (the planning sheet and the brief). */
    public static final String[] WHAT = {
            "4 officers, 25 m range. Cheap, but easy to overrun",
            "6 soldiers, 40 m range. Accurate and hard to bite",
            "Stops zombies, lets people through",
            "Shelters 250 people. 2 guards and a bus out of town",
            "At an exit: stops the infected. Slows the way out",
            "2 marksmen on a rooftop, 90 m range, slow fire",
            "Blocks everyone. A crowd of zombies can break it",
            "Units within 30 m refill their ammunition",
    };
    /** A fence is paid for per this many meters (started), and can be this long at most. */
    public static final float FENCE_STEP = 10, FENCE_MAX = 60;

    public static final class Item {
        public int kind;
        public float x, y;
        /** The far end (a fence), else the same as x, y. */
        public float x2, y2;

        public Item(int kind, float x, float y) {
            this(kind, x, y, x, y);
        }

        public Item(int kind, float x, float y, float x2, float y2) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.x2 = x2;
            this.y2 = y2;
        }

        public int cost() {
            return kind == FENCE ? fenceCost(x, y, x2, y2) : COST[kind];
        }
    }

    public static int fenceCost(float x, float y, float x2, float y2) {
        float len = (float) Math.sqrt(d2(x, y, x2, y2));
        return COST[FENCE] * Math.max(1, (int) Math.ceil(len / FENCE_STEP - 0.01f));
    }

    public final List<Item> items = new ArrayList<Item>();
    /** Patient zero, or x < 0 if not picked (a random home is used). */
    public float pzX = -1, pzY = -1;

    public int spent() {
        int s = 0;
        for (Item i : items) s += i.cost();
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
            o.writeFloat(i.x2);
            o.writeFloat(i.y2);
        }
        o.writeFloat(pzX);
        o.writeFloat(pzY);
    }

    public static Plan read(DataInputStream in) throws IOException {
        Plan p = new Plan();
        int n = in.readInt();
        if (n < 0 || n > 10000) throw new IOException("save is damaged");
        for (int k = 0; k < n; k++) {
            int kind = in.readByte();
            if (kind < 0 || kind >= KINDS) throw new IOException("save is damaged");
            p.items.add(new Item(kind, in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat()));
        }
        p.pzX = in.readFloat();
        p.pzY = in.readFloat();
        return p;
    }

    /** How close to patient zero squads, snipers, supplies and safe zones may be planned (the first cases are there). */
    public static final float PZ_CLEAR = 150;
    /** How close to patient zero a fence may start or end. */
    public static final float PZ_CLEAR_FENCE = 60;
    /** How near an exit a checkpoint must be put. */
    public static final float CHECKPOINT_SNAP = 70;

    /** The exit a checkpoint tapped at (x, y) goes to, or -1. */
    public static int exitNear(Town t, float x, float y) {
        int best = -1;
        float bd = CHECKPOINT_SNAP * CHECKPOINT_SNAP;
        for (int k = 0; k < t.exits.size(); k++) {
            Town.Exit e = t.exits.get(k);
            float d = d2(e.x, e.y, x, y);
            if (d < bd) {
                bd = d;
                best = k;
            }
        }
        return best;
    }

    /** Where an item tapped at (x, y) really goes: a checkpoint snaps to its exit, a sniper to the middle of the roof cell. */
    public static float[] snap(Town t, int kind, float x, float y) {
        if (kind == CHECKPOINT) {
            int e = exitNear(t, x, y);
            if (e >= 0) return new float[]{t.exits.get(e).x, t.exits.get(e).y};
        }
        if (kind == SNIPER && x >= 0 && y >= 0 && x < t.sizeM() && y < t.sizeM()) {
            int c = t.cellAt(x, y);
            return new float[]{(c % t.W + 0.5f) * Town.CELL, (c / t.W + 0.5f) * Town.CELL};
        }
        return new float[]{x, y};
    }

    /** A rooftop next to the streets (within 16 m of somewhere people can walk). */
    static boolean rooftop(Town t, float x, float y) {
        int c = t.cellAt(x, y);
        if (t.cell[c] != Town.BUILDING) return false;
        int cx = c % t.W, cy = c / t.W, r = 4;
        for (int yy = Math.max(0, cy - r); yy <= Math.min(t.H - 1, cy + r); yy++)
            for (int xx = Math.max(0, cx - r); xx <= Math.min(t.W - 1, cx + r); xx++)
                if (t.reach[yy * t.W + xx] != 0) return true;
        return false;
    }

    /**
     * Why an item can't go at (x, y) in this town with this plan, or null if it can. Shared by the planner and the
     * simulation (which checks live placements the same way). A fence is checked with invalidFence.
     */
    public static String invalid(Town t, int kind, float x, float y, List<Item> others, float[] zoneXY, int zones) {
        return invalid(t, kind, x, y, others, zoneXY, zones, -1, -1);
    }

    public static String invalid(Town t, int kind, float x, float y, List<Item> others, float[] zoneXY, int zones, float pzX, float pzY) {
        if (x < 0 || y < 0 || x >= t.sizeM() || y >= t.sizeM()) return "Outside the area";
        int c = t.cellAt(x, y);
        if (kind == SNIPER) {
            if (!rooftop(t, x, y)) return t.cell[c] == Town.BUILDING ? "Too far from the street to get up there" : "Snipers go on a rooftop";
            if (pzX >= 0 && d2(pzX, pzY, x, y) < PZ_CLEAR * PZ_CLEAR) return "Too close to patient zero";
            if (others != null) for (Item i : others) if (i.kind == SNIPER && d2(i.x, i.y, x, y) < 30 * 30) return "Too close to another sniper team";
            return null;
        }
        if (kind == CHECKPOINT) {
            int e = exitNear(t, x, y);
            if (e < 0) return "Checkpoints go at an exit (the green arrows)";
            Town.Exit ex = t.exits.get(e);
            if (others != null) for (Item i : others) if (i.kind == CHECKPOINT && exitNear(t, i.x, i.y) == e) return "That exit has a checkpoint";
            if (t.solidAt(ex.x, ex.y)) return "That exit is blocked";
            return null;
        }
        if (t.solid(c)) return t.cell[c] == Town.WATER ? "That's water" : "That's a building";
        if (t.reach[c] == 0) return "Can't get there from the roads";
        if (pzX >= 0 && kind != ROADBLOCK && kind != FENCE && d2(pzX, pzY, x, y) < PZ_CLEAR * PZ_CLEAR) return "Too close to patient zero";
        if (kind == ROADBLOCK) {
            if (t.cell[c] != Town.ROAD && t.cell[c] != Town.PATH) return "Roadblocks go on a street";
            if (others != null) for (Item i : others) if (i.kind == ROADBLOCK && d2(i.x, i.y, x, y) < 14 * 14) return "Too close to another roadblock";
        }
        if (kind == DEPOT && others != null)
            for (Item i : others) if (i.kind == DEPOT && d2(i.x, i.y, x, y) < 100 * 100) return "Too close to another supply point";
        if (kind == ZONE) {
            if (others != null) for (Item i : others) if (i.kind == ZONE && d2(i.x, i.y, x, y) < 60 * 60) return "Too close to another safe zone";
            if (zoneXY != null) for (int k = 0; k < zones; k++) if (d2(zoneXY[k * 2], zoneXY[k * 2 + 1], x, y) < 60 * 60) return "Too close to another safe zone";
            for (Town.Exit e : t.exits) if (d2(e.x, e.y, x, y) < 80 * 80) return "Too close to an exit";
        }
        return null;
    }

    /** Why a fence can't run from (x, y) to (x2, y2), or null if it can. */
    public static String invalidFence(Town t, float x, float y, float x2, float y2, float pzX, float pzY) {
        if (x < 0 || y < 0 || x >= t.sizeM() || y >= t.sizeM() || x2 < 0 || y2 < 0 || x2 >= t.sizeM() || y2 >= t.sizeM())
            return "Outside the area";
        float len = (float) Math.sqrt(d2(x, y, x2, y2));
        if (len < 4) return "Tap farther away for the other end";
        if (len > FENCE_MAX + 0.5f) return "A fence is " + (int) FENCE_MAX + " m long at most";
        if (pzX >= 0 && (d2(pzX, pzY, x, y) < PZ_CLEAR_FENCE * PZ_CLEAR_FENCE || d2(pzX, pzY, x2, y2) < PZ_CLEAR_FENCE * PZ_CLEAR_FENCE))
            return "Too close to patient zero";
        for (Town.Exit e : t.exits) {
            for (int s = 0; s <= 8; s++) {
                float px = x + (x2 - x) * s / 8f, py = y + (y2 - y) * s / 8f;
                if (d2(e.x, e.y, px, py) < 24 * 24) return "Too close to an exit (a checkpoint goes there)";
            }
        }
        // somewhere along it must be open ground: a fence across nothing does nothing
        boolean any = false;
        for (int s = 0; s <= 16 && !any; s++) any = !t.solidAt(x + (x2 - x) * s / 16f, y + (y2 - y) * s / 16f);
        return any ? null : "Nothing to fence there";
    }

    static float d2(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return dx * dx + dy * dy;
    }
}
