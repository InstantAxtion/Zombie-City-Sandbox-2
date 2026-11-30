package com.instantaxtion.zcs2;

/**
 * Civilians on the streets: out on errands, fleeing the dead, heading for shelter or an evacuation point.
 * Runs in parallel: reads anything, writes only its own entity's slot.
 */
final class CivAI {
    static final byte S_WANDER = 0, S_FLEE = 1, S_SHELTER = 2, S_EVAC = 3, S_HOME = 4, S_PLAYER = 5, S_MILITIA = 6, S_ERRAND = 7;
    static final int I_ENTER = 20, I_EVAC = 21;
    private final World w;

    CivAI(World w) {
        this.w = w;
    }

    void think(int i, Parallel.Scratch s) {
        Ents e = w.e;
        if (i == w.playerEnt) {
            w.combat.playerThink(i, s);
            return;
        }
        if ((e.flags[i] & Ents.F_CREW) != 0) {
            // a firefighter or paramedic on foot: by its service's orders
            w.services.crewThink(i, s, this);
            return;
        }
        if ((e.flags[i] & Ents.F_PATIENT) != 0 && w.sp.nearestZombie(e, e.x[i], e.y[i], 150) < 0) {
            // hurt, and an ambulance on its way: they wait for it
            e.dvx[i] = 0;
            e.dvy[i] = 0;
            return;
        }
        if ((e.flags[i] & Ents.F_COMPANION) != 0) {
            // with the survivor: by their orders (Survival)
            w.surv.companionThink(i, s);
            return;
        }
        if (e.aimT[i] > 0) e.aimT[i] -= World.DT;
        // think on alternate steps; between thinks keep going the same way
        if (((w.tick + i) & 1) != 0) return;
        if (e.state[i] == S_MILITIA) {
            militia(i, s);
            return;
        }
        float dt = World.DT * 2;
        Content.Unit u = w.unitOf(i);
        float x = e.x[i], y = e.y[i];
        int z = w.sp.nearestZombie(e, x, y, 150 * w.rules.fleeSight());
        float speed = u.walk;
        float dirX = 0, dirY = 0;
        // who they are, and whether the camera is close enough for the finer touches (the LOD: see World.closeUp)
        boolean near = w.closeUp(x, y);
        boolean life = w.lifelike;
        boolean old = life && u.weapon == null && Traits.elderly(e.uid[i]);
        boolean bitten = life && (e.flags[i] & Ents.F_INFECTED) != 0;
        byte pose = Ents.PO_NONE;
        if (z >= 0) {
            float dx = x - e.x[z], dy = y - e.y[z];
            float d = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
            if (near && reacts(i, u, d, dx, dy, dt)) return;
            e.state[i] = S_FLEE;
            e.flags[i] |= Ents.F_FLEEING;
            e.timer[i] = 7;
            dirX = dx / d;
            dirY = dy / d;
            awayFromAll(i, x, y, dirX, dirY, s.f);
            dirX = s.f[0];
            dirY = s.f[1];
            speed = u.run;
            // armed survivors make a stand when they can: against one or two they hold their ground, backing off a
            // little as they shoot; against more they run (and shoot over their shoulder)
            if (u.weapon != null && e.ammo[i] > 0 && d < u.weapon.range * 0.8f && e.aimT[i] <= 0) {
                e.intent[i] = Combat.I_SHOOT;
                e.intentArg[i] = z;
            }
            if (life && u.weapon != null && e.ammo[i] > 0 && d > 22 && d < u.weapon.range * 0.9f && w.sp.zombiesNear(e, x, y, 90, 3) <= 2) {
                e.face[i] = World.fastAtan2(-dy, -dx);
                e.pose[i] = Ents.PO_AIM;
                steer(i, dirX, dirY, u.walk * 0.3f, s);
                return;
            }
            pose = Ents.PO_PANIC;
            // run for somewhere well away from it (never back past it to where I was going)
            float sx = e.gx[i] - x, sy = e.gy[i] - y, sl = (float) Math.sqrt(sx * sx + sy * sy);
            if (sl < 30 || sx * dirX + sy * dirY < 0.5f * sl) fleeGoal(i, dirX, dirY);
            sx = e.gx[i] - x;
            sy = e.gy[i] - y;
            sl = (float) Math.sqrt(sx * sx + sy * sy);
            if (sl > 20 && d > 50 && sx * dirX + sy * dirY > 0) {
                dirX = dirX * 0.6f + sx / sl * 0.4f;
                dirY = dirY * 0.6f + sy / sl * 0.4f;
            }
        } else {
            // panic spreads: someone running past, or the street's word of the dead (screams, sirens: the sector's
            // panic), and those strolling or about their day go too
            byte st = e.state[i];
            if (life && (st == S_WANDER || st == S_ERRAND) && u.weapon == null) {
                if (caught(i, x, y, s)) {
                    pose = Ents.PO_PANIC;
                } else if (w.sec.panic[w.r.sectorOfPx(x, y)] > 0.3f) {
                    e.state[i] = S_HOME;
                    pickShelter(i, s);
                }
            }
            switch (e.state[i]) {
                case S_FLEE: {
                    e.timer[i] -= dt;
                    // a family runs together: after whoever leads it
                    // (only where the leader is and how it moves: the move phase writes those, never a think)
                    int ld = leader(i);
                    if (ld >= 0 && e.timer[i] > 0) {
                        e.gx[i] = e.x[ld] + e.vx[ld] * 0.6f;
                        e.gy[i] = e.y[ld] + e.vy[ld] * 0.6f;
                    }
                    float sx = e.gx[i] - x, sy = e.gy[i] - y;
                    if (e.timer[i] <= 0) {
                        int settle = w.sec.settlement[w.r.sectorOfPx(x, y)];
                        if (settle >= 0 && w.gov.evacuating(settle)) {
                            e.state[i] = S_EVAC;
                            float[] p = w.strat.evacPoint(settle);
                            e.gx[i] = p[0];
                            e.gy[i] = p[1];
                        } else {
                            e.state[i] = S_SHELTER;
                            pickShelter(i, s);
                        }
                    }
                    float sl = (float) Math.sqrt(sx * sx + sy * sy);
                    if (sl > 1) {
                        dirX = sx / sl;
                        dirY = sy / sl;
                    }
                    speed = u.run * 0.8f;
                    break;
                }
                case S_WANDER: {
                    e.timer[i] -= dt;
                    float sx = e.gx[i] - x, sy = e.gy[i] - y, sl = (float) Math.sqrt(sx * sx + sy * sy);
                    if (sl < 12 || e.timer[i] % 15 < dt) {
                        // somewhere else nearby, preferring pavements
                        for (int a = 0; a < 6; a++) {
                            float ang = Rng.unit(w.seed, e.uid[i], w.tick + a) * 6.283f;
                            float rad = 60 + Rng.unit(w.seed, e.uid[i], w.tick + a + 99) * 140;
                            float tx = x + (float) Math.cos(ang) * rad, ty = y + (float) Math.sin(ang) * rad;
                            // (never somewhere past the active chunks: a walker at their edge read a page that wasn't
                            // there, in the parallel think, and the step failed)
                            if (!w.act.activePx(tx, ty)) continue;
                            int t = w.r.tileAtPx(tx, ty);
                            if (t == Tile.PAVEMENT || t == Tile.PLAZA || t == Tile.PARK || t == Tile.YARD || (a > 3 && Tile.walkable(t))) {
                                e.gx[i] = tx;
                                e.gy[i] = ty;
                                break;
                            }
                        }
                    }
                    // (a curfew, or martial law's enforced one, sends everyone in the street home)
                    if (e.timer[i] <= 0 || w.gov.streetsClosed()) {
                        e.state[i] = S_HOME;
                        pickShelter(i, s);
                    }
                    if (sl > 1) {
                        dirX = sx / sl;
                        dirY = sy / sl;
                    }
                    speed = u.walk * 0.8f;
                    break;
                }
                case S_ERRAND: {
                    // somewhere to be (Life): to that door and in; with company, keeping with whoever leads
                    e.timer[i] -= dt;
                    int ld = leader(i);
                    float sx = e.gx[i] - x, sy = e.gy[i] - y, sl = (float) Math.sqrt(sx * sx + sy * sy);
                    if (sl < 10) {
                        e.intent[i] = I_ENTER;
                        break;
                    }
                    if (e.timer[i] <= 0 || w.gov.streetsClosed()) {
                        e.state[i] = S_HOME;
                        pickShelter(i, s);
                    }
                    dirX = sx / sl;
                    dirY = sy / sl;
                    speed = u.walk * 0.85f;
                    if (ld >= 0) {
                        // a step behind and beside them, not on top: slow when close, catch up when not
                        float lx = e.x[ld] - x, ly = e.y[ld] - y, l = (float) Math.sqrt(lx * lx + ly * ly);
                        if (l > 16) {
                            dirX = lx / l * 0.7f + dirX * 0.3f;
                            dirY = ly / l * 0.7f + dirY * 0.3f;
                            speed = u.walk * (l > 40 ? 1.3f : 1f);
                        } else if (l < 9) speed = u.walk * 0.6f;
                    }
                    break;
                }
                case S_SHELTER:
                case S_HOME: {
                    float sx = e.gx[i] - x, sy = e.gy[i] - y, sl = (float) Math.sqrt(sx * sx + sy * sy);
                    if (sl < 10) {
                        e.intent[i] = I_ENTER;
                        break;
                    }
                    dirX = sx / sl;
                    dirY = sy / sl;
                    speed = e.state[i] == S_SHELTER ? u.run * 0.7f : u.walk;
                    if (e.state[i] == S_SHELTER && near) pose = Ents.PO_PANIC;
                    // the shelter filled with the dead meanwhile: find another
                    if (w.sec.zIn[w.r.sectorOfPx(e.gx[i], e.gy[i])] > 0 && Rng.unit(w.seed, w.tick, i) < 0.1f) pickShelter(i, s);
                    break;
                }
                case S_EVAC: {
                    float sx = e.gx[i] - x, sy = e.gy[i] - y, sl = (float) Math.sqrt(sx * sx + sy * sy);
                    if (sl < 40) {
                        e.intent[i] = I_EVAC;
                        break;
                    }
                    dirX = sx / sl;
                    dirY = sy / sl;
                    speed = u.walk * 1.2f;
                    // nearly there: waving to be seen, pressing on with the crowd
                    if (near && sl < 160) {
                        pose = Ents.PO_WAVE;
                        speed = u.walk * 0.8f;
                    }
                    break;
                }
                default:
            }
            // someone bitten close by and nothing dead in sight: some stop to help them (and kneel by them)
            if (near && !bitten && !old && u.weapon == null && Traits.helps(e.uid[i]) && e.state[i] != S_EVAC) {
                int p = woundedNear(i, x, y);
                if (p >= 0) {
                    float hx = e.x[p] - x, hy = e.y[p] - y, hl = (float) Math.sqrt(hx * hx + hy * hy) + 0.01f;
                    e.intent[i] = 0;
                    if (hl < 9) {
                        e.face[i] = World.fastAtan2(hy, hx);
                        e.pose[i] = Ents.PO_KNEEL;
                        e.dvx[i] = 0;
                        e.dvy[i] = 0;
                        return;
                    }
                    dirX = hx / hl;
                    dirY = hy / hl;
                    speed = u.run * 0.7f;
                }
            }
        }
        // the old are slower on their feet; the bitten stagger
        if (old) speed *= 0.7f;
        if (bitten) {
            speed *= 0.85f;
            if (near) pose = Ents.PO_HURT;
        }
        e.pose[i] = near ? pose : Ents.PO_NONE;
        steer(i, dirX, dirY, speed, s);
    }

