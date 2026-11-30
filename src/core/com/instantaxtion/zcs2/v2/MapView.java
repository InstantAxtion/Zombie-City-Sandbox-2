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
    }

    // ------------------------------------------------------------------ labels

    public void drawLabels(Gfx g, float d) {
        if (zoom > 2.5f) return;
        for (ZcmMap.Place p : town.places) {
            boolean big = p.kind == ZcmMap.P_CITY || p.kind == ZcmMap.P_TOWN;
            if (!big && zoom < 0.45f) continue;
            float size = (big ? 14 : 11) * d;
            float x = sx(p.x), y = sy(p.y);
            if (x < -100 || y < -20 || x > vw + 100 || y > vh + 20) continue;
            String s = big ? p.name.toUpperCase() : p.name;
            g.color(0xCCFFFFFF);
            float wd = g.textWidth(s, size, true);
            g.fillRoundRect(x - wd / 2 - 5 * d, y - size, wd + 10 * d, size * 1.35f, 4 * d);
            g.color(big ? 0xFF2B3340 : 0xFF5A6474);
            g.text(s, x, y, size, Gfx.ALIGN_CENTER, true);
        }
    }

    // ------------------------------------------------------------------ people

    public static final int C_CIV = 0xFF37414F, C_FLEE = 0xFF6A5ACD, C_ZOMBIE = 0xFFE23B2E, C_POLICE = 0xFF2563EB,
            C_ARMY = 0xFF2F855A, C_SNIPER = 0xFF7C3AED, C_QUEUE = 0xFF0E7490;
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
        if (nc > 0) {
            g.color(C_CIV);
            g.dots(dCiv, nc / 2, dot);
        }
        if (nf > 0) {
            g.color(C_FLEE);
            g.dots(dFlee, nf / 2, dot);
        }
        if (nq > 0) {
            g.color(C_QUEUE);
            g.dots(dQ, nq / 2, dot);
        }
        float unit = dot * 1.35f;
        if (np > 0) {
            g.color(0xFFFFFFFF);
            g.dots(dP, np / 2, unit + 2.5f * d);
            g.color(C_POLICE);
            g.dots(dP, np / 2, unit);
        }
        if (na > 0) {
            g.color(0xFFFFFFFF);
            g.dots(dA, na / 2, unit + 2.5f * d);
            g.color(C_ARMY);
            g.dots(dA, na / 2, unit);
        }
        if (ns > 0) {
            g.color(0xFFFFFFFF);
            g.dots(dS, ns / 2, unit + 2.5f * d);
            g.color(C_SNIPER);
            g.dots(dS, ns / 2, unit);
        }
        if (nz > 0) {
            g.color(0xFF8E1B12);
            g.dots(dZ, nz / 2, dot + 1.5f * d);
            g.color(C_ZOMBIE);
            g.dots(dZ, nz / 2, dot);
        }
    }

    /** Gunfire (fading lines) and the fallen (fading gray marks). */
    public void drawEffects(Gfx g, Sim s, float alpha, float d) {
        float t = s.tick - 1 + alpha;
        int cn = Math.min(s.corpseN, Sim.CORPSES);
        float cd = Math.max(2.5f * d, Math.min(1.4f * zoom, 9 * d));
        for (int k = 0; k < cn; k++) {
            float age = (t - s.corpseTick[k]) / (Sim.TICKS_PER_SECOND * 30f);
            if (age > 1 || age < 0) continue;
            float x = sx(s.corpseX[k]), y = sy(s.corpseY[k]);
            if (x < -10 || y < -10 || x > vw + 10 || y > vh + 10) continue;
            g.color(Ui.alpha(0xFF8A8F98, 0.7f * (1 - age)));
            g.fillCircle(x, y, cd / 2);
        }
        int fn = Math.min(s.fxN, Sim.FX);
        for (int k = 0; k < fn; k++) {
            float age = (t - s.fxTick[k]) / 3f;
            if (age > 1 || age < 0) continue;
            g.color(Ui.alpha(0xFFFFB020, 0.9f * (1 - age)));
            g.line(sx(s.fxX0[k]), sy(s.fxY0[k]), sx(s.fxX1[k]), sy(s.fxY1[k]), Math.max(1, 1.2f * d));
        }
    }
}
