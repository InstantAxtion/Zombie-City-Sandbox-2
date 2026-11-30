package com.instantaxtion.zcs2;

/**
 * The planning phase's interface (Plan): a panel at the foot of the map with the budget, what can be put down
 * and its cost, Sell back, Patient zero and When, and Start outbreak; markers on the map for what was put down
 * and for patient zero (unless it's hidden). A tap on the map places the picked item, sells back the one under
 * it, or sets patient zero. Messages go through Game.toast, so they follow the Pop-ups setting. Everything it
 * changes in a world goes through Actions.plan.
 */
final class PlanScreens {
    private final Game g0;
    /** What a tap on the map does: an item to place (Plan.I_*), or SELL, or ZERO. */
    int tool = Plan.I_POLICE;
    static final int SELL = 100, ZERO = 101;
    static final int[] WHENS = {0, 15, 30, 60, 120};

    PlanScreens(Game game) {
        g0 = game;
    }

    boolean on() {
        World w = g0.w;
        return w != null && w.plan.active && g0.replay == null && !w.ended;
    }

    /** The plan's notes, through toast (the Pop-ups setting). */
    void drain() {
        World w = g0.w;
        if (w == null || w.plan.notes.isEmpty()) return;
        if (g0.replay == null) for (String n : w.plan.notes) g0.toast(n);
        w.plan.notes.clear();
    }

    /** A tap on the map while planning (world coordinates); true when it was the plan's. */
    boolean tap(float x, float y) {
        if (!on()) return false;
        World w = g0.w;
        if (tool == SELL) {
            Plan.Item it = w.plan.near(x, y, g0.ui.dp(30) / g0.cam.zoom);
            if (it == null) g0.toast("Tap something you put down");
            else if (Actions.planSell(w, it.id)) g0.toast(Plan.ITEM_NAMES[it.type] + " sold back: $" + Math.round(it.cost) + "M");
        } else if (tool == ZERO) {
            if (Actions.planZero(w, x, y)) g0.toast("Patient zero set");
        } else {
            int id = Actions.planPlace(w, tool, x, y);
            if (id > 0) g0.toast(Plan.ITEM_NAMES[tool] + " placed: " + Plan.costText(w.plan.cost(tool)));
        }
        drain();
        return true;
    }

    boolean onButton(String id) {
        World w = g0.w;
        if (w == null || !on()) return id.startsWith("pl:");
        if (id.startsWith("pl:item:")) tool = Integer.parseInt(id.substring(8));
        else if (id.equals("pl:items")) {
            final Plan p = w.plan;
            String[] opts = new String[Plan.ITEMS];
            for (int k = 0; k < Plan.ITEMS; k++) opts[k] = Plan.ITEM_NAMES[k] + "  " + Plan.costText(p.cost(k));
            g0.openPick("Place", opts, tool < Plan.ITEMS ? tool : 0, new Game.Pick() {
                public void pick(int k) {
                    tool = k;
                }
            });
        } else if (id.equals("pl:sell")) tool = SELL;
        else if (id.equals("pl:zero")) {
            if (w.plan.zeroMode == Plan.Z_PLAYER) tool = ZERO;
            else g0.toast(w.plan.zeroMode == Plan.Z_HIDDEN ? "Patient zero is hidden this time" : "This mission picks patient zero");
        } else if (id.equals("pl:when")) {
            if (w.plan.zeroMode != Plan.Z_PLAYER) g0.toast("This mission picks when");
            else {
                int k = 0;
                for (int i = 0; i < WHENS.length; i++) if (WHENS[i] == w.plan.delay) k = i;
                Actions.planWhen(w, WHENS[(k + 1) % WHENS.length]);
            }
        } else if (id.equals("pl:start")) {
            if (Actions.planStart(w)) {
                g0.paused = false;
                g0.toast("The outbreak has begun");
            }
        } else return id.startsWith("pl:");
        drain();
        return true;
    }

    static String when(int minutes) {
        return minutes == 0 ? "At once" : "In " + Ops.clock(minutes);
    }

