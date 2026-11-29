package com.instantaxtion.zcs2;

/**
 * Hold the base's interface: its choices on the Custom game screen, the HUD card (the wave, the countdown,
 * supplies, defenders and people), the build and orders palettes with their costs, what a tap or a drag does, the
 * first-time tips and the base's part of the report. Kept apart from Game so both stay readable; it uses Game's
 * interface kit and state. Everything it changes in the world goes through Actions.base.
 */
final class BaseScreens {
    private final Game g0;
    /** The build palette's choice (Base.I_*). */
    int item = Base.I_WALL;
    /** The new game's choices: the kind of place (pick anywhere), the goal and the difficulty, and where on the map. */
    int site = Base.SITE_TOWN, goalIdx = 1, diff = 1;
    float pickX = -1, pickY = -1;
    static final int[] GOALS = {8, 10, 12, 0};
    static final String[] SHORT = {"Town", "Compound", "Farm", "Police", "Mall", "Prison", "Island"};
    static final String[] DIFFS = {"Easy", "Normal", "Hard"};
    /** The preview's square on the Custom game screen (for a tap on it). */
    private float prevX, prevY, prevS;
    /** The first-time tips: the step showing (-1 none). */
    int tip = -1;
    private String lastFail;
    private long lastFailAt;

    static final String[][] TIPS = {
            {"You command this base", "Hold it against wave after wave of zombies. The card at the top shows the wave, the time to the next one, your supplies, defenders and people."},
            {"Build before the wave", "Tap Build, pick something and tap or drag on the map inside the dashed ring. Each thing costs supplies; the price is on its button."},
            {"Watch the red arrows", "They show where the next wave comes from. Put walls, sandbags and machine guns on that side first. Waves grow, and later ones come from more sides."},
            {"Nights are harder", "More zombies come at night and your defenders can't see. Floodlights help them aim, but only with a generator near them, and a generator's fuel lasts a night."},
            {"Between waves", "Use Orders: send scavengers out for supplies (some may not come back), take in survivors at the gate, arm volunteers, and tell your defenders to hold the walls, fall back or sortie. Repair is under Build."}};

    BaseScreens(Game game) {
        g0 = game;
    }

    boolean on() {
        World w = g0.w;
        return w != null && w.base.enabled && g0.replay == null;
    }

    // ------------------------------------------------------------------ the Custom game screen

    static boolean preset(String id) {
        return id.equals("base_police") || id.equals("base_farm") || id.equals("base_mall") || id.equals("base_prison") || id.equals("base_any");
    }

    static final String[] DIFF_DESC = {"Smaller waves and more supplies to build with.", "The waves as they come.",
            "Bigger waves and fewer supplies: every wall counts."};
    static final String[] GOAL_NAMES = {"Survive 8 waves", "Survive 10 waves", "Survive 12 waves", "Endless (for a score)"};

