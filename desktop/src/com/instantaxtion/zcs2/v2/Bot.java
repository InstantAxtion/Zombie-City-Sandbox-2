package com.instantaxtion.zcs2.v2;

/**
 * A player for the balance runs, planning and playing through the same plan and commands as the screen, using only
 * what a player can see.
 *
 * <ul>
 * <li>NOTHING: no plan; no abilities.</li>
 * <li>BASIC: one square haven round the busiest part of town, a gate on each side, riflemen on the biggest
 * buildings inside.</li>
 * <li>GOOD: the haven sized to the money, gates on streets, riflemen spread along the walls zombies can reach
 * (not the map's edge or the shore), autoguns by the gates,
 * stronger walls with what's left, a marksman per side aimed out, the skill points on air drops and bomb runs,
 * used in battle on the thickest crowds of zombies away from people.</li>
 * <li>EXCELLENT: what a practised player does. The haven placed for people and class buildings (workshops,
 * precincts, markets, loudspeakers...), a gate on every street crossing its wall, rally points that walk the people
 * outside in through them, a civic hall set to Loudspeaker, riflemen where they reach farthest past the wall,
 * mortar crews, autoguns and marksmen, caltrops in the streets along the wall, walls raised with what's left; in
 * battle, troopers on the outbreaks, strikes on swarm knots and on crowds clear of people, the gunship over the
 * horde at the walls.</li>
 * </ul>
 */
final class Bot {
    static final int NOTHING = 0, BASIC = 1, GOOD = 2, EXCELLENT = 3;
    static final String[] NAME = {"nothing", "basic", "good", "excellent"};

    final int level;
    final Scenario sc;
    final Town town;
    final int[] pop;

    Bot(int level, Scenario sc, Town town) {
        this.level = level;
        this.sc = sc;
        this.town = town;
        this.pop = Layout.spread(town, sc.people);
    }

    /** The plan (empty for NOTHING). */
    Plan plan() {
        Plan p = new Plan();
        if (level == NOTHING) return p;
        if (level == EXCELLENT) return excellentPlan();
        Layout l0 = new Layout(town, p, pop);
        int money = sc.money(l0.population);
        int sp = sc.skillPoints(l0.population);
        // the haven: a square round the most people, its walls about a quarter (basic: a fifth) of the money
        float budgetWalls = money * (level == GOOD ? 0.28f : 0.2f);
        int halfPlots = Math.max(4, Math.min(40, (int) (budgetWalls / (8 * Rules.WALL_COST))));
        int[] best = center(l0, halfPlots);
        int cx = best[0], cy = best[1];
        p.havens.add(new int[]{cx - halfPlots, cy - halfPlots, cx + halfPlots, cy - halfPlots, cx + halfPlots, cy + halfPlots,
                cx - halfPlots, cy + halfPlots});
        Layout l = new Layout(town, p, pop);
        // a gate on each side: the open wall plot with a road nearest the side's middle
        for (int side = 0; side < 4; side++) {
            int bestW = -1;
            float bd = Float.MAX_VALUE;
            for (int w = 0; w < l.wN; w++) {
                if (l.wSide[w] != side || l.wUnder[w] || !roadPlot(l, l.wPlot[w])) continue;
                int q = l.wPlot[w];
                float mx = side == 0 || side == 2 ? cx : side == 1 ? cx + halfPlots : cx - halfPlots;
                float my = side == 1 || side == 3 ? cy : side == 0 ? cy - halfPlots : cy + halfPlots;
                float d = Math.abs(q % l.PW - mx) + Math.abs(q / l.PW - my);
                if (d < bd) {
                    bd = d;
                    bestW = w;
                }
            }
            if (bestW < 0)
                for (int w = 0; w < l.wN; w++) if (l.wSide[w] == side && !l.wUnder[w]) { bestW = w; break; }
            if (bestW >= 0) p.gates.add(l.wPlot[bestW]);
        }
        l = new Layout(town, p, pop);
        // riflemen: buildings inside, nearest the wall first (basic: the biggest)
        float unitsShare = level == GOOD ? 0.55f : 0.7f;
        int unitBudget = (int) ((money - l.total) * unitsShare);
        int[] order = buildingsInside(l, cx, cy, halfPlots, level == GOOD);
        int spent = 0;
        if (level == GOOD) {
            // first one by every eighth plot of wall the zombies can get at, so no stretch is left bare
            java.util.List<Integer> exposed = exposedWalls(l);
            for (int k = 0; k < exposed.size(); k += 8) {
                int q = l.wPlot[exposed.get(k)];
                int b = nearestFree(p, l, (q % l.PW + 0.5f) * Rules.PLOT, (q / l.PW + 0.5f) * Rules.PLOT, 100, true);
                if (b < 0) continue;
                int price = l.unitPrice(b, Rules.RIFLEMEN, 0, 1);
                if (spent + price > unitBudget) break;
                p.addUnit(b, Rules.RIFLEMEN, 0);
                spent += price;
            }
        }
        for (int b : order) {
            if (p.unitOn(b) >= 0) continue;
            int price = l.unitPrice(b, Rules.RIFLEMEN, 0, 1);
            if (spent + price > unitBudget) continue;
            p.addUnit(b, Rules.RIFLEMEN, 0);
            spent += price;
            if (p.uBld.n >= (level == GOOD ? 60 : 25)) break;
        }
        l = new Layout(town, p, pop);
        if (level == GOOD) {
            // autoguns on buildings near the gates
            for (int k = 0; k < p.gates.n && l.total + 100 < money; k++) {
                int q = p.gates.a[k];
                int b = nearestFree(p, l, (q % l.PW + 0.5f) * Rules.PLOT, (q / l.PW + 0.5f) * Rules.PLOT, 120, true);
                if (b < 0) continue;
                p.addUnit(b, Rules.AUTOGUN, 0);
                Layout t = new Layout(town, p, pop);
                if (t.total > money) p.removeUnit(p.uBld.n - 1);
                else l = t;
            }
            // a marksman on each side, aimed out
            for (int side = 0; side < 4 && sc.units[Rules.MARKSMAN]; side++) {
                float mx = (cx + (side == 1 ? halfPlots - 3 : side == 3 ? -halfPlots + 3 : 0)) * Rules.PLOT;
                float my = (cy + (side == 2 ? halfPlots - 3 : side == 0 ? -halfPlots + 3 : 0)) * Rules.PLOT;
                int b = nearestFree(p, l, mx, my, 100, true);
                if (b < 0) continue;
                p.addUnit(b, Rules.MARKSMAN, side == 0 ? 270 : side == 1 ? 0 : side == 2 ? 90 : 180);
                Layout t = new Layout(town, p, pop);
                if (t.total > money) p.removeUnit(p.uBld.n - 1);
                else l = t;
            }
            // what's left: walls to level 2, a side at a time
            for (int side = 0; side < 4; side++) {
                Plan copy = p.copy();
                for (int w = 0; w < l.wN; w++) if (l.wSide[w] == side && l.wLevel[w] < 2) p.setLevel(l.wPlot[w], 2);
                Layout t = new Layout(town, p, pop);
                if (t.total > money) {
                    p = copy;
                    break;
                }
                l = t;
            }
        }
        // skill points: air drops, then bomb runs
        int left = sp;
        int[] wants = level == GOOD ? new int[]{Rules.AB_DROP, Rules.AB_BOMB, Rules.AB_DROP, Rules.AB_PINPOINT} : new int[]{Rules.AB_DROP};
        for (int round = 0; round < 6; round++)
            for (int a : wants) {
                if (!sc.abilities[a] || left < Rules.AB_SP[a] || p.abilities[a] >= Rules.AB_MAX_LEVEL) continue;
                p.abilities[a]++;
                left -= Rules.AB_SP[a];
            }
        return p;
    }

