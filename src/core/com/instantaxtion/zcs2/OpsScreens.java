package com.instantaxtion.zcs2;

/**
 * Ops' interface: the Scenarios dropdown and the briefing (intro, goal, time limit, your best), the challenge
 * modifiers, the objective tracker over the map (the scenario's goal and clock, the side missions), the notes a
 * medal or a mission gives (through Game.toast, so they follow the Pop-ups setting: to the alerts bell unless it is
 * All), the end card with its stars, medals and celebration, and the Records screen of personal bests. Kept apart
 * from Game like BaseScreens. Everything it changes in a world goes through Actions.ops.
 *
 * Personal bests live in the phone's preferences: ops.best.<scenario> = "stars,minutes" and ops.medal.<n> = how many
 * games earned it. A record, never an unlock: everything is open from the start.
 *
 * The Containment missions (Ops.CONTAIN) share all of it: their own dropdown and briefing (budget, goal, map,
 * patient zero), the same end card as a debrief (lives saved, money left, time and score), and their best
 * score kept as ct.score.<mission>.
 */
final class OpsScreens {
    private final Game g0;
    /** The scenario picked from the dropdown (an index into Ops.SCENARIOS). */
    int pick;
    /** The modifiers chosen for the next game (Ops.M_*), and side missions in an open sandbox. */
    int mods;
    boolean missions = true;
    /** The screen shows the records rather than a briefing. */
    boolean records;
    /** The briefing is a containment mission's (cpick: an index into Ops.CONTAIN). */
    boolean contain;
    int cpick;
    private int prevBest;
    private World recorded, celebrated;
    private long endShownAt;
    private boolean newBest;

    OpsScreens(Game game) {
        g0 = game;
    }

    boolean on() {
        World w = g0.w;
        return w != null && w.ops.enabled && g0.replay == null;
    }

    // ------------------------------------------------------------------ starting a game

    /** Called as a new game is built: its modifiers and side missions, as recorded inputs. */
    void atStart(World nw, Content.Scenario sc) {
        if (mods != 0) Actions.ops(nw, Ops.OP_MODS, mods);
        boolean sandbox = sc == null || "sandbox".equals(sc.mode);
        if (missions && sandbox && nw.roles.role == Roles.GOD) Actions.ops(nw, Ops.OP_MISSIONS, 1);
    }

    String modsLabel() {
        if (mods == 0) return "Challenges: none";
        int n = Integer.bitCount(mods);
        if (n == 1)
            for (int k = 0; k < Ops.MODS; k++) if ((mods & (1 << k)) != 0) return "Challenge: " + Ops.MOD_NAMES[k];
        return "Challenges: " + n + " on";
    }

    /** The modifiers as a dropdown: each tap toggles one and opens it again; the first line closes it. */
    void openMods() {
        String[] opts = new String[Ops.MODS + 2];
        opts[0] = "Done";
        opts[1] = (missions ? "☑ " : "☐ ") + "Side missions";
        for (int k = 0; k < Ops.MODS; k++) opts[k + 2] = ((mods & (1 << k)) != 0 ? "☑ " : "☐ ") + Ops.MOD_NAMES[k];
        g0.openPick("Challenges (for any game)", opts, 0, new Game.Pick() {
            public void pick(int k) {
                if (k == 0) return;
                if (k == 1) missions = !missions;
                else mods ^= 1 << (k - 2);
                openMods();
            }
        });
    }

