package com.instantaxtion.zcs2;

/**
 * Draws the boats of an island country at every zoom: the ferries' ways over the water, their terminals (the pier,
 * the ramp, the queue of cars and people on foot), the ferries themselves (a hull with a bow, the superstructure, cars
 * on the deck, a wake, navigation lights and lit windows at night), the small boats of the marinas and the coast
 * guard's cutters. A boat is never smaller than a few dp on the screen, so it can be seen and tapped from the country
 * view down to a street.
 */
public final class BoatPainter {
    private BoatPainter() {
    }

    /** One metre in px (a kilometre is 250 tiles of 16 px). */
    static final float M = 4f;

    /** The ways over the water: a fine dashed curve (red where the ferry is held), for a map with or without a game. */
    static void routes(Gfx g, Camera cam, WorldView v, Nation nat, Ferries fe, float x0, float y0, float x1, float y1) {
        float z = cam.zoom, dp = v.dp;
        float dash = Math.max(4 * dp, 120 * z), lw = Math.max(1.1f * dp, 6 * z);
        for (int i = 0; i < nat.ferryRoutes.size(); i++) {
            float[] r = fe != null ? fe.route(i) : nat.ferryRoutes.get(i);
            if (!near(r, x0, y0, x1, y1)) continue;
            boolean held = fe != null && fe.stopped(i);
            g.color(held ? 0xA0D05040 : fe != null && fe.reroute[i] >= 0 ? 0xA0F0C040 : 0x90E8F0F4);
            float acc = 0;
            for (int k = 0; k + 3 < r.length; k += 2) {
                float ax = cam.toScreenX(r[k]), ay = cam.toScreenY(r[k + 1]), bx = cam.toScreenX(r[k + 2]), by = cam.toScreenY(r[k + 3]);
                float sl = (float) Math.hypot(bx - ax, by - ay);
                if (sl < 0.01f) continue;
                // dashes carried on from one segment to the next
                float d = 0;
                while (d < sl) {
                    float ph = (acc + d) % (dash * 2);
                    float run = ph < dash ? dash - ph : dash * 2 - ph;
                    float e = Math.min(sl, d + run);
                    if (ph < dash) g.line(ax + (bx - ax) * d / sl, ay + (by - ay) * d / sl, ax + (bx - ax) * e / sl, ay + (by - ay) * e / sl, lw);
                    d = e + 0.01f;
                }
                acc += sl;
            }
        }
    }

    private static boolean near(float[] r, float x0, float y0, float x1, float y1) {
        float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
        for (int k = 0; k + 1 < r.length; k += 2) {
            a = Math.min(a, r[k]);
            b = Math.min(b, r[k + 1]);
            c = Math.max(c, r[k]);
            d = Math.max(d, r[k + 1]);
        }
        return c >= x0 && a <= x1 && d >= y0 && b <= y1;
    }

    /** A map alone (no game): each ferry on its way by the clock, so the preview and the country picture show them. */
    static void ghosts(Gfx g, Camera cam, WorldView v, Nation nat, float time, float x0, float y0, float x1, float y1) {
        routes(g, cam, v, nat, null, x0, y0, x1, y1);
        for (int i = 0; i < nat.ferryRoutes.size(); i++) {
            float[] r = nat.ferryRoutes.get(i);
            if (!near(r, x0, y0, x1, y1)) continue;
            float len = Sea.length(r), c = Math.max(30, len / 260), tt = (time + i * 23.7f) % (2 * c + 60);
            boolean back = tt >= c + 30;
            float u = tt < c ? tt / c : tt < c + 30 ? 1 : tt < 2 * c + 30 ? (tt - c - 30) / c : 1;
            if (back) u = 1 - Math.min(1, u);
            float s = u * u * (3 - 2 * u);
            float[] p = Sea.at(r, s * len);
            float hx = back ? -p[2] : p[2], hy = back ? -p[3] : p[3];
            boolean moving = tt < c || tt >= c + 30 && tt < 2 * c + 30;
            ferry(g, cam, v, p[0], p[1], hx, hy, moving, false, 0.5f, 1, 0, 0);
        }
    }

