package com.instantaxtion.zcs2.v2;

/**
 * What the game sounds like: each frame this reads the screen and the simulation (never writes to it) and starts or
 * changes voices on the {@link Mixer}. Gunfire by who fired, groans from zombies on screen, screams where bites land,
 * the breach buzzer, the siren when the alarm goes, engines for the buses and trucks, and an ambience bed that grows
 * tense with the outbreak. Sounds on the map are placed by the camera: quieter the farther from the middle of the
 * screen and the farther out the zoom, and panned left or right.
 *
 * It has its own random numbers (for which zombie groans, and small changes of pitch), so the game's generator is
 * never touched: a game plays the same with sound or without (a test checks).
 */
public final class Audio {
    final Mixer mx;
    /** Volumes (0..1) and mute, as in Settings. */
    public float master = 0.8f, effects = 0.9f, ambience = 0.6f;
    public boolean muted;

    private int calm = -1, tense = -1, bus = -1, truck = -1;
    private Sim seen;
    private int fxSeen, marksSeen;
    private boolean alarmSeen;
    private float groanIn = 1, screamCool, breachCool, crashCool, shotCool;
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

    /** A sound not on the map (the interface, stingers). */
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
        // zoomed out, each sound is one of many, farther off
        float zoom = Math.max(0.3f, Math.min(1, (v.zoom + 0.4f) / 2.2f));
        float pitch = 0.92f + rnd() * 0.16f;
        mx.play(snd, gain * near * near * zoom, dx * 0.75f, pitch, group);
    }

    /** Called once a frame, after the game has moved on. */
    void frame(Game game, float dt) {
        applyVolumes();
        groanIn -= dt;
        screamCool -= dt;
        breachCool -= dt;
        crashCool -= dt;
        shotCool -= dt;
        Play p = game.screen == Game.S_PLAY ? game.play : null;
        Sim s = p == null ? null : p.sim;
        // the ambience: calm in the menus and while planning; tense as the outbreak grows
        float calmG, tenseG = 0;
        if (s != null) {
            float size = Math.min(1, s.zombies / (0.05f * s.population + 25f));
            tenseG = (float) Math.pow(size, 0.7) * 0.9f;
            calmG = 0.7f * (1 - 0.6f * size);
            if (p.speed == 0 || p.menuOpen) {
                calmG *= 0.6f;
                tenseG *= 0.6f;
            }
        } else if (game.screen == Game.S_DEBRIEF) calmG = 0.25f;
        else calmG = game.screen == Game.S_PLAY ? 0.7f : 0.45f;
        calm = loop(calm, Sfx.AMB_CALM, calmG, 0);
        tense = loop(tense, Sfx.AMB_TENSE, tenseG, 0);
        if (s == null) {
            bus = loop(bus, Sfx.ENGINE_BUS, 0, 0);
            truck = loop(truck, Sfx.ENGINE_TRUCK, 0, 0);
            seen = null;
            return;
        }
        MapView v = p.view;
        if (s != seen) {
            // a game just started or picked up: only what happens from now on is heard
            seen = s;
            fxSeen = s.fxN;
            marksSeen = s.markN;
            alarmSeen = s.alarm;
        }
        boolean running = p.speed > 0 && !p.menuOpen;
        // gunfire, newest first, a few a frame at most
        int newFx = Math.min(s.fxN - fxSeen, Sim.FX);
        int heard = 0;
        for (int k = 0; k < newFx && heard < 3; k++) {
            int f = (s.fxN - 1 - k) & (Sim.FX - 1);
            int kind = s.fxKind[f];
            int snd = kind == Sim.SNIPER ? Sfx.SHOT_SNIPER : kind == Sim.ARMY ? Sfx.SHOT_ARMY : Sfx.SHOT_POLICE;
            if (snd != Sfx.SHOT_SNIPER && shotCool > 0 && k > 0) continue;
            at(v, snd, s.fxX0[f], s.fxY0[f], kind == Sim.SNIPER ? 0.9f : 0.75f, Mixer.G_SHOT);
            heard++;
        }
        if (heard > 0) shotCool = 0.03f;
        fxSeen = s.fxN;
        // bites (a scream) and breaches (the buzzer)
        int newMarks = Math.min(s.markN - marksSeen, Sim.MARKS);
        for (int k = 0; k < newMarks; k++) {
            int m = (s.markN - 1 - k) & (Sim.MARKS - 1);
            if (s.markType[m] == Sim.MARK_BITE && screamCool <= 0) {
                at(v, rnd() < 0.5f ? Sfx.SCREAM1 : Sfx.SCREAM2, s.markX[m], s.markY[m], 0.7f, Mixer.G_SCREAM);
                screamCool = 0.35f + rnd() * 0.4f;
            } else if (s.markType[m] == Sim.MARK_BREACH && breachCool <= 0) {
                ui(Sfx.BREACH, 0.6f, 1);
                breachCool = 2.5f;
            }
        }
        marksSeen = s.markN;
        // the alarm
        if (s.alarm && !alarmSeen) ui(Sfx.SIREN, 0.75f, 1);
        alarmSeen = s.alarm;
        // groans: more often the more zombies there are on screen
        if (running && groanIn <= 0) {
            int z = visibleZombie(s, v);
            float onScreen = estimateOnScreen;
            if (z >= 0) {
                int snd = Sfx.GROAN1 + (int) (rnd() * 3);
                at(v, snd, s.x[z], s.y[z], 0.55f, Mixer.G_GROAN);
            }
            groanIn = 0.25f + (2.6f - 0.25f) * (1 - Math.min(1, onScreen / 60f)) * (0.6f + 0.8f * rnd());
        }
        // engines: the nearest bus and truck on the move
        bus = engine(s, v, bus, Sim.V_BUS, Sfx.ENGINE_BUS);
        truck = engine(s, v, truck, Sim.V_TRUCK, Sfx.ENGINE_TRUCK);
    }

    private float estimateOnScreen;

    /**
     * A zombie on screen, picked at random among them, or -1; and how many there are. (One pass over the agents, a
     * few times a second at most: cheap.)
     */
    private int visibleZombie(Sim s, MapView v) {
        int found = -1, seen = 0, any = -1, all = 0;
        for (int i = 0; i < s.n; i++) {
            if (s.kind[i] != Sim.ZOMBIE) continue;
            if (rnd() * ++all < 1) any = i;
            float sx = v.sx(s.x[i]), sy = v.sy(s.y[i]);
            if (sx < 0 || sy < 0 || sx > v.vw || sy > v.vh) continue;
            seen++;
            if (rnd() * seen < 1) found = i; // each one seen as likely as the others
        }
        estimateOnScreen = seen;
        // none in sight: one off screen, heard faintly if it's near enough
        return found >= 0 ? found : any;
    }

    private int engine(Sim s, MapView v, int handle, int type, int snd) {
        int best = -1;
        float bd = Float.MAX_VALUE;
        float cx = v.wx(v.vw / 2f), cy = v.wy(v.vh / 2f);
        for (int k = 0; k < Sim.MAX_VEH; k++) {
            if (s.vType[k] != type || (type == Sim.V_BUS && s.vState[k] == 0)) continue;
            float d = Sim.d2(s.vX[k], s.vY[k], cx, cy);
            if (d < bd) {
                bd = d;
                best = k;
            }
        }
        if (best < 0) return loop(handle, snd, 0, 0);
        float sx = v.sx(s.vX[best]), hw = v.vw / 2f;
        float dx = (sx - hw) / hw, dy = (v.sy(s.vY[best]) - v.vh / 2f) / (v.vh / 2f);
        float near = Math.max(0, Math.min(1, 1.3f - (float) Math.sqrt(dx * dx + dy * dy) * 0.8f));
        float zoom = Math.max(0.3f, Math.min(1, (v.zoom + 0.4f) / 2.2f));
        return loop(handle, snd, 0.6f * near * near * zoom, dx * 0.7f);
    }

    /** Keeps a loop going at a level (started when it's wanted, stopped when it's silent). */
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

    /** News from the game (Sim.E_*): the sound for it. */
    void event(int e) {
        switch (e) {
            case Sim.E_WARN: ui(Sfx.CHIME, 0.9f, 1); break;
            case Sim.E_MISSION: ui(Sfx.CHIME, 0.8f, 0.84f); break;
            case Sim.E_SQUAD_LOST:
            case Sim.E_CHECKPOINT_LOST:
            case Sim.E_GUARDS_LOST: ui(Sfx.LOST, 0.8f, 1); break;
            case Sim.E_ZONE_BREACHED: ui(Sfx.BREACH, 0.8f, 0.9f); break;
            case Sim.E_ROADBLOCK_DOWN:
            case Sim.E_FENCE_DOWN:
                if (crashCool <= 0) {
                    ui(Sfx.CRASH, 0.7f, 1);
                    crashCool = 1;
                }
                break;
            case Sim.E_ARRIVED:
            case Sim.E_RESUPPLIED: ui(Sfx.RADIO, 0.7f, 1); break;
            case Sim.E_MOP_UP: ui(Sfx.CHIME, 0.7f, 1.12f); break;
            default:
        }
    }

    /** The app is put away: everything stops (it starts again with the next frame). */
    public void silence() {
        mx.stopAll();
        calm = tense = bus = truck = -1;
    }
}