    /** The base's choices on the Custom game's third step: the goal, and for pick anywhere the kind of place; returns the y under them. */
    float options(Gfx g, Content.Scenario sc, float x, float y, float wdt) {
        Ui ui = g0.ui;
        float rh = ui.dp(46), lw = Math.min(ui.dp(110), wdt * 0.32f);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, "Goal", lw - ui.dp(8), ui.dp(Ui.M + 1), true), x, y + (rh - ui.dp(6)) / 2 + ui.dp(5), ui.dp(Ui.M + 1), Gfx.ALIGN_LEFT, true);
        ui.dropdown("bg:goal", x + lw, y, wdt - lw, rh - ui.dp(6), GOAL_NAMES[goalIdx], goalIdx != 1);
        y += rh;
        if (sc != null && sc.id.equals("base_any")) {
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, "Place", lw - ui.dp(8), ui.dp(Ui.M + 1), true), x, y + (rh - ui.dp(6)) / 2 + ui.dp(5), ui.dp(Ui.M + 1), Gfx.ALIGN_LEFT, true);
            ui.dropdown("bg:site", x + lw, y, wdt - lw, rh - ui.dp(6), Base.SITE_NAMES[site]);
            y += rh;
            y += ui.wrap(pickX < 0 ? "Tap the map below to choose where it goes." : "Your base goes at the marker: tap the map to move it.",
                    x, y + ui.dp(12), wdt, ui.dp(Ui.M), pickX < 0 ? Ui.WARN : Ui.DIM, 2);
        } else {
            int s = sc == null ? 0 : Base.siteOf(sc.origin);
            y += ui.wrap("Starts with " + Base.SITE_SUPPLIES[s] + " supplies, " + defendersOf(s) + " " + Base.SITE_WHO[s] + " and " + Base.SITE_PEOPLE[s] + " people to shelter.",
                    x, y + ui.dp(12), wdt, ui.dp(Ui.M), Ui.DIM, 3);
        }
        return y + ui.dp(4);
    }

    static int defendersOf(int s) {
        int n = 0;
        for (String f : Base.SITE_FORCE[s]) n += Integer.parseInt(f.split("\\*")[1]);
        return n;
    }

    /** Over the preview: the pick-anywhere tap area and its marker. */
    void preview(Gfx g, Content.Scenario sc, float px, float py, float ps) {
        if (sc == null || !sc.id.equals("base_any")) return;
        prevX = px;
        prevY = py;
        prevS = ps;
        g0.ui.area("bpick", px, py, ps, ps);
        if (pickX >= 0) {
            float mx = px + pickX * ps, my = py + pickY * ps;
            g.color(0xFF000000);
            g.fillCircle(mx, my, g0.ui.dp(8));
            g.color(0xFFFFD040);
            g.fillCircle(mx, my, g0.ui.dp(6));
            g.color(0xFFFFFFFF);
            g.textHalo("Base", mx, my - g0.ui.dp(10), g0.ui.dp(12), Gfx.ALIGN_CENTER, true, 0xD0000000, g0.ui.dp(1.5f));
        }
    }

    /** The new game's scenario with the base's choices in it (its own id, so a replay brings it back as it was). */
    Content.Scenario scenarioFor(Content.Scenario sc) {
        if (sc == null || !"base".equals(sc.mode)) return sc;
        Content.Scenario c = new Content.Scenario();
        c.name = sc.name;
        c.mode = sc.mode;
        c.goal = sc.goal;
        c.desc = sc.desc;
        c.role = sc.role;
        c.days = GOALS[goalIdx];
        c.zombies = diff;
        c.origin = sc.origin;
        if (sc.id.equals("base_any")) {
            c.origin = "base:any:" + Base.SITE_IDS[site] + (pickX >= 0 ? "@" + Math.round(pickX * 1000) / 1000f + "," + Math.round(pickY * 1000) / 1000f : "");
            c.name = Base.SITE_NAMES[site] + " (picked)";
        }
        c.id = sc.id + "." + c.days + "." + diff + (sc.id.equals("base_any") ? "." + site + "." + Math.round(pickX * 1000) + "." + Math.round(pickY * 1000) : "");
        return c;
    }

    boolean onButton(String id) {
        if (id.equals("bg:goal")) g0.openPick("Goal", GOAL_NAMES, goalIdx, new Game.Pick() {
            public void pick(int k) {
                goalIdx = k;
            }
        });
        else if (id.equals("bg:diff")) g0.openPick("Difficulty", DIFFS, diff, new Game.Pick() {
            public void pick(int k) {
                diff = k;
            }
        });
        else if (id.equals("bg:site")) g0.openPick("Kind of place", Base.SITE_NAMES, site, new Game.Pick() {
            public void pick(int k) {
                site = k;
            }
        });
        else if (id.startsWith("bs:")) site = Integer.parseInt(id.substring(3));
        else if (id.equals("bpick")) {
            if (prevS <= 0) return true;
            pickX = Math.max(0.02f, Math.min(0.98f, (g0.upX - prevX) / prevS));
            pickY = Math.max(0.02f, Math.min(0.98f, (g0.upY - prevY) / prevS));
        } else if (id.startsWith("bt:")) {
            // the tips: next, or done
            if (id.equals("bt:next") && tip + 1 < TIPS.length) tip++;
            else {
                tip = -1;
                g0.pf.setPref("basetips", "1");
            }
        } else if (on() && id.startsWith("bb:")) {
            item = Integer.parseInt(id.substring(3));
        } else if (on() && id.startsWith("bo:")) order(id.substring(3));
        else return false;
        return true;
    }

    private void order(String o) {
        World w = g0.w;
        Base b = w.base;
        switch (o) {
            case "start":
                if (Actions.base(w, Base.OP_START)) g0.toast("Here they come");
                break;
            case "repair": {
                int c = b.repairCost();
                if (c == 0) g0.toast("Nothing needs repairing");
                else if (b.supplies < c) g0.toast("Repairs need " + c + " supplies: you have " + b.supplies);
                else Actions.base(w, Base.OP_REPAIR);
                break;
            }
            case "hold": Actions.base(w, Base.OP_HOLD); g0.toast("Defenders: hold the walls"); break;
            case "fall": Actions.base(w, Base.OP_FALLBACK); g0.toast("Defenders: fall back to the keep"); break;
            case "sortie": Actions.base(w, Base.OP_SORTIE); g0.toast("Defenders: sortie"); break;
            case "scav":
                if (b.phase == Base.WAVE) g0.toast("Scavengers can't go out during a wave");
                else if (b.people == 0) g0.toast("Nobody left to send");
                else Actions.base(w, Base.OP_SCAVENGE, 2, 0, 0);
                break;
            case "takein":
                if (b.arrivals == 0) g0.toast("Nobody at the gate");
                else Actions.base(w, Base.OP_TAKE_IN);
                break;
            case "arm":
                if (b.people == 0) g0.toast("Nobody left to arm");
                else if (b.supplies < Base.ARM_COST) g0.toast("A rifle costs " + Base.ARM_COST + " supplies");
                else Actions.base(w, Base.OP_ARM);
                break;
            default:
        }
    }

    // ------------------------------------------------------------------ palettes

    /** The Build palette: everything with its price (greyed when there aren't the supplies), then repairs. */
    String[][] buildPalette() {
        Base b = g0.w.base;
        String[] walls = new String[6], defs = new String[(Base.ITEMS - 3) * 2];
        for (int k = 0; k < Base.ITEMS; k++) {
            boolean can = b.supplies >= Base.COST[k];
            String label = Base.ITEM_NAMES[k] + " " + Base.COST[k] + (k <= Base.I_GATE ? "/tile" : "");
            String id = (can ? "bb:" : "x:bb") + k;
            if (k <= Base.I_GATE) {
                walls[k * 2] = id;
                walls[k * 2 + 1] = label;
            } else {
                defs[(k - 3) * 2] = id;
                defs[(k - 3) * 2 + 1] = label;
            }
        }
        int rc = b.repairCost();
        String[] more = {rc > 0 ? "bo:repair" : "x:repair", rc > 0 ? "Repair all (" + rc + ")" : "Nothing to repair",
                b.phase == Base.BUILD ? "bo:start" : "x:start", "Start the wave now"};
        return new String[][]{walls, defs, more};
    }

    /** The Orders palette with no squad picked: the base's commands. */
    String[][] ordersPalette() {
        Base b = g0.w.base;
        String[] cmd = {"bo:hold", "Hold the walls", "bo:fall", "Fall back to the keep", "bo:sortie", "Sortie"};
        String[] people = {b.people > 0 && b.phase != Base.WAVE ? "bo:scav" : "x:scav", "Send 2 scavengers",
                b.arrivals > 0 ? "bo:takein" : "x:takein", b.arrivals > 0 ? "Take in " + b.arrivals + " survivor" + (b.arrivals > 1 ? "s" : "") : "Nobody at the gate",
                b.people > 0 && b.supplies >= Base.ARM_COST ? "bo:arm" : "x:arm", "Arm a volunteer (" + Base.ARM_COST + ")"};
        return new String[][]{cmd, people};
    }

    boolean paletteOn(String id) {
        if (id.startsWith("bb:")) return Integer.parseInt(id.substring(3)) == item;
        if (id.equals("bo:hold")) return g0.w.base.order == Base.ORD_HOLD;
        if (id.equals("bo:fall")) return g0.w.base.order == Base.ORD_FALLBACK;
        if (id.equals("bo:sortie")) return g0.w.base.order == Base.ORD_SORTIE;
        return false;
    }

    String buildCaption() {
        Base b = g0.w.base;
        if (b.supplies < Base.COST[item]) return "Not enough supplies for a " + Base.ITEM_NAMES[item].toLowerCase() + " (" + Base.COST[item] + ")";
        return Base.ITEM_HELP[item];
    }

    String ordersCaption() {
        return "Tap a squad to move it, or give the whole base an order";
    }

    /** Walls, barricades and gates are laid by dragging. */
    boolean groundItem() {
        return item <= Base.I_GATE;
    }

    /** A drag or tap with the Build tool at a place on the map. */
    void build(float x, float y, boolean drag) {
        World w = g0.w;
        Base b = w.base;
        if (!b.canBuildAt(x, y)) {
            fail(drag ? null : "Build inside the dashed ring, on open ground");
            return;
        }
        if (b.supplies < Base.COST[item]) {
            fail("Not enough supplies (" + Base.COST[item] + " needed)");
            return;
        }
        Object r = Actions.base(w, Base.OP_BUILD, item, x, y);
        int n = r instanceof Integer ? (Integer) r : 0;
        if (n == 0 && !drag) fail("It can't go there");
    }

    /** A message about something that couldn't be done, not repeated every step of a drag. */
    private void fail(String s) {
        if (s == null) return;
        long now = System.currentTimeMillis();
        if (s.equals(lastFail) && now - lastFailAt < 2500) return;
        lastFail = s;
        lastFailAt = now;
        g0.toast(s);
    }

    // ------------------------------------------------------------------ the HUD card

    /** The card under the top bar: the wave, the countdown, supplies, defenders, people. Returns its bottom. */
    float hud(Gfx g, float top) {
        World w = g0.w;
        Base b = w.base;
        Ui ui = g0.ui;
        float m = ui.dp(8);
        // across the top, under the bar: the key, the numbers and the minimap go below it
        float wd = Math.min(ui.dp(520), g0.freeR - g0.freeL - m * 2);
        float x = (g0.freeL + g0.freeR - wd) / 2, y = top + m * 0.5f;
        float h = ui.dp(b.phase == Base.BUILD ? 86 : 74);
        boolean night = b.nightNext();
        g.color(0xE6141A22);
        g.fillRoundRect(x, y, wd, h, ui.dp(10));
        g.color(b.phase == Base.WAVE ? 0xFFE0453A : night ? 0xFF6A7CFF : 0xFFE0B040);
        g.fillRoundRect(x, y, ui.dp(4), h, ui.dp(2));
        float pad = ui.dp(12);
        // line 1: the wave, and the countdown or what's left of it
        String waveLine = b.phase == Base.WAVE ? "Wave " + b.wave + (b.goal > 0 ? " of " + b.goal : "") : b.goal > 0 ? "Wave " + (b.wave + 1) + " of " + b.goal + " next" : "Wave " + (b.wave + 1) + " next";
        String right;
        int rc;
        if (b.phase == Base.WAVE) {
            int left = b.waveAlive + b.spawnLeft;
            right = left + " zombie" + (left == 1 ? "" : "s") + " left";
            rc = 0xFFFF8A70;
        } else {
            int t = Math.max(0, (int) Math.ceil(b.timer));
            right = "in " + t / 60 + ":" + (t % 60 < 10 ? "0" : "") + t % 60;
            rc = b.timer < 30 ? 0xFFFF8A70 : 0xFFFFE08A;
        }
        g.color(rc);
        g.text(right, x + wd - pad, y + ui.dp(20), ui.dp(15), Gfx.ALIGN_RIGHT, true);
        float rw = g.textWidth(right, ui.dp(15), true);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, waveLine, wd - pad * 2 - rw - ui.dp(10), ui.dp(15), true), x + pad, y + ui.dp(20), ui.dp(15), Gfx.ALIGN_LEFT, true);
        // line 2: the numbers
        float ny = y + ui.dp(42);
        float colW = (wd - pad * 2) / 3;
        stat(g, x + pad, ny, colW, "Supplies", "" + b.supplies, 0xFFFFD27A);
        stat(g, x + pad + colW, ny, colW, "Defenders", "" + b.defenders, 0xFF8FB8FF);
        stat(g, x + pad + colW * 2, ny, colW, "People", b.people + (b.teams.isEmpty() ? "" : " +" + teamPeople(b) + " out"), 0xFFB8E8C0);
        // line 3: where the next wave comes from, or the wave's progress
        if (b.phase == Base.BUILD) {
            String from = "From the " + b.fromWhere() + (night ? ", at night" : "");
            g.color(night ? 0xFFB8C4FF : Ui.DIM);
            float fs = Ui.shrink(g, from, wd - pad * 2 - ui.dp(96), ui.dp(12), ui.dp(9.5f), false);
            g.text(Ui.fit(g, from, wd - pad * 2 - ui.dp(96), fs, false), x + pad, y + ui.dp(76), fs, Gfx.ALIGN_LEFT, false);
            ui.bigButton("bo:start", x + wd - pad - ui.dp(92), y + ui.dp(60), ui.dp(92), ui.dp(22), "", 0xE0B03028);
            g.color(0xFFFFFFFF);
            g.text("Start now ▸", x + wd - pad - ui.dp(46), y + ui.dp(75), ui.dp(12), Gfx.ALIGN_CENTER, true);
        } else {
            float pw = wd - pad * 2, py = y + ui.dp(62);
            float done = b.waveSize == 0 ? 0 : 1 - (b.waveAlive + b.spawnLeft) / (float) b.waveSize;
            g.color(0x40FFFFFF);
            g.fillRoundRect(x + pad, py, pw, ui.dp(5), ui.dp(2.5f));
            g.color(0xFFE0453A);
            g.fillRoundRect(x + pad, py, pw * Math.max(0, Math.min(1, done)), ui.dp(5), ui.dp(2.5f));
        }
        g0.keepHudArea(x, y, x + wd, y + h);
        float bottom = y + h;
        // survivors at the gate: a button to take them in
        if (b.arrivals > 0 && b.phase != Base.OVER) {
            float bh = ui.dp(30);
            ui.bigButton("bo:takein", x, bottom + ui.dp(6), wd, bh, "", 0xE02F7A4A);
            g.color(0xFFFFFFFF);
            g.text(Ui.fit(g, b.arrivals + " survivor" + (b.arrivals > 1 ? "s" : "") + " at the gate: take them in", wd - ui.dp(16), ui.dp(13), true),
                    x + wd / 2, bottom + ui.dp(6) + bh / 2 + ui.dp(4.5f), ui.dp(13), Gfx.ALIGN_CENTER, true);
            g0.keepHudArea(x, bottom, x + wd, bottom + ui.dp(6) + bh);
            bottom += ui.dp(6) + bh;
        }
        // the latest word from the base, for a few seconds
        if (false) { // (the radio at the foot of the map says it already)
            float a = (float) Math.min(1, (25 - (w.time - b.noteAt)) / 4);
            g.color(MapPainter.alpha(0xD0101318, a));
            float nh = ui.dp(24);
            g.fillRoundRect(x, bottom + ui.dp(6), wd, nh, ui.dp(8));
            g.color(MapPainter.alpha(0xFFEDEFF2, a));
            g.text(Ui.fit(g, b.note, wd - ui.dp(16), ui.dp(12), false), x + ui.dp(8), bottom + ui.dp(6) + nh / 2 + ui.dp(4), ui.dp(12), Gfx.ALIGN_LEFT, false);
            bottom += ui.dp(6) + nh;
        }
        if (tip >= 0) tips(g);
        return bottom;
    }

    private static int teamPeople(Base b) {
        int n = 0;
        for (Base.Team t : b.teams) n += t.n;
        return n;
    }

    private void stat(Gfx g, float x, float y, float wd, String label, String value, int color) {
        Ui ui = g0.ui;
        g.color(Ui.DIM);
        g.text(label, x, y, ui.dp(11), Gfx.ALIGN_LEFT, false);
        g.color(color);
        g.text(Ui.fit(g, value, wd - ui.dp(4), ui.dp(15), true), x, y + ui.dp(16), ui.dp(15), Gfx.ALIGN_LEFT, true);
    }

    /** Starts the tips the first time a base game is played. */
    void maybeTips() {
        if (tip < 0 && !"1".equals(g0.pf.pref("basetips", ""))) tip = 0;
    }

    private void tips(Gfx g) {
        Ui ui = g0.ui;
        String[] t = TIPS[tip];
        float pw = Math.min(g0.freeR - g0.freeL - ui.dp(24), ui.dp(380));
        float tw = pw - ui.dp(32);
        float th = Ui.lines(g, t[1], tw, ui.dp(13)) * ui.dp(13) * 1.3f;
        float ph = ui.dp(46) + th + ui.dp(58);
        float x = (g0.freeL + g0.freeR - pw) / 2, y = g0.freeB - ph - ui.dp(70);
        ui.panel(x, y, pw, ph);
        g.color(0xFFFFE08A);
        g.text((tip + 1) + " of " + TIPS.length, x + pw - ui.dp(16), y + ui.dp(26), ui.dp(11), Gfx.ALIGN_RIGHT, false);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, t[0], pw - ui.dp(80), ui.dp(16), true), x + ui.dp(16), y + ui.dp(28), ui.dp(16), Gfx.ALIGN_LEFT, true);
        ui.wrap(t[1], x + ui.dp(16), y + ui.dp(46) + ui.dp(10), tw, ui.dp(13), Ui.TEXT, 8);
        float bw = (pw - ui.dp(40)) / 2;
        ui.button("bt:done", x + ui.dp(16), y + ph - ui.dp(48), bw, ui.dp(38), "Skip tips", false, 13);
        ui.bigButton("bt:next", x + ui.dp(24) + bw, y + ph - ui.dp(48), bw, ui.dp(38), tip + 1 < TIPS.length ? "Next" : "Got it", Ui.ON);
    }

    // ------------------------------------------------------------------ the report

    /** The base's section of the report: the result, the numbers and each wave. Returns the y under it. */
    float report(Gfx g, float y, float m, float W, boolean header) {
        Base b = g0.w.base;
        Ui ui = g0.ui;
        if (header) {
            y += ui.dp(10);
            g.color(Ui.ACCENT);
            g.text("THE BASE: " + Base.SITE_NAMES[Math.max(0, b.site)].toUpperCase(), m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, true);
            y += ui.dp(20);
        } else {
            g.color(Ui.DIM);
            g.text(Base.SITE_NAMES[Math.max(0, b.site)], m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, true);
            y += ui.dp(18);
        }
        if (b.endWhy.length() > 0) {
            y += ui.wrap(b.endWhy, m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), Ui.TEXT, 3) + ui.dp(4);
        }
        String[][] rows = {
                {"Waves held", b.wavesHeld + (b.goal > 0 ? " of " + b.goal : "")},
                {"People saved (taken in)", "" + b.saved},
                {"Defenders lost", b.defendersLost + " of " + b.startDefenders + " at the start"},
                {"People lost", b.peopleLost + (b.teamsLost > 0 ? " (" + b.teamsLost + " scavenging)" : "")},
                {"Zombies put down", "" + b.kills},
                {"Supplies spent / scavenged", b.spentTotal + " / " + b.scavenged},
                {b.goal == 0 ? "Score" : "Score (if endless)", "" + b.score()}};
        for (String[] r : rows) {
            g.color(Ui.DIM);
            g.text(r[0], m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, false);
            g.color(Ui.TEXT);
            g.text(r[1], W - m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_RIGHT, true);
            y += ui.dp(18);
        }
        // each wave: a bar as long as it was big, red where people were lost
        if (!b.history.isEmpty()) {
            y += ui.dp(6);
            int max = 1;
            for (int[] h : b.history) max = Math.max(max, h[1]);
            float bx = m + ui.dp(70), bwid = W - m - bx - ui.dp(70);
            for (int[] h : b.history) {
                g.color(Ui.DIM);
                g.text("Wave " + h[0] + (h[3] == 1 ? ", night" : ""), m, y + ui.dp(11), ui.dp(11), Gfx.ALIGN_LEFT, false);
                g.color(h[3] == 1 ? 0xFF6A7CFF : 0xFFE0B040);
                g.fillRoundRect(bx, y + ui.dp(3), bwid * h[1] / max, ui.dp(9), ui.dp(3));
                g.color(h[2] > 0 ? 0xFFFF8A70 : Ui.GOOD);
                g.text(h[1] + " came" + (h[2] > 0 ? ", " + h[2] + " lost" : ""), W - m, y + ui.dp(11), ui.dp(11), Gfx.ALIGN_RIGHT, false);
                y += ui.dp(15);
            }
        }
        return y + ui.dp(8);
    }
}
