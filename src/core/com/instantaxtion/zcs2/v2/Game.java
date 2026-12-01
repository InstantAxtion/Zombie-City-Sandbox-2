package com.instantaxtion.zcs2.v2;

import java.util.List;

/**
 * The app: its screens (main menu, campaigns on the world map or as a list, a stage's card, free play and the
 * pick-any-place map, unlocks, settings, help, the game, the result), touch input, the frame loop, sound and
 * vibration, saving when the app is put away, and picking a game up again.
 *
 * Screens slide and fade in; a map loads (or downloads) on a background thread while a loading screen shows. None of
 * it touches the battle itself: the simulation only changes in {@link Play#update} and through the player's commands.
 */
public final class Game {
    public static final int DOWN = 0, MOVE = 1, UP = 2, CANCEL = 3;
    static final int S_MENU = 0, S_CAMPAIGNS = 1, S_STAGE = 2, S_FREE = 3, S_SETTINGS = 4, S_HELP = 5, S_LOADING = 6,
            S_PLAY = 7, S_RESULT = 8, S_UNLOCKS = 9, S_WORLD = 10, S_PICK = 11;
    // actions (Ui ids below 100; Play's are 100 and up; the tutorial's 60 and 61)
    static final int A_CONTINUE = 1, A_CAMPAIGNS = 2, A_FREE = 3, A_SETTINGS = 4, A_HELP = 5, A_BACK = 6, A_STAGE = 7,
            A_PLAN = 8, A_FREE_ROW = 9, A_FPS = 11, A_VIBRATE = 12, A_RESET = 13, A_YES = 14, A_NO = 15, A_TAB = 16,
            A_RETRY = 17, A_NEXT = 18, A_TO_MENU = 19, A_FREE_PLAN = 21, A_UNLOCKS = 22, A_SOUND = 25, A_SLIDER = 26,
            A_LARGE = 27, A_CB = 28, A_HEAT_SET = 29, A_TUTORIAL = 30, A_SKIP_ANIM = 31, A_PIN = 32, A_PIN_CLOSE = 33,
            A_PIN_FREE = 34, A_VIEW = 35, A_DIFF = 36, A_ADAPTIVE = 37, A_PICK = 38, A_DOWNLOAD = 39, A_CROWD = 40,
            A_CAMPAIGN = 41, A_RULES_RESET = 42, A_CANCEL_LOAD = 43, A_REPLAN_RESULT = 44;
    /** Vibration patterns: something placed, a unit lost, a breach, a warning, won, lost. */
    static final int H_PLACE = 0, H_LOST = 1, H_BREACH = 2, H_WARN = 3, H_WIN = 4, H_LOSE = 5;
    private static final long[][] HAPTICS = {{0, 12}, {0, 45, 60, 70}, {0, 30, 45, 30, 45, 30}, {0, 18, 90, 18},
            {0, 30, 70, 30, 70, 140}, {0, 220}};

    final Platform pf;
    /** Results and what's unlocked (its own file). */
    Progress progress;
    public final Ui ui = new Ui();
    /** The sound: the mixer the phone's audio output pulls from, and what decides what plays. */
    public final Mixer mixer = new Mixer();
    public final Audio audio = new Audio(mixer);
    int screen = S_MENU;
    Play play;
    /** The guided first stage, while it's on. */
    Tutorial tutorial;
    private boolean tutorialAsked;
    private boolean helpFromGame;
    boolean showFps, vibrate = true, largeText, colorBlind, heat, crowdNoise = true;
    /** Taps on targets nothing handles (tests check it stays 0: no dead buttons). */
    int unhandled;
    float fps = 60;
    /** Seconds the last frame took to build and draw (the bench reads it). */
    public float frameMs;

    // ---- the screens' state
    int campaign, stage = 1;
    private int helpTab;
    private float scroll, scrollMax;
    private String confirm;
    private int confirmAction;
    private float confirmAt;
    private String loadingWhat = "";
    private volatile String loadingNote = "";
    private volatile float loadingShare = -1;
    private int loadingFrames, loadingThumb = -1;
    private Job job;
    private volatile boolean jobCancel;
    /** The place download under way (cancelled from the UI thread at once: see {@link #cancelDownload}). */
    private Places.Fetch fetch;
    private String error;
    private String continueInfo;
    // difficulty choices (kept)
    int difficulty;
    boolean adaptive;
    // free play
    int fTown, fStage = 2;
    final int[] rules = new int[RULES];
    static final int RULES = 8;
    static final String[] RULE_NAME = {"Money", "Skill points", "Zombie growth", "Zombie hp cap", "Zombie speed",
            "Outbreak points", "Waves from the edge", "Straggler timers"};
    static final String[][] RULE_VALUES = {{"×1", "×0.5", "×0.75", "×1.5", "×2", "×3"}, {"+0", "+2", "+5", "+10"},
            {"×1", "×0.5", "×1.5", "×2"}, {"usual", "15", "60", "90"}, {"×1", "×0.7", "×1.25", "×1.5"},
            {"+0", "−1", "+2", "+4"}, {"off", "on"}, {"usual", "quick", "patient"}};
    static final long[] FREE_SEEDS = {7, 11, 29, 53};
    // the result
    Result result;
    private float resultAt;
    /** The world map (made when first shown). */
    World world, pickWorld;
    private float pinAt;
    // the menu's moving backdrop
    private MapView backdrop;
    private float time;
    private float transT = 1;
    private int transDir = 1;
    private int sliding = -1;
    private final float[] sliderX0 = new float[3], sliderX1 = new float[3];
    // ---- toasts
    private String toast;
    private float toastT;
    // ---- touch
    private final int[] pid = {-1, -1};
    private final float[] px = new float[2], py = new float[2], sx0 = new float[2], sy0 = new float[2];
    private boolean dragging, pinching, downOnButton, mapDrawing, trayDragging;
    /** A second finger landed in this gesture: it's a pinch (and pan) until every finger is up, never a drag or a tap. */
    private boolean multi;
    private int[] downTarget;
    private float lastTapX, lastTapY;
    private long lastTapAt;
    private long moveAt;
    private float velX, velY;

    /** A battle's end, for the result screen. */
    static final class Result {
        Scenario sc;
        boolean won, ranked;
        int reason, population, saved, alive, zombiesKilled, killedByUs, breaches, badge, prevBadge;
        float savedShare, seconds;
        int[] unitKills;
        int[] unitKinds;
        int[] abilityKills = new int[Rules.ABILITIES];
        int groupKills;
        List<String> unlocks = new java.util.ArrayList<String>();
        float[] breachX = new float[0], breachY = new float[0];
        Plan plan;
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
        if (progress.damaged) toast("Your progress file was damaged: " + (progress.stagesCleared() > 0 ? "the last good copy is back" : "starting afresh"));
        showFps = Boolean.parseBoolean(pf.pref("fps", "false"));
        vibrate = Boolean.parseBoolean(pf.pref("vibrate", "true"));
        largeText = Boolean.parseBoolean(pf.pref("largeText", "false"));
        colorBlind = Boolean.parseBoolean(pf.pref("colorBlind", "false"));
        heat = Boolean.parseBoolean(pf.pref("heat", "false"));
        crowdNoise = Boolean.parseBoolean(pf.pref("crowd", "true"));
        audio.muted = Boolean.parseBoolean(pf.pref("muted", "false"));
        audio.master = prefFloat("vol.master", 0.8f);
        audio.effects = prefFloat("vol.effects", 0.9f);
        audio.ambience = prefFloat("vol.ambience", 0.6f);
        audio.crowd = crowdNoise;
        audio.applyVolumes();
        difficulty = prefInt("difficulty", 0, 0, 2);
        adaptive = Boolean.parseBoolean(pf.pref("adaptive", "false"));
        fTown = prefInt("free.town", 0, 0, 999);
        fStage = prefInt("free.stage", 2, 1, Rules.STAGES);
        for (int k = 0; k < RULES; k++) rules[k] = prefInt("free.rule" + k, 0, 0, RULE_VALUES[k].length - 1);
        refreshContinue();
    }

    private float prefFloat(String key, float def) {
        try {
            return Math.max(0, Math.min(1, Float.parseFloat(pf.pref(key, Float.toString(def)))));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private int prefInt(String key, int def, int lo, int hi) {
        try {
            return Math.max(lo, Math.min(hi, Integer.parseInt(pf.pref(key, Integer.toString(def)))));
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
                    go(pickWorld != null && loadingThumb == -2 ? S_PICK : S_MENU);
                } else j.finish();
            }
        }
        if (screen == S_PLAY && play != null) {
            play.update(dt);
            if (tutorial != null && tutorial.active() && screen == S_PLAY && play != null) tutorial.update(play, dt);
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
            case S_CAMPAIGNS: drawCampaigns(g); break;
            case S_STAGE: drawStage(g); break;
            case S_FREE: drawFree(g); break;
            case S_SETTINGS: drawSettings(g); break;
            case S_UNLOCKS: drawUnlocks(g); break;
            case S_HELP: drawHelp(g); break;
            case S_LOADING: drawLoading(g); break;
            case S_PLAY:
                if (play != null) {
                    play.draw(ui, g);
                    if (tutorial != null && tutorial.active() && !play.menuOpen) tutorial.draw(ui, g, play);
                }
                break;
            case S_RESULT: drawResult(g); break;
            case S_WORLD: drawWorld(g, dt); break;
            case S_PICK: drawPick(g, dt); break;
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
            case S_CAMPAIGNS: return "campaigns";
            case S_STAGE: return "stage";
            case S_FREE: return "free";
            case S_SETTINGS: return "settings";
            case S_HELP: return "help";
            case S_LOADING: return "loading";
            case S_PLAY: return play == null ? "play" : play.sim == null ? "planning" : "battle";
            case S_RESULT: return "result";
            case S_WORLD: return "world";
            case S_PICK: return "pick";
            default: return "unlocks";
        }
    }

