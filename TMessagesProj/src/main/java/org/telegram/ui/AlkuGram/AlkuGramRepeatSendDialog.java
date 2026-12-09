/*
 * AlkuGram for Android — "Отправить несколько раз" (long-press Send): count and interval, then the message is repeated.
 * Texts and limits mirror the iOS "Повтор" screen.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadioButton;

import java.util.Locale;

public class AlkuGramRepeatSendDialog {

    /** Same as iOS maxRepeatCount. */
    public static final int MAX_REPEAT_COUNT = 500;

    public interface Callback {
        void onRepeat(int count, int intervalMs);
    }

    public static void show(BaseFragment fragment, Callback callback) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final boolean[] inMs = { AlkuGramConfig.repeatSendIntervalInMs };

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(4), dp(24), 0);

        layout.addView(header(context, org.telegram.messenger.AlkuGramLang.alkuL("Сколько раз отправить", "How many times to send", "发送次数", "كم مرة يُرسل"), resourcesProvider));
        EditTextBoldCursor countField = field(context, resourcesProvider, "5", InputType.TYPE_CLASS_NUMBER);
        countField.setText(Integer.toString(Math.max(1, Math.min(MAX_REPEAT_COUNT, AlkuGramConfig.repeatSendCount))));
        layout.addView(countField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));
        layout.addView(hint(context, org.telegram.messenger.AlkuGramLang.alkuL("От 1 до ", "From 1 to ", "从 1 到 ", "من 1 إلى ") + MAX_REPEAT_COUNT + org.telegram.messenger.AlkuGramLang.alkuL(". Первое сообщение уходит сразу, остальные — с интервалом.", ". The first message goes at once, the rest on an interval.", ". 第一条马上发出，其余按间隔发送。", ". الرسالة الأولى تُرسل فورًا والباقي بفاصل."), resourcesProvider));

        layout.addView(header(context, org.telegram.messenger.AlkuGramLang.alkuL("Интервал", "Interval", "间隔", "الفاصل"), resourcesProvider));
        EditTextBoldCursor intervalField = field(context, resourcesProvider, inMs[0] ? "500" : "1", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        intervalField.setText(formatInterval(AlkuGramConfig.repeatSendIntervalMs, inMs[0]));
        layout.addView(intervalField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));

        LinearLayout units = new LinearLayout(context);
        units.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton secondsRadio = new RadioButton(context);
        RadioButton msRadio = new RadioButton(context);
        units.addView(unit(context, secondsRadio, org.telegram.messenger.AlkuGramLang.alkuL("Секунды", "Seconds", "秒", "ثوانٍ"), resourcesProvider), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40, 0, 0, 24, 0));
        units.addView(unit(context, msRadio, org.telegram.messenger.AlkuGramLang.alkuL("Миллисекунды", "Milliseconds", "毫秒", "ميلي ثانية"), resourcesProvider), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40));
        layout.addView(units);

        TextView footer = hint(context, "", resourcesProvider);
        layout.addView(footer);

        Runnable updateFooter = () -> {
            int count = parseCount(countField.getText());
            int intervalMs = parseIntervalMs(intervalField.getText(), inMs[0]);
            if (count < 1 || intervalMs < 0) {
                footer.setText("");
            } else if (intervalMs == 0) {
                footer.setText(org.telegram.messenger.AlkuGramLang.alkuL("Интервал 0 — отправить всё сразу.", "Interval 0 sends everything at once.", "间隔 0 表示一次性全部发送。", "الفاصل 0 يرسل كل شيء دفعة واحدة."));
            } else {
                double totalSeconds = (count - 1) * intervalMs / 1000.0;
                footer.setText(String.format(Locale.US, org.telegram.messenger.AlkuGramLang.alkuL("Всего %d сообщ., займёт около %s с. Telegram может притормозить частую отправку.", "%d messages in all, about %s s. Telegram may slow down frequent sending.", "共 %d 条消息，大约 %s 秒。Telegram 可能会放慢频繁发送。", "%d رسائل إجمالًا، حوالي %s ث. قد يبطئ Telegram الإرسال المتكرر."), count, trim(Math.round(totalSeconds * 10.0) / 10.0)));
            }
        };
        Runnable updateUnits = () -> {
            secondsRadio.setChecked(!inMs[0], true);
            msRadio.setChecked(inMs[0], true);
            intervalField.setHint(inMs[0] ? "500" : "1");
            updateFooter.run();
        };
        secondsRadio.setColor(Theme.getColor(Theme.key_radioBackground, resourcesProvider), Theme.getColor(Theme.key_radioBackgroundChecked, resourcesProvider));
        msRadio.setColor(Theme.getColor(Theme.key_radioBackground, resourcesProvider), Theme.getColor(Theme.key_radioBackgroundChecked, resourcesProvider));
        ((LinearLayout) secondsRadio.getParent()).setOnClickListener(v -> {
            if (inMs[0]) {
                int ms = parseIntervalMs(intervalField.getText(), true);
                inMs[0] = false;
                intervalField.setText(formatInterval(Math.max(0, ms), false));
                updateUnits.run();
            }
        });
        ((LinearLayout) msRadio.getParent()).setOnClickListener(v -> {
            if (!inMs[0]) {
                int ms = parseIntervalMs(intervalField.getText(), false);
                inMs[0] = true;
                intervalField.setText(formatInterval(Math.max(0, ms), true));
                updateUnits.run();
            }
        });
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateFooter.run(); }
        };
        countField.addTextChangedListener(watcher);
        intervalField.addTextChangedListener(watcher);
        updateUnits.run();

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Повтор", "Repeat", "重复", "تكرار"));
        builder.setView(layout);
        builder.setPositiveButton(org.telegram.messenger.AlkuGramLang.alkuL("Отправить", "Send", "发送", "إرسال"), (dialog, which) -> {
            int count = parseCount(countField.getText());
            int intervalMs = parseIntervalMs(intervalField.getText(), inMs[0]);
            if (count < 1 || count > MAX_REPEAT_COUNT || intervalMs < 0) {
                return;
            }
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_REPEAT_SEND_COUNT, count);
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_REPEAT_SEND_INTERVAL_MS, intervalMs);
            AlkuGramConfig.setBoolean(AlkuGramConfig.KEY_REPEAT_SEND_INTERVAL_IN_MS, inMs[0]);
            callback.onRepeat(count, intervalMs);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        // Shown on top (not via showDialog): the attach sheet with the selected media must stay open underneath.
        builder.create().show();
    }

    private static TextView header(Context context, String text, Theme.ResourcesProvider resourcesProvider) {
        TextView view = new TextView(context);
        view.setText(text.toUpperCase(Locale.getDefault()));
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        view.setTypeface(AndroidUtilities.bold());
        view.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider));
        view.setPadding(0, dp(12), 0, dp(4));
        return view;
    }

    private static TextView hint(Context context, String text, Theme.ResourcesProvider resourcesProvider) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        view.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        view.setPadding(0, dp(4), 0, dp(4));
        return view;
    }

    private static EditTextBoldCursor field(Context context, Theme.ResourcesProvider resourcesProvider, String hint, int inputType) {
        EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourcesProvider));
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourcesProvider), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider), Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
        field.setBackground(null);
        field.setHint(hint);
        field.setInputType(inputType);
        field.setSingleLine(true);
        field.setGravity(Gravity.CENTER_VERTICAL);
        return field;
    }

    private static LinearLayout unit(Context context, RadioButton radio, String text, Theme.ResourcesProvider resourcesProvider) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        radio.setSize(dp(20));
        row.addView(radio, LayoutHelper.createLinear(22, 22, Gravity.CENTER_VERTICAL, 0, 0, 8, 0));
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        label.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        row.addView(label, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        return row;
    }

    private static int parseCount(CharSequence text) {
        try {
            return Integer.parseInt(text.toString().trim());
        } catch (Exception e) {
            return -1;
        }
    }

    /** Milliseconds from the field; seconds may be fractional ("0,5" or "0.5"). -1 when invalid. */
    private static int parseIntervalMs(CharSequence text, boolean inMs) {
        String value = text.toString().trim().replace(',', '.');
        if (value.isEmpty()) {
            return 0;
        }
        try {
            double number = Double.parseDouble(value);
            if (number < 0 || Double.isNaN(number)) {
                return -1;
            }
            double ms = inMs ? number : number * 1000.0;
            return ms > Integer.MAX_VALUE ? -1 : (int) Math.round(ms);
        } catch (Exception e) {
            return -1;
        }
    }

    private static String formatInterval(int ms, boolean inMs) {
        if (inMs) {
            return Integer.toString(ms);
        }
        return trim(ms / 1000.0);
    }

    private static String trim(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return String.format(Locale.US, "%s", value);
    }
}
