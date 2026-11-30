package com.instantaxtion.zcs2.v2;

/**
 * One game on screen: the planning phase (budget, placing things, patient zero, Start), then the live phase (time
 * controls, the alarm, reinforcements and placements, squads, checkpoints and safe zones to look at and order, the
 * pause menu), until the outbreak ends.
 */
final class Play {
    // actions (Ui ids)
    static final int A_MENU = 100, A_TOOL = 101, A_START = 102, A_UNDO = 103, A_REMOVE = 104, A_KEEP = 105, A_SPEED = 106,
            A_ALARM = 107, A_DONE = 108, A_RESUME = 109, A_RESTART = 110, A_END = 111, A_SAVE_QUIT = 112, A_HELP = 113,
            A_FIT = 114, A_CONFIRM_END = 115, A_CANCEL_END = 116, A_RESUPPLY = 117, A_LOCKED = 118;
    static final int TOOL_PZ = 20;
    /** The order the tools are shown in. */
    static final int[] TOOL_ORDER = {Plan.POLICE, Plan.ARMY, Plan.SNIPER, Plan.ROADBLOCK, Plan.FENCE, Plan.CHECKPOINT, Plan.ZONE, Plan.DEPOT};
    static final int C_SNIPER = 0xFF7C3AED, C_ROADBLOCK = 0xFFF28C28, C_FENCE = 0xFF4B5563, C_CHECKPOINT = 0xFF0891B2,
            C_DEPOT = 0xFFB7791F, C_BUS = 0xFFF5B301, C_TRUCK = 0xFF65743A;

    static int kindColor(int k) {
        switch (k) {
            case Plan.POLICE: return MapView.C_POLICE;
            case Plan.ARMY: return MapView.C_ARMY;
            case Plan.SNIPER: return C_SNIPER;
            case Plan.ROADBLOCK: return C_ROADBLOCK;
            case Plan.FENCE: return C_FENCE;
            case Plan.CHECKPOINT: return C_CHECKPOINT;
            case Plan.ZONE: return Ui.GREEN;
            case Plan.DEPOT: return C_DEPOT;
            default: return Ui.ACCENT;
        }
    }

    final Game game;
    final Scenario sc;
    final Town town;
    final MapView view;
    final Plan plan;
    Sim sim;

    int tool = -1;
    /** The plan item tapped (planning), or -1. */
    int selItem = -1;
    /** The squad, checkpoint or safe zone tapped (live), or -1. */
    int selSquad = -1, selCp = -1, selZone = -1;
    /** A fence's first end, once tapped. */
    boolean fenceStarted;
    float fenceX, fenceY;
    int speed = 1;
    boolean menuOpen, confirmEnd;
    float acc;
    /** Seconds since the game was shown (for the pulsing marks). */
    float time;
    /** The patient zero shown while planning (a fixed one from the mission, or the player's pick). */
    float pzX = -1, pzY = -1;
    private boolean fitted;
    private final float[] tmp2 = new float[2];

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

    /** The tools this mission has, in order (live: only those that can be placed live). */
    int[] tools(boolean live) {
        int n = 0;
        int[] t = new int[TOOL_ORDER.length];
        for (int k : TOOL_ORDER) if (sc.allowed[k] && (!live || Sim.commandFor(k) != 0)) t[n++] = k;
        return java.util.Arrays.copyOf(t, n);
    }

    /**
     * The tools this game would have but the player hasn't unlocked yet (shown locked while planning, with the stars
     * they take, the nearest first): a mission's own tools, or for a quick game every tool.
     */
    int[] lockedTools() {
        Missions.Mission m = Missions.byId(sc.id);
        int n = 0;
        int[] t = new int[TOOL_ORDER.length];
        for (int s = 1; s <= Missions.all().size() * 3; s++)
            for (int k : TOOL_ORDER) {
                boolean would = m == null ? sc.id.equals("quick") : m.base.allowed[k];
                if (would && !sc.allowed[k] && Progress.TOOL_STARS[k] == s) t[n++] = k;
            }
        return java.util.Arrays.copyOf(t, n);
    }

    /** How long reinforcements of a Plan kind take to arrive, in game seconds (with the upgrade, when live). */
    int reinforceSeconds(int kind) {
        if (Sim.REINFORCE_SECONDS[kind] == 0) return 0;
        if (sim == null) return Sim.REINFORCE_SECONDS[kind];
        return Math.round(sim.reinforceTicks[kind] * Sim.DT);
    }

