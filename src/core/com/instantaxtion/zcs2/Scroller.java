package com.instantaxtion.zcs2;

/**
 * One axis of scrolling, shared by every list, sheet and strip: the content follows the finger 1:1, a release
 * flings it with the velocity of the last few touch samples, the fling slows exponentially and coasts about as
 * far as a native Android list, and past either end it stretches like a rubber band and springs back.
 * <p>
 * Everything that moves on its own is a closed form of the time since it began, advanced by the frame time, so
 * a fling lands in the same place at 30, 60 or 120 frames a second. Nothing here allocates after construction.
 */
public final class Scroller {
    /** Android's fling constants (ViewConfiguration / OverScroller's spline): how far a fling of a speed coasts. */
    private static final float DECEL = (float) (Math.log(0.78) / Math.log(0.9)), FRICTION = 0.015f, INFLEXION = 0.35f;
    /** The spring that brings an overscroll back: critically damped, this stiff (1/s). */
    private static final float SPRING = 16f;
    private static final int IDLE = 0, DRAG = 1, FLING = 2, SPRINGING = 3;
    private static final int SAMPLES = 20;

    /** The offset of the content (0 at the start, max at the end; outside that only while stretched). */
    public float pos;
    /** How far the content can scroll. */
    public float max;
    private float d = 2; // pixels per dp
    private int state;

    // the fling: pos = f0 + v0/k (1 - e^-kt), and a spring at a bound: pos = b + (x0 + (s0 + w x0) t) e^-wt
    private float f0, v0, k, tFling, b, x0, s0, tSpring, tHit = -1;

    // the last touch samples: finger position along this axis and when (seconds)
    private final double[] st = new double[SAMPLES];
    private final float[] sp = new float[SAMPLES];
    private int sn, si;
    private float finger;

    public void density(float d) {
        this.d = d;
    }

    /** Sets how far the content can scroll (each frame, from the layout); a shorter list brings the offset back. */
    public void setMax(float m) {
        max = Math.max(0, m);
        if (state == IDLE && (pos > max || pos < 0)) springFrom(0);
    }

    /** Jumps to an offset (a new screen, a reveal), stopping any motion. */
    public void set(float p) {
        pos = Math.max(0, Math.min(max, p));
        state = IDLE;
    }

    public boolean dragging() {
        return state == DRAG;
    }

    /** Is the content still moving on its own (a fling or a spring)? */
    public boolean moving() {
        return state == FLING || state == SPRINGING;
    }

    /** A finger went down: a fling stops where it is. Returns true if it stopped one (that touch is not a tap). */
    public boolean down(float fingerPos, double t) {
        boolean was = state == FLING || state == SPRINGING && Math.abs(s0) > 50 * d;
        if (state == FLING) state = IDLE;
        finger = fingerPos;
        sn = 0;
        si = 0;
        sample(fingerPos, t);
        return was;
    }

    /** The finger crossed the slop and now drags the content (from this position on, 1:1). */
    public void beginDrag(float fingerPos, double t) {
        state = DRAG;
        finger = fingerPos;
        sn = 0;
        si = 0;
        sample(fingerPos, t);
    }

    /** The finger moved while dragging: the content follows it, stretching past an end. */
    public void drag(float fingerPos, double t) {
        if (state != DRAG) return;
        float delta = fingerPos - finger;
        finger = fingerPos;
        sample(fingerPos, t);
        float p = pos - delta;
        if (p < 0 || p > max) {
            // past an end: each pixel of finger moves the content less the further it's stretched
            float over = pos < 0 ? -pos : pos > max ? pos - max : 0, lim = 140 * d;
            float f = 0.5f * Math.max(0.05f, 1 - over / lim);
            if (pos >= 0 && pos <= max) {
                // the part of the move that is still inside goes 1:1
                float edge = p < 0 ? 0 : max;
                p = edge + (p - edge) * f;
            } else p = pos - delta * f;
        }
        pos = p;
    }

    /** The finger lifted: fling with its velocity, or spring back if stretched. */
    public void up(double t) {
        if (state != DRAG) return;
        float v = -velocity(t);
        if (pos < 0 || pos > max) springFrom(v * 0.5f);
        else if (Math.abs(v) > 50 * d) fling(v);
        else state = IDLE;
    }

