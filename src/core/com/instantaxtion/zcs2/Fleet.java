package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The vehicles that don't just drive the roads (content.ini kind): boats that go only on water (routed over it,
 * never touching land), trains you send along the railways (an armoured train with troops and guns, an evacuation
 * train that loads a station's people and takes them to a safe city), self-propelled guns that deploy and shell an
 * area, armoured bulldozers and engineer vehicles that clear wrecks and rubble and build barricades and walls, and
 * attack jets flown on strafing runs. Each is an ordinary vehicle (Vehicles) whose movement and work this module
 * carries on: its orders come through Actions and Orders (recorded, so a replay is exact) and its jobs are saved here.
 * A game with none of these vehicles is exactly as before: nothing here runs without a job.
 */
public final class Fleet extends Module {
    /** A job: what a vehicle was told to do, where, and how far along it is. */
    public static final class Job {
        public int v, uid, kind, phase, squad = -1, people, dest = -1, shots;
        public float x, y, x2, y2, t, pd;
        /** The way it follows (px points), for boats and trains. */
        public float[] path;
        public boolean said;
    }

    public final List<Job> jobs = new ArrayList<Job>();
    /** People aboard evacuation trains (counted in the population's ledger). */
    private long aboardN;

    public Fleet(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "fleet";
    }

    // ------------------------------------------------------------------ what a vehicle is

    public static boolean special(Content.VType t) {
        return t.boat || t.rail || t.kind.equals("artillery") || t.kind.equals("dozer") || t.kind.equals("engineer") || t.kind.equals("strafe");
    }

    public Job job(int v) {
        for (int k = 0; k < jobs.size(); k++) {
            Job j = jobs.get(k);
            if (j.v == v && j.uid == w.veh.uid[v]) return j;
        }
        return null;
    }

    void drop(int v) {
        for (int k = jobs.size() - 1; k >= 0; k--) if (jobs.get(k).v == v) jobs.remove(k);
    }

    /** The orders the Orders tool offers for this kind of vehicle (Orders.VO_* and their names), or null for the usual ones. */
    public static int[] ordersFor(Content.VType t) {
        if (t.boat) return t.seats >= 6 ? new int[]{Orders.VO_GO, Orders.VO_PATROL, Orders.VO_ATTACK, Orders.VO_LAND, Orders.VO_RESCUE, Orders.VO_BLOCK, Orders.VO_RETURN}
                : new int[]{Orders.VO_GO, Orders.VO_PATROL, Orders.VO_ATTACK, Orders.VO_LAND, Orders.VO_BLOCK, Orders.VO_RETURN};
        if (t.rail) return t.seats > 0 ? new int[]{Orders.VO_GO, Orders.VO_LAND, Orders.VO_RETURN} : new int[]{Orders.VO_GO, Orders.VO_EVACTRAIN, Orders.VO_RETURN};
        if (t.kind.equals("artillery")) return new int[]{Orders.VO_GO, Orders.VO_FIRE, Orders.VO_RETURN};
        if (t.kind.equals("dozer")) return new int[]{Orders.VO_GO, Orders.VO_CLEAR, Orders.VO_BARRICADE, Orders.VO_RETURN};
        if (t.kind.equals("engineer")) return new int[]{Orders.VO_GO, Orders.VO_CLEAR, Orders.VO_WALL, Orders.VO_BARRICADE, Orders.VO_RETURN};
        if (t.kind.equals("strafe")) return new int[]{Orders.VO_GO, Orders.VO_ORBIT, Orders.VO_STRAFE, Orders.VO_RETURN};
        return null;
    }

    // ------------------------------------------------------------------ water

    /** Water a boat can be on (the open water, and under a bridge). */
    public boolean wet(float x, float y) {
        Nation n = w.r.nation;
        if (n != null) {
            int cx = (int) (x / Tile.SIZE) / Nation.CELL, cy = (int) (y / Tile.SIZE) / Nation.CELL;
            return Sea.water(n, cx, cy);
        }
        float m = w.r.px();
        if (x < 0 || y < 0 || x >= m || y >= m) return false;
        int t = w.r.tileAtPx(x, y);
        return Tile.water(t) || t == Tile.BRIDGE;
    }

    /** The boat's hull is all on water: its middle and its bow and stern. */
    public boolean hullWet(float x, float y, float h, float L) {
        float c = (float) Math.cos(h) * L * 0.42f, s = (float) Math.sin(h) * L * 0.42f;
        return wet(x, y) && wet(x + c, y + s) && wet(x - c, y - s);
    }

    private byte[] cellOk;
    private int cw;

    /** Coarse cells of 2 x 2 tiles all on water, worked out once (region maps; a nation's sea has its own, Sea). */
    private boolean ok(int cx, int cy) {
        if (cellOk == null) {
            cw = w.r.W / 2;
            cellOk = new byte[cw * cw];
            for (int y = 0; y < cw; y++)
                for (int x = 0; x < cw; x++) {
                    boolean all = true;
                    for (int dy = 0; dy < 2 && all; dy++)
                        for (int dx = 0; dx < 2 && all; dx++) {
                            int t = w.r.t(x * 2 + dx, y * 2 + dy);
                            all = Tile.water(t) || t == Tile.BRIDGE;
                        }
                    cellOk[y * cw + x] = (byte) (all ? 1 : 0);
                }
        }
        return cx >= 0 && cy >= 0 && cx < cw && cy < cw && cellOk[cy * cw + cx] != 0;
    }

    /** The middle and a margin round a point are water (a line a boat can steer along). */
    private boolean roomy(float x, float y) {
        return wet(x, y) && wet(x + 14, y) && wet(x - 14, y) && wet(x, y + 14) && wet(x, y - 14);
    }

    private boolean clearLine(float ax, float ay, float bx, float by) {
        float d = (float) Math.hypot(bx - ax, by - ay);
        int n = (int) (d / 8) + 1;
        for (int i = 0; i <= n; i++) if (!roomy(ax + (bx - ax) * i / n, ay + (by - ay) * i / n)) return false;
        return true;
    }

    /** The nearest point on water a boat can reach near (x, y) within r px, or null. */
    public float[] nearestWater(float x, float y, float r) {
        Nation n = w.r.nation;
        if (n != null) {
            int[] c = Sea.nearestWater(n, x / Tile.SIZE, y / Tile.SIZE, Math.max(1, (int) (r / (Nation.CELL * Tile.SIZE))));
            return c == null ? null : new float[]{(c[0] + 0.5f) * Nation.CELL * Tile.SIZE, (c[1] + 0.5f) * Nation.CELL * Tile.SIZE};
        }
        int R = (int) (r / 32) + 1, x0 = (int) (x / 32), y0 = (int) (y / 32);
        float bd = Float.MAX_VALUE;
        float[] best = null;
        for (int dy = -R; dy <= R; dy++)
            for (int dx = -R; dx <= R; dx++) {
                if (!ok(x0 + dx, y0 + dy)) continue;
                float px = (x0 + dx) * 32 + 16, py = (y0 + dy) * 32 + 16;
                float d = (px - x) * (px - x) + (py - y) * (py - y);
                if (d < bd && roomy(px, py) && w.r.tileAtPx(px, py) != Tile.BRIDGE) {
                    bd = d;
                    best = new float[]{px, py};
                }
            }
        return best;
    }

    /** A way over the water (px points) from (ax, ay) to near (bx, by), or null if the water doesn't join them. */
    public float[] waterRoute(float ax, float ay, float bx, float by) {
        Nation n = w.r.nation;
        if (n != null) {
            float[] r = Sea.route(n, ax, ay, bx, by);
            if (r == null) return null;
            float[] p = new float[r.length + 2];
            p[0] = ax;
            p[1] = ay;
            System.arraycopy(r, 0, p, 2, r.length);
            return p;
        }
        float[] goal = nearestWater(bx, by, 1400);
        if (goal == null) return null;
        int sx = (int) (ax / 32), sy = (int) (ay / 32), gx = (int) (goal[0] / 32), gy = (int) (goal[1] / 32);
        if (!ok(sx, sy)) {
            float[] s = nearestWater(ax, ay, 200);
            if (s == null) return null;
            sx = (int) (s[0] / 32);
            sy = (int) (s[1] / 32);
        }
        int m = 220;
        int x0 = Math.max(0, Math.min(sx, gx) - m), x1 = Math.min(cw - 1, Math.max(sx, gx) + m);
        int y0 = Math.max(0, Math.min(sy, gy) - m), y1 = Math.min(cw - 1, Math.max(sy, gy) + m);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1, nb = bw * bh;
        float[] g = new float[nb];
        java.util.Arrays.fill(g, Float.MAX_VALUE);
        int[] from = new int[nb];
        boolean[] done = new boolean[nb];
        int[] heap = new int[nb + 1];
        float[] hk = new float[nb + 1];
        int hs = 0;
        int start = (sy - y0) * bw + sx - x0, gl = (gy - y0) * bw + gx - x0;
        g[start] = 0;
        from[start] = start;
        heap[hs] = start;
        hk[hs++] = 0;
        boolean found = false;
        while (hs > 0) {
            int c = heap[0];
            hs--;
            if (hs > 0) {
                int lc = heap[hs];
                float lk = hk[hs];
                int i = 0;
                while (true) {
                    int l = i * 2 + 1;
                    if (l >= hs) break;
                    if (l + 1 < hs && hk[l + 1] < hk[l]) l++;
                    if (hk[l] >= lk) break;
                    heap[i] = heap[l];
                    hk[i] = hk[l];
                    i = l;
                }
                heap[i] = lc;
                hk[i] = lk;
            }
            if (done[c]) continue;
            done[c] = true;
            if (c == gl) {
                found = true;
                break;
            }
            int cx = c % bw, cy = c / bw;
            for (int k = 0; k < 8; k++) {
                int dx = k < 3 ? -1 : k < 5 ? 0 : 1, dy = k == 0 || k == 3 || k == 5 ? -1 : k == 1 || k == 6 ? 0 : 1;
                if (k == 4 && false) continue;
                int nx = cx + dx, ny = cy + dy;
                if (nx < 0 || ny < 0 || nx >= bw || ny >= bh) continue;
                if (!ok(nx + x0, ny + y0)) continue;
                // no cutting a corner of land
                if (dx != 0 && dy != 0 && (!ok(cx + dx + x0, cy + y0) || !ok(cx + x0, cy + dy + y0))) continue;
                int nc = ny * bw + nx;
                if (done[nc]) continue;
                float ng = g[c] + (dx != 0 && dy != 0 ? 1.4142f : 1f);
                if (ng >= g[nc]) continue;
                g[nc] = ng;
                from[nc] = c;
                float hx = Math.abs(nx - (gx - x0)), hy = Math.abs(ny - (gy - y0));
                float key = ng + Math.max(hx, hy) + 0.4142f * Math.min(hx, hy);
                int i = hs++;
                while (i > 0) {
                    int p = (i - 1) / 2;
                    if (hk[p] <= key) break;
                    heap[i] = heap[p];
                    hk[i] = hk[p];
                    i = p;
                }
                heap[i] = nc;
                hk[i] = key;
            }
        }
        if (!found) return null;
        // the cells back from the goal, then pulled straight where the water leaves room
        List<float[]> cells = new ArrayList<float[]>();
        for (int c = gl; ; c = from[c]) {
            cells.add(new float[]{(c % bw + x0) * 32 + 16, (c / bw + y0) * 32 + 16});
            if (c == start) break;
        }
        java.util.Collections.reverse(cells);
        List<float[]> out = new ArrayList<float[]>();
        out.add(new float[]{ax, ay});
        float cx = ax, cy = ay;
        int i = 0;
        while (i < cells.size()) {
            int best = i;
            for (int k = Math.min(cells.size() - 1, i + 60); k > i; k--)
                if (clearLine(cx, cy, cells.get(k)[0], cells.get(k)[1])) {
                    best = k;
                    break;
                }
            float[] p = cells.get(best);
            out.add(p);
            cx = p[0];
            cy = p[1];
            i = best + 1;
        }
        float[] p = new float[out.size() * 2];
        for (int k = 0; k < out.size(); k++) {
            p[k * 2] = out.get(k)[0];
            p[k * 2 + 1] = out.get(k)[1];
        }
        return p;
    }

    // ------------------------------------------------------------------ rails

    private float[] railPath(int[] nodes, float fromX, float fromY) {
        RoadGraph g = w.r.rails;
        float[] p = new float[nodes.length * 2 + 2];
        p[0] = fromX;
        p[1] = fromY;
        for (int k = 0; k < nodes.length; k++) {
            p[k * 2 + 2] = g.nx[nodes[k]];
            p[k * 2 + 3] = g.ny[nodes[k]];
        }
        return p;
    }

    /** The railway station nearest (x, y) within r px, or null. */
    public Region.Facility stationNear(float x, float y, float r) {
        Region.Facility best = null;
        float bd = r * r;
        for (Region.Facility f : w.r.facilities) {
            if (f.kind != Region.F_STATION || f.railNode < 0 || f.railNode >= w.r.rails.nodeCount) continue;
            float px = w.r.rails.nx[f.railNode], py = w.r.rails.ny[f.railNode];
            float d = (px - x) * (px - x) + (py - y) * (py - y);
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    private float[] trainRoute(int v, float tx, float ty) {
        RoadGraph g = w.r.rails;
        if (g == null || g.nodeCount < 2 || g.adjStart == null) return null;
        Vehicles vh = w.veh;
        int a = g.nearestNode(vh.x[v], vh.y[v], 3000);
        Region.Facility st = stationNear(tx, ty, 2500);
        int b = st != null ? st.railNode : g.nearestNode(tx, ty, 2500);
        if (a < 0 || b < 0) return null;
        if (a == b) return new float[]{vh.x[v], vh.y[v], g.nx[b], g.ny[b]};
        int[] rt = g.route(a, b);
        if (rt == null) return null;
        return railPath(rt, vh.x[v], vh.y[v]);
    }

    // ------------------------------------------------------------------ orders

    /** Carries out an order (Orders.VO_*) for one of these vehicles. False if it can't. */
    public boolean order(int v, int kind, float x, float y) {
        Vehicles vh = w.veh;
        if (!vh.usable(v)) return false;
        Content.VType t = vh.type(v);
        drop(v);
        Job j = new Job();
        j.v = v;
        j.uid = vh.uid[v];
        j.kind = kind;
        j.x = x;
        j.y = y;
        if (kind == Orders.VO_RETURN) {
            j.x = vh.homeX[v];
            j.y = vh.homeY[v];
        }
        if (t.boat) {
            float tx = j.x, ty = j.y;
            if (kind == Orders.VO_BLOCK && w.ferries != null) {
                // the nearest point of the nearest crossing
                int fi = nearestFerryRoute(x, y);
                if (fi >= 0) {
                    float[] r = w.ferries.route(fi);
                    float[] q = nearestOn(r, x, y);
                    tx = q[0];
                    ty = q[1];
                    j.dest = fi;
                }
            }
            if (kind == Orders.VO_PATROL) {
                j.x2 = vh.x[v];
                j.y2 = vh.y[v];
            }
            float[] p = waterRoute(vh.x[v], vh.y[v], tx, ty);
            if (p == null) return false;
            j.path = p;
            j.pd = 0;
            vh.state[v] = Vehicles.V_SPECIAL;
            vh.route[v] = null;
            vh.timer[v] = 0;
        } else if (t.rail) {
            float[] p = trainRoute(v, j.x, j.y);
            if (p == null) return false;
            if (kind == Orders.VO_EVACTRAIN) {
                Region.Facility st = stationNear(x, y, 2500);
                if (st == null) return false;
                j.dest = st.id;
            }
            j.path = p;
            j.pd = 0;
            vh.state[v] = Vehicles.V_SPECIAL;
            vh.route[v] = null;
            vh.timer[v] = 0;
            w.fx.sound("horn", vh.x[v], vh.y[v]);
        } else if (t.flies) {
            if (kind == Orders.VO_STRAFE) {
                // in from where it is, along the line through the target and on past it
                float dx = x - vh.x[v], dy = y - vh.y[v], l = (float) Math.hypot(dx, dy);
                if (l < 1) {
                    dx = 1;
                    l = 1;
                }
                j.x2 = dx / l;
                j.y2 = dy / l;
                float sx = x - j.x2 * 700, sy = y - j.y2 * 700;
                vh.destX[v] = sx;
                vh.destY[v] = sy;
                vh.state[v] = Vehicles.V_FLY;
                vh.returning[v] = false;
                vh.timer[v] = 0;
                if (l < 700) {
                    // already close: round and in
                    vh.destX[v] = x - j.x2 * 900;
                    vh.destY[v] = y - j.y2 * 900;
                }
            } else return false;
        } else {
            // a road vehicle: drives there, then works (artillery stops short, in range)
            float stop = kind == Orders.VO_FIRE ? 0 : 0;
            if (kind == Orders.VO_FIRE) {
                float d = (float) Math.hypot(x - vh.x[v], y - vh.y[v]);
                if (d <= range(t)) {
                    vh.halt(v);
                    j.phase = 1;
                } else {
                    // as close as range allows
                    float k = (d - range(t) * 0.8f) / d;
                    if (!vh.driveTo(v, vh.x[v] + (x - vh.x[v]) * k, vh.y[v] + (y - vh.y[v]) * k, 0)) return false;
                }
            } else if (!vh.driveTo(v, x, y, stop)) return false;
        }
        jobs.add(j);
        String what = Orders.VO_NAMES[kind].toLowerCase();
        w.news.radio(t.name + ": " + what + ", as ordered", vh.x[v], vh.y[v], News.UNIT);
        return true;
    }

    static float range(Content.VType t) {
        return 3200;
    }

    /** Sent by road or rail somewhere by a squad or as a plain Go: boats and trains go their own way. */
    public boolean goTo(int v, float x, float y) {
        return order(v, Orders.VO_GO, x, y);
    }

    private int nearestFerryRoute(float x, float y) {
        if (w.ferries == null) return -1;
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int i = 0; i < w.ferries.count(); i++) {
            float[] q = nearestOn(w.ferries.route(i), x, y);
            float d = (q[0] - x) * (q[0] - x) + (q[1] - y) * (q[1] - y);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    private static float[] nearestOn(float[] r, float x, float y) {
        float bx = r[0], by = r[1], bd = Float.MAX_VALUE;
        for (int k = 0; k + 3 < r.length; k += 2) {
            float ax = r[k], ay = r[k + 1], cx = r[k + 2], cy = r[k + 3];
            float dx = cx - ax, dy = cy - ay, l2 = dx * dx + dy * dy;
            float u = l2 > 0 ? Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / l2)) : 0;
            float px = ax + dx * u, py = ay + dy * u, d = (px - x) * (px - x) + (py - y) * (py - y);
            if (d < bd) {
                bd = d;
                bx = px;
                by = py;
            }
        }
        return new float[]{bx, by};
    }

    /** Is a boat holding station on ferry crossing i (the ferry stays tied up)? */
    public boolean blocking(int i) {
        if (jobs.isEmpty()) return false;
        for (int k = 0; k < jobs.size(); k++) {
            Job j = jobs.get(k);
            if (j.kind == Orders.VO_BLOCK && j.dest == i && j.phase == 1) return true;
        }
        return false;
    }

    /** People aboard the evacuation trains. */
    public long aboard() {
        return aboardN;
    }

    // ------------------------------------------------------------------ the stick

    /** A boat at the wheel: turns towards the stick and goes, stopping at the bank. */
    void wheelBoat(int v, float dt, float jx, float jy, float len) {
        Vehicles vh = w.veh;
        Content.VType t = vh.type(v);
        float want = t.speed * len;
        if (len > 0.15f) {
            float d = (float) Math.atan2(jy, jx) - vh.head[v];
            while (d > Math.PI) d -= 2 * Math.PI;
            while (d < -Math.PI) d += 2 * Math.PI;
            float turn = 1.6f * dt;
            float nh = vh.head[v] + Math.max(-turn, Math.min(turn, d));
            if (hullWet(vh.x[v], vh.y[v], nh, t.length)) vh.head[v] = nh;
            if (Math.abs(d) > 2.3f) want = -t.speed * 0.25f * len;
        }
        vh.spd[v] += (want - vh.spd[v]) * Math.min(1, dt * 1.2f);
        float nx = vh.x[v] + (float) Math.cos(vh.head[v]) * vh.spd[v] * dt, ny = vh.y[v] + (float) Math.sin(vh.head[v]) * vh.spd[v] * dt;
        if (hullWet(nx, ny, vh.head[v], t.length)) {
            vh.x[v] = nx;
            vh.y[v] = ny;
        } else vh.spd[v] = 0;
        if (w.act.sparse) w.act.touchPx(vh.x[v], vh.y[v]);
    }

    /** A train at the controls: the stick along the line drives it on or backs it up; at a junction it takes the branch nearest the stick. */
    void wheelTrain(int v, float dt, float jx, float jy, float len) {
        Vehicles vh = w.veh;
        Content.VType t = vh.type(v);
        RoadGraph g = w.r.rails;
        Job j = job(v);
        if (j == null || j.path == null || j.path.length < 4) {
            drop(v);
            j = new Job();
            j.v = v;
            j.uid = vh.uid[v];
            j.kind = Orders.VO_GO;
            int n = g.nearestNode(vh.x[v], vh.y[v], 3000);
            if (n < 0) return;
            j.path = new float[]{vh.x[v], vh.y[v], g.nx[n], g.ny[n]};
            j.x = g.nx[n];
            j.y = g.ny[n];
            j.phase = 5;
            jobs.add(j);
        }
        float hx = (float) Math.cos(vh.head[v]), hy = (float) Math.sin(vh.head[v]);
        float along = len > 0.15f ? (jx * hx + jy * hy) : 0;
        float want = t.speed * Math.max(-0.4f, Math.min(1, along));
        float total = Sea.length(j.path);
        // the line ahead runs out: on along the branch most like the stick
        if (total - j.pd < 200 && along > 0) {
            int last = g.nodeAt(j.path[j.path.length - 2], j.path[j.path.length - 1], 4);
            int prev = j.path.length >= 6 ? g.nodeAt(j.path[j.path.length - 4], j.path[j.path.length - 3], 4) : -1;
            if (last >= 0) {
                int pick = -1;
                float bs = -2;
                for (int i = g.adjStart[last]; i < g.adjStart[last + 1]; i++) {
                    int e = g.adjEdge[i];
                    if (!g.ealive[e]) continue;
                    int o = g.other(e, last);
                    if (o == prev) continue;
                    float ux = g.nx[o] - g.nx[last], uy = g.ny[o] - g.ny[last], ul = (float) Math.hypot(ux, uy) + 0.01f;
                    float sc = (ux * jx + uy * jy) / ul / Math.max(0.01f, len);
                    if (sc > bs) {
                        bs = sc;
                        pick = o;
                    }
                }
                if (pick >= 0) {
                    float[] p = java.util.Arrays.copyOf(j.path, j.path.length + 2);
                    p[p.length - 2] = g.nx[pick];
                    p[p.length - 1] = g.ny[pick];
                    j.path = p;
                    total = Sea.length(p);
                }
            }
        }
        cutAt = -1;
        if (want > 0 && blockedAhead(v, j, t)) want = 0;
        vh.spd[v] += (want - vh.spd[v]) * Math.min(1, dt * 0.8f);
        float nd = Math.max(0, Math.min(total, j.pd + vh.spd[v] * dt));
        if (cutAt >= 0 && vh.spd[v] > 0) nd = Math.min(nd, Math.max(j.pd, cutAt));
        if (nd == 0 || nd == total) vh.spd[v] = 0;
        float[] p = Sea.at(j.path, nd);
        vh.x[v] = p[0];
        vh.y[v] = p[1];
        if (p[2] != 0 || p[3] != 0) vh.head[v] = (float) Math.atan2(p[3], p[2]);
        j.pd = nd;
        if (w.act.sparse) w.act.touchPx(p[0], p[1]);
        if (vh.spd[v] > 30) ram(v, t);
    }

    // ------------------------------------------------------------------ every step

    /** One step of a vehicle in V_SPECIAL (Vehicles.update): a boat or train under way, or a jet on its run. */
    void move(int v, float dt) {
        Vehicles vh = w.veh;
        Content.VType t = vh.type(v);
        Job j = job(v);
        if (t.flies) {
            strafeStep(v, j, t, dt);
            return;
        }
        if (j == null || j.path == null) {
            vh.state[v] = Vehicles.V_ARRIVED;
            vh.spd[v] = 0;
            return;
        }
        float len = Sea.length(j.path);
        float left = len - j.pd;
        float want = Math.min(t.speed, 30 + left * 1.2f);
        cutAt = -1;
        if (t.rail && blockedAhead(v, j, t)) want = 0;
        vh.spd[v] += (want - vh.spd[v]) * Math.min(1, dt * (t.rail ? 0.8f : 1.5f));
        if (want == 0 && vh.spd[v] < 4) vh.spd[v] = 0;
        float nd = Math.min(len, j.pd + vh.spd[v] * dt);
        if (t.rail && cutAt >= 0) nd = Math.min(nd, Math.max(j.pd, cutAt));
        float[] p = Sea.at(j.path, nd);
        float h = (float) Math.atan2(p[3], p[2]);
        if (t.boat) {
            // turn the bow round smoothly; never onto land
            float dh = h - vh.head[v];
            while (dh > Math.PI) dh -= 2 * Math.PI;
            while (dh < -Math.PI) dh += 2 * Math.PI;
            float nh = vh.head[v] + Math.max(-2.5f * dt, Math.min(2.5f * dt, dh));
            if (!hullWet(p[0], p[1], nh, t.length)) {
                // the bow or stern would swing over the bank: along the way itself, or turn where it is first
                if (hullWet(p[0], p[1], h, t.length)) nh = h;
                else {
                    if (hullWet(vh.x[v], vh.y[v], nh, t.length)) vh.head[v] = nh;
                    vh.spd[v] = 0;
                    j.t += dt;
                    if (j.t > 4) end(v, j);
                    return;
                }
            }
            vh.head[v] = nh;
        } else vh.head[v] = h;
        vh.x[v] = p[0];
        vh.y[v] = p[1];
        j.pd = nd;
        if (w.act.sparse) w.act.touchPx(p[0], p[1]);
        if (t.rail && vh.spd[v] > 30) ram(v, t);
        if (nd >= len - 0.5f) end(v, j);
    }

    /** Where along the way the train must stop for a cut in the line (set by blockedAhead), or -1. */
    private float cutAt = -1;

    /** Is the rail line between these two points of a way (both junctions) gone (a bridge blown)? */
    private boolean cut(float ax, float ay, float bx, float by) {
        RoadGraph g = w.r.rails;
        int a = g.nodeAt(ax, ay, 2), b = g.nodeAt(bx, by, 2);
        if (a < 0 || b < 0 || a == b) return false;
        int e = g.edgeBetween(a, b);
        return e >= 0 && !g.ealive[e];
    }

    /** A train's way ahead: the line cut (a bridge down) or the dead on it. */
    private boolean blockedAhead(int v, Job j, Content.VType t) {
        Vehicles vh = w.veh;
        cutAt = -1;
        float look = t.length * 0.5f + 60 + vh.spd[v] * 1.5f;
        float[] q = j.path;
        float acc = 0;
        for (int i = 0; i + 3 < q.length; i += 2) {
            float sl = (float) Math.hypot(q[i + 2] - q[i], q[i + 3] - q[i + 1]);
            if (acc > j.pd + look) break;
            if (i > 0 && acc + sl > j.pd && cut(q[i], q[i + 1], q[i + 2], q[i + 3])) {
                cutAt = Math.max(0, acc - t.length * 0.5f - 12);
                if (!j.said) {
                    j.said = true;
                    w.news.radio(t.name + ": the line is cut ahead, the bridge is down", vh.x[v], vh.y[v], News.UNIT);
                }
                j.phase = 9;
                return j.pd >= cutAt - 40;
            }
            acc += sl;
        }
        float len = Sea.length(j.path);
        float[] p = Sea.at(j.path, Math.min(len, j.pd + t.length * 0.5f + 30));
        if (w.sp.zombiesNear(w.e, p[0], p[1], 46, 6) >= 6) {
            vh.timer[v] += World.DT;
            return true;
        }
        return false;
    }

    /** The dead on the line go under the train. */
    private void ram(int v, Content.VType t) {
        Vehicles vh = w.veh;
        Ents e = w.e;
        float nx = vh.x[v] + (float) Math.cos(vh.head[v]) * t.length * 0.5f, ny = vh.y[v] + (float) Math.sin(vh.head[v]) * t.length * 0.5f;
        int z = w.sp.nearestZombie(e, nx, ny, 14);
        if (z >= 0 && e.loc[z] == Ents.FREE) {
            w.combat.killZombie(z, -1, Ents.SOLDIER, Combat.CAUSE_VEHICLE);
            vh.kills[v]++;
            vh.spd[v] *= 0.9f;
        }
    }

    private void end(int v, Job j) {
        Vehicles vh = w.veh;
        vh.spd[v] = 0;
        vh.state[v] = Vehicles.V_ARRIVED;
        vh.timer[v] = 0;
        if (j != null) arrived(v, j);
    }

    /** Where it was going: now the work there. */
    private void arrived(int v, Job j) {
        Vehicles vh = w.veh;
        Content.VType t = vh.type(v);
        j.t = 0;
        switch (j.kind) {
            case Orders.VO_PATROL: {
                // back the other way
                float[] p = waterRoute(vh.x[v], vh.y[v], j.phase % 2 == 0 ? j.x2 : j.x, j.phase % 2 == 0 ? j.y2 : j.y);
                j.phase++;
                if (p != null && p.length >= 4) {
                    j.path = p;
                    j.pd = 0;
                    vh.state[v] = Vehicles.V_SPECIAL;
                } else jobs.remove(j);
                return;
            }
            case Orders.VO_LAND:
                land(v, j);
                return;
            case Orders.VO_RESCUE:
                j.phase = 1;
                return;
            case Orders.VO_BLOCK:
                j.phase = 1;
                w.news.radio(t.name + ": holding station across the crossing", vh.x[v], vh.y[v], News.UNIT);
                return;
            case Orders.VO_EVACTRAIN:
                if (j.phase == 0) j.phase = 1;
                else if (j.phase == 3) unload(v, j);
                return;
            case Orders.VO_ATTACK:
                j.phase = 1;
                return;
            default:
                if (j.kind == Orders.VO_RETURN && t.rail) vh.state[v] = Vehicles.V_ARRIVED;
                jobs.remove(j);
        }
    }

    // ------------------------------------------------------------------ landing and rescue

    /** The squad aboard steps ashore (or off the train) near where the vehicle is. */
    void land(int v, Job j) {
        Vehicles vh = w.veh;
        Ents e = w.e;
        Content.VType t = vh.type(v);
        Squads.Squad s = vh.squad[v] >= 0 && vh.squad[v] < w.sq.list.size() ? w.sq.get(vh.squad[v]) : null;
        float[] spot = landNear(vh.x[v], vh.y[v], j != null ? j.x : vh.x[v], j != null ? j.y : vh.y[v]);
        if (spot == null) {
            w.news.radio(t.name + ": no shore to land on here", vh.x[v], vh.y[v], News.UNIT);
            if (j != null) jobs.remove(j);
            return;
        }
        int n = 0;
        for (int k = vh.crewN[v] - 1; k >= 0; k--) {
            int m = vh.crew[v][k];
            if (e.kind[m] == Ents.CIV && t.boat && j != null && j.kind == Orders.VO_LAND && s != null) continue;
            float a = n * 2.1f, r = 6 + (n % 4) * 5;
            float px = spot[0] + (float) Math.cos(a) * r, py = spot[1] + (float) Math.sin(a) * r;
            if (!w.r.walkablePx(px, py)) {
                px = spot[0];
                py = spot[1];
            }
            e.alight(m, px, py);
            n++;
        }
        vh.crewN[v] = 0;
        if (s != null) {
            s.stayMounted = false;
            s.vehicle = -1;
            s.mode = Squads.M_FOOT;
            s.path = null;
            vh.squad[v] = -1;
            w.sq.order(s, Squads.O_HOLD, spot[0], spot[1]);
        }
        if (j != null) jobs.remove(j);
        if (n > 0) {
            w.fx.sound("horn", vh.x[v], vh.y[v]);
            w.news.radio(t.name + ": " + n + (n == 1 ? " ashore" : " ashore") + (t.rail ? " at the station" : ""), spot[0], spot[1], News.UNIT);
        }
    }

    /** Open ground near the vehicle, towards (tx, ty): a shore for a boat, the platform for a train. */
    private float[] landNear(float x, float y, float tx, float ty) {
        float best = Float.MAX_VALUE;
        float[] out = null;
        for (int ring = 1; ring <= 10; ring++) {
            float r = ring * 14;
            for (int a = 0; a < 16; a++) {
                float an = a * 0.3927f;
                float px = x + (float) Math.cos(an) * r, py = y + (float) Math.sin(an) * r;
                if (!w.r.walkablePx(px, py) || wet(px, py)) continue;
                float d = r * 4 + (float) Math.hypot(px - tx, py - ty) * 0.1f;
                if (d < best) {
                    best = d;
                    out = new float[]{px, py};
                }
            }
            if (out != null) return out;
        }
        return null;
    }

    /** People on the shore by the boat climb aboard. */
    private void rescue(int v, Job j, float dt) {
        Vehicles vh = w.veh;
        Ents e = w.e;
        Content.VType t = vh.type(v);
        j.t += dt;
        int took = 0;
        for (int c = 0; c < e.top && vh.crewN[v] < t.seats && took < 8; c++) {
            if (e.loc[c] != Ents.FREE || e.kind[c] != Ents.CIV || c == w.playerEnt) continue;
            float dx = e.x[c] - vh.x[v], dy = e.y[c] - vh.y[v];
            if (dx * dx + dy * dy > 170 * 170) continue;
            if (vh.board(v, c)) took++;
        }
        if (took > 0) w.news.radio(t.name + ": " + took + " taken off the shore", vh.x[v], vh.y[v], News.UNIT);
        if (vh.crewN[v] >= t.seats || j.t > 25) {
            // out to safety: home, and ashore there
            float[] p = waterRoute(vh.x[v], vh.y[v], vh.homeX[v], vh.homeY[v]);
            if (p == null) {
                jobs.remove(j);
                return;
            }
            j.kind = Orders.VO_LAND;
            j.x = vh.homeX[v];
            j.y = vh.homeY[v];
            j.path = p;
            j.pd = 0;
            j.phase = 0;
            vh.state[v] = Vehicles.V_SPECIAL;
        }
    }

    // ------------------------------------------------------------------ evacuation trains

    private void load(int v, Job j) {
        Vehicles vh = w.veh;
        Sectors sec = w.sec;
        if (j.dest < 0 || j.dest >= w.r.facilities.size()) {
            jobs.remove(j);
            return;
        }
        Region.Facility f = w.r.facilities.get(j.dest);
        int cap = (int) w.rule("evacTrainSeats", 800);
        int st = f.settlement;
        if (st >= 0) {
            // from the homes of the station's town, the closest first, while the dead aren't there
            for (int s : sec.idx.bySettlement[st]) {
                if (j.people >= cap) break;
                if (sec.zIn[s] > 0 || sec.popIn[s] <= 0) continue;
                int take = Math.min(sec.popIn[s], Math.min(cap - j.people, 120));
                sec.popIn[sec.touch(s)] -= take;
                j.people += take;
                aboardN += take;
            }
        }
        // where to: the safest city station far off
        Region.Facility best = null;
        float bs = Float.MAX_VALUE;
        for (Region.Facility g : w.r.facilities) {
            if (g.kind != Region.F_STATION || g.railNode < 0 || g.id == f.id || g.settlement < 0 || g.settlement == st) continue;
            float score = w.stats.zBySettlement[g.settlement] * 10f - (float) Math.hypot(g.x - f.x, g.y - f.y) * 0.001f;
            if (score < bs) {
                bs = score;
                best = g;
            }
        }
        Region.Settlement s = st >= 0 ? w.r.settlements.get(st) : null;
        int[] rt = best != null ? w.r.rails.route(f.railNode, best.railNode) : null;
        if (rt == null) {
            w.news.radio("Evacuation train: no safe city to go to; waiting with " + j.people + " aboard", vh.x[v], vh.y[v], News.UNIT);
            j.phase = 2;
            return;
        }
        j.path = railPath(rt, vh.x[v], vh.y[v]);
        j.pd = 0;
        j.phase = 3;
        j.x2 = best.id;
        vh.state[v] = Vehicles.V_SPECIAL;
        w.fx.sound("horn", vh.x[v], vh.y[v]);
        w.news.radio("Evacuation train leaves " + (s != null ? s.name : "the station") + " with " + News.num(j.people) + " people for "
                + w.r.settlements.get(best.settlement).name, vh.x[v], vh.y[v], News.CALL);
    }

    private void unload(int v, Job j) {
        Vehicles vh = w.veh;
        Sectors sec = w.sec;
        int fid = (int) j.x2;
        Region.Facility f = fid >= 0 && fid < w.r.facilities.size() ? w.r.facilities.get(fid) : null;
        int st = f != null ? f.settlement : -1;
        List<Integer> homes = new ArrayList<Integer>();
        if (st >= 0) for (int s : sec.idx.bySettlement[st]) if (sec.home[s] > 0 && sec.zIn[s] == 0) homes.add(s);
        if (homes.isEmpty()) w.strat.leftCountry(-1, j.people);
        else {
            int per = j.people / homes.size(), extra = j.people % homes.size();
            for (int k = 0; k < homes.size(); k++) sec.popIn[sec.touch(homes.get(k))] += per + (k < extra ? 1 : 0);
        }
        aboardN -= j.people;
        w.news.radio("Evacuation train arrives" + (st >= 0 ? " in " + w.r.settlements.get(st).name : "") + " with " + News.num(j.people) + " people", vh.x[v], vh.y[v], News.CALL);
        j.people = 0;
        jobs.remove(j);
    }

    // ------------------------------------------------------------------ jets

    private void strafeStep(int v, Job j, Content.VType t, float dt) {
        Vehicles vh = w.veh;
        Ents e = w.e;
        float s = t.speed * dt;
        vh.x[v] += (float) Math.cos(vh.head[v]) * s;
        vh.y[v] += (float) Math.sin(vh.head[v]) * s;
        vh.alt[v] = Math.max(0.55f, vh.alt[v] - dt);
        if (j == null) {
            vh.state[v] = Vehicles.V_FLY;
            return;
        }
        j.pd += s;
        // the gun walks along the ground under it
        if (j.pd > 400 && j.pd < 1100 && vh.ammo[v] > 0) {
            float gx = vh.x[v], gy = vh.y[v], r2 = 52 * 52;
            int shots = 0;
            for (int z = 0; z < e.top && shots < 8; z++) {
                if (e.loc[z] != Ents.FREE || e.kind[z] != Ents.ZOMBIE) continue;
                float dx = e.x[z] - gx, dy = e.y[z] - gy;
                if (dx * dx + dy * dy > r2) continue;
                shots++;
                w.fx.add(Effects.TRACER, gx - (float) Math.cos(vh.head[v]) * 40, gy - (float) Math.sin(vh.head[v]) * 40, e.x[z], e.y[z], 0.08f);
                // most rounds tell (the dice are a hash of the run, not the game's, so nothing else shifts)
                if (Rng.unit(w.seed, vh.uid[v] * 7919L + z, (int) j.pd) < 0.9f) {
                    w.combat.killZombie(z, -1, Ents.SOLDIER, Combat.CAUSE_GUN);
                    vh.kills[v]++;
                }
                vh.ammo[v] = Math.max(0, vh.ammo[v] - 6);
            }
            if (((int) (j.pd / 26)) % 2 == 0) {
                w.fx.add(Effects.SPARK, vh.x[v] + (float) Math.cos(vh.head[v]) * 30, vh.y[v] + (float) Math.sin(vh.head[v]) * 30, 0, 0, 0.3f);
                w.fx.sound("mg", vh.x[v], vh.y[v]);
            }
            w.fx.noise(vh.x[v], vh.y[v], 40, 4);
        }
        if (j.pd > 1500) {
            jobs.remove(j);
            w.stats.airStrikes++;
            w.news.radio(t.name + ": run complete", vh.x[v], vh.y[v], News.UNIT);
            if (vh.ammo[v] > 0) {
                vh.state[v] = Vehicles.V_FLY;
                vh.destX[v] = j.x;
                vh.destY[v] = j.y;
            } else vh.goHome(v);
        }
    }

    @Override
    public void step() {
        if (jobs.isEmpty() || w.strategic) return;
        Vehicles vh = w.veh;
        for (int k = jobs.size() - 1; k >= 0; k--) {
            Job j = jobs.get(k);
            int v = j.v;
            if (v >= vh.top || vh.uid[v] != j.uid || !vh.usable(v)) {
                if (j.people > 0) {
                    // the train is lost with its passengers
                    aboardN -= j.people;
                    w.stats.civDeaths += j.people;
                    j.people = 0;
                }
                jobs.remove(k);
                continue;
            }
            if (j.kind == Orders.VO_STRAFE && vh.state[v] != Vehicles.V_SPECIAL) {
                // lining up on the run's start, then in
                float sx = vh.destX[v], sy = vh.destY[v];
                float d = (float) Math.hypot(vh.x[v] - sx, vh.y[v] - sy);
                if (d < 60 || vh.state[v] == Vehicles.V_ORBIT) {
                    vh.state[v] = Vehicles.V_SPECIAL;
                    vh.head[v] = (float) Math.atan2(j.y - vh.y[v], j.x - vh.x[v]);
                    j.pd = Math.max(0, 700 - (float) Math.hypot(j.x - vh.x[v], j.y - vh.y[v]));
                    w.fx.sound("jet", vh.x[v], vh.y[v]);
                }
            }
        }
    }

    // ------------------------------------------------------------------ once a second

    @Override
    public void update(float dt) {
        if (jobs.isEmpty() || w.strategic) return;
        Vehicles vh = w.veh;
        for (int k = jobs.size() - 1; k >= 0; k--) {
            if (k >= jobs.size()) continue;
            Job j = jobs.get(k);
            int v = j.v;
            if (v >= vh.top || vh.uid[v] != j.uid || !vh.usable(v)) continue;
            Content.VType t = vh.type(v);
            // a road vehicle that was driving: on scene now?
            if (!t.boat && !t.rail && !t.flies && j.phase == 0 && vh.state[v] != Vehicles.V_DRIVE && vh.state[v] != Vehicles.V_PARKING) {
                if (j.kind == Orders.VO_GO || j.kind == Orders.VO_RETURN) {
                    jobs.remove(k);
                    continue;
                }
                j.phase = 1;
                j.t = 0;
            }
            switch (j.kind) {
                case Orders.VO_RESCUE: if (j.phase == 1) rescue(v, j, dt); break;
                case Orders.VO_EVACTRAIN: if (j.phase == 1 || j.phase == 2) load(v, j); break;
                case Orders.VO_FIRE: if (j.phase >= 1) fire(v, j, t, dt); break;
                case Orders.VO_CLEAR: if (j.phase >= 1) clear(v, j, t); break;
                case Orders.VO_BARRICADE:
                case Orders.VO_WALL: if (j.phase >= 1) build(v, j, t, dt); break;
                default:
            }
            if (t.rail && j.phase == 9 && vh.spd[v] == 0 && vh.state[v] == Vehicles.V_SPECIAL) {
                // the line is cut: it waits there (a new order sends it another way)
                vh.state[v] = Vehicles.V_ARRIVED;
                jobs.remove(j);
            }
        }
    }

    // ------------------------------------------------------------------ guns, dozers, engineers

    private void fire(int v, Job j, Content.VType t, float dt) {
        Vehicles vh = w.veh;
        j.t += dt;
        if (j.phase == 1) {
            // deploying: the spades down, the barrel up
            vh.aim[v] = (float) Math.atan2(j.y - vh.y[v], j.x - vh.x[v]);
            vh.aimT[v] = (float) w.time + 10;
            if (j.t >= 4) {
                j.phase = 2;
                j.t = 0;
                w.news.radio(t.name + ": deployed, firing", vh.x[v], vh.y[v], News.UNIT);
            }
            return;
        }
        vh.aim[v] = (float) Math.atan2(j.y - vh.y[v], j.x - vh.x[v]);
        vh.aimT[v] = (float) w.time + 10;
        // (a rocket launcher: a ripple of rockets a second and a half apart, spread wider, then it's empty)
        boolean rockets = t.weapon != null && t.weapon.blast > 0;
        if (j.t < (rockets ? 1.5f : 5)) return;
        j.t = 0;
        Content.Weapon gun = rockets ? t.weapon : w.c.weapon("tank_gun");
        float spread = rockets ? 320 : 220;
        float ox = (Rng.unit(w.seed, vh.uid[v] * 31L + j.shots, 1) - 0.5f) * spread, oy = (Rng.unit(w.seed, vh.uid[v] * 31L + j.shots, 2) - 0.5f) * spread;
        float tx = j.x + ox, ty = j.y + oy;
        j.shots++;
        w.fx.add(Effects.FLASH, vh.x[v], vh.y[v], vh.aim[v], 0, 0.12f);
        w.fx.sound(rockets ? "rocket" : "cannon", vh.x[v], vh.y[v]);
        w.fx.noise(vh.x[v], vh.y[v], 50, 6);
        w.stats.shots++;
        // (never on our own people: the round is checked off a spot with the living)
        if (w.sp.livingNear(w.e, tx, ty, 80, 1) == 0) {
            w.fx.sound("whistle", tx, ty);
            int before = w.stats.zombieKills;
            w.combat.blast(tx, ty, rockets ? gun.blast : 70, gun != null ? gun.blastDmg : 400, -1, Ents.SOLDIER);
            vh.kills[v] += (short) (w.stats.zombieKills - before);
        }
        if (j.shots >= (rockets ? 16 : (int) w.rule("spGunShells", 12))) {
            w.stats.artillery++;
            w.news.radio(t.name + ": fire mission complete", vh.x[v], vh.y[v], News.UNIT);
            jobs.remove(j);
        }
    }

    /** Rubble and wrecks pushed off the road round the target, a few tiles a second. */
    private void clear(int v, Job j, Content.VType t) {
        Vehicles vh = w.veh;
        Region r = w.r;
        boolean eng = t.kind.equals("engineer");
        // round the place it was sent to (where it pulled in may be a little short of it)
        float cx = vh.x[v], cy = vh.y[v];
        if ((j.x - cx) * (j.x - cx) + (j.y - cy) * (j.y - cy) < 500 * 500) {
            cx = j.x;
            cy = j.y;
        }
        int done = 0, x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1;
        int tx0 = (int) (cx / Tile.SIZE), ty0 = (int) (cy / Tile.SIZE);
        int R = 9, per = eng ? 10 : 16;
        for (int ring = 0; ring <= R && done < per; ring++)
            for (int dy = -ring; dy <= ring && done < per; dy++)
                for (int dx = -ring; dx <= ring && done < per; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
                    int tx = tx0 + dx, ty = ty0 + dy;
                    if (!r.in(tx, ty)) continue;
                    int tl = r.t(tx, ty);
                    boolean hit = tl == Tile.RUBBLE || eng && (tl == Tile.BARRICADE);
                    if (!hit || r.building(tx, ty) >= 0) continue;
                    boolean road = false;
                    for (int k = 0; k < 4 && !road; k++) road = Tile.roadish(r.t(tx + (k == 0 ? 1 : k == 1 ? -1 : 0), ty + (k == 2 ? 1 : k == 3 ? -1 : 0)));
                    r.set(tx, ty, road ? Tile.ROAD : Tile.GRASS);
                    done++;
                    x0 = Math.min(x0, tx);
                    y0 = Math.min(y0, ty);
                    x1 = Math.max(x1, tx);
                    y1 = Math.max(y1, ty);
                }
        int wrecks = 0;
        for (int o = 0; o < vh.top; o++) {
            if (vh.state[o] != Vehicles.V_WRECK) continue;
            float dx = vh.x[o] - cx, dy = vh.y[o] - cy;
            if (dx * dx + dy * dy > 170 * 170) continue;
            vh.state[o] = Vehicles.V_NONE;
            wrecks++;
        }
        if (done > 0) {
            r.rebuildNav(x0 - 1, y0 - 1, x1 + 1, y1 + 1);
            w.sec.connectivity(x0 - 1, y0 - 1, x1 + 1, y1 + 1);
            r.closeBarricadedRoads(x0, y0, x1, y1);
        }
        j.shots += done + wrecks;
        if (done + wrecks > 0) {
            w.fx.add(Effects.SMOKE, cx, cy, 20, 0, 2);
            w.fx.noise(cx, cy, 30, 3);
        } else {
            w.news.radio(t.name + ": the way is clear (" + j.shots + " cleared)", cx, cy, News.UNIT);
            jobs.remove(j);
        }
    }

    /** A barricade (or wall) across the road at the target, in a few seconds. */
    private void build(int v, Job j, Content.VType t, float dt) {
        Vehicles vh = w.veh;
        j.t += dt;
        float need = j.kind == Orders.VO_WALL ? 6 : 3;
        if (j.t < need) {
            w.fx.add(Effects.SMOKE, vh.x[v], vh.y[v], 16, 0, 1.5f);
            return;
        }
        // across the nearest street: the line at right angles to it, a little ahead of the vehicle
        RoadGraph g = w.r.roads;
        float bx = j.x, by = j.y;
        int n = g.nearestNode(bx, by, 400);
        float ax = 0, ay = 1;
        if (n >= 0 && g.adjStart != null && g.adjStart[n + 1] > g.adjStart[n]) {
            int e = g.adjEdge[g.adjStart[n]];
            int o = g.other(e, n);
            float ux = g.nx[o] - g.nx[n], uy = g.ny[o] - g.ny[n], l = (float) Math.hypot(ux, uy) + 0.01f;
            ax = -uy / l;
            ay = ux / l;
            // on the street itself, 40 px along it from the junction
            bx = g.nx[n] + ux / l * Math.min(60, l * 0.4f);
            by = g.ny[n] + uy / l * Math.min(60, l * 0.4f);
        }
        float fx = vh.x[v] - bx, fy = vh.y[v] - by, fl = (float) Math.hypot(fx, fy) + 0.01f;
        boolean ok = w.engineers.wall(bx, by, ax, ay, fx / fl, fy / fl, j.kind == Orders.VO_WALL ? Tile.WALL : Tile.BARRICADE);
        if (!ok) ok = Tools.build(w, j.kind == Orders.VO_WALL ? Tools.B_WALL : Tools.B_BARRICADE, bx, by) > 0;
        w.news.radio(t.name + (ok ? (j.kind == Orders.VO_WALL ? ": wall up" : ": barricade up") : ": nowhere to build here"), bx, by, News.UNIT);
        if (ok) w.engineers.barricades++;
        jobs.remove(j);
    }

    /** Artillery asked for (Forces.fireMission) with no battery near: a self-propelled gun in reach answers. */
    public boolean fireMission(float x, float y) {
        Vehicles vh = w.veh;
        int best = -1;
        float bd = 8000f * 8000f;
        for (int v = 0; v < vh.top; v++) {
            if (!vh.usable(v) || !vh.type(v).kind.equals("artillery") || vh.state[v] == Vehicles.V_DRIVE) continue;
            float d = (vh.x[v] - x) * (vh.x[v] - x) + (vh.y[v] - y) * (vh.y[v] - y);
            if (d < bd) {
                bd = d;
                best = v;
            }
        }
        return best >= 0 && order(best, Orders.VO_FIRE, x, y);
    }

    // ------------------------------------------------------------------ the inspector

    /** A line for the vehicle's sheet: what it's doing and what it can be told. */
    public String describe(int v) {
        Vehicles vh = w.veh;
        Content.VType t = vh.type(v);
        if (!special(t) && !t.kind.equals("bike")) return "";
        StringBuilder b = new StringBuilder();
        Job j = job(v);
        if (j != null) {
            b.append(Orders.VO_NAMES[j.kind]);
            if (j.kind == Orders.VO_FIRE) b.append(j.phase == 1 ? " (deploying)" : j.phase >= 2 ? " (" + j.shots + " shells)" : " (moving up)");
            if (j.kind == Orders.VO_EVACTRAIN && j.people > 0) b.append(" (").append(News.num(j.people)).append(" aboard)");
            if (j.kind == Orders.VO_CLEAR && j.shots > 0) b.append(" (").append(j.shots).append(" cleared)");
            if (j.kind == Orders.VO_BLOCK && j.phase == 1) b.append(" (holding the crossing)");
            b.append(". ");
        }
        if (t.boat) b.append("Goes only on water. ");
        if (t.rail) b.append("Runs on the railways; the dead on the line or a bridge down stop it. ");
        if (t.kind.equals("bike")) b.append("Fast and fragile. ");
        int[] os = ordersFor(t);
        if (os != null) {
            b.append("Orders: ");
            for (int k = 0; k < os.length; k++) b.append(k > 0 ? ", " : "").append(Orders.VO_NAMES[os[k]].toLowerCase());
            b.append(". ");
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void draw(Gfx g, Camera cam, WorldView view) {
        Vehicles vh = w.veh;
        float dp = cam.dp, z = cam.zoom;
        // trains: the carriages behind each locomotive, along the curves of the line
        for (int v = 0; v < vh.top; v++) {
            if (vh.state[v] == Vehicles.V_NONE || !vh.type(v).rail) continue;
            carriages(g, cam, view, v, z, dp);
        }
        for (int k = 0; k < jobs.size(); k++) {
            Job j = jobs.get(k);
            int v = j.v;
            if (v >= vh.top || !vh.usable(v)) continue;
            float vx = cam.toScreenX(vh.x[v]), vy = cam.toScreenY(vh.y[v]);
            int col = j.kind == Orders.VO_FIRE || j.kind == Orders.VO_STRAFE || j.kind == Orders.VO_ATTACK ? 0xFFFF6040
                    : j.kind == Orders.VO_RESCUE || j.kind == Orders.VO_EVACTRAIN ? 0xFF60E0A0 : 0xFFFFE040;
            if (j.path != null && (vh.state[v] == Vehicles.V_SPECIAL)) {
                // the way ahead, dashed
                g.color((col & 0x00FFFFFF) | 0xA0000000);
                float[] p = j.path;
                float acc = 0, step = 10 * dp;
                for (int i = 0; i + 3 < p.length; i += 2) {
                    float ax = cam.toScreenX(p[i]), ay = cam.toScreenY(p[i + 1]), bx = cam.toScreenX(p[i + 2]), by = cam.toScreenY(p[i + 3]);
                    float sl = (float) Math.hypot(bx - ax, by - ay);
                    for (float d = 0; d < sl; d += step) {
                        if (((int) ((acc + d) / step)) % 2 == 0) {
                            float e = Math.min(sl, d + step);
                            g.line(ax + (bx - ax) * d / sl, ay + (by - ay) * d / sl, ax + (bx - ax) * e / sl, ay + (by - ay) * e / sl, 1.6f * dp);
                        }
                    }
                    acc += sl;
                }
            }
            float tx = cam.toScreenX(j.x), ty = cam.toScreenY(j.y);
            if (j.kind == Orders.VO_FIRE) {
                g.color(0x90FF6040);
                g.strokeCircle(tx, ty, Math.max(10 * dp, 110 * z), 2 * dp);
                g.line(tx - 6 * dp, ty, tx + 6 * dp, ty, 1.5f * dp);
                g.line(tx, ty - 6 * dp, tx, ty + 6 * dp, 1.5f * dp);
            } else if (j.kind == Orders.VO_STRAFE) {
                float ax = cam.toScreenX(j.x - j.x2 * 300), ay = cam.toScreenY(j.y - j.y2 * 300), bx = cam.toScreenX(j.x + j.x2 * 400), by = cam.toScreenY(j.y + j.y2 * 400);
                g.color(0x30FF6040);
                g.line(ax, ay, bx, by, Math.max(3 * dp, 40 * z));
                g.color(0x90FF6040);
                g.line(ax, ay, bx, by, Math.max(1, 1.2f * dp));
                view.flag(g, tx, ty, col);
            } else if (j.kind == Orders.VO_PATROL) {
                view.flag(g, tx, ty, col);
                view.flag(g, cam.toScreenX(j.x2), cam.toScreenY(j.y2), col);
            } else if (j.kind != Orders.VO_RETURN) view.flag(g, tx, ty, col);
            if (j.kind == Orders.VO_CLEAR || j.kind == Orders.VO_BARRICADE || j.kind == Orders.VO_WALL) {
                g.color(0x80FFC040);
                g.strokeCircle(tx, ty, Math.max(8 * dp, 140 * z), 1.5f * dp);
            }
            if (z < 0.2f) {
                g.color(0xFF101010);
                g.fillCircle(vx, vy, 4 * dp);
                g.color(col);
                g.fillCircle(vx, vy, 3 * dp);
            }
        }
    }

    /** A train's carriages back along its way from the locomotive (or straight back, standing). */
    private void carriages(Gfx g, Camera cam, WorldView view, int v, float z, float dp) {
        Vehicles vh = w.veh;
        Content.VType t = vh.type(v);
        Job j = job(v);
        int cars = t.seats > 0 ? 4 : 6;
        float carL = 44, gap = 3;
        boolean armoured = t.seats > 0, wreck = vh.state[v] == Vehicles.V_WRECK;
        boolean night = w.daylight() < 0.6f;
        float k = Math.max(z, 6 * dp / 44f);
        float x0 = cam.toWorldX(-200), y0 = cam.toWorldY(-200), x1 = cam.toWorldX(cam.sw + 200), y1 = cam.toWorldY(cam.sh + 200);
        if (vh.x[v] < x0 - 400 || vh.x[v] > x1 + 400 || vh.y[v] < y0 - 400 || vh.y[v] > y1 + 400) return;
        for (int c = 1; c <= cars; c++) {
            float back = t.length * 0.5f + gap + (c - 0.5f) * (carL + gap);
            float px, py, h;
            if (j != null && j.path != null && j.pd - back - carL * 0.5f > 0) {
                float[] a = Sea.at(j.path, j.pd - back + carL * 0.5f), b = Sea.at(j.path, j.pd - back - carL * 0.5f);
                px = (a[0] + b[0]) / 2;
                py = (a[1] + b[1]) / 2;
                h = (float) Math.atan2(a[1] - b[1], a[0] - b[0]);
            } else {
                h = vh.head[v];
                px = vh.x[v] - (float) Math.cos(h) * back;
                py = vh.y[v] - (float) Math.sin(h) * back;
            }
            float sx = cam.toScreenX(px), sy = cam.toScreenY(py);
            float L = carL * k, W = t.width * k;
            g.save();
            g.translate(sx, sy);
            g.rotate(h);
            g.color(0x48000000);
            g.fillRoundRect(-L / 2 + 2 * k, -W / 2 + 3 * k, L, W, 2 * k);
            g.color(0xFF101010);
            g.fillRoundRect(-L / 2 - 0.6f * dp, -W / 2 - 0.6f * dp, L + 1.2f * dp, W + 1.2f * dp, 2.5f * k);
            int body = wreck ? 0xFF2A2522 : armoured ? (c == 2 ? MapPainter.shade(t.color, 0.85f) : t.color) : 0xFFD8DCE0;
            g.color(body);
            g.fillRoundRect(-L / 2, -W / 2, L, W, 2.5f * k);
            if (L > 14 * dp) {
                if (armoured) {
                    // armour plates, firing slits, and a turret on the gun wagon
                    g.color(MapPainter.shade(t.color, 0.7f));
                    for (int q = 0; q < 4; q++) g.fillRect(-L / 2 + L * (0.08f + q * 0.23f), -W / 2 + 1.2f * k, L * 0.02f, W - 2.4f * k);
                    g.color(0xFF1A1A14);
                    g.fillRect(-L * 0.4f, -W * 0.5f, L * 0.8f, W * 0.08f);
                    g.fillRect(-L * 0.4f, W * 0.42f, L * 0.8f, W * 0.08f);
                    if (c == 2 && !wreck) {
                        g.color(MapPainter.shade(t.color, 0.8f));
                        g.fillCircle(0, 0, W * 0.34f);
                        g.color(0xFF22221A);
                        float a = vh.aim[v] - h;
                        g.save();
                        g.rotate(w.time - vh.aimT[v] < 4 ? a : 0);
                        g.fillRect(0, -W * 0.06f, W * 0.8f, W * 0.12f);
                        g.restore();
                    }
                } else {
                    // a blue band and the windows, lit at night
                    g.color(t.color);
                    g.fillRect(-L / 2, -W * 0.12f, L, W * 0.24f);
                    g.color(night && !wreck ? 0xFFFFE6A0 : 0xFF2F4F6F);
                    for (int q = 0; q < 6; q++) {
                        g.fillRect(-L / 2 + 3 * k + q * L / 6.3f, -W / 2 + 1.5f * k, L / 9, W * 0.2f);
                        g.fillRect(-L / 2 + 3 * k + q * L / 6.3f, W / 2 - 1.5f * k - W * 0.2f, L / 9, W * 0.2f);
                    }
                    if (j != null && j.people > 0 && !night) {
                        g.color(0xFFE8C8A0);
                        for (int q = 0; q < 5; q++) g.fillCircle(-L * 0.35f + q * L * 0.17f, -W * 0.3f, W * 0.07f);
                    }
                }
            }
            g.restore();
        }
    }

    // ------------------------------------------------------------------ saves

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(jobs.size());
        for (Job j : jobs) {
            o.writeInt(j.v);
            o.writeInt(j.uid);
            o.writeInt(j.kind);
            o.writeInt(j.phase);
            o.writeInt(j.squad);
            o.writeInt(j.people);
            o.writeInt(j.dest);
            o.writeInt(j.shots);
            o.writeFloat(j.x);
            o.writeFloat(j.y);
            o.writeFloat(j.x2);
            o.writeFloat(j.y2);
            o.writeFloat(j.t);
            o.writeFloat(j.pd);
            o.writeBoolean(j.said);
            o.writeInt(j.path == null ? -1 : j.path.length);
            if (j.path != null) for (float f : j.path) o.writeFloat(f);
        }
        o.writeLong(aboardN);
        // the rail bridges blown (the rail graph isn't in the save's core)
        RoadGraph g = w.r.rails;
        int dead = 0;
        for (int e = 0; g != null && e < g.edgeCount; e++) if (!g.ealive[e]) dead++;
        o.writeInt(dead);
        for (int e = 0; g != null && e < g.edgeCount; e++) if (!g.ealive[e]) o.writeInt(e);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        jobs.clear();
        int n = in.readInt();
        for (int k = 0; k < n; k++) {
            Job j = new Job();
            j.v = in.readInt();
            j.uid = in.readInt();
            j.kind = in.readInt();
            j.phase = in.readInt();
            j.squad = in.readInt();
            j.people = in.readInt();
            j.dest = in.readInt();
            j.shots = in.readInt();
            j.x = in.readFloat();
            j.y = in.readFloat();
            j.x2 = in.readFloat();
            j.y2 = in.readFloat();
            j.t = in.readFloat();
            j.pd = in.readFloat();
            j.said = in.readBoolean();
            int pl = in.readInt();
            if (pl >= 0) {
                j.path = new float[pl];
                for (int i = 0; i < pl; i++) j.path[i] = in.readFloat();
            }
            jobs.add(j);
        }
        aboardN = in.readLong();
        int dead = in.readInt();
        RoadGraph g = w.r.rails;
        for (int k = 0; k < dead; k++) {
            int e = in.readInt();
            if (g != null && e >= 0 && e < g.edgeCount) g.ealive[e] = false;
        }
        if (dead > 0 && g != null) g.changed();
    }
}
