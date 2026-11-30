package com.instantaxtion.zcs2.v2;

/**
 * A player for the balance runs, planning and playing through the same plan and commands as the screen, using only
 * what a player can see.
 *
 * <ul>
 * <li>NOTHING: no plan; no abilities.</li>
 * <li>BASIC: one square haven round the busiest part of town, a gate on each side, riflemen on the biggest
 * buildings inside.</li>
 * <li>GOOD: the haven sized to the money, gates on streets, riflemen along the walls, autoguns by the gates,
 * stronger walls with what's left, a marksman per side aimed out, the skill points on air drops and bomb runs,
 * used in battle on the thickest crowds of zombies away from people.</li>
 * </ul>
 */
final class Bot {
    static final int NOTHING = 0, BASIC = 1, GOOD = 2;
    static final String[] NAME = {"nothing", "basic", "good"};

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

    /** Buildings at least half inside, nearest the wall first (or the biggest first). */
    private int[] buildingsInside(Layout l, int cx, int cy, int half, boolean byWall) {
        java.util.List<Integer> in = new java.util.ArrayList<Integer>();
        for (int b = 0; b < town.bN; b++) if (l.bSupply[b] >= 0 && town.bCellN[b] >= 2) in.add(b);
        final float[] key = new float[town.bN];
        for (int b : in) {
            float dx = Math.abs(town.bCx[b] / Rules.PLOT - cx), dy = Math.abs(town.bCy[b] / Rules.PLOT - cy);
            key[b] = byWall ? half - Math.max(dx, dy) : -town.bArea[b];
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
