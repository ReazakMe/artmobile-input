package com.limelight.binding.input.flex;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * One full-screen view that owns every finger and decides by itself which element a
 * finger belongs to. Unlike the classic on-screen controls (one Android View per button),
 * this allows floating sticks that appear under the finger, sliding between buttons and
 * touch areas larger than the drawn buttons.
 */
public class FlexInputView extends View {

    private static final int TICK_MS = 8;

    private final FlexEngine engine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;

    private FlexProfile profile;
    private final List<Live> lives = new ArrayList<>();
    private final SparseArray<Ptr> pointers = new SparseArray<>();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private static final int DIR_UP = 1, DIR_DOWN = 2, DIR_LEFT = 4, DIR_RIGHT = 8;
    private static final float DIAG = 0.383f; // sin(22.5°): 8 equal sectors

    /** Runtime state of one profile element. */
    private final class Live {
        final FlexProfile.Element el;
        final boolean isButton, isStick, isDpad, isTrackpad, isRadial;

        float cx, cy, r;           // fixed geometry in px
        final RectF region = new RectF();

        // button
        int pressCount;
        boolean toggled;
        boolean turboDown;
        Runnable turbo;

        // stick / dpad / trackpad
        Ptr owner;
        float baseX, baseY, knobX, knobY;
        int dirMask;
        boolean outerHeld;
        float mouseVx, mouseVy;    // stick -> mouse speed (-1..1)
        float accX, accY;          // trackpad -> stick: finger travel since last tick
        float padX, padY;

        // radial menu
        boolean menuOpen;
        float menuX, menuY;
        int hovered = -1;
        Ptr menuPtr;               // finger holding the menu open; null = open until a tap

        Live(FlexProfile.Element el) {
            this.el = el;
            isButton = el.type.equals("button");
            isStick = el.type.equals("stick");
            isDpad = el.type.equals("dpad");
            isTrackpad = el.type.equals("trackpad");
            isRadial = el.type.equals("radial");
        }

        boolean pressedLook() {
            if (isRadial) {
                return menuOpen;
            }
            if (isButton) {
                return el.mode.equals("toggle") ? toggled : pressCount > 0;
            }
            return owner != null;
        }
    }

    private static final int KIND_ELEMENT = 0, KIND_MENU = 1, KIND_KEYBOARD = 2, KIND_MOUSE = 3, KIND_SCROLL = 4,
            KIND_RADIAL_TAP = 5;

    private static final class Ptr {
        int id;
        int kind = KIND_ELEMENT;
        Live live;
        float lastX, lastY;
        long downTime;
        float travel;
        boolean dragging;      // mouse: left button held
        boolean rightClicked;  // mouse: a right click was already done
        boolean moving;        // mouse: finger moved far enough to move the cursor
        float pendX, pendY;    // mouse: movement held back until it is a real move
        FlexBinding tap = FlexBinding.NONE;
        float sens = 1f;
        boolean canDrag;
        boolean armed;         // mouse: held still long enough, the next move starts a drag
        float armX, armY;
    }

    // ---------------- system buttons and mouse over the controls ----------------

    /** Always-visible corner buttons, like in Steam Link. */
    public interface HostListener {
        void onMenuButton();

        void onKeyboardButton();
    }

    public static final int MOUSE_OFF = 0, MOUSE_TRACKPAD = 1, MOUSE_DIRECT = 2;

    private static final FlexBinding LMB = FlexBinding.parse("mouse:LEFT");
    private static final FlexBinding RMB = FlexBinding.parse("mouse:RIGHT");

    private HostListener host;
    private boolean systemButtons = true;
    private boolean controlsOn = true;
    private int mouseMode = MOUSE_OFF;
    private float mouseSpeed = 1.5f;
    private float opacityOverride = -1f;
    private final RectF menuRect = new RectF();
    private final RectF keyboardRect = new RectF();
    public static final int LONG_PRESS_DRAG = 0, LONG_PRESS_RIGHT_CLICK = 1;

    private static final long MOUSE_TAP_MS = 350;
    private static final long MOUSE_LONG_PRESS_MS = 400;
    private static final float MOUSE_SLOP_DP = 20f;
    private static final float MOVE_START_DP = 10f;

    private int longPressAction = LONG_PRESS_DRAG;

    /** What holding a finger still on the mouse area does: drag (left button) or right click. */
    public void setLongPressAction(int action) {
        longPressAction = action;
    }

    public FlexEngine engine() {
        return engine;
    }

    private Ptr mousePtr;
    private long lastMouseTapUp;
    private float lastTapX, lastTapY;
    private Runnable longPress;

    public void setHostListener(HostListener l) {
        host = l;
    }

    public void setSystemButtonsVisible(boolean visible) {
        systemButtons = visible;
        invalidate();
    }

    /** Touch controls of the profile on/off; the corner buttons and the mouse stay. */
    public void setControlsOn(boolean on) {
        if (!on) {
            releaseAll();
        }
        controlsOn = on;
        invalidate();
    }

    public boolean isControlsOn() {
        return controlsOn;
    }

    /** Mouse on touches that don't hit any element: off, trackpad or direct touch. */
    public void setMouseMode(int mode) {
        releaseAll();
        mouseMode = mode;
    }

    public int getMouseMode() {
        return mouseMode;
    }

    public void setMouseSpeed(float speed) {
        mouseSpeed = speed;
    }

    /** Overrides the profile's opacity (0..1); a negative value uses the profile's own. */
    public void setOpacityOverride(float opacity) {
        opacityOverride = opacity;
        invalidate();
    }

