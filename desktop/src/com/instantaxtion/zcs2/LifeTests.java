package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** 1.8's lifelike people and dead (content rule lifelike): what each promises, near the camera and away from it. */
final class LifeTests {
    private LifeTests() {
    }

    /** A quiet sandbox street with the camera over it (or not), and where. */
    static World street(boolean camera, float[] at) {
        // (the city's ordinary day off: only the people a test puts in the street, and the sectors' own)
        Tests.content().setRule("life", 0);
        World w = Tests.game(31, 768, "sandbox", 2);
        Tests.content().setRule("life", 1);
        Region.Settlement c = w.r.city();
        float[] p = w.r.openGroundNear(c.cx * 16f, c.cy * 16f, false);
        at[0] = p[0];
        at[1] = p[1];
        if (camera) Tests.camOver(w, p[0], p[1]);
        else Tests.camOver(w, p[0] + 5000, p[1] + 5000);
        // (the simulation takes the camera in once a second, as replays record it)
        Tests.play(w, 1.05f, false);
        return w;
    }

    static int civ(World w, float x, float y, String unit) {
        float[] p = w.r.openGroundNear(x, y, false);
        int i = w.spawnCiv(p[0], p[1], w.c.unit(unit));
        w.e.timer[i] = 120; // strolling, not on their way home yet
        return i;
    }

    /** Nobody else in the streets (the people of the city all indoors): only those a test puts there. */
    static void quiet(World w) {
        for (int i = 0; i < w.e.top; i++) if (w.e.loc[i] == Ents.FREE && w.e.kind[i] != Ents.ZOMBIE) w.e.remove(i);
    }

    static int walker(World w, float x, float y) {
        float[] p = w.r.openGroundNear(x, y, false);
        int z = w.spawnZombie(p[0], p[1], w.c.ztype("walker"));
        w.e.flags[z] |= Ents.F_PLACED;
        return z;
    }

    static float speed(World w, int i) {
        return (float) Math.sqrt(w.e.vx[i] * w.e.vx[i] + w.e.vy[i] * w.e.vy[i]);
    }

    /** Some of these people freeze at the sight (Traits.freezes), the rest run; true if any froze. */
    static int[] crowd(World w, float x, float y, int n) {
        int[] a = new int[n];
        for (int k = 0; k < n; k++) a[k] = civ(w, x + (k % 5) * 6, y + (k / 5) * 6, "civilian");
        return a;
    }

