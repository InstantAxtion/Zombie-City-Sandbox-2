package com.instantaxtion.zcs2.v2;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static com.instantaxtion.zcs2.v2.Tests.check;

/**
 * 3.1 robustness: the United Kingdom's outline, pinches over a drawing tool, cancelling and failing downloads (served
 * from a local fake Overpass: the tests never touch the network), what's kept of a download, saves that survive a
 * power cut, and the screens on a tablet.
 */
final class RobustTests {
    private RobustTests() {
    }

    static void register() {
        Tests.test("robust.uk-places", new Tests.Test() {
            public void run() {
                // close to the Irish border, and the far-flung bits: in the United Kingdom
                Object[][] uk = {{"Rosslea", 54.241, -7.164}, {"Newtownbutler", 54.186, -7.360}, {"Strabane", 54.827, -7.463},
                        {"Belcoo", 54.296, -7.874}, {"Warrenpoint", 54.100, -6.250}, {"Ecrehous", 49.29, -1.93},
                        {"Minquiers", 48.97, -2.13}, {"Alderney", 49.714, -2.200}, {"Sark", 49.430, -2.360},
                        {"Douglas", 54.150, -4.481}, {"Gibraltar", 36.140, -5.353}, {"Stanley", -51.70, -57.85},
                        {"Hamilton, Bermuda", 32.294, -64.783}, {"George Town, Caymans", 19.29, -81.38},
                        {"Akrotiri", 34.585, 32.98}, {"Dhekelia", 35.0078, 33.771}, {"Rockall-ish Hebrides", 57.80, -8.57},
                        {"Lerwick", 60.155, -1.145}, {"Lands End", 50.066, -5.714}, {"Dover", 51.129, 1.308}};
                for (Object[] p : uk) check(Places.blocked((Double) p[1], (Double) p[2]), p[0] + " is blocked");
                // just across a border, and the neighbours: open
                Object[][] ok = {{"Lifford", 54.8335, -7.4855}, {"Blacklion", 54.2915, -7.8770}, {"Pettigo", 54.548, -7.831},
                        {"Carlingford", 54.041, -6.188}, {"Omeath", 54.088, -6.260}, {"La Linea", 36.161, -5.347},
                        {"Dundalk", 54.003, -6.405}, {"Letterkenny", 54.950, -7.735}, {"Moville", 55.189, -7.040},
                        {"Bridgend, Donegal", 55.045, -7.385}, {"Muff", 55.068, -7.268}, {"Clones", 54.180, -7.231},
                        {"Belturbet", 54.101, -7.448}, {"Ballyshannon", 54.503, -8.189}, {"Carteret", 49.376, -1.790},
                        {"Granville", 48.838, -1.597}, {"Cap de la Hague", 49.72, -1.94}, {"Calais", 50.951, 1.858},
                        {"Larnaca", 34.917, 33.630}, {"Limassol", 34.675, 33.044},
                        {"Algeciras", 36.13, -5.45}, {"Ceuta", 35.889, -5.32}};
                for (Object[] p : ok) check(!Places.blocked((Double) p[1], (Double) p[2]), p[0] + " is open");
                // a 2 km box: Lifford's reaches Strabane over the river; Carlingford's stays in Ireland
                check(Places.boxBlocked(54.8335, -7.4855, Places.BOX_M), "a box at Lifford reaches Strabane");
                check(!Places.boxBlocked(54.041, -6.188, Places.BOX_M), "a box at Carlingford doesn't reach across the lough");
                check(Places.boxBlocked(36.161, -5.347, Places.BOX_M), "a box at La Linea reaches Gibraltar");
                check(!Places.boxBlocked(36.13, -5.45, Places.BOX_M), "a box at Algeciras doesn't");
                check(!Places.boxBlocked(53.35, -6.26, Places.BOX_M), "nor Dublin's");
                check(Places.outlineParts() > 20, "every territory has its outline: " + Places.outlineParts());
            }
        });
        Tests.test("robust.uk-grid", new Tests.Test() {
            public void run() throws IOException {
                // points near the borders and coasts, answered from OpenStreetMap's exact boundaries by tools/uk-outline.py
                BufferedReader in = new BufferedReader(new FileReader(new File("desktop/testdata/uk-border-grid.txt")));
                int n = 0, wrong = 0;
                StringBuilder bad = new StringBuilder();
                for (String line; (line = in.readLine()) != null; ) {
                    if (line.startsWith("#") || line.trim().length() == 0) continue;
                    String[] f = line.trim().split(" ");
                    double lat = Double.parseDouble(f[1]), lon = Double.parseDouble(f[2]);
                    boolean want = f[3].equals("1");
                    n++;
                    if (Places.blocked(lat, lon) != want) {
                        wrong++;
                        if (bad.length() < 300) bad.append(' ').append(line);
                    }
                }
                in.close();
                check(n >= 1500, "the grid: " + n);
                check(wrong == 0, wrong + " of " + n + " border points wrong:" + bad);
            }
        });
        Tests.test("robust.uk-box-overlap", new Tests.Test() {
            public void run() {
                // the geometry: an edge through a box with no corner of either inside the other
                check(Places.segmentHitsBox(-1, 0.5, 2, 0.5, 0, 0, 1, 1), "a line straight through");
                check(!Places.segmentHitsBox(-1, 2, 2, 2, 0, 0, 1, 1), "a line past it");
                check(Places.segmentHitsBox(-1, -1, 2, 2, 0, 0, 1, 1), "a diagonal through");
                check(!Places.segmentHitsBox(1.5, -1, 3, 0.4, 0, 0, 1, 1), "a diagonal beside it");
                // boxes whose middle and corners are all outside the United Kingdom, but which a corner of the outline
                // pokes into (what testing a box's middle and corners alone missed)
                int found = 0, tried = 0;
                double h = 0.003; // a box about 600 m across
                for (int[][] part : Places.outline())
                    for (int[] r : part)
                        for (int i = 0; i < r.length / 2 && tried < 300; i += 7) {
                            double vx = r[i * 2] / 1e5, vy = r[i * 2 + 1] / 1e5;
                            if (Math.abs(vy) > 70) continue;
                            for (int q = 0; q < 4; q++) {
                                double cx = vx + (q % 2 == 0 ? -1 : 1) * h * 0.8, cy = vy + (q < 2 ? -1 : 1) * h * 0.8;
                                if (Places.blocked(cy, cx) || Places.blocked(cy - h, cx - h) || Places.blocked(cy - h, cx + h)
                                        || Places.blocked(cy + h, cx - h) || Places.blocked(cy + h, cx + h)) continue;
                                tried++;
                                if (Places.boxHits(cy - h, cx - h, cy + h, cx + h)) found++;
                            }
                        }
                check(tried >= 20 && found == tried, "boxes the outline pokes into are blocked: " + found + " of " + tried);
                // a big box out at sea round all of Gibraltar: none of its corners inside, the whole territory in it
                check(!Places.blocked(36.05, -5.6) && Places.boxHits(35.95, -5.6, 36.30, -5.0), "a box swallowing Gibraltar");
            }
        });
        Tests.test("robust.picks", new Tests.Test() {
            public void run() {
                check(Places.refusal(40.713, -74.006) == null, "New York can be fetched");
                check(Places.refusal(51.507, -0.128) != null, "London can't");
                check(Places.refusal(10, 179.995) != null && Places.refusal(10, -179.995) != null, "not across the date line");
                check(Places.refusal(85, 10) != null && Places.refusal(-89.9, 0) != null, "nor at the poles");
                check(Places.refusal(Double.NaN, 0) != null, "nor nowhere");
                check(Places.refusal(64.147, -21.942) == null, "Reykjavik can");
            }
        });
        Tests.test("robust.pinch-lasso", new Tests.Test() {
            public void run() {
                for (int order = 0; order < 2; order++) {
                    Driver r = UiTests.driver();
                    UiTests.go(r, "planning");
                    Game g = r.game;
                    Play p = g.play;
                    float c = p.town.sizeM() / 2;
                    r.look(c, c, 260);
                    r.tool(Play.T_HAVEN);
                    MapView v = p.view;
                    int havens = p.plan.havens.size();
                    float x0 = v.sx(c - 60), y0 = v.sy(c - 60);
                    g.touch(Game.DOWN, 7, x0, y0);
                    for (int k = 1; k <= 8; k++) g.touch(Game.MOVE, 7, x0 + k * 12, y0);
                    check(p.drawing && p.lassoN > 1, "a lasso being drawn");
                    // a second finger: a pinch
                    float zoom = v.zoom;
                    g.touch(Game.DOWN, 8, x0 + 200, y0 + 200);
                    check(!p.drawing && p.lassoN == 0, "the lasso is given up when a second finger lands");
                    for (int k = 1; k <= 6; k++) {
                        g.touch(Game.MOVE, 7, x0 + 96 - k * 10, y0 - k * 10);
                        g.touch(Game.MOVE, 8, x0 + 200 + k * 10, y0 + 200 + k * 10);
                    }
                    check(v.zoom > zoom, "the pinch zooms");
                    // lift in either order; the finger left only pans
                    int first = order == 0 ? 8 : 7, second = order == 0 ? 7 : 8;
                    g.touch(Game.UP, first, x0, y0);
                    float cx = v.cx;
                    g.touch(Game.MOVE, second, x0 + 40, y0 + 40);
                    g.touch(Game.MOVE, second, x0 + 80, y0 + 80);
                    check(!p.drawing && p.lassoN == 0, "one finger left of a pinch doesn't draw");
                    check(v.cx != cx, "it pans");
                    g.touch(Game.UP, second, x0 + 80, y0 + 80);
                    r.frame(1 / 60f);
                    check(!p.drawing && p.lassoN == 0 && p.plan.havens.size() == havens, "nothing drawn or left on screen (order " + order + ")");
                    // a tap after: a tap (not the end of a stale drag)
                    int toolBefore = p.tool;
                    r.tapAt(v.sx(c), v.sy(c));
                    check(!p.drawing && p.lassoN <= 1 && p.plan.havens.size() == havens && p.tool == toolBefore, "a tap after the pinch");
                    // and a whole haven drawn after it works as ever
                    r.haven(c, c, 60);
                    check(p.plan.havens.size() == havens + 1, "a haven drawn after the pinch: " + p.plan.havens.size());
                    check(g.unhandled == 0, "no dead taps");
                }
            }
        });
        Tests.test("robust.pinch-caltrops", new Tests.Test() {
            public void run() {
                Driver r = UiTests.driver();
                UiTests.go(r, "planning");
                Game g = r.game;
                Play p = g.play;
                Town t = p.town;
                // a street to drag along
                int cell = -1;
                for (int k = t.W * t.H / 2; k < t.W * t.H && cell < 0; k++) if (t.cell[k] == Town.ROAD) cell = k;
                float wx = (cell % t.W + 0.5f) * Town.CELL, wy = (cell / t.W + 0.5f) * Town.CELL;
                r.look(wx, wy, 120);
                r.tool(Play.T_HAZ);
                int hazards = p.plan.hKind.n;
                MapView v = p.view;
                g.touch(Game.DOWN, 1, v.sx(wx), v.sy(wy));
                for (int k = 1; k <= 6; k++) g.touch(Game.MOVE, 1, v.sx(wx + k * 3), v.sy(wy));
                g.touch(Game.DOWN, 2, v.sx(wx) + 150, v.sy(wy) + 150);
                g.touch(Game.UP, 1, 0, 0);
                g.touch(Game.UP, 2, 0, 0);
                r.frame(1 / 60f);
                check(p.plan.hKind.n == hazards && !p.drawing, "caltrops laid by a drag given up for a pinch are taken back");
            }
        });
        Tests.test("robust.cancel", new Tests.Test() {
            public void run() throws Exception {
                // a server that takes the request and never answers (Overpass thinking hard)
                final ServerSocket ss = new ServerSocket(0);
                final AtomicInteger accepted = new AtomicInteger();
                Thread srv = new Thread(new Runnable() {
                    public void run() {
                        try {
                            while (true) {
                                Socket s = ss.accept();
                                accepted.incrementAndGet();
                                s.getInputStream().read(new byte[4096]); // ...and hold it open
                            }
                        } catch (IOException ignored) {
                            // closed
                        }
                    }
                });
                srv.setDaemon(true);
                srv.start();
                String[] keep = Places.ENDPOINTS.clone();
                try {
                    for (int k = 0; k < Places.ENDPOINTS.length; k++) Places.ENDPOINTS[k] = "http://127.0.0.1:" + ss.getLocalPort() + "/api/interpreter";
                    // the core: cancel while waiting for the first byte
                    final Places.Fetch f = new Places.Fetch();
                    final Throwable[] got = new Throwable[1];
                    final DesktopPlatform pf = new DesktopPlatform(null);
                    Thread job = new Thread(new Runnable() {
                        public void run() {
                            try {
                                Places.download(pf, 40.71, -74.0, quiet(), f);
                            } catch (Throwable e) {
                                got[0] = e;
                            }
                        }
                    });
                    job.start();
                    long until = System.currentTimeMillis() + 5000;
                    while (accepted.get() == 0 && System.currentTimeMillis() < until) Thread.sleep(5);
                    check(accepted.get() == 1, "the request was made");
                    Thread.sleep(100);
                    long t0 = System.nanoTime();
                    f.cancel();
                    job.join(3000);
                    check(!job.isAlive(), "the download stops at once when cancelled");
                    check(got[0] instanceof Places.Cancelled, "as cancelled: " + got[0]);
                    check((System.nanoTime() - t0) / 1e6 < 3000, "within moments");
                    check(accepted.get() == 1, "and the other server isn't tried");
                    check(!pf.exists(Places.INDEX), "nothing kept");
                    // through the screens: Cancel leaves the loading screen on the spot
                    Driver r = UiTests.driver();
                    UiTests.go(r, "pick-card");
                    World w = r.game.pickWorld;
                    r.tapAt(w.sx(-74f), w.sy(40.7f));
                    float[] dl = r.game.ui.rect(r.game.ui.indexOf(Game.A_DOWNLOAD, 0));
                    r.game.touch(Game.DOWN, 0, dl[0] + dl[2] / 2, dl[1] + dl[3] / 2);
                    r.game.touch(Game.UP, 0, dl[0] + dl[2] / 2, dl[1] + dl[3] / 2);
                    for (int k = 0; k < 4; k++) r.frame(1 / 60f);
                    check(r.game.screen == Game.S_LOADING, "fetching");
                    check(!r.game.keepScreenOn(), "a download doesn't hold the screen on");
                    float[] cl = r.game.ui.rect(r.game.ui.indexOf(Game.A_CANCEL_LOAD, 0));
                    r.game.touch(Game.DOWN, 0, cl[0] + cl[2] / 2, cl[1] + cl[3] / 2);
                    r.game.touch(Game.UP, 0, cl[0] + cl[2] / 2, cl[1] + cl[3] / 2);
                    check(r.game.screen == Game.S_PICK, "Cancel goes straight back to the map: " + r.game.screenName());
                    for (int k = 0; k < 20; k++) r.frame(1 / 60f);
                    check(r.game.screen == Game.S_PICK, "and stays there");
                    // and the converter itself stops when asked
                    OsmImport imp = new OsmImport();
                    imp.cancel();
                    boolean stopped = false;
                    try {
                        imp.read(new ByteArrayInputStream(PlaceTests.fixture(40.71, -74).getBytes("UTF-8")), "x.osm");
                        imp.convert(null, 2.2f);
                    } catch (OsmImport.Cancelled e) {
                        stopped = true;
                    }
                    check(stopped, "the conversion stops when cancelled");
                } finally {
                    System.arraycopy(keep, 0, Places.ENDPOINTS, 0, keep.length);
                    ss.close();
                    Maps.scan(Tests.pf);
                }
            }
        });
        Tests.test("robust.overpass-answers", new Tests.Test() {
            public void run() throws Exception {
                double lat = 40.71, lon = -74.0;
                double[] b = Places.bbox(lat, lon, Places.BOX_M);
                String good = PlaceTests.fixture(lat, lon);
                // HTTP 200 with a runtime error at the end: the service was busy, not a damaged place
                String timedOut = good.replace("</osm>", "<remark> runtime error: Query timed out in \"query\" at line 6 after 61 seconds. </remark>\n</osm>");
                check(refusal(timedOut, b).equals(Places.BUSY), "a timed-out answer: " + refusal(timedOut, b));
                String noMemory = good.replace("</osm>", "<remark> runtime error: Query run out of memory using about 2048 MB of RAM. </remark>\n</osm>");
                check(refusal(noMemory, b).equals(Places.TOO_BIG), "an out-of-memory answer: " + refusal(noMemory, b));
                // an answer cut short (nodes missing): refused, not saved with ways joined across the gaps
                StringBuilder cut = new StringBuilder();
                int k = 0;
                for (String line : good.split("\n")) {
                    if (line.startsWith("<node") && !line.contains("place") && k++ % 5 == 0) continue;
                    cut.append(line).append('\n');
                }
                check(refusal(cut.toString(), b).equals(Places.BROKEN), "an answer missing nodes: " + refusal(cut.toString(), b));
                // one way short of a node: left out, not drawn to the wrong place
                String oneShort = good.replaceFirst("<node id=\"1\" [^>]*/>\n", "");
                ZcmMap m = Places.convert(new ByteArrayInputStream(oneShort.getBytes("UTF-8")), b);
                int roads = 0;
                for (ZcmMap.Line l : m.lines) if (l.kind <= ZcmMap.L_SERVICE) roads++;
                check(roads == 12, "the two streets through the missing junction are left out: " + roads);
                // the server-side United Kingdom check (is_in): an answer that says it's in GB is refused
                String inUk = good.replace("<osm version=\"0.6\" generator=\"test\">", "<osm version=\"0.6\" generator=\"test\">\n"
                        + "<area id=\"3600062149\"><tag k=\"ISO3166-1\" v=\"GB\"/><tag k=\"name\" v=\"United Kingdom\"/></area>");
                check(refusal(inUk, b).startsWith(Places.UK), "is_in says GB: " + refusal(inUk, b));
                String inUs = good.replace("<osm version=\"0.6\" generator=\"test\">", "<osm version=\"0.6\" generator=\"test\">\n"
                        + "<area id=\"3600148838\"><tag k=\"ISO3166-1\" v=\"US\"/></area>");
                check(Places.convert(new ByteArrayInputStream(inUs.getBytes("UTF-8")), b).buildings.size() == 72, "is_in says US: fine");
                // nodes in any order, some twice (Overpass's quadtile order; files merged): the same map
                String[] lines = good.split("\n");
                StringBuilder shuffled = new StringBuilder();
                java.util.List<String> nodes = new java.util.ArrayList<String>(), rest = new java.util.ArrayList<String>();
                for (String l : lines) (l.startsWith("<node") ? nodes : rest).add(l);
                java.util.Collections.shuffle(nodes, new java.util.Random(5));
                shuffled.append(rest.get(0)).append('\n').append(rest.get(1)).append('\n');
                for (String l : nodes) shuffled.append(l).append('\n');
                for (int i = 0; i < 40; i++) if (!nodes.get(i).contains("place")) shuffled.append(nodes.get(i)).append('\n');
                for (int i = 2; i < rest.size(); i++) shuffled.append(rest.get(i)).append('\n');
                ZcmMap a = Places.convert(new ByteArrayInputStream(good.getBytes("UTF-8")), b);
                ZcmMap s = Places.convert(new ByteArrayInputStream(shuffled.toString().getBytes("UTF-8")), b);
                check(java.util.Arrays.equals(a.toBytes(), s.toBytes()), "node order doesn't matter");
                // the query: small relations only (no whole lakes), and the is_in check
                String q = Places.query(b);
                check(q.contains("count_members() < " + Places.MAX_MEMBERS) && q.contains("is_in(") && q.contains(".a out tags"), "the query: " + q);
                check(Places.MAX_BYTES <= 40L << 20, "a cap a 2 GB phone can read");
            }
        });
        Tests.test("robust.multipolygon-courtyard", new Tests.Test() {
            public void run() throws Exception {
                double lat = 40.71, lon = -74.0;
                double[] b = Places.bbox(lat, lon, Places.BOX_M);
                double dLat = 1 / 110574.0, dLon = 1 / (111320.0 * Math.cos(Math.toRadians(lat)));
                double cy = lat - 330 * dLat, cx = lon + 230 * dLon;
                StringBuilder s = new StringBuilder();
                long id = 900000;
                long[] outer = new long[4], inner = new long[4];
                double[][] o = {{0, 0}, {0, 40}, {40, 40}, {40, 0}}, in = {{10, 10}, {10, 30}, {30, 30}, {30, 10}};
                for (int k = 0; k < 4; k++) {
                    outer[k] = id;
                    s.append(String.format(Locale.US, "<node id=\"%d\" lat=\"%.7f\" lon=\"%.7f\"/>\n", id++, cy + o[k][0] * dLat, cx + o[k][1] * dLon));
                    inner[k] = id;
                    s.append(String.format(Locale.US, "<node id=\"%d\" lat=\"%.7f\" lon=\"%.7f\"/>\n", id++, cy + in[k][0] * dLat, cx + in[k][1] * dLon));
                }
                s.append("<way id=\"900100\">");
                for (int k = 0; k <= 4; k++) s.append("<nd ref=\"").append(outer[k % 4]).append("\"/>");
                s.append("</way>\n<way id=\"900101\">");
                for (int k = 0; k <= 4; k++) s.append("<nd ref=\"").append(inner[k % 4]).append("\"/>");
                s.append("</way>\n<relation id=\"900200\"><member type=\"way\" ref=\"900100\" role=\"outer\"/>"
                        + "<member type=\"way\" ref=\"900101\" role=\"inner\"/><tag k=\"type\" v=\"multipolygon\"/>"
                        + "<tag k=\"building\" v=\"apartments\"/></relation>\n");
                String xml = PlaceTests.fixture(lat, lon).replace("</osm>", s + "</osm>");
                ZcmMap m = Places.convert(new ByteArrayInputStream(xml.getBytes("UTF-8")), b);
                check(m.buildings.size() == 73, "the block is one building, its courtyard none: " + m.buildings.size());
                boolean courtyard = false;
                for (ZcmMap.Building bb : m.buildings) {
                    double area = Math.abs(OsmImport.area(bb.pts));
                    if (area > 300 && area < 500) courtyard = true;
                }
                check(!courtyard, "no building the courtyard's size");
            }
        });
        Tests.test("robust.unplayable", new Tests.Test() {
            public void run() throws Exception {
                double lat = 40.71, lon = -74.0;
                double[] b = Places.bbox(lat, lon, Places.BOX_M);
                String good = PlaceTests.fixture(lat, lon);
                check(Places.unplayable(Places.convert(new ByteArrayInputStream(good.getBytes("UTF-8")), b)) == null, "the test town plays");
                // one building (a mapping mistake) or a lake over the whole box
                for (String tag : new String[]{"<tag k=\"building\" v=\"yes\"/>", "<tag k=\"natural\" v=\"water\"/>"}) {
                    double d = 1300;
                    double dLat = 1 / 110574.0, dLon = 1 / (111320.0 * Math.cos(Math.toRadians(lat)));
                    StringBuilder s = new StringBuilder();
                    double[][] c = {{-d, -d}, {-d, d}, {d, d}, {d, -d}};
                    for (int k = 0; k < 4; k++)
                        s.append(String.format(Locale.US, "<node id=\"%d\" lat=\"%.7f\" lon=\"%.7f\"/>\n", 800000 + k, lat + c[k][0] * dLat, lon + c[k][1] * dLon));
                    s.append("<way id=\"800100\"><nd ref=\"800000\"/><nd ref=\"800001\"/><nd ref=\"800002\"/><nd ref=\"800003\"/><nd ref=\"800000\"/>")
                            .append(tag).append("</way>\n");
                    String xml = good.replace("</osm>", s + "</osm>");
                    String why = refusal(xml, b);
                    check(why.contains("water or one huge building") || why.contains("Hardly anyone"), tag + ": " + why);
                }
            }
        });
        Tests.test("robust.friendly-errors", new Tests.Test() {
            public void run() {
                check(Places.friendly(new java.net.SocketTimeoutException("Read timed out")).equals(Places.SLOW), "a timeout");
                check(Places.friendly(new java.util.zip.ZipException("Not in GZIP format")).equals(Places.BROKEN), "bad gzip");
                check(Places.friendly(new org.xml.sax.SAXParseException("XML document structures must start and end within the same entity.", null))
                        .equals(Places.BROKEN), "cut-off XML");
                check(Places.friendly(new java.net.UnknownHostException("overpass-api.de")).equals(Places.OFFLINE), "offline");
                check(Places.friendly(new OutOfMemoryError("Failed to allocate a 268435468 byte allocation")).equals(Places.TOO_BIG_PHONE), "out of memory");
                check(Places.friendly(new NullPointerException()).indexOf("null") < 0, "never raw text");
                check(Places.retryAfter("30") == 30 && Places.retryAfter(null) == 0 && Places.retryAfter("Wed, 21 Oct 2015 07:28:00 GMT") == 60
                        && Places.retryAfter("99999") == 600, "Retry-After");
            }
        });
        Tests.test("robust.fallback-server", new Tests.Test() {
            public void run() throws Exception {
                double lat = 40.71, lon = -74.0;
                byte[] good = PlaceTests.fixture(lat, lon).getBytes("UTF-8");
                // the main server: 429 with Retry-After; the mirror: the place, gzipped, with its length
                ByteArrayOutputStream gz = new ByteArrayOutputStream();
                GZIPOutputStream z = new GZIPOutputStream(gz);
                z.write(good);
                z.close();
                Fake busy = new Fake(429, "Retry-After: 30\r\n", new byte[0]);
                Fake mirror = new Fake(200, "Content-Encoding: gzip\r\n", gz.toByteArray());
                String[] keep = Places.ENDPOINTS.clone();
                final float[] lastShare = {-2};
                final StringBuilder notes = new StringBuilder();
                try {
                    Places.ENDPOINTS[0] = busy.url();
                    Places.ENDPOINTS[1] = mirror.url();
                    DesktopPlatform pf = new DesktopPlatform(null);
                    Maps.Entry e = Places.download(pf, lat, lon, new Places.Progress() {
                        public void progress(String what, float share) {
                            notes.append(what).append('|');
                            if (what.startsWith("Downloading")) lastShare[0] = share;
                        }

                        public boolean cancelled() {
                            return false;
                        }
                    });
                    check(e != null && e.local && e.file.startsWith(Places.DIR), "fetched from the mirror, kept in places/: " + (e == null ? null : e.file));
                    check(busy.agent.equals(Places.USER_AGENT) && mirror.agent.equals(Places.USER_AGENT), "the same User-Agent to both");
                    check(Places.notBefore[0] > System.currentTimeMillis() + 20000, "the main server's Retry-After is kept");
                    check(lastShare[0] >= 0 && lastShare[0] <= 1, "progress as a share of the bytes on the wire: " + lastShare[0]);
                    check(notes.indexOf("another") >= 0, "says it's asking another server");
                    // both busy now (the main one still asked to wait): a message with the wait, no request made
                    Places.ENDPOINTS[1] = busy.url();
                    int before = busy.requests;
                    String why = null;
                    try {
                        Places.download(pf, lat, lon, quiet());
                    } catch (IOException ex) {
                        why = ex.getMessage();
                    }
                    check(why != null && why.contains("busy"), "both busy: " + why);
                    check(busy.requests == before + 1, "the server that said wait isn't asked again: " + (busy.requests - before));
                    // a 200 with a runtime error from the only server: busy, nothing kept
                    java.util.Arrays.fill(Places.notBefore, 0);
                    Fake partial = new Fake(200, "", PlaceTests.fixture(lat, lon).replace("</osm>", "<remark> runtime error: Query timed out </remark></osm>").getBytes("UTF-8"));
                    Places.ENDPOINTS[0] = partial.url();
                    Places.ENDPOINTS[1] = partial.url();
                    DesktopPlatform pf2 = new DesktopPlatform(null);
                    why = null;
                    try {
                        Places.download(pf2, lat, lon, quiet());
                    } catch (IOException ex) {
                        why = ex.getMessage();
                    }
                    check(Places.BUSY.equals(why) && !pf2.exists(Places.INDEX), "a partial answer isn't kept: " + why);
                    // a gzip header that isn't: a friendly message
                    Fake junk = new Fake(200, "Content-Encoding: gzip\r\n", "<html>oops</html>".getBytes("UTF-8"));
                    Places.ENDPOINTS[0] = junk.url();
                    Places.ENDPOINTS[1] = junk.url();
                    why = null;
                    try {
                        Places.download(pf2, lat, lon, quiet());
                    } catch (IOException ex) {
                        why = ex.getMessage();
                    }
                    check(Places.BROKEN.equals(why), "not gzip after all: " + why);
                    busy.close();
                    mirror.close();
                    partial.close();
                    junk.close();
                } finally {
                    System.arraycopy(keep, 0, Places.ENDPOINTS, 0, keep.length);
                    java.util.Arrays.fill(Places.notBefore, 0);
                    Maps.scan(Tests.pf);
                }
            }
        });
        Tests.test("robust.saves", new Tests.Test() {
            public void run() throws Exception {
                DesktopPlatform pf = new DesktopPlatform(null);
                Scenario sc = Tests.scenario(null, 3, 1);
                byte[] one = SaveIO.toBytes(sc, new Plan(), null);
                sc.attempt = 5;
                byte[] two = SaveIO.toBytes(sc, new Plan(), null);
                SaveIO.write(pf, SaveIO.SLOT, one);
                check(!pf.exists(SaveIO.SLOT + SaveIO.BAK), "a first save has no backup");
                SaveIO.write(pf, SaveIO.SLOT, two);
                check(pf.exists(SaveIO.SLOT + SaveIO.BAK), "the save before is kept as .bak");
                check(!pf.exists(SaveIO.SLOT + ".tmp"), "nothing half-written left");
                check(SaveIO.header(SaveIO.readGood(pf, SaveIO.SLOT, SaveIO.GAME)).scenario.attempt == 5, "the newest read");
                // damaged (a power cut mid-write on a disk that lied): the backup is read
                OutputStream o = pf.openWrite(SaveIO.SLOT);
                o.write(java.util.Arrays.copyOf(two, two.length / 2));
                o.close();
                check(SaveIO.header(SaveIO.readGood(pf, SaveIO.SLOT, SaveIO.GAME)).scenario.attempt == 0, "the backup when the save is damaged");
                // a damaged save never replaces the good backup
                SaveIO.write(pf, SaveIO.SLOT, two);
                check(SaveIO.header(SaveIO.read(pf, SaveIO.SLOT + SaveIO.BAK)).scenario.attempt == 0, "the backup stays the good one");
                pf.delete(SaveIO.SLOT);
                check(SaveIO.exists(pf, SaveIO.SLOT) && SaveIO.readGood(pf, SaveIO.SLOT, SaveIO.GAME).length > 0, "the backup when the save is missing");
                SaveIO.erase(pf, SaveIO.SLOT);
                check(!SaveIO.exists(pf, SaveIO.SLOT), "a finished game leaves no backup to come back");
                // the Continue line reads the backup too
                SaveIO.write(pf, SaveIO.SLOT, one);
                SaveIO.write(pf, SaveIO.SLOT, two);
                o = pf.openWrite(SaveIO.SLOT);
                o.write(new byte[]{1, 2, 3});
                o.close();
                Driver r = new Driver(540, 1170, 1.5f, pf);
                r.settle();
                check(r.game.continueTitle() != null, "Continue finds the backup");

                // downloaded places: kept twice, a damaged one and a lost list fall back to the copies
                DesktopPlatform pp = new DesktopPlatform(null);
                ZcmMap m = Places.convert(new ByteArrayInputStream(PlaceTests.fixture(40.71, -74.0).getBytes("UTF-8")), Places.bbox(40.71, -74.0, Places.BOX_M));
                Maps.Entry e = Places.keep(pp, m, 40.71, -74.0);
                Places.keep(pp, m, 40.71, -74.0);
                check(e.file.startsWith(Places.DIR) && pp.exists(e.file + SaveIO.BAK), "a place kept twice has a backup");
                o = pp.openWrite(e.file);
                o.write(java.util.Arrays.copyOf(m.toBytes(), 500));
                o.close();
                Maps.scan(pp);
                check(Maps.find(m.id) != null, "listed though damaged");
                check(Maps.load(m.id).buildings.size() == 72, "and loads from its backup");
                pp.delete(Places.INDEX);
                SaveIO.write(pp, Places.INDEX + SaveIO.BAK, (e.file + "\n").getBytes("UTF-8"));
                Maps.scan(pp);
                check(Maps.find(m.id) != null, "the list of places from its backup");
                // a place kept by 3.0 (in the top folder) moves into places/ (which the backup takes)
                DesktopPlatform old = new DesktopPlatform(null);
                String name = "place-" + ZcmMap.hex(m.id) + ".zcm";
                o = old.openWrite(name);
                o.write(m.toBytes());
                o.close();
                o = old.openWrite(Places.INDEX);
                o.write((name + "\n").getBytes("UTF-8"));
                o.close();
                Maps.scan(old);
                check(Maps.find(m.id) != null && Maps.find(m.id).file.equals(Places.DIR + name) && old.exists(Places.DIR + name)
                        && !old.exists(name), "moved into places/");
                check(new String(SaveIO.read(old, Places.INDEX), "UTF-8").contains(Places.DIR + name), "and listed there");
                Maps.scan(Tests.pf);
            }
        });
        Tests.test("robust.backup-rules", new Tests.Test() {
            public void run() throws IOException {
                for (String f : new String[]{"res/xml/backup_rules.xml", "res/xml/data_extraction_rules.xml"}) {
                    String s = new String(ZcmMap.readAll(new java.io.FileInputStream(f)), "UTF-8");
                    for (String p : new String[]{"game.zcs", "places.txt", Places.DIR, "progress.zcp"})
                        check(s.contains("path=\"" + p + "\""), f + " backs up " + p);
                }
            }
        });
        Tests.test("robust.tablet", new Tests.Test() {
            public void run() {
                // a tablet in landscape draws the game in a 3:4 column (GameView): every screen at that size
                for (String screen : new String[]{"menu", "campaigns", "stage", "free", "pick-card", "settings", "planning", "loadout", "battle", "result"}) {
                    Driver r = new Driver(1200, 1600, 2f);
                    r.settle();
                    UiTests.go(r, screen);
                    r.frame(1 / 60f);
                    check(r.game.unhandled == 0, screen + ": no dead taps");
                }
            }
        });
    }

