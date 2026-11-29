package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * Tests of hold the base (Base): waves come the same from the same seed and replay exactly, building spends
 * supplies, a well-built base holds the early waves and an empty one falls, and a save mid-wave goes on exactly.
 * BaseTests.main is the balance probe: a bot that plays as a reasonable player would, wave after wave.
 */
final class BaseTests {
    private BaseTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    static World game(long seed, String scen) {
        return Tests.game(seed, 1024, scen, 2);
    }

    /** Steps with the camera over the base (as the player would be looking). */
    static void play(World w, float seconds) {
        Base b = w.base;
        for (int k = 0; k < (int) (seconds * 20) && !w.ended; k++) {
            Tests.camOver(w, b.cx, b.cy);
            w.step();
        }
    }

    /** Plays until the build phase ends (the next wave starts) or the game ends. */
    static void toWave(World w) {
        int guard = 0;
        while (w.base.phase == Base.BUILD && !w.ended && guard++ < 400) play(w, 1);
    }

    /** Plays the wave on now to its end. */
    static void throughWave(World w) {
        int guard = 0;
        while (w.base.phase == Base.WAVE && !w.ended && guard++ < 600) play(w, 1);
    }

    /**
     * What a reasonable player builds with what they have: a ring of barricades with walls facing the waves to come,
     * a gate, sandbags, wire out front, then an MG nest, a watchtower, light and a generator for the night, crates;
     * repairs and takes survivors in between waves, arms volunteers, sends a scavenging team, and holds the walls.
     */
    static void bot(World w, boolean first) {
        Base b = w.base;
        float r = b.radius;
        if (b.arrivals > 0) Actions.base(w, Base.OP_TAKE_IN);
        if (b.repairCost() > 0 && b.supplies >= b.repairCost()) Actions.base(w, Base.OP_REPAIR);
        if (first) {
            // the ring: barricades all round, a gate, walls on the side the first wave comes from
            for (int k = 0; k < 40; k++) {
                double a = k * 6.283 / 40;
                float x = b.cx + (float) Math.cos(a) * r, y = b.cy + (float) Math.sin(a) * r;
                float da = angleTo(a, b.dirA[0]);
                Actions.base(w, Base.OP_BUILD, k == 20 ? Base.I_GATE : da < 0.6f ? Base.I_WALL : Base.I_BARRICADE, x, y);
            }
            for (int k = 0; k < 3; k++) {
                double a = b.dirA[0] + (k - 1) * 0.35;
                Actions.base(w, Base.OP_BUILD, Base.I_SANDBAGS, b.cx + (float) Math.cos(a) * r * 0.82f, b.cy + (float) Math.sin(a) * r * 0.82f);
                Actions.base(w, Base.OP_BUILD, Base.I_WIRE, b.cx + (float) Math.cos(a) * r * 1.35f, b.cy + (float) Math.sin(a) * r * 1.35f);
            }
        }
        // then, each break, the next thing on the list there are supplies for
        int[] want = {Base.I_MG, Base.I_TOWER, Base.I_GENERATOR, Base.I_LIGHT, Base.I_AMMO, Base.I_LIGHT, Base.I_MG, Base.I_TOWER, Base.I_MEDKIT,
                Base.I_LIGHT, Base.I_MG, Base.I_TOWER, Base.I_AMMO};
        int[] have = new int[Base.ITEMS];
        for (Defences.Def d : w.defs.list) if (d.alive && Base.itemOfDef(d.kind) >= 0) have[Base.itemOfDef(d.kind)]++;
        int[] seen = new int[Base.ITEMS];
        for (int k = 0; k < want.length; k++) {
            int it = want[k];
            seen[it]++;
            if (have[it] >= seen[it]) continue;
            if (b.supplies < Base.COST[it] + 15) break;
            double a = b.dirA[(seen[it] - 1) % Math.max(1, b.dirN)] + (it == Base.I_LIGHT ? 0.3 : it == Base.I_GENERATOR ? 3.14 : 0);
            float d = it == Base.I_GENERATOR ? r * 0.2f : it == Base.I_AMMO || it == Base.I_MEDKIT ? r * 0.4f : r * 0.7f;
            Actions.base(w, Base.OP_BUILD, it, b.cx + (float) Math.cos(a) * d, b.cy + (float) Math.sin(a) * d);
            have[it]++;
        }
        // walls where the next waves come from (stronger than barricades)
        for (int dI = 0; dI < b.dirN && b.supplies > 60; dI++)
            for (int k = -2; k <= 2; k++) {
                double a = b.dirA[dI] + k * 0.16;
                Actions.base(w, Base.OP_BUILD, Base.I_WALL, b.cx + (float) Math.cos(a) * r, b.cy + (float) Math.sin(a) * r);
            }
        while (b.people > 2 && b.supplies >= Base.ARM_COST + 40 && b.defenders < 14) if (!Actions.base(w, Base.OP_ARM)) break;
        if (b.people >= 3 && b.teams.isEmpty()) Actions.base(w, Base.OP_SCAVENGE, 2, 0, 0);
        Actions.base(w, Base.OP_HOLD);
    }

