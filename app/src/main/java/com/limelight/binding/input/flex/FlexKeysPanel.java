package com.limelight.binding.input.flex;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A bottom panel with keys that the phone keyboard doesn't have: F1–F12, numpad, navigation,
 * Windows shortcuts. Keys are held while the finger is on them. Ctrl / Shift / Alt / Win are
 * one-shot: tap them, then a key, and they are added to that key.
 */
public final class FlexKeysPanel {

    private static final int BG = Color.argb(235, 18, 26, 36);
    private static final int KEY = Color.rgb(38, 56, 78);
    private static final int KEY_DOWN = Color.rgb(79, 195, 247);
    private static final int TAB = Color.rgb(31, 74, 120);
    private static final int TAB_ON = Color.rgb(43, 108, 176);

    private static final String[] TABS = {"F1–F12", "Цифры", "Стрелки", "Windows", "Правка"};

    // {label, binding}; null = empty cell
    private static final String[][][][] PAGES = {
            { // F keys
                    {{"F1", "F1"}, {"F2", "F2"}, {"F3", "F3"}, {"F4", "F4"}, {"F5", "F5"}, {"F6", "F6"}},
                    {{"F7", "F7"}, {"F8", "F8"}, {"F9", "F9"}, {"F10", "F10"}, {"F11", "F11"}, {"F12", "F12"}},
            },
            { // numpad
                    {{"7", "NUM7"}, {"8", "NUM8"}, {"9", "NUM9"}, {"/", "NUMDIV"}, {"*", "NUMMUL"}},
                    {{"4", "NUM4"}, {"5", "NUM5"}, {"6", "NUM6"}, {"−", "NUMMINUS"}, {"+", "NUMPLUS"}},
                    {{"1", "NUM1"}, {"2", "NUM2"}, {"3", "NUM3"}, {"0", "NUM0"}, {".", "NUMDOT"}},
            },
            { // navigation
                    {{"Insert", "INSERT"}, {"Home", "HOME"}, {"PgUp", "PGUP"}, null, {"↑", "UP"}, null},
                    {{"Delete", "DELETE"}, {"End", "END"}, {"PgDn", "PGDN"}, {"←", "LEFT"}, {"↓", "DOWN"}, {"→", "RIGHT"}},
            },
            { // Windows
                    {{"Ctrl+Alt+Del", "LCTRL+LALT+DELETE"}, {"Диспетчер задач", "LCTRL+LSHIFT+ESC"},
                            {"Alt+F4", "LALT+F4"}, {"Alt+Tab", "LALT+TAB"}, {"Win", "LWIN"}},
                    {{"Рабочий стол", "LWIN+D"}, {"Проводник", "LWIN+E"}, {"Выполнить", "LWIN+R"},
                            {"Скриншот области", "LWIN+LSHIFT+S"}, {"PrtSc", "PRINTSCREEN"}},
            },
            { // editing
                    {{"Esc", "ESC"}, {"Tab", "TAB"}, {"Enter", "ENTER"}, {"⌫", "BACKSPACE"}, {"Пробел", "SPACE"}, {"Del", "DELETE"}},
                    {{"Выделить всё", "LCTRL+A"}, {"Копировать", "LCTRL+C"}, {"Вырезать", "LCTRL+X"},
                            {"Вставить", "LCTRL+V"}, {"Отменить", "LCTRL+Z"}, {"Сохранить", "LCTRL+S"}},
            },
    };

    private static final String[] MODS = {"LCTRL", "LSHIFT", "LALT", "LWIN"};
    private static final String[] MOD_TITLES = {"Ctrl", "Shift", "Alt", "Win"};

    private final Activity activity;
    private final ViewGroup root;
    private final FlexEngine engine;
    private final float density;

    private LinearLayout panel;
    private LinearLayout grid;
    private final TextView[] tabViews = new TextView[TABS.length];
    private final TextView[] modViews = new TextView[MODS.length];
    private final boolean[] modOn = new boolean[MODS.length];
    private static int page = 0;
    private final java.util.List<FlexBinding> heldNow = new java.util.ArrayList<>();

