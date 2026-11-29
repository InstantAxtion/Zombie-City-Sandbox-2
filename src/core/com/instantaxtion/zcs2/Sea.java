package com.instantaxtion.zcs2;

import java.util.Arrays;

/**
 * Ways over the water of a nation, for boats: a search on the coarse cells (wet ones only, keeping off the shore where
 * there's room), pulled straight where the water allows and rounded into a smooth curve. A route never crosses land.
 */
public final class Sea {
    private Sea() {
    }

    /** Coarse cells from the nearest dry one (capped at 15), for one nation (worked out once). */
    private static final java.util.WeakHashMap<Nation, byte[]> SHORE = new java.util.WeakHashMap<Nation, byte[]>();

    static synchronized byte[] shore(Nation n) {
        byte[] d = SHORE.get(n);
        if (d != null) return d;
        int cw = n.cw, nc = cw * cw;
        d = new byte[nc];
        int[] q = new int[nc];
        int h = 0, t = 0;
        Arrays.fill(d, (byte) 15);
        for (int i = 0; i < nc; i++)
            if (!Nation.wet(n.cover[i])) {
                d[i] = 0;
                q[t++] = i;
            }
        while (h < t) {
            int c = q[h++], x = c % cw, y = c / cw;
            if (d[c] >= 14) continue;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || ny < 0 || nx >= cw || ny >= cw) continue;
                int m = ny * cw + nx;
                if (d[m] > d[c] + 1) {
                    d[m] = (byte) (d[c] + 1);
                    q[t++] = m;
                }
            }
        }
        SHORE.put(n, d);
        return d;
    }

    private static final java.util.WeakHashMap<Nation, boolean[]> OCEAN = new java.util.WeakHashMap<Nation, boolean[]>();

    /** The sea: water cells joined to the map's edge (not a lake). */
    static synchronized boolean[] ocean(Nation n) {
        boolean[] o = OCEAN.get(n);
        if (o != null) return o;
        int cw = n.cw, nc = cw * cw;
        o = new boolean[nc];
        int[] q = new int[nc];
        int h = 0, t = 0;
        for (int i = 0; i < cw; i++)
            for (int c : new int[]{i, (cw - 1) * cw + i, i * cw, i * cw + cw - 1})
                if (!o[c] && Nation.wet(n.cover[c])) {
                    o[c] = true;
                    q[t++] = c;
                }
        while (h < t) {
            int c = q[h++], x = c % cw, y = c / cw;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || ny < 0 || nx >= cw || ny >= cw) continue;
                int m = ny * cw + nx;
                if (!o[m] && Nation.wet(n.cover[m])) {
                    o[m] = true;
                    q[t++] = m;
                }
            }
        }
        OCEAN.put(n, o);
        return o;
    }

    /** True if coarse cell (cx, cy) is open water. */
    public static boolean water(Nation n, int cx, int cy) {
        return cx >= 0 && cy >= 0 && cx < n.cw && cy < n.cw && Nation.wet(n.cover[cy * n.cw + cx]);
    }

    /** The nearest water cell to tile (tx, ty) within r cells, as {cx, cy}, or null. */
    public static int[] nearestWater(Nation n, float tx, float ty, int r) {
        int x0 = (int) (tx / Nation.CELL), y0 = (int) (ty / Nation.CELL);
        int[] best = null;
        float bd = Float.MAX_VALUE;
        for (int dy = -r; dy <= r; dy++)
            for (int dx = -r; dx <= r; dx++) {
                if (!water(n, x0 + dx, y0 + dy)) continue;
                float d = dx * dx + dy * dy;
                if (d < bd) {
                    bd = d;
                    best = new int[]{x0 + dx, y0 + dy};
                }
            }
        return best;
    }

    /**
     * A way over the water from (ax, ay) to (bx, by) (px, each at or near the water: a pier's end), as px points
     * {x0, y0, x1, y1, ...} from the one to the other, or null if the water doesn't join them.
     */
    public static float[] route(Nation n, float ax, float ay, float bx, float by) {
        int[] a = nearestWater(n, ax / Tile.SIZE, ay / Tile.SIZE, 6), b = nearestWater(n, bx / Tile.SIZE, by / Tile.SIZE, 6);
        if (a == null || b == null) return null;
        // a box round the two ends first (most crossings are short); the wide one only if the water leaves it
        float[] r = search(n, ax, ay, bx, by, a, b, 40 + (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1])) / 2);
        return r != null ? r : search(n, ax, ay, bx, by, a, b, 400);
    }

    private static float[] search(Nation n, float ax, float ay, float bx, float by, int[] a, int[] b, int m) {
        byte[] shore = shore(n);
        int cw = n.cw;
        int x0 = Math.max(0, Math.min(a[0], b[0]) - m), x1 = Math.min(cw - 1, Math.max(a[0], b[0]) + m);
        int y0 = Math.max(0, Math.min(a[1], b[1]) - m), y1 = Math.min(cw - 1, Math.max(a[1], b[1]) + m);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1, nb = bw * bh;
        float[] g = new float[nb];
        Arrays.fill(g, Float.MAX_VALUE);
        int[] from = new int[nb];
        int[] heap = new int[nb + 1];
        float[] hk = new float[nb + 1];
        int hs = 0;
        int start = (a[1] - y0) * bw + a[0] - x0, goal = (b[1] - y0) * bw + b[0] - x0;
        g[start] = 0;
        from[start] = start;
        // (a binary heap of cells by cost so far plus the straight distance left)
        heap[hs] = start;
        hk[hs++] = 0;
        boolean[] done = new boolean[nb];
        while (hs > 0) {
            int c = heap[0];
            hs--;
            if (hs > 0) {
                int lc = heap[hs];
                float lk = hk[hs];
                int i = 0;
                while (true) {
                    int l = i * 2 + 1;
                    if (l >= hs) break;
                    if (l + 1 < hs && hk[l + 1] < hk[l]) l++;
                    if (hk[l] >= lk) break;
                    heap[i] = heap[l];
                    hk[i] = hk[l];
                    i = l;
                }
                heap[i] = lc;
                hk[i] = lk;
            }
            if (done[c]) continue;
            done[c] = true;
            if (c == goal) break;
            int cx = c % bw, cy = c / bw;
            for (int k = 0; k < 8; k++) {
                int dx = k < 3 ? k - 1 : k < 5 ? (k == 3 ? -1 : 1) : k - 6, dy = k < 3 ? -1 : k < 5 ? 0 : 1;
                int nx = cx + dx, ny = cy + dy;
                if (nx < 0 || ny < 0 || nx >= bw || ny >= bh) continue;
                int mi = ny * bw + nx, gi = (ny + y0) * cw + nx + x0;
                if (done[mi] || !Nation.wet(n.cover[gi])) continue;
                // (no corner cut past land)
                if (dx != 0 && dy != 0 && (!Nation.wet(n.cover[(cy + y0) * cw + nx + x0]) || !Nation.wet(n.cover[(ny + y0) * cw + cx + x0]))) continue;
                float step = dx != 0 && dy != 0 ? 1.414f : 1, sd = shore[gi];
                float cost = g[c] + step * (1 + (sd < 4 ? (4 - sd) * 0.8f : 0));
                if (cost >= g[mi]) continue;
                g[mi] = cost;
                from[mi] = c;
                float hx = nx - (b[0] - x0), hy = ny - (b[1] - y0);
                float key = cost + (float) Math.sqrt(hx * hx + hy * hy);
                int i = hs++;
                while (i > 0) {
                    int p = (i - 1) / 2;
                    if (hk[p] <= key) break;
                    heap[i] = heap[p];
                    hk[i] = hk[p];
                    i = p;
                }
                heap[i] = mi;
                hk[i] = key;
            }
        }
        if (!done[goal]) return null;
        int len = 1;
        for (int c = goal; c != start; c = from[c]) len++;
        float[] cells = new float[len * 2];
        int k = len - 1;
        for (int c = goal; ; c = from[c]) {
            cells[k * 2] = c % bw + x0 + 0.5f;
            cells[k * 2 + 1] = c / bw + y0 + 0.5f;
            k--;
            if (c == start) break;
        }
        // pulled straight: from each point, as far along as open water (a cell off the shore) is seen
        float[] pull = new float[cells.length + 4];
        int pn = 0;
        pull[pn++] = cells[0];
        pull[pn++] = cells[1];
        int i = 0;
        while (i < len - 1) {
            // (the far end if it's in sight, else the furthest point reached before the sight line first fails)
            int j = len - 1;
            if (!clear(n, cells[i * 2], cells[i * 2 + 1], cells[j * 2], cells[j * 2 + 1])) {
                j = i + 1;
                while (j + 1 < len && clear(n, cells[i * 2], cells[i * 2 + 1], cells[j * 2 + 2], cells[j * 2 + 3])) j++;
            }
            pull[pn++] = cells[j * 2];
            pull[pn++] = cells[j * 2 + 1];
            i = j;
        }
        // rounded: corners cut (Chaikin), each cut kept only where the water allows
        float[] pts = Arrays.copyOf(pull, pn);
        for (int it = 0; it < 3; it++) pts = chaikin(n, pts);
        // in px, from the real ends
        float[] out = new float[pts.length + 4];
        out[0] = ax;
        out[1] = ay;
        for (int q = 0; q < pts.length; q++) out[q + 2] = pts[q] * Nation.CELL * Tile.SIZE;
        out[out.length - 2] = bx;
        out[out.length - 1] = by;
        return out;
    }

    private static float[] chaikin(Nation n, float[] p) {
        int np = p.length / 2;
        if (np < 3) return p;
        float[] o = new float[(np - 1) * 4 + 4];
        int k = 0;
        o[k++] = p[0];
        o[k++] = p[1];
        for (int i = 0; i + 1 < np; i++) {
            float ax = p[i * 2], ay = p[i * 2 + 1], bx = p[i * 2 + 2], by = p[i * 2 + 3];
            float qx = ax * 0.75f + bx * 0.25f, qy = ay * 0.75f + by * 0.25f, rx = ax * 0.25f + bx * 0.75f, ry = ay * 0.25f + by * 0.75f;
            if (i > 0) {
                o[k++] = qx;
                o[k++] = qy;
            }
            if (i + 2 < np) {
                o[k++] = rx;
                o[k++] = ry;
            }
        }
        o[k++] = p[p.length - 2];
        o[k++] = p[p.length - 1];
        float[] r = Arrays.copyOf(o, k);
        // keep the cut only if the new segments are all over water
        for (int i = 0; i + 3 < k; i += 2) if (!clearAny(n, r[i], r[i + 1], r[i + 2], r[i + 3])) return p;
        return r;
    }

    /** The straight line between two cell positions keeps to water at least a cell off the shore. */
    private static boolean clear(Nation n, float ax, float ay, float bx, float by) {
        byte[] shore = shore(n);
        int steps = (int) (Math.hypot(bx - ax, by - ay) * 3) + 1;
        for (int i = 0; i <= steps; i++) {
            int x = (int) (ax + (bx - ax) * i / steps), y = (int) (ay + (by - ay) * i / steps);
            if (!water(n, x, y)) return false;
            if (shore[y * n.cw + x] < 2 && i > 0 && i < steps) return false;
        }
        return true;
    }

    /** The straight line keeps to water. */
    private static boolean clearAny(Nation n, float ax, float ay, float bx, float by) {
        int steps = (int) (Math.hypot(bx - ax, by - ay) * 3) + 1;
        for (int i = 0; i <= steps; i++) if (!water(n, (int) (ax + (bx - ax) * i / steps), (int) (ay + (by - ay) * i / steps))) return false;
        return true;
    }

    /** Length of a px polyline. */
    public static float length(float[] p) {
        float l = 0;
        for (int i = 0; i + 3 < p.length; i += 2) l += (float) Math.hypot(p[i + 2] - p[i], p[i + 3] - p[i + 1]);
        return l;
    }

    /** The point a distance d along a px polyline: {x, y, heading x, heading y}. */
    public static float[] at(float[] p, float d) {
        for (int i = 0; i + 3 < p.length; i += 2) {
            float sl = (float) Math.hypot(p[i + 2] - p[i], p[i + 3] - p[i + 1]);
            if (d <= sl || i + 4 >= p.length) {
                float u = sl > 0 ? Math.max(0, Math.min(1, d / sl)) : 0;
                return new float[]{p[i] + (p[i + 2] - p[i]) * u, p[i + 1] + (p[i + 3] - p[i + 1]) * u, p[i + 2] - p[i], p[i + 3] - p[i + 1]};
            }
            d -= sl;
        }
        return new float[]{p[0], p[1], 1, 0};
    }
}