    /** Who did the killing: the guns, the base's squads, and armed people near who aren't the base's. */
    static String diag(World w) {
        Base b = w.base;
        int mg = 0, wire = 0;
        for (Defences.Def d : w.defs.list) if (d.kind == Defences.MG) mg += d.kills; else if (d.kind == Defences.WIRE) wire += d.kills;
        int sq = 0;
        for (int k = 0; k < b.squads.size(); k++) if (b.squad(k) != null) sq += b.squad(k).kills;
        int others = 0;
        for (int i = 0; i < w.e.top; i++) {
            if (w.e.loc[i] != Ents.FREE || !w.e.armed(i)) continue;
            float dx = w.e.x[i] - b.cx, dy = w.e.y[i] - b.cy;
            if (dx * dx + dy * dy > 900 * 900) continue;
            int s = w.e.squad[i];
            boolean mine = false;
            for (int k = 0; k < b.squads.size(); k++) if (b.squad(k) != null && b.squad(k).id == s) mine = true;
            if (!mine) others++;
        }
        return " [sides " + w.stats.killsBySide[0] + "/" + w.stats.killsBySide[1] + "/" + w.stats.killsBySide[2] + " mg " + mg + " wire " + wire + " squads " + sq + " other armed near " + others + "]";
    }

    static float angleTo(double a, double b) {
        double d = Math.abs(((a - b) % 6.283 + 6.283) % 6.283);
        return (float) Math.min(d, 6.283 - d);
    }

    /** Plays the base with the bot until it falls or maxWaves are held; returns the waves held. */
    static int run(World w, int maxWaves, boolean log) {
        Base b = w.base;
        b.goal = 0;
        bot(w, true);
        while (!w.ended && b.wavesHeld < maxWaves) {
            if (b.phase == Base.BUILD) {
                play(w, 20);
                bot(w, false);
                toWave(w);
            }
            throughWave(w);
            if (log) System.out.println("  wave " + b.wave + (b.nightWave ? " night" : " day") + " size " + b.waveSize + " held=" + b.wavesHeld
                    + " defenders " + b.defenders + " people " + b.people + " supplies " + b.supplies + " lost " + (b.defendersLost + b.peopleLost)
                    + " kills " + b.kills + " ended=" + w.ended + " t=" + (int) b.waveT + diag(w));
        }
        return b.wavesHeld;
    }

