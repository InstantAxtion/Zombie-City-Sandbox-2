package com.instantaxtion.zcs2;

import java.io.FileInputStream;

/**
 * The outbreak's pace, for checking that behaviour changes keep it roughly where it was: a sandbox game with the
 * dead painted over the capital and the camera on them, a few minutes in the streets, then strategic fast-forward.
 * Prints civilian deaths, the turned, the infected and the dead at the end of day 1, 3 and 7.
 *   java -cp build/test com.instantaxtion.zcs2.PaceProbe [seed] [streetSeconds] [size] [dead]
 */
public final class PaceProbe {
    public static void main(String[] a) throws Exception {
        long seed = a.length > 0 ? Long.parseLong(a[0]) : 21;
        int street = a.length > 1 ? Integer.parseInt(a[1]) : 240;
        int size = a.length > 2 ? Integer.parseInt(a[2]) : 2304;
        int dead = a.length > 3 ? Integer.parseInt(a[3]) : 8000;
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        if (System.getenv("ARC_OFF") != null) c.setRule("battleArc", 0); // (the battle arc alone off)
        World w = Setup.newGame(c, size, RegionGen.COAST, seed, c.scenario("sandbox"), 2);
        Region.Settlement cap = w.r.city();
        float x = cap.cx * 16f, y = cap.cy * 16f;
        w.camX0 = x - 600; w.camX1 = x + 600; w.camY0 = y - 900; w.camY1 = y + 900;
        w.camDetail = true;
        Tools.paintZombies(w, x, y, dead, 900, -1);
        long people0 = Audit.people(w);
        for (int k = 0; k < street * 20; k++) w.step();
        System.out.printf("seed %d after %ds in the streets: civDeaths %d turned %d zombies %d%n", seed, street,
                w.stats.civDeaths, w.stats.civTurned, w.totalZombies());
        w.camDetail = false;
        w.setStrategic(true);
        int[] report = {1, 3, 7};
        int r = 0;
        while (r < report.length) {
            w.step();
            if (w.day() > report[r]) {
                System.out.printf("seed %d day %d: civDeaths %d turned %d infected %d zombies %d people %d (of %d)%n", seed, report[r],
                        w.stats.civDeaths, w.stats.civTurned, w.stats.infectedTotal, w.totalZombies(), Audit.people(w), people0);
                r++;
            }
        }
        w.shutdown();
    }
}
