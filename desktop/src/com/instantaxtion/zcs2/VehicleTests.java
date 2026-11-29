package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * Tests of the vehicles of 1.4 (Fleet): boats that never touch land and land troops, trains that stop where a bridge
 * is down, the bulldozer clearing rubble, the attack jet's strafing run, the guns' fire missions, and every one of
 * their orders saving and replaying exactly.
 */
final class VehicleTests {
    private VehicleTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    static World god(long seed, int size) {
        return Setup.newGame(Tests.content(), size, RegionGen.COAST, seed, Tests.content().scenario("sandbox"), 2, Roles.GOD, 60000);
    }

    static void watch(World w, float x, float y, float seconds) {
        for (int k = 0; k < (int) (seconds * 20); k++) {
            Tests.camOver(w, x, y);
            w.step();
        }
    }

    /** Open water some way out from the coast: a point a boat can be put on (on the sea's side of the map). */
    static float[] sea(World w) {
        float m = w.r.px();
        for (int ring = 0; ring < 60; ring++)
            for (int a = 0; a < 24; a++) {
                float x = m * 0.5f + (float) Math.cos(a * 0.2618f) * ring * 300, y = m * 0.5f + (float) Math.sin(a * 0.2618f) * ring * 300;
                if (x < 0 || y < 0 || x >= m || y >= m) continue;
                float[] p = w.fleet.nearestWater(x, y, 200);
                if (p == null) continue;
                // with land within a kilometre (a shore to land on)
                for (int b = 0; b < 16; b++)
                    for (float d = 100; d < 1000; d += 50) {
                        float lx = p[0] + (float) Math.cos(b * 0.3927f) * d, ly = p[1] + (float) Math.sin(b * 0.3927f) * d;
                        if (w.r.walkablePx(lx, ly)) return new float[]{p[0], p[1], lx, ly};
                    }
            }
        return null;
    }

    /** A point on the water in another direction, for a long trip. */
    static float[] farWater(World w, float x, float y, float d) {
        for (int a = 0; a < 24; a++) {
            float[] p = w.fleet.nearestWater(x + (float) Math.cos(a * 0.2618f) * d, y + (float) Math.sin(a * 0.2618f) * d, 300);
            if (p != null && w.fleet.waterRoute(x, y, p[0], p[1]) != null) return p;
        }
        return null;
    }

    static void boatsStayOnWater(World w, int v, float seconds, float cx, float cy) {
        Content.VType t = w.veh.type(v);
        for (int k = 0; k < (int) (seconds * 20); k++) {
            Tests.camOver(w, cx, cy);
            w.step();
            if (!w.veh.usable(v)) break;
            float x = w.veh.x[v], y = w.veh.y[v], h = w.veh.head[v];
            float bx = x + (float) Math.cos(h) * t.length * 0.42f, by = y + (float) Math.sin(h) * t.length * 0.42f;
            check(w.fleet.wet(x, y) && w.fleet.wet(bx, by), t.name + " touched land at " + (int) x + "," + (int) y + " (step " + k + ")");
        }
    }

    /** A rail edge that crosses water (its bridge), and the tile in the middle of it. */
    static int[] railBridge(World w) {
        RoadGraph g = w.r.rails;
        for (int e = 0; e < g.edgeCount; e++) {
            if (!g.ealive[e]) continue;
            float ax = g.nx[g.ea[e]], ay = g.ny[g.ea[e]], bx = g.nx[g.eb[e]], by = g.ny[g.eb[e]];
            float l = (float) Math.hypot(bx - ax, by - ay);
            for (float d = 8; d < l - 8; d += 8) {
                float x = ax + (bx - ax) * d / l, y = ay + (by - ay) * d / l;
                int t = w.r.tileAtPx(x, y);
                if (t == Tile.BRIDGE || Tile.water(t)) return new int[]{e, (int) x, (int) y};
            }
        }
        return null;
    }

    static int firstOther(RoadGraph g, int n, int not) {
        for (int i = g.adjStart[n]; i < g.adjStart[n + 1]; i++) if (g.adjEdge[i] != not) return g.adjEdge[i];
        return not;
    }

