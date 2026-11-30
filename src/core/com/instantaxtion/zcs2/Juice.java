package com.instantaxtion.zcs2;

import java.util.IdentityHashMap;
import java.util.List;

/**
 * 1.7: the feel of the moment, laid over what {@link WorldView} already draws. Sparks, debris and dust thrown by
 * shots and blasts, shockwave rings, scorch marks and stains that linger and fade, smoke columns over a big blast,
 * the light of a blast at night, jets' contrails and the stick of bombs on a run, embers off burning buildings, a pop
 * and a ripple where the player places something, "+12 cleared" over a squad that has cleared its block, a short
 * highlight when a town is retaken or a horde wiped out, and a small kill-streak line in a big fight.
 *
 * It only reads the world (what the simulation left in {@link Effects}, the bodies, squads, hordes and headlines) and
 * rolls its own dice, so it can never change a game or its replay. Everything is in fixed pools allocated once
 * (particles, rings, decals, smoke columns, delayed blasts, floating texts), capped by the Effects setting and thinned
 * out as the camera pulls back.
 */
final class Juice {
    // ------------------------------------------------------------------ settings (set by the game each frame)

    /** Settings.popups: 0 nothing pops up, 1 only the important (a town retaken, a horde wiped out), 2 all. */
    int popups = 1;
    /** Fast-forward: nothing new is thrown, what's there runs out. */
    boolean fast;
    boolean reduceMotion;

    /** The dice: never the world's. */
    private int seed = 0x2545F491;

    private float rnd() {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        seed ^= seed << 5;
        return (seed >>> 8) / 16777216f;
    }

    private float rr(float a, float b) {
        return a + (b - a) * rnd();
    }

    // ------------------------------------------------------------------ particles

    static final byte P_SPARK = 0, P_DEBRIS = 1, P_DUST = 2, P_BLOOD = 3, P_SMOKE = 4, P_EMBER = 5, P_TRAIL = 6,
            P_LIGHT = 7, P_FIRE = 8;
    static final int PMAX = 1400;
    final float[] px = new float[PMAX], py = new float[PMAX], pz = new float[PMAX], pvx = new float[PMAX],
            pvy = new float[PMAX], pvz = new float[PMAX], page = new float[PMAX], plife = new float[PMAX],
            psize = new float[PMAX];
    final byte[] pk = new byte[PMAX];
    int pn;

    /** The most particles alive at once for an Effects level (0 low, 1 normal, 2 high). */
    static int cap(int effects) {
        return effects == 0 ? 300 : effects == 2 ? PMAX : 700;
    }

    // rings: a blast's shockwave, a placement's ripple, a town's highlight (world px; at least minPx on the screen)
    private static final int RMAX = 48;
    private final float[] rx = new float[RMAX], ry = new float[RMAX], rage = new float[RMAX], rlife = new float[RMAX],
            rrad = new float[RMAX], rmin = new float[RMAX];
    private final int[] rcol = new int[RMAX];
    private int rn;

    // decals: scorch marks and the stains the dead leave (a ring: the oldest goes first)
    static final byte D_SCORCH = 0, D_STAIN = 1;
    static final int DMAX = 320;
    private final float[] dx = new float[DMAX], dy = new float[DMAX], dr = new float[DMAX], dage = new float[DMAX],
            dlife = new float[DMAX];
    private final byte[] dk = new byte[DMAX];
    private int dHead, dCount;

    // smoke columns over big blasts
    private static final int EMAX = 16;
    private final float[] ex = new float[EMAX], ey = new float[EMAX], eage = new float[EMAX], elife = new float[EMAX],
            eacc = new float[EMAX], esize = new float[EMAX];
    private int en;

    // blasts only seen: the rest of a jet's stick of bombs, a moment after the one the simulation dropped
    private static final int BMAX = 12;
    private final float[] bx = new float[BMAX], by = new float[BMAX], bt = new float[BMAX], brad = new float[BMAX];
    private int bn;

    // words over the map
    private static final int TMAX = 10;
    private final String[] tText = new String[TMAX];
    private final float[] tx = new float[TMAX], ty = new float[TMAX], tage = new float[TMAX], tlife = new float[TMAX];
    private final int[] tcol = new int[TMAX];
    private int tn;

    // the banner for an important moment (a town retaken, a horde wiped out)
    private String banner;
    private float bannerT = 99;
    private int bannerCol;

    /** A sound the game should play (Synth id), or -1. */
    private int cue = -1;

    // ------------------------------------------------------------------ what's been seen of the world

    private World world;
    private int fxSeen, decalSeen;
    private int newsSeen;
    private long killsSeen;
    private float scanT, fireT;
    private float z = 0.5f, dp = 1;
    private int effects = 1;
    private float spawnK = 1;
    private float vx0, vy0, vx1, vy1;
    private float windX = 1, windY;

    // the dead seen falling (by uid, so each falls once)
    private final int[] fell = new int[256];
    private int fellHead;

    // the squads' kills: a burst, then quiet with nobody left round them, is a block cleared
    private int[] sqId = new int[0], sqKills = new int[0], sqBurst = new int[0];
    private float[] sqQuiet = new float[0];

