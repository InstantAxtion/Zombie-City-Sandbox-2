package com.instantaxtion.zcs2;

import java.io.FileInputStream;

/**
 * How battles go: an outbreak of n of the dead in the capital, played in fast-forward for some game hours, with
 * every battle (Battles) listed at the end: how long, how big, how it ended, and how long each strategic step took.
 *   java ... BattleProbe [map] [zombies] [hours] [seed...]     BATTLE_OFF=1 measures the game without the battle arc
 */
public final class BattleProbe {
    public static void main(String[] a) throws Exception {
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        int map = a.length > 0 ? Integer.parseInt(a[0]) : 2304;
        int n = a.length > 1 ? Integer.parseInt(a[1]) : 20000;
        float hours = a.length > 2 ? Float.parseFloat(a[2]) : 48;
        if (System.getenv("BATTLE_OFF") != null) c.setRule("battleArc", 0);
        for (int k = 3; k < Math.max(4, a.length); k++) {
            long seed = a.length > k ? Long.parseLong(a[k]) : 7;
            System.out.println(summary(run(c, map, seed, n, hours), seed));
        }
    }

    public static final class Result {
        public int battles, longBattles, peakZ, peakArmed, held, lost, waves, fallbacks, counters, crises;
        public int endZ, armedLost;
        public float clearedH = -1;
        public float longest, median, meanLen, worstStepMs, meanStepMs, hours;
    }

    public static Result run(Content c, int map, long seed, int n, float hours) {
        World w = Balance.setup(c, map, seed, n);
        w.setStrategic(true);
        int steps = (int) (hours * 60 / World.STRATEGIC_DT);
        Result r = new Result();
        long total = 0;
        java.util.List<Battles.Battle> all = new java.util.ArrayList<Battles.Battle>();
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        java.util.Set<Integer> crisis = new java.util.HashSet<Integer>();
        for (int k = 0; k < steps; k++) {
            long t0 = System.nanoTime();
            w.step();
            long dt = System.nanoTime() - t0;
            if (System.getenv("PROBE_TRACE") != null && k % 36 == 0) System.out.println("  t=" + (k / 6) + "h dead=" + (w.totalZombies() + w.strat.hordeTotal()) + " hordes=" + w.strat.hordes.size() + " kills civ/cop/army=" + w.stats.killsBySide[0] + "/" + w.stats.killsBySide[1] + "/" + w.stats.killsBySide[2] + " strike=" + w.stats.strikeKills + " armed=" + (w.forces.total(Ents.COP) + w.forces.total(Ents.SOLDIER)) + " gov=" + w.gov.level + " forms=" + w.forces.formations.size() + " battles=" + w.battles.live.size());
            total += dt;
            r.worstStepMs = Math.max(r.worstStepMs, dt / 1e6f);
            if (r.clearedH < 0 && w.totalZombies() < 10 && w.strat.hordes.isEmpty()) r.clearedH = (k + 1) * World.STRATEGIC_DT / 60f;
            for (Battles.Battle b : w.battles.live) if (b.phase == Battles.CRISIS) crisis.add(b.id);
            for (Battles.Battle b : w.battles.done) if (seen.add(b.id)) all.add(b);
        }
        for (Battles.Battle b : w.battles.live) if (seen.add(b.id)) all.add(b);
        r.hours = hours;
        r.endZ = w.totalZombies() + w.strat.hordeTotal();
        r.armedLost = w.stats.armedDeaths[Ents.COP] + w.stats.armedDeaths[Ents.SOLDIER];
        r.meanStepMs = total / 1e6f / Math.max(1, steps);
        r.crises = crisis.size();
        float[] len = new float[all.size()];
        float sum = 0;
        for (int k = 0; k < all.size(); k++) {
            Battles.Battle b = all.get(k);
            len[k] = b.length();
            sum += len[k];
            r.longest = Math.max(r.longest, b.length());
            r.peakZ = Math.max(r.peakZ, b.peakZ);
            r.peakArmed = Math.max(r.peakArmed, b.peakArmed);
            if (b.length() >= 120) r.longBattles++;
            if (b.result == Battles.HELD) r.held++;
            if (b.result == Battles.LOST) r.lost++;
            r.waves += b.waves;
            r.fallbacks += b.fallbacks;
            r.counters += b.counters;
        }
        java.util.Arrays.sort(len);
        r.battles = all.size();
        r.median = len.length > 0 ? len[len.length / 2] : 0;
        r.meanLen = all.isEmpty() ? 0 : sum / all.size();
        return r;
    }

    static String summary(Result r, long seed) {
        return String.format("seed %d: %d battles (%d of 2+ h), longest %.1f h, median %.1f h, mean %.1f h; peak %d dead vs %d armed; "
                        + "held %d, lost %d; crises %d, waves %d, fall-backs %d, counter-attacks %d; step %.1f ms mean, %.1f ms worst; dead left %d, cleared at %.1f h, armed lost %d",
                seed, r.battles, r.longBattles, r.longest / 60, r.median / 60, r.meanLen / 60, r.peakZ, r.peakArmed, r.held, r.lost,
                r.crises, r.waves, r.fallbacks, r.counters, r.meanStepMs, r.worstStepMs, r.endZ, r.clearedH, r.armedLost);
    }
}
