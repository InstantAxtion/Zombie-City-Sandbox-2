package com.instantaxtion.zcs2;

/**
 * Draws the world at any zoom. Close in: every person, vehicle and shot, buildings standing up with walls, windows,
 * roofs and soft shadows, leaning away from the screen's middle. Further out: people as dots over glowing density,
 * the ground from cached chunks. Right out: an operations table of the region: the infection as a soft red bleed,
 * hordes, refugee columns, formations as unit symbols, towns with their numbers. Everything that marks something
 * (people, symbols, labels, rings) is sized in dp, so it reads the same on any phone; labels have outlines.
 */
public final class WorldView {
    private final World w;
    private final Platform pf;
    public final MapPainter map;
    /** On a real-scale map: the country and district pictures (null on today's maps). */
    public final NationPainter np;
    private final Nation nat;
    public boolean lean3d = true, blood = true, healthBars = true, names = true;
    /** No words on the map at all (the menu's backdrop). */
    public boolean noLabels;
    public Squads.Squad selected;
    public Forces.Formation selectedFormation;
    /** The map overlay shown (the national map's layers). */
    public int overlay = OV_INFECTION;
    public static final int OV_NONE = 0, OV_INFECTION = 1, OV_UTIL = 2, OV_SUPPLY = 3, OV_TRUST = 4, OV_FORCES = 5, OV_DEATHS = 6, OV_PEAK = 7;
    public static final String[] OV_NAMES = {"Plain", "Infection", "Utilities", "Supplies", "Trust and fear", "Forces and fronts", "Deaths", "Peak infection"};
    public int inspectEnt = -1, inspectVehicle = -1;
    /** The town whose sheet is open (its corridor is drawn), or -1. */
    public int inspectSettle = -1;
    public float brushX = -1, brushY, brushR, brushT;
    public int brushColor;
    /** An aimed strike waiting for confirmation (world x, y and radius), or x < 0. */
    public float aimX = -1, aimY, aimR;
    /** Seconds of drawing (animations). */
    public float time;
    /** Screen pixels per dp this frame. */
    public float dp = 1;
    private float[] pts = new float[4096];
    private final float[] poly = new float[16];
    /** Buildings that have burned (drawn charred): what the view has seen, not saved. */
    private boolean[] scorched;
    /** National maps: buildings seen burning, by id (Region's or a chunk's encoded ids). */
    private final IntSet scorchedIds = new IntSet();

    /** A set of ints with no boxing: asked about every building in view each frame. */
    static final class IntSet {
        private int[] keys = new int[64];
        private boolean[] used = new boolean[64];
        private int n;

        boolean isEmpty() {
            return n == 0;
        }

        private int slot(int k) {
            int mask = keys.length - 1, h = (k * 0x9E3779B1) >>> 7 & mask;
            while (used[h] && keys[h] != k) h = (h + 1) & mask;
            return h;
        }

        boolean contains(int k) {
            return n > 0 && used[slot(k)];
        }

        void add(int k) {
            int h = slot(k);
            if (used[h]) return;
            used[h] = true;
            keys[h] = k;
            if (++n * 2 > keys.length) {
                int[] ok = keys;
                boolean[] ou = used;
                keys = new int[ok.length * 2];
                used = new boolean[ok.length * 2];
                n = 0;
                for (int i = 0; i < ok.length; i++) if (ou[i]) add(ok[i]);
            }
        }
    }

    // soft sprites, made once: glows, smoke, shadow, the vignette
    GImage glowWarm, glowRed, glowBlue, glowWhite, glowFire, smoke, shadow, vignette;
    private final SecMap infection = new SecMap(0), dark = new SecMap(1), heat = new SecMap(2);
    private final CrowdMap crowd = new CrowdMap();

    public static final int LIVING_LINE = 0xFF1C1712;
    // the people's colours (palette() switches them to a colour-blind-safe set)
    public static int DEAD_RIM = 0xFF6E1616, C_DEAD = 0xFF8FAAA6, C_DEAD_FAR = 0xFFB8483E, C_CIV = 0xFFF0DCB0, C_COP = 0xFF4C88FF,
            C_ARMY = 0xFFCDBE78;
    static boolean colourBlind;

    /**
     * The colours for the dead, the living, police and army: the usual ones, or a set that stays apart for every kind
     * of colour blindness (vermilion, white, sky blue and yellow differ in brightness as well as hue).
     */
    public static void palette(boolean cb) {
        colourBlind = cb;
        C_DEAD = cb ? 0xFFD55E00 : 0xFF8FAAA6;
        C_DEAD_FAR = cb ? 0xFFD55E00 : 0xFFB8483E;
        DEAD_RIM = cb ? 0xFF4A1800 : 0xFF6E1616;
        C_CIV = cb ? 0xFFF4F4F4 : 0xFFF0DCB0;
        C_COP = cb ? 0xFF56B4E9 : 0xFF4C88FF;
        C_ARMY = cb ? 0xFFF0E442 : 0xFFCDBE78;
    }

    /** Particle detail: 0 low, 1 normal, 2 high. */
    public int effects = 1;
    /** 1.7: sparks, debris, rings, scorch, smoke columns and the player's feedback: only reads the world. */
    final Juice juice = new Juice();
    /** Names under formations' symbols. */
    public boolean unitNames = true;

    public WorldView(World w, Platform pf) {
        this.w = w;
        this.pf = pf;
        if (w.r.nation != null) {
            // a real-scale map: the national painter, its street pictures from the world's own chunks
            np = new NationPainter(worldSource(w), pf);
            nat = w.r.nation;
            map = new MapPainter(np.src, pf, np.countryImage);
            map.watch(w.r);
        } else {
            map = new MapPainter(w.r, pf, 64);
            np = null;
            nat = null;
        }
        sprites();
    }

    /**
     * Drawing a national World: a chunk the active set holds is drawn as it stands (with the game's edits: rubble,
     * barricades), else the cache's copy; missing ones are made in the background. Never touches the simulation.
     */
    static NationPainter.Source worldSource(final World w) {
        final Region r = w.r;
        final NationPainter.Source cached = NationPainter.source(r.nation, r.cache);
        return new NationPainter.Source() {
            public Nation nation() {
                return r.nation;
            }

            public Chunk chunk(int cx, int cy) {
                if (cx < 0 || cy < 0 || cx >= r.store.pw || cy >= r.store.ph) return null;
                Chunk c = r.store.chunk(cy * r.store.pw + cx);
                return c != null ? c : cached.chunk(cx, cy);
            }

            public void want(int cx, int cy) {
                cached.want(cx, cy);
            }
        };
    }

    /**
     * A view of a real-scale map with no world on it yet: the ground at every zoom (the country picture, district
     * pictures, street pictures from cached chunks), rivers, roads and railways, buildings, places and facilities.
     */
    public WorldView(NationPainter.Source src, Platform pf) {
        this.w = null;
        this.pf = pf;
        np = new NationPainter(src, pf);
        nat = src.nation();
        map = new MapPainter(src, pf, np.countryImage);
        sprites();
    }

    private void sprites() {
        glowWarm = sprite(0xFFC070, 1.6f);
        glowRed = sprite(0xFF3030, 1.6f);
        glowBlue = sprite(0x4080FF, 1.6f);
        glowWhite = sprite(0xFFFFFF, 1.4f);
        glowFire = sprite(0xFF8A20, 1.2f);
        smoke = sprite(0x3A3836, 1.1f);
        shadow = sprite(0x000000, 1.2f);
        vignette = vignetteImage();
        groundLayer = new StillLayer(pf);
        vignetteLayer = new StillLayer(pf);
    }

