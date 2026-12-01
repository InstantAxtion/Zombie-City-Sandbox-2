package com.instantaxtion.zcs2.v2;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

/**
 * Any place in the world (but the United Kingdom): the map of a box about 2 km across, fetched once from
 * OpenStreetMap through the Overpass API, converted on the phone by {@link OsmImport} (the same code as the desktop
 * tool), checked to be playable, and kept in the app's files as a .zcm, so it plays offline from then on.
 *
 * <p>Overpass is a shared, free service: one request per place (a second server only if the first is busy or down),
 * a timeout, a modest box, Retry-After honoured, and a plain User-Agent with nothing about the player in it. Map data
 * © OpenStreetMap contributors, under the ODbL.
 */
public final class Places {
    private Places() {
    }

    /** The Overpass servers, in the order tried: the main one, then a public mirror if it's busy or unreachable. */
    public static final String[] ENDPOINTS = {"https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"};
    public static final String ENDPOINT = ENDPOINTS[0];
    public static final String USER_AGENT = "ZombieCitySandbox2";
    /** Seconds Overpass may take (its own timeout), and the read timeout here. */
    public static final int TIMEOUT_S = 60;
    /** The box: this many meters on a side. */
    public static final int BOX_M = 2000;
    /**
     * The largest answer read (bytes, as XML): a dense city center is 10-30 MB. Kept low enough that reading it fits
     * a 2-3 GB phone's heap with the game's own maps alongside.
     */
    public static final long MAX_BYTES = 35L << 20;
    /** Relations with more members than this (a whole lake's or forest's outline, worldwide) aren't fetched. */
    public static final int MAX_MEMBERS = 300;
    public static final String INDEX = "places.txt";
    /** Downloaded maps live in this folder (backed up with the game; see res/xml/backup_rules.xml). */
    public static final String DIR = "places/";
    public static final String ATTRIBUTION = "Map data © OpenStreetMap contributors (ODbL)";

    public static final String UK = "Places in the United Kingdom can't be played";
    static final String BUSY = "OpenStreetMap's map service is busy. Try again in a minute.";
    static final String OFFLINE = "Couldn't reach OpenStreetMap. Check the connection and try again.";
    static final String SLOW = "OpenStreetMap took too long to answer. Try again in a minute.";
    static final String BROKEN = "The map data didn't arrive whole. Try again.";
    static final String TOO_BIG = "This place has too much map data: try a smaller town.";
    static final String TOO_BIG_PHONE = "This place has too much map data for this phone: try a smaller town.";

    // ------------------------------------------------------------------ where not to go

    /**
     * The United Kingdom and its territories, from {@link UkOutline} (OpenStreetMap's boundaries, with a small buffer
     * at sea and the exact line on land borders): per polygon, its rings (outline, then holes) as x, y pairs in 1e-5
     * degrees of longitude and latitude, and its bounding box.
     */
    private static int[][][] outline;
    private static int[][] outlineBox;

    private static synchronized void loadOutline() {
        if (outline != null) return;
        String[] parts = UkOutline.parts();
        int[][][] o = new int[parts.length][][];
        int[][] box = new int[parts.length][];
        for (int p = 0; p < parts.length; p++) {
            String[] rings = parts[p].split(" ");
            o[p] = new int[rings.length][];
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
            for (int r = 0; r < rings.length; r++) {
                int[] xy = decode(rings[r]);
                o[p][r] = xy;
                for (int k = 0; k < xy.length; k += 2) {
                    x0 = Math.min(x0, xy[k]);
                    x1 = Math.max(x1, xy[k]);
                    y0 = Math.min(y0, xy[k + 1]);
                    y1 = Math.max(y1, xy[k + 1]);
                }
            }
            box[p] = new int[]{x0, y0, x1, y1};
        }
        outlineBox = box;
        outline = o;
    }

