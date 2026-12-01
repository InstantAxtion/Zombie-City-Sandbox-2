package com.instantaxtion.zcs2.v2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.zip.CRC32;

/**
 * What the player has done: each stage's best badge and share saved, whether it was cleared, losses in a row (for
 * Adaptive difficulty), free play bests; and what follows from it by fixed rules: stages open in order, campaigns
 * open as others are cleared, units and abilities unlock by stages cleared, edges by campaigns cleared, Hard and
 * Brutal once any campaign is cleared.
 *
 * <p>On disk: "ZCSP", version 2, the payload's length, the payload, a CRC-32. Written to a temporary file (synced)
 * and renamed, keeping the last good file as a backup that is read if the main one is damaged. 2.x progress
 * (version 1) measured a different game and isn't carried over.
 */
public final class Progress {
    public static final String FILE = "progress.zcp", BACKUP = "progress.zcp.bak";
    static final int MAGIC = 0x5A435350, VERSION = 2;

    /** A result kept per stage (or free play town). */
    public static final class Record {
        public int badge, bestPermille, losses, attempts;
        public boolean cleared;
    }

    final TreeMap<String, Record> records = new TreeMap<String, Record>();
    public boolean damaged;

    // ------------------------------------------------------------------ the unlock track

    /** Stages cleared it takes to unlock each unit, hazard and ability. */
    public static final int[] UNIT_AT = {0, 0, 0, 1, 9, 5};
    public static final int[] HAZARD_AT = {0, 0, 2, 3};
    public static final int[] ABILITY_AT = {0, 1, 3, 0, 2, 7, 12, 5, 7, 9};
    /** Campaigns cleared it takes to unlock each edge (none is always there). */
    public static final int[] EDGE_AT = {0, 1, 2, 3, 4};

    /**
     * The record a scenario's results go under: its stage id, or for free play the town and stage (the assist is read
     * from the same record it is written to: 3.0.x read free play's from "free", which nothing was written to).
     */
    public static String key(Scenario sc) {
        return sc.free() ? "free:" + Long.toHexString(sc.mapId == 0 ? sc.genSeed : sc.mapId) + ":" + sc.stage : sc.id;
    }

    public Record get(String key) {
        Record r = records.get(key);
        return r == null ? new Record() : r;
    }

    public int badge(String key) {
        return get(key).badge;
    }

    public boolean cleared(String key) {
        return get(key).cleared;
    }

    public int stagesCleared() {
        int n = 0;
        for (java.util.Map.Entry<String, Record> e : records.entrySet())
            if (e.getKey().startsWith("c") && e.getValue().cleared) n++;
        return n;
    }

    public boolean campaignCleared(int c) {
        for (int s = 1; s <= Rules.STAGES; s++) if (!cleared(Campaign.key(c, s))) return false;
        return true;
    }

    public int campaignsCleared() {
        int n = 0;
        for (int c = 0; c < Campaign.all().size(); c++) if (campaignCleared(c)) n++;
        return n;
    }

    /** Campaigns 1 and 2 are open from the start; each later one once as many others are cleared. */
    public boolean campaignOpen(int c) {
        return c < 2 || campaignsCleared() >= c - 1;
    }

    public static String campaignRequirement(int c) {
        int need = c - 1;
        return "Clear " + need + " campaign" + (need == 1 ? "" : "s") + " to open";
    }

    /** A stage is open when its campaign is and the stage before it is cleared. */
    public boolean stageOpen(int c, int s) {
        return campaignOpen(c) && (s == 1 || cleared(Campaign.key(c, s - 1)));
    }

    public int stagesInCampaign(int c) {
        int n = 0;
        for (int s = 1; s <= Rules.STAGES; s++) if (cleared(Campaign.key(c, s))) n++;
        return n;
    }

    public boolean hardOpen() {
        return campaignsCleared() >= 1;
    }

    public boolean unitOpen(int k) {
        return stagesCleared() >= UNIT_AT[k];
    }

