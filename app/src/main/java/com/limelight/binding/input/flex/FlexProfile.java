package com.limelight.binding.input.flex;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A layout of on-screen elements. Stored as JSON:
 * <pre>
 * {
 *   "name": "Шутер",
 *   "opacity": 0.45,            // 0..1, how visible the elements are
 *   "haptics": true,            // vibrate on presses
 *   "slideBetweenButtons": true,// slide a finger from one button to another
 *   "hitScale": 1.25,           // buttons react a bit outside of their drawn circle
 *   "showHints": true,          // faint names of the touch zones
 *   "elements": [ ... ]
 * }
 * </pre>
 * Positions are fractions of the screen: x 0 = left edge, 1 = right edge; y 0 = top, 1 = bottom.
 * "size" is a diameter as a fraction of the screen height, so circles stay round.
 * Elements later in the list are on top and get touches first.
 *
 * Element types:
 * <ul>
 * <li>"stick": analog stick. With "region":[l,t,r,b] it is floating (appears under the finger
 *   anywhere in the region); otherwise it is fixed at x,y,size.
 *   "output": "keys" (up/down/left/right bindings, "diagonals"), "pad_left", "pad_right",
 *   or "mouse" (stick moves the mouse with speed "sensitivity").
 *   Optional "outerRing" (0..1) + "outer": binding held while the stick is pushed beyond it.
 *   "deadzone" 0..1, "curve" (1 linear, 2 finer near the center), "follow" (floating base
 *   follows the finger), "radius" (floating stick radius, fraction of height).</li>
 * <li>"dpad": like a "keys" stick but digital; floating with "region" or fixed.</li>
 * <li>"button": "bind", "mode": "hold" | "toggle" | "turbo" ("turboRate" presses/second).</li>
 * <li>"trackpad": "region", "output": "mouse" | "pad_left" | "pad_right" | "scroll",
 *   "sensitivity", optional "tap" binding for a short tap.</li>
 * </ul>
 */
public final class FlexProfile {

    public String name = "Профиль";
    public float opacity = 0.45f;
    public boolean haptics = true;
    public boolean slideBetweenButtons = true;
    public float hitScale = 1.25f;
    public boolean showHints = true;
    public final List<Element> elements = new ArrayList<>();

    public static final class Element {
        public String type = "button";
        public String label = "";
        public float[] region;          // floating elements / trackpads
        public float x = 0.5f, y = 0.5f, size = 0.15f;
        public String output = "keys";
        public String up = "", down = "", left = "", right = "";
        public boolean diagonals = true;
        public float deadzone = 0.15f;
        public boolean follow = true;
        public float radius = 0.14f;
        public float outerRing = 0f;
        public String outer = "";
        public float curve = 1f;
        public float sensitivity = 1f;
        public String bind = "";
        public String mode = "hold";
        public float turboRate = 10f;
        public String tap = "";

        // button: what moving the finger does while the button is held
        // "" (nothing), "mouse", "pad_left" / "pad_right" (joystick from the touch point),
        // "pad_right_swipe" (camera: stick follows finger speed), "keys" (up/down/left/right)
        public String drag = "";
        public float dragSensitivity = 1.4f;

        // radial menu
        public final List<RadialItem> items = new ArrayList<>();
        public float menuRadius = 0.30f;
        public boolean stayOpen = false;

        // Parsed bindings, filled by compile()
        FlexBinding bUp = FlexBinding.NONE, bDown = FlexBinding.NONE,
                bLeft = FlexBinding.NONE, bRight = FlexBinding.NONE,
                bOuter = FlexBinding.NONE, bBind = FlexBinding.NONE, bTap = FlexBinding.NONE;

        public boolean isFloating() {
            return region != null;
        }

        void compile(int index) {
            try {
                bUp = FlexBinding.parse(up);
                bDown = FlexBinding.parse(down);
                bLeft = FlexBinding.parse(left);
                bRight = FlexBinding.parse(right);
                bOuter = FlexBinding.parse(outer);
                bBind = FlexBinding.parse(bind);
                bTap = FlexBinding.parse(tap);
                for (int i = 0; i < items.size(); i++) {
                    RadialItem it = items.get(i);
                    try {
                        it.bBind = FlexBinding.parse(it.bind);
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException("пункт " + (i + 1) + ": " + e.getMessage());
                    }
                }
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Элемент " + (index + 1) + " (" + type + "): " + e.getMessage());
            }
            switch (type) {
                case "stick":
                case "dpad":
                case "button":
                case "trackpad":
                case "radial":
                    break;
                default:
                    throw new IllegalArgumentException("Элемент " + (index + 1) + ": неизвестный тип \"" + type + "\"");
            }
            if (type.equals("trackpad") && region == null) {
                throw new IllegalArgumentException("Элемент " + (index + 1) + ": у trackpad должна быть region");
            }
        }

