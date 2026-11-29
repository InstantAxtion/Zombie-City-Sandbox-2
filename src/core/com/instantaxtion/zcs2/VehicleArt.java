package com.instantaxtion.zcs2;

/**
 * How each kind of vehicle looks from above, drawn by code. Everything is drawn in the vehicle's own frame: the origin
 * at its middle, +x its nose, L long and W wide in screen pixels (the caller has translated and rotated). Nothing is
 * allocated while drawing: one scratch polygon is reused.
 */
final class VehicleArt {
    static final int GENERIC = 0, SEDAN = 1, HATCH = 2, SUV = 3, PICKUP = 4, VAN = 5, PATROL = 6, SWAT = 7, RIOT = 8,
            AMBULANCE = 9, FIRE = 10, TRUCK = 11, SUPPLY = 12, HUMVEE = 13, APC = 14, TANK = 15, BUS = 16, HELI = 17,
            GUNSHIP = 18, CHOPPER = 19, JET = 20, PLANE = 21,
            // 1.4
            BIKE = 22, POLICE_BIKE = 23, TAXI = 24, DELIVERY = 25, LORRY = 26, TRACTOR = 27, PBOAT = 28, GUNBOAT = 29, LANDING = 30,
            FASTBOAT = 31, LOCO = 32, EVACLOCO = 33, SPGUN = 34, DOZER = 35, ENGINEER = 36, ATTACKJET = 37,
            // 1.7
            ATTACKHELI = 38, RESCUEHELI = 39, RIVERBOAT = 40, MRAP = 41, MLRS = 42;
    /** Livery variants of a patrol car. */
    static final int V_PLAIN = 0, V_K9 = 1, V_TRAFFIC = 2;

    private final float[] p = new float[24];
    /** Seconds, for the light bars and rotors. */
    float time;
    /** Night: lamps lit. */
    boolean night;

    static int style(String id) {
        if (id.equals("car")) return SEDAN;
        if (id.equals("patrol_car")) return PATROL;
        if (id.equals("swat_van")) return SWAT;
        if (id.equals("riot_van")) return RIOT;
        if (id.equals("ambulance")) return AMBULANCE;
        if (id.equals("fire_engine")) return FIRE;
        if (id.equals("army_truck")) return TRUCK;
        if (id.equals("supply_truck")) return SUPPLY;
        if (id.equals("humvee")) return HUMVEE;
        if (id.equals("apc")) return APC;
        if (id.equals("tank")) return TANK;
        if (id.equals("bus") || id.equals("city_bus")) return BUS;
        if (id.equals("police_heli")) return HELI;
        if (id.equals("gunship")) return GUNSHIP;
        if (id.equals("transport_heli")) return CHOPPER;
        if (id.equals("jet")) return JET;
        if (id.equals("transport_plane")) return PLANE;
        if (id.equals("motorbike")) return BIKE;
        if (id.equals("police_bike")) return POLICE_BIKE;
        if (id.equals("taxi")) return TAXI;
        if (id.equals("delivery_van")) return DELIVERY;
        if (id.equals("lorry")) return LORRY;
        if (id.equals("tractor")) return TRACTOR;
        if (id.equals("police_boat")) return PBOAT;
        if (id.equals("gunboat")) return GUNBOAT;
        if (id.equals("landing_craft")) return LANDING;
        if (id.equals("fast_boat")) return FASTBOAT;
        if (id.equals("armoured_train")) return LOCO;
        if (id.equals("evac_train")) return EVACLOCO;
        if (id.equals("sp_artillery")) return SPGUN;
        if (id.equals("armoured_dozer")) return DOZER;
        if (id.equals("engineer_vehicle")) return ENGINEER;
        if (id.equals("attack_jet")) return ATTACKJET;
        if (id.equals("attack_heli")) return ATTACKHELI;
        if (id.equals("rescue_heli")) return RESCUEHELI;
        if (id.equals("river_patrol")) return RIVERBOAT;
        if (id.equals("mrap")) return MRAP;
        if (id.equals("rocket_artillery")) return MLRS;
        return GENERIC;
    }

    /** A city car's body style from its id: mostly saloons, then hatchbacks, SUVs, pickups and vans. */
    static int civStyle(int uid) {
        int h = (int) ((((uid & 0xFFFFFFFFL) * 2654435761L) >>> 7) % 20);
        return h < 7 ? SEDAN : h < 12 ? HATCH : h < 16 ? SUV : h < 18 ? PICKUP : VAN;
    }

    /** How much longer and wider than the type's own size each civil style is drawn. */
    static float lengthOf(int style) {
        return style == HATCH ? 0.86f : style == SUV ? 1.06f : style == PICKUP || style == VAN ? 1.12f : 1;
    }

    static float widthOf(int style) {
        return style == SUV || style == VAN || style == PICKUP ? 1.08f : style == HATCH ? 0.96f : 1;
    }

    static boolean aircraft(int style) {
        return style >= HELI && style <= PLANE || style == ATTACKJET || style == ATTACKHELI || style == RESCUEHELI;
    }

    static boolean boat(int style) {
        return style >= PBOAT && style <= FASTBOAT || style == RIVERBOAT;
    }

    /**
     * Whether a style moves by itself from frame to frame (rotors spinning, a beacon on its own clock): those are
     * drawn as shapes every frame. Every other style is drawn once into a sprite (WorldView.vehicleSprite) for each
     * paint, heading step, size step, light-bar phase, turret step and track phase, and copied after that; the time
     * the light bars flash by (6 and 7 a second) is part of the sprite's key. A new style that animates by time in
     * any other way must be added here.
     */
    static boolean animated(int style) {
        return aircraft(style);
    }

    /** Styles whose gun turns against the hull (the turret's angle is part of their sprite's key). */
    static boolean turreted(int style) {
        return style == HUMVEE || style == APC || style == TANK || style == MRAP || style == RIVERBOAT;
    }

    // ------------------------------------------------------------------ helpers

    static int lighten(int c, float t) {
        return MapPainter.mix(c, 0xFFFFFFFF, t);
    }

    private void quad(Gfx g, float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
        p[0] = ax; p[1] = ay; p[2] = bx; p[3] = by; p[4] = cx; p[5] = cy; p[6] = dx; p[7] = dy;
        g.fillPoly(p, 4);
    }

