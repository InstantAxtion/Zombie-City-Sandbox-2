package com.instantaxtion.zcs2;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Gfx on Android's Canvas (hardware accelerated when it's the view's canvas). */
final class AndroidGfx implements Gfx {
    private Canvas c;
    private int w, h;
    private final Paint fill = new Paint(), stroke = new Paint(), text = new Paint(), bmp = new Paint(), pts = new Paint();
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private static final Typeface BOLD = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);

    AndroidGfx() {
        fill.setStyle(Paint.Style.FILL);
        fill.setAntiAlias(true);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setAntiAlias(true);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setAntiAlias(true);
        text.setSubpixelText(true);
        bmp.setFilterBitmap(true);
        pts.setStrokeCap(Paint.Cap.SQUARE);
    }

    AndroidGfx set(Canvas canvas, int width, int height) {
        c = canvas;
        w = width;
        h = height;
        return this;
    }

    public int width() { return w; }
    public int height() { return h; }

    /**
     * The colour asked for, and the one each paint has: a paint's colour is set as it's next used (a frame asks for a
     * colour thousands of times, most of them for one kind of shape, so setting all four paints each time is waste).
     */
    private int col = 0xFF000000, fillCol = 0xFF000000, strokeCol = 0xFF000000, textCol = 0xFF000000, ptsCol = 0xFF000000;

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

    private float strokeW = 0, textSize = -1;
    private boolean textBold, faceSet;
    private int textAlign = -1;

    private Paint text(float size, int align, boolean bold) {
        if (textCol != col) text.setColor(textCol = col);
        float sz = round(size);
        if (sz != textSize) text.setTextSize(textSize = sz);
        if (bold != textBold || !faceSet) {
            text.setTypeface((textBold = bold) ? BOLD : Typeface.DEFAULT);
            faceSet = true;
        }
        if (align != textAlign) text.setTextAlign((textAlign = align) == ALIGN_CENTER ? Paint.Align.CENTER : align == ALIGN_RIGHT ? Paint.Align.RIGHT : Paint.Align.LEFT);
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

    public void line(float x1, float y1, float x2, float y2, float lw) {
        c.drawLine(x1, y1, x2, y2, stroke(lw));
    }

    public void lines(float[] xy, int n, float lw) {
        c.drawLines(xy, 0, n * 4, stroke(lw));
    }

    public void fillCircle(float cx, float cy, float r) {
        c.drawCircle(cx, cy, r, fill());
    }

    public void strokeCircle(float cx, float cy, float r, float lw) {
        c.drawCircle(cx, cy, r, stroke(lw));
    }

    public void fillPoly(float[] xy, int n) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 1; i < n; i++) path.lineTo(xy[i * 2], xy[i * 2 + 1]);
        path.close();
        c.drawPath(path, fill());
    }

    private float ptsW = 0;

    public void points(float[] xy, int n, float size) {
        if (ptsCol != col) pts.setColor(ptsCol = col);
        if (size != ptsW) pts.setStrokeWidth(ptsW = size);
        c.drawPoints(xy, 0, n * 2, pts);
    }

    /** Sizes rounded to half pixels: every distinct size is another set of glyphs in the hardware cache. */
    private static float round(float size) {
        return Math.max(1, Math.round(size * 2) / 2f);
    }

    public void text(String s, float x, float y, float size, int align, boolean bold) {
        c.drawText(s, x, y, text(size, align, bold));
    }

    public void textHalo(String s, float x, float y, float size, int align, boolean bold, int halo, float hw) {
        text(size, align, bold);
        text.setStyle(Paint.Style.STROKE);
        text.setStrokeJoin(Paint.Join.ROUND);
        text.setStrokeWidth(hw * 2);
        text.setColor(halo);
        c.drawText(s, x, y, text);
        text.setStyle(Paint.Style.FILL);
        text.setColor(textCol = col);
        c.drawText(s, x, y, text);
    }

    public float textWidth(String s, float size, boolean bold) {
        float sz = round(size);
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

    private final android.graphics.Rect src = new android.graphics.Rect();

    public void imageRegion(GImage img, int sx, int sy, int sw, int sh, float dx, float dy, float dw, float dh) {
        Bitmap b = ((AndroidImage) img).bitmap;
        if (b == null || b.isRecycled()) return;
        src.set(sx, sy, sx + sw, sy + sh);
        rect.set(dx, dy, dx + dw, dy + dh);
        c.drawBitmap(b, src, rect, bmp);
    }

    public void image(GImage img, float dx, float dy, float dw, float dh, float alpha) {
        if (alpha <= 0) return;
        bmp.setAlpha(Math.min(255, (int) (alpha * 255)));
        image(img, dx, dy, dw, dh);
        bmp.setAlpha(255);
    }

    public void save() { c.save(); }
    public void restore() { c.restore(); }
    public void translate(float x, float y) { c.translate(x, y); }
    public void scale(float s) { c.scale(s, s); }
    public void rotate(float r) { c.rotate((float) Math.toDegrees(r)); }

    public void clip(float x, float y, float ww, float hh) {
        c.clipRect(x, y, x + ww, y + hh);
    }
}
