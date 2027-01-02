package com.limelight.binding.input.flex;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.view.MotionEvent;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@Config(sdk = {33})
@RunWith(RobolectricTestRunner.class)
public class FlexInputTest {

    /** Records everything the flexible input sends to the PC. */
    static final class Rec implements FlexOutput {
        final List<String> keys = new ArrayList<>();
        final List<String> mouse = new ArrayList<>();
        int buttons;
        short lx, ly, rx, ry;
        byte lt, rt;
        int mdx, mdy;
        int scroll;

        @Override
        public void sendKey(short vk, boolean down, byte modifiers) {
            keys.add((down ? "+" : "-") + Integer.toHexString(vk) + "/" + modifiers);
        }

        @Override
        public void sendMouseMove(int dx, int dy) {
            mdx += dx;
            mdy += dy;
        }

        float absX = -1, absY = -1;

        @Override
        public void sendMouseAbsolute(float viewX, float viewY) {
            absX = viewX;
            absY = viewY;
        }

        @Override
        public void sendMouseButton(byte button, boolean down) {
            mouse.add((down ? "+" : "-") + button);
        }

        @Override
        public void sendScroll(short amount) {
            scroll += amount;
        }

        @Override
        public void sendGamepad(int buttonFlags, byte leftTrigger, byte rightTrigger,
                                short leftStickX, short leftStickY, short rightStickX, short rightStickY) {
            buttons = buttonFlags;
            lt = leftTrigger;
            rt = rightTrigger;
            lx = leftStickX;
            ly = leftStickY;
            rx = rightStickX;
            ry = rightStickY;
        }
    }

    private static final int W = 2400, H = 1080;

    private FlexProfile preset(String prefix) {
        for (FlexProfile p : FlexProfile.presets()) {
            if (p.name.startsWith(prefix)) {
                return p;
            }
        }
        throw new AssertionError("no preset " + prefix);
    }

    private FlexInputView view(Rec rec, FlexProfile p) {
        Context ctx = ApplicationProvider.getApplicationContext();
        FlexInputView v = new FlexInputView(ctx, new FlexEngine(rec));
        v.setProfile(p);
        v.layout(0, 0, W, H);
        return v;
    }

