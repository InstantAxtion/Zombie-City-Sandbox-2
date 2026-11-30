package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The play area: a square crop of a map (real or generated), laid out once as a grid of 4 m cells that the
 * simulation moves on, plus the map's shapes in the crop's own meters for drawing. Made the same way every time from
 * the same map and crop, so a save only names them.
 */
public final class Town {
    public static final int CELL = 4;
    /** Cell kinds. BUILDING and WATER are solid. */
    public static final byte GROUND = 0, ROAD = 1, PATH = 2, PARK = 3, BUILDING = 4, WATER = 5;

    public final String name, attribution;
    public final boolean real;
    /** The map's id (a real map) or the generated town's seed. */
    public final long mapId;
    public final int W, H;
    /** The crop's top-left corner in the map's meters. */
    public final int originX, originY;
    public final byte[] cell;

    // ---- exits: where roads leave the area
    public final List<Exit> exits = new ArrayList<Exit>();
    /** 1 on exit cells. */
    public final byte[] exitCell;
    /** 1 on open cells from which an exit can be reached on foot. */
    public final byte[] reach;

    public static final class Exit {
        public float x, y;
        /** Which edge: 0 north, 1 east, 2 south, 3 west. */
        public int edge;
        public int[] cells;
    }

    // ---- homes: where people are when the outbreak starts
    public int[] homeCell = new int[0];
    public float[] homeWeight = new float[0];

    // ---- shapes for drawing, in the crop's meters
    public static final class Shape {
        public int kind, flags, levels;
        public float[] xy;
        /** Ring starts (point indices), for areas; null for lines and buildings. */
        public int[] starts;
        public int rings;
        public float x0, y0, x1, y1;
        public String name = "";
    }

    public final List<Shape> areas = new ArrayList<Shape>();
    public final List<Shape> lines = new ArrayList<Shape>();
    public final List<Shape> buildings = new ArrayList<Shape>();
    public final List<ZcmMap.Place> places = new ArrayList<ZcmMap.Place>();
    /** Lines and buildings by 128 m bucket, for drawing only what's on screen. */
    public static final int BUCKET = 128;
    public int bw, bh;
    public int[][] lineBuckets, buildingBuckets;

    public float sizeM() {
        return W * CELL;
    }

    public boolean solid(int i) {
        byte c = cell[i];
        return c == BUILDING || c == WATER;
    }

    public boolean solidAt(float x, float y) {
        if (x < 0 || y < 0) return true;
        int cx = (int) (x / CELL), cy = (int) (y / CELL);
        if (cx >= W || cy >= H) return true;
        return solid(cy * W + cx);
    }

    public int cellAt(float x, float y) {
        int cx = Math.max(0, Math.min(W - 1, (int) (x / CELL))), cy = Math.max(0, Math.min(H - 1, (int) (y / CELL)));
        return cy * W + cx;
    }

    // ------------------------------------------------------------------ building

    /**
     * Lays out the square of side areaM centered on (centerX, centerY) in the map's meters (clamped into the map);
     * a center below zero means the map's main place.
     */
    public static Town build(ZcmMap m, boolean real, float centerX, float centerY, int areaM) {
        return new Town(m, real, centerX, centerY, areaM);
    }

