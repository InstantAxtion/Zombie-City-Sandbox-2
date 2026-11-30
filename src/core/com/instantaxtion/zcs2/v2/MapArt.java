package com.instantaxtion.zcs2.v2;

/**
 * Draws a town's map, flat: ground, green areas, water (smoothed from the grid), roads with a thin casing, railways
 * and buildings. Coordinates are the town's meters; the caller sets the scale. Only what overlaps the given box is
 * drawn (shapes are found by bucket).
 */
public final class MapArt {
    // the palette: muted ground, white streets, warm gray buildings, soft blue water
    // 2.3: a little warmer and clearer: greens and blues with more life, buildings that stand off the ground with a
    // soft shadow, and a shaded shore
    public static final int GROUND = 0xFFF0EDE5, PARK = 0xFFCDE5BD, FOREST = 0xFFBBD9A6, FARM = 0xFFF1ECD5,
            SAND = 0xFFF3E7C6, MARSH = 0xFFD2E4D1, PAVED = 0xFFE5E2DB, RESIDENTIAL = 0xFFEBE7DE, COMMERCIAL = 0xFFF0E3DA,
            INDUSTRIAL = 0xFFE6E3EA, WATER = 0xFF9DC9EA, WATER_EDGE = 0xFF7FB1D8, CASING = 0xFFD2CABC,
            BRIDGE_CASING = 0xFF8F887C, ROAD = 0xFFFFFFFF, MAJOR = 0xFFFFEDB8, MOTORWAY = 0xFFF9D08A, PATH = 0xFFD8D1C3,
            RAIL = 0xFF9A938A, BUILDING = 0xFFD8D0C3, BUILDING_EDGE = 0xFFB9B0A1, HOSPITAL = 0xFFEFC4C4,
            POLICE = 0xFFC0D3EF, SCHOOL = 0xFFEDDDAE, CHURCH = 0xFFDDCFE8, CIVIC = 0xFFDAD2EC, SHADOW = 0x2E3A2A18;

    private final Town t;
    /** What buildings show: their kind (0), their height (1), their class (2). */
    public static final int MODE_PLAIN = 0, MODE_HEIGHT = 1, MODE_CLASS = 2;
    public int mode;
    /** Our class colors: civic violet-blue, economy amber, support pink, hazard red. */
    public static final int[] GROUP_COLOR = {0xFFD8D0C3, 0xFF7B6CF6, 0xFFF2B233, 0xFFEC6FA9, 0xFFE0452F};
    private final int[] lineStamp, buildingStamp;
    private int stamp;
    private final float[] poly = new float[16];

    public MapArt(Town t) {
        this.t = t;
        lineStamp = new int[t.lines.size()];
        buildingStamp = new int[t.buildings.size()];
    }

    static int areaColor(int kind) {
        switch (kind) {
            case ZcmMap.A_PARK:
            case ZcmMap.A_GRASS: return PARK;
            case ZcmMap.A_FOREST: return FOREST;
            case ZcmMap.A_FARM: return FARM;
            case ZcmMap.A_SAND: return SAND;
            case ZcmMap.A_MARSH: return MARSH;
            case ZcmMap.A_PARKING:
            case ZcmMap.A_PLAZA:
            case ZcmMap.A_RAILYARD: return PAVED;
            case ZcmMap.A_RESIDENTIAL: return RESIDENTIAL;
            case ZcmMap.A_COMMERCIAL: return COMMERCIAL;
            case ZcmMap.A_INDUSTRIAL:
            case ZcmMap.A_MILITARY: return INDUSTRIAL;
            default: return 0;
        }
    }

    static int buildingColor(int kind) {
        switch (kind) {
            case ZcmMap.K_HOSPITAL: return HOSPITAL;
            case ZcmMap.K_POLICE:
            case ZcmMap.K_FIRE: return POLICE;
            case ZcmMap.K_SCHOOL: return SCHOOL;
            case ZcmMap.K_CHURCH: return CHURCH;
            case ZcmMap.K_TOWNHALL: return CIVIC;
            default: return BUILDING;
        }
    }

