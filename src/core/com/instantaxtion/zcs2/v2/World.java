package com.instantaxtion.zcs2.v2;

import java.io.DataInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The world map where a town is chosen: the land drawn in code from Natural Earth's outline (assets/world/land.bin,
 * made by the desktop's WorldGen; "Made with Natural Earth"), a pin for each town at its place (real towns from their
 * map's latitude and longitude, the made-up US towns at made-up places in states that suit their names), panned and
 * zoomed like the town map, with a glide after a flick. A pin shows the stars won there, or a padlock and what opens
 * it; tapped, a card lists the town's missions and offers a quick game there. Maps without coordinates go in a tray.
 *
 * The projection is equirectangular, its longitude squeezed by cos 35° so the US and Europe look about right.
 */
final class World {
    static final float SQUEEZE = (float) Math.cos(Math.toRadians(35));

    /** A town on the map. */
    static final class Pin {
        String name, region;
        float lat, lon;
        /** A real town's map id, or 0; a made-up town's seed. */
        long mapId, seed;
        final List<Integer> missions = new ArrayList<Integer>();
        boolean located = true;
    }

    /** The made-up mission towns: where they stand (made-up places, in states that suit their names). */
    private static final String[] MADE_UP = {"Cypress Junction", "Cedar Point", "Birch Landing", "Spruce Rapids", "Oak Lake"};
    private static final float[][] MADE_UP_AT = {{32.6f, -83.6f}, {31.6f, -97.4f}, {46.6f, -94.2f}, {47.5f, -110.5f}, {44.1f, -122.6f}};
    private static final String[] MADE_UP_STATE = {"Georgia, USA", "Texas, USA", "Minnesota, USA", "Montana, USA", "Oregon, USA"};


    private static short[][] land;

    final List<Pin> pins = new ArrayList<Pin>();
    /** The pin picked (its card is open), or -1. */
    int sel = -1;
    private float selAt;

    // the camera: the middle (degrees) and the zoom (px a degree of latitude)
    float cx = -55, cy = 44, zoom = 3;
    int vw = 1, vh = 1;
    float padTop, padBottom;
    private boolean fitted;
    private float velX, velY, zoomTo = -1, zoomAx, zoomAy;
    private float[] pts = new float[512];

    World(Platform pf) {
        loadLand(pf);
        build();
    }