    static String stars(int n) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < 3; k++) b.append(k < n ? '★' : '☆');
        return b.toString();
    }

    /** The best stars and time for a scenario: {stars, minutes}, or null if it was never won. */
    float[] best(String id) {
        String[] v = g0.pf.pref("ops.best." + id, "").split(",");
        if (v.length != 2) return null;
        try {
            return new float[]{Integer.parseInt(v[0]), Float.parseFloat(v[1])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    int medalCount(int m) {
        try {
            return Integer.parseInt(g0.pf.pref("ops.medal." + m, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    int bestScore(String id) {
        try {
            return Integer.parseInt(g0.pf.pref("ct.score." + id, "-1"));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    void openContain() {
        String[] opts = new String[Ops.CONTAIN.length];
        for (int k = 0; k < opts.length; k++) {
            float[] b = best(Ops.CONTAIN[k].id);
            opts[k] = (b == null ? "☆☆☆" : stars((int) b[0])) + "  " + Ops.CONTAIN[k].name;
        }
        g0.openPick("Containment", opts, cpick, new Game.Pick() {
            public void pick(int k) {
                cpick = k;
                contain = true;
                records = false;
                if (g0.screen != Game.S_OPS) g0.back = g0.screen;
                g0.screen = Game.S_OPS;
                g0.resetScroll();
            }
        });
    }

    void openScenarios() {
        String[] opts = new String[Ops.SCENARIOS.length];
        for (int k = 0; k < opts.length; k++) {
            float[] b = best(Ops.SCENARIOS[k].id);
            opts[k] = (b == null ? "☆☆☆" : stars((int) b[0])) + "  " + Ops.SCENARIOS[k].name;
        }
        g0.openPick("Scenarios", opts, pick, new Game.Pick() {
            public void pick(int k) {
                pick = k;
                contain = false;
                records = false;
                if (g0.screen != Game.S_OPS) g0.back = g0.screen;
                g0.screen = Game.S_OPS;
                g0.resetScroll();
            }
        });
    }

    boolean onButton(String id) {
        if (id.equals("ops:menu") || id.equals("ops:pick")) openScenarios();
        else if (id.equals("ct:menu") || id.equals("ct:pick")) openContain();
        else if (id.equals("ops:records")) {
            records = true;
            if (g0.screen != Game.S_OPS) g0.back = g0.screen;
            g0.screen = Game.S_OPS;
            g0.resetScroll();
        } else if (id.equals("ops:mods")) openMods();
        else if (id.equals("ops:go") && contain) g0.startMission(Ops.CONTAIN[Math.max(0, Math.min(Ops.CONTAIN.length - 1, cpick))]);
        else if (id.equals("ops:go")) {
            Content.Scenario sc = g0.content.scenario(Ops.SCENARIOS[pick].id);
            if (sc != null) g0.startWith(sc, Setup.defaultRole(sc));
        } else if (id.startsWith("ops:fly:")) {
            World w = g0.w;
            int mid = Integer.parseInt(id.substring(8));
            if (w != null) {
                if (mid < 0) g0.cam.flyTo(w.ops.tx, w.ops.ty, Math.max(g0.cam.zoom, 0.25f));
                else for (Ops.Mission m : w.ops.missions) if (m.id == mid) g0.cam.flyTo(m.x, m.y, Math.max(g0.cam.zoom, 0.5f));
            }
        } else if (id.startsWith("ops:drop:")) {
            World w = g0.w;
            if (w != null && g0.replay == null && Actions.ops(w, Ops.OP_DROP, Integer.parseInt(id.substring(9)))) g0.toast("Side mission dropped");
        } else return false;
        return true;
    }

    // ------------------------------------------------------------------ the briefing and the records

    void screen(Gfx g) {
        Ui ui = g0.ui;
        int W = g.width(), H = g.height();
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(16), cw = Math.min(W - m * 2, ui.dp(560)), x = (W - cw) / 2;
        float y = ui.dp(70) - g0.scroll;
        if (records) y = recordsList(g, x, y, cw);
        else if (contain) y = containBriefing(g, x, y, cw);
        else y = briefing(g, x, y, cw, H);
        g0.maxScroll = Math.max(0, y + g0.scroll - H + ui.dp(90));
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, ui.dp(54));
        ui.button("back", m, ui.dp(10), ui.dp(70), ui.dp(34), "Back", false, 13);
        g.color(Ui.TEXT);
        g.text(records ? "Records" : contain ? "Mission" : "Scenario", m + ui.dp(84), ui.dp(34), ui.dp(Ui.XL), Gfx.ALIGN_LEFT, true);
        if (!records) {
            float bh = ui.dp(52);
            g.color(Ui.SCREEN);
            g.fillRect(0, H - bh - ui.dp(24), W, bh + ui.dp(24));
            String name = contain ? Ops.CONTAIN[cpick].name : Ops.SCENARIOS[pick].name;
            ui.bigButton("ops:go", x, H - bh - ui.dp(12), cw, bh, Ui.fit(g, "Start: " + name, cw - ui.dp(20), ui.dp(17), true), Ui.ACCENT);
        }
    }

    private float briefing(Gfx g, float x, float y, float cw, int H) {
        Ui ui = g0.ui;
        Ops.Def d = Ops.SCENARIOS[Math.max(0, Math.min(Ops.SCENARIOS.length - 1, pick))];
        float hw = (cw - ui.dp(8)) / 2;
        ui.dropdown("ops:pick", x, y, hw, ui.dp(42), (pick + 1) + ". " + d.name);
        ui.button("ops:mods", x + hw + ui.dp(8), y, hw, ui.dp(42), Ui.fit(g, modsLabel(), hw - ui.dp(12), ui.dp(12), true), mods != 0, 12);
        y += ui.dp(58);
        g.color(Ui.ACCENT);
        g.text(d.name.toUpperCase(), x, y, ui.dp(Ui.XL), Gfx.ALIGN_LEFT, true);
        y += ui.dp(14);
        y += ui.wrap(d.intro, x, y + ui.dp(12), cw, ui.dp(Ui.L), Ui.TEXT, 6) + ui.dp(16);
        y = row(g, "Goal", d.goal, x, y, cw);
        y = row(g, "Time limit", Ops.clock(d.limit) + " of game time", x, y, cw);
        y = row(g, "You play", Roles.NAMES[Setup.defaultRole(g0.content.scenario(d.id))], x, y, cw);
        String rate = d.kind == Ops.K_SURVIVE ? "Three stars: alive, unbitten and fit at the end"
                : "Three stars: lose under " + pct(d.a3) + " of everyone" + (d.kind == Ops.K_CLEAR ? ", and quickly" : "") + "; two: under " + pct(d.a2);
        y = row(g, "Stars", rate, x, y, cw);
        float[] b = best(d.id);
        y = row(g, "Your best", b == null ? "Not won yet" : stars((int) b[0]) + " in " + Ops.clock(b[1]), x, y, cw);
        y += ui.wrap("Map: " + Data.presetName(g0.ngPreset) + ", " + g0.ngSizeLabel() + " (change it under Custom game).", x, y + ui.dp(12), cw, ui.dp(Ui.S), Ui.DIM, 2);
        return y + ui.dp(70);
    }

    private float containBriefing(Gfx g, float x, float y, float cw) {
        Ui ui = g0.ui;
        Ops.Def d = Ops.CONTAIN[Math.max(0, Math.min(Ops.CONTAIN.length - 1, cpick))];
        ui.dropdown("ct:pick", x, y, cw, ui.dp(42), (cpick + 1) + ". " + d.name);
        y += ui.dp(58);
        g.color(Ui.ACCENT);
        g.text(d.name.toUpperCase(), x, y, ui.dp(Ui.XL), Gfx.ALIGN_LEFT, true);
        y += ui.dp(14);
        y += ui.wrap(d.intro, x, y + ui.dp(12), cw, ui.dp(Ui.L), Ui.TEXT, 4) + ui.dp(16);
        y = row(g, "Goal", d.goal, x, y, cw);
        y = row(g, "Budget", "$" + d.budget + "M to plan with", x, y, cw);
        y = row(g, "Time limit", Ops.clock(d.limit) + " from the start", x, y, cw);
        y = row(g, "Patient zero", Plan.ZERO_MODES[d.zeroMode] + (d.zeroMode == Plan.Z_PLAYER ? "" : ", " + PlanScreens.when(d.zeroDelay).toLowerCase()), x, y, cw);
        y = row(g, "Map", Data.presetName(d.preset) + ", " + d.size + " tiles", x, y, cw);
        y = row(g, "Score", "Lives saved, money left and time. Three stars: lose under " + pct(d.a3) + "; two: under " + pct(d.a2) + ".", x, y, cw);
        float[] b = best(d.id);
        int bs = bestScore(d.id);
        y = row(g, "Your best", b == null && bs < 0 ? "Not played yet" : (b == null ? "☆☆☆" : stars((int) b[0])) + (bs >= 0 ? "  score " + bs : ""), x, y, cw);
        return y + ui.dp(70);
    }

    private static String pct(float f) {
        return f < 0.01f ? Math.round(f * 1000) / 10f + "%" : Math.round(f * 100) + "%";
    }

    private float row(Gfx g, String what, String value, float x, float y, float cw) {
        Ui ui = g0.ui;
        g.color(Ui.DIM);
        g.text(what, x, y + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
        float h = ui.wrap(value, x, y + ui.dp(30), cw, ui.dp(Ui.M), Ui.TEXT, 4);
        return y + ui.dp(26) + h + ui.dp(8);
    }

    private float recordsList(Gfx g, float x, float y, float cw) {
        Ui ui = g0.ui;
        g.color(Ui.ACCENT);
        g.text("SCENARIOS: YOUR BEST", x, y, ui.dp(Ui.S + 1), Gfx.ALIGN_LEFT, true);
        y += ui.dp(12);
        int total = 0;
        for (int k = 0; k < Ops.SCENARIOS.length; k++) {
            Ops.Def d = Ops.SCENARIOS[k];
            float[] b = best(d.id);
            if (b != null) total += (int) b[0];
            float h = ui.dp(40);
            g.color(0xFF1A222C);
            g.fillRoundRect(x, y, cw, h - ui.dp(4), ui.dp(8));
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, d.name, cw * 0.47f, ui.dp(Ui.M), true), x + ui.dp(12), y + ui.dp(23), ui.dp(Ui.M), Gfx.ALIGN_LEFT, true);
            g.color(b == null ? Ui.DIM : 0xFFFFD34A);
            g.text((b == null ? "☆☆☆" : stars((int) b[0])) + (b == null ? "  not won" : "  " + Ops.clock(b[1])), x + cw - ui.dp(12), y + ui.dp(23), ui.dp(Ui.M), Gfx.ALIGN_RIGHT, true);
            y += h;
        }
        g.color(Ui.DIM);
        g.text(total + " of " + Ops.SCENARIOS.length * 3 + " stars", x, y + ui.dp(14), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        y += ui.dp(36);
        g.color(Ui.ACCENT);
        g.text("CONTAINMENT: YOUR BEST", x, y, ui.dp(Ui.S + 1), Gfx.ALIGN_LEFT, true);
        y += ui.dp(12);
        for (Ops.Def d : Ops.CONTAIN) {
            float[] b = best(d.id);
            int bs = bestScore(d.id);
            float h = ui.dp(40);
            g.color(0xFF1A222C);
            g.fillRoundRect(x, y, cw, h - ui.dp(4), ui.dp(8));
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, d.name, cw * 0.47f, ui.dp(Ui.M), true), x + ui.dp(12), y + ui.dp(23), ui.dp(Ui.M), Gfx.ALIGN_LEFT, true);
            g.color(b == null ? Ui.DIM : 0xFFFFD34A);
            g.text((b == null ? "☆☆☆" : stars((int) b[0])) + (bs < 0 ? "  not played" : "  " + bs), x + cw - ui.dp(12), y + ui.dp(23), ui.dp(Ui.M), Gfx.ALIGN_RIGHT, true);
            y += h;
        }
        y += ui.dp(24);
        g.color(Ui.ACCENT);
        g.text("MEDALS", x, y, ui.dp(Ui.S + 1), Gfx.ALIGN_LEFT, true);
        y += ui.dp(12);
        for (int k = 0; k < Ops.MEDALS; k++) {
            int n = medalCount(k);
            float h = ui.dp(44);
            g.color(0xFF1A222C);
            g.fillRoundRect(x, y, cw, h - ui.dp(4), ui.dp(8));
            g.color(n > 0 ? 0xFFFFD34A : 0xFF55606C);
            g.fillCircle(x + ui.dp(20), y + ui.dp(20), ui.dp(9));
            g.color(n > 0 ? Ui.TEXT : Ui.DIM);
            g.text(Ui.fit(g, Ops.MEDAL_NAMES[k], cw * 0.6f, ui.dp(Ui.M), true), x + ui.dp(38), y + ui.dp(17), ui.dp(Ui.M), Gfx.ALIGN_LEFT, true);
            g.color(Ui.DIM);
            g.text(Ui.fit(g, Ops.MEDAL_DESC[k], cw - ui.dp(110), ui.dp(Ui.S - 1), false), x + ui.dp(38), y + ui.dp(32), ui.dp(Ui.S - 1), Gfx.ALIGN_LEFT, false);
            g.color(n > 0 ? Ui.GOOD : Ui.DIM);
            g.text(n > 0 ? "×" + n : "-", x + cw - ui.dp(12), y + ui.dp(24), ui.dp(Ui.M), Gfx.ALIGN_RIGHT, true);
            y += h;
        }
        y += ui.wrap("A personal record only: every scenario and challenge is open from the start.", x, y + ui.dp(14), cw, ui.dp(Ui.S), Ui.DIM, 2);
        return y + ui.dp(20);
    }

    // ------------------------------------------------------------------ while playing

    /** The notes a medal or a side mission gives: through toast, which follows the Pop-ups setting. */
    void drain() {
        World w = g0.w;
        if (w == null || w.ops.notes.isEmpty()) return;
        if (g0.replay == null) for (String n : w.ops.notes) g0.toast(n);
        w.ops.notes.clear();
    }

    /** The objective tracker under the top bar: the scenario's goal and clock, then the open side missions. */
    float hud(Gfx g, float y) {
        Ui ui = g0.ui;
        Ops o = g0.w.ops;
        float m = ui.dp(8), x0 = g0.freeL + m, wd = Math.min(ui.dp(260), g0.freeR - g0.freeL - m * 2);
        float ts = ui.dp(11.5f), line = ts * 1.45f;
        int open = 0;
        for (Ops.Mission ms : o.missions) if (ms.state == 0) open++;
        if (o.def == null && open == 0) return y;
        int lines = (o.def != null ? 2 : 0) + Math.min(2, open);
        float h = ui.dp(10) + lines * line + (o.def != null ? ui.dp(6) : 0);
        float top = y + m * 0.5f;
        g.color(0xD0101820);
        g.fillRoundRect(x0, top, wd, h, ui.dp(8));
        float ty = top + ui.dp(5) + ts;
        if (o.def != null) {
            int pc = o.phase == 2 ? 0xFFFF6A5A : o.phase == 1 ? Ui.WARN : 0xFF8FB8FF;
            g.color(pc);
            g.fillRoundRect(x0, top, ui.dp(4), h, ui.dp(2));
            boolean blink = o.phase == 2 && ((int) (g0.view.time * 2)) % 2 == 0;
            g.color(blink ? 0xFFFFFFFF : pc);
            String head = o.def.name.toUpperCase() + "  ·  " + Ops.PHASES[o.phase].toUpperCase();
            g.text(Ui.fit(g, head, wd - ui.dp(70), ts, true), x0 + ui.dp(10), ty, ts, Gfx.ALIGN_LEFT, true);
            g.color(o.left() < o.def.limit * 0.1 ? 0xFFFF8A70 : Ui.TEXT);
            g.text(Ops.clock(o.left()), x0 + wd - ui.dp(8), ty, ts, Gfx.ALIGN_RIGHT, true);
            ty += line;
            g.color(0xFFD8E0EA);
            g.text(Ui.fit(g, o.objective(), wd - ui.dp(18), ts, false), x0 + ui.dp(10), ty, ts, Gfx.ALIGN_LEFT, false);
            // the bar: how far along
            float by = ty + ui.dp(4), bw = wd - ui.dp(20);
            g.color(0xFF2A3440);
            g.fillRect(x0 + ui.dp(10), by, bw, ui.dp(3));
            g.color(pc);
            g.fillRect(x0 + ui.dp(10), by, bw * o.objectiveProgress(), ui.dp(3));
            ui.area("ops:fly:-1", x0, top, wd, line * 2 + ui.dp(6));
            ty += line + ui.dp(6);
        }
        int shown = 0;
        for (Ops.Mission ms : o.missions) {
            if (ms.state != 0 || shown >= 2) continue;
            shown++;
            g.color(0xFFFFD34A);
            g.text("◆", x0 + ui.dp(10), ty, ts, Gfx.ALIGN_LEFT, true);
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, ms.title, wd - ui.dp(90), ts, false), x0 + ui.dp(24), ty, ts, Gfx.ALIGN_LEFT, false);
            g.color(Ui.DIM);
            g.text(Ops.clock(ms.due - g0.w.time), x0 + wd - ui.dp(30), ty, ts, Gfx.ALIGN_RIGHT, false);
            g.color(0xFF8A94A0);
            g.text("✕", x0 + wd - ui.dp(12), ty, ts, Gfx.ALIGN_CENTER, true);
            ui.area("ops:fly:" + ms.id, x0, ty - ts, wd - ui.dp(26), line);
            ui.area("ops:drop:" + ms.id, x0 + wd - ui.dp(26), ty - ts, ui.dp(26), line);
            ty += line;
        }
        g0.keepHud(x0, top, x0 + wd, top + h);
        return top + h;
    }

    // ------------------------------------------------------------------ the end

    /** Keeps the personal bests and counts the medals, once a game. */
    private void record(World w) {
        if (recorded == w) return;
        recorded = w;
        Ops o = w.ops;
        newBest = false;
        for (int k = 0; k < Ops.MEDALS; k++) if (o.medals[k]) g0.pf.setPref("ops.medal." + k, "" + (medalCount(k) + 1));
        if (o.def.contain) {
            prevBest = bestScore(o.def.id);
            if (o.score > prevBest) {
                g0.pf.setPref("ct.score." + o.def.id, "" + o.score);
                newBest = true;
            }
        }
        if (!w.won || o.stars <= 0) return;
        float[] b = best(o.def.id);
        if (b == null || o.stars > b[0] || o.stars == b[0] && o.endMinutes < b[1]) {
            g0.pf.setPref("ops.best." + o.def.id, o.stars + "," + o.endMinutes);
            newBest = true;
        }
    }

    void endPanel(Gfx g) {
        World w = g0.w;
        Ops o = w.ops;
        Ui ui = g0.ui;
        if (!o.finished) o.finish(w.won, null, null);
        record(w);
        if (celebrated != w) {
            celebrated = w;
            endShownAt = System.currentTimeMillis();
            if (w.won) g0.pf.playSound("click", 0.8f, 0);
        }
        float t = (System.currentTimeMillis() - endShownAt) / 1000f;
        int W = g.width(), H = g.height();
        if (w.won) confetti(g, W, H, t);
        float pw = Math.min(W - ui.dp(32), ui.dp(380));
        String text = w.endText == null ? "" : w.endText;
        StringBuilder md = new StringBuilder();
        for (int k = 0; k < Ops.MEDALS; k++)
            if (o.medals[k]) md.append(md.length() > 0 ? ", " : "").append(Ops.MEDAL_NAMES[k]);
        String[] debrief = o.def.contain ? debrief(w) : null;
        int tl = debrief != null ? debrief.length + 1 : Math.min(4, Ui.lines(g, text, pw - ui.dp(32), ui.dp(13)));
        int ml = md.length() == 0 ? 0 : Math.min(3, Ui.lines(g, "Medals: " + md, pw - ui.dp(32), ui.dp(12)));
        float ph = ui.dp(150) + tl * ui.dp(13) * 1.3f + ml * ui.dp(12) * 1.3f + ui.dp(70);
        float x = (W - pw) / 2, y = Math.max(ui.dp(60), Math.min(H * 0.22f, H - ph - ui.dp(16)));
        ui.panel(x, y, pw, ph);
        g.color(Ui.DIM);
        g.text(Ui.fit(g, o.def.name.toUpperCase(), pw - ui.dp(24), ui.dp(Ui.S), true), x + pw / 2, y + ui.dp(22), ui.dp(Ui.S), Gfx.ALIGN_CENTER, true);
        g.color(w.won ? Ui.GOOD : Ui.ACCENT);
        String title = w.won ? "VICTORY" : "DEFEAT";
        float pulse = w.won ? 1 + 0.06f * (float) Math.sin(t * 4) * Math.max(0, 1 - t / 4) : 1;
        g.text(title, x + pw / 2, y + ui.dp(54), ui.dp(26) * pulse, Gfx.ALIGN_CENTER, true);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, w.endTitle == null ? "" : w.endTitle, pw - ui.dp(24), ui.dp(15), true), x + pw / 2, y + ui.dp(76), ui.dp(15), Gfx.ALIGN_CENTER, true);
        // the stars, one after another
        float sy = y + ui.dp(108), sg = ui.dp(46);
        for (int k = 0; k < 3; k++) {
            float appear = Math.max(0, Math.min(1, (t - 0.4f - k * 0.45f) / 0.3f));
            boolean lit = k < o.stars && appear > 0;
            float sz = ui.dp(34) * (lit ? 1 + 0.5f * (1 - appear) : 1);
            g.color(lit ? 0xFFFFD34A : 0xFF3A4450);
            g.text("★", x + pw / 2 + (k - 1) * sg, sy + sz * 0.35f, sz, Gfx.ALIGN_CENTER, true);
        }
        float ty = y + ui.dp(140);
        if (debrief != null) {
            // the debrief: one plain line each
            for (String line : debrief) {
                int c = line.indexOf(':');
                g.color(Ui.DIM);
                g.text(line.substring(0, c), x + ui.dp(20), ty + ui.dp(13), ui.dp(13), Gfx.ALIGN_LEFT, false);
                g.color(Ui.TEXT);
                g.text(Ui.fit(g, line.substring(c + 2), pw * 0.6f, ui.dp(13), true), x + pw - ui.dp(20), ty + ui.dp(13), ui.dp(13), Gfx.ALIGN_RIGHT, true);
                ty += ui.dp(13) * 1.3f;
            }
            ty += ui.dp(6);
        } else ty += ui.wrap(text, x + ui.dp(16), ty, pw - ui.dp(32), ui.dp(13), Ui.TEXT, 4);
        if (ml > 0) ty += ui.wrap("Medals: " + md, x + ui.dp(16), ty + ui.dp(6), pw - ui.dp(32), ui.dp(12), 0xFFFFD34A, 3);
        if (newBest) {
            String nb = "★ A personal best";
            float tw = g.textWidth(nb, ui.dp(Ui.S), true) + ui.dp(16), bh = ui.dp(22);
            g.color(0xFF2E7D3E);
            g.fillRoundRect(x + pw / 2 - tw / 2, y - bh / 2, tw, bh, bh / 2);
            g.color(0xFFFFFFFF);
            g.text(nb, x + pw / 2, y + ui.dp(4.5f), ui.dp(Ui.S), Gfx.ALIGN_CENTER, true);
        }
        float bw = (pw - ui.dp(48)) / 3, byy = y + ph - ui.dp(56);
        ui.button("report", x + ui.dp(16), byy, bw, ui.dp(40), "Report", false, 13);
        ui.button(w.won ? "watch" : "ops:go", x + ui.dp(24) + bw, byy, bw, ui.dp(40), w.won ? "Keep watching" : "Try again", false, 12);
        ui.button("tomenu", x + ui.dp(32) + bw * 2, byy, bw, ui.dp(40), "Menu", false, 13);
        if (!w.won && o.def.contain) {
            contain = true;
            cpick = Math.max(0, Ops.containIndex(o.def));
        } else if (!w.won) {
            contain = false;
            pick = indexOf(o.def);
        }
        g0.modal(y, y + ph);
        g0.keepHud(x, y - ui.dp(16), x + pw, y + ph);
    }

    /** A containment mission's debrief lines ("What: value"). */
    String[] debrief(World w) {
        Ops o = w.ops;
        float[] p = o.scoreParts();
        String best = prevBest >= 0 && o.score <= prevBest ? " (best " + prevBest + ")" : "";
        return new String[]{
                "Goal: " + (w.won ? "met" : "missed"),
                "Lives saved: " + Math.round(p[0] * 1000) / 10f + "%",
                "Money left: $" + Math.round(p[1]) + "M of $" + o.def.budget + "M",
                "Time: " + Ops.clock(p[2]),
                "Score: " + o.score + best};
    }

    private static int indexOf(Ops.Def d) {
        for (int k = 0; k < Ops.SCENARIOS.length; k++) if (Ops.SCENARIOS[k] == d) return k;
        return 0;
    }

    /** A burst of confetti from the top for a few seconds (drawn from the time alone: nothing kept). */
    private void confetti(Gfx g, int W, int H, float t) {
        if (t > 6) return;
        Ui ui = g0.ui;
        int[] cols = {0xFFFFD34A, 0xFF4FB061, 0xFF2F6FDC, 0xFFE0453A, 0xFFFFFFFF, 0xFFB070FF};
        for (int k = 0; k < 90; k++) {
            float r1 = Rng.unit(77, k, 1), r2 = Rng.unit(77, k, 2), r3 = Rng.unit(77, k, 3);
            float tk = t - r3 * 1.2f;
            if (tk < 0) continue;
            float px = W * r1 + (float) Math.sin(tk * (2 + r2 * 3) + k) * ui.dp(18);
            float py = -ui.dp(20) + tk * (ui.dp(120) + r2 * ui.dp(160));
            if (py > H) continue;
            float a = Math.max(0, Math.min(1, (6 - t) / 1.5f));
            g.color(MapPainter.alpha(cols[k % cols.length], a));
            float s = ui.dp(3 + r3 * 4) * (0.5f + 0.5f * Math.abs((float) Math.cos(tk * 5 + k)));
            g.fillRect(px - s / 2, py - ui.dp(2), s, ui.dp(4));
        }
    }
}