    /** Everything in the box (x0, y0)-(x1, y1), drawn at pxPerM pixels a meter. */
    public void draw(Gfx g, float x0, float y0, float x1, float y1, float pxPerM) {
        g.color(GROUND);
        g.fillRect(x0, y0, x1 - x0, y1 - y0);
        // areas, the big ones first (they're listed that way), the land-use tints under the green
        for (int pass = 0; pass < 2; pass++)
            for (Town.Shape a : t.areas) {
                if (a.x1 < x0 || a.y1 < y0 || a.x0 > x1 || a.y0 > y1) continue;
                boolean tint = a.kind == ZcmMap.A_RESIDENTIAL || a.kind == ZcmMap.A_COMMERCIAL || a.kind == ZcmMap.A_INDUSTRIAL
                        || a.kind == ZcmMap.A_MILITARY;
                if (tint != (pass == 0)) continue;
                int c = areaColor(a.kind);
                if (c == 0) continue;
                g.color(c);
                g.fillRings(a.xy, a.starts, a.rings);
            }
        float px = 1 / pxPerM;
        // the water: its edge color, then the water itself a little down and right of it, so the banks seem to
        // shade it on their sunny side
        float lap = Math.max(0.5f, 1.5f * px), off = Math.max(1.2f * px, 0.9f);
        g.color(WATER_EDGE);
        water(g, x0, y0, x1, y1, lap);
        g.save();
        g.translate(off, off * 1.3f);
        g.color(WATER);
        water(g, x0 - off, y0 - off * 1.3f, x1, y1, lap);
        g.restore();
        stamp++;
        int bx0 = clampB((int) (x0 / Town.BUCKET)), bx1 = clampB((int) (x1 / Town.BUCKET));
        int by0 = clampB((int) (y0 / Town.BUCKET)), by1 = clampB((int) (y1 / Town.BUCKET));
        // railways, paths, then roads: casings first, then fills, so crossings join cleanly
        for (int pass = 0; pass < 3; pass++) {
            for (int by = by0; by <= by1; by++)
                for (int bx = bx0; bx <= bx1; bx++)
                    for (int k : t.lineBuckets[by * t.bw + bx]) {
                        if (lineStamp[k] == stamp * 4 + pass) continue;
                        lineStamp[k] = stamp * 4 + pass;
                        line(g, t.lines.get(k), pass, px);
                    }
        }
        // soft shadows: each building's shape, offset down and right, under the buildings
        if (pxPerM >= 0.45f) {
            stamp++;
            float so = Math.max(1.6f, 1.4f * px);
            g.save();
            g.translate(so * 0.7f, so);
            g.color(SHADOW);
            for (int by = by0; by <= by1; by++)
                for (int bx = bx0; bx <= bx1; bx++)
                    for (int k : t.buildingBuckets[by * t.bw + bx]) {
                        if (buildingStamp[k] == stamp) continue;
                        buildingStamp[k] = stamp;
                        Town.Shape b = t.buildings.get(k);
                        if (b.x1 < x0 - so || b.y1 < y0 - so || b.x0 > x1 || b.y0 > y1) continue;
                        g.fillPoly(b.xy, b.xy.length / 2);
                    }
            g.restore();
        }
        stamp++;
        float edge = Math.max(0.35f, 0.8f * px);
        boolean outline = pxPerM >= 1.5f;
        for (int by = by0; by <= by1; by++)
            for (int bx = bx0; bx <= bx1; bx++)
                for (int k : t.buildingBuckets[by * t.bw + bx]) {
                    if (buildingStamp[k] == stamp) continue;
                    buildingStamp[k] = stamp;
                    Town.Shape b = t.buildings.get(k);
                    if (b.x1 < x0 || b.y1 < y0 || b.x0 > x1 || b.y0 > y1) continue;
                    int n = b.xy.length / 2;
                    int fill = fill(k, b);
                    if (outline) {
                        g.color(BUILDING_EDGE);
                        g.fillPoly(b.xy, n);
                        g.color(fill);
                        g.save();
                        float cx = (b.x0 + b.x1) / 2, cy = (b.y0 + b.y1) / 2;
                        float w = Math.max(1, b.x1 - b.x0), h = Math.max(1, b.y1 - b.y0);
                        float s = Math.max(0.5f, 1 - 2 * edge / Math.min(w, h));
                        g.translate(cx, cy);
                        g.scale(s);
                        g.translate(-cx, -cy);
                        g.fillPoly(b.xy, n);
                        g.restore();
                    } else {
                        g.color(fill);
                        g.fillPoly(b.xy, n);
                    }
                }
    }

    /** A building's fill in the current mode. */
    private int fill(int k, Town.Shape b) {
        if (mode == MODE_HEIGHT && k < t.bN) {
            // light sand for one floor, to deep teal for towers (30 m and up)
            float h = Math.min(1, Math.max(0, (t.bHeight[k] - 4) / 26f));
            return Ui.mix(0xFFE8E1C8, 0xFF0F5C6E, (float) Math.sqrt(h));
        }
        if (mode == MODE_CLASS && k < t.bN) {
            int c = t.bClass[k];
            return c == 0 ? 0xFFDDD8CF : GROUP_COLOR[Rules.CLASS_GROUP[c]];
        }
        return buildingColor(b.kind);
    }

    private int clampB(int v) {
        return Math.max(0, Math.min(t.bw - 1, v));
    }

