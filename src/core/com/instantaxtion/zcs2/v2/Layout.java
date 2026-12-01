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
    /**
     * For a gate plot, the plot of the gate the player placed that opened it (itself, or the gate next to it when a
     * gate on a corner or a 45 degree staircase needs a second plot to let anyone through), else -1.
     */
    public int[] wGateOf;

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
            for (int q = hParent[h]; q >= 0 && d <= hN; q = hParent[q]) d++;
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
        wGateOf = new int[cap];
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
            wGateOf[w] = -1;
            if (wHaven[w] >= 0) hWalls[wHaven[w]]++;
        }
        // gates: each placed gate opens the plots it needs to lead from inside to outside (one on a straight side,
        // two on a corner or a 45 degree staircase); one that can lead nowhere isn't a gate [O, 3.1]
        for (int k = 0; k < p.gates.n; k++) {
            int q = p.gates.a[k];
            int[] open = gateOpening(q);
            if (open == null) continue;
            hGates[wHaven[wallAt[q] - 1]]++;
            for (int o : open) {
                int w = wallAt[o] - 1;
                if (wGate[w] && wGateOf[w] == wPlot[w]) continue; // a placed gate of its own
                wGate[w] = true;
                wGateOf[w] = q;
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
                for (int q = h, d = 0; q >= 0 && d <= hN; q = hParent[q], d++) counts[b][q]++;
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

    // ------------------------------------------------------------------ gates

    /**
     * The wall plots a gate placed on plot q opens so people can walk through it from the haven's inside to its
     * outside: q alone when that does it (a straight side), else q and the wall plot beside it that makes the way
     * (a corner, or a side at 45 degrees, whose plots touch the inside and the outside only corner to corner); null
     * when no way through can be made there (not a haven's wall, under a building, or water or buildings on a side).
     * Worked out on the 4 m cells, as the battle's fields step (4-connected).
     */
    public int[] gateOpening(int q) {
        if (q < 0 || q >= PW * PH) return null;
        int w = wallAt[q] - 1;
        if (w < 0 || wHaven[w] < 0 || wUnder[w]) return null;
        int h = wHaven[w];
        if (leadsThrough(h, q, -1)) return new int[]{q};
        int qx = q % PW, qy = q / PW;
        for (int d = 0; d < 4; d++) {
            int nx = qx + DQX[d], ny = qy + DQY[d];
            if (nx < 0 || ny < 0 || nx >= PW || ny >= PH) continue;
            int o = ny * PW + nx, w2 = wallAt[o] - 1;
            if (w2 < 0 || wHaven[w2] != h || wUnder[w2]) continue;
            if (leadsThrough(h, q, o)) return new int[]{q, o};
        }
        return null;
    }

    private static final int[] DQX = {1, -1, 0, 0}, DQY = {0, 0, 1, -1};

    /** Why a gate can't go on plot q (null if it can). */
    public String gateProblem(int q) {
        int w = q >= 0 && q < PW * PH ? wallAt[q] - 1 : -1;
        if (w < 0) return "Tap on a haven's wall";
        if (wHaven[w] < 0) return "Gates go in havens' walls, not barriers";
        if (wUnder[w]) return "That wall runs through a building: no way through there";
        if (gateOpening(q) == null) return "A gate there would lead nowhere (buildings or water in the way): try another plot";
        return null;
    }

    /** Is plot q inside haven h (its interior, or a haven nested in it), not on a wall? */
    boolean insideHaven(int q, int h) {
        if (wallAt[q] != 0) return false;
        int k = havenAt[q] - 1;
        for (int d = 0; k >= 0 && d <= hN; d++) {
            if (k == h) return true;
            k = hParent[k];
        }
        return false;
    }

    /**
     * With wall plots a and b (b may be -1) of haven h open, does a run of their open cells touch an open cell inside
     * the haven and one outside it (4-connected)?
     */
    private boolean leadsThrough(int h, int a, int b) {
        int W = town.W, H = town.H;
        int[] cells = new int[8];
        int n = 0;
        for (int k = 0; k < 2; k++) {
            int q = k == 0 ? a : b;
            if (q < 0) continue;
            int px = q % PW, py = q / PW;
            for (int dy = 0; dy < 2; dy++)
                for (int dx = 0; dx < 2; dx++) {
                    int cx = px * 2 + dx, cy = py * 2 + dy;
                    if (cx < W && cy < H && !town.solid(cy * W + cx)) cells[n++] = cy * W + cx;
                }
        }
        // the runs of open gate cells (at most 8 of them: a tiny flood fill)
        int[] run = new int[n];
        Arrays.fill(run, -1);
        int runs = 0;
        for (int s = 0; s < n; s++) {
            if (run[s] >= 0) continue;
            run[s] = runs;
            for (boolean grew = true; grew; ) {
                grew = false;
                for (int i = 0; i < n; i++) {
                    if (run[i] != runs) continue;
                    for (int j = 0; j < n; j++) {
                        int ddx = Math.abs(cells[i] % W - cells[j] % W), ddy = Math.abs(cells[i] / W - cells[j] / W);
                        if (run[j] < 0 && ddx + ddy == 1) {
                            run[j] = runs;
                            grew = true;
                        }
                    }
                }
            }
            runs++;
        }
        for (int r = 0; r < runs; r++) {
            boolean in = false, out = false;
            for (int i = 0; i < n; i++) {
                if (run[i] != r) continue;
                int cx = cells[i] % W, cy = cells[i] / W;
                for (int d = 0; d < 4; d++) {
                    int nx = cx + DQX[d], ny = cy + DQY[d];
                    if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
                    int c = ny * W + nx;
                    if (town.solid(c)) continue;
                    int q = plotOfCell(c);
                    if (wallAt[q] != 0) continue;
                    if (insideHaven(q, h)) in = true;
                    else out = true;
                }
            }
            if (in && out) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ costs

    private void costs() {
        Plan p = plan;
        costWalls = wN * Rules.WALL_COST;
        for (int w = 0; w < wN; w++) {
            if (wGate[w] && wGateOf[w] == wPlot[w]) costGates += Rules.GATE_COST;
            for (int l = 1; l < wLevel[w]; l++) costLevels += Rules.wallLevelCost(l);
        }
        costHavens = Rules.havensCost(hN, p.edge);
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
     * A finger's lasso (n points, meters) as a haven outline on the plot grid, with no street direction to follow
     * (sides snap to 45 degree steps).
     */
    public static int[] snapLasso(float[] xy, int n, int PW, int PH) {
        return snapLasso(xy, n, PW, PH, Float.NaN);
    }

    /**
     * A finger's lasso (n points, meters) as a clean haven outline on the plot grid (vertices at plot centers):
     * simplified (Douglas-Peucker, the tolerance growing with the loop's size, so wobbles and single-plot bumps
     * go), each side turned to the town's street direction or a 45 degree step from it when it is near one, corners
     * where the straightened sides meet, spurs and in-line corners dropped, and always one closed loop that doesn't
     * cross itself (if straightening would make it cross, the plain simplified loop, else its convex hull). Null if
     * it's too small. {@code streetAngle}: the streets' direction (radians, from {@link #streetAngle}), or NaN.
     */
    public static int[] snapLasso(float[] xy, int n, int PW, int PH, float streetAngle) {
        if (n < 3) return null;
        // plot units, vertices at plot centers (u = x / 8 - 0.5); points closer than half a plot merged
        double[] p = new double[n * 2];
        int m = 0;
        // kept off the map's edge (a haven's walls may not use the plots there: the outbreak must have somewhere to be)
        int e = EDGE_MARGIN;
        for (int k = 0; k < n; k++) {
            double u = Math.max(e, Math.min(PW - 1 - e, xy[k * 2] / Rules.PLOT - 0.5));
            double v = Math.max(e, Math.min(PH - 1 - e, xy[k * 2 + 1] / Rules.PLOT - 0.5));
            if (m > 0 && Math.hypot(p[m * 2 - 2] - u, p[m * 2 - 1] - v) < 0.5) continue;
            p[m * 2] = u;
            p[m * 2 + 1] = v;
            m++;
        }
        while (m > 3 && Math.hypot(p[0] - p[m * 2 - 2], p[1] - p[m * 2 - 1]) < 0.5) m--;
        if (m < 3) return null;
        double area = Math.abs(area2(p, m)) / 2;
        if (area < 4) return null;
        double tol = Math.max(1.0, Math.min(3.5, 0.07 * Math.sqrt(area)));
        double[] s = simplify(p, m, tol);
        int sm = s.length / 2;
        if (sm < 3) return null;
        int[] out = clean(straighten(s, sm, tol, streetAngle), PW, PH);
        if (out == null || !simple(out)) out = clean(s, PW, PH);
        if (out == null || !simple(out)) out = clean(hull(s, sm), PW, PH);
        if (out == null || !simple(out)) return null;
        if (Math.abs(area2i(out)) < 8) return null;
        if (raster(out, PW, PH).interior.length < 1) return null;
        return out;
    }

    /** The streets' direction near a box (meters), from the town's road lines, modulo 90 degrees; NaN if none rules. */
    public static float streetAngle(Town t, float x0, float y0, float x1, float y1) {
        double c = 0, s = 0, w = 0;
        for (Town.Shape sh : t.lines) {
            if (sh.kind > ZcmMap.L_SERVICE || sh.xy == null) continue;
            if (sh.x1 < x0 || sh.x0 > x1 || sh.y1 < y0 || sh.y0 > y1) continue;
            float[] a = sh.xy;
            for (int k = 0; k + 3 < a.length; k += 2) {
                float mx = (a[k] + a[k + 2]) / 2, my = (a[k + 1] + a[k + 3]) / 2;
                if (mx < x0 || mx > x1 || my < y0 || my > y1) continue;
                double dx = a[k + 2] - a[k], dy = a[k + 3] - a[k + 1], len = Math.hypot(dx, dy);
                if (len < 1) continue;
                double th = 4 * Math.atan2(dy, dx);
                c += len * Math.cos(th);
                s += len * Math.sin(th);
                w += len;
            }
        }
        if (w < 50 || Math.hypot(c, s) < 0.3 * w) return Float.NaN;
        return (float) (Math.atan2(s, c) / 4);
    }

    private static double area2(double[] p, int m) {
        double a = 0;
        for (int k = 0; k < m; k++) {
            int k2 = (k + 1) % m;
            a += p[k * 2] * p[k2 * 2 + 1] - p[k2 * 2] * p[k * 2 + 1];
        }
        return a;
    }

    private static long area2i(int[] p) {
        int c = p.length / 2;
        long a = 0;
        for (int k = 0; k < c; k++) {
            int k2 = (k + 1) % c;
            a += (long) p[k * 2] * p[k2 * 2 + 1] - (long) p[k2 * 2] * p[k * 2 + 1];
        }
        return a;
    }

    /** Douglas-Peucker on a ring, split at the point farthest from the first so both halves simplify well. */
    private static double[] simplify(double[] p, int m, double tol) {
        double[] closed = java.util.Arrays.copyOf(p, (m + 1) * 2);
        closed[m * 2] = p[0];
        closed[m * 2 + 1] = p[1];
        boolean[] keep = new boolean[m + 1];
        keep[0] = keep[m] = true;
        int far = 0;
        double fd = -1;
        for (int k = 1; k < m; k++) {
            double d = Math.hypot(p[k * 2] - p[0], p[k * 2 + 1] - p[1]);
            if (d > fd) {
                fd = d;
                far = k;
            }
        }
        keep[far] = true;
        dp(closed, 0, far, tol, keep);
        dp(closed, far, m, tol, keep);
        int c = 0;
        for (int k = 0; k < m; k++) if (keep[k]) c++;
        double[] out = new double[c * 2];
        int o = 0;
        for (int k = 0; k < m; k++)
            if (keep[k]) {
                out[o++] = p[k * 2];
                out[o++] = p[k * 2 + 1];
            }
        return out;
    }

    private static void dp(double[] p, int a, int b, double tol, boolean[] keep) {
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

    /** Sides within this of a street direction (or a 45 degree step from it) take it. */
    static final double SNAP = Math.toRadians(14);

    /**
     * Each side turned to the nearest street (or 45 degree) direction if it is within {@link #SNAP}, runs of sides
     * that end up going the same way made one, and the corners put where the turned sides meet (or left where they
     * were, when two sides are nearly parallel or the meeting point is far off). Null if fewer than three sides stay.
     */
    private static double[] straighten(double[] s, int m, double tol, float street) {
        double[] dir = new double[m], mx = new double[m], my = new double[m], wt = new double[m];
        for (int k = 0; k < m; k++) {
            int k2 = (k + 1) % m;
            double dx = s[k2 * 2] - s[k * 2], dy = s[k2 * 2 + 1] - s[k * 2 + 1];
            dir[k] = snapAngle(Math.atan2(dy, dx), street);
            mx[k] = (s[k * 2] + s[k2 * 2]) / 2;
            my[k] = (s[k * 2 + 1] + s[k2 * 2 + 1]) / 2;
            wt[k] = Math.hypot(dx, dy);
        }
        int start = -1;
        for (int k = 0; k < m; k++)
            if (!same(dir[(k + m - 1) % m], dir[k])) {
                start = k;
                break;
            }
        if (start < 0) return null;
        double[] ld = new double[m], lx = new double[m], ly = new double[m], lw = new double[m];
        int[] v0 = new int[m];
        int ln = 0;
        for (int j = 0; j < m; j++) {
            int k = (start + j) % m;
            if (ln > 0 && same(ld[ln - 1], dir[k])) {
                lx[ln - 1] += mx[k] * wt[k];
                ly[ln - 1] += my[k] * wt[k];
                lw[ln - 1] += wt[k];
                continue;
            }
            ld[ln] = dir[k];
            lx[ln] = mx[k] * wt[k];
            ly[ln] = my[k] * wt[k];
            lw[ln] = wt[k];
            v0[ln] = k;
            ln++;
        }
        if (ln < 3) return null;
        for (int i = 0; i < ln; i++) {
            lx[i] /= Math.max(1e-9, lw[i]);
            ly[i] /= Math.max(1e-9, lw[i]);
        }
        double[] out = new double[ln * 2];
        double minSin = Math.sin(Math.toRadians(15));
        for (int i = 0; i < ln; i++) {
            int a = (i + ln - 1) % ln;
            double ox = s[v0[i] * 2], oy = s[v0[i] * 2 + 1];
            double ax = Math.cos(ld[a]), ay = Math.sin(ld[a]), bx = Math.cos(ld[i]), by = Math.sin(ld[i]);
            double den = ax * by - ay * bx;
            double rx = ox, ry = oy;
            if (Math.abs(den) >= minSin) {
                double qx = lx[i] - lx[a], qy = ly[i] - ly[a];
                double t = (qx * by - qy * bx) / den;
                double ix = lx[a] + ax * t, iy = ly[a] + ay * t;
                if (Math.hypot(ix - ox, iy - oy) <= 3 * tol) {
                    rx = ix;
                    ry = iy;
                }
            }
            out[i * 2] = rx;
            out[i * 2 + 1] = ry;
        }
        return out;
    }

    /** Rounded to plot centers, kept on the grid, with repeated, in-line and spur corners dropped; null if under 3. */
    private static int[] clean(double[] pts, int PW, int PH) {
        if (pts == null) return null;
        int m = pts.length / 2;
        int[] p = new int[m * 2];
        for (int k = 0; k < m; k++) {
            p[k * 2] = (int) Math.max(EDGE_MARGIN, Math.min(PW - 1 - EDGE_MARGIN, Math.round(pts[k * 2])));
            p[k * 2 + 1] = (int) Math.max(EDGE_MARGIN, Math.min(PH - 1 - EDGE_MARGIN, Math.round(pts[k * 2 + 1])));
        }
        boolean changed = true;
        while (changed && m >= 3) {
            changed = false;
            for (int k = 0; k < m && m >= 3; k++) {
                int a = (k + m - 1) % m, b = (k + 1) % m;
                long ux = p[k * 2] - p[a * 2], uy = p[k * 2 + 1] - p[a * 2 + 1];
                long vx = p[b * 2] - p[k * 2], vy = p[b * 2 + 1] - p[k * 2 + 1];
                if ((ux == 0 && uy == 0) || ux * vy - uy * vx == 0) {
                    System.arraycopy(p, (k + 1) * 2, p, k * 2, (m - k - 1) * 2);
                    m--;
                    changed = true;
                    k--;
                }
            }
        }
        if (m < 3) return null;
        return Arrays.copyOf(p, m * 2);
    }

    /** Does this closed outline keep clear of itself (no two sides that aren't neighbours touch)? */
    static boolean simple(int[] p) {
        int m = p.length / 2;
        for (int i = 0; i < m; i++) {
            int i2 = (i + 1) % m;
            for (int j = i + 1; j < m; j++) {
                int j2 = (j + 1) % m;
                if (j == i2 || j2 == i) {
                    // neighbours: they share a corner and must not fold back over each other
                    continue;
                }
                if (touch(p[i * 2], p[i * 2 + 1], p[i2 * 2], p[i2 * 2 + 1], p[j * 2], p[j * 2 + 1], p[j2 * 2], p[j2 * 2 + 1])) return false;
            }
        }
        return true;
    }

    private static long orient(long ax, long ay, long bx, long by, long cx, long cy) {
        long v = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        return v > 0 ? 1 : v < 0 ? -1 : 0;
    }

    private static boolean onSeg(long ax, long ay, long bx, long by, long cx, long cy) {
        return Math.min(ax, bx) <= cx && cx <= Math.max(ax, bx) && Math.min(ay, by) <= cy && cy <= Math.max(ay, by);
    }

    private static boolean touch(long ax, long ay, long bx, long by, long cx, long cy, long dx, long dy) {
        long o1 = orient(ax, ay, bx, by, cx, cy), o2 = orient(ax, ay, bx, by, dx, dy);
        long o3 = orient(cx, cy, dx, dy, ax, ay), o4 = orient(cx, cy, dx, dy, bx, by);
        if (o1 != o2 && o3 != o4) return true;
        if (o1 == 0 && onSeg(ax, ay, bx, by, cx, cy)) return true;
        if (o2 == 0 && onSeg(ax, ay, bx, by, dx, dy)) return true;
        if (o3 == 0 && onSeg(cx, cy, dx, dy, ax, ay)) return true;
        return o4 == 0 && onSeg(cx, cy, dx, dy, bx, by);
    }

    /** The convex hull of the points (monotone chain), as a ring. */
    private static double[] hull(double[] s, int m) {
        Integer[] idx = new Integer[m];
        for (int k = 0; k < m; k++) idx[k] = k;
        final double[] q = s;
        Arrays.sort(idx, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                int c = Double.compare(q[a * 2], q[b * 2]);
                return c != 0 ? c : Double.compare(q[a * 2 + 1], q[b * 2 + 1]);
            }
        });
        int[] h = new int[2 * m];
        int k = 0;
        for (int i = 0; i < m; i++) {
            while (k >= 2 && cross(s, h[k - 2], h[k - 1], idx[i]) <= 0) k--;
            h[k++] = idx[i];
        }
        for (int i = m - 2, t = k + 1; i >= 0; i--) {
            while (k >= t && cross(s, h[k - 2], h[k - 1], idx[i]) <= 0) k--;
            h[k++] = idx[i];
        }
        int c = Math.max(0, k - 1);
        double[] out = new double[c * 2];
        for (int i = 0; i < c; i++) {
            out[i * 2] = s[h[i] * 2];
            out[i * 2 + 1] = s[h[i] * 2 + 1];
        }
        return out;
    }

    private static double cross(double[] s, int o, int a, int b) {
        return (s[a * 2] - s[o * 2]) * (s[b * 2 + 1] - s[o * 2 + 1]) - (s[a * 2 + 1] - s[o * 2 + 1]) * (s[b * 2] - s[o * 2]);
    }

    private static boolean same(double a, double b) {
        double d = Math.abs(a - b) % Math.PI;
        return Math.min(d, Math.PI - d) < Math.toRadians(1) && Math.cos(a - b) > 0;
    }

    /**
     * An angle turned to the nearest of the street directions and 45 degree steps from them, or of plain 45 degree
     * steps, if one is within SNAP (the streets' win a near tie).
     */
    static double snapAngle(double a, float street) {
        double best = a, bd = SNAP;
        for (int set = 0; set < 2; set++) {
            if (set == 0 && Float.isNaN(street)) continue;
            double base = set == 0 ? street : 0, bias = set == 0 ? Math.toRadians(3) : 0;
            for (int k = -8; k <= 8; k++) {
                double c = base + k * Math.PI / 4;
                double dd = Math.abs(Math.atan2(Math.sin(a - c), Math.cos(a - c))) - bias;
                if (dd < bd) {
                    bd = dd;
                    best = c;
                }
            }
        }
        return best;
    }

    /**
     * Plots from the map's edge a haven's walls must keep (so the map's edge plots are never all walled in: there is
     * always ground outside every haven for the outbreak) [O, 3.1].
     */
    public static final int EDGE_MARGIN = 2;

    /** Are all an outline's corners (so all its walls) at least {@link #EDGE_MARGIN} plots from the map's edge? */
    public static boolean offEdge(int[] poly, int PW, int PH) {
        for (int k = 0; k + 1 < poly.length; k += 2)
            if (poly[k] < EDGE_MARGIN || poly[k + 1] < EDGE_MARGIN || poly[k] > PW - 1 - EDGE_MARGIN || poly[k + 1] > PH - 1 - EDGE_MARGIN)
                return false;
        return true;
    }

    /**
     * Can this outline be added as a haven? Null if so, else why not. It must be clear of other havens, or wholly
     * inside one's interior, or hold others wholly inside its own interior. There is no limit on how many: money is.
     */
    public String canAddHaven(int[] poly) {
        if (poly == null) return "Draw a bigger haven";
        if (!offEdge(poly, PW, PH)) return "Keep the haven off the map's edge: the outbreak must have somewhere to start";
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
