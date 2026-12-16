package com.limelight.binding.input.flex;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

/**
 * On-screen layout editor: drag elements with a finger, drag the corners of a zone to resize
 * it, tap an element to change what it does. Works on a copy of the profile, so "Отмена"
 * restores everything; "Сохранить" writes a user profile (presets are never overwritten).
 */
public final class FlexEditor implements FlexInputView.EditListener {

    public interface Callback {
        /** @param saved the saved profile, or null if editing was cancelled */
        void onEditorClosed(FlexProfile saved);
    }

    private final Activity activity;
    private final ViewGroup root;
    private final FlexInputView view;
    private final FlexProfileStore store;
    private final Callback callback;

    private FlexProfile original;
    private String originalName;
    private FlexProfile edit;
    private boolean changed;

    private LinearLayout toolbar;
    private boolean toolbarAtTop = true;

    public FlexEditor(Activity activity, ViewGroup root, FlexInputView view,
                      FlexProfileStore store, Callback callback) {
        this.activity = activity;
        this.root = root;
        this.view = view;
        this.store = store;
        this.callback = callback;
    }

    public boolean isActive() {
        return toolbar != null;
    }

    /** Starts editing {@code profile} (a preset, a user profile or a brand new one). */
    public void start(FlexProfile profile) {
        original = profile;
        originalName = store.isUserProfile(profile.name) && !store.isPresetName(profile.name) ? profile.name : null;
        edit = profile.copy();
        changed = false;
        view.setProfile(edit);
        view.setEditMode(true, this);
        showToolbar();
        Toast.makeText(activity, "Перетаскивай элементы пальцем. Коснись элемента — откроются его настройки. "
                + "Выдели зону и тяни за кружки в углах, чтобы изменить размер.", Toast.LENGTH_LONG).show();
    }

    // ---------------- toolbar ----------------

