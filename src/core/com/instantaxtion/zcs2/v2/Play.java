package com.instantaxtion.zcs2.v2;

/**
 * One game on screen: the planning phase (budget, placing things, patient zero, Start), then the live phase (time
 * controls, the alarm, roadblocks and squads, sending squads, the pause menu), until the outbreak ends.
 */
final class Play {
    // actions (Ui ids)
    static final int A_MENU = 100, A_TOOL = 101, A_START = 102, A_UNDO = 103, A_REMOVE = 104, A_KEEP = 105, A_SPEED = 106,
            A_ALARM = 107, A_DONE = 108, A_RESUME = 109, A_RESTART = 110, A_END = 111, A_SAVE_QUIT = 112, A_HELP = 113,
            A_FIT = 114, A_CONFIRM_END = 115, A_CANCEL_END = 116;
    static final int TOOL_PZ = 4;

    final Game game;
    final Scenario sc;
    final Town town;
    final MapView view;
    final Plan plan;
    Sim sim;

    int tool = -1;
    /** The plan item tapped (planning), or -1. */
    int selItem = -1;
    /** The squad tapped (live), or -1. */
    int selSquad = -1;
    int speed = 1;
    boolean menuOpen, confirmEnd;
    float acc;
    /** Seconds since the game was shown (for the pulsing marks). */
    float time;
    /** The patient zero shown while planning (a fixed one from the mission, or the player's pick). */
    float pzX = -1, pzY = -1;
    private boolean fitted;

    Play(Game game, Scenario sc, Town town, Plan plan, Sim sim) {
        this.game = game;
        this.sc = sc;
        this.town = town;
        this.plan = plan;
        this.sim = sim;
        this.view = new MapView(town, game.pf);
        view.warm();
        if (sc.pzFixed) {
            if (sc.pzX < 0) {
                float[] p = Sim.defaultPatientZero(town, sc.seed);
                pzX = p[0];
                pzY = p[1];
            } else {
                pzX = sc.pzX;
                pzY = sc.pzY;
            }
        } else if (!sc.pzHidden) {
            pzX = plan.pzX;
            pzY = plan.pzY;
        }
        if (sim != null) speed = 0; // a game picked up again starts paused
    }

    boolean live() {
        return sim != null;
    }

    // ------------------------------------------------------------------ the clock

    void update(float dt) {
        time += dt;
        if (sim == null || menuOpen || speed == 0) return;
        acc += dt * Sim.TICKS_PER_SECOND * speed;
        int steps = 0;
        while (acc >= 1 && steps < 8) {
            sim.step();
            acc -= 1;
            steps++;
            if (sim.outcome != Sim.RUNNING) break;
        }
        if (acc > 1) acc = 1; // too slow to keep up: let the game run slower rather than stutter
        news();
        if (sim.outcome != Sim.RUNNING) game.debrief(this);
    }

    float alpha() {
        return sim == null || speed == 0 || menuOpen ? 1 : Math.min(1, acc);
    }

    /** What happened in the last steps, as toasts. */
    private void news() {
        for (int k = 0; k + 1 < sim.eventsN; k += 2) {
            int e = sim.events[k], a = sim.events[k + 1];
            switch (e) {
                case Sim.E_ZONE_FULL: game.toast("Safe zone " + (a + 1) + " is full"); break;
                case Sim.E_ZONE_BREACHED: game.toast("Zombies are in safe zone " + (a + 1) + "!"); game.buzz(60); break;
                case Sim.E_ZONE_REOPENED: game.toast("Safe zone " + (a + 1) + " is clear again"); break;
                case Sim.E_ROADBLOCK_DOWN: game.toast("A roadblock has fallen"); break;
                case Sim.E_SQUAD_LOST:
                    game.toast((sim.squadKind[a] == Sim.ARMY ? "Army" : "Police") + " squad " + (a + 1) + " is lost");
                    game.buzz(80);
                    if (selSquad == a) selSquad = -1;
                    break;
                case Sim.E_BREACH:
                    if (sim.breaches == 1) game.toast("An infected person got out of town");
                    else if (sim.breaches == sc.breachesAllowed + 1) game.toast("Too many breaches: the infection is spreading beyond town");
                    break;
                default:
            }
        }
        sim.eventsN = 0;
    }

    // ------------------------------------------------------------------ drawing

