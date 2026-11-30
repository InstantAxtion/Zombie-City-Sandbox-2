package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * The calendar, the seasons and the weather. Cold slows the dead and freezes them in winter; heat rots them;
 * rain and storms muffle noise and shorten sight; fog shortens it more; snow covers the ground.
 */
public final class Weather extends Module {
    public static final int CLEAR = 0, CLOUDY = 1, RAIN = 2, STORM = 3, FOG = 4, SNOW = 5;
    public static final String[] NAMES = {"Clear", "Cloudy", "Rain", "Storm", "Fog", "Snow"};
    private static final String[] MONTHS = {"January", "February", "March", "April", "May", "June", "July", "August",
            "September", "October", "November", "December"};
    private static final int[] MDAYS = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};

    /** Day of the year the game starts on (0 = 1 January). */
    public int startDay = 243; // 1 September
    public int state = CLEAR;
    public float tempOffset; // the weather's own warmth or chill
    private float hourT;
    /** Snow lying on the ground, 0..1 (for drawing). */
    public float snowCover;

    public Weather(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "weather";
    }

    public int dayOfYear() {
        return (startDay + w.day() - 1) % 365;
    }

    public String date() {
        int d = dayOfYear();
        int m = 0;
        while (d >= MDAYS[m]) {
            d -= MDAYS[m];
            m++;
        }
        return (d + 1) + " " + MONTHS[m];
    }

    /** The map's climate (Data.B_TEMPERATE...): real-scale maps take their preset's biome; today's maps are temperate. */
    public int biome() {
        return w.r.nation != null ? w.r.nation.biome : Data.B_TEMPERATE;
    }

    // per biome: the year's mean temperature and its swing from winter to summer, the swing from night to day (C)
    private static final float[] MEAN = {11, 25, 19, -5}, SEASON = {13, 9, 8, 15}, DAILY = {5, 9, 4, 5};

    /** Degrees C now: the season, the time of day, the weather (and the climate). */
    public float temperature() {
        double season = -Math.cos((dayOfYear() - 15) / 365.0 * 2 * Math.PI); // -1 mid January, +1 mid July
        int b = biome();
        float mean = MEAN[b] + (float) season * SEASON[b];
        float h = w.hour();
        float daily = (float) -Math.cos((h - 3) / 24.0 * 2 * Math.PI) * DAILY[b];
        return mean + daily + tempOffset;
    }

    /** Frozen north: the lakes and rivers bear ice while it's cold. */
    public boolean iced() {
        return biome() == Data.B_FROZEN && temperature() < -2;
    }

    /** How fast the dead can move now (1 = normal). */
    public float zombieSpeed() {
        float t = temperature();
        float cold = w.c.rule("coldSpeed", 0.7f), k = w.rules.zombieSpeed();
        if (t < -10) return cold * 0.7f * k;
        if (t < 0) return cold * k;
        return k;
    }

    /** How far anyone can see (1 = normal). */
    public float sight() {
        switch (state) {
            case FOG: return 0.5f;
            case RAIN: return 0.8f;
            case STORM: return 0.65f;
            case SNOW: return 0.75f;
            default: return 1;
        }
    }

    /** How far noise carries (1 = normal). */
    public float noise() {
        return state == STORM ? 0.6f : state == RAIN ? 0.8f : state == SNOW ? 0.85f : 1;
    }

    public boolean wet() {
        return state == RAIN || state == STORM;
    }

    @Override
    public void update(float dt) {
        hourT += dt;
        // the weather changes by the game hour (60 s)
        while (hourT >= 60) {
            hourT -= 60;
            change();
        }
        float t = temperature();
        if (state == SNOW) snowCover = Math.min(1, snowCover + dt / 600f);
        else if (t > 2) snowCover = Math.max(0, snowCover - dt / 900f);
        // the heat rots the dead (counted ones; individuals lose health in the same proportion)
        if (t > 28) {
            float rot = w.c.rule("rotPerHour", 0.004f) * dt / 60f;
            Sectors sec = w.sec;
            // (only awake sectors hold any of the dead)
            for (int s = sec.idx.first(); s >= 0; s = sec.idx.next(s)) {
                int z = sec.zIn[s];
                if (z <= 0) continue;
                int lost = (int) (z * rot) + (Rng.unit(w.seed, w.tick, s * 3L + 7) < (z * rot) % 1f ? 1 : 0);
                if (lost > 0) {
                    sec.zIn[s] -= Math.min(z, lost);
                    w.stats.rotted += Math.min(z, lost);
                }
            }
        }
    }

    private void change() {
        Rng r = w.rng;
        if (w.rules.weather() >= 0) {
            // held by the rules sheet
            state = w.rules.weather();
            return;
        }
        float t = temperature();
        boolean winter = t < 3;
        float roll = r.nextFloat();
        int b = biome();
        if (b != Data.B_TEMPERATE) {
            biomeChange(b, roll, winter, t);
            return;
        }
        switch (state) {
            case CLEAR: state = roll < 0.25f ? CLOUDY : roll < 0.3f ? FOG : CLEAR; break;
            case CLOUDY: state = roll < 0.25f ? (winter ? SNOW : RAIN) : roll < 0.45f ? CLEAR : CLOUDY; break;
            case RAIN: state = roll < 0.12f ? STORM : roll < 0.4f ? CLOUDY : RAIN; break;
            case STORM: state = roll < 0.5f ? RAIN : STORM; break;
            case FOG: state = roll < 0.4f ? CLEAR : roll < 0.5f ? CLOUDY : FOG; break;
            case SNOW: state = roll < 0.3f ? CLOUDY : SNOW; break;
            default: state = CLEAR;
        }
        if (state == SNOW && !winter) state = RAIN;
        if (state == RAIN && t < 0) state = SNOW;
        tempOffset += (r.nextFloat() - 0.5f) * 1.5f;
        tempOffset *= 0.92f;
        tempOffset += state == CLEAR ? 0.3f : state == STORM ? -0.5f : 0;
    }

    /**
     * The weather of a biome other than the temperate one (whose odds above are today's): the desert clear and dry, a
     * rare storm; the swamp humid, wet and often in fog; the frozen north grey, snowing much of the year.
     */
    private void biomeChange(int b, float roll, boolean winter, float t) {
        Rng r = w.rng;
        switch (b) {
            case Data.B_DESERT:
                switch (state) {
                    case CLEAR: state = roll < 0.08f ? CLOUDY : CLEAR; break;
                    case CLOUDY: state = roll < 0.06f ? STORM : roll < 0.55f ? CLEAR : CLOUDY; break;
                    case STORM: state = roll < 0.7f ? CLOUDY : STORM; break;
                    default: state = roll < 0.6f ? CLEAR : CLOUDY;
                }
                break;
            case Data.B_SWAMP:
                switch (state) {
                    case CLEAR: state = roll < 0.25f ? CLOUDY : roll < 0.45f ? FOG : CLEAR; break;
                    case CLOUDY: state = roll < 0.35f ? RAIN : roll < 0.5f ? FOG : roll < 0.65f ? CLEAR : CLOUDY; break;
                    case RAIN: state = roll < 0.15f ? STORM : roll < 0.35f ? CLOUDY : RAIN; break;
                    case STORM: state = roll < 0.5f ? RAIN : STORM; break;
                    case FOG: state = roll < 0.18f ? CLEAR : roll < 0.3f ? CLOUDY : FOG; break; // it lies for hours
                    default: state = CLOUDY;
                }
                break;
            default: // frozen
                switch (state) {
                    case CLEAR: state = roll < 0.35f ? CLOUDY : roll < 0.42f ? FOG : CLEAR; break;
                    case CLOUDY: state = roll < 0.4f ? (winter ? SNOW : RAIN) : roll < 0.55f ? CLEAR : CLOUDY; break;
                    case RAIN: state = roll < 0.4f ? CLOUDY : RAIN; break;
                    case FOG: state = roll < 0.4f ? CLEAR : roll < 0.5f ? CLOUDY : FOG; break;
                    case SNOW: state = roll < 0.2f ? CLOUDY : SNOW; break;
                    default: state = CLOUDY;
                }
        }
        if (state == SNOW && !winter) state = RAIN;
        if (state == RAIN && t < 0) state = SNOW;
        tempOffset += (r.nextFloat() - 0.5f) * 1.5f;
        tempOffset *= 0.92f;
        tempOffset += state == CLEAR ? 0.3f : state == STORM ? -0.5f : 0;
    }

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(startDay);
        o.writeInt(state);
        o.writeFloat(tempOffset);
        o.writeFloat(hourT);
        o.writeFloat(snowCover);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        startDay = in.readInt();
        state = in.readInt();
        tempOffset = in.readFloat();
        hourT = in.readFloat();
        snowCover = in.readFloat();
    }

    @Override
    public String status() {
        return date() + "  " + Math.round(temperature()) + "°C " + NAMES[state];
    }

    private float[] streaks = new float[0];
    private int streakN;

    @Override
    public void draw(Gfx g, Camera cam, WorldView view) {
        int W = g.width(), H = g.height();
        float dp = cam.dp, t = view.time;
        if (snowCover > 0.05f && cam.zoom > 0.1f) {
            g.color(((int) (snowCover * 60)) << 24 | 0xF0F4FF);
            g.fillRect(0, 0, W, H);
        }
        if (state == RAIN || state == STORM || state == CLOUDY) {
            // a heavier sky
            g.color(state == STORM ? 0x50101824 : state == RAIN ? 0x34142030 : 0x18202830);
            g.fillRect(0, 0, W, H);
        }
        if (state == FOG) {
            // a haze, and banks of it drifting across
            float far = cam.zoom < 0.2f ? 0.5f : 1;
            g.color(MapPainter.alpha(0xFFC4C8CC, 0.35f * far));
            g.fillRect(0, 0, W, H);
            float s = Math.max(W, H) * 0.7f;
            for (int i = 0; i < 7; i++) {
                float x = ((Rng.unit(91, i, 1) * (W + s) + t * (8 + i * 3) * dp) % (W + s)) - s / 2;
                float y = Rng.unit(91, i, 2) * H;
                view.glow(g, view.glowWhite, x, y, s * (0.6f + Rng.unit(91, i, 3) * 0.6f), 0.5f * far);
            }
        }
        if (wet() && cam.zoom > 0.3f && view.effects > 0 && !view.clean) {
            // splashes on the ground: little rings that spread and fade, each somewhere new each time
            int m = state == STORM ? 90 : 50 * view.effects;
            float rmax = Math.max(3 * dp, 5 * cam.zoom);
            for (int i = 0; i < m; i++) {
                float c = t * 2.2f + Rng.unit(78, i, 0);
                int k = (int) c;
                float ph = c - k;
                float x = Rng.unit(79, i, k) * W, y = Rng.unit(80, i, k) * H;
                g.color((int) ((1 - ph) * 110) << 24 | 0xD0E0F0);
                g.strokeCircle(x, y, rmax * (0.2f + ph), Math.max(0.7f, 0.6f * dp));
            }
        }
        if (wet() || state == SNOW) {
            // streaks (or flakes) over the screen, slanted by the wind
            boolean snow = state == SNOW;
            int n = state == STORM ? 260 : snow ? 160 : 150 * (1 + view.effects) / 2;
            if (view.clean) n /= 3; // the Clean map style: a light hint of the weather
            float far = cam.zoom < 0.15f ? 0.5f : 1;
            float len = (state == STORM ? 22 : 16) * dp, slant = state == STORM ? 0.35f : 0.18f;
            g.color(snow ? 0xD8FFFFFF : state == STORM ? (int) (0x90 * far) << 24 | 0xC0D4EC : (int) (0x78 * far) << 24 | 0xB8CCE4);
            for (int i = 0; i < n; i++) {
                float sp = 0.7f + Rng.unit(77, i, 3) * 0.6f;
                if (snow) {
                    float x = (Rng.unit(77, i, 1) * W + t * 14 * dp * sp + (float) Math.sin(t * 1.3f + i) * 6 * dp) % W;
                    float y = (Rng.unit(77, i, 2) * H + t * 38 * dp * sp) % H;
                    g.fillCircle(x < 0 ? x + W : x, y, (1 + Rng.unit(77, i, 4)) * dp);
                } else {
                    float x = (Rng.unit(77, i, 1) * W + t * 260 * dp * slant * sp) % W;
                    float y = (Rng.unit(77, i, 2) * H + t * 900 * dp * sp) % H;
                    // (all the streaks in one call to the canvas)
                    if (streaks.length < n * 4) streaks = new float[n * 4];
                    int k = streakN++ * 4;
                    streaks[k] = x;
                    streaks[k + 1] = y;
                    streaks[k + 2] = x - len * slant;
                    streaks[k + 3] = y + len;
                }
            }
            if (streakN > 0) g.lines(streaks, streakN, Math.max(1, 0.8f * dp));
            streakN = 0;
        }
        if (state == STORM) {
            // lightning: a flash every few seconds, and the bolt
            float period = 7f;
            int k = (int) (t / period);
            float ph = t - k * period - Rng.unit(55, k, 0) * 4;
            if (ph >= 0 && ph < 0.35f) {
                float a = ph < 0.08f ? 1 : (0.35f - ph) / 0.27f;
                g.color(MapPainter.alpha(0xFFE8EEFF, a * 0.45f));
                g.fillRect(0, 0, W, H);
                g.color(MapPainter.alpha(0xFFF4F8FF, a));
                float x = Rng.unit(55, k, 1) * W, y = 0;
                for (int s = 0; s < 7; s++) {
                    float nx = x + (Rng.unit(55, k, 10 + s) - 0.5f) * 60 * dp, ny = y + H * 0.08f;
                    g.line(x, y, nx, ny, 2.2f * dp);
                    x = nx;
                    y = ny;
                }
            }
        }
    }
}
