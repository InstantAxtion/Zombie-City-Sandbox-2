package com.instantaxtion.zcs2.v2;

import java.util.List;

/**
 * The app: its screens (main menu, missions, a mission's brief, quick game, progress, settings, help, the game, the
 * debrief), touch input, the frame loop, sound and vibration, saving when the app is put away, and picking a game up
 * again.
 *
 * Screens slide and fade in; a map loads on a background thread while a loading screen shows; the debrief reveals its
 * stars one by one and counts the score up. None of it touches the game itself: the simulation only changes in
 * {@link Play#update} and through the player's commands.
 */
public final class Game {
    public static final int DOWN = 0, MOVE = 1, UP = 2, CANCEL = 3;
    static final int S_MENU = 0, S_MISSIONS = 1, S_BRIEF = 2, S_QUICK = 3, S_SETTINGS = 4, S_HELP = 5, S_LOADING = 6,
            S_PLAY = 7, S_DEBRIEF = 8, S_PROGRESS = 9, S_WORLD = 10;
    // actions (Ui ids below 100; Play's are 100 and up; the tutorial's 60 and 61)
    static final int A_CONTINUE = 1, A_MISSIONS = 2, A_QUICK = 3, A_SETTINGS = 4, A_HELP = 5, A_BACK = 6, A_MISSION = 7,
            A_PLAN = 8, A_QUICK_ROW = 9, A_QUICK_NEW = 10, A_FPS = 11, A_VIBRATE = 12, A_RESET = 13, A_YES = 14, A_NO = 15,
            A_TAB = 16, A_RETRY = 17, A_NEXT = 18, A_TO_MENU = 19, A_TO_MISSIONS = 20, A_QUICK_PLAN = 21,
            A_PROGRESS = 22, A_BUY = 23, A_RESET_UPGRADES = 24, A_SOUND = 25, A_SLIDER = 26, A_LARGE = 27, A_CB = 28,
            A_HEAT_SET = 29, A_TUTORIAL = 30, A_SKIP_ANIM = 31, A_PIN = 32, A_PIN_CLOSE = 33, A_PIN_QUICK = 34, A_VIEW = 35;
    /** Vibration patterns: something placed, a unit lost, a breach, a warning, won, lost. */
    static final int H_PLACE = 0, H_LOST = 1, H_BREACH = 2, H_WARN = 3, H_WIN = 4, H_LOSE = 5;
    private static final long[][] HAPTICS = {{0, 12}, {0, 45, 60, 70}, {0, 30, 45, 30, 45, 30}, {0, 18, 90, 18},
            {0, 30, 70, 30, 70, 140}, {0, 220}};

    final Platform pf;
    /** Stars, best scores and upgrades (its own file); what's unlocked follows from it. */
    Progress progress;
    public final Ui ui = new Ui();
    /** The sound: the mixer the phone's audio output pulls from, and what decides what plays. */
    public final Mixer mixer = new Mixer();
    public final Audio audio = new Audio(mixer);
    int screen = S_MENU;
    Play play;
    /** The first-time tour (on the first mission), while it's on. */
    Tutorial tutorial;
    private boolean tutorialAsked;
    /** The help screen was opened from the game's pause menu: back goes back there. */
    private boolean helpFromGame;
    boolean showFps, vibrate = true, startedEmptyOnce, largeText, colorBlind, heat;
    /** Taps on targets nothing handles (tests check it stays 0: no dead buttons). */
    int unhandled;
    float fps = 60;
    /** Seconds the last frame took to build and draw (the bench reads it). */
    public float frameMs;

    // ---- the screens' state
    private int missionIdx;
    private int helpTab;
    private float scroll, scrollMax;
    /** A question on top of the screen (Reset progress?), with what Yes does. */
    private String confirm;
    private int confirmAction;
    private float confirmAt;
    private String loadingWhat = "";
    private int loadingFrames, loadingThumb = -1;
    private Job job;
    private String error;
    private String continueInfo;
    // the debrief
    private Debrief debrief;
    private float debriefAt;
    private int debriefStarsShown, debriefTicks;
    // quick game choices
    private int qTown, qArea = 1, qPop = 1, qBudget = 1, qPz;
    private long qSeed = 1;
    static final int[] Q_AREA = {1600, 2400, 3200};
    static final int[] Q_POP = {1000, 2000, 3000, 5000};
    static final int[] Q_BUDGET = {3000, 5000, 8000, 12000};
    /** The world map where towns are picked (made when first shown). */
    World world;
    // the menu's moving backdrop
    private MapView backdrop;
    private float time;
    // screens sliding in
    private float transT = 1;
    private int transDir = 1;
    // settings sliders
    private int sliding = -1;
    private final float[] sliderX0 = new float[3], sliderX1 = new float[3];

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
    private long downAt, moveAt;
    private float velX, velY;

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

    /** Work done off the UI thread while the loading screen shows (a town built, a save read), then finished on it. */
    abstract static class Job implements Runnable {
        volatile boolean done;
        volatile Throwable err;

        abstract void work() throws Exception;

        abstract void finish();

        public void run() {
            try {
                work();
            } catch (Throwable e) {
                err = e;
            }
            done = true;
        }
    }