    public FlexKeysPanel(Activity activity, ViewGroup root, FlexEngine engine) {
        this.activity = activity;
        this.root = root;
        this.engine = engine;
        this.density = activity.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    public boolean isShown() {
        return panel != null;
    }

    public void toggle() {
        if (isShown()) {
            hide();
        } else {
            show();
        }
    }

    public void hide() {
        if (panel != null) {
            root.removeView(panel);
            panel = null;
            // let go of keys still held on the panel, and nothing else
            for (FlexBinding b : heldNow) {
                engine.release(b);
            }
            heldNow.clear();
        }
    }

    private GradientDrawable bg(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView cell(String text, int color, float sp) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        t.setBackground(bg(color, 8));
        return t;
    }

    public void show() {
        if (panel != null) {
            return;
        }
        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(BG);
        g.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        panel.setBackground(g);
        panel.setElevation(dp(20));
        panel.setClickable(true); // touches on the panel don't reach the game layer
        int p = dp(10);
        panel.setPadding(p, p, p, p);

        // top bar: tabs, one-shot modifiers, close
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = cell(TABS[i], TAB, 14);
            t.setOnClickListener(v -> {
                page = idx;
                fillGrid();
            });
            tabViews[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.2f);
            if (i > 0) lp.leftMargin = dp(6);
            bar.addView(t, lp);
        }
        for (int i = 0; i < MODS.length; i++) {
            final int idx = i;
            TextView t = cell(MOD_TITLES[i], KEY, 14);
            t.setOnClickListener(v -> {
                modOn[idx] = !modOn[idx];
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                refreshMods();
            });
            modViews[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.8f);
            lp.leftMargin = dp(i == 0 ? 14 : 6);
            bar.addView(t, lp);
        }
        TextView close = cell("✕", TAB, 18);
        close.setOnClickListener(v -> hide());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.MATCH_PARENT);
        clp.leftMargin = dp(14);
        bar.addView(close, clp);
        panel.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        grid = new LinearLayout(activity);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        glp.topMargin = dp(10);
        panel.addView(grid, glp);

        int h = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.5f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h, Gravity.BOTTOM);
        root.addView(panel, lp);
        fillGrid();
        refreshMods();
    }

    private void refreshMods() {
        for (int i = 0; i < MODS.length; i++) {
            modViews[i].setBackground(bg(modOn[i] ? KEY_DOWN : KEY, 8));
            modViews[i].setText(modOn[i] ? MOD_TITLES[i] + " ✓" : MOD_TITLES[i]);
        }
    }

    private void fillGrid() {
        for (int i = 0; i < TABS.length; i++) {
            tabViews[i].setBackground(bg(i == page ? TAB_ON : TAB, 8));
            tabViews[i].setTypeface(i == page ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        grid.removeAllViews();
        String[][][] rows = PAGES[page];
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < rows[r].length; c++) {
                String[] k = rows[r][c];
                View v;
                if (k == null) {
                    v = new View(activity);
                } else {
                    v = keyView(k[0], k[1]);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) lp.leftMargin = dp(8);
                row.addView(v, lp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rlp.topMargin = dp(8);
            grid.addView(row, rlp);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private View keyView(String label, final String binding) {
        final TextView t = cell(label, KEY, label.length() > 10 ? 14 : 18);
        final FlexBinding[] held = new FlexBinding[1];
        t.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < MODS.length; i++) {
                        if (modOn[i] && !binding.contains(MODS[i])) {
                            sb.append(MODS[i]).append('+');
                        }
                    }
                    sb.append(binding);
                    held[0] = FlexBinding.parse(sb.toString());
                    engine.press(held[0]);
                    heldNow.add(held[0]);
                    t.setBackground(bg(KEY_DOWN, 8));
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (held[0] != null) {
                        engine.release(held[0]);
                        heldNow.remove(held[0]);
                        held[0] = null;
                        // one-shot modifiers are used up by the key
                        boolean any = false;
                        for (int i = 0; i < modOn.length; i++) {
                            any |= modOn[i];
                            modOn[i] = false;
                        }
                        if (any) {
                            refreshMods();
                        }
                    }
                    t.setBackground(bg(KEY, 8));
                    return true;
                default:
                    return true;
            }
        });
        return t;
    }
}