    private void line(Gfx g, Town.Shape l, int pass, float px) {
        int n = l.xy.length / 2;
        int k = l.kind;
        boolean bridge = (l.flags & ZcmMap.F_BRIDGE) != 0;
        if ((l.flags & ZcmMap.F_TUNNEL) != 0) return;
        if (k == ZcmMap.L_RAIL) {
            if (pass != 0) return;
            g.color(RAIL);
            g.polyline(l.xy, n, Math.max(1.2f, 1.2f * px));
            return;
        }
        if (k == ZcmMap.L_RIVER || k == ZcmMap.L_CANAL || k == ZcmMap.L_STREAM) {
            if (pass != 0 || k != ZcmMap.L_STREAM) return; // rivers are in the grid's water
            g.color(WATER);
            g.polyline(l.xy, n, Math.max(1.5f, 1.2f * px));
            return;
        }
        if (k == ZcmMap.L_PATH) {
            if (pass != 0 || px > 2.5f) return; // footpaths only when they're big enough to see
            g.color(PATH);
            g.polyline(l.xy, n, Math.max(1.6f, 1.2f * px));
            return;
        }
        float w = Town.roadHalfWidth(k) * 2;
        float min = k <= ZcmMap.L_SECONDARY ? 2.6f : k == ZcmMap.L_SERVICE ? 1.2f : 1.8f;
        w = Math.max(w, min * px);
        if (pass == 1) {
            g.color(bridge ? BRIDGE_CASING : CASING);
            g.polyline(l.xy, n, w + Math.max(1.4f, 1.2f * px) * (bridge ? 2 : 1));
        } else if (pass == 2) {
            g.color(k == ZcmMap.L_MOTORWAY ? MOTORWAY : k <= ZcmMap.L_SECONDARY ? MAJOR : ROAD);
            g.polyline(l.xy, n, w);
        }
    }

    /**
     * Water from the grid: whole runs of water as rectangles, and the cells at its edge cut on the diagonal
     * (marching squares over the cells' centers), so a shore isn't a staircase.
     */
    private void water(Gfx g, float x0, float y0, float x1, float y1, float lap) {
        int W = t.W, H = t.H, C = Town.CELL;
        int cx0 = Math.max(-1, (int) (x0 / C) - 1), cx1 = Math.min(W - 1, (int) (x1 / C) + 1);
        int cy0 = Math.max(-1, (int) (y0 / C) - 1), cy1 = Math.min(H - 1, (int) (y1 / C) + 1);
        float h = C / 2f;
        for (int cy = cy0; cy <= cy1; cy++) {
            int run = -1;
            for (int cx = cx0; cx <= cx1 + 1; cx++) {
                // the square between the centers of cells (cx, cy), (cx+1, cy), (cx+1, cy+1), (cx, cy+1)
                int m = cx > cx1 ? 0 : corners(cx, cy);
                if (m == 15) {
                    if (run < 0) run = cx;
                    continue;
                }
                if (run >= 0) {
                    g.fillRect(run * C + h - lap / 2, cy * C + h - lap / 2, (cx - run) * C + lap, C + lap);
                    run = -1;
                }
                if (m == 0) continue;
                float ox = cx * C + h, oy = cy * C + h;
                int k = 0;
                // TL, top, TR, right, BR, bottom, BL, left
                boolean a = (m & 1) != 0, b = (m & 2) != 0, c = (m & 4) != 0, d = (m & 8) != 0;
                if (a) { poly[k++] = ox; poly[k++] = oy; }
                if (a != b) { poly[k++] = ox + h; poly[k++] = oy; }
                if (b) { poly[k++] = ox + C; poly[k++] = oy; }
                if (b != c) { poly[k++] = ox + C; poly[k++] = oy + h; }
                if (c) { poly[k++] = ox + C; poly[k++] = oy + C; }
                if (c != d) { poly[k++] = ox + h; poly[k++] = oy + C; }
                if (d) { poly[k++] = ox; poly[k++] = oy + C; }
                if (d != a) { poly[k++] = ox; poly[k++] = oy + h; }
                if (k >= 6) g.fillPoly(poly, k / 2);
            }
        }
    }

    /** Which corners of the square at (cx, cy) are water: 1 TL, 2 TR, 4 BR, 8 BL (off the map: as the nearest cell). */
    private int corners(int cx, int cy) {
        return (water(cx, cy) ? 1 : 0) | (water(cx + 1, cy) ? 2 : 0) | (water(cx + 1, cy + 1) ? 4 : 0) | (water(cx, cy + 1) ? 8 : 0);
    }

    private boolean water(int cx, int cy) {
        cx = Math.max(0, Math.min(t.W - 1, cx));
        cy = Math.max(0, Math.min(t.H - 1, cy));
        return t.cell[cy * t.W + cx] == Town.WATER;
    }
}
