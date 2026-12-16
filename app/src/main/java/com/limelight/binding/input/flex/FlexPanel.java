package com.limelight.binding.input.flex;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Quick panel opened by the "…" corner button, laid out roughly like the Steam Link one:
 * touch controls on/off with the profile, mouse mode, layout editor and sliders.
 */
public final class FlexPanel {

    public interface Host {
        FlexProfileStore store();

        FlexInputView view();

        void selectProfile(FlexProfile p);

        void setControlsOn(boolean on);

        void setMouseMode(int mode);

        void setMouseSpeed(float speed);

        void setOpacityOverride(float opacity);

        void setLongPressAction(int action);

        void openTextInput();

        void openKeysPanel();

        void clipboardPhoneToPc();

        void clipboardPcToPhone();

        void openEditor();

        void openProfilesMenu();

        void newProfile();

        void disconnect();

        void quit();

        void toggleHud();

        void openStreamMenu();

        void toggleKeyboard();

        float getBrightness();

        void setBrightness(float value);

        float getVolume();

        void setVolume(float value);
    }

    private static final int BLUE = Color.rgb(43, 108, 176);
    private static final int BLUE_DARK = Color.rgb(31, 74, 120);
    private static final int CARD = Color.argb(240, 22, 32, 43);

    private final Activity activity;
    private final Host host;
    private final float density;
    private Dialog dialog;

    private TextView controlsState, profileName, mouseState;
    private final TextView[] modeTiles = new TextView[3];

