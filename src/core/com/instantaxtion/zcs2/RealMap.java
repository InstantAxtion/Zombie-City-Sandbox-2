package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * A map of a real place (made from OpenStreetMap data by the desktop tool OsmImport), in the game's own compact
 * format (".zcm"): the place already projected to the game's scale (a tile is 4 m), as vector features in metres from
 * the map's top-left corner. RealMapGen lays it out as a Region, the same way every time.
 *
 * <p>The file: "ZCM1", the format version, then a deflated stream of: the name, the attribution, the source and its
 * latitude/longitude box, the side in tiles, a string table, then areas (each a kind and its rings, filled even-odd),
 * lines (a kind, flags and points), buildings (a kind, levels, a name and a footprint), points of interest and places.
 * Points are varint deltas in metres. A map is known by the hash of its bytes (its id), which a game started on it
 * keeps as its seed: saves and replays find the map again by that id (see RealMaps).
 */
public final class RealMap {
    static final int MAGIC = 0x5A434D31; // "ZCM1"
    static final int VERSION = 1;
    /** The preset a game on a real map is recorded with (size = the map's side, seed = the map's id). */
    public static final int PRESET = 9000;
    public static final String OSM_CREDIT = "© OpenStreetMap contributors";
    /** Metres in a tile. */
    public static final int M_PER_TILE = 4;
    /** The largest side a real map may have, in tiles (16 km: today's maps' scale, not the streamed nation's). */
    public static final int MAX_SIDE = 4032;

    // area kinds (in the order they are laid down: later ones over earlier ones)
    public static final int A_FARM = 0, A_GRASS = 1, A_FOREST = 2, A_PARK = 3, A_RESIDENTIAL = 4, A_COMMERCIAL = 5,
            A_INDUSTRIAL = 6, A_MILITARY = 7, A_SAND = 8, A_MARSH = 9, A_PARKING = 10, A_PLAZA = 11, A_WATER = 12,
            A_RAILYARD = 13, A_KINDS = 14;
    // line kinds
    public static final int L_MOTORWAY = 0, L_PRIMARY = 1, L_SECONDARY = 2, L_TERTIARY = 3, L_STREET = 4, L_SERVICE = 5,
            L_PATH = 6, L_RAIL = 7, L_RIVER = 8, L_STREAM = 9, L_CANAL = 10, L_COAST = 11, L_KINDS = 12;
    public static final int F_BRIDGE = 1, F_TUNNEL = 2;
    // building kinds (what the place is, not how the game draws it: RealMapGen chooses that)
    public static final int K_HOUSE = 0, K_APARTMENTS = 1, K_COMMERCIAL = 2, K_RETAIL = 3, K_INDUSTRIAL = 4,
            K_HOSPITAL = 5, K_POLICE = 6, K_FIRE = 7, K_SCHOOL = 8, K_PRISON = 9, K_STADIUM = 10, K_MILITARY = 11,
            K_POWER = 12, K_CHURCH = 13, K_OFFICE = 14, K_FARM = 15, K_STATION = 16, K_TOWNHALL = 17, K_FUEL = 18,
            K_OTHER = 19, K_WAREHOUSE = 20, K_KINDS = 21;
    public static final String[] K_NAMES = {"residential", "apartments", "commercial", "retail", "industrial",
            "hospital", "police", "fire", "school", "prison", "stadium", "military", "power", "church", "office", "farm",
            "station", "townhall", "fuel", "other", "warehouse"};
    // place kinds
    public static final int P_CITY = 0, P_TOWN = 1, P_VILLAGE = 2, P_SUBURB = 3, P_HAMLET = 4;

    public static final class Area {
        public int kind;
        /** Rings, each x0,y0,x1,y1... in metres. */
        public final List<int[]> rings = new ArrayList<int[]>();
    }

    public static final class Line {
        public int kind, flags;
        public int[] pts;
    }

    public static final class Building {
        public int kind, levels;
        public String name = "";
        public int[] pts;
    }

    public static final class Poi {
        public int kind, x, y;
        public String name = "";
    }

    public static final class Place {
        public int kind, x, y, population;
        public String name = "";
    }

