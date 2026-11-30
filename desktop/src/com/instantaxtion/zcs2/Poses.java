package com.instantaxtion.zcs2;

/** A count of what the people and the dead on the map are visibly doing (Ents.pose), for probes and tests. */
final class Poses {
    static final String[] NAMES = {"-", "freeze", "panic", "kneel", "aim", "hurt", "wave", "?", "idle", "twitch", "bang", "feed", "search", "alert"};

    private Poses() {
    }

    static int[] count(World w) {
        int[] n = new int[16];
        Ents e = w.e;
        for (int i = 0; i < e.top; i++) if (e.loc[i] == Ents.FREE) n[e.pose[i] & 15]++;
        return n;
    }

    static String census(World w) {
        int[] n = count(w);
        StringBuilder sb = new StringBuilder();
        for (int k = 1; k < NAMES.length; k++) if (n[k] > 0) sb.append(NAMES[k]).append(' ').append(n[k]).append("  ");
        return sb.toString();
    }
}
