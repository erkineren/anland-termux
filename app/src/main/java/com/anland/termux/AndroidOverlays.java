package com.anland.termux;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/**
 * Lenovo's Android has a dock that comes up whenever the pointer touches the lower edge, and a floating button for the
 * pen. Both would lie over the desktop, so they are off while it is in front and come back when it is left. Needs
 * WRITE_SECURE_SETTINGS, without it nothing happens.
 */
final class AndroidOverlays {
    private static final String OFF = "0";
    private static final String[] SWITCHES = {"open_taskbar", "pen_floating_all"};

    private AndroidOverlays() { }

    /** What they were, so that they also come back after the app was killed in between. */
    private static SharedPreferences remembered(Context context) {
        return context.getSharedPreferences("android_overlays", Context.MODE_PRIVATE);
    }

    static void hide(Context context) {
        ContentResolver resolver = context.getContentResolver();
        for (String name : SWITCHES) {
            String value = Settings.Secure.getString(resolver, name);
            if (value == null || value.equals(OFF)) continue;
            remembered(context).edit().putString(name, value).apply();
            put(resolver, name, OFF);
        }
    }

    static void restore(Context context) {
        SharedPreferences remembered = remembered(context);
        for (String name : SWITCHES) {
            String value = remembered.getString(name, null);
            if (value != null && put(context.getContentResolver(), name, value)) remembered.edit().remove(name).apply();
        }
    }

    private static boolean put(ContentResolver resolver, String name, String value) {
        try {
            return Settings.Secure.putString(resolver, name, value);
        } catch (SecurityException e) {
            return false;
        }
    }
}
