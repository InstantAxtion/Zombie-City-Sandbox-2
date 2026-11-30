package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The look and the touch targets. Every screen draws its buttons through here each frame; each button registers
 * its rectangle and an action id, and a tap is matched against what was drawn (topmost first). A button that is
 * drawn always works, and nothing that isn't drawn can be tapped.
 *
 * It also keeps the type scale (every size in one place, times the player's text size), the safe area (a notch or a
 * camera hole at the top), and, for tests, an audit of every label drawn: one that runs off the screen, out of its
 * button or into another label is written down.
 */
public final class Ui {
    // ---- colors: dark menus, light map with white cards
    public static final int BG = 0xFF0E131A, BG2 = 0xFF151C25, CARD = 0xFF1B2430, CARD_HI = 0xFF263244, LINE = 0xFF2C3846,
            TEXT = 0xFFF3F5F8, MUTED = 0xFF98A5B5, FAINT = 0xFF6B7787, ACCENT = 0xFFE5483B, ACCENT_DK = 0xFFC23A2F,
            BLUE = 0xFF3B7BF0, GREEN = 0xFF2FA36B, AMBER = 0xFFF2A93B, STAR = 0xFFF6C343, LOCKED = 0xFFB59A62,
            BODY = 0xFFD7DEE7;
    public static final int PANEL = 0xF7FFFFFF, PANEL_TEXT = 0xFF1C2330, PANEL_MUTED = 0xFF6A7482, PANEL_LINE = 0xFFE3E6EA,
            PANEL_BTN = 0xFFF0F2F5, PANEL_SEL = 0xFF1C2330;
    public static final int S_PRIMARY = 0, S_SECONDARY = 1, S_GHOST = 2, S_LIGHT = 3, S_LIGHT_SEL = 4, S_DANGER = 5;

    // ---- the type scale (dp, before the player's text size)
    public static final float T_DISPLAY = 36, T_TITLE = 22, T_H1 = 18, T_H2 = 16, T_BODY = 15, T_LABEL = 14, T_SMALL = 12.5f,
            T_TINY = 11;
    // ---- spacing (dp)
    public static final float PAD = 16, GAP = 10, RADIUS = 16, BTN_H = 54;

    public float d = 1;
    /** The player's text size: 1, or larger (Settings). */
    public float textScale = 1;
    public Gfx g;
    public int w, h;
    /** The safe area: kept clear of a notch or camera hole (px). */
    public float top, bottom;
    /** Where this frame's screen is drawn from (a screen sliding in): added to every touch target. */
    public float ox;

    // ---- touch targets
    private int n;
    private float[] hx = new float[64], hy = new float[64], hw = new float[64], hh = new float[64];
    private int[] hid = new int[64], harg = new int[64];
    /** Where a finger is down (for the pressed look), or x < 0. */
    public float pressX = -1, pressY = -1;

    public void begin(Gfx g, float density) {
        this.g = g;
        this.d = density;
        w = g.width();
        h = g.height();
        n = 0;
        ox = 0;
        auditN = 0;
        boxL = -1e9f;
        boxR = 1e9f;
        clipT = -1e9f;
        clipB = 1e9f;
    }

    /** While on, drawing registers no touch targets (the caller registers its own, cut to what shows). */
    public boolean noHits;

    public void hit(float x, float y, float ww, float hh2, int id, int arg) {
        if (noHits) return;
        if (n == hid.length) grow();
        hx[n] = x + ox;
        hy[n] = y;
        hw[n] = ww;
        hh[n] = hh2;
        hid[n] = id;
        harg[n] = arg;
        n++;
    }

    private void grow() {
        int c = hid.length * 2;
        hx = java.util.Arrays.copyOf(hx, c);
        hy = java.util.Arrays.copyOf(hy, c);
        hw = java.util.Arrays.copyOf(hw, c);
        hh = java.util.Arrays.copyOf(hh, c);
        hid = java.util.Arrays.copyOf(hid, c);
        harg = java.util.Arrays.copyOf(harg, c);
    }

    /** The target under (x, y), topmost first: {id, arg}, or null. */
    public int[] find(float x, float y) {
        int k = findIndex(x, y);
        return k < 0 ? null : new int[]{hid[k], harg[k]};
    }

    public int findIndex(float x, float y) {
        for (int k = n - 1; k >= 0; k--)
            if (x >= hx[k] && y >= hy[k] && x < hx[k] + hw[k] && y < hy[k] + hh[k]) return k;
        return -1;
    }