    private Town(ZcmMap m, boolean real, float centerX, float centerY, int areaM) {
        this.name = m.name;
        this.attribution = real ? ZcmMap.OSM_CREDIT : "";
        this.real = real;
        this.mapId = m.id;
        int S = m.side, mapM = S * CELL;
        if (centerX < 0) {
            float[] c = mainPlace(m);
            centerX = c[0];
            centerY = c[1];
        }
        int side = Math.max(64, Math.min(S, areaM / CELL));
        W = H = side;
        int ox = Math.round(centerX / CELL - side / 2f), oy = Math.round(centerY / CELL - side / 2f);
        ox = Math.max(0, Math.min(S - side, ox));
        oy = Math.max(0, Math.min(S - side, oy));
        originX = ox * CELL;
        originY = oy * CELL;

        byte[] full = new byte[S * S];
        Raster r = new Raster(full, S);
        // water and green areas
        for (ZcmMap.Area a : m.areas) {
            if (a.kind == ZcmMap.A_WATER) r.fill(a.rings, WATER, -1);
            else if (a.kind == ZcmMap.A_PARK || a.kind == ZcmMap.A_FOREST || a.kind == ZcmMap.A_GRASS) r.fill(a.rings, PARK, GROUND);
        }
        sea(m, full, S);
        for (ZcmMap.Line l : m.lines) {
            if ((l.flags & ZcmMap.F_TUNNEL) != 0) continue;
            float rad = l.kind == ZcmMap.L_RIVER ? 6 : l.kind == ZcmMap.L_CANAL ? 4 : -1;
            if (rad > 0) r.stroke(l.pts, rad, WATER, -1);
        }
        // roads cut through everything (a bridge over water, a street a footprint overlaps)
        for (ZcmMap.Line l : m.lines) {
            if ((l.flags & ZcmMap.F_TUNNEL) != 0) continue;
            float rad = roadHalfWidth(l.kind);
            if (l.kind <= ZcmMap.L_SERVICE) r.stroke(l.pts, Math.max(2.2f, rad), ROAD, -1);
        }
        for (ZcmMap.Building b : m.buildings) r.fillRing(b.pts, BUILDING, -2);
        for (ZcmMap.Line l : m.lines) {
            if (l.kind != ZcmMap.L_PATH || (l.flags & ZcmMap.F_TUNNEL) != 0) continue;
            r.stroke(l.pts, 1.6f, PATH, (l.flags & ZcmMap.F_BRIDGE) != 0 ? -3 : -4);
        }
        cell = new byte[W * H];
        for (int y = 0; y < H; y++) System.arraycopy(full, (oy + y) * S + ox, cell, y * W, W);
        exitCell = new byte[W * H];
        findExits();
        reach = new byte[W * H];
        int[] q = new int[W * H];
        int tail = 0;
        for (Exit e : exits)
            for (int c : e.cells)
                if (reach[c] == 0) {
                    reach[c] = 1;
                    q[tail++] = c;
                }
        for (int head = 0; head < tail; head++) {
            int i = q[head], x = i % W, y = i / W;
            for (int d = 0; d < 4; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
                int n = ny * W + nx;
                if (reach[n] == 0 && !solid(n)) {
                    reach[n] = 1;
                    q[tail++] = n;
                }
            }
        }
        shapes(m);
        homes(m);
    }

    public static float roadHalfWidth(int kind) {
        switch (kind) {
            case ZcmMap.L_MOTORWAY: return 9;
            case ZcmMap.L_PRIMARY: return 6.5f;
            case ZcmMap.L_SECONDARY: return 5.5f;
            case ZcmMap.L_TERTIARY: return 4.8f;
            case ZcmMap.L_STREET: return 3.8f;
            case ZcmMap.L_SERVICE: return 2.6f;
            case ZcmMap.L_PATH: return 1.2f;
            default: return 0;
        }
    }

    /** The map's main town or city (its biggest), or the map's middle. */
    static float[] mainPlace(ZcmMap m) {
        ZcmMap.Place best = null;
        for (ZcmMap.Place p : m.places) {
            if (p.kind != ZcmMap.P_CITY && p.kind != ZcmMap.P_TOWN) continue;
            if (best == null || p.population > best.population) best = p;
        }
        if (best != null) return new float[]{best.x, best.y};
        return new float[]{m.side * CELL / 2f, m.side * CELL / 2f};
    }

    /** Fills cells by even-odd polygon and by stroked lines. */
    static final class Raster {
        final byte[] t;
        final int S;
        float[] xs = new float[64];

        Raster(byte[] t, int S) {
            this.t = t;
            this.S = S;
        }

        /**
         * Sets a cell to v if it's allowed: only = -1 anything; only >= 0 only cells of that kind; -2 cells that
         * aren't road or water; -3 any but building; -4 ground or park.
         */
        void set(int i, byte v, int only) {
            byte c = t[i];
            if (only == -1 || (only >= 0 && c == only) || (only == -2 && c != ROAD && c != WATER)
                    || (only == -3 && c != BUILDING) || (only == -4 && (c == GROUND || c == PARK))) t[i] = v;
        }

