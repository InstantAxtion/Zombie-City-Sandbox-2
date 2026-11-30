package com.instantaxtion.zcs2.v2;

/**
 * Every sound in the game, synthesised in code when the game starts: no sound files. Each is made from noise,
 * oscillators, envelopes and simple filters, into 16-bit mono PCM at {@link Mixer#RATE}. Loops (the ambience beds and
 * the engines) are cross-faded end into start so they repeat without a click. The noise comes from a generator of its
 * own with a fixed seed, so the sounds are the same on every start (and the game's own generator is never touched).
 */
public final class Sfx {
    private Sfx() {
    }

    public static final int SHOT_POLICE = 0, SHOT_ARMY = 1, SHOT_SNIPER = 2, GROAN1 = 3, GROAN2 = 4, GROAN3 = 5,
            SCREAM1 = 6, SCREAM2 = 7, SIREN = 8, TAP = 9, THUD = 10, MONEY = 11, CHIME = 12, ENGINE_BUS = 13,
            ENGINE_TRUCK = 14, WIN = 15, LOSE = 16, AMB_CALM = 17, AMB_TENSE = 18, BREACH = 19, LOST = 20, STAR = 21,
            RADIO = 22, CRASH = 23, TICK = 24, COUNT = 25;
    /** Names (for tests and the bench). */
    public static final String[] NAME = {"shot-police", "shot-army", "shot-sniper", "groan-1", "groan-2", "groan-3",
            "scream-1", "scream-2", "siren", "tap", "thud", "money", "chime", "engine-bus", "engine-truck", "win", "lose",
            "ambience-calm", "ambience-tense", "breach", "unit-lost", "star", "radio", "crash", "tick"};
    /** Which are ambience (the ambience slider), the rest are effects. */
    public static boolean ambience(int id) {
        return id == AMB_CALM || id == AMB_TENSE;
    }

    /** Which loop. */
    public static boolean loops(int id) {
        return id == AMB_CALM || id == AMB_TENSE || id == ENGINE_BUS || id == ENGINE_TRUCK;
    }

    private static final int R = Mixer.RATE;
    private static final float TAU = (float) (Math.PI * 2);
    private static long seed;

    /** Makes them all (about 40 s of sound: well under a second on a phone, done off the UI thread). */
    public static short[][] buildAll() {
        short[][] out = new short[COUNT][];
        for (int k = 0; k < COUNT; k++) out[k] = build(k);
        return out;
    }

    public static short[] build(int id) {
        seed = 0x5DEECE66DL ^ (id * 0x9E3779B97F4A7C15L);
        switch (id) {
            case SHOT_POLICE: return pcm(shotPolice(), 0.62f);
            case SHOT_ARMY: return pcm(shotArmy(), 0.72f);
            case SHOT_SNIPER: return pcm(shotSniper(), 0.85f);
            case GROAN1: return pcm(groan(88, 1.15f, 0), 0.62f);
            case GROAN2: return pcm(groan(104, 1.35f, 1), 0.6f);
            case GROAN3: return pcm(groan(74, 0.95f, 2), 0.64f);
            case SCREAM1: return pcm(scream(820, 0.8f), 0.42f);
            case SCREAM2: return pcm(scream(690, 0.68f), 0.4f);
            case SIREN: return pcm(siren(), 0.42f);
            case TAP: return pcm(tap(), 0.3f);
            case THUD: return pcm(thud(), 0.7f);
            case MONEY: return pcm(money(), 0.34f);
            case CHIME: return pcm(chime(), 0.5f);
            case ENGINE_BUS: return pcm(loop(engine(40, 0.25f), (int) (0.1f * R)), 0.5f);
            case ENGINE_TRUCK: return pcm(loop(engine(55, 0.55f), (int) (0.1f * R)), 0.5f);
            case WIN: return pcm(win(), 0.55f);
            case LOSE: return pcm(lose(), 0.55f);
            case AMB_CALM: return pcm(loop(ambCalm(), R), 0.42f);
            case AMB_TENSE: return pcm(loop(ambTense(), R), 0.5f);
            case BREACH: return pcm(breach(), 0.4f);
            case LOST: return pcm(lost(), 0.45f);
            case STAR: return pcm(star(), 0.45f);
            case RADIO: return pcm(radio(), 0.3f);
            case CRASH: return pcm(crash(), 0.55f);
            default: return pcm(tick(), 0.16f);
        }
    }