    private static boolean roadPlot(Layout l, int q) {
        int px = q % l.PW, py = q / l.PW;
        for (int dy = 0; dy < 2; dy++)
            for (int dx = 0; dx < 2; dx++) {
                int x = px * 2 + dx, y = py * 2 + dy;
                if (x < l.town.W && y < l.town.H && l.town.cell[y * l.town.W + x] == Town.ROAD) return true;
            }
        return false;
    }

    /** The plot square (center) holding the most people, on a coarse grid. */
    private int[] center(Layout l, int half) {
        int bestX = l.PW / 2, bestY = l.PH / 2;
        long bestP = -1;
        int step = Math.max(4, half / 2);
        for (int y = half + 1; y < l.PH - half - 1; y += step)
            for (int x = half + 1; x < l.PW - half - 1; x += step) {
                long people = 0;
                for (int b = 0; b < town.bN; b++) {
                    int bx = (int) (town.bCx[b] / Rules.PLOT), by = (int) (town.bCy[b] / Rules.PLOT);
                    if (Math.abs(bx - x) < half && Math.abs(by - y) < half) people += pop[b];
                }
                if (people > bestP) {
                    bestP = people;
                    bestX = x;
                    bestY = y;
                }
            }
        return new int[]{bestX, bestY};
    }

    /**
     * The wall plots zombies can get at: not under a building or over water, with open ground outside every haven
     * next to them (a wall along the map's edge or the shore faces nothing).
     */
    static java.util.List<Integer> exposedWalls(Layout l) {
        // the ground outside the havens that the roads out of town or a home outside lead to
        Town t = l.town;
        boolean[] out0 = new boolean[t.W * t.H];
        int[] queue = new int[t.W * t.H];
        int qn = 0;
        for (int b = 0; b < t.bN; b++) {
            int door = t.bDoor[b];
            if (door >= 0 && l.havenOfCell(door) < 0 && !out0[door]) {
                out0[door] = true;
                queue[qn++] = door;
            }
        }
        for (Town.Exit e : t.exits)
            for (int c : e.cells)
                if (!out0[c] && !t.solid(c) && l.havenOfCell(c) < 0) {
                    out0[c] = true;
                    queue[qn++] = c;
                }
        for (int k = 0; k < qn; k++) {
            int c = queue[k], cx = c % t.W, cy = c / t.W;
            for (int d = 0; d < 4; d++) {
                int nx = cx + Sim.DX[d], ny = cy + Sim.DY[d];
                if (nx < 0 || ny < 0 || nx >= t.W || ny >= t.H) continue;
                int n = ny * t.W + nx;
                if (out0[n] || t.solid(n) || l.havenOfCell(n) >= 0) continue;
                out0[n] = true;
                queue[qn++] = n;
            }
        }
        java.util.List<Integer> out = new java.util.ArrayList<Integer>();
        for (int w = 0; w < l.wN; w++) {
            if (l.wUnder[w]) continue;
            int q = l.wPlot[w], px = q % l.PW, py = q / l.PW;
            boolean open = false;
            // a cell next to the plot's cells, outside, that zombies can get to
            for (int cy = py * 2 - 1; cy <= py * 2 + 2 && !open; cy++)
                for (int cx = px * 2 - 1; cx <= px * 2 + 2 && !open; cx++) {
                    if (cx < 0 || cy < 0 || cx >= t.W || cy >= t.H) continue;
                    if (out0[cy * t.W + cx]) open = true;
                }
            if (open) out.add(w);
        }
        return out;
    }

