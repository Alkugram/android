/*
 * AlkuGram for Android — log in by scanning a QR code on another device (auth.exportLoginToken), as on iOS / desktop.
 *
 * Useful when auth.sendCode cannot finish: the server may ask a third-party client for reCAPTCHA / Play Integrity,
 * which are bound to the official app and fail here. A QR login does not need them: the code is confirmed from an
 * already signed-in device (Settings ▸ Devices ▸ Link Desktop Device).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.TelegramQRCodeWriter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.HashMap;

public class AlkuGramQrLogin {

    public interface Callback {
        /** The other device confirmed the code; finish the login with this authorization. */
        void onAuthorized(TLGen_auth_Authorization_authorization authorization);

        /** The account has a cloud password: continue on the password page. */
        void onPasswordNeeded();

        /** Open the proxy settings (no connection to Telegram). */
        default void onOpenProxy() {
        }
    }

    private static final int FLAGS = ConnectionsManager.RequestFlagFailOnServerErrors | ConnectionsManager.RequestFlagWithoutLogin | ConnectionsManager.RequestFlagTryDifferentDc | ConnectionsManager.RequestFlagEnableUnauthorized;

    private final Context context;
    private final int account;
    private final Callback callback;

    private AlertDialog dialog;
    private ImageView qrView;
    private TextView statusView;
    private String shownToken;
    private boolean active;
    private int migrateDc;
    private TextView waitView;
    private long startedAt;
    private boolean gotAnswer;
    private String lastError;
    private final Runnable tickRunnable = this::tick;
    private final Runnable pollRunnable = this::requestToken;

    public static boolean isRussian() {
        final LocaleController.LocaleInfo info = LocaleController.getInstance().getCurrentLocaleInfo();
        return info == null || info.shortName == null || !info.shortName.startsWith("en");
    }

    private static String t(String ru, String en) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en);
    }

    private static String t(String ru, String en, String zh, String ar) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    public AlkuGramQrLogin(Context context, int account, Callback callback) {
        this.context = context;
        this.account = account;
        this.callback = callback;
    }

    public void show() {
        if (active) {
            return;
        }
        active = true;

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setPadding(dp(24), dp(8), dp(24), dp(8));

        qrView = new ImageView(context);
        qrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        layout.addView(qrView, LayoutHelper.createLinear(240, 240, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 12));
        qrView.setVisibility(android.view.View.GONE);

        // Until the code arrives: what the app is waiting for, so a silent hang can be diagnosed from a screenshot.
        waitView = new TextView(context);
        waitView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        waitView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2));
        waitView.setGravity(Gravity.CENTER);
        waitView.setMinHeight(dp(120));
        layout.addView(waitView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 12));

        statusView = new TextView(context);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        statusView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        statusView.setGravity(Gravity.CENTER);
        statusView.setText(t("1. Откройте Telegram на другом устройстве, где вы уже вошли\n2. Настройки ▸ Устройства ▸ Подключить устройство\n3. Наведите камеру на этот код", "1. Open Telegram on another device where you are signed in\n2. Settings ▸ Devices ▸ Link Desktop Device\n3. Point the camera at this code", "1. 在另一台已登录的设备上打开 Telegram\n2. 设置 ▸ 设备 ▸ 连接桌面设备\n3. 将相机对准此码", "1. افتح Telegram على جهاز آخر سجّلت الدخول إليه\n2. الإعدادات ▸ الأجهزة ▸ ربط جهاز سطح المكتب\n3. وجّه الكاميرا نحو هذا الرمز"));
        layout.addView(statusView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        dialog = new AlertDialog.Builder(context)
            .setTitle(t("Вход по QR-коду", "Log in by QR code", "通过 QR 码登录", "تسجيل الدخول برمز QR"))
            .setView(layout)
            .setNegativeButton(t("Отмена", "Cancel", "取消", "إلغاء"), (d, w) -> stop())
            .setNeutralButton(t("Прокси", "Proxy", "代理", "وكيل"), (d, w) -> {
                stop();
                callback.onOpenProxy();
            })
            .create();
        dialog.setOnDismissListener(d -> stop());
        dialog.show();

        startedAt = System.currentTimeMillis();
        tick();
        requestToken();
    }

    private void stop() {
        active = false;
        AndroidUtilities.cancelRunOnUIThread(pollRunnable);
        AndroidUtilities.cancelRunOnUIThread(tickRunnable);
        if (dialog != null && dialog.isShowing()) {
            try {
                dialog.dismiss();
            } catch (Exception ignore) {
            }
        }
    }

    private String connectionText() {
        switch (ConnectionsManager.getInstance(account).getConnectionState()) {
            case ConnectionsManager.ConnectionStateWaitingForNetwork: return t("нет сети", "no network", "无网络", "لا توجد شبكة");
            case ConnectionsManager.ConnectionStateConnecting: return t("соединение с Telegram…", "connecting to Telegram…", "正在连接 Telegram…", "جارٍ الاتصال بـ Telegram…");
            case ConnectionsManager.ConnectionStateConnectingToProxy: return t("соединение с прокси…", "connecting to proxy…", "正在连接代理…", "جارٍ الاتصال بالوكيل…");
            case ConnectionsManager.ConnectionStateUpdating: return t("обновление…", "updating…", "正在更新…", "جارٍ التحديث…");
            default: return t("соединение есть, жду ответ сервера", "connected, waiting for the server", "已连接，正在等待服务器", "متصل، بانتظار الخادم");
        }
    }

    /** Whether this app's traffic goes through a VPN, the network type and the in-app proxy. */
    private String networkText() {
        String vpn = "?", net = "?";
        try {
            final android.net.ConnectivityManager cm = (android.net.ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            final android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (caps == null) {
                net = t("нет", "none", "无", "لا شيء");
                vpn = t("нет", "no", "否", "لا");
            } else {
                vpn = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ? t("да", "yes", "是", "نعم") : t("нет", "no", "否", "لا");
                net = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ? t("мобильная", "cellular", "移动网络", "خلوي") : t("другая", "other", "其他", "أخرى");
            }
        } catch (Throwable ignore) {
        }
        boolean proxy = false;
        try {
            proxy = org.telegram.messenger.MessagesController.getGlobalMainSettings().getBoolean("proxy_enabled", false);
        } catch (Throwable ignore) {
        }
        return t("Сеть: ", "Network: ", "网络： ", "الشبكة: ") + net + " · VPN " + t("для AlkuGram: ", "for AlkuGram: ", "用于 AlkuGram： ", "لـ AlkuGram: ") + vpn + " · " + t("прокси: ", "proxy: ", "代理： ", "الوكيل: ") + (proxy ? t("вкл", "on", "开", "تشغيل") : t("выкл", "off", "关", "إيقاف"));
    }

    /** Updates the waiting text every second until the QR code is shown. */
    private void tick() {
        if (!active || waitView == null || shownToken != null) {
            return;
        }
        final long seconds = (System.currentTimeMillis() - startedAt) / 1000;
        final StringBuilder sb = new StringBuilder();
        sb.append(t("Получаю код…", "Getting the code…", "正在获取代码…", "جارٍ جلب الرمز…")).append(' ').append(seconds).append(t(" с", " s", " 秒", " ث")).append('\n');
        sb.append(t("Состояние: ", "State: ", "状态： ", "الحالة: ")).append(connectionText());
        sb.append('\n').append(networkText());
        if (lastError != null) {
            sb.append('\n').append(t("Ошибка: ", "Error: ", "错误： ", "خطأ: ")).append(lastError);
        }
        if (seconds >= 8 && !gotAnswer) {
            sb.append("\n\n").append(t("Telegram не отвечает. Если выше «VPN для AlkuGram: нет» — ваш VPN не распространяется на это приложение: добавьте AlkuGram в список приложений VPN (или включите режим «для всех приложений»). Либо нажмите «Прокси» и добавьте прокси.", "Telegram does not respond. If it says “VPN for AlkuGram: no” above, your VPN does not cover this app: add AlkuGram to the VPN's app list (or use it for all apps). Or tap “Proxy” and add a proxy.", "Telegram 没有响应。若上方显示“VPN 用于 AlkuGram： 否”，则你的 VPN 未覆盖此应用：将 AlkuGram 加入 VPN 的应用列表（或对所有应用使用）。或者点按“代理”并添加代理。", "Telegram لا يستجيب. إذا ظهر أعلاه «VPN لـ AlkuGram: لا»، فإن VPN لديك لا يشمل هذا التطبيق: أضف AlkuGram إلى قائمة تطبيقات VPN (أو استخدمه لكل التطبيقات). أو اضغط «وكيل» وأضف وكيلًا."));
        }
        sb.append("\n\nAlkuGram ").append(org.telegram.messenger.BuildVars.BUILD_VERSION_STRING).append(" · api ").append(BuildVars.APP_ID == 4 ? "std" : "own");
        waitView.setText(sb);
        AndroidUtilities.runOnUIThread(tickRunnable, 1000);
    }

    private void schedulePoll() {
        AndroidUtilities.cancelRunOnUIThread(pollRunnable);
        if (active) {
            AndroidUtilities.runOnUIThread(pollRunnable, 2500);
        }
    }

    private void requestToken() {
        if (!active) {
            return;
        }
        final TLMethod_auth_exportLoginToken req = new TLMethod_auth_exportLoginToken();
        req.api_id = BuildVars.APP_ID;
        req.api_hash = BuildVars.APP_HASH;
        // Accounts already signed in on this device must not be accepted again.
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            final UserConfig config = UserConfig.getInstance(a);
            if (config.isClientActivated()) {
                req.except_ids.add(config.getClientUserId());
            }
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> onResponse(response, error)), FLAGS);
    }

    private void onResponse(TLObject response, TLRPC.TL_error error) {
        if (!active) {
            return;
        }
        gotAnswer = true;
        if (error != null) {
            lastError = error.code + " " + error.text;
            if (error.text != null && error.text.contains("SESSION_PASSWORD_NEEDED")) {
                stop();
                callback.onPasswordNeeded();
                return;
            }
            FileLog.e("AlkuGramQrLogin: " + error.code + " " + error.text);
            statusView.setText(t("Ошибка: ", "Error: ", "错误： ", "خطأ: ") + error.text);
            schedulePoll();
            return;
        }
        if (response instanceof TLGen_auth_LoginToken_loginToken) {
            final TLGen_auth_LoginToken_loginToken token = (TLGen_auth_LoginToken_loginToken) response;
            final String encoded = Base64.encodeToString(token.token, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            if (!encoded.equals(shownToken)) {
                shownToken = encoded;
                showQr("tg://login?token=" + encoded);
                qrView.setVisibility(android.view.View.VISIBLE);
                waitView.setVisibility(android.view.View.GONE);
            }
            schedulePoll();
        } else if (response instanceof TLGen_auth_LoginToken_loginTokenMigrateTo) {
            // The account lives on another DC: switch to it and import the token there.
            final TLGen_auth_LoginToken_loginTokenMigrateTo migrate = (TLGen_auth_LoginToken_loginTokenMigrateTo) response;
            migrateDc = migrate.dc_id;
            ConnectionsManager.getInstance(account).setDefaultDatacenterId(migrate.dc_id);
            final TLMethod_auth_importLoginToken req = new TLMethod_auth_importLoginToken();
            req.token = migrate.token;
            ConnectionsManager.getInstance(account).sendRequest(req, (r, e) -> AndroidUtilities.runOnUIThread(() -> onResponse(r, e)), FLAGS);
        } else if (response instanceof TLGen_auth_LoginToken_loginTokenSuccess) {
            final TLGen_auth_Authorization auth = ((TLGen_auth_LoginToken_loginTokenSuccess) response).authorization;
            if (auth instanceof TLGen_auth_Authorization_authorization) {
                stop();
                callback.onAuthorized((TLGen_auth_Authorization_authorization) auth);
            } else {
                statusView.setText(t("Этот аккаунт нужно сначала зарегистрировать по номеру телефона.", "This account has to be registered with a phone number first.", "此账号需要先用手机号注册。", "يجب تسجيل هذا الحساب برقم هاتف أولًا."));
            }
        }
    }

    private void showQr(String link) {
        try {
            final HashMap<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 0);
            final int size = dp(240);
            final Bitmap bitmap = new TelegramQRCodeWriter().encode(link, size, size, hints, null, 0.75f, 0xFFFFFFFF, 0xFF000000);
            qrView.setImageBitmap(bitmap);
        } catch (Exception e) {
            FileLog.e(e);
            statusView.setText(t("Не удалось построить QR-код", "Could not build the QR code", "无法生成 QR 码", "تعذّر إنشاء رمز QR"));
        }
    }
}