        void fill(List<int[]> rings, byte v, int only) {
            int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            for (int[] ring : rings)
                for (int k = 1; k < ring.length; k += 2) {
                    minY = Math.min(minY, ring[k]);
                    maxY = Math.max(maxY, ring[k]);
                }
            int cy0 = Math.max(0, minY / CELL), cy1 = Math.min(S - 1, maxY / CELL);
            for (int cy = cy0; cy <= cy1; cy++) {
                float ym = (cy + 0.5f) * CELL;
                int n = 0;
                for (int[] ring : rings) {
                    int pn = ring.length / 2;
                    for (int k = 0; k < pn; k++) {
                        int k2 = (k + 1) % pn;
                        float ax = ring[k * 2], ay = ring[k * 2 + 1], bx = ring[k2 * 2], by = ring[k2 * 2 + 1];
                        if ((ay <= ym && by > ym) || (by <= ym && ay > ym)) {
                            if (n == xs.length) xs = Arrays.copyOf(xs, n * 2);
                            xs[n++] = ax + (ym - ay) / (by - ay) * (bx - ax);
                        }
                    }
                }
                if (n < 2) continue;
                Arrays.sort(xs, 0, n);
                for (int k = 0; k + 1 < n; k += 2) {
                    int x0 = Math.max(0, (int) Math.ceil(xs[k] / CELL - 0.5f)), x1 = Math.min(S - 1, (int) Math.floor(xs[k + 1] / CELL - 0.5f));
                    for (int cx = x0; cx <= x1; cx++) set(cy * S + cx, v, only);
                }
            }
        }

        private final List<int[]> one = new ArrayList<int[]>(1);

        void fillRing(int[] ring, byte v, int only) {
            one.clear();
            one.add(ring);
            fill(one, v, only);
        }

        void stroke(int[] pts, float rad, byte v, int only) {
            for (int k = 0; k + 3 < pts.length; k += 2) {
                float ax = pts[k], ay = pts[k + 1], bx = pts[k + 2], by = pts[k + 3];
                int x0 = Math.max(0, (int) ((Math.min(ax, bx) - rad) / CELL)), x1 = Math.min(S - 1, (int) ((Math.max(ax, bx) + rad) / CELL));
                int y0 = Math.max(0, (int) ((Math.min(ay, by) - rad) / CELL)), y1 = Math.min(S - 1, (int) ((Math.max(ay, by) + rad) / CELL));
                float dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
                float r2 = (rad + 0.3f) * (rad + 0.3f);
                for (int cy = y0; cy <= y1; cy++)
                    for (int cx = x0; cx <= x1; cx++) {
                        float px = (cx + 0.5f) * CELL, py = (cy + 0.5f) * CELL;
                        float t = len2 == 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / len2;
                        t = t < 0 ? 0 : t > 1 ? 1 : t;
                        float qx = ax + dx * t - px, qy = ay + dy * t - py;
                        if (qx * qx + qy * qy <= r2) set(cy * S + cx, v, only);
                    }
            }
        }
    }

