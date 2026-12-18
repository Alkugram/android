/*
 * AlkuGram for Android — push notifications through AlkuGram's relay (iOS AlkuGramPushRelayController). Shows the
 * relay address, switches between the relay and the background connection, and each account's registration state.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AlkuGramWebPush;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class AlkuGramPushRelayActivity extends BaseFragment {

    private static final int BUTTON_URL = 1;
    private static final int BUTTON_CONNECT = 2;
    private static final int BUTTON_DISCONNECT = 3;

    private UniversalRecyclerView listView;
    private boolean inProgress;

    // Registration runs in MessagesController; poll its per-account results while the screen is open.
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (listView != null) {
                listView.adapter.update(false);
            }
            AndroidUtilities.runOnUIThread(this, 1000);
        }
    };

    public static String title() {
        return AlkuGramLang.alkuL("Пуш-уведомления", "Push Notifications", "推送通知", "الإشعارات الفورية");
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(title());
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

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.cancelRunOnUIThread(refresh);
        AndroidUtilities.runOnUIThread(refresh, 1000);
    }

    @Override
    public void onPause() {
        super.onPause();
        AndroidUtilities.cancelRunOnUIThread(refresh);
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(refresh);
        super.onFragmentDestroy();
    }

    private static String host(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return TextUtils.isEmpty(host) ? url : host;
        } catch (Throwable e) {
            return url;
        }
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(AlkuGramLang.alkuL("Ретранслятор", "Relay", "中继", "ترحيل")));
        items.add(UItem.asButton(BUTTON_URL, AlkuGramLang.alkuL("Адрес", "Address", "地址", "العنوان"), host(AlkuGramWebPush.relayUrl())));
        UItem connect = UItem.asButton(BUTTON_CONNECT, inProgress
            ? AlkuGramLang.alkuL("Переключение…", "Switching…", "正在切换…", "جارٍ التبديل…")
            : AlkuGramLang.alkuL("Через ретранслятор", "Through the relay", "通过中继", "عبر الترحيل"));
        if (!inProgress) {
            connect.accent();
        }
        items.add(connect.setEnabled(!inProgress));
        items.add(UItem.asButton(BUTTON_DISCONNECT, AlkuGramLang.alkuL("Без ретранслятора (фоновое соединение)", "Without the relay (background connection)", "不使用中继（后台连接）", "بدون المُرحّل (اتصال في الخلفية)")).setEnabled(!inProgress));
        items.add(UItem.asShadow(statusText()));
    }

    private String statusText() {
        ArrayList<String> lines = new ArrayList<>();
        if (!AlkuGramWebPush.isAvailable()) {
            lines.add(AlkuGramLang.alkuL("Эта сборка собрана с проектом Firebase от Telegram: ретранслятор не может доставлять ей пуши. Уведомления приходят через фоновое соединение.", "This build uses Telegram's Firebase project: the relay can't deliver pushes to it. Notifications come over the background connection.", "此版本使用 Telegram 的 Firebase 项目：中继无法向其推送。通知通过后台连接送达。", "هذا الإصدار يستخدم مشروع Firebase الخاص بـ Telegram: لا يستطيع المُرحّل إيصال الإشعارات إليه. تصل الإشعارات عبر الاتصال في الخلفية."));
        } else if (!AlkuGramWebPush.isEnabled()) {
            lines.add(AlkuGramLang.alkuL("Сейчас: без ретранслятора. Уведомления приходят, пока AlkuGram держит фоновое соединение.", "Now: without the relay. Notifications arrive while AlkuGram keeps its background connection.", "当前：不使用中继。AlkuGram 保持后台连接时通知才会送达。", "الآن: بدون المُرحّل. تصل الإشعارات ما دام AlkuGram يحتفظ باتصاله في الخلفية."));
        } else if (TextUtils.isEmpty(SharedConfig.pushString)) {
            if ("__FIREBASE_FAILED__".equals(SharedConfig.pushStringStatus)) {
                lines.add(AlkuGramLang.alkuL("Firebase не выдал токен: проверьте сервисы Google Play и сеть.", "Firebase gave no token: check Google Play services and the network.", "Firebase 未提供令牌：请检查 Google Play 服务和网络。", "لم يُصدر Firebase رمزًا: تحقق من خدمات Google Play والشبكة."));
            } else {
                lines.add(AlkuGramLang.alkuL("Ждём токен Firebase от сервисов Google Play…", "Waiting for the Firebase token from Google Play services…", "正在等待 Google Play 服务提供 Firebase 令牌…", "في انتظار رمز Firebase من خدمات Google Play…"));
            }
        } else {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                UserConfig userConfig = UserConfig.getInstance(a);
                if (!userConfig.isClientActivated()) {
                    continue;
                }
                TLRPC.User user = userConfig.getCurrentUser();
                String name = user != null ? org.telegram.messenger.UserObject.getFirstName(user) : String.valueOf(userConfig.getClientUserId());
                String result = AlkuGramWebPush.registrationResult(a);
                String state;
                if (result == null) {
                    state = userConfig.registeredForPush && AlkuGramWebPush.hasSubscription(a)
                        ? AlkuGramLang.alkuL("подключено", "connected", "已连接", "متصل")
                        : AlkuGramLang.alkuL("подключение…", "connecting…", "正在连接…", "جارٍ الاتصال…");
                } else if (result.isEmpty()) {
                    state = AlkuGramLang.alkuL("подключено", "connected", "已连接", "متصل");
                } else {
                    state = AlkuGramLang.alkuL("ошибка", "error", "错误", "خطأ") + " " + result;
                }
                lines.add("• " + name + ": " + state);
            }
            long time = AlkuGramWebPush.registrationResultsTime();
            if (time != 0) {
                String date = new SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(new Date(time));
                lines.add(AlkuGramLang.alkuL("Обновлено " + date, "Updated " + date, "更新于 " + date, "تم التحديث " + date));
            }
        }
        String footer = AlkuGramLang.alkuL("Telegram не может слать пуши в AlkuGram напрямую: Firebase-ключи у него есть только для своих приложений. AlkuGram подписывается на веб-пуш, как web.telegram.org, а ретранслятор пересылает уведомления в Firebase проекта AlkuGram. Содержимое зашифровано ключом, который хранится только на этом устройстве, — ретранслятор его прочитать не может. Без ретранслятора уведомления приходят только через фоновое соединение (Настройки ▸ Уведомления ▸ Фоновое соединение), это тратит больше батареи.",
            "Telegram can't push to AlkuGram directly: it only has Firebase keys for its own apps. AlkuGram subscribes to Web Push like web.telegram.org, and the relay forwards notifications to AlkuGram's Firebase project. The content is encrypted to a key stored only on this device — the relay can't read it. Without the relay notifications come only over the background connection (Settings ▸ Notifications ▸ Background Connection), which uses more battery.",
            "Telegram 无法直接向 AlkuGram 推送：它只拥有自家应用的 Firebase 密钥。AlkuGram 像 web.telegram.org 一样订阅 Web Push，中继把通知转发到 AlkuGram 的 Firebase 项目。内容使用仅存储在本设备上的密钥加密——中继无法读取。不使用中继时，通知只能通过后台连接送达（设置 ▸ 通知 ▸ 后台连接），更耗电。",
            "لا يمكن لـ Telegram الدفع إلى AlkuGram مباشرة: لديه مفاتيح Firebase لتطبيقاته فقط. يشترك AlkuGram في Web Push مثل web.telegram.org، ويُعيد المُرحّل الإشعارات إلى مشروع Firebase الخاص بـ AlkuGram. المحتوى مُشفَّر بمفتاح يُخزَّن على هذا الجهاز فقط — ولا يستطيع المُرحّل قراءته. بدون المُرحّل تصل الإشعارات عبر الاتصال في الخلفية فقط (الإعدادات ▸ الإشعارات ▸ الاتصال في الخلفية)، وهذا يستهلك بطارية أكثر.");
        if (lines.isEmpty()) {
            return footer;
        }
        return TextUtils.join("\n", lines) + "\n\n" + footer;
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (inProgress) {
            return;
        }
        if (item.id == BUTTON_URL) {
            showUrlEditor();
        } else if (item.id == BUTTON_CONNECT) {
            if (!AlkuGramWebPush.isAvailable()) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, AlkuGramLang.alkuL("В этой сборке ретранслятор недоступен", "The relay isn't available in this build", "此版本无法使用中继", "المُرحّل غير متاح في هذا الإصدار")).show();
                return;
            }
            AlkuGramWebPush.connect();
            listView.adapter.update(true);
        } else if (item.id == BUTTON_DISCONNECT) {
            inProgress = true;
            listView.adapter.update(true);
            AlkuGramWebPush.disconnect(() -> {
                inProgress = false;
                if (listView != null) {
                    listView.adapter.update(true);
                }
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, AlkuGramLang.alkuL("Уведомления теперь приходят через фоновое соединение", "Notifications now come over the background connection", "通知现在通过后台连接送达", "تصل الإشعارات الآن عبر الاتصال في الخلفية")).show();
            });
        }
    }

    private void showUrlEditor() {
        final org.telegram.ui.Components.EditTextBoldCursor field = new org.telegram.ui.Components.EditTextBoldCursor(getContext());
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(getThemedColor(Theme.key_dialogTextHint));
        field.setLineColors(getThemedColor(Theme.key_dialogInputField), getThemedColor(Theme.key_dialogInputFieldActivated), getThemedColor(Theme.key_text_RedBold));
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        field.setHint(AlkuGramWebPush.DEFAULT_RELAY_URL);
        field.setText(AlkuGramWebPush.relayUrl());
        field.setSelection(field.length());
        field.setPadding(0, 0, 0, dp(6));
        FrameLayout box = new FrameLayout(getContext());
        box.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.TOP, 24, 6, 24, 0));
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(AlkuGramLang.alkuL("Адрес ретранслятора", "Relay Address", "中继地址", "عنوان المُرحّل"));
        builder.setMessage(AlkuGramLang.alkuL("Пусто — ретранслятор AlkuGram. Свой ретранслятор должен принимать пуши по пути /push/f/… и иметь ключ Firebase проекта AlkuGram.", "Empty uses AlkuGram's relay. A relay of your own has to accept pushes at /push/f/… and hold the key of AlkuGram's Firebase project.", "留空则使用 AlkuGram 的中继。自建中继需要在 /push/f/… 路径接收推送，并持有 AlkuGram Firebase 项目的密钥。", "الفارغ يستخدم مُرحّل AlkuGram. يجب أن يستقبل المُرحّل الخاص بك الإشعارات على المسار ‎/push/f/…‎ وأن يملك مفتاح مشروع Firebase الخاص بـ AlkuGram."));
        builder.setView(box);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (d, w) -> {
            String value = field.getText().toString().trim();
            if (!value.isEmpty() && (!value.startsWith("https://") || Uri.parse(value).getHost() == null)) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.error, AlkuGramLang.alkuL("Введите адрес ретранслятора, начиная с https://", "Enter the relay address starting with https://", "请输入以 https:// 开头的中继地址", "أدخل عنوان المرحّل بدءًا من https://")).show();
                return;
            }
            String before = AlkuGramWebPush.relayUrl();
            AlkuGramWebPush.setRelayUrl(value);
            // A new address takes effect when the accounts register again with it.
            if (!before.equals(AlkuGramWebPush.relayUrl()) && AlkuGramWebPush.isEnabled() && AlkuGramWebPush.isAvailable()) {
                AlkuGramWebPush.connect();
            }
            if (listView != null) {
                listView.adapter.update(true);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }
}
