package com.instantaxtion.zcs2;

/**
 * Do the dead cross open water? Labels the land on the sector grid by what the dead can walk (dry land and bridges,
 * Sectors.connect), plays an outbreak on an island country fast, and reports every piece of land that had none of the
 * dead and gets some without a boat landing there.
 *   java ... IslandProbe [preset] [size] [days] [seed]...
 */
public final class IslandProbe {
    public static void main(String[] a) throws Exception {
        Content c = Content.load(new java.io.FileInputStream("assets/content.ini"));
        int preset = a.length > 0 ? Integer.parseInt(a[0]) : 4, size = a.length > 1 ? Integer.parseInt(a[1]) : 20480;
        float days = a.length > 2 ? Float.parseFloat(a[2]) : 20;
        String sc = System.getenv("SCENARIO") != null ? System.getenv("SCENARIO") : "retake";
        if (System.getenv("RIVER") != null) {
            for (int i = 3; i < a.length; i++) {
                World w = Setup.newGame(c, size, preset, Long.parseLong(a[i]), c.scenario("sandbox"), 2, Roles.GOD, 60000);
                float[] r = hordeAcross(w, System.getenv("RIVER").equals("1"), days * 24);
                System.out.println(Data.presetName(preset) + " seed " + a[i] + ": " + (r == null ? "no place" : "hours " + r[0] + " strayed " + r[1]));
                w.shutdown();
            }
            return;
        }
        for (int i = 3; i < Math.max(4, a.length); i++) {
            long seed = a.length > i ? Long.parseLong(a[i]) : 1;
            long t0 = System.currentTimeMillis();
            World w = Setup.newGame(c, size, preset, seed, c.scenario(sc), 2, Roles.GOD, 60000);
            System.out.println(Data.presetName(preset) + " seed " + seed + ": " + run(w, days) + " " + (System.currentTimeMillis() - t0) + " ms");
            w.shutdown();
        }
    }

    /** Pieces of land the dead walk between (-1 for open water): Sectors.land. */
    public static int[] pieces(World w) {
        return w.sec.land;
    }

    private static boolean deadHere(World w, int i) {
        return w.e.kind[i] == Ents.ZOMBIE && w.e.hp[i] > 0 && w.e.loc[i] == Ents.FREE;
    }

    /**
     * Plays 'days' fast and returns "OK" if no piece of land got the dead or the bitten except by boat (or by the
     * dead washed ashore from a boat), else what went wrong; then the counts.
     */
    public static String run(World w, float days) {
        int[] comp = pieces(w);
        int k = 1;
        for (int v : comp) k = Math.max(k, v + 1);
        boolean[] had = new boolean[k];
        for (int s = 0; s < w.sec.n; s++) if (comp[s] >= 0 && (w.sec.zIn[s] > 0 || w.sec.inf[s] > 0)) had[comp[s]] = true;
        for (Strategic.Horde h : w.strat.hordes) {
            int c = comp[w.r.sectorOfPx(h.x, h.y)];
            if (h.alive && c >= 0) had[c] = true;
        }
        for (int i = 0; i < w.e.top; i++)
            if (deadHere(w, i)) {
                int c = comp[w.r.sectorOfPx(w.e.x[i], w.e.y[i])];
                if (c >= 0) had[c] = true;
            }
        int hadN = 0;
        for (boolean b : had) if (b) hadN++;
        w.strategic = true;
        StringBuilder bad = new StringBuilder();
        boolean[] told = new boolean[k];
        boolean toldSea = false;
        long steps = (long) (days * 86400 / World.STRATEGIC_DT);
        for (long st = 0; st < steps; st++) {
            w.step();
            if (st % 30 != 0 && st != steps - 1) continue;
            boolean[] boat = new boolean[k];
            if (w.ferries != null) for (int s = w.ferries.landed.nextSetBit(0); s >= 0; s = w.ferries.landed.nextSetBit(s + 1)) if (comp[s] >= 0) boat[comp[s]] = true;
            for (int s = 0; s < w.sec.n; s++) {
                int c = comp[s];
                if (c < 0) {
                    if (w.sec.zIn[s] > 0 && !toldSea) {
                        bad.append(String.format("day %.1f: %d dead in open water at sector %d; ", w.time / 86400, w.sec.zIn[s], s));
                        toldSea = true;
                    }
                    continue;
                }
                if (had[c] || boat[c] || told[c]) continue;
                if (w.sec.zIn[s] > 0 || w.sec.inf[s] > 0) {
                    told[c] = true;
                    bad.append(String.format("day %.1f: %d dead, %.0f bitten on land piece %d at sector %d (%d,%d); ", w.time / 86400, w.sec.zIn[s], w.sec.inf[s], c, s,
                            s % w.sec.sw, s / w.sec.sw));
                }
            }
            for (Strategic.Horde h : w.strat.hordes) {
                if (!h.alive) continue;
                int c = comp[w.r.sectorOfPx(h.x, h.y)];
                if (c < 0) {
                    if (!toldSea) bad.append(String.format("day %.1f: a horde of %d at sea; ", w.time / 86400, h.count));
                    toldSea = true;
                } else if (!had[c] && !boat[c] && !told[c]) {
                    told[c] = true;
                    bad.append(String.format("day %.1f: a horde of %d on land piece %d; ", w.time / 86400, h.count, c));
                }
            }
        }
        int dead = w.sec.totalZIn(), seeded = w.ferries == null ? 0 : w.ferries.seeded;
        return (bad.length() == 0 ? "OK" : bad.toString()) + String.format(" (%d pieces, %d with the dead at the start; %d dead at the end; boats landed %d bitten)", k, hadN, dead,
                seeded);
    }