    void draw(Ui ui, Gfx g) {
        float d = ui.d;
        view.vw = ui.w;
        view.vh = ui.h;
        view.padTop = 84 * d;
        view.padBottom = (live() ? 150 : 238) * d;
        if (!fitted) {
            view.fit();
            fitted = true;
        }
        view.clamp();
        view.drawMap(g, 6);
        drawExits(g, d);
        view.drawLabels(g, d);
        if (sim == null) drawPlan(g, d);
        else {
            drawLive(g, d);
            view.drawEffects(g, sim, alpha(), d);
            view.drawAgents(g, sim, alpha(), d);
            drawSquadBadges(g, d);
        }
        drawCredit(ui, g, d);
        drawTopBar(ui, g, d);
        if (sim == null) drawPlanSheet(ui, g, d);
        else drawLiveSheet(ui, g, d);
        if (menuOpen) drawMenu(ui, g, d);
    }

    private final float[] exitSX = new float[256], exitSY = new float[256];

    private void drawExits(Gfx g, float d) {
        float r = 9 * d;
        int drawn = 0;
        for (Town.Exit e : town.exits) {
            float x = view.sx(e.x), y = view.sy(e.y);
            if (x < -r || y < -r || x > view.vw + r || y > view.vh + r) continue;
            // close together on screen (zoomed out): one mark stands for them
            boolean near = false;
            for (int k = 0; k < drawn && !near; k++) near = Math.abs(exitSX[k] - x) < r * 2.4f && Math.abs(exitSY[k] - y) < r * 2.4f;
            if (near) continue;
            if (drawn < exitSX.length) {
                exitSX[drawn] = x;
                exitSY[drawn++] = y;
            }
            g.color(0xFFFFFFFF);
            g.fillCircle(x, y, r + 2 * d);
            g.color(Ui.GREEN);
            g.fillCircle(x, y, r);
            // an arrow pointing out of town
            float ax = e.edge == 1 ? 1 : e.edge == 3 ? -1 : 0, ay = e.edge == 0 ? -1 : e.edge == 2 ? 1 : 0;
            float s = r * 0.55f;
            float[] tri = {x + ax * s, y + ay * s, x - ax * s * 0.6f - ay * s * 0.8f, y - ay * s * 0.6f + ax * s * 0.8f,
                    x - ax * s * 0.6f + ay * s * 0.8f, y - ay * s * 0.6f - ax * s * 0.8f};
            g.color(0xFFFFFFFF);
            g.fillPoly(tri, 3);
        }
    }

    private void drawZone(Gfx g, float d, float zx, float zy, int status, String label) {
        float x = view.sx(zx), y = view.sy(zy), r = Math.max(14 * d, Sim.ZONE_RADIUS * view.zoom);
        int c = status == Sim.ZONE_BREACHED ? Ui.ACCENT : status == Sim.ZONE_FULL ? Ui.BLUE : Ui.GREEN;
        g.color(Ui.alpha(c, 0.22f));
        g.fillCircle(x, y, r);
        g.color(c);
        g.strokeCircle(x, y, r, 2.5f * d);
        // a little house
        float s = 6 * d;
        g.color(c);
        g.fillRect(x - s, y - s * 0.2f, s * 2, s * 1.3f);
        g.fillPoly(new float[]{x - s * 1.4f, y - s * 0.1f, x, y - s * 1.4f, x + s * 1.4f, y - s * 0.1f}, 3);
        if (label != null) {
            float ts = 12 * d, tw = g.textWidth(label, ts, true);
            g.color(0xEEFFFFFF);
            g.fillRoundRect(x - tw / 2 - 5 * d, y + r + 3 * d, tw + 10 * d, ts + 7 * d, 6 * d);
            g.color(c);
            g.text(label, x, y + r + 3 * d + ts + 1 * d, ts, Gfx.ALIGN_CENTER, true);
        }
    }

    private void drawRoadblock(Gfx g, float d, float bx, float by, float hpShare) {
        float x = view.sx(bx), y = view.sy(by);
        float r = Math.max(8 * d, Sim.ROADBLOCK_RADIUS * view.zoom);
        g.color(0xFFFFFFFF);
        g.fillRoundRect(x - r - 2 * d, y - r * 0.45f - 2 * d, r * 2 + 4 * d, r * 0.9f + 4 * d, 4 * d);
        g.color(0xFFF28C28);
        g.fillRoundRect(x - r, y - r * 0.45f, r * 2, r * 0.9f, 3 * d);
        g.color(0xFFFFFFFF);
        for (int k = -1; k <= 1; k++) {
            float sx = x + k * r * 0.6f;
            g.line(sx - r * 0.2f, y + r * 0.35f, sx + r * 0.2f, y - r * 0.35f, Math.max(1.5f, r * 0.16f));
        }
        if (hpShare < 1) {
            float bw = r * 2;
            g.color(0xAA000000);
            g.fillRect(x - r, y + r * 0.55f, bw, 3 * d);
            g.color(hpShare > 0.5f ? Ui.GREEN : hpShare > 0.25f ? Ui.AMBER : Ui.ACCENT);
            g.fillRect(x - r, y + r * 0.55f, bw * hpShare, 3 * d);
        }
    }

