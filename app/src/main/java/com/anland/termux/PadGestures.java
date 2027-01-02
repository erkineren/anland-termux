package com.anland.termux;

import android.view.MotionEvent;
import android.view.VelocityTracker;

/**
 * Turns the touchpad gestures Android recognises into desktop input: two-finger scrolling with
 * momentum, a quick horizontal two-finger swipe for back and forward, pinch, and three- or
 * four-finger swipes.
 */
final class PadGestures {
    interface Host {
        void scroll(int axis, float value);
        void historyKey(boolean back);
        void leaveDesktop();
    }

    /** MotionEvent.AXIS_GESTURE_SWIPE_FINGER_COUNT, hidden in the SDK. */
    private static final int AXIS_SWIPE_FINGER_COUNT = 53;

    static final int TWO_FINGER_SWIPE = 3;
    static final int MULTI_FINGER_SWIPE = 4;
    static final int PINCH = 5;

    /** A short, fast and clearly horizontal swipe means back or forward, anything slower is panning. */
    private static final float HISTORY_MIN_SPEED_DP = 700f, HISTORY_MIN_DISTANCE_DP = 45f, HISTORY_STRAIGHTNESS = 3f;
    private static final long HISTORY_MAX_MS = 450;
    /** Pulling four fingers down this far returns to Android. */
    private static final float LEAVE_DISTANCE_DP = 90f;

    private final Host host;
    private final DesktopLink link;
    private final float density;
    private final TouchpadScroll scroll;
    private VelocityTracker velocity;
    private int kind;
    private int fingers;
    private float lastX, lastY, travelX, travelY;
    private float scale;

    PadGestures(Host host, DesktopLink link, float density) {
        this.host = host;
        this.link = link;
        this.density = density;
        this.scroll = new TouchpadScroll(this::scrollBy);
    }

    /** Handles the event and returns true if it is part of a touchpad gesture. */
    boolean handle(MotionEvent e) {
        if (scroll.swallowsTap(e))
            return true;
        int classification = e.getClassification();
        if (classification != TWO_FINGER_SWIPE && classification != MULTI_FINGER_SWIPE && classification != PINCH)
            return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                begin(e, classification);
                break;
            case MotionEvent.ACTION_MOVE:
                if (kind == classification) move(e);
                break;
            case MotionEvent.ACTION_UP:
                if (kind == classification) end(e);
                break;
            case MotionEvent.ACTION_CANCEL:
                cancel();
                break;
        }
        return true;
    }

    private void begin(MotionEvent e, int classification) {
        cancel();
        kind = classification;
        lastX = e.getX();
        lastY = e.getY();
        travelX = travelY = 0;
        velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
        if (kind == TWO_FINGER_SWIPE) {
            scroll.begin(e.getEventTimeNanos());
        } else if (kind == MULTI_FINGER_SWIPE) {
            fingers = Math.round(e.getAxisValue(AXIS_SWIPE_FINGER_COUNT));
            link.swipeBegin();
        } else if (kind == PINCH) {
            scale = 1;
            link.pinchBegin();
        }
    }

    private void move(MotionEvent e) {
        velocity.addMovement(e);
        float dx = e.getX() - lastX, dy = e.getY() - lastY;
        lastX = e.getX();
        lastY = e.getY();
        travelX += dx;
        travelY += dy;
        if (kind == TWO_FINGER_SWIPE) {
            scroll.forgetTapGuard();
            scroll.move(-dx, -dy, e.getEventTimeNanos());
        } else if (kind == MULTI_FINGER_SWIPE) {
            if (!leavingDesktop()) link.swipeUpdate(dx, dy);
        } else {
            for (int i = 0; i < e.getHistorySize(); i++)
                grow(e.getHistoricalAxisValue(MotionEvent.AXIS_GESTURE_PINCH_SCALE_FACTOR, i));
            grow(e.getAxisValue(MotionEvent.AXIS_GESTURE_PINCH_SCALE_FACTOR));
            link.pinchUpdate(scale);
        }
    }

    private void end(MotionEvent e) {
        velocity.addMovement(e);
        velocity.computeCurrentVelocity(1000);
        float speedX = velocity.getXVelocity(), speedY = velocity.getYVelocity();
        if (kind == TWO_FINGER_SWIPE) {
            boolean history = Math.abs(speedX) > HISTORY_MIN_SPEED_DP * density
                    && Math.abs(travelX) > HISTORY_MIN_DISTANCE_DP * density
                    && Math.abs(travelX) > Math.abs(travelY) * HISTORY_STRAIGHTNESS
                    && e.getEventTime() - e.getDownTime() < HISTORY_MAX_MS;
            if (history) {
                scroll.cancel();
                host.historyKey(speedX > 0);
            } else {
                scroll.end(e.getEventTimeNanos());
            }
        } else if (kind == MULTI_FINGER_SWIPE) {
            if (leavingDesktop()) {
                link.swipeCancel();
                if (travelY > LEAVE_DISTANCE_DP * density) host.leaveDesktop();
            } else {
                link.swipeEnd(speedX, speedY);
            }
        } else {
            link.pinchEnd();
        }
        finish();
    }

    private void cancel() {
        if (kind == TWO_FINGER_SWIPE) scroll.cancel();
        else if (kind == MULTI_FINGER_SWIPE) link.swipeCancel();
        else if (kind == PINCH) link.pinchEnd();
        finish();
    }

    private void finish() {
        kind = 0;
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    private boolean leavingDesktop() {
        return fingers == 4 && travelY > 0 && travelY > Math.abs(travelX);
    }

    /** Each event carries the change since the previous one; zero means the axis was not reported. */
    private void grow(float factor) {
        if (factor > 0) scale *= factor;
    }

    private void scrollBy(float distanceX, float distanceY) {
        if (distanceY != 0) host.scroll(0, distanceY);
        if (distanceX != 0) host.scroll(1, distanceX);
    }
}