    static String refusal(String xml, double[] b) {
        try {
            Places.convert(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)), b);
            return "accepted";
        } catch (IOException e) {
            return e.getMessage();
        } catch (Exception e) {
            return e.toString();
        }
    }

    static Places.Progress quiet() {
        return new Places.Progress() {
            public void progress(String what, float share) {
            }

            public boolean cancelled() {
                return false;
            }
        };
    }

    /** A one-answer HTTP server on localhost: every request gets this status, these headers and this body. */
    static final class Fake {
        final ServerSocket ss;
        volatile String agent = "";
        volatile int requests;

        Fake(final int status, final String headers, final byte[] body) throws IOException {
            ss = new ServerSocket(0);
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        while (true) {
                            Socket s = ss.accept();
                            try {
                                InputStream in = s.getInputStream();
                                StringBuilder head = new StringBuilder();
                                int c, len = 0;
                                while ((c = in.read()) >= 0) {
                                    head.append((char) c);
                                    if (head.length() >= 4 && head.substring(head.length() - 4).equals("\r\n\r\n")) break;
                                }
                                for (String line : head.toString().split("\r\n")) {
                                    String l = line.toLowerCase(Locale.US);
                                    if (l.startsWith("user-agent:")) agent = line.substring(11).trim();
                                    if (l.startsWith("content-length:")) len = Integer.parseInt(line.substring(15).trim());
                                }
                                for (int k = 0; k < len; k++) in.read();
                                requests++;
                                OutputStream o = s.getOutputStream();
                                o.write(("HTTP/1.1 " + status + " X\r\n" + headers + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                                o.write(body);
                                o.flush();
                            } finally {
                                s.close();
                            }
                        }
                    } catch (IOException ignored) {
                        // closed
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        String url() {
            return "http://127.0.0.1:" + ss.getLocalPort() + "/api/interpreter";
        }

        void close() throws IOException {
            ss.close();
        }
    }
}
