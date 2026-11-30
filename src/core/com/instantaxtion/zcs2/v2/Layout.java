package com.instantaxtion.zcs2.v2;

import java.util.Arrays;

/**
 * A plan laid out on a town: the plot grid with its barricades (havens' walls and barriers) and havens' interiors,
 * how much of each building is inside which haven (for free reloads, starting protection and class buildings),
 * where people live, and what everything costs. Made again whenever the plan changes (it's quick: a few polygons
 * on the plot grid), and by the simulation at Ready. Plain data: the same plan on the same town always gives the
 * same layout.
 */
public final class Layout {
    public final Town town;
    public final Plan plan;
    /** The plot grid (8 m plots: 2 x 2 cells). */
    public final int PW, PH;
    /** The barricade on each plot (its index + 1), or 0. */
    public final int[] wallAt;
    /** The innermost haven whose interior holds each plot (its index + 1), or 0. */
    public final int[] havenAt;

    // ---- barricades
    public int wN;
    public int[] wPlot, wHaven, wSide, wLevel;
    public boolean[] wGate, wUnder;

    // ---- havens
    public final int hN;
    public final int[] hParent, hInterior, hWalls, hGates, hDepth;
    public final float[] hCx, hCy;

    // ---- buildings
    /** The deepest haven holding at least half of a building (free reloads, protection), or -1. */
    public final int[] bSupply;
    /** The deepest haven holding all of a building (class buildings work), or -1. */
    public final int[] bFull;
    /** People living in each building at the start. */
    public final int[] pop;
    public int population, protectedPop;

    // ---- costs
    public int costWalls, costGates, costLevels, costHavens, costUnits, costHazards, costLanes, costRallies, total;
    public int[] unitPrice;
    public int maxHavens;

