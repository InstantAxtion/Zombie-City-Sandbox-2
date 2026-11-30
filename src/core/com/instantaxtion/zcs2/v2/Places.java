package com.instantaxtion.zcs2.v2;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * Any place in the world (but the United Kingdom): the map of a box about 2 km across, fetched once from
 * OpenStreetMap through the Overpass API, converted on the phone by {@link OsmImport} (the same code as the desktop
 * tool), and kept in the app's files as a .zcm, so it plays offline from then on.
 *
 * <p>Overpass is a shared, free service: one request per place, a timeout, a modest box, and a plain User-Agent with
 * nothing about the player in it. Map data © OpenStreetMap contributors, under the ODbL.
 */
public final class Places {
    private Places() {
    }

    public static final String ENDPOINT = "https://overpass-api.de/api/interpreter";
    public static final String USER_AGENT = "ZombieCitySandbox2";
    /** Seconds Overpass may take (its own timeout), and the read timeout here. */
    public static final int TIMEOUT_S = 60;
    /** The box: this many meters on a side. */
    public static final int BOX_M = 2000;
    /** The largest answer read (bytes): a dense city center is a few tens of MB of XML. */
    public static final long MAX_BYTES = 80L << 20;
    public static final String INDEX = "places.txt";
    public static final String ATTRIBUTION = "Map data © OpenStreetMap contributors (ODbL)";

    // ------------------------------------------------------------------ where not to go

    /**
     * Rough outlines (longitude, latitude) of the United Kingdom: Great Britain with its islands and the Isle of
     * Man, Northern Ireland, and the Channel Islands; plus boxes round the overseas territories. Drawn generously
     * on the sea side and closely along the border with Ireland.
     */
    static final float[][] NO_GO = {
            // Great Britain, the Isle of Man, the Hebrides, Orkney and Shetland
            {-1.5f, 61.0f, 0.0f, 61.0f, 0.0f, 57.0f, 2.0f, 53.0f, 1.95f, 52.4f, 1.7f, 51.6f, 1.55f, 51.25f, 1.25f, 50.85f,
                    1.0f, 50.5f, -1.0f, 50.45f, -3.5f, 50.0f, -5.2f, 49.85f, -6.6f, 49.75f, -6.8f, 50.2f, -5.8f, 51.6f,
                    -5.4f, 52.0f, -5.2f, 53.0f, -4.95f, 53.5f, -5.0f, 54.0f, -5.05f, 54.5f, -5.30f, 54.85f, -5.92f, 55.30f,
                    -6.6f, 55.55f, -7.0f, 55.75f, -8.0f, 56.5f, -9.0f, 57.8f, -7.0f, 58.6f, -6.0f, 59.3f, -3.6f, 59.6f,
                    -2.4f, 60.5f},
            // Northern Ireland
            {-6.95f, 55.25f, -6.0f, 55.35f, -5.35f, 54.95f, -5.35f, 54.2f, -5.95f, 54.0f, -6.25f, 54.04f, -6.30f, 54.08f,
                    -6.62f, 54.04f, -6.80f, 54.20f, -6.95f, 54.35f, -7.15f, 54.30f, -7.40f, 54.17f, -7.65f, 54.20f,
                    -7.85f, 54.22f, -8.05f, 54.35f, -8.20f, 54.45f, -7.85f, 54.60f, -7.60f, 54.70f, -7.50f, 54.85f,
                    -7.30f, 55.04f, -7.05f, 55.12f},
            // the Channel Islands
            {-2.75f, 49.15f, -1.98f, 49.15f, -1.98f, 49.30f, -2.12f, 49.62f, -2.12f, 49.75f, -2.75f, 49.75f},
            // Gibraltar
            box(-5.40f, 36.10f, -5.32f, 36.17f),
            // the Falklands, South Georgia
            box(-61.6f, -52.6f, -57.5f, -50.9f), box(-38.5f, -55.2f, -35.5f, -53.8f),
            // Bermuda, the Caymans, Turks and Caicos, the British Virgin Islands, Anguilla, Montserrat
            box(-65.0f, 32.2f, -64.6f, 32.5f), box(-81.5f, 19.2f, -79.7f, 19.8f), box(-72.6f, 21.1f, -70.9f, 22.0f),
            box(-64.9f, 18.3f, -64.2f, 18.8f), box(-63.2f, 18.15f, -62.9f, 18.3f), box(-62.25f, 16.65f, -62.13f, 16.83f),
            // St Helena, Ascension, Tristan da Cunha, Pitcairn, the Indian Ocean territory, the bases on Cyprus
            box(-5.8f, -16.1f, -5.6f, -15.85f), box(-14.5f, -8.0f, -14.25f, -7.85f), box(-12.8f, -37.5f, -12.15f, -37.0f),
            box(-130.8f, -25.2f, -128.2f, -23.8f), box(71.2f, -7.5f, 72.6f, -5.2f), box(32.85f, 34.55f, 33.10f, 34.68f),
            box(33.60f, 34.95f, 33.90f, 35.10f)};

    private static float[] box(float lon0, float lat0, float lon1, float lat1) {
        return new float[]{lon0, lat0, lon1, lat0, lon1, lat1, lon0, lat1};
    }

    /** Is this point in the United Kingdom (or one of its territories)? */
    public static boolean blocked(double lat, double lon) {
        for (float[] p : NO_GO) if (inside(p, lon, lat)) return true;
        return false;
    }

    /** Would a box of this size centered here reach into the United Kingdom (its middle or any corner)? */
    public static boolean boxBlocked(double lat, double lon, int sideM) {
        if (blocked(lat, lon)) return true;
        double dLat = sideM / 2.0 / 110574.0, dLon = sideM / 2.0 / (111320.0 * Math.cos(Math.toRadians(lat)));
        for (int sy = -1; sy <= 1; sy += 2)
            for (int sx = -1; sx <= 1; sx += 2) if (blocked(lat + sy * dLat, lon + sx * dLon)) return true;
        return false;
    }

