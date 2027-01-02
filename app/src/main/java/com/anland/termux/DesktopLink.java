package com.anland.termux;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Talks to the "padlink" plugin inside KWin. Gestures and stylus events go out, the name of the
 * active window comes back. Reconnects by itself when the desktop restarts.
 */
final class DesktopLink {
    private static final String SOCKET = "/data/data/com.termux/files/usr/tmp/run/pad-link.sock";
    private static final long RETRY_MS = 1000;

    private final Handler writer;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LocalSocket socket;
    private OutputStream output;
    private volatile boolean connected;
    private volatile String activeWindow = "";
    private volatile Listener listener;

    interface Listener {
        /** Plasma's power settings want the display off, or somebody uses the desktop again. On the main thread. */
        void onDisplayWanted(boolean on);
        /** Somebody has touched a text field and there is no keyboard, or has left it. */
        void onKeyboardWanted(boolean wanted);
        /** The dictation program: 0 is not running, 1 is ready, 2 is listening. */
        void onDictation(int state);
        /** A new desktop knows nothing about the tablet yet. */
        void onDesktopConnected();
    }

    DesktopLink() {
        HandlerThread thread = new HandlerThread("desktop-link");
        thread.start();
        writer = new Handler(thread.getLooper());
        writer.post(this::connect);
    }

    boolean isConnected() {
        return connected;
    }

    void setListener(Listener listener) {
        this.listener = listener;
        if (listener != null && connected) tell(Listener::onDesktopConnected);
    }

    /** Application id of the active window, for example "org.kde.konsole". */
    String activeWindow() {
        return activeWindow;
    }

    void swipeBegin() { send("SB"); }
    void swipeUpdate(float dx, float dy) { send(String.format(Locale.ROOT, "SU %.2f %.2f", dx, dy)); }
    void swipeEnd(float speedX, float speedY) { send(String.format(Locale.ROOT, "SE %.0f %.0f", speedX, speedY)); }
    void swipeCancel() { send("SC"); }
    void pinchBegin() { send("PB"); }
    void pinchUpdate(float scale) { send(String.format(Locale.ROOT, "PU %.5f", scale)); }
    void pinchEnd() { send("PE"); }
    void pen(char kind, float x, float y, float pressure, float tiltX, float tiltY, boolean tip) {
        send(String.format(Locale.ROOT, "T%c %.2f %.2f %.4f %.1f %.1f %d", kind, x, y, pressure, tiltX, tiltY, tip ? 1 : 0));
    }
    void penButton(int button, boolean pressed) { send("TB " + button + ' ' + (pressed ? 1 : 0)); }
    void keyboardAttached(boolean attached) { send("K " + (attached ? 1 : 0)); }
    void keyboardHeight(float shareOfScreen) { send(String.format(Locale.ROOT, "Y %.4f", shareOfScreen)); }
    void action(String name) { send("A " + name); }

    private void send(String line) {
        if (!connected) return;
        byte[] bytes = (line + '\n').getBytes(StandardCharsets.UTF_8);
        writer.post(() -> {
            if (output == null) return;
            try {
                output.write(bytes);
            } catch (IOException e) {
                disconnect();
            }
        });
    }

    private void connect() {
        LocalSocket candidate = new LocalSocket();
        try {
            candidate.connect(new LocalSocketAddress(SOCKET, LocalSocketAddress.Namespace.FILESYSTEM));
            socket = candidate;
            output = candidate.getOutputStream();
            connected = true;
            tell(Listener::onDesktopConnected);
            new Thread(() -> listen(candidate), "desktop-link-reader").start();
        } catch (IOException e) {
            try {
                candidate.close();
            } catch (IOException ignored) {
            }
            writer.postDelayed(this::connect, RETRY_MS);
        }
    }

    private void listen(LocalSocket source) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(source.getInputStream(), StandardCharsets.UTF_8))) {
            for (String next; (next = reader.readLine()) != null; ) {
                String line = next;
                boolean on = line.endsWith(" 1");
                if (line.startsWith("W ")) activeWindow = line.substring(2);
                else if (line.startsWith("D ")) tell(l -> l.onDisplayWanted(on));
                else if (line.startsWith("I ")) tell(l -> l.onKeyboardWanted(on));
                else if (line.startsWith("L ")) tell(l -> l.onDictation(on ? 1 : line.endsWith(" 2") ? 2 : 0));
            }
        } catch (IOException ignored) {
        }
        writer.post(() -> {
            if (socket == source) disconnect();
        });
    }

    private void tell(Consumer<Listener> message) {
        main.post(() -> {
            if (listener != null) message.accept(listener);
        });
    }

    private void disconnect() {
        connected = false;
        activeWindow = "";
        tell(l -> l.onDictation(0));
        output = null;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        socket = null;
        writer.postDelayed(this::connect, RETRY_MS);
    }
}