    private static void rr(Gfx g, float x0, float y0, float x1, float y1, float r) {
        g.fillRoundRect(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0), r);
    }

    private static void rect(Gfx g, float x0, float y0, float x1, float y1) {
        g.fillRect(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0));
    }

    // ------------------------------------------------------------------ the shadow

    /** The soft shadow on the ground under a ground vehicle (or, offset, an aircraft): drawn first. */
    void shadow(Gfx g, GImage soft, int style, float L, float W) {
        if (aircraft(style)) {
            g.color(0x38000000);
            if (style == JET || style == ATTACKJET) {
                jetShape(g, L, W);
            } else if (style == PLANE) {
                rr(g, -L / 2, -W * 0.07f, L / 2, W * 0.07f, W * 0.06f);
                rect(g, -L * 0.02f, -W / 2, L * 0.14f, W / 2);
                rect(g, -L * 0.46f, -W * 0.18f, -L * 0.38f, W * 0.18f);
            } else {
                rr(g, -L * 0.3f, -W * 0.2f, L * 0.4f, W * 0.2f, W * 0.18f);
                rect(g, -L / 2, -W * 0.05f, -L * 0.2f, W * 0.05f);
                g.color(0x16000000);
                float rad = style == CHOPPER ? L * 0.36f : L * 0.5f;
                if (style == CHOPPER) {
                    g.fillCircle(L * 0.3f, 0, rad);
                    g.fillCircle(-L * 0.3f, 0, rad);
                } else g.fillCircle(L * 0.05f, 0, rad);
            }
            return;
        }
        if (boat(style)) {
            // on the water: a darker patch, no hard edge
            g.image(soft, -L * 0.62f, -W * 0.78f, L * 1.24f, W * 1.56f, 0.35f);
            return;
        }
        g.image(soft, -L * 0.62f, -W * 0.78f, L * 1.24f, W * 1.56f, 0.55f);
        g.color(0x40000000);
        rr(g, -L / 2, -W / 2, L / 2, W / 2, W * 0.22f);
    }

    // ------------------------------------------------------------------ the vehicles

    /**
     * Draws one vehicle. col is its paint, stripe its trim (0 for none), lights its light bar (flashing), turret the
     * gun's angle against the hull, tread how far it has rolled (for track marks), detail false for a small
     * simplified drawing.
     */
    void draw(Gfx g, int style, int variant, int col, int stripe, float L, float W, boolean wreck, boolean lights,
              float turret, float tread, boolean detail) {
        if (wreck) col = MapPainter.mix(col, 0xFF2A2522, 0.78f);
        if (!detail) {
            simple(g, style, col, stripe, L, W, wreck, lights);
            return;
        }
        switch (style) {
            case SEDAN: car(g, col, L, W, 0.2f, -0.28f, false, wreck); break;
            case HATCH: car(g, col, L, W, 0.16f, -0.42f, false, wreck); break;
            case SUV: suv(g, col, L, W, wreck); break;
            case PICKUP: pickup(g, col, L, W, wreck); break;
            case VAN: van(g, col, L, W, wreck); break;
            case PATROL: patrol(g, variant, col, stripe, L, W, wreck, lights); break;
            case SWAT: case RIOT: policeVan(g, style, col, stripe, L, W, wreck, lights); break;
            case AMBULANCE: ambulance(g, col, stripe, L, W, wreck, lights); break;
            case FIRE: fireEngine(g, col, L, W, wreck, lights); break;
            case TRUCK: case SUPPLY: truck(g, style, col, L, W, wreck); break;
            case HUMVEE: humvee(g, col, L, W, wreck, turret); break;
            case APC: apc(g, col, L, W, wreck, turret); break;
            case TANK: tank(g, col, L, W, wreck, turret, tread); break;
            case BUS: bus(g, col, stripe, L, W, wreck); break;
            case HELI: case GUNSHIP: case ATTACKHELI: case RESCUEHELI: heli(g, style, col, stripe, L, W, wreck, lights); break;
            case CHOPPER: chopper(g, col, L, W, wreck); break;
            case JET: jet(g, col, L, W, wreck); break;
            case PLANE: plane(g, col, L, W, wreck); break;
            case BIKE: case POLICE_BIKE: bike(g, style, col, stripe, L, W, wreck, lights); break;
            case TAXI: taxi(g, col, L, W, wreck); break;
            case DELIVERY: delivery(g, col, stripe, L, W, wreck); break;
            case LORRY: lorry(g, col, L, W, wreck); break;
            case TRACTOR: tractor(g, col, L, W, wreck); break;
            case PBOAT: case GUNBOAT: case LANDING: case FASTBOAT: case RIVERBOAT: boat(g, style, col, stripe, L, W, wreck, lights, turret); break;
            case LOCO: case EVACLOCO: loco(g, style, col, stripe, L, W, wreck, turret); break;
            case SPGUN: spGun(g, col, L, W, wreck, turret, tread); break;
            case DOZER: dozer(g, col, L, W, wreck, tread); break;
            case ENGINEER: engineerVeh(g, col, L, W, wreck, turret, tread); break;
            case ATTACKJET: attackJet(g, col, L, W, wreck); break;
            case MRAP: mrap(g, col, L, W, wreck, turret); break;
            case MLRS: mlrs(g, col, L, W, wreck, tread); break;
            default: generic(g, col, stripe, L, W, wreck);
        }
        if (wreck) scorch(g, L, W);
    }

    /** Far enough out that details would be noise: a body, its glass, its colours. */
    private void simple(Gfx g, int style, int col, int stripe, float L, float W, boolean wreck, boolean lights) {
        if (style == JET || style == ATTACKJET) {
            g.color(col);
            jetShape(g, L, W);
            return;
        }
        if (boat(style)) {
            g.color(0xFF0E0F11);
            hull(g, L, W, 1, 0.25f);
            g.color(col);
            hull(g, L, W, 0, 0.25f);
            g.color(lighten(col, 0.15f));
            rect(g, -L * 0.2f, -W * 0.25f, L * 0.1f, W * 0.25f);
            navLights(g, L, W, wreck);
            return;
        }
        if (style == BIKE || style == POLICE_BIKE) {
            g.color(0xFF111214);
            rr(g, -L / 2 - 1, -W / 2 - 1, L / 2 + 1, W / 2 + 1, W * 0.4f);
            g.color(col);
            rr(g, -L / 2, -W / 2, L / 2, W / 2, W * 0.4f);
            return;
        }
        if (style == PLANE) {
            g.color(col);
            rr(g, -L / 2, -W * 0.07f, L / 2, W * 0.07f, W * 0.06f);
            rect(g, -L * 0.02f, -W / 2, L * 0.14f, W / 2);
            return;
        }
        if (aircraft(style)) {
            g.color(0x30202020);
            g.fillCircle(0, 0, L * 0.45f);
            g.color(col);
            rr(g, -L * 0.3f, -W * 0.22f, L * 0.4f, W * 0.22f, W * 0.2f);
            rect(g, -L / 2, -W * 0.06f, -L * 0.2f, W * 0.06f);
            return;
        }
        g.color(0xFF111214);
        rr(g, -L / 2 - 1, -W / 2 - 1, L / 2 + 1, W / 2 + 1, W * 0.25f);
        g.color(col);
        rr(g, -L / 2, -W / 2, L / 2, W / 2, W * 0.22f);
        if (style == TANK) {
            g.color(MapPainter.shade(col, 0.7f));
            g.fillCircle(-L * 0.05f, 0, W * 0.3f);
            return;
        }
        boolean box = style == SWAT || style == RIOT || style == AMBULANCE || style == FIRE || style == TRUCK || style == SUPPLY
                || style == BUS || style == VAN;
        g.color(wreck ? 0xFF101010 : 0xFF2A3743);
        if (box) rect(g, L * 0.3f, -W * 0.38f, L * 0.4f, W * 0.38f);
        else rect(g, L * 0.08f, -W * 0.38f, L * 0.22f, W * 0.38f);
        if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L / 2, -W * 0.12f, L * 0.28f, W * 0.12f);
        }
        if (lights && !wreck) {
            boolean on = ((int) (time * 6) & 1) == 0;
            g.color(on ? 0xFFFF3B30 : 0xFF3A6BFF);
            rect(g, -L * 0.06f, -W * 0.4f, L * 0.06f, W * 0.4f);
        }
    }

    private void tyres(Gfx g, float L, float W, float at, float len, float wid) {
        g.color(0xFF111111);
        rr(g, at - len / 2, -W / 2 - wid * 0.25f, at + len / 2, -W / 2 + wid * 0.75f, wid * 0.4f);
        rr(g, at - len / 2, W / 2 + wid * 0.25f, at + len / 2, W / 2 - wid * 0.75f, wid * 0.4f);
    }

    /** The painted shell: a dark outline, the paint, shading down the flanks and a sheen along the middle. */
    private void shell(Gfx g, int col, float x0, float x1, float W, float r) {
        float o = Math.max(0.8f, W * 0.05f);
        g.color(0xFF0E0F11);
        rr(g, x0 - o, -W / 2 - o, x1 + o, W / 2 + o, r + o);
        g.color(MapPainter.shade(col, 0.74f));
        rr(g, x0, -W / 2, x1, W / 2, r);
        g.color(col);
        rr(g, x0 + W * 0.04f, -W * 0.42f, x1 - W * 0.04f, W * 0.42f, r * 0.9f);
        g.color(0x24FFFFFF);
        rr(g, x0 + W * 0.12f, -W * 0.22f, x1 - W * 0.12f, W * 0.08f, r * 0.6f);
    }

    private void glass(Gfx g, boolean wreck) {
        g.color(wreck ? 0xFF0C0C0C : 0xFF23303B);
    }

    private void lamps(Gfx g, float x0, float x1, float W, boolean wreck) {
        if (wreck) return;
        float s = Math.max(1, W * 0.13f);
        g.color(night ? 0xFFFFFBE8 : 0xFFF2EBC8);
        rect(g, x1 - s * 0.7f, -W * 0.44f, x1, -W * 0.44f + s);
        rect(g, x1 - s * 0.7f, W * 0.44f, x1, W * 0.44f - s);
        g.color(night ? 0xFFFF3A30 : 0xFFA81C1C);
        rect(g, x0, -W * 0.44f, x0 + s * 0.6f, -W * 0.44f + s);
        rect(g, x0, W * 0.44f, x0 + s * 0.6f, W * 0.44f - s);
    }

    /**
     * A car's cabin: windscreen from f (fraction of L from the middle, forward) back to the rear window at r; the
     * roof between. Side windows show as a rim of glass round the roof.
     */
    private void cabin(Gfx g, int col, float L, float W, float f, float r, boolean wreck) {
        float fx = f * L, rx = r * L;
        glass(g, wreck);
        // windscreen (raked: wide at the bonnet), side glass, rear window
        quad(g, fx, -W * 0.42f, fx, W * 0.42f, fx - L * 0.13f, W * 0.37f, fx - L * 0.13f, -W * 0.37f);
        rr(g, rx, -W * 0.4f, fx - L * 0.08f, W * 0.4f, W * 0.08f);
        // the roof
        g.color(lighten(col, 0.06f));
        rr(g, rx + L * 0.07f, -W * 0.33f, fx - L * 0.13f, W * 0.33f, W * 0.1f);
        if (!wreck) {
            g.color(0x50FFFFFF);
            quad(g, fx - L * 0.02f, -W * 0.3f, fx - L * 0.02f, -W * 0.1f, fx - L * 0.1f, -W * 0.18f, fx - L * 0.1f, -W * 0.32f);
        }
        // bonnet crease and boot line
        g.color(MapPainter.shade(col, 0.82f));
        g.line(fx + L * 0.02f, -W * 0.2f, L * 0.45f, -W * 0.16f, Math.max(0.6f, W * 0.03f));
        g.line(fx + L * 0.02f, W * 0.2f, L * 0.45f, W * 0.16f, Math.max(0.6f, W * 0.03f));
        // mirrors
        g.color(MapPainter.shade(col, 0.8f));
        rect(g, fx - L * 0.02f, -W * 0.56f, fx - L * 0.07f, -W * 0.46f);
        rect(g, fx - L * 0.02f, W * 0.56f, fx - L * 0.07f, W * 0.46f);
    }

    private void car(Gfx g, int col, float L, float W, float f, float r, boolean roofRails, boolean wreck) {
        tyres(g, L, W, L * 0.3f, L * 0.16f, W * 0.18f);
        tyres(g, L, W, -L * 0.3f, L * 0.16f, W * 0.18f);
        shell(g, col, -L / 2, L / 2, W, W * 0.3f);
        cabin(g, col, L, W, f, r, wreck);
        if (roofRails) {
            g.color(0xFF2A2A2A);
            rect(g, r * L + L * 0.08f, -W * 0.33f, f * L - L * 0.15f, -W * 0.28f);
            rect(g, r * L + L * 0.08f, W * 0.33f, f * L - L * 0.15f, W * 0.28f);
        }
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void suv(Gfx g, int col, float L, float W, boolean wreck) {
        car(g, col, L, W, 0.24f, -0.44f, true, wreck);
        // the spare wheel on the tailgate
        g.color(0xFF181818);
        rr(g, -L / 2 - L * 0.04f, -W * 0.16f, -L / 2 + L * 0.02f, W * 0.16f, W * 0.08f);
    }

    private void pickup(Gfx g, int col, float L, float W, boolean wreck) {
        tyres(g, L, W, L * 0.3f, L * 0.15f, W * 0.18f);
        tyres(g, L, W, -L * 0.3f, L * 0.15f, W * 0.18f);
        shell(g, col, -L / 2, L / 2, W, W * 0.22f);
        cabin(g, col, L, W, 0.24f, -0.06f, wreck);
        // the open bed: its floor, ribs, wheel arches
        g.color(MapPainter.shade(col, 0.55f));
        rect(g, -L * 0.46f, -W * 0.38f, -L * 0.1f, W * 0.38f);
        g.color(MapPainter.shade(col, 0.45f));
        for (int k = 1; k < 4; k++) rect(g, -L * 0.46f, -W * 0.38f + k * W * 0.19f - W * 0.015f, -L * 0.1f, -W * 0.38f + k * W * 0.19f + W * 0.015f);
        g.color(MapPainter.shade(col, 0.68f));
        rr(g, -L * 0.37f, -W * 0.38f, -L * 0.23f, -W * 0.28f, W * 0.04f);
        rr(g, -L * 0.37f, W * 0.38f, -L * 0.23f, W * 0.28f, W * 0.04f);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void van(Gfx g, int col, float L, float W, boolean wreck) {
        tyres(g, L, W, L * 0.3f, L * 0.14f, W * 0.17f);
        tyres(g, L, W, -L * 0.3f, L * 0.14f, W * 0.17f);
        shell(g, col, -L / 2, L / 2, W, W * 0.2f);
        glass(g, wreck);
        quad(g, L * 0.38f, -W * 0.42f, L * 0.38f, W * 0.42f, L * 0.28f, W * 0.4f, L * 0.28f, -W * 0.4f);
        g.color(lighten(col, 0.08f));
        rr(g, -L * 0.46f, -W * 0.38f, L * 0.27f, W * 0.38f, W * 0.08f);
        g.color(MapPainter.shade(col, 0.86f));
        for (int k = 0; k < 4; k++) rect(g, -L * 0.36f + k * L * 0.15f, -W * 0.36f, -L * 0.35f + k * L * 0.15f, W * 0.36f);
        mirrors(g, col, L * 0.3f, W);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void mirrors(Gfx g, int col, float x, float W) {
        g.color(MapPainter.shade(col, 0.6f));
        rect(g, x, -W * 0.58f, x - W * 0.12f, -W * 0.47f);
        rect(g, x, W * 0.58f, x - W * 0.12f, W * 0.47f);
    }

    /** A light bar across the roof at x: red one side, blue the other, alternating. */
    private void lightBar(Gfx g, float x, float W, float depth, boolean lights, boolean wreck) {
        if (wreck) return;
        boolean on = ((int) (time * 6) & 1) == 0;
        g.color(0xFF1A1A1A);
        rr(g, x - depth * 0.6f, -W * 0.42f, x + depth * 0.6f, W * 0.42f, depth * 0.4f);
        g.color(lights ? (on ? 0xFFFF4A3C : 0xFF6A1410) : 0xFF8A2A24);
        rr(g, x - depth * 0.45f, -W * 0.38f, x + depth * 0.45f, -W * 0.03f, depth * 0.3f);
        g.color(lights ? (on ? 0xFF1A3070 : 0xFF4C86FF) : 0xFF2A3C80);
        rr(g, x - depth * 0.45f, W * 0.03f, x + depth * 0.45f, W * 0.38f, depth * 0.3f);
        if (lights) {
            g.color(0xC0FFFFFF);
            g.fillCircle(x, on ? -W * 0.2f : W * 0.2f, depth * 0.3f);
        }
    }

    private void patrol(Gfx g, int variant, int col, int stripe, float L, float W, boolean wreck, boolean lights) {
        tyres(g, L, W, L * 0.3f, L * 0.16f, W * 0.18f);
        tyres(g, L, W, -L * 0.3f, L * 0.16f, W * 0.18f);
        shell(g, col, -L / 2, L / 2, W, W * 0.3f);
        if (!wreck) {
            if (variant == V_TRAFFIC) {
                // battenburg checks down both flanks
                float s = L * 0.08f;
                for (int k = 0; k < 11; k++) {
                    g.color((k & 1) == 0 ? 0xFFF2D21C : 0xFF1C3F9A);
                    float x = -L * 0.44f + k * s;
                    rect(g, x, -W / 2, x + s, -W * 0.34f);
                    g.color((k & 1) == 1 ? 0xFFF2D21C : 0xFF1C3F9A);
                    rect(g, x, W / 2, x + s, W * 0.34f);
                }
            } else {
                // the doors in the force's colour, a black bonnet
                g.color(stripe != 0 ? stripe : 0xFF1C3F9A);
                rect(g, -L * 0.3f, -W / 2, L * 0.18f, -W * 0.3f);
                rect(g, -L * 0.3f, W / 2, L * 0.18f, W * 0.3f);
                g.color(0xFF1A1C20);
                rr(g, L * 0.3f, -W * 0.36f, L * 0.48f, W * 0.36f, W * 0.12f);
            }
        }
        cabin(g, col, L, W, 0.2f, -0.28f, wreck);
        if (!wreck) {
            // the unit number on the roof
            g.color(0xFF111111);
            rect(g, -L * 0.17f, -W * 0.1f, -L * 0.03f, W * 0.1f);
            g.color(0xFFF2F2F2);
            rect(g, -L * 0.15f, -W * 0.05f, -L * 0.13f, W * 0.05f);
            rect(g, -L * 0.1f, -W * 0.05f, -L * 0.06f, W * 0.05f);
        }
        if (variant == V_K9 && !wreck) {
            // the dog's cage behind the rear seats
            g.color(0xFF3A3A3A);
            for (int k = 0; k < 4; k++) rect(g, -L * 0.38f + k * L * 0.03f, -W * 0.3f, -L * 0.37f + k * L * 0.03f, W * 0.3f);
        }
        lightBar(g, L * 0.02f, W, L * 0.08f, lights, wreck);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    /** A box van: a short bonnet and windscreen, then the box. */
    private void policeVan(Gfx g, int style, int col, int stripe, float L, float W, boolean wreck, boolean lights) {
        tyres(g, L, W, L * 0.3f, L * 0.14f, W * 0.17f);
        tyres(g, L, W, -L * 0.28f, L * 0.14f, W * 0.17f);
        shell(g, col, -L / 2, L / 2, W, W * 0.16f);
        glass(g, wreck);
        quad(g, L * 0.4f, -W * 0.42f, L * 0.4f, W * 0.42f, L * 0.3f, W * 0.4f, L * 0.3f, -W * 0.4f);
        if (style == RIOT && !wreck) {
            // mesh guards over the windscreen
            g.color(0xFF9AA0A6);
            for (int k = 0; k < 5; k++) {
                float y = -W * 0.36f + k * W * 0.18f;
                g.line(L * 0.3f, y, L * 0.4f, y, Math.max(0.6f, W * 0.025f));
            }
        }
        // the box roof: panels, a hatch, rails
        g.color(lighten(col, style == SWAT ? 0.1f : 0.05f));
        rr(g, -L * 0.47f, -W * 0.4f, L * 0.29f, W * 0.4f, W * 0.06f);
        g.color(MapPainter.shade(col, 0.85f));
        for (int k = 0; k < 5; k++) rect(g, -L * 0.4f + k * L * 0.14f, -W * 0.38f, -L * 0.39f + k * L * 0.14f, W * 0.38f);
        g.color(MapPainter.shade(col, 0.6f));
        rr(g, -L * 0.2f, -W * 0.16f, -L * 0.04f, W * 0.16f, W * 0.04f);
        if (style == SWAT) {
            g.color(0xFF101418);
            rect(g, -L * 0.45f, -W * 0.36f, L * 0.2f, -W * 0.31f);
            rect(g, -L * 0.45f, W * 0.36f, L * 0.2f, W * 0.31f);
            for (int k = 0; k < 6; k++) rect(g, -L * 0.42f + k * L * 0.1f, -W * 0.36f, -L * 0.41f + k * L * 0.1f, -W * 0.2f);
        } else if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L / 2, -W / 2, L * 0.28f, -W * 0.4f);
            rect(g, -L / 2, W / 2, L * 0.28f, W * 0.4f);
        }
        mirrors(g, col, L * 0.33f, W);
        lightBar(g, L * 0.24f, W, L * 0.06f, lights, wreck);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void ambulance(Gfx g, int col, int stripe, float L, float W, boolean wreck, boolean lights) {
        tyres(g, L, W, L * 0.3f, L * 0.13f, W * 0.17f);
        tyres(g, L, W, -L * 0.28f, L * 0.13f, W * 0.17f);
        shell(g, col, -L / 2, L / 2, W, W * 0.14f);
        if (!wreck) {
            // high-visibility checks down the flanks
            int a = stripe != 0 ? stripe : 0xFF2A9A4A;
            float s = L * 0.075f;
            for (int k = 0; k < 12; k++) {
                g.color((k & 1) == 0 ? a : 0xFFF2D21C);
                float x = -L * 0.48f + k * s;
                rect(g, x, -W / 2, x + s, -W * 0.38f);
                rect(g, x, W / 2, x + s, W * 0.38f);
            }
        }
        glass(g, wreck);
        quad(g, L * 0.42f, -W * 0.4f, L * 0.42f, W * 0.4f, L * 0.33f, W * 0.38f, L * 0.33f, -W * 0.38f);
        // the box, taller than the cab: a lip and the roof
        g.color(MapPainter.shade(col, 0.82f));
        rect(g, -L * 0.48f, -W * 0.44f, L * 0.24f, W * 0.44f);
        g.color(lighten(col, 0.05f));
        rr(g, -L * 0.46f, -W * 0.39f, L * 0.22f, W * 0.39f, W * 0.05f);
        if (!wreck) {
            // a red cross on the roof
            g.color(0xFFD42A2A);
            float cx = -L * 0.12f, cs = W * 0.24f;
            rect(g, cx - cs, -cs * 0.34f, cx + cs, cs * 0.34f);
            rect(g, cx - cs * 0.34f, -cs, cx + cs * 0.34f, cs);
            // corner lamps on the box
            boolean on = ((int) (time * 7) & 1) == 0;
            int lit = lights ? (on ? 0xFFFF4A3C : 0xFF4C86FF) : 0xFF8A2A24;
            g.color(lit);
            g.fillCircle(L * 0.2f, -W * 0.34f, W * 0.06f);
            g.fillCircle(-L * 0.44f, W * 0.34f, W * 0.06f);
            g.color(lights ? (on ? 0xFF4C86FF : 0xFFFF4A3C) : 0xFF2A3C80);
            g.fillCircle(L * 0.2f, W * 0.34f, W * 0.06f);
            g.fillCircle(-L * 0.44f, -W * 0.34f, W * 0.06f);
        }
        mirrors(g, col, L * 0.36f, W);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void fireEngine(Gfx g, int col, float L, float W, boolean wreck, boolean lights) {
        tyres(g, L, W, L * 0.3f, L * 0.1f, W * 0.17f);
        tyres(g, L, W, -L * 0.18f, L * 0.1f, W * 0.17f);
        tyres(g, L, W, -L * 0.32f, L * 0.1f, W * 0.17f);
        shell(g, col, -L / 2, L / 2, W, W * 0.12f);
        glass(g, wreck);
        quad(g, L * 0.45f, -W * 0.42f, L * 0.45f, W * 0.42f, L * 0.37f, W * 0.4f, L * 0.37f, -W * 0.4f);
        g.color(MapPainter.shade(col, 0.88f));
        rr(g, L * 0.2f, -W * 0.4f, L * 0.37f, W * 0.4f, W * 0.05f);
        // the body's lockers and walkway
        g.color(MapPainter.shade(col, 0.8f));
        rect(g, -L * 0.48f, -W * 0.42f, L * 0.18f, W * 0.42f);
        g.color(0xFF8E949A);
        rect(g, -L * 0.48f, -W * 0.3f, L * 0.18f, W * 0.3f);
        if (!wreck) {
            // the ladder: two rails and rungs, on its turntable at the back
            g.color(0xFF505458);
            g.fillCircle(-L * 0.36f, 0, W * 0.2f);
            g.color(0xFFD8DCE0);
            rect(g, -L * 0.4f, -W * 0.18f, L * 0.42f, -W * 0.12f);
            rect(g, -L * 0.4f, W * 0.18f, L * 0.42f, W * 0.12f);
            for (int k = 0; k < 14; k++) {
                float x = -L * 0.38f + k * L * 0.058f;
                rect(g, x, -W * 0.14f, x + Math.max(0.6f, L * 0.012f), W * 0.14f);
            }
            // a hose reel
            g.color(0xFFE0C440);
            g.fillCircle(L * 0.08f, -W * 0.33f, W * 0.08f);
            g.fillCircle(L * 0.08f, W * 0.33f, W * 0.08f);
        }
        lightBar(g, L * 0.32f, W, L * 0.04f, lights, wreck);
        mirrors(g, col, L * 0.4f, W);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void truck(Gfx g, int style, int col, float L, float W, boolean wreck) {
        float tw = W * 0.2f;
        tyres(g, L, W, L * 0.3f, L * 0.12f, tw);
        tyres(g, L, W, -L * 0.17f, L * 0.12f, tw);
        tyres(g, L, W, -L * 0.33f, L * 0.12f, tw);
        // the chassis under the gap between the cab and the bed
        g.color(0xFF1C1C1A);
        rect(g, -L * 0.45f, -W * 0.25f, L * 0.2f, W * 0.25f);
        // the cab
        shell(g, col, L * 0.17f, L / 2, W, W * 0.14f);
        glass(g, wreck);
        quad(g, L * 0.42f, -W * 0.4f, L * 0.42f, W * 0.4f, L * 0.34f, W * 0.38f, L * 0.34f, -W * 0.38f);
        g.color(lighten(col, 0.06f));
        rr(g, L * 0.2f, -W * 0.36f, L * 0.33f, W * 0.36f, W * 0.05f);
        mirrors(g, col, L * 0.36f, W);
        if (style == SUPPLY) {
            // a flatbed of crates under netting
            shell(g, MapPainter.shade(col, 0.8f), -L / 2, L * 0.15f, W, W * 0.06f);
            for (int r = 0; r < 2; r++)
                for (int k = 0; k < 4; k++) {
                    float x = -L * 0.47f + k * L * 0.15f, y = -W * 0.42f + r * W * 0.43f;
                    g.color(wreck ? 0xFF2A2420 : ((k + r) & 1) == 0 ? 0xFF8A6A3E : 0xFF6E5634);
                    rect(g, x, y, x + L * 0.14f, y + W * 0.41f);
                    g.color(0x40000000);
                    rect(g, x, y + W * 0.35f, x + L * 0.14f, y + W * 0.41f);
                }
            g.color(0x80283020);
            g.line(-L * 0.47f, -W * 0.4f, L * 0.13f, W * 0.4f, Math.max(0.6f, W * 0.03f));
            g.line(-L * 0.47f, W * 0.4f, L * 0.13f, -W * 0.4f, Math.max(0.6f, W * 0.03f));
        } else {
            // a canvas tilt over hoops
            int canvas = wreck ? col : MapPainter.mix(col, 0xFF8A8660, 0.35f);
            shell(g, canvas, -L / 2, L * 0.15f, W, W * 0.1f);
            g.color(MapPainter.shade(canvas, 0.78f));
            for (int k = 0; k < 6; k++) {
                float x = -L * 0.44f + k * L * 0.11f;
                rect(g, x, -W * 0.48f, x + Math.max(0.8f, L * 0.015f), W * 0.48f);
            }
            g.color(0x28FFFFFF);
            rect(g, -L * 0.48f, -W * 0.08f, L * 0.13f, W * 0.06f);
        }
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    /** A gun on a pivot at (x, 0), pointing a radians off the nose. */
    private void gun(Gfx g, float x, float a, float len, float th, int col) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        g.color(0xFF141414);
        g.line(x, 0, x + c * len, s * len, th + Math.max(0.6f, th * 0.4f));
        g.color(col);
        g.line(x, 0, x + c * len, s * len, th);
    }

    private void humvee(Gfx g, int col, float L, float W, boolean wreck, float turret) {
        float tw = W * 0.22f;
        tyres(g, L, W, L * 0.3f, L * 0.18f, tw);
        tyres(g, L, W, -L * 0.3f, L * 0.18f, tw);
        shell(g, col, -L / 2, L / 2, W, W * 0.12f);
        // the bonnet's grille slats and bulge
        g.color(MapPainter.shade(col, 0.8f));
        rr(g, L * 0.2f, -W * 0.22f, L * 0.46f, W * 0.22f, W * 0.06f);
        g.color(0xFF1C1E18);
        for (int k = 0; k < 4; k++) rect(g, L * 0.46f, -W * 0.3f + k * W * 0.18f, L * 0.49f, -W * 0.22f + k * W * 0.18f);
        glass(g, wreck);
        rect(g, L * 0.1f, -W * 0.4f, L * 0.17f, W * 0.4f);
        g.color(lighten(col, 0.05f));
        rr(g, -L * 0.46f, -W * 0.4f, L * 0.1f, W * 0.4f, W * 0.06f);
        // stowage on the back
        g.color(MapPainter.shade(col, 0.7f));
        rect(g, -L * 0.46f, -W * 0.36f, -L * 0.36f, W * 0.36f);
        // the gunner's ring, shield and gun
        g.color(MapPainter.shade(col, 0.6f));
        g.fillCircle(-L * 0.12f, 0, W * 0.24f);
        if (!wreck) {
            float c = (float) Math.cos(turret), s = (float) Math.sin(turret);
            g.color(MapPainter.shade(col, 0.85f));
            g.line(-L * 0.12f + c * W * 0.2f - s * W * 0.18f, s * W * 0.2f + c * W * 0.18f, -L * 0.12f + c * W * 0.2f + s * W * 0.18f, s * W * 0.2f - c * W * 0.18f, W * 0.08f);
            gun(g, -L * 0.12f, turret, L * 0.34f, Math.max(0.8f, W * 0.07f), 0xFF2A2A28);
            g.color(0xFF4A4A3A);
            g.fillCircle(-L * 0.12f, 0, W * 0.1f);
        }
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    /** An MRAP: a tall boxy armoured truck on big wheels, a V-hull nose and a gun on the roof. */
    private void mrap(Gfx g, int col, float L, float W, boolean wreck, float turret) {
        float tw = W * 0.24f;
        tyres(g, L, W, L * 0.3f, L * 0.16f, tw);
        tyres(g, L, W, -L * 0.28f, L * 0.16f, tw);
        shell(g, col, -L / 2, L / 2, W, W * 0.08f);
        // the angled nose and the armoured glass
        g.color(MapPainter.shade(col, 0.78f));
        quad(g, L * 0.3f, -W * 0.46f, L * 0.5f, -W * 0.3f, L * 0.5f, W * 0.3f, L * 0.3f, W * 0.46f);
        glass(g, wreck);
        rect(g, L * 0.16f, -W * 0.4f, L * 0.26f, W * 0.4f);
        g.color(lighten(col, 0.06f));
        rr(g, -L * 0.48f, -W * 0.44f, L * 0.14f, W * 0.44f, W * 0.05f);
        // the rear door and roof hatches
        g.color(MapPainter.shade(col, 0.68f));
        rect(g, -L * 0.48f, -W * 0.2f, -L * 0.44f, W * 0.2f);
        rect(g, -L * 0.3f, -W * 0.3f, -L * 0.2f, -W * 0.12f);
        g.color(MapPainter.shade(col, 0.6f));
        g.fillCircle(-L * 0.04f, 0, W * 0.2f);
        if (!wreck) gun(g, -L * 0.04f, turret, L * 0.3f, Math.max(0.8f, W * 0.07f), 0xFF2A2A28);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    /** A rocket launcher: a tracked chassis, the cab up front and a box of rocket tubes on the back. */
    private void mlrs(Gfx g, int col, float L, float W, boolean wreck, float tread) {
        tracks(g, L, W, W * 0.24f, tread);
        shell(g, col, -L * 0.47f, L * 0.47f, W * 0.62f, W * 0.06f);
        g.color(MapPainter.shade(col, 0.85f));
        rr(g, L * 0.22f, -W * 0.3f, L * 0.46f, W * 0.3f, W * 0.05f);
        glass(g, wreck);
        rect(g, L * 0.4f, -W * 0.24f, L * 0.45f, W * 0.24f);
        // the launcher box and the mouths of its twelve tubes
        g.color(0xFF0E0F11);
        rr(g, -L * 0.44f, -W * 0.36f, L * 0.14f, W * 0.36f, W * 0.04f);
        g.color(MapPainter.shade(col, 0.92f));
        rr(g, -L * 0.42f, -W * 0.33f, L * 0.12f, W * 0.33f, W * 0.03f);
        if (!wreck) {
            g.color(0xFF1C1C1A);
            for (int a = 0; a < 2; a++)
                for (int b = 0; b < 6; b++) {
                    float cx = -L * 0.38f + a * L * 0.42f, cy = -W * 0.25f + b * W * 0.1f;
                    g.fillCircle(cx, cy, Math.max(0.5f, W * 0.035f));
                }
        }
        lamps(g, -L * 0.47f, L * 0.47f, W * 0.62f, wreck);
    }

    private void apc(Gfx g, int col, float L, float W, boolean wreck, float turret) {
        float tw = W * 0.2f;
        for (int k = 0; k < 4; k++) tyres(g, L, W, L * 0.3f - k * L * 0.19f, L * 0.13f, tw);
        // a boat hull: the wedge nose
        float o = Math.max(0.8f, W * 0.05f);
        g.color(0xFF0E0F11);
        p[0] = L / 2 + o; p[1] = -W * 0.25f; p[2] = L / 2 + o; p[3] = W * 0.25f; p[4] = L * 0.3f; p[5] = W / 2 + o;
        p[6] = -L / 2 - o; p[7] = W / 2 + o; p[8] = -L / 2 - o; p[9] = -W / 2 - o; p[10] = L * 0.3f; p[11] = -W / 2 - o;
        g.fillPoly(p, 6);
        g.color(MapPainter.shade(col, 0.76f));
        p[0] = L / 2; p[1] = -W * 0.25f; p[2] = L / 2; p[3] = W * 0.25f; p[4] = L * 0.3f; p[5] = W / 2;
        p[6] = -L / 2; p[7] = W / 2; p[8] = -L / 2; p[9] = -W / 2; p[10] = L * 0.3f; p[11] = -W / 2;
        g.fillPoly(p, 6);
        g.color(col);
        p[0] = L * 0.42f; p[1] = -W * 0.2f; p[2] = L * 0.42f; p[3] = W * 0.2f; p[4] = L * 0.26f; p[5] = W * 0.38f;
        p[6] = -L * 0.46f; p[7] = W * 0.38f; p[8] = -L * 0.46f; p[9] = -W * 0.38f; p[10] = L * 0.26f; p[11] = -W * 0.38f;
        g.fillPoly(p, 6);
        // the driver's vision blocks, the hatches, the engine grille
        glass(g, wreck);
        rect(g, L * 0.33f, -W * 0.14f, L * 0.37f, W * 0.02f);
        g.color(MapPainter.shade(col, 0.7f));
        rr(g, -L * 0.42f, -W * 0.3f, -L * 0.3f, -W * 0.06f, W * 0.04f);
        rr(g, -L * 0.42f, W * 0.3f, -L * 0.3f, W * 0.06f, W * 0.04f);
        for (int k = 0; k < 4; k++) rect(g, L * 0.12f + k * L * 0.03f, W * 0.12f, L * 0.13f + k * L * 0.03f, W * 0.32f);
        if (!wreck) {
            // the turret and its cannon
            g.color(0xFF0E0F11);
            g.fillCircle(-L * 0.04f, 0, W * 0.27f);
            g.color(MapPainter.shade(col, 0.88f));
            g.fillCircle(-L * 0.04f, 0, W * 0.24f);
            gun(g, -L * 0.04f, turret, L * 0.42f, Math.max(0.9f, W * 0.08f), 0xFF2A2C28);
            g.color(lighten(col, 0.08f));
            g.fillCircle(-L * 0.04f - (float) Math.cos(turret) * W * 0.06f, -(float) Math.sin(turret) * W * 0.06f, W * 0.1f);
        }
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void tank(Gfx g, int col, float L, float W, boolean wreck, float turret, float tread) {
        // the tracks: dark belts with their links moving as it rolls
        float tw = W * 0.24f;
        g.color(0xFF141412);
        rr(g, -L / 2, -W / 2, L / 2, -W / 2 + tw, tw * 0.4f);
        rr(g, -L / 2, W / 2, L / 2, W / 2 - tw, tw * 0.4f);
        g.color(0xFF3A3A34);
        float step = Math.max(2f, L * 0.06f), ph = ((tread % step) + step) % step;
        for (float x = -L / 2 + ph; x < L / 2; x += step) {
            float lw = Math.max(0.7f, step * 0.3f);
            rect(g, x, -W / 2 + tw * 0.1f, x + lw, -W / 2 + tw * 0.9f);
            rect(g, x, W / 2 - tw * 0.1f, x + lw, W / 2 - tw * 0.9f);
        }
        // the hull and its deck
        shell(g, col, -L * 0.47f, L * 0.47f, W * 0.62f, W * 0.06f);
        g.color(MapPainter.shade(col, 0.82f));
        quad(g, L * 0.47f, -W * 0.31f, L * 0.47f, W * 0.31f, L * 0.36f, W * 0.24f, L * 0.36f, -W * 0.24f);
        // the engine deck's grilles at the back
        g.color(MapPainter.shade(col, 0.62f));
        for (int k = 0; k < 5; k++) rect(g, -L * 0.44f + k * L * 0.035f, -W * 0.22f, -L * 0.43f + k * L * 0.035f, W * 0.22f);
        // fenders: stowage boxes on each side
        g.color(MapPainter.shade(col, 0.9f));
        rect(g, -L * 0.3f, -W * 0.38f, L * 0.25f, -W * 0.3f);
        rect(g, -L * 0.3f, W * 0.38f, L * 0.25f, W * 0.3f);
        // the turret: a flattened hexagon on its ring, turned to its target
        float tx = -L * 0.04f, c = (float) Math.cos(turret), s = (float) Math.sin(turret);
        float tl = L * 0.26f, tb = W * 0.3f;
        // barrel first so the turret overlaps its root
        {
            float bl = L * 0.62f, bt = Math.max(1.2f, W * 0.1f);
            gun(g, tx, turret, bl, bt, MapPainter.shade(col, 0.8f));
            g.color(0xFF1A1A18);
            g.fillCircle(tx + c * bl, s * bl, bt * 0.8f);
            g.color(MapPainter.shade(col, 0.7f));
            g.line(tx + c * bl * 0.55f, s * bl * 0.55f, tx + c * bl * 0.65f, s * bl * 0.65f, bt * 1.5f);
        }
        float[] q = p;
        int n = 0;
        for (int k = 0; k < 7; k++) {
            float lx = HX[k] * tl, ly = HY[k] * tb;
            q[n++] = tx + lx * c - ly * s;
            q[n++] = lx * s + ly * c;
        }
        g.color(0xFF0E0F11);
        g.fillCircle(tx, 0, tb * 1.08f);
        g.color(MapPainter.shade(col, 0.9f));
        g.fillPoly(q, 7);
        // its top: lighter, the hatches, the commander's gun
        g.color(lighten(col, 0.08f));
        g.fillCircle(tx - c * tl * 0.2f, -s * tl * 0.2f, tb * 0.62f);
        g.color(MapPainter.shade(col, 0.6f));
        float hxx = tx - c * tl * 0.35f + s * tb * 0.45f, hyy = -s * tl * 0.35f - c * tb * 0.45f;
        g.fillCircle(hxx, hyy, tb * 0.28f);
        g.fillCircle(tx - c * tl * 0.35f - s * tb * 0.45f, -s * tl * 0.35f + c * tb * 0.45f, tb * 0.22f);
        g.color(0xFF22221E);
        g.line(hxx, hyy, hxx + c * tl * 0.5f, hyy + s * tl * 0.5f, Math.max(0.6f, W * 0.035f));
    }

    private static final float[] HX = {1f, 0.45f, -0.75f, -1f, -1f, -0.75f, 0.45f};
    private static final float[] HY = {0f, 1f, 1f, 0.55f, -0.55f, -1f, -1f};

    private void bus(Gfx g, int col, int stripe, float L, float W, boolean wreck) {
        tyres(g, L, W, L * 0.33f, L * 0.08f, W * 0.15f);
        tyres(g, L, W, -L * 0.27f, L * 0.08f, W * 0.15f);
        shell(g, col, -L / 2, L / 2, W, W * 0.16f);
        // the windows: a band down each side, the windscreen wrapping the front
        glass(g, wreck);
        rect(g, -L * 0.44f, -W * 0.46f, L * 0.42f, -W * 0.36f);
        rect(g, -L * 0.44f, W * 0.46f, L * 0.42f, W * 0.36f);
        rr(g, L * 0.4f, -W * 0.44f, L * 0.49f, W * 0.44f, W * 0.08f);
        g.color(col);
        for (int k = 0; k < 8; k++) {
            float x = -L * 0.36f + k * L * 0.1f;
            rect(g, x, -W * 0.47f, x + Math.max(0.7f, L * 0.012f), -W * 0.35f);
            rect(g, x, W * 0.47f, x + Math.max(0.7f, L * 0.012f), W * 0.35f);
        }
        // the roof: pale, with the air-conditioning pod and hatches
        int roof = wreck ? col : MapPainter.mix(col, 0xFFE8EAEC, 0.7f);
        g.color(roof);
        rr(g, -L * 0.46f, -W * 0.34f, L * 0.4f, W * 0.34f, W * 0.08f);
        if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L * 0.46f, -W * 0.34f, L * 0.4f, -W * 0.28f);
            rect(g, -L * 0.46f, W * 0.34f, L * 0.4f, W * 0.28f);
        }
        g.color(MapPainter.shade(roof, 0.82f));
        rr(g, -L * 0.42f, -W * 0.22f, -L * 0.2f, W * 0.22f, W * 0.05f);
        g.color(MapPainter.shade(roof, 0.7f));
        for (int k = 0; k < 4; k++) rect(g, -L * 0.4f, -W * 0.18f + k * W * 0.12f, -L * 0.22f, -W * 0.16f + k * W * 0.12f);
        rr(g, L * 0.02f, -W * 0.12f, L * 0.1f, W * 0.12f, W * 0.03f);
        rr(g, L * 0.22f, -W * 0.12f, L * 0.3f, W * 0.12f, W * 0.03f);
        mirrors(g, col, L * 0.46f, W);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    /** A rotor: a blurred disc, its tip ring and two faint blades. */
    private void rotor(Gfx g, float x, float rad, float speed) {
        g.color(0x16101010);
        g.fillCircle(x, 0, rad);
        g.color(0x30FFFFFF);
        g.strokeCircle(x, 0, rad, Math.max(0.6f, rad * 0.03f));
        float a = time * speed;
        g.color(0x80222222);
        for (int k = 0; k < 2; k++) {
            float c = (float) Math.cos(a + k * 1.5708f) * rad, s = (float) Math.sin(a + k * 1.5708f) * rad;
            g.line(x - c, -s, x + c, s, Math.max(0.8f, rad * 0.06f));
        }
        g.color(0xFF2A2A2A);
        g.fillCircle(x, 0, Math.max(1, rad * 0.08f));
    }

    private void heli(Gfx g, int style, int col, int stripe, float L, float W, boolean wreck, boolean lights) {
        boolean gun = style == GUNSHIP || style == ATTACKHELI;
        // (an attack helicopter: a slim tandem fuselage)
        float fw = style == ATTACKHELI ? W * 0.22f : gun ? W * 0.3f : W * 0.42f;
        // tail boom, fin and tail rotor
        g.color(0xFF0E0F11);
        rect(g, -L / 2, -W * 0.07f, -L * 0.1f, W * 0.07f);
        g.color(col);
        rect(g, -L / 2, -W * 0.05f, -L * 0.1f, W * 0.05f);
        g.color(MapPainter.shade(col, 0.7f));
        rect(g, -L * 0.48f, -W * 0.2f, -L * 0.42f, W * 0.2f);
        g.color(0x50202020);
        g.fillCircle(-L * 0.46f, W * 0.14f, W * 0.13f);
        if (gun) {
            // stub wings with rocket pods
            g.color(MapPainter.shade(col, 0.8f));
            rect(g, -L * 0.04f, -W * 0.42f, L * 0.06f, W * 0.42f);
            g.color(0xFF22241E);
            rr(g, -L * 0.07f, -W * 0.42f, L * 0.1f, -W * 0.3f, W * 0.05f);
            rr(g, -L * 0.07f, W * 0.42f, L * 0.1f, W * 0.3f, W * 0.05f);
        } else {
            // skids
            g.color(0xFF2A2A2A);
            rect(g, -L * 0.2f, -fw * 0.62f, L * 0.24f, -fw * 0.56f);
            rect(g, -L * 0.2f, fw * 0.62f, L * 0.24f, fw * 0.56f);
        }
        // the fuselage and its canopy
        shell(g, col, -L * 0.22f, L * 0.34f, fw, fw * 0.48f);
        if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L * 0.2f, -fw * 0.1f, L * 0.1f, fw * 0.1f);
        }
        glass(g, wreck);
        rr(g, L * 0.12f, -fw * 0.36f, L * 0.34f, fw * 0.36f, fw * 0.34f);
        if (!wreck) {
            g.color(0x60FFFFFF);
            rr(g, L * 0.2f, -fw * 0.28f, L * 0.29f, -fw * 0.1f, fw * 0.08f);
        }
        if (style == RESCUEHELI && !wreck) {
            // a red cross on the cabin roof
            g.color(0xFFF4F4F0);
            rect(g, -L * 0.12f, -fw * 0.3f, L * 0.08f, fw * 0.3f);
            g.color(0xFFC82020);
            rect(g, -L * 0.06f, -fw * 0.26f, L * 0.02f, fw * 0.26f);
            rect(g, -L * 0.1f, -fw * 0.08f, L * 0.06f, fw * 0.08f);
        }
        if (gun) {
            // the chin gun
            g.color(0xFF1C1C1C);
            g.line(L * 0.3f, 0, L * 0.48f, 0, Math.max(0.8f, W * 0.04f));
        }
        if (lights && !wreck && ((int) (time * 3) & 1) == 0) {
            g.color(0xFFFF4040);
            g.fillCircle(-L * 0.05f, 0, Math.max(1, W * 0.04f));
        }
        if (!wreck) rotor(g, L * 0.05f, L * 0.5f, 31);
    }

    /** A twin-rotor transport: a long fuselage, a rotor at each end. */
    private void chopper(Gfx g, int col, float L, float W, boolean wreck) {
        float fw = W * 0.34f;
        shell(g, col, -L * 0.44f, L * 0.44f, fw, fw * 0.4f);
        g.color(MapPainter.shade(col, 0.8f));
        rect(g, -L * 0.42f, -fw * 0.18f, L * 0.3f, fw * 0.18f);
        g.color(MapPainter.shade(col, 0.66f));
        rr(g, -L * 0.42f, -fw * 0.6f, -L * 0.24f, -fw * 0.44f, fw * 0.08f);
        rr(g, -L * 0.42f, fw * 0.6f, -L * 0.24f, fw * 0.44f, fw * 0.08f);
        glass(g, wreck);
        rr(g, L * 0.32f, -fw * 0.36f, L * 0.44f, fw * 0.36f, fw * 0.3f);
        if (!wreck) {
            rotor(g, L * 0.3f, L * 0.36f, 27);
            rotor(g, -L * 0.3f, L * 0.36f, -27);
        }
    }

    private void jetShape(Gfx g, float L, float W) {
        float[] q = p;
        q[0] = L / 2; q[1] = 0;
        q[2] = L * 0.18f; q[3] = -W * 0.1f;
        q[4] = -L * 0.12f; q[5] = -W / 2;
        q[6] = -L * 0.26f; q[7] = -W / 2;
        q[8] = -L * 0.2f; q[9] = -W * 0.12f;
        q[10] = -L * 0.38f; q[11] = -W * 0.26f;
        q[12] = -L / 2; q[13] = -W * 0.26f;
        q[14] = -L * 0.44f; q[15] = 0;
        q[16] = -L / 2; q[17] = W * 0.26f;
        q[18] = -L * 0.38f; q[19] = W * 0.26f;
        q[20] = -L * 0.2f; q[21] = W * 0.12f;
        q[22] = -L * 0.26f; q[23] = W / 2;
        g.fillPoly(q, 12);
        // (the last wing tip back to the nose closes the outline)
        quad(g, -L * 0.26f, W / 2, -L * 0.12f, W / 2, L * 0.18f, W * 0.1f, L / 2, 0);
    }

    private void jet(Gfx g, int col, float L, float W, boolean wreck) {
        g.color(0xFF101214);
        g.save();
        g.scale(1.07f);
        jetShape(g, L, W);
        g.restore();
        g.color(lighten(col, 0.12f));
        jetShape(g, L, W);
        g.color(col);
        rr(g, -L * 0.44f, -W * 0.07f, L * 0.36f, W * 0.07f, W * 0.06f);
        g.color(lighten(col, 0.1f));
        quad(g, -L * 0.1f, -W * 0.08f, -L * 0.14f, -W * 0.42f, -L * 0.2f, -W * 0.42f, -L * 0.2f, -W * 0.08f);
        quad(g, -L * 0.1f, W * 0.08f, -L * 0.14f, W * 0.42f, -L * 0.2f, W * 0.42f, -L * 0.2f, W * 0.08f);
        glass(g, wreck);
        rr(g, L * 0.16f, -W * 0.04f, L * 0.32f, W * 0.04f, W * 0.04f);
        if (!wreck) {
            g.color(0x70FFFFFF);
            rect(g, L * 0.22f, -W * 0.025f, L * 0.29f, -W * 0.005f);
            g.color(0xD0FFB050);
            g.fillCircle(-L * 0.47f, 0, W * 0.06f);
        }
    }

    private void plane(Gfx g, int col, float L, float W, boolean wreck) {
        int dark = MapPainter.shade(col, 0.75f);
        // the wings: straight, high, with four engines
        g.color(0xFF0E0F11);
        rect(g, -L * 0.03f, -W / 2 - 1, L * 0.15f, W / 2 + 1);
        g.color(dark);
        rect(g, -L * 0.02f, -W / 2, L * 0.14f, W / 2);
        g.color(col);
        rect(g, L * 0.02f, -W / 2, L * 0.13f, W / 2);
        for (int k = -2; k <= 2; k++) {
            if (k == 0) continue;
            float y = k * W * 0.16f;
            g.color(0xFF2A2C2E);
            rr(g, L * 0.08f, y - W * 0.025f, L * 0.2f, y + W * 0.025f, W * 0.02f);
            if (!wreck) {
                g.color(0x30FFFFFF);
                g.fillCircle(L * 0.21f, y, W * 0.06f);
            }
        }
        // the tailplane and fin
        g.color(dark);
        rect(g, -L * 0.47f, -W * 0.18f, -L * 0.38f, W * 0.18f);
        g.color(MapPainter.shade(col, 0.6f));
        rect(g, -L * 0.48f, -W * 0.012f, -L * 0.3f, W * 0.012f);
        // the fuselage
        shell(g, col, -L / 2, L / 2, W * 0.14f, W * 0.07f);
        glass(g, wreck);
        rr(g, L * 0.42f, -W * 0.04f, L * 0.47f, W * 0.04f, W * 0.02f);
    }

    private void generic(Gfx g, int col, int stripe, float L, float W, boolean wreck) {
        tyres(g, L, W, L * 0.3f, L * 0.15f, W * 0.17f);
        tyres(g, L, W, -L * 0.3f, L * 0.15f, W * 0.17f);
        shell(g, col, -L / 2, L / 2, W, W * 0.2f);
        glass(g, wreck);
        rect(g, L * 0.18f, -W * 0.38f, L * 0.28f, W * 0.38f);
        if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L / 2, -W * 0.1f, L * 0.16f, W * 0.1f);
        }
        lamps(g, -L / 2, L / 2, W, wreck);
    }


    // ------------------------------------------------------------------ 1.4: bikes, the city's vans and lorries, boats, trains, engineers

    private void bike(Gfx g, int style, int col, int stripe, float L, float W, boolean wreck, boolean lights) {
        // two wheels in line, the frame and tank between, the rider's helmet and shoulders over it
        g.color(0xFF111111);
        rr(g, L * 0.22f, -W * 0.14f, L / 2, W * 0.14f, W * 0.12f);
        rr(g, -L / 2, -W * 0.16f, -L * 0.2f, W * 0.16f, W * 0.12f);
        g.color(0xFF0E0F11);
        rr(g, -L * 0.3f, -W * 0.3f, L * 0.32f, W * 0.3f, W * 0.2f);
        g.color(col);
        rr(g, -L * 0.26f, -W * 0.24f, L * 0.28f, W * 0.24f, W * 0.18f);
        if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L * 0.2f, -W * 0.08f, L * 0.24f, W * 0.08f);
        }
        // handlebars
        g.color(0xFF2A2A2A);
        g.line(L * 0.3f, -W * 0.5f, L * 0.3f, W * 0.5f, Math.max(0.6f, W * 0.1f));
        if (!wreck) {
            // the rider
            g.color(0xFF2A2C30);
            rr(g, -L * 0.16f, -W * 0.42f, L * 0.08f, W * 0.42f, W * 0.2f);
            g.color(style == POLICE_BIKE ? 0xFFF2F2F2 : 0xFF1A1A1A);
            g.fillCircle(L * 0.02f, 0, W * 0.24f);
            g.color(0x60FFFFFF);
            g.fillCircle(L * 0.06f, -W * 0.06f, W * 0.08f);
            g.color(night ? 0xFFFFFBE8 : 0xFFF2EBC8);
            g.fillCircle(L * 0.48f, 0, W * 0.1f);
            g.color(night ? 0xFFFF3A30 : 0xFFA81C1C);
            g.fillCircle(-L * 0.48f, 0, W * 0.08f);
            if (style == POLICE_BIKE && lights) {
                boolean on = ((int) (time * 6) & 1) == 0;
                g.color(on ? 0xFFFF4A3C : 0xFF4C86FF);
                g.fillCircle(-L * 0.34f, on ? -W * 0.2f : W * 0.2f, W * 0.12f);
            }
        }
    }

    private void taxi(Gfx g, int col, float L, float W, boolean wreck) {
        car(g, col, L, W, 0.2f, -0.28f, false, wreck);
        if (wreck) return;
        // the roof sign, chequered sills
        g.color(0xFF1A1A1A);
        rr(g, -L * 0.1f, -W * 0.16f, L * 0.0f, W * 0.16f, W * 0.04f);
        g.color(night ? 0xFFFFF4B0 : 0xFFF8F0D0);
        rr(g, -L * 0.09f, -W * 0.14f, -L * 0.01f, W * 0.14f, W * 0.03f);
        g.color(0xFF1A1A1A);
        for (int k = 0; k < 6; k++) {
            float x = -L * 0.3f + k * L * 0.1f;
            rect(g, x, -W * 0.5f, x + L * 0.05f, -W * 0.44f);
            rect(g, x + L * 0.05f, W * 0.5f, x + L * 0.1f, W * 0.44f);
        }
    }

    private void delivery(Gfx g, int col, int stripe, float L, float W, boolean wreck) {
        tyres(g, L, W, L * 0.3f, L * 0.13f, W * 0.17f);
        tyres(g, L, W, -L * 0.3f, L * 0.13f, W * 0.17f);
        // a cab and a tall box body
        shell(g, col, -L / 2, L * 0.24f, W, W * 0.08f);
        shell(g, MapPainter.shade(col, 0.95f), L * 0.2f, L / 2, W * 0.92f, W * 0.2f);
        glass(g, wreck);
        quad(g, L * 0.45f, -W * 0.4f, L * 0.45f, W * 0.4f, L * 0.36f, W * 0.38f, L * 0.36f, -W * 0.38f);
        g.color(lighten(col, 0.1f));
        rr(g, -L * 0.46f, -W * 0.4f, L * 0.2f, W * 0.4f, W * 0.04f);
        if (stripe != 0 && !wreck) {
            g.color(stripe);
            rect(g, -L * 0.46f, -W * 0.48f, L * 0.2f, -W * 0.36f);
            rect(g, -L * 0.46f, W * 0.48f, L * 0.2f, W * 0.36f);
            g.fillCircle(-L * 0.12f, 0, W * 0.16f);
        }
        mirrors(g, col, L * 0.38f, W);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void lorry(Gfx g, int col, float L, float W, boolean wreck) {
        float tw = W * 0.2f;
        tyres(g, L, W, L * 0.36f, L * 0.08f, tw);
        tyres(g, L, W, L * 0.18f, L * 0.08f, tw);
        tyres(g, L, W, -L * 0.24f, L * 0.08f, tw);
        tyres(g, L, W, -L * 0.36f, L * 0.08f, tw);
        // the tractor unit and a long box trailer, grey with the haulier's colour on the cab
        shell(g, col, L * 0.26f, L / 2, W, W * 0.14f);
        glass(g, wreck);
        quad(g, L * 0.46f, -W * 0.42f, L * 0.46f, W * 0.42f, L * 0.4f, W * 0.4f, L * 0.4f, -W * 0.4f);
        g.color(lighten(col, 0.08f));
        rr(g, L * 0.28f, -W * 0.38f, L * 0.39f, W * 0.38f, W * 0.05f);
        int box = wreck ? col : 0xFFDADCDE;
        shell(g, box, -L / 2, L * 0.24f, W, W * 0.05f);
        g.color(MapPainter.shade(box, 0.86f));
        for (int k = 0; k < 9; k++) rect(g, -L * 0.46f + k * L * 0.08f, -W * 0.44f, -L * 0.455f + k * L * 0.08f, W * 0.44f);
        mirrors(g, col, L * 0.42f, W);
        lamps(g, -L / 2, L / 2, W, wreck);
    }

    private void tractor(Gfx g, int col, float L, float W, boolean wreck) {
        // big rear wheels, small front ones, the bonnet and an open cab
        g.color(0xFF111111);
        rr(g, -L * 0.42f, -W * 0.62f, -L * 0.02f, -W * 0.3f, W * 0.1f);
        rr(g, -L * 0.42f, W * 0.62f, -L * 0.02f, W * 0.3f, W * 0.1f);
        rr(g, L * 0.24f, -W * 0.5f, L * 0.44f, -W * 0.3f, W * 0.08f);
        rr(g, L * 0.24f, W * 0.5f, L * 0.44f, W * 0.3f, W * 0.08f);
        g.color(0xFF2A2A2A);
        for (int k = 0; k < 4; k++) {
            float x = -L * 0.38f + k * L * 0.1f;
            rect(g, x, -W * 0.62f, x + L * 0.03f, -W * 0.56f);
            rect(g, x, W * 0.62f, x + L * 0.03f, W * 0.56f);
        }
        shell(g, col, L * 0.0f, L / 2, W * 0.5f, W * 0.1f);
        shell(g, col, -L / 2, L * 0.04f, W * 0.62f, W * 0.08f);
        g.color(0xFF2A2C2E);
        g.fillCircle(L * 0.3f, -W * 0.12f, W * 0.06f);
        glass(g, wreck);
        rr(g, -L * 0.34f, -W * 0.26f, -L * 0.04f, W * 0.26f, W * 0.04f);
        g.color(lighten(col, 0.15f));
        rr(g, -L * 0.3f, -W * 0.22f, -L * 0.08f, W * 0.22f, W * 0.04f);
        if (!wreck) {
            g.color(night ? 0xFFFFE070 : 0xFFE8A030);
            g.fillCircle(-L * 0.19f, 0, W * 0.07f);
        }
    }

    /** A boat's hull: a pointed bow, a square stern; o is the outline's growth. */
    private void hull(Gfx g, float L, float W, float o, float bow) {
        p[0] = L / 2 + o; p[1] = 0;
        p[2] = L * bow; p[3] = -W / 2 - o;
        p[4] = -L / 2 - o; p[5] = -W * 0.44f - o;
        p[6] = -L / 2 - o; p[7] = W * 0.44f + o;
        p[8] = L * bow; p[9] = W / 2 + o;
        g.fillPoly(p, 5);
    }

    private void navLights(Gfx g, float L, float W, boolean wreck) {
        if (wreck) return;
        float r = Math.max(0.9f, W * (night ? 0.1f : 0.06f));
        g.color(night ? 0xFFFF3030 : 0xFFA02020);
        g.fillCircle(L * 0.2f, -W * 0.46f, r);
        g.color(night ? 0xFF30FF60 : 0xFF208040);
        g.fillCircle(L * 0.2f, W * 0.46f, r);
        g.color(night ? 0xFFFFFFF0 : 0xFFD0D0C8);
        g.fillCircle(-L * 0.46f, 0, r);
    }

    private void boat(Gfx g, int style, int col, int stripe, float L, float W, boolean wreck, boolean lights, float turret) {
        g.color(0xFF0E0F11);
        hull(g, L, W, Math.max(0.8f, W * 0.06f), style == FASTBOAT ? 0.18f : style == LANDING ? 0.38f : 0.25f);
        g.color(MapPainter.shade(col, 0.72f));
        hull(g, L, W, 0, style == FASTBOAT ? 0.18f : style == LANDING ? 0.38f : 0.25f);
        g.color(col);
        hull(g, L * 0.9f, W * 0.8f, 0, style == FASTBOAT ? 0.18f : style == LANDING ? 0.38f : 0.25f);
        if (style == LANDING) {
            // the well deck and the bow ramp
            g.color(MapPainter.shade(col, 0.6f));
            rect(g, -L * 0.2f, -W * 0.3f, L * 0.36f, W * 0.3f);
            g.color(MapPainter.shade(col, 0.85f));
            rect(g, L * 0.36f, -W * 0.3f, L * 0.44f, W * 0.3f);
            g.color(MapPainter.shade(col, 0.5f));
            for (int k = 0; k < 5; k++) rect(g, -L * 0.18f + k * L * 0.11f, -W * 0.28f, -L * 0.17f + k * L * 0.11f, W * 0.28f);
            // the wheelhouse aft
            g.color(MapPainter.shade(col, 0.9f));
            rr(g, -L * 0.44f, -W * 0.3f, -L * 0.24f, W * 0.3f, W * 0.05f);
            glass(g, wreck);
            rect(g, -L * 0.27f, -W * 0.24f, -L * 0.24f, W * 0.24f);
            if (!wreck) gun(g, -L * 0.34f, turret, L * 0.2f, Math.max(0.7f, W * 0.05f), 0xFF2A2A28);
        } else {
            // the cabin and its windscreen
            float c0 = style == FASTBOAT ? -L * 0.1f : -L * 0.2f, c1 = style == FASTBOAT ? L * 0.14f : L * 0.1f;
            g.color(style == PBOAT ? 0xFFF8F8F8 : lighten(col, 0.1f));
            rr(g, c0, -W * 0.28f, c1, W * 0.28f, W * 0.06f);
            glass(g, wreck);
            rect(g, c1 - L * 0.05f, -W * 0.24f, c1, W * 0.24f);
            if (stripe != 0 && !wreck) {
                g.color(stripe);
                rect(g, -L * 0.4f, -W * 0.42f, L * 0.2f, -W * 0.34f);
                rect(g, -L * 0.4f, W * 0.42f, L * 0.2f, W * 0.34f);
            }
            if (style == PBOAT) lightBar(g, (c0 + c1) / 2, W * 0.6f, L * 0.06f, lights, wreck);
            if (!wreck && style == GUNBOAT) {
                // a cannon forward, a machine gun aft
                g.color(MapPainter.shade(col, 0.6f));
                g.fillCircle(L * 0.28f, 0, W * 0.2f);
                gun(g, L * 0.28f, turret, L * 0.26f, Math.max(0.9f, W * 0.08f), 0xFF2A2C28);
                gun(g, -L * 0.32f, turret, L * 0.14f, Math.max(0.6f, W * 0.05f), 0xFF2A2C28);
            }
            if (!wreck && style == FASTBOAT) {
                gun(g, L * 0.26f, turret, L * 0.18f, Math.max(0.7f, W * 0.06f), 0xFF2A2C28);
                g.color(0xFF22262A);
                rect(g, -L * 0.5f, -W * 0.3f, -L * 0.44f, -W * 0.1f);
                rect(g, -L * 0.5f, W * 0.3f, -L * 0.44f, W * 0.1f);
            }
            if (!wreck && style == PBOAT) gun(g, L * 0.28f, turret, L * 0.12f, Math.max(0.6f, W * 0.05f), 0xFF2A2A28);
        }
        navLights(g, L, W, wreck);
    }

    private void loco(Gfx g, int style, int col, int stripe, float L, float W, boolean wreck, float turret) {
        boolean armoured = style == LOCO;
        g.color(0xFF0E0F11);
        rr(g, -L / 2 - 0.8f, -W / 2 - 0.8f, L / 2 + 0.8f, W / 2 + 0.8f, W * 0.2f);
        g.color(MapPainter.shade(col, 0.75f));
        rr(g, -L / 2, -W / 2, L / 2, W / 2, W * 0.18f);
        g.color(col);
        rr(g, -L * 0.46f, -W * 0.4f, L * 0.42f, W * 0.4f, W * 0.15f);
        if (armoured) {
            // plates, a sloped nose, the cab's slits and a gun on the roof
            g.color(MapPainter.shade(col, 0.68f));
            for (int k = 0; k < 5; k++) rect(g, -L * 0.4f + k * L * 0.16f, -W * 0.4f, -L * 0.39f + k * L * 0.16f, W * 0.4f);
            quad(g, L * 0.42f, -W * 0.4f, L / 2, -W * 0.2f, L / 2, W * 0.2f, L * 0.42f, W * 0.4f);
            glass(g, wreck);
            rect(g, L * 0.3f, -W * 0.3f, L * 0.33f, W * 0.3f);
            if (!wreck) {
                g.color(MapPainter.shade(col, 0.85f));
                g.fillCircle(-L * 0.05f, 0, W * 0.3f);
                gun(g, -L * 0.05f, turret, L * 0.32f, Math.max(0.9f, W * 0.09f), 0xFF22221A);
                g.color(lighten(col, 0.1f));
                g.fillCircle(-L * 0.05f, 0, W * 0.12f);
            }
        } else {
            // a streamlined cab, the roof's fans, the company's band
            g.color(stripe != 0 ? stripe : 0xFFF2F2F2);
            rect(g, -L * 0.46f, -W * 0.1f, L * 0.42f, W * 0.1f);
            quad(g, L * 0.42f, -W * 0.4f, L / 2, -W * 0.15f, L / 2, W * 0.15f, L * 0.42f, W * 0.4f);
            glass(g, wreck);
            rect(g, L * 0.36f, -W * 0.34f, L * 0.42f, W * 0.34f);
            g.color(MapPainter.shade(col, 0.6f));
            for (int k = 0; k < 3; k++) g.fillCircle(-L * 0.3f + k * L * 0.16f, 0, W * 0.14f);
        }
        if (!wreck) {
            g.color(night ? 0xFFFFFBE0 : 0xFFF0E8C0);
            g.fillCircle(L * 0.48f, -W * 0.24f, W * 0.08f);
            g.fillCircle(L * 0.48f, W * 0.24f, W * 0.08f);
        }
    }

    private void tracks(Gfx g, float L, float W, float tw, float tread) {
        g.color(0xFF141412);
        rr(g, -L / 2, -W / 2, L / 2, -W / 2 + tw, tw * 0.4f);
        rr(g, -L / 2, W / 2, L / 2, W / 2 - tw, tw * 0.4f);
        g.color(0xFF3A3A34);
        float step = Math.max(2f, L * 0.06f), ph = ((tread % step) + step) % step;
        for (float x = -L / 2 + ph; x < L / 2; x += step) {
            float lw = Math.max(0.7f, step * 0.3f);
            rect(g, x, -W / 2 + tw * 0.1f, x + lw, -W / 2 + tw * 0.9f);
            rect(g, x, W / 2 - tw * 0.1f, x + lw, W / 2 - tw * 0.9f);
        }
    }

    private void spGun(Gfx g, int col, float L, float W, boolean wreck, float turret, float tread) {
        tracks(g, L, W, W * 0.24f, tread);
        shell(g, col, -L * 0.47f, L * 0.47f, W * 0.62f, W * 0.06f);
        // a big boxy turret at the back and its long barrel
        float tx = -L * 0.14f;
        g.color(0xFF0E0F11);
        rr(g, tx - L * 0.22f, -W * 0.34f, tx + L * 0.16f, W * 0.34f, W * 0.05f);
        g.color(MapPainter.shade(col, 0.9f));
        rr(g, tx - L * 0.2f, -W * 0.31f, tx + L * 0.14f, W * 0.31f, W * 0.04f);
        if (!wreck) {
            float bl = L * 0.78f, bt = Math.max(1.3f, W * 0.1f);
            gun(g, tx + L * 0.1f, turret, bl, bt, MapPainter.shade(col, 0.75f));
            float c = (float) Math.cos(turret), s = (float) Math.sin(turret);
            g.color(0xFF1A1A18);
            rr(g, tx + L * 0.1f + c * bl - bt, s * bl - bt * 1.2f, tx + L * 0.1f + c * bl + bt, s * bl + bt * 1.2f, bt * 0.5f);
            g.color(lighten(col, 0.08f));
            rr(g, tx - L * 0.14f, -W * 0.2f, tx + L * 0.04f, W * 0.2f, W * 0.04f);
        }
        lamps(g, -L * 0.47f, L * 0.47f, W * 0.62f, wreck);
    }

    private void dozer(Gfx g, int col, float L, float W, boolean wreck, float tread) {
        tracks(g, L * 0.8f, W * 0.86f, W * 0.22f, tread);
        // the blade across the front on its arms
        g.color(0xFF0E0F11);
        rr(g, L * 0.38f, -W / 2 - 1, L * 0.5f + 1, W / 2 + 1, W * 0.04f);
        g.color(wreck ? col : 0xFF8A8478);
        rr(g, L * 0.39f, -W / 2, L / 2, W / 2, W * 0.03f);
        g.color(0xFF4A4840);
        rect(g, L * 0.3f, -W * 0.28f, L * 0.39f, -W * 0.2f);
        rect(g, L * 0.3f, W * 0.28f, L * 0.39f, W * 0.2f);
        // the armoured cab and engine
        shell(g, col, -L * 0.42f, L * 0.32f, W * 0.56f, W * 0.06f);
        g.color(MapPainter.shade(col, 0.7f));
        for (int k = 0; k < 4; k++) rect(g, -L * 0.38f + k * L * 0.05f, -W * 0.2f, -L * 0.37f + k * L * 0.05f, W * 0.2f);
        g.color(MapPainter.shade(col, 0.82f));
        rr(g, -L * 0.06f, -W * 0.24f, L * 0.22f, W * 0.24f, W * 0.04f);
        glass(g, wreck);
        rect(g, L * 0.18f, -W * 0.18f, L * 0.21f, W * 0.18f);
        if (!wreck) {
            // hazard stripes on the blade
            g.color(0xFF1A1A1A);
            for (int k = 0; k < 5; k++) quad(g, L * 0.4f, -W / 2 + k * W * 0.22f, L * 0.49f, -W / 2 + k * W * 0.22f + W * 0.06f, L * 0.49f, -W / 2 + k * W * 0.22f + W * 0.12f, L * 0.4f, -W / 2 + k * W * 0.22f + W * 0.06f);
            g.color(night ? 0xFFFFB020 : 0xFFE89020);
            g.fillCircle(L * 0.04f, 0, W * 0.07f);
        }
    }

    private void engineerVeh(Gfx g, int col, float L, float W, boolean wreck, float turret, float tread) {
        tracks(g, L, W, W * 0.22f, tread);
        shell(g, col, -L * 0.47f, L * 0.4f, W * 0.62f, W * 0.06f);
        // a mine plough of tines in front, a crane jib over the deck
        g.color(0xFF2A2822);
        rect(g, L * 0.4f, -W * 0.48f, L * 0.44f, W * 0.48f);
        for (int k = 0; k < 7; k++) {
            float y = -W * 0.45f + k * W * 0.15f;
            quad(g, L * 0.44f, y - W * 0.03f, L / 2, y, L * 0.44f, y + W * 0.03f, L * 0.43f, y);
        }
        g.color(MapPainter.shade(col, 0.85f));
        rr(g, -L * 0.3f, -W * 0.26f, L * 0.12f, W * 0.26f, W * 0.04f);
        if (!wreck) {
            g.color(0xFF22221C);
            g.line(-L * 0.2f, W * 0.1f, L * 0.2f, -W * 0.3f, Math.max(0.8f, W * 0.07f));
            g.color(0xFFE8B020);
            g.line(-L * 0.18f, W * 0.08f, L * 0.18f, -W * 0.28f, Math.max(0.5f, W * 0.04f));
            g.color(night ? 0xFFFFB020 : 0xFFE89020);
            g.fillCircle(-L * 0.1f, -W * 0.15f, W * 0.06f);
        }
        lamps(g, -L * 0.47f, L * 0.4f, W * 0.62f, wreck);
    }

    private void attackJet(Gfx g, int col, float L, float W, boolean wreck) {
        jet(g, col, L, W, wreck);
        if (wreck) return;
        // pylons with pods under the wings and the gun's muzzle in the nose
        g.color(0xFF3A3E42);
        for (int k = -1; k <= 1; k += 2) {
            rr(g, -L * 0.22f, k * W * 0.3f - W * 0.035f, -L * 0.04f, k * W * 0.3f + W * 0.035f, W * 0.03f);
            rr(g, -L * 0.2f, k * W * 0.18f - W * 0.03f, -L * 0.06f, k * W * 0.18f + W * 0.03f, W * 0.03f);
        }
        g.color(0xFF18191A);
        g.fillCircle(L * 0.46f, W * 0.02f, W * 0.025f);
        g.color(0xFFC04030);
        rect(g, -L * 0.48f, -W * 0.02f, -L * 0.42f, W * 0.02f);
    }

    /** Burnt out: soot, blistered paint, rust and a dent or two. */
    private void scorch(Gfx g, float L, float W) {
        g.color(0x90000000);
        g.fillCircle(L * 0.05f, -W * 0.05f, W * 0.34f);
        g.fillCircle(-L * 0.2f, W * 0.1f, W * 0.26f);
        g.color(0xB05A3A22);
        g.fillCircle(L * 0.28f, W * 0.22f, W * 0.1f);
        g.fillCircle(-L * 0.34f, -W * 0.24f, W * 0.08f);
        g.color(0x70FF7A2A);
        g.fillCircle(L * 0.02f, 0, W * 0.05f);
        g.color(0x60000000);
        g.line(L * 0.4f, -W * 0.4f, L * 0.3f, -W * 0.1f, Math.max(0.8f, W * 0.06f));
    }
}