    /** A ring in Google's polyline encoding, as x, y pairs. */
    static int[] decode(String s) {
        int[] out = new int[16];
        int n = 0, i = 0, len = s.length();
        int[] v = new int[2];
        while (i < len) {
            for (int c = 0; c < 2; c++) {
                int shift = 0, result = 0, b;
                do {
                    b = s.charAt(i++) - 63;
                    result |= (b & 0x1F) << shift;
                    shift += 5;
                } while (b >= 0x20);
                v[c] += (result & 1) != 0 ? ~(result >> 1) : result >> 1;
            }
            if (n + 2 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2);
            out[n++] = v[0];
            out[n++] = v[1];
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** The outline itself (tests). */
    static int[][][] outline() {
        loadOutline();
        return outline;
    }

    /** How many polygons the outline has (tests). */
    static int outlineParts() {
        loadOutline();
        return outline.length;
    }

    /** Is this point in the United Kingdom (or one of its territories, or just off their coasts)? */
    public static boolean blocked(double lat, double lon) {
        loadOutline();
        double x = lon * 1e5, y = lat * 1e5;
        for (int p = 0; p < outline.length; p++) {
            int[] b = outlineBox[p];
            if (x < b[0] || x > b[2] || y < b[1] || y > b[3]) continue;
            if (insidePart(outline[p], x, y)) return true;
        }
        return false;
    }

    /** Would a box of this size centered here reach into the United Kingdom anywhere (not only its corners)? */
    public static boolean boxBlocked(double lat, double lon, int sideM) {
        double[] b = bbox(lat, lon, sideM);
        return boxHits(b[0], b[1], b[2], b[3]);
    }

    /** Does the box (south, west, north, east, degrees) overlap the outline: an edge crossing, or one inside the other? */
    static boolean boxHits(double s, double w, double n, double e) {
        loadOutline();
        double X0 = w * 1e5, Y0 = s * 1e5, X1 = e * 1e5, Y1 = n * 1e5;
        double cx = (X0 + X1) / 2, cy = (Y0 + Y1) / 2;
        for (int p = 0; p < outline.length; p++) {
            int[] b = outlineBox[p];
            if (b[2] < X0 || b[0] > X1 || b[3] < Y0 || b[1] > Y1) continue;
            if (insidePart(outline[p], cx, cy)) return true; // the box's middle is in it (or the whole box)
            for (int[] r : outline[p]) {
                int m = r.length / 2;
                for (int i = 0, j = m - 1; i < m; j = i++) {
                    double xi = r[i * 2], yi = r[i * 2 + 1], xj = r[j * 2], yj = r[j * 2 + 1];
                    if (xi >= X0 && xi <= X1 && yi >= Y0 && yi <= Y1) return true; // a corner of it in the box
                    if (segmentHitsBox(xj, yj, xi, yi, X0, Y0, X1, Y1)) return true; // an edge through the box
                }
            }
        }
        return false;
    }

    /** Liang-Barsky: does the segment touch the box? */
    static boolean segmentHitsBox(double ax, double ay, double bx, double by, double x0, double y0, double x1, double y1) {
        double t0 = 0, t1 = 1, dx = bx - ax, dy = by - ay;
        double[] p = {-dx, dx, -dy, dy}, q = {ax - x0, x1 - ax, ay - y0, y1 - ay};
        for (int k = 0; k < 4; k++) {
            if (p[k] == 0) {
                if (q[k] < 0) return false;
                continue;
            }
            double t = q[k] / p[k];
            if (p[k] < 0) {
                if (t > t1) return false;
                if (t > t0) t0 = t;
            } else {
                if (t < t0) return false;
                if (t < t1) t1 = t;
            }
        }
        return true;
    }

    /** Even-odd over all of a polygon's rings: inside its outline and not in a hole. */
    private static boolean insidePart(int[][] rings, double x, double y) {
        boolean in = false;
        for (int[] p : rings) {
            int n = p.length / 2;
            for (int i = 0, j = n - 1; i < n; j = i++) {
                double xi = p[i * 2], yi = p[i * 2 + 1], xj = p[j * 2], yj = p[j * 2 + 1];
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
            }
        }
        return in;
    }

    /**
     * Why a box can't be fetched here (null if it can): in the United Kingdom, or so near a pole or the 180th
     * meridian that the box would wrap.
     */
    public static String refusal(double lat, double lon) {
        if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 80 || Math.abs(lon) > 180) return "Too near a pole: pick somewhere else";
        double[] b = bbox(lat, lon, BOX_M);
        if (b[1] <= -180 || b[3] >= 180) return "Too near the date line: pick somewhere else";
        if (boxBlocked(lat, lon, BOX_M)) return UK;
        return null;
    }

    /** ISO 3166-1 codes of the United Kingdom, its crown dependencies and overseas territories. */
    static final String[] UK_CODES = {"GB", "UK", "GG", "JE", "IM", "GI", "FK", "GS", "BM", "KY", "TC", "VG", "AI", "MS", "SH", "PN", "IO"};

    /** Do any of the areas Overpass said the place is in belong to the United Kingdom (the server-side check)? */
    static boolean ukArea(List<Map<String, String>> areas) {
        for (Map<String, String> a : areas) {
            String c = a.get("ISO3166-1");
            if (c == null) c = a.get("ISO3166-1:alpha2");
            if (c != null) for (String u : UK_CODES) if (u.equalsIgnoreCase(c.trim())) return true;
            String s = a.get("ISO3166-2");
            if (s != null && s.toUpperCase(Locale.US).startsWith("GB-")) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the request

    /** The box (south, west, north, east) of a place, side meters across. */
    public static double[] bbox(double lat, double lon, int side) {
        double dLat = side / 2.0 / 110574.0, dLon = side / 2.0 / (111320.0 * Math.cos(Math.toRadians(lat)));
        return new double[]{lat - dLat, lon - dLon, lat + dLat, lon + dLon};
    }

    public static String query(double[] b) {
        return query(b, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2);
    }

    /**
     * The Overpass query for a box: first the areas its middle is in (a second check against the United Kingdom),
     * then roads, buildings, water, land use, railways, place names, and the multipolygons among them that aren't
     * huge (a big lake's or forest's relation would pull in its whole outline, far beyond the box).
     */
    static String query(double[] b, double lat, double lon) {
        String box = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", b[0], b[1], b[2], b[3]);
        String small = "(if:count_members() < " + MAX_MEMBERS + ")";
        return "[out:xml][timeout:" + TIMEOUT_S + "][maxsize:" + (MAX_BYTES * 4) + "][bbox:" + box + "];\n"
                + String.format(Locale.US, "is_in(%.6f,%.6f)->.a;\n", lat, lon)
                + ".a out tags;\n"
                + "(\n"
                + " way[\"highway\"];\n"
                + " way[\"building\"];\n"
                + " relation[\"building\"]" + small + ";\n"
                + " way[\"waterway\"];\n"
                + " way[\"natural\"];\n"
                + " relation[\"natural\"=\"water\"]" + small + ";\n"
                + " way[\"water\"];\n"
                + " way[\"landuse\"];\n"
                + " relation[\"landuse\"]" + small + ";\n"
                + " way[\"leisure\"];\n"
                + " way[\"amenity\"];\n"
                + " way[\"railway\"];\n"
                + " node[\"place\"];\n"
                + ");\n"
                + "out body qt;\n"
                + ">;\n"
                + "out skel qt;\n";
    }

    /** Something to report how far it got (0..1, or -1 while unknown) and to ask whether to stop. */
    public interface Progress {
        void progress(String what, float share);

        boolean cancelled();
    }

    /** An error whose message a player can read as it is. */
    public static class Refusal extends IOException {
        public Refusal(String why) {
            super(why);
        }
    }

    /** The service was busy or broke off: worth trying the other server. */
    static final class Busy extends Refusal {
        Busy(String why) {
            super(why);
        }
    }

    /** The player cancelled. */
    public static final class Cancelled extends Refusal {
        Cancelled() {
            super("Cancelled.");
        }
    }

    /**
     * One download, which the UI thread can cancel at any time: the connection is dropped (on a thread of its own,
     * since closing a socket may touch the network), the converter stops, and nothing is kept.
     */
    public static final class Fetch {
        private volatile boolean cancelled;
        volatile HttpURLConnection conn;
        volatile OsmImport imp;

        public boolean cancelled() {
            return cancelled;
        }

        public void cancel() {
            cancelled = true;
            OsmImport i = imp;
            if (i != null) i.cancel();
            final HttpURLConnection c = conn;
            if (c != null) {
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        try {
                            c.disconnect();
                        } catch (Throwable ignored) {
                            // already closed
                        }
                    }
                }, "fetch-cancel");
                t.setDaemon(true);
                t.start();
            }
        }

        void check() throws Cancelled {
            if (cancelled) throw new Cancelled();
        }
    }

