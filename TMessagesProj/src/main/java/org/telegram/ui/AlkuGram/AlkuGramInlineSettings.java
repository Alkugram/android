/*
 * AlkuGram for Android — the AlkuGram menu settings, also placed into Telegram's own settings screens (Privacy and
 * Security, Chat Settings, Data and Storage, Quick Reaction). The same keys, titles and subtitles as the AlkuGram menu,
 * so a switch changed in one place is changed everywhere.
 *
 * A screen reserves rows with {@link #allocate(int)} and forwards view types, binding, enabled state and clicks.
 */

package org.telegram.ui.AlkuGram;

import android.view.View;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;

public class AlkuGramInlineSettings {

    public interface FragmentFactory {
        BaseFragment create();
    }

    public static final class Entry {
        final String key;
        final String title;
        final String subtitle;
        final FragmentFactory open;

        Entry(String key, String title, String subtitle) {
            this.key = key;
            this.title = title;
            this.subtitle = subtitle;
            this.open = null;
        }

        Entry(String title, FragmentFactory open) {
            this.key = null;
            this.title = title;
            this.subtitle = null;
            this.open = open;
        }

        boolean isToggle() {
            return key != null;
        }
    }

    public static final Entry[] PRIVACY = {
        new Entry(AlkuGramConfig.KEY_SPY_MODE, org.telegram.messenger.AlkuGramLang.alkuL("Spy-режим", "Spy Mode", "Spy 模式", "وضع Spy"), org.telegram.messenger.AlkuGramLang.alkuL("Открывать чаты, не отмечая сообщения прочитанными", "Open chats without marking messages read", "打开聊天但不标记消息为已读", "فتح الدردشات دون تعليم الرسائل كمقروءة")),
        new Entry(AlkuGramConfig.KEY_SAVE_PROTECTED, org.telegram.messenger.AlkuGramLang.alkuL("Сохранять в защищённых чатах", "Save in protected chats", "在受保护的聊天中保存", "الحفظ في الدردشات المحمية"), org.telegram.messenger.AlkuGramLang.alkuL("Скриншоты, скачивание и копирование в группах, каналах и ботах, где это запрещено", "Screenshots, downloads and copying in groups, channels and bots where that is forbidden", "在禁止截图、下载和复制的群组、频道和机器人中仍可进行", "لقطات الشاشة والتنزيل والنسخ في المجموعات والقنوات والبوتات التي تمنع ذلك")),
        new Entry(AlkuGramConfig.KEY_GHOST_MODE, org.telegram.messenger.AlkuGramLang.alkuL("Режим невидимки", "Ghost Mode", "隐身模式", "وضع التخفي"), org.telegram.messenger.AlkuGramLang.alkuL("Не показывать «в сети» — видно «был(а) … назад»", "Don’t show “online” — others see “last seen … ago”", "不显示「在线」— 他人看到「上次在线 … 前」", "عدم إظهار «متصل» — يرى الآخرون «آخر ظهور … مضت»")),
        new Entry(AlkuGramConfig.KEY_ALWAYS_ONLINE, org.telegram.messenger.AlkuGramLang.alkuL("Всегда в сети", "Always Online", "始终在线", "دائماً متصل"), org.telegram.messenger.AlkuGramLang.alkuL("Оставаться «в сети», пока приложение работает, в том числе в фоне", "Stay “online” while the app is running, including in background", "应用在运行时保持「在线」，包括后台运行时", "ابق «متصلًا» أثناء تشغيل التطبيق، بما في ذلك في الخلفية")),
        new Entry(AlkuGramConfig.KEY_OFFLINE_IN_BACKGROUND, org.telegram.messenger.AlkuGramLang.alkuL("Не в сети после сворачивания", "Offline When Minimized", "最小化后离线", "غير متصل عند التصغير"), org.telegram.messenger.AlkuGramLang.alkuL("Свернули приложение — вы не в сети. Не действует при «Всегда в сети»", "Once the app is minimized you’re offline. Doesn’t apply with “Always Online”", "应用最小化后即离线。开启「始终在线」时不生效", "بعد تصغير التطبيق تصبح غير متصل. لا يسري مع «متصل دائمًا»")),
        new Entry("LARP", AlkuGramLarpActivity::new),
    };
    public static final String PRIVACY_INFO = org.telegram.messenger.AlkuGramLang.alkuL("Настройки AlkuGram хранятся только на этом устройстве. Отправка своего сообщения в чат по-прежнему отмечает его прочитанным на сервере.", "AlkuGram settings stay on this device only. Sending your own message in a chat still marks it read on the server.", "AlkuGram 的设置只保存在这台设备上。在聊天中发送自己的消息仍会在服务器上标为已读。", "إعدادات AlkuGram تبقى على هذا الجهاز فقط. إرسال رسالتك في دردشة ما زال يعلّمها كمقروءة على الخادم.");