    /** The target drawn with this id (and arg, if >= 0), topmost first, or -1. */
    public int indexOf(int id, int arg) {
        for (int k = n - 1; k >= 0; k--) if (hid[k] == id && (arg < 0 || harg[k] == arg)) return k;
        return -1;
    }

    /** Is (x, y) over any target (so a touch there isn't the map's)? */
    public boolean over(float x, float y) {
        return findIndex(x, y) >= 0;
    }

    /** Ids of the targets drawn this frame (for tests: no dead buttons). */
    public int count() {
        return n;
    }

    public float[] rect(int k) {
        return new float[]{hx[k], hy[k], hw[k], hh[k]};
    }

    public float rx(int k) { return hx[k]; }
    public float ry(int k) { return hy[k]; }
    public float rw(int k) { return hw[k]; }
    public float rh(int k) { return hh[k]; }

    public int idAt(int k) {
        return hid[k];
    }

    public int argAt(int k) {
        return harg[k];
    }

    public boolean pressed(float x, float y, float ww, float hh2) {
        float px = pressX - ox;
        return px >= x && pressY >= y && px < x + ww && pressY < y + hh2;
    }

    // ---- text

    /** Text width in pixels at a size in dp (times the player's text size). */
    public float tw(String s, float size, boolean bold) {
        return g.textWidth(s, size * d * textScale, bold);
    }

    public void text(String s, float x, float y, float size, int color, int align, boolean bold) {
        float px = size * d * textScale;
        if (audit) audit(s, x, y, px, align, bold);
        g.color(color);
        g.text(s, x, y, px, align, bold);
    }

    /** The largest size (down to 3/4 of it) at which s fits in width px. */
    public float fit(String s, float size, boolean bold, float width) {
        float min = size * 0.75f;
        while (size > min && tw(s, size, bold) > width) size -= 0.5f;
        return size;
    }

    /** Text shrunk to fit width (and cut with an ellipsis if it still doesn't). */
    public void textFit(String s, float x, float y, float width, float size, int color, int align, boolean bold) {
        float sz = fit(s, size, bold, width);
        if (tw(s, sz, bold) > width) s = ellipsize(s, sz, bold, width);
        text(s, x, y, sz, color, align, bold);
    }

    public String ellipsize(String s, float size, boolean bold, float width) {
        if (tw(s, size, bold) <= width) return s;
        int k = s.length();
        while (k > 1 && tw(s.substring(0, k) + "…", size, bold) > width) k--;
        return s.substring(0, k).trim() + "…";
    }

    private final Map<String, List<String>> wrapCache = new HashMap<String, List<String>>();

    /** Lines of s that fit width (pixels) at size (dp). */
    public List<String> wrap(String s, float size, boolean bold, float width) {
        String key = s.length() + ":" + s.hashCode() + ":" + (int) width + ":" + size + bold + textScale;
        List<String> got = wrapCache.get(key);
        if (got != null) return got;
        List<String> out = new ArrayList<String>();
        for (String para : s.split("\n")) {
            String[] words = para.split(" ");
            StringBuilder line = new StringBuilder();
            for (String wd : words) {
                String tryLine = line.length() == 0 ? wd : line + " " + wd;
                if (line.length() > 0 && tw(tryLine, size, bold) > width) {
                    out.add(line.toString());
                    line.setLength(0);
                    line.append(wd);
                } else {
                    line.setLength(0);
                    line.append(tryLine);
                }
            }
            out.add(line.toString());
        }
        if (wrapCache.size() > 400) wrapCache.clear();
        wrapCache.put(key, out);
        return out;
    }

    public float lineH(float size) {
        return size * 1.45f * d * textScale;
    }

    /** Wrapped text from (x, y) (the first baseline); returns the height used. */
    public float para(String s, float x, float y, float width, float size, int color, boolean bold) {
        List<String> lines = wrap(s, size, bold, width);
        float lh = lineH(size);
        for (int k = 0; k < lines.size(); k++) text(lines.get(k), x, y + k * lh, size, color, Gfx.ALIGN_LEFT, bold);
        return lines.size() * lh;
    }

    public float paraHeight(String s, float width, float size, boolean bold) {
        return wrap(s, size, bold, width).size() * lineH(size);
    }

    // ---- shapes

    /** A soft shadow under a rounded rectangle (a few faint layers, offset down). */
    public void shadow(float x, float y, float ww, float hh2, float r, float strength) {
        for (int k = 3; k >= 1; k--) {
            g.color(alpha(0xFF000000, strength * 0.10f));
            float s = k * 1.6f * d;
            g.fillRoundRect(x - s * 0.5f, y + s * 0.6f, ww + s, hh2 + s * 0.8f, r + s * 0.5f);
        }
    }