    /** When each server said to come back (Retry-After), in System.currentTimeMillis() terms. */
    static final long[] notBefore = new long[ENDPOINTS.length];

    public static Maps.Entry download(Platform pf, double lat, double lon, Progress pr) throws IOException {
        return download(pf, lat, lon, pr, new Fetch());
    }

    /**
     * Fetches and converts the place around (lat, lon) and keeps it; returns its map entry. Throws with a message a
     * player can read (offline, the service busy, nothing there, in the United Kingdom, cancelled).
     */
    public static Maps.Entry download(Platform pf, double lat, double lon, Progress pr, Fetch f) throws IOException {
        String why = refusal(lat, lon);
        if (why != null) throw new Refusal(why + ".");
        double[] b = bbox(lat, lon, BOX_M);
        String q = query(b, lat, lon);
        IOException last = null;
        long wait = Long.MAX_VALUE;
        for (int k = 0; k < ENDPOINTS.length; k++) {
            f.check();
            long w = notBefore[k] - System.currentTimeMillis();
            if (w > 0) {
                wait = Math.min(wait, w);
                continue;
            }
            try {
                pr.progress(k == 0 ? "Asking OpenStreetMap" : "Asking another OpenStreetMap server", -1);
                ZcmMap m = fetch(k, q, b, pr, f);
                f.check();
                pr.progress("Saving", 1);
                return keep(pf, m, lat, lon);
            } catch (Busy e) {
                last = e;
            }
        }
        f.check();
        if (last != null) throw last;
        throw new Refusal("OpenStreetMap's map service is busy. Try again in " + Math.max(1, (wait + 999) / 1000) + " s.");
    }

