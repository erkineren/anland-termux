package com.anland.termux;

/**
 * The keys in the top row of Lenovo's keyboard cover that other keyboards do not have. They arrive with Lenovo's own
 * key codes and all with the same scan code, so Linux could not tell them apart.
 */
final class LenovoKeys {
    private static final int FULL_SCREEN = 500, TOUCHPAD = 502, SPLIT_SCREEN = 504, SMART_CONNECT = 505, STAR = 507, APP = 508, LOCK = 515;

    private LenovoKeys() {}

    /** What the key does on the desktop, an empty string if that is Android's part, or null for any other key. */
    static String action(int keyCode) {
        switch (keyCode) {
            case FULL_SCREEN: return "fullscreen";
            case SPLIT_SCREEN: return "tile pair";
            case SMART_CONNECT: return "overview";
            case STAR: return "dictation";
            case APP: return "launcher";
            case TOUCHPAD:
            case LOCK: return "";
            default: return null;
        }
    }
}
