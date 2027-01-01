package com.anland.termux;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import java.io.File;

/**
 * Starts the Linux desktop through Termux, so that opening this app is all it takes. What to run is the user's
 * choice: an executable file at {@link #SCRIPT}. Without that file nothing happens. The script is also called
 * when a desktop is already starting, so it has to check that itself.
 */
final class DesktopStarter {
    private static final String TAG = "AnlandDesktopStarter";
    private static final String SCRIPT = "/data/data/com.termux/files/home/.config/anland/start";

    private DesktopStarter() { }

    static boolean isConfigured() {
        return new File(SCRIPT).canExecute();
    }

    /** Returns whether Termux was asked to run the script. */
    static boolean start(Context context) {
        if (!isConfigured())
            return false;
        Intent intent = new Intent("com.termux.service_execute",
                new Uri.Builder().scheme("com.termux.file").path(SCRIPT).build())
                .setClassName("com.termux", "com.termux.app.TermuxService")
                .putExtra("com.termux.execute.background", true)
                .putExtra("com.termux.execute.runner", "app-shell")
                .putExtra("com.termux.execute.command_label", "Linux desktop");
        try {
            // Both apps share one user id, which is why the service may be called although it is not exported.
            context.startForegroundService(intent);
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "Termux did not accept the start script", e);
            return false;
        }
    }
}
