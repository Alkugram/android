/*
 * AlkuGram for Android — "Фоновая активность" screen (iOS AlkuGramBackgroundSettingsController). On Android the
 * Dynamic Island / Live Activity part becomes an ongoing notification.
 */

package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramBackgroundActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final String[][] BLOCKS = {
        // AlkuGram (iOS liveActivityMessages): the newest message and how many came while the app was hidden.
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_MESSAGES, org.telegram.messenger.AlkuGramLang.alkuL("Новые сообщения", "New Messages", "新消息", "رسائل جديدة"), org.telegram.messenger.AlkuGramLang.alkuL("Последнее сообщение и сколько пришло, пока приложение свёрнуто; нажатие открывает чат. Уведомление тогда висит постоянно, AlkuGram работает в фоне и тратит больше батареи", "The latest message and how many came while the app was hidden; a tap opens the chat. The notification then stays up all the time, AlkuGram keeps running in the background and uses more battery", "最新消息及应用隐藏期间收到的数量；点按打开聊天。此时通知会一直显示，AlkuGram 持续在后台运行并更耗电", "آخر رسالة وعدد ما وصل أثناء إخفاء التطبيق؛ النقر يفتح الدردشة. يبقى الإشعار ظاهرًا دائمًا، ويعمل AlkuGram في الخلفية ويستهلك بطارية أكثر") },
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_UPLOADS, org.telegram.messenger.AlkuGramLang.alkuL("Отправка файлов", "Uploading Files", "正在上传文件", "جارٍ رفع الملفات"), org.telegram.messenger.AlkuGramLang.alkuL("Сколько файлов и процент", "How many files and the percent", "文件数量和百分比", "عدد الملفات والنسبة") },
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_CHAT_ACTIVITY, org.telegram.messenger.AlkuGramLang.alkuL("Вечная активность", "Endless Activity", "持续在线", "نشاط دائم"), org.telegram.messenger.AlkuGramLang.alkuL("«Печатает… в чате», таймер, «Остановить»", "“Typing… in chat”, timer, “Stop”", "「正在聊天中输入…」、计时器、「停止」", "«يكتب… في الدردشة»، مؤقت، «إيقاف»") },
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_TOGGLES, org.telegram.messenger.AlkuGramLang.alkuL("Быстрые переключатели", "Quick Toggles", "快捷开关", "مفاتيح سريعة"), org.telegram.messenger.AlkuGramLang.alkuL("Spy-режим, невидимка, «всегда в сети»", "Spy mode, ghost mode, “always online”", "Spy 模式、隐身模式、「始终在线」", "وضع Spy، وضع الشبح، «متصل دائمًا»") },
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_CONNECTION, org.telegram.messenger.AlkuGramLang.alkuL("Подключение", "Connection", "连接", "الاتصال"), org.telegram.messenger.AlkuGramLang.alkuL("В сети / подключение / обновление и время в фоне", "Online / connecting / updating and time in background", "在线 / 连接中 / 更新及后台时间", "متصل / جارٍ الاتصال / التحديث والوقت في الخلفية") },
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_UNREAD, org.telegram.messenger.AlkuGramLang.alkuL("Непрочитанные", "Unread", "未读", "غير مقروء"), org.telegram.messenger.AlkuGramLang.alkuL("Общее число непрочитанных", "Total unread count", "未读消息总数", "إجمالي غير المقروء") },
        { AlkuGramConfig.KEY_LIVE_ACTIVITY_DOWNLOADS, org.telegram.messenger.AlkuGramLang.alkuL("Скачивание файлов", "Downloading Files", "正在下载文件", "جارٍ تنزيل الملفات"), org.telegram.messenger.AlkuGramLang.alkuL("Загрузки из чатов", "Downloads from chats", "来自聊天的下载", "التنزيلات من الدردشات") },
    };

    private static final int BUTTON_MASTER = 1;
    private static final int BUTTON_KEEP_ALIVE = 2;
    private static final int BUTTON_LIVE = 3;
    private static final int BUTTON_ALWAYS = 4;
    private static final int BUTTON_WAIT = 100;
    private static final int[] WAIT_MINUTES = { 0, 15, 60, 180 };
    private static final int BUTTON_BLOCK = 10;

    private UniversalRecyclerView listView;

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.alkuGramSettingsChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.alkuGramSettingsChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.alkuGramSettingsChanged && listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Фоновая активность", "Background Activity", "后台活动", "النشاط في الخلفية"));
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
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    private static UItem toggle(int id, String title, String text, boolean checked, boolean enabled) {
        UItem item = UItem.asCheck(id, title).setChecked(checked).setEnabled(enabled);
        item.subtext = text;
        return item;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        boolean master = AlkuGramConfig.backgroundActivityEnabled;
        items.add(toggle(BUTTON_MASTER, org.telegram.messenger.AlkuGramLang.alkuL("Фоновая активность", "Background Activity", "后台活动", "النشاط في الخلفية"), org.telegram.messenger.AlkuGramLang.alkuL("Работа AlkuGram после сворачивания", "AlkuGram keeps working after you leave the app", "离开应用后 AlkuGram 继续在后台运行", "يواصل AlkuGram العمل بعد مغادرة التطبيق"), master, true));
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Если выключить, AlkuGram не удерживается в фоне: файлы не догружаются, вечная активность и «всегда в сети» останавливаются после сворачивания, уведомление не показывается, а сообщения, которые пришли и были удалены, пока приложение спало, не сохранятся.", "If this is off, AlkuGram is not kept in the background: files do not finish, kept activity and Always Online stop after you leave, the notification is hidden, and messages that arrived and were deleted while the app was asleep are not saved.", "关闭后，AlkuGram 不会留在后台：文件不会传完，离开后保持活动和始终在线会停止，通知不再显示，应用休眠期间到达又被删除的消息也不会保存。", "إذا أُوقف، لا يبقى AlkuGram في الخلفية: لا تكتمل الملفات، ويتوقف النشاط المستمر ودائمًا متصل بعد المغادرة، ويختفي الإشعار، ولا تُحفظ الرسائل التي وصلت وحُذفت بينما كان التطبيق نائمًا.")));

        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Работа в фоне", "Background Work", "后台工作", "العمل في الخلفية")));
        items.add(toggle(BUTTON_KEEP_ALIVE, org.telegram.messenger.AlkuGramLang.alkuL("Не засыпать", "Stay Awake", "保持唤醒", "البقاء مستيقظاً"), org.telegram.messenger.AlkuGramLang.alkuL("Пока отправляются файлы, работает вечная активность или «всегда в сети»", "While files are uploading, endless activity or “always online” is on", "文件上传期间，会持续显示活动或「始终在线」", "أثناء رفع الملفات، يكون النشاط المتواصل أو «متصل دائمًا» مفعّلًا"), AlkuGramConfig.keepAliveInBackground, master));
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Android не даёт приложению работать в фоне без уведомления, поэтому, пока AlkuGram не засыпает, в шторке висит его уведомление. Немного расходует батарею, но только пока есть что отправлять или удерживать.", "Android does not let an app work in the background without a notification, so while AlkuGram stays awake its notification sits in the shade. It uses a little battery, and only while there is something to send or to keep.", "Android 不允许应用在没有通知的情况下在后台工作，所以 AlkuGram 保持唤醒时，通知会留在通知栏。只在有东西要发送或要保持时稍微耗电。", "لا يسمح Android للتطبيق بالعمل في الخلفية بلا إشعار، لذلك يبقى إشعار AlkuGram في اللوحة ما دام مستيقظًا. يستهلك قليلًا من البطارية، وفقط أثناء وجود ما يُرسل أو يُبقى.")));

        // AlkuGram: battery — how long to keep waiting for messages after the app is hidden.
        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Ожидание сообщений", "Waiting for Messages", "等待消息", "انتظار الرسائل")));
        final String[] waitTitles = {
            org.telegram.messenger.AlkuGramLang.alkuL("Ждать сообщения всегда", "Always wait for messages", "始终等待消息", "انتظار الرسائل دائمًا"),
            org.telegram.messenger.AlkuGramLang.alkuL("15 минут после сворачивания", "15 minutes after hiding", "隐藏后 15 分钟", "15 دقيقة بعد الإخفاء"),
            org.telegram.messenger.AlkuGramLang.alkuL("1 час", "1 hour", "1 小时", "ساعة واحدة"),
            org.telegram.messenger.AlkuGramLang.alkuL("3 часа", "3 hours", "3 小时", "3 ساعات"),
        };
        for (int i = 0; i < WAIT_MINUTES.length; i++) {
            items.add(UItem.asCheck(BUTTON_WAIT + i, waitTitles[i]).setChecked(AlkuGramConfig.backgroundWaitMinutes == WAIT_MINUTES[i]).setEnabled(master));
        }
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Фоновый сервис AlkuGram держит соединение, чтобы сообщения приходили сразу, — это главный расход батареи AlkuGram в фоне. С ограничением по времени приложение ждёт новые сообщения столько, сколько выбрано, и потом засыпает до следующего открытия; уведомления после этого приходят как в обычном Telegram. Отправка файлов и вечная активность ограничением не прерываются.", "The AlkuGram background service keeps the connection so messages arrive at once — this is the main battery use of AlkuGram in the background. With a time limit the app waits for new messages as long as chosen and then sleeps until it is opened again; notifications then arrive as in regular Telegram. Sending files and the kept-alive activity are not interrupted by the limit.", "AlkuGram 后台服务保持连接，使消息立即到达——这是 AlkuGram 在后台的主要耗电。设有时间限制时，应用会在所选时长内等待新消息，然后休眠，直到再次打开；此后通知会像普通 Telegram 一样送达。发送文件和保持运行的活动不会被该限制中断。", "تُبقي خدمة AlkuGram في الخلفية الاتصال حتى تصل الرسائل فورًا — وهذا هو الاستهلاك الرئيسي لبطارية AlkuGram في الخلفية. مع حد زمني ينتظر التطبيق الرسائل الجديدة للمدة المختارة ثم ينام حتى يُفتح من جديد؛ وتصل الإشعارات بعد ذلك كما في Telegram العادي. لا يقطع الحد إرسال الملفات ولا النشاط المُبقى قيد العمل.")));

        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Уведомление", "Notification", "通知", "الإشعار")));
        items.add(toggle(BUTTON_LIVE, org.telegram.messenger.AlkuGramLang.alkuL("Показывать уведомление", "Show notification", "显示通知", "إظهار الإشعار"), org.telegram.messenger.AlkuGramLang.alkuL("Прогресс и быстрые действия в шторке и на экране блокировки", "Progress and shortcuts in the notification shade and on the lock screen", "通知栏和锁屏上的进度与快捷操作", "التقدم والاختصارات في لوحة الإشعارات وعلى شاشة القفل"), AlkuGramConfig.liveActivityEnabled, master));
        items.add(toggle(BUTTON_ALWAYS, org.telegram.messenger.AlkuGramLang.alkuL("Всегда в фоне", "Always in Background", "始终在后台", "دائماً في الخلفية"), org.telegram.messenger.AlkuGramLang.alkuL("Иначе — только пока идёт отправка, загрузка или активность", "Otherwise only while uploading, downloading or an activity is running", "否则仅在上传、下载或活动进行期间", "وإلا فقط أثناء الرفع أو التنزيل أو أثناء نشاط جارٍ"), AlkuGramConfig.liveActivityAlways, master && AlkuGramConfig.liveActivityEnabled));
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Кнопки уведомления переключают режимы сразу, не открывая приложение.", "Notification buttons switch modes at once, without opening the app.", "通知按钮会立刻切换模式，不用打开应用。", "أزرار الإشعار تبدّل الأوضاع فورًا دون فتح التطبيق.")));

        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Что показывать", "What to show", "显示内容", "ما يُعرض")));
        boolean blocksEnabled = master && AlkuGramConfig.liveActivityEnabled;
        for (int i = 0; i < BLOCKS.length; i++) {
            items.add(toggle(BUTTON_BLOCK + i, BLOCKS[i][1], BLOCKS[i][2], AlkuGramConfig.getBoolean(BLOCKS[i][0]), blocksEnabled));
        }
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Строки показываются в уведомлении в этом порядке.", "Lines appear in the notification in this order.", "这些行按此顺序出现在通知里。", "تظهر الأسطر في الإشعار بهذا الترتيب.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_MASTER) {
            AlkuGramConfig.toggle(AlkuGramConfig.KEY_BACKGROUND_ACTIVITY_ENABLED);
            return;
        }
        if (!AlkuGramConfig.backgroundActivityEnabled) {
            return;
        }
        if (item.id >= BUTTON_WAIT && item.id < BUTTON_WAIT + WAIT_MINUTES.length) {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_BACKGROUND_WAIT_MINUTES, WAIT_MINUTES[item.id - BUTTON_WAIT]);
            return;
        }
        switch (item.id) {
            case BUTTON_KEEP_ALIVE:
                AlkuGramConfig.toggle(AlkuGramConfig.KEY_KEEP_ALIVE_IN_BACKGROUND);
                return;
            case BUTTON_LIVE:
                AlkuGramConfig.toggle(AlkuGramConfig.KEY_LIVE_ACTIVITY_ENABLED);
                return;
            case BUTTON_ALWAYS:
                if (AlkuGramConfig.liveActivityEnabled) {
                    AlkuGramConfig.toggle(AlkuGramConfig.KEY_LIVE_ACTIVITY_ALWAYS);
                }
                return;
        }
        int index = item.id - BUTTON_BLOCK;
        if (AlkuGramConfig.liveActivityEnabled && index >= 0 && index < BLOCKS.length) {
            AlkuGramConfig.toggle(BLOCKS[index][0]);
        }
    }
}
