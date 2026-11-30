package com.instantaxtion.zcs2.v2;

/**
 * What the game sounds like: each frame this reads the screen and the battle (never writes to it) and starts or
 * changes voices on the {@link Mixer}. Gunfire by weapon, blasts, groans from zombies on screen, screams where bites
 * land, the breach buzzer, aircraft, and an ambience bed that grows tense with the outbreak. Sounds on the map are
 * placed by the camera: quieter the farther from the middle of the screen and the farther out the zoom, and panned.
 *
 * It has its own random numbers, so the battle's generator is never touched: a game plays the same with sound or
 * without (a test checks).
 */
public final class Audio {
    final Mixer mx;
    /** Volumes (0..1) and mute, as in Settings; crowd: screams and the town's murmur. */
    public float master = 0.8f, effects = 0.9f, ambience = 0.6f;
    public boolean muted, crowd = true;

    private int calm = -1, tense = -1, rotor = -1;
    private Sim seen;
    private int fxSeen;
    private float groanIn = 1, screamCool, blastCool, shotCool;
    private int seed = 0x2545F491;
    /** For tests: how many sounds of each kind were asked for. */
    public final int[] asked = new int[Sfx.COUNT];

    public Audio(Mixer mx) {
        this.mx = mx;
    }

    public void applyVolumes() {
        mx.volumes(master, effects, ambience, muted);
    }

    private float rnd() {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        seed ^= seed << 5;
        return (seed >>> 8) / (float) (1 << 24);
    }

    public void ui(int snd) {
        ui(snd, 1, 1);
    }

    public void ui(int snd, float gain, float rate) {
        asked[snd]++;
        mx.play(snd, gain, 0, rate, snd == Sfx.TAP || snd == Sfx.TICK ? Mixer.G_UI : Mixer.G_MISC);
    }

    /** A sound at a place in town, heard from the camera. */
    void at(MapView v, int snd, float wx, float wy, float gain, int group) {
        asked[snd]++;
        float sx = v.sx(wx), sy = v.sy(wy);
        float hw = v.vw / 2f, hh = v.vh / 2f;
        float dx = (sx - hw) / hw, dy = (sy - hh) / hh;
        float dist = (float) Math.sqrt(dx * dx * 0.7f + dy * dy * 0.5f);
        float near = Math.max(0, Math.min(1, 1.35f - dist * 0.75f));
        if (near <= 0) return;
        float zoom = Math.max(0.3f, Math.min(1, (v.zoom + 0.4f) / 2.2f));
        float pitch = 0.92f + rnd() * 0.16f;
        mx.play(snd, gain * near * near * zoom, dx * 0.75f, pitch, group);
    }

    /** Called once a frame, after the game has moved on. */
    void frame(Game game, float dt) {
        applyVolumes();
        groanIn -= dt;
        screamCool -= dt;
        blastCool -= dt;
        shotCool -= dt;
        Play p = game.screen == Game.S_PLAY ? game.play : null;
        Sim s = p == null ? null : p.sim;
        float calmG, tenseG = 0;
        if (s != null) {
            float size = Math.min(1, s.zombies / (0.05f * s.startPop + 25f));
            tenseG = (float) Math.pow(size, 0.7) * 0.9f;
            calmG = (crowd ? 0.7f : 0.3f) * (1 - 0.6f * size);
            if (p.speed == 0 || p.menuOpen) {
                calmG *= 0.6f;
                tenseG *= 0.6f;
            }
        } else if (game.screen == Game.S_RESULT) calmG = 0.25f;
        else calmG = game.screen == Game.S_PLAY ? (crowd ? 0.7f : 0.3f) : 0.45f;
        calm = loop(calm, Sfx.AMB_CALM, calmG, 0);
        tense = loop(tense, Sfx.AMB_TENSE, tenseG, 0);
        if (s == null) {
            rotor = loop(rotor, Sfx.ENGINE_TRUCK, 0, 0);
            seen = null;
            return;
        }
        MapView v = p.view;
        if (s != seen) {
            seen = s;
            fxSeen = s.fxN;
        }
        boolean running = p.speed > 0 && !p.menuOpen;
        int newFx = Math.min(s.fxN - fxSeen, Sim.FX);
        int heard = 0;
        for (int k = 0; k < newFx && heard < 4; k++) {
            int f = (s.fxN - 1 - k) & (Sim.FX - 1);
            int kind = s.fxKind[f];
            switch (kind) {
                case Sim.FX_SHOT:
                case Sim.FX_AUTO:
                case Sim.FX_SNIPE:
                case Sim.FX_CHOPPER: {
                    int snd = kind == Sim.FX_SNIPE ? Sfx.SHOT_SNIPER : kind == Sim.FX_SHOT ? Sfx.SHOT_POLICE : Sfx.SHOT_ARMY;
                    if (snd != Sfx.SHOT_SNIPER && shotCool > 0 && heard > 0) continue;
                    at(v, snd, s.fxX0[f], s.fxY0[f], kind == Sim.FX_SNIPE ? 0.9f : 0.7f, Mixer.G_SHOT);
                    heard++;
                    break;
                }
                case Sim.FX_BLAST:
                    if (blastCool > 0) continue;
                    at(v, Sfx.CRASH, s.fxX0[f], s.fxY0[f], Math.min(1, 0.5f + s.fxX1[f] / 80f), Mixer.G_MISC);
                    blastCool = 0.12f;
                    heard++;
                    break;
                case Sim.FX_LAUNCH:
                    at(v, Sfx.THUD, s.fxX0[f], s.fxY0[f], 0.7f, Mixer.G_MISC);
                    heard++;
                    break;
                case Sim.FX_BITE:
                    if (crowd && screamCool <= 0) {
                        at(v, rnd() < 0.5f ? Sfx.SCREAM1 : Sfx.SCREAM2, s.fxX0[f], s.fxY0[f], 0.7f, Mixer.G_SCREAM);
                        screamCool = 0.35f + rnd() * 0.4f;
                    }
                    break;
                default:
            }
        }
        if (heard > 0) shotCool = 0.03f;
        fxSeen = s.fxN;
        if (running && groanIn <= 0) {
            int z = visibleZombie(s, v);
            if (z >= 0) at(v, Sfx.GROAN1 + (int) (rnd() * 3), s.x[z], s.y[z], 0.55f, Mixer.G_GROAN);
            groanIn = 0.25f + (2.6f - 0.25f) * (1 - Math.min(1, estimateOnScreen / 60f)) * (0.6f + 0.8f * rnd());
        }
        rotor = aircraft(s, v, rotor);
    }

