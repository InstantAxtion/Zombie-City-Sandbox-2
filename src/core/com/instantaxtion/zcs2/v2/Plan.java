package com.instantaxtion.zcs2.v2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The player's plan, made while the game is paused: havens (outlines on the plot grid) with their gates and
 * barricade levels, barriers, units on buildings, street hazards, lanes, rally points, the class chosen for civic
 * halls, and the loadout (ability levels bought with skill points, and an edge). What it costs and what it does is
 * worked out by {@link Layout}. Saved with the game; copied whole for Undo.
 */
public final class Plan {
    /** Havens: outlines, x0, y0, x1, y1, ... in plots (vertices at plot centers). */
    public final List<int[]> havens = new ArrayList<int[]>();
    /** Barriers: px0, py0, px1, py1 in plots. */
    public final List<int[]> barriers = new ArrayList<int[]>();
    /** Gate plots (plot indices). */
    public final IntList gates = new IntList();
    /** Barricade levels above 1: plot index and level, in pairs. */
    public final IntList levels = new IntList();

    /** Units: building, kind, level, marksman aim (degrees, 0 = east), target mode (0 nearest, 1 farthest). */
    public final IntList uBld = new IntList(), uKind = new IntList(), uLevel = new IntList(), uAim = new IntList(),
            uMode = new IntList();
    /** Hazards: kind and cell. */
    public final IntList hKind = new IntList(), hCell = new IntList();
    /** Lanes: x0, y0, x1, y1, width (meters). */
    public final List<float[]> lanes = new ArrayList<float[]>();
    /** Rally points: x, y, radius (meters). */
    public final List<float[]> rallies = new ArrayList<float[]>();
    /** Civic halls set to work as a Loudspeaker (building indices); the rest work as a Precinct. */
    public final IntList speakerHalls = new IntList();
    /** Ability levels bought with skill points. */
    public final int[] abilities = new int[Rules.ABILITIES];
    public int edge;

    // ------------------------------------------------------------------ queries

    public int unitOn(int b) {
        for (int k = 0; k < uBld.n; k++) if (uBld.a[k] == b) return k;
        return -1;
    }

    public int hazardAt(int cell) {
        for (int k = 0; k < hKind.n; k++) if (hCell.a[k] == cell) return k;
        return -1;
    }

    public int countUnits(int kind) {
        int n = 0;
        for (int k = 0; k < uKind.n; k++) if (uKind.a[k] == kind) n++;
        return n;
    }

    public int levelOf(int plot) {
        for (int k = 0; k + 1 < levels.n; k += 2) if (levels.a[k] == plot) return levels.a[k + 1];
        return 1;
    }

    public void setLevel(int plot, int level) {
        for (int k = 0; k + 1 < levels.n; k += 2)
            if (levels.a[k] == plot) {
                if (level <= 1) {
                    levels.removeAt(k + 1);
                    levels.removeAt(k);
                } else levels.a[k + 1] = level;
                return;
            }
        if (level > 1) {
            levels.add(plot);
            levels.add(level);
        }
    }

    public boolean isGate(int plot) {
        return gates.indexOf(plot) >= 0;
    }

    public boolean speakerHall(int b) {
        return speakerHalls.indexOf(b) >= 0;
    }

    public int spUsed() {
        int s = 0;
        for (int a = 0; a < Rules.ABILITIES; a++) s += abilities[a] * Rules.AB_SP[a];
        return s;
    }

    public void removeUnit(int k) {
        uBld.removeAt(k);
        uKind.removeAt(k);
        uLevel.removeAt(k);
        uAim.removeAt(k);
        uMode.removeAt(k);
    }

    public void addUnit(int b, int kind, int aim) {
        uBld.add(b);
        uKind.add(kind);
        uLevel.add(1);
        uAim.add(aim);
        uMode.add(0);
    }

    public void removeHazard(int k) {
        hKind.removeAt(k);
        hCell.removeAt(k);
    }

    public boolean empty() {
        return havens.isEmpty() && barriers.isEmpty() && uBld.n == 0 && hKind.n == 0 && lanes.isEmpty() && rallies.isEmpty();
    }

    // ------------------------------------------------------------------ saving

