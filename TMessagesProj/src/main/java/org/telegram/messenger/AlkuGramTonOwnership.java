package org.telegram.messenger;

import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AlkuGram: who really holds collectibles on chain, read from fragment.com and toncenter.com. Port of iOS
 * {@code AlkuGramTonRentals} and {@code AlkuGramNumberOwnership}:
 * <ul>
 * <li>an anonymous +888 number: an ordinary wallet means it is the user's own, a non-wallet contract is how rental
 * services hold numbers they lend out, and a wallet holding many numbers is a number farm (unless the user's own
 * username or linked wallet is on it);</li>
 * <li>collectible usernames: a rental service keeps a rented name on a separate highload wallet or contract;</li>
 * <li>gifts: rental services move the gift NFT onto a per-rental contract that sends it back when the term ends.</li>
 * </ul>
 * toncenter.com and tonapi.io answer one request per second each without an API key, so each has its own queue; the
 * wallet checks and NFT counts ask both and take the first answer, the gift rental check needs toncenter's code
 * hashes.
 */
public final class AlkuGramTonOwnership {

    private AlkuGramTonOwnership() {
    }

    // region toncenter queue

    private static final ExecutorService queue = Executors.newSingleThreadExecutor();
    private static final ExecutorService tonapiQueue = Executors.newSingleThreadExecutor();