    private float estimateOnScreen;

    private int visibleZombie(Sim s, MapView v) {
        int found = -1, seenN = 0, any = -1, all = 0;
        for (int i = 0; i < s.n; i++) {
            if (s.kind[i] != Sim.K_ZOMBIE) continue;
            if (rnd() * ++all < 1) any = i;
            float sx = v.sx(s.x[i]), sy = v.sy(s.y[i]);
            if (sx < 0 || sy < 0 || sx > v.vw || sy > v.vh) continue;
            seenN++;
            if (rnd() * seenN < 1) found = i;
        }
        estimateOnScreen = seenN;
        return found >= 0 ? found : any;
    }

    /** The nearest aircraft's engine, by the camera. */
    private int aircraft(Sim s, MapView v, int handle) {
        int best = -1;
        float bd = Float.MAX_VALUE;
        float cx = v.wx(v.vw / 2f), cy = v.wy(v.vh / 2f);
        for (int k = 0; k < Sim.MAX_VEH; k++) {
            if (s.vType[k] == Sim.V_NONE) continue;
            float d = Sim.d2(s.vX[k], s.vY[k], cx, cy);
            if (d < bd) {
                bd = d;
                best = k;
            }
        }
        if (best < 0) return loop(handle, Sfx.ENGINE_TRUCK, 0, 0);
        float sx = v.sx(s.vX[best]), hw = v.vw / 2f;
        float dx = (sx - hw) / hw, dy = (v.sy(s.vY[best]) - v.vh / 2f) / (v.vh / 2f);
        float near = Math.max(0, Math.min(1, 1.3f - (float) Math.sqrt(dx * dx + dy * dy) * 0.8f));
        float zoom = Math.max(0.3f, Math.min(1, (v.zoom + 0.4f) / 2.2f));
        return loop(handle, Sfx.ENGINE_TRUCK, 0.55f * near * near * zoom, dx * 0.7f);
    }

    private int loop(int handle, int snd, float gain, float pan) {
        if (gain <= 0.002f) {
            if (handle >= 0) mx.stop(handle);
            return -1;
        }
        if (handle >= 0 && mx.playing(handle)) {
            mx.set(handle, gain, pan);
            return handle;
        }
        asked[snd]++;
        return mx.play(snd, gain, pan, 1, Mixer.G_LOOP);
    }

    /** News from the battle (Sim.E_*): the sound for it. */
    void event(int e) {
        switch (e) {
            case Sim.E_BREACH: ui(Sfx.BREACH, 0.85f, 0.9f); break;
            case Sim.E_BRIDGE_DOWN:
            case Sim.E_FUEL:
            case Sim.E_DEMOLISHED: ui(Sfx.CRASH, 0.9f, 0.7f); break;
            case Sim.E_KNOT: ui(Sfx.SIREN, 0.5f, 1.3f); break;
            case Sim.E_MUTATED: ui(Sfx.LOST, 0.7f, 0.8f); break;
            case Sim.E_STRAGGLERS: ui(Sfx.CHIME, 0.8f, 1.12f); break;
            case Sim.E_LANDED:
            case Sim.E_ARMORY: ui(Sfx.RADIO, 0.7f, 1); break;
            case Sim.E_DRY: ui(Sfx.LOST, 0.6f, 1.2f); break;
            case Sim.E_WAVE: ui(Sfx.CHIME, 0.7f, 0.84f); break;
            default:
        }
    }

    public void silence() {
        mx.stopAll();
        calm = tense = rotor = -1;
    }
}
