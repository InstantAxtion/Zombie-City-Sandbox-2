package com.instantaxtion.zcs2.v2;

/**
 * One stage on screen. Planning (paused): draw havens with a finger, add gates and barriers, put units on buildings,
 * lay hazards, lanes and rally points, buy ability levels with skill points, then Ready. The battle (real time, pause
 * and ½× 1× 2× 4×): call in abilities, set stances and the marksmen's aim, set off charges, until the town is clear
 * or lost.
 *
 * Drawing only reads the simulation; the battle changes only through commands. Labels that rarely change are kept
 * between frames, so a frame allocates next to nothing.
 */
final class Play {
    // actions (Ui ids 100 and up)
    static final int A_MENU = 100, A_TAB = 101, A_TOOL = 102, A_READY = 103, A_UNDO = 104, A_CLOSE = 106,
            A_SPEED = 107, A_ABILITY = 108, A_DETONATE = 109, A_RESUME = 110, A_REPLAN = 111, A_SAVE_QUIT = 113,
            A_HELP = 114, A_GIVE_UP = 115, A_CONFIRM_GIVE_UP = 116, A_CANCEL = 117, A_LOADOUT = 118, A_LV = 119,
            A_EDGE = 120, A_LOADOUT_DONE = 121, A_OVERLAY = 122, A_LEVEL_UNIT = 123, A_STANCE = 124, A_MODE = 125,
            A_HALL = 126, A_FIT = 127, A_LOCKED = 128, A_READY_ANYWAY = 129, A_REMOVE_SEL = 130, A_WIDTH = 131,
            A_SIDE_UP = 132, A_SORTIE_SEL = 133;
    // tools (planning)
    static final int T_HAVEN = 0, T_GATE = 1, T_BARRIER = 2, T_LEVEL = 3, T_UNIT = 4, T_HAZ = 10, T_LANE = 14,
            T_RALLY = 15, T_REMOVE = 16, TOOLS = 17;
    static final int[][] TABS = {{T_HAVEN, T_GATE, T_BARRIER, T_LEVEL}, {T_UNIT, T_UNIT + 1, T_UNIT + 2, T_UNIT + 3, T_UNIT + 4, T_UNIT + 5},
            {T_HAZ, T_HAZ + 1, T_HAZ + 2, T_HAZ + 3}, {T_LANE, T_RALLY, T_REMOVE}};
    static final String[] TAB_NAME = {"Walls", "Units", "Hazards", "People"};
    static final int[] TOOL_ICON = {Icons.HAVEN, Icons.GATE, Icons.FENCE, Icons.LEVEL, Icons.ARMY, Icons.SNIPER,
            Icons.AUTOGUN, Icons.MORTAR, Icons.LONGGUN, Icons.ROCKETS, Icons.CALTROPS, Icons.MINE, Icons.OIL, Icons.CHARGE,
            Icons.LANE, Icons.RALLY, Icons.REMOVE};
    static final String[] TOOL_NAME = {"Haven", "Gate", "Barrier", "Level up", "Riflemen", "Marksman", "Autogun",
            "Mortar", "Long gun", "Rockets", "Caltrops", "Mine", "Oil slick", "Charge", "Lane", "Rally point", "Remove"};
    static final int[] TOOL_COLOR = {0xFF2FA36B, 0xFF0E9F8F, 0xFF6B7280, 0xFF16A34A, 0xFF2F6FED, 0xFF7C3AED, 0xFFB45309,
            0xFF9A3412, 0xFF7F1D1D, 0xFFBE123C, 0xFF57534E, 0xFF92400E, 0xFF1F2937, 0xFFB91C1C, 0xFF0284C7, 0xFF0891B2,
            0xFFE5483B};
    static final int[] SPEED_STEPS = {0, 5, 10, 20, 40};
    static final String[] SPEED_NAME = {"Pause", "½×", "1×", "2×", "4×"};

    final Game game;
    final Scenario sc;
    final Town town;
    final MapView view;
    Plan plan;
    Sim sim;
    Layout lay;
    final int[] pop;
    final int money, sp;

    int tab, tool = -1;
    /** The armed ability (battle), or -1. */
    int ability = -1;
    int speed = 2;
    boolean menuOpen, confirmGiveUp, loadoutOpen, readyWarn;
    String readyWarnText;
    float acc, time, lastDt;
    private boolean fitted;
    // selection: a building (planning: its unit or class; battle: its unit), a group of officers, a haven, a lane
    int selB = -1, selGroup = -1, selHaven = -1, selWall = -1;
    // a drag being drawn (lasso, line, aim)
    boolean drawing;
    float[] lasso = new float[1024];
    int lassoN;
    float dragX0, dragY0, dragX1, dragY1;
    float laneWidth = Rules.LANE_WIDTH;
    private final java.util.ArrayList<byte[]> undo = new java.util.ArrayList<byte[]>();
    /** Where havens fell last time (red flags while replanning). */
    float[] lastBreachX = new float[0], lastBreachY = new float[0];
    private float menuAt;
    float trayScroll;

    Play(Game game, Scenario sc, Town town, Plan plan, Sim sim) {
        this.game = game;
        this.sc = sc;
        this.town = town;
        this.plan = plan;
        this.sim = sim;
        this.pop = Layout.spread(town, sc.people);
        this.view = new MapView(town, game.pf);
        view.warm();
        relayout();
        money = sc.money(lay.population);
        sp = sc.skillPoints(lay.population);
        if (sim != null) speed = 0; // a game picked up again starts paused
    }

    boolean live() {
        return sim != null;
    }

    void relayout() {
        lay = new Layout(town, plan, pop);
    }

    int moneyLeft() {
        return money - lay.total;
    }

    int spLeft() {
        return sp - plan.spUsed();
    }

    /** Is this tool unlocked in this game? */
    boolean toolOpen(int t) {
        if (t >= T_UNIT && t < T_HAZ) return sc.units[t - T_UNIT];
        if (t >= T_HAZ && t < T_LANE) return sc.hazards[t - T_HAZ];
        return true;
    }

    // ------------------------------------------------------------------ changing the plan

    private void remember() {
        undo.add(plan.toBytes());
        if (undo.size() > 60) undo.remove(0);
    }

    /** Applies a change (already made to the plan): kept if it's affordable, else undone with a note. */
    private boolean commit(byte[] before, String what) {
        Layout l = new Layout(town, plan, pop);
        if (l.total > money && l.total > lay.total) {
            plan = Plan.fromBytes(before);
            game.toast("Not enough money: " + Ui.money(l.total - money) + " more needed");
            game.audio.ui(Sfx.LOST, 0.5f, 1.3f);
            return false;
        }
        undo.add(before);
        if (undo.size() > 60) undo.remove(0);
        lay = l;
        if (what != null) game.toast(what);
        game.audio.ui(Sfx.THUD, 0.6f, 1);
        game.haptic(Game.H_PLACE);
        return true;
    }

    void doUndo() {
        if (undo.isEmpty()) {
            game.toast("Nothing to undo");
            return;
        }
        plan = Plan.fromBytes(undo.remove(undo.size() - 1));
        relayout();
        clearSel();
    }

    void clearSel() {
        selB = selGroup = selHaven = selWall = -1;
    }

    // ------------------------------------------------------------------ the clock

    void update(float dt) {
        time += dt;
        lastDt = dt;
        view.update(dt);
        if (sim == null || menuOpen || speed == 0) return;
        acc += dt * SPEED_STEPS[speed];
        int steps = 0;
        while (acc >= 1 && steps < 12) {
            sim.step();
            acc -= 1;
            steps++;
            if (sim.outcome != Sim.RUNNING) break;
        }
        if (acc > 1) acc = 1;
        news();
        if (sim.outcome != Sim.RUNNING) game.result(this);
    }

    float alpha() {
        return sim == null || speed == 0 || menuOpen ? 1 : Math.min(1, acc);
    }

    static String clock(float seconds) {
        int s = (int) seconds;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    private void news() {
        for (int k = 0; k + 1 < sim.eventsN; k += 2) {
            int e = sim.events[k], a = sim.events[k + 1];
            game.audio.event(e);
            switch (e) {
                case Sim.E_BREACH:
                    game.toast("Haven " + (a + 1) + " is breached!");
                    game.haptic(Game.H_BREACH);
                    break;
                case Sim.E_BRIDGE_DOWN: game.toast("A bridge has fallen"); game.haptic(Game.H_WARN); break;
                case Sim.E_KNOT: game.toast("A swarm knot is forming: break it up in 10 s"); game.haptic(Game.H_WARN); break;
                case Sim.E_MUTATED: game.toast(a + " zombies mutated"); break;
                case Sim.E_STRAGGLERS:
                    game.toast(sim.brokenHorde() ? "The horde is broken: the last of it collapses in " + (int) sc.stragglers + " s"
                            : "All quiet: stragglers collapse in " + (int) sc.stragglers + " s");
                    break;
                case Sim.E_LANDED: game.toast("Troopers landing"); break;
                case Sim.E_DRY: game.toast("An autogun is out of rounds"); break;
                case Sim.E_FUEL: game.toast("A fuel store blew up"); break;
                case Sim.E_ARMORY: game.toast("The armory hands out weapons"); break;
                case Sim.E_DEMOLISHED: game.toast("Building down"); break;
                case Sim.E_WAVE: game.toast(a + " zombies walk in from the edge"); break;
                default:
            }
        }
        sim.clearEvents();
    }

    // ------------------------------------------------------------------ layout sizes

    float topBar(Ui ui) {
        return ui.top + 62 * ui.d;
    }

    float sheetHeight(Ui ui) {
        float d = ui.d, ts = Math.max(1, ui.textScale);
        if (sim == null) return (30 + 42 + TILE_H + 8 + 56 + 14) * d * ts + ui.bottom;
        return (30 + 48 + 8 + TILE_H + 12) * d * ts + ui.bottom;
    }

    static final float TILE_H = 70;

    // ------------------------------------------------------------------ drawing

    void draw(Ui ui, Gfx g) {
        float d = ui.d;
        view.vw = ui.w;
        view.vh = ui.h;
        view.padTop = topBar(ui);
        view.padBottom = sheetHeight(ui);
        view.colorBlind(game.colorBlind);
        if (!fitted) {
            view.fit();
            fitted = true;
        }
        view.clamp();
        view.drawMap(g, 6);
        if (sim != null && game.heat) view.drawHeat(g, sim, lastDt);
        drawWorld(g, d);
        if (sim != null) {
            view.drawEffects(g, sim, alpha(), d);
            view.drawAgents(g, sim, alpha(), d);
            drawAir(g, d);
        } else drawPeoplePreview(g, d);
        drawMarks(ui, g, d);
        drawCredit(ui, g, d);
        drawTopBar(ui, g, d);
        drawSideButtons(ui, g, d);
        if (sim != null) drawBanner(ui, g, d);
        if (sim == null) drawPlanSheet(ui, g, d);
        else drawBattleSheet(ui, g, d);
        if (loadoutOpen) drawLoadout(ui, g, d);
        if (readyWarn) drawReadyWarn(ui, g, d);
        if (menuOpen) drawMenu(ui, g, d);
    }

    private void drawCredit(Ui ui, Gfx g, float d) {
        if (!town.real) return;
        float y = ui.h - sheetHeight(ui) - 8 * d;
        g.color(0xB3FFFFFF);
        String s = ZcmMap.OSM_CREDIT;
        float w = g.textWidth(s, 9 * d, false);
        g.fillRoundRect(ui.w - w - 14 * d, y - 11 * d, w + 8 * d, 14 * d, 4 * d);
        g.color(0xFF4A5462);
        g.text(s, ui.w - 10 * d, y, 9 * d, Gfx.ALIGN_RIGHT, false);
    }

    /**
     * People where they live while planning (so the player sees where the crowds are): drawn as in battle, white in a
     * dark outline, and green with a dark green outline once a haven holds their home.
     */
    private float[] previewPts, screenPts2 = new float[64];
    private int[] previewB;
    private int previewN = -1;

    private void drawPeoplePreview(Gfx g, float d) {
        if (previewN < 0) {
            int total = 0;
            for (int b = 0; b < town.bN; b++) total += Math.min(pop[b], 6);
            previewPts = new float[total * 2];
            previewB = new int[total];
            int k = 0;
            for (int b = 0; b < town.bN; b++) {
                int c = town.bDoor[b];
                if (c < 0) continue;
                for (int j = 0; j < Math.min(pop[b], 6); j++) {
                    previewB[k / 2] = b;
                    previewPts[k++] = (c % town.W + 0.5f) * Town.CELL + ((j * 37) % 7 - 3) * 1.2f;
                    previewPts[k++] = (c / town.W + 0.5f) * Town.CELL + ((j * 53) % 7 - 3) * 1.2f;
                }
            }
            previewN = k / 2;
        }
        if (screenPts.length < previewN * 2) screenPts = new float[previewN * 2 + 16];
        if (screenPts2.length < previewN * 2) screenPts2 = new float[previewN * 2 + 16];
        int m = 0, m2 = 0;
        float e = 8 * d;
        for (int k = 0; k < previewN; k++) {
            float x = view.sx(previewPts[k * 2]), y = view.sy(previewPts[k * 2 + 1]);
            if (x < -e || y < -e || x > view.vw + e || y > view.vh + e) continue;
            if (lay.bSupply[previewB[k]] >= 0) {
                screenPts2[m2++] = x;
                screenPts2[m2++] = y;
            } else {
                screenPts[m++] = x;
                screenPts[m++] = y;
            }
        }
        float dot = view.dotSize(d);
        int[] c = view.pal;
        g.color(c[MapView.P_CIV_RIM]);
        g.dots(screenPts, m / 2, dot + 2.6f * d);
        g.color(c[MapView.P_CIV]);
        g.dots(screenPts, m / 2, dot);
        g.color(c[MapView.P_SHELTER_RIM]);
        g.dots(screenPts2, m2 / 2, dot + 2.6f * d);
        g.color(c[MapView.P_SHELTER]);
        g.dots(screenPts2, m2 / 2, dot);
    }

    private float[] screenPts = new float[64];
    private final float[] quad = new float[8];

    /**
     * Each barricade plot's piece of its haven's outline (or its barrier's line), meters: x0, y0, x1, y1. The walls
     * are drawn along the outline the player drew, not as plot squares; worked out again only when the layout is a
     * new one (the plan changed), so drawing allocates nothing.
     */
    private float[] wSeg = new float[0];
    private Layout artLay;

    private void wallArt(Layout l) {
        if (artLay == l) return;
        artLay = l;
        if (wSeg.length < l.wN * 4) wSeg = new float[l.wN * 4 + 64];
        float P = Rules.PLOT;
        for (int w = 0; w < l.wN; w++) {
            float ax, ay, bx, by;
            int k = l.wSide[w];
            if (l.wHaven[w] >= 0) {
                int[] p = l.plan.havens.get(l.wHaven[w]);
                int n = p.length / 2, k2 = (k + 1) % n;
                ax = (p[k * 2] + 0.5f) * P;
                ay = (p[k * 2 + 1] + 0.5f) * P;
                bx = (p[k2 * 2] + 0.5f) * P;
                by = (p[k2 * 2 + 1] + 0.5f) * P;
            } else {
                int[] b = l.plan.barriers.get(k);
                ax = (Math.max(0, Math.min(l.PW - 1, b[0])) + 0.5f) * P;
                ay = (Math.max(0, Math.min(l.PH - 1, b[1])) + 0.5f) * P;
                bx = (Math.max(0, Math.min(l.PW - 1, b[2])) + 0.5f) * P;
                by = (Math.max(0, Math.min(l.PH - 1, b[3])) + 0.5f) * P;
            }
            int q = l.wPlot[w];
            float px = (q % l.PW + 0.5f) * P, py = (q / l.PW + 0.5f) * P;
            float dx = bx - ax, dy = by - ay, len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 0.5f) {
                wSeg[w * 4] = wSeg[w * 4 + 2] = px;
                wSeg[w * 4 + 1] = wSeg[w * 4 + 3] = py;
                continue;
            }
            float ux = dx / len, uy = dy / len;
            float t = (px - ax) * ux + (py - ay) * uy, half = P / 2 * (Math.abs(ux) + Math.abs(uy));
            float t0 = t - half, t1 = t + half;
            // the end plots reach the corners, so the line runs on round them
            if (t0 < P * 0.75f) t0 = 0;
            if (t1 > len - P * 0.75f) t1 = len;
            t0 = Math.max(0, Math.min(len, t0));
            t1 = Math.max(0, Math.min(len, t1));
            wSeg[w * 4] = ax + ux * t0;
            wSeg[w * 4 + 1] = ay + uy * t0;
            wSeg[w * 4 + 2] = ax + ux * t1;
            wSeg[w * 4 + 3] = ay + uy * t1;
        }
    }

