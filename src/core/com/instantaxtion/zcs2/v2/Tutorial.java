package com.instantaxtion.zcs2.v2;

/**
 * The guided first stage: a few steps, each lighting up one part of the screen with a card that says what to do:
 * draw a haven, give it a gate, put riflemen on a roof, buy an air drop, press Ready, then the speeds and abilities.
 * It waits for the player to do each thing (the rest of the screen is dimmed and takes no taps), can be skipped at
 * any step, and can be taken again from Help or Settings.
 */
final class Tutorial {
    static final int WELCOME = 0, HAVEN_TOOL = 1, DRAW = 2, GATE = 3, UNITS_TAB = 4, RIFLE_TOOL = 5, PLACE = 6, LOADOUT = 7,
            BUY = 8, READY = 9, SPEED = 10, ABILITY = 11, DONE = 12;
    static final int A_NEXT = 60, A_SKIP = 61;

    int step = WELCOME;
    private float stepAt, now;

    boolean active() {
        return step < DONE;
    }

    private void go(int s) {
        step = s;
        stepAt = now;
    }

    /** Moves on when the player has done what the step asks (each frame, and after a tap or a drag). */
    void update(Play p, float dt) {
        now += dt;
        changed(p);
    }

    void changed(Play p) {
        switch (step) {
            case HAVEN_TOOL: if (p.tool == Play.T_HAVEN) go(DRAW); break;
            case DRAW: if (!p.plan.havens.isEmpty()) go(GATE); break;
            case GATE: {
                boolean gate = false;
                for (int h = 0; h < p.lay.hN; h++) if (p.lay.hGates[h] > 0) gate = true;
                if (gate) go(UNITS_TAB);
                else if (p.plan.havens.isEmpty()) go(HAVEN_TOOL);
                break;
            }
            case UNITS_TAB: if (p.tab == 1) go(RIFLE_TOOL); break;
            case RIFLE_TOOL: if (p.tool == Play.T_UNIT) go(PLACE); break;
            case PLACE:
                if (p.plan.countUnits(Rules.RIFLEMEN) > 0) go(LOADOUT);
                else if (p.tool != Play.T_UNIT) go(p.tab == 1 ? RIFLE_TOOL : UNITS_TAB);
                break;
            case LOADOUT: if (p.loadoutOpen) go(BUY); break;
            case BUY: if (!p.loadoutOpen) go(READY); break;
            case READY: if (p.sim != null) go(SPEED); break;
            default:
        }
    }

    /** A button the tour handles: Next, Skip. True if it was the tour's. */
    boolean action(Game game, Play p, int id, int arg) {
        if (id == A_SKIP) {
            step = DONE;
            game.tutorialDone(true);
            return true;
        }
        if (id == A_NEXT) {
            if (step == WELCOME) go(HAVEN_TOOL);
            else if (step == SPEED) go(ABILITY);
            else if (step == ABILITY) {
                step = DONE;
                game.tutorialDone(false);
            }
            return true;
        }
        return false;
    }

    private float hx, hy, hw, hh;

    /** Points at the target drawn with this id (and arg, or any if arg < 0): false if it isn't on screen. */
    private boolean target(Ui ui, int id, int arg) {
        int k = ui.indexOf(id, arg);
        if (k < 0) return false;
        hx = ui.rx(k);
        hy = ui.ry(k);
        hw = ui.rw(k);
        hh = ui.rh(k);
        return true;
    }