    void draw(Gfx g) {
        drain();
        World w = g0.w;
        Plan p = w.plan;
        Ui ui = g0.ui;
        Camera cam = g0.cam;
        // the markers
        for (Plan.Item it : p.items) {
            float sx = cam.toScreenX(it.x), sy = cam.toScreenY(it.y);
            int col = it.type == Plan.I_POLICE || it.type == Plan.I_CHECKPOINT ? 0xFF4F86E8 : it.type == Plan.I_ARMY ? 0xFF5E9A4A
                    : it.type == Plan.I_QUARANTINE ? 0xFFE0A030 : it.type == Plan.I_EVAC ? 0xFF4FC0B0 : 0xFFB0B8C0;
            g.color(0xC0000000);
            g.fillCircle(sx, sy, ui.dp(9));
            g.color(col);
            g.fillCircle(sx, sy, ui.dp(7));
            g.color(0xFFFFFFFF);
            g.text(Plan.ITEM_NAMES[it.type].substring(0, 1), sx, sy + ui.dp(4), ui.dp(10), Gfx.ALIGN_CENTER, true);
        }
        if (p.zeroSet && p.zeroMode != Plan.Z_HIDDEN) {
            float sx = cam.toScreenX(p.zx), sy = cam.toScreenY(p.zy);
            g.color(0xD0000000);
            g.fillCircle(sx, sy, ui.dp(12));
            g.color(0xFFE0453A);
            g.fillCircle(sx, sy, ui.dp(10));
            g.color(0xFFFFFFFF);
            g.text("0", sx, sy + ui.dp(5), ui.dp(13), Gfx.ALIGN_CENTER, true);
        }
        // the panel
        int W = g.width(), H = g.height();
        float m = ui.dp(8), pw = Math.min(W - m * 2, ui.dp(560)), x = (W - pw) / 2;
        float bh = ui.dp(40), gap = ui.dp(6);
        float ph = ui.dp(34) + (bh + gap) * 2 + ui.dp(52) + ui.dp(22);
        float y = H - ph - m;
        ui.panel(x, y, pw, ph);
        ui.block(x, y, pw, ph);
        float ty = y + ui.dp(22);
        g.color(Ui.ACCENT);
        g.text("PLANNING", x + ui.dp(12), ty, ui.dp(Ui.M), Gfx.ALIGN_LEFT, true);
        g.color(p.money() < 3 ? Ui.WARN : Ui.TEXT);
        String money = "$" + Math.round(p.money()) + "M of $" + Math.round(p.budget) + "M" + (p.trustSpent > 0 ? "  ·  trust -" + Math.round(p.trustSpent) + "%" : "");
        g.text(Ui.fit(g, money, pw - ui.dp(110), ui.dp(Ui.M), true), x + pw - ui.dp(12), ty, ui.dp(Ui.M), Gfx.ALIGN_RIGHT, true);
        float by = y + ui.dp(34);
        // what to place: a dropdown (seven kinds don't fit across a phone)
        int item = tool < Plan.ITEMS ? tool : Plan.I_POLICE;
        ui.dropdown("pl:items", x + ui.dp(12), by, pw - ui.dp(24), bh, "Place: " + Plan.ITEM_NAMES[item] + "  " + Plan.costText(p.cost(item)), tool < Plan.ITEMS);
        by += bh + gap;
        float tw = (pw - ui.dp(24) - gap * 2) / 3;
        ui.button("pl:sell", x + ui.dp(12), by, tw, bh, "Sell back", tool == SELL, 12);
        String zl = p.zeroMode == Plan.Z_PLAYER ? "Patient zero" : p.zeroMode == Plan.Z_HIDDEN ? "Zero: hidden" : "Zero: set";
        ui.button("pl:zero", x + ui.dp(12) + tw + gap, by, tw, bh, zl, tool == ZERO, 12);
        ui.button("pl:when", x + ui.dp(12) + (tw + gap) * 2, by, tw, bh, Ui.fit(g, when(p.delay), tw - ui.dp(8), ui.dp(12), true), false, 12);
        by += bh + gap;
        ui.bigButton("pl:start", x + ui.dp(12), by, pw - ui.dp(24), ui.dp(46), "Start outbreak", Ui.ACCENT);
        by += ui.dp(46);
        String hint = tool == SELL ? "Tap something you put down to sell it back. Planning costs nothing to undo."
                : tool == ZERO ? "Tap the map where patient zero will be."
                : "Tap the map: " + Plan.ITEM_NAMES[tool].toLowerCase() + (tool >= Plan.I_QUARANTINE ? " (inside a town)" : "") + ", " + Plan.costText(p.cost(tool)) + ".";
        g.color(Ui.DIM);
        g.text(Ui.fit(g, hint, pw - ui.dp(24), ui.dp(Ui.S), false), x + ui.dp(12), by + ui.dp(16), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        g0.keepHud(x, y, x + pw, y + ph);
    }
}
