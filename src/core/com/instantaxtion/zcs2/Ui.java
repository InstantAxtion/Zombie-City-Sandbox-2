package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.List;

/**
 * A small immediate-mode interface kit: every frame each screen draws its buttons and panels, and each button
 * leaves a hit area behind with an id. A tap goes to the last-drawn (topmost) area under the finger.
 */
public final class Ui {
    public static final int BG = 0xE0141A22, PANEL = 0xF2182029, LINE = 0xFF2E3946, TEXT = 0xFFEDEFF2, DIM = 0xFFA0AAB6,
            ACCENT = 0xFFE0453A, ON = 0xFF2F6FDC, GOOD = 0xFF4FB061, WARN = 0xFFE0A030, SCREEN = 0xFF0E1116, BAR = 0xF0121820;
    /** The type scale, in dp: small, body, large, title. Nothing is drawn smaller than S. */
    public static final float S = 12, M = 13, L = 15, XL = 20;

    private static final class Hit {
        String id, label;
        float x, y, w, h;
    }

    private final List<Hit> hits = new ArrayList<Hit>();
    private int used;
    public float d = 2; // pixels per dp
    public String pressed;
    public Gfx g;

    public void begin(Gfx g, float density) {
        this.g = g;
        d = density;
        used = 0;
        hitClip = false;
    }

    // while set, hit areas are cut to this rectangle (a scrolled list: a row half out of it takes no taps outside)
    private boolean hitClip;
    private float hcx0, hcy0, hcx1, hcy1;

    /** Cuts the hit areas made from now on to this rectangle (the visible part of a scrolling list). */
    public void clipHits(float x, float y, float w, float h) {
        hitClip = true;
        hcx0 = x;
        hcy0 = y;
        hcx1 = x + w;
        hcy1 = y + h;
    }

    public void unclipHits() {
        hitClip = false;
    }

    private void hit(String id, float x, float y, float w, float h) {
        if (hitClip) {
            float x1 = Math.min(x + w, hcx1), y1 = Math.min(y + h, hcy1);
            x = Math.max(x, hcx0);
            y = Math.max(y, hcy0);
            w = x1 - x;
            h = y1 - y;
            if (w <= 0 || h <= 0) return;
        }
        Hit t;
        if (used < hits.size()) t = hits.get(used);
        else {
            t = new Hit();
            hits.add(t);
        }
        used++;
        t.id = id;
        t.label = nextLabel;
        nextLabel = null;
        t.x = x;
        t.y = y;
        t.w = w;
        t.h = h;
    }

    /** The name the next hit area is given (what a tap-and-hold shows). */
    private String nextLabel;

    /** The name of the button with this id (the topmost), or null. */
    public String labelOf(String id) {
        for (int i = used - 1; i >= 0; i--) {
            Hit t = hits.get(i);
            if (t.id.equals(id)) return t.label;
        }
        return null;
    }

    /** Names the next button drawn (for one drawn with area()). */
    public void named(String label) {
        nextLabel = label;
    }

    /** Marks an area as taken (so taps on a panel don't fall through to the map). */
    public void block(float x, float y, float w, float h) {
        hit("", x, y, w, h);
    }

    /** A hit area with no drawing. */
    public void area(String id, float x, float y, float w, float h) {
        hit(id, x, y, w, h);
    }

    /** The middle of the hit area with this id (for scripted taps in tests), or null. */
    public float[] find(String id) {
        for (int i = used - 1; i >= 0; i--) {
            Hit t = hits.get(i);
            if (t.id.equals(id)) return new float[]{t.x + t.w / 2, t.y + t.h / 2};
        }
        return null;
    }

    /** The hit area with this id as {x, y, w, h} (the topmost, as drawn this frame), or null: for pointing at it. */
    public float[] rect(String id) {
        for (int i = used - 1; i >= 0; i--) {
            Hit t = hits.get(i);
            if (t.id.equals(id)) return new float[]{t.x, t.y, t.w, t.h};
        }
        return null;
    }

