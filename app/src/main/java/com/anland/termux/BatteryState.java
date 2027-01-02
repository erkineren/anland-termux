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
    /** What makers calculate watt hours with. */
    private static final float NOMINAL_VOLTS = 3.87f;
    /** The use of power jumps with every touch. The time that is left should not. */
    private static final float NEW_VALUE_COUNTS = 0.15f;

    private final StateFile file = new StateFile("anland-battery.json");
    private float designHours, watts;
    private int lastStatus = -1;

    void start(Context context) {
        designHours = designAmpereHours(context) * NOMINAL_VOLTS;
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
        float percentage = level * 100f / Math.max(1, scale);
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0), status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0);

        BatteryManager manager = context.getSystemService(BatteryManager.class);
        float now = Math.max(0, manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)) / 1e6f * NOMINAL_VOLTS;
        float full = percentage > 0 ? now * 100 / percentage : 0;
        // The sign differs between tablets, the state says in which direction it flows.
        float current = Math.abs((float) manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)) / 1e6f;
        float used = current < 20 ? current * battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f : 0;
        watts = status == lastStatus && watts > 0 ? watts + (used - watts) * NEW_VALUE_COUNTS : used;
        lastStatus = status;

        // The first four are the names of termux-battery-status.
        file.write(String.format(Locale.ROOT, "{\n  \"percentage\": %d,\n  \"plugged\": \"%s\",\n  \"status\": \"%s\",\n  \"temperature\": %.1f,\n"
                        + "  \"energy\": %.1f,\n  \"energy_full\": %.1f,\n  \"energy_design\": %.1f,\n  \"power\": %.1f\n}\n",
                Math.round(percentage),
                plugged < PLUGGED.length ? PLUGGED[plugged] : plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "PLUGGED_WIRELESS" : "PLUGGED_DOCK",
                nameOf(status),
                battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
                now, full, designHours, watts));
    }

    private static String nameOf(int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "CHARGING";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "DISCHARGING";
            case BatteryManager.BATTERY_STATUS_FULL: return "FULL";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "NOT_CHARGING";
            default: return "UNKNOWN";
        }
    }

    /** 0 when Android does not tell. */
    private static float designAmpereHours(Context context) {
        try {
            Class<?> profile = Class.forName("com.android.internal.os.PowerProfile");
            Object value = profile.getMethod("getBatteryCapacity").invoke(profile.getConstructor(Context.class).newInstance(context));
            return ((Double) value).floatValue() / 1000;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }
}