    /** A card: rounded, with a soft shadow. */
    public void card(float x, float y, float ww, float hh2, int color) {
        shadow(x, y, ww, hh2, RADIUS * d, 1);
        g.color(color);
        g.fillRoundRect(x, y, ww, hh2, RADIUS * d);
    }

    // ---- buttons

    public void button(float x, float y, float ww, float hh2, String label, int style, int id, int arg) {
        button(x, y, ww, hh2, label, null, style, true, id, arg);
    }

    /** A button with a label and an optional second line (a price); disabled ones are drawn faded and can't be tapped. */
    public void button(float x, float y, float ww, float hh2, String label, String sub, int style, boolean enabled, int id, int arg) {
        boolean p = enabled && pressed(x, y, ww, hh2);
        int bg, fg, subc;
        switch (style) {
            case S_PRIMARY:
                bg = p ? ACCENT_DK : ACCENT;
                fg = 0xFFFFFFFF;
                subc = 0xE6FFFFFF;
                break;
            case S_SECONDARY:
                bg = p ? CARD_HI : CARD;
                fg = TEXT;
                subc = MUTED;
                break;
            case S_LIGHT:
                bg = p ? 0xFFE2E6EB : PANEL_BTN;
                fg = PANEL_TEXT;
                subc = PANEL_MUTED;
                break;
            case S_LIGHT_SEL:
                bg = PANEL_SEL;
                fg = 0xFFFFFFFF;
                subc = 0xFFC9D1DB;
                break;
            case S_DANGER:
                bg = p ? 0xFF3A2024 : 0xFF2A1A1E;
                fg = 0xFFFF8A80;
                subc = MUTED;
                break;
            default:
                bg = p ? 0x22FFFFFF : 0;
                fg = TEXT;
                subc = MUTED;
        }
        if (!enabled) {
            bg = (bg & 0x00FFFFFF) | 0x66000000;
            fg = (fg & 0x00FFFFFF) | 0x77000000;
            subc = (subc & 0x00FFFFFF) | 0x66000000;
        }
        float r = 12 * d;
        // pressed: it sinks a little
        float in = p ? 1.5f * d : 0;
        float bx = x + in, by = y + in, bw = ww - in * 2, bh = hh2 - in * 2;
        if (enabled && !p && style == S_PRIMARY) shadow(bx, by, bw, bh, r, 1.2f);
        if (bg != 0) {
            g.color(bg);
            g.fillRoundRect(bx, by, bw, bh, r);
        }
        if (style == S_PRIMARY && enabled) {
            // a faint sheen on the top half
            g.color(0x14FFFFFF);
            g.fillRoundRect(bx, by, bw, bh * 0.5f, r);
        }
        if (style == S_GHOST) {
            g.color(LINE);
            g.strokeRoundRect(bx + 0.5f, by + 0.5f, bw - 1, bh - 1, r, Math.max(1, d));
        }
        float size = hh2 > 52 * d ? 17 : 15, room = ww - 16 * d;
        box(x + 4 * d, x + ww - 4 * d);
        if (sub == null) {
            float s = fit(label, size, true, room);
            text(ellipsize(label, s, true, room), x + ww / 2, y + hh2 / 2 + s * 0.36f * d * textScale, s, fg, Gfx.ALIGN_CENTER, true);
        } else {
            float s = fit(label, size - 1, true, room), ss = fit(sub, 12, false, room);
            float lh = (s + ss) * d * textScale + 4 * d, top = y + (hh2 - lh) / 2;
            text(ellipsize(label, s, true, room), x + ww / 2, top + s * 0.8f * d * textScale, s, fg, Gfx.ALIGN_CENTER, true);
            text(ellipsize(sub, ss, false, room), x + ww / 2, top + lh - ss * 0.1f * d * textScale, ss, subc, Gfx.ALIGN_CENTER, false);
        }
        unbox();
        if (enabled) hit(x, y, ww, hh2, id, arg);
    }

    /** A round icon button: kind 0 menu, 1 back, 2 close, or an Icons id + 10 (drawn in fg). */
    public void iconButton(float cx, float cy, float r, int kind, boolean light, int id, int arg) {
        iconButton(cx, cy, r, kind, light, false, id, arg);
    }

