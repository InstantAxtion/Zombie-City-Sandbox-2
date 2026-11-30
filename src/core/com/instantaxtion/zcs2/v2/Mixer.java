package com.instantaxtion.zcs2.v2;

/**
 * A small software mixer: up to {@link #VOICES} sounds at once, each with its own gain, pan and pitch, mixed into
 * 16-bit stereo for the phone's audio output (Android's AudioTrack, or the desktop's sound line). The game thread
 * starts and changes voices; the audio thread calls {@link #render}. Both lock the mixer for a moment; rendering
 * allocates nothing.
 *
 * Voices belong to groups (gunfire, groans, screams, the interface, the rest, loops), each with a cap: a new sound in
 * a full group takes the place of the oldest one in it, so a firefight never drowns out everything else.
 */
public final class Mixer {
    public static final int RATE = 22050, VOICES = 24;
    public static final int G_SHOT = 0, G_GROAN = 1, G_SCREAM = 2, G_UI = 3, G_MISC = 4, G_LOOP = 5, GROUPS = 6;
    static final int[] CAP = {6, 3, 2, 3, 6, 6};

    private short[][] bank;
    private final int[] vSnd = new int[VOICES], vGroup = new int[VOICES], vGen = new int[VOICES];
    private final long[] vStart = new long[VOICES];
    private final float[] vPos = new float[VOICES], vStep = new float[VOICES], vL = new float[VOICES], vR = new float[VOICES],
            vTL = new float[VOICES], vTR = new float[VOICES];
    private final boolean[] vLoop = new boolean[VOICES], vStopping = new boolean[VOICES];
    private long started;
    private float[] mix = new float[4096];
    /** Volumes (0..1): everything, the effects and the ambience; and mute. */
    private float master = 0.8f, effects = 0.9f, ambience = 0.6f;
    private boolean muted;
    /** Voices started, and refused for want of a free one (tests). */
    public int played, renders;

    public Mixer() {
        for (int v = 0; v < VOICES; v++) vSnd[v] = -1;
    }

    /** The sounds, once made ({@link Sfx#buildAll}); until then nothing plays. */
    public synchronized void setBank(short[][] b) {
        bank = b;
    }

    public synchronized boolean ready() {
        return bank != null;
    }

    public synchronized void volumes(float master, float effects, float ambience, boolean muted) {
        this.master = master;
        this.effects = effects;
        this.ambience = ambience;
        this.muted = muted;
    }

    private float cat(int snd) {
        if (muted) return 0;
        return master * (Sfx.ambience(snd) ? ambience : effects);
    }

    /**
     * Starts a sound: gain 0..1, pan -1 (left) to 1 (right), rate 1 = as made. Returns a handle (for loops: to change
     * or stop it), or -1.
     */
    public synchronized int play(int snd, float gain, float pan, float rate, int group) {
        if (bank == null || snd < 0 || snd >= bank.length || gain <= 0.001f) return -1;
        int v = -1, inGroup = 0, oldestG = -1, oldest = -1;
        long tG = Long.MAX_VALUE, t = Long.MAX_VALUE;
        for (int k = 0; k < VOICES; k++) {
            if (vSnd[k] < 0) {
                if (v < 0) v = k;
                continue;
            }
            if (vGroup[k] == group) {
                inGroup++;
                if (vStart[k] < tG) {
                    tG = vStart[k];
                    oldestG = k;
                }
            }
            if (!vLoop[k] && vStart[k] < t) {
                t = vStart[k];
                oldest = k;
            }
        }
        if (group != G_LOOP && inGroup >= CAP[group]) v = oldestG;
        else if (v < 0) v = oldest;
        if (v < 0) return -1;
        boolean loop = Sfx.loops(snd);
        vSnd[v] = snd;
        vGroup[v] = group;
        vGen[v]++;
        vStart[v] = ++started;
        vPos[v] = 0;
        vStep[v] = rate;
        vLoop[v] = loop;
        vStopping[v] = false;
        gains(v, gain, pan);
        // a loop fades in (from silence); a one-shot starts at its level
        if (loop) vL[v] = vR[v] = 0;
        else {
            vL[v] = vTL[v];
            vR[v] = vTR[v];
        }
        played++;
        return (vGen[v] << 8) | v;
    }

