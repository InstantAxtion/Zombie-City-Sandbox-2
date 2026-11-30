package com.instantaxtion.zcs2.v2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * A game on disk: "ZCS2", the format version, then (deflated) the scenario, the plan, and in the live phase the
 * whole simulation; a CRC-32 of the deflated bytes at the end. The town isn't saved: it's made again from the map
 * (found by its id) or the generated town's seed. Written to a temporary file and renamed, so a failed save keeps
 * the last one.
 */
public final class SaveIO {
    static final int MAGIC = 0x5A435332; // "ZCS2"
    static final int VERSION = 3;
    /** The oldest format still read (2.1: before force upgrades). */
    static final int OLDEST = 2;
    public static final String SLOT = "game.zcs";

    private SaveIO() {
    }

    /** A loaded game: its scenario, its plan, and (if the outbreak had started) its simulation. */
    public static final class Loaded {
        public Scenario scenario;
        public Plan plan;
        public Town town;
        public Sim sim;
    }

    public static byte[] toBytes(Scenario sc, Plan plan, Sim sim) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(1 << 16);
        Deflater def = new Deflater(1);
        DeflaterOutputStream dz = new DeflaterOutputStream(body, def, 1 << 15);
        DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(dz, 1 << 15));
        sc.write(o);
        plan.write(o);
        o.writeBoolean(sim != null);
        if (sim != null) sim.write(o);
        o.flush();
        dz.finish();
        def.end();
        byte[] b = body.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(b);
        ByteArrayOutputStream all = new ByteArrayOutputStream(b.length + 20);
        DataOutputStream h = new DataOutputStream(all);
        h.writeInt(MAGIC);
        h.writeInt(VERSION);
        h.writeInt(b.length);
        h.write(b);
        h.writeLong(crc.getValue());
        h.flush();
        return all.toByteArray();
    }

    /** Reads a game back, making its town again (which reads the map: the slow part). */
    public static Loaded fromBytes(byte[] data) throws IOException {
        Loaded l = header(data);
        l.town = l.scenario.buildTown();
        DataInputStream in = body(data);
        Scenario.read(in, version(data));
        Plan.read(in);
        if (in.readBoolean()) l.sim = Sim.read(l.town, l.scenario, in);
        return l;
    }

    /** Only the scenario and plan (for the menu's "Continue" line), without making the town. */
    public static Loaded header(byte[] data) throws IOException {
        DataInputStream in = body(data);
        Loaded l = new Loaded();
        l.scenario = Scenario.read(in, version(data));
        l.plan = Plan.read(in);
        return l;
    }

    private static int version(byte[] data) throws IOException {
        DataInputStream h = new DataInputStream(new ByteArrayInputStream(data, 4, 4));
        return h.readInt();
    }

    private static DataInputStream body(byte[] data) throws IOException {
        DataInputStream h = new DataInputStream(new ByteArrayInputStream(data));
        if (data.length < 20 || h.readInt() != MAGIC) throw new IOException("Not a saved game.");
        int v = h.readInt();
        if (v < OLDEST || v > VERSION) throw new IOException("This save is from another version of the game.");
        int len = h.readInt();
        if (len < 0 || len > data.length - 20) throw new IOException("The save is damaged.");
        CRC32 crc = new CRC32();
        crc.update(data, 12, len);
        long want = new DataInputStream(new ByteArrayInputStream(data, 12 + len, 8)).readLong();
        if (crc.getValue() != want) throw new IOException("The save is damaged.");
        return new DataInputStream(new java.io.BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(data, 12, len)), 1 << 15));
    }

    public static void write(Platform pf, String name, byte[] data) throws IOException {
        String tmp = name + ".tmp";
        OutputStream o = pf.openWrite(tmp);
        try {
            o.write(data);
        } finally {
            o.close();
        }
        if (!pf.rename(tmp, name)) throw new IOException("Couldn't save the game.");
    }

    public static byte[] read(Platform pf, String name) throws IOException {
        return ZcmMap.readAll(pf.openRead(name));
    }
}