    // ------------------------------------------------------------------ building blocks

    private static float noise() {
        seed = seed * 6364136223846793005L + 1442695040888963407L;
        return ((int) (seed >>> 33) & 0xFFFFFF) / (float) 0x800000 - 1;
    }

    private static float[] buf(float seconds) {
        return new float[(int) (seconds * R)];
    }

    private static float t(int i) {
        return i / (float) R;
    }

    /** A one-pole low-pass coefficient for a cutoff. */
    private static float lp(float hz) {
        return 1 - (float) Math.exp(-TAU * hz / R);
    }

    private static float sin(float phase) {
        return (float) Math.sin(phase);
    }

    /** A rising-then-falling envelope: attack seconds, then exponential decay with time constant tau. */
    private static float ad(float t, float attack, float tau) {
        if (t < attack) return t / attack;
        return (float) Math.exp(-(t - attack) / tau);
    }

    /** Fades the ends so nothing clicks. */
    private static float edge(float t, float len, float in, float out) {
        float a = in <= 0 ? 1 : Math.min(1, t / in);
        float b = out <= 0 ? 1 : Math.min(1, (len - t) / out);
        return Math.max(0, Math.min(a, b));
    }

    /** A state-variable filter: returns the band-pass (state kept in s[0] low, s[1] band). */
    private static float svfBand(float[] s, float in, float hz, float q) {
        float f = 2 * (float) Math.sin(Math.PI * Math.min(hz, R / 6f) / R);
        float hi = in - s[0] - s[1] / q;
        s[1] += f * hi;
        s[0] += f * s[1];
        return s[1];
    }

    /** A bell-like tone with inharmonic partials. */
    private static float bell(float t, float f, float tau) {
        if (t < 0) return 0;
        float e = (float) Math.exp(-t / tau) * Math.min(1, t * 400);
        return e * (sin(TAU * f * t) + 0.45f * sin(TAU * f * 2.76f * t) * (float) Math.exp(-t / (tau * 0.4f))
                + 0.18f * sin(TAU * f * 5.4f * t) * (float) Math.exp(-t / (tau * 0.2f)));
    }

    /** An echo: the sound again, quieter, after a delay. */
    private static void echo(float[] a, float delay, float gain) {
        int d = (int) (delay * R);
        for (int i = a.length - 1; i >= d; i--) a[i] += a[i - d] * gain;
    }

    /** Cross-fades the last xf samples into the first ones: a buffer len - xf long that loops without a seam. */
    private static float[] loop(float[] a, int xf) {
        int n = a.length - xf;
        float[] o = new float[n];
        System.arraycopy(a, 0, o, 0, n);
        for (int i = 0; i < xf; i++) {
            float w = i / (float) xf;
            float wi = (float) Math.sqrt(w), wo = (float) Math.sqrt(1 - w);
            o[i] = a[i] * wi + a[n + i] * wo;
        }
        return o;
    }

    /** Normalised to a peak of {@code level}, then to 16 bits. */
    private static short[] pcm(float[] a, float level) {
        float peak = 1e-6f;
        for (float v : a) peak = Math.max(peak, Math.abs(v));
        float k = level / peak * 32767;
        short[] o = new short[a.length];
        for (int i = 0; i < a.length; i++) o[i] = (short) Math.max(-32767, Math.min(32767, Math.round(a[i] * k)));
        return o;
    }

    // ------------------------------------------------------------------ gunfire

    /** A pistol: a short bright crack, a small body and a little room. */
    private static float[] shotPolice() {
        float[] a = buf(0.36f);
        float lo = 0, room = 0, ph = 0, kc = lp(4200), kr = lp(900);
        for (int i = 0; i < a.length; i++) {
            float t = t(i), n = noise();
            lo += kc * (n - lo);
            room += kr * (n - room);
            float f = 70 + 160 * (float) Math.exp(-t / 0.012f);
            ph += TAU * f / R;
            a[i] = lo * (float) Math.exp(-t / 0.011f) * 1.1f + sin(ph) * ad(t, 0.001f, 0.03f) * 0.8f
                    + room * ad(t, 0.004f, 0.08f) * 0.9f;
        }
        echo(a, 0.045f, 0.18f);
        return a;
    }