    private void drawSquadMark(Gfx g, float d, float wx, float wy, boolean army, String label, boolean selected) {
        float x = view.sx(wx), y = view.sy(wy), r = 12 * d;
        if (selected) {
            float rr = r + 8 * d + 2 * d * (float) Math.sin(time * 6);
            g.color(0xFFFFFFFF);
            g.strokeCircle(x, y, rr, 5 * d);
            g.color(Ui.PANEL_SEL);
            g.strokeCircle(x, y, rr, 2.5f * d);
        }
        g.color(0xFFFFFFFF);
        g.fillRoundRect(x - r - 2 * d, y - r - 2 * d, r * 2 + 4 * d, r * 2 + 4 * d, 7 * d);
        g.color(army ? MapView.C_ARMY : MapView.C_POLICE);
        g.fillRoundRect(x - r, y - r, r * 2, r * 2, 6 * d);
        g.color(0xFFFFFFFF);
        g.text(label, x, y + 5 * d, 14 * d, Gfx.ALIGN_CENTER, true);
    }

    private void drawPz(Gfx g, float d) {
        if (pzX < 0) return;
        float x = view.sx(pzX), y = view.sy(pzY);
        float pulse = 0.5f + 0.5f * (float) Math.sin(time * 4);
        g.color(Ui.alpha(Ui.ACCENT, 0.15f));
        g.fillCircle(x, y, Plan.PZ_CLEAR * view.zoom);
        g.color(Ui.alpha(Ui.ACCENT, 0.5f));
        g.strokeCircle(x, y, Plan.PZ_CLEAR * view.zoom, 1.5f * d);
        g.color(Ui.alpha(Ui.ACCENT, 0.35f + 0.3f * pulse));
        g.fillCircle(x, y, (14 + 5 * pulse) * d);
        g.color(Ui.ACCENT);
        g.fillCircle(x, y, 9 * d);
        g.color(0xFFFFFFFF);
        g.fillRect(x - 1.5f * d, y - 5 * d, 3 * d, 6 * d);
        g.fillCircle(x, y + 3.5f * d, 1.6f * d);
        String s = "Patient zero";
        float ts = 12 * d, tw = g.textWidth(s, ts, true);
        g.color(0xEEFFFFFF);
        g.fillRoundRect(x - tw / 2 - 5 * d, y + 18 * d, tw + 10 * d, ts + 7 * d, 6 * d);
        g.color(Ui.ACCENT);
        g.text(s, x, y + 18 * d + ts + 1 * d, ts, Gfx.ALIGN_CENTER, true);
    }

    private void drawPlan(Gfx g, float d) {
        drawPz(g, d);
        int zone = 0, squad = 0;
        for (int k = 0; k < plan.items.size(); k++) {
            Plan.Item it = plan.items.get(k);
            if (it.kind == Plan.ZONE) drawZone(g, d, it.x, it.y, Sim.ZONE_OPEN, "Safe zone " + (++zone));
        }
        for (Plan.Item it : plan.items) if (it.kind == Plan.ROADBLOCK) drawRoadblock(g, d, it.x, it.y, 1);
        for (int k = 0; k < plan.items.size(); k++) {
            Plan.Item it = plan.items.get(k);
            if (it.kind == Plan.POLICE || it.kind == Plan.ARMY) {
                squad++;
                drawSquadMark(g, d, it.x, it.y, it.kind == Plan.ARMY, Integer.toString(squad), k == selItem);
            } else if (k == selItem) {
                g.color(0xFFFFFFFF);
                g.strokeCircle(view.sx(it.x), view.sy(it.y), 22 * d + 2 * d * (float) Math.sin(time * 6), 3 * d);
            }
        }
    }

