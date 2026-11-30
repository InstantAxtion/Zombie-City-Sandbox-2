package com.instantaxtion.zcs2.v2;

/**
 * The game's icons, drawn in code from lines, circles and polygons (no image files), so they're sharp at any size:
 * one for every tool, and the controls. Each fits a box s pixels wide centered on (cx, cy), in one color.
 * Drawing allocates nothing.
 */
public final class Icons {
    private Icons() {
    }

    public static final int POLICE = 0, ARMY = 1, ROADBLOCK = 2, ZONE = 3, CHECKPOINT = 4, SNIPER = 5, FENCE = 6, DEPOT = 7,
            PZ = 8, UNDO = 9, ALARM = 10, PAUSE = 11, PLAY = 12, FAST = 13, HEAT = 14, SOUND = 15, MUTE = 16, HAPTIC = 17,
            TEXT = 18, EYE = 19, HELP = 20, GEAR = 21, TRUCK = 22, BUS = 23, CHART = 24, TROPHY = 25, MAP = 26, FPS = 27,
            REPLAY = 28, GATE = 29, HAVEN = 30, LEVEL = 31, AUTOGUN = 32, MORTAR = 33, LONGGUN = 34, ROCKETS = 35,
            CALTROPS = 36, MINE = 37, OIL = 38, CHARGE = 39, LANE = 40, RALLY = 41, REMOVE = 42, LOADOUT = 43, HEIGHT = 44,
            CLASSES = 45, DROP = 46, MUSTER = 47, SORTIE = 48, BOMB = 49, PINPOINT = 50, DEMOLISH = 51, CHOPPER = 52,
            GUNSHIP = 53, DETONATE = 54, STANCE = 55, CLASS_GLYPH = 56, MENU = 57, GLOBE = 58, COUNT = 59;

    /** The icons for units (Rules unit kinds), hazards and abilities. */
    public static final int[] UNIT = {ARMY, SNIPER, AUTOGUN, MORTAR, LONGGUN, ROCKETS};
    public static final int[] HAZARD = {CALTROPS, MINE, OIL, CHARGE};
    public static final int[] ABILITY = {DROP, MUSTER, SORTIE, BOMB, PINPOINT, HEAT, DEMOLISH, CHOPPER, BUS, GUNSHIP};

    /** The icon for a Plan kind (the tools). */
    public static int forKind(int kind) {
        return kind; // Plan's kinds are the first eight icons, in the same order
    }

    private static final float[] P = new float[64];
    private static final float[] FLAME = {0, -11, 3.5f, -6, 7, -1.5f, 8, 3.5f, 6, 8, 0, 10.5f, -6, 8, -8, 3.5f, -7.2f, -1.5f,
            -4.8f, -5.5f, -3.6f, -1.2f, -2, -6.5f};

    private static void poly(Gfx g, int n) {
        g.fillPoly(P, n);
    }