    public void iconButton(float cx, float cy, float r, int kind, boolean light, boolean on, int id, int arg) {
        boolean p = pressed(cx - r, cy - r, r * 2, r * 2);
        if (p) r *= 0.94f;
        if (light) {
            g.color(0x22000000);
            g.fillCircle(cx, cy + 1.5f * d, r + 0.5f * d);
        }
        g.color(on ? PANEL_SEL : light ? (p ? 0xFFE2E6EB : PANEL) : (p ? CARD_HI : CARD));
        g.fillCircle(cx, cy, r);
        int fg = on ? 0xFFFFFFFF : light ? PANEL_TEXT : TEXT;
        g.color(fg);
        float s = r * 0.42f, lw = Math.max(1.5f, 2 * d);
        if (kind == 0) {
            for (int k = -1; k <= 1; k++) g.line(cx - s, cy + k * s * 0.6f, cx + s, cy + k * s * 0.6f, lw);
        } else if (kind == 1) {
            g.line(cx + s * 0.3f, cy - s, cx - s * 0.6f, cy, lw);
            g.line(cx - s * 0.6f, cy, cx + s * 0.3f, cy + s, lw);
        } else if (kind == 2) {
            g.line(cx - s * 0.7f, cy - s * 0.7f, cx + s * 0.7f, cy + s * 0.7f, lw);
            g.line(cx + s * 0.7f, cy - s * 0.7f, cx - s * 0.7f, cy + s * 0.7f, lw);
        } else Icons.draw(g, kind - 10, cx, cy, r * 1.1f, fg, d);
        hit(cx - r - 4 * d, cy - r - 4 * d, r * 2 + 8 * d, r * 2 + 8 * d, id, arg);
    }

    private final float[] starP = new float[20], starQ = new float[20];

    /** A five-pointed star, filled or as an outline. */
    public void star(float cx, float cy, float r, boolean filled, int color) {
        float[] p = starP;
        for (int k = 0; k < 10; k++) {
            double a = -Math.PI / 2 + k * Math.PI / 5;
            float rr = k % 2 == 0 ? r : r * 0.45f;
            p[k * 2] = cx + (float) Math.cos(a) * rr;
            p[k * 2 + 1] = cy + (float) Math.sin(a) * rr;
        }
        g.color(color);
        g.fillPoly(p, 10);
        if (!filled) {
            float[] q = starQ;
            for (int k = 0; k < 10; k++) {
                q[k * 2] = cx + (p[k * 2] - cx) * 0.7f;
                q[k * 2 + 1] = cy + (p[k * 2 + 1] - cy) * 0.7f;
            }
            g.color(CARD);
            g.fillPoly(q, 10);
        }
    }

    /** A padlock about 2r wide, centered on (cx, cy): something not unlocked yet. */
    public static void lock(Gfx g, float cx, float cy, float r, int color) {
        g.color(color);
        g.strokeCircle(cx, cy - r * 0.35f, r * 0.62f, r * 0.34f);
        g.fillRoundRect(cx - r, cy - r * 0.2f, r * 2, r * 1.45f, r * 0.3f);
    }

    /** A toggle switch (on/off) with its touch target covering the whole row (x0..x1). */
    public void toggle(float x0, float y, float x1, float rowH, boolean on, int id) {
        float tw0 = 46 * d, th = 26 * d, tx = x1 - tw0, ty = y + (rowH - th) / 2;
        g.color(on ? GREEN : LINE);
        g.fillRoundRect(tx, ty, tw0, th, th / 2);
        g.color(0x33000000);
        g.fillCircle(on ? tx + tw0 - th / 2 : tx + th / 2, ty + th / 2 + d, th / 2 - 3 * d);
        g.color(0xFFFFFFFF);
        g.fillCircle(on ? tx + tw0 - th / 2 : tx + th / 2, ty + th / 2, th / 2 - 3 * d);
        hit(x0, y, x1 - x0, rowH, id, 0);
    }

    /** A slider (0..1) from x0 to x1, centered on cy; its touch target is a tall strip. Returns nothing: Game drags it. */
    public void slider(float x0, float x1, float cy, float value, boolean enabled, int id, int arg) {
        float th = 6 * d, kr = 11 * d;
        value = Math.max(0, Math.min(1, value));
        g.color(LINE);
        g.fillRoundRect(x0, cy - th / 2, x1 - x0, th, th / 2);
        g.color(enabled ? ACCENT : 0xFF4A5566);
        g.fillRoundRect(x0, cy - th / 2, Math.max(th, (x1 - x0) * value), th, th / 2);
        float kx = x0 + (x1 - x0) * value;
        g.color(0x44000000);
        g.fillCircle(kx, cy + 1.5f * d, kr);
        g.color(enabled ? 0xFFFFFFFF : 0xFF8A94A0);
        g.fillCircle(kx, cy, kr);
        hit(x0 - kr, cy - 22 * d, x1 - x0 + kr * 2, 44 * d, id, arg);
    }