    public String at(float x, float y) {
        for (int i = used - 1; i >= 0; i--) {
            Hit t = hits.get(i);
            if (x >= t.x && y >= t.y && x < t.x + t.w && y < t.y + t.h) return t.id;
        }
        return null;
    }

    public float dp(float v) {
        return v * d;
    }

    public void panel(float x, float y, float w, float h) {
        g.color(0x60000000);
        g.fillRoundRect(x + dp(1), y + dp(2), w, h, dp(12));
        g.color(PANEL);
        g.fillRoundRect(x, y, w, h, dp(12));
        g.color(0x18FFFFFF);
        g.fillRect(x + dp(10), y + dp(0.5f), w - dp(20), dp(1));
        block(x, y, w, h);
    }

    /** The text cut to a width with an ellipsis (allocates only when it has to cut). */
    /** The largest size from size down to min at which s fits in maxW (min if it never does). */
    public static float shrink(Gfx g, String s, float maxW, float size, float min, boolean bold) {
        float w = g.textWidth(s, size, bold);
        return w <= maxW ? size : Math.max(min, size * maxW / w * 0.97f); // (a little under: widths aren't quite in proportion)
    }

    /** Every text cut short since this was set (UiShot's truncation scan), or null. */
    static java.util.Set<String> cuts;