    void draw(Ui ui, Gfx g, Play p) {
        if (p.readyWarn) return;
        float d = ui.d;
        float t = Ui.easeOut((now - stepAt) / 0.3f);
        ui.layer();
        boolean hole = true, mapOpen = false, next = false;
        String title, body, wait = "", nextLabel = "Next";
        switch (step) {
            case WELCOME:
                hole = false;
                title = "Your first stage";
                body = "An outbreak will start somewhere in town when you press Ready. Wall people in, put guns on the "
                        + "roofs, and save as many as you can. This short tour shows you how.";
                next = true;
                nextLabel = "Show me";
                break;
            case HAVEN_TOOL:
                hole = target(ui, Play.A_TOOL, Play.T_HAVEN);
                title = "Havens";
                body = "A haven is a walled area. People inside are safe while its walls hold. Tap Haven.";
                wait = "Tap Haven";
                break;
            case DRAW:
                hole = false;
                mapOpen = true;
                title = "Draw it";
                body = "Drag a loop with your finger round a few blocks with houses in them. Pinch with two fingers to "
                        + "move the map.";
                wait = "Drag a loop";
                break;
            case GATE:
                hole = false;
                mapOpen = true;
                title = "Add a gate";
                body = "Without a gate nobody outside can get in. Tap the haven's wall to put a gate there.";
                wait = "Tap the wall";
                break;
            case UNITS_TAB:
                hole = target(ui, Play.A_TAB, 1);
                title = "Units";
                body = "Now something to shoot with. Tap Units.";
                wait = "Tap Units";
                break;
            case RIFLE_TOOL:
                hole = target(ui, Play.A_TOOL, Play.T_UNIT);
                title = "Riflemen";
                body = "Riflemen go on a building. A bigger building reaches farther. Tap Riflemen.";
                wait = "Tap Riflemen";
                break;
            case PLACE:
                hole = false;
                mapOpen = true;
                title = "On a roof";
                body = "Tap a building inside your haven, near its wall: there they reload for free.";
                wait = "Tap a building";
                break;
            case LOADOUT:
                hole = target(ui, Play.A_LOADOUT, -1);
                title = "Skill points";
                body = "Skill points buy abilities to call in during the battle. Tap Loadout.";
                wait = "Tap Loadout";
                break;
            case BUY:
                hole = target(ui, Play.A_LV, Rules.AB_DROP * 2 + 1);
                if (p.plan.abilities[Rules.AB_DROP] > 0 || !hole) hole = target(ui, Play.A_LOADOUT_DONE, -1);
                title = p.plan.abilities[Rules.AB_DROP] > 0 ? "Done" : "An air drop";
                body = p.plan.abilities[Rules.AB_DROP] > 0 ? "Points left over are lost when the battle starts. Tap Done."
                        : "Tap + by Air drop: twenty troopers you can drop anywhere.";
                wait = p.plan.abilities[Rules.AB_DROP] > 0 ? "Tap Done" : "Tap +";
                break;
            case READY:
                hole = target(ui, Play.A_READY, -1);
                title = "Ready?";
                body = "Add more if you like: more riflemen, a second gate, a lane. Then start the outbreak.";
                wait = "Tap Ready";
                break;
            case SPEED: {
                float x0 = 1e9f, y0 = 1e9f, x1 = -1e9f, y1 = -1e9f;
                for (int s = 0; s <= 4; s++) {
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
                body = "Pause, ½×, 1×, 2× and 4×. You can call in abilities while paused. Zombies get tougher every minute.";
                next = true;
                break;
            }
            default: {
                hole = target(ui, Play.A_ABILITY, Rules.AB_DROP);
                title = "Abilities";
                body = "Tap Air drop, then the map where the zombies are. Tap your riflemen to see how they're doing. "
                        + "Good luck!";
                next = true;
                nextLabel = "Got it";
            }
        }
        int dim = Ui.alpha(0xB0000000, t);
        float m = 6 * d;
        if (hole) {
            float x0 = hx - m, y0 = hy - m, x1 = hx + hw + m, y1 = hy + hh + m;
            g.color(dim);
            g.fillRect(0, 0, ui.w, y0);
            g.fillRect(0, y1, ui.w, ui.h - y1);
            g.fillRect(0, y0, x0, y1 - y0);
            g.fillRect(x1, y0, ui.w - x1, y1 - y0);
            ui.hit(0, 0, ui.w, y0, -1, 0);
            ui.hit(0, y1, ui.w, ui.h - y1, -1, 0);
            ui.hit(0, y0, x0, y1 - y0, -1, 0);
            ui.hit(x1, y0, ui.w - x1, y1 - y0, -1, 0);
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 5);
            g.color(Ui.alpha(Ui.STAR, 0.6f + 0.4f * pulse));
            g.strokeRoundRect(x0, y0, x1 - x0, y1 - y0, 14 * d, (2.5f + pulse) * d);
        } else if (mapOpen) {
            float top = p.topBar(ui), bottom = ui.h - p.sheetHeight(ui);
            g.color(dim);
            g.fillRect(0, 0, ui.w, top);
            g.fillRect(0, bottom, ui.w, ui.h - bottom);
            ui.hit(0, 0, ui.w, top, -1, 0);
            ui.hit(0, bottom, ui.w, ui.h - bottom, -1, 0);
        } else {
            g.color(dim);
            g.fillRect(0, 0, ui.w, ui.h);
            ui.hit(0, 0, ui.w, ui.h, -1, 0);
        }
        // the card: over the bottom sheet while the map is open; else clear of what it points at
        float cw = Math.min(ui.w - 32 * d, 380 * d), cx = (ui.w - cw) / 2, pad = 18 * d;
        float bodyH = ui.paraHeight(body, cw - pad * 2, Ui.T_BODY, false);
        float ch = pad + 26 * d * ui.textScale + 8 * d + bodyH + 12 * d + 48 * d + pad;
        float cy;
        if (!hole && !mapOpen) cy = (ui.h - ch) / 2;
        else if (mapOpen) cy = ui.h - ui.bottom - ch - 12 * d;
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
        String counter = (Math.min(step, ABILITY) + 1) + " of " + (ABILITY + 1);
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
            ui.box(cx + pad + skipW, cx + cw - pad);
            ui.textFit(wait, cx + cw - pad, bY + bh / 2 + 5 * d, cw - pad * 2 - skipW - 8 * d, Ui.T_LABEL, Ui.alpha(Ui.STAR, 0.6f + 0.4f * pulse), Gfx.ALIGN_RIGHT, true);
            ui.unbox();
        }
    }
}
