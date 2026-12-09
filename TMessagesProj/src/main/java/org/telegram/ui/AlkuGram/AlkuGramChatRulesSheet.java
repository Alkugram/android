/*
 * AlkuGram for Android — profile ▸ ⋮ ▸ AlkuGram (iOS per-chat rules submenu): lock with a fingerprint, hide the chat,
 * don't mark as read, don't send "typing…". Each rule says On/Off under its title (iOS build 50); the check mark is shown
 * only for what's on. Removing a lock or showing a hidden chat needs the owner.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramChatRules;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

public class AlkuGramChatRulesSheet {

    private static final int[] RULES = { AlkuGramChatRules.LOCKED, AlkuGramChatRules.HIDDEN, AlkuGramChatRules.NO_READ, AlkuGramChatRules.NO_TYPING };

    private static String title(int rule) {
        switch (rule) {
            case AlkuGramChatRules.LOCKED: return alkuL("Вход по отпечатку", "Lock with Fingerprint", "指纹锁定", "قفل ببصمة الإصبع");
            case AlkuGramChatRules.HIDDEN: return alkuL("Скрыть из списка чатов", "Hide from Chat List", "从聊天列表中隐藏", "إخفاء من قائمة الدردشات");
            case AlkuGramChatRules.NO_READ: return alkuL("Не отмечать прочитанным", "Don't Mark as Read", "不标记为已读", "عدم التعليم كمقروء");
            case -1: return alkuL("Сверить ключи", "Verify Keys", "验证密钥", "التحقق من المفاتيح");
            default: return alkuL("Не показывать «печатает…»", "Hide “typing…”", "隐藏「正在输入…」", "إخفاء «يكتب…»");
        }
    }

    public static void show(BaseFragment fragment, long dialogId) {
        if (fragment == null || fragment.getParentActivity() == null || dialogId == 0) {
            return;
        }
        final Context context = fragment.getParentActivity();
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final AlertDialog[] dialog = new AlertDialog[1];
        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(4), 0, 0);
        for (int rule : RULES) {
            list.addView(row(context, resourcesProvider, rule, AlkuGramChatRules.has(rule, dialogId), () -> {
                if (dialog[0] != null) {
                    dialog[0].dismiss();
                }
                toggle(fragment, dialogId, rule);
            }), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        // Hidden messages: four emoji from both people's keys.
        if (org.telegram.messenger.DialogObject.isUserDialog(dialogId) && dialogId != org.telegram.messenger.UserConfig.getInstance(fragment.getCurrentAccount()).getClientUserId()) {
            final LinearLayout verify = row(context, resourcesProvider, -1, false, () -> {
                if (dialog[0] != null) {
                    dialog[0].dismiss();
                }
                AlkuGramHiddenSend.verifyKeys(fragment, dialogId);
            });
            list.addView(verify, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle("AlkuGram");
        builder.setMessage(alkuL("Правила только для этого чата и только на этом устройстве. Защита и скрытие снимаются по отпечатку или коду экрана.", "Rules for this chat only, on this device only. Removing the lock or unhiding needs your fingerprint or screen lock.", "规则仅适用于此聊天，且仅在此设备上。解除锁定或取消隐藏需要你的指纹或屏幕锁。", "القواعد لهذه الدردشة فقط وعلى هذا الجهاز فقط. إزالة القفل أو إلغاء الإخفاء تحتاج إلى بصمة إصبعك أو قفل الشاشة."));
        builder.setView(list);
        builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
        dialog[0] = builder.create();
        fragment.showDialog(dialog[0]);
    }

    /** A rule with its state spelled out under it: "On — tap to turn off" / "Off". */
    private static LinearLayout row(Context context, Theme.ResourcesProvider resourcesProvider, int rule, boolean enabled, Runnable onClick) {
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(8), dp(24), dp(8));
        row.setMinimumHeight(dp(56));
        row.setBackground(Theme.getSelectorDrawable(false));
        row.setOnClickListener(v -> onClick.run());

        final ImageView check = new ImageView(context);
        check.setScaleType(ImageView.ScaleType.CENTER);
        if (enabled) {
            check.setImageResource(R.drawable.msg_text_check);
            check.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), PorterDuff.Mode.SRC_IN));
        }
        row.addView(check, LayoutHelper.createLinear(24, 24, Gravity.CENTER_VERTICAL, 0, 0, 16, 0));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        final TextView title = new TextView(context);
        title.setText(title(rule));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        texts.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        final TextView state = new TextView(context);
        state.setText(rule == -1 ? alkuL("🤫 Скрытые сообщения", "🤫 Hidden messages", "🤫 隐藏的消息", "🤫 الرسائل المخفية") : enabled ? alkuL("Включено — нажмите, чтобы выключить", "On — tap to turn off", "已开启 — 点按关闭", "مفعّل — اضغط لإيقاف التشغيل") : alkuL("Выключено", "Off", "关闭", "إيقاف"));
        state.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        state.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider));
        texts.addView(state, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));
        return row;
    }

    private static void toggle(BaseFragment fragment, long dialogId, int rule) {
        final boolean enabled = AlkuGramChatRules.has(rule, dialogId);
        final Runnable apply = () -> {
            AlkuGramChatRules.set(rule, !enabled, dialogId);
            if (rule == AlkuGramChatRules.LOCKED && !enabled) {
                // Locking the chat you're looking at shouldn't throw you out of it right away.
                AlkuGramChatRules.markUnlocked(dialogId);
            }
            if (!enabled) {
                final String text;
                switch (rule) {
                    case AlkuGramChatRules.LOCKED: text = alkuL("Чат защищён: при входе спросим отпечаток", "Chat locked: opening it asks for your fingerprint", "聊天已锁定：打开时会要求指纹", "الدردشة مقفلة: فتحها يطلب بصمة إصبعك"); break;
                    case AlkuGramChatRules.HIDDEN: text = alkuL("Чат скрыт. Найти его: долгое нажатие на логотип AlkuGram", "Chat hidden. Find it: long-press the AlkuGram logo", "聊天已隐藏。查找方式：长按 AlkuGram 徽标", "الدردشة مخفية. للعثور عليها: اضغط مطولًا على شعار AlkuGram"); break;
                    case AlkuGramChatRules.NO_READ: text = alkuL("Сообщения здесь не будут отмечаться прочитанными", "Messages here won't be marked as read", "此处的消息不会被标为已读", "لن تُعلَّم الرسائل هنا كمقروءة"); break;
                    default: text = alkuL("«Печатает…» здесь не будет видно", "“typing…” won't be shown here", "此处不会显示“正在输入…”", "لن يظهر «يكتب…» هنا"); break;
                }
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, text).show();
            }
        };
        // Removing a lock or showing a hidden chat needs the owner.
        if (enabled && (rule == AlkuGramChatRules.LOCKED || rule == AlkuGramChatRules.HIDDEN)) {
            AlkuGramChatRules.authenticate(alkuL("Изменить защиту чата", "Change chat protection", "更改聊天保护", "تغيير حماية المحادثة"), success -> {
                if (success) {
                    apply.run();
                }
            });
        } else {
            apply.run();
        }
    }
}
