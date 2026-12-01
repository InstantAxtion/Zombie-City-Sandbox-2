package com.instantaxtion.zcs2.v2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * A game on disk: "ZCS2", the format version, then (deflated) the scenario, the plan, and in the live phase the
 * whole simulation; a CRC-32 of the deflated bytes at the end. The town isn't saved: it's made again from the map
 * (found by its id) or the generated town's seed.
 *
 * <p>Every file the game writes (the game, downloaded places and their list) goes through {@link #write}: to a
 * temporary file, synced to the disk, then the file before it renamed to ".bak" and the new one renamed into place
 * (nothing deleted first), so a power cut at any moment leaves a good copy; {@link #readGood} falls back to the .bak
 * when the file is missing or doesn't pass its check.
 */
public final class SaveIO {
    static final int MAGIC = 0x5A435332; // "ZCS2"
    static final int VERSION = 4;
    /** The oldest format still read (3.0: games from 2.x were a different game). */
    static final int OLDEST = 4;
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
        Scenario sc = Scenario.read(in);
        Plan plan = Plan.read(in);
        l.plan = plan;
        l.scenario = sc;
        if (in.readBoolean()) l.sim = Sim.read(l.town, sc, plan, in);
        return l;
    }

    /** Only the scenario and plan (for the menu's "Continue" line), without making the town. */
    public static Loaded header(byte[] data) throws IOException {
        DataInputStream in = body(data);
        Loaded l = new Loaded();
        l.scenario = Scenario.read(in);
        l.plan = Plan.read(in);
        return l;
    }

    private static DataInputStream body(byte[] data) throws IOException {
        DataInputStream h = new DataInputStream(new ByteArrayInputStream(data));
        if (data.length < 20 || h.readInt() != MAGIC) throw new IOException("Not a saved game.");
        int v = h.readInt();
        if (v < OLDEST || v > VERSION) throw new IOException(v < OLDEST ? "This save is from version 2 of the game, which played differently: it can't be continued." : "This save is from a newer version of the game.");
        int len = h.readInt();
        if (len < 0 || len > data.length - 20) throw new IOException("The save is damaged.");
        CRC32 crc = new CRC32();
        crc.update(data, 12, len);
        long want = new DataInputStream(new ByteArrayInputStream(data, 12 + len, 8)).readLong();
        if (crc.getValue() != want) throw new IOException("The save is damaged.");
        return new DataInputStream(new java.io.BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(data, 12, len)), 1 << 15));
    }

    public static final String BAK = ".bak";

    /** Throws if a file's bytes aren't what they should be. */
    public interface Check {
        void check(byte[] data) throws IOException;
    }

    /** A saved game must at least read up to its plan. */
    public static final Check GAME = new Check() {
        public void check(byte[] data) throws IOException {
            header(data);
        }
    };

    /** Writes a file safely; the game, the places list and the places keep a .bak of the file before. */
    public static void write(Platform pf, String name, byte[] data) throws IOException {
        boolean bak = name.equals(SLOT) || name.equals(Places.INDEX) || name.startsWith(Places.DIR);
        write(pf, name, data, name.equals(SLOT) ? GAME : null, bak);
    }

    public static void write(Platform pf, String name, byte[] data, Check check) throws IOException {
        write(pf, name, data, check, true);
    }

    /**
     * Writes a file safely: the new bytes to name.tmp, synced; the old file (if it passes check, when there is one)
     * becomes name.bak; then name.tmp becomes name.
     */
    private static void write(Platform pf, String name, byte[] data, Check check, boolean keepBak) throws IOException {
        String tmp = name + ".tmp";
        OutputStream o = pf.openWrite(tmp);
        try {
            o.write(data);
            o.flush();
            if (o instanceof FileOutputStream) ((FileOutputStream) o).getFD().sync(); // on the disk before the rename
        } finally {
            o.close();
        }
        if (keepBak && pf.exists(name)) {
            boolean good = true;
            if (check != null) {
                try {
                    check.check(read(pf, name));
                } catch (Exception e) {
                    good = false; // a damaged file never replaces a good backup
                }
            }
            if (good) pf.rename(name, name + BAK);
        }
        if (!pf.rename(tmp, name)) throw new IOException("Couldn't save the game.");
    }

    public static byte[] read(Platform pf, String name) throws IOException {
        return ZcmMap.readAll(pf.openRead(name));
    }

    /** The file, or its .bak if the file is missing or fails the check (check may be null: any bytes do). */
    public static byte[] readGood(Platform pf, String name, Check check) throws IOException {
        IOException first = null;
        for (String n : new String[]{name, name + BAK}) {
            if (!pf.exists(n)) continue;
            try {
                byte[] d = read(pf, n);
                if (check != null) check.check(d);
                return d;
            } catch (IOException e) {
                if (first == null) first = e;
            } catch (RuntimeException e) {
                if (first == null) first = new IOException("The file is damaged.");
            }
        }
        if (first != null) throw first;
        throw new java.io.FileNotFoundException(name);
    }

    /** Is there the file or its backup? */
    public static boolean exists(Platform pf, String name) {
        return pf.exists(name) || pf.exists(name + BAK);
    }

    /** Deletes a file, its backup and any half-written copy. */
    public static void erase(Platform pf, String name) {
        pf.delete(name);
        pf.delete(name + BAK);
        pf.delete(name + ".tmp");
    }
}
