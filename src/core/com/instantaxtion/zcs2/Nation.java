package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The coarse national layer of a real-scale country, built by NationGen: land cover and height on a 16-tile grid,
 * rivers, settlements with their district rasters and residents per sector, facilities and their national buildings,
 * large sites, the whole road graph (highways and every street of the lattice) and the railways.
 * Nothing here is per tile: tiles, blocks and ordinary buildings come later, chunk by chunk, from this data.
 */
public final class Nation {
    /** Map sides in tiles (a tile is 4 m): a state of 82 km, a country of 115 km, a large country of 147 km. */
    public static final int[] SIZES = {20480, 28672, 36864};
    public static final String[] SIZE_NAMES = {"State", "Country", "Large country"};
    /** Tiles per coarse cell side, per sector (and chunk) side, between streets, avenues and arterials. */
    public static final int CELL = 16, SECT = 64, STREET = 16, AVENUE = 64, ARTERIAL = 192;
    /** Tiles per km. */
    public static final float KM = 250f;

    // land cover, one byte per coarse cell
    public static final byte C_DEEP = 0, C_WATER = 1, C_SAND = 2, C_GRASS = 3, C_FOREST = 4, C_FARM = 5, C_ROCK = 6,
            C_URBAN = 7, C_PARK = 8, C_BASE = 9, C_AIRFIELD = 10;
    public static final String[] COVER_NAMES = {"Sea", "Water", "Sand", "Grass", "Forest", "Farmland", "Rock", "Built-up",
            "Park", "Base", "Airfield"};

    // district types, one byte per sector
    public static final byte D_NONE = 0, D_CORE = 1, D_DENSE = 2, D_MIXED = 3, D_SUBURB = 4, D_INDUSTRIAL = 5, D_PARK = 6,
            D_CAMPUS = 7, D_RURAL = 8;
    /** District types as content.ini names them ([landmark] districts). */
    public static final String[] DISTRICT_IDS = {"countryside", "core", "dense", "mixed", "suburb", "industrial", "park", "campus", "fringe"};
    public static final String[] DISTRICT_NAMES = {"Countryside", "Centre", "Dense", "Mixed", "Suburb", "Industrial",
            "Park", "Campus", "Fringe"};

    // sector summaries: shares 0..255 of each sector's 16 coarse cells (road: cells a road runs through)
    public static final int SUM_WATER = 0, SUM_DEEP = 1, SUM_FOREST = 2, SUM_ROCK = 3, SUM_ROAD = 4, SUM_FARM = 5, SUM_BUILT = 6, SUMS = 7;

    // site painting operations: mode, then the rectangle in tiles (inclusive), then the tiles
    public static final int OP_FILL = 0, OP_FRAME = 1, OP_OUTLINE = 2, OP_LAND = 3, OP_WATER = 4;
    public static final int OP_INTS = 8; // settlement, mode, x0, y0, x1, y1, tile, edge tile

    /** Height bytes: h = byte / HSCALE - H0 (sea level is h = 0). */
    public static final float H0 = 0.6f, HSCALE = 127.5f;

    public final int size, preset;
    /** The climate and ground (Data.B_TEMPERATE...), from the preset. */
    public final int biome;
    public final long seed;
    /** Coarse cells and sectors per side. */
    public final int cw, sw;
    public final byte[] cover, height;

    /** Per sector: the settlement (or site) it belongs to (-1 none), district type, density class (0-15), kept minor streets. */
    public final short[] secSettlement;
    public final byte[] district, density;
    /**
     * Per sector, which minor lattice streets are kept: bit i (0-2) the north-south street 16 * (i + 1) tiles from the
     * sector's west edge, bit 3 + i the east-west street 16 * (i + 1) tiles from its north edge. Avenues on the sector
     * edges are always there when a neighbouring sector is built.
     */
    public final byte[] lines;
    /**
     * Per sector, how its streets are laid: O_GRID keeps the straight lattice (downtown, dense, city districts,
     * industry, campuses and sectors with water or a big facility); the others bend it into curving streets, drop
     * some to make cul-de-sacs and bigger, irregular blocks, and fill along the streets rather than by blocks.
     */
    public final byte[] organic;
    public static final byte O_GRID = 0, O_SUBURB = 1, O_FRINGE = 2, O_OLD = 3, O_PARK = 4;
    /** Residents per sector, worked out once here: the authoritative count. */
    public final int[] residents;
    /** Sector summaries, sums[SUM_x][sector]. */
    public final byte[][] sums;

