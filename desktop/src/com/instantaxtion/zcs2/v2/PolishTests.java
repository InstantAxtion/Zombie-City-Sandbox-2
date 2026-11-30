package com.instantaxtion.zcs2.v2;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static com.instantaxtion.zcs2.v2.Tests.check;

/**
 * 2.3's tests: the sounds and the mixer, that sound and drawing never change the game, vibration, every label fitting
 * a small phone (normal and larger text), the safe area, the tour, the map's motion and heat, and the cost of a
 * crowded frame.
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
                // the same game played twice through the screen: once with sound (mixed, heat on, the camera moving),
                // once silent; and once more from its plan and command log alone, with no screen at all
                Driver loud = UiTests.driver(), quiet = UiTests.driver();
                loud.game.mixer.setBank(Sfx.buildAll());
                loud.game.setHeat(true);
                quiet.game.audio.muted = true;
                UiTests.go(loud, "live");
                UiTests.go(quiet, "live");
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
                check(a.tick == b.tick && a.tick > 600, "played on: " + a.tick);
                check(a.hash() == b.hash(), "sound and drawing don't change the game");
                Play p = loud.game.play;
                Sim r = new Sim(p.town, p.sc, p.plan);
                int k = 0;
                while (r.tick < a.tick) {
                    while (k < a.logN && a.log[k] == r.tick) {
                        r.command(a.log[k + 1], a.log[k + 2], Float.intBitsToFloat(a.log[k + 3]), Float.intBitsToFloat(a.log[k + 4]),
                                Float.intBitsToFloat(a.log[k + 5]), Float.intBitsToFloat(a.log[k + 6]));
                        k += Sim.LOG;
                    }
                    r.step();
                }
                check(r.hash() == a.hash(), "and the same as the game with no screen");
                int[] asked = loud.game.audio.asked;
                int shots = asked[Sfx.SHOT_POLICE] + asked[Sfx.SHOT_ARMY] + asked[Sfx.SHOT_SNIPER];
                int groans = asked[Sfx.GROAN1] + asked[Sfx.GROAN2] + asked[Sfx.GROAN3];
                System.out.printf("    %d steps; heard %d shots, %d groans, %d screams; ambience %d; mixer started %d voices%n", a.tick, shots,
                        groans, asked[Sfx.SCREAM1] + asked[Sfx.SCREAM2], asked[Sfx.AMB_CALM] + asked[Sfx.AMB_TENSE], loud.game.mixer.played);
                check(groans > 0 && asked[Sfx.AMB_TENSE] > 0, "the outbreak is heard");
                check(asked[Sfx.THUD] > 0 && asked[Sfx.TAP] > 0, "placing and tapping are heard");
            }
        });
        Tests.test("haptics", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                UiTests.go(r, "planning");
                int before = r.pf.patterns;
                r.place(Plan.ROADBLOCK, 900, 900);
                check(r.pf.patterns == before + 1, "a buzz when placed");
                r.mustTap(Play.A_MENU, 0);
                r.mustTap(Play.A_SAVE_QUIT, 0);
                r.mustTap(Game.A_SETTINGS, 0);
                r.mustTap(Game.A_VIBRATE, 0);
                check(!r.game.vibrate, "vibration off");
                r.game.back();
                r.settle();
                r.mustTap(Game.A_CONTINUE, 0);
                r.settle();
                int off = r.pf.vibrations;
                r.place(Plan.ROADBLOCK, 700, 700);
                check(r.pf.vibrations == off, "no buzz with vibration off");
                // a win buzzes, and a lost unit
                r.game.vibrate = true;
                int b2 = r.pf.patterns;
                r.game.haptic(Game.H_WIN);
                r.game.haptic(Game.H_LOST);
                check(r.pf.patterns == b2 + 2, "patterns");
            }
        });
        Tests.test("ui.labels-fit", new Tests.Test() {
            public void run() throws Exception {
                // a 360 dp wide phone (720 x 1480 at 2x), with the usual text size and the larger one
                LinkedHashSet<String> all = new LinkedHashSet<String>();
                int frames = 0;
                for (int large = 0; large < 2; large++) {
                    for (int stage = 0; stage < 2; stage++) {
                        Driver r = new Driver(720, 1480, 2f);
                        r.game.largeText = large == 1;
                        if (stage == 1) {
                            r.game.progress = ProgressTests.with(3, 3, 3, 2, 3, 3, 1, 3, 3, 2);
                            r.game.setInsets(64, 40); // a phone with a camera hole
                        }
                        r.settle();
                        frames += walk(r, stage == 1);
                        for (String p : r.game.ui.problems) all.add((large == 1 ? "[large] " : "") + p);
                    }
                }
                System.out.println("    " + frames + " frames checked at 360 dp, usual and larger text");
                for (String p : all) System.out.println("    " + p);
                check(all.isEmpty(), all.size() + " labels don't fit");
            }
        });
        Tests.test("ui.safe-area", new Tests.Test() {
            public void run() throws Exception {
                Driver r = new Driver(720, 1480, 2f);
                float top = 70, bottom = 48;
                r.game.setInsets(top, bottom);
                r.settle();
                for (String screen : new String[]{"menu", "missions", "brief", "quick", "progress", "settings", "help", "planning", "live"}) {
                    Driver f = new Driver(720, 1480, 2f);
                    f.game.setInsets(top, bottom);
                    f.settle();
                    UiTests.go(f, screen);
                    f.frame(1 / 60f);
                    Ui ui = f.game.ui;
                    for (int k = 0; k < ui.count(); k++) {
                        if (ui.idAt(k) < 0) continue;
                        float y = ui.ry(k), y1 = y + ui.rh(k);
                        // lists may scroll under the bottom edge; nothing to tap sits in the camera's strip
                        check(y >= top - 6 || y1 <= 0, screen + ": button " + ui.idAt(k) + " under the notch at " + y);
                        if (!screen.equals("missions") && !screen.equals("help") && !screen.equals("settings") && !screen.equals("progress"))
                            check(y1 <= f.h - bottom + 1, screen + ": button " + ui.idAt(k) + " in the bottom strip at " + y1);
                    }
                }
            }
        });
        Tests.test("ui.tutorial", new Tests.Test() {
            public void run() throws Exception {
                DesktopPlatform pf = new DesktopPlatform(null);
                pf.setPref("tutorial", "");
                Driver r = new Driver(540, 1170, 1.4f, pf);
                r.settle();
                r.mustTap(Game.A_MISSIONS, 0);
                r.mustTap(Game.A_MISSION, 0);
                r.mustTap(Game.A_PLAN, 0);
                r.settle();
                Tutorial t = r.game.tutorial;
                check(t != null && t.step == Tutorial.WELCOME, "the tour starts on the first mission");
                check(!r.tap(Play.A_START, 0) || r.game.play.sim == null, "the screen behind waits");
                r.mustTap(Tutorial.A_NEXT, 0);
                check(t.step == Tutorial.TOOLS, "tools");
                // only Police is open: Start is under the dimming
                r.tapAt(r.w / 2f, r.h - 40);
                check(r.game.play.sim == null, "Start can't be tapped yet");
                r.mustTap(Play.A_TOOL, Plan.POLICE);
                check(t.step == Tutorial.PLACE, "place it");
                Play p = r.game.play;
                float[] s = r.spot(Plan.POLICE, p.pzX + 220, p.pzY);
                p.view.cx = s[0];
                p.view.cy = s[1];
                r.frame(1 / 60f);
                r.tapWorld(s[0], s[1]);
                check(t.step == Tutorial.START, "start: " + t.step + ", " + p.plan.items.size() + " placed");
                r.mustTap(Play.A_START, 0);
                check(p.sim != null && t.step == Tutorial.SPEED, "the clock");
                r.mustTap(Play.A_SPEED, 2);
                check(p.speed == 2 && t.step == Tutorial.ORDERS, "orders");
                r.mustTap(Tutorial.A_NEXT, 0);
                check(r.game.tutorial == null && "done".equals(pf.pref("tutorial", "")), "done, and remembered");
                check(r.game.unhandled == 0, "every tap handled");
                // skipped at once, then taken again from Help
                DesktopPlatform pf2 = new DesktopPlatform(null);
                pf2.setPref("tutorial", "");
                Driver s2 = new Driver(540, 1170, 1.4f, pf2);
                s2.settle();
                s2.mustTap(Game.A_MISSIONS, 0);
                s2.mustTap(Game.A_MISSION, 0);
                s2.mustTap(Game.A_PLAN, 0);
                s2.settle();
                s2.mustTap(Tutorial.A_SKIP, 0);
                check(s2.game.tutorial == null && "done".equals(pf2.pref("tutorial", "")), "skipped");
                s2.mustTap(Play.A_MENU, 0);
                s2.mustTap(Play.A_SAVE_QUIT, 0);
                s2.mustTap(Game.A_HELP, 0);
                s2.mustTap(Game.A_TUTORIAL, 0);
                s2.settle();
                check(s2.game.screen == Game.S_PLAY && s2.game.tutorial != null && s2.game.tutorial.step == Tutorial.WELCOME, "again from Help");
                // back skips it
                s2.game.back();
                check(s2.game.tutorial == null, "back skips the tour");
            }
        });
        Tests.test("ui.motion", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                UiTests.go(r, "planning");
                MapView v = r.game.play.view;
                v.zoom = 1.5f;
                v.cx = v.cy = v.town.sizeM() / 2;
                v.clamp();
                // a flick: the map glides on, slowing, and stops
                float x0 = v.cx;
                r.game.touch(Game.DOWN, 0, 300, 600);
                for (int k = 1; k <= 6; k++) {
                    try {
                        Thread.sleep(8);
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                    r.game.touch(Game.MOVE, 0, 300 - k * 40, 600);
                }
                r.game.touch(Game.UP, 0, 300 - 240, 600);
                float afterDrag = v.cx;
                check(afterDrag > x0, "dragged");
                check(v.moving(), "still gliding after the finger lifts");
                for (int k = 0; k < 10; k++) r.frame(1 / 60f);
                float glide = v.cx - afterDrag;
                for (int k = 0; k < 200; k++) r.frame(1 / 60f);
                check(glide > 0 && !v.moving(), "glided " + glide + " m and stopped");
                // a double tap zooms in smoothly, to twice the zoom
                float z0 = v.zoom;
                v.zoomSmooth(2, r.w / 2f, r.h / 2f);
                r.frame(1 / 60f);
                check(v.zoom > z0 && v.zoom < z0 * 2, "on the way: " + v.zoom);
                for (int k = 0; k < 60; k++) r.frame(1 / 60f);
                check(Math.abs(v.zoom - Math.min(MapView.MAX_ZOOM, z0 * 2)) < 0.01f, "there: " + v.zoom);
            }
        });
        Tests.test("ui.heat", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                UiTests.go(r, "live");
                r.mustTap(Play.A_HEAT, 0);
                check(r.game.heat, "heat on");
                Sim s = r.game.play.sim;
                long h0 = s.hash();
                for (int k = 0; k < 10; k++) r.frame(0);
                check(s.hash() == h0, "drawing the heat changes nothing (paused frames)");
                r.mustTap(Play.A_SPEED, 4);
                r.run(6);
                for (int k = 0; k < 12; k++) r.frame(0.05f);
                float[] hot = Shots.hotspot(s, 0, 0);
                float cold = 0;
                MapView v = r.game.play.view;
                float far = v.heatAt(hot[0] > v.town.sizeM() / 2 ? 30 : v.town.sizeM() - 30, hot[1] > v.town.sizeM() / 2 ? 30 : v.town.sizeM() - 30);
                float at = v.heatAt(hot[0], hot[1]);
                check(at > 0.2f && at > far * 4 + cold, "hot where the zombies are: " + at + " vs " + far);
                // color-blind colors: the infected change color
                r.game.colorBlind = true;
                r.frame(0);
                check(v.pal[MapView.P_ZOMBIE] == 0xFFE69F00, "orange infected");
            }
        });
        Tests.test("ui.world", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                r.mustTap(Game.A_MISSIONS, 0);
                r.mustTap(Game.A_VIEW, 0);
                check(r.game.screen == Game.S_WORLD && "map".equals(r.pf.pref("missions.view", "")), "the world map, remembered");
                World w = r.game.world;
                check(World.rings() > 50, "the land: " + World.rings() + " rings");
                World.Pin mystic = null, kinsale = null, lindau = null, first = null;
                for (World.Pin p : w.pins) {
                    if (p.name.startsWith("Mystic")) mystic = p;
                    if (p.name.startsWith("Kinsale")) kinsale = p;
                    if (p.name.startsWith("Lindau")) lindau = p;
                    if (p.missions.contains(0)) first = p;
                    // no pin on Great Britain (Ireland is west of 6 degrees west)
                    check(!(p.lat > 50 && p.lat < 59 && p.lon > -6 && p.lon < 2), "no British town: " + p.name);
                    if (p.mapId == 0) check(p.lon > -125 && p.lon < -66 && p.lat > 25 && p.lat < 49, p.name + " is in the US");
                }
                check(mystic != null && Math.abs(mystic.lat - 41.35) < 0.3 && Math.abs(mystic.lon + 71.97) < 0.3, "Mystic, CT: " + (mystic == null ? "none" : mystic.lat + ", " + mystic.lon));
                check(kinsale != null && Math.abs(kinsale.lat - 51.7) < 0.3 && Math.abs(kinsale.lon + 8.52) < 0.3, "Kinsale");
                check(lindau != null && Math.abs(lindau.lat - 47.55) < 0.3 && Math.abs(lindau.lon - 9.68) < 0.3, "Lindau");
                int missions = 0;
                for (World.Pin p : w.pins) missions += p.missions.size();
                check(missions == Missions.all().size(), "every mission at a pin");
                // fresh: the first mission's town is open, Kinsale is locked and says why
                check(World.open(first, r.game.progress) && !World.open(kinsale, r.game.progress), "locks");
                check(World.requirement(kinsale).startsWith("Win "), "what opens it: " + World.requirement(kinsale));
                // a pin's card: its missions and a quick game there
                r.mustTap(Game.A_PIN, w.pins.indexOf(first));
                check(w.sel == w.pins.indexOf(first), "picked");
                r.mustTap(Game.A_MISSION, 0);
                check(r.game.screen == Game.S_BRIEF, "the brief");
                r.game.back();
                r.settle();
                check(r.game.screen == Game.S_WORLD, "back to the map");
                r.mustTap(Game.A_PIN, w.pins.indexOf(kinsale));
                r.mustTap(Game.A_PIN_QUICK, w.pins.indexOf(kinsale));
                check(r.game.screen == Game.S_QUICK && !r.game.quickTownOpen(), "a quick game in Kinsale: locked for now");
                r.game.back();
                r.settle();
                r.mustTap(Game.A_MISSIONS, 0);
                check(r.game.screen == Game.S_WORLD, "Missions opens the map now");
                // pan, glide and zoom
                w.select(-1, 0);
                float cx = w.cx, z = w.zoom;
                r.game.touch(Game.DOWN, 0, 300, 600);
                for (int k = 1; k <= 5; k++) {
                    Thread.sleep(8);
                    r.game.touch(Game.MOVE, 0, 300 - k * 40, 600);
                }
                r.game.touch(Game.UP, 0, 100, 600);
                check(w.cx > cx && w.moving(), "dragged, and gliding");
                for (int k = 0; k < 200; k++) r.frame(1 / 60f);
                check(!w.moving(), "stopped");
                r.game.wheel(2, r.w / 2f, r.h / 2f);
                for (int k = 0; k < 60; k++) r.frame(1 / 60f);
                check(w.zoom > z * 1.4f, "zoomed in: " + w.zoom);
                r.mustTap(Game.A_VIEW, 1);
                check(r.game.screen == Game.S_MISSIONS, "the list is still there");
            }
        });
        Tests.test("perf.render", new Tests.Test() {
            public void run() throws Exception {
                double[] m = renderBench(30, 90);
                System.out.printf("    crowded frame (1080 x 2340, %d people, %d zombies, heat on): the game's own work %.2f ms (%.0f bytes a frame), "
                        + "Java2D %.1f ms; zoomed in %.2f ms (%.0f bytes)%n", (int) m[4], (int) m[5], m[0], m[1], m[2], m[3], m[6]);
                check(m[0] < 6, "the game's side of a crowded frame under 6 ms: " + m[0]);
                check(m[3] < 6, "zoomed in under 6 ms: " + m[3]);
                check(m[1] < 2048 && m[6] < 2048, "next to nothing allocated a frame: " + m[1] + ", " + m[6]);
            }
        });
    }

    /**
     * Measures a crowded frame: 5,000 people in Lindau, the outbreak well along, heat on, at phone size (1080 x 2340).
     * Returns {own ms whole town, bytes a frame, Java2D ms, own ms zoomed in, people, zombies, bytes zoomed in}.
     */
    static double[] renderBench(int warm, int frames) throws Exception {
        Driver r = new Driver(1080, 2340, 2.75f);
        r.settle();
        Scenario sc = Tests.quick("Lindau", 3000, 5000, 21);
        sc.pzCount = 12;
        sc.timeLimit = 100000;
        Town t = sc.buildTown();
        Plan p = Tests.somePlan(t);
        r.game.play = new Play(r.game, sc, t, p, null);
        r.game.screen = Game.S_PLAY;
        r.game.heat = true;
        r.frame(1 / 60f);
        r.game.play.start();
        Sim s = r.game.play.sim;
        Tests.play(s, 1400, true); // the outbreak well along
        r.game.play.speed = 4;
        MapView v = r.game.play.view;
        v.allTilesNow = true;
        double[] out = new double[7];
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 0) v.fit();
            else {
                float[] hot = Shots.hotspot(s, t.sizeM() / 2, t.sizeM() / 2);
                v.zoom = 3;
                v.cx = hot[0];
                v.cy = hot[1];
                v.clamp();
            }
            for (int k = 0; k < warm; k++) r.frame(1 / 60f);
            v.allTilesNow = false;
            FrameBench.NullGfx ng = new FrameBench.NullGfx(r.w, r.h);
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
        out[4] = s.civs + s.zombies + s.units;
        out[5] = s.zombies;
        return out;
    }

    // ------------------------------------------------------------------ walking every screen for the label audit

    /** Checks the screen as it is now, and as the list scrolls to its end. */
    static int look(Driver r) {
        Ui ui = r.game.ui;
        int n = 0;
        for (int guard = 0; guard < 40; guard++) {
            ui.audit = true;
            r.frame(1 / 60f);
            ui.audit = false;
            n++;
            if (r.game.screen == Game.S_PLAY || r.game.scrollLeft() <= 0) break;
            r.game.wheel(-6, r.w / 2f, r.h / 2f);
        }
        if (r.game.screen != Game.S_PLAY) {
            r.game.wheel(10000, r.w / 2f, r.h / 2f); // back to the top
            r.frame(1 / 60f);
        }
        return n;
    }

    static int walk(Driver r, boolean far) throws Exception {
        int n = look(r); // the menu
        r.mustTap(Game.A_MISSIONS, -1);
        Thumbs.waitAll(60000);
        n += look(r);
        int missions = far ? Missions.all().size() : 1;
        for (int k = 0; k < missions; k++) {
            r.game.action(Game.A_MISSION, k);
            r.settle();
            n += look(r);
            r.game.back();
            r.settle();
        }
        r.game.back();
        r.settle();
        r.mustTap(Game.A_MISSIONS, -1);
        r.mustTap(Game.A_VIEW, 0);
        n += look(r);
        for (int i = 0; i < r.game.world.pins.size(); i++) {
            r.game.action(Game.A_PIN, i);
            r.settle();
            n += look(r);
            r.game.action(Game.A_PIN_CLOSE, 0);
        }
        r.mustTap(Game.A_VIEW, 1);
        r.game.back();
        r.settle();
        r.mustTap(Game.A_QUICK, 0);
        for (int k = 0; k < 4; k++) {
            n += look(r);
            r.mustTap(Game.A_QUICK_ROW, 1);
        }
        r.mustTap(Game.A_QUICK_ROW, 3);
        n += look(r);
        r.game.back();
        r.settle();
        r.mustTap(Game.A_PROGRESS, 0);
        n += look(r);
        r.game.back();
        r.settle();
        r.mustTap(Game.A_SETTINGS, 0);
        n += look(r);
        r.mustTap(Game.A_RESET, 0);
        n += look(r);
        r.mustTap(Game.A_NO, 0);
        r.game.back();
        r.settle();
        r.mustTap(Game.A_HELP, 0);
        for (int tab = 0; tab < 3; tab++) {
            r.mustTap(Game.A_TAB, tab);
            n += look(r);
        }
        r.game.back();
        r.settle();
        // a quick game: every tool (some locked), the cards, the live tools, the pause menu, the debrief
        r.mustTap(Game.A_QUICK, 0);
        while (!r.game.quickTownOpen()) r.mustTap(Game.A_QUICK_ROW, 1);
        r.mustTap(Game.A_QUICK_PLAN, 0);
        r.settle();
        n += look(r);
        Play p = r.game.play;
        float c = p.town.sizeM() / 2;
        r.mustTap(Play.A_TOOL, Play.TOOL_PZ);
        float[] pz = r.spot(Plan.POLICE, c + 300, c + 300);
        r.tapWorld(pz[0], pz[1]);
        int[] kinds = p.tools(false);
        for (int kind : kinds) {
            if (kind == Plan.FENCE || kind == Plan.CHECKPOINT) continue;
            if (p.sc.budget - p.plan.spent() < Plan.COST[kind]) continue;
            r.place(kind, c - 200, c - 200);
            if (p.tool >= 0) r.mustTap(Play.A_TOOL, p.tool);
            Plan.Item it = p.plan.items.get(p.plan.items.size() - 1);
            r.tapWorld(it.x, it.y);
            n += look(r);
            if (r.tap(Play.A_KEEP, 0)) n += 0;
        }
        r.mustTap(Play.A_MENU, 0);
        n += look(r);
        r.mustTap(Play.A_RESUME, 0);
        r.mustTap(Play.A_START, 0);
        r.mustTap(Play.A_SPEED, 4);
        r.run(5);
        n += look(r);
        for (int kind : p.tools(true)) {
            if (p.sim.budget < Plan.COST[kind]) continue;
            r.mustTap(Play.A_TOOL, kind);
            n += look(r);
            r.mustTap(Play.A_TOOL, kind);
        }
        Sim s = p.sim;
        float[] at = new float[2];
        for (int q = 0; q < s.squads; q++) {
            if (s.squadAlive[q] == 0 || s.squadRole[q] != Sim.ROLE_FIELD || s.squadCenter(q, at) == null) continue;
            p.view.cx = at[0];
            p.view.cy = at[1];
            p.view.zoom = 2;
            r.frame(1 / 60f);
            r.tapWorld(at[0], at[1]);
            n += look(r);
            if (!r.tap(Play.A_DONE, 0)) p.action(Play.A_DONE, 0);
            break;
        }
        for (int z = 0; z < s.zones; z++) {
            p.view.cx = s.zoneX[z];
            p.view.cy = s.zoneY[z];
            r.frame(1 / 60f);
            r.tapWorld(s.zoneX[z], s.zoneY[z]);
            n += look(r);
            if (!r.tap(Play.A_DONE, 0)) p.action(Play.A_DONE, 0);
        }
        r.mustTap(Play.A_MENU, 0);
        r.mustTap(Play.A_END, 0);
        n += look(r);
        r.mustTap(Play.A_CONFIRM_END, 0);
        n += look(r);
        if (far) {
            // a mission won: the debrief with what it unlocked
            Driver w = new Driver(r.w, r.h, r.pf.density);
            w.game.largeText = r.game.largeText;
            w.game.setInsets(r.game.ui.top, r.game.ui.bottom);
            w.settle();
            UiTests.go(w, "planning");
            Play wp = w.game.play;
            wp.plan.items.clear();
            wp.plan.items.addAll(new Bot(Bot.GOOD, wp.sc, wp.town).plan().items);
            w.mustTap(Play.A_START, 0);
            Bot bot = new Bot(Bot.GOOD, wp.sc, wp.town);
            while (wp.sim.outcome == Sim.RUNNING) {
                bot.act(wp.sim);
                wp.sim.step();
            }
            w.game.debrief(wp);
            w.settle();
            n += look(w);
            r.game.ui.problems.addAll(w.game.ui.problems);
            // the tour, every step
            DesktopPlatform pf = new DesktopPlatform(null);
            pf.setPref("tutorial", "");
            Driver t = new Driver(r.w, r.h, r.pf.density, pf);
            t.game.largeText = r.game.largeText;
            t.game.setInsets(r.game.ui.top, r.game.ui.bottom);
            t.settle();
            t.mustTap(Game.A_MISSIONS, 0);
            t.mustTap(Game.A_MISSION, 0);
            t.mustTap(Game.A_PLAN, 0);
            t.settle();
            n += look(t);
            t.mustTap(Tutorial.A_NEXT, 0);
            n += look(t);
            t.mustTap(Play.A_TOOL, Plan.POLICE);
            n += look(t);
            Play tp = t.game.play;
            float[] sp = t.spot(Plan.POLICE, tp.pzX + 220, tp.pzY);
            tp.view.cx = sp[0];
            tp.view.cy = sp[1];
            t.frame(1 / 60f);
            t.tapWorld(sp[0], sp[1]);
            n += look(t);
            t.mustTap(Play.A_START, 0);
            n += look(t);
            t.mustTap(Play.A_SPEED, 1);
            n += look(t);
            r.game.ui.problems.addAll(t.game.ui.problems);
        }
        return n;
    }

    /** For the record: everything the audit found on these screens (FrameBench prints it). */
    static List<String> problems(Driver r) {
        return new ArrayList<String>(r.game.ui.problems);
    }
}