    /** A rifle: a sharper crack, a deeper body and a slap back off the buildings. */
    private static float[] shotArmy() {
        float[] a = buf(0.55f);
        float lo = 0, mid = 0, room = 0, ph = 0, k1 = lp(1200), k2 = lp(2600), k3 = lp(600);
        for (int i = 0; i < a.length; i++) {
            float t = t(i), n = noise();
            lo += k1 * (n - lo);
            mid += k2 * (n - mid);
            room += k3 * (n - room);
            float f = 52 + 120 * (float) Math.exp(-t / 0.02f);
            ph += TAU * f / R;
            a[i] = (n - lo) * (float) Math.exp(-t / 0.005f) * 1.2f + mid * (float) Math.exp(-t / 0.022f)
                    + sin(ph) * ad(t, 0.001f, 0.05f) + room * ad(t, 0.006f, 0.14f) * 1.4f;
        }
        echo(a, 0.06f, 0.28f);
        echo(a, 0.13f, 0.12f);
        return a;
    }

    /** A sniper's rifle: a hard crack and a long roll off the town. */
    private static float[] shotSniper() {
        float[] a = buf(1.7f);
        float lo = 0, room = 0, ph = 0, k1 = lp(1500), k3 = lp(380);
        for (int i = 0; i < a.length; i++) {
            float t = t(i), n = noise();
            lo += k1 * (n - lo);
            room += k3 * (n - room);
            float f = 38 + 70 * (float) Math.exp(-t / 0.05f);
            ph += TAU * f / R;
            float roll = 0.7f + 0.3f * sin(TAU * 3.1f * t);
            a[i] = (n - lo) * (float) Math.exp(-t / 0.004f) * 1.3f + lo * (float) Math.exp(-t / 0.03f) * 0.8f
                    + sin(ph) * ad(t, 0.002f, 0.12f) * 1.1f + room * ad(t, 0.01f, 0.45f) * 2.2f * roll;
        }
        echo(a, 0.19f, 0.3f);
        echo(a, 0.41f, 0.16f);
        for (int i = 0; i < a.length; i++) a[i] *= edge(t(i), a.length / (float) R, 0, 0.3f);
        return a;
    }

    // ------------------------------------------------------------------ the dead and the living

    /** A groan: a low buzzing voice through two moving formants, with breath. */
    private static float[] groan(float f0, float len, int v) {
        float[] a = buf(len);
        float[] s1 = new float[2], s2 = new float[2], s3 = new float[2];
        float ph = 0, br = 0, kb = lp(1200), jit = 0;
        float drift = v == 1 ? 0.18f : 0.1f, wob = 0.7f + v * 0.35f;
        for (int i = 0; i < a.length; i++) {
            float t = t(i), u = t / len;
            if ((i & 63) == 0) jit = jit * 0.7f + noise() * 0.3f;
            float f = f0 * (1 + 0.12f * sin(TAU * wob * t + v) - drift * u + 0.025f * sin(TAU * 5.3f * t) + 0.03f * jit);
            ph += f / R;
            ph -= (float) Math.floor(ph);
            float saw = 2 * ph - 1;
            br += kb * (noise() - br);
            float src = saw * 0.8f + br * 0.6f;
            float fA = 420 + 120 * sin(TAU * 0.6f * t + v), fB = 980 - 380 * u + (v == 2 ? -120 : 0);
            float o = svfBand(s1, src, fA, 4) * 1.0f + svfBand(s2, src, fB, 6) * 0.55f + svfBand(s3, src, 220, 2) * 0.5f;
            float env = edge(t, len, 0.22f, 0.4f) * (0.8f + 0.2f * sin(TAU * 2.2f * t + v));
            a[i] = o * env;
        }
        return a;
    }