    public static void draw(Gfx g, int icon, float cx, float cy, float s, int color, float d) {
        g.color(color);
        float u = s / 24f; // a 24-unit grid
        float lw = Math.max(1.2f, 2f * u);
        switch (icon) {
            case POLICE: { // a shield with a star
                float[] p = P;
                set(p, 0, cx, cy - 10 * u);
                set(p, 1, cx + 8 * u, cy - 7 * u);
                set(p, 2, cx + 8 * u, cy + 1 * u);
                set(p, 3, cx, cy + 10 * u);
                set(p, 4, cx - 8 * u, cy + 1 * u);
                set(p, 5, cx - 8 * u, cy - 7 * u);
                poly(g, 6);
                g.color(cut(color));
                starAt(g, cx, cy - 1 * u, 4.2f * u);
                break;
            }
            case ARMY: { // a helmet over chevrons
                g.fillCircle(cx, cy - 2 * u, 8 * u);
                g.color(cut(color));
                g.fillRect(cx - 9 * u, cy - 1 * u, 18 * u, 10 * u);
                g.color(color);
                g.fillRoundRect(cx - 10 * u, cy - 2 * u, 20 * u, 3 * u, 1.5f * u);
                g.line(cx - 6 * u, cy + 4 * u, cx, cy + 7.5f * u, lw * 1.2f);
                g.line(cx, cy + 7.5f * u, cx + 6 * u, cy + 4 * u, lw * 1.2f);
                break;
            }
            case SNIPER: { // a crosshair
                g.strokeCircle(cx, cy, 7 * u, lw);
                g.line(cx - 10.5f * u, cy, cx - 3.5f * u, cy, lw);
                g.line(cx + 3.5f * u, cy, cx + 10.5f * u, cy, lw);
                g.line(cx, cy - 10.5f * u, cx, cy - 3.5f * u, lw);
                g.line(cx, cy + 3.5f * u, cx, cy + 10.5f * u, lw);
                g.fillCircle(cx, cy, 1.6f * u);
                break;
            }
            case ROADBLOCK: { // a striped barrier on two legs
                g.fillRoundRect(cx - 10 * u, cy - 5 * u, 20 * u, 7 * u, 1.5f * u);
                g.line(cx - 7 * u, cy + 2 * u, cx - 7 * u, cy + 9 * u, lw);
                g.line(cx + 7 * u, cy + 2 * u, cx + 7 * u, cy + 9 * u, lw);
                g.color(cut(color));
                for (int k = -1; k <= 1; k++) {
                    float x = cx + k * 6 * u;
                    set(P, 0, x - 1 * u, cy + 2 * u);
                    set(P, 1, x + 2 * u, cy - 5 * u);
                    set(P, 2, x + 4.2f * u, cy - 5 * u);
                    set(P, 3, x + 1.2f * u, cy + 2 * u);
                    poly(g, 4);
                }
                break;
            }
            case FENCE: { // posts and wire
                for (int k = -1; k <= 1; k++) {
                    float x = cx + k * 7 * u;
                    set(P, 0, x - 1.6f * u, cy + 9 * u);
                    set(P, 1, x - 1.6f * u, cy - 7 * u);
                    set(P, 2, x, cy - 9.5f * u);
                    set(P, 3, x + 1.6f * u, cy - 7 * u);
                    set(P, 4, x + 1.6f * u, cy + 9 * u);
                    poly(g, 5);
                }
                g.line(cx - 10 * u, cy - 3 * u, cx + 10 * u, cy - 3 * u, lw * 0.8f);
                g.line(cx - 10 * u, cy + 3.5f * u, cx + 10 * u, cy + 3.5f * u, lw * 0.8f);
                break;
            }
            case CHECKPOINT: { // a boom gate and its booth
                g.fillRoundRect(cx - 10 * u, cy - 2 * u, 6 * u, 11 * u, 1 * u);
                g.fillRoundRect(cx - 5 * u, cy - 4 * u, 16 * u, 3.4f * u, 1.7f * u);
                g.color(cut(color));
                g.fillRect(cx + 0 * u, cy - 4 * u, 2.6f * u, 3.4f * u);
                g.fillRect(cx + 5.4f * u, cy - 4 * u, 2.6f * u, 3.4f * u);
                g.color(color);
                g.fillRect(cx - 1 * u, cy - 1 * u, 2 * u, 10 * u);
                g.fillCircle(cx - 7 * u, cy - 6 * u, 2.4f * u);
                break;
            }
            case ZONE: { // a shelter with a cross
                set(P, 0, cx - 10 * u, cy - 1 * u);
                set(P, 1, cx, cy - 10 * u);
                set(P, 2, cx + 10 * u, cy - 1 * u);
                poly(g, 3);
                g.fillRect(cx - 7.5f * u, cy - 2 * u, 15 * u, 11 * u);
                g.color(cut(color));
                g.fillRect(cx - 1.3f * u, cy - 0.5f * u, 2.6f * u, 8 * u);
                g.fillRect(cx - 4 * u, cy + 2.2f * u, 8 * u, 2.6f * u);
                break;
            }
            case DEPOT: { // a crate of rounds
                g.fillRoundRect(cx - 10 * u, cy - 6 * u, 20 * u, 15 * u, 2 * u);
                g.color(cut(color));
                g.fillRect(cx - 10 * u, cy - 1.5f * u, 20 * u, 1.6f * u);
                g.color(color);
                for (int k = -1; k <= 1; k++) {
                    float x = cx + k * 4.5f * u;
                    g.fillRoundRect(x - 1.5f * u, cy - 11 * u, 3 * u, 6 * u, 1.5f * u);
                }
                break;
            }
            case PZ: { // a warning: three rings round a dot
                for (int k = 0; k < 3; k++) {
                    double a = -Math.PI / 2 + k * Math.PI * 2 / 3;
                    g.strokeCircle(cx + (float) Math.cos(a) * 4.5f * u, cy + (float) Math.sin(a) * 4.5f * u, 4.6f * u, lw);
                }
                g.fillCircle(cx, cy, 2.4f * u);
                break;
            }
            case UNDO: { // a curved arrow back
                arc(g, cx + 1 * u, cy + 1.5f * u, 7 * u, 200, 470, lw * 1.1f);
                set(P, 0, cx - 10 * u, cy - 1 * u);
                set(P, 1, cx - 4 * u, cy - 1 * u);
                set(P, 2, cx - 8.5f * u, cy + 5 * u);
                poly(g, 3);
                break;
            }
            case ALARM: { // a siren light with rays
                g.fillRoundRect(cx - 6 * u, cy - 4 * u, 12 * u, 11 * u, 6 * u);
                g.fillRoundRect(cx - 9 * u, cy + 6 * u, 18 * u, 3.5f * u, 1 * u);
                g.line(cx - 10 * u, cy - 8 * u, cx - 7.5f * u, cy - 5.5f * u, lw);
                g.line(cx + 10 * u, cy - 8 * u, cx + 7.5f * u, cy - 5.5f * u, lw);
                g.line(cx, cy - 11 * u, cx, cy - 7.5f * u, lw);
                break;
            }
            case PAUSE:
                g.fillRoundRect(cx - 6 * u, cy - 8 * u, 4.5f * u, 16 * u, 1.2f * u);
                g.fillRoundRect(cx + 1.5f * u, cy - 8 * u, 4.5f * u, 16 * u, 1.2f * u);
                break;
            case PLAY:
                set(P, 0, cx - 5 * u, cy - 8 * u);
                set(P, 1, cx + 8 * u, cy);
                set(P, 2, cx - 5 * u, cy + 8 * u);
                poly(g, 3);
                break;
            case FAST:
                for (int k = 0; k < 2; k++) {
                    float x = cx - 9 * u + k * 9 * u;
                    set(P, 0, x, cy - 7 * u);
                    set(P, 1, x + 9 * u, cy);
                    set(P, 2, x, cy + 7 * u);
                    poly(g, 3);
                }
                break;
            case HEAT: { // a flame, with a lick to one side and a tongue inside
                float[] f = FLAME;
                for (int k = 0; k < f.length / 2; k++) set(P, k, cx + f[k * 2] * u, cy + f[k * 2 + 1] * u);
                poly(g, f.length / 2);
                g.color(cut(color));
                set(P, 0, cx + 0.5f * u, cy - 2 * u);
                set(P, 1, cx + 3.6f * u, cy + 3.5f * u);
                set(P, 2, cx + 3 * u, cy + 6.5f * u);
                set(P, 3, cx, cy + 8 * u);
                set(P, 4, cx - 3 * u, cy + 6.5f * u);
                set(P, 5, cx - 3.4f * u, cy + 3.5f * u);
                set(P, 6, cx - 1.5f * u, cy + 1.5f * u);
                poly(g, 7);
                break;
            }
            case SOUND:
            case MUTE: { // a speaker, with waves or a cross
                set(P, 0, cx - 10 * u, cy - 3.5f * u);
                set(P, 1, cx - 5 * u, cy - 3.5f * u);
                set(P, 2, cx + 1 * u, cy - 9 * u);
                set(P, 3, cx + 1 * u, cy + 9 * u);
                set(P, 4, cx - 5 * u, cy + 3.5f * u);
                set(P, 5, cx - 10 * u, cy + 3.5f * u);
                poly(g, 6);
                if (icon == SOUND) {
                    arc(g, cx + 1 * u, cy, 5.5f * u, -50, 50, lw);
                    arc(g, cx + 1 * u, cy, 9.5f * u, -50, 50, lw);
                } else {
                    g.line(cx + 4 * u, cy - 4.5f * u, cx + 11 * u, cy + 4.5f * u, lw);
                    g.line(cx + 11 * u, cy - 4.5f * u, cx + 4 * u, cy + 4.5f * u, lw);
                }
                break;
            }
            case HAPTIC: { // a phone, buzzing
                g.strokeRoundRect(cx - 4.5f * u, cy - 9 * u, 9 * u, 18 * u, 2 * u, lw);
                g.line(cx - 9 * u, cy - 4 * u, cx - 9 * u, cy + 4 * u, lw);
                g.line(cx + 9 * u, cy - 4 * u, cx + 9 * u, cy + 4 * u, lw);
                break;
            }
            case TEXT: { // a big A and a small one
                g.line(cx - 10 * u, cy + 8 * u, cx - 4 * u, cy - 9 * u, lw * 1.2f);
                g.line(cx - 4 * u, cy - 9 * u, cx + 2 * u, cy + 8 * u, lw * 1.2f);
                g.line(cx - 7.5f * u, cy + 2 * u, cx - 0.5f * u, cy + 2 * u, lw);
                g.line(cx + 3 * u, cy + 8 * u, cx + 6.5f * u, cy - 2 * u, lw);
                g.line(cx + 6.5f * u, cy - 2 * u, cx + 10 * u, cy + 8 * u, lw);
                break;
            }
            case EYE: { // an eye
                arc(g, cx, cy + 7 * u, 12 * u, 215, 325, lw);
                arc(g, cx, cy - 7 * u, 12 * u, 35, 145, lw);
                g.fillCircle(cx, cy, 3.4f * u);
                break;
            }
            case HELP: {
                g.strokeCircle(cx, cy, 10 * u, lw);
                arc(g, cx, cy - 3 * u, 3.8f * u, 180, 400, lw);
                g.line(cx + 0.5f * u, cy + 0.6f * u, cx, cy + 2.6f * u, lw);
                g.fillCircle(cx, cy + 6 * u, 1.4f * u);
                break;
            }
            case GEAR: {
                for (int k = 0; k < 8; k++) {
                    double a = k * Math.PI / 4;
                    g.line(cx + (float) Math.cos(a) * 6 * u, cy + (float) Math.sin(a) * 6 * u,
                            cx + (float) Math.cos(a) * 10 * u, cy + (float) Math.sin(a) * 10 * u, lw * 1.5f);
                }
                g.fillCircle(cx, cy, 7.5f * u);
                g.color(cut(color));
                g.fillCircle(cx, cy, 3 * u);
                break;
            }
            case TRUCK:
            case BUS: {
                g.fillRoundRect(cx - 10 * u, cy - 6 * u, icon == BUS ? 20 * u : 13 * u, 11 * u, 2 * u);
                if (icon == TRUCK) g.fillRoundRect(cx + 4 * u, cy - 2 * u, 6 * u, 7 * u, 1.5f * u);
                g.fillCircle(cx - 5.5f * u, cy + 6 * u, 2.6f * u);
                g.fillCircle(cx + 5.5f * u, cy + 6 * u, 2.6f * u);
                g.color(cut(color));
                if (icon == BUS) for (int k = 0; k < 3; k++) g.fillRect(cx - 8 * u + k * 6 * u, cy - 4 * u, 4 * u, 3.5f * u);
                break;
            }
            case CHART: {
                for (int k = 0; k < 3; k++) {
                    float bh = (5 + k * 5) * u;
                    g.fillRoundRect(cx - 9 * u + k * 6.8f * u, cy + 9 * u - bh, 4.6f * u, bh, 1 * u);
                }
                break;
            }
            case TROPHY: {
                g.fillRoundRect(cx - 7 * u, cy - 9 * u, 14 * u, 10 * u, 6 * u);
                g.fillRect(cx - 1.5f * u, cy, 3 * u, 6 * u);
                g.fillRoundRect(cx - 6 * u, cy + 5.5f * u, 12 * u, 3.5f * u, 1 * u);
                g.strokeCircle(cx - 8 * u, cy - 5 * u, 3 * u, lw * 0.8f);
                g.strokeCircle(cx + 8 * u, cy - 5 * u, 3 * u, lw * 0.8f);
                break;
            }
            case MAP: {
                set(P, 0, cx - 10 * u, cy - 7 * u);
                set(P, 1, cx - 3.5f * u, cy - 9 * u);
                set(P, 2, cx + 3.5f * u, cy - 7 * u);
                set(P, 3, cx + 10 * u, cy - 9 * u);
                set(P, 4, cx + 10 * u, cy + 7 * u);
                set(P, 5, cx + 3.5f * u, cy + 9 * u);
                set(P, 6, cx - 3.5f * u, cy + 7 * u);
                set(P, 7, cx - 10 * u, cy + 9 * u);
                poly(g, 8);
                g.color(cut(color));
                g.line(cx - 3.5f * u, cy - 8 * u, cx - 3.5f * u, cy + 7 * u, lw * 0.6f);
                g.line(cx + 3.5f * u, cy - 6 * u, cx + 3.5f * u, cy + 8 * u, lw * 0.6f);
                break;
            }
            case FPS: {
                arc(g, cx, cy + 3 * u, 9.5f * u, 180, 360, lw);
                g.line(cx, cy + 3 * u, cx + 5.5f * u, cy - 3 * u, lw);
                g.fillCircle(cx, cy + 3 * u, 2 * u);
                break;
            }
            case REPLAY: {
                arc(g, cx, cy, 8 * u, 40, 330, lw * 1.1f);
                set(P, 0, cx + 9.5f * u, cy - 7.5f * u);
                set(P, 1, cx + 9.5f * u, cy - 0.5f * u);
                set(P, 2, cx + 3 * u, cy - 3 * u);
                poly(g, 3);
                break;
            }
            case GATE: { // two posts and an open gap
                g.fillRoundRect(cx - 10 * u, cy - 8 * u, 4 * u, 17 * u, 1.5f * u);
                g.fillRoundRect(cx + 6 * u, cy - 8 * u, 4 * u, 17 * u, 1.5f * u);
                g.line(cx - 6 * u, cy - 6 * u, cx - 1 * u, cy - 3 * u, lw);
                g.line(cx + 6 * u, cy - 6 * u, cx + 1 * u, cy - 3 * u, lw);
                break;
            }
            case HAVEN: { // a walled ring with a gap and a figure inside
                arc(g, cx, cy, 9 * u, 115, 425, lw * 1.4f);
                g.fillCircle(cx, cy - 2.5f * u, 2.6f * u);
                g.fillRoundRect(cx - 3 * u, cy + 1 * u, 6 * u, 6 * u, 2 * u);
                break;
            }
            case LEVEL: { // an arrow up over a bar
                set(P, 0, cx, cy - 10 * u);
                set(P, 1, cx + 7 * u, cy - 2 * u);
                set(P, 2, cx + 2.5f * u, cy - 2 * u);
                set(P, 3, cx + 2.5f * u, cy + 4 * u);
                set(P, 4, cx - 2.5f * u, cy + 4 * u);
                set(P, 5, cx - 2.5f * u, cy - 2 * u);
                set(P, 6, cx - 7 * u, cy - 2 * u);
                poly(g, 7);
                g.fillRoundRect(cx - 8 * u, cy + 6.5f * u, 16 * u, 3 * u, 1.5f * u);
                break;
            }
            case AUTOGUN: { // a turret: a dome and twin barrels
                g.fillCircle(cx - 2 * u, cy + 2 * u, 7 * u);
                g.fillRoundRect(cx - 10 * u, cy + 6 * u, 16 * u, 3.5f * u, 1.5f * u);
                g.line(cx + 2 * u, cy - 1 * u, cx + 10 * u, cy - 7 * u, lw * 1.1f);
                g.line(cx + 3.5f * u, cy + 1.5f * u, cx + 11 * u, cy - 3.5f * u, lw * 1.1f);
                break;
            }
            case MORTAR: { // a short tube on a base plate, a shell above
                g.line(cx - 4 * u, cy + 6 * u, cx + 3 * u, cy - 4 * u, lw * 2.4f);
                g.fillRoundRect(cx - 10 * u, cy + 6 * u, 14 * u, 3.5f * u, 1.5f * u);
                g.line(cx - 1 * u, cy + 6 * u, cx + 5 * u, cy + 9 * u, lw);
                g.fillCircle(cx + 7 * u, cy - 8 * u, 2.6f * u);
                break;
            }
            case LONGGUN: { // a long barrel on wheels
                g.line(cx - 9 * u, cy + 3 * u, cx + 11 * u, cy - 8 * u, lw * 1.8f);
                g.fillCircle(cx - 5 * u, cy + 6 * u, 4 * u);
                g.fillCircle(cx + 4 * u, cy + 6 * u, 4 * u);
                g.color(cut(color));
                g.fillCircle(cx - 5 * u, cy + 6 * u, 1.5f * u);
                g.fillCircle(cx + 4 * u, cy + 6 * u, 1.5f * u);
                break;
            }
            case ROCKETS: { // three rockets on a rack
                for (int k = -1; k <= 1; k++) {
                    float ox = k * 6 * u;
                    g.fillRoundRect(cx + ox - 1.8f * u, cy - 6 * u, 3.6f * u, 12 * u, 1.8f * u);
                    set(P, 0, cx + ox, cy - 10.5f * u);
                    set(P, 1, cx + ox + 2 * u, cy - 6 * u);
                    set(P, 2, cx + ox - 2 * u, cy - 6 * u);
                    poly(g, 3);
                }
                g.fillRoundRect(cx - 10 * u, cy + 7 * u, 20 * u, 3 * u, 1.5f * u);
                break;
            }
            case CALTROPS: { // spikes in a row
                for (int k = 0; k < 4; k++) {
                    float ox = cx - 9 * u + k * 6 * u;
                    set(P, 0, ox, cy + 6 * u);
                    set(P, 1, ox + 3 * u, cy - 6 * u);
                    set(P, 2, ox + 6 * u, cy + 6 * u);
                    poly(g, 3);
                }
                break;
            }
            case MINE: { // a disc with a pin
                g.fillCircle(cx, cy + 3 * u, 8 * u);
                g.fillRect(cx - 1.2f * u, cy - 9 * u, 2.4f * u, 7 * u);
                g.color(cut(color));
                g.fillCircle(cx, cy + 3 * u, 3 * u);
                break;
            }
            case OIL: { // a drop
                set(P, 0, cx, cy - 10 * u);
                set(P, 1, cx + 6 * u, cy - 1 * u);
                set(P, 2, cx + 7 * u, cy + 3 * u);
                set(P, 3, cx + 5 * u, cy + 8 * u);
                set(P, 4, cx, cy + 10 * u);
                set(P, 5, cx - 5 * u, cy + 8 * u);
                set(P, 6, cx - 7 * u, cy + 3 * u);
                set(P, 7, cx - 6 * u, cy - 1 * u);
                poly(g, 8);
                break;
            }
            case CHARGE: { // a block with a fuse wire
                g.fillRoundRect(cx - 9 * u, cy - 3 * u, 14 * u, 11 * u, 2 * u);
                g.line(cx + 5 * u, cy - 1 * u, cx + 9 * u, cy - 8 * u, lw);
                g.fillCircle(cx + 9.5f * u, cy - 9 * u, 2 * u);
                break;
            }
            case LANE: { // a wide arrow
                set(P, 0, cx - 10 * u, cy - 4 * u);
                set(P, 1, cx + 2 * u, cy - 4 * u);
                set(P, 2, cx + 2 * u, cy - 9 * u);
                set(P, 3, cx + 11 * u, cy);
                set(P, 4, cx + 2 * u, cy + 9 * u);
                set(P, 5, cx + 2 * u, cy + 4 * u);
                set(P, 6, cx - 10 * u, cy + 4 * u);
                poly(g, 7);
                break;
            }
            case RALLY: { // rings drawing in to a dot
                g.strokeCircle(cx, cy, 9.5f * u, lw);
                g.strokeCircle(cx, cy, 5.5f * u, lw);
                g.fillCircle(cx, cy, 2.2f * u);
                break;
            }
            case REMOVE: { // a cross
                g.line(cx - 7 * u, cy - 7 * u, cx + 7 * u, cy + 7 * u, lw * 1.4f);
                g.line(cx + 7 * u, cy - 7 * u, cx - 7 * u, cy + 7 * u, lw * 1.4f);
                break;
            }
            case LOADOUT: { // a star in a ring (skill points)
                g.strokeCircle(cx, cy, 10 * u, lw);
                starAt(g, cx, cy, 6.5f * u);
                break;
            }
            case HEIGHT: { // bars rising
                g.fillRect(cx - 9 * u, cy + 2 * u, 5 * u, 8 * u);
                g.fillRect(cx - 2.5f * u, cy - 4 * u, 5 * u, 14 * u);
                g.fillRect(cx + 4 * u, cy - 10 * u, 5 * u, 20 * u);
                break;
            }
            case CLASSES: { // three tiles in three shades
                g.fillRoundRect(cx - 10 * u, cy - 10 * u, 9 * u, 9 * u, 2 * u);
                g.fillRoundRect(cx + 1 * u, cy - 10 * u, 9 * u, 9 * u, 2 * u);
                g.fillRoundRect(cx - 10 * u, cy + 1 * u, 9 * u, 9 * u, 2 * u);
                g.strokeRoundRect(cx + 1.5f * u, cy + 1.5f * u, 8 * u, 8 * u, 2 * u, lw * 0.8f);
                break;
            }
            case DROP: { // a canopy and lines
                arc(g, cx, cy - 2 * u, 9 * u, 180, 360, lw * 1.6f);
                g.line(cx - 9 * u, cy - 2 * u, cx, cy + 7 * u, lw * 0.8f);
                g.line(cx + 9 * u, cy - 2 * u, cx, cy + 7 * u, lw * 0.8f);
                g.fillCircle(cx, cy + 8 * u, 2.4f * u);
                break;
            }
            case MUSTER: { // three figures
                for (int k = -1; k <= 1; k++) {
                    float ox = k * 7 * u, oy = k == 0 ? -2 * u : 0;
                    g.fillCircle(cx + ox, cy - 4 * u + oy, 2.6f * u);
                    g.fillRoundRect(cx + ox - 3 * u, cy - 0.5f * u + oy, 6 * u, 8 * u, 2 * u);
                }
                break;
            }
            case SORTIE: { // a figure running out of a door
                g.strokeRect(cx - 10 * u, cy - 9 * u, 8 * u, 18 * u, lw);
                g.fillCircle(cx + 4 * u, cy - 5 * u, 2.6f * u);
                g.line(cx + 4 * u, cy - 2 * u, cx + 2 * u, cy + 4 * u, lw * 1.2f);
                g.line(cx + 2 * u, cy + 4 * u, cx + 7 * u, cy + 9 * u, lw * 1.2f);
                g.line(cx + 2 * u, cy + 4 * u, cx - 1 * u, cy + 9 * u, lw * 1.2f);
                g.line(cx + 3 * u, cy, cx + 9 * u, cy - 2 * u, lw);
                break;
            }
            case BOMB: { // a falling bomb with fins
                g.fillRoundRect(cx - 4 * u, cy - 6 * u, 8 * u, 14 * u, 4 * u);
                set(P, 0, cx - 5 * u, cy - 11 * u);
                set(P, 1, cx + 5 * u, cy - 11 * u);
                set(P, 2, cx, cy - 5 * u);
                poly(g, 3);
                break;
            }
            case PINPOINT: { // a crosshair with a dot
                g.strokeCircle(cx, cy, 8 * u, lw);
                g.line(cx, cy - 11 * u, cx, cy - 4 * u, lw);
                g.line(cx, cy + 4 * u, cx, cy + 11 * u, lw);
                g.line(cx - 11 * u, cy, cx - 4 * u, cy, lw);
                g.line(cx + 4 * u, cy, cx + 11 * u, cy, lw);
                g.fillCircle(cx, cy, 2.2f * u);
                break;
            }
            case DEMOLISH: { // a falling block, cracked
                g.fillRect(cx - 7 * u, cy - 9 * u, 14 * u, 15 * u);
                g.color(cut(color));
                g.line(cx - 1 * u, cy - 9 * u, cx + 2 * u, cy - 2 * u, lw);
                g.line(cx + 2 * u, cy - 2 * u, cx - 2 * u, cy + 6 * u, lw);
                g.color(color);
                g.fillRect(cx - 10 * u, cy + 8 * u, 20 * u, 2.5f * u);
                break;
            }
            case CHOPPER: { // rotor and body
                g.line(cx - 11 * u, cy - 7 * u, cx + 11 * u, cy - 7 * u, lw);
                g.line(cx, cy - 7 * u, cx, cy - 4 * u, lw);
                g.fillRoundRect(cx - 7 * u, cy - 4 * u, 12 * u, 8 * u, 4 * u);
                g.line(cx + 4 * u, cy, cx + 11 * u, cy - 2 * u, lw * 1.2f);
                g.line(cx - 4 * u, cy + 7 * u, cx + 3 * u, cy + 7 * u, lw);
                break;
            }
            case GUNSHIP: { // a plane from above
                g.fillRoundRect(cx - 2.5f * u, cy - 11 * u, 5 * u, 22 * u, 2.5f * u);
                set(P, 0, cx - 11 * u, cy + 1 * u);
                set(P, 1, cx + 11 * u, cy + 1 * u);
                set(P, 2, cx + 11 * u, cy - 2 * u);
                set(P, 3, cx - 11 * u, cy - 2 * u);
                poly(g, 4);
                g.fillRect(cx - 5 * u, cy + 7 * u, 10 * u, 2.5f * u);
                break;
            }
            case DETONATE: { // a plunger
                g.fillRoundRect(cx - 8 * u, cy, 16 * u, 9 * u, 2 * u);
                g.line(cx, cy, cx, cy - 7 * u, lw * 1.3f);
                g.fillRoundRect(cx - 6 * u, cy - 10 * u, 12 * u, 3.5f * u, 1.5f * u);
                break;
            }
            case STANCE: { // a flag
                g.line(cx - 6 * u, cy - 10 * u, cx - 6 * u, cy + 10 * u, lw * 1.2f);
                set(P, 0, cx - 6 * u, cy - 10 * u);
                set(P, 1, cx + 9 * u, cy - 6 * u);
                set(P, 2, cx - 6 * u, cy - 1 * u);
                poly(g, 3);
                break;
            }
            case CLASS_GLYPH: { // a small diamond (a class building)
                set(P, 0, cx, cy - 9 * u);
                set(P, 1, cx + 9 * u, cy);
                set(P, 2, cx, cy + 9 * u);
                set(P, 3, cx - 9 * u, cy);
                poly(g, 4);
                break;
            }
            case MENU: { // three lines
                g.line(cx - 8 * u, cy - 6 * u, cx + 8 * u, cy - 6 * u, lw * 1.2f);
                g.line(cx - 8 * u, cy, cx + 8 * u, cy, lw * 1.2f);
                g.line(cx - 8 * u, cy + 6 * u, cx + 8 * u, cy + 6 * u, lw * 1.2f);
                break;
            }
            case GLOBE: { // a globe: a circle with a meridian and the equator
                g.strokeCircle(cx, cy, 10 * u, lw);
                g.line(cx - 10 * u, cy, cx + 10 * u, cy, lw * 0.8f);
                arc(g, cx, cy, 10 * u, -90, 90, lw * 0.8f);
                g.line(cx, cy - 10 * u, cx, cy + 10 * u, lw * 0.8f);
                break;
            }
            default:
                g.fillCircle(cx, cy, 6 * u);
        }
    }