    /** Everything afloat in a game: routes, terminals, small boats, cutters, ferries. */
    static void draw(Gfx g, Camera cam, WorldView v, Ferries fe) {
        World w = fe.w;
        Nation nat = w.r.nation;
        float x0 = cam.x0() - 600, y0 = cam.y0() - 600, x1 = cam.x1() + 600, y1 = cam.y1() + 600;
        float dark = Math.max(0, Math.min(1, (0.6f - w.daylight()) / 0.4f));
        float z = cam.zoom;
        // marinas: pontoons with their berths
        if (z > 0.02f)
            for (float[] m : nat.marinas) {
                if (m[0] < x0 || m[0] > x1 || m[1] < y0 || m[1] > y1) continue;
                float sx = cam.toScreenX(m[0]), sy = cam.toScreenY(m[1]);
                float len = m[3] * 46 * z, lw = Math.max(1 * v.dp, 8 * z);
                g.color(shade(0xFF9A8466, dark));
                g.line(sx - len * 0.6f, sy - 20 * z, sx + len * 0.6f, sy - 20 * z, lw * 1.4f);
                for (int k = 0; k <= (int) m[3] / 2; k++) {
                    float px = sx - len * 0.5f + k * len / Math.max(1, (int) m[3] / 2);
                    g.line(px, sy - 20 * z, px, sy + 70 * z, lw);
                }
            }
        // terminals: the ramp at the pier's end, the queues behind
        for (int i = 0; i < fe.count(); i++) {
            float[] r = fe.route(i);
            for (int e = 0; e < 2; e++) {
                float px = e == 0 ? r[0] : r[r.length - 2], py = e == 0 ? r[1] : r[r.length - 1];
                if (px < x0 || px > x1 || py < y0 || py > y1) continue;
                terminal(g, cam, v, fe, i, e, px, py, dark);
            }
        }
        // small boats
        for (int k = 0; k < fe.boats.size(); k++) {
            Ferries.Boat b = fe.boats.get(k);
            float[] p = fe.boatAt(b);
            if (p == null || p[0] < x0 || p[0] > x1 || p[1] < y0 || p[1] > y1) continue;
            boolean moving = b.state == Ferries.B_FISHING || b.state == Ferries.B_FLEEING;
            int hull = b.state == Ferries.B_ADRIFT ? 0xFF6E6A60 : b.kind == 1 ? 0xFFD8783A : 0xFFF4F4F0;
            int cabin = b.kind == 1 ? 0xFF2E4E6E : b.state == Ferries.B_FLEEING ? 0xFFC03A30 : 0xFF3E6E9E;
            boat(g, cam, v, p[0], p[1], p[2], p[3], b.kind == 1 ? 14 : 10, hull, cabin, moving, dark, b.state == Ferries.B_ADRIFT, 6f);
        }
        // the coast guard
        for (float[] c : fe.cutters) {
            if (c[0] < x0 || c[0] > x1 || c[1] < y0 || c[1] > y1) continue;
            boat(g, cam, v, c[0], c[1], c[2], c[3], 48, 0xFFE8E8E4, 0xFFC8302A, true, dark, false, 6);
            if (fe.blockade || dark > 0.3f) {
                // the blue light
                if (((int) (v.time * 3)) % 2 == 0) {
                    g.color(0xE04080FF);
                    g.fillCircle(cam.toScreenX(c[0]), cam.toScreenY(c[1]), Math.max(2.2f * v.dp, 10 * z));
                }
            }
        }
        // the ferries
        for (int i = 0; i < fe.count(); i++) {
            if (fe.phase[i] == Ferries.SUNK && fe.dead[i] == 0 && fe.people[i] == 0) {
                // a wreck: just the mast showing (until it's gone from the charts)
                float[] p = fe.position(i);
                if (p[0] < x0 || p[0] > x1 || p[1] < y0 || p[1] > y1) continue;
                g.color(0x80303030);
                g.fillCircle(cam.toScreenX(p[0]), cam.toScreenY(p[1]), Math.max(2 * v.dp, 30 * z));
                continue;
            }
            float[] p = fe.position(i);
            if (p[0] < x0 || p[0] > x1 || p[1] < y0 || p[1] > y1) continue;
            float load = Math.min(1, (fe.people[i] + fe.inf[i] + fe.dead[i]) / (float) Math.max(1, fe.capacity()));
            float carLoad = Math.min(1, fe.cars[i] / (float) Math.max(1, fe.carCapacity()));
            ferry(g, cam, v, p[0], p[1], p[2], p[3], p[4] == 0, fe.phase[i] == Ferries.DRIFTING, load, carLoad, dark, fe.dead[i]);
        }
    }

