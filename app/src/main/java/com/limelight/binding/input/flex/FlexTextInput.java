package com.limelight.binding.input.flex;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * A text window: write comfortably with the phone keyboard, then press the keyboard's own
 * action key ("На ПК") — the whole text goes to the PC at once (through the PC clipboard +
 * Ctrl+V, or typed) and the window closes. Modes: with corrections, without corrections,
 * or the old live keyboard. Also moves text between the phone and PC clipboards.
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

        /** The live way: the phone keyboard types straight into the PC. */
        void liveKeyboard();
    }

    private static final int BLUE = Color.rgb(43, 108, 176);
    private static final int GREY = Color.rgb(70, 78, 90);

    private static String draft = "";

    private final Activity activity;
    private final Host host;
    private final FlexProfileStore store;
    private final float density;
    private AlertDialog dialog;
    private EditText field;
    private final Button[] modeButtons = new Button[3];
    private final Button[] sendButtons = new Button[2];

    public FlexTextInput(Activity activity, FlexProfileStore store, Host host) {
        this.activity = activity;
        this.store = store;
        this.host = host;
        this.density = activity.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private GradientDrawable bg(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(8));
        return g;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setOnClickListener(l);
        return b;
    }

    private Button segment(String text, View.OnClickListener l) {
        Button b = button(text, l);
        b.setTextColor(Color.WHITE);
        b.setBackground(bg(GREY));
        return b;
    }

    private LinearLayout row(int heightDp, View... views) {
        LinearLayout r = new LinearLayout(activity);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(heightDp), 1f);
            if (i > 0) {
                lp.leftMargin = dp(6);
            }
            r.addView(views[i], lp);
        }
        return r;
    }

    private TextView caption(String s) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setAlpha(0.75f);
        return t;
    }

    private void refreshSegments() {
        int mode = store.getTextMode();
        for (int i = 0; i < modeButtons.length; i++) {
            modeButtons[i].setBackground(bg(i == mode ? BLUE : GREY));
            modeButtons[i].setTypeface(i == mode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        int send = store.getTextSendMethod();
        for (int i = 0; i < sendButtons.length; i++) {
            sendButtons[i].setBackground(bg(i == send ? BLUE : GREY));
            sendButtons[i].setTypeface(i == send ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void applyInputType() {
        int sel = field.getSelectionEnd();
        int type = InputType.TYPE_CLASS_TEXT;
        if (store.getTextMode() == FlexProfileStore.TEXT_PLAIN) {
            // no suggestions and no autocorrect: for logins, passwords, codes
            type |= InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        } else {
            type |= InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
        }
        // Not multi-line on purpose: the keyboard's Enter key becomes the "send to PC" key
        field.setInputType(type);
        field.setHorizontallyScrolling(false);
        field.setMaxLines(4);
        field.setImeOptions(EditorInfo.IME_ACTION_SEND);
        field.setImeActionLabel("На ПК", EditorInfo.IME_ACTION_SEND);
        field.setSelection(Math.max(0, Math.min(sel, field.length())));
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.restartInput(field);
        }
    }

    private void setMode(int mode) {
        if (mode == FlexProfileStore.TEXT_LIVE) {
            store.setTextMode(mode);
            close();
            host.liveKeyboard();
            Toast.makeText(activity, "Режим «сразу на ПК». Вернуть окно ввода: «…» → ⌨️", Toast.LENGTH_LONG).show();
            return;
        }
        store.setTextMode(mode);
        applyInputType();
        refreshSegments();
    }

    private String text() {
        return field.getText().toString();
    }

    public void show() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, dp(4), p, dp(8));

        root.addView(caption("Клавиатура"));
        modeButtons[0] = segment("С автозаменой", v -> setMode(FlexProfileStore.TEXT_AUTOCORRECT));
        modeButtons[1] = segment("Без автозамены", v -> setMode(FlexProfileStore.TEXT_PLAIN));
        modeButtons[2] = segment("Сразу на ПК", v -> setMode(FlexProfileStore.TEXT_LIVE));
        root.addView(row(44, modeButtons));

        field = new EditText(activity);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        field.setHint("Напиши текст и нажми на клавиатуре «На ПК»");
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setText(draft);
        applyInputType();
        field.setOnEditorActionListener((v, actionId, event) -> {
            boolean enterKey = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE || enterKey) {
                send();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(8);
        root.addView(field, flp);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);

        Button sendBtn = button("Отправить на ПК", v -> send());
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setBackground(bg(BLUE));
        Switch enter = new Switch(activity);
        enter.setText("Нажать Enter после");
        enter.setChecked(store.getTextEnterAfter());
        enter.setOnCheckedChangeListener((b, c) -> store.setTextEnterAfter(c));
        root.addView(row(48, sendBtn, enter), rowLp);

        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(rowLp);
        TextView how = caption("Как отправлять");
        root.addView(how, capLp);
        sendButtons[0] = segment("Вставкой (Ctrl+V) — быстро, нужен доступ к буферу", v -> {
            store.setTextSendMethod(FlexProfileStore.SEND_PASTE);
            refreshSegments();
        });
        sendButtons[1] = segment("Печатью по буквам — без буфера", v -> {
            store.setTextSendMethod(FlexProfileStore.SEND_TYPE);
            refreshSegments();
        });
        root.addView(row(48, sendButtons));

        LinearLayout.LayoutParams rowLp2 = new LinearLayout.LayoutParams(rowLp);
        root.addView(row(48,
                button("📋 Из буфера телефона", v -> fromPhoneClipboard()),
                button("⬇ Выделенное на ПК", v -> host.copyOnPcAndFetch(this::received)),
                button("⬇ Буфер ПК", v -> host.fetchPcClipboard(this::received))), rowLp2);

        LinearLayout.LayoutParams rowLp3 = new LinearLayout.LayoutParams(rowLp);
        root.addView(row(48,
                button("🎹 Спец-клавиши", v -> {
                    close();
                    host.openKeysPanel();
                }),
                button("Очистить", v -> field.setText(""))), rowLp3);

        refreshSegments();

        ScrollView sv = new ScrollView(activity);
        sv.addView(root);

        dialog = new AlertDialog.Builder(activity)
                .setTitle("Ввод текста")
                .setView(sv)
                .setNegativeButton("Закрыть", null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (field != null) {
                draft = text();
            }
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        field.requestFocus();
        field.setSelection(field.length());
        // open the keyboard right away, so you can start typing without another tap
        field.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && field != null) {
                imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 200);
    }

    /** For tests. */
    EditText field() {
        return field;
    }

    private void close() {
        if (dialog != null) {
            if (field != null) {
                InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
                }
            }
            dialog.dismiss();
            dialog = null;
        }
    }

    private void send() {
        final String t = text();
        if (t.trim().isEmpty()) {
            return;
        }
        boolean enter = store.getTextEnterAfter();
        if (store.getTextSendMethod() == FlexProfileStore.SEND_TYPE) {
            host.typeOnPc(t, enter);
            field.setText("");
            draft = "";
        } else {
            host.pasteOnPc(t, enter, () -> {
                // sent: start the next text empty
                if (t.equals(draft)) {
                    draft = "";
                }
            });
        }
        close();
    }

    private void fromPhoneClipboard() {
        String clip = phoneClipboard(activity);
        if (clip == null || clip.isEmpty()) {
            Toast.makeText(activity, "В буфере телефона нет текста", Toast.LENGTH_SHORT).show();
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
        Toast.makeText(activity, "Текст с ПК — в поле и в буфере телефона", Toast.LENGTH_SHORT).show();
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
