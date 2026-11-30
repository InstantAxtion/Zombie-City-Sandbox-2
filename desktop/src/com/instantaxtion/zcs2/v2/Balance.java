package com.instantaxtion.zcs2.v2;

import java.util.List;

/**
 * The balance run: the bot plays every campaign stage at each level over a few attempts (outbreaks), and prints the
 * share saved, the badge, and wins.
 *
 * <pre>
 *   ./test.sh --balance [attempts] [campaign index] [difficulty]
 * </pre>
 */
public final class Balance {
    public static void main(String[] args) throws Exception {
        int attempts = args.length > 0 ? Integer.parseInt(args[0]) : 3;
        int only = args.length > 1 && args[1].length() > 0 ? Integer.parseInt(args[1]) : -1;
        int diff = args.length > 2 ? Integer.parseInt(args[2]) : Rules.NORMAL;
        DesktopPlatform pf = new DesktopPlatform(null);
        Maps.scan(pf);
        List<Campaign> all = Campaign.all();
        int[][] badges = new int[Bot.NAME.length][Rules.BADGE.length];
        int[] wins = new int[Bot.NAME.length], games = new int[Bot.NAME.length];
        long t0 = System.nanoTime();
        System.out.printf("%-26s %-8s %8s %8s %8s%n", "stage", "bot", "saved", "won", "minutes");
        for (int c = 0; c < all.size(); c++) {
            if (only >= 0 && c != only) continue;
            for (int st = 1; st <= Rules.STAGES; st++) {
                Scenario base = all.get(c).stage(c, st);
                if (base == null) continue;
                base.difficulty = diff;
                Town town = base.buildTown();
                for (int lv = 0; lv < Bot.NAME.length; lv++) {
                    float saved = 0, mins = 0;
                    int won = 0;
                    for (int a = 0; a < attempts; a++) {
                        Scenario sc = base.copy();
                        sc.attempt = a;
                        Sim s = Bot.play(lv, sc, town);
                        float share = s.savedShare();
                        boolean w = s.outcome == Sim.WON;
                        saved += share;
                        mins += s.tick * Sim.DT / 60f;
                        if (w) won++;
                        badges[lv][w ? Rules.badge(share) : 0]++;
                        games[lv]++;
                    }
                    wins[lv] += won;
                    System.out.printf("%-26s %-8s %7.1f%% %5d/%-2d %8.1f%n", all.get(c).title + " " + st, Bot.NAME[lv],
                            saved / attempts * 100, won, attempts, mins / attempts);
                }
            }
        }
        System.out.println();
        StringBuilder head = new StringBuilder(String.format("%-8s %6s", "bot", "won"));
        for (String b : Rules.BADGE) head.append(String.format(" %7s", b));
        System.out.println(head);
        for (int lv = 0; lv < Bot.NAME.length; lv++) {
            StringBuilder row = new StringBuilder(String.format("%-8s %3d/%-3d", Bot.NAME[lv], wins[lv], games[lv]));
            for (int b = 0; b < Rules.BADGE.length; b++) row.append(String.format(" %7d", badges[lv][b]));
            System.out.println(row);
        }
        System.out.printf("%.0f s%n", (System.nanoTime() - t0) / 1e9);
    }
}
