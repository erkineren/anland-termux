package com.anland.termux;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Translates macOS shortcuts typed on a PC keyboard into what Linux programs expect. The key left of the
 * space bar (Alt) acts as Command, the one next to it (Meta) as Option, and Control stays Control. AltGr is
 * never touched, so layouts that need it for @ or # keep working. Key codes are evdev codes.
 */
final class KeyTranslator {
    interface Sink {
        void key(int code, boolean down);
        /** A window action carried out by the compositor. */
        void action(String name);
        /** Application id of the active window, or an empty string. */
        String activeWindow();
    }

    static final int ESC = 1, K1 = 2, K3 = 4, K4 = 5, K5 = 6, K0 = 11, MINUS = 12, BACKSPACE = 14, TAB = 15, Q = 16, U = 22, LEFT_CTRL = 29, F = 33,
            H = 35, GRAVE = 41, LEFT_SHIFT = 42, M = 50, COMMA = 51, RIGHT_SHIFT = 54, LEFT_ALT = 56, SPACE = 57, KP_PLUS = 78, LESS = 86,
            RIGHT_CTRL = 97, PRINT = 99, HOME = 102, UP = 103, PAGE_UP = 104, LEFT = 105, RIGHT = 106, END = 107, DOWN = 108, PAGE_DOWN = 109,
            DELETE = 111, LEFT_META = 125, DOT = 52;

    private static final int[] NONE = {}, CTRL = {LEFT_CTRL}, SHIFT = {LEFT_SHIFT}, ALT = {LEFT_ALT}, META = {LEFT_META},
            CTRL_SHIFT = {LEFT_CTRL, LEFT_SHIFT}, META_SHIFT = {LEFT_META, LEFT_SHIFT};

    private final Sink sink;
    /** What each physical key that is still down has pressed on the other side, in order. */
    private final Map<Integer, int[]> held = new HashMap<>();
    private final Set<Integer> shifts = new HashSet<>();
    private boolean command, option, control;
    private boolean optionUsed, metaSent;
    /** Alt stays pressed while the window switcher is open. */
    private boolean switching;
    private boolean clicking;

    KeyTranslator(Sink sink) {
        this.sink = sink;
    }

    void handle(int code, boolean down) {
        switch (code) {
            case LEFT_ALT:
                command = down;
                if (!down) endCommand();
                return;
            case LEFT_META:
                option = down;
                if (down) {
                    optionUsed = command;
                } else if (metaSent) {
                    metaSent = false;
                    sink.key(LEFT_META, false);
                } else if (!optionUsed) {
                    sink.key(LEFT_META, true);
                    sink.key(LEFT_META, false);
                }
                return;
            case LEFT_SHIFT:
            case RIGHT_SHIFT:
                if (down) shifts.add(code);
                else shifts.remove(code);
                sink.key(code, down);
                return;
            case LEFT_CTRL:
                control = down;
                sink.key(code, down);
                return;
        }
        if (!down) {
            release(code);
            return;
        }
        if (command) {
            onCommand(code);
        } else if (option && onOption(code)) {
            optionUsed = true;
        } else if (control && !option && onControl(code)) {
            return;
        } else {
            if (option && !metaSent) {
                metaSent = true;
                optionUsed = true;
                sink.key(LEFT_META, true);
            }
            press(code, NONE, code);
        }
    }

    /** Command-click opens a link in a new tab, which is Control-click here. */
    void beforeClick() {
        if (command && !clicking) {
            clicking = true;
            sink.key(LEFT_CTRL, true);
        }
    }

    void afterClick() {
        if (clicking) {
            clicking = false;
            sink.key(LEFT_CTRL, false);
        }
    }

    /** The window lost the keyboard, nothing may stay pressed on the other side. */
    void releaseAll() {
        for (Integer code : new HashSet<>(held.keySet())) release(code);
        afterClick();
        if (switching) sink.key(LEFT_ALT, false);
        if (metaSent) sink.key(LEFT_META, false);
        if (control) sink.key(LEFT_CTRL, false);
        for (Integer shift : shifts) sink.key(shift, false);
        shifts.clear();
        command = option = control = optionUsed = metaSent = switching = false;
    }

    private void endCommand() {
        for (Integer code : new HashSet<>(held.keySet())) release(code);
        if (switching) {
            switching = false;
            sink.key(LEFT_ALT, false);
        }
    }

