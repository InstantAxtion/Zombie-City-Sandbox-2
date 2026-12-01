package com.instantaxtion.zcs2.v2;

/**
 * The town on screen: a camera (center and zoom, pan and pinch), the map drawn from cached tiles (512 px pictures at
 * power-of-two scales, made a few at a time and reused), and the people drawn as batched dots, one call per color.
 */
public final class MapView {
    public final Town town;
    private final Platform pf;
    private final MapArt art;

    // ---- the camera: (cx, cy) in meters at the middle of the view, zoom in pixels a meter
    public float cx, cy, zoom = 1;
    public int vw = 1, vh = 1;
    /** Space at the top and bottom covered by bars: fitting the town leaves it clear. */
    public float padTop, padBottom;
    public static final float MAX_ZOOM = 8;

    // ---- tiles
    static final int TS = 512, LEVELS = 6, CACHE = 40;
    private final GImage[] img = new GImage[CACHE];
    private final int[] tLevel = new int[CACHE], tx = new int[CACHE], ty = new int[CACHE], tMode = new int[CACHE];
    /** The overlay the tiles show: 0 the plain map, 1 building heights, 2 building classes (MapArt.MODE_*). */
    public int mode;
    private final long[] tUsed = new long[CACHE];
    private final boolean[] tReady = new boolean[CACHE];
    private long frame;
    /** Tiles made on the last frame (for tests). */
    public int made;
    /** Make every tile a frame needs at once (screenshots and tests), instead of a few a frame. */
    public boolean allTilesNow;

    public MapView(Town town, Platform pf) {
        this.town = town;
        this.pf = pf;
        this.art = new MapArt(town);
        for (int k = 0; k < CACHE; k++) tLevel[k] = -1;
        cx = cy = town.sizeM() / 2;
    }

    static float levelScale(int l) {
        return 0.25f * (1 << l);
    }

    public float minZoom() {
        float s = town.sizeM();
        return Math.min(vw / s, (vh - padTop - padBottom) / s) * 0.98f;
    }

    public void fit() {
        zoom = minZoom();
        cx = town.sizeM() / 2;
        cy = town.sizeM() / 2 - (padTop - padBottom) / 2 / zoom;
    }

    public void clamp() {
        zoom = Math.max(minZoom(), Math.min(MAX_ZOOM, zoom));
        float s = town.sizeM();
        float halfW = vw / 2f / zoom, halfH = vh / 2f / zoom;
        // keep the town on screen: its middle can't leave the view, and a town bigger than the view can't show more
        // than a little margin beyond its edges
        float m = 40;
        float minX = Math.min(s / 2, halfW - m), maxX = Math.max(s / 2, s - halfW + m);
        float minY = Math.min(s / 2, halfH - m - padTop / zoom), maxY = Math.max(s / 2, s - halfH + m + padBottom / zoom);
        cx = Math.max(minX, Math.min(maxX, cx));
        cy = Math.max(minY, Math.min(maxY, cy));
    }

    public float sx(float wx) {
        return (wx - cx) * zoom + vw / 2f;
    }

    public float sy(float wy) {
        return (wy - cy) * zoom + vh / 2f;
    }

    public float wx(float sx) {
        return (sx - vw / 2f) / zoom + cx;
    }

    public float wy(float sy) {
        return (sy - vh / 2f) / zoom + cy;
    }

    public void pan(float dxPx, float dyPx) {
        cx -= dxPx / zoom;
        cy -= dyPx / zoom;
        clamp();
    }

    // ---- motion: a flick keeps the map gliding, and zooms ease to where they're going
    private float velX, velY, zoomTo = -1, zoomAx, zoomAy;

    /** A flick: the map keeps moving at this speed (px a second), slowing down. */
    public void fling(float vxPx, float vyPx) {
        velX = vxPx;
        velY = vyPx;
    }

    /** A finger is down: whatever was moving stops. */
    public void hold() {
        velX = velY = 0;
        zoomTo = -1;
    }

    /** Zooms smoothly to zoom times factor, keeping the point under (px, py) where it is. */
    public void zoomSmooth(float factor, float px, float py) {
        float base = zoomTo > 0 ? zoomTo : zoom;
        zoomTo = Math.max(minZoom(), Math.min(MAX_ZOOM, base * factor));
        zoomAx = px;
        zoomAy = py;
        velX = velY = 0;
    }

