package com.limelight.binding.input.flex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A binding is what an on-screen element "presses" on the PC. Text syntax used in profiles:
 * <pre>
 *   "W"            keyboard key (names below, case-insensitive)
 *   "LCTRL+C"      combo: pressed left to right, released right to left
 *   "mouse:LEFT"   mouse button: LEFT, RIGHT, MIDDLE, X1, X2
 *   "wheel:UP"     one wheel notch: UP, DOWN
 *   "pad:A"        gamepad button: A B X Y LB RB LT RT START BACK GUIDE LS RS
 *                  DPAD_UP DPAD_DOWN DPAD_LEFT DPAD_RIGHT TOUCHPAD
 *   "" or "none"   nothing
 * </pre>
 */
public final class FlexBinding {

    static final int KEY = 0;
    static final int MOUSE = 1;
    static final int PAD = 2;
    static final int LT = 3;
    static final int RT = 4;
    static final int WHEEL = 5;

    static final class Action {
        final int type;
        final int code;

        Action(int type, int code) {
            this.type = type;
            this.code = code;
        }
    }

    public static final FlexBinding NONE = new FlexBinding("", new Action[0]);

    final String text;
    final Action[] actions;

    private FlexBinding(String text, Action[] actions) {
        this.text = text;
        this.actions = actions;
    }

    public boolean isEmpty() {
        return actions.length == 0;
    }

    @Override
    public String toString() {
        return text;
    }

    /** Short text for drawing on a button when the profile gives no label. */
    public String shortLabel() {
        if (actions.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : text.split("\\+")) {
            if (sb.length() > 0) {
                sb.append('+');
            }
            String p = part.trim();
            int colon = p.indexOf(':');
            if (colon >= 0) {
                String kind = p.substring(0, colon).toLowerCase(Locale.ROOT);
                String name = p.substring(colon + 1).toUpperCase(Locale.ROOT);
                if (kind.equals("mouse")) {
                    switch (name) {
                        case "LEFT": p = "ЛКМ"; break;
                        case "RIGHT": p = "ПКМ"; break;
                        case "MIDDLE": p = "СКМ"; break;
                        default: p = name; break;
                    }
                } else if (kind.equals("wheel")) {
                    p = name.equals("UP") ? "▲" : "▼";
                } else {
                    p = name;
                }
            }
            sb.append(p);
        }
        return sb.toString();
    }

    /** Parses a binding; throws IllegalArgumentException with a readable message on errors. */
    public static FlexBinding parse(String text) {
        if (text == null) {
            return NONE;
        }
        String t = text.trim();
        if (t.isEmpty() || t.equalsIgnoreCase("none")) {
            return NONE;
        }
        // "+" on its own is not a valid key name, use PLUS / EQUALS instead
        String[] parts = t.split("\\+");
        List<Action> actions = new ArrayList<>();
        for (String raw : parts) {
            String p = raw.trim();
            if (p.isEmpty()) {
                throw new IllegalArgumentException("Пустая часть в привязке \"" + text + "\"");
            }
            actions.add(parseOne(p, text));
        }
        return new FlexBinding(t, actions.toArray(new Action[0]));
    }

    private static Action parseOne(String p, String whole) {
        int colon = p.indexOf(':');
        String kind = colon >= 0 ? p.substring(0, colon).trim().toLowerCase(Locale.ROOT) : "key";
        String name = (colon >= 0 ? p.substring(colon + 1) : p).trim().toUpperCase(Locale.ROOT);

        switch (kind) {
            case "key": {
                Integer vk = KEYS.get(name);
                if (vk == null) {
                    throw new IllegalArgumentException("Неизвестная клавиша \"" + name + "\" в \"" + whole + "\"");
                }
                return new Action(KEY, vk);
            }
            case "mouse": {
                Integer b = MOUSE_BUTTONS.get(name);
                if (b == null) {
                    throw new IllegalArgumentException("Неизвестная кнопка мыши \"" + name + "\"");
                }
                return new Action(MOUSE, b);
            }
            case "wheel": {
                if (name.equals("UP")) {
                    return new Action(WHEEL, 120);
                } else if (name.equals("DOWN")) {
                    return new Action(WHEEL, -120);
                }
                throw new IllegalArgumentException("Колесо: только wheel:UP или wheel:DOWN");
            }
            case "pad": {
                if (name.equals("LT")) {
                    return new Action(LT, 0);
                } else if (name.equals("RT")) {
                    return new Action(RT, 0);
                }
                Integer flag = PAD_BUTTONS.get(name);
                if (flag == null) {
                    throw new IllegalArgumentException("Неизвестная кнопка геймпада \"" + name + "\"");
                }
                return new Action(PAD, flag);
            }
            default:
                throw new IllegalArgumentException("Неизвестный тип \"" + kind + ":\" в \"" + whole + "\"");
        }
    }

    // ---- name tables ----

    static final Map<String, Integer> KEYS = new HashMap<>();
    static final Map<String, Integer> MOUSE_BUTTONS = new HashMap<>();
    static final Map<String, Integer> PAD_BUTTONS = new HashMap<>();

