package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The balance run: the bot plays every campaign stage at each level over a few attempts (outbreaks), and prints the
 * share saved, the badge, wins, the battle's length and how many ran into the hour's safety cap. Games run on every
 * core (each is deterministic on its own, so the table is the same however they are spread).
 *
 * <pre>
 *   ./test.sh --balance [attempts] [campaigns, e.g. 0,3 or ""] [difficulty] [levels, e.g. 0,1,2,3] [stages, e.g. 4,5]
 * </pre>
 */
public final class Balance {
    /** One game's result. */
    static final class Game {
        int campaign, stage, level, attempt;
        boolean won, capped;
        float saved, minutes;
        int badge;
    }

    /** Plays the games (campaigns, stages: null for all; levels: which bots) on every core. */
    static List<Game> run(int attempts, int[] campaigns, int[] stages, int[] levels, int diff) throws Exception {
        List<int[]> specs = new ArrayList<int[]>();
        for (int c = 0; c < Campaign.all().size(); c++) {
            if (campaigns != null && indexOf(campaigns, c) < 0) continue;
            for (int st = 1; st <= Rules.STAGES; st++) {
                if (stages != null && indexOf(stages, st) < 0) continue;
                for (int lv : levels)
                    for (int a = 0; a < attempts; a++) specs.add(new int[]{c, st, lv, a});
            }
        }
        return play(specs, diff);
    }

