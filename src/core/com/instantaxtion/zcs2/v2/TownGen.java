package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;

/**
 * A made-up town, written in the same vector form as a real one (ZcmMap), so the same code lays out and draws both:
 * a downtown grid around a main street, neighborhoods of houses, a river with a few bridges, parks, a school, a
 * hospital and a police station, and farms and woods round the edge. The same seed always makes the same town.
 */
public final class TownGen {
    private TownGen() {
    }

    static final String[] FIRST = {"Cedar", "Maple", "Oak", "Pine", "Elm", "Willow", "Birch", "Hickory", "Aspen",
            "Sycamore", "Juniper", "Laurel", "Spruce", "Walnut", "Magnolia", "Cypress", "Chestnut", "Redwood"};
    static final String[] SECOND = {"Falls", "Bend", "Creek", "Springs", "Ridge", "Grove", "Valley", "Point", "Hollow",
            "Crossing", "Heights", "Junction", "Harbor", "Lake", "Prairie", "Bluff", "Rapids", "Landing"};
    static final String[] HOODS = {"Riverside", "Northside", "South End", "West End", "Eastgate", "Fairview",
            "Hillcrest", "Mill District", "Old Town", "Lakeview", "Brookside", "Parkside"};

    /** The town's name for a seed (shown on the quick game screen before the town is made). */
    public static String nameFor(long seed) {
        Rng r = new Rng(seed ^ 0x5EEDL);
        return FIRST[r.nextInt(FIRST.length)] + " " + SECOND[r.nextInt(SECOND.length)];
    }

