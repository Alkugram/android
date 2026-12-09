/*
 * AlkuGram for Android — title / performer of audio files before they are sent (iOS "Трек" screen).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Locale;

public class AlkuGramAudioMetadataDialog {

    /**
     * Shows the editor for the audio files about to be sent; {@code send} runs after "Отправить" with the documents
     * updated (title only for a single track, like iOS). Nothing is sent on cancel.
     */
    public static void show(BaseFragment fragment, ArrayList<MessageObject> audios, Runnable send) {
        if (fragment == null || fragment.getParentActivity() == null || audios == null || audios.isEmpty()) {
            if (send != null) {
                send.run();
            }
            return;
        }
        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        TLRPC.TL_documentAttributeAudio first = getAudioAttribute(audios.get(0));
        boolean single = audios.size() == 1;

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(4), dp(24), 0);

        TextView header = new TextView(context);
        header.setText(org.telegram.messenger.AlkuGramLang.alkuL("АУДИО", "AUDIO", "音频", "الصوت"));
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider));
        header.setPadding(0, dp(8), 0, dp(4));
        layout.addView(header);

        EditTextBoldCursor titleField = null;
        if (single) {
            layout.addView(label(context, org.telegram.messenger.AlkuGramLang.alkuL("Название", "Title", "标题", "العنوان"), resourcesProvider));
            titleField = field(context, resourcesProvider, org.telegram.messenger.AlkuGramLang.alkuL("Без названия", "Untitled", "无标题", "بلا عنوان"));
            titleField.setText(first != null && first.title != null ? first.title : "");
            layout.addView(titleField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));
        }
        layout.addView(label(context, org.telegram.messenger.AlkuGramLang.alkuL("Исполнитель", "Artist", "艺术家", "الفنان"), resourcesProvider));
        EditTextBoldCursor performerField = field(context, resourcesProvider, org.telegram.messenger.AlkuGramLang.alkuL("Неизвестен", "Unknown", "未知", "غير معروف"));
        performerField.setText(first != null && first.performer != null ? first.performer : "");
        layout.addView(performerField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));

        TextView footer = new TextView(context);
        footer.setText(single ? org.telegram.messenger.AlkuGramLang.alkuL("Так трек будет подписан в чате и в плеере.", "This is how the track will be labeled in the chat and in the player.", "曲目在聊天和播放器中的显示方式。", "هكذا سيُوسَم المقطع في الدردشة والمشغّل.") : String.format(Locale.getDefault(), org.telegram.messenger.AlkuGramLang.alkuL("Исполнитель будет указан у всех %d треков.", "The artist will be set on all %d tracks.", "艺人会标在全部 %d 首曲目上。", "سيُذكر المؤدي في كل المقاطع الـ %d."), audios.size()));
        footer.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        footer.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        footer.setPadding(0, dp(8), 0, dp(4));
        layout.addView(footer);

        final EditTextBoldCursor finalTitleField = titleField;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Трек", "Track", "曲目", "المسار"));
        builder.setView(layout);
        builder.setPositiveButton(org.telegram.messenger.AlkuGramLang.alkuL("Отправить", "Send", "发送", "إرسال"), (dialog, which) -> {
            String title = finalTitleField != null ? finalTitleField.getText().toString().trim() : null;
            String performer = performerField.getText().toString().trim();
            for (MessageObject audio : audios) {
                apply(audio, title, performer);
            }
            send.run();
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void apply(MessageObject audio, String title, String performer) {
        TLRPC.TL_documentAttributeAudio attribute = getAudioAttribute(audio);
        if (attribute == null) {
            return;
        }
        boolean changed = false;
        if (title != null && !TextUtils.equals(title, attribute.title == null ? "" : attribute.title)) {
            attribute.title = title;
            attribute.flags = TextUtils.isEmpty(title) ? attribute.flags & ~1 : attribute.flags | 1;
            changed = true;
        }
        if (!TextUtils.equals(performer, attribute.performer == null ? "" : attribute.performer)) {
            attribute.performer = performer;
            attribute.flags = TextUtils.isEmpty(performer) ? attribute.flags & ~2 : attribute.flags | 2;
            changed = true;
        }
        if (changed) {
            // A server copy of the same file would keep the old tags: upload it again.
            audio.alkuSkipSentFileCache = true;
        }
    }

    private static TLRPC.TL_documentAttributeAudio getAudioAttribute(MessageObject audio) {
        if (audio == null || audio.messageOwner == null || audio.messageOwner.media == null || audio.messageOwner.media.document == null) {
            return null;
        }
        for (TLRPC.DocumentAttribute attribute : audio.messageOwner.media.document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeAudio) {
                return (TLRPC.TL_documentAttributeAudio) attribute;
            }
        }
        return null;
    }

    private static TextView label(Context context, String text, Theme.ResourcesProvider resourcesProvider) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        view.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        view.setPadding(0, dp(8), 0, 0);
        return view;
    }

    private static EditTextBoldCursor field(Context context, Theme.ResourcesProvider resourcesProvider, String hint) {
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
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setSingleLine(true);
        field.setGravity(Gravity.CENTER_VERTICAL);
        return field;
    }
}
