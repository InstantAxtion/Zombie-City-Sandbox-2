package com.instantaxtion.zcs2.v2;

import java.lang.management.ManagementFactory;

import static com.instantaxtion.zcs2.v2.Tests.check;

/**
 * The sounds and the mixer, that sound and drawing never change the battle, vibration, and the cost of a crowded
 * frame.
 */
final class PolishTests {
    private PolishTests() {
    }

    static long allocated() {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        return mx.getThreadAllocatedBytes(Thread.currentThread().getId());
    }

    static void register() {
        Tests.test("audio.sounds", new Tests.Test() {
            public void run() throws Exception {
                long t0 = System.nanoTime();
                short[][] bank = Sfx.buildAll();
                double ms = (System.nanoTime() - t0) / 1e6;
                check(bank.length == Sfx.COUNT, "every sound");
                long samples = 0;
                for (int k = 0; k < Sfx.COUNT; k++) {
                    short[] s = bank[k];
                    samples += s.length;
                    check(s.length > Mixer.RATE / 50, Sfx.NAME[k] + " is long enough");
                    int peak = 0;
                    double rms = 0;
                    for (short v : s) {
                        peak = Math.max(peak, Math.abs(v));
                        rms += v * (double) v;
                    }
                    rms = Math.sqrt(rms / s.length);
                    check(peak > 3000 && peak < 32767, Sfx.NAME[k] + ": peak " + peak);
                    check(rms > 100, Sfx.NAME[k] + " isn't silent");
                    // a one-shot ends quietly (no click); a loop's end runs on into its start
                    int end = Math.abs(s[s.length - 1]);
                    if (Sfx.loops(k)) check(Math.abs(s[s.length - 1] - s[0]) < peak / 6, Sfx.NAME[k] + " loops without a seam");
                    else check(end < peak / 8, Sfx.NAME[k] + " ends quietly: " + end);
                }
                check(Sfx.buildAll()[Sfx.GROAN2][1234] == bank[Sfx.GROAN2][1234], "the same sounds every time");
                System.out.printf("    %d sounds, %.1f s of audio, made in %.0f ms (%d KB)%n", Sfx.COUNT, samples / (float) Mixer.RATE, ms,
                        samples * 2 / 1024);
            }
        });
        Tests.test("audio.mixer", new Tests.Test() {
            public void run() throws Exception {
                Mixer m = new Mixer();
                short[] out = new short[1024];
                m.render(out, 512);
                check(m.play(Sfx.SHOT_ARMY, 1, 0, 1, Mixer.G_SHOT) < 0, "nothing plays before the sounds are made");
                m.setBank(Sfx.buildAll());
                for (int k = 0; k < 20; k++) m.play(Sfx.SHOT_ARMY, 1, k % 2 == 0 ? -1 : 1, 1, Mixer.G_SHOT);
                m.play(Sfx.GROAN1, 1, 0, 1, Mixer.G_GROAN);
                int loop = m.play(Sfx.AMB_TENSE, 1, 0, 1, Mixer.G_LOOP);
                check(m.active() == Mixer.CAP[Mixer.G_SHOT] + 2, "gunfire capped at " + Mixer.CAP[Mixer.G_SHOT] + ": " + m.active());
                m.render(out, 512);
                long a0 = allocated();
                int peak = 0;
                for (int k = 0; k < 400; k++) {
                    m.render(out, 512);
                    for (short v : out) peak = Math.max(peak, Math.abs(v));
                }
                long alloc = allocated() - a0;
                check(alloc < 1024, "rendering allocates nothing: " + alloc);
                check(peak > 2000, "it sounds: " + peak);
                check(m.playing(loop), "the loop goes on");
                // muted: silence, at once (a buffer to fade)
                m.volumes(0.8f, 0.9f, 0.6f, true);
                m.set(loop, 1, 0);
                m.render(out, 512);
                m.render(out, 512);
                int quiet = 0;
                for (short v : out) quiet = Math.max(quiet, Math.abs(v));
                check(quiet == 0, "muted: " + quiet);
                m.stop(loop);
                m.render(out, 512);
                check(!m.playing(loop), "stopped");
                // speed: a second of sound
                m.volumes(0.8f, 0.9f, 0.6f, false);
                for (int k = 0; k < 24; k++) m.play(Sfx.GROAN1 + k % 3, 1, 0, 1.1f, k % 5);
                long t0 = System.nanoTime();
                for (int k = 0; k < Mixer.RATE / 512; k++) m.render(out, 512);
                System.out.printf("    a second of a full mix (%d voices): %.2f ms%n", Mixer.VOICES, (System.nanoTime() - t0) / 1e6);
            }
        });
        Tests.test("audio.no-feedback", new Tests.Test() {
            public void run() throws Exception {
                // the same battle twice through the screen: once with sound (mixed, heat on, the camera moving),
                // once silent; and once more from its plan and command log alone, with no screen at all
                Driver loud = UiTests.driver(), quiet = UiTests.driver();
                loud.game.mixer.setBank(Sfx.buildAll());
                loud.game.setHeat(true);
                quiet.game.audio.muted = true;
                UiTests.go(loud, "battle");
                UiTests.go(quiet, "battle");
                loud.mustTap(Play.A_SPEED, 4);
                quiet.mustTap(Play.A_SPEED, 4);
                loud.game.play.view.fit();
                short[] out = new short[2048];
                for (int k = 0; k < 360; k++) {
                    if (k == 100) {
                        loud.game.play.view.fling(900, 400);
                        loud.game.play.view.zoomSmooth(2, 300, 500);
                    }
                    loud.frame(1 / 30f);
                    quiet.frame(1 / 30f);
                    loud.game.mixer.render(out, 735);
                }
                Sim a = loud.game.play.sim, b = quiet.game.play.sim;
                check(a.tick == b.tick && a.tick > 400, "played on: " + a.tick);
                check(a.hash() == b.hash(), "sound and drawing don't change the battle");
                Play p = loud.game.play;
                Sim r = new Sim(p.town, p.sc, p.plan.copy(), Layout.spread(p.town, p.sc.people));
                int k = 0;
                while (r.tick < a.tick) {
                    while (k < a.logN && a.logTick[k] == r.tick) {
                        r.command(a.logType[k], a.logA[k], a.logB[k], a.logX0[k], a.logY0[k], a.logX1[k], a.logY1[k]);
                        k++;
                    }
                    r.step();
                }
                check(r.hash() == a.hash(), "and the same as the battle with no screen");
                int[] asked = loud.game.audio.asked;
                int shots = asked[Sfx.SHOT_POLICE] + asked[Sfx.SHOT_ARMY] + asked[Sfx.SHOT_SNIPER];
                System.out.printf("    %d steps; heard %d shots, %d blasts, %d groans, %d screams%n", a.tick, shots, asked[Sfx.CRASH],
                        asked[Sfx.GROAN1] + asked[Sfx.GROAN2] + asked[Sfx.GROAN3], asked[Sfx.SCREAM1] + asked[Sfx.SCREAM2]);
                check(asked[Sfx.AMB_CALM] > 0 && asked[Sfx.SIREN] > 0, "the town and the start are heard");
                check(asked[Sfx.THUD] > 0 && asked[Sfx.TAP] > 0, "placing and tapping are heard");
            }
        });
        Tests.test("haptics", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                UiTests.go(r, "planning");
                int before = r.pf.patterns;
                Play p = r.game.play;
                int b = -1;
                for (int k = 0; k < p.town.bN; k++) if (p.town.bCellN[k] > 4) { b = k; break; }
                r.unit(Rules.RIFLEMEN, b);
                check(r.pf.patterns > before, "a buzz when placed");
                r.game.vibrate = false;
                int off = r.pf.vibrations;
                r.game.haptic(Game.H_BREACH);
                check(r.pf.vibrations == off, "none with vibration off");
                r.game.vibrate = true;
                int b2 = r.pf.patterns;
                r.game.haptic(Game.H_WIN);
                r.game.haptic(Game.H_BREACH);
                check(r.pf.patterns == b2 + 2, "patterns");
            }
        });
        Tests.test("perf.render", new Tests.Test() {
            public void run() throws Exception {
                double[] m = renderBench(30, 90);
                System.out.printf("    crowded frame (1080 x 2340, %d agents, %d zombies, heat on): the game's own work %.2f ms (%.0f bytes a frame), "
                        + "Java2D %.1f ms; zoomed in %.2f ms (%.0f bytes)%n", (int) m[4], (int) m[5], m[0], m[1], m[2], m[3], m[6]);
                check(m[0] < 6, "the game's side of a crowded frame under 6 ms: " + m[0]);
                check(m[3] < 6, "zoomed in under 6 ms: " + m[3]);
                check(m[1] < 4096 && m[6] < 4096, "next to nothing allocated a frame: " + m[1] + ", " + m[6]);
            }
        });
    }

    /**
     * Measures a crowded frame: a stage 5 battle on Lindau well along, heat on, at phone size (1080 x 2340).
     * Returns {own ms whole town, bytes a frame, Java2D ms, own ms zoomed in, agents, zombies, bytes zoomed in}.
     */
    static double[] renderBench(int warm, int frames) throws Exception {
        Driver r = new Driver(1080, 2340, 2.75f);
        r.settle();
        Scenario sc = Tests.scenario("Lindau", 21, 5);
        Town t = sc.buildTown();
        Bot bot = new Bot(Bot.GOOD, sc, t);
        r.game.play = new Play(r.game, sc, t, bot.plan(), null);
        r.game.screen = Game.S_PLAY;
        r.game.heat = true;
        r.frame(1 / 60f);
        r.game.play.ready(true);
        Sim s = r.game.play.sim;
        for (int k = 0; k < 4000 && s.outcome == Sim.RUNNING; k++) {
            bot.act(s);
            s.step();
        }
        r.game.play.speed = 4;
        MapView v = r.game.play.view;
        v.allTilesNow = true;
        double[] out = new double[7];
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 0) v.fit();
            else {
                int z = SimTests.firstOf(s, Sim.K_ZOMBIE);
                v.zoom = 3;
                v.cx = z >= 0 ? s.x[z] : t.sizeM() / 2;
                v.cy = z >= 0 ? s.y[z] : t.sizeM() / 2;
                v.clamp();
            }
            for (int k = 0; k < warm; k++) r.frame(1 / 60f);
            v.allTilesNow = false;
            NullGfx ng = new NullGfx(r.w, r.h);
            long a0 = allocated(), t0 = System.nanoTime(), simNs = 0;
            for (int k = 0; k < frames; k++) {
                long s0 = System.nanoTime();
                r.game.play.update(1 / 60f);
                simNs += System.nanoTime() - s0;
                r.game.ui.begin(ng, 2.75f);
                r.game.play.draw(r.game.ui, ng);
            }
            double own = ((System.nanoTime() - t0) - simNs) / 1e6 / frames;
            double bytes = (allocated() - a0) / (double) frames;
            if (pass == 0) {
                out[0] = own;
                out[1] = bytes;
                long j0 = System.nanoTime();
                for (int k = 0; k < frames / 3; k++) r.frame(1 / 60f);
                out[2] = (System.nanoTime() - j0) / 1e6 / (frames / 3);
            } else {
                out[3] = own;
                out[6] = bytes;
            }
            v.allTilesNow = true;
        }
        out[4] = s.civs + s.zombies + s.officers;
        out[5] = s.zombies;
        return out;
    }

    static final class NullGfx implements Gfx {
        final int w, h;

        NullGfx(int w, int h) {
            this.w = w;
            this.h = h;
        }

        public int width() { return w; }
        public int height() { return h; }
        public void color(int argb) { }
        public void fillRect(float x, float y, float ww, float hh) { }
        public void strokeRect(float x, float y, float ww, float hh, float lw) { }
        public void fillRoundRect(float x, float y, float ww, float hh, float r) { }
        public void strokeRoundRect(float x, float y, float ww, float hh, float r, float lw) { }
        public void line(float x1, float y1, float x2, float y2, float lw) { }
        public void polyline(float[] xy, int n, float lw) { }
        public void fillCircle(float cx, float cy, float r) { }
        public void strokeCircle(float cx, float cy, float r, float lw) { }
        public void fillPoly(float[] xy, int n) { }
        public void fillRings(float[] xy, int[] starts, int rings) { }
        public void dots(float[] xy, int n, float d) { }
        public void text(String s, float x, float y, float size, int align, boolean bold) { }
        public float textWidth(String s, float size, boolean bold) { return s.length() * size * 0.55f; }
        public void image(GImage img, float dx, float dy, float dw, float dh) { }
        public void save() { }
        public void restore() { }
        public void translate(float x, float y) { }
        public void scale(float s) { }
        public void clip(float x, float y, float ww, float hh) { }
    }
}
