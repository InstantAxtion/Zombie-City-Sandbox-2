package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * The ferries of an island country (Nation.ferries): each crosses its stretch of open water on a schedule, an hour
 * a crossing, one way then back. In normal times they carry islanders and visitors both ways (the numbers even out);
 * once the dead are in a town at either end, each sailing from it is packed with people getting away, and the hidden
 * bitten among them carry the infection across. The President closes them (or the player does, from the Town tool),
 * and a ferry whose terminal the dead have reached stays tied up. The road graph has no edge across the water: cars
 * and hordes can't follow.
 * Only in games on a nation with ferries (so every other game is exactly as before).
 */
public final class Ferries extends Module {
    /** Per ferry: closed (by order), and the game seconds into the current crossing. */
    public final boolean[] closed;
    public final float[] at;
    /** Per ferry: sailings made, people carried and the hidden bitten among them. */
    public final int[] sailings, carried, bitten;
    /** Everyone a ferry took away from the dead, and the bitten they took across, all told. */
    public int refugees, seeded;
    /** Sectors where a boat put the infected or the dead ashore (tests: the only way across open water). */
    public final java.util.BitSet landed = new java.util.BitSet();
    private final List<int[]> fs;

    public Ferries(World w) {
        super(w);
        fs = w.r.nation.ferries;
        int n = fs.size();
        closed = new boolean[n];
        at = new float[n];
        sailings = new int[n];
        carried = new int[n];
        bitten = new int[n];
        // their timetables don't all start on the hour
        for (int i = 0; i < n; i++) at[i] = Rng.unit(w.seed, i, 0xFE77) * crossing();
    }

    @Override
    public String id() {
        return "ferries";
    }

    public int count() {
        return fs.size();
    }

    /** Game seconds a crossing takes (one way). */
    public float crossing() {
        return w.c.rule("ferryCrossing", 60);
    }

    /** Ferry i's two terminal junctions and the settlement each serves. */
    public int[] ferry(int i) {
        return fs.get(i);
    }

    /** Where ferry i is now (px), and which way it's heading: {x, y, dx, dy, tied up 1 / 0}. */
    public float[] position(int i) {
        RoadGraph g = w.r.roads;
        int[] f = fs.get(i);
        float ax = g.nx[f[0]], ay = g.ny[f[0]], bx = g.nx[f[1]], by = g.ny[f[1]];
        float c = crossing(), t = at[i] % (2 * c);
        boolean back = t >= c;
        float u = (back ? t - c : t) / c;
        u = u * u * (3 - 2 * u); // leaving and coming in slowly
        if (back) u = 1 - u;
        boolean tied = stopped(i);
        if (tied) u = back ? 1 : 0;
        float dx = (bx - ax) * (back ? -1 : 1), dy = (by - ay) * (back ? -1 : 1);
        return new float[]{ax + (bx - ax) * u, ay + (by - ay) * u, dx, dy, tied ? 1 : 0};
    }

    /** Tied up: closed by order, or the dead at a terminal. */
    public boolean stopped(int i) {
        if (closed[i]) return true;
        int[] f = fs.get(i);
        return overrun(f[0]) || overrun(f[1]);
    }

    private boolean overrun(int node) {
        int s = sectorOf(node);
        return s >= 0 && w.sec.zIn[s] > 20;
    }

    private int sectorOf(int node) {
        RoadGraph g = w.r.roads;
        int tx = (int) (g.nx[node] / Tile.SIZE), ty = (int) (g.ny[node] / Tile.SIZE);
        if (tx < 0 || ty < 0 || tx >= w.r.W || ty >= w.r.H) return -1;
        return (ty / w.r.sect) * w.sec.sw + tx / w.r.sect;
    }

    /** Closes every ferry (or opens them again): the President's order, or the player's. */
    public void setClosed(boolean c, boolean player) {
        boolean any = false;
        for (int i = 0; i < closed.length; i++) {
            if (closed[i] != c) any = true;
            closed[i] = c;
        }
        if (!any) return;
        Command.Official p = w.command.official(Command.PRESIDENT, -1);
        String who = player || p == null ? "Order" : w.command.name(p);
        w.news.headline(who + ": " + (c ? "the ferries are stopped. Nobody crosses to or from the islands." : "the ferries are running again."), -1, -1);
    }

    public boolean allClosed() {
        for (boolean c : closed) if (!c) return false;
        return closed.length > 0;
    }

