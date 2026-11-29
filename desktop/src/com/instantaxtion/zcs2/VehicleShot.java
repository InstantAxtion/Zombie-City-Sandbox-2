package com.instantaxtion.zcs2;

import java.io.File;
import java.io.FileInputStream;

/**
 * Showcase pictures of the vehicles of 1.4: each one close and mid, day and night, and each at work.
 *   java ... VehicleShot outDir
 */
public final class VehicleShot {
    static final String[] IDS = {"police_boat", "gunboat", "landing_craft", "fast_boat", "armoured_train", "evac_train", "motorbike", "police_bike",
            "taxi", "delivery_van", "lorry", "tractor", "sp_artillery", "armoured_dozer", "engineer_vehicle", "attack_jet"};

    static World game(Content c) {
        return Setup.newGame(c, 1536, RegionGen.COAST, 7, c.scenario("sandbox"), 2, Roles.GOD, 60000);
    }

    static void run(World w, float x, float y, float secs) {
        ArtShot.step(w, x, y, (int) (secs * 20));
    }

    static void night(World w) {
        double day = Math.floor((w.time + World.START_HOUR * 60) / (24 * 60.0));
        w.time = day * 24 * 60 + (23 - World.START_HOUR) * 60;
    }

    static void day(World w) {
        double day = Math.floor((w.time + World.START_HOUR * 60) / (24 * 60.0));
        w.time = day * 24 * 60 + (13 - World.START_HOUR) * 60;
    }