    public Game(Platform pf) {
        this.pf = pf;
        Maps.scan(pf);
        progress = Progress.load(pf);
        if (progress.damaged) toast("Your progress file was damaged: " + (progress.totalStars() > 0 ? "the last good copy is back" : "starting afresh"));
        showFps = Boolean.parseBoolean(pf.pref("fps", "false"));
        vibrate = Boolean.parseBoolean(pf.pref("vibrate", "true"));
        largeText = Boolean.parseBoolean(pf.pref("largeText", "false"));
        colorBlind = Boolean.parseBoolean(pf.pref("colorBlind", "false"));
        heat = Boolean.parseBoolean(pf.pref("heat", "false"));
        audio.muted = Boolean.parseBoolean(pf.pref("muted", "false"));
        audio.master = prefFloat("vol.master", 0.8f);
        audio.effects = prefFloat("vol.effects", 0.9f);
        audio.ambience = prefFloat("vol.ambience", 0.6f);
        audio.applyVolumes();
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

    private float prefFloat(String key, float def) {
        try {
            return Math.max(0, Math.min(1, Float.parseFloat(pf.pref(key, Float.toString(def)))));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** The safe area (px): what a notch or a camera hole covers at the top, and anything at the bottom. */
    public void setInsets(float top, float bottom) {
        ui.top = top;
        ui.bottom = bottom;
    }

    // ------------------------------------------------------------------ the frame

    public void frame(Gfx g, float dt) {
        long t0 = System.nanoTime();
        dt = Math.max(0, Math.min(dt, 0.1f));
        if (dt > 0) fps = fps * 0.9f + (1 / Math.max(dt, 0.001f)) * 0.1f;
        time += dt;
        ui.begin(g, pf.density());
        ui.textScale = largeText ? 1.15f : 1;
        ui.where = screenName();
        if (screen == S_LOADING && job != null) {
            if (loadingFrames++ == 1) {
                Thread th = new Thread(job, "load");
                th.setDaemon(true);
                th.start();
            }
            if (job.done) {
                Job j = job;
                job = null;
                if (j.err != null) {
                    error = j.err.getMessage() == null ? j.err.toString() : j.err.getMessage();
                    go(S_MENU);
                } else j.finish();
            }
        }
        if (screen == S_PLAY && play != null) {
            play.update(dt);
            if (tutorial != null && tutorial.active() && screen == S_PLAY) tutorial.update(play, dt);
        }
        if (transT < 1) transT = Math.min(1, transT + dt / 0.28f);
        float e = Ui.easeOut(transT), off = (1 - e) * 40 * ui.d * transDir;
        if (off != 0) {
            g.save();
            g.translate(off, 0);
            ui.ox = off;
        }
        switch (screen) {
            case S_MENU: drawMenu(g); break;
            case S_MISSIONS: drawMissions(g); break;
            case S_BRIEF: drawBrief(g); break;
            case S_QUICK: drawQuick(g); break;
            case S_SETTINGS: drawSettings(g); break;
            case S_PROGRESS: drawProgress(g); break;
            case S_HELP: drawHelp(g); break;
            case S_LOADING: drawLoading(g); break;
            case S_PLAY:
                if (play != null) {
                    play.draw(ui, g);
                    if (tutorial != null && tutorial.active() && !play.menuOpen) tutorial.draw(ui, g, play);
                }
                break;
            case S_DEBRIEF: drawDebrief(g); break;
            case S_WORLD: drawWorld(g, dt); break;
            default:
        }
        if (off != 0) {
            g.restore();
            ui.ox = 0;
        }
        if (e < 1) {
            g.color(Ui.alpha(screen == S_PLAY ? 0xFF000000 : Ui.BG, (1 - e) * 0.85f));
            g.fillRect(0, 0, ui.w, ui.h);
        }
        ui.clipY(-1e9f, 1e9f);
        if (confirm != null) drawConfirm(g);
        if (error != null) {
            toast(error);
            error = null;
        }
        drawToast(g, dt);
        audio.frame(this, dt);
        frameMs = (System.nanoTime() - t0) / 1e6f;
    }

    String screenName() {
        switch (screen) {
            case S_MENU: return "menu";
            case S_MISSIONS: return "missions";
            case S_BRIEF: return "brief";
            case S_QUICK: return "quick";
            case S_SETTINGS: return "settings";
            case S_HELP: return "help";
            case S_LOADING: return "loading";
            case S_PLAY: return play == null ? "play" : play.sim == null ? "planning" : "live";
            case S_DEBRIEF: return "debrief";
            case S_WORLD: return "world";
            default: return "progress";
        }
    }

    /** Ends every animation at once (tests and screenshots: what's drawn is what it settles to). */
    void skipAnimations() {
        transT = 1;
        if (debrief != null) {
            debriefAt = time - 10;
            debriefStarsShown = debrief.stars;
            debriefTicks = 1000;
        }
        confirmAt = time - 10;
        pinAt = time - 10;
        if (world != null) world.finish(ui.d);
    }

    /** How much more the list on screen can scroll down (px; tests). */
    float scrollLeft() {
        return scrollMax - scroll;
    }

    /** Is a map being loaded (on its thread)? */
    boolean loading() {
        return screen == S_LOADING && job != null;
    }

    public void toast(String s) {
        toast = s;
        toastT = 2.6f;
    }

    /** A short buzz (if vibration is on). */
    void buzz(int ms) {
        if (vibrate) pf.vibrate(ms);
    }

    /** A vibration pattern for something that happened (if vibration is on). */
    void haptic(int kind) {
        if (vibrate) pf.vibrate(HAPTICS[kind]);
    }

    void setHeat(boolean on) {
        heat = on;
        pf.setPref("heat", Boolean.toString(on));
    }

    private void drawToast(Gfx g, float dt) {
        if (toast == null) return;
        toastT -= dt;
        if (toastT <= 0) {
            toast = null;
            return;
        }
        float d = ui.d, a = Math.min(1, toastT * 3), in = Ui.easeOut((2.6f - toastT) / 0.2f);
        List<String> lines = ui.wrap(toast, 14, true, Math.min(ui.w - 64 * d, 360 * d));
        float lh = ui.lineH(14) * 0.95f, h = lines.size() * lh + 18 * d, w = 0;
        for (String l : lines) w = Math.max(w, ui.tw(l, 14, true));
        w += 32 * d;
        float x = (ui.w - w) / 2, y = screen == S_PLAY && play != null ? play.topBar(ui) + 44 * d : ui.h - 190 * d - h - ui.bottom;
        y += (1 - in) * 10 * d;
        float r = h / 2 > 22 * d ? 16 * d : h / 2;
        ui.shadow(x, y, w, h, r, a);
        g.color(Ui.alpha(0xF01C2330, a));
        g.fillRoundRect(x, y, w, h, r);
        ui.layer();
        for (int k = 0; k < lines.size(); k++)
            ui.text(lines.get(k), ui.w / 2f, y + 9 * d + lh * k + lh * 0.72f, 14, Ui.alpha(0xFFFFFFFF, a), Gfx.ALIGN_CENTER, true);
    }

    // ------------------------------------------------------------------ common pieces

    private float header(Gfx g, String title) {
        float d = ui.d, t = ui.top;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        ui.iconButton(30 * d, t + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.textFit(title, 62 * d, t + 40 * d, ui.w - 78 * d, Ui.T_TITLE, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        return t + 68 * d;
    }

    /** A scrolling area from y0 to y1: content drawn at y - scroll; returns the offset to draw at. */
    private float scrollArea(Gfx g, float y0, float y1, float contentH) {
        scrollMax = Math.max(0, contentH - (y1 - y0));
        scroll = Math.max(0, Math.min(scrollMax, scroll));
        g.save();
        g.clip(0, y0, ui.w, y1 - y0);
        ui.clipY(y0, y1);
        return y0 - scroll;
    }

    private void endScroll(Gfx g, float y0, float y1) {
        g.restore();
        ui.clipY(-1e9f, 1e9f);
        float d = ui.d;
        if (scrollMax > 0) {
            float track = y1 - y0, bar = Math.max(30 * d, track * track / (track + scrollMax));
            float by = y0 + (track - bar) * (scroll / scrollMax);
            g.color(0x55FFFFFF);
            g.fillRoundRect(ui.w - 5 * d, by, 3 * d, bar, 1.5f * d);
            // a fade where the list goes under the edges
            if (scroll > 0) {
                g.color(0x660E131A);
                g.fillRect(0, y0, ui.w, 6 * d);
            }
        }
    }

    /** A button in a scrolling list: tappable only where it shows (between y0 and y1). */
    private void listButton(float x, float y, float w, float h, String label, String sub, int style, boolean enabled,
                            int id, int arg, float y0, float y1) {
        ui.noHits = true;
        ui.button(x, y, w, h, label, sub, style, enabled, id, arg);
        ui.noHits = false;
        if (enabled && y + h > y0 && y < y1) ui.hit(x, Math.max(y, y0), w, Math.min(y + h, y1) - Math.max(y, y0), id, arg);
    }

    /**
     * A dialog over the screen, the same everywhere: dimmed behind, a card that rises into place with a title, an
     * optional line or two, and its buttons one under the other. A tap outside it is {@code dismiss}.
     */
    void dialog(float t, String title, String body, String[] labels, int[] ids, int[] styles, int dismiss) {
        dialog(t, title, body, labels, ids, null, styles, dismiss);
    }

    void dialog(float t, String title, String body, String[] labels, int[] ids, int[] args, int[] styles, int dismiss) {
        Gfx g = ui.g;
        float d = ui.d;
        t = Math.max(0, Math.min(1, t));
        g.color(Ui.alpha(0xA6000000, t));
        g.fillRect(0, 0, ui.w, ui.h);
        ui.hit(0, 0, ui.w, ui.h, dismiss, 0);
        ui.layer();
        float cw = Math.min(ui.w - 32 * d, 340 * d), x = (ui.w - cw) / 2, pad = 20 * d;
        float bh = 52 * d, gap = 8 * d;
        float th = ui.paraHeight(title, cw - pad * 2, Ui.T_H1, true);
        float bodyH = body == null ? 0 : ui.paraHeight(body, cw - pad * 2, Ui.T_BODY, false) + 8 * d;
        float ch = pad + th + 6 * d + bodyH + 10 * d + labels.length * (bh + gap) - gap + pad;
        float y = (ui.h - ch) / 2 + (1 - t) * 24 * d;
        ui.shadow(x, y, cw, ch, 20 * d, 2.5f * t);
        g.color(Ui.BG2);
        g.fillRoundRect(x, y, cw, ch, 20 * d);
        g.color(Ui.LINE);
        g.strokeRoundRect(x, y, cw, ch, 20 * d, Math.max(1, d * 0.8f));
        ui.hit(x, y, cw, ch, -1, 0); // the card itself does nothing
        ui.box(x + pad, x + cw - pad);
        float ty = y + pad + ui.lineH(Ui.T_H1) * 0.7f;
        List<String> lines = ui.wrap(title, Ui.T_H1, true, cw - pad * 2);
        for (int k = 0; k < lines.size(); k++)
            ui.text(lines.get(k), x + cw / 2, ty + k * ui.lineH(Ui.T_H1), Ui.T_H1, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        float by = y + pad + th + 6 * d;
        if (body != null) {
            List<String> bl = ui.wrap(body, Ui.T_BODY, false, cw - pad * 2);
            for (int k = 0; k < bl.size(); k++)
                ui.text(bl.get(k), x + cw / 2, by + ui.lineH(Ui.T_BODY) * (k + 0.7f), Ui.T_BODY, Ui.MUTED, Gfx.ALIGN_CENTER, false);
            by += bodyH;
        }
        ui.unbox();
        by += 10 * d;
        for (int k = 0; k < labels.length; k++) {
            ui.button(x + pad, by, cw - pad * 2, bh, labels[k], styles[k], ids[k], args == null ? 0 : args[k]);
            by += bh + gap;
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
        // a vignette: darker toward the bottom, where the buttons are
        for (int k = 0; k < 16; k++) {
            g.color(0x0A0E131A);
            g.fillRect(0, ui.h * (0.4f + k * 0.035f), ui.w, ui.h);
        }
        float cx = ui.w / 2f, ty = Math.max(ui.top + 110 * d, ui.h * 0.22f);
        // the mark: a pulsing red disc with the outbreak sign
        float pulse = 0.5f + 0.5f * (float) Math.sin(time * 2.2f);
        g.color(Ui.alpha(Ui.ACCENT, 0.18f + 0.12f * pulse));
        g.fillCircle(cx, ty - 78 * d, (30 + 5 * pulse) * d);
        g.color(Ui.ACCENT);
        g.fillCircle(cx, ty - 78 * d, 24 * d);
        Icons.cutColor(Ui.ACCENT);
        Icons.draw(g, Icons.PZ, cx, ty - 78 * d, 32 * d, 0xFFFFFFFF, d);
        Icons.cutColor(0);
        ui.textFit("ZOMBIE CITY", cx, ty, ui.w - 32 * d, Ui.T_DISPLAY, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.text("SANDBOX 2", cx, ty + 34 * d, 20, Ui.ACCENT, Gfx.ALIGN_CENTER, true);
        g.color(Ui.ACCENT);
        g.fillRoundRect(cx - 22 * d, ty + 50 * d, 44 * d, 3 * d, 1.5f * d);
        ui.text(Texts.TAGLINE, cx, ty + 78 * d, Ui.T_BODY, Ui.MUTED, Gfx.ALIGN_CENTER, false);

        float bw = Math.min(ui.w - 48 * d, 360 * d), gap = 10 * d, bx = (ui.w - bw) / 2;
        // five or six rows of buttons under the title: smaller on a short screen, 48 dp at least
        int rows = continueInfo != null ? 6 : 5;
        float bottom = ui.h - ui.bottom - 40 * d;
        float bh = Math.max(48 * d, Math.min(58 * d, (bottom - (ty + 96 * d) - (rows - 1) * gap) / rows));
        float y = bottom - bh;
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
        ui.text("Version " + Texts.VERSION, cx, ui.h - ui.bottom - 16 * d, Ui.T_TINY, 0xFF5D6877, Gfx.ALIGN_CENTER, false);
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

    // ------------------------------------------------------------------ the world map

    /** Where Missions goes: the world map, or the list (the player's choice, kept). */
    int missionsScreen() {
        return "list".equals(pf.pref("missions.view", "map")) ? S_MISSIONS : S_WORLD;
    }

    /** A small pill button in a header's right corner (Map, List). */
    private void pill(float right, float cy, String label, int icon, int id, int arg) {
        float d = ui.d, h = 36 * d, w = ui.tw(label, 13, true) + 44 * d, x = right - w;
        boolean p = ui.pressed(x, cy - h / 2, w, h);
        ui.g.color(p ? Ui.CARD_HI : Ui.CARD);
        ui.g.fillRoundRect(x, cy - h / 2, w, h, h / 2);
        Icons.draw(ui.g, icon, x + 18 * d, cy, 15 * d, Ui.TEXT, d);
        ui.text(label, x + 31 * d, cy + 4.5f * d * ui.textScale, 13, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.hit(x, cy - h / 2 - 4 * d, w, h + 8 * d, id, arg);
    }

    private float pillWidth(String label) {
        return ui.tw(label, 13, true) + 44 * ui.d;
    }

    private void drawWorld(Gfx g, float dt) {
        float d = ui.d;
        if (world == null) world = new World(pf);
        World wm = world;
        float headH = ui.top + 64 * d;
        wm.padTop = headH;
        float cardH = wm.sel >= 0 ? pinCardHeight(wm.pins.get(wm.sel)) : 0;
        wm.padBottom = cardH;
        wm.draw(ui, g, this, time, dt);
        // the header over the map
        g.color(0xE60E131A);
        g.fillRect(0, 0, ui.w, headH);
        g.color(0x330E131A);
        g.fillRect(0, headH, ui.w, 6 * d);
        ui.hit(0, 0, ui.w, headH, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.textFit("Choose a town", 62 * d, ui.top + 40 * d, ui.w - 62 * d - pillWidth("List") - 24 * d, Ui.T_TITLE, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        pill(ui.w - 14 * d, ui.top + 32 * d, "List", Icons.CHART, A_VIEW, 1);
        // maps that don't say where they are: a tray
        int tray = 0;
        for (World.Pin p : wm.pins) if (!p.located) tray++;
        if (tray > 0 && wm.sel < 0) {
            float ty = ui.h - ui.bottom - 64 * d, x = 12 * d;
            ui.textFit("Other towns", 14 * d, ty - 8 * d, ui.w - 28 * d, 12, Ui.MUTED, Gfx.ALIGN_LEFT, true);
            for (int i = 0; i < wm.pins.size(); i++) {
                World.Pin p = wm.pins.get(i);
                if (p.located) continue;
                float w = Math.min(ui.w - 24 * d, ui.tw(p.name, 15, true) + 28 * d);
                if (x + w > ui.w - 12 * d) break;
                ui.button(x, ty, w, 44 * d, p.name, Ui.S_SECONDARY, A_PIN, i);
                x += w + 8 * d;
            }
        }
        if (wm.sel >= 0) drawPinCard(g, wm.pins.get(wm.sel), wm.sel, cardH);
    }

    private float pinCardHeight(World.Pin p) {
        float d = ui.d, ts = Math.max(1, ui.textScale);
        return (20 + 52 * ts + p.missions.size() * (46 * ts + 6) + 4 + 50 + 18) * d + ui.bottom;
    }

    private void drawPinCard(Gfx g, World.Pin p, int i, float h) {
        float d = ui.d, ts = Math.max(1, ui.textScale), pad = 12 * d, w = ui.w - pad * 2, y = ui.h - h;
        float t = Ui.easeOut((time - pinAt) / 0.25f);
        y += (1 - t) * 30 * d;
        ui.shadow(pad, y, w, h + 30 * d, 20 * d, 2);
        g.color(Ui.BG2);
        g.fillRoundRect(pad, y, w, h + 30 * d, 20 * d);
        g.color(Ui.LINE);
        g.strokeRoundRect(pad, y, w, h + 30 * d, 20 * d, Math.max(1, 0.8f * d));
        ui.hit(pad, y, w, h, -1, 0);
        float x = pad + 16 * d, cy = y + 20 * d;
        int[] st = World.standing(p, progress);
        ui.box(x, pad + w - 54 * d);
        ui.textFit(p.name, x, cy + 18 * d * ts, w - 80 * d, Ui.T_H1, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        String sub = p.region + (st[1] > 0 ? "  ·  " + st[0] + " of " + st[1] + " stars" : "");
        ui.textFit(sub, x, cy + 38 * d * ts, w - 80 * d, Ui.T_SMALL, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        ui.unbox();
        ui.iconButton(pad + w - 28 * d, cy + 14 * d, 17 * d, 2, false, A_PIN_CLOSE, 0);
        float ry = cy + 52 * d * ts;
        for (int k : p.missions) {
            Missions.Mission m = Missions.all().get(k);
            boolean open = progress.missionUnlocked(k);
            float rh = 46 * d * ts;
            boolean pr = ui.pressed(pad + 8 * d, ry, w - 16 * d, rh);
            g.color(!open ? Ui.BG : pr ? Ui.CARD_HI : Ui.CARD);
            g.fillRoundRect(pad + 8 * d, ry, w - 16 * d, rh, 12 * d);
            float bx = pad + 28 * d, by = ry + rh / 2;
            int ms = progress.stars(m.id);
            g.color(!open ? 0xFF3A4656 : ms > 0 ? Ui.GREEN : Ui.ACCENT);
            g.fillCircle(bx, by, 11 * d);
            if (!open) Ui.lock(g, bx, by, 4.5f * d, 0xFF9AA3AE);
            else ui.text(Integer.toString(k + 1), bx, by + 4.5f * d, 13, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
            float tx = bx + 20 * d, room = pad + w - 8 * d - 76 * d - tx;
            ui.box(tx, pad + w - 80 * d);
            ui.textFit(m.title, tx, by - 2 * d, room, Ui.T_LABEL, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            ui.textFit(open ? m.tagline : lockedText(k), tx, by + 13 * d * ts, room, Ui.T_TINY, open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            for (int s = 0; s < 3; s++) ui.star(pad + w - 62 * d + s * 18 * d, by, 7 * d, s < ms, s < ms ? Ui.STAR : 0xFF3A4656);
            ui.hit(pad + 8 * d, ry, w - 16 * d, rh, A_MISSION, k);
            ry += rh + 6 * d;
        }
        ry += 4 * d;
        Missions.Mission first = p.mapId == 0 ? null : Progress.firstMissionIn(p.name);
        String req = first != null && !progress.townUnlocked(p.name) ? "Win " + first.title + " to play here" : null;
        if (req == null) ui.button(pad + 8 * d, ry, w - 16 * d, 50 * d, "Quick game here", "your rules, this town", Ui.S_PRIMARY, true, A_PIN_QUICK, i);
        else ui.button(pad + 8 * d, ry, w - 16 * d, 50 * d, "Quick game here", req, Ui.S_SECONDARY, true, A_PIN_QUICK, i);
    }

    private float pinAt;

    /** A quick game on this pin's town: the quick game screen, set to it. */
    private void quickAt(World.Pin p) {
        if (p.mapId == 0) {
            qTown = 0;
            qSeed = p.seed;
        } else {
            List<Maps.Entry> maps = Maps.list();
            for (int k = 0; k < maps.size(); k++) if (maps.get(k).id == p.mapId) qTown = k + 1;
        }
        saveQuick();
        go(S_QUICK);
    }

    // ------------------------------------------------------------------ missions

    /** A town's picture on a card, with rounded corners (or a placeholder while it's being made). */
    private void thumb(Gfx g, int k, float x, float y, float s, int under, boolean locked) {
        float d = ui.d, r = 12 * d;
        GImage im = Thumbs.get(k);
        g.color(0xFF2A3442);
        g.fillRoundRect(x, y, s, s, r);
        if (im != null) {
            float a = Thumbs.fade(k, time);
            g.image(im, x, y, s, s);
            if (a < 1) {
                g.color(Ui.alpha(0xFF2A3442, 1 - a));
                g.fillRect(x, y, s, s);
            }
        } else {
            // a shimmer while it's made
            float ph = (time * 0.8f) % 1;
            g.color(0x14FFFFFF);
            g.fillRect(x + s * ph * 0.7f, y, s * 0.3f, s);
            Icons.draw(g, Icons.MAP, x + s / 2, y + s / 2, s * 0.35f, 0xFF3D4A5C, d);
        }
        if (locked) {
            g.color(0xB3151C25);
            g.fillRect(x, y, s, s);
        }
        // round the corners: the card's color over them
        g.color(under);
        g.strokeRoundRect(x - 3 * d, y - 3 * d, s + 6 * d, s + 6 * d, r + 3 * d, 6 * d);
    }

    private void drawMissions(Gfx g) {
        float d = ui.d, top = header(g, "Missions");
        pill(ui.w - 14 * d, ui.top + 32 * d, "Map", Icons.MAP, A_VIEW, 0);
        Thumbs.start(pf);
        List<Missions.Mission> all = Missions.all();
        float ch = 116 * d * Math.max(1, ui.textScale * 0.96f), gap = 12 * d, pad = 16 * d;
        float y0 = top + 4 * d, y1 = ui.h;
        float oy = scrollArea(g, y0, y1, all.size() * (ch + gap) + 24 * d + ui.bottom) + 6 * d;
        for (int k = 0; k < all.size(); k++) {
            Missions.Mission m = all.get(k);
            float y = oy + k * (ch + gap), x = pad, w = ui.w - pad * 2;
            if (y + ch < y0 || y > y1) continue;
            boolean open = progress.missionUnlocked(k);
            boolean p = ui.pressed(x, y, w, ch);
            float in = p ? 1.5f * d : 0;
            int cardC = !open ? Ui.BG2 : p ? Ui.CARD_HI : Ui.CARD;
            if (open) ui.shadow(x + in, y + in, w - in * 2, ch - in * 2, Ui.RADIUS * d, 1);
            g.color(cardC);
            g.fillRoundRect(x + in, y + in, w - in * 2, ch - in * 2, Ui.RADIUS * d);
            float ts = ch - 24 * d, tx0 = x + 12 * d, ty0 = y + 12 * d;
            thumb(g, k, tx0, ty0, ts, cardC, !open);
            int st = stars(m.id);
            // the number (or a padlock) on the picture's corner
            float bx = tx0 + 16 * d, byy = ty0 + ts - 16 * d;
            g.color(0x55000000);
            g.fillCircle(bx, byy + 1.5f * d, 13 * d);
            g.color(!open ? 0xFF3A4656 : st > 0 ? Ui.GREEN : Ui.ACCENT);
            g.fillCircle(bx, byy, 12 * d);
            if (!open) Ui.lock(g, bx, byy, 5 * d, 0xFF9AA3AE);
            else ui.text(Integer.toString(k + 1), bx, byy + 5 * d, 14, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
            float tx = tx0 + ts + 14 * d, room = x + w - 30 * d - tx;
            ui.box(tx, x + w - 8 * d);
            ui.textFit(m.title, tx, y + 32 * d, room, Ui.T_H1, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            ui.textFit(m.town, tx, y + 51 * d * Math.max(1, ui.textScale * 0.97f), room, Ui.T_SMALL, open ? Ui.MUTED : 0xFF505B69, Gfx.ALIGN_LEFT, false);
            float ly = y + 74 * d * Math.max(1, ui.textScale * 0.97f);
            if (!open) ui.textFit(lockedText(k), tx, ly, x + w - 12 * d - tx, Ui.T_SMALL, 0xFF8A7B5A, Gfx.ALIGN_LEFT, true);
            else {
                ui.textFit(m.tagline, tx, ly, x + w - 12 * d - tx, Ui.T_SMALL, 0xFFC9D2DD, Gfx.ALIGN_LEFT, false);
                float sy = y + ch - 18 * d;
                for (int s = 0; s < 3; s++) ui.star(tx + 8 * d + s * 20 * d, sy - 4 * d, 8 * d, s < st, s < st ? Ui.STAR : 0xFF3A4656);
                int b = best(m.id);
                if (b > 0) ui.textFit("Best " + Ui.thousands(b), x + w - 14 * d, sy, x + w - 14 * d - (tx + 70 * d), Ui.T_TINY, Ui.MUTED, Gfx.ALIGN_RIGHT, false);
                g.color(Ui.MUTED);
                float ax = x + w - 18 * d, ay = y + 34 * d;
                g.line(ax - 4 * d, ay - 6 * d, ax + 2 * d, ay, 2 * d);
                g.line(ax + 2 * d, ay, ax - 4 * d, ay + 6 * d, 2 * d);
            }
            ui.unbox();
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
        float y0 = top, y1 = ui.h - 90 * d - ui.bottom;
        float valueW = w - 120 * d;
        float lh = ui.lineH(14);
        float content = 80 * d + ui.paraHeight(sc == null ? "" : sc.brief, w, 15, false) + 360 * d;
        if (sc != null) {
            content += ui.wrap(allowedText(sc), 14, true, valueW).size() * lh + (sc.events.size() > 0 ? 44 * d + sc.events.size() * 30 * d : 0);
            if (locked.length() > 0) content += 38 * d + ui.wrap(locked, 14, false, valueW).size() * lh;
            if (ups.length() > 0) content += 38 * d + ui.wrap(ups, 14, false, valueW).size() * lh;
            for (int s = 0; s < 3; s++) content += ui.paraHeight(targetText(sc, s), w - 70 * d, 14, false);
            content += 5 * 38 * d * (ui.textScale - 1);
        }
        float oy = scrollArea(g, y0, y1, content);
        float y = oy + 8 * d;
        // the town's picture, a strip across the top
        if (Thumbs.get(missionIdx) != null) {
            float th = 96 * d;
            Thumbs.fade(missionIdx, time);
            g.save();
            g.clip(pad, y, w, th);
            g.image(Thumbs.get(missionIdx), pad, y + th / 2 - w / 2, w, w);
            g.restore();
            g.color(Ui.BG);
            g.strokeRoundRect(pad - 3 * d, y - 3 * d, w + 6 * d, th + 6 * d, 15 * d, 6 * d);
            y += th + 14 * d;
        } else Thumbs.start(pf);
        ui.textFit(m.town, pad, y + 6 * d, w, Ui.T_BODY, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 22 * d;
        if (sc == null) {
            ui.text("This town's map is missing.", pad, y + 20 * d, 15, Ui.ACCENT, Gfx.ALIGN_LEFT, true);
            endScroll(g, y0, y1);
            return;
        }
        if (!sc.generated()) {
            ui.textFit("Map data " + ZcmMap.OSM_CREDIT, pad, y + 6 * d, w, Ui.T_TINY, 0xFF6B7787, Gfx.ALIGN_LEFT, false);
            y += 16 * d;
        }
        y += 18 * d;
        y += ui.para(sc.brief, pad, y, w, 15, Ui.BODY, false);
        y += 12 * d;
        String[][] facts = {
                {"People", Ui.thousands(sc.population)},
                {"Budget", Ui.money(sc.budget) + (sc.upgrades[Progress.U_BUDGET] > 0 ? " (+" + Progress.U_STEP[Progress.U_BUDGET] * sc.upgrades[Progress.U_BUDGET] + "%)" : "")},
                {"Clock", (sc.timeLimit / 60) + " minutes of game time"},
                {"Patient zero", sc.pzCount + " cases, place known"},
                {"Breaches allowed", Integer.toString(sc.breachesAllowed)},
        };
        float rowH = 38 * d * Math.max(1, ui.textScale);
        for (String[] f : facts) {
            g.color(Ui.LINE);
            g.fillRect(pad, y, w, 1);
            float vw = ui.tw(f[1], 14, true);
            ui.textFit(f[0], pad, y + 26 * d, w - vw - 14 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.textFit(f[1], pad + w, y + 26 * d, w - 100 * d, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += rowH;
        }
        // what you have: wrapped, right-aligned under its label
        g.color(Ui.LINE);
        g.fillRect(pad, y, w, 1);
        ui.text("You have", pad, y + 26 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        List<String> lines = ui.wrap(allowedText(sc), 14, true, valueW);
        for (int k = 0; k < lines.size(); k++) ui.text(lines.get(k), pad + w, y + 26 * d + k * lh, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
        y += 18 * d + lines.size() * lh;
        String[][] more = {{"Locked", locked}, {"Upgrades", ups}};
        for (String[] r : more) {
            if (r[1].length() == 0) continue;
            y += 12 * d;
            g.color(Ui.LINE);
            g.fillRect(pad, y, w, 1);
            ui.text(r[0], pad, y + 26 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            lines = ui.wrap(r[1], 14, false, valueW);
            for (int k = 0; k < lines.size(); k++) ui.text(lines.get(k), pad + w, y + 26 * d + k * lh, 14, 0xFFAEB8C4, Gfx.ALIGN_RIGHT, false);
            y += 18 * d + lines.size() * lh;
        }
        if (sc.events.size() > 0) {
            y += 26 * d;
            ui.text("Expect", pad, y, 14, Ui.MUTED, Gfx.ALIGN_LEFT, true);
            y += 8 * d;
            for (Scenario.Event e : sc.events) {
                g.color(Ui.AMBER);
                g.fillCircle(pad + 5 * d, y + 15 * d, 4 * d);
                String at = Play.clock(e.at);
                ui.text(at, pad + 18 * d, y + 20 * d, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                float ex = pad + 26 * d + ui.tw(at, 14, true);
                ui.textFit(Play.eventName(e), ex, y + 20 * d, pad + w - ex, 14, Ui.BODY, Gfx.ALIGN_LEFT, false);
                y += 30 * d * Math.max(1, ui.textScale);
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
        ui.button(pad, ui.h - ui.bottom - 76 * d, w, 58 * d, "Plan defenses", Ui.S_PRIMARY, A_PLAN, missionIdx);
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
        float rh = Math.min(80 * d * Math.max(1, ui.textScale * 0.95f), (ui.h - ui.bottom - 96 * d - top - 64 * d) / rows.length);
        float y = top + 8 * d;
        for (int k = 0; k < rows.length; k++) {
            float ch = rh - 8 * d;
            ui.card(pad, y, w, ch, Ui.CARD);
            float bs = 44 * d, by = y + (ch - bs) / 2;
            float textRoom = w - bs * 2 - 14 * d - 8 * d - 16 * d - 8 * d;
            ui.box(pad + 8 * d, pad + w - bs * 2 - 18 * d);
            ui.textFit(rows[k][0], pad + 16 * d, y + ch * 0.3f, textRoom, 12, Ui.MUTED, Gfx.ALIGN_LEFT, true);
            boolean lockedRow = k == 0 && !open;
            float lx = pad + 16 * d;
            if (lockedRow) {
                Ui.lock(g, lx + 7 * d, y + ch * 0.55f - 5 * d, 6 * d, 0xFF8A7B5A);
                lx += 22 * d;
            }
            ui.textFit(rows[k][1], lx, y + ch * 0.58f, textRoom - (lx - pad - 16 * d), 16, lockedRow ? 0xFF6B7787 : Ui.TEXT, Gfx.ALIGN_LEFT, true);
            ui.textFit(rows[k][2], pad + 16 * d, y + ch * 0.84f, textRoom, Ui.T_TINY, lockedRow ? Ui.LOCKED : 0xFF6B7787, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            arrowButton(g, pad + w - bs * 2 - 14 * d, by, bs, false, k);
            arrowButton(g, pad + w - bs - 8 * d, by, bs, true, k);
            y += rh;
        }
        if (t == 0) {
            ui.button(pad, y + 4 * d, w, 48 * d, "Make another town", Ui.S_GHOST, A_QUICK_NEW, 0);
            y += 56 * d;
        }
        float by = ui.h - ui.bottom - 76 * d;
        if (open) ui.button(pad, by, w, 58 * d, "Plan defenses", Ui.S_PRIMARY, A_QUICK_PLAN, 0);
        else ui.button(pad, by, w, 58 * d, "Town locked", quickTownRequirement(), Ui.S_SECONDARY, true, A_QUICK_PLAN, 0);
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
        boolean p = ui.pressed(x, y, s, s);
        float in = p ? 1.5f * d : 0;
        g.color(p ? Ui.LINE : Ui.CARD_HI);
        g.fillRoundRect(x + in, y + in, s - in * 2, s - in * 2, 10 * d);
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
        float y0 = ui.top + 68 * d, y1 = ui.h;
        List<Missions.Mission> all = Missions.all();
        float ts = Math.max(1, ui.textScale);
        float upH = 98 * d * ts, mRow = 52 * d * ts, tRow = 36 * d * ts;
        float content = 150 * d * ts + 66 * d + Progress.UPGRADES * upH + 60 * d + 50 * d + 4 * tRow + 3 * tRow + 50 * d + all.size() * mRow + 30 * d + ui.bottom;
        float y = scrollArea(g, y0, y1, content) + 6 * d;
        int total = progress.totalStars(), max = all.size() * 3, free = progress.pointsFree();

        // the summary: stars, missions won, points, and the next unlock
        float sh = 136 * d * ts;
        ui.card(pad, y, w, sh, Ui.CARD);
        ui.star(pad + 34 * d, y + 38 * d, 17 * d, true, Ui.STAR);
        ui.box(pad, pad + w);
        ui.textFit(total + " of " + max + " stars", pad + 62 * d, y + 38 * d, w - 76 * d, Ui.T_TITLE, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(progress.missionsWon() + " of " + all.size() + " missions won", pad + 62 * d, y + 38 * d + 20 * d * ts, w - 76 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        float barY = y + 74 * d * ts;
        g.color(Ui.CARD_HI);
        g.fillRoundRect(pad + 14 * d, barY, w - 28 * d, 8 * d, 4 * d);
        g.color(Ui.STAR);
        g.fillRoundRect(pad + 14 * d, barY, Math.max(8 * d, (w - 28 * d) * total / (float) max), 8 * d, 4 * d);
        int next = progress.nextTool();
        String nextText = next < 0 ? "Every tool unlocked" : "Next: " + Plan.NAME[next].toLowerCase() + "s at " + Progress.stars(Progress.TOOL_STARS[next])
                + " (" + (Progress.TOOL_STARS[next] - total) + " to go)";
        ui.textFit(nextText, pad + 14 * d, barY + 30 * d * ts, w - 28 * d, Ui.T_LABEL, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(free + " command point" + (free == 1 ? "" : "s") + " to spend  ·  one for every star", pad + 14 * d, barY + 50 * d * ts, w - 28 * d, 12,
                Ui.MUTED, Gfx.ALIGN_LEFT, false);
        ui.unbox();
        y += sh + 14 * d;

        // the upgrades shop
        ui.text("Force upgrades", pad, y + 22 * d, 17, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit("Each is fixed for a game once you start planning it", pad, y + 22 * d + 18 * d * ts, w, Ui.T_TINY, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        y += 30 * d + 22 * d * ts;
        for (int u = 0; u < Progress.UPGRADES; u++) {
            int lv = progress.upgrades[u], cost = progress.nextCost(u);
            float ch = upH - 10 * d;
            ui.card(pad, y, w, ch, Ui.CARD);
            float bw = 104 * d, textW = w - bw - 40 * d;
            ui.box(pad, pad + w - bw - 14 * d);
            ui.textFit(Progress.U_NAME[u], pad + 14 * d, y + 26 * d, textW, 16, Ui.TEXT, Gfx.ALIGN_LEFT, true);
            for (int t = 0; t < Progress.TIERS; t++) {
                g.color(t < lv ? Ui.STAR : Ui.CARD_HI);
                g.fillRoundRect(pad + 14 * d + t * 22 * d, y + 26 * d + 12 * d * ts, 18 * d, 6 * d, 3 * d);
            }
            String now = lv == 0 ? "Next: " + Progress.effect(u, 1).toLowerCase() : Progress.effect(u, lv);
            List<String> lines = ui.wrap(now, 12, false, textW);
            for (int k = 0; k < Math.min(2, lines.size()); k++)
                ui.text(lines.get(k), pad + 14 * d, y + 26 * d + 36 * d * ts + k * 15 * d * ts, 12, lv == 0 ? Ui.MUTED : 0xFFC9D2DD, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            float bx = pad + w - bw - 10 * d, by = y + 14 * d, bh = ch - 28 * d;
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
            float rh = tRow - 6 * d;
            g.color(open ? Ui.CARD : Ui.BG2);
            g.fillRoundRect(cx, cy, cw, rh, 10 * d);
            if (open) {
                g.color(Play.kindColor(kind));
                g.fillCircle(cx + 15 * d, cy + rh / 2, 9 * d);
                Icons.draw(g, kind, cx + 15 * d, cy + rh / 2, 12 * d, 0xFFFFFFFF, d);
            } else Ui.lock(g, cx + 15 * d, cy + rh / 2, 5 * d, 0xFF5D6877);
            String when = Progress.TOOL_STARS[kind] == 0 ? "start" : Progress.stars(Progress.TOOL_STARS[kind]);
            float whenW = ui.tw(when, 11, false);
            ui.box(cx, cx + cw);
            ui.textFit(Plan.SHORT[kind], cx + 30 * d, cy + rh / 2 + 4.5f * d, cw - 44 * d - whenW, 13, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            ui.text(when, cx + cw - 10 * d, cy + rh / 2 + 4 * d, 11, open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_RIGHT, false);
            ui.unbox();
        }
        y += 4 * tRow + 4 * d;
        for (String town : new String[]{"Mystic", "Kinsale", "Lindau"}) {
            Missions.Mission m = Progress.firstMissionIn(town);
            if (m == null) continue;
            boolean open = progress.townUnlocked(town);
            float rh = tRow - 6 * d;
            g.color(open ? Ui.CARD : Ui.BG2);
            g.fillRoundRect(pad, y, w, rh, 10 * d);
            if (open) {
                g.color(Ui.GREEN);
                g.fillCircle(pad + 15 * d, y + rh / 2, 5 * d);
            } else Ui.lock(g, pad + 15 * d, y + rh / 2, 5 * d, 0xFF5D6877);
            String right = open ? "open" : "win " + m.title;
            float rw = ui.tw(right, 11, false);
            ui.textFit(town + " for quick games", pad + 30 * d, y + rh / 2 + 4.5f * d, w - 54 * d - rw, 13, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            ui.text(right, pad + w - 10 * d, y + rh / 2 + 4 * d, 11, open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_RIGHT, false);
            y += tRow;
        }
        y += 14 * d;

        // the missions: best stars and score
        ui.text("Missions", pad, y + 22 * d, 17, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        y += 36 * d;
        for (int k = 0; k < all.size(); k++) {
            Missions.Mission m = all.get(k);
            boolean open = progress.missionUnlocked(k);
            float rh = mRow - 6 * d;
            g.color(open ? Ui.CARD : Ui.BG2);
            g.fillRoundRect(pad, y, w, rh, 12 * d);
            if (open) ui.text(Integer.toString(k + 1), pad + 18 * d, y + rh / 2 + 5 * d, 14, Ui.MUTED, Gfx.ALIGN_CENTER, true);
            else Ui.lock(g, pad + 18 * d, y + rh / 2, 5 * d, 0xFF5D6877);
            float room = w - 36 * d - 76 * d;
            ui.box(pad, pad + w - 70 * d);
            ui.textFit(m.title, pad + 36 * d, y + rh * 0.42f, room, 14, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            int st = progress.stars(m.id), b = progress.best(m.id);
            ui.textFit(!open ? lockedText(k) : b > 0 ? "Best " + Ui.thousands(b) : "Not won yet", pad + 36 * d, y + rh * 0.8f, room, 11,
                    open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            for (int s = 0; s < 3; s++)
                ui.star(pad + w - 60 * d + s * 20 * d, y + rh / 2, 8 * d, s < st, s < st ? Ui.STAR : 0xFF3A4656);
            y += mRow;
        }
        endScroll(g, y0, y1);
        // the header on top (the list scrolls under it)
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, y0);
        ui.hit(0, 0, ui.w, y0, -1, 0); // taps here aren't for a button scrolled under it
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.text("Progress", 62 * d, ui.top + 40 * d, Ui.T_TITLE, Ui.TEXT, Gfx.ALIGN_LEFT, true);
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
        audio.ui(Sfx.MONEY, 0.8f, 1);
        audio.ui(Sfx.STAR, 0.5f, 1.2f);
        haptic(H_PLACE);
    }

    // ------------------------------------------------------------------ settings and help

    private float settingsRow(Gfx g, float pad, float y, float w, int icon, String title, String sub, boolean on, int id) {
        float d = ui.d, ts = Math.max(1, ui.textScale), rh = 66 * d * ts;
        ui.card(pad, y, w, rh - 8 * d, Ui.CARD);
        float ic = pad + 26 * d, cy = y + (rh - 8 * d) / 2;
        g.color(Ui.CARD_HI);
        g.fillCircle(ic, cy, 15 * d);
        Icons.draw(g, icon, ic, cy, 18 * d, Ui.TEXT, d);
        float tx = pad + 50 * d, room = w - 50 * d - 66 * d;
        ui.box(pad, pad + w - 60 * d);
        ui.textFit(title, tx, cy - 3 * d, room, Ui.T_H2, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(sub, tx, cy + 14 * d * ts, room, 12, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        ui.unbox();
        ui.toggle(pad, y, pad + w - 14 * d, rh - 8 * d, on, id);
        return rh;
    }

    private float sliderRow(Gfx g, float pad, float y, float w, String title, float value, int k) {
        float d = ui.d, ts = Math.max(1, ui.textScale), rh = 70 * d * ts;
        ui.card(pad, y, w, rh - 8 * d, Ui.CARD);
        String pct = Math.round(value * 100) + "%";
        ui.textFit(title, pad + 16 * d, y + 24 * d * ts, w - 80 * d, Ui.T_LABEL, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.text(pct, pad + w - 16 * d, y + 24 * d * ts, 12, Ui.MUTED, Gfx.ALIGN_RIGHT, true);
        float x0 = pad + 20 * d, x1 = pad + w - 20 * d;
        sliderX0[k] = x0 + ui.ox;
        sliderX1[k] = x1 + ui.ox;
        ui.slider(x0, x1, y + rh - 26 * d, value, !audio.muted, A_SLIDER, k);
        return rh;
    }

    private void drawSettings(Gfx g) {
        float d = ui.d, top = header(g, "Settings"), pad = 16 * d, w = ui.w - pad * 2;
        float y0 = top, y1 = ui.h - ui.bottom - 88 * d;
        float ts = Math.max(1, ui.textScale);
        float content = (3 * 36 + 6 * 66 + 3 * 70 + 70 + 40) * d * ts;
        float y = scrollArea(g, y0, y1, content) + 4 * d;
        ui.text("Sound", pad + 4 * d, y + 22 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 32 * d;
        y += settingsRow(g, pad, y, w, audio.muted ? Icons.MUTE : Icons.SOUND, "Sound", audio.muted ? "Off: the game is silent" : "Gunfire, the town, the alarm",
                !audio.muted, A_SOUND);
        y += sliderRow(g, pad, y, w, "Volume", audio.master, 0);
        y += sliderRow(g, pad, y, w, "Effects", audio.effects, 1);
        y += sliderRow(g, pad, y, w, "Ambience", audio.ambience, 2);
        y += 8 * d;
        ui.text("Feel and look", pad + 4 * d, y + 22 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 32 * d;
        y += settingsRow(g, pad, y, w, Icons.HAPTIC, "Vibration", "Placing, a unit lost, a breach, a warning", vibrate, A_VIBRATE);
        y += settingsRow(g, pad, y, w, Icons.TEXT, "Larger text", "Bigger words everywhere", largeText, A_LARGE);
        y += settingsRow(g, pad, y, w, Icons.EYE, "Color-blind colors", "Infected orange, ringed in black", colorBlind, A_CB);
        y += settingsRow(g, pad, y, w, Icons.HEAT, "Infection heat", "A red fog where zombies gather", heat, A_HEAT_SET);
        y += settingsRow(g, pad, y, w, Icons.FPS, "Show frame rate", "In the corner while playing", showFps, A_FPS);
        y += 8 * d;
        listButton(pad, y, w, 52 * d, "Replay the tour", "the first mission, with a guide", Ui.S_SECONDARY, true, A_TUTORIAL, 0, y0, y1);
        y += 66 * d;
        ui.text(Texts.NAME + " " + Texts.VERSION, ui.w / 2f, y + 10 * d, 12, Ui.MUTED, Gfx.ALIGN_CENTER, false);
        endScroll(g, y0, y1);
        // what's scrolled out of sight takes no taps: the header and the foot are on top
        ui.hit(0, 0, ui.w, y0, -1, 0);
        ui.hit(0, y1, ui.w, ui.h - y1, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        // out of the way at the bottom, and it asks first
        ui.button(pad, ui.h - ui.bottom - 74 * d, w, 56 * d, "Reset progress", "stars, unlocks, upgrades and the saved game", Ui.S_DANGER, true, A_RESET, 0);
    }

    private void setSlider(int k, float x) {
        float v = Math.max(0, Math.min(1, (x - sliderX0[k]) / Math.max(1, sliderX1[k] - sliderX0[k])));
        v = Math.round(v * 20) / 20f;
        if (k == 0) audio.master = v;
        else if (k == 1) audio.effects = v;
        else audio.ambience = v;
        audio.applyVolumes();
    }

    private void saveVolumes() {
        pf.setPref("vol.master", Float.toString(audio.master));
        pf.setPref("vol.effects", Float.toString(audio.effects));
        pf.setPref("vol.ambience", Float.toString(audio.ambience));
        pf.setPref("muted", Boolean.toString(audio.muted));
    }

    private void drawHelp(Gfx g) {
        float d = ui.d, top = header(g, "Help"), pad = 16 * d, w = ui.w - pad * 2;
        String[] tabs = {"How to play", "What's new", "Credits"};
        float tw = w / 3, th = 44 * d, ty = top + 4 * d;
        g.color(Ui.CARD);
        g.fillRoundRect(pad, ty, w, th, 12 * d);
        for (int k = 0; k < 3; k++) {
            if (k == helpTab) {
                g.color(Ui.CARD_HI);
                g.fillRoundRect(pad + k * tw + 3 * d, ty + 3 * d, tw - 6 * d, th - 6 * d, 10 * d);
            }
            ui.box(pad + k * tw, pad + (k + 1) * tw);
            ui.textFit(tabs[k], pad + k * tw + tw / 2, ty + th / 2 + 5 * d, tw - 10 * d, 14, k == helpTab ? Ui.TEXT : Ui.MUTED, Gfx.ALIGN_CENTER, true);
            ui.unbox();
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
            for (String[] p : list) h += 30 * d * ui.textScale + ui.paraHeight(p[1], w, 15, false) + 12 * d;
            if (helpTab == 0) h += 76 * d;
        }
        float y = scrollArea(g, y0, y1, h + 30 * d + ui.bottom) + 8 * d;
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
                    y += ui.para(v[k], pad + 18 * d, y + 14 * d, w - 18 * d, 15, vi == 0 ? Ui.BODY : 0xFFAEB8C4, false) + 10 * d;
                }
            }
        } else {
            if (helpTab == 0) {
                listButton(pad, y, w, 56 * d, "Take the tour", "a guided start on the first mission", Ui.S_PRIMARY, true, A_TUTORIAL, 0, y0, y1);
                y += 76 * d;
            }
            String[][] list = helpTab == 0 ? Texts.HOW_TO_PLAY : Texts.CREDITS;
            for (String[] p : list) {
                ui.text(p[0], pad, y + 20 * d, 16, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                y += 30 * d * ui.textScale;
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
        GImage im = loadingThumb >= 0 ? Thumbs.get(loadingThumb) : null;
        float s = Math.min(ui.w - 96 * d, 200 * d);
        if (im != null) {
            float sy = cy - s - 10 * d;
            ui.shadow(cx - s / 2, sy, s, s, 20 * d, 2);
            g.image(im, cx - s / 2, sy, s, s);
            g.color(Ui.BG);
            g.strokeRoundRect(cx - s / 2 - 4 * d, sy - 4 * d, s + 8 * d, s + 8 * d, 22 * d, 8 * d);
        }
        // the spinner: a ring with a bright arc going round
        float sy = im != null ? cy + 36 * d : cy - 30 * d, r = 18 * d;
        g.color(Ui.LINE);
        g.strokeCircle(cx, sy, r, 3.5f * d);
        for (int k = 0; k < 10; k++) {
            double a = time * 5.5 + k * 0.16;
            g.color(Ui.alpha(Ui.ACCENT, 0.15f + 0.85f * k / 9f));
            g.fillCircle(cx + (float) Math.cos(a) * r, sy + (float) Math.sin(a) * r, 2.2f * d);
        }
        ui.textFit("Loading " + loadingWhat, cx, sy + 50 * d, ui.w - 32 * d, Ui.T_H2, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        String tip = Texts.TIPS[(int) (time / 4) % Texts.TIPS.length];
        List<String> lines = ui.wrap(tip, Ui.T_LABEL, false, Math.min(ui.w - 64 * d, 340 * d));
        for (int k = 0; k < lines.size(); k++)
            ui.text(lines.get(k), cx, sy + 80 * d + k * ui.lineH(Ui.T_LABEL), Ui.T_LABEL, Ui.MUTED, Gfx.ALIGN_CENTER, false);
    }

    static String outcomeTitle(int outcome, boolean won) {
        switch (outcome) {
            case Sim.CONTAINED: return "Outbreak contained";
            case Sim.TOWN_EMPTY: return won ? "Town evacuated" : "The town is lost";
            case Sim.TIME_UP: return won ? "Time's up: well done" : "Time's up";
            default: return "Operation ended";
        }
    }

    /** The debrief's timeline: when each star pops in, and the score counts up. */
    static final float D_STAR0 = 0.55f, D_STAR_GAP = 0.42f, D_COUNT0 = 0.35f, D_COUNT = 1.5f;

    private void drawDebrief(Gfx g) {
        float d = ui.d, pad = 18 * d, w = ui.w - pad * 2;
        Debrief b = debrief;
        float at = time - debriefAt;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        boolean animating = at < D_COUNT0 + D_COUNT + 0.2f || at < D_STAR0 + D_STAR_GAP * b.stars + 0.3f;
        if (animating) ui.hit(0, 0, ui.w, ui.h, A_SKIP_ANIM, 0); // a tap shows it all at once
        // a soft glow behind the stars when won
        boolean won = b.stars > 0;
        float y0 = ui.top, y1 = ui.h - 150 * d - ui.bottom;
        float ts = Math.max(1, ui.textScale);
        float newH = b.unlocks.isEmpty() && b.newPoints == 0 ? 0 : 58 * d + b.unlocks.size() * 24 * d * ts;
        float y = scrollArea(g, y0, y1, 720 * d * ts + newH) + 54 * d;
        float tIn = Ui.easeOut(at / 0.4f);
        if (won) {
            float glow = Math.min(1, at / 1.2f);
            for (int k = 3; k >= 1; k--) {
                g.color(Ui.alpha(Ui.STAR, 0.05f * glow));
                g.fillCircle(ui.w / 2f, y + 64 * d, (60 + k * 30) * d);
            }
        }
        ui.textFit(outcomeTitle(b.outcome, won), ui.w / 2f, y + (1 - tIn) * 10 * d, w, 24, Ui.alpha(Ui.TEXT, tIn), Gfx.ALIGN_CENTER, true);
        ui.textFit(b.sc.title + "  ·  " + Play.clock(b.seconds), ui.w / 2f, y + 24 * d * ts, w, 13, Ui.alpha(Ui.MUTED, tIn), Gfx.ALIGN_CENTER, false);
        y += 64 * d + 8 * d * (ts - 1);
        // the stars, one by one: each pops in with a chime
        for (int s = 0; s < 3; s++) {
            float sx = ui.w / 2f + (s - 1) * 56 * d;
            ui.star(sx, y, 23 * d, false, 0xFF3A4656);
            if (s >= b.stars) continue;
            float st = (at - D_STAR0 - s * D_STAR_GAP) / 0.38f;
            if (st <= 0) continue;
            if (s >= debriefStarsShown) {
                debriefStarsShown = s + 1;
                audio.ui(Sfx.STAR, 0.9f, 1 + s * 0.12f);
                buzz(14);
            }
            float k = Ui.easeBack(st);
            if (st < 1) {
                // a ring of sparks going out
                float ring = Ui.easeOut(st);
                for (int q = 0; q < 8; q++) {
                    double a = q * Math.PI / 4 + s;
                    float rr = 26 * d + ring * 22 * d;
                    g.color(Ui.alpha(Ui.STAR, 1 - ring));
                    g.fillCircle(sx + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr, 2.6f * d * (1 - ring * 0.5f));
                }
            }
            ui.star(sx, y, 23 * d * Math.max(0.01f, k), true, Ui.STAR);
        }
        y += 58 * d;
        // the score, counting up
        float ct = Math.max(0, Math.min(1, (at - D_COUNT0) / D_COUNT));
        int shown = Math.round(b.score * Ui.easeOut(ct));
        if (ct > 0 && ct < 1 && (int) (at / 0.07f) > debriefTicks) {
            debriefTicks = (int) (at / 0.07f);
            audio.ui(Sfx.TICK, 0.5f, 0.9f + ct * 0.5f);
        }
        ui.textFit(Ui.thousands(shown), ui.w / 2f, y, w, 40, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        boolean bestShown = b.best && ct >= 1;
        ui.text(bestShown ? "points  ·  new best!" : "points", ui.w / 2f, y + 22 * d * ts, 13, bestShown ? Ui.STAR : Ui.MUTED, Gfx.ALIGN_CENTER, true);
        y += 46 * d * ts;
        float rest = Ui.easeOut((at - 0.25f) / 0.5f);
        y += (1 - rest) * 16 * d;
        if (newH > 0) {
            // what this result opened up
            ui.card(pad, y, w, newH - 12 * d, 0xFF2A2418);
            g.color(Ui.STAR);
            g.fillRoundRect(pad + 14 * d, y + 14 * d, 44 * d, 20 * d * ts, 10 * d);
            ui.box(pad + 14 * d, pad + 58 * d);
            ui.textFit("NEW", pad + 36 * d, y + 14 * d + 15 * d * ts, 40 * d, 12, 0xFF1C2330, Gfx.ALIGN_CENTER, true);
            ui.unbox();
            String pts = b.newPoints > 0 ? "+" + b.newPoints + " command point" + (b.newPoints == 1 ? "" : "s") + " to spend in Progress" : "Unlocked";
            ui.textFit(pts, pad + 68 * d, y + 14 * d + 15 * d * ts, w - 82 * d, 13, Ui.STAR, Gfx.ALIGN_LEFT, true);
            float ly = y + 58 * d;
            for (String u : b.unlocks) {
                ui.textFit("Unlocked: " + u, pad + 14 * d, ly, w - 28 * d, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                ly += 24 * d * ts;
            }
            y += newH;
        }
        int saved = b.evacuated + b.sheltered + (b.outcome == Sim.CONTAINED ? b.healthy : 0);
        // the big number: lives saved, as a bar that fills
        float cardH = 76 * d * ts;
        ui.card(pad, y, w, cardH, Ui.CARD);
        String savedS = Ui.thousands(saved) + " of " + Ui.thousands(b.population);
        float sw = ui.tw(savedS, 15, true);
        ui.textFit("Lives saved", pad + 14 * d, y + 26 * d, w - 40 * d - sw, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        ui.text(savedS, pad + w - 14 * d, y + 26 * d, 15, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
        float share = b.population == 0 ? 0 : saved / (float) b.population;
        float barY = y + 26 * d + 16 * d * ts;
        g.color(Ui.CARD_HI);
        g.fillRoundRect(pad + 14 * d, barY, w - 28 * d, 14 * d, 7 * d);
        g.color(Ui.GREEN);
        g.fillRoundRect(pad + 14 * d, barY, Math.max(14 * d, (w - 28 * d) * share * Ui.easeOut(ct)), 14 * d, 7 * d);
        for (int s = 0; s < 3; s++) {
            float mx = pad + 14 * d + (w - 28 * d) * b.sc.stars[s];
            g.color(0xFFFFFFFF);
            g.fillRect(mx - 1, barY - 4 * d, 2, 22 * d);
        }
        ui.text(Math.round(share * 100) + "%", pad + 14 * d, barY + 28 * d, 11, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        y += cardH + 16 * d;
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
            float vw = ui.tw(r[1], 14, true);
            ui.textFit(r[0], pad, y + 18 * d, w - vw - 12 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.text(r[1], pad + w, y + 18 * d, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += 28 * d * ts;
        }
        y += 10 * d;
        String[] partNames = {"Lives saved x 10", "Contained", "Money left", "Breaches", "Units lost"};
        for (int k = 0; k < 5; k++) {
            if (b.parts[k] == 0) continue;
            String v = (b.parts[k] > 0 ? "+" : "") + Ui.thousands(b.parts[k]);
            ui.text(partNames[k], pad, y + 18 * d, 13, 0xFF6B7787, Gfx.ALIGN_LEFT, false);
            ui.text(v, pad + w, y + 18 * d, 13, b.parts[k] > 0 ? 0xFF8FD3AE : 0xFFFF8A80, Gfx.ALIGN_RIGHT, false);
            y += 24 * d * ts;
        }
        endScroll(g, y0, y1);
        float by = ui.h - ui.bottom - 140 * d, bh = 56 * d, gap = 10 * d;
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

    /** Shows the debrief as it is this far into its reveal (screenshots). */
    void debriefAt(float seconds) {
        debriefAt = time - seconds;
        debriefStarsShown = 0;
        debriefTicks = 0;
    }

    private static int missionIndex(String id) {
        List<Missions.Mission> all = Missions.all();
        for (int k = 0; k < all.size(); k++) if (all.get(k).id.equals(id)) return k;
        return -1;
    }

    private void drawConfirm(Gfx g) {
        float t = Ui.easeOut((time - confirmAt) / 0.22f);
        dialog(t, confirm, "This can't be undone.", new String[]{"Reset everything", "Cancel"}, new int[]{A_YES, A_NO},
                new int[]{confirmAction, 0}, new int[]{Ui.S_DANGER, Ui.S_SECONDARY}, A_NO);
    }

    // ------------------------------------------------------------------ going places

    private static int depth(int s) {
        switch (s) {
            case S_MENU: return 0;
            case S_BRIEF: return 2;
            case S_LOADING:
            case S_PLAY: return 3;
            case S_DEBRIEF: return 4;
            default: return 1;
        }
    }

    private void go(int s) {
        if (s != screen) {
            toast = null;
            transDir = depth(s) >= depth(screen) ? 1 : -1;
            // the game and its loading screen are one place: no slide between them
            if (!(screen == S_LOADING && s == S_PLAY)) transT = 0;
        }
        screen = s;
        scroll = 0;
        if (s != S_MENU && backdrop != null) {
            backdrop.recycle();
            backdrop = null;
        }
    }

    private void load(String what, int thumb, Job j) {
        loadingWhat = what;
        loadingThumb = thumb;
        job = j;
        loadingFrames = 0;
        go(S_LOADING);
    }

    private void startPlanning(final Scenario sc) {
        if (sc == null) {
            toast("This town's map is missing");
            return;
        }
        final int idx = missionIndex(sc.id);
        load(sc.generated() ? TownGen.nameFor(sc.genSeed) : Maps.find(sc.mapId).name, idx, new Job() {
            Play made;

            void work() throws Exception {
                Town t = sc.buildTown();
                made = new Play(Game.this, sc, t, new Plan(), null);
            }

            void finish() {
                if (play != null) play.view.recycle();
                play = made;
                startedEmptyOnce = false;
                tutorial = null;
                if (idx == 0 && (tutorialAsked || !"done".equals(pf.pref("tutorial", "")))) tutorial = new Tutorial();
                tutorialAsked = false;
                go(S_PLAY);
                autosave();
            }
        });
    }

    /** The tour has ended: skipped, or finished. */
    void tutorialDone(boolean skipped) {
        pf.setPref("tutorial", "done");
        tutorial = null;
        toast(skipped ? "Tour skipped: you can take it again from Help" : "That's the tour. Take it again any time from Help");
    }

    void restart(Play p) {
        // the same mission and town, planned afresh (the old plan kept, to change)
        Plan keep = new Plan();
        keep.items.addAll(p.plan.items);
        keep.pzX = p.plan.pzX;
        keep.pzY = p.plan.pzY;
        play.view.recycle();
        play = new Play(this, p.sc, p.town, keep, null);
        tutorial = null;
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
        tutorial = null;
        pf.delete(SaveIO.SLOT);
        refreshContinue();
        go(S_DEBRIEF);
        debriefAt(0);
        audio.ui(b.stars > 0 ? Sfx.WIN : Sfx.LOSE, 0.9f, 1);
        haptic(b.stars > 0 ? H_WIN : H_LOSE);
    }

    /** The debrief shown last (for tests). */
    Debrief lastDebrief() {
        return debrief;
    }

    void saveAndQuit(Play p) {
        autosave();
        p.view.recycle();
        play = null;
        tutorial = null;
        refreshContinue();
        go(S_MENU);
        toast("Game saved");
    }

    void openHelpFromGame() {
        helpFromGame = true;
        helpTab = 0;
        go(S_HELP);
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
        load("your game", -1, new Job() {
            SaveIO.Loaded l;
            Play made;

            void work() throws Exception {
                try {
                    l = SaveIO.fromBytes(SaveIO.read(pf, SaveIO.SLOT));
                } catch (Exception e) {
                    throw new java.io.IOException("Couldn't load the game: " + e.getMessage());
                }
                made = new Play(Game.this, l.scenario, l.town, l.plan, l.sim);
            }

            void finish() {
                play = made;
                tutorial = null;
                go(S_PLAY);
                if (l.sim != null) toast("Paused: tap 1x to carry on");
            }
        });
    }

    void action(int id, int arg) {
        if (tutorial != null && tutorial.active() && screen == S_PLAY && play != null && tutorial.action(this, play, id, arg)) {
            audio.ui(Sfx.TAP);
            return;
        }
        if (id != A_SLIDER && id != A_SKIP_ANIM) audio.ui(Sfx.TAP);
        if (id >= 100) {
            if (play != null) play.action(id, arg);
            return;
        }
        switch (id) {
            case A_CONTINUE: continueGame(); break;
            case A_MISSIONS:
            case A_TO_MISSIONS: go(missionsScreen()); break;
            case A_VIEW:
                pf.setPref("missions.view", arg == 1 ? "list" : "map");
                go(arg == 1 ? S_MISSIONS : S_WORLD);
                break;
            case A_PIN:
                if (world != null) {
                    world.select(world.sel == arg ? -1 : arg, time);
                    pinAt = time;
                }
                break;
            case A_PIN_CLOSE: if (world != null) world.select(-1, time); break;
            case A_PIN_QUICK: if (world != null && arg < world.pins.size()) quickAt(world.pins.get(arg)); break;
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
                if (vibrate) haptic(H_WARN);
                break;
            case A_SOUND:
                audio.muted = !audio.muted;
                audio.applyVolumes();
                saveVolumes();
                if (!audio.muted) audio.ui(Sfx.CHIME, 0.7f, 1.1f);
                break;
            case A_SLIDER:
                saveVolumes();
                audio.ui(arg == 2 ? Sfx.GROAN1 : Sfx.SHOT_POLICE, 0.6f, 1);
                break;
            case A_LARGE:
                largeText = !largeText;
                pf.setPref("largeText", Boolean.toString(largeText));
                break;
            case A_CB:
                colorBlind = !colorBlind;
                pf.setPref("colorBlind", Boolean.toString(colorBlind));
                break;
            case A_HEAT_SET: setHeat(!heat); break;
            case A_TUTORIAL:
                tutorialAsked = true;
                helpFromGame = false;
                if (play != null) autosave();
                startPlanning(missionScenario(0));
                break;
            case A_SKIP_ANIM: skipAnimations(); break;
            case A_RESET:
                confirm = "Reset all your progress? " + progress.totalStars() + " stars, best scores, unlocks and upgrades will be "
                        + "gone, and the saved game deleted.";
                confirmAction = A_RESET;
                confirmAt = time;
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
            case S_PLAY:
                if (tutorial != null && tutorial.active() && play != null && !play.menuOpen) {
                    tutorial.step = Tutorial.DONE;
                    tutorialDone(true);
                    return true;
                }
                return play == null || play.back();
            case S_BRIEF: go(missionsScreen()); return true;
            case S_WORLD:
                if (world != null && world.sel >= 0) {
                    world.select(-1, time);
                    return true;
                }
                go(S_MENU);
                return true;
            case S_HELP:
                if (helpFromGame && play != null) {
                    helpFromGame = false;
                    go(S_PLAY);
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

    /** The app goes to the background: save, pause the game and stop the sound. */
    public void onPause() {
        if (play != null && (screen == S_PLAY || helpFromGame)) {
            if (play.sim != null) play.speed = 0;
            autosave();
        }
        audio.silence();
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
        sliding = -1;
        ui.pressX = ui.pressY = -1;
    }

    private boolean mapScreen() {
        return screen == S_PLAY && play != null && !play.menuOpen && confirm == null;
    }

    private boolean worldScreen() {
        return screen == S_WORLD && world != null && confirm == null;
    }

    /** A drag on the world map that moves it: begun on the map or on a pin (not on the header or the card). */
    private boolean worldDrag() {
        return downTarget == null || downTarget[0] == A_PIN;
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
                downAt = moveAt = System.nanoTime();
                velX = velY = 0;
                dragging = false;
                downTarget = ui.find(x, y);
                downOnButton = downTarget != null;
                ui.pressX = x;
                ui.pressY = y;
                if (mapScreen()) play.view.hold();
                if (worldScreen()) world.hold();
                if (downTarget != null && downTarget[0] == A_SLIDER) {
                    sliding = downTarget[1];
                    setSlider(sliding, x);
                }
            } else {
                // a second finger: pinch (on the map)
                pinching = mapScreen() || worldScreen();
                ui.pressX = ui.pressY = -1;
                downTarget = null;
                sliding = -1;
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
                if (worldScreen()) {
                    if (od > 1 && nd > 1) world.zoomAt(nd / od, (px[0] + px[1]) / 2, (py[0] + py[1]) / 2, d);
                    world.pan((x - ox) / 2, (y - oy) / 2);
                    return;
                }
                if (od > 1 && nd > 1) play.view.zoomAt(nd / od, (px[0] + px[1]) / 2, (py[0] + py[1]) / 2);
                play.view.pan((x - ox) / 2, (y - oy) / 2);
                return;
            }
            if (slot != 0) return;
            if (sliding >= 0) {
                setSlider(sliding, x);
                return;
            }
            if (!dragging && dist(x, y, sx0[0], sy0[0]) > 10 * d) {
                dragging = true;
                ui.pressX = ui.pressY = -1;
            }
            if (dragging) {
                long now = System.nanoTime();
                float mdt = (now - moveAt) / 1e9f;
                moveAt = now;
                if (mdt > 0.0005f) {
                    // how fast the finger is going, smoothed (for the flick)
                    velX = velX * 0.5f + (x - ox) / mdt * 0.5f;
                    velY = velY * 0.5f + (y - oy) / mdt * 0.5f;
                }
                if (mapScreen() && !downOnButton) play.view.pan(x - ox, y - oy);
                else if (worldScreen()) {
                    if (worldDrag()) world.pan(x - ox, y - oy);
                } else if (!mapScreen() && screen != S_PLAY) scroll -= y - oy;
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
        if (sliding >= 0) {
            int k = sliding;
            sliding = -1;
            action(A_SLIDER, k);
            return;
        }
        if (dragging) {
            dragging = false;
            // a flick: the map glides on
            boolean recent = (System.nanoTime() - moveAt) / 1e9f < 0.08f;
            if (mapScreen() && !downOnButton && recent && Math.abs(velX) + Math.abs(velY) > 120 * d)
                play.view.fling(Math.max(-6000 * d, Math.min(6000 * d, velX)), Math.max(-6000 * d, Math.min(6000 * d, velY)));
            if (worldScreen() && worldDrag() && recent && Math.abs(velX) + Math.abs(velY) > 120 * d)
                world.fling(Math.max(-6000 * d, Math.min(6000 * d, velX)), Math.max(-6000 * d, Math.min(6000 * d, velY)));
            return;
        }
        int[] t = ui.find(x, y);
        if (t != null && downTarget != null && t[0] == downTarget[0] && t[1] == downTarget[1]) {
            if (t[0] >= 0) action(t[0], t[1]);
            return;
        }
        if (t == null && downTarget == null && worldScreen()) {
            long now = System.nanoTime();
            if (now - lastTapAt < 300_000_000L && dist(x, y, lastTapX, lastTapY) < 30 * d) {
                world.zoomSmooth(2, x, y, d);
                lastTapAt = 0;
                return;
            }
            lastTapAt = now;
            lastTapX = x;
            lastTapY = y;
            if (world.sel >= 0) world.select(-1, time);
            return;
        }
        if (t == null && downTarget == null && mapScreen()) {
            long now = System.nanoTime();
            // a double tap on the map (with nothing picked) zooms in
            boolean idle = play.tool < 0 && play.selSquad < 0 && play.selItem < 0;
            if (idle && now - lastTapAt < 300_000_000L && dist(x, y, lastTapX, lastTapY) < 30 * d) {
                play.view.zoomSmooth(2, x, y);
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
        if (mapScreen()) play.view.zoomSmooth((float) Math.pow(1.25, amount), x, y);
        else if (worldScreen()) world.zoomSmooth((float) Math.pow(1.25, amount), x, y, ui.d);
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
