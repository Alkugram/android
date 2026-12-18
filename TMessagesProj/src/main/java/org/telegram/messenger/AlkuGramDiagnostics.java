/*
 * AlkuGram for Android — launch log and "Report a Problem" (iOS AlkuGramDefaultsBackup.diagnosticsReport and the
 * reportProblem action of AlkuGramSettingsController). The report is a .txt file sent to @AlkuHelperbot from the
 * user's own account: app and device versions, push and notification state, and the launch log. No messages,
 * contacts, user ids, setting values, tokens or keys.
 */

package org.telegram.messenger;

import android.app.ActivityManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.text.TextUtils;

import androidx.core.app.NotificationManagerCompat;

import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class AlkuGramDiagnostics {

    private static final int LAUNCH_LOG_LIMIT = 40;

    private static File launchLogFile() {
        return new File(ApplicationLoader.getFilesDirFixed(), "alkugram-launch-log.txt");
    }

    private static String isoNow() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        format.setTimeZone(TimeZone.getDefault());
        return format.format(new Date());
    }

    // region Launch log

    /** Called once from ApplicationLoader.onCreate (main process): records this launch and how the last one ended. */
    public static void noteLaunch() {
        // Other processes of the app (if any) aren't launches of the client.
        if (Build.VERSION.SDK_INT >= 28 && !ApplicationLoader.applicationContext.getPackageName().equals(android.app.Application.getProcessName())) {
            return;
        }
        AlkuGramQueues.io.postRunnable(() -> {
            try {
                ArrayList<String> parts = new ArrayList<>();
                parts.add("launch " + isoNow());
                parts.add("build " + BuildConfig.ALKUGRAM_BUILD);
                parts.add("version " + BuildVars.BUILD_VERSION_STRING);
                parts.add("Android " + Build.VERSION.RELEASE);
                parts.add("previous exit " + previousExit());
                appendLaunchLog(TextUtils.join(" | ", parts));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    /** Why the previous run of the main process ended (Android 11+), e.g. "crash", "user", "low memory". */
    private static String previousExit() {
        if (Build.VERSION.SDK_INT < 30) {
            return "?";
        }
        try {
            Context context = ApplicationLoader.applicationContext;
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<android.app.ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(null, 0, 5);
            for (android.app.ApplicationExitInfo info : list) {
                if (!context.getPackageName().equals(info.getProcessName())) {
                    continue;
                }
                String reason;
                switch (info.getReason()) {
                    case android.app.ApplicationExitInfo.REASON_EXIT_SELF: reason = "exit self"; break;
                    case android.app.ApplicationExitInfo.REASON_SIGNALED: reason = "signaled"; break;
                    case android.app.ApplicationExitInfo.REASON_LOW_MEMORY: reason = "low memory"; break;
                    case android.app.ApplicationExitInfo.REASON_CRASH: reason = "crash"; break;
                    case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: reason = "native crash"; break;
                    case android.app.ApplicationExitInfo.REASON_ANR: reason = "ANR"; break;
                    case android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: reason = "init failure"; break;
                    case android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE: reason = "permission change"; break;
                    case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: reason = "excessive resource usage"; break;
                    case android.app.ApplicationExitInfo.REASON_USER_REQUESTED: reason = "user"; break;
                    case android.app.ApplicationExitInfo.REASON_USER_STOPPED: reason = "user stopped"; break;
                    case android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED: reason = "dependency died"; break;
                    case android.app.ApplicationExitInfo.REASON_OTHER: reason = "other"; break;
                    default: reason = "unknown " + info.getReason(); break;
                }
                long ago = (System.currentTimeMillis() - info.getTimestamp()) / 1000;
                return reason + " (" + ago + "s ago, importance " + info.getImportance() + ")";
            }
            return "none recorded";
        } catch (Throwable e) {
            return "?";
        }
    }

    private static ArrayList<String> readLaunchLog() {
        ArrayList<String> lines = new ArrayList<>();
        File file = launchLogFile();
        if (!file.exists()) {
            return lines;
        }
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) Math.min(file.length(), 64 * 1024)];
            int off = 0;
            while (off < data.length) {
                int r = in.read(data, off, data.length - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            for (String line : new String(data, 0, off, StandardCharsets.UTF_8).split("\n")) {
                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return lines;
    }

    private static void appendLaunchLog(String line) throws Exception {
        ArrayList<String> lines = readLaunchLog();
        lines.add(line);
        while (lines.size() > LAUNCH_LOG_LIMIT) {
            lines.remove(0);
        }
        try (FileOutputStream out = new FileOutputStream(launchLogFile())) {
            out.write((TextUtils.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    // endregion

    // region Report

    private static String yes(boolean value) {
        return value ? "yes" : "NO";
    }

    /** The report's text. Any thread but the main one: it reads the launch log. */
    public static String report() {
        Context context = ApplicationLoader.applicationContext;
        ArrayList<String> lines = new ArrayList<>();
        lines.add("AlkuGram diagnostics");
        lines.add("app " + BuildVars.BUILD_VERSION_STRING + " (" + BuildConfig.ALKUGRAM_BUILD + "), package " + context.getPackageName());
        lines.add("device " + AlkuGramStats.device() + ", Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        int accounts = 0;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                accounts++;
            }
        }
        lines.add("accounts " + accounts);

        // Notifications: permission and channels, counted only (channel names can hold chat titles).
        String notifications;
        try {
            notifications = "notifications " + (NotificationManagerCompat.from(context).areNotificationsEnabled() ? "allowed" : "DENIED");
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                List<NotificationChannel> channels = manager.getNotificationChannels();
                int off = 0, silent = 0;
                for (NotificationChannel channel : channels) {
                    if (channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                        off++;
                    } else if (channel.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) {
                        silent++;
                    }
                }
                notifications += ", channels " + channels.size() + " (off " + off + ", silent " + silent + ")";
            }
        } catch (Throwable e) {
            notifications = "notifications ?";
        }
        lines.add(notifications);

        // Push: how Telegram reaches the phone. Never the token itself.
        boolean services = false;
        try {
            services = ApplicationLoader.getPushProvider().hasServices();
        } catch (Throwable ignore) {
        }
        String token = TextUtils.isEmpty(SharedConfig.pushString) ? ("__FIREBASE_FAILED__".equals(SharedConfig.pushStringStatus) ? "FAILED" : "NO") : "yes";
        lines.add("push services " + yes(services) + ", type " + (SharedConfig.pushType == PushListenerController.PUSH_TYPE_HUAWEI ? "hcm" : "fcm") + ", token " + token
            + ", AlkuGram Firebase " + yes(AlkuGramWebPush.isAvailable()));
        String relay = "relay " + (AlkuGramWebPush.isEnabled() ? "on" : "off");
        try {
            String host = Uri.parse(AlkuGramWebPush.relayUrl()).getHost();
            relay += ", " + (AlkuGramWebPush.DEFAULT_RELAY_URL.equals(AlkuGramWebPush.relayUrl()) ? "default address" : "custom address " + host);
        } catch (Throwable ignore) {
        }
        lines.add(relay);
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig userConfig = UserConfig.getInstance(a);
            if (!userConfig.isClientActivated()) {
                continue;
            }
            String last = AlkuGramWebPush.lastResult(a);
            lines.add("  account #" + (a + 1) + ": registered " + yes(userConfig.registeredForPush) + ", relay subscription " + yes(AlkuGramWebPush.hasSubscription(a)) + ", last " + (last != null ? last : "-"));
        }

        // The background connection that delivers messages when pushes don't.
        SharedPreferences notificationsPrefs = MessagesController.getGlobalNotificationsSettings();
        boolean keepAliveDefault = AlkuGramWebPush.keepAliveByDefault();
        String service = notificationsPrefs.contains("pushService") ? (notificationsPrefs.getBoolean("pushService", true) ? "on" : "off") : (keepAliveDefault ? "on (default)" : "default");
        String connection = notificationsPrefs.contains("pushConnection") ? (notificationsPrefs.getBoolean("pushConnection", true) ? "on" : "off") : (keepAliveDefault ? "on (default)" : "default");
        boolean running = false;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            for (ActivityManager.RunningServiceInfo info : am.getRunningServices(Integer.MAX_VALUE)) {
                if (NotificationsService.class.getName().equals(info.service.getClassName())) {
                    running = true;
                    break;
                }
            }
        } catch (Throwable ignore) {
        }
        lines.add("keep-alive service " + service + ", running " + yes(running) + ", background connection " + connection
            + ", AlkuGram background activity " + (AlkuGramConfig.backgroundActivityEnabled ? "on" : "off"));

        String battery = "battery";
        try {
            PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            battery += " optimization exempt " + yes(Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(context.getPackageName()));
            if (Build.VERSION.SDK_INT >= 28) {
                ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                battery += ", background restricted " + (am.isBackgroundRestricted() ? "YES" : "no");
                android.app.usage.UsageStatsManager usage = (android.app.usage.UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
                battery += ", standby bucket " + usage.getAppStandbyBucket();
            }
        } catch (Throwable ignore) {
        }
        lines.add(battery);

        lines.add("");
        lines.add("Launches (oldest first):");
        ArrayList<String> log = readLaunchLog();
        if (log.isEmpty()) {
            lines.add("(none recorded)");
        } else {
            lines.addAll(log);
        }
        return TextUtils.join("\n", lines) + "\n";
    }

    /** "Report a Problem": explains what's sent, then sends the report file to @AlkuHelperbot from this account. */
    public static void showReportProblem(BaseFragment fragment) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(AlkuGramLang.alkuL("Сообщить о проблеме", "Report a Problem", "报告问题", "الإبلاغ عن مشكلة"));
        builder.setMessage(AlkuGramLang.alkuL("Отчёт о запусках AlkuGram уйдёт разработчику через @AlkuHelperbot. В нём модель телефона, версии Android и сборки, состояние уведомлений и пушей и что приложение сохранило с прошлых запусков: без сообщений, контактов и значений настроек. Опишите проблему в чате с ботом после отправки.",
            "A report of AlkuGram's launches goes to the developer via @AlkuHelperbot: the phone model, Android and build versions, the notification and push state and what the app kept from earlier launches — no messages, contacts or setting values. Describe the problem in the bot's chat after sending.",
            "AlkuGram 启动报告将通过 @AlkuHelperbot 发送给开发者：手机型号、Android 和构建版本、通知与推送状态，以及应用从之前启动中保留的内容——不含消息、联系人或设置值。发送后请在机器人聊天中描述问题。",
            "سيُرسل تقرير تشغيل AlkuGram إلى المطوّر عبر @AlkuHelperbot: طراز الهاتف وإصدار Android والبناء وحالة الإشعارات والدفع وما احتفظ به التطبيق من التشغيلات السابقة — بلا رسائل أو جهات اتصال أو قيم إعدادات. صف المشكلة في محادثة البوت بعد الإرسال."));
        builder.setPositiveButton(AlkuGramLang.alkuL("Отправить", "Send", "发送", "إرسال"), (d, w) -> send(fragment));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void send(BaseFragment fragment) {
        final int account = fragment.getCurrentAccount();
        AlkuGramQueues.io.postRunnable(() -> {
            File file = null;
            try {
                String text = report();
                File dir = new File(AndroidUtilities.getCacheDir(), "alkugram-reports");
                dir.mkdirs();
                file = new File(dir, "AlkuGram-diagnostics-" + BuildConfig.ALKUGRAM_BUILD + "-" + System.currentTimeMillis() / 1000 + ".txt");
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable e) {
                FileLog.e(e);
                file = null;
            }
            final File reportFile = file;
            AndroidUtilities.runOnUIThread(() -> {
                if (reportFile == null) {
                    showError(fragment, AlkuGramLang.alkuL("Не удалось собрать отчёт.", "Couldn't put the report together.", "无法生成报告。", "تعذّر تجهيز التقرير."));
                    return;
                }
                final boolean[] answered = {false};
                final Runnable timeout = () -> {
                    if (!answered[0]) {
                        answered[0] = true;
                        showError(fragment, botNotFound());
                    }
                };
                AndroidUtilities.runOnUIThread(timeout, 15_000);
                MessagesController.getInstance(account).getUserNameResolver().resolve(AlkuGramHidden.BOT_USERNAME, botId -> {
                    if (answered[0]) {
                        return;
                    }
                    answered[0] = true;
                    AndroidUtilities.cancelRunOnUIThread(timeout);
                    if (botId == null || botId == 0) {
                        showError(fragment, botNotFound());
                        return;
                    }
                    SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(account), reportFile.getAbsolutePath(), reportFile.getAbsolutePath(), null, null, "text/plain", botId, null, null, null, null, null, true, 0, null, null, false);
                    if (fragment.getParentActivity() != null) {
                        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.done, AlkuGramLang.alkuL("Отчёт отправлен в @AlkuHelperbot", "Report sent to @AlkuHelperbot", "报告已发送至 @AlkuHelperbot", "أُرسل التقرير إلى @AlkuHelperbot")).show();
                    }
                });
            });
        });
    }

    private static String botNotFound() {
        return AlkuGramLang.alkuL("Не удалось найти @AlkuHelperbot. Проверьте соединение.", "Couldn't find @AlkuHelperbot. Check your connection.", "找不到 @AlkuHelperbot。请检查网络连接。", "تعذّر العثور على @AlkuHelperbot. تحقق من الاتصال.");
    }

    private static void showError(BaseFragment fragment, String text) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setMessage(text);
        builder.setPositiveButton("OK", null);
        fragment.showDialog(builder.create());
    }

    // endregion
}