    /** Walls by level, 1 to 5: darker and thicker as they get stronger. */
    static final int[] WALL_COLOR = {0xFF4A9B6C, 0xFF2F7D52, 0xFF21633F, 0xFF174D30, 0xFF0F3822};
    static final int BARRIER_COLOR = 0xFF56606E, GATE_COLOR = 0xFF0E9F8F, HAVEN_TINT = 0xFF2FA36B, DAMAGED = 0xFFE09A1E,
            CRITICAL = 0xFFE5483B;

    /** Havens, barricades, gates, lanes, rally points, fallen bridges: under the people. */
    private void drawWorld(Gfx g, float d) {
        Layout l = sim != null ? sim.lay : lay;
        wallArt(l);
        float vw = view.vw, vh = view.vh;
        // havens: a light, even tint inside the outline (stronger for one inside another, red once breached)
        for (int h = 0; h < l.hN; h++) {
            int n = havenScreen(l, h);
            boolean br = sim != null && sim.breached[h];
            float a = h == selHaven ? 0.22f : 0.10f + 0.05f * Math.min(3, l.hDepth[h]);
            g.color(Ui.alpha(br ? CRITICAL : HAVEN_TINT, br ? 0.14f : a));
            g.fillPoly(screenPts, n);
        }
        // walls: a crisp line along the outline, its thickness and shade by level, on a light halo
        float z = view.zoom;
        float base = Math.max(2.4f * d, Math.min(5.5f * d, Rules.PLOT * z * 0.42f));
        float m = 40 * d;
        for (int pass = 0; pass < 2; pass++)
            for (int w = 0; w < l.wN; w++) {
                float x0 = view.sx(wSeg[w * 4]), y0 = view.sy(wSeg[w * 4 + 1]), x1 = view.sx(wSeg[w * 4 + 2]), y1 = view.sy(wSeg[w * 4 + 3]);
                if (Math.max(x0, x1) < -m || Math.max(y0, y1) < -m || Math.min(x0, x1) > vw + m || Math.min(y0, y1) > vh + m) continue;
                boolean down = sim != null && sim.wallHp[w] <= 0;
                if (l.wGate[w] || down) {
                    if (pass == 1) {
                        if (down) drawBreach(g, d, x0, y0, x1, y1, base);
                        else drawGate(g, d, x0, y0, x1, y1, base, w == selWall);
                    }
                    continue;
                }
                int lv = l.wLevel[w];
                float lw = base * (0.8f + 0.2f * lv);
                if (l.wUnder[w]) lw *= 0.55f;
                if (pass == 0) {
                    g.color(w == selWall ? 0xFFFFE08A : l.wUnder[w] ? 0x66FFFFFF : 0xD9FFFFFF);
                    g.line(x0, y0, x1, y1, lw + (w == selWall ? 5f : 2.4f) * d);
                    continue;
                }
                float hp = sim != null ? sim.wallHp[w] / Math.max(1, sim.wallMax[w]) : 1;
                int c = l.wHaven[w] < 0 ? BARRIER_COLOR : WALL_COLOR[Math.max(0, Math.min(4, lv - 1))];
                if (hp <= 0.33f) c = CRITICAL;
                else if (hp <= 0.66f) c = DAMAGED;
                if (l.wUnder[w]) c = Ui.alpha(c, 0.5f);
                g.color(c);
                g.line(x0, y0, x1, y1, lw);
                float len = (float) Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0));
                if (hp <= 0.66f && len > 3 * d) drawCracks(g, d, x0, y0, x1, y1, lw, hp);
                else if (len > 9 * d && (l.wPlot[w] * 7 + w) % 3 == 0 && !l.wUnder[w]) {
                    // posts along the wall, when it's close enough to see them
                    g.color(0x59FFFFFF);
                    g.fillCircle((x0 + x1) / 2, (y0 + y1) / 2, lw * 0.28f);
                }
            }
        // the selected haven: its outline lit, a handle on each corner
        if (selHaven >= 0 && selHaven < l.hN) {
            int n = havenScreen(l, selHaven);
            screenPts[n * 2] = screenPts[0];
            screenPts[n * 2 + 1] = screenPts[1];
            g.color(0xCCFFE08A);
            g.polyline(screenPts, n + 1, Math.max(1.5f, 1.6f * d));
            for (int k = 0; k < n; k++) {
                g.color(0xFF1C2330);
                g.fillCircle(screenPts[k * 2], screenPts[k * 2 + 1], 5.5f * d);
                g.color(0xFFFFE08A);
                g.fillCircle(screenPts[k * 2], screenPts[k * 2 + 1], 4f * d);
            }
        }
        // fallen bridges: water now
        if (sim != null)
            for (int b = 1; b < sim.bridgeDown.length; b++) {
                if (!sim.bridgeDown[b]) continue;
                g.color(MapArt.WATER);
                float cs = Town.CELL * view.zoom + 0.5f;
                for (int c : town.bridgeCells[b]) g.fillRect(view.sx((c % town.W) * Town.CELL), view.sy((c / town.W) * Town.CELL), cs, cs);
            }
        // lanes and rally points
        for (int k = 0; k < plan.lanes.size(); k++) drawLane(g, d, plan.lanes.get(k), 0x330284C7, 0xCC0284C7);
        for (float[] r : plan.rallies) {
            float x = view.sx(r[0]), y = view.sy(r[1]);
            g.color(0x220891B2);
            g.fillCircle(x, y, r[2] * view.zoom);
            g.color(0xCC0891B2);
            g.strokeCircle(x, y, r[2] * view.zoom, Math.max(1, 1.4f * d));
            g.strokeCircle(x, y, r[2] / 3 * view.zoom, Math.max(1, 1.2f * d));
        }
    }

    /** A haven's outline on screen, into screenPts (room for one more point); its corner count. */
    private int havenScreen(Layout l, int h) {
        int[] p = l.plan.havens.get(h);
        int n = p.length / 2;
        if (screenPts.length < n * 2 + 2) screenPts = new float[n * 2 + 16];
        for (int k = 0; k < n; k++) {
            screenPts[k * 2] = view.sx((p[k * 2] + 0.5f) * Rules.PLOT);
            screenPts[k * 2 + 1] = view.sy((p[k * 2 + 1] + 0.5f) * Rules.PLOT);
        }
        return n;
    }

    /** A gate: a gap in the wall between two posts, a dashed sill across it and, close up, the gate sign. */
    private void drawGate(Gfx g, float d, float x0, float y0, float x1, float y1, float base, boolean sel) {
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.sqrt(dx * dx + dy * dy);
        float r = Math.max(1.8f * d, base * 0.45f);
        if (len < 1) {
            g.color(0xFFFFFFFF);
            g.fillCircle(x0, y0, r + 1.2f * d);
            g.color(GATE_COLOR);
            g.fillCircle(x0, y0, r);
            return;
        }
        float ux = dx / len, uy = dy / len;
        float ax = x0 + ux * r, ay = y0 + uy * r, bx = x1 - ux * r, by = y1 - uy * r;
        g.color(0x99FFFFFF);
        dashed(g, ax, ay, bx, by, Math.max(1, 1.4f * d), 3 * d);
        g.color(Ui.alpha(GATE_COLOR, 0.9f));
        dashed(g, ax, ay, bx, by, Math.max(1, 0.9f * d), 3 * d);
        for (int e = 0; e < 2; e++) {
            float px = e == 0 ? ax : bx, py = e == 0 ? ay : by;
            g.color(sel ? 0xFFFFE08A : 0xFFFFFFFF);
            g.fillCircle(px, py, r + 1.3f * d);
            g.color(GATE_COLOR);
            g.fillCircle(px, py, r);
        }
        // the gate's sign in the gap: a white disc with the gate glyph, big enough to find at any zoom
        float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, s = Math.max(5.5f * d, Math.min(11 * d, len * 0.5f));
        g.color(GATE_COLOR);
        g.fillCircle(cx, cy, s + 1.2f * d);
        g.color(0xFFFFFFFF);
        g.fillCircle(cx, cy, s);
        if (s > 6.5f * d) Icons.draw(g, Icons.GATE, cx, cy, s * 1.4f, GATE_COLOR, d);
    }

    /** A wall that is down: a gap, a dashed red edge where it stood and, close up, a warning sign. */
    private void drawBreach(Gfx g, float d, float x0, float y0, float x1, float y1, float base) {
        g.color(0xB3FFFFFF);
        dashed(g, x0, y0, x1, y1, Math.max(1.2f, 2.2f * d), 4 * d);
        g.color(CRITICAL);
        dashed(g, x0, y0, x1, y1, Math.max(1, 1.3f * d), 4 * d);
        float len = (float) Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0));
        if (len > 14 * d) {
            float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, s = Math.max(6 * d, Math.min(10 * d, base * 1.6f));
            quad[0] = cx;
            quad[1] = cy - s;
            quad[2] = cx + s * 0.95f;
            quad[3] = cy + s * 0.7f;
            quad[4] = cx - s * 0.95f;
            quad[5] = cy + s * 0.7f;
            g.color(0xFFFFFFFF);
            g.fillCircle(cx, cy + s * 0.1f, s * 1.05f);
            g.color(CRITICAL);
            g.fillPoly(quad, 3);
            g.color(0xFFFFFFFF);
            g.line(cx, cy - s * 0.45f, cx, cy + s * 0.15f, Math.max(1, 1.5f * d));
            g.fillCircle(cx, cy + s * 0.42f, Math.max(0.8f, 0.9f * d));
        }
    }

    /** Cracks across a hurt wall's piece: one zig-zag when worn, two when nearly through. */
    private void drawCracks(Gfx g, float d, float x0, float y0, float x1, float y1, float lw, float hp) {
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.sqrt(dx * dx + dy * dy);
        float ux = dx / len, uy = dy / len, nx = -uy * lw * 0.5f, ny = ux * lw * 0.5f;
        int cracks = hp <= 0.33f ? 2 : 1;
        g.color(0xCC1C2330);
        float t = Math.max(0.6f, 0.45f * d);
        for (int k = 1; k <= cracks; k++) {
            float f = k / (cracks + 1f), cx = x0 + dx * f, cy = y0 + dy * f, j = lw * 0.25f;
            quad[0] = cx + nx;
            quad[1] = cy + ny;
            quad[2] = cx + ux * j + nx * 0.2f;
            quad[3] = cy + uy * j + ny * 0.2f;
            quad[4] = cx - ux * j - nx * 0.2f;
            quad[5] = cy - uy * j - ny * 0.2f;
            quad[6] = cx - nx;
            quad[7] = cy - ny;
            g.polyline(quad, 4, t);
        }
    }

    /** A dashed line, dashes this long with gaps as long. */
    private static void dashed(Gfx g, float x0, float y0, float x1, float y1, float lw, float dash) {
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f) return;
        int n = Math.max(1, Math.min(200, (int) (len / (dash * 2))));
        float step = len / n, ux = dx / len, uy = dy / len, on = step * 0.55f;
        for (int k = 0; k < n; k++) {
            float a = k * step + (step - on) / 2;
            g.line(x0 + ux * a, y0 + uy * a, x0 + ux * (a + on), y0 + uy * (a + on), lw);
        }
    }

    private void drawLane(Gfx g, float d, float[] l, int fill, int edge) {
        float dx = l[2] - l[0], dy = l[3] - l[1], len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1) return;
        float nx = -dy / len * l[4] / 2, ny = dx / len * l[4] / 2;
        quad[0] = view.sx(l[0] + nx);
        quad[1] = view.sy(l[1] + ny);
        quad[2] = view.sx(l[2] + nx);
        quad[3] = view.sy(l[3] + ny);
        quad[4] = view.sx(l[2] - nx);
        quad[5] = view.sy(l[3] - ny);
        quad[6] = view.sx(l[0] - nx);
        quad[7] = view.sy(l[1] - ny);
        g.color(fill);
        g.fillPoly(quad, 4);
        // chevrons toward the end
        g.color(edge);
        float lw = Math.max(1.2f, 2 * d);
        int marks = Math.max(1, (int) (len / 40));
        for (int k = 1; k <= marks; k++) {
            float t = k / (float) (marks + 1);
            float cx = l[0] + dx * t, cy = l[1] + dy * t;
            float ux = dx / len, uy = dy / len, s = Math.min(l[4] / 3, 14);
            g.line(view.sx(cx - ux * s + nx * 0.5f), view.sy(cy - uy * s + ny * 0.5f), view.sx(cx), view.sy(cy), lw);
            g.line(view.sx(cx - ux * s - nx * 0.5f), view.sy(cy - uy * s - ny * 0.5f), view.sx(cx), view.sy(cy), lw);
        }
    }

    /** Units, class buildings, hazards, outbreak rings, knots, strikes on the way, the drag being drawn. */
    private void drawMarks(Ui ui, Gfx g, float d) {
        Layout l = sim != null ? sim.lay : lay;
        float r = Math.max(7 * d, Math.min(13 * d, 5 * view.zoom));
        // class buildings: a small diamond in their group color (solid if it would work)
        if (view.zoom > 0.25f)
            for (int b = 0; b < town.bN; b++) {
                int c = town.bClass[b];
                if (c == 0) continue;
                float x = view.sx(town.bCx[b]), y = view.sy(town.bCy[b]);
                if (x < -20 || y < -20 || x > view.vw + 20 || y > view.vh + 20) continue;
                if (plan.unitOn(b) >= 0) continue;
                boolean works = sim != null ? sim.works(b) : l.classWorks(b);
                int col = MapArt.GROUP_COLOR[Rules.CLASS_GROUP[l.effClass(b)]];
                g.color(0xFFFFFFFF);
                Icons.draw(g, Icons.CLASS_GLYPH, x, y, r * 1.9f, 0xFFFFFFFF, d);
                Icons.draw(g, Icons.CLASS_GLYPH, x, y, r * 1.45f, works ? col : Ui.alpha(col, 0.45f), d);
            }
        // hazards
        for (int k = 0; k < plan.hKind.n; k++) {
            int kind = plan.hKind.a[k], c = plan.hCell.a[k];
            if (sim != null && sim.hzState[k] == 2) continue;
            float x = view.sx((c % town.W + 0.5f) * Town.CELL), y = view.sy((c / town.W + 0.5f) * Town.CELL);
            if (x < -20 || y < -20 || x > view.vw + 20 || y > view.vh + 20) continue;
            if (kind == Rules.CALTROPS) {
                g.color(0xFF57534E);
                float s = Math.max(2 * d, Town.CELL * view.zoom * 0.35f);
                g.line(x - s, y - s, x + s, y + s, Math.max(1, d));
                g.line(x + s, y - s, x - s, y + s, Math.max(1, d));
                continue;
            }
            boolean armed = sim != null && sim.hzState[k] == 1;
            int col = TOOL_COLOR[T_HAZ + kind];
            g.color(0xFFFFFFFF);
            g.fillCircle(x, y, r * 0.85f);
            g.color(armed ? Ui.ACCENT : col);
            g.fillCircle(x, y, r * 0.7f);
            Icons.draw(g, Icons.HAZARD[kind], x, y, r * 1.0f, 0xFFFFFFFF, d);
        }
        // units on buildings
        int U = plan.uBld.n;
        for (int u = 0; u < U; u++) {
            int b = plan.uBld.a[u], kind = plan.uKind.a[u];
            if (sim != null && sim.uGone[u]) continue;
            float x = view.sx(town.bCx[b]), y = view.sy(town.bCy[b]);
            boolean sel = selB == b;
            if (sel) drawRange(g, d, u, b, kind);
            else if (kind == Rules.MARKSMAN && view.zoom > 0.3f) drawCone(g, d, u, b, 0x14000000, 0x40FFFFFF);
            if (x < -30 || y < -30 || x > view.vw + 30 || y > view.vh + 30) continue;
            int col = TOOL_COLOR[T_UNIT + kind];
            boolean dry = sim != null && sim.uMag[u] <= 0 && (sim.uReloads[u] == 0 || kind == Rules.AUTOGUN);
            g.color(sel ? 0xFFFFE08A : 0xFFFFFFFF);
            g.fillCircle(x, y, r * 1.05f);
            g.color(dry ? 0xFF8A94A0 : col);
            g.fillCircle(x, y, r * 0.86f);
            Icons.cutColor(col);
            Icons.draw(g, Icons.UNIT[kind], x, y, r * 1.2f, 0xFFFFFFFF, d);
            Icons.cutColor(0);
            int lv = plan.uLevel.a[u];
            for (int k = 1; k < lv; k++) {
                g.color(0xFFF6C343);
                g.fillCircle(x - r + k * 4 * d, y - r, 2 * d);
            }
            if (sim != null && sim.uReloadT[u] > 0) {
                g.color(0xCC1C2330);
                g.strokeCircle(x, y, r * 1.05f, Math.max(1.5f, 2 * d));
            }
            if (sim == null && lay.bSupply[b] < 0) {
                g.color(0xFFE0A030);
                g.fillCircle(x + r * 0.8f, y + r * 0.8f, 3 * d);
            }
        }
        if (selB >= 0 && plan.unitOn(selB) < 0 && sim == null) {
            int t = tool >= T_UNIT && tool < T_HAZ ? tool - T_UNIT : -1;
            if (t >= 0) drawRangeFor(g, d, selB, t);
        }
        if (sim != null) drawBattleMarks(ui, g, d, r);
        else drawBreachFlags(g, d);
        if (drawing) drawDrag(g, d);
    }

    private void drawRange(Gfx g, float d, int u, int b, int kind) {
        float range = sim != null ? sim.uRange[u] : Rules.range(kind, town.bArea[b], town.bHeight[b]) * relay(b, kind);
        float x = view.sx(town.bCx[b]), y = view.sy(town.bCy[b]);
        if (kind == Rules.MARKSMAN) {
            drawCone(g, d, u, b, 0x30FFFFFF, 0xCCFFFFFF);
            return;
        }
        g.color(0x22FFFFFF);
        g.fillCircle(x, y, range * view.zoom);
        g.color(0xCCFFFFFF);
        g.strokeCircle(x, y, range * view.zoom, Math.max(1, 1.5f * d));
        float mr = Rules.minRange(kind);
        if (mr > 0) {
            g.color(0x66E5483B);
            g.strokeCircle(x, y, mr * view.zoom, Math.max(1, 1.2f * d));
        }
    }

    private void drawRangeFor(Gfx g, float d, int b, int kind) {
        float range = Rules.range(kind, town.bArea[b], town.bHeight[b]) * relay(b, kind);
        float x = view.sx(town.bCx[b]), y = view.sy(town.bCy[b]);
        g.color(0x22FFFFFF);
        g.fillCircle(x, y, range * view.zoom);
        g.color(0x99FFFFFF);
        g.strokeCircle(x, y, range * view.zoom, Math.max(1, 1.2f * d));
    }

    /** The relay masts' range bonus a building would get (planning). */
    private float relay(int b, int kind) {
        if (kind == Rules.LONGGUN) return 1;
        int n = 0;
        for (int m = 0; m < town.bN; m++) {
            if (town.bClass[m] != Rules.CL_RELAY || !lay.classWorks(m)) continue;
            float dx = town.bCx[m] - town.bCx[b], dy = town.bCy[m] - town.bCy[b];
            if (dx * dx + dy * dy <= Rules.RELAY_RADIUS * Rules.RELAY_RADIUS) n++;
        }
        return n >= 2 ? 1.75f : n == 1 ? 1.5f : 1;
    }

    private final float[] cone = new float[40];

    private void drawCone(Gfx g, float d, int u, int b, int fill, int edge) {
        float range = sim != null ? sim.uRange[u] : Rules.range(Rules.MARKSMAN, town.bArea[b], town.bHeight[b]) * relay(b, Rules.MARKSMAN);
        float ax, ay;
        if (sim != null) {
            ax = sim.uAimX[u];
            ay = sim.uAimY[u];
        } else {
            double a = Math.toRadians(plan.uAim.a[u]);
            ax = (float) Math.cos(a);
            ay = (float) Math.sin(a);
        }
        float x = view.sx(town.bCx[b]), y = view.sy(town.bCy[b]);
        float base = (float) Math.atan2(ay, ax), half = Rules.MARKSMAN_CONE / 2;
        cone[0] = x;
        cone[1] = y;
        int n = 1;
        for (int k = 0; k <= 12; k++) {
            float a = base - half + 2 * half * k / 12;
            cone[n * 2] = x + (float) Math.cos(a) * range * view.zoom;
            cone[n * 2 + 1] = y + (float) Math.sin(a) * range * view.zoom;
            n++;
        }
        g.color(fill);
        g.fillPoly(cone, n);
        cone[n * 2] = x;
        cone[n * 2 + 1] = y;
        g.color(edge);
        g.polyline(cone, n + 1, Math.max(1, 1.2f * d));
    }

    private void drawBreachFlags(Gfx g, float d) {
        for (int k = 0; k < lastBreachX.length; k++) {
            float x = view.sx(lastBreachX[k]), y = view.sy(lastBreachY[k]);
            g.color(0xFFFFFFFF);
            g.line(x, y, x, y - 18 * d, Math.max(1.5f, 2 * d));
            g.color(Ui.ACCENT);
            quad[0] = x;
            quad[1] = y - 18 * d;
            quad[2] = x + 11 * d;
            quad[3] = y - 14 * d;
            quad[4] = x;
            quad[5] = y - 10 * d;
            g.fillPoly(quad, 3);
        }
    }

    private void drawBattleMarks(Ui ui, Gfx g, float d, float r) {
        float t = sim.tick * Sim.DT;
        // outbreak rings for the first half minute
        if (t < 30)
            for (int k = 0; k < sim.obN; k++) {
                float x = view.sx(sim.obX[k]), y = view.sy(sim.obY[k]);
                float p = (time * 1.4f) % 1;
                g.color(Ui.alpha(0xFF9B30FF, 0.8f * (1 - p)));
                g.strokeCircle(x, y, (8 + 30 * p) * d, Math.max(1.5f, 2 * d));
            }
        // a swarm knot
        if (sim.knotT > 0) {
            float x = view.sx(sim.knotX), y = view.sy(sim.knotY), rr = Rules.KNOT_RADIUS * view.zoom;
            float p = 0.6f + 0.4f * (float) Math.sin(time * 8);
            g.color(Ui.alpha(0xFFE5483B, 0.25f * p));
            g.fillCircle(x, y, Math.max(10 * d, rr));
            g.color(Ui.alpha(0xFFE5483B, p));
            g.strokeCircle(x, y, Math.max(10 * d, rr), Math.max(2, 2.5f * d));
            ui.text(cached(0, (sim.knotT + 9) / 10, "", " s"), x, y + 5 * d, 14, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
        }
        // abilities on the way: a target and a countdown
        for (int k = 0; k < sim.evN; k++) {
            int a = sim.evA[k];
            float x = view.sx(sim.evX0[k]), y = view.sy(sim.evY0[k]);
            int left = sim.evAt[k] - sim.tick;
            if (left < 0) continue;
            g.color(0xCCFFE08A);
            g.strokeCircle(x, y, 12 * d, Math.max(1.5f, 2 * d));
            if (a == Rules.AB_BOMB) {
                g.line(view.sx(sim.evX0[k]), view.sy(sim.evY0[k]), view.sx(sim.evX1[k]), view.sy(sim.evY1[k]), Math.max(1, 1.5f * d));
            }
            ui.text(cached(100 + Math.min(k, Sim.EVTS - 1), (left + 9) / 10, "", " s"), x, y - 16 * d, 12, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
        }
        // officers' groups: a flag where Guard holds
        if (selGroup >= 0 && selGroup < sim.groupN) {
            float x = view.sx(sim.gX[selGroup]), y = view.sy(sim.gY[selGroup]);
            Icons.draw(g, Icons.STANCE, x, y - 10 * d, 20 * d, 0xFF2F6FED, d);
        }
    }

    private void drawAir(Gfx g, float d) {
        float a = alpha();
        for (int v = 0; v < Sim.MAX_VEH; v++) {
            if (sim.vType[v] == Sim.V_NONE) continue;
            float wx = sim.vOx[v] + (sim.vX[v] - sim.vOx[v]) * a, wy = sim.vOy[v] + (sim.vY[v] - sim.vOy[v]) * a;
            float x = view.sx(wx), y = view.sy(wy);
            if (x < -30 || y < -30 || x > view.vw + 30 || y > view.vh + 30) continue;
            int icon = sim.vType[v] == Sim.V_GUNSHIP ? Icons.GUNSHIP : Sim.V_LIFT == sim.vType[v] ? Icons.BUS : Icons.CHOPPER;
            g.color(0x55000000);
            g.fillCircle(x + 4 * d, y + 6 * d, 10 * d);
            g.color(0xFF1C2330);
            g.fillCircle(x, y, 12 * d);
            Icons.draw(g, icon, x, y, 18 * d, 0xFFFFE08A, d);
            if (sim.vType[v] == Sim.V_LIFT && sim.vLoad[v] > 0)
                game.ui.text(cached(40 + v, sim.vLoad[v], "", ""), x, y - 16 * d, 11, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
        }
    }

    private void drawDrag(Gfx g, float d) {
        float lw = Math.max(2, 2.5f * d);
        if (tool == T_HAVEN && lassoN > 1) {
            // the finger's trace, faint, under the clean outline it makes
            if (screenPts.length < lassoN * 2 + 2) screenPts = new float[lassoN * 2 + 64];
            for (int k = 0; k < lassoN; k++) {
                screenPts[k * 2] = view.sx(lasso[k * 2]);
                screenPts[k * 2 + 1] = view.sy(lasso[k * 2 + 1]);
            }
            g.color(0x661C2330);
            g.polyline(screenPts, lassoN, Math.max(1, 1.2f * d));
            float fx = screenPts[lassoN * 2 - 2], fy = screenPts[lassoN * 2 - 1];
            int[] p = lassoPoly;
            if (p != null) {
                int n = p.length / 2;
                if (screenPts.length < n * 2 + 2) screenPts = new float[n * 2 + 64];
                for (int k = 0; k < n; k++) {
                    screenPts[k * 2] = view.sx((p[k * 2] + 0.5f) * Rules.PLOT);
                    screenPts[k * 2 + 1] = view.sy((p[k * 2 + 1] + 0.5f) * Rules.PLOT);
                }
                screenPts[n * 2] = screenPts[0];
                screenPts[n * 2 + 1] = screenPts[1];
                boolean ok = lassoWhy == null;
                int col = ok ? WALL_COLOR[0] : CRITICAL;
                g.color(Ui.alpha(ok ? HAVEN_TINT : CRITICAL, 0.16f));
                g.fillPoly(screenPts, n);
                float ww = Math.max(2.4f * d, Math.min(5.5f * d, Rules.PLOT * view.zoom * 0.42f));
                g.color(0xD9FFFFFF);
                g.polyline(screenPts, n + 1, ww + 2.4f * d);
                g.color(col);
                g.polyline(screenPts, n + 1, ww);
            }
            String label = p == null ? null : lassoWhy != null ? lassoWhy : lassoCostText;
            if (label != null) {
                float size = 13 * d, tw = g.textWidth(label, size, true);
                float lx = Math.max(tw / 2 + 12 * d, Math.min(view.vw - tw / 2 - 12 * d, fx)), ly = Math.max(view.padTop + 40 * d, fy - 34 * d);
                g.color(0xE61C2330);
                g.fillRoundRect(lx - tw / 2 - 8 * d, ly - size - 2 * d, tw + 16 * d, size + 10 * d, 8 * d);
                g.color(lassoWhy != null ? 0xFFFFB4AA : 0xFFFFFFFF);
                g.text(label, lx, ly, size, Gfx.ALIGN_CENTER, true);
            }
            return;
        }
        float x0 = view.sx(dragX0), y0 = view.sy(dragY0), x1 = view.sx(dragX1), y1 = view.sy(dragY1);
        if (tool == T_LANE) {
            drawLane(g, d, new float[]{dragX0, dragY0, dragX1, dragY1, laneWidth}, 0x440284C7, 0xFF0284C7);
            return;
        }
        if (tool == T_RALLY) {
            float rr = rallyRadius() * view.zoom;
            g.color(0x330891B2);
            g.fillCircle(x0, y0, rr);
            g.color(0xFF0891B2);
            g.strokeCircle(x0, y0, rr, lw);
            return;
        }
        g.color(tool == T_BARRIER ? 0xFF5B6472 : 0xFFFFE08A);
        g.line(x0, y0, x1, y1, lw);
    }

    private float rallyRadius() {
        float dx = dragX1 - dragX0, dy = dragY1 - dragY0;
        return Math.max(Rules.RALLY_MIN, Math.min(Rules.RALLY_MAX, (float) Math.sqrt(dx * dx + dy * dy)));
    }

    // ------------------------------------------------------------------ the bars

    private final String[] lblStr = new String[100 + Sim.EVTS];
    private final long[] lblVal = new long[100 + Sim.EVTS];

    /** A label kept until its value changes (no allocation while it doesn't). */
    String cached(int slot, long value, String prefix, String suffix) {
        if (lblStr[slot] == null || lblVal[slot] != value) {
            lblVal[slot] = value;
            lblStr[slot] = prefix + value + suffix;
        }
        return lblStr[slot];
    }

    private String cachedMoney(int slot, int value) {
        if (lblStr[slot] == null || lblVal[slot] != value) {
            lblVal[slot] = value;
            lblStr[slot] = Ui.money(value);
        }
        return lblStr[slot];
    }

    private String cachedPct(int slot, float share) {
        int v = Math.round(share * 100);
        return cached(slot, v, "", "%");
    }

    private void drawTopBar(Ui ui, Gfx g, float d) {
        float t0 = ui.top, bh = topBar(ui);
        ui.shadow(0, -20 * d, ui.w, bh + 20 * d, 0, 1.2f);
        g.color(0xFFFFFFFF);
        g.fillRect(0, 0, ui.w, bh);
        g.color(Ui.PANEL_LINE);
        g.fillRect(0, bh - 1, ui.w, 1);
        ui.hit(0, 0, ui.w, bh, -1, 0);
        ui.iconButton(28 * d, t0 + 31 * d, 19 * d, 10 + Icons.MENU, true, A_MENU, 0);
        float x0 = 54 * d, w = ui.w - x0 - 8 * d;
        int cols = 4;
        float cw = w / cols;
        String[] v = statValues, lab = statLabels;
        if (sim == null) {
            v[0] = cachedMoney(60, moneyLeft());
            lab[0] = "money";
            v[1] = cached(61, spLeft(), "", " SP");
            lab[1] = "skill points";
            v[2] = cachedPct(62, lay.population == 0 ? 0 : lay.protectedPop / (float) lay.population);
            lab[2] = "protected";
            v[3] = cached(63, sc.stage, "", " of 5");
            lab[3] = "stage";
        } else {
            v[0] = cachedPct(60, sim.aliveShare());
            lab[0] = "alive";
            v[1] = cachedPct(61, sim.startPop == 0 ? 0 : sim.saved() / (float) sim.startPop);
            lab[1] = "saved";
            v[2] = cached(62, sim.zombies + sim.turning, "", "");
            lab[2] = "zombies";
            v[3] = cached(63, (long) Math.floor(sim.hp), "", " hp");
            lab[3] = "zombie hp";
        }
        int[] colors = sim == null ? STAT_PLAN : STAT_LIVE;
        // over the money or the skill points (a retry with less of them): the figure in red, flashing after a refused Ready
        boolean flash = overBudgetAt != 0 && System.nanoTime() - overBudgetAt < 2_000_000_000L
                && (System.nanoTime() - overBudgetAt) / 250_000_000L % 2 == 0;
        for (int k = 0; k < cols; k++) {
            float cx = x0 + cw * k + cw / 2;
            ui.box(x0 + cw * k, x0 + cw * (k + 1));
            boolean over = sim == null && (k == 0 ? moneyLeft() < 0 : k == 1 && spLeft() < 0);
            if (over && flash) {
                g.color(0x33D7263D);
                g.fillRect(x0 + cw * k + 2 * d, t0 + 12 * d, cw - 4 * d, 40 * d);
            }
            ui.textFit(v[k], cx, t0 + 30 * d, cw - 6 * d, 17, over ? 0xFFD7263D : colors[k], Gfx.ALIGN_CENTER, true);
            ui.textFit(lab[k], cx, t0 + 47 * d, cw - 6 * d, Ui.T_TINY, Ui.PANEL_MUTED, Gfx.ALIGN_CENTER, false);
            ui.unbox();
        }
        if (game.showFps) ui.text(cached(64, Math.round(game.fps), "", " fps"), ui.w - 8 * d, bh + 14 * d, Ui.T_TINY, 0xFF1C2330, Gfx.ALIGN_RIGHT, true);
    }

    private final String[] statValues = new String[4], statLabels = new String[4];
    /** When Ready was last refused for a plan over the money or skill points (System.nanoTime), or 0. */
    long overBudgetAt;
    private static final int[] STAT_PLAN = {0xFF1C2330, 0xFF7C3AED, 0xFF2FA36B, 0xFF1C2330},
            STAT_LIVE = {0xFF1C2330, 0xFF2FA36B, 0xFFD7263D, 0xFF8E1B2A};

    /** Round buttons on the map's right edge: overlays (planning) and fit the town. */
    private void drawSideButtons(Ui ui, Gfx g, float d) {
        float x = ui.w - 28 * d, y = topBar(ui) + 34 * d;
        if (sim == null) {
            ui.iconButton(x, y, 19 * d, 10 + Icons.HEIGHT, true, view.mode == MapArt.MODE_HEIGHT, A_OVERLAY, MapArt.MODE_HEIGHT);
            y += 46 * d;
            ui.iconButton(x, y, 19 * d, 10 + Icons.CLASSES, true, view.mode == MapArt.MODE_CLASS, A_OVERLAY, MapArt.MODE_CLASS);
            y += 46 * d;
        } else {
            ui.iconButton(x, y, 19 * d, 10 + Icons.HEAT, true, game.heat, A_OVERLAY, 9);
            y += 46 * d;
        }
        ui.iconButton(x, y, 19 * d, 10 + Icons.MAP, true, false, A_FIT, 0);
    }

    /** A strip under the top bar: the straggler countdown, a knot, a landlocked horde, Muster's lock. */
    private void drawBanner(Ui ui, Gfx g, float d) {
        String s = null;
        int col = 0xF21C2330;
        if (sim.countdown > 0) {
            s = sim.brokenHorde() ? cached(90, (sim.countdown + 9) / 10, "Horde broken: the rest collapse in ", " s")
                    : cached(70, (sim.countdown + 9) / 10, "Stragglers collapse in ", " s");
            col = 0xF22FA36B;
        } else if (sim.landTimer > 0 && sim.zombies > 0) {
            s = cached(71, (Rules.secs(Rules.LANDLOCKED) - sim.landTimer + 9) / 10, "Cut off: the horde starves in ", " s");
            col = 0xF22FA36B;
        } else if (sim.knotT > 0) {
            s = cached(72, (sim.knotT + 9) / 10, "Swarm knot! Mutation in ", " s");
            col = 0xF2B91C1C;
        } else if (speed == 0 && !menuOpen) {
            s = "Paused: pick a speed to carry on";
        }
        if (s == null) return;
        float tw = Math.min(ui.w - 90 * d, ui.tw(s, 13, true)), h = 28 * d, x = 12 * d, y = topBar(ui) + 10 * d;
        g.color(col);
        g.fillRoundRect(x, y, tw + 24 * d, h, h / 2);
        ui.box(x, x + tw + 24 * d);
        ui.textFit(s, x + 12 * d, y + h / 2 + 4.5f * d * ui.textScale, tw, 13, 0xFFFFFFFF, Gfx.ALIGN_LEFT, true);
        ui.unbox();
    }

    private float sheet(Ui ui, Gfx g, float h) {
        float d = ui.d, y = ui.h - h;
        ui.shadow(0, y, ui.w, h + 20 * d, 18 * d, 1.6f);
        g.color(0xFFFFFFFF);
        g.fillRoundRect(0, y, ui.w, h + 20 * d, 18 * d);
        ui.hit(0, y, ui.w, h, -1, 0);
        return y;
    }

    /** A tool button: its icon in a colored disc, its name, and a second line (a price). */
    private void tile(Ui ui, Gfx g, float x, float y, float w, float h, int icon, String label, String sub, int color, boolean sel,
                      boolean enabled, int id, int arg) {
        float d = ui.d;
        boolean pressed = enabled && ui.pressed(x, y, w, h);
        int bg = sel ? Ui.PANEL_SEL : pressed ? 0xFFE2E6EB : Ui.PANEL_BTN;
        int fg = sel ? 0xFFFFFFFF : Ui.PANEL_TEXT, sc2 = sel ? 0xFFC9D1DB : Ui.PANEL_MUTED;
        if (!enabled) {
            bg = 0xFFEEF0F3;
            fg = 0xFF9AA3AE;
            sc2 = 0xFFAAB2BC;
            color = 0xFFC5CBD3;
        }
        float in = pressed ? 1.5f * d : 0;
        g.color(bg);
        g.fillRoundRect(x + in, y + in, w - in * 2, h - in * 2, 12 * d);
        float ir = 11 * d, icy = y + 7 * d + ir;
        g.color(sel ? 0xFFFFFFFF : color);
        g.fillCircle(x + w / 2, icy, ir);
        if (!enabled && id == A_LOCKED) Ui.lock(g, x + w / 2, icy + 1 * d, 5 * d, 0xFF7A838F);
        else {
            Icons.cutColor(sel ? 0xFFFFFFFF : color);
            Icons.draw(g, icon, x + w / 2, icy, ir * 1.35f, sel ? Ui.PANEL_SEL : 0xFFFFFFFF, d);
            Icons.cutColor(0);
        }
        ui.box(x + 2 * d, x + w - 2 * d);
        float room = w - 8 * d;
        float size = ui.fit(label, 12.5f, true, room), ss = ui.fit(sub, 11, false, room);
        float subY = y + h - 7 * d, labelY = Math.min(subY - ss * d * ui.textScale - 2 * d, icy + ir + 4 * d + size * 0.8f * d * ui.textScale);
        ui.text(ui.ellipsize(label, size, true, room), x + w / 2, labelY, size, fg, Gfx.ALIGN_CENTER, true);
        ui.text(ui.ellipsize(sub, ss, false, room), x + w / 2, subY, ss, sc2, Gfx.ALIGN_CENTER, false);
        ui.unbox();
        if (enabled || id == A_LOCKED) ui.hit(x, y, w, h, id, arg);
    }

    // ------------------------------------------------------------------ the planning sheet

    String hint() {
        switch (tool) {
            case T_HAVEN: return "Drag a loop round the area to wall in ($2 a plot)";
            case T_GATE: return "Tap a haven's wall for a gate ($" + Rules.GATE_COST + "): people get in there";
            case T_BARRIER: return "Drag a straight wall, across a bridge or a street ($2 a plot)";
            case T_LEVEL: return "Tap a wall: its whole side gets stronger";
            case T_LANE: return "Drag from where people are to where they should go";
            case T_RALLY: return "Drag out from the middle: people in the ring walk in";
            case T_REMOVE: return "Tap anything you placed to take it back (full refund)";
            default:
        }
        if (tool >= T_UNIT && tool < T_HAZ) {
            int k = tool - T_UNIT;
            return k == Rules.MARKSMAN ? "Tap a building; then drag to aim its cone" : "Tap a building: bigger reach farther, and cost more";
        }
        if (tool >= T_HAZ && tool < T_LANE) return tool == T_HAZ ? "Drag along a street to lay caltrops ($1 a cell)" : "Tap a street";
        return "Pick a tool, or tap the map to look";
    }

    String toolPrice(int t) {
        switch (t) {
            case T_HAVEN: return lay.hN == 0 || plan.edge == Rules.EDGE_HAVENS ? "$2 / plot" : "+$" + Rules.HAVEN_EXTRA_COST;
            case T_GATE: return Ui.money(Rules.GATE_COST);
            case T_BARRIER: return "$2 / plot";
            case T_LEVEL: return "from $2";
            case T_LANE: return "from $30";
            case T_RALLY: return "from $68";
            case T_REMOVE: return "refund";
            default:
        }
        if (t >= T_UNIT && t < T_HAZ) {
            int k = t - T_UNIT;
            int base = Rules.basePrice(k, 100, plan.countUnits(k));
            return k == Rules.RIFLEMEN || k == Rules.AUTOGUN ? "from " + Ui.money(base) : Ui.money(base);
        }
        if (t >= T_HAZ && t < T_LANE) return Ui.money(Rules.HAZARD_COST[t - T_HAZ]);
        return "";
    }

    private String[] priceCache = new String[TOOLS];
    private int priceKey = -1;

    private void drawPlanSheet(Ui ui, Gfx g, float d) {
        float h = sheetHeight(ui), y = sheet(ui, g, h), pad = 12 * d, gap = 6 * d, ts = Math.max(1, ui.textScale);
        // a line of help, or what's selected
        ui.textFit(selB >= 0 || selHaven >= 0 || selWall >= 0 ? selectionLine() : hint(), pad, y + 21 * d * ts, ui.w - pad * 2,
                Ui.T_SMALL, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        float ty = y + 30 * d * ts;
        if (selB >= 0 && tool < 0) {
            drawBuildingCard(ui, g, d, ty);
            return;
        }
        if ((selHaven >= 0 || selWall >= 0) && tool < 0) {
            drawHavenCard(ui, g, d, ty);
            return;
        }
        // tabs
        float tw = (ui.w - pad * 2) / 4, th = 36 * d * ts;
        g.color(Ui.PANEL_BTN);
        g.fillRoundRect(pad, ty, ui.w - pad * 2, th, 10 * d);
        for (int k = 0; k < 4; k++) {
            if (k == tab) {
                g.color(Ui.PANEL_SEL);
                g.fillRoundRect(pad + k * tw + 2 * d, ty + 2 * d, tw - 4 * d, th - 4 * d, 8 * d);
            }
            ui.box(pad + k * tw, pad + (k + 1) * tw);
            ui.textFit(TAB_NAME[k], pad + k * tw + tw / 2, ty + th / 2 + 4.5f * d * ui.textScale, tw - 8 * d, 13,
                    k == tab ? 0xFFFFFFFF : Ui.PANEL_TEXT, Gfx.ALIGN_CENTER, true);
            ui.unbox();
            ui.hit(pad + k * tw, ty, tw, th, A_TAB, k);
        }
        // the tab's tools, in a row that scrolls sideways if it must
        int key = lay.total * 31 + plan.uBld.n;
        if (key != priceKey) {
            priceKey = key;
            for (int t = 0; t < TOOLS; t++) priceCache[t] = toolPrice(t);
        }
        int[] tools = TABS[tab];
        float by = ty + th + 6 * d, bh = TILE_H * d * ts;
        float bw = Math.max(76 * d, (ui.w - pad * 2 - gap * (tools.length - 1)) / tools.length);
        float total = tools.length * bw + (tools.length - 1) * gap;
        float maxScroll = Math.max(0, total - (ui.w - pad * 2));
        trayScroll = Math.max(0, Math.min(maxScroll, trayScroll));
        g.save();
        g.clip(0, by - 2 * d, ui.w, bh + 4 * d);
        for (int k = 0; k < tools.length; k++) {
            int t = tools[k];
            float bx = pad + k * (bw + gap) - trayScroll;
            if (bx + bw < 0 || bx > ui.w) continue;
            boolean open = toolOpen(t);
            ui.noHits = true;
            boolean audit = ui.audit;
            if (bx < 0 || bx + (bw) > ui.w) ui.audit = false; // partly scrolled out of sight: clipped on purpose
            tile(ui, g, bx, by, bw, bh, TOOL_ICON[t], TOOL_NAME[t], open ? priceCache[t] : lockText(t), TOOL_COLOR[t], tool == t,
                    open, open ? A_TOOL : A_LOCKED, t);
            ui.noHits = false;
            ui.audit = audit;
            float vx0 = Math.max(bx, 0), vx1 = Math.min(bx + bw, ui.w);
            if (vx1 > vx0) ui.hit(vx0, by, vx1 - vx0, bh, open ? A_TOOL : A_LOCKED, t);
        }
        g.restore();
        // actions
        float ay = by + bh + 8 * d, ah = 50 * d;
        float uw = 70 * d, lw = 104 * d;
        ui.button(pad, ay, uw, ah, "Undo", null, Ui.S_LIGHT, true, A_UNDO, 0);
        ui.button(pad + uw + gap, ay, lw, ah, "Loadout", cached(65, spLeft(), "", " SP left"), Ui.S_LIGHT, true, A_LOADOUT, 0);
        float rx = pad + uw + lw + gap * 2;
        ui.button(rx, ay, ui.w - pad - rx, ah, "Ready", "start the outbreak", Ui.S_PRIMARY, true, A_READY, 0);
    }

    private String lockText(int t) {
        int at = 0;
        if (t >= T_UNIT && t < T_HAZ) at = Progress.UNIT_AT[t - T_UNIT];
        else if (t >= T_HAZ && t < T_LANE) at = Progress.HAZARD_AT[t - T_HAZ];
        return at + " stage" + (at == 1 ? "" : "s");
    }

    private String selectionLine() {
        if (selB >= 0) {
            int c = lay.effClass(selB);
            return c != 0 ? Rules.CLASS_NAME[c] + ": " + Rules.CLASS_TEXT[c] : "A building";
        }
        if (selHaven >= 0) return "Haven " + (selHaven + 1);
        return "A wall";
    }

    /** A building's card (planning): what it is, its unit (level up, remove, aim, mode), its class. */
    private void drawBuildingCard(Ui ui, Gfx g, float d, float y) {
        float pad = 12 * d, gap = 6 * d, w = ui.w - pad * 2, ts = Math.max(1, ui.textScale);
        int b = selB, u = plan.unitOn(b);
        String title = u >= 0 ? Rules.UNIT_NAME[plan.uKind.a[u]] + (plan.uLevel.a[u] > 1 ? " (level " + plan.uLevel.a[u] + ")" : "")
                : town.bClass[b] != 0 ? Rules.CLASS_NAME[lay.effClass(b)] : "Building";
        ui.textFit(title, pad, y + 20 * d * ts, w - 50 * d, Ui.T_H1, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
        ui.iconButton(ui.w - pad - 20 * d, y + 14 * d, 17 * d, 2, true, A_CLOSE, 0);
        String facts = cachedFacts(b, u);
        ui.textFit(facts, pad, y + 40 * d * ts, w, Ui.T_SMALL, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        float by = y + 52 * d * ts, bh = 52 * d;
        if (u >= 0) {
            int kind = plan.uKind.a[u];
            boolean canLevel = plan.uLevel.a[u] < Rules.MAX_LEVEL[kind];
            float bw = (w - gap * 2) / 3;
            ui.button(pad, by, bw, bh, "Remove", "+" + Ui.money(lay.unitPrice[u]), Ui.S_LIGHT, true, A_REMOVE_SEL, 0);
            ui.button(pad + bw + gap, by, bw, bh, "Level up", canLevel ? Ui.money(Rules.LEVEL_COST[kind]) : "at most", Ui.S_LIGHT, canLevel, A_LEVEL_UNIT, 0);
            if (kind == Rules.MARKSMAN)
                ui.button(pad + (bw + gap) * 2, by, bw, bh, plan.uMode.a[u] == 0 ? "Nearest" : "Farthest", "first", Ui.S_LIGHT, true, A_MODE, 0);
            else ui.button(pad + (bw + gap) * 2, by, bw, bh, "Done", null, Ui.S_LIGHT, true, A_CLOSE, 0);
        } else if (town.bClass[b] == Rules.CL_CIVIC) {
            float bw = (w - gap) / 2;
            boolean sp = plan.speakerHall(b);
            ui.button(pad, by, bw, bh, "Precinct", "officers", sp ? Ui.S_LIGHT : Ui.S_LIGHT_SEL, true, A_HALL, 0);
            ui.button(pad + bw + gap, by, bw, bh, "Loudspeaker", "draws people", sp ? Ui.S_LIGHT_SEL : Ui.S_LIGHT, true, A_HALL, 1);
        } else {
            ui.button(pad, by, w, bh, "Done", null, Ui.S_LIGHT, true, A_CLOSE, 0);
        }
    }

    private int factsKey = -1;
    private String factsStr;

    private String cachedFacts(int b, int u) {
        int key = b * 64 + (u >= 0 ? u + 1 : 0) + lay.total * 131 * 64;
        if (key == factsKey && factsStr != null) return factsStr;
        factsKey = key;
        StringBuilder s = new StringBuilder();
        s.append(Math.round(town.bArea[b])).append(" m², ").append(Math.round(town.bHeight[b])).append(" m tall");
        int h = lay.bSupply[b];
        s.append(h >= 0 ? ", in haven " + (h + 1) : ", outside (+20%)");
        if (town.bClass[b] != 0) s.append(lay.classWorks(b) ? ", works" : ", needs a haven round it");
        if (u >= 0) {
            int kind = plan.uKind.a[u];
            s.append(", reach ").append(Math.round(Rules.range(kind, town.bArea[b], town.bHeight[b]) * relay(b, kind))).append(" m");
        }
        factsStr = s.toString();
        return factsStr;
    }

    private void drawHavenCard(Ui ui, Gfx g, float d, float y) {
        float pad = 12 * d, gap = 6 * d, w = ui.w - pad * 2, ts = Math.max(1, ui.textScale);
        int h = selHaven;
        if (h < 0 && selWall >= 0) h = lay.wHaven[selWall];
        String title = h >= 0 ? "Haven " + (h + 1) : "Barrier";
        ui.textFit(title, pad, y + 20 * d * ts, w - 50 * d, Ui.T_H1, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
        ui.iconButton(ui.w - pad - 20 * d, y + 14 * d, 17 * d, 2, true, A_CLOSE, 0);
        String facts;
        if (h >= 0) facts = lay.hWalls[h] + " wall plots, " + lay.hGates[h] + " gate" + (lay.hGates[h] == 1 ? "" : "s")
                + (lay.hGates[h] == 0 ? ": closed to people outside" : "");
        else facts = "Blocks everyone; zombies batter it";
        if (selWall >= 0) facts = "Level " + lay.wLevel[selWall] + ", " + Rules.wallMaxHp(lay.wLevel[selWall]) + " HP. " + facts;
        ui.textFit(facts, pad, y + 40 * d * ts, w, Ui.T_SMALL, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        float by = y + 52 * d * ts, bh = 52 * d, bw = (w - gap) / 2;
        ui.button(pad, by, bw, bh, h >= 0 ? "Remove haven" : "Remove", null, Ui.S_LIGHT, true, A_REMOVE_SEL, 0);
        boolean up = selWall >= 0 && lay.wLevel[selWall] < Rules.WALL_LEVELS;
        if (selWall >= 0) ui.button(pad + bw + gap, by, bw, bh, "Level up side", up ? sideCostText() : "at most", Ui.S_LIGHT, up, A_SIDE_UP, 0);
        else ui.button(pad + bw + gap, by, bw, bh, "Done", null, Ui.S_LIGHT, true, A_CLOSE, 0);
    }

    private String sideCostText() {
        int c = 0;
        for (int w = 0; w < lay.wN; w++)
            if (sameSide(w, selWall)) c += Rules.wallLevelCost(lay.wLevel[w]);
        return cached(66, c, "$", "");
    }

    private boolean sameSide(int a, int b) {
        return lay.wHaven[a] == lay.wHaven[b] && lay.wSide[a] == lay.wSide[b] && lay.wLevel[a] < Rules.WALL_LEVELS;
    }

    // ------------------------------------------------------------------ the loadout (skill points)

    private void drawLoadout(Ui ui, Gfx g, float d) {
        g.color(0xA6000000);
        g.fillRect(0, 0, ui.w, ui.h);
        ui.hit(0, 0, ui.w, ui.h, -1, 0);
        ui.layer();
        float pad = 12 * d, w = ui.w - pad * 2, ts = Math.max(1, ui.textScale);
        int rows = Rules.ABILITIES;
        float avail = ui.h - ui.top - ui.bottom - 24 * d;
        float fixed = (46 + 4) * d * ts + 44 * d * ts + 64 * d;
        // rows as tall as fit (every ability shows, on a short phone too)
        float rowH = Math.max(40 * d, Math.min(52 * d * ts, (avail - fixed) / rows));
        float h = Math.min(avail, fixed + rows * rowH);
        float y = ui.h - ui.bottom - h - 12 * d;
        ui.card(pad, y, w, h, Ui.BG2);
        ui.hit(pad, y, w, h, -1, 0);
        ui.textFit("Loadout", pad + 16 * d, y + 30 * d * ts, w - 140 * d, Ui.T_H1, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(cached(67, spLeft(), "", " of ") + sp + " SP left", ui.w - pad - 16 * d, y + 30 * d * ts, 130 * d, 13, Ui.STAR, Gfx.ALIGN_RIGHT, true);
        float ry = y + 46 * d * ts;
        float y1 = y + h - 64 * d;
        for (int a = 0; a < Rules.ABILITIES; a++) {
            boolean open = sc.abilities[a];
            int lv = plan.abilities[a];
            g.color(Ui.CARD);
            g.fillRoundRect(pad + 8 * d, ry, w - 16 * d, rowH - 6 * d, 10 * d);
            float cy = ry + (rowH - 6 * d) / 2;
            g.color(open ? 0xFF3B4C63 : 0xFF2A3442);
            g.fillCircle(pad + 28 * d, cy, 14 * d);
            if (open) Icons.draw(g, Icons.ABILITY[a], pad + 28 * d, cy, 18 * d, Ui.TEXT, d);
            else Ui.lock(g, pad + 28 * d, cy, 5 * d, 0xFF9AA3AE);
            float tx = pad + 50 * d, room = w - 50 * d - 112 * d;
            ui.box(tx, tx + room);
            ui.textFit(Rules.AB_NAME[a], tx, cy - 2 * d, room, 14, open ? Ui.TEXT : Ui.FAINT, Gfx.ALIGN_LEFT, true);
            String sub = open ? Rules.AB_SP[a] + " SP: " + Rules.AB_TEXT[a] : "Clear " + Progress.ABILITY_AT[a] + (Progress.ABILITY_AT[a] == 1 ? " stage" : " stages");
            ui.textFit(sub, tx, cy + 13 * d * ts, room, Ui.T_TINY, open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            if (open) {
                float bx = pad + w - 108 * d, bs = Math.min(36 * d, rowH - 6 * d);
                ui.button(bx, cy - bs / 2, 36 * d, bs, "-", null, Ui.S_SECONDARY, lv > 0, A_LV, a * 2);
                ui.text(cached(68 + a, lv, "", ""), bx + 50 * d, cy + 6 * d, 16, Ui.TEXT, Gfx.ALIGN_CENTER, true);
                ui.button(bx + 64 * d, cy - bs / 2, 36 * d, bs, "+", null, Ui.S_SECONDARY, lv < Rules.AB_MAX_LEVEL && spLeft() >= Rules.AB_SP[a], A_LV, a * 2 + 1);
            } else ui.hit(pad + 8 * d, ry, w - 16 * d, rowH - 6 * d, A_LOCKED, 100 + a);
            ry += rowH;
        }
        // the edge
        ui.textFit("Edge: " + Rules.EDGE_NAME[plan.edge] + (plan.edge > 0 ? " (" + Rules.EDGE_TEXT[plan.edge] + ")" : ""), pad + 16 * d,
                ry + 16 * d, w - 120 * d, 13, Ui.BODY, Gfx.ALIGN_LEFT, false);
        ui.button(pad + w - 100 * d, ry, 88 * d, 36 * d, "Change", null, Ui.S_SECONDARY, true, A_EDGE, 0);
        ui.button(pad + 8 * d, y + h - 58 * d, w - 16 * d, 48 * d, "Done", null, Ui.S_PRIMARY, true, A_LOADOUT_DONE, 0);
    }

    // ------------------------------------------------------------------ the battle sheet

    private void drawBattleSheet(Ui ui, Gfx g, float d) {
        float h = sheetHeight(ui), y = sheet(ui, g, h), pad = 12 * d, gap = 6 * d, ts = Math.max(1, ui.textScale);
        // speeds and the clock
        float sy = y + 10 * d, sh = 44 * d * ts;
        float clockW = 64 * d;
        float bw = (ui.w - pad * 2 - clockW - gap * 4) / 5;
        for (int k = 0; k < 5; k++) {
            boolean on = speed == k;
            ui.button(pad + k * (bw + gap), sy, bw, sh, SPEED_NAME[k], null, on ? Ui.S_LIGHT_SEL : Ui.S_LIGHT, true, A_SPEED, k);
        }
        long secs = (long) (sim.tick * Sim.DT);
        if (lblStr[73] == null || lblVal[73] != secs) {
            lblVal[73] = secs;
            lblStr[73] = clock(secs);
        }
        ui.textFit(lblStr[73], ui.w - pad - clockW / 2, sy + sh / 2 + 6 * d, clockW, 17, Ui.PANEL_TEXT, Gfx.ALIGN_CENTER, true);
        float ty = sy + sh + 8 * d;
        if (selB >= 0 || selGroup >= 0) {
            drawBattleCard(ui, g, d, ty - 4 * d);
            return;
        }
        if (ability >= 0) {
            ui.textFit(abilityHint(), pad, ty + 18 * d, ui.w - pad * 2 - 90 * d, Ui.T_SMALL, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            ui.button(ui.w - pad - 84 * d, ty, 84 * d, 40 * d, "Cancel", null, Ui.S_LIGHT, true, A_CANCEL, 0);
            return;
        }
        // abilities with charges, and Detonate all
        int n = 0;
        for (int a = 0; a < Rules.ABILITIES; a++) if (sim.charges[a] > 0 || sim.nextArrival(a) >= 0 || plan.abilities[a] > 0) n++;
        boolean charges = false;
        for (int k = 0; k < plan.hKind.n; k++) if (plan.hKind.a[k] == Rules.CHARGE && sim.hzState[k] == 0) charges = true;
        if (charges) n++;
        if (n == 0) {
            ui.textFit("No abilities: buy levels in the loadout next time. Tap a unit to look at it.", pad, ty + 22 * d,
                    ui.w - pad * 2, Ui.T_SMALL, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
            return;
        }
        float tw = Math.max(80 * d, (ui.w - pad * 2 - gap * (n - 1)) / n), th = TILE_H * d * ts;
        float total = n * tw + (n - 1) * gap, maxScroll = Math.max(0, total - (ui.w - pad * 2));
        trayScroll = Math.max(0, Math.min(maxScroll, trayScroll));
        g.save();
        g.clip(0, ty - 2 * d, ui.w, th + 4 * d);
        int k = 0;
        for (int a = 0; a < Rules.ABILITIES; a++) {
            if (!(sim.charges[a] > 0 || sim.nextArrival(a) >= 0 || plan.abilities[a] > 0)) continue;
            float bx = pad + k * (tw + gap) - trayScroll;
            k++;
            int left = sim.chargesLeft(a);
            String sub = abilitySub(a, left);
            boolean ok = left > 0 && !(a == Rules.AB_MUSTER && sim.tick < sim.musterReady);
            ui.noHits = true;
            boolean audit = ui.audit;
            if (bx < 0 || bx + (tw) > ui.w) ui.audit = false; // partly scrolled out of sight: clipped on purpose
            tile(ui, g, bx, ty, tw, th, Icons.ABILITY[a], Rules.AB_NAME[a], sub, 0xFF2F6FED, ability == a, ok, A_ABILITY, a);
            ui.noHits = false;
            ui.audit = audit;
            float vx0 = Math.max(bx, 0), vx1 = Math.min(bx + tw, ui.w);
            if (ok && vx1 > vx0) ui.hit(vx0, ty, vx1 - vx0, th, A_ABILITY, a);
        }
        if (charges) {
            float bx = pad + k * (tw + gap) - trayScroll;
            boolean ok = sim.tick >= Rules.secs(Rules.LOCK_SECONDS);
            ui.noHits = true;
            boolean audit = ui.audit;
            if (bx < 0 || bx + (tw) > ui.w) ui.audit = false; // partly scrolled out of sight: clipped on purpose
            tile(ui, g, bx, ty, tw, th, Icons.DETONATE, "Detonate", ok ? "all charges" : cached(74, (Rules.secs(Rules.LOCK_SECONDS) - sim.tick + 9) / 10, "in ", " s"),
                    0xFFB91C1C, false, ok, A_DETONATE, -1);
            ui.noHits = false;
            ui.audit = audit;
            float vx0 = Math.max(bx, 0), vx1 = Math.min(bx + tw, ui.w);
            if (ok && vx1 > vx0) ui.hit(vx0, ty, vx1 - vx0, th, A_DETONATE, -1);
        }
        g.restore();
    }

    private final String[] abSub = new String[Rules.ABILITIES];
    private final int[] abSubKey = new int[Rules.ABILITIES];

    private String abilitySub(int a, int left) {
        float arr = sim.nextArrival(a);
        int lock = a == Rules.AB_MUSTER && sim.tick < sim.musterReady ? (sim.musterReady - sim.tick + 9) / 10 : 0;
        int key = left * 100000 + (arr >= 0 ? (int) arr + 1 : 0) * 100 + lock;
        if (abSub[a] == null || abSubKey[a] != key) {
            abSubKey[a] = key;
            if (lock > 0) abSub[a] = "ready in " + lock + " s";
            else if (arr >= 0) abSub[a] = "on the way: " + ((int) arr + 1) + " s";
            else abSub[a] = left + " left";
        }
        return abSub[a];
    }

    private String abilityHint() {
        switch (ability) {
            case Rules.AB_BOMB: return "Drag a strip for the bombs (or tap)";
            case Rules.AB_SORTIE: return "Tap a Riflemen post";
            case Rules.AB_DEMOLISH: return "Tap a building to bring down";
            case Rules.AB_LIFTCOPTER: return "Tap anywhere: it finds people itself";
            case Rules.AB_GUNCOPTER: return "Tap anywhere: it hunts the crowds itself";
            default: return "Tap the map: " + Rules.AB_NAME[ability];
        }
    }

    private void drawBattleCard(Ui ui, Gfx g, float d, float y) {
        float pad = 12 * d, gap = 6 * d, w = ui.w - pad * 2, ts = Math.max(1, ui.textScale), bh = 44 * d;
        ui.iconButton(ui.w - pad - 18 * d, y + 16 * d, 16 * d, 2, true, A_CLOSE, 0);
        if (selGroup >= 0) {
            int gId = selGroup;
            String[] kinds = {"Precinct officers", "Troopers", "Sortie", "Militia", "Militia"};
            ui.textFit(kinds[sim.gKind[gId]] + ": " + sim.gAlive[gId] + " standing", pad, y + 20 * d * ts, w - 44 * d, Ui.T_H2,
                    Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            ui.textFit(cached(75, sim.gKills[gId], "", " zombies destroyed"), pad, y + 38 * d * ts, w - 44 * d, Ui.T_SMALL, Ui.PANEL_MUTED,
                    Gfx.ALIGN_LEFT, false);
            float bw = (w - gap) / 2, by = y + 46 * d * ts;
            ui.button(pad, by, bw, bh, "Guard", "hold here", sim.gStance[gId] == 0 ? Ui.S_LIGHT_SEL : Ui.S_LIGHT, true, A_STANCE, 0);
            ui.button(pad + bw + gap, by, bw, bh, "Pursue", "hunt zombies", sim.gStance[gId] == 1 ? Ui.S_LIGHT_SEL : Ui.S_LIGHT, true, A_STANCE, 1);
            return;
        }
        int u = plan.unitOn(selB);
        if (u < 0 || sim.uGone[u]) {
            clearSel();
            return;
        }
        int kind = sim.uKind[u];
        ui.textFit(Rules.UNIT_NAME[kind] + cached(76, sim.uKills[u], ": ", " destroyed"), pad, y + 20 * d * ts, w - 44 * d, Ui.T_H2,
                Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
        String ammo;
        if (kind == Rules.AUTOGUN) ammo = cached(77, sim.uMag[u], "", " rounds left (never resupplied)");
        else if (sim.uReloadT[u] > 0) ammo = "Reloading";
        else if (sim.uReloads[u] < 0) ammo = cached(77, sim.uMag[u], "", " in the magazine, free reloads");
        else {
            long key = sim.uMag[u] * 100L + sim.uReloads[u] + 7_000_000L;
            if (lblStr[79] == null || lblVal[79] != key) {
                lblVal[79] = key;
                lblStr[79] = sim.uMag[u] + " in the magazine, " + sim.uReloads[u] + " reloads";
            }
            ammo = lblStr[79];
        }
        if (sim.uDelay[u] > 0) ammo = cached(78, (sim.uDelay[u] + 9) / 10, "Getting ready: ", " s");
        ui.textFit(ammo, pad, y + 38 * d * ts, w - 44 * d, Ui.T_SMALL, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        float by = y + 46 * d * ts;
        if (kind == Rules.MARKSMAN) {
            float bw = (w - gap) / 2;
            ui.button(pad, by, bw, bh, sim.uMode[u] == 0 ? "Nearest first" : "Farthest first", "tap to switch", Ui.S_LIGHT, true, A_MODE, 0);
            ui.button(pad + bw + gap, by, bw, bh, "Aim", "drag on the map", Ui.S_LIGHT_SEL, true, A_CLOSE, 1);
        } else if (kind == Rules.RIFLEMEN && sim.chargesLeft(Rules.AB_SORTIE) > 0) {
            ui.button(pad, by, w, bh, "Sortie", "send them out to hunt", Ui.S_LIGHT, true, A_SORTIE_SEL, u);
        }
    }

    // ------------------------------------------------------------------ menus and dialogs

    private void drawMenu(Ui ui, Gfx g, float d) {
        float t = Ui.easeOut((time - menuAt) / 0.22f);
        if (confirmGiveUp) {
            game.dialog(t, "Give up this stage?", "It counts as lost.", new String[]{"Give up", "Keep fighting"},
                    new int[]{A_CONFIRM_GIVE_UP, A_RESUME}, new int[]{Ui.S_DANGER, Ui.S_SECONDARY}, A_RESUME);
            return;
        }
        if (sim == null)
            game.dialog(t, "Planning", sc.title, new String[]{"Resume", "Help", "Save and quit"},
                    new int[]{A_RESUME, A_HELP, A_SAVE_QUIT}, new int[]{Ui.S_PRIMARY, Ui.S_SECONDARY, Ui.S_SECONDARY}, A_RESUME);
        else
            game.dialog(t, "Paused", sc.title, new String[]{"Resume", "Replan (new outbreak)", "Help", "Save and quit", "Give up"},
                    new int[]{A_RESUME, A_REPLAN, A_HELP, A_SAVE_QUIT, A_GIVE_UP},
                    new int[]{Ui.S_PRIMARY, Ui.S_SECONDARY, Ui.S_SECONDARY, Ui.S_SECONDARY, Ui.S_DANGER}, A_RESUME);
    }

    private void drawReadyWarn(Ui ui, Gfx g, float d) {
        game.dialog(1, "Ready?", readyWarnText, new String[]{"Start anyway", "Back to planning"},
                new int[]{A_READY_ANYWAY, A_CANCEL}, new int[]{Ui.S_PRIMARY, Ui.S_SECONDARY}, A_CANCEL);
    }

    // ------------------------------------------------------------------ actions

    void action(int id, int arg) {
        switch (id) {
            case A_MENU:
                menuOpen = true;
                confirmGiveUp = false;
                menuAt = time;
                break;
            case A_RESUME:
                menuOpen = false;
                confirmGiveUp = false;
                break;
            case A_HELP:
                menuOpen = false;
                game.openHelpFromGame();
                break;
            case A_SAVE_QUIT:
                menuOpen = false;
                game.saveAndQuit(this);
                break;
            case A_GIVE_UP:
                confirmGiveUp = true;
                menuAt = time;
                break;
            case A_CONFIRM_GIVE_UP:
                menuOpen = false;
                confirmGiveUp = false;
                if (sim != null) {
                    sim.outcome = Sim.LOST;
                    sim.endReason = Sim.END_NONE;
                    game.result(this);
                }
                break;
            case A_REPLAN:
                menuOpen = false;
                game.replan(this);
                break;
            case A_TAB:
                tab = arg;
                tool = -1;
                trayScroll = 0;
                clearSel();
                break;
            case A_TOOL:
                tool = tool == arg ? -1 : arg;
                clearSel();
                break;
            case A_LOCKED:
                if (arg >= 100) game.toast(Rules.AB_NAME[arg - 100] + " unlocks after " + Progress.ABILITY_AT[arg - 100] + " stages cleared");
                else game.toast(TOOL_NAME[arg] + " unlocks after " + lockText(arg) + " cleared");
                break;
            case A_UNDO: doUndo(); break;
            case A_CLOSE:
                if (arg == 1) {
                    game.toast("Drag on the map to aim the cone");
                    break;
                }
                clearSel();
                break;
            case A_LOADOUT: loadoutOpen = true; break;
            case A_LOADOUT_DONE: loadoutOpen = false; break;
            case A_LV: {
                int a = arg / 2;
                byte[] before = plan.toBytes();
                if (arg % 2 == 1) {
                    if (spLeft() < Rules.AB_SP[a] || plan.abilities[a] >= Rules.AB_MAX_LEVEL) break;
                    plan.abilities[a]++;
                } else if (plan.abilities[a] > 0) plan.abilities[a]--;
                undo.add(before);
                break;
            }
            case A_EDGE: {
                int e = plan.edge;
                for (int k = 1; k <= Rules.EDGES; k++) {
                    int c = (plan.edge + k) % Rules.EDGES;
                    if (c == 0 || sc.edges[c]) {
                        e = c;
                        break;
                    }
                }
                if (e == plan.edge && plan.edge == 0) {
                    game.toast("Edges open as you clear campaigns");
                    break;
                }
                byte[] before = plan.toBytes();
                plan.edge = e;
                if (!commit(before, null)) break;
                break;
            }
            case A_OVERLAY:
                if (arg == 9) game.setHeat(!game.heat);
                else view.mode = view.mode == arg ? MapArt.MODE_PLAIN : arg;
                break;
            case A_FIT: view.fit(); break;
            case A_READY: ready(false); break;
            case A_READY_ANYWAY:
                readyWarn = false;
                ready(true);
                break;
            case A_CANCEL:
                readyWarn = false;
                ability = -1;
                break;
            case A_REMOVE_SEL: removeSelected(); break;
            case A_LEVEL_UNIT: {
                int u = plan.unitOn(selB);
                if (u < 0) break;
                byte[] before = plan.toBytes();
                plan.uLevel.a[u]++;
                commit(before, Rules.UNIT_NAME[plan.uKind.a[u]] + " to level " + plan.uLevel.a[u]);
                break;
            }
            case A_SIDE_UP: {
                if (selWall < 0) break;
                byte[] before = plan.toBytes();
                int target = selWall;
                for (int w = 0; w < lay.wN; w++) if (sameSide(w, target)) plan.setLevel(lay.wPlot[w], lay.wLevel[w] + 1);
                commit(before, "Side to level " + (lay.wLevel[target] + 1));
                break;
            }
            case A_MODE: {
                int u = plan.unitOn(selB);
                if (u < 0) break;
                if (sim != null) {
                    String why = sim.command(Sim.C_MODE, u, 1 - sim.uMode[u], 0, 0, 0, 0);
                    if (why != null) game.toast(why);
                } else plan.uMode.a[u] = 1 - plan.uMode.a[u];
                break;
            }
            case A_HALL: {
                byte[] before = plan.toBytes();
                int k = plan.speakerHalls.indexOf(selB);
                if (arg == 1 && k < 0) plan.speakerHalls.add(selB);
                if (arg == 0 && k >= 0) plan.speakerHalls.removeAt(k);
                commit(before, null);
                break;
            }
            case A_SPEED:
                speed = arg;
                break;
            case A_ABILITY:
                ability = ability == arg ? -1 : arg;
                clearSel();
                break;
            case A_DETONATE: {
                String why = sim.command(Sim.C_DETONATE, -1, 0, 0, 0, 0, 0);
                game.toast(why != null ? why : "Charges set off");
                break;
            }
            case A_STANCE: {
                if (selGroup < 0) break;
                String why = sim.command(Sim.C_STANCE, selGroup, arg, 0, 0, 0, 0);
                if (why != null) game.toast(why);
                else game.toast(arg == 1 ? "Pursue: they hunt the zombies" : "Guard: they hold their ground");
                break;
            }
            case A_SORTIE_SEL: {
                int u = arg;
                String why = sim.command(Sim.C_ABILITY, Rules.AB_SORTIE, u, uX(u), uY(u), uX(u), uY(u));
                game.toast(why != null ? why : "Sortie: the riflemen go hunting");
                clearSel();
                break;
            }
            default:
                game.unhandled++;
        }
    }

    private float uX(int u) {
        return town.bCx[plan.uBld.a[u]];
    }

    private float uY(int u) {
        return town.bCy[plan.uBld.a[u]];
    }

    /** Ready: warnings first (a haven with no gate, few protected), then the battle. */
    void ready(boolean anyway) {
        // a plan the stage can't pay for (a retry with less money keeps the old plan) doesn't start
        String over = Sim.budgetProblem(sc, lay);
        if (over != null) {
            readyWarn = false;
            overBudgetAt = System.nanoTime();
            game.toast(over);
            game.audio.ui(Sfx.LOST, 0.5f, 1.3f);
            game.haptic(Game.H_WARN);
            return;
        }
        if (!anyway) {
            StringBuilder w = new StringBuilder();
            for (int h = 0; h < lay.hN; h++)
                if (lay.hGates[h] == 0) w.append("Haven ").append(h + 1).append(" has no gate: nobody outside can get in. ");
            float prot = lay.population == 0 ? 0 : lay.protectedPop / (float) lay.population;
            if (prot < Rules.PROTECTED_WARN) w.append("Only ").append(Math.round(prot * 100)).append("% of people start in a haven. ");
            if (spLeft() >= 2) w.append(spLeft()).append(" skill points unspent (they're lost). ");
            if (w.length() > 0) {
                readyWarnText = w.toString().trim();
                readyWarn = true;
                return;
            }
        }
        tool = -1;
        clearSel();
        loadoutOpen = false;
        sim = new Sim(town, sc, plan, pop);
        speed = 2;
        acc = 0;
        trayScroll = 0;
        view.mode = MapArt.MODE_PLAIN;
        game.audio.ui(Sfx.SIREN, 0.7f, 1);
        game.haptic(Game.H_WARN);
        game.toast("The outbreak has started");
        game.started(this);
    }

    private void removeSelected() {
        byte[] before = plan.toBytes();
        if (selB >= 0) {
            int u = plan.unitOn(selB);
            if (u >= 0) {
                int refund = lay.unitPrice[u];
                plan.removeUnit(u);
                commit(before, "Removed: " + Ui.money(refund) + " back");
            }
        } else if (selHaven >= 0 || (selWall >= 0 && lay.wHaven[selWall] >= 0)) {
            int h = selHaven >= 0 ? selHaven : lay.wHaven[selWall];
            removeHaven(h);
            commit(before, "Haven removed");
        } else if (selWall >= 0) {
            removeBarrierAt(lay.wPlot[selWall]);
            commit(before, "Barrier removed");
        }
        clearSel();
    }

    private void removeHaven(int h) {
        Layout.Raster r = Layout.raster(plan.havens.get(h), lay.PW, lay.PH);
        for (int q : r.walls) {
            int k = plan.gates.indexOf(q);
            if (k >= 0) plan.gates.removeAt(k);
            plan.setLevel(q, 1);
        }
        plan.havens.remove(h);
    }

    private void removeBarrierAt(int q) {
        for (int k = 0; k < plan.barriers.size(); k++) {
            int[] b = plan.barriers.get(k);
            for (int p : Layout.line(b[0], b[1], b[2], b[3], lay.PW, lay.PH))
                if (p == q) {
                    plan.barriers.remove(k);
                    return;
                }
        }
    }

    // ------------------------------------------------------------------ the map: taps and drags

    /** Does a one-finger drag on the map draw (rather than pan) now? */
    boolean wantsDrag() {
        if (menuOpen || loadoutOpen || readyWarn) return false;
        if (sim == null) {
            if (tool == T_HAVEN || tool == T_BARRIER || tool == T_LANE || tool == T_RALLY || tool == T_HAZ) return true;
            int u = selB >= 0 ? plan.unitOn(selB) : -1;
            return tool < 0 && u >= 0 && plan.uKind.a[u] == Rules.MARKSMAN;
        }
        if (ability == Rules.AB_BOMB) return true;
        int u = selB >= 0 ? plan.unitOn(selB) : -1;
        return ability < 0 && u >= 0 && sim.uKind[u] == Rules.MARKSMAN;
    }

    void dragStart(float sx, float sy) {
        drawing = true;
        float wx = view.wx(sx), wy = view.wy(sy);
        dragX0 = dragX1 = wx;
        dragY0 = dragY1 = wy;
        lassoN = 0;
        lassoAt = 0;
        lassoPoly = null;
        addLasso(wx, wy);
        if (tool == T_HAZ && sim == null) caltrop(wx, wy, true);
    }

    void dragMove(float sx, float sy) {
        if (!drawing) return;
        float wx = view.wx(sx), wy = view.wy(sy);
        dragX1 = wx;
        dragY1 = wy;
        if (tool == T_HAVEN) addLasso(wx, wy);
        if (tool == T_HAZ && sim == null) caltrop(wx, wy, false);
        int u = selB >= 0 ? plan.unitOn(selB) : -1;
        if (u >= 0 && tool < 0 && ability < 0 && plan.uKind.a[u] == Rules.MARKSMAN) aim(u, wx, wy, false);
    }

    void dragEnd(float sx, float sy) {
        if (!drawing) return;
        drawing = false;
        float wx = view.wx(sx), wy = view.wy(sy);
        dragX1 = wx;
        dragY1 = wy;
        if (sim != null) {
            if (ability == Rules.AB_BOMB) useAbility(dragX0, dragY0, dragX1, dragY1, -1);
            int u = selB >= 0 ? plan.unitOn(selB) : -1;
            if (u >= 0 && ability < 0 && sim.uKind[u] == Rules.MARKSMAN) aim(u, wx, wy, true);
            return;
        }
        switch (tool) {
            case T_HAVEN: finishLasso(); break;
            case T_BARRIER: addBarrier(); break;
            case T_LANE: addLane(); break;
            case T_RALLY: addRally(); break;
            case T_HAZ: caltropEnd(); break;
            default: {
                int u = selB >= 0 ? plan.unitOn(selB) : -1;
                if (u >= 0) aim(u, wx, wy, true);
            }
        }
    }

    /** A drag given up (a second finger landed: it's a pinch): nothing it drew is kept, nothing of it stays on screen. */
    void cancelDrag() {
        if (drawing && tool == T_HAZ && sim == null && caltropBefore != null) plan = Plan.fromBytes(caltropBefore);
        drawing = false;
        lassoN = 0;
        lassoAt = 0;
        lassoPoly = null;
    }

    private void addLasso(float wx, float wy) {
        if (lassoN > 0) {
            float dx = wx - lasso[lassoN * 2 - 2], dy = wy - lasso[lassoN * 2 - 1];
            if (dx * dx + dy * dy < 16) return;
        }
        if (lassoN * 2 + 2 > lasso.length) lasso = java.util.Arrays.copyOf(lasso, lasso.length * 2);
        lasso[lassoN * 2] = wx;
        lasso[lassoN * 2 + 1] = wy;
        lassoN++;
        if (tool == T_HAVEN && sim == null && lassoN >= lassoAt + 3) previewLasso();
    }

    /** The haven the lasso drawn so far would make: its clean outline, what it costs, why not (null if it can). */
    int[] lassoPoly;
    String lassoWhy, lassoCostText;
    private int lassoAt;

    private void previewLasso() {
        lassoAt = lassoN;
        lassoPoly = snapLassoNow();
        lassoCostText = null;
        if (lassoPoly == null) {
            lassoWhy = "Draw a bigger haven";
            return;
        }
        lassoWhy = lay.canAddHaven(lassoPoly);
        int cost = Layout.raster(lassoPoly, lay.PW, lay.PH).walls.length * Rules.WALL_COST
                + Rules.havensCost(lay.hN + 1, plan.edge) - Rules.havensCost(lay.hN, plan.edge);
        lassoCostText = Ui.money(cost) + (cost > moneyLeft() ? ": not enough money" : "");
    }

    /** The lasso as a clean outline, its sides turned to the streets round it. */
    private int[] snapLassoNow() {
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (int k = 0; k < lassoN; k++) {
            x0 = Math.min(x0, lasso[k * 2]);
            x1 = Math.max(x1, lasso[k * 2]);
            y0 = Math.min(y0, lasso[k * 2 + 1]);
            y1 = Math.max(y1, lasso[k * 2 + 1]);
        }
        float street = Layout.streetAngle(town, x0 - 60, y0 - 60, x1 + 60, y1 + 60);
        return Layout.snapLasso(lasso, lassoN, lay.PW, lay.PH, street);
    }

    private void finishLasso() {
        int[] poly = snapLassoNow();
        lassoPoly = null;
        lassoAt = 0;
        String why = lay.canAddHaven(poly);
        if (why != null) {
            game.toast(why);
            return;
        }
        byte[] before = plan.toBytes();
        plan.havens.add(poly);
        if (commit(before, null)) {
            int h = plan.havens.size() - 1;
            game.toast("Haven " + (h + 1) + ": " + lay.hWalls[h] + " plots of wall. Now add gates.");
            if (lay.hN == 1 && tab == 0) tool = T_GATE;
        }
    }

    private void addBarrier() {
        int x0 = (int) (dragX0 / Rules.PLOT), y0 = (int) (dragY0 / Rules.PLOT), x1 = (int) (dragX1 / Rules.PLOT), y1 = (int) (dragY1 / Rules.PLOT);
        if (Math.abs(x1 - x0) + Math.abs(y1 - y0) < 1) {
            game.toast("Drag a little farther for a barrier");
            return;
        }
        byte[] before = plan.toBytes();
        plan.barriers.add(new int[]{clampP(x0, lay.PW), clampP(y0, lay.PH), clampP(x1, lay.PW), clampP(y1, lay.PH)});
        commit(before, "Barrier: " + (Layout.line(x0, y0, x1, y1, lay.PW, lay.PH).length) + " plots");
    }

    private static int clampP(int v, int n) {
        return Math.max(0, Math.min(n - 1, v));
    }

    private void addLane() {
        float dx = dragX1 - dragX0, dy = dragY1 - dragY0, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 40) {
            game.toast("Drag a longer lane (40 m at least)");
            return;
        }
        byte[] before = plan.toBytes();
        plan.lanes.add(new float[]{dragX0, dragY0, dragX1, dragY1, laneWidth});
        commit(before, "Lane: " + Math.round(len) + " m, " + Ui.money(Rules.laneCost(len, laneWidth)));
    }

    private void addRally() {
        float r = rallyRadius();
        byte[] before = plan.toBytes();
        plan.rallies.add(new float[]{dragX0, dragY0, r});
        commit(before, "Rally point: " + Math.round(r) + " m, " + Ui.money(Rules.rallyCost(r)));
    }

    private byte[] caltropBefore;
    private int caltropsLaid;

    private void caltrop(float wx, float wy, boolean first) {
        if (first) {
            caltropBefore = plan.toBytes();
            caltropsLaid = 0;
        }
        if (wx < 0 || wy < 0 || wx >= town.sizeM() || wy >= town.sizeM()) return;
        int c = town.cellAt(wx, wy);
        byte k = town.cell[c];
        if ((k != Town.ROAD && k != Town.PATH) || plan.hazardAt(c) >= 0 || lay.wallAt[lay.plotOfCell(c)] != 0) return;
        if (moneyLeft() - caltropsLaid < Rules.HAZARD_COST[Rules.CALTROPS]) return;
        plan.hKind.add(Rules.CALTROPS);
        plan.hCell.add(c);
        caltropsLaid++;
    }

    private void caltropEnd() {
        if (caltropsLaid == 0) {
            plan = Plan.fromBytes(caltropBefore);
            game.toast(moneyLeft() < 1 ? "Not enough money" : "Drag along a street");
            return;
        }
        Plan made = plan;
        plan = Plan.fromBytes(caltropBefore);
        byte[] before = plan.toBytes();
        plan = made;
        commit(before, "Caltrops: " + caltropsLaid + " cells");
    }

    private void aim(int u, float wx, float wy, boolean done) {
        int b = plan.uBld.a[u];
        float dx = wx - town.bCx[b], dy = wy - town.bCy[b];
        if (dx * dx + dy * dy < 4) return;
        int deg = Math.round((float) Math.toDegrees(Math.atan2(dy, dx)));
        if (deg < 0) deg += 360;
        if (sim == null) plan.uAim.a[u] = deg;
        else if (done) {
            String why = sim.command(Sim.C_AIM, u, deg, 0, 0, 0, 0);
            if (why != null) game.toast(why);
        }
    }

    /** A tap on the map (not a drag). */
    void tapMap(float sx, float sy) {
        if (menuOpen || loadoutOpen || readyWarn) return;
        float wx = view.wx(sx), wy = view.wy(sy);
        if (wx < 0 || wy < 0 || wx >= town.sizeM() || wy >= town.sizeM()) {
            clearSel();
            return;
        }
        if (sim != null) {
            tapBattle(wx, wy);
            return;
        }
        if (tool < 0) {
            select(wx, wy);
            return;
        }
        switch (tool) {
            case T_HAVEN: game.toast("Drag a loop with your finger round the area"); return;
            case T_BARRIER: game.toast("Drag a line for the barrier"); return;
            case T_LANE: game.toast("Drag from start to end for a lane"); return;
            case T_RALLY: game.toast("Drag out from the middle for a rally point"); return;
            case T_GATE: tapGate(wx, wy); return;
            case T_LEVEL: tapLevel(wx, wy); return;
            case T_REMOVE: tapRemove(wx, wy); return;
            default:
        }
        if (tool >= T_UNIT && tool < T_HAZ) {
            placeUnit(tool - T_UNIT, wx, wy);
            return;
        }
        if (tool >= T_HAZ && tool < T_LANE) placeHazard(tool - T_HAZ, wx, wy);
    }

    /** The barricade plot nearest a point (within 14 m), or -1. */
    private int wallNear(float wx, float wy) {
        int best = -1;
        float bd = 14 * 14;
        int qx = (int) (wx / Rules.PLOT), qy = (int) (wy / Rules.PLOT);
        for (int dy = -2; dy <= 2; dy++)
            for (int dx = -2; dx <= 2; dx++) {
                int x = qx + dx, y = qy + dy;
                if (x < 0 || y < 0 || x >= lay.PW || y >= lay.PH) continue;
                int w = lay.wallAt[y * lay.PW + x] - 1;
                if (w < 0) continue;
                float cx = (x + 0.5f) * Rules.PLOT - wx, cy = (y + 0.5f) * Rules.PLOT - wy, d2 = cx * cx + cy * cy;
                if (d2 < bd) {
                    bd = d2;
                    best = w;
                }
            }
        return best;
    }

    private void tapGate(float wx, float wy) {
        int w = wallNear(wx, wy);
        if (w < 0 || lay.wHaven[w] < 0) {
            game.toast(w < 0 ? "Tap on a haven's wall" : "Gates go in havens' walls, not barriers");
            return;
        }
        if (lay.wUnder[w]) {
            game.toast("That wall runs through a building: no way through there");
            return;
        }
        byte[] before = plan.toBytes();
        int q = lay.wPlot[w], k = plan.gates.indexOf(q);
        // the second plot of a gate on a corner or a 45 degree side belongs to the gate placed beside it
        if (k < 0 && lay.wGate[w] && lay.wGateOf[w] >= 0) k = plan.gates.indexOf(lay.wGateOf[w]);
        if (k >= 0) {
            plan.gates.removeAt(k);
            commit(before, "Gate removed");
            return;
        }
        String why = lay.gateProblem(q);
        if (why != null) {
            game.toast(why);
            return;
        }
        plan.gates.add(q);
        commit(before, lay.gateOpening(q).length > 1 ? "Gate added to haven " + (lay.wHaven[w] + 1) + " (two plots wide on this side)"
                : "Gate added to haven " + (lay.wHaven[w] + 1));
    }

    private void tapLevel(float wx, float wy) {
        int w = wallNear(wx, wy);
        if (w < 0) {
            game.toast("Tap on a wall to make its side stronger");
            return;
        }
        if (lay.wLevel[w] >= Rules.WALL_LEVELS) {
            game.toast("That side is as strong as it gets");
            return;
        }
        byte[] before = plan.toBytes();
        for (int k = 0; k < lay.wN; k++) if (sameSide(k, w)) plan.setLevel(lay.wPlot[k], lay.wLevel[k] + 1);
        commit(before, "Side to level " + (lay.wLevel[w] + 1) + ": " + Rules.wallMaxHp(lay.wLevel[w] + 1) + " HP a plot");
    }

    private void placeUnit(int kind, float wx, float wy) {
        int b = town.buildingAt(wx, wy);
        if (b < 0 || town.bCellN[b] < 2) {
            game.toast("Units go on buildings: tap a rooftop");
            return;
        }
        int u = plan.unitOn(b);
        if (u >= 0) {
            selB = b;
            tool = -1;
            return;
        }
        byte[] before = plan.toBytes();
        int aim = 0;
        if (kind == Rules.MARKSMAN) {
            // face the middle of town at first
            float dx = town.sizeM() / 2 - town.bCx[b], dy = town.sizeM() / 2 - town.bCy[b];
            aim = Math.round((float) Math.toDegrees(Math.atan2(dy, dx)));
            if (aim < 0) aim += 360;
        }
        plan.addUnit(b, kind, aim);
        if (commit(before, null)) {
            int k = plan.unitOn(b);
            game.toast(Rules.UNIT_NAME[kind] + ": " + Ui.money(lay.unitPrice[k]) + (lay.bSupply[b] < 0 ? " (outside a haven: 20% more, 3 reloads)" : ""));
            if (kind == Rules.MARKSMAN) {
                selB = b;
                tool = -1;
            }
        }
    }

    private void placeHazard(int kind, float wx, float wy) {
        int c = town.cellAt(wx, wy);
        byte k = town.cell[c];
        if (k != Town.ROAD && k != Town.PATH) {
            game.toast("Hazards go on streets");
            return;
        }
        if (plan.hazardAt(c) >= 0) {
            game.toast("Something's there already");
            return;
        }
        byte[] before = plan.toBytes();
        plan.hKind.add(kind);
        plan.hCell.add(c);
        commit(before, Rules.HAZARD_NAME[kind] + ": " + Ui.money(Rules.HAZARD_COST[kind]));
    }

    private void tapRemove(float wx, float wy) {
        byte[] before = plan.toBytes();
        int b = town.buildingAt(wx, wy);
        if (b >= 0 && plan.unitOn(b) >= 0) {
            int u = plan.unitOn(b);
            int refund = lay.unitPrice[u];
            plan.removeUnit(u);
            commit(before, "Removed: " + Ui.money(refund) + " back");
            return;
        }
        int c = town.cellAt(wx, wy);
        for (int r = 0; r <= 2; r++)
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++) {
                    int cx = c % town.W + dx, cy = c / town.W + dy;
                    if (cx < 0 || cy < 0 || cx >= town.W || cy >= town.H) continue;
                    int h = plan.hazardAt(cy * town.W + cx);
                    if (h >= 0) {
                        int kind = plan.hKind.a[h];
                        plan.removeHazard(h);
                        commit(before, Rules.HAZARD_NAME[kind] + " removed");
                        return;
                    }
                }
        for (int k = plan.lanes.size() - 1; k >= 0; k--) {
            float[] l = plan.lanes.get(k);
            if (nearSegment(wx, wy, l, l[4] / 2 + 6)) {
                plan.lanes.remove(k);
                commit(before, "Lane removed");
                return;
            }
        }
        for (int k = plan.rallies.size() - 1; k >= 0; k--) {
            float[] r = plan.rallies.get(k);
            float dx = wx - r[0], dy = wy - r[1];
            if (dx * dx + dy * dy <= r[2] * r[2]) {
                plan.rallies.remove(k);
                commit(before, "Rally point removed");
                return;
            }
        }
        int w = wallNear(wx, wy);
        if (w >= 0) {
            int q = lay.wPlot[w];
            if (!plan.isGate(q) && lay.wGate[w] && lay.wGateOf[w] >= 0) q = lay.wGateOf[w];
            if (plan.isGate(q)) {
                plan.gates.removeAt(plan.gates.indexOf(q));
                commit(before, "Gate removed");
            } else if (lay.wHaven[w] >= 0) {
                removeHaven(lay.wHaven[w]);
                commit(before, "Haven removed");
            } else {
                removeBarrierAt(q);
                commit(before, "Barrier removed");
            }
            return;
        }
        int q = lay.plotAt(wx, wy);
        if (lay.havenAt[q] > 0) {
            removeHaven(lay.havenAt[q] - 1);
            commit(before, "Haven removed");
            return;
        }
        game.toast("Nothing of yours there");
    }

    private static boolean nearSegment(float px, float py, float[] l, float r) {
        float dx = l[2] - l[0], dy = l[3] - l[1], len2 = dx * dx + dy * dy;
        float t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - l[0]) * dx + (py - l[1]) * dy) / len2));
        float qx = l[0] + dx * t - px, qy = l[1] + dy * t - py;
        return qx * qx + qy * qy <= r * r;
    }

    /** Planning, no tool: look at a building, a wall or a haven. */
    private void select(float wx, float wy) {
        clearSel();
        int b = town.buildingAt(wx, wy);
        if (b >= 0 && (plan.unitOn(b) >= 0 || town.bClass[b] != 0)) {
            selB = b;
            return;
        }
        int w = wallNear(wx, wy);
        if (w >= 0) {
            selWall = w;
            return;
        }
        int q = lay.plotAt(wx, wy);
        if (lay.havenAt[q] > 0) {
            selHaven = lay.havenAt[q] - 1;
            return;
        }
        if (b >= 0) selB = b;
    }

    private void tapBattle(float wx, float wy) {
        if (ability >= 0) {
            int arg = -1;
            if (ability == Rules.AB_SORTIE) {
                int b = town.buildingAt(wx, wy);
                arg = b >= 0 ? plan.unitOn(b) : -1;
            } else if (ability == Rules.AB_DEMOLISH) arg = town.buildingAt(wx, wy);
            useAbility(wx, wy, wx, wy, arg);
            return;
        }
        clearSel();
        int b = town.buildingAt(wx, wy);
        if (b >= 0 && plan.unitOn(b) >= 0 && !sim.uGone[plan.unitOn(b)]) {
            selB = b;
            return;
        }
        // a precinct: its officers
        for (int p = 0; p < sim.PC; p++)
            if (sim.pcB[p] == b) {
                selGroup = sim.pcGroup[p];
                return;
            }
        // officers close by: their group
        int best = -1;
        float bd = Math.max(12, 18 / view.zoom);
        bd *= bd;
        for (int i = 0; i < sim.n; i++) {
            if (sim.kind[i] != Sim.K_OFFICER) continue;
            float d2 = Sim.d2(sim.x[i], sim.y[i], wx, wy);
            if (d2 < bd) {
                bd = d2;
                best = i;
            }
        }
        if (best >= 0) selGroup = sim.grp[best];
    }

    private void useAbility(float x0, float y0, float x1, float y1, int arg) {
        int a = ability;
        String why = sim.command(Sim.C_ABILITY, a, arg, x0, y0, x1, y1);
        if (why != null) {
            game.toast(why);
            return;
        }
        game.audio.ui(Sfx.RADIO, 0.7f, 1);
        game.haptic(Game.H_PLACE);
        game.toast(Rules.AB_NAME[a] + (Rules.AB_DELAY[a] > 0 ? ": on the way" : ""));
        ability = -1;
    }

    /** The sideways tray (tools or abilities) dragged by a finger. */
    void trayDrag(float dx) {
        trayScroll -= dx;
    }

    boolean back() {
        if (readyWarn) {
            readyWarn = false;
            return true;
        }
        if (loadoutOpen) {
            loadoutOpen = false;
            return true;
        }
        if (menuOpen) {
            menuOpen = false;
            confirmGiveUp = false;
            return true;
        }
        if (tool >= 0 || ability >= 0 || selB >= 0 || selGroup >= 0 || selHaven >= 0 || selWall >= 0) {
            tool = -1;
            ability = -1;
            clearSel();
            return true;
        }
        menuOpen = true;
        menuAt = time;
        return true;
    }
}