    static String minSec(int s) {
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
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

    static String squadName(Sim s, int q) {
        String k = s.squadKind[q] == Sim.ARMY ? "Army squad" : s.squadKind[q] == Sim.SNIPER ? "Sniper team" : "Police squad";
        return k + " " + (q + 1);
    }

    /** What happened in the last steps, as toasts (the most important last, so it's the one shown). */
    private void news() {
        for (int k = 0; k + 1 < sim.eventsN; k += 2) {
            int e = sim.events[k], a = sim.events[k + 1];
            switch (e) {
                case Sim.E_ZONE_FULL: game.toast("Safe zone " + (a + 1) + " is full: its bus will make room"); break;
                case Sim.E_ZONE_BREACHED: game.toast("Zombies are in safe zone " + (a + 1) + "!"); game.buzz(60); break;
                case Sim.E_ZONE_REOPENED: game.toast("Safe zone " + (a + 1) + " is clear again"); break;
                case Sim.E_ZONE_ROOM: game.toast("Safe zone " + (a + 1) + "'s bus left: room for more"); break;
                case Sim.E_ROADBLOCK_DOWN: game.toast("A roadblock has fallen"); break;
                case Sim.E_FENCE_DOWN: game.toast("A crowd of zombies broke through a fence"); game.buzz(60); break;
                case Sim.E_SQUAD_LOST:
                    game.toast(squadName(sim, a) + " is lost");
                    game.buzz(80);
                    if (selSquad == a) selSquad = -1;
                    break;
                case Sim.E_CHECKPOINT_LOST:
                    game.toast("Checkpoint " + (a + 1) + " is overrun: that exit is open, unscreened");
                    game.buzz(80);
                    break;
                case Sim.E_GUARDS_LOST: game.toast("Safe zone " + (a + 1) + " has lost its guards"); game.buzz(60); break;
                case Sim.E_LOW_AMMO:
                    if (sim.squadRole[a] == Sim.ROLE_FIELD) game.toast(squadName(sim, a) + " is low on ammo: tap it to resupply");
                    else if (sim.squadRole[a] == Sim.ROLE_CHECKPOINT) game.toast("Checkpoint " + (sim.squadRef[a] + 1) + " is low on ammo");
                    break;
                case Sim.E_RESUPPLIED: game.toast("The supply truck has reached " + squadName(sim, a).toLowerCase()); break;
                case Sim.E_ARRIVED:
                    game.toast(squadName(sim, a) + (sim.squadKind[a] == Sim.SNIPER ? " is on the roof" : " has arrived"));
                    break;
                case Sim.E_STOPPED:
                    game.toast(sim.cpStopped[a] == 1 ? "Checkpoint " + (a + 1) + " stopped an infected person"
                            : "Checkpoint " + (a + 1) + " has stopped " + sim.cpStopped[a] + " infected");
                    break;
                case Sim.E_BRIDGE_DOWN: game.toast("The bridge is down again"); break;
                case Sim.E_MOP_UP:
                    game.toast("Everyone is out. Hunt down the zombies left to contain the outbreak, or end the operation");
                    game.buzz(30);
                    break;
                case Sim.E_WARN:
                    game.toast(sc.events.get(a).warn);
                    game.buzz(30);
                    break;
                case Sim.E_MISSION:
                    if (sc.events.get(a).text.length() > 0) game.toast(sc.events.get(a).text);
                    game.buzz(60);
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

    float sheetHeight(Ui ui) {
        float d = ui.d;
        if (sim == null) {
            int rows = Math.max(2, (tools(false).length + lockedTools().length + 2 + 3) / 4);
            return (40 + rows * 56 + 74) * d;
        }
        int rows = (tools(true).length + 2) / 3;
        return (78 + Math.max(rows * 56, 112) + 10) * d;
    }

    void draw(Ui ui, Gfx g) {
        float d = ui.d;
        view.vw = ui.w;
        view.vh = ui.h;
        view.padTop = 84 * d;
        view.padBottom = sheetHeight(ui);
        if (!fitted) {
            view.fit();
            fitted = true;
        }
        view.clamp();
        view.drawMap(g, 6);
        if (sim != null) drawSpans(g, d);
        drawExits(g, d);
        view.drawLabels(g, d);
        if (sim == null) drawPlan(g, d);
        else {
            drawLive(g, d);
            view.drawEffects(g, sim, alpha(), d);
            view.drawAgents(g, sim, alpha(), d);
            drawVehicles(g, d);
            drawSquadBadges(g, d);
            drawReinforcements(g, d);
        }
        drawCredit(ui, g, d);
        drawTopBar(ui, g, d);
        if (sim != null) drawNextEvent(ui, g, d);
        if (sim == null) drawPlanSheet(ui, g, d);
        else drawLiveSheet(ui, g, d);
        if (sim != null && tool >= 0) drawToolHint(ui, g, d);
        if (menuOpen) drawMenu(ui, g, d);
    }

    private final float[] exitSX = new float[256], exitSY = new float[256];

    private void drawExits(Gfx g, float d) {
        float r = 9 * d;
        int drawn = 0;
        for (int k = 0; k < town.exits.size(); k++) {
            Town.Exit e = town.exits.get(k);
            float x = view.sx(e.x), y = view.sy(e.y);
            if (x < -r || y < -r || x > view.vw + r || y > view.vh + r) continue;
            boolean closed = sim != null && sim.exitClosed[k];
            // close together on screen (zoomed out): one mark stands for them
            boolean near = false;
            for (int q = 0; q < drawn && !near; q++) near = Math.abs(exitSX[q] - x) < r * 2.4f && Math.abs(exitSY[q] - y) < r * 2.4f;
            if (near && !closed) continue;
            if (drawn < exitSX.length) {
                exitSX[drawn] = x;
                exitSY[drawn++] = y;
            }
            g.color(0xFFFFFFFF);
            g.fillCircle(x, y, r + 2 * d);
            g.color(closed ? 0xFF8A919C : Ui.GREEN);
            g.fillCircle(x, y, r);
            g.color(0xFFFFFFFF);
            if (closed) {
                float s = r * 0.45f;
                g.line(x - s, y - s, x + s, y + s, 2.2f * d);
                g.line(x + s, y - s, x - s, y + s, 2.2f * d);
                continue;
            }
            // an arrow pointing out of town
            float ax = e.edge == 1 ? 1 : e.edge == 3 ? -1 : 0, ay = e.edge == 0 ? -1 : e.edge == 2 ? 1 : 0;
            float s = r * 0.55f;
            float[] tri = {x + ax * s, y + ay * s, x - ax * s * 0.6f - ay * s * 0.8f, y - ay * s * 0.6f + ax * s * 0.8f,
                    x - ax * s * 0.6f + ay * s * 0.8f, y - ay * s * 0.6f - ax * s * 0.8f};
            g.fillPoly(tri, 3);
        }
    }

    private void label(Gfx g, float d, float x, float y, String s, int color) {
        float ts = 12 * d, tw = g.textWidth(s, ts, true);
        g.color(0xEEFFFFFF);
        g.fillRoundRect(x - tw / 2 - 5 * d, y, tw + 10 * d, ts + 7 * d, 6 * d);
        g.color(color);
        g.text(s, x, y + ts + 1 * d, ts, Gfx.ALIGN_CENTER, true);
    }

    private void drawZone(Gfx g, float d, float zx, float zy, int status, String label, float fill, boolean selected) {
        float x = view.sx(zx), y = view.sy(zy), r = Math.max(14 * d, Sim.ZONE_RADIUS * view.zoom);
        int c = status == Sim.ZONE_BREACHED ? Ui.ACCENT : status == Sim.ZONE_FULL ? Ui.BLUE : Ui.GREEN;
        if (selected) {
            g.color(0xFFFFFFFF);
            g.strokeCircle(x, y, r + 6 * d + 2 * d * (float) Math.sin(time * 6), 4 * d);
        }
        g.color(Ui.alpha(c, 0.22f));
        g.fillCircle(x, y, r);
        g.color(c);
        g.strokeCircle(x, y, r, 2.5f * d);
        // a little house
        float s = 6 * d;
        g.fillRect(x - s, y - s * 0.2f, s * 2, s * 1.3f);
        g.fillPoly(new float[]{x - s * 1.4f, y - s * 0.1f, x, y - s * 1.4f, x + s * 1.4f, y - s * 0.1f}, 3);
        if (label != null) {
            label(g, d, x, y + r + 3 * d, label, c);
            if (fill >= 0) {
                // how full it is
                float bw = 44 * d, by = y + r + 3 * d + 21 * d;
                g.color(0xCCFFFFFF);
                g.fillRoundRect(x - bw / 2 - 2 * d, by - 2 * d, bw + 4 * d, 8 * d, 4 * d);
                g.color(0xFFE3E6EA);
                g.fillRoundRect(x - bw / 2, by, bw, 4 * d, 2 * d);
                g.color(fill >= 0.999f ? Ui.BLUE : c);
                g.fillRoundRect(x - bw / 2, by, Math.max(4 * d, bw * Math.min(1, fill)), 4 * d, 2 * d);
            }
        }
    }

    private void drawRoadblock(Gfx g, float d, float bx, float by, float hpShare) {
        float x = view.sx(bx), y = view.sy(by);
        float r = Math.max(8 * d, Sim.ROADBLOCK_RADIUS * view.zoom);
        g.color(0xFFFFFFFF);
        g.fillRoundRect(x - r - 2 * d, y - r * 0.45f - 2 * d, r * 2 + 4 * d, r * 0.9f + 4 * d, 4 * d);
        g.color(C_ROADBLOCK);
        g.fillRoundRect(x - r, y - r * 0.45f, r * 2, r * 0.9f, 3 * d);
        g.color(0xFFFFFFFF);
        for (int k = -1; k <= 1; k++) {
            float sx = x + k * r * 0.6f;
            g.line(sx - r * 0.2f, y + r * 0.35f, sx + r * 0.2f, y - r * 0.35f, Math.max(1.5f, r * 0.16f));
        }
        if (hpShare < 1) bar(g, d, x - r, y + r * 0.55f, r * 2, hpShare);
    }

    private void bar(Gfx g, float d, float x, float y, float w, float share) {
        g.color(0xAA000000);
        g.fillRect(x, y, w, 3 * d);
        g.color(share > 0.5f ? Ui.GREEN : share > 0.25f ? Ui.AMBER : Ui.ACCENT);
        g.fillRect(x, y, w * Math.max(0, share), 3 * d);
    }

    private void drawFence(Gfx g, float d, float ax, float ay, float bx, float by, float hpShare, boolean selected) {
        float x0 = view.sx(ax), y0 = view.sy(ay), x1 = view.sx(bx), y1 = view.sy(by);
        float w = Math.max(3.5f * d, 2.2f * view.zoom);
        if (selected) {
            g.color(0xFFFFFFFF);
            g.line(x0, y0, x1, y1, w + 8 * d);
        }
        g.color(0xFFFFFFFF);
        g.line(x0, y0, x1, y1, w + 3 * d);
        g.color(hpShare < 0.34f ? Ui.ACCENT : C_FENCE);
        g.line(x0, y0, x1, y1, w);
        // posts
        float len = (float) Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0));
        int posts = Math.max(1, (int) (len / (14 * d)));
        g.color(0xFFFFFFFF);
        for (int k = 0; k <= posts; k++) g.fillCircle(x0 + (x1 - x0) * k / posts, y0 + (y1 - y0) * k / posts, w * 0.45f);
        if (hpShare < 1) bar(g, d, (x0 + x1) / 2 - 14 * d, (y0 + y1) / 2 + w, 28 * d, hpShare);
    }

    /** A checkpoint: a gate at the exit, with the line waiting there. */
    private void drawCheckpoint(Gfx g, float d, float wx, float wy, boolean manned, String label, boolean selected) {
        float x = view.sx(wx), y = view.sy(wy), r = 11 * d;
        if (selected) {
            g.color(0xFFFFFFFF);
            g.strokeCircle(x, y, r + 9 * d + 2 * d * (float) Math.sin(time * 6), 4 * d);
        }
        g.color(0xFFFFFFFF);
        g.fillRoundRect(x - r - 2 * d, y - r - 2 * d, r * 2 + 4 * d, r * 2 + 4 * d, 6 * d);
        g.color(manned ? C_CHECKPOINT : 0xFF8A919C);
        g.fillRoundRect(x - r, y - r, r * 2, r * 2, 5 * d);
        g.color(0xFFFFFFFF);
        // a barrier arm on a post
        g.fillRect(x - r * 0.6f, y - r * 0.55f, r * 0.3f, r * 1.2f);
        g.fillRect(x - r * 0.45f, y - r * 0.2f, r * 1.1f, r * 0.28f);
        if (!manned) {
            g.color(Ui.ACCENT);
            g.line(x - r * 0.7f, y + r * 0.7f, x + r * 0.7f, y - r * 0.7f, 2.2f * d);
        }
        if (label != null) label(g, d, x, y + r + 4 * d, label, manned ? C_CHECKPOINT : 0xFF6A7482);
    }

    /** A sniper team's post: a crosshair on the roof, and (when picked) its reach. */
    private void drawSniperPost(Gfx g, float d, float wx, float wy, boolean selected) {
        float x = view.sx(wx), y = view.sy(wy), r = 9 * d;
        if (selected) {
            g.color(Ui.alpha(C_SNIPER, 0.10f));
            g.fillCircle(x, y, Sim.RANGE[Sim.SNIPER] * view.zoom);
            g.color(Ui.alpha(C_SNIPER, 0.5f));
            g.strokeCircle(x, y, Sim.RANGE[Sim.SNIPER] * view.zoom, 1.5f * d);
        }
        g.color(0xFFFFFFFF);
        g.fillCircle(x, y, r + 2.5f * d);
        g.color(C_SNIPER);
        g.fillCircle(x, y, r);
        g.color(0xFFFFFFFF);
        g.strokeCircle(x, y, r * 0.55f, 1.6f * d);
        g.line(x - r * 0.85f, y, x - r * 0.25f, y, 1.6f * d);
        g.line(x + r * 0.25f, y, x + r * 0.85f, y, 1.6f * d);
        g.line(x, y - r * 0.85f, x, y - r * 0.25f, 1.6f * d);
        g.line(x, y + r * 0.25f, x, y + r * 0.85f, 1.6f * d);
    }

    private void drawDepot(Gfx g, float d, float wx, float wy, float stockShare, boolean selected) {
        float x = view.sx(wx), y = view.sy(wy), r = 10 * d;
        if (selected) {
            g.color(0xFFFFFFFF);
            g.strokeCircle(x, y, r + 10 * d + 2 * d * (float) Math.sin(time * 6), 4 * d);
        }
        g.color(Ui.alpha(C_DEPOT, 0.12f));
        g.fillCircle(x, y, Math.max(r, 30 * view.zoom));
        g.color(0xFFFFFFFF);
        g.fillRoundRect(x - r - 2 * d, y - r - 2 * d, r * 2 + 4 * d, r * 2 + 4 * d, 4 * d);
        g.color(C_DEPOT);
        g.fillRoundRect(x - r, y - r, r * 2, r * 2, 3 * d);
        g.color(0xFFFFFFFF);
        g.line(x - r, y - r, x + r, y + r, 1.6f * d);
        g.line(x + r, y - r, x - r, y + r, 1.6f * d);
        if (stockShare < 1) bar(g, d, x - r, y + r + 3 * d, r * 2, stockShare);
    }

    private void drawSquadMark(Gfx g, float d, float wx, float wy, int color, String label, boolean selected) {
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
        g.color(color);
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
        label(g, d, x, y + 18 * d, "Patient zero", Ui.ACCENT);
    }

    private void drawPlan(Gfx g, float d) {
        drawPz(g, d);
        int zone = 0, squad = 0, cp = 0;
        for (int k = 0; k < plan.items.size(); k++) {
            Plan.Item it = plan.items.get(k);
            if (it.kind == Plan.ZONE) drawZone(g, d, it.x, it.y, Sim.ZONE_OPEN, "Safe zone " + (++zone) + " · 250 places", -1, k == selItem);
            else if (it.kind == Plan.DEPOT) drawDepot(g, d, it.x, it.y, 1, k == selItem);
        }
        for (int k = 0; k < plan.items.size(); k++) {
            Plan.Item it = plan.items.get(k);
            if (it.kind == Plan.ROADBLOCK) drawRoadblock(g, d, it.x, it.y, 1);
            else if (it.kind == Plan.FENCE) drawFence(g, d, it.x, it.y, it.x2, it.y2, 1, k == selItem);
        }
        for (int k = 0; k < plan.items.size(); k++) {
            Plan.Item it = plan.items.get(k);
            if (it.kind == Plan.CHECKPOINT) drawCheckpoint(g, d, it.x, it.y, true, "Checkpoint " + (++cp), k == selItem);
            else if (it.kind == Plan.SNIPER) drawSniperPost(g, d, it.x, it.y, k == selItem || tool == Plan.SNIPER);
        }
        for (int k = 0; k < plan.items.size(); k++) {
            Plan.Item it = plan.items.get(k);
            if (it.kind == Plan.POLICE || it.kind == Plan.ARMY || it.kind == Plan.SNIPER) {
                squad++;
                if (it.kind != Plan.SNIPER)
                    drawSquadMark(g, d, it.x, it.y, kindColor(it.kind), Integer.toString(squad), k == selItem);
            } else if (k == selItem && it.kind == Plan.ROADBLOCK) {
                g.color(0xFFFFFFFF);
                g.strokeCircle(view.sx(it.x), view.sy(it.y), 22 * d + 2 * d * (float) Math.sin(time * 6), 3 * d);
            }
        }
        drawFenceStart(g, d);
    }

    private void drawFenceStart(Gfx g, float d) {
        if (tool != Plan.FENCE || !fenceStarted) return;
        float x = view.sx(fenceX), y = view.sy(fenceY);
        g.color(Ui.alpha(C_FENCE, 0.12f));
        g.fillCircle(x, y, Plan.FENCE_MAX * view.zoom);
        g.color(Ui.alpha(C_FENCE, 0.6f));
        g.strokeCircle(x, y, Plan.FENCE_MAX * view.zoom, 1.5f * d);
        g.color(0xFFFFFFFF);
        g.fillCircle(x, y, 8 * d);
        g.color(C_FENCE);
        g.fillCircle(x, y, 5.5f * d);
    }

    private void drawSpans(Gfx g, float d) {
        for (int s = 0; s < sim.spans; s++) {
            if (!sim.spUp[s]) continue;
            float x = view.sx(sim.spX[s]), y = view.sy(sim.spY[s]), r = Math.max(10 * d, sim.spR[s] * view.zoom);
            g.color(Ui.alpha(Ui.ACCENT, 0.25f));
            g.fillCircle(x, y, r);
            g.color(Ui.ACCENT);
            g.strokeCircle(x, y, r, 2.5f * d);
            label(g, d, x, y + r + 3 * d, sim.spUntil[s] < 0 ? "Bridge up" : "Bridge up · down at " + clock(sim.spUntil[s] * Sim.DT), Ui.ACCENT);
        }
    }

    private void drawLive(Gfx g, float d) {
        for (int z = 0; z < sim.zones; z++)
            drawZone(g, d, sim.zoneX[z], sim.zoneY[z], sim.zoneStatus[z], "Zone " + (z + 1) + " · " + sim.zoneCount[z] + "/" + Sim.ZONE_CAPACITY,
                    sim.zoneCount[z] / (float) Sim.ZONE_CAPACITY, z == selZone);
        for (int k = 0; k < sim.depots; k++) drawDepot(g, d, sim.depX[k], sim.depY[k], sim.depStock[k] / (float) Sim.DEPOT_STOCK, false);
        for (int r = 0; r < sim.roadblocks; r++)
            if (sim.rbHp[r] > 0) drawRoadblock(g, d, sim.rbX[r], sim.rbY[r], sim.rbHp[r] / (float) sim.roadblockHp);
        for (int f = 0; f < sim.fences; f++)
            if (sim.fHp[f] > 0) drawFence(g, d, sim.fX0[f], sim.fY0[f], sim.fX1[f], sim.fY1[f], sim.fHp[f] / (float) sim.fenceHp, false);
        for (int c = 0; c < sim.checkpoints; c++) {
            boolean manned = sim.manned(c);
            int q = sim.queued(c);
            drawCheckpoint(g, d, sim.cpX[c], sim.cpY[c], manned, !manned ? "Overrun" : q > 0 ? q + " in line" : null, c == selCp);
        }
        for (int s = 0; s < sim.squads; s++)
            if (sim.squadKind[s] == Sim.SNIPER && sim.squadAlive[s] > 0) drawSniperPost(g, d, sim.squadX[s], sim.squadY[s], s == selSquad);
        drawFenceStart(g, d);
    }

    private void drawVehicles(Gfx g, float d) {
        float a = alpha();
        for (int v = 0; v < Sim.MAX_VEH; v++) {
            if (sim.vType[v] == 0) continue;
            boolean bus = sim.vType[v] == Sim.V_BUS;
            if (bus && sim.vState[v] == 0) continue; // parked at its zone
            float wx = sim.vPX[v] + (sim.vX[v] - sim.vPX[v]) * a, wy = sim.vPY[v] + (sim.vY[v] - sim.vPY[v]) * a;
            float x = view.sx(wx), y = view.sy(wy);
            if (x < -20 || y < -20 || x > view.vw + 20 || y > view.vh + 20) continue;
            float w = (bus ? 11 : 8) * d, h = 6.5f * d;
            g.color(0xFFFFFFFF);
            g.fillRoundRect(x - w - 2 * d, y - h - 2 * d, w * 2 + 4 * d, h * 2 + 4 * d, 4 * d);
            g.color(bus ? C_BUS : C_TRUCK);
            g.fillRoundRect(x - w, y - h, w * 2, h * 2, 3 * d);
            g.color(bus ? 0xFF1C2330 : 0xFFFFFFFF);
            g.text(bus ? "BUS" : "S", x, y + 3.5f * d, 9 * d, Gfx.ALIGN_CENTER, true);
        }
    }

    private void drawReinforcements(Gfx g, float d) {
        for (int k = 0; k < sim.rfN; k++) {
            float x = view.sx(sim.rfX[k]), y = view.sy(sim.rfY[k]);
            int c = kindColor(sim.rfKind[k]);
            g.color(0xFFFFFFFF);
            g.line(x, y, x, y - 24 * d, 5 * d);
            g.color(c);
            g.line(x, y, x, y - 24 * d, 2.5f * d);
            g.fillPoly(new float[]{x, y - 24 * d, x + 14 * d, y - 19 * d, x, y - 14 * d}, 3);
            int left = Math.max(0, (int) ((sim.rfTick[k] - sim.tick) * Sim.DT));
            label(g, d, x, y + 4 * d, Plan.SHORT[sim.rfKind[k]] + " in " + (left / 60) + ":" + (left % 60 < 10 ? "0" : "") + left % 60, c);
        }
    }

    private void drawSquadBadges(Gfx g, float d) {
        for (int s = 0; s < sim.squads; s++) {
            if (sim.squadAlive[s] == 0 || sim.squadRole[s] != Sim.ROLE_FIELD || sim.squadKind[s] == Sim.SNIPER) continue;
            boolean sel = s == selSquad;
            int color = sim.squadKind[s] == Sim.ARMY ? MapView.C_ARMY : MapView.C_POLICE;
            if (sim.squadMoving[s] || sel) {
                // a flag where they're going
                float x = view.sx(sim.squadX[s]), y = view.sy(sim.squadY[s]);
                g.color(color);
                g.line(x, y, x, y - 22 * d, 2.5f * d);
                g.fillPoly(new float[]{x, y - 22 * d, x + 13 * d, y - 17 * d, x, y - 12 * d}, 3);
                g.fillCircle(x, y, 3 * d);
            }
            // the badge sits over the squad (their middle)
            if (sim.squadCenter(s, tmp2) == null) continue;
            float lift = 22 * d / view.zoom;
            drawSquadMark(g, d, tmp2[0], tmp2[1] - lift, color, Integer.toString(s + 1), sel);
            if (sim.squadAmmo[s] * 4 < sim.squadAmmoMax[s]) {
                // low on ammo: a small amber dot
                float x = view.sx(tmp2[0]) + 12 * d, y = view.sy(tmp2[1] - lift) - 12 * d;
                g.color(0xFFFFFFFF);
                g.fillCircle(x, y, 5.5f * d);
                g.color(sim.squadAmmo[s] == 0 ? Ui.ACCENT : Ui.AMBER);
                g.fillCircle(x, y, 4 * d);
            }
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

    /** A mission event's short name. */
    static String eventName(Scenario.Event e) {
        switch (e.type) {
            case Scenario.Event.BUS: return "A bus arrives";
            case Scenario.Event.BRIDGE: return "Bridge goes up";
            case Scenario.Event.EXIT_CLOSED: return "A road closes";
            case Scenario.Event.FUNDS: return "More money";
            case Scenario.Event.OUTBREAK: return "New cases";
            default: return "Help arrives";
        }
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

    /** The next mission event, under the top bar, from two minutes before it. */
    private void drawNextEvent(Ui ui, Gfx g, float d) {
        if (sim.evNext >= sc.events.size()) return;
        Scenario.Event e = sc.events.get(sim.evNext);
        if (e.at - sim.seconds() > 120) return;
        String s = clock(e.at) + "  ·  " + eventName(e);
        float ts = 12, tw = ui.tw(s, ts, true), x = 12 * d, y = 92 * d, h = 24 * d;
        g.color(0xF21C2330);
        g.fillRoundRect(x, y, tw + 34 * d, h, h / 2);
        float pulse = 0.6f + 0.4f * (float) Math.sin(time * 5);
        g.color(Ui.alpha(Ui.AMBER, pulse));
        g.fillCircle(x + 13 * d, y + h / 2, 4 * d);
        ui.text(s, x + 24 * d, y + h / 2 + 4.5f * d, ts, 0xFFFFFFFF, Gfx.ALIGN_LEFT, true);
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

    /** A tool button: its name (shrunk to fit), a second line, and a bar in the tool's color. */
    private void tile(Ui ui, Gfx g, float x, float y, float w, float h, String label, String sub, int color, boolean sel,
                      boolean enabled, int id, int arg) {
        float d = ui.d;
        boolean pressed = enabled && ui.pressX >= x && ui.pressY >= y && ui.pressX < x + w && ui.pressY < y + h;
        int bg = sel ? Ui.PANEL_SEL : pressed ? 0xFFE2E6EB : Ui.PANEL_BTN;
        int fg = sel ? 0xFFFFFFFF : Ui.PANEL_TEXT, sc2 = sel ? 0xFFC9D1DB : Ui.PANEL_MUTED;
        if (!enabled) {
            bg = (bg & 0x00FFFFFF) | 0x66000000;
            fg = (fg & 0x00FFFFFF) | 0x77000000;
            sc2 = (sc2 & 0x00FFFFFF) | 0x66000000;
            color = (color & 0x00FFFFFF) | 0x55000000;
        }
        g.color(bg);
        g.fillRoundRect(x, y, w, h, 11 * d);
        g.color(color);
        g.fillRoundRect(x + w / 2 - 9 * d, y + h - 7 * d, 18 * d, 3 * d, 1.5f * d);
        float size = 14;
        while (size > 10 && ui.tw(label, size, true) > w - 10 * d) size -= 0.5f;
        ui.text(label, x + w / 2, y + h / 2 - 3 * d, size, fg, Gfx.ALIGN_CENTER, true);
        float ss = 11.5f;
        while (ss > 9 && ui.tw(sub, ss, false) > w - 8 * d) ss -= 0.5f;
        ui.text(sub, x + w / 2, y + h / 2 + 11 * d, ss, sc2, Gfx.ALIGN_CENTER, false);
        if (enabled) ui.hit(x, y, w, h, id, arg);
    }

    /** A tool not unlocked yet: greyed, a padlock and the stars it takes; a tap says how far off it is. */
    private void lockedTile(Ui ui, Gfx g, float x, float y, float w, float h, int kind) {
        float d = ui.d;
        boolean pressed = ui.pressX >= x && ui.pressY >= y && ui.pressX < x + w && ui.pressY < y + h;
        g.color(pressed ? 0xFFE2E6EB : 0xFFE9ECF0);
        g.fillRoundRect(x, y, w, h, 11 * d);
        float size = 13;
        String label = Plan.SHORT[kind];
        while (size > 10 && ui.tw(label, size, true) > w - 10 * d) size -= 0.5f;
        ui.text(label, x + w / 2, y + h / 2 - 3 * d, size, 0xFF9AA3AE, Gfx.ALIGN_CENTER, true);
        String sub = Progress.stars(Progress.TOOL_STARS[kind]);
        float tw = ui.tw(sub, 11, true), lx = x + w / 2 - (tw + 22 * d) / 2;
        Ui.lock(g, lx + 6 * d, y + h / 2 + 7 * d, 5 * d, 0xFF9AA3AE);
        ui.star(lx + 18 * d, y + h / 2 + 7 * d, 5 * d, true, 0xFFC9A43A);
        ui.text(sub, lx + 26 * d, y + h / 2 + 11 * d, 11, 0xFF8A94A0, Gfx.ALIGN_LEFT, true);
        ui.hit(x, y, w, h, A_LOCKED, kind);
    }

    private String hint() {
        if (tool == TOOL_PZ) return "Tap the map where the outbreak starts";
        if (tool == Plan.FENCE) return fenceStarted ? "Now tap where the fence ends (" + (int) Plan.FENCE_MAX + " m at most)" : "Tap where the fence starts, then where it ends";
        if (tool == Plan.CHECKPOINT) return "Tap an exit (a green arrow) for the checkpoint";
        if (tool == Plan.SNIPER) return "Tap a rooftop near a street for the snipers";
        if (tool >= 0) return "Tap the map to place a " + Plan.NAME[tool].toLowerCase() + " (" + Ui.money(Plan.COST[tool]) + ")";
        if (sc.pzHidden) return "Pick one, then tap the map. Patient zero: unknown";
        if (!sc.pzFixed && pzX < 0) return "Pick one, then tap the map. Patient zero: random";
        return "Pick one, then tap the map to place it";
    }

    private static String costText(int k) {
        return k == Plan.FENCE ? Ui.money(Plan.COST[k]) + " / " + (int) Plan.FENCE_STEP + " m" : Ui.money(Plan.COST[k]);
    }

    private void drawPlanSheet(Ui ui, Gfx g, float d) {
        float h = sheetHeight(ui), y = sheet(ui, g, h), pad = 12 * d, gap = 6 * d;
        if (selItem >= 0 && selItem < plan.items.size()) {
            Plan.Item it = plan.items.get(selItem);
            ui.text(Plan.NAME[it.kind], pad, y + 40 * d, 18, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
            ui.text(Plan.WHAT[it.kind], pad, y + 62 * d, 13, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
            float bw = (ui.w - pad * 2 - gap) / 2;
            ui.button(pad, y + 84 * d, bw, 56 * d, "Remove", "+" + Ui.money(it.cost()), Ui.S_LIGHT, true, A_REMOVE, 0);
            ui.button(pad + bw + gap, y + 84 * d, bw, 56 * d, "Keep", null, Ui.S_LIGHT, true, A_KEEP, 0);
        } else {
            ui.text(hint(), pad, y + 32 * d, 12.5f, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
            int[] kinds = tools(false), locked = lockedTools();
            int budget = sc.budget - plan.spent();
            float bw = (ui.w - pad * 2 - gap * 3) / 4, bh = 50 * d, y0 = y + 44 * d;
            int n = kinds.length + 2 + locked.length;
            for (int k = 0; k < n; k++) {
                float bx = pad + (k % 4) * (bw + gap), by = y0 + (k / 4) * (bh + gap);
                if (k >= kinds.length + 2) {
                    int kind = locked[k - kinds.length - 2];
                    lockedTile(ui, g, bx, by, bw, bh, kind);
                } else if (k < kinds.length) {
                    int kind = kinds[k];
                    tile(ui, g, bx, by, bw, bh, Plan.SHORT[kind], costText(kind), kindColor(kind), tool == kind,
                            budget >= Plan.COST[kind] || tool == kind, A_TOOL, kind);
                } else if (k == kinds.length) {
                    tile(ui, g, bx, by, bw, bh, "Patient zero", sc.pzFixed ? "reported" : sc.pzHidden ? "unknown" : pzX < 0 ? "random" : "picked",
                            Ui.ACCENT, tool == TOOL_PZ, !sc.pzFixed && !sc.pzHidden, A_TOOL, TOOL_PZ);
                } else {
                    tile(ui, g, bx, by, bw, bh, "Undo", plan.items.isEmpty() ? "nothing yet" : "last placed", 0xFF9AA3AE, false,
                            !plan.items.isEmpty(), A_UNDO, 0);
                }
            }
        }
        ui.button(pad, ui.h - 66 * d, ui.w - pad * 2, 54 * d, "Start the outbreak", Ui.S_PRIMARY, A_START, 0);
    }

    private void drawToolHint(Ui ui, Gfx g, float d) {
        String s;
        if (tool == Plan.FENCE) s = fenceStarted ? "Tap where the fence ends" : "Tap where the fence starts";
        else if (tool == Plan.CHECKPOINT) s = "Tap an exit for the checkpoint";
        else if (tool == Plan.SNIPER) s = "Tap a rooftop: they fly in, 1 min";
        else if (tool == Plan.POLICE || tool == Plan.ARMY)
            s = "Tap where they should go: in at an exit, " + minSec(reinforceSeconds(tool));
        else s = "Tap the map to place a " + Plan.NAME[tool].toLowerCase();
        float ts = 13, tw = ui.tw(s, ts, true), h = 30 * d, y = ui.h - view.padBottom - h - 26 * d;
        g.color(0xF21C2330);
        g.fillRoundRect((ui.w - tw) / 2 - 14 * d, y, tw + 28 * d, h, h / 2);
        ui.text(s, ui.w / 2f, y + h / 2 + 4.5f * d, ts, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
    }

    private void drawLiveSheet(Ui ui, Gfx g, float d) {
        float h = sheetHeight(ui), y = sheet(ui, g, h), pad = 12 * d, gap = 6 * d;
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
        float ry = sy + segH + gap + 2 * d;
        if (selSquad >= 0 && selSquad < sim.squads && sim.squadAlive[selSquad] > 0) squadCard(ui, g, d, pad, ry);
        else if (selCp >= 0 && selCp < sim.checkpoints) checkpointCard(ui, g, d, pad, ry);
        else if (selZone >= 0 && selZone < sim.zones) zoneCard(ui, g, d, pad, ry);
        else {
            int[] kinds = tools(true);
            float bw = (ui.w - pad * 2 - gap * 2) / 3, bh = 50 * d;
            for (int k = 0; k < kinds.length; k++) {
                int kind = kinds[k];
                String sub = costText(kind);
                if (Sim.REINFORCE_SECONDS[kind] > 0) sub += "  ·  " + minSec(reinforceSeconds(kind));
                tile(ui, g, pad + (k % 3) * (bw + gap), ry + (k / 3) * (bh + gap), bw, bh, Plan.SHORT[kind], sub, kindColor(kind),
                        tool == kind, sim.budget >= Plan.COST[kind] || tool == kind, A_TOOL, kind);
            }
        }
    }

    /** A meter with a label and a percentage. */
    private void meter(Ui ui, Gfx g, float x, float y, float w, String label, float share, int color) {
        float d = ui.d;
        ui.text(label, x, y + 4 * d, 11.5f, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, true);
        float lx = x + 56 * d, bw = w - 56 * d - 40 * d;
        g.color(Ui.PANEL_LINE);
        g.fillRoundRect(lx, y - 3 * d, bw, 7 * d, 3.5f * d);
        g.color(color);
        g.fillRoundRect(lx, y - 3 * d, Math.max(7 * d, bw * Math.max(0, Math.min(1, share))), 7 * d, 3.5f * d);
        ui.text(Math.round(share * 100) + "%", x + w, y + 4 * d, 11.5f, Ui.PANEL_TEXT, Gfx.ALIGN_RIGHT, true);
    }

    private void cardButtons(Ui ui, float d, float pad, float y, boolean resupply, int squad) {
        float gap = 6 * d, bw = (ui.w - pad * 2 - gap) / 2, bh = 46 * d;
        if (resupply) {
            boolean truck = false;
            for (int v = 0; v < Sim.MAX_VEH; v++) truck |= sim.vType[v] == Sim.V_TRUCK && sim.vTarget[v] == squad;
            ui.button(pad, y, bw, bh, truck ? "Truck on the way" : "Resupply", truck ? "ammunition coming" : Ui.money(Sim.RESUPPLY_COST) + " · a truck",
                    Ui.S_LIGHT, !truck && sim.budget >= Sim.RESUPPLY_COST, A_RESUPPLY, squad);
            ui.button(pad + bw + gap, y, bw, bh, "Done", Ui.S_LIGHT, A_DONE, 0);
        } else ui.button(pad, y, ui.w - pad * 2, bh, "Done", Ui.S_LIGHT, A_DONE, 0);
    }

    private void squadCard(Ui ui, Gfx g, float d, float pad, float y) {
        int s = selSquad;
        boolean sniper = sim.squadKind[s] == Sim.SNIPER;
        ui.text(squadName(sim, s) + "  ·  " + sim.squadAlive[s] + " of " + sim.squadSize[s], pad, y + 16 * d, 15, Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
        String sub = sniper ? "On a rooftop, " + (int) Sim.RANGE[Sim.SNIPER] + " m range: they hold it"
                : !sim.squadReady[s] && sim.squadMoving[s] ? "Finding the way there..." : "Tap the map to send them there";
        ui.text(sub, pad, y + 34 * d, 12.5f, Ui.PANEL_MUTED, Gfx.ALIGN_LEFT, false);
        float share = sim.squadAmmoMax[s] == 0 ? 0 : sim.squadAmmo[s] / (float) sim.squadAmmoMax[s];
        meter(ui, g, pad, y + 52 * d, ui.w - pad * 2, "Ammo", share, share < 0.25f ? Ui.ACCENT : share < 0.5f ? Ui.AMBER : Ui.GREEN);
        cardButtons(ui, d, pad, y + 64 * d, true, s);
    }

    private static final String[] EDGE = {"north", "east", "south", "west"};

    private void checkpointCard(Ui ui, Gfx g, float d, float pad, float y) {
        int c = selCp, s = sim.cpSquad[c];
        boolean manned = sim.manned(c);
        ui.text("Checkpoint " + (c + 1) + "  ·  " + EDGE[town.exits.get(sim.cpExit[c]).edge] + " exit", pad, y + 16 * d, 15,
                Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
        String sub = !manned ? (sim.exitClosed[sim.cpExit[c]] ? "The road is closed" : "Overrun: people leave unscreened")
                : sim.squadAlive[s] + " of " + sim.squadSize[s] + " staff  ·  " + sim.queued(c) + " in line  ·  "
                + Ui.thousands(sim.cpScreened[c]) + " screened  ·  " + sim.cpStopped[c] + " stopped";
        ui.text(sub, pad, y + 34 * d, 12.5f, manned ? Ui.PANEL_MUTED : Ui.ACCENT, Gfx.ALIGN_LEFT, false);
        float share = sim.squadAmmoMax[s] == 0 ? 0 : sim.squadAmmo[s] / (float) sim.squadAmmoMax[s];
        meter(ui, g, pad, y + 52 * d, ui.w - pad * 2, "Ammo", share, share < 0.25f ? Ui.ACCENT : share < 0.5f ? Ui.AMBER : Ui.GREEN);
        cardButtons(ui, d, pad, y + 64 * d, manned, s);
    }

    private void zoneCard(Ui ui, Gfx g, float d, float pad, float y) {
        int z = selZone, s = sim.zoneGuard[z], v = sim.zoneBus[z];
        String status = sim.zoneStatus[z] == Sim.ZONE_BREACHED ? "  ·  zombies inside!" : sim.zoneStatus[z] == Sim.ZONE_FULL ? "  ·  full" : "";
        ui.text("Safe zone " + (z + 1) + "  ·  " + sim.zoneCount[z] + " of " + Sim.ZONE_CAPACITY + status, pad, y + 16 * d, 15,
                sim.zoneStatus[z] == Sim.ZONE_BREACHED ? Ui.ACCENT : Ui.PANEL_TEXT, Gfx.ALIGN_LEFT, true);
        String bus = v < 0 ? "no bus" : sim.vState[v] == 0 ? (sim.zoneCount[z] >= 10 ? "bus boarding" : "bus waiting")
                : sim.vState[v] == 1 ? "bus out with " + (sim.vLoad[v] + sim.vCarr[v]) : "bus coming back";
        String guards = s >= 0 && sim.squadAlive[s] > 0 ? sim.squadAlive[s] + " of " + sim.squadSize[s] + " guards" : "no guards left";
        ui.text(guards + "  ·  " + bus + "  ·  " + Ui.thousands(sim.zoneBused[z]) + " taken out", pad, y + 34 * d, 12.5f, Ui.PANEL_MUTED,
                Gfx.ALIGN_LEFT, false);
        meter(ui, g, pad, y + 52 * d, ui.w - pad * 2, "Places", sim.zoneCount[z] / (float) Sim.ZONE_CAPACITY, Ui.BLUE);
        cardButtons(ui, d, pad, y + 64 * d, s >= 0 && sim.squadAlive[s] > 0, Math.max(0, s));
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

    private void deselect() {
        selItem = selSquad = selCp = selZone = -1;
    }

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
                fenceStarted = false;
                deselect();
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
            case A_RESUPPLY:
                if (sim != null) {
                    sim.command(Sim.C_RESUPPLY, arg, 0, 0);
                    game.toast("A supply truck is on its way");
                    game.buzz(10);
                }
                break;
            case A_DONE:
                deselect();
                break;
            case A_LOCKED: {
                int need = Progress.TOOL_STARS[arg] - game.progress.totalStars();
                game.toast(Plan.NAME[arg] + "s unlock at " + Progress.stars(Progress.TOOL_STARS[arg])
                        + (need > 0 ? ": " + need + " more to go" : ": you have them now, next game"));
                break;
            }
            default:
                game.unhandled++;
        }
    }

    void start() {
        if (plan.items.isEmpty() && !game.startedEmptyOnce) {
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
        fenceStarted = false;
        deselect();
        speed = 1;
        acc = 0;
        view.padBottom = sheetHeight(game.ui);
        if (view.zoom <= view.minZoom() * 1.05f) fitted = false; // zoomed right out: fit the town between the new bars
        game.toast("The outbreak has begun");
        game.autosave();
    }

    /** A fence's two taps: the first end, then the second (which places it). True when it's placed. */
    private boolean fenceTap(float wx, float wy, boolean live) {
        if (!fenceStarted) {
            if (wx < 0 || wy < 0 || wx >= town.sizeM() || wy >= town.sizeM()) {
                game.toast("Outside the area");
                return false;
            }
            fenceStarted = true;
            fenceX = wx;
            fenceY = wy;
            return false;
        }
        // too long: cut it to the longest a fence can be, toward the tap
        float dx = wx - fenceX, dy = wy - fenceY, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len > Plan.FENCE_MAX) {
            wx = fenceX + dx / len * Plan.FENCE_MAX;
            wy = fenceY + dy / len * Plan.FENCE_MAX;
        }
        String why = Plan.invalidFence(town, fenceX, fenceY, wx, wy, live ? -1 : pzX, live ? -1 : pzY);
        if (why != null) {
            game.toast(why);
            if (len < 4) return false;
            fenceStarted = false;
            return false;
        }
        int cost = Plan.fenceCost(fenceX, fenceY, wx, wy);
        int budget = live ? sim.budget : sc.budget - plan.spent();
        if (cost > budget) {
            game.toast("Not enough money left: that fence is " + Ui.money(cost));
            fenceStarted = false;
            return false;
        }
        if (live) sim.command(Sim.C_FENCE, 0, fenceX, fenceY, wx, wy);
        else plan.items.add(new Plan.Item(Plan.FENCE, fenceX, fenceY, wx, wy));
        fenceStarted = false;
        game.buzz(10);
        return true;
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
                    if ((it.kind == Plan.POLICE || it.kind == Plan.ARMY || it.kind == Plan.ZONE || it.kind == Plan.SNIPER || it.kind == Plan.DEPOT)
                            && Plan.d2(it.x, it.y, wx, wy) < Plan.PZ_CLEAR * Plan.PZ_CLEAR) {
                        game.toast("Too close to your " + Plan.NAME[it.kind].toLowerCase());
                        return;
                    }
                pzX = plan.pzX = wx;
                pzY = plan.pzY = wy;
                tool = -1;
                game.toast("Patient zero picked");
                return;
            }
            if (tool == Plan.FENCE) {
                fenceTap(wx, wy, false);
                return;
            }
            if (tool >= 0) {
                if (sc.budget - plan.spent() < Plan.COST[tool]) {
                    game.toast("Not enough money left");
                    return;
                }
                float[] p = Plan.snap(town, tool, wx, wy);
                String why = Plan.invalid(town, tool, p[0], p[1], plan.items, null, 0, pzX, pzY);
                if (why != null) {
                    game.toast(why);
                    return;
                }
                plan.items.add(new Plan.Item(tool, p[0], p[1]));
                game.buzz(10);
                if (sc.budget - plan.spent() < Plan.COST[tool]) tool = -1;
                return;
            }
            // pick a placed item
            int best = -1;
            float bd = (28 * d) * (28 * d);
            for (int k = 0; k < plan.items.size(); k++) {
                Plan.Item it = plan.items.get(k);
                float dd = segDist2(sx, sy, view.sx(it.x), view.sy(it.y), view.sx(it.x2), view.sy(it.y2));
                if (dd < bd) {
                    bd = dd;
                    best = k;
                }
            }
            selItem = best;
            return;
        }
        // live
        if (tool >= 0) {
            liveTap(wx, wy);
            return;
        }
        // a squad?
        int best = -1;
        float bd = (30 * d) * (30 * d);
        for (int i = 0; i < sim.n; i++) {
            if (sim.kind[i] < Sim.POLICE || sim.squadOf[i] < 0 || sim.squadRole[sim.squadOf[i]] != Sim.ROLE_FIELD) continue;
            float dx = view.sx(sim.x[i]) - sx, dy = view.sy(sim.y[i]) - (sy + 22 * d);
            float dx2 = view.sx(sim.x[i]) - sx, dy2 = view.sy(sim.y[i]) - sy;
            float dd = Math.min(dx * dx + dy * dy, dx2 * dx2 + dy2 * dy2);
            if (dd < bd) {
                bd = dd;
                best = sim.squadOf[i];
            }
        }
        if (best >= 0 && best != selSquad) {
            deselect();
            selSquad = best;
            return;
        }
        if (selSquad >= 0 && sim.squadKind[selSquad] != Sim.SNIPER) {
            if (town.solidAt(wx, wy) || town.reach[town.cellAt(wx, wy)] == 0) {
                game.toast("They can't get there");
                return;
            }
            sim.command(Sim.C_MOVE, selSquad, wx, wy);
            game.toast(squadName(sim, selSquad) + " on the way");
            selSquad = -1;
            return;
        }
        // a checkpoint or a safe zone?
        int cp = -1, zone = -1;
        bd = (28 * d) * (28 * d);
        for (int c = 0; c < sim.checkpoints; c++) {
            float dx = view.sx(sim.cpX[c]) - sx, dy = view.sy(sim.cpY[c]) - sy;
            if (dx * dx + dy * dy < bd) {
                bd = dx * dx + dy * dy;
                cp = c;
            }
        }
        for (int z = 0; z < sim.zones && cp < 0; z++) {
            float dx = view.sx(sim.zoneX[z]) - sx, dy = view.sy(sim.zoneY[z]) - sy;
            float r = Math.max(28 * d, Sim.ZONE_RADIUS * view.zoom);
            if (dx * dx + dy * dy < r * r) zone = z;
        }
        deselect();
        selCp = cp;
        selZone = zone;
    }

    private void liveTap(float wx, float wy) {
        int kind = tool;
        if (kind == Plan.FENCE) {
            if (fenceTap(wx, wy, true)) tool = -1;
            return;
        }
        if (sim.budget < Plan.COST[kind]) {
            game.toast("Not enough money left");
            tool = -1;
            return;
        }
        float[] p = Plan.snap(town, kind, wx, wy);
        String why = Plan.invalid(town, kind, p[0], p[1], null, null, 0);
        if (why == null && kind == Plan.ROADBLOCK)
            for (int r = 0; r < sim.roadblocks; r++)
                if (sim.rbHp[r] > 0 && Plan.d2(sim.rbX[r], sim.rbY[r], p[0], p[1]) < 14 * 14) why = "Too close to another roadblock";
        if (why == null && kind == Plan.CHECKPOINT) {
            int e = Plan.exitNear(town, p[0], p[1]);
            if (sim.exitClosed[e]) why = "That road is closed";
            else if (sim.exitCp[e] != 0 && sim.manned(sim.exitCp[e] - 1)) why = "That exit has a checkpoint";
        }
        if (why == null && kind != Plan.SNIPER && kind != Plan.CHECKPOINT && sim.blockedAt(p[0], p[1])) why = "Something's in the way";
        if (why != null) {
            game.toast(why);
            return;
        }
        sim.command(Sim.commandFor(kind), 0, p[0], p[1]);
        game.buzz(10);
        if (Sim.REINFORCE_SECONDS[kind] > 0)
            game.toast(Plan.NAME[kind] + " called in: there about " + clock(sim.seconds() + reinforceSeconds(kind)));
        if (sim.budget - Plan.COST[kind] < Plan.COST[kind] || kind == Plan.CHECKPOINT || Sim.REINFORCE_SECONDS[kind] > 0) tool = -1;
    }

    /** Squared distance from a point to a segment (screen pixels). */
    static float segDist2(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        float t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2));
        float qx = ax + dx * t - px, qy = ay + dy * t - py;
        return qx * qx + qy * qy;
    }

    /** Back: close what's open, else pause. Always handled. */
    boolean back() {
        if (menuOpen) {
            menuOpen = false;
            confirmEnd = false;
        } else if (fenceStarted) fenceStarted = false;
        else if (tool >= 0) tool = -1;
        else if (selItem >= 0 || selSquad >= 0 || selCp >= 0 || selZone >= 0) deselect();
        else menuOpen = true;
        return true;
    }
}