    /** A scream: a high voice that jumps up, wavers and falls away. */
    private static float[] scream(float f0, float len) {
        float[] a = buf(len);
        float[] s1 = new float[2], s2 = new float[2];
        float ph = 0, ph2 = 0, lo = 0, k = lp(4200);
        for (int i = 0; i < a.length; i++) {
            float t = t(i), u = t / len;
            float rise = t < 0.09f ? 0.62f + 0.48f * t / 0.09f : 1.1f - 0.3f * Math.max(0, u - 0.4f) / 0.6f;
            float f = f0 * rise * (1 + 0.04f * sin(TAU * 7.2f * t) + 0.02f * noise());
            ph += f / R;
            ph -= (float) Math.floor(ph);
            ph2 += TAU * f / R;
            float src = (2 * ph - 1) * 0.45f + sin(ph2) * 0.6f + noise() * 0.12f;
            float o = svfBand(s1, src, 1150, 3) + svfBand(s2, src, 2600, 5) * 0.6f + src * 0.15f;
            lo += k * (o - lo);
            a[i] = lo * edge(t, len, 0.025f, 0.3f);
        }
        return a;
    }

    // ------------------------------------------------------------------ the town

    /** The civil defence siren: a slow wail up and down, a long way off. */
    private static float[] siren() {
        float len = 6.5f;
        float[] a = buf(len);
        float ph = 0, lo = 0, k = lp(2400);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            float f = 560 + 480 * (0.5f - 0.5f * (float) Math.cos(TAU * t / 3.2f));
            ph += TAU * f / R;
            float tone = (float) Math.tanh(2.5f * sin(ph)) + 0.3f * sin(2 * ph);
            lo += k * (tone - lo);
            a[i] = lo * edge(t, len, 0.5f, 1.8f);
        }
        echo(a, 0.14f, 0.35f);
        echo(a, 0.31f, 0.18f);
        return a;
    }

    /** An engine idling and pulling: harmonics of the firing rate and a rumble (made to loop). */
    private static float[] engine(float f0, float rough) {
        float len = 1.0f + 0.1f; // a second, plus the cross-fade
        float[] a = buf(len);
        float lo = 0, rum = 0, k = lp(380), kr = lp(160);
        for (int i = 0; i < a.length; i++) {
            float t = t(i), ph = TAU * f0 * t;
            float h = sin(ph) + 0.6f * sin(2 * ph + 0.4f) + 0.35f * sin(3 * ph + 1.1f) + 0.2f * sin(4 * ph);
            float pulse = 0.65f + 0.35f * sin(ph / 2) * sin(ph / 2);
            rum += kr * (noise() - rum);
            float x = h * pulse + rum * (2.5f + rough * 4) * (0.6f + 0.4f * pulse);
            lo += k * (x - lo);
            a[i] = lo;
        }
        return a;
    }

    private static float[] tap() {
        float[] a = buf(0.06f);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            a[i] = sin(TAU * 1500 * t) * (float) Math.exp(-t / 0.012f) + noise() * (float) Math.exp(-t / 0.0015f) * 0.35f;
        }
        return a;
    }

    /** Something heavy set down. */
    private static float[] thud() {
        float[] a = buf(0.32f);
        float lo = 0, k = lp(320), ph = 0;
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            lo += k * (noise() - lo);
            float f = 44 + 80 * (float) Math.exp(-t / 0.03f);
            ph += TAU * f / R;
            a[i] = sin(ph) * ad(t, 0.002f, 0.07f) + lo * ad(t, 0.001f, 0.04f) * 2.2f
                    + noise() * (float) Math.exp(-t / 0.002f) * 0.2f;
        }
        return a;
    }

    /** Money spent: two quick bright notes. */
    private static float[] money() {
        float[] a = buf(0.5f);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            a[i] = bell(t, 1568, 0.1f) * 0.8f + bell(t - 0.075f, 2093, 0.14f);
        }
        return a;
    }

    /** A warning: two falling bell notes over a low hum. */
    private static float[] chime() {
        float len = 1.5f;
        float[] a = buf(len);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            a[i] = bell(t, 880, 0.32f) + bell(t - 0.24f, 659.3f, 0.42f) * 1.1f
                    + 0.25f * sin(TAU * 110 * t) * edge(t, len, 0.15f, 0.8f);
        }
        return a;
    }

    /** An infected person got out: two low buzzes. */
    private static float[] breach() {
        float[] a = buf(0.9f);
        float lo = 0, k = lp(1400);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            boolean on = t < 0.26f || (t > 0.38f && t < 0.64f);
            float tt = t < 0.32f ? t : t - 0.38f;
            float x = (float) Math.tanh(3 * sin(TAU * 185 * t)) + 0.6f * (float) Math.tanh(3 * sin(TAU * 277 * t));
            lo += k * (x - lo);
            a[i] = on ? lo * edge(tt, 0.26f, 0.01f, 0.04f) : 0;
        }
        return a;
    }

    /** A unit lost: a burst of radio static, then a falling tone. */
    private static float[] lost() {
        float len = 1.05f;
        float[] a = buf(len);
        float[] s = new float[2];
        float ph = 0, lo = 0, k = lp(1800);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            float stat = svfBand(s, noise(), 1700, 2) * (t < 0.22f ? edge(t, 0.22f, 0.005f, 0.05f) : 0);
            float f = 440 * (float) Math.pow(0.5, Math.max(0, t - 0.25f) / 0.7f);
            ph += TAU * f / R;
            float tone = (sin(ph) + 0.3f * sin(3 * ph)) * (t > 0.25f ? edge(t - 0.25f, len - 0.25f, 0.02f, 0.4f) : 0);
            lo += k * (tone - lo);
            a[i] = stat * 1.6f + lo;
        }
        return a;
    }

    /** A radio call: a squelch and two short beeps. */
    private static float[] radio() {
        float len = 0.36f;
        float[] a = buf(len);
        float[] s = new float[2];
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            float sq = svfBand(s, noise(), 2100, 1.5f) * (t < 0.1f ? edge(t, 0.1f, 0.003f, 0.03f) : 0);
            float beep = (t > 0.12f && t < 0.19f) || (t > 0.23f && t < 0.3f) ? sin(TAU * 1250 * t) * 0.5f : 0;
            a[i] = sq * 2 + beep * edge(t, len, 0, 0.05f);
        }
        return a;
    }

    /** A barrier coming down: a clatter of parts and a thump. */
    private static float[] crash() {
        float len = 0.8f;
        float[] a = buf(len);
        float lo = 0, k = lp(1700), ph = 0;
        float[] at = {0, 0.04f, 0.09f, 0.16f, 0.22f, 0.33f, 0.45f};
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            lo += k * (noise() - lo);
            float hits = 0;
            for (int h = 0; h < at.length; h++) if (t >= at[h]) hits += (float) Math.exp(-(t - at[h]) / 0.03f) / (1 + h * 0.5f);
            ph += TAU * (50 + 60 * (float) Math.exp(-t / 0.04f)) / R;
            a[i] = lo * hits * 1.6f + sin(ph) * ad(t, 0.002f, 0.09f);
        }
        return a;
    }

    /** A star in the debrief (played higher for each one). */
    private static float[] star() {
        float[] a = buf(0.8f);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            a[i] = bell(t, 1046.5f, 0.3f) + bell(t - 0.03f, 2093, 0.12f) * 0.5f + bell(t - 0.05f, 3136, 0.06f) * 0.3f;
        }
        return a;
    }

    private static float[] tick() {
        float[] a = buf(0.03f);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            a[i] = sin(TAU * 2400 * t) * (float) Math.exp(-t / 0.005f);
        }
        return a;
    }

    // ------------------------------------------------------------------ stingers

    private static float pluck(float t, float f) {
        if (t < 0) return 0;
        float e = (float) Math.exp(-t / 0.5f) * Math.min(1, t * 300);
        return e * (sin(TAU * f * t) + 0.35f * sin(TAU * 2 * f * t) * (float) Math.exp(-t / 0.2f));
    }

    /** Won: a rising major arpeggio over a warm chord. */
    private static float[] win() {
        float len = 2.6f;
        float[] a = buf(len);
        float[] notes = {523.25f, 659.25f, 783.99f, 1046.5f};
        float[] chord = {261.63f, 329.63f, 392.0f, 523.25f};
        float lo = 0, k = lp(1500);
        float[] ph = new float[4];
        for (int i = 0; i < a.length; i++) {
            float t = t(i), x = 0;
            for (int n = 0; n < 4; n++) x += pluck(t - n * 0.12f, notes[n]) * (n == 3 ? 1.2f : 0.9f);
            float pad = 0;
            for (int n = 0; n < 4; n++) {
                ph[n] += chord[n] * (1 + 0.002f * n) / R;
                ph[n] -= (float) Math.floor(ph[n]);
                pad += 2 * ph[n] - 1;
            }
            lo += k * (pad - lo);
            x += lo * 0.35f * edge(t - 0.35f, len - 0.35f, 0.5f, 1.2f) * (t > 0.35f ? 1 : 0);
            a[i] = x * edge(t, len, 0, 0.3f);
        }
        return a;
    }

    /** Lost: three falling minor notes over a dark drone. */
    private static float[] lose() {
        float len = 3.0f;
        float[] a = buf(len);
        float[] notes = {440, 349.23f, 293.66f};
        float lo = 0, k = lp(700);
        for (int i = 0; i < a.length; i++) {
            float t = t(i), x = 0;
            for (int n = 0; n < 3; n++) x += pluck(t - n * 0.38f, notes[n]) * 0.8f;
            float drone = sin(TAU * 73.42f * t) + 0.6f * sin(TAU * 110 * t + 0.3f) + 0.4f * sin(TAU * 146.8f * t);
            drone *= 0.75f + 0.25f * sin(TAU * 1.5f * t);
            lo += k * (drone - lo);
            x += lo * 0.5f * edge(t, len, 0.6f, 1.2f);
            a[i] = x * edge(t, len, 0, 0.4f);
        }
        return a;
    }

    // ------------------------------------------------------------------ ambience

    /** The town holding its breath: a soft wind and a low open fifth (8 s, looped). */
    private static float[] ambCalm() {
        float len = 8 + 1;
        float[] a = buf(len);
        float w = 0, w2 = 0;
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            float cut = 260 + 200 * sin(TAU * t / 8f) + 90 * sin(TAU * t / 2.7f + 1);
            float k = lp(cut);
            w += k * (noise() - w);
            w2 += lp(90) * (w - w2);
            float gust = 0.55f + 0.45f * sin(TAU * t / 8f + 2) * sin(TAU * t / 8f + 2);
            float pad = sin(TAU * 55 * t) * 0.5f + sin(TAU * 55.25f * t) * 0.35f + sin(TAU * 82.4f * t) * 0.3f
                    + sin(TAU * 164.8f * t) * 0.06f * (0.5f + 0.5f * sin(TAU * t / 4f));
            a[i] = (w - w2 * 0.5f) * 2.4f * gust + pad * 0.35f;
        }
        return a;
    }

    /** The outbreak: a slow heartbeat, a rumble and a high, uneasy cluster (8 s, looped). */
    private static float[] ambTense() {
        float len = 8 + 1;
        float[] a = buf(len);
        float rum = 0, kr = lp(120);
        for (int i = 0; i < a.length; i++) {
            float t = t(i);
            // a heartbeat every 0.8 s: lub, then dub
            float b = t % 0.8f, beat = 0;
            if (b < 0.12f) beat = sin(TAU * 52 * b) * (float) Math.exp(-b / 0.035f);
            else if (b >= 0.2f && b < 0.32f) beat = 0.7f * sin(TAU * 46 * (b - 0.2f)) * (float) Math.exp(-(b - 0.2f) / 0.04f);
            rum += kr * (noise() - rum);
            float swell = 0.5f + 0.5f * sin(TAU * t / 8f - 1.2f);
            float cluster = (sin(TAU * 466.2f * t) + sin(TAU * 493.9f * t) * 0.8f + sin(TAU * 698.5f * t) * 0.4f)
                    * (0.6f + 0.4f * sin(TAU * 5.5f * t)) * swell;
            float low = sin(TAU * 61.7f * t) * (0.7f + 0.3f * sin(TAU * t / 2f));
            a[i] = beat * 1.6f + rum * 3.5f + cluster * 0.07f + low * 0.3f;
        }
        return a;
    }
}