    /**
     * The sea. OSM's coastline runs with the land on its left. The line is drawn as a wall cutting the ground into
     * pieces; each piece is sea or land by a vote of points just right (sea) and left (land) of the line, so a narrow
     * harbor or a few backwards ways don't flood the town. A coast that would make nearly everything sea is ignored.
     */
    private static void sea(ZcmMap m, byte[] t, int S) {
        boolean[] wall = new boolean[S * S];
        boolean any = false;
        List<int[]> votes = new ArrayList<int[]>();
        for (ZcmMap.Line l : m.lines) {
            if (l.kind != ZcmMap.L_COAST) continue;
            any = true;
            int[] p = l.pts;
            for (int k = 0; k + 3 < p.length; k += 2) {
                // the wall: cells along the segment
                float ax = p[k], ay = p[k + 1], bx = p[k + 2], by = p[k + 3];
                float dx = bx - ax, dy = by - ay, len = (float) Math.sqrt(dx * dx + dy * dy);
                int steps = Math.max(1, (int) (len / 1.5f));
                for (int s = 0; s <= steps; s++) {
                    int cx = (int) ((ax + dx * s / steps) / CELL), cy = (int) ((ay + dy * s / steps) / CELL);
                    if (cx >= 0 && cy >= 0 && cx < S && cy < S) wall[cy * S + cx] = true;
                }
                if (len < 4) continue;
                for (int side = -1; side <= 1; side += 2) {
                    float sx = (ax + bx) / 2 - dy / len * 5.5f * side, sy = (ay + by) / 2 + dx / len * 5.5f * side;
                    votes.add(new int[]{(int) Math.floor(sx / CELL), (int) Math.floor(sy / CELL), side});
                }
            }
        }
        if (!any) return;
        int[] comp = new int[S * S];
        Arrays.fill(comp, -1);
        int[] q = new int[S * S];
        int nc = 0;
        for (int st = 0; st < S * S; st++) {
            if (wall[st] || comp[st] >= 0) continue;
            int head = 0, tail = 0;
            comp[st] = nc;
            q[tail++] = st;
            while (head < tail) {
                int i = q[head++], x = i % S, y = i / S;
                if (x > 0 && !wall[i - 1] && comp[i - 1] < 0) { comp[i - 1] = nc; q[tail++] = i - 1; }
                if (x < S - 1 && !wall[i + 1] && comp[i + 1] < 0) { comp[i + 1] = nc; q[tail++] = i + 1; }
                if (y > 0 && !wall[i - S] && comp[i - S] < 0) { comp[i - S] = nc; q[tail++] = i - S; }
                if (y < S - 1 && !wall[i + S] && comp[i + S] < 0) { comp[i + S] = nc; q[tail++] = i + S; }
            }
            nc++;
        }
        int[] score = new int[nc];
        for (int[] v : votes) {
            if (v[0] < 0 || v[1] < 0 || v[0] >= S || v[1] >= S) continue;
            int c = comp[v[1] * S + v[0]];
            if (c >= 0) score[c] += v[2];
        }
        int seaCells = 0;
        for (int i = 0; i < S * S; i++) if (comp[i] >= 0 && score[comp[i]] > 0) seaCells++;
        if (seaCells > S * S * 0.97f) return;
        for (int i = 0; i < S * S; i++) {
            boolean isSea = comp[i] >= 0 && score[comp[i]] > 0;
            if (!isSea && wall[i]) {
                // the line itself: sea if it's next to the sea on more sides than land
                int x = i % S, y = i / S, s = 0;
                if (x > 0 && comp[i - 1] >= 0) s += score[comp[i - 1]] > 0 ? 1 : -1;
                if (x < S - 1 && comp[i + 1] >= 0) s += score[comp[i + 1]] > 0 ? 1 : -1;
                if (y > 0 && comp[i - S] >= 0) s += score[comp[i - S]] > 0 ? 1 : -1;
                if (y < S - 1 && comp[i + S] >= 0) s += score[comp[i + S]] > 0 ? 1 : -1;
                isSea = s > 0;
            }
            if (isSea) t[i] = WATER;
        }
    }

    // ------------------------------------------------------------------ exits

    private void findExits() {
        boolean roads = findExits(true);
        if (!roads) findExits(false);
        for (Exit e : exits) for (int c : e.cells) exitCell[c] = 1;
    }

