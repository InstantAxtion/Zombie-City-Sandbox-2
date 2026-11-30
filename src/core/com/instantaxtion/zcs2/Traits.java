package com.instantaxtion.zcs2;

/**
 * Who someone is, beyond their type: worked out from their uid alone, so it costs nothing to store, never changes,
 * and is the same in the simulation, the picture and a loaded save.
 *   The living: some are old (slower, stooped), some freeze for a moment when they first see the dead.
 *   The dead: a gait each (most walk, some limp, some lope, a few drag themselves), with its pace.
 */
final class Traits {
    static final int G_WALK = 0, G_LIMP = 1, G_LOPE = 2, G_DRAG = 3;
    /** Each gait's pace (the mix averages about 1, so the outbreak's pace stays where it was). */
    private static final float[] GAIT_SPEED = {1.03f, 0.82f, 1.3f, 0.68f};

    private Traits() {
    }

    private static int h(int uid, int salt) {
        int x = uid * 0x9E3779B1 + salt * 0x85EBCA6B;
        x ^= x >>> 15;
        x *= 0x2C1B3C6D;
        x ^= x >>> 12;
        return x & 0x7FFFFFFF;
    }

    /** One in twelve of the people is old: slower on their feet, stooped. */
    static boolean elderly(int uid) {
        return h(uid, 1) % 12 == 0;
    }

    /** About one in six freezes when they first see the dead (close to the camera only: see CivAI). */
    static boolean freezes(int uid) {
        return h(uid, 2) % 6 == 0;
    }

    /** How long, 0.8 to 2.4 s. */
    static float freezeTime(int uid) {
        return 0.8f + (h(uid, 3) % 1000) * 0.0016f;
    }

    /** One in three stops to help someone bitten (close to the camera only: see CivAI). */
    static boolean helps(int uid) {
        return h(uid, 5) % 3 == 0;
    }

    /** One of the dead's gait: 60% walk, 20% limp, 12% lope, 8% drag. */
    static int gait(int uid) {
        int k = h(uid, 4) % 100;
        return k < 60 ? G_WALK : k < 80 ? G_LIMP : k < 92 ? G_LOPE : G_DRAG;
    }

    static float gaitSpeed(int uid) {
        return GAIT_SPEED[gait(uid)];
    }
}
