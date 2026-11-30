package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lays a real place (RealMap) out as a Region that plays like a generated one: the ground, water, coast and rivers,
 * railways, paths and roads as tiles; the roads and railways as graphs (traffic and routing); the buildings as the
 * game's rectangles with people in their homes by what they are; settlements from the place names; facilities in the
 * real hospitals, police and fire stations, stations, power stations, town halls and fuel stations (and stand-ins
 * for the services a place doesn't map, so every service has somewhere to work from). The same file always makes
 * the same region: nothing here depends on anything but the file's bytes (the region's seed is their hash).
 */
public final class RealMapGen {
    private final RealMap m;
    private final Region r;
    private final int S;
    private final Rng rng;

    private RealMapGen(RealMap m) {
        this.m = m;
        S = m.side;
        r = new Region(S, S, m.id, RealMap.PRESET);
        rng = new Rng(m.id * 31 + 7);
        all = new ArrayList<RealMap.Building>(m.buildings);
    }

    /** The map's buildings and (after them) the ones made for points of interest: the map itself is never changed. */
    private final List<RealMap.Building> all;

    public static Region build(RealMap m) {
        RealMapGen g = new RealMapGen(m);
        g.r.name = m.name;
        g.r.credit = m.attribution;
        g.areas();
        g.sea();
        g.waterways();
        g.rails();
        g.paths();
        g.roads();
        g.buildings();
        g.settlements();
        g.facilities();
        g.r.roads.finish(g.r.px());
        g.r.rails.finish(g.r.px());
        g.r.rebuildNav(0, 0, g.S - 1, g.S - 1);
        g.r.dirty.clear();
        for (Region.Facility f : g.r.facilities) g.r.snapToOpenGround(f);
        g.networks();
        g.states();
        for (Region.Settlement s : g.r.settlements) s.residents = 0;
        for (int i = 0; i < g.r.bCount; i++) if (g.r.bset[i] >= 0) g.r.settlements.get(g.r.bset[i]).residents += g.r.bres[i];
        return g.r;
    }

    // ------------------------------------------------------------------ drawing on the tiles

    private static final byte[] AREA_TILE = {Tile.FARM, Tile.GRASS, Tile.FOREST, Tile.PARK, Tile.YARD, Tile.PAVEMENT, Tile.LOT,
            Tile.BASE, Tile.SAND, Tile.MARSH, Tile.LOT, Tile.PLAZA, Tile.WATER, Tile.LOT};
    /** The order areas are laid down in (later over earlier): land use first, then the green, then water. */
    private static final int[] AREA_ORDER = {RealMap.A_RESIDENTIAL, RealMap.A_COMMERCIAL, RealMap.A_INDUSTRIAL, RealMap.A_RAILYARD,
            RealMap.A_MILITARY, RealMap.A_FARM, RealMap.A_GRASS, RealMap.A_FOREST, RealMap.A_PARK, RealMap.A_SAND, RealMap.A_MARSH,
            RealMap.A_PARKING, RealMap.A_PLAZA, RealMap.A_WATER};

    private void areas() {
        int[] rank = new int[RealMap.A_KINDS];
        for (int i = 0; i < AREA_ORDER.length; i++) rank[AREA_ORDER[i]] = i;
        List<RealMap.Area> l = new ArrayList<RealMap.Area>(m.areas);
        final int[] rk = rank;
        final Map<RealMap.Area, Double> size = new HashMap<RealMap.Area, Double>();
        for (RealMap.Area a : l) {
            double s = 0;
            for (int[] ring : a.rings) s += Math.abs(area(ring));
            size.put(a, s);
        }
        // a stable sort: by kind, then the big ones under the small ones (a pond in a park, a park in a town)
        Collections.sort(l, new Comparator<RealMap.Area>() {
            public int compare(RealMap.Area a, RealMap.Area b) {
                if (rk[a.kind] != rk[b.kind]) return rk[a.kind] - rk[b.kind];
                return Double.compare(size.get(b), size.get(a));
            }
        });
        for (RealMap.Area a : l) fill(a.rings, AREA_TILE[a.kind]);
    }

