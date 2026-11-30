package com.instantaxtion.zcs2.v2;

/**
 * Everything the game draws goes through this: Android's Canvas on a phone, Java2D on a desktop (tests, screenshots
 * and the desktop window). Colors are ARGB ints; coordinates are pixels after the current transform.
 */
public interface Gfx {
    int ALIGN_LEFT = 0, ALIGN_CENTER = 1, ALIGN_RIGHT = 2;

    int width();

    int height();

    void color(int argb);

    void fillRect(float x, float y, float w, float h);

    void strokeRect(float x, float y, float w, float h, float lineWidth);

    void fillRoundRect(float x, float y, float w, float h, float radius);

    void strokeRoundRect(float x, float y, float w, float h, float radius, float lineWidth);

    void line(float x1, float y1, float x2, float y2, float lineWidth);

    /** An open polyline of n points (x0, y0, x1, y1, ...), round caps and joins. */
    void polyline(float[] xy, int n, float lineWidth);

    void fillCircle(float cx, float cy, float r);

    void strokeCircle(float cx, float cy, float r, float lineWidth);

    /** A filled polygon of n points (x0, y0, x1, y1, ...). */
    void fillPoly(float[] xy, int n);

    /**
     * Several rings filled together, even-odd (a lake with islands in it): ring k is the points from starts[k] to
     * starts[k + 1] (point indices; starts has rings + 1 entries).
     */
    void fillRings(float[] xy, int[] starts, int rings);

    /** n round dots of the given diameter, centered on each point: the cheapest way to draw a crowd. */
    void dots(float[] xy, int n, float diameter);

    void text(String s, float x, float y, float size, int align, boolean bold);

    float textWidth(String s, float size, boolean bold);

    /** The whole picture drawn into (dx, dy, dw, dh), smoothed. */
    void image(GImage img, float dx, float dy, float dw, float dh);

    void save();

    void restore();

    void translate(float x, float y);

    void scale(float s);

    void clip(float x, float y, float w, float h);
}