    // the hordes on the map, and their size when last seen
    private final IdentityHashMap<Strategic.Horde, Integer> hordeSeen = new IdentityHashMap<Strategic.Horde, Integer>();

    // the kill streak
    private int streak, streakShown;
    private float streakQuiet = 99, streakAge, milestoneT = 99;
    private String milestone;

    // jets in view this frame (for their afterburners)
    private static final int JMAX = 8;
    private final float[] jx = new float[JMAX], jy = new float[JMAX], jh = new float[JMAX], jl = new float[JMAX];
    private int jn;

    private void reset(World w) {
        world = w;
        pn = rn = en = bn = tn = 0;
        dHead = dCount = 0;
        fxSeen = w.fx.head;
        decalSeen = w.fx.dHead;
        newsSeen = w.news.log.size();
        killsSeen = w.stats.zombieKills;
        hordeSeen.clear();
        sqId = new int[0];
        sqKills = new int[0];
        sqBurst = new int[0];
        sqQuiet = new float[0];
        streak = streakShown = 0;
        streakQuiet = milestoneT = bannerT = 99;
        java.util.Arrays.fill(fell, -1);
    }

    // ------------------------------------------------------------------ the frame

    void update(World w, Camera cam, float dt, WorldView v) {
        if (w != world) reset(w);
        z = cam.zoom;
        dp = cam.dp;
        effects = v.effects;
        windX = v.windX;
        windY = v.windY;
        // fewer as the camera pulls back: a phone far out has thousands of things on the screen already
        spawnK = clamp01((z - 0.08f) / 0.5f) * (effects == 0 ? 0.5f : effects == 2 ? 1.3f : 1f);
        vx0 = cam.x0() - 200;
        vy0 = cam.y0() - 200;
        vx1 = cam.x1() + 200;
        vy1 = cam.y1() + 200;
        scanEffects(w, cam);
        jets(w);
        fireT -= dt;
        if (fireT <= 0) {
            fireT = 0.3f;
            if (!fast) fires(w);
        }
        scanT -= dt;
        if (scanT <= 0) {
            scanT = 0.25f;
            squads(w);
            hordes(w);
            news(w);
        }
        streak(w, dt);
        step(dt);
    }

    /** A count scaled by the zoom and the Effects level (at least one in `base` frames' worth of chance). */
    private int n(float base) {
        float f = base * spawnK;
        int k = (int) f;
        if (rnd() < f - k) k++;
        return k;
    }

    private boolean inView(float x, float y) {
        return x >= vx0 && x <= vx1 && y >= vy0 && y <= vy1;
    }

    /** What the simulation left in Effects since the last frame. */
    private void scanEffects(World w, Camera cam) {
        Effects fx = w.fx;
        int n = (fx.head - fxSeen + Effects.MAX) % Effects.MAX;
        fxSeen = fx.head;
        int dn = (fx.dHead - decalSeen + Effects.DECALS) % Effects.DECALS;
        decalSeen = fx.dHead;
        if (fast) return;
        n = Math.min(n, Math.min(fx.count, 400));
        for (int k = n - 1; k >= 0; k--) {
            int i = (fx.head - 1 - k + Effects.MAX) % Effects.MAX;
            float x = fx.fx[i], y = fx.fy[i];
            switch (fx.kind[i]) {
                case Effects.BLAST:
                case Effects.BIGBLAST:
                    if (inView(x, y) || fx.kind[i] == Effects.BIGBLAST) blast(w, x, y, fx.fx2[i], fx.kind[i] == Effects.BIGBLAST);
                    break;
                case Effects.TRACER: {
                    float x2 = fx.fx2[i], y2 = fx.fy2[i];
                    if (!inView(x2, y2) || z < 0.3f) break;
                    // where a round lands: a little dust, now and then a spark off something hard
                    float a = (float) Math.atan2(y2 - y, x2 - x);
                    if (rnd() < 0.45f) dust(x2, y2, 1, 3);
                    if (rnd() < 0.2f) sparks(x2, y2, n(2), a + (float) Math.PI, 0.9f);
                    break;
                }
                case Effects.FLASH:
                    // the flash lights the street round it at night
                    if (inView(x, y) && w.daylight() < 0.6f && z >= 0.25f && rnd() < 0.6f)
                        add(P_LIGHT, x, y, 0, 0, 0, 0, 0.07f, 70);
                    break;
                case Effects.SPARK:
                    if (inView(x, y) && z >= 0.3f) sparks(x, y, n(4), rr(0, 6.28f), 3.2f);
                    break;
                default:
            }
        }
        // a hit: a spray of blood off the one hit (the pools on the ground are Effects')
        if (v_blood && z >= 0.35f) {
            dn = Math.min(dn, 120);
            for (int k = dn - 1; k >= 0; k--) {
                int i = (fx.dHead - 1 - k + Effects.DECALS) % Effects.DECALS;
                float x = fx.dx[i], y = fx.dy[i];
                if (!inView(x, y)) continue;
                int c = n(fx.dsize[i] >= 3 ? 4 : 2);
                for (int q = 0; q < c; q++) {
                    float a = rr(0, 6.28f), s = rr(20, 70);
                    add(P_BLOOD, x, y, 2, (float) Math.cos(a) * s, (float) Math.sin(a) * s, rr(40, 90), rr(0.35f, 0.6f), rr(1f, 1.8f));
                }
            }
        }
    }

