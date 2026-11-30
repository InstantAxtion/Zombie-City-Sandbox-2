package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;

/**
 * Tests of real places (RealMap, RealMapGen, OsmImport): a small made-up town in OSM's own XML
 * (desktop/testdata/sample-town.osm) converted, laid out and played; saved, loaded and replayed exactly; the bundled
 * towns read and lay out the same every time. Generated maps are untouched (the golden test says so).
 */
final class RealMapTests {
    private RealMapTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    /** The sample town converted, and registered so games can be started on it (by its id). */
    static RealMap sample() throws Exception {
        OsmImport imp = new OsmImport();
        imp.read(new File("desktop/testdata/sample-town.osm"));
        RealMap m = imp.convert(null, 16);
        byte[] data = m.toBytes();
        RealMap.register(data);
        return RealMap.read(data, false);
    }

    static World game(RealMap m, String scenario) {
        return Setup.newGame(Tests.content(), m.side, RealMap.PRESET, m.id, scenario == null ? null : Tests.content().scenario(scenario), 2, Roles.GOD, 60000);
    }

    static void define() {
        Tests.add("real: OsmImport converts the sample town", new Tests.T() {
            public void run() throws Exception {
                RealMap m = sample();
                check(m.name.equals("Sampleton"), "named after its biggest place: " + m.name);
                check(m.side % 64 == 0 && m.side >= 200 && m.side <= 320, "about a kilometre: " + m.side + " tiles");
                int[] kinds = new int[RealMap.L_KINDS];
                boolean bridge = false;
                for (RealMap.Line l : m.lines) {
                    kinds[l.kind]++;
                    bridge |= (l.flags & RealMap.F_BRIDGE) != 0;
                }
                check(kinds[RealMap.L_PRIMARY] > 0 && kinds[RealMap.L_SECONDARY] > 0 && kinds[RealMap.L_STREET] > 0, "roads by class");
                check(kinds[RealMap.L_RAIL] > 0 && kinds[RealMap.L_RIVER] > 0 && kinds[RealMap.L_PATH] > 0, "railway, river, paths");
                check(bridge, "bridges kept");
                int[] bk = new int[RealMap.K_KINDS];
                for (RealMap.Building b : m.buildings) bk[b.kind]++;
                check(bk[RealMap.K_HOUSE] > 100 && bk[RealMap.K_APARTMENTS] == 4, "homes: " + bk[RealMap.K_HOUSE] + " houses, " + bk[RealMap.K_APARTMENTS] + " blocks");
                check(bk[RealMap.K_HOSPITAL] == 1 && bk[RealMap.K_POLICE] == 1 && bk[RealMap.K_FIRE] == 1 && bk[RealMap.K_SCHOOL] == 1
                        && bk[RealMap.K_POWER] == 1 && bk[RealMap.K_TOWNHALL] == 1 && bk[RealMap.K_RETAIL] == 1 && bk[RealMap.K_WAREHOUSE] == 1,
                        "services by their tags");
                check(m.pois.size() == 1 && m.pois.get(0).kind == RealMap.K_STATION, "the station (a point) kept");
                boolean water = false, park = false, forest = false, farm = false;
                for (RealMap.Area a : m.areas) {
                    water |= a.kind == RealMap.A_WATER;
                    park |= a.kind == RealMap.A_PARK;
                    forest |= a.kind == RealMap.A_FOREST;
                    farm |= a.kind == RealMap.A_FARM;
                }
                check(water && park && forest && farm, "water, park, forest and farmland");
                check(m.places.size() == 2, "place names");
                // the file reads back the same, and its id is its bytes' hash
                byte[] a = m.toBytes(), b = RealMap.read(a, false).toBytes();
                check(java.util.Arrays.equals(a, b), "the file doesn't read back the same");
                check(a.length < 8000, "the sample's map file is " + a.length + " bytes");
            }
        });
        Tests.add("real: the sample town lays out: roads join up, water and bridges, homes and services", new Tests.T() {
            public void run() throws Exception {
                RealMap m = sample();
                Region r = RealMapGen.build(m);
                check(r.checksum() == RealMapGen.build(m).checksum(), "the same file, a different region");
                check(r.credit != null && r.credit.contains("OpenStreetMap"), "the credit");
                RoadGraph g = r.roads;
                check(g.nodeCount > 30 && g.edgeCount > 30, "a road graph: " + g.nodeCount + " junctions");
                check(g.reachable(0) == g.nodeCount, "every junction can be reached from every other: " + g.reachable(0) + "/" + g.nodeCount);
                int bridges = 0;
                for (int e = 0; e < g.edgeCount; e++) if (g.ebridge[e]) bridges++;
                check(bridges >= 2, "the two road bridges: " + bridges);
                check(!r.entryNodes.isEmpty(), "roads in from outside");
                // the river is water, the dead can't walk it; the bridges they can
                int water = 0, bridgeTiles = 0;
                for (int y = 0; y < r.H; y++)
                    for (int x = 0; x < r.W; x++) {
                        int t = r.t(x, y);
                        if (Tile.water(t)) water++;
                        if (t == Tile.BRIDGE) bridgeTiles++;
                    }
                check(water > 400 && bridgeTiles > 10, "water " + water + ", bridge tiles " + bridgeTiles);
                check(!Tile.walkable(Tile.WATER) && Tile.walkable(Tile.BRIDGE), "water blocks, bridges don't");
                // homes and people
                check(r.bCount > 200, "buildings " + r.bCount);
                check(r.city().name.equals("Sampleton") && r.city().residents > 1000, "the town's people: " + r.city().residents);
                // the real services, in their real buildings, each reachable by road
                int[] have = new int[Region.FKINDS];
                for (Region.Facility f : r.facilities) {
                    have[f.kind]++;
                    check(f.node >= 0, f.name + " has no road");
                    check(f.kind == Region.F_PARK || f.building >= 0, f.name + " has no building");
                }
                Region.Facility hosp = null, pol = null, st = null;
                for (Region.Facility f : r.facilities) {
                    if (f.kind == Region.F_HOSPITAL) hosp = f;
                    if (f.kind == Region.F_POLICE) pol = f;
                    if (f.kind == Region.F_STATION) st = f;
                }
                check(hosp != null && hosp.name.equals("Sampleton General") && r.bkind[hosp.building] == Region.B_HOSPITAL, "the real hospital");
                check(pol != null && pol.name.equals("Sampleton Police"), "the real police station");
                check(st != null && st.name.equals("Sampleton") && st.railNode >= 0, "the station, on the railway");
                check(have[Region.F_FIRE] == 1 && have[Region.F_POWER] == 1 && have[Region.F_HALL] == 1, "fire, power, hall");
                // what the town doesn't map still has somewhere to work from
                check(have[Region.F_WATER] == 1 && have[Region.F_PHONE] == 1 && have[Region.F_FOODW] == 1 && have[Region.F_PARK] == 1, "stand-ins");
                check(r.gridCount == 1 && r.city().grid == 0, "the power grid");
            }
        });
        Tests.add("real: a game on the sample town plays, saves, loads and replays exactly", new Tests.T() {
            public void run() throws Exception {
                RealMap m = sample();
                World w = game(m, "lab_leak");
                check(w.r.credit != null && w.r.W == m.side && w.director.header.preset == RealMap.PRESET && w.director.header.seed == m.id, "a game on the real map");
                check(w.sec.totalPop() > 1000, "people at home: " + w.sec.totalPop());
                Tests.camOver(w, Setup.originX, Setup.originY);
                for (int k = 0; k < 60 * 20; k++) w.step();
                Actions.paint(w, Setup.originX + 100, Setup.originY, 120, 80, -1);
                Squads.Squad s = Actions.squad(w, "swat", 6, Setup.originX - 100, Setup.originY);
                for (int k = 0; k < 60 * 20; k++) w.step();
                if (s != null) Actions.order(w, s, Setup.originX + 60, Setup.originY);
                for (int k = 0; k < 60 * 20; k++) w.step(); // three minutes in all
                check(Audit.check(w).isEmpty(), Audit.check(w));
                // nobody stands in the river
                int wet = 0;
                for (int i = 0; i < w.e.top; i++) if (w.e.state[i] == Ents.FREE && Tile.water(w.r.tileAtPx(w.e.x[i], w.e.y[i]))) wet++;
                check(wet == 0, wet + " people or zombies stand in water");
                // saved and loaded: the same, and on
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(w, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(l.r.credit != null, "the loaded game's map isn't the real place");
                check(Audit.hash(l) == Audit.hash(w), "different straight after loading");
                for (int k = 0; k < 30 * 20; k++) {
                    w.step();
                    l.step();
                    if (k % 100 == 0) check(Audit.hash(l) == Audit.hash(w), "diverged " + k + " steps after loading");
                }
                check(bo.size() < 2 << 20, "save is " + bo.size() / 1024 + " KB");
                l.shutdown();
                // replayed from the start (the map found again by its id): exactly the same
                Replay rp = Replay.of(Tests.content(), w, 2);
                rp.runTo(w.tick);
                check(Audit.hash(rp.w) == Audit.hash(w), "the replay came out different");
                ByteArrayOutputStream ro = new ByteArrayOutputStream();
                Replay.save(w, ro);
                Replay r2 = Replay.load(Tests.content(), new ByteArrayInputStream(ro.toByteArray()), 1);
                r2.runTo(w.tick);
                check(Audit.hash(r2.w) == Audit.hash(w), "the replay from a file came out different");
                rp.w.shutdown();
                r2.w.shutdown();
                w.shutdown();
            }
        });
        Tests.add("real: a save on a map this phone doesn't have says so", new Tests.T() {
            public void run() throws Exception {
                boolean threw = false;
                try {
                    Setup.region(256, RealMap.PRESET, 12345L, 1);
                } catch (IllegalStateException e) {
                    threw = e.getMessage().contains("isn't on this device");
                }
                check(threw, "no clear error for a missing map");
            }
        });
        Tests.add("real: the New game list offers the real places, with the credit, and Settings imports a map file", new Tests.T() {
            public void run() throws Exception {
                File dir = new File("build/test/real-ui");
                DesktopPlatform pf = new DesktopPlatform(dir);
                for (String f : pf.list()) pf.delete(f);
                Game g = new Game(pf);
                g.onButton("new");
                Tests.frames(g, 1);
                check(Tests.tapId(g, "preset") && g.pickOpts != null, "no Map type list");
                int real = -1;
                for (int k = 0; k < g.pickOpts.length; k++) if (g.pickOpts[k].startsWith("Real place: Whitby")) real = k;
                check(real >= Data.presetCount(), "Whitby isn't on the list: " + java.util.Arrays.toString(g.pickOpts));
                Tests.frames(g, 1);
                g.onButton("pk:" + real); // (the list pages: the real places may be below the first page)
                check(g.ngReal() && g.ngTypeName().equals("Whitby") && g.ngMapSize() == RealMap.find(g.ngSeed).side, "the real place isn't picked");
                Tests.frames(g, 2); // (the step draws its credit)
                // its challenge code brings it back
                String code = g.challengeCode();
                g.ngPreset = 0;
                check(g.applyCode(code) && g.ngReal() && g.ngTypeName().equals("Whitby"), "the code " + code + " didn't bring the real place back");
                // Settings: a map file imported is kept by its id, and is on the list
                RealMap m = sample();
                byte[] data = m.toBytes();
                g.dir.importMap("sample.zcm", data);
                check(g.dir.modOk && pf.exists(RealMap.fileFor(m.id)), "not imported: " + g.dir.modMsg);
                RealMap.Entry e = RealMap.find(m.id);
                check(e != null && e.file != null && !e.bundled, "the imported map isn't listed as a file");
                g.dir.importMap("junk.zcm", "not a map".getBytes("UTF-8"));
                check(!g.dir.modOk && g.dir.modMsg.contains("wasn't imported"), "junk was taken: " + g.dir.modMsg);
                g.onButton("settings");
                Tests.frames(g, 1);
            }
        });
        Tests.add("real: the bundled towns read, lay out the same every time, and play", new Tests.T() {
            public void run() throws Exception {
                DesktopPlatform pf = new DesktopPlatform(new File("build/test/realmaps"));
                RealMap.scan(pf);
                int bundled = 0;
                long total = 0;
                for (RealMap.Entry e : RealMap.list()) {
                    if (!e.bundled) continue;
                    bundled++;
                    total += new File("assets", e.file).length();
                    RealMap m = RealMap.load(e.id);
                    check(m.attribution.contains("OpenStreetMap"), e.name + " has no credit");
                    Region r = RealMapGen.build(m);
                    check(r.checksum() == RealMapGen.build(m).checksum(), e.name + " lays out differently twice");
                    check(r.roads.reachable(0) == r.roads.nodeCount && r.roads.nodeCount > 500, e.name + ": roads " + r.roads.nodeCount);
                    check(r.city().residents > 2000 && r.bCount > 2000, e.name + ": " + r.bCount + " buildings, " + r.city().residents + " people");
                    int police = 0, hosp = 0;
                    for (Region.Facility f : r.facilities) {
                        if (f.kind == Region.F_POLICE) police++;
                        if (f.kind == Region.F_HOSPITAL) hosp++;
                    }
                    check(police >= 1 && hosp >= 1, e.name + ": police " + police + ", hospitals " + hosp);
                }
                check(bundled >= 2, "bundled towns: " + bundled);
                check(total < 3 << 20, "the bundled maps are " + total / 1024 + " KB");
                // one plays a minute without trouble
                RealMap.Entry first = RealMap.list().get(0);
                World w = Setup.newGame(Tests.content(), first.side, RealMap.PRESET, first.id, null, 2, Roles.GOD, 60000);
                Tests.camOver(w, Setup.originX, Setup.originY);
                for (int k = 0; k < 60 * 20; k++) w.step();
                check(Audit.check(w).isEmpty(), Audit.check(w));
                w.shutdown();
            }
        });
    }
}
