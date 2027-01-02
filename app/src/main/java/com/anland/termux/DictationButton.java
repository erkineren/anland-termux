package com.anland.termux;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;

/**
 * A microphone at the edge of the screen, for the dictation program of the desktop while there is no keyboard with a key
 * for it. A tap starts listening and another one ends it, a finger that stays listens as long as it stays. It can be
 * dragged to another place and keeps clear of Android's keyboard.
 */
final class DictationButton extends View {
    interface Host {
        void toggleDictation();
        void startDictation();
        void stopDictation();
    }

    private static final String KEY_LEFT = "dictation_button_left", KEY_HEIGHT = "dictation_button_height";
    private static final int SIZE_DP = 64, CIRCLE_DP = 48, MARGIN_DP = 6;
    private static final int HOLD_MS = 250, FADE_AFTER_MS = 2500, FRAME_MS = 33, BREATH_MS = 1600;
    private static final float IDLE_ALPHA = 0.55f;
    private static final int DARK = 0xE6202024, RED = 0xFFFF3B30, EDGE = 0x40FFFFFF;
    private static final TimeInterpolator SETTLE = new PathInterpolator(0.2f, 0.9f, 0.3f, 1f);

    private enum Touch { NONE, PRESSED, HELD, DRAGGED }

    private final Host host;
    private final SharedPreferences preferences;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path microphone = new Path(), stand = new Path();
    private final float density;
    private final int slop;
    private boolean listening;
    private boolean left;
    /** Where its middle is, as a share of the height. */
    private float height;
    private int roomWidth, roomHeight, covered;
    private Touch touch = Touch.NONE;
    private float downX, downY, fromX, fromY;

    private final Runnable hold = this::holds;
    private final Runnable fade = () -> animate().alpha(IDLE_ALPHA).setDuration(400);

    DictationButton(Context context, SharedPreferences preferences, Host host) {
        super(context);
        this.host = host;
        this.preferences = preferences;
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        left = preferences.getBoolean(KEY_LEFT, false);
        height = preferences.getFloat(KEY_HEIGHT, 0.62f);
        setContentDescription("Dictate");
        setVisibility(GONE);
        setAlpha(IDLE_ALPHA);
        // On a field of 24 by 24, like every icon.
        microphone.addRoundRect(new RectF(9, 2.5f, 15, 14), 3, 3, Path.Direction.CW);
        stand.addArc(new RectF(5.5f, 4.5f, 18.5f, 17.5f), 0, 180);
        stand.moveTo(12, 17.5f);
        stand.lineTo(12, 21);
    }

    int size() {
        return Math.round(SIZE_DP * density);
    }

    void setListening(boolean listening) {
        if (this.listening == listening) return;
        this.listening = listening;
        wake();
        invalidate();
    }

    /** The place it has, and how much of it Android's keyboard takes at the bottom. */
    void setRoom(int width, int height, int covered) {
        if (roomWidth == width && roomHeight == height && this.covered == covered) return;
        roomWidth = width;
        roomHeight = height;
        this.covered = covered;
        if (touch != Touch.DRAGGED) settle(getVisibility() == VISIBLE);
    }

    private void settle(boolean smoothly) {
        float margin = MARGIN_DP * density, size = size();
        float x = left ? margin : roomWidth - size - margin;
        float y = Math.max(margin, Math.min(height * roomHeight - size / 2, roomHeight - covered - size - margin));
        animate().cancel();
        if (smoothly) {
            animate().translationX(x).translationY(y).setInterpolator(SETTLE).setDuration(300);
        } else {
            setTranslationX(x);
            setTranslationY(y);
        }
    }

    /** Clearly visible while it is used, and out of the way a moment later. */
    private void wake() {
        removeCallbacks(fade);
        animate().alpha(1).setDuration(120);
        if (!listening && touch == Touch.NONE) postDelayed(fade, FADE_AFTER_MS);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touch = Touch.PRESSED;
                downX = event.getRawX();
                downY = event.getRawY();
                fromX = getTranslationX();
                fromY = getTranslationY();
                postDelayed(hold, HOLD_MS);
                wake();
                return true;
            case MotionEvent.ACTION_MOVE:
                float x = event.getRawX() - downX, y = event.getRawY() - downY;
                if (touch == Touch.PRESSED && Math.hypot(x, y) > slop) {
                    touch = Touch.DRAGGED;
                    removeCallbacks(hold);
                    animate().cancel();
                    setAlpha(1);
                }
                if (touch == Touch.DRAGGED) {
                    setTranslationX(fromX + x);
                    setTranslationY(fromY + y);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                endTouch(event.getActionMasked() == MotionEvent.ACTION_UP);
                return true;
            default:
                return true;
        }
    }

    private void holds() {
        touch = Touch.HELD;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        host.startDictation();
    }

    private void endTouch(boolean lifted) {
        removeCallbacks(hold);
        Touch ended = touch;
        touch = Touch.NONE;
        if (ended == Touch.PRESSED && lifted) {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.toggleDictation();
        } else if (ended == Touch.HELD) {
            host.stopDictation();
        } else if (ended == Touch.DRAGGED) {
            left = getTranslationX() + size() / 2f < roomWidth / 2f;
            height = Math.max(0, Math.min(1, (getTranslationY() + size() / 2f) / roomHeight));
            preferences.edit().putBoolean(KEY_LEFT, left).putFloat(KEY_HEIGHT, height).apply();
            settle(true);
        }
        wake();
    }

    @Override
    protected void onDetachedFromWindow() {
        // Nobody would end it.
        if (touch == Touch.HELD) host.stopDictation();
        touch = Touch.NONE;
        removeCallbacks(hold);
        removeCallbacks(fade);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility != VISIBLE && touch != Touch.NONE) endTouch(false);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float middle = getWidth() / 2f, radius = CIRCLE_DP / 2f * density;
        if (listening) {
            float breath = (1 - (float) Math.cos(SystemClock.uptimeMillis() % BREATH_MS * 2 * Math.PI / BREATH_MS)) / 2;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(RED);
            paint.setAlpha(90);
            canvas.drawCircle(middle, middle, radius + (middle - radius) * breath, paint);
            postInvalidateDelayed(FRAME_MS);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(listening ? RED : DARK);
        canvas.drawCircle(middle, middle, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(EDGE);
        canvas.drawCircle(middle, middle, radius - density / 2, paint);

        canvas.save();
        canvas.translate(middle - 12 * density, middle - 12 * density);
        canvas.scale(density, density);
        paint.setColor(0xFFFFFFFF);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(microphone, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.7f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPath(stand, paint);
        canvas.restore();
    }
}
