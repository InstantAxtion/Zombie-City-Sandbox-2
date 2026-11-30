package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Battles: where police stations and army formations meet the dead, the fight is followed as one battle with an arc.
 * Contact, a sustained firefight, a crisis (ammunition low, the line thinning, far outnumbered), then reinforcements
 * and a counter-attack, or a rout. Troops in contact dig in (sandbags on screen, fewer losses as numbers), fall back
 * a stage when the line breaks, and hordes facing a held line come on in waves and work round its flanks
 * (Strategic.hordes asks wave()). Everything here is numbers, so it costs the same at any scale; the streets on
 * screen still fight person by person.
 *
 * With the rule battleArc at 0 it only watches (and changes nothing): that is how the battles before it are measured.
 */
public final class Battles extends Module {
    public static final int CONTACT = 0, FIREFIGHT = 1, CRISIS = 2, RELIEF = 3, ROUT = 4;
    public static final String[] PHASES = {"Contact", "Firefight", "Crisis", "Reinforced", "Routed"};
    public static final int OPEN = 0, HELD = 1, LOST = 2, BROKEN_OFF = 3;
    public static final String[] RESULTS = {"ongoing", "held", "lost", "broken off"};

    public static final class Battle {
        public int id, phase, result, settlement = -1;
        public float x, y, start, last, phaseT;
        /** The dead and the armed in it now, and the most of each at once. */
        public int z, armed, peakZ, peakArmed, crisisArmed;
        /** Stages fallen back, waves the dead came on in, counter-attacks. */
        public int fallbacks, waves, counters;
        public boolean policeOnly;
        /** It broke (routed) at some point; and came back from a crisis or a rout with reinforcements. */
        public boolean routed, comeback;

        public float length() {
            return last - start;
        }
    }

    public final List<Battle> live = new ArrayList<Battle>();
    /** Finished battles, the latest last (the last 64 kept). */
    public final List<Battle> done = new ArrayList<Battle>();
    private int nextId = 1;
    /** Per facility: how well dug in (0..1), and the game time it last fell back. */
    private float[] dig = new float[0], fellBackT = new float[0];
    private float scanT;
    /** When the first battle of this crisis began (NONE: none yet), for the chain of response. */
    public float firstT = NONE, quietT;
    static final float NONE = -1e9f;

    /** Has this crisis's first battle begun? */
    public boolean begun() {
        return firstT > NONE / 2;
    }
    private final boolean[] sandbagged = new boolean[4096];

    static final float JOIN_DEF = 1200, END_AFTER = 30, MIN_Z = 20;

    /** How close two places in contact must be to be one battle (px). */
    float join() {
        return w.rule("battleJoin", JOIN_DEF);
    }

    public Battles(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "battles";
    }

    /** Does the battle arc change the fight (or only watch it)? */
    public boolean on() {
        return w.rule("battleArc", 1) > 0;
    }

    private void ensure() {
        int n = w.r.facilities.size();
        if (dig.length < n) {
            dig = java.util.Arrays.copyOf(dig, n + 16);
            float[] fb = java.util.Arrays.copyOf(fellBackT, n + 16);
            for (int k = fellBackT.length; k < fb.length; k++) fb[k] = -1e9f;
            fellBackT = fb;
        }
    }

    // ------------------------------------------------------------------ what the fight asks

    /** Losses taken by the people at a facility in contact: fewer the better dug in. */
    public float lossMul(Region.Facility f) {
        if (!on() || f.id >= dig.length) return 1;
        Battle b = at(f.x, f.y);
        float m = 1 - 0.55f * dig[f.id];
        if (b != null && b.phase == RELIEF) m *= 0.7f;
        return m;
    }

    /** Killing power at a facility in contact: shaken in a crisis, surging in a counter-attack. */
    public float killMul(Region.Facility f) {
        if (!on()) return 1;
        Battle b = at(f.x, f.y);
        if (b == null) return 1;
        if (b.phase == CRISIS) return 0.8f;
        if (b.phase == RELIEF) return 1.5f;
        return 1;
    }

