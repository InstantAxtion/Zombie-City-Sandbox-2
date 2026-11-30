package com.instantaxtion.zcs2;

import java.io.FileInputStream;

/**
 * The simulation-step bench: a national map with tens of thousands of the dead painted over the capital (as at 8x or
 * skipping ahead with the camera on them), stepped for a while. Prints the wall time of a step (median, p95, worst)
 * and how many fit a 16 ms frame, then a long session (game hours of the same) with the heap after a full GC each
 * hour, so a cache or list that keeps growing shows.
 *   java -Xmx3g -cp build/test com.instantaxtion.zcs2.SimBench [dead] [timed steps] [hours]
 */
public final class SimBench {
    public static void main(String[] a) throws Exception {
        int dead = a.length > 0 ? Integer.parseInt(a[0]) : 30000;
        int steps = a.length > 1 ? Integer.parseInt(a[1]) : 600;
        int hours = a.length > 2 ? Integer.parseInt(a[2]) : 4;
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        // the threads the game gives the simulation (Settings.simThreads: up to 4, one core left for drawing)
        int threads = Integer.getInteger("zcs2.threads", Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
        World w = Setup.newGame(c, 20480, RegionGen.COAST, 7, c.scenario("sandbox"), threads);
        Region.Settlement cap = w.r.city();
        float x = cap.cx * 16f, y = cap.cy * 16f;
        w.camX0 = x - 700; w.camX1 = x + 700; w.camY0 = y - 1100; w.camY1 = y + 1100;
        w.camDetail = true;
        Tools.paintZombies(w, x, y, dead, 2600, -1);
        String[] units = {"patrol", "swat", "rifleman", "rifleman"};
        java.util.Random rnd = new java.util.Random(3);
        for (int i = 0; i < 24; i++) Tools.placeSquad(w, units[i % units.length], 6, x + (rnd.nextFloat() - 0.5f) * 2000, y + (rnd.nextFloat() - 0.5f) * 2600);
        for (int k = 0; k < 200; k++) w.step();
        System.out.println("entities " + w.e.live + ", zombies " + w.totalZombies() + ", threads " + threads);
        float[] t = new float[steps];
        float sum = 0;
        World.stepNs = new long[World.STEP_PARTS.length];
        for (int k = 0; k < steps; k++) {
            long t0 = System.nanoTime();
            w.step();
            t[k] = (System.nanoTime() - t0) / 1e6f;
            sum += t[k];
        }
        java.util.Arrays.sort(t);
        System.out.printf("step: mean %.2f ms, median %.2f, p95 %.2f, worst %.2f  (%.1f steps fit a 16 ms frame)%n",
                sum / steps, t[steps / 2], t[steps * 95 / 100], t[steps - 1], 16 / (sum / steps));
        StringBuilder parts = new StringBuilder("  parts (ms a step):");
        for (int p = 0; p < World.STEP_PARTS.length; p++) parts.append(String.format(" %s %.2f", World.STEP_PARTS[p], World.stepNs[p] / 1e6 / steps));
        System.out.println(parts);
        World.stepNs = null;
        // an autosave's part on the frame: the snapshot (writing and compressing it are on another thread)
        float snapMs = 1e9f, snapFirst = 0;
        int snapBytes = 0;
        for (int k = 0; k < Integer.getInteger("zcs2.snaps", 5); k++) {
            long t0 = System.nanoTime();
            SaveIO.Snapshot snap = SaveIO.snapshot(w);
            float ms = (System.nanoTime() - t0) / 1e6f;
            if (k == 0) snapFirst = ms;
            snapMs = Math.min(snapMs, ms);
            snapBytes = snap.length();
        }
        System.out.printf("autosave snapshot on the frame: first %.1f ms, best %.1f ms (%d KB)%n", snapFirst, snapMs, snapBytes >> 10);
        Runtime rt = Runtime.getRuntime();
        // the slow steps: which part of the once-a-second update made them (-Dzcs2.spikes=ms)
        int spikeMs = Integer.getInteger("zcs2.spikes", 0);
        if (spikeMs > 0) World.partNs = new long[64];
        for (int h = 1; h <= hours; h++) {
            long t0 = System.nanoTime(), worst = 0;
            for (int k = 0; k < 1200; k++) {
                long s0 = System.nanoTime();
                w.step();
                long d = System.nanoTime() - s0;
                worst = Math.max(worst, d);
                if (spikeMs > 0 && d > spikeMs * 1000000L) {
                    StringBuilder sb = new StringBuilder(String.format("  slow step %.1f ms (tick %% 20 = %d):", d / 1e6f, w.tick % 20));
                    if (w.tick % 20 == 0)
                        for (int p = 0; p < w.partNames.size(); p++)
                            if (World.partNs[p] > 1000000L) sb.append(String.format(" %s %.1f", w.partNames.get(p), World.partNs[p] / 1e6f));
                    System.out.println(sb);
                }
            }
            float ms = (System.nanoTime() - t0) / 1e6f / 1200;
            System.gc();
            System.gc();
            System.out.printf("hour %d: %.2f ms a step, worst %.1f ms, heap %d MB, entities %d, zombies %d%n", h, ms, worst / 1e6f,
                    (rt.totalMemory() - rt.freeMemory()) >> 20, w.e.live, w.totalZombies());
        }
        w.shutdown();
        System.exit(0);
    }
}
