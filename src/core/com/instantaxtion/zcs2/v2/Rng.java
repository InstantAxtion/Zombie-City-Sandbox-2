package com.instantaxtion.zcs2.v2;

/**
 * The simulation's random numbers: a SplitMix64 generator. Its whole state is one long, saved with the game, so a
 * game started from the same inputs gives the same numbers on any JVM or phone.
 */
public final class Rng {
    public long state;

    public Rng(long seed) {
        state = seed;
    }

    public long nextLong() {
        long z = (state += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 0 to n - 1. */
    public int nextInt(int n) {
        return (int) ((nextLong() >>> 33) % n);
    }

    /** 0 (inclusive) to 1 (exclusive). */
    public float nextFloat() {
        return (nextLong() >>> 40) * (1f / (1 << 24));
    }

    public boolean chance(float p) {
        return nextFloat() < p;
    }

    /** -1 to 1. */
    public float signed() {
        return nextFloat() * 2 - 1;
    }
}