    private static void idle(long ms) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms));
    }

    /** Two-finger event: pointer 0 at (x0,y0), pointer 1 at (x1,y1). */
    private static void touch2(FlexInputView v, int action, float x0, float y0, float x1, float y1) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[2];
        for (int i = 0; i < 2; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = i;
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = i == 0 ? x0 : x1;
            coords[i].y = i == 0 ? y0 : y1;
            coords[i].pressure = 1f;
            coords[i].size = 1f;
        }
        MotionEvent e = MotionEvent.obtain(0, 20, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0);
        v.onTouchEvent(e);
        e.recycle();
    }

    private static void touch(FlexInputView v, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(0, 10, action, x, y, 0);
        v.onTouchEvent(e);
        e.recycle();
    }

    @Test
    public void presetsCompileAndSurviveJsonRoundTrip() throws Exception {
        List<FlexProfile> presets = FlexProfile.presets();
        assertTrue(presets.size() >= 6);
        for (FlexProfile p : presets) {
            FlexProfile q = FlexProfile.fromJson(p.toJson()).compile();
            assertEquals(p.name, q.name);
            assertEquals(p.elements.size(), q.elements.size());
            for (int i = 0; i < p.elements.size(); i++) {
                assertEquals(p.elements.get(i).type, q.elements.get(i).type);
                assertEquals(p.elements.get(i).bind, q.elements.get(i).bind);
                assertEquals(p.elements.get(i).output, q.elements.get(i).output);
            }
        }
    }

    @Test
    public void bindingsParse() {
        assertEquals(2, FlexBinding.parse("LCTRL+C").actions.length);
        assertEquals(FlexBinding.PAD, FlexBinding.parse("pad:A").actions[0].type);
        assertEquals(FlexBinding.RT, FlexBinding.parse("pad:rt").actions[0].type);
        assertEquals(FlexBinding.MOUSE, FlexBinding.parse("mouse:LEFT").actions[0].type);
        assertEquals(FlexBinding.WHEEL, FlexBinding.parse("wheel:DOWN").actions[0].type);
        assertTrue(FlexBinding.parse("").isEmpty());
        assertTrue(FlexBinding.parse("none").isEmpty());
        try {
            FlexBinding.parse("NOSUCHKEY");
            fail();
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void brokenProfileGivesReadableError() throws Exception {
        String json = "{\"name\":\"x\",\"elements\":[{\"type\":\"button\",\"bind\":\"FOO\"}]}";
        try {
            FlexProfile.fromJson(json).compile();
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("FOO"));
        }
    }

    @Test
    public void engineCountsReferencesAndModifiers() {
        Rec rec = new Rec();
        FlexEngine en = new FlexEngine(rec);
        FlexBinding w = FlexBinding.parse("W");
        en.press(w);
        en.press(w);
        en.release(w);
        assertEquals(1, rec.keys.size());
        en.release(w);
        assertEquals("-57/0", rec.keys.get(1));

        rec.keys.clear();
        FlexBinding copy = FlexBinding.parse("LCTRL+C");
        en.press(copy);
        en.release(copy);
        assertEquals("+a2/0", rec.keys.get(0));
        assertEquals("+43/2", rec.keys.get(1));
        assertEquals("-43/2", rec.keys.get(2));
        assertEquals("-a2/0", rec.keys.get(3));
    }

    @Test
    public void floatingStickPressesWasd() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Шутер"));
        touch(v, MotionEvent.ACTION_DOWN, 400, 700);
        assertTrue(rec.keys.isEmpty());
        touch(v, MotionEvent.ACTION_MOVE, 400, 500);   // up
        assertEquals("+57/0", rec.keys.get(0));          // W
        touch(v, MotionEvent.ACTION_MOVE, 600, 300);   // up-right (base follows the finger)
        assertTrue(rec.keys.contains("+44/0"));          // D
        touch(v, MotionEvent.ACTION_UP, 600, 300);
        assertTrue(rec.keys.contains("-57/0"));
        assertTrue(rec.keys.contains("-44/0"));
    }

    @Test
    public void trackpadMovesMouse() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Шутер"));
        touch(v, MotionEvent.ACTION_DOWN, 1800, 400);
        touch(v, MotionEvent.ACTION_MOVE, 1830, 410);
        touch(v, MotionEvent.ACTION_UP, 1830, 410);
        assertTrue("dx=" + rec.mdx, Math.abs(rec.mdx - 42) <= 1);   // 30 px * sensitivity 1.4
        assertTrue("dy=" + rec.mdy, Math.abs(rec.mdy - 14) <= 1);
        assertTrue(rec.mouse.isEmpty()); // no tap binding in this preset
    }

    @Test
    public void slideFromAToB() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Геймпад"));
        float ax = 0.86f * W, ay = 0.78f * H, bx = 0.94f * W, by = 0.62f * H;
        touch(v, MotionEvent.ACTION_DOWN, ax, ay);
        assertEquals(0x1000, rec.buttons);
        touch(v, MotionEvent.ACTION_MOVE, bx, by);
        assertEquals(0x2000, rec.buttons);
        touch(v, MotionEvent.ACTION_UP, bx, by);
        assertEquals(0, rec.buttons);
    }

    @Test
    public void floatingPadStickAndRelease() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Геймпад"));
        touch(v, MotionEvent.ACTION_DOWN, 700, 800);
        touch(v, MotionEvent.ACTION_MOVE, 700, 600);    // full up
        assertTrue(rec.ly > 30000);
        assertEquals(0, rec.lx);
        touch(v, MotionEvent.ACTION_UP, 700, 600);
        assertEquals(0, rec.ly);
    }

    @Test
    public void toggleButtonAndReleaseAll() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Шутер"));
        float cx = 0.94f * W, cy = 0.84f * H;   // "Присед" = LCTRL, toggle
        touch(v, MotionEvent.ACTION_DOWN, cx, cy);
        touch(v, MotionEvent.ACTION_UP, cx, cy);
        assertEquals(1, rec.keys.size());
        assertEquals("+a2/0", rec.keys.get(0));
        v.releaseAll();
        assertEquals("-a2/0", rec.keys.get(1));
        assertFalse(rec.keys.size() > 2);
    }

    @Test
    public void tapOnDesktopTrackpadClicks() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        touch(v, MotionEvent.ACTION_UP, 1201, 500);
        assertEquals("+1", rec.mouse.get(0));
        assertEquals(1, rec.mouse.size());   // the button is held a little, like a real click
        idle(100);
        assertEquals("-1", rec.mouse.get(1));
    }

    @Test
    public void editModeDragsButtonAndTapOpensSettings() {
        Rec rec = new Rec();
        FlexProfile p = preset("Геймпад").copy();
        FlexInputView v = view(rec, p);
        final int[] tapped = {-1};
        final int[] moved = {0};
        v.setEditMode(true, new FlexInputView.EditListener() {
            @Override
            public void onElementTapped(int index) {
                tapped[0] = index;
            }

            @Override
            public void onLayoutChanged() {
                moved[0]++;
            }
        });
        int a = -1;
        for (int i = 0; i < p.elements.size(); i++) {
            if ("pad:A".equals(p.elements.get(i).bind)) a = i;
        }
        FlexProfile.Element el = p.elements.get(a);
        float ax = el.x * W, ay = el.y * H;
        // tap: settings, nothing sent to the PC
        touch(v, MotionEvent.ACTION_DOWN, ax, ay);
        touch(v, MotionEvent.ACTION_UP, ax, ay);
        assertEquals(a, tapped[0]);
        assertEquals(0, rec.buttons);
        // drag 240 px left: x changes by 0.1
        touch(v, MotionEvent.ACTION_DOWN, ax, ay);
        touch(v, MotionEvent.ACTION_MOVE, ax - 240, ay);
        touch(v, MotionEvent.ACTION_UP, ax - 240, ay);
        assertEquals(1, moved[0]);
        assertEquals(0.76f, el.x, 0.002f);
        assertEquals(0, rec.buttons);
    }

    @Test
    public void editModeResizesZoneByCorner() {
        Rec rec = new Rec();
        FlexProfile p = preset("Шутер").copy();
        FlexInputView v = view(rec, p);
        v.setEditMode(true, null);
        FlexProfile.Element stick = p.elements.get(0);   // region [0, 0.18, 0.45, 1]
        v.setSelected(0);
        float rx = stick.region[2] * W, ty = stick.region[1] * H;
        touch(v, MotionEvent.ACTION_DOWN, rx, ty);           // top-right handle
        touch(v, MotionEvent.ACTION_MOVE, rx + 120, ty + 108);
        touch(v, MotionEvent.ACTION_UP, rx + 120, ty + 108);
        assertEquals(0.5f, stick.region[2], 0.002f);
        assertEquals(0.28f, stick.region[1], 0.002f);
        assertEquals(0f, stick.region[0], 0.0001f);
    }

    @Test
    public void copyIsIndependent() {
        FlexProfile p = preset("Шутер");
        FlexProfile c = p.copy();
        c.elements.get(2).bind = "Q";
        c.elements.get(0).region[0] = 0.3f;
        assertEquals("mouse:LEFT", p.elements.get(2).bind);
        assertEquals(0f, p.elements.get(0).region[0], 0f);
    }

    @Test
    public void savingPresetMakesOwnProfileAndRenameReplacesFile() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        FlexProfileStore store = new FlexProfileStore(ctx);
        FlexProfile edited = preset("Гонки").copy();
        FlexProfile saved = store.save(edited, null);
        assertEquals("Гонки (мой)", saved.name);
        assertTrue(store.isUserProfile("Гонки (мой)"));

        saved.name = "Гонки руль";
        store.save(saved, "Гонки (мой)");
        assertTrue(store.isUserProfile("Гонки руль"));
        assertFalse(store.isUserProfile("Гонки (мой)"));

        FlexProfile again = preset("Гонки").copy();
        again.name = "Гонки руль";
        assertEquals("Гонки руль 2", store.save(again, null).name);
        assertEquals(2, store.userProfiles().size());
    }

    @Test
    public void newElementsCompile() {
        for (String k : new String[]{"button", "stick_keys", "stick_pad", "stick_fixed", "dpad", "mouse", "camera", "scroll"}) {
            FlexProfile.newElement(k).compile(0);
        }
    }

    @Test
    public void cornerMenuButtonCallsHostAndSendsNothing() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Шутер"));
        final int[] menu = {0}, kb = {0};
        v.setHostListener(new FlexInputView.HostListener() {
            @Override
            public void onMenuButton() {
                menu[0]++;
            }

            @Override
            public void onKeyboardButton() {
                kb[0]++;
            }
        });
        touch(v, MotionEvent.ACTION_DOWN, 30, 30);
        touch(v, MotionEvent.ACTION_UP, 30, 30);
        assertEquals(1, menu[0]);
        touch(v, MotionEvent.ACTION_DOWN, W - 30, 30);
        touch(v, MotionEvent.ACTION_UP, W - 30, 30);
        assertEquals(1, kb[0]);
        assertTrue(rec.keys.isEmpty());
        assertTrue(rec.mouse.isEmpty());
    }

    @Test
    public void mouseOverControlsWorksOnFreeAreasOnly() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Геймпад"));
        v.setMouseMode(FlexInputView.MOUSE_TRACKPAD);
        v.setMouseSpeed(2f);
        // top middle: no element there (sticks start at 20% height)
        touch(v, MotionEvent.ACTION_DOWN, 1500, 120);
        touch(v, MotionEvent.ACTION_MOVE, 1530, 135);
        touch(v, MotionEvent.ACTION_UP, 1530, 135);
        assertEquals(60, rec.mdx);
        assertEquals(30, rec.mdy);
        assertTrue(rec.mouse.isEmpty());          // moved, so not a click
        // a tap clicks
        touch(v, MotionEvent.ACTION_DOWN, 1500, 120);
        touch(v, MotionEvent.ACTION_UP, 1500, 120);
        idle(100);
        assertEquals("+1", rec.mouse.get(0));
        assertEquals("-1", rec.mouse.get(1));
        // the A button still works as a button
        touch(v, MotionEvent.ACTION_DOWN, 0.86f * W, 0.78f * H);
        assertEquals(0x1000, rec.buttons);
        touch(v, MotionEvent.ACTION_UP, 0.86f * W, 0.78f * H);
    }

    @Test
    public void directMouseAndControlsOff() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Геймпад"));
        v.setControlsOn(false);
        v.setMouseMode(FlexInputView.MOUSE_DIRECT);
        // where the A button would be: now plain mouse
        touch(v, MotionEvent.ACTION_DOWN, 0.86f * W, 0.78f * H);
        assertEquals(0, rec.buttons);
        assertEquals("+1", rec.mouse.get(0));
        assertEquals(0.86f * W, rec.absX, 1f);
        touch(v, MotionEvent.ACTION_UP, 0.86f * W, 0.78f * H);
        assertEquals("-1", rec.mouse.get(1));
    }

    @Test
    public void controlsAndMouseOffLetArtemisHandleTouches() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Геймпад"));
        v.setControlsOn(false);
        v.setMouseMode(FlexInputView.MOUSE_OFF);
        MotionEvent e = MotionEvent.obtain(0, 10, MotionEvent.ACTION_DOWN, 1200, 600, 0);
        assertFalse(v.onTouchEvent(e));
        e.recycle();
        MotionEvent m = MotionEvent.obtain(0, 10, MotionEvent.ACTION_DOWN, 30, 30, 0);
        assertTrue(v.onTouchEvent(m));   // the corner button still works
        m.recycle();
    }

    @Test
    public void carelessTapStillClicks() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        touch(v, MotionEvent.ACTION_MOVE, 1206, 505);   // finger slipped ~8 px: cursor stays
        touch(v, MotionEvent.ACTION_UP, 1206, 505);
        idle(100);
        assertEquals(0, rec.mdx);
        assertEquals("+1", rec.mouse.get(0));
        assertEquals("-1", rec.mouse.get(1));
    }

    @Test
    public void shortCursorMoveNeverClicks() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        touch(v, MotionEvent.ACTION_MOVE, 1212, 506);   // a quick small nudge of the cursor
        touch(v, MotionEvent.ACTION_UP, 1212, 506);
        idle(100);
        assertTrue(rec.mdx > 0);
        assertTrue(rec.mouse.isEmpty());
    }

    @Test
    public void tinyJitterDoesNotMoveCursor() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        touch(v, MotionEvent.ACTION_MOVE, 1203, 502);
        assertEquals(0, rec.mdx);
        touch(v, MotionEvent.ACTION_MOVE, 1220, 502);   // now a real move: nothing is lost
        assertTrue("dx=" + rec.mdx, Math.abs(rec.mdx - 32) <= 1);   // 20 px * 1.6
        touch(v, MotionEvent.ACTION_UP, 1220, 502);
    }

    @Test
    public void secondFingerTapIsRightClick() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        int down1 = MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        int up1 = MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        touch2(v, down1, 1200, 500, 1400, 520);
        touch2(v, up1, 1200, 500, 1400, 520);
        idle(100);
        assertEquals("+3", rec.mouse.get(0));
        assertEquals("-3", rec.mouse.get(1));
        touch(v, MotionEvent.ACTION_UP, 1200, 500);
        idle(100);
        assertEquals(2, rec.mouse.size());               // and no left click from the first finger
    }

    @Test
    public void secondFingerMoveScrolls() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        int down1 = MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        touch2(v, down1, 1200, 500, 1400, 520);
        touch2(v, MotionEvent.ACTION_MOVE, 1200, 500, 1400, 400);   // second finger up 120 px
        assertTrue("scroll=" + rec.scroll, rec.scroll > 0);
    }

    @Test
    public void engineClickReleasesLater() {
        Rec rec = new Rec();
        FlexEngine en = new FlexEngine(rec);
        en.click(FlexBinding.parse("mouse:RIGHT"));
        assertEquals(1, rec.mouse.size());
        idle(FlexEngine.CLICK_MS + 10);
        assertEquals("-3", rec.mouse.get(1));
    }

    @Test
    public void holdStillThenMoveDrags() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        idle(450);                                       // long press: armed, nothing pressed yet
        assertTrue(rec.mouse.isEmpty());
        touch(v, MotionEvent.ACTION_MOVE, 1300, 500);
        assertEquals("+1", rec.mouse.get(0));            // the move grabs the left button
        assertTrue(rec.mdx > 100);
        touch(v, MotionEvent.ACTION_UP, 1300, 500);
        assertEquals("-1", rec.mouse.get(1));
        idle(100);
        assertEquals(2, rec.mouse.size());               // no extra click after the drag
    }

    @Test
    public void holdStillAndLiftDoesNothing() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        idle(450);
        touch(v, MotionEvent.ACTION_UP, 1200, 500);
        idle(100);
        assertTrue(rec.mouse.isEmpty());
        assertEquals(0, rec.mdx);
    }

    @Test
    public void longPressCanBeRightClick() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        v.setLongPressAction(FlexInputView.LONG_PRESS_RIGHT_CLICK);
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        idle(450);
        idle(100);
        assertEquals("+3", rec.mouse.get(0));
        assertEquals("-3", rec.mouse.get(1));
        touch(v, MotionEvent.ACTION_UP, 1200, 500);
        idle(100);
        assertEquals(2, rec.mouse.size());
    }

    @Test
    public void doubleTapIsTwoClicksNotADrag() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Рабочий"));
        v.onTouchEvent(MotionEvent.obtain(1000, 1000, MotionEvent.ACTION_DOWN, 1200, 500, 0));
        v.onTouchEvent(MotionEvent.obtain(1000, 1100, MotionEvent.ACTION_UP, 1200, 500, 0));
        idle(100);
        v.onTouchEvent(MotionEvent.obtain(1300, 1300, MotionEvent.ACTION_DOWN, 1205, 505, 0));
        assertEquals(2, rec.mouse.size());               // second touch doesn't grab the button
        v.onTouchEvent(MotionEvent.obtain(1300, 1400, MotionEvent.ACTION_MOVE, 1400, 505, 0));
        v.onTouchEvent(MotionEvent.obtain(1300, 1500, MotionEvent.ACTION_UP, 1400, 505, 0));
        idle(100);
        assertEquals(2, rec.mouse.size());               // it just moved the cursor
        assertTrue(rec.mdx > 200);
    }

    private FlexTextInput textWindow(android.app.Activity a, FlexProfileStore store, final String[] pasted, final String[] typed) {
        return new FlexTextInput(a, store, new FlexTextInput.Host() {
            @Override
            public void pasteOnPc(String text, boolean enter, Runnable onDone) {
                pasted[0] = text + (enter ? "⏎" : "");
            }

            @Override
            public void typeOnPc(String text, boolean enter) {
                typed[0] = text + (enter ? "⏎" : "");
            }

            @Override
            public void fetchPcClipboard(FlexForms.Setter<String> onText) {
            }

            @Override
            public void copyOnPcAndFetch(FlexForms.Setter<String> onText) {
            }

            @Override
            public void openKeysPanel() {
            }

            @Override
            public void liveKeyboard() {
            }
        });
    }

    @Test
    public void keyboardSendKeySendsTextAtOnce() {
        android.app.Activity a = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        FlexProfileStore store = new FlexProfileStore(a);
        String[] pasted = {null}, typed = {null};
        FlexTextInput ti = textWindow(a, store, pasted, typed);
        ti.show();
        assertEquals(android.view.inputmethod.EditorInfo.IME_ACTION_SEND,
                ti.field().getImeOptions() & android.view.inputmethod.EditorInfo.IME_MASK_ACTION);
        ti.field().setText("привет, мир");
        ti.field().onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        assertEquals("привет, мир", pasted[0]);

        // typing instead of pasting, with Enter after
        store.setTextSendMethod(FlexProfileStore.SEND_TYPE);
        store.setTextEnterAfter(true);
        FlexTextInput t2 = textWindow(a, store, pasted, typed);
        t2.show();
        t2.field().setText("login123");
        t2.field().onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        assertEquals("login123⏎", typed[0]);
    }

    @Test
    public void plainModeTurnsOffSuggestions() {
        android.app.Activity a = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        FlexProfileStore store = new FlexProfileStore(a);
        store.setTextMode(FlexProfileStore.TEXT_PLAIN);
        FlexTextInput ti = textWindow(a, store, new String[1], new String[1]);
        ti.show();
        assertTrue((ti.field().getInputType() & android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0);
        store.setTextMode(FlexProfileStore.TEXT_AUTOCORRECT);
        FlexTextInput t2 = textWindow(a, store, new String[1], new String[1]);
        t2.show();
        assertTrue((t2.field().getInputType() & android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0);
    }

    private FlexProfile single(FlexProfile.Element e) {
        FlexProfile p = new FlexProfile();
        p.name = "test";
        p.elements.add(e);
        return p.compile();
    }

    @Test
    public void radialHoldSlideRelease() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, single(FlexProfile.newElement("radial")));   // items 1..4 at (0.5, 0.5)
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);
        assertTrue(rec.keys.isEmpty());
        touch(v, MotionEvent.ACTION_MOVE, 1200, 290);                     // slide up: item 1
        touch(v, MotionEvent.ACTION_UP, 1200, 290);
        assertEquals("+31/0", rec.keys.get(0));
        idle(100);
        assertEquals("-31/0", rec.keys.get(1));
        // the menu is closed: touching where an item was does nothing
        touch(v, MotionEvent.ACTION_DOWN, 1413, 540);
        touch(v, MotionEvent.ACTION_UP, 1413, 540);
        assertEquals(2, rec.keys.size());
    }

    @Test
    public void radialTapOpensThenTapChooses() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, single(FlexProfile.newElement("radial")));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);
        touch(v, MotionEvent.ACTION_UP, 1200, 540);                       // tap: menu stays open
        assertTrue(rec.keys.isEmpty());
        touch(v, MotionEvent.ACTION_DOWN, 1413, 540);                     // right: item 2
        touch(v, MotionEvent.ACTION_UP, 1413, 540);
        assertEquals("+32/0", rec.keys.get(0));
    }

    @Test
    public void radialCentreCloses() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, single(FlexProfile.newElement("radial")));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);
        touch(v, MotionEvent.ACTION_UP, 1200, 540);
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);                     // centre: close
        touch(v, MotionEvent.ACTION_UP, 1200, 540);
        assertTrue(rec.keys.isEmpty());
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);                     // opens again
        touch(v, MotionEvent.ACTION_MOVE, 1200, 800);                     // down: item 3
        touch(v, MotionEvent.ACTION_UP, 1200, 800);
        assertEquals("+33/0", rec.keys.get(0));
    }

    @Test
    public void fireButtonAlsoAims() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, single(FlexProfile.newElement("fire_aim")));   // (0.85, 0.55)
        float x = 0.85f * W, y = 0.55f * H;
        touch(v, MotionEvent.ACTION_DOWN, x, y);
        assertEquals("+1", rec.mouse.get(0));                             // firing
        touch(v, MotionEvent.ACTION_MOVE, x + 100, y);                    // and aiming
        assertTrue("dx=" + rec.mdx, Math.abs(rec.mdx - 140) <= 1);
        assertEquals(1, rec.mouse.size());                                // still firing
        touch(v, MotionEvent.ACTION_UP, x + 100, y);
        assertEquals("-1", rec.mouse.get(1));
    }

    @Test
    public void buttonCanDriveAStick() {
        Rec rec = new Rec();
        FlexProfile.Element e = FlexProfile.newElement("button");
        e.bind = "pad:RT";
        e.drag = "pad_right";
        FlexInputView v = view(rec, single(e));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);
        assertEquals((byte) 0xFF, rec.rt);
        touch(v, MotionEvent.ACTION_MOVE, 1200, 340);                     // up, past the radius
        assertTrue("ry=" + rec.ry, rec.ry > 30000);
        touch(v, MotionEvent.ACTION_UP, 1200, 340);
        assertEquals(0, rec.ry);
        assertEquals(0, rec.rt);
    }

    @Test
    public void buttonCanDriveWasd() {
        Rec rec = new Rec();
        FlexProfile.Element e = FlexProfile.newElement("button");
        e.bind = "LSHIFT";
        e.drag = "keys";
        e.up = "W";
        e.down = "S";
        e.left = "A";
        e.right = "D";
        FlexInputView v = view(rec, single(e));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 540);
        touch(v, MotionEvent.ACTION_MOVE, 1350, 540);                     // right
        assertTrue(rec.keys.contains("+a0/0"));                           // shift held
        assertTrue(rec.keys.toString(), rec.keys.contains("+44/1"));      // D with shift
        touch(v, MotionEvent.ACTION_UP, 1350, 540);
        assertTrue(rec.keys.contains("-44/1"));
        assertTrue(rec.keys.contains("-a0/0"));
    }

    @Test
    public void radialAndDragSurviveJson() throws Exception {
        FlexProfile p = new FlexProfile();
        FlexProfile.Element r = FlexProfile.newElement("radial");
        r.items.get(1).mode = "toggle";
        r.stayOpen = true;
        p.elements.add(r);
        p.elements.add(FlexProfile.newElement("fire_aim"));
        p.compile();
        FlexProfile q = FlexProfile.fromJson(p.toJson()).compile();
        assertEquals(4, q.elements.get(0).items.size());
        assertEquals("toggle", q.elements.get(0).items.get(1).mode);
        assertEquals("2", q.elements.get(0).items.get(1).bind);
        assertTrue(q.elements.get(0).stayOpen);
        assertEquals("mouse", q.elements.get(1).drag);
    }

    @Test
    public void dotaAbilityAimsAndCastsOnRelease() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Dota 2"));
        float x = 0.86f * W, y = 0.88f * H;
        touch(v, MotionEvent.ACTION_DOWN, x, y);
        touch(v, MotionEvent.ACTION_MOVE, x - 100, y - 100);
        assertEquals("+51/0", rec.keys.get(0));
        assertEquals(1, rec.keys.size());                 // still held while aiming
        assertTrue(rec.mdx < -100);
        touch(v, MotionEvent.ACTION_UP, x - 100, y - 100);
        assertEquals("-51/0", rec.keys.get(1));
        // a tap in the middle = right click
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        touch(v, MotionEvent.ACTION_UP, 1200, 500);
        assertEquals("+3", rec.mouse.get(0));
    }

    @Test
    public void layoutFileOpensFromFileManager() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        FlexProfile p = preset("Гонки").copy();
        p.name = "Из файла";
        android.net.Uri uri = android.net.Uri.parse("content://test/layout.json");
        org.robolectric.Shadows.shadowOf(ctx.getContentResolver()).registerInputStream(uri,
                new java.io.ByteArrayInputStream(p.toJson().getBytes("UTF-8")));
        android.content.Intent in = new android.content.Intent(ctx, FlexFilesActivity.class)
                .setAction(android.content.Intent.ACTION_VIEW).setDataAndType(uri, "application/json");
        org.robolectric.Robolectric.buildActivity(FlexFilesActivity.class, in).setup();
        android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        idle(50);
        FlexProfileStore store = new FlexProfileStore(ctx);
        assertTrue(store.isUserProfile("Из файла"));
        assertEquals("Из файла", store.selected().name);
    }

    @Test
    public void layoutFilePickerResultIsImported() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        FlexProfile p = preset("Гонки").copy();
        p.name = "Выбран";
        android.net.Uri uri = android.net.Uri.parse("content://test/picked.json");
        org.robolectric.Shadows.shadowOf(ctx.getContentResolver()).registerInputStream(uri,
                new java.io.ByteArrayInputStream(p.toJson().getBytes("UTF-8")));
        FlexFilesActivity a = org.robolectric.Robolectric.buildActivity(FlexFilesActivity.class,
                FlexFilesActivity.importIntent(ctx)).setup().get();
        org.robolectric.shadows.ShadowActivity sa = org.robolectric.Shadows.shadowOf(a);
        android.content.Intent asked = sa.getNextStartedActivityForResult().intent;
        assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT, asked.getAction());
        sa.receiveResult(asked, android.app.Activity.RESULT_OK, new android.content.Intent().setData(uri));
        android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        idle(50);
        assertEquals("Выбран", new FlexProfileStore(ctx).selected().name);
    }

    @Test
    public void keepAliveServiceShowsNotificationAndNeedsAStream() {
        com.limelight.StreamKeepAliveService svc = org.robolectric.Robolectric.buildService(
                com.limelight.StreamKeepAliveService.class).create().startCommand(0, 1).get();
        org.robolectric.shadows.ShadowService ss = org.robolectric.Shadows.shadowOf(svc);
        android.app.Notification n = ss.getLastForegroundNotification();
        assertTrue(n != null);
        assertEquals(1, n.actions.length);       // "disconnect"
        assertTrue(ss.isStoppedBySelf());        // no stream: nothing to keep alive
    }

    @Test
    @Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
    public void backgroundStreamIsOnByDefault() {
        Context ctx = ApplicationProvider.getApplicationContext();
        assertTrue(com.limelight.preferences.PreferenceConfiguration.readPreferences(ctx).backgroundStream);
    }

    @Test
    public void tapOnMenuAtTheEdgeOnlyOpensIt() {
        for (String name : new String[]{"Dota 2", "Hearts of Iron IV"}) {
            FlexProfile p = preset(name);
            for (FlexProfile.Element e : p.elements) {
                if (!e.type.equals("radial")) {
                    continue;
                }
                Rec rec = new Rec();
                FlexInputView v = view(rec, p);
                touch(v, MotionEvent.ACTION_DOWN, e.x * W, e.y * H);
                touch(v, MotionEvent.ACTION_MOVE, e.x * W + 3, e.y * H + 2);
                touch(v, MotionEvent.ACTION_UP, e.x * W + 3, e.y * H + 2);
                idle(100);
                assertTrue(name + " / " + e.label + " " + rec.keys, rec.keys.isEmpty());
                // then a tap on the topmost choice picks the first one
                float r = e.menuRadius * H, k = r * 1.1f;
                float mx = Math.max(k, Math.min(W - k, e.x * W)), my = Math.max(k, Math.min(H - k, e.y * H));
                touch(v, MotionEvent.ACTION_DOWN, mx, my - r * 0.66f);
                touch(v, MotionEvent.ACTION_UP, mx, my - r * 0.66f);
                idle(100);
                assertFalse(name + " / " + e.label, rec.keys.isEmpty());
            }
        }
    }

    @Test
    public void hoiTapSelectsHoldDragsABoxAndMenuPicks() {
        Rec rec = new Rec();
        FlexInputView v = view(rec, preset("Hearts of Iron IV"));
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        touch(v, MotionEvent.ACTION_UP, 1200, 500);
        idle(100);
        assertEquals("[+1, -1]", rec.mouse.toString());          // tap = left click
        touch(v, MotionEvent.ACTION_DOWN, 1200, 500);
        idle(450);
        touch(v, MotionEvent.ACTION_MOVE, 1400, 600);             // selection box
        assertEquals("+1", rec.mouse.get(2));
        touch(v, MotionEvent.ACTION_UP, 1400, 600);
        assertEquals("-1", rec.mouse.get(3));
        // slide from "Планы" straight up: the first choice, front line = Z
        float px = 0.222f * W, py = 0.42f * H;
        touch(v, MotionEvent.ACTION_DOWN, px, py);
        touch(v, MotionEvent.ACTION_MOVE, px, py - 0.25f * H);
        touch(v, MotionEvent.ACTION_UP, px, py - 0.25f * H);
        assertEquals("+5a/0", rec.keys.get(0));
    }
}