    static void define() {
        Tests.add("life: traits come from the uid, and the dead's gaits keep their pace", new Tests.T() {
            public void run() {
                int n = 200000, old = 0, frozen = 0;
                int[] gaits = new int[4];
                double pace = 0;
                for (int uid = 1; uid <= n; uid++) {
                    if (Traits.elderly(uid)) old++;
                    if (Traits.freezes(uid)) frozen++;
                    gaits[Traits.gait(uid)]++;
                    pace += Traits.gaitSpeed(uid);
                    Tests.check(Traits.gait(uid) == Traits.gait(uid), "a gait is the same every time");
                }
                Tests.check(Math.abs(old / (double) n - 1 / 12.0) < 0.01, "about one in twelve is old: " + old);
                Tests.check(Math.abs(frozen / (double) n - 1 / 6.0) < 0.01, "about one in six freezes: " + frozen);
                for (int g = 0; g < 4; g++) Tests.check(gaits[g] > n / 20, "every gait shows: " + java.util.Arrays.toString(gaits));
                Tests.check(Math.abs(pace / n - 1) < 0.03, "the gaits average the type's pace: " + pace / n);
            }
        });
        Tests.add("life: by the camera some freeze at the first sight of the dead, then run", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(true, at);
                int[] people = crowd(w, at[0], at[1], 25);
                float[] zp = Tests.packNear(w, at[0], at[1], 90);
                walker(w, zp[0], zp[1]);
                int froze = -1, ran = 0;
                for (int s = 0; s < 12; s++) {
                    w.step();
                    for (int i : people) {
                        if (w.e.loc[i] != Ents.FREE) continue;
                        if (w.e.pose[i] == Ents.PO_FREEZE && froze < 0) froze = i;
                        if (w.e.state[i] == CivAI.S_FLEE && w.e.pose[i] != Ents.PO_FREEZE) ran++;
                    }
                }
                Tests.check(froze >= 0, "someone froze");
                Tests.check(Traits.freezes(w.e.uid[froze]), "only those who would freeze do");
                Tests.check(speed(w, froze) < 8, "standing still when frozen: " + speed(w, froze));
                Tests.check(ran > 0, "the others ran");
                Tests.play(w, 4, true);
                Tests.check(w.e.loc[froze] != Ents.FREE || w.e.pose[froze] != Ents.PO_FREEZE, "and then they ran too");
                w.shutdown();
            }
        });
        Tests.add("life: far from the camera nobody freezes (the cheap rules)", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(false, at);
                int[] people = crowd(w, at[0], at[1], 25);
                float[] zp = Tests.packNear(w, at[0], at[1], 90);
                walker(w, zp[0], zp[1]);
                for (int s = 0; s < 40; s++) {
                    w.step();
                    for (int i : people) Tests.check(w.e.pose[i] == Ents.PO_NONE, "no poses away from the camera");
                }
                w.shutdown();
            }
        });
        Tests.add("life: panic is caught from someone running past", new Tests.T() {
            public void run() {
                for (int on = 0; on < 2; on++) {
                    Tests.content().setRule("lifelike", on);
                    float[] at = new float[2];
                    World w = street(true, at);
                    quiet(w);
                    // a runner who sees the dead (young, and not one to freeze), and someone strolling beside them who can't
                    int runner = civ(w, at[0], at[1], "civilian");
                    while (Traits.elderly(w.e.uid[runner]) || Traits.freezes(w.e.uid[runner])) {
                        w.e.remove(runner);
                        runner = civ(w, at[0], at[1], "civilian");
                    }
                    float[] away = Tests.packNear(w, w.e.x[runner], w.e.y[runner], 40);
                    int stroller = civ(w, away[0], away[1], "civilian");
                    float dx = w.e.x[runner] - w.e.x[stroller], dy = w.e.y[runner] - w.e.y[stroller], d = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
                    walker(w, w.e.x[runner] + dx / d * 135, w.e.y[runner] + dy / d * 135);
                    // (caught: running before any of the dead were in their sight)
                    boolean caught = false, ran = false;
                    for (int s = 0; s < 40 && !ran; s++) {
                        boolean saw = w.sp.nearestZombie(w.e, w.e.x[stroller], w.e.y[stroller], 150 * w.rules.fleeSight() + 20) >= 0;
                        w.step();
                        ran = w.e.loc[stroller] == Ents.FREE && (w.e.state[stroller] == CivAI.S_FLEE || w.e.state[stroller] == CivAI.S_SHELTER);
                        caught = ran && !saw;
                    }
                    Tests.content().setRule("lifelike", 1);
                    Tests.check(caught == (on == 1), on == 1 ? "the panic spread" : "with lifelike = 0 only sight sends people running");
                    w.shutdown();
                }
            }
        });
        Tests.add("life: the armed hold against one of the dead and run from many", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(true, at);
                int g = civ(w, at[0], at[1], "survivor");
                float[] zp = Tests.packNear(w, at[0], at[1], 60);
                walker(w, zp[0], zp[1]);
                boolean held = false;
                for (int s = 0; s < 10; s++) {
                    w.step();
                    if (w.e.pose[g] == Ents.PO_AIM) held = true;
                }
                Tests.check(held, "one of the dead: they stand and shoot");
                for (int k = 0; k < 6; k++) walker(w, zp[0] + (k % 3) * 5, zp[1] + (k / 3) * 5);
                boolean ran = false;
                for (int s = 0; s < 10; s++) {
                    w.step();
                    if (w.e.loc[g] == Ents.FREE && w.e.pose[g] == Ents.PO_PANIC) ran = true;
                }
                Tests.check(ran, "a crowd of them: they run");
                w.shutdown();
            }
        });
        Tests.add("life: the freshly risen lie twitching, then are quick for a while", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(true, at);
                int i = civ(w, at[0], at[1], "civilian");
                w.e.die(i, w.e.x[i], w.e.y[i], true);
                w.e.timer[i] = 0.05f;
                w.step();
                w.step();
                Tests.check(w.e.loc[i] == Ents.FREE && w.e.kind[i] == Ents.ZOMBIE, "it rose");
                float x0 = w.e.x[i], y0 = w.e.y[i];
                Tests.play(w, 1, false);
                Tests.check(w.e.pose[i] == Ents.PO_TWITCH, "twitching on the spot");
                Tests.check(Tests.dist(x0, y0, w.e.x[i], w.e.y[i]) < 1, "not going anywhere yet");
                Tests.play(w, 1, false);
                Tests.check(w.e.pose[i] != Ents.PO_TWITCH, "up after a moment");
                float fresh = w.undead.speedMul(i);
                Tests.check(Math.abs(fresh / Traits.gaitSpeed(w.e.uid[i]) - Undead.FRESH_SPEED) < 0.05f || w.undead.strain(i) != 0, "quick while fresh: " + fresh);
                // (saved and loaded, it is still fresh)
                World l = roundTrip(w);
                Tests.check(l.undead.bornAt[i] == w.undead.bornAt[i], "when it rose is saved");
                l.shutdown();
                Tests.play(w, Undead.FRESH_T, false);
                if (w.e.loc[i] == Ents.FREE && w.e.kind[i] == Ents.ZOMBIE)
                    Tests.check(w.undead.speedMul(i) < fresh, "and slower once it isn't");
                w.shutdown();
            }
        });
        Tests.add("life: the dead look for someone where they lost them", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(true, at);
                quiet(w);
                int i = civ(w, at[0], at[1], "civilian");
                w.e.flags[i] |= Ents.F_PLACED;
                float[] zp = Tests.packNear(w, at[0], at[1], 70);
                int z = walker(w, zp[0], zp[1]);
                for (int s = 0; s < 30 && w.e.target[z] != i; s++) w.step();
                Tests.check(w.e.target[z] == i, "it saw them");
                float lx = w.e.x[i], ly = w.e.y[i];
                // they get clean away (a street off, out of sight and hearing), alive
                float[] far = Tests.packNear(w, lx, ly, 420);
                w.e.x[i] = far[0];
                w.e.y[i] = far[1];
                w.e.state[i] = CivAI.S_PLAYER; // (standing there: never walking back)
                w.playerEnt = i;
                boolean looked = false;
                for (int s = 0; s < 20 * 8 && !looked; s++) {
                    w.step();
                    looked = w.e.pose[z] == Ents.PO_SEARCH;
                }
                Tests.check(looked, "it stood looking about");
                Tests.check(Tests.dist(lx, ly, w.e.x[z], w.e.y[z]) < 40, "where it saw them last");
                w.shutdown();
            }
        });
        Tests.add("life: by the camera some stop to help someone bitten, kneeling by them", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(true, at);
                quiet(w);
                int hurt = civ(w, at[0], at[1], "civilian");
                w.e.flags[hurt] |= Ents.F_INFECTED;
                w.e.infT[hurt] = 600;
                float[] p = Tests.packNear(w, at[0], at[1], 30);
                int helper = civ(w, p[0], p[1], "civilian");
                while (!Traits.helps(w.e.uid[helper]) || Traits.elderly(w.e.uid[helper])) {
                    w.e.remove(helper);
                    helper = civ(w, p[0], p[1], "civilian");
                }
                boolean knelt = false, clutching = false;
                for (int s = 0; s < 20 * 6 && !knelt; s++) {
                    w.step();
                    knelt = w.e.pose[helper] == Ents.PO_KNEEL;
                    clutching |= w.e.pose[hurt] == Ents.PO_HURT;
                }
                Tests.check(knelt, "the helper knelt by them");
                Tests.check(clutching, "the bitten one holds the bite");
                Tests.check(Tests.dist(w.e.x[helper], w.e.y[helper], w.e.x[hurt], w.e.y[hurt]) < 12, "right beside them");
                w.shutdown();
            }
        });
        Tests.add("life: idle dead by the camera mill about, standing some of the time", new Tests.T() {
            public void run() {
                float[] at = new float[2];
                World w = street(true, at);
                quiet(w);
                int[] zs = new int[20];
                for (int k = 0; k < zs.length; k++) zs[k] = walker(w, at[0] + (k % 5) * 12, at[1] + (k / 5) * 12);
                int idle = 0, moving = 0;
                for (int s = 0; s < 20 * 20; s++) {
                    w.step();
                    if (s % 20 != 0) continue;
                    for (int z : zs) {
                        if (w.e.loc[z] != Ents.FREE) continue;
                        if (w.e.pose[z] == Ents.PO_IDLE) idle++;
                        else if (speed(w, z) > 2) moving++;
                    }
                }
                Tests.check(idle > 0 && moving > 0, "some standing, some shuffling: idle " + idle + ", moving " + moving);
                w.shutdown();
            }
        });
    }

    static World roundTrip(World w) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            SaveIO.save(w, bo);
            return SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
