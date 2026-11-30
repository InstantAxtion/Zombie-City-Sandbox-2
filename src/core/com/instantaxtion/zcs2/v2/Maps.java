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

    /** Places downloaded on this phone (listed in the index file). */
    private static void scanPlaces(Platform pf) {
        if (!pf.exists(Places.INDEX)) return;
        String[] names;
        try {
            names = new String(SaveIO.read(pf, Places.INDEX), "UTF-8").split("\n");
        } catch (IOException e) {
            return;
        }
        for (String n : names) {
            n = n.trim();
            if (n.length() == 0) continue;
            try {
                ZcmMap h = ZcmMap.read(SaveIO.read(pf, n), true);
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
        InputStream in = e.local ? platform.openRead(e.file) : platform.openAsset(e.file);
        ZcmMap m = ZcmMap.read(ZcmMap.readAll(in), false);
        cached = m;
        return m;
    }
}
