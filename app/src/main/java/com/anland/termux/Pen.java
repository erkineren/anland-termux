package com.anland.termux;

import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;

/** Passes the pen on with its pressure and tilt. Without the plugin in KWin it stays a finger. */
final class Pen {
    /** What programs take for a middle and a right click. */
    private static final int BTN_STYLUS = 0x14b, BTN_STYLUS2 = 0x14c;
    /** Between hovering and touching Android reports that the pen is gone. It is not if it is back this soon. */
    private static final long GONE_AFTER_MS = 80;

    private final DesktopLink link;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable leave = this::leave;
    private boolean near, tip;
    private int buttons;
    private float lastX, lastY;

    Pen(DesktopLink link) {
        this.link = link;
    }

    static boolean isPen(MotionEvent e) {
        int tool = e.getToolType(e.getActionIndex());
        return tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER;
    }

    /** Coordinates are relative to the picture. Returns false if nobody listens. */
    boolean handle(MotionEvent e, float scaleX, float scaleY) {
        if (!link.isConnected()) return false;
        int action = e.getActionMasked();
        handler.removeCallbacks(leave);
        if (action == MotionEvent.ACTION_HOVER_EXIT || action == MotionEvent.ACTION_CANCEL) {
            handler.postDelayed(leave, GONE_AFTER_MS);
            return true;
        }
        for (int i = 0; i < e.getHistorySize(); i++)
            send('M', e.getHistoricalX(i) * scaleX, e.getHistoricalY(i) * scaleY, e.getHistoricalPressure(i),
                    e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i), e.getHistoricalOrientation(i));
        float x = e.getX() * scaleX, y = e.getY() * scaleY, pressure = e.getPressure();
        float tilt = e.getAxisValue(MotionEvent.AXIS_TILT), orientation = e.getOrientation();
        if (!near) {
            near = true;
            send(e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ? 'E' : 'I', x, y, 0, tilt, orientation);
        }
        // Programs take notice of a button with the next movement.
        sendButtons(e.getButtonState());
        if (action == MotionEvent.ACTION_DOWN) {
            tip = true;
            send('D', x, y, pressure, tilt, orientation);
        } else if (action == MotionEvent.ACTION_UP) {
            tip = false;
            send('U', x, y, 0, tilt, orientation);
            handler.postDelayed(leave, GONE_AFTER_MS);
        } else {
            send('M', x, y, tip ? pressure : 0, tilt, orientation);
        }
        return true;
    }

    private void sendButtons(int state) {
        int changed = state ^ buttons;
        buttons = state;
        if ((changed & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) link.penButton(BTN_STYLUS2, (state & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0);
        if ((changed & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) link.penButton(BTN_STYLUS, (state & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0);
    }

    /** Android gives the angle from upright and the direction, the desktop wants one angle for each axis. All in degrees. */
    private void send(char kind, float x, float y, float pressure, float tilt, float orientation) {
        lastX = x;
        lastY = y;
        double lean = Math.tan(Math.min(tilt, 1.5));
        float tiltX = (float) Math.toDegrees(Math.atan(lean * Math.sin(orientation))), tiltY = (float) -Math.toDegrees(Math.atan(lean * Math.cos(orientation)));
        link.pen(kind, x, y, Math.min(pressure, 1), tiltX, tiltY, tip);
    }

    private void leave() {
        if (!near) return;
        near = tip = false;
        sendButtons(0);
        link.pen('O', lastX, lastY, 0, 0, 0, false);
    }
}
