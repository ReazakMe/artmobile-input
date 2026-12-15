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
}