    static long hash(World w) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        SaveIO.save(w, bo);
        byte[] d = bo.toByteArray();
        long h = 1469598103934665603L;
        for (byte x : d) h = (h ^ x) * 1099511628211L;
        return h ^ Audit.hash(w);
    }

    static void define() {
        Tests.add("base: the starts are offered and set a base up with defenders and supplies", new Tests.T() {
            public void run() throws Exception {
                for (String id : new String[]{"base_police", "base_farm", "base_mall", "base_prison", "base_any"}) {
                    check(Tests.content().scenario(id) != null, id + " missing");
                    World w = game(3, id);
                    Base b = w.base;
                    check(b.enabled && w.modules.contains(b), id + ": base module");
                    check(b.defenders >= 4, id + ": defenders " + b.defenders);
                    check(b.supplies > 100 && b.people > 0, id + ": supplies " + b.supplies + " people " + b.people);
                    check(b.phase == Base.BUILD && b.timer > 0 && b.dirN == 1, id + ": build phase");
                    check(w.roles.role == Roles.BASE, id + ": role");
                    w.shutdown();
                }
            }
        });
        Tests.add("base: building spends supplies, and nothing is built without them", new Tests.T() {
            public void run() throws Exception {
                World w = game(5, "base_farm");
                Base b = w.base;
                int s0 = b.supplies;
                Object n = Actions.base(w, Base.OP_BUILD, Base.I_WALL, b.cx + b.radius, b.cy);
                int laid = (Integer) n;
                check(laid > 0 && b.supplies == s0 - laid * Base.COST[Base.I_WALL], "wall: " + laid + " tiles, " + s0 + " -> " + b.supplies);
                int s1 = b.supplies;
                check(Actions.base(w, Base.OP_BUILD, Base.I_MG, b.cx, b.cy - b.radius * 0.6f).equals(1) && b.supplies == s1 - Base.COST[Base.I_MG], "mg cost");
                check(w.defs.count[Defences.MG] == 1, "mg placed");
                // out of the base's reach: nothing, and nothing spent
                int s2 = b.supplies;
                check(Actions.base(w, Base.OP_BUILD, Base.I_TOWER, b.cx + b.radius * 4, b.cy).equals(0) && b.supplies == s2, "too far");
                b.supplies = 10;
                check(Actions.base(w, Base.OP_BUILD, Base.I_TOWER, b.cx, b.cy + 30).equals(0) && b.supplies == 10, "can't afford");
                w.shutdown();
            }
        });
        Tests.add("base: waves spawn the same from the same seed and a replay plays them exactly", new Tests.T() {
            public void run() throws Exception {
                long[] h = new long[2];
                int[] sizes = new int[2];
                World first = null;
                for (int k = 0; k < 2; k++) {
                    World w = game(9, "base_police");
                    bot(w, true);
                    Actions.base(w, Base.OP_START);
                    play(w, 50);
                    check(w.base.phase == Base.WAVE && w.base.spawnLeft == 0 && w.base.waveAlive > 0, "wave 1 out: " + w.base.waveAlive);
                    sizes[k] = w.base.waveSize;
                    h[k] = hash(w);
                    if (k == 0) first = w;
                    else w.shutdown();
                }
                check(h[0] == h[1] && sizes[0] == sizes[1], "same seed, same wave");
                Replay rp = Replay.of(Tests.content(), first, 2);
                for (long t = rp.w.tick; t < first.tick; t++) {
                    rp.beforeStep();
                    Tests.camOver(rp.w, first.base.cx, first.base.cy);
                    rp.w.step();
                }
                check(Tests.stateHash(rp.w) == Tests.stateHash(first) && rp.w.base.supplies == first.base.supplies && rp.w.base.waveAlive == first.base.waveAlive, "the replay comes out the same"); // (the save holds the recorded inputs, which a replay doesn't record again)
                rp.w.shutdown();
                first.shutdown();
                check(Base.waveSizeFor(10, 1, false) > Base.waveSizeFor(5, 1, false) * 1.8f, "waves grow");
                check(Base.waveSizeFor(5, 1, true) > Base.waveSizeFor(5, 1, false), "night waves are bigger");
            }
        });
        Tests.add("base: a well-built base holds the early waves and an empty one falls", new Tests.T() {
            public void run() throws Exception {
                World w = game(11, "base_police");
                int held = BaseTests.run(w, 3, false);
                check(held >= 3 && !w.ended, "a built base held " + held + " waves");
                w.shutdown();
                World e = game(11, "base_police");
                Base b = e.base;
                b.goal = 0;
                // nothing built, nobody armed, the defenders sent out into the open: it falls
                int guard = 0;
                while (!e.ended && guard++ < 14) {
                    Actions.base(e, Base.OP_START);
                    Actions.base(e, Base.OP_SORTIE);
                    throughWave(e);
                }
                check(e.ended && !e.won, "an empty base fell (held " + b.wavesHeld + ")");
                check(b.wavesHeld < held + 6, "empty held " + b.wavesHeld);
                e.shutdown();
            }
        });
        Tests.add("base: a save in the middle of a wave goes on exactly", new Tests.T() {
            public void run() throws Exception {
                World w = game(13, "base_mall");
                bot(w, true);
                Actions.base(w, Base.OP_SCAVENGE, 2, 0, 0);
                Actions.base(w, Base.OP_START);
                play(w, 40);
                check(w.base.phase == Base.WAVE, "mid-wave");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(w, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(l.base.enabled && l.modules.contains(l.base), "the base came back");
                check(hash(l) == hash(w), "loaded = saved");
                play(w, 40);
                play(l, 40);
                check(hash(l) == hash(w), "and goes on the same");
                check(l.base.wave == w.base.wave && l.base.supplies == w.base.supplies, "same numbers");
                w.shutdown();
                l.shutdown();
            }
        });
    }

    /** The balance probe: java ... BaseTests [seeds] [maxWaves] [difficulties, e.g. 0,1,2] [starts, e.g. base_police,base_mall] */
    public static void main(String[] a) throws Exception {
        Tests.loadContent();
        String[] scen = a.length > 3 ? a[3].split(",") : new String[]{"base_police", "base_farm", "base_mall", "base_prison"};
        String[] diffs = a.length > 2 ? a[2].split(",") : new String[]{"1"};
        int n = a.length > 0 ? Integer.parseInt(a[0]) : 2, max = a.length > 1 ? Integer.parseInt(a[1]) : 16;
        // for tuning: -Dbase.sup=3:160,4:250 and -Dbase.wave=3:1.6 try other numbers without a rebuild
        for (String kv : System.getProperty("base.sup", "").split(",")) if (kv.contains(":")) Base.SITE_SUPPLIES[Integer.parseInt(kv.split(":")[0])] = Integer.parseInt(kv.split(":")[1]);
        for (String kv : System.getProperty("base.wave", "").split(",")) if (kv.contains(":")) Base.SITE_WAVE[Integer.parseInt(kv.split(":")[0])] = Float.parseFloat(kv.split(":")[1]);
        StringBuilder table = new StringBuilder();
        for (String s : scen)
            for (String ds : diffs) {
                int d = Integer.parseInt(ds);
                table.append(s).append(" ").append(BaseScreens.DIFFS[d]).append(":");
                for (int k = 0; k < n; k++) {
                    long t0 = System.currentTimeMillis();
                    World w = game(100 + k, s);
                    setDifficulty(w, d);
                    System.out.println(s + " " + BaseScreens.DIFFS[d] + " seed " + (100 + k) + ":");
                    int held = BaseTests.run(w, max, true);
                    System.out.println(s + " " + BaseScreens.DIFFS[d] + " seed " + (100 + k) + ": held " + held + " (" + (System.currentTimeMillis() - t0) / 1000 + " s)");
                    table.append(" ").append(held);
                    w.shutdown();
                }
                table.append("\n");
            }
        System.out.println("TABLE\n" + table);
    }

    /** The probe at another difficulty: as the Custom game's choice would have set it up. */
    static void setDifficulty(World w, int d) {
        Base b = w.base;
        if (b.difficulty == d) return;
        b.supplies = Math.round(b.supplies / Base.supplyMul(b.difficulty) * Base.supplyMul(d));
        b.difficulty = d;
    }
}