    /**
     * How far the response has come (the battle arc): 1, the police (and the state police); 2, the National Guard,
     * guardDelay game seconds after the first contact; 3, the regular army with its armour, guns and air, armyDelay
     * after it. Without the arc (or before any battle, in a war the army was already in), 3.
     */
    public int stage() {
        if (!on()) return 3;
        if (!begun()) return 1;
        float t = (float) w.time - firstT;
        return t >= w.rule("armyDelay", 360) ? 3 : t >= w.rule("guardDelay", 120) ? 2 : 1;
    }

    /** The live battle round (x, y), or null. */
    public Battle at(float x, float y) {
        for (int k = 0; k < live.size(); k++) {
            Battle b = live.get(k);
            float dx = b.x - x, dy = b.y - y;
            if (dx * dx + dy * dy < join() * join()) return b;
        }
        return null;
    }

    /**
     * A horde of count reaching sector s: how many of it come on now. Against a held line (a battle there past first
     * contact) a big horde surges in waves, a third at a time, and the rest gathers for the next; count otherwise.
     */
    public int wave(Strategic.Horde h, int s) {
        if (!on() || h.count < w.rule("waveMin", 600)) return h.count;
        Battle b = at(w.sec.cx(s), w.sec.cy(s));
        if (b == null || b.phase == ROUT || b.armed <= 0) return h.count;
        b.waves++;
        if (b.waves == 1 || b.waves % 4 == 0)
            radio("wave:" + key(b), "The dead surge at the line" + near(b) + " — about " + News.num(h.count) + " more massing behind", b.x, b.y, News.LOSS, 720);
        return Math.max((int) w.rule("waveMin", 600) / 3, h.count / 3);
    }

    // ------------------------------------------------------------------ every second

    @Override
    public void update(float dt) {
        ensure();
        scanT -= dt;
        boolean on = on();
        if (scanT > 0) {
            if (on) digIn(dt, false);
            return;
        }
        float step = Math.max(dt, 2 - scanT);
        scanT = 2;
        Sectors sec = w.sec;
        for (int k = 0; k < live.size(); k++) live.get(k).armed = 0;
        // the chain of response starts at the first contact, and starts again after six quiet hours
        if (live.isEmpty()) {
            quietT += step;
            if (quietT > 360 && begun()) {
                firstT = NONE;
            }
        } else {
            quietT = 0;
            if (!begun()) {
                firstT = (float) w.time;
            }
        }
        // every station and formation in contact
        for (Region.Facility f : w.r.facilities) {
            if (f.pool == null || !w.strat.online(f.id)) continue;
            boolean hq = f.kind == Region.F_HQ;
            Forces.Formation fm = hq ? w.forces.formationOf(f) : null;
            if (hq && (fm == null || !fm.alive || Forces.travelling(fm))) continue;
            int faction = hq ? fm.faction : f.kind == Region.F_POLICE || f.kind == Region.F_PRISON ? Ents.COP : Ents.SOLDIER;
            int armed = w.forces.armedAt(f, faction) + (fm != null ? fm.deployed : 0);
            if (armed <= 0) continue;
            int z = deadAround(f.x, f.y, hq ? 2 : 1);
            if (z < MIN_Z) continue;
            Battle b = at(f.x, f.y);
            if (b == null) {
                b = new Battle();
                b.id = nextId++;
                b.x = f.x;
                b.y = f.y;
                b.start = b.last = b.phaseT = (float) w.time;
                b.policeOnly = true;
                b.settlement = sec.settlement[w.r.sectorOfPx(f.x, f.y)];
                live.add(b);
                radio("battle:" + key(b), (faction == Ents.COP ? "Police" : fm != null ? fm.name : "Soldiers") + " in contact" + near(b), b.x, b.y, News.COMMAND, 1440);
            }
            b.last = (float) w.time;
            b.armed += armed;
            if (faction != Ents.COP) b.policeOnly = false;
        }
        for (int k = live.size() - 1; k >= 0; k--) {
            Battle b = live.get(k);
            b.z = deadAround(b.x, b.y, 2);
            b.armed += w.sp != null ? armedOnMap(b) : 0;
            b.peakZ = Math.max(b.peakZ, b.z);
            b.peakArmed = Math.max(b.peakArmed, b.armed);
            if (w.time - b.last > END_AFTER || b.armed <= 0 && w.time - b.last > 10) {
                // held: the dead there are gone; lost: the line broke, or fell back and never came back, or was bled
                // white; broken off: the defenders were sent elsewhere with the fight undecided
                // (the dead there gone, or thinned to a remnant of what came on: held)
                boolean broke = b.routed && !b.comeback || b.fallbacks > 1 && !b.comeback;
                if (!broke && (b.z < MIN_Z || b.z < b.peakZ * 0.15f)) b.result = HELD;
                else if (broke || b.armed < b.peakArmed * 0.4f) b.result = LOST;
                else b.result = BROKEN_OFF;
                live.remove(k);
                done.add(b);
                if (done.size() > 64) done.remove(0);
                if (b.length() > 60)
                    radio("battleEnd:" + key(b), (b.result == HELD ? "The line held" : b.result == LOST ? "The line was lost" : "The fighting died down") + near(b) + " after " + News.num((int) (b.length() / 60)) + " hours of fighting", b.x, b.y, b.result == HELD ? News.COMMAND : News.LOSS, 720);
                continue;
            }
            phase(b, on);
        }
        if (on) digIn(step, true);
    }

