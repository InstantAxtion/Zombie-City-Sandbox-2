package com.instantaxtion.zcs2;

/**
 * The frame-time watchdog: on a phone that can't keep up, the game's detail comes down a step at a time instead of
 * the frames getting ever slower. It watches the time between frames while a game is on the screen; when they stay
 * slow (a smoothed frame time over {@link #SLOW_MS} for {@link #HOLD_S} seconds running) it moves to the next level:
 *
 * <ol>
 *   <li>effects low (fewer particles, smoke and sparks);</li>
 *   <li>buildings flat (no leaning 3D) and at most 40,000 people in detail;</li>
 *   <li>at most 20,000 people in detail.</li>
 * </ol>
 *
 * The levels are never saved: the next start begins with the player's own settings. Settings' "Auto detail" turns
 * the watchdog off (and puts the detail back). It is fed the same frame times the game runs on, so the desktop
 * tests, which hand the game fixed times, never trip it.
 */
final class FrameWatch {
    /** A smoothed frame time over this is slow: under 20 frames a second. */
    static final float SLOW_MS = 50;
    /** How long frames must stay slow before the next level. */
    static final float HOLD_S = 8;
    static final int MAX_LEVEL = 3;

    /** The level of reduced detail reached (0 none). */
    int level;
    /** The smoothed frame time, ms. */
    float avgMs;
    private float slowFor;
    /** Frames to let pass first (the first frames of a game paint its pictures and are slow on any phone). */
    private int settle = 90;

    /** Forgets what it saw (a new game, back from the background); the level reached stays. */
    void reset() {
        avgMs = 0;
        slowFor = 0;
        settle = 90;
    }

    /**
     * A frame of dt seconds was drawn while a game was being played. Returns true when the level just went up (the
     * caller applies it and says so).
     */
    boolean frame(float dt) {
        if (dt <= 0 || dt > 1) return false; // (a pause or a hitch from outside the game: not a frame time)
        if (settle > 0) {
            settle--;
            return false;
        }
        float ms = dt * 1000;
        avgMs = avgMs <= 0 ? ms : avgMs + (ms - avgMs) * 0.05f;
        if (avgMs > SLOW_MS) slowFor += dt;
        else slowFor = Math.max(0, slowFor - dt * 2);
        if (slowFor >= HOLD_S && level < MAX_LEVEL) {
            level++;
            slowFor = 0;
            avgMs = 0;
            settle = 60;
            return true;
        }
        return false;
    }

    /** The effects level to draw with, given the player's. */
    int effects(int chosen) {
        return level >= 1 ? 0 : chosen;
    }

    boolean lean3d(boolean chosen) {
        return level < 2 && chosen;
    }

    int maxIndividuals(int chosen) {
        return level >= 3 ? Math.min(chosen, 20000) : level >= 2 ? Math.min(chosen, 40000) : chosen;
    }

    /** What the player is told when the level goes up. */
    String says() {
        switch (level) {
            case 1: return "The phone is struggling: effects lowered (Settings: Auto detail)";
            case 2: return "Still slow: flat buildings and fewer people in detail (Settings: Auto detail)";
            default: return "Still slow: 20,000 people in detail at most (Settings: Auto detail)";
        }
    }
}