    static final int VERSION = 1;

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(VERSION);
        o.writeInt(havens.size());
        for (int[] h : havens) writeInts(o, h);
        o.writeInt(barriers.size());
        for (int[] b : barriers) writeInts(o, b);
        gates.write(o);
        levels.write(o);
        uBld.write(o);
        uKind.write(o);
        uLevel.write(o);
        uAim.write(o);
        uMode.write(o);
        hKind.write(o);
        hCell.write(o);
        o.writeInt(lanes.size());
        for (float[] l : lanes) for (float v : l) o.writeFloat(v);
        o.writeInt(rallies.size());
        for (float[] r : rallies) for (float v : r) o.writeFloat(v);
        speakerHalls.write(o);
        o.writeInt(Rules.ABILITIES);
        for (int a : abilities) o.writeInt(a);
        o.writeInt(edge);
    }

    public static Plan read(DataInputStream in) throws IOException {
        int v = in.readInt();
        if (v != VERSION) throw new IOException("This plan is from another version of the game.");
        Plan p = new Plan();
        // no count is limited in play (money is): these bounds only catch a damaged file
        int n = count(in, 1 << 20);
        for (int k = 0; k < n; k++) p.havens.add(readInts(in));
        n = count(in, 1 << 20);
        for (int k = 0; k < n; k++) p.barriers.add(readInts(in));
        p.gates.read(in);
        p.levels.read(in);
        p.uBld.read(in);
        p.uKind.read(in);
        p.uLevel.read(in);
        p.uAim.read(in);
        p.uMode.read(in);
        p.hKind.read(in);
        p.hCell.read(in);
        n = count(in, 1 << 20);
        for (int k = 0; k < n; k++) p.lanes.add(new float[]{in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat()});
        n = count(in, 1 << 20);
        for (int k = 0; k < n; k++) p.rallies.add(new float[]{in.readFloat(), in.readFloat(), in.readFloat()});
        p.speakerHalls.read(in);
        n = count(in, 64);
        for (int k = 0; k < n; k++) {
            int a = in.readInt();
            if (k < Rules.ABILITIES) p.abilities[k] = a;
        }
        p.edge = in.readInt();
        int nu = p.uBld.n;
        if (p.uKind.n != nu || p.uLevel.n != nu || p.uAim.n != nu || p.uMode.n != nu || p.hKind.n != p.hCell.n)
            throw new IOException("The plan is damaged.");
        return p;
    }

    private static int count(DataInputStream in, int max) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > max) throw new IOException("The plan is damaged.");
        return n;
    }

    private static void writeInts(DataOutputStream o, int[] a) throws IOException {
        o.writeInt(a.length);
        for (int v : a) o.writeInt(v);
    }

    private static int[] readInts(DataInputStream in) throws IOException {
        int n = count(in, 1 << 20);
        int[] a = new int[n];
        for (int k = 0; k < n; k++) a[k] = in.readInt();
        return a;
    }

    public byte[] toBytes() {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            write(o);
            o.flush();
            return b.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static Plan fromBytes(byte[] b) {
        try {
            return read(new DataInputStream(new ByteArrayInputStream(b)));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public Plan copy() {
        return fromBytes(toBytes());
    }

    // ------------------------------------------------------------------ a growable int list

    public static final class IntList {
        public int[] a = new int[8];
        public int n;

        public void add(int v) {
            if (n == a.length) a = java.util.Arrays.copyOf(a, n * 2);
            a[n++] = v;
        }

        public int get(int k) {
            return a[k];
        }

        public void removeAt(int k) {
            System.arraycopy(a, k + 1, a, k, n - k - 1);
            n--;
        }

        public int indexOf(int v) {
            for (int k = 0; k < n; k++) if (a[k] == v) return k;
            return -1;
        }

        public void clear() {
            n = 0;
        }

        void write(DataOutputStream o) throws IOException {
            o.writeInt(n);
            for (int k = 0; k < n; k++) o.writeInt(a[k]);
        }

        void read(DataInputStream in) throws IOException {
            int m = in.readInt();
            if (m < 0 || m > 1 << 22) throw new IOException("The plan is damaged.");
            a = new int[Math.max(8, m)];
            for (int k = 0; k < m; k++) a[k] = in.readInt();
            n = m;
        }
    }
}