    /** Stops wherever it is (a cancel), springing back if stretched. */
    public void cancel() {
        if (pos < 0 || pos > max) springFrom(0);
        else state = IDLE;
    }

    /** Starts a fling at this content velocity (px/s). */
    public void fling(float v) {
        float dist = flingDistance(Math.abs(v));
        if (dist < 1) {
            state = IDLE;
            return;
        }
        state = FLING;
        f0 = pos;
        v0 = v;
        k = Math.abs(v) / dist;
        tFling = 0;
        // where it reaches an end, if it does: then it springs from there with the speed it had
        float target = f0 + Math.signum(v) * dist;
        tHit = -1;
        if (target < 0 || target > max) {
            float bound = target < 0 ? 0 : max;
            float frac = (bound - f0) * k / v0;
            if (frac >= 0 && frac < 1) tHit = (float) (-Math.log(1 - frac) / k);
            else tHit = 0;
        }
    }

    /** How far Android's OverScroller coasts a fling of this speed (px/s). */
    float flingDistance(float v) {
        float coeff = 9.80665f * 39.37f * 160 * d * 0.84f * FRICTION;
        double l = Math.log(INFLEXION * v / coeff);
        return (float) (coeff * Math.exp(DECEL / (DECEL - 1) * l));
    }

    /** Advances a fling or a spring by the frame time. */
    public void update(float dt) {
        if (state == FLING) {
            tFling += dt;
            if (tHit >= 0 && tFling >= tHit) {
                b = v0 < 0 ? 0 : max;
                float vHit = (float) (v0 * Math.exp(-k * tHit));
                // a fast fling into an end overshoots only so far
                float cap = 60 * d * SPRING * (float) Math.E;
                vHit = Math.max(-cap, Math.min(cap, vHit));
                x0 = 0;
                s0 = vHit;
                tSpring = tFling - tHit;
                state = SPRINGING;
                springPos();
                return;
            }
            float e = (float) Math.exp(-k * tFling);
            pos = f0 + v0 / k * (1 - e);
            if (Math.abs(v0 * e) < 8 * d) state = IDLE;
            return;
        }
        if (state == SPRINGING) {
            tSpring += dt;
            springPos();
        }
    }

    private void springPos() {
        float e = (float) Math.exp(-SPRING * tSpring);
        float x = (x0 + (s0 + SPRING * x0) * tSpring) * e;
        pos = b + x;
        float vel = (s0 - SPRING * (s0 + SPRING * x0) * tSpring) * e;
        if (Math.abs(x) < 0.5f && Math.abs(vel) < 20 * d) {
            pos = b;
            state = IDLE;
        }
    }

    private void springFrom(float v) {
        b = pos < 0 ? 0 : max;
        x0 = pos - b;
        s0 = v;
        tSpring = 0;
        state = SPRINGING;
        if (x0 == 0 && Math.abs(v) < 1) {
            pos = b;
            state = IDLE;
        }
    }

    private void sample(float p, double t) {
        st[si] = t;
        sp[si] = p;
        si = (si + 1) % SAMPLES;
        if (sn < SAMPLES) sn++;
    }

    /** The finger's velocity (px/s) by a least-squares line through the samples of the last 100 ms. */
    float velocity(double now) {
        if (sn < 2) return 0;
        int last = (si - 1 + SAMPLES) % SAMPLES;
        // the finger stopped before it lifted: no fling
        if (now - st[last] > 0.06) return 0;
        double tLast = st[last];
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = 0;
        for (int j = 0; j < sn; j++) {
            int i = (last - j + SAMPLES) % SAMPLES;
            double age = tLast - st[i];
            if (age > 0.1) break;
            double x = -age, y = sp[i];
            sx += x;
            sy += y;
            sxx += x * x;
            sxy += x * y;
            n++;
        }
        if (n < 2) return 0;
        double den = n * sxx - sx * sx;
        if (den < 1e-9) return 0;
        float v = (float) ((n * sxy - sx * sy) / den);
        float vmax = 8000 * d;
        return Math.max(-vmax, Math.min(vmax, v));
    }
}