    /**
     * The first moment of seeing the dead, close to the camera: some freeze in shock for a second or two before they
     * run (e.timer over 7 is the shock left: a flight's own timer is 7 at most). True if that is all this think does.
     */
    private boolean reacts(int i, Content.Unit u, float d, float dx, float dy, float dt) {
        Ents e = w.e;
        if (u.weapon != null || d < 28) return false;
        float shock = 0;
        if (e.state[i] == S_FLEE) {
            if (e.timer[i] > 7) shock = e.timer[i];
        } else if (Traits.freezes(e.uid[i])) shock = 7 + Traits.freezeTime(e.uid[i]);
        if (shock <= 7) return false;
        e.state[i] = S_FLEE;
        e.flags[i] |= Ents.F_FLEEING;
        e.timer[i] = shock - dt;
        e.face[i] = World.fastAtan2(-dy, -dx);
        e.pose[i] = Ents.PO_FREEZE;
        e.dvx[i] = 0;
        e.dvy[i] = 0;
        return true;
    }

    /**
     * Someone close by running flat out (fleeing: the only way people move that fast on foot): hurry for the nearest
     * safe door too (on the pavements, as people do: not out into the traffic after them). True if so. Reads only
     * where the others are and how they move (the move phase writes those, never a think).
     */
    private boolean caught(int i, float x, float y, Parallel.Scratch scr) {
        Ents e = w.e;
        Spatial sp = w.sp;
        int[] L = sp.lList;
        // (the cells within reach: 50 px of a 64 px cell is at most the 2 x 2 round it; a few people looked at)
        int cx0 = Math.max(0, (int) ((x - 50) / Spatial.CELL)), cx1 = Math.min(sp.cw - 1, (int) ((x + 50) / Spatial.CELL));
        int cy0 = Math.max(0, (int) ((y - 50) / Spatial.CELL)), cy1 = Math.min(sp.ch - 1, (int) ((y + 50) / Spatial.CELL));
        int n = 0;
        for (int cy = cy0; cy <= cy1; cy++)
            for (int cx = cx0; cx <= cx1; cx++) {
                int cell = sp.cell(cx, cy);
                for (int j = sp.lStart[cell]; j < sp.lEnd[cell] && n < 8; j++) {
                    int o = L[j];
                    if (o == i || e.kind[o] != Ents.CIV) continue;
                    n++;
                    float vx = e.vx[o], vy = e.vy[o], v2 = vx * vx + vy * vy;
                    if (v2 < PANIC_SPEED * PANIC_SPEED) continue;
                    float ddx = e.x[o] - x, ddy = e.y[o] - y;
                    if (ddx * ddx + ddy * ddy > 50 * 50) continue;
                    e.state[i] = S_SHELTER;
                    pickShelter(i, scr);
                    return true;
                }
            }
        return false;
    }