    /** Rivers as polylines in tiles (x0, y0, x1, y1, ...) with their widths in tiles. */
    public final List<float[]> rivers = new ArrayList<float[]>();
    public final List<Float> riverWidth = new ArrayList<Float>();

    public final List<Region.Settlement> settlements = new ArrayList<Region.Settlement>();
    /** Per settlement: its nuclei as (x, y, radius) triples in tiles; the first is the centre. */
    public final List<int[]> nuclei = new ArrayList<int[]>();
    /** Per settlement: the people the generator aimed for (residents in its sectors add up to exactly this). */
    public final List<Integer> targetPop = new ArrayList<Integer>();
    public final List<Region.Facility> facilities = new ArrayList<Region.Facility>();
    public final List<Region.State> states = new ArrayList<Region.State>();
    public int gridCount, waterCount, phoneCount;

    // national buildings (facilities and sites), structure of arrays like Region's; ids 0..bCount-1
    public int bCount;
    public int[] bx = new int[256], by = new int[256], bw = new int[256], bh = new int[256];
    public byte[] bkind = new byte[256], bfloors = new byte[256];
    public short[] bset = new short[256];
    public int[] bres = new int[256], broof = new int[256];

    /** Site painting operations, OP_INTS ints each. */
    public int[] siteOps = new int[256];
    public int siteOpCount;

    public final RoadGraph roads = new RoadGraph(), rails = new RoadGraph();
    /**
     * Ferries across open water: {the terminal junction on one shore, on the other, the settlement each serves (-1 for
     * none)}. The road graph has no edge across: hordes and cars don't cross, a ferry carries people on its schedule.
     */
    public final List<int[]> ferries = new ArrayList<int[]>();
    /** Per ferry: its way over the water (px points from the end of pier 0 to the end of pier 1, Sea.route: curved, never over land). */
    public final List<float[]> ferryRoutes = new ArrayList<float[]>();
    /** Marinas and fishing harbours: {x, y (px, at the water), settlement, berths}. */
    public final List<float[]> marinas = new ArrayList<float[]>();

    /** A named landmark (content.ini's [landmark]): its block (tiles), its main national building, or a bridge's edge. */
    public static final class Landmark {
        public String id, name, desc;
        public int settlement, building = -1, edge = -1;
        public int x0, y0, x1, y1;
        /** Its middle (px), where its label and icon stand. */
        public float x, y;
    }

    public final List<Landmark> landmarks = new ArrayList<Landmark>();

    /**
     * A transmission line: from a power station (or the substation of a town it already feeds) to the next town of its
     * grid, as a polyline in px with a pylon at each point. Each town is fed through the lines back to its station.
     */
    public static final class PowerLine {
        public int grid, plant, from = -1, to;
        /** The line before this one on the way from the station (-1: it starts at the station). */
        public int parent = -1;
        public float[] pts;
        /** Per point: 1 where the line crosses open water there (a cable under it, no pylon). */
        public byte[] wet;
    }

    public final List<PowerLine> powerLines = new ArrayList<PowerLine>();
    /** Per settlement: the line that brings its power in (-1 none: the station's own town, or no grid). */
    public int[] feedLine;

    /** The landmark whose block holds tile (tx, ty), or null (bridges have no block). */
    public Landmark landmarkAt(int tx, int ty) {
        for (Landmark l : landmarks)
            if (l.edge < 0 && tx >= l.x0 && tx <= l.x1 && ty >= l.y0 && ty <= l.y1) return l;
        return null;
    }