    private void onCommand(int code) {
        String window = sink.activeWindow();
        switch (code) {
            case TAB:
                openSwitcher();
                press(code, NONE, TAB);
                return;
            case GRAVE:
            case LESS:
                openSwitcher();
                press(code, NONE, ESC);
                return;
            case SPACE:
                if (control) press(code, META, DOT);
                else press(code, ALT, SPACE);
                return;
            case LEFT:
                if (switching) press(code, NONE, LEFT);
                else if (option) press(code, CTRL, PAGE_UP);
                else press(code, NONE, HOME);
                return;
            case RIGHT:
                if (switching) press(code, NONE, RIGHT);
                else if (option) press(code, CTRL, PAGE_DOWN);
                else press(code, NONE, END);
                return;
            case UP:
                press(code, CTRL, HOME);
                return;
            case DOWN:
                press(code, CTRL, END);
                return;
            case BACKSPACE:
                if (isTerminal(window)) {
                    press(code, CTRL, U);
                } else if (isFileManager(window)) {
                    press(code, NONE, DELETE);
                } else {
                    tap(SHIFT, HOME);
                    press(code, NONE, BACKSPACE);
                }
                return;
            case Q:
                sink.action("quit");
                return;
            case M:
                sink.action("minimize");
                return;
            case H:
                sink.action("hide");
                return;
            case MINUS:
                press(code, CTRL, KP_PLUS);
                return;
            case COMMA:
                press(code, isKdeProgram(window) ? CTRL_SHIFT : CTRL, COMMA);
                return;
        }
        if (control && code == F) {
            sink.action("fullscreen");
        } else if (!shifts.isEmpty() && code >= K3 && code <= K5) {
            withoutShift(() -> tap(code == K3 ? SHIFT : META_SHIFT, PRINT));
        } else if (code >= K1 && code < K0 && isFirefox(window)) {
            press(code, ALT, code);
        } else {
            press(code, option || isTerminal(window) ? CTRL_SHIFT : CTRL, code);
        }
    }

    private boolean onOption(int code) {
        switch (code) {
            case LEFT:
            case RIGHT:
            case UP:
            case DOWN:
                // Control-Option-arrow snaps the window, Option-arrow jumps by word.
                if (control) {
                    withoutControl(() -> tap(META, code));
                } else {
                    press(code, CTRL, code);
                }
                return true;
            case BACKSPACE:
            case DELETE:
                press(code, CTRL, code);
                return true;
            default:
                return false;
        }
    }

    private boolean onControl(int code) {
        switch (code) {
            case LEFT:
            case RIGHT:
                press(code, META, code);
                return true;
            case UP:
                sink.action("overview");
                return true;
            case DOWN:
                sink.action("app-windows");
                return true;
            default:
                return false;
        }
    }

    private void openSwitcher() {
        if (switching) return;
        switching = true;
        sink.key(LEFT_ALT, true);
    }

    private void press(int physical, int[] modifiers, int code) {
        int[] pressed = new int[modifiers.length + 1];
        int count = 0;
        for (int modifier : modifiers) {
            // A modifier the user already holds must not be released together with the key.
            boolean alreadyDown = (modifier == LEFT_SHIFT && !shifts.isEmpty()) || (modifier == LEFT_CTRL && control);
            if (alreadyDown) continue;
            sink.key(modifier, true);
            pressed[count++] = modifier;
        }
        sink.key(code, true);
        pressed[count++] = code;
        held.put(physical, java.util.Arrays.copyOf(pressed, count));
    }

    private void release(int physical) {
        int[] pressed = held.remove(physical);
        if (pressed == null) return;
        for (int i = pressed.length - 1; i >= 0; i--) sink.key(pressed[i], false);
    }

    private void tap(int[] modifiers, int code) {
        for (int modifier : modifiers) sink.key(modifier, true);
        sink.key(code, true);
        sink.key(code, false);
        for (int i = modifiers.length - 1; i >= 0; i--) sink.key(modifiers[i], false);
    }

    private void withoutShift(Runnable keys) {
        for (Integer shift : shifts) sink.key(shift, false);
        keys.run();
        for (Integer shift : shifts) sink.key(shift, true);
    }

    private void withoutControl(Runnable keys) {
        sink.key(LEFT_CTRL, false);
        keys.run();
        sink.key(LEFT_CTRL, true);
    }

    private static boolean isTerminal(String window) {
        return window.contains("konsole") || window.contains("terminal") || window.contains("ptyxis") || window.contains("kitty") || window.contains("alacritty");
    }

    private static boolean isFileManager(String window) {
        return window.contains("dolphin") || window.contains("nautilus");
    }

    private static boolean isFirefox(String window) {
        return window.contains("firefox");
    }

    private static boolean isKdeProgram(String window) {
        return window.startsWith("org.kde.");
    }
}
