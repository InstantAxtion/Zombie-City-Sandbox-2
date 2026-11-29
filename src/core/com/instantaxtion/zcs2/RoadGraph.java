package com.instantaxtion.zcs2;

import java.util.Arrays;

/**
 * The road network as a graph (junctions and the roads between them). Vehicles route and drive on this graph,
 * never on tiles, so they cannot wander off a road or get lost in a tile search.
 */
public final class RoadGraph {
    public static final byte STREET = 0, AVENUE = 1, HIGHWAY = 2;
    private static final float[] KIND_SPEED = {1f, 1.15f, 1.7f};

    public int nodeCount, edgeCount;
    public float[] nx = new float[256], ny = new float[256];
    public short[] nset = new short[256];
    public int[] ea = new int[256], eb = new int[256];
    public float[] elen = new float[256], epen = new float[256];
    public byte[] ekind = new byte[256];
    public boolean[] ebridge = new boolean[256], ealive = new boolean[256];
    /** Half the road's width in px (vehicles keep to their own side of it). */
    public float[] ehalf = new float[256];
    public int[] adjStart, adjEdge;

    private int[] bucketStart, bucketNode;
    private int bw, bh;
    /** Node bucket side in px: 256 on today's maps (so searches visit nodes in the same order as always), 2,048 on national maps. */
    private int bucketPx = 256;
    /** Worlds wider than this (px) are national maps and get the coarser node buckets. */
    public static final int NATIONAL_PX = 65536;
    /** Duplicate-edge index: (smaller node, larger node) to edge. Dropped by finish() and rebuilt if edges are added later. */
    private LongIntMap dup;

    /**
     * Raised by every change that can change a route (a junction or road added, a road dead or alive, a barricade
     * penalty set or lifted): long routes are kept until it changes, so asking again gives the very same answer.
     */
    public int version;

    public void changed() {
        version++;
    }

    private final java.util.HashMap<Long, int[]> routes = new java.util.HashMap<Long, int[]>();
    private int routesVersion = -1;
    /** Long routes answered from the cache, for probes. */
    public long routeHits;
    /** Long trips planned (route2), their total and longest time in ns (for probes). */
    public long route2Calls, route2Ns, route2Worst, fallbacks, fallGather;

    public int addNode(float x, float y, int settlement) {
        version++;
        if (nodeCount == nx.length) {
            int n = nx.length * 2;
            nx = Arrays.copyOf(nx, n);
            ny = Arrays.copyOf(ny, n);
            nset = Arrays.copyOf(nset, n);
        }
        nx[nodeCount] = x;
        ny[nodeCount] = y;
        nset[nodeCount] = (short) settlement;
        return nodeCount++;
    }

    public int addEdge(int a, int b, byte kind, float halfWidth) {
        version++;
        if (a == b) return -1;
        if (dup == null) {
            dup = new LongIntMap(Math.max(16, edgeCount * 2));
            for (int e = 0; e < edgeCount; e++) if (dup.get(pairKey(ea[e], eb[e])) < 0) dup.put(pairKey(ea[e], eb[e]), e);
        }
        long key = pairKey(a, b);
        int have = dup.get(key);
        if (have >= 0) return have;
        dup.put(key, edgeCount);
        if (edgeCount == ea.length) {
            int n = ea.length * 2;
            ea = Arrays.copyOf(ea, n);
            eb = Arrays.copyOf(eb, n);
            elen = Arrays.copyOf(elen, n);
            epen = Arrays.copyOf(epen, n);
            ekind = Arrays.copyOf(ekind, n);
            ebridge = Arrays.copyOf(ebridge, n);
            ealive = Arrays.copyOf(ealive, n);
            ehalf = Arrays.copyOf(ehalf, n);
        }
        ea[edgeCount] = a;
        eb[edgeCount] = b;
        float dx = nx[b] - nx[a], dy = ny[b] - ny[a];
        elen[edgeCount] = (float) Math.sqrt(dx * dx + dy * dy);
        ekind[edgeCount] = kind;
        ealive[edgeCount] = true;
        ehalf[edgeCount] = halfWidth;
        return edgeCount++;
    }

    private static long pairKey(int a, int b) {
        return a < b ? ((long) a << 32) | (b & 0xFFFFFFFFL) : ((long) b << 32) | (a & 0xFFFFFFFFL);
    }

    /** Builds the adjacency lists and the node lookup grid. Call after adding everything. */
    public void finish(int worldPx) {
        dup = null;
        bucketPx = worldPx > NATIONAL_PX ? 2048 : 256;
        int[] deg = new int[nodeCount + 1];
        for (int e = 0; e < edgeCount; e++) {
            deg[ea[e]]++;
            deg[eb[e]]++;
        }
        adjStart = new int[nodeCount + 1];
        for (int i = 0; i < nodeCount; i++) adjStart[i + 1] = adjStart[i] + deg[i];
        adjEdge = new int[adjStart[nodeCount]];
        int[] fill = Arrays.copyOf(adjStart, nodeCount);
        for (int e = 0; e < edgeCount; e++) {
            adjEdge[fill[ea[e]]++] = e;
            adjEdge[fill[eb[e]]++] = e;
        }
        bw = worldPx / bucketPx + 1;
        bh = bw;
        int[] cnt = new int[bw * bh + 1];
        for (int i = 0; i < nodeCount; i++) cnt[bucket(nx[i], ny[i])]++;
        bucketStart = new int[bw * bh + 1];
        for (int i = 0; i < bw * bh; i++) bucketStart[i + 1] = bucketStart[i] + cnt[i];
        bucketNode = new int[nodeCount];
        int[] f2 = Arrays.copyOf(bucketStart, bw * bh);
        for (int i = 0; i < nodeCount; i++) bucketNode[f2[bucket(nx[i], ny[i])]++] = i;
        g = new float[nodeCount];
        prev = new int[nodeCount];
        stamp = new int[nodeCount];
        heap = new int[nodeCount + 1];
        hkey = new float[nodeCount + 1];
        closed = new int[nodeCount];
    }

