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
    private final int[] tLevel = new int[CACHE], tx = new int[CACHE], ty = new int[CACHE];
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
        for (int k = 0; k < CACHE; k++) if (tReady[k] && tLevel[k] == level && tx[k] == x && ty[k] == y) return k;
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
            if (tLevel[k] == 0 || tUsed[k] == frame) continue;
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
        art.draw(tg, x * tileM, y * tileM, (x + 1) * tileM, (y + 1) * tileM, ls);
        tg.restore();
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
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) if (find(0, x, y) < 0) make(0, x, y);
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

    public static final int C_CIV = 0xFF37414F, C_FLEE = 0xFF6A5ACD, C_ZOMBIE = 0xFFE23B2E, C_POLICE = 0xFF2563EB,
            C_ARMY = 0xFF2F855A, C_SNIPER = 0xFF7C3AED, C_QUEUE = 0xFF0E7490;
    /**
     * The people's colors: the usual ones, and a color-blind-safe set (from Okabe and Ito's palette: the infected
     * orange with a heavy black ring, the healthy dark gray and sky blue, units blue and bluish green), told apart by
     * lightness and the ring as well as by hue.
     */
    static final int[] PALETTE = {C_CIV, C_FLEE, C_QUEUE, C_ZOMBIE, 0xFF8E1B12, C_POLICE, C_ARMY, C_SNIPER};
    static final int[] PALETTE_CB = {0xFF3D3D3D, 0xFF56B4E9, 0xFFCC79A7, 0xFFE69F00, 0xFF111111, 0xFF0072B2, 0xFF009E73, 0xFF7C3AED};
    public static final int P_CIV = 0, P_FLEE = 1, P_QUEUE = 2, P_ZOMBIE = 3, P_ZOMBIE_RING = 4, P_POLICE = 5, P_ARMY = 6,
            P_SNIPER = 7;
    /** The palette in use. */
    public int[] pal = PALETTE;

    public void colorBlind(boolean on) {
        pal = on ? PALETTE_CB : PALETTE;
    }

    public static int color(boolean cb, int k) {
        return (cb ? PALETTE_CB : PALETTE)[k];
    }

    private float[] dCiv = new float[0], dFlee = new float[0], dZ = new float[0], dP = new float[0], dA = new float[0],
            dS = new float[0], dQ = new float[0];

    /** Draws everyone at their place between the last step and this one (alpha 0..1). */
    public void drawAgents(Gfx g, Sim s, float alpha, float d) {
        int n = s.n;
        if (dCiv.length < n * 2) {
            dCiv = new float[n * 2 + 256];
            dFlee = new float[n * 2 + 256];
            dZ = new float[n * 2 + 256];
            dP = new float[n * 2 + 256];
            dA = new float[n * 2 + 256];
            dS = new float[n * 2 + 256];
            dQ = new float[n * 2 + 256];
        }
        int nc = 0, nf = 0, nz = 0, np = 0, na = 0, ns = 0, nq = 0;
        float half = vw / 2f, halfH = vh / 2f, m = 8;
        for (int i = 0; i < n; i++) {
            byte k = s.kind[i];
            if (k == Sim.NONE) continue;
            float x = s.px[i] + (s.x[i] - s.px[i]) * alpha, y = s.py[i] + (s.y[i] - s.py[i]) * alpha;
            float px = (x - cx) * zoom + half, py = (y - cy) * zoom + halfH;
            if (px < -m || py < -m || px > vw + m || py > vh + m) continue;
            switch (k) {
                case Sim.CIV:
                    if (s.state[i] == Sim.CALM) {
                        dCiv[nc++] = px;
                        dCiv[nc++] = py;
                    } else if (s.state[i] == Sim.QUEUE) {
                        dQ[nq++] = px;
                        dQ[nq++] = py;
                    } else {
                        dFlee[nf++] = px;
                        dFlee[nf++] = py;
                    }
                    break;
                case Sim.ZOMBIE:
                    dZ[nz++] = px;
                    dZ[nz++] = py;
                    break;
                case Sim.POLICE:
                    dP[np++] = px;
                    dP[np++] = py;
                    break;
                case Sim.SNIPER:
                    dS[ns++] = px;
                    dS[ns++] = py;
                    break;
                default:
                    dA[na++] = px;
                    dA[na++] = py;
            }
        }
        float dot = Math.max(2.6f * d, Math.min(3.0f * zoom, 12 * d));
        int[] c = pal;
        boolean cb = pal == PALETTE_CB;
        // a soft shadow under everyone when zoomed in (they stand on the map, not in it)
        if (zoom > 1.6f) {
            float sh = Math.min(1.5f * d, dot * 0.25f);
            g.color(0x26000000);
            shift(dCiv, nc, sh);
            g.dots(dCiv, nc / 2, dot * 1.15f);
            shift(dCiv, nc, -sh);
            shift(dFlee, nf, sh);
            g.dots(dFlee, nf / 2, dot * 1.15f);
            shift(dFlee, nf, -sh);
            shift(dZ, nz, sh);
            g.dots(dZ, nz / 2, dot * 1.3f);
            shift(dZ, nz, -sh);
        }
        if (nc > 0) {
            g.color(c[P_CIV]);
            g.dots(dCiv, nc / 2, dot);
        }
        if (nf > 0) {
            g.color(c[P_FLEE]);
            g.dots(dFlee, nf / 2, dot);
        }
        if (nq > 0) {
            g.color(c[P_QUEUE]);
            g.dots(dQ, nq / 2, dot);
        }
        float unit = dot * 1.35f;
        if (np > 0) {
            g.color(0xFFFFFFFF);
            g.dots(dP, np / 2, unit + 2.5f * d);
            g.color(c[P_POLICE]);
            g.dots(dP, np / 2, unit);
        }
        if (na > 0) {
            g.color(0xFFFFFFFF);
            g.dots(dA, na / 2, unit + 2.5f * d);
            g.color(c[P_ARMY]);
            g.dots(dA, na / 2, unit);
        }
        if (ns > 0) {
            g.color(0xFFFFFFFF);
            g.dots(dS, ns / 2, unit + 2.5f * d);
            g.color(c[P_SNIPER]);
            g.dots(dS, ns / 2, unit);
        }
        if (nz > 0) {
            g.color(c[P_ZOMBIE_RING]);
            g.dots(dZ, nz / 2, dot + (cb ? 2.6f : 1.5f) * d);
            g.color(c[P_ZOMBIE]);
            g.dots(dZ, nz / 2, dot);
        }
    }

    private static void shift(float[] a, int n, float by) {
        for (int i = 0; i < n; i++) a[i] += by;
    }

    /**
     * What a fight leaves: blood where zombies fell and small rings where bites landed (both fading over half a minute
     * of game time), tracers, and a flash at the muzzle of each shot.
     */
    public void drawEffects(Gfx g, Sim s, float alpha, float d) {
        float t = s.tick - 1 + alpha;
        int cn = Math.min(s.corpseN, Sim.CORPSES);
        float cd = Math.max(2.5f * d, Math.min(1.6f * zoom, 10 * d));
        for (int k = 0; k < cn; k++) {
            float age = (t - s.corpseTick[k]) / (Sim.TICKS_PER_SECOND * 40f);
            if (age > 1 || age < 0) continue;
            float x = sx(s.corpseX[k]), y = sy(s.corpseY[k]);
            if (x < -12 || y < -12 || x > vw + 12 || y > vh + 12) continue;
            float a = 0.75f * (1 - age * age);
            // a splat: a blot and two drops, placed by its slot (the same every frame)
            int h = k * 0x9E3779B1;
            float ox = ((h >>> 8) & 15) / 15f - 0.5f, oy = ((h >>> 12) & 15) / 15f - 0.5f;
            g.color(Ui.alpha(0xFF7A1C16, a));
            g.fillCircle(x, y, cd * 0.55f);
            g.color(Ui.alpha(0xFF9B2A20, a * 0.8f));
            g.fillCircle(x + ox * cd * 1.3f, y + oy * cd * 1.3f, cd * 0.28f);
            g.fillCircle(x - oy * cd * 1.1f, y + ox * cd * 1.1f, cd * 0.2f);
        }
        int mn = Math.min(s.markN, Sim.MARKS);
        int bite = pal == PALETTE_CB ? 0xFFE69F00 : 0xFFB0302A;
        float lw = Math.max(1, 1.1f * d);
        for (int k = 0; k < mn; k++) {
            if (s.markType[k] != Sim.MARK_BITE) continue;
            float age = (t - s.markTick[k]) / (Sim.TICKS_PER_SECOND * 30f);
            if (age > 1 || age < 0) continue;
            float x = sx(s.markX[k]), y = sy(s.markY[k]);
            if (x < -12 || y < -12 || x > vw + 12 || y > vh + 12) continue;
            g.color(Ui.alpha(bite, 0.55f * (1 - age)));
            g.strokeCircle(x, y, cd * (0.5f + 0.8f * Math.min(1, age * 6)), lw);
        }
        int fn = Math.min(s.fxN, Sim.FX);
        float tl = Math.max(1, 1.2f * d);
        for (int k = 0; k < fn; k++) {
            float age = (t - s.fxTick[k]) / 3f;
            if (age > 1 || age < 0) continue;
            float x0 = sx(s.fxX0[k]), y0 = sy(s.fxY0[k]);
            if (x0 < -60 || y0 < -60 || x0 > vw + 60 || y0 > vh + 60) continue;
            float x1 = sx(s.fxX1[k]), y1 = sy(s.fxY1[k]);
            g.color(Ui.alpha(0xFFFFB020, 0.9f * (1 - age)));
            g.line(x0, y0, x1, y1, tl);
            if (age < 0.5f) {
                // the muzzle flash: a glow and a hot core, a little way toward the target
                float dx = x1 - x0, dy = y1 - y0, l = (float) Math.sqrt(dx * dx + dy * dy) + 0.001f;
                float fx = x0 + dx / l * 2.5f * d, fy = y0 + dy / l * 2.5f * d;
                float f = 1 - age * 2, r = (s.fxKind[k] == Sim.SNIPER ? 5 : s.fxKind[k] == Sim.ARMY ? 4 : 3.2f) * d;
                g.color(Ui.alpha(0xFFFFC24A, 0.45f * f));
                g.fillCircle(fx, fy, r * 1.8f);
                g.color(Ui.alpha(0xFFFFF6D8, 0.95f * f));
                g.fillCircle(fx, fy, r * 0.7f);
            }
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
            if (s.kind[i] != Sim.ZOMBIE) continue;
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