    public boolean moving() {
        return velX != 0 || velY != 0 || zoomTo > 0;
    }

    /** Moves the camera on by dt seconds (gliding and easing). */
    public void update(float dt) {
        if (velX != 0 || velY != 0) {
            float ox = cx, oy = cy;
            pan(velX * dt, velY * dt);
            float k = (float) Math.exp(-4.5f * dt);
            velX *= k;
            velY *= k;
            // stopped by an edge, or slow enough: stop
            if (Math.abs(velX) + Math.abs(velY) < 12 || (ox == cx && oy == cy)) velX = velY = 0;
        }
        if (zoomTo > 0) {
            float k = 1 - (float) Math.exp(-14 * dt);
            float z = zoom + (zoomTo - zoom) * k;
            if (Math.abs(zoomTo - z) < zoomTo * 0.002f) z = zoomTo;
            zoomAt(z / zoom, zoomAx, zoomAy);
            if (z == zoomTo) zoomTo = -1;
        }
    }

    /** Zooms by a factor keeping the point under (px, py) where it is. */
    public void zoomAt(float factor, float px, float py) {
        float wx0 = wx(px), wy0 = wy(py);
        zoom *= factor;
        zoom = Math.max(minZoom(), Math.min(MAX_ZOOM, zoom));
        cx = wx0 - (px - vw / 2f) / zoom;
        cy = wy0 - (py - vh / 2f) / zoom;
        clamp();
    }

    // ------------------------------------------------------------------ the map

    public void drawMap(Gfx g, float budgetMs) {
        frame++;
        made = 0;
        long start = System.nanoTime();
        g.color(0xFF2A313B);
        g.fillRect(0, 0, vw, vh);
        int level = 0;
        while (level < LEVELS - 1 && levelScale(level) < zoom * 0.9f) level++;
        float ls = levelScale(level), tileM = TS / ls;
        float x0 = Math.max(0, wx(0)), y0 = Math.max(0, wy(0));
        float x1 = Math.min(town.sizeM(), wx(vw)), y1 = Math.min(town.sizeM(), wy(vh));
        int tx0 = (int) (x0 / tileM), tx1 = (int) (Math.min(town.sizeM() - 0.01f, x1) / tileM);
        int ty0 = (int) (y0 / tileM), ty1 = (int) (Math.min(town.sizeM() - 0.01f, y1) / tileM);
        // the tiles nearest the middle are made first
        int ctx = (int) (cx / tileM), cty = (int) (cy / tileM);
        int maxR = Math.max(Math.max(ctx - tx0, tx1 - ctx), Math.max(cty - ty0, ty1 - cty));
        for (int r = 0; r <= maxR + 1; r++)
            for (int ty2 = cty - r; ty2 <= cty + r; ty2++)
                for (int tx2 = ctx - r; tx2 <= ctx + r; tx2++) {
                    if (Math.max(Math.abs(tx2 - ctx), Math.abs(ty2 - cty)) != r) continue;
                    if (tx2 < tx0 || tx2 > tx1 || ty2 < ty0 || ty2 > ty1) continue;
                    boolean mayMake = allTilesNow || (System.nanoTime() - start) / 1e6 < budgetMs || made == 0;
                    drawTile(g, level, tx2, ty2, mayMake);
                }
        // outside the play area: shaded
        float ex0 = sx(0), ey0 = sy(0), ex1 = sx(town.sizeM()), ey1 = sy(town.sizeM());
        g.color(0xFF2A313B);
        if (ex0 > 0) g.fillRect(0, 0, ex0, vh);
        if (ex1 < vw) g.fillRect(ex1, 0, vw - ex1, vh);
        if (ey0 > 0) g.fillRect(ex0, 0, ex1 - ex0, ey0);
        if (ey1 < vh) g.fillRect(ex0, ey1, ex1 - ex0, vh - ey1);
    }