    private static double area(int[] p) {
        double s = 0;
        int n = p.length / 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            s += (double) p[i * 2] * p[j * 2 + 1] - (double) p[j * 2] * p[i * 2 + 1];
        }
        return s / 2;
    }

    /** Fills rings (metres) even-odd: every tile whose middle is inside. */
    private void fill(List<int[]> rings, byte tile) {
        float y0 = Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (int[] p : rings)
            for (int i = 1; i < p.length; i += 2) {
                y0 = Math.min(y0, p[i]);
                y1 = Math.max(y1, p[i]);
            }
        int ty0 = Math.max(0, (int) Math.floor(y0 / 4f)), ty1 = Math.min(S - 1, (int) Math.ceil(y1 / 4f));
        float[] xs = new float[64];
        for (int ty = ty0; ty <= ty1; ty++) {
            float y = (ty + 0.5f) * 4;
            int n = 0;
            for (int[] p : rings) {
                int k = p.length / 2;
                for (int i = 0, j = k - 1; i < k; j = i++) {
                    float yi = p[i * 2 + 1], yj = p[j * 2 + 1];
                    if ((yi > y) == (yj > y)) continue;
                    float xi = p[i * 2], xj = p[j * 2];
                    if (n == xs.length) xs = Arrays.copyOf(xs, n * 2);
                    xs[n++] = xi + (y - yi) * (xj - xi) / (yj - yi);
                }
            }
            if (n < 2) continue;
            Arrays.sort(xs, 0, n);
            for (int k = 0; k + 1 < n; k += 2) {
                int tx0 = Math.max(0, (int) Math.ceil(xs[k] / 4f - 0.5f)), tx1 = Math.min(S - 1, (int) Math.floor(xs[k + 1] / 4f - 0.5f));
                for (int tx = tx0; tx <= tx1; tx++) r.raw(tx, ty, tile);
            }
        }
    }

    /** What drawing a thick line does to a tile it covers. */
    private interface Brush {
        void at(int tx, int ty);
    }

    /** Calls the brush on every tile whose middle is within rad tiles of the line (metres). */
    private void stroke(int[] p, float rad, Brush b) {
        for (int i = 0; i + 3 < p.length; i += 2) segment(p[i] / 4f, p[i + 1] / 4f, p[i + 2] / 4f, p[i + 3] / 4f, rad, b);
    }

    private void segment(float ax, float ay, float bx, float by, float rad, Brush b) {
        int x0 = Math.max(0, (int) Math.floor(Math.min(ax, bx) - rad - 1)), x1 = Math.min(S - 1, (int) Math.ceil(Math.max(ax, bx) + rad));
        int y0 = Math.max(0, (int) Math.floor(Math.min(ay, by) - rad - 1)), y1 = Math.min(S - 1, (int) Math.ceil(Math.max(ay, by) + rad));
        float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy, r2 = rad * rad;
        for (int ty = y0; ty <= y1; ty++)
            for (int tx = x0; tx <= x1; tx++) {
                float cx = tx + 0.5f, cy = ty + 0.5f;
                float t = l2 < 1e-6f ? 0 : ((cx - ax) * dx + (cy - ay) * dy) / l2;
                t = t < 0 ? 0 : t > 1 ? 1 : t;
                float ex = ax + dx * t - cx, ey = ay + dy * t - cy;
                if (ex * ex + ey * ey <= r2) b.at(tx, ty);
            }
    }

    // ------------------------------------------------------------------ the sea

    /**
     * The coast: OSM's coastline runs with the land on its left. The line is drawn as a wall cutting the ground into
     * pieces; each piece is sea or land by a vote of points just right (sea) and left (land) of the line next to it,
     * so a narrow harbour or a few backwards ways don't flood the town. The wall itself becomes the beach. A coast
     * that would make nearly everything sea is ignored.
     */
    private void sea() {
        final boolean[] wall = new boolean[S * S];
        boolean any = false;
        // samples just off each stretch of coast: +1 on its right (the sea), -1 on its left (the land)
        List<int[]> votes = new ArrayList<int[]>();
        for (RealMap.Line l : m.lines) {
            if (l.kind != RealMap.L_COAST) continue;
            any = true;
            stroke(l.pts, 0.75f, new Brush() {
                public void at(int tx, int ty) {
                    wall[ty * S + tx] = true;
                }
            });
            for (int i = 0; i + 3 < l.pts.length; i += 2) {
                float ax = l.pts[i] / 4f, ay = l.pts[i + 1] / 4f, bx = l.pts[i + 2] / 4f, by = l.pts[i + 3] / 4f;
                float dx = bx - ax, dy = by - ay, len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len < 1) continue;
                for (int side = -1; side <= 1; side += 2) {
                    float sx = (ax + bx) / 2 - dy / len * 1.3f * side, sy = (ay + by) / 2 + dx / len * 1.3f * side;
                    votes.add(new int[]{(int) Math.floor(sx), (int) Math.floor(sy), side});
                }
            }
        }
        if (!any) return;
        // the ground the coast cuts up, in pieces; a piece with more sea votes than land votes is sea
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
                if (x > 0) tail = flood(i - 1, wall, comp, nc, q, tail);
                if (x < S - 1) tail = flood(i + 1, wall, comp, nc, q, tail);
                if (y > 0) tail = flood(i - S, wall, comp, nc, q, tail);
                if (y < S - 1) tail = flood(i + S, wall, comp, nc, q, tail);
            }
            nc++;
        }
        int[] score = new int[nc];
        for (int[] v : votes) {
            if (v[0] < 0 || v[1] < 0 || v[0] >= S || v[1] >= S) continue;
            int c = comp[v[1] * S + v[0]];
            if (c >= 0) score[c] += v[2];
        }
        boolean[] sea = new boolean[S * S];
        int seaTiles = 0;
        for (int i = 0; i < S * S; i++)
            if (comp[i] >= 0 && score[comp[i]] > 0) {
                sea[i] = true;
                seaTiles++;
            }
        if (seaTiles > S * S * 0.97f) return;
        for (int i = 0; i < S * S; i++) if (sea[i]) r.raw(i % S, i / S, Tile.DEEP);
        // shallows next to the land, and the beach along the line
        for (int y = 0; y < S; y++)
            for (int x = 0; x < S; x++) {
                int i = y * S + x;
                if (wall[i]) {
                    boolean bySea = false;
                    for (int d = 0; d < 4 && !bySea; d++) {
                        int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                        bySea = nx >= 0 && ny >= 0 && nx < S && ny < S && sea[ny * S + nx];
                    }
                    if (bySea && !Tile.water(r.t(x, y))) r.raw(x, y, Tile.SAND);
                } else if (sea[i]) {
                    boolean nearLand = false;
                    for (int dy = -3; dy <= 3 && !nearLand; dy++)
                        for (int dx = -3; dx <= 3 && !nearLand; dx++) {
                            int nx = x + dx, ny = y + dy;
                            nearLand = nx >= 0 && ny >= 0 && nx < S && ny < S && !sea[ny * S + nx] && !Tile.water(r.t(nx, ny));
                        }
                    if (nearLand) r.raw(x, y, Tile.WATER);
                }
            }
    }

    private static int flood(int j, boolean[] wall, int[] comp, int c, int[] q, int tail) {
        if (wall[j] || comp[j] >= 0) return tail;
        comp[j] = c;
        q[tail++] = j;
        return tail;
    }

    // ------------------------------------------------------------------ water, rail, paths and roads

    private void waterways() {
        for (RealMap.Line l : m.lines) {
            if ((l.flags & RealMap.F_TUNNEL) != 0) continue;
            float rad = l.kind == RealMap.L_RIVER ? 2.2f : l.kind == RealMap.L_CANAL ? 1.6f : l.kind == RealMap.L_STREAM ? 0.6f : -1;
            if (rad < 0) continue;
            stroke(l.pts, rad, new Brush() {
                public void at(int tx, int ty) {
                    if (r.t(tx, ty) != Tile.DEEP) r.raw(tx, ty, Tile.WATER);
                }
            });
        }
    }

    /** Graph nodes by their point in metres (the same point in two ways is the same junction). */
    private final Map<Long, Integer> railAt = new HashMap<Long, Integer>();

    private static long key(int x, int y) {
        return (long) x << 32 ^ (y & 0xFFFFFFFFL);
    }

    private void rails() {
        for (RealMap.Line l : m.lines) {
            if (l.kind != RealMap.L_RAIL || (l.flags & RealMap.F_TUNNEL) != 0) continue;
            final boolean bridge = (l.flags & RealMap.F_BRIDGE) != 0;
            stroke(l.pts, 0.7f, new Brush() {
                public void at(int tx, int ty) {
                    int t = r.t(tx, ty);
                    if (Tile.water(t) || t == Tile.BRIDGE) r.raw(tx, ty, Tile.BRIDGE);
                    else if (!bridge || t != Tile.ROAD && t != Tile.HIGHWAY) r.raw(tx, ty, Tile.RAIL);
                }
            });
            List<float[]> pieces = clip(l.pts);
            for (float[] p : pieces) {
                int prev = -1;
                for (int i = 0; i < p.length; i += 2) {
                    int x = Math.round(p[i]), y = Math.round(p[i + 1]);
                    Integer id = railAt.get(key(x, y));
                    if (id == null) {
                        id = r.rails.addNode(x * 4, y * 4, -1);
                        railAt.put(key(x, y), id);
                        if (onEdge(x / 4f, y / 4f)) r.railEntries.add(id);
                    }
                    if (prev >= 0) r.rails.addEdge(prev, id, RoadGraph.HIGHWAY, 16);
                    prev = id;
                }
            }
        }
    }

    private boolean onEdge(float tx, float ty) {
        return tx <= 1.5f || ty <= 1.5f || tx >= S - 1.5f || ty >= S - 1.5f;
    }

    /** A line (metres) clipped to the map: pieces, each x0,y0,x1,y1... in metres. */
    private List<float[]> clip(int[] p) {
        List<float[]> out = new ArrayList<float[]>();
        float lo = 2, hi = S * 4 - 2;
        float[] cur = null;
        int n = 0;
        for (int i = 0; i + 3 < p.length; i += 2) {
            float ax = p[i], ay = p[i + 1], bx = p[i + 2], by = p[i + 3];
            float t0 = 0, t1 = 1, dx = bx - ax, dy = by - ay;
            float[] pp = {-dx, dx, -dy, dy}, qq = {ax - lo, hi - ax, ay - lo, hi - ay};
            boolean ok = true;
            for (int k = 0; k < 4 && ok; k++) {
                if (pp[k] == 0) {
                    if (qq[k] < 0) ok = false;
                } else {
                    float t = qq[k] / pp[k];
                    if (pp[k] < 0) {
                        if (t > t1) ok = false;
                        else if (t > t0) t0 = t;
                    } else {
                        if (t < t0) ok = false;
                        else if (t < t1) t1 = t;
                    }
                }
            }
            if (!ok) {
                if (cur != null) out.add(Arrays.copyOf(cur, n));
                cur = null;
                continue;
            }
            float sx = ax + dx * t0, sy = ay + dy * t0, ex = ax + dx * t1, ey = ay + dy * t1;
            if (cur == null || t0 > 0) {
                if (cur != null) out.add(Arrays.copyOf(cur, n));
                cur = new float[16];
                n = 0;
                cur[n++] = sx;
                cur[n++] = sy;
            }
            if (n + 2 > cur.length) cur = Arrays.copyOf(cur, cur.length * 2);
            cur[n++] = ex;
            cur[n++] = ey;
            if (t1 < 1) {
                out.add(Arrays.copyOf(cur, n));
                cur = null;
            }
        }
        if (cur != null) out.add(Arrays.copyOf(cur, n));
        return out;
    }

    private void paths() {
        for (RealMap.Line l : m.lines) {
            if (l.kind != RealMap.L_PATH || (l.flags & RealMap.F_TUNNEL) != 0) continue;
            final boolean bridge = (l.flags & RealMap.F_BRIDGE) != 0;
            stroke(l.pts, 0.5f, new Brush() {
                public void at(int tx, int ty) {
                    int t = r.t(tx, ty);
                    if (Tile.water(t)) {
                        if (bridge) r.raw(tx, ty, Tile.BRIDGE);
                    } else if (t != Tile.RAIL && t != Tile.BRIDGE) r.raw(tx, ty, Tile.PAVEMENT);
                }
            });
        }
    }

    /** Half a road's width in tiles, by class (motorway ... service). */
    private static final float[] ROAD_RAD = {2.2f, 1.6f, 1.4f, 1.2f, 1.0f, 0.7f};

    private void roads() {
        // pavements along the streets first, then the roads over them
        for (RealMap.Line l : m.lines) {
            if (l.kind > RealMap.L_STREET || l.kind == RealMap.L_MOTORWAY || (l.flags & (RealMap.F_TUNNEL | RealMap.F_BRIDGE)) != 0) continue;
            stroke(l.pts, ROAD_RAD[l.kind] + 1f, new Brush() {
                public void at(int tx, int ty) {
                    int t = r.t(tx, ty);
                    if (t == Tile.GRASS || t == Tile.YARD) r.raw(tx, ty, Tile.PAVEMENT);
                }
            });
        }
        for (RealMap.Line l : m.lines) {
            if (l.kind > RealMap.L_SERVICE || (l.flags & RealMap.F_TUNNEL) != 0) continue;
            final byte tile = l.kind == RealMap.L_MOTORWAY ? Tile.HIGHWAY : Tile.ROAD;
            stroke(l.pts, ROAD_RAD[l.kind], new Brush() {
                public void at(int tx, int ty) {
                    int t = r.t(tx, ty);
                    if (Tile.water(t) || t == Tile.BRIDGE) r.raw(tx, ty, Tile.BRIDGE);
                    else if (t != Tile.HIGHWAY) r.raw(tx, ty, tile);
                }
            });
        }
        graph();
    }

    /**
     * The road graph: every point of every road a junction (the same point in two roads joins them), roads clipped at
     * the map's edge (where they leave are the entry points, where help from outside comes in). Only the biggest
     * connected network is kept, so every junction can be driven to from every other.
     */
    private void graph() {
        Map<Long, Integer> at = new HashMap<Long, Integer>();
        float[] nx = new float[1024], ny = new float[1024];
        boolean[] edge = new boolean[1024];
        int nn = 0;
        List<int[]> edges = new ArrayList<int[]>(); // a, b, line kind, bridge
        for (RealMap.Line l : m.lines) {
            if (l.kind > RealMap.L_SERVICE) continue;
            boolean flagged = (l.flags & RealMap.F_BRIDGE) != 0;
            for (float[] p : clip(l.pts)) {
                int prev = -1;
                for (int i = 0; i < p.length; i += 2) {
                    int x = Math.round(p[i]), y = Math.round(p[i + 1]);
                    long k = key(x, y);
                    Integer id = at.get(k);
                    if (id == null) {
                        if (nn == nx.length) {
                            nx = Arrays.copyOf(nx, nn * 2);
                            ny = Arrays.copyOf(ny, nn * 2);
                            edge = Arrays.copyOf(edge, nn * 2);
                        }
                        nx[nn] = x * 4;
                        ny[nn] = y * 4;
                        edge[nn] = onEdge(x / 4f, y / 4f);
                        id = nn++;
                        at.put(k, id);
                    }
                    if (prev >= 0 && prev != id) edges.add(new int[]{prev, id, l.kind, flagged ? 1 : 0});
                    prev = id;
                }
            }
        }
        // the biggest connected network
        int[] parent = new int[nn];
        for (int i = 0; i < nn; i++) parent[i] = i;
        for (int[] e : edges) {
            int a = root(parent, e[0]), b = root(parent, e[1]);
            if (a != b) parent[Math.max(a, b)] = Math.min(a, b);
        }
        int[] size = new int[nn];
        for (int i = 0; i < nn; i++) size[root(parent, i)]++;
        int best = -1;
        for (int i = 0; i < nn; i++) if (best < 0 || size[i] > size[best]) best = i;
        int[] id = new int[nn];
        Arrays.fill(id, -1);
        for (int i = 0; i < nn; i++)
            if (best >= 0 && root(parent, i) == best) {
                id[i] = r.roads.addNode(nx[i], ny[i], -1);
                if (edge[i]) entries.add(id[i]);
            }
        RoadGraph g = r.roads;
        for (int[] e : edges) {
            int a = id[e[0]], b = id[e[1]];
            if (a < 0 || b < 0) continue;
            byte kind = e[2] == RealMap.L_MOTORWAY ? RoadGraph.HIGHWAY : e[2] <= RealMap.L_SECONDARY ? RoadGraph.AVENUE : RoadGraph.STREET;
            int k = g.addEdge(a, b, kind, ROAD_RAD[e[2]] * Tile.SIZE + 2);
            if (k < 0) continue;
            boolean bridge = e[3] != 0;
            if (!bridge) {
                // over water on the way: a bridge (blowing it cuts the road)
                float ax = g.nx[a], ay = g.ny[a], bx = g.nx[b], by = g.ny[b];
                int steps = (int) (g.elen[k] / 8) + 1;
                for (int s = 0; s <= steps && !bridge; s++) {
                    float x = ax + (bx - ax) * s / steps, y = ay + (by - ay) * s / steps;
                    bridge = r.tileAtPx(x, y) == Tile.BRIDGE;
                }
            }
            g.ebridge[k] = bridge;
        }
        // the entry points: the biggest roads leaving the map first, a few of them, spread round it
        final int[] rank = new int[g.nodeCount];
        for (int e = 0; e < g.edgeCount; e++) {
            rank[g.ea[e]] = Math.max(rank[g.ea[e]], g.ekind[e] + 1);
            rank[g.eb[e]] = Math.max(rank[g.eb[e]], g.ekind[e] + 1);
        }
        Collections.sort(entries, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return rank[a] != rank[b] ? rank[b] - rank[a] : a - b;
            }
        });
        boolean[] side = new boolean[16];
        for (int n : entries) {
            if (r.entryNodes.size() >= 8) break;
            double ang = Math.atan2(g.ny[n] - S * 8, g.nx[n] - S * 8);
            int sec = (int) ((ang + Math.PI) / (2 * Math.PI) * 16) & 15;
            if (side[sec]) continue;
            side[sec] = true;
            r.entryNodes.add(n);
        }
        if (r.entryNodes.isEmpty() && g.nodeCount > 0) {
            // no road leaves the map: the junctions nearest the middle of each side
            float[][] mids = {{S * 8, 0}, {S * 16, S * 8}, {S * 8, S * 16}, {0, S * 8}};
            for (float[] p : mids) {
                int bn = -1;
                float bd = Float.MAX_VALUE;
                for (int i = 0; i < g.nodeCount; i++) {
                    float dx = g.nx[i] - p[0], dy = g.ny[i] - p[1], d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        bn = i;
                    }
                }
                if (bn >= 0 && !r.entryNodes.contains(bn)) r.entryNodes.add(bn);
            }
        }
    }

    private final List<Integer> entries = new ArrayList<Integer>();

    private static int root(int[] p, int i) {
        while (p[i] != i) {
            p[i] = p[p[i]];
            i = p[i];
        }
        return i;
    }

    // ------------------------------------------------------------------ buildings

    /** The building each rectangle came from, by Region building index. */
    private final List<Integer> source = new ArrayList<Integer>();

    private static boolean buildable(int t) {
        return t != Tile.BUILDING && t != Tile.ROAD && t != Tile.HIGHWAY && t != Tile.BRIDGE && t != Tile.RAIL && !Tile.water(t);
    }

    private void buildings() {
        for (int bi = 0; bi < m.buildings.size(); bi++) {
            RealMap.Building b = m.buildings.get(bi);
            int[] p = b.pts;
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
            for (int i = 0; i < p.length; i += 2) {
                x0 = Math.min(x0, p[i]);
                x1 = Math.max(x1, p[i]);
                y0 = Math.min(y0, p[i + 1]);
                y1 = Math.max(y1, p[i + 1]);
            }
            int tx0 = Math.max(0, x0 / 4), ty0 = Math.max(0, y0 / 4), tx1 = Math.min(S - 1, x1 / 4), ty1 = Math.min(S - 1, y1 / 4);
            if (tx1 < tx0 || ty1 < ty0) continue;
            int w = tx1 - tx0 + 1, h = ty1 - ty0 + 1;
            if (w > 200 || h > 200) continue;
            boolean[] mask = new boolean[w * h];
            int cells = 0;
            for (int ty = ty0; ty <= ty1; ty++)
                for (int tx = tx0; tx <= tx1; tx++)
                    if (inside(p, (tx + 0.5f) * 4, (ty + 0.5f) * 4) && buildable(r.t(tx, ty))) {
                        mask[(ty - ty0) * w + tx - tx0] = true;
                        cells++;
                    }
            boolean service = gameKind(b, 0) != Region.B_HOUSE && serviceKind(b.kind);
            if (cells < 2 && !service) continue;
            if (cells < 4 && service) {
                // a small mapped hospital or police post: room for it made round its middle
                int cx = (x0 + x1) / 8, cy = (y0 + y1) / 8;
                place(bi, b, cx - 1, cy - 1, 3, 3);
                continue;
            }
            int rects = 0;
            for (int j = 0; j < h && rects < 6; j++)
                for (int i = 0; i < w && rects < 6; i++) {
                    if (!mask[j * w + i]) continue;
                    int rw = 0;
                    while (i + rw < w && mask[j * w + i + rw]) rw++;
                    int rh = 1;
                    grow:
                    while (j + rh < h) {
                        for (int k = 0; k < rw; k++) if (!mask[(j + rh) * w + i + k]) break grow;
                        rh++;
                    }
                    for (int jj = j; jj < j + rh; jj++) for (int k = 0; k < rw; k++) mask[jj * w + i + k] = false;
                    if (rw * rh < 2 || (Math.min(rw, rh) == 1 && rw * rh < 3 && rects > 0)) continue;
                    addRect(bi, b, tx0 + i, ty0 + j, rw, rh);
                    rects++;
                }
        }
    }

    /** A small building of its own at (x, y) if the ground there is free. */
    private int place(int bi, RealMap.Building b, int x, int y, int w, int h) {
        for (int ty = y; ty < y + h; ty++)
            for (int tx = x; tx < x + w; tx++) if (!r.in(tx, ty) || !buildable(r.t(tx, ty))) return -1;
        return addRect(bi, b, x, y, w, h);
    }

    private static boolean serviceKind(int k) {
        return k == RealMap.K_HOSPITAL || k == RealMap.K_POLICE || k == RealMap.K_FIRE || k == RealMap.K_STATION || k == RealMap.K_POWER
                || k == RealMap.K_TOWNHALL || k == RealMap.K_FUEL || k == RealMap.K_PRISON || k == RealMap.K_MILITARY;
    }

    private static boolean inside(int[] p, float x, float y) {
        boolean in = false;
        int n = p.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float xi = p[i * 2], yi = p[i * 2 + 1], xj = p[j * 2], yj = p[j * 2 + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    /** How the game draws a building of this kind and size (tiles). */
    private static int gameKind(RealMap.Building b, int area) {
        switch (b.kind) {
            case RealMap.K_HOUSE: return Region.B_HOUSE;
            case RealMap.K_APARTMENTS: return area > 0 && area < 10 && b.levels < 3 ? Region.B_HOUSE : Region.B_APARTMENT;
            case RealMap.K_COMMERCIAL: return area > 60 ? Region.B_OFFICE : Region.B_SHOP;
            case RealMap.K_RETAIL: return area >= 150 ? Region.B_MALL : Region.B_SHOP;
            case RealMap.K_INDUSTRIAL:
            case RealMap.K_WAREHOUSE:
            case RealMap.K_OTHER: return Region.B_WAREHOUSE;
            case RealMap.K_HOSPITAL: return Region.B_HOSPITAL;
            case RealMap.K_POLICE: return Region.B_POLICE;
            case RealMap.K_FIRE: return Region.B_FIRE;
            case RealMap.K_SCHOOL: return Region.B_SCHOOL;
            case RealMap.K_PRISON: return Region.B_PRISON;
            case RealMap.K_STADIUM: return Region.B_STADIUM;
            case RealMap.K_MILITARY: return Region.B_BARRACKS;
            case RealMap.K_POWER: return Region.B_POWER;
            case RealMap.K_CHURCH: return Region.B_CHURCH;
            case RealMap.K_OFFICE: return b.levels >= 10 ? Region.B_TOWER : Region.B_OFFICE;
            case RealMap.K_FARM: return Region.B_BARN;
            case RealMap.K_STATION: return Region.B_STATION;
            case RealMap.K_TOWNHALL: return Region.B_HALL;
            case RealMap.K_FUEL: return Region.B_FUEL;
            default: return Region.B_HOUSE;
        }
    }

    private int addRect(int bi, RealMap.Building b, int x, int y, int w, int h) {
        int area = w * h;
        int kind = gameKind(b, area);
        int floors = b.levels > 0 ? b.levels : defaultFloors(kind);
        // the people who live here, by what it is (the menu's population is the sum of these)
        int res;
        switch (kind) {
            case Region.B_HOUSE: res = Math.max(2, Math.min(8, area * floors / 4 + 1)); break;
            case Region.B_APARTMENT: res = Math.max(4, (int) (area * floors * 0.6f)); break;
            case Region.B_SHOP: res = (int) (area * Math.max(0, floors - 1) * 0.4f); break;
            case Region.B_HOSPITAL: res = Math.min(400, Math.max(40, (int) (area * floors * 0.3f))); break;
            case Region.B_PRISON: res = (int) (area * floors * 0.5f); break;
            case Region.B_BARN: res = 0; break;
            default: res = 0;
        }
        int i = r.addBuilding(x, y, w, h, kind, floors, -1, res, Data.roof(kind, rng, false));
        source.add(bi);
        return i;
    }

    private static int defaultFloors(int kind) {
        switch (kind) {
            case Region.B_HOUSE: return 2;
            case Region.B_APARTMENT: return 4;
            case Region.B_OFFICE: return 4;
            case Region.B_TOWER: return 14;
            case Region.B_HOSPITAL: return 5;
            case Region.B_HALL: return 3;
            case Region.B_SCHOOL: return 2;
            case Region.B_SHOP: return 2;
            default: return 1;
        }
    }

    // ------------------------------------------------------------------ settlements

    private void settlements() {
        List<RealMap.Place> ps = new ArrayList<RealMap.Place>();
        for (RealMap.Place p : m.places) if (p.kind <= RealMap.P_VILLAGE) ps.add(p);
        if (ps.isEmpty()) for (RealMap.Place p : m.places) ps.add(p);
        Collections.sort(ps, new Comparator<RealMap.Place>() {
            public int compare(RealMap.Place a, RealMap.Place b) {
                if (a.kind != b.kind) return a.kind - b.kind;
                if (a.population != b.population) return b.population - a.population;
                return a.name.compareTo(b.name);
            }
        });
        if (ps.size() > 12) ps = new ArrayList<RealMap.Place>(ps.subList(0, 12));
        if (ps.isEmpty()) {
            RealMap.Place p = new RealMap.Place();
            long sx = 0, sy = 0;
            for (int i = 0; i < r.bCount; i++) {
                sx += r.bx[i] * 4 + r.bw[i] * 2;
                sy += r.by[i] * 4 + r.bh[i] * 2;
            }
            p.x = r.bCount > 0 ? (int) (sx / r.bCount) : S * 2;
            p.y = r.bCount > 0 ? (int) (sy / r.bCount) : S * 2;
            p.name = m.name;
            ps.add(p);
        }
        float[] weight = new float[ps.size()];
        for (int k = 0; k < ps.size(); k++) {
            RealMap.Place p = ps.get(k);
            Region.Settlement s = new Region.Settlement();
            s.id = k;
            s.kind = k == 0 ? Region.S_CITY : p.kind == RealMap.P_TOWN || p.kind == RealMap.P_CITY ? Region.S_TOWN : Region.S_VILLAGE;
            s.capital = k == 0;
            s.cx = Math.max(0, Math.min(S - 1, p.x / 4));
            s.cy = Math.max(0, Math.min(S - 1, p.y / 4));
            s.name = p.name;
            r.settlements.add(s);
            weight[k] = s.kind == Region.S_CITY ? 3 : s.kind == Region.S_TOWN ? 2 : 1;
        }
        // every building belongs to the place it's nearest (a city reaches further than a village)
        int n = r.settlements.size();
        long[] res = new long[n];
        List<List<Float>> dists = new ArrayList<List<Float>>();
        for (int k = 0; k < n; k++) dists.add(new ArrayList<Float>());
        for (int i = 0; i < r.bCount; i++) {
            float bx = r.bx[i] + r.bw[i] / 2f, by = r.by[i] + r.bh[i] / 2f;
            int best = 0;
            float bd = Float.MAX_VALUE;
            for (int k = 0; k < n; k++) {
                Region.Settlement s = r.settlements.get(k);
                float d = (float) Math.sqrt((bx - s.cx) * (bx - s.cx) + (by - s.cy) * (by - s.cy)) / weight[k];
                if (d < bd) {
                    bd = d;
                    best = k;
                }
            }
            r.bset[i] = (short) best;
            res[best] += r.bres[i];
            if (r.bres[i] > 0) dists.get(best).add(bd * weight[best]);
        }
        for (int k = 0; k < n; k++) {
            Region.Settlement s = r.settlements.get(k);
            List<Float> d = dists.get(k);
            Collections.sort(d);
            s.radius = Math.max(s.kind == Region.S_CITY ? 60 : 30, d.isEmpty() ? 0 : Math.round(d.get((int) (d.size() * 0.85f))));
            // the place's own count, where the map gives one: the homes scaled to it (within reason)
            int pop = ps.get(k).population;
            if (pop > 0 && res[k] > 0) {
                float f = Math.max(0.3f, Math.min(3f, pop / (float) res[k]));
                for (int i = 0; i < r.bCount; i++) if (r.bset[i] == k) r.bres[i] = Math.round(r.bres[i] * f);
            }
        }
    }

    /** The junctions round each place: its hub (the nearest to its middle) and junctions round its edge. */
    private void hubs() {
        RoadGraph g = r.roads;
        for (Region.Settlement s : r.settlements) {
            s.hubNode = g.nearestNode(s.cx * 16f + 8, s.cy * 16f + 8, S * 16f);
            int[] best = new int[8];
            float[] bd = new float[8];
            Arrays.fill(best, -1);
            Arrays.fill(bd, Float.MAX_VALUE);
            for (int i = 0; i < g.nodeCount; i++) {
                float dx = g.nx[i] / 16 - s.cx, dy = g.ny[i] / 16 - s.cy, d = (float) Math.sqrt(dx * dx + dy * dy);
                float off = Math.abs(d - s.radius);
                if (off > s.radius * 0.25f) continue;
                int sec = (int) ((Math.atan2(dy, dx) + Math.PI) / (2 * Math.PI) * 8) & 7;
                if (off < bd[sec]) {
                    bd[sec] = off;
                    best[sec] = i;
                }
            }
            for (int b : best) if (b >= 0) s.edgeNodes.add(b);
            if (s.edgeNodes.isEmpty() && s.hubNode >= 0) s.edgeNodes.add(s.hubNode);
        }
    }

    // ------------------------------------------------------------------ facilities

    private static int facilityKind(int bkind) {
        switch (bkind) {
            case Region.B_HOSPITAL: return Region.F_HOSPITAL;
            case Region.B_POLICE: return Region.F_POLICE;
            case Region.B_FIRE: return Region.F_FIRE;
            case Region.B_POWER: return Region.F_POWER;
            case Region.B_STATION: return Region.F_STATION;
            case Region.B_HALL: return Region.F_HALL;
            case Region.B_FUEL: return Region.F_FUEL;
            case Region.B_PRISON: return Region.F_PRISON;
            case Region.B_BARRACKS: return Region.F_BASE;
            default: return -1;
        }
    }

    private void facilities() {
        // points of interest with no building: a small one of their own where there's room
        for (RealMap.Poi p : m.pois) {
            RealMap.Building b = new RealMap.Building();
            b.kind = p.kind;
            b.name = p.name;
            all.add(b); // (only as the source of the new rectangle)
            int bi = all.size() - 1;
            int cx = p.x / 4, cy = p.y / 4, done = -1;
            for (int rad = 0; rad <= 6 && done < 0; rad++)
                for (int dy = -rad; dy <= rad && done < 0; dy++)
                    for (int dx = -rad; dx <= rad && done < 0; dx++)
                        if (Math.max(Math.abs(dx), Math.abs(dy)) == rad) done = place(bi, b, cx + dx - 2, cy + dy - 2, 4, 4);
            if (done >= 0) r.bset[done] = (short) nearestSettlement(cx, cy);
        }
        hubs();
        // the real services: one facility for each site (a hospital's buildings together), in its biggest building
        int nb = r.bCount;
        boolean[] used = new boolean[nb];
        for (int i = 0; i < nb; i++) {
            int fk = facilityKind(r.bkind[i]);
            if (fk < 0 || used[i]) continue;
            String name = all.get(source.get(i)).name;
            List<Integer> site = new ArrayList<Integer>();
            for (int j = i; j < nb; j++) {
                if (used[j] || facilityKind(r.bkind[j]) != fk) continue;
                String nj = all.get(source.get(j)).name;
                float dx = r.bx[j] - r.bx[i], dy = r.by[j] - r.by[i];
                boolean same = j == i || source.get(j).equals(source.get(i)) || dx * dx + dy * dy < 40 * 40 && (name.equals(nj) || nj.length() == 0 || name.length() == 0)
                        || dx * dx + dy * dy < 100 * 100 && name.length() > 0 && name.equals(nj);
                if (same) {
                    site.add(j);
                    used[j] = true;
                }
            }
            int big = i;
            for (int j : site) if (r.bw[j] * r.bh[j] > r.bw[big] * r.bh[big]) big = j;
            if (fk == Region.F_HALL) {
                // one town hall to a place (a second hall stays a building)
                boolean have = false;
                for (Region.Facility f : r.facilities) have |= f.kind == fk && f.settlement == r.bset[big];
                if (have) continue;
            }
            facility(fk, big, site, name);
        }
        // stand-ins for the services the place doesn't map, in the city's buildings
        Region.Settlement city = r.city();
        int[][] needs = {{Region.F_POLICE, 20, 60}, {Region.F_HOSPITAL, 20, 70}, {Region.F_FIRE, 20, 70}, {Region.F_POWER, 75, 120},
                {Region.F_WATER, 70, 120}, {Region.F_PHONE, 20, 60}, {Region.F_FUEL, 50, 120}, {Region.F_FOODW, 60, 120},
                {Region.F_HALL, 0, 25}, {Region.F_DEPOT, 30, 80}, {Region.F_ARMORY, 40, 110}};
        for (int[] need : needs) {
            boolean have = false;
            for (Region.Facility f : r.facilities) have |= f.kind == need[0];
            if (have) continue;
            int b = standIn(city, need[1] / 100f, need[2] / 100f, used);
            if (b < 0) continue;
            used[b] = true;
            r.bkind[b] = (byte) standInKind(need[0]);
            r.broof[b] = Data.roof(r.bkind[b], rng, false);
            r.bres[b] = 0;
            List<Integer> site = new ArrayList<Integer>();
            site.add(b);
            facility(need[0], b, site, city.name + " " + Region.FNAMES[need[0]]);
        }
        park(city);
        // stations on the railway
        for (Region.Facility f : r.facilities)
            if (f.kind == Region.F_STATION && r.rails.nodeCount > 0) {
                int best = -1;
                float bd = 120 * 16f * 120 * 16f;
                for (int i = 0; i < r.rails.nodeCount; i++) {
                    float dx = r.rails.nx[i] - f.x, dy = r.rails.ny[i] - f.y, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        best = i;
                    }
                }
                f.railNode = best;
            }
    }

    private int nearestSettlement(int tx, int ty) {
        int best = 0;
        float bd = Float.MAX_VALUE;
        for (Region.Settlement s : r.settlements) {
            float d = (tx - s.cx) * (tx - s.cx) + (ty - s.cy) * (ty - s.cy);
            if (d < bd) {
                bd = d;
                best = s.id;
            }
        }
        return best;
    }

    private static int standInKind(int fk) {
        switch (fk) {
            case Region.F_POLICE: return Region.B_POLICE;
            case Region.F_HOSPITAL: return Region.B_HOSPITAL;
            case Region.F_FIRE: return Region.B_FIRE;
            case Region.F_POWER: return Region.B_POWER;
            case Region.F_WATER: return Region.B_WATER;
            case Region.F_PHONE: return Region.B_PHONE;
            case Region.F_FUEL: return Region.B_FUEL;
            case Region.F_FOODW: return Region.B_FOODW;
            case Region.F_HALL: return Region.B_HALL;
            case Region.F_DEPOT: return Region.B_DEPOT;
            case Region.F_ARMORY: return Region.B_ARMORY;
            default: return Region.B_OFFICE;
        }
    }

    /** The best plain building for a stand-in service: big enough, about the right distance from the middle. */
    private int standIn(Region.Settlement c, float dmin, float dmax, boolean[] used) {
        int best = -1;
        float bs = Float.MAX_VALUE;
        for (int i = 0; i < used.length; i++) {
            if (used[i]) continue;
            int k = r.bkind[i];
            if (k != Region.B_OFFICE && k != Region.B_SHOP && k != Region.B_WAREHOUSE && k != Region.B_APARTMENT && k != Region.B_MALL) continue;
            if (r.bw[i] < 3 || r.bh[i] < 3 || r.bw[i] * r.bh[i] < 12) continue;
            float dx = r.bx[i] + r.bw[i] / 2f - c.cx, dy = r.by[i] + r.bh[i] / 2f - c.cy;
            float d = (float) Math.sqrt(dx * dx + dy * dy) / Math.max(1, c.radius);
            float off = d < dmin ? dmin - d : d > dmax ? d - dmax : 0;
            // spread apart from the facilities already placed
            float far = 1e9f;
            for (Region.Facility f : r.facilities) {
                float fx = f.x / 16 - c.cx - dx, fy = f.y / 16 - c.cy - dy;
                far = Math.min(far, fx * fx + fy * fy);
            }
            float score = off * 100 - (float) Math.sqrt(Math.min(far, 1e4f)) * 0.2f - Math.min(40, r.bw[i] * r.bh[i]) * 0.05f
                    + (Rng.hash(m.id, i, 3) & 255) / 2560f;
            if (score < bs) {
                bs = score;
                best = i;
            }
        }
        return best;
    }

    private Region.Facility facility(int kind, int b, List<Integer> site, String name) {
        Region.Facility f = new Region.Facility();
        f.id = r.facilities.size();
        f.kind = kind;
        f.building = b;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int j : site) {
            x0 = Math.min(x0, r.bx[j]);
            y0 = Math.min(y0, r.by[j]);
            x1 = Math.max(x1, r.bx[j] + r.bw[j] - 1);
            y1 = Math.max(y1, r.by[j] + r.bh[j] - 1);
        }
        f.bx0 = Math.max(0, x0 - 2);
        f.by0 = Math.max(0, y0 - 2);
        f.bx1 = Math.min(S - 1, x1 + 2);
        f.by1 = Math.min(S - 1, y1 + 2);
        f.x = (r.bx[b] + r.bw[b] / 2f) * 16;
        f.y = (r.by[b] + r.bh[b] + 1) * 16 + 8;
        f.settlement = r.bset[b] >= 0 ? r.bset[b] : nearestSettlement(r.bx[b], r.by[b]);
        Region.Settlement s = r.settlements.get(f.settlement);
        f.name = name != null && name.length() > 0 ? name : s.name + " " + Region.FNAMES[kind];
        r.facilities.add(f);
        return f;
    }

    /** The city's park (the festival's): the biggest mapped park near the middle, or open ground there. */
    private void park(Region.Settlement c) {
        RealMap.Area best = null;
        double bs = 0;
        for (RealMap.Area a : m.areas) {
            if (a.kind != RealMap.A_PARK || a.rings.isEmpty()) continue;
            int[] p = a.rings.get(0);
            double ar = Math.abs(area(p));
            long sx = 0, sy = 0;
            for (int i = 0; i < p.length; i += 2) {
                sx += p[i];
                sy += p[i + 1];
            }
            float cx = sx / (p.length / 2f) / 4, cy = sy / (p.length / 2f) / 4;
            if (cx < 0 || cy < 0 || cx >= S || cy >= S) continue;
            float d = (float) Math.sqrt((cx - c.cx) * (cx - c.cx) + (cy - c.cy) * (cy - c.cy));
            double score = Math.min(ar, 40000) / (1 + d / Math.max(20, c.radius));
            if (score > bs) {
                bs = score;
                best = a;
            }
        }
        Region.Facility f = new Region.Facility();
        f.id = r.facilities.size();
        f.kind = Region.F_PARK;
        f.settlement = c.id;
        if (best != null) {
            int[] p = best.rings.get(0);
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
            for (int i = 0; i < p.length; i += 2) {
                x0 = Math.min(x0, p[i] / 4);
                x1 = Math.max(x1, p[i] / 4);
                y0 = Math.min(y0, p[i + 1] / 4);
                y1 = Math.max(y1, p[i + 1] / 4);
            }
            f.bx0 = Math.max(0, x0);
            f.by0 = Math.max(0, y0);
            f.bx1 = Math.min(S - 1, x1);
            f.by1 = Math.min(S - 1, y1);
            f.x = (f.bx0 + f.bx1) / 2f * 16 + 8;
            f.y = (f.by0 + f.by1) / 2f * 16 + 8;
        } else {
            f.bx0 = Math.max(0, c.cx - 4);
            f.by0 = Math.max(0, c.cy - 4);
            f.bx1 = Math.min(S - 1, c.cx + 4);
            f.by1 = Math.min(S - 1, c.cy + 4);
            f.x = c.cx * 16 + 8;
            f.y = c.cy * 16 + 8;
        }
        f.name = c.name + " " + Region.FNAMES[Region.F_PARK];
        r.facilities.add(f);
    }

    // ------------------------------------------------------------------ networks and states

    private void networks() {
        r.gridCount = network(Region.F_POWER, 0);
        r.waterCount = network(Region.F_WATER, 1);
        r.phoneCount = network(Region.F_PHONE, 2);
        for (Region.Facility f : r.facilities) {
            f.node = r.roads.nearestNode(f.x, f.y, 900);
            if (f.node < 0) f.node = r.roads.nearestNode(f.x, f.y, S * 16f);
            if (f.grid < 0 && f.settlement >= 0 && f.kind != Region.F_POWER) f.grid = r.settlements.get(f.settlement).grid;
        }
    }

    private int network(int kind, int which) {
        List<Region.Facility> plants = new ArrayList<Region.Facility>();
        for (Region.Facility f : r.facilities) if (f.kind == kind) plants.add(f);
        for (int i = 0; i < plants.size(); i++) {
            plants.get(i).network = i;
            if (which == 0) plants.get(i).grid = i;
        }
        for (Region.Settlement s : r.settlements) {
            float bd = Float.MAX_VALUE;
            int best = -1;
            for (Region.Facility p : plants) {
                float dx = p.x / 16 - s.cx, dy = p.y / 16 - s.cy, d = dx * dx + dy * dy;
                if (d < bd) {
                    bd = d;
                    best = p.network;
                }
            }
            if (which == 0) s.grid = best;
            else if (which == 1) s.water = best;
            else s.phone = best;
        }
        return plants.size();
    }

    private void states() {
        Region.State st = new Region.State();
        st.id = 0;
        st.capitalCity = r.city().id;
        st.name = Names.state(rng);
        r.states.add(st);
        for (Region.Settlement s : r.settlements) s.state = 0;
    }
}
