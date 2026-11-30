package com.instantaxtion.zcs2.v2;

import java.util.List;

/**
 * The app: its screens (main menu, missions, a mission's brief, quick game, progress, settings, help, the game, the
 * debrief),
 * touch input, the frame loop, saving when the app is put away, and picking a game up again.
 */
public final class Game {
    public static final int DOWN = 0, MOVE = 1, UP = 2, CANCEL = 3;
    static final int S_MENU = 0, S_MISSIONS = 1, S_BRIEF = 2, S_QUICK = 3, S_SETTINGS = 4, S_HELP = 5, S_LOADING = 6,
            S_PLAY = 7, S_DEBRIEF = 8, S_PROGRESS = 9;
    // actions (Ui ids below 100; Play's are 100 and up)
    static final int A_CONTINUE = 1, A_MISSIONS = 2, A_QUICK = 3, A_SETTINGS = 4, A_HELP = 5, A_BACK = 6, A_MISSION = 7,
            A_PLAN = 8, A_QUICK_ROW = 9, A_QUICK_NEW = 10, A_FPS = 11, A_VIBRATE = 12, A_RESET = 13, A_YES = 14, A_NO = 15,
            A_TAB = 16, A_RETRY = 17, A_NEXT = 18, A_TO_MENU = 19, A_TO_MISSIONS = 20, A_QUICK_PLAN = 21,
            A_PROGRESS = 22, A_BUY = 23, A_RESET_UPGRADES = 24;

    final Platform pf;
    /** Stars, best scores and upgrades (its own file); what's unlocked follows from it. */
    Progress progress;
    public final Ui ui = new Ui();
    int screen = S_MENU;
    Play play;
    /** The help screen was opened from the game's pause menu: back goes back there. */
    private boolean helpFromGame;
    boolean showFps, vibrate = true, startedEmptyOnce;
    /** Taps on targets nothing handles (tests check it stays 0: no dead buttons). */
    int unhandled;
    float fps = 60;

    // ---- the screens' state
    private int missionIdx;
    private int helpTab;
    private float scroll, scrollMax;
    private String confirm;
    private int confirmAction;
    private String loadingWhat = "";
    private int loadingFrames;
    private Runnable loading;
    private String error;
    private String continueInfo;
    // the debrief
    private Debrief debrief;
    // quick game choices
    private int qTown, qArea = 1, qPop = 1, qBudget = 1, qPz;
    private long qSeed = 1;
    static final int[] Q_AREA = {1600, 2400, 3200};
    static final int[] Q_POP = {1000, 2000, 3000, 5000};
    static final int[] Q_BUDGET = {3000, 5000, 8000, 12000};
    // the menu's moving backdrop
    private MapView backdrop;
    private float time;

    // ---- toasts
    private String toast;
    private float toastT;

    // ---- touch
    private final int[] pid = {-1, -1};
    private final float[] px = new float[2], py = new float[2], sx0 = new float[2], sy0 = new float[2];
    private boolean dragging, pinching, downOnButton;
    private int[] downTarget;
    private float lastTapX, lastTapY;
    private long lastTapAt;
    private long downAt;

    static final class Debrief {
        Scenario sc;
        int outcome, population, evacuated, sheltered, healthy, everInfected, killed, breaches, unitsLost, stars, score, detained, bused;
        int[] parts;
        boolean best;
        /** What this result unlocked, and the command points it earned. */
        List<String> unlocks = new java.util.ArrayList<String>();
        int newPoints;
        float seconds;
    }

    public Game(Platform pf) {
        this.pf = pf;
        Maps.scan(pf);
        progress = Progress.load(pf);
        if (progress.damaged) toast("Your progress file was damaged: " + (progress.totalStars() > 0 ? "the last good copy is back" : "starting afresh"));
        showFps = Boolean.parseBoolean(pf.pref("fps", "false"));
        vibrate = Boolean.parseBoolean(pf.pref("vibrate", "true"));
        try {
            qTown = Integer.parseInt(pf.pref("quick.town", "0"));
            qArea = Integer.parseInt(pf.pref("quick.area", "1"));
            qPop = Integer.parseInt(pf.pref("quick.pop", "1"));
            qBudget = Integer.parseInt(pf.pref("quick.budget", "1"));
            qPz = Integer.parseInt(pf.pref("quick.pz", "0"));
            qSeed = Long.parseLong(pf.pref("quick.seed", "1"));
        } catch (NumberFormatException ignored) {
            // defaults
        }
        refreshContinue();
    }

    // ------------------------------------------------------------------ the frame

    public void frame(Gfx g, float dt) {
        dt = Math.max(0, Math.min(dt, 0.1f));
        if (dt > 0) fps = fps * 0.9f + (1 / Math.max(dt, 0.001f)) * 0.1f;
        time += dt;
        ui.begin(g, pf.density());
        if (screen == S_LOADING && loading != null && loadingFrames++ > 0) {
            Runnable r = loading;
            loading = null;
            try {
                r.run();
            } catch (Throwable e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
                screen = S_MENU;
            }
        }
        if (screen == S_PLAY && play != null) play.update(dt);
        switch (screen) {
            case S_MENU: drawMenu(g); break;
            case S_MISSIONS: drawMissions(g); break;
            case S_BRIEF: drawBrief(g); break;
            case S_QUICK: drawQuick(g); break;
            case S_SETTINGS: drawSettings(g); break;
            case S_PROGRESS: drawProgress(g); break;
            case S_HELP: drawHelp(g); break;
            case S_LOADING: drawLoading(g); break;
            case S_PLAY: if (play != null) play.draw(ui, g); break;
            case S_DEBRIEF: drawDebrief(g); break;
            default:
        }
        if (confirm != null) drawConfirm(g);
        if (error != null) {
            toast(error);
            error = null;
        }
        drawToast(g, dt);
    }

    public void toast(String s) {
        toast = s;
        toastT = 2.6f;
    }

    void buzz(int ms) {
        if (vibrate) pf.vibrate(ms);
    }

    private void drawToast(Gfx g, float dt) {
        if (toast == null) return;
        toastT -= dt;
        if (toastT <= 0) {
            toast = null;
            return;
        }
        float d = ui.d, a = Math.min(1, toastT * 3);
        List<String> lines = ui.wrap(toast, 14, true, Math.min(ui.w - 64 * d, 360 * d));
        float lh = 20 * d, h = lines.size() * lh + 18 * d, w = 0;
        for (String l : lines) w = Math.max(w, ui.tw(l, 14, true));
        w += 32 * d;
        float x = (ui.w - w) / 2, y = screen == S_PLAY ? 96 * d : ui.h - 190 * d - h;
        g.color(Ui.alpha(0xF01C2330, a));
        g.fillRoundRect(x, y, w, h, h / 2 > 22 * d ? 16 * d : h / 2);
        for (int k = 0; k < lines.size(); k++)
            ui.text(lines.get(k), ui.w / 2f, y + 9 * d + lh * k + 15 * d, 14, Ui.alpha(0xFFFFFFFF, a), Gfx.ALIGN_CENTER, true);
    }

    // ------------------------------------------------------------------ common pieces

