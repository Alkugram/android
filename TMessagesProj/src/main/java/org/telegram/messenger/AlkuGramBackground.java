/*
 * AlkuGram for Android — "Фоновая активность": keep working after the app is backgrounded, and the Android counterpart
 * of the iOS Live Activity — an ongoing notification with uploads, kept-alive chat activity, quick toggles, connection
 * state, unread count and downloads. A foreground service (dataSync) keeps the process alive, like the silent audio
 * session on iOS (AlkuGramBackgroundKeepAlive.swift / AlkuGramLiveActivity.swift).
 */

package org.telegram.messenger;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;

public class AlkuGramBackground {

    private static final String CHANNEL_ID = "alkugram_background";
    private static final int NOTIFICATION_ID = 0x41_6C_6B; // "Alk"
    private static final long TICK_MS = 2000;

    static final String ACTION_TOGGLE_SPY = "org.alkugram.TOGGLE_SPY";
    static final String ACTION_TOGGLE_GHOST = "org.alkugram.TOGGLE_GHOST";
    static final String ACTION_TOGGLE_ONLINE = "org.alkugram.TOGGLE_ONLINE";
    static final String ACTION_STOP_ACTIVITY = "org.alkugram.STOP_ACTIVITY";

    private static boolean initialized;
    private static boolean serviceRunning;
    private static boolean wasPaused;
    private static long backgroundSince;
    private static long lastNotifyAt;