    private void drawLive(Gfx g, float d) {
        for (int z = 0; z < sim.zones; z++)
            drawZone(g, d, sim.zoneX[z], sim.zoneY[z], sim.zoneStatus[z], sim.zoneCount[z] + "/" + Sim.ZONE_CAPACITY);
        for (int r = 0; r < sim.roadblocks; r++)
            if (sim.rbHp[r] > 0) drawRoadblock(g, d, sim.rbX[r], sim.rbY[r], sim.rbHp[r] / (float) Sim.ROADBLOCK_HP);
    }

    private void drawSquadBadges(Gfx g, float d) {
        for (int s = 0; s < sim.squads; s++) {
            if (sim.squadAlive[s] == 0) continue;
            boolean sel = s == selSquad;
            if (sim.squadMoving[s] || sel) {
                // a flag where they're going
                float x = view.sx(sim.squadX[s]), y = view.sy(sim.squadY[s]);
                g.color(sim.squadKind[s] == Sim.ARMY ? MapView.C_ARMY : MapView.C_POLICE);
                g.line(x, y, x, y - 22 * d, 2.5f * d);
                g.fillPoly(new float[]{x, y - 22 * d, x + 13 * d, y - 17 * d, x, y - 12 * d}, 3);
                g.fillCircle(x, y, 3 * d);
            }
            // the badge sits over the squad (their middle)
            float mx = 0, my = 0;
            int m = 0;
            for (int i = 0; i < sim.n; i++)
                if (sim.squadOf[i] == s && (sim.kind[i] == Sim.POLICE || sim.kind[i] == Sim.ARMY)) {
                    mx += sim.x[i];
                    my += sim.y[i];
                    m++;
                }
            if (m == 0) continue;
            mx /= m;
            my /= m;
            float lift = 22 * d / view.zoom;
            drawSquadMark(g, d, mx, my - lift, sim.squadKind[s] == Sim.ARMY, Integer.toString(s + 1), sel);
        }
    }

    private void drawCredit(Ui ui, Gfx g, float d) {
        if (town.attribution.length() == 0) return;
        float ts = 10 * d;
        String s = town.attribution;
        float tw = g.textWidth(s, ts, false), y = ui.h - view.padBottom - 8 * d;
        g.color(0xB3FFFFFF);
        g.fillRoundRect(6 * d, y - ts - 3 * d, tw + 10 * d, ts + 7 * d, 4 * d);
        g.color(0xFF4A5260);
        g.text(s, 11 * d, y, ts, Gfx.ALIGN_LEFT, false);
    }

    // ------------------------------------------------------------------ the bars

