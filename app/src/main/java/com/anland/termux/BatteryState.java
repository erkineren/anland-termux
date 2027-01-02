package com.anland.termux;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import java.util.Locale;

/** Tells the desktop the state of the battery, see {@link StateFile}. */
final class BatteryState extends BroadcastReceiver {
    private static final String[] PLUGGED = {"UNPLUGGED", "PLUGGED_AC", "PLUGGED_USB"};
    private final StateFile file = new StateFile("anland-battery.json");

    void start(Context context) {
        onReceive(context, context.registerReceiver(this, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
    }

    void stop(Context context) {
        context.unregisterReceiver(this);
        file.delete();
    }

    @Override
    public void onReceive(Context context, Intent battery) {
        if (battery == null) return;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0), scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        // The names of termux-battery-status.
        file.write(String.format(Locale.ROOT, "{\n  \"percentage\": %d,\n  \"plugged\": \"%s\",\n  \"status\": \"%s\",\n  \"temperature\": %.1f\n}\n",
                Math.round(level * 100f / Math.max(1, scale)),
                plugged < PLUGGED.length ? PLUGGED[plugged] : plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "PLUGGED_WIRELESS" : "PLUGGED_DOCK",
                status(battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0)),
                battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f));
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
}