    /** Ends every animation at once (tests and screenshots: what's drawn is what it settles to). */
    void skipAnimations() {
        transT = 1;
        resultAt = time - 10;
        confirmAt = time - 10;
        pinAt = time - 10;
        if (world != null) world.finish(ui.d);
        if (pickWorld != null) pickWorld.finish(ui.d);
    }

    float scrollLeft() {
        return scrollMax - scroll;
    }

    boolean loading() {
        return screen == S_LOADING && job != null;
    }

    public void toast(String s) {
        toast = s;
        toastT = 2.6f;
    }

    /** Takes any toast off the screen (screenshots). */
    void clearToast() {
        toast = null;
    }

    /** The toast on screen (tests). */
    String toastText() {
        return toast;
    }

    void buzz(int ms) {
        if (vibrate) pf.vibrate(ms);
    }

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
        float x = (ui.w - w) / 2, y = screen == S_PLAY && play != null ? play.topBar(ui) + 46 * d : ui.h - 190 * d - h - ui.bottom;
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
        float bh = 50 * d, gap = 8 * d;
        float th = ui.paraHeight(title, cw - pad * 2, Ui.T_H1, true);
        float bodyH = body == null ? 0 : ui.paraHeight(body, cw - pad * 2, Ui.T_BODY, false) + 8 * d;
        float ch = pad + th + 6 * d + bodyH + 10 * d + labels.length * (bh + gap) - gap + pad;
        float y = (ui.h - ch) / 2 + (1 - t) * 24 * d;
        ui.shadow(x, y, cw, ch, 20 * d, 2.5f * t);
        g.color(Ui.BG2);
        g.fillRoundRect(x, y, cw, ch, 20 * d);
        g.color(Ui.LINE);
        g.strokeRoundRect(x, y, cw, ch, 20 * d, Math.max(1, d * 0.8f));
        ui.hit(x, y, cw, ch, -1, 0);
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

