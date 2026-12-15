package com.limelight.binding.input.flex;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;

/**
 * A text window: write comfortably with the phone keyboard (with its corrections), then put
 * the whole text into the PC at once — through the PC clipboard + Ctrl+V, or typed.
 * Also moves text between the phone and PC clipboards.
 */
public final class FlexTextInput {

    public interface Host {
        /** Put the text into the PC clipboard and press Ctrl+V (and Enter if asked). */
        void pasteOnPc(String text, boolean enter, Runnable onDone);

        /** Type the text on the PC as unicode characters (and Enter if asked). */
        void typeOnPc(String text, boolean enter);

        /** Read the PC clipboard; the callback runs on the UI thread, with null on failure. */
        void fetchPcClipboard(FlexForms.Setter<String> onText);

        /** Press Ctrl+C on the PC, then read the PC clipboard. */
        void copyOnPcAndFetch(FlexForms.Setter<String> onText);

        void openKeysPanel();

        /** The old way: the phone keyboard types straight into the PC. */
        void liveKeyboard();
    }

    private static String draft = "";
    private static boolean pressEnter = false;
    private static boolean plain = false;

    private final Activity activity;
    private final Host host;
    private final float density;
    private AlertDialog dialog;
    private EditText field;

    public FlexTextInput(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        this.density = activity.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private Button button(String text, boolean primary, View.OnClickListener l) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        if (primary) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.rgb(43, 108, 176));
            g.setCornerRadius(dp(8));
            b.setBackground(g);
            b.setTextColor(Color.WHITE);
        }
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(activity);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            if (i > 0) {
                lp.leftMargin = dp(8);
            }
            r.addView(views[i], lp);
        }
        return r;
    }

    private void applyInputType() {
        int sel = field.getSelectionEnd();
        if (plain) {
            // no suggestions and no autocorrect: for logins, passwords, codes
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        } else {
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
            field.setMinLines(2);
            field.setMaxLines(5);
        }
        field.setSelection(Math.max(0, Math.min(sel, field.length())));
    }

    private String text() {
        return field.getText().toString();
    }

    public void show() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, dp(8), p, dp(8));

        field = new EditText(activity);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        field.setHint("Напиши текст здесь…");
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setText(draft);
        applyInputType();
        root.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout switches = new LinearLayout(activity);
        switches.setOrientation(LinearLayout.HORIZONTAL);
        Switch enter = new Switch(activity);
        enter.setText("Нажать Enter после");
        enter.setChecked(pressEnter);
        enter.setOnCheckedChangeListener((b, c) -> pressEnter = c);
        Switch noCorrect = new Switch(activity);
        noCorrect.setText("Без автозамены (логин, пароль)");
        noCorrect.setChecked(plain);
        noCorrect.setOnCheckedChangeListener((b, c) -> {
            plain = c;
            applyInputType();
        });
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        switches.addView(enter, swLp);
        LinearLayout.LayoutParams swLp2 = new LinearLayout.LayoutParams(0, dp(48), 1f);
        swLp2.leftMargin = dp(12);
        switches.addView(noCorrect, swLp2);
        root.addView(switches);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);

        root.addView(row(
                button("Вставить на ПК", true, v -> paste()),
                button("Напечатать на ПК", false, v -> type())), rowLp);

        LinearLayout.LayoutParams rowLp2 = new LinearLayout.LayoutParams(rowLp);
        root.addView(row(
                button("📋 Из буфера телефона", false, v -> fromPhoneClipboard()),
                button("⬇ Выделенное на ПК (Ctrl+C)", false, v -> host.copyOnPcAndFetch(this::received)),
                button("⬇ Буфер ПК", false, v -> host.fetchPcClipboard(this::received))), rowLp2);

        LinearLayout.LayoutParams rowLp3 = new LinearLayout.LayoutParams(rowLp);
        root.addView(row(
                button("🎹 Спец-клавиши", false, v -> {
                    close();
                    host.openKeysPanel();
                }),
                button("⌨ Печатать сразу на ПК", false, v -> {
                    close();
                    host.liveKeyboard();
                }),
                button("Очистить", false, v -> field.setText(""))), rowLp3);

        ScrollView sv = new ScrollView(activity);
        sv.addView(root);

        dialog = new AlertDialog.Builder(activity)
                .setTitle("Ввод текста")
                .setView(sv)
                .setNegativeButton("Закрыть", null)
                .create();
        dialog.setOnDismissListener(d -> draft = text());
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        field.requestFocus();
    }

    private void close() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    private void paste() {
        final String t = text();
        if (t.isEmpty()) {
            return;
        }
        host.pasteOnPc(t, pressEnter, () -> {
            // sent: start the next text empty
            draft = "";
            if (field != null && t.equals(text())) {
                field.setText("");
            }
        });
        close();
    }

    private void type() {
        String t = text();
        if (t.isEmpty()) {
            return;
        }
        host.typeOnPc(t, pressEnter);
        field.setText("");
        draft = "";
        close();
    }

    private void fromPhoneClipboard() {
        String clip = phoneClipboard(activity);
        if (clip == null || clip.isEmpty()) {
            android.widget.Toast.makeText(activity, "В буфере телефона нет текста", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        int start = Math.max(field.getSelectionStart(), 0);
        int end = Math.max(field.getSelectionEnd(), 0);
        field.getText().replace(Math.min(start, end), Math.max(start, end), clip);
    }

    private void received(String s) {
        if (s == null || field == null) {
            return;
        }
        field.setText(s);
        field.setSelection(field.length());
        android.widget.Toast.makeText(activity, "Текст с ПК — в поле и в буфере телефона", android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Text from the phone clipboard, or null. */
    public static String phoneClipboard(Context ctx) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            return null;
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return null;
        }
        CharSequence cs = clip.getItemAt(0).coerceToText(ctx);
        return cs != null ? cs.toString() : null;
    }
}
