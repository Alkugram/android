/*
 * AlkuGram for Android: market prices of collectible gifts from Portals and MRKT (iOS AlkuGramGiftMarket.swift).
 * Both marketplaces are Telegram mini apps: we open each bot's main web view to get tgWebAppData and call their APIs
 * with it, the same way the toncenter key is fetched. Everything runs on one serial thread with light throttling;
 * errors only leave fields empty.
 */

package org.telegram.messenger;

import android.net.Uri;
import android.os.SystemClock;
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
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class AlkuGramGiftMarket {

    public static final String KEY_ENABLED = "alkugram.giftMarketPrices";

    public static boolean isEnabled() {
        return AlkuGramConfig.getBoolean(KEY_ENABLED);
    }

    public static final int PORTALS = 0, MRKT = 1;

    public static final class Info {
        public Double modelFloor, backdropFloor, modelBackdropFloor, listedPrice, averageSale, collectionFloor;
        public int modelFloorMarket = -1;
        public String portalsCollectionId;
        public Integer backdropCenter, backdropEdge;

        public int marketToOpen() {
            return modelFloorMarket >= 0 ? modelFloorMarket : PORTALS;
        }

        public String marketUrl() {
            if (marketToOpen() == MRKT) {
                return "https://t.me/mrkt?startapp";
            }
            return portalsCollectionId != null ? "https://t.me/portals?startapp=collection-" + portalsCollectionId : "https://t.me/portals?startapp";
        }

        public String marketTitle() {
            return marketToOpen() == MRKT ? "MRKT" : "Portals";
        }

        public Double estimate() {
            final Double atLeast = modelFloor != null && backdropFloor != null ? Double.valueOf(Math.max(modelFloor, backdropFloor)) : modelFloor != null ? modelFloor : backdropFloor;
            // The model+backdrop table is keyed by model name only, so a same-named model of a cheaper collection can
            // leak in; a pair can't be cheaper than the model or the backdrop alone.
            if (modelBackdropFloor != null && (atLeast == null || modelBackdropFloor >= atLeast)) return modelBackdropFloor;
            return atLeast;
        }

        boolean isEmpty() {
            return modelFloor == null && backdropFloor == null && modelBackdropFloor == null && listedPrice == null
                    && averageSale == null && collectionFloor == null;
        }
    }

    public interface Callback {
        /** On the UI thread; null when nothing was found. */
        void onInfo(Info info);
    }

    public static String formatTon(double ton) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
        f.setGroupingUsed(true);
        f.setMaximumFractionDigits(ton < 10 ? 2 : ton < 1000 ? 1 : 0);
        return f.format(ton) + " TON";
    }

    // ---- public entry ----

    private static final DispatchQueue queue = new DispatchQueue("AlkuGramGiftMarket");
    private static final HashMap<String, Object[]> giftCache = new HashMap<>(); // key -> {time, Info}

    /** Loads prices for a collectible; the returned runnable cancels delivery. */
    public static Runnable load(int account, String collection, int number, String model, String backdrop, Callback done) {
        final boolean[] cancelled = new boolean[1];
        final Runnable cancel = () -> cancelled[0] = true;
        if (TextUtils.isEmpty(collection)) {
            return cancel;
        }
        final String key = collection + "#" + number;
        final Info cached = cachedGift(key);
        if (cached != null) {
            AndroidUtilities.runOnUIThread(() -> {
                if (!cancelled[0]) done.onInfo(cached);
            });
            return cancel;
        }
        queue.postRunnable(() -> {
            Info info = cachedGift(key);
            if (info == null && !cancelled[0]) {
                try {
                    final Creds[] creds = credentials(account);
                    if (!cancelled[0]) {
                        info = fetch(creds[0], creds[1], collection, number, model, backdrop, cancelled);
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                if (info != null && info.isEmpty()) {
                    info = null;
                }
                if (info != null) {
                    synchronized (giftCache) {
                        giftCache.put(key, new Object[]{SystemClock.elapsedRealtime(), info});
                    }
                }
            }
            final Info result = info;
            AndroidUtilities.runOnUIThread(() -> {
                if (!cancelled[0]) done.onInfo(result);
            });
        });
        return cancel;
    }

    private static Info cachedGift(String key) {
        synchronized (giftCache) {
            Object[] e = giftCache.get(key);
            if (e != null && SystemClock.elapsedRealtime() - (Long) e[0] < 120_000) {
                return (Info) e[1];
            }
            return null;
        }
    }

    // ---- mini app sign-in ----

    private static final class Creds {
        String initData, origin;
    }

    private static final Object[][] credCache = new Object[2][]; // {time, Creds or null}

    /** On the market queue: {portals, mrkt}, each null if its bot didn't open. Success lasts 20 min, failure 45 s. */
    private static Creds[] credentials(int account) throws InterruptedException {
        final Creds[] out = new Creds[2];
        final String[] bots = {"portals", "mrkt"};
        final CountDownLatch latch = new CountDownLatch(2);
        for (int i = 0; i < 2; i++) {
            final Object[] c = credCache[i];
            if (c != null) {
                final long age = SystemClock.elapsedRealtime() - (Long) c[0];
                if (c[1] != null ? age < 1_200_000 : age < 45_000) {
                    out[i] = (Creds) c[1];
                    latch.countDown();
                    continue;
                }
            }
            final int index = i;
            launch(account, bots[i], creds -> {
                out[index] = creds;
                credCache[index] = new Object[]{SystemClock.elapsedRealtime(), creds};
                latch.countDown();
            });
        }
        latch.await(12, TimeUnit.SECONDS);
        return out;
    }

    private interface CredsResult {
        void onResult(Creds creds);
    }

    private static void launch(int account, String username, CredsResult done) {
        final boolean[] finished = new boolean[1];
        final CredsResult once = creds -> {
            synchronized (finished) {
                if (finished[0]) return;
                finished[0] = true;
            }
            done.onResult(creds);
        };
        AndroidUtilities.runOnUIThread(() -> MessagesController.getInstance(account).getUserNameResolver().resolve(username, botId -> {
            final TLRPC.User bot = botId != null ? MessagesController.getInstance(account).getUser(botId) : null;
            if (bot == null || !bot.bot) {
                once.onResult(null);
                return;
            }
            TLRPC.TL_messages_requestMainWebView req = new TLRPC.TL_messages_requestMainWebView();
            req.bot = MessagesController.getInstance(account).getInputUser(bot);
            req.peer = MessagesController.getInputPeer(bot);
            req.platform = "android";
            ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> {
                if (!(res instanceof TLRPC.TL_webViewResultUrl)) {
                    once.onResult(null);
                    return;
                }
                final String url = ((TLRPC.TL_webViewResultUrl) res).url;
                final String initData = initData(url);
                if (initData == null) {
                    once.onResult(null);
                    return;
                }
                final Creds c = new Creds();
                c.initData = initData;
                c.origin = origin(url);
                once.onResult(c);
            });
        }));
    }

    private static String initData(String url) {
        if (url == null) return null;
        int hash = url.indexOf('#');
        if (hash < 0) return null;
        for (String part : url.substring(hash + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && "tgWebAppData".equals(part.substring(0, eq))) {
                String value = Uri.decode(part.substring(eq + 1));
                return TextUtils.isEmpty(value) ? null : value;
            }
        }
        return null;
    }

    private static String origin(String url) {
        try {
            Uri u = Uri.parse(url);
            if (u.getScheme() == null || u.getHost() == null) return null;
            return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) {
            return null;
        }
    }

    // ---- loading ----

    private static final String PORTALS_API = "https://portal-market.com/api";
    private static final String MRKT_API = "https://api.tgmrkt.io/api/v1";
    private static final String MRKT_ORIGIN = "https://www.mrkt.land";
    private static final String UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private static Object[] portalsCollections; // {time, JSONArray}
    private static Object[] mrktCollections;    // {time, JSONArray}
    private static long lastPortals, lastMrkt;

    private static Info fetch(Creds portals, Creds mrkt, String collection, int number, String model, String backdrop, boolean[] cancelled) throws Exception {
        final Info info = new Info();
        if (portals != null) {
            JSONObject coll = portalsCollection(portals, collection);
            if (coll != null) {
                info.collectionFloor = number(coll.opt("floor_price"));
                info.portalsCollectionId = coll.optString("id", null);
                final String id = info.portalsCollectionId;
                if (id != null) {
                    if (cancelled[0]) return info;
                    JSONObject listed = firstListed(portals, id, "external_collection_number", String.valueOf(number));
                    // Portals may ignore the number filter and return the collection's cheapest gift instead
                    if (listed != null && listed.optInt("external_collection_number", -1) == number) {
                        info.listedPrice = number(listed.opt("price"));
                    }
                    if (!TextUtils.isEmpty(model) && !cancelled[0]) {
                        JSONObject cheapest = firstListed(portals, id, "filter_by_models", model);
                        if (cheapest != null && hasAttribute(cheapest, "model", model)) {
                            info.modelFloor = number(cheapest.opt("price"));
                            if (info.modelFloor != null) info.modelFloorMarket = PORTALS;
                            final String nftId = cheapest.optString("id", null);
                            if (nftId != null && !cancelled[0]) {
                                JSONObject avg = portalsGet(portals, "/nfts/" + Uri.encode(nftId) + "/price/average/detailed", map("period", "7 days"));
                                if (avg != null) info.averageSale = number(avg.opt("avg_price"));
                            }
                        }
                    }
                    if (!TextUtils.isEmpty(model) && !TextUtils.isEmpty(backdrop) && !cancelled[0]) {
                        JSONObject floors = portalsGet(portals, "/collections/models/backgrounds/floors", map("models", model, "collection_ids", id));
                        JSONObject byModel = floors != null && floors.optJSONObject("model_backgrounds") != null ? floors.optJSONObject("model_backgrounds").optJSONObject(model) : null;
                        if (byModel != null) info.modelBackdropFloor = number(byModel.opt(backdrop));
                    }
                    if (!TextUtils.isEmpty(backdrop) && !cancelled[0]) {
                        JSONObject cheapest = firstListed(portals, id, "filter_by_backdrops", backdrop);
                        if (cheapest != null && hasAttribute(cheapest, "backdrop", backdrop)) info.backdropFloor = number(cheapest.opt("price"));
                    }
                }
            }
        }
        if (mrkt != null && !cancelled[0]) {
            fillFromMrkt(info, mrkt, collection, model, backdrop, cancelled);
        }
        return info;
    }

    private static JSONObject portalsCollection(Creds c, String title) throws Exception {
        JSONArray list = null;
        if (portalsCollections != null && SystemClock.elapsedRealtime() - (Long) portalsCollections[0] < 600_000) {
            list = (JSONArray) portalsCollections[1];
        } else {
            JSONObject res = portalsGet(c, "/collections", map("limit", "500", "offset", "0"));
            list = res != null ? res.optJSONArray("collections") : null;
            if (list != null) portalsCollections = new Object[]{SystemClock.elapsedRealtime(), list};
        }
        if (list == null) return null;
        final String want = normalize(title);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && (want.equals(normalize(o.optString("name"))) || want.equals(normalize(o.optString("short_name"))))) {
                return o;
            }
        }
        return null;
    }

    private static JSONObject firstListed(Creds c, String collectionId, String filter, String value) throws Exception {
        Map<String, String> p = map("offset", "0", "limit", "1", "status", "listed", "sort_by", "price asc",
                "collection_ids", collectionId, "exclude_bundled", "true", "premarket_status", "all");
        p.put(filter, value);
        JSONObject res = portalsGet(c, "/nfts/search", p);
        JSONArray results = res != null ? res.optJSONArray("results") : null;
        return results != null && results.length() > 0 ? results.optJSONObject(0) : null;
    }

    private static JSONObject portalsGet(Creds c, String path, Map<String, String> params) throws Exception {
        StringBuilder url = new StringBuilder(PORTALS_API).append(path);
        if (params != null && !params.isEmpty()) {
            char sep = '?';
            for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
                url.append(sep).append(Uri.encode(e.getKey())).append('=').append(Uri.encode(e.getValue()));
                sep = '&';
            }
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            lastPortals = throttle(lastPortals, 600);
            HashMap<String, String> h = new HashMap<>();
            h.put("Authorization", "tma " + (c.initData != null ? c.initData : ""));
            if (c.origin != null) {
                h.put("Origin", c.origin);
                h.put("Referer", c.origin + "/");
            }
            Http r = http("GET", url.toString(), h, null, null);
            if (r.status == 429) {
                Thread.sleep((long) (1500 * (attempt + 1)));
                continue;
            }
            if (r.status != 200) return null;
            try {
                return new JSONObject(r.body);
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    // ---- MRKT ----

    private static String mrktToken, mrktTokenOrigin;
    private static final Map<String, String> mrktCookies = new LinkedHashMap<>();

    private static void fillFromMrkt(Info info, Creds c, String collection, String model, String backdrop, boolean[] cancelled) throws Exception {
        if (mrktToken == null && !mrktAuthenticate(c)) {
            return;
        }
        JSONArray colls = null;
        if (mrktCollections != null && SystemClock.elapsedRealtime() - (Long) mrktCollections[0] < 600_000) {
            colls = (JSONArray) mrktCollections[1];
        } else {
            Object res = mrktCall(c, "GET", "/gifts/collections", null);
            colls = firstArray(res, "collections", "models", "backdrops", "gifts", "items");
            if (colls != null && colls.length() > 0) mrktCollections = new Object[]{SystemClock.elapsedRealtime(), colls};
        }
        String name = collection;
        if (colls != null) {
            final String want = normalize(collection);
            for (int i = 0; i < colls.length(); i++) {
                JSONObject o = colls.optJSONObject(i);
                if (o != null && (want.equals(normalize(o.optString("name"))) || want.equals(normalize(o.optString("title"))))) {
                    if (!TextUtils.isEmpty(o.optString("name"))) name = o.optString("name");
                    info.collectionFloor = lower(info.collectionFloor, mrktTon(o.opt("floorPriceNanoTons")));
                    break;
                }
            }
        }
        final String body = new JSONObject().put("collections", new JSONArray().put(name)).toString();
        if (!TextUtils.isEmpty(model) && !cancelled[0]) {
            JSONArray models = firstArray(mrktCall(c, "POST", "/gifts/models", body), "models", "items", "collections", "gifts");
            if (models != null) {
                final String want = normalize(model);
                for (int i = 0; i < models.length(); i++) {
                    JSONObject o = models.optJSONObject(i);
                    if (o == null) continue;
                    String n = o.has("modelName") ? o.optString("modelName") : o.optString("name");
                    if (!want.equals(normalize(n))) continue;
                    Double v = mrktTon(o.opt("floorPriceNanoTons"));
                    if (v != null && (info.modelFloor == null || v < info.modelFloor)) {
                        info.modelFloor = v;
                        info.modelFloorMarket = MRKT;
                    }
                    break;
                }
            }
        }
        if (!TextUtils.isEmpty(backdrop) && !cancelled[0]) {
            JSONArray backdrops = firstArray(mrktCall(c, "POST", "/gifts/backdrops", body), "backdrops", "items", "collections", "gifts");
            if (backdrops != null) {
                final String want = normalize(backdrop);
                for (int i = 0; i < backdrops.length(); i++) {
                    JSONObject o = backdrops.optJSONObject(i);
                    if (o == null) continue;
                    String n = o.has("backdropName") ? o.optString("backdropName") : o.optString("name");
                    if (!want.equals(normalize(n))) continue;
                    Object raw = o.has("floorNanoTons") ? o.opt("floorNanoTons") : o.opt("floorPriceNanoTons");
                    info.backdropFloor = lower(info.backdropFloor, mrktTon(raw));
                    Integer center = color(o, "colorsCenterColor", "centerColor", "colors_center_color");
                    Integer edge = color(o, "colorsEdgeColor", "edgeColor", "colors_edge_color");
                    if (center != null || edge != null) {
                        info.backdropCenter = center != null ? center : edge;
                        info.backdropEdge = edge != null ? edge : center;
                    }
                    break;
                }
            }
        }
    }

    private static boolean mrktAuthenticate(Creds c) throws Exception {
        final ArrayList<String> origins = new ArrayList<>();
        if (c.origin != null) origins.add(c.origin);
        if (!origins.contains(MRKT_ORIGIN)) origins.add(MRKT_ORIGIN);
        for (String origin : origins) {
            mrktCookies.clear();
            HashMap<String, String> h = new HashMap<>();
            h.put("Origin", origin);
            h.put("Referer", origin + "/");
            try {
                lastMrkt = throttle(lastMrkt, 800);
                http("GET", origin + "/", h, null, mrktCookies);
            } catch (Exception ignore) {
            }
            String body = new JSONObject().put("data", c.initData).put("appId", JSONObject.NULL).toString();
            lastMrkt = throttle(lastMrkt, 800);
            Http r = http("POST", MRKT_API + "/auth", h, body, mrktCookies);
            if (r.status == 200) {
                try {
                    String token = new JSONObject(r.body).optString("token");
                    if (!TextUtils.isEmpty(token)) {
                        mrktToken = token;
                        mrktTokenOrigin = origin;
                        return true;
                    }
                } catch (Exception ignore) {
                }
            }
        }
        return false;
    }

    private static Object mrktCall(Creds c, String method, String path, String body) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            lastMrkt = throttle(lastMrkt, 800);
            final String origin = mrktTokenOrigin != null ? mrktTokenOrigin : MRKT_ORIGIN;
            HashMap<String, String> h = new HashMap<>();
            h.put("Origin", origin);
            h.put("Referer", origin + "/");
            if (mrktToken != null) h.put("Authorization", mrktToken);
            Http r = http(method, MRKT_API + path, h, body, mrktCookies);
            if (r.status == 429) {
                Thread.sleep((long) (1500 * (attempt + 1)));
                continue;
            }
            if (r.status == 401 && attempt == 0) {
                // the token expired: sign in again once
                mrktToken = null;
                if (!mrktAuthenticate(c)) return null;
                continue;
            }
            if (r.status != 200) return null;
            try {
                String s = r.body.trim();
                return s.startsWith("[") ? new JSONArray(s) : new JSONObject(s);
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private static boolean hasAttribute(JSONObject nft, String type, String value) {
        JSONArray attrs = nft.optJSONArray("attributes");
        if (attrs == null) return true;
        final String want = normalize(value);
        for (int i = 0; i < attrs.length(); i++) {
            JSONObject a = attrs.optJSONObject(i);
            if (a != null && type.equals(a.optString("type"))) {
                return want.equals(normalize(a.optString("value")));
            }
        }
        return true;
    }

    private static JSONArray firstArray(Object res, String... keys) {
        if (res instanceof JSONArray) return (JSONArray) res;
        if (res instanceof JSONObject) {
            for (String k : keys) {
                JSONArray a = ((JSONObject) res).optJSONArray(k);
                if (a != null) return a;
            }
        }
        return null;
    }

    private static Integer color(JSONObject o, String... keys) {
        for (String k : keys) {
            Object v = o.opt(k);
            if (v instanceof Number) {
                return 0xFF000000 | (((Number) v).intValue() & 0xFFFFFF);
            }
        }
        return null;
    }

    // ---- helpers ----

    private static Double number(Object v) {
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).trim());
            } catch (Exception ignore) {
            }
        }
        return null;
    }

    /** MRKT prices: nanotons when at least 1000, TON otherwise. */
    private static Double mrktTon(Object v) {
        Double d = number(v);
        if (d == null || d <= 0) return null;
        return d >= 1000 ? d / 1e9 : d;
    }

    private static Double lower(Double a, Double b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.min(a, b);
    }

    private static String normalize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(ch)) sb.append(ch);
        }
        return sb.toString();
    }

    private static Map<String, String> map(String... kv) {
        HashMap<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static long throttle(long last, long gapMs) throws InterruptedException {
        long wait = last + gapMs - SystemClock.elapsedRealtime();
        if (wait > 0) Thread.sleep(wait);
        return SystemClock.elapsedRealtime();
    }

    private static final class Http {
        int status;
        String body = "";
    }

    private static Http http(String method, String url, Map<String, String> headers, String json, Map<String, String> cookies) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", UA);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        }
        if (cookies != null && !cookies.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : cookies.entrySet()) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            c.setRequestProperty("Cookie", sb.toString());
        }
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream out = c.getOutputStream();
            out.write(json.getBytes("UTF-8"));
            out.close();
        }
        Http h = new Http();
        try {
            h.status = c.getResponseCode();
            if (cookies != null) {
                List<String> set = c.getHeaderFields().get("Set-Cookie");
                if (set != null) {
                    for (String line : set) {
                        String pair = line.split(";", 2)[0];
                        int eq = pair.indexOf('=');
                        if (eq > 0) cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
                    }
                }
            }
            InputStream in = h.status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int r; (r = in.read(buffer)) != -1; ) out.write(buffer, 0, r);
                in.close();
                h.body = out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
        return h;
    }
}