    @Override
    public void update(float dt) {
        // the President stops them once the alert is high enough (unless the player makes that call)
        if (!w.roles.decidesNation() && !allClosed() && w.gov.level >= w.rule("closeFerriesAt", 3)) setClosed(true, false);
        float c = crossing();
        for (int i = 0; i < fs.size(); i++) {
            if (stopped(i)) continue;
            float before = at[i];
            at[i] += dt;
            // a sailing arrives each time a crossing's worth of time comes round
            if ((int) (before / c) != (int) (at[i] / c)) arrive(i, ((int) (at[i] / c) & 1) == 0); // (crossing k - 1 just ended: an even one went from end 0 to end 1)
            if (at[i] > 1e6f) at[i] -= 2 * c * (int) (1e6f / (2 * c)); // (keep the float precise)
        }
    }

    /** A sailing of ferry i reaches its far side (from end 0 to end 1, or back if 'back'). */
    private void arrive(int i, boolean back) {
        int[] f = fs.get(i);
        int from = back ? 1 : 0, to = 1 - from;
        sailings[i]++;
        int src = f[2 + from], dst = f[2 + to];
        int sa = sectorOf(f[from]), sb = sectorOf(f[to]);
        if (sa < 0 || sb < 0) return;
        int cap = (int) w.rule("ferryPassengers", 600);
        // who sails: people getting away from a town the dead have reached, else the everyday crossing (it evens out)
        int[] list = src >= 0 && src < w.sec.idx.bySettlement.length ? w.sec.idx.bySettlement[src] : new int[]{sa};
        long z = 0, inf = 0, pop = 0;
        for (int s : list) {
            z += w.sec.zIn[s];
            inf += (long) w.sec.inf[s];
            pop += w.sec.popIn[s];
        }
        carried[i] += cap;
        if (z <= 0 && inf <= 0) return;
        if (list.length == 0) return;
        // refugees from the town's sector with most people near the terminal: its own, or the town's fullest of a few
        int s = sa;
        for (int k = 0; k < Math.min(6, list.length); k++) {
            int c2 = list[Rng.hashInt(w.seed, sailings[i] * 7L + k, i, list.length)];
            if (w.sec.popIn[c2] > w.sec.popIn[s]) s = c2;
        }
        int k = Math.min(cap, Math.max(0, w.sec.popIn[s]));
        if (k <= 0) return;
        w.sec.idx.addPop(s, -k);
        w.sec.idx.addPop(sb, k);
        refugees += k;
        // the hidden bitten among them: their share of the town, and more (the bitten flee too)
        float share = pop > 0 ? (float) inf / pop : 0;
        int b = (int) Math.min(k, Math.floor(k * share * 3 + Rng.unit(w.seed, sailings[i], i * 31L + 5)));
        if (b > 0) {
            int t = w.sec.touch(sb);
            int moved = Math.min(b, w.sec.popIn[t]);
            w.sec.popIn[t] -= moved;
            w.sec.inf[t] += moved;
            bitten[i] += moved;
            landed.set(t);
            seeded += moved;
        }
        if (dst >= 0 && refugees == k) w.news.headline("Packed ferries are leaving " + w.r.settlements.get(src >= 0 ? src : dst).name + " for "
                + w.r.settlements.get(dst).name + ".", w.r.roads.nx[f[to]], w.r.roads.ny[f[to]]);
    }

    /** A line for the report: what the ferries did. */
    public String story() {
        if (refugees == 0) return null;
        return "The ferries took " + News.num(refugees) + " people away from the dead" + (seeded > 0 ? ", and " + News.num(seeded) + " of the hidden bitten with them" : "")
                + (allClosed() ? " before they were stopped." : ".");
    }

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(fs.size());
        for (int i = 0; i < fs.size(); i++) {
            o.writeBoolean(closed[i]);
            o.writeFloat(at[i]);
            o.writeInt(sailings[i]);
            o.writeInt(carried[i]);
            o.writeInt(bitten[i]);
        }
        o.writeInt(refugees);
        o.writeInt(seeded);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        int n = in.readInt();
        for (int i = 0; i < n; i++) {
            boolean c = in.readBoolean();
            float a = in.readFloat();
            int s = in.readInt(), ca = in.readInt(), b = in.readInt();
            if (i >= closed.length) continue;
            closed[i] = c;
            at[i] = a;
            sailings[i] = s;
            carried[i] = ca;
            bitten[i] = b;
        }
        refugees = in.readInt();
        seeded = in.readInt();
    }
}
