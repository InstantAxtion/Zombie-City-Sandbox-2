package com.instantaxtion.zcs2.v2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * The player's progress: the best stars and score per mission, and the force upgrades bought with command points.
 * Everything else follows from it by fixed rules:
 * <ul>
 * <li>Missions: the first is open; each next one opens when the one before has a star.</li>
 * <li>Tools: unlocked by total stars (TOOL_STARS). Police, roadblocks and checkpoints from the start.</li>
 * <li>Quick game towns: a made-up town from the start; a bundled real town once a mission played there has a star
 * (imported maps are always open).</li>
 * <li>Command points: one per star. Upgrades cost 1, 2 and 3 points for their three tiers; Reset gives them all back.</li>
 * </ul>
 * On disk: "ZCSP", the format version, the payload's length, the payload, a CRC-32 of it. Written to a temporary file
 * and renamed, keeping the last good file as a backup that is read if the main one is damaged.
 */
public final class Progress {
    public static final String FILE = "progress.zcp", BACKUP = "progress.zcp.bak";
    static final int MAGIC = 0x5A435350; // "ZCSP"
    static final int VERSION = 1;

    /** The stars each Plan kind takes to unlock: police, army, roadblock, safe zone, checkpoint, sniper, fence, supply point. */
    public static final int[] TOOL_STARS = {0, 3, 0, 1, 0, 2, 5, 7};

    // ---- force upgrades
    public static final int U_AMMO = 0, U_REINFORCE = 1, U_BUDGET = 2, U_SCREEN = 3, U_BARRIERS = 4, UPGRADES = 5, TIERS = 3;
    public static final String[] U_NAME = {"Ammunition", "Rapid response", "Emergency funds", "Screening drills", "Heavy barriers"};
    /** The effect of one tier, in percent. */
    public static final int[] U_STEP = {10, 10, 5, 10, 10};
    /** The points each tier costs (tier 1, 2, 3). */
    public static final int[] TIER_COST = {1, 2, 3};

    /** "1 star", "5 stars". */
    public static String stars(int n) {
        return n + (n == 1 ? " star" : " stars");
    }

    /** What an upgrade does at a level (0 to 3), in a few words. */
    public static String effect(int u, int level) {
        int p = U_STEP[u] * level;
        switch (u) {
            case U_AMMO: return "+" + p + "% rounds for every officer, soldier and marksman";
            case U_REINFORCE: return "Reinforcements arrive " + p + "% sooner";
            case U_BUDGET: return "+" + p + "% starting budget";
            case U_SCREEN: return "Checkpoints screen " + p + "% faster";
            default: return "Roadblocks and fences " + p + "% tougher";
        }
    }

    /** Best stars and score by mission id (and "quick" for the quick game's best score). */
    private final Map<String, int[]> records = new LinkedHashMap<String, int[]>();
    public final int[] upgrades = new int[UPGRADES];
    /** Set by load when a file was there but couldn't be read (the backup or a fresh start was used). */
    public boolean damaged;

    // ------------------------------------------------------------------ the records

    public int stars(String id) {
        int[] r = records.get(id);
        return r == null ? 0 : r[0];
    }

    public int best(String id) {
        int[] r = records.get(id);
        return r == null ? 0 : r[1];
    }

    public int totalStars() {
        int n = 0;
        for (Missions.Mission m : Missions.all()) n += stars(m.id);
        return n;
    }

    public int missionsWon() {
        int n = 0;
        for (Missions.Mission m : Missions.all()) if (stars(m.id) > 0) n++;
        return n;
    }

    /** Keeps a result if it's better: true if the score is a new best. */
    public boolean record(String id, int stars, int score) {
        int[] r = records.get(id);
        if (r == null) records.put(id, r = new int[2]);
        boolean best = score > r[1];
        r[0] = Math.max(r[0], Math.max(0, Math.min(3, stars)));
        r[1] = Math.max(r[1], score);
        return best;
    }

    public void clear() {
        records.clear();
        java.util.Arrays.fill(upgrades, 0);
    }

    public Progress copy() {
        Progress p = new Progress();
        for (Map.Entry<String, int[]> e : records.entrySet()) p.records.put(e.getKey(), e.getValue().clone());
        System.arraycopy(upgrades, 0, p.upgrades, 0, UPGRADES);
        return p;
    }

    // ------------------------------------------------------------------ what's unlocked

    public boolean missionUnlocked(int idx) {
        return idx <= 0 || idx < Missions.all().size() && stars(Missions.all().get(idx - 1).id) > 0;
    }

    public boolean toolUnlocked(int kind) {
        return totalStars() >= TOOL_STARS[kind];
    }

    /** The first mission played in this bundled town, or null (a town no mission uses: always open). */
    static Missions.Mission firstMissionIn(String mapName) {
        for (Missions.Mission m : Missions.all()) if (mapName.equals(m.mapName)) return m;
        return null;
    }

    /** A quick game town: open once any mission there has a star. */
    public boolean townUnlocked(String mapName) {
        boolean used = false;
        for (Missions.Mission m : Missions.all()) {
            if (!mapName.equals(m.mapName)) continue;
            used = true;
            if (stars(m.id) > 0) return true;
        }
        return !used;
    }

