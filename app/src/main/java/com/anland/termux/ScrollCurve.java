package com.anland.termux;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.Properties;

/**
 * How far a page moves for a movement of the fingers. The curve and the decay of the momentum are those of
 * macOS: the numbers are HIDScrollAccelCurves of a MacBook Pro at the default scroll speed (0.3125), the way
 * they are combined is described in WebKit (ScrollingAccelerationCurve, MomentumEventDispatcher).
 * Finger speed is in inches per second, distances on the screen are in logical pixels.
 */
final class ScrollCurve {
    private static final float LINEAR = 0.925f, PARABOLIC = 0.75f, TANGENT_FROM = 6.3f, ROOT_FROM = 12f;
    private static final float TANGENT_SLOPE = LINEAR + 2 * PARABOLIC * PARABOLIC * TANGENT_FROM;
    private static final float TANGENT_OFFSET = polynomial(TANGENT_FROM) - TANGENT_SLOPE * TANGENT_FROM;
    private static final float ROOT_START = TANGENT_SLOPE * ROOT_FROM + TANGENT_OFFSET;
    private static final float ROOT_SLOPE = 2 * ROOT_START * TANGENT_SLOPE;
    private static final float ROOT_OFFSET = ROOT_START * ROOT_START - ROOT_SLOPE * ROOT_FROM;
    /** macOS reaches the same point of the curve a little later or earlier, depending on its event rate. */
    private static final float EVENT_RATE_FACTOR = 0.9f;
    private static final float PIXELS_PER_INCH = 96f;

    /**
     * Android has accelerated the movement already. Below the knee a display pixel is a fixed distance of the
     * fingers, above it grows with the square of their speed (libchrome-gestures). Measured on this touchpad.
     */
    private static final float ANDROID_PIXELS_PER_INCH = 140f, ANDROID_KNEE = 2.83f;

    /** Counts per inch in which macOS measures, its momentum constants are made for them. */
    private static final float COUNTS = 400f;
    private static final float DECAY = 0.975f, TAIL_DECAY = 0.91f, TAIL_FROM = 250f / COUNTS, DECAY_SECONDS = 0.008f;
    static final float STOP_SPEED = 0.5f * 60 / COUNTS;

    private static final File SETTINGS = new File("/data/data/com.termux/files/home/.config/anland/scroll.properties");
    private static long settingsRead;
    /** Distance and length of the momentum, 1 is macOS. */
    private static float speed = 1, momentum = 1;

    private ScrollCurve() { }

    private static float polynomial(float x) {
        return PARABOLIC * x * PARABOLIC * x + LINEAR * x;
    }

    /** Speed of the page in pixels per second. */
    static float pageSpeed(float fingerSpeed) {
        float x = Math.abs(fingerSpeed) * EVENT_RATE_FACTOR;
        float y = x <= TANGENT_FROM ? polynomial(x)
                : x <= ROOT_FROM ? TANGENT_SLOPE * x + TANGENT_OFFSET
                : (float) Math.sqrt(ROOT_SLOPE * x + ROOT_OFFSET);
        return Math.copySign(y / EVENT_RATE_FACTOR * PIXELS_PER_INCH * speed, fingerSpeed);
    }

    /** Undoes Android's acceleration. */
    static float fingerSpeed(float androidPixelsPerSecond) {
        float x = Math.abs(androidPixelsPerSecond) / ANDROID_PIXELS_PER_INCH;
        return Math.copySign(x <= ANDROID_KNEE ? x : (float) Math.sqrt(x * ANDROID_KNEE), androidPixelsPerSecond);
    }

    /** What is left of the finger speed after so many seconds of momentum. Slow movements end sooner. */
    static float decay(float fingerSpeed, float seconds) {
        float weak = Math.max(0, (TAIL_FROM - Math.abs(fingerSpeed)) / TAIL_FROM);
        float perStep = DECAY - (DECAY - TAIL_DECAY) * weak;
        return fingerSpeed * (float) Math.pow(perStep, seconds / DECAY_SECONDS / momentum);
    }

    /** Lets the user tune the feel without a new build. Cheap, called at the start of every gesture. */
    static void reloadSettings() {
        long changed = SETTINGS.lastModified();
        if (changed == settingsRead) return;
        settingsRead = changed;
        Properties values = new Properties();
        try (FileReader reader = new FileReader(SETTINGS)) {
            values.load(reader);
        } catch (IOException e) {
            // No file: the defaults.
        }
        speed = number(values, "speed", 0.1f, 5);
        momentum = number(values, "momentum", 0.1f, 5);
    }

    private static float number(Properties values, String key, float low, float high) {
        try {
            return Math.max(low, Math.min(high, Float.parseFloat(values.getProperty(key, "1").trim())));
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
