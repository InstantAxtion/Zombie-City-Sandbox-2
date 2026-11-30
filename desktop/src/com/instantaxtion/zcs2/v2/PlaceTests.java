package com.instantaxtion.zcs2.v2;

import java.io.ByteArrayInputStream;
import java.util.Locale;

import static com.instantaxtion.zcs2.v2.Tests.check;

/** Any place in the world: the United Kingdom block, the Overpass request, and converting OSM data on the phone. */
final class PlaceTests {
    private PlaceTests() {
    }

    /**
     * A small made-up town in OSM XML (as Overpass answers), round (lat, lon): a grid of streets, houses along them,
     * a river across it with a bridge, and a place name.
     */
    static String fixture(double lat, double lon) {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<osm version=\"0.6\" generator=\"test\">\n");
        double dLat = 1 / 110574.0, dLon = 1 / (111320.0 * Math.cos(Math.toRadians(lat)));
        long id = 1;
        // streets: 7 x 7 junctions, 120 m apart
        long[][] junction = new long[7][7];
        for (int y = 0; y < 7; y++)
            for (int x = 0; x < 7; x++) {
                junction[y][x] = id;
                node(s, id++, lat + (y - 3) * 120 * dLat, lon + (x - 3) * 120 * dLon);
            }
        StringBuilder ways = new StringBuilder();
        long wid = 100000;
        for (int y = 0; y < 7; y++) {
            ways.append("<way id=\"").append(wid++).append("\">");
            for (int x = 0; x < 7; x++) ways.append("<nd ref=\"").append(junction[y][x]).append("\"/>");
            ways.append("<tag k=\"highway\" v=\"residential\"/></way>\n");
        }
        for (int x = 0; x < 7; x++) {
            ways.append("<way id=\"").append(wid++).append("\">");
            for (int y = 0; y < 7; y++) ways.append("<nd ref=\"").append(junction[y][x]).append("\"/>");
            ways.append("<tag k=\"highway\" v=\"").append(x == 3 ? "primary\"/><tag k=\"bridge\" v=\"yes" : "residential").append("\"/></way>\n");
        }
        // a river running east to west between the middle rows
        long r0 = id;
        for (int k = 0; k <= 10; k++) node(s, id++, lat + 60 * dLat, lon + (k - 5) * 90 * dLon);
        ways.append("<way id=\"").append(wid++).append("\">");
        for (int k = 0; k <= 10; k++) ways.append("<nd ref=\"").append(r0 + k).append("\"/>");
        ways.append("<tag k=\"waterway\" v=\"river\"/></way>\n");
        // houses: 12 m squares set back from the streets
        int houses = 0;
        for (int y = 0; y < 6; y++)
            for (int x = 0; x < 6; x++)
                for (int k = 0; k < 2; k++) {
                    double cy = lat + ((y - 3) * 120 + 30 + k * 50) * dLat, cx = lon + ((x - 3) * 120 + 40) * dLon;
                    long a = id;
                    node(s, id++, cy, cx);
                    node(s, id++, cy, cx + 12 * dLon);
                    node(s, id++, cy + 12 * dLat, cx + 12 * dLon);
                    node(s, id++, cy + 12 * dLat, cx);
                    ways.append("<way id=\"").append(wid++).append("\"><nd ref=\"").append(a).append("\"/><nd ref=\"").append(a + 1)
                            .append("\"/><nd ref=\"").append(a + 2).append("\"/><nd ref=\"").append(a + 3).append("\"/><nd ref=\"").append(a)
                            .append("\"/><tag k=\"building\" v=\"").append(houses % 9 == 0 ? "school" : "house").append("\"/></way>\n");
                    houses++;
                }
        s.append("<node id=\"").append(id).append("\" lat=\"").append(fmt(lat)).append("\" lon=\"").append(fmt(lon))
                .append("\"><tag k=\"place\" v=\"town\"/><tag k=\"name\" v=\"Testville\"/></node>\n");
        s.append(ways).append("</osm>\n");
        return s.toString();
    }

    private static void node(StringBuilder s, long id, double lat, double lon) {
        s.append("<node id=\"").append(id).append("\" lat=\"").append(fmt(lat)).append("\" lon=\"").append(fmt(lon)).append("\"/>\n");
    }

    private static String fmt(double v) {
        return String.format(Locale.US, "%.7f", v);
    }

    static void register() {
        Tests.test("place.uk-block", new Tests.Test() {
            public void run() {
                double[][] uk = {{51.507, -0.128}, {55.953, -3.188}, {51.481, -3.179}, {54.597, -5.930}, {53.408, -2.991},
                        {50.118, -5.537}, {51.129, 1.308}, {57.149, -2.094}, {60.155, -1.145}, {58.981, -2.960},
                        {58.209, -6.386}, {54.150, -4.481}, {49.186, -2.110}, {49.456, -2.536}, {55.007, -7.322},
                        {54.346, -6.654}, {52.629, 1.293}, {49.914, -6.316}, {56.120, -6.150}, {36.140, -5.353}, {-51.70, -57.85}};
                String[] ukNames = {"London", "Edinburgh", "Cardiff", "Belfast", "Liverpool", "Penzance", "Dover", "Aberdeen",
                        "Lerwick", "Kirkwall", "Stornoway", "Douglas (Isle of Man)", "St Helier", "St Peter Port", "Derry",
                        "Armagh", "Norwich", "Scilly", "Mull", "Gibraltar", "Stanley"};
                for (int k = 0; k < uk.length; k++) check(Places.blocked(uk[k][0], uk[k][1]), ukNames[k] + " is blocked");
                double[][] ok = {{53.350, -6.260}, {51.706, -8.522}, {54.003, -6.405}, {54.950, -7.735}, {50.951, 1.858},
                        {50.726, 1.614}, {49.640, -1.616}, {52.370, 4.895}, {41.354, -71.966}, {47.546, 9.684}, {48.857, 2.352},
                        {40.713, -74.006}, {35.676, 139.650}, {-33.869, 151.209}, {60.392, 5.322}, {64.147, -21.942}, {53.271, -9.049}};
                String[] okNames = {"Dublin", "Kinsale", "Dundalk", "Letterkenny", "Calais", "Boulogne", "Cherbourg", "Amsterdam",
                        "Mystic", "Lindau", "Paris", "New York", "Tokyo", "Sydney", "Bergen", "Reykjavik", "Galway"};
                for (int k = 0; k < ok.length; k++) check(!Places.blocked(ok[k][0], ok[k][1]), okNames[k] + " is open");
                check(Places.boxBlocked(55.0, -7.33, 4000), "a box reaching over the border is blocked");
                check(!Places.boxBlocked(53.35, -6.26, Places.BOX_M), "a box in Dublin isn't");
            }
        });
        Tests.test("place.request", new Tests.Test() {
            public void run() {
                double[] b = Places.bbox(41.354, -71.966, Places.BOX_M);
                check(Math.abs((b[2] - b[0]) * 110574 - Places.BOX_M) < 1, "a box about 2 km tall");
                check(Math.abs((b[3] - b[1]) * 111320 * Math.cos(Math.toRadians(41.354)) - Places.BOX_M) < 2, "and wide");
                check(Places.BOX_M >= 1000 && Places.BOX_M <= 2000, "a modest box (1 to 2 km)");
                String q = Places.query(b);
                check(q.startsWith("[out:xml][timeout:" + Places.TIMEOUT_S + "]"), "XML, with a timeout");
                check(q.contains(String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", b[0], b[1], b[2], b[3])), "the box (south, west, north, east)");
                check(q.contains("way[\"highway\"]") && q.contains("way[\"building\"]") && q.contains("way[\"waterway\"]"), "roads, buildings, water");
                check(q.contains(">;") && q.contains("out skel qt"), "the nodes they need");
                check(Places.USER_AGENT.equals("ZombieCitySandbox2"), "the User-Agent says only the game");
                check(Places.ENDPOINT.startsWith("https://overpass-api.de/"), "over HTTPS to Overpass");
                check(Places.ATTRIBUTION.contains("OpenStreetMap") && Places.ATTRIBUTION.contains("ODbL"), "the ODbL credit");
            }
        });
        Tests.test("place.convert", new Tests.Test() {
            public void run() throws Exception {
                double lat = 40.71, lon = -74.0;
                byte[] xml = fixture(lat, lon).getBytes("UTF-8");
                double[] b = Places.bbox(lat, lon, Places.BOX_M);
                // the phone's path: convert the answer, keep it, find it again, play it
                ZcmMap m = Places.convert(new ByteArrayInputStream(xml), b);
                check(m.buildings.size() == 72, "every house: " + m.buildings.size());
                check(m.name.equals("Testville"), "named from its place: " + m.name);
                int roads = 0, bridges = 0, rivers = 0;
                for (ZcmMap.Line l : m.lines) {
                    if (l.kind <= ZcmMap.L_SERVICE) roads++;
                    if ((l.flags & ZcmMap.F_BRIDGE) != 0) bridges++;
                    if (l.kind == ZcmMap.L_RIVER) rivers++;
                }
                check(roads == 14 && bridges == 1 && rivers == 1, "streets, a bridge, a river: " + roads + ", " + bridges + ", " + rivers);
                check(m.side * ZcmMap.M_PER_TILE >= Places.BOX_M, "the whole box");
                // the same as the desktop tool makes from the same data
                OsmImport imp = new OsmImport();
                imp.read(new ByteArrayInputStream(xml), "same.osm");
                imp.bounds(String.format(Locale.US, "%.7f,%.7f,%.7f,%.7f", b[1], b[0], b[3], b[2]));
                ZcmMap d = imp.convert(null, Places.BOX_M / 1000f + 0.2f);
                check(java.util.Arrays.equals(d.toBytes(), m.toBytes()), "one converter for the phone and the desktop");
                DesktopPlatform pf = new DesktopPlatform(null);
                Maps.scan(pf);
                int before = Maps.list().size();
                Maps.Entry e = Places.keep(pf, m, lat, lon);
                check(Maps.list().size() == before + 1 && e.local, "kept on the phone and listed");
                Places.keep(pf, m, lat, lon);
                check(Maps.list().size() == before + 1, "kept once");
                Maps.scan(pf);
                check(Maps.find(m.id) != null, "found again after a restart, offline");
                Scenario sc = new Scenario();
                sc.mapId = m.id;
                sc.areaM = 1000;
                sc.people = 800;
                Town t = sc.buildTown();
                check(t.bN >= 60 && t.bridges >= 1, "a town to play: " + t.bN + " buildings, " + t.bridges + " bridges");
                Sim s = new Sim(t, sc, new Plan(), Layout.spread(t, sc.people));
                Tests.run(s, 300);
                check(s.zombies + s.kills > 0, "the outbreak runs there");
                // a place with nothing in it is refused, kindly
                boolean refused = false;
                try {
                    Places.convert(new ByteArrayInputStream("<osm version=\"0.6\"></osm>".getBytes("UTF-8")), b);
                } catch (java.io.IOException ex) {
                    refused = ex.getMessage().contains("town");
                }
                check(refused, "an empty place is refused with a reason");
                Maps.scan(Tests.pf);
            }
        });
    }
}