    /** A town about sideM meters across (rounded to whole 256 m). */
    public static ZcmMap generate(long seed, int sideM) {
        ZcmMap m = new ZcmMap();
        int side = Math.max(256, (sideM / 256) * 256);
        m.side = side / ZcmMap.M_PER_TILE;
        m.name = nameFor(seed);
        m.attribution = "Generated town";
        m.source = "generated:" + seed;
        m.id = seed;
        Rng r = new Rng(seed);
        int S = side;
        float cx = S * (0.46f + r.nextFloat() * 0.08f), cy = S * (0.44f + r.nextFloat() * 0.08f);
        float townR = S * 0.40f;

        // ---- the river: a band across the town, below the center
        float riverY0 = cy + S * (0.10f + r.nextFloat() * 0.06f);
        float amp = S * 0.03f, phase = r.nextFloat() * 6.28f;
        float halfW = 13 + r.nextFloat() * 5;
        int rn = 33;
        float[] ry = new float[rn];
        for (int i = 0; i < rn; i++) {
            float x = S * i / (float) (rn - 1);
            ry[i] = riverY0 + amp * (float) StrictMath.sin(phase + x / S * 7.0);
        }
        ZcmMap.Area water = new ZcmMap.Area();
        water.kind = ZcmMap.A_WATER;
        int[] ring = new int[rn * 4 + 2];
        int k = 0;
        for (int i = 0; i < rn; i++) {
            ring[k++] = Math.round(S * i / (float) (rn - 1));
            ring[k++] = Math.round(ry[i] - halfW);
        }
        for (int i = rn - 1; i >= 0; i--) {
            ring[k++] = Math.round(S * i / (float) (rn - 1));
            ring[k++] = Math.round(ry[i] + halfW);
        }
        ring[k++] = ring[0];
        ring[k++] = ring[1];
        water.rings.add(ring);

        // ---- the street grid
        List<Integer> xs = new ArrayList<Integer>(), ys = new ArrayList<Integer>();
        grid(xs, cx, S, r);
        grid(ys, cy, S, r);
        int mainX = nearest(xs, cx), mainY = nearest(ys, cy);
        // the town's edge: a road keeps going out to the map's edge only if it's a through road
        boolean[] throughX = new boolean[xs.size()], throughY = new boolean[ys.size()];
        throughX[mainX] = true;
        throughY[mainY] = true;
        for (int i = 0; i < xs.size(); i++) if (i != mainX && r.chance(0.25f)) throughX[i] = true;
        for (int i = 0; i < ys.size(); i++) if (i != mainY && r.chance(0.25f)) throughY[i] = true;
        // bridges: the main street and a couple of others
        boolean[] bridge = new boolean[xs.size()];
        bridge[mainX] = true;
        for (int b = 0; b < 2; b++) bridge[r.nextInt(xs.size())] = true;

        List<float[]> roads = new ArrayList<float[]>(); // x0, y0, x1, y1, kind: for keeping houses off them
        for (int i = 0; i < xs.size(); i++) {
            int x = xs.get(i);
            int kind = i == mainX ? ZcmMap.L_PRIMARY : throughX[i] ? ZcmMap.L_SECONDARY : ZcmMap.L_STREET;
            for (int j = 0; j + 1 < ys.size(); j++) {
                int y0 = ys.get(j), y1 = ys.get(j + 1);
                boolean inTown = inside(x, (y0 + y1) / 2f, cx, cy, townR);
                if (!inTown && !throughX[i]) continue;
                boolean crosses = crossesRiver(x, y0, y1, S, ry, halfW + 8);
                if (crosses && !bridge[i]) continue;
                int y0e = j == 0 && throughX[i] ? 0 : y0, y1e = j + 2 == ys.size() && throughX[i] ? S : y1;
                addLine(m, kind, crosses ? ZcmMap.F_BRIDGE : 0, x, y0e, x, y1e);
                roads.add(new float[]{x, y0e, x, y1e, kind});
            }
        }
        for (int j = 0; j < ys.size(); j++) {
            int y = ys.get(j);
            if (nearRiver(y, S, ry, halfW + 10)) continue;
            int kind = j == mainY ? ZcmMap.L_PRIMARY : throughY[j] ? ZcmMap.L_SECONDARY : ZcmMap.L_STREET;
            for (int i = 0; i + 1 < xs.size(); i++) {
                int x0 = xs.get(i), x1 = xs.get(i + 1);
                boolean inTown = inside((x0 + x1) / 2f, y, cx, cy, townR);
                if (!inTown && !throughY[j]) continue;
                int x0e = i == 0 && throughY[j] ? 0 : x0, x1e = i + 2 == xs.size() && throughY[j] ? S : x1;
                addLine(m, kind, 0, x0e, y, x1e, y);
                roads.add(new float[]{x0e, y, x1e, y, kind});
            }
        }
        m.areas.add(water);

        // ---- blocks: houses, downtown, parks and landmarks
        String[] landmarks = {"Lincoln Elementary School", "County Hospital", "Police Department", "First Church",
                "City Hall", "Fire Station 1", "Public Library", "High School"};
        int[] landmarkKinds = {ZcmMap.K_SCHOOL, ZcmMap.K_HOSPITAL, ZcmMap.K_POLICE, ZcmMap.K_CHURCH, ZcmMap.K_TOWNHALL,
                ZcmMap.K_FIRE, ZcmMap.K_OTHER, ZcmMap.K_SCHOOL};
        int nextLandmark = 0;
        for (int i = 0; i + 1 < xs.size(); i++)
            for (int j = 0; j + 1 < ys.size(); j++) {
                float bx0 = xs.get(i), bx1 = xs.get(i + 1), by0 = ys.get(j), by1 = ys.get(j + 1);
                float mx = (bx0 + bx1) / 2, my = (by0 + by1) / 2;
                if (!inside(mx, my, cx, cy, townR * 0.95f)) continue;
                if (crossesRiver(mx, by0 - 10, by1 + 10, S, ry, halfW + 4)) continue;
                float d = dist(mx, my, cx, cy) / townR;
                float roll = r.nextFloat();
                if (roll < 0.07f && d > 0.15f) {
                    park(m, bx0 + 8, by0 + 8, bx1 - 8, by1 - 8);
                } else if (roll < 0.15f && nextLandmark < landmarks.length && d < 0.7f) {
                    int w = (int) Math.min(bx1 - bx0 - 24, 40 + r.nextInt(30)), h = (int) Math.min(by1 - by0 - 24, 30 + r.nextInt(25));
                    addBuilding(m, landmarkKinds[nextLandmark], 2 + r.nextInt(2), landmarks[nextLandmark], mx - w / 2f, my - h / 2f, w, h);
                    if (landmarkKinds[nextLandmark] == ZcmMap.K_SCHOOL) park(m, bx0 + 8, by0 + 8, bx1 - 8, my - h / 2f - 4);
                    nextLandmark++;
                } else if (d < 0.22f) {
                    frontage(m, r, bx0, by0, bx1, by1, true);
                } else {
                    frontage(m, r, bx0, by0, bx1, by1, false);
                }
            }

        // ---- the country round the town: fields and woods
        for (int n = 0; n < 26; n++) {
            float fx = r.nextFloat() * S, fy = r.nextFloat() * S;
            if (dist(fx, fy, cx, cy) < townR * 1.05f) continue;
            if (crossesRiver(fx, fy - 60, fy + 60, S, ry, halfW + 10)) continue;
            if (r.chance(0.5f)) {
                ZcmMap.Area a = new ZcmMap.Area();
                a.kind = ZcmMap.A_FOREST;
                int sides = 9;
                float rad = 50 + r.nextFloat() * 90;
                int[] p = new int[(sides + 1) * 2];
                for (int s = 0; s <= sides; s++) {
                    double ang = (s % sides) * 6.2832 / sides;
                    float rr = rad * (0.75f + 0.25f * ((s * 7 + n) % 5) / 4f);
                    p[s * 2] = clamp(Math.round(fx + rr * (float) StrictMath.cos(ang)), S);
                    p[s * 2 + 1] = clamp(Math.round(fy + rr * (float) StrictMath.sin(ang)), S);
                }
                a.rings.add(p);
                m.areas.add(0, a);
            } else {
                float w = 80 + r.nextFloat() * 120, h = 60 + r.nextFloat() * 100;
                ZcmMap.Area a = new ZcmMap.Area();
                a.kind = ZcmMap.A_FARM;
                a.rings.add(rect(clamp((int) fx, S), clamp((int) fy, S), clamp((int) (fx + w), S), clamp((int) (fy + h), S)));
                m.areas.add(0, a);
                if (r.chance(0.6f)) addBuilding(m, ZcmMap.K_FARM, 1, "", fx + 6, fy + 6, 14, 10);
            }
        }

        // ---- names
        ZcmMap.Place town = new ZcmMap.Place();
        town.kind = ZcmMap.P_TOWN;
        town.name = m.name;
        town.x = Math.round(cx);
        town.y = Math.round(cy);
        town.population = 6000;
        m.places.add(town);
        Rng hr = new Rng(seed * 31 + 7);
        int h0 = hr.nextInt(HOODS.length);
        float[][] spots = {{0.6f, 0.0f}, {0.0f, -0.6f}, {-0.6f, 0.0f}, {0.0f, 0.75f}};
        for (int s = 0; s < spots.length; s++) {
            ZcmMap.Place p = new ZcmMap.Place();
            p.kind = ZcmMap.P_SUBURB;
            p.name = s == 3 ? "Riverside" : HOODS[(h0 + s * 3) % HOODS.length];
            if (s != 3 && p.name.equals("Riverside")) p.name = "Brookside";
            p.x = Math.round(cx + spots[s][0] * townR);
            p.y = Math.round(s == 3 ? riverY0 + halfW + 50 : cy + spots[s][1] * townR);
            m.places.add(p);
        }
        return m;
    }

