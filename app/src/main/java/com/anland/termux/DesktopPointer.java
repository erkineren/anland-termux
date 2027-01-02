package com.anland.termux;

import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.SurfaceView;

import androidx.annotation.RequiresApi;

import java.nio.ByteBuffer;

/**
 * The pointer of the desktop on a layer of its own. Its image comes from the desktop, its position is set here with the
 * events of the mouse. So it neither waits for the desktop to draw a frame nor makes it draw one. All positions are in
 * pixels of the desktop's picture.
 */
final class DesktopPointer implements Choreographer.FrameCallback {
    private static final int ABOVE_THE_PICTURE = 10;
    /**
     * A mouse reports at another rate than the display draws, which shows as uneven steps. Each frame therefore gets the
     * position of this moment before it, found between two reports or a little ahead of the last one. The same numbers as
     * in Android's touch input (InputTransport).
     */
    private static final long SAMPLE_BEFORE_FRAME = 5_000_000L, FURTHEST_PREDICTION = 8_000_000L, SAME_MOVEMENT = 20_000_000L;
    private static final long STILL_AFTER = 40_000_000L;

    private static DesktopPointer instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SurfaceControl.Transaction transaction = new SurfaceControl.Transaction();
    private SurfaceControl layer;
    private boolean visible, following;
    private int hotspotX, hotspotY;
    private float x, y, lastX, lastY, previousX, previousY;
    private long lastTime, previousTime;

    static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    DesktopPointer() {
        instance = this;
    }

    /** The surface exists. The layer moves with it and disappears with it. */
    void attach(SurfaceView view) {
        detach();
        if (!isSupported()) return;
        layer = new SurfaceControl.Builder().setName("Desktop pointer").setParent(view.getSurfaceControl()).build();
        visible = false;
    }

    void detach() {
        if (layer == null) return;
        transaction.reparent(layer, null).apply();
        layer.release();
        layer = null;
    }

    /** Tells the desktop and moves the image. */
    static void move(float x, float y, float dx, float dy, long timeNanos) {
        Native.nativeSendMouseMotion(x, y, dx, dy);
        if (instance != null) instance.follow(x, y, timeNanos);
    }

    private void follow(float newX, float newY, long time) {
        previousX = lastX;
        previousY = lastY;
        previousTime = lastTime;
        lastX = newX;
        lastY = newY;
        lastTime = time;
        if (following) return;
        following = true;
        previousTime = 0;
        place(newX, newY);
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (frameTimeNanos - lastTime > STILL_AFTER) {
            following = false;
            place(lastX, lastY);
            return;
        }
        long interval = lastTime - previousTime;
        float along = 1;
        if (previousTime != 0 && interval > 1_000_000L && interval < SAME_MOVEMENT) {
            long sample = Math.min(frameTimeNanos - SAMPLE_BEFORE_FRAME, lastTime + Math.min(interval / 2, FURTHEST_PREDICTION));
            along = Math.max(0, (float) (sample - previousTime) / interval);
        }
        place(previousX + (lastX - previousX) * along, previousY + (lastY - previousY) * along);
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void place(float newX, float newY) {
        x = newX;
        y = newY;
        if (layer == null || !visible || !isSupported()) return;
        setPosition();
        transaction.apply();
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void setPosition() {
        transaction.setPosition(layer, Math.round(x) - hotspotX, Math.round(y) - hotspotY);
    }

    /** From the desktop, on the thread that reads its messages. See OUTPUT_TYPE_CURSOR in protocol.h. */
    @SuppressWarnings("unused")
    static void onImage(byte[] pixels, int width, int height, int hotspotX, int hotspotY, int x, int y) {
        DesktopPointer pointer = instance;
        if (pointer == null || !isSupported()) return;
        if (pixels.length == 0) {
            pointer.handler.post(() -> {
                if (width <= 0) pointer.hide();
                else pointer.jump(x, y);
            });
            return;
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
        Bitmap shared = bitmap.copy(Bitmap.Config.HARDWARE, false);
        bitmap.recycle();
        pointer.handler.post(() -> pointer.show(shared, hotspotX, hotspotY, x, y));
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void show(Bitmap image, int newHotspotX, int newHotspotY, int desktopX, int desktopY) {
        if (layer != null && image != null) {
            hotspotX = newHotspotX;
            hotspotY = newHotspotY;
            // Nobody has moved the mouse yet, only the desktop knows where it is.
            if (lastTime == 0) {
                x = lastX = desktopX;
                y = lastY = desktopY;
            }
            try (HardwareBuffer buffer = image.getHardwareBuffer()) {
                transaction.setBuffer(layer, buffer).setLayer(layer, ABOVE_THE_PICTURE).setVisibility(layer, true);
                setPosition();
                transaction.apply();
            }
            visible = true;
        }
        if (image != null) image.recycle();
    }

    private void hide() {
        visible = false;
        if (layer != null) transaction.setVisibility(layer, false).apply();
    }

    /** The desktop has put the pointer somewhere else. */
    private void jump(int newX, int newY) {
        previousTime = 0;
        lastX = newX;
        lastY = newY;
        place(newX, newY);
    }
}