    private void drawTile(Gfx g, int level, int x, int y, boolean mayMake) {
        int k = find(level, x, y);
        if (k < 0 && mayMake) k = make(level, x, y);
        float ls = levelScale(level), tileM = TS / ls;
        if (k >= 0) {
            tUsed[k] = frame;
            blit(g, k, x * tileM, y * tileM, tileM);
            return;
        }
        // not made yet: a coarser tile stands in for it, cut to this one's square
        for (int l = level - 1; l >= 0; l--) {
            float tm = TS / levelScale(l);
            int px = (int) (x * tileM / tm), py = (int) (y * tileM / tm);
            int c = find(l, px, py);
            if (c < 0) continue;
            tUsed[c] = frame;
            g.save();
            float sx0 = sx(x * tileM), sy0 = sy(y * tileM);
            g.clip((float) Math.floor(sx0), (float) Math.floor(sy0), (float) Math.ceil(tileM * zoom) + 1, (float) Math.ceil(tileM * zoom) + 1);
            blit(g, c, px * tm, py * tm, tm);
            g.restore();
            return;
        }
        g.color(MapArt.GROUND);
        g.fillRect(sx(x * tileM), sy(y * tileM), tileM * zoom + 1, tileM * zoom + 1);
    }

    private void blit(Gfx g, int k, float wx0, float wy0, float sizeM) {
        float x0 = (float) Math.floor(sx(wx0)), y0 = (float) Math.floor(sy(wy0));
        float x1 = (float) Math.ceil(sx(wx0 + sizeM)), y1 = (float) Math.ceil(sy(wy0 + sizeM));
        g.image(img[k], x0, y0, x1 - x0 + 0.5f, y1 - y0 + 0.5f);
    }

    private int find(int level, int x, int y) {
        for (int k = 0; k < CACHE; k++) if (tReady[k] && tLevel[k] == level && tx[k] == x && ty[k] == y && tMode[k] == mode) return k;
        return -1;
    }

    private int make(int level, int x, int y) {
        // the least recently used slot (level 0 tiles are kept: they stand in for everything)
        int slot = -1;
        long oldest = Long.MAX_VALUE;
        for (int k = 0; k < CACHE; k++) {
            if (tLevel[k] < 0) {
                slot = k;
                break;
            }
            if ((tLevel[k] == 0 && tMode[k] == 0) || tUsed[k] == frame) continue;
            if (tUsed[k] < oldest) {
                oldest = tUsed[k];
                slot = k;
            }
        }
        if (slot < 0) return -1;
        if (img[slot] == null) img[slot] = pf.newImage(TS, TS, true);
        float ls = levelScale(level), tileM = TS / ls;
        Gfx tg = img[slot].gfx();
        tg.save();
        tg.scale(ls);
        tg.translate(-x * tileM, -y * tileM);
        art.mode = mode;
        art.draw(tg, x * tileM, y * tileM, (x + 1) * tileM, (y + 1) * tileM, ls);
        tg.restore();
        tMode[slot] = mode;
        tLevel[slot] = level;
        tx[slot] = x;
        ty[slot] = y;
        tReady[slot] = true;
        tUsed[slot] = frame;
        made++;
        return slot;
    }