    private static void grid(List<Integer> out, float c, int S, Rng r) {
        List<Integer> neg = new ArrayList<Integer>();
        out.add(Math.round(c));
        float p = c;
        while (true) {
            p += 85 + r.nextFloat() * 45;
            if (p > S - 40) break;
            out.add(Math.round(p));
        }
        p = c;
        while (true) {
            p -= 85 + r.nextFloat() * 45;
            if (p < 40) break;
            neg.add(0, Math.round(p));
        }
        out.addAll(0, neg);
    }

    private static int nearest(List<Integer> l, float v) {
        int best = 0;
        for (int i = 1; i < l.size(); i++) if (Math.abs(l.get(i) - v) < Math.abs(l.get(best) - v)) best = i;
        return best;
    }

    private static boolean inside(float x, float y, float cx, float cy, float r) {
        // a squarish town: a superellipse looks more like a grid town than a circle does
        float dx = Math.abs(x - cx) / r, dy = Math.abs(y - cy) / r;
        return dx * dx * dx * dx + dy * dy * dy * dy < 1;
    }

    private static float dist(float x, float y, float cx, float cy) {
        float dx = x - cx, dy = y - cy;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static float riverAt(float x, int S, float[] ry) {
        float f = x / S * (ry.length - 1);
        int i = Math.max(0, Math.min(ry.length - 2, (int) f));
        float t = f - i;
        return ry[i] * (1 - t) + ry[i + 1] * t;
    }

    private static boolean crossesRiver(float x, float y0, float y1, int S, float[] ry, float half) {
        float yr = riverAt(x, S, ry);
        return y0 < yr + half && y1 > yr - half;
    }

    private static boolean nearRiver(float y, int S, float[] ry, float half) {
        for (int i = 0; i < ry.length; i++) if (Math.abs(ry[i] - y) < half) return true;
        return false;
    }

    private static int clamp(int v, int S) {
        return Math.max(0, Math.min(S, v));
    }

    private static int[] rect(int x0, int y0, int x1, int y1) {
        return new int[]{x0, y0, x1, y0, x1, y1, x0, y1, x0, y0};
    }

    private static void addLine(ZcmMap m, int kind, int flags, int x0, int y0, int x1, int y1) {
        ZcmMap.Line l = new ZcmMap.Line();
        l.kind = kind;
        l.flags = flags;
        l.pts = new int[]{x0, y0, x1, y1};
        m.lines.add(l);
    }

    private static void addBuilding(ZcmMap m, int kind, int levels, String name, float x, float y, float w, float h) {
        if (w < 4 || h < 4) return;
        ZcmMap.Building b = new ZcmMap.Building();
        b.kind = kind;
        b.levels = levels;
        b.name = name;
        b.pts = rect(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h));
        m.buildings.add(b);
    }

