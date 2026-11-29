package com.instantaxtion.zcs2;

import java.io.FileInputStream;

/**
 * Baselines for the move to real-scale maps (docs/SCALE_PLAN.md):
 *   world:  today's maps: memory by component, build time, the once-a-second update and fast-forward speed;
 *   nation: the national coarse layer at each national size: build time, memory, people, road graph, routing;
 *   save:   save sizes (raw and compressed) of an outbreak with an air strike, dense and sparse, at 1024, 2304, 3072;
 *   sectors: the once-a-second update and a fast-forward game day on a national map's sectors (P3), for a quiet
 *            country, a war in the capital and the whole country collapsing.
 *   java -Xmx2g ... ScaleProbe [world|nation|save|sectors|all] [sizes...]
 */
public final class ScaleProbe {
    public static void main(String[] a) throws Exception {
        String what = a.length > 0 ? a[0] : "all";
        if (what.equals("world") || what.equals("all")) {
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int[] sizes = a.length > 1 && what.equals("world") ? parse(a) : new int[]{1536, 2304, 3072};
            for (int size : sizes) world(c, size);
        }
        if (what.equals("game")) {
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            int days = a.length > 2 ? Integer.parseInt(a[2]) : 5;
            String[] scen = a.length > 3 ? java.util.Arrays.copyOfRange(a, 3, a.length) : new String[]{"lab_leak", "hold_city"};
            for (String s : scen) game(c, size, days, s);
        }
        if (what.equals("life")) {
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            float hour = a.length > 2 ? Float.parseFloat(a[2]) : 9.5f;
            String where = a.length > 3 ? a[3] : "centre";
            life(size, hour, where);
        }
        if (what.equals("traffic")) {
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            float hour = a.length > 2 ? Float.parseFloat(a[2]) : 9.5f;
            String where = a.length > 3 ? a[3] : "centre";
            int minutes = a.length > 4 ? Integer.parseInt(a[4]) : 10;
            traffic(size, hour, where, minutes);
        }
        if (what.equals("airport")) {
            // ScaleProbe airport [size] [seed] [scenario] [hours at 1x] [hours]: the alert, the reported dead and the flights, every game half hour
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            int seed = a.length > 2 ? Integer.parseInt(a[2]) : 7;
            String scen = a.length > 3 ? a[3] : "lab_leak";
            float slow = a.length > 4 ? Float.parseFloat(a[4]) : 1;
            float hours = a.length > 5 ? Float.parseFloat(a[5]) : 24;
            World w = Setup.newGame(c, size, RegionGen.COAST, seed, c.scenario(scen), 2);
            w.camX0 = Setup.originX - 1000; w.camX1 = Setup.originX + 1000; w.camY0 = Setup.originY - 1800; w.camY1 = Setup.originY + 1800;
            w.camDetail = true;
            double t0 = w.time, next = 0;
            boolean closed = false;
            while (w.time - t0 < hours * 60) {
                if (w.time - t0 > slow * 60 && !w.strategic) {
                    w.camDetail = false;
                    w.setStrategic(true);
                }
                w.step();
                if (w.time - t0 >= next || w.services.airportClosed != closed) {
                    next = Math.floor((w.time - t0) / 30) * 30 + 30;
                    closed = w.services.airportClosed;
                    System.out.printf("%s  alert %d  reported %.0f  real dead %d  flights %d (%d seeded)  airport %s%n", w.clock(), w.gov.level, w.command.nationalReported(),
                            w.totalZombies(), w.services.flightsOut, w.services.seededTotal, closed ? "CLOSED" : "open");
                }
            }
            w.shutdown();
        }
        if (what.equals("rescue")) {
            // ScaleProbe rescue [size] [seed] [cases]: people trapped by the dead in streets of the capital (from its centre
            // out) and of other towns, each in a fresh game watched at 1x: who goes, when they get there, how many come out
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            int seed = a.length > 2 ? Integer.parseInt(a[2]) : 7;
            int cases = a.length > 3 ? Integer.parseInt(a[3]) : 8;
            int ok = 0, carried = 0, trapped0 = 0;
            for (int q = 0; q < cases; q++) ok += rescueCase(c, size, seed, q, cases) ? 1 : 0;
            System.out.printf("rescues that got people out: %d of %d%n", ok, cases);
        }
        if (what.equals("campaign")) {
            // ScaleProbe campaign [size] [days] [good|idle] [scenario:seed ...]: each campaign 10 game minutes at 1x over
            // its start, then fast-forward to its end; every step timed (worst, over 40 and 60 ms) and the GC's pauses
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            float days = a.length > 2 ? Float.parseFloat(a[2]) : 30;
            boolean good = a.length > 3 && a[3].equals("good");
            String[] runs = a.length > 4 ? java.util.Arrays.copyOfRange(a, 4, a.length) : new String[]{"hold_city:1", "evacuate:1", "retake:1", "protect:1", "hold_city:2"};
            for (String run : runs) campaign(c, size, days, good, run.split(":")[0], Long.parseLong(run.split(":")[1]));
        }
        if (what.equals("officer")) {
            // ScaleProbe officer [size] [hour]: a traffic unit sent to hold a busy junction near the capital's centre in
            // the morning traffic: does it direct it (the other way held, cars through on its turn), wave a police car
            // with its siren through, and turn the town's cars back once the town is quarantined?
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            float hour = a.length > 2 ? Float.parseFloat(a[2]) : 9.5f;
            officer(c, size, hour);
        }
        if (what.equals("stuck")) {
            // ScaleProbe stuck [size] [scenario] [minutes]: the start of an outbreak watched at 1x; every 5 s, who is
            // trying to move (wants a speed) but has gone under 4 px (pushing into a wall or a corner), by kind, and
            // vehicles driving but standing for over 20 s
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            String scen = a.length > 2 ? a[2] : "lab_leak";
            int minutes = a.length > 3 ? Integer.parseInt(a[3]) : 5;
            World w = Setup.newGame(c, size, RegionGen.COAST, 7, c.scenario(scen), 2);
            float cx = Setup.originX, cy = Setup.originY;
            w.camX0 = cx - 1080; w.camX1 = cx + 1080; w.camY0 = cy - 2400; w.camY1 = cy + 2400;
            w.camDetail = true;
            Ents e = w.e;
            float[] px = new float[0], py = new float[0];
            int[] uid = new int[0];
            long[] stuckBy = new long[8], seenBy = new long[8];
            long vehStuck = 0, vehSeen = 0;
            for (int k = 0; k < minutes * 60 * 20; k++) {
                w.step();
                if (k % 100 != 0) continue;
                if (px.length < e.top) { px = java.util.Arrays.copyOf(px, e.top + 256); py = java.util.Arrays.copyOf(py, e.top + 256); uid = java.util.Arrays.copyOf(uid, e.top + 256); }
                for (int i = 0; i < e.top; i++) {
                    if (e.loc[i] != Ents.FREE) { uid[i] = -1; continue; }
                    boolean wants = e.vx[i] * e.vx[i] + e.vy[i] * e.vy[i] > 4;
                    if (uid[i] == e.uid[i] && wants && k > 0) {
                        int kind = e.kind[i];
                        seenBy[kind]++;
                        if (Math.hypot(e.x[i] - px[i], e.y[i] - py[i]) < 4) stuckBy[kind]++;
                    }
                    uid[i] = e.uid[i];
                    px[i] = e.x[i];
                    py[i] = e.y[i];
                }
                for (int v = 0; v < w.veh.top; v++) {
                    if (w.veh.state[v] != Vehicles.V_DRIVE || w.veh.flying(v)) continue;
                    vehSeen++;
                    if (w.veh.stuck[v] > 20 || w.veh.wait[v] > 20) vehStuck++;
                }
            }
            String[] kinds = {"civilians", "the dead", "police", "soldiers"};
            byte[] ks = {Ents.CIV, Ents.ZOMBIE, Ents.COP, Ents.SOLDIER};
            for (int q = 0; q < 4; q++)
                System.out.printf("%-10s trying to move but stuck: %.1f%% of %d samples%n", kinds[q], 100.0 * stuckBy[ks[q]] / Math.max(1, seenBy[ks[q]]), seenBy[ks[q]]);
            System.out.printf("vehicles driving but standing over 20 s: %.1f%% of %d samples; dead %d, people %d%n", 100.0 * vehStuck / Math.max(1, vehSeen), vehSeen, w.totalZombies(), w.livingCivilians());
            w.shutdown();
        }
        if (what.equals("worstroute")) {
            // the test's pairs on the test's country: the worst two-level route against plain A*, and how they differ
            Nation n = NationGen.generate(28672, RegionGen.COAST, 3, 2);
            RoadGraph g = n.roads;
            Rng r = new Rng(11);
            int k = 0, wa = -1, wb = -1;
            double worst = 0;
            while (k < 25) {
                int x = r.nextInt(g.nodeCount), y = r.nextInt(g.nodeCount);
                float dx = g.nx[x] - g.nx[y], dy = g.ny[x] - g.ny[y];
                if (dx * dx + dy * dy < g.shortTrip * g.shortTrip) continue;
                double q = g.routeCost(g.route2(x, y)) / g.routeCost(g.astar(x, y));
                if (q > worst) { worst = q; wa = x; wb = y; }
                k++;
            }
            int[] p1 = g.astar(wa, wb), p2 = g.route2(wa, wb);
            System.out.printf("worst %.4f: %d (%.0f, %.0f) -> %d (%.0f, %.0f), %.1f km; plain %d junctions, two-level %d%n", worst, wa, g.nx[wa], g.ny[wa], wb, g.nx[wb], g.ny[wb],
                    Math.hypot(g.nx[wa] - g.nx[wb], g.ny[wa] - g.ny[wb]) / 4000, p1.length, p2.length);
            for (int[] p : new int[][]{p1, p2}) {
                StringBuilder sb = new StringBuilder();
                int run = 0;
                boolean l1 = false;
                for (int i = 0; i + 1 < p.length; i++) {
                    int e = g.edgeBetween(p[i], p[i + 1]);
                    boolean on = g.l1Of[p[i]] >= 0 && g.l1Of[p[i + 1]] >= 0;
                    if (i > 0 && on != l1) { sb.append(l1 ? "L" : "s").append(run).append(' '); run = 0; }
                    l1 = on;
                    run++;
                }
                sb.append(l1 ? "L" : "s").append(run);
                System.out.println("   " + sb + "   cost " + g.routeCost(p));
            }
        }
        if (what.equals("army")) {
            // ScaleProbe army [size] [seed] [minutes]: the army called to an outbreak in a city at 1x with the camera
            // there; every 10 s the army's ground vehicles off the roads, on buildings, and overlapping each other
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            int seed = a.length > 2 ? Integer.parseInt(a[2]) : 7;
            int minutes = a.length > 3 ? Integer.parseInt(a[3]) : 20;
            World w = Setup.newGame(c, size, RegionGen.COAST, seed, c.scenario("sandbox"), 2);
            Region.Settlement ct = w.r.city();
            float x = ct.cx * 16f + 3000, y = ct.cy * 16f;
            w.camX0 = x - 1500; w.camX1 = x + 1500; w.camY0 = y - 2500; w.camY1 = y + 2500;
            w.camDetail = true;
            Tools.paintZombies(w, x, y, 4000, 600, -1);
            w.gov.raiseTo(4);
            boolean train = a.length > 4 && a[4].equals("train");
            int trains0 = w.stats.troopTrains;
            if (train) {
                // the farthest formation that can go by troop train is ordered to the city at once (the general keeps the rest)
                Forces.Formation best = null;
                float bd = 0;
                for (Forces.Formation f : w.forces.formations) {
                    float d = (float) Math.hypot(f.hq.x - x, f.hq.y - y);
                    if (f.alive && f.faction == Ents.SOLDIER && f.t.guns <= 0 && d > bd) { bd = d; best = f; }
                }
                System.out.println("formations " + w.forces.formations.size());
                if (best != null) {
                    best.player = true;
                    // to a station on the railway 5-10 km out first (as if it had come from there), so the order goes by train
                    RoadGraph rg = w.r.rails;
                    int b = rg.nearestNode(x, y, 8000), pick = -1;
                    for (int q = 0; q < rg.nodeCount && b >= 0; q++) {
                        float d = (float) Math.hypot(rg.nx[q] - x, rg.ny[q] - y);
                        if (d > 125000 && d < 160000 && rg.route(q, b) != null) { pick = q; break; }
                    }
                    if (pick >= 0) { best.hq.x = rg.nx[pick]; best.hq.y = rg.ny[pick]; bd = (float) Math.hypot(best.hq.x - x, best.hq.y - y); }
                    w.forces.order(best, x, y);
                    System.out.printf("ordered %s %.1f km: %s%n", best.name, bd / 4000, Forces.STATES[best.state]);
                }
            }
            java.util.TreeMap<String, long[]> crowdBy = new java.util.TreeMap<String, long[]>(), awayBy = new java.util.TreeMap<String, long[]>();
            long stopped = 0, away = 0, seen = 0, offRoad = 0, onBuilding = 0, overlap = 0, solSeen = 0, solCrowd = 0, solNN = 0;
            long[] offBy = new long[16];
            Vehicles v = w.veh;
            for (int k = 0; k < minutes * 60 * 20; k++) {
                w.step();
                if (k % 200 != 0) continue;
                int n = 0;
                for (int i = 0; i < v.top; i++) {
                    if (v.state[i] == Vehicles.V_NONE || v.type(i).flies || !v.type(i).faction.equals("army") || !w.act.activePx(v.x[i], v.y[i])) continue;
                    if (Math.abs(v.x[i] - x) > 2500 || Math.abs(v.y[i] - y) > 3500) continue;
                    n++;
                    if (v.state[i] != Vehicles.V_DRIVE && v.state[i] != Vehicles.V_PARKING && v.state[i] != Vehicles.V_PULLIN && v.crewN[i] == 0) {
                        boolean aw = Math.hypot(v.x[i] - v.homeX[i], v.y[i] - v.homeY[i]) > 300;
                        if (aw && v.parkTruck(i)) away++;
                        if (v.parkTruck(i)) stopped++;
                        String key = v.type(i).id + " " + Vehicles.STATE_NAMES[v.state[i]] + (v.squad[i] < 0 ? " no squad" : "");
                        long[] cc = awayBy.get(key);
                        if (cc == null) awayBy.put(key, cc = new long[2]);
                        cc[0]++;
                        if (aw) cc[1]++;
                    }
                    int t = w.r.tileAtPx(v.x[i], v.y[i]);
                    if (!Tile.roadish(t) && t != Tile.PAVEMENT) {
                        offRoad++;
                        offBy[v.state[i]]++;
                    }
                    if (!Tile.roadish(t) && !Tile.walkable(t)) {
                        onBuilding++;
                        if (System.getenv("BLDGDBG") != null) System.out.printf("  on building: %s %s squad %d at %.0f,%.0f home %.0f,%.0f%n", v.type(i).id, Vehicles.STATE_NAMES[v.state[i]], v.squad[i], v.x[i], v.y[i], v.homeX[i], v.homeY[i]);
                    }
                    for (int j = i + 1; j < v.top; j++)
                        if (v.state[j] != Vehicles.V_NONE && !v.flying(j) && v.type(j).faction.equals("army") && Math.abs(v.x[j] - v.x[i]) < 60 && Math.abs(v.y[j] - v.y[i]) < 60 && v.overlaps(i, j, -1)) overlap++;
                }
                seen += n;
                // soldiers on foot holding (not moving): neighbours within 10 px, and the nearest one
                Ents e = w.e;
                for (int i = 0; i < e.top; i++) {
                    if (e.loc[i] != Ents.FREE || e.kind[i] != Ents.SOLDIER || Math.abs(e.x[i] - x) > 2500 || Math.abs(e.y[i] - y) > 3500) continue;
                    if (e.vx[i] * e.vx[i] + e.vy[i] * e.vy[i] > 16) continue;
                    int nb = 0;
                    float nn = 999;
                    for (int j = 0; j < e.top; j++) {
                        if (j == i || e.loc[j] != Ents.FREE || e.kind[j] != Ents.SOLDIER) continue;
                        float dx = e.x[j] - e.x[i], dy = e.y[j] - e.y[i];
                        if (Math.abs(dx) > 30 || Math.abs(dy) > 30) continue;
                        float d = (float) Math.sqrt(dx * dx + dy * dy);
                        nn = Math.min(nn, d);
                        if (d < 10) nb++;
                    }
                    solSeen++;
                    int sid = e.squad[i];
                    String key = sid < 0 ? "no squad" : Squads.ORDER_NAMES[w.sq.get(sid).order] + "/" + w.sq.get(sid).mode;
                    long[] cc = crowdBy.get(key);
                    if (cc == null) crowdBy.put(key, cc = new long[2]);
                    cc[0]++;
                    if (nb >= 2) cc[1]++;
                    if (nb >= 2 && sid >= 0 && System.getenv("CROWDDBG") != null && cc[1] % 50 == 1) {
                        Squads.Squad sq = w.sq.get(sid);
                        System.out.printf("  crowd %s: squad %d n %d at %.0f,%.0f goal %.0f,%.0f (%.0f px) face %.2f,%.2f home %d timer %.1f idleT %.1f me %.0f,%.0f goal %.0f,%.0f%n", key, sid, sq.n,
                                e.x[i], e.y[i], sq.gx, sq.gy, Math.hypot(sq.gx - e.x[i], sq.gy - e.y[i]), sq.faceX, sq.faceY, sq.home, sq.timer, sq.idleT, e.x[i], e.y[i], e.gx[i], e.gy[i]);
                    }
                    if (nb >= 2) solCrowd++;
                    if (nn < 6) solNN++;
                }
            }
            System.out.printf("empty army trucks standing: %d samples, %.1f%% of them over 300 px from their park place%n", stopped, 100.0 * away / Math.max(1, stopped));
            for (java.util.Map.Entry<String, long[]> en : awayBy.entrySet()) System.out.printf("    %-30s %6d samples, away %.1f%%%n", en.getKey(), en.getValue()[0], 100.0 * en.getValue()[1] / en.getValue()[0]);
            System.out.printf("troop trains %d; soldiers standing %d samples: with 2+ others within 10 px %.1f%%, nearest under 6 px %.1f%%%n", w.stats.troopTrains - trains0, solSeen,
                    100.0 * solCrowd / Math.max(1, solSeen), 100.0 * solNN / Math.max(1, solSeen));
            for (java.util.Map.Entry<String, long[]> en : crowdBy.entrySet()) System.out.printf("    %-20s %6d samples, crowded %.1f%%%n", en.getKey(), en.getValue()[0], 100.0 * en.getValue()[1] / en.getValue()[0]);
            System.out.printf("army vehicle-samples %d: off the road %.1f%%, on buildings %.1f%%, overlapping pairs %.2f per sample%n", seen, 100.0 * offRoad / Math.max(1, seen),
                    100.0 * onBuilding / Math.max(1, seen), overlap / (double) Math.max(1, seen / Math.max(1, minutes * 6)));
            StringBuilder sb = new StringBuilder("    off the road by state:");
            for (int q = 0; q < 16; q++) if (offBy[q] > 0) sb.append(' ').append(Vehicles.STATE_NAMES[q]).append(' ').append(offBy[q]);
            System.out.println(sb);
            w.shutdown();
        }
        if (what.equals("rails")) {
            // ScaleProbe rails [size] [seed]: how near the railways come to each city's centre, and its stations
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 ? Integer.parseInt(a[1]) : 28672;
            World w = Setup.newGame(c, size, RegionGen.COAST, a.length > 2 ? Integer.parseInt(a[2]) : 7, c.scenario("sandbox"), 2);
            RoadGraph g = w.r.rails;
            for (Region.Settlement s : w.r.settlements) {
                if (s.kind != Region.S_CITY && !(s.kind == Region.S_TOWN && s.residents > 40000)) continue;
                float cx = s.cx * 16f, cy = s.cy * 16f, best = Float.MAX_VALUE;
                for (int e = 0; e < g.edgeCount; e++) {
                    if (!g.ealive[e]) continue;
                    float ax = g.nx[g.ea[e]], ay = g.ny[g.ea[e]], bx = g.nx[g.eb[e]], by = g.ny[g.eb[e]];
                    float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
                    float t = l2 <= 0 ? 0 : Math.max(0, Math.min(1, ((cx - ax) * dx + (cy - ay) * dy) / l2));
                    best = Math.min(best, (float) Math.hypot(ax + dx * t - cx, ay + dy * t - cy));
                }
                int stations = 0;
                float st = Float.MAX_VALUE;
                for (Region.Facility f : w.r.facilities)
                    if (f.kind == Region.F_STATION && f.settlement == s.id) { stations++; st = Math.min(st, (float) Math.hypot(f.x - cx, f.y - cy)); }
                System.out.printf("%-20s %7d people: nearest railway %.1f km from the centre, %d stations (nearest %.1f km)%n", s.name, s.residents, best / 4000, stations, st / 4000);
            }
            w.shutdown();
        }
        if (what.equals("nodes")) {
            // the road graph round a point: ScaleProbe nodes size x y radius
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            World w = Setup.newGame(c, Integer.parseInt(a[1]), RegionGen.COAST, 7, c.scenario("sandbox"), 2);
            float x = Float.parseFloat(a[2]), y = Float.parseFloat(a[3]), rad = Float.parseFloat(a[4]);
            RoadGraph g = w.r.roads;
            for (int n = 0; n < g.nodeCount; n++) {
                if (Math.hypot(g.nx[n] - x, g.ny[n] - y) > rad) continue;
                StringBuilder sb = new StringBuilder();
                for (int k = g.adjStart[n]; k < g.adjStart[n + 1]; k++) {
                    int e = g.adjEdge[k], o = g.other(e, n);
                    sb.append(String.format(" ->%d (%.0f deg, %.0f px, half %.0f, kind %d)", o, Math.toDegrees(Math.atan2(g.ny[o] - g.ny[n], g.nx[o] - g.nx[n])),
                            Math.hypot(g.nx[o] - g.nx[n], g.ny[o] - g.ny[n]), g.ehalf[e], g.ekind[e]));
                }
                System.out.printf("node %d at (%.0f, %.0f):%s%n", n, g.nx[n], g.ny[n], sb);
            }
            w.shutdown();
        }
        if (what.equals("save")) {
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int[] sizes = a.length > 1 ? parse(a) : new int[]{1024, 2304, 3072};
            for (int size : sizes) {
                save(c, size, false);
                save(c, size, true);
            }
        }
        if (what.equals("nation") || what.equals("all")) {
            int[] sizes = a.length > 1 && what.equals("nation") ? parse(a) : Nation.SIZES;
            for (int size : sizes) nation(size);
        }
        if (what.equals("sectors") || what.equals("all")) {
            Content c = Content.load(new FileInputStream("assets/content.ini"));
            int size = a.length > 1 && what.equals("sectors") ? Integer.parseInt(a[1]) : 28672;
            for (int k = 0; k < 4; k++) sectors(c, size, k);
        }
    }

