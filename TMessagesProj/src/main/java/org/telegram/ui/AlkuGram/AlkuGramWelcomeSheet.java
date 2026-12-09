/*
 * AlkuGram for Android — one-time welcome sheet after sign-in (same texts as the iOS build).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.URLSpanNoUnderline;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

public class AlkuGramWelcomeSheet extends BottomSheet {

    /** Shows the sheet once per install (flag {@link AlkuGramConfig#KEY_WELCOME_SHOWN}) or always when {@code force}. */
    public static void show(BaseFragment fragment, boolean force) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        if (!force && AlkuGramConfig.welcomeShown) {
            return;
        }
        AlkuGramConfig.setWelcomeShown(true);
        fragment.showDialog(new AlkuGramWelcomeSheet(fragment));
    }

    private AlkuGramWelcomeSheet(BaseFragment fragment) {
        super(fragment.getParentActivity(), false, fragment.getResourceProvider());
        fixNavigationBar();
        Context context = fragment.getParentActivity();

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(24), dp(24), dp(12));

        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.alkugram_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        layout.addView(logo, LayoutHelper.createLinear(96, 96, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 16));

        TextView title = new TextView(context);
        title.setText(org.telegram.messenger.AlkuGramLang.alkuL("Добро пожаловать\nв AlkuGram", "Welcome\nto AlkuGram", "欢迎使用\nAlkuGram", "مرحبًا بك\nفي AlkuGram"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        title.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        TextView subtitle = new TextView(context);
        subtitle.setText(org.telegram.messenger.AlkuGramLang.alkuL("Привычный Telegram — и то, чего в нём не хватает.", "The Telegram you know — plus what it’s missing.", "你所熟悉的 Telegram——以及它所缺少的功能。", "Telegram الذي تعرفه — وما ينقصه."));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        layout.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 20));

        addFeature(context, layout, R.drawable.alkugram_header_eye, org.telegram.messenger.AlkuGramLang.alkuL("Невидимость", "Invisibility", "隐身", "الاختفاء"), org.telegram.messenger.AlkuGramLang.alkuL("Читайте без галочек и не светитесь «в сети».", "Read without read receipts and without showing “online”.", "阅读时不显示已读回执，也不显示「在线」。", "اقرأ دون إشعارات القراءة ودون إظهار «متصل»."));
        addFeature(context, layout, R.drawable.msg_delete, org.telegram.messenger.AlkuGramLang.alkuL("Ничего не пропадёт", "Nothing Disappears", "内容不丢失", "لا يختفي شيء"), org.telegram.messenger.AlkuGramLang.alkuL("Удалённые и исчезающие сообщения, прежние версии правок остаются у вас.", "Deleted and disappearing messages and previous edit versions stay with you.", "已删除和消失的消息以及先前的编辑版本会保留在你这里。", "تبقى الرسائل المحذوفة والختامية وإصدارات التعديل السابقة لديك."));
        addFeature(context, layout, R.drawable.msg_forward, org.telegram.messenger.AlkuGramLang.alkuL("Больше в чатах", "More in Chats", "更多聊天", "المزيد في المحادثات"), org.telegram.messenger.AlkuGramLang.alkuL("Повтор отправки, вечная активность, переход к оригиналу пересланного, авторы у треков.", "Repeat sending, endless activity, jump to the original of forwards, track artists.", "重复发送、持续活动、跳转到转发原文、曲目作者。", "تكرار الإرسال، النشاط الدائم، الانتقال إلى أصل إعادة التوجيه، فنانو المقطع."));
        addFeature(context, layout, R.drawable.msg_customize, org.telegram.messenger.AlkuGramLang.alkuL("Оформление под себя", "Your Own Look", "个性化外观", "مظهرك الخاص"), org.telegram.messenger.AlkuGramLang.alkuL("Жидкое стекло, прозрачность пузырей, секунды во времени, точные просмотры.", "Liquid glass, bubble transparency, seconds in time, exact view counts.", "液态玻璃、气泡透明度、时间精确到秒、精确浏览次数。", "زجاج سائل، شفافية الفقاعات، الثواني في الوقت، وأعداد المشاهدات الدقيقة."));

        LinkSpanDrawable.LinksTextView footer = new LinkSpanDrawable.LinksTextView(context, resourcesProvider);
        SpannableStringBuilder footerText = new SpannableStringBuilder(org.telegram.messenger.AlkuGramLang.alkuL("Настройки — значок глаза в шапке списка чатов.\nНовости и обновления — ", "Settings — the eye icon in the chat list header.\nNews and updates — ", "设置 — 聊天列表顶部的眼睛图标。\n新闻和更新 — ", "الإعدادات — أيقونة العين في رأس قائمة الدردشات.\nالأخبار والتحديثات — "));
        int start = footerText.length();
        footerText.append("@Alkugram");
        footerText.setSpan(new URLSpanNoUnderline("https://t.me/Alkugram") {
            @Override
            public void onClick(View widget) {
                dismiss();
                MessagesController.getInstance(fragment.getCurrentAccount()).openByUserName("Alkugram", fragment, 1);
            }
        }, start, footerText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        footer.setText(footerText);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        footer.setGravity(Gravity.CENTER);
        footer.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText2));
        footer.setLinkTextColor(getThemedColor(Theme.key_windowBackgroundWhiteLinkText));
        layout.addView(footer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 16));

        ButtonWithCounterView button = new ButtonWithCounterView(context, resourcesProvider).setRound();
        button.setText(org.telegram.messenger.AlkuGramLang.alkuL("Начать", "Start", "开始", "ابدأ"), false);
        button.setOnClickListener(v -> dismiss());
        layout.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(layout);
        setCustomView(scrollView);
    }

    private void addFeature(Context context, LinearLayout parent, int icon, String title, String text) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);

        ImageView iconView = new ImageView(context);
        iconView.setImageResource(icon);
        iconView.setScaleType(ImageView.ScaleType.CENTER);
        iconView.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlueIcon), PorterDuff.Mode.SRC_IN));
        row.addView(iconView, LayoutHelper.createLinear(28, 28, Gravity.TOP, 0, 2, 16, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        texts.addView(titleView);

        TextView textView = new TextView(context);
        textView.setText(text);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        textView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        texts.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        parent.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 16));
    }
}
