package com.anland.termux;

import android.view.Choreographer;
import android.view.MotionEvent;

/**
 * Keeps a two-finger scroll going with the speed the fingers left at.
 * The producer forwards these as a "continuous" axis without a stop event, so clients do not add
 * kinetic scrolling of their own on top.
 */
final class ScrollMomentum implements Choreographer.FrameCallback {
    interface Sink {
        void scrollBy(float distanceX, float distanceY);
    }

    /** Seconds until the speed has fallen to 37 %. 0.5 equals UIScrollView's normal deceleration rate. */
    private static final float TIME_CONSTANT = 0.5f;
    private static final float STOP_SPEED = 40f;
    private static final float MAX_SPEED = 32000f;
    /** A new flick this soon after the previous one was caught adds to its speed. */
    private static final long STACKING_WINDOW_NANOS = 450_000_000L;
    private static final float STACKING_GAIN = 0.85f;
    /** Below this ratio the smaller axis is finger drift, not intent. */
    private static final float AXIS_LOCK_RATIO = 0.5f;
    /** The system reports a tap only after the fingers left the pad, at most this much later. */
    private static final long TAP_GUARD_MS = 600;

    private final Sink sink;
    private long tapGuardUntil;
    private boolean swallowingTap;
    private float speedX, speedY;
    private float caughtX, caughtY;
    private long caughtAt;
    private long lastFrame;
    private boolean running;

    ScrollMomentum(Sink sink) {
        this.sink = sink;
    }

    void fling(float velocityX, float velocityY) {
        if (Math.abs(velocityX) < Math.abs(velocityY) * AXIS_LOCK_RATIO) velocityX = 0;
        else if (Math.abs(velocityY) < Math.abs(velocityX) * AXIS_LOCK_RATIO) velocityY = 0;

        if (System.nanoTime() - caughtAt < STACKING_WINDOW_NANOS) {
            if (velocityX * caughtX > 0) velocityX += caughtX * STACKING_GAIN;
            if (velocityY * caughtY > 0) velocityY += caughtY * STACKING_GAIN;
        }
        caughtX = caughtY = 0;
        speedX = clamp(velocityX);
        speedY = clamp(velocityY);
        lastFrame = System.nanoTime();
        if (!running) {
            running = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    /**
     * The touch that stops the momentum must not click as well. Some firmware sends that click as a
     * plain mouse event, so this has to see every pointer event, not only the classified ones.
     */
    boolean swallowsTap(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_BUTTON_PRESS) {
            if (stop())
                tapGuardUntil = e.getEventTime() + TAP_GUARD_MS;
            if (e.getClassification() == MotionEvent.CLASSIFICATION_NONE && e.getEventTime() < tapGuardUntil)
                swallowingTap = true;
        }
        if (!swallowingTap)
            return false;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            swallowingTap = false;
            tapGuardUntil = 0;
        }
        return true;
    }

    /** The touch turned into a new scroll, a later tap is meant as a click. */
    void forgetTapGuard() {
        tapGuardUntil = 0;
    }

    /** A finger touched the pad again. Returns whether there was anything to stop. */
    boolean stop() {
        if (!running) return false;
        caughtX = speedX;
        caughtY = speedY;
        caughtAt = System.nanoTime();
        halt();
        return true;
    }

    private void halt() {
        running = false;
        speedX = speedY = 0;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!running) return;
        float elapsed = Math.min(Math.max(frameTimeNanos - lastFrame, 0) / 1e9f, 0.05f);
        lastFrame = frameTimeNanos;
        float decay = (float) Math.exp(-elapsed / TIME_CONSTANT);
        float travel = TIME_CONSTANT * (1 - decay);
        if (travel > 0) sink.scrollBy(speedX * travel, speedY * travel);
        speedX *= decay;
        speedY *= decay;
        if (Math.hypot(speedX, speedY) < STOP_SPEED) halt();
        else Choreographer.getInstance().postFrameCallback(this);
    }

    private static float clamp(float speed) {
        return Math.max(-MAX_SPEED, Math.min(MAX_SPEED, speed));
    }
}
