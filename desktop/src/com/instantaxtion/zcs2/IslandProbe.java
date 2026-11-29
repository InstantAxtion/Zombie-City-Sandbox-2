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
}
