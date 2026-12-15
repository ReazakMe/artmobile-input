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
