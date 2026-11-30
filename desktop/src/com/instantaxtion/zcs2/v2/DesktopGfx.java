package com.instantaxtion.zcs2.v2;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;

/** Gfx on Java2D, for tests, screenshots and the desktop window. */
public final class DesktopGfx implements Gfx {
    final Graphics2D g;
    private final int w, h;
    private final Deque<AffineTransform> stack = new ArrayDeque<AffineTransform>();
    private final Deque<java.awt.Shape> clips = new ArrayDeque<java.awt.Shape>();
    private final Line2D.Float line = new Line2D.Float();
    private final Ellipse2D.Float oval = new Ellipse2D.Float();
    private final Rectangle2D.Float rect = new Rectangle2D.Float();
    private final Path2D.Float path = new Path2D.Float();
    private static final Font[] FONTS = new Font[2];
    /** Draw calls since made (for the performance tests). */
    public long calls;

    public DesktopGfx(Graphics2D g, int w, int h) {
        this.g = g;
        this.w = w;
        this.h = h;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    public int width() { return w; }
    public int height() { return h; }

    public void color(int argb) {
        g.setColor(new Color(argb, true));
    }

    public void fillRect(float x, float y, float ww, float hh) {
        calls++;
        rect.setRect(x, y, ww, hh);
        g.fill(rect);
    }

    public void strokeRect(float x, float y, float ww, float hh, float lw) {
        calls++;
        g.setStroke(new BasicStroke(lw));
        rect.setRect(x, y, ww, hh);
        g.draw(rect);
    }

    public void fillRoundRect(float x, float y, float ww, float hh, float r) {
        calls++;
        g.fill(new RoundRectangle2D.Float(x, y, ww, hh, r * 2, r * 2));
    }

    public void strokeRoundRect(float x, float y, float ww, float hh, float r, float lw) {
        calls++;
        g.setStroke(new BasicStroke(lw));
        g.draw(new RoundRectangle2D.Float(x, y, ww, hh, r * 2, r * 2));
    }

    public void line(float x1, float y1, float x2, float y2, float lw) {
        calls++;
        g.setStroke(new BasicStroke(lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        line.setLine(x1, y1, x2, y2);
        g.draw(line);
    }

    public void polyline(float[] xy, int n, float lw) {
        if (n < 2) return;
        calls++;
        g.setStroke(new BasicStroke(lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 1; i < n; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
        g.draw(path);
    }

    public void fillCircle(float cx, float cy, float r) {
        calls++;
        oval.setFrame(cx - r, cy - r, r * 2, r * 2);
        g.fill(oval);
    }

    public void strokeCircle(float cx, float cy, float r, float lw) {
        calls++;
        g.setStroke(new BasicStroke(lw));
        oval.setFrame(cx - r, cy - r, r * 2, r * 2);
        g.draw(oval);
    }

    public void fillPoly(float[] xy, int n) {
        calls++;
        path.reset();
        path.setWindingRule(Path2D.WIND_NON_ZERO);
        path.moveTo(xy[0], xy[1]);
        for (int i = 1; i < n; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
        path.closePath();
        g.fill(path);
    }

    public void fillRings(float[] xy, int[] starts, int rings) {
        calls++;
        path.reset();
        path.setWindingRule(Path2D.WIND_EVEN_ODD);
        for (int r = 0; r < rings; r++) {
            int a = starts[r], b = starts[r + 1];
            if (b - a < 3) continue;
            path.moveTo(xy[a * 2], xy[a * 2 + 1]);
            for (int i = a + 1; i < b; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
            path.closePath();
        }
        g.fill(path);
    }

    public void dots(float[] xy, int n, float d) {
        calls++;
        float r = d / 2;
        for (int i = 0; i < n; i++) {
            oval.setFrame(xy[i * 2] - r, xy[i * 2 + 1] - r, d, d);
            g.fill(oval);
        }
    }

    private Font font(float size, boolean bold) {
        int k = bold ? 1 : 0;
        if (FONTS[k] == null) FONTS[k] = new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, 12);
        return FONTS[k].deriveFont(size);
    }

    public void text(String s, float x, float y, float size, int align, boolean bold) {
        calls++;
        g.setFont(font(size, bold));
        if (align != ALIGN_LEFT) {
            float tw = (float) g.getFontMetrics().getStringBounds(s, g).getWidth();
            x -= align == ALIGN_CENTER ? tw / 2 : tw;
        }
        g.drawString(s, x, y);
    }

    public float textWidth(String s, float size, boolean bold) {
        g.setFont(font(size, bold));
        return (float) g.getFontMetrics().getStringBounds(s, g).getWidth();
    }

    public void image(GImage img, float dx, float dy, float dw, float dh) {
        calls++;
        BufferedImage b = ((Img) img).img;
        AffineTransform at = new AffineTransform();
        at.translate(dx, dy);
        at.scale(dw / b.getWidth(), dh / b.getHeight());
        g.drawImage(b, at, null);
    }

    public void save() {
        stack.push(g.getTransform());
        clips.push(g.getClip() == null ? new Rectangle2D.Float(-1e6f, -1e6f, 2e6f, 2e6f) : g.getClip());
    }

    public void restore() {
        g.setTransform(stack.pop());
        g.setClip(clips.pop());
    }

    public void translate(float x, float y) { g.translate(x, y); }
    public void scale(float s) { g.scale(s, s); }

    public void clip(float x, float y, float ww, float hh) {
        g.clip(new Rectangle2D.Float(x, y, ww, hh));
    }

    /** An off-screen picture on Java2D. */
    public static final class Img implements GImage {
        public final BufferedImage img;

        public Img(int w, int h) {
            img = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB_PRE);
        }

        public int width() { return img.getWidth(); }
        public int height() { return img.getHeight(); }

        public Gfx gfx() {
            return new DesktopGfx(img.createGraphics(), img.getWidth(), img.getHeight());
        }

        public void recycle() {
        }

        public void setPixels(int[] argb, int w, int h) {
            img.setRGB(0, 0, w, h, argb, 0, w);
        }
    }
}