    // AlkuGram (iOS liveActivityMessages): messages that came while the app was in the background, until it is opened.
    private static int newMessagesCount;
    private static int newMessageAccount;
    private static long newMessageDialogId;
    private static String newMessageLine;

    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            update();
            AndroidUtilities.runOnUIThread(this, TICK_MS);
        }
    };

    /** Called once after the application has started. */
    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        AndroidUtilities.runOnUIThread(tick, TICK_MS);
        // "Новые сообщения": every account's incoming messages (posted on the main thread).
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            NotificationCenter.getInstance(a).addObserver(newMessagesObserver, NotificationCenter.didReceiveNewMessages);
        }
    }

    // region New messages

    private static final NotificationCenter.NotificationCenterDelegate newMessagesObserver = (id, account, args) -> {
        if (id != NotificationCenter.didReceiveNewMessages || args.length < 3) {
            return;
        }
        if (!ApplicationLoader.mainInterfacePaused || !AlkuGramConfig.backgroundActivityEnabled || !AlkuGramConfig.liveActivityEnabled || !AlkuGramConfig.liveActivityMessages) {
            return;
        }
        if (Boolean.TRUE.equals(args[2]) || args.length > 3 && args[3] instanceof Integer && (Integer) args[3] != 0) {
            return; // scheduled messages, or another chat mode's (welcome messages)
        }
        final long dialogId = (Long) args[0];
        @SuppressWarnings("unchecked") final ArrayList<MessageObject> messages = (ArrayList<MessageObject>) args[1];
        if (messages == null || messages.isEmpty() || dialogId == UserConfig.getInstance(account).getClientUserId()) {
            return;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        MessageObject latest = null;
        int count = 0;
        for (MessageObject message : messages) {
            if (message == null || message.messageOwner == null || message.isOut() || message.messageOwner.action != null) {
                continue;
            }
            // As Telegram would notify: muted chats and topics stay quiet.
            if (controller.isDialogMuted(dialogId, message.getTopicId())) {
                continue;
            }
            count++;
            if (latest == null || message.messageOwner.date >= latest.messageOwner.date) {
                latest = message;
            }
        }
        if (latest == null) {
            return;
        }
        newMessagesCount += count;
        newMessageAccount = account;
        newMessageDialogId = dialogId;
        newMessageLine = messageLine(account, dialogId, latest);
        lastNotifyAt = 0; // show it at the next tick
        update();
    };

    /** "Chat · Sender: text"; locked or hidden AlkuGram chats and Telegram's preview settings keep the text out. */
    private static String messageLine(int account, long dialogId, MessageObject message) {
        String chat = chatTitle(account, dialogId);
        if (AlkuGramChatRules.has(AlkuGramChatRules.LOCKED, dialogId) || AlkuGramChatRules.has(AlkuGramChatRules.HIDDEN, dialogId)) {
            return org.telegram.messenger.AlkuGramLang.alkuL("Новое сообщение", "New message", "新消息", "رسالة جديدة");
        }
        String text;
        String[] userName = new String[1];
        try {
            text = NotificationsController.getInstance(account).getShortStringForMessage(message, userName, null);
        } catch (Exception e) {
            FileLog.e(e);
            text = null;
        }
        if (TextUtils.isEmpty(text)) {
            text = org.telegram.messenger.AlkuGramLang.alkuL("Сообщение", "Message", "消息", "رسالة");
        }
        text = text.replace('\n', ' ').trim();
        if (text.length() > 90) {
            text = text.substring(0, 89) + "…";
        }
        String from = chat;
        if (!TextUtils.isEmpty(userName[0]) && !userName[0].equals(chat)) {
            from = chat + " · " + userName[0];
        }
        return from + ": " + text;
    }

    private static void clearNewMessages() {
        newMessagesCount = 0;
        newMessageDialogId = 0;
        newMessageLine = null;
    }

    // endregion

    // region Plugin requests

    /** A plugin's AlkuGram.keepAlive / alkugram_ui.keep_alive request (iOS AlkuGramBackgroundKeepAlive.PluginRequest). */
    private static final class PluginRequest {
        final boolean always;
        final int limitMinutes;

        PluginRequest(boolean always, int limitMinutes) {
            this.always = always;
            this.limitMinutes = limitMinutes;
        }
    }

    private static final HashMap<String, PluginRequest> pluginRequests = new HashMap<>();

    /**
     * Keeps the app running in the background while a plugin asks (null withdraws the owner's request; unloading a
     * plugin withdraws it too). always=false only lets the usual tasks keep the app alive even with "keep alive" off;
     * always=true keeps it alive for as long as it is backgrounded. limitMinutes: stop after that long in the
     * background, 0 = no limit (any request without a limit wins). Any thread.
     */
    public static void setPluginRequest(String owner, Boolean always, int limitMinutes) {
        if (TextUtils.isEmpty(owner)) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (always != null) {
                pluginRequests.put(owner, new PluginRequest(always, Math.max(0, limitMinutes)));
            } else if (pluginRequests.remove(owner) == null) {
                return;
            }
            FileLog.d("AlkuGram background keep-alive plugin requests: " + pluginRequests.keySet());
            update();
        });
    }

    /** Whether a plugin request is in force: there is one, and its time limit in the background has not passed. */
    private static boolean pluginActive() {
        if (pluginRequests.isEmpty()) {
            return false;
        }
        int limit = 0;
        for (PluginRequest request : pluginRequests.values()) {
            if (request.limitMinutes <= 0) {
                return true;
            }
            limit = Math.max(limit, request.limitMinutes);
        }
        return !(ApplicationLoader.mainInterfacePaused && backgroundSince > 0
            && SystemClock.elapsedRealtime() - backgroundSince >= limit * 60_000L);
    }

    private static boolean pluginAlways() {
        for (PluginRequest request : pluginRequests.values()) {
            if (request.always) {
                return true;
            }
        }
        return false;
    }

    // endregion

    // region State

    private static int uploadsCount() {
        int count = 0;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                count += (int) FileLoader.getInstance(a).alkuUploadStats()[0];
            }
        }
        return count;
    }

    private static int downloadsCount() {
        int count = 0;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                count += DownloadController.getInstance(a).downloadingFiles.size();
            }
        }
        return count;
    }

    /** Something is being sent, kept alive or held online — the "keep alive" tasks of iOS. */
    private static boolean hasTasks() {
        return uploadsCount() > 0 || AlkuGramFakeActivity.count() > 0 || AlkuGramBulkTask.runningCount() > 0 || AlkuGramConfig.isAlwaysOnlineEffective();
    }

    /** "Ждать сообщения": the chosen time after hiding the app has passed; only sending files and the kept-alive activity go on. */
    public static boolean isWaitLimitReached() {
        final int minutes = AlkuGramConfig.backgroundWaitMinutes;
        return minutes > 0 && ApplicationLoader.mainInterfacePaused && backgroundSince > 0
            && SystemClock.elapsedRealtime() - backgroundSince >= minutes * 60_000L;
    }

    private static boolean shouldRun() {
        if (!AlkuGramConfig.backgroundActivityEnabled) {
            return false;
        }
        // A plugin that needs to keep working (iOS: plugin.always) holds the service up on its own; started while
        // the app is still in front, as Android 12+ refuses it from the background.
        final boolean pluginOn = pluginActive();
        if (pluginOn && pluginAlways()) {
            return true;
        }
        if (isWaitLimitReached()) {
            return uploadsCount() > 0 || AlkuGramFakeActivity.count() > 0 || AlkuGramBulkTask.runningCount() > 0;
        }
        if (AlkuGramConfig.liveActivityEnabled && AlkuGramConfig.liveActivityAlways) {
            return true;
        }
        // "Новые сообщения" stand in for push notifications: the service stays up to wait for them (iOS does the same).
        if (AlkuGramConfig.liveActivityEnabled && AlkuGramConfig.liveActivityMessages) {
            return true;
        }
        boolean tasks = hasTasks();
        if ((AlkuGramConfig.keepAliveInBackground || pluginOn) && tasks) {
            return true;
        }
        return AlkuGramConfig.liveActivityEnabled && (tasks || AlkuGramConfig.liveActivityDownloads && downloadsCount() > 0);
    }

    // endregion

    /** Re-evaluates whether the service should run and refreshes its notification. Main thread. */
    public static void update() {
        boolean paused = ApplicationLoader.mainInterfacePaused;
        if (paused != wasPaused) {
            wasPaused = paused;
            backgroundSince = paused ? SystemClock.elapsedRealtime() : 0;
            if (!paused) {
                // Opened the app: the messages were seen.
                clearNewMessages();
                lastNotifyAt = 0;
            }

            // iOS: with background activity off, the kept-alive activity stops once the app is backgrounded.
            if (paused && !AlkuGramConfig.backgroundActivityEnabled && AlkuGramFakeActivity.count() > 0) {
                AlkuGramFakeActivity.stopAll();
            }
        }
        boolean run = shouldRun();
        Context context = ApplicationLoader.applicationContext;
        if (run && !serviceRunning) {
            try {
                ContextCompat.startForegroundService(context, new Intent(context, Service.class));
                serviceRunning = true;
            } catch (Exception e) {
                // Android 12+ refuses to start a foreground service from the background; retried on the next tick.
                FileLog.e(e);
            }
        } else if (!run && serviceRunning) {
            serviceRunning = false;
            try {
                context.stopService(new Intent(context, Service.class));
            } catch (Exception e) {
                FileLog.e(e);
            }
        } else if (run && (uploadsCount() > 0 || downloadsCount() > 0 || SystemClock.elapsedRealtime() - lastNotifyAt >= 10_000)) {
            // Without file transfers the notification is refreshed at most every 10 s.
            lastNotifyAt = SystemClock.elapsedRealtime();
            try {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, buildNotification(context));
            } catch (SecurityException ignore) {
                // No notification permission: the service still keeps the app alive.
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    // region Notification

    private static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID, org.telegram.messenger.AlkuGramLang.alkuL("Фоновая активность", "Background Activity", "后台活动", "النشاط في الخلفية"), NotificationManager.IMPORTANCE_LOW);
                channel.setDescription(org.telegram.messenger.AlkuGramLang.alkuL("Прогресс и быстрые действия AlkuGram, пока приложение работает в фоне", "AlkuGram progress and shortcuts while the app is in the background", "应用在后台时的 AlkuGram 进度和快捷操作", "تقدم AlkuGram والاختصارات بينما التطبيق في الخلفية"));
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
            }
        }
    }

    private static PendingIntent action(Context context, String action) {
        Intent intent = new Intent(context, Receiver.class);
        intent.setAction(action);
        return PendingIntent.getBroadcast(context, action.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String formatDuration(long ms) {
        long seconds = Math.max(0, ms / 1000);
        if (seconds >= 3600) {
            return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
        }
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static String chatTitle(int account, long dialogId) {
        MessagesController controller = MessagesController.getInstance(account);
        if (dialogId > 0) {
            TLRPC.User user = controller.getUser(dialogId);
            return user == null ? org.telegram.messenger.AlkuGramLang.alkuL("чате", "chat", "聊天", "الدردشة") : UserObject.getUserName(user);
        }
        TLRPC.Chat chat = controller.getChat(-dialogId);
        return chat == null ? org.telegram.messenger.AlkuGramLang.alkuL("чате", "chat", "聊天", "الدردشة") : chat.title;
    }

    static Notification buildNotification(Context context) {
        ensureChannel(context);
        int account = UserConfig.selectedAccount;
        ArrayList<String> lines = new ArrayList<>();
        String title = "AlkuGram";

        // AlkuGram: mass block / join requests in progress ("Блокировка участников: 12 из 300").
        for (String bulk : AlkuGramBulkTask.progressLines()) {
            lines.add(bulk);
        }
        if (AlkuGramConfig.liveActivityEnabled) {
            // AlkuGram (iOS liveActivityMessages): the newest message first, with how many came while the app was hidden.
            if (AlkuGramConfig.liveActivityMessages && newMessagesCount > 0 && newMessageLine != null) {
                String prefix = newMessagesCount > 1
                    ? "✉ " + newMessagesCount + org.telegram.messenger.AlkuGramLang.alkuL(" новых · ", " new · ", " 条新消息 · ", " جديدة · ")
                    : "✉ ";
                lines.add(prefix + newMessageLine);
            }
            if (AlkuGramConfig.liveActivityUploads) {
                long uploads = 0, uploaded = 0, total = 0;
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    if (UserConfig.getInstance(a).isClientActivated()) {
                        long[] stats = FileLoader.getInstance(a).alkuUploadStats();
                        uploads += stats[0];
                        uploaded += stats[1];
                        total += stats[2];
                    }
                }
                if (uploads > 0) {
                    int percent = total > 0 ? (int) Math.min(100, uploaded * 100 / total) : 0;
                    lines.add(String.format(Locale.getDefault(), org.telegram.messenger.AlkuGramLang.alkuL("Отправка: %d файл(ов), %d%%", "Sending: %d file(s), %d%%", "发送：%d 个文件，%d%%", "إرسال: %d ملف، %d%%"), uploads, percent));
                }
            }
            if (AlkuGramConfig.liveActivityChatActivity) {
                for (AlkuGramFakeActivity.Entry entry : AlkuGramFakeActivity.entries()) {
                    lines.add(AlkuGramFakeActivity.title(entry.type) + org.telegram.messenger.AlkuGramLang.alkuL("… в «", "… in “", "… 在「", "… في «") + chatTitle(entry.account, entry.dialogId) + "» · " + formatDuration(System.currentTimeMillis() - entry.since));
                }
            }
            if (AlkuGramConfig.liveActivityConnection) {
                String state;
                switch (ConnectionsManager.getInstance(account).getConnectionState()) {
                    case ConnectionsManager.ConnectionStateWaitingForNetwork:
                        state = org.telegram.messenger.AlkuGramLang.alkuL("Ожидание сети", "Waiting for network", "等待网络", "بانتظار الشبكة");
                        break;
                    case ConnectionsManager.ConnectionStateConnecting:
                    case ConnectionsManager.ConnectionStateConnectingToProxy:
                        state = org.telegram.messenger.AlkuGramLang.alkuL("Подключение…", "Connecting…", "正在连接…", "جارٍ الاتصال…");
                        break;
                    case ConnectionsManager.ConnectionStateUpdating:
                        state = org.telegram.messenger.AlkuGramLang.alkuL("Обновление…", "Updating…", "正在更新…", "جارٍ التحديث…");
                        break;
                    default:
                        state = org.telegram.messenger.AlkuGramLang.alkuL("В сети", "Online", "在线", "متصل");
                }
                if (backgroundSince != 0) {
                    state += org.telegram.messenger.AlkuGramLang.alkuL(" · в фоне ", " · in background ", " · 后台 ", " · في الخلفية ") + formatDuration(SystemClock.elapsedRealtime() - backgroundSince);
                }
                lines.add(state);
            }
            if (AlkuGramConfig.liveActivityUnread) {
                int unread = MessagesStorage.getInstance(account).getMainUnreadCount();
                if (unread > 0) {
                    lines.add(org.telegram.messenger.AlkuGramLang.alkuL("Непрочитанные: ", "Unread: ", "未读：", "غير المقروء: ") + unread);
                }
            }
            if (AlkuGramConfig.liveActivityDownloads) {
                int downloads = downloadsCount();
                if (downloads > 0) {
                    lines.add(org.telegram.messenger.AlkuGramLang.alkuL("Загрузка: ", "Downloading: ", "下载：", "التنزيل: ") + downloads + org.telegram.messenger.AlkuGramLang.alkuL(" файл(ов)", " file(s)", " 个文件", " ملف"));
                }
            }
        }
        if (lines.isEmpty() && !pluginRequests.isEmpty()) {
            lines.add(org.telegram.messenger.AlkuGramLang.alkuL("Плагины работают в фоне", "Plugins are running in the background", "插件正在后台运行", "الإضافات تعمل في الخلفية"));
        }
        if (lines.isEmpty()) {
            lines.add(org.telegram.messenger.AlkuGramLang.alkuL("Работает в фоне", "Running in background", "正在后台运行", "يعمل في الخلفية"));
        }

        Intent open = new Intent(context, LaunchActivity.class);
        open.setAction("org.telegram.messenger.OPEN_ACCOUNT" + account);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        // AlkuGram: with a new message shown, a tap opens its chat (as Telegram's own notification does).
        if (AlkuGramConfig.liveActivityEnabled && AlkuGramConfig.liveActivityMessages && newMessagesCount > 0 && newMessageDialogId != 0
                && !DialogObject.isEncryptedDialog(newMessageDialogId) && !AlkuGramChatRules.has(AlkuGramChatRules.LOCKED, newMessageDialogId)
                && !AlkuGramChatRules.has(AlkuGramChatRules.HIDDEN, newMessageDialogId)) {
            open.setAction("com.tmessages.openchat" + newMessageDialogId);
            if (newMessageDialogId > 0) {
                open.putExtra("userId", newMessageDialogId);
            } else {
                open.putExtra("chatId", -newMessageDialogId);
            }
            open.putExtra("currentAccount", newMessageAccount);
        }
        PendingIntent contentIntent = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(title)
            .setContentText(lines.get(0))
            .setStyle(new NotificationCompat.BigTextStyle().bigText(TextUtils.join("\n", lines)))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent);

        // At most three actions fit: "Остановить" for a kept-alive activity first, then the quick toggles.
        int actions = 0;
        if (AlkuGramConfig.liveActivityEnabled && AlkuGramConfig.liveActivityChatActivity && AlkuGramFakeActivity.count() > 0) {
            builder.addAction(0, org.telegram.messenger.AlkuGramLang.alkuL("Остановить", "Stop", "停止", "إيقاف"), action(context, ACTION_STOP_ACTIVITY));
            actions++;
        }
        if (AlkuGramConfig.liveActivityEnabled && AlkuGramConfig.liveActivityToggles) {
            builder.addAction(0, (AlkuGramConfig.spyMode ? "● " : "○ ") + "Spy", action(context, ACTION_TOGGLE_SPY));
            actions++;
            builder.addAction(0, (AlkuGramConfig.ghostMode ? "● " : "○ ") + org.telegram.messenger.AlkuGramLang.alkuL("Невидимка", "Ghost", "隐身", "مخفي"), action(context, ACTION_TOGGLE_GHOST));
            actions++;
            if (actions < 3) {
                builder.addAction(0, (AlkuGramConfig.alwaysOnline ? "● " : "○ ") + org.telegram.messenger.AlkuGramLang.alkuL("В сети", "Online", "在线", "متصل"), action(context, ACTION_TOGGLE_ONLINE));
            }
        }
        return builder.build();
    }

    // endregion

    public static class Service extends android.app.Service {

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            try {
                Notification notification = buildNotification(this);
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : 0);
            } catch (Exception e) {
                FileLog.e(e);
                serviceRunning = false;
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        @Override
        public void onTimeout(int startId, int fgsType) {
            // Android 15 limits dataSync services; give up gracefully until the app is opened again.
            serviceRunning = false;
            stopSelf();
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public void onDestroy() {
            super.onDestroy();
            serviceRunning = false;
        }
    }

    /** Notification buttons: quick toggles and "Остановить" (like the tg://alkugram/… links on iOS). */
    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (action == null) {
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                switch (action) {
                    case ACTION_TOGGLE_SPY:
                        AlkuGramConfig.toggle(AlkuGramConfig.KEY_SPY_MODE);
                        break;
                    case ACTION_TOGGLE_GHOST:
                        AlkuGramConfig.toggle(AlkuGramConfig.KEY_GHOST_MODE);
                        break;
                    case ACTION_TOGGLE_ONLINE:
                        AlkuGramConfig.toggle(AlkuGramConfig.KEY_ALWAYS_ONLINE);
                        break;
                    case ACTION_STOP_ACTIVITY:
                        AlkuGramFakeActivity.stopAll();
                        break;
                }
                update();
            });
        }
    }
}