    /** Plays these games ({campaign, stage, level, attempt} each) on every core, in the order given. */
    static List<Game> play(List<int[]> specs, int diff) throws Exception {
        List<Campaign> all = Campaign.all();
        final List<Game> games = new ArrayList<Game>();
        final List<Scenario> bases = new ArrayList<Scenario>();
        final List<Town> towns = new ArrayList<Town>();
        java.util.Map<String, Town> built = new java.util.HashMap<String, Town>();
        java.util.Map<String, Scenario> scens = new java.util.HashMap<String, Scenario>();
        for (int[] g0 : specs) {
            String key = g0[0] + "/" + g0[1];
            if (!built.containsKey(key)) {
                Scenario base = all.get(g0[0]).stage(g0[0], g0[1]);
                if (base == null) continue;
                base.difficulty = diff;
                built.put(key, base.buildTown());
                scens.put(key, base);
            }
            Game g = new Game();
            g.campaign = g0[0];
            g.stage = g0[1];
            g.level = g0[2];
            g.attempt = g0[3];
            games.add(g);
            bases.add(scens.get(key));
            towns.add(built.get(key));
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Runtime.getRuntime().availableProcessors()));
        List<Future<?>> fs = new ArrayList<Future<?>>();
        for (int k = 0; k < games.size(); k++) {
            final int kk = k;
            fs.add(pool.submit(new Runnable() {
                public void run() {
                    Game g = games.get(kk);
                    Scenario sc = bases.get(kk).copy();
                    sc.attempt = g.attempt;
                    Sim s = Bot.play(g.level, sc, towns.get(kk));
                    g.saved = s.savedShare();
                    g.won = s.outcome == Sim.WON;
                    g.minutes = s.tick * Sim.DT / 60f;
                    g.capped = s.tick >= Rules.secs(3600);
                    g.badge = g.won ? Rules.badge(g.saved) : 0;
                }
            }));
        }
        try {
            for (Future<?> f : fs) f.get();
        } finally {
            pool.shutdownNow();
        }
        return games;
    }

    private static int indexOf(int[] a, int v) {
        for (int k = 0; k < a.length; k++) if (a[k] == v) return k;
        return -1;
    }

    static int[] ints(String s) {
        String[] p = s.split(",");
        int[] r = new int[p.length];
        for (int k = 0; k < p.length; k++) r[k] = Integer.parseInt(p[k].trim());
        return r;
    }

    public static void main(String[] args) throws Exception {
        int attempts = args.length > 0 ? Integer.parseInt(args[0]) : 3;
        int[] only = args.length > 1 && args[1].length() > 0 ? ints(args[1]) : null;
        int diff = args.length > 2 && args[2].length() > 0 ? Integer.parseInt(args[2]) : Rules.NORMAL;
        int[] levels = args.length > 3 && args[3].length() > 0 ? ints(args[3]) : new int[]{0, 1, 2, 3};
        int[] stages = args.length > 4 && args[4].length() > 0 ? ints(args[4]) : null;
        DesktopPlatform pf = new DesktopPlatform(null);
        Maps.scan(pf);
        long t0 = System.nanoTime();
        List<Game> games = run(attempts, only, stages, levels, diff);
        print(games, levels, Campaign.all());
        System.out.printf("%.0f s%n", (System.nanoTime() - t0) / 1e9);
    }

    static void print(List<Game> games, int[] levels, List<Campaign> all) {
        System.out.printf("%-18s %-9s %7s %6s %6s %6s %4s  %s%n", "stage", "bot", "saved", "won", "mins", "max", "cap", "badges");
        int L = Bot.NAME.length;
        int[] wins = new int[L], count = new int[L], caps = new int[L];
        int[][] badges = new int[L][Rules.BADGE.length];
        int[][] stWins = new int[L][Rules.STAGES + 1], stGames = new int[L][Rules.STAGES + 1];
        float[][] stSaved = new float[L][Rules.STAGES + 1];
        List<Float> allMins = new ArrayList<Float>();
        String last = null;
        for (int k = 0; k < games.size(); ) {
            Game g0 = games.get(k);
            int j = k;
            float saved = 0, mins = 0, max = 0;
            int won = 0, cap = 0;
            StringBuilder bs = new StringBuilder();
            while (j < games.size() && games.get(j).campaign == g0.campaign && games.get(j).stage == g0.stage
                    && games.get(j).level == g0.level) {
                Game g = games.get(j++);
                saved += g.saved;
                mins += g.minutes;
                max = Math.max(max, g.minutes);
                if (g.won) won++;
                if (g.capped) cap++;
                bs.append(g.won ? Rules.BADGE[g.badge].charAt(0) : '-');
                badges[g.level][g.badge]++;
                wins[g.level] += g.won ? 1 : 0;
                count[g.level]++;
                caps[g.level] += g.capped ? 1 : 0;
                stWins[g.level][g.stage] += g.won ? 1 : 0;
                stGames[g.level][g.stage]++;
                stSaved[g.level][g.stage] += g.saved;
                allMins.add(g.minutes);
            }
            int n = j - k;
            String name = all.get(g0.campaign).title + " " + g0.stage;
            if (!name.equals(last) && last != null) System.out.println();
            last = name;
            System.out.printf("%-18s %-9s %6.1f%% %3d/%-2d %6.1f %6.1f %4d  %s%n", name, Bot.NAME[g0.level], saved / n * 100, won, n,
                    mins / n, max, cap, bs);
            k = j;
        }
        System.out.println();
        StringBuilder head = new StringBuilder(String.format("%-9s %8s %5s", "bot", "won", "cap"));
        for (String b : Rules.BADGE) head.append(String.format(" %6s", b));
        for (int s = 1; s <= Rules.STAGES; s++) head.append(String.format("  st%d won/saved", s));
        System.out.println(head);
        for (int lv : levels) {
            StringBuilder row = new StringBuilder(String.format("%-9s %4d/%-3d %5d", Bot.NAME[lv], wins[lv], count[lv], caps[lv]));
            for (int b = 0; b < Rules.BADGE.length; b++) row.append(String.format(" %6d", badges[lv][b]));
            for (int s = 1; s <= Rules.STAGES; s++)
                row.append(String.format("  %4d/%-3d %4.0f%%", stWins[lv][s], stGames[lv][s],
                        stGames[lv][s] == 0 ? 0 : stSaved[lv][s] / stGames[lv][s] * 100));
            System.out.println(row);
        }
        java.util.Collections.sort(allMins);
        if (!allMins.isEmpty())
            System.out.printf("battle minutes: median %.1f, 90th %.1f, max %.1f%n", allMins.get(allMins.size() / 2),
                    allMins.get(allMins.size() * 9 / 10), allMins.get(allMins.size() - 1));
    }
}