    static boolean nearTown(World w, int s, int st, int r) {
        for (int dy = -r; dy <= r; dy++)
            for (int dx = -r; dx <= r; dx++) {
                int x = s % w.sec.sw + dx, y = s / w.sec.sw + dy;
                if (x >= 0 && y >= 0 && x < w.sec.sw && y < w.sec.sh && w.sec.settlement[y * w.sec.sw + x] == st) return true;
            }
        return false;
    }

    /** Whether the straight line between two sectors' middles crosses water (coarse cells). */
    static boolean wetBetween(World w, int a, int b) {
        Nation n = w.r.nation;
        float ax = w.sec.cx(a) / 16, ay = w.sec.cy(a) / 16, bx = w.sec.cx(b) / 16, by = w.sec.cy(b) / 16;
        int steps = (int) (Math.hypot(bx - ax, by - ay) / 8) + 1;
        for (int i = 0; i <= steps; i++) if (Nation.wet(n.coverAt((int) (ax + (bx - ax) * i / steps), (int) (ay + (by - ay) * i / steps)))) return true;
        return false;
    }

    /**
     * A horde of 2,000 put down in the fields across water from a town and sent at it, played fast: {hours it took to
     * get there (-1: not within 'hours'), 1 if it ever stood on another piece of land}, or null if no such place.
     * sameLand: the water is a river with a bridge somewhere; else open sea.
     */
    public static float[] hordeAcross(World w, boolean sameLand, float hours) {
        Sectors sec = w.sec;
        Region.Settlement town = null;
        int start = -1;
        for (Region.Settlement st : w.r.settlements) {
            if (st.kind != Region.S_TOWN && st.kind != Region.S_CITY) continue;
            int ts = w.r.sectorOfPx(st.cx * 16f, st.cy * 16f);
            for (int r = 8; r <= 30 && start < 0; r += 2)
                for (int k = 0; k < 24 && start < 0; k++) {
                    double a = k * Math.PI / 12;
                    int x = ts % sec.sw + (int) (Math.cos(a) * r), y = ts / sec.sw + (int) (Math.sin(a) * r);
                    if (x < 0 || y < 0 || x >= sec.sw || y >= sec.sh) continue;
                    int s = y * sec.sw + x;
                    if (sec.connect[s] == 0 || sec.settlement[s] >= 0 || sec.land[s] < 0 || sec.sameLand(s, ts) != sameLand || !wetBetween(w, s, ts) || nearTown(w, s, st.id, 5)) continue;
                    start = s;
                }
            if (start >= 0) {
                town = st;
                break;
            }
        }
        if (town == null) return null;
        int ts = w.r.sectorOfPx(town.cx * 16f, town.cy * 16f);
        Strategic.Horde h = w.strat.addHorde(sec.cx(start), sec.cy(start), 2000);
        h.target = ts;
        h.tx = sec.cx(ts);
        h.ty = sec.cy(ts);
        h.keepT = 1e9f;
        w.strategic = true;
        int land = sec.land[start];
        float strayed = 0;
        double t0 = w.time;
        if (System.getenv("DBG") != null) System.out.println("start " + start + " pop " + sec.popIn[start] + " hot " + sec.hot[start] + " cam " + sec.cam[start] + " zIn " + sec.zIn[start] + " civ " + w.sp.secCiv[start]);
        while (w.time - t0 < hours * 3600) {
            w.step();
            if (System.getenv("DBG") != null && w.time - t0 < 0) System.out.println("alive " + h.alive + " count " + h.count + " at " + w.r.sectorOfPx(h.x, h.y) + " target " + h.target + " hordes " + w.strat.hordes.size());
            if (!h.alive && System.getenv("DBG") != null) { int a2 = w.r.sectorOfPx(h.x, h.y); System.out.println("died at " + a2 + " st " + sec.settlement[a2] + " pop " + sec.popIn[a2] + " count " + h.count + " h " + (w.time - t0) / 3600 + " dist " + Math.hypot(h.x - sec.cx(ts), h.y - sec.cy(ts)) / sec.cs); }
            if (!h.alive) return new float[]{sec.settlement[w.r.sectorOfPx(h.x, h.y)] == town.id ? (float) ((w.time - t0) / 3600) : -2, strayed}; // (-2: broke up on the way)
            int at = w.r.sectorOfPx(h.x, h.y);
            if (sec.land[at] >= 0 && sec.land[at] != land) strayed = 1;
            if (Math.hypot(h.x - sec.cx(ts), h.y - sec.cy(ts)) < 2.5f * w.sec.cs) return new float[]{(float) ((w.time - t0) / 3600), strayed};
            if (h.target < 0) { // (keeps being told to go there)
                h.target = ts;
                h.tx = sec.cx(ts);
                h.ty = sec.cy(ts);
            }
        }
        return new float[]{-1, strayed};
    }
}
