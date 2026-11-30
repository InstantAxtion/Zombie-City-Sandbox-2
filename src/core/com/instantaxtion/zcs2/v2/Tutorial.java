package com.instantaxtion.zcs2.v2;

/**
 * The first-time tour, on the first mission: a few steps, each lighting up one part of the screen with a card that
 * says what it is and what to do: the tools, placing a squad, Start, the speed controls, and orders. It waits for the
 * player to do each thing (the rest of the screen is dimmed and doesn't take taps), can be skipped at any step, and
 * can be played again from Help.
 */
final class Tutorial {
    static final int WELCOME = 0, TOOLS = 1, PLACE = 2, START = 3, SPEED = 4, ORDERS = 5, DONE = 6;
    static final int A_NEXT = 60, A_SKIP = 61;

    int step = WELCOME;
    private float stepAt, now;
    private int placedBefore;

    boolean active() {
        return step < DONE;
    }

    private void go(int s, Play p) {
        step = s;
        stepAt = now;
        if (s == PLACE) placedBefore = count(p, Plan.POLICE);
    }

    private static int count(Play p, int kind) {
        int n = 0;
        for (Plan.Item it : p.plan.items) if (it.kind == kind) n++;
        return n;
    }

    /** Moves on when the player has done what the step asks. */
    void update(Play p, float dt) {
        now += dt;
        switch (step) {
            case TOOLS: if (p.tool == Plan.POLICE) go(PLACE, p); break;
            case PLACE:
                if (count(p, Plan.POLICE) > placedBefore) go(START, p);
                else if (p.tool != Plan.POLICE && p.sim == null) go(TOOLS, p);
                break;
            case START: if (p.sim != null) go(SPEED, p); break;
            default:
        }
    }

    /** A button the tour handles: Next, Skip; and the speed buttons move it on. True if it was the tour's. */
    boolean action(Game game, Play p, int id, int arg) {
        if (id == A_SKIP) {
            step = DONE;
            game.tutorialDone(true);
            return true;
        }
        if (id == A_NEXT) {
            if (step == WELCOME) go(TOOLS, p);
            else if (step == SPEED) go(ORDERS, p);
            else if (step == ORDERS) {
                step = DONE;
                game.tutorialDone(false);
            }
            return true;
        }
        if (id == Play.A_SPEED && step == SPEED) go(ORDERS, p);
        return false;
    }