    static synchronized void loadLand(Platform pf) {
        if (land != null) return;
        try {
            DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(pf.openAsset("world/land.bin")));
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (!new String(magic, "US-ASCII").equals("ZCWL") || in.readInt() != 1) throw new java.io.IOException("not a land file");
            short[][] r = new short[in.readInt()][];
            for (int k = 0; k < r.length; k++) {
                r[k] = new short[in.readShort() * 2];
                for (int j = 0; j < r[k].length; j++) r[k][j] = in.readShort();
            }
            in.close();
            land = r;
        } catch (Exception e) {
            land = new short[0][]; // no outline: the pins on the sea still work
        }
    }

    static int rings() {
        return land == null ? 0 : land.length;
    }

    /** The pins: every bundled or imported map, and the made-up towns of the missions. */
    private void build() {
        List<Missions.Mission> all = Missions.all();
        for (Maps.Entry e : Maps.list()) {
            Pin p = new Pin();
            p.name = e.name;
            p.region = e.region;
            p.mapId = e.id;
            p.located = e.lat != 0 || e.lon != 0;
            p.lat = (float) e.lat;
            p.lon = (float) e.lon;
            for (int k = 0; k < all.size(); k++) {
                Missions.Mission m = all.get(k);
                if (m.mapName != null && e.name.startsWith(m.mapName)) p.missions.add(k);
            }
            pins.add(p);
        }
        for (int k = 0; k < all.size(); k++) {
            Missions.Mission m = all.get(k);
            if (m.mapName != null) continue;
            Pin p = null;
            for (Pin q : pins) if (q.mapId == 0 && q.name.equals(m.town)) p = q;
            if (p == null) {
                p = new Pin();
                p.name = m.town;
                p.seed = m.base.genSeed;
                int i = -1;
                for (int j = 0; j < MADE_UP.length; j++) if (MADE_UP[j].equals(m.town)) i = j;
                if (i >= 0) {
                    p.lat = MADE_UP_AT[i][0];
                    p.lon = MADE_UP_AT[i][1];
                    p.region = MADE_UP_STATE[i] + " (made up)";
                } else {
                    // somewhere in the middle of the US, by its name
                    int h = m.town.hashCode();
                    p.lat = 35 + (h & 7);
                    p.lon = -100 + ((h >>> 3) & 15);
                    p.region = "USA (made up)";
                }
                pins.add(p);
            }
            p.missions.add(k);
        }
    }

    // ------------------------------------------------------------------ the camera

    float sx(float lon) {
        return (lon - cx) * zoom * SQUEEZE + vw / 2f;
    }

    float sy(float lat) {
        return (cy - lat) * zoom + (vh + padTop - padBottom) / 2f;
    }

    float minZoom() {
        return vw / (300f * SQUEEZE);
    }

    float maxZoom(float d) {
        return 60 * d;
    }

    void fit(float d) {
        // every town in view, with a margin
        float x0 = 1e9f, x1 = -1e9f, y0 = 1e9f, y1 = -1e9f;
        for (Pin p : pins) {
            if (!p.located || p.lon > -40) continue; // the Americas first: Europe is a swipe (or a tap on its chip) away
            x0 = Math.min(x0, p.lon);
            x1 = Math.max(x1, p.lon);
            y0 = Math.min(y0, p.lat);
            y1 = Math.max(y1, p.lat);
        }
        if (x1 < x0) {
            x0 = -125;
            x1 = 15;
            y0 = 30;
            y1 = 55;
        }
        float spanLon = x1 - x0 + 16, spanLat = y1 - y0 + 16;
        zoom = Math.min(vw / (spanLon * SQUEEZE), (vh - padTop - padBottom) / spanLat);
        cx = (x0 + x1) / 2;
        cy = (y0 + y1) / 2 + 2;
        fitted = true;
    }

    void clamp(float d) {
        zoom = Math.max(minZoom(), Math.min(maxZoom(d), zoom));
        cx = Math.max(-170, Math.min(170, cx));
        cy = Math.max(-55, Math.min(75, cy));
    }

    void pan(float dx, float dy) {
        cx -= dx / (zoom * SQUEEZE);
        cy += dy / zoom;
        clamp(1);
    }

    void zoomAt(float f, float px, float py, float d) {
        float lon = (px - vw / 2f) / (zoom * SQUEEZE) + cx, lat = cy - (py - (vh + padTop - padBottom) / 2f) / zoom;
        zoom = Math.max(minZoom(), Math.min(maxZoom(d), zoom * f));
        cx = lon - (px - vw / 2f) / (zoom * SQUEEZE);
        cy = lat + (py - (vh + padTop - padBottom) / 2f) / zoom;
        clamp(d);
    }

    void hold() {
        velX = velY = 0;
        zoomTo = -1;
    }

    void fling(float vx, float vy) {
        velX = vx;
        velY = vy;
    }

    void zoomSmooth(float f, float px, float py, float d) {
        zoomTo = Math.max(minZoom(), Math.min(maxZoom(d), (zoomTo > 0 ? zoomTo : zoom) * f));
        zoomAx = px;
        zoomAy = py;
    }

    /** Runs any glide or zoom to its end (screenshots). */
    void finish(float d) {
        for (int k = 0; k < 600 && moving(); k++) update(1 / 60f, d);
    }

    boolean moving() {
        return velX != 0 || velY != 0 || zoomTo > 0;
    }

    void update(float dt, float d) {
        if (velX != 0 || velY != 0) {
            pan(velX * dt, velY * dt);
            float k = (float) Math.exp(-4.5f * dt);
            velX *= k;
            velY *= k;
            if (Math.abs(velX) + Math.abs(velY) < 12) velX = velY = 0;
        }
        if (zoomTo > 0) {
            float z = zoom + (zoomTo - zoom) * (1 - (float) Math.exp(-14 * dt));
            if (Math.abs(zoomTo - z) < zoomTo * 0.002f) z = zoomTo;
            zoomAt(z / zoom, zoomAx, zoomAy, d);
            if (z == zoomTo) zoomTo = -1;
        }
    }

    // ------------------------------------------------------------------ drawing

    /** How a pin stands: its stars and the most there are, whether anything there is open, and why not. */
    static int[] standing(Pin p, Progress pr) {
        int st = 0, open = 0;
        for (int k : p.missions) {
            st += pr.stars(Missions.all().get(k).id);
            if (pr.missionUnlocked(k)) open++;
        }
        boolean quick = p.mapId == 0 || pr.townUnlocked(p.name);
        return new int[]{st, p.missions.size() * 3, open, quick && (p.mapId != 0 || open > 0) ? 1 : 0};
    }

    /** Is anything at this pin open to play (a mission, or a quick game)? */
    static boolean open(Pin p, Progress pr) {
        int[] s = standing(p, pr);
        return s[2] > 0 || s[3] > 0;
    }

    /** What opens a locked pin. */
    static String requirement(Pin p) {
        if (p.missions.isEmpty()) return "";
        int k = p.missions.get(0);
        return k == 0 ? "" : "Win " + Missions.all().get(k - 1).title + " to unlock";
    }

    void draw(Ui ui, Gfx g, Game game, float time, float dt) {
        float d = ui.d;
        vw = ui.w;
        vh = ui.h;
        if (!fitted) fit(d);
        update(dt, d);
        g.color(0xFF0B1522);
        g.fillRect(0, 0, ui.w, ui.h);
        // the graticule, every 15 degrees
        g.color(0x10FFFFFF);
        float lw = Math.max(1, 0.8f * d);
        for (int lon = -180; lon <= 180; lon += 15) g.line(sx(lon), sy(85), sx(lon), sy(-85), lw);
        for (int lat = -75; lat <= 75; lat += 15) g.line(sx(-180), sy(lat), sx(180), sy(lat), lw);
        // the land: a shadow, the land, its coast
        if (land != null) {
            for (int pass = 0; pass < 3; pass++) {
                for (short[] r : land) {
                    int n = r.length / 2;
                    if (pts.length < n * 2 + 2) pts = new float[n * 2 + 64];
                    float x0 = 1e9f, x1 = -1e9f, y0 = 1e9f, y1 = -1e9f;
                    float oy = pass == 0 ? 2.5f * d : 0;
                    for (int k = 0; k < n; k++) {
                        float x = sx(r[k * 2] / 100f), y = sy(r[k * 2 + 1] / 100f) + oy;
                        pts[k * 2] = x;
                        pts[k * 2 + 1] = y;
                        x0 = Math.min(x0, x);
                        x1 = Math.max(x1, x);
                        y0 = Math.min(y0, y);
                        y1 = Math.max(y1, y);
                    }
                    if (x1 < 0 || y1 < 0 || x0 > vw || y0 > vh) continue;
                    if (pass == 0) {
                        g.color(0xFF070E17);
                        g.fillPoly(pts, n);
                    } else if (pass == 1) {
                        g.color(0xFF22324A);
                        g.fillPoly(pts, n);
                    } else {
                        pts[n * 2] = pts[0];
                        pts[n * 2 + 1] = pts[1];
                        g.color(0xFF3A5576);
                        g.polyline(pts, n + 1, Math.max(1, 1.2f * d));
                    }
                }
            }
        }
        // the pins, the open ones on top; then their labels, as many as fit without covering each other (the
        // picked one first, then the open ones): zoomed in, they all show
        Progress pr = game.progress;
        int n = pins.size();
        if (placed.length < n * 8) placed = new float[n * 8 + 16];
        placedN = 0;
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < n; i++) {
                Pin p = pins.get(i);
                if (!p.located) continue;
                boolean open = open(p, pr);
                if (open != (pass == 1)) continue;
                drawPin(ui, g, p, i, open, standing(p, pr), time);
            }
        for (int pass = 0; pass < 3; pass++)
            for (int i = 0; i < n; i++) {
                Pin p = pins.get(i);
                if (!p.located) continue;
                boolean open = open(p, pr);
                if (pass == 0 ? i != sel : i == sel || open != (pass == 1)) continue;
                drawLabel(ui, g, p, open, standing(p, pr));
            }
        g.color(0x99FFFFFF);
        g.text("Made with Natural Earth", 10 * d, ui.h - ui.bottom - (sel >= 0 ? 0 : 8 * d) - 6 * d, 10 * d, Gfx.ALIGN_LEFT, false);
        edgeChips(ui, g);
    }

    private final long[] chipKey = new long[4];
    private final String[] chipText = new String[4];
    private final float[] chipR = new float[16];
    private int chipsN;

    /** Towns out of sight: a chip at that edge of the map with their names, and an arrow; a tap goes there. */
    private void edgeChips(Ui ui, Gfx g) {
        float d = ui.d, top = padTop, bottom = vh - padBottom;
        chipsN = 0;
        for (int side = 0; side < 4; side++) {
            long key = 0;
            int first = -1, count = 0;
            float sum = 0;
            for (int i = 0; i < pins.size() && i < 63; i++) {
                Pin p = pins.get(i);
                if (!p.located) continue;
                float x = sx(p.lon), y = sy(p.lat);
                int s = x < 0 ? 0 : x > vw ? 1 : y < top ? 2 : y > bottom ? 3 : -1;
                if (s != side) continue;
                key |= 1L << i;
                if (first < 0) first = i;
                count++;
                sum += side < 2 ? y : x;
            }
            if (count == 0) continue;
            if (chipText[side] == null || chipKey[side] != key) {
                chipKey[side] = key;
                StringBuilder b = new StringBuilder();
                int shown = 0;
                for (int i = 0; i < pins.size() && i < 63; i++)
                    if ((key & (1L << i)) != 0 && shown < 2) {
                        if (shown++ > 0) b.append(", ");
                        b.append(pins.get(i).name);
                    }
                if (count > 2) b.append(" +").append(count - 2);
                chipText[side] = b.toString();
            }
            String s = chipText[side];
            float ts = 12, h = 32 * d, room = vw * 0.6f;
            float size = ui.fit(s, ts, true, room - 40 * d);
            s = ui.ellipsize(s, size, true, room - 40 * d);
            float w = ui.tw(s, size, true) + 40 * d;
            float avg = sum / count, x, y;
            if (side < 2) {
                y = Math.max(top + 30 * d, Math.min(bottom - 30 * d, avg)) - h / 2;
                x = side == 0 ? 10 * d : vw - w - 10 * d;
            } else {
                x = Math.max(10 * d, Math.min(vw - w - 10 * d, avg - w / 2));
                y = side == 2 ? top + 10 * d : bottom - h - 26 * d;
            }
            // clear of the chips already placed (two edges meet at a corner)
            for (int tries = 0; tries < 8; tries++) {
                int hit = -1;
                for (int k = 0; k < chipsN && hit < 0; k++)
                    if (x < chipR[k * 4 + 2] + 6 * d && x + w + 6 * d > chipR[k * 4] && y < chipR[k * 4 + 3] + 6 * d && y + h + 6 * d > chipR[k * 4 + 1]) hit = k;
                if (hit < 0) break;
                if (side < 2) y = chipR[hit * 4 + 3] + 8 * d;
                else if (side == 2) y = chipR[hit * 4 + 3] + 8 * d;
                else y = chipR[hit * 4 + 1] - h - 8 * d;
            }
            chipR[chipsN * 4] = x;
            chipR[chipsN * 4 + 1] = y;
            chipR[chipsN * 4 + 2] = x + w;
            chipR[chipsN * 4 + 3] = y + h;
            chipsN++;
            ui.shadow(x, y, w, h, h / 2, 1);
            g.color(0xF21C2330);
            g.fillRoundRect(x, y, w, h, h / 2);
            g.color(Ui.STAR);
            float ax = side == 0 ? x + 16 * d : x + w - 16 * d, ay = y + h / 2;
            float[] t = TRI;
            float a = 5.5f * d;
            float ux = side == 0 ? -1 : side == 1 ? 1 : 0, uy = side == 2 ? -1 : side == 3 ? 1 : 0;
            t[0] = ax + ux * a;
            t[1] = ay + uy * a;
            t[2] = ax - ux * a * 0.6f - uy * a * 0.8f;
            t[3] = ay - uy * a * 0.6f + ux * a * 0.8f;
            t[4] = ax - ux * a * 0.6f + uy * a * 0.8f;
            t[5] = ay - uy * a * 0.6f - ux * a * 0.8f;
            g.fillPoly(t, 3);
            ui.box(x, x + w);
            ui.text(s, side == 0 ? x + 30 * d : x + 12 * d, ay + 4.5f * d * ui.textScale, size, 0xFFFFFFFF, Gfx.ALIGN_LEFT, true);
            ui.unbox();
            ui.hit(x, y - 6 * d, w, h + 12 * d, Game.A_PIN, first);
        }
    }


    private void drawPin(Ui ui, Gfx g, Pin p, int i, boolean open, int[] st, float time) {
        float d = ui.d;
        float x = sx(p.lon), y = sy(p.lat);
        if (x < -60 || y < -40 || x > vw + 60 || y > vh + 60) return;
        float r = 11 * d, hy = y - r - 7 * d;
        int c = !open ? 0xFF5D6877 : st[0] == st[1] && st[1] > 0 ? Ui.STAR : st[0] > 0 ? Ui.GREEN : Ui.ACCENT;
        if (i == sel) {
            float ph = (time - selAt) * 1.4f % 1;
            g.color(Ui.alpha(c, 0.6f * (1 - ph)));
            g.strokeCircle(x, y, (6 + 26 * ph) * d, 2.5f * d);
        }
        // a dot where it is, and the marker standing over it
        g.color(0x66000000);
        g.fillCircle(x, y + 1 * d, 4 * d);
        g.color(c);
        g.fillCircle(x, y, 3 * d);
        float[] t = TRI;
        t[0] = x - r * 0.62f;
        t[1] = hy + r * 0.55f;
        t[2] = x + r * 0.62f;
        t[3] = hy + r * 0.55f;
        t[4] = x;
        t[5] = y - 3 * d;
        g.color(0xFFFFFFFF);
        g.fillCircle(x, hy, r + 2 * d);
        g.fillPoly(t, 3);
        g.color(c);
        g.fillCircle(x, hy, r);
        if (!open) Ui.lock(g, x, hy, 4.5f * d, 0xFFE3E6EA);
        else if (st[1] > 0) {
            ui.star(x, hy, 6.5f * d, true, c == Ui.STAR ? 0xFF1C2330 : 0xFFFFFFFF);
        } else Icons.draw(g, Icons.MAP, x, hy, r * 1.2f, 0xFFFFFFFF, d);
        ui.hit(x - 22 * d, hy - 20 * d, 44 * d, y - hy + 28 * d, Game.A_PIN, i);
        // labels keep off the markers
        placed[placedN * 4] = x - r - 2 * d;
        placed[placedN * 4 + 1] = hy - r - 2 * d;
        placed[placedN * 4 + 2] = x + r + 2 * d;
        placed[placedN * 4 + 3] = y;
        placedN++;
    }

    private float[] placed = new float[64];
    private int placedN;

    /** A pin's name and its stars (or what opens it), under it, if there's room. */
    private void drawLabel(Ui ui, Gfx g, Pin p, boolean open, int[] st) {
        float d = ui.d;
        float x = sx(p.lon), y = sy(p.lat);
        if (x < -100 || y < -40 || x > vw + 100 || y > vh + 60) return;
        String label = p.name;
        float ts = 11.5f * d * ui.textScale;
        float w = g.textWidth(label, ts, true);
        String sub = !open ? requirement(p) : st[1] > 0 ? st[0] + " of " + st[1] + " stars" : "quick game";
        float ss = 10 * d * ui.textScale, sw = g.textWidth(sub, ss, false);
        float bw = Math.max(w, sw) + 12 * d, by = y + 5 * d, bh = ts + ss + 10 * d;
        for (int k = 0; k < placedN; k++) {
            float[] q = placed;
            if (x - bw / 2 < q[k * 4 + 2] && x + bw / 2 > q[k * 4] && by < q[k * 4 + 3] && by + bh > q[k * 4 + 1]) return;
        }
        placed[placedN * 4] = x - bw / 2;
        placed[placedN * 4 + 1] = by;
        placed[placedN * 4 + 2] = x + bw / 2;
        placed[placedN * 4 + 3] = by + bh;
        placedN++;
        g.color(0xCC0E131A);
        g.fillRoundRect(x - bw / 2, by, bw, ts + ss + 10 * d, 6 * d);
        g.color(open ? 0xFFFFFFFF : 0xFFAEB8C4);
        g.text(label, x, by + ts + 2 * d, ts, Gfx.ALIGN_CENTER, true);
        g.color(open ? (st[0] > 0 ? Ui.STAR : Ui.MUTED) : Ui.LOCKED);
        g.text(sub, x, by + ts + ss + 5 * d, ss, Gfx.ALIGN_CENTER, false);
    }

    private static final float[] TRI = new float[6];

    void select(int i, float time) {
        sel = i;
        selAt = time;
        if (i >= 0) {
            // bring it into view above the card
            Pin p = pins.get(i);
            float y = sy(p.lat), x = sx(p.lon);
            float top = padTop + 40, bottom = vh * 0.45f;
            if (y < top || y > bottom || x < 30 || x > vw - 30) {
                velX = (vw / 2f - x) * 4.2f;
                velY = ((top + bottom) / 2 - y) * 4.2f;
            }
        }
    }
}
