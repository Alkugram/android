/*
 * AlkuGram for Android: a personal toncenter.com API key for the gift and Fragment number checks
 * (AlkuGramTonOwnership). Without a key toncenter answers one request per second; a free key gives ten.
 *
 * The key is issued by the official @tonapibot mini app (https://twa.toncenter.com/), which signs in with the
 * Telegram Web App init data: we open the bot's main web view to get tgWebAppData, then call its API with it to
 * take an already active mainnet key or create one. Port of the iOS client (build 265). The key stays on this device
 * and is only ever sent to toncenter.com.
 */

package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class AlkuGramToncenterKey {

    private AlkuGramToncenterKey() {
    }

    private static final String KEY = "alkugram.toncenterKey";
    private static final String KEY_PROMPTED = "alkugram.toncenterPrompted";
    private static final String BOT = "tonapibot";
    private static final String API = "https://twa.toncenter.com/api/v1";

    private static volatile String cached;
    private static volatile boolean loaded;

    private static SharedPreferences prefs() {
        return AlkuGramConfig.getPreferences();
    }

    /** The saved key, or null. */
    public static String get() {
        if (!loaded) {
            String k = prefs().getString(KEY, null);
            cached = TextUtils.isEmpty(k) ? null : k;
            loaded = true;
        }
        return cached;
    }

    public static void set(String key) {
        key = key == null ? null : key.trim();
        if (TextUtils.isEmpty(key)) {
            prefs().edit().remove(KEY).apply();
            cached = null;
        } else {
            prefs().edit().putString(KEY, key).apply();
            cached = key;
        }
        loaded = true;
    }

    /** b0085d…8f75 */
    public static String mask(String key) {
        if (key == null) {
            return "";
        }
        if (key.length() <= 12) {
            return key;
        }
        return key.substring(0, 6) + "…" + key.substring(key.length() - 4);
    }

    /** A pasted key: a 64-character hex string inside the text, or null. */
    public static String findKey(CharSequence text) {
        if (text == null) {
            return null;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![0-9a-fA-F])[0-9a-fA-F]{64}(?![0-9a-fA-F])").matcher(text);
        return m.find() ? m.group() : null;
    }

    public static boolean wasPrompted() {
        return prefs().getBoolean(KEY_PROMPTED, false);
    }

    public static void setPrompted() {
        prefs().edit().putBoolean(KEY_PROMPTED, true).apply();
    }

    public static String settingsPath() {
        return alkuL("Настройки ▸ AlkuGram ▸ Ключ toncenter", "Settings ▸ AlkuGram ▸ toncenter Key", "设置 ▸ AlkuGram ▸ toncenter 密钥", "الإعدادات ▸ AlkuGram ▸ مفتاح toncenter");
    }

    // ---- getting a key from @tonapibot ----

    public interface Result {
        /** On the UI thread: the key (and whether it was just created), or an error text. */
        void onResult(String key, boolean created, String error);
    }

    /** Takes the active mainnet key from @tonapibot, or creates one; saves it. */
    public static void fetch(int account, Result done) {
        MessagesController.getInstance(account).getUserNameResolver().resolve(BOT, botId -> {
            final TLRPC.User bot = botId != null ? MessagesController.getInstance(account).getUser(botId) : null;
            if (bot == null) {
                done.onResult(null, false, alkuL("Не удалось найти @tonapibot", "Couldn't find @tonapibot", "找不到 @tonapibot", "تعذر العثور على @tonapibot"));
                return;
            }
            TLRPC.TL_messages_requestMainWebView req = new TLRPC.TL_messages_requestMainWebView();
            req.bot = MessagesController.getInstance(account).getInputUser(bot);
            req.peer = MessagesController.getInputPeer(bot);
            req.platform = "android";
            ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> {
                String initData = null;
                if (res instanceof TLRPC.TL_webViewResultUrl) {
                    initData = initData(((TLRPC.TL_webViewResultUrl) res).url);
                }
                if (initData == null) {
                    final String text = err != null ? err.text : null;
                    AndroidUtilities.runOnUIThread(() -> done.onResult(null, false,
                            alkuL("@tonapibot не открылся", "@tonapibot didn't open", "@tonapibot 没有打开", "لم يُفتح @tonapibot") + (text != null ? ": " + text : "")));
                    return;
                }
                final String data = initData;
                Utilities.globalQueue.postRunnable(() -> {
                    String key = null, error = null;
                    boolean created = false;
                    try {
                        Http list = http("GET", "/my_tokens", data, null);
                        if (list.status != 200) {
                            error = errorText(list);
                        } else {
                            JSONObject json = new JSONObject(list.body);
                            JSONArray tokens = json.optJSONArray("tokens");
                            int mainnet = 0;
                            if (tokens != null) {
                                for (int i = 0; i < tokens.length(); i++) {
                                    JSONObject t = tokens.optJSONObject(i);
                                    if (t == null || !hasMainnet(t)) {
                                        continue;
                                    }
                                    mainnet++;
                                    if (key == null && !t.optBoolean("disabled_by_plan") && !t.optBoolean("disabled_by_user")
                                            && !TextUtils.isEmpty(t.optString("token"))) {
                                        key = t.optString("token");
                                    }
                                }
                            }
                            if (key == null) {
                                JSONObject sub = json.optJSONObject("subscription");
                                int max = sub != null ? sub.optInt("max_tokens", 1) : 1;
                                if (mainnet >= max) {
                                    error = alkuL("Все ключи mainnet в @tonapibot отключены, а новый создать нельзя: лимит тарифа. Включите ключ в боте или вставьте свой.", "All mainnet keys in @tonapibot are disabled and the plan allows no new one. Enable a key in the bot or paste your own.", "@tonapibot 中的所有主网密钥都已停用，当前套餐不允许新建密钥。请在机器人中启用一个密钥，或粘贴你自己的密钥。", "جميع مفاتيح الشبكة الرئيسية في @tonapibot معطّلة، والخطة لا تسمح بإنشاء مفتاح جديد. فعّل مفتاحًا في البوت أو الصق مفتاحك.");
                                } else {
                                    JSONObject body = new JSONObject();
                                    body.put("name", "AlkuGram");
                                    body.put("description", "AlkuGram: gift and Fragment number checks");
                                    body.put("ips", new JSONArray());
                                    body.put("domains", new JSONArray());
                                    body.put("denied_ips", new JSONArray());
                                    body.put("denied_domains", new JSONArray());
                                    body.put("networks", new JSONArray().put("mainnet"));
                                    Http made = http("POST", "/token", data, body.toString());
                                    if (made.status == 200 || made.status == 201) {
                                        String token = new JSONObject(made.body).optString("token");
                                        if (!TextUtils.isEmpty(token)) {
                                            key = token;
                                            created = true;
                                        } else {
                                            error = alkuL("toncenter не вернул ключ", "toncenter returned no key", "toncenter 未返回密钥", "لم يُرجع toncenter أي مفتاح");
                                        }
                                    } else {
                                        error = errorText(made);
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        FileLog.e(e);
                        error = alkuL("Нет связи с toncenter", "Couldn't reach toncenter", "无法连接 toncenter", "تعذر الوصول إلى toncenter");
                    }
                    if (key != null) {
                        set(key);
                        error = null;
                    }
                    final String k = key, er = error;
                    final boolean c = created;
                    AndroidUtilities.runOnUIThread(() -> done.onResult(k, c, er));
                });
            });
        });
    }

    /** tgWebAppData from the web view URL's fragment, percent-decoded once. */
    private static String initData(String url) {
        if (url == null) {
            return null;
        }
        int hash = url.indexOf('#');
        if (hash < 0) {
            return null;
        }
        for (String part : url.substring(hash + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && "tgWebAppData".equals(part.substring(0, eq))) {
                String value = Uri.decode(part.substring(eq + 1));
                return TextUtils.isEmpty(value) ? null : value;
            }
        }
        return null;
    }

    private static boolean hasMainnet(JSONObject token) {
        JSONArray networks = token.optJSONArray("networks");
        if (networks == null) {
            return false;
        }
        for (int i = 0; i < networks.length(); i++) {
            if ("mainnet".equals(networks.optString(i))) {
                return true;
            }
        }
        return false;
    }

    private static final class Http {
        int status;
        String body;
    }

    private static Http http(String method, String path, String initData, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API + path).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestMethod(method);
        c.setRequestProperty("X-Telegram-Data", initData);
        c.setRequestProperty("Accept", "application/json");
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream out = c.getOutputStream();
            out.write(json.getBytes("UTF-8"));
            out.close();
        }
        Http h = new Http();
        h.status = c.getResponseCode();
        InputStream in = h.status >= 400 ? c.getErrorStream() : c.getInputStream();
        h.body = in != null ? read(in) : "";
        c.disconnect();
        return h;
    }

    private static String errorText(Http h) {
        if (h.status == 401 || h.status == 403) {
            return alkuL("toncenter не принял вход через Telegram", "toncenter didn't accept the Telegram sign-in", "toncenter 未接受 Telegram 登录", "لم يقبل toncenter تسجيل الدخول عبر Telegram");
        }
        try {
            Object detail = new JSONObject(h.body).opt("detail");
            if (detail instanceof String && !TextUtils.isEmpty((String) detail)) {
                return (String) detail;
            }
            if (detail instanceof JSONArray) {
                StringBuilder sb = new StringBuilder();
                JSONArray a = (JSONArray) detail;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    String msg = o != null ? o.optString("msg") : a.optString(i);
                    if (!TextUtils.isEmpty(msg)) {
                        if (sb.length() > 0) sb.append("; ");
                        sb.append(msg);
                    }
                }
                if (sb.length() > 0) {
                    return sb.toString();
                }
            }
        } catch (Exception ignore) {
        }
        return "toncenter: HTTP " + h.status;
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int r; (r = in.read(buffer)) != -1; ) out.write(buffer, 0, r);
        in.close();
        return out.toString("UTF-8");
    }
}
