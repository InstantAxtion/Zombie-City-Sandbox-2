package com.instantaxtion.zcs2;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * The game as the player meets it: the menus, the new game screen, the running game with its tools and HUD, the
 * pause menu, saves, and the after-action report. Platform-free: Android (and the desktop) hand it frames,
 * touches and keys.
 */
public final class Game {
    static final int S_MENU = 0, S_NEW = 1, S_LOADING = 2, S_PLAY = 3, S_PAUSE = 4, S_SETTINGS = 5, S_REPORT = 6,
            S_RADIO = 7, S_HELP = 8, S_NOTES = 9, S_SLOTS = 10, S_EDITOR = 11, S_TIMELAPSE = 12, S_REPLAYS = 13,
            S_PLAYERS = 14, S_HANDOFF = 15, S_OPS = 16;
    /** Game seconds per real second. From 60 up it's strategic fast-forward: an hour, six hours, a day a second. */
    static final int[] SPEEDS = {1, 2, 4, 8, 16, 60, 360, 1440};
    static final String[] SPEED_NAMES = {"1x", "2x", "4x", "8x", "16x", "1h/s", "6h/s", "1d/s"};

    final Platform pf;
    final Settings settings = new Settings();
    final Ui ui = new Ui();
    final Camera cam = new Camera();
    /** Hold the base: its choices, HUD, palettes, tips and report (BaseScreens). */
    final BaseScreens baseUi = new BaseScreens(this);
    /** Scenarios, challenges, medals and records, side missions (Ops). */
    final OpsScreens opsUi = new OpsScreens(this);
    final PlanScreens planUi = new PlanScreens(this);
    /** The New Game screen's choice: start any game with a planning phase (Plan). */
    boolean ngPlan;
    /** What's heard (and the captions, vibration and screen shake that go with it): reads the world, never changes it. */
    final AudioDirector audio;
    Content content;
    World w;
    WorldView view;
    int screen = S_MENU, back = S_MENU;
    boolean paused;
    int speedIdx;
    private double acc;
    String error;

    // new game choices
    /** ngSize indexes Nation.SIZES (the menu: State, Country, Large country); the Country is the default. */
    int ngMode, ngScenario, ngPreset, ngSize = 1;
    /**
     * A map size the menu doesn't offer, picked by a challenge code: today's RegionGen maps (1,536-3,072 tiles, kept
     * as quick test maps) or the small 8,192 test nation; 0 for the menu's size.
     */
    int ngNational;

    /** The first of the labels that fits a button of width w (dp) at the smallest text size, whole. */
    String firstFit(Gfx g, float w, float textDp, String... labels) {
        for (String l : labels) if (g.textWidth(l, ui.dp(textDp), true) <= w - ui.dp(10)) return l;
        return labels[labels.length - 1];
    }

    /** The heap the Large country needs (its sectors, chunk cache and pictures); below it the menu skips it. */
    static final long LARGE_NEEDS = 400L << 20;

    /** Whether the menu's size i can be played on this device. */
    boolean sizeOffered(int i) {
        return Nation.SIZES[i] != 36864 || pf.maxMemory() >= LARGE_NEEDS;
    }

    /** The map side the New Game screen will build. */
    int ngMapSize() {
        if (ngReal()) {
            RealMap.Entry e = RealMap.find(ngSeed);
            return e != null ? e.side : 1024;
        }
        return ngNational > 0 ? ngNational : Nation.SIZES[ngSize];
    }

    /** A real place picked (RealMap: the preset says so, the seed is the map's id). */
    boolean ngReal() {
        return ngPreset == RealMap.PRESET;
    }

    /** The map's kind for the menu: the preset's name, or the real place's. */
    String ngTypeName() {
        String real = RealMap.nameOf(ngPreset, ngSeed);
        return real != null ? real : Data.presetName(ngPreset);
    }

    String ngSizeName() {
        if (ngReal()) return "Real place";
        if (ngNational > 0) {
            for (int i = 0; i < RegionGen.SIZES.length; i++) if (RegionGen.SIZES[i] == ngNational) return "Test map " + ngNational;
            return "Test nation";
        }
        return Nation.SIZE_NAMES[ngSize];
    }

    /** The menu's size with its width, for the size button. */
    String ngSizeLabel() {
        if (ngReal()) return String.format(java.util.Locale.US, "%.1f km (real place)", ngMapSize() * RealMap.M_PER_TILE / 1000f);
        if (ngNational > 0) return ngSizeName();
        return Nation.SIZE_NAMES[ngSize] + " " + Math.round(Nation.SIZES[ngSize] / Nation.KM) + " km";
    }
    /** The role picked on the New Game screen (-1 = the scenario's own). */
    int ngRole = -1;
    /** A replay being watched (the world is fed its recorded inputs), or null. */
    Replay replay;
    final DirectorScreens dir = new DirectorScreens(this);
    /** The guided first game and the first-time tips (drawn over the screens, see the tutorial's hooks below). */
    final Tutorial tut = new Tutorial(this);
    /** The scenario editor's custom scenarios file. */
    static final String CUSTOM = "custom_scenarios.ini";
    boolean customContent;
    long ngSeed;
    private volatile Region preview;
    /** A real-scale map's preview: its coarse layer (no tiles are made for the preview). */
    private volatile Nation previewNation;
    private GImage previewImg;
    private volatile boolean previewBusy;
    private long previewKey = -1;

    // loading
    private volatile World loaded;
    private volatile String loadingText = "";
    private volatile Throwable loadError;
    /** Which load is current: a load cancelled with back (or superseded) finds it changed and throws its result away. */
    private volatile int loadGen;
    /** The screen to go back to if a load is cancelled. */
    private int loadingFrom = S_MENU;
    /** The preview failed for this key: don't try again every frame. */
    private volatile long previewFailed = -1;
    private volatile Thread previewThread;

    // things handed to the game's thread (answers typed into dialogs arrive on the UI thread)
    private final java.util.ArrayDeque<Runnable> inbox = new java.util.ArrayDeque<Runnable>();
    /** True while the world is stepping: an exception then may leave it half-changed, so it isn't autosaved. */
    private boolean stepping;
    /** Real seconds since the last autosave while playing. */
    private float sinceAutosave;
    static final float AUTOSAVE_EVERY = 180;
    /** The fast-forward the device actually reached, in game seconds per real second (smoothed). */
    private float achieved;

    // tools
    String tool = "look";
    int zType = -1; // -1 = mixed
    int brush = 10;
    String placeUnit = "patrol", placeVehicle;
    /** A squad from content.ini's list to place (Police and Army tools), or null. */
    String placeTemplate;
    /** Each placing tool's open category (officers, vehicles, squads; defences, ground, people). */
    final java.util.HashMap<String, String> palCat = new java.util.HashMap<String, String>();
    /** The Build tool's choice: "bd:mg", "bd:road", "bu:civilian", "bv:bus"... */
    String buildItem = "bd:barricade";
    /** The Clear tool: "brush" (drag the dead away) or "town" (tap a town: its counted dead go). */
    String eraseMode = "brush";
    /** What a tap does with a squad picked in the Order tool: move, route, fall, cordon, clear, escort. */
    String orderMode = "move";
    /** A route being laid down (x, y pairs), and a cordon's first end. */
    final java.util.ArrayList<Float> routePts = new java.util.ArrayList<Float>();
    float cordonAX = -1, cordonAY;
    /** A formation's order in the Order tool (Orders.FP_*; 0 = move and hold). */
    int fpMode;
    /** A vehicle under the player's orders (Order tool), and what a tap sends it to do (Orders.VO_*). */
    int ordVeh = -1, vehMode = Orders.VO_GO;
    /** The rules sheet over the New Game screen or the pause menu, and the rules picked for a new game. */
    boolean rulesSheet;
    final int[] ngRules = Rules.DEFAULTS.clone();
    /** Stakes for the new game: 0 off, else Stakes.EASY..HARD + 1 (Normal by default). */
    /** The difficulty picked on the New Game screen, or -1 for the role's own: off for God (a sandbox), Normal for the rest. */
    int ngStakesPick = -1;

    int ngStakesDefault() {
        return chosenRole() == Roles.GOD ? 0 : 2;
    }

    int ngStakes() {
        return ngStakesPick >= 0 ? ngStakesPick : ngStakesDefault();
    }
    static final String[] STAKES_CHOICES = {"Off (pure sandbox)", "Easy", "Normal", "Hard"};
    /** The last frame's drawing surface (the palette's rows wrap by their labels' widths). */
    private Gfx lastG;
    boolean hideUi;
    /** The offset of the screen's list this frame (the main scroller's position, read once at the frame's start). */
    float scroll;

    // ------------------------------------------------------------------ scrolling (one Scroller for every list)

    /** The full-screen lists (settings, help, the report...) and the New Game cards share this one. */
    final Scroller mainScroll = newScroller();
    private final java.util.ArrayList<Scroller> scrollers = new java.util.ArrayList<Scroller>();
    private final java.util.HashMap<String, Scroller> namedScroll = new java.util.HashMap<String, Scroller>();
    // the scrolling areas drawn last frame: which scroller, where, which way (topmost last); a null scroller blocks
    private Scroller[] areaS = new Scroller[32];
    private float[] areaR = new float[32 * 4];
    private boolean[] areaH = new boolean[32];
    private int areaN;
    // the gesture: the lists under the finger, the one it drags, and whether the touch caught a fling
    private Scroller gestV, gestH, gestActive;
    private boolean gestHoriz, gestCaught;
    /** For tests: a clock (seconds) for touch samples instead of the real one; negative for the real one. */
    double fakeClock = -1;
    /** When the touch being handled happened (seconds), if the platform says; negative for now. */
    public double touchAt = -1;

    private Scroller newScroller() {
        Scroller s = new Scroller();
        if (scrollers == null) return s; // (mainScroll, made before the list)
        scrollers.add(s);
        return s;
    }

    /** The scroller kept under this name (a sheet, a strip, an editor tab), made the first time. */
    Scroller scroller(String key) {
        Scroller s = namedScroll.get(key);
        if (s == null) {
            s = newScroller();
            s.density(ui.d);
            namedScroll.put(key, s);
        }
        return s;
    }

    /** Says that this scroller scrolls this area this frame (drawn after what's beneath it). */
    void scrollArea(Scroller s, float x, float y, float wdt, float h, boolean horizontal) {
        if (areaN == areaS.length) {
            areaS = java.util.Arrays.copyOf(areaS, areaN * 2);
            areaR = java.util.Arrays.copyOf(areaR, areaN * 8);
            areaH = java.util.Arrays.copyOf(areaH, areaN * 2);
        }
        areaS[areaN] = s;
        areaH[areaN] = horizontal;
        int k = areaN * 4;
        areaR[k] = x;
        areaR[k + 1] = y;
        areaR[k + 2] = wdt;
        areaR[k + 3] = h;
        areaN++;
    }

    /** Nothing beneath this area scrolls (a sheet over a list). */
    void scrollBlock(float x, float y, float wdt, float h) {
        scrollArea(null, x, y, wdt, h, false);
        scrollArea(null, x, y, wdt, h, true);
    }

    /** The topmost scroller of this direction under a point, from the last frame, or null. */
    private Scroller scrollAt(float x, float y, boolean horizontal) {
        for (int i = areaN - 1; i >= 0; i--) {
            if (areaH[i] != horizontal) continue;
            int k = i * 4;
            if (x >= areaR[k] && y >= areaR[k + 1] && x < areaR[k] + areaR[k + 2] && y < areaR[k + 1] + areaR[k + 3]) return areaS[i];
        }
        return null;
    }

    /** A new screen's list starts at its top. */
    void resetScroll() {
        mainScroll.max = Math.max(mainScroll.max, 0);
        mainScroll.set(0);
        scroll = 0;
    }

    /** The full-screen list's length (screens drawn by DirectorScreens set it this way). */
    void setScrollMax(float m) {
        maxScroll = Math.max(0, m);
    }

    private double clock() {
        return fakeClock >= 0 ? fakeClock : touchAt >= 0 ? touchAt : System.nanoTime() / 1e9;
    }

    /** For tests: is any list still moving by itself? */
    boolean scrolling() {
        for (Scroller s : scrollers) if (s.moving() || s.dragging()) return true;
        return mainScroll.moving() || mainScroll.dragging();
    }
    boolean saving; // the slots screen is for saving (else loading)

    // touch
    private final float[] px = new float[10], py = new float[10];
    private final boolean[] down = new boolean[10];
    private int pointers;
    private float downX, downY, lastPaintX, lastPaintY;
    private long downT;
    private boolean pinched, toUi, moved;
    private float pinchDist, pinchMidX, pinchMidY;

    // survivor joystick
    private int joyPtr = -1;
    private float joyCX, joyCY;

    // inspector
    int inspEnt = -1, inspVeh = -1, inspFac = -1, inspSettle = -1;
    /** A ferry tapped (its sheet: Ferries.sheet), or -1. */
    int inspFerry = -1;
    /** National maps: a building (Region's id or a chunk's encoded one) or a district (8x8 sectors) tapped, or -1. */
    int inspBuilding = -1, inspDistrict = -1;
    Squads.Squad inspSquad;
    /** Squads selected together (Select group): a Move order goes to all of them. */
    final java.util.ArrayList<Squads.Squad> group = new java.util.ArrayList<Squads.Squad>();

    /** How many squads are selected with this one (1: just it). */
    int groupOf(Squads.Squad s) {
        if (!group.contains(s)) return 1;
        int n = 0;
        for (Squads.Squad g : group) if (g.alive) n++;
        return Math.max(1, n);
    }
    Forces.Formation inspFormation;
    private float msgT;
    String msg;
    private float fps, frameAcc;
    private int frames;
    private boolean ended;
    private float prevZoom = 0.6f, prevX, prevY;

    /** The frame-time watchdog: lowers the detail on a phone that can't keep up. */
    final FrameWatch watch = new FrameWatch();

    /** Under this much heap the New Game screen starts on the State map rather than the Country. */
    static final long SMALL_HEAP = 240L << 20;

    public Game(Platform pf) {
        this.pf = pf;
        settings.load(pf);
        if (pf.maxMemory() < SMALL_HEAP) ngSize = 0; // (an old or small phone: the smaller country to start with)
        audio = new AudioDirector(pf);
        try {
            // the built-in content first (its data sections stay in use where a mod has none of its own)...
            InputStream in = pf.openAsset("content.ini");
            content = Content.load(in);
            in.close();
        } catch (Exception e) {
            error = "Couldn't read the game's content: " + e;
        }
        if (content != null && pf.exists("content.ini")) {
            // ...then a content.ini in the app's own files replaces it (modding); one that can't be read is left out,
            // and Settings says why
            try {
                InputStream in = pf.openRead("content.ini");
                Content mod = Content.load(in);
                in.close();
                content = mod;
                customContent = true;
            } catch (Exception e) {
                dir.modMsg = "Your content.ini couldn't be read, so the built-in one is in use. " + e.getMessage();
                try {
                    InputStream in = pf.openAsset("content.ini");
                    content = Content.load(in);
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
        loadCustomScenarios();
        RealMap.scan(pf); // the real places: bundled, and imported from Settings
        ngSeed = System.currentTimeMillis() % 1000000;
        audio.applySettings(settings);
        WorldView.palette(settings.colourBlind);
        statsOpen = Boolean.parseBoolean(pf.pref("statsOpen", "false"));
    }

    void loadCustomScenarios() {
        if (content == null || !pf.exists(CUSTOM)) return;
        try {
            InputStream in = pf.openRead(CUSTOM);
            content.addScenarios(in, true);
            in.close();
        } catch (Exception e) {
            toast("Couldn't read your scenarios");
        }
    }

    float d() {
        float[] scale = {0.85f, 1f, 1.15f, 1.3f};
        return pf.density() * scale[Math.max(0, Math.min(scale.length - 1, settings.uiSize))];
    }

    // ------------------------------------------------------------------ frame

    /** Runs r on the game's thread before the next frame. Safe to call from any thread. */
    public void post(Runnable r) {
        synchronized (inbox) {
            inbox.add(r);
        }
    }

    private void runPosted() {
        for (int n = 0; n < 64; n++) {
            Runnable r;
            synchronized (inbox) {
                r = inbox.poll();
            }
            if (r == null) return;
            r.run();
        }
    }

    /** Asks for text; the answer is handed to the game's thread (the dialog's answer may come on the UI thread). */
    void ask(String title, String current, final Platform.TextAnswer answer) {
        pf.askText(title, current, answer == null ? null : new Platform.TextAnswer() {
            public void answer(final String text) {
                post(new Runnable() {
                    public void run() {
                        answer.answer(text);
                    }
                });
            }
        });
    }

    public void frame(Gfx g, float dt) {
        try {
            frameInner(g, dt);
        } catch (Throwable t) {
            crashed(t);
        }
    }

    /**
     * Something threw during a frame. The game keeps running: it says what went wrong and offers the menu. The
     * world is autosaved first unless it was in the middle of a step (then the last good autosave is kept).
     */
    public void crashed(Throwable t) {
        t.printStackTrace();
        boolean wasStepping = stepping;
        stepping = false;
        if (error != null) return;
        String where = "";
        StackTraceElement[] st = t.getStackTrace();
        if (st.length > 0) where = " (" + st[0].getFileName() + ":" + st[0].getLineNumber() + ")";
        String saved = "";
        if (w != null && !wasStepping && screen != S_LOADING && replay == null && !tut.owns(w)) {
            try {
                saveTo("autosave");
                saved = " The game was saved: Continue picks it up.";
            } catch (Throwable ignored) {
            }
        } else if (w != null && pf.exists("autosave.sav")) saved = " Continue goes back to the last autosave.";
        error = "Something went wrong: " + t + where + "." + saved;
        crashedWorld = true;
    }

    /** The save the error screen is about when it's from an older version (offered for deleting), else null. */
    private String tooOld;

    private static String saveTitle(String file) {
        String base = file == null ? "" : file.endsWith(".sav") ? file.substring(0, file.length() - 4) : file;
        return base.equals("autosave") ? "\"Autosave\"" : base.startsWith("slot") ? "in slot " + base.substring(4) : "\"" + base + "\"";
    }

    /** The error screen came from a crash in a running game (the world may not be trustworthy). */
    private boolean crashedWorld;

    /** Leaves the error screen for the menu. */
    private void clearError() {
        error = null;
        tooOld = null;
        loadError = null;
        loaded = null;
        if (crashedWorld) closeWorld();
        crashedWorld = false;
        screen = S_MENU;
        resetScroll();
    }

    private void errorScreen(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xFF101318);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(16);
        g.color(Ui.ACCENT);
        g.text(content == null ? "The game can't start" : tooOld != null ? "An older save" : "Something went wrong", m, ui.dp(48), ui.dp(18), Gfx.ALIGN_LEFT, true);
        ui.wrap(error, m, ui.dp(80), W - m * 2, ui.dp(14), Ui.TEXT, 20);
        float bw = Math.min(W - m * 2, ui.dp(320)), bh = ui.dp(50);
        if (content == null) ui.bigButton("quit", (W - bw) / 2, H - bh - ui.dp(40), bw, bh, "Quit", Ui.ACCENT);
        else if (tooOld != null) {
            ui.bigButton("olddelete", (W - bw) / 2, H - bh * 2 - ui.dp(52), bw, bh, "Delete it", Ui.ACCENT);
            ui.bigButton("errmenu", (W - bw) / 2, H - bh - ui.dp(40), bw, bh, "Keep it", Ui.LINE);
        }
        else ui.bigButton("errmenu", (W - bw) / 2, H - bh - ui.dp(40), bw, bh, "Back to the menu", Ui.ACCENT);
    }

    private void frameInner(Gfx g, float dt) {
        lastG = g;
        runPosted();
        // a phone that can't keep up: the detail comes down a step (FrameWatch), unless the player said not to
        if (screen == S_PLAY && w != null && settings.autoDetail && watch.frame(dt)) {
            applySettings();
            toast(watch.says());
        }
        dt = Math.min(dt, 0.1f);
        frameAcc += dt;
        frames++;
        if (frameAcc >= 1) {
            fps = frames / frameAcc;
            frameAcc = 0;
            frames = 0;
        }
        ui.begin(g, d());
        modalY0 = modalY1 = -1;
        // every list moves on by the frame time (flings and springs), then this frame's areas are laid out afresh
        mainScroll.density(ui.d);
        mainScroll.update(dt);
        for (int i = 0, n = scrollers.size(); i < n; i++) scrollers.get(i).update(dt);
        areaN = 0;
        scroll = mainScroll.pos;
        if (error != null) {
            errorScreen(g);
            return;
        }
        boolean fullList = isScrollScreen() && screen != S_NEW;
        if (fullList) scrollArea(mainScroll, 0, ui.dp(54), g.width(), g.height() - ui.dp(54), false);
        switch (screen) {
            case S_MENU: menu(g); break;
            case S_NEW: newGame(g); break;
            case S_LOADING: loading(g, dt); break;
            case S_PLAY: play(g, dt); break;
            case S_PAUSE: play(g, 0); pause(g); if (rulesSheet) modal(0, g.height()); if (rulesSheet) rulesSheet(g); break;
            case S_SETTINGS: settingsScreen(g); break;
            case S_REPORT: report(g); break;
            case S_RADIO: radio(g); break;
            case S_HELP: textScreen(g, "How to play", Texts.HELP); break;
            case S_NOTES: textScreen(g, "What's new", Texts.NOTES); break;
            case S_SLOTS: slots(g); break;
            case S_EDITOR: dir.editor(g); break;
            case S_TIMELAPSE: dir.timelapse(g, dt); break;
            case S_REPLAYS: dir.replays(g); break;
            case S_PLAYERS: play(g, 0); players(g); modal(0, g.height()); break;
            case S_HANDOFF: handoff(g); break;
            case S_OPS: opsUi.screen(g); break;
            default:
        }
        if (fullList) mainScroll.setMax(maxScroll);
        longPress(g);
        dir.clipOverlay(g);
        tut.frame(g, dt);
        if (drawer != 0 && screen == S_PLAY && w != null) drawerBox(g);
        if (quickOpen && screen == S_PLAY && w != null) quickMenu(g);
        else quickOpen = false;
        if (pickOpts != null) pickBox(g);
        if (askQ != null) askBox(g);
        if (tipId != null) tooltip(g);
        if (screen != S_PLAY && screen != S_PAUSE && screen != S_PLAYERS) audio.idle(dt);
        // a note belongs to what it was about: a new tool or a new step of the tutorial ends it
        toastAge += dt;
        if (toastTool == null) {
            // taken on the frame after the toast, so a tool set just after it (in the same tap) counts as its own
            toastTool = tool;
            toastStep = tut.step;
        }
        if (msg != null && msgT > 0 && toastAge > 0.3f && (!tool.equals(toastTool) || tut.step != toastStep)) msgT = 0;
        if (msg != null && msgT > 0) {
            // over a menu the toast goes above or below its panel; with no room for it there it waits (its time
            // doesn't run) until the menu closes, rather than covering the menu
            toastLayout(g);
            if (toastY >= 0) {
                msgT -= dt;
                toastBox(g);
            }
        }
    }

    // ------------------------------------------------------------------ questions before destructive actions

    /** An open question (null for none), its yes button's label and the action it confirms. */
    String askQ, askYes, askAct;
    private boolean asked;

    /** Asks first for the actions that can't be taken back; true when it asked (the action waits for the answer). */
    private boolean needsAsk(String id) {
        String q = null, yes = null;
        switch (id) {
            case "play":
                if (w != null && replay == null) {
                    q = "Start a new game? The game you are playing now will end (it was saved automatically).";
                    yes = "New game";
                }
                break;
            case "cl:everyone": q = "Clear everyone off the streets? Zombies are removed and everyone else goes indoors."; yes = "Clear"; break;
            case "cl:town": break;
            default:
                if (id.startsWith("sl:del:")) {
                    q = "Delete \u201C" + Saves.name(pf, id.substring(7)) + "\u201D? It can't be brought back.";
                    yes = "Delete";
                }
        }
        if (q == null) return false;
        askQ = q;
        askYes = yes;
        askAct = id;
        if (settings.vibrate) pf.vibrate(15);
        return true;
    }

    private void askBox(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xA0000000);
        g.fillRect(0, 0, W, H);
        ui.block(0, 0, W, H);
        float m = ui.dp(16), pw = Math.min(W - m * 2, ui.dp(400));
        float ts = ui.dp(15), tlines = Ui.wrapped(g, askQ, pw - m * 2, ts).lines.length;
        float ph = m + tlines * ts * 1.3f + ui.dp(16) + ui.dp(48) + m;
        float px = (W - pw) / 2, py = (H - ph) / 2;
        ui.panel(px, py, pw, ph);
        ui.wrap(askQ, px + m, py + m + ts, pw - m * 2, ts, Ui.TEXT, 8);
        float bw = (pw - m * 3) / 2, by = py + ph - m - ui.dp(48);
        ui.button("ask:no", px + m, by, bw, ui.dp(48), "Cancel", false, 15);
        ui.bigButton("ask:yes", px + m * 2 + bw, by, bw, ui.dp(48), askYes, Ui.ACCENT);
        modal(py, py + ph);
    }

    // ------------------------------------------------------------------ the alerts drawer and the places

    final Alerts alerts = new Alerts();
    final Bookmarks marks = new Bookmarks();
    /** The drawer open over the map: 0 none, 1 the alerts, 2 the places (bookmarks and search). */
    int drawer;
    String searchQ = "";
    private int drawerFirst, drawerRows = 1;

    /** One row of a drawer: what it says, a line under it, where "Go there" goes, and a mark it can delete (-1: none). */
    private static final class DRow {
        final String title, detail;
        final float x, y, zoom;
        final int del;

        DRow(String title, String detail, float x, float y, float zoom, int del) {
            this.title = title;
            this.detail = detail;
            this.x = x;
            this.y = y;
            this.zoom = zoom;
            this.del = del;
        }
    }

    private final java.util.ArrayList<DRow> drows = new java.util.ArrayList<DRow>();

    /** The rows of the open drawer, as of now. */
    private void drawerRows() {
        drows.clear();
        if (drawer == 1) {
            for (Alerts.Item it : alerts.items)
                drows.add(new DRow(it.text, it.when + (it.kind >= 0 && it.kind < Records.A_NAMES.length ? "  \u00B7  " + Records.A_NAMES[it.kind] : ""), it.x, it.y, 0.6f, -1));
            return;
        }
        String q = searchQ.trim().toLowerCase();
        if (q.length() == 0) {
            for (int k = 0; k < marks.marks.size(); k++) {
                Bookmarks.Mark mk = marks.marks.get(k);
                drows.add(new DRow(mk.name, mk.auto ? "Made by the game" : "Your bookmark", mk.x, mk.y, mk.zoom, mk.auto ? -1 : k));
            }
            return;
        }
        // search: towns, then facilities and landmarks, then squads and formations, by name
        for (Region.Settlement st : w.r.settlements)
            if (st.name != null && st.name.toLowerCase().contains(q)) drows.add(new DRow(st.name, "Town" + (st.capital ? ", the capital" : ""), st.cx * 16f, st.cy * 16f, 0.4f, -1));
        for (Region.Facility f : w.r.facilities)
            if (f.name != null && f.name.toLowerCase().contains(q)) drows.add(new DRow(f.name, "Place", f.x, f.y, 0.7f, -1));
        for (int k = 0; k < w.sq.list.size() && drows.size() < 80; k++) {
            Squads.Squad sq = w.sq.get(k);
            String nm = sq.label != null ? sq.label : sq.name;
            if (!sq.alive || sq.n == 0 || nm == null || !nm.toLowerCase().contains(q)) continue;
            int m0 = sq.mem[0];
            drows.add(new DRow(Names.readable(nm), "Unit", w.e.x[m0], w.e.y[m0], 0.9f, -1));
        }
        for (Forces.Formation fm : w.forces.formations)
            if (fm.alive && fm.name != null && fm.name.toLowerCase().contains(q) && drows.size() < 80)
                drows.add(new DRow(Names.readable(fm.name), "Army formation", fm.hq.x, fm.hq.y, 0.4f, -1));
    }

    /** A tap while a drawer is open; true when it took it. Taps on the map's own buttons close it and go through. */
    private boolean drawerTap(String id) {
        if (id.equals("drawer:alerts") || id.equals("drawer:places")) {
            int want = id.equals("drawer:alerts") ? 1 : 2;
            drawer = drawer == want ? 0 : want;
            drawerFirst = 0;
            if (drawer == 1) alerts.markRead();
            return true;
        }
        if (drawer == 0 || !id.startsWith("dr:")) {
            if (drawer != 0) drawer = 0;
            return false;
        }
        if (id.equals("dr:close")) drawer = 0;
        else if (id.equals("dr:up")) drawerFirst = Math.max(0, drawerFirst - drawerRows + 1);
        else if (id.equals("dr:down")) drawerFirst += drawerRows - 1;
        else if (id.equals("dr:search"))
            ask("Find a town, a place or a unit by name", searchQ, new Platform.TextAnswer() {
                public void answer(String text) {
                    searchQ = text == null ? "" : text.trim();
                    drawerFirst = 0;
                }
            });
        else if (id.equals("dr:clearq")) searchQ = "";
        else if (id.equals("dr:add")) {
            final float x = cam.cx, y = cam.cy, z = cam.zoom;
            int st = Tools.settlementAt(w, x, y);
            String def = st >= 0 ? "Near " + w.r.settlements.get(st).name : "Bookmark " + (marks.marks.size() + 1);
            ask("Name this spot", def, new Platform.TextAnswer() {
                public void answer(String text) {
                    if (text == null || text.trim().length() == 0) return;
                    marks.add(pf, text.trim(), x, y, z);
                    toast("Bookmarked: " + text.trim());
                }
            });
        } else if (id.startsWith("dr:go:")) {
            drawerRows();
            int k = Integer.parseInt(id.substring(6));
            if (k >= 0 && k < drows.size()) {
                DRow r = drows.get(k);
                cam.follow = -1;
                cam.flyTo(r.x, r.y, r.zoom);
                drawer = 0;
            }
        } else if (id.startsWith("dr:del:")) marks.remove(pf, Integer.parseInt(id.substring(7)));
        return true;
    }

    private void drawerBox(Gfx g) {
        int W = g.width(), H = g.height();
        drawerRows();
        g.color(0x80000000);
        g.fillRect(0, 0, W, H);
        ui.area("dr:close", 0, 0, W, H);
        float m = ui.dp(12), pw = Math.min(W - ui.dp(32), ui.dp(420)), rh = ui.dp(58), head = ui.dp(52);
        float tools = drawer == 2 ? ui.dp(50) : 0;
        float px = (W - pw) / 2, py = Math.max(ui.dp(16), topH + ui.dp(8));
        float maxH = H - py - ui.dp(16);
        int fit = Math.max(2, (int) ((maxH - head - tools - ui.dp(8)) / rh));
        int n = drows.size();
        boolean pages = n > fit;
        drawerRows = pages ? Math.max(1, fit - 1) : Math.max(1, n);
        drawerFirst = Math.max(0, Math.min(drawerFirst, n - drawerRows));
        float ph = head + tools + Math.max(1, Math.min(n, drawerRows)) * rh + (pages ? ui.dp(44) : 0) + ui.dp(8);
        ui.panel(px, py, pw, ph);
        ui.title(drawer == 1 ? "Alerts" : "Places", px + m, py + ui.dp(34));
        ui.button("dr:close", px + pw - ui.dp(44), py + ui.dp(9), ui.dp(34), ui.dp(34), "\u2715", false, 13);
        float y = py + head;
        if (drawer == 2) {
            float bw = (pw - m * 3) / 2;
            ui.button("dr:search", px + m, y, bw, ui.dp(40), searchQ.length() == 0 ? "Search by name" : "\u201C" + searchQ + "\u201D", searchQ.length() > 0, 13);
            if (searchQ.length() > 0) ui.button("dr:clearq", px + m * 2 + bw, y, bw, ui.dp(40), "Show bookmarks", false, 13);
            else ui.button("dr:add", px + m * 2 + bw, y, bw, ui.dp(40), "Bookmark this spot", false, 13);
            y += tools;
        }
        if (n == 0) {
            String none = drawer == 1 ? "Nothing yet. Towns falling, big hordes and blown bridges show here."
                    : searchQ.length() > 0 ? "Nothing by that name." : "No bookmarks yet.";
            ui.wrap(none, px + m, y + ui.dp(22), pw - m * 2, ui.dp(Ui.M), Ui.DIM, 2);
        }
        for (int k = drawerFirst; k < Math.min(n, drawerFirst + drawerRows); k++) {
            DRow r = drows.get(k);
            g.color(0xFF222B36);
            g.fillRoundRect(px + ui.dp(8), y, pw - ui.dp(16), rh - ui.dp(6), ui.dp(8));
            float gw = ui.dp(84), dw = r.del >= 0 ? ui.dp(40) : 0;
            float tw = pw - ui.dp(40) - gw - dw;
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, r.title, tw, ui.dp(Ui.M + 1), true), px + ui.dp(18), y + ui.dp(22), ui.dp(Ui.M + 1), Gfx.ALIGN_LEFT, true);
            g.color(Ui.DIM);
            g.text(Ui.fit(g, r.detail, tw, ui.dp(Ui.S), false), px + ui.dp(18), y + ui.dp(41), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
            ui.button("dr:go:" + k, px + pw - ui.dp(16) - gw - dw, y + ui.dp(8), gw, rh - ui.dp(22), "Go there", false, 13);
            if (r.del >= 0) ui.button("dr:del:" + r.del, px + pw - ui.dp(12) - dw, y + ui.dp(8), dw - ui.dp(4), rh - ui.dp(22), "\u2715", false, 13);
            y += rh;
        }
        if (pages) {
            float bw = (pw - m * 3) / 2;
            if (drawerFirst > 0) ui.button("dr:up", px + m, y + ui.dp(2), bw, ui.dp(38), "\u25B2 Newer", false, 13);
            if (drawerFirst + drawerRows < n) ui.button("dr:down", px + m * 2 + bw, y + ui.dp(2), bw, ui.dp(38), "\u25BC More", false, 13);
        }
        modal(py, py + ph);
    }

    // ------------------------------------------------------------------ dropdowns: every choice of several values

    /** What a dropdown does with the choice tapped. */
    interface Pick {
        void pick(int k);
    }

    /** The open dropdown (null for none): its title, choices, the current one and what a tap on one does. */
    String pickTitle;
    String[] pickOpts;
    int pickCur, pickFirst;
    private Pick pickCb;
    private int pickRows = 1;

    /** Opens a dropdown: every choice at once, the current one highlighted; one tap picks (ids "pk:0", "pk:1"...). */
    void openPick(String title, String[] opts, int cur, Pick cb) {
        pickTitle = title;
        pickOpts = opts;
        pickCur = cur;
        pickCb = cb;
        pickFirst = -1; // scrolled to show the current one when drawn
    }

    /** A tap while a dropdown is open: a choice, its arrows, or anything else (closes it). True when it took the tap. */
    private boolean pickTap(String id) {
        if (pickOpts == null) return false;
        if (id.equals("pk:up")) pickFirst = Math.max(0, pickFirst - pickRows + 1);
        else if (id.equals("pk:down")) pickFirst = Math.min(pickOpts.length - pickRows, pickFirst + pickRows - 1);
        else if (id.startsWith("pk:") && !id.equals("pk:close")) {
            int k = Integer.parseInt(id.substring(3));
            Pick cb = pickCb;
            pickOpts = null;
            if (k >= 0 && cb != null) cb.pick(k);
        } else pickOpts = null;
        return true;
    }

    private void pickBox(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xA0000000);
        g.fillRect(0, 0, W, H);
        ui.area("pk:close", 0, 0, W, H);
        float m = ui.dp(16), pw = Math.min(W - m * 2, ui.dp(360)), rh = ui.dp(48), th = ui.dp(46);
        int n = pickOpts.length;
        int fit = Math.max(3, (int) ((H - m * 2 - th - ui.dp(8)) / rh));
        boolean scrolls = n > fit;
        pickRows = scrolls ? Math.max(1, fit - 2) : n;
        if (pickFirst < 0) pickFirst = pickCur - pickRows / 2;
        pickFirst = Math.max(0, Math.min(pickFirst, n - pickRows));
        float ph = th + pickRows * rh + (scrolls ? rh * 2 : 0) + ui.dp(8);
        float px = (W - pw) / 2, py = (H - ph) / 2;
        ui.panel(px, py, pw, ph);
        g.color(Ui.DIM);
        float ts = ui.dp(Ui.M);
        g.text(Ui.fit(g, pickTitle.toUpperCase(), pw - m * 2, ts, true), px + m, py + ui.dp(28), ts, Gfx.ALIGN_LEFT, true);
        float y = py + th;
        if (scrolls) {
            if (pickFirst > 0) ui.button("pk:up", px + ui.dp(8), y, pw - ui.dp(16), rh - ui.dp(6), "▲  More", false, 13);
            y += rh;
        }
        for (int k = pickFirst; k < pickFirst + pickRows; k++) {
            boolean cur = k == pickCur, down = ("pk:" + k).equals(ui.pressed);
            g.color(cur ? 0xFF24426E : down ? 0xFF2C3746 : 0xFF222B36);
            g.fillRoundRect(px + ui.dp(8), y, pw - ui.dp(16), rh - ui.dp(4), ui.dp(8));
            if (cur) {
                g.color(Ui.ON);
                g.fillRoundRect(px + ui.dp(8), y, ui.dp(4), rh - ui.dp(4), ui.dp(2));
            }
            float ls = ui.dp(Ui.L), ty = y + (rh - ui.dp(4)) / 2 + ls * 0.36f;
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, pickOpts[k], pw - ui.dp(70), ls, cur), px + ui.dp(22), ty, ls, Gfx.ALIGN_LEFT, cur);
            if (cur) g.text("✓", px + pw - ui.dp(28), ty, ls, Gfx.ALIGN_CENTER, true);
            ui.area("pk:" + k, px + ui.dp(8), y, pw - ui.dp(16), rh - ui.dp(4));
            y += rh;
        }
        if (scrolls && pickFirst + pickRows < n) ui.button("pk:down", px + ui.dp(8), y, pw - ui.dp(16), rh - ui.dp(6), "▼  More", false, 13);
        modal(py, py + ph);
    }

    /** The panel of a menu drawn over the game this frame (its top and bottom), which a toast must not cover. */
    private float modalY0 = -1, modalY1 = -1;
    /** The top of the notes stacked up from the map's foot, last frame. */
    private float stackTop = -1;

    void modal(float y0, float y1) {
        modalY0 = modalY0 < 0 ? y0 : Math.min(modalY0, y0);
        modalY1 = Math.max(modalY1, y1);
    }

    private final java.util.List<String> toastLines = new java.util.ArrayList<String>();

    private float toastX, toastY, toastW, toastH, toastL, toastR;

    /** Lays the toast out: wrapped to at most three lines, centred inside the part of the screen the bars leave free. */
    private void toastLayout(Gfx g) {
        boolean onMap = screen == S_PLAY && w != null && !hideUi;
        float l = onMap ? freeL : 0, r = onMap ? freeR : g.width(), t = onMap ? freeT : 0, b = onMap ? freeB : g.height();
        // (before the first layout the free area can be nothing: the screen's width then, never a word to a line)
        if (r - l < ui.dp(160)) {
            l = 0;
            r = g.width();
        }
        if (onMap && toastTop && r - l > ui.dp(300)) {
            // at the top edge, between the map's buttons on the left and the minimap on the right
            l += ui.dp(52);
            r -= settings.minimap ? ui.dp(120) : ui.dp(56);
        }
        float ts = ui.dp(toastTop ? 12.5f : 13.5f), maxW = Math.min(r - l - ui.dp(toastTop ? 8 : 32), ui.dp(420));
        toastLines.clear();
        StringBuilder line = new StringBuilder();
        for (String word : msg.split(" ")) {
            String tryLine = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && g.textWidth(tryLine, ts, true) > maxW) {
                toastLines.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(tryLine);
            }
        }
        if (line.length() > 0) toastLines.add(line.toString());
        while (toastLines.size() > 3) toastLines.remove(toastLines.size() - 1);
        float tw = 0;
        for (int k = 0; k < toastLines.size(); k++) {
            toastLines.set(k, Ui.fit(g, toastLines.get(k), maxW, ts, true));
            tw = Math.max(tw, g.textWidth(toastLines.get(k), ts, true));
        }
        float lh = ts * 1.35f, th = toastLines.size() * lh + ui.dp(16);
        tw += ui.dp(28);
        toastL = l;
        toastR = r;
        toastW = tw;
        toastH = th;
        toastX = (l + r - tw) / 2;
        toastY = Math.max(t + ui.dp(8), Math.min(b - th - ui.dp(8), t + (b - t) * 0.38f));
        // on the map, clear of what's stacked up from its foot (the radio, the notes, the way to the outbreak)
        if (onMap && toastTop) toastY = t + ui.dp(4);
        else if (onMap && stackTop > t) toastY = Math.max(t + ui.dp(8), Math.min(toastY, stackTop - th - ui.dp(10)));
        // never over a strike being aimed: above its reticle, or below it if there's no room above
        if (onMap && view != null && view.aimX >= 0) {
            float ax = cam.toScreenX(view.aimX), ay = cam.toScreenY(view.aimY), ar = Math.max(view.aimR * cam.zoom, ui.dp(14)) + ui.dp(10);
            if (toastY < ay + ar && toastY + th > ay - ar && toastX < ax + ar && toastX + tw > ax - ar) {
                if (ay - ar - th >= t + ui.dp(8)) toastY = Math.min(ay - ar - th, Math.max(t + ui.dp(8), toastY));
                else toastY = Math.min(b - th - ui.dp(8), ay + ar);
            }
        }
        if (modalY1 >= 0) {
            float H = g.height(), gap = ui.dp(12);
            if (H - modalY1 >= th + gap * 2) toastY = modalY1 + (H - modalY1 - th) / 2;
            else if (modalY0 >= th + gap * 2) toastY = (modalY0 - th) / 2;
            else toastY = -1;
        }
    }

    private void toastBox(Gfx g) {
        float ts = ui.dp(toastTop ? 12.5f : 13.5f), lh = ts * 1.35f;
        g.color(0xE6000000);
        g.fillRoundRect(toastX, toastY, toastW, toastH, ui.dp(10));
        g.color(0xFFFFFFFF);
        for (int k = 0; k < toastLines.size(); k++)
            g.text(toastLines.get(k), (toastL + toastR) / 2, toastY + ui.dp(8) + lh * k + ts * 1.0f, ts, Gfx.ALIGN_CENTER, true);
    }

    /** The tool and the tutorial's step a toast was shown under, and how long it has been up (real seconds). */
    private String toastTool = "";
    private int toastStep;
    private float toastAge;

    /** The toast goes at the very top edge of the map, one compact line (an important one while playing). */
    private boolean toastTop;
    private String lastError;

    void toast(String s) {
        toastTop = false;
        if (screen == S_PLAY && w != null && !tut.active && settings.popups < 2) {
            // while playing nothing pops over the map: a note goes to the alerts' drawer (the bell counts it);
            // only an error shows, once, compactly at the top edge
            boolean error = s.startsWith("Couldn't") || s.startsWith("Could not") || s.startsWith("Error");
            alerts.note(Names.readable(s), w.clock());
            if (!error || settings.popups == 0 || s.equals(lastError)) return;
            lastError = s;
            toastTop = true;
        }
        msg = Names.readable(s);
        toastTool = null;
        toastAge = 0;
        // long enough to read
        msgT = 2.2f + Math.min(4, s.length() / 30f);
    }

    // ------------------------------------------------------------------ main menu

    private float menuT, keptX, keptY, keptZ;
    private boolean menuCam;

    private void menu(Gfx g) {
        int W = g.width(), H = g.height();
        if (!settings.reduceMotion) menuT += 0.016f;
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, H);
        // streets, faintly, until a map is ready
        g.color(0xFF161B22);
        for (int i = 0; i < 24; i++) {
            g.fillRect(0, i * H / 24f, W, ui.dp(2));
            g.fillRect(i * W / 12f, 0, ui.dp(2), H);
        }
        // behind it all, a map drifting slowly by: the game's own, or the next one's
        if (w != null && view != null) {
            if (!menuCam) {
                // keep where the player was looking, for when they go back
                menuCam = true;
                keptX = cam.cx;
                keptY = cam.cy;
                keptZ = cam.zoom;
            }
            cam.setInsets(0, 0, 0, 0);
            cam.setScreen(W, H, w.r.px());
            cam.dp = ui.d;
            float z = Math.max(cam.minZoom * 2.2f, 0.035f);
            float rad = w.r.px() * 0.18f;
            cam.zoom = z;
            cam.cx = w.r.city().cx * 16f + (float) Math.cos(menuT * 0.05f) * rad;
            cam.cy = w.r.city().cy * 16f + (float) Math.sin(menuT * 0.04f) * rad;
            boolean nm = view.names;
            view.names = false;
            view.noLabels = true;
            view.draw(g, cam, 0.016f);
            view.noLabels = false;
            view.names = nm;
        } else {
            requestPreview();
            if (previewRegion() != null) {
                float ps = Math.max(W, H) * 1.9f;
                float px = -(ps - W) / 2 + (float) Math.sin(menuT * 0.05f) * (ps - W) * 0.4f;
                float py = -(ps - H) / 2 + (float) Math.cos(menuT * 0.037f) * (ps - H) * 0.4f;
                drawPreview(g, px, py, ps, false);
            }
        }
        // darken towards the bottom where the buttons are, and a little at the top behind the title
        g.color(0xB00A0D12);
        g.fillRect(0, 0, W, H);
        boolean land = W > H * 1.15f;
        float cx = land ? W * 0.3f : W / 2f;
        float y = land ? H * 0.38f : H * 0.2f;
        g.color(0xFFE0453A);
        g.textHalo("ZOMBIE CITY", cx, y, ui.dp(38), Gfx.ALIGN_CENTER, true, 0xC0000000, ui.dp(2));
        g.color(0xFFFFFFFF);
        g.textHalo("SANDBOX 2", cx, y + ui.dp(40), ui.dp(28), Gfx.ALIGN_CENTER, true, 0xC0000000, ui.dp(2));
        g.color(0xFFC8D0DA);
        g.textHalo("The outbreak goes national", cx, y + ui.dp(68), ui.dp(Ui.L), Gfx.ALIGN_CENTER, false, 0xC0000000, ui.dp(1.5f));
        // the buttons: in the bottom third (or the right half, sideways)
        float bw = Math.min((land ? W * 0.42f : W) - ui.dp(48), ui.dp(340)), bh = ui.dp(52), gap = ui.dp(10);
        float bx = land ? W * 0.75f - bw / 2 : W / 2f - bw / 2;
        boolean two = w != null || pf.exists("autosave.sav");
        float smallH = ui.dp(48);
        float total = (two ? bh + gap : 0) + bh + gap + (smallH + gap) * 5;
        y = land ? (H - total) / 2 : H - total - ui.dp(36);
        if (w != null) {
            ui.bigButton("resume", bx, y, bw, bh, "Back to the game", Ui.ON);
            y += bh + gap;
        } else if (pf.exists("autosave.sav")) {
            ui.bigButton("continue", bx, y, bw, bh, "Continue", Ui.ON);
            y += bh + gap;
        }
        // one tap to a game with good defaults; the full setup is behind Custom game
        ui.bigButton("play", bx, y, bw, bh, two ? "New game" : "Play", Ui.ACCENT);
        y += bh + gap;
        float half = (bw - gap) / 2;
        ui.button("new", bx, y, half, smallH, "Custom game", false, 14);
        ui.button("tut:start", bx + half + gap, y, half, smallH, tut.menuLabel(), false, 14);
        y += smallH + gap;
        // hand-made scenarios with a goal and stars, and the personal records (Ops)
        float third = (bw - gap * 2) / 3;
        ui.button("ops:menu", bx, y, third, smallH, firstFit(g, third, 13, "Scenarios ▾", "Ops ▾"), false, 13);
        ui.button("ct:menu", bx + third + gap, y, third, smallH, firstFit(g, third, 13, "Containment ▾", "Contain ▾"), false, 13);
        ui.button("ops:records", bx + (third + gap) * 2, y, third, smallH, "Records", false, 13);
        y += smallH + gap;
        String[][] small = {{"load", "Load"}, {"replays", "Replays"}, {"settings", "Settings"}, {"help", "Help"}, {"notes", "What's new"}, {"quit", "Quit"}};
        for (int k = 0; k < small.length; k++)
            ui.button(small[k][0], bx + (k % 2) * (half + gap), y + (k / 2) * (smallH + gap), half, smallH, small[k][1], false, 14);
        g.color(0x90FFFFFF);
        g.text("Version " + Texts.VERSION, W / 2f, H - ui.dp(14), ui.dp(Ui.S), Gfx.ALIGN_CENTER, false);
    }

    // ------------------------------------------------------------------ new game

    static final String[] TABS = {"Sandbox", "Campaigns", "Survive", "Hold the base", "Yours"};

    /** The scenarios under a New Game tab: sandbox, the commander campaigns, survival, the player's own. */
    List<Content.Scenario> scenariosFor(int tab) {
        List<Content.Scenario> out = new java.util.ArrayList<Content.Scenario>();
        String m = tab == 0 ? "sandbox" : tab == 1 ? "commander" : tab == 2 ? "survivor" : "base";
        for (Content.Scenario s : content.scenarios) {
            // (the base tab: its starts, not the copies with a game's choices that replays bring back)
            if (tab == 4 ? s.custom : !s.custom && s.mode.equals(m) && (tab != 3 || BaseScreens.preset(s.id))) out.add(s);
        }
        return out;
    }

    Content.Scenario chosenScenario() {
        List<Content.Scenario> list = scenariosFor(ngMode);
        return list.isEmpty() ? null : list.get(Math.min(ngScenario, list.size() - 1));
    }

    /** The roles offered for the chosen scenario. */
    int[] rolesFor(Content.Scenario sc) {
        if (sc != null && sc.mode.equals("survivor")) return new int[]{Roles.SURVIVOR, Roles.OFFICER};
        if (sc != null && sc.mode.equals("base")) return new int[]{Roles.BASE};
        return new int[]{Roles.GOD, Roles.PRESIDENT, Roles.MILITARY, Roles.INCIDENT, Roles.PRECINCT, Roles.SQUAD, Roles.OFFICER, Roles.SURVIVOR};
    }

    int chosenRole() {
        return ngRole >= 0 ? ngRole : Setup.defaultRole(chosenScenario());
    }

    String regionCode() {
        return ngMapSize() + "-" + ngPreset + "-" + ngSeed;
    }

    /** A challenge: the map, the scenario and the role, as a code to share. */
    String challengeCode() {
        Content.Scenario sc = chosenScenario();
        return "ZC2-" + ngMapSize() + "-" + ngPreset + "-" + ngSeed + "-" + (sc == null ? "sandbox" : sc.id) + "-" + Roles.IDS[chosenRole()];
    }

    static String challengeCodeOf(World w) {
        Director.Header h = w.director.header;
        return "ZC2-" + h.size + "-" + h.preset + "-" + h.seed + "-" + (w.scenario == null ? "sandbox" : w.scenario.id) + "-" + Roles.IDS[h.role];
    }

    /** Takes a typed challenge code; false if it doesn't make sense. */
    /** Set by applyCode when the code loaded with a caveat (shown instead of "Challenge loaded"). */
    String codeNote;

    boolean applyCode(String code) {
        String[] p = code.trim().split("-");
        if (p.length < 4 || !p[0].equalsIgnoreCase("ZC2")) return false;
        try {
            int size = Integer.parseInt(p[1]), preset = Integer.parseInt(p[2]);
            long seed = Long.parseLong(p[3]);
            if (preset == RealMap.PRESET) {
                // a real place: this phone must have the map (bundled or imported)
                RealMap.Entry e = RealMap.find(seed);
                if (e == null || e.side != size) return false;
                ngPreset = preset;
                ngSeed = seed;
                ngNational = 0;
                codeNote = null;
                return applyCodeRest(p);
            }
            int si = -1;
            for (int i = 0; i < Nation.SIZES.length; i++) if (Nation.SIZES[i] == size) si = i;
            // today's maps and the small test nation aren't on the menu: a code is the way to them
            boolean hidden = si < 0 && (size == SMALL_NATIONAL || isTestMap(size));
            if ((si < 0 && !hidden) || preset < 0 || preset >= Data.presetCount()) return false;
            if (si >= 0) ngSize = si;
            ngNational = hidden ? size : 0;
            codeNote = null;
            if (si >= 0 && !sizeOffered(si)) codeNote = "This map needs more memory than the phone gives the game: it may not load";
            ngPreset = preset;
            ngSeed = seed;
            return applyCodeRest(p);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** A challenge code's scenario and role (after its map). */
    private boolean applyCodeRest(String[] p) {
        {
            if (p.length > 4) {
                boolean found = false;
                for (int tab = 0; tab < TABS.length; tab++) {
                    List<Content.Scenario> l = scenariosFor(tab);
                    for (int i = 0; i < l.size(); i++)
                        if (l.get(i).id.equals(p[4])) {
                            ngMode = tab;
                            ngScenario = i;
                            found = true;
                        }
                }
                // a scenario made in someone else's editor isn't on this phone: say so, don't quietly swap it
                if (!found) codeNote = "This challenge uses a scenario made on another phone (" + p[4] + "). The map is loaded; pick a scenario, or ask for theirs.";
            }
            ngRole = -1;
            if (p.length > 5) {
                int role = Roles.byId(p[5]);
                if (role < 0) {
                    // a role this version doesn't know: say so, and play the scenario's own
                    codeNote = (codeNote != null ? codeNote + " " : "") + "The role \"" + p[5] + "\" isn't one this game knows: you'll play as "
                            + Roles.NAMES[chosenRole()] + ".";
                } else {
                    boolean offered = false;
                    for (int r : rolesFor(chosenScenario())) if (r == role) offered = true;
                    if (offered) ngRole = role;
                    else codeNote = (codeNote != null ? codeNote + " " : "") + "This scenario can't be played as " + Roles.NAMES[role]
                            + ": you'll play as " + Roles.NAMES[chosenRole()] + ".";
                }
            }
            return true;
        }
    }

    /** The role list is open over the New Game screen. */
    boolean roleSheet;

    private static String roleIcon(int r) {
        switch (r) {
            case Roles.GOD: return "dead";
            case Roles.PRESIDENT: return "town";
            case Roles.MILITARY: return "army";
            case Roles.INCIDENT: return "orders";
            case Roles.PRECINCT: return "police";
            case Roles.SQUAD: return "send";
            case Roles.OFFICER: return "police";
            default: return "people";
        }
    }

    /** The mode tabs: one row when every name fits whole, else two (three, then two); returns their height. */
    private float modeTabs(Gfx g, float m, float y, float colW) {
        float gap = ui.dp(6), h = ui.dp(38);
        float cw = (colW - gap * (TABS.length - 1)) / TABS.length;
        boolean one = true;
        for (String t : TABS) if (g.textWidth(t, ui.dp(13), true) > cw - ui.dp(10)) one = false;
        if (one) {
            float ts = ui.rowSize(TABS, cw, 13);
            for (int i = 0; i < TABS.length; i++) ui.button("mode:" + i, m + i * (cw + gap), y, cw, h, TABS[i], ngMode == i, ts);
            return h + ui.dp(8);
        }
        int first = 3;
        float c1 = (colW - gap * (first - 1)) / first, c2 = (colW - gap * (TABS.length - first - 1)) / (TABS.length - first);
        for (int i = 0; i < TABS.length; i++) {
            boolean top = i < first;
            float x = top ? m + i * (c1 + gap) : m + (i - first) * (c2 + gap);
            ui.button("mode:" + i, x, top ? y : y + h + gap, top ? c1 : c2, h, TABS[i], ngMode == i, 13);
        }
        return h * 2 + gap + ui.dp(8);
    }

    /** The Custom game screen's step: 0 the map, 1 the start, 2 who you play (a base: where and what for), 3 the rules and difficulty, 4 go. */
    int ngStep;
    static final String[] STEPS = {"Map", "Start", "Role", "Rules", "Go"};
    static final String[] STEP_TITLES = {"Choose the map", "Choose how it starts", "Choose who you play", "Rules and difficulty", "Ready to go"};

    /** The step's name: a base's third step is the base itself. */
    private String stepName(int k, boolean base) {
        return base && k == 2 ? "Base" : STEPS[k];
    }

    private String stepTitle(int k, boolean base) {
        return base && k == 2 ? "Choose your base" : base && k == 3 ? "Difficulty" : STEP_TITLES[k];
    }

    /** The row of steps across the top: each tappable, the one open filled, those before it ticked. Returns its height. */
    private float stepper(Gfx g, float x, float y, float wdt, boolean base) {
        float gap = ui.dp(4), h = ui.dp(40), cw = (wdt - gap * 4) / 5;
        String[] labels = new String[5];
        for (int k = 0; k < 5; k++) labels[k] = (k + 1) + " " + stepName(k, base);
        boolean numbers = false;
        for (String l : labels) if (g.textWidth(l, ui.dp(Ui.S), true) > cw - ui.dp(8)) numbers = true;
        for (int k = 0; k < 5; k++) {
            boolean on = k == ngStep;
            String l = numbers ? (k < ngStep ? "✓" : "" + (k + 1)) : (k < ngStep ? "✓ " + stepName(k, base) : labels[k]);
            ui.button("ngstep:" + k, x + k * (cw + gap), y, cw, h, l, on, Ui.S + 0.5f);
            if (k < ngStep && !on) {
                g.color(0xFF4FB061);
                g.fillRect(x + k * (cw + gap) + ui.dp(6), y + h - ui.dp(3), cw - ui.dp(12), ui.dp(2));
            }
        }
        return h;
    }

    /** One line of the Go step's summary: what, the choice, and a tap goes back to its step. */
    private float summaryRow(Gfx g, int step, String what, String value, float x, float y, float wdt) {
        float h = ui.dp(50);
        boolean down = ("ngstep:" + step).equals(ui.pressed);
        g.color(down ? 0xFF2C3746 : 0xFF1A222C);
        g.fillRoundRect(x, y, wdt, h - ui.dp(6), ui.dp(8));
        g.color(Ui.DIM);
        g.text(what, x + ui.dp(12), y + ui.dp(17), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, value, wdt - ui.dp(80), ui.dp(Ui.L - 1), true), x + ui.dp(12), y + ui.dp(36), ui.dp(Ui.L - 1), Gfx.ALIGN_LEFT, true);
        g.color(0xFF8FB8FF);
        g.text("Change", x + wdt - ui.dp(12), y + (h - ui.dp(6)) / 2 + ui.dp(4), ui.dp(Ui.M), Gfx.ALIGN_RIGHT, true);
        ui.area("ngstep:" + step, x, y, wdt, h - ui.dp(6));
        return h;
    }

    private void newGame(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(14);
        boolean land = W > H * 1.15f;
        Content.Scenario sc = chosenScenario();
        boolean baseMode = sc != null && "base".equals(sc.mode);
        if (ngStep < 0 || ngStep > 4) ngStep = 0;
        // sideways: the steps at the left, the map's preview always at the right
        float colW = land ? W * 0.52f - m * 1.5f : W - m * 2;
        ui.button("back", m, ui.dp(10), ui.dp(70), ui.dp(36), "Back", false, 13);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, "Custom game", colW - ui.dp(90), ui.dp(Ui.XL), true), m + ui.dp(84), ui.dp(35), ui.dp(Ui.XL), Gfx.ALIGN_LEFT, true);
        float y = ui.dp(56);
        y += stepper(g, m, y, colW, baseMode) + ui.dp(10);
        g.color(Ui.ACCENT);
        g.text(Ui.fit(g, stepTitle(ngStep, baseMode).toUpperCase(), colW, ui.dp(Ui.S + 0.5f), true), m, y + ui.dp(12), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, true);
        y += ui.dp(22);
        // the bottom: Back a step and Next, or Start on the last step
        float bh = ui.dp(52), by = H - bh - ui.dp(12);
        if (ngStep < 4) {
            float pw2 = ngStep > 0 ? Math.min(ui.dp(110), colW * 0.3f) : 0;
            if (ngStep > 0) ui.button("ngprev", m, by, pw2, bh, "◂ Back", false, 14);
            float nx = m + (ngStep > 0 ? pw2 + ui.dp(8) : 0);
            ui.bigButton("ngnext", nx, by, m + colW - nx, bh, Ui.fit(g, "Next: " + stepName(ngStep + 1, baseMode) + "  ▸", m + colW - nx - ui.dp(20), ui.dp(17), true), Ui.ON);
        } else {
            float pw2 = Math.min(ui.dp(110), colW * 0.3f);
            ui.button("ngprev", m, by, pw2, bh, "◂ Back", false, 14);
            float nx = m + pw2 + ui.dp(8);
            ui.bigButton("start", nx, by, m + colW - nx, bh, sc == null ? "Start" : Ui.fit(g, "Start: " + sc.name, m + colW - nx - ui.dp(20), ui.dp(17), true), Ui.ACCENT);
        }
        float bottom = by - ui.dp(10);
        // where the preview goes: its own column sideways; in portrait under the step's choices on the steps it matters to
        float py0 = -1, px0 = 0, ps = 0;
        if (land) {
            float px = m + colW + m, pw = W - px - m;
            ps = Math.min(pw, H - ui.dp(20));
            px0 = px + (pw - ps) / 2;
            py0 = (H - ps) / 2;
        }
        float x = m;
        switch (ngStep) {
            case 0: {
                float rh = ui.dp(46), lw = Math.min(ui.dp(110), colW * 0.32f);
                rowLabel(g, "Country", x, y, rh, lw);
                ui.dropdown("preset", x + lw, y, colW - lw, rh - ui.dp(6), ngTypeName());
                y += rh;
                rowLabel(g, "Size", x, y, rh, lw);
                ui.dropdown("size", x + lw, y, colW - lw, rh - ui.dp(6), ngSizeLabel());
                y += rh;
                float hw = (colW - ui.dp(8)) / 2;
                ui.button("seed", x, y, hw, ui.dp(40), "Another map", false, 13);
                ui.button("code", x + hw + ui.dp(8), y, hw, ui.dp(40), "Enter a code", false, 13);
                y += ui.dp(48);
                String best = bestText(challengeCode());
                g.color(best != null ? Ui.GOOD : 0xFF8A94A0);
                String cc = best != null ? best : "Challenge code " + challengeCode();
                float ccs = Ui.shrink(g, cc, colW, ui.dp(Ui.S), ui.dp(9), false);
                g.text(Ui.fit(g, cc, colW, ccs, false), x, y + ui.dp(10), ccs, Gfx.ALIGN_LEFT, false);
                y += ui.dp(20);
                if (ngReal()) {
                    // a real place's map data: OpenStreetMap's licence asks for the credit wherever the map is shown
                    g.color(0xFF8A94A0);
                    String credit = "Map data " + RealMap.OSM_CREDIT + " (ODbL)";
                    g.text(Ui.fit(g, credit, colW, ui.dp(Ui.S), false), x, y + ui.dp(10), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
                    y += ui.dp(20);
                }
                if (!land) {
                    ps = Math.min(colW, bottom - y);
                    px0 = x + (colW - ps) / 2;
                    py0 = y;
                }
                break;
            }
            case 1: {
                float tabsH = modeTabs(g, x, y, colW);
                y += tabsH;
                List<Content.Scenario> list = scenariosFor(ngMode);
                if (ngScenario >= list.size()) ngScenario = 0;
                float listH = bottom - y;
                float total = 0;
                for (Content.Scenario s : list) total += ui.cardH(s.desc, colW) + ui.dp(6);
                maxScroll = Math.max(0, total - listH);
                mainScroll.setMax(maxScroll);
                scrollArea(mainScroll, 0, y, x + colW + ui.dp(8), listH, false);
                float off = mainScroll.pos;
                g.save();
                g.clip(0, y, x + colW + ui.dp(8), listH);
                ui.clipHits(0, y, x + colW + ui.dp(8), listH);
                float cy = y - off;
                for (int i = 0; i < list.size(); i++) {
                    Content.Scenario s = list.get(i);
                    float ch = ui.cardH(s.desc, colW);
                    if (cy + ch >= y && cy <= y + listH) ui.card("scen:" + i, x, cy, colW, ch, s.name, s.desc, i == ngScenario);
                    cy += ch + ui.dp(6);
                }
                g.restore();
                ui.unclipHits();
                modeTabs(g, x, y - tabsH, colW);
                if (list.isEmpty()) ui.wrap("Nothing here yet: make one with the editor (under Rules).", x, y + ui.dp(30), colW, ui.dp(Ui.M), Ui.DIM, 3);
                if (maxScroll > 0) {
                    float th = listH * listH / (listH + maxScroll);
                    g.color(0x60FFFFFF);
                    g.fillRoundRect(x + colW + ui.dp(3), y + (listH - th) * off / maxScroll, ui.dp(3), th, ui.dp(1.5f));
                }
                break;
            }
            case 2: {
                if (baseMode) {
                    y = baseUi.options(g, sc, x, y, colW) + ui.dp(6);
                    // the place to pick on: as big as the room left (it was small on a phone)
                    if (!land) {
                        ps = Math.min(colW, bottom - y);
                        px0 = x + (colW - ps) / 2;
                        py0 = y;
                    }
                    break;
                }
                int[] rs = rolesFor(sc);
                int cur = chosenRole();
                float tw = colW - ui.dp(62);
                float listH = bottom - y, total = 0;
                for (int r : rs) total += ui.dp(30) + Ui.lines(g, Roles.DESC[r], tw, ui.dp(12)) * ui.dp(12) * 1.3f + ui.dp(10);
                maxScroll = Math.max(0, total - listH);
                mainScroll.setMax(maxScroll);
                scrollArea(mainScroll, 0, y, x + colW + ui.dp(8), listH, false);
                g.save();
                g.clip(0, y, x + colW + ui.dp(8), listH);
                ui.clipHits(0, y, x + colW + ui.dp(8), listH);
                float yy = y - mainScroll.pos;
                for (int r : rs) {
                    float h = ui.dp(30) + Ui.lines(g, Roles.DESC[r], tw, ui.dp(12)) * ui.dp(12) * 1.3f + ui.dp(6);
                    if (yy + h >= y && yy <= y + listH) {
                        boolean on = r == cur;
                        g.color(on ? 0xFF24426E : ("rolepick:" + r).equals(ui.pressed) ? 0xFF2C3746 : 0xFF202832);
                        g.fillRoundRect(x, yy, colW, h, ui.dp(8));
                        if (on) {
                            g.color(Ui.ON);
                            g.fillRoundRect(x, yy, ui.dp(4), h, ui.dp(2));
                        }
                        g.color(0xFF2E3A48);
                        g.fillCircle(x + ui.dp(26), yy + ui.dp(22), ui.dp(14));
                        Icons.draw(g, roleIcon(r), x + ui.dp(26), yy + ui.dp(22), ui.dp(15), on ? 0xFFFFFFFF : 0xFFC8D0DA);
                        g.color(Ui.TEXT);
                        g.text(Ui.fit(g, Roles.NAMES[r], tw, ui.dp(Ui.L - 1), true), x + ui.dp(50), yy + ui.dp(21), ui.dp(Ui.L - 1), Gfx.ALIGN_LEFT, true);
                        ui.wrap(Roles.DESC[r], x + ui.dp(50), yy + ui.dp(38), tw, ui.dp(12), Ui.DIM, 6);
                        ui.area("rolepick:" + r, x, yy, colW, h);
                    }
                    yy += h + ui.dp(4);
                }
                g.restore();
                ui.unclipHits();
                break;
            }
            case 3: {
                float rh = ui.dp(46), lw = Math.min(ui.dp(110), colW * 0.32f);
                rowLabel(g, "Difficulty", x, y, rh, lw);
                String desc;
                if (baseMode) {
                    ui.dropdown("bg:diff", x + lw, y, colW - lw, rh - ui.dp(6), BaseScreens.DIFFS[baseUi.diff], baseUi.diff != 1);
                    desc = BaseScreens.DIFF_DESC[baseUi.diff];
                } else {
                    ui.dropdown("stakes", x + lw, y, colW - lw, rh - ui.dp(6), STAKES_CHOICES[ngStakes()], ngStakesPick >= 0 && ngStakesPick != ngStakesDefault());
                    desc = ngStakes() == 0 ? "No stakes: nothing costs anything and there is no way to lose." : Stakes.DIFF_DESC[ngStakes() - 1];
                }
                y += rh;
                y += ui.wrap(desc, x, y + ui.dp(12), colW, ui.dp(Ui.M), Ui.DIM, 5) + ui.dp(14);
                rowLabel(g, "Rules", x, y, rh, lw);
                ui.button("rules", x + lw, y, colW - lw, rh - ui.dp(6), ngRulesChanged() ? "Changed: see them" : "Normal: change them", ngRulesChanged(), 13);
                y += rh;
                y += ui.wrap("The rules set the dead's speed and infection, the forces' strength, the weather and the time of day.", x, y + ui.dp(12), colW, ui.dp(Ui.M), Ui.DIM, 4) + ui.dp(14);
                ui.button("editor", x, y, colW, ui.dp(40), "Make your own scenario", false, 13);
                y += ui.dp(48);
                ui.button("ops:mods", x, y, colW, ui.dp(40), opsUi.modsLabel(), opsUi.mods != 0, 13);
                y += ui.dp(48);
                ui.button("ngplan", x, y, colW, ui.dp(40), ngPlan ? "Planning phase: on" : "Planning phase: off", ngPlan, 13);
                y += ui.dp(44);
                y += ui.wrap("Plan first: place forces with a budget, then pick where patient zero starts.", x, y + ui.dp(12), colW, ui.dp(Ui.M), Ui.DIM, 3);
                break;
            }
            default: {
                String role = baseMode ? "Base commander" : Roles.NAMES[chosenRole()];
                y += summaryRow(g, 0, "Map", ngTypeName() + ", " + ngSizeLabel(), x, y, colW);
                y += summaryRow(g, 1, "Start", sc == null ? "None" : sc.name, x, y, colW);
                if (baseMode) {
                    int goal = BaseScreens.GOALS[baseUi.goalIdx];
                    y += summaryRow(g, 2, "Base", (sc.id.equals("base_any") ? Base.SITE_NAMES[baseUi.site] + ", " : "") + (goal == 0 ? "endless" : "survive " + goal + " waves"), x, y, colW);
                    y += summaryRow(g, 3, "Difficulty", BaseScreens.DIFFS[baseUi.diff] + (ngRulesChanged() ? ", rules changed" : ""), x, y, colW);
                } else {
                    y += summaryRow(g, 2, "Play as", role, x, y, colW);
                    y += summaryRow(g, 3, "Difficulty", STAKES_CHOICES[ngStakes()] + (ngRulesChanged() ? ", rules changed" : ""), x, y, colW);
                }
                String best = bestText(challengeCode());
                g.color(best != null ? Ui.GOOD : 0xFF8A94A0);
                String cc = best != null ? best : "Challenge code " + challengeCode();
                float ccs = Ui.shrink(g, cc, colW, ui.dp(Ui.S), ui.dp(9), false);
                g.text(Ui.fit(g, cc, colW, ccs, false), x, y + ui.dp(10), ccs, Gfx.ALIGN_LEFT, false);
                y += ui.dp(20);
                if (!land) {
                    ps = Math.min(colW, bottom - y);
                    px0 = x + (colW - ps) / 2;
                    py0 = y;
                }
            }
        }
        if (py0 >= 0 && ps > ui.dp(60)) {
            drawPreview(g, px0, py0, ps);
            baseUi.preview(g, sc, px0, py0, ps);
        }
        if (roleSheet) roleSheet(g, sc);
        if (rulesSheet) rulesSheet(g);
    }

    /** A row's label at the left, centred on a row of height rh. */
    private void rowLabel(Gfx g, String s, float x, float y, float rh, float lw) {
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, s, lw - ui.dp(8), ui.dp(Ui.M + 1), true), x, y + (rh - ui.dp(6)) / 2 + ui.dp(5), ui.dp(Ui.M + 1), Gfx.ALIGN_LEFT, true);
    }

    /**
     * The rules sheet: the dead's speed and infection, the forces' strength, civilians, fleeing, outside help, the
     * weather and the time of day. On the New Game screen it sets the new game's rules; in God's pause menu each
     * change is a recorded input (Actions.rule).
     */
    private void rulesSheet(Gfx g) {
        int W = g.width(), H = g.height();
        boolean ng = screen == S_NEW || w == null;
        int[] v = ng ? ngRules : w.rules.v;
        g.color(0xC0000000);
        g.fillRect(0, 0, W, H);
        ui.area("rules:close", 0, 0, W, H);
        scrollBlock(0, 0, W, H);
        float m = ui.dp(12), rh = ui.dp(44), gap = ui.dp(6);
        int cols = H < ui.dp(560) ? 2 : 1;
        int rows = (Rules.KEYS + cols - 1) / cols;
        float pw = Math.min(W - m * 2, ui.dp(cols == 2 ? 640 : 420));
        float ph = Math.min(H - m * 2, ui.dp(58) + rows * (rh + gap) + ui.dp(66));
        float x = (W - pw) / 2, y = (H - ph) / 2;
        ui.panel(x, y, pw, ph);
        g.color(Ui.TEXT);
        g.text("Rules", x + ui.dp(16), y + ui.dp(32), ui.dp(Ui.XL - 2), Gfx.ALIGN_LEFT, true);
        g.color(Ui.DIM);
        g.text(Ui.fit(g, ng ? "For the new game" : "From now on (kept in replays)", pw - ui.dp(146), ui.dp(Ui.S + 0.5f), false),
                x + ui.dp(92), y + ui.dp(31), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, false);
        ui.button("rules:close", x + pw - ui.dp(44), y + ui.dp(10), ui.dp(34), ui.dp(34), "✕", false, 13);
        float cw = (pw - ui.dp(16) * 2 - ui.dp(12) * (cols - 1)) / cols, vw = Math.min(ui.dp(140), cw * 0.48f);
        float y0 = y + ui.dp(54);
        for (int k = 0; k < Rules.KEYS; k++) {
            float cx = x + ui.dp(16) + (k / rows) * (cw + ui.dp(12)), cy = y0 + (k % rows) * (rh + gap);
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, Rules.KEY_NAMES[k], cw - vw - ui.dp(10), ui.dp(Ui.M), false), cx, cy + rh / 2 + ui.dp(5), ui.dp(Ui.M), Gfx.ALIGN_LEFT, false);
            boolean changed = v[k] != Rules.DEFAULTS[k];
            ui.dropdown("rule:" + k, cx + cw - vw, cy, vw, rh, Rules.CHOICES[k][v[k]], changed);
        }
        float by = y + ph - ui.dp(54), bw = (pw - ui.dp(16) * 2 - ui.dp(10)) / 2;
        ui.button("rules:reset", x + ui.dp(16), by, bw, ui.dp(42), "Back to normal", false, 13);
        ui.bigButton("rules:close", x + ui.dp(16) + bw + ui.dp(10), by, bw, ui.dp(42), "Done", Ui.ON);
    }

    /** Have the new game's rules been changed from normal? */
    private boolean ngRulesChanged() {
        for (int k = 0; k < Rules.KEYS; k++) if (ngRules[k] != Rules.DEFAULTS[k]) return true;
        return false;
    }

    /** The roles as a list over the screen: each with what it can do. */
    private void roleSheet(Gfx g, Content.Scenario sc) {
        int W = g.width(), H = g.height();
        g.color(0xC0000000);
        g.fillRect(0, 0, W, H);
        ui.area("rolesheet:close", 0, 0, W, H);
        int[] rs = rolesFor(sc);
        float m = ui.dp(12), pw = Math.min(W - m * 2, ui.dp(460));
        float tw = pw - ui.dp(70);
        float total = ui.dp(54);
        for (int r : rs) total += ui.dp(30) + Ui.lines(g, Roles.DESC[r], tw, ui.dp(12)) * ui.dp(12) * 1.3f + ui.dp(10);
        float ph = Math.min(H - m * 2, total);
        float x = (W - pw) / 2, y = (H - ph) / 2;
        ui.panel(x, y, pw, ph);
        g.color(Ui.TEXT);
        g.text("Play as", x + ui.dp(16), y + ui.dp(32), ui.dp(Ui.XL - 2), Gfx.ALIGN_LEFT, true);
        ui.button("rolesheet:close", x + pw - ui.dp(44), y + ui.dp(10), ui.dp(34), ui.dp(34), "✕", false, 13);
        // the list scrolls inside the sheet when it is taller than the screen
        float listY = y + ui.dp(50), listH = y + ph - listY - ui.dp(4);
        Scroller sc2 = scroller("roles");
        sc2.setMax(total - ui.dp(54) - listH + ui.dp(8));
        scrollBlock(0, 0, W, H);
        scrollArea(sc2, x, listY, pw, listH, false);
        g.save();
        g.clip(x, listY, pw, listH);
        float yy = listY - sc2.pos;
        int cur = chosenRole();
        for (int r : rs) {
            float h = ui.dp(30) + Ui.lines(g, Roles.DESC[r], tw, ui.dp(12)) * ui.dp(12) * 1.3f + ui.dp(6);
            if (yy > listY + listH) break;
            if (yy + h < listY) {
                yy += h + ui.dp(4);
                continue;
            }
            boolean on = r == cur;
            g.color(on ? 0xFF24426E : ("rolepick:" + r).equals(ui.pressed) ? 0xFF2C3746 : 0xFF202832);
            g.fillRoundRect(x + ui.dp(8), yy, pw - ui.dp(16), h, ui.dp(8));
            g.color(0xFF2E3A48);
            g.fillCircle(x + ui.dp(32), yy + ui.dp(22), ui.dp(14));
            Icons.draw(g, roleIcon(r), x + ui.dp(32), yy + ui.dp(22), ui.dp(15), on ? 0xFFFFFFFF : 0xFFC8D0DA);
            g.color(Ui.TEXT);
            g.text(Roles.NAMES[r], x + ui.dp(56), yy + ui.dp(21), ui.dp(Ui.L - 1), Gfx.ALIGN_LEFT, true);
            ui.wrap(Roles.DESC[r], x + ui.dp(56), yy + ui.dp(38), tw, ui.dp(12), Ui.DIM, 6);
            // a row cut by the list's edge takes taps only inside the list
            float ay0 = Math.max(yy, listY), ay1 = Math.min(yy + h, listY + listH);
            if (ay1 > ay0) ui.area("rolepick:" + r, x + ui.dp(8), ay0, pw - ui.dp(16), ay1 - ay0);
            yy += h + ui.dp(4);
        }
        g.restore();
        ui.button("rolesheet:close", x + pw - ui.dp(44), y + ui.dp(10), ui.dp(34), ui.dp(34), "✕", false, 13);
    }

    /** The preview of the chosen map in a square; returns false while it's still being drawn. */
    private final float[] prevBox = new float[32 * 4];

    boolean drawPreview(Gfx g, float pxx, float y, float ps) {
        return drawPreview(g, pxx, y, ps, true);
    }

    /** The preview, with or without its names and caption (the menu's backdrop has none). */
    boolean drawPreview(Gfx g, float pxx, float y, float ps, boolean captions) {
        requestPreview();
        if (captions) {
            g.color(0xFF1A2028);
            g.fillRoundRect(pxx, y, ps, ps, ui.dp(6));
        }
        Region pr = preview;
        Nation pn = previewNation;
        if (pr == null && pn == null || previewKey != key()) {
            if (captions) {
                g.color(Ui.DIM);
                g.text(previewFailed == key() ? "Couldn't draw the map: try another seed" : "Drawing the map...", pxx + ps / 2, y + ps / 2, ui.dp(Ui.M), Gfx.ALIGN_CENTER, false);
            }
            return false;
        }
        if (previewImg == null) {
            if (pr != null) {
                int st = pr.W > 1024 ? 4 : 2, iw = pr.W / st;
                previewImg = pf.newImage(iw, iw);
                int[] pix = new int[iw * iw];
                for (int yy = 0; yy < iw; yy++) for (int xx = 0; xx < iw; xx++) pix[yy * iw + xx] = MapPainter.tileColor(pr, xx * st, yy * st, false);
                previewImg.setPixels(pix, iw, iw);
            } else {
                // from the coarse layer only
                int iw = 768;
                previewImg = pf.newImage(iw, iw);
                previewImg.setPixels(NationPainter.preview(pn, iw), iw, iw);
            }
        }
        g.image(previewImg, pxx, y, ps, ps);
        if (!captions) return true;
        java.util.List<Region.Settlement> setts = pr != null ? pr.settlements : pn.settlements;
        String pname = pr != null ? pr.name : pn.name;
        int nstates = pr != null ? pr.states.size() : pn.states.size();
        float k = ps / (pr != null ? pr.W : pn.size);
        // the caption first: the names keep above it
        long people = 0;
        if (pn != null && pr == null) people = pn.totalResidents(); // (the countryside too, as the game counts them)
        else for (Region.Settlement s : setts) people += s.residents;
        // the country's name, and its people and states: on one line if it fits, else on two
        String cap = pname + ": " + WorldView.people(people) + " people, " + nstates + " states";
        String sub = WorldView.people(people) + " people, " + nstates + " states";
        boolean two = g.textWidth(cap, ui.dp(12), false) > ps - ui.dp(12);
        float bh = ui.dp(two ? 40 : 24);

        int placed = 0;
        for (int pass = 0; pass < 3; pass++)
            for (Region.Settlement s : setts) {
                int rank = s.capital ? 0 : s.kind == Region.S_CITY ? 1 : 2;
                if (rank != pass || (rank == 2 && (s.kind != Region.S_TOWN || ps < ui.dp(260)))) continue;
                float size = ui.dp(s.capital ? 13 : s.kind == Region.S_CITY ? 11.5f : 10);
                String name = (s.capital ? "★ " : "") + s.name;
                float tw = g.textWidth(name, size, true), lx = Math.max(pxx + tw / 2 + ui.dp(2), Math.min(pxx + ps - tw / 2 - ui.dp(2), pxx + s.cx * k));
                float ly = Math.min(y + ps - bh - ui.dp(3), Math.max(y + size + ui.dp(2), y + s.cy * k));
                boolean free = true;
                for (int q = 0; q < placed && free; q++)
                    free = lx + tw / 2 < prevBox[q * 4] || lx - tw / 2 > prevBox[q * 4 + 2] || ly < prevBox[q * 4 + 1] || ly - size > prevBox[q * 4 + 3];
                if (!free || placed >= 32) continue;
                prevBox[placed * 4] = lx - tw / 2;
                prevBox[placed * 4 + 1] = ly - size;
                prevBox[placed * 4 + 2] = lx + tw / 2;
                prevBox[placed * 4 + 3] = ly;
                placed++;
                g.color(0xFFFFFFFF);
                g.textHalo(name, lx, ly, size, Gfx.ALIGN_CENTER, true, 0xD0000000, ui.dp(1.3f));
            }
        g.color(0xD0000000);
        g.fillRect(pxx, y + ps - bh, ps, bh);
        g.color(0xFFFFFFFF);
        if (two) {
            g.text(Ui.fit(g, pname, ps - ui.dp(12), ui.dp(12), true), pxx + ui.dp(6), y + ps - ui.dp(24), ui.dp(12), Gfx.ALIGN_LEFT, true);
            g.text(Ui.fit(g, sub, ps - ui.dp(12), ui.dp(12), false), pxx + ui.dp(6), y + ps - ui.dp(8), ui.dp(12), Gfx.ALIGN_LEFT, false);
        } else g.text(cap, pxx + ui.dp(6), y + ps - ui.dp(8), ui.dp(12), Gfx.ALIGN_LEFT, false);
        return true;
    }

    Region previewRegion() {
        return previewKey == key() ? preview : null;
    }

    /** The preview map's towns (today's map or a nation's), or null while it's drawn: the editor picks from them. */
    java.util.List<Region.Settlement> previewSettlements() {
        if (previewKey != key()) return null;
        Region pr = preview;
        Nation pn = previewNation;
        return pr != null ? pr.settlements : pn != null ? pn.settlements : null;
    }

    /** The preview map's facilities, or null. */
    java.util.List<Region.Facility> previewFacilities() {
        if (previewKey != key()) return null;
        Region pr = preview;
        Nation pn = previewNation;
        return pr != null ? pr.facilities : pn != null ? pn.facilities : null;
    }

    /** The preview map's side in tiles, or 0. */
    int previewSide() {
        if (previewKey != key()) return 0;
        Region pr = preview;
        Nation pn = previewNation;
        return pr != null ? pr.W : pn != null ? pn.size : 0;
    }

    long key() {
        return ngSeed * 31 + ngPreset * 7 + ngSize + ngNational * 131L;
    }

    /** The small national map the tests use (8,192 tiles), also allowed in a code. */
    static final int SMALL_NATIONAL = 8192;

    static boolean isTestMap(int size) {
        for (int v : RegionGen.SIZES) if (v == size) return true;
        return size == 768 || size == 1024;
    }

    /** A real-scale map size (built by NationGen). */
    static boolean national(int size) {
        return Setup.national(size); // (Nation.SIZES, and the small test nation)
    }

    private void requestPreview() {
        final long k = key();
        if (previewKey == k || previewBusy || previewFailed == k || screen == S_LOADING) return;
        previewBusy = true;
        final int size = ngMapSize(), preset = ngPreset;
        final long seed = ngSeed;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    if (national(size)) {
                        // a real-scale map: the preview is its coarse layer
                        Nation n = NationGen.generate(size, preset, seed, settings.simThreads());
                        preview = null;
                        previewNation = n;
                    } else {
                        Region r = Setup.region(size, preset, seed, 1); // (today's maps: RegionGen; a real place: RealMapGen)
                        previewNation = null;
                        preview = r;
                    }
                    previewKey = k;
                } catch (Throwable e) {
                    previewFailed = k;
                } finally {
                    previewBusy = false;
                }
            }
        }, "preview");
        previewThread = t;
        t.start();
        if (previewImg != null) {
            previewImg.recycle();
            previewImg = null;
        }
    }

    private void start() {
        final List<Content.Scenario> list = scenariosFor(ngMode);
        startWith(baseUi.scenarioFor(list.isEmpty() ? null : list.get(Math.min(ngScenario, list.size() - 1))), chosenRole());
    }

    /** Starts a game of this scenario played as this role, on the map chosen on the Custom game screen. */
    void startWith(final Content.Scenario sc, final int role) {
        startWith(sc, role, ngMapSize(), ngPreset, ngSeed, true);
    }

    /** A containment mission: its own map (preset, size and seed), and its plan first (Setup starts it). */
    void startMission(Ops.Def d) {
        Content.Scenario sc = content.scenario(d.id);
        if (sc != null) startWith(sc, Setup.defaultRole(sc), d.size, d.preset, d.seed, false);
    }

    private void startWith(final Content.Scenario sc, final int role, final int size, final int preset, final long seed, boolean menuMap) {
        final long k = key();
        // the preview already built this map (or is building it): use it rather than building it again
        final Thread pt = previewThread;
        final boolean usePreview = menuMap && (previewKey == k || (previewBusy && pt != null));
        closeWorld();
        loadingFrom = S_NEW;
        screen = S_LOADING;
        loadingText = menuMap ? "Building " + ngSizeName().toLowerCase() + " (" + ngTypeName().toLowerCase() + ")..."
                : "Building the mission's map (" + Data.presetName(preset).toLowerCase() + ")...";
        loaded = null;
        loadError = null;
        final int gen = ++loadGen;
        new Thread(new Runnable() {
            public void run() {
                try {
                    Region pre = null;
                    if (usePreview) {
                        if (pt != null) pt.join();
                        if (previewKey == k) pre = preview;
                        // (a real-scale map: the nation the preview built, its game region made over it)
                        if (previewKey == k && pre == null && previewNation != null && previewNation.size == size) pre = Region.national(previewNation, null);
                    }
                    // the game changes its region (rubble, blown bridges): the preview mustn't show it, or be reused
                    preview = null;
                    previewKey = -1;
                    if (gen != loadGen) return;
                    World nw = Setup.newGame(content, size, preset, seed, sc, settings.simThreads(), role, settings.maxIndividuals, pre);
                    // the rules sheet's choices, as recorded inputs (a replay plays by the same rules)
                    for (int r = 0; r < Rules.KEYS; r++) Actions.rule(nw, r, ngRules[r]);
                    // stakes: what decisions cost and lead to (a recorded input, so a replay plays with them too)
                    if (ngStakes() > 0 && (sc == null || !"base".equals(sc.mode) && !Ops.isOps(sc))) Actions.stakes(nw, ngStakes() - 1); // (a base has its own difficulty)
                    opsUi.atStart(nw, sc); // challenge modifiers and side missions, as recorded inputs
                    // a planning phase for any game (a containment mission has its own already: Setup)
                    if (ngPlan && !nw.plan.enabled && (sc == null || !"base".equals(sc.mode)))
                        Actions.planBegin(nw, 60, Plan.Z_PLAYER, -1, Setup.outbreakX, Setup.outbreakY, 0);
                    loadingText = "Putting everyone in place...";
                    startX = Setup.originX;
                    startY = Setup.originY;
                    outbreakX = Setup.outbreakX;
                    outbreakY = Setup.outbreakY;
                    publish(gen, nw);
                } catch (Throwable t) {
                    if (gen == loadGen) loadError = t;
                }
            }
        }, "build").start();
    }

    volatile float startX, startY, outbreakX, outbreakY;
    volatile Replay loadedReplay;

    /** Hands a world built in the background to the game, unless its load was cancelled (then it's shut down). */
    private boolean publish(int gen, World nw) {
        synchronized (inbox) {
            if (gen != loadGen) {
                nw.shutdown();
                return false;
            }
            loaded = nw;
            return true;
        }
    }

    /** Back during loading: the background load carries on but its result is thrown away. */
    private void cancelLoading() {
        synchronized (inbox) {
            loadGen++;
            World nw = loaded;
            loaded = null;
            if (nw != null) nw.shutdown();
        }
        loadedReplay = null;
        loadError = null;
        screen = loadingFrom;
        toast("Cancelled");
    }

    /** Builds a replay in the background, then plays it. */
    void playReplay(final String file) {
        closeWorld();
        loadingFrom = screen == S_LOADING ? S_MENU : screen;
        screen = S_LOADING;
        loadingText = "Rebuilding the outbreak from its start...";
        loaded = null;
        loadError = null;
        final int gen = ++loadGen;
        new Thread(new Runnable() {
            public void run() {
                try {
                    InputStream in = pf.openRead(file);
                    Replay r = Replay.load(content, in, settings.simThreads());
                    r.snapCap = Math.min(r.snapCap, Math.max(8L << 20, pf.maxMemory() / 8)); // (snapshots to seek with: a share of the heap)
                    in.close();
                    startX = Setup.originX;
                    startY = Setup.originY;
                    loadedReplay = r;
                    if (!publish(gen, r.w)) loadedReplay = null;
                } catch (Throwable t) {
                    if (gen == loadGen) loadError = t;
                }
            }
        }, "replay").start();
    }

    // ------------------------------------------------------------------ seeking in a replay

    /** The tick a replay is being taken to (played on fast, after a snapshot is loaded if one has to be), or -1. */
    long seekTarget = -1;
    /** A snapshot being loaded in the background for a seek, and what came of it. */
    private boolean seekLoading;
    private volatile World seekLoaded;
    private volatile Replay.Snap seekSnap;
    private volatile Throwable seekError;
    /** The camera follows the replay's camera path (until the player moves it). */
    boolean pathOn = true;

    /** Takes the replay to a tick: back (or far ahead) by a snapshot, then played on as fast as the phone can. */
    void seekTo(long tick) {
        if (replay == null || seekLoading) return;
        tick = Math.max(0, Math.min(replay.endTick, tick));
        seekTarget = tick;
        seekFrom = w.tick;
        if (!replay.needsLoad(tick)) return;
        final Replay rp = replay;
        final Replay.Snap s = rp.nearest(tick);
        seekLoading = true;
        seekLoaded = null;
        seekError = null;
        new Thread(new Runnable() {
            public void run() {
                try {
                    World nw = rp.load(s);
                    seekSnap = s;
                    seekLoaded = nw;
                } catch (Throwable t) {
                    seekError = t;
                }
            }
        }, "seek").start();
    }

    /** A seek's share done, 0..1 (for the progress shown), or -1 when there's none. */
    float seekProgress() {
        if (replay == null || seekTarget < 0) return -1;
        if (seekLoading) return 0;
        return 1f - Math.max(0, seekTarget - w.tick) / (float) Math.max(1, seekTarget - Math.min(seekTarget, seekFrom));
    }

    private long seekFrom;

    /** Once a frame in a replay: a loaded snapshot put in place, then the replay played on towards the target. */
    private void seekStep() {
        if (seekLoading) {
            if (seekError != null) {
                seekLoading = false;
                seekTarget = -1;
                toast("Couldn't go there: " + seekError.getMessage());
                seekError = null;
            } else if (seekLoaded != null) {
                World old = w;
                WorldView oldView = view;
                w = seekLoaded;
                seekLoaded = null;
                seekLoading = false;
                replay.adopt(w, seekSnap);
                view = new WorldView(w, pf);
                applySettings();
                closeInspector();
                cam.follow = -1;
                cam.followVehicle = -1;
                ended = w.ended;
                if (oldView != null) oldView.map.clear();
                old.shutdown();
                seekFrom = w.tick;
            }
            return;
        }
        if (seekTarget < 0) return;
        if (seekFrom > w.tick || seekFrom < 0) seekFrom = w.tick;
        long t0 = System.nanoTime();
        stepping = true;
        while (w.tick < seekTarget && !replay.done() && System.nanoTime() - t0 < 24_000_000L) replay.step();
        stepping = false;
        if (w.tick >= seekTarget || replay.done()) {
            seekTarget = -1;
            seekFrom = -1;
        }
    }

    /** The tool a role starts with. */
    String defaultTool() {
        switch (w.roles.role) {
            case Roles.GOD: return "dead";
            case Roles.PRECINCT: return "send";
            case Roles.OFFICER:
            case Roles.SURVIVOR: return "look";
            case Roles.BASE: return "build";
            default: return "orders";
        }
    }

    /** A loaded game says where things stand once it's on the screen. */
    private boolean wantSummary;

    /** What's happening, in three short lines: the time and alert, the numbers, the latest big event. */
    String situation() {
        int[] n = hudNumbers(w);
        String last = alerts.items.isEmpty() ? null : alerts.items.get(0).text;
        if (last == null && w.news.headline != null) last = w.news.headline.text;
        return w.clock() + ", alert " + ALERT_PLAIN[w.gov.level].toLowerCase() + ". "
                + WorldView.people(n[0]) + " people alive, " + WorldView.people(n[1]) + " zombies. "
                + (last != null ? "Latest: " + last : "All quiet so far.");
    }

    private void loadFrom(final String name) {
        wantSummary = true;
        String fid = name.endsWith(".sav") ? name.substring(0, name.length() - 4) : name;
        pendingFollow = pf.pref("follow." + fid, "");
        waitForSave();
        closeWorld();
        loadingFrom = screen == S_LOADING ? S_MENU : screen;
        screen = S_LOADING;
        loadingText = "Loading...";
        loaded = null;
        loadError = null;
        final int gen = ++loadGen;
        new Thread(new Runnable() {
            public void run() {
                try {
                    World nw;
                    InputStream in = pf.openRead(name);
                    try {
                        nw = SaveIO.load(content, in, settings.simThreads());
                    } catch (Throwable t) {
                        in.close();
                        if (gen == loadGen) {
                            if (t instanceof SaveIO.TooOld) {
                                // not damaged, just too old: the player decides whether to keep it
                                tooOld = name;
                                loadError = t;
                            } else quarantine(name, t);
                        }
                        return;
                    }
                    in.close();
                    nw.maxIndividuals = settings.maxIndividuals;
                    startX = (nw.camX0 + nw.camX1) / 2;
                    startY = (nw.camY0 + nw.camY1) / 2;
                    if (startX <= 0) {
                        startX = nw.r.city().cx * 16f;
                        startY = nw.r.city().cy * 16f;
                    }
                    publish(gen, nw);
                } catch (Throwable t) {
                    if (gen == loadGen) loadError = t;
                }
            }
        }, "load").start();
    }

    /**
     * A save that can't be read is put aside (renamed to .bad, so Continue and the slots stop offering it) and
     * the player is told, with a way back to the menu.
     */
    private void quarantine(String name, Throwable t) {
        String base = name.endsWith(".sav") ? name.substring(0, name.length() - 4) : name;
        boolean moved = pf.rename(name, base + ".bad");
        if (moved) pf.setPref("info." + base, "");
        loadError = new java.io.IOException("Couldn't read the save " + (base.equals("autosave") ? "\"Autosave\"" : "\"" + base + "\"")
                + ": it may be damaged (" + t.getMessage() + ")." + (moved ? " It has been put aside as " + base + ".bad." : ""));
    }

    private float spin;
    /** How long the loading screen has been up (reset when one opens). */
    private float loadingT;
    private int loadingSeen = -1;

    private void loading(Gfx g, float dt) {
        if (loadingSeen != loadGen) {
            loadingSeen = loadGen;
            loadingT = 0;
        }
        int W = g.width(), H = g.height();
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, H);
        spin += dt;
        g.color(Ui.ACCENT);
        for (int i = 0; i < 8; i++) {
            float a = spin * 4 + i * 0.785f;
            g.color(((40 + i * 26) << 24) | 0xE0453A);
            g.fillCircle(W / 2f + (float) Math.cos(a) * ui.dp(22), H / 2f + (float) Math.sin(a) * ui.dp(22), ui.dp(5));
        }
        g.color(Ui.TEXT);
        g.text(loadingText, W / 2f, H / 2f + ui.dp(60), ui.dp(15), Gfx.ALIGN_CENTER, false);
        // what the build is doing now and for how long, so a slow phone is seen to be working; and a way out
        // (the back gesture does the same, but in full screen it isn't obvious)
        loadingT += dt;
        String st = Setup.stage;
        if (st != null && st.length() > 0) {
            g.color(Ui.DIM);
            float sts = Ui.shrink(g, st + "...", W - ui.dp(32), ui.dp(13), ui.dp(10), false);
            g.text(Ui.fit(g, st + "...", W - ui.dp(32), sts, false), W / 2f, H / 2f + ui.dp(86), sts, Gfx.ALIGN_CENTER, false);
        }
        if (loadingT > 3) {
            g.color(Ui.DIM);
            g.text((int) loadingT + " s", W / 2f, H / 2f + ui.dp(108), ui.dp(12), Gfx.ALIGN_CENTER, false);
        }
        float cw = ui.dp(140), ch = ui.dp(44);
        ui.button("loadcancel", (W - cw) / 2, H - ch - ui.dp(48), cw, ch, "Cancel", false, 14);
        if (loadError != null) {
            Throwable le = loadError;
            if (le instanceof SaveIO.TooOld) error = "The save " + saveTitle(tooOld) + " was made with an older version of the game, which this one can't read. "
                    + "Delete it to start afresh, or keep it (an older version of the game can still play it).";
            else error = le instanceof java.io.IOException && le.getMessage() != null && le.getMessage().startsWith("Couldn't read the save")
                    ? le.getMessage() : "Something went wrong: " + le;
            loadError = null;
            crashedWorld = false;
            return;
        }
        World nw = loaded;
        if (nw != null) {
            loaded = null;
            w = nw;
            replay = loadedReplay;
            loadedReplay = null;
            bestNoted = w.roles.containedAt >= 0;
            view = new WorldView(w, pf);
            applySettings();
            cam.setScreen(W, H, w.r.px());
            cam.cx = startX;
            cam.cy = startY;
            cam.zoom = w.mode == World.MODE_SURVIVOR ? 1.4f : 0.75f;
            int ro = w.roles.role;
            if (w.tick < 5 && replay == null && ro != Roles.GOD && ro != Roles.PRESIDENT && ro != Roles.MILITARY) {
                // a new game starts on the player's own piece (a city, a station, a squad, the person); the way to
                // the outbreak is a button while it's out of view
                float[] p = w.roles.focusOf(w.roles.current);
                cam.cx = p[0];
                cam.cy = p[1];
                cam.zoom = Math.max(p[2], ro == Roles.INCIDENT ? 0.25f : 0.5f);
                if (w.playerEnt >= 0) cam.zoom = w.mode == World.MODE_SURVIVOR ? 1.4f : 1.0f;
            }
            prevX = cam.cx;
            prevY = cam.cy;
            prevZoom = cam.zoom;
            if (w.playerEnt >= 0) cam.follow = w.playerEnt;
            screen = S_PLAY;
            paused = false;
            speedIdx = replay != null || tut.active ? 0 : lastSpeed();
            if (wantSummary && replay == null && !w.ended) toast(situation());
            wantSummary = false;
            tool = replay != null ? "look" : defaultTool();
            ended = w.ended;
            closeInspector();
            sinceAutosave = 0;
            achieved = 0;
            if (w.scenario != null && w.tick < 5) toast(w.scenario.name);
            if (w.base.enabled && replay == null) baseUi.maybeTips();
            if (w.tick < 5 && w.roles.role == Roles.SURVIVOR && w.playerEnt >= 0) {
                // where the outbreak is, from here
                float dx = outbreakX - w.e.x[w.playerEnt], dy = outbreakY - w.e.y[w.playerEnt];
                float km = (float) Math.sqrt(dx * dx + dy * dy) / 16f * 0.025f;
                if (km > 0.2f) toast("The outbreak is " + (km >= 10 ? "" + Math.round(km) : String.format("%.1f", km)) + " km " + compass(dx, dy) + ". Find somewhere safe.");
            }
        }
    }

    void applySettings() {
        if (view != null) {
            view.lean3d = watch.lean3d(settings.lean3d);
            view.blood = settings.blood;
            view.healthBars = settings.healthBars;
            view.names = settings.names;
            view.unitNames = settings.unitNames;
            view.effects = watch.effects(settings.effects);
            view.map.realistic = settings.realistic;
            view.setClean(settings.mapStyle == 1);
        }
        if (w != null && replay == null) Actions.maxIndividuals(w, watch.maxIndividuals(settings.maxIndividuals));
        audio.applySettings(settings);
        WorldView.palette(settings.colourBlind);
    }

    private void closeWorld() {
        menuCam = false;
        if (w != null) w.shutdown();
        if (view != null) view.map.clear();
        w = null;
        view = null;
        replay = null;
    }

    // ------------------------------------------------------------------ playing

    private void play(Gfx g, float dt) {
        int W = g.width(), H = g.height();
        cam.dp = ui.d;
        if (pendingFollow != null && w != null) {
            // a loaded game: the camera follows what it followed when it was saved
            applyFollow(pendingFollow);
            pendingFollow = null;
        }
        if (hideUi) {
            cam.setInsets(0, 0, 0, 0);
            freeL = freeT = 0;
            freeR = W;
            freeB = H;
        } else layout(W, H);
        if (landOf != w.r) {
            // where the land is, for framing the whole country on a tall screen
            landOf = w.r;
            int n = 64;
            boolean[] cells = new boolean[n * n];
            for (int cy = 0; cy < n; cy++)
                for (int cx = 0; cx < n; cx++) {
                    int land = 0, all = 0;
                    for (int k = 0; k < 16; k++) {
                        int tx = (int) ((cx + (k % 4 + 0.5f) / 4f) * w.r.W / n), ty = (int) ((cy + (k / 4 + 0.5f) / 4f) * w.r.H / n);
                        all++;
                        // (a national map: its coarse cover, no chunk is made for this)
                        if (w.r.nation != null) {
                            if (!Nation.wet(w.r.nation.coverAt(tx, ty))) land++;
                            continue;
                        }
                        int t = w.r.t(tx, ty);
                        if (t != Tile.WATER && t != Tile.DEEP) land++;
                    }
                    cells[cy * n + cx] = land * 2 >= all;
                }
            cam.setLand(cells, n);
        }
        cam.setScreen(W, H, w.r.px());
        // follow
        if (cam.follow >= 0) {
            int f = cam.follow;
            if (w.e.loc[f] == Ents.FREE || w.e.loc[f] == Ents.BODY) {
                cam.cx += (w.e.x[f] - cam.cx) * Math.min(1, dt * 5);
                cam.cy += (w.e.y[f] - cam.cy) * Math.min(1, dt * 5);
            } else if (w.e.loc[f] == Ents.INSIDE) {
                // hiding: the building's door
                cam.cx += (w.e.x[f] - cam.cx) * Math.min(1, dt * 5);
                cam.cy += (w.e.y[f] - cam.cy) * Math.min(1, dt * 5);
            } else if (w.e.loc[f] == Ents.ABOARD && w.e.vehicle[f] >= 0) {
                cam.cx = w.veh.x[w.e.vehicle[f]];
                cam.cy = w.veh.y[w.e.vehicle[f]];
            }
        }
        float[] fp = followPoint();
        if (fp != null) {
            cam.cx += (fp[0] - cam.cx) * Math.min(1, dt * 5);
            cam.cy += (fp[1] - cam.cy) * Math.min(1, dt * 5);
        }
        if (cam.followVehicle >= 0 && w.veh.state[cam.followVehicle] != Vehicles.V_NONE) {
            cam.cx += (w.veh.x[cam.followVehicle] - cam.cx) * Math.min(1, dt * 5);
            cam.cy += (w.veh.y[cam.followVehicle] - cam.cy) * Math.min(1, dt * 5);
        }
        if (replay != null && pathOn && replay.path.size() > 0 && !seekLoading) {
            // the replay's camera path: the view glides along it (the step under way counted in, so it doesn't stutter)
            float[] p = replay.path.at(w.tick + (w.strategic ? acc / World.STRATEGIC_DT * 200 : acc / World.DT));
            cam.cx = p[0];
            cam.cy = p[1];
            cam.zoom = p[2];
        }
        cam.update(dt, w.r.px());
        if (replay == null) {
            // the camera is an input to the simulation: what's in view is simulated person by person
            w.camX0 = cam.x0();
            w.camY0 = cam.y0();
            w.camX1 = cam.x1();
            w.camY1 = cam.y1();
            w.camDetail = cam.zoom >= 0.3f && !w.strategic;
            // fast-forward speeds fold the simulation into numbers; normal speeds bring the detail back
            if (speedIdx > maxSpeedIdx()) {
                speedIdx = maxSpeedIdx();
                toast("Can't fast-forward while you're playing a person");
            }
            boolean wantStrategic = SPEEDS[speedIdx] >= 60;
            if (wantStrategic != w.strategic) {
                Actions.strategic(w, wantStrategic);
                if (wantStrategic && !w.strategic) speedIdx = maxSpeedIdx();
            }
        } else if (replay.done() && !paused) {
            // the end of the recording: from here on, it's yours
            paused = true;
            toast("End of the recording: press play to take over");
        }
        if (alertOf != w) takeAlerts();
        // step the simulation, within a time budget
        if (replay != null && (seekLoading || seekTarget >= 0)) {
            // going somewhere in the replay: no time passes as usual until it gets there
            seekStep();
            acc = 0;
        } else if (!paused && screen == S_PLAY && dt > 0) {
            if (replay != null && replay.done()) {
                replay = null;
                w.director.replaying = false;
            }
            if (skipping && (w.playerEnt < 0 || w.ended || replay != null || deadNear(SKIP_SAFE * 0.8f))) {
                skipping = false;
                if (w.playerEnt >= 0 && !w.ended) toast("Zombies are close: back to 1x");
                speedIdx = 0;
            }
            // skipping ahead: everyone still in person, as fast as the device can step (what can't be done is dropped)
            int speed = skipping ? 3000 : SPEEDS[speedIdx];
            if (replay != null && w.strategic) speed = Math.max(speed, 360);
            acc += dt * speed;
            float stepDt = w.strategic ? World.STRATEGIC_DT : World.DT;
            long t0 = System.nanoTime();
            int steps = 0;
            double simulated = 0;
            stepping = true;
            if (w.plan.active) acc = 0; // (planning: no time passes until Start outbreak)
            while (acc >= stepDt) {
                if (replay != null) {
                    if (replay.done()) break;
                    replay.beforeStep();
                    stepDt = w.strategic ? World.STRATEGIC_DT : World.DT;
                }
                w.step();
                if (replay != null) replay.afterStep(); // (a snapshot to seek back to, every so often)
                acc -= stepDt;
                simulated += stepDt;
                steps++;
                if (w.stakes.card != null && replay == null) {
                    // a decision to make: the game waits for it
                    acc = 0;
                    break;
                }
                if (w.stats.rec.alertSeq != alertSeen && takeAlerts()) {
                    // something the player asked to be stopped for: the rest of this frame's time is dropped
                    acc = 0;
                    break;
                }
                if (System.nanoTime() - t0 > 28_000_000L) {
                    // the device can't keep up: drop the rest rather than fall further behind (the label says so)
                    acc = 0;
                    break;
                }
            }
            stepping = false;
            float rate = (float) (simulated / dt);
            achieved = achieved <= 0 ? rate : achieved + (rate - achieved) * Math.min(1, dt * 1.5f);
            // a save every few minutes, so a crash or a killed app loses little
            sinceAutosave += dt;
            if (sinceAutosave >= AUTOSAVE_EVERY && replay == null && !w.ended) {
                sinceAutosave = 0;
                autosave();
            }
        }
        if (w.ended && !ended) {
            ended = true;
            paused = true;
            recordBest();
        }
        if (!bestNoted && w.roles.containedAt >= 0) {
            bestNoted = true;
            recordBest();
        }
        audio.update(w, cam, settings, dt, paused || screen != S_PLAY, skipping ? 3000 : SPEEDS[speedIdx]);
        view.selected = inspSquad;
        view.selectedFormation = inspFormation;
        view.inspectEnt = inspEnt;
        view.inspectVehicle = inspVeh;
        view.inspectSettle = inspSettle;
        if (!hideUi) {
            view.labelArea(freeL, freeT, freeR, freeB);
            for (int k = 0; k < hudKeepN; k++) view.keepOut(hudKeep[k * 4], hudKeep[k * 4 + 1], hudKeep[k * 4 + 2], hudKeep[k * 4 + 3]);
            // the notice in the middle of the map: no label under it
            if (msg != null && msgT > 0) {
                toastLayout(g);
                view.keepOut(toastX - ui.dp(4), toastY - ui.dp(4), toastX + toastW + ui.dp(4), toastY + toastH + ui.dp(4));
            }
        }
        hudKeepN = 0;
        // screen shake: only the picture moves (the camera the simulation sees is set above)
        float shX = settings.shake && !settings.reduceMotion ? audio.shakeX * ui.d / cam.zoom : 0, shY = settings.shake && !settings.reduceMotion ? audio.shakeY * ui.d / cam.zoom : 0;
        cam.cx += shX;
        cam.cy += shY;
        view.juice.popups = settings.popups;
        view.juice.reduceMotion = settings.reduceMotion;
        view.juice.fast = skipping || SPEEDS[speedIdx] >= 60 || w.strategic;
        view.draw(g, cam, dt);
        cam.cx -= shX;
        cam.cy -= shY;
        int juiceCue = view.juice.takeCue();
        if (juiceCue >= 0) audio.cue(juiceCue, 1);
        if (!hideUi) {
            hud(g);
            audio.drawCaptions(g, ui.d, (freeL + freeR) / 2, freeB - ui.dp(40)); // above the radio line
        } else {
            ui.button("showui", W - ui.dp(52), ui.dp(10), ui.dp(44), ui.dp(34), "UI", false, 12);
        }
        if (!hideUi) stakesOverlay(g);
        if (!hideUi && planUi.on()) planUi.draw(g);
        if (w.ended && screen == S_PLAY && !hideUi) endPanel(g);
    }

    private boolean bestNoted;

    private String fmt(int n) {
        return WorldView.fmt(n);
    }

    // ------------------------------------------------------------------ the play screen's layout

    /** Is the screen wider than tall (the side layout: a tool rail on the left, sheets on the right)? */
    boolean landscape;
    /** The map area left free by the bars and panels, in pixels. */
    float freeL, freeT, freeR, freeB;
    private float topH, railW, paletteW, sheetW;
    private Region landOf;

    /** Works out where the bars go this frame and tells the camera what's covered. */
    private void layout(int W, int H) {
        landscape = W > H * 1.15f;
        topH = ui.dp(landscape ? 46 : 70) + (goalShown() ? ui.dp(GOAL_H) : 0) + (stakesShown() ? ui.dp(RES_H) : 0);
        float bottom = 0, left = 0, right = 0;
        boolean pal = palette() != null && !inspectorOpen();
        if (landscape) {
            railW = ui.dp(60);
            paletteW = pal ? sideFit(palette(), W, H) : 0;
            sheetW = inspectorOpen() ? Math.min(ui.dp(340), W * 0.42f) : 0;
            left = railW + paletteW;
            if (replayBarShown()) bottom = dir.replayBarH(true);
            right = sheetW;
        } else {
            railW = paletteW = sheetW = 0;
            toolbarH = ui.dp(60);
            bottom = toolbarH + (inspectorOpen() ? inspectorH : pal ? paletteFixedH() : replayBarShown() ? dir.replayBarH(false) : 0);
        }
        freeL = left;
        freeT = topH;
        freeR = W - right;
        freeB = H - bottom;
        cam.setInsets(left, topH, right, bottom);
    }

    /** The palette's height: a caption and its rows (the same for a tool whichever option is picked). */
    private float paletteFixedH() {
        float wdt = (lastG != null ? lastG.width() : 0) - ui.dp(8);
        int rows = wrapped(palette(), wdt).size();
        // a tool with categories keeps the height of its tallest, so the map doesn't jump between them
        String t = tool;
        if (t.equals("police") || t.equals("army") || t.equals("build") && w.roles.role == Roles.GOD) {
            String keep = palCat.get(t);
            String[] cats = t.equals("build") ? new String[]{"def", "ground", "people"} : new String[]{"units", "veh", "sq"};
            for (String c : cats) {
                palCat.put(t, c);
                rows = Math.max(rows, wrapped(palette(), wdt).size());
            }
            if (keep == null) palCat.remove(t);
            else palCat.put(t, keep);
        }
        return ui.dp(rows == 0 ? 30 : PAL_CAP) + ui.dp(PAL_ROW) * rows + ui.dp(rows == 0 ? 0 : 4);
    }

    /** The portrait palette: a caption line, then each row of options as one strip that scrolls sideways when full. */
    private static final float PAL_CAP = 20, PAL_ROW = 40;

    // ------------------------------------------------------------------ the HUD

    private String hudKey;
    private String hudLine;
    private long headlineSeen = -1;
    private News.Item headlineItem;
    private float rippleX, rippleY, rippleT = 9;
    private float pingX, pingY, pingT = 9;
    private float detailCueT;
    private boolean wasDetail = true;

    /** A clock reading for a game time (game minutes since the start): "Day 2  14:05". One formatter for every screen. */
    static String clockAt(double minutes) {
        double h = World.START_HOUR + minutes / 60.0;
        int day = 1 + (int) (h / 24.0);
        int hh = (int) (h % 24.0), mm = (int) (minutes % 60.0);
        if (mm < 0) mm += 60;
        return "Day " + day + "  " + (hh < 10 ? "0" : "") + hh + ":" + (mm < 10 ? "0" : "") + mm;
    }

    /** The undo icon's label: what it was for, and its seconds left; the icon's top this frame (-1: none). */
    private String undoSeen;
    /** The radio's lines over the map: one (shut) or three. */
    boolean radioOpen;
    private int undoSeenN;
    private float undoShowT, undoTop = -1;

    private void hud(Gfx g) {
        int W = g.width(), H = g.height();
        float m = ui.dp(8);
        // what happens on the map under the bars first: the tap ripple, an order's flag
        rippleT += 0.016f;
        pingT += 0.016f;
        if (rippleT < 0.45f) {
            float k = rippleT / 0.45f;
            g.color(MapPainter.alpha(0xFFFFFFFF, (1 - k) * 0.8f));
            g.strokeCircle(rippleX, rippleY, ui.dp(8 + 26 * k), ui.dp(2));
        }
        if (pingT < 2.5f) view.flag(g, cam.toScreenX(pingX), cam.toScreenY(pingY), 0xFFFFE040);
        if (tool.equals("orders")) {
            // a route being laid down, and a cordon's first end
            for (int k = 0; k + 1 < routePts.size(); k += 2) {
                float fx = cam.toScreenX(routePts.get(k)), fy = cam.toScreenY(routePts.get(k + 1));
                if (k >= 2) {
                    g.color(0xC0FFE040);
                    g.line(cam.toScreenX(routePts.get(k - 2)), cam.toScreenY(routePts.get(k - 1)), fx, fy, ui.dp(2));
                }
                view.flag(g, fx, fy, 0xFFFFF0A0);
            }
            if (cordonAX >= 0) view.flag(g, cam.toScreenX(cordonAX), cam.toScreenY(cordonAY), 0xFF60A0FF);
        }
        view.calloutsAll = settings.popups >= 2;
        view.juice.hud(g, freeL, freeT, freeR, freeB, ui.d);
        view.zonesShown = tool.equals("town") ? -2 : inspSettle >= 0 ? inspSettle : -1;
        alertArrows(g);
        boolean goLive = outbreakMarker(g);
        topBar(g, W);
        float y = topH;
        // the latest headline: one line, for a few seconds
        News.Item hl = w.news.headline;
        if (hl != headlineItem) {
            headlineItem = hl;
            headlineSeen = System.currentTimeMillis();
        }
        // (only with every pop-up on: otherwise the headlines go to the bell and the radio's log)
        if (settings.popups >= 2 && hl != null && System.currentTimeMillis() - headlineSeen < 6000 && w.time - hl.time < 60) {
            float x0 = freeL + m, x1 = freeR - m, ts = ui.dp(12.5f);
            // a long headline wraps onto a second line rather than being cut short
            String[] hls = Ui.wrapped(g, Names.readable(hl.text), x1 - x0 - ui.dp(20), ts).lines;
            int nl = Math.min(2, hls.length);
            float hh = ui.dp(12) + ts * 1.3f * nl;
            float a = Math.min(1, (6000 - (System.currentTimeMillis() - headlineSeen)) / 600f);
            g.color(MapPainter.alpha(0xFF5A1414, 0.92f * a));
            g.fillRoundRect(x0, y + m * 0.5f, x1 - x0, hh, ui.dp(8));
            g.color(MapPainter.alpha(0xFFFF8A70, a));
            g.fillRoundRect(x0, y + m * 0.5f, ui.dp(4), hh, ui.dp(2));
            g.color(MapPainter.alpha(0xFFFFEDE6, a));
            for (int k = 0; k < nl; k++)
                g.text(Ui.fit(g, hls[k], x1 - x0 - ui.dp(20), ts, true), x0 + ui.dp(12), y + m * 0.5f + ui.dp(6) + ts * 1.3f * k + ts * 0.98f, ts, Gfx.ALIGN_LEFT, true);
            ui.area("radio", x0, y + m * 0.5f, x1 - x0, hh);
            keepHud(x0, y + m * 0.5f, x1, y + m * 0.5f + hh);
            y += hh + m * 0.5f;
        }
        y = alertBanner(g, y);
        if (baseUi.on() && !w.ended) y = baseUi.hud(g, y);
        opsUi.drain();
        planUi.drain();
        if (opsUi.on() && !w.ended) y = opsUi.hud(g, y);
        // the map's key, under the bar on the left; the minimap on the right
        float ky = y + m;
        legendB = -1;
        if (legendOpen || view.overlay > WorldView.OV_INFECTION) {
            // sideways the screen is short: a wider key, in columns
            float lw = Math.min(ui.dp(landscape ? 420 : 230), (freeR - freeL) - ui.dp(140));
            float lh = legendPanel(g, freeL + m, ky, lw);
            keepHud(freeL + m, ky, freeL + m + lw, ky + lh);
            legendR = freeL + m + lw;
            legendB = ky + lh;
            ky += lh + m;
        } else {
            // the same dark square as the numbers' button under it
            g.color(0xD0101318);
            g.fillRoundRect(freeL + m, ky, ui.dp(36), ui.dp(36), ui.dp(10));
            ui.iconButton("legend", freeL + m, ky, ui.dp(36), ui.dp(36), "help", "", false);
            keepHud(freeL + m - ui.dp(2), ky - ui.dp(2), freeL + m + ui.dp(38), ky + ui.dp(38));
        }
        // sideways, an open sheet takes the right of the screen: the minimap gives the map beside it back
        boolean mm = settings.minimap && cam.zoom > 0.25f && !w.strategic && !(landscape && inspectorOpen());
        // the numbers: a panel that opens and closes, under the key's button (or the key)
        {
            float sy0 = legendOpen || view.overlay > WorldView.OV_INFECTION ? ky : ky + ui.dp(44);
            float room = freeR - freeL - m * 2 - (mm ? ui.dp(114) : 0);
            float sh = statsPanel(g, freeL + m, sy0, Math.min(ui.dp(250), room), freeB - ui.dp(90) - sy0);
            survCardY = sy0 + (statsOpen ? sh : ui.dp(38)) + m;
            keepHud(freeL + m - ui.dp(2), sy0 - ui.dp(2), freeL + m + (statsOpen ? Math.min(ui.dp(250), room) : ui.dp(38)), sy0 + sh + ui.dp(2));
        }
        if (mm) {
            minimap(g, freeR - ui.dp(104) - m, y + m, ui.dp(104));
            keepHud(freeR - ui.dp(108) - m, y + m - ui.dp(4), freeR - m + ui.dp(4), y + m + ui.dp(108));
        }
        if (w.r.credit != null && (mm || cam.zoom <= 0.25f || w.strategic)) {
            // a real place: its map data's credit, under the minimap (or, zoomed out to the map, in its corner)
            float cy = mm ? y + m + ui.dp(104) + ui.dp(11) : freeB - ui.dp(6);
            float cs = ui.dp(9);
            g.color(0xB0000000);
            float tw = g.textWidth(w.r.credit, cs, false);
            g.fillRect(freeR - m - tw - ui.dp(4), cy - cs, tw + ui.dp(4), cs + ui.dp(3));
            g.color(0xFFE0E0E0);
            g.text(w.r.credit, freeR - m - ui.dp(2), cy, cs, Gfx.ALIGN_RIGHT, false);
        }
        {
            // the alerts drawer and the places (bookmarks and search), down the right of the map
            alerts.update(w);
            if (!marks.loaded(w)) marks.load(pf, w, outbreakX > 0 ? outbreakX : startX, outbreakY > 0 ? outbreakY : startY);
            float bs = ui.dp(40), bx = freeR - m - bs, by0 = y + m + (mm ? ui.dp(114) : 0);
            ui.iconButton("drawer:alerts", bx, by0, bs, bs, "alert", "", drawer == 1);
            int un = alerts.unread();
            if (un > 0) {
                String n = un > 9 ? "9+" : "" + un;
                float ts = ui.dp(Ui.S - 1), cw = Math.max(ui.dp(18), g.textWidth(n, ts, true) + ui.dp(8));
                g.color(Ui.ACCENT);
                g.fillRoundRect(bx + bs - cw + ui.dp(4), by0 - ui.dp(4), cw, ui.dp(18), ui.dp(9));
                g.color(0xFFFFFFFF);
                g.text(n, bx + bs - cw / 2 + ui.dp(4), by0 + ui.dp(9.5f), ts, Gfx.ALIGN_CENTER, true);
            }
            ui.iconButton("drawer:places", bx, by0 + bs + ui.dp(6), bs, bs, "map", "", drawer == 2);
            keepHud(bx - ui.dp(4), by0 - ui.dp(6), freeR, by0 + bs * 2 + ui.dp(10));
        }
        // pass-and-play: whose turn it is, and the hand-over
        if (w.roles.players > 1 && replay == null) {
            ui.button("handover", freeL + m + ui.dp(44), y + m, ui.dp(64), ui.dp(34), "P" + (w.roles.current + 1) + " ▸", false, 12);
        }
        bottomBars(g);
        if (replayBarShown()) dir.replayBar(g, freeL, freeB, freeR - freeL, dir.replayBarH(landscape));
        if (stickOn()) joystick(g);
        survTop = survActX = survCardB = -1;
        if (survOn()) survivalHud(g);
        if (replay == null && (w.orders.possessing || w.orders.driven >= 0) && !w.surv.enabled) {
            // God's person or vehicle: the way back to watching, over the stick
            float bw = ui.dp(108), bh = ui.dp(36);
            ui.bigButton("letgo", joyCX - bw / 2, joyCY - ui.dp(54) - bh - ui.dp(12), bw, bh, w.orders.possessing ? "Release" : "Let go", 0xE0B05010);
        }
        // the bottom of the map, stacked upwards: the radio, a note, the way to the outbreak
        float top = radioFeed(g, W);
        top = cues(g, top);
        if (w.playerEnt >= 0 && replay == null && !w.ended) {
            boolean can = skipping || !deadNear(SKIP_SAFE);
            float bw = ui.dp(150), bh = ui.dp(34);
            float bx = (stackX0 + stackX1 - bw) / 2, by = top - bh - ui.dp(8);
            if (can) {
                ui.bigButton("skip", bx, by, bw, bh, skipping ? "Stop skipping" : "Skip ahead ▸▸", skipping ? 0xE0B05010 : 0xE0304860);
                top = by;
            }
        }
        if (w.playerEnt < 0 && replay == null && !w.ended && maxSpeedIdx() >= 5 && (speedIdx >= 5 || skipToEvent)) {
            String l = skipToEvent ? "Stop: back to 1x" : "Skip to next event \u25B8\u25B8";
            float bw = Math.min(stackX1 - stackX0 - ui.dp(16), g.textWidth(l, ui.dp(17), true) + ui.dp(32)), bh = ui.dp(36);
            float bx = (stackX0 + stackX1 - bw) / 2, by = top - bh - ui.dp(8);
            ui.bigButton("nextevent", bx, by, bw, bh, Ui.fit(g, l, bw - ui.dp(16), ui.dp(17), true), skipToEvent ? 0xE0B05010 : 0xE0304860);
            top = by;
        }
        if (paused && replay == null && !w.ended && w.stakes.card == null && screen == S_PLAY) top = pauseHints(g, top);
        if (goLive) {
            float bw = ui.dp(170), bh = ui.dp(36);
            float bx = (freeL + freeR - bw) / 2, by = top - bh - ui.dp(8);
            // clear of the stick
            if (stickOn()) bx = Math.max(bx, Math.min(freeR - bw - ui.dp(8), joyCX + ui.dp(64)));
            ui.bigButton("golive", bx, by, bw, bh, "To the outbreak", 0xE0B03028);
            top = by;
        }
        String undoL = replay == null && !w.ended ? Actions.undoLabel(w) : null;
        if (undoL != null) {
            // the last placement, paint or order taken back (it replays exactly, Actions.UNDO): a small icon on the
            // right, clear of the radio's line; what it would take back is named beside it for a few seconds after
            // each new action, and again on a tap of the icon (a tap on the name undoes)
            if (w.undo.size() != undoSeenN || !undoL.equals(undoSeen)) {
                undoSeenN = w.undo.size();
                undoSeen = undoL;
                undoShowT = 4;
            }
            undoShowT -= 0.016f;
            float bs = ui.dp(36), bx = stackX1 - bs - ui.dp(4), by = top - bs - ui.dp(8);
            g.color(0xD0101318);
            g.fillRoundRect(bx, by, bs, bs, ui.dp(10));
            ui.iconButton(undoShowT > 0 ? "undo" : "undo:show", bx, by, bs, bs, "undo", "", false);
            if (undoShowT > 0) {
                String lab = Ui.fit(g, "Undo: " + undoL, stackX1 - stackX0 - bs - ui.dp(24), ui.dp(Ui.S + 0.5f), true);
                float a = Math.min(1, undoShowT / 0.6f), ts = ui.dp(Ui.S + 0.5f);
                float lw = g.textWidth(lab, ts, true) + ui.dp(20), lx = bx - lw - ui.dp(6);
                g.color(MapPainter.alpha(0xFF101318, 0.85f * a));
                g.fillRoundRect(lx, by + ui.dp(4), lw, bs - ui.dp(8), ui.dp(8));
                g.color(MapPainter.alpha(0xFFFFFFFF, a));
                g.text(lab, lx + ui.dp(10), by + bs / 2 + ts * 0.36f, ts, Gfx.ALIGN_LEFT, true);
                ui.area("undo", lx, by + ui.dp(4), lw, bs - ui.dp(8));
                keepHud(lx, by, bx + bs, by + bs);
            } else keepHud(bx, by, bx + bs, by + bs);
            undoTop = by;
            top = by;
        } else undoTop = -1;
        if (top < freeB) keepHud(stackX0, top - ui.dp(2), stackX1, freeB);
        stackTop = top;
        if (settings.debug) {
            g.color(0xC0FFFFFF);
            g.text((int) fps + " fps  " + fmt(w.e.live) + " simulated  zoom " + String.format("%.3f", cam.zoom), freeL + m, freeB - ui.dp(6), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        }
        if (view.aimX >= 0) aimPanel(g);
    }

    /** For the first hours: where it started, pulsing, and a way back there if it's out of view. */
    private boolean outbreakMarker(Gfx g) {
        if (replay != null || w.time > 120 || startX <= 0 || w.base.enabled) return false;
        float x = cam.toScreenX(startX), y = cam.toScreenY(startY);
        float pulse = (view.time * 0.8f) % 1f;
        boolean in = x > freeL && x < freeR && y > freeT && y < freeB;
        if (in) {
            for (int k = 0; k < 2; k++) {
                float p = (pulse + k * 0.5f) % 1f;
                g.color(MapPainter.alpha(0xFFFF5040, (1 - p) * 0.9f));
                g.strokeCircle(x, y, ui.dp(14 + p * 46), ui.dp(2.5f));
            }
            if (cam.zoom > 0.1f) {
                // kept whole on the map when the place is near its edge
                float tw = g.textWidth("It starts here", ui.dp(12), true) / 2 + ui.dp(6);
                float lx = Math.max(freeL + tw, Math.min(freeR - tw, x));
                view.label(g, "It starts here", lx, y - ui.dp(30), 12, 0xFFFFD0C8, Gfx.ALIGN_CENTER, true);
            }
            return false;
        }
        int ro = w.roles.role;
        // the roles that start on their own piece keep the way to the outbreak for longer
        return w.time < (ro == Roles.GOD || ro == Roles.PRESIDENT || ro == Roles.MILITARY ? 60 : 120);
    }

    // screen areas the HUD took last frame, kept free of map labels this frame
    private final float[] hudKeep = new float[4 * 12];
    private int hudKeepN;
    // the radio's slot, left and right
    private float stackX0, stackX1;

    /**
     * Where a card of up to this width and this height can sit at the top of the map without covering any of the
     * HUD drawn this frame (the minimap, the numbers, the key's button...): {x, y, width}. It goes beside them if
     * there is room for at least minW, else further down.
     */
    float[] clearSpot(float wantW, float minW, float h) {
        float l0 = freeL + ui.dp(12), r0 = freeR - ui.dp(12), step = ui.dp(8);
        // clear of the notice in the middle of the map too (a place's name, an order taken)
        if (msg != null && msgT > 0 && toastY >= 0 && toastW > 0) keepHud(toastX - ui.dp(4), toastY - ui.dp(4), toastX + toastW + ui.dp(4), toastY + toastH + ui.dp(4));
        for (float y = freeT + ui.dp(8); y + h < freeB - ui.dp(60); y += step) {
            // the widest free stretch of this band, between the HUD's boxes that reach into it
            float bestL = 0, bestW = -1;
            float a = l0;
            while (a < r0) {
                float b = r0;
                boolean inside = false;
                for (int k = 0; k < hudKeepN; k++) {
                    float x0 = hudKeep[k * 4] - ui.dp(6), y0 = hudKeep[k * 4 + 1], x1 = hudKeep[k * 4 + 2] + ui.dp(6), y1 = hudKeep[k * 4 + 3];
                    if (y1 <= y || y0 >= y + h) continue;
                    if (x0 <= a && x1 > a) {
                        a = x1;
                        inside = true;
                        break;
                    }
                    if (x0 > a && x0 < b) b = x0;
                }
                if (inside) continue;
                if (b - a > bestW) {
                    bestW = b - a;
                    bestL = a;
                }
                a = b;
            }
            if (bestW >= Math.min(wantW, minW)) {
                float wdt = Math.min(wantW, bestW);
                return new float[]{bestL + (bestW - wdt) / 2, y, wdt};
            }
        }
        return new float[]{l0 + Math.max(0, (r0 - l0 - wantW) / 2), freeT + ui.dp(8), Math.min(wantW, r0 - l0)};
    }

    void keepHudArea(float x0, float y0, float x1, float y1) {
        keepHud(x0, y0, x1, y1);
    }

    void keepHud(float x0, float y0, float x1, float y1) {
        if (hudKeepN >= 12) return;
        int k = hudKeepN++ * 4;
        hudKeep[k] = x0;
        hudKeep[k + 1] = y0;
        hudKeep[k + 2] = x1;
        hudKeep[k + 3] = y1;
    }

    /** The height of the campaign's progress line under the top bar, in dp. */
    private static final float GOAL_H = 22;

    /** Is there a campaign goal to show progress towards? */
    private boolean goalShown() {
        if (w == null || w.scenario == null || w.scenario.goal == null) return false;
        String g = w.scenario.goal;
        // the country-scale goals Roles measures (surviving as one person has no line to show)
        return g.equals("holdcity") || g.equals("evaccoast") || g.equals("retakestate") || g.equals("protectcap")
                || w.roles.progressText != null && w.roles.progressText.length() > 0;
    }

    /** Where the campaign stands, in a line (until the first count is in, that it's coming). */
    private String goalText() {
        String t = w.roles.progressText;
        return t == null || t.length() == 0 ? w.scenario.name + ": the first count is coming in" : t;
    }

    /** The time left for the goal ("29 days left", "5 hours left"), or "" for a goal with no deadline. */
    private String goalDays() {
        int days = w.scenario.days;
        if (days <= 0) return "";
        double left = days * 1440.0 - w.time;
        if (left <= 0) return "Time's up";
        if (left >= 1440 * 2) return (int) Math.ceil(left / 1440) + " days left";
        int h = (int) Math.ceil(left / 60);
        return h + (h == 1 ? " hour left" : " hours left");
    }

    /** The goal's progress as a thin bar with what it means, across the bottom of the top bar. */
    private void goalLine(Gfx g, int W) {
        if (!goalShown()) return;
        float m = ui.dp(10), y0 = topH - ui.dp(GOAL_H) - (stakesShown() ? ui.dp(RES_H) : 0);
        float ts = ui.dp(Ui.S), base = y0 + ui.dp(11);
        String days = goalDays();
        float dw = days.length() > 0 ? g.textWidth(days, ts, true) + ui.dp(10) : 0;
        g.color(0xFFD8E0EA);
        g.text(Ui.fit(g, goalText(), W - m * 2 - dw, ts, false), m, base, ts, Gfx.ALIGN_LEFT, false);
        if (dw > 0) {
            g.color(Ui.DIM);
            g.text(days, W - m, base, ts, Gfx.ALIGN_RIGHT, true);
        }
        if (w.roles.progressText == null || w.roles.progressText.length() == 0) return;
        float by = y0 + ui.dp(15), bw = W - m * 2, bh = ui.dp(3);
        float p = Math.max(0, Math.min(1, w.roles.progress));
        g.color(0xFF2A333F);
        g.fillRoundRect(m, by, bw, bh, bh / 2);
        g.color(w.ended ? (w.won ? Ui.GOOD : Ui.ACCENT) : 0xFF5A9CFF);
        if (p > 0) g.fillRoundRect(m, by, Math.max(bh, bw * p), bh, bh / 2);
    }

    /** The bar along the top: menu, the time and weather, the alert level, the numbers, who you are, the speed. */
    private void topBar(Gfx g, int W) {
        float m = ui.dp(8), bh = ui.dp(40);
        g.color(Ui.BAR);
        g.fillRect(0, 0, W, topH);
        g.color(0x20FFFFFF);
        g.fillRect(0, topH - 1, W, 1);
        ui.block(0, 0, W, topH);
        float rowH = ui.dp(46), by = rowH / 2 - bh / 2;
        ui.button("pause", m, by, bh, bh, "", false);
        Icons.draw(g, "menu", m + bh / 2, by + bh / 2, ui.dp(18), Ui.TEXT);
        // speed, fixed widths at the right
        float sw = ui.dp(44), spw = ui.dp(54);
        float sx = W - m - spw - ui.dp(6) - sw;
        ui.button("playpause", sx, by, sw, bh, "", paused);
        Icons.draw(g, paused ? "play" : "pause", sx + sw / 2, by + bh / 2, ui.dp(16), Ui.TEXT);
        ui.dropdown("speed", sx + sw + ui.dp(6), by, spw, bh, speedLabel(), w.strategic);
        // the time, the weather (named), the alert level
        float x = m + bh + ui.dp(10);
        float cy1 = by + ui.dp(17), cy2 = by + ui.dp(34);
        g.color(Ui.TEXT);
        g.text(w.clock(), x, cy1, ui.dp(Ui.L), Gfx.ALIGN_LEFT, true);
        Icons.draw(g, Icons.weather(w.weather.state), x + ui.dp(7), cy2 - ui.dp(4), ui.dp(13), 0xFFD8E0EA);
        String wt = Weather.NAMES[w.weather.state] + " " + Math.round(w.weather.temperature()) + "°";
        g.color(0xFFD8E0EA);
        g.text(wt, x + ui.dp(17), cy2, ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        float lx = x + ui.dp(17) + g.textWidth(wt, ui.dp(Ui.S), false) + ui.dp(8);
        int lvl = w.gov.level;
        int lc = lvl <= 0 ? Ui.GOOD : lvl == 1 ? Ui.WARN : lvl == 2 ? 0xFFE07030 : 0xFFE0453A;
        float clockW = Math.max(g.textWidth(w.clock(), ui.dp(Ui.L), true), lx - x);
        float statsX;
        if (landscape) {
            ui.chip(x + clockW + ui.dp(10), (rowH - ui.dp(Ui.S) * 1.75f) / 2, ALERT_PLAIN[lvl], Ui.S, MapPainter.alpha(lc, 0.25f), lc, true);
            statsX = x + clockW + ui.dp(18) + g.textWidth(ALERT_PLAIN[lvl], ui.dp(Ui.S), true) + ui.dp(12);
            stats(g, statsX, rowH / 2, sx - ui.dp(10));
        } else {
            float room = sx - ui.dp(8) - lx;
            if (room > ui.dp(40)) {
                // short of room, the short name rather than a cut one
                String lv = ALERT_PLAIN[lvl];
                lv = Ui.fit(g, lv, room - ui.dp(12), ui.dp(Ui.S), true);
                ui.chip(lx, cy2 - ui.dp(Ui.S) * 1.25f, lv, Ui.S, MapPainter.alpha(lc, 0.25f), lc, true);
            }
            stats(g, m, ui.dp(58), W - m);
        }
        // a tap on the time, the weather, the alert or the numbers explains them
        ui.area("topinfo", x - ui.dp(4), 0, sx - x - ui.dp(4), rowH);
        if (!landscape) ui.area("topinfo", 0, rowH, W, topH - rowH);
        goalLine(g, W);
        resourceRow(g, W);
        if (topInfo) topInfoPanel(g, W);
    }

    /** The top bar's details are open. */
    boolean topInfo;

    private void topInfoPanel(Gfx g, int W) {
        int[] nums = hudNumbers(w);
        int lvl = w.gov.level;
        String wn = Weather.NAMES[w.weather.state];
        String weff = wn.toLowerCase().contains("fog") || wn.toLowerCase().contains("rain") || wn.toLowerCase().contains("snow") ? "harder to see far"
                : w.weather.temperature() < 3 ? "the cold slows zombies" : w.weather.temperature() > 28 ? "the heat makes zombies rot" : "no effect";
        String[][] rows = {
                {"clock", w.clock(), "One hour passes every minute at 1x"},
                {"play", paused ? "Paused" : skipping ? "Skipping ahead" : speedName(speedIdx), "1x is one game minute every real second. Tap the speed button to change it"},
                {Icons.weather(w.weather.state), wn + " " + Math.round(w.weather.temperature()) + "°", "Weather: " + weff},
                {"alert", "Alert: " + ALERT_PLAIN[lvl], "How worried the government is (" + (lvl + 1) + " of " + Gov.LEVELS.length + ")"},
                {"people", WorldView.people(nums[0]), "People alive"},
                {"dead", WorldView.people(nums[1]), "Zombies"},
                {"police", fmt(nums[2]), "Police officers"},
                {"army", fmt(nums[3]), "Soldiers"},
                {"orders", replay != null ? "Replay" : Roles.NAMES[w.roles.role], "Who you play"}};
        float m = ui.dp(12), pw = Math.min(W - ui.dp(16), ui.dp(420)), rh = ui.dp(40);
        float ph = m * 2 + rows.length * rh + ui.dp(22);
        float px = landscape ? railW + ui.dp(8) : (W - pw) / 2, py = topH + ui.dp(6);
        ui.panel(px, py, pw, ph);
        for (int k = 0; k < rows.length; k++) {
            float ry = py + m + k * rh;
            Icons.draw(g, rows[k][0], px + m + ui.dp(10), ry + rh / 2, ui.dp(18), Ui.TEXT);
            g.color(Ui.TEXT);
            g.text(rows[k][1], px + m + ui.dp(30), ry + ui.dp(17), ui.dp(Ui.L), Gfx.ALIGN_LEFT, true);
            g.color(Ui.DIM);
            g.text(Ui.fit(g, rows[k][2], pw - m * 2 - ui.dp(30), ui.dp(Ui.S), false), px + m + ui.dp(30), ry + ui.dp(34), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        }
        g.color(Ui.DIM);
        g.text("Tap to close", px + pw / 2, py + ph - m, ui.dp(Ui.S), Gfx.ALIGN_CENTER, false);
        ui.area("topinfo", px, py, pw, ph);
    }

    /** The numbers as chips with icons: people, the dead, police, army; then who you are. */
    private void stats(Gfx g, float x, float cy, float maxX) {
        float ts = ui.dp(12), is = ui.dp(13);
        int[] nums = hudNumbers(w);
        String[] v = {WorldView.people(nums[0]), WorldView.people(nums[1]), fmt(nums[2]), fmt(nums[3])};
        String[] icon = {"people", "dead", "police", "army"};
        int[] col = {WorldView.C_CIV, 0xFFFF6A5A, 0xFF7FA8FF, WorldView.C_ARMY};
        for (int k = 0; k < 4; k++) {
            float tw = g.textWidth(v[k], ts, true);
            if (x + is + tw + ui.dp(6) > maxX) return;
            Icons.draw(g, icon[k], x + is / 2, cy, is, col[k]);
            g.color(Ui.TEXT);
            g.text(v[k], x + is + ui.dp(4), cy + ts * 0.36f, ts, Gfx.ALIGN_LEFT, true);
            x += is + ui.dp(4) + tw + ui.dp(12);
        }
        // who you are (or that this is a replay)
        String who = replay != null ? "REPLAY: " + replay.title : w.roles.label();
        float room = maxX - x;
        if (room > ui.dp(50)) {
            // the role and its piece; short of room, the role alone; then a shorter word for it
            if (replay == null && g.textWidth(who, ui.dp(Ui.S), true) > room - ui.dp(14)) who = Roles.NAMES[w.roles.role];
            if (g.textWidth(who, ui.dp(Ui.S), true) > room - ui.dp(14)) who = who.replace(" commander", "");
            String cut = Ui.fit(g, who, room - ui.dp(14), ui.dp(Ui.S), true);
            float cw = g.textWidth(cut, ui.dp(Ui.S), true) + ui.dp(12), ch = ui.dp(Ui.S) * 1.75f;
            g.color(replay != null ? 0xD0602080 : 0xFF263040);
            g.fillRoundRect(maxX - cw, cy - ch / 2, cw, ch, ch / 2);
            g.color(0xFFE8ECF0);
            g.text(cut, maxX - cw + ui.dp(6), cy + ui.dp(Ui.S) * 0.36f, ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
        }
    }

    /**
     * Short notes over the map (fast-forward, and when the people are counted rather than drawn), in their own slot
     * just above the radio's: returns the slot's top (or the bottom given, with no note).
     */
    private float cues(Gfx g, float bottom) {
        boolean detail = cam.zoom >= 0.3f;
        if (detail != wasDetail) {
            wasDetail = detail;
            detailCueT = 3.5f;
        }
        detailCueT -= 0.016f;
        String cue = null;
        int bg = 0xD0101318;
        if (w.strategic) {
            cue = "▶▶ Fast-forward: " + speedWords();
            bg = 0xE0603010;
            // a warm edge round the map while time races
            g.color(0x50FF8A30);
            g.fillRect(freeL, freeT, freeR - freeL, ui.dp(3));
            g.fillRect(freeL, freeB - ui.dp(3), freeR - freeL, ui.dp(3));
        } else if (detailCueT > 0 && settings.popups >= 2) {
            cue = detail ? "Close up: you see everyone" : "Far out: people are shown as numbers";
        }
        if (cue == null) return bottom;
        float ts = ui.dp(Ui.S);
        // on a narrow screen the short form, rather than a cut one
        if (w.strategic && g.textWidth(cue, ts, false) > stackX1 - stackX0 - ui.dp(16)) cue = "▶▶ " + speedWords();
        String c = Ui.fit(g, cue, stackX1 - stackX0 - ui.dp(16), ts, false);
        float tw = g.textWidth(c, ts, false) + ui.dp(16), th = ui.dp(24);
        float x = (stackX0 + stackX1 - tw) / 2, y = bottom - th - ui.dp(6);
        g.color(bg);
        g.fillRoundRect(x, y, tw, th, th / 2);
        g.color(0xFFFFFFFF);
        g.text(c, x + ui.dp(8), y + th / 2 + ts * 0.36f, ts, Gfx.ALIGN_LEFT, false);
        return y;
    }

    private boolean legendOpen;
    /** The numbers panel is open (remembered between games). */
    boolean statsOpen;
    /** The last alert the game has looked at, and the one shown (with where it was), for its seconds left. */
    long alertSeen = -1;
    String alertText;
    float alertX, alertY, alertShow;
    private int inspTrace = -1;

    /** The key to what's on the map: the overlay's colours, and what the marks mean. */
    private float legendPanel(Gfx g, float x, float y, float wdt) {
        float h = view.legend(g, x, y, ui.d, wdt);
        if (h <= 0) h = 0;
        float yy = y + h;
        if (legendOpen) {
            String[] marks = {"Pulsing ring: a call for help", "Number: zombies there", "Blue bar: police line", "Box with a cross: army unit",
                    "Red area: zombies", "Striped bar: people holding out", "Flag: where you sent them",
                    "Far out: people are counted, not drawn"};
            // who's who: the tokens people are drawn as from the middle zooms, two to a line
            String[] who = {"Zombies", "People", "Police", "Soldiers", "On a roof", "Drone"};
            boolean wide = wdt >= ui.dp(380);
            int wc = wide ? 3 : 2, mc = wide ? 2 : 1;
            float lh = ui.dp(16), wh = ui.dp(19), ph = ((who.length + wc - 1) / wc) * wh + ((marks.length + mc - 1) / mc) * lh + ui.dp(56);
            g.color(0xE0101318);
            g.fillRoundRect(x, yy + ui.dp(4), wdt, ph, ui.dp(8));
            g.color(0xFFFFFFFF);
            g.text("Who is who", x + ui.dp(8), yy + ui.dp(20), ui.dp(12), Gfx.ALIGN_LEFT, true);
            float half = (wdt - ui.dp(8)) / wc;
            for (int k = 0; k < who.length; k++) {
                float cx = x + ui.dp(16) + (k % wc) * half, cy = yy + ui.dp(33) + (k / wc) * wh;
                if (k < 4) view.keyToken(g, k, cx, cy);
                else if (k == 4) {
                    view.keyToken(g, 2, cx, cy + ui.dp(3));
                    view.perchMark(g, cx, cy + ui.dp(3), ui.dp(5), Float.NaN);
                } else view.quad(g, cx, cy, ui.dp(5), 0.6f);
                g.color(0xFFD0D0D0);
                g.text(Ui.fit(g, who[k], half - ui.dp(26), ui.dp(Ui.S), false), cx + ui.dp(12), cy + ui.dp(4), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
            }
            float my = yy + ui.dp(26) + ((who.length + wc - 1) / wc) * wh;
            g.color(0xFFFFFFFF);
            g.text("Map marks", x + ui.dp(8), my + ui.dp(14), ui.dp(12), Gfx.ALIGN_LEFT, true);
            for (int k = 0; k < marks.length; k++) {
                g.color(0xFFD0D0D0);
                float colW = (wdt - ui.dp(8)) / mc;
                g.text(Ui.fit(g, marks[k], colW - ui.dp(12), ui.dp(Ui.S), false), x + ui.dp(8) + (k % mc) * colW, my + ui.dp(32) + (k / mc) * lh, ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
            }
            yy += ph + ui.dp(4);
        }
        ui.area("legend", x, y, wdt, yy - y);
        return yy - y;
    }

    private final float[] arrowTip = new float[6];
    private final Dispatch.Incident[] alertPick = new Dispatch.Incident[3];
    private final float[] alertXY = new float[6];

    /** Arrows at the edge of the map pointing to the biggest fights out of view; tap one to go there. */
    private void alertArrows(Gfx g) {
        if (cam.zoom < 0.15f || w.strategic) return;
        for (int k = 0; k < alertPick.length; k++) alertPick[k] = null;
        for (Dispatch.Incident in : w.disp.incidents) {
            if (!in.open || in.zombies < 10) continue;
            float sx = cam.toScreenX(in.x), sy = cam.toScreenY(in.y);
            if (sx > freeL && sx < freeR && sy > freeT && sy < freeB) continue;
            // keep the four biggest, biggest first
            for (int k = 0; k < alertPick.length; k++) {
                if (alertPick[k] == null || in.zombies > alertPick[k].zombies) {
                    for (int q = alertPick.length - 1; q > k; q--) alertPick[q] = alertPick[q - 1];
                    alertPick[k] = in;
                    break;
                }
            }
        }
        // they ride the very edge of the map, above the radio's lines, and slide along it so none covers another
        float r = ui.dp(13), pad = r + ui.dp(5);
        float bot = Math.min(freeB, stackTop > freeT + ui.dp(120) ? stackTop - ui.dp(4) : freeB) - pad;
        float left = freeL + pad, right = freeR - pad, top = freeT + pad;
        float cx = (left + right) / 2, cy = (top + bot) / 2;
        int placed = 0;
        for (int k = 0; k < alertPick.length; k++) {
            Dispatch.Incident in = alertPick[k];
            if (in == null) continue;
            float dx = cam.toScreenX(in.x) - cx, dy = cam.toScreenY(in.y) - cy;
            float hw = (right - left) / 2, hh = (bot - top) / 2;
            float t = Math.min(hw / Math.max(1e-3f, Math.abs(dx)), hh / Math.max(1e-3f, Math.abs(dy)));
            float ax = cx + dx * t, ay = cy + dy * t;
            float l = (float) Math.sqrt(dx * dx + dy * dy), ux = dx / l, uy = dy / l;
            boolean side = Math.abs(ax - left) < 1 || Math.abs(ax - right) < 1;
            for (int tries = 0; tries < 12; tries++) {
                boolean clash = false;
                for (int q = 0; q < placed; q++) {
                    float ox = alertXY[q * 2] - ax, oy = alertXY[q * 2 + 1] - ay;
                    if (ox * ox + oy * oy < (2 * r + ui.dp(8)) * (2 * r + ui.dp(8))) clash = true;
                }
                if (!clash) break;
                // along the edge it sits on, away from the middle
                float step = 2 * r + ui.dp(10);
                if (side) ay = Math.max(top, Math.min(bot, ay + (ay < cy ? step : -step) * (tries % 2 == 0 ? 1 : -1) * (tries / 2 + 1)));
                else ax = Math.max(left, Math.min(right, ax + (ax < cx ? step : -step) * (tries % 2 == 0 ? 1 : -1) * (tries / 2 + 1)));
            }
            alertXY[placed * 2] = ax;
            alertXY[placed * 2 + 1] = ay;
            placed++;
            int col = in.army ? 0xFFE0A030 : 0xFFE84040;
            g.color(0xE0101318);
            g.fillCircle(ax, ay, r + ui.dp(2));
            g.color(col);
            g.strokeCircle(ax, ay, r, ui.dp(2));
            arrowTip[0] = ax + ux * (r + ui.dp(9));
            arrowTip[1] = ay + uy * (r + ui.dp(9));
            arrowTip[2] = ax + ux * r - uy * ui.dp(6);
            arrowTip[3] = ay + uy * r + ux * ui.dp(6);
            arrowTip[4] = ax + ux * r + uy * ui.dp(6);
            arrowTip[5] = ay + uy * r - ux * ui.dp(6);
            g.fillPoly(arrowTip, 3);
            g.color(0xFFFFFFFF);
            String c = in.zombies >= 1000 ? (in.zombies / 1000) + "k" : "" + in.zombies;
            g.text(c, ax, ay + ui.dp(4), ui.dp(Ui.S), Gfx.ALIGN_CENTER, true);
            ui.area("alert:" + in.id, ax - r * 1.5f, ay - r * 1.5f, r * 3, r * 3);
        }
    }

    /** The last few messages over the bottom of the map: what matters, and the latest routine call, dimmer. */
    /** The open key's right edge and foot this frame (-1 when it's shut): the radio keeps beside it if it reaches down. */
    private float legendR, legendB = -1;

    private float radioFeed(Gfx g, int W) {
        float m = ui.dp(8);
        float x0 = freeL + m, x1 = freeR - m;
        if (legendB > freeB - ui.dp(80)) x0 = legendR + m;
        // beside the survivor's stick, not over it
        if (stickOn()) x0 = joyCX + ui.dp(64);
        float ry = freeB - ui.dp(6);
        // the survival card over the stick and the buttons down the right: the radio goes above the stick, beside the buttons
        if (survTop >= 0) {
            x0 = freeL + m;
            ry = Math.min(ry, survTop - ui.dp(4));
        }
        if (survActX >= 0) x1 = Math.min(x1, survActX - m);
        // sideways the card reaches down to the radio's lines: they go beside it
        if (survCardB >= 0 && survCardB > ry - ui.dp(3 * 22 + 50)) x0 = Math.max(x0, survCardR + m);
        stackX0 = x0;
        stackX1 = x1;
        if (view.aimX >= 0) ry -= ui.dp(60);
        if (!settings.radio || x1 - x0 < ui.dp(120)) return ry;
        int shown = 0;
        boolean routineShown = false;
        float ts = ui.dp(Ui.S + 0.5f), lh = ui.dp(22);
        // one quiet line; a tap on its arrow opens three (the full log is the radio screen)
        int most = radioOpen ? (survTop >= 0 ? 2 : 3) : 1;
        boolean any = false;
        for (int i = w.news.log.size() - 1; i >= 0 && shown < most; i--) {
            News.Item it = w.news.log.get(i);
            if (it.kind == News.HEADLINE) continue;
            double age = w.time - it.time;
            boolean routine = it.kind == News.CALL || it.kind == News.UNIT;
            // units' chatter ("Juliet 12: on the ground") and single losses ("Man down") stay in the log
            if (!radioOpen && (it.kind == News.UNIT || it.text.startsWith("Man down") || it.text.startsWith("Officer down"))) continue;
            if (age > (routine ? 12 : 30)) {
                if (age > 30) break;
                continue;
            }
            if (routine && routineShown) continue;
            if (routine) routineShown = true;
            if (!any) {
                any = true;
                float bs = ui.dp(19);
                ui.button("radio:more", x1 - bs, ry - bs - ui.dp(1), bs, bs, radioOpen ? "▾" : "▴", false, 11);
                x1 -= bs + ui.dp(4);
            }
            float a = (float) Math.max(0, Math.min(1, ((routine ? 12 : 30) - age) / 5)) * (routine ? 0.75f : 1);
            int col = it.kind == News.LOSS ? 0xFFFF8A7A : it.kind == News.COMMAND ? 0xFFFFD87A : it.kind == News.CALL ? 0xFF9EC4FF : 0xFFD8DCE0;
            String t = Ui.fit(g, Names.readable(it.text), x1 - x0 - ui.dp(18), ts, false);
            float tw = g.textWidth(t, ts, false) + ui.dp(16);
            ry -= lh;
            g.color(MapPainter.alpha(0xFF0C0F14, a * 0.8f));
            g.fillRoundRect(x0, ry, tw, lh - ui.dp(3), ui.dp(5));
            g.color(MapPainter.alpha(col, a));
            g.fillRect(x0, ry + ui.dp(3), ui.dp(3), lh - ui.dp(9));
            g.text(t, x0 + ui.dp(9), ry + (lh - ui.dp(3)) / 2 + ts * 0.36f, ts, Gfx.ALIGN_LEFT, false);
            if (it.x >= 0) ui.area("goto:" + i, x0, ry, tw, lh - ui.dp(3));
            shown++;
        }
        return ry;
    }

    /** An aimed strike: what it is, and fire or cancel. */
    private void aimPanel(Gfx g) {
        float m = ui.dp(8), h = ui.dp(52);
        float x0 = freeL + m, x1 = freeR - m, y = freeB - h - m;
        ui.panel(x0, y, x1 - x0, h);
        int big = bigTool();
        String what = big >= 0 ? Arsenal.TOOL_NAMES[big] + " here?" : strikeMode.equals("bridge") ? "Blow this bridge?" : strikeMode.equals("art") ? "Artillery here?" : "Air strike here?";
        String cost = big >= 0 ? w.stakes.costText(Actions.TOOL, new int[]{big})
                : w.stakes.costText(strikeMode.equals("bridge") ? Actions.BRIDGE : strikeMode.equals("art") ? Actions.ARTILLERY : Actions.STRIKE, null);
        g.color(Ui.TEXT);
        float bw = ui.dp(84), tw = x1 - x0 - bw * 2 - ui.dp(36);
        String one = cost.length() > 0 ? what + " Costs " + cost + "." : what;
        if (cost.length() == 0 || g.textWidth(one, ui.dp(Ui.M), true) <= tw)
            g.text(Ui.fit(g, one, tw, ui.dp(Ui.M), true), x0 + ui.dp(12), y + h / 2 + ui.dp(5), ui.dp(Ui.M), Gfx.ALIGN_LEFT, true);
        else {
            // the cost on a line of its own under the question, rather than cut short
            g.text(Ui.fit(g, what, tw, ui.dp(Ui.M), true), x0 + ui.dp(12), y + h / 2 - ui.dp(3), ui.dp(Ui.M), Gfx.ALIGN_LEFT, true);
            g.color(Ui.DIM);
            float cs = ui.dp(Ui.S);
            while (g.textWidth(cost, cs, false) > tw && cs > ui.dp(9)) cs -= ui.dp(0.25f);
            g.text(Ui.fit(g, cost, tw, cs, false), x0 + ui.dp(12), y + h / 2 + ui.dp(14), cs, Gfx.ALIGN_LEFT, false);
        }
        ui.bigButton("aim:go", x1 - bw * 2 - ui.dp(16), y + ui.dp(7), bw, h - ui.dp(14), "Fire", Ui.ACCENT);
        ui.button("aim:no", x1 - bw - ui.dp(8), y + ui.dp(7), bw, h - ui.dp(14), "Cancel", false, 13);
    }

    private void minimap(Gfx g, float x, float y, float s) {
        g.color(0xE0000000);
        g.fillRoundRect(x - ui.dp(3), y - ui.dp(3), s + ui.dp(6), s + ui.dp(6), ui.dp(6));
        g.image(view.np != null ? view.np.countryImage : view.map.regionImage, x, y, s, s);
        float k = s / w.r.px();
        float cs = w.r.sect * Tile.SIZE;
        for (int sec = 0; sec < w.sec.n; sec++) {
            int zz = w.sec.zIn[sec] + w.sp.secZ[sec];
            if (zz <= 0) continue;
            g.color(zz > 100 ? 0xD0E02020 : 0x90E02020);
            g.fillRect(x + (sec % w.sec.sw) * cs * k, y + (sec / w.sec.sw) * cs * k, cs * k + 0.5f, cs * k + 0.5f);
        }
        for (Strategic.Horde h : w.strat.hordes) {
            if (!h.alive) continue;
            g.color(0xFFFF4040);
            g.fillCircle(x + h.x * k, y + h.y * k, ui.dp(2));
        }
        g.color(0xFFFFFFFF);
        g.strokeRect(x + cam.x0() * k, y + cam.y0() * k, Math.max(ui.dp(3), (cam.x1() - cam.x0()) * k), Math.max(ui.dp(3), (cam.y1() - cam.y0()) * k), ui.dp(1.2f));
        ui.area("minimap", x, y, s, s);
        mmX = x;
        mmY = y;
        mmS = s;
    }

    private float mmX, mmY, mmS;
    float upX, upY;

    private float toolbarH;

    /** The tools on the bar: Build is under Orders (a base keeps its own Build tab, its main job there). */
    private String[] barTools() {
        String[] ts = tools();
        if (replay != null || w.roles.role == Roles.BASE) return ts;
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String t : ts) if (!t.equals("build")) out.add(t);
        return out.toArray(new String[0]);
    }

    /** Each role's tools. */
    private String[] tools() {
        if (replay != null) return new String[]{"look", "map"};
        switch (w.roles.role) {
            case Roles.PRESIDENT: return new String[]{"look", "orders", "strike", "town", "map"};
            case Roles.MILITARY: return new String[]{"look", "orders", "build", "strike", "map"};
            case Roles.INCIDENT: return new String[]{"look", "orders", "build", "town", "map"};
            case Roles.PRECINCT: return new String[]{"look", "send", "orders", "build", "map"};
            case Roles.SQUAD: return new String[]{"look", "orders", "build", "map"};
            case Roles.OFFICER:
            case Roles.SURVIVOR: return new String[]{"look", "fire", "kit", "map"};
            case Roles.BASE: return new String[]{"look", "build", "orders", "map"};
            default: return new String[]{"look", "dead", "police", "army", "build", "strike", "erase", "orders", "town", "map"};
        }
    }

    /** Can the player hand the whole army to the AI general (the President and the Military commander)? */
    private boolean generalToggle() {
        int r = w.roles.role;
        return replay == null && (r == Roles.PRESIDENT || r == Roles.MILITARY);
    }

    /** Is this formation the AI general's to move, rather than the player's? */
    private boolean underGeneral(Forces.Formation f) {
        return w.forces.aiMay(f);
    }

    /** What a tap does with the Towns tool. */
    String townMode = "info";

    /** Which group a tool is in: 0 look, 1 act on the map, 2 command, 3 the map. */
    static int toolGroup(String t) {
        switch (t) {
            case "look": case "fire": case "kit": return 0;
            case "orders": case "town": return 2;
            case "map": return 3;
            default: return 1;
        }
    }

    private static String toolName(String t) {
        switch (t) {
            case "look": return "Look";
            case "dead": return "Zombies";
            case "police": return "Police";
            case "army": return "Army";
            case "strike": return "Strike";
            case "orders": return "Orders";
            case "town": return "Town";
            case "erase": return "Clear";
            case "build": return "Build";
            case "map": return "Map";
            case "fire": return "Shoot";
            case "kit": return "Kit";
            case "send": return "Send";
            default: return t;
        }
    }

    private float paletteH() {
        if (landscape) return 0;
        if (inspectorOpen()) return inspectorH;
        return palette() == null ? 0 : paletteFixedH();
    }

    /** A line saying what the current tool does with a tap. */
    private String paletteCaption() {
        switch (tool) {
            case "kit": return w.surv.enabled ? kitCaption() : null;
            case "dead": return brush >= 10000 ? "Drag to add " + fmt(brush) + " zombies" : "Pick a kind and how many, then drag on the map";
            case "build": return baseUi.on() ? baseUi.buildCaption() : buildCaption();
            case "police": return placeTemplate != null ? "Tap the map to send this squad" : placeVehicle != null ? "Tap a road to place the vehicle" : "Pick who to send, then tap the map";
            case "army": return placeTemplate != null ? "Tap the map to send this squad" : placeVehicle != null ? "Tap a road to place the vehicle" : "Pick who to send, then tap the map";
            case "strike": return "Pick a strike, tap where to aim, then tap Fire";
            case "town": return "Tap a town to " + (townMode.equals("info") ? "see how it's doing" : townMode.equals("evac") ? "evacuate it" : townMode.equals("quar") ? "close it off"
                    : townMode.equals("corr") ? "guard the road out" : townMode.equals("amb") ? "choose: bitten to hospital or kept home" : "send the army");
            case "send": return "Pick who to send, then tap where they go";
            case "map": return "Colour the map to see more";
            case "erase": return eraseMode.equals("town") ? "Tap a town to remove its zombies" : "Drag to remove zombies, or pick what to clear";
            case "orders":
                if (ordVeh >= 0 && w.veh.usable(ordVeh)) {
                    String vn = w.veh.type(ordVeh).name;
                    if (w.orders.drives(ordVeh)) return vn + ": drive it with the stick";
                    return vn + ": tap where to " + vehVerb(vehMode);
                }
                if (inspFormation != null && inspFormation.alive)
                    return Forces.shortName(inspFormation) + " (" + inspFormation.strength() + "): " + (underGeneral(inspFormation) ? "the general has it; tap where to send it to take it back"
                            : fpMode == Orders.FP_ATTACK ? "tap where to attack" : fpMode == Orders.FP_DEFEND ? "tap where to defend" : fpMode == Orders.FP_SCREEN ? "tap where to screen" : "tap where to hold");
                if (inspSquad != null && inspSquad.alive) return Names.readable(inspSquad.name) + ": " + orderCaption();
                if (generalToggle()) return w.forces.generalCommands ? "The general leads the army. Tap a unit to take it back" : "Tap a unit, then where it should go";
                if (baseUi.on()) return baseUi.ordersCaption();
                return w.roles.commandsFormations() ? "Tap a unit, then where it should go" : "Tap your squad, then where it should go";
            default: return null;
        }
    }

    /** Rows of (id, label) pairs for the current tool's options; an id starting with "x:" is shown greyed. */
    private String[][] palette() {
        switch (tool) {
            case "kit": return w.surv.enabled ? kitPalette() : null;
            case "dead": {
                // every kind of the dead in content.ini (a mod's own too), and the brush sizes up to a quarter million
                java.util.List<String> types = new java.util.ArrayList<String>();
                types.add("z:-1");
                types.add("Mixed");
                for (Content.ZType t : content.ztypes) {
                    types.add("z:" + t.id);
                    types.add(t.name.startsWith("Zombie ") ? Character.toUpperCase(t.name.charAt(7)) + t.name.substring(8) : t.name);
                }
                String[] sizes = {"b:1", "1", "b:10", "10", "b:50", "50", "b:250", "250", "b:2000", "2k", "b:10000", "10k", "b:50000", "50k", "b:250000", "250k"};
                return new String[][]{types.toArray(new String[0]), sizes, {"ev:pick", eventPick >= 0 ? Arsenal.EVENT_NAMES[eventPick] + ": tap the map" : "World event\u2026"}};
            }
            case "police":
            case "army":
                return forcePalette(tool.equals("police"));
            case "build":
                return baseUi.on() ? baseUi.buildPalette() : buildPalette();
            case "strike":
                return new String[][]{{"s:air", "Air strike" + (w.stakes.on ? " · " + w.stakes.strikes + " left" : w.mil.strikesLeft >= 0 ? " (" + w.mil.strikesLeft + " left)" : ""), "s:art", "Artillery" + tag(Actions.ARTILLERY, null), "s:bridge", "Blow up bridge" + tag(Actions.BRIDGE, null)},
                        {"tw:pick", toolPickLabel()}};
            case "town": {
                if (w.roles.role == Roles.INCIDENT)
                    return new String[][]{{"tm:info", "Look", "tm:evac", "Evacuate", "tm:army", "Ask for army"}};
                String[] row1 = {"tm:info", "Look", "tm:evac", "Evacuate", "tm:quar", "Close off", "tm:army", "Send army"};
                // the nation's alert: up, down, and martial law and mobilisation each declared or lifted
                int lv = w.gov.level;
                String[] row2 = {"curfew", w.gov.curfew ? "Lift curfew" : "Curfew", lv >= Gov.LEVELS.length - 1 ? "x:alert" : "n:alert", "Raise alert",
                        lv <= 0 ? "x:lower" : "n:lower", "Lower alert"};
                String[] row3 = {"n:martial", lv >= 3 ? "Lift martial law" : "Martial law" + tag(Actions.LEVEL, new int[]{3}), "n:mobilise", lv >= 4 ? "End mobilisation" : "Mobilise" + tag(Actions.LEVEL, new int[]{4}),
                        "n:airport", w.services.airportClosed ? "Open airport" : "Close airport"};
                String[] row4 = w.ferries == null ? new String[]{"tm:corr", "Guard road out", "tm:amb", "Bitten: hospital?"}
                        : new String[]{"tm:corr", "Guard road out", "tm:amb", "Bitten: hospital?", "n:ferries", w.ferries.allClosed() ? "Run ferries" : "Stop ferries"};
                return new String[][]{row1, row2, row3, row4};
            }
            case "send": {
                if (w.roles.target < 0) return null;
                Region.Facility f = w.r.facilities.get(w.roles.target);
                java.util.List<String> row = new java.util.ArrayList<String>();
                for (Content.SquadT t : content.squads) {
                    if (!t.faction.equals("police")) continue;
                    boolean home = false;
                    for (String h : t.homes) if (h.equals("police")) home = true;
                    if (!home || f.pool == null) continue;
                    int have = f.pool[t.units[0].index] / Math.max(1, t.units.length);
                    // what the station hasn't got is shown greyed, not offered
                    row.add((have > 0 ? "send:" : "x:") + t.id);
                    row.add(t.name + " (" + have + ")");
                }
                // the precinct's own district: a police cordon on its edge, and getting its people out
                String[] district = {"pc:cordon", w.roles.cordon ? "Open district" : "Close district", "pc:evac", w.roles.districtEvac ? "Stop evacuating" : "Evacuate district"};
                return new String[][]{row.toArray(new String[0]), district};
            }
            case "map": {
                String[] row1 = {"m:jump", cam.zoom > cam.countryZoom() * 1.3f ? "Whole country" : "Zoom back in", "ov:0", "Plain", "ov:1", "Infection", "ov:2", "Power & water"};
                String[] row2 = {"ov:3", "Supplies", "ov:4", "Trust", "ov:5", "Forces", "ov:6", "Deaths", "ov:7", "Worst"};
                return new String[][]{row1, row2};
            }
            case "orders":
                if (ordVeh >= 0 && w.veh.usable(ordVeh)) {
                    boolean flies = w.veh.type(ordVeh).flies, driving = w.orders.drives(ordVeh);
                    int[] own = Fleet.ordersFor(w.veh.type(ordVeh));
                    if (own != null) {
                        // a boat's, train's, gun's, dozer's, engineer's or attack jet's own orders
                        java.util.List<String> row = new java.util.ArrayList<String>();
                        for (int o : own) {
                            row.add("vo:" + o);
                            row.add(Orders.VO_BUTTONS[o]);
                        }
                        return new String[][]{row.toArray(new String[0]), {"vo:drive", driving ? "Stop driving" : "Drive it", "vo:done", "Done"}};
                    }
                    if (w.services.transport(ordVeh))
                        return new String[][]{{"vo:5", "Air assault", "vo:6", "Lift out", "vo:1", "Go here", "vo:4", "Return"},
                                {"vo:drive", driving ? "Stop driving" : "Drive it", "vo:done", "Done"}};
                    return new String[][]{{"vo:1", "Go here", flies ? "vo:2" : "x:vo2", "Orbit", "vo:3", "Attack area", "vo:4", "Return"},
                            {"vo:drive", driving ? "Stop driving" : "Drive it", "vo:done", "Done"}};
                }
                if (inspFormation != null && inspFormation.alive)
                    return new String[][]{{"fp:0", "Move", "fp:1", "Attack", "fp:2", "Defend", "fp:4", "Screen", "fp:3", "Withdraw", "fp:5", "Dig in"},
                            {underGeneral(inspFormation) ? "o:ftake" : "o:frelease", underGeneral(inspFormation) ? "Take back" : "Give to general", "o:fdone", "Done"}};
                if (inspSquad != null && inspSquad.alive) {
                    Squads.Squad sq = inspSquad;
                    String[] modes = {"om:move", "Move", "om:route", "Route", "om:fall", "Retreat", "om:cordon", "Block line", "om:clear", "Clear area", "om:escort", "Protect"};
                    boolean car = sq.vehicle >= 0 && w.veh.usable(sq.vehicle);
                    String[] stance = {"st:0", "Normal", "st:1", "Hold fire", "st:2", "Attack all",
                            car ? (sq.stayMounted ? "o:dismount" : "o:mount") : "x:mount", sq.stayMounted ? "Dismount" : "Mount up"};
                    String[] rest = orderMode.equals("route") && routePts.size() >= 2
                            ? new String[]{"o:go", "Go (" + routePts.size() / 2 + " points)", "o:undo", "Undo", "o:release", "Let go", "o:home", "Send home"}
                            : new String[]{"o:release", "Let go", "o:home", "Send home",
                            "o:group", groupOf(sq) > 1 ? "All " + groupOf(sq) + " selected" : "Select group", "o:box", boxMode ? "Drag a box\u2026" : "Box"};
                    return new String[][]{modes, stance, rest};
                }
                if (baseUi.on()) return generalToggle() ? new String[][]{{"o:general", "Let the general lead", "o:box", boxMode ? "Drag a box\u2026" : "Select with a box"}} : baseUi.ordersPalette();
                // building (walls, barricades, sandbags) has no tab of its own on the bar: it is here, under Orders
                String[] row0 = generalToggle() ? new String[]{"o:general", "Let the general lead", "o:box", boxMode ? "Drag a box\u2026" : "Select with a box"} : new String[]{"o:box", boxMode ? "Drag a box over your units\u2026" : "Select with a box"};
                return hasTool("build") ? new String[][]{row0, {"o:build", "Build\u2026"}} : new String[][]{row0};
            case "erase":
                return new String[][]{{"b:10", "Small", "b:50", "Medium", "b:250", "Large", "cl:town", "A town's zombies"},
                        {"cl:wrecks", "Wrecks", "cl:blood", "Blood", "cl:barricades", "Barricades", "cl:everyone", "Everyone"}};
            default:
                return null;
        }
    }

    /** What a tap does for the vehicle order picked, in a few words. */
    static String vehVerb(int mode) {
        switch (mode) {
            case Orders.VO_ORBIT: return "orbit";
            case Orders.VO_ATTACK: return "attack";
            case Orders.VO_ASSAULT: return "fly a squad in";
            case Orders.VO_EVAC: return "pick up whoever is there";
            case Orders.VO_PATROL: return "patrol to and back";
            case Orders.VO_LAND: return "land the troops";
            case Orders.VO_RESCUE: return "take people off the shore";
            case Orders.VO_BLOCK: return "block the ferry crossing";
            case Orders.VO_FIRE: return "shell";
            case Orders.VO_CLEAR: return "clear wrecks and rubble";
            case Orders.VO_BARRICADE: return "build a barricade";
            case Orders.VO_STRAFE: return "strafe (it runs in from where it is)";
            case Orders.VO_EVACTRAIN: return "evacuate (tap a station)";
            case Orders.VO_WALL: return "build a wall";
            default: return "go";
        }
    }

    private String strikeMode = "air";
    /** The world event picked (Arsenal.E_*), set off at the next tap with the Zombies tool; -1 for none. */
    int eventPick = -1;

    /** The big tool picked, or -1 (strikeMode "t:3" is the EMP). */
    private int bigTool() {
        return strikeMode.startsWith("t:") ? Integer.parseInt(strikeMode.substring(2)) : -1;
    }

    /** The dropdown's button: the big tool picked, or an invitation. */
    private String toolPickLabel() {
        int t = bigTool();
        if (t < 0) return "More weapons\u2026";
        return toolLabel(t);
    }

    /** A big tool's name, with what's left of it or what it costs. */
    private String toolLabel(int t) {
        int left = w.arsenal.left(t);
        return Arsenal.TOOL_NAMES[t] + (left >= 0 ? " (" + left + " left)" : "") + tag(Actions.TOOL, new int[]{t});
    }

    /** The big tools in a dropdown: a nuke, carpet bombs, gas, an EMP, supplies, a rescue helicopter, a flare. */
    private void openToolPick() {
        String[] names = new String[Arsenal.TOOLS];
        for (int k = 0; k < names.length; k++) names[k] = toolLabel(k);
        openPick("Weapons and help", names, Math.max(0, bigTool()), new Pick() {
            public void pick(int k) {
                strikeMode = "t:" + k;
                toast(Arsenal.TOOL_HELP[k] + " Tap where.");
            }
        });
    }

    /** The world events in a dropdown (God's Zombies tool): set off nearest the next tap. */
    private void openEventPick() {
        openPick("World event", Arsenal.EVENT_NAMES, Math.max(0, eventPick), new Pick() {
            public void pick(int k) {
                eventPick = k;
                toast(Arsenal.EVENT_NAMES[k] + ": tap the map near where");
            }
        });
    }
    String sendTemplate = "patrol";

    /** A placing tool's open category. */
    private String category(String t) {
        String c = palCat.get(t);
        if (c != null) return c;
        return t.equals("build") ? "def" : "units";
    }

    /** The Police or Army tool: who to place (every unit, vehicle and squad of that side in content.ini). */
    private String[][] forcePalette(boolean police) {
        String t = police ? "police" : "army", cat = category(t);
        String[] cats = {"cat:" + t + ":units", police ? "Officers" : "Soldiers", "cat:" + t + ":veh", "Vehicles", "cat:" + t + ":sq", "Squads"};
        java.util.List<String> items = new java.util.ArrayList<String>();
        if (cat.equals("veh")) {
            for (Content.VType v : content.vtypes)
                if (v.faction.equals(police ? "police" : "army") && !v.id.equals("jet")) {
                    items.add("v:" + v.id);
                    items.add(v.name);
                }
        } else if (cat.equals("sq")) {
            for (Content.SquadT q : content.squads)
                if (q.faction.equals(police ? "police" : "army")) {
                    items.add("t:" + q.id);
                    items.add(q.name);
                }
        } else {
            for (Content.Unit u : content.units)
                if (u.kind == (police ? Content.COP : Content.SOLDIER)) {
                    items.add("u:" + u.id);
                    items.add(u.name);
                }
        }
        return new String[][]{cats, items.toArray(new String[0])};
    }

    /** The Build tool: defences for every role that has it; the ground and people for God. */
    private String[][] buildPalette() {
        boolean god = w.roles.role == Roles.GOD;
        String cat = god ? category("build") : "def";
        java.util.List<String> items = new java.util.ArrayList<String>();
        if (cat.equals("ground")) {
            String[] g = {"bd:road", "Road", "bd:house", "House", "bd:clear", "Clear ground"};
            for (String x : g) items.add(x);
        } else if (cat.equals("people")) {
            for (Content.Unit u : content.units)
                if (u.kind == Content.CIV) {
                    items.add("bu:" + u.id);
                    items.add(u.name);
                }
            for (Content.VType v : content.vtypes)
                if (!v.faction.equals("police") && !v.faction.equals("army")) {
                    items.add("bv:" + v.id);
                    items.add(v.name);
                }
        } else {
            items.add("bd:barricade");
            items.add("Barricade");
            items.add("bd:wall");
            items.add("Wall");
            if (w.roles.role == Roles.GOD || w.roles.commandsFormations()) {
                items.add("bd:eng_wall");
                items.add("Engineers: wall");
                items.add("bd:eng_fob");
                items.add("Engineers: FOB");
                items.add("bd:eng_bridge");
                items.add("Engineers: blow bridge");
            }
            for (int k = 0; k < Defences.KINDS; k++) {
                items.add("bd:" + Defences.IDS[k]);
                items.add(Defences.NAMES[k]);
            }
        }
        if (!god) return new String[][]{items.toArray(new String[0])};
        return new String[][]{{"cat:build:def", "Defences", "cat:build:ground", "Ground", "cat:build:people", "People"}, items.toArray(new String[0])};
    }

    private String buildCaption() {
        String b = buildItem;
        if (b.startsWith("bu:")) return "Tap the map to put people on the street";
        if (b.startsWith("bv:")) return "Tap a road to place the vehicle";
        String k = b.substring(3);
        if (k.equals("barricade") || k.equals("wall")) return "Drag to build a " + k + " zombies must smash through";
        if (k.equals("eng_wall")) return "Tap a street: engineers drive out and wall it off (zombies can stop the work)";
        if (k.equals("eng_fob")) return "Tap where engineers should build a forward base (ammunition, fuel, a field hospital)";
        if (k.equals("eng_bridge")) return "Tap a bridge: engineers go out, mine it and blow it";
        if (k.equals("road")) return "Drag to lay a road";
        if (k.equals("clear")) return "Drag to clear rubble, trees and walls to open ground";
        if (k.equals("house")) return "Tap open ground to build a house";
        if (k.equals("mg")) return "Tap to dig in a machine gun (it faces the nearest zombie)";
        if (k.equals("sandbags")) return "Tap to put down sandbags: cover for the armed behind them";
        if (k.equals("wire")) return "Tap to lay razor wire: it slows and cuts zombies";
        if (k.equals("ammo")) return "Tap to drop an ammunition crate: restocks the armed near it";
        if (k.equals("medkit")) return "Tap to drop a medical kit: patches up the armed near it";
        if (k.equals("post")) return "Tap to set up a command post: steadier nerves round it";
        return "Tap the map to build";
    }

    private String orderCaption() {
        switch (orderMode) {
            case "route": return routePts.isEmpty() ? "tap the route's points, then Go" : "tap the next point, or Go";
            case "fall": return "tap where to fall back to";
            case "cordon": return cordonAX < 0 ? "tap one end of the cordon line" : "tap the other end of the line";
            case "clear": return "tap the area to clear";
            case "escort": return "tap someone or a vehicle to escort";
            default: return "tap where to go";
        }
    }

    /** Rows no longer wrap: each is a strip that scrolls sideways (two short strips beat four tall rows). */
    private static final boolean STRIPS = true;

    /** The palette's rows as drawn: a row too long for the width wraps onto more rows (labels never shrink). */
    private java.util.List<String[]> wrapped(String[][] rows, float wdt) {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        if (rows == null) return out;
        Gfx g = lastG;
        float ts = ui.dp(12.5f), gap = ui.dp(4), min = ui.dp(44);
        for (String[] row : rows) {
            if (row.length == 0) continue;
            if (g == null || landscape || STRIPS) {
                out.add(row);
                continue;
            }
            int n = row.length / 2;
            float[] bw = new float[n];
            for (int i = 0; i < n; i++) bw[i] = Math.max(min, g.textWidth(row[i * 2 + 1], ts, true) + ui.dp(18));
            // the fewest rows that hold them, greedily; then as even a split over that many rows as fits
            java.util.List<Integer> cuts = new java.util.ArrayList<Integer>();
            int start = 0;
            float used = 0;
            for (int i = 0; i < n; i++) {
                if (i > start && used + gap + bw[i] > wdt) {
                    cuts.add(i);
                    start = i;
                    used = 0;
                }
                used += (used > 0 ? gap : 0) + bw[i];
            }
            int rowsN = cuts.size() + 1;
            if (rowsN > 1) {
                int per = (n + rowsN - 1) / rowsN;
                boolean fits = true;
                for (int a = 0; a < n && fits; a += per) {
                    float u = 0;
                    for (int i = a; i < Math.min(n, a + per); i++) u += (i > a ? gap : 0) + bw[i];
                    if (u > wdt) fits = false;
                }
                if (fits) {
                    cuts.clear();
                    for (int a = per; a < n; a += per) cuts.add(a);
                }
            }
            int from = 0;
            for (int c : cuts) {
                out.add(java.util.Arrays.copyOfRange(row, from * 2, c * 2));
                from = c;
            }
            out.add(java.util.Arrays.copyOfRange(row, from * 2, row.length));
        }
        return out;
    }

    private boolean paletteOn(String id) {
        if (id.startsWith("bb:") || id.startsWith("bo:")) return baseUi.on() && baseUi.paletteOn(id);
        if (id.startsWith("sv:eq:")) {
            int k = Integer.parseInt(id.substring(6));
            return k == w.surv.gun || k == w.surv.melee;
        }
        if (id.startsWith("sv:co:")) {
            int k = Integer.parseInt(id.substring(6));
            if (w.surv.compN == 0) return false;
            for (int j = 0; j < w.surv.compN; j++) if (w.surv.order[j] != k) return false;
            return true;
        }
        if (id.startsWith("z:")) return id.substring(2).equals(zType < 0 ? "-1" : content.ztypes.get(zType).id);
        if (id.startsWith("b:")) return Integer.parseInt(id.substring(2)) == brush && !(tool.equals("erase") && eraseMode.equals("town"));
        if (id.startsWith("u:")) return placeVehicle == null && placeTemplate == null && id.substring(2).equals(placeUnit);
        if (id.startsWith("v:")) return placeTemplate == null && id.substring(2).equals(placeVehicle);
        if (id.startsWith("t:")) return id.substring(2).equals(placeTemplate);
        if (id.startsWith("cat:")) {
            String[] k = id.split(":");
            return k[2].equals(category(k[1]));
        }
        if (id.startsWith("bd:") || id.startsWith("bu:") || id.startsWith("bv:")) return id.equals(buildItem);
        if (id.equals("cl:town")) return eraseMode.equals("town");
        if (id.startsWith("om:")) return id.substring(3).equals(orderMode);
        if (id.startsWith("st:")) return inspSquad != null && inspSquad.stance == Integer.parseInt(id.substring(3));
        if (id.startsWith("fp:")) return Integer.parseInt(id.substring(3)) == fpMode;
        if (id.startsWith("vo:") && id.length() <= 5 && Character.isDigit(id.charAt(id.length() - 1))) return ordVeh >= 0 && Integer.parseInt(id.substring(3)) == vehMode;
        if (id.equals("vo:drive")) return ordVeh >= 0 && w.orders.drives(ordVeh);
        if (id.startsWith("s:")) return id.substring(2).equals(strikeMode);
        if (id.equals("tw:pick")) return strikeMode.startsWith("t:");
        if (id.equals("ev:pick")) return eventPick >= 0;
        if (id.startsWith("tm:")) return id.substring(3).equals(townMode);
        if (id.startsWith("send:")) return id.substring(5).equals(sendTemplate);
        if (id.startsWith("ov:")) return view != null && Integer.parseInt(id.substring(3)) == view.overlay;
        if (id.equals("o:general")) return w.forces.generalCommands;
        return false;
    }

    /** The tools (a bar along the bottom, or a rail down the left side), and the current tool's options. */
    private void bottomBars(Gfx g) {
        int W = g.width(), H = g.height();

        stripOfItem.clear();
        String[] ts = barTools();
        if (landscape) {
            g.color(Ui.BAR);
            g.fillRect(0, topH, railW, H - topH);
            g.color(0x20FFFFFF);
            g.fillRect(railW - 1, topH, 1, H - topH);
            ui.block(0, topH, railW, H - topH);
            float bh = Math.min(ui.dp(58), (H - topH - ui.dp(8)) / ts.length);
            for (int i = 0; i < ts.length; i++) toolButton(ts[i], ui.dp(4), topH + ui.dp(4) + i * bh, railW - ui.dp(8), bh - ui.dp(2));
            // the groups (look; act; command; map) set apart by a faint line
            g.color(0x40FFFFFF);
            for (int i = 1; i < ts.length; i++)
                if (toolGroup(ts[i]) != toolGroup(ts[i - 1])) g.fillRect(ui.dp(12), topH + ui.dp(4) + i * bh - ui.dp(1.5f), railW - ui.dp(24), Math.max(1, ui.dp(1)));
            if (inspectorOpen()) {
                inspector(g, W - sheetW, topH, sheetW, H - topH);
                return;
            }
            String[][] rows = palette();
            if (rows == null) return;
            sidePalette(g, rows, railW, topH, paletteW, H - topH);
            return;
        }
        toolbarH = ui.dp(60);
        float y = H - toolbarH;
        g.color(Ui.BAR);
        g.fillRect(0, y, W, toolbarH);
        g.color(0x20FFFFFF);
        g.fillRect(0, y, W, 1);
        ui.block(0, y, W, toolbarH);
        float bw = (W - ui.dp(8)) / ts.length;
        // ten tools on a narrow phone: no gap between them, so each name keeps its whole width
        float tg = ts.length >= 10 ? 0 : ui.dp(2);
        for (int i = 0; i < ts.length; i++) toolButton(ts[i], ui.dp(4) + i * bw + tg / 2, y + ui.dp(4), bw - tg, toolbarH - ui.dp(8));
        // the groups (look; act; command; map) set apart by a faint line
        g.color(0x40FFFFFF);
        for (int i = 1; i < ts.length; i++)
            if (toolGroup(ts[i]) != toolGroup(ts[i - 1])) g.fillRect(ui.dp(4) + i * bw - Math.max(1, ui.dp(0.5f)), y + ui.dp(14), Math.max(1, ui.dp(1)), toolbarH - ui.dp(28));
        if (inspectorOpen()) {
            inspector(g, 0, 0, W, y);
            return;
        }
        String[][] rows = palette();
        if (rows == null) return;
        float ph = paletteFixedH();
        float py = y - ph;
        g.color(0xEC121820);
        g.fillRect(0, py, W, ph);
        g.color(0x18FFFFFF);
        g.fillRect(0, py, W, 1);
        ui.block(0, py, W, ph);
        String cap = paletteCaption();
        if (cap != null) {
            g.color(Ui.DIM);
            float cs = Ui.shrink(g, cap, W - ui.dp(20), ui.dp(Ui.S + 0.5f), ui.dp(9), false);
            g.text(Ui.fit(g, cap, W - ui.dp(20), cs, false), ui.dp(10), py + ui.dp(14.5f), cs, Gfx.ALIGN_LEFT, false);
        }
        float rh = ui.dp(PAL_ROW);
        java.util.List<String[]> wr = wrapped(rows, W - ui.dp(8));
        for (int r = 0; r < wr.size(); r++) stripRow(g, tool + ":" + palKey() + ":" + r, wr.get(r), ui.dp(4), py + ui.dp(PAL_CAP) + r * rh, W - ui.dp(8), rh - ui.dp(6));
    }

    /** Which of a tool's categories is open (each keeps its own scroll). */
    private String palKey() {
        String c = palCat.get(tool);
        return c == null ? "" : c;
    }

    // where each option sits in its strip (kept, not made anew each frame), and which strip it is in this frame
    private final java.util.HashMap<String, float[]> stripItem = new java.util.HashMap<String, float[]>();
    private final java.util.HashMap<String, String> stripOfItem = new java.util.HashMap<String, String>();

    /**
     * One row of options as a strip: each as wide as its label wants. If they fit they fill the width (in proportion,
     * like before); if not they keep their widths and the strip scrolls sideways under a finger (its own Scroller,
     * with a fling and a rubber band), with a fade and an arrow at the edge that has more.
     */
    private void stripRow(Gfx g, String key, String[] row, float x, float y, float wdt, float h) {
        int n = row.length / 2;
        if (n == 0) return;
        float ts = ui.dp(12.5f), gap = ui.dp(4), min = ui.dp(STRIP_MIN);
        float want = 0;
        for (int i = 0; i < n; i++) want += Math.max(min, g.textWidth(row[i * 2 + 1], ts, true) + ui.dp(16));
        want += gap * (n - 1);
        // a short row (the brush sizes) fits as a segmented row with narrower buttons
        if (want <= wdt) {
            paletteRow(g, row, x, y, wdt, h);
            return;
        }
        float max = want - wdt;
        Scroller sc = scroller(key);
        sc.setMax(max);
        float off = sc.pos;
        scrollArea(sc, x, y - ui.dp(3), wdt, h + ui.dp(6), true);
        g.save();
        g.clip(x, y - ui.dp(3), wdt, h + ui.dp(6));
        float bx = x - off;
        for (int i = 0; i < n; i++) {
            float bw = Math.max(min, g.textWidth(row[i * 2 + 1], ts, true) + ui.dp(16));
            float[] it = stripItem.get(row[i * 2]);
            if (it == null) stripItem.put(row[i * 2], it = new float[3]);
            it[0] = bx + off - x;
            it[1] = bw;
            it[2] = wdt;
            stripOfItem.put(row[i * 2], key);
            // only what is on screen takes taps (one cut by the edge still does, inside the strip)
            if (bx + bw > x && bx < x + wdt) option(row[i * 2], row[i * 2 + 1], bx, y, bw, h);
            bx += bw + gap;
        }
        g.restore();
        // more to one side: a fade over the edge and a small arrow
        float fw = ui.dp(26);
        if (off > 1) stripEdge(g, x, y, fw, h, true);
        if (off < max - 1) stripEdge(g, x + wdt - fw, y, fw, h, false);
        ui.block(x - ui.dp(4), y - ui.dp(3), ui.dp(4), h + ui.dp(6));
    }

    /** The narrowest a strip's option gets (a touch target still 34 dp tall and at least this wide). */
    private static final float STRIP_MIN = 36;

    private void stripEdge(Gfx g, float x, float y, float fw, float h, boolean left) {
        for (int s = 0; s < 6; s++) {
            float a = (left ? 6 - s : s + 1) / 6f;
            g.color(MapPainter.alpha(0xFF121820, Math.min(1, a * 1.1f)));
            g.fillRect(x + s * fw / 6, y - ui.dp(3), fw / 6 + 0.5f, h + ui.dp(6));
        }
        float cx = left ? x + ui.dp(8) : x + fw - ui.dp(8), cy = y + h / 2, d = ui.dp(4) * (left ? -1 : 1);
        g.color(Ui.TEXT);
        g.line(cx - d * 0.6f, cy - ui.dp(5), cx + d * 0.6f, cy, ui.dp(2));
        g.line(cx + d * 0.6f, cy, cx - d * 0.6f, cy + ui.dp(5), ui.dp(2));
    }

    /** Scrolls the strip that holds this option so it is in view (scripted taps; a picked option kept in sight). */
    /** The pause menu shows its less used items. */
    boolean pauseMore;
    private static final String PAUSE_MORE = ",radio,timelapse,savereplay,sharecode,players,shot,hideui,rules,";

    boolean reveal(String id) {
        if (screen == S_NEW) {
            int st = ngStepOf(id);
            if (st < 0 || st == ngStep) return false;
            ngStep = st;
            resetScroll();
            return true;
        }
        if (screen == S_PAUSE && PAUSE_MORE.contains("," + id + ",")) {
            // an item behind More: open it, as a finger would
            if (pauseMore) return false;
            pauseMore = true;
            return true;
        }
        if (screen == S_PAUSE && pauseMore && (",report,save,loadp,settings,tomenu,".contains("," + id + ","))) {
            pauseMore = false;
            return true;
        }
        String key = stripOfItem.get(id);
        float[] it = stripItem.get(id);
        if (key == null || it == null) return false;
        Scroller sc = scroller(key);
        float off = sc.pos;
        if (it[0] < off) off = it[0] - ui.dp(30);
        else if (it[0] + it[1] > off + it[2]) off = it[0] + it[1] - it[2] + ui.dp(30);
        sc.set(off);
        return true;
    }

    /** The Custom game step a button is on (-1: on every step, or none). */
    static int ngStepOf(String id) {
        if (id.equals("preset") || id.equals("size") || id.equals("seed") || id.equals("code")) return 0;
        if (id.startsWith("mode:") || id.startsWith("scen:")) return 1;
        if (id.startsWith("rolepick:") || id.equals("rolesheet") || id.equals("bg:goal") || id.equals("bg:site") || id.startsWith("bs:") || id.equals("bpick")) return 2;
        if (id.equals("stakes") || id.equals("rules") || id.equals("editor") || id.equals("bg:diff")) return 3;
        if (id.equals("start")) return 4;
        return -1;
    }

    private void toolButton(String t, float x, float y, float w2, float h) {
        if (t.equals("fire")) {
            // not a tool but a switch: firing at will, aiming by tapping (survival), or holding fire
            boolean on = w.strat.playerFire, aim = w.surv.enabled && w.surv.manual;
            g0Fill(x, y, w2, h, aim ? 0xFF5A4A24 : on ? 0xFF2E5A34 : 0xFF3A2A2A);
            ui.iconButton("tool:fire", x, y, w2, h, "fire", aim ? "Tap aim" : on ? "Auto fire" : "Hold fire", false);
            return;
        }
        ui.iconButton("tool:" + t, x, y, w2, h, t, toolName(t), t.equals(tool));
    }

    private void g0Fill(float x, float y, float w2, float h, int c) {
        ui.g.color(c);
        ui.g.fillRoundRect(x, y, w2, h, ui.dp(10));
    }

    /** One row of options across a width: each as wide as its label wants, all filling the row. */
    private void paletteRow(Gfx g, String[] row, float x, float y, float wdt, float h) {
        int n = row.length / 2;
        if (n == 0) return;
        float ts = ui.dp(12.5f), gap = ui.dp(4), min = ui.dp(STRIP_MIN);
        float want = 0;
        for (int i = 0; i < n; i++) want += Math.max(min, g.textWidth(row[i * 2 + 1], ts, true) + ui.dp(18));
        // each as wide as its label wants, in proportion: a long name gets the room it needs
        float k = (wdt - gap * (n - 1)) / want;
        float bx = x;
        for (int i = 0; i < n; i++) {
            float bw = Math.max(min, g.textWidth(row[i * 2 + 1], ts, true) + ui.dp(18)) * k;
            option(row[i * 2], row[i * 2 + 1], bx, y, bw, h);
            bx += bw + gap;
        }
    }

    private void option(String id, String label, float x, float y, float bw, float h) {
        if (id.startsWith("x:")) ui.disabled(x, y, bw, h, label, 12.5f);
        else ui.button(id, x, y, bw, h, label, paletteOn(id), 12.5f);
    }

    /** The side palette's columns and button height, worked out by sideFit for this frame. */
    private int sideCols = 2;
    private float sideBh;

    /**
     * Sideways, the options sit in a panel beside the rail. Its width and columns are chosen so that every label is
     * whole and every option fits the screen's height: two columns as wide as the longest label (never narrower than
     * the old panel), lower buttons if they don't fit, then three or four columns, up to half the screen.
     */
    private float sideFit(String[][] rows, int W, int H) {
        float base = Math.min(ui.dp(210), W * 0.27f);
        Gfx g = lastG;
        sideCols = 2;
        sideBh = ui.dp(40);
        if (rows == null || g == null) return base;
        float ts = ui.dp(12.5f), labelW = ui.dp(44);
        for (String[] row : rows)
            for (int i = 0; i + 1 < row.length; i += 2)
                if (row.length > 2) labelW = Math.max(labelW, g.textWidth(row[i + 1], ts, true) + ui.dp(18));
        float availH = H - topH - ui.dp(8) - ui.dp(22) - ui.dp(10);
        String cap = paletteCaption();
        float best = base, lastCapH = 0;
        int lastLines = 1, lastGroups = 0;
        for (int cols = 2; cols <= 4; cols++) {
            float wdt = Math.max(cols == 2 ? base : 0, cols * labelW + (cols - 1) * ui.dp(8) + ui.dp(16));
            if (wdt > W * 0.5f && cols > 2) break;
            float capH = cap == null ? 0 : Math.min(3, Ui.lines(g, cap, wdt - ui.dp(20), ui.dp(Ui.S + 0.5f))) * ui.dp(Ui.S + 0.5f) * 1.3f + ui.dp(6);
            int lines = 0, groups = 0;
            for (String[] row : rows) {
                if (row.length == 0) continue;
                lines += (row.length / 2 + rowCols(g, row, cols, wdt) - 1) / rowCols(g, row, cols, wdt);
                groups++;
            }
            for (int hi = 0; hi < 2; hi++) {
                float bh = ui.dp(hi == 0 ? 40 : 34), gap = ui.dp(hi == 0 ? 6 : 4);
                // the last that still fits across is kept if nothing fits down
                sideCols = cols;
                sideBh = bh;
                best = Math.min(wdt, W * 0.5f);
                if (capH + lines * (bh + gap) + Math.max(0, groups - 1) * ui.dp(SIDE_GROUP) <= availH) return best;
            }
            lastCapH = capH;
            lastLines = Math.max(1, lines);
            lastGroups = groups;
        }
        // nothing fits down even at the lower height: lower still, so the last option isn't under the screen's edge
        sideBh = Math.max(ui.dp(28), (availH - lastCapH - Math.max(0, lastGroups - 1) * ui.dp(SIDE_GROUP)) / lastLines - ui.dp(4));
        return best;
    }

    /** The options as a panel beside the rail (landscape): two columns or more, every label whole. */
    private void sidePalette(Gfx g, String[][] rows, float x, float y, float wdt, float h) {
        g.color(0xEC121820);
        g.fillRect(x, y, wdt, h);
        g.color(0x18FFFFFF);
        g.fillRect(x + wdt - 1, y, 1, h);
        ui.block(x, y, wdt, h);
        String cap = paletteCaption();
        float yy = y + ui.dp(8);
        // sideways the rail has no room for names: the tool's name heads its options
        g.color(Ui.TEXT);
        g.text(toolName(tool), x + ui.dp(10), yy + ui.dp(16), ui.dp(Ui.L), Gfx.ALIGN_LEFT, true);
        yy += ui.dp(22);
        if (cap != null) yy += ui.wrap(cap, x + ui.dp(10), yy + ui.dp(10), wdt - ui.dp(20), ui.dp(Ui.S + 0.5f), Ui.DIM, 3) + ui.dp(6);
        float bh = sideBh > 0 ? sideBh : ui.dp(40), gap = bh < ui.dp(40) ? ui.dp(4) : ui.dp(6);
        boolean first = true;
        for (String[] row : rows) {
            if (row.length == 0) continue;
            // each row of options is a group of its own (the kinds, then the sizes), a little apart from the last
            if (!first) yy += ui.dp(SIDE_GROUP);
            first = false;
            int cols = rowCols(g, row, Math.max(2, sideCols), wdt);
            float bw = (wdt - ui.dp(16) - (cols - 1) * ui.dp(8)) / cols;
            int k = 0;
            for (int i = 0; i < row.length / 2; i++) {
                // a lone option, or a label longer than a column, takes the whole line
                boolean wide = row.length == 2 || g.textWidth(row[i * 2 + 1], ui.dp(12.5f), true) > bw - ui.dp(12);
                if (wide && k % cols != 0) k += cols - k % cols;
                option(row[i * 2], row[i * 2 + 1], x + ui.dp(8) + (k % cols) * (bw + ui.dp(8)), yy + (k / cols) * (bh + gap), wide ? wdt - ui.dp(16) : bw, bh);
                k += wide ? cols : 1;
            }
            yy += ((k + cols - 1) / cols) * (bh + gap);
        }
    }

    /** The space between the side palette's groups of options. */
    private static final float SIDE_GROUP = 10;

    /** A side palette row's columns: short labels (the brush sizes) go four across, the rest as the panel's. */
    private int rowCols(Gfx g, String[] row, int cols, float wdt) {
        if (cols >= 4 || row.length < 8) return cols;
        float bw = (wdt - ui.dp(16) - 3 * ui.dp(8)) / 4;
        for (int i = 1; i < row.length; i += 2) if (g.textWidth(row[i], ui.dp(12.5f), true) > bw - ui.dp(12)) return cols;
        return 4;
    }

    // ------------------------------------------------------------------ the inspector

    private float inspectorH;
    /** The inspector sheet last showed this (a new one starts its text at the top). */
    private String inspTitle;

    /** The replay's controls under the map (not while a sheet is open there). */
    boolean replayBarShown() {
        return replay != null && !inspectorOpen() && !hideUi;
    }

    /** A horde whose sheet is open (its id), or -1. */
    int inspHorde = -1;

    Strategic.Horde hordeById(int id) {
        for (Strategic.Horde h : w.strat.hordes) if (h.id == id && h.alive && h.count > 0) return h;
        return null;
    }

    boolean inspectorOpen() {
        return inspEnt >= 0 || inspHorde >= 0 || inspFerry >= 0 || inspVeh >= 0 || inspFac >= 0 || inspSettle >= 0 || inspBuilding >= 0 || inspDistrict >= 0 || ((inspSquad != null || inspFormation != null) && !tool.equals("orders"));
    }

    void closeInspector() {
        inspEnt = inspVeh = inspFac = inspSettle = inspBuilding = inspDistrict = inspFerry = inspHorde = -1;
        if (!tool.equals("orders")) {
            inspSquad = null;
            inspFormation = null;
        }
    }

    // the inspector's bars: label, fraction, colour, value text
    private final String[] barLabel = new String[4], barText = new String[4];
    private final float[] barFrac = new float[4];
    private final int[] barCol = new int[4];
    private int bars;
    private String inspIcon = "look";
    private int inspIconCol = Ui.TEXT;

    private void bar(String label, float frac, int col, String text) {
        if (bars >= 4) return;
        barLabel[bars] = label;
        barFrac[bars] = Math.max(0, Math.min(1, frac));
        barCol[bars] = col;
        barText[bars] = text;
        bars++;
    }

    private static int healthCol(float f) {
        return f > 0.6f ? 0xFF5CC86A : f > 0.3f ? 0xFFE0C040 : 0xFFE04848;
    }

    /** Who or what was tapped, as a sheet: a bottom sheet in portrait (above the tools), a side sheet in landscape. */
    private void inspector(Gfx g, float sx, float top, float sw, float bottom) {
        int W = g.width();
        float m = ui.dp(10);
        String title = "", sub = "";
        StringBuilder body = new StringBuilder();
        String[] actions;
        bars = 0;
        inspTrace = -1;
        inspIcon = "look";
        inspIconCol = Ui.TEXT;
        Ents e = w.e;
        if (inspEnt >= 0) {
            int i = inspEnt;
            if (e.loc[i] == Ents.NONE) {
                closeInspector();
                return;
            }
            title = w.nameOf(i);
            float hp = Math.max(0, e.hp[i]) / Math.max(1, e.maxHp[i]);
            if (e.kind[i] == Ents.ZOMBIE) {
                Content.ZType t = w.ztypeOf(i);
                inspIcon = "dead";
                inspIconCol = 0xFFFF7A6A;
                sub = e.loc[i] == Ents.BODY ? "Put down" + (title.equals(t.name) ? "" : ", " + t.name) : title.equals(t.name) ? "A zombie" : t.name;
                // a body has no health to show
                if (e.loc[i] != Ents.BODY) bar("Health", hp, 0xFFB03030, (int) Math.max(0, e.hp[i]) + " of " + (int) e.maxHp[i]);
                if ((e.flags[i] & Ents.F_HELMET) != 0) body.append("Wearing a helmet. ");
                if (t.smash) body.append("Smashes through things. ");
            } else {
                Content.Unit u = w.unitOf(i);
                inspIcon = e.kind[i] == Ents.COP ? "police" : e.kind[i] == Ents.SOLDIER ? "army" : "people";
                inspIconCol = e.kind[i] == Ents.COP ? 0xFF7FA8FF : e.kind[i] == Ents.SOLDIER ? WorldView.C_ARMY : WorldView.C_CIV;
                sub = u.name + (u.agency.length() > 0 ? ", " + u.agency : "");
                if (e.loc[i] == Ents.BODY) sub = "Killed. " + sub;
                if (e.loc[i] != Ents.BODY) bar("Health", hp, healthCol(hp), (int) Math.max(0, e.hp[i]) + " of " + (int) e.maxHp[i]);
                if (u.weapon != null && e.loc[i] != Ents.BODY) bar("Ammo", e.ammo[i] / (float) Math.max(1, u.weapon.ammo), 0xFFE0C040, e.ammo[i] + " rounds, " + u.weapon.name);
                if (e.armed(i)) {
                    String doing = w.aai.doing(i);
                    if (e.loc[i] == Ents.FREE && doing.length() > 0) sub = doing + ". " + sub;
                    if (e.loc[i] == Ents.BODY) {
                        String why = w.stats.rec.deathReason(e.uid[i]);
                        if (why.length() > 0) body.append("Fell: ").append(why).append(". ");
                    }
                    if (w.stats.rec.traceLength(i) > 0) inspTrace = i;
                }
                if (e.kills[i] > 0) body.append(e.kills[i]).append(e.kills[i] == 1 ? " kill. " : " kills. ");
                if ((e.flags[i] & Ents.F_INFECTED) != 0) body.append("Bitten and infected. ");
                if (e.squad[i] >= 0) {
                    Squads.Squad s = w.sq.get(e.squad[i]);
                    body.append(Names.readable(s.name)).append(" (").append(s.label).append("): ").append(Squads.ORDER_NAMES[s.order]).append(". ");
                }
                if (e.kind[i] == Ents.CIV && i != w.playerEnt) {
                    String[] st = {"Out and about", "Fleeing", "Heading for shelter", "Evacuating", "Going home", ""};
                    // (no line at all for a state with no words, rather than a lone full stop)
                    String what = st[Math.min(5, e.state[i])];
                    if (what.length() > 0) body.append(what).append(". ");
                }
            }
            boolean squadable = e.squad[i] >= 0 && w.mode != World.MODE_SURVIVOR;
            // God can take over anyone living (the stick moves them; Release gives them back)
            boolean god = w.roles.role == Roles.GOD && replay == null && e.loc[i] == Ents.FREE && e.kind[i] != Ents.ZOMBIE && w.playerEnt < 0;
            java.util.List<String> acts = new java.util.ArrayList<String>();
            // nothing to follow on a body
            if (e.loc[i] != Ents.BODY) {
                acts.add("i:follow");
                acts.add(cam.follow == i ? "Stop following" : "Follow");
            }
            if (squadable && replay == null && w.roles.canOrder(w.sq.get(e.squad[i]))) {
                acts.add("i:squad");
                acts.add("Orders");
            }
            if (god) {
                acts.add("i:possess");
                acts.add("Control");
            }
            acts.add("i:close");
            acts.add("Close");
            actions = acts.toArray(new String[0]);
        } else if (inspVeh >= 0) {
            int v = inspVeh;
            Vehicles vs = w.veh;
            if (vs.state[v] == Vehicles.V_NONE) {
                closeInspector();
                return;
            }
            Content.VType t = vs.type(v);
            inspIcon = t.faction.equals("police") ? "police" : t.faction.equals("army") ? "army" : "send";
            inspIconCol = t.faction.equals("police") ? 0xFF7FA8FF : t.faction.equals("army") ? WorldView.C_ARMY : 0xFFE3B21F;
            title = Names.readable(t.name + " " + Names.callsign(t.faction.equals("police") ? Ents.COP : Ents.SOLDIER, vs.uid[v]));
            sub = Vehicles.STATE_NAMES[vs.state[v]] + (vs.siren[v] ? ", lights and siren" : "");
            float cond = Math.max(0, vs.hp[v]) / t.hp;
            bar("Condition", cond, healthCol(cond), (int) (cond * 100) + "%");
            bar("Fuel", vs.fuel[v], 0xFFC08040, (int) (vs.fuel[v] * 100) + "%");
            if (t.seats > 0) bar("Aboard", vs.crewN[v] / (float) t.seats, 0xFF7FA8FF, vs.crewN[v] + " of " + t.seats);
            if (vs.kills[v] > 0) body.append(vs.kills[v]).append(vs.kills[v] == 1 ? " kill. " : " kills. ");
            if (vs.squad[v] >= 0) {
                Squads.Squad s = w.sq.get(vs.squad[v]);
                body.append(Names.readable(s.name)).append(": ").append(Squads.ORDER_NAMES[s.order]).append(". ");
            }
            if (w.roles.role == Roles.GOD && replay == null && vs.usable(v)) {
                Orders.VOrder vo = w.orders.vorder(v);
                if (vo != null) body.append(Orders.VO_NAMES[vo.kind]).append(" as ordered. ");
                body.append(w.fleet.describe(v));
                actions = new String[]{"i:vorders", "Send", "ix:vreturn", "Return", "i:drive", w.orders.drives(v) ? "Driving" : "Drive",
                        "i:followv", cam.followVehicle == v ? "Stop following" : "Follow", "i:close", "Close"};
            } else actions = new String[]{"i:followv", cam.followVehicle == v ? "Stop following" : "Follow", "i:close", "Close"};
        } else if (inspFac >= 0) {
            Region.Facility f = w.r.facilities.get(inspFac);
            title = f.name;
            boolean on = w.strat.online[f.id];
            inspIcon = f.kind == Region.F_POLICE ? "police" : f.kind == Region.F_BASE || f.kind == Region.F_ARMORY ? "army" : "town";
            inspIconCol = on ? Ui.TEXT : 0xFFFF7A6A;
            sub = on ? "Working" : "Overrun";
            if (f.kind == Region.F_POWER) body.append(on ? "Powering " : "Was powering ").append(w.strat.gridName(f.grid)).append(". ");
            if (f.kind == Region.F_POLICE || f.kind == Region.F_BASE || f.kind == Region.F_ARMORY) {
                int waiting = w.forces.armedAt(f, Ents.COP) + w.forces.armedAt(f, Ents.SOLDIER);
                bar("Ammo", (float) Math.log10(1 + f.ammo) / 5, 0xFFE0C040, News.num((int) f.ammo) + " rounds");
                body.append(waiting).append(" waiting here. ");
            }
            if (f.kind == Region.F_HOSPITAL) body.append(on ? "Taking in the bitten. " : "The sick inside have turned. ");
            if (f.kind == Region.F_FUEL) body.append(on ? "Refuelling the town's vehicles. " : "Vehicles here can't refuel. ");
            if (f.food > 0) bar("Food", (float) Math.log10(1 + f.food) / 6, 0xFF60C060, fmt((int) f.food) + " person-days");
            if (f.fuel > 0) bar("Fuel", (float) Math.log10(1 + f.fuel) / 4, 0xFFC08040, (int) f.fuel + " t");
            if (f.med > 0) bar("Medicine", (float) Math.log10(1 + f.med) / 4, 0xFFE0E0F0, (int) f.med + " doses");
            actions = new String[]{"i:close", "Close"};
        } else if (inspSettle >= 0) {
            Region.Settlement s = w.r.settlements.get(inspSettle);
            title = (s.capital ? "★ " : "") + s.name;
            inspIcon = "town";
            sub = (s.capital ? "Capital" : Region.SNAMES[s.kind]) + (s.state >= 0 && s.state < w.r.states.size() ? ", " + w.r.states.get(s.state).name : "")
                    + (w.gov.evacuating(s.id) ? ", evacuating" : "") + (w.roles.quarantined(s.id) ? ", QUARANTINED" : "")
                    + (w.disp.perimeterMode(s.id) ? ", under a police cordon" : "");
            Records rc = w.stats.rec;
            if (rc.townHow[s.id] != Records.T_NONE) {
                sub = (rc.townHow[s.id] == Records.T_FELL ? "Fallen, " : "Abandoned, ") + sub;
                body.append(rc.townHow[s.id] == Records.T_FELL ? "Fell on " : "Abandoned on ").append(clockAt(rc.townAt[s.id]).replace("  ", " at "))
                        .append(": ").append(rc.townWhy[s.id]).append(". ");
            } else if (rc.touched(s.id)) body.append("Holding (zombies at most ").append(WorldView.people(rc.townPeakZ[s.id])).append("). ");
            int still = w.stats.popBySettlement[s.id], dead = w.stats.zBySettlement[s.id];
            bar("People", still / (float) Math.max(1, s.residents), WorldView.C_CIV, WorldView.people(still) + " of " + WorldView.people(s.residents));
            bar("Zombies", dead <= 0 ? 0 : (float) Math.log10(1 + dead) / 6, 0xFFE04848, WorldView.people(dead));
            if (s.grid >= 0) body.append(w.strat.gridOn[s.grid] ? "Power on. " : "No power. ");
            body.append("The people are ").append(w.media.mood(s.id));
            if (w.society.militia[s.id] > 0) body.append(", ").append(w.society.militia[s.id]).append(" in militias");
            body.append(w.command.describe(s.id));
            boolean town = s.kind == Region.S_CITY || s.kind == Region.S_TOWN;
            int ro = w.roles.role;
            boolean mine = ro == Roles.GOD || ro == Roles.PRESIDENT || (ro == Roles.INCIDENT && w.roles.target == s.id);
            java.util.List<String> acts = new java.util.ArrayList<String>();
            if (town && mine && replay == null) {
                acts.add("i:evac");
                acts.add(w.gov.evacuating(s.id) ? "Stop evacuating" : "Evacuate" + tag(Actions.EVAC, new int[]{s.id, 1}));
                if (ro != Roles.INCIDENT) {
                    acts.add("i:quar");
                    acts.add(w.roles.quarantined(s.id) ? "Lift quarantine" : "Quarantine" + tag(Actions.QUARANTINE, new int[]{s.id, 1}));
                }
                if (ro != Roles.INCIDENT) {
                    acts.add("ix:curfew");
                    acts.add(w.gov.curfew ? "Lift curfew" : "Curfew");
                }
                acts.add("i:army");
                acts.add("Send army");
            } else {
                acts.add("i:zoom");
                acts.add("Go there");
            }
            acts.add("i:close");
            acts.add("Close");
            actions = acts.toArray(new String[0]);
        } else if (inspBuilding >= 0) {
            String[] d = describeBuilding(w, inspBuilding);
            if (d == null) {
                closeInspector();
                return;
            }
            title = d[0];
            sub = d[1];
            body.append(d[2]);
            inspIcon = "town";
            actions = new String[]{"i:close", "Close"};
        } else if (inspDistrict >= 0) {
            int[] c = districtCounts(w, inspDistrict);
            title = districtName(w, inspDistrict);
            inspIcon = "town";
            sub = "District, 2 km across";
            bar("People", c[0] / (float) Math.max(1, c[3]), WorldView.C_CIV, WorldView.people(c[0]) + " of " + WorldView.people(c[3]));
            bar("Zombies", c[1] <= 0 ? 0 : (float) Math.log10(1 + c[1]) / 6, 0xFFE04848, WorldView.people(c[1]));
            if (c[2] > 0) body.append(WorldView.people(c[2])).append(" bitten and not yet turned. ");
            if (c[4] > 0) body.append(c[4]).append(c[4] == 1 ? " fire burning. " : " fires burning. ");
            actions = new String[]{"i:close", "Close"};
        } else if (inspFerry >= 0 && w.ferries != null) {
            String[] ls = w.ferries.sheet(inspFerry);
            title = ls[0];
            sub = ls[1];
            inspIcon = "look";
            int fi = inspFerry;
            bar("Passengers", (w.ferries.people[fi] + w.ferries.inf[fi] + w.ferries.dead[fi]) / (float) w.ferries.capacity(), WorldView.C_CIV,
                    (w.ferries.people[fi] + w.ferries.inf[fi]) + " of " + w.ferries.capacity());
            bar("Cars", w.ferries.cars[fi] / (float) w.ferries.carCapacity(), 0xFFB0B8C0, w.ferries.cars[fi] + " of " + w.ferries.carCapacity());
            for (int k = 2; k < ls.length; k++) body.append(ls[k]).append(". ");
            boolean decide = replay == null && (w.mode == World.MODE_SANDBOX || w.roles.decidesNation());
            String fl = cam.followFerry == fi ? "Stop following" : "Follow";
            actions = !decide ? new String[]{"ix:fferry", fl, "i:close", "Close"}
                    : new String[]{"ix:fferry", fl, w.ferries.closed[fi] ? "fy:run" : "fy:stop", w.ferries.closed[fi] ? "Run" : "Stop", w.ferries.order[fi] == Ferries.O_COMMANDEER ? "fy:run" : "fy:cmd",
                    w.ferries.order[fi] == Ferries.O_COMMANDEER ? "Timetable" : "Evacuate island", "fy:route", w.ferries.reroute[fi] >= 0 ? "Usual route" : "Reroute",
                    "fy:block", w.ferries.blockade ? "Lift blockade" : "Blockade", "i:close", "Close"};
        } else if (inspHorde >= 0) {
            Strategic.Horde h = hordeById(inspHorde);
            if (h == null) {
                closeInspector();
                return;
            }
            title = "A horde of " + WorldView.people(h.count);
            inspIcon = "dead";
            inspIconCol = 0xFFFF7A6A;
            sub = h.waitT > 0 ? "Gathering" : "On the march";
            int t = h.target;
            if (t >= 0 && t < w.r.settlements.size()) body.append("Heading for ").append(w.r.settlements.get(t).name).append(". ");
            body.append("Zombies moving together across the country, counted rather than drawn one by one.");
            actions = new String[]{"ix:fhorde", cam.followHorde == h.id ? "Stop following" : "Follow", "i:close", "Close"};
        } else if (inspFormation != null) {
            Forces.Formation f = inspFormation;
            if (!f.alive) {
                closeInspector();
                return;
            }
            title = f.name;
            inspIcon = f.faction == Ents.COP ? "police" : "army";
            inspIconCol = f.faction == Ents.COP ? 0xFF7FA8FF : WorldView.C_ARMY;
            boolean gen = underGeneral(f);
            sub = Forces.STATES[f.state] + (f.player ? ", under your command" : f.task >= 0 ? ", sent to " + w.r.settlements.get(f.task).name : "")
                    + (w.roles.commandsFormations() && !f.player ? (gen ? ", under the general" : ", awaiting your orders") : "");
            float frac = f.start > 0 ? f.strength() / (float) f.start : 1;
            bar("Strength", frac, healthCol(frac), f.strength() + (f.faction == Ents.COP ? " officers" : " soldiers"));
            bar("Ammo", (float) Math.log10(1 + f.hq.ammo) / 5, 0xFFE0C040, News.num((int) f.hq.ammo) + " rounds");
            body.append(f.deployed).append(" out in squads");
            Content.VType tank = w.c.vtype("tank");
            if (tank != null && f.hq.vpool[tank.index] + f.tanksOut > 0) body.append(", ").append(f.hq.vpool[tank.index] + f.tanksOut).append(" tanks");
            if (f.t.guns > 0) body.append(", ").append(f.t.guns).append(" guns");
            body.append(". ").append(fmt(f.kills)).append(" zombies destroyed, ").append(f.losses).append(" lost.");
            for (Records.Unit ru : w.stats.rec.units)
                if (ru.id == f.id && ru.brokeAt >= 0)
                    body.append(" Broke on ").append(clockAt(ru.brokeAt).replace("  ", " at ")).append(": ").append(ru.why).append(".");
            if (w.roles.commandsFormations() && replay == null)
                actions = gen ? new String[]{"o:ftake", "Take command", "i:close", "Close"}
                        : new String[]{"i:fcommand", "Move", "ix:fp:" + Orders.FP_DEFEND, "Defend", "ix:fp:" + Orders.FP_DIGIN, "Dig in",
                        "ix:fp:" + Orders.FP_WITHDRAW, "Withdraw", "o:frelease", "To the general", "i:close", "Close"};
            else actions = new String[]{"i:close", "Close"};
        } else {
            Squads.Squad s = inspSquad;
            if (s == null || !s.alive) {
                closeInspector();
                inspSquad = null;
                return;
            }
            title = Names.readable(s.name) + " (" + s.label + ")";
            inspIcon = s.faction == Ents.COP ? "police" : "army";
            inspIconCol = s.faction == Ents.COP ? 0xFF7FA8FF : WorldView.C_ARMY;
            sub = Squads.ORDER_NAMES[s.order] + ", " + s.n + (s.faction == Ents.COP ? " officers" : " soldiers");
            body.append(s.kills).append(" kills, ").append(s.losses).append(" lost");
            java.util.List<String> acts = new java.util.ArrayList<String>();
            if (replay == null && w.roles.canOrder(s)) {
                acts.add("i:squad");
                acts.add("Move");
                acts.add("ix:hold");
                acts.add("Hold");
                if (s.home >= 0) {
                    acts.add("ix:retreat");
                    acts.add("Retreat");
                    acts.add("ix:home");
                    acts.add("Send home");
                }
            }
            acts.add("ix:fsquad");
            acts.add(cam.followSquad == s.id ? "Stop following" : "Follow");
            acts.add("i:close");
            acts.add("Close");
            actions = acts.toArray(new String[0]);
        }
        String text = body.toString().trim();
        float pad = ui.dp(14);
        float textW = sw - (landscape ? m : m * 2) - pad * 2;
        int bl = text.length() == 0 ? 0 : Ui.lines(ui.g, text, textW, ui.dp(12.5f));
        float barH = ui.dp(26);
        int acts = 0;
        for (int k = 0; k < actions.length / 2; k++) if (!actions[k * 2].equals("i:close")) acts++;
        float traceH = inspTrace >= 0 ? ui.dp(40) : 0;
        float pad0 = ui.dp(14), pwGuess = (landscape ? sw - ui.dp(10) : W - m * 2) - pad0 * 2;
        int perRow = Math.max(1, Math.min(acts, (int) ((pwGuess + ui.dp(8)) / (ui.dp(96) + ui.dp(8)))));
        int actRows = acts == 0 ? 0 : (acts + perRow - 1) / perRow;
        float actH = actRows == 0 ? ui.dp(8) : actRows * ui.dp(46) + ui.dp(14);
        float contentH = ui.dp(58) + bars * barH + traceH + (bl > 0 ? bl * ui.dp(16.5f) + ui.dp(6) : 0) + actH;
        float x, y, pw, ph;
        if (landscape) {
            x = sx + ui.dp(4);
            y = top + ui.dp(6);
            pw = sw - ui.dp(10);
            ph = Math.min(bottom - ui.dp(12), contentH);
        } else {
            inspectorH = Math.min(contentH, g.height() * 0.45f) + ui.dp(4);
            x = m;
            y = bottom - inspectorH;
            pw = W - m * 2;
            ph = inspectorH - ui.dp(6);
        }
        ui.panel(x, y, pw, ph);
        // the header: an icon, the name, what it is
        g.color(0xFF232C38);
        g.fillCircle(x + pad + ui.dp(15), y + ui.dp(28), ui.dp(16));
        Icons.draw(g, inspIcon, x + pad + ui.dp(15), y + ui.dp(28), ui.dp(18), inspIconCol);
        float tx = x + pad + ui.dp(40);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, title, pw - (tx - x) - pad - ui.dp(36), ui.dp(Ui.L + 1), true), tx, y + ui.dp(25), ui.dp(Ui.L + 1), Gfx.ALIGN_LEFT, true);
        g.color(Ui.DIM);
        float subS = Ui.shrink(g, sub, pw - (tx - x) - pad - ui.dp(36), ui.dp(12), ui.dp(10), false);
        g.text(Ui.fit(g, sub, pw - (tx - x) - pad - ui.dp(36), subS, false), tx, y + ui.dp(43), subS, Gfx.ALIGN_LEFT, false);
        ui.button("i:close", x + pw - ui.dp(40), y + ui.dp(8), ui.dp(32), ui.dp(32), "✕", false, 13);
        float yy = y + ui.dp(60);
        // the bars
        for (int k = 0; k < bars; k++) {
            float lw = ui.dp(72);
            g.color(Ui.DIM);
            g.text(barLabel[k], x + pad, yy + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, false);
            float bx = x + pad + lw, bw = pw - pad * 2 - lw;
            g.color(0xFF2A333F);
            g.fillRoundRect(bx, yy + ui.dp(3), bw, ui.dp(11), ui.dp(5));
            g.color(barCol[k]);
            if (barFrac[k] > 0) g.fillRoundRect(bx, yy + ui.dp(3), Math.max(ui.dp(10), bw * barFrac[k]), ui.dp(11), ui.dp(5));
            g.color(0xFFFFFFFF);
            g.textHalo(Ui.fit(g, barText[k], bw - ui.dp(10), ui.dp(Ui.S), true), bx + ui.dp(6), yy + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true, 0xA0000000, ui.dp(1));
            yy += barH;
        }
        if (inspTrace >= 0) {
            tracer(g, inspTrace, x + pad, yy, pw - pad * 2);
            yy += traceH;
        }
        if (bl > 0) {
            // the text scrolls in the room the sheet has for it, rather than being cut short
            float bodyY = yy, bodyH = y + ph - actH - yy, lh = ui.dp(12.5f) * 1.3f;
            float textH = bl * lh + ui.dp(8);
            Scroller sc = scroller("inspector");
            if (!title.equals(inspTitle)) sc.set(0);
            inspTitle = title;
            sc.setMax(textH - bodyH);
            if (textH > bodyH && bodyH > lh) {
                scrollArea(sc, x, bodyY, pw, bodyH, false);
                g.save();
                g.clip(x, bodyY, pw, bodyH);
                ui.wrap(text, x + pad, bodyY + ui.dp(13) - sc.pos, textW, ui.dp(12.5f), Ui.TEXT, bl);
                g.restore();
                float th = bodyH * bodyH / textH, f = Math.max(0, Math.min(1, sc.pos / (textH - bodyH)));
                g.color(0x50FFFFFF);
                g.fillRoundRect(x + pw - ui.dp(6), bodyY + (bodyH - th) * f, ui.dp(3), th, ui.dp(1.5f));
                yy += bodyH;
            } else yy += ui.wrap(text, x + pad, yy + ui.dp(13), textW, ui.dp(12.5f), Ui.TEXT, bl) + ui.dp(6);
        }
        // the actions (Close is the button in the corner)
        int n = 0;
        for (int k = 0; k < actions.length / 2; k++) if (!actions[k * 2].equals("i:close")) n++;
        if (n == 0) return;
        int per = Math.max(1, Math.min(n, (int) ((pw - pad * 2 + ui.dp(8)) / (ui.dp(96) + ui.dp(8)))));
        int rowsN = (n + per - 1) / per;
        int q = 0;
        for (int k = 0; k < actions.length / 2; k++) {
            if (actions[k * 2].equals("i:close")) continue;
            int row = q / per, col = q % per;
            // the last row's buttons share its whole width
            int inRow = row == rowsN - 1 ? n - row * per : per;
            float aw = (pw - pad * 2 - ui.dp(8) * (inRow - 1)) / inRow;
            ui.button(actions[k * 2], x + pad + col * (aw + ui.dp(8)), y + ph - ui.dp(12) - (rowsN - row) * ui.dp(46) + ui.dp(6), aw, ui.dp(40), actions[k * 2 + 1], q == 0, 13);
            q++;
        }
    }

    // ------------------------------------------------------------------ the end

    private void endPanel(Gfx g) {
        if (w.ops.enabled && w.ops.def != null && replay == null) {
            opsUi.endPanel(g); // a scenario of our own: the stars, the medals, the celebration
            return;
        }
        if (w.stakes.on) {
            stakesEnd(g);
            return;
        }
        int W = g.width(), H = g.height();
        float pw = Math.min(W - ui.dp(32), ui.dp(360));
        // a person's own end in a campaign: how the campaign stood, too
        String camp = goalShown() && w.roles.progressText != null && w.roles.progressText.length() > 0 ? w.scenario.name + ": " + w.roles.progressText + "." : null;
        int cl = camp == null ? 0 : Math.min(3, Ui.lines(g, camp, pw - ui.dp(32), ui.dp(12)));
        String endText = w.endText == null ? "" : w.endText;
        int el = Math.min(3, Ui.lines(g, endText, pw - ui.dp(32), ui.dp(13)));
        float ph = ui.dp(64) + el * ui.dp(13) * 1.3f + (cl > 0 ? ui.dp(8) + cl * ui.dp(12) * 1.3f : 0) + ui.dp(72);
        float x = (W - pw) / 2, y = Math.min(H * 0.3f, H - ph - ui.dp(16));
        ui.panel(x, y, pw, ph);
        g.color(w.won ? Ui.GOOD : Ui.ACCENT);
        g.text(Ui.fit(g, w.endTitle == null ? "It's over" : w.endTitle, pw - ui.dp(24), ui.dp(20), true), x + pw / 2, y + ui.dp(36), ui.dp(20), Gfx.ALIGN_CENTER, true);
        float ty = y + ui.dp(64) + ui.wrap(endText, x + ui.dp(16), y + ui.dp(64), pw - ui.dp(32), ui.dp(13), Ui.TEXT, 3);
        if (camp != null) ui.wrap(camp, x + ui.dp(16), ty + ui.dp(8), pw - ui.dp(32), ui.dp(12), Ui.DIM, 3);
        float bw = (pw - ui.dp(48)) / 3;
        ui.button("report", x + ui.dp(16), y + ph - ui.dp(56), bw, ui.dp(40), "Report", false, 13);
        ui.button("watch", x + ui.dp(24) + bw, y + ph - ui.dp(56), bw, ui.dp(40), "Keep watching", false, 12);
        ui.button("tomenu", x + ui.dp(32) + bw * 2, y + ph - ui.dp(56), bw, ui.dp(40), "Menu", false, 13);
        bestBadge(g, x + pw / 2, y);
        modal(y, y + ph);
        keepHud(x, y - ui.dp(16), x + pw, y + ph); // (no place note on the map showing round or through it)
    }

    /** "Personal best" on the end card's top edge, when this game set one. */
    private void bestBadge(Gfx g, float cx, float top) {
        if (bestWorld != w) return;
        String t = "\u2605 A personal best";
        float tw = g.textWidth(t, ui.dp(Ui.S), true) + ui.dp(16), h = ui.dp(22);
        g.color(0xFF2E7D3E);
        g.fillRoundRect(cx - tw / 2, top - h / 2, tw, h, h / 2);
        g.color(0xFFFFFFFF);
        g.text(t, cx, top + ui.dp(4.5f), ui.dp(Ui.S), Gfx.ALIGN_CENTER, true);
    }

    // ------------------------------------------------------------------ stakes: resources, decisions, the scorecard

    /** The height of the resources row under the top bar, in dp. */
    private static final float RES_H = 22;
    /** The scorecard is open; the game was paused for a decision card (and starts again when it's answered). */
    boolean scoreOpen, cardPaused;
    private int fbSeen = -1;
    private World fbWorld;
    private float flashT;
    private int flashCol;

    /** The resources row is shown: a game with stakes, played by someone who gives orders. */
    private boolean stakesShown() {
        return w != null && w.stakes.on && w.roles.role <= Roles.PRECINCT;
    }

    /** An order's cost for a button's label (" ($5M)"), or "" without stakes. */
    private String tag(int kind, int[] i) {
        if (w == null || !w.stakes.on) return "";
        String c = w.stakes.costText(kind, i);
        if (c.length() == 0) return "";
        int k = c.indexOf(", ");
        return " (" + (k > 0 ? c.substring(0, k) : c) + ")";
    }

    /** One line across the bottom of the top bar: what there is to spend, red when it's nearly gone. Tap: the scorecard. */
    private void resourceRow(Gfx g, int W) {
        if (!stakesShown()) return;
        Stakes s = w.stakes;
        float h = ui.dp(RES_H), y0 = topH - h, m = ui.dp(10), ts = ui.dp(Ui.S);
        g.color(0xFF18202A);
        g.fillRect(0, y0, W, h);
        // each an icon and its number, coloured: plain while there's enough, amber when it runs short, red when nearly gone
        String[] icon = {null, "people", "fuel", "shell", "army", "strike"};
        String[] lab = {"$" + (int) s.money + "M", (int) w.gov.trust + "%", "" + (int) s.fuel, "" + (int) s.ammo, "" + s.reserves, s.strikes + "/" + s.strikesMax};
        boolean[] low = {s.money < 6, w.gov.trust < 20, s.fuel < 10, s.ammo < 12, s.reserves < 1, s.strikes < 1};
        boolean[] warn = {s.money < 20, w.gov.trust < 45, s.fuel < 40, s.ammo < 40, s.reserves < 2, s.strikes < 2};
        int gi = gradeOf(s.score());
        String sl = Stakes.letter(gi) + " ▸";
        float is = ui.dp(13), ig = ui.dp(3);
        float gw = g.textWidth(sl, ts, true) + ui.dp(14);
        float room = W - m * 2 - gw - ui.dp(6), total = 0;
        for (int k = 0; k < lab.length; k++) total += g.textWidth(lab[k], ts, true) + (icon[k] != null ? is + ig : 0);
        float gap = Math.max(ui.dp(6), (room - total) / (lab.length - 1)), x = m;
        boolean blink = ((int) (view.time * 2)) % 2 == 0;
        float ty = y0 + h / 2 + ts * 0.36f;
        for (int k = 0; k < lab.length; k++) {
            float iw = icon[k] != null ? is + ig : 0, lw = g.textWidth(lab[k], ts, true);
            if (x + iw + lw > W - m - gw - ui.dp(4)) break;
            int col = low[k] ? (blink ? 0xFFFF6A5A : 0xFFB04030) : warn[k] ? Ui.WARN : 0xFFD8E0EA;
            if (icon[k] != null) Icons.draw(g, icon[k], x + is / 2, y0 + h / 2, is, low[k] || warn[k] ? col : 0xFF8C98A8);
            g.color(col);
            g.text(lab[k], x + iw, ty, ts, Gfx.ALIGN_LEFT, true);
            x += iw + lw + gap;
        }
        // the grade, as a chip in its colour; a tap opens the scorecard (what it means, and what was decided)
        int gc = gi <= 1 ? Ui.GOOD : gi == 2 ? Ui.WARN : 0xFFE0453A;
        g.color(MapPainter.alpha(gc, 0.25f));
        g.fillRoundRect(W - m - gw, y0 + ui.dp(3), gw, h - ui.dp(6), ui.dp(6));
        g.color(gc);
        g.text(sl, W - m - gw / 2, ty, ts, Gfx.ALIGN_CENTER, true);
        ui.area("scorecard", 0, y0, W, h);
    }

    /** The people kept alive where zombies came; before they reach any town, says so instead of "0". */
    String savedText(Stakes s) {
        if (s.saved <= 0) return "no town reached by zombies yet";
        return fmt((int) Math.min(Integer.MAX_VALUE, s.saved)) + " alive where zombies came";
    }

    static int gradeOf(int score) {
        return score >= 85 ? 0 : score >= 70 ? 1 : score >= 55 ? 2 : score >= 40 ? 3 : 4;
    }

    private static int gradeColor(int g) {
        return g <= 0 ? Ui.GOOD : g == 1 ? 0xFF8FD070 : g == 2 ? Ui.WARN : g == 3 ? 0xFFE07030 : Ui.ACCENT;
    }

    /** Over the map: the flash and buzz when something goes well or badly, the scorecard, and a decision card. */
    private void stakesOverlay(Gfx g) {
        Stakes s = w.stakes;
        if (!s.on) return;
        int W = g.width(), H = g.height();
        if (fbWorld != w) {
            fbWorld = w;
            fbSeen = s.fbSeq;
        }
        if (s.fbSeq != fbSeen) {
            fbSeen = s.fbSeq;
            if (replay == null) {
                boolean bad = s.fbKind == Stakes.FB_BAD;
                flashT = 0.7f;
                flashCol = bad ? 0xFFE0302A : 0xFF40C060;
                if (bad && settings.vibrate) pf.vibrate(40);
                boolean isCard = s.card != null && s.fbText.equals(s.card.title);
                if (!isCard && !w.ended) toast(s.fbText);
            }
        }
        if (flashT > 0) {
            float a = Math.min(1, flashT / 0.7f) * (settings.reduceMotion ? 0.15f : 0.35f);
            float b = ui.dp(10);
            g.color(MapPainter.alpha(flashCol, a));
            g.fillRect(0, 0, W, b);
            g.fillRect(0, H - b, W, b);
            g.fillRect(0, 0, b, H);
            g.fillRect(W - b, 0, b, H);
            g.color(MapPainter.alpha(flashCol, a * 0.25f));
            g.fillRect(0, 0, W, H);
            flashT -= 0.016f;
        }
        if (scoreOpen && !w.ended) scorecard(g);
        Stakes.Card c = s.card;
        if (c != null && replay == null && !w.ended) {
            if (!paused) {
                paused = true;
                cardPaused = true;
            }
            decisionCard(g, c);
        }
    }

    /** A decision card: what's happening, and two or three choices, each with what it will cost and do. */
    private void decisionCard(Gfx g, Stakes.Card c) {
        int W = g.width(), H = g.height();
        g.color(0xB0000000);
        g.fillRect(0, 0, W, H);
        ui.block(0, 0, W, H);
        float m = ui.dp(16), pw = Math.min(W - ui.dp(24), ui.dp(420)), tw = pw - m * 2;
        float ts = ui.dp(19), bs = ui.dp(13.5f), es = ui.dp(12);
        int tl = Math.min(2, Ui.lines(g, c.title, tw, ts));
        int bl = Math.min(6, Ui.lines(g, c.text, tw, bs));
        float bh = ui.dp(46);
        float[] eh = new float[c.opts.length];
        float optsH = 0;
        for (int k = 0; k < c.opts.length; k++) {
            eh[k] = Math.min(3, Ui.lines(g, c.effects[k], tw - ui.dp(8), es)) * es * 1.3f;
            optsH += bh + ui.dp(4) + eh[k] + ui.dp(10);
        }
        float ph = m + ui.dp(16) + tl * ts * 1.25f + ui.dp(6) + bl * bs * 1.3f + ui.dp(14) + optsH + m;
        float x = (W - pw) / 2, y = Math.max(ui.dp(12), (H - ph) / 2);
        ui.panel(x, y, pw, ph);
        g.color(Ui.ACCENT);
        g.fillRoundRect(x, y, ui.dp(5), ph, ui.dp(2));
        float yy = y + m + ui.dp(4);
        g.color(0xFFFF9A8A);
        g.text("DECISION · DAY " + w.day(), x + m, yy + ui.dp(4), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
        yy += ui.dp(12);
        yy += ui.wrap(c.title, x + m, yy + ts, tw, ts, Ui.TEXT, 2) + ui.dp(6);
        yy += ui.wrap(c.text, x + m, yy + bs, tw, bs, 0xFFD8E0EA, 6) + ui.dp(14);
        for (int k = 0; k < c.opts.length; k++) {
            ui.bigButton("dec:" + k, x + m, yy, tw, bh, c.opts[k], k == 0 ? 0xE0B03028 : k == c.opts.length - 1 ? 0xE0404850 : 0xE0305878);
            yy += bh + ui.dp(4);
            ui.wrap(c.effects[k], x + m + ui.dp(4), yy + es, tw - ui.dp(8), es, Ui.DIM, 3);
            yy += eh[k] + ui.dp(10);
        }
        modal(y, y + ph);
    }

    /** The scorecard: lives, ground, trust, days, what you have, the objectives and their deadlines, your decisions. */
    private void scorecard(Gfx g) {
        Stakes s = w.stakes;
        int W = g.width();
        java.util.List<String> lines = new java.util.ArrayList<String>();
        java.util.List<Integer> cols = new java.util.ArrayList<Integer>();
        lines.add("Lives: " + savedText(s) + " · " + fmt((int) Math.min(Integer.MAX_VALUE, s.lost)) + " lost");
        cols.add(Ui.TEXT);
        lines.add("Towns: " + (s.towns.length - s.fallenNow - s.towns(Stakes.BOMBED)) + " of " + s.towns.length + " held · " + s.fallenNow + " fallen · " + s.retakenCount + " retaken");
        cols.add(s.fallenNow > 0 ? 0xFFFF8A70 : Ui.TEXT);
        lines.add("Trust " + (int) w.gov.trust + "% · Economy " + Math.round(s.economy * 100) + "% · Day " + w.day() + " · " + Stakes.diffName(s.diff));
        cols.add(w.gov.trust < 30 ? 0xFFFF8A70 : Ui.TEXT);
        lines.add(s.resourceLine().replace("  ·", " ·"));
        cols.add(Ui.DIM);
        if (s.mission && (w.roles.goal() == null || w.roles.goal().length() == 0)) {
            lines.add("To win: contain the outbreak after the final wave, or hold until day " + (s.missionDays() + 1) + " with no more than " + s.fallLimit() / 2 + " towns fallen. Lose " + s.fallLimit() + " towns, the capital, or the public's trust, and it's over.");
            cols.add(0xFF8FB8FF);
        }
        if (s.wave < 3) {
            double left = s.waveAt[s.wave] - w.time;
            lines.add("Coming: " + Stakes.WAVE_NAMES[s.wave].toLowerCase() + (left > 0 ? " in about " + Math.max(1, (int) Math.ceil(left / 60)) + " hours" : ""));
            cols.add(Ui.WARN);
        }
        for (Stakes.Goal o : s.goals) {
            double left = o.due - w.time;
            String st = o.state == 1 ? "Done: " : o.state == 2 ? "Failed: " : "Goal: ";
            lines.add(st + o.text + (o.state == 0 ? " (" + (left >= 1440 ? (int) Math.ceil(left / 1440) + " days" : Math.max(1, (int) Math.ceil(left / 60)) + " hours") + " left)" : ""));
            cols.add(o.state == 1 ? Ui.GOOD : o.state == 2 ? 0xFFFF8A70 : Ui.TEXT);
        }
        for (int k = Math.max(0, s.decisions.size() - 4); k < s.decisions.size(); k++) {
            lines.add("You " + s.decisions.get(k).replaceFirst("^Day (\\d+): ", "(day $1) "));
            cols.add(0xFFC8D0DA);
        }
        if (s.veteransLost > 0) {
            lines.add("Veterans lost: " + s.veteransLost + (s.honour.isEmpty() ? "" : ". Last: " + s.honour.get(s.honour.size() - 1)));
            cols.add(0xFFFF8A70);
        }
        float m = ui.dp(14), pw = Math.min(W - ui.dp(24), ui.dp(420)), tw = pw - m * 2, ts = ui.dp(12.5f);
        float h = ui.dp(48) + m;
        int[] nl = new int[lines.size()];
        for (int k = 0; k < lines.size(); k++) {
            nl[k] = Math.min(4, Ui.lines(g, lines.get(k), tw, ts));
            h += nl[k] * ts * 1.3f + ui.dp(5);
        }
        float x = (W - pw) / 2, y = freeT + ui.dp(8);
        h = Math.min(h, freeB - y - ui.dp(8));
        ui.panel(x, y, pw, h);
        ui.block(x, y, pw, h);
        int gr = gradeOf(s.score());
        g.color(Ui.TEXT);
        g.text("Scorecard", x + m, y + ui.dp(28), ui.dp(Ui.L), Gfx.ALIGN_LEFT, true);
        g.color(gradeColor(gr));
        g.text(Stakes.letter(gr) + "  " + s.score() + "/100", x + pw - ui.dp(54), y + ui.dp(28), ui.dp(Ui.L), Gfx.ALIGN_RIGHT, true);
        ui.button("scorecard", x + pw - ui.dp(44), y + ui.dp(8), ui.dp(34), ui.dp(30), "✕", false, 13);
        float yy = y + ui.dp(48);
        g.save();
        g.clip(x, y, pw, h);
        for (int k = 0; k < lines.size(); k++) {
            yy += ui.wrap(lines.get(k), x + m, yy + ts, tw, ts, cols.get(k), 4) + ui.dp(5);
        }
        g.restore();
        modal(y, y + h);
    }

    /** The end with stakes: the cause, the grade, a short report card, and the way to try again or as someone else. */
    private void stakesEnd(Gfx g) {
        Stakes s = w.stakes;
        int W = g.width(), H = g.height();
        float m = ui.dp(16), pw = Math.min(W - ui.dp(24), ui.dp(400)), tw = pw - m * 2;
        int gr = s.grade >= 0 ? s.grade : gradeOf(s.score());
        String endText = w.endText == null ? "" : w.endText;
        java.util.List<String> card = reportCard();
        for (int k = Math.max(0, s.decisions.size() - 3); k < s.decisions.size(); k++) card.add("You " + s.decisions.get(k).replaceFirst("^Day (\\d+): ", "(day $1) "));
        float ts = ui.dp(12), es = ui.dp(13);
        int el = Math.min(4, Ui.lines(g, endText, tw - ui.dp(70), es));
        float ch = 0;
        int[] cl = new int[card.size()];
        for (int k = 0; k < card.size(); k++) {
            cl[k] = Math.min(2, Ui.lines(g, card.get(k), tw, ts));
            ch += cl[k] * ts * 1.3f + ui.dp(4);
        }
        float ph = m + ui.dp(30) + Math.max(ui.dp(64), el * es * 1.3f + ui.dp(8)) + ui.dp(10) + ch + ui.dp(10) + ui.dp(44) * 2 + ui.dp(8) + m;
        float x = (W - pw) / 2, y = Math.max(ui.dp(12), Math.min(H * 0.18f, H - ph - ui.dp(12)));
        ui.panel(x, y, pw, ph);
        g.color(w.won ? Ui.GOOD : Ui.ACCENT);
        g.text(Ui.fit(g, w.endTitle == null ? "It's over" : w.endTitle, tw, ui.dp(20), true), x + m, y + m + ui.dp(18), ui.dp(20), Gfx.ALIGN_LEFT, true);
        float gy = y + m + ui.dp(30);
        // the grade, big, in a circle at the right
        float gcx = x + pw - m - ui.dp(30), gcy = gy + ui.dp(32);
        g.color(MapPainter.alpha(gradeColor(gr), 0.2f));
        g.fillCircle(gcx, gcy, ui.dp(30));
        g.color(gradeColor(gr));
        g.strokeCircle(gcx, gcy, ui.dp(30), ui.dp(2.5f));
        g.text(Stakes.letter(gr), gcx, gcy + ui.dp(12), ui.dp(34), Gfx.ALIGN_CENTER, true);
        g.color(Ui.DIM);
        g.text(s.score() + "/100", gcx, gcy + ui.dp(46), ui.dp(Ui.S), Gfx.ALIGN_CENTER, true);
        ui.wrap(endText, x + m, gy + es, tw - ui.dp(70), es, Ui.TEXT, 4);
        float yy = gy + Math.max(ui.dp(64), el * es * 1.3f + ui.dp(8)) + ui.dp(10);
        g.color(0x30FFFFFF);
        g.fillRect(x + m, yy - ui.dp(6), tw, 1);
        g.color(0xFF8FB8FF);
        g.text("REPORT CARD", x + m, yy + ui.dp(6), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
        yy += ui.dp(10);
        for (int k = 0; k < card.size(); k++) yy += ui.wrap(card.get(k), x + m, yy + ts, tw, ts, k >= 3 ? 0xFFC8D0DA : Ui.TEXT, 2) + ui.dp(4);
        float by = y + ph - m - ui.dp(44) * 2 - ui.dp(8);
        float b2 = (tw - ui.dp(8)) / 2;
        ui.bigButton("retry", x + m, by, b2, ui.dp(44), "Try again", Ui.ACCENT);
        ui.bigButton("otherrole", x + m + b2 + ui.dp(8), by, b2, ui.dp(44), "Another role", 0xE0305878);
        float b3 = (tw - ui.dp(16)) / 3;
        by += ui.dp(52);
        ui.button("report", x + m, by, b3, ui.dp(40), "Report", false, 13);
        ui.button("watch", x + m + b3 + ui.dp(8), by, b3, ui.dp(40), "Keep watching", false, 12);
        ui.button("tomenu", x + m + (b3 + ui.dp(8)) * 2, by, b3, ui.dp(40), "Menu", false, 13);
        bestBadge(g, x + pw / 2, y);
        modal(y, y + ph);
        keepHud(x, y - ui.dp(16), x + pw, y + ph);
    }

    // ------------------------------------------------------------------ survival: the person's HUD

    /** The survival HUD is up (the survivor or the officer, alive, the game going). */
    private boolean survOn() {
        return w != null && w.surv.enabled && w.playerEnt >= 0 && w.playerAlive() && !w.ended;
    }

    private double survNoteSeen = -1;
    /** The top of the survival card and the left edge of its buttons (the radio keeps clear of both). */
    private float survTop = -1, survActX = -1;
    /** The survival card's right edge and foot this frame (-1 without one): the radio keeps beside it if it reaches down. */
    private float survCardR, survCardB = -1;
    /** Where the survival card goes: under the key's and the numbers' buttons, top left, clear of the person in the middle. */
    private float survCardY = -1;

    /** The survival HUD: marks on the map, the card (needs, weapon, the way to safety, companions) and the buttons. */
    private void survivalHud(Gfx g) {
        Survival s = w.surv;
        Ents e = w.e;
        int p = w.playerEnt;
        if (s.noteAt != survNoteSeen) {
            survNoteSeen = s.noteAt;
            if (s.noteAt >= 0 && w.time - s.noteAt < 4 && replay == null && s.note.length() > 0) toast(s.note);
        }
        // on the map: where you hide, who is with you, what you aim at
        if (e.loc[p] == Ents.INSIDE) {
            float x = cam.toScreenX(s.doorPX), y = cam.toScreenY(s.doorPY);
            float pulse = (view.time * 0.7f) % 1f;
            g.color(MapPainter.alpha(0xFFFFE08A, 0.9f * (1 - pulse)));
            g.strokeCircle(x, y, ui.dp(11 + pulse * 18), ui.dp(2));
            g.color(0xC0101418);
            g.fillCircle(x, y, ui.dp(10));
            Icons.draw(g, "town", x, y, ui.dp(13), 0xFFFFE08A);
            view.label(g, s.barricaded() ? "Hiding, barricaded" : "Hiding", x, y - ui.dp(20), 11, 0xFFFFF0C0, Gfx.ALIGN_CENTER, true);
        }
        for (int k = 0; k < s.compN; k++) {
            int c = s.comp[k];
            if (e.loc[c] != Ents.FREE) continue;
            float x = cam.toScreenX(e.x[c]), y = cam.toScreenY(e.y[c]);
            g.color(s.order[k] == Survival.C_STAY ? 0xE0E0C060 : 0xE070E090);
            g.strokeCircle(x, y, ui.dp(7), ui.dp(1.6f));
        }
        int t = s.manual ? s.target() : -1;
        if (t >= 0) {
            float x = cam.toScreenX(e.x[t]), y = cam.toScreenY(e.y[t]), r = ui.dp(9);
            g.color(0xF0FF5040);
            g.strokeCircle(x, y, r, ui.dp(1.8f));
            g.line(x - r * 1.6f, y, x - r * 0.5f, y, ui.dp(1.8f));
            g.line(x + r * 0.5f, y, x + r * 1.6f, y, ui.dp(1.8f));
            g.line(x, y - r * 1.6f, x, y - r * 0.5f, ui.dp(1.8f));
            g.line(x, y + r * 0.5f, x, y + r * 1.6f, ui.dp(1.8f));
        }
        survivalCard(g);
        survivalButtons(g);
    }

    /** One need as a thin bar with its name; flashes when low. */
    private void needBar(Gfx g, String name, float v, int col, float x, float y, float wdt) {
        float lw = ui.dp(38), bh = ui.dp(6), ts = ui.dp(10.5f);
        boolean low = v < 0.2f;
        g.color(low && ((int) (view.time * 3)) % 2 == 0 ? 0xFFFF8070 : Ui.DIM);
        g.text(name, x, y + ts * 0.36f, ts, Gfx.ALIGN_LEFT, false);
        float bx = x + lw, bw = wdt - lw;
        g.color(0x40FFFFFF);
        g.fillRoundRect(bx, y - bh / 2, bw, bh, bh / 2);
        g.color(col);
        g.fillRoundRect(bx, y - bh / 2, Math.max(bh, bw * Math.max(0, Math.min(1, v))), bh, bh / 2);
    }

    private void survivalCard(Gfx g) {
        Survival s = w.surv;
        Ents e = w.e;
        int p = w.playerEnt;
        float m = ui.dp(8);
        float cw = Math.min(ui.dp(178), (freeR - freeL) * 0.5f);
        java.util.List<String> lines = new java.util.ArrayList<String>();
        java.util.List<Integer> cols = new java.util.ArrayList<Integer>();
        // the weapon in hand and the one for close up
        String wp = s.gun >= 0 ? Survival.W_NAMES[s.gun] + " " + s.rounds(s.gun) : "No gun";
        if (s.melee != Survival.W_HANDS) wp += " · " + Survival.W_NAMES[s.melee];
        lines.add(wp + (s.manual ? " · aim" : w.strat.playerFire ? "" : " · hold"));
        cols.add(Ui.TEXT);
        // where you are
        byte l = e.loc[p];
        if ((e.flags[p] & Ents.F_INFECTED) != 0) {
            lines.add("Bitten: it's in you");
            cols.add(0xFFFF7A6A);
        }
        if (l == Ents.INSIDE) {
            // a reinforced barricade is stronger than a whole one: as many times as strong, not over 100%
            float ds = s.doorStrength();
            String st = !s.barricaded() ? "Door open" : ds > 1.05f ? "Barricaded \u00d7" + Math.round(ds * 10) / 10f : "Barricaded " + Math.round(ds * 100) + "%";
            lines.add("Inside · " + st + (s.resting ? " · resting" : ""));
            cols.add(s.deadInside > 0 ? 0xFFFF7A6A : 0xFFFFE08A);
        } else if (l == Ents.ABOARD && s.car >= 0) {
            int v = s.car;
            boolean mob = w.veh.mobbed(v) || w.sp.zombiesNear(e, w.veh.x[v], w.veh.y[v], 26, 7) >= 5;
            lines.add((mob ? "Mobbed! " : "Car · ") + "fuel " + Math.round(w.veh.fuel[v] * 100) + "% · body " + Math.round(w.veh.hp[v] * 100 / w.veh.type(v).hp) + "%");
            cols.add(mob || w.veh.fuel[v] < 0.1f ? 0xFFFF7A6A : 0xFF9EC4FF);
        }
        // the way to safety
        String safe = null;
        if (s.safeKind >= 0) {
            String[] names = {"Army base", "Evacuation", "Settlement", "Boats"};
            float km = s.safeD / 16f * 0.004f * 16f / 16f * 4f;
            km = s.safeD * 0.25f / 1000f;
            safe = names[s.safeKind] + " " + (km >= 10 ? "" + Math.round(km) : String.format("%.1f", km)) + " km " + compassShort(s.safeX - w.playerX(), s.safeY - w.playerY());
        }
        if (s.compN > 0) {
            int stay = 0;
            for (int k = 0; k < s.compN; k++) if (s.order[k] == Survival.C_STAY) stay++;
            lines.add(s.compN + (s.compN == 1 ? " with you" : " with you") + (stay > 0 ? " (" + stay + " staying)" : ""));
            cols.add(0xFF8EE0A0);
        }
        int bars = s.needsOn ? 5 : 2;
        float bh = ui.dp(12), lh = ui.dp(15), pad = ui.dp(7);
        float ch = pad * 2 + bars * bh + lines.size() * lh + (safe != null ? lh + ui.dp(2) : 0) + ui.dp(2);
        float x = freeL + m, y = survCardY >= 0 ? survCardY : freeT + m;
        // the radio goes above the stick
        survTop = stickOn() ? joyCY - ui.dp(54) - ui.dp(10) : -1;
        g.color(0xD0101820);
        g.fillRoundRect(x, y, cw, ch, ui.dp(10));
        ui.block(x, y, cw, ch);
        keepHud(x, y, x + cw, y + ch);
        survCardR = x + cw;
        survCardB = y + ch;
        float yy = y + pad + bh / 2;
        float iw = cw - pad * 2;
        needBar(g, "Health", e.hp[p] / Math.max(1, e.maxHp[p]), 0xFFE05A50, x + pad, yy, iw);
        yy += bh;
        needBar(g, s.sprinting ? "Sprint" : "Breath", s.stamina, 0xFFE8C850, x + pad, yy, iw);
        yy += bh;
        if (s.needsOn) {
            needBar(g, "Food", s.food, 0xFF7CC860, x + pad, yy, iw);
            yy += bh;
            needBar(g, "Water", s.water, 0xFF58A8E8, x + pad, yy, iw);
            yy += bh;
            needBar(g, "Rest", s.rest, 0xFFB090E8, x + pad, yy, iw);
            yy += bh;
        }
        float ts = ui.dp(11.5f);
        yy += ui.dp(2) - bh / 2;
        for (int k = 0; k < lines.size(); k++) {
            g.color(cols.get(k));
            g.text(Ui.fit(g, lines.get(k), iw, ts, k == 0), x + pad, yy + lh * 0.75f, ts, Gfx.ALIGN_LEFT, k == 0);
            yy += lh;
        }
        if (safe != null) {
            // an arrow towards the nearest safe place
            float dx = s.safeX - w.playerX(), dy = s.safeY - w.playerY(), d = (float) Math.sqrt(dx * dx + dy * dy) + 0.01f;
            float ax = x + pad + ui.dp(6), ay = yy + lh * 0.55f, r = ui.dp(6);
            g.color(0xFF8EE0A0);
            float ux = dx / d, uy = dy / d;
            g.line(ax - ux * r, ay - uy * r, ax + ux * r, ay + uy * r, ui.dp(2));
            g.line(ax + ux * r, ay + uy * r, ax + ux * r * 0.2f - uy * r * 0.6f, ay + uy * r * 0.2f + ux * r * 0.6f, ui.dp(2));
            g.line(ax + ux * r, ay + uy * r, ax + ux * r * 0.2f + uy * r * 0.6f, ay + uy * r * 0.2f - ux * r * 0.6f, ui.dp(2));
            g.text(Ui.fit(g, safe, iw - ui.dp(18), ts, true), x + pad + ui.dp(16), yy + lh * 0.75f, ts, Gfx.ALIGN_LEFT, true);
        }
    }

    private static String compassShort(float dx, float dy) {
        String[] names = {"E", "SE", "S", "SW", "W", "NW", "N", "NE"};
        double a = Math.atan2(dy, dx);
        int k = (int) Math.round(a / (Math.PI / 4));
        return names[((k % 8) + 8) % 8];
    }

    /** The buttons for what the person can do now, down the right: in a building, in a car, on the street. */
    private void survivalButtons(Gfx g) {
        survActX = -1;
        if (replay != null) return;
        Survival s = w.surv;
        Ents e = w.e;
        int p = w.playerEnt;
        java.util.List<String[]> acts = new java.util.ArrayList<String[]>();
        byte l = e.loc[p];
        if (l == Ents.INSIDE) {
            if (s.can(Survival.SEARCH)) acts.add(new String[]{"sv:search", "Search", "E0346048"});
            if (s.can(Survival.BARRICADE)) acts.add(new String[]{"sv:barricade", s.barricaded() ? "Reinforce" : "Barricade", "E0705028"});
            if (s.can(Survival.REST) || s.resting) acts.add(new String[]{"sv:rest", s.resting ? "Get up" : "Rest", "E0403C68"});
            acts.add(new String[]{"sv:leave", "Leave", "E0304860"});
        } else if (l == Ents.ABOARD) {
            acts.add(new String[]{"sv:car", "Get out", "E0304860"});
        } else {
            if (s.can(Survival.PICKUP)) acts.add(new String[]{"sv:pickup", "Take gun", "E0346048"});
            if (s.can(Survival.RECRUIT)) acts.add(new String[]{"sv:recruit", "Recruit", "E0346048"});
            if (s.can(Survival.CAR)) acts.add(new String[]{"sv:car", "Get in", "E0304860"});
            if (s.can(Survival.ENTER)) acts.add(new String[]{"sv:enter", "Go in", "E0304860"});
            if (s.manual) acts.add(new String[]{"sv:shoot", s.target() >= 0 ? "Fire" : "Tap target", s.target() >= 0 ? "E0A02820" : "E0503A3A"});
            if (s.melee != Survival.W_HANDS) acts.add(new String[]{"sv:swing", Survival.W_NAMES[s.melee], "E0705028"});
            acts.add(new String[]{"sv:shove", "Shove", "E0604848"});
        }
        float m = ui.dp(8), bw = ui.dp(84), bh = ui.dp(40), gap = ui.dp(7);
        float x = freeR - m - bw, y = freeB - m - bh;
        survActX = x;
        for (String[] a : acts) {
            boolean down = a[0].equals(ui.pressed);
            int col = (int) Long.parseLong(a[2], 16);
            g.color(down ? MapPainter.shade(col, 0.75f) : col);
            g.fillRoundRect(x, y, bw, bh, ui.dp(10));
            g.color(0x30FFFFFF);
            g.fillRoundRect(x + ui.dp(8), y + ui.dp(1), bw - ui.dp(16), ui.dp(1.5f), ui.dp(1));
            g.color(0xFFFFFFFF);
            float ts = ui.dp(13.5f);
            g.text(Ui.fit(g, a[1], bw - ui.dp(8), ts, true), x + bw / 2, y + bh / 2 + ts * 0.36f, ts, Gfx.ALIGN_CENTER, true);
            ui.area(a[0], x, y, bw, bh);
            y -= bh + gap;
        }
        keepHud(x, y + bh, x + bw, freeB - m);
    }

    /** A survival button: carried out through Actions (recorded); a word when it can't be done. */
    private void survButton(String id) {
        Survival s = w.surv;
        String k = id.substring(3);
        boolean ok = true;
        switch (k) {
            case "enter": ok = Actions.survival(w, Survival.ENTER); break;
            case "leave": ok = Actions.survival(w, Survival.LEAVE); break;
            case "barricade": ok = Actions.survival(w, Survival.BARRICADE); break;
            case "search": Actions.survival(w, Survival.SEARCH); break;
            case "rest": ok = Actions.survival(w, Survival.REST, s.resting ? 0 : 1, 0); break;
            case "car": ok = Actions.survival(w, Survival.CAR); break;
            case "recruit": ok = Actions.survival(w, Survival.RECRUIT); break;
            case "pickup": ok = Actions.survival(w, Survival.PICKUP); break;
            case "shove": Actions.survival(w, Survival.MELEE, 0, 0); break;
            case "swing": Actions.survival(w, Survival.MELEE, 1, 0); break;
            case "shoot":
                if (s.target() < 0) {
                    toast("Tap a zombie to aim at it");
                    return;
                }
                ok = Actions.survival(w, Survival.SHOOT);
                if (!ok) toast("Out of rounds: change weapon in the Kit");
                return;
            default:
                if (k.startsWith("use:")) ok = Actions.survival(w, Survival.USE, Integer.parseInt(k.substring(4)), 0);
                else if (k.startsWith("eq:")) ok = Actions.survival(w, Survival.EQUIP, Integer.parseInt(k.substring(3)), 0);
                else if (k.startsWith("co:")) ok = Actions.survival(w, Survival.ORDER, Integer.parseInt(k.substring(3)), -1);
                if (!ok && k.startsWith("use:")) toast("You don't need that now");
                return;
        }
        if (!ok && k.equals("car")) toast("No car to get into here");
    }

    /** The Kit: what you carry (use it), your weapons (take one in hand) and orders for those with you. */
    private String[][] kitPalette() {
        Survival s = w.surv;
        java.util.List<String[]> rows = new java.util.ArrayList<String[]>();
        if (s.needsOn || s.items[Survival.I_MEDS] > 0) {
            java.util.List<String> r = new java.util.ArrayList<String>();
            String[] verbs = {"Eat", "Drink", "Medkit", "", "Fuel"};
            for (int it : new int[]{Survival.I_FOOD, Survival.I_WATER, Survival.I_MEDS, Survival.I_FUEL}) {
                if (!s.needsOn && it != Survival.I_MEDS && it != Survival.I_FUEL) continue;
                r.add((s.items[it] > 0 ? "sv:use:" : "x:use:") + it);
                r.add(verbs[it] + " " + s.items[it]);
            }
            rows.add(r.toArray(new String[0]));
        }
        java.util.List<String> wr = new java.util.ArrayList<String>();
        for (int k = Survival.W_PISTOL; k < Survival.NW; k++)
            if (s.owns(k)) {
                wr.add("sv:eq:" + k);
                wr.add(Survival.W_NAMES[k] + " " + s.rounds(k));
            }
        for (int k = Survival.W_HANDS; k < Survival.W_PISTOL; k++)
            if (s.owns(k) && (k != Survival.W_HANDS || s.owned != (1 << Survival.W_HANDS))) {
                wr.add("sv:eq:" + k);
                wr.add(k == Survival.W_HANDS ? "Hands" : Survival.W_NAMES[k]);
            }
        if (!wr.isEmpty()) rows.add(wr.toArray(new String[0]));
        if (s.compN > 0) rows.add(new String[]{"sv:co:0", "Follow me", "sv:co:1", "Stay here", "sv:co:2", "Carry"});
        return rows.toArray(new String[0][]);
    }

    private String kitCaption() {
        Survival s = w.surv;
        String c = "Carrying " + s.carried() + " of " + s.capacity();
        if (s.items[Survival.I_TOOLS] > 0) c += " · tools " + s.items[Survival.I_TOOLS];
        if (s.compN > 0) c += " · " + s.compN + " with you";
        return c + ". Tap to use or take in hand";
    }

    // ------------------------------------------------------------------ survivor stick

    private void joystick(Gfx g) {
        float r = ui.dp(54);
        float cx = freeL + ui.dp(24) + r, cy = freeB - ui.dp(24) - r;
        joyCX = cx;
        joyCY = cy;
        g.color(0x50000000);
        g.fillCircle(cx, cy, r);
        g.color(0x80FFFFFF);
        g.strokeCircle(cx, cy, r, 2);
        float kx = cx + w.strat.playerJoyX * r, ky = cy + w.strat.playerJoyY * r;
        g.color(0xB0FFFFFF);
        g.fillCircle(kx, ky, r * 0.4f);
        ui.block(cx - r, cy - r, r * 2, r * 2);
    }

    // ------------------------------------------------------------------ pause and other screens

    private void pause(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xC0000000);
        g.fillRect(0, 0, W, H);
        ui.block(0, 0, W, H);
        boolean land = W > H * 1.15f;
        float pw = Math.min(W - ui.dp(32), ui.dp(land ? 560 : 380));
        float bh = ui.dp(44), gap = ui.dp(8);
        // the everyday ones; the rest behind More
        String[][] items = pauseMore
                ? new String[][]{{"radio", "Messages"}, {"timelapse", "Timelapse"}, {"savereplay", "Save replay"}, {"sharecode", "Share challenge"},
                        {"players", "Players"}, {"shot", "Screenshot"}, {"hideui", "Hide buttons"}, {"help", "Help"}, {"pmore", "Less"}}
                : new String[][]{{"report", "Report"}, {"save", "Save"}, {"loadp", "Load"}, {"settings", "Settings"}, {"pmore", "More..."}, {"tomenu", "Quit to menu"}};
        if (pauseMore && w.roles.role == Roles.GOD && replay == null) {
            // God changes the rules as the game goes (each change recorded)
            String[][] more = new String[items.length + 1][];
            more[0] = new String[]{"rules", w.rules.isDefault() ? "Rules" : "Rules (changed)"};
            System.arraycopy(items, 0, more, 1, items.length);
            items = more;
        }
        // the campaign: how it stands, and the days
        boolean goal = goalShown();
        // sideways: four across, so every button is on the screen (three left the last row under the edge)
        int cols = land ? 4 : 2;
        if (land) pw = Math.min(W - ui.dp(32), ui.dp(680));
        int rows = (items.length + cols - 1) / cols;
        float iw = pw - ui.dp(28);
        float ts = ui.dp(12.5f);
        int gl = goal ? Math.min(3, Ui.lines(g, goalText(), iw - ui.dp(20), ts)) : 0;
        float goalH = goal ? ui.dp(44) + gl * ts * 1.3f + ui.dp(10) : 0;
        float resumeH = ui.dp(52);
        float ph = ui.dp(66) + goalH + resumeH + ui.dp(4) + gap + rows * (bh + gap) + ui.dp(8);
        if (ph > H - ui.dp(16)) {
            // a short screen: lower buttons (down to 36 dp, Resume to 42) rather than any cut off
            resumeH = ui.dp(42);
            float fixed = ui.dp(66) + goalH + resumeH + ui.dp(4) + gap + ui.dp(8);
            bh = Math.max(ui.dp(36), Math.min(bh, (H - ui.dp(16) - fixed) / rows - gap));
            ph = Math.min(fixed + rows * (bh + gap), H - ui.dp(16));
        }
        float x = (W - pw) / 2, y = (H - ph) / 2;
        ui.panel(x, y, pw, ph);
        modal(y, y + ph);
        g.color(Ui.TEXT);
        g.text("Paused", x + pw / 2, y + ui.dp(30), ui.dp(Ui.XL), Gfx.ALIGN_CENTER, true);
        g.color(Ui.DIM);
        String line = w.r.name + (w.scenario != null && !goal ? ", " + w.scenario.name : "") + ". " + w.roles.label() + ". " + w.clock();
        if (g.textWidth(line, ui.dp(Ui.S + 0.5f), false) > pw - ui.dp(24)) line = w.roles.label() + ". " + w.clock();
        g.text(Ui.fit(g, line, pw - ui.dp(24), ui.dp(Ui.S + 0.5f), false), x + pw / 2, y + ui.dp(52), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_CENTER, false);
        float yy = y + ui.dp(66), ix = x + ui.dp(14);
        if (goal) {
            float bx = ix, bw = iw, gh = goalH - ui.dp(10);
            g.color(0xFF141A22);
            g.fillRoundRect(bx, yy, bw, gh, ui.dp(8));
            String days = goalDays();
            float dw = days.length() > 0 ? g.textWidth(days, ui.dp(Ui.S + 0.5f), true) + ui.dp(12) : 0;
            g.color(Ui.ACCENT);
            g.text(Ui.fit(g, w.scenario.name.toUpperCase(), bw - ui.dp(20) - dw, ui.dp(Ui.S + 0.5f), true), bx + ui.dp(10), yy + ui.dp(18), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, true);
            if (dw > 0) {
                g.color(Ui.DIM);
                g.text(days, bx + bw - ui.dp(10), yy + ui.dp(18), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_RIGHT, true);
            }
            float p = Math.max(0, Math.min(1, w.roles.progress)), barW = bw - ui.dp(20), barH = ui.dp(6);
            g.color(0xFF2A333F);
            g.fillRoundRect(bx + ui.dp(10), yy + ui.dp(27), barW, barH, barH / 2);
            g.color(w.ended ? (w.won ? Ui.GOOD : Ui.ACCENT) : 0xFF5A9CFF);
            if (p > 0) g.fillRoundRect(bx + ui.dp(10), yy + ui.dp(27), Math.max(barH, barW * p), barH, barH / 2);
            ui.wrap(goalText(), bx + ui.dp(10), yy + ui.dp(48), barW, ts, Ui.TEXT, 3);
            yy += goalH;
        }
        // the main thing: carry on
        ui.bigButton("resume", ix, yy, iw, resumeH, "Resume", Ui.ON);
        yy += resumeH + gap + ui.dp(4);
        float cw = (iw - gap * (cols - 1)) / cols;
        for (int k = 0; k < items.length; k++) {
            boolean quit = items[k][0].equals("tomenu");
            // the last one alone on its line takes the whole line (no hole beside it)
            float bw = k == items.length - 1 && k % cols == 0 ? iw : cw;
            ui.button(items[k][0], ix + (k % cols) * (cw + gap), yy + (k / cols) * (bh + gap), bw, bh, items[k][1], false, 14);
            if (quit) {
                g.color(0x60E0453A);
                g.fillRect(ix + (k % cols) * (cw + gap) + ui.dp(6), yy + (k / cols) * (bh + gap) + bh - ui.dp(2), bw - ui.dp(12), ui.dp(2));
            }
        }
    }

    private void settingsScreen(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(16);
        Settings s = settings;
        // sections of rows: switches for on/off, a value button for the rest
        String[][] all = {
                {"#", "Quick setup"},
                {"set:search", "Find a setting", setQ.length() == 0 ? "Search" : "\u201C" + setQ + "\u201D"},
                {"set:presets", "Presets", "Choose"},
                {"#", "Easy to see"},
                {"set:ui", "Text and button size", Settings.SIZE_NAMES[s.uiSize]},
                {"set:motion", "Reduce motion", "?" + s.reduceMotion},
                {"set:cb", "Colour-blind colours", "?" + s.colourBlind},
                {"set:captions", "Captions for sounds", "?" + s.captions},
                {"#", "Sound"},
                {"set:sound", "Sound effects", s.sound + "%"},
                {"set:music", "Music", s.music + "%"},
                {"set:vibrate", "Vibration", "?" + s.vibrate},
                {"set:mono", "Mono sound", "?" + s.mono},
                {"#", "The map"},
                {"set:mapstyle", "Map style", Settings.MAP_STYLE_NAMES[s.mapStyle]},
                {"set:lean3d", "3D buildings", "?" + s.lean3d},
                {"set:realistic", "Textured ground", "?" + s.realistic},
                {"set:blood", "Blood", "?" + s.blood},
                {"set:health", "Health bars", "?" + s.healthBars},
                {"set:names", "Place names", "?" + s.names},
                {"set:unitnames", "Unit names", "?" + s.unitNames},
                {"set:shake", "Screen shake", "?" + s.shake},
                {"set:effects", "Effects", Settings.EFFECT_NAMES[s.effects]},
                {"#", "On the screen"},
                {"set:radio", "Radio messages", "?" + s.radio},
                {"set:popups", "Pop-ups while playing", Settings.POPUP_NAMES[s.popups]},
                {"set:autoslow", "Slow down when big things happen", Settings.AUTOSLOW_NAMES[s.autoSlow]},
                {"set:minimap", "Minimap", "?" + s.minimap},
                {"set:fps", "Frame rate", Settings.FPS_NAMES[s.fpsCap == 30 ? 0 : 1]},
                {"set:autodetail", "Lower detail on slow phones", "?" + s.autoDetail},
                {"set:debug", "Show frame rate", "?" + s.debug},
                {"#", "Help"},
                {"tut:restart", "The tutorial", "Play it"},
                {"set:tips", "First-time tips", "?" + s.tips},
                {"#", "Performance"},
                {"set:max", "People shown up close", WorldView.fmt(s.maxIndividuals)},
                {"set:threads", "CPU cores", s.threads == 0 ? "Auto (" + s.simThreads() + ")" : "" + s.threads},
                {"set:gpu", "Renderer (next start)", s.gpu ? "GPU (test)" : "Canvas"},
                {"#", "Mods (advanced)"},
                {"mod:import", "Import a content.ini", "Import"},
                {"mod:share", "Share the content.ini in use", "Share"},
                {"mod:builtin", "Content in use", customContent ? "Yours (reset)" : "Built-in"},
                {"#", "Real places"},
                {"map:import", "Import map file… (.zcm, " + RealMap.list().size() + " on this phone)", "Import"}};
        // a search keeps the rows whose names have the words in them (and their section headings)
        String[][] rows = all;
        if (setQ.length() > 0) {
            java.util.ArrayList<String[]> keep = new java.util.ArrayList<String[]>();
            String q = setQ.toLowerCase();
            String[] head = null;
            for (int k = 0; k < all.length; k++) {
                String[] r = all[k];
                if (r[0].equals("#")) head = r;
                else if (k < 3 || r[1].toLowerCase().contains(q)) {
                    if (head != null) keep.add(head);
                    head = null;
                    keep.add(r);
                }
            }
            rows = keep.toArray(new String[0][]);
        }
        boolean land = W > H * 1.15f;
        float colW = land ? (W - m * 3) / 2 : W - m * 2;
        float top = ui.dp(60), rh = ui.dp(46), sh = ui.dp(34);
        g.save();
        g.clip(0, ui.dp(54), W, H - ui.dp(54));
        ui.clipHits(0, ui.dp(54), W, H - ui.dp(54));
        float y = top - scroll, x = m;
        int col = 0;
        float colTop = y, leftEnd = 0;
        // sideways: two columns, split at the section heading that makes them most nearly the same height
        int split = -1;
        if (land) {
            float all2 = 0;
            for (String[] r : rows) all2 += r[0].equals("#") ? ui.dp(8) + sh : rh;
            float left = 0, bestDiff = Float.MAX_VALUE;
            for (int k = 0; k < rows.length; k++) {
                if (k > 0 && rows[k][0].equals("#")) {
                    float diff = Math.max(left, all2 - left);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        split = k;
                    }
                }
                left += rows[k][0].equals("#") ? ui.dp(8) + sh : rh;
            }
        }
        for (int k = 0; k < rows.length; k++) {
            String[] r = rows[k];
            if (land && col == 0 && k == split) {
                col = 1;
                x = m * 2 + colW;
                leftEnd = y;
                y = colTop;
            }
            if (r[0].equals("#")) {
                y += ui.dp(8);
                g.color(Ui.ACCENT);
                g.text(r[1].toUpperCase(), x, y + sh - ui.dp(10), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, true);
                y += sh;
                continue;
            }
            if (y + rh < ui.dp(54) || y > H) {
                // off the screen: nothing drawn, nothing to tap
                y += rh;
                continue;
            }
            g.color(0xFF18202A);
            g.fillRoundRect(x, y, colW, rh - ui.dp(4), ui.dp(8));
            g.color(Ui.TEXT);
            g.text(Ui.fit(g, r[1], colW - ui.dp(150), ui.dp(Ui.L - 1), false), x + ui.dp(12), y + (rh - ui.dp(4)) / 2 + ui.dp(5), ui.dp(Ui.L - 1), Gfx.ALIGN_LEFT, false);
            if (r[2].startsWith("?")) ui.toggle(r[0], x, y, colW - ui.dp(10), rh - ui.dp(4), r[2].equals("?true"));
            else if (r[0].equals("set:search")) ui.button(r[0], x + colW - ui.dp(136), y + ui.dp(5), ui.dp(128), rh - ui.dp(14), r[2], setQ.length() > 0, 13);
            else if (r[0].startsWith("set:")) ui.dropdown(r[0], x + colW - ui.dp(136), y + ui.dp(5), ui.dp(128), rh - ui.dp(14), r[2]);
            else ui.button(r[0], x + colW - ui.dp(128), y + ui.dp(5), ui.dp(120), rh - ui.dp(14), r[2], false, 13);
            y += rh;
        }
        y = Math.max(y, leftEnd) + ui.dp(6);
        float ny = ui.wrap("More people up close looks better but is slower on old phones.", m, y + ui.dp(16), W - m * 2, ui.dp(12), Ui.DIM, 3);
        if (dir.modMsg != null) ny += ui.dp(8) + ui.wrap(dir.modMsg, m, y + ny + ui.dp(30), W - m * 2, ui.dp(12.5f), dir.modOk ? Ui.GOOD : 0xFFFF8A70, 8);
        g.restore();
        ui.unclipHits();
        maxScroll = Math.max(0, y + ny + ui.dp(30) + scroll - H);
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, ui.dp(54));
        ui.button("back", m, ui.dp(10), ui.dp(70), ui.dp(36), "Back", false, 13);
        ui.title("Settings", m + ui.dp(84), ui.dp(35));
    }

    // ------------------------------------------------------------------ pass-and-play

    private static final int[] SHARED_ROLES = {Roles.PRESIDENT, Roles.MILITARY, Roles.INCIDENT, Roles.PRECINCT, Roles.SQUAD};
    private int handTo;

    /** Who plays what: the players sharing this game, and adding one. */
    private void players(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(16), y = ui.dp(70), bw = W - m * 2;
        ui.block(0, 0, W, H);
        ui.button("back", m, ui.dp(14), ui.dp(70), ui.dp(34), "Back", false, 13);
        ui.title("Players", m + ui.dp(84), ui.dp(38));
        Roles ro = w.roles;
        for (int k = 0; k < ro.players; k++) {
            boolean now = k == ro.current;
            ui.card("pl:" + k, m, y, bw, ui.dp(60), "Player " + (k + 1) + (now ? " (playing now)" : ""), ro.labelOf(k), now);
            y += ui.dp(64);
        }
        y += ui.dp(8);
        if (ro.players < Roles.MAX_PLAYERS) {
            ui.wrap("Pass the phone round: each player takes a role and plays their part while the others wait. Add a player in a role; their city, station or squad is the one nearest the middle of the screen.",
                    m, y + ui.dp(4), bw, ui.dp(12), Ui.DIM, 4);
            y += ui.dp(66);
            float cw = (bw - ui.dp(8)) / 2;
            for (int i = 0; i < SHARED_ROLES.length; i++) {
                ui.button("addpl:" + SHARED_ROLES[i], m + (i % 2) * (cw + ui.dp(8)), y + (i / 2) * ui.dp(48), cw, ui.dp(40), "+ " + Roles.NAMES[SHARED_ROLES[i]], false, 12);
            }
        }
    }

    /** The hand-over: the screen goes dark so the next player can take the phone. */
    private void handoff(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, H);
        g.color(Ui.TEXT);
        g.text("Pass to Player " + (handTo + 1), W / 2f, H * 0.38f, ui.dp(26), Gfx.ALIGN_CENTER, true);
        g.color(Ui.DIM);
        g.text(w.roles.labelOf(handTo), W / 2f, H * 0.38f + ui.dp(32), ui.dp(14), Gfx.ALIGN_CENTER, false);
        float bw = Math.min(W - ui.dp(48), ui.dp(300));
        ui.bigButton("takeover", (W - bw) / 2, H * 0.55f, bw, ui.dp(54), "I'm Player " + (handTo + 1) + ": go", Ui.ON);
        ui.button("pl:back", (W - bw) / 2, H * 0.55f + ui.dp(66), bw, ui.dp(40), "Not yet", false);
    }

    // the text screen's layout, worked out once per text and width: each drawn line, its height down the page, and
    // whether it is a heading (wrapping and measuring hundreds of lines every frame is what made it slow)
    private String[] tsSrc;
    private float tsW = -1;
    private String[] tsLine = new String[0];
    private float[] tsY = new float[0];
    private boolean[] tsHead = new boolean[0];
    private float tsEnd;

    private void textLayout(Gfx g, String[] lines, float wdt) {
        if (lines == tsSrc && wdt == tsW) return;
        java.util.ArrayList<String> ls = new java.util.ArrayList<String>();
        java.util.ArrayList<Float> ys = new java.util.ArrayList<Float>();
        java.util.ArrayList<Boolean> hs = new java.util.ArrayList<Boolean>();
        float y = 0, ts = ui.dp(13), lh = ts * 1.3f;
        for (String l : lines) {
            boolean head = l.equals(l.toUpperCase()) || l.matches("^\\d+\\.\\d+.*");
            if (head) {
                y += ui.dp(10);
                ls.add(l);
                ys.add(y);
                hs.add(true);
                y += ui.dp(10);
            } else {
                String[] wr = Ui.wrapped(g, l, wdt, ts).lines;
                for (int i = 0; i < wr.length; i++) {
                    ls.add(wr[i]);
                    ys.add(y + ui.dp(8) + i * lh);
                    hs.add(false);
                }
                y += (l.length() == 0 ? 0 : wr.length * lh) + ui.dp(6);
            }
            y += ui.dp(8);
        }
        int n = ls.size();
        tsLine = ls.toArray(new String[n]);
        tsY = new float[n];
        tsHead = new boolean[n];
        for (int i = 0; i < n; i++) {
            tsY[i] = ys.get(i);
            tsHead[i] = hs.get(i);
        }
        tsEnd = y;
        tsSrc = lines;
        tsW = wdt;
    }

    private void textScreen(Gfx g, String title, String[] lines) {
        int W = g.width(), H = g.height();
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(16);
        textLayout(g, lines, W - m * 2);
        g.save();
        ui.clipHits(0, ui.dp(54), W, H - ui.dp(54));
        g.clip(0, ui.dp(54), W, H - ui.dp(54));
        float y0 = ui.dp(76) - scroll, ts = ui.dp(13), hs = ui.dp(14);
        // only the lines on the screen are drawn
        for (int i = 0; i < tsLine.length; i++) {
            float y = y0 + tsY[i];
            if (y < ui.dp(40)) continue;
            if (y > H + ts) break;
            if (tsHead[i]) {
                g.color(Ui.ACCENT);
                g.text(tsLine[i], m, y, hs, Gfx.ALIGN_LEFT, true);
            } else {
                g.color(Ui.TEXT);
                g.text(tsLine[i], m, y, ts, Gfx.ALIGN_LEFT, false);
            }
        }
        g.restore();
        ui.unclipHits();
        maxScroll = Math.max(0, ui.dp(76) + tsEnd - H + ui.dp(30));
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, ui.dp(54));
        ui.button("back", m, ui.dp(10), ui.dp(70), ui.dp(34), "Back", false, 13);
        ui.title(title, m + ui.dp(84), ui.dp(34));
    }

    float maxScroll;

    private void radio(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, H);
        float m = ui.dp(12);
        ui.clipHits(0, ui.dp(54), W, H - ui.dp(54));
        g.save();
        g.clip(0, ui.dp(54), W, H - ui.dp(54));
        float y = ui.dp(60) - scroll;
        float ts = ui.dp(Ui.M), tw = W - m * 2 - ui.dp(12);
        List<News.Item> log = w.news.log;
        for (int i = log.size() - 1; i >= 0; i--) {
            News.Item it = log.get(i);
            // each message whole, wrapped over as many lines as it needs (up to four)
            int nl = Math.min(4, Ui.lines(g, Names.readable(it.text), tw, ts));
            float rh = ui.dp(30) + nl * ts * 1.3f + ui.dp(6);
            if (y > -rh && y < H) {
                int col = it.kind == News.HEADLINE ? 0xFFFFC890 : it.kind == News.LOSS ? 0xFFFF8A7A : it.kind == News.COMMAND ? 0xFFFFD87A : it.kind == News.CALL ? 0xFF9EC4FF : Ui.TEXT;
                boolean go = it.x >= 0;
                if (go) ui.button("goto:" + i, m - ui.dp(4), y, W - m * 2 + ui.dp(8), rh - ui.dp(4), "", false);
                else {
                    g.color(0xFF141A22);
                    g.fillRoundRect(m - ui.dp(4), y, W - m * 2 + ui.dp(8), rh - ui.dp(4), ui.dp(8));
                }
                g.color(col);
                g.fillRoundRect(m - ui.dp(4), y + ui.dp(6), ui.dp(3), rh - ui.dp(16), ui.dp(1.5f));
                String kind = it.kind == News.HEADLINE ? "News" : it.kind == News.LOSS ? "Loss" : it.kind == News.COMMAND ? "Command" : it.kind == News.CALL ? "911" : "Units";
                g.color(Ui.DIM);
                g.text(clockAt(it.time) + "  ·  " + kind + (go ? "  ·  tap to go there" : ""), m + ui.dp(6), y + ui.dp(15), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
                ui.wrap(Names.readable(it.text), m + ui.dp(6), y + ui.dp(32), tw, ts, col, 4);
            }
            y += rh;
        }
        g.restore();
        ui.unclipHits();
        maxScroll = Math.max(0, y + scroll - H + ui.dp(20));
        g.color(Ui.SCREEN);
        g.fillRect(0, 0, W, ui.dp(54));
        ui.button("back", m, ui.dp(10), ui.dp(70), ui.dp(36), "Back", false, 13);
        ui.title("Radio log", m + ui.dp(84), ui.dp(35));
    }

    /** The saves' pictures, made into images once (by id and the time it was saved). */
    private final java.util.HashMap<String, GImage> thumbs = new java.util.HashMap<String, GImage>();

    private GImage thumb(String id) {
        String key = id + "@" + Saves.time(pf, id);
        if (thumbs.containsKey(key)) return thumbs.get(key);
        int[] px = Saves.readThumb(pf, id);
        GImage img = null;
        if (px != null) {
            img = pf.newImage(Saves.THUMB, Saves.THUMB);
            img.setPixels(px, Saves.THUMB, Saves.THUMB);
        }
        if (thumbs.size() > 24) {
            for (GImage o : thumbs.values()) if (o != null) o.recycle();
            thumbs.clear();
        }
        thumbs.put(key, img);
        return img;
    }

    /** One save in the list: its picture, name, how it stood and when; tap to load (or to save over it); rename and delete. */
    private float saveRow(Gfx g, String id, boolean auto, float x, float y, float wdt) {
        float h = ui.dp(96), ps = h - ui.dp(16);
        boolean down = ("slot:" + id).equals(ui.pressed);
        g.color(down ? 0xFF2C3746 : 0xFF1A222C);
        g.fillRoundRect(x, y, wdt, h - ui.dp(8), ui.dp(10));
        ui.area("slot:" + id, x, y, wdt, h - ui.dp(8));
        GImage t = thumb(id);
        g.color(0xFF0E1116);
        g.fillRoundRect(x + ui.dp(8), y + ui.dp(4), ps, ps, ui.dp(6));
        if (t != null) g.image(t, x + ui.dp(8), y + ui.dp(4), ps, ps);
        else Icons.draw(g, "town", x + ui.dp(8) + ps / 2, y + ui.dp(4) + ps / 2, ui.dp(22), 0xFF5E6874);
        float tx = x + ps + ui.dp(18), bw = auto ? ui.dp(40) : ui.dp(40) * 2 + ui.dp(6), tw = x + wdt - bw - ui.dp(14) - tx;
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, Saves.name(pf, id), tw, ui.dp(Ui.L - 1), true), tx, y + ui.dp(24), ui.dp(Ui.L - 1), Gfx.ALIGN_LEFT, true);
        ui.wrap(Names.readable(pf.pref("info." + id, "A saved game")), tx, y + ui.dp(42), tw, ui.dp(Ui.S), Ui.DIM, 2);
        g.color(0xFF8A94A0);
        String when = Saves.ago(Saves.time(pf, id), System.currentTimeMillis());
        if (saving) when = (when.length() > 0 ? when + " · " : "") + "tap to save over it";
        g.text(Ui.fit(g, when, tw, ui.dp(Ui.S), false), tx, y + h - ui.dp(16), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        float bx = x + wdt - bw - ui.dp(8), by = y + (h - ui.dp(8) - ui.dp(40)) / 2;
        if (!auto) {
            ui.button("sl:ren:" + id, bx, by, ui.dp(40), ui.dp(40), "✎", false, 15);
            bx += ui.dp(46);
        }
        ui.button("sl:del:" + id, bx, by, ui.dp(40), ui.dp(40), "✕", false, 13);
        return h;
    }

    private void slots(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, H);
        float m = Math.max(ui.dp(14), (W - ui.dp(640)) / 2);
        ui.clipHits(0, ui.dp(54), W, H - ui.dp(54));
        g.save();
        g.clip(0, ui.dp(54), W, H - ui.dp(54));
        float y = ui.dp(64) - scroll, cw = W - m * 2;
        if (saving) {
            ui.bigButton("sl:new", m, y, cw, ui.dp(52), "Save as a new game", Ui.ON);
            y += ui.dp(64);
        }
        java.util.List<String> named = Saves.named(pf);
        g.color(Ui.ACCENT);
        g.text("YOUR SAVES", m, y + ui.dp(14), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, true);
        y += ui.dp(24);
        if (named.isEmpty()) y += ui.wrap(saving ? "None yet: save this game above, and give it a name." : "None yet. Save a game from the pause menu.", m, y + ui.dp(14), cw, ui.dp(Ui.M), Ui.DIM, 2) + ui.dp(12);
        for (String id : named) y += saveRow(g, id, false, m, y, cw);
        if (!saving) {
            java.util.List<String> autos = Saves.autos(pf);
            y += ui.dp(6);
            g.color(Ui.ACCENT);
            g.text("AUTOSAVES (THE LAST " + Saves.AUTOSAVES + ")", m, y + ui.dp(14), ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, true);
            y += ui.dp(24);
            if (autos.isEmpty()) y += ui.wrap("The game saves itself every few minutes while you play.", m, y + ui.dp(14), cw, ui.dp(Ui.M), Ui.DIM, 2) + ui.dp(12);
            for (String id : autos) y += saveRow(g, id, true, m, y, cw);
        }
        g.restore();
        ui.unclipHits();
        maxScroll = Math.max(0, y + scroll - H + ui.dp(20));
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, ui.dp(54));
        ui.button("back", ui.dp(14), ui.dp(10), ui.dp(70), ui.dp(34), "Back", false, 13);
        ui.title(saving ? "Save game" : "Saved games", ui.dp(14) + ui.dp(84), ui.dp(34));
    }

    // ------------------------------------------------------------------ the report

    /** The report's sections, which open with a tap: the stakes report card, the base, the timeline, the numbers... */
    static final String[] RSEC = {"Report card", "The base", "Timeline", "The numbers", "Where people were lost", "Best fighters", "What happened", "The fallen", "Results on this challenge"};
    /** Which of the report's sections are open (the first that applies opens by itself for each world). */
    final boolean[] rsecOpen = new boolean[RSEC.length];
    private World rsecWorld;

    /** Does section k apply to this game? */
    private boolean rsecShown(int k) {
        if (k == 0) return w.stakes.on;
        if (k == 1) return w.base.enabled;
        if (k == 8) return replay == null;
        return true;
    }

    /** A section's heading row: tap to open or close. Returns the y under it. */
    private float rsecHead(Gfx g, int k, String hint, float y, float m, int W) {
        float h = ui.dp(48);
        boolean open = rsecOpen[k], down = ("rsec:" + k).equals(ui.pressed);
        g.color(down ? 0xFF2C3746 : open ? 0xFF1E2833 : 0xFF181F28);
        g.fillRoundRect(m, y, W - m * 2, h - ui.dp(6), ui.dp(8));
        g.color(Ui.TEXT);
        g.text(open ? "▾" : "▸", m + ui.dp(16), y + (h - ui.dp(6)) / 2 + ui.dp(5), ui.dp(Ui.L), Gfx.ALIGN_CENTER, true);
        float hw = hint == null ? 0 : Math.min(g.textWidth(hint, ui.dp(Ui.S), false), (W - m * 2) * 0.4f);
        g.text(Ui.fit(g, RSEC[k], W - m * 2 - ui.dp(48) - hw, ui.dp(Ui.L), true), m + ui.dp(32), y + (h - ui.dp(6)) / 2 + ui.dp(5), ui.dp(Ui.L), Gfx.ALIGN_LEFT, true);
        if (hint != null) {
            g.color(Ui.DIM);
            g.text(Ui.fit(g, hint, hw + 1, ui.dp(Ui.S), false), W - m - ui.dp(12), y + (h - ui.dp(6)) / 2 + ui.dp(4), ui.dp(Ui.S), Gfx.ALIGN_RIGHT, false);
        }
        ui.area("rsec:" + k, m, y, W - m * 2, h - ui.dp(6));
        return y + h;
    }

    /** The stakes report card's lines (the end card shows the first few, the report all of them). */
    java.util.List<String> reportCard() {
        Stakes s = w.stakes;
        java.util.List<String> card = new java.util.ArrayList<String>();
        card.add("Lives lost: " + fmt((int) Math.min(Integer.MAX_VALUE, s.lost)) + " · " + savedText(s));
        card.add("Towns fallen: " + s.fallenNow + " of " + s.towns.length + (s.retakenCount > 0 ? " · retaken: " + s.retakenCount : "") + (s.towns(Stakes.BOMBED) > 0 ? " · destroyed: " + s.towns(Stakes.BOMBED) : ""));
        card.add("Trust: " + (int) w.gov.trust + "% · objectives met: " + s.goalsMet() + " of " + s.goals.size() + " · day " + w.day() + " · " + Stakes.diffName(s.diff));
        if (s.veteransLost > 0) card.add("Veterans lost: " + s.veteransLost + (s.honour.isEmpty() ? "" : " (" + s.honour.get(0).split(",")[0] + (s.veteransLost > 1 ? " and others)" : ")")));
        return card;
    }

    /** One number in the summary: big, with its name under it. */
    private void tile(Gfx g, float x, float y, float wdt, String value, String name, int col) {
        g.color(0xFF18202A);
        g.fillRoundRect(x, y, wdt, ui.dp(58), ui.dp(8));
        g.color(col);
        g.text(Ui.fit(g, value, wdt - ui.dp(8), ui.dp(Ui.XL), true), x + wdt / 2, y + ui.dp(28), ui.dp(Ui.XL), Gfx.ALIGN_CENTER, true);
        g.color(Ui.DIM);
        g.text(Ui.fit(g, name, wdt - ui.dp(6), ui.dp(Ui.S), false), x + wdt / 2, y + ui.dp(48), ui.dp(Ui.S), Gfx.ALIGN_CENTER, false);
    }

    private void report(Gfx g) {
        int W = g.width(), H = g.height();
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, H);
        if (rsecWorld != w) {
            rsecWorld = w;
            java.util.Arrays.fill(rsecOpen, false);
            rsecOpen[w.stakes.on ? 0 : w.base.enabled ? 1 : 2] = true;
        }
        ui.clipHits(0, ui.dp(54), W, H - ui.dp(54));
        // sideways the page keeps to a readable width in the middle
        float m = Math.max(ui.dp(14), (W - ui.dp(720)) / 2);
        g.save();
        g.clip(0, ui.dp(54), W, H - ui.dp(54));
        float y = ui.dp(66) - scroll;
        Stats s = w.stats;
        // ---- the summary: won or lost, the grade, days, saved, lost
        float cw = W - m * 2;
        g.color(0xFF141B24);
        float sumTop = y;
        String result = w.ended ? (w.endTitle == null ? "It's over" : w.endTitle) : "Still going";
        int resCol = w.ended ? (w.won ? Ui.GOOD : Ui.ACCENT) : 0xFF8FB8FF;
        String grade = null;
        int gradeCol = Ui.TEXT;
        if (w.stakes.on) {
            int gr = w.stakes.grade >= 0 ? w.stakes.grade : gradeOf(w.stakes.score());
            grade = Stakes.letter(gr);
            gradeCol = gradeColor(gr);
        }
        long saved, lost;
        if (w.base.enabled) {
            saved = w.base.saved + w.base.people;
            lost = w.base.defendersLost + w.base.peopleLost;
        } else if (w.stakes.on) {
            saved = w.stakes.saved;
            lost = w.stakes.lost;
        } else {
            saved = w.livingCivilians();
            lost = losses();
        }
        // where and when, and the start and the role: one line, or two when one would be cut
        float subW = cw - ui.dp(32) - (grade != null ? ui.dp(64) : 0);
        String sub1 = w.r.name + ", " + w.clock(), sub2 = (w.scenario != null ? w.scenario.name + " · " : "") + w.roles.label();
        boolean twoSub = g.textWidth(sub1 + ", " + sub2, ui.dp(Ui.S), false) > subW;
        float subH = twoSub ? ui.dp(16) : 0;
        float sh = ui.dp(150) + subH;
        g.fillRoundRect(m, y, cw, sh, ui.dp(12));
        g.color(resCol);
        g.fillRoundRect(m, y, ui.dp(5), sh, ui.dp(2));
        float gw = grade != null ? ui.dp(64) : 0;
        g.color(resCol);
        g.text(Ui.fit(g, result, cw - ui.dp(32) - gw, ui.dp(Ui.XL), true), m + ui.dp(16), y + ui.dp(30), ui.dp(Ui.XL), Gfx.ALIGN_LEFT, true);
        g.color(Ui.DIM);
        if (twoSub) {
            g.text(Ui.fit(g, sub1, subW, ui.dp(Ui.S), false), m + ui.dp(16), y + ui.dp(50), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
            g.text(Ui.fit(g, sub2, subW, ui.dp(Ui.S), false), m + ui.dp(16), y + ui.dp(50) + subH, ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        } else g.text(sub1 + ", " + sub2, m + ui.dp(16), y + ui.dp(50), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        if (grade != null) {
            float gcx = m + cw - ui.dp(40), gcy = y + ui.dp(36);
            g.color(MapPainter.alpha(gradeCol, 0.2f));
            g.fillCircle(gcx, gcy, ui.dp(24));
            g.color(gradeCol);
            g.strokeCircle(gcx, gcy, ui.dp(24), ui.dp(2));
            g.text(grade, gcx, gcy + ui.dp(10), ui.dp(26), Gfx.ALIGN_CENTER, true);
        }
        float ty = y + ui.dp(70) + subH, tg = ui.dp(6), tw = (cw - ui.dp(24) - tg * 3) / 4;
        String fourth = w.base.enabled ? w.base.wavesHeld + "" : fmt(s.zombieKills);
        String fourthName = w.base.enabled ? "waves held" : "zombies down";
        tile(g, m + ui.dp(12), ty, tw, "" + w.day(), w.day() == 1 ? "day" : "days", Ui.TEXT);
        // (with stakes, nobody counts as saved until the dead reach a town: a dash, not a 0)
        tile(g, m + ui.dp(12) + (tw + tg), ty, tw, saved <= 0 && w.stakes.on && !w.base.enabled ? "\u2013" : WorldView.people((int) Math.min(Integer.MAX_VALUE, saved)), "saved", Ui.GOOD);
        tile(g, m + ui.dp(12) + (tw + tg) * 2, ty, tw, WorldView.people((int) Math.min(Integer.MAX_VALUE, lost)), "lost", 0xFFFF8A70);
        tile(g, m + ui.dp(12) + (tw + tg) * 3, ty, tw, fourth, fourthName, Ui.TEXT);
        y += sh + ui.dp(12);
        g.color(Ui.DIM);
        y += ui.wrap("Tap a heading to open it.", m, y + ui.dp(10), cw, ui.dp(Ui.S), Ui.DIM, 1) + ui.dp(6);
        // ---- the sections
        for (int k = 0; k < RSEC.length; k++) {
            if (!rsecShown(k)) continue;
            String hint = null;
            switch (k) {
                case 0: hint = grade != null ? "Grade " + grade + ", " + w.stakes.score() + "/100" : null; break;
                case 1: hint = w.base.wavesHeld + (w.base.goal > 0 ? " of " + w.base.goal : "") + " waves"; break;
                case 3: hint = fmt(s.civDeaths) + " killed"; break;
                case 6: hint = s.events.size() + " entries"; break;
                case 7: hint = "" + s.fallen.size(); break;
                default:
            }
            y = rsecHead(g, k, hint, y, m, W);
            if (!rsecOpen[k]) continue;
            float y0 = y;
            y = reportSection(g, k, s, y, m, W);
            y = Math.max(y, y0) + ui.dp(10);
        }
        g.restore();
        ui.unclipHits();
        maxScroll = Math.max(0, y + scroll - H + ui.dp(40));
        g.color(0xFF0E1116);
        g.fillRect(0, 0, W, ui.dp(54));
        ui.button("back", ui.dp(14), ui.dp(10), ui.dp(70), ui.dp(34), "Back", false, 13);
        ui.title("After-action report", ui.dp(14) + ui.dp(84), ui.dp(34));
    }

    /** One open section of the report; returns the y under it. */
    private float reportSection(Gfx g, int sec, Stats s, float y, float m, int W) {
        switch (sec) {
            case 0: {
                Stakes st = w.stakes;
                for (String l : reportCard()) y += ui.wrap(l, m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), Ui.TEXT, 3) + ui.dp(4);
                for (Stakes.Goal o : st.goals) {
                    String t = (o.state == 1 ? "Done: " : o.state == 2 ? "Failed: " : "Not yet: ") + o.text;
                    y += ui.wrap(t, m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), o.state == 1 ? Ui.GOOD : o.state == 2 ? 0xFFFF8A70 : Ui.DIM, 3) + ui.dp(4);
                }
                for (String d : st.decisions)
                    y += ui.wrap("You " + d.replaceFirst("^Day (\\d+): ", "(day $1) "), m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), 0xFFC8D0DA, 3) + ui.dp(4);
                return y;
            }
            case 1: return baseUi.report(g, y, m, W, false);
            case 2: return reportTimeline(g, s, y, m, W);
            case 3: {
                String[][] nums = {
                        {"People killed", fmt(s.civDeaths)}, {"Infected", fmt(s.infectedTotal)}, {"Most zombies at once", fmt(s.peakZombies)},
                        {"Zombies killed", fmt(s.zombieKills)}, {"  by the police", fmt(s.killsBySide[1])}, {"  by the army", fmt(s.killsBySide[2])},
                        {"Officers lost", fmt(s.armedDeaths[Ents.COP])}, {"Soldiers lost", fmt(s.armedDeaths[Ents.SOLDIER])},
                        {"Police at the start (in all)", s.rec.startPoliceAll < 0 ? "-" : fmt(s.rec.startPoliceAll)},
                        {"Police now (out / in all)", fmt(s.policeOut()) + " / " + fmt(s.policeAll())},
                        {"Soldiers at the start (in all)", s.rec.startSoldiersAll < 0 ? "-" : fmt(s.rec.startSoldiersAll)},
                        {"Soldiers now (out / in all)", fmt(s.soldiersOut()) + " / " + fmt(s.soldiersAll())},
                        {"Help from outside", fmt(s.outsidePolice + s.outsideSoldiers)}, {"Evacuated", fmt(w.strat.evacuatedOut + w.strat.evacuatedArrived)},
                        {"Air strikes", fmt(s.airStrikes)}, {"Bridges blown", fmt(s.bridgesBlown)}, {"Places overrun", fmt(s.facilitiesLost)},
                        {"Buildings destroyed", fmt(s.buildingsLost)}, {"Vehicles lost", fmt(s.vehiclesLost)}, {"Shots fired", fmt(s.shots)},
                        {"Public trust", (int) w.gov.trust + "%"}};
                if (w.roles.containedAt >= 0) {
                    g.color(Ui.TEXT);
                    g.text("Contained after " + duration(w.roles.containedAt), m, y + ui.dp(14), ui.dp(12.5f), Gfx.ALIGN_LEFT, true);
                    y += ui.dp(20);
                }
                for (String[] r : nums) {
                    g.color(Ui.DIM);
                    g.text(Ui.fit(g, r[0], (W - m * 2) * 0.68f, ui.dp(12.5f), false), m, y + ui.dp(14), ui.dp(12.5f), Gfx.ALIGN_LEFT, false);
                    g.color(Ui.TEXT);
                    g.text(r[1], W - m, y + ui.dp(14), ui.dp(12.5f), Gfx.ALIGN_RIGHT, true);
                    y += ui.dp(20);
                }
                return y;
            }
            case 4: {
                String lost = s.lossSummary();
                if (lost.length() > 0)
                    y += ui.wrap(Character.toUpperCase(lost.charAt(0)) + lost.substring(1) + ".", m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), Ui.TEXT, 6) + ui.dp(4);
                else y += ui.wrap("Nobody was lost.", m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), Ui.DIM, 1) + ui.dp(4);
                y = reportTowns(g, s, y, m, W);
                return reportFormations(g, s, y, m, W);
            }
            case 5: {
                Integer[] order = new Integer[10];
                for (int i = 0; i < 10; i++) order[i] = i;
                final int[] bk = s.bestKills;
                java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
                    public int compare(Integer a, Integer b) {
                        return bk[b] - bk[a];
                    }
                });
                int shown = 0;
                for (int k : order) {
                    if (s.bestName[k] == null || s.bestKills[k] == 0) continue;
                    g.color(Ui.TEXT);
                    g.text(Ui.fit(g, s.bestName[k], W - m * 2 - ui.dp(60), ui.dp(12.5f), false), m, y + ui.dp(12), ui.dp(12.5f), Gfx.ALIGN_LEFT, false);
                    g.text(s.bestKills[k] + "", W - m, y + ui.dp(12), ui.dp(12.5f), Gfx.ALIGN_RIGHT, true);
                    y += ui.dp(20);
                    shown++;
                }
                if (shown == 0) y += ui.wrap("Nobody has put a zombie down yet.", m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), Ui.DIM, 1) + ui.dp(4);
                return y;
            }
            case 6: {
                y = reportMoments(g, s, y, m, W);
                String lastEv = null;
                int repeats = 0;
                for (Stats.Event ev : s.events) {
                    // the same thing twice running is told once
                    if (ev.text.equals(lastEv)) {
                        repeats++;
                        continue;
                    }
                    lastEv = ev.text;
                    int mins = (int) (ev.time / 60);
                    g.color(Ui.DIM);
                    g.text(clockAt(ev.time), m, y + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
                    y += ui.wrap(ev.text, m + ui.dp(84), y + ui.dp(12), W - m * 2 - ui.dp(84), ui.dp(12), Ui.TEXT, 3) + ui.dp(5);
                    if (mins < 0) break;
                }
                if (repeats > 0) {
                    g.color(Ui.DIM);
                    g.text("(" + repeats + " repeated " + (repeats == 1 ? "entry" : "entries") + " left out)", m, y + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
                    y += ui.dp(18);
                }
                return y;
            }
            case 7: {
                if (s.fallen.isEmpty()) return y + ui.wrap("No police officer or soldier has fallen.", m, y + ui.dp(12), W - m * 2, ui.dp(12.5f), Ui.DIM, 1) + ui.dp(4);
                for (int i = s.fallen.size() - 1; i >= Math.max(0, s.fallen.size() - 40); i--)
                    y += ui.wrap(s.fallen.get(i), m, y + ui.dp(12), W - m * 2, ui.dp(12), 0xFFB8C0CA, 3) + ui.dp(4);
                return y;
            }
            default: {
                String code = challengeCodeOf(w);
                g.color(Ui.DIM);
                g.text(Ui.fit(g, "Challenge " + code, W - m * 2, ui.dp(Ui.S), false), m, y + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
                y += ui.dp(18);
                String best = bestText(code);
                if (best != null) {
                    g.color(Ui.GOOD);
                    g.text(Ui.fit(g, best, W - m * 2, ui.dp(12), true), m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, true);
                    y += ui.dp(18);
                }
                float hb = (W - m * 2 - ui.dp(8)) / 2;
                ui.button("shareresult", m, y + ui.dp(6), hb, ui.dp(40), "Share my result", false, 13);
                ui.button("addresult", m + hb + ui.dp(8), y + ui.dp(6), hb, ui.dp(40), "Add a friend's result", false, 13);
                y += ui.dp(52);
                int place = 1;
                for (String[] r : board(code)) {
                    g.color(r[0].equals(playerName()) ? Ui.GOOD : Ui.TEXT);
                    g.text(Ui.fit(g, place++ + ". " + r[0], (W - m * 2) * 0.45f, ui.dp(12), false), m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, false);
                    g.text(WorldView.people(Integer.parseInt(r[1])) + " lost, " + duration(Integer.parseInt(r[2]))
                            + (r[3].equals("1") ? "" : " (not finished)"), W - m, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_RIGHT, false);
                    y += ui.dp(18);
                }
                return y;
            }
        }
    }

    /** The timeline: each line against its own peak (named in the key), days along the bottom. */
    private float reportTimeline(Gfx g, Stats s, float y, float m, int W) {
        float gx = m + ui.dp(30), gw = W - m - gx, gh = ui.dp(160);
        y += ui.dp(14);
        g.color(0xFF141A22);
        g.fillRoundRect(m, y - ui.dp(8), W - m * 2, gh + ui.dp(34), ui.dp(8));
        int n = s.tN;
        int maxZ = 1, maxA = 1, maxP = 1, maxR = 1, maxPo = 0, maxRo = 0;
        for (int i = 0; i < n; i++) {
            maxZ = Math.max(maxZ, s.tZombies[i]);
            maxA = Math.max(maxA, s.tAlive[i]);
            // police and soldiers: those out and everyone on one scale, so the two lines compare
            maxP = Math.max(maxP, Math.max(s.tPolice[i], s.tPoliceAll[i]));
            maxR = Math.max(maxR, Math.max(s.tArmy[i], s.tArmyAll[i]));
            maxPo = Math.max(maxPo, s.tPolice[i]);
            maxRo = Math.max(maxRo, s.tArmy[i]);
        }
        float gy = y + ui.dp(4), gh2 = gh - ui.dp(8);
        // axes and gridlines: 0, half, peak
        for (int k = 0; k <= 2; k++) {
            float ly = gy + gh2 - gh2 * k / 2f;
            g.color(k == 0 ? 0x60FFFFFF : 0x22FFFFFF);
            g.fillRect(gx, ly, gw, 1);
            g.color(0xFF7A8490);
            g.text(k == 0 ? "0" : k == 1 ? "½" : "peak", gx - ui.dp(4), ly + ui.dp(4), ui.dp(Ui.S), Gfx.ALIGN_RIGHT, false);
        }
        g.color(0x60FFFFFF);
        g.fillRect(gx, gy, 1, gh2);
        if (n >= 2) {
            float t0 = s.tTime[0], t1 = Math.max(t0 + 1, s.tTime[n - 1]);
            // day ticks (or hours, for a short game)
            float span = t1 - t0;
            float stepMin = span > 60 * 24 * 3 ? 60 * 24 : span > 60 * 24 ? 60 * 6 : span > 60 * 6 ? 60 : 30;
            float first = (float) Math.ceil((World.START_HOUR * 60 + t0) / stepMin) * stepMin - World.START_HOUR * 60;
            int ticks = 0;
            for (float t = first; t <= t1 && ticks < 40; t += stepMin, ticks++) {
                float tx = gx + gw * (t - t0) / span;
                g.color(0x30FFFFFF);
                g.fillRect(tx, gy, 1, gh2);
                if (ticks % Math.max(1, (int) (span / stepMin / 6)) == 0) {
                    g.color(0xFF7A8490);
                    int hr = (int) ((World.START_HOUR + t / 60) % 24 + 0.01f);
                    int mn = (int) (((World.START_HOUR * 60 + t) % 60 + 60.01f) % 60);
                    String lab = stepMin >= 60 * 24 || hr == 0 && mn == 0 ? "Day " + (1 + (int) ((World.START_HOUR + t / 60 + 0.01f) / 24)) : (hr < 10 ? "0" : "") + hr + (mn < 10 ? ":0" : ":") + mn;
                    g.text(lab, tx, gy + gh2 + ui.dp(14), ui.dp(Ui.S), Gfx.ALIGN_CENTER, false);
                }
            }
            series(g, s.tAlive, s.tTime, n, maxA, gx, gy, gw, gh2, 0xFFE8E0C8, t0, span);
            series(g, s.tPoliceAll, s.tTime, n, maxP, gx, gy, gw, gh2, 0xFF5A96FF, t0, span);
            series(g, s.tArmyAll, s.tTime, n, maxR, gx, gy, gw, gh2, WorldView.C_ARMY, t0, span);
            seriesThin(g, s.tPolice, s.tTime, n, maxP, gx, gy, gw, gh2, 0xB05A96FF, t0, span);
            seriesThin(g, s.tArmy, s.tTime, n, maxR, gx, gy, gw, gh2, MapPainter.alpha(WorldView.C_ARMY, 0.7f), t0, span);
            series(g, s.tZombies, s.tTime, n, maxZ, gx, gy, gw, gh2, 0xFFE84848, t0, span);
            int tp = s.turningPoint();
            if (tp >= 0) {
                float tx = gx + gw * (s.tTime[tp] - t0) / span;
                g.color(0xC0FFFFFF);
                WorldView.dashedLine(g, tx, gy, tx, gy + gh2, ui.dp(1.2f), ui.dp(4));
                String lab = "turning point";
                float lw = g.textWidth(lab, ui.dp(Ui.S), true);
                float lx = Math.max(gx + ui.dp(2), Math.min(gx + gw - lw - ui.dp(2), tx - lw / 2));
                g.color(0xFFFFFFFF);
                g.textHalo(lab, lx, gy + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true, 0xE0141A22, ui.dp(2));
            }
        } else {
            g.color(Ui.DIM);
            g.text("The timeline fills in as the game goes on", gx + gw / 2, gy + gh2 / 2, ui.dp(12), Gfx.ALIGN_CENTER, false);
        }
        y += gh + ui.dp(30);
        // the key, with each line's peak
        int maxPa = 0, maxRa = 0;
        for (int i = 0; i < n; i++) {
            maxPa = Math.max(maxPa, s.tPoliceAll[i]);
            maxRa = Math.max(maxRa, s.tArmyAll[i]);
        }
        String[] keys = {"people (peak " + WorldView.people(maxA) + ")", "zombies (peak " + WorldView.people(Math.max(maxZ, s.peakZombies)) + ")",
                "police in all (peak " + fmt(maxPa) + ")", "soldiers in all (peak " + fmt(maxRa) + ")",
                "police out (thin, peak " + fmt(maxPo) + ")", "soldiers out (thin, peak " + fmt(maxRo) + ")"};
        int[] kc = {0xFFE8E0C8, 0xFFE84848, 0xFF5A96FF, WorldView.C_ARMY, 0xB05A96FF, MapPainter.alpha(WorldView.C_ARMY, 0.7f)};
        float kx = m;
        for (int k = 0; k < keys.length; k++) {
            float kw = g.textWidth(keys[k], ui.dp(Ui.S + 0.5f), true) + ui.dp(26);
            if (kx + kw > W - m) {
                kx = m;
                y += ui.dp(18);
            }
            g.color(kc[k]);
            g.fillRoundRect(kx, y - ui.dp(k >= 4 ? 7 : 8), ui.dp(14), ui.dp(k >= 4 ? 2 : 4), ui.dp(1));
            // the words lighter than the line, so the dimmer colours still read on the dark page
            g.color(MapPainter.mix(kc[k] | 0xFF000000, 0xFFFFFFFF, 0.3f));
            g.text(keys[k], kx + ui.dp(18), y, ui.dp(Ui.S + 0.5f), Gfx.ALIGN_LEFT, true);
            kx += kw;
        }
        y += ui.dp(18);
        int tp = s.turningPoint();
        if (tp >= 0) {
            y += ui.wrap("The turning point came on " + clockAt(s.tTime[tp]).replace("  ", " at ") + ", when zombies grew fastest.", m, y + ui.dp(10), W - m * 2, ui.dp(12.5f), Ui.TEXT, 3) + ui.dp(8);
        }
        return y;
    }

    // ------------------------------------------------------------------ legibility: the numbers, alerts, the tracer, the report's story

    /** The HUD's four numbers: the living, the dead, police in all, soldiers in all (the same as Stats and the report). */
    static int[] hudNumbers(World w) {
        return new int[]{w.livingCivilians(), w.totalZombies(), w.stats.policeAll(), w.stats.soldiersAll()};
    }

    private World alertOf;

    /**
     * New alerts from the records. While time races (or a person skips ahead), one the settings ask for slows the
     * game to 1x and is shown with a way there. Returns true if it slowed down.
     */
    boolean takeAlerts() {
        Records rc = w.stats.rec;
        if (alertOf != w) {
            // a new or loaded game: nothing from before it
            alertOf = w;
            alertSeen = rc.alertSeq - 1;
            alertShow = 0;
            return false;
        }
        long from = Math.max(alertSeen + 1, rc.alertSeq - rc.alerts.length);
        Records.Alert pick = null;
        for (long q = from; q < rc.alertSeq; q++) {
            Records.Alert a = rc.alerts[(int) (q % rc.alerts.length)];
            if (a == null || a.seq != q || !(settings.slowsFor(a.kind) || skipToEvent)) continue;
            // the biggest kind wins (a town lost over a horde near one)
            if (pick == null || a.kind >= pick.kind) pick = a;
        }
        alertSeen = rc.alertSeq - 1;
        if (pick == null || replay != null) return false;
        if (!(skipping || skipToEvent || SPEEDS[speedIdx] >= 16)) return false; // at normal speeds the callouts and the radio say it
        speedIdx = 0;
        skipping = false;
        skipToEvent = false;
        achieved = 0;
        alertText = pick.text;
        alertX = pick.x;
        alertY = pick.y;
        alertShow = 8;
        return true;
    }

    /** The event fast-forward stopped for, under the top bar: what it was, and a way there. Returns the y below it. */
    private float alertBanner(Gfx g, float y) {
        if (alertText == null || alertShow <= 0 || settings.popups == 0) return y;
        alertShow -= 0.016f;
        float m = ui.dp(8), x0 = freeL + m, x1 = freeR - m, h = ui.dp(44), top = y + m * 0.5f;
        float bw = ui.dp(84), cw = ui.dp(30), ts = ui.dp(12.5f), tw = x1 - x0 - bw - cw - ui.dp(28);
        // a long alert goes onto a second line rather than being cut short
        String[] al = Ui.wrapped(g, alertText, tw * 0.94f, ts).lines;
        boolean two = al.length > 1;
        if (two) h = ui.dp(44) + ts * 1.3f;
        float a = Math.min(1, alertShow / 0.5f);
        g.color(MapPainter.alpha(0xF0201810, a));
        g.fillRoundRect(x0, top, x1 - x0, h, ui.dp(10));
        g.color(MapPainter.alpha(0xFFFFB040, a));
        g.fillRoundRect(x0, top, ui.dp(4), h, ui.dp(2));
        g.color(MapPainter.alpha(0xFFFFC070, a));
        g.text("SLOWED TO 1x FOR", x0 + ui.dp(12), top + ui.dp(16), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
        g.color(MapPainter.alpha(0xFFFFFFFF, a));
        if (two) {
            String rest = alertText.substring(Math.min(alertText.length(), al[0].length())).trim();
            g.text(Ui.fit(g, al[0], tw, ts, true), x0 + ui.dp(12), top + ui.dp(34), ts, Gfx.ALIGN_LEFT, true);
            g.text(Ui.fit(g, rest, tw, ts, true), x0 + ui.dp(12), top + ui.dp(34) + ts * 1.3f, ts, Gfx.ALIGN_LEFT, true);
        } else g.text(Ui.fit(g, alertText, tw, ts, true), x0 + ui.dp(12), top + ui.dp(34), ts, Gfx.ALIGN_LEFT, true);
        ui.block(x0, top, x1 - x0, h);
        float bh = ui.dp(32), by = top + (h - bh) / 2;
        ui.button("alertgo", x1 - bw - cw - ui.dp(10), by, bw, bh, "Go there", true, 12);
        ui.button("alertx", x1 - cw - ui.dp(4), by + ui.dp(1), cw, bh - ui.dp(2), "✕", false, 12);
        keepHud(x0, top, x1, top + h);
        return top + h;
    }

    /** The numbers panel, open or as a button: returns its height. */
    private float statsPanel(Gfx g, float x, float y, float wdt, float maxH) {
        if (!statsOpen || wdt < ui.dp(150) || maxH < ui.dp(120)) {
            float b = ui.dp(36);
            g.color(0xD0101318);
            g.fillRoundRect(x, y, b, b, ui.dp(10));
            ui.iconButton("statsp", x, y, b, b, "chart", "", false);
            return b;
        }
        Stats s = w.stats;
        float pad = ui.dp(9), lh = ui.dp(16), ts = ui.dp(11.5f);
        float top = y;
        // the frame is drawn after its height is known: everything is laid out first into the rows below
        rowsN = 0;
        row("Kills, police", fmt(s.killsBySide[Ents.COP]), 0xFF8FB4FF);
        row("Kills, army", fmt(s.killsBySide[Ents.SOLDIER]), 0xFFD8CC90);
        row("Kills, civilians", fmt(s.killsBySide[Ents.CIV]), 0xFFE8D8B8);
        row("Kills a minute", fmtRate(s.rec.killRate()), Ui.TEXT);
        row("Most zombies at once", WorldView.people(s.peakZombies), 0xFFFF8A7A);
        row("Police out / in all", fmt(s.policeOut()) + " / " + fmt(s.policeAll()), 0xFF8FB4FF);
        row("Soldiers out / in all", fmt(s.soldiersOut()) + " / " + fmt(s.soldiersAll()), 0xFFD8CC90);
        int open = 0;
        for (Dispatch.Incident in : w.disp.incidents) if (in.open) open++;
        row("Open calls", fmt(open), open > 0 ? 0xFFFFC070 : Ui.TEXT);
        row("Help from outside", fmt(s.outsidePolice + s.outsideSoldiers), Ui.TEXT);
        int rowsFixed = rowsN;
        // the three best
        Integer[] order = new Integer[10];
        for (int i = 0; i < 10; i++) order[i] = i;
        final int[] bk = s.bestKills;
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return bk[b] - bk[a];
            }
        });
        int tops = 0;
        for (int k : order) {
            if (tops >= 3 || s.bestName[k] == null || s.bestKills[k] <= 0) continue;
            tops++;
            row(tops + ". " + s.bestName[k], s.bestKills[k] + "", Ui.TEXT);
        }
        float headH = ui.dp(24), sparkH = ui.dp(34), topsH = tops > 0 ? ui.dp(18) : 0;
        float h = headH + sparkH + ui.dp(6) + rowsN * lh + topsH + pad;
        // short of room: the best units go first, then rows from the bottom
        while (h > maxH && rowsN > 4) {
            rowsN--;
            if (rowsN <= rowsFixed) topsH = 0;
            h = headH + sparkH + ui.dp(6) + rowsN * lh + topsH + pad;
        }
        g.color(0xE8101318);
        g.fillRoundRect(x, top, wdt, h, ui.dp(10));
        ui.block(x, top, wdt, h);
        g.color(Ui.ACCENT);
        g.text("THE NUMBERS", x + pad, top + ui.dp(16), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
        ui.button("statsp", x + wdt - ui.dp(28), top + ui.dp(3), ui.dp(24), ui.dp(20), "▴", false, 11);
        // the sparkline: the dead over the timeline (the last 90 samples)
        float sx = x + pad, sw = wdt - pad * 2, sy = top + headH, sh = sparkH - ui.dp(4);
        g.color(0xFF18202A);
        g.fillRoundRect(sx, sy, sw, sh, ui.dp(4));
        int n = s.tN, from = Math.max(0, n - 90), cnt = n - from;
        int mx = 1;
        for (int i = from; i < n; i++) mx = Math.max(mx, s.tZombies[i]);
        if (cnt >= 2) {
            float[] pts = new float[cnt * 2];
            for (int i = 0; i < cnt; i++) {
                pts[i * 2] = sx + sw * i / (cnt - 1f);
                pts[i * 2 + 1] = sy + sh - ui.dp(2) - (sh - ui.dp(6)) * s.tZombies[from + i] / (float) mx;
            }
            g.color(0xFFE84848);
            for (int i = 1; i < cnt; i++) g.line(pts[i * 2 - 2], pts[i * 2 - 1], pts[i * 2], pts[i * 2 + 1], ui.dp(1.5f));
            g.fillCircle(pts[cnt * 2 - 2], pts[cnt * 2 - 1], ui.dp(2.2f));
        }
        g.color(0xFFFFD0C8);
        g.textHalo("zombies " + WorldView.people(w.totalZombies()), sx + ui.dp(4), sy + ui.dp(11), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true, 0xE0101318, ui.dp(1.5f));
        float yy = sy + sparkH + ui.dp(6);
        for (int k = 0; k < rowsN; k++) {
            if (k == rowsFixed && topsH > 0) {
                g.color(Ui.ACCENT);
                g.text("TOP UNITS", x + pad, yy + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, true);
                yy += topsH;
            }
            float vw = g.textWidth(rowV[k], ts, true);
            g.color(Ui.DIM);
            g.text(Ui.fit(g, rowL[k], wdt - pad * 2 - vw - ui.dp(8), ts, false), x + pad, yy + ui.dp(11), ts, Gfx.ALIGN_LEFT, false);
            g.color(rowC[k]);
            g.text(rowV[k], x + wdt - pad, yy + ui.dp(11), ts, Gfx.ALIGN_RIGHT, true);
            yy += lh;
        }
        return h;
    }

    private final String[] rowL = new String[16], rowV = new String[16];
    private final int[] rowC = new int[16];
    private int rowsN;

    private void row(String label, String value, int col) {
        if (rowsN >= rowL.length) return;
        rowL[rowsN] = label;
        rowV[rowsN] = value;
        rowC[rowsN] = col;
        rowsN++;
    }

    private static String fmtRate(float r) {
        if (r <= 0) return "0";
        if (r < 10) return String.format(java.util.Locale.ROOT, "%.1f", r);
        return WorldView.fmt(Math.round(r));
    }

    /** What a fighter did in their last ten samples: a strip of cells (the dead near them in each), the latest in words. */
    private void tracer(Gfx g, int i, float x, float y, float wdt) {
        Records rc = w.stats.rec;
        int n = rc.traceLength(i);
        float lw = ui.dp(72);
        g.color(Ui.DIM);
        g.text("Last 10 s", x, y + ui.dp(12), ui.dp(12), Gfx.ALIGN_LEFT, false);
        float cx = x + lw, cw = (wdt - lw) / Records.TRACE, ch = ui.dp(15);
        int[] last = null;
        for (int k = 0; k < Records.TRACE; k++) {
            float bx = cx + k * cw;
            int idx = k - (Records.TRACE - n);
            if (idx < 0) {
                g.color(0xFF222A34);
                g.fillRoundRect(bx + ui.dp(1), y + ui.dp(2), cw - ui.dp(2), ch, ui.dp(3));
                continue;
            }
            int[] sm = rc.sampleAt(i, idx);
            last = sm;
            int a = sm[0];
            int col = a == ArmedAI.A_ENGAGE || a == ArmedAI.A_REARGUARD || a == ArmedAI.A_COVER ? 0xFFD8603E
                    : a == ArmedAI.A_FALLBACK || a == ArmedAI.A_WOUNDED ? 0xFFD8B038 : a == ArmedAI.A_FLEE ? 0xFFA860D8
                    : a == ArmedAI.A_RELOAD ? 0xFF4C8CE0 : 0xFF56626E;
            g.color(col);
            g.fillRoundRect(bx + ui.dp(1), y + ui.dp(2), cw - ui.dp(2), ch, ui.dp(3));
            // health along its foot
            g.color(healthCol(sm[1] / 100f));
            g.fillRect(bx + ui.dp(2), y + ui.dp(2) + ch - ui.dp(2.5f), Math.max(ui.dp(1), (cw - ui.dp(4)) * sm[1] / 100f), ui.dp(2));
            if (sm[2] > 0) {
                g.color(0xFFFFFFFF);
                g.text(sm[2] > 9 ? "9+" : sm[2] + "", bx + cw / 2, y + ui.dp(13), ui.dp(Ui.S), Gfx.ALIGN_CENTER, true);
            }
        }
        if (last != null) {
            String t = "Then: " + last[2] + " zombies close, " + last[3] + " with them, " + last[4] + " rounds" + (last[5] >= 0 ? ", target " + last[5] / 16 + " m off" : ", no target");
            g.color(0xFFB0B8C4);
            g.text(Ui.fit(g, t, wdt, ui.dp(Ui.S), false), x, y + ui.dp(32), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        }
    }

    private void seriesThin(Gfx g, int[] v, float[] t, int n, int max, float x, float y, float w2, float h, int color, float t0, float span) {
        g.color(color);
        float px0 = -1, py0 = 0;
        for (int i = 0; i < n; i++) {
            if (v[i] < 0) {
                px0 = -1;
                continue;
            }
            float px1 = x + w2 * (t[i] - t0) / span, py1 = y + h - v[i] / (float) max * h;
            if (px0 >= 0) WorldView.dashedLine(g, px0, py0, px1, py1, ui.dp(1.1f), ui.dp(3));
            px0 = px1;
            py0 = py1;
        }
    }

    /** The decisive moments, named: towns lost, formations broken, blackouts, strains, the turning point. */
    private float reportMoments(Gfx g, Stats s, float y, float m, int W) {
        java.util.List<Records.Moment> ms = s.rec.decisive(7);
        int tp = s.turningPoint();
        if (ms.isEmpty() && tp < 0) return y;
        y += ui.dp(8);
        g.color(Ui.ACCENT);
        g.text("DECISIVE MOMENTS", m, y + ui.dp(12), ui.dp(13), Gfx.ALIGN_LEFT, true);
        y += ui.dp(20);
        boolean tpSaid = tp < 0;
        for (int k = 0; k <= ms.size(); k++) {
            Records.Moment mo = k < ms.size() ? ms.get(k) : null;
            if (!tpSaid && (mo == null || mo.at > s.tTime[tp])) {
                tpSaid = true;
                y = momentLine(g, s.tTime[tp], "The turning point: zombies grew fastest", y, m, W, 0xFFFFFFFF);
            }
            if (mo != null) y = momentLine(g, mo.at, mo.text, y, m, W, Ui.TEXT);
        }
        return y + ui.dp(6);
    }

    private float momentLine(Gfx g, float at, String text, float y, float m, int W, int col) {
        g.color(0xFFFF8A70);
        g.fillCircle(m + ui.dp(4), y + ui.dp(8), ui.dp(3));
        g.color(Ui.DIM);
        g.text(clockAt(at), m + ui.dp(14), y + ui.dp(12), ui.dp(Ui.S), Gfx.ALIGN_LEFT, false);
        float tx = m + ui.dp(98);
        return y + ui.wrap(Character.toUpperCase(text.charAt(0)) + text.substring(1) + ".", tx, y + ui.dp(12), W - tx - m, ui.dp(12), col, 3) + ui.dp(6);
    }

    /** Each town the dead reached: held or lost, when, what it cost and why; with a map of how it ended. */
    private float reportTowns(Gfx g, Stats s, float y, float m, int W) {
        Records rc = s.rec;
        java.util.List<Region.Settlement> lost = new java.util.ArrayList<Region.Settlement>(), held = new java.util.ArrayList<Region.Settlement>();
        for (Region.Settlement t : w.r.settlements) {
            if (rc.townHow[t.id] != Records.T_NONE) lost.add(t);
            else if (rc.touched(t.id)) held.add(t);
        }
        final Records r = rc;
        java.util.Collections.sort(lost, new java.util.Comparator<Region.Settlement>() {
            public int compare(Region.Settlement a, Region.Settlement b) {
                return Float.compare(r.townAt[a.id], r.townAt[b.id]);
            }
        });
        java.util.Collections.sort(held, new java.util.Comparator<Region.Settlement>() {
            public int compare(Region.Settlement a, Region.Settlement b) {
                return r.townPeakZ[b.id] - r.townPeakZ[a.id];
            }
        });
        y += ui.dp(12);
        g.color(Ui.ACCENT);
        g.text("HOW IT ENDED", m, y + ui.dp(12), ui.dp(13), Gfx.ALIGN_LEFT, true);
        y += ui.dp(20);
        y = outcomeMap(g, m, y, W - m * 2) + ui.dp(10);
        if (lost.isEmpty() && held.isEmpty()) return y;
        g.color(Ui.ACCENT);
        g.text("TOWNS (" + lost.size() + " lost, " + held.size() + " held)", m, y + ui.dp(12), ui.dp(13), Gfx.ALIGN_LEFT, true);
        y += ui.dp(20);
        int shown = 0;
        for (Region.Settlement t : lost) {
            if (shown++ >= 24) break;
            String head = rc.townHow[t.id] == Records.T_FELL ? "fell " : "abandoned ";
            y = townLine(g, t.name, head + clockAt(rc.townAt[t.id]).replace("  ", " "), Ui.ACCENT,
                    WorldView.people(s.lostBySettlement[t.id]) + " lost. Why: " + rc.townWhy[t.id] + ".", y, m, W);
        }
        for (Region.Settlement t : held) {
            if (shown++ >= 36) break;
            y = townLine(g, t.name, "held", Ui.GOOD, "Zombies at most " + WorldView.people(rc.townPeakZ[t.id]) + "; "
                    + WorldView.people(s.lostBySettlement[t.id]) + " lost" + (w.command.isAbandoned(t.id) ? "" : "") + ".", y, m, W);
        }
        return y;
    }

    private float townLine(Gfx g, String name, String status, int col, String detail, float y, float m, int W) {
        float ts = ui.dp(12.5f);
        float sw = g.textWidth(status, ui.dp(12), true);
        g.color(Ui.TEXT);
        g.text(Ui.fit(g, name, W - m * 2 - sw - ui.dp(10), ts, true), m, y + ui.dp(13), ts, Gfx.ALIGN_LEFT, true);
        g.color(col);
        g.text(status, W - m, y + ui.dp(13), ui.dp(12), Gfx.ALIGN_RIGHT, true);
        y += ui.dp(17);
        return y + ui.wrap(detail, m + ui.dp(8), y + ui.dp(11), W - m * 2 - ui.dp(8), ui.dp(11.5f), 0xFFB0B8C4, 4) + ui.dp(7);
    }

    /** A map of the outcome: where the dead are now (red), each town reached (green held, red fell, amber abandoned), the formations. */
    private float outcomeMap(Gfx g, float x, float y, float wdt) {
        float s = Math.min(wdt, ui.dp(340));
        float mx = x + (wdt - s) / 2;
        g.color(0xFF141A22);
        g.fillRoundRect(mx - ui.dp(4), y - ui.dp(4), s + ui.dp(8), s + ui.dp(8), ui.dp(8));
        if (view != null && view.map.regionImage != null) g.image(view.map.regionImage, mx, y, s, s, 0.55f);
        float k = s / w.r.px();
        float cs = Region.SECT * Tile.SIZE;
        for (int sec = 0; sec < w.sec.n; sec++) {
            int zz = w.sec.zIn[sec] + w.sp.secZ[sec];
            if (zz <= 0) continue;
            g.color(zz > 500 ? 0xC0E02020 : zz > 50 ? 0x90E02020 : 0x50E02020);
            g.fillRect(mx + (sec % w.sec.sw) * cs * k, y + (sec / w.sec.sw) * cs * k, cs * k + 0.5f, cs * k + 0.5f);
        }
        Records rc = w.stats.rec;
        for (Region.Settlement t : w.r.settlements) {
            boolean lost = rc.townHow[t.id] != Records.T_NONE;
            if (!lost && !rc.touched(t.id)) continue;
            float px = mx + t.cx * 16f * k, py = y + t.cy * 16f * k;
            float rr = ui.dp(3) + (float) Math.sqrt(Math.max(0, w.stats.lostBySettlement[t.id])) * ui.dp(0.04f);
            rr = Math.min(rr, ui.dp(11));
            int col = !lost ? 0xFF50D070 : rc.townHow[t.id] == Records.T_FELL ? 0xFFFF4040 : 0xFFFFB040;
            g.color(0xFF0A0A0A);
            g.fillCircle(px, py, rr + ui.dp(1.2f));
            g.color(col);
            g.fillCircle(px, py, rr);
        }
        for (Records.Unit u : rc.units) {
            float px = mx + u.x * k, py = y + u.y * k, h = ui.dp(3);
            if (u.how == 0) {
                g.color(0xFF0A0A0A);
                g.fillRect(px - h - ui.dp(1), py - h - ui.dp(1), h * 2 + ui.dp(2), h * 2 + ui.dp(2));
                g.color(u.faction == Ents.COP ? 0xFF6A9CFF : WorldView.C_ARMY);
                g.fillRect(px - h, py - h, h * 2, h * 2);
            } else {
                g.color(0xFF0A0A0A);
                g.line(px - h, py - h, px + h, py + h, ui.dp(3));
                g.line(px - h, py + h, px + h, py - h, ui.dp(3));
                g.color(0xFFFF7060);
                g.line(px - h, py - h, px + h, py + h, ui.dp(1.6f));
                g.line(px - h, py + h, px + h, py - h, ui.dp(1.6f));
            }
        }
        y += s + ui.dp(10);
        // the key
        String[] keys = {"held", "fell", "abandoned", "formation", "formation broke", "zombies now"};
        int[] kc = {0xFF50D070, 0xFFFF4040, 0xFFFFB040, WorldView.C_ARMY, 0xFFFF7060, 0x90E02020};
        float kx = x, ts = ui.dp(Ui.S);
        for (int q = 0; q < keys.length; q++) {
            float kw = g.textWidth(keys[q], ts, false) + ui.dp(22);
            if (kx + kw > x + wdt) {
                kx = x;
                y += ui.dp(16);
            }
            g.color(kc[q]);
            if (q < 3) g.fillCircle(kx + ui.dp(5), y + ui.dp(6), ui.dp(4));
            else if (q == 3) g.fillRect(kx + ui.dp(2), y + ui.dp(3), ui.dp(6), ui.dp(6));
            else if (q == 4) {
                g.line(kx + ui.dp(2), y + ui.dp(3), kx + ui.dp(8), y + ui.dp(9), ui.dp(1.6f));
                g.line(kx + ui.dp(2), y + ui.dp(9), kx + ui.dp(8), y + ui.dp(3), ui.dp(1.6f));
            } else g.fillRect(kx + ui.dp(1), y + ui.dp(2), ui.dp(8), ui.dp(8));
            g.color(Ui.DIM);
            g.text(keys[q], kx + ui.dp(13), y + ui.dp(10), ts, Gfx.ALIGN_LEFT, false);
            kx += kw;
        }
        return y + ui.dp(16);
    }

    /** Each formation: held or broke, when, what it cost and why. */
    private float reportFormations(Gfx g, Stats s, float y, float m, int W) {
        java.util.List<Records.Unit> us = s.rec.units;
        if (us.isEmpty()) return y;
        java.util.List<Records.Unit> sorted = new java.util.ArrayList<Records.Unit>(us);
        java.util.Collections.sort(sorted, new java.util.Comparator<Records.Unit>() {
            public int compare(Records.Unit a, Records.Unit b) {
                if ((a.how > 0) != (b.how > 0)) return a.how > 0 ? -1 : 1;
                return b.kills - a.kills;
            }
        });
        y += ui.dp(12);
        int broke = 0, idle = 0;
        for (Records.Unit u : us) {
            if (u.how > 0) broke++;
            else if (u.kills == 0 && u.losses == 0) idle++;
        }
        g.color(Ui.ACCENT);
        g.text("FORMATIONS (" + (us.size() - broke - idle) + " held, " + broke + " broke" + (idle > 0 ? ", " + idle + " not engaged" : "") + ")", m, y + ui.dp(12), ui.dp(13), Gfx.ALIGN_LEFT, true);
        y += ui.dp(20);
        int shown = 0;
        for (Records.Unit u : sorted) {
            if (shown++ >= 30) break;
            boolean quiet = u.how == 0 && u.kills == 0 && u.losses == 0;
            String status = u.how == 2 ? "destroyed " + clockAt(u.goneAt).replace("  ", " ") : u.how == 1 ? "broke " + clockAt(u.brokeAt).replace("  ", " ") : quiet ? "not engaged" : "held";
            String cost = fmt(u.kills) + " zombies destroyed, " + fmt(u.losses) + " of " + fmt(u.start) + " lost" + (u.how > 0 ? ". Why: " + u.why + "." : ".");
            y = townLine(g, u.name, status, u.how > 0 ? Ui.ACCENT : quiet ? Ui.DIM : Ui.GOOD, cost, y, m, W);
        }
        return y;
    }

    // ------------------------------------------------------------------ personal bests

    /** A game time span ("3h 20m", "2d 5h"), from game minutes. */
    static String duration(float minutes) {
        int h = (int) (minutes / 60), mins = (int) (minutes % 60);
        if (h >= 24) return (h / 24) + "d " + (h % 24) + "h";
        return h + "h " + mins + "m";
    }

    int losses() {
        return w.stats.civDeaths + w.stats.armedDeaths[Ents.COP] + w.stats.armedDeaths[Ents.SOLDIER];
    }

    /** Keeps the best result for this challenge: fewest lives lost, fastest containment (only finished games count). */
    void recordBest() {
        if (w == null || replay != null || tut.owns(w)) return;
        boolean finished = w.roles.containedAt >= 0 || (w.ended && w.won);
        if (!finished) return;
        String key = "best." + challengeCodeOf(w);
        String[] old = pf.pref(key, "").split(",");
        int bestLoss = Integer.MAX_VALUE;
        float bestTime = Float.MAX_VALUE;
        if (old.length == 2) {
            try {
                bestLoss = Integer.parseInt(old[0]);
                bestTime = Float.parseFloat(old[1]);
            } catch (NumberFormatException ignored) {
            }
        }
        float t = w.roles.containedAt >= 0 ? w.roles.containedAt : (float) w.time;
        int loss = losses();
        // the best game, kept whole: fewest lives lost, and the faster of two equal ones (never the losses of one
        // game with the time of another)
        if (loss < bestLoss || loss == bestLoss && t < bestTime) {
            pf.setPref(key, loss + "," + t);
            // at the end the end card says it (a note in the middle would cover the card)
            bestWorld = w;
            if (!w.ended) toast("A personal best for this challenge");
        }
    }

    // ------------------------------------------------------------------ results to compare with friends

    // ------------------------------------------------------------------ long presses: the quick menu, tooltips; the box

    /** A long press is under way: its menu or tooltip is up, and letting go doesn't tap. */
    private boolean held;
    /** The button whose name a tap-and-hold is showing, or null. */
    String tipId;
    /** The quick menu is open, at this point on the screen. */
    boolean quickOpen;
    float quickSX, quickSY;
    /** The Order tool's box: the next drag draws it; being drawn now, from (boxX0, boxY0) to (boxX1, boxY1). */
    boolean boxMode, boxing;
    float boxX0, boxY0, boxX1, boxY1;
    /** Fast-forward until the next thing that happens (any alert), then back to 1x. */
    boolean skipToEvent;
    static final long HOLD_MS = 550;

    /** Each frame: a finger held still long enough opens the quick menu (on the map) or names the button (on a button). */
    private void longPress(Gfx g) {
        if (boxing && screen == S_PLAY) {
            float x0 = Math.min(boxX0, boxX1), y0 = Math.min(boxY0, boxY1), bw = Math.abs(boxX1 - boxX0), bh = Math.abs(boxY1 - boxY0);
            g.color(0x302F6FDC);
            g.fillRect(x0, y0, bw, bh);
            g.color(0xFF8FB8FF);
            g.strokeRect(x0, y0, bw, bh, ui.dp(1.5f));
        }
        if (pointers != 1 || moved || pinched || held || gestActive != null || joyPtr >= 0 || boxing) return;
        if (System.currentTimeMillis() - downT < HOLD_MS) return;
        holdNow();
    }

    /** The finger has been held still: what it's on decides (tests call this rather than wait). */
    void holdNow() {
        if (toUi) {
            String id = ui.pressed;
            if (id == null || id.length() == 0 || id.startsWith("qm:") || ui.labelOf(id) == null) return;
            tipId = id;
            held = true;
            if (settings.vibrate) pf.vibrate(10);
            return;
        }
        if (screen != S_PLAY || w == null || replay != null || brushTool() || drawer != 0 || pickOpts != null || askQ != null || w.surv.enabled) return;
        openQuick(downX, downY);
        held = true;
    }

    /** Opens the quick menu at a point on the screen. */
    void openQuick(float sx, float sy) {
        quickOpen = true;
        quickSX = sx;
        quickSY = sy;
        if (settings.vibrate) pf.vibrate(15);
    }

    private boolean hasTool(String t) {
        for (String s : tools()) if (s.equals(t)) return true;
        return false;
    }

    /** What the quick menu offers here, by the role's tools: {id, label, icon}. */
    java.util.List<String[]> quickItems() {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        boolean police = hasTool("send") || hasTool("police") || (hasTool("orders") && nearestPolice(cam.toWorldX(quickSX), cam.toWorldY(quickSY)) != null);
        if (police) out.add(new String[]{"qm:police", "Send police", "police"});
        if (hasTool("strike")) out.add(new String[]{"qm:strike", "Strike", "strike"});
        if (hasTool("dead")) out.add(new String[]{"qm:paint", "Zombies", "dead"});
        if (hasTool("build")) out.add(new String[]{"qm:build", "Build", "build"});
        out.add(new String[]{"qm:look", "Look", "look"});
        out.add(new String[]{"qm:mark", "Bookmark", "town"});
        return out;
    }

    /** The nearest squad of police the player may order (null: none). */
    private Squads.Squad nearestPolice(float x, float y) {
        Squads.Squad best = null;
        float bd = Float.MAX_VALUE;
        for (Squads.Squad s : w.sq.list) {
            if (s == null || !s.alive || s.n == 0 || s.faction != Ents.COP || !w.roles.canOrder(s)) continue;
            float[] p = w.sq.where(s);
            float d = (p[0] - x) * (p[0] - x) + (p[1] - y) * (p[1] - y);
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best;
    }

    /** The quick menu: the common actions in a ring round the spot pressed; each goes through Actions as the tools do. */
    private void quickMenu(Gfx g) {
        int W = g.width(), H = g.height();
        java.util.List<String[]> items = quickItems();
        g.color(0x70000000);
        g.fillRect(0, 0, W, H);
        ui.area("qm:close", 0, 0, W, H);
        float r = ui.dp(78), bs = ui.dp(58);
        float cx = Math.max(freeL + r + bs / 2, Math.min(freeR - r - bs / 2, quickSX));
        float cy = Math.max(freeT + r + bs / 2, Math.min(freeB - r - bs / 2 - ui.dp(14), quickSY));
        // the spot itself
        g.color(0xFFFFFFFF);
        g.strokeCircle(quickSX, quickSY, ui.dp(10), ui.dp(2));
        g.fillCircle(quickSX, quickSY, ui.dp(3));
        int n = items.size();
        for (int k = 0; k < n; k++) {
            double a = -Math.PI / 2 + k * 2 * Math.PI / n;
            float bx = cx + (float) Math.cos(a) * r, by = cy + (float) Math.sin(a) * r;
            String[] it = items.get(k);
            boolean down = it[0].equals(ui.pressed);
            g.color(down ? 0xFF2F6FDC : 0xF0222B36);
            g.fillCircle(bx, by, bs / 2);
            g.color(0x40FFFFFF);
            g.strokeCircle(bx, by, bs / 2, ui.dp(1));
            Icons.draw(g, it[2], bx, by - ui.dp(6), ui.dp(20), Ui.TEXT);
            float ts = ui.dp(Ui.S);
            g.color(Ui.TEXT);
            g.textHalo(Ui.fit(g, it[1], bs + ui.dp(26), ts, true), bx, by + ui.dp(17), ts, Gfx.ALIGN_CENTER, true, 0xE0000000, ui.dp(2));
            ui.named(it[1]);
            ui.area(it[0], bx - bs / 2, by - bs / 2, bs, bs);
        }
        g.color(0xF0141A22);
        g.fillCircle(cx, cy, ui.dp(18));
        g.color(Ui.TEXT);
        g.text("✕", cx, cy + ui.dp(5), ui.dp(14), Gfx.ALIGN_CENTER, true);
        ui.named("Close");
        ui.area("qm:close", cx - ui.dp(18), cy - ui.dp(18), ui.dp(36), ui.dp(36));
        modal(cy - r - bs / 2, cy + r + bs / 2);
    }

    /** Carries out a quick-menu choice at a point on the screen (each world change through Actions). */
    void quickAct(String what, float sx, float sy) {
        float x = cam.toWorldX(sx), y = cam.toWorldY(sy);
        switch (what) {
            case "police": {
                if (!w.r.walkablePx(x, y)) {
                    toast("They can't go there");
                    return;
                }
                if (hasTool("send") && w.roles.target >= 0) {
                    Squads.Squad s = Actions.deploy(w, w.roles.target, sendTemplate, x, y);
                    if (s == null) toast("Nobody left at the station for that");
                    else {
                        ping(x, y);
                        toast(s.label + " on the way");
                    }
                    return;
                }
                Squads.Squad s = nearestPolice(x, y);
                if (s != null) {
                    Actions.order(w, s, x, y);
                    ping(x, y);
                    toast(Names.readable(s.name) + " on the way");
                } else if (hasTool("police")) {
                    Squads.Squad p = Actions.squad(w, "patrol", 4, x, y);
                    toast(p != null ? "4 officers placed" : "They can't stand there");
                } else toast("No police of yours to send");
                return;
            }
            case "strike":
                // aimed here; it lands when confirmed, as with the Strike tool
                tool = "strike";
                strikeMode = "air";
                view.aimX = x;
                view.aimY = y;
                view.aimR = 160;
                return;
            case "paint": {
                tool = "dead";
                int made = Actions.paint(w, x, y, brush, brushRadius(), zType);
                if (made == 0) toast("Zombies can't go there");
                return;
            }
            case "build":
                tool = "build";
                if (baseUi.on()) baseUi.build(x, y, false);
                else if (groundBuild()) Actions.build(w, buildKind(), x, y);
                else tap(sx, sy);
                return;
            case "look":
                tool = "look";
                inspect(sx, sy, x, y);
                return;
            default: {
                final float z = cam.zoom;
                final float fx = x, fy = y;
                int st = Tools.settlementAt(w, x, y);
                ask("Name this spot", st >= 0 ? "Near " + w.r.settlements.get(st).name : "Bookmark " + (marks.marks.size() + 1), new Platform.TextAnswer() {
                    public void answer(String text) {
                        if (text == null || text.trim().length() == 0) return;
                        marks.add(pf, text.trim(), fx, fy, z);
                        toast("Bookmarked: " + text.trim());
                    }
                });
            }
        }
    }

    /** The box was let go: your units inside it are picked together, and the next tap sends them all. */
    void boxSelect() {
        boxMode = false;
        float x0 = cam.toWorldX(Math.min(boxX0, boxX1)), x1 = cam.toWorldX(Math.max(boxX0, boxX1));
        float y0 = cam.toWorldY(Math.min(boxY0, boxY1)), y1 = cam.toWorldY(Math.max(boxY0, boxY1));
        java.util.List<Squads.Squad> in = squadsIn(x0, y0, x1, y1);
        group.clear();
        if (in.isEmpty()) {
            toast("No units of yours in the box");
            return;
        }
        group.addAll(in);
        inspSquad = in.get(0);
        inspFormation = null;
        orderMode = "move";
        tool = "orders";
        toast(in.size() == 1 ? Names.readable(inspSquad.name) + " picked: tap where to go" : in.size() + " units picked: tap where they all go");
    }

    /** The squads the player may order with someone inside a rectangle of the world. */
    java.util.List<Squads.Squad> squadsIn(float x0, float y0, float x1, float y1) {
        java.util.List<Squads.Squad> out = new java.util.ArrayList<Squads.Squad>();
        for (Squads.Squad s : w.sq.list) {
            if (s == null || !s.alive || s.n == 0 || !w.roles.canOrder(s)) continue;
            for (int k = 0; k < s.n; k++) {
                int i = s.mem[k];
                if (w.e.x[i] >= x0 && w.e.x[i] <= x1 && w.e.y[i] >= y0 && w.e.y[i] <= y1) {
                    out.add(s);
                    break;
                }
            }
        }
        return out;
    }

    /** A tap-and-hold on a button: its name in a bubble over it. */
    private void tooltip(Gfx g) {
        float[] r = ui.rect(tipId);
        String l = ui.labelOf(tipId);
        if (r == null || l == null) return;
        if (l.equals("✕")) l = "Close";
        float ts = ui.dp(Ui.M), pad = ui.dp(10);
        float tw = Math.min(g.width() - ui.dp(16), g.textWidth(l, ts, true) + pad * 2), th = ts * 1.3f + pad * 1.4f;
        float x = Math.max(ui.dp(8), Math.min(g.width() - tw - ui.dp(8), r[0] + r[2] / 2 - tw / 2));
        float y = r[1] - th - ui.dp(8);
        if (y < ui.dp(8)) y = r[1] + r[3] + ui.dp(8);
        g.color(0xF0F2F4F7);
        g.fillRoundRect(x, y, tw, th, ui.dp(8));
        g.color(0xFF141A22);
        g.text(Ui.fit(g, l, tw - pad * 2, ts, true), x + tw / 2, y + th / 2 + ts * 0.36f, ts, Gfx.ALIGN_CENTER, true);
    }

    /** While the game is paused on the map: a card of what can still be done. Returns the y above it. */
    private float pauseHints(Gfx g, float top) {
        String text = "Paused. Tap to look" + (hasTool("orders") ? ", give orders (they start on play)" : "")
                + (w.surv.enabled ? "." : ", or hold the map for quick actions.");
        float wdt = Math.min(stackX1 - stackX0 - ui.dp(16), ui.dp(440)), ts = ui.dp(Ui.M), pad = ui.dp(10);
        int lines = Math.min(3, Ui.lines(g, text, wdt - pad * 2 - ui.dp(64), ts));
        float bh = Math.max(ui.dp(44), lines * ts * 1.3f + pad * 2);
        float bx = (stackX0 + stackX1 - wdt) / 2, by = top - bh - ui.dp(8);
        g.color(0xE6141A22);
        g.fillRoundRect(bx, by, wdt, bh, ui.dp(10));
        g.color(Ui.ON);
        g.fillRoundRect(bx, by, ui.dp(4), bh, ui.dp(2));
        ui.wrap(text, bx + pad + ui.dp(4), by + pad + ts, wdt - pad * 2 - ui.dp(64), ts, Ui.TEXT, 3);
        ui.button("playpause", bx + wdt - ui.dp(62), by + (bh - ui.dp(34)) / 2, ui.dp(54), ui.dp(34), "▶", true, 14);
        keepHud(bx, by, bx + wdt, by + bh);
        return by;
    }

    // ------------------------------------------------------------------ following things with the camera

    /** Followed besides a person and a vehicle (Camera.follow, followVehicle): a ferry, a horde (its id) or a squad (its id); -1 none. */

    /** What a loaded save's camera followed, to take up once it plays (null: nothing pending). */
    String pendingFollow;

    /** Stops following anything. */
    void unfollow() {
        cam.follow = -1;
        cam.followVehicle = -1;
        cam.followFerry = -1;
        cam.followHorde = -1;
        cam.followSquad = -1;
    }

    /** Is anything followed? */
    boolean following() {
        return cam.follow >= 0 || cam.followVehicle >= 0 || cam.followFerry >= 0 || cam.followHorde >= 0 || cam.followSquad >= 0;
    }

    /** What's followed, as text kept with a save ("v:12", "h:3"...; "" for nothing). */
    String followSpec() {
        if (cam.follow >= 0) return "e:" + cam.follow;
        if (cam.followVehicle >= 0) return "v:" + cam.followVehicle;
        if (cam.followFerry >= 0) return "f:" + cam.followFerry;
        if (cam.followHorde >= 0) return "h:" + cam.followHorde;
        if (cam.followSquad >= 0) return "s:" + cam.followSquad;
        return "";
    }

    /** Follows what a spec names, if it's still there. */
    void applyFollow(String spec) {
        if (spec == null || spec.length() < 3 || w == null) return;
        int k;
        try {
            k = Integer.parseInt(spec.substring(2));
        } catch (NumberFormatException e) {
            return;
        }
        unfollow();
        switch (spec.charAt(0)) {
            case 'e': if (k < w.e.top && w.e.loc[k] != Ents.NONE) cam.follow = k; break;
            case 'v': if (k < w.veh.top && w.veh.state[k] != Vehicles.V_NONE) cam.followVehicle = k; break;
            case 'f': if (w.ferries != null) cam.followFerry = k; break;
            case 'h': cam.followHorde = k; break;
            case 's': cam.followSquad = k; break;
            default:
        }
    }

    /** The point followed now (null: nothing, or it's gone). */
    float[] followPoint() {
        if (cam.followFerry >= 0 && w.ferries != null) return w.ferries.position(cam.followFerry);
        if (cam.followHorde >= 0) {
            for (Strategic.Horde h : w.strat.hordes) if (h.id == cam.followHorde && h.alive && h.count > 0) return new float[]{h.x, h.y};
            cam.followHorde = -1;
            toast("The horde you followed is gone");
            return null;
        }
        if (cam.followSquad >= 0) {
            Squads.Squad s = cam.followSquad < w.sq.list.size() ? w.sq.get(cam.followSquad) : null;
            if (s == null || !s.alive || s.n == 0) {
                cam.followSquad = -1;
                return null;
            }
            float x = 0, y = 0;
            for (int k = 0; k < s.n; k++) {
                x += w.e.x[s.mem[k]];
                y += w.e.y[s.mem[k]];
            }
            return new float[]{x / s.n, y / s.n};
        }
        return null;
    }

    /** The world in which this play set a personal best (the end card shows a badge for it). */
    World bestWorld;

    String playerName() {
        return pf.pref("playerName", "You");
    }

    /** This game's result as a code: the challenge, who, the lives lost, how long, finished or not, and a check. */
    String resultCode() {
        String name = playerName().replace("~", "-");
        boolean done = w.roles.containedAt >= 0 || (w.ended && w.won);
        int minutes = (int) (w.roles.containedAt >= 0 ? w.roles.containedAt : w.time);
        return resultCodeFor(challengeCodeOf(w), name, losses(), minutes, done);
    }

    static String resultCodeFor(String challenge, String name, int losses, int minutes, boolean done) {
        String body = challenge + "~" + name + "~" + losses + "~" + minutes + "~" + (done ? 1 : 0);
        return "ZC2R~" + body + "~" + check(MINUTES + body);
    }

    /**
     * Codes made since 1.3 count minutes and say so in their check (it's worked out over this and the body); 1.2's
     * counted hours and its check is over the body alone.
     */
    private static final String MINUTES = "m~";

    /** A 1.2 result code (its time in hours, checked the old way) in today's form; null if it isn't one. */
    static String upgradeResultCode(String code) {
        String[] p = code.trim().split("~");
        if (p.length != 7 || !p[0].equals("ZC2R")) return null;
        String body = p[1] + "~" + p[2] + "~" + p[3] + "~" + p[4] + "~" + p[5];
        if (check(MINUTES + body).equals(p[6]) || !check(body).equals(p[6])) return null;
        try {
            return resultCodeFor(p[1], p[2], Integer.parseInt(p[3]), Integer.parseInt(p[4]) * 60, p[5].equals("1"));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String check(String body) {
        long h = 1469598103934665603L;
        for (int i = 0; i < body.length(); i++) h = (h ^ body.charAt(i)) * 1099511628211L;
        return Long.toString(Math.abs(h % 1679616L), 36);
    }

    /** Adds a friend's result code; false if it's mistyped or for another challenge. */
    boolean addResult(String code) {
        String old = upgradeResultCode(code);
        if (old != null) code = old;
        String[] p = code.trim().split("~");
        if (p.length != 7 || !p[0].equals("ZC2R")) return false;
        String body = p[1] + "~" + p[2] + "~" + p[3] + "~" + p[4] + "~" + p[5];
        if (!check(MINUTES + body).equals(p[6])) return false;
        try {
            Integer.parseInt(p[3]);
            Integer.parseInt(p[4]);
        } catch (NumberFormatException e) {
            return false;
        }
        String key = "friends." + p[1];
        String list = pf.pref(key, "");
        String entry = p[2] + "," + p[3] + "," + p[4] + "," + p[5];
        // one entry per name: the newest
        StringBuilder sb = new StringBuilder();
        for (String e : list.split(";")) if (e.length() > 0 && !e.startsWith(p[2] + ",")) sb.append(e).append(';');
        sb.append(entry);
        pf.setPref(key, sb.toString());
        return true;
    }

    /** Everyone's results on a challenge, you included (your best), best first: finished, then fewest lost, then fastest. */
    java.util.List<String[]> board(String challenge) {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        for (String e : pf.pref("friends." + challenge, "").split(";")) {
            String[] f = e.split(",");
            if (f.length == 4) out.add(f);
        }
        String[] b = pf.pref("best." + challenge, "").split(",");
        if (b.length == 2) {
            try {
                out.add(new String[]{playerName(), b[0], "" + (int) Float.parseFloat(b[1]), "1"});
            } catch (NumberFormatException ignored) {
            }
        }
        java.util.Collections.sort(out, new java.util.Comparator<String[]>() {
            public int compare(String[] a, String[] c) {
                if (!a[3].equals(c[3])) return c[3].compareTo(a[3]);
                int la = Integer.parseInt(a[1]), lc = Integer.parseInt(c[1]);
                if (la != lc) return la < lc ? -1 : 1;
                return Integer.parseInt(a[2]) - Integer.parseInt(c[2]);
            }
        });
        return out;
    }

    String bestText(String code) {
        String[] v = pf.pref("best." + code, "").split(",");
        if (v.length != 2) return null;
        try {
            return "Your best: " + WorldView.people(Integer.parseInt(v[0])) + " lives lost, over in " + duration(Float.parseFloat(v[1]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void series(Gfx g, int[] v, float[] t, int n, int max, float x, float y, float w2, float h, int color, float t0, float span) {
        g.color(color);
        float px0 = -1, py0 = 0;
        for (int i = 0; i < n; i++) {
            if (v[i] < 0) {
                // not known (a sample from an older save)
                px0 = -1;
                continue;
            }
            float px1 = x + w2 * (t[i] - t0) / span, py1 = y + h - v[i] / (float) max * h;
            if (px0 >= 0) g.line(px0, py0, px1, py1, ui.dp(1.8f));
            px0 = px1;
            py0 = py1;
        }
    }

    // ------------------------------------------------------------------ buttons

    void onButton(String id) {
        pf.playSound("click", 0.4f, 0); // (the mixer applies the sound setting)
        if (id.length() == 0) return;
        if (askQ == null && pickTap(id)) return;
        if (askQ == null && drawerTap(id)) return;
        if (askQ != null) {
            // a question is open: only its two answers do anything
            String act = askAct;
            if (id.equals("ask:yes")) {
                askQ = null;
                asked = true;
                onButton(act);
                asked = false;
            } else if (id.equals("ask:no")) askQ = null;
            return;
        }
        if (!asked && needsAsk(id)) return;
        if (id.startsWith("sv:")) {
            if (w != null && replay == null && w.surv.enabled) survButton(id);
            return;
        }
        if (id.startsWith("tut:")) {
            tut.onButton(id);
            return;
        }
        if (id.startsWith("ops:") || id.startsWith("ct:")) {
            opsUi.onButton(id);
            return;
        }
        if (id.startsWith("pl:")) {
            planUi.onButton(id);
            return;
        }
        if (id.startsWith("dec:")) {
            Stakes.Card c = w == null ? null : w.stakes.card;
            if (c != null && replay == null) {
                Actions.decide(w, c.id, Integer.parseInt(id.substring(4)));
                if (cardPaused) paused = false;
                cardPaused = false;
            }
            return;
        }
        switch (id) {
            case "new": screen = S_NEW; ngStep = 0; resetScroll(); return;
            case "ngplan": ngPlan = !ngPlan; return;
            case "play":
                // quick start: the first sandbox, its own role, the map chosen last (or the default)
                ngMode = 0;
                ngScenario = 0;
                ngRole = -1;
                start();
                return;
            case "replays": back = screen; screen = S_REPLAYS; resetScroll(); return;
            case "editor": dir.openEditor(); return;
            case "role": {
                final int[] rs = rolesFor(chosenScenario());
                int cur = chosenRole(), idx = 0;
                String[] names = new String[rs.length];
                for (int i = 0; i < rs.length; i++) {
                    if (rs[i] == cur) idx = i;
                    names[i] = Roles.NAMES[rs[i]];
                }
                openPick("Play as", names, idx, new Pick() {
                    public void pick(int k) {
                        ngRole = rs[k];
                    }
                });
                return;
            }
            case "code":
                ask("A challenge code (map, seed, scenario, role)", challengeCode(), new Platform.TextAnswer() {
                    public void answer(String text) {
                        if (applyCode(text)) toast(codeNote != null ? codeNote : "Challenge loaded");
                        else toast("That code doesn't look right");
                    }
                });
                return;
            case "players": back = S_PAUSE; screen = S_PLAYERS; return;
            case "shareresult":
                if (pf.pref("playerName", null) == null) {
                    ask("Your name (shown to friends with your result)", "", new Platform.TextAnswer() {
                        public void answer(String text) {
                            String n = text.trim().replace(",", " ").replace(";", " ").replace("~", "-");
                            pf.setPref("playerName", n.length() == 0 ? "Player" : n.length() > 16 ? n.substring(0, 16) : n);
                            ask("Your result: send this code to a friend", resultCode(), null);
                        }
                    });
                } else ask("Your result: send this code to a friend", resultCode(), null);
                return;
            case "addresult":
                ask("A friend's result code", "", new Platform.TextAnswer() {
                    public void answer(String text) {
                        toast(addResult(text) ? "Result added" : "That code doesn't look right");
                    }
                });
                return;
            case "handover":
                paused = true;
                handTo = (w.roles.current + 1) % w.roles.players;
                screen = S_HANDOFF;
                return;
            case "takeover": {
                Actions.switchPlayer(w, handTo);
                float[] p = w.roles.focusOf(handTo);
                cam.follow = w.roles.current == 0 && w.playerEnt >= 0 ? w.playerEnt : -1;
                cam.flyTo(p[0], p[1], p[2]);
                inspSquad = null;
                inspFormation = null;
                closeInspector();
                tool = w.roles.role == Roles.GOD ? "look" : "orders";
                screen = S_PLAY;
                paused = false;
                return;
            }
            case "pl:back":
                // not yet: the game stays paused, in the pause menu, until someone takes over or resumes
                paused = true;
                screen = S_PAUSE;
                toast("Paused: Player " + (handTo + 1) + " hasn't taken over");
                return;
            case "errmenu": clearError(); return;
            case "olddelete": {
                String base = tooOld.endsWith(".sav") ? tooOld.substring(0, tooOld.length() - 4) : tooOld;
                pf.delete(tooOld);
                pf.setPref("info." + base, "");
                clearError();
                toast("Deleted");
                return;
            }
            case "sharecode":
                ask("This game's challenge code: share it", challengeCodeOf(w), new Platform.TextAnswer() {
                    public void answer(String text) {
                    }
                });
                return;
            case "savereplay": dir.saveReplay(); return;
            case "timelapse": back = screen; screen = S_TIMELAPSE; dir.openTimelapse(); return;
            case "resume":
                if (menuCam && screen == S_MENU) {
                    cam.cx = keptX;
                    cam.cy = keptY;
                    cam.zoom = keptZ;
                }
                menuCam = false;
                if (w != null) screen = S_PLAY;
                paused = w != null && w.ended;
                if (w != null && !w.ended && replay == null) toast(situation());
                return;
            case "continue": loadFrom("autosave.sav"); return;
            case "loadcancel": if (screen == S_LOADING) cancelLoading(); return;
            case "load":
            case "loadp": saving = false; back = screen; screen = S_SLOTS; return;
            case "save": saving = true; back = S_PAUSE; screen = S_SLOTS; return;
            case "settings": back = screen; screen = S_SETTINGS; resetScroll(); return;
            case "help": back = screen; screen = S_HELP; resetScroll(); return;
            case "notes": back = screen; screen = S_NOTES; resetScroll(); return;
            case "quit": pf.exit(); return;
            case "back":
                if (screen == S_SETTINGS) {
                    settings.save(pf);
                    applySettings();
                }
                screen = screen == S_NEW ? S_MENU : back == S_PLAY ? S_PAUSE : back;
                resetScroll();
                return;
            case "start": start(); return;
            case "stakes":
                openPick("Difficulty", STAKES_CHOICES, ngStakes(), new Pick() {
                    public void pick(int k) {
                        ngStakesPick = k;
                    }
                });
                return;
            case "ngnext": ngStep = Math.min(4, ngStep + 1); resetScroll(); return;
            case "ngprev": ngStep = Math.max(0, ngStep - 1); resetScroll(); return;
            case "retry": paused = false; start(); return;
            case "otherrole": autosave(); screen = S_NEW; ngStep = 2; resetScroll(); return;
            case "scorecard": scoreOpen = !scoreOpen; return;
            case "preset": {
                // the made-up countries, then the real places (bundled and imported: RealMap)
                final java.util.List<RealMap.Entry> real = RealMap.list();
                final int np = Data.presetCount();
                String[] names = new String[np + real.size()];
                int cur = ngPreset;
                for (int k = 0; k < np; k++) names[k] = Data.presetName(k);
                for (int k = 0; k < real.size(); k++) {
                    names[np + k] = "Real place: " + real.get(k).label();
                    if (ngReal() && real.get(k).id == ngSeed) cur = np + k;
                }
                openPick("Map type", names, cur, new Pick() {
                    public void pick(int k) {
                        if (k >= np) {
                            ngPreset = RealMap.PRESET;
                            ngSeed = real.get(k - np).id;
                            ngNational = 0;
                        } else {
                            if (ngReal()) ngSeed = ngSeed % 1000000;
                            ngPreset = k;
                        }
                    }
                });
                return;
            }
            case "size": {
                final java.util.ArrayList<Integer> idx = new java.util.ArrayList<Integer>();
                java.util.ArrayList<String> names = new java.util.ArrayList<String>();
                int cur = -1;
                for (int k = 0; k < Nation.SIZES.length; k++) {
                    if (!sizeOffered(k)) continue;
                    if (k == ngSize && ngNational <= 0) cur = idx.size();
                    idx.add(k);
                    names.add(Nation.SIZE_NAMES[k] + " " + Math.round(Nation.SIZES[k] / Nation.KM) + " km");
                }
                openPick("Map size", names.toArray(new String[0]), cur, new Pick() {
                    public void pick(int k) {
                        if (ngReal()) {
                            // a size is for a made-up country: back to the first of those
                            ngPreset = 0;
                            ngSeed = ngSeed % 1000000;
                        }
                        ngNational = 0;
                        ngSize = idx.get(k);
                    }
                });
                return;
            }
            case "seed":
                if (ngReal()) {
                    toast("A real place has only its one map: pick a country under Map type for another");
                    return;
                }
                ngSeed =(ngSeed * 1103515245L + 12345L + System.nanoTime()) % 1000000L; if (ngSeed < 0) ngSeed = -ngSeed; return;
            case "pause": screen = S_PAUSE; pauseMore = false; topInfo = false; return;
            case "playpause": paused = !paused; return;
            case "undo:show": undoShowT = 4; return;
            case "radio:more": radioOpen = !radioOpen; return;
            case "undo": {
                String what = w != null && replay == null ? Actions.undo(w) : null;
                toast(what != null ? "Undone: " + what : "Nothing to undo");
                undoShowT = what != null && Actions.undoLabel(w) != null ? 3 : 0;
                undoSeen = w == null ? null : Actions.undoLabel(w);
                undoSeenN = w == null ? 0 : w.undo.size();
                return;
            }
            case "topinfo": topInfo = !topInfo; return;
            case "pmore": pauseMore = !pauseMore; return;
            case "speed": {
                String[] names = new String[maxSpeedIdx() + 1];
                for (int k = 0; k < names.length; k++) names[k] = speedName(k);
                openPick("Game speed", names, speedIdx, new Pick() {
                    public void pick(int k) {
                        skipping = false;
                        speedIdx = k;
                        paused = false;
                        achieved = 0;
                        if (!tut.active && replay == null) pf.setPref("lastSpeed", "" + k);
                    }
                });
                return;
            }
            case "skip":
                if (skipping) {
                    skipping = false;
                    speedIdx = 0;
                } else if (deadNear(SKIP_SAFE)) toast("Not with zombies this close");
                else {
                    skipping = true;
                    paused = false;
                    achieved = 0;
                }
                return;
            case "report": back = screen == S_PAUSE ? S_PAUSE : S_PLAY; screen = S_REPORT; resetScroll(); recordBest(); return;
            case "radio": back = S_PAUSE; screen = S_RADIO; resetScroll(); return;
            case "shot": screenshot(); return;
            case "hideui": hideUi = true; screen = S_PLAY; return;
            case "showui": hideUi = false; return;
            case "tomenu": autosave(); screen = S_MENU; return;
            case "watch": recordBest(); paused = false; ended = true; Actions.watch(w); return;
            case "minimap": {
                float k = w.r.px() / mmS;
                cam.follow = -1;
                cam.flyTo((upX - mmX) * k, (upY - mmY) * k, cam.zoom);
                return;
            }
            case "curfew": Actions.curfew(w, !w.gov.curfew); return;
            case "n:alert":
                if (w.gov.level >= Gov.LEVELS.length - 1) toast("Already at " + ALERT_PLAIN[w.gov.level]);
                else Actions.level(w, w.gov.level + 1);
                return;
            case "n:lower": if (w.gov.level > 0) Actions.level(w, w.gov.level - 1); return;
            // lifting martial law goes back to a state of emergency; ending mobilisation back to martial law
            case "n:martial": Actions.level(w, w.gov.level < 3 ? 3 : 2); return;
            case "n:mobilise": Actions.level(w, w.gov.level < 4 ? 4 : 3); return;
            case "n:ferries":
                if (w.ferries == null) return;
                Actions.ferries(w, !w.ferries.allClosed());
                toast(w.ferries.allClosed() ? "The ferries are stopped" : "The ferries are running again");
                return;
            case "n:airport":
                Actions.airport(w, !w.services.airportClosed);
                toast(w.services.airportClosed ? "The airport is closed to civilian flights" : "The airport is open again");
                return;
            case "m:jump": mapToggle(); return;
            case "aim:go": fireAimed(); return;
            case "aim:no": view.aimX = -1; return;
            case "legend": legendOpen = !legendOpen; return;
            case "statsp": statsOpen = !statsOpen; pf.setPref("statsOpen", "" + statsOpen); return;
            case "alertgo":
                if (alertText != null) {
                    cam.follow = -1;
                    cam.flyTo(alertX, alertY, Math.max(cam.zoom, w.strategic ? 0.12f : 0.35f));
                    alertShow = 0;
                }
                return;
            case "alertx": alertShow = 0; return;
            case "rolesheet": roleSheet = true; scroller("roles").set(0); return;
            case "rolesheet:close": roleSheet = false; return;
            case "golive": cam.follow = -1; cam.flyTo(startX, startY, Math.max(cam.zoom, 0.6f)); return;
            case "o:release": Actions.release(w, inspSquad); inspSquad = null; return;
            case "o:frelease":
                if (inspFormation != null) toast(Forces.shortName(inspFormation) + ": the general commands it");
                Actions.releaseFormation(w, inspFormation);
                inspFormation = null;
                return;
            case "o:ftake":
                // taking it back: it holds where it is, under your command, until you send it somewhere
                if (inspFormation != null && inspFormation.alive) {
                    Actions.formation(w, inspFormation, inspFormation.hq.x, inspFormation.hq.y);
                    toast(Forces.shortName(inspFormation) + " waits for your orders");
                    tool = "orders";
                }
                return;
            case "o:general":
                Actions.generalCommands(w, !w.forces.generalCommands);
                return;
            case "o:fdone": inspFormation = null; fpMode = 0; return;
            case "pc:cordon": Actions.precinctCordon(w, !w.roles.cordon); return;
            case "pc:evac": Actions.precinctEvac(w, !w.roles.districtEvac); return;
            case "o:home":
                if (inspSquad != null && groupOf(inspSquad) > 1) {
                    for (Squads.Squad g : group) if (g.alive) Actions.home(w, g);
                    toast(groupOf(inspSquad) + " squads sent home");
                } else Actions.home(w, inspSquad);
                return;
            case "o:group": {
                if (inspSquad == null) return;
                if (groupOf(inspSquad) > 1) {
                    group.clear();
                    toast("Just " + Names.readable(inspSquad.name) + " now");
                    return;
                }
                group.clear();
                group.addAll(Actions.groupNear(w, inspSquad, 1600));
                for (int k = group.size() - 1; k >= 0; k--) if (!w.roles.canOrder(group.get(k))) group.remove(k);
                toast(group.size() > 1 ? group.size() + " squads selected: tap the map to move them all" : "No other squads of yours nearby");
                return;
            }
            case "o:mount":
                if (inspSquad != null && !Actions.mount(w, inspSquad, true)) toast("No vehicle to mount up in");
                return;
            case "o:dismount": if (inspSquad != null) Actions.mount(w, inspSquad, false); return;
            case "o:go": {
                if (inspSquad == null || routePts.size() < 2) return;
                float[] pts = new float[routePts.size()];
                for (int k = 0; k < pts.length; k++) pts[k] = routePts.get(k);
                Actions.route(w, inspSquad, pts);
                routePts.clear();
                orderMode = "move";
                toast(Names.readable(inspSquad.name) + " on the route");
                return;
            }
            case "o:undo":
                if (routePts.size() >= 2) {
                    routePts.remove(routePts.size() - 1);
                    routePts.remove(routePts.size() - 1);
                }
                return;
            case "vo:drive":
                if (ordVeh >= 0) {
                    boolean on = !w.orders.drives(ordVeh);
                    Actions.drive(w, on ? ordVeh : -1);
                    cam.followVehicle = on ? ordVeh : -1;
                    cam.follow = -1;
                    if (on) toast("Drive with the stick");
                }
                return;
            case "vo:done":
                if (ordVeh >= 0 && w.orders.drives(ordVeh)) Actions.drive(w, -1);
                ordVeh = -1;
                return;
            case "vo:4":
                if (ordVeh >= 0) {
                    Actions.vehicleOrder(w, ordVeh, Orders.VO_RETURN, 0, 0);
                    toast(w.veh.type(ordVeh).name + " returning");
                    ordVeh = -1;
                }
                return;
            case "fp:3":
            case "fp:5":
                if (inspFormation != null && inspFormation.alive) {
                    int fp = id.equals("fp:3") ? Orders.FP_WITHDRAW : Orders.FP_DIGIN;
                    if (Actions.posture(w, inspFormation, fp, inspFormation.hq.x, inspFormation.hq.y)) toast(inspFormation.name + ": " + Orders.FP_NAMES[fp].toLowerCase());
                    else toast("It can't do that from here");
                    fpMode = 0;
                }
                return;
            case "i:vorders":
                ordVeh = inspVeh;
                vehMode = Orders.VO_GO;
                inspSquad = null;
                inspFormation = null;
                closeInspector();
                tool = "orders";
                return;
            case "i:drive": {
                int v = inspVeh;
                closeInspector();
                if (v >= 0 && Actions.drive(w, v)) {
                    ordVeh = v;
                    tool = "orders";
                    cam.followVehicle = v;
                    cam.follow = -1;
                    toast("Drive with the stick");
                }
                return;
            }
            case "i:possess": {
                int i = inspEnt;
                closeInspector();
                if (i >= 0 && Actions.possess(w, i)) {
                    cam.follow = i;
                    cam.followVehicle = -1;
                    cam.flyTo(w.e.x[i], w.e.y[i], Math.max(cam.zoom, 1.0f));
                    toast("Move with the stick; Release gives them back");
                } else toast("You can't take them over");
                return;
            }
            case "letgo":
                if (w.orders.possessing) {
                    Actions.possess(w, -1);
                    cam.follow = -1;
                }
                if (w.orders.driven >= 0) {
                    Actions.drive(w, -1);
                    cam.followVehicle = -1;
                }
                return;
            case "rules": rulesSheet = true; return;
            case "rules:close": rulesSheet = false; return;
            case "rules:reset":
                for (int k = 0; k < Rules.KEYS; k++) {
                    if (screen == S_NEW) ngRules[k] = Rules.DEFAULTS[k];
                    else if (w != null) Actions.rule(w, k, Rules.DEFAULTS[k]);
                }
                return;
            case "cl:town": eraseMode = eraseMode.equals("town") ? "brush" : "town"; return;
            case "cl:wrecks": toast(fmt(Actions.clear(w, Tools.CLEAR_WRECKS, -1)) + " wrecks towed away"); return;
            case "cl:blood": Actions.clear(w, Tools.CLEAR_BLOOD, -1); toast("Blood and bodies cleared"); return;
            case "cl:barricades": toast(fmt(Actions.clear(w, Tools.CLEAR_BARRICADES, -1)) + " barricades, walls and defences taken down"); return;
            case "cl:everyone": Actions.clear(w, Tools.CLEAR_EVERYONE, -1); toast("Cleared: zombies removed, everyone else indoors"); return;
            case "i:quar": Actions.quarantine(w, inspSettle, !w.roles.quarantined(inspSettle)); return;
            case "i:army": Actions.requestArmy(w, inspSettle); return;
            case "i:close": closeInspector(); inspFormation = null; return;
            case "fy:stop": case "fy:run": case "fy:cmd": case "fy:route": case "fy:block": {
                Ferries fe = w.ferries;
                int fi = inspFerry;
                if (fe == null || fi < 0) return;
                if (id.equals("fy:stop")) Actions.ferry(w, fi, Actions.FERRY_STOP, 0);
                else if (id.equals("fy:run")) Actions.ferry(w, fi, Actions.FERRY_RUN, 0);
                else if (id.equals("fy:cmd")) Actions.ferry(w, fi, Actions.FERRY_COMMANDEER, fe.islandEnd(fi));
                else if (id.equals("fy:block")) Actions.ferry(w, fi, Actions.FERRY_BLOCKADE, fe.blockade ? 0 : 1);
                else toast(Boolean.TRUE.equals(Actions.ferry(w, fi, Actions.FERRY_REROUTE, fe.reroute[fi] >= 0 ? -1 : fe.rerouteChoice(fi))) ? "Rerouted" : "No way over the water there");
                return;
            }
            case "i:fcommand": tool = "orders"; return;
            case "qm:close": quickOpen = false; return;
            case "qm:police": case "qm:strike": case "qm:paint": case "qm:build": case "qm:look": case "qm:mark":
                quickOpen = false;
                quickAct(id.substring(3), quickSX, quickSY);
                return;
            case "o:box":
                boxMode = !boxMode;
                if (boxMode) toast("Drag a box over your units");
                return;
            case "o:boxclear": group.clear(); inspSquad = null; return;
            case "nextevent":
                if (skipToEvent) {
                    skipToEvent = false;
                    speedIdx = 0;
                } else {
                    skipToEvent = true;
                    paused = false;
                    speedIdx = maxSpeedIdx();
                    achieved = 0;
                    toast("Skipping ahead to the next thing that happens");
                }
                return;
            case "ix:hold": {
                Squads.Squad s = inspSquad;
                if (s != null && s.alive && s.n > 0) {
                    float[] c = w.sq.where(s);
                    Actions.order(w, s, c[0], c[1]);
                    toast(Names.readable(s.name) + ": holding here");
                }
                return;
            }
            case "ix:retreat": {
                Squads.Squad s = inspSquad;
                if (s != null && s.home >= 0 && s.home < w.r.facilities.size()) {
                    Region.Facility f = w.r.facilities.get(s.home);
                    if (Actions.fallBack(w, s, f.x, f.y)) {
                        ping(f.x, f.y);
                        toast(Names.readable(s.name) + ": falling back to " + f.name);
                    }
                }
                return;
            }
            case "ix:home":
                if (inspSquad != null) {
                    Actions.home(w, inspSquad);
                    toast(Names.readable(inspSquad.name) + ": going home");
                }
                return;
            case "ix:fsquad":
                if (inspSquad != null) {
                    boolean on = cam.followSquad == inspSquad.id;
                    unfollow();
                    if (!on) cam.followSquad = inspSquad.id;
                }
                return;
            case "ix:fferry": {
                boolean on = cam.followFerry == inspFerry;
                unfollow();
                if (!on) cam.followFerry = inspFerry;
                return;
            }
            case "ix:fhorde": {
                boolean on = cam.followHorde == inspHorde;
                unfollow();
                if (!on) cam.followHorde = inspHorde;
                return;
            }
            case "ix:curfew": Actions.curfew(w, !w.gov.curfew); toast(w.gov.curfew ? "Curfew: everyone indoors" : "Curfew lifted"); return;
            case "ix:vreturn":
                if (inspVeh >= 0 && Actions.vehicleOrder(w, inspVeh, Orders.VO_RETURN, w.veh.x[inspVeh], w.veh.y[inspVeh])) toast("Returning");
                return;
            case "i:follow": {
                boolean on = cam.follow == inspEnt;
                unfollow();
                if (!on) cam.follow = inspEnt;
                return;
            }
            case "i:followv": {
                boolean on = cam.followVehicle == inspVeh;
                unfollow();
                if (!on) cam.followVehicle = inspVeh;
                return;
            }
            case "i:squad":
                if (inspEnt >= 0 && w.e.squad[inspEnt] >= 0) inspSquad = w.sq.get(w.e.squad[inspEnt]);
                inspEnt = inspVeh = inspFac = inspSettle = -1;
                tool = "orders";
                return;
            case "i:evac":
                Actions.evac(w, inspSettle, !w.gov.evacuating(inspSettle));
                return;
            case "i:zoom": {
                Region.Settlement s = w.r.settlements.get(inspSettle);
                cam.flyTo(s.cx * 16f, s.cy * 16f, 0.35f);
                closeInspector();
                return;
            }
            default:
        }
        if (dir.onButton(id)) return;
        if (baseUi.onButton(id)) return;
        if (id.startsWith("ix:fp:") && inspFormation != null) {
            int p = Integer.parseInt(id.substring(6));
            Forces.Formation f = inspFormation;
            if (Actions.posture(w, f, p, f.hq.x, f.hq.y)) toast(Names.readable(f.name) + ": " + Orders.FP_NAMES[p].toLowerCase());
        } else if (id.startsWith("rsec:")) {
            int k = Integer.parseInt(id.substring(5));
            rsecOpen[k] = !rsecOpen[k];
        } else if (id.startsWith("ngstep:")) {
            ngStep = Integer.parseInt(id.substring(7));
            resetScroll();
        } else if (id.startsWith("mode:")) {
            ngMode = Integer.parseInt(id.substring(5));
            ngScenario = 0;
            ngRole = -1;
            resetScroll();
        } else if (id.startsWith("scen:")) {
            ngScenario = Integer.parseInt(id.substring(5));
            ngRole = -1;
        } else if (id.startsWith("tm:")) townMode = id.substring(3);
        else if (id.startsWith("cat:")) {
            String[] k = id.split(":");
            palCat.put(k[1], k[2]);
            // the first of the category is picked, so a tap places something of what's shown
            String[][] pal = palette();
            if (pal != null && pal.length > 1 && pal[pal.length - 1].length >= 2) onButton(pal[pal.length - 1][0]);
        } else if (id.startsWith("bd:") || id.startsWith("bu:") || id.startsWith("bv:")) buildItem = id;
        else if (id.startsWith("t:")) {
            placeTemplate = id.substring(2);
            placeVehicle = null;
        } else if (id.startsWith("om:")) {
            orderMode = id.substring(3);
            routePts.clear();
            cordonAX = -1;
        } else if (id.startsWith("st:")) {
            if (inspSquad != null) {
                int st = Integer.parseInt(id.substring(3));
                Actions.stance(w, inspSquad, st);
                toast(Names.readable(inspSquad.name) + ": " + Squads.STANCE_NAMES[st].toLowerCase());
            }
        } else if (id.startsWith("fp:")) fpMode = Integer.parseInt(id.substring(3));
        else if (id.startsWith("vo:")) vehMode = Integer.parseInt(id.substring(3));
        else if (id.startsWith("rule:")) {
            final int k = Integer.parseInt(id.substring(5));
            final boolean setup = screen == S_NEW || w == null;
            int[] cur = setup ? ngRules : w.rules.v;
            openPick(Rules.KEY_NAMES[k], Rules.CHOICES[k], cur[k], new Pick() {
                public void pick(int nv) {
                    if (setup) ngRules[k] = nv;
                    else if (w != null) Actions.rule(w, k, nv);
                }
            });
        }
        else if (id.startsWith("send:")) sendTemplate = id.substring(5);
        else if (id.startsWith("ov:")) view.overlay = Integer.parseInt(id.substring(3));
        else if (id.equals("o:build")) onButton("tool:build");
        else if (id.startsWith("tool:")) {
            String t = id.substring(5);
            if (t.equals("fire")) {
                // auto fire -> tap to aim (survival) -> hold fire -> auto fire
                if (w.surv.enabled && w.strat.playerFire && !w.surv.manual) {
                    Actions.survival(w, Survival.AIM, 1, 0);
                    toast("Tap a zombie to aim, then Fire");
                } else if (w.surv.enabled && w.surv.manual) {
                    Actions.survival(w, Survival.AIM, 0, 0);
                    Actions.fire(w, false);
                } else Actions.fire(w, !w.strat.playerFire);
                return;
            }
            tool = t;
            view.aimX = -1;
            closeInspector();
            if (!t.equals("orders")) inspSquad = null;
            if (t.equals("police") && (placeUnit == null || w.c.unit(placeUnit) == null || w.c.unit(placeUnit).kind != Content.COP)) { placeUnit = "patrol"; placeVehicle = null; placeTemplate = null; palCat.put(t, "units"); }
            if (t.equals("army") && (placeUnit == null || w.c.unit(placeUnit) == null || w.c.unit(placeUnit).kind != Content.SOLDIER)) { placeUnit = "rifleman"; placeVehicle = null; placeTemplate = null; palCat.put(t, "units"); }
            if (t.equals("build") && w.roles.role != Roles.GOD && !buildItem.startsWith("bd:")) buildItem = "bd:barricade";
            if (!t.equals("orders")) {
                ordVeh = -1;
                routePts.clear();
                cordonAX = -1;
            }
            if (t.equals("erase") && brush < 10) brush = 50;
        } else if (id.startsWith("z:")) {
            String z = id.substring(2);
            zType = z.equals("-1") ? -1 : content.ztype(z).index;
        } else if (id.startsWith("b:")) brush = Integer.parseInt(id.substring(2));
        else if (id.startsWith("u:")) {
            placeUnit = id.substring(2);
            placeVehicle = null;
        } else if (id.startsWith("v:")) placeVehicle = id.substring(2);
        else if (id.startsWith("s:")) strikeMode = id.substring(2);
        else if (id.equals("tw:pick")) openToolPick();
        else if (id.equals("ev:pick")) openEventPick();
        else if (id.startsWith("set:")) setting(id.substring(4));
        else if (id.startsWith("rolepick:")) {
            ngRole = Integer.parseInt(id.substring(9));
            roleSheet = false;
        } else if (id.startsWith("alert:")) {
            int k = Integer.parseInt(id.substring(6));
            for (Dispatch.Incident in : w.disp.incidents)
                if (in.id == k) {
                    cam.follow = -1;
                    cam.flyTo(in.x, in.y, Math.max(cam.zoom, 0.5f));
                }
        }
        else if (id.startsWith("addpl:")) {
            int r = Integer.parseInt(id.substring(6));
            if (Actions.addPlayer(w, r, cam.cx, cam.cy)) toast("Player " + w.roles.players + ": " + Roles.NAMES[r]);
            else toast("Can't add that player");
        } else if (id.startsWith("pl:") && !id.equals("pl:back")) {
            int k = Integer.parseInt(id.substring(3));
            if (k != w.roles.current) {
                handTo = k;
                paused = true;
                screen = S_HANDOFF;
            }
        }
        else if (id.equals("sl:new")) {
            ask("Name this save", w.r.name + ", " + w.clock().replace("  ", " "), new Platform.TextAnswer() {
                public void answer(String text) {
                    if (text == null || w == null) return;
                    String nid = Saves.newId(pf);
                    saveTo(nid);
                    Saves.rename(pf, nid, text.trim().length() == 0 ? w.r.name : text.trim());
                    screen = S_PAUSE;
                }
            });
        } else if (id.startsWith("sl:ren:")) {
            final String sid = id.substring(7);
            ask("Rename this save", Saves.name(pf, sid), new Platform.TextAnswer() {
                public void answer(String text) {
                    if (text != null && text.trim().length() > 0) Saves.rename(pf, sid, text.trim());
                }
            });
        } else if (id.startsWith("sl:del:")) {
            waitForSave();
            Saves.delete(pf, id.substring(7));
            toast("Deleted");
        } else if (id.startsWith("slot:")) {
            String n = id.substring(5);
            if (saving) {
                saveTo(n);
                screen = S_PAUSE;
            } else if (pf.exists(n + ".sav")) loadFrom(n + ".sav");
        } else if (id.startsWith("goto:")) {
            int i = Integer.parseInt(id.substring(5));
            if (i < w.news.log.size()) {
                News.Item it = w.news.log.get(i);
                cam.flyTo(it.x, it.y, Math.max(cam.zoom, 0.6f));
                cam.follow = -1;
                screen = S_PLAY;
            }
        }
    }

    /** A Settings row of several values: a dropdown of them all, and the choice saved and applied at once. */
    private void settingPick(final String k, String title, String[] names, int cur) {
        openPick(title, names, cur, new Pick() {
            public void pick(int v) {
                setValue(k, v);
                settings.save(pf);
                applySettings();
            }
        });
    }

    /** What the settings list is narrowed to (empty: every row). */
    String setQ = "";

    /** The presets: battery saver, best look, and everything back as it was when the game was new. */
    static final String[] PRESETS = {"Battery saver", "Best look", "Reset to defaults"};

    void applyPreset(int k) {
        Settings s = settings;
        if (k == 2) s.reset();
        else if (k == 0) {
            s.fpsCap = 30;
            s.effects = 0;
            s.lean3d = false;
            s.realistic = false;
            s.shake = false;
            s.autoDetail = true;
            s.maxIndividuals = Settings.MAX_OPTIONS[0];
        } else {
            s.fpsCap = 60;
            s.effects = 2;
            s.lean3d = true;
            s.realistic = true;
            s.blood = true;
            s.shake = true;
            s.maxIndividuals = Settings.MAX_OPTIONS[Settings.MAX_OPTIONS.length - 1];
        }
        s.save(pf);
        applySettings();
        toast(k == 2 ? "Settings back to how they started" : PRESETS[k] + " settings on");
    }

    /** Sets a Settings row of several values to its v-th choice (as listed in its dropdown). */
    void setValue(String k, int v) {
        Settings s = settings;
        switch (k) {
            case "sound": s.sound = v * 20; break;
            case "music": s.music = v * 25; break;
            case "autoslow": s.autoSlow = v; break;
            case "popups": s.popups = v; break;
            case "effects": s.effects = v; break;
            case "mapstyle": s.mapStyle = v; break;
            case "fps": s.fpsCap = v == 0 ? 30 : 60; break;
            case "ui": s.uiSize = v; break;
            case "threads": s.threads = v; break;
            case "max": s.maxIndividuals = Settings.MAX_OPTIONS[v]; break;
            default:
        }
    }

    void setting(String k) {
        Settings s = settings;
        switch (k) {
            case "search":
                ask("Find a setting", setQ, new Platform.TextAnswer() {
                    public void answer(String text) {
                        setQ = text == null ? "" : text.trim();
                        resetScroll();
                    }
                });
                return;
            case "presets":
                openPick("Presets", PRESETS, -1, new Pick() {
                    public void pick(int v) {
                        if (v == 2) {
                            askQ = "Put every setting back as it was when the game was new?";
                            askYes = "Reset";
                            askAct = "set:reset!";
                        } else applyPreset(v);
                    }
                });
                return;
            case "reset!": applyPreset(2); return;
            case "sound": settingPick(k, "Sound effects", new String[]{"Off", "20%", "40%", "60%", "80%", "100%"}, s.sound / 20); return;
            case "music": settingPick(k, "Music", new String[]{"Off", "25%", "50%", "75%", "100%"}, s.music / 25); return;
            case "lean3d": s.lean3d = !s.lean3d; break;
            case "realistic": s.realistic = !s.realistic; break;
            case "blood": s.blood = !s.blood; break;
            case "health": s.healthBars = !s.healthBars; break;
            case "names": s.names = !s.names; break;
            case "radio": s.radio = !s.radio; break;
            case "autoslow": settingPick(k, "Slow down when big things happen", Settings.AUTOSLOW_NAMES, s.autoSlow); return;
            case "popups": settingPick(k, "Pop-ups while playing", Settings.POPUP_NAMES, s.popups); return;
            case "minimap": s.minimap = !s.minimap; break;
            case "vibrate":
                s.vibrate = !s.vibrate;
                if (s.vibrate) pf.vibrate(40);
                break;
            case "mono": s.mono = !s.mono; break;
            case "captions": s.captions = !s.captions; break;
            case "unitnames": s.unitNames = !s.unitNames; break;
            case "cb": s.colourBlind = !s.colourBlind; break;
            case "shake": s.shake = !s.shake; break;
            case "effects": settingPick(k, "Effects", Settings.EFFECT_NAMES, s.effects); return;
            case "mapstyle": settingPick(k, "Map style", Settings.MAP_STYLE_NAMES, s.mapStyle); return;
            case "fps": settingPick(k, "Frame rate", Settings.FPS_NAMES, s.fpsCap == 30 ? 0 : 1); return;
            case "autodetail":
                s.autoDetail = !s.autoDetail;
                if (!s.autoDetail) watch.level = 0; // (the player's own detail back)
                watch.reset();
                break;
            case "debug": s.debug = !s.debug; break;
            case "tips": s.tips = !s.tips; break;
            case "gpu":
                s.gpu = !s.gpu;
                if (s.gpu) pf.setPref("gpuFailed", "false"); // let it try again
                toast("Takes effect when the game next starts");
                break;
            case "ui": settingPick(k, "Text and button size", Settings.SIZE_NAMES, s.uiSize); return;
            case "motion": s.reduceMotion = !s.reduceMotion; break;
            case "threads": settingPick(k, "CPU cores", new String[]{"Auto (" + s.simThreads() + ")", "1", "2", "3", "4"}, s.threads); return;
            case "max": {
                int idx = 0;
                String[] names = new String[Settings.MAX_OPTIONS.length];
                for (int i = 0; i < Settings.MAX_OPTIONS.length; i++) {
                    if (Settings.MAX_OPTIONS[i] == s.maxIndividuals) idx = i;
                    names[i] = WorldView.fmt(Settings.MAX_OPTIONS[i]);
                }
                settingPick(k, "People shown up close", names, idx);
                return;
            }
            default:
        }
        settings.save(pf);
        applySettings();
    }

    private void mapToggle() {
        if (cam.zoom > cam.countryZoom() * 1.3f) {
            prevX = cam.cx;
            prevY = cam.cy;
            prevZoom = cam.zoom;
            cam.follow = -1;
            cam.showAll();
        } else cam.flyTo(prevX, prevY, Math.max(prevZoom, 0.3f));
    }

    // ------------------------------------------------------------------ saving

    /** The picture kept with a save: the country as the minimap shows it (null without a view). */
    int[] thumbNow() {
        if (view == null || w == null) return null;
        try {
            return Saves.thumbPixels(pf, view.np != null ? view.np.countryImage : view.map.regionImage, w);
        } catch (RuntimeException e) {
            return null; // (a save is never lost for want of its picture)
        }
    }

    void saveTo(String name) {
        waitForSave();
        try {
            SaveIO.Snapshot snap = SaveIO.snapshot(w);
            writeSave(name, snap);
            Saves.writeThumb(pf, name, thumbNow());
            Saves.stamp(pf, name, saveInfo(), System.currentTimeMillis());
            pf.setPref("follow." + name, followSpec());
            if (!name.equals("autosave")) toast("Saved");
        } catch (Exception e) {
            toast(saveFailed(e));
        }
    }

    /**
     * Why a save failed, for the player. A full phone is said plainly (the save before it is still there: a new one
     * is written beside it and only then put in its place).
     */
    static String saveFailed(Exception e) {
        String m = String.valueOf(e.getMessage());
        if (!(e instanceof java.io.IOException)) m = e.getClass().getSimpleName() + ": " + m; // (a bug: say what it was)
        if (m.contains("ENOSPC") || m.toLowerCase(java.util.Locale.ROOT).contains("no space"))
            return "Couldn't save: the phone's storage is full. Free some space; your last save is kept.";
        return "Couldn't save: " + m;
    }

    private String saveInfo() {
        return w.r.name + ", " + w.clock() + (w.scenario != null ? ", " + w.scenario.name : "") + ". " + (w.totalZombies() == 0 ? "No dead walking" : WorldView.people(w.totalZombies()) + " dead walking") + ", " + WorldView.people(w.livingCivilians()) + " alive";
    }

    /** Compresses a snapshot into name.tmp, then puts it in place of name.sav (the old save goes only once the new one is whole). */
    private void writeSave(String name, SaveIO.Snapshot snap) throws java.io.IOException {
        writeSave(name, snap, false);
    }

    /** As above; rotate: the older autosaves move down one, but only once the new one is whole in name.tmp. */
    private void writeSave(String name, SaveIO.Snapshot snap, boolean rotate) throws java.io.IOException {
        OutputStream out = pf.openWrite(name + ".tmp");
        boolean whole = false;
        try {
            SaveIO.compress(snap, out);
            out.close();
            whole = true;
        } finally {
            if (!whole) {
                // (the storage filled up, or the write failed: no half a save left lying about)
                try {
                    out.close();
                } catch (java.io.IOException ignored) {
                }
                pf.delete(name + ".tmp");
            }
        }
        if (rotate) Saves.rotateFiles(pf);
        if (!pf.rename(name + ".tmp", name + ".sav")) {
            InputStream in = pf.openRead(name + ".tmp");
            OutputStream o2 = pf.openWrite(name + ".sav");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) o2.write(buf, 0, n);
            in.close();
            o2.close();
            pf.delete(name + ".tmp");
        }
    }

    /** The autosave being compressed and written in the background, if any. */
    private Thread saver;
    /** How long the last autosave held up the game's thread (the snapshot), in ms: for the tests. */
    float lastAutosaveMs;

    /** Waits for an autosave still being written (before another save, or a load, touches the files). */
    void waitForSave() {
        Thread t = saver;
        if (t == null) return;
        try {
            t.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        saver = null;
    }

    /**
     * The autosave: the world is copied on the game's thread (a snapshot, the only part that has to stop the
     * game), then compressed and written on a background thread, so it doesn't hitch. The file is the same,
     * byte for byte, as a save made all at once.
     */
    public void autosave() {
        sinceAutosave = 0;
        if (w == null || screen == S_LOADING || error != null || replay != null || tut.owns(w)) return;
        waitForSave();
        final SaveIO.Snapshot snap;
        final String info;
        long t0 = System.nanoTime();
        try {
            snap = SaveIO.snapshot(w);
            info = saveInfo();
        } catch (Exception e) {
            autosaveFailed(e);
            return;
        }
        lastAutosaveMs = (System.nanoTime() - t0) / 1e6f;
        final int[] thumbPx = thumbNow();
        final String follow = followSpec();
        final long when = System.currentTimeMillis();
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    // the last few autosaves are kept: the older ones move down one before the new one is written
                    // (only once the new one is whole: a failed autosave leaves the last ones as they were)
                    writeSave("autosave", snap, true);
                    Saves.writeThumb(pf, "autosave", thumbPx);
                    post(new Runnable() {
                        public void run() {
                            autosaveBad = false;
                            Saves.rotatePrefs(pf);
                            Saves.stamp(pf, "autosave", info, when);
                            pf.setPref("follow.autosave", follow);
                        }
                    });
                } catch (final Exception e) {
                    post(new Runnable() {
                        public void run() {
                            autosaveFailed(e);
                        }
                    });
                }
            }
        }, "autosave");
        t.setPriority(Thread.MIN_PRIORITY);
        saver = t;
        t.start();
    }

    /** Whether the last autosave failed: its message is shown once, not again every autosave until one works. */
    boolean autosaveBad;

    private void autosaveFailed(Exception e) {
        if (autosaveBad) return;
        autosaveBad = true;
        toast(saveFailed(e) + (saveFailed(e).contains("last save is kept") ? "" : ". Autosave is failing; your last save is kept."));
    }

    private void screenshot() {
        GImage img = pf.newImage(cam.sw, cam.sh);
        Gfx g = img.gfx();
        view.draw(g, cam, 0);
        pf.shareImage(img);
        screen = S_PLAY;
    }

    // ------------------------------------------------------------------ input

    public static final int DOWN = 0, MOVE = 1, UP = 2, CANCEL = 3;

    /** A touch event: action, pointer id (0-9), screen position. */
    public void touch(int action, int id, float x, float y) {
        if (id < 0 || id >= 10) return;
        if (action == DOWN) {
            down[id] = true;
            px[id] = x;
            py[id] = y;
            pointers = countDown();
            if (pointers == 1) {
                downX = x;
                downY = y;
                downT = System.currentTimeMillis();
                moved = false;
                pinched = false;
                held = false;
                tipId = null;
                String hit = ui.at(x, y);
                toUi = hit != null;
                ui.pressed = hit;
                // the lists under the finger: a fling in one of them stops, and that touch is not a tap
                double tNow = clock();
                gestV = toUi || screen != S_PLAY ? scrollAt(x, y, false) : null;
                gestH = toUi || screen != S_PLAY ? scrollAt(x, y, true) : null;
                gestActive = null;
                gestCaught = false;
                if (gestV != null && gestV.down(y, tNow)) gestCaught = true;
                if (gestH != null && gestH.down(x, tNow)) gestCaught = true;
                if (gestCaught) ui.pressed = null;
                if (screen == S_PLAY && w != null && stickOn() && pickOpts == null && askQ == null && drawer == 0 && dist(x, y, joyCX, joyCY) < ui.dp(80)) {
                    joyPtr = id;
                    toUi = true;
                    ui.pressed = null;
                    joy(x, y);
                } else if (!toUi && screen == S_PLAY && w != null && boxMode) {
                    // the box: dragged out from here over your units
                    boxing = true;
                    boxX0 = boxX1 = x;
                    boxY0 = boxY1 = y;
                } else if (!toUi && screen == S_PLAY && brushTool()) {
                    strokeMass = false;
                    lastPaintX = x;
                    lastPaintY = y;
                    paint(x, y);
                }
            } else if (pointers == 2 && !toUi) {
                boxing = false;
                beginPinch();
            } else if (joyPtr >= 0 && id != joyPtr && pointers == 2) {
                // the other thumb pans while the stick is held
            }
            return;
        }
        if (action == MOVE) {
            if (!down[id]) return;
            float ox = px[id], oy = py[id];
            px[id] = x;
            py[id] = y;
            if (id == joyPtr) {
                joy(x, y);
                return;
            }
            if (Math.abs(x - downX) + Math.abs(y - downY) > ui.dp(10)) moved = true;
            if (pointers == 1 && (gestV != null || gestH != null)) {
                double tNow = clock();
                if (gestActive == null) {
                    // past the touch slop the finger drags a list: sideways the strip under it, else the list
                    float dx = x - downX, dy = y - downY, slop = ui.dp(SLOP);
                    if (dx * dx + dy * dy > slop * slop) {
                        boolean horiz = Math.abs(dx) > Math.abs(dy);
                        Scroller pick = horiz ? gestH : gestV;
                        if (pick != null && pick.max > 0) {
                            gestActive = pick;
                            gestHoriz = horiz;
                            pick.beginDrag(horiz ? x : y, tNow);
                            ui.pressed = null;
                            moved = true;
                        }
                    }
                }
                if (gestActive != null) {
                    gestActive.drag(gestHoriz ? x : y, tNow);
                    return;
                }
            }
            if (toUi) {
                if (isScrollScreen() && moved) ui.pressed = null;
                return;
            }
            if (screen != S_PLAY || w == null) return;
            if (boxing && pointers == 1) {
                boxX1 = x;
                boxY1 = y;
                return;
            }
            if (replay != null && pathOn && replay.path.size() > 0 && moved) {
                // the player takes the camera from the path (the Path button gives it back)
                pathOn = false;
                toast("Camera path off: the camera is yours");
            }
            if (pointers >= 2) {
                pinch();
                return;
            }
            if (brushTool() && !pinched) {
                if (dist(x, y, lastPaintX, lastPaintY) > Math.max(ui.dp(14), brushRadius() * cam.zoom * 0.8f)) {
                    paint(x, y);
                    lastPaintX = x;
                    lastPaintY = y;
                }
                return;
            }
            if (!pinched) cam.pan(x - ox, y - oy);
            return;
        }
        if (action == UP || action == CANCEL) {
            if (!down[id]) return;
            down[id] = false;
            pointers = countDown();
            if (id == joyPtr) {
                joyPtr = -1;
                if (w != null && replay == null) Actions.joy(w, 0, 0);
                return;
            }
            if (pointers == 1 && twoT > 0 && screen == S_PLAY && w != null && System.currentTimeMillis() - twoT < 300
                    && Math.abs(cam.zoom / Math.max(1e-6f, twoZoom) - 1) < 0.06f) {
                // a quick two-finger tap: zoom out
                cam.follow = -1;
                cam.zoomAt(0.5f, twoCX, twoCY);
                twoT = 0;
            }
            if (pointers == 0) twoT = 0;
            if (pointers == 1 && pinched) {
                // one finger left after a pinch: carry on panning from it
                for (int k = 0; k < 10; k++) if (down[k]) { downX = px[k]; downY = py[k]; }
                return;
            }
            if (pointers > 0) {
                if (gestActive != null) {
                    gestActive.cancel();
                    gestActive = null;
                }
                return;
            }
            Scroller dragged = gestActive;
            gestActive = null;
            gestV = gestH = null;
            if (action == CANCEL) {
                if (dragged != null) dragged.cancel();
                ui.pressed = null;
                return;
            }
            if (dragged != null) {
                // the finger let go of a list: it flings on, or springs back from an end
                dragged.up(clock());
                ui.pressed = null;
                return;
            }
            if (boxing) {
                boxing = false;
                boxSelect();
                return;
            }
            if (held) {
                // a long press: its menu or tooltip is up; letting go doesn't tap as well
                held = false;
                tipId = null;
                ui.pressed = null;
                return;
            }
            if (toUi) {
                upX = x;
                upY = y;
                String hit = ui.at(x, y);
                if (hit != null && hit.equals(ui.pressed) && !gestCaught && !(moved && isScrollScreen())) {
                    if (hit.length() > 0 && settings.vibrate) pf.vibrate(8);
                    onButton(hit);
                }
                ui.pressed = null;
                return;
            }
            if (screen == S_PLAY && w != null && !moved && !pinched && System.currentTimeMillis() - downT < 600) {
                long now = System.currentTimeMillis();
                if (tool.equals("look") && now - lastTapT < 320 && dist(x, y, lastTapX, lastTapY) < ui.dp(32)) {
                    // a double tap with nothing to place: zoom in there
                    cam.zoomAt(2f, x, y);
                    lastTapT = 0;
                    return;
                }
                lastTapT = now;
                lastTapX = x;
                lastTapY = y;
                tap(x, y);
            }
        }
    }

    private int countDown() {
        int n = 0;
        for (boolean b : down) if (b) n++;
        return n;
    }

    /** The platform saw the first finger go down (or a cancel): forget any pointer whose UP was lost. */
    public void resetTouches() {
        if (gestActive != null) gestActive.cancel();
        gestActive = gestV = gestH = null;
        for (int k = 0; k < down.length; k++) down[k] = false;
        pointers = 0;
        pinched = false;
        ui.pressed = null;
        if (joyPtr >= 0) {
            joyPtr = -1;
            if (w != null && replay == null && screen == S_PLAY) Actions.joy(w, 0, 0);
        }
    }

    /** For tests: how many fingers the game thinks are down. */
    int pointersDown() {
        return pointers;
    }

    /** The fastest speed the player may pick: no fast-forward while playing a person. */
    /**
     * A person (the officer, the survivor) can't be fast-forwarded past, which folds everyone into counts; instead,
     * while none of the dead are near, time can be skipped ahead with everyone still in person, as fast as the device
     * steps. It stops by itself when the dead come close.
     */
    boolean skipping;
    private static final float SKIP_SAFE = 900;

    /** Are any of the dead walking within this distance (world px) of the person you play? */
    private boolean deadNear(float r) {
        if (w == null || w.playerEnt < 0) return false;
        Ents e = w.e;
        float px = e.x[w.playerEnt], py = e.y[w.playerEnt], r2 = r * r;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] != Ents.ZOMBIE) continue;
            float dx = e.x[i] - px, dy = e.y[i] - py;
            if (dx * dx + dy * dy < r2) return true;
        }
        return false;
    }

    int maxSpeedIdx() {
        if (w != null && w.playerEnt >= 0 && replay == null) {
            int k = 0;
            while (k + 1 < SPEEDS.length && SPEEDS[k + 1] < 60) k++;
            return k;
        }
        return SPEEDS.length - 1;
    }

    /** The speed button's label: the speed chosen, or what the device really reaches when it falls short. */
    /** The alert levels in plain words (Gov.LEVELS are the government's own names). */
    static final String[] ALERT_PLAIN = {"All calm", "Warning", "Emergency", "Martial law", "Army called up"};

    /** How fast time goes, in words: "8x", or "11 hours a second", "1 day a second". */
    String speedWords() {
        int want = SPEEDS[speedIdx];
        float perSec = skipping || (achieved > 0 && achieved < want * 0.8f) ? achieved : want; // game minutes a second
        if (perSec < 60) return Math.round(Math.max(1, perSec)) + "x speed";
        float h = perSec / 60f;
        if (h >= 23.5f) return "1 day a second";
        long hr = Math.round(h);
        return hr + (hr == 1 ? " hour a second" : " hours a second");
    }

    /** The speed picked last (kept between games), up to 8x: a new game doesn't start at a day a second. */
    int lastSpeed() {
        try {
            return Math.max(0, Math.min(3, Integer.parseInt(pf.pref("lastSpeed", "0"))));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** A speed's name in its dropdown: "4x", or game time a second for the fast ones. */
    static String speedName(int k) {
        int v = SPEEDS[k];
        if (v < 60) return v + "x \u00B7 " + v + (v == 1 ? " game minute" : " game minutes") + " a second";
        if (v >= 1440) return "Fast-forward \u00B7 1 game day a second";
        return "Fast-forward \u00B7 " + v / 60 + (v == 60 ? " game hour" : " game hours") + " a second";
    }

    String speedLabel() {
        if (skipping) return achieved > 0 ? "~" + Math.round(achieved) + "x" : "Skip";
        String name = SPEED_NAMES[speedIdx];
        int want = SPEEDS[speedIdx];
        if (paused || want < 60 || achieved <= 0 || achieved >= want * 0.8f) return name;
        float h = achieved / 60f;
        return "~" + (h >= 10 ? "" + Math.round(h) : String.format("%.1f", h)) + "h/s";
    }

    private static String compass(float dx, float dy) {
        String[] names = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
        double a = Math.atan2(dy, dx);
        int k = (int) Math.round(a / (Math.PI / 4));
        return names[((k % 8) + 8) % 8];
    }

    /** The touch slop (dp): a finger that moves less than this is still a tap, not a scroll. */
    static final float SLOP = 8;

    private boolean isScrollScreen() {
        return screen == S_OPS || screen == S_REPORT || screen == S_RADIO || screen == S_HELP || screen == S_NOTES || screen == S_NEW || screen == S_REPLAYS || screen == S_SETTINGS || screen == S_SLOTS;
    }

    private void joy(float x, float y) {
        float r = ui.dp(54);
        float dx = (x - joyCX) / r, dy = (y - joyCY) / r;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l > 1) {
            dx /= l;
            dy /= l;
        }
        if (replay == null) Actions.joy(w, dx, dy);
    }

    /** A two-finger touch: when it began, the zoom then and where (a quick one that didn't pinch zooms out). */
    private long twoT;
    private float twoZoom, twoCX, twoCY;
    /** The last single tap on the map (a second one close by, quickly, zooms in). */
    private long lastTapT;
    private float lastTapX, lastTapY;

    private void beginPinch() {
        twoT = System.currentTimeMillis();
        twoZoom = cam.zoom;
        float cx = 0, cy = 0;
        int n = 0;
        for (int k = 0; k < 10; k++)
            if (down[k]) {
                cx += px[k];
                cy += py[k];
                n++;
            }
        twoCX = n > 0 ? cx / n : 0;
        twoCY = n > 0 ? cy / n : 0;
        int a = -1, b = -1;
        for (int k = 0; k < 10; k++)
            if (down[k]) {
                if (a < 0) a = k;
                else if (b < 0) b = k;
            }
        if (b < 0) return;
        pinched = true;
        pinchDist = dist(px[a], py[a], px[b], py[b]);
        pinchMidX = (px[a] + px[b]) / 2;
        pinchMidY = (py[a] + py[b]) / 2;
    }

    private void pinch() {
        int a = -1, b = -1;
        for (int k = 0; k < 10; k++)
            if (down[k]) {
                if (a < 0) a = k;
                else if (b < 0) b = k;
            }
        if (b < 0) return;
        if (!pinched) {
            beginPinch();
            return;
        }
        float d = dist(px[a], py[a], px[b], py[b]);
        float mx = (px[a] + px[b]) / 2, my = (py[a] + py[b]) / 2;
        if (pinchDist > 10 && d > 10) cam.zoomAt(d / pinchDist, mx, my);
        cam.pan(mx - pinchMidX, my - pinchMidY);
        pinchDist = d;
        pinchMidX = mx;
        pinchMidY = my;
    }

    /** Mouse wheel (desktop): positive = zoom in. */
    public void wheel(float notches, float x, float y) {
        if (screen == S_PLAY) cam.zoomAt((float) Math.pow(1.15, notches), x, y);
        else if (isScrollScreen()) mainScroll.set(mainScroll.pos - notches * ui.dp(40));
    }

    /** The phone's back button. Returns false to let the app close. */
    public boolean back() {
        if (error != null) {
            if (content == null) return false;
            clearError();
            return true;
        }
        if (askQ != null) {
            askQ = null;
            return true;
        }
        if (pickOpts != null) {
            pickOpts = null;
            return true;
        }
        if (drawer != 0) {
            drawer = 0;
            return true;
        }
        if (rulesSheet) {
            rulesSheet = false;
            return true;
        }
        switch (screen) {
            case S_PLAY:
                if (inspectorOpen()) closeInspector();
                else screen = S_PAUSE;
                return true;
            case S_PAUSE: screen = S_PLAY; return true;
            case S_MENU: return false;
            case S_LOADING: cancelLoading(); return true;
            case S_HANDOFF: onButton("pl:back"); return true;
            default: onButton("back"); return true;
        }
    }

    private static float dist(float ax, float ay, float bx, float by) {
        float dx = ax - bx, dy = ay - by;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** A horde was painted this stroke (one per stroke). */
    private boolean strokeMass;

    private boolean brushTool() {
        return tool.equals("dead") || tool.equals("erase") && eraseMode.equals("brush") || tool.equals("build") && groundBuild();
    }

    /** A Build choice laid by dragging: barricades, walls, roads, clearing. */
    private boolean groundBuild() {
        if (baseUi.on()) return baseUi.groundItem();
        return buildItem.equals("bd:barricade") || buildItem.equals("bd:wall") || buildItem.equals("bd:road") || buildItem.equals("bd:clear");
    }

    private int buildKind() {
        switch (buildItem) {
            case "bd:wall": return Tools.B_WALL;
            case "bd:road": return Tools.B_ROAD;
            case "bd:house": return Tools.B_HOUSE;
            case "bd:clear": return Tools.B_CLEAR;
            default: return Tools.B_BARRICADE;
        }
    }

    /** Is the stick on screen: the survivor, someone God took over, or a vehicle driven? */
    private boolean stickOn() {
        // (hiding in a building there's nowhere to walk: the stick goes until you leave)
        if (w.playerEnt >= 0 && w.e.loc[w.playerEnt] == Ents.INSIDE) return false;
        return replay == null && (w.mode == World.MODE_SURVIVOR && w.playerEnt >= 0 || w.orders.possessing || w.orders.driven >= 0);
    }

    private float brushRadius() {
        if (tool.equals("build")) return buildItem.equals("bd:clear") ? 40 : 24;
        if (tool.equals("erase")) return brush * 3 + 30;
        return brush <= 1 ? 6 : 14 + (float) Math.sqrt(brush) * 12;
    }

    /** 1.7: what the player just placed or painted at (x, y) pops, with a ripple and a sound. */
    private float popT = -9;

    private void popAt(float x, float y, float rad, int col) {
        view.juice.pop(x, y, rad, col);
        // (a stroke of paint pops once in a while, not at every step of the drag)
        if (view.time - popT > 0.12f) {
            popT = view.time;
            audio.cue(Synth.POP, 1);
        }
    }

    private void paint(float sx, float sy) {
        float x = cam.toWorldX(sx), y = cam.toWorldY(sy);
        if (x < 0 || y < 0 || x > w.r.px() || y > w.r.px()) return;
        view.brushX = x;
        view.brushY = y;
        view.brushR = brushRadius();
        view.brushT = view.time;
        if (tool.equals("erase")) {
            view.brushColor = 0xC0E8E8E8;
            Actions.erase(w, x, y, brushRadius());
            return;
        }
        if (tool.equals("build")) {
            view.brushColor = 0xC0E0C060;
            if (baseUi.on()) baseUi.build(x, y, true);
            else Actions.build(w, buildKind(), x, y);
            return;
        }
        if (tool.equals("dead") && eventPick >= 0) {
            int ev = eventPick;
            eventPick = -1;
            if (Actions.event(w, ev, x, y)) {
                ping(x, y);
                toast(Arsenal.EVENT_NAMES[ev] + "!");
            }
            return;
        }
        // a horde goes down once a stroke, not again at every step of the drag
        if (brush >= 2000 && tool.equals("dead")) {
            if (strokeMass) return;
            strokeMass = true;
        }
        if (brush >= 10000) {
            // tens of thousands: a few as people, the rest into the streets' counts
            if (!w.r.walkablePx(x, y)) {
                toast("Zombies can't stand there");
                return;
            }
            int ind = Actions.mass(w, x, y, brush, zType);
            if (ind > 0) popAt(x, y, brushRadius() * 3, 0xFFE04040);
            toast(fmt(brush) + " zombies: " + (ind < brush ? "only " + fmt(ind) + " placed as individuals, the rest counted in the streets" : "all placed"));
            view.brushColor = 0xC0E04040;
            return;
        }
        if (brush >= 2000) {
            if (!w.r.walkablePx(x, y)) {
                toast("Zombies can't stand there");
                return;
            }
            if (cam.zoom < 0.3f) Actions.horde(w, x, y, brush);
            else Actions.paint(w, x, y, brush, brushRadius(), zType);
            popAt(x, y, brushRadius() * 2, 0xFFE04040);
            toast("A horde of " + fmt(brush));
            return;
        }
        int made = Actions.paint(w, x, y, brush, brushRadius(), zType);
        if (made == 0 && brush > 1) toast("Nowhere to stand there");
        if (made > 0) popAt(x, y, brushRadius(), 0xFFE04040);
        view.brushColor = 0xC0E04040;
    }

    /** A tap on the map: the current tool acts there, or it shows what's there. */
    private void tap(float sx, float sy) {
        float x = cam.toWorldX(sx), y = cam.toWorldY(sy);
        rippleX = sx;
        rippleY = sy;
        rippleT = 0;
        if (planUi.tap(x, y)) return; // planning: the tap places, sells back or sets patient zero
        if (brushTool()) return; // painted on the way down
        if (w.surv.enabled && w.surv.manual && replay == null && w.playerAlive() && (tool.equals("look") || tool.equals("kit"))) {
            // tap-to-aim: the nearest of the dead to the tap
            int z = w.sp.nearestZombie(w.e, x, y, ui.dp(28) / cam.zoom);
            if (z >= 0) {
                Actions.survival(w, Survival.AIM_AT, z, w.e.uid[z]);
                return;
            }
        }
        switch (tool) {
            case "build": {
                if (baseUi.on()) {
                    baseUi.build(x, y, false);
                    return;
                }
                if (buildItem.startsWith("bu:")) {
                    Content.Unit u = w.c.unit(buildItem.substring(3));
                    int n = u != null && u.weapon != null ? 3 : 6;
                    boolean ok = Actions.people(w, buildItem.substring(3), n, x, y);
                    if (ok) popAt(x, y, 24, 0xFF80D0FF);
                    toast(ok ? n + " " + u.name.toLowerCase() + (n > 1 ? "s" : "") + " placed" : "They can't stand there");
                } else if (buildItem.startsWith("bv:")) {
                    int v = Actions.vehicle(w, buildItem.substring(3), x, y);
                    if (v >= 0) popAt(w.veh.x[v], w.veh.y[v], 30, 0xFF80D0FF);
                    toast(v >= 0 ? w.c.vtype(buildItem.substring(3)).name + " placed" : "No road near there");
                } else if (buildItem.equals("bd:house")) {
                    if (Actions.build(w, Tools.B_HOUSE, x, y) == 0) toast("A house needs open ground, off the road");
                } else if (buildItem.startsWith("bd:eng_")) {
                    String k = buildItem.substring(7);
                    int kind = k.equals("fob") ? Engineers.J_FOB : k.equals("bridge") ? Engineers.J_BRIDGE : Engineers.J_WALL;
                    if (Actions.engineer(w, kind, x, y)) {
                        ping(x, y);
                        toast(kind == Engineers.J_BRIDGE ? "Engineers are on their way to the bridge" : "Engineers are on their way");
                    } else toast(kind == Engineers.J_BRIDGE ? "Tap a bridge on a road" : "They can't build there");
                } else {
                    String k = buildItem.substring(3);
                    int kind = -1;
                    for (int d = 0; d < Defences.KINDS; d++) if (Defences.IDS[d].equals(k)) kind = d;
                    if (kind >= 0) {
                        if (Actions.defence(w, kind, x, y)) {
                            ping(x, y);
                            popAt(x, y, 24, 0xFFE0C060);
                        }
                        else toast("It can't go there");
                    }
                }
                return;
            }
            case "erase": {
                if (!eraseMode.equals("town")) return;
                int st = Tools.settlementAt(w, x, y);
                if (st < 0) {
                    toast("Tap a town or a city");
                    return;
                }
                toast(fmt(Actions.clear(w, Tools.CLEAR_TOWN, st)) + " zombies gone from " + w.r.settlements.get(st).name);
                return;
            }
            case "police":
            case "army": {
                if (placeTemplate != null) {
                    Squads.Squad s = Actions.template(w, placeTemplate, x, y);
                    if (s != null) popAt(x, y, 40, tool.equals("police") ? 0xFF7FA8FF : 0xFFD8CC88);
                    toast(s != null ? s.label + " placed" + (s.vehicle >= 0 ? " with its " + w.veh.type(s.vehicle).name.toLowerCase() : "") : "They can't stand there");
                } else if (placeVehicle != null) {
                    int v = Actions.vehicle(w, placeVehicle, x, y);
                    if (v >= 0) popAt(w.veh.x[v], w.veh.y[v], 30, tool.equals("police") ? 0xFF7FA8FF : 0xFFD8CC88);
                    toast(v >= 0 ? w.c.vtype(placeVehicle).name + " placed" : "No road near there");
                } else {
                    Content.Unit u = w.c.unit(placeUnit);
                    int n = placeUnit.equals("sniper") || placeUnit.equals("marksman") ? 2 : placeUnit.equals("swat") || placeUnit.equals("riot") || placeUnit.equals("guard") || placeUnit.equals("rifleman") ? 8 : 4;
                    Squads.Squad s = Actions.squad(w, placeUnit, n, x, y);
                    if (s != null) popAt(x, y, 30, tool.equals("police") ? 0xFF7FA8FF : 0xFFD8CC88);
                    toast(s != null ? n + " " + u.name.toLowerCase() + (n > 1 ? "s" : "") + " placed" : "They can't stand there");
                }
                return;
            }
            case "strike": {
                // aim first: a reticle shows where it lands, and the player confirms
                if (strikeMode.equals("bridge") && Tools.bridgeAt(w, x, y) < 0 && Tools.railBridgeAt(w, x, y) < 0) {
                    toast("Tap a bridge on a road or a railway");
                    return;
                }
                view.aimX = x;
                view.aimY = y;
                view.aimR = strikeMode.equals("bridge") ? 60 : strikeMode.equals("art") ? 110 : bigTool() >= 0 ? Math.max(40, Arsenal.REACH[bigTool()]) : 160;
                return;
            }
            case "send": {
                if (w.roles.target < 0) return;
                if (!w.r.walkablePx(x, y)) {
                    toast("They can't go there");
                    return;
                }
                Squads.Squad s = Actions.deploy(w, w.roles.target, sendTemplate, x, y);
                if (s == null) toast("Nobody left at the station for that");
                else {
                    ping(x, y);
                    inspSquad = s;
                    toast(s.label + " on the way");
                }
                return;
            }
            case "orders": {
                if (ordVeh >= 0 && w.veh.usable(ordVeh)) {
                    if (w.orders.drives(ordVeh)) return;
                    if (Actions.vehicleOrder(w, ordVeh, vehMode, x, y)) ping(x, y);
                    else toast(vehMode == Orders.VO_ORBIT ? "Only aircraft can orbit" : "It can't get there");
                    return;
                }
                if (inspSquad != null && inspSquad.alive && !orderMode.equals("move") && w.roles.canOrder(inspSquad)) {
                    squadOrder(x, y);
                    return;
                }
                if (w.roles.commandsFormations()) {
                    Forces.Formation fm = w.forces.formationAt(x, y, Math.max(60, ui.dp(24) / cam.zoom));
                    if (fm != null && fm != inspFormation) {
                        inspFormation = fm;
                        inspSquad = null;
                        return;
                    }
                    if (inspFormation != null && inspFormation.alive && fpMode != 0) {
                        if (Actions.posture(w, inspFormation, fpMode, x, y)) ping(x, y);
                        else toast("No road there");
                        return;
                    }
                    if (inspFormation != null && inspFormation.alive) {
                        if (Actions.formation(w, inspFormation, x, y)) {
                            toast(inspFormation.name + " moving");
                            ping(x, y);
                        }
                        else toast("No road there");
                        return;
                    }
                }
                Squads.Squad s = Tools.squadAt(w, x, y, Math.max(40, ui.dp(22) / cam.zoom));
                if (s == null && inspSquad == null && w.roles.role == Roles.GOD) {
                    // God can send any vehicle too
                    int v = vehicleAt(x, y);
                    if (v >= 0) {
                        ordVeh = v;
                        vehMode = Orders.VO_GO;
                        return;
                    }
                }
                if (s != null && s != inspSquad) {
                    if (!w.roles.canOrder(s)) {
                        toast(s.name + " isn't yours to command");
                        return;
                    }
                    inspSquad = s;
                    orderMode = "move";
                    routePts.clear();
                    cordonAX = -1;
                    return;
                }
                if (inspSquad == null && w.roles.role == Roles.SQUAD && w.roles.target >= 0 && w.roles.target < w.sq.list.size())
                    inspSquad = w.sq.get(w.roles.target);
                if (inspSquad != null && inspSquad.alive) {
                    if (!w.roles.canOrder(inspSquad)) {
                        toast(Names.readable(inspSquad.name) + " isn't yours to command");
                        inspSquad = null;
                        return;
                    }
                    if (!w.r.walkablePx(x, y)) {
                        toast("They can't go there");
                        return;
                    }
                    if (groupOf(inspSquad) > 1) {
                        int n = Actions.orderAll(w, group, x, y);
                        toast(n + " squads moving");
                    } else Actions.order(w, inspSquad, x, y);
                    ping(x, y);
                    return;
                }
                toast(w.roles.commandsFormations() ? "Tap a formation or a squad first" : "Tap one of your squads first");
                return;
            }
            case "town": {
                int st = Tools.settlementAt(w, x, y);
                if (st < 0) {
                    toast("Tap a town or a city");
                    return;
                }
                Region.Settlement s = w.r.settlements.get(st);
                boolean town = s.kind == Region.S_CITY || s.kind == Region.S_TOWN;
                if (w.roles.role == Roles.INCIDENT && st != w.roles.target && !townMode.equals("info")) {
                    toast("Only " + w.r.settlements.get(w.roles.target).name + " is yours");
                    return;
                }
                if (townMode.equals("evac") && town) Actions.evac(w, st, !w.gov.evacuating(st));
                else if (townMode.equals("quar") && town) Actions.quarantine(w, st, !w.roles.quarantined(st));
                else if (townMode.equals("army") && town) Actions.requestArmy(w, st);
                else if (townMode.equals("corr") && town) {
                    if (!w.gov.evacuating(st)) toast("Evacuate " + s.name + " first");
                    else toast(Actions.corridor(w, st) ? "Corridor open from " + s.name : "No officers to spare, or a corridor is open already");
                } else if (townMode.equals("amb") && town) {
                    boolean admit = !w.services.admitsBitten(st);
                    Actions.admitBitten(w, st, admit);
                    toast(admit ? s.name + ": the bitten are taken to hospital" : s.name + ": the bitten are kept at home, not taken to hospital");
                }
                else {
                    closeInspector();
                    inspSettle = st;
                }
                return;
            }
            default:
                inspect(sx, sy, x, y);
        }
    }

    /** The vehicle nearest a tap, or -1. */
    private int vehicleAt(float x, float y) {
        float reach = Math.max(ui.dp(26) / cam.zoom, 12);
        int v = -1;
        float bd = reach * reach;
        for (int i = 0; i < w.veh.top; i++) {
            if (!w.veh.usable(i)) continue;
            float dx = w.veh.x[i] - x, dy = w.veh.y[i] - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                v = i;
            }
        }
        return v;
    }

    /** A tap with a squad picked and an order mode other than move: a route point, a fall-back, a cordon... */
    private void squadOrder(float x, float y) {
        Squads.Squad s = inspSquad;
        switch (orderMode) {
            case "route":
                if (!w.r.walkablePx(x, y)) {
                    toast("They can't go there");
                    return;
                }
                routePts.add(x);
                routePts.add(y);
                if (routePts.size() >= 16) onButton("o:go");
                return;
            case "fall":
                if (Actions.fallBack(w, s, x, y)) ping(x, y);
                orderMode = "move";
                return;
            case "cordon":
                if (cordonAX < 0) {
                    cordonAX = x;
                    cordonAY = y;
                    return;
                }
                Actions.cordon(w, s, cordonAX, cordonAY, x, y);
                cordonAX = -1;
                orderMode = "move";
                return;
            case "clear":
                Actions.clearArea(w, s, x, y, 220);
                orderMode = "move";
                return;
            case "escort": {
                // whoever is nearest the tap: a person, else a vehicle
                float reach = Math.max(ui.dp(20) / cam.zoom, 10);
                int best = -1;
                float bd = reach * reach;
                Ents e = w.e;
                for (int i = 0; i < e.top; i++) {
                    if (e.loc[i] != Ents.FREE || e.kind[i] == Ents.ZOMBIE || e.squad[i] == s.id) continue;
                    float dx = e.x[i] - x, dy = e.y[i] - y, d = dx * dx + dy * dy;
                    if (d < bd) {
                        bd = d;
                        best = i;
                    }
                }
                boolean ok;
                if (best >= 0) ok = Actions.escort(w, s, best, false);
                else {
                    int v = vehicleAt(x, y);
                    ok = v >= 0 && Actions.escort(w, s, v, true);
                }
                if (!ok) toast("Tap a person or a vehicle to escort");
                else orderMode = "move";
                return;
            }
            default:
        }
    }

    /** A flag where an order sends someone, for a moment. */
    private void ping(float x, float y) {
        pingX = x;
        pingY = y;
        pingT = 0;
    }

    /** Carries out the aimed strike. */
    private void fireAimed() {
        float x = view.aimX, y = view.aimY;
        view.aimX = -1;
        int big = bigTool();
        if (big >= 0) {
            if (Actions.tool(w, big, x, y)) ping(x, y);
            else toast(w.arsenal.whyNot != null ? w.arsenal.whyNot : "It can't be done now");
            return;
        }
        if (strikeMode.equals("bridge")) {
            int e = Tools.bridgeAt(w, x, y);
            int re = e < 0 ? Tools.railBridgeAt(w, x, y) : -1;
            if (e >= 0) Actions.bridge(w, e);
            else if (re >= 0) Actions.railBridge(w, re);
            else toast("Tap a bridge on a road or a railway");
        } else if (strikeMode.equals("art")) {
            if (!Actions.artillery(w, x, y)) toast("No guns in range (they need a battery holding within reach)");
        } else if (!Actions.strike(w, x, y)) toast(w.mil.strikeWhyNot != null ? w.mil.strikeWhyNot : "No air strikes left");
        else {
            toast("Jet on its way, " + Math.round(w.mil.strikeEta) + " s");
            ping(x, y);
        }
    }

    private void inspect(float sx, float sy, float x, float y) {
        closeInspector();
        float reach = Math.max(ui.dp(22) / cam.zoom, 8); // a finger, not a pixel: markers are easy to hit
        Ents e = w.e;
        // a checkpoint: its squad's sheet, and what the checkpoint is doing
        if (cam.zoom > 0.08f) {
            for (Dispatch.Post p : w.disp.posts) {
                float dx = p.x - x, dy = p.y - y;
                if (dx * dx + dy * dy > reach * reach * 0.8f || !view.manned(p)) continue;
                Squads.Squad s = w.sq.get(p.squad);
                inspSquad = s;
                String town = p.settlement >= 0 && p.settlement < w.r.settlements.size() ? w.r.settlements.get(p.settlement).name : "the town";
                toast("Checkpoint: " + s.n + " officers of " + s.name + " hold the cordon round " + town + ", turning back zombies and anyone bitten trying to leave");
                return;
            }
        }
        int best = -1;
        float bd = reach * reach;
        if (cam.zoom > 0.25f) {
            for (int i = 0; i < e.top; i++) {
                if (e.loc[i] != Ents.FREE && e.loc[i] != Ents.BODY) continue;
                float dx = e.x[i] - x, dy = e.y[i] - y, d = dx * dx + dy * dy;
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
        }
        if (best >= 0) {
            inspEnt = best;
            return;
        }
        int v = -1;
        bd = (reach * 1.6f) * (reach * 1.6f);
        for (int i = 0; i < w.veh.top; i++) {
            if (w.veh.state[i] == Vehicles.V_NONE) continue;
            float dx = w.veh.x[i] - x, dy = w.veh.y[i] - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                v = i;
            }
        }
        if (v >= 0) {
            inspVeh = v;
            return;
        }
        Logistics.Convoy cv = w.logistics.convoyAt(x, y, Math.max(ui.dp(16) / cam.zoom, 30));
        if (cv != null) {
            toast(w.logistics.describe(cv));
            return;
        }
        // a ferry, at any zoom: its sheet
        if (w.ferries != null) {
            int fi = w.ferries.nearest(x, y, ui.dp(26) / cam.zoom);
            if (fi >= 0) {
                inspFerry = fi;
                return;
            }
        }
        // a horde on the march: its sheet (the reach is generous: they're the big red marks of the far map)
        if (cam.zoom < 0.5f) {
            float hr = ui.dp(26) / cam.zoom, hb = hr * hr;
            for (Strategic.Horde h : w.strat.hordes) {
                if (!h.alive || h.count <= 0) continue;
                float dx = h.x - x, dy = h.y - y, d = dx * dx + dy * dy;
                if (d < hb) {
                    hb = d;
                    inspHorde = h.id;
                }
            }
            if (inspHorde >= 0) return;
        }
        // a formation's symbol, at any zoom (before the base it may stand on)
        Forces.Formation fm = w.forces.formationAt(x, y, ui.dp(26) / cam.zoom);
        if (fm != null) {
            inspFormation = fm;
            return;
        }
        for (Region.Facility f : w.r.facilities) {
            if (f.kind == Region.F_HELIPAD || f.kind == Region.F_PARK) continue;
            if (dist(cam.toScreenX(f.x), cam.toScreenY(f.y), sx, sy) < ui.dp(24)) {
                inspFac = f.id;
                return;
            }
        }
        if (cam.zoom < 0.3f) {
            Squads.Squad s = Tools.squadAt(w, x, y, ui.dp(22) / cam.zoom);
            if (s != null) {
                inspSquad = s;
                return;
            }
        }
        if (w.r.nation != null)
            // a landmark's badge, at any zoom it's shown at: its sheet
            for (Nation.Landmark l : w.r.nation.landmarks)
                if (l.building >= 0 && dist(cam.toScreenX(l.x), cam.toScreenY(l.y), sx, sy) < ui.dp(24)) {
                    inspBuilding = l.building;
                    return;
                }
        if (w.r.nation != null && x >= 0 && y >= 0 && x < w.r.px() && y < w.r.px()) {
            // a national map: a building from the street view, a district from the district view
            if (cam.zoom >= 0.22f) {
                int b = buildingAt(w, x, y);
                if (b >= 0) {
                    inspBuilding = b;
                    return;
                }
            } else if (cam.zoom >= 0.03f) {
                inspDistrict = w.sec.idx.district(w.r.sectorOfPx(x, y));
                return;
            }
        }
        int st = Tools.settlementAt(w, x, y);
        if (st >= 0 && cam.zoom < 0.3f) inspSettle = st;
    }

    /**
     * The building at (x, y) px on a national map from a chunk in memory (the world's own, or the cache's), never
     * generating one: Region's id or a chunk's encoded id, or -1.
     */
    static int buildingAt(World w, float x, float y) {
        Region r = w.r;
        int tx = (int) (x / Tile.SIZE), ty = (int) (y / Tile.SIZE);
        if (!r.in(tx, ty)) return -1;
        int cx = tx >> 6, cy = ty >> 6;
        Chunk c = r.store.chunk(cy * r.store.pw + cx);
        if (c == null && r.cache != null) c = r.cache.peek(cx, cy);
        if (c == null) return -1;
        return c.building(tx & 63, ty & 63);
    }

    /** A building's sheet (national maps): name, a line under it, and what's known, or null if its chunk is gone. */
    static String[] describeBuilding(World w, int b) {
        Region r = w.r;
        int kind, floors, res, set;
        if (Chunk.isChunkBuilding(b)) {
            int p = Chunk.chunkOf(b);
            Chunk c = r.store.chunk(p);
            if (c == null && r.cache != null) c = r.cache.peek(p % r.store.pw, p / r.store.pw);
            if (c == null) return null;
            int i = Chunk.localOf(b);
            if (i >= c.bCount) return null;
            kind = c.bkind[i];
            floors = c.bfloors[i];
            res = c.bres[i];
            set = c.settlement;
        } else {
            if (b >= r.bCount) return null;
            kind = r.bkind[b];
            floors = r.bfloors[b];
            res = r.bres[b];
            set = r.bset[b];
        }
        String where = set >= 0 && set < r.settlements.size() ? r.settlements.get(set).name : "the countryside";
        Nation.Landmark lm = r.nation != null && !Chunk.isChunkBuilding(b) ? r.nation.landmarkOf(b) : null;
        if (lm != null) // a landmark: its name, and what it is
            return new String[]{lm.name, Data.buildingName(kind) + ", " + where, lm.desc + ". "};
        String sub = floors <= 0 ? "Destroyed" : floors + (floors == 1 ? " floor" : " floors") + ", " + where;
        StringBuilder body = new StringBuilder();
        if (res > 0) {
            body.append(WorldView.people(res)).append(res == 1 ? " lives here" : " live here");
            // sheltering now: the sector's people indoors shared by homes
            float dx = r.doorX(b), dy = r.doorY(b);
            int s = dx >= 0 ? r.sectorOfPx(dx, dy) : r.sectorOfPx((r.bx(b) + 0.5f) * Tile.SIZE, (r.by(b) + 0.5f) * Tile.SIZE);
            int in = w.sec.home[s] > 0 ? (int) ((long) w.sec.popIn[s] * res / w.sec.home[s]) : 0;
            body.append(floors <= 0 ? ". " : "; about " + WorldView.people(Math.min(in, res * 3)) + " sheltering inside now. ");
        }
        if (w.fires.heat(b) > 0) body.append("On fire. ");
        return new String[]{Data.buildingName(kind), sub, body.toString()};
    }

    /** A district's people indoors and out, the dead, the bitten, home count and fires: {people, dead, infected, homes, fires}. */
    static int[] districtCounts(World w, int d) {
        SectorIndex ix = w.sec.idx;
        int dx = d % ix.dw, dy = d / ix.dw;
        int[] out = new int[5];
        for (int y = dy * SectorIndex.D; y < Math.min(w.sec.sh, (dy + 1) * SectorIndex.D); y++)
            for (int x = dx * SectorIndex.D; x < Math.min(w.sec.sw, (dx + 1) * SectorIndex.D); x++) {
                int s = y * w.sec.sw + x;
                out[0] += w.sec.popIn[s] + w.sp.secCiv[s];
                out[1] += w.sec.zIn[s] + w.sp.secZ[s];
                out[2] += (int) w.sec.inf[s];
                out[3] += w.sec.home[s];
                if (w.fires.burning(s)) out[4]++;
            }
        return out;
    }

    /** A district's name: its kind (centre, suburb...) and the settlement most of its people live in. */
    static String districtName(World w, int d) {
        SectorIndex ix = w.sec.idx;
        Nation na = w.r.nation;
        int dx = d % ix.dw, dy = d / ix.dw;
        java.util.Map<Integer, Integer> by = new java.util.TreeMap<Integer, Integer>();
        int[] kinds = new int[Nation.DISTRICT_NAMES.length];
        for (int y = dy * SectorIndex.D; y < Math.min(w.sec.sh, (dy + 1) * SectorIndex.D); y++)
            for (int x = dx * SectorIndex.D; x < Math.min(w.sec.sw, (dx + 1) * SectorIndex.D); x++) {
                int s = y * w.sec.sw + x, st = w.sec.settlement[s];
                if (st >= 0) by.put(st, (by.containsKey(st) ? by.get(st) : 0) + w.sec.home[s] + 1);
                if (na != null) kinds[na.district[s]] += w.sec.home[s] + 1;
            }
        int best = -1, bn = 0;
        for (java.util.Map.Entry<Integer, Integer> en : by.entrySet())
            if (en.getValue() > bn) {
                bn = en.getValue();
                best = en.getKey();
            }
        int kind = 0;
        for (int k = 1; k < kinds.length; k++) if (kinds[k] > kinds[kind]) kind = k;
        String place = best >= 0 ? w.r.settlements.get(best).name : "Open country";
        return best >= 0 && kind != Nation.D_NONE ? place + ": " + Nation.DISTRICT_NAMES[kind].toLowerCase() : place;
    }

    public void key(int code) {
        if (screen != S_PLAY || w == null) return;
        if (code == ' ') paused = !paused;
        else if (code >= '1' && code <= '8') speedIdx = Math.min(code - '1', maxSpeedIdx());
        else if (code == 'm') mapToggle();
    }

    /** For tests and tools: the hit area under a point. */
    public String hitAt(float x, float y) {
        return ui.at(x, y);
    }

    public World world() {
        return w;
    }

    public int screen() {
        return screen;
    }

    // ------------------------------------------------------------------ the tutorial's hooks (Tutorial drives the tour)

    /** Builds the tour's small game in the background, as a new game is built, then plays it (as God, normal rules). */
    void startTutorialWorld(final Content.Scenario sc, final int size, final long seed) {
        closeWorld();
        loadingFrom = screen == S_LOADING || screen == S_PLAY || screen == S_PAUSE ? S_MENU : screen;
        screen = S_LOADING;
        loadingText = "Setting up the tutorial...";
        loaded = null;
        loadError = null;
        final int gen = ++loadGen;
        new Thread(new Runnable() {
            public void run() {
                try {
                    World nw = Setup.newGame(content, size, RegionGen.COAST, seed, sc, settings.simThreads(), Roles.GOD, settings.maxIndividuals);
                    startX = Setup.originX;
                    startY = Setup.originY;
                    outbreakX = Setup.originX;
                    outbreakY = Setup.originY;
                    publish(gen, nw);
                } catch (Throwable t) {
                    if (gen == loadGen) loadError = t;
                }
            }
        }, "tutorial").start();
    }

    /** The tour's game is in play: no notice of its scenario's name over the first step. */
    void tutorialBegun() {
        msgT = 0;
        startX = 0; // (no outbreak to point the way to)
        tool = "look";
    }

    /** Ends the tour's game: its world closed, back to the menu, nothing of it kept. */
    void closeTutorialWorld() {
        closeWorld();
        screen = S_MENU;
        paused = false;
        skipping = false;
        hideUi = false;
        ended = false;
        cam.follow = -1;
        cam.followVehicle = -1;
        closeInspector();
        inspSquad = null;
        inspFormation = null;
        msgT = 0;
        resetScroll();
    }

    /** Is a strike being aimed (its Fire and Cancel showing)? */
    boolean aimShown() {
        return view != null && view.aimX >= 0;
    }

    /** The player's choices the tour may change, to put back when it ends. */
    Object[] tutorialKeep() {
        return new Object[]{tool, brush, zType, placeUnit, placeVehicle, placeTemplate, buildItem, eraseMode, orderMode, fpMode, vehMode,
                townMode, strikeMode, sendTemplate, statsOpen, legendOpen, speedIdx, new java.util.HashMap<String, String>(palCat), pathOn};
    }

    @SuppressWarnings("unchecked")
    void tutorialRestore(Object[] k) {
        int i = 0;
        tool = (String) k[i++];
        brush = (Integer) k[i++];
        zType = (Integer) k[i++];
        placeUnit = (String) k[i++];
        placeVehicle = (String) k[i++];
        placeTemplate = (String) k[i++];
        buildItem = (String) k[i++];
        eraseMode = (String) k[i++];
        orderMode = (String) k[i++];
        fpMode = (Integer) k[i++];
        vehMode = (Integer) k[i++];
        townMode = (String) k[i++];
        strikeMode = (String) k[i++];
        sendTemplate = (String) k[i++];
        boolean so = (Boolean) k[i++];
        if (so != statsOpen) {
            statsOpen = so;
            pf.setPref("statsOpen", "" + so);
        }
        legendOpen = (Boolean) k[i++];
        speedIdx = (Integer) k[i++];
        palCat.clear();
        palCat.putAll((java.util.Map<String, String>) k[i++]);
        pathOn = (Boolean) k[i];
    }

    /** The choices above as one line (for the tests: the tour leaves them as it found them). */
    String tutorialFingerprint() {
        return java.util.Arrays.deepToString(tutorialKeep()) + " " + screen + " " + (w == null) + " " + paused + " " + hideUi;
    }


    /**
     * The phone is short of memory (Android's onTrimMemory/onLowMemory): drops what is only a cache, the street
     * chunks nobody is using and the painted pictures, all made again as needed. Call on the game's thread
     * (through {@link #post}). {@code hard} also folds people in the street back into the counts sooner, by asking
     * for fewer in detail: the watchdog's second level, for the rest of this run of the app.
     */
    public void trimMemory(boolean hard) {
        if (view != null) {
            view.map.trimCaches();
            if (view.np != null) view.np.trimCaches();
            view.trimSprites();
        }
        if (w != null && w.r.cache != null) w.r.cache.clear();
        if (hard && settings.autoDetail && watch.level < 2) {
            watch.level = 2;
            applySettings();
        }
    }

    /** Is a game open (being played or paused), so the app's being killed now would leave one to continue? */
    public boolean inGame() {
        World ww = w;
        return ww != null && !ww.ended && replay == null && !tut.owns(ww) && (screen == S_PLAY || screen == S_PAUSE);
    }

    /** What the autosave holds, in a line ("Coast, day 3 ..."), or null if there is none. */
    public String autosaveInfo() {
        if (!pf.exists("autosave.sav")) return null;
        return pf.pref("info.autosave", "");
    }

    /** Continue from the autosave (the app was closed with a game open): as the menu's Continue. On the game's thread. */
    public void continueAutosave() {
        if (w == null && screen == S_MENU && error == null && pf.exists("autosave.sav")) loadFrom("autosave.sav");
    }

    /** Pausing the app (phone call, home button): stop and keep a save, finished before returning (the app may be stopped next). */
    public void onPause() {
        autosave();
        waitForSave();
    }
}