    /** Runs of road cells (or, with no road out, of any open cells) along each edge. */
    private boolean findExits(boolean roadOnly) {
        for (int edge = 0; edge < 4; edge++) {
            int n = edge % 2 == 0 ? W : H;
            int start = -1, lastEnd = -1000;
            for (int k = 0; k <= n; k++) {
                boolean ok = false;
                if (k < n) {
                    int i = edgeCell(edge, k);
                    ok = roadOnly ? cell[i] == ROAD : !solid(i);
                }
                if (ok && start < 0) start = k;
                if (!ok && start >= 0) {
                    int len = k - start;
                    if (len >= 2 || roadOnly) {
                        // roads leaving side by side (a junction at the edge) are one exit
                        Exit last = exits.isEmpty() ? null : exits.get(exits.size() - 1);
                        Exit e;
                        int[] cells;
                        if (last != null && last.edge == edge && start - lastEnd < 12) {
                            e = last;
                            cells = Arrays.copyOf(last.cells, last.cells.length + len);
                            for (int j = 0; j < len; j++) cells[last.cells.length + j] = edgeCell(edge, start + j);
                        } else {
                            e = new Exit();
                            e.edge = edge;
                            cells = new int[len];
                            for (int j = 0; j < len; j++) cells[j] = edgeCell(edge, start + j);
                            exits.add(e);
                        }
                        e.cells = cells;
                        int a = cells[0], b = cells[cells.length - 1];
                        e.x = ((a % W + b % W) / 2f + 0.5f) * CELL;
                        e.y = ((a / W + b / W) / 2f + 0.5f) * CELL;
                        lastEnd = k;
                    }
                    start = -1;
                }
            }
        }
        return !exits.isEmpty();
    }

    private int edgeCell(int edge, int k) {
        switch (edge) {
            case 0: return k;
            case 1: return k * W + W - 1;
            case 2: return (H - 1) * W + k;
            default: return k * W;
        }
    }

    // ------------------------------------------------------------------ shapes for drawing

    private boolean overlaps(float x0, float y0, float x1, float y1) {
        float s = sizeM();
        return x1 >= -20 && y1 >= -20 && x0 <= s + 20 && y0 <= s + 20;
    }

    private Shape shape(int[] pts) {
        Shape sh = new Shape();
        int n = pts.length / 2;
        sh.xy = new float[n * 2];
        sh.x0 = sh.y0 = Float.MAX_VALUE;
        sh.x1 = sh.y1 = -Float.MAX_VALUE;
        for (int k = 0; k < n; k++) {
            float x = pts[k * 2] - originX, y = pts[k * 2 + 1] - originY;
            sh.xy[k * 2] = x;
            sh.xy[k * 2 + 1] = y;
            sh.x0 = Math.min(sh.x0, x);
            sh.y0 = Math.min(sh.y0, y);
            sh.x1 = Math.max(sh.x1, x);
            sh.y1 = Math.max(sh.y1, y);
        }
        return sh;
    }

    private void shapes(ZcmMap m) {
        for (ZcmMap.Area a : m.areas) {
            if (a.kind == ZcmMap.A_WATER) continue; // water is drawn from the grid (it holds the sea too)
            int total = 0;
            for (int[] r : a.rings) total += r.length;
            int[] all = new int[total];
            Shape sh = new Shape();
            sh.starts = new int[a.rings.size() + 1];
            int o = 0;
            for (int k = 0; k < a.rings.size(); k++) {
                int[] r = a.rings.get(k);
                sh.starts[k] = o / 2;
                System.arraycopy(r, 0, all, o, r.length);
                o += r.length;
            }
            sh.starts[a.rings.size()] = o / 2;
            Shape s2 = shape(all);
            s2.starts = sh.starts;
            s2.rings = a.rings.size();
            s2.kind = a.kind;
            if (overlaps(s2.x0, s2.y0, s2.x1, s2.y1)) areas.add(s2);
        }
        for (ZcmMap.Line l : m.lines) {
            if (l.kind == ZcmMap.L_COAST || l.pts.length < 4) continue;
            Shape sh = shape(l.pts);
            sh.kind = l.kind;
            sh.flags = l.flags;
            if (overlaps(sh.x0, sh.y0, sh.x1, sh.y1)) lines.add(sh);
        }
        // bridges and bigger roads drawn last
        java.util.Collections.sort(lines, new java.util.Comparator<Shape>() {
            public int compare(Shape a, Shape b) {
                return rank(a) - rank(b);
            }

            private int rank(Shape s) {
                int r = 20 - s.kind;
                if (s.kind >= ZcmMap.L_RAIL) r = -10 + s.kind;
                if ((s.flags & ZcmMap.F_BRIDGE) != 0) r += 40;
                return r;
            }
        });
        for (ZcmMap.Building b : m.buildings) {
            if (b.pts.length < 6) continue;
            Shape sh = shape(b.pts);
            sh.kind = b.kind;
            sh.levels = b.levels;
            sh.name = b.name;
            if (overlaps(sh.x0, sh.y0, sh.x1, sh.y1)) buildings.add(sh);
        }
        for (ZcmMap.Place p : m.places) {
            float x = p.x - originX, y = p.y - originY;
            if (x < 0 || y < 0 || x > sizeM() || y > sizeM()) continue;
            ZcmMap.Place q = new ZcmMap.Place();
            q.kind = p.kind;
            q.name = p.name;
            q.x = Math.round(x);
            q.y = Math.round(y);
            q.population = p.population;
            places.add(q);
        }
        bw = (int) Math.ceil(sizeM() / BUCKET);
        bh = bw;
        lineBuckets = buckets(lines);
        buildingBuckets = buckets(buildings);
    }

