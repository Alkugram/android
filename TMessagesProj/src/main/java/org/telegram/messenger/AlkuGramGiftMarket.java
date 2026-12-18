/*
 * AlkuGram for Android: market prices of collectible gifts from Portals and MRKT (iOS AlkuGramGiftMarket.swift).
 * Both marketplaces are Telegram mini apps: we open each bot's main web view to get tgWebAppData and call their APIs
 * with it, the same way the toncenter key is fetched. Everything runs on one serial thread with light throttling;
 * errors only leave fields empty. The estimate ("Value") is valuate(): both markets' sales (Portals' /market/actions/,
 * MRKT's /feed) and Portals' listings, as iOS c5ac631e59 / 9d22771c63.
 */

package org.telegram.messenger;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class AlkuGramGiftMarket {

    public static final String KEY_ENABLED = "alkugram.giftMarketPrices";

    public static boolean isEnabled() {
        return AlkuGramConfig.getBoolean(KEY_ENABLED);
    }

    public static final int PORTALS = 0, MRKT = 1;

    public static final class Info {
        public Double modelFloor, backdropFloor, modelBackdropFloor, listedPrice, collectionFloor;
        public int modelFloorMarket = -1;
        /** Where this very gift is listed ({@link #listedPrice}): PORTALS, MRKT, or -1. */
        public int listedMarket = -1;
        public String portalsCollectionId;
        public Integer backdropCenter, backdropEdge;
        /** What the gift would sell for, from both markets' sales and Portals' listings ({@link #valuate}). */
        public Valuation valuation;
        /** Median and count of the last 7 days' sales the estimate leans on: of this backdrop when it carries a
         *  premium ({@link #salesAreOfBackdrop}), of this model otherwise. */
        public Double salesMedian;
        public int salesCount;
        public boolean salesAreOfBackdrop;
        /** The coin's price in USD now (KuCoin GRAM-USDT). */
        public Double usdRate;

        /** iOS b65aee159a: the market this gift is listed on, else where its model is cheapest, else Portals. */
        public int marketToOpen() {
            if (listedMarket >= 0) return listedMarket;
            return modelFloorMarket >= 0 ? modelFloorMarket : PORTALS;
        }

        public String listedMarketTitle() {
            return listedMarket == MRKT ? "MRKT" : "Portals";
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

        /** What the gift would fetch: the valuation, else the higher of the two floors. */
        public Double estimate() {
            if (valuation != null) return valuation.value;
            return modelFloor != null && backdropFloor != null ? Double.valueOf(Math.max(modelFloor, backdropFloor)) : modelFloor != null ? modelFloor : backdropFloor;
        }

        boolean isEmpty() {
            return modelFloor == null && backdropFloor == null && modelBackdropFloor == null && listedPrice == null
                    && valuation == null && collectionFloor == null && backdropCenter == null;
        }
    }

    /** iOS AlkuGramGiftValuation: an estimated sale price, with a range when it is uncertain. */
    public static final class Valuation {
        public final double value;
        /** {low, high}, or null when the estimate is close enough not to show one. */
        public final double[] range;
        public final boolean lowConfidence;

        Valuation(double value, double[] range, boolean lowConfidence) {
            this.value = value;
            this.range = range;
            this.lowConfidence = lowConfidence;
        }
    }

    static final class Sale {
        double price;
        double timestamp; // Unix seconds
        int number;
        String model, backdrop;
    }

    /** How much of a model's premium over the collection floor shows up in sale prices. */
    static double modelPremium(Double modelFloor, double collectionFloor) {
        if (modelFloor == null || collectionFloor <= 0) return 1.0;
        return Math.min(4.0, Math.max(1.0, modelFloor / collectionFloor / 1.25));
    }

    static Double median(List<Double> values) {
        if (values.isEmpty()) return null;
        final ArrayList<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        final int n = sorted.size();
        if (n % 2 == 1) return sorted.get(n / 2);
        return (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    /**
     * iOS alkuGramValuate, calibrated on Portals sales of December 2026 (7188 with a Black backdrop, 2409 with Onyx
     * Black): an ordinary model sells at the median of the backdrop's recent sales; a model's premium carries over as
     * max(1, modelFloor / collectionFloor / 1.25) since floors are asks a quarter above sales; an achromatic model on
     * Black sold 1.5x above that (1.25x on Onyx Black). The error grows with the model's rarity, hence the range.
     * Sales lists are newest first; modelFloors is keyed by normalized model name.
     */
    static Valuation valuate(Double collectionFloor, Double modelFloor, String backdrop, Double backdropAsk, Double comboAsk,
                             List<Sale> backdropSales, List<Sale> comboSales, List<Sale> modelSales,
                             Map<String, Double> modelFloors, boolean monochrome, double now) {
        final Double floorOrNull = collectionFloor != null ? collectionFloor : modelFloor != null ? modelFloor : backdropAsk;
        if (floorOrNull == null || floorOrNull <= 0) return null;
        final double floor = floorOrNull;
        final double day = 86400.0;
        final double modelRatio = Math.max(1.0, (modelFloor != null ? modelFloor : floor) / floor);
        final double premium = modelPremium(modelFloor, floor);
        final String backdropKey = normalize(backdrop);

        // The backdrop's own price: its last sales, each brought to an ordinary model.
        final ArrayList<Double> recentBackdrop = new ArrayList<>();
        for (Sale sale : backdropSales) {
            if (recentBackdrop.size() >= 5) break;
            if (now - sale.timestamp > 7.0 * day) continue;
            final Double saleModelFloor = sale.model != null ? modelFloors.get(normalize(sale.model)) : null;
            recentBackdrop.add(sale.price / modelPremium(saleModelFloor, floor));
        }
        Double backdropBase = null;
        boolean baseFromSales = false;
        final Double backdropMedian = recentBackdrop.size() >= 3 ? median(recentBackdrop) : null;
        if (backdropMedian != null) {
            backdropBase = backdropAsk != null ? Math.min(backdropAsk, backdropMedian) : backdropMedian;
            baseFromSales = true;
        } else if (backdropAsk != null) {
            backdropBase = backdropAsk * 0.95;
        }

        double value;
        double error;
        boolean lowConfidence = false;
        boolean monochromeApplied = false;
        if (backdropBase != null && backdropBase / floor >= 1.3) {
            value = backdropBase * premium;
            if (monochrome) {
                if ("black".equals(backdropKey)) {
                    value *= 1.5;
                    monochromeApplied = true;
                } else if ("onyxblack".equals(backdropKey)) {
                    value *= 1.25;
                    monochromeApplied = true;
                }
            }
            error = modelRatio < 1.15 ? 0.06 : (modelRatio < 1.5 ? 0.12 : (modelRatio < 2.0 ? 0.3 : 0.5));
            if (monochromeApplied) {
                error = Math.max(error, 0.5);
            }
            // Earlier sales of the very combination predict the next one twice as well as the formula.
            final ArrayList<Double> recentCombo = new ArrayList<>();
            for (Sale sale : comboSales) {
                if (recentCombo.size() >= 3) break;
                if (now - sale.timestamp <= 14.0 * day) recentCombo.add(sale.price);
            }
            final Double comboMedian = median(recentCombo);
            if (comboMedian != null && comboMedian > 0) {
                final double weight = (double) recentCombo.size() / (recentCombo.size() + 1);
                value = Math.exp(Math.log(value) * (1.0 - weight) + Math.log(comboMedian) * weight);
                if (recentCombo.size() >= 2) {
                    error = Math.min(error, 0.15);
                }
            } else if (monochromeApplied || modelRatio >= 5.0) {
                lowConfidence = true;
            }
            if (!baseFromSales) {
                lowConfidence = true;
                error = Math.max(error, 0.15);
            }
            if (comboAsk != null && value > comboAsk) {
                value = comboAsk;
            }
        } else {
            // An ordinary backdrop: the model's floor, pulled to what the model sold for lately (a rare model's floor
            // is an ask that sales undercut by about 15 %).
            final double base = modelFloor != null ? modelFloor : floor;
            value = base;
            final ArrayList<Double> recentModel = new ArrayList<>();
            for (Sale sale : modelSales) {
                if (recentModel.size() >= 5) break;
                final String key = normalize(sale.backdrop);
                if (now - sale.timestamp <= 7.0 * day && !"black".equals(key) && !"onyxblack".equals(key)) {
                    recentModel.add(sale.price);
                }
            }
            final Double modelMedian = recentModel.size() >= 3 ? median(recentModel) : null;
            if (modelMedian != null) {
                value = Math.max(floor, Math.min(base, modelMedian * 1.05));
                error = modelRatio < 1.3 ? 0.05 : 0.15;
            } else if (modelRatio >= 1.3) {
                value = Math.max(floor, base * 0.85);
                error = 0.3;
                lowConfidence = modelRatio >= 2.0;
            } else {
                error = 0.05;
            }
        }
        if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0) {
            return null;
        }
        double[] range = null;
        if (error >= 0.25 || lowConfidence) {
            double upper = value * (1.0 + error);
            if (comboAsk != null && comboAsk >= value) {
                upper = Math.min(upper, comboAsk);
            }
            range = new double[]{value / (1.0 + error), Math.max(upper, value)};
        }
        return new Valuation(value, range, lowConfidence);
    }

    /** Both markets' sales, newest first; a sale both feeds report (same gift, price and minute) counts once. */
    static ArrayList<Sale> mergeSales(List<Sale> sales) {
        final ArrayList<Sale> sorted = new ArrayList<>(sales);
        Collections.sort(sorted, (a, b) -> Double.compare(b.timestamp, a.timestamp));
        final ArrayList<Sale> result = new ArrayList<>();
        for (Sale sale : sorted) {
            boolean duplicate = false;
            for (Sale other : result) {
                if (sale.number != 0 && other.number == sale.number && Math.abs(other.timestamp - sale.timestamp) < 120.0
                        && Math.abs(other.price - sale.price) <= 0.01 * Math.max(other.price, sale.price)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) result.add(sale);
        }
        return result;
    }

    public interface Callback {
        /** On the UI thread; null when nothing was found. */
        void onInfo(Info info);
    }

    /** The coin's ticker after a price (iOS: GRAM). */
    private static final String COIN = " GRAM";

    public static String formatTon(double ton) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
        f.setGroupingUsed(true);
        f.setMaximumFractionDigits(ton < 10 ? 2 : ton < 1000 ? 1 : 0);
        return f.format(ton) + COIN;
    }

    /** "44–58 GRAM". */
    public static String formatTonRange(double[] range) {
        final String low = formatTon(range[0]);
        return low.substring(0, low.length() - COIN.length()) + "–" + formatTon(range[1]);
    }

    /** "~$39.80" for a TON amount at rate dollars a coin. */
    public static String formatUsd(double ton, double rate) {
        final double usd = ton * rate;
        NumberFormat f = NumberFormat.getNumberInstance(Locale.US);
        f.setGroupingUsed(true);
        f.setMinimumFractionDigits(usd < 100 ? 2 : 0);
        f.setMaximumFractionDigits(usd < 100 ? 2 : 0);
        return "~$" + f.format(usd);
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
        final long started = SystemClock.elapsedRealtime();
        queue.postRunnable(() -> {
            Info info = cachedGift(key);
            if (info == null && !cancelled[0]) {
                try {
                    final Creds[] creds = credentials(account);
                    if (BuildVars.LOGS_ENABLED) android.util.Log.d("AlkuMarket", "creds in " + (SystemClock.elapsedRealtime() - started) + " ms: portals=" + (creds[0] != null) + " mrkt=" + (creds[1] != null));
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
            if (BuildVars.LOGS_ENABLED) android.util.Log.d("AlkuMarket", "gift " + key + " done in " + (SystemClock.elapsedRealtime() - started) + " ms");
            AndroidUtilities.runOnUIThread(() -> {
                if (!cancelled[0]) done.onInfo(result);
            });
        });
        return cancel;
    }

    private static long prewarmedAt;

    /** Signs in to both markets and loads their collection lists ahead of a tap on a gift (a profile with gifts
     *  is on screen). At most once in 5 minutes. */
    public static void prewarm(int account) {
        if (!isEnabled()) return;
        final long now = SystemClock.elapsedRealtime();
        if (prewarmedAt != 0 && now - prewarmedAt < 300_000) return;
        prewarmedAt = now;
        queue.postRunnable(() -> {
            try {
                final Creds[] creds = credentials(account);
                final Future<Boolean> m = creds[1] == null ? null : async(() -> {
                    if (mrktToken == null && !mrktAuthenticate(creds[1])) return false;
                    mrktCollectionName(creds[1], "");
                    return true;
                });
                if (creds[0] != null) portalsCollection(creds[0], "");
                await(m, false);
                if (BuildVars.LOGS_ENABLED) android.util.Log.d("AlkuMarket", "prewarm done in " + (SystemClock.elapsedRealtime() - now) + " ms");
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    private static Info cachedGift(String key) {
        synchronized (giftCache) {
            Object[] e = giftCache.get(key);
            if (e != null && SystemClock.elapsedRealtime() - (Long) e[0] < 600_000) {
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

    private static volatile Object[] portalsCollections; // {time, JSONArray}
    private static volatile Object[] mrktCollections;    // {time, JSONArray}
    private static final Pace portalsPace = new Pace(400), mrktPace = new Pace(400);

    /** Requests of independent steps run at once; each market still spaces its own requests (see Pace). */
    private static final ExecutorService io = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "AlkuGramGiftMarketIO");
        t.setDaemon(true);
        return t;
    });

    private static <T> Future<T> async(Callable<T> task) {
        return io.submit(task);
    }

    private static <T> T await(Future<T> f, T fallback) {
        if (f == null) return fallback;
        try {
            T v = f.get(30, TimeUnit.SECONDS);
            return v != null ? v : fallback;
        } catch (Throwable e) {
            FileLog.e(e);
            f.cancel(true);
            return fallback;
        }
    }

    /** MRKT's part of a gift's info, gathered while Portals is asked. */
    private static final class MrktPart {
        String name;
        Double listedPrice;
        final Info floors = new Info();
        List<Sale> backdropSales = Collections.emptyList(), comboSales = Collections.emptyList(), modelSales = Collections.emptyList();
    }

    private static Info fetch(Creds portals, Creds mrkt, String collection, int number, String modelIn, String backdropIn, boolean[] cancelled) throws Exception {
        final Info info = new Info();
        final String model = TextUtils.isEmpty(modelIn) ? null : modelIn;
        final String backdrop = TextUtils.isEmpty(backdropIn) ? null : backdropIn;
        final String backdropKey = normalize(backdrop);
        final boolean blackBackdrop = backdrop != null && ("black".equals(backdropKey) || "onyxblack".equals(backdropKey));

        // Whether sales of the backdrop (not of the model) price this gift: Portals decides, MRKT waits for it.
        final boolean[] premium = new boolean[1];
        final CountDownLatch decided = new CountDownLatch(1);
        final Future<Double> usd = async(AlkuGramGiftMarket::currentUsdRate);

        final Future<MrktPart> mrktPart = mrkt == null ? null : async(() -> {
            final MrktPart m = new MrktPart();
            if (cancelled[0] || (mrktToken == null && !mrktAuthenticate(mrkt))) return m;
            final String name = mrktCollectionName(mrkt, collection);
            m.name = name;
            final Future<Double> listed = number > 0 ? async(() -> mrktListedPrice(mrkt, name, number)) : null;
            final Future<Info> floors = async(() -> {
                fillFromMrkt(m.floors, mrkt, collection, name, model, backdrop);
                return m.floors;
            });
            if (!decided.await(30, TimeUnit.SECONDS) || cancelled[0]) return m;
            if (premium[0]) {
                final Future<List<Sale>> combo = model != null ? async(() -> mrktSales(mrkt, name, model, backdrop)) : null;
                m.backdropSales = mrktSales(mrkt, name, null, backdrop);
                m.comboSales = await(combo, Collections.<Sale>emptyList());
            } else if (model != null) {
                m.modelSales = mrktSales(mrkt, name, model, null);
            }
            m.listedPrice = await(listed, null);
            await(floors, null);
            return m;
        });

        Map<String, Double> modelFloors = new HashMap<>();
        Double backdropAsk = null;
        final ArrayList<Sale> portalsBackdropSales = new ArrayList<>(), portalsComboSales = new ArrayList<>(), portalsModelSales = new ArrayList<>();
        Future<Boolean> monochromeF = null;
        Double portalsFloor = null;
        String id = null;
        try {
            final JSONObject coll = portals != null && !cancelled[0] ? portalsCollection(portals, collection) : null;
            id = coll != null ? coll.optString("id", null) : null;
            portalsFloor = coll != null ? number(coll.opt("floor_price")) : null;
            final String shortName = coll != null ? coll.optString("short_name", "") : "";
            info.collectionFloor = portalsFloor;
            info.portalsCollectionId = id;
            if (id != null && !cancelled[0]) {
                final String cid = id;
                if (blackBackdrop && model != null) monochromeF = async(() -> isMonochrome(shortName, model));
                final Future<JSONArray> listedF = async(() -> search(portals, cid, map("external_collection_number", String.valueOf(number)), 1));
                final Future<Map<String, Double>> floorsF = async(() -> modelFloors(portals, cid, shortName));
                final Future<JSONArray> backdropF = backdrop != null ? async(() -> search(portals, cid, map("filter_by_backdrops", backdrop), 5)) : null;

                final JSONObject first = await(listedF, new JSONArray()).optJSONObject(0);
                // Portals may ignore the number filter and return the collection's cheapest gift instead
                if (first != null && first.optInt("external_collection_number", -1) == number) {
                    info.listedPrice = number(first.opt("price"));
                    if (info.listedPrice != null) info.listedMarket = PORTALS;
                }
                modelFloors = await(floorsF, new HashMap<>());
                if (model != null) {
                    info.modelFloor = modelFloors.get(normalize(model));
                    if (info.modelFloor == null && !cancelled[0]) {
                        info.modelFloor = firstPrice(search(portals, cid, map("filter_by_models", model), 1), "model", model, -1);
                    }
                    if (info.modelFloor != null) info.modelFloorMarket = PORTALS;
                }
                if (backdropF != null) {
                    // Asks other than this gift's own, so a listed gift is not valued by its own price tag.
                    final JSONArray cheapest = await(backdropF, new JSONArray());
                    info.backdropFloor = firstPrice(cheapest, "backdrop", backdrop, -1);
                    backdropAsk = firstPrice(cheapest, "backdrop", backdrop, number);
                }
            }
            final double floor = portalsFloor != null ? portalsFloor : 0;
            premium[0] = backdrop != null && (blackBackdrop || (floor > 0 && (backdropAsk != null ? backdropAsk : 0) / floor >= 1.3));
        } finally {
            decided.countDown();
        }

        if (id != null && !cancelled[0]) {
            final String cid = id;
            if (premium[0]) {
                final Future<List<Sale>> comboF = model != null ? async(() -> portalsSales(portals, cid, model, backdrop)) : null;
                final Future<JSONArray> comboAskF = model != null ? async(() -> search(portals, cid, map("filter_by_models", model, "filter_by_backdrops", backdrop), 5)) : null;
                portalsBackdropSales.addAll(portalsSales(portals, cid, null, backdrop));
                portalsComboSales.addAll(await(comboF, Collections.<Sale>emptyList()));
                if (comboAskF != null) info.modelBackdropFloor = firstPrice(await(comboAskF, new JSONArray()), "backdrop", backdrop, number);
            } else if (model != null) {
                final boolean comboAsk = backdrop != null && backdropAsk != null && info.modelFloor != null && backdropAsk <= info.modelFloor * 1.5;
                final Future<JSONArray> comboAskF = comboAsk ? async(() -> search(portals, cid, map("filter_by_models", model, "filter_by_backdrops", backdrop), 5)) : null;
                portalsModelSales.addAll(portalsSales(portals, cid, model, null));
                if (comboAskF != null) info.modelBackdropFloor = firstPrice(await(comboAskF, new JSONArray()), "backdrop", backdrop, number);
            }
        }

        final MrktPart m = await(mrktPart, new MrktPart());
        if (cancelled[0]) return null;
        if (info.listedPrice == null && m.listedPrice != null) {
            info.listedPrice = m.listedPrice;
            info.listedMarket = MRKT;
        }

        ArrayList<Sale> backdropSales = new ArrayList<>(), comboSales = new ArrayList<>(), modelSales = new ArrayList<>();
        if (id != null || m.name != null) {
            backdropSales = merged(portalsBackdropSales, m.backdropSales);
            comboSales = merged(portalsComboSales, m.comboSales);
            modelSales = merged(portalsModelSales, m.modelSales);
            final double now = System.currentTimeMillis() / 1000.0;
            final ArrayList<Double> shown = new ArrayList<>();
            for (Sale sale : premium[0] ? backdropSales : modelSales) {
                if (now - sale.timestamp <= 7.0 * 86400.0) shown.add(sale.price);
            }
            info.salesMedian = median(shown);
            info.salesCount = shown.size();
            info.salesAreOfBackdrop = premium[0];
        }
        if (m.name != null) {
            info.collectionFloor = lower(info.collectionFloor, m.floors.collectionFloor);
            if (m.floors.modelFloor != null && (info.modelFloor == null || m.floors.modelFloor < info.modelFloor)) {
                info.modelFloor = m.floors.modelFloor;
                info.modelFloorMarket = MRKT;
            }
            info.backdropFloor = lower(info.backdropFloor, m.floors.backdropFloor);
            if (m.floors.backdropCenter != null) {
                info.backdropCenter = m.floors.backdropCenter;
                info.backdropEdge = m.floors.backdropEdge;
            }
        }
        final boolean monochrome = id != null && await(monochromeF, false);
        // Portals' own floors for the valuation: its sales are compared with its asks, not with MRKT's.
        final Double portalsModelFloor = model != null ? modelFloors.get(normalize(model)) : null;
        info.valuation = valuate(portalsFloor != null ? portalsFloor : info.collectionFloor, portalsModelFloor != null ? portalsModelFloor : info.modelFloor,
                backdrop, backdropAsk, info.modelBackdropFloor, backdropSales, comboSales, modelSales, modelFloors, monochrome, System.currentTimeMillis() / 1000.0);
        if (info.valuation != null) {
            info.usdRate = await(usd, null);
        }
        return info;
    }

    private static ArrayList<Sale> merged(List<Sale> a, List<Sale> b) {
        final ArrayList<Sale> all = new ArrayList<>(a);
        all.addAll(b);
        return mergeSales(all);
    }

    /** Price of the first listing whose attribute matches (Portals may ignore a filter), skipping gift #exceptNumber. */
    private static Double firstPrice(JSONArray results, String type, String value, int exceptNumber) {
        for (int i = 0; i < results.length(); i++) {
            JSONObject o = results.optJSONObject(i);
            if (o == null || !hasAttribute(o, type, value)) continue;
            if (exceptNumber >= 0 && o.has("external_collection_number") && o.optInt("external_collection_number", -1) == exceptNumber) continue;
            return number(o.opt("price"));
        }
        return null;
    }

    // ---- sales, model floors, monochrome, USD rate (iOS c5ac631e59 / 9d22771c63) ----

    private static final Map<String, Object[]> modelFloorsCache = new ConcurrentHashMap<>(); // collection id -> {time, Map}
    private static final Map<String, Object[]> salesCache = new ConcurrentHashMap<>();       // query -> {time, List<Sale>}
    private static final Map<String, Object[]> mrktSalesCache = new ConcurrentHashMap<>();   // query -> {time, List<Sale>}
    private static final Map<String, Boolean> monochromeCache = new ConcurrentHashMap<>();
    private static volatile Object[] usdRate; // {time, Double}
    private static volatile long mrktSalingRefusedAt;

    /** Every model's floor in the collection, by normalized name (/collections/filters); kept 10 min. */
    @SuppressWarnings("unchecked")
    private static Map<String, Double> modelFloors(Creds c, String collectionId, String shortName) throws Exception {
        final Object[] cached = modelFloorsCache.get(collectionId);
        if (cached != null && SystemClock.elapsedRealtime() - (Long) cached[0] < 600_000) {
            return (Map<String, Double>) cached[1];
        }
        final HashMap<String, Double> result = new HashMap<>();
        if (TextUtils.isEmpty(shortName)) return result;
        JSONObject json = portalsGet(c, "/collections/filters", map("short_names", shortName));
        JSONObject colls = json != null ? json.optJSONObject("collections") : null;
        JSONObject entry = colls != null ? colls.optJSONObject(shortName) : null;
        JSONArray models = entry != null ? entry.optJSONArray("models") : null;
        if (models == null) return result;
        for (int i = 0; i < models.length(); i++) {
            JSONObject item = models.optJSONObject(i);
            if (item == null) continue;
            String name = item.optString("name", null);
            Double floor = number(item.opt("floor_price"));
            if (name != null && floor != null && floor > 0) result.put(normalize(name), floor);
        }
        modelFloorsCache.put(collectionId, new Object[]{SystemClock.elapsedRealtime(), result});
        return result;
    }

    /** The 20 latest purchases in the collection with this model and / or backdrop (/market/actions/, signed-in only).
     *  Bundles are left out: their price is for several gifts. Kept 5 min. */
    @SuppressWarnings("unchecked")
    private static List<Sale> portalsSales(Creds c, String collectionId, String model, String backdrop) throws Exception {
        final String key = collectionId + "|" + (model != null ? model : "") + "|" + (backdrop != null ? backdrop : "");
        final Object[] cached = salesCache.get(key);
        if (cached != null && SystemClock.elapsedRealtime() - (Long) cached[0] < 300_000) {
            return (List<Sale>) cached[1];
        }
        final Map<String, String> p = map("offset", "0", "limit", "20", "action_types", "buy", "collection_ids", collectionId);
        if (model != null) p.put("filter_by_models", model);
        if (backdrop != null) p.put("filter_by_backdrops", backdrop);
        JSONObject json = portalsGet(c, "/market/actions/", p);
        JSONArray actions = json != null ? json.optJSONArray("actions") : null;
        if (actions == null) return new ArrayList<>();
        final ArrayList<Sale> result = new ArrayList<>();
        for (int i = 0; i < actions.length(); i++) {
            JSONObject action = actions.optJSONObject(i);
            if (action == null || !"purchase".equals(action.optString("type")) || action.optJSONObject("bundle") != null) continue;
            JSONObject nft = action.optJSONObject("nft");
            if (nft == null || !collectionId.equals(nft.optString("collection_id"))) continue;
            Double amount = number(action.opt("amount"));
            String created = action.optString("created_at", "");
            Double time = created.length() >= 19 ? parseUtcPrefix(created) : null;
            if (amount == null || amount <= 0 || time == null) continue;
            final Sale sale = new Sale();
            sale.price = amount;
            sale.timestamp = time;
            sale.number = nft.optInt("external_collection_number", 0);
            JSONArray attrs = nft.optJSONArray("attributes");
            if (attrs != null) {
                for (int j = 0; j < attrs.length(); j++) {
                    JSONObject a = attrs.optJSONObject(j);
                    if (a == null) continue;
                    if ("model".equals(a.optString("type"))) sale.model = a.optString("value", null);
                    else if ("backdrop".equals(a.optString("type"))) sale.backdrop = a.optString("value", null);
                }
            }
            result.add(sale);
        }
        Collections.sort(result, (x, y) -> Double.compare(y.timestamp, x.timestamp));
        salesCache.put(key, new Object[]{SystemClock.elapsedRealtime(), result});
        return result;
    }

    /** The 20 latest MRKT sales in the collection with this model and / or backdrop (POST /feed). Kept 5 min. */
    @SuppressWarnings("unchecked")
    private static List<Sale> mrktSales(Creds c, String collection, String model, String backdrop) throws Exception {
        final String key = collection + "|" + (model != null ? model : "") + "|" + (backdrop != null ? backdrop : "");
        final Object[] cached = mrktSalesCache.get(key);
        if (cached != null && SystemClock.elapsedRealtime() - (Long) cached[0] < 300_000) {
            return (List<Sale>) cached[1];
        }
        final JSONObject body = new JSONObject()
            .put("count", 20).put("cursor", "").put("collectionNames", new JSONArray().put(collection))
            .put("modelNames", model != null ? new JSONArray().put(model) : new JSONArray())
            .put("backdropNames", backdrop != null ? new JSONArray().put(backdrop) : new JSONArray())
            .put("number", JSONObject.NULL).put("type", new JSONArray().put("Sale"))
            .put("minPrice", JSONObject.NULL).put("maxPrice", JSONObject.NULL)
            .put("ordering", "Latest").put("lowToHigh", false);
        Object res = mrktCall(c, "POST", "/feed", body.toString(), 3);
        JSONArray items = res instanceof JSONObject ? ((JSONObject) res).optJSONArray("items") : null;
        if (items == null) return new ArrayList<>();
        final String collectionKey = normalize(collection);
        final ArrayList<Sale> result = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            if (item.has("type") && item.opt("type") instanceof String && !"sale".equals(item.optString("type").toLowerCase(Locale.ROOT))) continue;
            JSONObject gift = item.optJSONObject("gift");
            Double amount = mrktTon(item.opt("amount"));
            Double time = parseDate(item.opt("date"));
            if (gift == null || amount == null || time == null) continue;
            // The feed filters by collection, but its gifts name theirs too: skip any other.
            final String giftCollection = !gift.isNull("collectionName") ? gift.optString("collectionName") : !gift.isNull("collectionTitle") ? gift.optString("collectionTitle") : null;
            if (giftCollection != null && !normalize(giftCollection).equals(collectionKey)) continue;
            final Sale sale = new Sale();
            sale.price = amount;
            sale.timestamp = time;
            sale.number = gift.optInt("number", 0);
            sale.model = gift.isNull("modelName") ? null : gift.optString("modelName", null);
            sale.backdrop = gift.isNull("backdropName") ? null : gift.optString("backdropName", null);
            result.add(sale);
        }
        Collections.sort(result, (x, y) -> Double.compare(y.timestamp, x.timestamp));
        mrktSalesCache.put(key, new Object[]{SystemClock.elapsedRealtime(), result});
        return result;
    }

    /** Whether the model is black, grey or white: 70 % of its picture (Portals' own thumbnail) has almost no colour.
     *  Such models sold well above the others on a Black backdrop. */
    private static boolean isMonochrome(String shortName, String model) {
        if (TextUtils.isEmpty(shortName)) return false;
        final String key = shortName + "|" + normalize(model);
        final Boolean cached = monochromeCache.get(key);
        if (cached != null) return cached;
        final byte[] data = plainGet("https://storage.portal-market.com/portals-market/gifts/" + shortName + "/models/png/" + normalize(model) + ".png");
        if (data == null) return false;
        Bitmap image = null, small = null;
        try {
            image = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (image == null) return false;
            final int side = 32;
            small = Bitmap.createScaledBitmap(image, side, side, true);
            final int[] pixels = new int[side * side];
            small.getPixels(pixels, 0, side, 0, 0, side, side);
            int opaque = 0, achromatic = 0;
            for (int px : pixels) {
                if (Color.alpha(px) < 128) continue;
                final double red = Color.red(px) / 255.0, green = Color.green(px) / 255.0, blue = Color.blue(px) / 255.0;
                // Chroma: saturation times brightness, the spread between the channels.
                final double chroma = Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue));
                opaque++;
                if (chroma < 0.15) achromatic++;
            }
            if (opaque < 50) return false;
            final boolean result = (double) achromatic / opaque >= 0.7;
            monochromeCache.put(key, result);
            return result;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        } finally {
            if (small != null && small != image) small.recycle();
            if (image != null) image.recycle();
        }
    }

    /** The coin's dollar price now, from KuCoin's GRAM-USDT ticker; kept 5 minutes, the last one on failure. */
    private static Double currentUsdRate() {
        if (usdRate != null && SystemClock.elapsedRealtime() - (Long) usdRate[0] < 300_000) {
            return (Double) usdRate[1];
        }
        try {
            final byte[] data = plainGet("https://api.kucoin.com/api/v1/market/orderbook/level1?symbol=GRAM-USDT");
            if (data != null) {
                JSONObject json = new JSONObject(new String(data, "UTF-8"));
                JSONObject d = json.optJSONObject("data");
                Double rate = d != null ? number(d.opt("price")) : null;
                if (rate != null && rate > 0) {
                    usdRate = new Object[]{SystemClock.elapsedRealtime(), rate};
                    return rate;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return usdRate != null ? (Double) usdRate[1] : null;
    }

    /** A GET with no sign-in, for hosts that are not a market's API; the body on 200, else null. */
    private static byte[] plainGet(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            if (c.getResponseCode() != 200) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int r; (r = in.read(buffer)) != -1; ) out.write(buffer, 0, r);
            in.close();
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** "yyyy-MM-ddTHH:mm:ss" (first 19 chars) read as UTC, in Unix seconds. */
    private static Double parseUtcPrefix(String s) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            f.setLenient(false);
            Date d = f.parse(s.substring(0, 19));
            return d != null ? d.getTime() / 1000.0 : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** A market's timestamp: ISO 8601 with or without fractions and zone (UTC when it has none), or Unix seconds / ms. */
    static Double parseDate(Object v) {
        if (v instanceof Number) {
            final double raw = ((Number) v).doubleValue();
            return raw > 1e11 ? raw / 1000.0 : raw;
        }
        if (!(v instanceof String) || ((String) v).isEmpty()) return null;
        final String s = (String) v;
        try {
            final double raw = Double.parseDouble(s);
            return raw > 1e11 ? raw / 1000.0 : raw;
        } catch (NumberFormatException ignore) {
        }
        if (s.length() < 19) return null;
        final Double base = parseUtcPrefix(s);
        if (base == null) return null;
        int i = 19;
        double fraction = 0;
        if (i < s.length() && s.charAt(i) == '.') {
            int j = i + 1;
            while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
            if (j > i + 1) fraction = Double.parseDouble("0" + s.substring(i, j));
            i = j;
        }
        double offset = 0;
        if (i < s.length()) {
            final char sign = s.charAt(i);
            if (sign == '+' || sign == '-') {
                final String zone = s.substring(i + 1).replace(":", "");
                if (zone.length() >= 4) {
                    try {
                        offset = (Integer.parseInt(zone.substring(0, 2)) * 3600 + Integer.parseInt(zone.substring(2, 4)) * 60) * (sign == '-' ? -1 : 1);
                    } catch (NumberFormatException ignore) {
                    }
                }
            }
        }
        return base + fraction - offset;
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

    private static JSONArray search(Creds c, String collectionId, Map<String, String> extra, int limit) throws Exception {
        Map<String, String> p = map("offset", "0", "limit", String.valueOf(limit), "status", "listed", "sort_by", "price asc",
                "collection_ids", collectionId, "exclude_bundled", "true", "premarket_status", "all");
        p.putAll(extra);
        JSONObject res = portalsGet(c, "/nfts/search", p);
        JSONArray results = res != null ? res.optJSONArray("results") : null;
        return results != null ? results : new JSONArray();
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
            portalsPace.await();
            HashMap<String, String> h = new HashMap<>();
            h.put("Authorization", "tma " + (c.initData != null ? c.initData : ""));
            if (c.origin != null) {
                h.put("Origin", c.origin);
                h.put("Referer", c.origin + "/");
            }
            Http r = http("GET", url.toString(), h, null, null);
            if (r.status == 429) {
                portalsPace.slowDown();
                Thread.sleep((long) (1000 * (attempt + 1)));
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

    private static volatile String mrktToken, mrktTokenOrigin;
    private static final Map<String, String> mrktCookies = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Object mrktAuthLock = new Object();

    /** MRKT's name of the collection (its /gifts/collections list, kept 10 min); the given name when not found. */
    private static String mrktCollectionName(Creds c, String collection) throws Exception {
        if (mrktCollections == null || SystemClock.elapsedRealtime() - (Long) mrktCollections[0] >= 600_000) {
            JSONArray colls = firstArray(mrktCall(c, "GET", "/gifts/collections", null, 3), "collections", "models", "backdrops", "gifts", "items");
            if (colls != null && colls.length() > 0) mrktCollections = new Object[]{SystemClock.elapsedRealtime(), colls};
        }
        final JSONArray colls = mrktCollections != null ? (JSONArray) mrktCollections[1] : null;
        if (colls != null) {
            final String want = normalize(collection);
            for (int i = 0; i < colls.length(); i++) {
                JSONObject o = colls.optJSONObject(i);
                if (o != null && (want.equals(normalize(o.optString("name"))) || want.equals(normalize(o.optString("title"))))) {
                    return !TextUtils.isEmpty(o.optString("name")) ? o.optString("name") : collection;
                }
            }
        }
        return collection;
    }

    /** This gift's price when it is for sale on MRKT (POST /gifts/saling by its number). One attempt: that call may
     *  answer 429 to anything but MRKT's own page, and then it is not asked again for 10 minutes. */
    private static Double mrktListedPrice(Creds c, String collection, int number) throws Exception {
        if (mrktSalingRefusedAt != 0 && SystemClock.elapsedRealtime() - mrktSalingRefusedAt < 600_000) {
            return null;
        }
        final JSONObject saling = new JSONObject()
            .put("count", 5).put("cursor", "").put("collectionNames", new JSONArray().put(collection))
            .put("modelNames", new JSONArray()).put("backdropNames", new JSONArray()).put("symbolNames", new JSONArray())
            .put("number", number).put("minPrice", JSONObject.NULL).put("maxPrice", JSONObject.NULL)
            .put("ordering", "Price").put("lowToHigh", true).put("query", JSONObject.NULL);
        final Object res = mrktCall(c, "POST", "/gifts/saling", saling.toString(), 1);
        if (!(res instanceof JSONObject)) {
            mrktSalingRefusedAt = SystemClock.elapsedRealtime();
            return null;
        }
        mrktSalingRefusedAt = 0;
        JSONArray gifts = ((JSONObject) res).optJSONArray("gifts");
        if (gifts == null) return null;
        for (int i = 0; i < gifts.length(); i++) {
            JSONObject g = gifts.optJSONObject(i);
            if (g == null || g.optInt("number", -1) != number) continue;
            Double price = mrktTon(!g.isNull("salePrice") ? g.opt("salePrice") : g.opt("salePriceNanoTons"));
            if (price != null) return price;
        }
        return null;
    }

    private static void fillFromMrkt(Info info, Creds c, String collection, String name, String model, String backdrop) throws Exception {
        final JSONArray colls = mrktCollections != null ? (JSONArray) mrktCollections[1] : null;
        if (colls != null) {
            final String want = normalize(collection);
            for (int i = 0; i < colls.length(); i++) {
                JSONObject o = colls.optJSONObject(i);
                if (o != null && (want.equals(normalize(o.optString("name"))) || want.equals(normalize(o.optString("title"))))) {
                    info.collectionFloor = lower(info.collectionFloor, mrktTon(o.opt("floorPriceNanoTons")));
                }
            }
        }
        final String body = new JSONObject().put("collections", new JSONArray().put(name)).toString();
        if (model != null) {
            JSONArray models = firstArray(mrktCall(c, "POST", "/gifts/models", body, 3), "models", "items", "collections", "gifts");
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
                }
            }
        }
        JSONArray backdrops = firstArray(mrktCall(c, "POST", "/gifts/backdrops", body, 3), "backdrops", "items", "collections", "gifts");
        if (backdrops != null && backdrop != null) {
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
            }
        }
    }

    private static boolean mrktAuthenticate(Creds c) throws Exception {
        synchronized (mrktAuthLock) {
            if (mrktToken != null) return true;
            return mrktAuthenticateLocked(c);
        }
    }

    private static boolean mrktAuthenticateLocked(Creds c) throws Exception {
        final ArrayList<String> origins = new ArrayList<>();
        if (c.origin != null) origins.add(c.origin);
        if (!origins.contains(MRKT_ORIGIN)) origins.add(MRKT_ORIGIN);
        for (String origin : origins) {
            mrktCookies.clear();
            HashMap<String, String> h = new HashMap<>();
            h.put("Origin", origin);
            h.put("Referer", origin + "/");
            try {
                mrktPace.await();
                http("GET", origin + "/", h, null, mrktCookies);
            } catch (Exception ignore) {
            }
            String body = new JSONObject().put("data", c.initData).put("appId", JSONObject.NULL).toString();
            mrktPace.await();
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

    private static Object mrktCall(Creds c, String method, String path, String body, int attempts) throws Exception {
        for (int attempt = 0; attempt < attempts; attempt++) {
            mrktPace.await();
            final String origin = mrktTokenOrigin != null ? mrktTokenOrigin : MRKT_ORIGIN;
            HashMap<String, String> h = new HashMap<>();
            h.put("Origin", origin);
            h.put("Referer", origin + "/");
            if (mrktToken != null) h.put("Authorization", mrktToken);
            Http r = http(method, MRKT_API + path, h, body, mrktCookies);
            if (r.status == 429) {
                mrktPace.slowDown();
                if (attempt + 1 < attempts) Thread.sleep((long) (1000 * (attempt + 1)));
                continue;
            }
            if (r.status == 401 && attempt == 0 && attempts > 1) {
                // the token expired: sign in again once (a parallel call may already have)
                final String expired = mrktToken;
                synchronized (mrktAuthLock) {
                    if (mrktToken == null || mrktToken.equals(expired)) {
                        mrktToken = null;
                        if (!mrktAuthenticate(c)) return null;
                    }
                }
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

    /** Spaces one market's requests, from any thread: each takes the next free slot. After a 429 the gap doubles
     *  (up to 1.6 s) for a minute. */
    private static final class Pace {
        private final long base;
        private long gap, next, slowUntil;

        Pace(long baseMs) {
            base = gap = baseMs;
        }

        void await() throws InterruptedException {
            final long wait;
            synchronized (this) {
                final long now = SystemClock.elapsedRealtime();
                if (slowUntil != 0 && now > slowUntil) {
                    gap = base;
                    slowUntil = 0;
                }
                final long at = Math.max(now, next);
                next = at + gap;
                wait = at - now;
            }
            if (wait > 0) Thread.sleep(wait);
        }

        synchronized void slowDown() {
            gap = Math.min(gap * 2, 1600);
            slowUntil = SystemClock.elapsedRealtime() + 60_000;
        }
    }

    private static final class Http {
        int status;
        String body = "";
    }

    private static Http http(String method, String url, Map<String, String> headers, String json, Map<String, String> cookies) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", UA);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        }
        if (cookies != null) {
            final StringBuilder sb = new StringBuilder();
            synchronized (cookies) {
                for (Map.Entry<String, String> e : cookies.entrySet()) {
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(e.getKey()).append('=').append(e.getValue());
                }
            }
            if (sb.length() > 0) c.setRequestProperty("Cookie", sb.toString());
        }
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream out = c.getOutputStream();
            out.write(json.getBytes("UTF-8"));
            out.close();
        }
        Http h = new Http();
        final long t0 = SystemClock.elapsedRealtime();
        try {
            h.status = c.getResponseCode();
            if (BuildVars.LOGS_ENABLED) android.util.Log.d("AlkuMarket", method + " " + url.replaceAll("\\?.*", "") + " -> " + h.status + " in " + (SystemClock.elapsedRealtime() - t0) + " ms");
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
