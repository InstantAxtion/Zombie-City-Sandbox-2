package com.instantaxtion.zcs2;

import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Measures the frame time while a finger drags and flings each long list up and down, on a desktop JVM:
 *   java -cp build/test com.instantaxtion.zcs2.ScrollBench [frames per list]
 * Prints the mean and the 95th percentile frame time (ms) of each list.
 */
public final class ScrollBench {
    static Game game;
    static final int W = 540, H = 1170;
    static final BufferedImage IMG = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);

    public static void main(String[] a) throws Exception {
        int n = a.length > 0 ? Integer.parseInt(a[0]) : 240;
        File dir = new File("build/bench-data");
        DesktopPlatform pf = new DesktopPlatform(dir);
        pf.density = 1.5f;
        game = new Game(pf);
        frames(3);
        tap("new");
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 3000) { frames(1); Thread.sleep(30); }
        bench("New game: scenario cards", n, 330);
        tap("rolesheet");
        frames(2);
        bench("New game: roles list", n, H / 2f);
        game.touch(Game.DOWN, 0, 5, 5);
        game.touch(Game.UP, 0, 5, 5);
        frames(2);
        tap("back");
        frames(2);
        String[][] screens = {{"settings", "Settings"}, {"help", "Help"}, {"notes", "What's new"}, {"replays", "Replays"}};
        for (String[] s : screens) {
            tap(s[0]);
            frames(2);
            bench(s[1], n, H / 2f);
            tap("back");
            frames(2);
        }
        // a game played a while, for the radio log and the report
        tap("new");
        frames(2);
        tap("start");
        t0 = System.currentTimeMillis();
        while (game.screen() != Game.S_PLAY) {
            frames(1);
            Thread.sleep(20);
            if (System.currentTimeMillis() - t0 > 90000) throw new IllegalStateException("never started");
        }
        game.speedIdx = 3;
        for (int k = 0; k < 600; k++) frames(1);
        tap("pause");
        frames(2);
        tap("pmore");
        frames(1);
        tap("radio");
        frames(2);
        bench("Radio log", n, H / 2f);
        tap("back");
        frames(2);
        tap("report");
        frames(2);
        bench("Report", n, H / 2f);
        System.exit(0);
    }

    static void bench(String name, int n, float cy) {
        // warm up, then drag up and down in strokes of 12 frames, flinging between them
        long[] ns = new long[n];
        int k = 0, f = 0;
        boolean up = true;
        for (int warm = 0; warm < 30; warm++) frames(1);
        while (k < n) {
            float x = W / 2f, y0 = cy + (up ? 120 : -120);
            game.touch(Game.DOWN, 0, x, y0);
            for (int s = 1; s <= 12 && k < n; s++) {
                game.touch(Game.MOVE, 0, x, y0 + (up ? -20 : 20) * s);
                ns[k++] = frame();
            }
            game.touch(Game.UP, 0, x, y0 + (up ? -240 : 240));
            for (int s = 0; s < 20 && k < n; s++) ns[k++] = frame();
            up = (f++ % 4) < 2;
        }
        java.util.Arrays.sort(ns);
        double sum = 0;
        for (long v : ns) sum += v;
        System.out.printf("%-28s mean %6.2f ms   p95 %6.2f ms%n", name, sum / n / 1e6, ns[(int) (n * 0.95)] / 1e6);
    }

    static long frame() {
        DesktopGfx g = new DesktopGfx(IMG.createGraphics(), W, H);
        long t = System.nanoTime();
        game.frame(g, 1 / 60f);
        return System.nanoTime() - t;
    }

    static void frames(int n) {
        for (int i = 0; i < n; i++) frame();
    }

    static void tap(String id) {
        frames(120); // let a fling come to rest first (a touch on a moving list only stops it)
        float[] p = game.ui.find(id);
        if (p == null) throw new IllegalStateException("no button " + id + " on screen " + game.screen());
        game.touch(Game.DOWN, 0, p[0], p[1]);
        game.touch(Game.UP, 0, p[0], p[1]);
        frames(1);
    }
}