    public String name = "", attribution = OSM_CREDIT, source = "";
    public double minLat, minLon, maxLat, maxLon;
    /** The side, in tiles (a multiple of 64). */
    public int side;
    public final List<Area> areas = new ArrayList<Area>();
    public final List<Line> lines = new ArrayList<Line>();
    public final List<Building> buildings = new ArrayList<Building>();
    public final List<Poi> pois = new ArrayList<Poi>();
    public final List<Place> places = new ArrayList<Place>();
    /** The hash of the file's bytes (set by read and toBytes). */
    public long id;

    public float km() {
        return side * M_PER_TILE / 1000f;
    }

    // ------------------------------------------------------------------ writing

    public byte[] toBytes() throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        DataOutputStream h = new DataOutputStream(bo);
        h.writeInt(MAGIC);
        h.writeInt(VERSION);
        h.flush();
        Deflater def = new Deflater(9);
        DeflaterOutputStream dz = new DeflaterOutputStream(bo, def);
        DataOutputStream o = new DataOutputStream(dz);
        o.writeUTF(name);
        o.writeUTF(attribution);
        o.writeUTF(source);
        o.writeDouble(minLat);
        o.writeDouble(minLon);
        o.writeDouble(maxLat);
        o.writeDouble(maxLon);
        o.writeInt(side);
        // the string table (names)
        List<String> strings = new ArrayList<String>();
        java.util.HashMap<String, Integer> sidx = new java.util.HashMap<String, Integer>();
        strings.add("");
        sidx.put("", 0);
        for (Building b : buildings) intern(strings, sidx, b.name);
        for (Poi p : pois) intern(strings, sidx, p.name);
        for (Place p : places) intern(strings, sidx, p.name);
        varint(o, strings.size());
        for (String s : strings) o.writeUTF(s);
        varint(o, areas.size());
        for (Area a : areas) {
            o.writeByte(a.kind);
            varint(o, a.rings.size());
            for (int[] r : a.rings) points(o, r);
        }
        varint(o, lines.size());
        for (Line l : lines) {
            o.writeByte(l.kind);
            o.writeByte(l.flags);
            points(o, l.pts);
        }
        varint(o, buildings.size());
        for (Building b : buildings) {
            o.writeByte(b.kind);
            o.writeByte(b.levels);
            varint(o, sidx.get(b.name));
            points(o, b.pts);
        }
        varint(o, pois.size());
        for (Poi p : pois) {
            o.writeByte(p.kind);
            varint(o, sidx.get(p.name));
            varint(o, p.x);
            varint(o, p.y);
        }
        varint(o, places.size());
        for (Place p : places) {
            o.writeByte(p.kind);
            varint(o, sidx.get(p.name));
            varint(o, p.x);
            varint(o, p.y);
            varint(o, p.population);
        }
        o.flush();
        dz.finish();
        def.end();
        byte[] out = bo.toByteArray();
        id = hash(out);
        return out;
    }

    private static void intern(List<String> l, java.util.HashMap<String, Integer> m, String s) {
        if (!m.containsKey(s)) {
            m.put(s, l.size());
            l.add(s);
        }
    }

    private static void points(DataOutputStream o, int[] p) throws IOException {
        varint(o, p.length / 2);
        int px = 0, py = 0;
        for (int i = 0; i < p.length; i += 2) {
            zig(o, p[i] - px);
            zig(o, p[i + 1] - py);
            px = p[i];
            py = p[i + 1];
        }
    }

    private static void varint(DataOutputStream o, int v) throws IOException {
        while ((v & ~0x7F) != 0) {
            o.writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        o.writeByte(v);
    }

    private static void zig(DataOutputStream o, int v) throws IOException {
        varint(o, (v << 1) ^ (v >> 31));
    }

    // ------------------------------------------------------------------ reading

    /** Reads a map file; with headerOnly, only up to the side (the list in the menu needs no more). */
    public static RealMap read(byte[] data, boolean headerOnly) throws IOException {
        DataInputStream h = new DataInputStream(new ByteArrayInputStream(data));
        if (data.length < 8 || h.readInt() != MAGIC) throw new IOException("not a Zombie City map file (.zcm)");
        int ver = h.readInt();
        if (ver > VERSION) throw new IOException("this map file is from a newer version of the game");
        RealMap m = new RealMap();
        m.id = hash(data);
        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(data, 8, data.length - 8)), 1 << 15));
        m.name = in.readUTF();
        m.attribution = in.readUTF();
        m.source = in.readUTF();
        m.minLat = in.readDouble();
        m.minLon = in.readDouble();
        m.maxLat = in.readDouble();
        m.maxLon = in.readDouble();
        m.side = in.readInt();
        if (m.side < 64 || m.side > MAX_SIDE || m.side % 64 != 0) throw new IOException("the map's size (" + m.side + " tiles) isn't one the game can play");
        if (headerOnly) return m;
        int ns = count(in, 1 << 20);
        String[] strings = new String[ns];
        for (int i = 0; i < ns; i++) strings[i] = in.readUTF();
        int na = count(in, 1 << 20);
        for (int i = 0; i < na; i++) {
            Area a = new Area();
            a.kind = in.readUnsignedByte();
            int nr = count(in, 1 << 16);
            for (int k = 0; k < nr; k++) a.rings.add(points(in));
            if (a.kind < A_KINDS) m.areas.add(a);
        }
        int nl = count(in, 1 << 22);
        for (int i = 0; i < nl; i++) {
            Line l = new Line();
            l.kind = in.readUnsignedByte();
            l.flags = in.readUnsignedByte();
            l.pts = points(in);
            if (l.kind < L_KINDS) m.lines.add(l);
        }
        int nb = count(in, 1 << 22);
        for (int i = 0; i < nb; i++) {
            Building b = new Building();
            b.kind = in.readUnsignedByte();
            b.levels = in.readUnsignedByte();
            b.name = str(strings, in);
            b.pts = points(in);
            if (b.kind >= K_KINDS) b.kind = K_OTHER;
            m.buildings.add(b);
        }
        int np = count(in, 1 << 20);
        for (int i = 0; i < np; i++) {
            Poi p = new Poi();
            p.kind = in.readUnsignedByte();
            p.name = str(strings, in);
            p.x = uvarint(in);
            p.y = uvarint(in);
            if (p.kind < K_KINDS) m.pois.add(p);
        }
        int npl = count(in, 1 << 16);
        for (int i = 0; i < npl; i++) {
            Place p = new Place();
            p.kind = in.readUnsignedByte();
            p.name = str(strings, in);
            p.x = uvarint(in);
            p.y = uvarint(in);
            p.population = uvarint(in);
            m.places.add(p);
        }
        return m;
    }

    private static String str(String[] s, DataInputStream in) throws IOException {
        int i = uvarint(in);
        if (i < 0 || i >= s.length) throw new IOException("map file is damaged");
        return s[i];
    }

    private static int count(DataInputStream in, int max) throws IOException {
        int n = uvarint(in);
        if (n < 0 || n > max) throw new IOException("map file is damaged");
        return n;
    }

    private static int[] points(DataInputStream in) throws IOException {
        int n = count(in, 1 << 20);
        int[] p = new int[n * 2];
        int x = 0, y = 0;
        for (int i = 0; i < n; i++) {
            x += unzig(uvarint(in));
            y += unzig(uvarint(in));
            p[i * 2] = x;
            p[i * 2 + 1] = y;
        }
        return p;
    }

    private static int uvarint(DataInputStream in) throws IOException {
        int v = 0, s = 0;
        while (true) {
            int b = in.readUnsignedByte();
            v |= (b & 0x7F) << s;
            if ((b & 0x80) == 0) return v;
            s += 7;
            if (s > 28) throw new IOException("map file is damaged");
        }
    }

    private static int unzig(int v) {
        return (v >>> 1) ^ -(v & 1);
    }

    /** A map's id: FNV-1a over its bytes, never 0 or negative (so it reads as a seed in a challenge code). */
    public static long hash(byte[] d) {
        long h = 0xcbf29ce484222325L;
        for (byte b : d) {
            h ^= b & 0xFF;
            h *= 0x100000001b3L;
        }
        h &= Long.MAX_VALUE;
        return h == 0 ? 1 : h;
    }

    public static String hex(long id) {
        String s = Long.toHexString(id);
        while (s.length() < 16) s = "0" + s;
        return s;
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int k;
        while ((k = in.read(buf)) > 0) bo.write(buf, 0, k);
        in.close();
        return bo.toByteArray();
    }

    // ------------------------------------------------------------------ the library: the maps on this device

    /** A map the game can start a game on: bundled with the game (assets/maps) or imported (an app file). */
    public static final class Entry {
        public long id;
        public String name, file;
        public int side;
        public boolean bundled;
        /** The bytes, when they came from somewhere other than a file (tests). */
        byte[] data;

        public String label() {
            return name + " " + String.format(java.util.Locale.US, "%.1f km", side * M_PER_TILE / 1000f);
        }
    }

    /** Where imported maps are kept among the app's files: map_<id>.zcm. */
    public static String fileFor(long id) {
        return "map_" + hex(id) + ".zcm";
    }

    private static final List<Entry> library = new ArrayList<Entry>();
    private static Platform platform;
    /** The last map read in full (a game's map is read again for each save loaded and each replay seek). */
    private static RealMap cached;

    /** Lists the maps bundled (assets/maps/index.txt) and imported (map_*.zcm) on this device. */
    public static synchronized void scan(Platform pf) {
        platform = pf;
        List<Entry> keep = new ArrayList<Entry>();
        for (Entry e : library) if (e.data != null) keep.add(e);
        library.clear();
        try {
            InputStream idx = pf.openAsset("maps/index.txt");
            String[] names = new String(readAll(idx), "UTF-8").split("\n");
            for (String n : names) {
                n = n.trim();
                if (n.length() == 0 || n.startsWith("#")) continue;
                try {
                    Entry e = entry(readAll(pf.openAsset("maps/" + n)), "maps/" + n, true);
                    add(e);
                } catch (IOException ignored) {
                    // a bundled map that doesn't read is left out
                }
            }
        } catch (IOException ignored) {
            // no bundled maps
        }
        String[] files = pf.list();
        java.util.Arrays.sort(files);
        for (String f : files) {
            if (!f.startsWith("map_") || !f.endsWith(".zcm")) continue;
            try {
                add(entry(readAll(pf.openRead(f)), f, false));
            } catch (IOException ignored) {
                // a damaged file is skipped
            }
        }
        for (Entry e : keep) add(e);
    }

    private static Entry entry(byte[] data, String file, boolean bundled) throws IOException {
        RealMap h = read(data, true);
        Entry e = new Entry();
        e.id = h.id;
        e.name = h.name;
        e.side = h.side;
        e.file = file;
        e.bundled = bundled;
        return e;
    }

    private static void add(Entry e) {
        for (Entry o : library) if (o.id == e.id) return;
        library.add(e);
        Collections.sort(library, new Comparator<Entry>() {
            public int compare(Entry a, Entry b) {
                if (a.bundled != b.bundled) return a.bundled ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    /** Adds a map by its bytes (tests, and a map just imported); returns its entry. */
    public static synchronized Entry register(byte[] data) throws IOException {
        Entry e = entry(data, null, false);
        e.data = data;
        for (Entry o : library) if (o.id == e.id) return o;
        add(e);
        return e;
    }

    public static synchronized List<Entry> list() {
        return new ArrayList<Entry>(library);
    }

    public static synchronized Entry find(long id) {
        for (Entry e : library) if (e.id == id) return e;
        return null;
    }

    /** The map with this id, read in full; IOException if this device doesn't have it. */
    public static synchronized RealMap load(long id) throws IOException {
        if (cached != null && cached.id == id) return cached;
        Entry e = find(id);
        if (e == null) throw new IOException("this game is on a real-place map that isn't on this device (map " + hex(id) + "): import its .zcm file again from Settings");
        byte[] data = e.data;
        if (data == null) data = readAll(e.bundled ? platform.openAsset(e.file) : platform.openRead(e.file));
        RealMap m = read(data, false);
        if (m.id != id) throw new IOException("the map file " + e.file + " has changed since the game began");
        cached = m;
        return m;
    }

    /** The menu's name for a game's map: "Whitby" (a real place), or null if the preset isn't a real map's. */
    public static String nameOf(int preset, long seed) {
        if (preset != PRESET) return null;
        Entry e = find(seed);
        return e == null ? "Real place (missing)" : e.name;
    }
}