    /**
     * How fast someone on foot must be going to read as fleeing: a civilian runs at 34 when the dead are in sight,
     * walks at 18. Those who only caught the panic hurry for shelter at 24 (see S_SHELTER), under it: the panic
     * spreads one hand on, not across the whole town.
     */
    static final float PANIC_SPEED = 30;

    /** A bitten person (not one of the dead yet) within a few steps, in this cell; else -1. */
    private int woundedNear(int i, float x, float y) {
        Ents e = w.e;
        int cell = w.sp.cellOf(x, y);
        int[] L = w.sp.lList;
        int n = 0;
        for (int j = w.sp.lStart[cell]; j < w.sp.lEnd[cell] && n < 8; j++) {
            int o = L[j];
            n++;
            if (o == i || e.kind[o] != Ents.CIV || (e.flags[o] & (Ents.F_INFECTED | Ents.F_COMPANION | Ents.F_CREW)) != Ents.F_INFECTED) continue;
            float ddx = e.x[o] - x, ddy = e.y[o] - y;
            if (ddx * ddx + ddy * ddy < 60 * 60) return o;
        }
        return -1;
    }

    /**
     * Whoever leads this one's family or group (Life), if still about and near; else -1. Reads only what no think
     * writes (where they are, what they are, the leader's mark), so it is the same on any number of threads.
     */
    private int leader(int i) {
        Ents e = w.e;
        int ld = e.target[i];
        if (ld < 0 || ld == i || ld >= e.top || e.kind[i] != Ents.CIV) return -1;
        if (e.loc[ld] != Ents.FREE || e.kind[ld] != Ents.CIV || (e.flags[ld] & Ents.F_LEADER) == 0) return -1;
        float dx = e.x[ld] - e.x[i], dy = e.y[ld] - e.y[i];
        return dx * dx + dy * dy < 200 * 200 ? ld : -1;
    }