    public boolean hazardOpen(int k) {
        return stagesCleared() >= HAZARD_AT[k];
    }

    public boolean abilityOpen(int k) {
        return stagesCleared() >= ABILITY_AT[k];
    }

    public boolean edgeOpen(int k) {
        return campaignsCleared() >= EDGE_AT[k];
    }

    /** Writes what's unlocked into a scenario (for a game about to be planned). */
    public void applyTo(Scenario sc) {
        for (int k = 0; k < Rules.UNIT_KINDS; k++) sc.units[k] = unitOpen(k);
        for (int k = 0; k < Rules.HAZARD_KINDS; k++) sc.hazards[k] = hazardOpen(k);
        for (int k = 0; k < Rules.ABILITIES; k++) sc.abilities[k] = abilityOpen(k);
        for (int k = 0; k < Rules.EDGES; k++) sc.edges[k] = edgeOpen(k);
        if (!hardOpen()) sc.difficulty = Rules.NORMAL;
        sc.assist = sc.adaptive ? Math.min(Rules.ASSIST_MAX, get(key(sc)).losses) : 0;
    }

    /** The names of everything unlocked by this many stages and campaigns cleared but not by fewer. */
    public static List<String> unlocksAt(int stages, int campaigns, int stagesBefore, int campaignsBefore) {
        List<String> out = new ArrayList<String>();
        for (int k = 0; k < Rules.UNIT_KINDS; k++)
            if (UNIT_AT[k] <= stages && UNIT_AT[k] > stagesBefore) out.add(Rules.UNIT_NAME[k]);
        for (int k = 0; k < Rules.HAZARD_KINDS; k++)
            if (HAZARD_AT[k] <= stages && HAZARD_AT[k] > stagesBefore) out.add(Rules.HAZARD_NAME[k]);
        for (int k = 0; k < Rules.ABILITIES; k++)
            if (ABILITY_AT[k] <= stages && ABILITY_AT[k] > stagesBefore) out.add(Rules.AB_NAME[k]);
        for (int k = 1; k < Rules.EDGES; k++)
            if (EDGE_AT[k] <= campaigns && EDGE_AT[k] > campaignsBefore) out.add("Edge: " + Rules.EDGE_NAME[k]);
        if (campaigns >= 1 && campaignsBefore < 1) out.add("Hard and Brutal difficulty");
        return out;
    }

    /** The next thing to unlock and how many more stages it takes (or null). */
    public String nextUnlock() {
        int have = stagesCleared(), best = Integer.MAX_VALUE;
        String what = null;
        for (int k = 0; k < Rules.UNIT_KINDS; k++) if (UNIT_AT[k] > have && UNIT_AT[k] < best) { best = UNIT_AT[k]; what = Rules.UNIT_NAME[k]; }
        for (int k = 0; k < Rules.HAZARD_KINDS; k++) if (HAZARD_AT[k] > have && HAZARD_AT[k] < best) { best = HAZARD_AT[k]; what = Rules.HAZARD_NAME[k]; }
        for (int k = 0; k < Rules.ABILITIES; k++) if (ABILITY_AT[k] > have && ABILITY_AT[k] < best) { best = ABILITY_AT[k]; what = Rules.AB_NAME[k]; }
        if (what == null) return null;
        int more = best - have;
        return what + " in " + more + " more stage" + (more == 1 ? "" : "s");
    }

    // ------------------------------------------------------------------ recording a result

    /**
     * Records a battle's result. Unranked games (rule changes) change nothing. Returns what this result unlocked
     * (names), for the result screen.
     */
    public List<String> record(Scenario sc, boolean won, float saved) {
        List<String> none = new ArrayList<String>();
        if (!sc.ranked()) return none;
        int stagesBefore = stagesCleared(), campBefore = campaignsCleared();
        String key = key(sc);
        Record r = records.get(key);
        if (r == null) {
            r = new Record();
            records.put(key, r);
        }
        r.attempts++;
        if (won) {
            r.cleared = true;
            r.losses = Math.max(0, r.losses - 1);
            r.badge = Math.max(r.badge, Rules.badge(saved));
            r.bestPermille = Math.max(r.bestPermille, Math.round(saved * 1000));
        } else r.losses = Math.min(Rules.ASSIST_MAX, r.losses + 1); // no more than the assist counts, so a win always lowers it
        return unlocksAt(stagesCleared(), campaignsCleared(), stagesBefore, campBefore);
    }