    private Button toolButton(String text, View.OnClickListener l) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinWidth(0);
        int p = dp(12);
        b.setPadding(p, 0, p, 0);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(float v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    private void showToolbar() {
        removeToolbar();
        toolbar = new LinearLayout(activity);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(215, 20, 24, 30));
        bg.setCornerRadius(dp(14));
        toolbar.setBackground(bg);
        toolbar.setElevation(dp(16));
        toolbar.addView(toolButton("＋ Добавить", v -> showAddMenu()));
        toolbar.addView(toolButton("Профиль", v -> showProfileDialog()));
        toolbar.addView(toolButton(toolbarAtTop ? "▼" : "▲", v -> {
            toolbarAtTop = !toolbarAtTop;
            showToolbar();
        }));
        toolbar.addView(toolButton("Отмена", v -> cancel()));
        Button save = toolButton("Сохранить", v -> save());
        save.setTextColor(Color.rgb(79, 195, 247));
        toolbar.addView(save);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48),
                Gravity.CENTER_HORIZONTAL | (toolbarAtTop ? Gravity.TOP : Gravity.BOTTOM));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        root.addView(toolbar, lp);
    }

    private void removeToolbar() {
        if (toolbar != null) {
            root.removeView(toolbar);
            toolbar = null;
        }
    }

    private void finish(FlexProfile result) {
        removeToolbar();
        view.setEditMode(false, null);
        view.setProfile(result != null ? result : original);
        callback.onEditorClosed(result);
    }

    private void cancel() {
        if (!changed) {
            finish(null);
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Выйти без сохранения?")
                .setMessage("Изменения в раскладке пропадут.")
                .setPositiveButton("Выйти", (d, w) -> finish(null))
                .setNegativeButton("Продолжить правку", null)
                .show();
    }

    private void save() {
        try {
            FlexProfile saved = store.save(edit, originalName);
            store.select(saved.name);
            Toast.makeText(activity, "Сохранено: " + saved.name, Toast.LENGTH_SHORT).show();
            finish(saved);
        } catch (Exception e) {
            new AlertDialog.Builder(activity)
                    .setTitle("Не удалось сохранить")
                    .setMessage(String.valueOf(e.getMessage()))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    // ---------------- view callbacks ----------------

    @Override
    public void onElementTapped(int index) {
        showElementDialog(index);
    }

    @Override
    public void onLayoutChanged() {
        changed = true;
    }

    private void refresh(int index) {
        changed = true;
        try {
            edit.elements.get(index).compile(index);
        } catch (IllegalArgumentException ignored) {
            // bindings come from the picker, so they are always valid
        }
        view.relayout();
    }

    // ---------------- add ----------------

    private void showAddMenu() {
        final String[] kinds = {"button", "radial", "fire_aim", "stick_keys", "stick_pad", "stick_fixed", "dpad", "mouse", "camera", "scroll"};
        final String[] titles = {
                "Кнопка",
                "Радиальное меню (много кнопок в одной)",
                "Кнопка + прицел (огонь и мышь одним пальцем)",
                "Плавающий стик на клавишах (WASD)",
                "Плавающий стик геймпада",
                "Стик на месте",
                "Крестовина",
                "Зона мыши (тачпад)",
                "Зона камеры (правый стик геймпада)",
                "Полоса прокрутки (колесо)"
        };
        new AlertDialog.Builder(activity)
                .setTitle("Добавить элемент")
                .setItems(titles, (d, which) -> {
                    edit.elements.add(FlexProfile.newElement(kinds[which]));
                    int index = edit.elements.size() - 1;
                    edit.elements.get(index).compile(index);
                    changed = true;
                    view.setProfile(edit);
                    view.setSelected(index);
                    showElementDialog(index);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---------------- profile settings ----------------

    private void showProfileDialog() {
        FlexForms.Form f = new FlexForms.Form(activity);
        f.text("Название профиля", edit.name, v -> {
            edit.name = v;
            changed = true;
        });
        f.slider("Видимость элементов", 0.1f, 1f, 0.05f, edit.opacity, true, v -> {
            edit.opacity = v;
            changed = true;
            view.relayout();
        });
        f.slider("Запас вокруг кнопок для нажатия", 1f, 2f, 0.05f, edit.hitScale, true, v -> {
            edit.hitScale = v;
            changed = true;
        });
        f.toggle("Вибрация при нажатии", edit.haptics, v -> {
            edit.haptics = v;
            changed = true;
        });
        f.toggle("Можно вести палец с кнопки на кнопку", edit.slideBetweenButtons, v -> {
            edit.slideBetweenButtons = v;
            changed = true;
        });
        f.toggle("Подписи зон во время игры", edit.showHints, v -> {
            edit.showHints = v;
            changed = true;
        });
        new AlertDialog.Builder(activity)
                .setTitle("Настройки профиля")
                .setView(f.view())
                .setPositiveButton("Готово", null)
                .show();
    }

    // ---------------- element settings ----------------

    private static final String[] STICK_OUTPUTS = {"keys", "pad_left", "pad_right", "mouse"};
    private static final String[] STICK_OUTPUT_TITLES = {
            "Клавиши (вверх / вниз / влево / вправо)", "Левый стик геймпада", "Правый стик геймпада", "Мышь (скорость)"};
    private static final String[] PAD_OUTPUTS = {"mouse", "scroll", "pad_right", "pad_left"};
    private static final String[] PAD_OUTPUT_TITLES = {
            "Мышь", "Колесо прокрутки", "Правый стик геймпада (камера)", "Левый стик геймпада"};
    private static final String[] MODES = {"hold", "toggle", "turbo"};
    private static final String[] MODE_TITLES = {
            "Держать — нажато, пока держишь палец",
            "Залипание — коснулся: нажато, ещё раз: отпущено",
            "Турбо — быстрые повторы, пока держишь палец"};

    private void showElementDialog(final int index) {
        if (index < 0 || index >= edit.elements.size()) {
            return;
        }
        final FlexProfile.Element el = edit.elements.get(index);
        view.setSelected(index);
        final AlertDialog[] dialog = new AlertDialog[1];
        final Runnable reopen = () -> {
            if (dialog[0] != null) {
                dialog[0].dismiss();
            }
            showElementDialog(index);
        };

        FlexForms.Form f = new FlexForms.Form(activity);
        f.text("Подпись (можно оставить пустой)", el.label, v -> {
            el.label = v;
            refresh(index);
        });

        switch (el.type) {
            case "button":
                buttonForm(f, el, index, reopen);
                break;
            case "radial":
                radialForm(f, el, index, reopen);
                break;
            case "trackpad":
                trackpadForm(f, el, index);
                break;
            default:
                stickForm(f, el, index, reopen);
                break;
        }

        String title;
        switch (el.type) {
            case "button": title = "Кнопка"; break;
            case "radial": title = "Радиальное меню"; break;
            case "stick": title = "Стик"; break;
            case "dpad": title = "Крестовина"; break;
            default: title = "Зона касания"; break;
        }
        dialog[0] = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(f.view())
                .setPositiveButton("Готово", null)
                .setNeutralButton("Копия", (d, w) -> duplicate(index))
                .setNegativeButton("Удалить", (d, w) -> confirmDelete(index))
                .show();
    }

    private void buttonForm(FlexForms.Form f, final FlexProfile.Element el, final int index, final Runnable reopen) {
        f.binding("Что нажимает", el.bind, v -> {
            el.bind = v;
            refresh(index);
        });
        f.choice("Режим", MODES, MODE_TITLES, el.mode, v -> {
            el.mode = v;
            refresh(index);
            reopen.run();
        });
        if (el.mode.equals("turbo")) {
            f.slider("Повторов в секунду", 1f, 30f, 1f, el.turboRate, false, v -> {
                el.turboRate = v;
                refresh(index);
            });
        }
        f.slider("Размер", 0.06f, 0.40f, 0.01f, el.size, false, v -> {
            el.size = v;
            refresh(index);
        });

        f.choice("Пока держишь, движение пальца управляет", DRAGS, DRAG_TITLES, el.drag, v -> {
            el.drag = v;
            refresh(index);
            reopen.run();
        });
        switch (el.drag) {
            case "mouse":
            case "pad_right_swipe":
                f.slider("Чувствительность", 0.2f, 5f, 0.1f, el.dragSensitivity, false, v -> {
                    el.dragSensitivity = v;
                    refresh(index);
                });
                break;
            case "keys":
                f.binding("Вверх", el.up, v -> {
                    el.up = v;
                    refresh(index);
                });
                f.binding("Вниз", el.down, v -> {
                    el.down = v;
                    refresh(index);
                });
                f.binding("Влево", el.left, v -> {
                    el.left = v;
                    refresh(index);
                });
                f.binding("Вправо", el.right, v -> {
                    el.right = v;
                    refresh(index);
                });
                f.toggle("Диагонали", el.diagonals, v -> {
                    el.diagonals = v;
                    refresh(index);
                });
                // fall through
            case "pad_left":
            case "pad_right":
                f.slider("Насколько вести палец до упора", 0.05f, 0.30f, 0.01f, el.radius, false, v -> {
                    el.radius = v;
                    refresh(index);
                });
                f.slider("Мёртвая зона", 0f, 0.6f, 0.01f, el.deadzone, true, v -> {
                    el.deadzone = v;
                    refresh(index);
                });
                break;
            default:
                break;
        }
        if (!el.drag.isEmpty()) {
            f.note("Палец, который нажал кнопку, продолжает управлять, пока не отпустишь. "
                    + "Перекатывать его на соседние кнопки при этом нельзя.");
        }
    }

    private static final String[] DRAGS = {"", "mouse", "pad_right", "pad_right_swipe", "pad_left", "keys"};
    private static final String[] DRAG_TITLES = {
            "Ничем (обычная кнопка)",
            "Мышью (огонь + прицел)",
            "Правым стиком геймпада (как джойстик)",
            "Правым стиком геймпада (камера свайпом)",
            "Левым стиком геймпада (как джойстик)",
            "Клавишами, как стик (например, WASD)"};

    private static final String[] ITEM_MODES = {"click", "toggle"};
    private static final String[] ITEM_MODE_TITLES = {"Нажать один раз", "Залипание: зажать до следующего выбора"};

    private void radialForm(FlexForms.Form f, final FlexProfile.Element el, final int index, final Runnable reopen) {
        f.note("Зажми кнопку меню и веди палец к пункту, отпусти — пункт сработает. "
                + "Или коснись кнопки — меню откроется и подождёт касания пункта.");
        for (int i = 0; i < el.items.size(); i++) {
            final int k = i;
            FlexProfile.RadialItem it = el.items.get(i);
            String name = (it.label == null || it.label.isEmpty()) ? FlexForms.describe(it.bind) : it.label;
            f.action((i + 1) + ". " + name + "  —  " + FlexForms.describe(it.bind)
                    + ("toggle".equals(it.mode) ? "  (залипание)" : ""), () -> showItemDialog(el, index, k, reopen));
        }
        if (el.items.size() < 12) {
            f.action("＋ Добавить пункт", () -> {
                FlexProfile.RadialItem it = new FlexProfile.RadialItem("", "");
                el.items.add(it);
                refresh(index);
                showItemDialog(el, index, el.items.size() - 1, reopen);
            });
        }
        f.slider("Размер кнопки", 0.06f, 0.40f, 0.01f, el.size, false, v -> {
            el.size = v;
            refresh(index);
        });
        f.slider("Размер открытого меню", 0.15f, 0.48f, 0.01f, el.menuRadius, false, v -> {
            el.menuRadius = v;
            refresh(index);
        });
        f.toggle("Не закрывать меню после выбора (до касания центра)", el.stayOpen, v -> {
            el.stayOpen = v;
            refresh(index);
        });
    }

    private void showItemDialog(final FlexProfile.Element el, final int index, final int k, final Runnable reopenMenu) {
        if (k < 0 || k >= el.items.size()) {
            return;
        }
        final FlexProfile.RadialItem it = el.items.get(k);
        FlexForms.Form f = new FlexForms.Form(activity);
        f.binding("Что нажимает", it.bind, v -> {
            it.bind = v;
            refresh(index);
        });
        f.text("Подпись (можно оставить пустой)", it.label, v -> {
            it.label = v;
            refresh(index);
        });
        f.choice("Как нажимает", ITEM_MODES, ITEM_MODE_TITLES, it.mode, v -> {
            it.mode = v;
            refresh(index);
        });
        new AlertDialog.Builder(activity)
                .setTitle("Пункт " + (k + 1))
                .setView(f.view())
                .setPositiveButton("Готово", (d, w) -> reopenMenu.run())
                .setNegativeButton("Удалить пункт", (d, w) -> {
                    el.items.remove(k);
                    refresh(index);
                    reopenMenu.run();
                })
                .setOnCancelListener(d -> reopenMenu.run())
                .show();
    }

    private void trackpadForm(FlexForms.Form f, final FlexProfile.Element el, final int index) {
        f.choice("Что делает", PAD_OUTPUTS, PAD_OUTPUT_TITLES, el.output, v -> {
            el.output = v;
            refresh(index);
        });
        f.slider("Чувствительность", 0.2f, 5f, 0.1f, el.sensitivity, false, v -> {
            el.sensitivity = v;
            refresh(index);
        });
        f.binding("Короткое касание", el.tap, v -> {
            el.tap = v;
            refresh(index);
        });
        f.note("Размер и положение зоны: выдели её и тяни за кружки в углах.");
    }

    private void stickForm(FlexForms.Form f, final FlexProfile.Element el, final int index, final Runnable reopen) {
        final boolean isStick = el.type.equals("stick");
        f.toggle("Плавающий: появляется там, где коснулся пальцем", el.isFloating(), v -> {
            setFloating(el, v);
            refresh(index);
            view.setProfile(edit);
            view.setSelected(index);
            reopen.run();
        });

        if (isStick) {
            f.choice("Что управляет", STICK_OUTPUTS, STICK_OUTPUT_TITLES, el.output, v -> {
                el.output = v;
                refresh(index);
                reopen.run();
            });
        }

        boolean keys = !isStick || el.output.equals("keys");
        if (keys) {
            f.binding("Вверх", el.up, v -> {
                el.up = v;
                refresh(index);
            });
            f.binding("Вниз", el.down, v -> {
                el.down = v;
                refresh(index);
            });
            f.binding("Влево", el.left, v -> {
                el.left = v;
                refresh(index);
            });
            f.binding("Вправо", el.right, v -> {
                el.right = v;
                refresh(index);
            });
            f.toggle("Диагонали (два направления сразу)", el.diagonals, v -> {
                el.diagonals = v;
                refresh(index);
            });
        }
        if (isStick && el.output.equals("mouse")) {
            f.slider("Скорость мыши", 0.2f, 5f, 0.1f, el.sensitivity, false, v -> {
                el.sensitivity = v;
                refresh(index);
            });
        }

        f.slider("Мёртвая зона в центре", 0f, 0.6f, 0.01f, el.deadzone, true, v -> {
            el.deadzone = v;
            refresh(index);
        });

        if (el.isFloating()) {
            f.slider("Радиус стика", 0.06f, 0.30f, 0.01f, el.radius, false, v -> {
                el.radius = v;
                refresh(index);
            });
            if (isStick) {
                f.toggle("Стик едет за пальцем, если тянуть дальше края", el.follow, v -> {
                    el.follow = v;
                    refresh(index);
                });
            }
            f.note("Где стик может появляться: выдели зону и тяни за кружки в углах.");
        } else {
            f.slider("Размер", 0.10f, 0.50f, 0.01f, el.size, false, v -> {
                el.size = v;
                refresh(index);
            });
        }

        if (isStick) {
            if (!el.output.equals("keys")) {
                f.slider("Точность у центра (1 — линейно)", 1f, 3f, 0.1f, el.curve, false, v -> {
                    el.curve = v;
                    refresh(index);
                });
            }
            f.slider("Край стика: с какого наклона жать доп. клавишу (0 — выкл.)", 0f, 1f, 0.05f, el.outerRing, true, v -> {
                el.outerRing = v;
                refresh(index);
            });
            f.binding("Доп. клавиша на краю (например, бег)", el.outer, v -> {
                el.outer = v;
                refresh(index);
            });
        }
    }

    private static void setFloating(FlexProfile.Element el, boolean floating) {
        if (floating == el.isFloating()) {
            return;
        }
        if (floating) {
            float hw = 0.2f, hh = 0.3f;
            float l = Math.max(0f, el.x - hw), t = Math.max(0f, el.y - hh);
            float r = Math.min(1f, el.x + hw), b = Math.min(1f, el.y + hh);
            el.region = new float[]{l, t, r, b};
        } else {
            el.x = (el.region[0] + el.region[2]) / 2f;
            el.y = (el.region[1] + el.region[3]) / 2f;
            el.size = Math.max(0.2f, Math.min(0.35f, el.radius * 2f));
            el.region = null;
        }
    }

    private void duplicate(int index) {
        FlexProfile.Element src = edit.elements.get(index);
        FlexProfile tmp = new FlexProfile();
        tmp.elements.add(src);
        FlexProfile.Element copy = tmp.copy().elements.get(0);
        if (copy.isFloating()) {
            float dx = Math.min(0.05f, 1f - copy.region[2]);
            float dy = Math.min(0.05f, 1f - copy.region[3]);
            copy.region[0] += dx;
            copy.region[2] += dx;
            copy.region[1] += dy;
            copy.region[3] += dy;
        } else {
            copy.x = Math.min(1f, copy.x + 0.05f);
            copy.y = Math.min(1f, copy.y + 0.05f);
        }
        edit.elements.add(copy);
        int ni = edit.elements.size() - 1;
        copy.compile(ni);
        changed = true;
        view.setProfile(edit);
        view.setSelected(ni);
    }

    private void confirmDelete(final int index) {
        new AlertDialog.Builder(activity)
                .setTitle("Удалить элемент?")
                .setPositiveButton("Удалить", (d, w) -> {
                    edit.elements.remove(index);
                    changed = true;
                    view.setProfile(edit);
                    view.setSelected(-1);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