    public static void main(String[] a) throws Exception {
        String out = a.length > 0 ? a[0] : "build/vehicles2";
        new File(out).mkdirs();
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        File dp = new File("build/desktop");
        // ---- each vehicle on its own, close and mid, day and night (the world held still)
        {
            World w = game(c);
            WorldView view = new WorldView(w, new DesktopPlatform(dp));
            float[] s = VehicleTests.sea(w);
            Region.Settlement city = w.r.city();
            RoadGraph g = w.r.roads;
            Region.Facility st = null;
            for (Region.Facility f : w.r.facilities) if (f.kind == Region.F_STATION && f.railNode >= 0 && f.settlement == city.id) st = f;
            if (st == null) for (Region.Facility f : w.r.facilities) if (f.kind == Region.F_STATION && f.railNode >= 0) st = f;
            int k = 0;
            for (String id : IDS) {
                Content.VType t = c.vtype(id);
                float x, y;
                int v;
                if (t.boat) {
                    float[] p = w.fleet.nearestWater(s[0] + (k % 4) * 120 - 180, s[1] + 40, 300);
                    v = Actions.vehicle(w, id, p[0], p[1]);
                } else if (t.rail) {
                    v = Actions.vehicle(w, id, st.x + (id.equals("evac_train") ? 900 : -900), st.y);
                    // stood on the line with its carriages trailing (a short way along it)
                    Actions.vehicleOrder(w, v, Orders.VO_GO, st.x, st.y);
                    for (int q = 0; q < 60; q++) w.step();
                    Actions.vehicleOrder(w, v, Orders.VO_RETURN, 0, 0);
                    w.fleet.drop(v);
                    w.veh.state[v] = Vehicles.V_ARRIVED;
                } else if (t.flies) {
                    v = Actions.vehicle(w, id, city.cx * 16f + 300, city.cy * 16f - 600);
                    w.veh.x[v] = city.cx * 16f + 300;
                    w.veh.y[v] = city.cy * 16f - 600;
                    w.veh.alt[v] = 1;
                    w.veh.state[v] = Vehicles.V_FLY;
                    w.veh.destX[v] = w.veh.x[v];
                    w.veh.destY[v] = w.veh.y[v];
                } else {
                    int n = g.nearestNode(city.cx * 16f - 900 + (k % 5) * 400, city.cy * 16f + 900 + (k / 5) * 400, 1500);
                    v = Actions.vehicle(w, id, g.nx[n], g.ny[n]);
                    if (v >= 0) w.veh.state[v] = Vehicles.V_ARRIVED;
                }
                if (v < 0) {
                    System.out.println("couldn't place " + id);
                    k++;
                    continue;
                }
                if (t.siren) w.veh.siren[v] = true;
                x = w.veh.x[v];
                y = w.veh.y[v];
                day(w);
                ArtShot.shot(w, view, x, y, t.length < 20 ? 6f : 3.2f, out, id + "_close_day");
                ArtShot.shot(w, view, x, y, 0.8f, out, id + "_mid_day");
                night(w);
                ArtShot.shot(w, view, x, y, t.length < 20 ? 6f : 3.2f, out, id + "_close_night");
                ArtShot.shot(w, view, x, y, 0.8f, out, id + "_mid_night");
                day(w);
                k++;
            }
            w.shutdown();
        }
        // ---- at work
        {
            // a landing craft putting its squad ashore, a gunboat patrolling, a patrol boat by a ferry crossing
            World w = game(c);
            WorldView view = new WorldView(w, new DesktopPlatform(dp));
            float[] s = VehicleTests.sea(w);
            int lc = Actions.vehicle(w, "landing_craft", s[0], s[1]);
            int gb = Actions.vehicle(w, "gunboat", s[0] + 100, s[1] - 60);
            float[] far = VehicleTests.farWater(w, s[0], s[1], 900);
            Actions.vehicleOrder(w, lc, Orders.VO_LAND, s[2], s[3]);
            Actions.vehicleOrder(w, gb, Orders.VO_PATROL, far[0], far[1]);
            Actions.paint(w, s[2] + 120, s[3] + 80, 30, 80, -1);
            for (int q = 0; q < 40 && w.fleet.job(lc) != null; q++) run(w, s[2], s[3], 1);
            ArtShot.shot(w, view, (w.veh.x[lc] + s[2]) / 2, (w.veh.y[lc] + s[3]) / 2, 2.2f, out, "action_landing");
            ArtShot.shot(w, view, w.veh.x[gb], w.veh.y[gb], 1.6f, out, "action_gunboat_patrol");
            night(w);
            ArtShot.shot(w, view, w.veh.x[gb], w.veh.y[gb], 1.6f, out, "action_gunboat_patrol_night");
            w.shutdown();
        }
        {
            // an armoured train up to a blown bridge; an evacuation train loading and leaving
            World w = game(c);
            WorldView view = new WorldView(w, new DesktopPlatform(dp));
            RoadGraph g = w.r.rails;
            int e = -1, a0 = -1, start = -1, past = -1;
            for (int k = 0; k < g.edgeCount && start < 0; k++) {
                if (!g.ebridge[k] || !g.ealive[k]) continue;
                for (int side = 0; side < 2 && start < 0; side++) {
                    int na = side == 0 ? g.ea[k] : g.eb[k], nb = g.other(k, na);
                    if (g.ebridge[VehicleTests.firstOther(g, na, k)]) continue;
                    int s0 = VehicleTests.walk(g, na, nb, 4), p0 = VehicleTests.walk(g, nb, na, 2);
                    if (s0 < 0 || p0 < 0) continue;
                    int[] rt = g.route(s0, p0);
                    if (rt == null || !VehicleTests.onRoute(rt, na, nb)) continue;
                    e = k;
                    a0 = na;
                    start = s0;
                    past = p0;
                }
            }
            int v = Actions.vehicle(w, "armoured_train", g.nx[start], g.ny[start]);
            Actions.vehicleOrder(w, v, Orders.VO_GO, g.nx[past], g.ny[past]);
            run(w, g.nx[a0], g.ny[a0], 3);
            ArtShot.shot(w, view, w.veh.x[v], w.veh.y[v], 1.6f, out, "action_armoured_train_moving");
            Actions.railBridge(w, e);
            Actions.paint(w, g.nx[a0] - 100, g.ny[a0] - 100, 40, 60, -1);
            run(w, g.nx[a0], g.ny[a0], 25);
            ArtShot.shot(w, view, g.nx[a0], g.ny[a0], 1.4f, out, "action_armoured_train_bridge_down");
            ArtShot.shot(w, view, g.nx[a0], g.ny[a0], 0.25f, out, "action_armoured_train_far");
            Region.Facility st = null;
            for (Region.Facility f : w.r.facilities) if (f.kind == Region.F_STATION && f.railNode >= 0 && f.settlement >= 0) st = f;
            int ev = Actions.vehicle(w, "evac_train", g.nx[st.railNode] + 600, g.ny[st.railNode]);
            Actions.vehicleOrder(w, ev, Orders.VO_EVACTRAIN, st.x, st.y);
            for (int q = 0; q < 60; q++) {
                run(w, w.veh.x[ev], w.veh.y[ev], 1);
                Fleet.Job j = w.fleet.job(ev);
                if (j != null && j.people > 0 && j.pd > 300) break;
            }
            ArtShot.shot(w, view, w.veh.x[ev], w.veh.y[ev], 1.4f, out, "action_evac_train");
            night(w);
            ArtShot.shot(w, view, w.veh.x[ev], w.veh.y[ev], 1.4f, out, "action_evac_train_night");
            w.shutdown();
        }
        {
            // the gun shelling, the dozer clearing rubble, the engineer vehicle walling a street, the jet's run
            World w = game(c);
            WorldView view = new WorldView(w, new DesktopPlatform(dp));
            Region.Settlement city = w.r.city();
            RoadGraph g = w.r.roads;
            float cx = city.cx * 16f, cy = city.cy * 16f;
            float[] p = w.r.openGroundNear(cx + 1800, cy + 900, false);
            Content.ZType zt = c.ztypes.get(0);
            for (int k = 0; k < 80; k++) w.spawnZombie(p[0] + (k % 10) * 14 - 70, p[1] + (k / 10) * 14 - 56, zt);
            int rn = g.nearestNode(p[0] + 1300, p[1] + 200, 3000);
            int gun = Actions.vehicle(w, "sp_artillery", g.nx[rn], g.ny[rn]);
            Actions.vehicleOrder(w, gun, Orders.VO_FIRE, p[0], p[1]);
            int n = g.nearestNode(cx + 600, cy, 2000);
            float x = g.nx[n], y = g.ny[n];
            int tx = (int) (x / 16), ty = (int) (y / 16);
            for (int dy = -4; dy <= 4; dy++)
                for (int dx = -4; dx <= 4; dx++)
                    if (Tile.roadish(w.r.t(tx + dx, ty + dy)) && w.r.t(tx + dx, ty + dy) != Tile.BRIDGE && (dx * 7 + dy * 3) % 3 != 0) w.r.set(tx + dx, ty + dy, Tile.RUBBLE);
            w.r.rebuildNav(tx - 5, ty - 5, tx + 5, ty + 5);
            int wr = w.veh.add(c.vtype("car"), x + 30, y + 20, 0.6f, -1);
            w.veh.x[wr] = x + 30;
            w.veh.y[wr] = y + 20;
            w.veh.state[wr] = Vehicles.V_WRECK;
            int dz = Actions.vehicle(w, "armoured_dozer", g.nx[g.nearestNode(x + 500, y, 1500)], g.ny[g.nearestNode(x + 500, y, 1500)]);
            ArtShot.shot(w, view, x, y, 2.0f, out, "action_dozer_before");
            Actions.vehicleOrder(w, dz, Orders.VO_CLEAR, x, y);
            int en = Actions.vehicle(w, "engineer_vehicle", g.nx[g.nearestNode(cx - 600, cy + 300, 1500)], g.ny[g.nearestNode(cx - 600, cy + 300, 1500)]);
            int wn = g.nearestNode(cx - 900, cy + 500, 1500);
            Actions.vehicleOrder(w, en, Orders.VO_WALL, g.nx[wn], g.ny[wn]);
            int jet = Actions.vehicle(w, "attack_jet", p[0] - 3000, p[1] + 200);
            boolean shotGun = false;
            for (int q = 0; q < 60; q++) {
                run(w, p[0], p[1], 1);
                Fleet.Job j = w.fleet.job(gun);
                if (!shotGun && j != null && j.shots >= 3) {
                    ArtShot.shot(w, view, p[0], p[1], 1.0f, out, "action_sp_gun_shelling");
                    ArtShot.shot(w, view, w.veh.x[gun], w.veh.y[gun], 2.4f, out, "action_sp_gun_deployed");
                    shotGun = true;
                }
                if (shotGun && w.fleet.job(dz) != null && w.fleet.job(dz).shots > 10) break;
            }
            ArtShot.shot(w, view, x, y, 2.0f, out, "action_dozer_clearing");
            for (int q = 0; q < 30 && (w.fleet.job(dz) != null || w.fleet.job(en) != null); q++) run(w, x, y, 1);
            ArtShot.shot(w, view, x, y, 2.0f, out, "action_dozer_after");
            ArtShot.shot(w, view, g.nx[wn], g.ny[wn], 2.0f, out, "action_engineer_wall");
            // the jet: zombies down a street, then the run
            for (int k = 0; k < 60; k++) w.spawnZombie(p[0] - 300 + k * 10, p[1] + 200 + (k % 3 - 1) * 10, zt);
            Actions.vehicleOrder(w, jet, Orders.VO_STRAFE, p[0], p[1] + 200);
            for (int q = 0; q < 400 && w.veh.state[jet] != Vehicles.V_SPECIAL; q++) run(w, p[0], p[1], 0.05f);
            for (int q = 0; q < 400; q++) {
                run(w, p[0], p[1], 0.05f);
                Fleet.Job j = w.fleet.job(jet);
                if (j == null || j.pd > 760) break;
            }
            ArtShot.shot(w, view, w.veh.x[jet], w.veh.y[jet] + 100, 1.1f, out, "action_attack_jet_strafe");
            w.shutdown();
        }
        {
            // the city's traffic with its new mix, day and night; a survivor on a motorbike
            World w = Setup.newGame(c, 1024, RegionGen.COAST, 7, c.scenario("lab_leak"), 2);
            WorldView view = new WorldView(w, new DesktopPlatform(dp));
            float ox = Setup.originX, oy = Setup.originY;
            ArtShot.step(w, ox, oy, 1200);
            ArtShot.shot(w, view, ox, oy, 1.2f, out, "action_traffic_mix");
            int best = -1, bn = 0;
            for (int v = 0; v < w.veh.top; v++) if (w.veh.usable(v) && !w.veh.type(v).id.equals("car") && w.veh.role[v] == Vehicles.R_LIFE) {
                int nn = 0;
                for (int o = 0; o < w.veh.top; o++) if (w.veh.usable(o) && Math.hypot(w.veh.x[o] - w.veh.x[v], w.veh.y[o] - w.veh.y[v]) < 400) nn++;
                if (nn > bn) {
                    bn = nn;
                    best = v;
                }
            }
            if (best >= 0) ArtShot.shot(w, view, w.veh.x[best], w.veh.y[best], 2.2f, out, "action_traffic_close");
            night(w);
            ArtShot.shot(w, view, ox, oy, 1.2f, out, "action_traffic_night");
            w.shutdown();
        }
        {
            World w = Setup.newGame(c, 1024, RegionGen.COAST, 7, c.scenario("survivor"), 2);
            WorldView view = new WorldView(w, new DesktopPlatform(dp));
            int p = w.playerEnt;
            float x = w.e.x[p], y = w.e.y[p];
            int n = w.r.roads.nearestNode(x, y, 2000);
            int v = Actions.vehicle(w, "motorbike", w.r.roads.nx[n], w.r.roads.ny[n]);
            w.e.x[p] = w.veh.x[v] + 10;
            w.e.y[p] = w.veh.y[v];
            Actions.survival(w, Survival.CAR);
            Actions.joy(w, 1, 0);
            run(w, w.veh.x[v], w.veh.y[v], 3);
            ArtShot.shot(w, view, w.veh.x[v], w.veh.y[v], 4f, out, "action_survivor_motorbike");
            w.shutdown();
        }
    }
}