    /** An armed resident holding their street: shoot what comes, step back from what gets close. */
    private void militia(int i, Parallel.Scratch s) {
        Ents e = w.e;
        Content.Unit u = w.unitOf(i);
        float x = e.x[i], y = e.y[i];
        float range = u.weapon != null ? u.weapon.range : 120;
        int z = w.sp.nearestZombie(e, x, y, range);
        float dirX = 0, dirY = 0, speed = 0;
        e.pose[i] = z >= 0 ? Ents.PO_AIM : Ents.PO_NONE;
        if (z >= 0) {
            float dx = e.x[z] - x, dy = e.y[z] - y, d = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
            e.face[i] = (float) Math.atan2(dy, dx);
            if (d < 24 || e.ammo[i] <= 0) {
                dirX = -dx / d;
                dirY = -dy / d;
                speed = u.run;
                if (e.ammo[i] <= 0) e.state[i] = S_FLEE;
            } else if (e.aimT[i] <= 0 && (d < 48 || w.r.lineOfSight(x, y, e.x[z], e.y[z]))) {
                e.intent[i] = Combat.I_SHOOT;
                e.intentArg[i] = z;
            }
        } else {
            float gx = e.gx[i] - x, gy = e.gy[i] - y, gd = (float) Math.sqrt(gx * gx + gy * gy);
            if (gd > 20) {
                dirX = gx / gd;
                dirY = gy / gd;
                speed = u.walk;
            }
        }
        steer(i, dirX, dirY, speed, s);
    }

