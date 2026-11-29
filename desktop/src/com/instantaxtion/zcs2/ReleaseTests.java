package com.instantaxtion.zcs2;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;

/** What the release relies on: the version, the frame watchdog, small phones, saves on a full phone, low memory. */
final class ReleaseTests {
    private ReleaseTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    static void define() {
        Tests.add("release: the version is one a versionCode can be made from (build.sh: major*100 + minor*10 + patch)", new Tests.T() {
            public void run() {
                String[] p = Texts.VERSION.split("\\.");
                check(p.length >= 2 && p.length <= 3, "version " + Texts.VERSION);
                for (int i = 1; i < p.length; i++) check(Integer.parseInt(p[i]) <= 9, "a part over 9 in " + Texts.VERSION);
                // the first what's-new heading is the version, or the next one's notes written ahead of its release
                // (the version's own heading then further down)
                boolean ahead = Texts.NOTES[0].split(" ")[0].compareTo(Texts.VERSION) > 0, below = false;
                for (int k = 1; k < Texts.NOTES.length; k++) if (Texts.NOTES[k].startsWith(Texts.VERSION + " ")) below = true;
                check(Texts.NOTES[0].startsWith(Texts.VERSION + " ") || Texts.NOTES[0].startsWith(Texts.VERSION + "\u00a0") || ahead && below,
                        "the first what's-new heading is the version: " + Texts.NOTES[0]);
                File log = new File("CHANGELOG.md");
                if (log.isFile()) {
                    try {
                        String s = new String(java.nio.file.Files.readAllBytes(log.toPath()), "UTF-8");
                        check(s.contains("## " + Texts.VERSION + " "), "CHANGELOG.md has no section for " + Texts.VERSION);
                    } catch (IOException e) {
                        throw new AssertionError(e);
                    }
                }
            }
        });

        Tests.add("audio: the game's thread never waits for a mix in progress (stopLoops, setLoop, play, setCue)", new Tests.T() {
            public void run() throws Exception {
                final Mixer m = new Mixer(Tests.synth());
                m.setVolumes(1, 1);
                m.setMusic(Mixer.CUE_BATTLE, 1);
                for (int k = 0; k < Mixer.LOOPS && Synth.L_SIREN_POLICE + k < Synth.COUNT; k++)
                    m.setLoop(k, Synth.L_SIREN_POLICE + k, 1, 0, 1);
                // the audio thread: long buffers back to back (under the old lock each call waited out a whole one)
                final int frames = 1 << 16;
                final short[] buf = new short[frames * 2];
                final long[] mixNs = new long[2];
                final boolean[] stop = {false};
                Thread audio = new Thread(new Runnable() {
                    public void run() {
                        while (!stop[0]) {
                            long t0 = System.nanoTime();
                            m.mix(buf, frames);
                            synchronized (mixNs) {
                                mixNs[0] += System.nanoTime() - t0;
                                mixNs[1]++;
                            }
                        }
                    }
                }, "test-audio");
                audio.start();
                Thread.sleep(50);
                long worst = 0, total = 0;
                int calls = 0;
                long until = System.nanoTime() + 1_500_000_000L;
                while (System.nanoTime() < until) {
                    long t0 = System.nanoTime();
                    switch (calls % 4) {
                        case 0: m.stopLoops(); break;
                        case 1: m.setLoop(calls % Mixer.LOOPS, Synth.L_SIREN_POLICE, 0.5f, 0.2f, 1); break;
                        case 2: m.play(Synth.RIFLE, 0.5f, 0, 1, 5, 4); break;
                        default: m.setCue(calls % Mixer.CUES);
                    }
                    long dt = System.nanoTime() - t0;
                    worst = Math.max(worst, dt);
                    total += dt;
                    calls++;
                    if (calls % 64 == 0) Thread.sleep(1);
                }
                stop[0] = true;
                audio.join();
                long mixes, mixTotal;
                synchronized (mixNs) {
                    mixTotal = mixNs[0];
                    mixes = mixNs[1];
                }
                check(mixes >= 2, "the audio thread barely mixed: " + mixes);
                double mixMs = mixTotal / 1e6 / mixes, worstMs = worst / 1e6, meanUs = total / 1e3 / calls;
                // a call may be descheduled on a busy machine, but never for anything like a buffer's length
                check(worstMs < Math.max(5, mixMs / 3), "a call waited " + worstMs + " ms (a mix takes " + mixMs + " ms)");
                check(meanUs < 200, "calls take " + meanUs + " us on average");
                // and what was asked for still happens: a stop silences the beds
                m.stopLoops();
                short[] out = new short[8192 * 2];
                for (int k = 0; k < 40; k++) m.mix(out, 8192);
                int peak = 0;
                for (short v : out) peak = Math.max(peak, Math.abs(v));
                check(m.cue() >= 0, "the cue was lost");
                check(peak < 32767, "peak " + peak);
            }
        });

        Tests.add("release: the loading screen says what it's doing and has a Cancel button that works", new Tests.T() {
            public void run() {
                File dir = new File("build/test-release");
                clear(dir);
                Game g = new Game(new DesktopPlatform(dir));
                g.screen = Game.S_LOADING;
                Setup.stage = "Laying out the country";
                try {
                    Tests.frames(g, 3);
                    check(Tests.tapId(g, "loadcancel"), "no Cancel button on the loading screen");
                    Tests.frames(g, 1);
                    check(g.screen == Game.S_MENU, "Cancel left the screen at " + g.screen);
                    // the back gesture does the same
                    g.screen = Game.S_LOADING;
                    Tests.frames(g, 1);
                    check(g.back() && g.screen == Game.S_MENU, "back didn't cancel the load");
                } finally {
                    Setup.stage = "";
                }
            }
        });

        Tests.add("release: the watchdog lowers the detail a step at a time on slow frames, never on quick ones", new Tests.T() {
            public void run() {
                FrameWatch fw = new FrameWatch();
                for (int i = 0; i < 60 * 120; i++) check(!fw.frame(1 / 60f), "tripped at 60 fps");
                for (int i = 0; i < 30 * 120; i++) check(!fw.frame(1 / 30f), "tripped at 30 fps (the battery saver)");
                check(fw.level == 0, "level at good frame rates");
                // 12 fps: the first level comes after the settle and the hold
                int frames = 0;
                while (!fw.frame(1 / 12f)) {
                    frames++;
                    check(frames < 12 * 30, "never tripped at 12 fps");
                }
                check(fw.level == 1 && frames / 12f >= FrameWatch.HOLD_S, "the first step came after " + frames / 12f + " s");
                check(fw.effects(2) == 0 && fw.lean3d(true) && fw.maxIndividuals(60000) == 60000, "level 1 is effects only");
                while (fw.level < FrameWatch.MAX_LEVEL) fw.frame(1 / 12f);
                check(fw.effects(1) == 0 && !fw.lean3d(true) && fw.maxIndividuals(60000) == 20000 && fw.maxIndividuals(10000) == 10000, "level 3");
                for (int i = 0; i < 12 * 60; i++) check(!fw.frame(1 / 12f), "went past the last level");
                // single hitches (a load, a save) don't count
                FrameWatch h = new FrameWatch();
                for (int i = 0; i < 60 * 60; i++) check(!h.frame(i % 120 == 0 ? 0.5f : 1 / 60f), "tripped by hitches");
            }
        });

        Tests.add("release: a game's settings honour the watchdog, and Auto detail off puts the detail back", new Tests.T() {
            public void run() {
                File dir = new File("build/test-release");
                clear(dir);
                DesktopPlatform pf = new DesktopPlatform(dir);
                Game g = new Game(pf);
                check(g.settings.autoDetail, "Auto detail is on by default");
                g.watch.level = 3;
                check(g.watch.maxIndividuals(g.settings.maxIndividuals) <= 20000, "level 3 caps the people in detail");
                g.settings.autoDetail = true;
                g.setting("autodetail");
                check(!g.settings.autoDetail && g.watch.level == 0, "turning it off resets the level");
                check("false".equals(pf.pref("autoDetail", "?")), "the setting is kept");
                Game g2 = new Game(pf);
                check(!g2.settings.autoDetail, "and read back");
            }
        });

        Tests.add("release: a phone with little memory starts on the State map, a big one on the Country", new Tests.T() {
            public void run() {
                File dir = new File("build/test-release");
                clear(dir);
                DesktopPlatform pf = new DesktopPlatform(dir);
                pf.maxMemory = 192L << 20;
                Game small = new Game(pf);
                check(small.ngSize == 0, "192 MB: size " + small.ngSize);
                pf.maxMemory = 512L << 20;
                Game big = new Game(pf);
                check(big.ngSize == 1, "512 MB: size " + big.ngSize);
            }
        });

        Tests.add("release: a save that fails half-way (a full phone) keeps the last save and says why", new Tests.T() {
            public void run() throws Exception {
                File dir = new File("build/test-release");
                clear(dir);
                final boolean[] full = {false};
                final DesktopPlatform real = new DesktopPlatform(dir);
                // the desktop's files, but a phone that fills up after 1 KB of a file once `full` is set
                Platform pf = (Platform) java.lang.reflect.Proxy.newProxyInstance(Platform.class.getClassLoader(), new Class<?>[]{Platform.class},
                        new java.lang.reflect.InvocationHandler() {
                            public Object invoke(Object p, java.lang.reflect.Method m, Object[] args) throws Throwable {
                                Object r;
                                try {
                                    r = m.invoke(real, args);
                                } catch (java.lang.reflect.InvocationTargetException e) {
                                    throw e.getCause();
                                }
                                if (!m.getName().equals("openWrite") || !full[0]) return r;
                                final OutputStream o = (OutputStream) r;
                                return new OutputStream() {
                                    int n;

                                    public void write(int b) throws IOException {
                                        if (++n > 1024) throw new IOException("write failed: ENOSPC (No space left on device)");
                                        o.write(b);
                                    }

                                    public void close() throws IOException {
                                        o.close();
                                    }
                                };
                            }
                        });
                Game g = new Game(pf);
                World w = Tests.game(5, 768, "sandbox", 1);
                g.w = w;
                g.view = new WorldView(w, pf);
                g.screen = Game.S_PLAY;
                g.saveTo("slot1");
                File slot = new File(dir, "slot1.sav");
                check(slot.isFile() && slot.length() > 1024, "the first save: " + said(g));
                long before = slot.length();
                byte[] was = java.nio.file.Files.readAllBytes(slot.toPath());
                full[0] = true;
                g.saveTo("slot1");
                check(slot.length() == before && java.util.Arrays.equals(was, java.nio.file.Files.readAllBytes(slot.toPath())), "the old save was touched");
                check(!new File(dir, "slot1.tmp").exists(), "half a save was left behind");
                String said = Game.saveFailed(new IOException("write failed: ENOSPC (No space left on device)"));
                check(said.contains("storage is full") && said.contains("last save is kept"), said);
                check(Game.saveFailed(new IOException("odd")).equals("Couldn't save: odd"), "other errors as they are");
                w.shutdown();
            }
        });

        Tests.add("release: low memory drops the caches, and the game carries on drawing", new Tests.T() {
            public void run() {
                File dir = new File("build/test-release");
                clear(dir);
                DesktopPlatform pf = new DesktopPlatform(dir);
                Game g = new Game(pf);
                World w = Tests.game(5, 768, "sandbox", 1);
                g.w = w;
                g.view = new WorldView(w, pf);
                g.screen = Game.S_PLAY;
                Tests.frames(g, 5);
                g.trimMemory(false);
                Tests.frames(g, 5);
                g.trimMemory(true);
                check(g.watch.level >= 2, "a hard trim asks for fewer in detail");
                Tests.frames(g, 5);
                check(g.error == null, "an error after trimming: " + g.error);
                w.shutdown();
            }
        });
    }

    /** The notice on the screen (what a failed save said). */
    static String said(Game g) {
        try {
            java.lang.reflect.Field f = Game.class.getDeclaredField("msg");
            f.setAccessible(true);
            return String.valueOf(f.get(g));
        } catch (Exception e) {
            return "?";
        }
    }

    static void clear(File dir) {
        dir.mkdirs();
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }
}
