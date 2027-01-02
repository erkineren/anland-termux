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

    static final int ESC = 1, K1 = 2, K3 = 4, K4 = 5, K5 = 6, K0 = 11, MINUS = 12, EQUAL = 13, BACKSPACE = 14, TAB = 15, Q = 16, E = 18, U = 22, P = 25,
            RIGHT_BRACE = 27, ENTER = 28, LEFT_CTRL = 29, A = 30, D = 32, F = 33, K = 37, C = 46, V = 47, B = 48, N = 49,
            COMMA = 43, DOT = 53, // Turkish Q. On a US keyboard they are 51 and 52.
            H = 35, GRAVE = 41, LEFT_SHIFT = 42, M = 50, RIGHT_SHIFT = 54, LEFT_ALT = 56, SPACE = 57, KP_PLUS = 78, LESS = 86,
            RIGHT_CTRL = 97, PRINT = 99, RIGHT_ALT = 100, HOME = 102, UP = 103, PAGE_UP = 104, LEFT = 105, RIGHT = 106, END = 107, DOWN = 108, PAGE_DOWN = 109,
            INSERT = 110, DELETE = 111, LEFT_META = 125;

    private static final int[] NONE = {}, CTRL = {LEFT_CTRL}, SHIFT = {LEFT_SHIFT}, ALT = {LEFT_ALT}, META = {LEFT_META},
            CTRL_SHIFT = {LEFT_CTRL, LEFT_SHIFT}, META_SHIFT = {LEFT_META, LEFT_SHIFT}, CTRL_META = {LEFT_CTRL, LEFT_META},
            ALT_SHIFT = {LEFT_ALT, LEFT_SHIFT}, ALTGR = {RIGHT_ALT};

    private final Sink sink;
    /** What each physical key that is still down has pressed on the other side, in order. */
    private final Map<Integer, int[]> held = new HashMap<>();
    private final Set<Integer> shifts = new HashSet<>();
    /** Keys that are down and went to a remote Mac as they are. */
    private final Set<Integer> untranslated = new HashSet<>();
    private boolean command, option, control;
    private boolean metaSent;
    /** Alt stays pressed while the window switcher is open. */
    private boolean switching;
    private boolean clicking;

    KeyTranslator(Sink sink) {
        this.sink = sink;
    }

    void handle(int code, boolean down) {
        if (down ? isRemoteMac(sink.activeWindow()) : untranslated.contains(code)) {
            passToMac(code, down);
            return;
        }
        switch (code) {
            case LEFT_ALT:
                command = down;
                if (!down) endCommand();
                return;
            case LEFT_META:
                option = down;
                // Alone it does nothing, as on a Mac. Meta alone would open the launcher.
                if (!down && metaSent) {
                    metaSent = false;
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
        } else if (!(option && onOption(code)) && !(control && !option && onControl(code))) {
            if (option && !metaSent) {
                metaSent = true;
                sink.key(LEFT_META, true);
            }
            press(code, NONE, code);
        }
    }

    /** Command-click opens a link in a new tab, which is Control-click here. */
    void beforeClick() {
        // Option-click moves a window, which is Meta-click here.
        if (option && !command && !metaSent) {
            metaSent = true;
            sink.key(LEFT_META, true);
        }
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

    /** A window that shows a Mac gets what a Mac keyboard sends: Command and Option change places, nothing else. */
    private void passToMac(int code, boolean down) {
        if (down) untranslated.add(code);
        else untranslated.remove(code);
        sink.key(code == LEFT_ALT ? LEFT_META : code == LEFT_META ? LEFT_ALT : code, down);
    }

    /** The window lost the keyboard, nothing may stay pressed on the other side. */
    void releaseAll() {
        for (Integer code : new HashSet<>(untranslated)) passToMac(code, false);
        for (Integer code : new HashSet<>(held.keySet())) release(code);
        afterClick();
        if (switching) sink.key(LEFT_ALT, false);
        if (metaSent) sink.key(LEFT_META, false);
        if (control) sink.key(LEFT_CTRL, false);
        for (Integer shift : shifts) sink.key(shift, false);
        shifts.clear();
        command = option = control = metaSent = switching = false;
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
        if (switching && (code == Q || code == H)) {
            // macOS quits or hides the program that is marked in the switcher, not the one in front.
            sink.action(code == Q ? "quit-marked" : "hide-marked");
            return;
        }
        switch (code) {
            case ESC:
                // Command-Option-Escape is Force Quit: the next click closes the window under the pointer.
                if (option) press(code, CTRL_META, ESC);
                return;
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
                if (control) withoutControl(() -> tap(META, DOT));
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
                if (isFileManager(window)) press(code, ALT, UP);
                else if (option && isEditor(window)) press(code, ALT_SHIFT, UP);
                else press(code, CTRL, HOME);
                return;
            case DOWN:
                if (isFileManager(window)) press(code, NONE, ENTER);
                else if (option && isEditor(window)) press(code, ALT_SHIFT, DOWN);
                else press(code, CTRL, END);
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
                sink.action(control ? "lock" : "quit");
                return;
            case M:
                sink.action(option ? "hide" : "minimize");
                return;
            case H:
                sink.action(option ? "hide-others" : "hide");
                return;
            case DOT:
                if (!shifts.isEmpty()) break;
                press(code, NONE, ESC);
                return;
            case C:
            case V:
                if (control) {
                    withoutControl(() -> tap(META, code)); // what Wispr Flow has written last
                    return;
                }
                // These windows contain a terminal, where Control-C would interrupt and Control-V would not paste.
                if (!isEditor(window) || option || !shifts.isEmpty()) break;
                press(code, code == C ? CTRL : SHIFT, INSERT);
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
            // 3 the whole screen, 4 an area, 5 the panel. Control, if held, stays down: to the clipboard.
            withoutShift(() -> tap(code == K3 ? SHIFT : code == K4 ? META_SHIFT : NONE, PRINT));
        } else if (code >= K1 && code < K0 && isFirefox(window)) {
            press(code, ALT, code);
        } else {
            press(code, option || isTerminal(window) ? CTRL_SHIFT : CTRL, code);
        }
    }

    private boolean onOption(int code) {
        boolean terminal = isTerminal(sink.activeWindow());
        switch (code) {
            case LEFT:
            case RIGHT:
            case UP:
            case DOWN:
                // Control-Option-arrow arranges the window, Option-arrow jumps by word. Every shell knows Alt-B and Alt-F.
                if (control) {
                    sink.action("tile " + (code == LEFT ? "left" : code == RIGHT ? "right" : code == UP ? "up" : "down"));
                } else if (terminal && (code == LEFT || code == RIGHT)) {
                    press(code, ALT, code == LEFT ? B : F);
                } else {
                    press(code, CTRL, code);
                }
                return true;
            case BACKSPACE:
                press(code, terminal ? ALT : CTRL, BACKSPACE);
                return true;
            case DELETE:
                press(code, terminal ? ALT : CTRL, terminal ? D : DELETE);
                return true;
            case SPACE:
            case ENTER:
            case COMMA:
                if (control) {
                    sink.action(code == SPACE ? "tile fill" : code == ENTER ? "tile large" : "tile center");
                    return true;
                }
                if (code == ENTER) {
                    press(code, ALT, code); // a new line in terminals and chats
                    return true;
                }
                return typeThirdSign(code);
            case M:
                if (control) return false;
                press(code, META, code); // the Notetaker of Wispr Flow, µ on a keyboard without it
                return true;
            default:
                return !control && typeThirdSign(code);
        }
    }

    /** Option types the third sign of a key, which is AltGr here: @ # $ { [ ] } | ~ on a Turkish keyboard. */
    private boolean typeThirdSign(int code) {
        if (!isTypingKey(code)) return false;
        press(code, ALTGR, code);
        return true;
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
                return onTextKey(code);
        }
    }

    /** The Control keys that every macOS text field knows. Terminals and remote computers get them as they are. */
    private boolean onTextKey(int code) {
        String window = sink.activeWindow();
        if (isTerminal(window) || isRemote(window)) return false;
        int target = code == A ? HOME : code == E ? END : code == D || code == K ? DELETE : code == H ? BACKSPACE
                : code == F ? RIGHT : code == B ? LEFT : code == N ? DOWN : code == P ? UP : 0;
        // VS Code and T3 Code may have their terminal in front. Home and End are right there as well, the others are not.
        if (target == 0 || (isEditor(window) && target != HOME && target != END)) return false;
        withoutControl(() -> {
            if (code == K) tap(SHIFT, END);
            tap(NONE, target);
        });
        return true;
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

    /** Programs with a text editor and a terminal in one window. */
    private static boolean isEditor(String window) {
        return window.equals("code") || window.contains("t3code") || window.contains("t3tools");
    }

    /** Chrome Remote Desktop in a window of its own. It shows his Macs. */
    private static boolean isRemoteMac(String window) {
        return window.contains("remotedesktop.google.com");
    }

    private static boolean isRemote(String window) {
        return isRemoteMac(window) || window.contains("freerdp") || window.contains("krdc") || window.contains("remmina");
    }

    /** Keys that type a character: the four rows of the main block and the one next to the left Shift. */
    private static boolean isTypingKey(int code) {
        return code >= K1 && code <= EQUAL || code >= Q && code <= RIGHT_BRACE || code >= A && code <= GRAVE || code >= COMMA && code <= DOT
                || code == LESS;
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