    /** Away from every one of the dead close by (the nearest counting most), into out[0..1]. */
    private void awayFromAll(int i, float x, float y, float nx, float ny, float[] out) {
        Ents e = w.e;
        Spatial sp = w.sp;
        float ax = 0, ay = 0;
        int seen = 0;
        int x0 = Math.max(0, (int) ((x - 150) / Spatial.CELL)), x1 = Math.min(sp.cw - 1, (int) ((x + 150) / Spatial.CELL));
        int y0 = Math.max(0, (int) ((y - 150) / Spatial.CELL)), y1 = Math.min(sp.ch - 1, (int) ((y + 150) / Spatial.CELL));
        for (int cy = y0; cy <= y1 && seen < 40; cy++)
            for (int cx = x0; cx <= x1 && seen < 40; cx++) {
                int c = sp.cell(cx, cy);
                for (int j = sp.zStart[c]; j < sp.zEnd[c] && seen < 40; j++) {
                    int o = sp.zList[j];
                    float dx = x - e.x[o], dy = y - e.y[o], d2 = dx * dx + dy * dy;
                    if (d2 > 150 * 150) continue;
                    d2 = Math.max(d2, 16);
                    ax += dx / d2;
                    ay += dy / d2;
                    seen++;
                }
            }
        float l = (float) Math.sqrt(ax * ax + ay * ay);
        if (l < 1e-6f) {
            out[0] = nx;
            out[1] = ny;
        } else {
            out[0] = ax / l;
            out[1] = ay / l;
        }
    }

    /** A point about 250 px away from the dead (along the way away from them, or as near to it as is open). */
    private void fleeGoal(int i, float ax, float ay) {
        Ents e = w.e;
        float x = e.x[i], y = e.y[i];
        float[] turns = {0, 0.5f, -0.5f, 1.0f, -1.0f, 1.4f, -1.4f};
        for (float t : turns) {
            float c = (float) Math.cos(t), sn = (float) Math.sin(t);
            float rx = ax * c - ay * sn, ry = ax * sn + ay * c;
            for (float rad = 250; rad >= 90; rad -= 80) {
                float tx = x + rx * rad, ty = y + ry * rad;
                if (w.r.walkablePx(tx, ty) && w.sp.zombiesNear(e, tx, ty, 80, 1) == 0) {
                    e.gx[i] = tx;
                    e.gy[i] = ty;
                    return;
                }
            }
        }
        e.gx[i] = x + ax * 120;
        e.gy[i] = y + ay * 120;
    }

