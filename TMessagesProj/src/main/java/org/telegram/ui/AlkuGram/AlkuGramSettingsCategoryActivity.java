/*
 * AlkuGram for Android — one category page of the AlkuGram menu (iOS AlkuGramSettingsPage, build 308): the same
 * categories, order and placement as iOS. Settings that exist only on Android sit in the closest category.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramSettingsCategoryActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private static final int BUTTON_SPY = 1;
    private static final int BUTTON_GHOST = 2;
    private static final int BUTTON_ASK_GHOST_STORIES = 73;
    private static final int BUTTON_SHARE_REG_DATES = 74;
    private static final int BUTTON_EQUALIZER = 75;
    private static final int BUTTON_TG_ASR = 77;
    private static final int BUTTON_LIVE_DICTATION = 78;
    private static final int BUTTON_DEVICE_NAME = 79;
    private static final int BUTTON_TONCENTER_KEY = 80;
    private static final int BUTTON_GIFT_MARKET = 84;
    private static final int BUTTON_HIDDEN_MESSAGES = 81;
    private static final int BUTTON_HIDDEN_REVEAL_ON_HOLD = 82;
    private static final int BUTTON_HIDDEN_COVERS = 83;
    private static final int BUTTON_IOS_HEADER = 76;
    private static final int BUTTON_ALWAYS_ONLINE = 3;
    private static final int BUTTON_SECONDS_IN_TIME = 10;
    private static final int BUTTON_HIDE_GROUP_AVATARS = 11;
    private static final int BUTTON_HIDE_STORIES = 12;
    private static final int BUTTON_SHOW_DELETED_MARK = 13;
    private static final int BUTTON_DIM_DELETED = 14;
    private static final int BUTTON_SHOW_EDITED_MARK = 15;
    private static final int BUTTON_SHOW_EDIT_HISTORY = 16;
    private static final int BUTTON_TRACK_BOT_MESSAGES = 30;
    private static final int BUTTON_UNREAD_ON_AVATARS = 31;
    private static final int BUTTON_HIDE_ADS = 32;
    private static final int BUTTON_MENTION_BOTS_LIMIT = 33;
    private static final int BUTTON_TRIPLE_TAP = 34;
    private static final int BUTTON_BUTTON_MENU = 35;
    private static final int BUTTON_HIDE_WALLET = 17;
    private static final int BUTTON_NEWS_HIDE_ARCHIVED = 85;
    private static final int BUTTON_LARP = 22;
    private static final int BUTTON_BACKGROUND = 23;
    private static final int BUTTON_PLUGINS = 24;
    private static final int BUTTON_IOS_DESIGN = 18;
    private static final int BUTTON_CHANNEL = 20;
    private static final int BUTTON_WELCOME = 21;
    private static final int BUTTON_MESSAGE_IDS = 36;
    private static final int BUTTON_VIEWS_GAIN = 37;
    private static final int BUTTON_HIDE_EXPIRED_SUBS = 38;
    private static final int BUTTON_CAMERA = 39;
    private static final int BUTTON_GLASS = 40;
    private static final int BUTTON_SAVE_PROTECTED = 41;
    private static final int BUTTON_UNREAD_DELETE = 42;
    private static final int BUTTON_LONG_MESSAGES = 43;
    private static final int BUTTON_ADMIN = 44;
    private static final int BUTTON_SMART_EDIT_HISTORY = 45;
    private static final int BUTTON_UNREAD_BUTTON = 46;
    private static final int BUTTON_MASS_BLOCK_CONTACTS = 47;
    private static final int BUTTON_MASS_BLOCK_ADMINS = 48;
    private static final int BUTTON_MASS_BLOCK_BOTS = 49;
    private static final int BUTTON_UPDATE = 50;
    private static final int BUTTON_HIDDEN_CHATS = 51;
    private static final int BUTTON_LOCK_INTERVAL = 52;
    private static final int BUTTON_SHOW_PRESENCE = 53;
    private static final int BUTTON_RESET_HINTS = 54;
    private static final int BUTTON_CONTACTS_TAB = 55;
    private static final int BUTTON_CALLS_TAB = 56;
    private static final int BUTTON_EXPLORER = 57;
    private static final int BUTTON_TRANSFER_SPEED = 58;
    private static final int BUTTON_NUMBER_OWNER_WALLET = 59;
    private static final int BUTTON_ONE_TIME_MEDIA = 60;
    private static final int BUTTON_FONT = 61;
    private static final int BUTTON_RESTORE = 70;
    private static final int BUTTON_TAB_BAR = 71;
    private static final int BUTTON_DISABLE_BOT_WIDGETS = 72;
    private static final int BUTTON_WIDGET_RENDERER = 62;
    private static final int BUTTON_CHAT_AVATAR_STORIES = 101;
    private static final int BUTTON_CHAT_AVATAR_STORIES_OPEN = 102;
    private static final int BUTTON_VOICE_AS_TEXT = 103;
    private static final int BUTTON_OFFLINE_IN_BACKGROUND = 104;
    private static final int BUTTON_HIDE_NEWS_ADS = 105;
    private static final int BUTTON_HIDE_ALL_CHATS_FOLDER = 106;
    private static final int BUTTON_PROFILE_ID_ROW = 107;
    private static final int BUTTON_LONG_ROUND_VIDEOS = 108;
    private static final int BUTTON_WALLET_GRAM_COINS = 109;
    private static final int BUTTON_FRAME_RATE = 110;

    public static final int PAGE_PRIVACY = 1;
    public static final int PAGE_EDITS = 2;
    public static final int PAGE_CHATS = 3;
    public static final int PAGE_MEDIA = 4;
    public static final int PAGE_TON = 5;
    public static final int PAGE_APPEARANCE = 6;
    public static final int PAGE_MASS_BLOCK = 7;
    /** iOS AlkuGramSettingsPage order; iOS's Dynamic Island page has no Android counterpart. */
    public static final int[] PAGES = { PAGE_PRIVACY, PAGE_EDITS, PAGE_CHATS, PAGE_MEDIA, PAGE_TON, PAGE_APPEARANCE, PAGE_MASS_BLOCK };

    public static String title(int page) {
        switch (page) {
            case PAGE_PRIVACY: return AlkuGramLang.alkuL("Конфиденциальность", "Privacy", "隐私", "الخصوصية");
            case PAGE_EDITS: return AlkuGramLang.alkuL("Удалённые и изменённые", "Deleted and Edited", "已删除和已编辑", "المحذوفة والمعدّلة");
            case PAGE_CHATS: return AlkuGramLang.alkuL("Чаты", "Chats", "聊天", "الدردشات");
            case PAGE_MEDIA: return AlkuGramLang.alkuL("Медиа и звук", "Media and Sound", "媒体与声音", "الوسائط والصوت");
            case PAGE_TON: return AlkuGramLang.alkuL("TON, подарки и номера", "TON, Gifts and Numbers", "TON、礼物与号码", "TON والهدايا والأرقام");
            case PAGE_APPEARANCE: return AlkuGramLang.alkuL("Оформление", "Appearance", "外观", "المظهر");
            case PAGE_MASS_BLOCK: return AlkuGramLang.alkuL("Блокировка всех участников", "Block All Members", "封禁所有成员", "حظر جميع الأعضاء");
        }
        return "";
    }

    /** What the category holds, under its title on the main screen. */
    public static String summary(int page) {
        switch (page) {
            case PAGE_PRIVACY: return AlkuGramLang.alkuL("Spy-режим, невидимка, скрытые чаты и сообщения", "Spy Mode, Ghost Mode, hidden chats and messages", "Spy 模式、隐身、隐藏聊天与消息", "وضع Spy والتخفي والمحادثات والرسائل المخفية");
            case PAGE_EDITS: return AlkuGramLang.alkuL("Удалённые сообщения и история правок", "Deleted messages and edit history", "已删除消息与编辑历史", "الرسائل المحذوفة وسجل التعديلات");
            case PAGE_CHATS: return AlkuGramLang.alkuL("Реклама, кнопки ботов, длинные сообщения", "Ads, bot buttons, long messages", "广告、机器人按钮、长消息", "الإعلانات وأزرار البوت والرسائل الطويلة");
            case PAGE_MEDIA: return AlkuGramLang.alkuL("Голосовые, шумодав, эквалайзер, скорость загрузки", "Voice messages, noise reduction, equalizer, transfer speed", "语音、降噪、均衡器、传输速度", "الرسائل الصوتية وتقليل الضوضاء والمعادل وسرعة النقل");
            case PAGE_TON: return AlkuGramLang.alkuL("Кошельки, цены подарков, обозреватель, ключ toncenter", "Wallets, gift prices, explorer, toncenter key", "钱包、礼物价格、浏览器、toncenter 密钥", "المحافظ وأسعار الهدايا والمستكشف ومفتاح toncenter");
            case PAGE_APPEARANCE: return AlkuGramLang.alkuL("Секунды, ID сообщений, аватарки, истории, «Все чаты»", "Seconds, message IDs, avatars, stories, “All Chats”", "秒数、消息 ID、头像、动态、「所有聊天」", "الثواني ومعرّفات الرسائل والصور الرمزية والقصص و«كل الدردشات»");
            case PAGE_MASS_BLOCK: return AlkuGramLang.alkuL("Исключения для «Заблокировать всех»", "Exceptions for “Block All Members”", "「封禁所有成员」的例外", "استثناءات «حظر كل الأعضاء»");
        }
        return "";
    }

    public static int icon(int page) {
        switch (page) {
            case PAGE_PRIVACY: return R.drawable.msg_secret;
            case PAGE_EDITS: return R.drawable.msg_delete;
            case PAGE_CHATS: return R.drawable.msg_discussion;
            case PAGE_MEDIA: return R.drawable.msg_media;
            case PAGE_TON: return R.drawable.msg_gift_premium;
            case PAGE_APPEARANCE: return R.drawable.msg_palette;
            case PAGE_MASS_BLOCK: return R.drawable.msg_block;
        }
        return 0;
    }

    private final int page;
    private UniversalRecyclerView listView;
    private UniversalAdapter adapter;

    /** Size of the kept one-time media, counted when the page opens; -1 while counting. */
    private long oneTimeMediaSize = -1;
    private static final int[] UNREAD_DELETE_SECONDS = { 0, 30, 60, 300, 900, 3600, 21600, 86400 };

    public AlkuGramSettingsCategoryActivity(int page) {
        this.page = page;
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.alkuGramSettingsChanged);
        if (page == PAGE_EDITS) {
            countOneTimeMedia();
        }
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.alkuGramSettingsChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.alkuGramSettingsChanged && adapter != null) {
            adapter.update(true);
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(title(page));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        adapter = listView.adapter;
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.update(false);
        }
    }

    private static UItem toggle(int id, String title, String text, boolean checked) {
        UItem item = UItem.asCheck(id, title).setChecked(checked);
        item.subtext = text;
        return item;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        switch (page) {
            case PAGE_PRIVACY:
                items.add(toggle(BUTTON_SPY, org.telegram.messenger.AlkuGramLang.alkuL("Spy-режим", "Spy Mode", "Spy 模式", "وضع Spy"), org.telegram.messenger.AlkuGramLang.alkuL("Открывать чаты, не отмечая сообщения прочитанными", "Open chats without marking messages read", "打开聊天但不标记消息为已读", "فتح الدردشات دون تعليم الرسائل كمقروءة"), AlkuGramConfig.spyMode));
                items.add(toggle(BUTTON_ASK_GHOST_STORIES, org.telegram.messenger.AlkuGramLang.alkuL("Спрашивать перед историями", "Ask Before Stories", "发布动态前先询问", "السؤال قبل القصص"), org.telegram.messenger.AlkuGramLang.alkuL("Перед просмотром чужих историй предлагать включить режим невидимки", "Before watching someone else’s stories, offer to turn on ghost mode", "看别人的动态之前，提议打开隐身模式", "قبل مشاهدة قصص الآخرين، اقترح تفعيل وضع الإخفاء"), AlkuGramConfig.askGhostStories).setEnabled(!AlkuGramConfig.ghostMode));
                items.add(toggle(BUTTON_GHOST, org.telegram.messenger.AlkuGramLang.alkuL("Режим невидимки", "Ghost Mode", "隐身模式", "وضع التخفي"), org.telegram.messenger.AlkuGramLang.alkuL("Не показывать «в сети» — видно «был(а) … назад». Истории смотрятся незаметно: автор не видит просмотр", "Don’t show Online — others see “last seen … ago”. Stories are watched quietly: the author does not see the view", "不显示「在线」— 别人看到「最后上线…」。悄悄看动态：作者看不到这次浏览", "لا تعرض «متصل» — يظهر «آخر ظهور …». تُشاهد القصص بهدوء: لا يرى المؤلف المشاهدة"), AlkuGramConfig.ghostMode));
                items.add(toggle(BUTTON_ALWAYS_ONLINE, org.telegram.messenger.AlkuGramLang.alkuL("Всегда в сети", "Always Online", "始终在线", "دائماً متصل"),
                    AlkuGramConfig.ghostMode
                        ? org.telegram.messenger.AlkuGramLang.alkuL("Не работает в режиме невидимки", "Doesn’t work in ghost mode", "隐身模式下不可用", "لا يعمل في وضع الشبح")
                        : org.telegram.messenger.AlkuGramLang.alkuL("Оставаться «в сети», пока приложение работает, в том числе в фоне", "Stay “online” while the app is running, including in background", "应用在运行时保持「在线」，包括后台运行时", "ابق «متصلًا» أثناء تشغيل التطبيق، بما في ذلك في الخلفية"),
                    AlkuGramConfig.alwaysOnline).setEnabled(!AlkuGramConfig.ghostMode));
                // AlkuGram (iOS 311)
                items.add(toggle(BUTTON_OFFLINE_IN_BACKGROUND, org.telegram.messenger.AlkuGramLang.alkuL("Не в сети после сворачивания", "Offline When Minimized", "最小化后离线", "غير متصل عند التصغير"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Свернули приложение — вы не в сети, даже если оно продолжает работать в фоне (вечная активность, отправка файлов). Не действует при «Всегда в сети»", "Once the app is minimized you’re offline, even while it keeps working in the background (endless activity, uploads). Doesn’t apply with “Always Online”", "应用最小化后即离线，即使它仍在后台运行（持续活动、上传）。开启「始终在线」时不生效", "بعد تصغير التطبيق تصبح غير متصل، حتى لو استمر بالعمل في الخلفية (النشاط الدائم، الرفع). لا يسري مع «متصل دائمًا»"),
                    AlkuGramConfig.offlineInBackground));
                items.add(toggle(BUTTON_SHARE_REG_DATES, org.telegram.messenger.AlkuGramLang.alkuL("Уточнять даты регистрации", "Refine Registration Dates", "细化注册日期", "تحسين تواريخ التسجيل"), org.telegram.messenger.AlkuGramLang.alkuL("Анонимно отправлять месяц регистрации, который показывает Telegram (ID округляется до 100 000), чтобы точнее оценивать даты в профилях", "Anonymously send the registration month Telegram shows (the ID is rounded to 100,000) to estimate dates in profiles more precisely", "匿名发送 Telegram 显示的注册月份（ID 会四舍五入到 100 000），以便更准确地估计资料中的日期", "إرسال شهر التسجيل الذي يعرضه Telegram دون اسم (يُقرَّب المعرّف إلى 100 000) لتقدير التواريخ في الملفات بدقة أكبر"), AlkuGramConfig.shareRegistrationDates));
                items.add(toggle(BUTTON_SHOW_PRESENCE, org.telegram.messenger.AlkuGramLang.alkuL("Показывать, что я в AlkuGram", "Show That I Use AlkuGram", "显示我正在使用 AlkuGram", "إظهار أنني أستخدم AlkuGram"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Другие пользователи AlkuGram увидят значок у вашего имени и оформление вашей карты кошелька. На сервер AlkuGram уходит только хэш вашего ID; чьи профили вы открываете, сервер не знает", "Other AlkuGram users see a badge by your name and how your wallet card looks. Only a hash of your ID goes to AlkuGram’s server; it never learns whose profiles you open", "其他 AlkuGram 用户会在你的名字旁看到标记，以及你的钱包卡外观。发到 AlkuGram 服务器的只有你的 ID 哈希；服务器不知道你打开了谁的资料", "يرى مستخدمو AlkuGram الآخرون شارة بجانب اسمك ومظهر بطاقة محفظتك. يذهب إلى خادم AlkuGram فقط تجزئة معرّفك؛ ولا يعرف ملفات من تفتح"),
                    AlkuGramConfig.showAlkuGramPresence));
                final int alkuHiddenCount = org.telegram.messenger.AlkuGramChatRules.dialogsWith(org.telegram.messenger.AlkuGramChatRules.HIDDEN).size();
                items.add(UItem.asButton(BUTTON_HIDDEN_CHATS, org.telegram.messenger.AlkuGramLang.alkuL("Скрытые чаты", "Hidden Chats", "隐藏聊天", "محادثات مخفية"), alkuHiddenCount > 0 ? String.valueOf(alkuHiddenCount) : ""));
                // iOS "Повторный Face ID для чатов"; shortened so the row keeps its value visible.
                items.add(UItem.asButton(BUTTON_LOCK_INTERVAL, org.telegram.messenger.AlkuGramLang.alkuL("Запрос отпечатка", "Ask Fingerprint", "要求指纹", "طلب البصمة"), org.telegram.messenger.AlkuGramChatRules.lockIntervalTitle(org.telegram.messenger.AlkuGramChatRules.getLockInterval())));
                // Hidden messages (iOS 270): everyone sees a cover word, AlkuGram users the real, encrypted text.
                items.add(toggle(BUTTON_HIDDEN_MESSAGES, org.telegram.messenger.AlkuGramLang.alkuL("Скрытые сообщения", "Hidden Messages", "隐藏的消息", "الرسائل المخفية"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Зажмите «Отправить» ▸ «Скрытое сообщение»: в чате все увидят обычное «ок» или «👍», а собеседник с AlkuGram — настоящий текст. Он зашифрован на устройстве, сервер AlkuGram хранит только открытые ключи", "Hold Send ▸ Hidden Message: everyone in the chat sees a plain “ok” or “👍”, and people with AlkuGram see the real text. It's encrypted on the device; AlkuGram's server keeps only public keys", "按住发送 ▸ 隐藏消息：聊天中所有人看到普通的「ok」或「👍」，装有 AlkuGram 的人看到真实文本。在设备上加密；AlkuGram 服务器仅保存公钥", "اضغط مطولًا إرسال ▸ رسالة مخفية: يرى الجميع في المحادثة «ok» أو «👍» عاديًا، ومن لديه AlkuGram النص الحقيقي. مُشفَّر على الجهاز؛ خادم AlkuGram يحتفظ بالمفاتيح العامة فقط"),
                    org.telegram.messenger.AlkuGramHidden.isEnabled()));
                if (org.telegram.messenger.AlkuGramHidden.isEnabled()) {
                    items.add(toggle(BUTTON_HIDDEN_REVEAL_ON_HOLD, org.telegram.messenger.AlkuGramLang.alkuL("Скрывать до нажатия", "Hide Until Tapped", "点击前隐藏", "إخفاء حتى النقر"),
                        org.telegram.messenger.AlkuGramLang.alkuL("Скрытые сообщения закрыты пеленой, пока на них не нажать, а в списке чатов видно только «🤫 Скрытое сообщение»", "Hidden messages stay veiled until tapped, and the chat list shows only “🤫 Hidden message”", "隐藏消息在点按前保持遮蔽，聊天列表仅显示「🤫 隐藏消息」", "تبقى الرسائل المخفية مقنّعة حتى النقر، وتعرض قائمة المحادثات فقط «🤫 رسالة مخفية»"),
                        org.telegram.messenger.AlkuGramHidden.revealOnHold()));
                    items.add(UItem.asButton(BUTTON_HIDDEN_COVERS, org.telegram.messenger.AlkuGramLang.alkuL("Слова-прикрытия", "Cover Words", "掩护词", "كلمات التمويه"),
                        org.telegram.messenger.AlkuGramHidden.matchCovers() ? org.telegram.messenger.AlkuGramLang.alkuL("По смыслу", "By meaning", "按含义", "حسب المعنى") : org.telegram.messenger.AlkuGramLang.alkuL("Случайно", "Random", "随机", "عشوائي")));
                }
                // Android only: the device name Telegram shows in the sessions list.
                items.add(UItem.asButton(BUTTON_DEVICE_NAME, org.telegram.messenger.AlkuGramLang.alkuL("Имя устройства", "Device Name", "设备名称", "اسم الجهاز"), AlkuGramConfig.deviceModel()));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Настройки хранятся только на этом устройстве. Отправка своего сообщения в чат по-прежнему отмечает его прочитанным на сервере — это ограничение Telegram. Вечная активность («печатает…») — кнопка в шапке чата.\n\n", "Settings stay on this device only. Sending your own message in a chat still marks it read on the server — that is a Telegram limit. Kept activity (“typing…”) is a button in the chat header.\n\n", "设置只保存在这台设备上。在聊天中发送自己的消息仍会在服务器上标为已读 — 这是 Telegram 的限制。保持活动（“正在输入…”）是聊天标题栏里的按钮。\n\n", "تبقى الإعدادات على هذا الجهاز فقط. إرسال رسالتك في دردشة ما زال يعلّمها كمقروءة على الخادم — هذا حد من Telegram. النشاط المستمر («يكتب…») زر في رأس الدردشة.\n\n")
                    + org.telegram.messenger.AlkuGramLang.alkuL("«Запрос отпечатка»: как долго защищённый чат и папка остаются открытыми.", "“Ask Fingerprint”: how long a locked chat or folder stays open.", "「要求指纹」：锁定的聊天和文件夹保持打开多久。", "«طلب البصمة»: كم تبقى الدردشة أو المجلد المقفول مفتوحًا.")));
                break;
            case PAGE_EDITS:
                items.add(toggle(BUTTON_SHOW_DELETED_MARK, org.telegram.messenger.AlkuGramLang.alkuL("Значок 🗑 у удалённых", "🗑 Mark on Deleted", "🗑 标记已删除", "🗑 علامة على المحذوف"), org.telegram.messenger.AlkuGramLang.alkuL("Отмечать сообщения, которые собеседник удалил", "Mark messages the other person deleted", "标记对方已删除的消息", "وضع علامة على الرسائل التي حذفها الطرف الآخر"), AlkuGramConfig.showDeletedMark));
                items.add(toggle(BUTTON_DIM_DELETED, org.telegram.messenger.AlkuGramLang.alkuL("Полупрозрачные удалённые", "Dim Deleted Messages", "淡化已删除的消息", "تعتيم الرسائل المحذوفة"), org.telegram.messenger.AlkuGramLang.alkuL("Рисовать удалённые сообщения приглушённо", "Draw deleted messages dimmed", "以淡化样式绘制已删除的消息", "رسم الرسائل المحذوفة باهتة"), AlkuGramConfig.dimDeletedMessages));
                items.add(toggle(BUTTON_SHOW_EDITED_MARK, org.telegram.messenger.AlkuGramLang.alkuL("Значок ✏️ у изменённых", "✏️ Mark on Edited", "✏️ 标记已编辑", "✏️ علامة على المعدّل"), org.telegram.messenger.AlkuGramLang.alkuL("Отмечать изменённые сообщения значком", "Mark edited messages with an icon", "用图标标记已编辑的消息", "وضع علامة على الرسائل المعدّلة بأيقونة"), AlkuGramConfig.showEditedMark));
                items.add(toggle(BUTTON_SHOW_EDIT_HISTORY, org.telegram.messenger.AlkuGramLang.alkuL("История правок", "Edit History", "编辑历史", "سجل التعديلات"), org.telegram.messenger.AlkuGramLang.alkuL("Показывать прежние версии текста зачёркнутыми", "Show previous versions of the text crossed out", "以删除线显示文本的先前版本", "إظهار الإصدارات السابقة من النص مشطوبة"), AlkuGramConfig.showEditHistory));
                if (AlkuGramConfig.showEditHistory) {
                    // A sub-option of "Edit History", shown only while it's on (as in iOS).
                    items.add(toggle(BUTTON_SMART_EDIT_HISTORY, org.telegram.messenger.AlkuGramLang.alkuL("Смарт-редактирование", "Smart Edit History", "智能编辑历史", "سجل التعديل الذكي"),
                        org.telegram.messenger.AlkuGramLang.alkuL("Только последняя правка: удалённые слова зачёркнуты прямо в тексте, новые выделены цветом", "Latest edit only: removed words are crossed out right in the text, new ones are highlighted", "仅显示最后一次编辑：删除的词在文中删除线，新增词高亮显示", "آخر تعديل فقط: الكلمات المحذوفة مشطوبة في النص، والجديدة مميزة باللون"),
                        AlkuGramConfig.smartEditHistory));
                }
                items.add(toggle(BUTTON_TRACK_BOT_MESSAGES, org.telegram.messenger.AlkuGramLang.alkuL("Правки и удаления у ботов", "Bot Edits and Deletions", "机器人的编辑与删除", "تعديلات وحذف البوتات"), org.telegram.messenger.AlkuGramLang.alkuL("Сохранять историю правок и удалённые сообщения ботов. Выкл. — у ботов как в обычном Telegram", "Keep edit history and deleted messages of bots. Off — bots behave as in regular Telegram", "保留机器人的编辑历史与已删除消息。关闭 — 机器人行为与普通 Telegram 相同", "الاحتفاظ بسجل تعديلات ورسائل البوت المحذوفة. إيقاف — يتصرف البوت كـ Telegram العادي"), AlkuGramConfig.trackBotMessages));
                // Android only: kept one-time media and reloading the chat list.
                // iOS: one-time media (view-once and short-timer) is kept out of the cache cleaning; cleared only here
                items.add(UItem.asButton(BUTTON_ONE_TIME_MEDIA, org.telegram.messenger.AlkuGramLang.alkuL("Одноразовые медиа", "One-Time Media", "一次性媒体", "وسائط لمرة واحدة"),
                    oneTimeMediaSize < 0 ? "…" : org.telegram.messenger.AndroidUtilities.formatFileSize(oneTimeMediaSize)));
                // iOS 13.2: fetch the chat list again from the top, and the recent history of the newest chats
                items.add(UItem.asButton(BUTTON_RESTORE, org.telegram.messenger.AlkuGramLang.alkuL("Восстановить переписки", "Restore Conversations", "恢复聊天记录", "استعادة المحادثات"),
                    org.telegram.messenger.AlkuGramRestoreConversations.isRunning() ? "…" : ""));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Удалённые и прежние версии сообщений сохраняются только на этом устройстве, пока AlkuGram их видел. Кнопка с часами рядом с изменённым сообщением переключает смарт-вид и все версии.", "Deleted messages and earlier versions are kept only on this device, for what AlkuGram has seen. The clock button next to an edited message switches between the smart view and all versions.", "已删除的消息和较早版本仅保存在本设备上（AlkuGram 曾见过的部分）。编辑消息旁的时钟按钮可在智能视图与全部版本间切换。", "الرسائل المحذوفة والإصدارات السابقة تُحفظ على هذا الجهاز فقط لما رآه AlkuGram. زر الساعة بجانب الرسالة المعدّلة يبدّل بين العرض الذكي وكل الإصدارات.")));
                break;
            case PAGE_CHATS:
                items.add(toggle(BUTTON_UNREAD_ON_AVATARS, org.telegram.messenger.AlkuGramLang.alkuL("Непрочитанные на аватарках", "Unread on Avatars", "头像显示未读标记", "غير المقروء على الصور الرمزية"), org.telegram.messenger.AlkuGramLang.alkuL("Счётчик непрочитанных личных сообщений от участника под его аватаркой", "Count of unread private messages from a member under their avatar", "成员头像下显示来自该成员的未读私聊消息数", "عدد الرسائل الخاصة غير المقروءة من عضو تحت صورته"), AlkuGramConfig.unreadCountOnAvatars));
                items.add(toggle(BUTTON_BUTTON_MENU, org.telegram.messenger.AlkuGramLang.alkuL("Меню у кнопок ботов", "Bot Button Menu", "机器人按钮菜单", "قائمة أزرار البوت"), org.telegram.messenger.AlkuGramLang.alkuL("Зажатие кнопки под сообщением: меню со значением кнопки и копированием. Выкл. — прежний вид", "Holding a button under a message opens a menu with its value and copying. Off — the old behavior", "长按消息下方按钮：打开含按钮值与复制的菜单。关闭 — 恢复旧行为", "الضغط مطولًا على زر تحت الرسالة: قائمة بقيمته والنسخ. إيقاف — السلوك السابق"), AlkuGramConfig.buttonContextMenu));
                items.add(toggle(BUTTON_HIDE_ADS, org.telegram.messenger.AlkuGramLang.alkuL("Отключить рекламу", "Disable Ads", "关闭广告", "تعطيل الإعلانات"), org.telegram.messenger.AlkuGramLang.alkuL("Спонсорские сообщения в каналах, реклама в видео и в поиске — даже без Premium", "Sponsored messages in channels, ads in videos and in search — even without Premium", "频道中的赞助消息、视频和搜索中的广告——即使未开通 Premium", "رسائل مدعومة في القنوات وإعلانات في الفيديو والبحث — حتى بدون Premium"), AlkuGramConfig.hideAds));
                // AlkuGram (iOS 311)
                items.add(toggle(BUTTON_HIDE_NEWS_ADS, org.telegram.messenger.AlkuGramLang.alkuL("Без рекламы в новостях", "No Ads in News", "新闻中无广告", "بلا إعلانات في الأخبار"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Спонсорские посты не показываются во вкладке «Новости» (Для вас и Добавленные), и AlkuGram их даже не запрашивает", "Sponsored posts don’t show in the News tab (For You and Added), and AlkuGram doesn’t even ask for them", "「新闻」标签页（为你推荐和已添加）中不显示赞助帖子，AlkuGram 也不会请求它们", "لا تظهر المنشورات المموّلة في تبويب «الأخبار» (لك والمضافة)، ولا يطلبها AlkuGram أصلًا"),
                    AlkuGramConfig.hideNewsAds));
                // AlkuGram (iOS AlkuGramNewsFilter): also in News, long press on the Compact / Expanded button.
                items.add(toggle(BUTTON_NEWS_HIDE_ARCHIVED, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть архивные каналы в новостях", "Hide Archived Channels in News", "在资讯中隐藏已归档的频道", "إخفاء القنوات المؤرشفة في الأخبار"), org.telegram.messenger.AlkuGramLang.alkuL("Посты каналов из архива не показываются в «Для вас» и «Добавленные»", "Posts of archived channels are left out of For You and Added", "已归档频道的帖子不显示在「为你推荐」和「已添加」中", "لا تظهر منشورات القنوات المؤرشفة في «لك» و«المضافة»"), AlkuGramConfig.newsHideArchived));
                // AlkuGram (iOS 13.2)
                items.add(toggle(BUTTON_DISABLE_BOT_WIDGETS, org.telegram.messenger.AlkuGramLang.alkuL("Отключить виджеты ботов", "Disable Bot Widgets", "禁用机器人小组件", "تعطيل ويدجت البوتات"), org.telegram.messenger.AlkuGramLang.alkuL("Виджеты в сообщениях ботов не запускаются — вместо них плашка. Защита от уязвимости в виджетах", "Widgets in bot messages do not run; a placeholder shows instead. Protects from the widget vulnerability", "机器人消息中的小组件不会运行，仅显示占位。用于防范小组件漏洞", "لا تعمل الودجات في رسائل البوت؛ يظهر بديل. يحمي من ثغرة الودجات"), AlkuGramConfig.disableBotWidgets));
                items.add(UItem.asButton(BUTTON_WIDGET_RENDERER, org.telegram.messenger.AlkuGramLang.alkuL("HTML-виджеты", "HTML Widgets", "HTML 小组件", "ودجات HTML"), widgetRendererText(AlkuGramConfig.widgetRenderer)));
                items.add(toggle(BUTTON_VIEWS_GAIN, org.telegram.messenger.AlkuGramLang.alkuL("Просмотры за сегодня", "Views Today", "今日浏览", "المشاهدات اليوم"), org.telegram.messenger.AlkuGramLang.alkuL("В своих каналах рядом с просмотрами поста — сколько он набрал за сегодня, с 00:00", "In your channels, next to a post’s views — how many it got today, since 00:00", "在你的频道里，浏览次数旁显示今天从 00:00 起的增长", "في قنواتك، بجانب مشاهدات المشاركة — كم جمعتها اليوم منذ 00:00"), AlkuGramConfig.showViewsGain));
                items.add(toggle(BUTTON_SAVE_PROTECTED, org.telegram.messenger.AlkuGramLang.alkuL("Сохранять в защищённых чатах", "Save in protected chats", "在受保护的聊天中保存", "الحفظ في الدردشات المحمية"), org.telegram.messenger.AlkuGramLang.alkuL("Скачивание, копирование и скриншоты работают там, где это запрещено, включая личные чаты. Секретные чаты остаются защищёнными. Пересылку из групп и каналов блокирует сервер", "Downloads, copying and screenshots work where they are forbidden, including private chats. Secret chats stay protected. The server blocks forwarding from groups and channels", "在禁止的地方仍可下载、复制和截图，包括私聊。秘密聊天仍然受保护。群组和频道的转发由服务器阻止", "يعمل التنزيل والنسخ ولقطات الشاشة حيث هي ممنوعة، بما فيها الدردشات الخاصة. تبقى الدردشات السرية محمية. الخادم يمنع إعادة التوجيه من المجموعات والقنوات"), AlkuGramConfig.saveProtected));
                items.add(UItem.asButton(BUTTON_MENTION_BOTS_LIMIT, org.telegram.messenger.AlkuGramLang.alkuL("Инлайн-боты при вводе @", "Inline Bots When Typing @", "输入 @ 时显示内联机器人", "بوتات مضمّنة عند كتابة @"), mentionLimitText(AlkuGramConfig.mentionInlineBotsLimit)));
                items.add(UItem.asButton(BUTTON_UNREAD_DELETE, org.telegram.messenger.AlkuGramLang.alkuL("Удалять непрочитанные", "Delete Unread Messages", "删除未读消息", "حذف الرسائل غير المقروءة"), unreadDeleteText(AlkuGramConfig.unreadAutoDeleteSeconds)));
                items.add(UItem.asButton(BUTTON_LONG_MESSAGES, org.telegram.messenger.AlkuGramLang.alkuL("Длинные сообщения", "Long Messages", "长消息", "الرسائل الطويلة"), longMessagesText(AlkuGramConfig.longMessagesMode)));
                items.add(UItem.asButton(BUTTON_UNREAD_BUTTON, org.telegram.messenger.AlkuGramLang.alkuL("Кнопка «к непрочитанным»", "“Back to Unread” Button", "「返回未读」按钮", "زر «العودة إلى غير المقروء»"), unreadButtonText(AlkuGramConfig.unreadButtonMode)));
                items.add(UItem.asButton(BUTTON_TRIPLE_TAP, org.telegram.messenger.AlkuGramLang.alkuL("Тройное нажатие", "Triple Tap", "三连按", "الضغطة الثلاثية"), AlkuGramConfig.tripleTapEnabled ? tripleTapText() : org.telegram.messenger.AlkuGramLang.alkuL("Выкл.", "Off", "关", "إيقاف")));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("В группах на аватарке участника показывается, сколько его сообщений в личном чате с вами вы ещё не прочитали. Долгое нажатие на кнопку отправки → «Отправить несколько раз» повторяет сообщение с заданным интервалом.\n\n", "In groups, a member’s avatar shows how many of their private messages you have not read. Long-press Send → “Send Several Times” repeats the message on an interval.\n\n", "在群组里，成员头像会显示你还没读的私聊消息数。长按发送 →「发送多次」会按间隔重复消息。\n\n", "في المجموعات تظهر على صورة العضو كم من رسائله الخاصة لم تقرأها بعد. الضغط المطوّل على إرسال → «إرسال عدة مرات» يكرر الرسالة بفاصل.\n\n")
                    + org.telegram.messenger.AlkuGramLang.alkuL("«Удалять непрочитанные»: мои сообщения в личных чатах удаляются у обоих, если их не прочитали за это время.", "“Delete Unread Messages”: my messages in private chats are deleted for both sides if not read within this time.", "「删除未读」：私聊里我的消息如果在这段时间内没被读，会从双方删除。", "«حذف غير المقروء»: رسائلي في الدردشات الخاصة تُحذف لدى الطرفين إذا لم تُقرأ خلال هذه المدة.") + "\n"
                    + org.telegram.messenger.AlkuGramLang.alkuL("«Длинные сообщения»: текст длиннее 4096 символов — файлом .txt или несколькими сообщениями.", "“Long Messages”: text longer than 4096 characters — as a .txt file or several messages.", "「长消息」：超过 4096 个字符的文字会作为 .txt 文件或分成几条消息。", "«الرسائل الطويلة»: النص الأطول من 4096 حرفًا — كملف .txt أو عدة رسائل.") + "\n"
                    + org.telegram.messenger.AlkuGramLang.alkuL("«К непрочитанным»: стрелка вверх над кнопкой «вниз» возвращает к первому непрочитанному.", "“Back to Unread”: the up arrow above the down button jumps back to the first unread message.", "「回到未读」：向下按钮上方的向上箭头会回到第一条未读消息。", "«العودة إلى غير المقروء»: السهم للأعلى فوق زر الأسفل يعود إلى أول رسالة غير مقروءة.") + "\n"
                    + org.telegram.messenger.AlkuGramLang.alkuL("«HTML-виджеты»: «Как в Telegram» — официальная песочница Telegram с её лимитами и TelegramWidget API; «AlkuGram» — обычный WebView без лимитов.", "“HTML Widgets”: “As in Telegram” is Telegram’s own sandbox with its limits and the TelegramWidget API; “AlkuGram” is a plain WebView with no limits.", "「HTML 小组件」：「与 Telegram 相同」是 Telegram 自己的沙盒，有它的限制和 TelegramWidget API；「AlkuGram」是没有限制的普通 WebView。", "«ودجات HTML»: «كما في Telegram» هي بيئة Telegram الرسمية بحدودها وTelegramWidget API؛ «AlkuGram» هي WebView عادي بلا حدود.")));
                break;
            case PAGE_MEDIA:
                // AlkuGram (iOS voiceAsText): incoming voice messages are transcribed as they come into view
                items.add(toggle(BUTTON_VOICE_AS_TEXT, org.telegram.messenger.AlkuGramLang.alkuL("Голосовые текстом", "Voice Messages as Text", "语音转文字", "الرسائل الصوتية كنص"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Входящие голосовые сразу расшифровываются на устройстве и показываются текстом. Послушать можно как обычно", "Incoming voice messages are transcribed on the device right away and shown as text. You can still listen as usual", "收到的语音消息会立即在设备上转写并以文字显示。仍可照常收听", "تُنسَخ رسائل الصوت الواردة على الجهاز فورًا وتُعرض كنص. يمكنك الاستماع كالمعتاد"),
                    AlkuGramConfig.voiceAsText));
                // AlkuGram (iOS 316): long round videos, next to voiceAsText as in iOS's media category
                items.add(toggle(BUTTON_LONG_ROUND_VIDEOS, org.telegram.messenger.AlkuGramLang.alkuL("Длинные кружки", "Long Video Messages", "长视频消息", "رسائل فيديو طويلة"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Кружок пишется сколько угодно, а при отправке делится на кружки длиной, как в настройках камеры (до 59 с), и остаток", "A video message records as long as you like and is sent as several, each as long as the camera settings allow (up to 59 s), plus the rest", "视频消息可任意时长录制，发送时按相机设置的时长（最长 59 秒）拆分为多条，外加剩余部分", "تُسجَّل رسالة الفيديو بأي طول وتُرسل كعدة رسائل بطول إعدادات الكاميرا (حتى 59 ث) والباقي"),
                    AlkuGramConfig.longRoundVideos));
                if (org.telegram.ui.Dictation.DictationAsr.isAvailable()) {
                    items.add(toggle(BUTTON_TG_ASR, org.telegram.messenger.AlkuGramLang.alkuL("Расшифровка на устройстве", "On-Device Transcription", "在设备上转写", "التفريغ على الجهاز"),
                        org.telegram.messenger.AlkuGramLang.alkuL("Кнопка расшифровки голосовых и кружков распознаёт речь без Premium и без интернета, движком Telegram. Язык определяется сам; модель (~32 МБ) скачивается один раз", "The transcribe button on voice and round messages recognizes speech without Premium or internet, with Telegram’s engine. The language is detected automatically; the model (~32 MB) downloads once", "语音和圆形视频的转写按钮用 Telegram 的引擎识别语音，不需要 Premium，也不需要网络。语言会自动判断；模型（约 32 MB）只下载一次", "زر تفريغ الرسائل الصوتية والدائرية يتعرّف على الكلام بلا Premium وبلا إنترنت، بمحرك Telegram. تُكتشف اللغة تلقائيًا؛ النموذج (~32 م.ب) يُنزَّل مرة واحدة"),
                        AlkuGramConfig.tgAsr));
                    items.add(toggle(BUTTON_LIVE_DICTATION, org.telegram.messenger.AlkuGramLang.alkuL("Текст при записи голосового", "Live Text While Recording", "录音时的文字", "نص أثناء تسجيل الصوت"),
                        org.telegram.messenger.AlkuGramLang.alkuL("Пока пишешь голосовое, над панелью записи появляется распознанный текст. Его можно отправить текстом вместо голосового", "While you record a voice message, the recognized text appears above the record bar. You can send it as text instead of the voice message", "录语音时，识别出的文字会出现在录音条上方。可以把它当成文字发送，而不是语音", "أثناء تسجيل رسالة صوتية يظهر النص المتعرَّف عليه فوق شريط التسجيل. يمكن إرساله نصًا بدل الصوت"),
                        AlkuGramConfig.liveDictation));
                }
                items.add(UItem.asButton(BUTTON_TRANSFER_SPEED, org.telegram.messenger.AlkuGramLang.alkuL("Скорость загрузки", "Transfer Speed", "传输速度", "سرعة النقل"), transferSpeedText(AlkuGramConfig.transferSpeed)));
                items.add(UItem.asButton(BUTTON_EQUALIZER, org.telegram.messenger.AlkuGramLang.alkuL("Эквалайзер и шумодав", "Equalizer & Denoise", "均衡器和降噪", "المعادل وتقليل الضوضاء"),
                    org.telegram.messenger.AlkuGramEqualizer.isEnabled() ? org.telegram.messenger.AlkuGramEqualizer.presetTitle() : (AlkuGramConfig.voiceDenoiseRecord || AlkuGramConfig.voiceDenoisePlayback ? org.telegram.messenger.AlkuGramLang.alkuL("Шумодав", "Denoise", "降噪", "تقليل الضوضاء") : "")));
                // Android only: camera controls for photos, videos and video messages.
                items.add(UItem.asButton(BUTTON_CAMERA, org.telegram.messenger.AlkuGramLang.alkuL("Управление камерой", "Camera Control", "相机控制", "التحكم بالكاميرا"), ""));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Шумодав и эквалайзер работают на устройстве: ничего не уходит на серверы.\n\n", "Noise reduction and the equalizer run on the device: nothing goes to any server.\n\n", "降噪与均衡器在设备上运行：不会发送到任何服务器。\n\n", "تقليل الضوضاء والمعادل يعملان على الجهاز: لا يُرسل شيء إلى أي خادم.\n\n")
                    + org.telegram.messenger.AlkuGramLang.alkuL("«Скорость загрузки»: сколько файлов и частей файла качается и отправляется одновременно. Пачки уходят по порядку.", "“Transfer Speed”: how many files and parts download and upload at once. Batches are still sent in order.", "「传输速度」：同时下载和上传多少个文件和分片。批次仍按顺序发送。", "«سرعة النقل»: كم ملفًا وجزءًا يُنزَّل ويُرفع معًا. الدفعات تُرسل بالترتيب.")));
                break;
            case PAGE_TON:
                items.add(toggle(BUTTON_HIDE_WALLET, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть Wallet", "Hide Wallet", "隐藏 Wallet", "إخفاء Wallet"), org.telegram.messenger.AlkuGramLang.alkuL("Убрать пункт Wallet из списка настроек", "Remove Wallet from the settings list", "从设置列表中移除 Wallet", "إزالة Wallet من قائمة الإعدادات"), AlkuGramConfig.hideWallet));
                items.add(toggle(BUTTON_WALLET_GRAM_COINS, org.telegram.messenger.AlkuGramLang.alkuL("Монеты GRAM на карточке", "GRAM coins on the card", "卡片上的 GRAM 硬币", "عملات GRAM على البطاقة"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Монеты катятся по карточке кошелька, когда наклоняешь телефон. Также в «Оформлении» кошелька", "Coins roll on the wallet card as you tilt the phone. Also in the wallet's Appearance", "倾斜手机时硬币在钱包卡片上滚动。也可在钱包的「外观」中设置", "تتدحرج العملات على بطاقة المحفظة عند إمالة الهاتف. متاح أيضًا في «المظهر» بالمحفظة"),
                    AlkuGramConfig.walletGramCoins));
                items.add(toggle(BUTTON_NUMBER_OWNER_WALLET, org.telegram.messenger.AlkuGramLang.alkuL("Кошелёк владельца +888", "+888 Owner Wallet", "+888 所有者钱包", "محفظة المالك +888"),
                    org.telegram.messenger.AlkuGramLang.alkuL("В профиле под анонимным номером — строка с кошельком, на котором он лежит. Метка «свой» / «аренда» видна всегда", "In a profile, under an anonymous number — a row with the wallet holding it. The “owned” / “rented” mark is always shown", "资料中匿名号码下方显示持有该号码的钱包行。「自有」/「租用」标记始终显示", "في الملف، تحت الرقم المجهول — صف بالمحفظة الحاملة. علامة «مملوك» / «مؤجّر» تظهر دائمًا"),
                    AlkuGramConfig.showNumberOwnerWallet));
                items.add(toggle(BUTTON_GIFT_MARKET, org.telegram.messenger.AlkuGramLang.alkuL("Цены с маркетов", "Marketplace Prices", "市场价格", "أسعار الأسواق"),
                    org.telegram.messenger.AlkuGramLang.alkuL("В окне подарка — флоры модели и фона, цвет фона, лоты и средняя цена. AlkuGram сам открывает мини-приложения Portals и MRKT и читает ответы, как ключ toncenter",
                        "In a gift's sheet — model and backdrop floors, the backdrop colour, listings and the average sale. AlkuGram opens the Portals and MRKT mini apps itself and reads their replies, the way it gets the toncenter key",
                        "在礼物窗口中显示型号和背景的地板价、背景颜色、挂单和平均成交价。AlkuGram 会自己打开 Portals 和 MRKT 小程序并读取结果，就像获取 toncenter 密钥一样",
                        "في نافذة الهدية: أدنى أسعار الطراز والخلفية ولون الخلفية والعروض ومتوسط سعر البيع. يفتح AlkuGram تطبيقَي Portals وMRKT المصغّرين بنفسه ويقرأ ردودهما، كما يحصل على مفتاح toncenter"),
                    org.telegram.messenger.AlkuGramGiftMarket.isEnabled()));
                items.add(UItem.asButton(BUTTON_EXPLORER, org.telegram.messenger.AlkuGramLang.alkuL("Обозреватель блокчейна", "Blockchain Explorer", "区块链浏览器", "مستكشف البلوكشين"), explorerText(AlkuGramConfig.explorer)));
                items.add(UItem.asButton(BUTTON_TONCENTER_KEY, org.telegram.messenger.AlkuGramLang.alkuL("Ключ toncenter", "toncenter Key", "toncenter 密钥", "مفتاح toncenter"),
                    org.telegram.messenger.AlkuGramToncenterKey.get() != null ? org.telegram.messenger.AlkuGramToncenterKey.mask(org.telegram.messenger.AlkuGramToncenterKey.get()) : org.telegram.messenger.AlkuGramLang.alkuL("Нет", "None", "无", "لا شيء")));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Метка «свой» / «аренда» у юзернеймов и номеров видна всегда; здесь — что показывать дополнительно.\n\n", "The “owned” / “rented” mark on usernames and numbers always shows; here is what to show in addition.\n\n", "用户名和号码上的「自有」/「租用」标记始终显示；此处设置额外显示的内容。\n\n", "علامة «مملوك» / «مؤجّر» على أسماء المستخدمين والأرقام تظهر دائمًا؛ هنا ما يُعرض إضافةً.\n\n")
                    + org.telegram.messenger.AlkuGramLang.alkuL("«Обозреватель блокчейна»: где открывать кошельки и транзакции, в том числе ссылки gram.org с Fragment.", "“Blockchain Explorer”: where wallets and transactions open, including gram.org links from Fragment.", "「区块链浏览器」：在哪里打开钱包和交易，包括来自 Fragment 的 gram.org 链接。", "«مستكشف البلوكشين»: أين تُفتح المحافظ والمعاملات، بما فيها روابط gram.org من Fragment.") + "\n"
                    + org.telegram.messenger.AlkuGramLang.alkuL("«Ключ toncenter»: ", "“toncenter Key”: ", "「toncenter 密钥」：", "«مفتاح toncenter»: ") + org.telegram.messenger.AlkuGramLang.alkuL("Подарки и номера Fragment проверяются до 10 раз быстрее. Ключ бесплатный, AlkuGram сам получит его у @tonapibot", "Gifts and Fragment numbers are checked up to 10 times faster. The key is free; AlkuGram gets it from @tonapibot by itself", "礼物和 Fragment 号码检查最多快 10 倍。密钥免费，AlkuGram 会自行从 @tonapibot 获取", "تُفحص الهدايا وأرقام Fragment أسرع حتى 10 مرات. المفتاح مجاني؛ يحصل AlkuGram عليه من @tonapibot بنفسه")));
                break;
            case PAGE_APPEARANCE:
                items.add(toggle(BUTTON_SECONDS_IN_TIME, org.telegram.messenger.AlkuGramLang.alkuL("Секунды во времени", "Seconds in Time", "时间中的秒数", "الثواني في الوقت"), org.telegram.messenger.AlkuGramLang.alkuL("Время сообщений с точностью до секунды", "Message time down to the second", "消息时间精确到秒", "وقت الرسالة بدقة الثانية"), AlkuGramConfig.showSecondsInTime));
                items.add(toggle(BUTTON_HIDE_GROUP_AVATARS, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть аватарки в группах", "Hide Avatars in Groups", "在群组中隐藏头像", "إخفاء الصور الرمزية في المجموعات"), org.telegram.messenger.AlkuGramLang.alkuL("Не показывать аватарки отправителей рядом с сообщениями", "Don’t show sender avatars next to messages", "不在消息旁显示发送者头像", "عدم إظهار صور المرسل بجانب الرسائل"), AlkuGramConfig.hideGroupAvatars));
                items.add(toggle(BUTTON_HIDE_STORIES, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть истории", "Hide Stories", "隐藏动态", "إخفاء القصص"), org.telegram.messenger.AlkuGramLang.alkuL("Убрать истории над списком чатов", "Remove stories above the chat list", "移除聊天列表上方的动态", "إزالة القصص فوق قائمة الدردشة"), AlkuGramConfig.hideStories));
                // AlkuGram (iOS 311)
                items.add(toggle(BUTTON_HIDE_ALL_CHATS_FOLDER, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть папку «Все чаты»", "Hide “All Chats” Folder", "隐藏「所有聊天」文件夹", "إخفاء مجلد «كل الدردشات»"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Над списком чатов остаются только ваши папки. Меню «Все чаты» (редактирование папок) переезжает на самую левую папку — оттуда «Все чаты» можно вернуть", "Only your own folders stay above the chat list. The “All Chats” menu (editing folders) moves to the leftmost folder — bring “All Chats” back from there", "聊天列表上方只保留你自己的文件夹。「所有聊天」的菜单（编辑文件夹）移到最左侧的文件夹——可从那里恢复「所有聊天」", "تبقى مجلداتك فقط فوق قائمة الدردشات. تنتقل قائمة «كل الدردشات» (تعديل المجلدات) إلى المجلد الأيسر — ومنه يمكن إعادة «كل الدردشات»"),
                    AlkuGramConfig.hideAllChatsFolder));
                items.add(toggle(BUTTON_CHAT_AVATAR_STORIES, org.telegram.messenger.AlkuGramLang.alkuL("Истории на аватарках в чатах", "Stories on Avatars in Chats", "聊天头像上的动态", "القصص على الصور الرمزية في الدردشات"), org.telegram.messenger.AlkuGramLang.alkuL("Кольцо вокруг аватарки отправителя, у которого есть истории; просмотренные — серым", "A ring around the avatar of a sender who has stories; watched ones in grey", "有动态的发送者头像外显示圆环；已看过的为灰色", "حلقة حول صورة المرسل الذي لديه قصص؛ المشاهَدة باللون الرمادي"), AlkuGramConfig.chatAvatarStories));
                items.add(toggle(BUTTON_CHAT_AVATAR_STORIES_OPEN, org.telegram.messenger.AlkuGramLang.alkuL("Открывать истории по аватарке", "Open Stories from the Avatar", "点击头像打开动态", "فتح القصص من الصورة الرمزية"), org.telegram.messenger.AlkuGramLang.alkuL("Нажатие на аватарку с кольцом открывает истории. Профиль — по нажатию на имя или долгому нажатию на аватарку", "Tapping an avatar with a ring opens the stories. The profile opens from the name, or by holding the avatar", "点击带圆环的头像会打开动态。点名字或长按头像可打开资料页", "النقر على صورة رمزية بحلقة يفتح القصص. يُفتح الملف الشخصي من الاسم أو بالضغط المطوّل على الصورة"), AlkuGramConfig.chatAvatarStoriesOpen));
                items.add(toggle(BUTTON_HIDE_EXPIRED_SUBS, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть истёкшие подписки", "Hide Expired Subscriptions", "隐藏已过期的订阅", "إخفاء الاشتراكات المنتهية"), org.telegram.messenger.AlkuGramLang.alkuL("В «Моих звёздах» не показывать закончившиеся подписки", "In My Stars, hide subscriptions that have ended", "在「我的星星」中不显示已结束的订阅", "في «نجومي» لا تعرض الاشتراكات المنتهية"), AlkuGramConfig.hideExpiredSubscriptions));
                items.add(toggle(BUTTON_MESSAGE_IDS, org.telegram.messenger.AlkuGramLang.alkuL("ID сообщений", "Message IDs", "消息 ID", "مُعرّفات الرسائل"), org.telegram.messenger.AlkuGramLang.alkuL("Номер сообщения рядом со временем: «#1234 · 21:08»", "The message number next to the time: “#1234 · 21:08”", "时间旁的消息编号：「#1234 · 21:08」", "رقم الرسالة بجانب الوقت: «#1234 · 21:08»"), AlkuGramConfig.showMessageIds));
                // AlkuGram (iOS 324)
                items.add(toggle(BUTTON_PROFILE_ID_ROW, org.telegram.messenger.AlkuGramLang.alkuL("ID в профиле", "ID in Profiles", "资料中的 ID", "المُعرّف في الملف الشخصي"),
                    org.telegram.messenger.AlkuGramLang.alkuL("Строка «ID · DC · дата регистрации» в профиле пользователя", "The “ID · DC · registration date” row in user profiles", "用户资料中的「ID · DC · 注册日期」一行", "سطر «المُعرّف · DC · تاريخ التسجيل» في ملف المستخدم"),
                    AlkuGramConfig.showProfileIdRow));
                // Android only.
                items.add(UItem.asButton(BUTTON_GLASS, org.telegram.messenger.AlkuGramLang.alkuL("Жидкое стекло", "Liquid Glass", "液态玻璃", "زجاج سائل"), AlkuGramConfig.glassOpacity > 0 ? AlkuGramConfig.glassOpacity + "%" : ""));
                items.add(UItem.asButton(BUTTON_FRAME_RATE, frameRateTitle(), frameRateText(AlkuGramConfig.frameRate)));
                items.add(UItem.asButton(BUTTON_TAB_BAR, org.telegram.messenger.AlkuGramLang.alkuL("Нижняя панель", "Bottom Bar", "底部栏", "الشريط السفلي"), ""));
                items.add(UItem.asButton(BUTTON_FONT, org.telegram.messenger.AlkuGramLang.alkuL("Шрифт", "Font", "字体", "الخط"), org.telegram.messenger.AlkuGramFonts.title(org.telegram.messenger.AlkuGramFonts.current())));
                items.add(toggle(BUTTON_IOS_DESIGN, org.telegram.messenger.AlkuGramLang.alkuL("Дизайн iOS", "iOS Design", "iOS 设计", "تصميم iOS"), org.telegram.messenger.AlkuGramLang.alkuL("Внешний вид как в AlkuGram для iPhone: цвета, шрифт, скруглённые блоки, стеклянные панели. Выкл. — стандартный Android", "Looks like AlkuGram on iPhone: colors, font, rounded blocks, glass panels. Off — standard Android", "外观与 iPhone 上的 AlkuGram 相同：颜色、字体、圆角区块、玻璃面板。关闭则为标准 Android", "المظهر كما في AlkuGram على iPhone: الألوان والخط والكتل المستديرة والألواح الزجاجية. الإيقاف — أندرويد العادي"), AlkuGramConfig.getBoolean(AlkuGramConfig.KEY_IOS_DESIGN)));
                items.add(toggle(BUTTON_IOS_HEADER, org.telegram.messenger.AlkuGramLang.alkuL("Шапка профиля iOS", "iOS Profile Header", "iOS 资料页头", "رأس الملف بنمط iOS"), org.telegram.messenger.AlkuGramLang.alkuL("Шапка профиля и настроек как на iPhone. Выкл. — новая стеклянная шапка Telegram", "Profile and settings header as on iPhone. Off — Telegram's new glass header", "资料和设置的页头与 iPhone 相同。关闭则使用 Telegram 的新玻璃页头", "رأس الملف والإعدادات كما على iPhone. الإيقاف — رأس Telegram الزجاجي الجديد"), AlkuGramConfig.iosHeaderChosen).setEnabled(AlkuGramConfig.iosDesign));
                items.add(toggle(BUTTON_CONTACTS_TAB, org.telegram.messenger.AlkuGramLang.alkuL("Вкладка «Контакты»", "Contacts Tab", "「联系人」标签", "علامة «جهات الاتصال»"), org.telegram.messenger.AlkuGramLang.alkuL("Кнопка «Контакты» в нижней панели", "The Contacts button in the bottom bar", "底部栏的「联系人」按钮", "زر «جهات الاتصال» في الشريط السفلي"), !AlkuGramConfig.getBoolean(org.telegram.ui.MainTabsActivity.KEY_HIDE_CONTACTS_TAB)));
                if (AlkuGramConfig.iosDesign) {
                    items.add(toggle(BUTTON_CALLS_TAB, org.telegram.messenger.AlkuGramLang.alkuL("Вкладка «Звонки»", "Calls Tab", "「通话」标签", "علامة «المكالمات»"), org.telegram.messenger.AlkuGramLang.alkuL("Кнопка «Звонки» в нижней панели", "The Calls button in the bottom bar", "底部栏的「通话」按钮", "زر «المكالمات» في الشريط السفلي"), !AlkuGramConfig.getBoolean(org.telegram.ui.MainTabsActivity.KEY_HIDE_CALLS_TAB)));
                }
                items.add(UItem.asButton(BUTTON_LARP, "LARP", ""));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Изменения применяются к сообщениям при следующей отрисовке чата.", "Changes apply to messages the next time the chat is drawn.", "更改会在下次绘制聊天时应用到消息。", "تُطبَّق التغييرات على الرسائل عند رسم الدردشة في المرة التالية.")));
                break;
            case PAGE_MASS_BLOCK:
                items.add(toggle(BUTTON_MASS_BLOCK_CONTACTS, org.telegram.messenger.AlkuGramLang.alkuL("Не блокировать контакты", "Skip Contacts", "跳过联系人", "تخطي جهات الاتصال"), org.telegram.messenger.AlkuGramLang.alkuL("Люди из ваших контактов остаются незаблокированными", "People in your contacts stay unblocked", "你通讯录中的联系人保持未屏蔽状态", "يبقى الأشخاص في جهات اتصالك غير محظورين"), AlkuGramConfig.massBlockSkipContacts));
                items.add(toggle(BUTTON_MASS_BLOCK_ADMINS, org.telegram.messenger.AlkuGramLang.alkuL("Не блокировать админов", "Skip Admins", "跳过管理员", "تخطي المشرفين"), org.telegram.messenger.AlkuGramLang.alkuL("Владелец и администраторы чата остаются незаблокированными", "The chat’s owner and admins stay unblocked", "聊天的所有者和管理员保持未屏蔽状态", "يبقى مالك المحادثة والمسؤولون غير محظورين"), AlkuGramConfig.massBlockSkipAdmins));
                items.add(toggle(BUTTON_MASS_BLOCK_BOTS, org.telegram.messenger.AlkuGramLang.alkuL("Не блокировать ботов", "Skip Bots", "跳过机器人", "تخطي البوتات"), org.telegram.messenger.AlkuGramLang.alkuL("Боты в чате остаются незаблокированными", "Bots in the chat stay unblocked", "聊天中的机器人保持未封禁", "تبقى البوتات في الدردشة غير محظورة"), AlkuGramConfig.massBlockSkipBots));
                items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Профиль группы или канала ▸ ⋮ ▸ «Заблокировать всех участников» добавляет участников в ваш личный чёрный список (не в бан группы). «Разблокировать всех участников» возвращает их обратно с теми же исключениями.", "Group or channel profile ▸ ⋮ ▸ “Block All Members” adds the members to your personal block list (not the group’s ban list). “Unblock All Members” reverses it with the same exceptions.", "群组或频道资料 ▸ ⋮ ▸「屏蔽所有成员」会把成员加入你的个人黑名单（不是群组封禁）。「取消屏蔽所有成员」会按同样的例外把他们加回来。", "ملف المجموعة أو القناة ▸ ⋮ ▸ «حظر كل الأعضاء» يضيف الأعضاء إلى قائمة حظرك الشخصية (وليس حظر المجموعة). «إلغاء حظر كل الأعضاء» يعيدهم بالاستثناءات نفسها.")));
                break;
        }
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case BUTTON_SPY:
                toggleCell(view, AlkuGramConfig.KEY_SPY_MODE);
                break;
            case BUTTON_GHOST:
                toggleCell(view, AlkuGramConfig.KEY_GHOST_MODE);
                break;
            case BUTTON_SHARE_REG_DATES:
                toggleCell(view, AlkuGramConfig.KEY_SHARE_REG_DATES);
                break;
            case BUTTON_TG_ASR:
                toggleCell(view, AlkuGramConfig.KEY_TG_ASR);
                break;
            case BUTTON_LIVE_DICTATION:
                toggleCell(view, AlkuGramConfig.KEY_LIVE_DICTATION);
                break;
            case BUTTON_ASK_GHOST_STORIES:
                if (!AlkuGramConfig.ghostMode) {
                    toggleCell(view, AlkuGramConfig.KEY_ASK_GHOST_STORIES);
                }
                break;
            case BUTTON_RESET_HINTS:
                AlkuGramHints.resetAll();
                org.telegram.ui.Components.BulletinFactory.of(this).createSimpleBulletin(R.raw.info, org.telegram.messenger.AlkuGramLang.alkuL("Подсказки снова появятся на экранах, где есть скрытые возможности", "Tips will show again on screens with hidden features", "带有隐藏功能的屏幕会再次显示提示", "ستظهر النصائح مجددًا على الشاشات التي تحتوي ميزات مخفية")).show();
                break;
            case BUTTON_SHOW_PRESENCE:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_ALKUGRAM_PRESENCE);
                break;
            case BUTTON_ALWAYS_ONLINE:
                if (!AlkuGramConfig.ghostMode) {
                    toggleCell(view, AlkuGramConfig.KEY_ALWAYS_ONLINE);
                }
                break;
            case BUTTON_SECONDS_IN_TIME:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_SECONDS_IN_TIME);
                break;
            case BUTTON_OFFLINE_IN_BACKGROUND:
                toggleCell(view, AlkuGramConfig.KEY_OFFLINE_IN_BACKGROUND);
                break;
            case BUTTON_HIDE_NEWS_ADS:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_NEWS_ADS);
                break;
            case BUTTON_HIDE_ALL_CHATS_FOLDER:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_ALL_CHATS_FOLDER);
                break;
            case BUTTON_PROFILE_ID_ROW:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_PROFILE_ID_ROW);
                break;
            case BUTTON_HIDE_GROUP_AVATARS:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_GROUP_AVATARS);
                break;
            case BUTTON_HIDE_STORIES:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_STORIES);
                break;
            case BUTTON_CHAT_AVATAR_STORIES:
                toggleCell(view, AlkuGramConfig.KEY_CHAT_AVATAR_STORIES);
                break;
            case BUTTON_CHAT_AVATAR_STORIES_OPEN:
                toggleCell(view, AlkuGramConfig.KEY_CHAT_AVATAR_STORIES_OPEN);
                break;
            case BUTTON_VOICE_AS_TEXT:
                toggleCell(view, AlkuGramConfig.KEY_VOICE_AS_TEXT);
                break;
            case BUTTON_LONG_ROUND_VIDEOS:
                toggleCell(view, AlkuGramConfig.KEY_LONG_ROUND_VIDEOS);
                break;
            case BUTTON_SHOW_DELETED_MARK:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_DELETED_MARK);
                break;
            case BUTTON_DIM_DELETED:
                toggleCell(view, AlkuGramConfig.KEY_DIM_DELETED_MESSAGES);
                break;
            case BUTTON_SHOW_EDITED_MARK:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_EDITED_MARK);
                break;
            case BUTTON_SHOW_EDIT_HISTORY:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_EDIT_HISTORY);
                break;
            case BUTTON_SMART_EDIT_HISTORY:
                toggleCell(view, AlkuGramConfig.KEY_SMART_EDIT_HISTORY);
                break;
            case BUTTON_MASS_BLOCK_CONTACTS:
                toggleCell(view, AlkuGramConfig.KEY_MASS_BLOCK_SKIP_CONTACTS);
                break;
            case BUTTON_MASS_BLOCK_ADMINS:
                toggleCell(view, AlkuGramConfig.KEY_MASS_BLOCK_SKIP_ADMINS);
                break;
            case BUTTON_MASS_BLOCK_BOTS:
                toggleCell(view, AlkuGramConfig.KEY_MASS_BLOCK_SKIP_BOTS);
                break;
            case BUTTON_UNREAD_BUTTON:
                showUnreadButtonPicker();
                break;
            case BUTTON_ONE_TIME_MEDIA:
                confirmClearOneTimeMedia();
                break;
            case BUTTON_EXPLORER:
                showExplorerPicker();
                break;
            case BUTTON_EQUALIZER:
                presentFragment(new AlkuGramEqualizerActivity());
                break;
            case BUTTON_TRANSFER_SPEED:
                showTransferSpeedPicker();
                break;
            case BUTTON_DEVICE_NAME:
                showDeviceNameEditor();
                break;
            case BUTTON_HIDDEN_MESSAGES: {
                boolean value = !org.telegram.messenger.AlkuGramHidden.isEnabled();
                org.telegram.messenger.AlkuGramHidden.setEnabled(value);
                if (value) {
                    org.telegram.messenger.AlkuGramHidden.registerIfNeeded(currentAccount, true, null);
                } else {
                    // Off removes this device's key from the directory: nobody can send it hidden messages any more.
                    org.telegram.messenger.AlkuGramHidden.unregisterAll();
                }
                if (adapter != null) adapter.update(true);
                break;
            }
            case BUTTON_HIDDEN_REVEAL_ON_HOLD: {
                boolean value = !org.telegram.messenger.AlkuGramHidden.revealOnHold();
                org.telegram.messenger.AlkuGramHidden.setRevealOnHold(value);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(value);
                }
                break;
            }
            case BUTTON_HIDDEN_COVERS:
                presentFragment(new AlkuGramHiddenCoversActivity());
                break;
            case BUTTON_TONCENTER_KEY:
                org.telegram.ui.AlkuGram.AlkuGramToncenterKeyUi.showMenu(this, () -> {
                    if (adapter != null) {
                        adapter.update(true);
                    }
                });
                break;
            case BUTTON_WIDGET_RENDERER:
                showWidgetRendererPicker();
                break;
            case BUTTON_NUMBER_OWNER_WALLET:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_NUMBER_OWNER_WALLET);
                break;
            case BUTTON_HIDDEN_CHATS:
                AlkuGramHiddenChatsActivity.open(this);
                break;
            case BUTTON_LOCK_INTERVAL:
                showLockIntervalPicker();
                break;
            case BUTTON_UPDATE:
                org.telegram.messenger.AlkuGramUpdateChecker.openDownload(getParentActivity());
                break;
            case BUTTON_TRACK_BOT_MESSAGES:
                toggleCell(view, AlkuGramConfig.KEY_TRACK_BOT_MESSAGES);
                break;
            case BUTTON_UNREAD_ON_AVATARS:
                toggleCell(view, AlkuGramConfig.KEY_UNREAD_COUNT_ON_AVATARS);
                break;
            case BUTTON_DISABLE_BOT_WIDGETS:
                toggleCell(view, AlkuGramConfig.KEY_DISABLE_BOT_WIDGETS);
                break;
            case BUTTON_HIDE_ADS:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_ADS);
                break;
            case BUTTON_BUTTON_MENU:
                toggleCell(view, AlkuGramConfig.KEY_BUTTON_CONTEXT_MENU);
                break;
            case BUTTON_HIDE_WALLET:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_WALLET);
                break;
            case BUTTON_WALLET_GRAM_COINS:
                toggleCell(view, AlkuGramConfig.KEY_WALLET_GRAM_COINS);
                break;
            case BUTTON_NEWS_HIDE_ARCHIVED:
                toggleCell(view, AlkuGramConfig.KEY_NEWS_HIDE_ARCHIVED);
                break;
            case BUTTON_MESSAGE_IDS:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_MESSAGE_IDS);
                break;
            case BUTTON_VIEWS_GAIN:
                toggleCell(view, AlkuGramConfig.KEY_SHOW_VIEWS_GAIN);
                break;
            case BUTTON_HIDE_EXPIRED_SUBS:
                toggleCell(view, AlkuGramConfig.KEY_HIDE_EXPIRED_SUBSCRIPTIONS);
                break;
            case BUTTON_CAMERA:
                presentFragment(new AlkuGramCameraActivity());
                break;
            case BUTTON_SAVE_PROTECTED:
                toggleCell(view, AlkuGramConfig.KEY_SAVE_PROTECTED);
                break;
            case BUTTON_GIFT_MARKET:
                toggleCell(view, org.telegram.messenger.AlkuGramGiftMarket.KEY_ENABLED);
                break;
            case BUTTON_GLASS:
                presentFragment(new AlkuGramGlassActivity());
                break;
            case BUTTON_FRAME_RATE:
                showFrameRatePicker();
                break;
            case BUTTON_FONT:
                presentFragment(new AlkuGramFontsActivity());
                break;
            case BUTTON_TAB_BAR:
                presentFragment(new AlkuGramTabBarActivity());
                break;
            case BUTTON_RESTORE:
                AlkuGramSettingsActivity.showRestoreConversations(this);
                break;
            case BUTTON_IOS_HEADER:
                if (AlkuGramConfig.iosDesign) {
                    toggleCell(view, AlkuGramConfig.KEY_IOS_HEADER);
                }
                break;
            case BUTTON_IOS_DESIGN: {
                toggleCell(view, AlkuGramConfig.KEY_IOS_DESIGN);
                AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
                builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Дизайн iOS", "iOS Design", "iOS 设计", "تصميم iOS"));
                builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Новый вид применится после перезапуска AlkuGram.", "The new look applies after AlkuGram restarts.", "新外观会在重新启动 AlkuGram 后生效。", "يُطبَّق المظهر الجديد بعد إعادة تشغيل AlkuGram."));
                builder.setPositiveButton(org.telegram.messenger.AlkuGramLang.alkuL("Перезапустить", "Restart", "重新启动", "إعادة التشغيل"), (dialog, which) -> restartApp());
                builder.setNegativeButton(org.telegram.messenger.AlkuGramLang.alkuL("Позже", "Later", "稍后", "لاحقاً"), null);
                showDialog(builder.create());
                break;
            }
            case BUTTON_PLUGINS:
                presentFragment(new AlkuGramPluginsActivity());
                break;
            case BUTTON_CONTACTS_TAB:
            case BUTTON_CALLS_TAB: {
                final String key = item.id == BUTTON_CONTACTS_TAB ? org.telegram.ui.MainTabsActivity.KEY_HIDE_CONTACTS_TAB : org.telegram.ui.MainTabsActivity.KEY_HIDE_CALLS_TAB;
                final boolean hidden = AlkuGramConfig.toggle(key);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(!hidden);
                }
                for (int a = 0; a < org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    org.telegram.messenger.NotificationCenter.getInstance(a).postNotificationName(org.telegram.messenger.NotificationCenter.callTabsVisibleToggled);
                }
                break;
            }
            case BUTTON_BACKGROUND:
                presentFragment(new AlkuGramBackgroundActivity());
                break;
            case BUTTON_LARP:
                presentFragment(new AlkuGramLarpActivity());
                break;
            case BUTTON_TRIPLE_TAP:
                presentFragment(new AlkuGramTripleTapActivity());
                break;
            case BUTTON_MENTION_BOTS_LIMIT:
                showMentionLimitPicker();
                break;
            case BUTTON_UNREAD_DELETE:
                showUnreadDeletePicker();
                break;
            case BUTTON_LONG_MESSAGES:
                showLongMessagesPicker();
                break;
            case BUTTON_ADMIN:
                presentFragment(new AlkuGramStatsActivity());
                break;
            case BUTTON_CHANNEL:
                getMessagesController().openByUserName("Alkugram", this, 1);
                break;
            case BUTTON_WELCOME:
                AlkuGramWelcomeSheet.show(this, true);
                break;
        }
    }

    private static String tripleTapText() {
        StringBuilder text = new StringBuilder();
        for (String reaction : AlkuGramConfig.tripleTapReactions) {
            text.append(reaction.startsWith("b:") ? reaction.substring(2) : "★");
        }
        return text.length() == 0 ? "—" : text.toString();
    }

    private static final int[] MENTION_LIMITS = { 0, 1, 2, 3, 5, 10 };

    private static String mentionLimitText(int value) {
        return value == 0 ? org.telegram.messenger.AlkuGramLang.alkuL("Не показывать", "Don’t Show", "不显示", "لا تعرض") : Integer.toString(value);
    }

    private static String unreadDeleteText(int seconds) {
        switch (seconds) {
            case 0: return org.telegram.messenger.AlkuGramLang.alkuL("Выкл", "Off", "关", "إيقاف");
            case 30: return org.telegram.messenger.AlkuGramLang.alkuL("30 с", "30 s", "30 秒", "30 ث");
            case 60: return org.telegram.messenger.AlkuGramLang.alkuL("1 мин", "1 min", "1 分钟", "1 د");
            case 300: return org.telegram.messenger.AlkuGramLang.alkuL("5 мин", "5 min", "5 分钟", "5 د");
            case 900: return org.telegram.messenger.AlkuGramLang.alkuL("15 мин", "15 min", "15 分钟", "15 د");
            case 3600: return org.telegram.messenger.AlkuGramLang.alkuL("1 ч", "1 h", "1 小时", "1 س");
            case 21600: return org.telegram.messenger.AlkuGramLang.alkuL("6 ч", "6 h", "6 小时", "6 س");
            case 86400: return org.telegram.messenger.AlkuGramLang.alkuL("24 ч", "24 h", "24 小时", "24 س");
            default: return seconds + org.telegram.messenger.AlkuGramLang.alkuL(" с", " s", " 秒", " ث");
        }
    }

    private void showUnreadDeletePicker() {
        final CharSequence[] titles = new CharSequence[UNREAD_DELETE_SECONDS.length];
        for (int i = 0; i < UNREAD_DELETE_SECONDS.length; i++) {
            titles[i] = unreadDeleteText(UNREAD_DELETE_SECONDS[i]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Удалять непрочитанные", "Delete Unread Messages", "删除未读消息", "حذف الرسائل غير المقروءة"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Если собеседник не прочитал ваше сообщение за выбранное время, оно удалится у обоих. Только личные чаты с людьми. Работает, пока AlkuGram запущен, в том числе в фоне; просроченные сообщения удалятся при следующем открытии.", "If the other person does not read your message within the chosen time, it is deleted for both of you. Private chats with people only. Works while AlkuGram is running, including in the background; overdue messages are deleted the next time it is opened.", "如果对方在所选时间内没有读你的消息，它会从双方删除。只对和人的私聊有效。AlkuGram 运行时有效，包括后台；过期的消息会在下次打开时删除。", "إذا لم يقرأ الطرف الآخر رسالتك خلال الوقت المختار، تُحذف لدى الطرفين. الدردشات الخاصة مع الأشخاص فقط. يعمل ما دام AlkuGram يعمل، بما فيه الخلفية؛ الرسائل المتأخرة تُحذف عند الفتح التالي."));
        builder.setItems(titles, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_UNREAD_AUTO_DELETE, UNREAD_DELETE_SECONDS[which]));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private static String frameRateTitle() {
        return org.telegram.messenger.AlkuGramLang.alkuL("Частота кадров", "Frame Rate", "帧率", "معدل الإطارات");
    }

    private static String frameRateText(int rate) {
        if (rate == 0) {
            return org.telegram.messenger.AlkuGramLang.alkuL("Авто", "Auto", "自动", "تلقائي");
        }
        if (rate < 0) {
            return org.telegram.messenger.AlkuGramLang.alkuL("Максимальная", "Highest", "最高", "الأعلى");
        }
        return rate + " " + org.telegram.messenger.AlkuGramLang.alkuL("Гц", "Hz", "Hz", "هرتز");
    }

    private void showFrameRatePicker() {
        if (getParentActivity() == null) {
            return;
        }
        final android.view.Window window = getParentActivity().getWindow();
        final ArrayList<Integer> rates = new ArrayList<>();
        rates.add(0);
        rates.add(-1);
        rates.addAll(org.telegram.messenger.AndroidUtilities.screenRefreshRates(window).descendingSet());
        final CharSequence[] titles = new CharSequence[rates.size()];
        for (int i = 0; i < titles.length; i++) {
            titles[i] = frameRateText(rates.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(frameRateTitle());
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("«Авто» — частоту выбирает система, телефон меньше греется. «Максимальная» держит самую высокую частоту экрана всё время и быстрее расходует заряд.", "Auto lets the system choose, so the phone stays cooler. Highest keeps the screen's top rate all the time and uses more battery.", "「自动」由系统选择，手机发热更少。「最高」会一直保持屏幕最高刷新率，耗电更快。", "«تلقائي» يترك الاختيار للنظام فتقل حرارة الهاتف. «الأعلى» يُبقي أعلى معدل للشاشة طوال الوقت ويستهلك البطارية أكثر."));
        builder.setItems(titles, (dialog, which) -> {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_FRAME_RATE, rates.get(which));
            org.telegram.messenger.AndroidUtilities.setPreferredMaxRefreshRate(window);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private static String longMessagesText(int mode) {
        switch (mode) {
            case 1: return org.telegram.messenger.AlkuGramLang.alkuL("Файлом .txt", "As .txt file", "作为 .txt 文件", "كملف .txt");
            case 2: return org.telegram.messenger.AlkuGramLang.alkuL("Разбивать", "Split", "拆分", "تقسيم");
            default: return org.telegram.messenger.AlkuGramLang.alkuL("Спрашивать", "Ask", "询问", "اسأل");
        }
    }

    private void showLongMessagesPicker() {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Длинные сообщения", "Long Messages", "长消息", "الرسائل الطويلة"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Что делать, если текст сообщения длиннее 4096 символов — лимита Telegram.", "What to do when a message is longer than 4096 characters — the Telegram limit.", "消息文字超过 Telegram 的 4096 字符限制时怎么处理。", "ماذا يحدث عندما تكون الرسالة أطول من 4096 حرفًا — حد Telegram."));
        builder.setItems(new CharSequence[] {
            org.telegram.messenger.AlkuGramLang.alkuL("Спрашивать", "Ask", "询问", "اسأل"),
            org.telegram.messenger.AlkuGramLang.alkuL("Всегда отправлять файлом .txt", "Always send as .txt file", "始终作为 .txt 文件发送", "الإرسال دائمًا كملف .txt"),
            org.telegram.messenger.AlkuGramLang.alkuL("Разбивать на сообщения, как в Telegram", "Split into messages, as in Telegram", "像 Telegram 一样拆成多条消息", "التقسيم إلى رسائل كما في Telegram"),
        }, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_LONG_MESSAGES, which));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private static String unreadButtonText(int mode) {
        switch (mode) {
            case 1: return org.telegram.messenger.AlkuGramLang.alkuL("Только в личных", "Private Chats Only", "仅私聊", "الدردشات الخاصة فقط");
            case 2: return org.telegram.messenger.AlkuGramLang.alkuL("Только в группах и каналах", "Groups and Channels Only", "仅群组和频道", "المجموعات والقنوات فقط");
            case 3: return org.telegram.messenger.AlkuGramLang.alkuL("Нигде", "Nowhere", "不显示", "لا مكان");
            default: return org.telegram.messenger.AlkuGramLang.alkuL("Везде", "Everywhere", "所有聊天", "كل الدردشات");
        }
    }

    private void showLockIntervalPicker() {
        final int[] values = org.telegram.messenger.AlkuGramChatRules.LOCK_INTERVALS;
        final CharSequence[] titles = new CharSequence[values.length];
        for (int i = 0; i < values.length; i++) {
            titles[i] = org.telegram.messenger.AlkuGramChatRules.lockIntervalTitle(values[i]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Повторный отпечаток для чатов", "Ask Fingerprint Again", "再次要求指纹", "طلب البصمة مجددًا"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Сколько защищённый чат или папка остаются открытыми после отпечатка. «До сворачивания» — пока вы не выйдете из AlkuGram.", "How long a locked chat or folder stays open after the fingerprint. “Until App Closes” — until you leave AlkuGram.", "指纹之后，锁定的聊天或文件夹保持打开多久。「直到退出」— 直到你离开 AlkuGram。", "كم تبقى الدردشة أو المجلد المقفول مفتوحًا بعد البصمة. «حتى إغلاق التطبيق» — حتى تغادر AlkuGram."));
        builder.setItems(titles, (dialog, which) -> org.telegram.messenger.AlkuGramChatRules.setLockInterval(values[which]));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void countOneTimeMedia() {
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            long size = 0;
            for (java.io.File file : org.telegram.messenger.AlkuGramMessageStore.keptOneTimeFiles()) {
                size += file.length();
            }
            final long total = size;
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                oneTimeMediaSize = total;
                if (adapter != null) adapter.update(true);
            });
        });
    }

    private void confirmClearOneTimeMedia() {
        if (oneTimeMediaSize <= 0) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Одноразовые медиа", "One-Time Media", "一次性媒体", "وسائط لمرة واحدة"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Сохранённые фото и видео «на один просмотр» и с таймером. Обычная очистка кэша их не трогает: удалённые заново не скачать.", "Kept view-once and timed photos and videos. Regular cache clearing leaves them: once removed, they can't be downloaded again.", "保存的「看一次」和带计时的照片与视频。普通清理缓存不会动它们：删掉就不能再下载。", "صور وفيديوهات محفوظة «للمشاهدة مرة» وبمؤقت. التنظيف العادي لذاكرة التخزين لا يمسها: بعد الحذف لا يمكن تنزيلها مجددًا."));
        builder.setPositiveButton(org.telegram.messenger.AlkuGramLang.alkuL("Очистить", "Clear", "清除", "مسح"), (d, w) -> org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            for (java.io.File file : org.telegram.messenger.AlkuGramMessageStore.keptOneTimeFiles()) {
                file.delete();
            }
            countOneTimeMedia();
        }));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
    }

    private static String explorerText(int value) {
        return org.telegram.messenger.AlkuGramExplorer.TITLES[Math.max(0, Math.min(2, value))];
    }

    /** iOS alkuGramTransferSpeeds: title, hint. */
    private static final String[][] TRANSFER_SPEEDS = {
        {"Обычная", "Normal", "普通", "عادية", "Как в Telegram: по одному файлу", "As in Telegram: one file at a time", "和 Telegram 一样：一次一个文件", "كما في Telegram: ملف واحد في كل مرة"},
        {"Быстрая", "Fast", "快速", "سريعة", "3 файла сразу, больше частей", "3 files at once, more parts", "一次 3 个文件，更多分片", "3 ملفات دفعة واحدة، أجزاء أكثر"},
        {"Максимальная", "Maximum", "最快", "القصوى", "5 файлов сразу; при ограничении сервера снизится сама", "5 files at once; drops by itself if the server limits it", "一次 5 个文件；服务器限速时会自动降档", "5 ملفات دفعة واحدة؛ تنخفض تلقائيًا إذا قيّدها الخادم"},
    };

    private static String transferSpeedText(int value) {
        final String[] item = TRANSFER_SPEEDS[Math.max(0, Math.min(2, value))];
        return org.telegram.messenger.AlkuGramLang.alkuL(item[0], item[1], item[2], item[3]);
    }

    private void showExplorerPicker() {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Обозреватель блокчейна", "Blockchain Explorer", "区块链浏览器", "مستكشف البلوكشين"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Где открывать адреса кошельков и транзакции.", "Where to open wallet addresses and transactions.", "钱包地址与交易在何处打开。", "أين تُفتح عناوين المحفظة والمعاملات."));
        builder.setItems(org.telegram.messenger.AlkuGramExplorer.TITLES, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_EXPLORER, which));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showDeviceNameEditor() {
        final org.telegram.ui.Components.EditTextBoldCursor field = new org.telegram.ui.Components.EditTextBoldCursor(getContext());
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(getThemedColor(org.telegram.ui.ActionBar.Theme.key_dialogTextBlack));
        field.setHintTextColor(getThemedColor(org.telegram.ui.ActionBar.Theme.key_dialogTextHint));
        field.setLineColors(getThemedColor(org.telegram.ui.ActionBar.Theme.key_dialogInputField), getThemedColor(org.telegram.ui.ActionBar.Theme.key_dialogInputFieldActivated), getThemedColor(org.telegram.ui.ActionBar.Theme.key_text_RedBold));
        field.setSingleLine(true);
        field.setHint(AlkuGramConfig.realDeviceModel());
        field.setText(AlkuGramConfig.getPreferences().getString(AlkuGramConfig.KEY_DEVICE_NAME, ""));
        field.setSelection(field.length());
        field.setPadding(0, 0, 0, dp(6));
        android.widget.FrameLayout box = new android.widget.FrameLayout(getContext());
        box.addView(field, org.telegram.ui.Components.LayoutHelper.createFrame(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, 36, android.view.Gravity.TOP, 24, 6, 24, 0));
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Имя устройства", "Device Name", "设备名称", "اسم الجهاز"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Так это устройство видно в списке сеансов Telegram. Пусто — настоящая модель. Применится после перезапуска приложения.", "How this device appears in Telegram’s sessions list. Empty uses the real model. Applies after the app restarts.", "这台设备在 Telegram 会话列表里显示的名字。留空则使用真实型号。重启应用后生效。", "هكذا يظهر هذا الجهاز في قائمة جلسات Telegram. الفارغ يستخدم الطراز الحقيقي. يُطبَّق بعد إعادة تشغيل التطبيق."));
        builder.setView(box);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (d, w) -> {
            AlkuGramConfig.setDeviceName(field.getText().toString());
            if (adapter != null) {
                adapter.update(true);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showTransferSpeedPicker() {
        final CharSequence[] titles = new CharSequence[TRANSFER_SPEEDS.length];
        for (int i = 0; i < titles.length; i++) {
            titles[i] = org.telegram.messenger.AlkuGramLang.alkuL(TRANSFER_SPEEDS[i][0], TRANSFER_SPEEDS[i][1], TRANSFER_SPEEDS[i][2], TRANSFER_SPEEDS[i][3]) + " — " + org.telegram.messenger.AlkuGramLang.alkuL(TRANSFER_SPEEDS[i][4], TRANSFER_SPEEDS[i][5], TRANSFER_SPEEDS[i][6], TRANSFER_SPEEDS[i][7]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Скорость загрузки", "Transfer Speed", "传输速度", "سرعة النقل"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Если сервер Telegram начнёт ограничивать загрузку, скорость автоматически снизится на ступень.", "If Telegram’s server starts limiting transfers, the speed drops one step automatically.", "若 Telegram 服务器开始限制传输，速度会自动降低一级。", "إن بدأ خادم Telegram بتقييد النقل، تنخفض السرعة تلقائيًا بدرجة واحدة."));
        builder.setItems(titles, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_TRANSFER_SPEED, which));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    /** Title, hint (ru, en). */
    private static final String[][] WIDGET_RENDERERS = {
        {"Как в Telegram", "As in Telegram", "与 Telegram 相同", "كما في Telegram", "официальная песочница: лимиты, TelegramWidget API", "the official sandbox: limits, TelegramWidget API", "官方沙盒：有限制，TelegramWidget API", "بيئة الحماية الرسمية: حدود، TelegramWidget API"},
        {"AlkuGram", "AlkuGram", "AlkuGram", "AlkuGram", "обычный WebView без лимитов", "a plain WebView with no limits", "普通 WebView，没有限制", "WebView عادي بلا حدود"},
    };

    private static String widgetRendererText(int value) {
        final String[] item = WIDGET_RENDERERS[Math.max(0, Math.min(1, value))];
        return org.telegram.messenger.AlkuGramLang.alkuL(item[0], item[1], item[2], item[3]);
    }

    private void showWidgetRendererPicker() {
        final CharSequence[] titles = new CharSequence[WIDGET_RENDERERS.length];
        for (int i = 0; i < titles.length; i++) {
            titles[i] = org.telegram.messenger.AlkuGramLang.alkuL(WIDGET_RENDERERS[i][0], WIDGET_RENDERERS[i][1], WIDGET_RENDERERS[i][2], WIDGET_RENDERERS[i][3]) + " — " + org.telegram.messenger.AlkuGramLang.alkuL(WIDGET_RENDERERS[i][4], WIDGET_RENDERERS[i][5], WIDGET_RENDERERS[i][6], WIDGET_RENDERERS[i][7]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("HTML-виджеты", "HTML Widgets", "HTML 小组件", "ودجات HTML"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Как показывать интерактивные HTML-виджеты в сообщениях. «Как в Telegram» работает на Android 8 и новее.", "How to show interactive HTML widgets in messages. “As in Telegram” needs Android 8 or newer.", "如何在消息里显示交互式 HTML 小组件。「与 Telegram 相同」需要 Android 8 或更新版本。", "كيف تُعرض ودجات HTML التفاعلية في الرسائل. «كما في Telegram» يحتاج Android 8 أو أحدث."));
        builder.setItems(titles, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_WIDGET_RENDERER, which));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showUnreadButtonPicker() {
        CharSequence[] titles = new CharSequence[4];
        for (int i = 0; i < titles.length; i++) {
            titles[i] = unreadButtonText(i);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Кнопка «к непрочитанным»", "“Back to Unread” Button", "「返回未读」按钮", "زر «العودة إلى غير المقروء»"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Где показывать стрелку вверх, которая возвращает к первому непрочитанному сообщению.", "Where to show the up arrow that jumps back to the first unread message.", "显示返回首条未读消息的向上箭头的位置。", "أين تُعرض السهم لأعلى الذي يعود إلى أول رسالة غير مقروءة."));
        builder.setItems(titles, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_UNREAD_BUTTON_MODE, which));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showMentionLimitPicker() {
        CharSequence[] titles = new CharSequence[MENTION_LIMITS.length];
        for (int i = 0; i < MENTION_LIMITS.length; i++) {
            titles[i] = mentionLimitText(MENTION_LIMITS[i]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Инлайн-боты при вводе @", "Inline Bots When Typing @", "输入 @ 时显示内联机器人", "بوتات مضمّنة عند كتابة @"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Сколько недавних инлайн-ботов показывать, когда в поле ввода только «@». Если начать набирать имя, подходящие боты найдутся все.", "How many recent inline bots to show when the input field contains only “@”. Once you start typing a name, all matching bots are found.", "输入框仅含「@」时显示多少最近用过的内联机器人。开始输入名称后会找到所有匹配的机器人。", "كم بوتًا مضمنًا حديثًا عند احتواء حقل الإدخال على «@» فقط. عند كتابة الاسم تُعثر على كل البوتات المطابقة."));
        builder.setItems(titles, (dialog, which) -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_MENTION_INLINE_BOTS_LIMIT, MENTION_LIMITS[which]));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void restartApp() {
        restartApp(getParentActivity());
    }

    static void restartApp(android.content.Context context) {
        if (context == null) {
            return;
        }
        android.content.Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch == null) {
            return;
        }
        AlkuGramConfig.flush();
        context.startActivity(android.content.Intent.makeRestartActivityTask(launch.getComponent()));
        Runtime.getRuntime().exit(0);
    }

    private void toggleCell(View view, String key) {
        boolean value = AlkuGramConfig.toggle(key);
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        }
    }
}