    /** The color cut out of an icon (where the background shows through): its own darker or lighter self. */
    private static int cut;

    /** Sets what the icon's cut-outs are drawn in (the color under the icon). */
    public static void cutColor(int c) {
        cut = c;
    }

    private static int cut(int color) {
        return cut != 0 ? cut : Ui.mix(color, 0xFF000000, 0.55f);
    }

    private static void set(float[] p, int k, float x, float y) {
        p[k * 2] = x;
        p[k * 2 + 1] = y;
    }

    private static void starAt(Gfx g, float cx, float cy, float r) {
        for (int k = 0; k < 10; k++) {
            double a = -Math.PI / 2 + k * Math.PI / 5;
            float rr = k % 2 == 0 ? r : r * 0.45f;
            set(P, k, cx + (float) Math.cos(a) * rr, cy + (float) Math.sin(a) * rr);
        }
        poly(g, 10);
    }

    /** An open arc (degrees, clockwise from east). */
    private static void arc(Gfx g, float cx, float cy, float r, float a0, float a1, float lw) {
        int n = Math.min(31, Math.max(4, (int) ((a1 - a0) / 12)));
        for (int k = 0; k <= n; k++) {
            double a = Math.toRadians(a0 + (a1 - a0) * k / n);
            set(P, k, cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r);
        }
        g.polyline(P, n + 1, lw);
    }
}
