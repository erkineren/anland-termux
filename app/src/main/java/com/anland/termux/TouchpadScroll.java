package com.anland.termux;

import android.view.Choreographer;
import android.view.MotionEvent;

/**
 * Two-finger scrolling with momentum. Movements are collected and sent once per frame of the display, because
 * the touchpad reports at another rate and the page would move in uneven steps. The producer forwards them as
 * a "continuous" axis without a stop event, so programs do not add kinetic scrolling of their own.
 */
final class TouchpadScroll implements Choreographer.FrameCallback {
    interface Sink {
        /** Logical pixels. */
        void scrollBy(float distanceX, float distanceY);
    }

    /** The page follows the fingers with this delay, which hides the uneven timing of the events. */
    private static final float FOLLOW_SECONDS = 0.010f;
    private static final float NOTHING_LEFT = 0.05f;
    /** Fingers that rested this long before they left the pad do not start a momentum. */
    private static final long REST_NANOS = 45_000_000L;
    private static final float MAX_SPEED = 70f;
    /** A new flick this soon after the previous one was caught adds to its speed. */
    private static final long STACKING_WINDOW_NANOS = 450_000_000L;
    private static final float STACKING_GAIN = 0.6f;
    /** Below this ratio the smaller axis is finger drift, not intent. */
    private static final float AXIS_LOCK_RATIO = 0.5f;
    /** The system reports a tap only after the fingers left the pad, at most this much later. */
    private static final long TAP_GUARD_MS = 600;
    /** Slower than this, in logical pixels per second, the page looks still and a tap is meant as a click. */
    private static final float VISIBLE_SPEED = 80f;
    /** Lifting two fingers can nudge the pointer. This much, in display pixels, is a deliberate move. */
    private static final float POINTER_SLOP = 12f;

    /** One direction. The speed of the fingers is an average, as single events are too noisy. */
    private static final class Axis {
        private static final float AVERAGE_SECONDS = 0.035f;
        private float androidSpeed;
        float fingerSpeed, pending, coasting, caught;

        void move(float pixels, float seconds) {
            float now = pixels / seconds;
            // A turn of the fingers counts at once.
            float weight = now * fingerSpeed < 0 ? 1 : 1 - (float) Math.exp(-seconds / AVERAGE_SECONDS);
            androidSpeed += (now - androidSpeed) * weight;
            fingerSpeed = ScrollCurve.fingerSpeed(androidSpeed);
            if (androidSpeed != 0) pending += pixels * ScrollCurve.pageSpeed(fingerSpeed) / androidSpeed;
        }

        void begin() {
            androidSpeed = fingerSpeed = 0;
        }

        void coast(float seconds) {
            if (coasting == 0) return;
            pending += ScrollCurve.pageSpeed(coasting) * seconds;
            coasting = ScrollCurve.decay(coasting, seconds);
            if (Math.abs(coasting) < ScrollCurve.STOP_SPEED) coasting = 0;
        }

        float take(float share) {
            float distance = Math.abs(pending) < NOTHING_LEFT ? pending : pending * share;
            pending -= distance;
            return distance;
        }
    }

    private final Sink sink;
    private final Axis x = new Axis(), y = new Axis();
    private long lastMove, lastFrame, caughtAt;
    private boolean touching, running;
    private long tapGuardUntil;
    private boolean swallowingTap;
    /** Where the pointer was when the page was left moving by itself. */
    private float restX = Float.NaN, restY;

    TouchpadScroll(Sink sink) {
        this.sink = sink;
    }

    void begin(long timeNanos) {
        ScrollCurve.reloadSettings();
        touching = true;
        x.begin();
        y.begin();
        lastMove = timeNanos;
    }

    /** Movement of the page, in the pixels Android reports. */
    void move(float pixelsX, float pixelsY, long timeNanos) {
        float seconds = Math.min(Math.max(timeNanos - lastMove, 1_000_000L), 50_000_000L) / 1e9f;
        lastMove = timeNanos;
        x.move(pixelsX, seconds);
        y.move(pixelsY, seconds);
        run();
    }

    void end(long timeNanos) {
        touching = false;
        boolean rested = timeNanos - lastMove > REST_NANOS;
        float speedX = rested ? 0 : x.fingerSpeed, speedY = rested ? 0 : y.fingerSpeed;
        if (Math.abs(speedX) < Math.abs(speedY) * AXIS_LOCK_RATIO) speedX = 0;
        else if (Math.abs(speedY) < Math.abs(speedX) * AXIS_LOCK_RATIO) speedY = 0;
        if (System.nanoTime() - caughtAt < STACKING_WINDOW_NANOS) {
            if (speedX * x.caught > 0) speedX += x.caught * STACKING_GAIN;
            if (speedY * y.caught > 0) speedY += y.caught * STACKING_GAIN;
        }
        x.caught = y.caught = 0;
        x.coasting = clamp(speedX);
        y.coasting = clamp(speedY);
        restX = Float.NaN;
        run();
    }

    void cancel() {
        touching = false;
    }

    /**
     * The touch that stops the momentum must not click as well. Some firmware sends that click as a
     * plain mouse event, so this has to see every pointer event, not only the classified ones.
     */
    boolean swallowsTap(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_MOVE) pointerMoved(e.getX(), e.getY());
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_BUTTON_PRESS) {
            if (stopCoasting())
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

    /** A moving pointer means a finger is back on the pad: the page stops, and the next click counts. */
    private void pointerMoved(float pointerX, float pointerY) {
        if (x.coasting == 0 && y.coasting == 0) return;
        if (Float.isNaN(restX)) {
            restX = pointerX;
            restY = pointerY;
        } else if (Math.hypot(pointerX - restX, pointerY - restY) > POINTER_SLOP) {
            x.coasting = y.coasting = 0;
        }
    }

    /** A finger touched the pad again. Returns whether the page was still visibly moving by itself. */
    private boolean stopCoasting() {
        boolean visible = Math.hypot(ScrollCurve.pageSpeed(x.coasting), ScrollCurve.pageSpeed(y.coasting)) > VISIBLE_SPEED;
        if (x.coasting != 0 || y.coasting != 0) {
            x.caught = x.coasting;
            y.caught = y.coasting;
            caughtAt = System.nanoTime();
            x.coasting = y.coasting = x.pending = y.pending = 0;
        }
        return visible;
    }

    private void run() {
        if (running) return;
        running = true;
        lastFrame = System.nanoTime();
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        float seconds = Math.min(Math.max(frameTimeNanos - lastFrame, 0) / 1e9f, 0.05f);
        lastFrame = Math.max(frameTimeNanos, lastFrame);
        if (seconds > 0) {
            x.coast(seconds);
            y.coast(seconds);
            float share = 1 - (float) Math.exp(-seconds / FOLLOW_SECONDS);
            float distanceX = x.take(share), distanceY = y.take(share);
            if (distanceX != 0 || distanceY != 0) sink.scrollBy(distanceX, distanceY);
        }
        running = touching || x.coasting != 0 || y.coasting != 0 || x.pending != 0 || y.pending != 0;
        if (running) Choreographer.getInstance().postFrameCallback(this);
    }

    private static float clamp(float speed) {
        return Math.max(-MAX_SPEED, Math.min(MAX_SPEED, speed));
    }
}