    /** The ramp and the queue at ferry i's end e. */
    private static void terminal(Gfx g, Camera cam, WorldView v, Ferries fe, int i, int e, float px, float py, float dark) {
        float z = cam.zoom;
        if (z < 0.03f) {
            // from far off a terminal is a mark on the shore
            g.color(0xFFF0F0E8);
            g.fillCircle(cam.toScreenX(px), cam.toScreenY(py), 2.2f * v.dp);
            return;
        }
        float[] r = fe.route(i);
        float[] q = Sea.at(r, e == 0 ? 60 : Sea.length(r) - 60);
        float ux = q[0] - px, uy = q[1] - py, ul = (float) Math.hypot(ux, uy);
        if (ul < 1e-3f) return;
        ux /= ul;
        uy /= ul;
        // the ramp: a link span from the pier's end out to the ship's bow door
        float sx = cam.toScreenX(px), sy = cam.toScreenY(py);
        g.color(shade(0xFF7A7C80, dark));
        g.line(sx, sy, sx + ux * 60 * z, sy + uy * 60 * z, Math.max(1.5f * v.dp, 40 * z));
        // the queue on the landward side: lanes of cars, people on foot beside them
        int k = i * 2 + e, nc = Math.min(60, fe.qCars[k]), np = Math.min(80, fe.qPeople[k] / 8);
        if (z < 0.06f) return;
        float bx = px - ux * 440, by = py - uy * 440; // (the marshalling yard behind the pier root, on the land)
        float vx = -uy, vy = ux;
        for (int c = 0; c < nc; c++) {
            int lane = c % 4, row = c / 4;
            float cx = bx - ux * row * 80 + vx * (lane - 1.5f) * 44, cy = by - uy * row * 80 + vy * (lane - 1.5f) * 44;
            int col = CAR[Rng.hashInt(i, c, e, CAR.length)];
            carRect(g, cam, cx, cy, ux, uy, shade(col, dark), v.dp);
        }
        g.color(shade(0xFF303438, dark));
        for (int p = 0; p < np; p++) {
            float cx = bx - ux * (p / 3) * 26 + vx * (110 + (p % 3) * 18), cy = by - uy * (p / 3) * 26 + vy * (110 + (p % 3) * 18);
            g.fillCircle(cam.toScreenX(cx), cam.toScreenY(cy), Math.max(0.8f * v.dp, 6 * z));
        }
    }

    static final int[] CAR = {0xFFB03A30, 0xFF2E5A9C, 0xFFE8E8E4, 0xFF303438, 0xFF8A8C90, 0xFF4E7A3A, 0xFFD8B040};

    private static void carRect(Gfx g, Camera cam, float x, float y, float ux, float uy, int col, float dp) {
        float z = cam.zoom, L = 18 * M * z * 0.5f, B = 8 * M * z * 0.5f;
        float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
        float[] p = {sx + ux * L - uy * B, sy + uy * L + ux * B, sx + ux * L + uy * B, sy + uy * L - ux * B, sx - ux * L + uy * B, sy - uy * L - ux * B,
                sx - ux * L - uy * B, sy - uy * L + ux * B};
        g.color(col);
        g.fillPoly(p, 4);
    }