    private static JSONObject tonapi(String path) {
        for (int attempt = 0; attempt < 2; attempt++) {
            int status = 0;
            String body = null;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL("https://tonapi.io" + path).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);
                status = connection.getResponseCode();
                if (status == 200) {
                    body = read(connection.getInputStream());
                }
                connection.disconnect();
            } catch (Exception e) {
                FileLog.e(e);
            }
            try {
                Thread.sleep(1100);
            } catch (InterruptedException ignore) {
            }
            if (status != 429) {
                try {
                    return body != null ? new JSONObject(body) : null;
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** Asks toncenter and tonapi at once (each on its queue) and returns the first non-null answer. Blocks. */
    private static <T> T race(java.util.concurrent.Callable<T> toncenterCall, java.util.concurrent.Callable<T> tonapiCall) {
        final Object lock = new Object();
        final Object[] result = new Object[1];
        final int[] finished = {0};
        final Runnable[] runners = new Runnable[2];
        final java.util.concurrent.Callable<?>[] calls = {toncenterCall, tonapiCall};
        for (int i = 0; i < 2; i++) {
            final java.util.concurrent.Callable<?> call = calls[i];
            runners[i] = () -> {
                Object value = null;
                try {
                    value = call.call();
                } catch (Exception e) {
                    FileLog.e(e);
                }
                synchronized (lock) {
                    finished[0]++;
                    if (result[0] == null && value != null) result[0] = value;
                    lock.notifyAll();
                }
            };
        }
        queue.execute(runners[0]);
        tonapiQueue.execute(runners[1]);
        synchronized (lock) {
            final long deadline = SystemClock.elapsedRealtime() + 60_000;
            while (result[0] == null && finished[0] < 2) {
                final long left = deadline - SystemClock.elapsedRealtime();
                if (left <= 0) break;
                try {
                    lock.wait(left);
                } catch (InterruptedException ignore) {
                    break;
                }
            }
            //noinspection unchecked
            return (T) result[0];
        }
    }

    /** Runs a toncenter-only call on the gift queue, which keeps toncenter's keyless one-request-per-second budget. */
    private static <T> T queueCall(java.util.concurrent.Callable<T> call) {
        try {
            return queue.submit(call).get();
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static JSONObject toncenter(String path, Map<String, String> query) {
        final StringBuilder url = new StringBuilder("https://toncenter.com").append(path);
        char sep = '?';
        try {
            for (Map.Entry<String, String> e : query.entrySet()) {
                url.append(sep).append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8"));
                sep = '&';
            }
        } catch (Exception ignore) {
        }
        // with the user's own key (AlkuGramToncenterKey) toncenter allows ten requests a second instead of one
        String apiKey = AlkuGramToncenterKey.get();
        for (int attempt = 0; attempt < 2; attempt++) {
            int status = 0;
            String body = null;
            final boolean withKey = apiKey != null;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL(url.toString()).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);
                if (withKey) {
                    connection.setRequestProperty("X-API-Key", apiKey);
                }
                status = connection.getResponseCode();
                if (status == 200) {
                    body = read(connection.getInputStream());
                }
                connection.disconnect();
            } catch (Exception e) {
                FileLog.e(e);
            }
            try {
                Thread.sleep(withKey ? 110 : 1100);
            } catch (InterruptedException ignore) {
            }
            if (withKey && (status == 401 || status == 403)) {
                // the key was revoked or is wrong: the same request again, without it
                apiKey = null;
                attempt--;
                continue;
            }
            if (status != 429) {
                try {
                    return body != null ? new JSONObject(body) : null;
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String read(InputStream in) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        for (int r; (r = in.read(buffer)) != -1; ) out.write(buffer, 0, r);
        in.close();
        return out.toString("UTF-8");
    }

    private static Map<String, String> q(String... pairs) {
        final LinkedHashMap<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
        return map;
    }

    // endregion

    // region addresses

    /** {@code workchain:hex} of a TON address given in user-friendly or raw form. */
    public static String rawAddress(String address) {
        if (address == null) return null;
        if (address.contains(":")) return address.toLowerCase();
        try {
            final byte[] data = Base64.decode(address.replace('-', '+').replace('_', '/'), Base64.DEFAULT);
            if (data.length != 36) return null;
            final StringBuilder hex = new StringBuilder();
            for (int i = 2; i < 34; i++) hex.append(String.format("%02x", data[i] & 0xff));
            return (int) data[1] + ":" + hex;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean sameAddress(String a, String b) {
        final String ra = rawAddress(a), rb = rawAddress(b);
        return ra != null && ra.equals(rb);
    }

    // region sales

    /**
     * Where an NFT is up for sale, which is not a rental although the NFT has left its owner's wallet too:
     * GetGems (and marketplaces on its contracts) hold it on a sale or auction contract ({@code nft_sale_*},
     * {@code nft_auction_*}); Fragment keeps a username or number on its own teleitem and its page says "For sale" or
     * "On auction"; Marketapp's factory deploys a listing contract for it, which deploys a contract with the same code
     * for each renter. Port of iOS {@code AlkuGramNftSaleVenue}.
     */
    public static final int SALE_GETGEMS = 0, SALE_GETGEMS_AUCTION = 1, SALE_FRAGMENT = 2, SALE_FRAGMENT_AUCTION = 3, SALE_MARKETPLACE = 4, SALE_MARKETAPP_LISTING = 5;

    /** A short label for a gift's ribbon. */
    public static String saleShortTitle(int sale) {
        switch (sale) {
            case SALE_GETGEMS:
            case SALE_GETGEMS_AUCTION:
                return "GetGems";
            case SALE_FRAGMENT:
            case SALE_FRAGMENT_AUCTION:
                return "Fragment";
            case SALE_MARKETAPP_LISTING:
                return "Marketapp";
            default:
                return AlkuGramLang.alkuL("маркет", "market", "市场", "السوق");
        }
    }

    /** Where and how it is sold, e.g. "на продаже на GetGems". */
    public static String saleTitle(int sale) {
        switch (sale) {
            case SALE_GETGEMS:
                return AlkuGramLang.alkuL("на продаже на GetGems", "for sale on GetGems", "在 GetGems 出售", "معروض للبيع على GetGems");
            case SALE_GETGEMS_AUCTION:
                return AlkuGramLang.alkuL("на аукционе GetGems", "at auction on GetGems", "在 GetGems 拍卖", "في مزاد على GetGems");
            case SALE_FRAGMENT:
                return AlkuGramLang.alkuL("на продаже на Fragment", "for sale on Fragment", "在 Fragment 出售", "معروض للبيع على Fragment");
            case SALE_FRAGMENT_AUCTION:
                return AlkuGramLang.alkuL("на аукционе Fragment", "at auction on Fragment", "在 Fragment 拍卖", "في مزاد على Fragment");
            case SALE_MARKETAPP_LISTING:
                return AlkuGramLang.alkuL("выставлен на Marketapp", "listed on Marketapp", "已在 Marketapp 上架", "مدرج على Marketapp");
            default:
                return AlkuGramLang.alkuL("на продаже на маркетплейсе", "for sale on a marketplace", "在市场出售", "معروض للبيع في سوق");
        }
    }

    /** A sentence for the collectible's info sheet. */
    public static String saleNote(int sale) {
        switch (sale) {
            case SALE_GETGEMS:
                return AlkuGramLang.alkuL("🏷 На продаже на GetGems: лежит на контракте продажи, это не аренда", "🏷 For sale on GetGems: held by a sale contract, not a rental", "🏷 在 GetGems 出售中：由售卖合约持有，非租用", "🏷 معروض للبيع على GetGems: محفوظ في عقد البيع، وليس تأجيرًا");
            case SALE_GETGEMS_AUCTION:
                return AlkuGramLang.alkuL("🏷 На аукционе GetGems: лежит на контракте аукциона, это не аренда", "🏷 At auction on GetGems: held by an auction contract, not a rental", "🏷 在 GetGems 拍卖中：由拍卖合约持有，非租用", "🏷 في مزاد على GetGems: محفوظ في عقد المزاد، وليس تأجيرًا");
            case SALE_FRAGMENT:
                return AlkuGramLang.alkuL("🏷 На продаже на Fragment по фиксированной цене, это не аренда", "🏷 For sale on Fragment at a fixed price, not a rental", "🏷 在 Fragment 以固定价格出售，非租用", "🏷 معروض للبيع على Fragment بسعر ثابت، وليس تأجيرًا");
            case SALE_FRAGMENT_AUCTION:
                return AlkuGramLang.alkuL("🏷 На аукционе Fragment, это не аренда", "🏷 At auction on Fragment, not a rental", "🏷 在 Fragment 拍卖，非租用", "🏷 في المزاد على Fragment، ليس إيجارًا");
            case SALE_MARKETAPP_LISTING:
                return AlkuGramLang.alkuL("🏷 Выставлен на Marketapp: лежит на контракте-витрине, сейчас никому не сдан", "🏷 Listed on Marketapp: held by its listing contract, not rented out right now", "🏷 已在 Marketapp 上架：由挂牌合约持有，目前未出租", "🏷 معروض على Marketapp: محفوظ في عقد العرض، غير مؤجر حاليًا");
            default:
                return AlkuGramLang.alkuL("🏷 На продаже: лежит на контракте продажи маркетплейса, это не аренда", "🏷 For sale: held by a marketplace's sale contract, not a rental", "🏷 出售中：由市场售卖合约持有，非租用", "🏷 للبيع: محفوظ في عقد بيع السوق، وليس تأجيرًا");
        }
    }

    /** Marketapp's factory (raw, upper case), which deploys a listing contract for every NFT put up there, and its code. */
    private static final Set<String> MARKETAPP_FACTORIES = new HashSet<>(Arrays.asList(
        "0:EE007F6B7BF272A50821E2558373FB1C0C64EAA62951E008EAC7F3451A516E46"
    ));
    private static final Set<String> MARKETAPP_FACTORY_CODE_HASHES = new HashSet<>(Arrays.asList(
        "7Jj1I3I5zySNPpF+cFblB8ZjAoxhfwCv9rjbO6kxtN0="
    ));

    /** Account kinds from {@link #classifyHolder}: a sale is {@code HOLDER_SALE + SALE_*}. */
    private static final int HOLDER_WALLET = 0, HOLDER_RENTAL = 1, HOLDER_CONTRACT = 2, HOLDER_SALE = 10;

    private static int saleVenue(JSONArray interfaces) {
        for (int i = 0; interfaces != null && i < interfaces.length(); i++) {
            final String it = interfaces.optString(i);
            if (it.startsWith("nft_sale") || it.startsWith("nft_auction")) {
                final boolean getgems = it.contains("getgems");
                if (it.startsWith("nft_auction")) return getgems ? SALE_GETGEMS_AUCTION : SALE_MARKETPLACE;
                return getgems ? SALE_GETGEMS : SALE_MARKETPLACE;
            }
        }
        return -1;
    }

    private static JSONObject accountState(String address) {
        final JSONObject json = toncenter("/api/v3/accountStates", q("address", address, "include_boc", "false"));
        final JSONArray accounts = json != null ? json.optJSONArray("accounts") : null;
        return accounts != null ? accounts.optJSONObject(0) : null;
    }

    private static JSONObject firstTransaction(String address) {
        final JSONObject transactions = toncenter("/api/v3/transactions", q("account", address, "limit", "1", "sort", "asc"));
        final JSONArray list = transactions != null ? transactions.optJSONArray("transactions") : null;
        return list != null ? list.optJSONObject(0) : null;
    }

    /** Whether a highload-v2-like contract was deployed by Marketapp's factory (the per-renter ones by the listing). */
    private static boolean isMarketappListing(String address) {
        final JSONObject first = firstTransaction(address);
        final JSONObject inMsg = first != null ? first.optJSONObject("in_msg") : null;
        final String source = inMsg != null ? inMsg.optString("source", null) : null;
        if (source == null) return false;
        if (MARKETAPP_FACTORIES.contains(source.toUpperCase())) return true;
        final JSONObject account = accountState(source);
        return account != null && MARKETAPP_FACTORY_CODE_HASHES.contains(account.optString("code_hash"));
    }

    /**
     * What kind of account holds an NFT (toncenter): a wallet, a rental contract, a sale ({@code HOLDER_SALE + SALE_*},
     * a Marketapp listing included) or another contract; null when unknown. {@code deployedCodeIfGone}: a destroyed
     * account is judged by the code it was deployed with (a rental contract destroys itself when it returns the NFT).
     */
    private static Integer classifyHolder(String address, boolean deployedCodeIfGone) {
        final JSONObject account = accountState(address);
        if (account == null) return null;
        final JSONArray interfaces = account.optJSONArray("interfaces");
        final int venue = saleVenue(interfaces);
        if (venue >= 0) return HOLDER_SALE + venue;
        if (RENTAL_CODE_HASHES.contains(account.optString("code_hash"))) return HOLDER_RENTAL;
        boolean highload = false, wallet = false;
        for (int i = 0; interfaces != null && i < interfaces.length(); i++) {
            final String it = interfaces.optString(i);
            if ("wallet_highload_v2".equals(it)) highload = true;
            if (it.startsWith("wallet_v") || it.startsWith("wallet_highload_v3") || it.contains("multisig")) wallet = true;
        }
        if (highload) return isMarketappListing(address) ? HOLDER_SALE + SALE_MARKETAPP_LISTING : HOLDER_RENTAL;
        if (wallet) return HOLDER_WALLET;
        if (!"active".equals(account.optString("status"))) {
            if (deployedCodeIfGone) {
                final JSONObject first = firstTransaction(address);
                final JSONObject after = first != null ? first.optJSONObject("account_state_after") : null;
                if (after != null && RENTAL_CODE_HASHES.contains(after.optString("code_hash"))) return HOLDER_RENTAL;
            }
            return HOLDER_WALLET;
        }
        return HOLDER_CONTRACT;
    }

    // endregion

    /**
     * A lot's page on Fragment: {owner address or null, sale (Integer SALE_FRAGMENT / SALE_FRAGMENT_AUCTION) or null}.
     * The owner is the first wallet link after "Owner", which a lot for sale or at auction does not show; null when
     * the page could not be read.
     */
    private static Object[] fragmentLot(String path) {
        try {
            final HttpURLConnection connection = (HttpURLConnection) new URL("https://fragment.com/" + path).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36");
            if (connection.getResponseCode() != 200) return null;
            final String html = read(connection.getInputStream());
            Integer sale = null;
            final int statusAt = html.indexOf("tm-section-header-status");
            if (statusAt >= 0) {
                final int open = html.indexOf('>', statusAt);
                final int close = open >= 0 ? html.indexOf('<', open) : -1;
                if (open >= 0 && close > open) {
                    final String status = html.substring(open + 1, close).trim().toLowerCase();
                    if ("for sale".equals(status)) sale = SALE_FRAGMENT;
                    else if ("on auction".equals(status)) sale = SALE_FRAGMENT_AUCTION;
                }
            }
            return new Object[]{fragmentOwnerIn(html), sale};
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    /** The owner address a lot's page shows for a sold number or username: the first wallet link after "Owner". */
    private static String fragmentOwnerIn(String html) {
        {
            final int owner = html.indexOf(">Owner</th>");
            if (owner < 0) return null;
            final String tail = html.substring(owner);
            final int wallet = tail.indexOf("class=\"tm-wallet\"");
            if (wallet < 0) return null;
            final String before = tail.substring(0, wallet);
            final int href = before.lastIndexOf("href=\"");
            if (href < 0) return null;
            String link = before.substring(href + 6);
            final int quote = link.indexOf('"');
            if (quote >= 0) link = link.substring(0, quote);
            final String last = link.substring(link.lastIndexOf('/') + 1);
            return last.length() >= 48 ? last : null;
        }
    }

    /** Wallet code or an undeployed address: true; any other active contract: false; unknown: null. */
    private static Boolean isWalletAddress(String address) {
        return race(() -> isWalletAddressToncenter(address), () -> {
            final JSONObject json = tonapi("/v2/accounts/" + address);
            if (json == null || json.has("error")) return null;
            if (json.optBoolean("is_wallet")) return true;
            final String status = json.optString("status");
            if ("active".equals(status)) return false;
            if ("uninit".equals(status) || "nonexist".equals(status)) return true;
            return null;
        });
    }

    private static Boolean isWalletAddressToncenter(String address) {
        final JSONObject json = toncenter("/api/v2/getWalletInformation", q("address", address));
        final JSONObject result = json != null ? json.optJSONObject("result") : null;
        if (result == null) return null;
        if (result.optBoolean("wallet")) return true;
        final String state = result.optString("account_state");
        if ("active".equals(state)) return false;
        if ("uninitialized".equals(state) || "uninit".equals(state) || "nonexist".equals(state)) return true;
        return null;
    }

    // endregion

    // region +888 numbers

    private static final String NUMBERS_COLLECTION = "0:0E41DC1DC3C9067ED24248580E12B3359818D83DEE0304FABCF80845EAFAFDB2";
    private static final String USERNAMES_COLLECTION = "0:80D78A35F955A14B679FAA887FF4CD5BFC0F43B4A4EEA2A7E6927F3701B273C2";
    public static final int FARM_THRESHOLD = 5;

    public static final class NumberOwnership {
        public final String address;
        /** False: a smart contract that is not a wallet (the number is rented). */
        public final boolean wallet;
        /** Anonymous numbers on the wallet, -1 if unknown. */
        public final int numberCount;
        public final Set<String> usernames;
        /** Up for sale ({@code SALE_*}, a Marketapp listing included), which is not a rental; -1 otherwise. */
        public final int sale;

        NumberOwnership(String address, boolean wallet, int numberCount, Set<String> usernames) {
            this(address, wallet, numberCount, usernames, -1);
        }

        NumberOwnership(String address, boolean wallet, int numberCount, Set<String> usernames, int sale) {
            this.address = address;
            this.wallet = wallet;
            this.numberCount = numberCount;
            this.usernames = usernames;
            this.sale = sale;
        }

        public static final int OWNED_CONFIRMED = 0, OWNED = 1, RENTED = 2, ON_SALE = 3;

        /** {@link #OWNED_CONFIRMED}, {@link #OWNED}, {@link #RENTED} or {@link #ON_SALE} (see {@link #sale}). */
        public int verdict(List<String> userUsernames, String linkedWallet) {
            if (sale >= 0) return ON_SALE;
            if (!wallet) return RENTED;
            for (String name : userUsernames) {
                if (usernames.contains(name.toLowerCase())) return OWNED_CONFIRMED;
            }
            if (linkedWallet != null && sameAddress(linkedWallet, address)) return OWNED_CONFIRMED;
            if (numberCount >= FARM_THRESHOLD) return RENTED;
            return OWNED;
        }

        public boolean isFarm() {
            return wallet && numberCount >= FARM_THRESHOLD;
        }
    }

    private static final HashMap<String, Object[]> numberCache = new HashMap<>();

    /** The on-chain owner of a +888 number (digits only); {@code done} gets null when unknown. UI thread callback. */
    public static void numberOwnership(String phone, Utilities.Callback<NumberOwnership> done) {
        final String number = phone == null ? "" : phone.replaceAll("\\D", "");
        if (!number.startsWith("888") || number.length() <= 3) {
            done.run(null);
            return;
        }
        synchronized (numberCache) {
            final Object[] cached = numberCache.get(number);
            if (cached != null && SystemClock.elapsedRealtime() - (Long) cached[1] < 10 * 60_000) {
                done.run((NumberOwnership) cached[0]);
                return;
            }
        }
        Utilities.globalQueue.postRunnable(() -> {
            final Object[] lot = fragmentLot("number/" + number);
            if (lot != null && lot[1] != null) {
                final NumberOwnership onSale = new NumberOwnership(null, false, -1, new HashSet<>(), (Integer) lot[1]);
                synchronized (numberCache) {
                    numberCache.put(number, new Object[]{onSale, SystemClock.elapsedRealtime()});
                }
                AndroidUtilities.runOnUIThread(() -> done.run(onSale));
                return;
            }
            final String address = lot != null ? (String) lot[0] : null;
            if (address == null) {
                AndroidUtilities.runOnUIThread(() -> done.run(null));
                return;
            }
            Utilities.globalQueue.postRunnable(() -> {
                final Boolean isWallet = isWalletAddress(address);
                NumberOwnership result = null;
                if (isWallet != null) {
                    if (!isWallet) {
                        // a sale or Marketapp listing contract is not a rental
                        final Integer holder = queueCall(() -> classifyHolder(address, false));
                        final int sale = holder != null && holder >= HOLDER_SALE ? holder - HOLDER_SALE : -1;
                        result = new NumberOwnership(address, false, -1, new HashSet<>(), sale);
                    } else {
                        final Integer numberCount = race(() -> {
                            final JSONObject numbers = toncenter("/api/v3/nft/items", q("owner_address", address, "collection_address", NUMBERS_COLLECTION, "limit", "1000"));
                            final JSONArray items = numbers != null ? numbers.optJSONArray("nft_items") : null;
                            return items != null ? items.length() : null;
                        }, () -> {
                            final JSONObject numbers = tonapi("/v2/accounts/" + address + "/nfts?collection=" + NUMBERS_COLLECTION + "&limit=1000");
                            final JSONArray items = numbers != null ? numbers.optJSONArray("nft_items") : null;
                            return items != null ? items.length() : null;
                        });
                        final Set<String> usernames = race(() -> {
                            final JSONObject names = toncenter("/api/v3/nft/items", q("owner_address", address, "collection_address", USERNAMES_COLLECTION, "limit", "1000"));
                            return names != null && names.has("nft_items") ? usernamesOf(names) : null;
                        }, () -> {
                            final JSONObject names = tonapi("/v2/accounts/" + address + "/nfts?collection=" + USERNAMES_COLLECTION + "&limit=1000");
                            final JSONArray items = names != null ? names.optJSONArray("nft_items") : null;
                            if (items == null) return null;
                            final HashSet<String> set = new HashSet<>();
                            for (int i = 0; i < items.length(); i++) {
                                final JSONObject metadata = items.optJSONObject(i) != null ? items.optJSONObject(i).optJSONObject("metadata") : null;
                                String name = metadata != null ? metadata.optString("name") : "";
                                if (name.startsWith("@")) name = name.substring(1);
                                if (!name.isEmpty()) set.add(name.toLowerCase());
                            }
                            return set;
                        });
                        result = new NumberOwnership(address, true, numberCount != null ? numberCount : -1, usernames != null ? usernames : new HashSet<>());
                    }
                    synchronized (numberCache) {
                        numberCache.put(number, new Object[]{result, SystemClock.elapsedRealtime()});
                    }
                }
                final NumberOwnership finalResult = result;
                AndroidUtilities.runOnUIThread(() -> done.run(finalResult));
            });
        });
    }

    private static Set<String> usernamesOf(JSONObject json) {
        final HashSet<String> result = new HashSet<>();
        final JSONArray items = json != null ? json.optJSONArray("nft_items") : null;
        for (int i = 0; items != null && i < items.length(); i++) {
            final JSONObject content = items.optJSONObject(i) != null ? items.optJSONObject(i).optJSONObject("content") : null;
            final String uri = content != null ? content.optString("uri") : "";
            final int at = uri.indexOf("/username/");
            if (at >= 0) {
                final String name = uri.substring(at + 10).replace(".json", "");
                if (!name.isEmpty()) result.add(name.toLowerCase());
            }
        }
        return result;
    }

    // endregion

    // region usernames

    /** A username up for sale is {@code USERNAME_ON_SALE + SALE_*}. */
    public static final int USERNAME_OWNED = 0, USERNAME_UNKNOWN = 1, USERNAME_RENTED = 2, USERNAME_ON_SALE = 10;
    private static final HashMap<String, Object[]> usernameCache = new HashMap<>();

    /**
     * Verdicts for collectible usernames (lowercased name → {@link #USERNAME_OWNED} etc.); plain usernames are absent.
     * {@code ownWallets}: the linked wallet, the wallet of the user's own +888 number.
     */
    public static void usernameOwnership(List<String> usernames, List<String> ownWallets, Utilities.Callback<Map<String, Integer>> done) {
        final ArrayList<String> names = new ArrayList<>();
        for (String name : usernames) {
            final String n = name.toLowerCase();
            if (!names.contains(n)) names.add(n);
        }
        if (names.isEmpty()) {
            done.run(null);
            return;
        }
        final String key = TextUtils.join(",", names);
        Utilities.globalQueue.postRunnable(() -> {
            Map<String, Object[]> owners = null;
            synchronized (usernameCache) {
                final Object[] cached = usernameCache.get(key);
                if (cached != null && SystemClock.elapsedRealtime() - (Long) cached[1] < 10 * 60_000) {
                    //noinspection unchecked
                    owners = (Map<String, Object[]>) cached[0];
                }
            }
            if (owners == null) {
                final HashMap<String, String> addressByName = new HashMap<>();
                final HashMap<String, Object[]> result = new HashMap<>();
                for (String name : names) {
                    final Object[] lot = fragmentLot("username/" + name);
                    if (lot == null) continue;
                    if (lot[1] != null) {
                        result.put(name, new Object[]{"", HOLDER_SALE + (Integer) lot[1]});
                    } else if (lot[0] != null) {
                        addressByName.put(name, (String) lot[0]);
                    }
                }
                // owner[1]: HOLDER_WALLET, HOLDER_RENTAL or HOLDER_SALE + SALE_*
                final HashMap<String, Integer> holderByAddress = new HashMap<>();
                for (Map.Entry<String, String> e : addressByName.entrySet()) {
                    Integer holder = holderByAddress.get(e.getValue());
                    if (holder == null && !holderByAddress.containsKey(e.getValue())) {
                        holder = queueCall(() -> classifyHolder(e.getValue(), false));
                        if (holder == null) {
                            final Boolean rental = holderIsRental(e.getValue());
                            holder = rental == null ? null : (rental ? HOLDER_RENTAL : HOLDER_WALLET);
                        } else if (holder == HOLDER_CONTRACT) {
                            holder = HOLDER_RENTAL;
                        }
                        holderByAddress.put(e.getValue(), holder);
                    }
                    if (holder != null) result.put(e.getKey(), new Object[]{e.getValue(), holder});
                }
                owners = result;
                synchronized (usernameCache) {
                    usernameCache.put(key, new Object[]{owners, SystemClock.elapsedRealtime()});
                }
            }
            final Map<String, Object[]> finalOwners = owners;
            final HashSet<String> ownRaw = new HashSet<>();
            for (String w : ownWallets) {
                final String raw = rawAddress(w);
                if (raw != null) ownRaw.add(raw);
            }
            final HashMap<String, Integer> perWallet = new HashMap<>();
            for (Object[] owner : finalOwners.values()) {
                if ((Integer) owner[1] == HOLDER_WALLET) {
                    final String raw = rawAddress((String) owner[0]);
                    if (raw != null) perWallet.put(raw, perWallet.getOrDefault(raw, 0) + 1);
                }
            }
            final HashMap<String, Integer> verdicts = new HashMap<>();
            for (Map.Entry<String, Object[]> e : finalOwners.entrySet()) {
                final int holder = (Integer) e.getValue()[1];
                if (holder >= HOLDER_SALE) {
                    verdicts.put(e.getKey(), USERNAME_ON_SALE + holder - HOLDER_SALE);
                } else if (holder == HOLDER_RENTAL) {
                    verdicts.put(e.getKey(), USERNAME_RENTED);
                } else {
                    final String raw = rawAddress((String) e.getValue()[0]);
                    verdicts.put(e.getKey(), raw != null && (ownRaw.contains(raw) || perWallet.getOrDefault(raw, 0) >= 2) ? USERNAME_OWNED : USERNAME_UNKNOWN);
                }
            }
            AndroidUtilities.runOnUIThread(() -> done.run(verdicts.isEmpty() ? null : verdicts));
        });
    }

    /** True: a highload v2 wallet or another non-wallet contract; false: a standard wallet; null: unknown. */
    private static Boolean holderIsRental(String address) {
        return race(() -> {
            final JSONObject json = toncenter("/api/v3/accountStates", q("address", address, "include_boc", "false"));
            final JSONArray accounts = json != null ? json.optJSONArray("accounts") : null;
            final JSONObject account = accounts != null ? accounts.optJSONObject(0) : null;
            return account != null ? holderKind(account.optJSONArray("interfaces"), account.optString("status")) : null;
        }, () -> {
            final JSONObject json = tonapi("/v2/accounts/" + address);
            if (json == null || json.has("error")) return null;
            return holderKind(json.optJSONArray("interfaces"), json.optString("status"));
        });
    }

    private static Boolean holderKind(JSONArray interfaces, String status) {
        boolean highload = false, wallet = false;
        for (int i = 0; interfaces != null && i < interfaces.length(); i++) {
            final String it = interfaces.optString(i);
            if ("wallet_highload_v2".equals(it)) highload = true;
            if (it.startsWith("wallet_v") || it.startsWith("wallet_highload_v3") || it.contains("multisig")) wallet = true;
        }
        if (highload) return true;
        if (wallet) return false;
        return "active".equals(status);
    }

    // endregion

    // region gift rentals

    /** A gift up for sale (or listed on Marketapp) is {@code GIFT_ON_SALE + SALE_*}. */
    public static final int GIFT_NOT_RENTED = 0, GIFT_RENTED = 1, GIFT_RETURNED = 2, GIFT_ON_SALE = 10;
    /** Code hashes of the per-rental contracts seen holding gifts and numbers. */
    private static final Set<String> RENTAL_CODE_HASHES = new HashSet<>(Arrays.asList(
        "7Zoi0+jCVvzuR22v+YSt64jlmx10voy77J+DE9R4hVM=",
        "EqNWTBJkEgG/eZu4Z0MlCGGsgpFcst4F/hZVywYuIko="
    ));
    private static final HashMap<String, Object[]> giftStates = new HashMap<>();
    private static final HashSet<String> giftPending = new HashSet<>();

    /**
     * The rental state of an on-chain gift (its NFT address) if it was checked within the last 30 minutes; otherwise
     * starts a check and returns -1. {@link NotificationCenter#alkuGramGiftRentalUpdated} reports each finished check.
     */
    public static int giftRentalState(String giftAddress) {
        if (TextUtils.isEmpty(giftAddress)) return -1;
        synchronized (giftStates) {
            final Object[] entry = giftStates.get(giftAddress);
            if (entry != null && SystemClock.elapsedRealtime() - (Long) entry[1] < 30 * 60_000) {
                return (Integer) entry[0];
            }
            if (!giftPending.add(giftAddress)) return -1;
        }
        queue.execute(() -> {
            final Integer state = checkGift(giftAddress);
            synchronized (giftStates) {
                giftPending.remove(giftAddress);
                if (state != null) giftStates.put(giftAddress, new Object[]{state, SystemClock.elapsedRealtime()});
            }
            if (state != null) {
                AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramGiftRentalUpdated, giftAddress));
            }
        });
        return -1;
    }

    private static Integer checkGift(String address) {
        final JSONObject items = toncenter("/api/v3/nft/items", q("address", address, "limit", "1"));
        final JSONArray list = items != null ? items.optJSONArray("nft_items") : null;
        final JSONObject item = list != null ? list.optJSONObject(0) : null;
        if (item == null) return null;
        final String owner = item.isNull("owner_address") ? null : item.optString("owner_address", null);
        if (owner == null) {
            // a teleitem has no owner while Fragment's own first auction for it runs
            return item.optBoolean("on_sale") ? GIFT_ON_SALE + SALE_FRAGMENT_AUCTION : null;
        }
        final Integer holder = classifyHolder(owner, false);
        if (holder == null) return null;
        if (holder >= HOLDER_SALE) return GIFT_ON_SALE + holder - HOLDER_SALE;
        if (holder == HOLDER_RENTAL) return GIFT_RENTED;
        final JSONObject transfers = toncenter("/api/v3/nft/transfers", q("item_address", address, "limit", "1", "sort", "desc"));
        final JSONArray transferList = transfers != null ? transfers.optJSONArray("nft_transfers") : null;
        final JSONObject last = transferList != null ? transferList.optJSONObject(0) : null;
        final String previousOwner = last != null ? last.optString("old_owner", null) : null;
        if (previousOwner == null) return GIFT_NOT_RENTED;
        final Integer previous = classifyHolder(previousOwner, true);
        return previous != null && previous == HOLDER_RENTAL ? GIFT_RETURNED : GIFT_NOT_RENTED;
    }

    // endregion

    // region notes for the Fragment info sheet

    /** The line shown for a username verdict ({@link #USERNAME_OWNED} etc.), as in the collectible username sheet. */
    public static String usernameNoteText(int verdict) {
        if (verdict >= USERNAME_ON_SALE) {
            return saleNote(verdict - USERNAME_ON_SALE);
        }
        switch (verdict) {
            case USERNAME_OWNED:
                return AlkuGramLang.alkuL("✅ Свой: лежит на кошельке пользователя вместе с другими его юзернеймами", "✅ Owned: held on the user’s wallet along with their other usernames", "✅ 自有：存放在用户钱包上，与其他的用户名一起", "✅ مملوك: محفوظ في محفظة المستخدم مع أسماء المستخدم الأخرى");
            case USERNAME_RENTED:
                return AlkuGramLang.alkuL("⚠️ Аренда: лежит на отдельном кошельке сервиса аренды, имя могут забрать", "⚠️ Rented: held on a rental service’s separate wallet, the name can be taken back", "⚠️ 租用：存放在租用服务的独立钱包上，名称可能被收回", "⚠️ مؤجر: محفوظ في محفظة منفصلة لخدمة التأجير، وقد يُسترد الاسم");
            default:
                return AlkuGramLang.alkuL("❔ Происхождение неизвестно: кошелёк не связан с другими юзернеймами пользователя", "❔ Origin unknown: the wallet isn’t linked to the user’s other usernames", "❔ 来源未知：钱包未关联该用户的其他用户名", "❔ أصل غير معروف: المحفظة غير مرتبطة بأسماء المستخدم الأخرى");
        }
    }

    /** The theme color of a note line: red for a rental, blue for a sale, gray otherwise. */
    public static int noteColorKey(String note) {
        return note != null && note.startsWith("⚠") ? org.telegram.ui.ActionBar.Theme.key_text_RedRegular
                : (note != null && note.startsWith("🏷") ? org.telegram.ui.ActionBar.Theme.key_dialogTextBlue : org.telegram.ui.ActionBar.Theme.key_dialogTextGray2);
    }

    private static final HashMap<String, String> notes = new HashMap<>();

    /** A line about who really holds a collectible, keyed "username:&lt;name&gt;" or "phone:&lt;digits&gt;". */
    public static void setNote(String key, String text) {
        synchronized (notes) {
            notes.put(key.toLowerCase(), text);
        }
    }

    public static String getNote(String key) {
        synchronized (notes) {
            return key != null ? notes.get(key.toLowerCase()) : null;
        }
    }

    // endregion
}