    private int bucket(float x, float y) {
        int cx = Math.max(0, Math.min(bw - 1, (int) (x / bucketPx)));
        int cy = Math.max(0, Math.min(bh - 1, (int) (y / bucketPx)));
        return cy * bw + cx;
    }

    public int other(int e, int n) {
        return ea[e] == n ? eb[e] : ea[e];
    }

    public boolean nodeLive(int n) {
        for (int i = adjStart[n]; i < adjStart[n + 1]; i++) if (ealive[adjEdge[i]]) return true;
        return false;
    }

    /** The nearest junction with at least one usable road, or -1 if none within maxDist. */
    public int nearestNode(float x, float y, float maxDist) {
        int best = -1;
        float bd = maxDist * maxDist;
        int r = (int) (maxDist / bucketPx) + 1;
        int cx = (int) (x / bucketPx), cy = (int) (y / bucketPx);
        for (int by = Math.max(0, cy - r); by <= Math.min(bh - 1, cy + r); by++)
            for (int bx = Math.max(0, cx - r); bx <= Math.min(bw - 1, cx + r); bx++) {
                int b = by * bw + bx;
                for (int i = bucketStart[b]; i < bucketStart[b + 1]; i++) {
                    int n = bucketNode[i];
                    float dx = nx[n] - x, dy = ny[n] - y, d = dx * dx + dy * dy;
                    if (d < bd && nodeLive(n)) {
                        bd = d;
                        best = n;
                    }
                }
            }
        return best;
    }