    public static String money(int v) {
        return "$" + thousands(v);
    }

    public static String thousands(int v) {
        String s = Integer.toString(Math.abs(v));
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < s.length(); k++) {
            if (k > 0 && (s.length() - k) % 3 == 0) b.append(',');
            b.append(s.charAt(k));
        }
        return (v < 0 ? "-" : "") + b;
    }

    public static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, (int) (((color >>> 24) & 0xFF) * a)));
        return (al << 24) | (color & 0xFFFFFF);
    }

    /** Mixes two colors (t = 0: a, 1: b). */
    public static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = 0;
        for (int sh = 0; sh < 32; sh += 8) {
            int ca = (a >>> sh) & 0xFF, cb = (b >>> sh) & 0xFF;
            r |= Math.round(ca + (cb - ca) * t) << sh;
        }
        return r;
    }

    /** Easing: quick then gentle. */
    public static float easeOut(float t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }

    /** Easing that overshoots a little and settles (a pop). */
    public static float easeBack(float t) {
        t = Math.max(0, Math.min(1, t));
        float c = 1.9f;
        return 1 + (c + 1) * (t - 1) * (t - 1) * (t - 1) + c * (t - 1) * (t - 1);
    }

    // ------------------------------------------------------------------ the label audit (tests)

    /** When on, every label is checked: inside the screen and its box, and clear of the labels before it. */
    public boolean audit;
    /** What the audit found (each once). */
    public final java.util.LinkedHashSet<String> problems = new java.util.LinkedHashSet<String>();
    /** The screen being drawn (for the audit's messages). */
    public String where = "";
    private float[] ar = new float[4 * 256];
    private String[] as = new String[256];
    private int auditN;
    private float boxL, boxR, saveL, saveR, clipT, clipB;

    /** Labels from here on must stay between x0 and x1 (a button, a card). */
    public void box(float x0, float x1) {
        saveL = boxL;
        saveR = boxR;
        boxL = x0;
        boxR = x1;
    }

    public void unbox() {
        boxL = saveL;
        boxR = saveR;
    }

    /** Only labels between these lines show (a scrolling list): the rest aren't checked. */
    public void clipY(float t, float b) {
        clipT = t;
        clipB = b;
    }

    /** What's drawn from here on is on top of what came before (a dialog, a toast): it may cover other labels. */
    public void layer() {
        auditN = 0;
    }

    private void audit(String s, float x, float y, float px, int align, boolean bold) {
        if (s.trim().length() == 0) return;
        float tw = g.textWidth(s, px, bold);
        float x0 = align == Gfx.ALIGN_LEFT ? x : align == Gfx.ALIGN_CENTER ? x - tw / 2 : x - tw;
        float x1 = x0 + tw, y0 = y - px * 0.75f, y1 = y + px * 0.2f;
        if (y1 < clipT || y0 > clipB) return; // scrolled out of sight
        float tol = 1.5f;
        if (x0 < Math.max(0, boxL) - tol || x1 > Math.min(w, boxR) + tol)
            problems.add(where + ": \"" + s + "\" runs out of its space by " + Math.round(Math.max(Math.max(0, boxL) - x0, x1 - Math.min(w, boxR))) + " px");
        for (int k = 0; k < auditN; k++) {
            float ox0 = Math.max(x0, ar[k * 4]), ox1 = Math.min(x1, ar[k * 4 + 2]);
            float oy0 = Math.max(y0, ar[k * 4 + 1]), oy1 = Math.min(y1, ar[k * 4 + 3]);
            if (ox1 - ox0 > 2 && oy1 - oy0 > Math.min(y1 - y0, ar[k * 4 + 3] - ar[k * 4 + 1]) * 0.3f)
                problems.add(where + ": \"" + s + "\" overlaps \"" + as[k] + "\"");
        }
        if (auditN == as.length) {
            ar = java.util.Arrays.copyOf(ar, ar.length * 2);
            as = java.util.Arrays.copyOf(as, as.length * 2);
        }
        ar[auditN * 4] = x0;
        ar[auditN * 4 + 1] = y0;
        ar[auditN * 4 + 2] = x1;
        ar[auditN * 4 + 3] = y1;
        as[auditN++] = s;
    }
}