    /**
     * A real game on a national map (P7): each scenario for two game hours at 1x with the camera over the start, then
     * days of fast-forward. Prints memory, step times, the active set and cache, and the outbreak's story: police
     * sent from which stations, formations and where they went, refugee columns, hordes and their speed in km/h.
     *   ScaleProbe game [size] [days] [scenario...]
     */
    static void game(Content c, int size, int days, String scen) throws Exception {
        System.out.printf("%n=== %s on %d tiles (%.0f km) ===%n", scen, size, size * 4 / 1000f);
        long base = Mem.used();
        long t0 = System.nanoTime();
        World w = Setup.newGame(c, size, RegionGen.COAST, 7, c.scenario(scen), 2);
        long ms = (System.nanoTime() - t0) / 1000000;
        Region r = w.r;
        Region.Settlement at = r.settlementAt(Setup.outbreakX, Setup.outbreakY);
        System.out.printf("built in %d ms: %s, %d people in %d settlements, %d facilities, %d junctions; starts at %s (%.1f, %.1f km)%n", ms, r.name,
                w.sec.totalPop(), r.settlements.size(), r.facilities.size(), r.roads.nodeCount, at != null ? at.name : "open country",
                Setup.outbreakX / 4000f, Setup.outbreakY / 4000f);
        System.out.printf("memory after the build: %d MB (heap in use)%n", (Mem.used() - base) >> 20);
        w.camX0 = Setup.originX - 1000; w.camX1 = Setup.originX + 1000; w.camY0 = Setup.originY - 1800; w.camY1 = Setup.originY + 1800;
        w.camDetail = true;
        int police0 = 0;
        for (Region.Facility f : r.facilities) if (f.kind == Region.F_POLICE) police0 += w.forces.armedAt(f, Ents.COP);
        System.out.printf("police waiting in %d stations: %d officers%n", count(r, Region.F_POLICE), police0);
        int newsSeen = 0;
        long stepNs = 0, worst = 0, peakMem = 0;
        int stepN = 0;
        java.util.Map<Integer, Integer> squadSeen = new java.util.HashMap<Integer, Integer>();
        for (int k = 1; k <= 2 * 60 * 20; k++) {
            long s0 = System.nanoTime();
            w.step();
            long d = System.nanoTime() - s0;
            if (k > 40) {
                stepNs += d;
                stepN++;
                worst = Math.max(worst, d);
            }
            // squads leaving stations: from where, how far from the start
            for (Squads.Squad s : w.sq.list)
                if (s.alive && s.home >= 0 && !squadSeen.containsKey(s.id)) {
                    Region.Facility f = r.facilities.get(s.home);
                    float km = (float) Math.hypot(f.x - Setup.outbreakX, f.y - Setup.outbreakY) / 4000f;
                    squadSeen.put(s.id, f.id);
                    if (squadSeen.size() <= 12) System.out.printf("  %s  %s sent from %s, %.1f km from the start%n", w.clock(), s.name, f.name, km);
                }
            if (k % 1200 == 0) {
                long mem = Mem.used() - base;
                peakMem = Math.max(peakMem, mem);
                System.out.printf("%s  dead %d (%d walking)  people %d  police out %d  active chunks %d  cache %d (%d made, %d misses)  %d MB  step %.2f ms (worst %.1f)  %s%n",
                        w.clock(), w.totalZombies(), w.sp.zCount, w.livingCivilians(), w.sq.count(Ents.COP), w.act.activeCount(), r.cache.size(), r.cache.generated,
                        r.misses, mem >> 20, stepNs / 1e6 / Math.max(1, stepN), worst / 1e6, Audit.check(w).isEmpty() ? "audit ok" : "AUDIT " + Audit.check(w));
                stepNs = worst = 0;
                stepN = 0;
                newsSeen = story(w, newsSeen, 14);
            }
        }
        java.util.Map<Integer, Integer> byStation = new java.util.TreeMap<Integer, Integer>();
        for (int f : squadSeen.values()) byStation.put(f, (byStation.containsKey(f) ? byStation.get(f) : 0) + 1);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<Integer, Integer> en : byStation.entrySet()) {
            Region.Facility f = r.facilities.get(en.getKey());
            float km = (float) Math.hypot(f.x - Setup.outbreakX, f.y - Setup.outbreakY) / 4000f;
            sb.append(String.format("%n    %3d from %s #%d (%.1f km from the start)", en.getValue(), f.name, f.id, km));
        }
        System.out.printf("squads sent in two hours: %d, by station:%s%n", squadSeen.size(), sb);
        // fast-forward
        w.camDetail = false;
        w.setStrategic(true);
        java.util.Map<Integer, float[]> hordeAt = new java.util.HashMap<Integer, float[]>();
        float hordeKmh = 0, hordeMax = 0, hordeKm = 0;
        int hordeSteps = 0;
        long ffNs = 0, ffWorst = 0;
        int ffN = 0;
        for (int k = 1; k <= days * 144; k++) {
            long s0 = System.nanoTime();
            w.step();
            long d = System.nanoTime() - s0;
            ffNs += d;
            ffN++;
            ffWorst = Math.max(ffWorst, d);
            // hordes on the move: their speed from one ten-second step to the next
            for (Strategic.Horde h : w.strat.hordes) {
                if (!h.alive) continue;
                float[] p = hordeAt.get(h.id);
                if (p != null && (p[0] != h.x || p[1] != h.y)) {
                    float kmh = (float) Math.hypot(h.x - p[0], h.y - p[1]) / 4000f / (World.STRATEGIC_DT / 3600f * 60f);
                    hordeKmh += kmh;
                    hordeSteps++;
                    hordeMax = Math.max(hordeMax, kmh);
                    hordeKm += (float) Math.hypot(h.x - p[0], h.y - p[1]) / 4000f;
                }
                hordeAt.put(h.id, new float[]{h.x, h.y});
            }
            if (k % 72 == 0) {
                long mem = Mem.used() - base;
                peakMem = Math.max(peakMem, mem);
                // hordes: their mean and top speed on the move over the last half day, and how far they went
                String hs = hordeSteps == 0 ? "" : String.format(" (on the move %.1f km/h, top %.1f, %.0f km walked)", hordeKmh / hordeSteps, hordeMax, hordeKm);
                hordeKmh = hordeMax = hordeKm = 0;
                hordeSteps = 0;
                int cols = 0, colPeople = 0;
                for (Strategic.Column cl : w.strat.columns)
                    if (cl.alive) {
                        cols++;
                        colPeople += cl.count;
                    }
                int fm = 0;
                for (Forces.Formation f : w.forces.formations) if (f.alive) fm++;
                System.out.printf("%s  dead %d  people %d  hordes %d%s  refugee columns %d (%d people)  formations %d  gov %d  %d MB  update %.2f ms (worst %.1f)  awake districts %d%n",
                        w.clock(), w.totalZombies(), w.livingCivilians(), w.strat.hordes.size(), hs, cols, colPeople, fm, w.gov.level, mem >> 20,
                        ffNs / 1e6 / ffN, ffWorst / 1e6, w.sec.idx.awakeDistricts());
                ffNs = ffWorst = 0;
                ffN = 0;
                newsSeen = story(w, newsSeen, 10);
            }
        }
        for (Forces.Formation f : w.forces.formations)
            if (f.alive) {
                String home = f.home >= 0 ? r.facilities.get(f.home).name : "-";
                System.out.printf("  formation %s (home %s): %s%s at (%.1f, %.1f km)%n", f.name, home, Forces.STATES[f.state],
                        f.task >= 0 ? ", sent to " + r.settlements.get(f.task).name : "", f.gx / 4000f, f.gy / 4000f);
            }
        System.out.printf("peak memory %d MB, now %d MB; audit %s; %d chunks made, %d reads of pages not in memory%n", peakMem >> 20, (Mem.used() - base) >> 20,
                Audit.check(w).isEmpty() ? "ok" : Audit.check(w), r.cache.generated, r.misses);
        w.shutdown();
    }

    private static int count(Region r, int kind) {
        int n = 0;
        for (Region.Facility f : r.facilities) if (f.kind == kind) n++;
        return n;
    }

    /** The radio's new lines (at most max of them). */
    private static int story(World w, int from, int max) {
        int n = w.news.log.size();
        for (int i = Math.max(from, n - max); i < n; i++) System.out.println("      | " + w.news.log.get(i).text);
        return n;
    }

    private static int[] parse(String[] a) {
        int[] s = new int[a.length - 1];
        for (int i = 1; i < a.length; i++) s[i - 1] = Integer.parseInt(a[i]);
        return s;
    }

    /**
     * The normal day's cost (Life and Commute): the same sandbox game with the life rules on and off, the camera at
     * street zoom (a phone at 0.5) over the capital's centre or a suburb, from the given hour; step times at 1x
     * alternating between the two worlds, and what is out on the streets.
     *   ScaleProbe life [size] [hour] [centre|suburb]
     */
    static void life(int size, float hour, String where) throws Exception {
        Content on = Content.load(new FileInputStream("assets/content.ini"));
        Content off = Content.load(new FileInputStream("assets/content.ini"));
        off.setRule("life", 0);
        off.setRule("lifeFlow", 0);
        World[] ws = new World[2];
        for (int k = 0; k < 2; k++) {
            long t0 = System.nanoTime();
            ws[k] = Setup.newGame(k == 0 ? on : off, size, RegionGen.COAST, 7, (k == 0 ? on : off).scenario("sandbox"), 2);
            System.out.printf("%s built in %d ms%n", k == 0 ? "life on" : "life off", (System.nanoTime() - t0) / 1000000);
        }
        float[] at = lifeSpot(ws[0], where);
        System.out.printf("camera over %s at (%.0f, %.0f), sector people %d%n", where, at[0], at[1], ws[0].sec.popIn[ws[0].r.sectorOfPx(at[0], at[1])]);
        for (World w : ws) {
            w.camX0 = at[0] - 1080; w.camX1 = at[0] + 1080; w.camY0 = at[1] - 2400; w.camY1 = at[1] + 2400;
            w.camDetail = true;
            // to the hour (fast-forwarded as numbers, then a minute at 1x for the streets to fill)
            w.camDetail = false;
            w.setStrategic(true);
            while (w.hour() < hour - 1.05f || w.hour() > hour + 2) w.step();
            w.setStrategic(false);
            w.camDetail = true;
            for (int k = 0; k < 60 * 20; k++) w.step();
        }
        long[] ns = new long[2];
        long[] worst = new long[2];
        int rounds = 12, per = 200;
        for (int r = 0; r < rounds; r++)
            for (int k = 0; k < 2; k++) {
                World w = ws[(r + k) % 2];
                int which = (r + k) % 2;
                for (int i = 0; i < per; i++) {
                    long t0 = System.nanoTime();
                    w.step();
                    long d = System.nanoTime() - t0;
                    if (r > 0) {
                        ns[which] += d;
                        worst[which] = Math.max(worst[which], d);
                    }
                }
            }
        int n = (rounds - 1) * per;
        for (int k = 0; k < 2; k++) {
            World w = ws[k];
            Life l = w.life;
            int civ = 0, cops = 0, sol = 0;
            for (int i = 0; i < w.e.top; i++) if (w.e.loc[i] == Ents.FREE) {
                if (w.e.kind[i] == Ents.CIV) civ++;
                else if (w.e.kind[i] == Ents.COP) cops++;
                else if (w.e.kind[i] == Ents.SOLDIER) sol++;
            }
            System.out.printf("%s  %s: step %.3f ms (worst %.1f)  cars %d parked %d buses %d abandoned %d trains %d  on foot %d  police %d  soldiers %d  patrols %d  vehicles %d  active chunks %d  moved by commute %d  ledger %d  %s%n",
                    k == 0 ? "life on " : "life off", w.clock(), ns[k] / 1e6 / n, worst[k] / 1e6, l.cars, l.parked, l.buses, l.abandoned, l.trains(), civ, cops, sol, UiShot.patrols(w),
                    w.veh.top, w.act.activeCount(), l.commute.moved, Audit.ledger(w), Audit.check(w).isEmpty() ? "audit ok" : "AUDIT " + Audit.check(w));
        }
        System.out.printf("extra per step: %.3f ms%n", (ns[0] - ns[1]) / 1e6 / n);
        for (World w : ws) w.shutdown();
    }

    /**
     * Street traffic at 1x (Life on): every second, how many road vehicles are driving, how many of those are stopped
     * (and how many of the stopped are within 40 px of an acute junction: two roads meeting at under 60 degrees),
     * overlapping pairs, and how many gave up waiting (Vehicles.giveUps) or squeezed past (ghosts) in all.
     *   ScaleProbe traffic [size] [hour] [centre|suburb] [minutes]
     */
    static void traffic(int size, float hour, String where, int minutes) throws Exception {
        Content c = Content.load(new FileInputStream("assets/content.ini"));
        World w = Setup.newGame(c, size, RegionGen.COAST, 7, c.scenario("sandbox"), 2);
        float[] at = lifeSpot(w, where);
        w.camX0 = at[0] - 1080; w.camX1 = at[0] + 1080; w.camY0 = at[1] - 2400; w.camY1 = at[1] + 2400;
        w.camDetail = false;
        w.setStrategic(true);
        while (w.hour() < hour - 1.05f || w.hour() > hour + 2) w.step();
        w.setStrategic(false);
        w.camDetail = true;
        for (int k = 0; k < 60 * 20; k++) w.step();
        RoadGraph g = w.r.roads;
        boolean[] acute = new boolean[g.nodeCount];
        int acuteN = 0;
        for (int n = 0; n < g.nodeCount; n++) {
            for (int i = g.adjStart[n]; i < g.adjStart[n + 1] && !acute[n]; i++)
                for (int j = i + 1; j < g.adjStart[n + 1]; j++) {
                    int o1 = g.other(g.adjEdge[i], n), o2 = g.other(g.adjEdge[j], n);
                    double a1 = Math.atan2(g.ny[o1] - g.ny[n], g.nx[o1] - g.nx[n]), a2 = Math.atan2(g.ny[o2] - g.ny[n], g.nx[o2] - g.nx[n]);
                    double d = Math.abs(a1 - a2);
                    if (d > Math.PI) d = 2 * Math.PI - d;
                    if (d < Math.PI / 3) { acute[n] = true; break; }
                }
            if (acute[n]) acuteN++;
        }
        int[] acuteList = new int[acuteN];
        for (int n = 0, q = 0; n < g.nodeCount; n++) if (acute[n]) acuteList[q++] = n;
        // the big junctions in view (six roads or more: the centre's star junctions)
        java.util.List<Integer> starL = new java.util.ArrayList<Integer>();
        for (int n = 0; n < g.nodeCount; n++)
            if (g.adjStart[n + 1] - g.adjStart[n] >= 6 && Math.abs(g.nx[n] - at[0]) < 1080 && Math.abs(g.ny[n] - at[1]) < 2400) starL.add(n);
        long stoppedStar = 0;
        for (int n : starL) System.out.printf("  star junction %d: %d roads at (%.0f, %.0f)%n", n, g.adjStart[n + 1] - g.adjStart[n], g.nx[n], g.ny[n]);
        Vehicles v = w.veh;
        long drive = 0, stopped = 0, stoppedAcute = 0, overlap = 0, policeStopped = 0, policeDrive = 0, jam = 0;
        double spdSum = 0;
        long longWait = 0;
        int peakOverlap = 0, samples = 0;
        int give0 = v.giveUps, ghost0 = v.ghosts;
        long worst = 0;
        java.util.Map<Integer, Integer> hot = new java.util.HashMap<Integer, Integer>();
        java.util.Map<String, Integer> whyN = new java.util.TreeMap<String, Integer>();
        int pairsShown = 0, parkedShown = 0;
        for (int k = 0; k < minutes * 60 * 20; k++) {
            long s0 = System.nanoTime();
            w.step();
            worst = Math.max(worst, System.nanoTime() - s0);
            if (k % 20 != 0) continue;
            samples++;
            for (int i = 0; i < v.top; i++) {
                if (v.state[i] != Vehicles.V_DRIVE || v.flying(i)) continue;
                if (!w.act.activePx(v.x[i], v.y[i])) continue;
                boolean cop = v.type(i).faction.equals("police");
                drive++;
                spdSum += v.spd[i];
                if (v.stuck[i] > 10 || v.wait[i] > 10) longWait++;
                if (cop) policeDrive++;
                if (v.spd[i] < 2) {
                    stopped++;
                    if (cop) policeStopped++;
                    if (v.wait[i] > 3 || v.stuck[i] > 3) jam++;
                    int wy = v.why[i], o = v.whyO[i];
                    String key = "why" + wy;
                    if ((wy == 1 || wy == 2) && o >= 0 && o < v.top) {
                        float dot = (float) Math.cos(v.head[o] - v.head[i]);
                        key += (v.state[o] != Vehicles.V_DRIVE ? " other " + Vehicles.STATE_NAMES[v.state[o]] : v.spd[o] < 2 ? " other stopped" : " other moving")
                                + (dot > 0.7f ? " same way" : dot < -0.7f ? " oncoming" : " crossing")
                                + (v.whyO[o] == i && v.spd[o] < 2 ? " MUTUAL" : "");
                        if (System.getenv("PAIRS") != null && v.whyO[o] == i && v.spd[o] < 2 && i < o && pairsShown++ < 25) {
                            System.out.printf("  pair why %d/%d: %d at (%.0f,%.0f) h%.2f lane? ghost %.1f wait %.1f %s | %d at (%.0f,%.0f) h%.2f ghost %.1f wait %.1f %s; d %.1f%n",
                                    wy, v.why[o], i, v.x[i], v.y[i], v.head[i], v.ghost[i], v.wait[i], v.type(i).id, o, v.x[o], v.y[o], v.head[o], v.ghost[o], v.wait[o], v.type(o).id,
                                    Math.hypot(v.x[i] - v.x[o], v.y[i] - v.y[o]));
                            System.out.println("     " + i + ": " + v.explain(i) + "\n     " + o + ": " + v.explain(o));
                        }
                    }
                    // the head of the queue this one is in
                    int hd = i, steps = 0;
                    while (steps++ < 60 && v.state[hd] == Vehicles.V_DRIVE && v.spd[hd] < 2 && v.why[hd] == 1 && v.whyO[hd] >= 0) hd = v.whyO[hd];
                    String hk = steps >= 60 ? "head: a ring" : v.state[hd] != Vehicles.V_DRIVE ? "head: " + Vehicles.STATE_NAMES[v.state[hd]] + (v.role[hd] == Vehicles.R_LIFE ? " (life)" : "")
                            : v.spd[hd] >= 2 ? "head: moving" : "head: why" + v.why[hd];
                    if (hk.equals("head: why2") && v.whyO[hd] >= 0) {
                        int bo = v.whyO[hd];
                        float dot = (float) Math.cos(v.head[bo] - v.head[hd]);
                        hk += (v.state[bo] != Vehicles.V_DRIVE ? " by " + Vehicles.STATE_NAMES[v.state[bo]] : v.spd[bo] < 2 ? " by stopped why" + v.why[bo] : " by moving")
                                + (dot > 0.7f ? " same way" : dot < -0.7f ? " oncoming" : " crossing") + (v.whyO[bo] == hd ? " MUTUAL" : "")
                                + (g.nearestNode(v.x[hd], v.y[hd], 50) >= 0 ? " @junction" : "");
                    }
                    whyN.put(hk, (whyN.containsKey(hk) ? whyN.get(hk) : 0) + 1);
                    if (System.getenv("BOXES") != null && hd == i && v.why[i] == 6 && v.stuck[i] > 8 && parkedShown++ < 12)
                        System.out.printf("  waiting %d (stuck %.1f, siren %b, %s) %s%n", i, v.stuck[i], v.siren[i], v.type(i).id, v.boxExplain(i));
                    if (System.getenv("PARKED") != null && v.state[hd] == Vehicles.V_PARKED && hd != i && parkedShown++ < 30) {
                        // where the parked car at a queue's head stands: off the nearest road's centre line, against its half width
                        int nn = g.nearestNode(v.x[hd], v.y[hd], 400);
                        String place = "";
                        float bestOff = 1e9f;
                        if (nn >= 0)
                            for (int q = g.adjStart[nn]; q < g.adjStart[nn + 1]; q++) {
                                int ee = g.adjEdge[q], oo = g.other(ee, nn);
                                float ux = g.nx[oo] - g.nx[nn], uy = g.ny[oo] - g.ny[nn], ul = (float) Math.hypot(ux, uy);
                                float rx = v.x[hd] - g.nx[nn], ry = v.y[hd] - g.ny[nn];
                                float al = (rx * ux + ry * uy) / ul, off = Math.abs(rx * uy - ry * ux) / ul;
                                if (al > -20 && al < ul + 20 && off < bestOff) {
                                    bestOff = off;
                                    place = String.format("off centre %.1f of half %.0f, %.0f px from the junction (deg %d), heading vs road %.2f", off, g.ehalf[ee], al, g.adjStart[nn + 1] - g.adjStart[nn],
                                            Math.abs(Math.sin(v.head[hd] - Math.atan2(uy, ux))));
                                }
                            }
                        int q1 = i; while (v.whyO[q1] != hd && v.whyO[q1] >= 0 && v.why[q1] == 1) q1 = v.whyO[q1];
                        System.out.printf("  parked head %d (%s, kind %d): %s; behind it %d at (%.0f,%.0f) h %.2f spd %.1f ghost %.1f ri %d/%d, %s%n", hd, v.type(hd).id, (hd < w.life.kind.length ? w.life.kind[hd] : -1), place, q1, v.x[q1], v.y[q1], v.head[q1], v.spd[q1], v.ghost[q1], v.ri[q1], v.route[q1] == null ? -1 : v.route[q1].length, v.explain(q1));
                    }
                    int jn = g.nearestNode(v.x[i], v.y[i], 50);
                    key += jn >= 0 && g.adjStart[jn + 1] - g.adjStart[jn] >= 3 ? " @junction" : " midroad";
                    whyN.put(key, (whyN.containsKey(key) ? whyN.get(key) : 0) + 1);
                    // within 150 px of an acute junction (where the lanes of its sharp pair lie over each other)
                    int n = -1;
                    for (int q = 0; q < acuteN && n < 0; q++)
                        if (Math.abs(g.nx[acuteList[q]] - v.x[i]) < 150 && Math.abs(g.ny[acuteList[q]] - v.y[i]) < 150) n = acuteList[q];
                    for (int q : starL)
                        if (Math.abs(g.nx[q] - v.x[i]) < 150 && Math.abs(g.ny[q] - v.y[i]) < 150) {
                            stoppedStar++;
                            break;
                        }
                    if (n >= 0) {
                        stoppedAcute++;
                        hot.put(n, (hot.containsKey(n) ? hot.get(n) : 0) + 1);
                    }
                }
            }
            int o = v.overlapPairs();
            overlap += o;
            peakOverlap = Math.max(peakOverlap, o);
        }
        int worstNode = -1, worstN = 0;
        for (java.util.Map.Entry<Integer, Integer> en : hot.entrySet()) if (en.getValue() > worstN) { worstN = en.getValue(); worstNode = en.getKey(); }
        System.out.printf("traffic %d %s from %.1fh, %d min (%d acute junctions of %d): driving %.1f avg, stopped %.1f%% (%.1f%% of driving stopped at acute junctions), " +
                        "jammed (waiting >3 s) %.2f avg; police driving %.1f, stopped %.1f%%; overlapping pairs %.3f avg (peak %d); gave up %d, squeezed past %d; worst step %.1f ms; worst junction %d stopped-seconds at (%.0f, %.0f)%n",
                size, where, hour, minutes, acuteN, g.nodeCount, drive / (double) samples, 100.0 * stopped / Math.max(1, drive), 100.0 * stoppedAcute / Math.max(1, drive),
                jam / (double) samples, policeDrive / (double) samples, 100.0 * policeStopped / Math.max(1, policeDrive), overlap / (double) samples, peakOverlap,
                v.giveUps - give0, v.ghosts - ghost0, worst / 1e6, worstN, worstNode >= 0 ? g.nx[worstNode] : 0, worstNode >= 0 ? g.ny[worstNode] : 0);
        System.out.printf("    mean speed of those driving %.1f px/s; waiting over 10 s %.2f avg; stopped within 150 px of a junction of six roads or more %.2f%% of driving%n", spdSum / Math.max(1, drive), longWait / (double) samples,
                100.0 * stoppedStar / Math.max(1, drive));
        if (System.getenv("WHY") != null)
            for (java.util.Map.Entry<String, Integer> en : whyN.entrySet())
                if (en.getValue() * 200 >= stopped) System.out.printf("    %5.1f%%  %s%n", 100.0 * en.getValue() / stopped, en.getKey());
        w.shutdown();
    }

    static void officer(Content c, int size, float hour) throws Exception {
        World w = Setup.newGame(c, size, RegionGen.COAST, 7, c.scenario("sandbox"), 2);
        float[] at = lifeSpot(w, "centre");
        w.camX0 = at[0] - 1080; w.camX1 = at[0] + 1080; w.camY0 = at[1] - 2400; w.camY1 = at[1] + 2400;
        w.camDetail = false;
        w.setStrategic(true);
        while (w.hour() < hour - 1.05f || w.hour() > hour + 2) w.step();
        w.setStrategic(false);
        w.camDetail = true;
        for (int k = 0; k < 60 * 20; k++) w.step();
        RoadGraph g = w.r.roads;
        // the busiest plain junction near the middle of the view: the one most cars are heading for
        int[] heading = new int[g.nodeCount];
        for (int k = 0; k < 60 * 20; k++) {
            w.step();
            if (k % 20 != 0) continue;
            for (int v = 0; v < w.veh.top; v++)
                if (w.veh.state[v] == Vehicles.V_DRIVE && w.veh.route[v] != null && w.veh.ri[v] + 1 < w.veh.route[v].length) heading[w.veh.route[v][w.veh.ri[v] + 1]]++;
        }
        int node = -1;
        for (int n = 0; n < g.nodeCount; n++) {
            int deg = g.adjStart[n + 1] - g.adjStart[n];
            if (deg != 4 || Math.abs(g.nx[n] - at[0]) > 900 || Math.abs(g.ny[n] - at[1]) > 1800) continue;
            boolean square = true;
            for (int i = g.adjStart[n]; i < g.adjStart[n + 1]; i++)
                for (int j = i + 1; j < g.adjStart[n + 1]; j++) {
                    int o1 = g.other(g.adjEdge[i], n), o2 = g.other(g.adjEdge[j], n);
                    double d = Math.abs(Math.atan2(g.ny[o1] - g.ny[n], g.nx[o1] - g.nx[n]) - Math.atan2(g.ny[o2] - g.ny[n], g.nx[o2] - g.nx[n]));
                    if (d > Math.PI) d = 2 * Math.PI - d;
                    if (d < Math.toRadians(70)) square = false;
                }
            if (!square) continue;
            if (node < 0 || heading[n] > heading[node]) node = n;
        }
        float nx = g.nx[node], ny = g.ny[node];
        int st = g.nset[node];
        Region.Facility police = null;
        for (Region.Facility f : w.r.facilities)
            if (f.kind == Region.F_POLICE && (police == null || Math.hypot(f.x - nx, f.y - ny) < Math.hypot(police.x - nx, police.y - ny))) police = f;
        System.out.printf("junction %d (%d roads) at (%.0f, %.0f), %d cars heading for it in a minute; traffic unit from %s, %.1f km off%n", node, g.adjStart[node + 1] - g.adjStart[node],
                nx, ny, heading[node], police.name, Math.hypot(police.x - nx, police.y - ny) / 4000);
        Vehicles vh = w.veh;
        for (int phase = -1; phase < 3; phase++) {
            if (phase == 0) {
                Squads.Squad sq = w.forces.deploy(police, c.squadT("traffic"));
                w.sq.order(sq, Squads.O_HOLD, nx, ny);
                int k = 0;
                while (w.veh.heldN == 0 && k++ < 20 * 600) w.step();
                System.out.printf("held after %.0f s%n", k / 20f);
            }
            if (phase == 2) w.command.setQuarantine(st, true);
            int p0 = vh.heldForPhase, q0 = vh.heldForPriority, t0 = vh.turnedBack;
            int lifeThrough = 0, prioThrough = 0, wrongWay = 0;
            int[] lastNext = new int[vh.top + 64];
            java.util.Arrays.fill(lastNext, -1);
            float sirenWait = 0;
            int heldSteps = 0;
            int siren = -1;
            if (phase == 1) {
                // a police car with its siren on, sent across the junction from a street behind it
                Squads.Squad ps = w.forces.deploy(police, c.squadT("patrol"));
                if (ps != null && ps.vehicle >= 0) {
                    // put on the street before the junction (two roads back), its way on across it
                    siren = ps.vehicle;
                    int n1 = g.other(g.adjEdge[g.adjStart[node]], node), n2 = g.other(g.adjEdge[g.adjStart[node] + 2], node);
                    int n0 = n1;
                    for (int q = g.adjStart[n1]; q < g.adjStart[n1 + 1]; q++) {
                        int o = g.other(g.adjEdge[q], n1);
                        if (o != node && Math.abs(Math.atan2(g.ny[o] - g.ny[n1], g.nx[o] - g.nx[n1]) - Math.atan2(g.ny[n1] - ny, g.nx[n1] - nx)) < 0.3) n0 = o;
                    }
                    vh.x[siren] = g.nx[n0];
                    vh.y[siren] = g.ny[n0];
                    vh.head[siren] = (float) Math.atan2(g.ny[n1] - g.ny[n0], g.nx[n1] - g.nx[n0]);
                    vh.route[siren] = n0 == n1 ? new int[]{n1, node, n2} : new int[]{n0, n1, node, n2};
                    vh.ri[siren] = 0;
                    vh.state[siren] = Vehicles.V_DRIVE;
                    vh.destX[siren] = g.nx[n2];
                    vh.destY[siren] = g.ny[n2];
                    vh.siren[siren] = true;
                }
            }
            for (int s = 0; s < 20 * 120; s++) {
                // (held there: with nobody dead about, the mayor would lift it within the hour)
                if (phase == 2) w.command.quarantine[st] = true;
                w.step();
                if (lastNext.length < vh.top) lastNext = java.util.Arrays.copyOf(lastNext, vh.top + 64);
                for (int v = 0; v < vh.top; v++) {
                    boolean onIt = vh.state[v] == Vehicles.V_DRIVE && vh.route[v] != null && vh.ri[v] + 1 < vh.route[v].length;
                    int nb = onIt ? vh.route[v][vh.ri[v] + 1] : -1, cur = onIt ? vh.route[v][vh.ri[v]] : -1;
                    if (lastNext[v] == node && cur == node) {
                        if (vh.role[v] == Vehicles.R_LIFE && !vh.siren[v]) lifeThrough++;
                        else prioThrough++;
                    }
                    lastNext[v] = nb;
                }
                if (siren >= 0 && vh.state[siren] == Vehicles.V_DRIVE && vh.spd[siren] < 2 && Math.hypot(vh.x[siren] - nx, vh.y[siren] - ny) < 200) sirenWait += World.DT;
                if (vh.heldN > 0) heldSteps++;
            }
            System.out.printf("%s: city cars through %d, convoys and emergency vehicles through %d; car-seconds held for the other way's turn %.0f, for a convoy or siren %.0f; turned back %d%s%n",
                    phase == -1 ? "two minutes before the officer" : phase == 0 ? "two minutes held" : phase == 1 ? "with a police car on its siren" : "the town quarantined", lifeThrough, prioThrough,
                    (vh.heldForPhase - p0) * World.DT, (vh.heldForPriority - q0) * World.DT, vh.turnedBack - t0,
                    siren >= 0 ? String.format(", the siren car stood %.1f s at the junction", sirenWait) : "");
            System.out.printf("    the officer on the junction %.0f%% of the time%n", heldSteps * 100f / (20 * 120));
        }
        w.shutdown();
    }

    static void campaign(Content c, int size, float days, boolean good, String scen, long seed) throws Exception {
        World w = Setup.newGame(c, size, RegionGen.COAST, seed, c.scenario(scen), 2);
        if (good) Actions.generalCommands(w, true);
        w.camX0 = Setup.originX - 1000; w.camX1 = Setup.originX + 1000; w.camY0 = Setup.originY - 1800; w.camY1 = Setup.originY + 1800;
        w.camDetail = true;
        for (int k = 0; k < 10 * 20; k++) w.step();
        w.camDetail = false;
        w.setStrategic(true);
        java.util.List<java.lang.management.GarbageCollectorMXBean> gcs = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();
        long gc0 = 0;
        for (java.lang.management.GarbageCollectorMXBean b : gcs) gc0 += b.getCollectionTime();
        long worst = 0, total = 0, worstCpu = 0;
        int cpuOver60 = 0;
        java.lang.management.ThreadMXBean tmx = java.lang.management.ManagementFactory.getThreadMXBean();
        int n = 0, over40 = 0, over60 = 0, over100 = 0;
        double t0 = w.time;
        String worstAt = "";
        // SAMPLE=1: a watchdog takes the main thread's stack every 5 ms once a step has run 40 ms, and prints where
        // the slow steps spent their time (the deepest frames of ours)
        final boolean sample = System.getenv("SAMPLE") != null;
        // PARTS=1: what each part of the step took in the steps over 50 ms (mean and most)
        if (System.getenv("PARTS") != null) World.partNs = new long[64];
        int slowSteps = 0;
        final java.util.Map<String, Long> partSum = new java.util.HashMap<String, Long>(), partMax = new java.util.HashMap<String, Long>();
        final Thread main = Thread.currentThread();
        final long[] stepStart = {0};
        final java.util.Map<String, Integer> where = new java.util.HashMap<String, Integer>();
        Thread dog = null;
        if (sample) {
            dog = new Thread() {
                public void run() {
                    while (true) {
                        try { Thread.sleep(5); } catch (InterruptedException e) { return; }
                        long s = stepStart[0];
                        if (s == 0 || System.nanoTime() - s < 40e6) continue;
                        StackTraceElement[] st = main.getStackTrace();
                        StringBuilder sb = new StringBuilder();
                        int got = 0;
                        for (StackTraceElement el : st) {
                            if (!el.getClassName().startsWith("com.instantaxtion")) continue;
                            if (got > 0) sb.append(" < ");
                            sb.append(el.getClassName().substring(el.getClassName().lastIndexOf('.') + 1)).append('.').append(el.getMethodName());
                            if (++got == 4) break;
                        }
                        synchronized (where) {
                            String k = sb.toString();
                            where.put(k, (where.containsKey(k) ? where.get(k) : 0) + 1);
                        }
                    }
                }
            };
            dog.setDaemon(true);
            dog.start();
        }
        while (!w.ended && w.time - t0 < days * 1440) {
            long s0 = System.nanoTime(), c0 = tmx.getCurrentThreadCpuTime();
            stepStart[0] = s0;
            w.step();
            stepStart[0] = 0;
            long d = System.nanoTime() - s0;
            long cd = tmx.getCurrentThreadCpuTime() - c0;
            if (cd > worstCpu) worstCpu = cd;
            if (cd > 60e6) cpuOver60++;
            total += d;
            n++;
            if (d > 40e6) over40++;
            if (d > 60e6) over60++;
            if (d > 100e6) over100++;
            if (World.partNs != null && d > 50e6) {
                slowSteps++;
                for (int q = 0; q < Math.min(w.partNames.size(), World.partNs.length); q++) {
                    String nm = w.partNames.get(q);
                    partSum.put(nm, (partSum.containsKey(nm) ? partSum.get(nm) : 0L) + World.partNs[q]);
                    if (World.partNs[q] > (partMax.containsKey(nm) ? partMax.get(nm) : 0L)) partMax.put(nm, World.partNs[q]);
                }
            }
            if (World.partNs != null) java.util.Arrays.fill(World.partNs, 0);
            if (d > worst) {
                worst = d;
                worstAt = w.clock();
            }
        }
        long gc = 0;
        for (java.lang.management.GarbageCollectorMXBean b : gcs) gc += b.getCollectionTime();
        System.out.printf("%-9s seed %d %s: %s on %s, %d steps, mean %.1f ms, worst %.0f ms (%s), over 40 ms %d, over 60 ms %d, over 100 ms %d; GC %d ms; main thread CPU: worst %.0f ms, over 60 ms %d%n", scen, seed, good ? "good" : "idle",
                w.ended ? (w.won ? "won" : "lost") : "going", w.clock(), n, total / 1e6 / Math.max(1, n), worst / 1e6, worstAt, over40, over60, over100, gc - gc0, worstCpu / 1e6, cpuOver60);
        if (slowSteps > 0) {
            java.util.List<String> names = new java.util.ArrayList<String>(partSum.keySet());
            final java.util.Map<String, Long> ps = partSum;
            java.util.Collections.sort(names, new java.util.Comparator<String>() {
                public int compare(String x, String y) { return Long.compare(ps.get(y), ps.get(x)); }
            });
            StringBuilder sb = new StringBuilder();
            for (int q = 0; q < Math.min(8, names.size()); q++)
                sb.append(String.format("  %s %.1f (most %.0f)", names.get(q), partSum.get(names.get(q)) / 1e6 / slowSteps, partMax.get(names.get(q)) / 1e6));
            System.out.printf("    in the %d steps over 50 ms, ms:%s%n", slowSteps, sb);
        }
        World.partNs = null;
        RoadGraph rg = w.r.roads;
        System.out.printf("    long trips planned %d, %.1f ms each, the longest %.0f ms; answered from the cache %d%n", rg.route2Calls, rg.route2Ns / 1e6 / Math.max(1, rg.route2Calls),
                rg.route2Worst / 1e6, rg.routeHits);
        if (dog != null) {
            dog.interrupt();
            java.util.List<java.util.Map.Entry<String, Integer>> es = new java.util.ArrayList<java.util.Map.Entry<String, Integer>>(where.entrySet());
            java.util.Collections.sort(es, new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
                public int compare(java.util.Map.Entry<String, Integer> x, java.util.Map.Entry<String, Integer> y) { return y.getValue() - x.getValue(); }
            });
            for (int i = 0; i < Math.min(14, es.size()); i++) System.out.printf("    %4d x 5 ms  %s%n", es.get(i).getValue(), es.get(i).getKey());
        }
        w.shutdown();
    }

    /** One trapped street (case q of n: the capital at q * 2.5 km from its centre for the first half, the other towns after). */
    static boolean rescueCase(Content c, int size, int seed, int q, int n) throws Exception {
        World w = Setup.newGame(c, size, RegionGen.COAST, seed, c.scenario("sandbox"), 2);
        Region.Settlement ct = w.r.city();
        float want = q * 2500f;
        Region.Settlement in = ct;
        if (q >= n / 2) {
            // the (q - n/2)-th biggest other town
            java.util.List<Region.Settlement> towns = new java.util.ArrayList<Region.Settlement>();
            for (Region.Settlement s : w.r.settlements) if (s != ct && (s.kind == Region.S_CITY || s.kind == Region.S_TOWN)) towns.add(s);
            java.util.Collections.sort(towns, new java.util.Comparator<Region.Settlement>() {
                public int compare(Region.Settlement x, Region.Settlement y) { return y.residents - x.residents; }
            });
            in = towns.get(Math.min(towns.size() - 1, (q - n / 2) * 3));
            want = 0;
        }
        int s = -1;
        float bd = Float.MAX_VALUE;
        for (int k = 0; k < w.sec.n; k++) {
            if (w.sec.settlement[k] != in.id || w.sec.popIn[k] < 120 || w.sec.popIn[k] > 1500) continue;
            float d = Math.abs((float) Math.hypot(w.sec.cx(k) - in.cx * 16f, w.sec.cy(k) - in.cy * 16f) - want);
            if (d < bd) {
                bd = d;
                s = k;
            }
        }
        if (s < 0) {
            w.shutdown();
            return false;
        }
        float x = w.sec.cx(s), y = w.sec.cy(s);
        w.camX0 = x - 1000; w.camX1 = x + 1000; w.camY0 = y - 1800; w.camY1 = y + 1800;
        w.camDetail = true;
        for (int k = 0; k < 20; k++) w.step();
        int people0 = w.sec.popIn[s];
        w.sec.zIn[w.sec.touch(s)] += Math.max(40, people0 / 2);
        float sent = -1, there = -1;
        String how = "nobody";
        float nearest = Float.MAX_VALUE;
        for (Region.Facility f : w.r.facilities)
            if (f.kind == Region.F_POLICE && f.settlement == in.id) nearest = Math.min(nearest, (float) Math.hypot(f.x - x, f.y - y));
        int lifted0 = w.services.lifted, road0 = w.services.rescuedTotal;
        double t0 = w.time;
        for (int k = 0; k < 20 * 300; k++) {
            w.step();
            float t = (float) (w.time - t0);
            if (System.getenv("RDBG") != null && k % 200 == 0) {
                for (Services.Rescue r : w.services.rescues) {
                    Squads.Squad sq = r.squad >= 0 ? w.sq.get(r.squad) : null;
                    System.out.printf("    t %.0f road phase %d bus state %d at %.0f px from the door, spd %.1f, aboard %d; squad %s %s; dead near the bus %d, sector people %d dead %d%n", t, r.phase,
                            w.veh.state[r.bus], Math.hypot(w.veh.x[r.bus] - r.x, w.veh.y[r.bus] - r.y), w.veh.spd[r.bus], w.veh.crewN[r.bus], sq == null ? "-" : sq.alive ? "alive" : "dead",
                            sq == null ? "" : String.format("%.0f px from the door, mode %d", Math.hypot(w.sq.where(sq)[0] - r.x, w.sq.where(sq)[1] - r.y), sq.mode),
                            w.sp.zombiesNear(w.e, w.veh.x[r.bus], w.veh.y[r.bus], 90, 99), w.sec.popIn[s], w.sec.zIn[s] + w.sp.secZ[s]);
                }
                for (Services.AirTask a2 : w.services.air)
                    System.out.printf("    t %.0f air kind %d phase %d heli state %d at %.0f px from the pickup, aboard %d; sector people %d dead %d%n", t, a2.kind, a2.phase, w.veh.state[a2.v],
                            Math.hypot(w.veh.x[a2.v] - a2.px, w.veh.y[a2.v] - a2.py), w.veh.crewN[a2.v], w.sec.popIn[s], w.sec.zIn[s] + w.sp.secZ[s]);
            }
            for (Services.Rescue r : w.services.rescues)
                if (r.sector == s) {
                    if (sent < 0) { sent = t; how = "road"; }
                    if (there < 0 && r.out > 0) there = t;
                }
            for (Services.AirTask a : w.services.air)
                if (a.kind == Services.T_RESCUE && a.sector == s) {
                    if (sent < 0) { sent = t; how = "air"; }
                    if (there < 0 && w.veh.crewN[a.v] > 0) there = t;
                }
            if (sent >= 0 && w.services.rescues.isEmpty() && w.services.air.isEmpty() && t > 30) break;
        }
        int out = w.services.lifted - lifted0 + w.services.rescuedTotal - road0;
        System.out.printf("  %-18s %4.1f km out, station %4.1f km: %d people, %s sent at %.0f s, there at %.0f s, %d carried out; left in the street %d, the dead there %d%n",
                in.name, Math.hypot(x - in.cx * 16f, y - in.cy * 16f) / 4000, nearest / 4000, people0, how, sent, there, out, w.sec.popIn[s], w.sec.zIn[s] + w.sp.secZ[s]);
        w.shutdown();
        return out > 0;
    }

    /** The capital's centre, or a suburb of it (a lived-in sector a few km out). */
    static float[] lifeSpot(World w, String where) {
        Region.Settlement c = w.r.city();
        float x = c.cx * 16f, y = c.cy * 16f;
        if (where.equals("centre")) return new float[]{x, y};
        float best = -1, bx = x, by = y;
        Sectors sec = w.sec;
        for (int s = 0; s < sec.n; s++) {
            if (sec.settlement[s] != c.id || sec.home[s] <= 0) continue;
            float d = (float) Math.hypot(sec.cx(s) - x, sec.cy(s) - y);
            float want = w.national ? 12000 : 2500;
            // houses in gardens: a suburb on a national map, else plenty of homes and little work
            boolean sub = w.r.nation != null ? w.r.nation.district[s] == Nation.D_SUBURB
                    : w.life.commute.jobs(s) < 0.15f * sec.home[s] && w.life.commute.busy(s) < 0.6f;
            float score = -Math.abs(d - want) + (sub ? 6000 : 0) + Math.min(sec.home[s], 3000) * 0.3f;
            if (score > best) {
                best = score;
                bx = sec.cx(s);
                by = sec.cy(s);
            }
        }
        return new float[]{bx, by};
    }

    static void world(Content c, int size) throws Exception {
        long base = Mem.used();
        long t0 = System.nanoTime();
        World w = Setup.newGame(c, size, RegionGen.COAST, 7, c.scenario("sandbox"), 2);
        long ms = (System.nanoTime() - t0) / 1000000;
        for (int k = 0; k < 40; k++) w.step();
        long u = Mem.used() - base;
        System.out.printf("world %d tiles: %d MB, built in %d ms, %d buildings, %d people, %d sectors, %d junctions%n", size, u >> 20, ms,
                w.r.bCount, w.sec.totalPop(), w.sec.n, w.r.roads.nodeCount);
        for (String line : Mem.components(w)) System.out.println("    " + line);
        // street level: the step with the once-a-second update against the others
        long sec = 0, plain = 0;
        int ns = 0, np = 0;
        for (int k = 0; k < 400; k++) {
            boolean s = (w.tick + 1) % 20 == 0;
            long s0 = System.nanoTime();
            w.step();
            long d = System.nanoTime() - s0;
            if (s) {
                sec += d;
                ns++;
            } else {
                plain += d;
                np++;
            }
        }
        System.out.printf("    street step %.2f ms; the once-a-second update adds %.2f ms%n", plain / 1e6 / np, (sec / (double) ns - plain / (double) np) / 1e6);
        System.out.println("    " + Probe.fastForward(w, 432));
        w.shutdown();
    }

    /**
     * A world with a national map's sectors, filled from a Nation (until P7 there are no chunks behind it: every
     * page is one shared page of grass, or of water where the nation's sector is mostly water, so the tiles cost
     * nothing; no facilities, roads or buildings). Then: 0 a quiet country, 1 the capital's streets full of the dead,
     * 2 every settlement's streets, 3 every sector where anyone lives.
     */
    static World nationalWorld(Content c, Nation n) {
        int size = n.size;
        Region r = new Region(size, size, n.seed, n.preset, Nation.SECT, false);
        byte[] grass = new byte[4096], water = new byte[4096], open = new byte[1024], shut = new byte[1024];
        java.util.Arrays.fill(grass, (byte) Tile.GRASS);
        java.util.Arrays.fill(water, (byte) Tile.WATER);
        java.util.Arrays.fill(open, (byte) 1);
        int ns = r.secW * r.secH;
        for (int s = 0; s < ns; s++) {
            boolean wet = n.sum(Nation.SUM_WATER, s) > 160;
            r.store.tile[s] = wet ? water : grass;
            r.store.nav[s] = wet ? shut : open;
        }
        r.name = n.name;
        for (Region.Settlement st : n.settlements) {
            st.hubNode = -1;
            st.edgeNodes.clear();
            st.grid = st.water = st.phone = -1;
            r.settlements.add(st);
        }
        World w = new World(c, r, n.seed, 2, true);
        Sectors sec = w.sec;
        for (int s = 0; s < sec.n; s++) {
            sec.settlement[s] = n.secSettlement[s];
            sec.home[s] = sec.popIn[s] = n.residents[s];
        }
        sec.connectivity();
        sec.idx.reindex();
        return w;
    }

    static void sectors(Content c, int size, int which) {
        Nation n = NationGen.generate(size, RegionGen.COAST, 7, 2);
        World w = nationalWorld(c, n);
        Sectors sec = w.sec;
        String what;
        if (which == 0) what = "quiet country";
        else if (which == 1) {
            // the capital's streets: about 5k sectors awake
            int cap = n.capital().id, put = 0;
            for (int s : sec.idx.bySettlement[cap])
                if (sec.home[s] > 0) {
                    sec.zIn[sec.touch(s)] += 40;
                    put++;
                }
            what = "war in the capital (" + put + " sectors with the dead)";
        } else {
            // 2: every town and city falls (the dead in each settlement's streets); 3: everywhere anyone lives, the
            // farms and the countryside too
            int put = 0;
            for (int s = 0; s < sec.n; s++)
                if (sec.home[s] > 0 && (which == 3 || sec.settlement[s] >= 0)) {
                    sec.zIn[sec.touch(s)] += Math.max(10, sec.home[s] / 20);
                    put++;
                }
            what = (which == 2 ? "every town falls (" : "the whole country, fields too (") + put + " sectors with the dead)";
        }
        System.out.printf("sectors %d tiles, %s: %d sectors, %d districts, %d people%n", size, what, sec.n, sec.idx.dn, sec.totalPop());
        // street speed: the step that runs the once-a-second update against those that don't
        for (int k = 0; k < 60; k++) w.step();
        long secNs = 0, plainNs = 0;
        int sn = 0, pn = 0;
        long awake = 0;
        for (int k = 0; k < 600; k++) {
            boolean s1 = (w.tick + 1) % 20 == 0;
            long t0 = System.nanoTime();
            w.step();
            long d = System.nanoTime() - t0;
            if (s1) {
                secNs += d;
                sn++;
                awake += sec.idx.lastAwakeSectors;
            } else {
                plainNs += d;
                pn++;
            }
        }
        System.out.printf("    1x: the once-a-second update %.2f ms (a plain step %.2f ms), %d sectors awake%n", (secNs / (double) sn - plainNs / (double) pn) / 1e6,
                plainNs / 1e6 / pn, awake / sn);
        for (int pass = 0; pass < 2; pass++) {
            boolean stag = pass == 1;
            sec.idx.stagger = stag;
            w.setStrategic(true);
            for (int k = 0; k < 20; k++) w.step();
            long t0 = System.nanoTime();
            awake = 0;
            for (int k = 0; k < 144; k++) {
                w.step();
                awake += sec.idx.lastAwakeSectors;
            }
            double ms = (System.nanoTime() - t0) / 1e6;
            System.out.printf("    fast-forward%s: %.2f ms an update, a game day in %.2f s, %d sectors awake, %d dead, %d people%n", stag ? " (staggered)" : "", ms / 144, ms / 1000,
                    awake / 144, w.totalZombies(), sec.totalPop());
            w.setStrategic(false);
        }
        w.shutdown();
    }

    static void nation(int size) {
        long best = Long.MAX_VALUE;
        Nation n = null;
        for (int i = 0; i < 2; i++) {
            n = null;
            long base = Mem.used();
            n = NationGen.generate(size, RegionGen.COAST, 7, 2);
            best = Math.min(best, n.buildMs);
            if (i == 1) {
                long u = Mem.used() - base;
                System.out.printf("nation %d tiles (%.0f km): built in %d ms (best of 2), %.1f MB measured, %.1f MB by its arrays%n", size, size / Nation.KM, best,
                        u / 1048576.0, n.memoryBytes() / 1048576.0);
            }
        }
        System.out.println("    " + NationShot.summary(n));
        int[] kinds = new int[Region.FKINDS];
        for (Region.Facility f : n.facilities) kinds[f.kind]++;
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < Region.FKINDS; k++) if (kinds[k] > 0) sb.append(Region.FNAMES[k]).append(' ').append(kinds[k]).append(", ");
        System.out.println("    facilities: " + sb);
        StringBuilder cs = new StringBuilder();
        for (Region.Settlement s : n.settlements)
            if (s.kind == Region.S_CITY) cs.append(s.name).append(' ').append(s.residents).append(" (").append(String.format("%.1f", s.radius * 2 / Nation.KM)).append(" km), ");
        System.out.println("    cities: " + cs);
        RoadGraph g = n.roads;
        System.out.printf("    roads: %d junctions, %d edges, level 1 %d junctions; edge buckets %d entries; graph %.1f MB%n", g.nodeCount, g.edgeCount, g.l1Count,
                g.chunkEdge.length, g.memoryBytes() / 1048576.0);
        Rng r = new Rng(5);
        double sum = 0, worst = 0;
        long t1 = 0, t2 = 0, s1 = 0, s2 = 0;
        int unreachable = 0;
        int k = 0;
        while (k < Integer.getInteger("zcs.pairs", 30)) {
            int x = r.nextInt(g.nodeCount), y = r.nextInt(g.nodeCount);
            float dx = g.nx[x] - g.nx[y], dy = g.ny[x] - g.ny[y];
            if (dx * dx + dy * dy < g.shortTrip * g.shortTrip) continue;
            long q0 = g.searched, a0 = System.nanoTime();
            int[] p1 = g.astar(x, y);
            long q1 = g.searched, a1 = System.nanoTime();
            int[] p2 = g.route2(x, y);
            long a2 = System.nanoTime();
            t1 += a1 - a0;
            t2 += a2 - a1;
            s1 += q1 - q0;
            s2 += g.searched - q1;
            if (p1 == null) { unreachable++; k++; continue; }
            double ratio = g.routeCost(p2) / g.routeCost(p1);
            sum += ratio;
            worst = Math.max(worst, ratio);
            k++;
        }
        System.out.printf("    routes over 3 km: two-level cost %.4f of plain A* on average, %.4f at worst; plain %.1f ms (%d junctions), two-level %.1f ms (%d)%n",
                sum / k, worst, t1 / 1e6 / k, s1 / k, t2 / 1e6 / k, s2 / k);
        System.out.printf("    level 1: %d streets added to join its pieces%n", g.l1Bridges);
        System.out.printf("    two-level searches that fell back to plain A*: %d of %d (%d with no level-1 road found near an end; %d pairs not joined by road at all)%n", g.fallbacks, k, g.fallGather, unreachable);
    }

    /** An outbreak (2,000 dead painted round the origin) 40 s in, an air strike on it, 20 s more: the save's size before and after compression. */
    static void save(Content c, int size, boolean sparse) throws Exception {
        boolean was = ActiveSet.sparseDefault;
        ActiveSet.sparseDefault = sparse;
        try {
            World w = Setup.newGame(c, size, RegionGen.COAST, 7, c.scenario("lab_leak"), 2);
            w.camX0 = Setup.originX - 600;
            w.camX1 = Setup.originX + 600;
            w.camY0 = Setup.originY - 900;
            w.camY1 = Setup.originY + 900;
            w.camDetail = true;
            Tools.paintZombies(w, Setup.originX, Setup.originY, 2000, 600, -1);
            for (int k = 0; k < 40 * 20; k++) w.step();
            Actions.strike(w, Setup.originX + 300, Setup.originY + 200);
            for (int k = 0; k < 20 * 20; k++) w.step();
            long t0 = System.nanoTime();
            SaveIO.Snapshot raw = SaveIO.snapshot(w);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            SaveIO.compress(raw, bo);
            long ms = (System.nanoTime() - t0) / 1000000;
            System.out.printf("save %d %s: %d KB raw, %d KB compressed (%d ms); %d dead, %d buildings lost%n", size, sparse ? "sparse" : "dense ",
                    raw.length() >> 10, bo.size() >> 10, ms, w.totalZombies(), w.stats.buildingsLost);
            w.shutdown();
        } finally {
            ActiveSet.sparseDefault = was;
        }
    }
}