    private static void park(ZcmMap m, float x0, float y0, float x1, float y1) {
        if (x1 - x0 < 10 || y1 - y0 < 10) return;
        ZcmMap.Area a = new ZcmMap.Area();
        a.kind = ZcmMap.A_PARK;
        a.rings.add(rect(Math.round(x0), Math.round(y0), Math.round(x1), Math.round(y1)));
        m.areas.add(a);
    }

    /** Buildings along the four sides of a block, facing the streets; downtown ones are bigger and taller. */
    private static void frontage(ZcmMap m, Rng r, float x0, float y0, float x1, float y1, boolean downtown) {
        float set = downtown ? 9 : 11, depth = downtown ? 22 : 11, corner = set + 2;
        // north and south sides
        for (int side = 0; side < 2; side++) {
            float y = side == 0 ? y0 + set : y1 - set - depth;
            float x = x0 + corner;
            while (true) {
                float w = downtown ? 16 + r.nextFloat() * 18 : 9 + r.nextFloat() * 4;
                if (x + w > x1 - corner) break;
                float dd = depth * (0.8f + r.nextFloat() * 0.3f);
                float yy = side == 0 ? y : y + depth - dd;
                if (r.chance(downtown ? 0.95f : 0.85f))
                    addBuilding(m, downtown ? (r.chance(0.5f) ? ZcmMap.K_COMMERCIAL : ZcmMap.K_RETAIL) : ZcmMap.K_HOUSE,
                            downtown ? 2 + r.nextInt(4) : 1 + r.nextInt(2), "", x, yy, w, dd);
                x += w + (downtown ? 2 : 4 + r.nextFloat() * 3);
            }
        }
        // east and west sides, between the corners the long sides took
        for (int side = 0; side < 2; side++) {
            float x = side == 0 ? x0 + set : x1 - set - depth;
            float y = y0 + set + depth + 4;
            while (true) {
                float h = downtown ? 16 + r.nextFloat() * 14 : 9 + r.nextFloat() * 4;
                if (y + h > y1 - set - depth - 4) break;
                if (r.chance(0.85f))
                    addBuilding(m, downtown ? ZcmMap.K_OFFICE : ZcmMap.K_HOUSE, downtown ? 2 + r.nextInt(3) : 1 + r.nextInt(2), "",
                            x, y, depth * (0.85f + r.nextFloat() * 0.15f), h);
                y += h + (downtown ? 2 : 4 + r.nextFloat() * 3);
            }
        }
    }
}
