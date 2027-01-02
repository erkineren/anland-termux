package com.anland.termux;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Tells the desktop where the tablet is, see {@link StateFile}, so that it turns dark at the right time. A tenth of a
 * degree is enough for that and names no more than the town. Nothing is looked up, this is the place Android knows already.
 */
final class Position {
    private static long sNextTime;
    private final StateFile file = new StateFile("anland-position");

    /** Once a day, because Android may show a sign when an app asks. */
    void update(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (now < sNextTime) return;
        sNextTime = now + TimeUnit.DAYS.toMillis(1);
        try {
            Location last = context.getSystemService(LocationManager.class).getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
            if (last != null) file.write(String.format(Locale.ROOT, "%.1f %.1f\n", last.getLatitude(), last.getLongitude()));
        } catch (SecurityException e) {
            Log.w("AnlandPosition", "not allowed, the desktop keeps the place it had", e);
        }
    }
}