    private void phase(Battle b, boolean on) {
        float t = (float) w.time - b.phaseT;
        int was = b.phase;
        switch (b.phase) {
            case CONTACT:
                if (t > 20) b.phase = FIREFIGHT;
                break;
            case FIREFIGHT:
            case RELIEF:
                if (b.phase == RELIEF && t < 60) break;
                if (b.armed < b.peakArmed * 0.6f || b.z > b.armed * 25 || ammoShare(b) < 0.25f) {
                    b.phase = CRISIS;
                    b.crisisArmed = b.armed;
                } else b.phase = FIREFIGHT;
                break;
            case CRISIS:
                if (b.armed > b.crisisArmed * 1.3f + 10) {
                    b.phase = RELIEF;
                    b.counters++;
                } else if (b.armed < b.peakArmed * 0.2f && b.z > b.armed * 15) b.phase = ROUT;
                else if (b.z < b.armed * 3 && ammoShare(b) > 0.4f) b.phase = FIREFIGHT;
                else if (on && t > 30) fallBack(b);
                break;
            case ROUT:
                if (b.armed > b.peakArmed * 0.5f) {
                    b.phase = RELIEF;
                    b.counters++;
                }
                break;
        }
        if (b.phase == was) return;
        b.phaseT = (float) w.time;
        if (b.phase == ROUT) b.routed = true;
        if (b.phase == RELIEF) b.comeback = true;
        String where = near(b);
        switch (b.phase) {
            case FIREFIGHT:
                if (was == CONTACT) radio("ff:" + key(b), "Heavy fighting" + where, b.x, b.y, News.COMMAND, 720);
                break;
            case CRISIS:
                radio("crisis:" + key(b), (ammoShare(b) < 0.25f ? "Running low on ammunition" : "The line is thinning") + where, b.x, b.y, News.LOSS, 720);
                // the police call for the Guard and the army; the army for more of itself
                if (on && b.settlement >= 0) w.mil.requestArmy(b.settlement, b.z);
                if (on) reinforce(b);
                break;
            case RELIEF:
                radio("relief:" + key(b), "Reinforcements arrive" + where + " — counter-attacking", b.x, b.y, News.COMMAND, 720);
                break;
            case ROUT:
                radio("rout:" + key(b), "The line breaks" + where + ", survivors falling back", b.x, b.y, News.LOSS, 720);
                break;
        }
    }