    private static boolean inside(float[] p, double x, double y) {
        boolean in = false;
        int n = p.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = p[i * 2], yi = p[i * 2 + 1], xj = p[j * 2], yj = p[j * 2 + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    // ------------------------------------------------------------------ the request

    /** The box (south, west, north, east) of a place, side meters across. */
    public static double[] bbox(double lat, double lon, int side) {
        double dLat = side / 2.0 / 110574.0, dLon = side / 2.0 / (111320.0 * Math.cos(Math.toRadians(lat)));
        return new double[]{lat - dLat, lon - dLon, lat + dLat, lon + dLon};
    }

    /** The Overpass query for a box: roads, buildings, water, land use, railways, place names (one request). */
    public static String query(double[] b) {
        String box = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", b[0], b[1], b[2], b[3]);
        return "[out:xml][timeout:" + TIMEOUT_S + "][maxsize:" + (MAX_BYTES * 2) + "][bbox:" + box + "];\n"
                + "(\n"
                + " way[\"highway\"];\n"
                + " way[\"building\"];\n"
                + " relation[\"building\"];\n"
                + " way[\"waterway\"];\n"
                + " way[\"natural\"];\n"
                + " relation[\"natural\"=\"water\"];\n"
                + " way[\"water\"];\n"
                + " way[\"landuse\"];\n"
                + " relation[\"landuse\"];\n"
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

    /**
     * Fetches and converts the place around (lat, lon) and keeps it; returns its map entry. Throws with a message a
     * player can read (offline, the service busy, nothing there, in the United Kingdom).
     */
    public static Maps.Entry download(Platform pf, double lat, double lon, Progress pr) throws IOException {
        if (boxBlocked(lat, lon, BOX_M)) throw new IOException("Places in the United Kingdom can't be played.");
        double[] b = bbox(lat, lon, BOX_M);
        pr.progress("Asking OpenStreetMap", -1);
        HttpURLConnection c;
        try {
            c = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout((TIMEOUT_S + 30) * 1000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("Accept-Encoding", "gzip");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            OutputStream o = c.getOutputStream();
            o.write(("data=" + URLEncoder.encode(query(b), "UTF-8")).getBytes("UTF-8"));
            o.close();
        } catch (IOException e) {
            throw new IOException("Couldn't reach OpenStreetMap. Check the connection and try again.");
        }
        int code;
        try {
            code = c.getResponseCode();
        } catch (IOException e) {
            throw new IOException("Couldn't reach OpenStreetMap. Check the connection and try again.");
        }
        if (code == 429 || code == 504) throw new IOException("OpenStreetMap's map service is busy. Try again in a minute.");
        if (code != 200) throw new IOException("OpenStreetMap's map service said no (" + code + "). Try again later.");
        InputStream in = c.getInputStream();
        if ("gzip".equalsIgnoreCase(c.getHeaderField("Content-Encoding"))) in = new GZIPInputStream(in);
        final long total = c.getContentLength();
        in = new Counted(in, total, pr);
        ZcmMap m;
        try {
            m = convert(in, b);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("The map data didn't read: " + e.getMessage());
        } finally {
            in.close();
            c.disconnect();
        }
        pr.progress("Saving", 1);
        return keep(pf, m, lat, lon);
    }

    /** OSM XML (from Overpass, or a file) for a box, converted to the game's map, as on the desktop. */
    public static ZcmMap convert(InputStream in, double[] b) throws Exception {
        OsmImport imp = new OsmImport();
        imp.read(in, "overpass.osm");
        imp.bounds(String.format(Locale.US, "%.7f,%.7f,%.7f,%.7f", b[1], b[0], b[3], b[2]));
        ZcmMap m = imp.convert(null, BOX_M / 1000f + 0.2f);
        if (m.buildings.size() < 20) throw new IOException("There's hardly a town there: try a place with more buildings.");
        m.attribution = ZcmMap.OSM_CREDIT;
        return m;
    }

    /** Writes a map to the app's files and lists it; returns its entry. */
    public static Maps.Entry keep(Platform pf, ZcmMap m, double lat, double lon) throws IOException {
        byte[] data = m.toBytes();
        String file = "place-" + ZcmMap.hex(m.id) + ".zcm";
        SaveIO.write(pf, file, data);
        String index = "";
        if (pf.exists(INDEX)) index = new String(SaveIO.read(pf, INDEX), "UTF-8");
        if (!index.contains(file)) {
            index = index + file + "\n";
            SaveIO.write(pf, INDEX, index.getBytes("UTF-8"));
        }
        Maps.scan(pf);
        Maps.Entry e = Maps.find(m.id);
        if (e == null) throw new IOException("The map was saved but didn't read back.");
        return e;
    }

    /** Counts what's read, for the progress bar, and stops a runaway answer. */
    static final class Counted extends java.io.FilterInputStream {
        final long total;
        final Progress pr;
        long read;

        Counted(InputStream in, long total, Progress pr) {
            super(in);
            this.total = total;
            this.pr = pr;
        }

        private void count(long n) throws IOException {
            if (n <= 0) return;
            read += n;
            if (read > MAX_BYTES) throw new IOException("This place has too much map data: try a smaller town.");
            if (pr.cancelled()) throw new IOException("Cancelled.");
            pr.progress("Downloading " + (read >> 20) + " MB", total > 0 ? Math.min(1, read / (float) total) : -1);
        }

        @Override
        public int read() throws IOException {
            int v = super.read();
            if (v >= 0) count(1);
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