    /** Draws the tour over the game (after everything else, so its dimming and buttons are on top). */
    void draw(Ui ui, Gfx g, Play p) {
        float d = ui.d;
        float t = Ui.easeOut((now - stepAt) / 0.3f);
        ui.layer();
        // what the step points at
        float hx = 0, hy = 0, hw = 0, hh = 0;
        boolean hole = true, mapOpen = false;
        String title, body;
        boolean next = false;
        String nextLabel = "Next";
        switch (step) {
            case WELCOME:
                hole = false;
                title = "Your first operation";
                body = "An outbreak is about to start in town. Keep people alive, and stop the infection getting out. "
                        + "This short tour shows you the controls.";
                next = true;
                nextLabel = "Show me";
                break;
            case TOOLS: {
                int k = ui.indexOf(Play.A_TOOL, Plan.POLICE);
                if (k >= 0) {
                    hx = ui.rx(k);
                    hy = ui.ry(k);
                    hw = ui.rw(k);
                    hh = ui.rh(k);
                } else hole = false;
                title = "Your tools";
                body = "Each one costs money from your budget, top right. Tap Police to pick a police squad.";
                break;
            }
            case PLACE:
                hole = false;
                mapOpen = true;
                title = "Post the squad";
                body = "Tap the map to post it. The red ring is patient zero: squads can't go that close, so pick a street "
                        + "just outside it.";
                break;
            case START: {
                int k = ui.indexOf(Play.A_START, -1);
                if (k >= 0) {
                    hx = ui.rx(k);
                    hy = ui.ry(k);
                    hw = ui.rw(k);
                    hh = ui.rh(k);
                } else hole = false;
                title = "Ready?";
                body = "Add more if you like: checkpoints at the exits stop the infected leaving. Then start the outbreak.";
                break;
            }
            case SPEED: {
                float x0 = 1e9f, y0 = 1e9f, x1 = -1e9f, y1 = -1e9f;
                for (int s : new int[]{0, 1, 2, 4}) {
                    int k = ui.indexOf(Play.A_SPEED, s);
                    if (k < 0) continue;
                    x0 = Math.min(x0, ui.rx(k));
                    y0 = Math.min(y0, ui.ry(k));
                    x1 = Math.max(x1, ui.rx(k) + ui.rw(k));
                    y1 = Math.max(y1, ui.ry(k) + ui.rh(k));
                }
                if (x1 > x0) {
                    hx = x0;
                    hy = y0;
                    hw = x1 - x0;
                    hh = y1 - y0;
                } else hole = false;
                title = "The clock";
                body = "Pause, 1x, 2x and 4x. Pause any time to think. Try 2x.";
                next = true;
                break;
            }
            default: {
                int k = ui.indexOf(Play.A_ALARM, -1);
                if (k >= 0) {
                    hx = ui.rx(k);
                    hy = ui.ry(k);
                    hw = ui.rw(k);
                    hh = ui.rh(k);
                } else hole = false;
                title = "Orders";
                body = "Tap a squad's badge, then tap the map to send it. Once the outbreak is confirmed you can sound the "
                        + "alarm: everyone leaves town. Good luck!";
                next = true;
                nextLabel = "Got it";
            }
        }
        int dim = Ui.alpha(0xB0000000, t);
        float m = 6 * d;
        if (step == START && hole) {
            // everything stays open (more can be placed): only Start is pointed at
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 5);
            g.color(Ui.alpha(Ui.STAR, 0.6f + 0.4f * pulse));
            g.strokeRoundRect(hx - m, hy - m, hw + m * 2, hh + m * 2, 14 * d, (2.5f + pulse) * d);
            hole = false;
            mapOpen = true;
            dim = 0;
        }
        if (hole) {
            float x0 = hx - m, y0 = hy - m, x1 = hx + hw + m, y1 = hy + hh + m;
            g.color(dim);
            g.fillRect(0, 0, ui.w, y0);
            g.fillRect(0, y1, ui.w, ui.h - y1);
            g.fillRect(0, y0, x0, y1 - y0);
            g.fillRect(x1, y0, ui.w - x1, y1 - y0);
            // the rest takes no taps
            ui.hit(0, 0, ui.w, y0, -1, 0);
            ui.hit(0, y1, ui.w, ui.h - y1, -1, 0);
            ui.hit(0, y0, x0, y1 - y0, -1, 0);
            ui.hit(x1, y0, ui.w - x1, y1 - y0, -1, 0);
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 5);
            g.color(Ui.alpha(Ui.STAR, 0.6f + 0.4f * pulse));
            g.strokeRoundRect(x0, y0, x1 - x0, y1 - y0, 14 * d, (2.5f + pulse) * d);
        } else if (mapOpen) {
            // the map stays open: the bars are dimmed and closed
            float top = p.topBar(ui), bottom = ui.h - p.sheetHeight(ui);
            if (step != START) {
                g.color(dim);
                g.fillRect(0, 0, ui.w, top);
                g.fillRect(0, bottom, ui.w, ui.h - bottom);
                ui.hit(0, 0, ui.w, top, -1, 0);
                ui.hit(0, bottom, ui.w, ui.h - bottom, -1, 0);
            }
            if (step == PLACE && p.pzX >= 0) {
                float x = p.view.sx(p.pzX), y = p.view.sy(p.pzY);
                float r = Plan.PZ_CLEAR * p.view.zoom + 24 * d + 6 * d * (float) Math.sin(now * 4);
                g.color(Ui.alpha(Ui.STAR, 0.9f));
                g.strokeCircle(x, y, r, 3 * d);
            }
        } else {
            g.color(dim);
            g.fillRect(0, 0, ui.w, ui.h);
            ui.hit(0, 0, ui.w, ui.h, -1, 0);
        }
        // the card: above what it points at if that's low on the screen, else below
        float cw = Math.min(ui.w - 32 * d, 380 * d), cx = (ui.w - cw) / 2, pad = 18 * d;
        float bodyH = ui.paraHeight(body, cw - pad * 2, Ui.T_BODY, false);
        float ch = pad + 26 * d * ui.textScale + 8 * d + bodyH + 12 * d + 48 * d + pad;
        float cy;
        if (!hole && !mapOpen) cy = (ui.h - ch) / 2;
        else if (mapOpen) {
            // placing: over the tools (closed for now), so the whole map is free; else at the top of the map
            cy = step == PLACE ? ui.h - ui.bottom - ch - 12 * d : p.topBar(ui) + 14 * d;
        }
        else if (hy + hh / 2 > ui.h / 2) cy = Math.max(ui.top + 12 * d, hy - m - 14 * d - ch);
        else cy = Math.min(ui.h - ch - 12 * d, hy + hh + m + 14 * d);
        cy += (1 - t) * 16 * d;
        ui.shadow(cx, cy, cw, ch, 18 * d, 2);
        g.color(Ui.alpha(Ui.BG2, Math.max(0.2f, t)));
        g.fillRoundRect(cx, cy, cw, ch, 18 * d);
        g.color(Ui.STAR);
        g.fillRoundRect(cx, cy + 16 * d, 4 * d, 26 * d, 2 * d);
        ui.hit(cx, cy, cw, ch, -1, 0);
        ui.box(cx + pad, cx + cw - pad);
        String counter = (Math.min(step, ORDERS) + 1) + " of " + (ORDERS + 1);
        float cntW = ui.tw(counter, Ui.T_TINY, true);
        ui.textFit(title, cx + pad, cy + pad + 18 * d * ui.textScale, cw - pad * 2 - cntW - 10 * d, Ui.T_H1, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.text(counter, cx + cw - pad, cy + pad + 16 * d * ui.textScale, Ui.T_TINY, Ui.MUTED, Gfx.ALIGN_RIGHT, true);
        float by = cy + pad + 26 * d * ui.textScale + 8 * d;
        ui.para(body, cx + pad, by + 14 * d * ui.textScale, cw - pad * 2, Ui.T_BODY, Ui.BODY, false);
        ui.unbox();
        float bh = 44 * d, bY = cy + ch - pad - bh;
        float skipW = Math.max(96 * d, ui.tw("Skip tour", 15, true) + 24 * d);
        ui.button(cx + pad - 8 * d, bY, skipW, bh, "Skip tour", Ui.S_GHOST, A_SKIP, 0);
        if (next) {
            float nw = Math.max(110 * d, ui.tw(nextLabel, 15, true) + 32 * d);
            ui.button(cx + cw - pad - nw, bY, nw, bh, nextLabel, Ui.S_PRIMARY, A_NEXT, 0);
        } else {
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 5);
            String wait = step == TOOLS ? "Tap Police" : step == PLACE ? "Tap the map" : "Tap Start";
            ui.text(wait, cx + cw - pad, bY + bh / 2 + 5 * d, Ui.T_LABEL, Ui.alpha(Ui.STAR, 0.6f + 0.4f * pulse), Gfx.ALIGN_RIGHT, true);
        }
    }
}