    private static ZcmMap fetch(int server, String q, double[] b, Progress pr, Fetch f) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(ENDPOINTS[server]).openConnection();
            f.conn = c;
            f.check();
            c.setConnectTimeout(20000);
            c.setReadTimeout((TIMEOUT_S + 30) * 1000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("Accept-Encoding", "gzip");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            OutputStream o = c.getOutputStream();
            o.write(("data=" + URLEncoder.encode(q, "UTF-8")).getBytes("UTF-8"));
            o.close();
            int code = c.getResponseCode();
            if (code == 429 || code >= 500) {
                long ra = retryAfter(c.getHeaderField("Retry-After"));
                if (ra > 0) notBefore[server] = System.currentTimeMillis() + ra * 1000;
                throw new Busy(ra > 0 ? "OpenStreetMap's map service is busy. Try again in " + ra + " s." : BUSY);
            }
            if (code != 200) throw new Refusal("OpenStreetMap's map service said no (" + code + "). Try again later.");
            Counted raw = new Counted(c.getInputStream());
            InputStream in = raw;
            if ("gzip".equalsIgnoreCase(c.getHeaderField("Content-Encoding"))) in = new GZIPInputStream(in, 1 << 14);
            in = new Capped(in, raw, c.getContentLength(), pr, f);
            try {
                return convert(in, b, f);
            } finally {
                in.close();
            }
        } catch (OutOfMemoryError e) {
            throw new Refusal(TOO_BIG_PHONE);
        } catch (Refusal e) {
            if (f.cancelled() && !(e instanceof Cancelled)) throw new Cancelled();
            throw e;
        } catch (Throwable e) {
            if (f.cancelled()) throw new Cancelled();
            String m = friendly(e);
            throw retryable(e) ? new Busy(m) : new Refusal(m);
        } finally {
            if (c != null) c.disconnect();
            f.conn = null;
        }
    }

    /** A Retry-After header's seconds (a number; an HTTP date is taken as a minute), or 0; at most 10 minutes. */
    static long retryAfter(String h) {
        if (h == null || h.trim().length() == 0) return 0;
        try {
            return Math.max(0, Math.min(600, Long.parseLong(h.trim())));
        } catch (NumberFormatException e) {
            return 60;
        }
    }

    /** Is it the service's trouble (busy, down, cut off), so the other server may do better? */
    static boolean retryable(Throwable e) {
        return e instanceof Busy || e instanceof SocketTimeoutException || e instanceof ConnectException || e instanceof UnknownHostException
                || e instanceof NoRouteToHostException || e instanceof ZipException || e instanceof EOFException
                || e instanceof org.xml.sax.SAXException || e instanceof javax.net.ssl.SSLException;
    }

    /** What to tell the player about a failed download: never the raw technical text. */
    public static String friendly(Throwable e) {
        if (e instanceof Refusal) return e.getMessage();
        if (e instanceof OutOfMemoryError) return TOO_BIG_PHONE;
        if (e instanceof SocketTimeoutException) return SLOW;
        if (e instanceof UnknownHostException || e instanceof ConnectException || e instanceof NoRouteToHostException
                || e instanceof javax.net.ssl.SSLException) return OFFLINE;
        if (e instanceof ZipException || e instanceof EOFException || e instanceof org.xml.sax.SAXException) return BROKEN;
        if (e instanceof IOException) return OFFLINE;
        return "Something went wrong with that place's map data. Try another place.";
    }

    /** OSM XML (from Overpass, or a file) for a box, converted to the game's map, as on the desktop. */
    public static ZcmMap convert(InputStream in, double[] b) throws Exception {
        return convert(in, b, null);
    }

    static ZcmMap convert(InputStream in, double[] b, Fetch f) throws Exception {
        OsmImport imp = new OsmImport();
        imp.strict = true;
        if (f != null) {
            f.imp = imp;
            if (f.cancelled()) imp.cancel();
        }
        try {
            imp.read(in, "overpass.osm");
        } catch (OsmImport.Cancelled e) {
            throw new Cancelled();
        }
        String remark = imp.serviceError();
        if (remark != null) {
            String r = remark.toLowerCase(Locale.US);
            throw r.contains("memory") || r.contains("maxsize") ? new Refusal(TOO_BIG) : new Busy(BUSY);
        }
        if (ukArea(imp.areas)) throw new Refusal(UK + ".");
        if (imp.incompleteWays() > Math.max(3, imp.wayCount() / 100)) throw new Busy(BROKEN);
        imp.bounds(String.format(Locale.US, "%.7f,%.7f,%.7f,%.7f", b[1], b[0], b[3], b[2]));
        ZcmMap m;
        try {
            m = imp.convert(null, BOX_M / 1000f + 0.2f);
        } catch (OsmImport.Cancelled e) {
            throw new Cancelled();
        }
        if (m.buildings.size() < 20) throw new Refusal("There's hardly a town there: try a place with more buildings.");
        m.attribution = ZcmMap.OSM_CREDIT;
        String why = unplayable(m);
        if (why != null) throw new Refusal(why);
        return m;
    }

    /**
     * Why a converted place can't be played (null if it can), judged on the smallest stage's town round its middle,
     * which every larger one holds: people to save (buildings with a way in), streets, and room to walk (not one
     * building or a lake over everything).
     */
    static String unplayable(ZcmMap m) {
        Town t = Town.build(m, true, -1, -1, Rules.STAGE_SIDE[0]);
        int homes = 0;
        for (int i = 0; i < t.bN; i++) if (t.bPop[i] > 0) homes++;
        int roads = 0, walk = 0, n = t.cell.length;
        for (byte c : t.cell) {
            if (c == Town.ROAD) roads++;
            if (c == Town.ROAD || c == Town.PATH || c == Town.GROUND || c == Town.PARK) walk++;
        }
        if (walk < n / 5) return "Most of that place is water or one huge building: try another spot.";
        if (homes < 10) return "Hardly anyone lives in the middle of that place: try a spot with more houses.";
        if (roads < 150) return "There are hardly any streets there: try a spot in a town.";
        return null;
    }

    /** Writes a map to the app's files and lists it; returns its entry. */
    public static Maps.Entry keep(Platform pf, ZcmMap m, double lat, double lon) throws IOException {
        byte[] data = m.toBytes();
        String file = DIR + "place-" + ZcmMap.hex(m.id) + ".zcm";
        SaveIO.write(pf, file, data);
        String index = Maps.placeIndex(pf);
        if (!index.contains(file)) {
            index = index + file + "\n";
            SaveIO.write(pf, INDEX, index.getBytes("UTF-8"));
        }
        Maps.scan(pf);
        Maps.Entry e = Maps.find(m.id);
        if (e == null) throw new Refusal("The map was saved but didn't read back.");
        return e;
    }

    /** Counts the bytes as they come off the wire (compressed or not), for the progress bar. */
    static final class Counted extends FilterInputStream {
        long read;

        Counted(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int v = super.read();
            if (v >= 0) read++;
            return v;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) read += n;
            return n;
        }
    }

    /**
     * The XML as read (unpacked): stops a runaway answer, notices a cancel, and reports progress: a share of the
     * wire's bytes when the server said how many, else just the megabytes so far.
     */
    static final class Capped extends FilterInputStream {
        final Counted raw;
        final long total;
        final Progress pr;
        final Fetch f;
        long read;
        long shown = -1;

        Capped(InputStream in, Counted raw, long total, Progress pr, Fetch f) {
            super(in);
            this.raw = raw;
            this.total = total;
            this.pr = pr;
            this.f = f;
        }

        private void count(long n) throws IOException {
            if (f != null) f.check();
            if (pr != null && pr.cancelled()) throw new Cancelled();
            if (n <= 0) return;
            read += n;
            if (read > MAX_BYTES) throw new Refusal(TOO_BIG);
            if (pr != null && read >> 18 != shown) {
                shown = read >> 18;
                pr.progress("Downloading " + (read >> 20) + " MB", total > 0 && raw != null ? Math.min(1, raw.read / (float) total) : -1);
            }
        }

        @Override
        public int read() throws IOException {
            int v = super.read();
            count(v >= 0 ? 1 : 0);
            return v;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            count(n);
            return n;
        }
    }
}
