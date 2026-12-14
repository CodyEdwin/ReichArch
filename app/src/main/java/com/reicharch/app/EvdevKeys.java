package com.reicharch.app;

import android.view.KeyEvent;

/**
 * Android {@link KeyEvent} to Linux evdev keycode / XKB modifier translation.
 *
 * <p>The desktop keymap is US; hardware keyboards therefore produce the US
 * layout (a non-US layout would need the app to install a matching keymap,
 * which is not implemented yet). Modifier state is sent separately because
 * wlroots' virtual-keyboard protocol does not update xkb state from key events.
 */
final class EvdevKeys {

    static final int SHIFT = 1;
    static final int LOCK = 2;
    static final int CTRL = 4;
    static final int ALT = 8;
    static final int NUM = 16;
    static final int SUPER = 64;

    static final int KEY_ESC = 1;
    static final int KEY_BACKSPACE = 14;
    static final int KEY_TAB = 15;
    static final int KEY_ENTER = 28;
    static final int KEY_LEFTCTRL = 29;
    static final int KEY_LEFTSHIFT = 42;
    static final int KEY_LEFTALT = 56;
    static final int KEY_LEFTMETA = 125;

    /** Linux letter keycodes are not contiguous. Indexed by KEYCODE_A..Z. */
    private static final int[] LETTERS = {
            30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50,
            49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44,
    };

    private static final int[] DIGITS = {11, 2, 3, 4, 5, 6, 7, 8, 9, 10};

    private EvdevKeys() {
    }

    /** @return the Linux evdev keycode, or 0 when the key is not mapped. */
    static int evdev(int keyCode) {
        if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            return LETTERS[keyCode - KeyEvent.KEYCODE_A];
        }
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            return DIGITS[keyCode - KeyEvent.KEYCODE_0];
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_SPACE: return 57;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return 28;
            case KeyEvent.KEYCODE_DEL: return 14;
            case KeyEvent.KEYCODE_FORWARD_DEL: return 111;
            case KeyEvent.KEYCODE_INSERT: return 110;
            case KeyEvent.KEYCODE_ESCAPE: return 1;
            case KeyEvent.KEYCODE_TAB: return 15;
            case KeyEvent.KEYCODE_DPAD_UP: return 103;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 108;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 105;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 106;
            case KeyEvent.KEYCODE_MOVE_HOME: return 102;
            case KeyEvent.KEYCODE_MOVE_END: return 107;
            case KeyEvent.KEYCODE_PAGE_UP: return 104;
            case KeyEvent.KEYCODE_PAGE_DOWN: return 109;
            case KeyEvent.KEYCODE_COMMA: return 51;
            case KeyEvent.KEYCODE_PERIOD: return 52;
            case KeyEvent.KEYCODE_SLASH: return 53;
            case KeyEvent.KEYCODE_BACKSLASH: return 43;
            case KeyEvent.KEYCODE_SEMICOLON: return 39;
            case KeyEvent.KEYCODE_APOSTROPHE: return 40;
            case KeyEvent.KEYCODE_GRAVE: return 41;
            case KeyEvent.KEYCODE_MINUS: return 12;
            case KeyEvent.KEYCODE_EQUALS: return 13;
            case KeyEvent.KEYCODE_LEFT_BRACKET: return 26;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: return 27;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return 42;
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return 54;
            case KeyEvent.KEYCODE_CTRL_LEFT: return 29;
            case KeyEvent.KEYCODE_CTRL_RIGHT: return 97;
            case KeyEvent.KEYCODE_ALT_LEFT: return 56;
            case KeyEvent.KEYCODE_ALT_RIGHT: return 100;
            case KeyEvent.KEYCODE_META_LEFT: return 125;
            case KeyEvent.KEYCODE_META_RIGHT: return 126;
            case KeyEvent.KEYCODE_CAPS_LOCK: return 58;
            case KeyEvent.KEYCODE_NUM_LOCK: return 69;
            case KeyEvent.KEYCODE_MENU: return 139;
            case KeyEvent.KEYCODE_F1: return 59;
            case KeyEvent.KEYCODE_F2: return 60;
            case KeyEvent.KEYCODE_F3: return 61;
            case KeyEvent.KEYCODE_F4: return 62;
            case KeyEvent.KEYCODE_F5: return 63;
            case KeyEvent.KEYCODE_F6: return 64;
            case KeyEvent.KEYCODE_F7: return 65;
            case KeyEvent.KEYCODE_F8: return 66;
            case KeyEvent.KEYCODE_F9: return 67;
            case KeyEvent.KEYCODE_F10: return 68;
            case KeyEvent.KEYCODE_F11: return 87;
            case KeyEvent.KEYCODE_F12: return 88;
            default: return 0;
        }
    }

    /** XKB modifier bit produced by a modifier key, or 0 for a normal key. */
    static int modifierBit(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return SHIFT;
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT: return CTRL;
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT: return ALT;
            case KeyEvent.KEYCODE_META_LEFT:
            case KeyEvent.KEYCODE_META_RIGHT: return SUPER;
            case KeyEvent.KEYCODE_CAPS_LOCK: return LOCK;
            case KeyEvent.KEYCODE_NUM_LOCK: return NUM;
            default: return 0;
        }
    }

    /** Translate Android's meta state into the desktop's XKB mask. */
    static int metaMask(int metaState) {
        int mask = 0;
        if ((metaState & (KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON
                | KeyEvent.META_SHIFT_RIGHT_ON)) != 0) {
            mask |= SHIFT;
        }
        if ((metaState & (KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON
                | KeyEvent.META_CTRL_RIGHT_ON)) != 0) {
            mask |= CTRL;
        }
        if ((metaState & (KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON
                | KeyEvent.META_ALT_RIGHT_ON)) != 0) {
            mask |= ALT;
        }
        if ((metaState & (KeyEvent.META_META_ON | KeyEvent.META_META_LEFT_ON
                | KeyEvent.META_META_RIGHT_ON)) != 0) {
            mask |= SUPER;
        }
        if ((metaState & KeyEvent.META_CAPS_LOCK_ON) != 0) {
            mask |= LOCK;
        }
        if ((metaState & KeyEvent.META_NUM_LOCK_ON) != 0) {
            mask |= NUM;
        }
        return mask;
    }

    /** True for the four held modifiers whose bit must be cleared on key up. */
    static boolean isHeldModifier(int bit) {
        return bit == SHIFT || bit == CTRL || bit == ALT || bit == SUPER;
    }
}
