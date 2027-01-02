package com.anland.termux;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.util.Locale;

/** Tells the desktop which network is in use, see {@link StateFile}. */
final class NetworkState extends ConnectivityManager.NetworkCallback {
    private static final String NONE = "{}\n";
    private final StateFile file = new StateFile("anland-network.json");

    void start(Context context) {
        file.write(NONE);
        context.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(this);
    }

    void stop(Context context) {
        context.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(this);
        file.delete();
    }

    @Override
    public void onCapabilitiesChanged(Network network, NetworkCapabilities now) {
        String type = now.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi"
                : now.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "cellular" : "ethernet";
        file.write(String.format(Locale.ROOT, "{\"type\": \"%s\", \"rssi\": %d, \"online\": %b}\n",
                type, now.getSignalStrength(), now.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)));
    }

    @Override
    public void onLost(Network network) {
        file.write(NONE);
    }
}
