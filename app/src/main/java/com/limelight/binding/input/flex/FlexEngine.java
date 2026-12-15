package com.limelight.binding.input.flex;

import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns presses/releases of bindings into PC input. Keeps reference counts, so two
 * elements holding the same key (or the same gamepad button) only release it when both
 * are let go, and can always release everything at once.
 */
public final class FlexEngine {

    public static final int STICK_LEFT = 0;
    public static final int STICK_RIGHT = 1;

    private static final byte MOD_SHIFT = 0x01, MOD_CTRL = 0x02, MOD_ALT = 0x04, MOD_META = 0x08;

    private final FlexOutput out;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Map<Integer, Integer> keyRefs = new HashMap<>();
    private final int[] mouseRefs = new int[8];
    private final Map<Integer, Integer> padRefs = new HashMap<>();
    private int ltRefs, rtRefs;
    private byte modifiers;

    // Several elements may drive one stick (e.g. two zones); contributions are summed.
    private final Map<Object, float[]> leftStick = new HashMap<>();
    private final Map<Object, float[]> rightStick = new HashMap<>();

    private int sentButtons = 0;
    private byte sentLt, sentRt;
    private short sentLx, sentLy, sentRx, sentRy;
    private boolean padEverSent = false;

    private final Runnable retransmit = this::sendPadNow;

    public FlexEngine(FlexOutput out) {
        this.out = out;
    }

    // ---------------- bindings ----------------

    public void press(FlexBinding b) {
        if (b == null) {
            return;
        }
        for (FlexBinding.Action a : b.actions) {
            down(a);
        }
    }

    public void release(FlexBinding b) {
        if (b == null) {
            return;
        }
        for (int i = b.actions.length - 1; i >= 0; i--) {
            up(b.actions[i]);
        }
    }

    /** How long a click holds the button: games that poll input miss a 0 ms click. */
    public static final long CLICK_MS = 60;

    /** Press now, release a little later. */
    public void click(final FlexBinding b) {
        if (b == null || b.isEmpty()) {
            return;
        }
        press(b);
        handler.postDelayed(() -> release(b), CLICK_MS);
    }

    private void down(FlexBinding.Action a) {
        switch (a.type) {
            case FlexBinding.KEY: {
                int n = inc(keyRefs, a.code);
                if (n == 1) {
                    out.sendKey((short) a.code, true, modifiers);
                    modifiers |= modifierOf(a.code);
                }
                break;
            }
            case FlexBinding.MOUSE:
                if (++mouseRefs[a.code] == 1) {
                    out.sendMouseButton((byte) a.code, true);
                }
                break;
            case FlexBinding.PAD:
                if (inc(padRefs, a.code) == 1) {
                    padChanged();
                }
                break;
            case FlexBinding.LT:
                if (++ltRefs == 1) {
                    padChanged();
                }
                break;
            case FlexBinding.RT:
                if (++rtRefs == 1) {
                    padChanged();
                }
                break;
            case FlexBinding.WHEEL:
                out.sendScroll((short) a.code);
                break;
        }
    }

    private void up(FlexBinding.Action a) {
        switch (a.type) {
            case FlexBinding.KEY: {
                int n = dec(keyRefs, a.code);
                if (n == 0) {
                    modifiers &= (byte) ~modifierOf(a.code);
                    out.sendKey((short) a.code, false, modifiers);
                }
                break;
            }
            case FlexBinding.MOUSE:
                if (mouseRefs[a.code] > 0 && --mouseRefs[a.code] == 0) {
                    out.sendMouseButton((byte) a.code, false);
                }
                break;
            case FlexBinding.PAD:
                if (dec(padRefs, a.code) == 0) {
                    padChanged();
                }
                break;
            case FlexBinding.LT:
                if (ltRefs > 0 && --ltRefs == 0) {
                    padChanged();
                }
                break;
            case FlexBinding.RT:
                if (rtRefs > 0 && --rtRefs == 0) {
                    padChanged();
                }
                break;
            case FlexBinding.WHEEL:
                break;
        }
    }

    private static int inc(Map<Integer, Integer> m, int code) {
        Integer v = m.get(code);
        int n = (v == null ? 0 : v) + 1;
        m.put(code, n);
        return n;
    }

    /** Returns the new count, or -1 if the code was not held at all. */
    private static int dec(Map<Integer, Integer> m, int code) {
        Integer v = m.get(code);
        if (v == null || v <= 0) {
            return -1;
        }
        int n = v - 1;
        if (n == 0) {
            m.remove(code);
        } else {
            m.put(code, n);
        }
        return n;
    }