    /** The Blood setting (the view's). */
    boolean v_blood = true;

    /** A blast: its shockwave, debris and dust, scorch on the ground, smoke over a big one, light at night. */
    private void blast(World w, float x, float y, float rad, boolean big) {
        if (inView(x, y)) {
            ring(x, y, rad * (big ? 2.4f : 1.8f), big ? 0.9f : 0.55f, 0xFFF4E0, 10);
            if (big) ring(x, y, rad * 3.6f, 1.4f, 0xFFD8B0, 14);
            int deb = n(big ? 18 : 9);
            for (int q = 0; q < deb; q++) {
                float a = rr(0, 6.28f), s = rr(60, big ? 320 : 200);
                add(P_DEBRIS, x, y, 2, (float) Math.cos(a) * s, (float) Math.sin(a) * s, rr(120, big ? 420 : 260), rr(1.2f, 2.4f), rr(1.2f, 2.6f));
            }
            int sp = n(big ? 14 : 7);
            for (int q = 0; q < sp; q++) {
                float a = rr(0, 6.28f), s = rr(200, 520);
                add(P_SPARK, x, y, 0, (float) Math.cos(a) * s, (float) Math.sin(a) * s, 0, rr(0.25f, 0.5f), 1);
            }
            // a ring of dust rolling out low along the ground
            int du = n(big ? 12 : 6);
            for (int q = 0; q < du; q++) {
                float a = q * 6.28f / Math.max(1, du) + rr(-0.2f, 0.2f), s = rr(40, 90) * (big ? 1.6f : 1);
                add(P_DUST, x + (float) Math.cos(a) * rad * 0.3f, y + (float) Math.sin(a) * rad * 0.3f, 0, (float) Math.cos(a) * s,
                        (float) Math.sin(a) * s, 0, rr(1.6f, 2.6f), rad * 0.35f);
            }
            add(P_FIRE, x, y, 0, 0, 0, 0, big ? 1.1f : 0.6f, rad * 0.8f);
            if (w.daylight() < 0.75f) add(P_LIGHT, x, y, 0, 0, 0, 0, big ? 0.5f : 0.3f, rad * (big ? 9 : 6));
            // embers falling out of it
            int em = n(big ? 10 : 4);
            for (int q = 0; q < em; q++) {
                float a = rr(0, 6.28f), s = rr(20, 90);
                add(P_EMBER, x, y, rr(5, 30), (float) Math.cos(a) * s, (float) Math.sin(a) * s, rr(20, 60), rr(1.2f, 2.4f), 1);
            }
        }
        decal(D_SCORCH, x + rr(-3, 3), y + rr(-3, 3), rad * (big ? 0.7f : 0.55f), big ? 240 : 120);
        if (big) {
            column(x, y, 16, rad * 0.5f);
            // a bombing run: the rest of the jet's stick lands in a line behind the bomb that counted
            int j = strikeJetNear(w, x, y);
            if (j >= 0) {
                float h = w.veh.head[j], ca = (float) Math.cos(h), sa = (float) Math.sin(h);
                for (int q = 1; q <= 3 && bn < BMAX; q++) {
                    float off = q * rad * 0.45f;
                    bx[bn] = x + ca * off + rr(-12, 12);
                    by[bn] = y + sa * off + rr(-12, 12);
                    bt[bn] = q * 0.14f;
                    brad[bn] = rad * 0.4f;
                    bn++;
                }
            }
        }
    }