    /**
     * A ferry at (x, y) heading (hx, hy): about 110 m (never under 12 dp on the screen), a white hull with a pointed
     * bow and a square stern, a dark band, the bridge forward, cars on the deck by its load, a wake when under way and
     * its lights at night (red to port, green to starboard, the masthead white, the windows lit).
     */
    static void ferry(Gfx g, Camera cam, WorldView v, float x, float y, float hx, float hy, boolean moving, boolean adrift, float load, float carLoad, float dark, int dead) {
        float hl = (float) Math.hypot(hx, hy);
        if (hl < 1e-4f) {
            hx = 1;
            hy = 0;
        } else {
            hx /= hl;
            hy /= hl;
        }
        float z = cam.zoom, dp = v.dp;
        float L = Math.max(17 * dp, 110 * M * z), B = L * 0.24f;
        float sx = cam.toScreenX(x), sy = cam.toScreenY(y);
        float px = -hy, py = hx; // (to starboard on the screen)
        if (moving && !adrift) {
            // the wake: a churned stern trail and two arms of the V fanning out behind
            for (int k = 0; k < 4; k++) {
                float a = 0.45f - k * 0.1f, back = L * (0.6f + k * 0.45f), spread = B * (0.5f + k * 0.55f);
                g.color(((int) (a * 255) << 24) | 0xFFFFFF);
                float cx = sx - hx * back, cy = sy - hy * back;
                g.line(sx - hx * L * 0.5f, sy - hy * L * 0.5f, cx, cy, B * (0.7f - k * 0.1f));
                g.line(cx + px * spread, cy + py * spread, sx - hx * (back - L * 0.45f) + px * spread * 0.55f, sy - hy * (back - L * 0.45f) + py * spread * 0.55f, Math.max(0.8f * dp, B * 0.12f));
                g.line(cx - px * spread, cy - py * spread, sx - hx * (back - L * 0.45f) - px * spread * 0.55f, sy - hy * (back - L * 0.45f) - py * spread * 0.55f, Math.max(0.8f * dp, B * 0.12f));
            }
        }
        float[] hull = shape(sx, sy, hx, hy, px, py, L, B);
        // the outline, then the hull
        g.color(0xC0101418);
        float[] out = shape(sx, sy, hx, hy, px, py, L + 2 * dp, B + 2 * dp);
        g.fillPoly(out, out.length / 2);
        g.color(shade(adrift ? 0xFF8A8880 : 0xFFF2F2EE, dark));
        g.fillPoly(hull, hull.length / 2);
        // the car deck: cars by the load, else the deck's grey
        float dl = L * 0.7f, db = B * 0.62f;
        g.color(shade(0xFF6A6E74, dark));
        g.line(sx - hx * dl * 0.5f, sy - hy * dl * 0.5f, sx + hx * dl * 0.3f, sy + hy * dl * 0.3f, db);
        if (L > 30 * dp) {
            int nc = Math.round(carLoad * 16);
            for (int c = 0; c < nc; c++) {
                int lane = c % 3, row = c / 3;
                float cx = sx - hx * dl * (0.45f - row * 0.14f) + px * (lane - 1) * db * 0.32f, cy = sy - hy * dl * (0.45f - row * 0.14f) + py * (lane - 1) * db * 0.32f;
                g.color(shade(CAR[c % CAR.length], dark));
                g.line(cx - hx * dl * 0.05f, cy - hy * dl * 0.05f, cx + hx * dl * 0.05f, cy + hy * dl * 0.05f, db * 0.24f);
            }
        }
        // the superstructure: the bridge forward, the funnel
        g.color(shade(adrift ? 0xFF9A9890 : 0xFFFFFFFF, dark));
        g.line(sx + hx * L * 0.12f, sy + hy * L * 0.12f, sx + hx * L * 0.3f, sy + hy * L * 0.3f, B * 0.8f);
        g.color(shade(dead > 0 ? 0xFF7A2A26 : 0xFF2E5A8C, dark));
        g.line(sx + hx * L * 0.27f, sy + hy * L * 0.27f, sx + hx * L * 0.31f, sy + hy * L * 0.31f, B * 0.8f);
        g.color(shade(0xFFC8302A, dark));
        g.fillCircle(sx - hx * L * 0.05f, sy - hy * L * 0.05f, B * 0.16f);
        // people on the upper deck, by the load (from close by)
        if (L > 60 * dp && load > 0) {
            g.color(shade(dead > 0 ? 0xFF7A8A5A : 0xFF303438, dark));
            int np = Math.round(load * 24);
            for (int p2 = 0; p2 < np; p2++) {
                float u = 0.1f + (p2 % 8) * 0.025f, s2 = ((p2 / 8) - 1) * 0.28f;
                g.fillCircle(sx + hx * L * u + px * B * s2, sy + hy * L * u + py * B * s2, Math.max(0.7f * dp, B * 0.05f));
            }
        }
        if (dark > 0.05f) {
            float a = Math.min(1, dark * 1.4f);
            float lr = Math.max(1.6f * dp, B * 0.13f);
            if (!adrift) {
                // port red, starboard green, the masthead white, the windows' warm glow
                g.color(MapPainter.alpha(0xFFFF3030, a));
                g.fillCircle(sx + hx * L * 0.22f - px * B * 0.55f, sy + hy * L * 0.22f - py * B * 0.55f, lr);
                g.color(MapPainter.alpha(0xFF30FF60, a));
                g.fillCircle(sx + hx * L * 0.22f + px * B * 0.55f, sy + hy * L * 0.22f + py * B * 0.55f, lr);
                g.color(MapPainter.alpha(0xFFFFFFF0, a));
                g.fillCircle(sx + hx * L * 0.3f, sy + hy * L * 0.3f, lr);
                g.color(MapPainter.alpha(0x90FFD070, a));
                g.line(sx - hx * L * 0.3f + px * B * 0.42f, sy - hy * L * 0.3f + py * B * 0.42f, sx + hx * L * 0.25f + px * B * 0.42f, sy + hy * L * 0.25f + py * B * 0.42f,
                        Math.max(0.8f * dp, B * 0.08f));
                g.line(sx - hx * L * 0.3f - px * B * 0.42f, sy - hy * L * 0.3f - py * B * 0.42f, sx + hx * L * 0.25f - px * B * 0.42f, sy + hy * L * 0.25f - py * B * 0.42f,
                        Math.max(0.8f * dp, B * 0.08f));
            }
        }
    }

