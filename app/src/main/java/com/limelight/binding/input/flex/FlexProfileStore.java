package com.limelight.binding.input.flex;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Built-in presets plus profiles imported by the user (stored as JSON in app storage). */
public final class FlexProfileStore {

    /** Same key as the checkbox on the settings screen. */
    public static final String PREF_ENABLED = "checkbox_flex_input";

    private static final String PREFS = "flex_input";
    private static final String KEY_SELECTED = "selected_profile";

    private final Context context;
    private final File dir;

    public FlexProfileStore(Context context) {
        this.context = context.getApplicationContext();
        this.dir = new File(this.context.getFilesDir(), "flex_profiles");
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- quick settings of the corner panel ----

    public boolean isControlsOn() {
        return prefs().getBoolean("controls_on", true);
    }

    public void setControlsOn(boolean on) {
        prefs().edit().putBoolean("controls_on", on).apply();
    }

    public int getMouseMode() {
        return prefs().getInt("mouse_mode", FlexInputView.MOUSE_OFF);
    }

    public void setMouseMode(int mode) {
        prefs().edit().putInt("mouse_mode", mode).apply();
    }

    public float getMouseSpeed() {
        return prefs().getFloat("mouse_speed", 1.5f);
    }

    public void setMouseSpeed(float speed) {
        prefs().edit().putFloat("mouse_speed", speed).apply();
    }

    public int getLongPressAction() {
        // v3: hold still, then move = drag; right click is the second-finger tap
        return prefs().getInt("long_press_action_v3", FlexInputView.LONG_PRESS_DRAG);
    }

    public void setLongPressAction(int action) {
        prefs().edit().putInt("long_press_action_v3", action).apply();
    }

    // ---- text window ----

    public static final int TEXT_AUTOCORRECT = 0, TEXT_PLAIN = 1, TEXT_LIVE = 2;
    public static final int SEND_PASTE = 0, SEND_TYPE = 1;

    /** How the keyboard corner button types: window with corrections, window without, or live. */
    public int getTextMode() {
        return prefs().getInt("text_mode", TEXT_AUTOCORRECT);
    }

    public void setTextMode(int mode) {
        prefs().edit().putInt("text_mode", mode).apply();
    }

    public int getTextSendMethod() {
        return prefs().getInt("text_send", SEND_PASTE);
    }

    public void setTextSendMethod(int method) {
        prefs().edit().putInt("text_send", method).apply();
    }

    public boolean getTextEnterAfter() {
        return prefs().getBoolean("text_enter", false);
    }

    public void setTextEnterAfter(boolean enter) {
        prefs().edit().putBoolean("text_enter", enter).apply();
    }

    /** Negative = use each profile's own opacity. */
    public float getOpacityOverride() {
        return prefs().getFloat("opacity_override", -1f);
    }

    public void setOpacityOverride(float opacity) {
        prefs().edit().putFloat("opacity_override", opacity).apply();
    }

    public List<FlexProfile> presets() {
        return FlexProfile.presets();
    }

    public List<FlexProfile> userProfiles() {
        List<FlexProfile> list = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) {
            return list;
        }
        Arrays.sort(files);
        for (File f : files) {
            try {
                list.add(FlexProfile.fromJson(readAll(new FileInputStream(f))).compile());
            } catch (Exception ignored) {
                // A broken file must not break the stream; it is skipped
            }
        }
        return list;
    }

    public List<FlexProfile> all() {
        List<FlexProfile> list = new ArrayList<>(presets());
        list.addAll(userProfiles());
        return list;
    }

    public FlexProfile selected() {
        String name = prefs().getString(KEY_SELECTED, null);
        List<FlexProfile> all = all();
        if (name != null) {
            for (FlexProfile p : all) {
                if (p.name.equals(name)) {
                    return p;
                }
            }
        }
        return all.get(0);
    }

    public void select(String name) {
        prefs().edit().putString(KEY_SELECTED, name).apply();
    }

    public boolean isUserProfile(String name) {
        return fileFor(name).exists();
    }

    public boolean delete(String name) {
        return fileFor(name).delete();
    }

    /**
     * Validates and saves a profile. A profile with the same name as a preset gets
     * " (мой)" appended; one with the name of an existing imported profile replaces it.
     */
    public FlexProfile importJson(String json) throws Exception {
        FlexProfile p = FlexProfile.fromJson(json).compile();
        for (FlexProfile preset : presets()) {
            if (preset.name.equals(p.name)) {
                p.name = p.name + " (мой)";
                break;
            }
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Не удалось создать папку профилей");
        }
        try (FileOutputStream out = new FileOutputStream(fileFor(p.name))) {
            out.write(p.toJson().getBytes(StandardCharsets.UTF_8));
        }
        return p;
    }

    public boolean isPresetName(String name) {
        for (FlexProfile p : presets()) {
            if (p.name.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Saves a profile made or changed in the editor. Presets are never overwritten: an edited
     * preset is saved as a new profile "(мой)". {@code originalName} is the name of the user
     * profile that was opened for editing (null for presets and new profiles); if the profile
     * was renamed, the old file is removed.
     */
    public FlexProfile save(FlexProfile p, String originalName) throws IOException {
        String name = p.name == null || p.name.trim().isEmpty() ? "Мой профиль" : p.name.trim();
        if (isPresetName(name)) {
            name = name + " (мой)";
        }
        // Don't silently overwrite another imported profile with the same name
        String base = name;
        int n = 2;
        while (isUserProfile(name) && !name.equals(originalName)) {
            name = base + " " + n++;
        }
        p.name = name;
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Не удалось создать папку профилей");
        }
        try (FileOutputStream out = new FileOutputStream(fileFor(name))) {
            out.write(p.toJson().getBytes(StandardCharsets.UTF_8));
        }
        if (originalName != null && !originalName.equals(name)) {
            delete(originalName);
        }
        return p;
    }

    private File fileFor(String name) {
        StringBuilder sb = new StringBuilder();
        for (char ch : name.toCharArray()) {
            sb.append(Character.isLetterOrDigit(ch) ? ch : '_');
        }
        return new File(dir, sb + ".json");
    }

    public static String readAll(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 1024 * 1024) {
                    throw new IOException("Файл профиля слишком большой");
                }
            }
            return bos.toString("UTF-8");
        }
    }
}
