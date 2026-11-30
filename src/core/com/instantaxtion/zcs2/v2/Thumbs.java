package com.instantaxtion.zcs2.v2;

import java.util.List;

/**
 * Small pictures of each mission's town for the mission cards and the loading screen. Making one means building the
 * town (a fraction of a second each), so they're made one at a time on a background thread of low priority the first
 * time the missions are shown, and kept for as long as the app runs. A card shows a placeholder until its picture is
 * ready, then fades it in.
 */
final class Thumbs {
    private Thumbs() {
    }

    static final int SIZE = 192;
    private static GImage[] img;
    private static float[] shownAt;
    private static Thread worker;
    private static volatile boolean stop;

    /** Starts making them (once). */
    static synchronized void start(final Platform pf) {
        if (worker != null) return;
        final List<Missions.Mission> all = Missions.all();
        img = new GImage[all.size()];
        shownAt = new float[all.size()];
        stop = false;
        worker = new Thread(new Runnable() {
            public void run() {
                for (int k = 0; k < all.size() && !stop; k++) {
                    try {
                        Scenario sc = all.get(k).scenario();
                        if (sc == null) continue;
                        Town t = sc.buildTown();
                        GImage im = pf.newImage(SIZE, SIZE, true);
                        Gfx g = im.gfx();
                        float ls = SIZE / t.sizeM();
                        g.save();
                        g.scale(ls);
                        new MapArt(t).draw(g, 0, 0, t.sizeM(), t.sizeM(), ls);
                        g.restore();
                        synchronized (Thumbs.class) {
                            img[k] = im;
                        }
                    } catch (Throwable ignored) {
                        // no picture: the card keeps its placeholder
                    }
                }
            }
        }, "thumbs");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    /** Mission k's picture, or null if it isn't ready. */
    static synchronized GImage get(int k) {
        return img == null || k < 0 || k >= img.length ? null : img[k];
    }

    /** How far mission k's picture has faded in (0..1), given the time now. */
    static synchronized float fade(int k, float now) {
        if (get(k) == null) return 0;
        if (shownAt[k] == 0) shownAt[k] = now;
        return Math.min(1, (now - shownAt[k]) / 0.35f);
    }

    /** Waits until every picture is made (tests and screenshots). */
    static void waitAll(long ms) {
        Thread w;
        synchronized (Thumbs.class) {
            w = worker;
        }
        if (w == null) return;
        try {
            w.join(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