    static final int VK_LSHIFT = 0xA0, VK_RSHIFT = 0xA1, VK_LCONTROL = 0xA2, VK_RCONTROL = 0xA3,
            VK_LMENU = 0xA4, VK_RMENU = 0xA5, VK_LWIN = 0x5B, VK_RWIN = 0x5C;

    private static void k(int vk, String... names) {
        for (String n : names) {
            KEYS.put(n, vk);
        }
    }

    static {
        for (char c = 'A'; c <= 'Z'; c++) {
            k(c, String.valueOf(c));
        }
        for (char c = '0'; c <= '9'; c++) {
            k(c, String.valueOf(c));
            k(0x60 + (c - '0'), "NUM" + c);
        }
        for (int i = 1; i <= 24; i++) {
            k(0x6F + i, "F" + i);
        }
        k(0x1B, "ESC", "ESCAPE");
        k(0x09, "TAB");
        k(0x14, "CAPS", "CAPSLOCK");
        k(VK_LSHIFT, "SHIFT", "LSHIFT");
        k(VK_RSHIFT, "RSHIFT");
        k(VK_LCONTROL, "CTRL", "LCTRL", "CONTROL");
        k(VK_RCONTROL, "RCTRL");
        k(VK_LMENU, "ALT", "LALT");
        k(VK_RMENU, "RALT", "ALTGR");
        k(VK_LWIN, "WIN", "LWIN", "META");
        k(VK_RWIN, "RWIN");
        k(0x5D, "MENU", "APPS");
        k(0x20, "SPACE");
        k(0x0D, "ENTER", "RETURN");
        k(0x08, "BACKSPACE", "BKSP");
        k(0x2E, "DELETE", "DEL");
        k(0x2D, "INSERT", "INS");
        k(0x24, "HOME");
        k(0x23, "END");
        k(0x21, "PGUP", "PAGEUP");
        k(0x22, "PGDN", "PAGEDOWN");
        k(0x26, "UP");
        k(0x28, "DOWN");
        k(0x25, "LEFT");
        k(0x27, "RIGHT");
        k(0x2C, "PRINTSCREEN", "PRTSC");
        k(0x13, "PAUSE");
        k(0x91, "SCROLLLOCK");
        k(0x90, "NUMLOCK");
        k(0x6A, "NUMMUL");
        k(0x6B, "NUMPLUS", "NUMADD");
        k(0x6D, "NUMMINUS", "NUMSUB");
        k(0x6E, "NUMDOT");
        k(0x6F, "NUMDIV");
        k(0xBD, "MINUS");
        k(0xBB, "EQUALS", "PLUS");
        k(0xDB, "LBRACKET");
        k(0xDD, "RBRACKET");
        k(0xBA, "SEMICOLON");
        k(0xDE, "QUOTE", "APOSTROPHE");
        k(0xBC, "COMMA");
        k(0xBE, "PERIOD", "DOT");
        k(0xBF, "SLASH");
        k(0xDC, "BACKSLASH");
        k(0xC0, "TILDE", "GRAVE", "BACKQUOTE");
        k(0xAD, "MUTE");
        k(0xAE, "VOLDOWN");
        k(0xAF, "VOLUP");
        k(0xB0, "NEXTTRACK");
        k(0xB1, "PREVTRACK");
        k(0xB2, "STOPMEDIA");
        k(0xB3, "PLAYPAUSE");

        MOUSE_BUTTONS.put("LEFT", 1);
        MOUSE_BUTTONS.put("MIDDLE", 2);
        MOUSE_BUTTONS.put("RIGHT", 3);
        MOUSE_BUTTONS.put("X1", 4);
        MOUSE_BUTTONS.put("X2", 5);

        PAD_BUTTONS.put("A", 0x1000);
        PAD_BUTTONS.put("B", 0x2000);
        PAD_BUTTONS.put("X", 0x4000);
        PAD_BUTTONS.put("Y", 0x8000);
        PAD_BUTTONS.put("DPAD_UP", 0x0001);
        PAD_BUTTONS.put("DPAD_DOWN", 0x0002);
        PAD_BUTTONS.put("DPAD_LEFT", 0x0004);
        PAD_BUTTONS.put("DPAD_RIGHT", 0x0008);
        PAD_BUTTONS.put("START", 0x0010);
        PAD_BUTTONS.put("MENU", 0x0010);
        PAD_BUTTONS.put("BACK", 0x0020);
        PAD_BUTTONS.put("SELECT", 0x0020);
        PAD_BUTTONS.put("VIEW", 0x0020);
        PAD_BUTTONS.put("LS", 0x0040);
        PAD_BUTTONS.put("L3", 0x0040);
        PAD_BUTTONS.put("RS", 0x0080);
        PAD_BUTTONS.put("R3", 0x0080);
        PAD_BUTTONS.put("LB", 0x0100);
        PAD_BUTTONS.put("RB", 0x0200);
        PAD_BUTTONS.put("GUIDE", 0x0400);
        PAD_BUTTONS.put("HOME", 0x0400);
        PAD_BUTTONS.put("TOUCHPAD", 0x100000);
    }
}