    public static String fit(Gfx g, String s, float maxW, float size, boolean bold) {
        if (s == null) return "";
        if (g.textWidth(s, size, bold) <= maxW) return s;
        if (cuts != null) {
            StackTraceElement[] st = new Throwable().getStackTrace();
            StackTraceElement c = st[st.length > 2 && st[1].getMethodName().equals("label") ? 2 : 1];
            cuts.add(s + "   <- " + c.getFileName() + ":" + c.getLineNumber());
        }
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (g.textWidth(s.substring(0, mid) + "\u2026", size, bold) <= maxW) lo = mid;
            else hi = mid - 1;
        }
        return lo <= 0 ? "\u2026" : s.substring(0, lo).trim() + "\u2026";
    }

    /** A small rounded tag; returns its width. */
    public float chip(float x, float y, String text, float sizeDp, int bg, int fg, boolean bold) {
        float ts = dp(sizeDp), w = g.textWidth(text, ts, bold) + dp(12), h = ts * 1.75f;
        g.color(bg);
        g.fillRoundRect(x, y, w, h, h / 2);
        g.color(fg);
        g.text(text, x + dp(6), y + h / 2 + ts * 0.36f, ts, Gfx.ALIGN_LEFT, bold);
        return w;
    }

    /** A toolbar button: an icon over a short label. */
    public void iconButton(String id, float x, float y, float w, float h, String icon, String label, boolean on) {
        boolean down = id.equals(pressed);
        if (on || down) {
            g.color(on ? 0xFF24426E : 0xFF2C3746);
            g.fillRoundRect(x, y, w, h, dp(10));
        }
        if (on) {
            g.color(ON);
            g.fillRoundRect(x + w * 0.3f, y + dp(2), w * 0.4f, dp(3), dp(1.5f));
        }
        int col = on ? 0xFFFFFFFF : 0xFFC8D0DA;
        boolean labelled = label != null && label.length() > 0 && h > dp(40);
        float is = Math.min(dp(22), Math.min(w, h) * 0.5f);
        float iy = labelled ? y + h * 0.4f : y + h / 2;
        Icons.draw(g, icon, x + w / 2, iy, is, col);
        nextLabel = label;
        if (labelled) {
            // under its icon a name may go a little under the body size to stay whole (ten tools on a narrow phone)
            float ts = dp(S);
            while (g.textWidth(label, ts, false) > w - dp(1) && ts > dp(9)) ts -= dp(0.25f);
            // and on the narrowest, just small enough to stay whole
            float lw = g.textWidth(label, ts, false);
            if (lw > w - dp(1)) ts = Math.max(dp(7.5f), ts * (w - dp(1)) / lw * 0.97f);
            g.color(col);
            g.text(fit(g, label, w - dp(1), ts, false), x + w / 2, y + h - dp(7), ts, Gfx.ALIGN_CENTER, false);
        }
        hit(id, x, y, w, h);
    }

    /** An on/off switch drawn at the right of a row. */
    public void toggle(String id, float x, float y, float w, float h, boolean on) {
        float tw = dp(44), th = dp(24), tx = x + w - tw, ty = y + (h - th) / 2;
        g.color(on ? ON : 0xFF3A4452);
        g.fillRoundRect(tx, ty, tw, th, th / 2);
        g.color(0xFFFFFFFF);
        g.fillCircle(on ? tx + tw - th / 2 : tx + th / 2, ty + th / 2, th / 2 - dp(3));
        nextLabel = on ? "On" : "Off";
        hit(id, x, y, w, h);
    }

    public void button(String id, float x, float y, float w, float h, String label, boolean on) {
        button(id, x, y, w, h, label, on, 14);
    }

    public void button(String id, float x, float y, float w, float h, String label, boolean on, float textDp) {
        boolean down = id.equals(pressed);
        g.color(on ? ON : down ? 0xFF3A4656 : 0xFF283240);
        g.fillRoundRect(x, y, w, h, dp(8));
        if (!on) {
            g.color(LINE);
            g.fillRect(x + dp(6), y + h - dp(1), w - dp(12), dp(1));
        }
        g.color(TEXT);
        // never smaller than the small size: a long label goes over two lines instead
        float ts = dp(Math.max(textDp, S));
        while (g.textWidth(label, ts, true) > w - dp(10) && ts > dp(S) + 0.5f) ts = Math.max(dp(S), ts * 0.92f);
        label(x, y, w, h, label, ts, !on);
        nextLabel = label;
        hit(id, x, y, w, h);
    }

    /** A button's label, ts big: one line if it fits, else two (never cut while two fit). */
    private void label(float x, float y, float w, float h, String label, float ts, boolean dimCost) {
        String[] two = g.textWidth(label, ts, true) > w - dp(8) ? twoLines(g, label, w - dp(8), ts) : null;
        if (two != null && h >= ts * 2.3f) {
            // too long for one line: two, never cut (a cost in brackets goes underneath, smaller)
            boolean cost = label.endsWith(")") && two[1].startsWith("(");
            float ts2 = cost ? dp(S) * 0.92f : ts, gap = ts * 0.2f, top = y + (h - ts - ts2 - gap) / 2;
            g.text(fit(g, two[0], w - dp(8), ts, true), x + w / 2, top + ts * 0.86f, ts, Gfx.ALIGN_CENTER, true);
            if (cost && dimCost) g.color(DIM);
            g.text(fit(g, cost ? two[1].substring(1, two[1].length() - 1) : two[1], w - dp(8), ts2, !cost), x + w / 2,
                    top + ts + gap + ts2 * 0.86f, ts2, Gfx.ALIGN_CENTER, !cost);
        } else g.text(fit(g, label, w - dp(8), ts, true), x + w / 2, y + h / 2 + ts * 0.36f, ts, Gfx.ALIGN_CENTER, true);
    }

    /**
     * A button's label over two lines: at a cost in brackets if it has one, else at the space that best balances
     * the lines (null if it has no space to break at).
     */
    static String[] twoLines(Gfx g, String label, float maxW, float ts) {
        int b = label.endsWith(")") ? label.lastIndexOf(" (") : -1;
        if (b > 0) return new String[]{label.substring(0, b), label.substring(b + 1)};
        int best = -1;
        float bestW = Float.MAX_VALUE;
        for (int k = label.indexOf(' '); k > 0; k = label.indexOf(' ', k + 1)) {
            float m = Math.max(g.textWidth(label.substring(0, k), ts, true), g.textWidth(label.substring(k + 1), ts, true));
            if (m < bestW) {
                bestW = m;
                best = k;
            }
        }
        return best < 0 ? null : new String[]{label.substring(0, best), label.substring(best + 1)};
    }

    /** A dropdown: the value chosen now and a down arrow; a tap opens the list of every choice (Game.openPick). */
    public void dropdown(String id, float x, float y, float w, float h, String value) {
        dropdown(id, x, y, w, h, value, false);
    }

    /** A dropdown; on: its value isn't the usual one (drawn in the accent of a chosen button). */
    public void dropdown(String id, float x, float y, float w, float h, String value, boolean on) {
        boolean down = id.equals(pressed);
        g.color(on ? ON : down ? 0xFF3A4656 : 0xFF283240);
        g.fillRoundRect(x, y, w, h, dp(8));
        g.color(LINE);
        g.fillRect(x + dp(6), y + h - dp(1), w - dp(12), dp(1));
        float ts = dp(13), aw = dp(18);
        g.color(TEXT);
        g.text(fit(g, value, w - aw - dp(14), ts, true), x + dp(10), y + h / 2 + ts * 0.36f, ts, Gfx.ALIGN_LEFT, true);
        g.color(on ? TEXT : DIM);
        g.text("\u25BE", x + w - dp(14), y + h / 2 + ts * 0.4f, dp(15), Gfx.ALIGN_CENTER, true);
        nextLabel = value;
        hit(id, x, y, w, h);
    }

    /** One text size (dp) for a row of buttons each w wide: the largest up to textDp at which every label fits, so a row of tabs doesn't mix sizes. */
    public float rowSize(String[] labels, float w, float textDp) {
        float ts = textDp;
        for (String l : labels) while (ts > S && g.textWidth(l, dp(ts), true) > w - dp(10)) ts = Math.max(S, ts - 0.5f);
        return ts;
    }

    /** A button that does nothing now (greyed, not tappable). */
    public void disabled(float x, float y, float w, float h, String label, float textDp) {
        g.color(0xFF1E252E);
        g.fillRoundRect(x, y, w, h, dp(8));
        g.color(0xFF5E6874);
        float ts = dp(Math.max(textDp, S));
        while (g.textWidth(label, ts, true) > w - dp(10) && ts > dp(S) + 0.5f) ts = Math.max(dp(S), ts * 0.92f);
        label(x, y, w, h, label, ts, false);
        block(x, y, w, h);
    }

    /** A big call-to-action button. */
    public void bigButton(String id, float x, float y, float w, float h, String label, int color) {
        boolean down = id.equals(pressed);
        g.color(down ? MapPainter.shade(color, 0.8f) : color);
        g.fillRoundRect(x, y, w, h, dp(10));
        g.color(0xFFFFFFFF);
        float ts = dp(17);
        g.text(label, x + w / 2, y + h / 2 + ts * 0.36f, ts, Gfx.ALIGN_CENTER, true);
        nextLabel = label;
        hit(id, x, y, w, h);
    }

    /** A tappable row with a title and a line of detail. */
    public void card(String id, float x, float y, float w, float h, String title, String detail, boolean on) {
        boolean down = id.equals(pressed);
        g.color(on ? 0xFF24426E : down ? 0xFF2C3746 : 0xFF222B36);
        g.fillRoundRect(x, y, w, h, dp(8));
        if (on) {
            g.color(ON);
            g.fillRoundRect(x, y, dp(4), h, dp(2));
        }
        g.color(TEXT);
        g.text(fit(g, title, w - dp(24), dp(14), true), x + dp(12), y + dp(22), dp(14), Gfx.ALIGN_LEFT, true);
        if (detail != null) wrap(Names.readable(detail), x + dp(12), y + dp(40), w - dp(24), dp(12), DIM, Math.max(1, (int) ((h - dp(46)) / (dp(12) * 1.3f)) + 1));
        nextLabel = title;
        hit(id, x, y, w, h);
    }

    /** The height a card needs for its detail text at a width. */
    public float cardH(String detail, float w) {
        int n = detail == null ? 0 : lines(g, detail, w - dp(24), dp(12));
        return dp(34) + n * dp(12) * 1.3f + dp(14);
    }

    /** Draws text wrapped to a width; returns the height used. Lines above or below the screen aren't drawn. */
    public float wrap(String text, float x, float y, float w, float size, int color, int maxLines) {
        if (text == null || text.length() == 0) return 0;
        g.color(color);
        Wrapped wr = wrapped(g, text, w, size);
        String[] ls = wr.lines;
        float lh = size * 1.3f;
        int n = Math.min(ls.length, Math.max(1, maxLines));
        float top = -lh, bottom = g.height() + lh;
        for (int i = 0; i < n; i++) {
            float ly = y + i * lh;
            if (ly < top || ly > bottom) continue;
            g.text(i == n - 1 && n < ls.length ? wr.cut(i) : ls[i], x, ly, size, Gfx.ALIGN_LEFT, false);
        }
        return n * lh;
    }

    /** Text broken into lines at a width and size: worked out once and kept (measuring words every frame is slow). */
    public static final class Wrapped {
        final float w, size;
        public final String[] lines;
        private String cut;
        private int cutAt = -1;

        Wrapped(float w, float size, String[] lines) {
            this.w = w;
            this.size = size;
            this.lines = lines;
        }

        /** Line i with an ellipsis (the last that fits when the text is cut short). */
        String cut(int i) {
            if (cutAt != i) {
                cut = lines[i] + "...";
                cutAt = i;
            }
            return cut;
        }
    }

    private static final java.util.HashMap<String, Object> WRAPS = new java.util.HashMap<String, Object>();
    private static Class<?> wrapG;

    /** The text's lines at a width (cached by text, width and size). */
    public static Wrapped wrapped(Gfx g, String text, float w, float size) {
        if (text == null) text = "";
        if (wrapG != g.getClass()) {
            WRAPS.clear();
            wrapG = g.getClass();
        }
        Object o = WRAPS.get(text);
        if (o instanceof Wrapped) {
            Wrapped c = (Wrapped) o;
            if (c.w == w && c.size == size) return c;
        } else if (o instanceof Wrapped[]) {
            for (Wrapped c : (Wrapped[]) o) if (c.w == w && c.size == size) return c;
        }
        Wrapped made = new Wrapped(w, size, breakLines(g, text, w, size));
        if (WRAPS.size() > 4000) {
            WRAPS.clear();
            o = null;
        }
        if (o instanceof Wrapped) WRAPS.put(text, new Wrapped[]{made, (Wrapped) o});
        else if (o instanceof Wrapped[]) {
            Wrapped[] a = (Wrapped[]) o;
            Wrapped[] b = new Wrapped[Math.min(a.length + 1, 6)];
            b[0] = made;
            System.arraycopy(a, 0, b, 1, b.length - 1);
            WRAPS.put(text, b);
        } else WRAPS.put(text, made);
        return made;
    }

    private static String[] breakLines(Gfx g, String text, float w, float size) {
        String[] words = text.split(" ");
        ArrayList<String> out = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String tryLine = line.length() == 0 ? words[i] : line + " " + words[i];
            if (line.length() > 0 && g.textWidth(tryLine, size, false) > w) {
                out.add(line.toString());
                line.setLength(0);
                line.append(words[i]);
            } else {
                line.setLength(0);
                line.append(tryLine);
            }
        }
        if (line.length() > 0 || out.isEmpty()) out.add(line.toString());
        return out.toArray(new String[0]);
    }

    public static int lines(Gfx g, String text, float w, float size) {
        return wrapped(g, text, w, size).lines.length;
    }

    public void label(String s, float x, float y, float sizeDp, int color, boolean bold) {
        g.color(color);
        g.text(s, x, y, dp(sizeDp), Gfx.ALIGN_LEFT, bold);
    }

    public void title(String s, float x, float y) {
        g.color(TEXT);
        g.text(s, x, y, dp(20), Gfx.ALIGN_LEFT, true);
    }
}
