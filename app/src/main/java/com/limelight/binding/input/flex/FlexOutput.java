package com.limelight.binding.input.flex;

/**
 * Where the flexible on-screen input sends its events. Implemented by the streaming
 * activity on top of the existing Moonlight connection, so this package stays free of
 * any dependency on the rest of the app.
 */
public interface FlexOutput {
    /** Windows virtual-key code (VK_*), without any prefix. */
    void sendKey(short vk, boolean down, byte modifiers);

    void sendMouseMove(int dx, int dy);

    /**
     * Puts the cursor at a point of the stream, given in coordinates of the full-screen
     * input layer (the activity maps them onto the video).
     */
    void sendMouseAbsolute(float viewX, float viewY);

    /** Moonlight mouse button index: 1 left, 2 middle, 3 right, 4 X1, 5 X2. */
    void sendMouseButton(byte button, boolean down);

    /** High resolution wheel: 120 = one notch, positive = up. */
    void sendScroll(short amount);

    /** Full state of virtual gamepad #1. Stick Y axes: positive = up. */
    void sendGamepad(int buttonFlags, byte leftTrigger, byte rightTrigger,
                     short leftStickX, short leftStickY, short rightStickX, short rightStickY);
}