    /** A line in crisis: the general sends the nearest formation not already fighting to its aid. */
    private void reinforce(Battle b) {
        Forces.Formation best = null;
        float bd = w.rule("reinforceReach", 14000);
        bd *= bd;
        for (Forces.Formation f : w.forces.formations) {
            if (!f.alive || f.state == Forces.BROKEN || Forces.travelling(f) || !w.forces.aiMay(f)) continue;
            if (at(f.hq.x, f.hq.y) != null || f.strength() < 50) continue;
            float dx = f.hq.x - b.x, dy = f.hq.y - b.y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        if (best != null && w.forces.order(best, b.x, b.y))
            radio("reinf:" + key(b), best.name + " ordered to reinforce the line" + near(b), best.hq.x, best.hq.y, News.COMMAND, 720);
    }

    /** Formations in a battle in crisis give ground a stage: a kilometre or so back towards help, digging in again there. */
    private void fallBack(Battle b) {
        for (Forces.Formation f : w.forces.formations) {
            if (!f.alive || Forces.travelling(f) || !w.forces.aiMay(f)) continue;
            float dx = f.hq.x - b.x, dy = f.hq.y - b.y;
            if (dx * dx + dy * dy > join() * join()) continue;
            if (w.time - fellBackT[f.hq.id] < 120) continue;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            float ux = d > 1 ? dx / d : 0, uy = d > 1 ? dy / d : 1;
            if (d <= 1) {
                Region.Facility base = w.mil.base();
                if (base != null) {
                    float bx = base.x - f.hq.x, by = base.y - f.hq.y, bl = (float) Math.sqrt(bx * bx + by * by) + 0.01f;
                    ux = bx / bl;
                    uy = by / bl;
                }
            }
            float back = w.rule("fallBack", 1200);
            fellBackT[f.hq.id] = (float) w.time;
            float[] line = lineBehind(f.hq.x, f.hq.y, ux, uy, back);
            if (w.forces.order(f, line[0], line[1])) {
                dig[f.hq.id] = 0.2f;
                b.fallbacks++;
                String what = line[2] == 1 ? " to hold the bridge" : line[2] == 2 ? " to the edge of town" : line[2] == 3 ? " behind the river" : " to a second line";
                radio("fb:" + f.id, f.name + " falls back" + what + near(b), f.hq.x, f.hq.y, News.COMMAND, 720);
            }
        }
    }

    /**
     * Where a line falling back from (x, y) along (ux, uy) should stand: the nearest bridge behind it (the river in
     * front), else water crossed on the way back (the far bank), else the edge of the town it's in, else simply back
     * dist px. {x, y, kind}: 1 a bridge, 2 a town's edge, 3 a river bank, 0 open ground.
     */
    public float[] lineBehind(float x, float y, float ux, float uy, float dist) {
        RoadGraph g = w.r.roads;
        float reach = dist * 2.5f, best = Float.MAX_VALUE;
        float[] out = null;
        for (int e = 0; e < g.edgeCount; e++) {
            if (!g.ebridge[e] || !g.ealive[e]) continue;
            float mx = (g.nx[g.ea[e]] + g.nx[g.eb[e]]) / 2, my = (g.ny[g.ea[e]] + g.ny[g.eb[e]]) / 2;
            float dx = mx - x, dy = my - y, along = dx * ux + dy * uy;
            if (along < dist * 0.3f || along > reach || Math.abs(dx * uy - dy * ux) > dist) continue;
            float d = dx * dx + dy * dy;
            if (d < best) {
                best = d;
                // (on the far side of the bridge, the river between them and the dead)
                out = new float[]{mx + ux * 90, my + uy * 90, 1};
            }
        }
        if (out != null && w.r.walkablePx(out[0], out[1])) return out;
        int st0 = w.sec.settlement[w.r.sectorOfPx(x, y)];
        boolean wet = false;
        for (float d = 100; d <= reach; d += 100) {
            float px = x + ux * d, py = y + uy * d;
            if (px < 0 || py < 0 || px >= w.r.px() || py >= w.r.px()) break;
            if (Tile.water(w.r.tileAtPx(px, py))) wet = true;
            else if (wet && w.r.walkablePx(px, py)) return new float[]{px + ux * 60, py + uy * 60, 3};
            if (!wet && st0 >= 0 && d >= dist * 0.5f && w.sec.settlement[w.r.sectorOfPx(px, py)] != st0 && w.r.walkablePx(px, py))
                return new float[]{px, py, 2};
        }
        return new float[]{x + ux * dist, y + uy * dist, 0};
    }

    /** Digging in: the longer a unit holds in contact, the better its cover; sandbags go up where anyone is looking. */
    private void digIn(float dt, boolean full) {
        for (Region.Facility f : w.r.facilities) {
            if (f.pool == null || f.id >= dig.length) continue;
            if (dig[f.id] <= 0 && live.isEmpty()) continue;
            Battle b = at(f.x, f.y);
            Forces.Formation fm = f.kind == Region.F_HQ ? w.forces.formationOf(f) : null;
            boolean holding = b != null && (fm == null || fm.state == Forces.HOLDING);
            if (holding) dig[f.id] = Math.min(1, dig[f.id] + dt / w.rule("digTime", 120));
            else dig[f.id] = Math.max(0, dig[f.id] - dt / 120);
            if (!full || !holding || w.strategic || dig[f.id] < 0.3f) continue;
            int s = w.r.sectorOfPx(f.x, f.y);
            int slot = f.id % sandbagged.length;
            if (!w.sec.cam[s] || sandbagged[slot]) continue;
            sandbagged[slot] = true;
            // a short line of sandbags and a roadblock between them and the fight
            float dx = b.x - f.x, dy = b.y - f.y, d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < 1) {
                dx = 0;
                dy = -1;
                d = 1;
            }
            dx /= d;
            dy /= d;
            float cx = f.x + dx * 60, cy = f.y + dy * 60;
            // (off the roads: the buses, ambulances and their own trucks still come through)
            for (int k = -3; k <= 3; k++) cover(Defences.SANDBAGS, cx - dy * k * 22, cy + dx * k * 22, dx, dy);
            cover(Defences.WIRE, cx + dx * 40, cy + dy * 40, dx, dy);
        }
    }