    private float header(Gfx g, String title) {
        float d = ui.d;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        ui.iconButton(30 * d, 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.text(title, 62 * d, 40 * d, 22, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        return 68 * d;
    }

    /** A scrolling area from y0 to y1: content drawn at y - scroll; returns the offset to draw at. */
    private float scrollArea(Gfx g, float y0, float y1, float contentH) {
        scrollMax = Math.max(0, contentH - (y1 - y0));
        scroll = Math.max(0, Math.min(scrollMax, scroll));
        g.save();
        g.clip(0, y0, ui.w, y1 - y0);
        return y0 - scroll;
    }

    private void endScroll(Gfx g, float y0, float y1) {
        g.restore();
        float d = ui.d;
        if (scrollMax > 0) {
            float track = y1 - y0, bar = Math.max(30 * d, track * track / (track + scrollMax));
            float by = y0 + (track - bar) * (scroll / scrollMax);
            g.color(0x55FFFFFF);
            g.fillRoundRect(ui.w - 5 * d, by, 3 * d, bar, 1.5f * d);
        }
    }

    // ------------------------------------------------------------------ main menu

    private void drawMenu(Gfx g) {
        float d = ui.d;
        if (backdrop == null) {
            Scenario s = new Scenario();
            s.genSeed = 7;
            s.genSideM = 2048;
            s.areaM = 2048;
            try {
                backdrop = new MapView(s.buildTown(), pf);
            } catch (java.io.IOException ignored) {
                // a generated town needs no files
            }
        }
        if (backdrop != null) {
            backdrop.vw = ui.w;
            backdrop.vh = ui.h;
            backdrop.zoom = Math.max(0.6f, ui.w / 900f);
            float t = time * 6;
            backdrop.cx = 1024 + (float) Math.sin(t / 60) * 300;
            backdrop.cy = 1000 + (float) Math.cos(t / 80) * 200;
            backdrop.drawMap(g, 4);
        }
        g.color(0xD80E131A);
        g.fillRect(0, 0, ui.w, ui.h);
        float cx = ui.w / 2f, ty = ui.h * 0.22f;
        ui.text("ZOMBIE CITY", cx, ty, 36, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.text("SANDBOX 2", cx, ty + 34 * d, 20, Ui.ACCENT, Gfx.ALIGN_CENTER, true);
        g.color(Ui.ACCENT);
        g.fillRect(cx - 22 * d, ty + 50 * d, 44 * d, 3 * d);
        ui.text(Texts.TAGLINE, cx, ty + 78 * d, 15, Ui.MUTED, Gfx.ALIGN_CENTER, false);

        float bw = Math.min(ui.w - 48 * d, 360 * d), gap = 10 * d, bx = (ui.w - bw) / 2;
        // five or six rows of buttons under the title: smaller on a short screen, 48 dp at least
        int rows = continueInfo != null ? 6 : 5;
        float bh = Math.max(48 * d, Math.min(58 * d, (ui.h - 48 * d - (ty + 96 * d) - (rows - 1) * gap) / rows));
        float y = ui.h - 48 * d - bh;
        float half = (bw - gap) / 2;
        ui.button(bx, y, half, bh, "Settings", Ui.S_SECONDARY, A_SETTINGS, 0);
        ui.button(bx + half + gap, y, half, bh, "Help", Ui.S_SECONDARY, A_HELP, 0);
        y -= bh + gap;
        int pts = progress.pointsFree();
        ui.button(bx, y, bw, bh, "Progress", progress.totalStars() + " of " + Missions.all().size() * 3 + " stars"
                + (pts > 0 ? "  ·  " + pts + " point" + (pts == 1 ? "" : "s") + " to spend" : ""), Ui.S_SECONDARY, true, A_PROGRESS, 0);
        y -= bh + gap;
        ui.button(bx, y, bw, bh, "Quick game", "any town, your rules", Ui.S_SECONDARY, true, A_QUICK, 0);
        y -= bh + gap;
        boolean cont = continueInfo != null;
        ui.button(bx, y, bw, bh, "Missions", missionsDone() + " of " + Missions.all().size() + " won", cont ? Ui.S_SECONDARY : Ui.S_PRIMARY, true, A_MISSIONS, 0);
        if (cont) {
            y -= bh + gap;
            ui.button(bx, y, bw, bh, "Continue", continueInfo, Ui.S_PRIMARY, true, A_CONTINUE, 0);
        }
        ui.text("Version " + Texts.VERSION, cx, ui.h - 18 * d, 11, 0xFF5D6877, Gfx.ALIGN_CENTER, false);
    }

    private int missionsDone() {
        return progress.missionsWon();
    }

    int stars(String id) {
        return progress.stars(id);
    }

    int best(String id) {
        return progress.best(id);
    }

    /** Mission idx's scenario, ready to play with the player's unlocks and upgrades (null if its town is missing). */
    Scenario missionScenario(int idx) {
        Scenario sc = Missions.all().get(idx).scenario();
        if (sc != null) progress.applyTo(sc);
        return sc;
    }

    /** Why mission idx is locked: the mission before it needs a star. */
    static String lockedText(int idx) {
        return "Win " + Missions.all().get(idx - 1).title + " (1 star) to unlock";
    }

    // ------------------------------------------------------------------ missions

    private void drawMissions(Gfx g) {
        float d = ui.d, top = header(g, "Missions");
        List<Missions.Mission> all = Missions.all();
        float ch = 112 * d, gap = 10 * d, pad = 16 * d;
        float y0 = top + 8 * d, y1 = ui.h;
        float oy = scrollArea(g, y0, y1, all.size() * (ch + gap) + 24 * d);
        for (int k = 0; k < all.size(); k++) {
            Missions.Mission m = all.get(k);
            float y = oy + k * (ch + gap), x = pad, w = ui.w - pad * 2;
            if (y + ch < y0 || y > y1) continue;
            boolean p = ui.pressX >= x && ui.pressY >= y && ui.pressX < x + w && ui.pressY < y + ch;
            g.color(p ? Ui.CARD_HI : Ui.CARD);
            g.fillRoundRect(x, y, w, ch, 16 * d);
            int st = stars(m.id);
            float tx = x + 66 * d;
            if (!progress.missionUnlocked(k)) {
                // locked: greyed, a padlock, and what opens it
                g.color(Ui.BG2);
                g.fillRoundRect(x, y, w, ch, 16 * d);
                g.color(Ui.CARD);
                g.fillCircle(x + 34 * d, y + ch / 2, 18 * d);
                Ui.lock(g, x + 34 * d, y + ch / 2, 7 * d, 0xFF5D6877);
                ui.text(m.title, tx, y + 32 * d, 18, 0xFF6B7787, Gfx.ALIGN_LEFT, true);
                ui.text(m.town, tx, y + 52 * d, 13, 0xFF505B69, Gfx.ALIGN_LEFT, false);
                ui.text(lockedText(k), tx, y + 80 * d, 13, 0xFF8A7B5A, Gfx.ALIGN_LEFT, true);
                if (y >= y0 - ch && y < y1) ui.hit(x, Math.max(y, y0), w, Math.min(y + ch, y1) - Math.max(y, y0), A_MISSION, k);
                continue;
            }
            g.color(st > 0 ? Ui.GREEN : Ui.CARD_HI);
            g.fillCircle(x + 34 * d, y + ch / 2, 18 * d);
            ui.text(Integer.toString(k + 1), x + 34 * d, y + ch / 2 + 6 * d, 17, Ui.TEXT, Gfx.ALIGN_CENTER, true);
            ui.text(m.title, tx, y + 32 * d, 18, Ui.TEXT, Gfx.ALIGN_LEFT, true);
            ui.text(m.town, tx, y + 52 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.text(m.tagline, tx, y + 74 * d, 13, 0xFFC9D2DD, Gfx.ALIGN_LEFT, false);
            for (int s = 0; s < 3; s++) ui.star(tx + 8 * d + s * 20 * d, y + 94 * d, 8 * d, s < st, s < st ? Ui.STAR : 0xFF3A4656);
            int b = best(m.id);
            if (b > 0) ui.text("Best " + Ui.thousands(b), x + w - 14 * d, y + 98 * d, 12, Ui.MUTED, Gfx.ALIGN_RIGHT, false);
            g.color(Ui.MUTED);
            float ax = x + w - 20 * d, ay = y + 40 * d;
            g.line(ax - 4 * d, ay - 6 * d, ax + 2 * d, ay, 2 * d);
            g.line(ax + 2 * d, ay, ax - 4 * d, ay + 6 * d, 2 * d);
            if (y >= y0 - ch && y < y1) ui.hit(x, Math.max(y, y0), w, Math.min(y + ch, y1) - Math.max(y, y0), A_MISSION, k);
        }
        endScroll(g, y0, y1);
    }

    private void drawBrief(Gfx g) {
        float d = ui.d;
        Missions.Mission m = Missions.all().get(missionIdx);
        Scenario sc = missionScenario(missionIdx);
        String locked = sc == null ? "" : lockedText(sc, m);
        String ups = sc == null ? "" : upgradesText(sc);
        float top = header(g, m.title), pad = 18 * d, w = ui.w - pad * 2;
        float y0 = top, y1 = ui.h - 90 * d;
        float content = 40 * d + ui.paraHeight(sc == null ? "" : sc.brief, w, 15, false) + 330 * d;
        if (sc != null) {
            content += ui.paraHeight(allowedText(sc), w - 130 * d, 14, true) + (sc.events.size() > 0 ? 44 * d + sc.events.size() * 30 * d : 0);
            if (locked.length() > 0) content += 38 * d + ui.paraHeight(locked, w - 130 * d, 14, false);
            if (ups.length() > 0) content += 38 * d + ui.paraHeight(ups, w - 130 * d, 14, false);
            for (int s = 0; s < 3; s++) content += ui.paraHeight(targetText(sc, s), w - 70 * d, 14, false) - 18 * d;
        }
        float oy = scrollArea(g, y0, y1, content);
        float y = oy + 14 * d;
        ui.text(m.town, pad, y + 6 * d, 15, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 22 * d;
        if (sc == null) {
            ui.text("This town's map is missing.", pad, y + 20 * d, 15, Ui.ACCENT, Gfx.ALIGN_LEFT, true);
            endScroll(g, y0, y1);
            return;
        }
        if (!sc.generated()) {
            ui.text("Map data " + ZcmMap.OSM_CREDIT, pad, y + 6 * d, 11, 0xFF6B7787, Gfx.ALIGN_LEFT, false);
            y += 16 * d;
        }
        y += 18 * d;
        y += ui.para(sc.brief, pad, y, w, 15, 0xFFD7DEE7, false);
        y += 12 * d;
        String[][] facts = {
                {"People", Ui.thousands(sc.population)},
                {"Budget", Ui.money(sc.budget) + (sc.upgrades[Progress.U_BUDGET] > 0 ? " (+" + Progress.U_STEP[Progress.U_BUDGET] * sc.upgrades[Progress.U_BUDGET] + "%)" : "")},
                {"Clock", (sc.timeLimit / 60) + " minutes of game time"},
                {"Patient zero", sc.pzCount + " cases, place known"},
                {"Breaches allowed", Integer.toString(sc.breachesAllowed)},
        };
        for (String[] f : facts) {
            g.color(Ui.LINE);
            g.fillRect(pad, y, w, 1);
            ui.text(f[0], pad, y + 26 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.text(f[1], pad + w, y + 26 * d, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += 38 * d;
        }
        // what you have: wrapped, right-aligned under its label
        g.color(Ui.LINE);
        g.fillRect(pad, y, w, 1);
        ui.text("You have", pad, y + 26 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        java.util.List<String> lines = ui.wrap(allowedText(sc), 14, true, w - 130 * d);
        for (int k = 0; k < lines.size(); k++) ui.text(lines.get(k), pad + w, y + 26 * d + k * 20 * d, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
        y += 18 * d + lines.size() * 20 * d;
        String[][] more = {{"Locked", locked}, {"Upgrades", ups}};
        for (String[] r : more) {
            if (r[1].length() == 0) continue;
            y += 12 * d;
            g.color(Ui.LINE);
            g.fillRect(pad, y, w, 1);
            ui.text(r[0], pad, y + 26 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            lines = ui.wrap(r[1], 14, false, w - 130 * d);
            for (int k = 0; k < lines.size(); k++) ui.text(lines.get(k), pad + w, y + 26 * d + k * 20 * d, 14, 0xFFAEB8C4, Gfx.ALIGN_RIGHT, false);
            y += 18 * d + lines.size() * 20 * d;
        }
        if (sc.events.size() > 0) {
            y += 26 * d;
            ui.text("Expect", pad, y, 14, Ui.MUTED, Gfx.ALIGN_LEFT, true);
            y += 8 * d;
            for (Scenario.Event e : sc.events) {
                g.color(Ui.AMBER);
                g.fillCircle(pad + 5 * d, y + 15 * d, 4 * d);
                ui.text(Play.clock(e.at), pad + 18 * d, y + 20 * d, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                ui.text(Play.eventName(e), pad + 70 * d, y + 20 * d, 14, 0xFFD7DEE7, Gfx.ALIGN_LEFT, false);
                y += 30 * d;
            }
        }
        y += 30 * d;
        ui.text("Targets", pad, y, 14, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 12 * d;
        for (int s = 0; s < 3; s++) {
            for (int k = 0; k <= s; k++) ui.star(pad + 9 * d + k * 20 * d, y + 14 * d, 8 * d, true, Ui.STAR);
            y += ui.para(targetText(sc, s), pad + 70 * d, y + 19 * d, w - 70 * d, 14, Ui.TEXT, false) + 9 * d;
        }
        endScroll(g, y0, y1);
        ui.button(pad, ui.h - 76 * d, w, 58 * d, "Plan defenses", Ui.S_PRIMARY, A_PLAN, missionIdx);
    }

    /** What earns a star: the share saved, and for some stars containment or few breaches. */
    static String targetText(Scenario sc, int s) {
        String t = "Save " + Math.round(sc.stars[s] * 100) + "% of the people";
        if (sc.containStars > 0 && s + 1 >= sc.containStars) t += ", and contain it";
        if (s == 2 && sc.breaches3 >= 0) t += sc.breaches3 == 0 ? ", with no breaches" : ", with " + sc.breaches3 + " breaches at most";
        return t;
    }

    private static String allowedText(Scenario sc) {
        StringBuilder b = new StringBuilder();
        for (int k : Play.TOOL_ORDER) {
            if (!sc.allowed[k]) continue;
            if (b.length() > 0) b.append(", ");
            b.append(PLURAL[k]);
        }
        String s = b.toString();
        return s.length() == 0 ? "nothing" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** The mission's tools the player hasn't unlocked yet, with the stars each takes ("" if none). */
    private static String lockedText(Scenario sc, Missions.Mission m) {
        StringBuilder b = new StringBuilder();
        for (int k : Play.TOOL_ORDER) {
            if (!m.base.allowed[k] || sc.allowed[k]) continue;
            if (b.length() > 0) b.append(", ");
            b.append(PLURAL[k]).append(" (").append(Progress.stars(Progress.TOOL_STARS[k])).append(")");
        }
        String s = b.toString();
        return s.length() == 0 ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** The force upgrades this game is played with ("" if none). */
    static String upgradesText(Scenario sc) {
        StringBuilder b = new StringBuilder();
        for (int u = 0; u < Progress.UPGRADES; u++) {
            if (sc.upgrades[u] == 0) continue;
            if (b.length() > 0) b.append(", ");
            b.append(Progress.U_NAME[u]).append(' ').append(sc.upgrades[u]);
        }
        return b.toString();
    }

    private static final String[] PLURAL = {"police", "army", "roadblocks", "safe zones", "checkpoints", "snipers", "fences", "supply points"};

    // ------------------------------------------------------------------ quick game

    private String quickTownName() {
        List<Maps.Entry> maps = Maps.list();
        int t = floorMod(qTown, maps.size() + 1);
        if (t == 0) return TownGen.nameFor(qSeed) + " (made up)";
        return maps.get(t - 1).name;
    }

    private void drawQuick(Gfx g) {
        float d = ui.d, top = header(g, "Quick game"), pad = 16 * d, w = ui.w - pad * 2;
        List<Maps.Entry> maps = Maps.list();
        int t = floorMod(qTown, maps.size() + 1);
        boolean open = quickTownOpen();
        String sub = !open ? "Locked: w" + quickTownRequirement().substring(1) : t == 0 ? "A new town from a seed" : maps.get(t - 1).region + "  ·  " + ZcmMap.OSM_CREDIT;
        String[][] rows = {
                {"Town", quickTownName(), sub},
                {"Area", new String[]{"Small", "Medium", "Large"}[qArea] + "  ·  " + (Q_AREA[qArea] / 1000f) + " km", "How much of the town you defend"},
                {"People", Ui.thousands(Q_POP[qPop]), "More people, more to save, slower phones"},
                {"Budget", Ui.money(Q_BUDGET[qBudget]), "To spend on defenses"},
                {"Patient zero", qPz == 0 ? "You pick" : "Somewhere random", qPz == 0 ? "Tap the map while planning" : "Unknown until it starts"},
        };
        float y = top + 8 * d, rh = 78 * d;
        for (int k = 0; k < rows.length; k++) {
            g.color(Ui.CARD);
            g.fillRoundRect(pad, y, w, rh - 8 * d, 14 * d);
            ui.text(rows[k][0], pad + 16 * d, y + 22 * d, 12, Ui.MUTED, Gfx.ALIGN_LEFT, true);
            boolean lockedRow = k == 0 && !open;
            float lx = pad + 16 * d;
            if (lockedRow) {
                Ui.lock(g, lx + 7 * d, y + 39 * d, 6 * d, 0xFF8A7B5A);
                lx += 22 * d;
            }
            ui.text(rows[k][1], lx, y + 44 * d, 16, lockedRow ? 0xFF6B7787 : Ui.TEXT, Gfx.ALIGN_LEFT, true);
            ui.text(rows[k][2], pad + 16 * d, y + 62 * d, 11, lockedRow ? 0xFFB59A62 : 0xFF6B7787, Gfx.ALIGN_LEFT, false);
            float bs = 44 * d, by = y + (rh - 8 * d - bs) / 2;
            arrowButton(g, pad + w - bs * 2 - 14 * d, by, bs, false, k);
            arrowButton(g, pad + w - bs - 8 * d, by, bs, true, k);
            y += rh;
        }
        if (t == 0) {
            ui.button(pad, y + 4 * d, w, 48 * d, "Make another town", Ui.S_GHOST, A_QUICK_NEW, 0);
            y += 56 * d;
        }
        if (open) ui.button(pad, ui.h - 76 * d, w, 58 * d, "Plan defenses", Ui.S_PRIMARY, A_QUICK_PLAN, 0);
        else ui.button(pad, ui.h - 76 * d, w, 58 * d, "Town locked", quickTownRequirement(), Ui.S_SECONDARY, true, A_QUICK_PLAN, 0);
    }

    /** Is the quick game's town open (a made-up one always is; a bundled real one once a mission there has a star)? */
    boolean quickTownOpen() {
        List<Maps.Entry> maps = Maps.list();
        int t = floorMod(qTown, maps.size() + 1);
        return t == 0 || progress.townUnlocked(maps.get(t - 1).name);
    }

    private String quickTownRequirement() {
        List<Maps.Entry> maps = Maps.list();
        int t = floorMod(qTown, maps.size() + 1);
        Missions.Mission m = t == 0 ? null : Progress.firstMissionIn(maps.get(t - 1).name);
        return m == null ? "" : "Win " + m.title + " to play here";
    }

    private void arrowButton(Gfx g, float x, float y, float s, boolean right, int row) {
        float d = ui.d;
        boolean p = ui.pressX >= x && ui.pressY >= y && ui.pressX < x + s && ui.pressY < y + s;
        g.color(p ? Ui.LINE : Ui.CARD_HI);
        g.fillRoundRect(x, y, s, s, 10 * d);
        g.color(Ui.TEXT);
        float cx = x + s / 2, cy = y + s / 2, a = 6 * d * (right ? 1 : -1);
        g.line(cx - a * 0.5f, cy - 7 * d, cx + a * 0.5f, cy, 2.5f * d);
        g.line(cx + a * 0.5f, cy, cx - a * 0.5f, cy + 7 * d, 2.5f * d);
        ui.hit(x, y, s, s, A_QUICK_ROW, row * 2 + (right ? 1 : 0));
    }

    private void quickRow(int arg) {
        int row = arg / 2, dir = arg % 2 == 1 ? 1 : -1;
        switch (row) {
            case 0: qTown += dir; break;
            case 1: qArea = floorMod(qArea + dir, Q_AREA.length); break;
            case 2: qPop = floorMod(qPop + dir, Q_POP.length); break;
            case 3: qBudget = floorMod(qBudget + dir, Q_BUDGET.length); break;
            default: qPz = 1 - qPz;
        }
        saveQuick();
    }

    private void saveQuick() {
        pf.setPref("quick.town", Integer.toString(qTown));
        pf.setPref("quick.area", Integer.toString(qArea));
        pf.setPref("quick.pop", Integer.toString(qPop));
        pf.setPref("quick.budget", Integer.toString(qBudget));
        pf.setPref("quick.pz", Integer.toString(qPz));
        pf.setPref("quick.seed", Long.toString(qSeed));
    }

    Scenario quickScenario() {
        Scenario s = new Scenario();
        List<Maps.Entry> maps = Maps.list();
        int t = floorMod(qTown, maps.size() + 1);
        s.id = "quick";
        s.title = "Quick game: " + (t == 0 ? TownGen.nameFor(qSeed) : maps.get(t - 1).name);
        if (t == 0) {
            s.mapId = 0;
            s.genSeed = qSeed;
            s.genSideM = Math.max(2048, Q_AREA[qArea] + 256);
        } else s.mapId = maps.get(t - 1).id;
        s.areaM = Q_AREA[qArea];
        s.population = Q_POP[qPop];
        s.budget = Q_BUDGET[qBudget];
        s.seed = qSeed * 31 + qTown * 7 + qArea * 3 + qPop;
        s.pzFixed = false;
        s.pzHidden = qPz == 1;
        s.pzCount = 2;
        s.timeLimit = 1800;
        s.breachesAllowed = 10;
        progress.applyTo(s);
        return s;
    }

    // ------------------------------------------------------------------ progress

    private void drawProgress(Gfx g) {
        float d = ui.d, pad = 16 * d, w = ui.w - pad * 2;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        float y0 = 68 * d, y1 = ui.h;
        List<Missions.Mission> all = Missions.all();
        float upH = 98 * d, mRow = 52 * d, tRow = 36 * d;
        float content = 150 * d + 66 * d + Progress.UPGRADES * upH + 60 * d + 50 * d + 4 * tRow + 3 * tRow + 50 * d + all.size() * mRow + 30 * d;
        float y = scrollArea(g, y0, y1, content) + 6 * d;
        int total = progress.totalStars(), max = all.size() * 3, free = progress.pointsFree();

        // the summary: stars, missions won, points, and the next unlock
        g.color(Ui.CARD);
        g.fillRoundRect(pad, y, w, 136 * d, 16 * d);
        ui.star(pad + 34 * d, y + 38 * d, 17 * d, true, Ui.STAR);
        ui.text(total + " of " + max + " stars", pad + 62 * d, y + 38 * d, 22, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.text(progress.missionsWon() + " of " + all.size() + " missions won", pad + 62 * d, y + 58 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        g.color(Ui.CARD_HI);
        g.fillRoundRect(pad + 14 * d, y + 74 * d, w - 28 * d, 8 * d, 4 * d);
        g.color(Ui.STAR);
        g.fillRoundRect(pad + 14 * d, y + 74 * d, Math.max(8 * d, (w - 28 * d) * total / (float) max), 8 * d, 4 * d);
        int next = progress.nextTool();
        String nextText = next < 0 ? "Every tool unlocked" : "Next: " + Plan.NAME[next].toLowerCase() + "s at " + Progress.stars(Progress.TOOL_STARS[next])
                + " (" + (Progress.TOOL_STARS[next] - total) + " to go)";
        ui.text(nextText, pad + 14 * d, y + 104 * d, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.text(free + " command point" + (free == 1 ? "" : "s") + " to spend  ·  one for every star", pad + 14 * d, y + 124 * d, 12, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        y += 150 * d;

        // the upgrades shop
        ui.text("Force upgrades", pad, y + 22 * d, 17, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.text("Each is fixed for a game once you start planning it", pad, y + 40 * d, 11, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        y += 52 * d;
        for (int u = 0; u < Progress.UPGRADES; u++) {
            int lv = progress.upgrades[u], cost = progress.nextCost(u);
            g.color(Ui.CARD);
            g.fillRoundRect(pad, y, w, upH - 10 * d, 14 * d);
            ui.text(Progress.U_NAME[u], pad + 14 * d, y + 26 * d, 16, Ui.TEXT, Gfx.ALIGN_LEFT, true);
            for (int t = 0; t < Progress.TIERS; t++) {
                g.color(t < lv ? Ui.STAR : Ui.CARD_HI);
                g.fillRoundRect(pad + 14 * d + t * 22 * d, y + 38 * d, 18 * d, 6 * d, 3 * d);
            }
            String now = lv == 0 ? "Next: " + Progress.effect(u, 1).toLowerCase() : Progress.effect(u, lv);
            float bw = 104 * d;
            List<String> lines = ui.wrap(now, 12, false, w - bw - 40 * d);
            for (int k = 0; k < Math.min(2, lines.size()); k++)
                ui.text(lines.get(k), pad + 14 * d, y + 62 * d + k * 15 * d, 12, lv == 0 ? Ui.MUTED : 0xFFC9D2DD, Gfx.ALIGN_LEFT, false);
            float bx = pad + w - bw - 10 * d, by = y + 14 * d, bh = upH - 38 * d;
            boolean can = cost > 0 && cost <= free;
            if (cost == 0) progressButton(g, bx, by, bw, bh, "Maxed", "tier 3 of 3", Ui.S_SECONDARY, false, A_BUY, u, y0, y1);
            else progressButton(g, bx, by, bw, bh, "Upgrade", cost + " point" + (cost == 1 ? "" : "s"), can ? Ui.S_PRIMARY : Ui.S_SECONDARY, can, A_BUY, u, y0, y1);
            y += upH;
        }
        int spent = progress.pointsSpent();
        progressButton(g, pad, y, w, 50 * d, "Reset upgrades", spent > 0 ? "all " + spent + " points back" : "nothing bought yet",
                Ui.S_GHOST, spent > 0, A_RESET_UPGRADES, 0, y0, y1);
        y += 64 * d;

        // the unlock track: tools by stars, then the quick game's towns
        ui.text("Unlocks", pad, y + 22 * d, 17, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        y += 36 * d;
        float cw = (w - 8 * d) / 2;
        for (int k = 0; k < Play.TOOL_ORDER.length; k++) {
            int kind = Play.TOOL_ORDER[k];
            float cx = pad + (k % 2) * (cw + 8 * d), cy = y + (k / 2) * tRow;
            boolean open = progress.toolUnlocked(kind);
            g.color(open ? Ui.CARD : Ui.BG2);
            g.fillRoundRect(cx, cy, cw, tRow - 6 * d, 10 * d);
            if (open) {
                g.color(Play.kindColor(kind));
                g.fillCircle(cx + 14 * d, cy + (tRow - 6 * d) / 2, 5 * d);
            } else Ui.lock(g, cx + 14 * d, cy + (tRow - 6 * d) / 2, 5 * d, 0xFF5D6877);
            ui.text(Plan.SHORT[kind], cx + 28 * d, cy + 20 * d, 13, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            String when = Progress.TOOL_STARS[kind] == 0 ? "from the start" : Progress.stars(Progress.TOOL_STARS[kind]);
            ui.text(when, cx + cw - 10 * d, cy + 20 * d, 11, open ? Ui.MUTED : 0xFFB59A62, Gfx.ALIGN_RIGHT, false);
        }
        y += 4 * tRow + 4 * d;
        for (String town : new String[]{"Mystic", "Kinsale", "Lindau"}) {
            Missions.Mission m = Progress.firstMissionIn(town);
            if (m == null) continue;
            boolean open = progress.townUnlocked(town);
            g.color(open ? Ui.CARD : Ui.BG2);
            g.fillRoundRect(pad, y, w, tRow - 6 * d, 10 * d);
            if (open) {
                g.color(Ui.GREEN);
                g.fillCircle(pad + 14 * d, y + (tRow - 6 * d) / 2, 5 * d);
            } else Ui.lock(g, pad + 14 * d, y + (tRow - 6 * d) / 2, 5 * d, 0xFF5D6877);
            ui.text(town + " for quick games", pad + 28 * d, y + 20 * d, 13, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            ui.text(open ? "open" : "win " + m.title, pad + w - 10 * d, y + 20 * d, 11, open ? Ui.MUTED : 0xFFB59A62, Gfx.ALIGN_RIGHT, false);
            y += tRow;
        }
        y += 14 * d;

        // the missions: best stars and score
        ui.text("Missions", pad, y + 22 * d, 17, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        y += 36 * d;
        for (int k = 0; k < all.size(); k++) {
            Missions.Mission m = all.get(k);
            boolean open = progress.missionUnlocked(k);
            g.color(open ? Ui.CARD : Ui.BG2);
            g.fillRoundRect(pad, y, w, mRow - 6 * d, 12 * d);
            if (open) ui.text(Integer.toString(k + 1), pad + 18 * d, y + 28 * d, 14, Ui.MUTED, Gfx.ALIGN_CENTER, true);
            else Ui.lock(g, pad + 18 * d, y + 23 * d, 5 * d, 0xFF5D6877);
            ui.text(m.title, pad + 36 * d, y + 20 * d, 14, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            int st = progress.stars(m.id), b = progress.best(m.id);
            ui.text(!open ? lockedText(k) : b > 0 ? "Best " + Ui.thousands(b) : "Not won yet", pad + 36 * d, y + 37 * d, 11,
                    open ? Ui.MUTED : 0xFFB59A62, Gfx.ALIGN_LEFT, false);
            for (int s = 0; s < 3; s++)
                ui.star(pad + w - 60 * d + s * 20 * d, y + (mRow - 6 * d) / 2, 8 * d, s < st, s < st ? Ui.STAR : 0xFF3A4656);
            y += mRow;
        }
        endScroll(g, y0, y1);
        // the header on top (the list scrolls under it)
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, y0);
        ui.hit(0, 0, ui.w, y0, -1, 0); // taps here aren't for a button scrolled under it
        ui.iconButton(30 * d, 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.text("Progress", 62 * d, 40 * d, 22, Ui.TEXT, Gfx.ALIGN_LEFT, true);
    }

    /** A button in the scrolling progress list: tappable only where it shows (between y0 and y1). */
    private void progressButton(Gfx g, float x, float y, float w, float h, String label, String sub, int style, boolean enabled,
                                int id, int arg, float y0, float y1) {
        // drawn faded when it can't be used, but a tap still says why
        ui.button(x, y, w, h, label, sub, style, enabled, id, arg);
        if (!enabled && y + h > y0 && y < y1) ui.hit(x, Math.max(y, y0), w, Math.min(y + h, y1) - Math.max(y, y0), id, arg);
    }

    private void saveProgress() {
        try {
            progress.save(pf);
        } catch (java.io.IOException e) {
            toast("Couldn't save your progress: " + e.getMessage());
        }
    }

    private void buy(int u) {
        int cost = progress.nextCost(u);
        if (cost == 0) {
            toast(Progress.U_NAME[u] + " is at its top tier");
            return;
        }
        if (!progress.buy(u)) {
            int need = cost - progress.pointsFree();
            toast("That takes " + cost + " point" + (cost == 1 ? "" : "s") + ": earn " + need + " more star" + (need == 1 ? "" : "s"));
            return;
        }
        saveProgress();
        toast(Progress.U_NAME[u] + " " + progress.upgrades[u] + ": " + Progress.effect(u, progress.upgrades[u]).toLowerCase());
        buzz(10);
    }

    // ------------------------------------------------------------------ settings and help

    private void drawSettings(Gfx g) {
        float d = ui.d, top = header(g, "Settings"), pad = 16 * d, w = ui.w - pad * 2, rh = 64 * d;
        float y = top + 8 * d;
        String[][] rows = {{"Show frame rate", "In the corner while playing"}, {"Vibration", "A buzz when something goes wrong"}};
        boolean[] on = {showFps, vibrate};
        for (int k = 0; k < 2; k++) {
            g.color(Ui.CARD);
            g.fillRoundRect(pad, y, w, rh - 8 * d, 14 * d);
            ui.text(rows[k][0], pad + 16 * d, y + 25 * d, 16, Ui.TEXT, Gfx.ALIGN_LEFT, true);
            ui.text(rows[k][1], pad + 16 * d, y + 43 * d, 12, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.toggle(pad, y, pad + w - 14 * d, rh - 8 * d, on[k], k == 0 ? A_FPS : A_VIBRATE);
            y += rh;
        }
        y += 8 * d;
        ui.text(Texts.NAME + " " + Texts.VERSION, ui.w / 2f, y + 16 * d, 12, Ui.MUTED, Gfx.ALIGN_CENTER, false);
        // out of the way at the bottom, and it asks first
        ui.button(pad, ui.h - 74 * d, w, 52 * d, "Reset progress", "stars, unlocks, upgrades and the saved game", Ui.S_DANGER, true, A_RESET, 0);
    }

    private void drawHelp(Gfx g) {
        float d = ui.d, top = header(g, "Help"), pad = 16 * d, w = ui.w - pad * 2;
        String[] tabs = {"How to play", "What's new", "Credits"};
        float tw = w / 3, th = 42 * d, ty = top + 4 * d;
        g.color(Ui.CARD);
        g.fillRoundRect(pad, ty, w, th, 12 * d);
        for (int k = 0; k < 3; k++) {
            if (k == helpTab) {
                g.color(Ui.CARD_HI);
                g.fillRoundRect(pad + k * tw + 3 * d, ty + 3 * d, tw - 6 * d, th - 6 * d, 10 * d);
            }
            ui.text(tabs[k], pad + k * tw + tw / 2, ty + th / 2 + 5 * d, 14, k == helpTab ? Ui.TEXT : Ui.MUTED, Gfx.ALIGN_CENTER, true);
            ui.hit(pad + k * tw, ty, tw, th, A_TAB, k);
        }
        float y0 = ty + th + 8 * d, y1 = ui.h;
        // measure, then draw
        float h = 0;
        if (helpTab == 1) {
            for (String[] v : Texts.WHATS_NEW) {
                h += 48 * d;
                for (int k = 1; k < v.length; k++) h += ui.paraHeight(v[k], w - 18 * d, 15, false) + 10 * d;
            }
        } else {
            String[][] list = helpTab == 0 ? Texts.HOW_TO_PLAY : Texts.CREDITS;
            for (String[] p : list) h += 30 * d + ui.paraHeight(p[1], w, 15, false) + 12 * d;
        }
        float y = scrollArea(g, y0, y1, h + 30 * d) + 8 * d;
        if (helpTab == 1) {
            for (int vi = 0; vi < Texts.WHATS_NEW.length; vi++) {
                String[] v = Texts.WHATS_NEW[vi];
                if (vi > 0) {
                    g.color(Ui.LINE);
                    g.fillRect(pad, y, w, 1);
                }
                ui.text("Version " + v[0], pad, y + 28 * d, 18, vi == 0 ? Ui.TEXT : Ui.MUTED, Gfx.ALIGN_LEFT, true);
                y += 48 * d;
                for (int k = 1; k < v.length; k++) {
                    g.color(vi == 0 ? Ui.ACCENT : Ui.MUTED);
                    g.fillCircle(pad + 4 * d, y + 9 * d, 3 * d);
                    y += ui.para(v[k], pad + 18 * d, y + 14 * d, w - 18 * d, 15, vi == 0 ? 0xFFD7DEE7 : 0xFFAEB8C4, false) + 10 * d;
                }
            }
        } else {
            String[][] list = helpTab == 0 ? Texts.HOW_TO_PLAY : Texts.CREDITS;
            for (String[] p : list) {
                ui.text(p[0], pad, y + 20 * d, 16, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                y += 30 * d;
                y += ui.para(p[1], pad, y + 14 * d, w, 15, 0xFFC9D2DD, false) + 12 * d;
            }
        }
        endScroll(g, y0, y1);
    }

    // ------------------------------------------------------------------ loading and the debrief

    private void drawLoading(Gfx g) {
        float d = ui.d;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        float cx = ui.w / 2f, cy = ui.h / 2f;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + time * 4;
            g.color(Ui.alpha(Ui.ACCENT, 0.3f + 0.7f * k / 8f));
            g.fillCircle(cx + (float) Math.cos(a) * 18 * d, cy - 30 * d + (float) Math.sin(a) * 18 * d, 3.5f * d);
        }
        ui.text("Loading " + loadingWhat, cx, cy + 20 * d, 16, Ui.TEXT, Gfx.ALIGN_CENTER, true);
    }

    static String outcomeTitle(int outcome, boolean won) {
        switch (outcome) {
            case Sim.CONTAINED: return "Outbreak contained";
            case Sim.TOWN_EMPTY: return won ? "Town evacuated" : "The town is lost";
            case Sim.TIME_UP: return won ? "Time's up: well done" : "Time's up";
            default: return "Operation ended";
        }
    }

    private void drawDebrief(Gfx g) {
        float d = ui.d, pad = 18 * d, w = ui.w - pad * 2;
        Debrief b = debrief;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        float y0 = 0, y1 = ui.h - 150 * d;
        float newH = b.unlocks.isEmpty() && b.newPoints == 0 ? 0 : 58 * d + b.unlocks.size() * 24 * d;
        float y = scrollArea(g, y0, y1, 700 * d + newH) + 54 * d;
        boolean won = b.stars > 0;
        ui.text(outcomeTitle(b.outcome, won), ui.w / 2f, y, 24, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.text(b.sc.title + "  ·  " + Play.clock(b.seconds), ui.w / 2f, y + 24 * d, 13, Ui.MUTED, Gfx.ALIGN_CENTER, false);
        y += 64 * d;
        for (int s = 0; s < 3; s++) ui.star(ui.w / 2f + (s - 1) * 52 * d, y, 22 * d, s < b.stars, s < b.stars ? Ui.STAR : 0xFF3A4656);
        y += 58 * d;
        ui.text(Ui.thousands(b.score), ui.w / 2f, y, 40, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.text(b.best ? "points  ·  new best!" : "points", ui.w / 2f, y + 22 * d, 13, b.best ? Ui.STAR : Ui.MUTED, Gfx.ALIGN_CENTER, true);
        y += 46 * d;
        if (newH > 0) {
            // what this result opened up
            g.color(0xFF2A2418);
            g.fillRoundRect(pad, y, w, newH - 12 * d, 14 * d);
            g.color(Ui.STAR);
            g.fillRoundRect(pad + 14 * d, y + 14 * d, 44 * d, 20 * d, 10 * d);
            ui.text("NEW", pad + 36 * d, y + 29 * d, 12, 0xFF1C2330, Gfx.ALIGN_CENTER, true);
            String pts = b.newPoints > 0 ? "+" + b.newPoints + " command point" + (b.newPoints == 1 ? "" : "s") + " to spend in Progress" : "Unlocked";
            ui.text(pts, pad + 68 * d, y + 29 * d, 13, Ui.STAR, Gfx.ALIGN_LEFT, true);
            float ly = y + 58 * d;
            for (String u : b.unlocks) {
                ui.text("Unlocked: " + u, pad + 14 * d, ly, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                ly += 24 * d;
            }
            y += newH;
        }
        int saved = b.evacuated + b.sheltered + (b.outcome == Sim.CONTAINED ? b.healthy : 0);
        // the big number: lives saved, as a bar
        g.color(Ui.CARD);
        g.fillRoundRect(pad, y, w, 76 * d, 14 * d);
        ui.text("Lives saved", pad + 14 * d, y + 26 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        ui.text(Ui.thousands(saved) + " of " + Ui.thousands(b.population), pad + w - 14 * d, y + 26 * d, 15, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
        float share = b.population == 0 ? 0 : saved / (float) b.population;
        g.color(Ui.CARD_HI);
        g.fillRoundRect(pad + 14 * d, y + 42 * d, w - 28 * d, 14 * d, 7 * d);
        g.color(Ui.GREEN);
        g.fillRoundRect(pad + 14 * d, y + 42 * d, Math.max(14 * d, (w - 28 * d) * share), 14 * d, 7 * d);
        for (int s = 0; s < 3; s++) {
            float mx = pad + 14 * d + (w - 28 * d) * b.sc.stars[s];
            g.color(0xFFFFFFFF);
            g.fillRect(mx - 1, y + 38 * d, 2, 22 * d);
        }
        ui.text(Math.round(share * 100) + "%", pad + 14 * d, y + 70 * d, 11, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        y += 92 * d;
        String[][] rows = {
                {"Evacuated", Ui.thousands(b.evacuated)},
                {"  of them by safe zone bus", Ui.thousands(b.bused)},
                {"Sheltered in safe zones", Ui.thousands(b.sheltered)},
                {b.outcome == Sim.CONTAINED ? "Safe at home" : "Still in town", Ui.thousands(b.healthy)},
                {"Infected", Ui.thousands(b.everInfected)},
                {"Zombies destroyed", Ui.thousands(b.killed)},
                {"Breaches (infected who got out)", b.breaches + " of " + b.sc.breachesAllowed + " allowed"},
                {"Infected stopped at checkpoints", Ui.thousands(b.detained)},
                {"Officers and soldiers lost", Ui.thousands(b.unitsLost)},
        };
        for (String[] r : rows) {
            ui.text(r[0], pad, y + 18 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.text(r[1], pad + w, y + 18 * d, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += 28 * d;
        }
        y += 10 * d;
        String[] partNames = {"Lives saved x 10", "Contained", "Money left", "Breaches", "Units lost"};
        for (int k = 0; k < 5; k++) {
            if (b.parts[k] == 0) continue;
            ui.text(partNames[k], pad, y + 18 * d, 13, 0xFF6B7787, Gfx.ALIGN_LEFT, false);
            ui.text((b.parts[k] > 0 ? "+" : "") + Ui.thousands(b.parts[k]), pad + w, y + 18 * d, 13, b.parts[k] > 0 ? 0xFF8FD3AE : 0xFFFF8A80, Gfx.ALIGN_RIGHT, false);
            y += 24 * d;
        }
        endScroll(g, y0, y1);
        float by = ui.h - 140 * d, bh = 56 * d, gap = 10 * d;
        boolean mission = !b.sc.id.equals("quick");
        int idx = missionIndex(b.sc.id);
        boolean next = mission && won && idx >= 0 && idx + 1 < Missions.all().size();
        float half = (w - gap) / 2;
        ui.button(pad, by, half, bh, "Try again", Ui.S_SECONDARY, A_RETRY, 0);
        if (next) ui.button(pad + half + gap, by, half, bh, "Next mission", Ui.S_PRIMARY, A_NEXT, idx + 1);
        else if (mission) ui.button(pad + half + gap, by, half, bh, "Missions", Ui.S_PRIMARY, A_TO_MISSIONS, 0);
        else ui.button(pad + half + gap, by, half, bh, "New game", Ui.S_PRIMARY, A_QUICK, 0);
        ui.button(pad, by + bh + gap, w, 52 * d, "Main menu", Ui.S_GHOST, A_TO_MENU, 0);
    }

    private static int missionIndex(String id) {
        List<Missions.Mission> all = Missions.all();
        for (int k = 0; k < all.size(); k++) if (all.get(k).id.equals(id)) return k;
        return -1;
    }

    private void drawConfirm(Gfx g) {
        float d = ui.d;
        g.color(0xAA000000);
        g.fillRect(0, 0, ui.w, ui.h);
        ui.hit(0, 0, ui.w, ui.h, A_NO, 0);
        float cw = Math.min(ui.w - 32 * d, 340 * d), x = (ui.w - cw) / 2;
        float th = ui.paraHeight(confirm, cw - 40 * d, 16, true);
        float ch = th + 160 * d, y = (ui.h - ch) / 2;
        g.color(Ui.BG2);
        g.fillRoundRect(x, y, cw, ch, 20 * d);
        ui.hit(x, y, cw, ch, -1, 0);
        ui.para(confirm, x + 20 * d, y + 40 * d, cw - 40 * d, 16, Ui.TEXT, true);
        float bw = (cw - 40 * d - 10 * d) / 2, by = y + ch - 76 * d;
        ui.button(x + 20 * d, by, bw, 54 * d, "Cancel", Ui.S_SECONDARY, A_NO, 0);
        ui.button(x + 30 * d + bw, by, bw, 54 * d, "Yes", Ui.S_PRIMARY, A_YES, confirmAction);
    }

    // ------------------------------------------------------------------ going places

    private void go(int s) {
        if (s != screen) toast = null;
        screen = s;
        scroll = 0;
        if (s != S_MENU && backdrop != null) {
            backdrop.recycle();
            backdrop = null;
        }
    }

    private void load(String what, Runnable r) {
        loadingWhat = what;
        loading = r;
        loadingFrames = 0;
        go(S_LOADING);
    }

    private void startPlanning(final Scenario sc) {
        if (sc == null) {
            toast("This town's map is missing");
            return;
        }
        load(sc.generated() ? TownGen.nameFor(sc.genSeed) : Maps.find(sc.mapId).name, new Runnable() {
            public void run() {
                try {
                    Town t = sc.buildTown();
                    if (play != null) play.view.recycle();
                    play = new Play(Game.this, sc, t, new Plan(), null);
                    startedEmptyOnce = false;
                    go(S_PLAY);
                    autosave();
                } catch (java.io.IOException e) {
                    error = e.getMessage();
                    go(S_MENU);
                }
            }
        });
    }

    void restart(Play p) {
        // the same mission and town, planned afresh (the old plan kept, to change)
        Plan keep = new Plan();
        keep.items.addAll(p.plan.items);
        keep.pzX = p.plan.pzX;
        keep.pzY = p.plan.pzY;
        play.view.recycle();
        play = new Play(this, p.sc, p.town, keep, null);
        toast("Back to planning: your plan is kept");
        autosave();
    }

    void debrief(Play p) {
        Sim s = p.sim;
        Debrief b = new Debrief();
        b.sc = p.sc;
        b.outcome = s.outcome;
        b.population = s.population;
        b.evacuated = s.evacuated;
        b.sheltered = s.sheltered();
        b.healthy = s.healthyInTown();
        b.everInfected = s.everInfected;
        b.killed = s.killed;
        b.breaches = s.breaches;
        b.unitsLost = s.unitsLost;
        b.detained = s.detained;
        b.bused = s.bused;
        b.stars = s.stars();
        b.parts = s.scoreParts();
        b.score = b.parts[5];
        b.seconds = s.seconds();
        String id = p.sc.id;
        Progress before = progress.copy();
        b.best = progress.best(id) > 0 && b.score > progress.best(id);
        progress.record(id, b.stars, b.score);
        b.unlocks = progress.unlockedSince(before);
        b.newPoints = progress.totalStars() - before.totalStars();
        saveProgress();
        debrief = b;
        pf.delete(SaveIO.SLOT);
        refreshContinue();
        go(S_DEBRIEF);
        buzz(b.stars > 0 ? 20 : 120);
    }

    /** The debrief shown last (for tests). */
    Debrief lastDebrief() {
        return debrief;
    }

    void saveAndQuit(Play p) {
        autosave();
        p.view.recycle();
        play = null;
        refreshContinue();
        go(S_MENU);
        toast("Game saved");
    }

    void openHelpFromGame() {
        helpFromGame = true;
        helpTab = 0;
        screen = S_HELP;
        scroll = 0;
    }

    /** Saves the game in progress (planning or live) to the slot. */
    public void autosave() {
        if (play == null) return;
        try {
            SaveIO.write(pf, SaveIO.SLOT, SaveIO.toBytes(play.sc, play.plan, play.sim));
        } catch (java.io.IOException e) {
            toast("Couldn't save: " + e.getMessage());
        }
    }

    private void refreshContinue() {
        continueInfo = null;
        if (!pf.exists(SaveIO.SLOT)) return;
        try {
            SaveIO.Loaded l = SaveIO.header(SaveIO.read(pf, SaveIO.SLOT));
            continueInfo = l.scenario.title;
        } catch (Exception e) {
            continueInfo = null;
        }
    }

    private void continueGame() {
        load("your game", new Runnable() {
            public void run() {
                try {
                    SaveIO.Loaded l = SaveIO.fromBytes(SaveIO.read(pf, SaveIO.SLOT));
                    play = new Play(Game.this, l.scenario, l.town, l.plan, l.sim);
                    go(S_PLAY);
                    if (l.sim != null) toast("Paused: tap 1x to carry on");
                } catch (Exception e) {
                    error = "Couldn't load the game: " + e.getMessage();
                    go(S_MENU);
                }
            }
        });
    }

    void action(int id, int arg) {
        if (id >= 100) {
            if (play != null) play.action(id, arg);
            return;
        }
        switch (id) {
            case A_CONTINUE: continueGame(); break;
            case A_MISSIONS:
            case A_TO_MISSIONS: go(S_MISSIONS); break;
            case A_QUICK: go(S_QUICK); break;
            case A_PROGRESS: go(S_PROGRESS); break;
            case A_BUY: buy(arg); break;
            case A_RESET_UPGRADES: {
                int spent = progress.pointsSpent();
                if (spent == 0) {
                    toast("No upgrades bought yet");
                    break;
                }
                progress.resetUpgrades();
                saveProgress();
                toast("Upgrades reset: " + spent + " points back to spend");
                break;
            }
            case A_SETTINGS: go(S_SETTINGS); break;
            case A_HELP:
                helpFromGame = false;
                helpTab = 0;
                go(S_HELP);
                break;
            case A_BACK: back(); break;
            case A_MISSION:
                if (!progress.missionUnlocked(arg)) {
                    toast(lockedText(arg));
                    break;
                }
                missionIdx = arg;
                go(S_BRIEF);
                break;
            case A_PLAN:
                if (progress.missionUnlocked(arg)) startPlanning(missionScenario(arg));
                else toast(lockedText(arg));
                break;
            case A_QUICK_ROW: quickRow(arg); break;
            case A_QUICK_NEW:
                qSeed = qSeed * 6364136223846793005L + 1442695040888963407L;
                qSeed = (qSeed >>> 16) & 0xFFFFFFFL;
                saveQuick();
                break;
            case A_QUICK_PLAN:
                if (quickTownOpen()) startPlanning(quickScenario());
                else toast(quickTownRequirement());
                break;
            case A_FPS:
                showFps = !showFps;
                pf.setPref("fps", Boolean.toString(showFps));
                break;
            case A_VIBRATE:
                vibrate = !vibrate;
                pf.setPref("vibrate", Boolean.toString(vibrate));
                if (vibrate) pf.vibrate(20);
                break;
            case A_RESET:
                confirm = "Reset all your progress? " + progress.totalStars() + " stars, best scores, unlocks and upgrades will be "
                        + "gone, and the saved game deleted. This can't be undone.";
                confirmAction = A_RESET;
                break;
            case A_YES:
                confirm = null;
                if (arg == A_RESET) {
                    progress.clear();
                    Progress.erase(pf);
                    pf.delete(SaveIO.SLOT);
                    refreshContinue();
                    toast("Progress reset");
                }
                break;
            case A_NO: confirm = null; break;
            case A_TAB:
                helpTab = arg;
                scroll = 0;
                break;
            case A_RETRY:
                if (debrief.sc.id.equals("quick")) startPlanning(debrief.sc);
                else startPlanning(missionScenario(missionIndex(debrief.sc.id)));
                break;
            case A_NEXT:
                missionIdx = arg;
                go(S_BRIEF);
                break;
            case A_TO_MENU: go(S_MENU); break;
            default:
                unhandled++;
        }
    }

    // ------------------------------------------------------------------ back and pause

    /** The phone's back button: true if the game handled it, false to leave the app. */
    public boolean back() {
        if (confirm != null) {
            confirm = null;
            return true;
        }
        switch (screen) {
            case S_MENU: return false;
            case S_LOADING: return true;
            case S_PLAY: return play == null || play.back();
            case S_BRIEF: go(S_MISSIONS); return true;
            case S_HELP:
                if (helpFromGame && play != null) {
                    helpFromGame = false;
                    screen = S_PLAY;
                    return true;
                }
                go(S_MENU);
                return true;
            case S_DEBRIEF:
            default:
                go(S_MENU);
                return true;
        }
    }

    /** The app goes to the background: save, and pause the game. */
    public void onPause() {
        if (play != null && (screen == S_PLAY || helpFromGame)) {
            if (play.sim != null) play.speed = 0;
            autosave();
        }
        resetTouches();
    }

    public boolean inGame() {
        return play != null;
    }

    /** The phone is short of memory with the app put away: let the map's pictures go (they're made again). */
    public void trimMemory() {
        if (backdrop != null) {
            backdrop.recycle();
            backdrop = null;
        }
        if (play != null) play.view.recycle();
    }

    // ------------------------------------------------------------------ touch

    public void resetTouches() {
        pid[0] = pid[1] = -1;
        dragging = pinching = false;
        downTarget = null;
        ui.pressX = ui.pressY = -1;
    }

    private boolean mapScreen() {
        return screen == S_PLAY && play != null && !play.menuOpen && confirm == null;
    }

    public void touch(int action, int id, float x, float y) {
        float d = ui.d;
        if (action == CANCEL) {
            resetTouches();
            return;
        }
        if (action == DOWN) {
            int slot = pid[0] < 0 ? 0 : pid[1] < 0 ? 1 : -1;
            if (slot < 0) return;
            pid[slot] = id;
            px[slot] = sx0[slot] = x;
            py[slot] = sy0[slot] = y;
            if (slot == 0) {
                downAt = System.nanoTime();
                dragging = false;
                downTarget = ui.find(x, y);
                downOnButton = downTarget != null;
                ui.pressX = x;
                ui.pressY = y;
            } else {
                // a second finger: pinch (on the map)
                pinching = mapScreen();
                ui.pressX = ui.pressY = -1;
                downTarget = null;
            }
            return;
        }
        int slot = pid[0] == id ? 0 : pid[1] == id ? 1 : -1;
        if (slot < 0) return;
        if (action == MOVE) {
            float ox = px[slot], oy = py[slot];
            px[slot] = x;
            py[slot] = y;
            if (pinching && pid[0] >= 0 && pid[1] >= 0) {
                float od = dist(slot == 0 ? ox : px[0], slot == 0 ? oy : py[0], slot == 1 ? ox : px[1], slot == 1 ? oy : py[1]);
                float nd = dist(px[0], py[0], px[1], py[1]);
                if (od > 1 && nd > 1) play.view.zoomAt(nd / od, (px[0] + px[1]) / 2, (py[0] + py[1]) / 2);
                play.view.pan((x - ox) / 2, (y - oy) / 2);
                return;
            }
            if (slot != 0) return;
            if (!dragging && dist(x, y, sx0[0], sy0[0]) > 10 * d) {
                dragging = true;
                ui.pressX = ui.pressY = -1;
            }
            if (dragging) {
                if (mapScreen() && !downOnButton) play.view.pan(x - ox, y - oy);
                else if (!mapScreen() && screen != S_PLAY) scroll -= y - oy;
            }
            return;
        }
        // UP
        pid[slot] = -1;
        if (slot == 1 || pinching) {
            if (pid[0] < 0 && pid[1] < 0) pinching = false;
            if (slot == 0 && pid[1] >= 0) {
                // the first finger lifted: the second carries on as the first
                pid[0] = pid[1];
                px[0] = px[1];
                py[0] = py[1];
                sx0[0] = px[0];
                sy0[0] = py[0];
                pid[1] = -1;
                dragging = true;
            }
            return;
        }
        ui.pressX = ui.pressY = -1;
        if (dragging) {
            dragging = false;
            return;
        }
        int[] t = ui.find(x, y);
        if (t != null && downTarget != null && t[0] == downTarget[0] && t[1] == downTarget[1]) {
            if (t[0] >= 0) action(t[0], t[1]);
            return;
        }
        if (t == null && downTarget == null && mapScreen()) {
            long now = System.nanoTime();
            // a double tap on the map (with nothing picked) zooms in
            boolean idle = play.tool < 0 && play.selSquad < 0 && play.selItem < 0;
            if (idle && now - lastTapAt < 300_000_000L && dist(x, y, lastTapX, lastTapY) < 30 * d) {
                play.view.zoomAt(2, x, y);
                lastTapAt = 0;
                return;
            }
            lastTapAt = idle ? now : 0;
            lastTapX = x;
            lastTapY = y;
            play.tapMap(x, y);
            if (play.selItem >= 0 || play.selSquad >= 0) lastTapAt = 0;
        }
    }

    /** A mouse wheel (desktop): zoom the map, or scroll a list. */
    public void wheel(float amount, float x, float y) {
        if (mapScreen()) play.view.zoomAt((float) Math.pow(1.2, amount), x, y);
        else scroll -= amount * 60 * ui.d;
    }

    /** (Math.floorMod is newer than Android 5.) */
    static int floorMod(int a, int b) {
        int m = a % b;
        return m < 0 ? m + b : m;
    }

    private static float dist(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
