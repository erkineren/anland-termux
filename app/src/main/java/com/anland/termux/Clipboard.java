package com.anland.termux;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import java.nio.charset.StandardCharsets;

/**
 * Bridges the Android system clipboard with the remote compositor.
 *
 * An instance is handed to {@code Native.nativeStart} as the callback target, so
 * the native event thread invokes {@link #nativeSetClipboardText},
 * {@link #nativeClipboardSync} and {@link #nativeClipListening} directly on it
 * (resolved by name via JNI) — those three names and signatures must stay in sync
 * with {@code jni/native_consumer.c}.
 */
public final class Clipboard {
    private final Context context;
    // What Android's clipboard held when we last looked or wrote.
    private String mAndroidText = null;
    // Copied on the desktop and not handed to Android yet.
    private String mDesktopText = null;
    private boolean mClipListening = false;

    Clipboard(Context context) {
        this.context = context;
    }

    private final ClipboardManager.OnPrimaryClipChangedListener clipListener =
        () -> pushClipboard();

    /**
     * Called from the native event thread. Android shows a preview over the desktop for every copy it learns about, so it
     * learns about the last one when somebody goes there, see {@link #handToAndroid}.
     */
    public synchronized void nativeSetClipboardText(String text) {
        mDesktopText = text.equals(mAndroidText) ? null : text;
    }

    /** The desktop goes to the background. */
    synchronized void handToAndroid() {
        ClipboardManager cm = context.getSystemService(ClipboardManager.class);
        if (cm == null || mDesktopText == null) return;
        mAndroidText = mDesktopText;
        mDesktopText = null;
        cm.setPrimaryClip(ClipData.newPlainText("anland", mAndroidText));
    }

    // Called from native C on exit_fallback. The desktop still has what it got before.
    public void nativeClipboardSync() {
        pushClipboard();
    }

    // Called from native C: true = register clip listener, false = unregister.
    public void nativeClipListening(boolean enable) {
        ClipboardManager cm = context.getSystemService(ClipboardManager.class);
        if (cm == null) return;
        if (enable) {
            if (mClipListening) return;  // already registered
            cm.addPrimaryClipChangedListener(clipListener);
            mClipListening = true;
        } else {
            if (!mClipListening) return;  // not registered
            cm.removePrimaryClipChangedListener(clipListener);
            mClipListening = false;
        }
    }

    /** Tells the desktop what has been copied on the Android side since the last time. */
    public synchronized void pushClipboard() {
        ClipboardManager cm = context.getSystemService(ClipboardManager.class);
        if (cm == null) return;
        ClipData clip = cm.getPrimaryClip();
        CharSequence text = clip != null && clip.getItemCount() > 0 ? clip.getItemAt(0).getText() : null;
        if (text == null || text.toString().equals(mAndroidText)) return;
        mAndroidText = text.toString();
        mDesktopText = null;
        Native.nativeSendClipboard(mAndroidText.getBytes(StandardCharsets.UTF_8));
    }
}