    static String clock(float seconds) {
        int t = Sim.START_CLOCK + (int) seconds;
        int h = (t / 3600) % 24, m = (t / 60) % 60;
        return (h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m;
    }

    private void drawTopBar(Ui ui, Gfx g, float d) {
        float bh = 84 * d;
        g.color(0xFFFFFFFF);
        g.fillRect(0, 0, ui.w, bh);
        g.color(Ui.PANEL_LINE);
        g.fillRect(0, bh - 1, ui.w, 1);
        ui.iconButton(30 * d, 28 * d, 19 * d, 0, true, A_MENU, 0);
        float x = 60 * d;
        if (sim == null) {
            ui.text("Planning", x, 26 * d, 18, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            ui.text(sc.title, x, 44 * d, 12, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        } else {
            ui.text(clock(sim.seconds()), x, 27 * d, 20, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            int left = Math.max(0, sc.timeLimit - (int) sim.seconds());
            String sub = speed == 0 ? "Paused" : speed + "x";
            ui.text(sub + "  ·  " + (left / 60) + " min left", x, 44 * d, 12, speed == 0 ? Ui.ACCENT : Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        }
        int budget = sim == null ? sc.budget - plan.spent() : sim.budget;
        ui.text(Ui.money(budget), ui.w - 14 * d, 27 * d, 18, Ui.PANEL_TEXT, Gfx.ALIGN_RIGHT, true);
        ui.text(sim == null ? "budget left" : "to spend", ui.w - 14 * d, 44 * d, 12, Ui.PANEL_MUTED, Gfx.ALIGN_RIGHT, false);
        // the counts
        float y = 70 * d;
        String a, b, c;
        if (sim == null) {
            a = Ui.thousands(sc.population) + " people";
            b = town.exits.size() + " exits";
            c = sc.pzCount + " infected";
        } else {
            a = Ui.thousands(sim.civs) + " in town";
            b = Ui.thousands(sim.evacuated + sim.sheltered()) + " saved";
            c = Ui.thousands(sim.zombies) + " zombies";
        }
        float cw = (ui.w - 24 * d) / 3;
        chip(ui, g, 12 * d, y, cw, MapView.C_CIV, a);
        chip(ui, g, 12 * d + cw, y, cw, Ui.GREEN, b);
        chip(ui, g, 12 * d + cw * 2, y, cw, MapView.C_ZOMBIE, c);
        if (game.showFps) ui.text(Math.round(game.fps) + " fps", ui.w - 14 * d, bh + 16 * d, 11, 0xFF1C2330, Gfx.ALIGN_RIGHT, true);
    }

    private void chip(Ui ui, Gfx g, float x, float y, float w, int color, String s) {
        float d = ui.d;
        float tw = ui.tw(s, 13, true);
        float x0 = x + (w - tw - 14 * d) / 2;
        g.color(color);
        g.fillCircle(x0 + 5 * d, y - 4.5f * d, 4.5f * d);
        ui.text(s, x0 + 14 * d, y, 13, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
    }

    private float sheet(Ui ui, Gfx g, float h) {
        float d = ui.d, y = ui.h - h;
        g.color(0xFFFFFFFF);
        g.fillRoundRect(0, y, ui.w, h + 20 * d, 18 * d);
        g.color(Ui.PANEL_LINE);
        g.fillRoundRect(ui.w / 2f - 18 * d, y + 6 * d, 36 * d, 4 * d, 2 * d);
        return y;
    }

    private String hint() {
        if (tool == TOOL_PZ) return "Tap the map where the outbreak starts";
        if (tool >= 0) return "Tap the map to place a " + Plan.NAME[tool].toLowerCase() + " (" + Ui.money(Plan.COST[tool]) + ")";
        if (sc.pzHidden) return "Pick one, then tap the map. Patient zero: unknown";
        if (!sc.pzFixed && pzX < 0) return "Pick one, then tap the map. Patient zero: random";
        return "Pick one, then tap the map to place it";
    }

    private void drawPlanSheet(Ui ui, Gfx g, float d) {
        float h = 238 * d, y = sheet(ui, g, h), pad = 12 * d, gap = 6 * d;
        if (selItem >= 0 && selItem < plan.items.size()) {
            Plan.Item it = plan.items.get(selItem);
            ui.text(Plan.NAME[it.kind], pad, y + 40 * d, 18, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            ui.text(it.kind == Plan.POLICE ? "4 officers, 25 m range" : it.kind == Plan.ARMY ? "6 soldiers, 40 m range"
                    : it.kind == Plan.ROADBLOCK ? "Stops zombies, lets people through" : "Shelters up to 250 people", pad, y + 62 * d, 13,
                    Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
            float bw = (ui.w - pad * 2 - gap) / 2;
            ui.button(pad, y + 84 * d, bw, 56 * d, "Remove", "+" + Ui.money(Plan.COST[it.kind]), Ui.S_LIGHT, true, A_REMOVE, 0);
            ui.button(pad + bw + gap, y + 84 * d, bw, 56 * d, "Keep", null, Ui.S_LIGHT, true, A_KEEP, 0);
        } else {
            ui.text(hint(), pad, y + 32 * d, 12.5f, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
            float bw = (ui.w - pad * 2 - gap * 2) / 3, bh = 54 * d, y0 = y + 44 * d;
            int budget = sc.budget - plan.spent();
            for (int k = 0; k < 6; k++) {
                float bx = pad + (k % 3) * (bw + gap), by = y0 + (k / 3) * (bh + gap);
                if (k < 4) {
                    boolean ok = sc.allowed[k];
                    String sub = !ok ? "not in this mission" : Ui.money(Plan.COST[k]);
                    ui.button(bx, by, bw, bh, Plan.SHORT[k], sub, tool == k ? Ui.S_LIGHT_SEL : Ui.S_LIGHT,
                            ok && (budget >= Plan.COST[k] || tool == k), A_TOOL, k);
                } else if (k == 4) {
                    ui.button(bx, by, bw, bh, "Patient zero", sc.pzFixed ? "reported" : sc.pzHidden ? "unknown" : pzX < 0 ? "random" : "picked",
                            tool == TOOL_PZ ? Ui.S_LIGHT_SEL : Ui.S_LIGHT, !sc.pzFixed && !sc.pzHidden, A_TOOL, TOOL_PZ);
                } else {
                    ui.button(bx, by, bw, bh, "Undo", plan.items.isEmpty() ? "nothing yet" : "last placed", Ui.S_LIGHT,
                            !plan.items.isEmpty(), A_UNDO, 0);
                }
            }
        }
        ui.button(pad, ui.h - 66 * d, ui.w - pad * 2, 54 * d, "Start the outbreak", Ui.S_PRIMARY, A_START, 0);
    }

    private void drawLiveSheet(Ui ui, Gfx g, float d) {
        float h = 150 * d, y = sheet(ui, g, h), pad = 12 * d, gap = 6 * d;
        // time: pause, 1x, 2x, 4x; and the alarm
        float segW = (ui.w - pad * 2 - gap) * 0.62f, segH = 52 * d, sy = y + 20 * d;
        g.color(Ui.PANEL_BTN);
        g.fillRoundRect(pad, sy, segW, segH, 12 * d);
        String[] labels = {"Pause", "1x", "2x", "4x"};
        int[] speeds = {0, 1, 2, 4};
        float sw = segW / 4;
        for (int k = 0; k < 4; k++) {
            boolean on = speed == speeds[k];
            float bx = pad + k * sw;
            if (on) {
                g.color(Ui.PANEL_SEL);
                g.fillRoundRect(bx + 3 * d, sy + 3 * d, sw - 6 * d, segH - 6 * d, 10 * d);
            }
            if (k == 0) {
                g.color(on ? 0xFFFFFFFF : Ui.PANEL_TEXT);
                float cx = bx + sw / 2, cy = sy + segH / 2;
                g.fillRect(cx - 6 * d, cy - 8 * d, 4 * d, 16 * d);
                g.fillRect(cx + 2 * d, cy - 8 * d, 4 * d, 16 * d);
            } else ui.text(labels[k], bx + sw / 2, sy + segH / 2 + 6 * d, 16, on ? 0xFFFFFFFF : Ui.PANEL_TEXT, Gfx.ALIGN_CENTER, true);
            ui.hit(bx, sy, sw, segH, A_SPEED, speeds[k]);
        }
        float ax = pad + segW + gap, aw = ui.w - pad - ax;
        int wait = Sim.ALARM_READY - (int) sim.seconds();
        if (sim.alarm) ui.button(ax, sy, aw, segH, "Alarm on", "everyone leaving", Ui.S_LIGHT_SEL, false, A_ALARM, 0);
        else if (wait > 0) ui.button(ax, sy, aw, segH, "Alarm", "ready at " + clock(Sim.ALARM_READY), Ui.S_PRIMARY, false, A_ALARM, 0);
        else ui.button(ax, sy, aw, segH, "Alarm", "evacuate all", Ui.S_PRIMARY, true, A_ALARM, 0);
        float ry = sy + segH + gap;
        if (selSquad >= 0 && selSquad < sim.squads && sim.squadAlive[selSquad] > 0) {
            boolean army = sim.squadKind[selSquad] == Sim.ARMY;
            int size = army ? Sim.SQUAD_SIZE_ARMY : Sim.SQUAD_SIZE_POLICE;
            ui.text((army ? "Army" : "Police") + " squad " + (selSquad + 1) + "  ·  " + sim.squadAlive[selSquad] + " of " + size,
                    pad, ry + 22 * d, 15, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            ui.text("Tap the map to send them there", pad, ry + 42 * d, 12.5f, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
            float bw = 96 * d;
            ui.button(ui.w - pad - bw, ry + 4 * d, bw, 48 * d, "Done", Ui.S_LIGHT, A_DONE, 0);
        } else {
            int[] kinds = {Plan.ROADBLOCK, Plan.POLICE, Plan.ARMY};
            float bw = (ui.w - pad * 2 - gap * 2) / 3;
            for (int k = 0; k < 3; k++) {
                int kind = kinds[k];
                boolean ok = sc.allowed[kind] && (sim.budget >= Plan.COST[kind] || tool == kind);
                ui.button(pad + k * (bw + gap), ry, bw, 52 * d, Plan.SHORT[kind],
                        sc.allowed[kind] ? Ui.money(Plan.COST[kind]) : "not in this mission", tool == kind ? Ui.S_LIGHT_SEL : Ui.S_LIGHT,
                        ok, A_TOOL, kind);
            }
        }
    }

    private void drawMenu(Ui ui, Gfx g, float d) {
        g.color(0x99000000);
        g.fillRect(0, 0, ui.w, ui.h);
        ui.hit(0, 0, ui.w, ui.h, A_RESUME, 0); // tapping outside closes it
        float cw = Math.min(ui.w - 32 * d, 340 * d), bh = 52 * d, gap = 8 * d;
        int buttons = confirmEnd ? 2 : sim == null ? 4 : 5;
        float ch = 76 * d + buttons * (bh + gap) + 12 * d;
        float x = (ui.w - cw) / 2, y = (ui.h - ch) / 2;
        g.color(Ui.BG2);
        g.fillRoundRect(x, y, cw, ch, 20 * d);
        ui.hit(x, y, cw, ch, -1, 0); // the card itself does nothing
        float bx = x + 16 * d, bw = cw - 32 * d, by = y + 66 * d;
        if (confirmEnd) {
            ui.text("End the operation?", x + cw / 2, y + 42 * d, 19, Ui.TEXT, Gfx.ALIGN_CENTER, true);
            ui.button(bx, by, bw, bh, "End and see the debrief", Ui.S_PRIMARY, A_CONFIRM_END, 0);
            ui.button(bx, by + bh + gap, bw, bh, "Keep playing", Ui.S_SECONDARY, A_CANCEL_END, 0);
            return;
        }
        ui.text(sim == null ? "Planning paused" : "Paused", x + cw / 2, y + 42 * d, 20, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.button(bx, by, bw, bh, "Resume", Ui.S_PRIMARY, A_RESUME, 0);
        by += bh + gap;
        ui.button(bx, by, bw, bh, "How to play", Ui.S_SECONDARY, A_HELP, 0);
        by += bh + gap;
        ui.button(bx, by, bw, bh, "Restart", Ui.S_SECONDARY, A_RESTART, 0);
        by += bh + gap;
        if (sim != null) {
            ui.button(bx, by, bw, bh, "End operation", Ui.S_SECONDARY, A_END, 0);
            by += bh + gap;
        }
        ui.button(bx, by, bw, bh, "Save and quit", Ui.S_GHOST, A_SAVE_QUIT, 0);
    }

    // ------------------------------------------------------------------ touch

    void action(int id, int arg) {
        switch (id) {
            case A_MENU:
                menuOpen = true;
                confirmEnd = false;
                break;
            case A_RESUME:
                menuOpen = false;
                confirmEnd = false;
                break;
            case A_HELP:
                game.openHelpFromGame();
                break;
            case A_RESTART:
                menuOpen = false;
                game.restart(this);
                break;
            case A_END:
                confirmEnd = true;
                break;
            case A_CANCEL_END:
                confirmEnd = false;
                break;
            case A_CONFIRM_END:
                menuOpen = false;
                confirmEnd = false;
                sim.end();
                game.debrief(this);
                break;
            case A_SAVE_QUIT:
                menuOpen = false;
                game.saveAndQuit(this);
                break;
            case A_TOOL:
                tool = tool == arg ? -1 : arg;
                selItem = -1;
                selSquad = -1;
                break;
            case A_UNDO:
                if (!plan.items.isEmpty()) plan.items.remove(plan.items.size() - 1);
                selItem = -1;
                break;
            case A_REMOVE:
                if (selItem >= 0 && selItem < plan.items.size()) {
                    game.toast(Plan.NAME[plan.items.get(selItem).kind] + " removed");
                    plan.items.remove(selItem);
                }
                selItem = -1;
                break;
            case A_KEEP:
                selItem = -1;
                break;
            case A_START:
                start();
                break;
            case A_SPEED:
                speed = arg;
                break;
            case A_ALARM:
                if (sim != null && !sim.alarm) {
                    sim.command(Sim.C_ALARM, 0, 0, 0);
                    game.toast("Alarm: everyone is leaving town");
                    game.buzz(30);
                }
                break;
            case A_DONE:
                selSquad = -1;
                break;
            default:
                game.unhandled++;
        }
    }

    void start() {
        int squads = plan.count(Plan.POLICE) + plan.count(Plan.ARMY);
        if (squads == 0 && plan.count(Plan.ROADBLOCK) == 0 && plan.count(Plan.ZONE) == 0 && !game.startedEmptyOnce) {
            game.startedEmptyOnce = true;
            game.toast("Nothing placed yet. Tap Start again to go anyway");
            return;
        }
        Plan p = plan;
        if (!sc.pzFixed && !sc.pzHidden) {
            p.pzX = pzX;
            p.pzY = pzY;
        }
        sim = new Sim(town, sc, p);
        tool = -1;
        selItem = -1;
        speed = 1;
        acc = 0;
        view.padBottom = 150 * game.ui.d;
        if (view.zoom <= view.minZoom() * 1.05f) fitted = false; // zoomed right out: fit the town between the new bars
        game.toast("The outbreak has begun");
        game.autosave();
    }

    /** A tap on the map (not on a button). */
    void tapMap(float sx, float sy) {
        float wx = view.wx(sx), wy = view.wy(sy), d = game.ui.d;
        if (sim == null) {
            if (tool == TOOL_PZ) {
                String why = Plan.invalid(town, Plan.POLICE, wx, wy, null, null, 0);
                if (why != null) {
                    game.toast(why);
                    return;
                }
                for (Plan.Item it : plan.items)
                    if (it.kind != Plan.ROADBLOCK && Plan.d2(it.x, it.y, wx, wy) < Plan.PZ_CLEAR * Plan.PZ_CLEAR) {
                        game.toast("Too close to your " + Plan.NAME[it.kind].toLowerCase());
                        return;
                    }
                pzX = plan.pzX = wx;
                pzY = plan.pzY = wy;
                tool = -1;
                game.toast("Patient zero picked");
                return;
            }
            if (tool >= 0) {
                if (sc.budget - plan.spent() < Plan.COST[tool]) {
                    game.toast("Not enough money left");
                    return;
                }
                String why = Plan.invalid(town, tool, wx, wy, plan.items, null, 0, pzX, pzY);
                if (why != null) {
                    game.toast(why);
                    return;
                }
                plan.items.add(new Plan.Item(tool, wx, wy));
                game.buzz(10);
                if (sc.budget - plan.spent() < Plan.COST[tool]) tool = -1;
                return;
            }
            // pick a placed item
            int best = -1;
            float bd = (28 * d) * (28 * d);
            for (int k = 0; k < plan.items.size(); k++) {
                Plan.Item it = plan.items.get(k);
                float dx = view.sx(it.x) - sx, dy = view.sy(it.y) - sy;
                if (dx * dx + dy * dy < bd) {
                    bd = dx * dx + dy * dy;
                    best = k;
                }
            }
            selItem = best;
            return;
        }
        // live
        if (tool >= 0) {
            int kind = tool;
            if (sim.budget < Plan.COST[kind]) {
                game.toast("Not enough money left");
                tool = -1;
                return;
            }
            String why = Plan.invalid(town, kind, wx, wy, null, null, 0);
            if (why == null && kind == Plan.ROADBLOCK)
                for (int r = 0; r < sim.roadblocks; r++)
                    if (sim.rbHp[r] > 0 && Plan.d2(sim.rbX[r], sim.rbY[r], wx, wy) < 14 * 14) why = "Too close to another roadblock";
            if (why != null) {
                game.toast(why);
                return;
            }
            sim.command(kind == Plan.ROADBLOCK ? Sim.C_ROADBLOCK : kind == Plan.POLICE ? Sim.C_POLICE : Sim.C_ARMY, 0, wx, wy);
            game.buzz(10);
            if (sim.budget - Plan.COST[kind] < Plan.COST[kind]) tool = -1;
            return;
        }
        // a squad?
        int best = -1;
        float bd = (30 * d) * (30 * d);
        for (int i = 0; i < sim.n; i++) {
            if (sim.kind[i] != Sim.POLICE && sim.kind[i] != Sim.ARMY) continue;
            float dx = view.sx(sim.x[i]) - sx, dy = view.sy(sim.y[i]) - (sy + 22 * d);
            float dx2 = view.sx(sim.x[i]) - sx, dy2 = view.sy(sim.y[i]) - sy;
            float dd = Math.min(dx * dx + dy * dy, dx2 * dx2 + dy2 * dy2);
            if (dd < bd) {
                bd = dd;
                best = sim.squadOf[i];
            }
        }
        if (best >= 0 && best != selSquad) {
            selSquad = best;
            return;
        }
        if (selSquad >= 0) {
            if (town.solidAt(wx, wy) || town.reach[town.cellAt(wx, wy)] == 0) {
                game.toast("They can't get there");
                return;
            }
            sim.command(Sim.C_MOVE, selSquad, wx, wy);
            game.toast((sim.squadKind[selSquad] == Sim.ARMY ? "Army" : "Police") + " squad " + (selSquad + 1) + " on the way");
            selSquad = -1;
        }
    }

    /** Back: close what's open, else pause. Always handled. */
    boolean back() {
        if (menuOpen) {
            menuOpen = false;
            confirmEnd = false;
        } else if (tool >= 0) tool = -1;
        else if (selItem >= 0) selItem = -1;
        else if (selSquad >= 0) selSquad = -1;
        else menuOpen = true;
        return true;
    }
}