    /** The landmark national building b stands for (its main building or one of its others), or null. */
    public Landmark landmarkOf(int b) {
        if (b < 0 || b >= bCount) return null;
        return landmarkAt(bx[b] + bw[b] / 2, by[b] + bh[b] / 2);
    }

    /** True if a block (tiles, inclusive) overlaps a landmark's. */
    public boolean landmarkBlock(int x0, int y0, int x1, int y1) {
        for (Landmark l : landmarks)
            if (l.edge < 0 && l.x0 <= x1 && l.x1 >= x0 && l.y0 <= y1 && l.y1 >= y0) return true;
        return false;
    }
    public final List<Integer> entryNodes = new ArrayList<Integer>();
    public final List<Integer> railEntries = new ArrayList<Integer>();
    public String name;
    /** How long the build took, ms (not part of the checksum). */
    public long buildMs;

    public Nation(int size, int preset, long seed) {
        this.size = size;
        this.preset = preset;
        this.seed = seed;
        biome = Data.biome(preset);
        cw = size / CELL;
        sw = size / SECT;
        cover = new byte[cw * cw];
        height = new byte[cw * cw];
        int ns = sw * sw;
        secSettlement = new short[ns];
        Arrays.fill(secSettlement, (short) -1);
        district = new byte[ns];
        density = new byte[ns];
        lines = new byte[ns];
        organic = new byte[ns];
        residents = new int[ns];
        sums = new byte[SUMS][ns];
    }

    public int px() {
        return size * Tile.SIZE;
    }

    public Region.Settlement capital() {
        return settlements.get(0);
    }

    /** Land cover at tile (tx, ty); off the map counts as sea. */
    public int coverAt(int tx, int ty) {
        if (tx < 0 || ty < 0 || tx >= size || ty >= size) return C_DEEP;
        return cover[(ty / CELL) * cw + tx / CELL];
    }

    public static boolean wet(int cover) {
        return cover == C_DEEP || cover == C_WATER;
    }

    public float cellHeight(int c) {
        return (height[c] & 255) / HSCALE - H0;
    }