    public Layout(Town t, Plan p, int[] pop) {
        town = t;
        plan = p;
        this.pop = pop;
        PW = (t.W + 1) / 2;
        PH = (t.H + 1) / 2;
        wallAt = new int[PW * PH];
        havenAt = new int[PW * PH];
        hN = p.havens.size();
        hParent = new int[hN];
        hInterior = new int[hN];
        hWalls = new int[hN];
        hGates = new int[hN];
        hDepth = new int[hN];
        hCx = new float[hN];
        hCy = new float[hN];
        maxHavens = Rules.HAVENS + (p.edge == Rules.EDGE_HAVENS ? Rules.HAVENS_EDGE : 0);
        Arrays.fill(hParent, -1);
        // rasterize each haven: walls and interior
        int[][] walls = new int[hN][], sides = new int[hN][], inner = new int[hN][];
        for (int h = 0; h < hN; h++) {
            Raster r = raster(p.havens.get(h), PW, PH);
            walls[h] = r.walls;
            sides[h] = r.sides;
            inner[h] = r.interior;
            hInterior[h] = r.interior.length;
        }
        // nesting: a haven inside another's interior is its child (the smallest container is the parent)
        boolean[][] inside = new boolean[hN][hN];
        for (int a = 0; a < hN; a++) {
            boolean[] in = new boolean[PW * PH];
            for (int q : inner[a]) in[q] = true;
            for (int b = 0; b < hN; b++) {
                if (a == b || inner[b].length >= inner[a].length) continue;
                boolean all = true;
                for (int q : walls[b]) if (!in[q]) { all = false; break; }
                if (all) for (int q : inner[b]) if (!in[q]) { all = false; break; }
                inside[b][a] = all;
            }
        }
        for (int b = 0; b < hN; b++) {
            int best = -1;
            for (int a = 0; a < hN; a++) if (inside[b][a] && (best < 0 || inner[a].length < inner[best].length)) best = a;
            hParent[b] = best;
        }
        for (int h = 0; h < hN; h++) {
            int d = 0;
            for (int q = hParent[h]; q >= 0 && d < 16; q = hParent[q]) d++;
            hDepth[h] = d;
        }
        // interiors, outermost first, so inner ones overwrite
        Integer[] order = new Integer[hN];
        for (int h = 0; h < hN; h++) order[h] = h;
        Arrays.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return hDepth[a] != hDepth[b] ? hDepth[a] - hDepth[b] : a - b;
            }
        });
        for (int h : order) for (int q : inner[h]) havenAt[q] = h + 1;
        // barricades: havens' walls, then barriers (not over a haven's wall)
        int cap = 0;
        for (int h = 0; h < hN; h++) cap += walls[h].length;
        int[][] bar = new int[p.barriers.size()][];
        for (int k = 0; k < bar.length; k++) {
            int[] b = p.barriers.get(k);
            bar[k] = line(b[0], b[1], b[2], b[3], PW, PH);
            cap += bar[k].length;
        }
        wPlot = new int[cap];
        wHaven = new int[cap];
        wSide = new int[cap];
        wLevel = new int[cap];
        wGate = new boolean[cap];
        wUnder = new boolean[cap];
        for (int h : order)
            for (int k = 0; k < walls[h].length; k++) {
                int q = walls[h][k];
                if (wallAt[q] != 0) continue;
                havenAt[q] = 0;
                addWall(q, h, sides[h][k]);
            }
        for (int k = 0; k < bar.length; k++)
            for (int q : bar[k]) if (wallAt[q] == 0) addWall(q, -1, k);
        for (int w = 0; w < wN; w++) {
            wLevel[w] = Math.max(1, Math.min(Rules.WALL_LEVELS, p.levelOf(wPlot[w])));
            wUnder[w] = openCells(wPlot[w]) == 0;
            wGate[w] = wHaven[w] >= 0 && !wUnder[w] && p.isGate(wPlot[w]);
            if (wHaven[w] >= 0) {
                hWalls[wHaven[w]]++;
                if (wGate[w]) hGates[wHaven[w]]++;
            }
        }
        for (int h = 0; h < hN; h++) {
            float sx = 0, sy = 0;
            for (int q : inner[h]) {
                sx += (q % PW + 0.5f) * Rules.PLOT;
                sy += (q / PW + 0.5f) * Rules.PLOT;
            }
            int n = Math.max(1, inner[h].length);
            hCx[h] = sx / n;
            hCy[h] = sy / n;
        }
        // buildings
        int bn = t.bN;
        bSupply = new int[bn];
        bFull = new int[bn];
        int[] cnt = new int[Math.max(1, hN)];
        for (int b = 0; b < bn; b++) {
            bSupply[b] = bFull[b] = -1;
        }
        if (hN > 0) {
            int[] cellsOf = new int[bn];
            int[][] counts = new int[bn][];
            for (int c = 0; c < t.W * t.H; c++) {
                int b = t.bldAt[c] - 1;
                if (b < 0) continue;
                cellsOf[b]++;
                int h = havenOfCell(c);
                if (h < 0) continue;
                if (counts[b] == null) counts[b] = new int[hN];
                for (int q = h, d = 0; q >= 0 && d < 16; q = hParent[q], d++) counts[b][q]++;
            }
            for (int b = 0; b < bn; b++) {
                if (counts[b] == null || cellsOf[b] == 0) continue;
                int sup = -1, full = -1;
                for (int h = 0; h < hN; h++) {
                    int c = counts[b][h];
                    if (c * 2 >= cellsOf[b] && (sup < 0 || hDepth[h] > hDepth[sup])) sup = h;
                    if (c == cellsOf[b] && (full < 0 || hDepth[h] > hDepth[full])) full = h;
                }
                bSupply[b] = sup;
                bFull[b] = full;
            }
        }
        for (int b = 0; b < bn; b++) {
            population += pop[b];
            if (bSupply[b] >= 0) protectedPop += pop[b];
        }
        costs();
    }

    private void addWall(int q, int haven, int side) {
        wallAt[q] = wN + 1;
        wPlot[wN] = q;
        wHaven[wN] = haven;
        wSide[wN] = side;
        wN++;
    }

    /** Open (not building, not water) cells in a plot. */
    public int openCells(int q) {
        int px = q % PW, py = q / PW, n = 0;
        for (int dy = 0; dy < 2; dy++)
            for (int dx = 0; dx < 2; dx++) {
                int cx = px * 2 + dx, cy = py * 2 + dy;
                if (cx < town.W && cy < town.H && !town.solid(cy * town.W + cx)) n++;
            }
        return n;
    }

    public int plotOfCell(int c) {
        return (c / town.W >> 1) * PW + ((c % town.W) >> 1);
    }

    public int plotAt(float x, float y) {
        int px = Math.max(0, Math.min(PW - 1, (int) (x / Rules.PLOT))), py = Math.max(0, Math.min(PH - 1, (int) (y / Rules.PLOT)));
        return py * PW + px;
    }

    /** The innermost haven a cell belongs to (its interior, or one of its walls), or -1. */
    public int havenOfCell(int c) {
        int q = plotOfCell(c);
        if (havenAt[q] > 0) return havenAt[q] - 1;
        int w = wallAt[q] - 1;
        return w >= 0 ? wHaven[w] : -1;
    }

    /** The class a building works as (a civic hall as a Precinct or a Loudspeaker, as the plan says). */
    public int effClass(int b) {
        int c = town.bClass[b];
        if (c == Rules.CL_CIVIC) return plan.speakerHall(b) ? Rules.CL_SPEAKER : Rules.CL_PRECINCT;
        return c;
    }

    /** Would a class building work (wholly inside a haven)? */
    public boolean classWorks(int b) {
        return town.bClass[b] != 0 && bFull[b] >= 0;
    }

    // ------------------------------------------------------------------ costs

    private void costs() {
        Plan p = plan;
        costWalls = wN * Rules.WALL_COST;
        for (int w = 0; w < wN; w++) {
            if (wGate[w]) costGates += Rules.GATE_COST;
            for (int l = 1; l < wLevel[w]; l++) costLevels += Rules.wallLevelCost(l);
        }
        costHavens = Math.max(0, hN - 1) * Rules.HAVEN_EXTRA_COST;
        unitPrice = new int[p.uBld.n];
        int[] seen = new int[Rules.UNIT_KINDS];
        for (int k = 0; k < p.uBld.n; k++) {
            int kind = p.uKind.a[k];
            unitPrice[k] = unitPrice(p.uBld.a[k], kind, seen[kind]++, p.uLevel.a[k]);
            costUnits += unitPrice[k];
        }
        for (int k = 0; k < p.hKind.n; k++) costHazards += Rules.HAZARD_COST[p.hKind.a[k]];
        for (float[] l : p.lanes) costLanes += Rules.laneCost(len(l), l[4]);
        for (float[] r : p.rallies) costRallies += Rules.rallyCost(r[2]);
        total = costWalls + costGates + costLevels + costHavens + costUnits + costHazards + costLanes + costRallies;
    }

    static float len(float[] l) {
        float dx = l[2] - l[0], dy = l[3] - l[1];
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** What a unit of this kind on building b costs, the already-th of its kind, at this level. */
    public int unitPrice(int b, int kind, int already, int level) {
        int base = Rules.basePrice(kind, town.bArea[b], already);
        int price = Rules.price(base, bSupply[b] < 0, nearMarket(b), town.bClass[b] == Rules.CL_SURPLUS && bFull[b] >= 0);
        for (int l = 1; l < level; l++) price += Rules.LEVEL_COST[kind];
        return price;
    }

    /** Is a working Market within reach of building b? */
    public boolean nearMarket(int b) {
        for (int m = 0; m < town.bN; m++) {
            if (town.bClass[m] != Rules.CL_MARKET || bFull[m] < 0) continue;
            float dx = town.bCx[m] - town.bCx[b], dy = town.bCy[m] - town.bCy[b];
            if (dx * dx + dy * dy <= Rules.MARKET_RADIUS * Rules.MARKET_RADIUS) return true;
        }
        return false;
    }

    /** The share of the plot grid inside havens (0..1). */
    public float coverage() {
        int in = 0;
        for (int q = 0; q < PW * PH; q++) if (havenAt[q] > 0) in++;
        return in / (float) (PW * PH);
    }

    // ------------------------------------------------------------------ rasterizing

    /** A haven's plots: its walls (with the side each is on) and its interior. */
    public static final class Raster {
        public int[] walls, sides, interior;
    }

    public static Raster raster(int[] poly, int PW, int PH) {
        int n = poly.length / 2;
        Plan.IntList w = new Plan.IntList(), s = new Plan.IntList();
        boolean[] isWall = new boolean[PW * PH];
        for (int k = 0; k < n; k++) {
            int k2 = (k + 1) % n;
            int[] seg = line(poly[k * 2], poly[k * 2 + 1], poly[k2 * 2], poly[k2 * 2 + 1], PW, PH);
            for (int q : seg)
                if (!isWall[q]) {
                    isWall[q] = true;
                    w.add(q);
                    s.add(k);
                }
        }
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int k = 0; k < n; k++) {
            x0 = Math.min(x0, poly[k * 2]);
            x1 = Math.max(x1, poly[k * 2]);
            y0 = Math.min(y0, poly[k * 2 + 1]);
            y1 = Math.max(y1, poly[k * 2 + 1]);
        }
        Plan.IntList in = new Plan.IntList();
        double[] xs = new double[Math.max(4, n)];
        for (int py = Math.max(0, y0); py <= Math.min(PH - 1, y1); py++) {
            double ym = py + 0.0001;
            int m = 0;
            for (int k = 0; k < n; k++) {
                int k2 = (k + 1) % n;
                double ax = poly[k * 2], ay = poly[k * 2 + 1], bx = poly[k2 * 2], by = poly[k2 * 2 + 1];
                if ((ay <= ym && by > ym) || (by <= ym && ay > ym)) xs[m++] = ax + (ym - ay) / (by - ay) * (bx - ax);
            }
            Arrays.sort(xs, 0, m);
            for (int k = 0; k + 1 < m; k += 2) {
                int a = (int) Math.ceil(xs[k]), b = (int) Math.floor(xs[k + 1]);
                for (int px = Math.max(0, a); px <= Math.min(PW - 1, b); px++) {
                    int q = py * PW + px;
                    if (!isWall[q]) in.add(q);
                }
            }
        }
        Raster r = new Raster();
        r.walls = Arrays.copyOf(w.a, w.n);
        r.sides = Arrays.copyOf(s.a, s.n);
        r.interior = Arrays.copyOf(in.a, in.n);
        return r;
    }

    /** The plots on a line, 4-connected (no gaps a person could slip through diagonally). */
    public static int[] line(int x0, int y0, int x1, int y1, int PW, int PH) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int sx = x1 > x0 ? 1 : -1, sy = y1 > y0 ? 1 : -1;
        int n = 1 + dx + dy;
        int[] out = new int[n];
        int m = 0;
        int x = x0, y = y0, err = dx - dy;
        dx *= 2;
        dy *= 2;
        for (; n > 0; n--) {
            if (x >= 0 && y >= 0 && x < PW && y < PH) out[m++] = y * PW + x;
            if (err > 0) {
                x += sx;
                err -= dy;
            } else {
                y += sy;
                err += dx;
            }
        }
        return Arrays.copyOf(out, m);
    }

    /**
     * A finger's lasso (n points, meters) as a haven outline on the plot grid: snapped, simplified, at least three
     * corners and some room inside; null if it's too small.
     */
    public static int[] snapLasso(float[] xy, int n, int PW, int PH) {
        if (n < 3) return null;
        int[] p = new int[n * 2];
        int m = 0;
        for (int k = 0; k < n; k++) {
            int px = Math.max(0, Math.min(PW - 1, (int) Math.floor(xy[k * 2] / Rules.PLOT)));
            int py = Math.max(0, Math.min(PH - 1, (int) Math.floor(xy[k * 2 + 1] / Rules.PLOT)));
            if (m > 0 && p[m * 2 - 2] == px && p[m * 2 - 1] == py) continue;
            p[m * 2] = px;
            p[m * 2 + 1] = py;
            m++;
        }
        while (m > 1 && p[0] == p[m * 2 - 2] && p[1] == p[m * 2 - 1]) m--;
        if (m < 3) return null;
        boolean[] keep = new boolean[m + 1];
        int[] closed = Arrays.copyOf(p, (m + 1) * 2);
        closed[m * 2] = p[0];
        closed[m * 2 + 1] = p[1];
        keep[0] = keep[m] = true;
        // the point farthest from the first splits the ring, so both halves simplify well
        int far = 0;
        long fd = -1;
        for (int k = 1; k < m; k++) {
            long dx = p[k * 2] - p[0], dy = p[k * 2 + 1] - p[1];
            if (dx * dx + dy * dy > fd) {
                fd = dx * dx + dy * dy;
                far = k;
            }
        }
        keep[far] = true;
        dp(closed, 0, far, 1.2, keep);
        dp(closed, far, m, 1.2, keep);
        int c = 0;
        for (int k = 0; k < m; k++) if (keep[k]) c++;
        if (c < 3) return null;
        int[] out = new int[c * 2];
        int o = 0;
        for (int k = 0; k < m; k++)
            if (keep[k]) {
                out[o++] = p[k * 2];
                out[o++] = p[k * 2 + 1];
            }
        long area2 = 0;
        for (int k = 0; k < c; k++) {
            int k2 = (k + 1) % c;
            area2 += (long) out[k * 2] * out[k2 * 2 + 1] - (long) out[k2 * 2] * out[k * 2 + 1];
        }
        if (Math.abs(area2) < 8) return null;
        if (raster(out, PW, PH).interior.length < 1) return null;
        return out;
    }

    private static void dp(int[] p, int a, int b, double tol, boolean[] keep) {
        if (b <= a + 1) return;
        double ax = p[a * 2], ay = p[a * 2 + 1], bx = p[b * 2], by = p[b * 2 + 1];
        double dx = bx - ax, dy = by - ay, len = Math.sqrt(dx * dx + dy * dy);
        int best = -1;
        double bd = -1;
        for (int k = a + 1; k < b; k++) {
            double px = p[k * 2] - ax, py = p[k * 2 + 1] - ay;
            double d = len == 0 ? Math.sqrt(px * px + py * py) : Math.abs(px * dy - py * dx) / len;
            if (d > bd) {
                bd = d;
                best = k;
            }
        }
        if (bd > tol) {
            keep[best] = true;
            dp(p, a, best, tol, keep);
            dp(p, best, b, tol, keep);
        }
    }

    /**
     * Can this outline be added as a haven? Null if so, else why not. It must be clear of other havens, or wholly
     * inside one's interior, or hold others wholly inside its own interior.
     */
    public String canAddHaven(int[] poly) {
        if (poly == null) return "Draw a bigger haven";
        if (hN >= maxHavens) return "No more havens: " + maxHavens + " at most";
        Raster r = raster(poly, PW, PH);
        if (r.interior.length < 1) return "Draw a bigger haven";
        boolean[] mine = new boolean[PW * PH], myIn = new boolean[PW * PH];
        for (int q : r.walls) mine[q] = true;
        for (int q : r.interior) {
            mine[q] = true;
            myIn[q] = true;
        }
        for (int h = 0; h < hN; h++) {
            Raster e = raster(plan.havens.get(h), PW, PH);
            boolean touch = false, allInE = true, eInMe = true;
            boolean[] eIn = new boolean[PW * PH];
            for (int q : e.interior) eIn[q] = true;
            for (int q : e.walls) {
                if (mine[q]) touch = true;
                if (!myIn[q]) eInMe = false;
            }
            for (int q : e.interior) {
                if (mine[q]) touch = true;
                if (!myIn[q]) eInMe = false;
            }
            if (!touch) continue;
            for (int q : r.walls) if (!eIn[q]) { allInE = false; break; }
            if (allInE) for (int q : r.interior) if (!eIn[q]) { allInE = false; break; }
            if (!allInE && !eInMe) return "Havens can't overlap: draw it clear of the others, or wholly inside one";
        }
        return null;
    }

    /** Living people per building: the population spread by size (largest remainders: always the same). */
    public static int[] spread(Town t, int people) {
        int bn = t.bN;
        int[] out = new int[bn];
        double total = 0;
        for (int b = 0; b < bn; b++) total += t.bPop[b];
        if (total <= 0 || people <= 0) return out;
        double[] rem = new double[bn];
        int given = 0;
        for (int b = 0; b < bn; b++) {
            double want = people * t.bPop[b] / total;
            out[b] = (int) Math.floor(want);
            rem[b] = want - out[b];
            given += out[b];
        }
        while (given < people) {
            int best = 0;
            for (int b = 1; b < bn; b++) if (rem[b] > rem[best]) best = b;
            out[best]++;
            rem[best] = -1;
            given++;
        }
        return out;
    }
}