    /** The junction nearest (x, y) within maxDist whether or not any of its roads is usable, or -1. */
    public int nodeAt(float x, float y, float maxDist) {
        int best = -1;
        float bd = maxDist * maxDist;
        int r = (int) (maxDist / bucketPx) + 1;
        int cx = (int) (x / bucketPx), cy = (int) (y / bucketPx);
        for (int by = Math.max(0, cy - r); by <= Math.min(bh - 1, cy + r); by++)
            for (int bx = Math.max(0, cx - r); bx <= Math.min(bw - 1, cx + r); bx++) {
                int b = by * bw + bx;
                for (int i = bucketStart[b]; i < bucketStart[b + 1]; i++) {
                    int n = bucketNode[i];
                    float dx = nx[n] - x, dy = ny[n] - y, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        best = n;
                    }
                }
            }
        return best;
    }

    public int edgeBetween(int a, int b) {
        for (int i = adjStart[a]; i < adjStart[a + 1]; i++) {
            int e = adjEdge[i];
            if (other(e, a) == b) return e;
        }
        return -1;
    }

    public float edgeSpeed(int e) {
        return KIND_SPEED[ekind[e]];
    }

    // ---- A* ----
    private float[] g, hkey;
    private int[] prev, stamp, heap, closed;
    private int cur, hn;
    /** Junctions searched, for the performance probe. */
    public long searched;

    /**
     * The junctions from a to b (both included), or null if b can't be reached. A national graph (with levels built)
     * takes long trips through the two-level search (route2); today's maps always use plain A*.
     */
    public int[] route(int a, int b) {
        // a national graph: no search at all between pieces the roads don't join (a blown bridge, an island), where
        // A* used to search the whole of a's piece of the country to say so (a second or more, every time the roads
        // changed); the answer is the same null
        if (l1Of != null && a >= 0 && b >= 0 && a != b && component(a) != component(b)) return null;
        if (l1Of != null && a >= 0 && b >= 0 && a != b && h(a, b) >= shortTrip) {
            // a national trip: refugee columns, convoys and formations ask the same few town-to-town routes again
            // and again (each a two-level search of tens of milliseconds); the answer is kept until the roads change
            if (routesVersion != version || routes.size() > 4096) {
                routes.clear();
                routesVersion = version;
            }
            Long k = (long) a << 32 | b;
            int[] r = routes.get(k);
            if (r == null && !routes.containsKey(k)) {
                long t0 = System.nanoTime();
                r = route2(a, b);
                long dt = System.nanoTime() - t0;
                route2Calls++;
                route2Ns += dt;
                if (dt > route2Worst) route2Worst = dt;
                routes.put(k, r);
            } else routeHits++;
            return r == null ? null : r.clone();
        }
        return astar(a, b);
    }

    private int[] comp, compQ;
    private int compVersion = -1, compNodes = -1;

    /** The piece of the network (over live roads) junction n is in, worked out again whenever the roads change. */
    private synchronized int component(int n) {
        if (comp == null || compVersion != version || compNodes != nodeCount) {
            if (comp == null || comp.length < nodeCount) comp = new int[nodeCount];
            Arrays.fill(comp, 0, nodeCount, -1);
            if (compQ == null || compQ.length < nodeCount) compQ = new int[nodeCount];
            int[] q = compQ;
            int label = 0;
            for (int s = 0; s < nodeCount; s++) {
                if (comp[s] >= 0) continue;
                int h = 0, t = 0;
                q[t++] = s;
                comp[s] = label;
                while (h < t) {
                    int x = q[h++];
                    for (int i = adjStart[x]; i < adjStart[x + 1]; i++) {
                        int e = adjEdge[i];
                        if (!ealive[e]) continue;
                        int y = other(e, x);
                        if (comp[y] < 0) {
                            comp[y] = label;
                            q[t++] = y;
                        }
                    }
                }
                label++;
            }
            compVersion = version;
            compNodes = nodeCount;
        }
        return n < nodeCount ? comp[n] : -1;
    }

    /**
     * Would route(a, b) be cheap now: a short trip (plain A*), or a long one already planned since the roads last
     * changed? Callers that can wait a step (supply convoys) plan at most one new long trip a step with it.
     */
    public boolean routeReady(int a, int b) {
        if (l1Of == null || a < 0 || b < 0 || a == b || h(a, b) < shortTrip) return true;
        return routesVersion == version && routes.containsKey((long) a << 32 | b);
    }

    /** Plain A* over every road. */
    public int[] astar(int a, int b) {
        if (a < 0 || b < 0) return null;
        if (a == b) return new int[]{a};
        cur++;
        if (cur == Integer.MAX_VALUE) {
            Arrays.fill(stamp, 0);
            Arrays.fill(closed, 0);
            cur = 1;
        }
        hn = 0;
        g[a] = 0;
        prev[a] = -1;
        stamp[a] = cur;
        push(a, h(a, b));
        float vmax = KIND_SPEED[HIGHWAY];
        while (hn > 0) {
            int n = pop();
            if (closed[n] == cur) continue;
            closed[n] = cur;
            searched++;
            if (n == b) break;
            for (int i = adjStart[n]; i < adjStart[n + 1]; i++) {
                int e = adjEdge[i];
                if (!ealive[e]) continue;
                int m = other(e, n);
                if (closed[m] == cur) continue;
                float c = g[n] + elen[e] / KIND_SPEED[ekind[e]] + epen[e];
                if (stamp[m] != cur || c < g[m]) {
                    stamp[m] = cur;
                    g[m] = c;
                    prev[m] = n;
                    push(m, c + h(m, b) / vmax);
                }
            }
        }
        if (stamp[b] != cur || closed[b] != cur) return null;
        int len = 1;
        for (int n = b; prev[n] >= 0; n = prev[n]) len++;
        int[] out = new int[len];
        int i = len - 1;
        for (int n = b; n >= 0; n = prev[n]) {
            out[i--] = n;
            if (n == a) break;
        }
        return out;
    }

    private float h(int a, int b) {
        float dx = nx[a] - nx[b], dy = ny[a] - ny[b];
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void push(int n, float k) {
        int i = ++hn;
        heap[i] = n;
        hkey[i] = k;
        while (i > 1 && hkey[i >> 1] > hkey[i]) {
            swap(i, i >> 1);
            i >>= 1;
        }
        if (hn >= heap.length - 1) {
            heap = Arrays.copyOf(heap, heap.length * 2);
            hkey = Arrays.copyOf(hkey, hkey.length * 2);
        }
    }

    private int pop() {
        int top = heap[1];
        heap[1] = heap[hn];
        hkey[1] = hkey[hn];
        hn--;
        int i = 1;
        while (true) {
            int l = i * 2, r = l + 1, m = i;
            if (l <= hn && hkey[l] < hkey[m]) m = l;
            if (r <= hn && hkey[r] < hkey[m]) m = r;
            if (m == i) break;
            swap(i, m);
            i = m;
        }
        return top;
    }

    private void swap(int a, int b) {
        int t = heap[a];
        heap[a] = heap[b];
        heap[b] = t;
        float k = hkey[a];
        hkey[a] = hkey[b];
        hkey[b] = k;
    }

    /** How many junctions can be reached from n (for tests: the network should be one piece). */
    public int reachable(int n) {
        boolean[] seen = new boolean[nodeCount];
        int[] q = new int[nodeCount];
        int h = 0, t = 0;
        q[t++] = n;
        seen[n] = true;
        while (h < t) {
            int a = q[h++];
            for (int i = adjStart[a]; i < adjStart[a + 1]; i++) {
                int e = adjEdge[i];
                if (!ealive[e]) continue;
                int b = other(e, a);
                if (!seen[b]) {
                    seen[b] = true;
                    q[t++] = b;
                }
            }
        }
        return t;
    }

    // ------------------------------------------------------------------ national maps
    // Everything below is used only by national maps (NationGen); today's maps never call it.

    /**
     * Drops the edges marked in 'drop' (before finish(): a national graph being built), keeping the others in order.
     * Returns each old edge's new id (-1 if dropped).
     */
    public int[] removeEdges(boolean[] drop) {
        int[] map = new int[edgeCount];
        int k = 0;
        for (int e = 0; e < edgeCount; e++) {
            if (drop[e]) {
                map[e] = -1;
                continue;
            }
            map[e] = k;
            ea[k] = ea[e];
            eb[k] = eb[e];
            elen[k] = elen[e];
            epen[k] = epen[e];
            ekind[k] = ekind[e];
            ebridge[k] = ebridge[e];
            ealive[k] = ealive[e];
            ehalf[k] = ehalf[e];
            k++;
        }
        edgeCount = k;
        dup = null;
        version++;
        return map;
    }

    /** Shrinks every array to exactly what is used (a national graph is built once and then only read). */
    public void trim() {
        nx = Arrays.copyOf(nx, Math.max(1, nodeCount));
        ny = Arrays.copyOf(ny, Math.max(1, nodeCount));
        nset = Arrays.copyOf(nset, Math.max(1, nodeCount));
        int n = Math.max(1, edgeCount);
        ea = Arrays.copyOf(ea, n);
        eb = Arrays.copyOf(eb, n);
        elen = Arrays.copyOf(elen, n);
        epen = Arrays.copyOf(epen, n);
        ekind = Arrays.copyOf(ekind, n);
        ebridge = Arrays.copyOf(ebridge, n);
        ealive = Arrays.copyOf(ealive, n);
        ehalf = Arrays.copyOf(ehalf, n);
    }

    // ---- edges by chunk: which roads to draw into a chunk, and which to check for barricades ----
    public int chunkPx, chunkW;
    public int[] chunkEdgeStart, chunkEdge;

    /** Buckets every edge into each chunk (chunkPx square) its road surface touches. */
    public void buildEdgeBuckets(int worldPx, int chunkPx) {
        this.chunkPx = chunkPx;
        chunkW = (worldPx + chunkPx - 1) / chunkPx;
        int nc = chunkW * chunkW;
        int[] cnt = new int[nc + 1];
        for (int pass = 0; pass < 2; pass++) {
            for (int e = 0; e < edgeCount; e++) {
                float ax = nx[ea[e]], ay = ny[ea[e]], bx = nx[eb[e]], by = ny[eb[e]], m = Math.max(ehalf[e], ChunkGen.BULB) + 1; // (a dead end's turning circle reaches further than a street)
                int x0 = clampC((int) ((Math.min(ax, bx) - m) / chunkPx)), x1 = clampC((int) ((Math.max(ax, bx) + m) / chunkPx));
                int y0 = clampC((int) ((Math.min(ay, by) - m) / chunkPx)), y1 = clampC((int) ((Math.max(ay, by) + m) / chunkPx));
                boolean straight = x0 == x1 || y0 == y1;
                for (int cy = y0; cy <= y1; cy++)
                    for (int cx = x0; cx <= x1; cx++) {
                        if (!straight && segRectDist(ax, ay, bx, by, cx * chunkPx, cy * chunkPx, chunkPx) > m) continue;
                        int c = cy * chunkW + cx;
                        if (pass == 0) cnt[c]++;
                        else chunkEdge[cnt[c]++] = e;
                    }
            }
            if (pass == 0) {
                chunkEdgeStart = new int[nc + 1];
                for (int i = 0; i < nc; i++) chunkEdgeStart[i + 1] = chunkEdgeStart[i] + cnt[i];
                chunkEdge = new int[chunkEdgeStart[nc]];
                System.arraycopy(chunkEdgeStart, 0, cnt, 0, nc);
            }
        }
    }

    private int clampC(int v) {
        return v < 0 ? 0 : v >= chunkW ? chunkW - 1 : v;
    }

    /** The distance from segment a-b to the square at (x0, y0) of side s (0 if they touch). */
    private static float segRectDist(float ax, float ay, float bx, float by, float x0, float y0, float s) {
        float x1 = x0 + s, y1 = y0 + s;
        // Liang-Barsky: does the segment cross the square?
        float t0 = 0, t1 = 1, dx = bx - ax, dy = by - ay;
        float[] p = {-dx, dx, -dy, dy}, q = {ax - x0, x1 - ax, ay - y0, y1 - ay};
        boolean hit = true;
        for (int i = 0; i < 4 && hit; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) hit = false;
            } else {
                float r = q[i] / p[i];
                if (p[i] < 0) t0 = Math.max(t0, r);
                else t1 = Math.min(t1, r);
                if (t0 > t1) hit = false;
            }
        }
        if (hit) return 0;
        float d = Math.min(ptRect(ax, ay, x0, y0, x1, y1), ptRect(bx, by, x0, y0, x1, y1));
        d = Math.min(d, Math.min(ptSeg(x0, y0, ax, ay, bx, by), ptSeg(x1, y0, ax, ay, bx, by)));
        return Math.min(d, Math.min(ptSeg(x0, y1, ax, ay, bx, by), ptSeg(x1, y1, ax, ay, bx, by)));
    }

    private static float ptRect(float x, float y, float x0, float y0, float x1, float y1) {
        float dx = Math.max(Math.max(x0 - x, 0), x - x1), dy = Math.max(Math.max(y0 - y, 0), y - y1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static float ptSeg(float x, float y, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        float t = l2 <= 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / l2));
        float px = ax + dx * t - x, py = ay + dy * t - y;
        return (float) Math.sqrt(px * px + py * py);
    }

    /** How many edges touch chunk (cx, cy); they are chunkEdge[chunkEdgeStart[cy * chunkW + cx] ...]. */
    public int chunkEdges(int cx, int cy) {
        int c = cy * chunkW + cx;
        return chunkEdgeStart[c + 1] - chunkEdgeStart[c];
    }

    // ---- junctions by chunk and by settlement (national maps: bounded searches instead of every junction) ----
    private int[] nodeChunkStart, nodeChunk, nodeSetStart, nodeSet;
    private int nodeChunkPx, nodeChunkW;

    /** The junctions in chunk (cx, cy) of side chunkPx, ascending: nodesInChunk()[from..to). Built on first use. */
    public synchronized int[] nodeChunks(int chunkPx) {
        if (nodeChunk == null || nodeChunkPx != chunkPx) {
            float maxX = 0;
            for (int i = 0; i < nodeCount; i++) maxX = Math.max(maxX, Math.max(nx[i], ny[i]));
            nodeChunkPx = chunkPx;
            nodeChunkW = (int) (maxX / chunkPx) + 2;
            int nc = nodeChunkW * nodeChunkW;
            int[] cnt = new int[nc + 1];
            for (int i = 0; i < nodeCount; i++) cnt[nodeChunkOf(nx[i], ny[i]) + 1]++;
            for (int c = 0; c < nc; c++) cnt[c + 1] += cnt[c];
            nodeChunkStart = cnt.clone();
            nodeChunk = new int[nodeCount];
            for (int i = 0; i < nodeCount; i++) nodeChunk[cnt[nodeChunkOf(nx[i], ny[i])]++] = i;
        }
        return nodeChunk;
    }

    private int nodeChunkOf(float x, float y) {
        int cx = Math.max(0, Math.min(nodeChunkW - 1, (int) (x / nodeChunkPx))), cy = Math.max(0, Math.min(nodeChunkW - 1, (int) (y / nodeChunkPx)));
        return cy * nodeChunkW + cx;
    }

    /** Where chunk (cx, cy)'s junctions start in nodeChunks(chunkPx) (call that first); end is the next chunk's start. */
    public int nodeChunkFrom(int cx, int cy) {
        if (cx < 0 || cy < 0 || cx >= nodeChunkW || cy >= nodeChunkW) return 0;
        return nodeChunkStart[cy * nodeChunkW + cx];
    }

    public int nodeChunkTo(int cx, int cy) {
        if (cx < 0 || cy < 0 || cx >= nodeChunkW || cy >= nodeChunkW) return 0;
        return nodeChunkStart[cy * nodeChunkW + cx + 1];
    }

    /** How many junctions settlement st has (nset). */
    public int nodesOfCount(int st) {
        nodesOfIndex();
        if (st < 0 || st + 1 >= nodeSetStart.length) return 0;
        return nodeSetStart[st + 1] - nodeSetStart[st];
    }

    /** Settlement st's k-th junction (ascending). */
    public int nodeOf(int st, int k) {
        return nodeSet[nodeSetStart[st] + k];
    }

    private synchronized void nodesOfIndex() {
        if (nodeSet == null) {
            int max = 0;
            for (int i = 0; i < nodeCount; i++) max = Math.max(max, nset[i]);
            int[] cnt = new int[max + 2];
            for (int i = 0; i < nodeCount; i++) if (nset[i] >= 0) cnt[nset[i] + 1]++;
            for (int k = 0; k <= max; k++) cnt[k + 1] += cnt[k];
            nodeSetStart = cnt.clone();
            nodeSet = new int[nodeCount];
            for (int i = 0; i < nodeCount; i++) if (nset[i] >= 0) nodeSet[cnt[nset[i]]++] = i;
        }
    }

    // ---- level 1: highways, arterials and avenues, with their own adjacency ----
    /** Level-1 index of each junction (-1 if it has no level-1 road), and back. */
    public int[] l1Of, l1Node, l1AdjStart, l1AdjEdge;
    public int l1Count;

    public static boolean level1(byte kind) {
        return kind >= AVENUE;
    }

    /** Builds the level-1 adjacency. Call after finish(). */
    public void buildLevels() {
        boolean[] on = new boolean[edgeCount];
        for (int e = 0; e < edgeCount; e++) on[e] = level1(ekind[e]);
        bridgeLevels(on);
        l1Of = new int[nodeCount];
        Arrays.fill(l1Of, -1);
        l1Count = 0;
        int[] deg = new int[nodeCount];
        for (int e = 0; e < edgeCount; e++)
            if (on[e]) {
                deg[ea[e]]++;
                deg[eb[e]]++;
            }
        for (int n = 0; n < nodeCount; n++) if (deg[n] > 0) l1Of[n] = l1Count++;
        l1Node = new int[l1Count];
        l1AdjStart = new int[l1Count + 1];
        for (int n = 0; n < nodeCount; n++)
            if (l1Of[n] >= 0) {
                l1Node[l1Of[n]] = n;
                l1AdjStart[l1Of[n] + 1] = deg[n];
            }
        for (int i = 0; i < l1Count; i++) l1AdjStart[i + 1] += l1AdjStart[i];
        l1AdjEdge = new int[l1AdjStart[l1Count]];
        int[] fill = Arrays.copyOf(l1AdjStart, l1Count);
        for (int e = 0; e < edgeCount; e++)
            if (on[e]) {
                l1AdjEdge[fill[l1Of[ea[e]]]++] = e;
                l1AdjEdge[fill[l1Of[eb[e]]]++] = e;
            }
    }

    /** Streets added to level 1 to join its pieces (for probes). */
    public int l1Bridges;
    static final boolean ALL_LINKS = true;

    /**
     * Joins the pieces of level 1 (avenues and highways) wherever only streets join them: a town's curving
     * suburbs and old streets leave its avenues in pieces, and a search on level 1 that couldn't get from one piece
     * to another fell back to plain A* over every road (three in ten long trips, two to three times as slow). Grows
     * every piece out along the streets at once (Dijkstra by length); where two meet, the streets between them are a
     * candidate link, and the shortest links that join different pieces (Kruskal) go into level 1.
     */
    private void bridgeLevels(boolean[] on) {
        // the pieces of level 1 as it stands
        int[] comp = new int[nodeCount];
        Arrays.fill(comp, -1);
        int[] q = new int[nodeCount];
        int pieces = 0;
        for (int s = 0; s < nodeCount; s++) {
            if (comp[s] >= 0) continue;
            boolean l1 = false;
            for (int i = adjStart[s]; i < adjStart[s + 1] && !l1; i++) l1 = on[adjEdge[i]];
            if (!l1) continue;
            int h = 0, t = 0;
            q[t++] = s;
            comp[s] = pieces;
            while (h < t) {
                int x = q[h++];
                for (int i = adjStart[x]; i < adjStart[x + 1]; i++) {
                    int e = adjEdge[i];
                    if (!on[e]) continue;
                    int y = other(e, x);
                    if (comp[y] < 0) {
                        comp[y] = pieces;
                        q[t++] = y;
                    }
                }
            }
            pieces++;
        }
        if (pieces < 2) return;
        // every piece grown out along the other roads at once
        float[] dist = new float[nodeCount];
        int[] src = new int[nodeCount], via = new int[nodeCount];
        Arrays.fill(dist, Float.MAX_VALUE);
        Arrays.fill(via, -1);
        hn = 0;
        for (int n = 0; n < nodeCount; n++)
            if (comp[n] >= 0) {
                dist[n] = 0;
                src[n] = comp[n];
                push(n, 0);
            }
        boolean[] done = new boolean[nodeCount];
        while (hn > 0) {
            int x = pop();
            if (done[x]) continue;
            done[x] = true;
            for (int i = adjStart[x]; i < adjStart[x + 1]; i++) {
                int e = adjEdge[i];
                if (on[e]) continue;
                int y = other(e, x);
                float d = dist[x] + elen[e];
                if (d < dist[y]) {
                    dist[y] = d;
                    src[y] = src[x];
                    via[y] = e;
                    push(y, d);
                }
            }
        }
        // where two pieces meet: the shortest link between each pair
        java.util.HashMap<Long, Integer> bestEdge = new java.util.HashMap<Long, Integer>();
        java.util.HashMap<Long, Float> bestCost = new java.util.HashMap<Long, Float>();
        for (int e = 0; e < edgeCount; e++) {
            if (on[e]) continue;
            int a = ea[e], b = eb[e];
            if (dist[a] == Float.MAX_VALUE || dist[b] == Float.MAX_VALUE || src[a] == src[b]) continue;
            int p = Math.min(src[a], src[b]), r = Math.max(src[a], src[b]);
            long key = (long) p << 32 | r;
            float c = dist[a] + dist[b] + elen[e];
            Float old = bestCost.get(key);
            if (old == null || c < old || c == old && e < bestEdge.get(key)) {
                bestCost.put(key, c);
                bestEdge.put(key, e);
            }
        }
        Long[] keys = bestEdge.keySet().toArray(new Long[0]);
        final java.util.HashMap<Long, Float> costs = bestCost;
        Arrays.sort(keys, new java.util.Comparator<Long>() {
            public int compare(Long x, Long y) {
                int c = Float.compare(costs.get(x), costs.get(y));
                return c != 0 ? c : Long.compare(x, y);
            }
        });
        int[] set = new int[pieces];
        for (int i = 0; i < pieces; i++) set[i] = i;
        for (Long key : keys) {
            int p = (int) (key >> 32), r = (int) (long) key;
            int sp = find(set, p), sr = find(set, r);
            // (every pair of pieces that meet gets its shortest link, not only enough to join them all: a link far
            // round made the long trips on level 1 go round with it)
            if (sp == sr && !ALL_LINKS) continue;
            set[sp] = sr;
            int e = bestEdge.get(key);
            on[e] = true;
            // and the streets back from each end to its piece
            for (int end : new int[]{ea[e], eb[e]})
                for (int n = end; via[n] >= 0; n = other(via[n], n)) on[via[n]] = true;
            l1Bridges++;
        }
        // shortcuts within a piece: where the growth from two level-1 junctions meets over a few streets and level 1
        // itself goes a long way round between them (a curving suburb's avenues loop; a trip took the streets across
        // the loop), those streets go into level 1 too
        int[] srcNode = new int[nodeCount];
        for (int n = 0; n < nodeCount; n++) srcNode[n] = n;
        int[] order = new int[nodeCount];
        int on2 = 0;
        for (int n = 0; n < nodeCount; n++) if (dist[n] < Float.MAX_VALUE) order[on2++] = n;
        // (the growth's tree: each junction's source is its parent's; settle in distance order)
        Integer[] byDist = new Integer[on2];
        for (int i = 0; i < on2; i++) byDist[i] = order[i];
        final float[] dd = dist;
        Arrays.sort(byDist, new java.util.Comparator<Integer>() {
            public int compare(Integer x, Integer y) {
                int c = Float.compare(dd[x], dd[y]);
                return c != 0 ? c : x - y;
            }
        });
        for (Integer n : byDist) if (via[n] >= 0) srcNode[n] = srcNode[other(via[n], n)];
        java.util.HashSet<Long> tried = new java.util.HashSet<Long>();
        float[] ld = new float[nodeCount];
        int[] lstamp = new int[nodeCount];
        int lcur = 0;
        for (int e = 0; e < edgeCount; e++) {
            if (on[e]) continue;
            int a = ea[e], b = eb[e];
            if (dist[a] == Float.MAX_VALUE || dist[b] == Float.MAX_VALUE) continue;
            int sa = srcNode[a], sb = srcNode[b];
            if (sa == sb || comp[sa] != comp[sb]) continue;
            float link = dist[a] + dist[b] + elen[e];
            if (link > 4000) continue;
            long key = (long) Math.min(sa, sb) << 32 | Math.max(sa, sb);
            if (!tried.add(key)) continue;
            // level 1's own way between them, out to 1.5 times the link
            lcur++;
            float limit = link * 1.5f;
            hn = 0;
            ld[sa] = 0;
            lstamp[sa] = lcur;
            push(sa, 0);
            boolean near = false;
            while (hn > 0 && !near) {
                int x = pop();
                float dx0 = ld[x];
                if (dx0 > limit) break;
                if (x == sb) near = true;
                for (int i = adjStart[x]; i < adjStart[x + 1]; i++) {
                    int f = adjEdge[i];
                    if (!on[f]) continue;
                    int y = other(f, x);
                    float d = dx0 + elen[f];
                    if (lstamp[y] != lcur || d < ld[y]) {
                        lstamp[y] = lcur;
                        ld[y] = d;
                        push(y, d);
                    }
                }
            }
            if (near) continue;
            on[e] = true;
            for (int end : new int[]{a, b})
                for (int n = end; via[n] >= 0 && !on[via[n]]; n = other(via[n], n)) on[via[n]] = true;
            l1Bridges++;
        }
        // and every other short link where two pieces meet (under 2 km of street): a suburb's loop of avenues
        // joined to the town by a dozen streets kept only one of them, and trips out of it went round by that one
        float cap = 8000;
        for (int e = 0; e < edgeCount; e++) {
            if (on[e]) continue;
            int a = ea[e], b = eb[e];
            if (dist[a] == Float.MAX_VALUE || dist[b] == Float.MAX_VALUE || src[a] == src[b]) continue;
            if (dist[a] + dist[b] + elen[e] > cap) continue;
            on[e] = true;
            for (int end : new int[]{a, b})
                for (int n = end; via[n] >= 0 && !on[via[n]]; n = other(via[n], n)) on[via[n]] = true;
            l1Bridges++;
        }
    }

    private static int find(int[] set, int i) {
        while (set[i] != i) {
            set[i] = set[set[i]];
            i = set[i];
        }
        return i;
    }
    /** Trips shorter than this (px, straight line) are searched with plain A*: 3 km. */
    public float shortTrip = 12000f;
    /** Level-1 junctions gathered round each end, and the most junctions each gathering search may settle. */
    public int entryPoints = 8, entryBudget = 6000;
    private float[] bg, l1g, l1tc;
    private int[] bprev, bstamp, bclosed, l1prev, l1stamp, l1closed, l1tgt, seenAt, seenStamp;
    private int bcur, l1cur, seenCur;

    /**
     * Two-level route. Short trips use plain A*. Longer ones gather up to entryPoints level-1 junctions round each
     * end with a bounded Dijkstra over every road, search level 1 alone from all the starts to all the ends, and
     * join the three pieces. Falls back to plain A* when level 1 can't join the ends. Needs buildLevels().
     */
    /** The weight of the distance guess in route2's level-1 search (1: the shortest route; World sets it from the rule routeWeight). */
    public float l1Weight = 1;

    public int[] route2(int a, int b) {
        if (a < 0 || b < 0) return null;
        if (a == b) return new int[]{a};
        if (l1Of == null || h(a, b) < shortTrip) return astar(a, b);
        if (bg == null) {
            bg = new float[nodeCount];
            bprev = new int[nodeCount];
            bstamp = new int[nodeCount];
            bclosed = new int[nodeCount];
            l1g = new float[l1Count];
            l1tc = new float[l1Count];
            l1prev = new int[l1Count];
            l1stamp = new int[l1Count];
            l1closed = new int[l1Count];
            l1tgt = new int[l1Count];
        }
        // forward from a, in the A* arrays
        cur++;
        if (cur == Integer.MAX_VALUE) {
            Arrays.fill(stamp, 0);
            Arrays.fill(closed, 0);
            cur = 1;
        }
        int[] fwd = new int[entryPoints];
        int nf = gather(a, b, fwd, g, prev, stamp, closed, cur);
        if (nf < 0) return path(a, b, prev); // b turned up on the way
        if (++bcur == Integer.MAX_VALUE) {
            Arrays.fill(bstamp, 0);
            Arrays.fill(bclosed, 0);
            bcur = 1;
        }
        int[] bwd = new int[entryPoints];
        int nb = gather(b, -1, bwd, bg, bprev, bstamp, bclosed, bcur);
        if (nf == 0 || nb <= 0) {
            fallbacks++; fallGather++;
            return astar(a, b);
        }
        if (++l1cur == Integer.MAX_VALUE) {
            Arrays.fill(l1stamp, 0);
            Arrays.fill(l1closed, 0);
            Arrays.fill(l1tgt, 0);
            l1cur = 1;
        }
        // (l1Weight over 1: the straight-line guess counts for more, so far fewer junctions are settled on a long trip,
        // at the price of a route up to that much longer than the best, and in practice about 1% on a national map)
        float vmax = KIND_SPEED[HIGHWAY] / l1Weight;
        hn = 0;
        for (int k = 0; k < nf; k++) {
            int s = fwd[k], i = l1Of[s];
            l1g[i] = g[s];
            l1prev[i] = -1;
            l1stamp[i] = l1cur;
            push(i, g[s] + h(s, b) / vmax);
        }
        for (int k = 0; k < nb; k++) {
            int i = l1Of[bwd[k]];
            l1tgt[i] = l1cur;
            l1tc[i] = bg[bwd[k]];
        }
        float best = Float.MAX_VALUE;
        int bestT = -1;
        while (hn > 0 && hkey[1] < best) {
            int i = pop();
            if (l1closed[i] == l1cur) continue;
            l1closed[i] = l1cur;
            searched++;
            int n = l1Node[i];
            if (l1tgt[i] == l1cur && l1g[i] + l1tc[i] < best) {
                best = l1g[i] + l1tc[i];
                bestT = i;
            }
            for (int q = l1AdjStart[i]; q < l1AdjStart[i + 1]; q++) {
                int e = l1AdjEdge[q];
                if (!ealive[e]) continue;
                int m = other(e, n), j = l1Of[m];
                if (l1closed[j] == l1cur) continue;
                float c = l1g[i] + elen[e] / KIND_SPEED[ekind[e]] + epen[e];
                if (l1stamp[j] != l1cur || c < l1g[j]) {
                    l1stamp[j] = l1cur;
                    l1g[j] = c;
                    l1prev[j] = i;
                    push(j, c + h(m, b) / vmax);
                }
            }
        }
        if (bestT < 0) {
            fallbacks++;
            return astar(a, b);
        }
        // stitch: a .. s (forward tree), s .. t (level 1), t .. b (backward tree)
        int len1 = 0;
        for (int i = bestT; i >= 0; i = l1prev[i]) len1++;
        int[] mid = new int[len1];
        int k = len1;
        for (int i = bestT; i >= 0; i = l1prev[i]) mid[--k] = l1Node[i];
        int[] head = path(a, mid[0], prev);
        int t = mid[len1 - 1], tail = 0;
        for (int n = t; n != b; n = bprev[n]) tail++;
        int[] out = new int[head.length + len1 - 1 + tail];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(mid, 1, out, head.length, len1 - 1);
        int o = head.length + len1 - 1;
        for (int n = t; n != b; ) {
            n = bprev[n];
            out[o++] = n;
        }
        return dropLoops(out);
    }

    /**
     * Dijkstra from 'from' over every live road, settling at most entryBudget junctions and collecting level-1
     * junctions into out. Returns how many, or -1 if it settled 'stop' first.
     */
    private int gather(int from, int stop, int[] out, float[] gg, int[] pp, int[] st, int[] cl, int cu) {
        hn = 0;
        gg[from] = 0;
        pp[from] = -1;
        st[from] = cu;
        push(from, 0);
        int found = 0, settled = 0;
        while (hn > 0) {
            int n = pop();
            if (cl[n] == cu) continue;
            cl[n] = cu;
            searched++;
            if (n == stop) return -1;
            if (l1Of[n] >= 0) {
                out[found++] = n;
                if (found == out.length) break;
            }
            if (++settled >= entryBudget) break;
            for (int i = adjStart[n]; i < adjStart[n + 1]; i++) {
                int e = adjEdge[i];
                if (!ealive[e]) continue;
                int m = other(e, n);
                if (cl[m] == cu) continue;
                float c = gg[n] + elen[e] / KIND_SPEED[ekind[e]] + epen[e];
                if (st[m] != cu || c < gg[m]) {
                    st[m] = cu;
                    gg[m] = c;
                    pp[m] = n;
                    push(m, c);
                }
            }
        }
        return found;
    }

    /** The junctions from a to b, following pp back from b. */
    private static int[] path(int a, int b, int[] pp) {
        int len = 1;
        for (int n = b; n != a; n = pp[n]) len++;
        int[] out = new int[len];
        int n = b;
        for (int i = len - 1; i >= 0; i--) {
            out[i] = n;
            if (i > 0) n = pp[n];
        }
        return out;
    }

    /** Cuts out any loop (a junction visited twice), keeping the route's ends. */
    private int[] dropLoops(int[] p) {
        if (seenAt == null) {
            seenAt = new int[nodeCount];
            seenStamp = new int[nodeCount];
        }
        if (++seenCur == Integer.MAX_VALUE) {
            Arrays.fill(seenStamp, 0);
            seenCur = 1;
        }
        int[] out = new int[p.length];
        int n = 0;
        for (int v : p) {
            if (seenStamp[v] == seenCur) {
                // back where we were: forget everything since
                for (int k = seenAt[v] + 1; k < n; k++) seenStamp[out[k]] = 0;
                n = seenAt[v] + 1;
                continue;
            }
            seenStamp[v] = seenCur;
            seenAt[v] = n;
            out[n++] = v;
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    /** The travel cost of a route (what route() and route2() minimise), or -1 if it isn't one. */
    public float routeCost(int[] p) {
        if (p == null) return -1;
        float c = 0;
        for (int i = 1; i < p.length; i++) {
            int e = edgeBetween(p[i - 1], p[i]);
            if (e < 0) return -1;
            c += elen[e] / KIND_SPEED[ekind[e]] + epen[e];
        }
        return c;
    }

    /** Bytes held by the graph's arrays, scratch included (for the memory budget). */
    public long memoryBytes() {
        long b = 4L * (nx.length + ny.length) + 2L * nset.length;
        b += 4L * (ea.length + eb.length + elen.length + epen.length + ehalf.length) + 3L * ekind.length;
        b += 4L * (len(adjStart) + len(adjEdge) + len(bucketStart) + len(bucketNode) + len(prev) + len(stamp) + len(heap) + len(closed));
        b += 4L * (len(g) + len(hkey) + len(bg) + len(bprev) + len(bstamp) + len(bclosed) + len(seenAt) + len(seenStamp));
        b += 4L * (len(chunkEdgeStart) + len(chunkEdge) + len(l1Of) + len(l1Node) + len(l1AdjStart) + len(l1AdjEdge));
        b += 4L * (len(l1g) + len(l1tc) + len(l1prev) + len(l1stamp) + len(l1closed) + len(l1tgt));
        if (dup != null) b += dup.bytes();
        return b;
    }

    private static int len(int[] a) {
        return a == null ? 0 : a.length;
    }

    private static int len(float[] a) {
        return a == null ? 0 : a.length;
    }

    /** A map from long to int by open addressing (-1 = absent). Never iterated, so its order can't reach a result. */
    public static final class LongIntMap {
        private long[] keys;
        private int[] vals;
        private int size, mask;

        public LongIntMap(int expected) {
            int cap = 16;
            while (cap < expected * 2) cap <<= 1;
            keys = new long[cap];
            vals = new int[cap];
            Arrays.fill(vals, -1);
            mask = cap - 1;
        }

        private int slot(long k) {
            return (int) (Rng.mix(k) & mask);
        }

        public int get(long k) {
            for (int i = slot(k); ; i = (i + 1) & mask) {
                if (vals[i] < 0) return -1;
                if (keys[i] == k) return vals[i];
            }
        }

        /** Sets k to v (v >= 0). */
        public void put(long k, int v) {
            if ((size + 1) * 2 > keys.length) grow();
            for (int i = slot(k); ; i = (i + 1) & mask) {
                if (vals[i] < 0) {
                    keys[i] = k;
                    vals[i] = v;
                    size++;
                    return;
                }
                if (keys[i] == k) {
                    vals[i] = v;
                    return;
                }
            }
        }

        private void grow() {
            long[] ok = keys;
            int[] ov = vals;
            keys = new long[ok.length * 2];
            vals = new int[ov.length * 2];
            Arrays.fill(vals, -1);
            mask = keys.length - 1;
            size = 0;
            for (int i = 0; i < ok.length; i++) if (ov[i] >= 0) put(ok[i], ov[i]);
        }

        public int size() {
            return size;
        }

        public long bytes() {
            return keys.length * 12L;
        }
    }
}