    public FlexPanel(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        this.density = activity.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    public void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    public void show() {
        dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.argb(150, 0, 0, 0)));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        FrameLayout root = new FrameLayout(activity);
        root.setOnClickListener(v -> dismiss());

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setBackground(rounded(CARD, 18));
        int p = dp(16);
        card.setPadding(p, p, p, p);

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                Math.round(dm.widthPixels * 0.9f), Math.round(dm.heightPixels * 0.88f), Gravity.CENTER);
        root.addView(card, cardLp);

        card.addView(header(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(14);
        card.addView(body, bodyLp);

        body.addView(controlsColumn(), weighted(1f, 0));
        body.addView(mouseColumn(), weighted(1f, 14));
        LinearLayout.LayoutParams slidersLp = new LinearLayout.LayoutParams(dp(4 * 62), ViewGroup.LayoutParams.MATCH_PARENT);
        slidersLp.leftMargin = dp(14);
        body.addView(slidersColumn(), slidersLp);

        dialog.setContentView(root);
        refresh();
        dialog.show();
    }

    private LinearLayout.LayoutParams weighted(float weight, int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.leftMargin = dp(leftMarginDp);
        return lp;
    }

    // ---------------- building blocks ----------------

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView tile(String text, float sp, int color, View.OnClickListener l) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(color, 6));
        t.setClickable(true);
        if (l != null) {
            t.setOnClickListener(l);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            TypedValue tv = new TypedValue();
            activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            if (tv.resourceId != 0) {
                t.setForeground(activity.getDrawable(tv.resourceId));
            }
        }
        return t;
    }

    private LinearLayout.LayoutParams rowItem(int widthDp, float weight, int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                widthDp > 0 ? dp(widthDp) : 0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.leftMargin = dp(leftMarginDp);
        return lp;
    }

    private View header() {
        LinearLayout h = new LinearLayout(activity);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(tile("🔌", 22, BLUE, v -> powerMenu()), rowItem(54, 0, 0));
        h.addView(tile("📊", 22, BLUE, v -> {
            host.toggleHud();
        }), rowItem(54, 0, 8));
        h.addView(tile("☰", 24, BLUE, v -> {
            dismiss();
            host.openStreamMenu();
        }), rowItem(54, 0, 8));
        h.addView(tile("⌨️", 22, BLUE, v -> {
            dismiss();
            host.openTextInput();
        }), rowItem(54, 0, 8));
        h.addView(tile("🎹", 22, BLUE, v -> {
            dismiss();
            host.openKeysPanel();
        }), rowItem(54, 0, 8));
        h.addView(tile("📋", 22, BLUE, v -> clipboardMenu()), rowItem(54, 0, 8));

        TextView title = new TextView(activity);
        title.setText("ArtMobile");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(18), 0, 0, 0);
        h.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        h.addView(tile("✕", 24, BLUE, v -> dismiss()), rowItem(54, 0, 8));
        return h;
    }

    private TextView label(String text, float sp, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    /** Big tile: title, state, and "‹ value ›" with arrows. */
    private LinearLayout bigTile(String title, TextView state, TextView value,
                                 View.OnClickListener onTap, View.OnClickListener prev, View.OnClickListener next) {
        LinearLayout t = new LinearLayout(activity);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(BLUE, 6));
        t.setClickable(true);
        t.setOnClickListener(onTap);
        t.setPadding(dp(8), dp(8), dp(8), dp(8));
        t.addView(label(title, 20, false));
        t.addView(state);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = label("‹", 40, false);
        l.setClickable(true);
        l.setOnClickListener(prev);
        l.setPadding(dp(12), 0, dp(12), 0);
        TextView r = label("›", 40, false);
        r.setClickable(true);
        r.setOnClickListener(next);
        r.setPadding(dp(12), 0, dp(12), 0);
        row.addView(l);
        row.addView(value, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(r);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        t.addView(row, rowLp);
        return t;
    }

    // ---------------- touch controls column ----------------

    private View controlsColumn() {
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);

        controlsState = label("", 18, true);
        profileName = label("", 17, false);
        profileName.setMaxLines(3);
        col.addView(bigTile("Сенсорное управление", controlsState, profileName,
                v -> {
                    host.setControlsOn(!host.view().isControlsOn());
                    refresh();
                },
                v -> stepProfile(-1),
                v -> stepProfile(1)),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(tile("Профили…", 15, BLUE_DARK, v -> {
            dismiss();
            host.openProfilesMenu();
        }), rowItem(0, 1f, 0));
        row.addView(tile("＋ Новый", 15, BLUE_DARK, v -> {
            dismiss();
            host.newProfile();
        }), rowItem(0, 1f, 8));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        rowLp.topMargin = dp(8);
        col.addView(row, rowLp);

        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        wide.topMargin = dp(8);
        col.addView(tile("Настройка раскладки", 19, BLUE, v -> {
            dismiss();
            host.openEditor();
        }), wide);
        return col;
    }

    private void stepProfile(int delta) {
        List<FlexProfile> all = host.store().all();
        String current = host.view().getProfile() != null ? host.view().getProfile().name : "";
        int idx = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).name.equals(current)) {
                idx = i;
            }
        }
        idx = (idx + delta + all.size()) % all.size();
        host.selectProfile(all.get(idx));
        if (!host.view().isControlsOn()) {
            host.setControlsOn(true);
        }
        refresh();
    }

    // ---------------- mouse column ----------------

    private static final String[] MODE_NAMES = {"Выкл.", "Тачпад", "Прямое касание"};

    private View mouseColumn() {
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);

        mouseState = label("", 18, true);
        TextView icon = label("🖱️", 34, false);
        col.addView(bigTile("Мышь", mouseState, icon,
                v -> setMode(host.view().getMouseMode() == FlexInputView.MOUSE_OFF
                        ? FlexInputView.MOUSE_TRACKPAD : FlexInputView.MOUSE_OFF),
                v -> setMode((host.view().getMouseMode() + 2) % 3),
                v -> setMode((host.view().getMouseMode() + 1) % 3)),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String[] short_ = {"Выкл.", "Тачпад", "Касание"};
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            modeTiles[i] = tile(short_[i], 15, BLUE_DARK, v -> setMode(mode));
            row.addView(modeTiles[i], rowItem(0, 1f, i == 0 ? 0 : 8));
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        rowLp.topMargin = dp(8);
        col.addView(row, rowLp);

        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        wide.topMargin = dp(8);
        col.addView(tile("Жесты мыши", 19, BLUE, v -> showGestures()), wide);
        return col;
    }

    private void setMode(int mode) {
        host.setMouseMode(mode);
        refresh();
    }

    private void showGestures() {
        FlexForms.Form f = new FlexForms.Form(activity);
        f.note("Мышь работает там, где нет кнопок и зон раскладки. "
                + "Чтобы мышь была на всём экране, выключи сенсорное управление.\n\n"
                + "Тачпад:\n"
                + "• веди пальцем — курсор движется;\n"
                + "• короткое касание — левый клик (если курсор не двигался; движение курсора никогда не кликает);\n"
                + "• задержи палец на месте — вибрация; потом веди палец — перетаскивание "
                + "(левая кнопка зажата, отпусти палец — бросить); отпустил без движения — ничего не нажмётся;\n"
                + "• касание вторым пальцем — правый клик;\n"
                + "• второй палец вверх-вниз — прокрутка.\n\n"
                + "Прямое касание: курсор прыгает под палец, левая кнопка зажата, пока палец на экране.\n\n"
                + "Скорость курсора — ползунок 🖱️ справа.");
        f.choice("Если задержать палец", new String[]{"0", "1"},
                new String[]{"Вибрация, потом вести — перетаскивание", "Правый клик"},
                String.valueOf(host.store().getLongPressAction()),
                v -> host.setLongPressAction(Integer.parseInt(v)));
        new AlertDialog.Builder(activity)
                .setTitle("Жесты мыши")
                .setView(f.view())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // ---------------- sliders ----------------

    private View slidersColumn() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        FlexProfile prof = host.view().getProfile();
        float op = host.store().getOpacityOverride();
        if (op < 0) {
            op = prof != null ? prof.opacity : 0.45f;
        }
        float speed = host.store().getMouseSpeed();

        row.addView(sliderColumn("☀️", host.getBrightness(), v -> host.setBrightness(Math.max(0.02f, v))), rowItem(0, 1f, 0));
        row.addView(sliderColumn("🔊", host.getVolume(), host::setVolume), rowItem(0, 1f, 6));
        row.addView(sliderColumn("👁️", op, v -> host.setOpacityOverride(Math.max(0.05f, v))), rowItem(0, 1f, 6));
        // mouse speed 0.3 .. 5
        row.addView(sliderColumn("🖱️", (speed - 0.3f) / 4.7f, v -> host.setMouseSpeed(0.3f + v * 4.7f)), rowItem(0, 1f, 6));
        return row;
    }

    private View sliderColumn(String icon, float value, FlexForms.Setter<Float> setter) {
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tile(icon, 20, BLUE, null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        VSlider s = new VSlider(activity, value, setter);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = dp(8);
        col.addView(s, lp);
        return col;
    }

    private void refresh() {
        if (dialog == null) {
            return;
        }
        FlexInputView v = host.view();
        controlsState.setText(v.isControlsOn() ? "Вкл." : "Выкл.");
        profileName.setText(v.getProfile() != null ? v.getProfile().name : "");
        int mode = v.getMouseMode();
        mouseState.setText(MODE_NAMES[Math.max(0, Math.min(2, mode))]);
        for (int i = 0; i < 3; i++) {
            modeTiles[i].setBackground(rounded(i == mode ? BLUE : BLUE_DARK, 6));
            modeTiles[i].setTypeface(i == mode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void clipboardMenu() {
        new AlertDialog.Builder(activity)
                .setTitle("Буфер обмена")
                .setItems(new String[]{
                        "📥 Телефон → ПК (потом Ctrl+V на ПК)",
                        "📤 ПК → телефон",
                        "📝 Окно ввода текста"}, (d, which) -> {
                    dismiss();
                    switch (which) {
                        case 0:
                            host.clipboardPhoneToPc();
                            break;
                        case 1:
                            host.clipboardPcToPhone();
                            break;
                        default:
                            host.openTextInput();
                            break;
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void powerMenu() {
        new AlertDialog.Builder(activity)
                .setTitle("Трансляция")
                .setItems(new String[]{
                        "Отключиться (игра на ПК продолжит работать)",
                        "Завершить сеанс (закрыть игру на ПК)"}, (d, which) -> {
                    dismiss();
                    if (which == 0) {
                        host.disconnect();
                    } else {
                        host.quit();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** A vertical slider like the Steam Link ones: drag anywhere along it. */
    static final class VSlider extends View {
        private float value;
        private final FlexForms.Setter<Float> setter;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float d;

        VSlider(Context ctx, float value, FlexForms.Setter<Float> setter) {
            super(ctx);
            this.value = Math.max(0f, Math.min(1f, value));
            this.setter = setter;
            this.d = ctx.getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = Math.min(getWidth(), 40f * d);
            float cx = getWidth() / 2f;
            float pad = 4f * d;
            rect.set(cx - w / 2f, pad, cx + w / 2f, getHeight() - pad);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(255, 20, 40, 64));
            c.drawRoundRect(rect, w / 2f, w / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f * d);
            paint.setColor(Color.argb(200, 120, 150, 180));
            c.drawRoundRect(rect, w / 2f, w / 2f, paint);

            float knobR = w / 2f - 3f * d;
            float top = rect.top + knobR + 3f * d, bottom = rect.bottom - knobR - 3f * d;
            float y = bottom - value * (bottom - top);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(BLUE);
            c.drawRoundRect(new RectF(rect.left + 3f * d, y, rect.right - 3f * d, rect.bottom - 3f * d),
                    knobR, knobR, paint);
            paint.setColor(Color.WHITE);
            c.drawCircle(cx, y, knobR, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    // fall through
                case MotionEvent.ACTION_MOVE: {
                    float w = Math.min(getWidth(), 40f * d);
                    float knobR = w / 2f - 3f * d;
                    float top = 4f * d + knobR + 3f * d, bottom = getHeight() - 4f * d - knobR - 3f * d;
                    float v = (bottom - e.getY()) / Math.max(1f, bottom - top);
                    value = Math.max(0f, Math.min(1f, v));
                    setter.set(value);
                    invalidate();
                    return true;
                }
                default:
                    return true;
            }
        }
    }
}