    public FlexInputView(Context context, FlexEngine engine) {
        super(context);
        this.engine = engine;
        this.density = context.getResources().getDisplayMetrics().density;
        setFocusable(false);
        setHapticFeedbackEnabled(true);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2f * density);
        fill.setStyle(Paint.Style.FILL);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Don't wait for vsync before delivering touches: lower input latency
            requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER);
        }
    }

    public FlexProfile getProfile() {
        return profile;
    }

    public void setProfile(FlexProfile p) {
        releaseAll();
        profile = p;
        lives.clear();
        for (FlexProfile.Element el : p.elements) {
            lives.add(new Live(el));
        }
        layoutLives(getWidth(), getHeight());
        invalidate();
    }

    // ---------------- geometry ----------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        releaseAll();
        layoutLives(w, h);
    }

    private void layoutLives(int w, int h) {
        float s = 46f * density, m = 10f * density;
        menuRect.set(m, m, m + s, m + s);
        keyboardRect.set(w - m - s, m, w - m, m + s);
        for (Live l : lives) {
            FlexProfile.Element e = l.el;
            l.cx = e.x * w;
            l.cy = e.y * h;
            l.r = e.size * h / 2f;
            if (e.region != null) {
                l.region.set(e.region[0] * w, e.region[1] * h, e.region[2] * w, e.region[3] * h);
            }
        }
    }

    private float stickRadius(Live l) {
        return l.el.isFloating() ? Math.max(8f * density, l.el.radius * getHeight()) : l.r;
    }

    private Live hitTest(float x, float y) {
        if (!controlsOn) {
            return null;
        }
        float hs = profile != null ? Math.max(1f, profile.hitScale) : 1f;
        for (int i = lives.size() - 1; i >= 0; i--) {
            Live l = lives.get(i);
            if (l.isButton || l.isRadial) {
                if (dist(x, y, l.cx, l.cy) <= l.r * hs) {
                    return l;
                }
            } else if (l.owner == null) {
                if (l.el.isFloating()) {
                    if (l.region.contains(x, y)) {
                        return l;
                    }
                } else if (dist(x, y, l.cx, l.cy) <= l.r * hs) {
                    return l;
                }
            }
        }
        return null;
    }

    private Live hitButton(float x, float y, Live except) {
        float hs = Math.max(1f, profile.hitScale);
        for (int i = lives.size() - 1; i >= 0; i--) {
            Live l = lives.get(i);
            if (l.isButton && l != except && dist(x, y, l.cx, l.cy) <= l.r * hs) {
                return l;
            }
        }
        return null;
    }

    private static float dist(float x1, float y1, float x2, float y2) {
        return (float) Math.hypot(x1 - x2, y1 - y2);
    }

    // ---------------- touch ----------------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (profile == null) {
            return false;
        }
        if (editMode) {
            return onEditTouch(e);
        }
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && !controlsOn && mouseMode == MOUSE_OFF
                && systemButtonAt(e.getX(), e.getY()) == 0) {
            // Nothing of ours here: let Artemis handle the touch as usual
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int i = e.getActionIndex();
                pointerDown(e.getPointerId(i), e.getX(i), e.getY(i), e.getEventTime());
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    pointerMove(e.getPointerId(i), e.getX(i), e.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int i = e.getActionIndex();
                pointerMove(e.getPointerId(i), e.getX(i), e.getY(i));
                pointerUp(e.getPointerId(i), e.getEventTime());
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
        }
        return true;
    }

    private int systemButtonAt(float x, float y) {
        if (!systemButtons) {
            return 0;
        }
        float slop = 8f * density;
        if (x >= menuRect.left - slop && x <= menuRect.right + slop && y >= menuRect.top - slop && y <= menuRect.bottom + slop) {
            return KIND_MENU;
        }
        if (x >= keyboardRect.left - slop && x <= keyboardRect.right + slop && y >= keyboardRect.top - slop && y <= keyboardRect.bottom + slop) {
            return KIND_KEYBOARD;
        }
        return 0;
    }

    private void pointerDown(int id, float x, float y, long time) {
        int sys = systemButtonAt(x, y);
        if (sys != 0) {
            Ptr p = new Ptr();
            p.id = id;
            p.kind = sys;
            p.lastX = x;
            p.lastY = y;
            p.downTime = time;
            pointers.put(id, p);
            invalidate();
            return;
        }
        Live waiting = waitingRadial();
        if (waiting != null) {
            Ptr p = new Ptr();
            p.id = id;
            p.kind = KIND_RADIAL_TAP;
            p.live = waiting;
            p.lastX = x;
            p.lastY = y;
            p.downTime = time;
            pointers.put(id, p);
            int idx = radialIndex(waiting, x, y, true);
            waiting.hovered = idx >= 0 ? idx : -1;
            invalidate();
            return;
        }
        Live l = hitTest(x, y);
        if (l == null) {
            if (mousePtr != null) {
                secondFingerDown(id, x, y, time);
            } else if (mouseMode != MOUSE_OFF) {
                mouseDown(id, x, y, time, null);
            }
            return;
        }
        if (l.isTrackpad && l.el.output.equals("mouse") && !l.el.bTap.isEmpty()) {
            // a mouse area of the profile with clicks: same gestures as the mouse mode
            mouseDown(id, x, y, time, l);
            invalidate();
            return;
        }
        Ptr p = new Ptr();
        p.id = id;
        p.live = l;
        p.lastX = x;
        p.lastY = y;
        p.downTime = time;
        pointers.put(id, p);

        if (l.isRadial) {
            l.baseX = x;
            l.baseY = y;
            openRadial(l, p);
        } else if (l.isButton) {
            if (!l.el.drag.isEmpty() && l.owner == null) {
                // this finger also steers: mouse, stick or keys while the button is held
                l.owner = p;
                l.baseX = x;
                l.baseY = y;
                l.accX = l.accY = l.padX = l.padY = 0;
                if (l.el.drag.equals("pad_right_swipe")) {
                    startTicking();
                }
            }
            pressButton(l);
        } else if (l.isStick || l.isDpad) {
            l.owner = p;
            if (l.el.isFloating()) {
                l.baseX = x;
                l.baseY = y;
            } else {
                l.baseX = l.cx;
                l.baseY = l.cy;
            }
            updateStick(l, x, y);
        } else if (l.isTrackpad) {
            l.owner = p;
            l.accX = l.accY = 0;
            l.padX = l.padY = 0;
            if (l.el.output.startsWith("pad")) {
                startTicking();
            }
        }
        invalidate();
    }

    private void pointerMove(int id, float x, float y) {
        Ptr p = pointers.get(id);
        if (p == null) {
            return;
        }
        float dx = x - p.lastX;
        float dy = y - p.lastY;
        p.travel += (float) Math.hypot(dx, dy);
        if (p.kind != KIND_ELEMENT) {
            if (p.kind == KIND_MOUSE) {
                mouseMove(p, x, y, dx, dy);
            } else if (p.kind == KIND_RADIAL_TAP) {
                int idx = radialIndex(p.live, x, y, true);
                setHovered(p.live, idx >= 0 ? idx : -1);
            } else if (p.kind == KIND_SCROLL) {
                if (p.moving || p.travel > MOUSE_SLOP_DP * density / 2f) {
                    p.moving = true;
                    engine.scroll(-dy / (40f * density));
                }
            }
            p.lastX = x;
            p.lastY = y;
            return;
        }
        Live l = p.live;

        if (l.isRadial) {
            // Near an edge the menu opens beside its button, so the finger may already be over
            // a choice: a plain tap must not pick it, only a finger that really slides does
            if (l.menuPtr == p && (l.hovered >= 0
                    || dist(x, y, l.baseX, l.baseY) > MOUSE_SLOP_DP * density)) {
                setHovered(l, radialIndex(l, x, y, false));
            }
        } else if (l.isButton && !l.el.drag.isEmpty()) {
            if (l.owner == p) {
                buttonDrag(l, x, y, dx, dy);
            }
        } else if (l.isButton) {
            boolean slides = profile.slideBetweenButtons && !l.el.mode.equals("toggle");
            if (slides && dist(x, y, l.cx, l.cy) > l.r * Math.max(1f, profile.hitScale)) {
                Live other = hitButton(x, y, l);
                if (other != null && !other.el.mode.equals("toggle")) {
                    releaseButton(l);
                    pressButton(other);
                    p.live = other;
                    invalidate();
                }
            }
        } else if (l.isStick || l.isDpad) {
            updateStick(l, x, y);
        } else if (l.isTrackpad) {
            float s = l.el.sensitivity;
            switch (l.el.output) {
                case "mouse":
                    engine.moveMouse(dx * s, dy * s);
                    break;
                case "scroll":
                    // 40dp of finger travel = one wheel notch; finger up = scroll up
                    engine.scroll(-dy * s / (40f * density));
                    break;
                default:
                    l.accX += dx;
                    l.accY += dy;
                    break;
            }
        }
        p.lastX = x;
        p.lastY = y;
    }

    private void pointerUp(int id, long time) {
        Ptr p = pointers.get(id);
        if (p == null) {
            return;
        }
        pointers.remove(id);
        if (p.kind != KIND_ELEMENT) {
            systemOrMouseUp(p, time);
            invalidate();
            return;
        }
        Live l = p.live;
        if (l.isRadial) {
            radialUp(l, p, time);
        } else if (l.isButton) {
            if (l.owner == p) {
                endButtonDrag(l);
            }
            releaseButton(l);
        } else if (l.isStick || l.isDpad) {
            if (l.owner == p) {
                resetStick(l);
            }
        } else if (l.isTrackpad) {
            if (l.owner == p) {
                l.owner = null;
                if (l.el.output.startsWith("pad")) {
                    l.padX = l.padY = 0;
                    engine.setStick(padSide(l.el.output), l, 0, 0);
                }
                if (!l.el.bTap.isEmpty() && time - p.downTime <= MOUSE_TAP_MS && p.travel <= MOUSE_SLOP_DP * density) {
                    engine.click(l.el.bTap);
                    haptic();
                }
            }
        }
        invalidate();
    }

    // ---------------- mouse gestures ----------------
    //
    // Used for the mouse on free areas and for mouse areas of a profile that have a tap binding:
    //  - move a finger: cursor moves (only after 10 dp, so a careless tap doesn't nudge it);
    //  - short tap without moving the cursor: click (held ~60 ms, so games that poll input see it);
    //    moving the cursor never clicks, and taps are never merged into a drag;
    //  - hold still: vibration; then move = drag with the left button, lift = nothing
    //    (or a right click instead, see setLongPressAction);
    //  - tap with a second finger: right click; move the second finger: scroll.

    private boolean isLeftClick(FlexBinding b) {
        return b.actions.length == 1 && b.actions[0].type == FlexBinding.MOUSE && b.actions[0].code == 1;
    }

    private void mouseDown(int id, float x, float y, long time, Live trackpad) {
        final Ptr p = new Ptr();
        p.id = id;
        p.kind = KIND_MOUSE;
        p.lastX = x;
        p.lastY = y;
        p.downTime = time;
        p.live = trackpad;
        if (trackpad != null) {
            trackpad.owner = p;
            p.tap = trackpad.el.bTap;
            p.sens = trackpad.el.sensitivity;
        } else {
            p.tap = LMB;
            p.sens = mouseSpeed;
        }
        p.canDrag = isLeftClick(p.tap);
        pointers.put(id, p);
        mousePtr = p;

        if (trackpad == null && mouseMode == MOUSE_DIRECT) {
            engine.mouseAbsolute(x, y);
            engine.press(LMB);
            p.dragging = true;
            p.moving = true;
            return;
        }
        longPress = () -> {
            longPress = null;
            if (mousePtr != p || p.dragging || p.rightClicked || p.moving
                    || p.travel > MOUSE_SLOP_DP * density) {
                return;
            }
            if (longPressAction == LONG_PRESS_DRAG && p.canDrag) {
                // armed: the left button goes down only when the finger starts moving,
                // so lifting the finger now does nothing
                p.armed = true;
                p.armX = p.lastX;
                p.armY = p.lastY;
            } else {
                engine.click(RMB);
                p.rightClicked = true;
            }
            haptic();
            invalidate();
        };
        handler.postDelayed(longPress, MOUSE_LONG_PRESS_MS);
    }

    private void mouseMove(Ptr p, float x, float y, float dx, float dy) {
        if (p.live == null && mouseMode == MOUSE_DIRECT) {
            engine.mouseAbsolute(x, y);
            return;
        }
        if (p.armed && !p.dragging) {
            if (dist(x, y, p.armX, p.armY) >= MOVE_START_DP * density) {
                engine.press(LMB);
                p.dragging = true;
                p.moving = true;
                engine.moveMouse((x - p.armX) * p.sens, (y - p.armY) * p.sens);
            }
            return;
        }
        if (!p.moving) {
            p.pendX += dx;
            p.pendY += dy;
            if (p.dragging || p.travel >= MOVE_START_DP * density) {
                p.moving = true;
                engine.moveMouse(p.pendX * p.sens, p.pendY * p.sens);
            }
            return;
        }
        engine.moveMouse(dx * p.sens, dy * p.sens);
    }

    private void secondFingerDown(int id, float x, float y, long time) {
        Ptr p = new Ptr();
        p.id = id;
        p.kind = KIND_SCROLL;
        p.lastX = x;
        p.lastY = y;
        p.downTime = time;
        pointers.put(id, p);
    }

    private void systemOrMouseUp(Ptr p, long time) {
        switch (p.kind) {
            case KIND_MENU:
                if (systemButtonAt(p.lastX, p.lastY) == KIND_MENU && host != null) {
                    haptic();
                    host.onMenuButton();
                }
                break;
            case KIND_KEYBOARD:
                if (systemButtonAt(p.lastX, p.lastY) == KIND_KEYBOARD && host != null) {
                    haptic();
                    host.onKeyboardButton();
                }
                break;
            case KIND_MOUSE:
                if (longPress != null) {
                    handler.removeCallbacks(longPress);
                    longPress = null;
                }
                if (p.live != null && p.live.owner == p) {
                    p.live.owner = null;
                }
                if (p.dragging) {
                    engine.release(LMB);
                    lastMouseTapUp = 0;
                } else if (!p.tap.isEmpty() && !p.rightClicked && !p.moving && !p.armed
                        && time - p.downTime <= MOUSE_TAP_MS) {
                    // A click only if the cursor didn't move: moving it never clicks
                    engine.click(p.tap);
                    lastMouseTapUp = Math.max(1, time);
                    lastTapX = p.lastX;
                    lastTapY = p.lastY;
                }
                if (mousePtr == p) {
                    mousePtr = null;
                }
                break;
            case KIND_RADIAL_TAP: {
                Live l = p.live;
                int idx = radialIndex(l, p.lastX, p.lastY, true);
                if (idx >= 0) {
                    activateItem(l, idx);
                    if (!l.el.stayOpen) {
                        closeRadial(l);
                    } else {
                        l.hovered = -1;
                    }
                } else {
                    // the centre or outside of the menu: close it
                    closeRadial(l);
                }
                break;
            }
            case KIND_SCROLL:
                // a quick tap with the second finger = right click
                if (!p.moving && time - p.downTime <= MOUSE_TAP_MS && p.travel <= MOUSE_SLOP_DP * density
                        && mousePtr != null && !mousePtr.dragging) {
                    if (longPress != null) {
                        handler.removeCallbacks(longPress);
                        longPress = null;
                    }
                    engine.click(RMB);
                    mousePtr.rightClicked = true;
                    haptic();
                }
                break;
            default:
                break;
        }
    }

    // ---------------- radial menus ----------------
    //
    // Hold the menu button, slide towards a choice, lift: the choice fires.
    // Or tap the button: the menu stays open; tap a choice (tap the centre or outside to close).

    private Live waitingRadial() {
        for (Live l : lives) {
            if (l.isRadial && l.menuOpen && l.menuPtr == null) {
                return l;
            }
        }
        return null;
    }

    private float menuRadiusPx(Live l) {
        return Math.max(60f * density, l.el.menuRadius * getHeight());
    }

    private void openRadial(Live l, Ptr p) {
        float R = menuRadiusPx(l) * 1.1f;
        l.menuX = Math.max(R, Math.min(getWidth() - R, l.cx));
        l.menuY = Math.max(R, Math.min(getHeight() - R, l.cy));
        l.menuOpen = true;
        l.menuPtr = p;
        l.hovered = -1;
        haptic();
    }

    private void closeRadial(Live l) {
        l.menuOpen = false;
        l.menuPtr = null;
        l.hovered = -1;
    }

    /**
     * Which choice a point points at: index, -1 for the centre, -2 outside the menu.
     * With {@code strict} false (a finger sliding from the button) only the direction counts.
     */
    private int radialIndex(Live l, float x, float y, boolean strict) {
        int n = l.el.items.size();
        if (n == 0) {
            return -1;
        }
        float R = menuRadiusPx(l);
        float dx = x - l.menuX, dy = y - l.menuY;
        float d = (float) Math.hypot(dx, dy);
        if (d < R * 0.28f) {
            return -1;
        }
        if (strict && d > R * 1.25f) {
            return -2;
        }
        double angle = Math.atan2(dx, -dy);   // 0 = up, clockwise
        if (angle < 0) {
            angle += Math.PI * 2;
        }
        double step = Math.PI * 2 / n;
        return (int) Math.floor((angle + step / 2) / step) % n;
    }

    private void setHovered(Live l, int idx) {
        int h = idx >= 0 ? idx : -1;
        if (h != l.hovered) {
            l.hovered = h;
            if (h >= 0) {
                haptic();
            }
            invalidate();
        }
    }

    private void activateItem(Live l, int idx) {
        if (idx < 0 || idx >= l.el.items.size()) {
            return;
        }
        FlexProfile.RadialItem it = l.el.items.get(idx);
        if ("toggle".equals(it.mode)) {
            it.toggled = !it.toggled;
            if (it.toggled) {
                engine.press(it.bBind);
            } else {
                engine.release(it.bBind);
            }
        } else {
            engine.click(it.bBind);
        }
        haptic();
    }

    private void radialUp(Live l, Ptr p, long time) {
        if (l.menuPtr != p) {
            return;
        }
        if (l.hovered >= 0) {
            activateItem(l, l.hovered);
            if (l.el.stayOpen) {
                l.menuPtr = null;   // keep it open for more taps
                l.hovered = -1;
            } else {
                closeRadial(l);
            }
        } else if (p.travel <= MOUSE_SLOP_DP * density) {
            // a tap on the button: keep the menu open and wait for a tap on a choice
            l.menuPtr = null;
        } else {
            closeRadial(l);
        }
    }

    // ---------------- buttons that also steer ----------------

    private void buttonDrag(Live l, float x, float y, float dx, float dy) {
        FlexProfile.Element e = l.el;
        switch (e.drag) {
            case "mouse":
                engine.moveMouse(dx * e.dragSensitivity, dy * e.dragSensitivity);
                return;
            case "pad_right_swipe":
                l.accX += dx;
                l.accY += dy;
                return;
            default:
                break;
        }
        // a joystick around the point where the finger came down
        float R = Math.max(8f * density, e.radius * getHeight());
        float vx = x - l.baseX, vy = y - l.baseY;
        float d = (float) Math.hypot(vx, vy);
        if (d > R) {
            vx = vx * R / d;
            vy = vy * R / d;
            d = R;
        }
        float mag = d / R;
        float ux = d > 0 ? vx / d : 0, uy = d > 0 ? vy / d : 0;
        float dz = Math.max(0f, Math.min(0.95f, e.deadzone));
        if (e.drag.equals("keys")) {
            int mask = 0;
            if (mag >= dz) {
                if (e.diagonals) {
                    if (ux > DIAG) mask |= DIR_RIGHT;
                    if (ux < -DIAG) mask |= DIR_LEFT;
                    if (uy > DIAG) mask |= DIR_DOWN;
                    if (uy < -DIAG) mask |= DIR_UP;
                } else if (Math.abs(ux) >= Math.abs(uy)) {
                    mask = ux > 0 ? DIR_RIGHT : DIR_LEFT;
                } else {
                    mask = uy > 0 ? DIR_DOWN : DIR_UP;
                }
            }
            setDirs(l, mask);
        } else {
            float m = mag < dz ? 0f : (mag - dz) / (1f - dz);
            engine.setStick(padSide(e.drag), l, ux * m, uy * m);
        }
    }

    private void endButtonDrag(Live l) {
        setDirs(l, 0);
        if (l.el.drag.startsWith("pad")) {
            int side = l.el.drag.equals("pad_left") ? FlexEngine.STICK_LEFT : FlexEngine.STICK_RIGHT;
            engine.setStick(side, l, 0, 0);
        }
        l.accX = l.accY = l.padX = l.padY = 0;
        l.owner = null;
    }

    private void drawRadialMenu(Canvas c, Live l) {
        float R = menuRadiusPx(l);
        fill.setColor(Color.BLACK);
        fill.setAlpha(170);
        c.drawCircle(l.menuX, l.menuY, R * 1.08f, fill);
        stroke.setColor(Color.WHITE);
        stroke.setAlpha(120);
        c.drawCircle(l.menuX, l.menuY, R * 1.08f, stroke);

        int n = l.el.items.size();
        float ring = R * 0.66f;
        float br = n > 0 ? Math.min(R * 0.3f, (float) (Math.PI * ring / n) * 0.85f) : R * 0.3f;
        for (int i = 0; i < n; i++) {
            FlexProfile.RadialItem it = l.el.items.get(i);
            double a = Math.PI * 2 * i / n;
            float ix = l.menuX + (float) Math.sin(a) * ring;
            float iy = l.menuY - (float) Math.cos(a) * ring;
            boolean hot = i == l.hovered;
            fill.setColor(hot ? ACCENT : Color.rgb(38, 56, 78));
            fill.setAlpha(hot ? 240 : 220);
            c.drawCircle(ix, iy, br, fill);
            stroke.setColor(it.toggled ? ACCENT : Color.WHITE);
            stroke.setAlpha(230);
            c.drawCircle(ix, iy, br, stroke);
            text.setColor(Color.WHITE);
            text.setAlpha(255);
            drawEditText(c, it.displayLabel(), ix, iy, br);
        }
        // centre: close
        fill.setColor(Color.rgb(60, 66, 76));
        fill.setAlpha(230);
        c.drawCircle(l.menuX, l.menuY, R * 0.24f, fill);
        text.setColor(Color.WHITE);
        text.setAlpha(255);
        drawEditText(c, "✕", l.menuX, l.menuY, R * 0.24f);
    }

    private void drawRadialButton(Canvas c, Live l) {
        drawCircle(c, l.cx, l.cy, l.r, l.menuOpen);
        // little dots around: "this opens a menu"
        fill.setColor(Color.WHITE);
        fill.setAlpha(alpha(1.6f));
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            c.drawCircle(l.cx + (float) Math.sin(a) * l.r * 0.8f, l.cy - (float) Math.cos(a) * l.r * 0.8f,
                    Math.max(1.5f * density, l.r * 0.05f), fill);
        }
        drawLabel(c, l.el.displayLabel(), l.cx, l.cy, l.r * 0.85f, 2f);
    }


    // ---------------- buttons ----------------

    private void pressButton(Live l) {
        FlexBinding b = l.el.bBind;
        switch (l.el.mode) {
            case "toggle":
                l.toggled = !l.toggled;
                if (l.toggled) {
                    engine.press(b);
                } else {
                    engine.release(b);
                }
                haptic();
                break;
            case "turbo":
                if (l.pressCount++ == 0) {
                    startTurbo(l);
                    haptic();
                }
                break;
            default:
                if (l.pressCount++ == 0) {
                    engine.press(b);
                    haptic();
                }
                break;
        }
    }

    private void releaseButton(Live l) {
        switch (l.el.mode) {
            case "toggle":
                break;
            case "turbo":
                if (l.pressCount > 0 && --l.pressCount == 0) {
                    stopTurbo(l);
                }
                break;
            default:
                if (l.pressCount > 0 && --l.pressCount == 0) {
                    engine.release(l.el.bBind);
                }
                break;
        }
    }

    private void startTurbo(final Live l) {
        final long half = Math.max(15L, (long) (500f / Math.max(0.5f, Math.min(40f, l.el.turboRate))));
        l.turbo = new Runnable() {
            @Override
            public void run() {
                if (l.turboDown) {
                    engine.release(l.el.bBind);
                    l.turboDown = false;
                } else {
                    engine.press(l.el.bBind);
                    l.turboDown = true;
                }
                handler.postDelayed(this, half);
            }
        };
        l.turbo.run();
    }

    private void stopTurbo(Live l) {
        if (l.turbo != null) {
            handler.removeCallbacks(l.turbo);
            l.turbo = null;
        }
        if (l.turboDown) {
            engine.release(l.el.bBind);
            l.turboDown = false;
        }
    }

    // ---------------- sticks & dpads ----------------

    private void updateStick(Live l, float x, float y) {
        float R = stickRadius(l);
        float dx = x - l.baseX;
        float dy = y - l.baseY;
        float d = (float) Math.hypot(dx, dy);
        if (d > R) {
            if (l.el.isFloating() && l.el.follow) {
                float k = (d - R) / d;
                l.baseX += dx * k;
                l.baseY += dy * k;
            }
            dx = dx * R / d;
            dy = dy * R / d;
            d = R;
        }
        l.knobX = l.baseX + dx;
        l.knobY = l.baseY + dy;

        float mag = R > 0 ? d / R : 0;
        float ux = d > 0 ? dx / d : 0;
        float uy = d > 0 ? dy / d : 0;
        applyStick(l, ux, uy, mag);
        invalidate();
    }

    private void applyStick(Live l, float ux, float uy, float mag) {
        FlexProfile.Element e = l.el;
        float dz = Math.max(0f, Math.min(0.95f, e.deadzone));
        boolean keys = l.isDpad || e.output.equals("keys");

        if (keys) {
            int mask = 0;
            if (mag >= dz) {
                if (e.diagonals) {
                    if (ux > DIAG) mask |= DIR_RIGHT;
                    if (ux < -DIAG) mask |= DIR_LEFT;
                    if (uy > DIAG) mask |= DIR_DOWN;
                    if (uy < -DIAG) mask |= DIR_UP;
                } else if (Math.abs(ux) >= Math.abs(uy)) {
                    mask = ux > 0 ? DIR_RIGHT : DIR_LEFT;
                } else {
                    mask = uy > 0 ? DIR_DOWN : DIR_UP;
                }
            }
            setDirs(l, mask);
        } else {
            float m = mag < dz ? 0f : (mag - dz) / (1f - dz);
            if (e.curve > 0 && e.curve != 1f) {
                m = (float) Math.pow(m, e.curve);
            }
            if (e.output.equals("mouse")) {
                l.mouseVx = ux * m;
                l.mouseVy = uy * m;
                if (m > 0) {
                    startTicking();
                }
            } else {
                engine.setStick(padSide(e.output), l, ux * m, uy * m);
            }
        }

        if (l.isStick && e.outerRing > 0 && !e.bOuter.isEmpty()) {
            boolean outer = mag >= e.outerRing;
            if (outer != l.outerHeld) {
                l.outerHeld = outer;
                if (outer) {
                    engine.press(e.bOuter);
                    haptic();
                } else {
                    engine.release(e.bOuter);
                }
            }
        }
    }

    private void setDirs(Live l, int mask) {
        int old = l.dirMask;
        if (old == mask) {
            return;
        }
        FlexProfile.Element e = l.el;
        // release first, then press
        if ((old & DIR_UP) != 0 && (mask & DIR_UP) == 0) engine.release(e.bUp);
        if ((old & DIR_DOWN) != 0 && (mask & DIR_DOWN) == 0) engine.release(e.bDown);
        if ((old & DIR_LEFT) != 0 && (mask & DIR_LEFT) == 0) engine.release(e.bLeft);
        if ((old & DIR_RIGHT) != 0 && (mask & DIR_RIGHT) == 0) engine.release(e.bRight);
        if ((mask & DIR_UP) != 0 && (old & DIR_UP) == 0) engine.press(e.bUp);
        if ((mask & DIR_DOWN) != 0 && (old & DIR_DOWN) == 0) engine.press(e.bDown);
        if ((mask & DIR_LEFT) != 0 && (old & DIR_LEFT) == 0) engine.press(e.bLeft);
        if ((mask & DIR_RIGHT) != 0 && (old & DIR_RIGHT) == 0) engine.press(e.bRight);
        l.dirMask = mask;
        if (l.isDpad && mask != 0) {
            haptic();
        }
    }

    private void resetStick(Live l) {
        setDirs(l, 0);
        if (l.outerHeld) {
            l.outerHeld = false;
            engine.release(l.el.bOuter);
        }
        l.mouseVx = l.mouseVy = 0;
        if (l.isStick && l.el.output.startsWith("pad")) {
            engine.setStick(padSide(l.el.output), l, 0, 0);
        }
        l.owner = null;
    }

    private static int padSide(String output) {
        return output.equals("pad_right") ? FlexEngine.STICK_RIGHT : FlexEngine.STICK_LEFT;
    }

    // ---------------- continuous outputs ----------------

    private boolean ticking;
    private long lastTick;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.uptimeMillis();
            float dt = Math.max(1f, Math.min(50f, now - lastTick));
            lastTick = now;
            boolean needMore = false;
            for (Live l : lives) {
                if (l.owner == null) {
                    continue;
                }
                if (l.isStick && l.el.output.equals("mouse")) {
                    // full deflection at sensitivity 1 = 1.5 px per ms
                    float speed = 1.5f * l.el.sensitivity * dt;
                    engine.moveMouse(l.mouseVx * speed, l.mouseVy * speed);
                    needMore = true;
                } else if ((l.isTrackpad && l.el.output.startsWith("pad"))
                        || (l.isButton && l.el.drag.equals("pad_right_swipe"))) {
                    // finger speed (dp per ms) -> stick deflection
                    float sens = l.isButton ? l.el.dragSensitivity : l.el.sensitivity;
                    int side = l.isButton ? FlexEngine.STICK_RIGHT : padSide(l.el.output);
                    float k = 2f * sens / (density * dt);
                    float tx = clamp1(l.accX * k);
                    float ty = clamp1(l.accY * k);
                    l.accX = l.accY = 0;
                    l.padX = l.padX * 0.5f + tx * 0.5f;
                    l.padY = l.padY * 0.5f + ty * 0.5f;
                    if (Math.abs(l.padX) < 0.02f) l.padX = 0;
                    if (Math.abs(l.padY) < 0.02f) l.padY = 0;
                    engine.setStick(side, l, l.padX, l.padY);
                    needMore = true;
                }
            }
            if (needMore) {
                handler.postDelayed(this, TICK_MS);
            } else {
                ticking = false;
            }
        }
    };

    private static float clamp1(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    private void startTicking() {
        if (!ticking) {
            ticking = true;
            lastTick = SystemClock.uptimeMillis();
            handler.postDelayed(tick, TICK_MS);
        }
    }

    // ---------------- misc ----------------

    private void haptic() {
        if (profile != null && profile.haptics) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY,
                    HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        }
    }

    /** Lets go of everything: call when hiding the layer, pausing or switching profiles. */
    public void releaseAll() {
        handler.removeCallbacks(tick);
        ticking = false;
        for (Live l : lives) {
            if (l.turbo != null) {
                handler.removeCallbacks(l.turbo);
                l.turbo = null;
            }
            l.turboDown = false;
            l.pressCount = 0;
            l.toggled = false;
            l.owner = null;
            l.dirMask = 0;
            l.outerHeld = false;
            l.mouseVx = l.mouseVy = 0;
            l.accX = l.accY = l.padX = l.padY = 0;
            l.menuOpen = false;
            l.menuPtr = null;
            l.hovered = -1;
            for (FlexProfile.RadialItem it : l.el.items) {
                it.toggled = false;
            }
        }
        pointers.clear();
        if (longPress != null) {
            handler.removeCallbacks(longPress);
            longPress = null;
        }
        mousePtr = null;
        engine.releaseAll();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        releaseAll();
        super.onDetachedFromWindow();
    }

    /** Shows or hides the layer; a hidden layer gets no touches and holds nothing. */
    public void setLayerVisible(boolean visible) {
        if (!visible) {
            releaseAll();
        }
        setVisibility(visible ? VISIBLE : GONE);
    }

    public boolean isLayerVisible() {
        return getVisibility() == VISIBLE;
    }

    // ---------------- edit mode ----------------

    /** Callbacks of the layout editor. */
    public interface EditListener {
        /** A short tap on an element: open its settings. */
        void onElementTapped(int index);

        /** An element was moved or resized by dragging. */
        void onLayoutChanged();
    }

    private boolean editMode;
    private EditListener editListener;
    private int selected = -1;
    private int dragIndex = -1;
    private int dragCorner = -1;   // -1 move, 0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right
    private int dragPointer = -1;
    private float dragStartX, dragStartY;
    private boolean dragMoved;
    private final float[] dragOrig = new float[4];

    private final Paint dashed = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** In edit mode touches move elements instead of sending input to the PC. */
    public void setEditMode(boolean on, EditListener listener) {
        releaseAll();
        editMode = on;
        editListener = listener;
        selected = -1;
        dragIndex = -1;
        invalidate();
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void setSelected(int index) {
        selected = index;
        invalidate();
    }

    /** Call after changing element positions or sizes from outside. */
    public void relayout() {
        layoutLives(getWidth(), getHeight());
        invalidate();
    }

    private float handleRadius() {
        return 14f * density;
    }

    private float[] corners(Live l) {
        RectF r = l.region;
        return new float[]{r.left, r.top, r.right, r.top, r.left, r.bottom, r.right, r.bottom};
    }

    private int editHit(float x, float y) {
        // 1. corner handles of the selected zone
        if (selected >= 0 && selected < lives.size() && lives.get(selected).el.isFloating()) {
            float[] c = corners(lives.get(selected));
            for (int k = 0; k < 4; k++) {
                if (dist(x, y, c[k * 2], c[k * 2 + 1]) <= handleRadius() * 2.2f) {
                    dragCorner = k;
                    return selected;
                }
            }
        }
        dragCorner = -1;
        // 2. round elements (buttons, fixed sticks and d-pads), topmost first
        float hs = Math.max(1f, profile.hitScale);
        for (int i = lives.size() - 1; i >= 0; i--) {
            Live l = lives.get(i);
            if (!l.el.isFloating() && dist(x, y, l.cx, l.cy) <= Math.max(l.r * hs, 20f * density)) {
                return i;
            }
        }
        // 3. zones: the smallest one under the finger, so a thin strip wins over a full-screen pad
        int best = -1;
        float bestArea = Float.MAX_VALUE;
        for (int i = 0; i < lives.size(); i++) {
            Live l = lives.get(i);
            if (l.el.isFloating() && l.region.contains(x, y)) {
                float area = l.region.width() * l.region.height();
                if (area < bestArea) {
                    bestArea = area;
                    best = i;
                }
            }
        }
        return best;
    }

    private boolean onEditTouch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            float x = e.getX(), y = e.getY();
            dragPointer = e.getPointerId(0);
            dragIndex = editHit(x, y);
            dragStartX = x;
            dragStartY = y;
            dragMoved = false;
            if (dragIndex >= 0) {
                FlexProfile.Element el = lives.get(dragIndex).el;
                if (el.isFloating()) {
                    System.arraycopy(el.region, 0, dragOrig, 0, 4);
                } else {
                    dragOrig[0] = el.x;
                    dragOrig[1] = el.y;
                }
                if (dragCorner < 0 || dragIndex != selected) {
                    selected = dragIndex;
                }
            }
            invalidate();
            return true;
        }
        int idx = e.findPointerIndex(dragPointer);
        if (idx < 0) {
            return true;
        }
        float x = e.getX(idx), y = e.getY(idx);
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                if (dragIndex < 0) {
                    break;
                }
                if (!dragMoved && dist(x, y, dragStartX, dragStartY) < 10f * density) {
                    break;
                }
                dragMoved = true;
                applyDrag(lives.get(dragIndex).el, (x - dragStartX) / getWidth(), (y - dragStartY) / getHeight());
                layoutLives(getWidth(), getHeight());
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
                if (dragIndex >= 0 && editListener != null) {
                    if (dragMoved) {
                        editListener.onLayoutChanged();
                    } else {
                        editListener.onElementTapped(dragIndex);
                    }
                } else if (!dragMoved) {
                    selected = -1;
                }
                dragIndex = -1;
                dragPointer = -1;
                invalidate();
                break;
            case MotionEvent.ACTION_CANCEL:
                dragIndex = -1;
                dragPointer = -1;
                invalidate();
                break;
        }
        return true;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float round3(float v) {
        return Math.round(v * 1000f) / 1000f;
    }

    private static final float MIN_ZONE = 0.06f;

    private void applyDrag(FlexProfile.Element el, float fx, float fy) {
        if (!el.isFloating()) {
            el.x = round3(clamp(dragOrig[0] + fx, 0f, 1f));
            el.y = round3(clamp(dragOrig[1] + fy, 0f, 1f));
            return;
        }
        float l = dragOrig[0], t = dragOrig[1], r = dragOrig[2], b = dragOrig[3];
        switch (dragCorner) {
            case -1: {
                float w = r - l, h = b - t;
                l = clamp(l + fx, 0f, 1f - w);
                t = clamp(t + fy, 0f, 1f - h);
                r = l + w;
                b = t + h;
                break;
            }
            case 0:
                l = clamp(l + fx, 0f, r - MIN_ZONE);
                t = clamp(t + fy, 0f, b - MIN_ZONE);
                break;
            case 1:
                r = clamp(r + fx, l + MIN_ZONE, 1f);
                t = clamp(t + fy, 0f, b - MIN_ZONE);
                break;
            case 2:
                l = clamp(l + fx, 0f, r - MIN_ZONE);
                b = clamp(b + fy, t + MIN_ZONE, 1f);
                break;
            default:
                r = clamp(r + fx, l + MIN_ZONE, 1f);
                b = clamp(b + fy, t + MIN_ZONE, 1f);
                break;
        }
        el.region[0] = round3(l);
        el.region[1] = round3(t);
        el.region[2] = round3(r);
        el.region[3] = round3(b);
    }

    private static String typeTitle(FlexProfile.Element el) {
        switch (el.type) {
            case "stick":
                return "Стик";
            case "dpad":
                return "Крестовина";
            case "radial":
                return "Меню";
            case "trackpad":
                switch (el.output) {
                    case "scroll":
                        return "Прокрутка";
                    case "mouse":
                        return "Мышь";
                    default:
                        return "Камера";
                }
            default:
                return "Кнопка";
        }
    }

    private void drawEdit(Canvas c) {
        dashed.setStyle(Paint.Style.STROKE);
        dashed.setStrokeWidth(2f * density);
        dashed.setPathEffect(new DashPathEffect(new float[]{10f * density, 6f * density}, 0));

        // zones first, so round elements stay visible on top
        for (int i = 0; i < lives.size(); i++) {
            Live l = lives.get(i);
            if (!l.el.isFloating()) {
                continue;
            }
            boolean sel = i == selected;
            fill.setColor(sel ? ACCENT : Color.WHITE);
            fill.setAlpha(sel ? 60 : 22);
            c.drawRoundRect(l.region, 12f * density, 12f * density, fill);
            dashed.setColor(sel ? ACCENT : Color.WHITE);
            dashed.setAlpha(sel ? 255 : 150);
            c.drawRoundRect(l.region, 12f * density, 12f * density, dashed);

            String title = l.el.label != null && !l.el.label.isEmpty()
                    ? l.el.label : typeTitle(l.el);
            float r = Math.max(18f * density, Math.min(l.region.width(), l.region.height()) * 0.16f);
            text.setColor(Color.WHITE);
            text.setAlpha(230);
            drawEditText(c, title, l.region.centerX(), l.region.centerY(), r);

            if (sel) {
                float[] k = corners(l);
                for (int j = 0; j < 4; j++) {
                    fill.setColor(ACCENT);
                    fill.setAlpha(255);
                    c.drawCircle(k[j * 2], k[j * 2 + 1], handleRadius(), fill);
                    stroke.setColor(Color.WHITE);
                    stroke.setAlpha(255);
                    c.drawCircle(k[j * 2], k[j * 2 + 1], handleRadius(), stroke);
                }
            }
        }

        for (int i = 0; i < lives.size(); i++) {
            Live l = lives.get(i);
            if (l.el.isFloating()) {
                continue;
            }
            boolean sel = i == selected;
            fill.setColor(sel ? ACCENT : Color.BLACK);
            fill.setAlpha(sel ? 170 : 140);
            c.drawCircle(l.cx, l.cy, l.r, fill);
            stroke.setColor(sel ? ACCENT : Color.WHITE);
            stroke.setAlpha(255);
            c.drawCircle(l.cx, l.cy, l.r, stroke);
            String title = l.isButton ? l.el.displayLabel() : (l.el.label != null && !l.el.label.isEmpty() ? l.el.label : typeTitle(l.el));
            text.setColor(Color.WHITE);
            text.setAlpha(255);
            drawEditText(c, title, l.cx, l.cy, l.r);
        }
    }

    private void drawEditText(Canvas c, String s, float x, float y, float r) {
        if (s == null || s.isEmpty()) {
            return;
        }
        float size = r * 0.6f;
        text.setTextSize(size);
        float w = text.measureText(s);
        if (w > r * 1.7f) {
            text.setTextSize(size * r * 1.7f / w);
        }
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(s, x, y - (fm.ascent + fm.descent) / 2f, text);
    }

    // ---------------- drawing ----------------

    private static final int ACCENT = Color.rgb(79, 195, 247);

    private int alpha(float a) {
        float op = opacityOverride >= 0 ? opacityOverride : (profile != null ? profile.opacity : 0.45f);
        return Math.max(0, Math.min(255, (int) (255 * a * op)));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (profile == null) {
            return;
        }
        if (editMode) {
            drawEdit(c);
            return;
        }
        if (systemButtons) {
            drawSystemButtons(c);
        }
        if (!controlsOn) {
            return;
        }
        for (Live l : lives) {
            if (l.isRadial) {
                drawRadialButton(c, l);
            } else if (l.isButton) {
                drawButton(c, l);
            } else if (l.isStick) {
                drawStick(c, l);
            } else if (l.isDpad) {
                drawDpad(c, l);
            } else if (l.isTrackpad) {
                drawHint(c, l);
            }
        }
        for (Live l : lives) {
            if (l.isRadial && l.menuOpen) {
                drawRadialMenu(c, l);
            }
        }
    }

    private void drawCircle(Canvas c, float x, float y, float r, boolean pressed) {
        fill.setColor(pressed ? ACCENT : Color.BLACK);
        fill.setAlpha(alpha(pressed ? 1.2f : 0.5f));
        c.drawCircle(x, y, r, fill);
        stroke.setColor(pressed ? ACCENT : Color.WHITE);
        stroke.setAlpha(alpha(1.6f));
        c.drawCircle(x, y, r, stroke);
    }

    private void drawLabel(Canvas c, String s, float x, float y, float r, float a) {
        if (s == null || s.isEmpty()) {
            return;
        }
        text.setColor(labelColor);
        text.setAlpha(alpha(a));
        float size = r * 0.6f;
        text.setTextSize(size);
        float w = text.measureText(s);
        if (w > r * 1.6f) {
            text.setTextSize(size * r * 1.6f / w);
        }
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(s, x, y - (fm.ascent + fm.descent) / 2f, text);
    }

    private void drawButton(Canvas c, Live l) {
        boolean pressed = l.pressedLook();
        drawCircle(c, l.cx, l.cy, l.r, pressed);
        int color = Color.WHITE;
        if (!pressed && l.el.label != null && l.el.label.length() == 1) {
            // Xbox colours for A B X Y, like Steam Link
            switch (l.el.bind.toUpperCase(java.util.Locale.ROOT)) {
                case "PAD:A": color = Color.rgb(76, 175, 80); break;
                case "PAD:B": color = Color.rgb(244, 67, 54); break;
                case "PAD:X": color = Color.rgb(33, 150, 243); break;
                case "PAD:Y": color = Color.rgb(255, 214, 0); break;
                default: break;
            }
        }
        labelColor = color;
        drawLabel(c, l.el.displayLabel(), l.cx, l.cy, l.r, 2f);
        labelColor = Color.WHITE;
    }

    private int labelColor = Color.WHITE;

    private boolean sysPressed(int kind) {
        for (int i = 0; i < pointers.size(); i++) {
            if (pointers.valueAt(i).kind == kind) {
                return true;
            }
        }
        return false;
    }

    private void drawSystemButtons(Canvas c) {
        float rr = 10f * density;
        for (int k = 0; k < 2; k++) {
            RectF r = k == 0 ? menuRect : keyboardRect;
            boolean pressed = sysPressed(k == 0 ? KIND_MENU : KIND_KEYBOARD);
            fill.setColor(pressed ? ACCENT : Color.BLACK);
            fill.setAlpha(pressed ? 200 : 110);
            c.drawRoundRect(r, rr, rr, fill);
            stroke.setColor(Color.WHITE);
            stroke.setAlpha(230);
            c.drawRoundRect(r, rr, rr, stroke);
            fill.setColor(Color.WHITE);
            fill.setAlpha(240);
            float cx = r.centerX(), cy = r.centerY();
            if (k == 0) {
                float dot = 2.6f * density, gap = 8f * density;
                c.drawCircle(cx - gap, cy, dot, fill);
                c.drawCircle(cx, cy, dot, fill);
                c.drawCircle(cx + gap, cy, dot, fill);
            } else {
                RectF kb = new RectF(cx - 13f * density, cy - 8f * density, cx + 13f * density, cy + 8f * density);
                c.drawRoundRect(kb, 3f * density, 3f * density, stroke);
                float ks = 2.4f * density;
                for (int row = 0; row < 2; row++) {
                    for (int col = 0; col < 5; col++) {
                        float kx = kb.left + 4.5f * density + col * 4.2f * density;
                        float ky = kb.top + 4f * density + row * 3.8f * density;
                        c.drawRect(kx, ky, kx + ks, ky + ks * 0.8f, fill);
                    }
                }
                c.drawRect(cx - 6f * density, kb.bottom - 4.5f * density, cx + 6f * density, kb.bottom - 3f * density, fill);
            }
        }
    }

    private void drawStick(Canvas c, Live l) {
        if (l.el.isFloating()) {
            if (l.owner != null) {
                float R = stickRadius(l);
                drawCircle(c, l.baseX, l.baseY, R, false);
                drawCircle(c, l.knobX, l.knobY, R * 0.42f, true);
            } else {
                drawHint(c, l);
            }
        } else {
            drawCircle(c, l.cx, l.cy, l.r, false);
            float kx = l.owner != null ? l.knobX : l.cx;
            float ky = l.owner != null ? l.knobY : l.cy;
            drawCircle(c, kx, ky, l.r * 0.42f, l.owner != null);
            if (l.owner == null) {
                drawLabel(c, l.el.label, l.cx, l.cy, l.r * 0.42f, 1.5f);
            }
        }
    }

    private void drawDpad(Canvas c, Live l) {
        float x, y, r;
        if (l.el.isFloating()) {
            if (l.owner == null) {
                drawHint(c, l);
                return;
            }
            x = l.baseX;
            y = l.baseY;
            r = stickRadius(l);
        } else {
            x = l.cx;
            y = l.cy;
            r = l.r;
        }
        drawCircle(c, x, y, r, false);
        drawArrow(c, x, y - r * 0.6f, r * 0.28f, 0, (l.dirMask & DIR_UP) != 0);
        drawArrow(c, x, y + r * 0.6f, r * 0.28f, 180, (l.dirMask & DIR_DOWN) != 0);
        drawArrow(c, x - r * 0.6f, y, r * 0.28f, 270, (l.dirMask & DIR_LEFT) != 0);
        drawArrow(c, x + r * 0.6f, y, r * 0.28f, 90, (l.dirMask & DIR_RIGHT) != 0);
    }

    private void drawArrow(Canvas c, float x, float y, float s, float deg, boolean on) {
        c.save();
        c.rotate(deg, x, y);
        path.reset();
        path.moveTo(x, y - s);
        path.lineTo(x + s, y + s * 0.6f);
        path.lineTo(x - s, y + s * 0.6f);
        path.close();
        fill.setColor(on ? ACCENT : Color.WHITE);
        fill.setAlpha(alpha(on ? 2f : 1.2f));
        c.drawPath(path, fill);
        c.restore();
    }

    private void drawHint(Canvas c, Live l) {
        if (!profile.showHints || l.el.label == null || l.el.label.isEmpty() || l.owner != null) {
            return;
        }
        float r = Math.min(l.region.width(), l.region.height()) * 0.18f;
        drawLabel(c, l.el.label, l.region.centerX(), l.region.centerY(), r, 0.8f);
    }
}