    /** A hull outline: pointed bow at +L/2, the beam held to a square stern. */
    private static float[] shape(float sx, float sy, float hx, float hy, float px, float py, float L, float B) {
        float[] u = {0.5f, 0.36f, 0.18f, -0.44f, -0.5f, -0.5f, -0.44f, 0.18f, 0.36f};
        float[] s = {0, 0.32f, 0.5f, 0.5f, 0.42f, -0.42f, -0.5f, -0.5f, -0.32f};
        float[] o = new float[u.length * 2];
        for (int k = 0; k < u.length; k++) {
            o[k * 2] = sx + hx * L * u[k] + px * B * s[k];
            o[k * 2 + 1] = sy + hy * L * u[k] + py * B * s[k];
        }
        return o;
    }

    /** A small boat: len metres (never under minDp), its hull and cabin colours, a wake when under way, lights at night. */
    static void boat(Gfx g, Camera cam, WorldView v, float x, float y, float hx, float hy, float len, int hullCol, int cabin, boolean moving, float dark, boolean adrift,
                     float minDp) {
        float hl = (float) Math.hypot(hx, hy);
        if (hl < 1e-4f) {
            hx = 0;
            hy = 1;
        } else {
            hx /= hl;
            hy /= hl;
        }
        float z = cam.zoom, dp = v.dp;
        float L = Math.max(minDp * dp, len * M * z), B = L * 0.36f;
        float sx = cam.toScreenX(x), sy = cam.toScreenY(y), px = -hy, py = hx;
        if (moving && !adrift) {
            g.color(0x50FFFFFF);
            g.line(sx - hx * L * 0.5f, sy - hy * L * 0.5f, sx - hx * L * 2.4f, sy - hy * L * 2.4f, B * 0.7f);
            g.color(0x30FFFFFF);
            g.line(sx - hx * L * 0.5f, sy - hy * L * 0.5f, sx - hx * L * 2.2f + px * B * 1.6f, sy - hy * L * 2.2f + py * B * 1.6f, Math.max(0.6f * dp, B * 0.15f));
            g.line(sx - hx * L * 0.5f, sy - hy * L * 0.5f, sx - hx * L * 2.2f - px * B * 1.6f, sy - hy * L * 2.2f - py * B * 1.6f, Math.max(0.6f * dp, B * 0.15f));
        }
        float[] out = shape(sx, sy, hx, hy, px, py, L + 1.4f * dp, B + 1.4f * dp);
        g.color(0xB0101418);
        g.fillPoly(out, out.length / 2);
        float[] hull = shape(sx, sy, hx, hy, px, py, L, B);
        g.color(shade(hullCol, dark));
        g.fillPoly(hull, hull.length / 2);
        g.color(shade(cabin, dark));
        g.line(sx - hx * L * 0.1f, sy - hy * L * 0.1f, sx + hx * L * 0.12f, sy + hy * L * 0.12f, B * 0.55f);
        if (dark > 0.05f && !adrift) {
            float a = Math.min(1, dark * 1.4f), lr = Math.max(1.1f * dp, B * 0.16f);
            g.color(MapPainter.alpha(0xFFFF3030, a));
            g.fillCircle(sx + hx * L * 0.2f - px * B * 0.4f, sy + hy * L * 0.2f - py * B * 0.4f, lr);
            g.color(MapPainter.alpha(0xFF30FF60, a));
            g.fillCircle(sx + hx * L * 0.2f + px * B * 0.4f, sy + hy * L * 0.2f + py * B * 0.4f, lr);
            g.color(MapPainter.alpha(0xFFFFFFF0, a));
            g.fillCircle(sx, sy, lr);
        }
    }

    /** A colour darkened for the night (the boats are drawn over the night shade). */
    static int shade(int c, float dark) {
        if (dark <= 0) return c;
        float f = 1 - dark * 0.62f;
        int r = (int) (((c >> 16) & 255) * f), gg = (int) (((c >> 8) & 255) * f), b = (int) ((c & 255) * (f + dark * 0.12f));
        return (c & 0xFF000000) | (Math.min(255, r) << 16) | (Math.min(255, gg) << 8) | Math.min(255, b);
    }
}