    /** Height at tile (tx, ty), bilinear between coarse cell centres (what tile-level terrain starts from). */
    public float heightAt(float tx, float ty) {
        float fx = tx / CELL - 0.5f, fy = ty / CELL - 0.5f;
        int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy);
        float ax = fx - x0, ay = fy - y0;
        float a = hc(x0, y0), b = hc(x0 + 1, y0), c = hc(x0, y0 + 1), d = hc(x0 + 1, y0 + 1);
        float top = a + (b - a) * ax, bot = c + (d - c) * ax;
        return top + (bot - top) * ay;
    }

    private float hc(int x, int y) {
        x = x < 0 ? 0 : x >= cw ? cw - 1 : x;
        y = y < 0 ? 0 : y >= cw ? cw - 1 : y;
        return cellHeight(y * cw + x);
    }

    public int sector(int tx, int ty) {
        return (ty / SECT) * sw + tx / SECT;
    }

    /** The depth (tiles) of a station building on a facility block w tiles wide: a long hall on the yard's north side. */
    public static int yardHall(int w) {
        return w >= 40 ? 9 : 6;
    }

    /**
     * A station's yard on its facility block {x0, y0, x1, y1} (tiles): {first tile x of the platforms, last, the row
     * of the first track, tracks, rows from one track to the next}. A city's central station (a whole sector) has
     * five tracks, a town's two; platforms lie between the tracks and along the first, under the station building.
     */
    public static int[] yard(int[] b) {
        int w = b[2] - b[0] + 1;
        boolean big = w >= 40;
        int tracks = big ? 5 : 2, gap = 4;
        int first = b[1] + 2 + yardHall(w) + 2;
        return new int[]{b[0] + 1, b[2] - 1, first, tracks, gap};
    }

    /** The sector's street style (O_GRID off the map). */
    public int organicAt(int s) {
        return s < 0 || s >= organic.length ? O_GRID : organic[s];
    }

    /**
     * The land a town's edge gives way to round sector s: the commonest open cover (farmland, grass, forest, sand)
     * among the coarse cells in a ring round it, or grass. What lies beyond a curving suburb's last houses.
     */
    public int outerCover(int s) {
        int sx = (s % sw) * 4, sy = (s / sw) * 4;
        int[] cnt = new int[11];
        for (int y = sy - 2; y < sy + 6; y++)
            for (int x = sx - 2; x < sx + 6; x++) {
                if (x >= sx && x < sx + 4 && y >= sy && y < sy + 4) continue;
                if (x < 0 || y < 0 || x >= cw || y >= cw) continue;
                int k = cover[y * cw + x];
                if (k == C_FARM || k == C_GRASS || k == C_FOREST || k == C_SAND) cnt[k]++;
            }
        int best = C_GRASS;
        for (int k : new int[]{C_FARM, C_FOREST, C_SAND}) if (cnt[k] > cnt[best]) best = k;
        return best;
    }

    /** True if the sector has streets (it belongs to a town, city or village, not to a site or the countryside). */
    public boolean built(int s) {
        return secSettlement[s] >= 0 && district[s] != D_NONE;
    }

    /** The half-width in tiles of the lattice street on line coordinate v (tiles): 3 on arterials, 2 on avenues, 1 on streets. */
    public static int lineHalf(int v) {
        return v % ARTERIAL == 0 ? 3 : v % AVENUE == 0 ? 2 : 1;
    }

    /** The offsets (0..64, tiles) of the north-south (vertical) or east-west lines bounding blocks in sector s. */
    public int[] lineOffsets(int s, boolean vertical) {
        int m = lines[s] >> (vertical ? 0 : 3);
        int n = 2 + Integer.bitCount(m & 7);
        int[] out = new int[n];
        int k = 0;
        out[k++] = 0;
        for (int i = 0; i < 3; i++) if ((m >> i & 1) != 0) out[k++] = STREET * (i + 1);
        out[k] = SECT;
        return out;
    }

    /** The blocks of sector s as {x0, y0, x1, y1} in tiles (inclusive), inside the streets round them. */
    public List<int[]> blocks(int s) {
        List<int[]> out = new ArrayList<int[]>();
        int X0 = (s % sw) * SECT, Y0 = (s / sw) * SECT;
        int[] xs = lineOffsets(s, true), ys = lineOffsets(s, false);
        for (int j = 0; j + 1 < ys.length; j++)
            for (int i = 0; i + 1 < xs.length; i++) out.add(block(X0, Y0, xs[i], xs[i + 1], ys[j], ys[j + 1]));
        return out;
    }

    static int[] block(int X0, int Y0, int xa, int xb, int ya, int yb) {
        return new int[]{X0 + xa + lineHalf(X0 + xa) + 1, Y0 + ya + lineHalf(Y0 + ya) + 1,
                X0 + xb - lineHalf(X0 + xb) - 1, Y0 + yb - lineHalf(Y0 + yb) - 1};
    }

    public int sum(int which, int s) {
        return sums[which][s] & 255;
    }

    public int totalResidents() {
        int t = 0;
        for (int r : residents) t += r;
        return t;
    }

    /** Each national building's door tile (y * size + x), worked out by NationGen; -1 where only the chunk knows. */
    public int[] bdoor;

    int addBuilding(int x, int y, int w, int h, int kind, int floors, int settlement, int res, int roof) {
        if (bCount == bx.length) {
            int n = bx.length * 2;
            bx = Arrays.copyOf(bx, n);
            by = Arrays.copyOf(by, n);
            bw = Arrays.copyOf(bw, n);
            bh = Arrays.copyOf(bh, n);
            bkind = Arrays.copyOf(bkind, n);
            bfloors = Arrays.copyOf(bfloors, n);
            bset = Arrays.copyOf(bset, n);
            bres = Arrays.copyOf(bres, n);
            broof = Arrays.copyOf(broof, n);
        }
        int i = bCount++;
        bx[i] = x;
        by[i] = y;
        bw[i] = w;
        bh[i] = h;
        bkind[i] = (byte) kind;
        bfloors[i] = (byte) Math.max(1, Math.min(60, floors));
        bset[i] = (short) settlement;
        bres[i] = res;
        broof[i] = roof;
        return i;
    }

    void op(int settlement, int mode, int x0, int y0, int x1, int y1, int tile, int edge) {
        if ((siteOpCount + 1) * OP_INTS > siteOps.length) siteOps = Arrays.copyOf(siteOps, siteOps.length * 2);
        int o = siteOpCount++ * OP_INTS;
        siteOps[o] = settlement;
        siteOps[o + 1] = mode;
        siteOps[o + 2] = Math.min(x0, x1);
        siteOps[o + 3] = Math.min(y0, y1);
        siteOps[o + 4] = Math.max(x0, x1);
        siteOps[o + 5] = Math.max(y0, y1);
        siteOps[o + 6] = tile;
        siteOps[o + 7] = edge;
    }

    /** A checksum of everything generated, for tests. */
    public long checksum() {
        long h = 1469598103934665603L;
        h = fnv(h, cover);
        h = fnv(h, height);
        h = fnv(h, district);
        h = fnv(h, density);
        h = fnv(h, lines);
        h = fnv(h, organic);
        h = (h ^ biome) * 1099511628211L;
        for (int r : residents) h = (h ^ r) * 1099511628211L;
        for (byte[] s : sums) h = fnv(h, s);
        RoadGraph[] gs = {roads, rails};
        for (RoadGraph g : gs) {
            for (int i = 0; i < g.nodeCount; i++) h = (h ^ Float.floatToIntBits(g.nx[i]) ^ ((long) Float.floatToIntBits(g.ny[i]) << 32)) * 1099511628211L;
            for (int e = 0; e < g.edgeCount; e++) h = (h ^ ((long) g.ea[e] << 32 | g.eb[e]) ^ g.ekind[e] ^ (g.ebridge[e] ? 77 : 0)) * 1099511628211L;
        }
        for (int[] f : ferries) h = (h ^ f[0] * 131L ^ f[1] * 7L) * 1099511628211L;
        for (PowerLine l : powerLines) for (float v : l.pts) h = (h ^ Float.floatToIntBits(v)) * 1099511628211L;
        for (Landmark l : landmarks) h = (h ^ l.x0 * 31L ^ l.y0 * 977L ^ l.building ^ l.edge * 13L ^ l.name.hashCode()) * 1099511628211L;
        for (Region.Settlement s : settlements) h = (h ^ s.cx * 31L ^ s.cy * 7919L ^ s.residents ^ s.hubNode * 131L) * 1099511628211L;
        for (Region.Facility f : facilities) h = (h ^ f.kind ^ Float.floatToIntBits(f.x) ^ (long) Float.floatToIntBits(f.y) << 20 ^ f.node) * 1099511628211L;
        for (int i = 0; i < bCount; i++) h = (h ^ bx[i] ^ (long) by[i] << 20 ^ bw[i] << 8 ^ bkind[i]) * 1099511628211L;
        for (int i = 0; i < siteOpCount * OP_INTS; i++) h = (h ^ siteOps[i]) * 1099511628211L;
        return h;
    }

    private static long fnv(long h, byte[] a) {
        for (byte b : a) h = (h ^ b) * 1099511628211L;
        return h;
    }

    /** Bytes held by the nation's arrays and graphs (the lists of settlements and facilities are a few KB more). */
    public long memoryBytes() {
        long b = cover.length + height.length;
        b += 2L * secSettlement.length + district.length + density.length + lines.length + organic.length + 4L * residents.length;
        for (byte[] s : sums) b += s.length;
        for (float[] r : rivers) b += 4L * r.length;
        b += 4L * 7 * bx.length + 2L * bx.length + 2L * bset.length + 4L * siteOps.length;
        b += roads.memoryBytes() + rails.memoryBytes();
        b += settlements.size() * 200L + facilities.size() * 200L;
        return b;
    }
}