    private void cover(int kind, float x, float y, float fx, float fy) {
        if (Tile.roadish(w.r.tileAtPx(x, y))) return;
        w.defs.place(kind, x, y, fx, fy);
    }

    // ------------------------------------------------------------------ counting

    private int deadAround(float x, float y, int rad) {
        Sectors sec = w.sec;
        int s0 = w.r.sectorOfPx(x, y), sx = s0 % sec.sw, sy = s0 / sec.sw, z = 0;
        for (int dy = -rad; dy <= rad; dy++)
            for (int dx = -rad; dx <= rad; dx++) {
                int xx = sx + dx, yy = sy + dy;
                if (xx < 0 || yy < 0 || xx >= sec.sw || yy >= sec.sh) continue;
                int s = yy * sec.sw + xx;
                z += sec.zIn[s] + w.sp.secZ[s];
            }
        float near = 1500;
        for (Strategic.Horde h : w.strat.hordes)
            if (h.alive && Math.abs(h.x - x) < near && Math.abs(h.y - y) < near) z += h.count;
        return z;
    }

    private int armedOnMap(Battle b) {
        if (w.strategic) return 0;
        Sectors sec = w.sec;
        int s0 = w.r.sectorOfPx(b.x, b.y), sx = s0 % sec.sw, sy = s0 / sec.sw, n = 0;
        for (int dy = -2; dy <= 2; dy++)
            for (int dx = -2; dx <= 2; dx++) {
                int xx = sx + dx, yy = sy + dy;
                if (xx < 0 || yy < 0 || xx >= sec.sw || yy >= sec.sh) continue;
                int s = yy * sec.sw + xx;
                n += w.sp.secCop[s] + w.sp.secSol[s];
            }
        return n;
    }

    /** The ammunition left at the battle's stations and formations, as a share of a full load. */
    private float ammoShare(Battle b) {
        float have = 0, want = 0;
        for (Region.Facility f : w.r.facilities) {
            if (f.pool == null) continue;
            float dx = f.x - b.x, dy = f.y - b.y;
            if (dx * dx + dy * dy > join() * join()) continue;
            Forces.Formation fm = f.kind == Region.F_HQ ? w.forces.formationOf(f) : null;
            float full = fm != null ? Math.max(4000, fm.start * 60f) : 3000;
            have += Math.min(full, f.ammo);
            want += full;
        }
        return want > 0 ? have / want : 1;
    }

    private void radio(String key, String text, float x, float y, int kind, float within) {
        if (on()) w.news.radio(key, text, x, y, kind, within);
    }