    /** Makes the overview tiles (level 0), so there's always something to show. */
    public void warm() {
        float tileM = TS / levelScale(0);
        int n = (int) Math.ceil(town.sizeM() / tileM);
        int keep = mode;
        mode = 0;
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) if (find(0, x, y) < 0) make(0, x, y);
        mode = keep;
    }

    public void recycle() {
        for (int k = 0; k < CACHE; k++) {
            if (img[k] != null) img[k].recycle();
            img[k] = null;
            tReady[k] = false;
            tLevel[k] = -1;
        }
        if (heatImg != null) heatImg.recycle();
        heatImg = null;
    }

    // ------------------------------------------------------------------ labels

    private String[] placeNames;

    public void drawLabels(Gfx g, float d) {
        if (zoom > 2.5f) return;
        if (placeNames == null) {
            placeNames = new String[town.places.size()];
            for (int k = 0; k < placeNames.length; k++) {
                ZcmMap.Place p = town.places.get(k);
                boolean big = p.kind == ZcmMap.P_CITY || p.kind == ZcmMap.P_TOWN;
                placeNames[k] = big ? p.name.toUpperCase() : p.name;
            }
        }
        for (int k = 0; k < placeNames.length; k++) {
            ZcmMap.Place p = town.places.get(k);
            boolean big = p.kind == ZcmMap.P_CITY || p.kind == ZcmMap.P_TOWN;
            if (!big && zoom < 0.45f) continue;
            float size = (big ? 14 : 11) * d;
            float x = sx(p.x), y = sy(p.y);
            if (x < -100 || y < -20 || x > vw + 100 || y > vh + 20) continue;
            String s = placeNames[k];
            float wd = g.textWidth(s, size, true);
            g.color(0x22000000);
            g.fillRoundRect(x - wd / 2 - 5 * d, y - size + 1.5f * d, wd + 10 * d, size * 1.35f, 5 * d);
            g.color(0xE6FFFFFF);
            g.fillRoundRect(x - wd / 2 - 5 * d, y - size, wd + 10 * d, size * 1.35f, 5 * d);
            g.color(big ? 0xFF2B3340 : 0xFF5A6474);
            g.text(s, x, y, size, Gfx.ALIGN_CENTER, true);
        }
    }

    // ------------------------------------------------------------------ people

    /**
     * The people's colors (ours): every dot a solid fill inside a dark outline, so it reads on any ground (streets,
     * roofs, water, a haven's tint, a wall). Calm civilians white, the panicked amber, the sheltered (in a haven, or
     * flown out) bright green, zombies a saturated red and bigger, bloaters orange, plated gold, divers cyan, the
     * turning pink, officers blue in a white ring, militia violet in a white ring. The color-blind set (Okabe and
     * Ito) keeps the same lightness steps and the same rings and sizes, so shape tells them apart as well as hue.
     */
    public static final int P_CIV = 0, P_PANIC = 1, P_SHELTER = 2, P_ZOMBIE = 3, P_RIM = 4, P_OFFICER = 5, P_MILITIA = 6,
            P_BLOATER = 7, P_PLATED = 8, P_DIVER = 9, P_TURNING = 10, P_CIV_RIM = 11, P_SHELTER_RIM = 12;
    static final int[] PALETTE = {0xFFFFFFFF, 0xFFFFB627, 0xFF3EE07F, 0xFFFF1E3C, 0xFF240008, 0xFF2F6FED, 0xFF7B4DFF,
            0xFFFF7A00, 0xFFFFD23F, 0xFF12D6E8, 0xFFFF8FA6, 0xFF1C2330, 0xFF06381C};
    static final int[] PALETTE_CB = {0xFFFFFFFF, 0xFFF0E442, 0xFF56B4E9, 0xFFD55E00, 0xFF000000, 0xFF0072B2, 0xFF332288,
            0xFFE69F00, 0xFFF0E442, 0xFFCC79A7, 0xFFCC79A7, 0xFF111111, 0xFF0B2A44};
    public static final int C_ZOMBIE = 0xFFFF1E3C, C_OFFICER = 0xFF2F6FED;
    /** The palette in use. */
    public int[] pal = PALETTE;

    public void colorBlind(boolean on) {
        pal = on ? PALETTE_CB : PALETTE;
    }

    public static int color(boolean cb, int k) {
        return (cb ? PALETTE_CB : PALETTE)[k];
    }

    private static final int GROUPS_N = 11;
    private float[][] dots = new float[GROUPS_N][0];
    private final int[] dn = new int[GROUPS_N];

    /**
     * A person's dot on screen (diameter, pixels): about 3.6 m across, never under 5 dp (a 2.5 dp radius, so a crowd
     * far out still shows, as clusters with one outline), never over 13 dp.
     */
    public float dotSize(float d) {
        return Math.max(5f * d, Math.min(3.6f * zoom, 13 * d));
    }

    /** Draws everyone at their place between the last step and this one (alpha 0..1), above the havens and walls. */
    public void drawAgents(Gfx g, Sim s, float alpha, float d) {
        int n = s.n;
        if (dots[0].length < n * 2) for (int k = 0; k < GROUPS_N; k++) dots[k] = new float[n * 2 + 256];
        for (int k = 0; k < GROUPS_N; k++) dn[k] = 0;
        float half = vw / 2f, halfH = vh / 2f, m = 16 * d;
        for (int i = 0; i < n; i++) {
            byte k = s.kind[i];
            int grp;
            switch (k) {
                case Sim.K_CIV: grp = s.st[i] == Sim.S_SHELTER ? P_SHELTER : s.st[i] == Sim.S_PANIC ? P_PANIC : P_CIV; break;
                case Sim.K_ZOMBIE: {
                    byte mu = s.st[i];
                    grp = mu == Rules.BLOATER ? P_BLOATER : mu == Rules.PLATED ? P_PLATED : mu == Rules.DIVER ? P_DIVER : P_ZOMBIE;
                    break;
                }
                case Sim.K_TURNING: grp = P_TURNING; break;
                case Sim.K_OFFICER: grp = s.st[i] == Sim.R_MILITIA ? P_MILITIA : P_OFFICER; break;
                default: continue;
            }
            float x = s.ox[i] + (s.x[i] - s.ox[i]) * alpha, y = s.oy[i] + (s.y[i] - s.oy[i]) * alpha;
            float px = (x - cx) * zoom + half, py = (y - cy) * zoom + halfH;
            if (px < -m || py < -m || px > vw + m || py > vh + m) continue;
            float[] a = dots[grp];
            a[dn[grp]++] = px;
            a[dn[grp]++] = py;
        }
        float dot = dotSize(d);
        int[] c = pal;
        // civilians: the outline of the whole group first, then the fills, so a crowd reads as one outlined cluster
        for (int grp = P_CIV; grp <= P_SHELTER; grp++) {
            if (dn[grp] == 0) continue;
            g.color(grp == P_SHELTER ? c[P_SHELTER_RIM] : c[P_CIV_RIM]);
            g.dots(dots[grp], dn[grp] / 2, dot + 2.6f * d);
            g.color(c[grp]);
            g.dots(dots[grp], dn[grp] / 2, dot);
        }
        if (dn[P_TURNING] > 0) {
            g.color(c[P_RIM]);
            g.dots(dots[P_TURNING], dn[P_TURNING] / 2, dot + 2.6f * d);
            g.color(c[P_TURNING]);
            g.dots(dots[P_TURNING], dn[P_TURNING] / 2, dot);
        }
        // officers and militia: a dark edge, a white ring, the color
        float unit = dot * 1.15f;
        for (int grp = P_OFFICER; grp <= P_MILITIA; grp++) {
            if (dn[grp] == 0) continue;
            g.color(0xFF1C2330);
            g.dots(dots[grp], dn[grp] / 2, unit + 4.6f * d);
            g.color(0xFFFFFFFF);
            g.dots(dots[grp], dn[grp] / 2, unit + 2.4f * d);
            g.color(c[grp]);
            g.dots(dots[grp], dn[grp] / 2, unit);
        }
        // zombies: bigger, a heavy dark ring, then the fill; mutants bigger still; plated with a gold band
        for (int zi = 0; zi < 4; zi++) {
            int grp = zi == 0 ? P_ZOMBIE : zi == 1 ? P_BLOATER : zi == 2 ? P_DIVER : P_PLATED;
            if (dn[grp] == 0) continue;
            float sz = grp == P_ZOMBIE ? dot * 1.2f : dot * 1.5f;
            g.color(c[P_RIM]);
            g.dots(dots[grp], dn[grp] / 2, sz + 3.2f * d);
            if (grp == P_PLATED) {
                g.color(c[P_PLATED]);
                g.dots(dots[grp], dn[grp] / 2, sz);
                g.color(c[P_RIM]);
                g.dots(dots[grp], dn[grp] / 2, sz * 0.55f);
                continue;
            }
            g.color(c[grp]);
            g.dots(dots[grp], dn[grp] / 2, sz);
        }
    }

    /** How many of a kind of dot were drawn last (tests). */
    int drawn(int grp) {
        return dn[grp] / 2;
    }

    /**
     * What a fight leaves: tracers and muzzle flashes, blasts (rings that grow and fade), bites, the fallen, shells
     * and rockets in flight, fires.
     */
    public void drawEffects(Gfx g, Sim s, float alpha, float d) {
        float t = s.tick - 1 + alpha;
        int fn = Math.min(s.fxN, Sim.FX);
        float tl = Math.max(1, 1.1f * d);
        for (int k = 0; k < fn; k++) {
            int kind = s.fxKind[k];
            float life = kind == Sim.FX_BLAST ? 12 : kind == Sim.FX_DEATH ? 150 : kind == Sim.FX_BITE ? 40 : kind == Sim.FX_SPLASH ? 20 : 3;
            float age = (t - s.fxTick[k]) / life;
            if (age > 1 || age < 0) continue;
            float x0 = sx(s.fxX0[k]), y0 = sy(s.fxY0[k]);
            if (x0 < -200 || y0 < -200 || x0 > vw + 200 || y0 > vh + 200) continue;
            switch (kind) {
                case Sim.FX_BLAST: {
                    float r = Math.max(4 * d, s.fxX1[k] * zoom);
                    boolean fire = ((int) s.fxY1[k] & Sim.FIRE) != 0;
                    g.color(Ui.alpha(fire ? 0xFFFF7A1A : 0xFFFFD27A, 0.55f * (1 - age)));
                    g.fillCircle(x0, y0, r * (0.4f + 0.6f * Ui.easeOut(age)));
                    g.color(Ui.alpha(0xFFFFF4DC, 0.8f * (1 - age)));
                    g.strokeCircle(x0, y0, r * (0.5f + 0.7f * Ui.easeOut(age)), Math.max(1.2f, 2 * d));
                    break;
                }
                case Sim.FX_DEATH: {
                    float a = 0.6f * (1 - age * age), cd = Math.max(2.2f * d, Math.min(1.4f * zoom, 8 * d));
                    g.color(Ui.alpha(s.fxY1[k] == 9 ? 0xFF4A5B70 : 0xFF6E1420, a));
                    g.fillCircle(x0, y0, cd * 0.5f);
                    break;
                }
                case Sim.FX_BITE:
                    g.color(Ui.alpha(pal == PALETTE_CB ? 0xFFE69F00 : 0xFFD7263D, 0.6f * (1 - age)));
                    g.strokeCircle(x0, y0, (2 + 10 * age) * d, tl);
                    break;
                case Sim.FX_SPLASH:
                    g.color(Ui.alpha(0xFFFFFFFF, 0.7f * (1 - age)));
                    g.strokeCircle(x0, y0, (2 + 8 * age) * d, tl);
                    break;
                case Sim.FX_LAUNCH:
                    if (age < 0.6f) {
                        g.color(Ui.alpha(0xFFFFE3A0, 0.9f * (1 - age)));
                        g.fillCircle(x0, y0, 4 * d);
                    }
                    break;
                default: {
                    float x1 = sx(s.fxX1[k]), y1 = sy(s.fxY1[k]);
                    int col = kind == Sim.FX_SNIPE ? 0xFFEAF4FF : kind == Sim.FX_AUTO ? 0xFFFFD34D : kind == Sim.FX_CHOPPER ? 0xFFFFE08A : 0xFFFFB020;
                    g.color(Ui.alpha(col, 0.9f * (1 - age)));
                    g.line(x0, y0, x1, y1, kind == Sim.FX_SNIPE ? tl * 1.4f : tl);
                    if (age < 0.5f) {
                        float f = 1 - age * 2;
                        g.color(Ui.alpha(0xFFFFF6D8, 0.9f * f));
                        g.fillCircle(x0, y0, (kind == Sim.FX_SNIPE ? 4 : 2.6f) * d);
                    }
                }
            }
        }
        // fires
        for (int k = 0; k < s.fiN; k++) {
            float x = sx(s.fiX[k]), y = sy(s.fiY[k]), r = Math.max(5 * d, s.fiR[k] * zoom);
            if (x < -r || y < -r || x > vw + r || y > vh + r) continue;
            float flick = 0.85f + 0.15f * (float) Math.sin(t * 0.9f + k);
            g.color(0x40FF5A1F);
            g.fillCircle(x, y, r * flick);
            g.color(0x55FFB347);
            g.fillCircle(x, y, r * 0.55f * flick);
        }
        // shells in flight: a dot along the arc
        for (int k = 0; k < s.shN; k++) {
            float f = 1 - (s.shT[k] - alpha) / Math.max(1, s.shT0[k]);
            f = Math.max(0, Math.min(1, f));
            float wx = s.shFromX[k] + (s.shX[k] - s.shFromX[k]) * f, wy = s.shFromY[k] + (s.shY[k] - s.shFromY[k]) * f;
            float lift = (float) Math.sin(f * Math.PI) * 18 * d;
            float x = sx(wx), y = sy(wy) - lift;
            if (x < -10 || y < -10 || x > vw + 10 || y > vh + 10) continue;
            g.color(0x66000000);
            g.fillCircle(sx(wx), sy(wy), 1.6f * d);
            g.color(0xFFFFF0C8);
            g.fillCircle(x, y, 2.2f * d);
        }
    }

    // ------------------------------------------------------------------ the infection heat (a fog over the map)

    private GImage heatImg;
    private int heatN;
    private float[] heat, heatNew;
    private int[] heatPx;
    private float heatWait;
    private int heatTick = -1;

    /**
     * Where the zombies are thick: a soft red fog over the map. Worked out on a coarse grid a few times a second from
     * the zombies only (the bitten who haven't turned stay hidden), blurred, eased from the last one so it flows, and
     * drawn as one small picture stretched over the town (the scaling smooths it).
     */
    public void drawHeat(Gfx g, Sim s, float dt) {
        if (heatImg == null) {
            heatN = Math.max(32, Math.min(128, (int) (town.sizeM() / 24)));
            heat = new float[heatN * heatN];
            heatNew = new float[heatN * heatN];
            heatPx = new int[heatN * heatN];
            heatImg = pf.newImage(heatN, heatN, false);
        }
        heatWait -= dt;
        if (heatWait <= 0 && s.tick != heatTick) {
            heatWait = 0.15f;
            heatTick = s.tick;
            heatUpdate(s);
        }
        float x0 = sx(0), y0 = sy(0), sz = town.sizeM() * zoom;
        g.image(heatImg, x0, y0, sz, sz);
    }

    private void heatUpdate(Sim s) {
        int n = heatN;
        float[] a = heatNew;
        for (int i = 0; i < a.length; i++) a[i] = 0;
        float cell = town.sizeM() / n;
        for (int i = 0; i < s.n; i++) {
            if (s.kind[i] != Sim.K_ZOMBIE) continue;
            float gx = s.x[i] / cell - 0.5f, gy = s.y[i] / cell - 0.5f;
            int ix = (int) Math.floor(gx), iy = (int) Math.floor(gy);
            float fx = gx - ix, fy = gy - iy;
            splat(a, n, ix, iy, (1 - fx) * (1 - fy));
            splat(a, n, ix + 1, iy, fx * (1 - fy));
            splat(a, n, ix, iy + 1, (1 - fx) * fy);
            splat(a, n, ix + 1, iy + 1, fx * fy);
        }
        // blurred twice (1-2-1 each way, in place)
        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < n; y++) {
                float prev = a[y * n];
                for (int x = 0; x < n; x++) {
                    float c = a[y * n + x], next = x + 1 < n ? a[y * n + x + 1] : c;
                    a[y * n + x] = (prev + 2 * c + next) * 0.25f;
                    prev = c;
                }
            }
            for (int x = 0; x < n; x++) {
                float prev = a[x];
                for (int y = 0; y < n; y++) {
                    float c = a[y * n + x], next = y + 1 < n ? a[(y + 1) * n + x] : c;
                    a[y * n + x] = (prev + 2 * c + next) * 0.25f;
                    prev = c;
                }
            }
        }
        boolean cb = pal == PALETTE_CB;
        int lo = cb ? 0xFFF0E442 : 0xFFF2A93B, mid = cb ? 0xFFE69F00 : 0xFFE5483B, hi = cb ? 0xFFD55E00 : 0xFF9E1B14;
        for (int i = 0; i < a.length; i++) {
            float v = heat[i] = heat[i] * 0.6f + a[i] * 0.4f;
            float k = 1 - (float) Math.exp(-v * 1.4f);
            if (k < 0.03f) {
                heatPx[i] = 0;
                continue;
            }
            int col = k < 0.5f ? Ui.mix(lo, mid, k * 2) : Ui.mix(mid, hi, (k - 0.5f) * 2);
            heatPx[i] = Ui.alpha(col, Math.min(0.62f, 0.12f + k * 0.6f));
        }
        heatImg.setPixels(heatPx, n, n);
    }

    private static void splat(float[] a, int n, int x, int y, float w) {
        if (x < 0 || y < 0 || x >= n || y >= n) return;
        a[y * n + x] += w;
    }

    /** The heat grid's value under a town point (tests). */
    float heatAt(float wx, float wy) {
        if (heat == null) return 0;
        int x = (int) (wx / town.sizeM() * heatN), y = (int) (wy / town.sizeM() * heatN);
        return x < 0 || y < 0 || x >= heatN || y >= heatN ? 0 : heat[y * heatN + x];
    }
}
