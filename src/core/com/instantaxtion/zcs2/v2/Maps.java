package com.instantaxtion.zcs2.v2;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The real towns on this device: the ones bundled with the game (assets/maps, listed in index.txt). A map is known
 * by its id (the hash of its file), which saves keep. A generated town has no file: it's made again from its seed.
 */
public final class Maps {
    private Maps() {
    }

    public static final class Entry {
        public long id;
        public String name, file;
        public int sideM;
        /** Where it is, for the town picker ("Connecticut, USA"). */
        public String region = "";
        /** Where it is on the world map (the middle of its map's box), or 0, 0 if its map doesn't say. */
        public double lat, lon;
        /** Downloaded (in the app's files) rather than bundled. */
        public boolean local;
    }

    private static final List<Entry> library = new ArrayList<Entry>();
    private static Platform platform;
    private static ZcmMap cached;

    /** Where each bundled town is (the map files only hold a name). */
    private static String regionOf(String name) {
        if (name.startsWith("Mystic")) return "Connecticut, USA";
        if (name.startsWith("Kinsale")) return "County Cork, Ireland";
        if (name.startsWith("Lindau")) return "Bavaria, Germany";
        return "";
    }

    public static synchronized void scan(Platform pf) {
        platform = pf;
        library.clear();
        try {
            String[] names = new String(ZcmMap.readAll(pf.openAsset("maps/index.txt")), "UTF-8").split("\n");
            for (String n : names) {
                n = n.trim();
                if (n.length() == 0 || n.startsWith("#")) continue;
                try {
                    ZcmMap h = ZcmMap.read(ZcmMap.readAll(pf.openAsset("maps/" + n)), true);
                    Entry e = new Entry();
                    e.id = h.id;
                    e.name = h.name;
                    e.file = "maps/" + n;
                    e.sideM = h.side * ZcmMap.M_PER_TILE;
                    e.region = regionOf(h.name);
                    e.lat = (h.minLat + h.maxLat) / 2;
                    e.lon = (h.minLon + h.maxLon) / 2;
                    library.add(e);
                } catch (IOException ignored) {
                    // a bundled map that doesn't read is left out
                }
            }
        } catch (IOException ignored) {
            // no bundled maps
        }
        scanPlaces(pf);
    }

    /**
     * The list of downloaded places: the lines of the index file and of its backup (places are only ever added, so
     * a damaged or lost index loses none of them).
     */
    static String placeIndex(Platform pf) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<String>();
        for (String f : new String[]{Places.INDEX, Places.INDEX + SaveIO.BAK}) {
            if (!pf.exists(f)) continue;
            try {
                for (String n : new String(SaveIO.read(pf, f), "UTF-8").split("\n")) {
                    n = n.trim();
                    if (n.matches("(" + Places.DIR + ")?place-[0-9a-f]{16}\\.zcm")) names.add(n);
                }
            } catch (IOException ignored) {
                // the other copy may do
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String n : names) sb.append(n).append('\n');
        return sb.toString();
    }

    /** A downloaded place's id, from its file name (the hash of its bytes), or -1. */
    static long idOfFile(String n) {
        int k = n.lastIndexOf("place-");
        if (k < 0 || !n.endsWith(".zcm") || n.length() - k != 26) return -1;
        try {
            return Long.parseLong(n.substring(k + 6, k + 22), 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The first bytes of a file (enough for a map's header), or of its backup if the file's don't read. */
    private static ZcmMap header(Platform pf, String n) throws IOException {
        IOException err = null;
        for (String f : new String[]{n, n + SaveIO.BAK}) {
            if (!pf.exists(f)) continue;
            InputStream in = null;
            try {
                in = pf.openRead(f);
                byte[] b = new byte[8192];
                int got = 0, k;
                while (got < b.length && (k = in.read(b, got, b.length - got)) > 0) got += k;
                return ZcmMap.read(java.util.Arrays.copyOf(b, got), true);
            } catch (IOException e) {
                err = e;
            } finally {
                if (in != null) in.close();
            }
        }
        throw err != null ? err : new IOException("missing: " + n);
    }

    /**
     * Places downloaded on this phone (listed in the index file). Cheap: only each file's first bytes are read (its
     * id is in its name); the whole file is read and checked when it's played. Places kept by 3.0 in the files'
     * top folder are moved into places/ (which the backup takes).
     */
    private static void scanPlaces(Platform pf) {
        String[] names = placeIndex(pf).split("\n");
        boolean moved = false;
        StringBuilder index = new StringBuilder();
        for (String n : names) {
            n = n.trim();
            if (n.length() == 0) continue;
            if (!n.startsWith(Places.DIR)) {
                String to = Places.DIR + n;
                if (pf.exists(to) || pf.exists(n) && pf.rename(n, to)) {
                    n = to;
                    moved = true;
                }
            }
            index.append(n).append('\n');
            try {
                ZcmMap h = header(pf, n);
                long id = idOfFile(n);
                if (id >= 0) h.id = id;
                if (find(h.id) != null) continue;
                Entry e = new Entry();
                e.id = h.id;
                e.name = h.name;
                e.file = n;
                e.local = true;
                e.sideM = h.side * ZcmMap.M_PER_TILE;
                e.lat = (h.minLat + h.maxLat) / 2;
                e.lon = (h.minLon + h.maxLon) / 2;
                e.region = String.format(java.util.Locale.US, "%.3f, %.3f", e.lat, e.lon);
                library.add(e);
            } catch (IOException ignored) {
                // a damaged download is left out
            }
        }
        if (moved) {
            try {
                SaveIO.write(pf, Places.INDEX, index.toString().getBytes("UTF-8"));
            } catch (IOException ignored) {
                // moved again next time
            }
        }
    }

    /** Forgets the platform (the app's activity is going away); the next scan sets it again. */
    public static synchronized void release() {
        platform = null;
        cached = null;
    }

    public static synchronized List<Entry> list() {
        return new ArrayList<Entry>(library);
    }

    public static synchronized Entry find(long id) {
        for (Entry e : library) if (e.id == id) return e;
        return null;
    }

    /** The first bundled map whose name starts with this (missions name their town). */
    public static synchronized Entry byName(String name) {
        for (Entry e : library) if (e.name.startsWith(name)) return e;
        return null;
    }

    /** The map with this id, read in full; IOException if this device doesn't have it. */
    public static synchronized ZcmMap load(long id) throws IOException {
        if (cached != null && cached.id == id) return cached;
        Entry e = find(id);
        if (e == null) throw new IOException("This game is on a town that isn't on this device (map " + ZcmMap.hex(id) + ").");
        if (platform == null) throw new IOException("The game's files aren't open.");
        final long want = id;
        byte[] data = e.local ? SaveIO.readGood(platform, e.file, new SaveIO.Check() {
            public void check(byte[] d) throws IOException {
                if (ZcmMap.hash(d) != want) throw new IOException("This town's map file is damaged: fetch the place again.");
            }
        }) : ZcmMap.readAll(platform.openAsset(e.file));
        ZcmMap m = ZcmMap.read(data, false);
        cached = m;
        return m;
    }
}
