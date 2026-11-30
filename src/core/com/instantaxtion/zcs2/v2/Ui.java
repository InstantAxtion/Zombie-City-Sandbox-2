package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The look and the touch targets. Every screen draws its buttons through here each frame; each button registers
 * its rectangle and an action id, and a tap is matched against what was drawn (topmost first). A button that is
 * drawn always works, and nothing that isn't drawn can be tapped.
 */
public final class Ui {
    // ---- colors: dark menus, light map with white cards
    public static final int BG = 0xFF0E131A, BG2 = 0xFF151C25, CARD = 0xFF1B2430, CARD_HI = 0xFF263244, LINE = 0xFF2C3846,
            TEXT = 0xFFF3F5F8, MUTED = 0xFF98A5B5, ACCENT = 0xFFE5483B, ACCENT_DK = 0xFFC23A2F, BLUE = 0xFF3B7BF0,
            GREEN = 0xFF2FA36B, AMBER = 0xFFF2A93B, STAR = 0xFFF6C343;
    public static final int PANEL = 0xF7FFFFFF, PANEL_TEXT = 0xFF1C2330, PANEL_MUTED = 0xFF6A7482, PANEL_LINE = 0xFFE3E6EA,
            PANEL_BTN = 0xFFF0F2F5, PANEL_SEL = 0xFF1C2330;
    public static final int S_PRIMARY = 0, S_SECONDARY = 1, S_GHOST = 2, S_LIGHT = 3, S_LIGHT_SEL = 4, S_DANGER = 5;

    public float d = 1;
    public Gfx g;
    public int w, h;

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
    }

    public void hit(float x, float y, float ww, float hh2, int id, int arg) {
        if (n == hid.length) grow();
        hx[n] = x;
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
        for (int k = n - 1; k >= 0; k--)
            if (x >= hx[k] && y >= hy[k] && x < hx[k] + hw[k] && y < hy[k] + hh[k]) return new int[]{hid[k], harg[k]};
        return null;
    }

    /** Is (x, y) over any target (so a touch there isn't the map's)? */
    public boolean over(float x, float y) {
        return find(x, y) != null;
    }

    /** Ids of the targets drawn this frame (for tests: no dead buttons). */
    public int count() {
        return n;
    }

    public float[] rect(int k) {
        return new float[]{hx[k], hy[k], hw[k], hh[k]};
    }

    public int idAt(int k) {
        return hid[k];
    }

    public int argAt(int k) {
        return harg[k];
    }

    private boolean pressed(float x, float y, float ww, float hh2) {
        return pressX >= x && pressY >= y && pressX < x + ww && pressY < y + hh2;
    }

    // ---- text
    public float tw(String s, float size, boolean bold) {
        return g.textWidth(s, size * d, bold);
    }

    public void text(String s, float x, float y, float size, int color, int align, boolean bold) {
        g.color(color);
        g.text(s, x, y, size * d, align, bold);
    }

    private final Map<String, List<String>> wrapCache = new HashMap<String, List<String>>();

    /** Lines of s that fit width (pixels) at size (dp). */
    public List<String> wrap(String s, float size, boolean bold, float width) {
        String key = s.length() + ":" + s.hashCode() + ":" + (int) width + ":" + size + bold;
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

    /** Wrapped text from (x, y) (the first baseline); returns the height used. */
    public float para(String s, float x, float y, float width, float size, int color, boolean bold) {
        List<String> lines = wrap(s, size, bold, width);
        float lh = size * 1.45f * d;
        for (int k = 0; k < lines.size(); k++) text(lines.get(k), x, y + k * lh, size, color, Gfx.ALIGN_LEFT, bold);
        return lines.size() * lh;
    }

    public float paraHeight(String s, float width, float size, boolean bold) {
        return wrap(s, size, bold, width).size() * size * 1.45f * d;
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
        if (bg != 0) {
            g.color(bg);
            g.fillRoundRect(x, y, ww, hh2, r);
        }
        if (style == S_GHOST) {
            g.color(LINE);
            g.strokeRoundRect(x + 0.5f, y + 0.5f, ww - 1, hh2 - 1, r, Math.max(1, d));
        }
        float size = hh2 > 52 * d ? 17 : 15;
        if (sub == null) {
            text(label, x + ww / 2, y + hh2 / 2 + size * 0.36f * d, size, fg, Gfx.ALIGN_CENTER, true);
        } else {
            text(label, x + ww / 2, y + hh2 / 2 - 2 * d, size - 1, fg, Gfx.ALIGN_CENTER, true);
            text(sub, x + ww / 2, y + hh2 / 2 + 14 * d, 12, subc, Gfx.ALIGN_CENTER, false);
        }
        if (enabled) hit(x, y, ww, hh2, id, arg);
    }

    /** A round icon button (the menu and back buttons): kind 0 menu, 1 back, 2 close. */
    public void iconButton(float cx, float cy, float r, int kind, boolean light, int id, int arg) {
        boolean p = pressed(cx - r, cy - r, r * 2, r * 2);
        g.color(light ? (p ? 0xFFE2E6EB : PANEL) : (p ? CARD_HI : CARD));
        g.fillCircle(cx, cy, r);
        int fg = light ? PANEL_TEXT : TEXT;
        g.color(fg);
        float s = r * 0.42f, lw = Math.max(1.5f, 2 * d);
        if (kind == 0) {
            for (int k = -1; k <= 1; k++) g.line(cx - s, cy + k * s * 0.6f, cx + s, cy + k * s * 0.6f, lw);
        } else if (kind == 1) {
            g.line(cx + s * 0.3f, cy - s, cx - s * 0.6f, cy, lw);
            g.line(cx - s * 0.6f, cy, cx + s * 0.3f, cy + s, lw);
        } else {
            g.line(cx - s * 0.7f, cy - s * 0.7f, cx + s * 0.7f, cy + s * 0.7f, lw);
            g.line(cx + s * 0.7f, cy - s * 0.7f, cx - s * 0.7f, cy + s * 0.7f, lw);
        }
        hit(cx - r - 4 * d, cy - r - 4 * d, r * 2 + 8 * d, r * 2 + 8 * d, id, arg);
    }

    /** A five-pointed star, filled or as an outline. */
    public void star(float cx, float cy, float r, boolean filled, int color) {
        float[] p = new float[20];
        for (int k = 0; k < 10; k++) {
            double a = -Math.PI / 2 + k * Math.PI / 5;
            float rr = k % 2 == 0 ? r : r * 0.45f;
            p[k * 2] = cx + (float) Math.cos(a) * rr;
            p[k * 2 + 1] = cy + (float) Math.sin(a) * rr;
        }
        if (filled) {
            g.color(color);
            g.fillPoly(p, 10);
        } else {
            g.color(color);
            g.fillPoly(p, 10);
            float[] q = new float[20];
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
        g.color(0xFFFFFFFF);
        g.fillCircle(on ? tx + tw0 - th / 2 : tx + th / 2, ty + th / 2, th / 2 - 3 * d);
        hit(x0, y, x1 - x0, rowH, id, 0);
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
}