    /** A badge: a medal in its tier's color with the tier's initial (or a hollow ring for none). */
    void badge(float cx, float cy, float r, int b) {
        Gfx g = ui.g;
        if (b <= 0) {
            g.color(0xFF3A4656);
            g.strokeCircle(cx, cy, r, Math.max(1, r * 0.18f));
            return;
        }
        g.color(Rules.BADGE_COLOR[b]);
        g.fillCircle(cx, cy, r);
        g.color(0x55FFFFFF);
        g.strokeCircle(cx, cy, r * 0.78f, Math.max(1, r * 0.12f));
        ui.text(Rules.BADGE[b].substring(0, 1), cx, cy + r * 0.38f, r * 1.0f / ui.d, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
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
        for (int k = 0; k < 16; k++) {
            g.color(0x0A0E131A);
            g.fillRect(0, ui.h * (0.4f + k * 0.035f), ui.w, ui.h);
        }
        float cx = ui.w / 2f, ty = Math.max(ui.top + 110 * d, ui.h * 0.2f);
        float pulse = 0.5f + 0.5f * (float) Math.sin(time * 2.2f);
        g.color(Ui.alpha(Ui.ACCENT, 0.18f + 0.12f * pulse));
        g.fillCircle(cx, ty - 78 * d, (30 + 5 * pulse) * d);
        g.color(Ui.ACCENT);
        g.fillCircle(cx, ty - 78 * d, 24 * d);
        Icons.cutColor(Ui.ACCENT);
        Icons.draw(g, Icons.HAVEN, cx, ty - 78 * d, 30 * d, 0xFFFFFFFF, d);
        Icons.cutColor(0);
        ui.textFit("ZOMBIE CITY", cx, ty, ui.w - 32 * d, Ui.T_DISPLAY, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.text("SANDBOX 2", cx, ty + 34 * d, 20, Ui.ACCENT, Gfx.ALIGN_CENTER, true);
        g.color(Ui.ACCENT);
        g.fillRoundRect(cx - 22 * d, ty + 50 * d, 44 * d, 3 * d, 1.5f * d);
        ui.textFit(Texts.TAGLINE, cx, ty + 78 * d, ui.w - 32 * d, Ui.T_BODY, Ui.MUTED, Gfx.ALIGN_CENTER, false);
        float bw = Math.min(ui.w - 48 * d, 360 * d), gap = 10 * d, bx = (ui.w - bw) / 2;
        int rows = continueInfo != null ? 5 : 4;
        float bottom = ui.h - ui.bottom - 40 * d;
        float bh = Math.max(48 * d, Math.min(58 * d, (bottom - (ty + 96 * d) - (rows - 1) * gap) / rows));
        float y = bottom - bh;
        float third = (bw - gap * 2) / 3;
        ui.button(bx, y, third, bh, "Unlocks", Ui.S_SECONDARY, A_UNLOCKS, 0);
        ui.button(bx + third + gap, y, third, bh, "Settings", Ui.S_SECONDARY, A_SETTINGS, 0);
        ui.button(bx + (third + gap) * 2, y, third, bh, "Help", Ui.S_SECONDARY, A_HELP, 0);
        y -= bh + gap;
        ui.button(bx, y, bw, bh, "Free play", "any town, any place, your rules", Ui.S_SECONDARY, true, A_FREE, 0);
        y -= bh + gap;
        boolean cont = continueInfo != null;
        ui.button(bx, y, bw, bh, "Campaigns", progress.stagesCleared() + " stages cleared", cont ? Ui.S_SECONDARY : Ui.S_PRIMARY, true, A_CAMPAIGNS, 0);
        if (cont) {
            y -= bh + gap;
            ui.button(bx, y, bw, bh, "Continue", continueInfo, Ui.S_PRIMARY, true, A_CONTINUE, 0);
        }
        ui.text("Version " + Texts.VERSION, cx, ui.h - ui.bottom - 16 * d, Ui.T_TINY, 0xFF5D6877, Gfx.ALIGN_CENTER, false);
    }

    // ------------------------------------------------------------------ campaigns: the world map and the list

    int campaignsScreen() {
        return "list".equals(pf.pref("campaigns.view", "map")) ? S_CAMPAIGNS : S_WORLD;
    }

    private void drawWorld(Gfx g, float dt) {
        float d = ui.d;
        if (world == null) world = new World(pf);
        World wm = world;
        float headH = ui.top + 64 * d;
        wm.padTop = headH;
        float cardH = wm.sel >= 0 ? pinCardHeight() : 0;
        wm.padBottom = cardH;
        wm.draw(ui, g, this, time, dt);
        g.color(0xE60E131A);
        g.fillRect(0, 0, ui.w, headH);
        ui.hit(0, 0, ui.w, headH, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.textFit("Campaigns", 62 * d, ui.top + 40 * d, ui.w - 62 * d - pillWidth("List") - 24 * d, Ui.T_TITLE, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        pill(ui.w - 14 * d, ui.top + 32 * d, "List", Icons.CHART, A_VIEW, 1);
        if (wm.sel >= 0) drawPinCard(g, wm.pins.get(wm.sel), cardH);
    }

    private float pinCardHeight() {
        float d = ui.d, ts = Math.max(1, ui.textScale);
        return (20 + 52 * ts + Rules.STAGES * (44 * ts + 6) + 14) * d + ui.bottom;
    }

    private void drawPinCard(Gfx g, World.Pin p, float h) {
        float d = ui.d, ts = Math.max(1, ui.textScale), pad = 12 * d, w = ui.w - pad * 2, y = ui.h - h;
        float t = Ui.easeOut((time - pinAt) / 0.25f);
        y += (1 - t) * 30 * d;
        ui.shadow(pad, y, w, h + 30 * d, 20 * d, 2);
        g.color(Ui.BG2);
        g.fillRoundRect(pad, y, w, h + 30 * d, 20 * d);
        ui.hit(pad, y, w, h, -1, 0);
        float x = pad + 16 * d, cy = y + 20 * d;
        Campaign c = Campaign.all().get(p.campaign);
        ui.box(x, pad + w - 54 * d);
        ui.textFit(c.title, x, cy + 18 * d * ts, w - 80 * d, Ui.T_H1, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(c.town + ", " + c.region, x, cy + 38 * d * ts, w - 80 * d, Ui.T_SMALL, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        ui.unbox();
        ui.iconButton(pad + w - 28 * d, cy + 14 * d, 17 * d, 2, false, A_PIN_CLOSE, 0);
        stageRows(g, p.campaign, pad + 8 * d, cy + 52 * d * ts, w - 16 * d, -1e9f, 1e9f);
    }

    /** The five stages of a campaign as rows: number, title, best badge or what opens it. Returns the height. */
    private float stageRows(Gfx g, int ci, float x, float y, float w, float y0, float y1) {
        float d = ui.d, ts = Math.max(1, ui.textScale), rh = 44 * d * ts;
        Campaign c = Campaign.all().get(ci);
        float start = y;
        for (int s = 1; s <= Rules.STAGES; s++) {
            boolean open = progress.stageOpen(ci, s);
            String key = Campaign.key(ci, s);
            boolean pr = ui.pressed(x, y, w, rh);
            g.color(!open ? Ui.BG : pr ? Ui.CARD_HI : Ui.CARD);
            g.fillRoundRect(x, y, w, rh, 12 * d);
            float bx = x + 20 * d, by = y + rh / 2;
            boolean done = progress.cleared(key);
            g.color(!open ? 0xFF3A4656 : done ? Ui.GREEN : Ui.ACCENT);
            g.fillCircle(bx, by, 11 * d);
            if (!open) Ui.lock(g, bx, by, 4.5f * d, 0xFF9AA3AE);
            else ui.text(Integer.toString(s), bx, by + 4.5f * d, 13, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
            float tx = bx + 20 * d, room = x + w - 44 * d - tx;
            ui.box(tx, x + w - 40 * d);
            ui.textFit(c.stageTitle[s - 1], tx, by - 2 * d, room, Ui.T_LABEL, open ? Ui.TEXT : 0xFF6B7787, Gfx.ALIGN_LEFT, true);
            String sub = !open ? (progress.campaignOpen(ci) ? "Clear stage " + (s - 1) + " to open" : Progress.campaignRequirement(ci))
                    : Rules.STAGE_SIDE[s - 1] / 1000f + " km, " + Ui.thousands(Rules.STAGE_PEOPLE[s - 1]) + " people";
            ui.textFit(sub, tx, by + 13 * d * ts, room, Ui.T_TINY, open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            badge(x + w - 22 * d, by, 10 * d, progress.badge(key));
            if (y + rh > y0 && y < y1) ui.hit(x, Math.max(y, y0), w, Math.min(y + rh, y1) - Math.max(y, y0), A_STAGE, ci * 10 + s);
            y += rh + 6 * d;
        }
        return y - start;
    }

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
            float ph = (time * 0.8f) % 1;
            g.color(0x14FFFFFF);
            g.fillRect(x + s * ph * 0.7f, y, s * 0.3f, s);
            Icons.draw(g, Icons.MAP, x + s / 2, y + s / 2, s * 0.35f, 0xFF3D4A5C, d);
        }
        if (locked) {
            g.color(0xB3151C25);
            g.fillRect(x, y, s, s);
        }
        g.color(under);
        g.strokeRoundRect(x - 3 * d, y - 3 * d, s + 6 * d, s + 6 * d, r + 3 * d, 6 * d);
    }

    private void drawCampaigns(Gfx g) {
        float d = ui.d, top = header(g, "Campaigns"), pad = 14 * d, w = ui.w - pad * 2, ts = Math.max(1, ui.textScale);
        Thumbs.start(pf);
        List<Campaign> all = Campaign.all();
        float stageH = Rules.STAGES * (44 * ts + 6) * d;
        float cardH = (96 * ts) * d + stageH + 16 * d;
        float y0 = top, y1 = ui.h;
        float y = scrollArea(g, y0, y1, all.size() * (cardH + 12 * d) + 20 * d + ui.bottom) + 4 * d;
        for (int k = 0; k < all.size(); k++) {
            Campaign c = all.get(k);
            boolean open = progress.campaignOpen(k);
            ui.card(pad, y, w, cardH, Ui.CARD);
            float s = 72 * d;
            thumb(g, k, pad + 12 * d, y + 12 * d, s, Ui.CARD, !open);
            float tx = pad + 24 * d + s, room = pad + w - 12 * d - tx;
            ui.box(tx, pad + w - 8 * d);
            ui.textFit(c.title, tx, y + 32 * d * ts, room, Ui.T_H1, open ? Ui.TEXT : Ui.FAINT, Gfx.ALIGN_LEFT, true);
            ui.textFit(c.town + ", " + c.region, tx, y + 50 * d * ts, room, Ui.T_SMALL, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.textFit(open ? progress.stagesInCampaign(k) + " of 5 stages cleared" : Progress.campaignRequirement(k), tx, y + 68 * d * ts,
                    room, Ui.T_SMALL, open ? Ui.BODY : Ui.LOCKED, Gfx.ALIGN_LEFT, false);
            ui.unbox();
            stageRows(g, k, pad + 8 * d, y + 96 * ts * d, w - 16 * d, y0, y1);
            y += cardH + 12 * d;
        }
        endScroll(g, y0, y1);
        ui.hit(0, 0, ui.w, y0, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        pill(ui.w - 14 * d, ui.top + 32 * d, "Map", Icons.MAP, A_VIEW, 0);
    }

    // ------------------------------------------------------------------ a stage's card

    /** The scenario for a campaign stage, with the player's unlocks and difficulty (null if its town is missing). */
    Scenario stageScenario(int ci, int s) {
        Scenario sc = Campaign.all().get(ci).stage(ci, s);
        if (sc == null) return null;
        sc.difficulty = progress.hardOpen() ? difficulty : Rules.NORMAL;
        sc.adaptive = adaptive;
        progress.applyTo(sc);
        return sc;
    }

    private Town stageTown;
    private String stageTownKey;

    private void drawStage(Gfx g) {
        float d = ui.d, ts = Math.max(1, ui.textScale), pad = 16 * d, w = ui.w - pad * 2;
        Campaign c = Campaign.all().get(campaign);
        float top = header(g, c.title + " " + stage);
        Scenario sc = stageScenario(campaign, stage);
        float y0 = top, y1 = ui.h - ui.bottom - 76 * d;
        float y = scrollArea(g, y0, y1, 560 * d * ts) + 4 * d;
        ui.textFit(c.stageTitle[stage - 1], pad, y + 20 * d, w, Ui.T_H1, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        y += 32 * d * ts;
        y += ui.para(c.stageBrief[stage - 1], pad, y + 14 * d, w, Ui.T_BODY, Ui.BODY, false) + 12 * d;
        // the facts
        String key = Campaign.key(campaign, stage);
        int people = sc == null ? 0 : sc.people;
        String[][] facts = {
                {"Town", c.town + ", " + c.region},
                {"Area", Rules.STAGE_SIDE[stage - 1] / 1000f + " km across"},
                {"People", "about " + Ui.thousands(people)},
                {"Money", sc == null ? "" : "about " + Ui.money(sc.money(people))},
                {"Skill points", sc == null ? "" : Integer.toString(sc.skillPoints(people))},
                {"Outbreaks", sc == null ? "" : sc.outbreakPoints() + ", hidden until Ready"},
                {"To clear it", "save " + Math.round(Rules.minimum(stage) * 100) + "% or more"},
                {"Best", progress.cleared(key) ? Rules.BADGE[progress.badge(key)] + ", " + progress.get(key).bestPermille / 10f + "% saved" : "not cleared yet"},
        };
        for (String[] f : facts) {
            float vw = Math.min(w * 0.62f, ui.tw(f[1], 14, true));
            ui.textFit(f[0], pad, y + 18 * d, w - vw - 12 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.textFit(f[1], pad + w, y + 18 * d, w * 0.62f, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += 28 * d * ts;
        }
        y += 10 * d;
        y = difficultyRows(g, pad, y, w, y0, y1);
        endScroll(g, y0, y1);
        ui.hit(0, 0, ui.w, y0, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.button(pad, ui.h - ui.bottom - 66 * d, w, 56 * d, "Plan this stage", sc == null ? "its map is missing" : "the clock waits for you",
                Ui.S_PRIMARY, sc != null, A_PLAN, campaign * 10 + stage);
    }

    /** Fixed or Adaptive, and Normal, Hard or Brutal (Hard and Brutal once a campaign is cleared). */
    private float difficultyRows(Gfx g, float pad, float y, float w, float y0, float y1) {
        float d = ui.d, gap = 6 * d, bh = 46 * d;
        ui.text("Difficulty", pad, y + 16 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 26 * d;
        float bw = (w - gap * 2) / 3;
        boolean hard = progress.hardOpen();
        for (int k = 0; k < 3; k++) {
            boolean on = difficulty == k || (!hard && k == 0);
            listButton(pad + k * (bw + gap), y, bw, bh, Rules.DIFF_NAME[k], k == 0 || hard ? null : "locked",
                    on ? Ui.S_PRIMARY : Ui.S_SECONDARY, true, A_DIFF, k, y0, y1);
        }
        y += bh + gap;
        float hw = (w - gap) / 2;
        listButton(pad, y, hw, bh, "Fixed", null, adaptive ? Ui.S_SECONDARY : Ui.S_PRIMARY, true, A_ADAPTIVE, 0, y0, y1);
        listButton(pad + hw + gap, y, hw, bh, "Adaptive", "eases off if you lose", adaptive ? Ui.S_PRIMARY : Ui.S_SECONDARY, true, A_ADAPTIVE, 1, y0, y1);
        return y + bh + 12 * d;
    }

    // ------------------------------------------------------------------ free play

    /** The towns for free play: every map on the phone (bundled and downloaded), then a few made-up ones. */
    int freeTowns() {
        return Maps.list().size() + FREE_SEEDS.length;
    }

    String freeTownName(int k) {
        List<Maps.Entry> maps = Maps.list();
        if (k < maps.size()) return maps.get(k).name;
        return TownGen.nameFor(FREE_SEEDS[k - maps.size()]) + " (made up)";
    }

    private String freeTownRegion(int k) {
        List<Maps.Entry> maps = Maps.list();
        if (k < maps.size()) return maps.get(k).local ? "downloaded, " + maps.get(k).region : maps.get(k).region;
        return "a made-up American town";
    }

    Scenario freeScenario() {
        Scenario s = new Scenario();
        s.id = "free";
        int k = Math.max(0, Math.min(freeTowns() - 1, fTown));
        List<Maps.Entry> maps = Maps.list();
        if (k < maps.size()) s.mapId = maps.get(k).id;
        else {
            s.mapId = 0;
            s.genSeed = FREE_SEEDS[k - maps.size()];
            s.genSideM = 3200;
        }
        s.stage = fStage;
        s.areaM = Rules.STAGE_SIDE[fStage - 1];
        s.people = Rules.STAGE_PEOPLE[fStage - 1];
        s.seed = 77 + fStage * 31 + k * 1009L;
        s.title = "Free play: " + freeTownName(k);
        s.brief = "Your rules, your town.";
        s.difficulty = progress.hardOpen() ? difficulty : Rules.NORMAL;
        s.adaptive = false;
        float[] money = {1, 0.5f, 0.75f, 1.5f, 2, 3};
        int[] spB = {0, 2, 5, 10};
        float[] growth = {1, 0.5f, 1.5f, 2};
        int[] cap = {0, 15, 60, 90};
        float[] speed = {1, 0.7f, 1.25f, 1.5f};
        int[] ob = {0, -1, 2, 4};
        s.moneyMul = money[rules[0]];
        s.spBonus = spB[rules[1]];
        s.growthMul = growth[rules[2]];
        s.capOverride = cap[rules[3]];
        s.speedMul = speed[rules[4]];
        s.outbreakDelta = ob[rules[5]];
        s.edgeWaves = rules[6] == 1;
        if (rules[7] == 1) {
            s.quiet = 5;
            s.stragglers = 15;
        } else if (rules[7] == 2) {
            s.quiet = 30;
            s.stragglers = 60;
        }
        progress.applyTo(s);
        return s;
    }

    private void drawFree(Gfx g) {
        float d = ui.d, ts = Math.max(1, ui.textScale), pad = 16 * d, w = ui.w - pad * 2;
        float top = header(g, "Free play");
        float y0 = top, y1 = ui.h - ui.bottom - 76 * d;
        float y = scrollArea(g, y0, y1, (90 + 56 + 70 + 140 + 30 + RULES * 56 + 60) * d * ts) + 4 * d;
        int k = Math.max(0, Math.min(freeTowns() - 1, fTown));
        // the town
        ui.text("Town", pad, y + 16 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 24 * d;
        y = arrowRow(pad, y, w, freeTownName(k), freeTownRegion(k), 0, y0, y1);
        listButton(pad, y, w, 50 * d, "Pick a place on the world map", "anywhere but the UK: fetched once from OpenStreetMap",
                Ui.S_SECONDARY, true, A_PICK, 0, y0, y1);
        y += 60 * d;
        ui.text("Size", pad, y + 16 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 24 * d;
        y = arrowRow(pad, y, w, "Stage " + fStage + " size", Rules.STAGE_SIDE[fStage - 1] / 1000f + " km, "
                + Ui.thousands(Rules.STAGE_PEOPLE[fStage - 1]) + " people", 1, y0, y1);
        y = difficultyRows(g, pad, y, w, y0, y1);
        Scenario sc = freeScenario();
        ui.textFit("Rule changes", pad, y + 16 * d, w * 0.5f, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        ui.textFit(sc.ranked() ? "ranked" : "unranked: no unlocks", pad + w, y + 16 * d, w * 0.5f, 12, sc.ranked() ? Ui.GREEN : Ui.AMBER,
                Gfx.ALIGN_RIGHT, true);
        y += 24 * d;
        for (int r = 0; r < RULES; r++) y = arrowRow(pad, y, w, RULE_NAME[r], RULE_VALUES[r][rules[r]], 10 + r, y0, y1);
        listButton(pad, y, w, 46 * d, "Back to the usual rules", null, Ui.S_GHOST, true, A_RULES_RESET, 0, y0, y1);
        endScroll(g, y0, y1);
        ui.hit(0, 0, ui.w, y0, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.button(pad, ui.h - ui.bottom - 66 * d, w, 56 * d, "Plan", sc.ranked() ? null : "unranked", Ui.S_PRIMARY, true, A_FREE_PLAN, 0);
    }

    /** A row with a value and arrows either side (row r; arg r * 2 + 0 back, + 1 on). */
    private float arrowRow(float pad, float y, float w, String title, String value, int r, float y0, float y1) {
        float d = ui.d, ts = Math.max(1, ui.textScale), rh = 52 * d * ts;
        Gfx g = ui.g;
        ui.card(pad, y, w, rh - 6 * d, Ui.CARD);
        float aw = 44 * d;
        listButton(pad + 2 * d, y + 2 * d, aw, rh - 10 * d, "<", null, Ui.S_GHOST, true, A_FREE_ROW, r * 2, y0, y1);
        listButton(pad + w - aw - 2 * d, y + 2 * d, aw, rh - 10 * d, ">", null, Ui.S_GHOST, true, A_FREE_ROW, r * 2 + 1, y0, y1);
        float tx = pad + aw + 8 * d, room = w - aw * 2 - 16 * d;
        ui.box(tx, tx + room);
        ui.textFit(title, tx, y + (rh - 6 * d) / 2 - 2 * d, room, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(value, tx, y + (rh - 6 * d) / 2 + 14 * d * ts, room, 12, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        ui.unbox();
        return y + rh;
    }

    private void freeRow(int arg) {
        int r = arg / 2, dir = arg % 2 == 0 ? -1 : 1;
        if (r == 0) fTown = Game.floorMod(fTown + dir, freeTowns());
        else if (r == 1) fStage = 1 + Game.floorMod(fStage - 1 + dir, Rules.STAGES);
        else {
            int k = r - 10;
            if (k < 0 || k >= RULES) {
                unhandled++;
                return;
            }
            rules[k] = Game.floorMod(rules[k] + dir, RULE_VALUES[k].length);
        }
        saveFree();
    }

    private void saveFree() {
        pf.setPref("free.town", Integer.toString(fTown));
        pf.setPref("free.stage", Integer.toString(fStage));
        for (int k = 0; k < RULES; k++) pf.setPref("free.rule" + k, Integer.toString(rules[k]));
    }

    // ------------------------------------------------------------------ pick any place

    private void drawPick(Gfx g, float dt) {
        float d = ui.d;
        if (pickWorld == null) {
            pickWorld = new World(pf);
            pickWorld.pickMode = true;
            pickWorld.pins.clear();
            pickWorld.addPlaces();
        }
        World wm = pickWorld;
        float headH = ui.top + 64 * d;
        float cardH = wm.picked ? (150 * d) * Math.max(1, ui.textScale) + ui.bottom : (76 * d) + ui.bottom;
        wm.padTop = headH;
        wm.padBottom = cardH;
        wm.draw(ui, g, this, time, dt);
        g.color(0xE60E131A);
        g.fillRect(0, 0, ui.w, headH);
        ui.hit(0, 0, ui.w, headH, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.textFit("Pick a place", 62 * d, ui.top + 40 * d, ui.w - 78 * d, Ui.T_TITLE, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        float pad = 12 * d, w = ui.w - pad * 2, y = ui.h - cardH;
        ui.shadow(pad, y, w, cardH + 30 * d, 20 * d, 2);
        g.color(Ui.BG2);
        g.fillRoundRect(pad, y, w, cardH + 30 * d, 20 * d);
        ui.hit(pad, y, w, cardH, -1, 0);
        float x = pad + 16 * d, room = w - 32 * d;
        if (!wm.picked) {
            ui.textFit("Zoom in and tap a town anywhere", x, y + 30 * d, room, Ui.T_H2, Ui.TEXT, Gfx.ALIGN_LEFT, true);
            ui.textFit("A box about " + Places.BOX_M / 1000 + " km across is fetched once, then plays offline", x, y + 52 * d, room,
                    Ui.T_SMALL, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            return;
        }
        String refusal = Places.refusal(wm.pickLat, wm.pickLon);
        boolean blocked = refusal != null;
        String where = String.format(java.util.Locale.US, "%.3f°%s, %.3f°%s", Math.abs(wm.pickLat), wm.pickLat >= 0 ? "N" : "S",
                Math.abs(wm.pickLon), wm.pickLon >= 0 ? "E" : "W");
        ui.textFit(blocked ? "Not here" : "This place", x, y + 30 * d, room, Ui.T_H2, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        ui.textFit(blocked ? refusal : where, x, y + 52 * d, room, Ui.T_SMALL,
                blocked ? Ui.AMBER : Ui.MUTED, Gfx.ALIGN_LEFT, false);
        ui.textFit(Places.ATTRIBUTION, x, y + 72 * d, room, Ui.T_TINY, Ui.FAINT, Gfx.ALIGN_LEFT, false);
        ui.button(pad + 8 * d, y + 86 * d, w - 16 * d, 52 * d, blocked ? "Pick somewhere else" : "Fetch this place",
                blocked ? null : "one request to OpenStreetMap", blocked ? Ui.S_SECONDARY : Ui.S_PRIMARY, !blocked, A_DOWNLOAD, 0);
    }

    private void download(final double lat, final double lon) {
        jobCancel = false;
        loadingShare = -1;
        loadingNote = "Asking OpenStreetMap";
        final Places.Fetch f = new Places.Fetch();
        fetch = f;
        load("this place", -2, new Job() {
            Maps.Entry got;

            void work() throws Exception {
                try {
                    got = Places.download(pf, lat, lon, new Places.Progress() {
                        public void progress(String what, float share) {
                            if (f.cancelled()) return; // (an abandoned download doesn't write on the next one's screen)
                            loadingNote = what;
                            loadingShare = share;
                        }

                        public boolean cancelled() {
                            return f.cancelled();
                        }
                    }, f);
                } catch (Throwable e) {
                    throw new java.io.IOException(Places.friendly(e));
                }
            }

            void finish() {
                fetch = null;
                List<Maps.Entry> maps = Maps.list();
                for (int k = 0; k < maps.size(); k++) if (maps.get(k).id == got.id) fTown = k;
                saveFree();
                pickWorld = null;
                world = null;
                go(S_FREE);
                toast(got.name + " is ready, and kept on your phone");
            }
        });
    }

    // ------------------------------------------------------------------ unlocks (the progress screen)

    private void drawUnlocks(Gfx g) {
        float d = ui.d, ts = Math.max(1, ui.textScale), pad = 16 * d, w = ui.w - pad * 2;
        float top = header(g, "Unlocks");
        float y0 = top, y1 = ui.h;
        int rowsN = Rules.UNIT_KINDS + Rules.HAZARD_KINDS + Rules.ABILITIES + Rules.EDGES - 1;
        float y = scrollArea(g, y0, y1, (120 + rowsN * 30 + 40 + Campaign.all().size() * 66 + 80) * d * ts + ui.bottom) + 4 * d;
        int cleared = progress.stagesCleared();
        ui.card(pad, y, w, 96 * d * ts, Ui.CARD);
        ui.textFit(cleared + " stages cleared", pad + 16 * d, y + 32 * d * ts, w - 32 * d, Ui.T_H1, Ui.TEXT, Gfx.ALIGN_LEFT, true);
        String next = progress.nextUnlock();
        ui.textFit(next == null ? "Everything is unlocked" : "Next: " + next, pad + 16 * d, y + 54 * d * ts, w - 32 * d, Ui.T_SMALL, Ui.STAR,
                Gfx.ALIGN_LEFT, false);
        ui.textFit(progress.campaignsCleared() + " campaigns cleared" + (progress.hardOpen() ? ": Hard and Brutal open" : ""), pad + 16 * d,
                y + 74 * d * ts, w - 32 * d, Ui.T_SMALL, Ui.MUTED, Gfx.ALIGN_LEFT, false);
        y += 108 * d * ts;
        for (int k = 0; k < Rules.UNIT_KINDS; k++) y = unlockRow(g, pad, y, w, Rules.UNIT_NAME[k], Progress.UNIT_AT[k], progress.unitOpen(k), "stages");
        for (int k = 0; k < Rules.HAZARD_KINDS; k++) y = unlockRow(g, pad, y, w, Rules.HAZARD_NAME[k], Progress.HAZARD_AT[k], progress.hazardOpen(k), "stages");
        for (int k = 0; k < Rules.ABILITIES; k++) y = unlockRow(g, pad, y, w, Rules.AB_NAME[k], Progress.ABILITY_AT[k], progress.abilityOpen(k), "stages");
        for (int k = 1; k < Rules.EDGES; k++) y = unlockRow(g, pad, y, w, "Edge: " + Rules.EDGE_NAME[k], Progress.EDGE_AT[k], progress.edgeOpen(k), "campaigns");
        y += 16 * d;
        ui.text("Badges", pad, y + 16 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 26 * d;
        List<Campaign> all = Campaign.all();
        for (int c = 0; c < all.size(); c++) {
            ui.textFit(all.get(c).title, pad, y + 18 * d, w * 0.45f, 14, progress.campaignOpen(c) ? Ui.TEXT : Ui.FAINT, Gfx.ALIGN_LEFT, true);
            for (int s = 1; s <= Rules.STAGES; s++) badge(pad + w - (Rules.STAGES - s) * 30 * d - 12 * d, y + 13 * d, 11 * d, progress.badge(Campaign.key(c, s)));
            y += 36 * d * ts;
        }
        y += 10 * d;
        StringBuilder tiers = new StringBuilder();
        for (int b = 1; b < Rules.BADGE.length; b++) tiers.append(b > 1 ? ", " : "").append(Rules.BADGE[b]).append(" ").append(Rules.badgeRange(b));
        ui.para("Badges by the share saved: " + tiers + ".", pad, y + 14 * d, w, Ui.T_SMALL, Ui.MUTED, false);
        endScroll(g, y0, y1);
        ui.hit(0, 0, ui.w, y0, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
    }

    private float unlockRow(Gfx g, float pad, float y, float w, String name, int at, boolean open, String unit) {
        float d = ui.d, ts = Math.max(1, ui.textScale);
        g.color(open ? Ui.GREEN : 0xFF3A4656);
        g.fillCircle(pad + 8 * d, y + 13 * d, 6 * d);
        if (!open) Ui.lock(g, pad + 8 * d, y + 13 * d, 3 * d, 0xFF9AA3AE);
        String when = at == 0 ? "from the start" : at + " " + unit;
        float vw = ui.tw(when, 12, false);
        ui.textFit(name, pad + 22 * d, y + 18 * d, w - vw - 34 * d, 14, open ? Ui.TEXT : Ui.MUTED, Gfx.ALIGN_LEFT, open);
        ui.text(when, pad + w, y + 18 * d, 12, open ? Ui.MUTED : Ui.LOCKED, Gfx.ALIGN_RIGHT, false);
        return y + 30 * d * ts;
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
        float content = (3 * 36 + 7 * 66 + 3 * 70 + 70 + 40) * d * ts;
        float y = scrollArea(g, y0, y1, content) + 4 * d;
        ui.text("Sound", pad + 4 * d, y + 22 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 32 * d;
        y += settingsRow(g, pad, y, w, audio.muted ? Icons.MUTE : Icons.SOUND, "Sound", audio.muted ? "Off: the game is silent" : "Gunfire, blasts, the town",
                !audio.muted, A_SOUND);
        y += sliderRow(g, pad, y, w, "Volume", audio.master, 0);
        y += sliderRow(g, pad, y, w, "Effects", audio.effects, 1);
        y += sliderRow(g, pad, y, w, "Ambience", audio.ambience, 2);
        y += settingsRow(g, pad, y, w, Icons.MUSTER, "Crowd noise", "Screams and the murmur of the town", crowdNoise, A_CROWD);
        y += 8 * d;
        ui.text("Feel and look", pad + 4 * d, y + 22 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
        y += 32 * d;
        y += settingsRow(g, pad, y, w, Icons.HAPTIC, "Vibration", "Placing, a breach, a warning, the end", vibrate, A_VIBRATE);
        y += settingsRow(g, pad, y, w, Icons.TEXT, "Larger text", "Bigger words everywhere", largeText, A_LARGE);
        y += settingsRow(g, pad, y, w, Icons.EYE, "Color-blind colors", "Zombies orange, ringed in black", colorBlind, A_CB);
        y += settingsRow(g, pad, y, w, Icons.HEAT, "Infection heat", "A red fog where zombies gather", heat, A_HEAT_SET);
        y += settingsRow(g, pad, y, w, Icons.FPS, "Show frame rate", "In the corner while playing", showFps, A_FPS);
        y += 8 * d;
        listButton(pad, y, w, 52 * d, "Take the tour again", "the first stage, with a guide", Ui.S_SECONDARY, true, A_TUTORIAL, 0, y0, y1);
        y += 66 * d;
        ui.text(Texts.NAME + " " + Texts.VERSION, ui.w / 2f, y + 10 * d, 12, Ui.MUTED, Gfx.ALIGN_CENTER, false);
        endScroll(g, y0, y1);
        ui.hit(0, 0, ui.w, y0, -1, 0);
        ui.hit(0, y1, ui.w, ui.h - y1, -1, 0);
        ui.iconButton(30 * d, ui.top + 32 * d, 20 * d, 1, false, A_BACK, 0);
        ui.button(pad, ui.h - ui.bottom - 74 * d, w, 56 * d, "Reset progress", "results, unlocks and the saved game", Ui.S_DANGER, true, A_RESET, 0);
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
                listButton(pad, y, w, 56 * d, "Take the tour", "a guided first stage", Ui.S_PRIMARY, true, A_TUTORIAL, 0, y0, y1);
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

    // ------------------------------------------------------------------ loading and the result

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
        float sy = im != null ? cy + 36 * d : cy - 30 * d, r = 18 * d;
        g.color(Ui.LINE);
        g.strokeCircle(cx, sy, r, 3.5f * d);
        for (int k = 0; k < 10; k++) {
            double a = time * 5.5 + k * 0.16;
            g.color(Ui.alpha(Ui.ACCENT, 0.15f + 0.85f * k / 9f));
            g.fillCircle(cx + (float) Math.cos(a) * r, sy + (float) Math.sin(a) * r, 2.2f * d);
        }
        ui.textFit("Loading " + loadingWhat, cx, sy + 50 * d, ui.w - 32 * d, Ui.T_H2, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        if (loadingThumb == -2) {
            String note = loadingNote;
            ui.textFit(note == null ? "" : note, cx, sy + 76 * d, ui.w - 32 * d, Ui.T_LABEL, Ui.MUTED, Gfx.ALIGN_CENTER, false);
            float share = loadingShare;
            if (share >= 0) {
                float bw = Math.min(ui.w - 80 * d, 280 * d);
                g.color(Ui.CARD);
                g.fillRoundRect(cx - bw / 2, sy + 90 * d, bw, 8 * d, 4 * d);
                g.color(Ui.ACCENT);
                g.fillRoundRect(cx - bw / 2, sy + 90 * d, Math.max(8 * d, bw * share), 8 * d, 4 * d);
            }
            ui.textFit(Places.ATTRIBUTION, cx, ui.h - ui.bottom - 90 * d, ui.w - 32 * d, Ui.T_TINY, Ui.FAINT, Gfx.ALIGN_CENTER, false);
            ui.button(cx - 90 * d, ui.h - ui.bottom - 76 * d, 180 * d, 50 * d, "Cancel", Ui.S_SECONDARY, A_CANCEL_LOAD, 0);
            return;
        }
        String tip = Texts.TIPS[(int) (time / 4) % Texts.TIPS.length];
        List<String> lines = ui.wrap(tip, Ui.T_LABEL, false, Math.min(ui.w - 64 * d, 340 * d));
        for (int k = 0; k < lines.size(); k++)
            ui.text(lines.get(k), cx, sy + 80 * d + k * ui.lineH(Ui.T_LABEL), Ui.T_LABEL, Ui.MUTED, Gfx.ALIGN_CENTER, false);
    }

    static String reasonText(Result r) {
        if (!r.won) {
            if (r.reason == Sim.END_TOO_FEW) return "Too few left alive";
            if (r.reason == Sim.END_SAVED_TOO_FEW) return "Cleared, but too few saved";
            if (r.reason == Sim.END_HAVENS_FELL) return "Every haven fell";
            return "Stage lost";
        }
        switch (r.reason) {
            case Sim.END_STRAGGLERS: return "The last stragglers collapsed";
            case Sim.END_LANDLOCKED: return "The horde was cut off";
            case Sim.END_TIME: return "The outbreak burned out";
            case Sim.END_HAVENS_FELL: return "Every haven fell, but enough were flown out";
            default: return "Every zombie destroyed";
        }
    }

    private void drawResult(Gfx g) {
        float d = ui.d, pad = 18 * d, w = ui.w - pad * 2, ts = Math.max(1, ui.textScale);
        Result b = result;
        float at = time - resultAt;
        g.color(Ui.BG);
        g.fillRect(0, 0, ui.w, ui.h);
        float y0 = ui.top, y1 = ui.h - 150 * d - ui.bottom;
        int units = b.unitKills == null ? 0 : b.unitKills.length;
        float y = scrollArea(g, y0, y1, (420 + Math.min(units, 40) * 24 + b.unlocks.size() * 24 + 120) * d * ts) + 40 * d;
        float tIn = Ui.easeOut(at / 0.4f);
        ui.textFit(b.won ? "Stage cleared" : "Stage lost", ui.w / 2f, y + (1 - tIn) * 10 * d, w, 26, Ui.alpha(b.won ? Ui.TEXT : 0xFFFF8A80, tIn),
                Gfx.ALIGN_CENTER, true);
        ui.textFit(reasonText(b) + "  ·  " + Play.clock(b.seconds), ui.w / 2f, y + 24 * d * ts, w, 13, Ui.MUTED, Gfx.ALIGN_CENTER, false);
        y += 50 * d * ts;
        // the badge, popping in
        float pop = Ui.easeBack(Math.max(0, Math.min(1, (at - 0.3f) / 0.4f)));
        if (b.badge > 0) {
            for (int k = 3; k >= 1; k--) {
                g.color(Ui.alpha(Rules.BADGE_COLOR[b.badge], 0.06f * Math.min(1, at)));
                g.fillCircle(ui.w / 2f, y + 34 * d, (40 + k * 18) * d);
            }
        }
        badge(ui.w / 2f, y + 34 * d, Math.max(0.01f, 30 * d * pop), b.badge);
        y += 80 * d;
        ui.textFit(b.badge > 0 ? Rules.BADGE[b.badge] : "No badge", ui.w / 2f, y, w, 18, b.badge > 0 ? Rules.BADGE_COLOR[b.badge] : Ui.MUTED,
                Gfx.ALIGN_CENTER, true);
        y += 30 * d * ts;
        float ct = Math.max(0, Math.min(1, (at - 0.4f) / 1.2f));
        String pct = Math.round(b.savedShare * 1000 * Ui.easeOut(ct)) / 10f + "%";
        ui.textFit(pct, ui.w / 2f, y + 10 * d, w, 40, Ui.TEXT, Gfx.ALIGN_CENTER, true);
        ui.textFit(Ui.thousands(b.saved) + " of " + Ui.thousands(b.population) + " people saved" + (b.ranked ? "" : "  ·  unranked"),
                ui.w / 2f, y + 32 * d * ts, w, 13, Ui.MUTED, Gfx.ALIGN_CENTER, true);
        y += 56 * d * ts;
        if (!b.unlocks.isEmpty()) {
            float nh = 40 * d + b.unlocks.size() * 24 * d * ts;
            ui.card(pad, y, w, nh, 0xFF2A2418);
            ui.textFit("Unlocked", pad + 14 * d, y + 26 * d, w - 28 * d, 14, Ui.STAR, Gfx.ALIGN_LEFT, true);
            float ly = y + 50 * d;
            for (String u : b.unlocks) {
                ui.textFit(u, pad + 14 * d, ly, w - 28 * d, 14, Ui.TEXT, Gfx.ALIGN_LEFT, true);
                ly += 24 * d * ts;
            }
            y += nh + 14 * d;
        }
        String[][] rows = {
                {"Alive at the end", Ui.thousands(b.alive)},
                {"Zombies destroyed", Ui.thousands(b.zombiesKilled)},
                {"Havens breached", Integer.toString(b.breaches)},
                {"People killed by your strikes", Ui.thousands(b.killedByUs)},
        };
        for (String[] r : rows) {
            float vw = ui.tw(r[1], 14, true);
            ui.textFit(r[0], pad, y + 18 * d, w - vw - 12 * d, 14, Ui.MUTED, Gfx.ALIGN_LEFT, false);
            ui.text(r[1], pad + w, y + 18 * d, 14, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += 28 * d * ts;
        }
        if (units > 0) {
            y += 10 * d;
            ui.text("Kills by unit", pad, y + 16 * d, 13, Ui.MUTED, Gfx.ALIGN_LEFT, true);
            y += 26 * d;
            for (int u = 0; u < Math.min(units, 40); u++) {
                String v = Ui.thousands(b.unitKills[u]);
                float vw = ui.tw(v, 13, true);
                ui.textFit((u + 1) + ". " + Rules.UNIT_NAME[b.unitKinds[u]], pad, y + 16 * d, w - vw - 12 * d, 13, Ui.BODY, Gfx.ALIGN_LEFT, false);
                ui.text(v, pad + w, y + 16 * d, 13, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
                y += 24 * d * ts;
            }
        }
        for (int a = 0; a < Rules.ABILITIES; a++) {
            if (b.abilityKills[a] == 0) continue;
            String v = Ui.thousands(b.abilityKills[a]);
            float vw = ui.tw(v, 13, true);
            ui.textFit(Rules.AB_NAME[a], pad, y + 16 * d, w - vw - 12 * d, 13, Ui.BODY, Gfx.ALIGN_LEFT, false);
            ui.text(v, pad + w, y + 16 * d, 13, Ui.TEXT, Gfx.ALIGN_RIGHT, true);
            y += 24 * d * ts;
        }
        endScroll(g, y0, y1);
        float by = ui.h - ui.bottom - 140 * d, bh = 56 * d, gap = 10 * d;
        boolean camp = !b.sc.free();
        boolean next = camp && b.won && b.sc.stage < Rules.STAGES;
        float half = (w - gap) / 2;
        ui.button(pad, by, half, bh, "Retry", "new outbreak", Ui.S_SECONDARY, true, A_RETRY, 0);
        if (next) ui.button(pad + half + gap, by, half, bh, "Next stage", Ui.S_PRIMARY, A_NEXT, 0);
        else ui.button(pad + half + gap, by, half, bh, "Replan", "keep your plan", Ui.S_PRIMARY, true, A_REPLAN_RESULT, 0);
        ui.button(pad, by + bh + gap, w, 52 * d, "Main menu", Ui.S_GHOST, A_TO_MENU, 0);
    }

    void resultAt(float seconds) {
        resultAt = time - seconds;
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
            case S_STAGE:
            case S_PICK: return 2;
            case S_LOADING:
            case S_PLAY: return 3;
            case S_RESULT: return 4;
            default: return 1;
        }
    }

    void go(int s) {
        if (s != screen) {
            toast = null;
            transDir = depth(s) >= depth(screen) ? 1 : -1;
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

    /** Builds the town (on a thread) and opens planning, with a plan to start from (or none). */
    void startPlanning(final Scenario sc, final Plan keep, final float[] flagsX, final float[] flagsY) {
        if (sc == null) {
            toast("This town's map is missing");
            return;
        }
        load(sc.townName(), sc.campaign, new Job() {
            Play made;

            void work() throws Exception {
                Town t = sc.buildTown();
                made = new Play(Game.this, sc, t, keep == null ? new Plan() : keep, null);
                if (flagsX != null) {
                    made.lastBreachX = flagsX;
                    made.lastBreachY = flagsY;
                }
            }

            void finish() {
                if (play != null) play.view.recycle();
                play = made;
                tutorial = null;
                if (sc.tutorial && keep == null && (tutorialAsked || !"done".equals(pf.pref("tutorial", "")))) tutorial = new Tutorial();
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

    /** The battle has started (Ready). */
    void started(Play p) {
        autosave();
    }

    /** Back to planning with the plan kept and a new outbreak (the attempt moves it). */
    void replan(Play p) {
        Scenario sc = p.sc.copy();
        sc.attempt++;
        float[] fx = new float[0], fy = new float[0];
        if (p.sim != null) {
            int n = Math.min(3, p.sim.breachMarks);
            fx = java.util.Arrays.copyOf(p.sim.breachX, n);
            fy = java.util.Arrays.copyOf(p.sim.breachY, n);
        }
        Plan keep = p.plan.copy();
        Town t = p.town;
        p.view.recycle();
        play = new Play(this, sc, t, keep, null);
        play.lastBreachX = fx;
        play.lastBreachY = fy;
        tutorial = null;
        go(S_PLAY);
        toast("Back to planning: your plan is kept, the outbreak will start elsewhere");
        autosave();
    }

    /** The battle is over: the result screen (and the result recorded). */
    void result(Play p) {
        Sim s = p.sim;
        Result r = new Result();
        r.sc = p.sc;
        r.won = s.outcome == Sim.WON;
        r.reason = s.endReason;
        r.population = s.startPop;
        r.saved = s.saved();
        r.savedShare = s.savedShare();
        r.alive = s.civs + s.evacuated;
        r.zombiesKilled = s.kills;
        r.killedByUs = s.killedByUs;
        r.breaches = s.breaches;
        r.seconds = s.tick * Sim.DT;
        r.badge = r.won ? Rules.badge(r.savedShare) : 0;
        r.unitKills = s.uKills.clone();
        r.unitKinds = s.uKind.clone();
        System.arraycopy(s.abKills, 0, r.abilityKills, 0, Rules.ABILITIES);
        r.ranked = p.sc.ranked();
        r.plan = p.plan.copy();
        int n = Math.min(3, s.breachMarks);
        r.breachX = java.util.Arrays.copyOf(s.breachX, n);
        r.breachY = java.util.Arrays.copyOf(s.breachY, n);
        r.unlocks = progress.record(p.sc, r.won, r.savedShare);
        saveProgress();
        result = r;
        tutorial = null;
        SaveIO.erase(pf, SaveIO.SLOT);
        refreshContinue();
        p.view.recycle();
        play = null;
        go(S_RESULT);
        resultAt(0);
        audio.ui(r.won ? Sfx.WIN : Sfx.LOSE, 0.9f, 1);
        haptic(r.won ? H_WIN : H_LOSE);
    }

    Result lastResult() {
        return result;
    }

    private void saveProgress() {
        try {
            progress.save(pf);
        } catch (java.io.IOException e) {
            toast("Couldn't save your progress: " + e.getMessage());
        }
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

    /** Saves the game in progress (planning or battle) to the slot. */
    public void autosave() {
        if (play == null) return;
        try {
            SaveIO.write(pf, SaveIO.SLOT, SaveIO.toBytes(play.sc, play.plan, play.sim));
        } catch (java.io.IOException e) {
            toast("Couldn't save: " + e.getMessage());
        }
    }

    /** The saved game's title for the menu's Continue line, or null if there's none to continue. */
    String continueTitle() {
        return continueInfo;
    }

    private void refreshContinue() {
        continueInfo = null;
        if (!SaveIO.exists(pf, SaveIO.SLOT)) return;
        try {
            SaveIO.Loaded l = SaveIO.header(SaveIO.readGood(pf, SaveIO.SLOT, SaveIO.GAME));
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
                    l = SaveIO.fromBytes(SaveIO.readGood(pf, SaveIO.SLOT, SaveIO.GAME));
                } catch (Exception e) {
                    throw new java.io.IOException("Couldn't load the game: " + e.getMessage());
                }
                made = new Play(Game.this, l.scenario, l.town, l.plan, l.sim);
            }

            void finish() {
                play = made;
                tutorial = null;
                go(S_PLAY);
                if (l.sim != null) toast("Paused: pick a speed to carry on");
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
            else unhandled++;
            return;
        }
        switch (id) {
            case A_CONTINUE: continueGame(); break;
            case A_CAMPAIGNS: go(campaignsScreen()); break;
            case A_VIEW:
                pf.setPref("campaigns.view", arg == 1 ? "list" : "map");
                go(arg == 1 ? S_CAMPAIGNS : S_WORLD);
                break;
            case A_PIN:
                if (screen == S_PICK && pickWorld != null) {
                    World.Pin p = pickWorld.pins.get(arg);
                    List<Maps.Entry> maps = Maps.list();
                    for (int k = 0; k < maps.size(); k++) if (maps.get(k).id == p.mapId) fTown = k;
                    saveFree();
                    go(S_FREE);
                    break;
                }
                if (world != null) {
                    world.padBottom = pinCardHeight();
                    world.select(world.sel == arg ? -1 : arg, time);
                    pinAt = time;
                }
                break;
            case A_PIN_CLOSE: if (world != null) world.select(-1, time); break;
            case A_FREE: go(S_FREE); break;
            case A_UNLOCKS: go(S_UNLOCKS); break;
            case A_SETTINGS: go(S_SETTINGS); break;
            case A_HELP:
                helpFromGame = false;
                helpTab = 0;
                go(S_HELP);
                break;
            case A_BACK: back(); break;
            case A_STAGE: {
                int ci = arg / 10, s = arg % 10;
                if (!progress.stageOpen(ci, s)) {
                    toast(progress.campaignOpen(ci) ? "Clear stage " + (s - 1) + " first" : Progress.campaignRequirement(ci));
                    break;
                }
                campaign = ci;
                stage = s;
                go(S_STAGE);
                break;
            }
            case A_PLAN: {
                int ci = arg / 10, s = arg % 10;
                if (progress.stageOpen(ci, s)) startPlanning(stageScenario(ci, s), null, null, null);
                else toast("That stage isn't open yet");
                break;
            }
            case A_DIFF:
                if (arg > 0 && !progress.hardOpen()) {
                    toast("Hard and Brutal open when you clear a campaign");
                    break;
                }
                difficulty = arg;
                pf.setPref("difficulty", Integer.toString(arg));
                break;
            case A_ADAPTIVE:
                adaptive = arg == 1;
                pf.setPref("adaptive", Boolean.toString(adaptive));
                break;
            case A_FREE_ROW: freeRow(arg); break;
            case A_RULES_RESET:
                java.util.Arrays.fill(rules, 0);
                saveFree();
                break;
            case A_FREE_PLAN: startPlanning(freeScenario(), null, null, null); break;
            case A_PICK:
                pickWorld = null; // made afresh: places fetched since show as pins
                go(S_PICK);
                break;
            case A_DOWNLOAD:
                if (pickWorld != null && pickWorld.picked) {
                    String why = Places.refusal(pickWorld.pickLat, pickWorld.pickLon);
                    if (why != null) toast(why);
                    else download(pickWorld.pickLat, pickWorld.pickLon);
                }
                break;
            case A_CANCEL_LOAD:
                cancelDownload();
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
            case A_CROWD:
                crowdNoise = !crowdNoise;
                audio.crowd = crowdNoise;
                pf.setPref("crowd", Boolean.toString(crowdNoise));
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
                startPlanning(stageScenario(0, 1), null, null, null);
                break;
            case A_SKIP_ANIM: skipAnimations(); break;
            case A_RESET:
                confirm = "Reset all your progress? " + progress.stagesCleared() + " stages cleared, every badge and unlock "
                        + "will be gone, and the saved game deleted.";
                confirmAction = A_RESET;
                confirmAt = time;
                break;
            case A_YES:
                confirm = null;
                if (arg == A_RESET) {
                    progress.clear();
                    Progress.erase(pf);
                    SaveIO.erase(pf, SaveIO.SLOT);
                    refreshContinue();
                    toast("Progress reset");
                }
                break;
            case A_NO: confirm = null; break;
            case A_TAB:
                helpTab = arg;
                scroll = 0;
                break;
            case A_RETRY: {
                Scenario sc = result.sc.free() ? freeScenarioLike(result.sc) : stageScenario(result.sc.campaign, result.sc.stage);
                if (sc != null) sc.attempt = result.sc.attempt + 1;
                startPlanning(sc, result.plan.copy(), result.breachX, result.breachY);
                break;
            }
            case A_REPLAN_RESULT: {
                Scenario sc = result.sc.copy();
                sc.attempt++;
                startPlanning(sc, result.plan.copy(), result.breachX, result.breachY);
                break;
            }
            case A_NEXT:
                campaign = result.sc.campaign;
                stage = Math.min(Rules.STAGES, result.sc.stage + 1);
                go(S_STAGE);
                break;
            case A_TO_MENU: go(S_MENU); break;
            default:
                unhandled++;
        }
    }

    /** A free play game again: the same scenario, its unlocks brought up to date. */
    private Scenario freeScenarioLike(Scenario s) {
        Scenario c = s.copy();
        progress.applyTo(c);
        return c;
    }

    // ------------------------------------------------------------------ back and pause

    public boolean back() {
        if (confirm != null) {
            confirm = null;
            return true;
        }
        switch (screen) {
            case S_MENU: return false;
            case S_LOADING:
                if (loadingThumb == -2) cancelDownload();
                return true;
            case S_PLAY:
                if (tutorial != null && tutorial.active() && play != null && !play.menuOpen) {
                    tutorial.step = Tutorial.DONE;
                    tutorialDone(true);
                    return true;
                }
                return play == null || play.back();
            case S_STAGE: go(campaignsScreen()); return true;
            case S_WORLD:
                if (world != null && world.sel >= 0) {
                    world.select(-1, time);
                    return true;
                }
                go(S_MENU);
                return true;
            case S_PICK:
                if (pickWorld != null && pickWorld.picked) {
                    pickWorld.picked = false;
                    return true;
                }
                go(S_FREE);
                return true;
            case S_HELP:
                if (helpFromGame && play != null) {
                    helpFromGame = false;
                    go(S_PLAY);
                    return true;
                }
                go(S_MENU);
                return true;
            default:
                go(S_MENU);
                return true;
        }
    }

    /**
     * Cancel on the download's loading screen: the connection is dropped and the job abandoned (whatever it finishes
     * is thrown away), and the pick screen is back at once, without waiting for the network.
     */
    void cancelDownload() {
        jobCancel = true;
        if (fetch != null) fetch.cancel();
        fetch = null;
        if (screen == S_LOADING && loadingThumb == -2) {
            job = null;
            go(pickWorld != null ? S_PICK : S_FREE);
            toast("Cancelled");
        }
    }

    /** Should the screen stay on (planning or a battle, or loading one)? The rest of the time it may sleep. */
    public boolean keepScreenOn() {
        return screen == S_PLAY || screen == S_LOADING && loadingThumb != -2;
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
        if (play != null && play.drawing) play.cancelDrag();
        dragging = pinching = mapDrawing = trayDragging = multi = false;
        downTarget = null;
        sliding = -1;
        ui.pressX = ui.pressY = -1;
    }

    private boolean mapScreen() {
        return screen == S_PLAY && play != null && !play.menuOpen && !play.loadoutOpen && !play.readyWarn && confirm == null;
    }

    private World activeWorld() {
        if (confirm != null) return null;
        if (screen == S_WORLD) return world;
        if (screen == S_PICK) return pickWorld;
        return null;
    }

    private boolean worldDrag() {
        return downTarget == null || downTarget[0] == A_PIN;
    }

    /** Is a target one of the sideways trays (tools, abilities)? */
    private static boolean trayTarget(int[] t) {
        return t != null && (t[0] == Play.A_TOOL || t[0] == Play.A_ABILITY || t[0] == Play.A_LOCKED || t[0] == Play.A_DETONATE);
    }

    public void touch(int action, int id, float x, float y) {
        float d = ui.d;
        if (action == CANCEL) {
            resetTouches();
            return;
        }
        World wm = activeWorld();
        if (action == DOWN) {
            int slot = pid[0] < 0 ? 0 : pid[1] < 0 ? 1 : -1;
            if (slot < 0) return;
            pid[slot] = id;
            px[slot] = sx0[slot] = x;
            py[slot] = sy0[slot] = y;
            if (slot == 0 && pid[1] < 0) {
                moveAt = System.nanoTime();
                velX = velY = 0;
                if (play != null && play.drawing) play.cancelDrag(); // (a drag whose finger never came up)
                dragging = mapDrawing = trayDragging = multi = false;
                downTarget = ui.find(x, y);
                downOnButton = downTarget != null;
                ui.pressX = x;
                ui.pressY = y;
                if (mapScreen()) play.view.hold();
                if (wm != null) wm.hold();
                if (downTarget != null && downTarget[0] == A_SLIDER) {
                    sliding = downTarget[1];
                    setSlider(sliding, x);
                }
            } else {
                // a second finger: whatever the first was drawing is given up, and until every finger is up this
                // gesture only pans and zooms
                if (play != null && play.drawing) play.cancelDrag();
                mapDrawing = trayDragging = false;
                multi = true;
                pinching = mapScreen() || wm != null;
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
            if (multi) {
                if (!pinching) return;
                if (pid[0] < 0 || pid[1] < 0) {
                    // one finger left of a pinch: it pans
                    if (wm != null) wm.pan(x - ox, y - oy);
                    else if (mapScreen()) play.view.pan(x - ox, y - oy);
                    return;
                }
                float od = dist(slot == 0 ? ox : px[0], slot == 0 ? oy : py[0], slot == 1 ? ox : px[1], slot == 1 ? oy : py[1]);
                float nd = dist(px[0], py[0], px[1], py[1]);
                if (wm != null) {
                    if (od > 1 && nd > 1) wm.zoomAt(nd / od, (px[0] + px[1]) / 2, (py[0] + py[1]) / 2, d);
                    wm.pan((x - ox) / 2, (y - oy) / 2);
                    return;
                }
                if (!mapScreen()) return;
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
                if (mapScreen() && !downOnButton && play.wantsDrag()) {
                    mapDrawing = true;
                    play.dragStart(sx0[0], sy0[0]);
                } else if (mapScreen() && trayTarget(downTarget)) trayDragging = true;
            }
            if (dragging) {
                long now = System.nanoTime();
                float mdt = (now - moveAt) / 1e9f;
                moveAt = now;
                if (mdt > 0.0005f) {
                    velX = velX * 0.5f + (x - ox) / mdt * 0.5f;
                    velY = velY * 0.5f + (y - oy) / mdt * 0.5f;
                }
                if (mapDrawing) play.dragMove(x, y);
                else if (trayDragging) play.trayDrag(x - ox);
                else if (mapScreen() && !downOnButton) play.view.pan(x - ox, y - oy);
                else if (wm != null) {
                    if (worldDrag()) wm.pan(x - ox, y - oy);
                } else if (!mapScreen() && screen != S_PLAY) scroll -= y - oy;
            }
            return;
        }
        // UP
        pid[slot] = -1;
        if (multi) {
            if (play != null && play.drawing) play.cancelDrag();
            if (pid[0] < 0 && pid[1] < 0) {
                // the last finger of a pinch: back to normal, nothing tapped or drawn
                multi = pinching = dragging = mapDrawing = trayDragging = false;
                downTarget = null;
                sliding = -1;
                ui.pressX = ui.pressY = -1;
            } else if (slot == 0) {
                pid[0] = pid[1];
                px[0] = px[1];
                py[0] = py[1];
                sx0[0] = px[0];
                sy0[0] = py[0];
                pid[1] = -1;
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
        if (mapDrawing) {
            mapDrawing = false;
            dragging = false;
            if (play != null) play.dragEnd(x, y);
            if (tutorial != null && tutorial.active() && play != null) tutorial.changed(play);
            return;
        }
        if (dragging) {
            dragging = false;
            trayDragging = false;
            boolean recent = (System.nanoTime() - moveAt) / 1e9f < 0.08f;
            if (mapScreen() && !downOnButton && recent && Math.abs(velX) + Math.abs(velY) > 120 * d)
                play.view.fling(Math.max(-6000 * d, Math.min(6000 * d, velX)), Math.max(-6000 * d, Math.min(6000 * d, velY)));
            if (wm != null && worldDrag() && recent && Math.abs(velX) + Math.abs(velY) > 120 * d)
                wm.fling(Math.max(-6000 * d, Math.min(6000 * d, velX)), Math.max(-6000 * d, Math.min(6000 * d, velY)));
            return;
        }
        int[] t = ui.find(x, y);
        if (t != null && downTarget != null && t[0] == downTarget[0] && t[1] == downTarget[1]) {
            if (t[0] >= 0) action(t[0], t[1]);
            return;
        }
        if (t == null && downTarget == null && wm != null) {
            long now = System.nanoTime();
            if (now - lastTapAt < 300_000_000L && dist(x, y, lastTapX, lastTapY) < 30 * d) {
                wm.zoomSmooth(2, x, y, d);
                lastTapAt = 0;
                return;
            }
            lastTapAt = now;
            lastTapX = x;
            lastTapY = y;
            if (wm.pickMode) {
                wm.pickLat = wm.lat(y);
                wm.pickLon = wm.lon(x);
                wm.picked = true;
                String why = Places.refusal(wm.pickLat, wm.pickLon);
                if (why != null) toast(why);
            } else if (wm.sel >= 0) wm.select(-1, time);
            return;
        }
        if (t == null && downTarget == null && mapScreen()) {
            long now = System.nanoTime();
            boolean idle = play.tool < 0 && play.ability < 0 && play.selB < 0 && play.selGroup < 0 && play.selHaven < 0 && play.selWall < 0;
            if (idle && now - lastTapAt < 300_000_000L && dist(x, y, lastTapX, lastTapY) < 30 * d) {
                play.view.zoomSmooth(2, x, y);
                lastTapAt = 0;
                return;
            }
            lastTapAt = idle ? now : 0;
            lastTapX = x;
            lastTapY = y;
            play.tapMap(x, y);
            if (tutorial != null && tutorial.active()) tutorial.changed(play);
        }
    }

    public void wheel(float amount, float x, float y) {
        World wm = activeWorld();
        if (mapScreen()) play.view.zoomSmooth((float) Math.pow(1.25, amount), x, y);
        else if (wm != null) wm.zoomSmooth((float) Math.pow(1.25, amount), x, y, ui.d);
        else scroll -= amount * 60 * ui.d;
    }

    static int floorMod(int a, int b) {
        int m = a % b;
        return m < 0 ? m + b : m;
    }

    private static float dist(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
