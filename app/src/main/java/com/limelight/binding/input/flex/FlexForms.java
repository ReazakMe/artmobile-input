package com.limelight.binding.input.flex;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Small helpers to build settings forms in code, and a key picker that works with taps only
 * (no typing of key names needed).
 */
public final class FlexForms {

    private FlexForms() {
    }

    public interface Setter<T> {
        void set(T value);
    }

    /** A vertical form inside a ScrollView. */
    static final class Form {
        final Context ctx;
        final LinearLayout root;
        private final float density;

        Form(Context ctx) {
            this.ctx = ctx;
            this.density = ctx.getResources().getDisplayMetrics().density;
            root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            int p = dp(20);
            root.setPadding(p, dp(8), p, dp(8));
        }

        int dp(float v) {
            return Math.round(v * density);
        }

        View view() {
            ScrollView sv = new ScrollView(ctx);
            sv.addView(root);
            return sv;
        }

        private LinearLayout.LayoutParams rowParams() {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            return lp;
        }

        TextView note(String s) {
            TextView tv = new TextView(ctx);
            tv.setText(s);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tv.setAlpha(0.75f);
            root.addView(tv, rowParams());
            return tv;
        }

        void text(String label, String value, final Setter<String> setter) {
            TextView tv = new TextView(ctx);
            tv.setText(label);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            root.addView(tv, rowParams());
            EditText et = new EditText(ctx);
            et.setSingleLine(true);
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            et.setText(value);
            et.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    setter.set(s.toString());
                }
            });
            root.addView(et, rowParams());
        }

        /** Slider with a value label; {@code percent} shows 0..1 values as percents. */
        void slider(final String label, final float min, final float max, final float step,
                    float value, final boolean percent, final Setter<Float> setter) {
            final TextView tv = new TextView(ctx);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            root.addView(tv, rowParams());
            final SeekBar sb = new SeekBar(ctx);
            final int steps = Math.max(1, Math.round((max - min) / step));
            sb.setMax(steps);
            sb.setProgress(Math.round((Math.max(min, Math.min(max, value)) - min) / step));
            tv.setText(label + ": " + fmt(value, percent));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    float v = min + progress * step;
                    v = Math.round(v * 1000f) / 1000f;
                    tv.setText(label + ": " + fmt(v, percent));
                    if (fromUser) {
                        setter.set(v);
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });
            LinearLayout.LayoutParams lp = rowParams();
            lp.height = dp(40);
            root.addView(sb, lp);
        }

        private static String fmt(float v, boolean percent) {
            if (percent) {
                return Math.round(v * 100f) + "%";
            }
            if (Math.abs(v - Math.round(v)) < 0.001f) {
                return String.valueOf(Math.round(v));
            }
            return String.format(Locale.ROOT, "%.2f", v);
        }

        void toggle(String label, boolean value, final Setter<Boolean> setter) {
            Switch sw = new Switch(ctx);
            sw.setText(label);
            sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            sw.setChecked(value);
            sw.setMinHeight(dp(44));
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                    setter.set(isChecked);
                }
            });
            root.addView(sw, rowParams());
        }

        /** A button "Label: current" that opens a list of choices. */
        void choice(final String label, final String[] values, final String[] titles,
                    String current, final Setter<String> setter) {
            final Button b = new Button(ctx);
            b.setAllCaps(false);
            int sel = 0;
            for (int i = 0; i < values.length; i++) {
                if (values[i].equals(current)) {
                    sel = i;
                }
            }
            b.setText(label + ": " + titles[sel]);
            final int[] selected = {sel};
            b.setOnClickListener(v -> new AlertDialog.Builder(ctx)
                    .setTitle(label)
                    .setSingleChoiceItems(titles, selected[0], (d, which) -> {
                        selected[0] = which;
                        b.setText(label + ": " + titles[which]);
                        d.dismiss();
                        setter.set(values[which]);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show());
            root.addView(b, rowParams());
        }

        /** A button "Label: binding" that opens the key picker. */
        void binding(final String label, String current, final Setter<String> setter) {
            final Button b = new Button(ctx);
            b.setAllCaps(false);
            b.setText(label + ": " + describe(current));
            b.setOnClickListener(v -> pickBinding(ctx, label, value -> {
                b.setText(label + ": " + describe(value));
                setter.set(value);
            }));
            root.addView(b, rowParams());
        }

        void action(String text, final Runnable r) {
            Button b = new Button(ctx);
            b.setAllCaps(false);
            b.setText(text);
            b.setOnClickListener(v -> r.run());
            root.addView(b, rowParams());
        }
    }

    /** Human-readable form of a binding string. */
    static String describe(String binding) {
        if (binding == null || binding.trim().isEmpty() || binding.trim().equalsIgnoreCase("none")) {
            return "— ничего —";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : binding.split("\\+")) {
            if (sb.length() > 0) {
                sb.append(" + ");
            }
            sb.append(titleOf(part.trim()));
        }
        return sb.toString();
    }

    private static String titleOf(String code) {
        for (String[][] group : KEY_GROUPS_DATA) {
            for (String[] k : group) {
                if (k[0].equalsIgnoreCase(code)) {
                    return k[1];
                }
            }
        }
        for (String[] k : MOUSE) {
            if (k[0].equalsIgnoreCase(code)) return k[1];
        }
        for (String[] k : PAD) {
            if (k[0].equalsIgnoreCase(code)) return k[1];
        }
        return code;
    }

    // ---------------- key picker ----------------

    private static final String[] KEY_GROUP_TITLES = {
            "Буквы", "Цифры", "Служебные (Пробел, Enter, Esc…)", "Модификаторы (Shift, Ctrl, Alt, Win)",
            "Стрелки и навигация", "F1–F12", "Цифровой блок", "Символы", "Медиа и громкость", "F13–F24"
    };

    private static String[][] letters() {
        String[][] r = new String[26][];
        for (int i = 0; i < 26; i++) {
            String c = String.valueOf((char) ('A' + i));
            r[i] = new String[]{c, c};
        }
        return r;
    }

    private static String[][] digits() {
        String[][] r = new String[10][];
        for (int i = 0; i < 10; i++) {
            r[i] = new String[]{String.valueOf(i), String.valueOf(i)};
        }
        return r;
    }

    private static String[][] fkeys(int from, int to) {
        String[][] r = new String[to - from + 1][];
        for (int i = from; i <= to; i++) {
            r[i - from] = new String[]{"F" + i, "F" + i};
        }
        return r;
    }

    private static String[][] numpad() {
        String[][] r = new String[15][];
        for (int i = 0; i < 10; i++) {
            r[i] = new String[]{"NUM" + i, "Num " + i};
        }
        r[10] = new String[]{"NUMPLUS", "Num +"};
        r[11] = new String[]{"NUMMINUS", "Num −"};
        r[12] = new String[]{"NUMMUL", "Num *"};
        r[13] = new String[]{"NUMDIV", "Num /"};
        r[14] = new String[]{"NUMDOT", "Num ."};
        return r;
    }

    private static final String[][][] KEY_GROUPS_DATA = {
            letters(),
            digits(),
            {
                    {"SPACE", "Пробел"}, {"ENTER", "Enter"}, {"ESC", "Esc"}, {"TAB", "Tab"},
                    {"BACKSPACE", "Backspace"}, {"DELETE", "Delete"}, {"INSERT", "Insert"},
                    {"CAPS", "Caps Lock"}, {"MENU", "Контекстное меню"}, {"PRINTSCREEN", "Print Screen"},
                    {"PAUSE", "Pause"}
            },
            {
                    {"LSHIFT", "Shift"}, {"LCTRL", "Ctrl"}, {"LALT", "Alt"}, {"LWIN", "Win"},
                    {"RSHIFT", "Правый Shift"}, {"RCTRL", "Правый Ctrl"}, {"RALT", "Правый Alt"}
            },
            {
                    {"UP", "Стрелка вверх"}, {"DOWN", "Стрелка вниз"}, {"LEFT", "Стрелка влево"},
                    {"RIGHT", "Стрелка вправо"}, {"HOME", "Home"}, {"END", "End"},
                    {"PGUP", "Page Up"}, {"PGDN", "Page Down"}
            },
            fkeys(1, 12),
            numpad(),
            {
                    {"MINUS", "- (минус)"}, {"EQUALS", "= (равно)"}, {"LBRACKET", "[ (х)"},
                    {"RBRACKET", "] (ъ)"}, {"SEMICOLON", "; (ж)"}, {"QUOTE", "' (э)"},
                    {"COMMA", ", (б)"}, {"PERIOD", ". (ю)"}, {"SLASH", "/ (.)"},
                    {"BACKSLASH", "\\"}, {"TILDE", "~ (ё)"}
            },
            {
                    {"PLAYPAUSE", "Пауза/воспроизведение"}, {"NEXTTRACK", "Следующий трек"},
                    {"PREVTRACK", "Предыдущий трек"}, {"VOLUP", "Громче"}, {"VOLDOWN", "Тише"},
                    {"MUTE", "Без звука"}
            },
            fkeys(13, 24),
    };

    private static final String[][] MOUSE = {
            {"mouse:LEFT", "Левая кнопка мыши"}, {"mouse:RIGHT", "Правая кнопка мыши"},
            {"mouse:MIDDLE", "Средняя кнопка (колесо)"}, {"mouse:X1", "Боковая кнопка «назад»"},
            {"mouse:X2", "Боковая кнопка «вперёд»"},
            {"wheel:UP", "Колесо вверх"}, {"wheel:DOWN", "Колесо вниз"}
    };

    private static final String[][] PAD = {
            {"pad:A", "Геймпад A"}, {"pad:B", "Геймпад B"}, {"pad:X", "Геймпад X"}, {"pad:Y", "Геймпад Y"},
            {"pad:LB", "LB"}, {"pad:RB", "RB"}, {"pad:LT", "LT (левый курок)"}, {"pad:RT", "RT (правый курок)"},
            {"pad:START", "Start / Menu"}, {"pad:BACK", "Back / View"}, {"pad:GUIDE", "Кнопка Xbox / Home"},
            {"pad:LS", "Нажатие левого стика (L3)"}, {"pad:RS", "Нажатие правого стика (R3)"},
            {"pad:DPAD_UP", "Крестовина вверх"}, {"pad:DPAD_DOWN", "Крестовина вниз"},
            {"pad:DPAD_LEFT", "Крестовина влево"}, {"pad:DPAD_RIGHT", "Крестовина вправо"},
            {"pad:TOUCHPAD", "Тачпад DualShock"}
    };

    /** Tap-only picker: kind → group → key. Combos: tick modifiers, then pick the key. */
    static void pickBinding(final Context ctx, final String title, final Setter<String> done) {
        String[] kinds = {"Клавиша", "Сочетание клавиш (Ctrl / Shift / Alt / Win + …)",
                "Мышь и колесо", "Кнопка геймпада", "Ничего"};
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setItems(kinds, (d, which) -> {
                    switch (which) {
                        case 0:
                            pickKey(ctx, title, done);
                            break;
                        case 1:
                            pickCombo(ctx, title, done);
                            break;
                        case 2:
                            pickFrom(ctx, title, MOUSE, done);
                            break;
                        case 3:
                            pickFrom(ctx, title, PAD, done);
                            break;
                        default:
                            done.set("");
                            break;
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void pickKey(final Context ctx, final String title, final Setter<String> done) {
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setItems(KEY_GROUP_TITLES, (d, g) -> pickFrom(ctx, KEY_GROUP_TITLES[g], KEY_GROUPS_DATA[g], done))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void pickFrom(Context ctx, String title, final String[][] items, final Setter<String> done) {
        String[] titles = new String[items.length];
        for (int i = 0; i < items.length; i++) {
            titles[i] = items[i][1];
        }
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setItems(titles, (d, which) -> done.set(items[which][0]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void pickCombo(final Context ctx, final String title, final Setter<String> done) {
        final String[] mods = {"LCTRL", "LSHIFT", "LALT", "LWIN"};
        final String[] modTitles = {"Ctrl", "Shift", "Alt", "Win"};
        final boolean[] checked = new boolean[mods.length];
        new AlertDialog.Builder(ctx)
                .setTitle("Какие клавиши зажать?")
                .setMultiChoiceItems(modTitles, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Дальше: основная клавиша", (d, w) -> {
                    final List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < mods.length; i++) {
                        if (checked[i]) {
                            chosen.add(mods[i]);
                        }
                    }
                    pickKey(ctx, title, key -> {
                        StringBuilder sb = new StringBuilder();
                        for (String m : chosen) {
                            if (!m.equals(key)) {
                                sb.append(m).append('+');
                            }
                        }
                        sb.append(key);
                        done.set(sb.toString());
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