    /** A soft round sprite: the colour fading out from the middle. */
    private GImage sprite(int rgb, float power) {
        int n = 64;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                float dx = (x + 0.5f - n / 2f) / (n / 2f), dy = (y + 0.5f - n / 2f) / (n / 2f);
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float a = d >= 1 ? 0 : (float) Math.pow(1 - d, power);
                px[y * n + x] = ((int) (a * 255) << 24) | rgb;
            }
        GImage img = pf.newImage(n, n);
        img.setPixels(px, n, n);
        return img;
    }

    /**
     * A software canvas (the desktop's Java2D): the big scaled layers (the ground, the dark, the vignette) are kept at
     * the screen's size while they stay the same (see StillLayer). Off on a phone, whose canvas scales on its GPU.
     */
    public static boolean softCanvas;
    private StillLayer groundLayer, vignetteLayer;

    /** The vignette's rows at the top and bottom, and columns at the sides, that aren't clear (of its 64). */
    private int vigRows, vigCols;

    /**
     * The darkening towards the screen's edges: its picture stretched over the screen, but only the bands round the
     * edges where it isn't clear (about half the screen), so the middle costs nothing.
     */
    private void vignette(Gfx g, Gfx screen) {
        int n = vignette.width(), W = screen.width(), H = screen.height();
        if (vigRows * 2 >= n || vigCols * 2 >= n) {
            g.image(vignette, 0, 0, W, H);
            return;
        }
        float t = Math.round(H * vigRows / (float) n), l = Math.round(W * vigCols / (float) n);
        g.imageRegion(vignette, 0, 0, n, vigRows, 0, 0, W, t);
        g.imageRegion(vignette, 0, n - vigRows, n, vigRows, 0, H - t, W, t);
        g.imageRegion(vignette, 0, vigRows, vigCols, n - 2 * vigRows, 0, t, l, H - 2 * t);
        g.imageRegion(vignette, n - vigCols, vigRows, vigCols, n - 2 * vigRows, W - l, t, l, H - 2 * t);
    }

    private GImage vignetteImage() {
        int n = 64;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                float dx = (x + 0.5f - n / 2f) / (n / 2f), dy = (y + 0.5f - n / 2f) / (n / 2f);
                float d = Math.max(0, (float) Math.sqrt(dx * dx * 0.8f + dy * dy * 0.8f) - 0.55f) / 0.6f;
                float a = Math.min(1, d * d) * 0.55f;
                px[y * n + x] = ((int) (a * 255) << 24) | 0x05070A;
            }
        // the bands that need drawing: top and bottom rows till a clear one, then the side columns between them
        // (an alpha of 1 or 2 in 255 doesn't show; a pixel of slack for the filtering)
        // (each row's clear middle, then the split that leaves the least to draw)
        int[] clear = new int[n];
        for (int y = 0; y < n; y++) {
            int c = n / 2;
            while (c > 0 && maxAlpha(px, n, c - 1, y, n - c + 1, y + 1) <= 2) c--;
            clear[y] = c;
        }
        int best = n * n;
        for (int t = 0; t <= n / 2; t++) {
            int l = 0;
            for (int y = t; y < n - t; y++) l = Math.max(l, clear[y]);
            int area = 2 * t * n + 2 * l * (n - 2 * t);
            if (area < best) {
                best = area;
                vigRows = Math.min(n / 2, t + 1);
                vigCols = Math.min(n / 2, l + 1);
            }
        }
        GImage img = pf.newImage(n, n);
        img.setPixels(px, n, n);
        return img;
    }

    private static int maxAlpha(int[] px, int n, int x0, int y0, int x1, int y1) {
        int m = 0;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) m = Math.max(m, px[y * n + x] >>> 24);
        return m;
    }

    /** A sprite drawn centred, size in screen px, faded. */
    void glow(Gfx g, GImage img, float x, float y, float size, float alpha) {
        float h = size / 2;
        int W = g.width(), H = g.height();
        // (off the screen: nothing to draw, and a big one would still cost its whole area on some canvases)
        if (alpha <= 0.004f || x + h < 0 || y + h < 0 || x - h > W || y - h > H) return;
        // the area of soft pictures blended this frame, in screens: past the cap smoke is left out (a street of
        // burning blocks seen close is otherwise dozens of screens of smoke over each other, on any phone's GPU)
        float area = (Math.min(W, x + h) - Math.max(0, x - h)) * (Math.min(H, y + h) - Math.max(0, y - h)) / ((float) W * H);
        if (img == smoke && softArea + area > (effects == 0 ? 3 : effects == 2 ? 10 : 6)) return;
        softArea += area;
        g.image(img, x - h, y - h, size, size, alpha);
    }

    /** Screens' worth of glow and smoke drawn so far this frame. */
    private float softArea;

    /**
     * A label over the map: dp size, an outline so it reads over anything. It takes its place among this frame's
     * labels and is left out if it would land on one already there, or outside the map area the bars leave free.
     */
    public void label(Gfx g, String s, float x, float y, float sizeDp, int color, int align, boolean bold) {
        float sz = sizeDp * dp, tw = g.textWidth(s, sz, bold);
        float x0 = align == Gfx.ALIGN_CENTER ? x - tw / 2 : align == Gfx.ALIGN_RIGHT ? x - tw : x;
        float ly0 = y - sz * 0.95f, ly1 = y + sz * 0.35f;
        int k = (placedN - 1) * 4;
        boolean callers = justPlaced && placedN > 0 && x0 < placed[k + 2] && x0 + tw > placed[k] && ly0 < placed[k + 3] && ly1 > placed[k + 1];
        // unless the caller has just taken this label's place, it finds its own
        if (!callers && !place(x0 - 2 * dp, ly0, x0 + tw + 2 * dp, ly1)) return;
        labelAlways(g, s, x, y, sizeDp, color, align, bold);
    }

    /** A label drawn whatever else is there (its place already taken, or a mark that must show). */
    public void labelAlways(Gfx g, String s, float x, float y, float sizeDp, int color, int align, boolean bold) {
        justPlaced = false;
        if (noLabels) return;
        // never under the interface's own slots (the radio, a note, the minimap): it would read through them
        if (hudN > 0) {
            float sz = sizeDp * dp, tw = g.textWidth(s, sz, bold);
            float x0 = align == Gfx.ALIGN_CENTER ? x - tw / 2 : align == Gfx.ALIGN_RIGHT ? x - tw : x, ly0 = y - sz * 0.95f, ly1 = y + sz * 0.35f;
            for (int k = 0; k < hudN * 4; k += 4)
                if (x0 < placed[k + 2] && x0 + tw > placed[k] && ly0 < placed[k + 3] && ly1 > placed[k + 1]) return;
        }
        if (deferLabels && lqN < lqText.length) {
            // while the map's marks are still being drawn, the words wait, so no dot, symbol or badge lands on them
            int k = lqN++;
            lqText[k] = s;
            lqXY[k * 3] = x;
            lqXY[k * 3 + 1] = y;
            lqXY[k * 3 + 2] = sizeDp;
            lqColor[k] = color;
            lqStyle[k] = (byte) (align | (bold ? 4 : 0));
            return;
        }
        g.color(color);
        g.textHalo(s, x, y, sizeDp * dp, align, bold, 0xD0000000, Math.max(1.2f, 1.3f * dp));
    }

    // the labels placed while the overlays and the modules draw their marks, drawn over all of them at the end
    private boolean deferLabels;
    private final String[] lqText = new String[384];
    private final float[] lqXY = new float[384 * 3];
    private final int[] lqColor = new int[384];
    private final byte[] lqStyle = new byte[384];
    private int lqN;

    /** Draws the labels that waited: the first placed (the most important) last, so on top. */
    private void flushLabels(Gfx g) {
        deferLabels = false;
        float hw = Math.max(1.2f, 1.3f * dp);
        for (int k = lqN - 1; k >= 0; k--) {
            g.color(lqColor[k]);
            g.textHalo(lqText[k], lqXY[k * 3], lqXY[k * 3 + 1], lqXY[k * 3 + 2] * dp, lqStyle[k] & 3, (lqStyle[k] & 4) != 0, 0xD0000000, hw);
            lqText[k] = null;
        }
        lqN = 0;
    }

    // where labels may go this frame (the map area the bars leave free), and areas the interface keeps for itself
    private float areaX0 = -1e9f, areaY0 = -1e9f, areaX1 = 1e9f, areaY1 = 1e9f;
    private final float[] keep = new float[4 * 16];
    private int keepN;
    /** This frame's areas of the interface: the first of the placed rectangles (labels drawn regardless skip them). */
    private int hudN;

    /** For the next frame drawn only: labels stay inside this screen rectangle. */
    public void labelArea(float x0, float y0, float x1, float y1) {
        areaX0 = x0;
        areaY0 = y0;
        areaX1 = x1;
        areaY1 = y1;
    }

    /** For the next frame drawn only: no labels in this screen rectangle (the radio, a note). */
    public void keepOut(float x0, float y0, float x1, float y1) {
        if (keepN >= 16 || x1 <= x0 || y1 <= y0) return;
        int k = keepN++ * 4;
        keep[k] = x0;
        keep[k + 1] = y0;
        keep[k + 2] = x1;
        keep[k + 3] = y1;
    }

    public void draw(Gfx g, Camera cam, float dt) {
        if (w == null) {
            drawNation(g, cam, dt);
            return;
        }
        time += dt;
        frameDt = dt;
        if (w.fires != null) {
            windX = (float) Math.cos(w.fires.wind);
            windY = (float) Math.sin(w.fires.wind);
        }
        dp = cam.dp;
        map.refresh();
        float z = cam.zoom;
        softArea = 0;
        if (useSprites) {
            if (sprites == null) {
                sprites = new SpriteAtlas(pf, SpriteAtlas.pagesFor(pf));
                roofSprites = new SpriteAtlas(pf, Math.max(4, SpriteAtlas.pagesFor(pf) / 2));
            }
            if (spritesDp != dp) {
                sprites.clear();
                roofSprites.clear();
                spritesDp = dp;
            }
            sprites.frame();
            roofSprites.frame();
        } else trimSprites();
        if (prof != null) profT = profClock != null ? profClock.ns() : System.nanoTime();
        // the Clean style: effects a step down from the player's choice for this frame (Fires and Juice read it too)
        int chosenFx = effects;
        if (clean) effects = Math.max(0, effects - 1);
        try {
            drawWorld(g, cam, dt, z);
        } finally {
            effects = chosenFx;
        }
    }

    private void drawWorld(Gfx g, Camera cam, float dt, float z) {
        int bg = clean ? MapPainter.CLEAN[Tile.DEEP] : MapPainter.GROUND[Tile.DEEP];
        g.color(bg);
        g.fillRect(0, 0, g.width(), g.height());
        // the ground's pictures: kept as one picture the size of the screen while they and the camera stay the same (a
        // software canvas only, see StillLayer; the blood isn't in it: in a fight it changes every few frames)
        long gen = ((long) map.gen << 32) ^ (np != null ? np.gen & 0xFFFFFFFFL : 0);
        ground(groundLayer.begin(g, softCanvas, true, bg, gen), cam);
        groundLayer.end(1);
        prof(0);
        float x0 = cam.x0() - 80, y0 = cam.y0() - 80, x1 = cam.x1() + 80, y1 = cam.y1() + 80;
        smoothLines(g, cam, x0, y0, x1, y1);
        prof(1);
        juice.v_blood = blood && !clean;
        juice.update(w, cam, dt, this);
        if (z >= 0.3f && blood && !clean) decals(g, cam, x0, y0, x1, y1);
        if (z >= LITTER_ZOOM && !clean) litter(g, cam);
        if (!clean) juice.ground(g, cam); // (Clean: no scorch marks or stains)
        prof(2);
        if (z >= 0.3f) {
            if (clean) cleanBodies(g, cam, x0, y0, x1, y1);
            else bodies(g, cam, x0, y0, x1, y1);
        }
        if (z >= 0.18f && z < 0.6f && !clean) crowd.draw(g, cam);
        prof(3);
        if (z >= 0.22f) buildings(g, cam, x0, y0, x1, y1);
        prof(4);
        if (np != null && !clean) clouds(g, cam);
        if (clean) cleanNight(g, cam);
        else nightShade(g, cam);
        prof(5);
        if (clean) {
            if (z >= 0.22f) cleanVehicles(g, cam, x0, y0, x1, y1);
            else vehicleDots(g, cam);
            prof(6);
            cleanPeople(g, cam, x0, y0, x1, y1);
            prof(7);
            cleanEffects(g, cam, x0, y0, x1, y1);
        } else {
            if (z >= 0.22f) vehicles(g, cam, x0, y0, x1, y1, false);
            prof(6);
            people(g, cam, x0, y0, x1, y1);
            prof(7);
            if (z >= 0.22f) vehicles(g, cam, x0, y0, x1, y1, true);
            else vehicleDots(g, cam);
            prof(6);
            effects(g, cam, x0, y0, x1, y1);
        }
        juice.draw(g, cam, this);
        prof(8);
        lqN = 0;
        deferLabels = true;
        overlays(g, cam);
        prof(9);
        for (int i = 0; i < w.modules.size(); i++) w.modules.get(i).draw(g, cam, this);
        prof(10);
        flushLabels(g);
        prof(11);
        areaX0 = areaY0 = -1e9f;
        areaX1 = areaY1 = 1e9f;
        if (brushX >= 0 && time - brushT < 0.8f) {
            g.color(brushColor);
            float bx = cam.toScreenX(brushX), by = cam.toScreenY(brushY), br = Math.max(brushR * z, 6 * dp);
            g.strokeCircle(bx, by, br, 2 * dp);
            g.color(MapPainter.alpha(brushColor, 0.18f));
            g.fillCircle(bx, by, br);
        }
        if (aimX >= 0) reticle(g, cam);
        if (!clean) {
            vignette(vignetteLayer.begin(g, softCanvas, false, 0, 0), g);
            vignetteLayer.end(1);
        }
        prof(12);
    }

    /** Profiling (desktop benches only): time spent in each phase of the frame, added up in ns; null when off. */
    public long[] prof;
    public static final String[] PROF_NAMES = {"ground", "lines", "decals", "bodies", "buildings", "night", "vehicles", "people", "effects", "overlays", "modules", "labels", "vignette"};
    private long profT;
    /** The clock the phases are timed by (a bench sets the thread's CPU time; null for the wall clock). */
    public ProfClock profClock;

    public interface ProfClock {
        long ns();
    }

    private void prof(int phase) {
        if (prof == null) return;
        long t = profClock != null ? profClock.ns() : System.nanoTime();
        prof[phase] += t - profT;
        profT = t;
    }

    /** The aim of a strike waiting to be confirmed: a pulsing reticle with the blast's reach. */
    private void reticle(Gfx g, Camera cam) {
        float x = cam.toScreenX(aimX), y = cam.toScreenY(aimY);
        float r = Math.max(aimR * cam.zoom, 14 * dp), pulse = 0.5f + 0.5f * (float) Math.sin(time * 6);
        g.color(0x40FF3020);
        g.fillCircle(x, y, r);
        g.color(0xFFFF5040);
        g.strokeCircle(x, y, r, 2 * dp);
        g.strokeCircle(x, y, r * (0.35f + 0.1f * pulse), 1.5f * dp);
        float a = r + 8 * dp, b = r * 0.5f;
        g.line(x - a, y, x - b, y, 2 * dp);
        g.line(x + b, y, x + a, y, 2 * dp);
        g.line(x, y - a, x, y - b, 2 * dp);
        g.line(x, y + b, x, y + a, 2 * dp);
    }

    // ------------------------------------------------------------------ ground

    private long paintBudgetNs = 6_000_000L;
    /** Drawing off the screen (a clip being exported): every picture in view is painted now, whatever it takes. */
    public boolean offline;
    private float lastCx, lastCy, lastZ, stillT;
    private int framesDrawn;

    private void ground(Gfx g, Camera cam) {
        if (np != null) {
            groundNation(g, cam);
            return;
        }
        float z = cam.zoom;
        float worldPx = w.r.px();
        // the whole-region picture underneath everything (and on its own when far out)
        g.image(map.regionImage, cam.toScreenX(0), cam.toScreenY(0), worldPx * z, worldPx * z);
        framesDrawn++;
        // still camera: paint more each frame (and the ring round the view)
        boolean still = Math.abs(cam.cx - lastCx) * z < 1 && Math.abs(cam.cy - lastCy) * z < 1 && Math.abs(z - lastZ) < 0.0005f;
        stillT = still ? stillT + 0.016f : 0;
        lastCx = cam.cx;
        lastCy = cam.cy;
        lastZ = z;
        if (z < 0.1f) return;
        int lvl = MapPainter.levelFor(z);
        float chunkPx = MapPainter.CHUNK * Tile.SIZE;
        int n = w.r.W / MapPainter.CHUNK;
        int cx0 = Math.max(0, (int) (cam.x0() / chunkPx)), cy0 = Math.max(0, (int) (cam.y0() / chunkPx));
        int cx1 = Math.min(n - 1, (int) (cam.x1() / chunkPx)), cy1 = Math.min(n - 1, (int) (cam.y1() / chunkPx));
        long budget = offline ? 2_000_000_000L : framesDrawn < 20 ? 40_000_000L : stillT > 0.25f ? 14_000_000L : paintBudgetNs;
        long t0 = System.nanoTime();
        // paint the chunks nearest the middle first
        float mx = (cx0 + cx1) / 2f, my = (cy0 + cy1) / 2f;
        int rings = Math.max(cx1 - cx0, cy1 - cy0);
        for (int ring = 0; ring <= rings; ring++)
            for (int cy = cy0; cy <= cy1; cy++)
                for (int cx = cx0; cx <= cx1; cx++) {
                    if ((int) Math.max(Math.abs(cx - mx), Math.abs(cy - my)) != ring) continue;
                    boolean may = System.nanoTime() - t0 < budget;
                    GImage img = map.chunk(cx, cy, lvl, may);
                    if (img == null) {
                        // a coarser one stands in: a middle one is cheap to paint, so make that if nothing better is there
                        for (int l = lvl - 1; l >= 0 && img == null; l--) img = map.chunk(cx, cy, l, false);
                        if ((img == null || !map.has(cx, cy, Math.min(1, lvl))) && lvl >= 1 && System.nanoTime() - t0 < budget + 4_000_000L)
                            img = map.chunk(cx, cy, 1, true);
                        if (img == null) img = map.chunk(cx, cy, 0, true);
                    }
                    if (img == null) continue;
                    float sx = cam.toScreenX(cx * chunkPx), sy = cam.toScreenY(cy * chunkPx);
                    g.image(img, sx, sy, chunkPx * z + 0.75f, chunkPx * z + 0.75f);
                }
        // with time to spare, the ring just outside the view
        if (stillT > 0.5f) {
            for (int cy = Math.max(0, cy0 - 1); cy <= Math.min(n - 1, cy1 + 1); cy++)
                for (int cx = Math.max(0, cx0 - 1); cx <= Math.min(n - 1, cx1 + 1); cx++) {
                    if (cx >= cx0 && cx <= cx1 && cy >= cy0 && cy <= cy1) continue;
                    if (System.nanoTime() - t0 > budget) return;
                    map.chunk(cx, cy, lvl, true);
                }
        }
    }

    /** From this zoom the streets show what the outbreak has left on them. */
    static final float LITTER_ZOOM = 1.2f;
    /** How far the outbreak has gone (0..1: the share of the dead among the dead and living), eased, and when it was last read. */
    private float litterLevel = -1, litterT = -99;

    /**
     * Litter, debris and things dropped in flight on the roads and pavements, more as the outbreak goes on: each tile
     * has its own few things (from a hash of where it is), and shows them once the outbreak is far enough along.
     * Shapes only a few pixels across, so drawn straight: a few hundred a frame at the closest zoom.
     */
    private void litter(Gfx g, Camera cam) {
        if (time - litterT > 1 || litterLevel < 0) {
            // the dead against the living within a kilometre or so of the view (read once a second)
            Ents e = w.e;
            int zs = 0, cs = 0;
            float qx = cam.cx, qy = cam.cy, qr = 1200 * 1200;
            for (int i = 0; i < e.top; i++) {
                if (e.loc[i] != Ents.FREE) continue;
                float dx = e.x[i] - qx, dy = e.y[i] - qy;
                if (dx * dx + dy * dy > qr) continue;
                if (e.kind[i] == Ents.ZOMBIE) zs++;
                else if (e.kind[i] == Ents.CIV) cs++;
            }
            float lv = zs + cs > 0 ? Math.min(1, zs * 1.6f / (zs + cs)) : 0;
            litterLevel = litterLevel < 0 ? lv : litterLevel + (lv - litterLevel) * 0.2f;
            litterT = time;
        }
        float lv = litterLevel;
        Region r = w.r;
        float z = cam.zoom;
        int tx0 = (int) Math.floor(cam.x0() / 16), ty0 = (int) Math.floor(cam.y0() / 16);
        int tx1 = (int) Math.floor(cam.x1() / 16), ty1 = (int) Math.floor(cam.y1() / 16);
        float u = z * 1.8f; // things a few tens of centimetres across
        long seed = w.seed * 31L + 7;
        for (int ty = ty0; ty <= ty1; ty++)
            for (int tx = tx0; tx <= tx1; tx++) {
                int t = r.tResident(tx, ty);
                if (t < 0) continue;
                long cell = (long) ty * 65536 + tx;
                if (t == Tile.RUBBLE) {
                    rubble(g, cam.toScreenX(tx * 16), cam.toScreenY(ty * 16), 16 * z, seed, cell);
                    continue;
                }
                if (t == Tile.BARRICADE) {
                    planks(g, cam.toScreenX(tx * 16), cam.toScreenY(ty * 16), 16 * z, seed, cell);
                    continue;
                }
                if (lv < 0.02f || !Tile.roadish(t) && t != Tile.PAVEMENT && t != Tile.PLAZA && t != Tile.LOT) continue;
                for (int k = 0; k < 3; k++) {
                    if (Rng.unit(seed, cell, k * 7) > lv * (t == Tile.PAVEMENT ? 0.5f : 0.3f)) continue;
                    float px = cam.toScreenX(tx * 16 + Rng.unit(seed, cell, k * 7 + 1) * 16), py = cam.toScreenY(ty * 16 + Rng.unit(seed, cell, k * 7 + 2) * 16);
                    float a = Rng.unit(seed, cell, k * 7 + 3) * 6.283f, ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                    int kind = (int) (Rng.unit(seed, cell, k * 7 + 4) * 9);
                    switch (kind) {
                        case 0: case 1: // paper, a flattened box
                            g.color(kind == 0 ? 0xC8E8E4D8 : 0xD0A88A5E);
                            g.line(px - ca * u * 0.6f, py - sa * u * 0.6f, px + ca * u * 0.6f, py + sa * u * 0.6f, u * (kind == 0 ? 0.8f : 1.2f));
                            break;
                        case 2: // a can, a bottle
                            g.color(0xE0B0B4B8);
                            g.line(px, py, px + ca * u * 0.5f, py + sa * u * 0.5f, u * 0.3f);
                            break;
                        case 3: // a bin bag, split
                            g.color(0xF0202226);
                            g.fillCircle(px, py, u * 0.7f);
                            g.color(0xC0D8D0B0);
                            g.fillCircle(px + ca * u * 0.6f, py + sa * u * 0.6f, u * 0.25f);
                            break;
                        case 4: // a dropped suitcase or bag
                            g.color(Rng.unit(seed, cell, k * 7 + 5) < 0.5f ? 0xFF5A3A24 : 0xFF2A3A5A);
                            g.line(px - ca * u * 0.45f, py - sa * u * 0.45f, px + ca * u * 0.45f, py + sa * u * 0.45f, u * 0.7f);
                            break;
                        case 5: // clothes, a coat
                            g.color(MapPainter.alpha(CIV[(int) (Rng.unit(seed, cell, k * 7 + 5) * CIV.length)], 0.85f));
                            g.fillCircle(px, py, u * 0.5f);
                            g.fillCircle(px + ca * u * 0.5f, py + sa * u * 0.5f, u * 0.35f);
                            break;
                        default: // debris: glass, brick and shards
                            g.color(kind == 6 ? 0xB0C8D8E0 : kind == 7 ? 0xE0804A3A : 0xD0707070);
                            g.line(px, py, px + ca * u * 0.35f, py + sa * u * 0.35f, u * 0.3f);
                            g.line(px + sa * u * 0.6f, py - ca * u * 0.6f, px + sa * u * 0.6f + ca * u * 0.25f, py - ca * u * 0.6f + sa * u * 0.25f, u * 0.25f);
                    }
                }
            }
    }

    private final float[] slab = new float[8];

    /** A collapsed building's tile, close up: broken slabs of concrete, bricks, a beam, bent rebar, dust. */
    private void rubble(Gfx g, float x, float y, float s, long seed, long cell) {
        for (int k = 0; k < 2; k++) {
            float cx = x + s * (0.2f + 0.6f * Rng.unit(seed, cell, 40 + k)), cy = y + s * (0.2f + 0.6f * Rng.unit(seed, cell, 42 + k));
            float a = Rng.unit(seed, cell, 44 + k) * 6.283f, ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            float hw = s * (0.18f + 0.12f * Rng.unit(seed, cell, 46 + k)), hh = hw * 0.6f;
            slab[0] = cx - ca * hw + sa * hh; slab[1] = cy - sa * hw - ca * hh;
            slab[2] = cx + ca * hw * 0.9f + sa * hh * 0.7f; slab[3] = cy + sa * hw * 0.9f - ca * hh * 0.7f;
            slab[4] = cx + ca * hw - sa * hh; slab[5] = cy + sa * hw + ca * hh;
            slab[6] = cx - ca * hw * 0.7f - sa * hh; slab[7] = cy - sa * hw * 0.7f + ca * hh;
            g.color(0x50000000);
            g.fillPoly(slab, 4);
            for (int q = 0; q < 8; q += 2) { slab[q] -= s * 0.04f; slab[q + 1] -= s * 0.05f; }
            g.color(k == 0 ? 0xFF9A948C : 0xFF7E7870);
            g.fillPoly(slab, 4);
            // rebar sticking out of the broken edge
            g.color(0xFF4A3A30);
            g.line(slab[2], slab[3], slab[2] + ca * s * 0.15f + sa * s * 0.05f, slab[3] + sa * s * 0.15f - ca * s * 0.05f, Math.max(0.7f, s * 0.025f));
        }
        // bricks, and a charred beam across the heap
        g.color(0xFF8A4A36);
        for (int k = 0; k < 3; k++) {
            float bx = x + s * Rng.unit(seed, cell, 50 + k), by = y + s * Rng.unit(seed, cell, 53 + k);
            g.fillRect(bx, by, s * 0.1f, s * 0.06f);
        }
        if (Rng.unit(seed, cell, 56) < 0.5f) {
            float a = Rng.unit(seed, cell, 57) * 3.14f, ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            float cx = x + s / 2, cy = y + s / 2;
            g.color(0xFF3A2A20);
            g.line(cx - ca * s * 0.45f, cy - sa * s * 0.45f, cx + ca * s * 0.45f, cy + sa * s * 0.45f, s * 0.08f);
        }
    }

    /** A barricade's tile, close up: planks nailed across, one askew. */
    private void planks(Gfx g, float x, float y, float s, long seed, long cell) {
        float pw = s * 0.17f;
        for (int k = 0; k < 3; k++) {
            float yy = y + s * (0.22f + 0.28f * k), tilt = (Rng.unit(seed, cell, 60 + k) - 0.5f) * s * (k == 1 ? 0.5f : 0.15f);
            g.color(0x60000000);
            g.line(x + s * 0.02f, yy - tilt + pw * 0.35f, x + s * 0.98f, yy + tilt + pw * 0.35f, pw);
            g.color(k == 1 ? 0xFFA07A4C : 0xFF8A6438);
            g.line(x + s * 0.02f, yy - tilt, x + s * 0.98f, yy + tilt, pw);
            g.color(0xFF2A2420);
            g.fillCircle(x + s * 0.12f, yy - tilt * 0.8f, Math.max(0.6f, pw * 0.14f));
            g.fillCircle(x + s * 0.88f, yy + tilt * 0.8f, Math.max(0.6f, pw * 0.14f));
        }
    }

    private void decals(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Effects fx = w.fx;
        float z = cam.zoom;
        boolean detail = z > 0.7f;
        // with sprites: the zoom in 4% steps, the fading in eight, where the spatter lands in four each way
        int zq = Math.round((float) (Math.log(z) / LOG_STEP));
        boolean cache = sprites != null && zq > -250 && zq < 250;
        float zs = cache ? (float) Math.exp(zq * LOG_STEP) : z;
        for (int k = 0; k < fx.dCount; k++) {
            float x = fx.dx[k], y = fx.dy[k];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            // older splashes dry darker and fade as newer ones take their place
            int age = (fx.dHead - 1 - k + Effects.DECALS) % Effects.DECALS;
            float fresh = 1 - (float) age / Effects.DECALS;
            int h = k * 0x9E3779B1;
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            int size = Math.max(0, Math.min(3, fx.dsize[k]));
            if (cache) {
                int fq = Math.min(7, (int) (fresh * 8)), oxq = ((h >> 8) & 15) >> 2, oyq = ((h >> 12) & 15) >> 2;
                long key = 8L | (long) (zq + 256) << 4 | (long) size << 13 | (long) fq << 15 | (detail ? 1L : 0) << 18
                        | (long) (detail ? oxq : 0) << 19 | (long) (detail ? oyq : 0) << 22 | (fresh > 0.8f ? 1L : 0) << 25;
                int sp = sprites.find(key);
                if (sp < 0) {
                    float rad = Math.max((2 + size) * zs, 1.5f * dp);
                    sp = sprites.add(key, (int) Math.ceil(rad * 4.2f + 4));
                    if (sp >= 0) {
                        float fr = (fq + 0.5f) / 8;
                        Gfx sg = sprites.begin(sp);
                        decal(sg, 0, 0, rad, (int) (70 + 100 * fr), fresh > 0.8f, detail, (oxq * 4 + 1.5f) / 7.5f - 1, (oyq * 4 + 1.5f) / 7.5f - 1);
                        sprites.end(sg);
                    }
                }
                if (sp >= 0) {
                    sprites.draw(g, sp, sx, sy);
                    continue;
                }
            }
            float rad = Math.max((2 + size) * z, 1.5f * dp);
            decal(g, sx, sy, rad, (int) (70 + 100 * fresh), fresh > 0.8f, detail, ((h >> 8) & 15) / 7.5f - 1, ((h >> 12) & 15) / 7.5f - 1);
        }
    }

    /** A pool of blood at (sx, sy): its alpha a, fresh red or dried, with spatter round it at (ox, oy) of its size. */
    private void decal(Gfx g, float sx, float sy, float rad, int a, boolean fresh, boolean detail, float ox, float oy) {
        g.color((a << 24) | (fresh ? 0x6A0A0A : 0x4A0A08));
        g.fillCircle(sx, sy, rad);
        if (detail) {
            // spatter round the pool
            g.fillCircle(sx + ox * rad * 1.4f, sy + oy * rad * 1.4f, rad * 0.4f);
            g.fillCircle(sx - oy * rad * 1.2f, sy + ox * rad * 1.1f, rad * 0.25f);
            g.color(((a / 2) << 24) | 0x200404);
            g.fillCircle(sx - rad * 0.15f, sy - rad * 0.1f, rad * 0.55f);
        }
    }

    /** A zombie's body: the game seconds it lies (Combat.killZombie), how long it takes to fall, and to fade at the end. */
    private static final float ZOMBIE_BODY_T = 40, FALL_T = 0.3f, FADE_T = 3;
    /** The alpha the next corpse is drawn at (1.7: a body fading before it's cleared). */
    private float corpseA = 1;

    private static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (1 - t) * (1 - t);
    }

    private void cc(Gfx g, int c) {
        g.color(corpseA >= 1 ? c : ((int) ((c >>> 24) * corpseA) << 24) | (c & 0xFFFFFF));
    }

    /** One of the dead lying at (sx, sy), facing (fx, fy): s and lw its size, c its clothes, ha and hb how it's flung. */
    private void corpse(Gfx g, float sx, float sy, float s, float lw, float fx, float fy, int c, boolean zed, boolean detail, int ha, int hb) {
        float dx = fx * s, dy = fy * s, nx = -fy * s, ny = fx * s;
        // the pool under them
        cc(g, zed ? 0x80281A10 : 0x90500808);
        g.fillCircle(sx + dx * 0.2f, sy + dy * 0.2f, lw * 1.5f);
        if (detail) {
            // sprawled: limbs flung out, the head turned
            float sa = ha / 7f - 0.5f, sb = hb / 7f - 0.5f;
            cc(g, MapPainter.shade(c, 0.75f));
            g.line(sx + dx * 0.4f, sy + dy * 0.4f, sx + dx * 0.4f + nx * (0.9f + sa) + dx * 0.4f, sy + dy * 0.4f + ny * (0.9f + sa) + dy * 0.4f, lw * 0.45f);
            g.line(sx + dx * 0.4f, sy + dy * 0.4f, sx + dx * 0.4f - nx * (0.9f + sb) + dx * sa, sy + dy * 0.4f - ny * (0.9f + sb) + dy * sa, lw * 0.45f);
            cc(g, zed ? 0xFF2A2E2C : MapPainter.shade(c, 0.5f));
            g.line(sx - dx * 0.4f, sy - dy * 0.4f, sx - dx * 1.4f + nx * 0.35f, sy - dy * 1.4f + ny * 0.35f, lw * 0.5f);
            g.line(sx - dx * 0.4f, sy - dy * 0.4f, sx - dx * 1.3f - nx * 0.4f * (1 + sa), sy - dy * 1.3f - ny * 0.4f * (1 + sa), lw * 0.5f);
        }
        cc(g, c);
        g.line(sx - dx * 0.6f, sy - dy * 0.6f, sx + dx * 0.6f, sy + dy * 0.6f, lw);
        cc(g, zed ? 0xFF7A8A86 : 0xFFD8B08C);
        g.fillCircle(sx + dx * 1.05f, sy + dy * 1.05f, lw * 0.42f);
    }

    private void bodies(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Ents e = w.e;
        float z = cam.zoom;
        // with sprites: the zoom in 4% steps, so a body's picture is made once for each way it lies
        int zq = Math.round((float) (Math.log(z) / LOG_STEP));
        float zs = sprites != null ? (float) Math.exp(zq * LOG_STEP) : z;
        float s = Math.max(4 * zs, 2.6f * dp), lw = Math.max(3.2f * zs, 1.8f * dp);
        boolean detail = z > 0.9f;
        int side = (int) Math.ceil(2 * (1.9f * s + lw) + 4);
        boolean cache = sprites != null && side <= SpriteAtlas.MAX && zq > -250 && zq < 250;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.BODY) continue;
            float x = e.x[i], y = e.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            boolean zed = e.kind[i] == Ents.ZOMBIE;
            int look = zed ? 0 : e.kind[i] == Ents.COP ? 1 : e.kind[i] == Ents.SOLDIER ? 2 : 3 + (e.uid[i] * 7) % CIV.length;
            int c = zed ? 0xFF46524F : e.kind[i] == Ents.COP ? 0xFF2A3F78 : e.kind[i] == Ents.SOLDIER ? 0xFF6A6440 : civColor(e.uid[i]);
            float a = e.face[i];
            int h = e.uid[i] * 0x9E3779B1;
            int ha = (h >> 4) & 7, hb = (h >> 9) & 7;
            int sprite = -1;
            // 1.7: one of the dead put down falls (a moment of toppling over) and, before it's cleared away, fades
            if (zed && (e.flags[i] & Ents.F_RISES) == 0) {
                float fresh = ZOMBIE_BODY_T - e.timer[i];
                if (fresh < 0.6f) juice.died(e.uid[i], x, y);
                if (fresh < FALL_T || e.timer[i] < FADE_T) {
                    float k = fresh < FALL_T ? 0.45f + 0.55f * ease(fresh / FALL_T) : 1;
                    corpseA = e.timer[i] < FADE_T ? Math.max(0, e.timer[i] / FADE_T) : 1;
                    corpse(g, sx, sy, s * k, lw, (float) Math.cos(a), (float) Math.sin(a), c, zed, detail, ha, hb);
                    corpseA = 1;
                    continue;
                }
            }
            if (cache) {
                int ab = Math.round(a / (float) (2 * Math.PI) * ANGLES);
                ab = ((ab % ANGLES) + ANGLES) % ANGLES;
                long key = 4L | (long) (zq + 256) << 3 | (long) ab << 12 | (long) look << 17 | (detail ? 1L : 0) << 21
                        | (long) (detail ? ha : 0) << 22 | (long) (detail ? hb : 0) << 25;
                sprite = sprites.find(key);
                if (sprite < 0) {
                    sprite = sprites.add(key, side);
                    if (sprite >= 0) {
                        float qa = (float) (ab * 2 * Math.PI / ANGLES);
                        Gfx sg = sprites.begin(sprite);
                        corpse(sg, 0, 0, s, lw, (float) Math.cos(qa), (float) Math.sin(qa), c, zed, detail, ha, hb);
                        sprites.end(sg);
                    }
                }
            }
            if (sprite >= 0) sprites.draw(g, sprite, sx, sy);
            else corpse(g, sx, sy, s, lw, (float) Math.cos(a), (float) Math.sin(a), c, zed, detail, ha, hb);
            if ((e.flags[i] & Ents.F_RISES) != 0 && e.timer[i] < 3) {
                // stirring
                g.color(0xA0D04040);
                g.strokeCircle(sx, sy, Math.max(6 * z, 5 * dp), 1.2f * dp);
            }
        }
    }

    // ------------------------------------------------------------------ buildings

    private int[] bIndex, bStart;
    private int indexed = -1, idxW;
    private int[] vis = new int[1024];

    /** Buildings by 32-tile chunk (by their top-left corner), so a frame only looks at the ones near the view. */
    private void indexBuildings() {
        Region r = w.r;
        idxW = r.W / 32 + 1;
        int cells = idxW * idxW;
        int[] count = new int[cells + 1];
        for (int b = 0; b < r.bCount; b++) count[(r.by(b) / 32) * idxW + r.bx(b) / 32]++;
        bStart = new int[cells + 1];
        for (int c = 0; c < cells; c++) bStart[c + 1] = bStart[c] + count[c];
        bIndex = new int[r.bCount];
        int[] fill = java.util.Arrays.copyOf(bStart, cells);
        for (int b = 0; b < r.bCount; b++) bIndex[fill[(r.by(b) / 32) * idxW + r.bx(b) / 32]++] = b;
        indexed = r.bCount;
        if (scorched == null || scorched.length < r.bCount) scorched = scorched == null ? new boolean[r.bCount] : java.util.Arrays.copyOf(scorched, r.bCount);
    }

    /** The buildings near the view into vis[]; returns how many. */
    private int visible(float x0, float y0, float x1, float y1) {
        Region r = w.r;
        if (indexed != r.bCount) indexBuildings();
        int tx0 = Math.max(0, (int) (x0 / 16) - 40), ty0 = Math.max(0, (int) (y0 / 16) - 40);
        int tx1 = Math.min(r.W - 1, (int) (x1 / 16) + 4), ty1 = Math.min(r.H - 1, (int) (y1 / 16) + 4);
        int n = 0;
        for (int cy = ty0 / 32; cy <= ty1 / 32; cy++)
            for (int cx = tx0 / 32; cx <= tx1 / 32; cx++) {
                int c = cy * idxW + cx;
                for (int k = bStart[c]; k < bStart[c + 1]; k++) {
                    int b = bIndex[k];
                    if (r.bfloors(b) <= 0) continue;
                    int bx = r.bx(b), by = r.by(b);
                    if (bx > tx1 || by > ty1 || bx + r.bw(b) < tx0 + 36 || by + r.bh(b) < ty0 + 36) continue;
                    if (n == vis.length) vis = java.util.Arrays.copyOf(vis, n * 2);
                    vis[n++] = b;
                }
            }
        return n;
    }

    private int visN;

    // the buildings drawn this frame: tiles, floors, roof colour, kind and an id (which picks the roof's details)
    private int[] dbx = new int[1024], dby = new int[1024], dbw = new int[1024], dbh = new int[1024], dbf = new int[1024],
            dbr = new int[1024], dbk = new int[1024], dbid = new int[1024];

    private void growDrawn(int n) {
        if (n <= dbx.length) return;
        int m = Math.max(n, dbx.length * 2);
        dbx = java.util.Arrays.copyOf(dbx, m);
        dby = java.util.Arrays.copyOf(dby, m);
        dbw = java.util.Arrays.copyOf(dbw, m);
        dbh = java.util.Arrays.copyOf(dbh, m);
        dbf = java.util.Arrays.copyOf(dbf, m);
        dbr = java.util.Arrays.copyOf(dbr, m);
        dbk = java.util.Arrays.copyOf(dbk, m);
        dbid = java.util.Arrays.copyOf(dbid, m);
    }

    private void buildings(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        int n;
        if (np != null) {
            n = visN = nationBuildings(x0, y0, x1, y1);
            if (w != null)
                for (int k = 0; k < n; k++) {
                    // burned (by encoded id: a chunk's buildings too), drawn charred from then on
                    if (w.fires.heat(dbid[k]) > 0) scorchedIds.add(dbid[k]);
                    if (!scorchedIds.isEmpty() && scorchedIds.contains(dbid[k])) dbr[k] = MapPainter.mix(dbr[k], 0xFF201A16, 0.7f);
                }
        } else {
            Region r = w.r;
            n = visN = visible(x0, y0, x1, y1);
            for (int k = 0; k < n; k++) {
                int b = vis[k];
                if (w.fires.heat(b) > 0) scorched[b] = true;
            }
            growDrawn(n);
            for (int k = 0; k < n; k++) {
                int b = vis[k];
                dbx[k] = r.bx(b);
                dby[k] = r.by(b);
                dbw[k] = r.bw(b);
                dbh[k] = r.bh(b);
                dbf[k] = r.bfloors(b);
                int roof = r.broof(b);
                if (scorched[b]) roof = MapPainter.mix(roof, 0xFF201A16, 0.7f);
                dbr[k] = roof;
                dbk[k] = r.bkind(b);
                dbid[k] = b;
            }
        }
        if (clean) {
            cleanBuildings(g, cam, n);
            return;
        }
        drawBuildings(g, cam, n);
        if (np == null && cam.zoom >= 1.2f) peeks(g, cam, n);
    }

    /**
     * 1.8: people hiding in a building with the dead in its street peek out (a face at a window by the door, now in
     * one building, now another). Drawn only: the counts inside are the sectors'.
     */
    private void peeks(Gfx g, Camera cam, int n) {
        Region r = w.r;
        float z = cam.zoom;
        int slot = (int) (time / 2.5f);
        for (int k = 0; k < n; k++) {
            int b = dbid[k];
            float dx = r.doorX(b), dy = r.doorY(b);
            int s = r.sectorOfPx(dx, dy);
            if (s < 0 || w.sec.popIn[s] <= 0 || w.sp.secZ[s] <= 0) continue;
            if (((b * 0x9E3779B1 + slot * 0x85EBCA6B) >>> 28) > 4) continue;
            // the window: on the wall by the door, a little in from it
            float cx = (dbx[k] + dbw[k] / 2f) * 16f, cy = (dby[k] + dbh[k] / 2f) * 16f;
            float vx = dx - cx, vy = dy - cy, vl = (float) Math.sqrt(vx * vx + vy * vy) + 0.01f;
            float inset = Math.min(dbw[k], dbh[k]) * 16f * 0.5f - 5;
            float px = cam.toScreenX(dx - vx / vl * 10 + (vy / vl) * 6), py = cam.toScreenY(dy - vy / vl * 10 - (vx / vl) * 6);
            if (inset < 4 || px < -20 || py < -20 || px > g.width() + 20 || py > g.height() + 20) continue;
            float wsz = Math.max(1.5f, 1.4f * z); // (a head in it the size of a person's)
            g.color(0xFF1A1E24);
            g.fillRect(px - wsz, py - wsz * 0.8f, wsz * 2, wsz * 1.6f);
            g.color(0xFFE6C29C);
            g.fillCircle(px + (float) Math.sin(time * 0.8f + b) * wsz * 0.35f, py, wsz * 0.55f);
        }
    }

    /** Buildings standing up: soft shadows, walls leaning away from the screen's middle, roofs. */
    private void drawBuildings(Gfx g, Camera cam, int n) {
        float z = cam.zoom;
        float ccx = cam.cx, ccy = cam.cy;
        // on a real-scale map the buildings rise out of the street pictures' roofs as the zoom grows, so nothing
        // jumps where they start being drawn (today's maps keep drawing them standing from the start)
        float rise = np != null ? clamp01((z - 0.22f) / 0.12f) : 1;
        float lk = lean3d ? 0.0016f * rise : 0;
        float maxLean = 60 * rise;
        boolean detail = z > 0.45f;
        nightNow = w != null ? 1 - w.daylight() : 0;
        // pass 0: soft shadows (the sun in the south-west... from the top left), pass 1: walls, pass 2: roofs
        for (int pass = 0; pass < 3; pass++) {
            for (int k = 0; k < n; k++) {
                int b = dbid[k];
                int floors = dbf[k];
                float wx = dbx[k] * 16f, wy = dby[k] * 16f, ww = dbw[k] * 16f, wh = dbh[k] * 16f;
                float sx = cam.toScreenX(wx), sy = cam.toScreenY(wy), sw = ww * z, sh = wh * z;
                float height = Math.min(40, floors) * 3.2f + 4;
                if (pass == 0) {
                    if (rise <= 0) continue;
                    float off = height * 0.32f * z * rise;
                    g.color(0x22000000);
                    g.fillRect(sx + off * 0.5f, sy + off * 0.65f, sw + off * 0.5f, sh + off * 0.5f);
                    g.color(0x26000000);
                    g.fillRect(sx + off * 0.25f, sy + off * 0.35f, sw + off * 0.3f, sh + off * 0.3f);
                    continue;
                }
                float lx = (wx + ww / 2 - ccx) * lk * height * z, ly = (wy + wh / 2 - ccy) * lk * height * z;
                float ll = (float) Math.sqrt(lx * lx + ly * ly);
                if (ll > maxLean * z * 2) {
                    lx *= maxLean * z * 2 / ll;
                    ly *= maxLean * z * 2 / ll;
                }
                int roof = dbr[k];
                if (pass == 1) {
                    if (!lean3d || rise <= 0) continue;
                    damageOf(b);
                    int wall = MapPainter.mix(MapPainter.shade(roof, 0.58f), 0xFF3C3E44, 0.35f);
                    if (ly < 0) face(g, sx, sy, sx + sw, sy, lx, ly, MapPainter.shade(wall, 1.12f), floors, -ly, detail);
                    if (lx > 0) face(g, sx + sw, sy, sx + sw, sy + sh, lx, ly, MapPainter.shade(wall, 0.86f), floors, lx, detail);
                    if (ly > 0) face(g, sx, sy + sh, sx + sw, sy + sh, lx, ly, MapPainter.shade(wall, 0.72f), floors, ly, detail);
                    if (lx < 0) face(g, sx, sy, sx, sy + sh, lx, ly, MapPainter.shade(wall, 1.0f), floors, -lx, detail);
                } else {
                    float rx = sx + lx, ry = sy + ly;
                    if (rx > g.width() || ry > g.height() || rx + sw < 0 || ry + sh < 0) continue;
                    if (roofSprites == null || !roofSprite(g, b, dbk[k], rx, ry, ww, wh, z, roof, detail))
                        roof(g, b, dbk[k], rx, ry, sw, sh, z, roof, detail);
                    // burned out and no longer burning: it smoulders
                    if (w != null && z >= 0.6f && effects > 0 && w.fires.heat(b) <= 0 && (np != null ? scorchedIds.contains(b) : scorched[b])) {
                        float ph = (time * 0.25f + (b & 15) * 0.13f) % 1f, sz = Math.min(Math.min(sw, sh) * 0.5f, 260 * dp);
                        glow(g, smoke, rx + sw * 0.5f + windX * ph * sz, ry + sh * 0.5f - ph * sz * 0.8f + windY * ph * sz, sz * (0.5f + ph), (1 - ph) * 0.45f);
                    }
                }
            }
        }
    }

    /** Roofs, apart from the people and vehicles so a city of roofs never pushes them out (null: drawn as shapes). */
    private SpriteAtlas roofSprites;

    /**
     * A roof as a sprite: drawn once for its building at the zoom in 4% steps and stretched the last bit to the
     * zoom (it sits exactly on its walls); false if it's too big for one, and it's drawn as shapes.
     */
    private boolean roofSprite(Gfx g, int b, int kind, float x, float y, float ww, float wh, float z, int roof, boolean detail) {
        int zq = Math.round((float) (Math.log(z) / LOG_STEP));
        if (zq < -250 || zq > 250) return false;
        float zs = (float) Math.exp(zq * LOG_STEP), rw = ww * zs, rh = wh * zs;
        int iw = (int) Math.ceil(rw) + 3, ih = (int) Math.ceil(rh) + 3;
        if (iw > SpriteAtlas.MAX || ih > SpriteAtlas.MAX) return false;
        // (the roof's colour in the key too: it changes when the building burns)
        long key = (long) (zq + 256) << 4 | (detail ? 1L : 0) << 13 | (long) ((roof * 0x9E3779B1) >>> 24) << 14 | ((long) b & 0xFFFFFFFFL) << 22;
        int s = roofSprites.find(key);
        if (s < 0) {
            s = roofSprites.add(key, iw, ih, 1, 1);
            if (s < 0) return false;
            Gfx sg = roofSprites.begin(s);
            roof(sg, b, kind, 0, 0, rw, rh, zs, roof, detail);
            roofSprites.end(sg);
        }
        roofSprites.drawScaled(g, s, x, y, z / zs);
        return true;
    }

    /** One wall between its base edge and the roof edge, with rows of windows when it shows enough. */
    private void face(Gfx g, float ax, float ay, float bx, float by, float lx, float ly, int c, int floors, float depth, boolean detail) {
        poly[0] = ax;
        poly[1] = ay;
        poly[2] = bx;
        poly[3] = by;
        poly[4] = bx + lx;
        poly[5] = by + ly;
        poly[6] = ax + lx;
        poly[7] = ay + ly;
        g.color(c);
        g.fillPoly(poly, 4);
        if (!detail || depth < 5) return;
        float ex = (bx - ax), ey = (by - ay), el = (float) Math.sqrt(ex * ex + ey * ey);
        if (el < 4) return;
        // a darker plinth at the foot, a pale cornice at the top
        g.color(0x30000000);
        g.line(ax + lx * 0.04f, ay + ly * 0.04f, bx + lx * 0.04f, by + ly * 0.04f, Math.max(1, depth * 0.08f));
        g.color(0x28FFFFFF);
        g.line(ax + lx * 0.97f, ay + ly * 0.97f, bx + lx * 0.97f, by + ly * 0.97f, Math.max(0.8f, depth * 0.04f));
        int rows = Math.min(floors, (int) (depth / 3.5f));
        if (rows <= 0) return;
        float lw = Math.max(1, depth / rows * 0.38f);
        float inset = Math.min(3, el * 0.1f) / el;
        // windows in bays along each floor, a few lit at night
        int cols = Math.max(1, Math.min(14, (int) (el / Math.max(3.5f, lw * 2.2f))));
        if (rows * cols > 90) cols = Math.max(1, 90 / rows);
        float span = 1 - inset * 2, cell = span / cols, gap = cell * 0.3f;
        boolean lit = nightNow > 0.3f;
        int seed = Float.floatToIntBits(ax * 7 + ay);
        // the windows of the wall in two batches, dark and lit (two calls to the canvas, not one a window)
        int nd = 0, nl = 0;
        if (rows * cols * 4 > winDark.length) {
            winDark = new float[rows * cols * 4];
            winLit = new float[rows * cols * 4];
            winBroke = new float[rows * cols * 4];
            winBoard = new float[rows * cols * 4];
        }
        int nb = 0, np2 = 0;
        for (int k = 0; k < rows; k++) {
            float f = (k + 0.55f) / (rows + 0.2f);
            float px = ax + lx * f, py = ay + ly * f;
            for (int q = 0; q < cols; q++) {
                float s0 = inset + q * cell + gap / 2, s1 = s0 + cell - gap;
                int h = (seed + k * 31 + q * 17) * 0x9E3779B1;
                float[] to;
                int at;
                if (faceBoarded && k == 0) {
                    // the ground floor boarded up
                    to = winBoard;
                    at = np2++ * 4;
                } else if (faceDmg > 0 && ((h >>> 16) & 255) < faceDmg * 255) {
                    to = winBroke;
                    at = nb++ * 4;
                } else if (lit && !faceScorch && ((h >>> 28) & 7) < 2) {
                    to = winLit;
                    at = nl++ * 4;
                } else {
                    to = winDark;
                    at = nd++ * 4;
                }
                to[at] = px + ex * s0;
                to[at + 1] = py + ey * s0;
                to[at + 2] = px + ex * s1;
                to[at + 3] = py + ey * s1;
            }
        }
        if (nd > 0) {
            g.color(0x60101826);
            g.lines(winDark, nd, lw);
        }
        if (nl > 0) {
            g.color(0xC8FFD890);
            g.lines(winLit, nl, lw);
        }
        if (nb > 0) {
            // broken: black holes, soot licking up from them when it burned
            g.color(0xF0060606);
            g.lines(winBroke, nb, lw * 1.1f);
        }
        if (np2 > 0) {
            g.color(0xFF8A6438);
            g.lines(winBoard, np2, lw * 1.3f);
            g.color(0xFF4A3420);
            g.lines(winBoard, np2, Math.max(0.6f, lw * 0.25f));
        }
        if (faceScorch) {
            // soot up the wall
            poly[0] = ax + lx * 0.3f; poly[1] = ay + ly * 0.3f;
            poly[2] = bx + lx * 0.3f; poly[3] = by + ly * 0.3f;
            poly[4] = bx + lx; poly[5] = by + ly;
            poly[6] = ax + lx; poly[7] = ay + ly;
            g.color(0x58140E0A);
            g.fillPoly(poly, 4);
        }
    }

    // a wall's windows, batched
    private float[] winDark = new float[4 * 128], winLit = new float[4 * 128], winBroke = new float[4 * 128], winBoard = new float[4 * 128];
    /** The building whose walls are being drawn: the share of its windows broken, burned, boarded up. */
    private float faceDmg;
    private boolean faceScorch, faceBoarded;

    /**
     * How damaged a building looks, in stages: windows broken as the outbreak round it goes on (more buildings, and
     * more of their windows), scorched and smouldering once it has burned, rubble when it comes down (the ground's).
     */
    private void damageOf(int b) {
        if (w == null) {
            faceScorch = faceBoarded = false;
            faceDmg = 0;
            return;
        }
        faceScorch = np != null ? scorchedIds.contains(b) : scorched[b];
        float lv = Math.max(0, litterLevel) * 0.9f, hb = ((b * 0x9E3779B1) >>> 24) / 255f;
        faceDmg = faceScorch ? 0.85f : hb < lv ? Math.min(0.7f, 0.15f + (lv - hb)) : 0;
        faceBoarded = false;
        Region r = w.r;
        if ((b & Chunk.CHUNK_FLAG) != 0 && r.store.chunk(Chunk.chunkOf(b)) == null) return;
        float dx = r.doorX(b);
        if (dx < 0) return;
        int tx = (int) (dx / Tile.SIZE), ty = (int) (r.doorY(b) / Tile.SIZE);
        for (int j = -1; j <= 1 && !faceBoarded; j++)
            for (int q = -1; q <= 1; q++)
                if (r.tResident(tx + q, ty + j) == Tile.BARRICADE) {
                    faceBoarded = true;
                    break;
                }
    }

    private static final int SHAPE_FLAT = 0, SHAPE_PITCHED = 1;
    float nightNow;

    private void roof(Gfx g, int b, int kind, float x, float y, float rw, float rh, float z, int roof, boolean detail) {
        if (kind == Region.B_STADIUM || kind == Region.B_CAPITOL || kind == Region.B_CATHEDRAL) {
            landmarkRoof(g, kind, x, y, rw, rh, z, roof);
            return;
        }
        int shape = Data.pitched(kind) ? SHAPE_PITCHED : SHAPE_FLAT;
        int hb = b * 0x9E3779B1;
        hb ^= hb >>> 13;
        if (shape == SHAPE_PITCHED) {
            // two slopes either side of the ridge, one in the sun, laid in courses of tiles
            boolean wide = rw >= rh;
            int sun = MapPainter.shade(roof, 1.08f), lee = MapPainter.shade(roof, 0.8f);
            g.color(sun);
            if (wide) g.fillRect(x, y, rw, rh / 2 + 0.5f);
            else g.fillRect(x, y, rw / 2 + 0.5f, rh);
            g.color(lee);
            if (wide) g.fillRect(x, y + rh / 2, rw, rh / 2);
            else g.fillRect(x + rw / 2, y, rw / 2, rh);
            if (detail) {
                float lw = Math.max(1, z * 1.4f);
                // tile courses parallel to the ridge
                float step = Math.max(2.2f, 2.6f * z);
                float across = wide ? rh : rw;
                int courses = Math.min(24, (int) (across / step));
                g.color(0x22000000);
                for (int k = 1; k < courses; k++) {
                    float o = k * across / courses;
                    if (Math.abs(o - across / 2) < step * 0.6f) continue;
                    if (wide) g.line(x + 0.5f, y + o, x + rw - 0.5f, y + o, Math.max(0.7f, z * 0.5f));
                    else g.line(x + o, y + 0.5f, x + o, y + rh - 0.5f, Math.max(0.7f, z * 0.5f));
                }
                // weathering: a darker streak of moss or soot
                g.color(0x16000000);
                if (wide) g.fillRect(x + rw * (0.1f + (hb & 7) * 0.08f), y + rh / 2, rw * 0.22f, rh / 2);
                else g.fillRect(x + rw / 2, y + rh * (0.1f + (hb & 7) * 0.08f), rw / 2, rh * 0.22f);
                // the ridge cap, the eaves' shadow
                g.color(MapPainter.shade(roof, 0.6f));
                if (wide) g.line(x + 1, y + rh / 2, x + rw - 1, y + rh / 2, lw);
                else g.line(x + rw / 2, y + 1, x + rw / 2, y + rh - 1, lw);
                g.color(0x30000000);
                if (wide) g.fillRect(x, y + rh - lw, rw, lw);
                else g.fillRect(x + rw - lw, y, lw, rh);
                if (kind == Region.B_HOUSE && ((hb >> 4) & 3) == 0 && rw > 14 * z && rh > 10 * z) {
                    // solar panels on the sunny slope
                    g.color(0xFF1E2E4A);
                    float sx0 = x + rw * 0.18f, sy0 = y + rh * 0.12f;
                    float pw = wide ? rw * 0.5f : rw * 0.32f, ph = wide ? rh * 0.3f : rh * 0.6f;
                    g.fillRect(sx0, sy0, pw, ph);
                    g.color(0x50A8C8F0);
                    int cells = Math.max(2, (int) (pw / Math.max(2, 3 * z)));
                    for (int c = 1; c < cells; c++) g.line(sx0 + c * pw / cells, sy0, sx0 + c * pw / cells, sy0 + ph, 1);
                    g.line(sx0, sy0 + ph / 2, sx0 + pw, sy0 + ph / 2, 1);
                }
                if (kind == Region.B_HOUSE && (b & 3) != 0 && rw > 8) {
                    // a chimney, with its shadow and a dark pot
                    float cs = Math.max(2, 3 * z);
                    float cx = x + rw * 0.72f, cy = y + rh * 0.2f;
                    g.color(0x40000000);
                    g.fillRect(cx + cs * 0.4f, cy + cs * 0.5f, cs, cs);
                    g.color(0xFF7A5548);
                    g.fillRect(cx, cy, cs, cs);
                    g.color(0xFF2A2220);
                    g.fillRect(cx + cs * 0.3f, cy + cs * 0.3f, cs * 0.4f, cs * 0.4f);
                } else if (kind == Region.B_BARN) {
                    g.color(0x60E8E0D0);
                    g.line(x, y, x + rw, y + rh, Math.max(1, z));
                    g.line(x + rw, y, x, y + rh, Math.max(1, z));
                } else if (kind == Region.B_CHURCH) {
                    g.color(0xFFE8E0D0);
                    float cx = x + rw / 2, cy = y + rh / 2, s = Math.min(rw, rh) * 0.3f;
                    g.line(cx - s * 0.5f, cy - s * 0.2f, cx + s * 0.5f, cy - s * 0.2f, Math.max(1, z * 1.6f));
                    g.line(cx, cy - s * 0.8f, cx, cy + s * 0.8f, Math.max(1, z * 1.6f));
                }
            }
        } else {
            // a flat roof: the deck inside a parapet, light catching the top-left edge, shadow under the far side
            g.color(roof);
            g.fillRect(x, y, rw, rh);
            float p = Math.max(1, Math.min(2.2f * z, rw * 0.12f));
            int deck = MapPainter.shade(roof, 0.9f);
            g.color(deck);
            g.fillRect(x + p, y + p, rw - p * 2, rh - p * 2);
            g.color(0x18FFFFFF);
            g.fillRect(x, y, rw, p);
            g.fillRect(x, y, p, rh);
            if (detail && rw > 10 && rh > 10) {
                g.color(0x26000000);
                g.fillRect(x + p, y + p, rw - p * 2, p * 0.8f);
                g.fillRect(x + p, y + p, p * 0.8f, rh - p * 2);
                roofSurface(g, hb, kind, x + p, y + p, rw - p * 2, rh - p * 2, z, deck);
                rooftop(g, b, kind, x + p, y + p, rw - p * 2, rh - p * 2, z, roof);
            }
        }
        g.color(0x50000000);
        g.strokeRect(x, y, rw, rh, 1);
    }

    /** The deck's material: a membrane in sheets, gravel, ribbed metal or pavers, and stains where water stands. */
    private void roofSurface(Gfx g, int hb, int kind, float x, float y, float rw, float rh, float z, int deck) {
        int mat = kind == Region.B_WAREHOUSE || kind == Region.B_DEPOT || kind == Region.B_HANGAR || kind == Region.B_DOCK || kind == Region.B_FOODW ? -1 : (hb >>> 3) % 4;
        float u = Math.max(2.5f, 6 * z);
        switch (mat) {
            case 0: {
                // membrane: welded sheets
                g.color(MapPainter.shade(deck, 0.94f));
                int n = Math.min(16, (int) (rw / u));
                for (int k = 1; k < n; k++) g.line(x + k * rw / n, y, x + k * rw / n, y + rh, Math.max(0.6f, z * 0.35f));
                break;
            }
            case 1: {
                // gravel: a stipple
                int n = Math.min(POINTS / 2, (int) (rw * rh / (u * u) * 3));
                for (int k = 0; k < n; k++) {
                    int h = hb + k * 0x6C8E9CF5;
                    h ^= h >>> 15;
                    gravel[k * 2] = x + ((h & 1023) / 1023f) * rw;
                    gravel[k * 2 + 1] = y + (((h >>> 10) & 1023) / 1023f) * rh;
                }
                g.color(MapPainter.shade(deck, 0.8f));
                g.points(gravel, n, Math.max(1, z * 0.8f));
                break;
            }
            case 2: {
                // pavers
                g.color(MapPainter.shade(deck, 0.93f));
                int nx = Math.min(12, (int) (rw / (u * 1.3f))), ny = Math.min(12, (int) (rh / (u * 1.3f)));
                for (int k = 1; k < nx; k++) g.line(x + k * rw / nx, y, x + k * rw / nx, y + rh, Math.max(0.6f, z * 0.3f));
                for (int k = 1; k < ny; k++) g.line(x, y + k * rh / ny, x + rw, y + k * rh / ny, Math.max(0.6f, z * 0.3f));
                break;
            }
            default:
        }
        // water stains and patching
        float st = Math.min(Math.min(rw, rh) * 0.1f, 14 * z);
        g.color(0x0C000000);
        g.fillCircle(x + rw * (0.2f + ((hb >> 6) & 7) * 0.08f), y + rh * (0.3f + ((hb >> 9) & 7) * 0.06f), st);
        g.fillCircle(x + rw * (0.7f - ((hb >> 12) & 7) * 0.05f), y + rh * (0.75f - ((hb >> 15) & 7) * 0.05f), st * 0.7f);
        // a skylight or two on the bigger roofs
        if (mat >= 0 && rw > 40 * z && rh > 30 * z && ((hb >> 18) & 1) == 0) {
            float sw = Math.max(3, 5 * z), sh = Math.max(3, 8 * z);
            for (int k = 0; k < 2; k++) {
                float sx = x + rw * (0.35f + k * 0.2f), sy = y + rh * 0.62f;
                g.color(0xFF5A6670);
                g.fillRect(sx - 1, sy - 1, sw + 2, sh + 2);
                g.color(0xFF8AA6BC);
                g.fillRect(sx, sy, sw, sh);
                g.color(0x60FFFFFF);
                g.fillRect(sx, sy, sw * 0.4f, sh);
            }
        }
    }

    private static final int POINTS = 240;
    private final float[] gravel = new float[POINTS];

    /**
     * The landmarks' own roofs: a stadium's oval of stands round a striped pitch under its floodlights, the capitol's
     * great dome on its colonnaded block, a cathedral's steep slate roof (its spire on the nave's west end).
     */
    private void landmarkRoof(Gfx g, int kind, float x, float y, float rw, float rh, float z, int roof) {
        float cx = x + rw / 2, cy = y + rh / 2;
        switch (kind) {
            case Region.B_STADIUM: {
                // the stands: an oval ring, shaded, then the pitch inside
                g.color(MapPainter.shade(roof, 0.75f));
                fillOval(g, x, y, rw, rh);
                g.color(roof);
                fillOval(g, x + rw * 0.04f, y + rh * 0.05f, rw * 0.92f, rh * 0.9f);
                g.color(MapPainter.shade(roof, 0.88f));
                for (int k = 1; k < 4; k++) strokeOval(g, x + rw * 0.04f * k * 1.6f, y + rh * 0.05f * k * 1.6f, rw * (1 - 0.08f * k * 1.6f), rh * (1 - 0.1f * k * 1.6f), Math.max(1, z));
                float px = x + rw * 0.22f, py = y + rh * 0.26f, pw = rw * 0.56f, ph = rh * 0.48f;
                for (int k = 0; k < 8; k++) {
                    g.color(k % 2 == 0 ? 0xFF4E8A3E : 0xFF5A9646);
                    g.fillRect(px + pw * k / 8f, py, pw / 8f + 0.5f, ph);
                }
                g.color(0xD0F0F0F0);
                float lw = Math.max(1, 1.2f * z);
                g.strokeRect(px + pw * 0.04f, py + ph * 0.06f, pw * 0.92f, ph * 0.88f, lw);
                g.line(cx, py + ph * 0.06f, cx, py + ph * 0.94f, lw);
                g.strokeCircle(cx, cy, Math.min(pw, ph) * 0.14f, lw);
                // floodlight masts at the four corners
                g.color(0xFFE8E4D0);
                float m = Math.max(2, 4 * z);
                g.fillCircle(x + rw * 0.12f, y + rh * 0.14f, m);
                g.fillCircle(x + rw * 0.88f, y + rh * 0.14f, m);
                g.fillCircle(x + rw * 0.12f, y + rh * 0.86f, m);
                g.fillCircle(x + rw * 0.88f, y + rh * 0.86f, m);
                break;
            }
            case Region.B_CAPITOL: {
                g.color(MapPainter.shade(roof, 0.9f));
                g.fillRect(x, y, rw, rh);
                g.color(roof);
                g.fillRect(x + rw * 0.03f, y + rh * 0.06f, rw * 0.94f, rh * 0.88f);
                // the colonnade along the front
                g.color(MapPainter.shade(roof, 0.78f));
                for (int k = 0; k < 12; k++) g.fillRect(x + rw * (0.08f + k * 0.075f), y + rh * 0.8f, Math.max(1, rw * 0.02f), rh * 0.14f);
                // the dome, lit from the top left, and its lantern
                float dr = Math.min(rw, rh) * 0.42f;
                g.color(0xFF6E7468);
                g.fillCircle(cx + dr * 0.08f, cy + dr * 0.1f, dr * 1.02f);
                g.color(0xFFD8D4C4);
                g.fillCircle(cx, cy, dr);
                g.color(0xFFF2EEE2);
                g.fillCircle(cx - dr * 0.28f, cy - dr * 0.28f, dr * 0.5f);
                g.color(0xFFB0A890);
                g.strokeCircle(cx, cy, dr * 0.7f, Math.max(1, z));
                g.color(0xFFE8D9A0);
                g.fillCircle(cx, cy, dr * 0.16f);
                break;
            }
            default: { // the cathedral: a steep roof, the ridge, and on the nave the spire
                boolean wide = rw >= rh;
                g.color(MapPainter.shade(roof, 1.1f));
                if (wide) g.fillRect(x, y, rw, rh / 2 + 0.5f);
                else g.fillRect(x, y, rw / 2 + 0.5f, rh);
                g.color(MapPainter.shade(roof, 0.75f));
                if (wide) g.fillRect(x, y + rh / 2, rw, rh / 2);
                else g.fillRect(x + rw / 2, y, rw / 2, rh);
                g.color(0xFF4A525A);
                float lw = Math.max(1, 1.6f * z);
                if (wide) g.line(x + 1, y + rh / 2, x + rw - 1, y + rh / 2, lw);
                else g.line(x + rw / 2, y + 1, x + rw / 2, y + rh - 1, lw);
                if (wide && rw > rh * 2) {
                    // the west front's spire: a tall pointed shadow and its square base
                    float s = rh * 0.62f, sx = x + s * 0.7f, sy = cy;
                    g.color(0x50000000);
                    g.line(sx, sy, sx + s * 1.6f, sy + s * 2.2f, s * 0.35f);
                    g.color(0xFF7E868C);
                    g.fillRect(sx - s * 0.5f, sy - s * 0.5f, s, s);
                    g.color(0xFF5A6268);
                    g.line(sx - s * 0.5f, sy - s * 0.5f, sx + s * 0.5f, sy + s * 0.5f, lw);
                    g.line(sx + s * 0.5f, sy - s * 0.5f, sx - s * 0.5f, sy + s * 0.5f, lw);
                    g.color(0xFFC8B880);
                    g.fillCircle(sx, sy, Math.max(1.5f, s * 0.12f));
                    // rose window at the east end
                    g.color(0xFF8A6AA0);
                    g.fillCircle(x + rw - rh * 0.3f, cy, rh * 0.18f);
                }
            }
        }
        g.color(0x50000000);
        g.strokeRect(x, y, rw, rh, 1);
    }

    private final float[] ovalXY = new float[48 * 4];

    /** An ellipse filling (x, y, w, h), as a polygon. */
    private void fillOval(Gfx g, float x, float y, float w, float h) {
        for (int i = 0; i < 32; i++) {
            double a = i * Math.PI * 2 / 32;
            ovalXY[i * 2] = x + w / 2 + (float) Math.cos(a) * w / 2;
            ovalXY[i * 2 + 1] = y + h / 2 + (float) Math.sin(a) * h / 2;
        }
        g.fillPoly(ovalXY, 32);
    }

    private void strokeOval(Gfx g, float x, float y, float w, float h, float lw) {
        for (int i = 0; i < 32; i++) {
            double a = i * Math.PI * 2 / 32, b = (i + 1) * Math.PI * 2 / 32;
            ovalXY[i * 4] = x + w / 2 + (float) Math.cos(a) * w / 2;
            ovalXY[i * 4 + 1] = y + h / 2 + (float) Math.sin(a) * h / 2;
            ovalXY[i * 4 + 2] = x + w / 2 + (float) Math.cos(b) * w / 2;
            ovalXY[i * 4 + 3] = y + h / 2 + (float) Math.sin(b) * h / 2;
        }
        g.lines(ovalXY, 32, lw);
    }

    /** What stands on a flat roof: units, tanks, panels, a helipad, a sign. */
    private void rooftop(Gfx g, int b, int kind, float x, float y, float rw, float rh, float z, int roof) {
        float u = Math.max(1.5f, 5 * z);
        switch (kind) {
            case Region.B_HOSPITAL: {
                float cx = x + rw / 2, cy = y + rh / 2, s = Math.min(rw, rh) * 0.34f;
                g.color(0xFFD02828);
                g.fillRect(cx - s, cy - s * 0.3f, s * 2, s * 0.6f);
                g.fillRect(cx - s * 0.3f, cy - s, s * 0.6f, s * 2);
                if (rw > 50 * z) {
                    float hx = x + rw * 0.18f, hy = y + rh * 0.25f, hr = Math.min(rw, rh) * 0.14f;
                    g.color(0xFF3A3F44);
                    g.fillCircle(hx, hy, hr);
                    g.color(0xFFE8E8E0);
                    g.strokeCircle(hx, hy, hr * 0.8f, Math.max(1, z));
                    g.text("H", hx, hy + hr * 0.4f, hr * 1.1f, Gfx.ALIGN_CENTER, true);
                }
                break;
            }
            case Region.B_POLICE:
                g.color(0xFF2B4E9A);
                g.fillRect(x, y + rh * 0.4f, rw, rh * 0.2f);
                if (rw > 26 * z) {
                    g.color(0xFFF0F0F0);
                    float ts = Math.min(rh * 0.18f, rw / 5.2f);
                    g.text("POLICE", x + rw / 2, y + rh / 2 + ts * 0.36f, ts, Gfx.ALIGN_CENTER, true);
                }
                break;
            case Region.B_FIRE:
                g.color(0xFFF0E8D0);
                g.fillRect(x, y + rh * 0.45f, rw, rh * 0.1f);
                break;
            case Region.B_SCHOOL:
            case Region.B_HALL:
            case Region.B_GOV: {
                if (kind == Region.B_GOV) {
                    g.color(MapPainter.shade(roof, 1.15f));
                    g.fillCircle(x + rw / 2, y + rh / 2, Math.min(rw, rh) * 0.3f);
                    g.color(MapPainter.shade(roof, 0.8f));
                    g.strokeCircle(x + rw / 2, y + rh / 2, Math.min(rw, rh) * 0.3f, Math.max(1, z));
                    break;
                }
                // solar panels
                g.color(0xFF243A5E);
                int cols = Math.max(1, (int) (rw / (10 * z + 1)));
                for (int i = 0; i < cols && i < 8; i++) g.fillRect(x + rw * 0.1f + i * rw * 0.8f / cols, y + rh * 0.15f, rw * 0.7f / cols, rh * 0.3f);
                break;
            }
            case Region.B_WAREHOUSE:
            case Region.B_DEPOT:
            case Region.B_HANGAR:
            case Region.B_DOCK:
            case Region.B_FOODW: {
                // corrugated sheets and skylights
                g.color(MapPainter.shade(roof, 0.82f));
                boolean wide = rw >= rh;
                int lines = (int) ((wide ? rw : rh) / Math.max(2.5f, 4 * z));
                for (int i = 1; i < lines && i < 60; i++) {
                    if (wide) g.line(x + i * rw / lines, y, x + i * rw / lines, y + rh, 1);
                    else g.line(x, y + i * rh / lines, x + rw, y + i * rh / lines, 1);
                }
                g.color(0x50C8DCE8);
                for (int i = 0; i < 3; i++) {
                    if (wide) g.fillRect(x + rw * (0.2f + i * 0.25f), y + rh * 0.3f, u, rh * 0.4f);
                    else g.fillRect(x + rw * 0.3f, y + rh * (0.2f + i * 0.25f), rw * 0.4f, u);
                }
                break;
            }
            case Region.B_WATER:
            case Region.B_POWER: {
                g.color(MapPainter.shade(roof, 1.25f));
                float s = Math.min(rw, rh) * 0.28f;
                g.fillCircle(x + rw * 0.33f, y + rh / 2, s);
                g.fillCircle(x + rw * 0.7f, y + rh / 2, s * 0.8f);
                g.color(0x60000000);
                g.strokeCircle(x + rw * 0.33f, y + rh / 2, s, 1);
                break;
            }
            case Region.B_APARTMENT:
            case Region.B_CELLBLOCK:
            case Region.B_BARRACKS:
            case Region.B_TOWER: {
                // a stair hut, a water tank, air-conditioning units
                g.color(MapPainter.shade(roof, 1.12f));
                g.fillRect(x + rw * 0.6f, y + rh * 0.55f, Math.min(rw * 0.25f, 12 * z), Math.min(rh * 0.25f, 9 * z));
                if ((b & 1) == 0 || kind == Region.B_TOWER) {
                    g.color(0xFF6A6058);
                    g.fillCircle(x + rw * 0.25f, y + rh * 0.3f, Math.max(1.5f, Math.min(rw, rh) * 0.12f));
                }
                acUnits(g, b, x, y, rw, rh, u);
                break;
            }
            default:
                acUnits(g, b, x, y, rw, rh, u);
        }
    }

    private void acUnits(Gfx g, int b, float x, float y, float rw, float rh, float u) {
        if (rw < u * 4 || rh < u * 3) return;
        int n = 1 + (b % 3);
        for (int i = 0; i < n; i++) {
            float px = x + rw * (0.15f + 0.27f * i), py = y + rh * (0.2f + 0.22f * ((b + i) % 3));
            g.color(0x40000000);
            g.fillRect(px + u * 0.25f, py + u * 0.3f, u * 1.2f, u);
            g.color(0xFFB8B8B4);
            g.fillRect(px, py, u * 1.2f, u);
            g.color(0xFFD8D8D4);
            g.fillRect(px, py, u * 1.2f, u * 0.2f);
            g.color(0xFF606264);
            g.fillCircle(px + u * 0.6f, py + u * 0.5f, u * 0.34f);
            g.color(0xFF8A8C8E);
            g.line(px + u * 0.3f, py + u * 0.5f, px + u * 0.9f, py + u * 0.5f, Math.max(0.6f, u * 0.08f));
        }
        if (u < 4) return;
        // vents: round mushroom caps and a pipe or two, near the far edge
        for (int i = 0; i < 2 + (b >> 2) % 3; i++) {
            float vx = x + rw * (0.12f + 0.2f * i + 0.05f * ((b >> i) & 1)), vy = y + rh * (0.78f - 0.06f * ((b >> (i + 3)) & 1)), vr = u * 0.28f;
            g.color(0x40000000);
            g.fillCircle(vx + vr * 0.4f, vy + vr * 0.5f, vr);
            g.color(0xFFA0A4A8);
            g.fillCircle(vx, vy, vr);
            g.color(0xFF5A5E62);
            g.fillCircle(vx, vy, vr * 0.45f);
        }
        if (((b >> 5) & 1) == 0) {
            float vx = x + rw * 0.82f, vy = y + rh * 0.2f;
            g.color(0xFF6A6E72);
            g.line(vx, vy, vx, vy + rh * 0.4f, Math.max(0.8f, u * 0.14f));
            g.fillRect(vx - u * 0.2f, vy - u * 0.2f, u * 0.4f, u * 0.4f);
        }
    }

    /**
     * Lit windows on a national map: the buildings drawn this frame (homes, hospitals and police stations), from the
     * drawn arrays, so drawing never reads a chunk the simulation hasn't got.
     */
    private void nationLights(Gfx g, Camera cam, float night) {
        float z = cam.zoom;
        float ccx = cam.cx, ccy = cam.cy;
        float lk = lean3d ? 0.0016f * clamp01((z - 0.22f) / 0.12f) : 0;
        int warm = MapPainter.alpha(0xFFFFD58A, 0.25f + night * 0.65f);
        for (int k = 0; k < visN; k++) {
            int kind = dbk[k], b = dbid[k];
            // (homes, and the hospital and police that never close: content.ini's [building] home and lit)
            if (!Data.lit(kind)) continue;
            float wx = dbx[k] * 16f, wy = dby[k] * 16f, ww = dbw[k] * 16f, wh = dbh[k] * 16f;
            if (scorchedIds.contains(b) || !w.strat.lit(w.r.sectorOfPx(wx + ww / 2, wy + wh / 2))) continue;
            float height = Math.min(40, dbf[k]) * 3.2f + 4;
            float lx = (wx + ww / 2 - ccx) * lk * height * z, ly = (wy + wh / 2 - ccy) * lk * height * z;
            float ll = (float) Math.sqrt(lx * lx + ly * ly);
            if (ll > 120 * z) {
                lx *= 120 * z / ll;
                ly *= 120 * z / ll;
            }
            float sx = cam.toScreenX(wx) + lx, sy = cam.toScreenY(wy) + ly, sw = ww * z, sh = wh * z;
            g.color(warm);
            int nx = Math.min(12, Math.max(1, (int) (sw / Math.max(3, 11 * z)))), ny = Math.min(12, Math.max(1, (int) (sh / Math.max(3, 11 * z))));
            float s = Math.max(1.2f, 2.6f * z);
            // every lit window of the frame in one batch of points (one call to the canvas, not one each)
            if (s != winS && winN > 0) flushWindows(g);
            winS = s;
            for (int j = 0; j < ny; j++)
                for (int i = 0; i < nx; i++) {
                    if (Rng.unit(w.r.seed, b * 31 + i, j) < 0.6f) continue;
                    if (winN * 2 + 2 > winXY.length) winXY = java.util.Arrays.copyOf(winXY, winXY.length * 2);
                    winXY[winN * 2] = sx + (i + 0.35f) * sw / nx + s / 2;
                    winXY[winN * 2 + 1] = sy + (j + 0.35f) * sh / ny + s / 2;
                    winN++;
                }
        }
        flushWindows(g);
    }

    private float[] winXY = new float[2048];
    private int winN;
    private float winS;

    private void flushWindows(Gfx g) {
        if (winN > 0) g.points(winXY, winN, winS);
        winN = 0;
    }

    /** Lit windows in powered places at night (drawn after the dark). */
    private void lights(Gfx g, Camera cam, float night) {
        if (np != null) {
            nationLights(g, cam, night);
            return;
        }
        Region r = w.r;
        float z = cam.zoom;
        float ccx = cam.cx, ccy = cam.cy;
        float lk = lean3d ? 0.0016f : 0;
        int n = visN;
        int warm = MapPainter.alpha(0xFFFFD58A, 0.25f + night * 0.65f);
        for (int k = 0; k < n; k++) {
            int b = vis[k];
            if (r.bres(b) <= 0 && r.bkind(b) != Region.B_HOSPITAL && r.bkind(b) != Region.B_POLICE) continue;
            float wx = r.bx(b) * 16f, wy = r.by(b) * 16f, ww = r.bw(b) * 16f, wh = r.bh(b) * 16f;
            if (scorched[b] || !w.strat.lit(r.sectorOfPx(wx + ww / 2, wy + wh / 2))) continue;
            float height = Math.min(40, r.bfloors(b)) * 3.2f + 4;
            float lx = (wx + ww / 2 - ccx) * lk * height * z, ly = (wy + wh / 2 - ccy) * lk * height * z;
            float ll = (float) Math.sqrt(lx * lx + ly * ly);
            if (ll > 120 * z) {
                lx *= 120 * z / ll;
                ly *= 120 * z / ll;
            }
            float sx = cam.toScreenX(wx) + lx, sy = cam.toScreenY(wy) + ly, sw = ww * z, sh = wh * z;
            g.color(warm);
            int nx = Math.max(1, (int) (sw / Math.max(3, 11 * z))), ny = Math.max(1, (int) (sh / Math.max(3, 11 * z)));
            nx = Math.min(nx, 12);
            ny = Math.min(ny, 12);
            float s = Math.max(1.2f, 2.6f * z);
            for (int j = 0; j < ny; j++)
                for (int i = 0; i < nx; i++) {
                    if (Rng.unit(r.seed, b * 31 + i, j) < 0.6f) continue;
                    g.fillRect(sx + (i + 0.35f) * sw / nx, sy + (j + 0.35f) * sh / ny, s, s);
                }
        }
    }

    // ------------------------------------------------------------------ clouds from far out

    private GImage cloudImg;
    private int cloudState = -1;
    private static final int CLOUD_N = 160;

    /**
     * Cloud cover from the region view out (national maps): soft white banks over the land as the weather has it
     * (none in clear skies, a few on a cloudy day, most of the sky in rain or a storm), drifting with the wind, gone
     * by the district zoom. One picture (160 px over the whole country, tiling), made again only when the weather
     * changes; drawing reads the game's clock and wind, never changes them.
     */
    private void clouds(Gfx g, Camera cam) {
        float z = cam.zoom;
        float ca = 1 - clamp01((z - 0.012f) / 0.016f);
        if (ca <= 0 || w.weather == null) return;
        int st = w.weather.state;
        float cover = st == Weather.CLOUDY ? 0.42f : st == Weather.RAIN ? 0.62f : st == Weather.STORM ? 0.8f : st == Weather.SNOW ? 0.6f : 0;
        if (cover <= 0) return;
        if (cloudImg == null || cloudState != st) {
            int N = CLOUD_N;
            int[] px = new int[N * N];
            Noise nz = new Noise(w.r.seed ^ 0xC10D5L);
            float sc = N / 5f; // about five banks across the country
            for (int y = 0; y < N; y++)
                for (int x = 0; x < N; x++) {
                    // tileable: the noise on a torus, blended from its four wrapped copies
                    float u = x / (float) N, v = y / (float) N;
                    float a = fbm(nz, x / sc, y / sc), b = fbm(nz, (x - N) / sc, y / sc), c = fbm(nz, x / sc, (y - N) / sc), d = fbm(nz, (x - N) / sc, (y - N) / sc);
                    float val = (a * (1 - u) + b * u) * (1 - v) + (c * (1 - u) + d * u) * v;
                    val = val * 0.5f + 0.5f; // 0..1
                    float k = clamp01((val - (1 - cover)) / 0.22f);
                    k = k * k * (3 - 2 * k);
                    int col = st == Weather.STORM ? 0xFFB8BEC8 : st == Weather.RAIN ? 0xFFD8DCE2 : 0xFFF4F6F8;
                    px[y * N + x] = MapPainter.alpha(col, k * 0.62f);
                }
            if (cloudImg == null) cloudImg = pf.newImage(N, N);
            cloudImg.setPixels(px, N, N);
            cloudState = st;
        }
        float M = w.r.px();
        // the drift: about 20 km/h on the game's clock, where the wind blows
        float wind = w.fires != null ? w.fires.wind : 0.6f;
        float drift = (float) (w.time * 1300 % M);
        float ox = ((float) Math.cos(wind) * drift % M + M) % M, oy = ((float) Math.sin(wind) * drift % M + M) % M;
        for (int j = -1; j <= 1; j++)
            for (int i = -1; i <= 1; i++) {
                float wx = ox + i * M, wy = oy + j * M;
                float sx = cam.toScreenX(wx), sy = cam.toScreenY(wy), side = M * z;
                if (sx > cam.sw || sy > cam.sh || sx + side < 0 || sy + side < 0) continue;
                g.image(cloudImg, sx, sy, side, side, ca * 0.85f);
            }
    }

    private static float fbm(Noise nz, float x, float y) {
        return nz.value(x, y) * 0.6f + nz.value(x * 2.1f + 13, y * 2.1f - 7) * 0.28f + nz.value(x * 4.3f - 31, y * 4.3f + 5) * 0.12f;
    }

    // ------------------------------------------------------------------ night

    private void nightShade(Gfx g, Camera cam) {
        float d = w.daylight();
        float z = cam.zoom;
        if (d < 0.99f) {
            float night = 1 - d;
            // dusk and dawn warm first, then a deep blue dark
            if (d > 0.4f) {
                g.color(MapPainter.alpha(0xFFFF8A40, (1 - d) * 0.25f));
                g.fillRect(0, 0, g.width(), g.height());
            }
            g.color(MapPainter.alpha(0xFF060C22, night * 0.74f));
            g.fillRect(0, 0, g.width(), g.height());
            // places with no power go black
            if (d < 0.7f) dark.draw(g, cam, (0.7f - d) / 0.7f * 0.8f);
            // the lights: street lamps, windows, and whole towns from high up
            if (z >= 0.3f) {
                streetLights(g, cam, night);
                if (z >= 0.22f) lights(g, cam, night);
            } else if (np != null) {
                nationNightLights(g, cam, night);
            } else {
                for (Region.Settlement s : w.r.settlements) {
                    if (s.kind == Region.S_HOLDOUT || s.kind == Region.S_CAMP) continue;
                    if (s.grid >= 0 && !w.strat.gridOn[s.grid]) continue;
                    float x = cam.toScreenX(s.cx * 16f), y = cam.toScreenY(s.cy * 16f);
                    float rad = Math.max(s.radius * 16f * z * 2.6f, 10 * dp);
                    if (x < -rad || y < -rad || x > cam.sw + rad || y > cam.sh + rad) continue;
                    glow(g, glowWarm, x, y, rad * 2, night * 0.7f);
                }
            }
        }
    }

    /**
     * A national map by night from high up: each lived-in, powered sector glows by how many live there (the city as
     * a carpet of light, dark where the power is gone); from the whole country, each town as one glow its own size.
     */
    private void nationNightLights(Gfx g, Camera cam, float night) {
        float z = cam.zoom;
        Sectors sec = w.sec;
        float cs = w.r.sect * Tile.SIZE;
        if (z >= 0.004f) {
            int x0 = Math.max(0, (int) (cam.x0() / cs) - 1), y0 = Math.max(0, (int) (cam.y0() / cs) - 1);
            int x1 = Math.min(sec.sw - 1, (int) (cam.x1() / cs) + 1), y1 = Math.min(sec.sh - 1, (int) (cam.y1() / cs) + 1);
            int step = (x1 - x0 + 1) * (y1 - y0 + 1) > 6000 ? 2 : 1;
            float size = cs * z * 2.6f * step;
            for (int sy = y0; sy <= y1; sy += step)
                for (int sx = x0; sx <= x1; sx += step) {
                    int s = sy * sec.sw + sx;
                    int home = sec.home[s];
                    if (home < 60 || !w.strat.lit(s)) continue;
                    float a = night * Math.min(0.4f, 0.07f + home / 14000f);
                    glow(g, glowWarm, cam.toScreenX((sx + 0.5f) * cs), cam.toScreenY((sy + 0.5f) * cs), size, a);
                }
            return;
        }
        for (Region.Settlement s : w.r.settlements) {
            if (s.kind == Region.S_HOLDOUT || s.kind == Region.S_CAMP) continue;
            if (s.grid >= 0 && !w.strat.gridOn[s.grid]) continue;
            float x = cam.toScreenX(s.cx * 16f), y = cam.toScreenY(s.cy * 16f);
            float rad = Math.max(s.radius * 16f * z * 1.1f, 3 * dp);
            if (x < -rad || y < -rad || x > cam.sw + rad || y > cam.sh + rad) continue;
            glow(g, glowWarm, x, y, rad * 2, night * 0.55f);
        }
    }

    /** Dry ground at (x, y) px: a national map's coarse cover (drawing never makes a chunk), else the tile. */
    private boolean dryAt(float x, float y) {
        if (w.r.nation != null) return !Nation.wet(w.r.nation.coverAt((int) (x / Tile.SIZE), (int) (y / Tile.SIZE)));
        return Tile.walkable(w.r.tileAtPx(x, y));
    }

    private void streetLights(Gfx g, Camera cam, float night) {
        RoadGraph rg = w.r.roads;
        float z = cam.zoom;
        float size = Math.max(70 * z, 10 * dp);
        float x0 = cam.x0() - 60, y0 = cam.y0() - 60, x1 = cam.x1() + 60, y1 = cam.y1() + 60;
        int drawn = 0;
        if (np != null) {
            // a national map: the junctions of the chunks in view (a country has too many to look through)
            int[] byChunk = rg.nodeChunks(ActiveSet.PX);
            int cx0 = Math.max(0, (int) (x0 / ActiveSet.PX)), cy0 = Math.max(0, (int) (y0 / ActiveSet.PX));
            int cx1 = (int) (x1 / ActiveSet.PX), cy1 = (int) (y1 / ActiveSet.PX);
            for (int cy = cy0; cy <= cy1; cy++)
                for (int cx = cx0; cx <= cx1; cx++)
                    for (int k = rg.nodeChunkFrom(cx, cy); k < rg.nodeChunkTo(cx, cy) && drawn < 400; k++) {
                        int i = byChunk[k];
                        float x = rg.nx[i], y = rg.ny[i];
                        if (x < x0 || x > x1 || y < y0 || y > y1) continue;
                        if (rg.nset[i] < 0 || !w.strat.lit(w.r.sectorOfPx(x, y))) continue;
                        glow(g, glowWarm, cam.toScreenX(x), cam.toScreenY(y), size, night * 0.55f);
                        drawn++;
                    }
            return;
        }
        for (int i = 0; i < rg.nodeCount && drawn < 400; i++) {
            float x = rg.nx[i], y = rg.ny[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            if (rg.nset[i] < 0 || !w.strat.lit(w.r.sectorOfPx(x, y))) continue;
            glow(g, glowWarm, cam.toScreenX(x), cam.toScreenY(y), size, night * 0.55f);
            drawn++;
        }
    }

    // ------------------------------------------------------------------ people

    private void people(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Ents e = w.e;
        float z = cam.zoom;
        if (2 * PERSON_R * z < TRUE_MIN_PX) {
            // too small to draw true to size (half a metre across): a marker of a fixed few px, never bigger than the
            // street makes them. The dead and people as dots (the dead filled with no rim, so a horde reads as a
            // mass), police and soldiers on top as small symbols from the town zoom in (a blue diamond, an olive
            // square, ringed white), dots with a pale rim further out
            float size = Math.round(Math.max(2, 1.6f * dp));
            dots(g, cam, x0, y0, x1, y1, Ents.ZOMBIE, z >= TOKEN_ZOOM ? C_DEAD : C_DEAD_FAR, 0, size);
            dots(g, cam, x0, y0, x1, y1, Ents.CIV, C_CIV, LIVING_LINE, size);
            if (z >= TOKEN_ZOOM) {
                float ts = Math.round(Math.max(4, 3.2f * dp));
                tokens(g, cam, x0, y0, x1, y1, Ents.COP, ts);
                tokens(g, cam, x0, y0, x1, y1, Ents.SOLDIER, ts);
            } else {
                dots(g, cam, x0, y0, x1, y1, Ents.COP, C_COP, 0xFFF2F4F8, size * 1.2f);
                dots(g, cam, x0, y0, x1, y1, Ents.SOLDIER, C_ARMY, 0xFFF2F4F8, size * 1.2f);
            }
            size = Math.max(size * 2, 5 * dp);
            if (w.playerEnt >= 0 && e.loc[w.playerEnt] == Ents.FREE) {
                g.color(0xFFFFE040);
                g.strokeCircle(cam.toScreenX(e.x[w.playerEnt]), cam.toScreenY(e.y[w.playerEnt]), 9 * dp, 2 * dp);
            }
            if (selected != null && selected.alive) {
                g.color(0xFFFFE040);
                for (int k = 0; k < selected.n; k++) {
                    int m = selected.mem[k];
                    if (e.loc[m] == Ents.FREE) g.strokeCircle(cam.toScreenX(e.x[m]), cam.toScreenY(e.y[m]), size, 1.2f * dp);
                }
            }
            return;
        }
        // close: each one drawn
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < e.top; i++) {
                if (e.loc[i] != Ents.FREE) continue;
                boolean dead = e.kind[i] == Ents.ZOMBIE;
                if ((pass == 0) != dead) continue;
                float x = e.x[i], y = e.y[i];
                if (x < x0 || x > x1 || y < y0 || y > y1) continue;
                person(g, cam, i);
            }
        if (selected != null && selected.alive) {
            g.color(0xFFFFE040);
            for (int k = 0; k < selected.n; k++) {
                int m = selected.mem[k];
                if (e.loc[m] == Ents.FREE) g.strokeCircle(cam.toScreenX(e.x[m]), cam.toScreenY(e.y[m]), Math.max(9 * z, 6 * dp), 1.5f * dp);
            }
        }
    }

    /** Below this zoom squads are marked by a small unit symbol; above it the soldiers and vehicles show themselves. */
    static final float SYMBOL_ZOOM = 0.12f;

    /** From this zoom up to the figures, police and soldiers are drawn as small symbols; below it as dots. */
    static final float TOKEN_ZOOM = 0.25f;

    // the token pictures, made for each size in pixels as it's needed (and again if the colours change)
    private final java.util.HashMap<Integer, GImage[]> tokenImg = new java.util.HashMap<Integer, GImage[]>();
    private int tokenStamp;

    private GImage[] tokenSet(int px) {
        int stamp = C_DEAD ^ C_CIV * 31 ^ C_COP * 17 ^ C_ARMY * 7 ^ DEAD_RIM;
        if (stamp != tokenStamp) {
            for (GImage[] set : tokenImg.values()) for (GImage im : set) im.recycle();
            tokenImg.clear();
            tokenStamp = stamp;
        }
        GImage[] set = tokenImg.get(px);
        if (set == null) {
            int big = Math.round(px * 1.3f);
            set = new GImage[]{token(px, 0), token(px, 1), token(big, 2), token(big, 3)};
            tokenImg.put(px, set);
        }
        return set;
    }

    /**
     * One token, anti-aliased by coverage (4 x 4 samples a pixel): 0 the dead (round, a dark red rim), 1 a person
     * (round, a dark line), 2 police (a diamond, ringed white), 3 a soldier (a rounded square, ringed white).
     */
    private GImage token(int n, int kind) {
        int[] px = new int[n * n];
        int fill = kind == 0 ? C_DEAD : kind == 1 ? C_CIV : kind == 2 ? C_COP : C_ARMY;
        int line = kind == 0 ? MapPainter.mix(DEAD_RIM, 0xFFFF3030, 0.35f) : kind == 1 ? LIVING_LINE : 0xFFF2F4F8;
        // a dark edge outside everything (so a token reads on pale roofs and dark roads alike), then the line, about
        // 1.2 dp whatever the size, then the fill
        float ew = Math.max(0.8f, 0.5f * dp) / (n / 2f), lw = Math.max(1.3f, (kind == 1 ? 0.8f : 1.2f) * dp) / (n / 2f);
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                int cf = 0, cl = 0, cd = 0, ce = 0;
                for (int sy = 0; sy < 4; sy++)
                    for (int sx = 0; sx < 4; sx++) {
                        float ux = ((x + (sx + 0.5f) / 4) - n / 2f) / (n / 2f), uy = ((y + (sy + 0.5f) / 4) - n / 2f) / (n / 2f);
                        // a distance-like measure: 1 at the shape's outer edge
                        float d;
                        if (kind == 2) d = (Math.abs(ux) + Math.abs(uy)) / 0.98f;
                        else if (kind == 3) {
                            // a rounded square 0.82 across from the middle, corners of 0.3: 1 + the signed distance
                            float qx = Math.abs(ux) - 0.52f, qy = Math.abs(uy) - 0.52f;
                            float ax = Math.max(0, qx), ay = Math.max(0, qy);
                            d = 1 + (float) Math.sqrt(ax * ax + ay * ay) + Math.min(Math.max(qx, qy), 0) - 0.3f;
                        } else d = (float) Math.sqrt(ux * ux + uy * uy) / 0.92f;
                        if (d > 1) continue;
                        if (d > 1 - ew) ce++;
                        else if (d > 1 - ew - lw) cl++;
                        else if (kind == 0 && ux * 0.6f + uy * 0.8f > 0.25f) cd++; // the dead shaded on one side
                        else cf++;
                    }
                int tot = cf + cl + cd + ce;
                if (tot == 0) continue;
                int dark = MapPainter.shade(fill, 0.78f), edge = 0xFF0E0C0A;
                int r = (((fill >> 16) & 255) * cf + ((line >> 16) & 255) * cl + ((dark >> 16) & 255) * cd + ((edge >> 16) & 255) * ce) / tot;
                int gg = (((fill >> 8) & 255) * cf + ((line >> 8) & 255) * cl + ((dark >> 8) & 255) * cd + ((edge >> 8) & 255) * ce) / tot;
                int b = ((fill & 255) * cf + (line & 255) * cl + (dark & 255) * cd + (edge & 255) * ce) / tot;
                px[y * n + x] = (tot * 255 / 16) << 24 | r << 16 | gg << 8 | b;
            }
        GImage img = pf.newImage(n, n);
        img.setPixels(px, n, n);
        return img;
    }

    private void tokens(Gfx g, Camera cam, float x0, float y0, float x1, float y1, byte kind, float size) {
        Ents e = w.e;
        GImage[] set = tokenSet((int) size);
        int k = kind == Ents.ZOMBIE ? 0 : kind == Ents.CIV ? 1 : kind == Ents.COP ? 2 : 3;
        GImage img = set[k];
        float s = img.width(), h = s / 2;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] != kind) continue;
            float x = e.x[i], y = e.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            // whole pixels, so the token stays crisp
            g.image(img, Math.round(cam.toScreenX(x) - h), Math.round(cam.toScreenY(y) - h), s, s);
        }
        if (k < 2) return;
        // marksmen on their perches, over the tokens
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] != kind || !w.aai.has(i) || (w.aai.bits[i] & ArmedAI.B_PERCHED) == 0) continue;
            float x = e.x[i], y = e.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            perchMark(g, cam.toScreenX(x), cam.toScreenY(y), h + 2 * dp, i == inspectEnt && cam.zoom >= 0.4f ? e.face[i] : Float.NaN);
        }
    }

    private void dots(Gfx g, Camera cam, float x0, float y0, float x1, float y1, byte kind, int color, int rim, float size) {
        Ents e = w.e;
        int n = 0;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || e.kind[i] != kind) continue;
            float x = e.x[i], y = e.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            if (n * 2 + 2 > pts.length) pts = java.util.Arrays.copyOf(pts, pts.length * 2);
            pts[n * 2] = cam.toScreenX(x);
            pts[n * 2 + 1] = cam.toScreenY(y);
            n++;
        }
        if (n == 0) return;
        if (rim != 0) {
            g.color(rim);
            g.points(pts, n, size + Math.max(1.5f, 1.1f * dp));
        }
        g.color(color);
        g.points(pts, n, size);
    }

    /** For the tests and benches: frames the ground and the vignette were copied from their kept pictures. */
    int stillCopies() {
        return groundLayer.copies + vignetteLayer.copies;
    }

    /** Lets the sprites go (memory is short, or they're switched off); they're drawn again as needed. */
    public void trimSprites() {
        groundLayer.drop();
        vignetteLayer.drop();
        if (sprites != null) sprites.clear();
        if (roofSprites != null) roofSprites.clear();
        sprites = roofSprites = null;
    }

    /** The sprite cache (null when switched off): modules draw their own sprites into it too. */
    SpriteAtlas spriteAtlas() {
        return sprites;
    }

    /** For the benches: how the sprite cache is doing. */
    public String spriteStats() {
        if (sprites == null) return "sprites off";
        String r = "sprites: " + sprites.pages() + " pages, " + sprites.hits + " copies, " + sprites.misses + " drawn (people " + sprites.drawnBy[0]
                + ", vehicles " + sprites.drawnBy[1] + ", bodies " + sprites.drawnBy[2] + ", flames " + sprites.drawnBy[3] + ", blood " + sprites.drawnBy[4]
                + "), " + sprites.evictions + " pages emptied";
        sprites.hits = sprites.misses = sprites.evictions = 0;
        java.util.Arrays.fill(sprites.drawnBy, 0);
        return r;
    }

    private static final int ANGLES = 32;
    private static final double LOG_STEP = Math.log(1.04);
    /** People's and vehicles' sprites (null: everything drawn as shapes). */
    private SpriteAtlas sprites;
    private float spritesDp;
    /** Draw people and vehicles as cached sprites (on by default; off draws every shape each frame, for comparison). */
    public boolean useSprites = true;

    /**
     * One person drawn from above at (sx, sy): r their size in px, (fx, fy) the way they face, the stride and the
     * swing of it (ph, -1..1), a lunge (bite) or a gun's kick. Drawn straight, or once into a sprite.
     */
    private void figure(Gfx g, float sx, float sy, float r, float fx, float fy, boolean dead, boolean armed, int outfit, int body, int head,
                        int legs, int hair, boolean helmet, float stride, float ph, float bite, float kick, boolean moving, int pose, int trait) {
        float ol = Math.max(1, 0.8f * dp);
        float nx = -fy, ny = fx;
        // 1.8: crouched (kneeling by someone, or at a meal), the old stooped and grey, the dead's gaits
        boolean low = pose == Ents.PO_KNEEL || pose == Ents.PO_FEED || (dead && trait == Traits.G_DRAG);
        if (low) r *= 0.84f;
        boolean elderly = !dead && trait == 1;
        if (elderly) hair = 0xFFC4C2BC;
        // the finer touches (feet, outlines on the arms, kit) only where they show
        boolean fine = r >= 5.5f;
        if (figPose == POSE_LYING) {
            lying(g, sx, sy, r, fx, fy, body, head, legs, hair, outfit, ol, fine);
            return;
        }
        if (dead && figLook == ZL_CRAWLER) {
            crawler(g, sx, sy, r, fx, fy, body, head, legs, ph, bite, ol, fine);
            return;
        }
        boolean crouch = figPose == POSE_CROUCH;
        if (crouch) {
            // kneeling: a leg folded under behind them, the other knee up, the body lower and smaller from above
            g.color(0x40000000);
            g.fillCircle(sx + r * 0.3f, sy + r * 0.35f, r * 1.05f);
            if (fine) {
                g.color(MapPainter.shade(legs, 0.7f));
                g.line(sx - fx * r * 0.2f + nx * r * 0.5f, sy - fy * r * 0.2f + ny * r * 0.5f, sx - fx * r * 1.3f + nx * r * 0.4f, sy - fy * r * 1.3f + ny * r * 0.4f, r * 0.55f);
                g.fillCircle(sx + fx * r * 0.5f - nx * r * 0.45f, sy + fy * r * 0.5f - ny * r * 0.45f, r * 0.4f);
            }
            r *= 0.88f;
        } else {
            // shadow
            g.color(0x40000000);
            g.fillCircle(sx + r * 0.35f, sy + r * 0.45f, r * 1.2f);
        }
        // the dead: brutes broad, bloaters bellied
        if (dead && (figLook == ZL_BRUTE || figLook == ZL_BLOATER)) r *= 1.1f;
        boolean run = !dead && !crouch && stride > r * 0.22f;
        // feet, striding
        if (fine && (moving || dead)) {
            float s = dead ? r * 0.35f * ph : stride * ph;
            g.color(MapPainter.shade(legs, 0.6f));
            g.fillCircle(sx + nx * r * 0.42f + fx * s, sy + ny * r * 0.42f + fy * s, r * 0.36f);
            g.fillCircle(sx - nx * r * 0.42f - fx * s, sy - ny * r * 0.42f - fy * s, r * 0.36f);
        }
        float aw = Math.max(1.2f, r * 0.42f);
        if (dead) {
            // arms reaching out in front, one higher than the other; a lunge when it bites
            float la = r * (1.5f + 0.2f * ph) + bite, lb = r * (1.3f - 0.2f * ph) + bite;
            // (1.8) hanging when it idles or feeds, pounding in turn on a door, splayed as it twitches on the ground;
            // a limper's one arm short, a loper's and a dragger's long
            float sideA = 0, sideB = 0;
            switch (pose) {
                case Ents.PO_IDLE: la *= 0.45f; lb *= 0.4f; break;
                case Ents.PO_FEED: la *= 0.55f; lb *= 0.5f; break;
                case Ents.PO_BANG: la = r * (1.55f + 0.55f * ph); lb = r * (1.55f - 0.55f * ph); break;
                case Ents.PO_TWITCH: la = r * (0.9f + 0.3f * ph); lb = r * (0.9f - 0.3f * ph); sideA = 1.1f; sideB = 1.1f; break;
                default:
                    if (trait == Traits.G_LIMP) lb *= 0.6f;
                    else if (trait == Traits.G_LOPE || trait == Traits.G_DRAG) { la *= 1.2f; lb *= 1.2f; }
            }
            float ax = sx + nx * r * 0.7f, ay = sy + ny * r * 0.7f, bx = sx - nx * r * 0.7f, by = sy - ny * r * 0.7f;
            float aex = ax + fx * la + nx * la * sideA, aey = ay + fy * la + ny * la * sideA;
            float bex = bx + fx * lb - nx * lb * sideB, bey = by + fy * lb - ny * lb * sideB;
            if (fine) {
                g.color(DEAD_RIM);
                g.line(ax, ay, aex, aey, aw + ol);
                g.line(bx, by, bex, bey, aw + ol);
            }
            g.color(fine ? MapPainter.shade(body, 0.85f) : DEAD_RIM);
            g.line(ax, ay, aex, aey, aw * 0.7f);
            g.line(bx, by, bex, bey, aw * 0.7f);
            sx += fx * bite * 0.4f;
            sy += fy * bite * 0.4f;
        } else if (armed && (outfit == O_CIV || outfit == O_SURVIVOR)) {
            // a civilian with a gun: one arm out with a pistol or a shotgun held low, the other hand bracing or free
            float hx0 = sx + nx * r * 0.7f, hy0 = sy + ny * r * 0.7f;
            float ex = hx0 + fx * (r * 1.5f + kick), ey = hy0 + fy * (r * 1.5f + kick);
            if (fine) {
                g.color(LIVING_LINE);
                g.line(hx0, hy0, ex, ey, aw + ol);
            }
            g.color(0xFF181818);
            g.line(ex - fx * r * 0.15f, ey - fy * r * 0.15f, ex + fx * r * (outfit == O_SURVIVOR ? 1.3f : 0.65f), ey + fy * r * (outfit == O_SURVIVOR ? 1.3f : 0.65f), Math.max(1.1f, r * 0.3f));
            g.color(body);
            g.line(hx0, hy0, ex, ey, aw * 0.7f);
            if (fine) {
                g.color(MapPainter.shade(body, 0.8f));
                g.fillCircle(sx - nx * r * 0.95f + fx * r * 0.2f, sy - ny * r * 0.95f + fy * r * 0.2f, r * 0.32f);
            }
        } else if (armed) {
            // both hands on the weapon, a kick when it fires
            float gx0 = sx + fx * (r * 0.4f + kick) - nx * r * 0.25f, gy0 = sy + fy * (r * 0.4f + kick) - ny * r * 0.25f;
            float glen = outfit == O_SOLDIER ? r * 2.3f : r * 1.8f;
            if (fine) {
                g.color(LIVING_LINE);
                g.line(sx + nx * r * 0.8f, sy + ny * r * 0.8f, gx0 + fx * r * 0.9f, gy0 + fy * r * 0.9f, aw + ol);
                g.line(sx - nx * r * 0.8f, sy - ny * r * 0.8f, gx0 + fx * r * 0.3f, gy0 + fy * r * 0.3f, aw + ol);
            }
            g.color(0xFF141414);
            g.line(gx0 - fx * r * 0.2f, gy0 - fy * r * 0.2f, gx0 + fx * glen, gy0 + fy * glen, Math.max(1.2f, r * 0.34f));
            g.color(body);
            g.line(sx + nx * r * 0.8f, sy + ny * r * 0.8f, gx0 + fx * r * 0.9f, gy0 + fy * r * 0.9f, aw * 0.7f);
            g.line(sx - nx * r * 0.8f, sy - ny * r * 0.8f, gx0 + fx * r * 0.3f, gy0 + fy * r * 0.3f, aw * 0.7f);
        } else if (pose != Ents.PO_NONE && pose != Ents.PO_AIM) {
            // (at every size: a pose has to read at the street zoom, where people are a few px across)
            livingArms(g, sx, sy, r, fx, fy, nx, ny, aw, ol, body, ph, pose);
        } else if (fine && moving) {
            // arms swinging against the stride
            float s = -stride * ph * (run ? 1.3f : 0.8f);
            g.color(MapPainter.shade(body, 0.8f));
            g.fillCircle(sx + nx * r * 0.95f + fx * s, sy + ny * r * 0.95f + fy * s, r * 0.32f);
            g.fillCircle(sx - nx * r * 0.95f - fx * s, sy - ny * r * 0.95f - fy * s, r * 0.32f);
        }
        // the shoulders: a broad oval across the way they face
        float sw = r * 0.95f, th = r * 1.25f;
        g.color(dead ? DEAD_RIM : LIVING_LINE);
        if (fine) g.line(sx + nx * sw, sy + ny * sw, sx - nx * sw, sy - ny * sw, th + ol * 2);
        else g.fillCircle(sx, sy, r * 1.15f + ol);
        g.color(body);
        if (fine) g.line(sx + nx * sw, sy + ny * sw, sx - nx * sw, sy - ny * sw, th);
        else g.fillCircle(sx, sy, r * 1.15f);
        if (fine) {
            g.fillCircle(sx + nx * sw, sy + ny * sw, th * 0.5f);
            g.fillCircle(sx - nx * sw, sy - ny * sw, th * 0.5f);
            if (figNight) {
                // by night a cool sheen of light along the top of the shoulders, so they read against the dark
                g.color(0x46B8CCF0);
                g.line(sx + nx * sw * 0.8f - r * 0.15f, sy + ny * sw * 0.8f - r * 0.2f, sx - nx * sw * 0.8f - r * 0.15f, sy - ny * sw * 0.8f - r * 0.2f, th * 0.4f);
            }
        }
        // kit on the back and chest by who they are
        if (fine) switch (outfit) {
            case O_POLICE:
                // a stab vest, a hi-vis band across the shoulders
                g.color(0xFF1A2030);
                g.fillCircle(sx, sy, r * 0.72f);
                g.color(0xFFD8E838);
                g.line(sx + nx * r * 0.8f - fx * r * 0.25f, sy + ny * r * 0.8f - fy * r * 0.25f, sx - nx * r * 0.8f - fx * r * 0.25f, sy - ny * r * 0.8f - fy * r * 0.25f, r * 0.2f);
                break;
            case O_SOLDIER:
                // plate carrier and pack
                g.color(MapPainter.shade(body, 0.78f));
                g.line(sx + nx * r * 0.6f, sy + ny * r * 0.6f, sx - nx * r * 0.6f, sy - ny * r * 0.6f, r * 0.75f);
                g.color(MapPainter.shade(body, 0.7f));
                g.fillCircle(sx - fx * r * 0.45f, sy - fy * r * 0.45f, r * 0.5f);
                break;
            case O_SWAT:
                g.color(0xFF0E0E10);
                g.line(sx + nx * r * 0.7f, sy + ny * r * 0.7f, sx - nx * r * 0.7f, sy - ny * r * 0.7f, r * 0.7f);
                break;
            case O_MEDIC:
                g.color(0xFFD42A2A);
                g.line(sx - fx * r * 0.1f + nx * r * 0.35f, sy - fy * r * 0.1f + ny * r * 0.35f, sx - fx * r * 0.1f - nx * r * 0.35f, sy - fy * r * 0.1f - ny * r * 0.35f, r * 0.22f);
                break;
            case O_FIRE:
                g.color(0xFFE8E070);
                g.line(sx + nx * r * 0.9f, sy + ny * r * 0.9f, sx - nx * r * 0.9f, sy - ny * r * 0.9f, r * 0.2f);
                g.color(0xFF9A9EA2);
                g.fillCircle(sx - fx * r * 0.5f, sy - fy * r * 0.5f, r * 0.42f);
                break;
            case O_SURVIVOR:
                g.color(0xFF5A4A30);
                g.fillCircle(sx - fx * r * 0.55f, sy - fy * r * 0.55f, r * 0.55f);
                break;
            case O_DEAD:
                // torn clothes: a dark rent, pale skin showing through, and blood down the front
                g.color(MapPainter.shade(body, 0.6f));
                g.fillCircle(sx + nx * r * 0.4f * ph - fx * r * 0.2f, sy + ny * r * 0.4f * ph - fy * r * 0.2f, r * 0.35f);
                g.color(DEAD_SKIN);
                g.fillCircle(sx + nx * r * 0.62f, sy + ny * r * 0.62f, r * 0.2f);
                g.color(0xB0801010);
                g.fillCircle(sx - nx * r * 0.5f + fx * r * 0.2f, sy - ny * r * 0.5f + fy * r * 0.2f, r * 0.28f);
                g.fillCircle(sx + fx * r * 0.45f, sy + fy * r * 0.45f, r * 0.2f);
                switch (figLook) {
                    case ZL_BLOATER:
                        // a swollen, mottled belly
                        g.color(MapPainter.mix(body, 0xFF8A9A50, 0.5f));
                        g.fillCircle(sx + fx * r * 0.35f, sy + fy * r * 0.35f, r * 0.85f);
                        g.color(0x90506020);
                        g.fillCircle(sx + fx * r * 0.5f + nx * r * 0.3f, sy + fy * r * 0.5f + ny * r * 0.3f, r * 0.22f);
                        g.fillCircle(sx + fx * r * 0.2f - nx * r * 0.35f, sy + fy * r * 0.2f - ny * r * 0.35f, r * 0.16f);
                        break;
                    case ZL_RIOT:
                        // what's left of riot armour: black plates
                        g.color(0xFF181A1E);
                        g.line(sx + nx * r * 0.75f, sy + ny * r * 0.75f, sx - nx * r * 0.75f, sy - ny * r * 0.75f, r * 0.8f);
                        g.color(0xFF3A3E46);
                        g.fillCircle(sx + nx * r * 0.95f, sy + ny * r * 0.95f, r * 0.38f);
                        g.fillCircle(sx - nx * r * 0.95f, sy - ny * r * 0.95f, r * 0.38f);
                        break;
                    case ZL_STALKER:
                        // a dark hood
                        g.color(0xFF22262A);
                        g.fillCircle(sx - fx * r * 0.2f, sy - fy * r * 0.2f, r * 0.7f);
                        break;
                    default:
                }
                break;
            default:
        }
        // the head, and what is on it
        float lean = run || (dead && (figLook == ZL_SPRINTER || figLook == ZL_STALKER)) ? 0.45f : crouch ? 0.3f : 0.15f;
        float hx = sx + fx * r * lean, hy = sy + fy * r * lean;
        if (dead) {
            // lolling to one side (further when it idles; turned this way and that when it looks about)
            float loll = pose == Ents.PO_IDLE ? 0.45f : pose == Ents.PO_SEARCH ? 0.45f * (ph >= 0 ? 1 : -1) : trait == Traits.G_LIMP ? -0.3f : 0.25f;
            hx += nx * r * loll;
            hy += ny * r * loll;
            if (pose == Ents.PO_FEED || pose == Ents.PO_ALERT || trait == Traits.G_LOPE) {
                // down at the meal, craned towards a sound, or leaning into its lope
                hx += fx * r * 0.3f;
                hy += fy * r * 0.3f;
            }
        } else if (elderly || pose == Ents.PO_KNEEL || pose == Ents.PO_HURT) {
            // stooped
            hx += fx * r * 0.22f;
            hy += fy * r * 0.22f;
        }
        if (fine) {
            g.color(dead ? DEAD_RIM : LIVING_LINE);
            g.fillCircle(hx, hy, r * 0.62f + ol * 0.7f);
        }
        g.color(head);
        g.fillCircle(hx, hy, r * 0.62f);
        switch (outfit) {
            case O_CIV:
            case O_SURVIVOR:
                g.color(hair);
                g.fillCircle(hx - fx * r * 0.14f, hy - fy * r * 0.14f, r * 0.5f);
                if (outfit == O_SURVIVOR) {
                    g.color(0xFFB03A2A);
                    g.line(hx + nx * r * 0.5f, hy + ny * r * 0.5f, hx - nx * r * 0.5f, hy - ny * r * 0.5f, r * 0.18f);
                }
                break;
            case O_POLICE:
                g.color(0xFF101C3C);
                g.fillCircle(hx - fx * r * 0.05f, hy - fy * r * 0.05f, r * 0.52f);
                g.line(hx + fx * r * 0.2f + nx * r * 0.36f, hy + fy * r * 0.2f + ny * r * 0.36f, hx + fx * r * 0.2f - nx * r * 0.36f, hy + fy * r * 0.2f - ny * r * 0.36f, r * 0.3f);
                break;
            case O_SOLDIER:
                g.color(MapPainter.shade(body, 0.8f));
                g.fillCircle(hx - fx * r * 0.05f, hy - fy * r * 0.05f, r * 0.66f);
                g.color(MapPainter.shade(body, 1.12f));
                g.fillCircle(hx - fx * r * 0.15f - nx * r * 0.15f, hy - fy * r * 0.15f - ny * r * 0.15f, r * 0.26f);
                break;
            case O_SWAT:
                g.color(0xFF16181C);
                g.fillCircle(hx - fx * r * 0.05f, hy - fy * r * 0.05f, r * 0.66f);
                g.color(0xFF3A4048);
                g.fillCircle(hx - fx * r * 0.18f - nx * r * 0.15f, hy - fy * r * 0.18f - ny * r * 0.15f, r * 0.22f);
                break;
            case O_MEDIC:
                g.color(0xFFF4F4F0);
                g.fillCircle(hx - fx * r * 0.05f, hy - fy * r * 0.05f, r * 0.5f);
                g.color(0xFFD42A2A);
                g.fillCircle(hx - fx * r * 0.05f, hy - fy * r * 0.05f, r * 0.18f);
                break;
            case O_FIRE:
                g.color(0xFFF2C21C);
                g.fillCircle(hx - fx * r * 0.1f, hy - fy * r * 0.1f, r * 0.72f);
                g.color(0xFFD0A010);
                g.line(hx - fx * r * 0.65f, hy - fy * r * 0.65f, hx + fx * r * 0.4f, hy + fy * r * 0.4f, r * 0.16f);
                break;
            case O_DEAD:
                if (helmet) {
                    g.color(0xFF3A3F44);
                    g.fillCircle(hx, hy, r * 0.5f);
                }
                if (figLook == ZL_RIOT) {
                    g.color(0xFF16181C);
                    g.fillCircle(hx - fx * r * 0.05f, hy - fy * r * 0.05f, r * 0.64f);
                    g.color(0xFF505A66);
                    g.line(hx + fx * r * 0.3f + nx * r * 0.4f, hy + fy * r * 0.3f + ny * r * 0.4f, hx + fx * r * 0.3f - nx * r * 0.4f, hy + fy * r * 0.3f - ny * r * 0.4f, r * 0.2f);
                } else if (!helmet) {
                    // matted hair, thin on top
                    g.color(0xFF2A241E);
                    g.fillCircle(hx - fx * r * 0.2f + nx * r * 0.1f, hy - fy * r * 0.2f + ny * r * 0.1f, r * 0.36f);
                }
                // a smear of blood on the face, sunken eyes; a screamer's mouth wide open
                g.color(0xC0901818);
                g.fillCircle(hx + fx * r * 0.32f, hy + fy * r * 0.32f, r * (figLook == ZL_SCREAMER ? 0.34f : 0.24f));
                if (figLook == ZL_SCREAMER) {
                    g.color(0xFF200608);
                    g.fillCircle(hx + fx * r * 0.36f, hy + fy * r * 0.36f, r * 0.17f);
                }
                break;
            default:
        }
    }

    /**
     * The living's arms by what they're doing (1.8): hands to the face, frozen; flung up running in a panic; reaching
     * out to someone hurt, kneeling; clutching a bite; waving to be seen at an evacuation.
     */
    private void livingArms(Gfx g, float sx, float sy, float r, float fx, float fy, float nx, float ny, float aw, float ol, int body, float ph, int pose) {
        float ax = sx + nx * r * 0.85f, ay = sy + ny * r * 0.85f, bx = sx - nx * r * 0.85f, by = sy - ny * r * 0.85f;
        float aex, aey, bex, bey;
        switch (pose) {
            case Ents.PO_FREEZE:
                aex = sx + fx * r * 0.9f + nx * r * 0.3f; aey = sy + fy * r * 0.9f + ny * r * 0.3f;
                bex = sx + fx * r * 0.9f - nx * r * 0.3f; bey = sy + fy * r * 0.9f - ny * r * 0.3f;
                break;
            case Ents.PO_PANIC:
                aex = ax + nx * r * (0.9f + 0.3f * ph) + fx * r * 0.5f; aey = ay + ny * r * (0.9f + 0.3f * ph) + fy * r * 0.5f;
                bex = bx - nx * r * (0.9f - 0.3f * ph) + fx * r * 0.5f; bey = by - ny * r * (0.9f - 0.3f * ph) + fy * r * 0.5f;
                break;
            case Ents.PO_KNEEL:
                aex = ax + fx * r * 1.6f; aey = ay + fy * r * 1.6f;
                bex = bx + fx * r * 1.1f; bey = by + fy * r * 1.1f;
                break;
            case Ents.PO_HURT:
                aex = sx + fx * r * 0.2f + nx * r * 0.2f; aey = sy + fy * r * 0.2f + ny * r * 0.2f;
                bex = bx - fx * r * 0.3f; bey = by - fy * r * 0.3f;
                break;
            case Ents.PO_WAVE:
                aex = ax + nx * r * 1.3f + fx * r * (0.6f * ph); aey = ay + ny * r * 1.3f + fy * r * (0.6f * ph);
                bex = bx - fx * r * 0.3f; bey = by - fy * r * 0.3f;
                break;
            default:
                return;
        }
        g.color(LIVING_LINE);
        g.line(ax, ay, aex, aey, aw + ol);
        g.line(bx, by, bex, bey, aw + ol);
        g.color(MapPainter.shade(body, 0.8f));
        g.line(ax, ay, aex, aey, aw * 0.7f);
        g.line(bx, by, bex, bey, aw * 0.7f);
        if (pose == Ents.PO_HURT) {
            // blood where they hold it
            g.color(0xD0B01818);
            g.fillCircle(aex, aey, r * 0.3f);
        }
    }

    static final int POSE_LYING = 2, POSE_CROUCH = 3;
    static final int ZL_CRAWLER = 1, ZL_BLOATER = 2, ZL_SCREAMER = 3, ZL_RIOT = 4, ZL_SPRINTER = 5, ZL_BRUTE = 6, ZL_STALKER = 7;
    /** The rot over the dead's clothes, and their bloodless skin. */
    static final int ROT = 0xFF6E7A5E, DEAD_SKIN = 0xFFA8B49C;
    private static final int[] SKIN = {0xFFF0CDA8, 0xFFE6C29C, 0xFFD2A07A, 0xFFB07A52, 0xFF8A5A3A, 0xFF6A4228};
    /** The pose and the look of the figure being drawn (set by person(), read by figure()). */
    private int figPose, figLook;
    private boolean figNight;
    private int[] zlooks;

    private int zlook(Content.ZType t) {
        if (zlooks == null) {
            zlooks = new int[w.c.ztypes.size()];
            for (int k = 0; k < zlooks.length; k++) {
                String id = w.c.ztypes.get(k).id;
                zlooks[k] = id.equals("crawler") ? ZL_CRAWLER : id.equals("bloater") ? ZL_BLOATER : id.equals("screamer") ? ZL_SCREAMER
                        : id.equals("riotgear") || id.equals("armoured") ? ZL_RIOT : id.equals("sprinter") || id.equals("runner") ? ZL_SPRINTER
                        : id.equals("brute") || id.equals("bruiser") || id.equals("giant") ? ZL_BRUTE : id.equals("stalker") ? ZL_STALKER : 0;
            }
        }
        return t.index >= 0 && t.index < zlooks.length ? zlooks[t.index] : 0;
    }

    /** Someone lying wounded: stretched out the way they faced, arms flung out, blood pooling under them. */
    private void lying(Gfx g, float sx, float sy, float r, float fx, float fy, int body, int head, int legs, int hair, int outfit, float ol, boolean fine) {
        float nx = -fy, ny = fx;
        g.color(0x90700C0C);
        g.fillCircle(sx + nx * r * 0.3f, sy + ny * r * 0.3f, r * 1.5f);
        g.color(0x30000000);
        g.line(sx - fx * r * 1.8f + r * 0.2f, sy - fy * r * 1.8f + r * 0.25f, sx + fx * r * 1.6f + r * 0.2f, sy + fy * r * 1.6f + r * 0.25f, r * 1.5f);
        g.color(legs);
        g.line(sx - fx * r * 0.3f + nx * r * 0.3f, sy - fy * r * 0.3f + ny * r * 0.3f, sx - fx * r * 2.1f + nx * r * 0.45f, sy - fy * r * 2.1f + ny * r * 0.45f, r * 0.5f);
        g.line(sx - fx * r * 0.3f - nx * r * 0.3f, sy - fy * r * 0.3f - ny * r * 0.3f, sx - fx * r * 1.4f - nx * r * 0.9f, sy - fy * r * 1.4f - ny * r * 0.9f, r * 0.5f);
        g.color(LIVING_LINE);
        g.line(sx - fx * r * 0.5f, sy - fy * r * 0.5f, sx + fx * r * 0.7f, sy + fy * r * 0.7f, r * 1.35f + ol * 2);
        g.color(body);
        g.line(sx + fx * r * 0.5f + nx * r * 0.6f, sy + fy * r * 0.5f + ny * r * 0.6f, sx + fx * r * 1.1f + nx * r * 1.5f, sy + fy * r * 1.1f + ny * r * 1.5f, r * 0.4f);
        g.line(sx + fx * r * 0.5f - nx * r * 0.6f, sy + fy * r * 0.5f - ny * r * 0.6f, sx + fx * r * 0.2f - nx * r * 1.6f, sy + fy * r * 0.2f - ny * r * 1.6f, r * 0.4f);
        g.line(sx - fx * r * 0.5f, sy - fy * r * 0.5f, sx + fx * r * 0.7f, sy + fy * r * 0.7f, r * 1.35f);
        if (fine) {
            g.color(0xC0901010);
            g.fillCircle(sx + nx * r * 0.25f, sy + ny * r * 0.25f, r * 0.3f);
        }
        float hx = sx + fx * r * 1.35f, hy = sy + fy * r * 1.35f;
        g.color(LIVING_LINE);
        g.fillCircle(hx, hy, r * 0.6f + ol * 0.7f);
        g.color(head);
        g.fillCircle(hx, hy, r * 0.6f);
        if (outfit == O_CIV || outfit == O_SURVIVOR) {
            g.color(hair);
            g.fillCircle(hx + fx * r * 0.2f, hy + fy * r * 0.2f, r * 0.45f);
        }
    }

    /** A crawler: no legs to speak of, dragging itself flat along the ground on its arms. */
    private void crawler(Gfx g, float sx, float sy, float r, float fx, float fy, int body, int head, int legs, float ph, float bite, float ol, boolean fine) {
        float nx = -fy, ny = fx;
        g.color(0x30000000);
        g.fillCircle(sx + r * 0.2f, sy + r * 0.25f, r * 1.0f);
        g.color(0x707A1010);
        g.line(sx - fx * r * 2.4f, sy - fy * r * 2.4f, sx - fx * r * 0.6f, sy - fy * r * 0.6f, r * 0.7f);
        g.color(legs);
        g.line(sx - fx * r * 0.4f + nx * r * 0.25f, sy - fy * r * 0.4f + ny * r * 0.25f, sx - fx * r * 1.5f + nx * r * 0.35f, sy - fy * r * 1.5f + ny * r * 0.35f, r * 0.42f);
        g.line(sx - fx * r * 0.4f - nx * r * 0.25f, sy - fy * r * 0.4f - ny * r * 0.25f, sx - fx * r * 1.1f - nx * r * 0.4f, sy - fy * r * 1.1f - ny * r * 0.4f, r * 0.42f);
        float la = r * (1.4f + 0.4f * ph) + bite, lb = r * (1.4f - 0.4f * ph) + bite;
        if (fine) {
            g.color(DEAD_RIM);
            g.line(sx + nx * r * 0.5f, sy + ny * r * 0.5f, sx + nx * r * 0.8f + fx * la, sy + ny * r * 0.8f + fy * la, r * 0.42f + ol);
            g.line(sx - nx * r * 0.5f, sy - ny * r * 0.5f, sx - nx * r * 0.8f + fx * lb, sy - ny * r * 0.8f + fy * lb, r * 0.42f + ol);
        }
        g.color(DEAD_SKIN);
        g.line(sx + nx * r * 0.5f, sy + ny * r * 0.5f, sx + nx * r * 0.8f + fx * la, sy + ny * r * 0.8f + fy * la, r * 0.32f);
        g.line(sx - nx * r * 0.5f, sy - ny * r * 0.5f, sx - nx * r * 0.8f + fx * lb, sy - ny * r * 0.8f + fy * lb, r * 0.32f);
        g.color(DEAD_RIM);
        g.line(sx - fx * r * 0.5f, sy - fy * r * 0.5f, sx + fx * r * 0.4f, sy + fy * r * 0.4f, r * 1.2f + ol * 2);
        g.color(body);
        g.line(sx - fx * r * 0.5f, sy - fy * r * 0.5f, sx + fx * r * 0.4f, sy + fy * r * 0.4f, r * 1.2f);
        g.color(0xB0801010);
        g.fillCircle(sx - fx * r * 0.4f, sy - fy * r * 0.4f, r * 0.35f);
        float hx = sx + fx * r * 0.95f, hy = sy + fy * r * 0.95f;
        g.color(DEAD_RIM);
        g.fillCircle(hx, hy, r * 0.55f + ol * 0.7f);
        g.color(head);
        g.fillCircle(hx, hy, r * 0.55f);
        g.color(0xC0901818);
        g.fillCircle(hx + fx * r * 0.28f, hy + fy * r * 0.28f, r * 0.22f);
    }

    private void person(Gfx g, Camera cam, int i) {
        Ents e = w.e;
        float z = cam.zoom;
        float sx = cam.toScreenX(e.x[i]), sy = cam.toScreenY(e.y[i]);
        float rad;
        int body, head;
        int kind = e.kind[i];
        boolean dead = kind == Ents.ZOMBIE;
        if (dead) {
            Content.ZType t = w.ztypeOf(i);
            rad = Math.min(t.radius, 7); // a giant reads as a big one, not a blob over the crowd
            // pale, rotten: the type's colour gone grey-green, the skin a bloodless grey
            body = MapPainter.mix(t.color, ROT, 0.3f);
            head = MapPainter.mix(MapPainter.shade(t.color, 0.82f), DEAD_SKIN, 0.55f);
        } else {
            Content.Unit u = w.unitOf(i);
            rad = u.radius;
            body = u.color;
            head = kind == Ents.CIV ? SKIN[(e.uid[i] >> 3) % SKIN.length] : MapPainter.shade(u.color, 0.7f);
            if (kind == Ents.CIV && u.weapon == null) body = civColor(e.uid[i]);
        }
        if (colourBlind) body = dead ? C_DEAD : kind == Ents.COP ? C_COP : kind == Ents.SOLDIER ? C_ARMY : body;
        float a = e.face[i];
        float fx = (float) Math.cos(a), fy = (float) Math.sin(a);
        // true to size: half a metre across (the sizes in content.ini are footprints, 4 for an ordinary person)
        float r = rad / 4 * PERSON_R * z;
        // what they are doing (1.8, Ents.pose: written by the simulation for the picture)
        int act = e.pose[i];
        // who they are: the dead's gait, the living old or not (Traits: from the uid, the same as the simulation's)
        int trait = dead ? Traits.gait(e.uid[i]) : kind == Ents.CIV && Traits.elderly(e.uid[i]) ? 1 : 0;
        if (dead) {
            // the dead lurch: a limp's hitch, a lope's quick roll, a drag's slow heave; a fresh one twitches on the spot
            float wob;
            if (act == Ents.PO_TWITCH) wob = (float) Math.sin(time * 47 + i) * (float) Math.sin(time * 13 + i * 0.7f) * r * 0.35f;
            else if (act == Ents.PO_IDLE) wob = (float) Math.sin(time * 1.6f + i * 1.3f) * r * 0.14f;
            else if (trait == Traits.G_LIMP) wob = (Math.abs((float) Math.sin(time * 3.5f + i * 1.3f)) - 0.5f) * r * 0.45f;
            else if (trait == Traits.G_LOPE) wob = (float) Math.sin(time * 8 + i * 1.3f) * r * 0.14f;
            else if (trait == Traits.G_DRAG) wob = (float) Math.sin(time * 2.2f + i * 1.3f) * r * 0.25f;
            else wob = (float) Math.sin(time * 5 + i * 1.3f) * r * 0.18f;
            sx += -fy * wob;
            sy += fx * wob;
        } else if (act == Ents.PO_FREEZE) {
            // trembling
            sx += (float) Math.sin(time * 31 + i) * r * 0.06f;
        }
        // walking: the stride from how fast they move
        float sp = (float) Math.sqrt(e.vx[i] * e.vx[i] + e.vy[i] * e.vy[i]);
        float stride = Math.min(1, sp / 40f) * r * 0.55f;
        float ph = (float) Math.sin(time * (dead ? 6 : 4 + sp * 0.12f) + i * 0.7f);
        int outfit = dead ? O_DEAD : outfitOf(kind, w.unitOf(i));
        int legsIdx = (e.uid[i] >> 2) % CIV_LEGS.length, hairIdx = (e.uid[i] >> 1) % HAIR.length;
        int legs = dead ? MapPainter.shade(body, 0.55f) : outfit == O_CIV ? CIV_LEGS[legsIdx] : MapPainter.shade(body, 0.62f);
        int hair = HAIR[hairIdx];
        boolean armed = !dead && (kind == Ents.COP || kind == Ents.SOLDIER || (kind == Ents.CIV && w.unitOf(i).weapon != null));
        float bite = dead && e.target[i] >= 0 && sp < 8 ? Math.max(0, (float) Math.sin(time * 11 + i)) * r * 0.5f : 0;
        float kick = armed && e.aimT[i] > 0 && e.target[i] >= 0 ? -r * 0.25f * Math.max(0, (float) Math.sin(time * 30 + i)) : 0;
        boolean helmet = (e.flags[i] & Ents.F_HELMET) != 0;
        boolean moving = stride > 0.05f * r;
        // the pose: lying wounded (badly hurt and still), crouching to shoot (armed, aiming, standing still)
        int pose = 0;
        if (!dead && e.hp[i] < e.maxHp[i] * 0.3f && sp < 3) pose = POSE_LYING;
        else if (armed && kind != Ents.CIV && e.aimT[i] > 0 && sp < 2 && (e.uid[i] & 3) != 0) pose = POSE_CROUCH;
        figLook = dead ? zlook(w.ztypeOf(i)) : 0;
        figPose = pose;
        figNight = nightNow > 0.5f && !colourBlind;
        int skinIdx = kind == Ents.CIV && !dead ? (e.uid[i] >> 3) % SKIN.length : 7;
        if (sprites != null) {
            // a sprite of this look and pose, drawn once and copied (the pose in steps: heading, stride, swing, lunge)
            int rq = Math.round((float) (Math.log(r) / LOG_STEP));
            float rs = (float) Math.exp(rq * LOG_STEP);
            int ab = Math.round(a / (float) (2 * Math.PI) * ANGLES);
            ab = ((ab % ANGLES) + ANGLES) % ANGLES;
            // the pose in a few steps: still or striding, the swing at either end or the middle, a lunge or a kick or not
            // (finer than that only shows when they're big on the screen)
            boolean fineQ = rs >= 5.5f;
            int strideQ = dead || !moving ? 0 : stride / r > 0.3f ? 2 : 1;
            int phQ = fineQ && (dead || moving) ? Math.round(ph + 1) : 1;
            int poseQ = pose != 0 ? pose : !fineQ ? 0 : dead ? (bite > r * 0.25f ? 1 : 0) : armed ? (kick < -r * 0.12f ? 1 : 0) : 0;
            // (and what they're doing, 1.8, and their gait or age)
            int actK = act & 15, traitK = trait & 3;
            if (actK != 0 && phQ == 1 && !moving) phQ = Math.round(ph + 1); // (a pose's own motion: the pounding, the waving)
            boolean civBody = kind == Ents.CIV && !dead && w.unitOf(i).weapon == null && !colourBlind;
            int typeIdx = dead ? w.ztypeOf(i).index : w.unitOf(i).index;
            // (the reach of what is drawn: a gun held out, the arms of the dead, else the shadow and a swing)
            int side = (int) Math.ceil(rs * (armed || pose == POSE_LYING ? 6f : dead ? 5.3f : 3.9f) + 2 * Math.max(1, 0.8f * dp) + 4);
            int sprite = -1;
            if (side <= SpriteAtlas.MAX && typeIdx < 256 && rq > -64 && rq < 190) {
                long key = 1L | (long) (rq + 64) << 1 | (long) ab << 9 | (long) phQ << 15 | (long) strideQ << 18
                        | (long) poseQ << 20 | (long) typeIdx << 22 | (long) kind << 30 | (dead ? 1L : 0) << 33 | (helmet && dead ? 1L : 0) << 34
                        | (long) (civBody ? (e.uid[i] * 7) % CIV.length : 15) << 35 | (long) (outfit == O_CIV ? legsIdx : 7) << 39
                        | (long) (outfit == O_CIV || outfit == O_SURVIVOR ? hairIdx : 7) << 42 | (colourBlind ? 1L : 0) << 45 | (long) skinIdx << 46 | (figNight ? 1L : 0) << 49
                        | (long) actK << 50 | (long) traitK << 54;
                sprite = sprites.find(key);
                if (sprite < 0) {
                    sprite = sprites.add(key, side);
                    if (sprite >= 0) {
                        float qa = (float) (ab * 2 * Math.PI / ANGLES);
                        Gfx sg = sprites.begin(sprite);
                        figure(sg, 0, 0, rs, (float) Math.cos(qa), (float) Math.sin(qa), dead, armed, outfit, body, head, legs, hair, helmet,
                                strideQ * rs * 0.55f / 2, phQ - 1, poseQ == 1 ? rs * 0.4f : 0, poseQ == 1 ? -rs * 0.2f : 0, strideQ > 0, actK, traitK);
                        sprites.end(sg);
                    }
                }
            }
            if (sprite >= 0) sprites.draw(g, sprite, sx, sy);
            else figure(g, sx, sy, r, fx, fy, dead, armed, outfit, body, head, legs, hair, helmet, stride, ph, bite, kick, moving, act, trait);
        } else figure(g, sx, sy, r, fx, fy, dead, armed, outfit, body, head, legs, hair, helmet, stride, ph, bite, kick, moving, act, trait);
        if (i == w.playerEnt) {
            g.color(0xFFFFE040);
            g.strokeCircle(sx, sy, r * 2.4f, 2 * dp);
        }
        if (healthBars && z > 0.9f && e.hp[i] < e.maxHp[i] && !dead) {
            float f = Math.max(0, e.hp[i] / e.maxHp[i]);
            float bw = Math.max(12 * z, 10 * dp), bh = Math.max(2 * z, 2 * dp);
            g.color(0xC0000000);
            g.fillRect(sx - bw / 2 - 1, sy - r * 1.4f - bh * 2 - 1, bw + 2, bh + 2);
            g.color(f > 0.5f ? 0xFF60D060 : f > 0.25f ? 0xFFE0C040 : 0xFFE04040);
            g.fillRect(sx - bw / 2, sy - r * 1.4f - bh * 2, bw * f, bh);
        }
        if ((e.flags[i] & Ents.F_INFECTED) != 0 && z > 0.8f) {
            g.color(0xC0D04848);
            g.strokeCircle(sx, sy, r * 1.7f, Math.max(1, 0.8f * dp));
        }
        if (i == inspectEnt) {
            g.color(0xFFFFFFFF);
            g.strokeCircle(sx, sy, r * 2.6f, 1.5f * dp);
        }
        // a marksman on a perch: a roof-chevron over them and the way they watch
        if (!dead && kind != Ents.CIV && w.aai.has(i) && (w.aai.bits[i] & ArmedAI.B_PERCHED) != 0) perchMark(g, sx, sy, Math.max(r * 2.2f, 6 * dp), i == inspectEnt || z > 1.2f ? a : Float.NaN);
    }

    /**
     * A marksman holding a high place (overwatch: better aim and reach): a yellow roof-chevron over them, and from
     * fairly close a short fan the way they face. Drawn at the token zooms too, so a perch reads from further out.
     */
    void perchMark(Gfx g, float sx, float sy, float lift, float face) {
        float cw = 4.5f * dp, cy = sy - lift - cw * 0.3f;
        if (face == face) {
            float fx = (float) Math.cos(face), fy = (float) Math.sin(face), reach = 26 * dp;
            for (int k = -1; k <= 1; k += 2) {
                float ax = (float) Math.cos(face + k * 0.35f), ay = (float) Math.sin(face + k * 0.35f);
                g.color(0x70FFE070);
                dashedLine(g, sx + fx * 6 * dp, sy + fy * 6 * dp, sx + ax * reach, sy + ay * reach, 1.2f * dp, 3 * dp);
            }
        }
        g.color(0xFF0C0C0C);
        g.line(sx - cw, cy + cw * 0.6f, sx, cy, 3.4f * dp);
        g.line(sx, cy, sx + cw, cy + cw * 0.6f, 3.4f * dp);
        g.color(0xFFFFE070);
        g.line(sx - cw, cy + cw * 0.6f, sx, cy, 1.8f * dp);
        g.line(sx, cy, sx + cw, cy + cw * 0.6f, 1.8f * dp);
    }

    /** A token for the key: 0 the dead, 1 a person, 2 police, 3 a soldier, centred at (x, y). */
    void keyToken(Gfx g, int kind, float x, float y) {
        GImage[] set = tokenSet(Math.round(7 * dp));
        GImage img = set[kind];
        float s = img.width();
        g.image(img, Math.round(x - s / 2), Math.round(y - s / 2), s, s);
    }

    /** Ordinary clothes: warm, muted. */
    /** Civilians' clothes: shirts, jackets and coats in everyday colours. */
    private static final int[] CIV = {0xFFC23A30, 0xFF2E7F8A, 0xFF2A3F6E, 0xFFD8A830, 0xFF4A7A3A, 0xFFEDEBE4, 0xFF8A8E94, 0xFF7A2A3A,
            0xFF6AA0D0, 0xFF6A4A8A, 0xFFE07A3A, 0xFF3A3A40, 0xFFB8C8A0, 0xFFD07A9A, 0xFF8A6A48};

    static final int O_CIV = 0, O_SURVIVOR = 1, O_POLICE = 2, O_SWAT = 3, O_SOLDIER = 4, O_MEDIC = 5, O_FIRE = 6, O_DEAD = 7;
    private static final int[] HAIR = {0xFF2A1E16, 0xFF141210, 0xFF5A3A22, 0xFF8A6A3A, 0xFFC8A868, 0xFF7A7470, 0xFF3A2A1E, 0xFF6A2A1A};
    private static final int[] CIV_LEGS = {0xFF2A3A5A, 0xFF33363C, 0xFF5A4A38, 0xFF1E2024, 0xFF4A5A6A, 0xFF6A5A48};
    private int[] outfits;

    /** What a kind of person wears (by its content id), worked out once per unit type. */
    private int outfitOf(int kind, Content.Unit u) {
        if (outfits == null) {
            outfits = new int[w.c.units.size()];
            for (int k = 0; k < outfits.length; k++) {
                Content.Unit t = w.c.units.get(k);
                String id = t.id;
                int o;
                if (id.equals("medic") || id.equals("paramedic")) o = O_MEDIC;
                else if (id.equals("firefighter")) o = O_FIRE;
                else if (id.equals("swat") || id.equals("riot")) o = O_SWAT;
                else if (id.equals("survivor") || id.equals("militia") || id.equals("volunteer")) o = O_SURVIVOR;
                else if (id.equals("hazmat")) o = O_FIRE; // (a yellow suit: the firefighters' heavy coat reads as one)
                else if (t.kind == Ents.SOLDIER) o = O_SOLDIER;
                else if (t.kind == Ents.COP) o = O_POLICE;
                else o = O_CIV;
                outfits[k] = o;
            }
        }
        return u.index < outfits.length ? outfits[u.index] : kind == Ents.COP ? O_POLICE : kind == Ents.SOLDIER ? O_SOLDIER : O_CIV;
    }

    private static int civColor(int uid) {
        return CIV[(uid * 7) % CIV.length];
    }

    // ------------------------------------------------------------------ vehicles

    /** The colours of the city's cars: mostly greys, whites and blacks, some dark blues and reds, a few bright ones. */
    private static final int[] CAR_COLORS = {0xFFE8E8E6, 0xFFB8BCC2, 0xFF2B2D31, 0xFF8C9096, 0xFFF4F4F2, 0xFF1F3A5F, 0xFF7A1E22,
            0xFF4A4E54, 0xFFD9D4C7, 0xFF2E5E3A, 0xFFC23B22, 0xFF3D6FA8, 0xFFE0B13A, 0xFF5B3A29, 0xFF16181B, 0xFFA7ADB3};

    private final VehicleArt art = new VehicleArt();
    /** Per vehicle slot, for drawing only: the uid it was drawn for, its drawn heading and turret, how far it rolled. */
    private int[] vdUid = new int[0];
    private float[] vdHead = new float[0], vdTur = new float[0], vdTread = new float[0], vdX = new float[0], vdY = new float[0];
    private int[] styleOf;
    /** Each vehicle type's drawn length and width in world px at its real size (a tile is 4 m, 16 px). */
    private float[] trueL, trueW;

    /**
     * A vehicle's real length and width in metres, by its type: the simulation's own sizes are rounder (they are its
     * footprint for crowding and hits), the picture is drawn true to the streets. Anything not listed: its footprint
     * scaled to a car's.
     */
    static float[] realSize(String id, float length, float width) {
        if (id.equals("car") || id.equals("taxi")) return new float[]{4.5f, 1.8f};
        if (id.equals("patrol_car")) return new float[]{4.9f, 1.9f};
        if (id.equals("motorbike") || id.equals("police_bike")) return new float[]{2.2f, 0.8f};
        if (id.equals("humvee")) return new float[]{4.9f, 2.2f};
        if (id.equals("swat_van") || id.equals("riot_van") || id.equals("ambulance") || id.equals("delivery_van")) return new float[]{6, 2.2f};
        if (id.equals("bus") || id.equals("city_bus") || id.equals("lorry") || id.equals("army_truck") || id.equals("supply_truck"))
            return new float[]{12, 2.5f};
        if (id.equals("fire_engine")) return new float[]{10, 2.5f};
        if (id.equals("tank")) return new float[]{7, 3.5f};
        if (id.equals("apc") || id.equals("sp_artillery")) return new float[]{7, 3.2f};
        if (id.equals("armoured_dozer") || id.equals("engineer_vehicle")) return new float[]{8, 3.6f};
        if (id.equals("tractor")) return new float[]{4, 2.4f};
        if (id.equals("police_heli")) return new float[]{13, 12};
        if (id.equals("gunship") || id.equals("transport_heli")) return new float[]{15, 15 * width / length};
        if (id.equals("jet") || id.equals("attack_jet")) return new float[]{17, 17 * width / length};
        if (id.equals("transport_plane")) return new float[]{30, 30 * width / length};
        if (id.equals("armoured_train") || id.equals("evac_train")) return new float[]{20, 3};
        if (id.equals("police_boat")) return new float[]{10, 3.4f};
        if (id.equals("fast_boat")) return new float[]{9, 2.6f};
        if (id.equals("gunboat")) return new float[]{25, 6};
        if (id.equals("landing_craft")) return new float[]{20, 6.5f};
        if (id.equals("destroyer")) return new float[]{150, 18};
        // 1.7: an Apache's fuselage (17.7 m with its rotor 14.6 across), a Black Hawk medevac, a riverine patrol boat,
        // an MRAP and a tracked rocket launcher (an M270)
        if (id.equals("attack_heli")) return new float[]{17.7f, 14.6f};
        if (id.equals("rescue_heli")) return new float[]{19.8f, 16.4f};
        if (id.equals("river_patrol")) return new float[]{9.8f, 3.5f};
        if (id.equals("mrap")) return new float[]{6.4f, 2.5f};
        if (id.equals("rocket_artillery")) return new float[]{7f, 3f};
        return new float[]{length * 4.5f / 24, width * 1.8f / 12};
    }

    /** The smallest a thing is drawn true to size, in px; under it, a marker of a fixed few px. */
    static final float TRUE_MIN_PX = 3;
    /** A person's (and one of the dead's) radius in world px at their real size: 0.5 m across. */
    static final float PERSON_R = 1;
    private int k9Squad = -2, trafficSquad = -2;
    private float frameDt;
    float windX, windY;

    private static float angleTo(float from, float to, float k) {
        float d = to - from;
        while (d > Math.PI) d -= 2 * Math.PI;
        while (d < -Math.PI) d += 2 * Math.PI;
        return from + d * k;
    }

    private void vehicles(Gfx g, Camera cam, float x0, float y0, float x1, float y1, boolean air) {
        Vehicles v = w.veh;
        float z = cam.zoom;
        boolean night = w.daylight() < 0.6f;
        art.time = time;
        art.night = night;
        if (styleOf == null) {
            styleOf = new int[w.c.vtypes.size()];
            trueL = new float[styleOf.length];
            trueW = new float[styleOf.length];
            for (int k = 0; k < styleOf.length; k++) {
                Content.VType vt = w.c.vtypes.get(k);
                styleOf[k] = VehicleArt.style(vt.id);
                float[] m = realSize(vt.id, vt.length, vt.width);
                trueL[k] = m[0] * Tile.SIZE / 4;
                trueW[k] = m[1] * Tile.SIZE / 4;
            }
            for (int k = 0; k < w.c.squads.size(); k++) {
                String id = w.c.squads.get(k).id;
                if (id.equals("k9")) k9Squad = k;
                if (id.equals("traffic")) trafficSquad = k;
            }
        }
        if (vdUid.length < v.top) {
            int n = Math.max(v.top, 64);
            vdUid = java.util.Arrays.copyOf(vdUid, n);
            vdHead = java.util.Arrays.copyOf(vdHead, n);
            vdTur = java.util.Arrays.copyOf(vdTur, n);
            vdTread = java.util.Arrays.copyOf(vdTread, n);
            vdX = java.util.Arrays.copyOf(vdX, n);
            vdY = java.util.Arrays.copyOf(vdY, n);
        }
        float ease = Math.min(1, frameDt * 9), turnEase = Math.min(1, frameDt * 4);
        for (int i = 0; i < v.top; i++) {
            if (v.state[i] == Vehicles.V_NONE) continue;
            Content.VType t = v.type(i);
            boolean inAir = t.flies && v.alt[i] > 0.05f;
            if (inAir != air) continue;
            float x = v.x[i], y = v.y[i];
            if (x < x0 - 200 || x > x1 + 200 || y < y0 - 200 || y > y1 + 200) continue;
            // smooth turning, turret slew and the tracks' roll, per slot
            if (vdUid[i] != v.uid[i]) {
                vdUid[i] = v.uid[i];
                vdHead[i] = v.head[i];
                vdTur[i] = 0;
                vdTread[i] = 0;
                vdX[i] = x;
                vdY[i] = y;
            }
            vdHead[i] = angleTo(vdHead[i], v.head[i], ease);
            float head = vdHead[i];
            float hx = (float) Math.cos(head), hy = (float) Math.sin(head);
            vdTread[i] += (x - vdX[i]) * hx + (y - vdY[i]) * hy;
            vdX[i] = x;
            vdY[i] = y;
            boolean aiming = t.weapon != null && w.time - v.aimT[i] < 4;
            vdTur[i] = angleTo(vdTur[i], aiming ? v.aim[i] - head : 0, turnEase);
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            boolean wreck = v.state[i] == Vehicles.V_WRECK;
            int style = styleOf[t.index], variant = VehicleArt.V_PLAIN;
            int col = t.color;
            float lf = 1, wf = 1;
            if (v.role[i] == Vehicles.R_LIFE && style == VehicleArt.SEDAN) {
                // the city's own cars: each its own colour and body
                col = CAR_COLORS[(v.uid[i] * 7 + (v.uid[i] >> 3)) % CAR_COLORS.length];
                style = VehicleArt.civStyle(v.uid[i]);
                lf = VehicleArt.lengthOf(style);
                wf = VehicleArt.widthOf(style);
            }
            if (style == VehicleArt.PATROL && v.squad[i] >= 0) {
                Squads.Squad sq = w.sq.get(v.squad[i]);
                if (sq != null && sq.template >= 0)
                    variant = sq.template == k9Squad ? VehicleArt.V_K9 : sq.template == trafficSquad ? VehicleArt.V_TRAFFIC : variant;
            }
            // true to size against the streets; too small for that, a marker of a few px
            float k = z;
            float L = trueL[t.index] * k * lf, W = trueW[t.index] * k * wf;
            if (L < TRUE_MIN_PX) {
                vehicleMark(g, t, sx, sy, wreck, v.role[i] == Vehicles.R_LIFE);
                continue;
            }
            boolean detail = L >= 30;
            float lift = inAir ? v.alt[i] * 26 * k : 0;
            int sprite = inAir ? -1 : vehicleSprite(t, style, variant, col, L, W, head, wreck, night, v.siren[i] && !wreck, vdTur[i], vdTread[i] * k, detail);
            if (sprite < 0 && (inAir || detail)) {
                // the shadow: on the ground under it, or offset by an aircraft's height
                g.save();
                g.translate(sx + (inAir ? lift : L * 0.05f + 1), sy + (inAir ? lift * 1.3f : L * 0.08f + 1));
                g.rotate(head);
                art.shadow(g, shadow, style, L, W);
                g.restore();
            }
            boolean lit = night && !wreck && !inAir;
            boolean moving = v.state[i] == Vehicles.V_DRIVE || v.state[i] == Vehicles.V_SPECIAL && !t.flies && v.spd[i] > 5
                    || w.orders.drives(i) && Math.abs(v.spd[i]) > 5 && !t.flies;
            if (t.boat && !wreck && Math.abs(v.spd[i]) > 15) {
                // the wake: a white V spreading behind, and the churned water at the stern
                float wl = L * (0.5f + Math.min(0.7f, Math.abs(v.spd[i]) / 250f)), sxs = sx - hx * L * 0.45f, sys = sy - hy * L * 0.45f;
                g.color(0x50FFFFFF);
                g.line(sxs, sys, sxs - hx * wl - hy * wl * 0.35f, sys - hy * wl + hx * wl * 0.35f, Math.max(1, W * 0.18f));
                g.line(sxs, sys, sxs - hx * wl + hy * wl * 0.35f, sys - hy * wl - hx * wl * 0.35f, Math.max(1, W * 0.18f));
                g.color(0x50FFFFFF);
                g.fillCircle(sxs - hx * W * 0.4f, sys - hy * W * 0.4f, W * 0.45f);
            }
            if (lit && t.boat) {
                // a boat's navigation lights: red to port, green to starboard
                glow(g, glowRed, sx + hx * L * 0.2f + hy * W * 0.5f, sy + hy * L * 0.2f - hx * W * 0.5f, Math.max(W * 1.2f, 6 * dp), 0.6f);
                glow(g, glowWhite, sx - hx * L * 0.45f, sy - hy * L * 0.45f, Math.max(W * 1.2f, 6 * dp), 0.5f);
            }
            if (lit && moving) {
                // headlights on the road ahead
                glow(g, glowWarm, sx + hx * L * 1.3f, sy + hy * L * 1.3f, L * 1.9f, 0.55f);
                glow(g, glowWhite, sx + hx * L * 0.75f, sy + hy * L * 0.75f, W * 1.6f, 0.45f);
            }
            if (inAir && night && style == VehicleArt.HELI) {
                // the police helicopter's searchlight on the ground
                glow(g, glowWhite, sx + lift + hx * L * 0.6f, sy + lift * 1.3f + hy * L * 0.6f, L * 1.4f, 0.5f);
            }
            if (sprite >= 0) sprites.draw(g, sprite, sx, sy);
            else {
                g.save();
                g.translate(sx, sy);
                g.rotate(head);
                art.draw(g, style, variant, col, t.stripe, L, W, wreck, v.siren[i] && !wreck, vdTur[i], vdTread[i] * k, detail);
                g.restore();
            }
            if (!wreck && !moving && z >= LITTER_ZOOM && v.role[i] == Vehicles.R_LIFE && style != VehicleArt.VAN && litterLevel > 0
                    && ((v.uid[i] * 0x9E3779B1) >>> 24) / 255f < litterLevel * 0.6f) {
                // abandoned: a door or two swung open on the side they ran from
                float dl = L * 0.24f, ox = hx * L * 0.12f, oy = hy * L * 0.12f;
                int doors = 1 + (v.uid[i] & 1);
                g.color(MapPainter.shade(col, 0.85f));
                for (int d = 0; d < doors; d++) {
                    float sd = d == 0 ? 1 : -1, px = sx + ox - hy * W * 0.5f * sd, py = sy + oy + hx * W * 0.5f * sd;
                    // hinged at the front edge, swung out about 60 degrees
                    float ax = -hx * 0.5f - hy * 0.87f * sd, ay = -hy * 0.5f + hx * 0.87f * sd;
                    g.line(px, py, px + ax * dl, py + ay * dl, Math.max(1, W * 0.07f));
                }
            }
            if (lit && moving) {
                // tail lights, brighter as it stands at a junction (the brakes)
                float r = v.spd[i] > 5 ? 0.3f : 0.5f;
                glow(g, glowRed, sx - hx * L * 0.5f, sy - hy * L * 0.5f, W * 0.9f, r);
            }
            if (v.siren[i] && !wreck) {
                boolean on = ((int) (time * 6) & 1) == 0;
                float side = on ? 1 : -1;
                glow(g, on ? glowRed : glowBlue, sx - hy * W * 0.3f * side, sy + hx * W * 0.3f * side, Math.max(L * 2.2f, 22 * dp), night ? 0.9f : 0.45f);
            }
            if (i == inspectVehicle) {
                g.color(0xFFFFFFFF);
                g.strokeCircle(sx, sy, Math.max(L * 0.85f, 8 * dp), 1.5f * dp);
            }
            if (!wreck && z > 0.5f && v.hp[i] < t.hp * 0.5f) {
                float ph = (time * 0.8f + i * 0.37f) % 1f;
                glow(g, smoke, sx + windX * ph * 24 * k, sy - ph * 24 * k + windY * ph * 24 * k, (8 + ph * 18) * k, (1 - ph) * 0.8f);
            }
            if (wreck && z > 0.4f && effects > 0 && (v.uid[i] & 1) == 0) {
                // a wreck smoulders
                float ph = (time * 0.35f + i * 0.21f) % 1f;
                glow(g, smoke, sx + windX * ph * 40 * k, sy - ph * 26 * k + windY * ph * 40 * k, (6 + ph * 20) * k, (1 - ph) * 0.5f);
            }
        }
    }

    private static final int V_ANGLES = 64;
    // the paints and trims seen, each given a small number for the sprites' keys
    private final int[] paints = new int[255];
    private int paintN;

    private int paintId(int c) {
        for (int k = 0; k < paintN; k++) if (paints[k] == c) return k;
        if (paintN == paints.length) return -1;
        paints[paintN] = c;
        return paintN++;
    }

    /**
     * A ground vehicle as a sprite (its shadow, body, lamps and light bar, turret and tracks), at a heading in 64
     * steps and a size in 4% steps, or -1 to draw it as shapes (no sprites, it moves by itself like a rotor, or it's
     * too big for one). Any style VehicleArt draws is cached the same way, so new vehicles come in by themselves.
     */
    private int vehicleSprite(Content.VType t, int style, int variant, int col, float L, float W, float head, boolean wreck, boolean night,
                              boolean lights, float turret, float tread, boolean detail) {
        if (sprites == null || VehicleArt.animated(style) || style < 0 || style > 63 || t.index >= 512 || variant > 3) return -1;
        int ci = paintId(col), si = paintId(t.stripe);
        if (ci < 0 || si < 0) return -1;
        int lq = Math.round((float) (Math.log(L) / LOG_STEP));
        float Ls = (float) Math.exp(lq * LOG_STEP), Ws = W * Ls / L;
        int side = (int) Math.ceil(1.6f * Math.max(Ls, Ws) + 2 * (Ls * 0.05f + 1) + 6);
        if (side > SpriteAtlas.MAX || lq < -64 || lq > 190) return -1;
        int hb = Math.round(head / (float) (2 * Math.PI) * V_ANGLES);
        hb = ((hb % V_ANGLES) + V_ANGLES) % V_ANGLES;
        int lightsQ = lights ? 1 + (((int) (time * 6)) & 1) + 2 * (((int) (time * 7)) & 1) : 0;
        int turQ = 0;
        if (VehicleArt.turreted(style)) {
            turQ = Math.round(turret / (float) (2 * Math.PI) * 32);
            turQ = ((turQ % 32) + 32) % 32;
        }
        int treadQ = 0;
        float step = Math.max(2f, Ls * 0.06f);
        if (style == VehicleArt.TANK) treadQ = Math.min(3, (int) ((((tread % step) + step) % step) / step * 4));
        long key = 2L | (long) t.index << 3 | (long) variant << 12 | (long) ci << 14 | (long) si << 22 | (wreck ? 1L : 0) << 30
                | (night ? 1L : 0) << 31 | (long) lightsQ << 32 | (long) turQ << 35 | (long) treadQ << 40 | (long) hb << 42
                | (long) (lq + 64) << 48 | (detail ? 1L : 0) << 56 | (long) style << 57;
        int s = sprites.find(key);
        if (s >= 0) return s;
        s = sprites.add(key, side);
        if (s < 0) return -1;
        float qh = (float) (hb * 2 * Math.PI / V_ANGLES);
        Gfx sg = sprites.begin(s);
        if (detail) {
            sg.save();
            sg.translate(Ls * 0.05f + 1, Ls * 0.08f + 1);
            sg.rotate(qh);
            art.shadow(sg, shadow, style, Ls, Ws);
            sg.restore();
        }
        sg.rotate(qh);
        art.draw(sg, style, variant, col, t.stripe, Ls, Ws, wreck, lights, (float) (turQ * 2 * Math.PI / 32), treadQ * step / 4, detail);
        sprites.end(sg);
        return s;
    }

    /** A vehicle too small on the screen to draw true to size: a square of a few px, coloured by side. */
    private void vehicleMark(Gfx g, Content.VType t, float sx, float sy, boolean wreck, boolean traffic) {
        float s = Math.round(Math.max(2, (traffic ? 1.4f : 2f) * dp));
        int c = wreck ? 0xFF303030 : traffic ? 0xFFB8B4AC : t.faction.equals("police") ? 0xFF7FA8FF : t.faction.equals("army") ? 0xFFD8CC88 : 0xFFE3B21F;
        float x = Math.round(sx - s / 2), y = Math.round(sy - s / 2);
        if (!traffic) {
            g.color(0xFF101010);
            g.fillRect(x - 1, y - 1, s + 2, s + 2);
        }
        g.color(c);
        g.fillRect(x, y, s, s);
    }

    private void vehicleDots(Gfx g, Camera cam) {
        Vehicles v = w.veh;
        float z = cam.zoom;
        float s = 3 * dp;
        float x0 = -s, y0 = -s, x1 = cam.sw + s, y1 = cam.sh + s;
        for (int i = 0; i < v.top; i++) {
            if (v.state[i] == Vehicles.V_NONE || v.state[i] == Vehicles.V_PARKED || v.role[i] == Vehicles.R_LIFE) continue;
            Content.VType t = v.type(i);
            float sx = cam.toScreenX(v.x[i]), sy = cam.toScreenY(v.y[i]);
            if (sx < x0 || sy < y0 || sx > x1 || sy > y1) continue;
            boolean wreck = v.state[i] == Vehicles.V_WRECK;
            if (wreck && z < 0.12f) continue;
            if (v.siren[i] && !wreck) glow(g, ((int) (time * 6) & 1) == 0 ? glowRed : glowBlue, sx, sy, s * 2.5f, 0.6f);
            vehicleMark(g, t, sx, sy, wreck, false);
        }
    }

    // ------------------------------------------------------------------ effects

    private void effects(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Effects fx = w.fx;
        float z = cam.zoom;
        for (int k = 0; k < fx.count; k++) {
            int i = (fx.head - 1 - k + Effects.MAX) % Effects.MAX;
            if (fx.age[i] >= fx.life[i]) continue;
            byte fk = fx.kind[i];
            if (effects == 0 && (fk == Effects.SMOKE && (i & 1) == 1 || fk == Effects.SPARK || fk == Effects.FLASH && (i & 1) == 1)) continue;
            float x = fx.fx[i], y = fx.fy[i];
            if (x < x0 - 300 || x > x1 + 300 || y < y0 - 300 || y > y1 + 300) continue;
            float t = fx.age[i] / fx.life[i];
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            switch (fx.kind[i]) {
                case Effects.TRACER: {
                    if (z < (effects == 2 ? 0.12f : 0.2f)) break;
                    // a faint streak, and a bright slug running down it
                    float ex = cam.toScreenX(fx.fx2[i]), ey = cam.toScreenY(fx.fy2[i]);
                    float lw = Math.max(0.8f * dp, 1.2f * z);
                    g.color(((int) ((1 - t) * 120) << 24) | 0xFFD070);
                    g.line(sx, sy, ex, ey, lw);
                    float h0 = Math.max(0, t * 1.3f - 0.3f), h1 = Math.min(1, t * 1.3f);
                    g.color(((int) ((1 - t * 0.5f) * 255) << 24) | 0xFFF8D0);
                    g.line(sx + (ex - sx) * h0, sy + (ey - sy) * h0, sx + (ex - sx) * h1, sy + (ey - sy) * h1, lw * 1.4f);
                    break;
                }
                case Effects.FLASH: {
                    if (z < (effects == 2 ? 0.2f : 0.3f)) break;
                    // a muzzle flash: a hot star and a cone of flame forward
                    float a = fx.fx2[i];
                    float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                    float mx = sx + ca * Math.max(7 * z, 3 * dp), my = sy + sa * Math.max(7 * z, 3 * dp);
                    float s = Math.max(4 * dp, 6 * z) * (1 - t * 0.5f);
                    glow(g, glowWarm, mx, my, s * 3.4f, 0.85f * (1 - t));
                    g.color(0xC0FFB040);
                    poly[0] = mx - sa * s * 0.3f; poly[1] = my + ca * s * 0.3f;
                    poly[2] = mx + ca * s * 1.4f; poly[3] = my + sa * s * 1.4f;
                    poly[4] = mx + sa * s * 0.3f; poly[5] = my - ca * s * 0.3f;
                    g.fillPoly(poly, 3);
                    g.color(0xF0FFF6C8);
                    g.line(mx - sa * s * 0.5f, my + ca * s * 0.5f, mx + sa * s * 0.5f, my - ca * s * 0.5f, Math.max(1, 0.6f * dp));
                    g.line(mx, my, mx + ca * s * 0.9f, my + sa * s * 0.9f, Math.max(1, 0.8f * dp));
                    g.fillCircle(mx, my, s * 0.24f);
                    break;
                }
                case Effects.BLAST:
                case Effects.BIGBLAST: {
                    float base = fx.fx2[i] * z;
                    float rad = Math.max(base * (0.4f + t * 0.8f), 5 * dp);
                    float fade = 1 - t;
                    glow(g, glowFire, sx, sy, rad * 3.4f, fade);
                    // the shockwave: a pale ring racing out
                    if (effects > 0 && t < 0.6f) {
                        float rr = Math.max(base * (0.3f + t * 2.6f), 6 * dp);
                        g.color(((int) ((0.6f - t) / 0.6f * 150) << 24) | 0xFFF4E0);
                        g.strokeCircle(sx, sy, rr, Math.max(1, rad * 0.12f * (1 - t)));
                    }
                    // the fireball: lumps of flame round a white-hot core, going to smoke
                    int lumps = effects == 0 ? 3 : effects == 2 ? 7 : 5;
                    for (int q = 0; q < lumps; q++) {
                        float qa = q * 2.4f + i, qd = rad * (0.35f + 0.25f * ((q * 7 + i) % 5) / 4f);
                        float lx = sx + (float) Math.cos(qa) * qd * (0.6f + t), ly = sy + (float) Math.sin(qa) * qd * (0.6f + t);
                        float lr = rad * (0.45f + 0.1f * (q % 3));
                        int col = t < 0.45f ? 0xFF6A18 : 0x3A3430;
                        g.color(((int) (fade * (t < 0.45f ? 210 : 160)) << 24) | col);
                        g.fillCircle(lx, ly, lr);
                    }
                    g.color(((int) (fade * 230) << 24) | 0xFFA030);
                    g.fillCircle(sx, sy, rad * 0.7f);
                    g.color(((int) (Math.max(0, 1 - t * 2) * 255) << 24) | 0xFFF4C0);
                    g.fillCircle(sx, sy, rad * 0.42f);
                    // debris
                    if (effects > 0 && t < 0.7f) {
                        g.color(((int) ((1 - t) * 255) << 24) | 0xFFD070);
                        for (int q = 0; q < 6; q++) {
                            float qa = q * 1.05f + i * 0.7f, qd = rad * (0.6f + t * 2.2f);
                            g.fillCircle(sx + (float) Math.cos(qa) * qd, sy + (float) Math.sin(qa) * qd, Math.max(1, 0.8f * dp));
                        }
                    }
                    break;
                }
                case Effects.SMOKE: {
                    // smoke puffs rise and drift downwind
                    float rad = Math.max(fx.fx2[i] * z * (0.3f + t * 0.9f), 3 * dp);
                    float drift = t * 50 * z;
                    glow(g, smoke, sx + windX * drift, sy - t * 40 * z + windY * drift, rad * 2.4f, (1 - t) * 0.75f);
                    break;
                }
                case Effects.SPARK:
                    g.color(0xFFFFFFC0);
                    g.fillCircle(sx, sy, Math.max(2.5f * z, 1.2f * dp));
                    break;
                default:
            }
        }
    }

    // ------------------------------------------------------------------ the map overlays

    private void overlays(Gfx g, Camera cam) {
        float z = cam.zoom;
        // the interface's own areas are taken before any label
        for (int i = 0; i < keepN * 4; i++) placed[i] = keep[i];
        placedN = hudN = keepN;
        keepN = 0;
        layers(g, cam);
        // what just happened takes its place first; then what the simulation knows but didn't show
        callouts(g, cam);
        marks(g, cam);
        // the infection as a soft red bleed over the sectors (from far out, and where the dead are only counted)
        if ((z < 0.55f || clean && z < 1.2f) && (overlay == OV_INFECTION || overlay == OV_FORCES)) {
            // close in the dead are drawn one by one: the bleed only hints at those indoors (Clean keeps a soft wash
            // at every zoom, so where the infection is reads at a glance)
            float a = z >= 0.55f ? 0.3f : z > 0.3f ? 0.25f + (0.55f - z) / 0.25f * 0.35f : z > 0.2f ? 0.6f + (0.3f - z) * 4 : 1;
            if (clean) a *= 0.75f;
            infection.draw(g, cam, a * (overlay == OV_FORCES ? 0.6f : 1));
        }
        // hordes on the march: from far a clear marker (a dark red disc with a white rim, the count in it) heading for
        // its goal, over a soft red stain the size of the horde; close in the stain and its ring as before
        float hm = nat != null ? 1 - clamp01((z - 0.03f) / 0.05f) : 0;
        for (Strategic.Horde h : w.strat.hordes) {
            if (!h.alive) continue;
            float sx = cam.toScreenX(h.x), sy = cam.toScreenY(h.y);
            float rad = Math.max(10 * dp, (60 + (float) Math.sqrt(h.count) * 5) * z);
            if (sx < -rad * 2 || sy < -rad * 2 || sx > cam.sw + rad * 2 || sy > cam.sh + rad * 2) continue;
            glow(g, glowRed, sx, sy, rad * 3, 0.65f * (1 - 0.35f * hm));
            String hl = fmt(h.count) + " zombies";
            if (hm > 0) {
                float mr = Math.min(17 * dp, 9 * dp + (float) Math.sqrt(h.count) * 0.045f * dp);
                if (h.target >= 0) {
                    // its heading: a short arrow out of the disc towards where it's going
                    float tx = cam.toScreenX(h.tx), ty = cam.toScreenY(h.ty), dx = tx - sx, dy = ty - sy, dl = (float) Math.sqrt(dx * dx + dy * dy);
                    if (dl > mr + 14 * dp) {
                        float reach = Math.min(dl, mr + 34 * dp);
                        float ex = sx + dx / dl * reach, ey = sy + dy / dl * reach;
                        g.color(MapPainter.alpha(0xFF200404, 0.6f * hm));
                        g.line(sx, sy, ex, ey, 4.4f * dp);
                        arrow(g, sx, sy, ex, ey, MapPainter.alpha(0xFFFF7060, hm), mr + 2 * dp);
                    }
                }
                g.color(MapPainter.alpha(0xFF1A0404, 0.9f * hm));
                g.fillCircle(sx, sy, mr + 2 * dp);
                g.color(MapPainter.alpha(0xFFF4F0EC, hm));
                g.fillCircle(sx, sy, mr + 1.2f * dp);
                g.color(MapPainter.alpha(0xFFB01414, hm));
                g.fillCircle(sx, sy, mr);
                // a pulse round it: it's on the move
                float ph = (time * 0.8f + h.id * 0.37f) % 1;
                g.color(MapPainter.alpha(0xFFFF5040, hm * (1 - ph) * 0.8f));
                g.strokeCircle(sx, sy, mr + (2 + ph * 9) * dp, 1.4f * dp);
                claim(sx - mr - 2 * dp, sy - mr - 2 * dp, sx + mr + 2 * dp, sy + mr + 2 * dp);
                String c = h.count >= 1000 ? (h.count >= 100000 ? h.count / 1000 + "k" : (h.count / 100) / 10f + "k") : h.count + "";
                labelAlways(g, c, sx, sy + 4 * dp, mr > 12 * dp ? 11.5f : 10, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
                if (hm >= 1) continue;
            }
            g.color(MapPainter.alpha(0x70901010, 1 - hm));
            g.fillCircle(sx, sy, rad);
            g.color(MapPainter.alpha(0xFFFF6060, 1 - hm));
            g.strokeCircle(sx, sy, rad, 1.6f * dp);
            if (h.target >= 0) arrow(g, sx, sy, cam.toScreenX(h.tx), cam.toScreenY(h.ty), 0xC0FF7070, rad);
            float hw = g.textWidth(hl, 12 * dp, true) / 2 + 3 * dp;
            float lx = Math.max(Math.max(areaX0, 0) + hw, Math.min(Math.min(areaX1, cam.sw) - hw, sx));
            float ly = Math.max(Math.max(areaY0, 0) + 13 * dp, sy - rad - 5 * dp);
            label(g, hl, lx, ly, 12, 0xFFFFD0D0, Gfx.ALIGN_CENTER, true);
        }
        // refugee columns: ones close together on the screen are one marker (with their people added up)
        refN = 0;
        for (Strategic.Column c : w.strat.columns) {
            if (!c.alive) continue;
            float sx = cam.toScreenX(c.x), sy = cam.toScreenY(c.y);
            float rad = Math.max(5 * dp, 14 * z);
            int near = -1;
            for (int q = 0; q < refN; q++)
                if (Math.abs(refXY[q * 2] - sx) < rad * 3 && Math.abs(refXY[q * 2 + 1] - sy) < rad * 3) near = q;
            if (near >= 0) {
                refCount[near] += c.count;
                continue;
            }
            if (refN < refCount.length) {
                refXY[refN * 2] = sx;
                refXY[refN * 2 + 1] = sy;
                refCount[refN++] = c.count;
            }
            g.color(0xFF0A1830);
            g.fillCircle(sx, sy, rad + dp);
            g.color(0xFFF0E6D0);
            g.fillCircle(sx, sy, rad);
            g.color(0xFF3060A0);
            g.strokeCircle(sx, sy, rad, 1.4f * dp);
        }
        // the airliner wreck
        if (w.strat.crashX >= 0) {
            float sx = cam.toScreenX(w.strat.crashX), sy = cam.toScreenY(w.strat.crashY);
            float k = Math.max(z, 0.4f * dp / 2);
            g.save();
            g.translate(sx, sy);
            g.rotate(0.6f);
            g.color(0xFFB8B8B0);
            g.fillRect(-60 * k, -6 * k, 90 * k, 12 * k);
            g.fillRect(-10 * k, -38 * k, 16 * k, 76 * k);
            g.color(0xFF303030);
            g.fillRect(30 * k, -6 * k, 40 * k, 12 * k);
            g.restore();
        }
        // squads as small unit symbols only when far out (closer in, the soldiers and their vehicles show themselves)
        symN = 0;
        if (z < SYMBOL_ZOOM) {
            for (Squads.Squad s : w.sq.list) {
                if (!s.alive) continue;
                float[] p = w.sq.where(s);
                float sx = cam.toScreenX(p[0]), sy = cam.toScreenY(p[1]);
                if (sx < -20 * dp || sy < -20 * dp || sx > cam.sw + 20 * dp || sy > cam.sh + 20 * dp) continue;
                if (s.order == Squads.O_IDLE && z < 0.08f) continue;
                // one on top of another: a single symbol, with how many under it
                int on = -1;
                for (int q = 0; q < symN; q++)
                    if (Math.abs(symXY[q * 2] - sx) < 14 * dp && Math.abs(symXY[q * 2 + 1] - sy) < 10 * dp) on = q;
                if (on >= 0 && s != selected) {
                    symCount[on]++;
                    continue;
                }
                if (symN < symCount.length) {
                    symXY[symN * 2] = sx;
                    symXY[symN * 2 + 1] = sy;
                    symCount[symN++] = 1;
                }
                int col = s.faction == Ents.COP ? 0xFF3B6FD8 : 0xFF8A8250;
                float hw = 4 * dp, hh = 2.7f * dp;
                g.color(0xFF0C0C0C);
                g.fillRect(sx - hw - dp, sy - hh - dp, hw * 2 + 2 * dp, hh * 2 + 2 * dp);
                g.color(col);
                g.fillRect(sx - hw, sy - hh, hw * 2, hh * 2);
                g.color(0xE0FFFFFF);
                g.line(sx - hw, sy - hh, sx + hw, sy + hh, Math.max(1, 0.8f * dp));
                if (s == selected) {
                    g.color(0xFFFFE040);
                    g.strokeRect(sx - hw - 3 * dp, sy - hh - 3 * dp, hw * 2 + 6 * dp, hh * 2 + 6 * dp, 1.6f * dp);
                }
            }
        }
        for (int q = 0; q < symN; q++)
            if (symCount[q] > 1) labelAlways(g, "\u00D7" + symCount[q], symXY[q * 2] + 8 * dp, symXY[q * 2 + 1] + 4 * dp, 9.5f, 0xFFFFFFFF, Gfx.ALIGN_LEFT, true);
        // calls and the cordon
        if (z < 0.55f && z > 0.04f) {
            // close in the fight itself shows; further out a pulsing ring marks each call, the dead counted there
            float pulse = 0.5f + 0.5f * (float) Math.sin(time * 4);
            for (Dispatch.Incident in : w.disp.incidents) {
                if (!in.open) continue;
                float sx = cam.toScreenX(in.x), sy = cam.toScreenY(in.y);
                if (sx < -40 * dp || sy < -40 * dp || sx > cam.sw + 40 * dp || sy > cam.sh + 40 * dp) continue;
                int col = in.army ? 0xFFE0A030 : 0xFFFF4848;
                boolean big = in.zombies > 0;
                float rr = (big ? 9 + pulse * 3 : 5 + pulse * 2) * dp;
                // (with a margin, so a place name below keeps clear of the count)
                if (!place(sx - rr - 3 * dp, sy - rr - 3 * dp, sx + rr + 3 * dp, sy + rr + 6 * dp)) continue;
                g.color(MapPainter.alpha(col, 0.25f + pulse * 0.2f));
                g.fillCircle(sx, sy, rr);
                g.color(col);
                g.strokeCircle(sx, sy, rr, 1.8f * dp);
                if (big && z > 0.06f) labelAlways(g, in.zombies >= 1000 ? (in.zombies / 1000) + "k" : in.zombies + "", sx, sy + 4 * dp, 11, 0xFFFFFFFF, Gfx.ALIGN_CENTER, true);
            }
        }
        if (z > 0.3f) for (Dispatch.Post p : w.disp.posts) {
            if (!manned(p)) continue;
            float sx = cam.toScreenX(p.x), sy = cam.toScreenY(p.y);
            if (sx < -30 * dp || sy < -30 * dp || sx > cam.sw + 30 * dp || sy > cam.sh + 30 * dp) continue;
            if (clean) cleanBar(g, sx, sy, p.rx, p.ry, Math.max(8 * dp, 16 * z), dp);
            else checkpointBar(g, sx, sy, p.rx, p.ry, Math.max(6 * dp, 14 * z), dp);
        }
        // the selected squad's goal: a flag
        if (selected != null && selected.alive) {
            float[] p = w.sq.where(selected);
            float gx = cam.toScreenX(selected.gx), gy = cam.toScreenY(selected.gy);
            g.color(0xA0FFE040);
            dashedLine(g, cam.toScreenX(p[0]), cam.toScreenY(p[1]), gx, gy, 1.5f * dp, 6 * dp);
            flag(g, gx, gy, 0xFFFFE040);
        }
        // the formations' symbols (drawn later, by Forces) keep their ground: names don't go under them
        float fs = Forces.symbolSize(dp), fhw = fs * 1.3f + 1.5f * dp, fhh = fs * 0.85f;
        if (z < Forces.SYMBOL_ZOOM) for (Forces.Formation f : w.forces.formations) {
            if (!f.alive) continue;
            float sx = cam.toScreenX(f.hq.x), sy = cam.toScreenY(f.hq.y);
            if (sx < -fhw || sy < -fhh || sx > cam.sw + fhw || sy > cam.sh + fhh) continue;
            claim(sx - fhw, sy - fhh + 0.5f * dp, sx + fhw, sy + fhh + 6 * dp);
        }
        // place names: the most important first, and none on top of another
        if (names) townNames(g, cam, w.r.settlements, true);
        // then, in falling order of importance, whatever finds room: facilities, the overlays' badges, refugee
        // columns' numbers, the states' names
        // facilities: icons, greyed when overrun
        if (z < 1.2f) {
            for (Region.Facility f : w.r.facilities) {
                if (f.kind == Region.F_HELIPAD || f.kind == Region.F_PARK) continue;
                if (f.kind == Region.F_DEPOT || f.kind == Region.F_LAB) {
                    if (z < 0.15f) continue;
                }
                if (z < 0.06f && f.kind != Region.F_POWER && f.kind != Region.F_BASE && f.kind != Region.F_PRISON) continue;
                if (z < 0.12f && (f.kind == Region.F_FIRE || f.kind == Region.F_FUEL || f.kind == Region.F_WATER || f.kind == Region.F_PHONE || f.kind == Region.F_FOODW)) continue;
                float sx = cam.toScreenX(f.x), sy = cam.toScreenY(f.y);
                if (sx < -30 * dp || sy < -30 * dp || sx > cam.sw + 30 * dp || sy > cam.sh + 30 * dp) continue;
                boolean on = w.strat.online[f.id];
                // from close in the building itself shows: the icon shrinks, then gives way to the name alone, so it
                // never sits on the people at its door (where the fights are)
                float s = (z < 0.12f ? 7.5f : z < 0.4f ? 9.5f : 7) * dp;
                if (z >= 0.6f) s = 0;
                // an icon only where it doesn't cover a name (or another icon)
                if (s > 0 && !place(sx - s - dp, sy - s - dp, sx + s + dp, sy + s + dp)) continue;
                if (s > 0) facilityIcon(g, f.kind, sx, sy, on, s);
                if (z > 0.35f && names) {
                    String fn = on ? f.name : f.name + " (overrun)";
                    float tw = g.textWidth(fn, 10.5f * dp, false), ly = sy + s + 12 * dp;
                    if (place(sx - tw / 2, ly - 10 * dp, sx + tw / 2, ly + 3 * dp)) labelAlways(g, fn, sx, ly, 10.5f, on ? 0xFFFFFFFF : 0xFFFF8A80, Gfx.ALIGN_CENTER, false);
                }
            }
        }
        if (overlay == OV_UTIL) {
            if (nat != null) powerLines(g, cam, cam.x0() - 80, cam.y0() - 80, cam.x1() + 80, cam.y1() + 80, true);
            utilities(g, cam);
        }
        if (overlay == OV_SUPPLY) supplies(g, cam);
        // the refugees' counts: only close in, as a small badge on each marker (further out the dots say enough)
        if (z >= 0.3f && z < 0.6f) for (int q = 0; q < refN; q++) {
            float sx = refXY[q * 2], sy = refXY[q * 2 + 1], rad = Math.max(5 * dp, 14 * z);
            label(g, people(refCount[q]), sx + rad, sy - rad, 9, 0xFFE8F0FF, Gfx.ALIGN_LEFT, true);
        }
        stateNames(g, cam);
    }

    /**
     * From the city's zoom outwards the ground is a few pixels a tile, so a diagonal highway or railway painted tile by
     * tile is a staircase. Over it, each runs as a smooth line along its graph: the railway thin and dark, the
     * highway in asphalt with a darker edge (a blown bridge is left out).
     */
    private void smoothLines(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        if (np != null) {
            nationLines(g, cam, x0, y0, x1, y1);
            return;
        }
        float z = cam.zoom;
        if (z >= 0.45f) return;
        RoadGraph rail = w.r.rails;
        if (rail != null && rail.edgeCount > 0) {
            float lw = Math.max(1.2f * dp, 24 * z);
            for (int pass = 0; pass < 2; pass++) {
                g.color(pass == 0 ? 0xC0201C18 : 0xFF6A6258);
                for (int e = 0; e < rail.edgeCount; e++) {
                    if (!rail.ealive[e]) continue;
                    float ax = rail.nx[rail.ea[e]], ay = rail.ny[rail.ea[e]], bx = rail.nx[rail.eb[e]], by = rail.ny[rail.eb[e]];
                    if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                    g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), pass == 0 ? lw + dp : lw * 0.5f);
                }
            }
        }
        RoadGraph rg = w.r.roads;
        for (int pass = 0; pass < 2; pass++) {
            g.color(pass == 0 ? 0xFF2A2C30 : MapPainter.GROUND[Tile.HIGHWAY]);
            for (int e = 0; e < rg.edgeCount; e++) {
                if (rg.ekind[e] != RoadGraph.HIGHWAY || !rg.ealive[e]) continue;
                float ax = rg.nx[rg.ea[e]], ay = rg.ny[rg.ea[e]], bx = rg.nx[rg.eb[e]], by = rg.ny[rg.eb[e]];
                if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                float lw = Math.max(1.6f * dp, rg.ehalf[e] * 2 * z);
                g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), pass == 0 ? lw + 1.2f * dp : lw);
            }
        }
    }

    // labels already placed this frame (x0, y0, x1, y1 each), so the next ones don't land on them
    private final float[] placed = new float[4 * 1024];
    private boolean justPlaced;
    private int placedN;

    /** Takes a screen rectangle for a label if it's free; false if it would overlap one already placed. */
    boolean place(float x0, float y0, float x1, float y1) {
        justPlaced = false;
        if (x0 < areaX0 || y0 < areaY0 || x1 > areaX1 || y1 > areaY1) return false;
        for (int i = 0; i < placedN; i++) {
            int k = i * 4;
            if (x0 < placed[k + 2] && x1 > placed[k] && y0 < placed[k + 3] && y1 > placed[k + 1]) return false;
        }
        justPlaced = true;
        if (placedN < 1024) {
            int k = placedN * 4;
            placed[k] = x0;
            placed[k + 1] = y0;
            placed[k + 2] = x1;
            placed[k + 3] = y1;
            placedN++;
        }
        return true;
    }

    // ------------------------------------------------------------------ callouts

    /** Seconds (real) a callout stays up; the last of it fades. */
    static final float CALLOUT_LIFE = 4.5f;
    /** This frame's refugee markers (merged columns): where on the screen, and how many people. */
    private final float[] refXY = new float[512];
    private final int[] refCount = new int[256];
    private int refN;
    /** This frame's unit symbols from far out: where, and how many are stacked into each. */
    private final float[] symXY = new float[512];
    private final int[] symCount = new int[256];
    private int symN;
    /** Callouts everywhere (Settings.popups All); otherwise only close in round the selected unit. */
    public boolean calloutsAll = true;
    /** The quarantine zones are drawn (the Town tool, or a town's sheet open); -1 for none, -2 every one, else one town. */
    public int zonesShown = -2;
    private final String[] coText = new String[24], coShown = new String[24], coShownText = new String[24];
    private final int[] coShownCount = new int[24];
    private final float[] coX = new float[24], coY = new float[24], coBorn = new float[24];
    private final int[] coKind = new int[24], coCount = new int[24];
    private long coSeen = -1;
    private final int[] coOrder = new int[24];

    /** How many callouts are up now (for the tests and the shots). */
    public int calloutsUp() {
        int n = 0;
        for (int k = 0; k < coText.length; k++) if (coText[k] != null && time - coBorn[k] < CALLOUT_LIFE) n++;
        return n;
    }

    /** Takes the new callouts from the records: one like it close by is counted into it rather than shown twice. */
    private void takeCallouts() {
        Records rc = w.stats.rec;
        long from = Math.max(coSeen + 1, rc.calloutSeq - rc.callouts.length);
        if (coSeen < 0) from = Math.max(0, rc.calloutSeq - 8); // a game just opened: only the latest few
        for (long q = from; q < rc.calloutSeq; q++) {
            Records.Callout c = rc.callouts[(int) (q % rc.callouts.length)];
            if (c == null || c.seq != q) continue;
            int slot = -1, oldest = 0;
            for (int k = 0; k < coText.length; k++) {
                if (coText[k] != null && time - coBorn[k] < CALLOUT_LIFE && coText[k].equals(c.text)
                        && Math.abs(coX[k] - c.x) < 260 && Math.abs(coY[k] - c.y) < 260) {
                    slot = k;
                    break;
                }
                if (coText[oldest] != null && (coText[k] == null || coBorn[k] < coBorn[oldest])) oldest = k;
            }
            if (slot >= 0) {
                coCount[slot]++;
                coBorn[slot] = time;
                continue;
            }
            coText[oldest] = c.text;
            coX[oldest] = c.x;
            coY[oldest] = c.y;
            coKind[oldest] = c.kind;
            coBorn[oldest] = time;
            coCount[oldest] = 1;
        }
        coSeen = rc.calloutSeq - 1;
    }

    /** Short floating text where things happened: the most important first, none on another label. */
    private void callouts(Gfx g, Camera cam) {
        takeCallouts();
        float z = cam.zoom;
        int n = 0;
        for (int k = 0; k < coText.length; k++) {
            if (coText[k] == null) continue;
            if (time - coBorn[k] >= CALLOUT_LIFE) {
                coText[k] = null;
                continue;
            }
            // unless every pop-up is wanted, only close in, round the unit picked
            if (!calloutsAll) {
                if (z < 0.6f || selected == null || !selected.alive) continue;
                float[] sp = w.sq.where(selected);
                if (Math.abs(coX[k] - sp[0]) > 400 || Math.abs(coY[k] - sp[1]) > 400) continue;
            }
            // from far out only the big things (a town, a facility, a horde, a blast)
            int prio = Records.C_PRIO[coKind[k]];
            if (z < 0.12f && prio < 3 || z < 0.03f && prio < 4) continue;
            coOrder[n++] = k;
        }
        // most important, then newest, first
        for (int a = 1; a < n; a++)
            for (int b = a; b > 0; b--) {
                int p = coOrder[b - 1], q = coOrder[b];
                int pp = Records.C_PRIO[coKind[p]], pq = Records.C_PRIO[coKind[q]];
                if (pq > pp || pq == pp && coBorn[q] > coBorn[p]) {
                    coOrder[b - 1] = q;
                    coOrder[b] = p;
                } else break;
            }
        // a few at once: the most important; of the losses ("Man down") only the two biggest
        int shown = 0, losses = 0, cap = z < 0.03f ? 2 : z < 0.12f ? 3 : 4;
        for (int o = 0; o < n && shown < cap; o++) {
            int k = coOrder[o];
            if (coKind[k] == Records.C_LOSS && losses >= 2) continue;
            float age = time - coBorn[k];
            float a = Math.max(0, Math.min(1, Math.min(age * 6, (CALLOUT_LIFE - age) / 1.2f)));
            float sx = cam.toScreenX(coX[k]), sy = cam.toScreenY(coY[k]) - (16 + 10 * Math.min(1, age / CALLOUT_LIFE)) * dp;
            // (the words with their count made again only when the count changes, not each frame)
            if (coShown[k] == null || coShownCount[k] != coCount[k] || coShownText[k] != coText[k]) {
                coShown[k] = coCount[k] > 1 ? coText[k] + " ×" + coCount[k] : coText[k];
                coShownCount[k] = coCount[k];
                coShownText[k] = coText[k];
            }
            String t = coShown[k];
            float ts = 11.5f * dp, tw = g.textWidth(t, ts, true), ph = 18 * dp;
            float x0 = sx - tw / 2 - 12 * dp, x1 = sx + tw / 2 + 8 * dp, y0 = sy - ph / 2, y1 = sy + ph / 2;
            if (sx < 0 || sx > cam.sw || sy + ph < 0 || sy > cam.sh) continue;
            // kept whole on the screen: the pill slides in from an edge (the tick still points at the place)
            float m = 4 * dp, shift = x0 < m ? m - x0 : x1 > cam.sw - m ? cam.sw - m - x1 : 0, vs = y0 < m ? m - y0 : y1 + 5 * dp > cam.sh - m ? cam.sh - m - y1 - 5 * dp : 0;
            x0 += shift;
            x1 += shift;
            y0 += vs;
            y1 += vs;
            sy += vs;
            if (!place(x0, y0, x1, y1 + 5 * dp)) continue;
            shown++;
            if (coKind[k] == Records.C_LOSS) losses++;
            int col = Records.C_COLOR[coKind[k]];
            g.color(MapPainter.alpha(0xE0140C0C, a));
            g.fillRoundRect(x0, y0, x1 - x0, ph, ph / 2);
            g.color(MapPainter.alpha(col, a));
            g.fillRoundRect(x0 + 4 * dp, y0 + 4 * dp, 3 * dp, ph - 8 * dp, 1.5f * dp);
            // a tick down to the place
            g.line(sx, y1, sx, y1 + 5 * dp, 1.4f * dp);
            labelAlways(g, t, (x0 + x1) / 2 + 2 * dp, sy + ts * 0.36f, 11.5f, MapPainter.alpha(0xFFFFFFFF, a), Gfx.ALIGN_CENTER, true);
        }
    }

    // ------------------------------------------------------------------ what the simulation has, drawn

    private java.util.List<float[]> safe = new java.util.ArrayList<float[]>();
    private float safeT = -9;

    /** Survivors' safe points, drones over the streets, the precinct's cordon and how long its calls have waited. */
    private void marks(Gfx g, Camera cam) {
        float z = cam.zoom;
        boolean survivor = w.mode == World.MODE_SURVIVOR || w.roles.role == Roles.SURVIVOR;
        // safe points: where a person on foot is safe (the survivor's goal; on the forces layer for everyone)
        if (survivor || overlay == OV_FORCES) {
            if (time - safeT > 1 || time < safeT) {
                safeT = time;
                safe = w.strat.safePoints();
            }
            float best = Float.MAX_VALUE;
            float[] near = null;
            int pe = w.playerEnt;
            for (float[] p : safe) {
                float sx = cam.toScreenX(p[0]), sy = cam.toScreenY(p[1]);
                if (pe >= 0) {
                    float d = (p[0] - w.e.x[pe]) * (p[0] - w.e.x[pe]) + (p[1] - w.e.y[pe]) * (p[1] - w.e.y[pe]);
                    if (d < best) {
                        best = d;
                        near = p;
                    }
                }
                if (sx < -40 * dp || sy < -40 * dp || sx > cam.sw + 40 * dp || sy > cam.sh + 40 * dp) continue;
                float rr = Math.max(9 * dp, (p[2] == Strategic.SAFE_BASE ? 700 : 300) * z);
                float pulse = 0.5f + 0.5f * (float) Math.sin(time * 2.5f);
                g.color(MapPainter.alpha(0xFF50E080, 0.12f + 0.08f * pulse));
                g.fillCircle(sx, sy, rr);
                g.color(0xFF50E080);
                g.strokeCircle(sx, sy, rr, 2 * dp);
                g.color(0xFF0C2010);
                g.fillCircle(sx, sy, 6 * dp);
                g.color(0xFF60F090);
                g.fillRect(sx - 1.2f * dp, sy - 4 * dp, 2.4f * dp, 8 * dp);
                g.fillRect(sx - 4 * dp, sy - 1.2f * dp, 8 * dp, 2.4f * dp);
                int kind = (int) p[2];
                String lab = "Safe: " + (kind >= 0 && kind < Strategic.SAFE_NAMES.length ? Strategic.SAFE_NAMES[kind] : "here");
                label(g, lab, sx, sy - 10 * dp, 11, 0xFFB8FFC8, Gfx.ALIGN_CENTER, true);
            }
            if (survivor && near != null && pe >= 0 && w.e.loc[pe] == Ents.FREE) {
                // the way to the nearest: a dashed line from you
                float px = cam.toScreenX(w.e.x[pe]), py = cam.toScreenY(w.e.y[pe]);
                g.color(0xA050E080);
                dashedLine(g, px, py, cam.toScreenX(near[0]), cam.toScreenY(near[1]), 1.6f * dp, 7 * dp);
            }
        }
        // drones: a small quad orbiting over the one flying it
        if (z > 0.08f && !w.strategic) {
            ArmedAI ai = w.aai;
            // what a drone watches is shown only for the squad or person picked: a faint outline, no fill (dozens of
            // filled rings over a fight hid it)
            float selX = Float.NaN, selY = 0;
            if (selected != null && selected.alive) {
                float[] p = w.sq.where(selected);
                selX = p[0];
                selY = p[1];
            } else if (inspectEnt >= 0 && inspectEnt < w.e.top) {
                selX = w.e.x[inspectEnt];
                selY = w.e.y[inspectEnt];
            }
            boolean ringDrawn = false;
            for (int k = 0; k < ai.droneN; k++) {
                float rr = DRONE_SEES * z;
                float ddx = ai.drones[k * 2] - selX, ddy = ai.drones[k * 2 + 1] - selY;
                if (!ringDrawn && selX == selX && ddx * ddx + ddy * ddy < 90 * 90 && z >= 0.3f && rr < Math.max(cam.sw, cam.sh) * 0.6f) {
                    float cx = cam.toScreenX(ai.drones[k * 2]), cy = cam.toScreenY(ai.drones[k * 2 + 1]);
                    g.color(0x5090C8FF);
                    dashedCircle(g, cx, cy, rr, 1f * dp, 6 * dp);
                    ringDrawn = true;
                }
                float a = time * 1.3f + k * 2.1f, orbit = Math.max(34, 16 * dp / z);
                float dx = ai.drones[k * 2] + (float) Math.cos(a) * orbit, dy = ai.drones[k * 2 + 1] + (float) Math.sin(a) * orbit;
                float sx = cam.toScreenX(dx), sy = cam.toScreenY(dy);
                if (sx < -20 * dp || sy < -20 * dp || sx > cam.sw + 20 * dp || sy > cam.sh + 20 * dp) continue;
                // about a metre across (a few px further out)
                quad(g, sx, sy, Math.max(1.5f * dp, 2 * z), a);
            }
        }
        // the precinct: its cordon posts from further out, and how long each call in its district has waited
        if (w.roles.role == Roles.PRECINCT && z > 0.04f) {
            if (z <= 0.3f && z > 0.08f) for (Dispatch.Post p : w.disp.posts) {
                if (!manned(p)) continue;
                float sx = cam.toScreenX(p.x), sy = cam.toScreenY(p.y);
                if (sx < -30 * dp || sy < -30 * dp || sx > cam.sw + 30 * dp || sy > cam.sh + 30 * dp) continue;
                checkpointBar(g, sx, sy, p.rx, p.ry, 5 * dp, dp);
            }
            for (Dispatch.Incident in : w.disp.incidents) {
                if (!in.open || in.assigned > 0 || !w.roles.inDistrict(in.sector)) continue;
                float sx = cam.toScreenX(in.x), sy = cam.toScreenY(in.y);
                if (sx < -30 * dp || sy < -30 * dp || sx > cam.sw + 30 * dp || sy > cam.sh + 30 * dp) continue;
                callClock(g, sx + 14 * dp, sy - 14 * dp, (float) (w.time - in.created));
            }
        }
    }

    /** A call's waiting clock: an arc that fills over half an hour (red past it) and the minutes. */
    void callClock(Gfx g, float x, float y, float waited) {
        float r = 8 * dp, f = Math.max(0, Math.min(1, waited / 30f));
        int col = waited < 10 ? 0xFFE0E0E0 : waited < 30 ? 0xFFFFC040 : 0xFFFF5040;
        g.color(0xE0101318);
        g.fillCircle(x, y, r + 2 * dp);
        int n = 2 + (int) (f * 24);
        float[] xy = new float[(n + 1) * 2];
        for (int k = 0; k <= n; k++) {
            double a = -Math.PI / 2 + f * Math.PI * 2 * k / n;
            xy[k * 2] = x + (float) Math.cos(a) * r;
            xy[k * 2 + 1] = y + (float) Math.sin(a) * r;
        }
        g.color(col);
        if (f > 0.02f) for (int k = 1; k <= n; k++) g.line(xy[k * 2 - 2], xy[k * 2 - 1], xy[k * 2], xy[k * 2 + 1], 2.2f * dp);
        String t = (int) waited + "m";
        if (place(x - 12 * dp, y + r + 1 * dp, x + 12 * dp, y + r + 13 * dp)) labelAlways(g, t, x, y + r + 11 * dp, 10, col, Gfx.ALIGN_CENTER, true);
    }

    /** A small quadcopter seen from above: four rotors on an X. */
    void quad(Gfx g, float x, float y, float s, float a) {
        float c = (float) Math.cos(a * 0.3f), si = (float) Math.sin(a * 0.3f);
        g.color(0x50000000);
        g.fillCircle(x + s * 0.5f, y + s * 0.7f, s * 0.7f);
        for (int k = 0; k < 4; k++) {
            float ang = (float) (Math.PI / 4 + k * Math.PI / 2);
            float ex = x + (float) (Math.cos(ang) * c - Math.sin(ang) * si) * s, ey = y + (float) (Math.sin(ang) * c + Math.cos(ang) * si) * s;
            g.color(0xFF101418);
            g.line(x, y, ex, ey, Math.max(1.5f, s * 0.22f));
            g.color(0x90C8D8E8);
            g.fillCircle(ex, ey, s * 0.42f);
            g.color(0xFF101418);
            g.strokeCircle(ex, ey, s * 0.42f, Math.max(1, s * 0.08f));
        }
        g.color(0xFF2A3440);
        g.fillCircle(x, y, s * 0.3f);
        g.color(0xFFFF4040);
        g.fillCircle(x, y, s * 0.1f);
    }

    /** Takes a screen rectangle whatever is there already (a mark drawn later that labels must not cover). */
    private void claim(float x0, float y0, float x1, float y1) {
        if (placedN >= 1024) return;
        int k = placedN++ * 4;
        placed[k] = x0;
        placed[k + 1] = y0;
        placed[k + 2] = x1;
        placed[k + 3] = y1;
    }

    /** An arrow from a point to another, starting outside a radius. */
    void arrow(Gfx g, float x, float y, float tx, float ty, int color, float startR) {
        float dx = tx - x, dy = ty - y, dl = (float) Math.sqrt(dx * dx + dy * dy);
        if (dl < startR + 12 * dp) return;
        float ux = dx / dl, uy = dy / dl;
        float ax = x + ux * startR, ay = y + uy * startR;
        g.color(color);
        g.line(ax, ay, tx, ty, 2 * dp);
        float ah = 8 * dp;
        poly[0] = tx;
        poly[1] = ty;
        poly[2] = tx - ux * ah - uy * ah * 0.55f;
        poly[3] = ty - uy * ah + ux * ah * 0.55f;
        poly[4] = tx - ux * ah + uy * ah * 0.55f;
        poly[5] = ty - uy * ah - ux * ah * 0.55f;
        g.fillPoly(poly, 3);
    }

    /** A little flag on a pole, planted at a point (an order's goal). */
    void flag(Gfx g, float x, float y, int color) {
        float h = 16 * dp;
        g.color(0xC0000000);
        g.fillCircle(x, y, 2.5f * dp);
        g.line(x, y, x, y - h, 2.6f * dp);
        g.color(0xFFF0F0F0);
        g.line(x, y, x, y - h, 1.4f * dp);
        poly[0] = x;
        poly[1] = y - h;
        poly[2] = x + 10 * dp;
        poly[3] = y - h + 3.5f * dp;
        poly[4] = x;
        poly[5] = y - h + 7 * dp;
        g.color(0xC0000000);
        g.fillPoly(poly, 3);
        poly[2] -= dp;
        poly[1] += dp * 0.6f;
        poly[5] -= dp * 0.6f;
        g.color(color);
        g.fillPoly(poly, 3);
    }

    // ------------------------------------------------------------------ a real-scale map

    private static float clamp01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    /** How far the district pictures have faded in over the country picture at a zoom (0..1). */
    static float districtFade(float z) {
        return clamp01((z / NationPainter.Z_DISTRICT - 0.85f) / 0.3f);
    }

    /** How far the street pictures have faded in over the district pictures at a zoom (0..1). */
    static float streetFade(float z) {
        return clamp01((z / NationPainter.Z_STREET - 1) / 0.25f);
    }

    /** Whether every street picture of a fine square is painted (at any level). */
    private boolean streetsAt(int fx, int fy) {
        int per = NationPainter.FINE / MapPainter.CHUNK;
        for (int cy = fy * per; cy < (fy + 1) * per; cy++)
            for (int cx = fx * per; cx < (fx + 1) * per; cx++) {
                boolean any = false;
                for (int l = 0; l < MapPainter.PPT.length && !any; l++) any = map.has(cx, cy, l);
                if (!any) return false;
            }
        return true;
    }

    /** A real-scale map with no world on it: the ground, the lines, the buildings and the names. */
    private void drawNation(Gfx g, Camera cam, float dt) {
        time += dt;
        dp = cam.dp;
        float z = cam.zoom;
        g.color(NationPainter.WATER_DEEP);
        g.fillRect(0, 0, g.width(), g.height());
        groundNation(g, cam);
        float x0 = cam.x0() - 80, y0 = cam.y0() - 80, x1 = cam.x1() + 80, y1 = cam.y1() + 80;
        nationLines(g, cam, x0, y0, x1, y1);
        if (z >= 0.22f) buildings(g, cam, x0, y0, x1, y1);
        lqN = 0;
        deferLabels = true;
        for (int i = 0; i < keepN * 4; i++) placed[i] = keep[i];
        placedN = hudN = keepN;
        keepN = 0;
        nationLabels(g, cam);
        flushLabels(g);
        areaX0 = areaY0 = -1e9f;
        areaX1 = areaY1 = 1e9f;
        g.image(vignette, 0, 0, g.width(), g.height());
    }

    /**
     * The ground of a real-scale map: the country picture under everything; district pictures fading in over it from
     * zoom 0.012; street pictures from cached chunks fading in over those from 0.2 (where a chunk isn't in memory the
     * district picture shows, and the chunk is asked for); the density tint over the country view, fading out as the
     * districts come in.
     */
    private void groundNation(Gfx g, Camera cam) {
        float z = cam.zoom, worldPx = nat.px();
        framesDrawn++;
        boolean still = Math.abs(cam.cx - lastCx) * z < 1 && Math.abs(cam.cy - lastCy) * z < 1 && Math.abs(z - lastZ) < 0.0005f;
        stillT = still ? stillT + 0.016f : 0;
        lastCx = cam.cx;
        lastCy = cam.cy;
        lastZ = z;
        long budget = offline ? 2_000_000_000L : framesDrawn < 20 ? 40_000_000L : stillT > 0.25f ? 14_000_000L : paintBudgetNs;
        float ox = cam.toScreenX(0), oy = cam.toScreenY(0);
        float da = districtFade(z), sa = streetFade(z);
        float dpx = NationPainter.DISTRICT * Tile.SIZE;
        int dx0 = Math.max(0, (int) (cam.x0() / dpx)), dy0 = Math.max(0, (int) (cam.y0() / dpx));
        int dx1 = Math.min(np.dw - 1, (int) (cam.x1() / dpx)), dy1 = Math.min(np.dw - 1, (int) (cam.y1() / dpx));
        float pcPx = MapPainter.CHUNK * Tile.SIZE;
        int pn = nat.size / MapPainter.CHUNK;
        int px0 = Math.max(0, (int) (cam.x0() / pcPx)), py0 = Math.max(0, (int) (cam.y0() / pcPx));
        int px1 = Math.min(pn - 1, (int) (cam.x1() / pcPx)), py1 = Math.min(pn - 1, (int) (cam.y1() / pcPx));
        // a level fully covered by the one over it isn't drawn (scaling a big picture costs, on a desktop above all)
        boolean streetsCover = sa >= 1, districtsCover = da >= 1;
        int slvl = MapPainter.levelFor(z), dlvl = NationPainter.levelFor(z);
        for (int cy = py0; cy <= py1 && streetsCover; cy++)
            for (int cx = px0; cx <= px1 && streetsCover; cx++) {
                boolean any = false;
                for (int l = slvl; l >= 0 && !any; l--) any = map.has(cx, cy, l);
                streetsCover = any;
            }
        for (int dy = dy0; dy <= dy1 && districtsCover && !streetsCover; dy++)
            for (int dx = dx0; dx <= dx1 && districtsCover; dx++) {
                boolean any = false;
                for (int l = 0; l < NationPainter.DTPP.length && !any; l++) any = np.has(dx, dy, l);
                districtsCover = any;
            }
        if (!districtsCover && !streetsCover) g.image(np.countryImage, ox, oy, worldPx * z, worldPx * z);
        long p0 = np.paintNs + map.paintNs; // the budget is for painting
        if (da > 0 && !streetsCover) {
            int lvl = dlvl;
            float mx = (dx0 + dx1) / 2f, my = (dy0 + dy1) / 2f;
            int rings = Math.max(dx1 - dx0, dy1 - dy0);
            for (int ring = 0; ring <= rings; ring++)
                for (int dy = dy0; dy <= dy1; dy++)
                    for (int dx = dx0; dx <= dx1; dx++) {
                        if ((int) Math.max(Math.abs(dx - mx), Math.abs(dy - my)) != ring) continue;
                        boolean may = (np.paintNs + map.paintNs - p0) < budget;
                        GImage img = np.district(dx, dy, lvl, may);
                        if (img == null) {
                            // another level stands in (coarser first); else a coarse one is cheap enough to paint now
                            for (int l = lvl - 1; l >= 0 && img == null; l--) img = np.district(dx, dy, l, false);
                            for (int l = lvl + 1; l < NationPainter.DTPP.length && img == null; l++) img = np.district(dx, dy, l, false);
                            if (img == null && (np.paintNs + map.paintNs - p0) < budget + 4_000_000L) img = np.district(dx, dy, 0, true);
                        }
                        if (img == null) continue;
                        float sx = cam.toScreenX(dx * dpx), sy = cam.toScreenY(dy * dpx), side = dpx * z;
                        if (da >= 1) g.image(img, sx, sy, side + 0.75f, side + 0.75f);
                        else g.image(img, sx, sy, side, side, da);
                    }
        }
        // town zoom: a tile a pixel over the district pictures, nearest the middle first, till the streets cover
        float fa = clamp01((z / NationPainter.FINE_FROM - 1) / 0.25f);
        if (fa > 0 && !streetsCover) {
            float fpx = NationPainter.FINE * Tile.SIZE;
            int fn = nat.size / NationPainter.FINE;
            int fx0 = Math.max(0, (int) (cam.x0() / fpx)), fy0 = Math.max(0, (int) (cam.y0() / fpx));
            int fx1 = Math.min(fn - 1, (int) (cam.x1() / fpx)), fy1 = Math.min(fn - 1, (int) (cam.y1() / fpx));
            float mx = (fx0 + fx1) / 2f, my = (fy0 + fy1) / 2f;
            int rings = Math.max(fx1 - fx0, fy1 - fy0);
            for (int ring = 0; ring <= rings; ring++)
                for (int fy = fy0; fy <= fy1; fy++)
                    for (int fx = fx0; fx <= fx1; fx++) {
                        if ((int) Math.max(Math.abs(fx - mx), Math.abs(fy - my)) != ring) continue;
                        // under the streets that are already in, nothing to paint
                        if (sa >= 1 && streetsAt(fx, fy)) continue;
                        boolean may = (np.paintNs + map.paintNs - p0) < budget;
                        GImage img = np.fine(fx, fy, may);
                        if (img == null) continue;
                        float sx = cam.toScreenX(fx * fpx), sy = cam.toScreenY(fy * fpx), side = fpx * z;
                        if (fa >= 1) g.image(img, sx, sy, side + 0.75f, side + 0.75f);
                        else g.image(img, sx, sy, side, side, fa);
                    }
        }
        float chunkPx = Chunk.SIZE * Tile.SIZE;
        if (z >= NationPainter.Z_STREET * 0.8f) {
            // close to the streets: the chunks in view are made in the background, the nearest first
            int cx0 = Math.max(0, (int) (cam.x0() / chunkPx)), cy0 = Math.max(0, (int) (cam.y0() / chunkPx));
            int cx1 = Math.min(nat.sw - 1, (int) (cam.x1() / chunkPx)), cy1 = Math.min(nat.sw - 1, (int) (cam.y1() / chunkPx));
            int ccx = (int) (cam.cx / chunkPx), ccy = (int) (cam.cy / chunkPx);
            int rings = Math.max(Math.max(ccx - cx0, cx1 - ccx), Math.max(ccy - cy0, cy1 - ccy)) + (sa > 0 && stillT > 0.5f ? 1 : 0);
            for (int ring = rings; ring >= 0; ring--)
                for (int cy = ccy - ring; cy <= ccy + ring; cy++)
                    for (int cx = ccx - ring; cx <= ccx + ring; cx++) {
                        if (Math.max(Math.abs(cx - ccx), Math.abs(cy - ccy)) != ring) continue;
                        if (cx < 0 || cy < 0 || cx >= nat.sw || cy >= nat.sw) continue;
                        if (ring < rings - (sa > 0 && stillT > 0.5f ? 1 : 0) && (cx < cx0 || cx > cx1 || cy < cy0 || cy > cy1)) continue;
                        if (np.src.chunk(cx, cy) == null) np.src.want(cx, cy);
                    }
        }
        if (sa > 0) {
            int lvl = slvl;
            int cx0 = px0, cy0 = py0, cx1 = px1, cy1 = py1;
            float mx = (cx0 + cx1) / 2f, my = (cy0 + cy1) / 2f;
            int rings = Math.max(cx1 - cx0, cy1 - cy0);
            for (int ring = 0; ring <= rings; ring++)
                for (int cy = cy0; cy <= cy1; cy++)
                    for (int cx = cx0; cx <= cx1; cx++) {
                        if ((int) Math.max(Math.abs(cx - mx), Math.abs(cy - my)) != ring) continue;
                        boolean may = (np.paintNs + map.paintNs - p0) < budget;
                        GImage img = map.chunk(cx, cy, lvl, may);
                        if (img == null) {
                            for (int l = lvl - 1; l >= 0 && img == null; l--) img = map.chunk(cx, cy, l, false);
                            if ((img == null || !map.has(cx, cy, Math.min(1, lvl))) && lvl >= 1 && (np.paintNs + map.paintNs - p0) < budget + 4_000_000L)
                                img = map.chunk(cx, cy, 1, true);
                            if (img == null && (np.paintNs + map.paintNs - p0) < budget + 4_000_000L) img = map.chunk(cx, cy, 0, true);
                        }
                        if (img == null) continue;
                        float sx = cam.toScreenX(cx * pcPx), sy = cam.toScreenY(cy * pcPx), side = pcPx * z;
                        if (sa >= 1) g.image(img, sx, sy, side + 0.75f, side + 0.75f);
                        else g.image(img, sx, sy, side, side, sa);
                    }
        }
        // (the towns' density is baked into the country picture now: no tint over it)
    }

    /**
     * Rivers and the roads between places as lines while the country picture shows (they fade as the district
     * pictures, which paint them, come in); railways and highways as smooth lines until the streets are close.
     */
    private void nationLines(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        float z = cam.zoom;
        float fade = 1 - districtFade(z);
        if (fade > 0) {
            // rivers taper from the spring to the mouth, a pale bank under the water from the region view
            boolean frozen = nat.biome == Data.B_FROZEN;
            int core = frozen ? 0xFFB8CCD8 : NationPainter.RIVER, bank = frozen ? 0xFFDCE6EC : MapPainter.waterColorAt(1.2f);
            for (int pass = z >= 0.004f ? 0 : 1; pass < 2; pass++) {
                g.color(MapPainter.alpha(pass == 0 ? bank : core, fade * (pass == 0 ? 0.55f : 1)));
                for (int r = 0; r < nat.rivers.size(); r++) {
                    float[] p = nat.rivers.get(r);
                    float full = nat.riverWidth.get(r) * 16 * z, last = p.length / 2 - 1f;
                    // (points every 8 tiles are under a pixel apart from far: joined into strokes of 3 dp or more)
                    float minL = 3 * dp / z / 16, minL2 = minL * minL;
                    for (int i = 0; i + 3 < p.length; ) {
                        int j = i + 2;
                        while (j + 2 < p.length && (p[j] - p[i]) * (p[j] - p[i]) + (p[j + 1] - p[i + 1]) * (p[j + 1] - p[i + 1]) < minL2) j += 2;
                        float ax = p[i] * 16, ay = p[i + 1] * 16, bx = p[j] * 16, by = p[j + 1] * 16;
                        int at = i;
                        i = j;
                        if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                        float u = (at / 2) / last, taper = 0.3f + 0.7f * (float) Math.sqrt(u);
                        float lw = Math.max((0.5f + 0.9f * taper) * dp, full * taper);
                        g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), pass == 0 ? lw + 1.6f * dp : lw);
                    }
                }
            }
            // the roads between places: hidden from the whole country, then thin pale lines with a dark edge
            float ra = fade * clamp01((z - 0.0026f) / 0.0022f);
            if (ra > 0) {
                RoadGraph rg = nat.roads;
                for (int pass = 0; pass < 2; pass++) {
                    g.color(MapPainter.alpha(pass == 0 ? 0xFF3A3630 : 0xFFE6DCC6, ra * (pass == 0 ? 0.55f : 0.9f)));
                    for (int e : np.countryRoads) {
                        float ax = rg.nx[rg.ea[e]], ay = rg.ny[rg.ea[e]], bx = rg.nx[rg.eb[e]], by = rg.ny[rg.eb[e]];
                        if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                        float lw = Math.max(0.75f * dp, rg.ehalf[e] * 2 * z);
                        g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), pass == 0 ? lw + 1.1f * dp : lw);
                    }
                }
            }
        }
        ferryLines(g, cam, x0, y0, x1, y1);
        powerLines(g, cam, x0, y0, x1, y1, false);
        if (z >= 0.45f) return;
        RoadGraph rail = nat.rails;
        if (rail.edgeCount > 0) {
            // a dark line, and from the region view its ties: short strokes across it every few dp
            float lw = Math.max(0.9f * dp, 24 * z);
            g.color(0xB0201C18);
            for (int e = 0; e < rail.edgeCount; e++) {
                if (!rail.ealive[e]) continue;
                float ax = rail.nx[rail.ea[e]], ay = rail.ny[rail.ea[e]], bx = rail.nx[rail.eb[e]], by = rail.ny[rail.eb[e]];
                if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), lw + dp * clamp01((z - 0.035f) / 0.02f));
            }
            float tieA = clamp01((z - 0.005f) / 0.004f) * (1 - clamp01((z - 0.05f) / 0.03f));
            if (tieA > 0) {
                float gap = 9 * dp, half = 1.9f * dp;
                g.color(MapPainter.alpha(0xFF201C18, tieA * 0.5f));
                int tn = 0;
                for (int e = 0; e < rail.edgeCount; e++) {
                    if (!rail.ealive[e]) continue;
                    float ax = rail.nx[rail.ea[e]], ay = rail.ny[rail.ea[e]], bx = rail.nx[rail.eb[e]], by = rail.ny[rail.eb[e]];
                    if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                    float sax = cam.toScreenX(ax), say = cam.toScreenY(ay), sbx = cam.toScreenX(bx), sby = cam.toScreenY(by);
                    float dx = sbx - sax, dy = sby - say, len = (float) Math.sqrt(dx * dx + dy * dy);
                    if (len < 1) continue;
                    float nx = -dy / len * half, ny = dx / len * half;
                    // ties at even steps along the world's line (so they don't crawl as the view moves)
                    float step = gap / len, start = (float) (((-(ax + ay) * z / gap) % 1 + 1) % 1) * step;
                    for (float t = start; t < 1; t += step) {
                        float px = sax + dx * t, py = say + dy * t;
                        if (px < -8 || py < -8 || px > cam.sw + 8 || py > cam.sh + 8) continue;
                        if (tn * 4 + 4 > tieXY.length) {
                            g.lines(tieXY, tn, Math.max(1, 0.75f * dp));
                            tn = 0;
                        }
                        tieXY[tn * 4] = px - nx;
                        tieXY[tn * 4 + 1] = py - ny;
                        tieXY[tn * 4 + 2] = px + nx;
                        tieXY[tn * 4 + 3] = py + ny;
                        tn++;
                    }
                }
                if (tn > 0) g.lines(tieXY, tn, Math.max(1, 0.75f * dp));
            }
            if (z >= 0.035f) {
                g.color(MapPainter.alpha(0xFF6A6258, clamp01((z - 0.035f) / 0.02f)));
                for (int e = 0; e < rail.edgeCount; e++) {
                    if (!rail.ealive[e]) continue;
                    float ax = rail.nx[rail.ea[e]], ay = rail.ny[rail.ea[e]], bx = rail.nx[rail.eb[e]], by = rail.ny[rail.eb[e]];
                    if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                    g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), lw * 0.5f);
                }
            }
        }
        RoadGraph rg = nat.roads;
        interchanges(g, cam, x0, y0, x1, y1);
        // highways: bold, with a dark casing; a warm map yellow from far out turning to asphalt as the streets near
        int hwFill = MapPainter.mix(0xFFF0C660, MapPainter.GROUND[Tile.HIGHWAY], clamp01((z - 0.012f) / 0.04f));
        for (int pass = 0; pass < 2; pass++) {
            g.color(pass == 0 ? 0xFF2A2420 : hwFill);
            for (int e : np.highways) {
                if (!rg.ealive[e]) continue;
                float ax = rg.nx[rg.ea[e]], ay = rg.ny[rg.ea[e]], bx = rg.nx[rg.eb[e]], by = rg.ny[rg.eb[e]];
                if (Math.max(ax, bx) < x0 || Math.min(ax, bx) > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                float lw = Math.max(1.7f * dp, rg.ehalf[e] * 2 * z);
                g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(bx), cam.toScreenY(by), pass == 0 ? lw + 1.4f * dp : lw);
            }
        }
    }

    private float[] tieXY = new float[1024];

    /**
     * The ferries: each crossing a dashed line over the water (red while tied up), and the ferry itself on it, a
     * white hull with its wake, heading for the far side (from the game's timetable; on a map alone, the clock).
     */
    private void ferryLines(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        if (nat.ferries.isEmpty()) return;
        // (in a game the vessels themselves are drawn by the Ferries module, over everything else)
        if (w != null && w.ferries != null) BoatPainter.routes(g, cam, this, nat, w.ferries, x0, y0, x1, y1);
        else BoatPainter.ghosts(g, cam, this, nat, time, x0, y0, x1, y1);
    }

    /**
     * The transmission lines from the power stations to the towns they feed: from the region view a thin grey line,
     * at street zoom the pylons (a lattice tower every 300 m) with the wires sagging between; a line that's down is
     * dashed red. On the utilities layer every line is drawn bold in its grid's colour, green while it carries power,
     * red where it's cut or its station is lost, so it shows which towns each station feeds.
     */
    private void powerLines(Gfx g, Camera cam, float x0, float y0, float x1, float y1, boolean layer) {
        java.util.List<Nation.PowerLine> pl = nat.powerLines;
        if (pl.isEmpty()) return;
        float z = cam.zoom;
        if (!layer && z < 0.004f) return;
        boolean pylons = !layer && z >= 0.12f;
        for (int i = 0; i < pl.size(); i++) {
            Nation.PowerLine l = pl.get(i);
            float[] p = l.pts;
            float mnx = Float.MAX_VALUE, mny = Float.MAX_VALUE, mxx = -Float.MAX_VALUE, mxy = -Float.MAX_VALUE;
            for (int k = 0; k < p.length; k += 2) {
                mnx = Math.min(mnx, p[k]);
                mxx = Math.max(mxx, p[k]);
                mny = Math.min(mny, p[k + 1]);
                mxy = Math.max(mxy, p[k + 1]);
            }
            if (mxx < x0 || mnx > x1 || mxy < y0 || mny > y1) continue;
            boolean cut = w != null && i < w.infra.lineCut.length && w.infra.lineCut[i];
            boolean on = !cut && (w == null || l.grid < 0 || l.grid >= w.strat.gridOn.length || w.strat.gridOn[l.grid]) && (w == null || l.from < 0 || w.infra.fed(l.from));
            int col;
            float lw;
            if (layer) {
                col = on ? 0xF040C050 : 0xF0E04030;
                lw = Math.max(2.2f * dp, 6 * z);
            } else {
                col = cut ? 0xD0D04030 : 0xC0B4A0D8; // a pale violet, apart from the roads' greys
                lw = Math.max(1f * dp, 2.5f * z);
            }
            if (layer) { // a dark edge under the whole line first, so the spans join up
                g.color(0xA0000000);
                for (int k = 0; k + 3 < p.length; k += 2)
                    g.line(cam.toScreenX(p[k]), cam.toScreenY(p[k + 1]), cam.toScreenX(p[k + 2]), cam.toScreenY(p[k + 3]), lw + 2 * dp);
            }
            for (int k = 0; k + 3 < p.length; k += 2) {
                float ax = cam.toScreenX(p[k]), ay = cam.toScreenY(p[k + 1]), bx = cam.toScreenX(p[k + 2]), by = cam.toScreenY(p[k + 3]);
                boolean sea = l.wet[k / 2] != 0 && l.wet[k / 2 + 1] != 0;
                g.color(col);
                if (cut || sea) { // dashed: down, or a cable under the water
                    float len = (float) Math.hypot(bx - ax, by - ay), d = Math.max(4 * dp, lw * 3);
                    for (float t = 0; t < len; t += d * 2) {
                        float u0 = t / len, u1 = Math.min(1, (t + d) / len);
                        g.line(ax + (bx - ax) * u0, ay + (by - ay) * u0, ax + (bx - ax) * u1, ay + (by - ay) * u1, lw);
                    }
                    continue;
                }
                if (!pylons) {
                    g.line(ax, ay, bx, by, lw);
                    if (!layer && z >= 0.02f) g.fillCircle(ax, ay, lw * 1.3f); // the pylons as dots
                    continue;
                }
                // three wires, each sagging a little between the pylons
                float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy);
                if (len < 1) continue;
                float nx = -dy / len, ny = dx / len, sp = Math.max(1.5f * dp, 22 * z);
                g.color(0x60000000);
                g.line(ax + 10 * z, ay + 14 * z, bx + 10 * z, by + 14 * z, Math.max(1, 1.2f * z));
                g.color(0xD0404448);
                for (int wv = -1; wv <= 1; wv++) {
                    float ox = nx * sp * wv, oy = ny * sp * wv, sag = Math.max(1, 12 * z);
                    float mx = (ax + bx) / 2 + ox, my = (ay + by) / 2 + oy + sag;
                    g.line(ax + ox, ay + oy, mx, my, Math.max(1, 1.1f * z));
                    g.line(mx, my, bx + ox, by + oy, Math.max(1, 1.1f * z));
                }
            }
            if (pylons)
                for (int k = 0; k < p.length; k += 2) {
                    if (l.wet[k / 2] != 0) continue;
                    float sx = cam.toScreenX(p[k]), sy = cam.toScreenY(p[k + 1]);
                    if (sx < -20 || sy < -20 || sx > cam.sw + 20 || sy > cam.sh + 20) continue;
                    float r = Math.max(2.5f * dp, 40 * z);
                    // a lattice tower from above: its square footing, the cross bracing, the arms across the line
                    g.color(0x50000000);
                    g.fillRect(sx - r * 0.5f + r * 0.4f, sy - r * 0.5f + r * 0.6f, r, r);
                    g.color(0xFF5A5E62);
                    g.strokeRect(sx - r * 0.5f, sy - r * 0.5f, r, r, Math.max(1, r * 0.12f));
                    g.line(sx - r * 0.5f, sy - r * 0.5f, sx + r * 0.5f, sy + r * 0.5f, Math.max(1, r * 0.08f));
                    g.line(sx + r * 0.5f, sy - r * 0.5f, sx - r * 0.5f, sy + r * 0.5f, Math.max(1, r * 0.08f));
                    int k2 = Math.min(p.length - 2, k + 2), k1 = Math.max(0, k - 2);
                    float dx = p[k2] - p[k1], dy = p[k2 + 1] - p[k1 + 1], len = (float) Math.hypot(dx, dy);
                    if (len > 1) {
                        float ax2 = -dy / len, ay2 = dx / len, arm = Math.max(1.5f * dp, 26 * z);
                        g.color(0xFF6A6E72);
                        g.line(sx - ax2 * arm * 1.3f, sy - ay2 * arm * 1.3f, sx + ax2 * arm * 1.3f, sy + ay2 * arm * 1.3f, Math.max(1, r * 0.14f));
                    }
                }
        }
        if (layer) // the stations, ringed in their state's colour
            for (Region.Facility f : nat.facilities) {
                if (f.kind != Region.F_POWER) continue;
                float sx = cam.toScreenX(f.x), sy = cam.toScreenY(f.y);
                if (sx < -30 || sy < -30 || sx > cam.sw + 30 || sy > cam.sh + 30) continue;
                boolean on = w == null || f.grid < 0 || f.grid >= w.strat.gridOn.length || w.strat.gridOn[f.grid];
                g.color(on ? 0xFF40C050 : 0xFFE04030);
                g.strokeCircle(sx, sy, 12 * dp, 2.5f * dp);
            }
    }

    private int[] natStamp;
    private int natStampN;
    /** Interchanges: {x, y, highway dir x, dir y} where a highway meets a city street (national maps), worked out once. */
    private float[][] ichg;

    /**
     * Where a highway meets the streets of a city it passes over them: a cloverleaf of ramps in the four corners
     * and the carriageway's shadow on the road below, drawn with the highways (vectors, below street zoom).
     */
    private void interchanges(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        RoadGraph rg = nat.roads;
        if (ichg == null) {
            java.util.List<float[]> l = new java.util.ArrayList<float[]>();
            java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>();
            for (int e : np.highways)
                for (int end = 0; end < 2; end++) {
                    int n = end == 0 ? rg.ea[e] : rg.eb[e];
                    if (!seen.add(n)) continue;
                    int st = nat.secSettlement[nat.sector((int) (rg.nx[n] / 16), (int) (rg.ny[n] / 16))];
                    if (st < 0 || nat.settlements.get(st).kind != Region.S_CITY) continue;
                    boolean street = false;
                    for (int k = rg.adjStart[n]; k < rg.adjStart[n + 1]; k++) if (rg.ekind[rg.adjEdge[k]] != RoadGraph.HIGHWAY) street = true;
                    if (!street) continue;
                    // only where an avenue or arterial crosses (not every street the lattice runs up to it)
                    boolean avenue = false;
                    for (int k = rg.adjStart[n]; k < rg.adjStart[n + 1]; k++) if (rg.ekind[rg.adjEdge[k]] == RoadGraph.AVENUE) avenue = true;
                    if (!avenue) continue;
                    float dx = rg.nx[rg.eb[e]] - rg.nx[rg.ea[e]], dy = rg.ny[rg.eb[e]] - rg.ny[rg.ea[e]], d = (float) Math.sqrt(dx * dx + dy * dy) + 1e-3f;
                    // not two within a kilometre: one interchange each
                    boolean near = false;
                    for (float[] q : l) if (Math.abs(q[0] - rg.nx[n]) + Math.abs(q[1] - rg.ny[n]) < 4000) near = true;
                    if (!near) l.add(new float[]{rg.nx[n], rg.ny[n], dx / d, dy / d});
                }
            ichg = l.toArray(new float[0][]);
        }
        float z = cam.zoom;
        if (z < 0.004f) return;
        float r = 220; // a ramp's radius, px (75 m)
        float lw = Math.max(1.1f * dp, 22 * z);
        for (int pass = 0; pass < 2; pass++) {
            g.color(pass == 0 ? 0xFF2A2C30 : MapPainter.GROUND[Tile.HIGHWAY]);
            for (float[] q : ichg) {
                if (q[0] + 3 * r < x0 || q[0] - 3 * r > x1 || q[1] + 3 * r < y0 || q[1] - 3 * r > y1) continue;
                float hx = q[2], hy = q[3], px = -hy, py = hx;
                // a diamond: on each side a slip road leaves the carriageway, meets the street below, and rejoins
                for (int side = -1; side <= 1; side += 2) {
                    float off = 60 * side, wx = q[0] + px * r * side, wy = q[1] + py * r * side;
                    float ax = q[0] - hx * r * 2.6f + px * off, ay = q[1] - hy * r * 2.6f + py * off;
                    float bx = q[0] + hx * r * 2.6f + px * off, by = q[1] + hy * r * 2.6f + py * off;
                    float mx0 = q[0] - hx * r * 0.9f + px * r * 0.8f * side, my0 = q[1] - hy * r * 0.9f + py * r * 0.8f * side;
                    float mx1 = q[0] + hx * r * 0.9f + px * r * 0.8f * side, my1 = q[1] + hy * r * 0.9f + py * r * 0.8f * side;
                    float lww = pass == 0 ? lw + 1.2f * dp : lw;
                    g.line(cam.toScreenX(ax), cam.toScreenY(ay), cam.toScreenX(mx0), cam.toScreenY(my0), lww);
                    g.line(cam.toScreenX(mx0), cam.toScreenY(my0), cam.toScreenX(wx), cam.toScreenY(wy), lww);
                    g.line(cam.toScreenX(wx), cam.toScreenY(wy), cam.toScreenX(mx1), cam.toScreenY(my1), lww);
                    g.line(cam.toScreenX(mx1), cam.toScreenY(my1), cam.toScreenX(bx), cam.toScreenY(by), lww);
                }
                if (pass == 0) {
                    // the carriageway's shadow where it passes over the street
                    g.color(0x50000000);
                    float sx = cam.toScreenX(q[0] - hx * r * 1.6f) + 3 * dp, sy = cam.toScreenY(q[1] - hy * r * 1.6f) + 4 * dp;
                    float ex = cam.toScreenX(q[0] + hx * r * 1.6f) + 3 * dp, ey = cam.toScreenY(q[1] + hy * r * 1.6f) + 4 * dp;
                    g.line(sx, sy, ex, ey, Math.max(2 * dp, 90 * z));
                    g.color(0xFF2A2C30);
                }
            }
        }
    }

    /** The buildings of the cached chunks near the view (and the national buildings in them) into the drawn arrays. */
    private int nationBuildings(float x0, float y0, float x1, float y1) {
        int tx0 = Math.max(0, (int) (x0 / 16) - 40), ty0 = Math.max(0, (int) (y0 / 16) - 40);
        int tx1 = Math.min(nat.size - 1, (int) (x1 / 16) + 4), ty1 = Math.min(nat.size - 1, (int) (y1 / 16) + 4);
        if (natStamp == null || natStamp.length < nat.bCount) natStamp = new int[Math.max(1, nat.bCount)];
        natStampN++;
        long[] nb = ChunkGen.index(nat).nats;
        int n = 0;
        for (int cy = ty0 >> 6; cy <= ty1 >> 6; cy++)
            for (int cx = tx0 >> 6; cx <= tx1 >> 6; cx++) {
                Chunk c = np.src.chunk(cx, cy);
                if (c == null) continue;
                int X0 = cx * Chunk.SIZE, Y0 = cy * Chunk.SIZE;
                growDrawn(n + c.bCount);
                for (int i = 0; i < c.bCount; i++) {
                    int bx = X0 + c.bx[i], by = Y0 + c.by[i], bw = c.bw[i], bh = c.bh[i];
                    if (c.bfloors[i] <= 0 || bx > tx1 || by > ty1 || bx + bw < tx0 + 36 || by + bh < ty0 + 36) continue;
                    dbx[n] = bx;
                    dby[n] = by;
                    dbw[n] = bw;
                    dbh[n] = bh;
                    dbf[n] = c.bfloors[i];
                    dbr[n] = c.broof[i];
                    dbk[n] = c.bkind[i];
                    dbid[n] = c.id(i);
                    n++;
                }
                // the national buildings standing in it (facilities and sites), once each
                long key = (long) c.index << 32;
                int lo = 0, hi = nb.length;
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    if (nb[mid] < key) lo = mid + 1;
                    else hi = mid;
                }
                for (int p = lo; p < nb.length && (int) (nb[p] >>> 32) == c.index; p++) {
                    int b = (int) nb[p];
                    if (natStamp[b] == natStampN) continue;
                    natStamp[b] = natStampN;
                    int bx = nat.bx[b], by = nat.by[b], bw = nat.bw[b], bh = nat.bh[b];
                    byte[] nbf = w != null ? w.r.bfloors : nat.bfloors; // (a world's own: the ones brought down)
                    if (nbf[b] <= 0 || bx > tx1 || by > ty1 || bx + bw < tx0 + 36 || by + bh < ty0 + 36) continue;
                    growDrawn(n + 1);
                    dbx[n] = bx;
                    dby[n] = by;
                    dbw[n] = bw;
                    dbh[n] = bh;
                    dbf[n] = nbf[b];
                    dbr[n] = nat.broof[b];
                    dbk[n] = nat.bkind[b];
                    dbid[n] = b;
                    n++;
                }
            }
        return n;
    }

    /**
     * A real-scale map's names and symbols through the same collision pass as today's maps: the capital and cities
     * from the whole country, the bigger towns and the sites (bases, prisons, airfields) from the country view, all
     * towns a little closer, villages from the district view; facilities by importance as the zoom grows.
     */
    /** The size of a place's name at a zoom (dp; 0: not named), by its kind and how many live there. */
    private float nameSize(Region.Settlement s, float z, boolean game) {
        boolean city = s.kind == Region.S_CITY, town = s.kind == Region.S_TOWN, village = s.kind == Region.S_VILLAGE;
        float pop = (float) Math.log10(Math.max(1000, s.residents) / 5000f);
        if (city) return z >= 0.5f ? 0 : nat == null ? (s.capital ? 16 : 14.5f) : Math.min(17.5f, 12.5f + 1.9f * pop) + (s.capital ? 1 : 0);
        if (game) {
            int rank = town || s.kind == Region.S_BASE || s.kind == Region.S_PRISON ? 2 : 3;
            if (rank == 2) return z < 0.4f && (z > 0.03f || nat != null && town && (z > 0.0045f || s.residents >= 15000)) ? nat == null ? 12 : Math.max(10.5f, Math.min(13, 10.5f + 1.6f * pop)) : 0;
            return z < 0.4f && (z > 0.07f || nat != null && village && z > 0.022f) ? 10.5f : 0;
        }
        if (s.kind == Region.S_HOLDOUT || s.kind == Region.S_CAMP) return 0;
        if (town) return z < 0.4f && (z > 0.0045f || s.residents >= 15000) ? Math.max(10.5f, Math.min(13, 10.5f + 1.6f * pop)) : 0;
        if (village) return z < 0.4f && z > 0.022f ? 10 : 0;
        return z < 0.4f && z > 0.0035f ? 11 : 0;
    }

    private int nameRank(Region.Settlement s) {
        if (s.capital) return 0;
        if (s.kind == Region.S_CITY) return 1;
        if (w != null) return s.kind == Region.S_TOWN || s.kind == Region.S_BASE || s.kind == Region.S_PRISON ? 2 : 3;
        return s.kind == Region.S_VILLAGE || s.kind == Region.S_HOLDOUT || s.kind == Region.S_CAMP ? 3 : 2;
    }

    /** A place's mark seen from far: its radius (px; 0 none), by its kind and how many live there. */
    private float markRadius(Region.Settlement s) {
        if (s.kind == Region.S_CITY) return Math.min(7.5f, 2.8f + (float) Math.sqrt(s.residents) / 300f) * dp;
        if (s.kind == Region.S_TOWN) return (s.residents >= 15000 ? 2.4f : 2f) * dp;
        if (s.kind == Region.S_VILLAGE) return 1.6f * dp;
        return 0;
    }

    /**
     * Place names (and, from far out, the places' marks): a city a ringed dot sized by how many live there (the
     * capital a dot in a ring), a town a small dot, a village a cluster of three; the name, sized by population,
     * beside its mark (above, then right, left or below, wherever it finds room), never over a mark. As the zoom
     * nears the streets the marks shrink away and the names settle onto the places, so nothing pops.
     */
    private void townNames(Gfx g, Camera cam, java.util.List<Region.Settlement> list, boolean game) {
        float z = cam.zoom;
        float ma = 1 - clamp01((z - 0.022f) / 0.028f); // the marks fade (and shrink) out by 0.05
        boolean farMarks = nat != null && ma > 0;
        if (farMarks) {
            // the marks first, each claiming its place, so no name lands on one
            for (int pass = 0; pass < 4; pass++)
                for (Region.Settlement s : list) {
                    if (nameRank(s) != pass) continue;
                    float r = markRadius(s);
                    if (r <= 0) continue;
                    boolean village = s.kind == Region.S_VILLAGE, town = s.kind == Region.S_TOWN;
                    if (village && z < 0.009f || town && z < 0.0034f && s.residents < 15000) continue;
                    float sx = cam.toScreenX(s.cx * 16f), sy = cam.toScreenY(s.cy * 16f);
                    if (sx < -10 * dp || sy < -10 * dp || sx > cam.sw + 10 * dp || sy > cam.sh + 10 * dp) continue;
                    r *= 0.6f + 0.4f * ma;
                    boolean hit = game && w.stats.zBySettlement[s.id] > 0;
                    int ring = MapPainter.alpha(hit ? 0xFF8A1010 : 0xFF1C1A18, ma), fill = MapPainter.alpha(hit ? 0xFFFFB0A0 : 0xFFFFFCF4, ma);
                    if (village) {
                        float o = r * 1.05f;
                        for (int k = 0; k < 3; k++) {
                            float px = sx + (k == 0 ? -o : k == 1 ? o : 0), py = sy + (k == 2 ? -o * 0.9f : o * 0.6f);
                            g.color(ring);
                            g.fillCircle(px, py, r * 0.75f + 0.6f * dp);
                            g.color(fill);
                            g.fillCircle(px, py, r * 0.75f);
                        }
                        claim(sx - 2 * r, sy - 2 * r, sx + 2 * r, sy + 2 * r);
                        continue;
                    }
                    g.color(ring);
                    g.fillCircle(sx, sy, r + 1.1f * dp);
                    g.color(fill);
                    g.fillCircle(sx, sy, r);
                    if (s.capital) {
                        g.color(ring);
                        g.fillCircle(sx, sy, r * 0.42f);
                    }
                    claim(sx - r - dp, sy - r - dp, sx + r + dp, sy + r + dp);
                }
        }
        for (int pass = 0; pass < 4; pass++)
            for (Region.Settlement s : list) {
                if (nameRank(s) != pass) continue;
                float size = nameSize(s, z, game);
                if (size == 0) continue;
                float sx = cam.toScreenX(s.cx * 16f), sy = cam.toScreenY(s.cy * 16f);
                if (sx < -150 * dp || sy < -40 * dp || sx > cam.sw + 150 * dp || sy > cam.sh + 40 * dp) continue;
                boolean city = s.kind == Region.S_CITY, town = s.kind == Region.S_TOWN;
                String label = s.capital ? "★ " + s.name : s.name;
                boolean twoWant = (city || town) && z < 0.2f && (city || z > (nat != null ? 0.009f : 0.045f));
                float tw = g.textWidth(label, size * dp, true);
                float sub = (size * 0.4f + 11) * dp, ascent = size * dp * 0.95f, descent = 3 * dp;
                float r = farMarks ? markRadius(s) * (0.6f + 0.4f * ma) * ma : 0;
                boolean ok = false, two = twoWant;
                int align = Gfx.ALIGN_CENTER;
                float ax = sx, base = sy;
                // where it may sit: above the mark, then right, left, below (from far); on the place, else just above
                // or below it (close); each with its second line, then without
                int around = r > 0 ? 4 : 0, tries = around + (nameRank(s) <= 1 ? 5 : 1);
                for (int k = 0; k < tries * 2 && !ok; k++) {
                    two = twoWant && k % 2 == 0;
                    if (!twoWant && k % 2 == 1) continue;
                    int c = k / 2;
                    float h = ascent + (two ? sub : 0) + descent, x0, y0;
                    if (c < around) {
                        float gap = r + 2.5f * dp;
                        if (c == 0) {
                            align = Gfx.ALIGN_CENTER;
                            x0 = sx - tw / 2;
                            y0 = sy - gap - h;
                        } else if (c == 1) {
                            align = Gfx.ALIGN_LEFT;
                            x0 = sx + gap + dp;
                            y0 = sy - ascent * 0.55f;
                        } else if (c == 2) {
                            align = Gfx.ALIGN_RIGHT;
                            x0 = sx - gap - dp - tw;
                            y0 = sy - ascent * 0.55f;
                        } else {
                            align = Gfx.ALIGN_CENTER;
                            x0 = sx - tw / 2;
                            y0 = sy + gap;
                        }
                        ax = align == Gfx.ALIGN_LEFT ? x0 : align == Gfx.ALIGN_RIGHT ? x0 + tw : sx;
                    } else {
                        align = Gfx.ALIGN_CENTER;
                        int cc = c - around;
                        // (on a national map, just past the marks, the name eases down from where it sat over its mark)
                        float lift = nat != null && cc == 0 ? (1 - clamp01((z - 0.05f) / 0.04f)) * (2.5f * dp + (two ? sub : 0) + descent) : 0;
                        float by = sy - lift + (cc == 0 ? 0 : (cc % 2 == 1 ? -1 : 1) * ((cc + 1) / 2) * (size + 18) * dp);
                        x0 = sx - tw / 2;
                        y0 = by - size * dp;
                        h = size * dp + (two ? (size * 0.4f + 14) * dp : 3 * dp);
                        ax = sx;
                    }
                    if (place(x0 - 2 * dp, y0, x0 + tw + 2 * dp, y0 + h)) {
                        ok = true;
                        base = c < around ? y0 + ascent : y0 + size * dp;
                    }
                }
                if (!ok) continue;
                labelAlways(g, label, ax, base, size, city ? 0xFFFFFFFF : game || town ? 0xFFE8E8E8 : 0xFFFFD8B0, align, true);
                if (!two) continue;
                float sy2 = base + sub;
                if (!game) {
                    labelAlways(g, people(s.residents), ax, sy2, 10, 0xFFE0E0E0, align, false);
                    continue;
                }
                // a second line: how many live there, and how many of the dead
                int zz = w.stats.zBySettlement[s.id];
                String pl = people(w.stats.popBySettlement[s.id]);
                if (w.gov.evacuating(s.id)) labelAlways(g, pl + "  evacuating", ax, sy2, 10, 0xFFA0C8FF, align, false);
                else if (zz > 0) {
                    float t1 = g.textWidth(pl + "  ", 10 * dp, false), t2 = g.textWidth(people(zz) + " zombies", 10 * dp, true);
                    float left = align == Gfx.ALIGN_CENTER ? ax - (t1 + t2) / 2 : align == Gfx.ALIGN_LEFT ? ax : ax - t1 - t2;
                    labelAlways(g, pl, left, sy2, 10, 0xFFE0E0E0, Gfx.ALIGN_LEFT, false);
                    labelAlways(g, people(zz) + " zombies", left + t1, sy2, 10, 0xFFFF7A70, Gfx.ALIGN_LEFT, true);
                } else labelAlways(g, pl, ax, sy2, 10, 0xFFE0E0E0, align, false);
            }
    }

    private void nationLabels(Gfx g, Camera cam) {
        float z = cam.zoom;
        if (names) townNames(g, cam, nat.settlements, false);
        landmarkLabels(g, cam);
        if (z >= 1.2f) return;
        for (Region.Facility f : nat.facilities) {
            int k = f.kind;
            if (k == Region.F_HELIPAD || k == Region.F_PARK) continue;
            boolean major = k == Region.F_POWER || k == Region.F_BASE || k == Region.F_PRISON || k == Region.F_AIRBASE || k == Region.F_PORT || k == Region.F_AIRPORT;
            boolean emergency = k == Region.F_POLICE || k == Region.F_HOSPITAL;
            if (z < 0.025f && !major) continue;
            if (z < 0.045f && !major && !emergency) continue;
            if (z < 0.06f && (k == Region.F_FIRE || k == Region.F_FUEL || k == Region.F_WATER || k == Region.F_PHONE || k == Region.F_FOODW
                    || k == Region.F_DEPOT || k == Region.F_LAB)) continue;
            float sx = cam.toScreenX(f.x), sy = cam.toScreenY(f.y);
            if (sx < -30 * dp || sy < -30 * dp || sx > cam.sw + 30 * dp || sy > cam.sh + 30 * dp) continue;
            float s = (z < 0.03f ? 6.5f : z < 0.12f ? 7.5f : 9.5f) * dp;
            if (!place(sx - s - dp, sy - s - dp, sx + s + dp, sy + s + dp)) continue;
            facilityIcon(g, k, sx, sy, true, s);
            if (z > 0.35f && names && f.name != null) {
                float tw = g.textWidth(f.name, 10.5f * dp, false), ly = sy + s + 12 * dp;
                if (place(sx - tw / 2, ly - 10 * dp, sx + tw / 2, ly + 3 * dp)) labelAlways(g, f.name, sx, ly, 10.5f, 0xFFFFFFFF, Gfx.ALIGN_CENTER, false);
            }
        }
    }

    /**
     * The landmarks: a gold badge and the name (the capital's from the country view, every city's from the region
     * view), the badge alone once the buildings stand up; the famous bridge's towers and cables over its span.
     */
    private void landmarkLabels(Gfx g, Camera cam) {
        float z = cam.zoom;
        for (Nation.Landmark l : nat.landmarks) {
            if (l.edge >= 0 && z > 0.02f) bridgeTowers(g, cam, l);
            boolean cap = l.settlement >= 0 && nat.settlements.get(l.settlement).capital;
            if (z < (cap ? 0.004f : 0.009f) || z > 1.6f) continue;
            float sx = cam.toScreenX(l.x), sy = cam.toScreenY(l.y);
            if (sx < -60 * dp || sy < -30 * dp || sx > cam.sw + 60 * dp || sy > cam.sh + 30 * dp) continue;
            float r = (z < 0.03f ? 6.5f : 8.5f) * dp;
            if (!place(sx - r - dp, sy - r - dp, sx + r + dp, sy + r + dp)) continue;
            g.color(0xE0000000);
            g.fillCircle(sx, sy, r + 1.5f * dp);
            g.color(0xFFD8A830);
            g.fillCircle(sx, sy, r);
            g.color(0xFF3A2A08);
            landmarkGlyph(g, l.id, sx, sy, r);
            if (!names || z > 0.6f) continue;
            float size = cap ? 11.5f : 10.5f, tw = g.textWidth(l.name, size * dp, true), ly = sy + r + (size + 2) * dp;
            if (place(sx - tw / 2, ly - size * dp, sx + tw / 2, ly + 3 * dp)) labelAlways(g, l.name, sx, ly, size, 0xFFFFE4A0, Gfx.ALIGN_CENTER, true);
        }
    }

    /** A small picture of each kind of landmark on its badge. */
    private void landmarkGlyph(Gfx g, String id, float x, float y, float r) {
        float lw = Math.max(1, r * 0.16f);
        switch (id) {
            case "stadium":
                g.strokeCircle(x, y, r * 0.55f, lw);
                g.line(x - r * 0.3f, y, x + r * 0.3f, y, lw);
                break;
            case "capitol":
                g.fillCircle(x, y - r * 0.05f, r * 0.35f);
                g.fillRect(x - r * 0.6f, y + r * 0.2f, r * 1.2f, r * 0.3f);
                break;
            case "cathedral":
                g.line(x, y - r * 0.65f, x, y + r * 0.6f, lw * 1.4f);
                g.line(x - r * 0.4f, y - r * 0.25f, x + r * 0.4f, y - r * 0.25f, lw * 1.4f);
                break;
            case "towers":
                g.fillRect(x - r * 0.45f, y - r * 0.6f, r * 0.3f, r * 1.2f);
                g.fillRect(x + r * 0.15f, y - r * 0.45f, r * 0.3f, r * 1.05f);
                break;
            case "university":
                g.fillRect(x - r * 0.55f, y - r * 0.15f, r * 1.1f, r * 0.2f);
                g.line(x - r * 0.6f, y - r * 0.15f, x, y - r * 0.55f, lw);
                g.line(x, y - r * 0.55f, x + r * 0.6f, y - r * 0.15f, lw);
                g.fillRect(x - r * 0.45f, y + r * 0.35f, r * 0.9f, r * 0.15f);
                break;
            case "hospital":
                g.fillRect(x - r * 0.5f, y - r * 0.15f, r, r * 0.3f);
                g.fillRect(x - r * 0.15f, y - r * 0.5f, r * 0.3f, r);
                break;
            case "mall":
                g.fillRect(x - r * 0.45f, y - r * 0.2f, r * 0.9f, r * 0.6f);
                g.line(x - r * 0.25f, y - r * 0.2f, x - r * 0.25f, y - r * 0.5f, lw);
                g.line(x + r * 0.25f, y - r * 0.2f, x + r * 0.25f, y - r * 0.5f, lw);
                break;
            case "port":
                g.line(x - r * 0.5f, y - r * 0.5f, x - r * 0.5f, y + r * 0.5f, lw * 1.3f);
                g.line(x - r * 0.5f, y - r * 0.5f, x + r * 0.55f, y - r * 0.5f, lw * 1.3f);
                g.fillRect(x - r * 0.1f, y + r * 0.1f, r * 0.6f, r * 0.35f);
                break;
            case "bridge":
                g.line(x - r * 0.6f, y + r * 0.2f, x + r * 0.6f, y + r * 0.2f, lw * 1.3f);
                g.line(x - r * 0.3f, y - r * 0.5f, x - r * 0.3f, y + r * 0.2f, lw);
                g.line(x + r * 0.3f, y - r * 0.5f, x + r * 0.3f, y + r * 0.2f, lw);
                g.line(x - r * 0.6f, y + r * 0.05f, x - r * 0.3f, y - r * 0.5f, lw * 0.7f);
                g.line(x - r * 0.3f, y - r * 0.5f, x + r * 0.3f, y - r * 0.5f, lw * 0.7f);
                g.line(x + r * 0.3f, y - r * 0.5f, x + r * 0.6f, y + r * 0.05f, lw * 0.7f);
                break;
            default:
                g.fillCircle(x, y, r * 0.3f);
        }
    }

    /** The famous bridge: two towers a third of the way from each end, the cables sagging between them. */
    private void bridgeTowers(Gfx g, Camera cam, Nation.Landmark l) {
        RoadGraph rg = nat.roads;
        int e = l.edge;
        float ax = rg.nx[rg.ea[e]], ay = rg.ny[rg.ea[e]], bx = rg.nx[rg.eb[e]], by = rg.ny[rg.eb[e]];
        float len = (float) Math.hypot(bx - ax, by - ay);
        if (len < 1) return;
        float ux = (bx - ax) / len, uy = (by - ay) / len, nx = -uy, ny = ux;
        float half = rg.ehalf[e] + 10, z = cam.zoom;
        float t0 = 0.22f, t1 = 0.78f;
        float lw = Math.max(1.2f * dp, 3 * z);
        for (int side = -1; side <= 1; side += 2) {
            // the cable: from the deck at the ends up over both towers, sagging in the middle
            float px = 0, py = 0;
            for (int i = 0; i <= 24; i++) {
                float t = i / 24f;
                float lift;
                if (t < t0) lift = t / t0;
                else if (t > t1) lift = (1 - t) / (1 - t1);
                else {
                    float m = (t - t0) / (t1 - t0) * 2 - 1;
                    lift = 0.25f + 0.75f * m * m;
                }
                float wx = ax + ux * len * t + nx * half * side, wy = ay + uy * len * t + ny * half * side - lift * 140;
                float sx = cam.toScreenX(wx), sy = cam.toScreenY(wy);
                if (i > 0) {
                    g.color(0xC0D8C8A0);
                    g.line(px, py, sx, sy, lw);
                }
                px = sx;
                py = sy;
            }
        }
        for (float t : new float[]{t0, t1}) {
            float cx = ax + ux * len * t, cy = ay + uy * len * t;
            for (int side = -1; side <= 1; side += 2) {
                float sx = cam.toScreenX(cx + nx * half * side), sy = cam.toScreenY(cy + ny * half * side);
                float th = Math.max(4 * dp, 140 * z), tw = Math.max(2 * dp, 14 * z);
                g.color(0xFF7A2E22);
                g.fillRect(sx - tw / 2, sy - th, tw, th);
                g.color(0x40000000);
                g.fillRect(sx - tw / 2 + tw * 0.6f, sy - th, tw * 0.4f, th);
            }
        }
    }

    // ------------------------------------------------------------------ the national map's layers

    private float[] stateX, stateY;

    /** The chosen overlay over the sectors, and state borders when far out. */
    private void layers(Gfx g, Camera cam) {
        float z = cam.zoom;
        float cs = w.r.sect * Tile.SIZE;
        Sectors sec = w.sec;
        int sx0 = Math.max(0, (int) (cam.x0() / cs)), sy0 = Math.max(0, (int) (cam.y0() / cs));
        int sx1 = Math.min(sec.sw - 1, (int) (cam.x1() / cs)), sy1 = Math.min(sec.sh - 1, (int) (cam.y1() / cs));
        if (overlay == OV_FORCES || overlay == OV_UTIL || overlay == OV_SUPPLY) {
            g.color(0x80000000);
            g.fillRect(0, 0, g.width(), g.height());
        }
        if (overlay == OV_TRUST || overlay == OV_DEATHS || overlay == OV_PEAK || overlay == OV_UTIL) {
            heat.kindFor(overlay);
            heat.draw(g, cam, 1);
        }
        // state borders from far out (their names come last, where there's room)
        if (z < 0.2f && w.r.states.size() > 1 && w.national) {
            // subtle: a soft pale line with a faint shadow, under everything that matters
            float lw = 1.1f * dp;
            float[] seg = stateBorders();
            float bx0 = cam.x0(), by0 = cam.y0(), bx1 = cam.x1(), by1 = cam.y1();
            for (int pass = 0; pass < 2; pass++) {
                g.color(pass == 0 ? 0x38000000 : 0x78F4ECDC);
                float o = pass == 0 ? dp * 0.8f : 0;
                for (int i = 0; i + 3 < seg.length; i += 4) {
                    if (Math.max(seg[i], seg[i + 2]) < bx0 || Math.min(seg[i], seg[i + 2]) > bx1 || Math.max(seg[i + 1], seg[i + 3]) < by0 || Math.min(seg[i + 1], seg[i + 3]) > by1) continue;
                    g.line(cam.toScreenX(seg[i]) + o, cam.toScreenY(seg[i + 1]) + o, cam.toScreenX(seg[i + 2]) + o, cam.toScreenY(seg[i + 3]) + o, pass == 0 ? lw * 1.8f : lw);
                }
            }
            if (z < 0.08f) stateCentres();
        } else if (z < 0.2f && w.r.states.size() > 1) {
            float lw = 1.4f * dp;
            for (int pass = 0; pass < 2; pass++) {
                g.color(pass == 0 ? 0x80000000 : 0xB0F0E8D8);
                for (int sy = sy0; sy <= sy1; sy++)
                    for (int sx = sx0; sx <= sx1; sx++) {
                        int s = sy * sec.sw + sx;
                        int st = w.roles.stateOfSector(s);
                        float x = cam.toScreenX(sx * cs), y = cam.toScreenY(sy * cs), len = cs * z;
                        float o = pass == 0 ? dp * 0.8f : 0;
                        if (sx + 1 < sec.sw && w.roles.stateOfSector(s + 1) != st) dashedLine(g, x + len + o, y + o, x + len + o, y + len + o, pass == 0 ? lw * 1.8f : lw, 5 * dp);
                        if (sy + 1 < sec.sh && w.roles.stateOfSector(s + sec.sw) != st) dashedLine(g, x + o, y + len + o, x + len + o, y + len + o, pass == 0 ? lw * 1.8f : lw, 5 * dp);
                    }
            }
            if (z < 0.08f) stateCentres();
        }
    }

    private void stateCentres() {
        if (stateX != null) return;
        Sectors sec = w.sec;
        int ns = w.r.states.size();
        stateX = new float[ns];
        stateY = new float[ns];
        int[] cnt = new int[ns];
        for (int s = 0; s < sec.n; s++) {
            int st = w.roles.stateOfSector(s);
            if (st < 0 || !dryAt(sec.cx(s), sec.cy(s))) continue;
            stateX[st] += sec.cx(s);
            stateY[st] += sec.cy(s);
            cnt[st]++;
        }
        for (int k = 0; k < ns; k++) if (cnt[k] > 0) {
            stateX[k] /= cnt[k];
            stateY[k] /= cnt[k];
        }
    }

    private float[] borderSeg;

    /**
     * National maps: the states' borders as lines, worked out once by marching squares over 1 km cells (each the
     * state most of its 4x4 sectors belong to), so they run at angles instead of in 256 m steps, and a frame draws a
     * few thousand segments instead of looking at every sector.
     */
    private float[] stateBorders() {
        if (borderSeg != null) return borderSeg;
        Sectors sec = w.sec;
        int K = 4, cw = (sec.sw + K - 1) / K, ch = (sec.sh + K - 1) / K;
        int[] cell = new int[cw * ch];
        int ns = w.r.states.size();
        int[] votes = new int[ns + 1];
        for (int cy = 0; cy < ch; cy++)
            for (int cx = 0; cx < cw; cx++) {
                java.util.Arrays.fill(votes, 0);
                for (int dy = 0; dy < K; dy++)
                    for (int dx = 0; dx < K; dx++) {
                        int sx = cx * K + dx, sy = cy * K + dy;
                        if (sx >= sec.sw || sy >= sec.sh) continue;
                        int st = w.roles.stateOfSector(sy * sec.sw + sx);
                        votes[st < 0 || st >= ns ? ns : st]++;
                    }
                int best = ns;
                for (int k = 0; k <= ns; k++) if (votes[k] > votes[best]) best = k;
                cell[cy * cw + cx] = best;
            }
        float cpx = w.r.sect * Tile.SIZE * K;
        float[] out = new float[1024];
        int n = 0;
        // marching squares over the cells' centres: midpoints of the sides whose ends differ, joined
        for (int cy = 0; cy + 1 < ch; cy++)
            for (int cx = 0; cx + 1 < cw; cx++) {
                int a = cell[cy * cw + cx], b = cell[cy * cw + cx + 1], c = cell[(cy + 1) * cw + cx + 1], d = cell[(cy + 1) * cw + cx];
                if (a == b && b == c && c == d) continue;
                float x0 = (cx + 0.5f) * cpx, y0 = (cy + 0.5f) * cpx, h = cpx / 2;
                float[] mx = new float[4], my = new float[4];
                int m = 0;
                if (a != b) { mx[m] = x0 + h; my[m++] = y0; }
                if (b != c) { mx[m] = x0 + cpx; my[m++] = y0 + h; }
                if (c != d) { mx[m] = x0 + h; my[m++] = y0 + cpx; }
                if (d != a) { mx[m] = x0; my[m++] = y0 + h; }
                if (n + 16 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2);
                // (out at sea a border means nothing: left out)
                if (nat != null && !dryAt(x0 + h, y0 + h) && !dryAt(x0, y0) && !dryAt(x0 + cpx, y0 + cpx)) continue;
                if (m == 2) {
                    out[n++] = mx[0]; out[n++] = my[0]; out[n++] = mx[1]; out[n++] = my[1];
                } else
                    for (int k = 0; k < m; k++) {
                        out[n++] = mx[k]; out[n++] = my[k]; out[n++] = x0 + h; out[n++] = y0 + h;
                    }
            }
        borderSeg = java.util.Arrays.copyOf(out, n);
        return borderSeg;
    }

    /** The states' names, spaced out, from far out: the least important label, only where there's room. */
    private void stateNames(Gfx g, Camera cam) {
        if (cam.zoom >= 0.08f || stateX == null || w.r.states.size() < 2) return;
        for (Region.State st : w.r.states)
            label(g, spaced(st.name.toUpperCase()), cam.toScreenX(stateX[st.id]), cam.toScreenY(stateY[st.id]) + 34 * dp, 12, 0x90F0E8D8, Gfx.ALIGN_CENTER, true);
    }

    private final StringBuilder spacedSb = new StringBuilder();

    /** Letters spaced out, the way a map names a region. */
    private String spaced(String s) {
        spacedSb.setLength(0);
        for (int i = 0; i < s.length(); i++) {
            if (i > 0) spacedSb.append(' ');
            spacedSb.append(s.charAt(i));
        }
        return spacedSb.toString();
    }

    /** How far a drone sees round where it flies (ArmedAI.droneOver's reach), px: drawn as its ring. */
    static final float DRONE_SEES = 450;

    /** Is someone actually at this cordon post (its squad, on foot, within a street of it)? Empty posts aren't drawn. */
    boolean manned(Dispatch.Post p) {
        if (p.squad < 0) return false;
        Squads.Squad s = w.sq.get(p.squad);
        if (s == null || !s.alive || s.n <= 0) return false;
        float[] at = w.sq.where(s);
        float dx = at[0] - p.x, dy = at[1] - p.y;
        return dx * dx + dy * dy < 140 * 140;
    }

    /**
     * A police checkpoint: a short striped barrier square across the road (its direction rx, ry), half-length l,
     * with a dark edge. The officers manning it are drawn as themselves.
     */
    static void checkpointBar(Gfx g, float x, float y, float rx, float ry, float l, float dp) {
        float nx = -ry, ny = rx; // across the road
        g.color(0xFF0A1020);
        g.line(x - nx * (l + dp), y - ny * (l + dp), x + nx * (l + dp), y + ny * (l + dp), 4 * dp);
        for (int k = 0; k < 4; k++) {
            float t0 = -l + k * l / 2, t1 = t0 + l / 2;
            g.color((k & 1) == 0 ? 0xFFF2F2F2 : 0xFF3B6FD8);
            g.line(x + nx * t0, y + ny * t0, x + nx * t1, y + ny * t1, 2.2f * dp);
        }
        // the posts at each end
        g.color(0xFF0A1020);
        g.fillCircle(x - nx * l, y - ny * l, 1.8f * dp);
        g.fillCircle(x + nx * l, y + ny * l, 1.8f * dp);
    }

    /** A dashed circle: dashes of about 'dash' pixels round it. */
    static void dashedCircle(Gfx g, float cx, float cy, float r, float lw, float dash) {
        int n = Math.max(8, Math.min(96, (int) (Math.PI * 2 * r / dash / 2) * 2));
        for (int k = 0; k < n; k += 2) {
            double a0 = Math.PI * 2 * k / n, a1 = Math.PI * 2 * (k + 1) / n;
            g.line(cx + (float) Math.cos(a0) * r, cy + (float) Math.sin(a0) * r, cx + (float) Math.cos(a1) * r, cy + (float) Math.sin(a1) * r, lw);
        }
    }

    static void dashedLine(Gfx g, float x1, float y1, float x2, float y2, float lw, float dash) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        int n = Math.max(1, (int) (len / dash));
        for (int i = 0; i < n; i += 2) g.line(x1 + dx * i / n, y1 + dy * i / n, x1 + dx * (i + 1) / n, y1 + dy * (i + 1) / n, lw);
    }

    // ------------------------------------------------------------------ 1.9: the Clean map style

    /**
     * The Clean map style (Settings.mapStyle): flat chunk pictures (MapPainter.paintClean), buildings as flat blocks
     * in them, people as crisp dots by side, vehicles as small rounded blocks, effects a step down, night a light
     * tint. Presentation only: nothing here touches the world.
     */
    public boolean clean;

    /** Switches the style at once: every picture made for the other style is let go (painted again as needed). */
    public void setClean(boolean c) {
        if (c == clean) return;
        clean = c;
        map.setClean(c);
        groundLayer.drop();
        vignetteLayer.drop();
        if (sprites != null) sprites.clear();
        if (roofSprites != null) roofSprites.clear();
    }

    /** Clean's people colours (the colour-blind set when that's on): the dead, the living, the hurt, police, army. */
    static int cleanDead() {
        return colourBlind ? 0xFFD55E00 : 0xFFF0362E;
    }

    static int cleanCiv() {
        return colourBlind ? 0xFFF4F4F4 : 0xFFD8DCE1;
    }

    static int cleanHurt() {
        return colourBlind ? 0xFFE69F00 : 0xFFFF9A1F;
    }

    static int cleanCop() {
        return colourBlind ? 0xFF56B4E9 : 0xFF3F88FF;
    }

    static int cleanArmy() {
        return colourBlind ? 0xFFF0E442 : 0xFF97A53E;
    }

    private float[] cpDead = new float[256], cpCiv = new float[256], cpHurt = new float[256], cpCop = new float[256], cpArmy = new float[256];
    private int nDead, nCiv, nHurt, nCop, nArmy;

    private float[] push(float[] a, int n, float x, float y) {
        if (n * 2 + 2 > a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
        a[n * 2] = x;
        a[n * 2 + 1] = y;
        return a;
    }

    /** People in Clean: one pass sorting them by side, then each side as a single call of crisp dots with a dark rim. */
    private void cleanPeople(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Ents e = w.e;
        float z = cam.zoom;
        nDead = nCiv = nHurt = nCop = nArmy = 0;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE) continue;
            float x = e.x[i], y = e.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            byte k = e.kind[i];
            if (k == Ents.ZOMBIE) cpDead = push(cpDead, nDead++, sx, sy);
            else if (k == Ents.COP) cpCop = push(cpCop, nCop++, sx, sy);
            else if (k == Ents.SOLDIER) cpArmy = push(cpArmy, nArmy++, sx, sy);
            else if ((e.flags[i] & (Ents.F_INFECTED | Ents.F_WOUNDED)) != 0) cpHurt = push(cpHurt, nHurt++, sx, sy);
            else cpCiv = push(cpCiv, nCiv++, sx, sy);
        }
        // a few px far out, growing slowly to about a person's width close in (never a blob)
        float size = Math.round(Math.max(1.8f * dp, Math.min(4.2f * dp, 2 * PERSON_R * z * 1.5f)));
        float rim = Math.max(1.5f, 0.9f * dp), big = Math.round(size * 1.3f);
        cleanDots(g, cpDead, nDead, cleanDead(), 0xFF2A0808, size, rim);
        cleanDots(g, cpCiv, nCiv, cleanCiv(), 0xFF15181C, size, rim);
        cleanDots(g, cpHurt, nHurt, cleanHurt(), 0xFF2A1604, size, rim);
        cleanDots(g, cpCop, nCop, cleanCop(), 0xFFF2F4F8, big, rim);
        cleanDots(g, cpArmy, nArmy, cleanArmy(), 0xFFF2F4F8, big, rim);
        float ring = Math.max(size * 1.4f, 5 * dp);
        if (w.playerEnt >= 0 && e.loc[w.playerEnt] == Ents.FREE) {
            g.color(0xFFFFE040);
            g.strokeCircle(cam.toScreenX(e.x[w.playerEnt]), cam.toScreenY(e.y[w.playerEnt]), Math.max(ring, 9 * dp), 2 * dp);
        }
        if (selected != null && selected.alive) {
            g.color(0xFFFFE040);
            for (int k = 0; k < selected.n; k++) {
                int m = selected.mem[k];
                if (e.loc[m] == Ents.FREE) g.strokeCircle(cam.toScreenX(e.x[m]), cam.toScreenY(e.y[m]), ring, 1.4f * dp);
            }
        }
        if (inspectEnt >= 0 && inspectEnt < e.top && e.loc[inspectEnt] == Ents.FREE) {
            g.color(0xFFFFFFFF);
            g.strokeCircle(cam.toScreenX(e.x[inspectEnt]), cam.toScreenY(e.y[inspectEnt]), ring, 1.5f * dp);
        }
    }

    private static void cleanDots(Gfx g, float[] xy, int n, int fill, int rim, float size, float rw) {
        if (n == 0) return;
        g.color(rim);
        g.points(xy, n, size + rw);
        g.color(fill);
        g.points(xy, n, size);
    }

    /** The fallen in Clean: small dim dots (the dead put down a dull red, the living grey). */
    private void cleanBodies(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Ents e = w.e;
        nDead = nCiv = 0;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.BODY) continue;
            float x = e.x[i], y = e.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            if (e.kind[i] == Ents.ZOMBIE) cpDead = push(cpDead, nDead++, cam.toScreenX(x), cam.toScreenY(y));
            else cpCiv = push(cpCiv, nCiv++, cam.toScreenX(x), cam.toScreenY(y));
        }
        float s = Math.round(Math.max(1.4f * dp, Math.min(3 * dp, 2 * cam.zoom)));
        if (nDead > 0) {
            g.color(0xA0682A28);
            g.points(cpDead, nDead, s);
        }
        if (nCiv > 0) {
            g.color(0xA0767C84);
            g.points(cpCiv, nCiv, s);
        }
    }

    /**
     * Buildings in Clean: their flat blocks are in the ground pictures already; only the burned-out ones are drawn over
     * them (charcoal), so the street pictures never change with a fire.
     */
    private void cleanBuildings(Gfx g, Camera cam, int n) {
        float z = cam.zoom;
        for (int k = 0; k < n; k++) {
            int b = dbid[k];
            boolean burnt = np != null ? !scorchedIds.isEmpty() && scorchedIds.contains(b) : scorched[b];
            if (!burnt) continue;
            float sx = cam.toScreenX(dbx[k] * 16f), sy = cam.toScreenY(dby[k] * 16f), sw = dbw[k] * 16f * z, sh = dbh[k] * 16f * z;
            if (sx > g.width() || sy > g.height() || sx + sw < 0 || sy + sh < 0) continue;
            g.color(0xFF2E2B2A);
            g.fillRect(sx, sy, sw, sh);
            if (sw > 6 * dp) {
                g.color(0xFF46403C);
                g.strokeRect(sx, sy, sw, sh, Math.max(1, 0.8f * dp));
            }
        }
    }

    /** Night in Clean: a light blue tint (warm at dusk), and the places with no power a little darker. */
    private void cleanNight(Gfx g, Camera cam) {
        float d = w.daylight();
        if (d >= 0.99f) return;
        float night = 1 - d;
        if (d > 0.4f) {
            g.color(MapPainter.alpha(0xFFFF9A50, night * 0.08f));
            g.fillRect(0, 0, g.width(), g.height());
        }
        g.color(MapPainter.alpha(0xFF0A1430, night * 0.3f));
        g.fillRect(0, 0, g.width(), g.height());
        if (d < 0.7f) dark.draw(g, cam, (0.7f - d) / 0.7f * 0.35f);
    }

    /** Vehicles in Clean: small rounded blocks in their side's colour (police blue, army olive, the rest neutral). */
    private void cleanVehicles(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Vehicles v = w.veh;
        float z = cam.zoom;
        if (trueL == null) {
            int n = w.c.vtypes.size();
            trueL = new float[n];
            trueW = new float[n];
            for (int k = 0; k < n; k++) {
                Content.VType vt = w.c.vtypes.get(k);
                float[] m = realSize(vt.id, vt.length, vt.width);
                trueL[k] = m[0] * Tile.SIZE / 4;
                trueW[k] = m[1] * Tile.SIZE / 4;
            }
        }
        boolean blink = ((int) (time * 4) & 1) == 0;
        for (int i = 0; i < v.top; i++) {
            if (v.state[i] == Vehicles.V_NONE) continue;
            float x = v.x[i], y = v.y[i];
            if (x < x0 || x > x1 || y < y0 || y > y1) continue;
            Content.VType t = v.type(i);
            boolean wreck = v.state[i] == Vehicles.V_WRECK;
            float L = Math.max(trueL[t.index] * z, 4.5f * dp), W = Math.max(trueW[t.index] * z, 2.6f * dp);
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            int col = wreck ? 0xFF33302E : "police".equals(t.faction) ? cleanCop() : "army".equals(t.faction) ? cleanArmy()
                    : v.role[i] == Vehicles.R_LIFE ? 0xFF9EA4AB : 0xFFE4E6E8;
            g.save();
            g.translate(sx, sy);
            g.rotate(v.head[i]);
            g.color(0xE0101214);
            g.fillRoundRect(-L / 2 - 1, -W / 2 - 1, L + 2, W + 2, W * 0.4f + 1);
            g.color(col);
            g.fillRoundRect(-L / 2, -W / 2, L, W, W * 0.4f);
            if (v.siren[i] && !wreck) {
                g.color(blink ? 0xFFFF4040 : 0xFF4080FF);
                g.fillCircle(0, 0, Math.min(W * 0.3f, 2 * dp));
            }
            g.restore();
            if (i == inspectVehicle) {
                g.color(0xFFFFFFFF);
                g.strokeCircle(sx, sy, Math.max(L * 0.85f, 8 * dp), 1.5f * dp);
            }
        }
    }

    /**
     * Effects in Clean, toned down and flat: tracers as faint thin lines, blasts as a soft disc with a ring, muzzle
     * flashes as a dot (from the Normal level up); no smoke or sparks. (effects is already a step down here.)
     */
    private void cleanEffects(Gfx g, Camera cam, float x0, float y0, float x1, float y1) {
        Effects fx = w.fx;
        float z = cam.zoom;
        for (int k = 0; k < fx.count; k++) {
            int i = (fx.head - 1 - k + Effects.MAX) % Effects.MAX;
            if (fx.age[i] >= fx.life[i]) continue;
            byte fk = fx.kind[i];
            if (fk == Effects.SMOKE || fk == Effects.SPARK) continue;
            float x = fx.fx[i], y = fx.fy[i];
            if (x < x0 - 300 || x > x1 + 300 || y < y0 - 300 || y > y1 + 300) continue;
            float t = fx.age[i] / fx.life[i];
            float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
            if (fk == Effects.TRACER) {
                if (z < 0.2f) continue;
                g.color(((int) ((1 - t) * 150) << 24) | 0xFFE6A0);
                g.line(sx, sy, cam.toScreenX(fx.fx2[i]), cam.toScreenY(fx.fy2[i]), Math.max(0.8f * dp, 0.8f * z));
            } else if (fk == Effects.FLASH) {
                if (effects < 1 || z < 0.3f) continue;
                g.color(((int) ((1 - t) * 220) << 24) | 0xFFE080);
                g.fillCircle(sx, sy, Math.max(1.2f * dp, 2 * z));
            } else if (fk == Effects.BLAST || fk == Effects.BIGBLAST) {
                float rad = Math.max(fx.fx2[i] * z * (0.5f + t * 0.7f), 5 * dp);
                g.color(((int) ((1 - t) * 110) << 24) | 0xFF7A30);
                g.fillCircle(sx, sy, rad);
                g.color(((int) ((1 - t) * 230) << 24) | 0xFFC060);
                g.strokeCircle(sx, sy, rad, Math.max(1, 1.4f * dp));
            }
        }
    }

    /** A police cordon post in Clean: a bold dashed bar across the road (white dashes on blue). */
    static void cleanBar(Gfx g, float x, float y, float rx, float ry, float l, float dp) {
        float nx = -ry, ny = rx;
        g.color(0xFF1C3C86);
        g.line(x - nx * l, y - ny * l, x + nx * l, y + ny * l, 5 * dp);
        g.color(0xFFF4F6FA);
        dashedLine(g, x - nx * l, y - ny * l, x + nx * l, y + ny * l, 2.6f * dp, 3.5f * dp);
    }

    private boolean[] waterNet, phoneNet;
    private float netT = -10;

    /** Power, water and telephones for every town: a disc for each, with a ring when it's working. */
    private void utilities(Gfx g, Camera cam) {
        if (time - netT > 1 || waterNet == null) {
            waterNet = network(Region.F_WATER);
            phoneNet = network(Region.F_PHONE);
            netT = time;
        }
        float r = 7 * dp;
        for (Region.Settlement s : w.r.settlements) {
            if (s.kind != Region.S_CITY && s.kind != Region.S_TOWN) continue;
            float x = cam.toScreenX(s.cx * 16f), y = cam.toScreenY(s.cy * 16f) + 31 * dp;
            if (x < -40 * dp || y < -40 * dp || x > cam.sw + 40 * dp || y > cam.sh + 40 * dp) continue;
            if (!place(x - r * 3.6f, y - r - 2 * dp, x + r * 3.6f, y + r + 2 * dp)) continue;
            for (int k = 0; k < 3; k++) {
                boolean on = k == 0 ? s.grid < 0 || w.strat.gridOn[s.grid] : k == 1 ? s.water < 0 || s.water >= waterNet.length || waterNet[s.water]
                        : s.phone < 0 || s.phone >= phoneNet.length || phoneNet[s.phone];
                float cx = x + (k - 1) * r * 2.4f;
                g.color(0xE0000000);
                g.fillCircle(cx, y, r + 1.5f * dp);
                g.color(on ? 0xFF3A9A48 : 0xFF8A2020);
                g.fillCircle(cx, y, r);
                g.color(on ? 0xFF9AF0A0 : 0xFFFF7060);
                g.strokeCircle(cx, y, r, 1.2f * dp);
                g.color(0xFFFFFFFF);
                g.text(k == 0 ? "P" : k == 1 ? "W" : "T", cx, y + r * 0.42f, r * 1.15f, Gfx.ALIGN_CENTER, true);
            }
        }
    }

    /** Which networks of a kind (water, phones) still run: their works are working. */
    private boolean[] network(int kind) {
        int n = 0;
        for (Region.Facility f : w.r.facilities) if (f.kind == kind) n = Math.max(n, f.network + 1);
        boolean[] on = new boolean[n];
        for (Region.Facility f : w.r.facilities) if (f.kind == kind && f.network >= 0 && w.strat.online(f.id)) on[f.network] = true;
        return on;
    }

    private static final int[] SUPPLY_COL = {0xFFE0C040, 0xFF60C060, 0xFFC08040};

    /** Ammunition, food and fuel at each place that keeps them, as bars. */
    private void supplies(Gfx g, Camera cam) {
        float bw = 5 * dp, bh = 20 * dp, gap = 2 * dp;
        for (Region.Facility f : w.r.facilities) {
            float tot = f.ammo + f.food + f.fuel;
            if (tot <= 0 && f.kind != Region.F_POLICE && f.kind != Region.F_BASE) continue;
            float x = cam.toScreenX(f.x), y = cam.toScreenY(f.y);
            if (x < -30 * dp || y < -30 * dp || x > cam.sw + 30 * dp || y > cam.sh + 30 * dp) continue;
            float pw = bw * 3 + gap * 4, ph = bh + gap * 2;
            if (!place(x - pw / 2, y - ph, x + pw / 2, y)) continue;
            g.color(0xD0000000);
            g.fillRoundRect(x - pw / 2, y - ph, pw, ph, 3 * dp);
            for (int k = 0; k < 3; k++) {
                float v = k == 0 ? f.ammo : k == 1 ? f.food : f.fuel;
                float h = (float) Math.min(1, Math.log10(1 + v) / 5) * bh;
                g.color(0x40FFFFFF);
                g.fillRect(x - pw / 2 + gap + k * (bw + gap), y - gap - bh, bw, bh);
                g.color(SUPPLY_COL[k]);
                g.fillRect(x - pw / 2 + gap + k * (bw + gap), y - gap - h, bw, Math.max(1, h));
            }
            if (!w.strat.online(f.id)) {
                g.color(0xFFFF4040);
                g.line(x - pw / 2, y - ph, x + pw / 2, y, 2 * dp);
            }
        }
    }

    /** A key for the overlay at (x, y), as wide as wdt; returns its height. */
    public float legend(Gfx g, float x, float y, float d, float wdt) {
        String[] lines;
        int[] cols;
        switch (overlay) {
            case OV_INFECTION: lines = new String[]{"Infection", "zombies (counted)", "911 call: zombies there", "army called in"}; cols = new int[]{0, 0xFFC81E1E, 0xFFFF4848, 0xFFE0A030}; break;
            case OV_UTIL: lines = new String[]{"Power (P), water (W), phones (T)", "working", "lost", "dark: no power"}; cols = new int[]{0, 0xFF3A9A48, 0xFF8A2020, 0xFF000000}; break;
            case OV_SUPPLY: lines = new String[]{"Stocks at each depot", "ammunition", "food", "fuel"}; cols = new int[]{0, SUPPLY_COL[0], SUPPLY_COL[1], SUPPLY_COL[2]}; break;
            case OV_TRUST: lines = new String[]{"Public trust " + (int) w.gov.trust + "%", "calm", "fear in the streets"}; cols = new int[]{0, 0x30F08020, 0xFFF08020}; break;
            case OV_FORCES: lines = new String[]{"Forces and fronts", "police", "army", "front line"}; cols = new int[]{0, 0xFF3B6FD8, 0xFF8A8250, 0xFFFFD040}; break;
            case OV_DEATHS: lines = new String[]{"Where they died", "a few", "up to " + people((int) heat.max)}; cols = new int[]{0, 0x509030C0, 0xFF9030C0}; break;
            case OV_PEAK: lines = new String[]{"Most zombies at once", "hundreds", "up to " + people((int) heat.max)}; cols = new int[]{0, 0xFFFFA020, 0xFFFF3010}; break;
            default: return 0;
        }
        float lh = 17 * d, pad = 8 * d;
        float h = lines.length * lh + pad;
        g.color(0xD8101318);
        g.fillRoundRect(x, y, wdt, h, 8 * d);
        for (int k = 0; k < lines.length; k++) {
            float ly = y + pad / 2 + (k + 1) * lh - 5 * d;
            if (cols[k] != 0) {
                g.color(cols[k] == 0xFF000000 ? 0xFF000000 : cols[k]);
                g.fillRoundRect(x + 8 * d, ly - 9 * d, 10 * d, 10 * d, 2 * d);
                g.color(0x60FFFFFF);
                g.strokeRect(x + 8 * d, ly - 9 * d, 10 * d, 10 * d, 1);
            }
            g.color(k == 0 ? 0xFFFFFFFF : 0xFFD0D0D0);
            String s = Ui.fit(g, lines[k], wdt - (cols[k] != 0 ? 30 : 16) * d, 12 * d, k == 0);
            g.text(s, x + (cols[k] != 0 ? 24 : 8) * d, ly, 12 * d, Gfx.ALIGN_LEFT, k == 0);
        }
        return h;
    }

    static void facilityIcon(Gfx g, int kind, float x, float y, boolean on, float s) {
        int bg;
        switch (kind) {
            case Region.F_POLICE: bg = 0xFF2B4E9A; break;
            case Region.F_HOSPITAL: bg = 0xFFE8E8E8; break;
            case Region.F_POWER: bg = 0xFFE0B020; break;
            case Region.F_FUEL: bg = 0xFFB07030; break;
            case Region.F_BASE: bg = 0xFF6E6A3A; break;
            case Region.F_ARMORY: bg = 0xFF7A7448; break;
            case Region.F_PRISON: bg = 0xFF706860; break;
            case Region.F_FIRE: bg = 0xFFB83020; break;
            case Region.F_FOB: bg = 0xFF7A7A48; break;
            case Region.F_WATER: bg = 0xFF3070C0; break;
            case Region.F_PHONE: bg = 0xFF7A60B0; break;
            default: bg = 0xFF707880;
        }
        if (!on) bg = 0xFF5A3030;
        g.color(0xE0000000);
        g.fillCircle(x, y, s * 1.16f);
        g.color(bg);
        g.fillCircle(x, y, s);
        g.color(kind == Region.F_HOSPITAL ? 0xFFD02020 : 0xFFFFFFFF);
        switch (kind) {
            case Region.F_HOSPITAL:
                g.fillRect(x - s * 0.55f, y - s * 0.18f, s * 1.1f, s * 0.36f);
                g.fillRect(x - s * 0.18f, y - s * 0.55f, s * 0.36f, s * 1.1f);
                break;
            case Region.F_POWER: {
                float[] p = BOLT;
                for (int i = 0; i < 6; i++) {
                    BOLT_XY[i * 2] = x + p[i * 2] * s;
                    BOLT_XY[i * 2 + 1] = y + p[i * 2 + 1] * s;
                }
                g.color(0xFF202020);
                g.fillPoly(BOLT_XY, 6);
                break;
            }
            case Region.F_POLICE:
                g.text("P", x, y + s * 0.42f, s * 1.2f, Gfx.ALIGN_CENTER, true);
                break;
            case Region.F_BASE:
            case Region.F_ARMORY:
            case Region.F_FOB:
                g.text("★", x, y + s * 0.42f, s * 1.2f, Gfx.ALIGN_CENTER, true);
                break;
            case Region.F_FUEL:
                g.text("F", x, y + s * 0.42f, s * 1.2f, Gfx.ALIGN_CENTER, true);
                break;
            case Region.F_FIRE:
                g.text("♨", x, y + s * 0.42f, s * 1.15f, Gfx.ALIGN_CENTER, true);
                break;
            case Region.F_WATER:
                g.text("W", x, y + s * 0.42f, s * 1.1f, Gfx.ALIGN_CENTER, true);
                break;
            case Region.F_PHONE:
                g.text("T", x, y + s * 0.42f, s * 1.1f, Gfx.ALIGN_CENTER, true);
                break;
            case Region.F_PRISON:
                for (int i = -1; i <= 1; i++) g.fillRect(x + i * s * 0.35f - s * 0.07f, y - s * 0.55f, s * 0.14f, s * 1.1f);
                break;
            default:
                g.fillCircle(x, y, s * 0.3f);
        }
    }

    private static final float[] BOLT = {0.15f, -0.7f, -0.4f, 0.1f, 0, 0.1f, -0.15f, 0.7f, 0.4f, -0.1f, 0, -0.1f};
    private static final float[] BOLT_XY = new float[12];

    /** People counts as they read best: 950, 12,400, 450k, 2.3M. */
    public static String people(long n) {
        if (n >= 1000000) return String.format("%.1fM", n / 1e6);
        if (n >= 100000) return (n / 1000) + "k";
        return fmt((int) n);
    }

    static String fmt(int n) {
        if (n >= 10000) return (n / 1000) + "k";
        if (n >= 1000) return (n / 1000) + "," + String.format("%03d", n % 1000);
        return Integer.toString(n);
    }

    // ------------------------------------------------------------------ soft maps

    /**
     * Something per sector as a small picture (two pixels a sector, blurred), scaled up over the map with smoothing:
     * the infection's bleed, the dark of places without power, heatmaps. Rebuilt twice a second.
     * On a national map (200,000 sectors) the whole map at two pixels a sector would be 3 MB a picture plus its
     * working arrays; instead it is a window of WIN x WIN sectors round the camera at two pixels a sector while the
     * view is that close, and the whole map at a pixel per 4x4 sectors (the strongest of them) from further out.
     */
    private final class SecMap {
        int kind; // 0 infection, 1 unlit, 2+ heatmap of an overlay
        int heatOf = -1;
        GImage img;
        int[] px;
        float[] v, tmp;
        int iw, ih;
        float builtAt = -100;
        float max;
        /** National: the picture's first sector, and sectors a pixel (0.5 = two pixels a sector). */
        int sx0, sy0;
        float spp = 0.5f;
        /** Built with nothing on it. */
        boolean clear;
        /** Times built, and its picture as it's laid over the screen (kept at screen size while the same). */
        int builds;
        StillLayer layer;
        static final int WIN = 160, COARSE = 4;

        SecMap(int kind) {
            this.kind = kind;
        }

        void kindFor(int ov) {
            if (heatOf != ov) {
                heatOf = ov;
                builtAt = -100;
            }
        }

        /** The picture's layout for the camera: whole map (today's maps), or a window or the coarse map (national). */
        private void layoutFor(Camera cam) {
            Sectors sec = w.sec;
            int niw, nih;
            if (!w.national) {
                sx0 = sy0 = 0;
                spp = 0.5f;
                niw = sec.sw * 2;
                nih = sec.sh * 2;
            } else {
                float secPx = w.r.sect * Tile.SIZE;
                float span = Math.max(cam.sw, cam.sh) / cam.zoom / secPx;
                if (span <= WIN * 0.7f) {
                    spp = 0.5f;
                    sx0 = Math.max(0, Math.min(sec.sw - WIN, (int) (cam.cx / secPx) - WIN / 2));
                    sy0 = Math.max(0, Math.min(sec.sh - WIN, (int) (cam.cy / secPx) - WIN / 2));
                    niw = nih = WIN * 2;
                } else {
                    spp = COARSE;
                    sx0 = sy0 = 0;
                    niw = (sec.sw + COARSE - 1) / COARSE;
                    nih = (sec.sh + COARSE - 1) / COARSE;
                }
            }
            if (img == null || niw != iw || nih != ih) {
                if (img != null) img.recycle();
                iw = niw;
                ih = nih;
                px = new int[iw * ih];
                v = new float[iw * ih];
                tmp = new float[iw * ih];
                img = pf.newImage(iw, ih);
            }
        }

        /** Whether the camera has left the window the picture was built for. */
        private boolean stale(Camera cam) {
            if (!w.national) return false;
            float secPx = w.r.sect * Tile.SIZE;
            float span = Math.max(cam.sw, cam.sh) / cam.zoom / secPx;
            boolean wantWin = span <= WIN * 0.7f;
            if (wantWin != (spp < 1)) return true;
            if (!wantWin) return false;
            float cx = cam.cx / secPx - sx0, cy = cam.cy / secPx - sy0, half = span / 2;
            return cx - half < 0 && sx0 > 0 || cy - half < 0 && sy0 > 0 || cx + half > WIN && sx0 + WIN < w.sec.sw || cy + half > WIN && sy0 + WIN < w.sec.sh;
        }

        void build(Camera cam) {
            Sectors sec = w.sec;
            layoutFor(cam);
            max = 0;
            if (spp >= 1) java.util.Arrays.fill(v, 0);
            int s0 = 0, s1 = sec.n;
            for (int s = s0; s < s1; s++) {
                int ssx = s % sec.sw, ssy = s / sec.sw;
                if (spp < 1) {
                    // a window: only its sectors
                    if (ssy < sy0) {
                        s = sy0 * sec.sw + sx0 - 1;
                        continue;
                    }
                    if (ssy >= sy0 + iw / 2) break;
                    if (ssx < sx0) {
                        s = ssy * sec.sw + sx0 - 1;
                        continue;
                    }
                    if (ssx >= sx0 + iw / 2) {
                        s = (ssy + 1) * sec.sw + sx0 - 1;
                        continue;
                    }
                } else if (sec.home[s] <= 0 && sec.zIn[s] <= 0 && w.sp.secZ[s] <= 0 && kind < 2) continue;
                float val = 0;
                switch (kind) {
                    case 0: {
                        int zz = sec.zIn[s] + w.sp.secZ[s];
                        val = zz <= 0 ? 0 : Math.min(0.8f, (float) Math.log10(1 + zz) * 0.19f);
                        break;
                    }
                    case 1:
                        val = sec.home[s] > 0 && !w.strat.lit(s) ? 1 : 0;
                        break;
                    default:
                        if (heatOf == OV_TRUST) val = sec.home[s] > 0 ? Math.min(1, sec.panic[s]) : 0;
                        else if (heatOf == OV_DEATHS) {
                            float d = w.director.deaths[w.director.cell(s)] + sec.bodies[s];
                            max = Math.max(max, d);
                            val = d <= 0 ? 0 : Math.min(1, 0.2f + (float) Math.log10(1 + d) * 0.2f);
                        } else if (heatOf == OV_PEAK) {
                            float p = w.director.peak[w.director.cell(s)];
                            max = Math.max(max, p);
                            val = p <= 0 ? 0 : Math.min(1, 0.15f + (float) Math.log10(1 + p) * 0.2f);
                        } else if (heatOf == OV_UTIL) val = sec.home[s] > 0 && !w.strat.lit(s) ? 0.8f : 0;
                }
                if (spp >= 1) {
                    // the coarse map: the strongest of each 4x4 sectors
                    int q = (ssy / COARSE) * iw + ssx / COARSE;
                    if (val > v[q]) v[q] = val;
                    continue;
                }
                int x = (ssx - sx0) * 2, y = (ssy - sy0) * 2;
                v[y * iw + x] = v[y * iw + x + 1] = v[(y + 1) * iw + x] = v[(y + 1) * iw + x + 1] = val;
            }
            blur();
            blur();
            clear = true;
            for (int i = 0; i < px.length; i++) {
                px[i] = colour(v[i]);
                if (px[i] != 0) clear = false;
            }
            img.setPixels(px, iw, ih);
            builtAt = time;
            builds++;
        }

        /** A 3x3 box blur. */
        void blur() {
            for (int y = 0; y < ih; y++)
                for (int x = 0; x < iw; x++) {
                    float s = 0;
                    int n = 0;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx;
                        if (xx < 0 || xx >= iw) continue;
                        s += v[y * iw + xx];
                        n++;
                    }
                    tmp[y * iw + x] = s / n;
                }
            for (int y = 0; y < ih; y++)
                for (int x = 0; x < iw; x++) {
                    float s = 0;
                    int n = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        int yy = y + dy;
                        if (yy < 0 || yy >= ih) continue;
                        s += tmp[yy * iw + x];
                        n++;
                    }
                    v[y * iw + x] = s / n;
                }
        }

        int colour(float a) {
            if (a <= 0.004f) return 0;
            switch (kind) {
                case 0: // national maps: a warmer, lighter edge deepening to crimson where the dead are thickest
                    return w.national ? MapPainter.alpha(MapPainter.mix(0xFFFF5A36, 0xFFA80818, Math.min(1, a * 1.5f)), Math.min(0.62f, a * 0.85f)) : MapPainter.alpha(0xFFC81E1E, a);
                case 1: return MapPainter.alpha(0xFF000005, a);
                default:
                    if (heatOf == OV_TRUST) return MapPainter.alpha(0xFFF08020, a * 0.75f);
                    if (heatOf == OV_DEATHS) return MapPainter.alpha(0xFF9030C0, a * 0.85f);
                    if (heatOf == OV_PEAK) return MapPainter.alpha(MapPainter.mix(0xFFFFB020, 0xFFFF2010, Math.min(1, a * 1.3f)), a * 0.85f);
                    return MapPainter.alpha(0xFF000005, a);
            }
        }

        void draw(Gfx g, Camera cam, float alpha) {
            if (time - builtAt > 0.5f || time < builtAt || stale(cam)) build(cam);
            // (nothing on it, as when every place has its power: nothing to stretch over the screen)
            if (clear) return;
            float cs = w.r.sect * Tile.SIZE, pxW = cs * spp;
            float x = cam.toScreenX(sx0 * cs), y = cam.toScreenY(sy0 * cs), sw = iw * pxW * cam.zoom, sh = ih * pxW * cam.zoom;
            if (!softCanvas) {
                if (layer != null) layer.drop();
                layer = null;
                g.image(img, x, y, sw, sh, alpha);
                return;
            }
            // (kept at the screen's size at full strength, laid over faded)
            if (layer == null) layer = new StillLayer(pf);
            layer.begin(g, true, false, 0, builds).image(img, x, y, sw, sh);
            layer.end(alpha);
        }
    }

    /**
     * Where people and the dead stand thickest, from the 64 px grid, as a soft glow under the dots at the middle
     * zooms: so a crowd of hundreds reads as a crowd, not as a speckle. A window of cells round the view.
     */
    private final class CrowdMap {
        static final int N = 224;
        GImage img;
        final int[] px = new int[N * N];
        int ox, oy; // the window's first cell
        float builtAt = -100;

        void build(Camera cam) {
            Spatial sp = w.sp;
            if (img == null) img = pf.newImage(N, N);
            int ccx = (int) (cam.cx / Spatial.CELL), ccy = (int) (cam.cy / Spatial.CELL);
            ox = ccx - N / 2;
            oy = ccy - N / 2;
            for (int y = 0; y < N; y++)
                for (int x = 0; x < N; x++) {
                    int cx = ox + x, cy = oy + y;
                    int c = 0;
                    if (cx >= 0 && cy >= 0 && cx < sp.cw && cy < sp.ch) {
                        int cell = sp.cell(cx, cy);
                        int nz = sp.zEnd[cell] - sp.zStart[cell], nl = sp.lEnd[cell] - sp.lStart[cell];
                        int n = nz + nl;
                        if (n > 1) {
                            float a = Math.min(0.8f, 0.12f + (float) Math.sqrt(n) * 0.11f);
                            c = MapPainter.alpha(MapPainter.mix(0xFFE8D4A8, 0xFFB01E1E, nz / (float) n), a);
                        }
                    }
                    px[y * N + x] = c;
                }
            img.setPixels(px, N, N);
            builtAt = time;
        }

        void draw(Gfx g, Camera cam) {
            if (time - builtAt > 0.2f || time < builtAt || Math.abs(cam.cx / Spatial.CELL - (ox + N / 2)) > N / 4 || Math.abs(cam.cy / Spatial.CELL - (oy + N / 2)) > N / 4) build(cam);
            float a = cam.zoom > 0.45f ? (0.6f - cam.zoom) / 0.15f : 1;
            float cpx = Spatial.CELL;
            g.image(img, cam.toScreenX(ox * cpx), cam.toScreenY(oy * cpx), N * cpx * cam.zoom, N * cpx * cam.zoom, a * 0.85f);
        }
    }
}