        String displayLabel() {
            if (label != null && !label.isEmpty()) {
                return label;
            }
            if (type.equals("radial")) {
                return "Меню";
            }
            return bBind.shortLabel();
        }
    }

    /** One choice of a radial menu. */
    public static final class RadialItem {
        public String label = "";
        public String bind = "";
        /** "click" (press and release) or "toggle" (pressed until chosen again). */
        public String mode = "click";

        FlexBinding bBind = FlexBinding.NONE;
        boolean toggled;

        public RadialItem() {
        }

        public RadialItem(String label, String bind) {
            this.label = label;
            this.bind = bind;
        }

        String displayLabel() {
            if (label != null && !label.isEmpty()) {
                return label;
            }
            return bBind.shortLabel();
        }
    }

    /** Independent deep copy (used by the editor, so "Cancel" restores the original). */
    public FlexProfile copy() {
        try {
            return fromJson(toJson()).compile();
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    /** New elements for the editor, placed in the middle of the screen. */
    static Element newElement(String kind) {
        switch (kind) {
            case "stick_keys":
                return wasd(floatingStick(0.30f, 0.30f, 0.70f, 0.90f, "keys", "Движение"));
            case "stick_pad":
                return floatingStick(0.30f, 0.30f, 0.70f, 0.90f, "pad_left", "Стик");
            case "stick_fixed": {
                Element e = wasd(new Element());
                e.type = "stick";
                e.size = 0.28f;
                return e;
            }
            case "dpad":
                return dpad(0.5f, 0.5f, 0.26f, "UP", "DOWN", "LEFT", "RIGHT", true);
            case "mouse":
                return trackpad(0.30f, 0.20f, 0.70f, 0.80f, "mouse", 1.4f, "", "Мышь");
            case "camera":
                return trackpad(0.30f, 0.20f, 0.70f, 0.80f, "pad_right", 1f, "", "Камера");
            case "scroll":
                return trackpad(0.90f, 0.20f, 0.97f, 0.80f, "scroll", 1f, "", "");
            case "radial": {
                Element e = new Element();
                e.type = "radial";
                e.size = 0.14f;
                e.label = "Меню";
                e.items.add(new RadialItem("1", "1"));
                e.items.add(new RadialItem("2", "2"));
                e.items.add(new RadialItem("3", "3"));
                e.items.add(new RadialItem("4", "4"));
                return e;
            }
            case "fire_aim": {
                Element e = button(0.85f, 0.55f, 0.20f, "Огонь", "mouse:LEFT");
                e.drag = "mouse";
                return e;
            }
            default:
                return button(0.5f, 0.5f, 0.14f, "", "SPACE");
        }
    }

    /** Parses all bindings; throws IllegalArgumentException with a readable message. */
    public FlexProfile compile() {
        for (int i = 0; i < elements.size(); i++) {
            elements.get(i).compile(i);
        }
        return this;
    }

    // ---------------- JSON ----------------

    public static FlexProfile fromJson(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        FlexProfile p = new FlexProfile();
        p.name = o.optString("name", p.name);
        p.opacity = (float) o.optDouble("opacity", p.opacity);
        p.haptics = o.optBoolean("haptics", p.haptics);
        p.slideBetweenButtons = o.optBoolean("slideBetweenButtons", p.slideBetweenButtons);
        p.hitScale = (float) o.optDouble("hitScale", p.hitScale);
        p.showHints = o.optBoolean("showHints", p.showHints);
        JSONArray arr = o.optJSONArray("elements");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.getJSONObject(i);
                Element el = new Element();
                el.type = e.optString("type", el.type).toLowerCase(Locale.ROOT);
                el.label = e.optString("label", el.label);
                JSONArray r = e.optJSONArray("region");
                if (r != null) {
                    if (r.length() != 4) {
                        throw new JSONException("Элемент " + (i + 1) + ": region должна быть [left, top, right, bottom]");
                    }
                    el.region = new float[]{(float) r.getDouble(0), (float) r.getDouble(1),
                            (float) r.getDouble(2), (float) r.getDouble(3)};
                }
                el.x = (float) e.optDouble("x", el.x);
                el.y = (float) e.optDouble("y", el.y);
                el.size = (float) e.optDouble("size", el.size);
                el.output = e.optString("output", defaultOutput(el.type)).toLowerCase(Locale.ROOT);
                el.up = e.optString("up", el.up);
                el.down = e.optString("down", el.down);
                el.left = e.optString("left", el.left);
                el.right = e.optString("right", el.right);
                el.diagonals = e.optBoolean("diagonals", !el.type.equals("dpad"));
                el.deadzone = (float) e.optDouble("deadzone", el.type.equals("dpad") ? 0.3 : el.deadzone);
                el.follow = e.optBoolean("follow", el.follow);
                el.radius = (float) e.optDouble("radius", el.radius);
                el.outerRing = (float) e.optDouble("outerRing", el.outerRing);
                el.outer = e.optString("outer", el.outer);
                el.curve = (float) e.optDouble("curve", el.curve);
                el.sensitivity = (float) e.optDouble("sensitivity", el.sensitivity);
                el.bind = e.optString("bind", el.bind);
                el.mode = e.optString("mode", el.mode).toLowerCase(Locale.ROOT);
                el.turboRate = (float) e.optDouble("turboRate", el.turboRate);
                el.tap = e.optString("tap", el.tap);
                el.drag = e.optString("drag", el.drag).toLowerCase(Locale.ROOT);
                el.dragSensitivity = (float) e.optDouble("dragSensitivity", el.dragSensitivity);
                el.menuRadius = (float) e.optDouble("menuRadius", el.menuRadius);
                el.stayOpen = e.optBoolean("stayOpen", el.stayOpen);
                JSONArray its = e.optJSONArray("items");
                if (its != null) {
                    for (int k = 0; k < its.length(); k++) {
                        JSONObject io = its.getJSONObject(k);
                        RadialItem it = new RadialItem(io.optString("label", ""), io.optString("bind", ""));
                        it.mode = io.optString("mode", "click").toLowerCase(Locale.ROOT);
                        el.items.add(it);
                    }
                }
                p.elements.add(el);
            }
        }
        return p;
    }