    public void clear() {
        records.clear();
    }

    public Progress copy() {
        try {
            return fromBytes(toBytes());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    // ------------------------------------------------------------------ the file

    public byte[] toBytes() throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(body);
        o.writeInt(records.size());
        for (java.util.Map.Entry<String, Record> e : records.entrySet()) {
            Record r = e.getValue();
            o.writeUTF(e.getKey());
            o.writeByte(r.badge);
            o.writeShort(r.bestPermille);
            o.writeByte(r.losses);
            o.writeInt(r.attempts);
            o.writeBoolean(r.cleared);
        }
        o.flush();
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

    public static Progress fromBytes(byte[] data) throws IOException {
        DataInputStream h = new DataInputStream(new ByteArrayInputStream(data));
        if (data.length < 20 || h.readInt() != MAGIC) throw new IOException("Not a progress file.");
        int v = h.readInt();
        if (v != VERSION) throw new IOException("This progress file is from another version of the game.");
        int len = h.readInt();
        if (len < 0 || len != data.length - 20) throw new IOException("The progress file is damaged.");
        CRC32 crc = new CRC32();
        crc.update(data, 12, len);
        long want = new DataInputStream(new ByteArrayInputStream(data, 12 + len, 8)).readLong();
        if (crc.getValue() != want) throw new IOException("The progress file is damaged.");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 12, len));
        Progress p = new Progress();
        int n = in.readInt();
        if (n < 0 || n > 100000) throw new IOException("The progress file is damaged.");
        for (int k = 0; k < n; k++) {
            String key = in.readUTF();
            Record r = new Record();
            r.badge = in.readByte();
            r.bestPermille = in.readShort();
            r.losses = Math.min(Rules.ASSIST_MAX, in.readByte()); // 3.0.x counted up to 9
            r.attempts = in.readInt();
            r.cleared = in.readBoolean();
            if (r.badge < 0 || r.badge >= Rules.BADGE.length || r.bestPermille < 0 || r.bestPermille > 1000 || r.losses < 0)
                throw new IOException("The progress file is damaged.");
            p.records.put(key, r);
        }
        return p;
    }

    public static Progress load(Platform pf) {
        boolean seen = false;
        for (String name : new String[]{FILE, BACKUP}) {
            if (!pf.exists(name)) continue;
            seen = true;
            try {
                Progress p = fromBytes(SaveIO.read(pf, name));
                p.damaged = name.equals(BACKUP);
                return p;
            } catch (Exception e) {
                // try the next
            }
        }
        Progress p = new Progress();
        p.damaged = seen;
        return p;
    }

    public void save(Platform pf) throws IOException {
        byte[] b = toBytes();
        String tmp = FILE + ".tmp";
        java.io.OutputStream o = pf.openWrite(tmp);
        try {
            o.write(b);
            o.flush();
            if (o instanceof java.io.FileOutputStream) ((java.io.FileOutputStream) o).getFD().sync(); // on the disk before the rename
        } finally {
            o.close();
        }
        if (pf.exists(FILE)) {
            // keep the last one only if it reads back: a damaged file never replaces a good backup
            try {
                fromBytes(SaveIO.read(pf, FILE));
                pf.rename(FILE, BACKUP);
            } catch (Exception ignored) {
                pf.delete(FILE);
            }
        }
        if (!pf.rename(tmp, FILE)) throw new IOException("Couldn't save your progress.");
    }

    public static void erase(Platform pf) {
        pf.delete(FILE);
        pf.delete(BACKUP);
        pf.delete(FILE + ".tmp");
    }
}