    /** The next tool to unlock (Plan kind), or -1 if all are. */
    public int nextTool() {
        int total = totalStars(), best = -1;
        for (int k = 0; k < Plan.KINDS; k++)
            if (TOOL_STARS[k] > total && (best < 0 || TOOL_STARS[k] < TOOL_STARS[best])) best = k;
        return best;
    }

    /** What this result opened up, from before to now: tools, the next mission, quick game towns. */
    public List<String> unlockedSince(Progress before) {
        List<String> l = new ArrayList<String>();
        int was = before.totalStars(), now = totalStars();
        for (int s = was + 1; s <= now; s++)
            for (int k : Play.TOOL_ORDER)
                if (TOOL_STARS[k] == s) l.add(Plan.NAME[k] + "s (" + stars(TOOL_STARS[k]) + ")");
        List<Missions.Mission> all = Missions.all();
        for (int k = 1; k < all.size(); k++)
            if (missionUnlocked(k) && !before.missionUnlocked(k)) l.add("Mission " + (k + 1) + ": " + all.get(k).title);
        for (String town : new String[]{"Mystic", "Kinsale", "Lindau"})
            if (firstMissionIn(town) != null && townUnlocked(town) && !before.townUnlocked(town)) l.add(town + " for quick games");
        return l;
    }

    // ------------------------------------------------------------------ command points and upgrades

    public int pointsEarned() {
        return totalStars();
    }

    public int pointsSpent() {
        int n = 0;
        for (int u = 0; u < UPGRADES; u++) for (int t = 0; t < upgrades[u]; t++) n += TIER_COST[t];
        return n;
    }

    public int pointsFree() {
        return pointsEarned() - pointsSpent();
    }

    /** What the next tier of u costs, or 0 if it's at the top. */
    public int nextCost(int u) {
        return upgrades[u] >= TIERS ? 0 : TIER_COST[upgrades[u]];
    }

    /** Buys the next tier of u: false if it's at the top or there aren't the points. */
    public boolean buy(int u) {
        int c = nextCost(u);
        if (c == 0 || c > pointsFree()) return false;
        upgrades[u]++;
        return true;
    }

    public void resetUpgrades() {
        java.util.Arrays.fill(upgrades, 0);
    }

    /**
     * Gets a fresh scenario ready to play with this progress: only unlocked tools (a quick game: every unlocked tool),
     * and the upgrades, fixed in the scenario for the whole game (saved with it, so a save or replay plays the same).
     */
    public void applyTo(Scenario sc) {
        boolean quick = sc.id.equals("quick");
        for (int k = 0; k < Plan.KINDS; k++) sc.allowed[k] = (quick || sc.allowed[k]) && toolUnlocked(k);
        // a reduced progress (more spent than earned, after a reset of stars elsewhere) counts as none
        boolean ok = pointsFree() >= 0;
        for (int u = 0; u < UPGRADES; u++) sc.upgrades[u] = ok ? Math.max(0, Math.min(TIERS, upgrades[u])) : 0;
        sc.budget = sc.budget * (100 + U_STEP[U_BUDGET] * sc.upgrades[U_BUDGET]) / 100;
    }

    // ------------------------------------------------------------------ on disk

    public byte[] toBytes() throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(512);
        DataOutputStream o = new DataOutputStream(body);
        o.writeInt(records.size());
        for (Map.Entry<String, int[]> e : records.entrySet()) {
            o.writeUTF(e.getKey());
            o.writeByte(e.getValue()[0]);
            o.writeInt(e.getValue()[1]);
        }
        o.writeInt(UPGRADES);
        for (int u = 0; u < UPGRADES; u++) o.writeByte(upgrades[u]);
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
        if (v < 1 || v > VERSION) throw new IOException("This progress is from a newer version of the game.");
        int len = h.readInt();
        if (len < 0 || len != data.length - 20) throw new IOException("The progress file is damaged.");
        CRC32 crc = new CRC32();
        crc.update(data, 12, len);
        long want = new DataInputStream(new ByteArrayInputStream(data, 12 + len, 8)).readLong();
        if (crc.getValue() != want) throw new IOException("The progress file is damaged.");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 12, len));
        Progress p = new Progress();
        int n = in.readInt();
        if (n < 0 || n > 1000) throw new IOException("The progress file is damaged.");
        for (int k = 0; k < n; k++) {
            String id = in.readUTF();
            int st = in.readByte(), best = in.readInt();
            if (st < 0 || st > 3 || best < 0) throw new IOException("The progress file is damaged.");
            p.records.put(id, new int[]{st, best});
        }
        int nu = in.readInt();
        if (nu < 0 || nu > 64) throw new IOException("The progress file is damaged.");
        for (int u = 0; u < nu; u++) {
            int lv = in.readByte();
            if (lv < 0 || lv > TIERS) throw new IOException("The progress file is damaged.");
            if (u < UPGRADES) p.upgrades[u] = lv;
        }
        return p;
    }

    /** The saved progress: the file, else its backup, else none (a first start, or an install from before 2.2). */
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

    /** Writes the progress: to a temporary file, the last good one kept as the backup, then renamed into place. */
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

    /** Forgets everything, on disk too. */
    public static void erase(Platform pf) {
        pf.delete(FILE);
        pf.delete(BACKUP);
        pf.delete(FILE + ".tmp");
    }
}