    /** Buildings at least half inside, nearest a wall zombies can get at first (or the biggest first). */
    private int[] buildingsInside(Layout l, int cx, int cy, int half, boolean byWall) {
        java.util.List<Integer> in = new java.util.ArrayList<Integer>();
        for (int b = 0; b < town.bN; b++) if (l.bSupply[b] >= 0 && town.bCellN[b] >= 2) in.add(b);
        final float[] key = new float[town.bN];
        java.util.List<Integer> exposed = byWall ? exposedWalls(l) : null;
        for (int b : in) {
            if (!byWall) {
                key[b] = -town.bArea[b];
                continue;
            }
            float best = Float.MAX_VALUE;
            for (int w : exposed) {
                int q = l.wPlot[w];
                float dx = (q % l.PW + 0.5f) * Rules.PLOT - town.bCx[b], dy = (q / l.PW + 0.5f) * Rules.PLOT - town.bCy[b];
                best = Math.min(best, dx * dx + dy * dy);
            }
            key[b] = best;
        }
        java.util.Collections.sort(in, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return Float.compare(key[a], key[b]);
            }
        });
        int[] out = new int[in.size()];
        for (int k = 0; k < out.length; k++) out[k] = in.get(k);
        return out;
    }

    private int nearestFree(Plan p, Layout l, float x, float y, float r, boolean inside) {
        int best = -1;
        float bd = r * r;
        for (int b = 0; b < town.bN; b++) {
            if (p.unitOn(b) >= 0 || town.bCellN[b] < 2 || (inside && l.bSupply[b] < 0)) continue;
            float dx = town.bCx[b] - x, dy = town.bCy[b] - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = b;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ playing

    private int next;

    /** Called before each step: uses abilities on the thickest crowds of zombies. */
    void act(Sim s) {
        if (level == EXCELLENT) {
            excellentAct(s);
            return;
        }
        if (level == NOTHING || s.tick < next) return;
        next = s.tick + 30;
        if (s.zombies < 6) return;
        // the thickest crowd of zombies, and how many people are near it
        int best = -1, bestN = 0;
        int BW = s.BW, BH = s.BH;
        for (int b = 0; b < BW * BH; b++) {
            int c = s.zCount[b];
            if (c > bestN) {
                bestN = c;
                best = b;
            }
        }
        if (best < 0) return;
        float x = (best % BW + 0.5f) * Sim.BUCKET, y = (best / BW + 0.5f) * Sim.BUCKET;
        if (s.chargesLeft(Rules.AB_DROP) > 0 && s.zombies > 15) s.command(Sim.C_ABILITY, Rules.AB_DROP, -1, x, y, x, y);
        if (level == GOOD && bestN >= 8 && !peopleNear(s, x, y, 50)) {
            if (s.chargesLeft(Rules.AB_BOMB) > 0) s.command(Sim.C_ABILITY, Rules.AB_BOMB, -1, x - 100, y, x + 100, y);
            else if (s.chargesLeft(Rules.AB_PINPOINT) > 0) s.command(Sim.C_ABILITY, Rules.AB_PINPOINT, -1, x, y, x, y);
        }
    }

    private static boolean peopleNear(Sim s, float x, float y, float r) {
        for (int i = 0; i < s.n; i++) {
            if (s.kind[i] != Sim.K_CIV && s.kind[i] != Sim.K_OFFICER) continue;
            if (Sim.d2(s.x[i], s.y[i], x, y) < r * r) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the excellent player

    /** What a class building inside the haven is worth, in people. */
    private static float classValue(int cls) {
        switch (cls) {
            case Rules.CL_WORKSHOP: return 250;
            case Rules.CL_AIRLIFT: return 300;
            case Rules.CL_SPEAKER: case Rules.CL_CIVIC: return 200;
            case Rules.CL_PRECINCT: return 150;
            case Rules.CL_MARKET: case Rules.CL_COMMAND: case Rules.CL_DEPOT: case Rules.CL_RELAY: return 100;
            case Rules.CL_CLINIC: case Rules.CL_ARMORY: return 40;
            case Rules.CL_SURPLUS: return 20;
            case Rules.CL_FUEL: return -400;
            default: return 0;
        }
    }

    /**
     * The square haven (center and half side, plots) worth the most: its people and class buildings, less a price
     * for each wall plot zombies could stand at (over open ground; walls over water or under buildings are free to
     * hold). Sides from 60% to 120% of what the wall budget buys.
     */
    private java.util.List<int[]> havenExcellent(Layout l, int half0) {
        int PW = l.PW, PH = l.PH;
        // prefix sums of people and class worth by plot, and the open plots
        float[] val = new float[(PW + 1) * (PH + 1)];
        for (int b = 0; b < town.bN; b++) {
            int px = Math.max(0, Math.min(PW - 1, (int) (town.bCx[b] / Rules.PLOT))), py = Math.max(0, Math.min(PH - 1, (int) (town.bCy[b] / Rules.PLOT)));
            val[(py + 1) * (PW + 1) + px + 1] += pop[b] + (town.bClass[b] != 0 ? classValue(town.bClass[b]) : 0);
        }
        for (int y = 1; y <= PH; y++)
            for (int x = 1; x <= PW; x++)
                val[y * (PW + 1) + x] += val[(y - 1) * (PW + 1) + x] + val[y * (PW + 1) + x - 1] - val[(y - 1) * (PW + 1) + x - 1];
        boolean[] open = new boolean[PW * PH];
        for (int q = 0; q < PW * PH; q++) open[q] = l.openCells(q) > 0;
        // buildings a gun could stand on, by 64 m bucket
        final int G = 8, GW = (PW + G - 1) / G, GH = (PH + G - 1) / G;
        java.util.List<java.util.List<Integer>> grid = new java.util.ArrayList<java.util.List<Integer>>();
        for (int k = 0; k < GW * GH; k++) grid.add(new java.util.ArrayList<Integer>());
        for (int b = 0; b < town.bN; b++) {
            if (town.bCellN[b] < 2) continue;
            int gx = Math.max(0, Math.min(GW - 1, (int) (town.bCx[b] / Rules.PLOT) / G)), gy = Math.max(0, Math.min(GH - 1, (int) (town.bCy[b] / Rules.PLOT) / G));
            grid.get(gy * GW + gx).add(b);
        }
        final java.util.List<int[]> cands = new java.util.ArrayList<int[]>();
        final java.util.List<Float> vals = new java.util.ArrayList<Float>();
        for (int f = 6; f <= 12; f += 2) {
            int half = Math.max(5, Math.min(Math.min(PW, PH) / 2 - 2, half0 * f / 10));
            int step = Math.max(2, half / 5);
            for (int y = half + 1; y < PH - half - 1; y += step)
                for (int x = half + 1; x < PW - half - 1; x += step) {
                    int x0 = x - half + 1, y0 = y - half + 1, x1 = x + half, y1 = y + half; // interior, inclusive
                    float v = val[y1 * (PW + 1) + x1] - val[(y0 - 1) * (PW + 1) + x1] - val[y1 * (PW + 1) + x0 - 1]
                            + val[(y0 - 1) * (PW + 1) + x0 - 1];
                    int exposed = 0, bare = 0;
                    for (int k = -half; k <= half; k++)
                        for (int e = 0; e < 4; e++) {
                            int qx = e == 0 || e == 1 ? x + k : e == 2 ? x - half : x + half;
                            int qy = e == 0 ? y - half : e == 1 ? y + half : y + k;
                            if (!open[qy * PW + qx]) continue;
                            exposed++;
                            // a wall plot that too few buildings inside could cover from 120 m
                            if ((k & 3) == 0 && !coverable(grid, GW, GH, G, qx, qy, x, y, half)) bare += 4;
                        }
                    v -= EX_EXPOSED * exposed + EX_BARE * bare;
                    cands.add(new int[]{x, y, half});
                    vals.add(v);
                }
        }
        // the best few, each clear of the ones before it
        Integer[] order = new Integer[cands.size()];
        for (int k = 0; k < order.length; k++) order[k] = k;
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                int c = Float.compare(vals.get(b), vals.get(a));
                return c != 0 ? c : a - b;
            }
        });
        java.util.List<int[]> out = new java.util.ArrayList<int[]>();
        for (int k : order) {
            int[] c = cands.get(k);
            boolean apart = true;
            for (int[] o : out)
                if (Math.abs(o[0] - c[0]) + Math.abs(o[1] - c[1]) < Math.max(o[2], c[2]) / 2 && Math.abs(o[2] - c[2]) < c[2] / 4) apart = false;
            if (!apart) continue;
            out.add(c);
            if (out.size() >= EX_CANDIDATES) break;
        }
        if (out.isEmpty()) out.add(new int[]{PW / 2, PH / 2, half0});
        return out;
    }

    /**
     * The excellent player's plan: a few havens worth the most are each planned in full, and played once on a
     * practice outbreak (another attempt's: a player who has played the stage before knows the town, not where it
     * starts); the plan that saved the most is the one played.
     */
    private Plan excellentPlan() {
        Layout l0 = new Layout(town, new Plan(), pop);
        int money = sc.money(l0.population);
        java.util.List<int[]> cands = havenExcellent(l0, Math.max(5, Math.min(70, (int) (money * EX_WALLS / (8 * Rules.WALL_COST)))));
        Plan best = null;
        float bestScore = -2;
        float[] bestEx = null;
        for (int[] c : cands) {
            Plan p = excellentPlan(c[0], c[1], c[2]);
            float[] ex = {exCx, exCy, exHalf};
            float score = 0;
            if (cands.size() > 1) {
                // the small early stages are quick to play: two practice outbreaks there, the worst one counts
                int runs = sc.stage <= 3 ? 2 : 1;
                score = Float.MAX_VALUE;
                for (int r = 0; r < runs; r++) {
                    Scenario practice = sc.copy();
                    practice.attempt = sc.attempt + 1000 * (r + 1);
                    Bot b = new Bot(EXCELLENT, practice, town);
                    b.exCx = ex[0];
                    b.exCy = ex[1];
                    b.exHalf = ex[2];
                    Sim s = new Sim(town, practice, p.copy(), b.pop);
                    // how near the walls came to falling counts too: a plan that only just held is a gamble
                    float closest = 1;
                    while (s.outcome == Sim.RUNNING) {
                        b.act(s);
                        s.step();
                        if (s.tick % 10 == 0)
                            for (int w = 0; w < s.lay.wN; w++)
                                if (s.lay.wHaven[w] >= 0 && !s.lay.wUnder[w]) closest = Math.min(closest, s.wallHp[w] / s.wallMax[w]);
                    }
                    score = Math.min(score, (s.outcome == Sim.WON ? 0 : -1) + s.savedShare() - EX_RISK * (1 - closest));
                    if (System.getProperty("bot.debug") != null)
                        System.out.printf("candidate %d,%d half %d: practice %s %.1f%% in %.1f min, walls down to %.0f%%%n", c[0], c[1], c[2],
                                s.outcome == Sim.WON ? "won" : "lost", s.savedShare() * 100, s.tick * Sim.DT / 60, closest * 100);
                }
            }
            if (best == null || score > bestScore) {
                best = p;
                bestScore = score;
                bestEx = ex;
            }
        }
        exCx = bestEx[0];
        exCy = bestEx[1];
        exHalf = bestEx[2];
        return best;
    }

    private Plan excellentPlan(int cx, int cy, int halfPlots) {
        Plan p = new Plan();
        Layout l0 = new Layout(town, p, pop);
        int money = sc.money(l0.population);
        int sp = sc.skillPoints(l0.population);
        p.havens.add(new int[]{cx - halfPlots, cy - halfPlots, cx + halfPlots, cy - halfPlots, cx + halfPlots, cy + halfPlots,
                cx - halfPlots, cy + halfPlots});
        Layout l = new Layout(town, p, pop);
        // a gate on every street that crosses the wall (the middle of each run of street plots), up to 4 a side
        for (int side = 0; side < 4; side++) {
            java.util.List<int[]> runs = new java.util.ArrayList<int[]>();
            int[] cur = null;
            // the side's wall plots in order along it
            java.util.List<Integer> ws = new java.util.ArrayList<Integer>();
            for (int w = 0; w < l.wN; w++) if (l.wSide[w] == side) ws.add(w);
            for (int w : ws) {
                boolean road = !l.wUnder[w] && roadPlot(l, l.wPlot[w]);
                if (road) {
                    if (cur == null) {
                        cur = new int[]{w, w, 0};
                        runs.add(cur);
                    }
                    cur[1] = w;
                    cur[2]++;
                } else cur = null;
            }
            java.util.Collections.sort(runs, new java.util.Comparator<int[]>() {
                public int compare(int[] a, int[] b) {
                    return b[2] - a[2];
                }
            });
            for (int k = 0; k < runs.size() && k < 4; k++) {
                int[] r = runs.get(k);
                int mid = ws.get((ws.indexOf(r[0]) + ws.indexOf(r[1])) / 2);
                p.gates.add(l.wPlot[mid]);
            }
            if (runs.isEmpty())
                for (int w : ws) if (!l.wUnder[w]) { p.gates.add(l.wPlot[w]); break; }
        }
        l = new Layout(town, p, pop);
        // a civic hall inside works as a Loudspeaker, unless a school already does
        boolean speaker = false;
        for (int b = 0; b < town.bN; b++) if (l.bFull[b] >= 0 && town.bClass[b] == Rules.CL_SPEAKER) speaker = true;
        if (!speaker) {
            int hall = -1;
            for (int b = 0; b < town.bN; b++)
                if (l.bFull[b] >= 0 && town.bClass[b] == Rules.CL_CIVIC && (hall < 0 || town.bArea[b] > town.bArea[hall])) hall = b;
            if (hall >= 0) p.speakerHalls.add(hall);
        }
        // rally points just inside the gates, for the people living outside nearby
        float hx0 = (cx - halfPlots) * Rules.PLOT, hx1 = (cx + halfPlots + 1) * Rules.PLOT;
        float hy0 = (cy - halfPlots) * Rules.PLOT, hy1 = (cy + halfPlots + 1) * Rules.PLOT;
        int rallyBudget = (int) (money * EX_RALLIES);
        int spentR = 0;
        final float[] gateValue = new float[p.gates.n];
        final float rr = EX_RALLY_R;
        float[][] rc = new float[p.gates.n][];
        for (int k = 0; k < p.gates.n; k++) {
            int q = p.gates.a[k];
            float gx = (q % l.PW + 0.5f) * Rules.PLOT, gy = (q / l.PW + 0.5f) * Rules.PLOT;
            // 40 m inward
            float ix = gx < hx0 + 12 ? 40 : gx > hx1 - 12 ? -40 : 0, iy = gy < hy0 + 12 ? 40 : gy > hy1 - 12 ? -40 : 0;
            rc[k] = new float[]{gx + ix, gy + iy, rr};
            for (int b = 0; b < town.bN; b++) {
                if (l.bSupply[b] >= 0) continue;
                float dx = town.bCx[b] - rc[k][0], dy = town.bCy[b] - rc[k][1];
                if (dx * dx + dy * dy < rr * rr) gateValue[k] += pop[b];
            }
        }
        Integer[] gOrder = new Integer[p.gates.n];
        for (int k = 0; k < gOrder.length; k++) gOrder[k] = k;
        java.util.Arrays.sort(gOrder, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return Float.compare(gateValue[b], gateValue[a]);
            }
        });
        for (int k : gOrder) {
            if (p.rallies.size() >= Rules.RALLIES || gateValue[k] < EX_RALLY_MIN_PEOPLE) break;
            int cost = Rules.rallyCost(rr);
            if (spentR + cost > rallyBudget) break;
            // not over another rally's middle
            boolean near = false;
            for (float[] r : p.rallies) if (Sim.d2(r[0], r[1], rc[k][0], rc[k][1]) < (rr * 0.8f) * (rr * 0.8f)) near = true;
            if (near) continue;
            p.rallies.add(rc[k]);
            spentR += cost;
        }
        l = new Layout(town, p, pop);
        // a bridge into the haven or near it: mined, to fall under the horde (with brittle bridges, a few will do)
        if (sc.hazards[Rules.MINE]) {
            float hx0b = (cx - halfPlots) * Rules.PLOT, hx1b = (cx + halfPlots + 1) * Rules.PLOT;
            float hy0b = (cy - halfPlots) * Rules.PLOT, hy1b = (cy + halfPlots + 1) * Rules.PLOT;
            for (int b = 1; b <= town.bridges; b++) {
                int[] cells = town.bridgeCells[b];
                int near = 0;
                for (int c : cells) {
                    float x = (c % town.W + 0.5f) * Town.CELL, y = (c / town.W + 0.5f) * Town.CELL;
                    if (x >= hx0b - EX_BRIDGE_NEAR && x < hx1b + EX_BRIDGE_NEAR && y >= hy0b - EX_BRIDGE_NEAR && y < hy1b + EX_BRIDGE_NEAR) near++;
                }
                if (near == 0 || cells.length < 6) continue;
                if (sc.edges[Rules.EDGE_BRIDGES]) p.edge = Rules.EDGE_BRIDGES;
                float hp = Rules.BRIDGE_HP * (p.edge == Rules.EDGE_BRIDGES ? Rules.BRITTLE : 1);
                int mines = (int) Math.ceil(hp / Rules.MINE_BRIDGE) + 2;
                int stepC = Math.max(1, cells.length / mines);
                for (int k = 0; k < cells.length && mines > 0; k += stepC) {
                    int c = cells[k];
                    if (p.hazardAt(c) >= 0 || l.wallAt[l.plotOfCell(c)] != 0) continue;
                    p.hKind.add(Rules.MINE);
                    p.hCell.add(c);
                    mines--;
                }
            }
            l = new Layout(town, p, pop);
        }
        // mines on the streets just outside the wall where they come in (a crowd waiting at a wall goes up with one)
        if (sc.hazards[Rules.MINE]) {
            int mineBudget = (int) (money * EX_MINES);
            for (int w : exposedWalls(l)) {
                if (mineBudget < Rules.HAZARD_COST[Rules.MINE]) break;
                int q = l.wPlot[w];
                if (!roadPlot(l, q)) continue;
                int px = q % l.PW, py = q / l.PW, laid = 0;
                for (int dy = -3; dy <= 4 && laid < 2; dy++)
                    for (int dx = -3; dx <= 4 && laid < 2; dx++) {
                        int x = px * 2 + dx, y = py * 2 + dy;
                        if (x < 0 || y < 0 || x >= town.W || y >= town.H) continue;
                        int c = y * town.W + x;
                        byte k = town.cell[c];
                        if (k != Town.ROAD && k != Town.PATH) continue;
                        if (l.havenOfCell(c) >= 0 || l.wallAt[l.plotOfCell(c)] != 0 || p.hazardAt(c) >= 0) continue;
                        // not next to another mine
                        boolean close = false;
                        for (int h = 0; h < p.hKind.n; h++) {
                            int o = p.hCell.a[h];
                            if (p.hKind.a[h] == Rules.MINE && Math.abs(o % town.W - x) + Math.abs(o / town.W - y) < 3) close = true;
                        }
                        if (close) continue;
                        p.hKind.add(Rules.MINE);
                        p.hCell.add(c);
                        mineBudget -= Rules.HAZARD_COST[Rules.MINE];
                        laid++;
                    }
            }
            l = new Layout(town, p, pop);
        }
        // caltrops on the streets just outside the walls
        int caltrops = (int) (money * EX_CALTROPS);
        for (int w : exposedWalls(l)) {
            if (caltrops <= 0) break;
            int q = l.wPlot[w];
            int px = q % l.PW, py = q / l.PW;
            for (int dy = -3; dy <= 4 && caltrops > 0; dy++)
                for (int dx = -3; dx <= 4 && caltrops > 0; dx++) {
                    int x = px * 2 + dx, y = py * 2 + dy;
                    if (x < 0 || y < 0 || x >= town.W || y >= town.H) continue;
                    int c = y * town.W + x;
                    byte k = town.cell[c];
                    if (k != Town.ROAD && k != Town.PATH) continue;
                    if (l.havenOfCell(c) >= 0 || l.wallAt[l.plotOfCell(c)] != 0 || p.hazardAt(c) >= 0) continue;
                    p.hKind.add(Rules.CALTROPS);
                    p.hCell.add(c);
                    caltrops--;
                }
        }
        l = new Layout(town, p, pop);
        // riflemen where they reach farthest past the wall
        int unitBudget = (int) ((money - l.total) * EX_UNITS);
        final float[] key = new float[town.bN];
        java.util.List<Integer> in = new java.util.ArrayList<Integer>();
        for (int b = 0; b < town.bN; b++) {
            if (l.bSupply[b] < 0 || town.bCellN[b] < 2) continue;
            float bx = town.bCx[b] / Rules.PLOT, by = town.bCy[b] / Rules.PLOT;
            float toWall = (halfPlots - Math.max(Math.abs(bx - cx), Math.abs(by - cy))) * Rules.PLOT;
            float reach = Rules.range(Rules.RIFLEMEN, town.bArea[b], town.bHeight[b]) - toWall;
            if (reach < 40) continue;
            key[b] = reach;
            in.add(b);
        }
        java.util.Collections.sort(in, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return Float.compare(key[b], key[a]);
            }
        });
        // mortar crews on the tallest buildings near the middle, from stage 3
        if (sc.units[Rules.MORTAR] && sc.stage >= 3) {
            int mortars = sc.stage >= 5 ? 3 : sc.stage >= 4 ? 2 : 1;
            for (int m = 0; m < mortars; m++) {
                int bestB = -1;
                for (int b = 0; b < town.bN; b++) {
                    if (p.unitOn(b) >= 0 || l.bSupply[b] < 0 || town.bCellN[b] < 2) continue;
                    if (bestB < 0 || town.bHeight[b] > town.bHeight[bestB]) bestB = b;
                }
                if (bestB < 0) break;
                p.addUnit(bestB, Rules.MORTAR, 0);
                p.uLevel.a[p.uBld.n - 1] = 2;
                Layout t = new Layout(town, p, pop);
                if (t.total > money * 0.75f) {
                    p.removeUnit(p.uBld.n - 1);
                    break;
                }
                l = t;
            }
        }
        // riflemen: the open wall plots each covered by a few guns, the cheapest cover first
        java.util.List<Integer> wallOpen = exposedWalls(l);
        int[] cover = new int[l.wN];
        // streets bring the horde: a wall plot on one wants twice the guns
        int[] want = new int[l.wN];
        for (int w : wallOpen) want[w] = roadPlot(l, l.wPlot[w]) ? EX_COVER * 2 : EX_COVER;
        for (int u = 0; u < p.uBld.n; u++) addCover(l, cover, wallOpen, p.uBld.a[u], Rules.range(p.uKind.a[u], town.bArea[p.uBld.a[u]], town.bHeight[p.uBld.a[u]]));
        int spent = 0;
        for (int round = 0; round < 200 && p.uBld.n < 100; round++) {
            int bestB = -1;
            float bestV = 0;
            for (int b : in) {
                if (p.unitOn(b) >= 0) continue;
                int price = l.unitPrice(b, Rules.RIFLEMEN, 0, 1);
                if (spent + price > unitBudget) continue;
                float r = Rules.range(Rules.RIFLEMEN, town.bArea[b], town.bHeight[b]) - 30;
                float v = 0;
                for (int w : wallOpen) {
                    if (cover[w] >= want[w]) continue;
                    int q = l.wPlot[w];
                    float dx = (q % l.PW + 0.5f) * Rules.PLOT - town.bCx[b], dy = (q / l.PW + 0.5f) * Rules.PLOT - town.bCy[b];
                    if (dx * dx + dy * dy < r * r) v += want[w] - cover[w];
                }
                v /= price;
                if (v > bestV) {
                    bestV = v;
                    bestB = b;
                }
            }
            if (bestB < 0) break;
            spent += l.unitPrice(bestB, Rules.RIFLEMEN, 0, 1);
            p.addUnit(bestB, Rules.RIFLEMEN, 0);
            addCover(l, cover, wallOpen, bestB, Rules.range(Rules.RIFLEMEN, town.bArea[bestB], town.bHeight[bestB]));
        }
        l = new Layout(town, p, pop);
        // the walls zombies can reach raised to level 3 before anything else
        p = raiseWalls(p, 3, money);
        l = new Layout(town, p, pop);
        // marksmen (they take mutants first) spread round the exposed walls, aimed at the nearest
        for (int k = 0; k < wallOpen.size() && sc.units[Rules.MARKSMAN]; k += Math.max(1, wallOpen.size() / EX_MARKSMEN)) {
            int q = l.wPlot[wallOpen.get(k)];
            float wx = (q % l.PW + 0.5f) * Rules.PLOT, wy = (q / l.PW + 0.5f) * Rules.PLOT;
            int b = nearestFree(p, l, wx, wy, 150, true);
            if (b < 0) continue;
            int aim = (int) Math.round(Math.toDegrees(Math.atan2(wy - town.bCy[b], wx - town.bCx[b])));
            p.addUnit(b, Rules.MARKSMAN, (aim + 360) % 360);
            Layout t = new Layout(town, p, pop);
            if (t.total > money) p.removeUnit(p.uBld.n - 1);
            else l = t;
        }
        // then riflemen where they reach farthest past the wall
        for (int b : in) {
            if (p.unitOn(b) >= 0) continue;
            int price = l.unitPrice(b, Rules.RIFLEMEN, 0, 1);
            if (spent + price > unitBudget) continue;
            p.addUnit(b, Rules.RIFLEMEN, 0);
            spent += price;
            if (p.uBld.n >= 100) break;
        }
        l = new Layout(town, p, pop);
        if (l.total > money) {
            // the walls cost more than the budget left: back to the cover alone
            while (l.total > money && p.uBld.n > 0) {
                p.removeUnit(p.uBld.n - 1);
                l = new Layout(town, p, pop);
            }
        }
        // autoguns by the gates
        for (int k = 0; k < p.gates.n && l.total + 150 < money; k++) {
            int q = p.gates.a[k];
            int b = nearestFree(p, l, (q % l.PW + 0.5f) * Rules.PLOT, (q / l.PW + 0.5f) * Rules.PLOT, 100, true);
            if (b < 0) continue;
            p.addUnit(b, Rules.AUTOGUN, 0);
            Layout t = new Layout(town, p, pop);
            if (t.total > money) p.removeUnit(p.uBld.n - 1);
            else l = t;
        }
        // the walls raised with what's left, a level at a time all round
        p = raiseWalls(p, Rules.WALL_LEVELS, money);
        l = new Layout(town, p, pop);
        // what's left: more riflemen
        for (int b : in) {
            if (p.unitOn(b) >= 0) continue;
            p.addUnit(b, Rules.RIFLEMEN, 0);
            Layout t = new Layout(town, p, pop);
            if (t.total > money) {
                p.removeUnit(p.uBld.n - 1);
                continue;
            }
            l = t;
        }
        // skill points: the gunship on later stages, then air drops for the outbreaks, then pinpoint strikes
        int left = sp;
        if (sc.abilities[Rules.AB_GUNSHIP] && left >= Rules.AB_SP[Rules.AB_GUNSHIP] + 2 && sc.stage >= 3) {
            p.abilities[Rules.AB_GUNSHIP]++;
            left -= Rules.AB_SP[Rules.AB_GUNSHIP];
        }
        int drops = 0;
        while (sc.abilities[Rules.AB_DROP] && left >= Rules.AB_SP[Rules.AB_DROP] && drops < sc.outbreakPoints()
                && p.abilities[Rules.AB_DROP] < Rules.AB_MAX_LEVEL) {
            p.abilities[Rules.AB_DROP]++;
            left -= Rules.AB_SP[Rules.AB_DROP];
            drops++;
        }
        while (sc.abilities[Rules.AB_PINPOINT] && left >= Rules.AB_SP[Rules.AB_PINPOINT] && p.abilities[Rules.AB_PINPOINT] < Rules.AB_MAX_LEVEL) {
            p.abilities[Rules.AB_PINPOINT]++;
            left -= Rules.AB_SP[Rules.AB_PINPOINT];
        }
        exCx = (cx + 0.5f) * Rules.PLOT;
        exCy = (cy + 0.5f) * Rules.PLOT;
        exHalf = halfPlots * Rules.PLOT;
        return p;
    }

    /** The walls zombies can reach raised a level at a time all round, up to toLevel, while the money lasts. */
    private Plan raiseWalls(Plan p, int toLevel, int money) {
        Layout l = new Layout(town, p, pop);
        java.util.List<Integer> exposed = exposedWalls(l);
        for (int lv = 2; lv <= toLevel; lv++) {
            Plan copy = p.copy();
            for (int w : exposed) if (l.wLevel[w] < lv) p.setLevel(l.wPlot[w], lv);
            Layout t = new Layout(town, p, pop);
            if (t.total > money) return copy;
            l = t;
        }
        return p;
    }

    static int EX_MARKSMEN = 8;

    private void addCover(Layout l, int[] cover, java.util.List<Integer> wallOpen, int b, float range) {
        float r = range - 30;
        for (int w : wallOpen) {
            int q = l.wPlot[w];
            float dx = (q % l.PW + 0.5f) * Rules.PLOT - town.bCx[b], dy = (q / l.PW + 0.5f) * Rules.PLOT - town.bCy[b];
            if (dx * dx + dy * dy < r * r) cover[w]++;
        }
    }

    private boolean coverable(java.util.List<java.util.List<Integer>> grid, int GW, int GH, int G, int qx, int qy, int cx, int cy, int half) {
        float px = (qx + 0.5f) * Rules.PLOT, py = (qy + 0.5f) * Rules.PLOT;
        int gx = qx / G, gy = qy / G, n = 0;
        for (int yy = Math.max(0, gy - 2); yy <= Math.min(GH - 1, gy + 2); yy++)
            for (int xx = Math.max(0, gx - 2); xx <= Math.min(GW - 1, gx + 2); xx++)
                for (int b : grid.get(yy * GW + xx)) {
                    float bx = town.bCx[b] / Rules.PLOT, by = town.bCy[b] / Rules.PLOT;
                    if (Math.abs(bx - cx) >= half - 1 || Math.abs(by - cy) >= half - 1) continue;
                    if (Sim.d2(town.bCx[b], town.bCy[b], px, py) < 120 * 120 && ++n >= EX_COVER) return true;
                }
        return false;
    }

    static float EX_BARE = 15, EX_MINES = 0.06f;
    static int EX_CANDIDATES = 3;
    static float EX_RISK = 0.4f, EX_BRIDGE_NEAR = 150;
    static int EX_COVER = 3;
    static float EX_EXPOSED = 3;
    static float EX_WALLS = 0.25f, EX_RALLIES = 0.12f, EX_CALTROPS = 0.05f, EX_UNITS = 0.75f, EX_RALLY_R = 200,
            EX_RALLY_MIN_PEOPLE = 40;
    private float exCx, exCy, exHalf;
    private int dropsDone, droppedAt = -1;
    private boolean gunshipCalled;

    private void excellentAct(Sim s) {
        // troopers on the outbreaks, nearest the haven first, hunting
        if (droppedAt >= 0 && s.tick == droppedAt + 1) {
            s.command(Sim.C_STANCE, s.groupN - 1, 1, 0, 0, 0, 0);
            droppedAt = -1;
        }
        if (s.tick >= EX_DROP_AT && dropsDone < s.obN && s.chargesLeft(Rules.AB_DROP) > 0 && droppedAt < 0) {
            int best = -1;
            float bd = Float.MAX_VALUE;
            for (int k = 0; k < s.obN; k++) {
                if ((dropMask & (1L << k)) != 0) continue;
                // only the ones that threaten the haven soon: the far ones walk into the guns later
                if (Math.abs(s.obX[k] - exCx) > exHalf + EX_DROP_REACH || Math.abs(s.obY[k] - exCy) > exHalf + EX_DROP_REACH) continue;
                float d = Sim.d2(s.obX[k], s.obY[k], exCx, exCy);
                if (d < bd) {
                    bd = d;
                    best = k;
                }
            }
            if (best >= 0) {
                dropMask |= 1L << best;
                dropsDone++;
                if (s.command(Sim.C_ABILITY, Rules.AB_DROP, -1, s.obX[best], s.obY[best], s.obX[best], s.obY[best]) == null)
                    droppedAt = s.tick;
            }
        }
        if (s.tick < next) return;
        next = s.tick + 20;
        // a swarm knot: a strike on it if nobody's near (and no fuel store to set off)
        if (s.knotT > 0 && s.chargesLeft(Rules.AB_PINPOINT) > 0 && !peopleNear(s, s.knotX, s.knotY, 35) && !fuelNear(s, s.knotX, s.knotY))
            s.command(Sim.C_ABILITY, Rules.AB_PINPOINT, -1, s.knotX, s.knotY, s.knotX, s.knotY);
        // the gunship over the haven once the horde is at the walls
        if (!gunshipCalled && s.chargesLeft(Rules.AB_GUNSHIP) > 0) {
            int near = 0;
            for (int i = 0; i < s.n; i++)
                if (s.kind[i] == Sim.K_ZOMBIE && Math.abs(s.x[i] - exCx) < exHalf + 60 && Math.abs(s.y[i] - exCy) < exHalf + 60) near++;
            if (near >= 40) {
                // over the thickest crowd near the walls
                int bestB = -1, bestN = 0;
                for (int b = 0; b < s.BW * s.BH; b++) {
                    float bx = (b % s.BW + 0.5f) * Sim.BUCKET, by = (b / s.BW + 0.5f) * Sim.BUCKET;
                    if (Math.abs(bx - exCx) > exHalf + 60 || Math.abs(by - exCy) > exHalf + 60) continue;
                    if (s.zCount[b] > bestN) {
                        bestN = s.zCount[b];
                        bestB = b;
                    }
                }
                if (bestB >= 0) {
                    float bx = (bestB % s.BW + 0.5f) * Sim.BUCKET, by = (bestB / s.BW + 0.5f) * Sim.BUCKET;
                    if (s.command(Sim.C_ABILITY, Rules.AB_GUNSHIP, -1, bx, by, bx, by) == null) gunshipCalled = true;
                }
            }
        }
        // troopers left over: on the thickest crowd at the walls, hunting
        if (s.tick > Rules.secs(180) && droppedAt < 0 && s.chargesLeft(Rules.AB_DROP) > 0) {
            int bestB = -1, bestN = 9;
            for (int b = 0; b < s.BW * s.BH; b++) {
                float bx = (b % s.BW + 0.5f) * Sim.BUCKET, by = (b / s.BW + 0.5f) * Sim.BUCKET;
                if (Math.abs(bx - exCx) > exHalf + 150 || Math.abs(by - exCy) > exHalf + 150) continue;
                if (s.zCount[b] > bestN) {
                    bestN = s.zCount[b];
                    bestB = b;
                }
            }
            if (bestB >= 0) {
                float bx = (bestB % s.BW + 0.5f) * Sim.BUCKET, by = (bestB / s.BW + 0.5f) * Sim.BUCKET;
                if (s.command(Sim.C_ABILITY, Rules.AB_DROP, -1, bx, by, bx, by) == null) droppedAt = s.tick;
            }
        }
        // pinpoint strikes on thick crowds clear of people and walls
        if (s.chargesLeft(Rules.AB_PINPOINT) > (s.knotT > 0 ? 0 : 1)) {
            int bestB = -1, bestN = 0;
            for (int b = 0; b < s.BW * s.BH; b++)
                if (s.zCount[b] > bestN) {
                    bestN = s.zCount[b];
                    bestB = b;
                }
            if (bestB >= 0 && bestN >= 12) {
                float bx = (bestB % s.BW + 0.5f) * Sim.BUCKET, by = (bestB / s.BW + 0.5f) * Sim.BUCKET;
                boolean nearWall = Math.abs(bx - exCx) < exHalf + 40 && Math.abs(by - exCy) < exHalf + 40;
                if (!nearWall && !peopleNear(s, bx, by, 35) && !fuelNear(s, bx, by))
                    s.command(Sim.C_ABILITY, Rules.AB_PINPOINT, -1, bx, by, bx, by);
            }
        }
    }

    /** A fuel store a strike here would set off, whose blast could reach a wall or people? */
    private boolean fuelNear(Sim s, float x, float y) {
        for (int b = 0; b < town.bN; b++) {
            if (town.bClass[b] != Rules.CL_FUEL) continue;
            float r = Rules.PIN_BLAST + 10 + Rules.fuelRadius(town.bArea[b]);
            if (Sim.d2(town.bCx[b], town.bCy[b], x, y) < r * r) return true;
        }
        return false;
    }

    static int EX_DROP_AT = 1;
    static float EX_DROP_REACH = 150;
    private long dropMask;


    /** Plays a scenario to its end; returns the sim. */
    static Sim play(int level, Scenario sc, Town town) {
        Bot bot = new Bot(level, sc, town);
        Sim s = new Sim(town, sc, bot.plan(), bot.pop);
        while (s.outcome == Sim.RUNNING) {
            bot.act(s);
            s.step();
        }
        return s;
    }
}
