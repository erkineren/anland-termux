package com.anland.termux;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Writes the state of the battery to a file whenever Android reports a change. The desktop reads it every few seconds.
 * Asking termux-battery-status instead starts an Android process each time, a third of a second of a core.
 */
final class BatteryFile extends BroadcastReceiver {
    private static final File FILE = new File("/data/data/com.termux/files/usr/var/run/anland-battery.json");
    private static final String[] PLUGGED = {"UNPLUGGED", "PLUGGED_AC", "PLUGGED_USB"};
    private String written = "";

    void start(Context context) {
        onReceive(context, context.registerReceiver(this, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
    }

    void stop(Context context) {
        context.unregisterReceiver(this);
        FILE.delete(); // Nobody keeps it current any more.
    }

    @Override
    public void onReceive(Context context, Intent battery) {
        if (battery == null) return;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0), scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        // The names of termux-battery-status.
        String state = String.format(Locale.ROOT, "{\n  \"percentage\": %d,\n  \"plugged\": \"%s\",\n  \"status\": \"%s\",\n  \"temperature\": %.1f\n}\n",
                Math.round(level * 100f / Math.max(1, scale)),
                plugged < PLUGGED.length ? PLUGGED[plugged] : plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "PLUGGED_WIRELESS" : "PLUGGED_DOCK",
                status(battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0)),
                battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f);
        if (!state.equals(written) || !FILE.exists()) write(state);
    }

    private static String status(int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "CHARGING";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "DISCHARGING";
            case BatteryManager.BATTERY_STATUS_FULL: return "FULL";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "NOT_CHARGING";
            default: return "UNKNOWN";
        }
    }

    private void write(String state) {
        File next = new File(FILE.getPath() + ".new");
        FILE.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(next)) {
            out.write(state.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (next.renameTo(FILE)) written = state;
    }
}
