package com.instantaxtion.zcs2.v2;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Converts OpenStreetMap data (.osm XML, or .osm.gz) into the game's real-map format (ZcmMap, ".zcm"): roads by
 * class, buildings with their footprints and what they are, water, rivers, coast, parks, forests, farmland, railways,
 * bridges and place names, projected to the game's 4 m tiles over a square map.
 *
 * <pre>
 *   java -cp build/test com.instantaxtion.zcs2.v2.OsmImport [--name "Mystic"] [--bbox minlon,minlat,maxlon,maxlat]
 *        [--max-km 16] out.zcm in.osm [more.osm ...]
 * </pre>
 *
 * Several files are merged (tiles of one area fetched separately, and whole relations fetched on their own: the tool
 * lists the water and land-use relations it found incomplete, to fetch with the OSM API's relation/ID/full). The map
 * is the square round the files' bounds (or --bbox), at most --max-km (16) on a side. .pbf is not read: decoding it
 * needs a protobuf reader the game doesn't carry; convert .pbf to .osm with osmium or osmconvert first.
 */
public final class OsmImport {
    // ------------------------------------------------------------------ the raw data
    // nodes, compactly (a phone reads hundreds of thousands): ids and 1e-7 degree coordinates in the order read, and
    // a sorted copy of the ids with their places, made when first looked up (no boxed map of every node)
    private long[] nodeId = new long[1 << 14];
    private int[] lat7 = new int[1 << 14], lon7 = new int[1 << 14];
    private int nodeCount;
    private long[] sortedId = new long[0];
    private int[] sortedAt = new int[0];
    private int sortedFor = -1, sortedN;
    private final Map<Long, Map<String, String>> nodeTags = new TreeMap<Long, Map<String, String>>();
    /** The only tags kept (all the converter reads): the rest of a big city's tags would only fill the memory. */
    static final Set<String> KEEP = new HashSet<String>(java.util.Arrays.asList("amenity", "area", "bridge", "building",
            "building:levels", "bus", "height", "highway", "landuse", "leisure", "military", "name", "natural", "office", "place",
            "population", "power", "public_transport", "railway", "service", "shop", "station", "train", "tunnel", "type", "water",
            "waterway", "ISO3166-1", "ISO3166-1:alpha2", "ISO3166-2"));
    private static final Map<String, String> NO_TAGS = java.util.Collections.emptyMap();

    /**
     * Strict (the phone's downloads): a way missing any of its nodes is left out rather than drawn with a gap (and
     * counted: Overpass sends every node, so missing ones mean a cut-off answer).
     */
    public boolean strict;
    private volatile boolean cancelled;
    /** The areas (from Overpass's is_in) the data says it's in, with their tags. */
    public final List<Map<String, String>> areas = new ArrayList<Map<String, String>>();
    private final StringBuilder remarks = new StringBuilder();

    /** Thrown when {@link #cancel()} was called while reading or converting. */
    public static final class Cancelled extends RuntimeException {
        Cancelled() {
            super("cancelled");
        }
    }

    /** Stops a read or a conversion under way (from any thread): it throws {@link Cancelled}. */
    public void cancel() {
        cancelled = true;
    }

    private void checkCancel() {
        if (cancelled) throw new Cancelled();
    }

    /** What Overpass said went wrong (a remark with "error" in it: a timeout, out of memory), or null. */
    public String serviceError() {
        String r = remarks.toString().trim();
        return r.toLowerCase(java.util.Locale.US).contains("error") ? r : null;
    }

    public int wayCount() {
        return ways.size();
    }

    /** Ways some of whose nodes aren't in the data. */
    public int incompleteWays() {
        int n = 0;
        for (Way w : ways.values())
            for (long r : w.refs)
                if (node(r) < 0) {
                    n++;
                    break;
                }
        return n;
    }

    /** The place (index) of node id, or -1 if it isn't in the data. */
    private int node(long id) {
        if (sortedFor != nodeCount) sortNodes();
        int lo = 0, hi = sortedN - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long v = sortedId[mid];
            if (v < id) lo = mid + 1;
            else if (v > id) hi = mid - 1;
            else return sortedAt[mid];
        }
        return -1;
    }

    /** Sorts the node ids (with where each was read: the first copy of a node read twice wins). */
    private void sortNodes() {
        int n = nodeCount;
        long[] id = java.util.Arrays.copyOf(nodeId, n);
        int[] at = new int[n];
        for (int i = 0; i < n; i++) at[i] = i;
        // heapsort by (id, at): no recursion, no boxing
        for (int i = n / 2 - 1; i >= 0; i--) sift(id, at, i, n);
        for (int end = n - 1; end > 0; end--) {
            swap(id, at, 0, end);
            sift(id, at, 0, end);
        }
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (m > 0 && id[m - 1] == id[i]) continue;
            id[m] = id[i];
            at[m] = at[i];
            m++;
        }
        sortedId = id;
        sortedAt = at;
        sortedN = m;
        sortedFor = n;
    }

    private static boolean less(long[] id, int[] at, int a, int b) {
        return id[a] < id[b] || id[a] == id[b] && at[a] < at[b];
    }

    private static void sift(long[] id, int[] at, int i, int n) {
        while (true) {
            int c = i * 2 + 1;
            if (c >= n) return;
            if (c + 1 < n && less(id, at, c, c + 1)) c++;
            if (!less(id, at, i, c)) return;
            swap(id, at, i, c);
            i = c;
        }
    }

    private static void swap(long[] id, int[] at, int a, int b) {
        long t = id[a];
        id[a] = id[b];
        id[b] = t;
        int u = at[a];
        at[a] = at[b];
        at[b] = u;
    }

    static final class Way {
        long id;
        long[] refs;
        Map<String, String> tags;
    }

    static final class Rel {
        long id;
        List<String[]> members = new ArrayList<String[]>(); // type, ref, role
        Map<String, String> tags;
    }

    private final TreeMap<Long, Way> ways = new TreeMap<Long, Way>();
    private final TreeMap<Long, Rel> rels = new TreeMap<Long, Rel>();
    private double bMinLat = 90, bMinLon = 180, bMaxLat = -90, bMaxLon = -180;
    private boolean haveBounds;

    // ------------------------------------------------------------------ the projection
    private double latC, lonC, kx, ky;
    private int sideM;
    public final List<String> warnings = new ArrayList<String>();

    public static void main(String[] args) throws Exception {
        String name = null, bbox = null, out = null;
        float maxKm = 16;
        List<String> ins = new ArrayList<String>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--name")) name = args[++i];
            else if (args[i].equals("--bbox")) bbox = args[++i];
            else if (args[i].equals("--max-km")) maxKm = Float.parseFloat(args[++i]);
            else if (out == null) out = args[i];
            else ins.add(args[i]);
        }
        if (out == null || ins.isEmpty()) {
            System.err.println("usage: OsmImport [--name N] [--bbox minlon,minlat,maxlon,maxlat] [--max-km 16] out.zcm in.osm [more.osm ...]");
            System.exit(2);
        }
        OsmImport imp = new OsmImport();
        for (String f : ins) imp.read(new File(f));
        if (bbox != null) imp.bounds(bbox);
        ZcmMap m = imp.convert(name, maxKm);
        byte[] data = m.toBytes();
        FileOutputStream fo = new FileOutputStream(out);
        fo.write(data);
        fo.close();
        for (String w : imp.warnings) System.err.println("warning: " + w);
        System.out.println(m.name + ": " + m.side + " tiles (" + m.km() + " km), " + m.lines.size() + " lines, " + m.areas.size()
                + " areas, " + m.buildings.size() + " buildings, " + m.pois.size() + " places of interest, " + m.places.size()
                + " place names; " + data.length + " bytes, id " + ZcmMap.hex(m.id));
    }

    /** Sets the box to convert ("minlon,minlat,maxlon,maxlat"), instead of the files' bounds. */
    public void bounds(String bbox) {
        String[] p = bbox.split(",");
        bMinLon = Double.parseDouble(p[0]);
        bMinLat = Double.parseDouble(p[1]);
        bMaxLon = Double.parseDouble(p[2]);
        bMaxLat = Double.parseDouble(p[3]);
        haveBounds = true;
    }

    public void read(File f) throws Exception {
        InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16);
        try {
            read(in, f.getName());
        } finally {
            in.close();
        }
    }

    public void read(InputStream in, String name) throws Exception {
        if (name.endsWith(".pbf")) throw new IOException(name + ": .pbf isn't read; convert it to .osm (osmium cat in.pbf -o out.osm)");
        if (name.endsWith(".gz")) in = new GZIPInputStream(in);
        SAXParserFactory f = SAXParserFactory.newInstance();
        SAXParser p = f.newSAXParser();
        p.parse(in, new Handler());
    }

    private final class Handler extends DefaultHandler {
        long curNode = -1;
        Way curWay;
        Rel curRel;
        List<Long> refs = new ArrayList<Long>();
        Map<String, String> tags;
        boolean skip, inRemark;
        int seen;

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inRemark && remarks.length() < 2000) remarks.append(ch, start, length);
        }

        @Override
        public void startElement(String uri, String ln, String q, Attributes a) {
            if ((++seen & 4095) == 0) checkCancel();
            if (q.equals("node")) {
                long id = Long.parseLong(a.getValue("id"));
                tags = null;
                if (a.getValue("lat") == null) {
                    skip = true;
                    curNode = -1;
                    return;
                }
                skip = false;
                if (nodeCount == nodeId.length) {
                    int n = nodeCount + (nodeCount >> 1);
                    nodeId = java.util.Arrays.copyOf(nodeId, n);
                    lat7 = java.util.Arrays.copyOf(lat7, n);
                    lon7 = java.util.Arrays.copyOf(lon7, n);
                }
                nodeId[nodeCount] = id;
                lat7[nodeCount] = (int) Math.round(Double.parseDouble(a.getValue("lat")) * 1e7);
                lon7[nodeCount] = (int) Math.round(Double.parseDouble(a.getValue("lon")) * 1e7);
                nodeCount++;
                curNode = id;
            } else if (q.equals("area")) {
                tags = null;
            } else if (q.equals("remark")) {
                inRemark = true;
                remarks.append(' ');
            } else if (q.equals("way")) {
                long id = Long.parseLong(a.getValue("id"));
                skip = ways.containsKey(id);
                curWay = new Way();
                curWay.id = id;
                refs.clear();
                tags = null;
            } else if (q.equals("relation")) {
                long id = Long.parseLong(a.getValue("id"));
                skip = rels.containsKey(id);
                curRel = new Rel();
                curRel.id = id;
                tags = null;
            } else if (q.equals("nd") && curWay != null) {
                refs.add(Long.parseLong(a.getValue("ref")));
            } else if (q.equals("member") && curRel != null) {
                curRel.members.add(new String[]{a.getValue("type"), a.getValue("ref"), a.getValue("role")});
            } else if (q.equals("tag")) {
                String k = a.getValue("k");
                if (k == null || !KEEP.contains(k)) return;
                if (tags == null) tags = new HashMap<String, String>(4);
                String v = a.getValue("v");
                tags.put(k.intern(), k.equals("name") || v == null ? v : v.intern());
            } else if (q.equals("bounds")) {
                bMinLat = Math.min(bMinLat, Double.parseDouble(a.getValue("minlat")));
                bMinLon = Math.min(bMinLon, Double.parseDouble(a.getValue("minlon")));
                bMaxLat = Math.max(bMaxLat, Double.parseDouble(a.getValue("maxlat")));
                bMaxLon = Math.max(bMaxLon, Double.parseDouble(a.getValue("maxlon")));
                haveBounds = true;
            }
        }

        @Override
        public void endElement(String uri, String ln, String q) {
            if (q.equals("remark")) {
                inRemark = false;
            } else if (q.equals("area")) {
                if (tags != null) areas.add(tags);
                tags = null;
            } else if (q.equals("node")) {
                if (!skip && curNode >= 0 && tags != null && !nodeTags.containsKey(curNode)) nodeTags.put(curNode, tags);
                curNode = -1;
                tags = null;
            } else if (q.equals("way")) {
                if (!skip) {
                    curWay.refs = new long[refs.size()];
                    for (int i = 0; i < refs.size(); i++) curWay.refs[i] = refs.get(i);
                    curWay.tags = tags == null ? NO_TAGS : tags;
                    ways.put(curWay.id, curWay);
                }
                curWay = null;
                tags = null;
            } else if (q.equals("relation")) {
                if (!skip) {
                    curRel.tags = tags == null ? NO_TAGS : tags;
                    rels.put(curRel.id, curRel);
                }
                curRel = null;
                tags = null;
            }
        }
    }

    // ------------------------------------------------------------------ converting

    private static String t(Map<String, String> m, String k) {
        String v = m.get(k);
        return v == null ? "" : v;
    }

    private static boolean yes(Map<String, String> m, String k) {
        String v = t(m, k);
        return v.length() > 0 && !v.equals("no");
    }

    /** x, y in meters of node index i. */
    private int px(int i) {
        return (int) Math.round((lon7[i] / 1e7 - lonC) * kx + sideM / 2.0);
    }

    private int py(int i) {
        return (int) Math.round((latC - lat7[i] / 1e7) * ky + sideM / 2.0);
    }

    private int clampM(int v) {
        return Math.max(-200, Math.min(sideM + 200, v));
    }

    /** The node indices of a way (nodes not in the data dropped; strict: none at all if any is missing). */
    private int[] idx(long[] refs) {
        int[] o = new int[refs.length];
        int n = 0;
        for (long r : refs) {
            int i = node(r);
            if (i >= 0) o[n++] = i;
            else if (strict) return new int[0];
        }
        return n == o.length ? o : java.util.Arrays.copyOf(o, n);
    }

    private int[] project(int[] ni) {
        int[] p = new int[ni.length * 2];
        for (int k = 0; k < ni.length; k++) {
            p[k * 2] = clampM(px(ni[k]));
            p[k * 2 + 1] = clampM(py(ni[k]));
        }
        return p;
    }

    private boolean nearMap(int[] p) {
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int i = 0; i < p.length; i += 2) {
            x0 = Math.min(x0, p[i]);
            x1 = Math.max(x1, p[i]);
            y0 = Math.min(y0, p[i + 1]);
            y1 = Math.max(y1, p[i + 1]);
        }
        return x1 >= -50 && y1 >= -50 && x0 <= sideM + 50 && y0 <= sideM + 50 && p.length > 0;
    }

    static int areaKind(Map<String, String> m) {
        String nat = t(m, "natural"), lu = t(m, "landuse"), le = t(m, "leisure"), am = t(m, "amenity");
        if (nat.equals("water") || m.containsKey("water") || t(m, "waterway").equals("riverbank") || lu.equals("reservoir") || lu.equals("basin")
                || t(m, "waterway").equals("dock")) return ZcmMap.A_WATER;
        if (nat.equals("wood") || lu.equals("forest")) return ZcmMap.A_FOREST;
        if (lu.equals("farmland") || lu.equals("orchard") || lu.equals("vineyard") || lu.equals("allotments") || lu.equals("farmyard")
                || lu.equals("plant_nursery")) return ZcmMap.A_FARM;
        if (lu.equals("grass") || lu.equals("meadow") || nat.equals("grassland") || nat.equals("heath") || nat.equals("scrub")
                || lu.equals("greenfield") || nat.equals("fell")) return ZcmMap.A_GRASS;
        if (le.equals("park") || le.equals("garden") || le.equals("pitch") || le.equals("playground") || le.equals("golf_course")
                || le.equals("recreation_ground") || le.equals("common") || lu.equals("cemetery") || lu.equals("recreation_ground")
                || lu.equals("village_green") || am.equals("grave_yard") || le.equals("nature_reserve") && false) return ZcmMap.A_PARK;
        if (nat.equals("beach") || nat.equals("sand") || nat.equals("shingle")) return ZcmMap.A_SAND;
        if (nat.equals("wetland") || nat.equals("mud")) return ZcmMap.A_MARSH;
        if (nat.equals("bare_rock") || nat.equals("cliff") && false) return ZcmMap.A_SAND;
        if (am.equals("parking") && !m.containsKey("building")) return ZcmMap.A_PARKING;
        if (t(m, "place").equals("square") || (t(m, "highway").equals("pedestrian") && yes(m, "area")) || am.equals("marketplace")) return ZcmMap.A_PLAZA;
        if (lu.equals("residential")) return ZcmMap.A_RESIDENTIAL;
        if (lu.equals("commercial") || lu.equals("retail")) return ZcmMap.A_COMMERCIAL;
        if (lu.equals("industrial") || lu.equals("construction") || lu.equals("brownfield") || lu.equals("port") || lu.equals("depot")) return ZcmMap.A_INDUSTRIAL;
        if (lu.equals("railway")) return ZcmMap.A_RAILYARD;
        if (lu.equals("military") || m.containsKey("military") && !m.containsKey("building")) return ZcmMap.A_MILITARY;
        return -1;
    }

    /** What a site's grounds make the plain buildings on them (a hospital's, a school's...), or -1. */
    static int siteKind(Map<String, String> m) {
        String am = t(m, "amenity");
        if (am.equals("hospital")) return ZcmMap.K_HOSPITAL;
        if (am.equals("police")) return ZcmMap.K_POLICE;
        if (am.equals("fire_station")) return ZcmMap.K_FIRE;
        if (am.equals("school") || am.equals("college") || am.equals("university") || am.equals("kindergarten")) return ZcmMap.K_SCHOOL;
        if (am.equals("prison")) return ZcmMap.K_PRISON;
        if (am.equals("townhall")) return ZcmMap.K_TOWNHALL;
        if (am.equals("fuel")) return ZcmMap.K_FUEL;
        if (t(m, "leisure").equals("stadium")) return ZcmMap.K_STADIUM;
        if (t(m, "landuse").equals("military") || m.containsKey("military")) return ZcmMap.K_MILITARY;
        String pw = t(m, "power");
        if (pw.equals("plant")) return ZcmMap.K_POWER; // (substations and solar panels aren't power stations)
        if (t(m, "railway").equals("station") || t(m, "public_transport").equals("station") && !t(m, "train").equals("no") && !t(m, "bus").equals("yes")) return ZcmMap.K_STATION;
        return -1;
    }

    /** A building's kind from its own tags (-1: a plain building, decided by where it stands). */
    static int buildingKind(Map<String, String> m) {
        int s = siteKind(m);
        if (s >= 0) return s;
        if (t(m, "amenity").equals("place_of_worship")) return ZcmMap.K_CHURCH;
        if (m.containsKey("shop")) return ZcmMap.K_RETAIL;
        if (m.containsKey("office")) return ZcmMap.K_OFFICE;
        String b = t(m, "building");
        if (b.equals("house") || b.equals("detached") || b.equals("semidetached_house") || b.equals("terrace") || b.equals("bungalow")
                || b.equals("cabin") || b.equals("static_caravan") || b.equals("farmhouse")) return ZcmMap.K_HOUSE;
        if (b.equals("apartments") || b.equals("flats") || b.equals("dormitory") || b.equals("residential")) return ZcmMap.K_APARTMENTS;
        if (b.equals("commercial") || b.equals("hotel")) return ZcmMap.K_COMMERCIAL;
        if (b.equals("office")) return ZcmMap.K_OFFICE;
        if (b.equals("retail") || b.equals("supermarket") || b.equals("kiosk")) return ZcmMap.K_RETAIL;
        if (b.equals("industrial") || b.equals("manufacture")) return ZcmMap.K_INDUSTRIAL;
        if (b.equals("warehouse") || b.equals("storage_tank") || b.equals("hangar")) return ZcmMap.K_WAREHOUSE;
        if (b.equals("hospital")) return ZcmMap.K_HOSPITAL;
        if (b.equals("school") || b.equals("university") || b.equals("college") || b.equals("kindergarten")) return ZcmMap.K_SCHOOL;
        if (b.equals("church") || b.equals("chapel") || b.equals("cathedral") || b.equals("mosque") || b.equals("synagogue")
                || b.equals("temple") || b.equals("religious") || b.equals("monastery")) return ZcmMap.K_CHURCH;
        if (b.equals("fire_station")) return ZcmMap.K_FIRE;
        if (b.equals("police")) return ZcmMap.K_POLICE;
        if (b.equals("prison")) return ZcmMap.K_PRISON;
        if (b.equals("stadium") || b.equals("grandstand")) return ZcmMap.K_STADIUM;
        if (b.equals("military") || b.equals("barracks") || b.equals("bunker")) return ZcmMap.K_MILITARY;
        if (b.equals("train_station")) return ZcmMap.K_STATION;
        if (b.equals("townhall")) return ZcmMap.K_TOWNHALL;
        if (b.equals("government") || b.equals("public") || b.equals("civic")) return ZcmMap.K_OFFICE;
        if (b.equals("farm_auxiliary") || b.equals("barn") || b.equals("cowshed") || b.equals("stable") || b.equals("greenhouse") || b.equals("sty")) return ZcmMap.K_FARM;
        if (b.equals("garage") || b.equals("garages") || b.equals("shed") || b.equals("hut") || b.equals("carport") || b.equals("roof")
                || b.equals("service") || b.equals("transformer_tower") || b.equals("toilets") || b.equals("ruins")) return ZcmMap.K_OTHER;
        return -1;
    }

    static int lineKind(Map<String, String> m) {
        String h = t(m, "highway");
        if (h.length() > 0 && !yes(m, "area")) {
            if (h.startsWith("motorway") || h.startsWith("trunk")) return ZcmMap.L_MOTORWAY;
            if (h.startsWith("primary")) return ZcmMap.L_PRIMARY;
            if (h.startsWith("secondary")) return ZcmMap.L_SECONDARY;
            if (h.startsWith("tertiary")) return ZcmMap.L_TERTIARY;
            if (h.equals("residential") || h.equals("unclassified") || h.equals("living_street") || h.equals("road")) return ZcmMap.L_STREET;
            if (h.equals("service")) {
                String s = t(m, "service");
                if (s.equals("driveway") || s.equals("parking_aisle") || s.equals("drive-through")) return ZcmMap.L_PATH;
                return ZcmMap.L_SERVICE;
            }
            if (h.equals("pedestrian") || h.equals("footway") || h.equals("path") || h.equals("cycleway") || h.equals("steps")
                    || h.equals("track") || h.equals("bridleway")) return ZcmMap.L_PATH;
            return -1;
        }
        String r = t(m, "railway");
        if ((r.equals("rail") || r.equals("light_rail") || r.equals("narrow_gauge") || r.equals("preserved")) && !t(m, "service").equals("spur") ) return ZcmMap.L_RAIL;
        String w = t(m, "waterway");
        if (w.equals("river")) return ZcmMap.L_RIVER;
        if (w.equals("stream")) return ZcmMap.L_STREAM;
        if (w.equals("canal")) return ZcmMap.L_CANAL;
        if (t(m, "natural").equals("coastline")) return ZcmMap.L_COAST;
        return -1;
    }

    static boolean roadLine(int k) {
        return k <= ZcmMap.L_SERVICE;
    }

    /** Converts what was read; name null takes the biggest place's name. */
    public ZcmMap convert(String name, float maxKm) {
        if (!haveBounds) {
            // no bounds in the files: the nodes' extent
            for (int i = 0; i < nodeCount; i++) {
                bMinLat = Math.min(bMinLat, lat7[i] / 1e7);
                bMaxLat = Math.max(bMaxLat, lat7[i] / 1e7);
                bMinLon = Math.min(bMinLon, lon7[i] / 1e7);
                bMaxLon = Math.max(bMaxLon, lon7[i] / 1e7);
            }
        }
        latC = (bMinLat + bMaxLat) / 2;
        lonC = (bMinLon + bMaxLon) / 2;
        ky = 110574.0;
        kx = 111320.0 * Math.cos(Math.toRadians(latC));
        double wm = (bMaxLon - bMinLon) * kx, hm = (bMaxLat - bMinLat) * ky;
        double want = Math.min(Math.max(wm, hm), maxKm * 1000);
        int side = (int) Math.ceil(want / ZcmMap.M_PER_TILE / 64.0) * 64;
        side = Math.max(128, Math.min(ZcmMap.MAX_SIDE, side));
        if (Math.max(wm, hm) > side * ZcmMap.M_PER_TILE + 1) warnings.add("the data covers " + Math.round(Math.max(wm, hm)) + " m: cropped to the middle " + side * ZcmMap.M_PER_TILE + " m");
        sideM = side * ZcmMap.M_PER_TILE;
        ZcmMap m = new ZcmMap();
        m.side = side;
        double halfLat = sideM / 2.0 / ky, halfLon = sideM / 2.0 / kx;
        m.minLat = latC - halfLat;
        m.maxLat = latC + halfLat;
        m.minLon = lonC - halfLon;
        m.maxLon = lonC + halfLon;
        m.source = "OpenStreetMap, " + String.format(java.util.Locale.US, "%.5f,%.5f,%.5f,%.5f", m.minLon, m.minLat, m.maxLon, m.maxLat);

        // how many road ways use each node: junctions are kept when lines are simplified
        Map<Long, Integer> use = new HashMap<Long, Integer>();
        for (Way w : ways.values()) {
            int k = lineKind(w.tags);
            if (k < 0) continue;
            for (int i = 0; i < w.refs.length; i++) {
                long r = w.refs[i];
                Integer u = use.get(r);
                int add = (i == 0 || i == w.refs.length - 1) ? 2 : 1;
                use.put(r, (u == null ? 0 : u) + add);
            }
        }
        // lines
        for (Way w : ways.values()) {
            checkCancel();
            int k = lineKind(w.tags);
            if (k < 0) continue;
            int[] ni = idx(w.refs);
            if (ni.length < 2) continue;
            int[] p = project(ni);
            if (!nearMap(p)) continue;
            boolean[] keep = new boolean[ni.length];
            for (int i = 0; i < ni.length; i++) {
                Integer u = use.get(idOf(w.refs, ni, i));
                keep[i] = u != null && u >= 2;
            }
            keep[0] = keep[ni.length - 1] = true;
            ZcmMap.Line l = new ZcmMap.Line();
            l.kind = k;
            if (yes(w.tags, "bridge")) l.flags |= ZcmMap.F_BRIDGE;
            if (yes(w.tags, "tunnel")) l.flags |= ZcmMap.F_TUNNEL;
            l.pts = simplify(p, keep, k == ZcmMap.L_COAST ? 3 : 1.5);
            m.lines.add(l);
        }
        // areas: closed ways, and multipolygons
        List<int[]> siteRings = new ArrayList<int[]>();
        List<Integer> siteKinds = new ArrayList<Integer>();
        List<String> siteNames = new ArrayList<String>();
        List<int[]> landRings = new ArrayList<int[]>();
        List<Integer> landKinds = new ArrayList<Integer>();
        for (Way w : ways.values()) {
            checkCancel();
            if (w.refs.length < 4 || w.refs[0] != w.refs[w.refs.length - 1]) continue;
            if (w.tags.containsKey("building") && !t(w.tags, "building").equals("no")) continue;
            int[] p = project(idx(w.refs));
            if (p.length < 8 || !nearMap(p)) continue;
            addArea(m, w.tags, p, siteRings, siteKinds, siteNames, landRings, landKinds);
        }
        Set<Long> missing = new HashSet<Long>();
        for (Rel r : rels.values()) {
            checkCancel();
            if (!t(r.tags, "type").equals("multipolygon")) continue;
            boolean building = r.tags.containsKey("building") && !t(r.tags, "building").equals("no");
            if (!building && areaKind(r.tags) < 0 && siteKind(r.tags) < 0) continue;
            List<long[]> parts = new ArrayList<long[]>();
            boolean incomplete = false;
            for (String[] mem : r.members) {
                if (!mem[0].equals("way")) continue;
                // a building's inner rings are its courtyards: holes in it, not buildings of their own
                if (building && "inner".equals(mem[2])) continue;
                Way w = ways.get(Long.parseLong(mem[1]));
                if (w == null) {
                    incomplete = true;
                    continue;
                }
                parts.add(w.refs);
            }
            List<long[]> rings = joinRings(parts);
            if (incomplete && (areaKind(r.tags) == ZcmMap.A_WATER || areaKind(r.tags) == ZcmMap.A_FOREST)) missing.add(r.id);
            List<int[]> pr = new ArrayList<int[]>();
            for (long[] ring : rings) {
                int[] p = project(idx(ring));
                if (p.length >= 8) pr.add(p);
            }
            if (pr.isEmpty()) continue;
            if (building) {
                for (int[] p : pr) if (nearMap(p)) addBuilding(m, r.tags, p);
                continue;
            }
            boolean any = false;
            for (int[] p : pr) any |= nearMap(p);
            if (!any) continue;
            int ak = areaKind(r.tags);
            if (ak >= 0) {
                ZcmMap.Area a = new ZcmMap.Area();
                a.kind = ak;
                for (int[] p : pr) a.rings.add(simplify(p, null, 3));
                m.areas.add(a);
                if (ak >= ZcmMap.A_RESIDENTIAL && ak <= ZcmMap.A_MILITARY) for (int[] p : pr) {
                    landRings.add(p);
                    landKinds.add(ak);
                }
            }
            int sk = siteKind(r.tags);
            if (sk >= 0) for (int[] p : pr) {
                siteRings.add(p);
                siteKinds.add(sk);
                siteNames.add(t(r.tags, "name"));
            }
        }
        if (!missing.isEmpty()) {
            StringBuilder sb = new StringBuilder("incomplete water/forest multipolygons (fetch relation/ID/full and add the files):");
            for (long id : missing) sb.append(' ').append(id);
            warnings.add(sb.toString());
        }
        // buildings
        int firstBuilding = m.buildings.size();
        for (Way w : ways.values()) {
            checkCancel();
            if (!w.tags.containsKey("building") || t(w.tags, "building").equals("no")) continue;
            if (w.refs.length < 4 || w.refs[0] != w.refs[w.refs.length - 1]) continue;
            int[] p = project(idx(w.refs));
            if (p.length < 8 || !inside(p)) continue;
            addBuilding(m, w.tags, p);
        }
        // plain buildings: by the site they stand on, then the land use round them, then their size
        Grid sites = new Grid(siteRings), lands = new Grid(landRings);
        boolean[] siteHasBuilding = new boolean[siteRings.size()];
        for (int bi = firstBuilding; bi < m.buildings.size(); bi++) {
            ZcmMap.Building b = m.buildings.get(bi);
            int[] c = centroid(b.pts);
            int s = sites.find(c[0], c[1]);
            if (s >= 0) siteHasBuilding[s] = true;
            if (b.kind >= 0) {
                if (s >= 0 && b.name.length() == 0 && siteKinds.get(s) == b.kind) b.name = siteNames.get(s);
                continue;
            }
            double area = Math.abs(area(b.pts));
            if (s >= 0 && area >= 60) {
                b.kind = siteKinds.get(s);
                if (b.name.length() == 0) b.name = siteNames.get(s);
                continue;
            }
            int l = lands.find(c[0], c[1]);
            int lk = l >= 0 ? landKinds.get(l) : -1;
            if (lk == ZcmMap.A_COMMERCIAL) b.kind = area < 120 ? ZcmMap.K_HOUSE : ZcmMap.K_RETAIL;
            else if (lk == ZcmMap.A_INDUSTRIAL) b.kind = area > 600 ? ZcmMap.K_WAREHOUSE : ZcmMap.K_INDUSTRIAL;
            else if (lk == ZcmMap.A_MILITARY) b.kind = ZcmMap.K_MILITARY;
            else if (area < 30) b.kind = ZcmMap.K_OTHER;
            else if (area < 260) b.kind = ZcmMap.K_HOUSE;
            else if (lk == ZcmMap.A_RESIDENTIAL || b.levels >= 3) b.kind = ZcmMap.K_APARTMENTS;
            else b.kind = area > 2500 ? ZcmMap.K_WAREHOUSE : ZcmMap.K_COMMERCIAL;
        }
        // points of interest: the building they are in takes their kind, else they stand alone
        Grid bgrid = new Grid(buildingRings(m));
        for (Map.Entry<Long, Map<String, String>> e : nodeTags.entrySet()) {
            Map<String, String> tg = e.getValue();
            int ni = node(e.getKey());
            if (ni < 0) continue;
            int x = px(ni), y = py(ni);
            if (x < 0 || y < 0 || x >= sideM || y >= sideM) continue;
            String place = t(tg, "place");
            if (place.length() > 0 && tg.containsKey("name")) {
                int pk = place.equals("city") ? ZcmMap.P_CITY : place.equals("town") ? ZcmMap.P_TOWN : place.equals("village") ? ZcmMap.P_VILLAGE
                        : place.equals("suburb") || place.equals("quarter") || place.equals("neighbourhood") ? ZcmMap.P_SUBURB : place.equals("hamlet") ? ZcmMap.P_HAMLET : -1;
                if (pk >= 0) {
                    ZcmMap.Place p = new ZcmMap.Place();
                    p.kind = pk;
                    p.name = t(tg, "name");
                    p.x = x;
                    p.y = y;
                    try {
                        p.population = Integer.parseInt(t(tg, "population").replace(",", "").replace(" ", ""));
                    } catch (NumberFormatException ignored) {
                        p.population = 0;
                    }
                    m.places.add(p);
                }
            }
            int k = siteKind(tg);
            if (t(tg, "railway").equals("halt") && !t(tg, "train").equals("no")) k = ZcmMap.K_STATION;
            if (t(tg, "railway").equals("station") && (t(tg, "station").equals("subway") || t(tg, "station").equals("light_rail") && false)) k = -1;
            if (k < 0) continue;
            int b = bgrid.find(x, y);
            if (b >= 0) {
                ZcmMap.Building bb = m.buildings.get(b);
                bb.kind = k;
                if (tg.containsKey("name")) bb.name = t(tg, "name");
                continue;
            }
            ZcmMap.Poi p = new ZcmMap.Poi();
            p.kind = k;
            p.x = x;
            p.y = y;
            p.name = t(tg, "name");
            m.pois.add(p);
        }
        // sites with no building on them (a hospital mapped as its grounds only): a point of interest in the middle
        for (int s = 0; s < siteRings.size(); s++) {
            if (siteHasBuilding[s]) continue;
            int[] c = centroid(siteRings.get(s));
            if (c[0] < 0 || c[1] < 0 || c[0] >= sideM || c[1] >= sideM) continue;
            ZcmMap.Poi p = new ZcmMap.Poi();
            p.kind = siteKinds.get(s);
            p.x = c[0];
            p.y = c[1];
            p.name = siteNames.get(s);
            m.pois.add(p);
        }
        // the name: the biggest place
        ZcmMap.Place best = null;
        for (ZcmMap.Place p : m.places)
            if (p.kind <= ZcmMap.P_VILLAGE && (best == null || p.kind < best.kind || p.kind == best.kind && p.population > best.population)) best = p;
        m.name = name != null ? name : best != null ? best.name : "Real place";
        return m;
    }

    private static long idOf(long[] refs, int[] ni, int i) {
        // ni dropped missing nodes: walk refs to the i-th present one (refs are almost always all present)
        if (ni.length == refs.length) return refs[i];
        return Long.MIN_VALUE;
    }

    private void addArea(ZcmMap m, Map<String, String> tags, int[] p, List<int[]> siteRings, List<Integer> siteKinds, List<String> siteNames,
                         List<int[]> landRings, List<Integer> landKinds) {
        int ak = areaKind(tags);
        if (ak >= 0 && Math.abs(area(p)) >= (ak == ZcmMap.A_WATER ? 40 : 150)) {
            ZcmMap.Area a = new ZcmMap.Area();
            a.kind = ak;
            a.rings.add(simplify(p, null, ak == ZcmMap.A_WATER ? 1.5 : 3));
            m.areas.add(a);
            if (ak >= ZcmMap.A_RESIDENTIAL && ak <= ZcmMap.A_MILITARY) {
                landRings.add(p);
                landKinds.add(ak);
            }
        }
        int sk = siteKind(tags);
        if (sk >= 0) {
            siteRings.add(p);
            siteKinds.add(sk);
            siteNames.add(t(tags, "name"));
        }
    }

    private void addBuilding(ZcmMap m, Map<String, String> tags, int[] p) {
        ZcmMap.Building b = new ZcmMap.Building();
        b.kind = buildingKind(tags);
        b.name = t(tags, "name");
        int lv = 0;
        try {
            lv = (int) Math.round(Double.parseDouble(t(tags, "building:levels").replace(",", ".")));
        } catch (NumberFormatException e) {
            try {
                lv = (int) Math.round(Double.parseDouble(t(tags, "height").replace("m", "").trim()) / 3.0);
            } catch (NumberFormatException ignored) {
                lv = 0;
            }
        }
        b.levels = Math.max(0, Math.min(99, lv));
        b.pts = simplify(p, null, 0.75);
        if (b.pts.length < 6) return;
        m.buildings.add(b);
    }

    private boolean inside(int[] p) {
        int[] c = centroid(p);
        return c[0] >= 0 && c[1] >= 0 && c[0] < sideM && c[1] < sideM;
    }

    private static List<int[]> buildingRings(ZcmMap m) {
        List<int[]> l = new ArrayList<int[]>();
        for (ZcmMap.Building b : m.buildings) l.add(b.pts);
        return l;
    }

    /** Joins way pieces into closed rings by their end nodes (open chains left over are dropped). */
    static List<long[]> joinRings(List<long[]> parts) {
        List<long[]> out = new ArrayList<long[]>();
        List<long[]> open = new ArrayList<long[]>();
        for (long[] p : parts) {
            if (p.length < 2) continue;
            if (p[0] == p[p.length - 1]) out.add(p);
            else open.add(p);
        }
        while (!open.isEmpty()) {
            long[] cur = open.remove(0);
            boolean grew = true;
            while (cur[0] != cur[cur.length - 1] && grew) {
                grew = false;
                for (int i = 0; i < open.size(); i++) {
                    long[] o = open.get(i);
                    long[] j = null;
                    if (o[0] == cur[cur.length - 1]) j = cat(cur, o, false);
                    else if (o[o.length - 1] == cur[cur.length - 1]) j = cat(cur, o, true);
                    else if (o[o.length - 1] == cur[0]) j = cat(o, cur, false);
                    else if (o[0] == cur[0]) j = cat(rev(o), cur, false);
                    if (j != null) {
                        cur = j;
                        open.remove(i);
                        grew = true;
                        break;
                    }
                }
            }
            if (cur[0] == cur[cur.length - 1]) out.add(cur);
        }
        return out;
    }

    private static long[] rev(long[] a) {
        long[] r = new long[a.length];
        for (int i = 0; i < a.length; i++) r[i] = a[a.length - 1 - i];
        return r;
    }

    private static long[] cat(long[] a, long[] b, boolean reverseB) {
        if (reverseB) b = rev(b);
        long[] r = new long[a.length + b.length - 1];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 1, r, a.length, b.length - 1);
        return r;
    }

    // ------------------------------------------------------------------ geometry

    static double area(int[] p) {
        double s = 0;
        int n = p.length / 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            s += (double) p[i * 2] * p[j * 2 + 1] - (double) p[j * 2] * p[i * 2 + 1];
        }
        return s / 2;
    }

    static int[] centroid(int[] p) {
        long sx = 0, sy = 0;
        int n = p.length / 2;
        for (int i = 0; i < n; i++) {
            sx += p[i * 2];
            sy += p[i * 2 + 1];
        }
        return new int[]{(int) (sx / Math.max(1, n)), (int) (sy / Math.max(1, n))};
    }

    static boolean pointIn(int[] p, double x, double y) {
        boolean in = false;
        int n = p.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = p[i * 2], yi = p[i * 2 + 1], xj = p[j * 2], yj = p[j * 2 + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    /** Douglas-Peucker in meters; keep marks points that must stay (junctions). Closed rings stay closed. */
    static int[] simplify(int[] p, boolean[] keep, double tol) {
        int n = p.length / 2;
        if (n <= 2) return p;
        boolean[] k = new boolean[n];
        if (keep != null) System.arraycopy(keep, 0, k, 0, n);
        k[0] = k[n - 1] = true;
        int a = 0;
        for (int i = 1; i < n; i++)
            if (k[i]) {
                dp(p, a, i, tol, k);
                a = i;
            }
        int c = 0;
        for (boolean b : k) if (b) c++;
        int[] o = new int[c * 2];
        int j = 0;
        for (int i = 0; i < n; i++)
            if (k[i]) {
                o[j++] = p[i * 2];
                o[j++] = p[i * 2 + 1];
            }
        return o;
    }

    private static void dp(int[] p, int a, int b, double tol, boolean[] k) {
        if (b - a < 2) return;
        double ax = p[a * 2], ay = p[a * 2 + 1], bx = p[b * 2], by = p[b * 2 + 1];
        double dx = bx - ax, dy = by - ay, len = Math.sqrt(dx * dx + dy * dy);
        double best = -1;
        int bi = -1;
        for (int i = a + 1; i < b; i++) {
            double x = p[i * 2], y = p[i * 2 + 1], d;
            if (len < 1e-6) d = Math.hypot(x - ax, y - ay);
            else d = Math.abs((x - ax) * dy - (y - ay) * dx) / len;
            if (d > best) {
                best = d;
                bi = i;
            }
        }
        if (best > tol) {
            k[bi] = true;
            dp(p, a, bi, tol, k);
            dp(p, bi, b, tol, k);
        }
    }

    /** Polygons bucketed on a 100 m grid, to find the one a point is in. */
    static final class Grid {
        final List<int[]> polys;
        final Map<Long, List<Integer>> cells = new HashMap<Long, List<Integer>>();

        Grid(List<int[]> polys) {
            this.polys = polys;
            for (int i = 0; i < polys.size(); i++) {
                int[] p = polys.get(i);
                int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
                for (int k = 0; k < p.length; k += 2) {
                    x0 = Math.min(x0, p[k]);
                    x1 = Math.max(x1, p[k]);
                    y0 = Math.min(y0, p[k + 1]);
                    y1 = Math.max(y1, p[k + 1]);
                }
                for (int cy = fdiv(y0); cy <= fdiv(y1); cy++)
                    for (int cx = fdiv(x0); cx <= fdiv(x1); cx++) {
                        long key = (long) cx << 32 ^ (cy & 0xFFFFFFFFL);
                        List<Integer> l = cells.get(key);
                        if (l == null) cells.put(key, l = new ArrayList<Integer>());
                        l.add(i);
                    }
            }
        }

        static int fdiv(int v) {
            return v >= 0 ? v / 100 : -((-v + 99) / 100);
        }

        /** The smallest polygon holding the point, or -1. */
        int find(int x, int y) {
            List<Integer> l = cells.get((long) fdiv(x) << 32 ^ (fdiv(y) & 0xFFFFFFFFL));
            if (l == null) return -1;
            int best = -1;
            double ba = Double.MAX_VALUE;
            for (int i : l) {
                int[] p = polys.get(i);
                if (pointIn(p, x + 0.5, y + 0.5)) {
                    double a = Math.abs(area(p));
                    if (a < ba) {
                        ba = a;
                        best = i;
                    }
                }
            }
            return best;
        }
    }
}