    private static byte modifierOf(int vk) {
        switch (vk) {
            case FlexBinding.VK_LSHIFT:
            case FlexBinding.VK_RSHIFT:
                return MOD_SHIFT;
            case FlexBinding.VK_LCONTROL:
            case FlexBinding.VK_RCONTROL:
                return MOD_CTRL;
            case FlexBinding.VK_LMENU:
            case FlexBinding.VK_RMENU:
                return MOD_ALT;
            case FlexBinding.VK_LWIN:
            case FlexBinding.VK_RWIN:
                return MOD_META;
            default:
                return 0;
        }
    }

    // ---------------- mouse ----------------

    private float mouseRemX, mouseRemY;

    /** Relative mouse motion in (possibly fractional) pixels. */
    public void moveMouse(float dx, float dy) {
        mouseRemX += dx;
        mouseRemY += dy;
        int ix = (int) mouseRemX;
        int iy = (int) mouseRemY;
        if (ix == 0 && iy == 0) {
            return;
        }
        mouseRemX -= ix;
        mouseRemY -= iy;
        while (ix != 0 || iy != 0) {
            int sx = Math.max(-32000, Math.min(32000, ix));
            int sy = Math.max(-32000, Math.min(32000, iy));
            out.sendMouseMove(sx, sy);
            ix -= sx;
            iy -= sy;
        }
    }

    /** Absolute cursor position, in input-layer coordinates. */
    public void mouseAbsolute(float viewX, float viewY) {
        out.sendMouseAbsolute(viewX, viewY);
    }

    private float scrollRem;

    /** Wheel in notches (fractions allowed), positive = up. */
    public void scroll(float notches) {
        scrollRem += notches * 120f;
        int amount = (int) scrollRem;
        if (amount != 0) {
            scrollRem -= amount;
            out.sendScroll((short) Math.max(-32000, Math.min(32000, amount)));
        }
    }

    // ---------------- gamepad sticks ----------------

    /** x, y in -1..1 with screen orientation (y positive = down). */
    public void setStick(int side, Object owner, float x, float y) {
        Map<Object, float[]> m = side == STICK_LEFT ? leftStick : rightStick;
        if (x == 0 && y == 0) {
            if (m.remove(owner) == null) {
                return;
            }
        } else {
            m.put(owner, new float[]{x, y});
        }
        padChanged();
    }

    private static short[] combine(Map<Object, float[]> m) {
        float x = 0, y = 0;
        for (float[] v : m.values()) {
            x += v[0];
            y += v[1];
        }
        x = Math.max(-1f, Math.min(1f, x));
        y = Math.max(-1f, Math.min(1f, y));
        // Moonlight/XInput: Y positive is up
        return new short[]{(short) (x * 0x7FFE), (short) (-y * 0x7FFE)};
    }

    private void padChanged() {
        handler.removeCallbacks(retransmit);
        sendPadNow();
        // Retransmit a few times so a lost "back to zero" packet can't leave a stick stuck
        handler.postDelayed(retransmit, 25);
        handler.postDelayed(retransmit, 50);
        handler.postDelayed(retransmit, 75);
    }

    private void sendPadNow() {
        int buttons = 0;
        for (Integer flag : padRefs.keySet()) {
            buttons |= flag;
        }
        short[] l = combine(leftStick);
        short[] r = combine(rightStick);
        byte lt = ltRefs > 0 ? (byte) 0xFF : 0;
        byte rt = rtRefs > 0 ? (byte) 0xFF : 0;
        sentButtons = buttons;
        sentLt = lt;
        sentRt = rt;
        sentLx = l[0];
        sentLy = l[1];
        sentRx = r[0];
        sentRy = r[1];
        padEverSent = true;
        out.sendGamepad(buttons, lt, rt, l[0], l[1], r[0], r[1]);
    }

    /** Releases every key, mouse button and gamepad input currently held. */
    public void releaseAll() {
        for (Integer vk : keyRefs.keySet().toArray(new Integer[0])) {
            keyRefs.remove(vk);
            modifiers &= (byte) ~modifierOf(vk);
            out.sendKey((short) (int) vk, false, modifiers);
        }
        modifiers = 0;
        for (int b = 0; b < mouseRefs.length; b++) {
            if (mouseRefs[b] > 0) {
                mouseRefs[b] = 0;
                out.sendMouseButton((byte) b, false);
            }
        }
        boolean hadPad = !padRefs.isEmpty() || ltRefs > 0 || rtRefs > 0
                || !leftStick.isEmpty() || !rightStick.isEmpty();
        padRefs.clear();
        ltRefs = rtRefs = 0;
        leftStick.clear();
        rightStick.clear();
        mouseRemX = mouseRemY = scrollRem = 0;
        if (hadPad || (padEverSent && (sentButtons != 0 || sentLt != 0 || sentRt != 0
                || sentLx != 0 || sentLy != 0 || sentRx != 0 || sentRy != 0))) {
            padChanged();
        }
    }
}
