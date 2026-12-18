/*
 * AlkuGram for Android — "Админка": usage statistics from the AlkuGram shop server (iOS AlkuGramAdminController).
 * Shown only to @alkury; the real protection is the ALKUGRAM_ADMIN_KEY on the server, stored here on the device.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramShopApi;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.EditTextCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;

import org.telegram.tgnet.tl.TL_stats;
import org.telegram.ui.StatisticActivity;

public class AlkuGramStatsActivity extends BaseFragment {

    private static final int BUTTON_LOGIN = 1;
    private static final int BUTTON_REFRESH = 2;
    private static final int BUTTON_RESET = 3;
    private static final int BUTTON_FRAGMENT_USDT = 4;
    private static final int BUTTON_PUBLISH = 5;
    private static final int BUTTON_SENDAS_SWITCH = 6;
    private static final int BUTTON_SENDAS_SAVE = 7;
    private static final int BUTTON_CRASH = 1000;

    private UniversalRecyclerView listView;
    private EditTextCell keyEdit;
    private EditTextCell releaseUrlEdit;
    private EditTextCell releaseNotesEdit;
    private JSONObject summary;
    private String error;
    private boolean loading;
    /** null — not loaded (older server); true — USDT, false — TON. */
    private Boolean fragmentUsdt;
    private JSONObject release;
    /** The "write as other accounts" subscription (iOS AdminState.sendAs*): null — the service has none. */
    private Boolean sendAsEnabled;
    private long sendAsSavedPrice;
    private boolean sendAsLinkReady;
    private boolean sendAsSaving;
    private EditTextCell sendAsPriceEdit;
    private JSONArray crashes;
    private int crashesTotalWeek;
    private boolean publishing;
    /** Telegram's statistics charts over the days of the summary; kept between list rebuilds (the cell finds them by identity). */
    private StatisticActivity.ChartViewData activityChart;
    private StatisticActivity.ChartViewData platformChart;

    /** Whether the current account has the username @alkury (main or collectible). */
    public static boolean isAdminAccount(int account) {
        final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null) {
            return false;
        }
        if ("alkury".equalsIgnoreCase(user.username)) {
            return true;
        }
        if (user.usernames != null) {
            for (TLRPC.TL_username u : user.usernames) {
                if (u != null && "alkury".equalsIgnoreCase(u.username)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String adminKey() {
        return AlkuGramConfig.getPreferences().getString(AlkuGramConfig.KEY_ADMIN_KEY, "");
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(alkuL("Админка", "Admin", "管理", "الإدارة"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        keyEdit = new EditTextCell(context, alkuL("ALKUGRAM_ADMIN_KEY с сервера", "ALKUGRAM_ADMIN_KEY from the server", "来自服务器的 ALKUGRAM_ADMIN_KEY", "ALKUGRAM_ADMIN_KEY من الخادم"), false, false, -1, resourceProvider);
        keyEdit.editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyEdit.editText.setSingleLine(true);

        releaseUrlEdit = new EditTextCell(context, "https://…/AlkuGram.apk", false, false, -1, resourceProvider) {
            @Override
            protected void onTextChanged(CharSequence newText) {
                super.onTextChanged(newText);
                AlkuGramConfig.getPreferences().edit().putString("alkugram.admin.releaseUrlAndroid", newText.toString().trim()).apply();
            }
        };
        releaseUrlEdit.editText.setSingleLine(true);
        releaseUrlEdit.setText(AlkuGramConfig.getPreferences().getString("alkugram.admin.releaseUrlAndroid", ""));
        sendAsPriceEdit = new EditTextCell(context, "100", false, false, 5, resourceProvider) {
            @Override
            protected void onTextChanged(CharSequence newText) {
                super.onTextChanged(newText);
                update();
            }
        };
        sendAsPriceEdit.editText.setInputType(InputType.TYPE_CLASS_NUMBER);
        sendAsPriceEdit.editText.setSingleLine(true);
        releaseNotesEdit = new EditTextCell(context, alkuL("Что нового — коротко", "What's new — short", "更新内容 — 简短", "ما الجديد — مختصر"), true, false, -1, resourceProvider);

        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);

        if (!TextUtils.isEmpty(adminKey())) {
            load();
        }
        return fragmentView = contentView;
    }

    private void update() {
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    private HashMap<String, String> adminHeaders() {
        final HashMap<String, String> headers = new HashMap<>();
        headers.put("X-Admin-Key", adminKey());
        return headers;
    }

    private String errorText(String err, int code) {
        return code == 403 ? alkuL("Неверный ключ", "Wrong key", "密钥错误", "مفتاح خاطئ") : err;
    }

    private void load() {
        final String key = adminKey();
        if (TextUtils.isEmpty(key) || loading) {
            return;
        }
        loading = true;
        error = null;
        update();
        AlkuGramShopApi.get("/v1/stats/summary", adminHeaders(), (result, err, code) -> {
            loading = false;
            if (err != null) {
                error = errorText(err, code);
            } else {
                summary = result;
                error = null;
                buildCharts();
            }
            update();
        });
        // Optional parts: an older server without these endpoints just leaves the sections out.
        AlkuGramShopApi.get("/v1/admin/settings", adminHeaders(), (result, err, code) -> {
            if (result != null) {
                fragmentUsdt = !"ton".equals(result.optString("fragment_currency"));
                applySendAsSettings(result);
                update();
            }
        });
        AlkuGramShopApi.get("/v1/app/latest?platform=" + org.telegram.messenger.AlkuGramUpdateChecker.PLATFORM, null, (result, err, code) -> {
            if (result != null && org.telegram.messenger.AlkuGramUpdateChecker.PLATFORM.equals(result.optString("platform"))) {
                release = result;
                update();
            }
        });
        AlkuGramShopApi.get("/v1/admin/crashes", adminHeaders(), (result, err, code) -> {
            if (result != null) {
                crashes = result.optJSONArray("groups");
                if (crashes == null) {
                    crashes = new JSONArray();
                }
                crashesTotalWeek = result.optInt("total_week");
                update();
            }
        });
    }

    private void setFragmentUsdt(boolean usdt) {
        final Boolean previous = fragmentUsdt;
        fragmentUsdt = usdt;
        update();
        try {
            final JSONObject body = new JSONObject();
            body.put("fragment_currency", usdt ? "usdt_ton" : "ton");
            AlkuGramShopApi.request("POST", "/v1/admin/settings", body, adminHeaders(), (result, err, code) -> {
                if (result != null) {
                    fragmentUsdt = !"ton".equals(result.optString("fragment_currency"));
                } else {
                    fragmentUsdt = previous;
                    error = errorText(err, code);
                }
                update();
            });
        } catch (Exception ignore) {
        }
    }

    private void publishRelease() {
        final String url = releaseUrlEdit.editText.getText().toString().trim();
        if (publishing || !url.startsWith("http")) {
            return;
        }
        publishing = true;
        update();
        try {
            final JSONObject body = new JSONObject();
            body.put("platform", org.telegram.messenger.AlkuGramUpdateChecker.PLATFORM);
            body.put("build", org.telegram.messenger.BuildConfig.ALKUGRAM_BUILD);
            body.put("version", org.telegram.messenger.BuildVars.BUILD_VERSION_STRING);
            body.put("url", url);
            body.put("notes", releaseNotesEdit.editText.getText().toString().trim());
            AlkuGramShopApi.request("POST", "/v1/admin/release", body, adminHeaders(), (result, err, code) -> {
                publishing = false;
                if (result != null) {
                    release = result;
                    error = null;
                } else {
                    error = errorText(err, code);
                }
                update();
            });
        } catch (Exception e) {
            publishing = false;
            update();
        }
    }

    private void openCrash(int index) {
        final JSONObject item = crashes != null ? crashes.optJSONObject(index) : null;
        if (item == null || getParentActivity() == null) {
            return;
        }
        final String kind = item.optString("kind", "?");
        final String reason = item.optString("reason", "");
        final String stack = item.optString("stack", "");
        final String lastBuild = String.valueOf(item.optInt("last_build"));
        final String device = item.optString("device", "");
        final String full = kind + "\n" + reason + "\nbuild " + lastBuild + " · " + device + " · " + item.optString("os", "") + "\n\n" + stack;
        final String[] lines = stack.split("\n");
        final StringBuilder preview = new StringBuilder();
        for (int i = 0; i < Math.min(12, lines.length); i++) {
            preview.append(lines[i]).append('\n');
        }
        final org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity(), resourceProvider);
        builder.setTitle(kind);
        // The OS says which client crashed: iOS and Android build numbers overlap.
        builder.setMessage(reason + "\n" + alkuL("Сборка ", "Build ", "构建 ", "البناء ") + lastBuild + " · " + item.optString("os", "") + " · " + device + "\n\n" + preview);
        builder.setPositiveButton(alkuL("Скопировать", "Copy", "复制", "نسخ"), (d, w) -> org.telegram.messenger.AndroidUtilities.addToClipboard(full));
        builder.setNeutralButton(alkuL("Исправлено", "Resolved", "已解决", "تم الحل"), (d, w) -> {
            try {
                final JSONObject body = new JSONObject();
                body.put("signature", item.optString("signature"));
                AlkuGramShopApi.request("POST", "/v1/admin/crashes/resolve", body, adminHeaders(), (result, err, code) -> load());
            } catch (Exception ignore) {
            }
        });
        builder.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Close), null);
        showDialog(builder.create());
    }

    // region charts (iOS AlkuGramStats adminDays / adminChartJson)

    private static final class Day {
        long time;
        int active, added;
        final HashMap<String, Integer> platforms = new HashMap<>();
    }

    /** The days of {@code series} (a longer history, from a server that has it) or else {@code daily}, oldest first, gaps as zeros. */
    private static ArrayList<Day> days(JSONObject s) {
        JSONArray raw = s.optJSONArray("series");
        if (raw == null || raw.length() == 0) raw = s.optJSONArray("daily");
        final ArrayList<Day> result = new ArrayList<>();
        if (raw == null) return result;
        final SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        final TreeMap<Long, Day> byTime = new TreeMap<>();
        for (int i = 0; i < raw.length(); i++) {
            final JSONObject o = raw.optJSONObject(i);
            if (o == null) continue;
            try {
                final Date date = format.parse(o.optString("day", ""));
                if (date == null) continue;
                final Day day = new Day();
                day.time = date.getTime();
                day.active = o.optInt("active");
                day.added = o.optInt("new");
                final JSONObject platforms = o.optJSONObject("platforms");
                if (platforms != null) {
                    final java.util.Iterator<String> keys = platforms.keys();
                    while (keys.hasNext()) {
                        final String k = keys.next();
                        day.platforms.put(k, platforms.optInt(k));
                    }
                }
                byTime.put(day.time, day);
            } catch (Exception ignore) {
            }
        }
        if (byTime.isEmpty()) return result;
        for (long t = byTime.firstKey(); t <= byTime.lastKey(); t += 86400_000L) {
            Day day = byTime.get(t);
            if (day == null) {
                day = new Day();
                day.time = t;
            }
            result.add(day);
        }
        return result;
    }

    private interface DayValue {
        int of(Day day);
    }

    /** Telegram's statistics chart JSON (the format channel stats graphs come in): a line per series over the days. */
    private static StatisticActivity.ChartViewData chart(String title, ArrayList<Day> days, String[] names, String[] colors, DayValue[] values) {
        if (days.size() < 2) return null;
        try {
            final JSONArray columns = new JSONArray();
            final JSONArray x = new JSONArray().put("x");
            for (Day d : days) x.put(d.time);
            columns.put(x);
            final JSONObject types = new JSONObject().put("x", "x");
            final JSONObject namesJson = new JSONObject();
            final JSONObject colorsJson = new JSONObject();
            for (int i = 0; i < names.length; i++) {
                final String id = "y" + i;
                final JSONArray column = new JSONArray().put(id);
                for (Day d : days) column.put(values[i].of(d));
                columns.put(column);
                types.put(id, "line");
                namesJson.put(id, names[i]);
                colorsJson.put(id, colors[i]);
            }
            final TL_stats.TL_statsGraph graph = new TL_stats.TL_statsGraph();
            graph.json = new TLRPC.TL_dataJSON();
            graph.json.data = new JSONObject().put("columns", columns).put("types", types).put("names", namesJson).put("colors", colorsJson).toString();
            return StatisticActivity.createViewData(graph, title, 0);
        } catch (Exception e) {
            return null;
        }
    }

    private void buildCharts() {
        activityChart = null;
        platformChart = null;
        if (summary == null) return;
        final ArrayList<Day> days = days(summary);
        activityChart = chart(alkuL("Активность по дням (UTC)", "Activity by day (UTC)", "按日活跃（UTC）", "النشاط حسب اليوم (UTC)"), days,
            new String[]{alkuL("Активные", "Active", "活跃", "نشط"), alkuL("Новые", "New", "新", "جديد")},
            new String[]{"#3497ED", "#4BD964"},
            new DayValue[]{d -> d.active, d -> d.added});
        final TreeSet<String> platforms = new TreeSet<>();
        for (Day d : days) platforms.addAll(d.platforms.keySet());
        if (platforms.size() >= 2) {
            final String[] keys = platforms.toArray(new String[0]);
            final String[] names = new String[keys.length], colors = new String[keys.length];
            final DayValue[] values = new DayValue[keys.length];
            final String[] palette = {"#3497ED", "#4BD964", "#F5A623", "#FE3C30"};
            for (int i = 0; i < keys.length; i++) {
                final String k = keys[i];
                names[i] = "ios".equalsIgnoreCase(k) ? "iOS" : ("android".equalsIgnoreCase(k) ? "Android" : k);
                colors[i] = palette[i % palette.length];
                values[i] = d -> {
                    final Integer v = d.platforms.get(k);
                    return v != null ? v : 0;
                };
            }
            platformChart = chart(alkuL("Активные по платформам", "Active by platform", "按平台的活跃用户", "النشطون حسب المنصة"), days, names, colors, values);
        }
    }

    /** "12%" of {@code part} in {@code whole}, or null when there is nothing to divide by. */
    private static String percent(int part, int whole) {
        if (whole <= 0) return null;
        final double value = part * 100.0 / whole;
        return value >= 10 || value == 0 ? Math.round(value) + "%" : String.format(Locale.US, "%.1f%%", value);
    }

    private static String withShare(int value, int whole) {
        final String p = percent(value, whole);
        return p != null && value != whole ? alkuL(value + " · " + p + " от всех", value + " · " + p + " of all", value + " · " + p + " / 全部", value + " · " + p + " من الكل") : String.valueOf(value);
    }

    // endregion

    private static void addRow(ArrayList<UItem> items, String title, Object value) {
        items.add(UItem.asButton(0, title, String.valueOf(value)));
    }

    private static void addBreakdown(ArrayList<UItem> items, String header, JSONArray arr, String prefix, int activeWeek) {
        if (arr == null || arr.length() == 0) {
            return;
        }
        items.add(UItem.asHeader(header));
        for (int i = 0; i < arr.length(); i++) {
            final JSONObject o = arr.optJSONObject(i);
            if (o != null) {
                final int count = o.optInt("count");
                final String p = percent(count, activeWeek);
                addRow(items, prefix + o.optString("value", "—"), p != null ? count + " · " + p : String.valueOf(count));
            }
        }
        items.add(UItem.asShadow(null));
    }

    /** The send-as-account subscription's part of /v1/admin/settings (absent on a service without it: the section stays hidden). */
    private void applySendAsSettings(JSONObject settings) {
        if (settings == null || !settings.has("sendas_enabled")) {
            return;
        }
        sendAsEnabled = settings.optBoolean("sendas_enabled");
        sendAsSavedPrice = settings.optLong("sendas_price", 0);
        final String link = settings.optString("sendas_link", "");
        sendAsLinkReady = !TextUtils.isEmpty(link) && !"null".equals(link);
        if (sendAsPriceEdit != null) {
            sendAsPriceEdit.setText(sendAsSavedPrice > 0 ? String.valueOf(sendAsSavedPrice) : "");
        }
    }

    private long sendAsPriceInput() {
        if (sendAsPriceEdit == null) {
            return 0;
        }
        try {
            return Long.parseLong(sendAsPriceEdit.editText.getText().toString().replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private void postSendAsSettings(JSONObject body) {
        if (TextUtils.isEmpty(adminKey())) {
            return;
        }
        sendAsSaving = true;
        update();
        AlkuGramShopApi.request("POST", "/v1/admin/settings", body, adminHeaders(), (result, err, code) -> {
            sendAsSaving = false;
            if (result != null) {
                error = null;
                applySendAsSettings(result);
                update();
            } else {
                error = errorText(err, code);
                update();
                load();
            }
        });
    }

    private void setSendAsEnabled(boolean enabled) {
        sendAsEnabled = enabled;
        update();
        try {
            final JSONObject body = new JSONObject();
            body.put("sendas_enabled", enabled);
            postSendAsSettings(body);
        } catch (Exception ignore) {
        }
    }

    private void saveSendAsPrice() {
        final long price = sendAsPriceInput();
        if (price < 1 || price > 10000) {
            return;
        }
        try {
            final JSONObject body = new JSONObject();
            body.put("sendas_price", price);
            postSendAsSettings(body);
        } catch (Exception ignore) {
        }
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (TextUtils.isEmpty(adminKey())) {
            items.add(UItem.asHeader(alkuL("КЛЮЧ АДМИНИСТРАТОРА", "ADMIN KEY", "管理员密钥", "مفتاح المشرف")));
            items.add(UItem.asCustom(keyEdit));
            items.add(UItem.asButton(BUTTON_LOGIN, alkuL("Войти", "Log In", "登录", "تسجيل الدخول")).accent());
            items.add(UItem.asShadow(alkuL("Тот же ключ, что в переменной ALKUGRAM_ADMIN_KEY у сервиса магазина на сервере. Хранится только на этом устройстве.", "The same key as ALKUGRAM_ADMIN_KEY of the shop service on the server. Stored only on this device.", "与服务器商店服务中的 ALKUGRAM_ADMIN_KEY 相同。仅保存在本设备。", "نفس مفتاح ALKUGRAM_ADMIN_KEY لخدمة المتجر على الخادم. يُخزَّن على هذا الجهاز فقط.")));
            return;
        }
        if (fragmentUsdt != null) {
            items.add(UItem.asHeader(alkuL("ОПЛАТА FRAGMENT", "FRAGMENT PAYMENT", "Fragment 付款", "دفع Fragment")));
            final UItem usdt = UItem.asCheck(BUTTON_FRAGMENT_USDT, "USDT").setChecked(fragmentUsdt);
            usdt.subtext = alkuL("Выключено — звёзды уходят за TON", "Off — stars are paid in TON", "关闭 — 使用 TON 支付星星", "إيقاف — تُدفع النجوم بـ TON");
            items.add(usdt);
            items.add(UItem.asShadow(alkuL("Чем магазин платит Fragment при выдаче звёзд. USDT — это jetton на TON: на кошельке должен быть USDT и немного TON на комиссию сети.", "How the shop pays Fragment when delivering stars. USDT is a jetton on TON: the wallet needs USDT plus a little TON for the network fee.", "商店发放星星时如何向 Fragment 付款。USDT 是 TON 上的 jetton：钱包需有 USDT 及少量 TON 作为网络手续费。", "كيف يدفع المتجر لـ Fragment عند تسليم النجوم. USDT jetton على TON: يحتاج المحفظة USDT وقليل TON لرسوم الشبكة.")));
        }

        if (sendAsEnabled != null) {
            items.add(UItem.asHeader(alkuL("ПОДПИСКА: ПИСАТЬ ОТ АККАУНТОВ", "SUBSCRIPTION: WRITE AS ACCOUNTS", "订阅：以其他账号发言", "الاشتراك: الكتابة بالحسابات")));
            items.add(UItem.asCheck(BUTTON_SENDAS_SWITCH, alkuL("Продавать подписку", "Sell the subscription", "出售订阅", "بيع الاشتراك")).setChecked(sendAsEnabled));
            items.add(UItem.asCustom(sendAsPriceEdit));
            final long price = sendAsPriceInput();
            final UItem save = UItem.asButton(BUTTON_SENDAS_SAVE, alkuL("Сохранить цену", "Save the price", "保存价格", "حفظ السعر")).accent();
            save.enabled = !sendAsSaving && price >= 1 && price <= 10000 && price != sendAsSavedPrice;
            items.add(save);
            final String status;
            if (!sendAsEnabled) {
                status = alkuL("Выключено: в меню «Написать от имени…» другие аккаунты с замком, подписку не купить.", "Off: other accounts show locked in “Send message as…”, and the subscription cannot be bought.", "关闭：其他账号在「以…身份发送」中显示为锁定，无法购买订阅。", "إيقاف: تظهر الحسابات الأخرى مقفلة ولا يمكن شراء الاشتراك.");
            } else if (sendAsLinkReady) {
                status = alkuL("Продаётся: " + sendAsSavedPrice + " ⭐ за 30 дней.", "On sale: " + sendAsSavedPrice + " ⭐ per 30 days.", "在售：每 30 天 " + sendAsSavedPrice + " ⭐。", "معروض: " + sendAsSavedPrice + " ⭐ لكل 30 يوماً.");
            } else {
                status = alkuL("Ссылка на оплату не создана: проверьте токен бота у сервиса.", "No payment link: check the bot token of the service.", "未生成付款链接：请检查服务的机器人令牌。", "لا يوجد رابط دفع: تحقق من رمز البوت.");
            }
            items.add(UItem.asShadow(status + "\n\n" + alkuL("Подписка за звёзды через @AlkuHelperbot, продлевается сама каждые 30 дней (другой период Telegram не разрешает), от 1 до 10 000 ⭐. Новая цена действует для новых подписок, старые продлеваются по своей.", "A Stars subscription through @AlkuHelperbot, renewed every 30 days (Telegram allows no other period), 1 to 10,000 ⭐. A new price applies to new subscriptions; existing ones renew at theirs.", "通过 @AlkuHelperbot 的星星订阅，每 30 天自动续订（Telegram 不允许其他周期），1 至 10000 ⭐。新价格仅适用于新订阅。", "اشتراك بالنجوم عبر @AlkuHelperbot يتجدد كل 30 يوماً (لا يسمح Telegram بمدة أخرى)، من 1 إلى 10000 ⭐. السعر الجديد للاشتراكات الجديدة فقط.")));
        }

        items.add(UItem.asHeader(alkuL("ОБНОВЛЕНИЕ ANDROID", "ANDROID UPDATE", "Android 更新", "تحديث Android")));
        final int publishedBuild = release != null ? release.optInt("build", 0) : 0;
        items.add(UItem.asButton(0, alkuL("Опубликовано у пользователей", "Published to users", "已向用户发布", "نُشر للمستخدمين"), publishedBuild > 0 ? alkuL("сборка " + publishedBuild, "build " + publishedBuild, "版本 " + publishedBuild, "النسخة " + publishedBuild) : alkuL("ничего", "nothing", "无", "لا شيء")));
        items.add(UItem.asCustom(releaseUrlEdit));
        items.add(UItem.asCustom(releaseNotesEdit));
        final int currentBuild = org.telegram.messenger.BuildConfig.ALKUGRAM_BUILD;
        final UItem publish = UItem.asButton(BUTTON_PUBLISH, publishing ? alkuL("Публикуем…", "Publishing…", "正在发布…", "جارٍ النشر…") : alkuL("Опубликовать сборку " + currentBuild, "Publish build " + currentBuild, "发布版本 " + currentBuild, "نشر النسخة " + currentBuild)).accent();
        publish.enabled = !publishing;
        items.add(publish);
        items.add(UItem.asShadow(alkuL("У кого стоит Android-сборка старше опубликованной, AlkuGram покажет «Доступно обновление» с этой ссылкой и текстом. Файл можно загрузить на https://push.alkugram.lol/shop/admin — сайт отдаст ссылку на скачивание. iOS-сборка публикуется отдельно, из iOS-клиента.", "Anyone on an older Android build sees “Update available” with this link and text. Upload the file at https://push.alkugram.lol/shop/admin — the site gives you a download link. The iOS build is published separately, from the iOS app.", "使用较旧 Android 版本的用户会看到“有可用更新”，以及此链接和文字。把文件上传到 https://push.alkugram.lol/shop/admin — 网站会给出下载链接。iOS 版本单独发布，通过 iOS 应用发布。", "يرى من يستخدم إصدار Android أقدم «يتوفر تحديث» مع هذا الرابط والنص. ارفع الملف على https://push.alkugram.lol/shop/admin — يعطيك الموقع رابط تنزيل. يُنشر إصدار iOS بشكل منفصل، من تطبيق iOS.")));

        if (crashes != null) {
            items.add(UItem.asHeader(alkuL("КРАШИ (30 ДНЕЙ)", "CRASHES (30 DAYS)", "崩溃（30 天）", "الأعطال (30 يوماً)")));
            for (int i = 0; i < crashes.length(); i++) {
                final JSONObject item = crashes.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                final String kind = item.optString("kind", "?");
                final String reason = item.optString("reason", "").split("\n")[0];
                String title = reason.isEmpty() ? kind : kind + " · " + reason;
                if (title.length() > 60) {
                    title = title.substring(0, 60);
                }
                items.add(UItem.asButton(BUTTON_CRASH + i, title, alkuL("×" + item.optInt("count") + " · " + item.optInt("installs") + " уст.", "×" + item.optInt("count") + " · " + item.optInt("installs") + " dev.", "×" + item.optInt("count") + " · " + item.optInt("installs") + " 台", "×" + item.optInt("count") + " · " + item.optInt("installs") + " جهاز")));
            }
            items.add(UItem.asShadow(crashes.length() == 0 ? alkuL("Крашей нет 🎉", "No crashes 🎉", "无崩溃 🎉", "لا أعطال 🎉")
                : alkuL("За 7 дней: " + crashesTotalWeek + ". Одинаковые падения собраны в одну строку; нажмите, чтобы посмотреть стек.", "Last 7 days: " + crashesTotalWeek + ". Identical crashes are grouped; tap one to see the stack.", "近 7 天：" + crashesTotalWeek + "。相同崩溃已合并为一行；点按可查看堆栈。", "خلال 7 أيام: " + crashesTotalWeek + ". الأعطال المتطابقة مجموعة في سطر؛ اضغط لرؤية التتبع.")));
        }

        if (error != null) {
            items.add(UItem.asHeader(alkuL("ОШИБКА", "ERROR", "错误", "خطأ")));
            items.add(UItem.asShadow("❌ " + error));
        }
        final JSONObject s = summary;
        if (s != null) {
            final int total = s.optInt("total"), activeDay = s.optInt("active_day"), activeWeek = s.optInt("active_week"), activeMonth = s.optInt("active_month");
            final int accountsWeek = s.optInt("accounts_week");
            final ArrayList<Day> days = days(s);
            items.add(UItem.asHeader(alkuL("ПОЛЬЗОВАТЕЛИ", "USERS", "用户", "المستخدمون")));
            addRow(items, alkuL("Всего установок", "Total installs", "安装总数", "إجمالي التثبيتات"), total);
            addRow(items, alkuL("Активны за 24 часа", "Active in 24 hours", "24 小时内活跃", "نشط خلال 24 ساعة"), withShare(activeDay, total));
            addRow(items, alkuL("Активны за 7 дней", "Active in 7 days", "7 天内活跃", "نشط خلال 7 أيام"), withShare(activeWeek, total));
            addRow(items, alkuL("Активны за 30 дней", "Active in 30 days", "30 天内活跃", "نشط خلال 30 يوماً"), withShare(activeMonth, total));
            addRow(items, alkuL("Новые за 24 часа", "New in 24 hours", "24 小时内新增", "جديد خلال 24 ساعة"), "+" + s.optInt("new_today"));
            addRow(items, alkuL("Новые за 7 дней", "New in 7 days", "7 天内新增", "جديد خلال 7 أيام"), "+" + s.optInt("new_week"));
            addRow(items, alkuL("Аккаунтов у активных за 7 дней", "Accounts of users active in 7 days", "7 天内活跃用户的账号", "حسابات المستخدمين النشطين خلال 7 أيام"), activeWeek > 0
                ? alkuL(accountsWeek + " · ~" + String.format(Locale.US, "%.1f", accountsWeek / (double) activeWeek) + " на устройство", accountsWeek + " · ~" + String.format(Locale.US, "%.1f", accountsWeek / (double) activeWeek) + " per device", accountsWeek + " · ~" + String.format(Locale.US, "%.1f", accountsWeek / (double) activeWeek) + " / 每台设备", accountsWeek + " · ~" + String.format(Locale.US, "%.1f", accountsWeek / (double) activeWeek) + " لكل جهاز")
                : String.valueOf(accountsWeek));
            final String stickiness = percent(activeDay, activeMonth);
            if (stickiness != null) {
                addRow(items, alkuL("Возвращаются каждый день (DAU/MAU)", "Come back daily (DAU/MAU)", "每日回访（DAU/MAU）", "يعودون يومياً (DAU/MAU)"), stickiness);
            }
            if (days.size() >= 2) {
                final Day today = days.get(days.size() - 1), yesterday = days.get(days.size() - 2);
                final int delta = today.active - yesterday.active;
                addRow(items, alkuL("Сегодня против вчера (UTC)", "Today vs yesterday (UTC)", "今天对比昨天（UTC）", "اليوم مقابل أمس (UTC)"), today.active + " / " + yesterday.active + " · " + (delta >= 0 ? "▲ +" : "▼ ") + delta);
            }
            items.add(UItem.asShadow(alkuL("Установка — одно устройство с AlkuGram, переустановка не считается новой. Активный — открыл приложение; отметка уходит не чаще раза в 3 часа. DAU/MAU — какая доля тех, кто заходил за месяц, заходит каждый день. Статистика общая для iOS и Android.", "An install is one device with AlkuGram; a reinstall doesn't count as new. Active means the app was opened; a mark is sent at most every 3 hours. DAU/MAU is the share of the month's users who open the app daily. The stats cover iOS and Android together.", "一次安装是一台装有 AlkuGram 的设备；重新安装不算新安装。活跃指打开了应用；标记最多每 3 小时发送一次。DAU/MAU 是当月用户中每天打开应用的占比。统计把 iOS 和 Android 合并计算。", "التثبيت هو جهاز واحد عليه AlkuGram؛ وإعادة التثبيت لا تُحسب كتثبيت جديد. نشط يعني أن التطبيق فُتح؛ وتُرسل العلامة مرة كل 3 ساعات على الأكثر. DAU/MAU هي نسبة مستخدمي الشهر الذين يفتحون التطبيق يومياً. تغطي الإحصاءات iOS وAndroid معاً.")));

            if (activityChart != null) {
                items.add(UItem.asChart(0, 0, activityChart));
                Day peak = null;
                int added = 0;
                for (Day d : days) {
                    if (peak == null || d.active > peak.active) peak = d;
                    added += d.added;
                }
                String footer = alkuL("Активные — сколько устройств открыли AlkuGram за день, новые — сколько поставили его впервые. Внизу — весь период: потяните рамку, чтобы выбрать отрезок; нажмите на график, чтобы увидеть день.", "Active is how many devices opened AlkuGram that day, new is how many installed it for the first time. Below is the whole period: drag the frame to pick a range; tap the chart to see a day.", "活跃为当日打开 AlkuGram 的设备数，新增为首次安装数。下方为整个时段：拖动框选范围；点按图表查看某一天。", "النشط عدد الأجهزة التي فتحت AlkuGram ذلك اليوم، والجديد من ثبّت لأول مرة. أدناه الفترة كاملة: اسحب الإطار لاختيار نطاق؛ انقر الرسم ليوم.");
                if (peak != null && peak.active > 0) {
                    final SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                    format.setTimeZone(TimeZone.getTimeZone("UTC"));
                    final String peakDay = format.format(new Date(peak.time));
                    footer += alkuL("\n\nЗа " + days.size() + " дн.: пик " + peak.active + " активных (" + peakDay + "), новых всего +" + added + ".",
                        "\n\nOver " + days.size() + " days: peak of " + peak.active + " active (" + peakDay + "), +" + added + " new in all.",
                        "\n\n" + days.size() + " 天：峰值 " + peak.active + " 活跃（" + peakDay + "），新增共 +" + added + "。",
                        "\n\nخلال " + days.size() + " أيام: الذروة " + peak.active + " نشطًا (" + peakDay + ")، والجدد +" + added + ".");
                }
                items.add(UItem.asShadow(footer));
            }
            if (platformChart != null) {
                items.add(UItem.asChart(0, 0, platformChart));
                items.add(UItem.asShadow(null));
            }
            addBreakdown(items, alkuL("ПЛАТФОРМЫ (АКТИВНЫЕ ЗА 7 ДНЕЙ)", "PLATFORMS (ACTIVE IN 7 DAYS)", "平台（7 天内活跃）", "المنصات (نشطة خلال 7 أيام)"), s.optJSONArray("platforms"), "", activeWeek);
            addBreakdown(items, alkuL("СБОРКИ (АКТИВНЫЕ ЗА 7 ДНЕЙ)", "BUILDS (ACTIVE IN 7 DAYS)", "构建版本（7 天内活跃）", "البناءات (نشطة خلال 7 أيام)"), s.optJSONArray("versions"), alkuL("Сборка ", "Build ", "构建 ", "البناء "), activeWeek);
            addBreakdown(items, alkuL("УСТРОЙСТВА (АКТИВНЫЕ ЗА 7 ДНЕЙ)", "DEVICES (ACTIVE IN 7 DAYS)", "设备（7 天内活跃）", "الأجهزة (نشطة خلال 7 أيام)"), s.optJSONArray("devices"), "", activeWeek);
            addBreakdown(items, alkuL("ВЕРСИИ ОС (АКТИВНЫЕ ЗА 7 ДНЕЙ)", "OS VERSIONS (ACTIVE IN 7 DAYS)", "操作系统版本（7 天内活跃）", "إصدارات نظام التشغيل (نشط خلال 7 أيام)"), s.optJSONArray("os"), "", activeWeek);
            addBreakdown(items, alkuL("ЯЗЫК (АКТИВНЫЕ ЗА 7 ДНЕЙ)", "LANGUAGE (ACTIVE IN 7 DAYS)", "语言（7 天内活跃）", "اللغة (نشط خلال 7 أيام)"), s.optJSONArray("langs"), "", activeWeek);
        }
        final UItem refresh = UItem.asButton(BUTTON_REFRESH, loading ? alkuL("Загрузка…", "Loading…", "加载中…", "جارٍ التحميل…") : alkuL("Обновить", "Refresh", "刷新", "تحديث")).accent();
        refresh.enabled = !loading;
        items.add(refresh);
        items.add(UItem.asButton(BUTTON_RESET, alkuL("Сбросить ключ", "Reset Key", "重置密钥", "إعادة تعيين المفتاح")).red());
        items.add(UItem.asShadow(null));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id >= BUTTON_CRASH) {
            openCrash(item.id - BUTTON_CRASH);
            return;
        }
        switch (item.id) {
            case BUTTON_LOGIN: {
                final String key = keyEdit.editText.getText().toString().trim();
                if (TextUtils.isEmpty(key)) {
                    return;
                }
                AlkuGramConfig.getPreferences().edit().putString(AlkuGramConfig.KEY_ADMIN_KEY, key).apply();
                org.telegram.messenger.AndroidUtilities.hideKeyboard(keyEdit.editText);
                keyEdit.editText.setText("");
                load();
                break;
            }
            case BUTTON_FRAGMENT_USDT:
                if (fragmentUsdt != null) {
                    setFragmentUsdt(!fragmentUsdt);
                }
                break;
            case BUTTON_PUBLISH:
                publishRelease();
                break;
            case BUTTON_SENDAS_SWITCH:
                if (sendAsEnabled != null && !sendAsSaving) {
                    setSendAsEnabled(!sendAsEnabled);
                }
                break;
            case BUTTON_SENDAS_SAVE:
                if (!sendAsSaving) {
                    saveSendAsPrice();
                }
                break;
            case BUTTON_REFRESH:
                if (!loading) {
                    load();
                }
                break;
            case BUTTON_RESET:
                AlkuGramConfig.getPreferences().edit().remove(AlkuGramConfig.KEY_ADMIN_KEY).apply();
                summary = null;
                activityChart = null;
                platformChart = null;
                error = null;
                fragmentUsdt = null;
                sendAsEnabled = null;
                release = null;
                crashes = null;
                update();
                break;
        }
    }
}