    private int[][] buckets(List<Shape> list) {
        int[] count = new int[bw * bh];
        for (Shape s : list) forBuckets(s, count, null, 0);
        int[][] out = new int[bw * bh][];
        for (int i = 0; i < out.length; i++) out[i] = new int[count[i]];
        Arrays.fill(count, 0);
        for (int k = 0; k < list.size(); k++) forBuckets(list.get(k), count, out, k);
        return out;
    }

    private void forBuckets(Shape s, int[] count, int[][] out, int k) {
        int x0 = clampB((int) Math.floor(s.x0 / BUCKET)), x1 = clampB((int) Math.floor(s.x1 / BUCKET));
        int y0 = clampB((int) Math.floor(s.y0 / BUCKET)), y1 = clampB((int) Math.floor(s.y1 / BUCKET));
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) {
                int b = y * bw + x;
                if (out != null) out[b][count[b]] = k;
                count[b]++;
            }
    }

    private int clampB(int v) {
        return Math.max(0, Math.min(bw - 1, v));
    }

    // ------------------------------------------------------------------ homes

    private void homes(ZcmMap m) {
        List<Integer> cells = new ArrayList<Integer>();
        List<Float> weights = new ArrayList<Float>();
        for (Shape b : buildings) {
            float cx = (b.x0 + b.x1) / 2, cy = (b.y0 + b.y1) / 2;
            if (cx < 0 || cy < 0 || cx >= sizeM() || cy >= sizeM()) continue;
            float area = Math.max(20, (b.x1 - b.x0) * (b.y1 - b.y0));
            int lv = Math.max(1, b.levels);
            float w;
            switch (b.kind) {
                case ZcmMap.K_HOUSE:
                case ZcmMap.K_APARTMENTS:
                    w = area * lv;
                    break;
                case ZcmMap.K_FARM:
                case ZcmMap.K_INDUSTRIAL:
                case ZcmMap.K_WAREHOUSE:
                case ZcmMap.K_POWER:
                    w = area * 0.15f;
                    break;
                default:
                    w = area * lv * 0.5f;
            }
            int door = door(cx, cy);
            if (door < 0) continue;
            cells.add(door);
            weights.add(w);
        }
        homeCell = new int[cells.size()];
        homeWeight = new float[cells.size()];
        for (int i = 0; i < homeCell.length; i++) {
            homeCell[i] = cells.get(i);
            homeWeight[i] = weights.get(i);
        }
    }

    /** The open cell nearest a building's middle (its door), or -1. */
    private int door(float x, float y) {
        int cx = (int) (x / CELL), cy = (int) (y / CELL);
        for (int r = 0; r <= 8; r++)
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int px = cx + dx, py = cy + dy;
                    if (px < 1 || py < 1 || px >= W - 1 || py >= H - 1) continue;
                    int i = py * W + px;
                    if (!solid(i) && reach[i] != 0) return i;
                }
        return -1;
    }
}
