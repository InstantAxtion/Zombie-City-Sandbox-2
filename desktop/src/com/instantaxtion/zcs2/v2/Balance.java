package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The balance pass: the bot plays every mission on several seeds at each level (nothing, basic, good, excellent) and
 * the stars are tallied. The target: doing nothing loses, a basic plan gets one star, a good one two, an excellent
 * one three.
 *   ./test.sh --balance [seeds] [mission id prefix] [variant] [min level] [first seed] [upgrades: 0 none, 1 all]
 * The targets are set with no force upgrades (the default) and every tool the mission has, as a player who has
 * unlocked them; "1" plays with every upgrade at its top tier instead, to see how much they help.
 */
public final class Balance {
    static final class Result {
        String mission;
        int level, seed, stars, saved, population, breaches, outcome, zombies, seconds;
        float share;
    }

    public static void main(String[] args) throws Exception {
        DesktopPlatform pf = new DesktopPlatform(null);
        Maps.scan(pf);
        int seeds = args.length > 0 ? Integer.parseInt(args[0]) : 5;
        String only = args.length > 1 ? args[1] : "";
        Bot.variant = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        final int minLevel = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        final int seedFrom = args.length > 4 ? Integer.parseInt(args[4]) : 0; // other seeds, to check the targets weren't fitted to these
        final boolean upgraded = args.length > 5 && args[5].equals("1");
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        List<Future<Result>> jobs = new ArrayList<Future<Result>>();
        long t0 = System.nanoTime();
        List<Missions.Mission> missions = new ArrayList<Missions.Mission>();
        for (Missions.Mission m : Missions.all()) if (m.id.startsWith(only)) missions.add(m);
        for (final Missions.Mission m : missions) {
            final Scenario base = m.scenario();
            final Town t = base.buildTown();
            for (int k = seedFrom; k < seedFrom + seeds; k++)
                for (int level = minLevel; level < 4; level++) {
                    final int seed = k, lv = level;
                    jobs.add(ex.submit(() -> {
                        Scenario sc = base.copy(); // upgrades at 0: the targets are for a player with none
                        if (upgraded) ProgressTests.maxed().applyTo(sc);
                        sc.seed = base.seed + seed * 7919L;
                        Sim s = Bot.play(lv, sc, t);
                        Result r = new Result();
                        r.mission = m.id;
                        r.level = lv;
                        r.seed = seed;
                        r.stars = s.stars();
                        r.saved = s.saved();
                        r.population = s.population;
                        r.share = s.savedShare();
                        r.breaches = s.breaches;
                        r.outcome = s.outcome;
                        r.zombies = s.zombies;
                        r.seconds = (int) s.seconds();
                        return r;
                    }));
                }
        }
        List<Result> all = new ArrayList<Result>();
        for (Future<Result> f : jobs) all.add(f.get());
        ex.shutdown();
        // every game, for tuning the targets by hand: build/balance.csv
        java.io.File csv = new java.io.File("build/balance.csv");
        csv.getParentFile().mkdirs();
        java.io.PrintWriter w = new java.io.PrintWriter(csv, "UTF-8");
        w.println("mission,bot,seed,saved,breaches,contained,seconds,stars");
        for (Result r : all)
            w.printf(Locale.US, "%s,%s,%d,%.4f,%d,%d,%d,%d%n", r.mission, Bot.NAME[r.level], r.seed, r.share, r.breaches,
                    r.outcome == Sim.CONTAINED ? 1 : 0, r.seconds, r.stars);
        w.close();
        System.out.printf(Locale.US, "%d games (%d missions x %d seeds x 4 levels) in %.0f s on %d threads%n%n", all.size(), missions.size(),
                seeds, (System.nanoTime() - t0) / 1e9, threads);
        System.out.printf("%-16s %-10s %-14s %-22s %-14s %s%n", "mission", "bot", "stars by seed", "saved (min-max)", "breaches", "contained (mean min)");
        int[][] dist = new int[4][4];
        int[] onTarget = new int[4], games = new int[4];
        for (Missions.Mission m : missions) {
            for (int level = minLevel; level < 4; level++) {
                StringBuilder st = new StringBuilder();
                float lo = 1, hi = 0, mean = 0;
                int br = 0, cont = 0, n = 0, contAt = 0;
                for (Result r : all) {
                    if (!r.mission.equals(m.id) || r.level != level) continue;
                    st.append(r.stars).append(' ');
                    lo = Math.min(lo, r.share);
                    hi = Math.max(hi, r.share);
                    mean += r.share;
                    br += r.breaches;
                    if (r.outcome == Sim.CONTAINED) {
                        cont++;
                        contAt += r.seconds;
                    }
                    dist[level][r.stars]++;
                    games[level]++;
                    if (r.stars == level) onTarget[level]++;
                    n++;
                }
                System.out.printf(Locale.US, "%-16s %-10s %-14s %3.0f%% (%2.0f-%3.0f%%)        %-14s %d/%d%s%n", level == minLevel ? m.id : "", Bot.NAME[level],
                        st.toString().trim(), mean / n * 100, lo * 100, hi * 100, String.format(Locale.US, "%.1f", br / (float) n), cont, n,
                        cont > 0 ? String.format(Locale.US, " (%.0f)", contAt / 60f / cont) : "");
            }
        }
        System.out.println();
        System.out.println("Star distribution (games with 0 / 1 / 2 / 3 stars), and how many hit their target:");
        for (int level = minLevel; level < 4; level++)
            System.out.printf("  %-10s %3d / %3d / %3d / %3d    target %d star%s: %d of %d%n", Bot.NAME[level], dist[level][0], dist[level][1],
                    dist[level][2], dist[level][3], level, level == 1 ? "" : "s", onTarget[level], games[level]);
    }
}
