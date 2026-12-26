package com.limelight.binding.input.flex;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.preference.PreferenceManager;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Loads and saves layout files. This is a separate activity because the streaming activity is
 * finished as soon as a file picker covers it (noHistory), so it can never get the result.
 * Also opens layout files directly from a file manager ("Open with" / "Share").
 */
public final class FlexFilesActivity extends Activity {

    private static final String EXTRA_MODE = "flex_mode";
    private static final String EXTRA_PROFILE = "flex_profile";
    private static final String MODE_IMPORT = "import";
    private static final String MODE_EXPORT = "export";

    private static final int REQ_IMPORT = 1, REQ_EXPORT = 2;

    public static Intent importIntent(Context c) {
        return new Intent(c, FlexFilesActivity.class).putExtra(EXTRA_MODE, MODE_IMPORT);
    }

    public static Intent exportIntent(Context c, String profileName) {
        return new Intent(c, FlexFilesActivity.class).putExtra(EXTRA_MODE, MODE_EXPORT)
                .putExtra(EXTRA_PROFILE, profileName);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent in = getIntent();
        String action = in.getAction();
        if (Intent.ACTION_VIEW.equals(action)) {
            importFrom(in.getData());
            return;
        }
        if (Intent.ACTION_SEND.equals(action)) {
            importFrom((Uri) in.getParcelableExtra(Intent.EXTRA_STREAM));
            return;
        }
        if (state != null) {
            return; // recreated while the picker is open: its result is still coming
        }
        try {
            if (MODE_EXPORT.equals(in.getStringExtra(EXTRA_MODE))) {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, in.getStringExtra(EXTRA_PROFILE) + ".json");
                startActivityForResult(i, REQ_EXPORT);
            } else {
                // any type: file managers label .json files differently
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*");
                startActivityForResult(i, REQ_IMPORT);
            }
        } catch (ActivityNotFoundException e) {
            message("На телефоне не нашлось приложения для выбора файлов");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (uri == null) {
            finish();
        } else if (request == REQ_EXPORT) {
            exportTo(uri);
        } else {
            importFrom(uri);
        }
    }

    private void importFrom(Uri uri) {
        final String json;
        final String name;
        try {
            if (uri == null) {
                throw new IOException("файл не передан");
            }
            json = FlexProfileStore.readAll(getContentResolver().openInputStream(uri));
            name = FlexProfile.fromJson(json).compile().name;
        } catch (Exception e) {
            message("Не удалось загрузить раскладку: " + e.getMessage());
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Добавить раскладку?")
                .setMessage(name)
                .setPositiveButton("Добавить", (d, w) -> save(json))
                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void save(String json) {
        try {
            FlexProfileStore store = new FlexProfileStore(this);
            FlexProfile p = store.importJson(json);
            store.select(p.name);
            store.setControlsOn(true);
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                    .putBoolean(FlexProfileStore.PREF_ENABLED, true).apply();
            message("Раскладка «" + p.name + "» добавлена и выбрана. Она уже будет на экране, когда вернёшься в стрим или запустишь его.");
        } catch (Exception e) {
            message("Не удалось сохранить раскладку: " + e.getMessage());
        }
    }

    private void exportTo(Uri uri) {
        String name = getIntent().getStringExtra(EXTRA_PROFILE);
        FlexProfile profile = null;
        for (FlexProfile p : new FlexProfileStore(this).all()) {
            if (p.name.equals(name)) {
                profile = p;
            }
        }
        if (profile == null) {
            message("Раскладка «" + name + "» не найдена");
            return;
        }
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("файл не открылся");
            }
            out.write(profile.toJson().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            message("Не удалось сохранить файл: " + e.getMessage());
            return;
        }
        message("Раскладка «" + name + "» сохранена в файл");
    }

    private void message(String text) {
        new AlertDialog.Builder(this)
                .setMessage(text)
                .setPositiveButton(android.R.string.ok, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }
}
