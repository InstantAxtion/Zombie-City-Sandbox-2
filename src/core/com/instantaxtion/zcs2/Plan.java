package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The planning phase: before the outbreak, with a budget, the player puts down police and army squads,
 * roadblocks, barricades, checkpoints and quarantine lines, and can order districts out early (at a cost in
 * trust). Each costs what Stakes says it costs; selling one back during planning gives all of it back. Then the
 * player picks where and when patient zero comes (or the mission does, or it is random and hidden), and Start
 * outbreak sets the clock going.
 *
 * A module only in games that ask for it: a containment mission (Setup starts its plan, like Ops' scenarios) or
 * any game given a plan at its start (Actions.PLAN, a recorded input). While planning the world stands still
 * (World.step does nothing), so every planning input lands on the same tick and a replay does them in order.
 * Every other game, the golden games among them, is exactly as before.
 */
public final class Plan extends Module {
    // ------------------------------------------------------------------ the verbs (Actions.PLAN: i[0])
    /** BEGIN {budget, zero mode, zombies (-1: the game's own outbreak, hidden)} f {x, y}; PLACE {item} f {x, y}; SELL {item id}; ZERO f {x, y}; WHEN {minutes}; START. */
    public static final int P_BEGIN = 0, P_PLACE = 1, P_SELL = 2, P_ZERO = 3, P_WHEN = 4, P_START = 5;

    /** Who picks patient zero: the player, the mission, or the seed (hidden until it comes). */
    public static final int Z_PLAYER = 0, Z_MISSION = 1, Z_HIDDEN = 2;
    public static final String[] ZERO_MODES = {"You pick", "The mission picks", "Random, hidden"};

    /** What can be put down. */
    public static final int I_POLICE = 0, I_ARMY = 1, I_ROADBLOCK = 2, I_BARRICADE = 3, I_CHECKPOINT = 4, I_QUARANTINE = 5, I_EVAC = 6;
    public static final int ITEMS = 7;
    public static final String[] ITEM_NAMES = {"Police", "Army", "Roadblock", "Barricade", "Checkpoint", "Quarantine", "Evacuate"};
    /** The trust an early evacuation costs (people don't like leaving before anything has happened). */
    public static final float EVAC_TRUST = 5;
    /** The latest patient zero can come, in minutes after the start. */
    public static final int MAX_DELAY = 120;

    public static final class Item {
        public int id, type, settlement = -1;
        public float x, y, cost, trust;
        /** The people it put down (by uid: [e0, e1)). */
        int e0, e1;
        public int size;
    }

    // ------------------------------------------------------------------ state
    public boolean enabled;
    /** Planning now: the world stands still. */
    public boolean active;
    public float budget, spent, trustSpent;
    public int zeroMode, zeroCount;
    public boolean zeroSet, zeroOut;
    public float zx, zy;
    public int delay;
    /** The game minute patient zero comes. */
    public double zeroAt;
    public final List<Item> items = new ArrayList<Item>();
    public int nextItem = 1;
    /** The money not spent when the outbreak started. */
    public float left;
    /** Notes for the interface (drained by Game, through toast: the Pop-ups setting). Not saved. */
    public final List<String> notes = new ArrayList<String>();

    public Plan(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "plan";
    }

    public float money() {
        return budget - spent;
    }

    /** What was left over: during planning what is left now, after it what was left at the start. */
    public float moneyLeft() {
        return active ? money() : left;
    }

    /** What an item costs ($M, trust), from Stakes' costs. */
    public float[] cost(int type) {
        Stakes st = w.stakes;
        float[] c;
        switch (type) {
            case I_POLICE: c = st.cost(Actions.SQUAD, null); break;
            case I_ARMY: c = st.cost(Actions.REQUEST_ARMY, null); break;
            case I_ROADBLOCK: case I_BARRICADE: c = st.cost(Actions.DEFENCE, null); break;
            case I_CHECKPOINT: {
                float[] a = st.cost(Actions.DEFENCE, null), b = st.cost(Actions.SQUAD, null);
                c = new float[]{a[0] + b[0], 0, 0, 0, 0, 0};
                break;
            }
            case I_QUARANTINE: c = st.cost(Actions.QUARANTINE, new int[]{0, 1}); break;
            case I_EVAC: c = st.cost(Actions.EVAC, new int[]{0, 1}); break;
            default: return new float[]{0, 0};
        }
        float trust = c[5] + (type == I_EVAC ? EVAC_TRUST : 0);
        return new float[]{c[0], trust};
    }

    public static String costText(float[] c) {
        String s = "$" + Math.round(c[0]) + "M";
        if (c[1] > 0) s += ", " + Math.round(c[1]) + "% trust";
        return s;
    }

    // ------------------------------------------------------------------ the verbs

    Object act(int op, float[] f, int[] i) {
        switch (op) {
            case P_BEGIN: return begin(at(i, 1, 60), at(i, 2, Z_PLAYER), at(i, 3, -1), f.length >= 2 ? f[0] : -1, f.length >= 2 ? f[1] : -1, at(i, 4, 0));
            case P_PLACE: return active && f.length >= 2 ? place(at(i, 1, -1), f[0], f[1]) : Boolean.FALSE;
            case P_SELL: return active ? sell(at(i, 1, -1)) : Boolean.FALSE;
            case P_ZERO: return active && f.length >= 2 ? zero(f[0], f[1]) : Boolean.FALSE;
            case P_WHEN:
                if (!active || zeroMode != Z_PLAYER) return Boolean.FALSE;
                delay = Math.max(0, Math.min(MAX_DELAY, at(i, 1, 0)));
                return Boolean.TRUE;
            case P_START: return active ? start() : Boolean.FALSE;
            default: return Boolean.FALSE;
        }
    }

    private static int at(int[] i, int k, int dflt) {
        return i != null && i.length > k ? i[k] : dflt;
    }

    /**
     * The planning phase starts: count = the patient zero's dead (-1: the game's own outbreak is taken off the map
     * and comes back, all of it, as patient zero). (x, y): the mission's or the game's own spot, -1 for none.
     */
    Boolean begin(int money, int mode, int count, float x, float y, int when) {
        if (enabled) return Boolean.FALSE;
        w.enablePlan();
        active = true;
        budget = Math.max(0, money);
        zeroMode = Math.max(0, Math.min(2, mode));
        delay = Math.max(0, Math.min(MAX_DELAY, when));
        if (count < 0) count = hideOutbreak();
        zeroCount = Math.max(1, count);
        if (x >= 0 && y >= 0) {
            zx = x;
            zy = y;
            zeroSet = true;
        }
        if (zeroMode == Z_HIDDEN) zeroSet = false;
        if (zeroMode == Z_MISSION && !zeroSet) pickZero(false);
        if (zeroSet) w.ops.retarget(zx, zy);
        return Boolean.TRUE;
    }

    /** Takes the game's own outbreak off the map (it will come back as patient zero); returns how many. */
    private int hideOutbreak() {
        int n = 0;
        Ents e = w.e;
        for (int k = 0; k < e.top; k++) {
            if (e.loc[k] == Ents.NONE || k == w.playerEnt) continue;
            if (e.kind[k] == Ents.ZOMBIE) {
                if (e.loc[k] == Ents.ABOARD && e.vehicle[k] >= 0) w.veh.dropCrew(e.vehicle[k], k);
                if (e.loc[k] == Ents.ABOARD) e.loc[k] = Ents.FREE;
                w.retire(k);
                n++;
            } else if ((e.flags[k] & Ents.F_INFECTED) != 0) {
                e.flags[k] &= ~Ents.F_INFECTED;
                n++;
            }
        }
        for (int s = 0; s < w.sec.n; s++) {
            n += w.sec.zIn[s];
            w.sec.zIn[s] = 0;
            w.sec.inf[s] = 0;
        }
        n += w.strat.latent.size();
        w.strat.latent.clear();
        return Math.min(n, 400);
    }

    /** A spot picked by the seed: a town (not the target town, unless inCapital asks for the capital). */
    void pickZero(boolean anyTown) {
        Region r = w.r;
        Ops.Def d = w.ops.def;
        boolean capital = d != null && d.zeroInCapital;
        Region.Settlement s = null;
        if (capital) s = r.city();
        else {
            List<Region.Settlement> towns = new ArrayList<Region.Settlement>();
            int avoid = d != null && d.target == Ops.T_CAPITAL ? r.city().id : -1;
            for (Region.Settlement t : r.settlements)
                if ((t.kind == Region.S_CITY || t.kind == Region.S_TOWN) && t.id != avoid) towns.add(t);
            if (towns.isEmpty()) for (Region.Settlement t : r.settlements) if (t.id != avoid) towns.add(t);
            if (!towns.isEmpty()) s = towns.get(Rng.hashInt(w.seed, anyTown ? 2 : 1, 907, towns.size()));
        }
        if (s == null) s = r.city();
        float[] p = Setup.landNear(w, s.cx * 16f, s.cy * 16f, Math.max(16, s.radius * 6f), 909);
        zx = p[0];
        zy = p[1];
        zeroSet = true;
    }

    private Object place(int type, float x, float y) {
        if (type < 0 || type >= ITEMS) return Boolean.FALSE;
        float[] c = cost(type);
        if (c[0] > money() + 1e-3f) {
            notes.add("Not enough money");
            return Boolean.FALSE;
        }
        Item it = new Item();
        it.type = type;
        it.x = x;
        it.y = y;
        it.cost = c[0];
        it.trust = c[1];
        int e0 = w.e.nextUid();
        boolean ok;
        switch (type) {
            case I_POLICE: ok = squad("patrol", 6, x, y, it); break;
            case I_ARMY: ok = squad("rifleman", 8, x, y, it); break;
            case I_ROADBLOCK: ok = Tools.placeDefence(w, Defences.WIRE, x, y) != null; break;
            case I_BARRICADE: ok = Tools.placeDefence(w, Defences.SANDBAGS, x, y) != null; break;
            case I_CHECKPOINT:
                ok = Tools.placeDefence(w, Defences.POST, x, y) != null;
                if (ok && !squad("patrol", 4, x + 12, y + 12, it)) ok = squad("patrol", 4, x, y, it);
                if (!ok) w.defs.take(Defences.POST, x, y);
                break;
            case I_QUARANTINE: case I_EVAC: {
                int st = w.sec.settlement[w.r.sectorOfPx(x, y)];
                ok = st >= 0;
                for (Item o : items) if (o.type == type && o.settlement == st) ok = false;
                if (ok) {
                    it.settlement = st;
                    if (type == I_QUARANTINE) {
                        w.roles.quarantine[st] = true;
                        w.command.setQuarantine(st, true);
                    } else w.gov.setEvac(st, true);
                }
                break;
            }
            default: ok = false;
        }
        if (!ok) {
            notes.add(type >= I_QUARANTINE ? "Tap inside a town" : "It can't go there");
            return Boolean.FALSE;
        }
        it.e0 = e0;
        it.e1 = w.e.nextUid();
        it.id = nextItem++;
        spent += it.cost;
        trustSpent += it.trust;
        w.gov.trust = Math.max(5, w.gov.trust - it.trust);
        items.add(it);
        return Integer.valueOf(it.id);
    }

    private boolean squad(String unit, int n, float x, float y, Item it) {
        Squads.Squad s = Tools.placeSquad(w, unit, n, x, y);
        if (s == null) return false;
        s.player = true;
        it.size += n;
        return true;
    }

    /** Takes an item back, all its cost returned. */
    private Boolean sell(int id) {
        Item it = null;
        for (Item o : items) if (o.id == id) it = o;
        if (it == null) return Boolean.FALSE;
        switch (it.type) {
            case I_ROADBLOCK: w.defs.take(Defences.WIRE, it.x, it.y); break;
            case I_BARRICADE: w.defs.take(Defences.SANDBAGS, it.x, it.y); break;
            case I_CHECKPOINT: w.defs.take(Defences.POST, it.x, it.y); break;
            case I_QUARANTINE:
                w.roles.quarantine[it.settlement] = false;
                w.command.setQuarantine(it.settlement, false);
                break;
            case I_EVAC: w.gov.setEvac(it.settlement, false); break;
            default:
        }
        if (it.e1 > it.e0) {
            Ents e = w.e;
            for (int k = 0; k < e.top; k++) {
                if (e.loc[k] == Ents.NONE || k == w.playerEnt || e.uid[k] < it.e0 || e.uid[k] >= it.e1) continue;
                if (e.kind[k] == Ents.COP) w.stats.outsidePolice--;
                else if (e.kind[k] == Ents.SOLDIER) w.stats.outsideSoldiers--;
                w.retire(k);
            }
        }
        spent -= it.cost;
        trustSpent -= it.trust;
        w.gov.trust = Math.min(100, w.gov.trust + it.trust);
        items.remove(it);
        return Boolean.TRUE;
    }

    /** The item nearest (x, y) within r, or null. */
    public Item near(float x, float y, float r) {
        Item best = null;
        float bd = r * r;
        for (Item it : items) {
            float dx = it.x - x, dy = it.y - y, d = dx * dx + dy * dy;
            if (it.settlement >= 0) {
                Region.Settlement s = w.r.settlements.get(it.settlement);
                if (w.sec.settlement[w.r.sectorOfPx(x, y)] == s.id) d = Math.min(d, bd * 0.99f);
            }
            if (d <= bd) {
                bd = d;
                best = it;
            }
        }
        return best;
    }

    private Boolean zero(float x, float y) {
        if (zeroMode != Z_PLAYER) {
            notes.add("This mission picks patient zero");
            return Boolean.FALSE;
        }
        if (!w.r.walkablePx(x, y)) {
            notes.add("Patient zero needs land");
            return Boolean.FALSE;
        }
        Ops.Def d = w.ops.def;
        if (d != null && d.kind == Ops.K_NO_REACH && w.ops.targetTown >= 0 && w.sec.settlement[w.r.sectorOfPx(x, y)] == w.ops.targetTown) {
            notes.add("Not inside the town you must keep safe");
            return Boolean.FALSE;
        }
        zx = x;
        zy = y;
        zeroSet = true;
        w.ops.retarget(x, y);
        return Boolean.TRUE;
    }

    /** Start outbreak: the clock runs, and patient zero comes now or after the delay. */
    private Boolean start() {
        active = false;
        left = money();
        if (!zeroSet) pickZero(true);
        zeroAt = w.time + delay;
        w.news.headline(delay == 0 ? "The outbreak begins" : "The clock is running. Something is coming.", -1, -1);
        if (delay == 0) release();
        return Boolean.TRUE;
    }

    private void release() {
        if (zeroOut) return;
        zeroOut = true;
        w.ops.retarget(zx, zy);
        Tools.paintZombies(w, zx, zy, zeroCount, 30, -1);
        int st = w.sec.settlement[w.r.sectorOfPx(zx, zy)];
        String where = st >= 0 ? w.r.settlements.get(st).name : "the countryside";
        w.news.headline("Patient zero: the first bites in " + where, zx, zy);
        w.stats.event("Patient zero in " + where, zx, zy);
        notes.add("Patient zero: " + where);
    }

    @Override
    public void update(float dt) {
        if (!active && !zeroOut && w.time >= zeroAt) release();
    }

    @Override
    public String status() {
        if (active) return "Planning: $" + Math.round(money()) + "M left";
        if (!zeroOut) return "Patient zero in " + Ops.clock(zeroAt - w.time);
        return null;
    }

    // ------------------------------------------------------------------ save and load

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(1);
        o.writeBoolean(active);
        o.writeFloat(budget);
        o.writeFloat(spent);
        o.writeFloat(trustSpent);
        o.writeInt(zeroMode);
        o.writeInt(zeroCount);
        o.writeBoolean(zeroSet);
        o.writeBoolean(zeroOut);
        o.writeFloat(zx);
        o.writeFloat(zy);
        o.writeInt(delay);
        o.writeDouble(zeroAt);
        o.writeFloat(left);
        o.writeInt(nextItem);
        o.writeInt(items.size());
        for (Item it : items) {
            o.writeInt(it.id);
            o.writeInt(it.type);
            o.writeInt(it.settlement);
            o.writeFloat(it.x);
            o.writeFloat(it.y);
            o.writeFloat(it.cost);
            o.writeFloat(it.trust);
            o.writeInt(it.e0);
            o.writeInt(it.e1);
            o.writeInt(it.size);
        }
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        in.readInt();
        enabled = true;
        active = in.readBoolean();
        budget = in.readFloat();
        spent = in.readFloat();
        trustSpent = in.readFloat();
        zeroMode = in.readInt();
        zeroCount = in.readInt();
        zeroSet = in.readBoolean();
        zeroOut = in.readBoolean();
        zx = in.readFloat();
        zy = in.readFloat();
        delay = in.readInt();
        zeroAt = in.readDouble();
        left = in.readFloat();
        nextItem = in.readInt();
        items.clear();
        int n = in.readInt();
        for (int k = 0; k < n; k++) {
            Item it = new Item();
            it.id = in.readInt();
            it.type = in.readInt();
            it.settlement = in.readInt();
            it.x = in.readFloat();
            it.y = in.readFloat();
            it.cost = in.readFloat();
            it.trust = in.readFloat();
            it.e0 = in.readInt();
            it.e1 = in.readInt();
            it.size = in.readInt();
            items.add(it);
        }
    }
}