    /** News about a battle is keyed by its town (a new battle in the same streets isn't news twice). */
    private static String key(Battle b) {
        return b.settlement >= 0 ? "s" + b.settlement : "b" + b.id;
    }

    private String near(Battle b) {
        if (b.settlement >= 0 && b.settlement < w.r.settlements.size()) return " at " + w.r.settlements.get(b.settlement).name;
        return " in open country";
    }

    /** The longest battle so far (live or done), in game seconds. */
    public float longest() {
        float m = 0;
        for (Battle b : done) m = Math.max(m, b.length());
        for (Battle b : live) m = Math.max(m, b.length());
        return m;
    }

    @Override
    public String status() {
        Battle big = null;
        for (Battle b : live) if (big == null || b.z > big.z) big = b;
        if (big == null || big.z < 200) return null;
        return PHASES[big.phase] + near(big) + ": " + News.num(big.armed) + " vs " + News.num(big.z);
    }

    // ------------------------------------------------------------------ saves

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(nextId);
        o.writeFloat(scanT);
        o.writeFloat(firstT);
        o.writeFloat(quietT);
        o.writeInt(dig.length);
        for (int k = 0; k < dig.length; k++) {
            o.writeFloat(dig[k]);
            o.writeFloat(fellBackT[k]);
        }
        o.writeInt(live.size());
        for (Battle b : live) {
            o.writeInt(b.id);
            o.writeInt(b.phase);
            o.writeInt(b.settlement);
            o.writeFloat(b.x);
            o.writeFloat(b.y);
            o.writeFloat(b.start);
            o.writeFloat(b.last);
            o.writeFloat(b.phaseT);
            o.writeInt(b.peakZ);
            o.writeInt(b.peakArmed);
            o.writeInt(b.crisisArmed);
            o.writeInt(b.fallbacks);
            o.writeInt(b.waves);
            o.writeInt(b.counters);
            o.writeBoolean(b.policeOnly);
            o.writeInt(b.z);
            o.writeInt(b.armed);
        }
        // (a horde gathering for its next wave waits: Strategic's save doesn't keep that)
        int waiting = 0;
        for (Strategic.Horde h : w.strat.hordes) if (h.waitT > 0) waiting++;
        o.writeInt(waiting);
        for (Strategic.Horde h : w.strat.hordes)
            if (h.waitT > 0) {
                o.writeInt(h.id);
                o.writeFloat(h.waitT);
            }
        for (int k = 0; k < sandbagged.length; k += 8) {
            int v = 0;
            for (int j = 0; j < 8; j++) if (sandbagged[k + j]) v |= 1 << j;
            o.writeByte(v);
        }
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        nextId = in.readInt();
        scanT = in.readFloat();
        firstT = in.readFloat();
        quietT = in.readFloat();
        int n = in.readInt();
        dig = new float[n];
        fellBackT = new float[n];
        for (int k = 0; k < n; k++) {
            dig[k] = in.readFloat();
            fellBackT[k] = in.readFloat();
        }
        live.clear();
        int m = in.readInt();
        for (int k = 0; k < m; k++) {
            Battle b = new Battle();
            b.id = in.readInt();
            b.phase = in.readInt();
            b.settlement = in.readInt();
            b.x = in.readFloat();
            b.y = in.readFloat();
            b.start = in.readFloat();
            b.last = in.readFloat();
            b.phaseT = in.readFloat();
            b.peakZ = in.readInt();
            b.peakArmed = in.readInt();
            b.crisisArmed = in.readInt();
            b.fallbacks = in.readInt();
            b.waves = in.readInt();
            b.counters = in.readInt();
            b.policeOnly = in.readBoolean();
            b.z = in.readInt();
            b.armed = in.readInt();
            live.add(b);
        }
        int waiting = in.readInt();
        for (int k = 0; k < waiting; k++) {
            int id = in.readInt();
            float t = in.readFloat();
            for (Strategic.Horde h : w.strat.hordes) if (h.id == id) h.waitT = t;
        }
        for (int k = 0; k < sandbagged.length; k += 8) {
            int v = in.readByte();
            for (int j = 0; j < 8; j++) sandbagged[k + j] = (v & (1 << j)) != 0;
        }
    }
}
