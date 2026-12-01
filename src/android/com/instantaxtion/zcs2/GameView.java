package com.instantaxtion.zcs2;

import android.content.Context;
import android.graphics.Canvas;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import com.instantaxtion.zcs2.v2.Game;

/**
 * The game drawn with Android's Canvas (hardware accelerated by the view system): draws a frame, asks for the next,
 * and passes touches on, all on the UI thread, so the game needs no locks.
 *
 * <p>Frames are paced by the display's vsync (Choreographer) but capped at about 60 a second: on a 120 Hz screen
 * every other vsync is skipped, which halves the battery the game costs there and changes nothing it shows. The
 * screen is kept on only while the game wants it (planning and battles). On a wide window (a tablet in landscape,
 * which Android 16 lets the player choose whatever the app asks) the game is drawn in a centered portrait column, the
 * layout it was made for, with the sides dark.
 */
final class GameView extends View {
    /** The fastest frame rate drawn (0: every vsync). */
    static final int FPS_CAP = 60;
    /** The widest the game is drawn, as a share of the height (a 3:4 column). */
    static final float MAX_ASPECT = 0.75f;
    final Game game;
    private final AndroidGfx gfx = new AndroidGfx();
    private long last, lastVsync;
    private boolean running = true, ticking, screenOn;
    private float offX;

    GameView(Context ctx, Game game) {
        super(ctx);
        this.game = game;
        setFocusable(true);
        setKeepScreenOn(false);
    }

    private final Choreographer.FrameCallback tick = new Choreographer.FrameCallback() {
        public void doFrame(long vsync) {
            ticking = false;
            if (!running) return;
            // skip a vsync that comes sooner than 2/3 of a 60 Hz frame after the last one drawn (120 and 144 Hz screens
            // draw every other vsync; 60 and 90 Hz draw them all)
            if (FPS_CAP > 0 && lastVsync != 0 && vsync - lastVsync < 1_000_000_000L * 2 / (3 * FPS_CAP)) {
                next();
                return;
            }
            lastVsync = vsync;
            invalidate();
        }
    };

    private void next() {
        if (ticking) return;
        ticking = true;
        Choreographer.getInstance().postFrameCallback(tick);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = System.nanoTime();
        float dt = last == 0 ? 1 / 60f : (now - last) / 1e9f;
        last = now;
        int w = getWidth(), h = getHeight();
        int cw = Math.min(w, Math.round(h * MAX_ASPECT));
        offX = (w - cw) / 2f;
        if (offX > 0) {
            canvas.drawColor(0xFF05070A);
            canvas.save();
            canvas.translate(offX, 0);
            canvas.clipRect(0, 0, cw, h);
        }
        game.frame(gfx.set(canvas, cw, h), dt);
        if (offX > 0) canvas.restore();
        boolean on = game.keepScreenOn();
        if (on != screenOn) {
            screenOn = on;
            setKeepScreenOn(on);
        }
        if (running) next();
    }

    void pause() {
        running = false;
        last = 0;
        lastVsync = 0;
    }

    void resume() {
        running = true;
        last = 0;
        lastVsync = 0;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        float ox = offX;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                game.resetTouches();
                game.touch(Game.DOWN, e.getPointerId(idx), e.getX(idx) - ox, e.getY(idx));
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                game.touch(Game.DOWN, e.getPointerId(idx), e.getX(idx) - ox, e.getY(idx));
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) game.touch(Game.MOVE, e.getPointerId(i), e.getX(i) - ox, e.getY(i));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                game.touch(Game.UP, e.getPointerId(idx), e.getX(idx) - ox, e.getY(idx));
                break;
            case MotionEvent.ACTION_CANCEL:
                game.touch(Game.CANCEL, 0, 0, 0);
                break;
            default:
        }
        return true;
    }
}