    /** The nearest door in a sector free of the dead, not past the dead nearby. */
    private void pickShelter(int i, Parallel.Scratch scr) {
        Ents e = w.e;
        int s0 = w.r.sectorOfPx(e.x[i], e.y[i]);
        float bd = Float.MAX_VALUE;
        float bx = e.x[i], by = e.y[i];
        int zt = w.sp.nearestZombie(e, e.x[i], e.y[i], 300);
        float zx = zt >= 0 ? e.x[zt] - e.x[i] : 0, zy = zt >= 0 ? e.y[zt] - e.y[i] : 0;
        for (int d = -1; d < 8; d++) {
            int s = d < 0 ? s0 : w.sec.neighbour(s0, d);
            if (s < 0 || w.sec.zIn[s] > 0 || w.sp.secZ[s] > 2) continue;
            int[] bl = w.secBuildings[s];
            int step = Math.max(1, bl.length / 24);
            for (int k = 0; k < bl.length; k += step) {
                int b = bl[k];
                float ddx = w.r.doorX(b), ddy = w.r.doorY(b), dx = ddx - e.x[i], dy = ddy - e.y[i], dd = dx * dx + dy * dy;
                if (d >= 0) dd += 200 * 200;
                if (zt >= 0 && dx * zx + dy * zy > 0) dd += 400 * 400; // that way is towards the dead
                if (dd < bd) {
                    bd = dd;
                    bx = ddx;
                    by = ddy;
                }
            }
        }
        e.gx[i] = bx;
        e.gy[i] = by;
    }

    /** The turns tried, nearest the way first, and their cosines and sines (worked out once, not per step per person). */
    private static final float[] TURNS = {0, 0.6f, -0.6f, 1.2f, -1.2f, 1.9f, -1.9f, 2.6f, -2.6f};
    private static final float[] TURN_COS = new float[TURNS.length], TURN_SIN = new float[TURNS.length];
    static {
        for (int k = 0; k < TURNS.length; k++) {
            TURN_COS[k] = (float) Math.cos(TURNS[k]);
            TURN_SIN[k] = (float) Math.sin(TURNS[k]);
        }
    }

    /** Heads along (dx, dy), feeling round obstacles, keeping a little space from others. */
    void steer(int i, float dx, float dy, float speed, Parallel.Scratch s) {
        Ents e = w.e;
        float x = e.x[i], y = e.y[i];
        if (dx == 0 && dy == 0) {
            e.dvx[i] = 0;
            e.dvy[i] = 0;
            return;
        }
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        dx /= len;
        dy /= len;
        float ox = dx, oy = dy;
        for (int k = 0; k < TURNS.length; k++) {
            float c = TURN_COS[k], sn = TURN_SIN[k];
            float rx = dx * c - dy * sn, ry = dx * sn + dy * c;
            if (w.r.walkableResidentPx(x + rx * 12, y + ry * 12)) { // (a page off the active set counts as blocked, as the think phase must)
                ox = rx;
                oy = ry;
                break;
            }
        }
        // keep a little apart from the people next to you
        float px = 0, py = 0;
        int cell = w.sp.cellOf(x, y);
        int[] L = w.sp.lList;
        int n = 0;
        for (int j = w.sp.lStart[cell]; j < w.sp.lEnd[cell] && n < 6; j++) {
            int o = L[j];
            if (o == i) continue;
            float ddx = x - e.x[o], ddy = y - e.y[o], d2 = ddx * ddx + ddy * ddy;
            if (d2 < 64 && d2 > 0.01f) {
                float d = (float) Math.sqrt(d2);
                px += ddx / d * (8 - d);
                py += ddy / d * (8 - d);
                n++;
            }
        }
        e.dvx[i] = ox * speed + px * 3;
        e.dvy[i] = oy * speed + py * 3;
    }
}