    private static String defaultOutput(String type) {
        return type.equals("trackpad") ? "mouse" : "keys";
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("opacity", (double) opacity);
            o.put("haptics", haptics);
            o.put("slideBetweenButtons", slideBetweenButtons);
            o.put("hitScale", (double) hitScale);
            o.put("showHints", showHints);
            JSONArray arr = new JSONArray();
            for (Element el : elements) {
                JSONObject e = new JSONObject();
                e.put("type", el.type);
                if (!el.label.isEmpty()) e.put("label", el.label);
                if (el.region != null) {
                    JSONArray r = new JSONArray();
                    for (float v : el.region) r.put((double) v);
                    e.put("region", r);
                } else {
                    e.put("x", (double) el.x);
                    e.put("y", (double) el.y);
                    e.put("size", (double) el.size);
                }
                switch (el.type) {
                    case "button":
                        e.put("bind", el.bind);
                        e.put("mode", el.mode);
                        if (el.mode.equals("turbo")) e.put("turboRate", (double) el.turboRate);
                        if (!el.drag.isEmpty()) {
                            e.put("drag", el.drag);
                            switch (el.drag) {
                                case "mouse":
                                case "pad_right_swipe":
                                    e.put("dragSensitivity", (double) el.dragSensitivity);
                                    break;
                                case "keys":
                                    e.put("up", el.up);
                                    e.put("down", el.down);
                                    e.put("left", el.left);
                                    e.put("right", el.right);
                                    e.put("diagonals", el.diagonals);
                                    // fall through
                                default:
                                    e.put("radius", (double) el.radius);
                                    e.put("deadzone", (double) el.deadzone);
                                    break;
                            }
                        }
                        break;
                    case "radial": {
                        e.put("menuRadius", (double) el.menuRadius);
                        e.put("stayOpen", el.stayOpen);
                        JSONArray its = new JSONArray();
                        for (RadialItem it : el.items) {
                            JSONObject io = new JSONObject();
                            io.put("label", it.label);
                            io.put("bind", it.bind);
                            io.put("mode", it.mode);
                            its.put(io);
                        }
                        e.put("items", its);
                        break;
                    }
                    case "trackpad":
                        e.put("output", el.output);
                        e.put("sensitivity", (double) el.sensitivity);
                        if (!el.tap.isEmpty()) e.put("tap", el.tap);
                        break;
                    default: // stick, dpad
                        e.put("output", el.output);
                        if (el.output.equals("keys")) {
                            e.put("up", el.up);
                            e.put("down", el.down);
                            e.put("left", el.left);
                            e.put("right", el.right);
                            e.put("diagonals", el.diagonals);
                        }
                        e.put("deadzone", (double) el.deadzone);
                        if (el.type.equals("stick")) {
                            if (el.region != null) {
                                e.put("radius", (double) el.radius);
                                e.put("follow", el.follow);
                            }
                            e.put("curve", (double) el.curve);
                            if (el.output.equals("mouse")) e.put("sensitivity", (double) el.sensitivity);
                            if (el.outerRing > 0) {
                                e.put("outerRing", (double) el.outerRing);
                                e.put("outer", el.outer);
                            }
                        }
                        break;
                }
                arr.put(e);
            }
            o.put("elements", arr);
            return o.toString(2);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    // ---------------- built-in presets ----------------

    private static Element floatingStick(float l, float t, float r, float b, String output, String label) {
        Element e = new Element();
        e.type = "stick";
        e.region = new float[]{l, t, r, b};
        e.output = output;
        e.label = label;
        return e;
    }

    private static Element wasd(Element e) {
        e.up = "W";
        e.down = "S";
        e.left = "A";
        e.right = "D";
        e.deadzone = 0.2f;
        return e;
    }

    private static Element trackpad(float l, float t, float r, float b, String output, float sens, String tap, String label) {
        Element e = new Element();
        e.type = "trackpad";
        e.region = new float[]{l, t, r, b};
        e.output = output;
        e.sensitivity = sens;
        e.tap = tap;
        e.label = label;
        return e;
    }

    private static Element button(float x, float y, float size, String label, String bind, String mode) {
        Element e = new Element();
        e.type = "button";
        e.x = x;
        e.y = y;
        e.size = size;
        e.label = label;
        e.bind = bind;
        e.mode = mode;
        return e;
    }

    private static Element button(float x, float y, float size, String label, String bind) {
        return button(x, y, size, label, bind, "hold");
    }

    private static Element dpad(float x, float y, float size, String up, String down, String left, String right, boolean diagonals) {
        Element e = new Element();
        e.type = "dpad";
        e.x = x;
        e.y = y;
        e.size = size;
        e.up = up;
        e.down = down;
        e.left = left;
        e.right = right;
        e.diagonals = diagonals;
        e.deadzone = 0.3f;
        return e;
    }

    /** Holds the key and moves the mouse with the same finger. */
    private static Element aimButton(float x, float y, float size, String label, String bind) {
        Element e = button(x, y, size, label, bind);
        e.drag = "mouse";
        return e;
    }

    private static RadialItem item(String label, String bind, String mode) {
        RadialItem it = new RadialItem(label, bind);
        it.mode = mode;
        return it;
    }

    private static Element radial(float x, float y, float size, String label, RadialItem... items) {
        Element e = new Element();
        e.type = "radial";
        e.x = x;
        e.y = y;
        e.size = size;
        e.label = label;
        e.menuRadius = 0.32f;
        for (RadialItem it : items) {
            e.items.add(it);
        }
        return e;
    }

    private static Element menuRadius(float radius, Element menu) {
        menu.menuRadius = radius;
        return menu;
    }

    private static FlexProfile named(String name) {
        FlexProfile p = new FlexProfile();
        p.name = name;
        return p;
    }

    public static List<FlexProfile> presets() {
        List<FlexProfile> list = new ArrayList<>();

        // 1. Shooter: WASD on a floating stick, mouse-look on the right half
        FlexProfile s = named("Шутер (WASD + мышь)");
        s.elements.add(wasd(floatingStick(0f, 0.18f, 0.45f, 1f, "keys", "Движение")));
        s.elements.add(trackpad(0.45f, 0f, 1f, 1f, "mouse", 1.4f, "", "Обзор"));
        s.elements.add(button(0.90f, 0.50f, 0.20f, "Огонь", "mouse:LEFT"));
        s.elements.add(button(0.74f, 0.58f, 0.14f, "Прицел", "mouse:RIGHT"));
        s.elements.add(button(0.82f, 0.85f, 0.15f, "Прыжок", "SPACE"));
        s.elements.add(button(0.94f, 0.84f, 0.13f, "Присед", "LCTRL", "toggle"));
        s.elements.add(button(0.66f, 0.85f, 0.12f, "R", "R"));
        s.elements.add(button(0.64f, 0.36f, 0.11f, "E", "E"));
        s.elements.add(button(0.78f, 0.28f, 0.11f, "G", "G"));
        s.elements.add(button(0.11f, 0.08f, 0.09f, "Esc", "ESC"));
        s.elements.add(button(0.18f, 0.08f, 0.09f, "Tab", "TAB"));
        s.elements.add(button(0.25f, 0.08f, 0.09f, "Q", "Q"));
        s.elements.add(button(0.33f, 0.08f, 0.10f, "Бег", "LSHIFT", "toggle"));
        s.elements.add(button(0.45f, 0.08f, 0.09f, "1", "1"));
        s.elements.add(button(0.52f, 0.08f, 0.09f, "2", "2"));
        s.elements.add(button(0.59f, 0.08f, 0.09f, "3", "3"));
        list.add(s);

        // 2. Gamepad with Steam Link-like floating sticks
        FlexProfile g = named("Геймпад (плавающие стики)");
        Element ls = floatingStick(0f, 0.2f, 0.5f, 1f, "pad_left", "Левый стик");
        ls.deadzone = 0.1f;
        g.elements.add(ls);
        Element rs = floatingStick(0.5f, 0.2f, 1f, 1f, "pad_right", "Правый стик");
        rs.deadzone = 0.1f;
        g.elements.add(rs);
        g.elements.add(dpad(0.12f, 0.42f, 0.24f, "pad:DPAD_UP", "pad:DPAD_DOWN", "pad:DPAD_LEFT", "pad:DPAD_RIGHT", false));
        g.elements.add(button(0.86f, 0.78f, 0.14f, "A", "pad:A"));
        g.elements.add(button(0.94f, 0.62f, 0.14f, "B", "pad:B"));
        g.elements.add(button(0.78f, 0.62f, 0.14f, "X", "pad:X"));
        g.elements.add(button(0.86f, 0.46f, 0.14f, "Y", "pad:Y"));
        g.elements.add(button(0.13f, 0.10f, 0.13f, "LB", "pad:LB"));
        g.elements.add(button(0.25f, 0.10f, 0.13f, "LT", "pad:LT"));
        g.elements.add(button(0.87f, 0.10f, 0.13f, "RB", "pad:RB"));
        g.elements.add(button(0.75f, 0.10f, 0.13f, "RT", "pad:RT"));
        g.elements.add(button(0.42f, 0.08f, 0.09f, "Back", "pad:BACK"));
        g.elements.add(button(0.50f, 0.08f, 0.09f, "Home", "pad:GUIDE"));
        g.elements.add(button(0.58f, 0.08f, 0.09f, "Start", "pad:START"));
        g.elements.add(button(0.36f, 0.90f, 0.10f, "L3", "pad:LS"));
        g.elements.add(button(0.64f, 0.90f, 0.10f, "R3", "pad:RS"));
        list.add(g);

        // 3. Action / RPG
        FlexProfile a = named("Экшен / RPG");
        a.elements.add(wasd(floatingStick(0f, 0.18f, 0.45f, 1f, "keys", "Движение")));
        a.elements.add(trackpad(0.45f, 0f, 1f, 1f, "mouse", 1.2f, "", "Камера"));
        a.elements.add(button(0.88f, 0.52f, 0.20f, "Атака", "mouse:LEFT"));
        a.elements.add(button(0.72f, 0.58f, 0.14f, "Блок", "mouse:RIGHT"));
        a.elements.add(button(0.82f, 0.85f, 0.15f, "Уклон", "SPACE"));
        a.elements.add(button(0.94f, 0.84f, 0.12f, "Бег", "LSHIFT"));
        a.elements.add(button(0.66f, 0.85f, 0.12f, "E", "E"));
        a.elements.add(button(0.64f, 0.34f, 0.11f, "Q", "Q"));
        a.elements.add(button(0.77f, 0.27f, 0.11f, "F", "F"));
        a.elements.add(button(0.90f, 0.25f, 0.11f, "R", "R"));
        a.elements.add(button(0.11f, 0.08f, 0.09f, "Esc", "ESC"));
        a.elements.add(button(0.18f, 0.08f, 0.09f, "Tab", "TAB"));
        a.elements.add(button(0.25f, 0.08f, 0.09f, "I", "I"));
        a.elements.add(button(0.32f, 0.08f, 0.09f, "M", "M"));
        a.elements.add(button(0.42f, 0.08f, 0.09f, "1", "1"));
        a.elements.add(button(0.49f, 0.08f, 0.09f, "2", "2"));
        a.elements.add(button(0.56f, 0.08f, 0.09f, "3", "3"));
        a.elements.add(button(0.63f, 0.08f, 0.09f, "4", "4"));
        list.add(a);

        // 4. Strategy: the whole screen is a trackpad, tap = left click
        FlexProfile t = named("Стратегия (мышь)");
        t.elements.add(trackpad(0f, 0f, 1f, 1f, "mouse", 1.5f, "mouse:LEFT", ""));
        t.elements.add(dpad(0.11f, 0.55f, 0.26f, "UP", "DOWN", "LEFT", "RIGHT", true));
        t.elements.add(button(0.92f, 0.80f, 0.16f, "ЛКМ", "mouse:LEFT"));
        t.elements.add(button(0.79f, 0.88f, 0.13f, "ПКМ", "mouse:RIGHT"));
        t.elements.add(button(0.95f, 0.42f, 0.10f, "▲", "wheel:UP", "turbo"));
        t.elements.add(button(0.95f, 0.56f, 0.10f, "▼", "wheel:DOWN", "turbo"));
        t.elements.add(button(0.06f, 0.90f, 0.12f, "Shift", "LSHIFT"));
        t.elements.add(button(0.17f, 0.90f, 0.12f, "Ctrl", "LCTRL"));
        t.elements.add(button(0.28f, 0.90f, 0.12f, "Пробел", "SPACE"));
        t.elements.add(button(0.11f, 0.08f, 0.09f, "Esc", "ESC"));
        for (int i = 1; i <= 6; i++) {
            t.elements.add(button(0.30f + (i - 1) * 0.07f, 0.08f, 0.09f, String.valueOf(i), String.valueOf(i)));
        }
        list.add(t);

        // 5. Racing
        FlexProfile r = named("Гонки");
        Element steer = floatingStick(0f, 0.2f, 0.5f, 1f, "pad_left", "Руль");
        steer.deadzone = 0.05f;
        steer.curve = 1.5f;
        r.elements.add(steer);
        r.elements.add(button(0.90f, 0.70f, 0.24f, "Газ", "pad:RT"));
        r.elements.add(button(0.71f, 0.80f, 0.19f, "Тормоз", "pad:LT"));
        r.elements.add(button(0.78f, 0.34f, 0.11f, "X", "pad:X"));
        r.elements.add(button(0.86f, 0.24f, 0.11f, "Y", "pad:Y"));
        r.elements.add(button(0.94f, 0.34f, 0.11f, "B", "pad:B"));
        r.elements.add(button(0.86f, 0.44f, 0.11f, "A", "pad:A"));
        r.elements.add(button(0.13f, 0.10f, 0.12f, "LB", "pad:LB"));
        r.elements.add(button(0.25f, 0.10f, 0.12f, "RB", "pad:RB"));
        r.elements.add(button(0.42f, 0.08f, 0.09f, "Back", "pad:BACK"));
        r.elements.add(button(0.58f, 0.08f, 0.09f, "Start", "pad:START"));
        list.add(r);

        // 6. Desktop: mouse and handy shortcuts
        FlexProfile d = named("Рабочий стол");
        d.showHints = false;
        d.elements.add(trackpad(0f, 0f, 1f, 1f, "mouse", 1.6f, "mouse:LEFT", ""));
        d.elements.add(trackpad(0.965f, 0.2f, 1f, 0.75f, "scroll", 1f, "", ""));
        d.elements.add(button(0.91f, 0.84f, 0.16f, "ЛКМ", "mouse:LEFT"));
        d.elements.add(button(0.78f, 0.89f, 0.12f, "ПКМ", "mouse:RIGHT"));
        d.elements.add(button(0.05f, 0.89f, 0.11f, "Копир.", "LCTRL+C"));
        d.elements.add(button(0.14f, 0.89f, 0.11f, "Встав.", "LCTRL+V"));
        d.elements.add(button(0.23f, 0.89f, 0.11f, "Отмена", "LCTRL+Z"));
        d.elements.add(button(0.32f, 0.89f, 0.11f, "Enter", "ENTER"));
        d.elements.add(button(0.41f, 0.89f, 0.11f, "⌫", "BACKSPACE", "turbo"));
        d.elements.add(button(0.11f, 0.08f, 0.09f, "Esc", "ESC"));
        d.elements.add(button(0.18f, 0.08f, 0.09f, "Win", "LWIN"));
        d.elements.add(button(0.26f, 0.08f, 0.10f, "Alt+Tab", "LALT+TAB"));
        d.elements.add(button(0.34f, 0.08f, 0.09f, "Win+D", "LWIN+D"));
        list.add(d);

        // 7. Dota 2: cursor in the middle, abilities are "hold = aim, lift = cast"
        FlexProfile o = named("Dota 2");
        o.opacity = 0.5f;
        o.hitScale = 1.1f;
        o.slideBetweenButtons = false;
        o.elements.add(trackpad(0f, 0f, 1f, 1f, "mouse", 1.6f, "mouse:RIGHT", ""));
        Element cam = floatingStick(0f, 0.22f, 0.19f, 0.70f, "keys", "Камера");
        cam.up = "UP";
        cam.down = "DOWN";
        cam.left = "LEFT";
        cam.right = "RIGHT";
        cam.deadzone = 0.25f;
        cam.radius = 0.12f;
        o.elements.add(cam);
        o.elements.add(aimButton(0.945f, 0.8f, 0.17f, "R", "R"));
        o.elements.add(aimButton(0.86f, 0.88f, 0.145f, "Q", "Q"));
        o.elements.add(aimButton(0.863f, 0.68f, 0.145f, "W", "W"));
        o.elements.add(aimButton(0.945f, 0.59f, 0.145f, "E", "E"));
        o.elements.add(aimButton(0.875f, 0.49f, 0.12f, "D", "D"));
        o.elements.add(aimButton(0.95f, 0.41f, 0.12f, "F", "F"));
        o.elements.add(aimButton(0.785f, 0.8f, 0.115f, "1", "Z"));
        o.elements.add(aimButton(0.79f, 0.62f, 0.115f, "2", "X"));
        o.elements.add(aimButton(0.805f, 0.45f, 0.115f, "3", "C"));
        o.elements.add(aimButton(0.265f, 0.84f, 0.16f, "ЛКМ", "mouse:LEFT"));
        o.elements.add(button(0.18f, 0.84f, 0.135f, "Атака", "A"));
        o.elements.add(radial(0.245f, 0.62f, 0.14f, "Вещи", item("1", "Z", "click"), item("2", "X", "click"), item("3", "C", "click"), item("4", "V", "click"), item("5", "B", "click"), item("6", "N", "click"), item("Нейтр.", "G", "click"), item("ТП", "T", "click")));
        o.elements.add(button(0.11f, 0.08f, 0.1f, "Герой", "F1"));
        o.elements.add(button(0.17f, 0.08f, 0.1f, "Лавка", "F4"));
        o.elements.add(button(0.23f, 0.08f, 0.1f, "Курьер", "F3"));
        o.elements.add(button(0.77f, 0.08f, 0.1f, "Счёт", "TILDE"));
        o.elements.add(radial(0.83f, 0.08f, 0.11f, "Прокач.", item("Q", "LCTRL+Q", "click"), item("W", "LCTRL+W", "click"), item("E", "LCTRL+E", "click"), item("R", "LCTRL+R", "click"), item("D", "LCTRL+D", "click"), item("F", "LCTRL+F", "click")));
        o.elements.add(radial(0.888f, 0.08f, 0.11f, "Ещё", item("Стоп", "S", "click"), item("Держать", "H", "click"), item("Alt", "LALT", "toggle"), item("Shift", "LSHIFT", "toggle"), item("Чат", "ENTER", "click"), item("Esc", "ESC", "click")));
        list.add(o);

        // 8. Hearts of Iron IV: tap = left click, hold and move = selection box
        FlexProfile h = named("Hearts of Iron IV");
        h.opacity = 0.5f;
        h.hitScale = 1.1f;
        h.slideBetweenButtons = false;
        h.elements.add(trackpad(0f, 0f, 1f, 1f, "mouse", 1.6f, "mouse:LEFT", ""));
        Element pan = floatingStick(0f, 0.22f, 0.17f, 0.70f, "keys", "Карта");
        pan.up = "UP";
        pan.down = "DOWN";
        pan.left = "LEFT";
        pan.right = "RIGHT";
        pan.deadzone = 0.25f;
        pan.radius = 0.12f;
        h.elements.add(pan);
        h.elements.add(aimButton(0.07f, 0.84f, 0.17f, "ПКМ", "mouse:RIGHT"));
        h.elements.add(button(0.158f, 0.87f, 0.13f, "Shift", "LSHIFT"));
        h.elements.add(button(0.232f, 0.87f, 0.13f, "Ctrl", "LCTRL"));
        h.elements.add(menuRadius(0.45f, radial(0.222f, 0.64f, 0.15f, "Страна",
                item("Правит.", "Q", "click"),
                item("Решения", "LSHIFT+Q", "click"),
                item("Наука", "W", "click"),
                item("Разведка", "LSHIFT+W", "click"),
                item("Рынок", "E", "click"),
                item("Офицеры", "LSHIFT+E", "click"),
                item("Торговля", "R", "click"),
                item("Стройка", "T", "click"),
                item("Произв.", "Y", "click"),
                item("Призыв", "U", "click"),
                item("Снабж.", "I", "click"))));
        h.elements.add(menuRadius(0.38f, radial(0.222f, 0.42f, 0.15f, "Планы",
                item("Фронт", "Z", "click"),
                item("Наступл.", "X", "click"),
                item("Клин", "LSHIFT+X", "click"),
                item("Отход", "C", "click"),
                item("Гарнизон", "V", "click"),
                item("Правка", "LALT", "toggle"),
                item("Снять", "LCTRL+H", "click"),
                item("Удалить", "DELETE", "click"))));
        h.elements.add(button(0.94f, 0.84f, 0.18f, "Пауза", "SPACE"));
        h.elements.add(button(0.855f, 0.74f, 0.115f, "Быстрее", "NUMPLUS"));
        h.elements.add(button(0.855f, 0.9f, 0.115f, "Медл.", "NUMMINUS"));
        h.elements.add(button(0.87f, 0.56f, 0.12f, "Дальше", "wheel:DOWN", "turbo"));
        h.elements.add(button(0.87f, 0.4f, 0.12f, "Ближе", "wheel:UP", "turbo"));
        h.elements.add(menuRadius(0.38f, radial(0.945f, 0.61f, 0.14f, "Войска",
                item("Стоп", "H", "click"),
                item("Половина", "S", "click"),
                item("Перебр.", "B", "click"),
                item("Учения", "K", "click"),
                item("До конца", "LSHIFT+K", "click"),
                item("Дивизии", "O", "click"),
                item("Флот", "P", "click"),
                item("Авиация", "L", "click"))));
        h.elements.add(menuRadius(0.42f, radial(0.945f, 0.42f, 0.14f, "Группы",
                item("1", "1", "click"),
                item("2", "2", "click"),
                item("3", "3", "click"),
                item("4", "4", "click"),
                item("5", "5", "click"),
                item("Зап. 1", "LCTRL+1", "click"),
                item("Зап. 2", "LCTRL+2", "click"),
                item("Зап. 3", "LCTRL+3", "click"),
                item("Зап. 4", "LCTRL+4", "click"),
                item("Зап. 5", "LCTRL+5", "click"))));
        h.elements.add(menuRadius(0.42f, radial(0.945f, 0.24f, 0.12f, "Авиа",
                item("Превосх.", "Z", "click"),
                item("Штурмов.", "X", "click"),
                item("Перехват", "C", "click"),
                item("Стратег.", "V", "click"),
                item("Корабли", "B", "click"),
                item("Порты", "J", "click"),
                item("Снабж.", "LCTRL+R", "click"),
                item("Новое", "N", "click"),
                item("Слить", "G", "click"),
                item("Раздел.", "D", "click"))));
        h.elements.add(menuRadius(0.42f, radial(0.88f, 0.24f, 0.12f, "Флот",
                item("Патруль", "Z", "click"),
                item("Удар", "X", "click"),
                item("Рейды", "C", "click"),
                item("Конвой", "V", "click"),
                item("Мины", "B", "click"),
                item("Тралить", "LSHIFT+B", "click"),
                item("Десант", "A", "click"),
                item("В порт", "H", "click"),
                item("Слить", "G", "click"),
                item("Раздел.", "D", "click"))));
        h.elements.add(menuRadius(0.42f, radial(0.815f, 0.24f, 0.12f, "Режим",
                item("Обычный", "F1", "click"),
                item("Флот", "F2", "click"),
                item("Авиация", "F3", "click"),
                item("Снабж.", "F4", "click"),
                item("Рельеф", "F5", "click"),
                item("Сопрот.", "F6", "click"),
                item("Ресурсы", "F8", "click"),
                item("Инфрастр.", "F9", "click"),
                item("Альянсы", "F10", "click"),
                item("Все", "LCTRL+F1", "click"))));
        h.elements.add(button(0.11f, 0.1f, 0.1f, "Esc", "ESC"));
        h.elements.add(button(0.17f, 0.1f, 0.1f, "Найти", "F"));
        h.elements.add(button(0.23f, 0.1f, 0.1f, "Столица", "BACKSPACE"));
        list.add(h);


        for (FlexProfile p : list) {
            p.compile();
        }
        return list;
    }
}