    public static final Entry[] CHATS = {
        new Entry(org.telegram.messenger.AlkuGramLang.alkuL("Жидкое стекло", "Liquid Glass", "液态玻璃", "زجاج سائل"), AlkuGramGlassActivity::new),
        new Entry(AlkuGramConfig.KEY_SHOW_SECONDS_IN_TIME, org.telegram.messenger.AlkuGramLang.alkuL("Секунды во времени", "Seconds in Time", "时间中的秒数", "الثواني في الوقت"), org.telegram.messenger.AlkuGramLang.alkuL("Время сообщений с точностью до секунды", "Message time down to the second", "消息时间精确到秒", "وقت الرسالة بدقة الثانية")),
        new Entry(AlkuGramConfig.KEY_SHOW_MESSAGE_IDS, org.telegram.messenger.AlkuGramLang.alkuL("ID сообщений", "Message IDs", "消息 ID", "مُعرّفات الرسائل"), org.telegram.messenger.AlkuGramLang.alkuL("Номер сообщения рядом со временем: «#1234 · 21:08»", "The message number next to the time: “#1234 · 21:08”", "时间旁的消息编号：「#1234 · 21:08」", "رقم الرسالة بجانب الوقت: «#1234 · 21:08»")),
        new Entry(AlkuGramConfig.KEY_SHOW_VIEWS_GAIN, org.telegram.messenger.AlkuGramLang.alkuL("Просмотры за сегодня", "Views Today", "今日浏览", "المشاهدات اليوم"), org.telegram.messenger.AlkuGramLang.alkuL("В своих каналах — сколько пост набрал за сегодня, с 00:00", "In your channels — how many views the post got today, since 00:00", "在你的频道里显示帖子今天从 00:00 起的浏览量", "في قنواتك — كم مشاهدة جمعتها المشاركة اليوم منذ 00:00")),
        new Entry(AlkuGramConfig.KEY_HIDE_EXPIRED_SUBSCRIPTIONS, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть истёкшие подписки", "Hide Expired Subscriptions", "隐藏已过期的订阅", "إخفاء الاشتراكات المنتهية"), org.telegram.messenger.AlkuGramLang.alkuL("В «Моих звёздах» не показывать закончившиеся подписки", "In My Stars, hide subscriptions that have ended", "在「我的星星」中不显示已结束的订阅", "في «نجومي» لا تعرض الاشتراكات المنتهية")),
        new Entry(AlkuGramConfig.KEY_SHOW_DELETED_MARK, org.telegram.messenger.AlkuGramLang.alkuL("Значок 🗑 у удалённых", "🗑 Mark on Deleted", "🗑 标记已删除", "🗑 علامة على المحذوف"), org.telegram.messenger.AlkuGramLang.alkuL("Отмечать сообщения, которые собеседник удалил", "Mark messages the other person deleted", "标记对方已删除的消息", "وضع علامة على الرسائل التي حذفها الطرف الآخر")),
        new Entry(AlkuGramConfig.KEY_DIM_DELETED_MESSAGES, org.telegram.messenger.AlkuGramLang.alkuL("Полупрозрачные удалённые", "Dim Deleted Messages", "淡化已删除的消息", "تعتيم الرسائل المحذوفة"), org.telegram.messenger.AlkuGramLang.alkuL("Рисовать удалённые сообщения приглушённо", "Draw deleted messages dimmed", "以淡化样式绘制已删除的消息", "رسم الرسائل المحذوفة باهتة")),
        new Entry(AlkuGramConfig.KEY_SHOW_EDITED_MARK, org.telegram.messenger.AlkuGramLang.alkuL("Значок ✏️ у изменённых", "✏️ Mark on Edited", "✏️ 标记已编辑", "✏️ علامة على المعدّل"), org.telegram.messenger.AlkuGramLang.alkuL("Отмечать изменённые сообщения значком", "Mark edited messages with an icon", "用图标标记已编辑的消息", "وضع علامة على الرسائل المعدّلة بأيقونة")),
        new Entry(AlkuGramConfig.KEY_SHOW_EDIT_HISTORY, org.telegram.messenger.AlkuGramLang.alkuL("История правок", "Edit History", "编辑历史", "سجل التعديلات"), org.telegram.messenger.AlkuGramLang.alkuL("Показывать прежние версии текста зачёркнутыми", "Show previous versions of the text crossed out", "以删除线显示文本的先前版本", "إظهار الإصدارات السابقة من النص مشطوبة")),
        new Entry(AlkuGramConfig.KEY_TRACK_BOT_MESSAGES, org.telegram.messenger.AlkuGramLang.alkuL("Правки и удаления у ботов", "Bot Edits and Deletions", "机器人的编辑与删除", "تعديلات وحذف البوتات"), org.telegram.messenger.AlkuGramLang.alkuL("Сохранять историю правок и удалённые сообщения ботов. Выкл. — у ботов как в обычном Telegram", "Keep edit history and deleted messages of bots. Off — bots behave as in regular Telegram", "保留机器人的编辑历史与已删除消息。关闭 — 机器人行为与普通 Telegram 相同", "الاحتفاظ بسجل تعديلات ورسائل البوت المحذوفة. إيقاف — يتصرف البوت كـ Telegram العادي")),
        new Entry(AlkuGramConfig.KEY_HIDE_GROUP_AVATARS, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть аватарки в группах", "Hide Avatars in Groups", "在群组中隐藏头像", "إخفاء الصور الرمزية في المجموعات"), org.telegram.messenger.AlkuGramLang.alkuL("Не показывать аватарки отправителей рядом с сообщениями", "Don’t show sender avatars next to messages", "不在消息旁显示发送者头像", "عدم إظهار صور المرسل بجانب الرسائل")),
        new Entry(AlkuGramConfig.KEY_UNREAD_COUNT_ON_AVATARS, org.telegram.messenger.AlkuGramLang.alkuL("Непрочитанные на аватарках", "Unread on Avatars", "头像显示未读标记", "غير المقروء على الصور الرمزية"), org.telegram.messenger.AlkuGramLang.alkuL("Счётчик непрочитанных личных сообщений от участника под его аватаркой", "Count of unread private messages from a member under their avatar", "成员头像下显示来自该成员的未读私聊消息数", "عدد الرسائل الخاصة غير المقروءة من عضو تحت صورته")),
        new Entry(AlkuGramConfig.KEY_CHAT_AVATAR_STORIES, org.telegram.messenger.AlkuGramLang.alkuL("Истории на аватарках в чатах", "Stories on Avatars in Chats", "聊天头像上的动态", "القصص على الصور الرمزية في الدردشات"), org.telegram.messenger.AlkuGramLang.alkuL("Кольцо вокруг аватарки отправителя, у которого есть истории; просмотренные — серым", "A ring around the avatar of a sender who has stories; watched ones in grey", "有动态的发送者头像外显示圆环；已看过的为灰色", "حلقة حول صورة المرسل الذي لديه قصص؛ المشاهَدة باللون الرمادي")),
        new Entry(AlkuGramConfig.KEY_CHAT_AVATAR_STORIES_OPEN, org.telegram.messenger.AlkuGramLang.alkuL("Открывать истории по аватарке", "Open Stories from the Avatar", "点击头像打开动态", "فتح القصص من الصورة الرمزية"), org.telegram.messenger.AlkuGramLang.alkuL("Нажатие на аватарку с кольцом открывает истории. Профиль — по нажатию на имя или долгому нажатию на аватарку", "Tapping an avatar with a ring opens the stories. The profile opens from the name, or by holding the avatar", "点击带圆环的头像会打开动态。点名字或长按头像可打开资料页", "النقر على صورة رمزية بحلقة يفتح القصص. يُفتح الملف الشخصي من الاسم أو بالضغط المطوّل على الصورة")),
        new Entry(AlkuGramConfig.KEY_HIDE_STORIES, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть истории", "Hide Stories", "隐藏动态", "إخفاء القصص"), org.telegram.messenger.AlkuGramLang.alkuL("Убрать истории над списком чатов", "Remove stories above the chat list", "移除聊天列表上方的动态", "إزالة القصص فوق قائمة الدردشة")),
        new Entry(AlkuGramConfig.KEY_BUTTON_CONTEXT_MENU, org.telegram.messenger.AlkuGramLang.alkuL("Меню у кнопок ботов", "Bot Button Menu", "机器人按钮菜单", "قائمة أزرار البوت"), org.telegram.messenger.AlkuGramLang.alkuL("Зажатие кнопки под сообщением: меню со значением кнопки и копированием. Выкл. — прежний вид", "Holding a button under a message opens a menu with its value and copying. Off — the old behavior", "长按消息下方按钮：打开含按钮值与复制的菜单。关闭 — 恢复旧行为", "الضغط مطولًا على زر تحت الرسالة: قائمة بقيمته والنسخ. إيقاف — السلوك السابق")),
        new Entry(AlkuGramConfig.KEY_HIDE_ADS, org.telegram.messenger.AlkuGramLang.alkuL("Отключить рекламу", "Disable Ads", "关闭广告", "تعطيل الإعلانات"), org.telegram.messenger.AlkuGramLang.alkuL("Спонсорские сообщения в каналах, реклама в видео и в поиске — даже без Premium", "Sponsored messages in channels, ads in videos and in search — even without Premium", "频道中的赞助消息、视频和搜索中的广告——即使未开通 Premium", "رسائل مدعومة في القنوات وإعلانات في الفيديو والبحث — حتى بدون Premium")),
        new Entry(AlkuGramConfig.KEY_HIDE_WALLET, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть Wallet", "Hide Wallet", "隐藏 Wallet", "إخفاء Wallet"), org.telegram.messenger.AlkuGramLang.alkuL("Убрать пункт Wallet из списка настроек", "Remove Wallet from the settings list", "从设置列表中移除 Wallet", "إزالة Wallet من قائمة الإعدادات")),
    };
    public static final String CHATS_INFO = org.telegram.messenger.AlkuGramLang.alkuL("Изменения применяются к сообщениям при следующей отрисовке чата. Все настройки AlkuGram — в меню «глаз» над списком чатов.", "Changes apply to messages the next time the chat is drawn. All AlkuGram settings are in the eye menu above the chat list.", "更改会在下次绘制聊天时应用到消息。所有 AlkuGram 设置都在聊天列表上方的眼睛菜单里。", "تُطبَّق التغييرات على الرسائل عند رسم الدردشة في المرة التالية. كل إعدادات AlkuGram في قائمة العين فوق قائمة الدردشات.");

    public static final Entry[] DATA = {
        new Entry(org.telegram.messenger.AlkuGramLang.alkuL("Фоновая активность", "Background Activity", "后台活动", "النشاط في الخلفية"), AlkuGramBackgroundActivity::new),
    };
    public static final String DATA_INFO = org.telegram.messenger.AlkuGramLang.alkuL("Работа AlkuGram после сворачивания: догрузка файлов, вечная активность, «всегда в сети» и уведомление с быстрыми действиями.", "What AlkuGram does after you leave the app: finishing file transfers, kept activity, Always Online, and a notification with shortcuts.", "离开应用后 AlkuGram 继续做的事：传完文件、保持活动、始终在线，以及带快捷操作的通知。", "ما يفعله AlkuGram بعد مغادرة التطبيق: إكمال نقل الملفات والنشاط المستمر ودائمًا متصل وإشعار باختصارات.");

    public static final Entry[] REACTIONS = {
        new Entry(org.telegram.messenger.AlkuGramLang.alkuL("Тройное нажатие", "Triple Tap", "三连按", "الضغطة الثلاثية"), AlkuGramTripleTapActivity::new),
    };
    public static final String REACTIONS_INFO = org.telegram.messenger.AlkuGramLang.alkuL("Нажатие сразу после двойного ставит три реакции вместо одной.", "A tap right after a double tap sends three reactions instead of one.", "在双击之后立刻再按一次，会发送三个反应而不是一个。", "الضغط مباشرة بعد الضغط المزدوج يضع ثلاثة تفاعلات بدل واحد.");

    private final Entry[] entries;
    private final String info;
    private final BaseFragment fragment;

    public int headerRow = -1;
    public int startRow = -1;
    public int infoRow = -1;

    public AlkuGramInlineSettings(BaseFragment fragment, Entry[] entries, String info) {
        this.fragment = fragment;
        this.entries = entries;
        this.info = info;
    }

    /** Reserves the header, the entries and the footer starting at {@code rowCount}; returns the new row count. */
    public int allocate(int rowCount) {
        headerRow = rowCount++;
        startRow = rowCount;
        rowCount += entries.length;
        infoRow = rowCount++;
        return rowCount;
    }

    public void reset() {
        headerRow = startRow = infoRow = -1;
    }

    private Entry entry(int position) {
        if (startRow < 0 || position < startRow || position >= startRow + entries.length) {
            return null;
        }
        return entries[position - startRow];
    }

    public boolean owns(int position) {
        return position >= 0 && (position == headerRow || position == infoRow || entry(position) != null);
    }

    /** The screen's own view type for a row of this group, or -1. */
    public int viewType(int position, int headerType, int checkType, int buttonType, int infoType) {
        if (position < 0) {
            return -1;
        }
        if (position == headerRow) {
            return headerType;
        }
        if (position == infoRow) {
            return infoType;
        }
        Entry entry = entry(position);
        if (entry == null) {
            return -1;
        }
        return entry.isToggle() ? checkType : buttonType;
    }

    public boolean isEnabled(int position) {
        return entry(position) != null;
    }

    private static boolean enabled(Entry entry) {
        return !(AlkuGramConfig.KEY_ALWAYS_ONLINE.equals(entry.key) && AlkuGramConfig.ghostMode);
    }

    /** Binds a row of this group; returns false for other rows. */
    public boolean bind(View view, int position) {
        if (!owns(position)) {
            return false;
        }
        if (position == headerRow && view instanceof HeaderCell) {
            ((HeaderCell) view).setText("AlkuGram");
        } else if (position == infoRow && view instanceof TextInfoPrivacyCell) {
            ((TextInfoPrivacyCell) view).setText(info);
        } else {
            Entry entry = entry(position);
            boolean divider = position < startRow + entries.length - 1;
            if (entry != null && entry.isToggle() && view instanceof TextCheckCell) {
                TextCheckCell cell = (TextCheckCell) view;
                String subtitle = AlkuGramConfig.KEY_ALWAYS_ONLINE.equals(entry.key) && AlkuGramConfig.ghostMode ? org.telegram.messenger.AlkuGramLang.alkuL("Не работает в режиме невидимки", "Doesn’t work in ghost mode", "隐身模式下不可用", "لا يعمل في وضع الشبح") : entry.subtitle;
                cell.setTextAndValueAndCheck(entry.title, subtitle, AlkuGramConfig.getBoolean(entry.key), true, divider);
                cell.setEnabled(enabled(entry), null);
            } else if (entry != null && view instanceof TextSettingsCell) {
                ((TextSettingsCell) view).setText(entry.title, divider);
            }
        }
        return true;
    }

    /** Handles a click on a row of this group; returns false for other rows. */
    public boolean onClick(View view, int position) {
        Entry entry = entry(position);
        if (entry == null) {
            return owns(position);
        }
        if (entry.isToggle()) {
            if (!enabled(entry)) {
                return true;
            }
            boolean value = AlkuGramConfig.toggle(entry.key);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(value);
            }
        } else if (entry.open != null && fragment != null) {
            fragment.presentFragment(entry.open.create());
        }
        return true;
    }
}