    /** The strike jet that has just let go over (x, y), or -1. */
    private int strikeJetNear(World w, float x, float y) {
        Vehicles v = w.veh;
        int best = -1;
        float bd = 900 * 900;
        for (int i = 0; i < v.top; i++) {
            if (v.state[i] != Vehicles.V_STRIKE || v.role[i] != Vehicles.R_STRIKE) continue;
            float ddx = v.x[i] - x, ddy = v.y[i] - y, d = ddx * ddx + ddy * ddy;
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    /** Jets in view: two contrails off the wings and the afterburner's glow. */
    private void jets(World w) {
        Vehicles v = w.veh;
        jn = 0;
        if (z < 0.05f) return;
        for (int i = 0; i < v.top && jn < JMAX; i++) {
            if (v.state[i] == Vehicles.V_NONE || v.state[i] == Vehicles.V_WRECK) continue;
            Content.VType t = v.type(i);
            if (!t.flies || t.speed < 400 || v.alt[i] < 0.3f) continue;
            float x = v.x[i], y = v.y[i];
            if (!inView(x, y)) continue;
            float h = v.head[i], ca = (float) Math.cos(h), sa = (float) Math.sin(h);
            float L = Math.max(20, t.length);
            jx[jn] = x;
            jy[jn] = y;
            jh[jn] = h;
            jl[jn] = L;
            jn++;
            if (fast) continue;
            // lifted as the view lifts an aircraft (its shadow below it), so the trails come off the plane itself
            float lift = v.alt[i] * 26;
            for (int s = -1; s <= 1; s += 2) {
                float wx = x - ca * L * 0.45f - sa * s * L * 0.3f, wy = y - sa * L * 0.45f + ca * s * L * 0.3f;
                if (pn < cap(effects)) add(P_TRAIL, wx, wy, lift, -ca * 20, -sa * 20, 0, effects == 0 ? 0.8f : 1.6f, L * 0.08f);
            }
        }
    }

    /** Embers off the burning buildings in view, and smoke columns over them from far out. */
    private void fires(World w) {
        Fires f = w.fires;
        if (f == null || z < 0.06f) return;
        Region r = w.r;
        int c = f.count(), done = 0;
        for (int k = 0; k < c && done < 24; k++) {
            int b = f.burningAt(k);
            float h = f.heat(b);
            if (h <= 0.05f) continue;
            float x = (r.bx(b) + r.bw(b) / 2f) * 16, y = (r.by(b) + r.bh(b) / 2f) * 16;
            if (!inView(x, y)) continue;
            done++;
            float size = (float) Math.sqrt(r.bw(b) * r.bh(b)) * 16;
            if (z >= 0.25f) {
                int em = n(1 + h * 2);
                for (int q = 0; q < em; q++)
                    add(P_EMBER, x + rr(-0.4f, 0.4f) * size, y + rr(-0.4f, 0.4f) * size, rr(5, 20), windX * rr(10, 40) + rr(-10, 10),
                            windY * rr(10, 40) + rr(-10, 10), rr(30, 70), rr(1.5f, 3f), 1);
            } else if (rnd() < 0.5f + h * 0.5f) {
                // from far out the flames are a dot: the smoke rising off it says what it is
                add(P_SMOKE, x, y, 0, windX * 30, windY * 30, 60, rr(5, 8), size * (0.8f + h));
            }
        }
    }

    // ------------------------------------------------------------------ the pools

    private void add(byte k, float x, float y, float zz, float vx, float vy, float vz, float life, float size) {
        if (pn >= cap(effects)) return;
        int i = pn++;
        pk[i] = k;
        px[i] = x;
        py[i] = y;
        pz[i] = zz;
        pvx[i] = vx;
        pvy[i] = vy;
        pvz[i] = vz;
        page[i] = 0;
        plife[i] = life;
        psize[i] = size;
    }

    private void dust(float x, float y, int c, float size) {
        for (int q = 0; q < c; q++)
            add(P_DUST, x, y, 0, rr(-15, 15), rr(-15, 15), 0, rr(0.5f, 0.9f), size);
    }

    private void sparks(float x, float y, int c, float a, float spread) {
        for (int q = 0; q < c; q++) {
            float qa = a + rr(-spread, spread) * 0.5f, s = rr(120, 300);
            add(P_SPARK, x, y, 0, (float) Math.cos(qa) * s, (float) Math.sin(qa) * s, 0, rr(0.12f, 0.25f), 1);
        }
    }

    private void ring(float x, float y, float rad, float life, int rgb, float minDp) {
        if (rn >= RMAX) return;
        int i = rn++;
        rx[i] = x;
        ry[i] = y;
        rrad[i] = rad;
        rage[i] = 0;
        rlife[i] = life;
        rmin[i] = minDp;
        rcol[i] = rgb & 0xFFFFFF;
    }

    private void decal(byte k, float x, float y, float r, float life) {
        int i = dHead;
        dHead = (dHead + 1) % DMAX;
        if (dCount < DMAX) dCount++;
        dk[i] = k;
        dx[i] = x;
        dy[i] = y;
        dr[i] = r;
        dage[i] = 0;
        dlife[i] = life;
    }

    private void column(float x, float y, float life, float size) {
        if (en >= EMAX) return;
        int i = en++;
        ex[i] = x;
        ey[i] = y;
        eage[i] = 0;
        elife[i] = life;
        eacc[i] = 0;
        esize[i] = Math.max(20, size);
    }

    private void text(String s, float x, float y, int col, float life) {
        int i = tn < TMAX ? tn++ : 0;
        if (i == 0 && tn == TMAX) {
            // the oldest gives way
            float oldest = -1;
            for (int k = 0; k < TMAX; k++)
                if (tage[k] > oldest) {
                    oldest = tage[k];
                    i = k;
                }
        }
        tText[i] = s;
        tx[i] = x;
        ty[i] = y;
        tage[i] = 0;
        tlife[i] = life;
        tcol[i] = col;
    }

    private void step(float dt) {
        float drag = (float) Math.exp(-dt * 2.5f), slow = (float) Math.exp(-dt * 0.8f);
        for (int i = 0; i < pn; ) {
            page[i] += dt;
            if (page[i] >= plife[i]) {
                pn--;
                pk[i] = pk[pn];
                px[i] = px[pn];
                py[i] = py[pn];
                pz[i] = pz[pn];
                pvx[i] = pvx[pn];
                pvy[i] = pvy[pn];
                pvz[i] = pvz[pn];
                page[i] = page[pn];
                plife[i] = plife[pn];
                psize[i] = psize[pn];
                continue;
            }
            switch (pk[i]) {
                case P_DEBRIS:
                case P_BLOOD:
                    pvz[i] -= 520 * dt;
                    pz[i] += pvz[i] * dt;
                    if (pz[i] <= 0) {
                        pz[i] = 0;
                        pvz[i] *= -0.25f;
                        pvx[i] *= 0.4f;
                        pvy[i] *= 0.4f;
                    }
                    break;
                case P_SPARK:
                    pvx[i] *= drag;
                    pvy[i] *= drag;
                    break;
                case P_DUST:
                    pvx[i] = pvx[i] * slow + windX * 6 * dt;
                    pvy[i] = pvy[i] * slow + windY * 6 * dt;
                    break;
                case P_SMOKE:
                    pz[i] += pvz[i] * dt;
                    pvz[i] *= slow;
                    break;
                case P_EMBER:
                    pz[i] += pvz[i] * dt;
                    pvx[i] += (float) Math.sin(page[i] * 5 + i) * 20 * dt;
                    break;
                default:
            }
            px[i] += pvx[i] * dt;
            py[i] += pvy[i] * dt;
            i++;
        }
        for (int i = 0; i < rn; ) {
            rage[i] += dt;
            if (rage[i] >= rlife[i]) {
                rn--;
                rx[i] = rx[rn];
                ry[i] = ry[rn];
                rrad[i] = rrad[rn];
                rage[i] = rage[rn];
                rlife[i] = rlife[rn];
                rmin[i] = rmin[rn];
                rcol[i] = rcol[rn];
            } else i++;
        }
        for (int k = 0; k < dCount; k++) dage[(dHead - 1 - k + DMAX) % DMAX] += dt;
        while (dCount > 0) {
            int oldest = (dHead - dCount + DMAX) % DMAX;
            if (dage[oldest] >= dlife[oldest]) dCount--;
            else break;
        }
        for (int i = 0; i < en; ) {
            eage[i] += dt;
            if (eage[i] >= elife[i]) {
                en--;
                ex[i] = ex[en];
                ey[i] = ey[en];
                eage[i] = eage[en];
                elife[i] = elife[en];
                eacc[i] = eacc[en];
                esize[i] = esize[en];
                continue;
            }
            // thick at first, thinning out as it burns down
            float rate = 6 * (1 - eage[i] / elife[i]) * Math.max(0.3f, spawnK);
            eacc[i] += rate * dt;
            while (eacc[i] >= 1) {
                eacc[i] -= 1;
                add(P_SMOKE, ex[i] + rr(-0.3f, 0.3f) * esize[i], ey[i] + rr(-0.3f, 0.3f) * esize[i], 0, windX * 25, windY * 25,
                        rr(50, 80), rr(4, 7), esize[i] * rr(0.8f, 1.3f));
            }
            i++;
        }
        for (int i = 0; i < bn; ) {
            bt[i] -= dt;
            if (bt[i] <= 0) {
                float x = bx[i], y = by[i], rad = brad[i];
                if (inView(x, y)) {
                    ring(x, y, rad * 2, 0.5f, 0xFFF0D8, 8);
                    add(P_FIRE, x, y, 0, 0, 0, 0, 0.6f, rad * 0.8f);
                    int deb = n(6);
                    for (int q = 0; q < deb; q++) {
                        float a = rr(0, 6.28f), s = rr(60, 200);
                        add(P_DEBRIS, x, y, 2, (float) Math.cos(a) * s, (float) Math.sin(a) * s, rr(120, 260), rr(1f, 2f), rr(1.2f, 2.2f));
                    }
                }
                decal(D_SCORCH, x, y, rad * 0.6f, 120);
                bn--;
                bx[i] = bx[bn];
                by[i] = by[bn];
                bt[i] = bt[bn];
                brad[i] = brad[bn];
            } else i++;
        }
        for (int i = 0; i < tn; ) {
            tage[i] += dt;
            if (tage[i] >= tlife[i]) {
                tn--;
                tText[i] = tText[tn];
                tx[i] = tx[tn];
                ty[i] = ty[tn];
                tage[i] = tage[tn];
                tlife[i] = tlife[tn];
                tcol[i] = tcol[tn];
            } else i++;
        }
        bannerT += dt;
        milestoneT += dt;
    }

    // ------------------------------------------------------------------ the dead falling

    /**
     * One of the dead just put down at (x, y) (the view calls this while the body is fresh): a puff of dust as it
     * hits the ground and the stain it leaves, which outlasts the body and fades. Each body once.
     */
    void died(int uid, float x, float y) {
        for (int k = 0; k < fell.length; k++) if (fell[k] == uid) return;
        fell[fellHead] = uid;
        fellHead = (fellHead + 1) % fell.length;
        if (fast) return;
        dust(x, y, n(2), 4);
        decal(D_STAIN, x + rr(-2, 2), y + rr(-2, 2), rr(4, 6), 75);
    }

    // ------------------------------------------------------------------ the player's own actions

    /** Something placed or painted at (x, y): a pop of particles and a ripple; col is the tool's colour. */
    void pop(float x, float y, float rad, int col) {
        ring(x, y, Math.max(rad, 20) * 1.6f, 0.5f, col, 26);
        ring(x, y, Math.max(rad, 20) * 0.9f, 0.35f, 0xFFFFFF, 14);
        int c = effects == 0 ? 4 : 8;
        for (int q = 0; q < c; q++) {
            float a = q * 6.28f / c + rr(-0.2f, 0.2f), s = rr(60, 120) + rad;
            add(P_SPARK, x, y, 0, (float) Math.cos(a) * s, (float) Math.sin(a) * s, 0, 0.3f, 1);
        }
    }

    /** The sound the game should play now (a Synth id), or -1; taken once. */
    int takeCue() {
        int c = cue;
        cue = -1;
        return c;
    }

    // ------------------------------------------------------------------ what the player should notice

    private void squads(World w) {
        if (fast) return;
        int ns = w.sq.list.size();
        if (sqId.length < ns) {
            int m = Math.max(ns, sqId.length * 2 + 8);
            int o = sqId.length;
            sqId = java.util.Arrays.copyOf(sqId, m);
            sqKills = java.util.Arrays.copyOf(sqKills, m);
            sqBurst = java.util.Arrays.copyOf(sqBurst, m);
            sqQuiet = java.util.Arrays.copyOf(sqQuiet, m);
            for (int k = o; k < m; k++) sqId[k] = -1;
        }
        for (int k = 0; k < ns; k++) {
            Squads.Squad s = w.sq.get(k);
            if (s == null) continue;
            if (sqId[k] != s.id) {
                sqId[k] = s.id;
                sqKills[k] = s.kills;
                sqBurst[k] = 0;
                sqQuiet[k] = 0;
                continue;
            }
            int d = s.kills - sqKills[k];
            sqKills[k] = s.kills;
            if (d > 0) {
                sqBurst[k] += d;
                sqQuiet[k] = 0;
                continue;
            }
            sqQuiet[k] += 0.25f;
            if (sqBurst[k] >= 8 && sqQuiet[k] >= 2.5f && s.alive && s.n > 0) {
                int m = s.mem[0];
                float x = w.e.x[m], y = w.e.y[m];
                if (w.sp.zombiesNear(w.e, x, y, 180, 1) == 0) {
                    if (popups >= 2 && inView(x, y) && z >= 0.15f) {
                        text("+" + sqBurst[k] + " cleared", x, y, 0xFFB8F0A0, 2.2f);
                        ring(x, y, 90, 0.6f, 0xB8F0A0, 18);
                    }
                    sqBurst[k] = 0;
                }
            }
            if (sqQuiet[k] > 12) sqBurst[k] = 0;
        }
    }

    private void hordes(World w) {
        List<Strategic.Horde> hs = w.strat.hordes;
        for (int k = 0; k < hs.size(); k++) {
            Strategic.Horde h = hs.get(k);
            Integer was = hordeSeen.get(h);
            if (h.alive) {
                if (was == null || h.count > was) hordeSeen.put(h, h.count);
                continue;
            }
            if (was == null) continue;
            hordeSeen.remove(h);
            // gone with none left (a horde that broke up into a town's streets still has its numbers)
            if (h.count <= 0 && was >= 150 && !fast) moment("Horde wiped out", h.x, h.y, 0xFFFFD27A);
        }
        if (hordeSeen.size() > hs.size()) hordeSeen.keySet().retainAll(new java.util.HashSet<Strategic.Horde>(hs));
    }

    private void news(World w) {
        List<News.Item> log = w.news.log;
        if (newsSeen > log.size()) newsSeen = log.size();
        int from = Math.max(newsSeen, log.size() - 20);
        for (int k = from; k < log.size(); k++) {
            News.Item it = log.get(k);
            if (it.kind == News.HEADLINE && it.text.endsWith(" has been retaken") && !fast)
                moment(it.text.substring(0, it.text.length() - " has been retaken".length()) + " retaken", it.x, it.y, 0xFF9FE8FF);
        }
        newsSeen = log.size();
    }

    /** An important moment: a banner, a ring over the place, and the fanfare (pop-ups Important only and All). */
    private void moment(String text, float x, float y, int col) {
        if (popups < 1) return;
        banner = text;
        bannerT = 0;
        bannerCol = col;
        cue = Synth.FANFARE;
        if (x >= 0) {
            ring(x, y, 900, 1.6f, col, 60);
            ring(x, y, 500, 1.1f, 0xFFFFFF, 40);
        }
    }

    private void streak(World w, float dt) {
        long k = w.stats.zombieKills;
        long d = k - killsSeen;
        killsSeen = k;
        if (fast || d <= 0 || d > 400) {
            // (fast-forward and counted sorties aren't a fight anyone watched)
            streakQuiet += dt;
            if (streakQuiet > 4) {
                streak = 0;
                streakShown = 0;
            }
            return;
        }
        streak += (int) d;
        streakQuiet = 0;
        if (streak == (int) d) streakAge = 0;
        streakAge += dt;
        if (streak >= 100 && streakShown < 100) {
            streakShown = 100;
            milestone = "Horde broken!";
            milestoneT = 0;
            if (popups >= 1) cue = Synth.FANFARE;
        } else if (streak >= 50 && streakShown < 50) {
            streakShown = 50;
            milestone = "Rampage";
            milestoneT = 0;
        } else if (streak >= 25 && streakShown < 25) streakShown = 25;
    }

    // ------------------------------------------------------------------ drawing

    /** On the ground, under the bodies: scorch marks and stains. */
    void ground(Gfx g, Camera cam) {
        if (dCount == 0 || z < 0.12f) return;
        for (int k = 0; k < dCount; k++) {
            int i = (dHead - 1 - k + DMAX) % DMAX;
            float x = dx[i], y = dy[i];
            if (!inView(x, y)) continue;
            float t = dage[i] / dlife[i];
            float fade = t < 0.7f ? 1 : (1 - t) / 0.3f;
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y), r = dr[i] * z;
            if (dk[i] == D_SCORCH) {
                if (r < 1.5f) continue;
                g.color(MapPainter.alpha(0xFF14100C, 0.45f * fade));
                g.fillCircle(sx, sy, r);
                g.color(MapPainter.alpha(0xFF0A0806, 0.5f * fade));
                g.fillCircle(sx, sy, r * 0.55f);
                if (r > 8 && effects > 0) {
                    // streaks thrown out from the middle
                    g.color(MapPainter.alpha(0xFF14100C, 0.35f * fade));
                    for (int q = 0; q < 7; q++) {
                        float a = q * 0.9f + i, l = r * (1.2f + 0.3f * ((q * 5 + i) % 3));
                        g.line(sx, sy, sx + (float) Math.cos(a) * l, sy + (float) Math.sin(a) * l, Math.max(1, r * 0.12f));
                    }
                }
            } else {
                if (z < 0.3f) continue;
                g.color(MapPainter.alpha(0xFF2A1A0E, 0.4f * fade));
                g.fillCircle(sx, sy, Math.max(r, 1.5f * dp));
            }
        }
    }

    /** Over everything on the map: particles, rings, afterburners, the words over squads. */
    void draw(Gfx g, Camera cam, WorldView v) {
        int W = g.width(), H = g.height();
        float margin = 40 * dp;
        // the Clean map style: no soft smoke, dust, glows, trails or blood (sparks, debris, embers and rings stay)
        boolean flat = v.clean;
        for (int i = 0; i < pn; i++) {
            byte kind = pk[i];
            if (flat && (kind == P_SMOKE || kind == P_DUST || kind == P_LIGHT || kind == P_FIRE || kind == P_TRAIL || kind == P_BLOOD)) continue;
            float sx = cam.toScreenX(px[i]), sy = cam.toScreenY(py[i]) - pz[i] * z;
            if (sx < -margin * 4 || sy < -margin * 4 || sx > W + margin * 4 || sy > H + margin * 4) continue;
            float t = page[i] / plife[i];
            switch (pk[i]) {
                case P_SPARK: {
                    float l = 0.05f * z;
                    g.color(((int) ((1 - t) * 255) << 24) | (t < 0.4f ? 0xFFF4C0 : 0xFFB040));
                    g.line(sx, sy, sx - pvx[i] * l, sy - pvy[i] * l, Math.max(1, 0.9f * dp));
                    break;
                }
                case P_DEBRIS: {
                    float s = Math.max(1.2f * dp, psize[i] * z);
                    g.color(((int) (Math.min(1, (1 - t) * 3) * 255) << 24) | 0x2A2622);
                    g.fillRect(sx - s / 2, sy - s / 2, s, s);
                    break;
                }
                case P_BLOOD: {
                    g.color(((int) (Math.min(1, (1 - t) * 2) * 220) << 24) | 0x7A0E0C);
                    g.fillCircle(sx, sy, Math.max(0.9f * dp, psize[i] * z));
                    break;
                }
                case P_DUST: {
                    float r = Math.max(2 * dp, psize[i] * z * (0.6f + t * 1.4f));
                    g.color(((int) ((1 - t) * (1 - t) * 110) << 24) | 0xA8987C);
                    g.fillCircle(sx, sy, r);
                    break;
                }
                case P_SMOKE: {
                    float r = Math.max(4 * dp, psize[i] * z * (0.6f + t * 1.6f));
                    float a = (t < 0.1f ? t * 10 : 1) * (1 - t) * 0.8f;
                    v.glow(g, v.smoke, sx, sy, r * 2.4f, a);
                    break;
                }
                case P_EMBER: {
                    float fl = 0.6f + 0.4f * (float) Math.sin(page[i] * 23 + i);
                    g.color(((int) ((1 - t) * fl * 255) << 24) | (t < 0.5f ? 0xFFD060 : 0xFF7020));
                    g.fillCircle(sx, sy, Math.max(0.8f * dp, 1.1f * z) * (1.2f - t * 0.6f));
                    break;
                }
                case P_TRAIL: {
                    float r = Math.max(1 * dp, psize[i] * z * (1 + t * 3));
                    g.color(((int) ((1 - t) * (1 - t) * 120) << 24) | 0xF4F6F8);
                    g.fillCircle(sx, sy, r);
                    break;
                }
                case P_LIGHT:
                    // (brighter by night, and no bigger than the screen needs close up)
                    v.glow(g, v.glowWarm, sx, sy, Math.min(Math.max(30 * dp, psize[i] * z * 2), 220 * dp), (1 - t) * (v.nightNow > 0.5f ? 0.9f : 0.7f));
                    break;
                case P_FIRE: {
                    // the fireball's afterglow: a hot core going to a dull red, rising
                    float r = Math.max(4 * dp, psize[i] * z * (0.8f + t * 0.6f));
                    v.glow(g, v.glowFire, sx, sy - t * r * 0.5f, r * 3, (1 - t) * 0.9f);
                    break;
                }
                default:
            }
        }
        for (int i = 0; i < rn; i++) {
            float t = rage[i] / rlife[i];
            float e = 1 - (1 - t) * (1 - t) * (1 - t);
            float sx = cam.toScreenX(rx[i]), sy = cam.toScreenY(ry[i]);
            float r = Math.max(rmin[i] * dp * e, rrad[i] * z * e);
            if (sx + r < 0 || sy + r < 0 || sx - r > W || sy - r > H) continue;
            g.color(((int) ((1 - t) * 200) << 24) | rcol[i]);
            g.strokeCircle(sx, sy, r, Math.max(1, (1 - t) * 3 * dp));
        }
        for (int k = 0; k < jn && !flat; k++) {
            float ca = (float) Math.cos(jh[k]), sa = (float) Math.sin(jh[k]);
            float sx = cam.toScreenX(jx[k] - ca * jl[k] * 0.5f), sy = cam.toScreenY(jy[k] - sa * jl[k] * 0.5f);
            float fl = 0.8f + 0.2f * (float) Math.sin(v.time * 40 + k);
            v.glow(g, v.glowFire, sx, sy, Math.max(10 * dp, jl[k] * 0.5f * z) * fl, 0.9f);
            v.glow(g, v.glowWhite, sx, sy, Math.max(5 * dp, jl[k] * 0.2f * z), 0.9f);
        }
        for (int i = 0; i < tn; i++) {
            float t = tage[i] / tlife[i];
            float sx = cam.toScreenX(tx[i]), sy = cam.toScreenY(ty[i]) - (14 + 26 * t) * dp;
            float pop = t < 0.12f ? 0.7f + 2.5f * t : 1;
            float a = t < 0.75f ? 1 : (1 - t) / 0.25f;
            g.color(MapPainter.alpha(tcol[i], a));
            g.textHalo(tText[i], sx, sy, 13 * dp * pop, Gfx.ALIGN_CENTER, true, MapPainter.alpha(0xFF000000, 0.8f * a), 2.5f * dp);
        }
    }

    /**
     * The interface's part, inside the map area the bars leave free: the banner for an important moment (pop-ups
     * Important only and All), and the kill streak small in a top corner (All), with its milestones.
     */
    void hud(Gfx g, float l, float t, float r, float b, float d) {
        if (popups >= 1 && banner != null && bannerT < 3.2f) {
            float a = bannerT < 0.2f ? bannerT / 0.2f : bannerT > 2.6f ? (3.2f - bannerT) / 0.6f : 1;
            float s = (reduceMotion ? 1 : bannerT < 0.25f ? 0.8f + bannerT : 1) * 20 * d;
            float cy = t + (b - t) * 0.26f;
            g.color(MapPainter.alpha(bannerCol, a));
            g.textHalo(banner, (l + r) / 2, cy, s, Gfx.ALIGN_CENTER, true, MapPainter.alpha(0xFF000000, 0.85f * a), 3 * d);
        }
        if (popups < 1) return;
        boolean showStreak = popups >= 2 && streak >= 15 && streakQuiet < 4;
        boolean showMile = milestone != null && milestoneT < 2.2f && (popups >= 2 || streakShown >= 100);
        if (!showStreak && !showMile) return;
        float x = r - 12 * d, y = t + 22 * d;
        float a = showStreak ? Math.min(1, (4 - streakQuiet) / 1f) : 1;
        if (showStreak) {
            String s = streak + " down";
            g.color(MapPainter.alpha(streak >= 100 ? 0xFFFFC060 : 0xFFFFFFFF, a * 0.9f));
            g.textHalo(s, x, y, 13 * d, Gfx.ALIGN_RIGHT, true, MapPainter.alpha(0xFF000000, 0.7f * a), 2 * d);
            y += 18 * d;
        }
        if (showMile) {
            float ma = milestoneT < 1.6f ? 1 : (2.2f - milestoneT) / 0.6f;
            float ms = (reduceMotion || milestoneT > 0.15f ? 1 : 0.8f + milestoneT * 1.3f) * 15 * d;
            g.color(MapPainter.alpha(0xFFFF9A40, ma));
            g.textHalo(milestone, x, y, ms, Gfx.ALIGN_RIGHT, true, MapPainter.alpha(0xFF000000, 0.8f * ma), 2.5f * d);
        }
    }

    /** For tests: particles alive, decals on the ground. */
    int particles() {
        return pn;
    }

    int decals() {
        return dCount;
    }

    private static float clamp01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }
}
