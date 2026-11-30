package com.instantaxtion.zcs2;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.instantaxtion.zcs2.v2.GImage;
import com.instantaxtion.zcs2.v2.Gfx;

/** Gfx on Android's Canvas (hardware accelerated when it's the view's canvas). Paints are made once and reused. */
final class AndroidGfx implements Gfx {
    private Canvas c;
    private int w, h;
    private final Paint fill = new Paint(), stroke = new Paint(), text = new Paint(), bmp = new Paint(), dots = new Paint();
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private static final Typeface BOLD = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);

    AndroidGfx() {
        fill.setStyle(Paint.Style.FILL);
        fill.setAntiAlias(true);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setAntiAlias(true);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        text.setAntiAlias(true);
        text.setSubpixelText(true);
        bmp.setFilterBitmap(true);
        // round caps make drawPoints draw circles: a whole crowd in one call
        dots.setAntiAlias(true);
        dots.setStrokeCap(Paint.Cap.ROUND);
    }

    AndroidGfx set(Canvas canvas, int width, int height) {
        c = canvas;
        w = width;
        h = height;
        return this;
    }

    public int width() { return w; }
    public int height() { return h; }

    /** The color asked for; each paint's color is set as it's next used. */
    private int col = 0xFF000000, fillCol = 0xFF000000, strokeCol = 0xFF000000, textCol = 0xFF000000, dotsCol = 0xFF000000;
    private float strokeW = -1, textSize = -1, dotsW = -1;
    private boolean textBold, faceSet;
    private int textAlign = -1;

    public void color(int argb) {
        col = argb;
    }

    private Paint fill() {
        if (fillCol != col) fill.setColor(fillCol = col);
        return fill;
    }

    private Paint stroke(float lw) {
        if (strokeCol != col) stroke.setColor(strokeCol = col);
        if (lw != strokeW) stroke.setStrokeWidth(strokeW = lw);
        return stroke;
    }

    private Paint text(float size, int align, boolean bold) {
        if (textCol != col) text.setColor(textCol = col);
        float sz = Math.max(1, Math.round(size * 2) / 2f);
        if (sz != textSize) text.setTextSize(textSize = sz);
        if (bold != textBold || !faceSet) {
            text.setTypeface((textBold = bold) ? BOLD : Typeface.DEFAULT);
            faceSet = true;
        }
        if (align != textAlign)
            text.setTextAlign((textAlign = align) == ALIGN_CENTER ? Paint.Align.CENTER : align == ALIGN_RIGHT ? Paint.Align.RIGHT : Paint.Align.LEFT);
        return text;
    }

    public void fillRect(float x, float y, float ww, float hh) {
        c.drawRect(x, y, x + ww, y + hh, fill());
    }

    public void strokeRect(float x, float y, float ww, float hh, float lw) {
        c.drawRect(x, y, x + ww, y + hh, stroke(lw));
    }

    public void fillRoundRect(float x, float y, float ww, float hh, float r) {
        rect.set(x, y, x + ww, y + hh);
        c.drawRoundRect(rect, r, r, fill());
    }

    public void strokeRoundRect(float x, float y, float ww, float hh, float r, float lw) {
        rect.set(x, y, x + ww, y + hh);
        c.drawRoundRect(rect, r, r, stroke(lw));
    }

    public void line(float x1, float y1, float x2, float y2, float lw) {
        c.drawLine(x1, y1, x2, y2, stroke(lw));
    }

    public void polyline(float[] xy, int n, float lw) {
        if (n < 2) return;
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 1; i < n; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
        c.drawPath(path, stroke(lw));
    }

    public void fillCircle(float cx, float cy, float r) {
        c.drawCircle(cx, cy, r, fill());
    }

    public void strokeCircle(float cx, float cy, float r, float lw) {
        c.drawCircle(cx, cy, r, stroke(lw));
    }

    public void fillPoly(float[] xy, int n) {
        path.reset();
        path.setFillType(Path.FillType.WINDING);
        path.moveTo(xy[0], xy[1]);
        for (int i = 1; i < n; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
        path.close();
        c.drawPath(path, fill());
    }

    public void fillRings(float[] xy, int[] starts, int rings) {
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        for (int r = 0; r < rings; r++) {
            int a = starts[r], b = starts[r + 1];
            if (b - a < 3) continue;
            path.moveTo(xy[a * 2], xy[a * 2 + 1]);
            for (int i = a + 1; i < b; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
            path.close();
        }
        c.drawPath(path, fill());
    }

    public void dots(float[] xy, int n, float diameter) {
        if (dotsCol != col) dots.setColor(dotsCol = col);
        if (diameter != dotsW) dots.setStrokeWidth(dotsW = diameter);
        c.drawPoints(xy, 0, n * 2, dots);
    }

    public void text(String s, float x, float y, float size, int align, boolean bold) {
        c.drawText(s, x, y, text(size, align, bold));
    }

    public float textWidth(String s, float size, boolean bold) {
        float sz = Math.max(1, Math.round(size * 2) / 2f);
        if (sz != textSize) text.setTextSize(textSize = sz);
        if (bold != textBold || !faceSet) {
            text.setTypeface((textBold = bold) ? BOLD : Typeface.DEFAULT);
            faceSet = true;
        }
        return text.measureText(s);
    }

    public void image(GImage img, float dx, float dy, float dw, float dh) {
        Bitmap b = ((AndroidImage) img).bitmap;
        if (b == null || b.isRecycled()) return;
        rect.set(dx, dy, dx + dw, dy + dh);
        c.drawBitmap(b, null, rect, bmp);
    }

    public void save() { c.save(); }
    public void restore() { c.restore(); }
    public void translate(float x, float y) { c.translate(x, y); }
    public void scale(float s) { c.scale(s, s); }

    public void clip(float x, float y, float ww, float hh) {
        c.clipRect(x, y, x + ww, y + hh);
    }
}