    private void gains(int v, float gain, float pan) {
        pan = Math.max(-1, Math.min(1, pan));
        // equal power, gentle
        float a = (pan + 1) * 0.25f * (float) Math.PI;
        float g = gain * cat(vSnd[v]);
        vTL[v] = g * (float) Math.cos(a) * 1.414f;
        vTR[v] = g * (float) Math.sin(a) * 1.414f;
        vTL[v] = Math.min(vTL[v], g * 1.2f);
        vTR[v] = Math.min(vTR[v], g * 1.2f);
    }

    private int voice(int handle) {
        if (handle < 0) return -1;
        int v = handle & 0xFF;
        return v < VOICES && vGen[v] == (handle >>> 8) && vSnd[v] >= 0 ? v : -1;
    }

    /** Is this handle still sounding? */
    public synchronized boolean playing(int handle) {
        return voice(handle) >= 0;
    }

    /** Changes a voice's level and pan (smoothly, over the next buffer). */
    public synchronized void set(int handle, float gain, float pan) {
        int v = voice(handle);
        if (v >= 0) gains(v, gain, pan);
    }

    /** Fades a voice out and frees it. */
    public synchronized void stop(int handle) {
        int v = voice(handle);
        if (v >= 0) {
            vTL[v] = vTR[v] = 0;
            vStopping[v] = true;
        }
    }

    public synchronized void stopAll() {
        for (int v = 0; v < VOICES; v++) vSnd[v] = -1;
    }

    /** Voices sounding (tests). */
    public synchronized int active() {
        int n = 0;
        for (int v = 0; v < VOICES; v++) if (vSnd[v] >= 0) n++;
        return n;
    }

    /** Fills out with frames of interleaved 16-bit stereo. Allocates nothing (after the first call of a size). */
    public synchronized void render(short[] out, int frames) {
        renders++;
        int n = frames * 2;
        if (mix.length < n) mix = new float[n];
        for (int i = 0; i < n; i++) mix[i] = 0;
        if (bank != null)
            for (int v = 0; v < VOICES; v++) {
                int s = vSnd[v];
                if (s < 0) continue;
                short[] b = bank[s];
                int len = b.length;
                float pos = vPos[v], step = vStep[v];
                float l = vL[v], r = vR[v];
                // ramp to the target gains over this buffer: no zipper noise, no clicks
                float dl = (vTL[v] - l) / frames, dr = (vTR[v] - r) / frames;
                boolean ended = false;
                for (int f = 0; f < frames; f++) {
                    int i0 = (int) pos;
                    if (i0 >= len - 1) {
                        if (vLoop[v]) {
                            pos -= len - 1;
                            i0 = (int) pos;
                        } else {
                            ended = true;
                            break;
                        }
                    }
                    float fr = pos - i0;
                    float x = (b[i0] + (b[i0 + 1] - b[i0]) * fr) * (1f / 32768f);
                    l += dl;
                    r += dr;
                    mix[f * 2] += x * l;
                    mix[f * 2 + 1] += x * r;
                    pos += step;
                }
                vPos[v] = pos;
                vL[v] = vTL[v];
                vR[v] = vTR[v];
                if (ended || (vStopping[v] && vTL[v] == 0 && vTR[v] == 0)) vSnd[v] = -1;
            }
        // a soft limiter: loud moments squash instead of clipping
        for (int i = 0; i < n; i++) {
            float x = mix[i];
            float a = Math.abs(x);
            if (a > 0.6f) x = Math.signum(x) * (0.6f + 0.4f * (1 - 1 / (1 + (a - 0.6f) * 2.5f)));
            out[i] = (short) (x * 32767);
        }
    }
}