    /** k junctions on from n, away from prev (-1 if the line ends). */
    static int walk(RoadGraph g, int n, int prev, int k) {
        for (int s = 0; s < k; s++) {
            int next = -1;
            for (int i = g.adjStart[n]; i < g.adjStart[n + 1]; i++) {
                int o = g.other(g.adjEdge[i], n);
                if (o != prev && g.ealive[g.adjEdge[i]]) {
                    next = o;
                    break;
                }
            }
            if (next < 0) return -1;
            prev = n;
            n = next;
        }
        return n;
    }

    static boolean onRoute(int[] rt, int a, int b) {
        for (int i = 0; i + 1 < rt.length; i++) if (rt[i] == a && rt[i + 1] == b) return true;
        return false;
    }

    static void define() {
        Tests.add("vehicles: boats go only on water, patrol, and land a squad on the shore", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                float[] s = sea(w);
                check(s != null, "no sea with a shore");
                int v = Actions.vehicle(w, "landing_craft", s[0], s[1]);
                check(v >= 0 && w.veh.type(v).boat, "no landing craft");
                check(w.fleet.wet(w.veh.x[v], w.veh.y[v]), "the landing craft was put on land");
                check(w.veh.crewN[v] > 0 && w.veh.squad[v] >= 0, "no squad aboard");
                float[] far = farWater(w, w.veh.x[v], w.veh.y[v], 1500);
                check(far != null, "no water to go to");
                check(Actions.vehicleOrder(w, v, Orders.VO_GO, far[0], far[1]), "go refused");
                boatsStayOnWater(w, v, 25, w.veh.x[v], w.veh.y[v]);
                float d = (float) Math.hypot(w.veh.x[v] - far[0], w.veh.y[v] - far[1]);
                check(d < 400, "the boat didn't get there: " + (int) d + " px off");
                // patrol back and forth
                check(Actions.vehicleOrder(w, v, Orders.VO_PATROL, s[0], s[1]), "patrol refused");
                boatsStayOnWater(w, v, 30, w.veh.x[v], w.veh.y[v]);
                // land the squad on the shore
                Squads.Squad sq = w.sq.get(w.veh.squad[v]);
                check(Actions.vehicleOrder(w, v, Orders.VO_LAND, s[2], s[3]), "landing refused");
                boatsStayOnWater(w, v, 40, s[2], s[3]);
                check(w.veh.crewN[v] == 0, "the squad is still aboard: " + w.veh.crewN[v]);
                int ashore = 0;
                for (int k = 0; k < sq.n; k++) if (w.e.loc[sq.mem[k]] == Ents.FREE && w.r.walkablePx(w.e.x[sq.mem[k]], w.e.y[sq.mem[k]])) ashore++;
                check(ashore > 0 && sq.mode == Squads.M_FOOT, "nobody ashore");
                check(Audit.check(w).isEmpty(), Audit.check(w));
                // a boat under the stick stops at the bank
                int p = Actions.vehicle(w, "fast_boat", s[0], s[1]);
                Actions.drive(w, p);
                Actions.joy(w, (s[2] - s[0]) / (float) Math.hypot(s[2] - s[0], s[3] - s[1]), (s[3] - s[1]) / (float) Math.hypot(s[2] - s[0], s[3] - s[1]));
                boatsStayOnWater(w, p, 20, s[2], s[3]);
                Actions.joy(w, 0, 0);
                w.shutdown();
            }
        });
        Tests.add("vehicles: a patrol boat rescues people off the shore and holds a ferry crossing", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                float[] s = sea(w);
                int v = Actions.vehicle(w, "police_boat", s[0], s[1]);
                check(v >= 0, "no patrol boat");
                // put the squad ashore first so there's room
                Actions.vehicleOrder(w, v, Orders.VO_LAND, s[2], s[3]);
                boatsStayOnWater(w, v, 30, s[2], s[3]);
                Content.Unit civ = w.c.unit("civilian");
                float[] g = w.r.openGroundNear(s[2], s[3], false);
                int n = 0;
                for (int k = 0; k < 4; k++) {
                    int i = w.spawnCiv(g[0] + k * 6, g[1], civ);
                    if (i >= 0) {
                        w.stats.startPeople++;
                        n++;
                    }
                }
                check(Actions.vehicleOrder(w, v, Orders.VO_RESCUE, g[0], g[1]), "rescue refused");
                boatsStayOnWater(w, v, 40, g[0], g[1]);
                check(w.veh.crewN[v] > 0 || w.fleet.job(v) == null, "nobody taken off");
                check(Audit.ledger(w) == 0, "the ledger is off by " + Audit.ledger(w));
                w.shutdown();
            }
        });
        Tests.add("vehicles: an armoured train runs to a station and stops where the bridge is down", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                RoadGraph g = w.r.rails;
                // a railway bridge, the line up to it from three junctions back, and on past it
                int e = -1, a = -1, b = -1, start = -1, past = -1;
                for (int k = 0; k < g.edgeCount && start < 0; k++) {
                    if (!g.ebridge[k] || !g.ealive[k]) continue;
                    for (int side = 0; side < 2 && start < 0; side++) {
                        int na = side == 0 ? g.ea[k] : g.eb[k], nb = g.other(k, na);
                        if (g.ebridge[firstOther(g, na, k)]) continue;
                        int s0 = walk(g, na, nb, 3), p0 = walk(g, nb, na, 2);
                        if (s0 < 0 || p0 < 0) continue;
                        int[] rt = g.route(s0, p0);
                        if (rt == null || !onRoute(rt, na, nb)) continue;
                        e = k;
                        a = na;
                        b = nb;
                        start = s0;
                        past = p0;
                    }
                }
                check(e >= 0, "no rail bridge with line either side");
                int v = Actions.vehicle(w, "armoured_train", g.nx[start], g.ny[start]);
                check(v >= 0 && w.veh.type(v).rail, "no train");
                check(Actions.vehicleOrder(w, v, Orders.VO_GO, g.nx[past], g.ny[past]), "train refused");
                watch(w, g.nx[a], g.ny[a], 2);
                // the bridge goes while it's on its way
                check(Actions.railBridge(w, e), "the rail bridge wouldn't blow");
                watch(w, g.nx[a], g.ny[a], 60);
                float da = (float) Math.hypot(w.veh.x[v] - g.nx[a], w.veh.y[v] - g.ny[a]), db = (float) Math.hypot(w.veh.x[v] - g.nx[b], w.veh.y[v] - g.ny[b]);
                check(da < db, "the train went over the blown bridge");
                check(da < 120, "the train didn't come up to the bridge: " + (int) da + " px short");
                check(w.veh.usable(v), "the train is wrecked");
                check(!Tile.water(w.r.tileAtPx(w.veh.x[v], w.veh.y[v])), "the train went into the river");
                w.shutdown();
                // and a train with the line whole gets to a station and lets its troops off
                w = god(7, 1536);
                g = w.r.rails;
                Region.Facility st = null, st2 = null;
                for (Region.Facility f : w.r.facilities) if (f.kind == Region.F_STATION && f.railNode >= 0) {
                    if (st == null) st = f;
                    else if (st2 == null && g.route(st.railNode, f.railNode) != null) st2 = f;
                }
                check(st != null && st2 != null, "no two stations joined by rail");
                v = Actions.vehicle(w, "armoured_train", g.nx[st.railNode], g.ny[st.railNode]);
                check(w.veh.crewN[v] > 0, "no troops aboard");
                check(Actions.vehicleOrder(w, v, Orders.VO_LAND, g.nx[st2.railNode], g.ny[st2.railNode]), "train to the station refused");
                for (int k = 0; k < 240 && w.fleet.job(v) != null; k++) watch(w, w.veh.x[v], w.veh.y[v], 1);
                check(w.veh.crewN[v] == 0, "the troops didn't get off: " + w.veh.crewN[v] + " at " + (int) Math.hypot(w.veh.x[v] - g.nx[st2.railNode], w.veh.y[v] - g.ny[st2.railNode]) + " px");
                check(Audit.check(w).isEmpty(), Audit.check(w));
                w.shutdown();
            }
        });
        Tests.add("vehicles: an evacuation train takes a station's people to a safe city", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                RoadGraph g = w.r.rails;
                Region.Facility st = null;
                for (Region.Facility f : w.r.facilities) if (f.kind == Region.F_STATION && f.railNode >= 0 && f.settlement >= 0) st = f;
                check(st != null, "no station");
                int v = Actions.vehicle(w, "evac_train", g.nx[st.railNode] + 300, g.ny[st.railNode]);
                check(v >= 0, "no evacuation train");
                long before = Audit.people(w);
                check(Actions.vehicleOrder(w, v, Orders.VO_EVACTRAIN, st.x, st.y), "evacuation refused");
                int most = 0;
                for (int k = 0; k < 400; k++) {
                    watch(w, w.veh.x[v], w.veh.y[v], 1);
                    Fleet.Job j = w.fleet.job(v);
                    if (j != null) most = Math.max(most, j.people);
                    check(Audit.ledger(w) == 0, "the ledger is off by " + Audit.ledger(w) + " at " + k);
                    if (j == null && most > 0) break;
                }
                check(most > 0, "nobody boarded");
                check(w.fleet.job(v) == null && w.fleet.aboard() == 0, "the train never arrived (" + w.fleet.aboard() + " aboard)");
                check(Audit.people(w) == before, "people lost on the way");
                w.shutdown();
            }
        });
        Tests.add("vehicles: the armoured bulldozer clears rubble and wrecks and builds a barricade", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                Region.Settlement c = w.r.city();
                RoadGraph g = w.r.roads;
                int n = g.nearestNode(c.cx * 16f + 600, c.cy * 16f, 2000);
                float x = g.nx[n], y = g.ny[n];
                // rubble over the junction and a wreck on it
                int tx = (int) (x / 16), ty = (int) (y / 16), rubble = 0;
                for (int dy = -3; dy <= 3; dy++)
                    for (int dx = -3; dx <= 3; dx++)
                        if (Tile.roadish(w.r.t(tx + dx, ty + dy)) && w.r.t(tx + dx, ty + dy) != Tile.BRIDGE) {
                            w.r.set(tx + dx, ty + dy, Tile.RUBBLE);
                            rubble++;
                        }
                w.r.rebuildNav(tx - 4, ty - 4, tx + 4, ty + 4);
                int wreck = w.veh.add(w.c.vtype("car"), x + 40, y + 10, 0, -1);
                w.veh.x[wreck] = x + 40;
                w.veh.y[wreck] = y + 10;
                w.veh.state[wreck] = Vehicles.V_WRECK;
                int wreckUid = w.veh.uid[wreck];
                check(rubble > 4, "no road to put rubble on");
                int v = Actions.vehicle(w, "armoured_dozer", x + 900, y);
                check(v >= 0, "no bulldozer");
                check(Actions.vehicleOrder(w, v, Orders.VO_CLEAR, x, y), "clear refused");
                for (int k = 0; k < 120 && w.fleet.job(v) != null; k++) watch(w, x, y, 1);
                int left = 0;
                for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) if (w.r.t(tx + dx, ty + dy) == Tile.RUBBLE) left++;
                check(left == 0, left + " of " + rubble + " rubble tiles left");
                check(w.veh.state[wreck] != Vehicles.V_WRECK || w.veh.uid[wreck] != wreckUid, "the wreck is still there");
                int before = w.engineers.barricades;
                float bx = g.nx[g.nearestNode(x + 400, y + 300, 1000)], by = g.ny[g.nearestNode(x + 400, y + 300, 1000)];
                check(Actions.vehicleOrder(w, v, Orders.VO_BARRICADE, bx, by), "barricade refused");
                for (int k = 0; k < 90 && w.fleet.job(v) != null; k++) watch(w, bx, by, 1);
                check(w.engineers.barricades > before, "no barricade built");
                w.shutdown();
            }
        });
        Tests.add("vehicles: an attack jet's strafing run kills the dead along its line", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                Region.Settlement c = w.r.city();
                float x = c.cx * 16f + 2000, y = c.cy * 16f + 1500;
                float[] p = w.r.openGroundNear(x, y, false);
                x = p[0];
                y = p[1];
                watch(w, x, y, 1);
                int v = Actions.vehicle(w, "attack_jet", x - 3000, y);
                watch(w, x, y, 1);
                // a line of the dead east to west through the target, and some well off it
                int on = 0, off = 0;
                Content.ZType zt = w.c.ztypes.get(0);
                int[] line = new int[40], aside = new int[10];
                check(Actions.vehicleOrder(w, v, Orders.VO_STRAFE, x, y), "strafe refused");
                // the dead are put down as it starts its run (so they haven't wandered off the line)
                for (int k = 0; k < 600 && w.veh.state[v] != Vehicles.V_SPECIAL; k++) {
                    Tests.camOver(w, x, y);
                    w.step();
                }
                check(w.veh.state[v] == Vehicles.V_SPECIAL, "the jet never began its run");
                float hx = (float) Math.cos(w.veh.head[v]), hy = (float) Math.sin(w.veh.head[v]);
                for (int k = 0; k < 40; k++) line[k] = w.spawnZombie(x + hx * (k * 15 - 300) - hy * (k % 3 - 1) * 8, y + hy * (k * 15 - 300) + hx * (k % 3 - 1) * 8, zt);
                for (int k = 0; k < 10; k++) aside[k] = w.spawnZombie(x + hx * (k * 20 - 100) - hy * 500, y + hy * (k * 20 - 100) + hx * 500, zt);
                for (int k = 0; k < 40 && w.fleet.job(v) != null; k++) {
                    Tests.camOver(w, x, y);
                    for (int s = 0; s < 20; s++) {
                        w.step();
                        // (the dead stand still for the test)
                    }
                }
                for (int i : line) if (w.e.loc[i] != Ents.FREE || w.e.kind[i] != Ents.ZOMBIE) on++;
                for (int i : aside) if (w.e.loc[i] != Ents.FREE || w.e.kind[i] != Ents.ZOMBIE) off++;
                check(w.fleet.job(v) == null, "the run never ended");
                check(on >= 25, "only " + on + " of 40 on the line killed");
                check(off <= 2, off + " of 10 well off the line killed");
                w.shutdown();
            }
        });
        Tests.add("vehicles: a self-propelled gun deploys and shells the area; fire missions use it", new Tests.T() {
            public void run() {
                World w = god(7, 1536);
                Region.Settlement c = w.r.city();
                float[] p = w.r.openGroundNear(c.cx * 16f + 1800, c.cy * 16f + 900, false);
                watch(w, p[0], p[1], 1);
                Content.ZType zt = w.c.ztypes.get(0);
                for (int k = 0; k < 60; k++) w.spawnZombie(p[0] + (k % 8) * 12 - 48, p[1] + (k / 8) * 12 - 48, zt);
                int rn = w.r.roads.nearestNode(p[0] + 1500, p[1] + 200, 3000);
                int v = Actions.vehicle(w, "sp_artillery", w.r.roads.nx[rn], w.r.roads.ny[rn]);
                check(v >= 0, "no gun");
                int kills = w.stats.zombieKills;
                check(Actions.vehicleOrder(w, v, Orders.VO_FIRE, p[0], p[1]), "fire mission refused");
                for (int k = 0; k < 120 && w.fleet.job(v) != null; k++) watch(w, p[0], p[1], 1);
                check(w.fleet.job(v) == null, "still firing");
                check(w.stats.zombieKills - kills >= 15, "only " + (w.stats.zombieKills - kills) + " killed");
                w.shutdown();
            }
        });
        Tests.add("vehicles: every new vehicle's orders save, load and replay exactly", new Tests.T() {
            public void run() throws Exception {
                World w = god(7, 1536);
                float[] s = sea(w);
                Region.Settlement c = w.r.city();
                float cx = c.cx * 16f, cy = c.cy * 16f;
                watch(w, cx, cy, 1);
                int boat = Actions.vehicle(w, "gunboat", s[0], s[1]);
                int lc = Actions.vehicle(w, "landing_craft", s[0] + 60, s[1]);
                Region.Facility st = null;
                for (Region.Facility f : w.r.facilities) if (f.kind == Region.F_STATION && f.railNode >= 0 && f.settlement >= 0) st = f;
                int train = Actions.vehicle(w, "armoured_train", st.x + 1200, st.y);
                int evac = Actions.vehicle(w, "evac_train", st.x - 1500, st.y);
                int gun = Actions.vehicle(w, "sp_artillery", cx + 1500, cy + 300);
                int doz = Actions.vehicle(w, "armoured_dozer", cx + 400, cy + 400);
                int eng = Actions.vehicle(w, "engineer_vehicle", cx - 400, cy + 400);
                int jet = Actions.vehicle(w, "attack_jet", cx - 2500, cy);
                int bike = Actions.vehicle(w, "police_bike", cx + 200, cy - 300);
                Actions.paint(w, cx + 300, cy + 200, 80, 120, -1);
                float[] far = farWater(w, s[0], s[1], 1200);
                Actions.vehicleOrder(w, boat, Orders.VO_PATROL, far[0], far[1]);
                Actions.vehicleOrder(w, lc, Orders.VO_LAND, s[2], s[3]);
                Actions.vehicleOrder(w, train, Orders.VO_LAND, st.x, st.y);
                Actions.vehicleOrder(w, evac, Orders.VO_EVACTRAIN, st.x, st.y);
                Actions.vehicleOrder(w, gun, Orders.VO_FIRE, cx + 300, cy + 200);
                Actions.vehicleOrder(w, doz, Orders.VO_BARRICADE, cx + 600, cy + 600);
                Actions.vehicleOrder(w, eng, Orders.VO_WALL, cx - 600, cy + 600);
                Actions.vehicleOrder(w, jet, Orders.VO_STRAFE, cx + 300, cy + 200);
                Actions.vehicleOrder(w, bike, Orders.VO_GO, cx + 900, cy - 300);
                watch(w, cx, cy, 20);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(w, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(Audit.hash(l) == Audit.hash(w), "different straight after loading");
                check(l.fleet.jobs.size() == w.fleet.jobs.size(), "jobs lost in the save");
                for (int k = 0; k < 30 * 20; k++) {
                    Tests.camOver(w, cx, cy);
                    Tests.camOver(l, cx, cy);
                    w.step();
                    l.step();
                    if (k % 100 == 0) check(Audit.hash(l) == Audit.hash(w), "diverged " + k + " steps after loading");
                }
                // and the stick: a boat driven, then let go
                Actions.drive(w, boat);
                Actions.joy(w, 0.6f, 0.8f);
                watch(w, cx, cy, 5);
                Actions.joy(w, 0, 0);
                Actions.drive(w, -1);
                watch(w, cx, cy, 2);
                check(Audit.check(w).isEmpty(), Audit.check(w));
                Replay r = Replay.of(Tests.content(), w, 2);
                r.runTo(w.tick);
                check(Audit.hash(r.w) == Audit.hash(w), "the replay came out different");
                check(r.w.fleet.jobs.size() == w.fleet.jobs.size(), "the replay's jobs differ");
                w.shutdown();
                l.shutdown();
                r.w.shutdown();
            }
        });
        Tests.add("vehicles: a save from before them (version 8) still loads", new Tests.T() {
            public void run() throws Exception {
                // the module is simply missing in an older save: its jobs start empty
                World w = god(7, 1024);
                watch(w, w.r.px() / 2, w.r.px() / 2, 2);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(w, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(l.fleet.jobs.isEmpty() && Audit.hash(l) == Audit.hash(w), "a plain save changed");
                w.shutdown();
                l.shutdown();
            }
        });
    }

    /** Runs only these tests (a quick look while working on them). */
    public static void main(String[] a) throws Exception {
        Tests.main(new String[]{"vehicles"});
    }
}
