package org.telegram.ui.Wallet;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AlkuGramQueues;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.tl.TL_wallet;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram (iOS {@code AlkuGramWalletNft.swift}, {@code AlkuGramWalletNftHistory.swift}, {@code AlkuGramWalletAssets.swift}):
 * the wallet's NFTs and NFT transfers as tonapi.io lists them. Telegram's own history only carries the collectibles it
 * knows (usernames, numbers, gifts); these fill in every other NFT transfer, and the NFT list finds MyTonWallet cards
 * Telegram's collectibles leave out (the card appearance picker).
 *
 * Requests run on {@link AlkuGramQueues#net}; results are kept in memory per raw address and delivered on the UI thread.
 * A failed request delivers the last good result (or nothing new).
 */
public final class AlkuGramWalletNft {

    /** Ids of the history rows made from tonapi transfers: they have no Telegram transaction behind them. */
    public static final String TRANSACTION_ID_PREFIX = "alkugram-nft-";

    public static final int KIND_USERNAME = 0;
    public static final int KIND_ANONYMOUS_NUMBER = 1;
    public static final int KIND_GIFT = 2;
    public static final int KIND_NFT = 3;

    private static final String TELEGRAM_USERNAMES_COLLECTION = "0:80d78a35f955a14b679faa887ff4cd5bfc0f43b4a4eea2a7e6927f3701b273c2";
    private static final String TELEGRAM_ANONYMOUS_NUMBERS_COLLECTION = "0:0e41dc1dc3c9067ed24248580e12b3359818d83dee0304fabcf80845eafafdb2";

    private AlkuGramWalletNft() {
    }

    /** An NFT of the wallet as tonapi.io sees it. */
    public static final class Nft {
        public String address;
        /** Raw lowercase form ("0:…"). */
        public String rawAddress;
        public String name;
        public String collectionName;
        /** Raw lowercase collection address, or null. */
        public String collectionAddress;
        public String imageUrl;
        /** The full-size image, as opposed to the preview above. */
        public String artUrl;
        public final LinkedHashMap<String, String> attributes = new LinkedHashMap<>();
        public int kind;
    }

    /** One NFT transfer of the wallet. */
    public static final class Transfer {
        public String transactionHash;
        public long logicalTime;
        public int timestamp;
        public boolean incoming;
        /** Raw form ("0:…") of the other side. */
        public String counterpartyAddress;
        /** A name tonapi.io has for the other side ("8007.ton"), if any. */
        public String counterpartyName;
        public Nft nft;

        boolean same(Transfer other) {
            return other != null && TextUtils.equals(transactionHash, other.transactionHash) && TextUtils.equals(nft.rawAddress, other.nft.rawAddress)
                    && incoming == other.incoming && timestamp == other.timestamp;
        }
    }

    // region loading

    private static final long NFTS_CACHE_MS = 60_000;
    private static final HashMap<String, List<Nft>> nfts = new HashMap<>();
    private static final HashMap<String, Long> nftsLoadedAt = new HashMap<>();
    private static final HashMap<String, List<Transfer>> histories = new HashMap<>();

    /** The last loaded NFT list of {@code address}, or null. UI thread. */
    public static List<Nft> cachedNfts(String address) {
        return nfts.get(raw(address));
    }

    /** The wallet's NFTs (blacklisted ones dropped), at most once a minute unless {@code force}. UI thread. */
    public static void loadNfts(String address, boolean force, Utilities.Callback<List<Nft>> callback) {
        final String raw = raw(address);
        if (TextUtils.isEmpty(raw)) return;
        final Long loadedAt = nftsLoadedAt.get(raw);
        if (!force && loadedAt != null && System.currentTimeMillis() - loadedAt < NFTS_CACHE_MS && nfts.containsKey(raw)) {
            callback.run(nfts.get(raw));
            return;
        }
        AlkuGramQueues.net.postRunnable(() -> {
            List<Nft> result = null;
            try {
                final JSONObject json = AlkuGramJettons.tonapi("/v2/accounts/" + AlkuGramJettons.encode(raw) + "/nfts?limit=1000&offset=0&indirect_ownership=false");
                final JSONArray items = json == null ? null : json.optJSONArray("nft_items");
                if (items != null) {
                    final ArrayList<Nft> list = new ArrayList<>();
                    for (int i = 0; i < items.length(); i++) {
                        final Nft nft = parseNft(items.optJSONObject(i));
                        if (nft != null) list.add(nft);
                    }
                    result = list;
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final List<Nft> loaded = result;
            AndroidUtilities.runOnUIThread(() -> {
                if (loaded != null) {
                    nfts.put(raw, Collections.unmodifiableList(loaded));
                    nftsLoadedAt.put(raw, System.currentTimeMillis());
                }
                final List<Nft> list = nfts.get(raw);
                if (list != null) callback.run(list);
            });
        });
    }

    /** The last loaded NFT transfers of {@code address}, or null. UI thread. */
    public static List<Transfer> cachedHistory(String address) {
        return histories.get(raw(address));
    }

    /** The wallet's last 100 NFT transfers, newest first; delivered when they differ from the cached ones. UI thread. */
    public static void loadHistory(String address, Utilities.Callback<List<Transfer>> callback) {
        final String raw = raw(address);
        if (TextUtils.isEmpty(raw)) return;
        AlkuGramQueues.net.postRunnable(() -> {
            List<Transfer> result = null;
            try {
                final JSONObject json = AlkuGramJettons.tonapi("/v2/accounts/" + AlkuGramJettons.encode(raw) + "/nfts/history?limit=100");
                if (json != null) result = parseHistory(raw, json);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final List<Transfer> loaded = result;
            AndroidUtilities.runOnUIThread(() -> {
                if (loaded == null) return;
                final List<Transfer> old = histories.get(raw);
                if (old != null && sameTransfers(old, loaded)) return;
                histories.put(raw, Collections.unmodifiableList(loaded));
                callback.run(loaded);
            });
        });
    }

    private static boolean sameTransfers(List<Transfer> a, List<Transfer> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).same(b.get(i))) return false;
        }
        return true;
    }

    // endregion

    // region parsing

    /** {@code wc:hex} lowercased form of a raw or user-friendly address (the address lowercased if it is neither). */
    public static String raw(String address) {
        if (address == null) return null;
        final String raw = AlkuGramTonCells.rawAddress(address);
        return raw != null ? raw : address.toLowerCase(Locale.ROOT);
    }

    private static String optNonEmpty(JSONObject object, String key) {
        final Object value = object.opt(key);
        if (value instanceof String && !((String) value).isEmpty()) return (String) value;
        return null;
    }

    private static String previewUrl(JSONArray previews, String resolution) {
        if (previews == null) return null;
        for (int i = 0; i < previews.length(); i++) {
            final JSONObject preview = previews.optJSONObject(i);
            if (preview != null && resolution.equals(preview.optString("resolution"))) {
                return optNonEmpty(preview, "url");
            }
        }
        return null;
    }

    /** One {@code nft_items} entry of tonapi.io, or null for a blacklisted or malformed one. */
    static Nft parseNft(JSONObject item) {
        if (item == null) return null;
        final String address = optNonEmpty(item, "address");
        if (address == null || "blacklist".equals(item.optString("trust"))) return null;
        final JSONObject metadata = item.optJSONObject("metadata");
        final JSONObject collection = item.optJSONObject("collection");
        final JSONArray previews = item.optJSONArray("previews");

        final Nft nft = new Nft();
        nft.address = address;
        nft.rawAddress = raw(address);
        nft.imageUrl = previewUrl(previews, "500x500");
        if (nft.imageUrl == null) nft.imageUrl = previewUrl(previews, "100x100");
        if (nft.imageUrl == null && previews != null && previews.length() > 0) {
            final JSONObject first = previews.optJSONObject(0);
            nft.imageUrl = first == null ? null : optNonEmpty(first, "url");
        }
        final String metadataImage = metadata == null ? null : optNonEmpty(metadata, "image");
        if (nft.imageUrl == null) nft.imageUrl = metadataImage;
        final String largest = previewUrl(previews, "1500x1500");
        nft.artUrl = largest != null ? largest : metadataImage != null ? metadataImage : nft.imageUrl;

        String name = metadata == null ? null : optNonEmpty(metadata, "name");
        if (name == null) name = optNonEmpty(item, "dns");
        nft.name = name == null ? "NFT" : name;
        if (metadata != null) {
            final JSONArray attributes = metadata.optJSONArray("attributes");
            if (attributes != null) {
                for (int j = 0; j < attributes.length(); j++) {
                    final JSONObject attribute = attributes.optJSONObject(j);
                    final String key = attribute == null ? null : optNonEmpty(attribute, "trait_type");
                    if (key != null) {
                        final Object value = attribute.opt("value");
                        nft.attributes.put(key, value == null || value == JSONObject.NULL ? "" : String.valueOf(value));
                    }
                }
            }
        }
        nft.collectionName = collection == null ? "" : collection.optString("name", "");
        final String collectionAddress = collection == null ? null : optNonEmpty(collection, "address");
        nft.collectionAddress = collectionAddress == null ? null : raw(collectionAddress);
        nft.kind = kind(nft.collectionAddress, nft.collectionName, nft.name, metadata);
        return nft;
    }

    /** Gifts, usernames and anonymous numbers are NFTs on chain; split them the way Telegram does. */
    private static int kind(String collectionAddress, String collectionName, String name, JSONObject metadata) {
        if (TELEGRAM_USERNAMES_COLLECTION.equals(collectionAddress)) return KIND_USERNAME;
        if (TELEGRAM_ANONYMOUS_NUMBERS_COLLECTION.equals(collectionAddress)) return KIND_ANONYMOUS_NUMBER;
        final StringBuilder blob = new StringBuilder(collectionName == null ? "" : collectionName).append(' ').append(name);
        if (metadata != null) {
            for (String key : new String[]{"description", "uri", "external_url", "external_link", "content_uri"}) {
                final String value = optNonEmpty(metadata, key);
                if (value != null) blob.append(' ').append(value);
            }
        }
        final String text = blob.toString().toLowerCase(Locale.ROOT);
        if (text.contains("/username/") || text.contains("username")) return KIND_USERNAME;
        if (text.contains("/number/") || text.contains("anonymous number") || text.contains("аноним")) return KIND_ANONYMOUS_NUMBER;
        if (text.contains("/gift/") || text.contains("t.me/nft/") || text.contains("подарок")) return KIND_GIFT;
        return KIND_NFT;
    }

    private static List<Transfer> parseHistory(String ownRaw, JSONObject json) {
        final ArrayList<Transfer> result = new ArrayList<>();
        final JSONArray operations = json.optJSONArray("operations");
        if (operations == null) return result;
        final String own = ownRaw.toLowerCase(Locale.ROOT);
        for (int i = 0; i < operations.length(); i++) {
            final JSONObject operation = operations.optJSONObject(i);
            if (operation == null) continue;
            final String hash = optNonEmpty(operation, "transaction_hash");
            final Nft nft = parseNft(operation.optJSONObject("item"));
            if (hash == null || nft == null) continue;
            final JSONObject source = operation.optJSONObject("source");
            final JSONObject destination = operation.optJSONObject("destination");
            final String sourceAddress = source == null ? null : raw(source.optString("address", ""));
            final String destinationAddress = destination == null ? null : raw(destination.optString("address", ""));
            final Transfer transfer = new Transfer();
            final JSONObject counterparty;
            if (own.equals(destinationAddress) && !own.equals(sourceAddress)) {
                transfer.incoming = true;
                counterparty = source;
            } else if (own.equals(sourceAddress) && !TextUtils.isEmpty(destinationAddress)) {
                transfer.incoming = false;
                counterparty = destination;
            } else {
                continue;
            }
            // A mint has no sender: the collection stands in for it.
            final String counterpartyAddress = counterparty == null ? null : optNonEmpty(counterparty, "address");
            transfer.counterpartyAddress = counterpartyAddress != null ? raw(counterpartyAddress) : nft.collectionAddress != null ? nft.collectionAddress : "";
            transfer.counterpartyName = counterparty == null ? null : optNonEmpty(counterparty, "name");
            if (counterparty == null && !TextUtils.isEmpty(nft.collectionName)) {
                transfer.counterpartyName = nft.collectionName;
            }
            transfer.transactionHash = hash;
            transfer.logicalTime = operation.optLong("lt", 0);
            transfer.timestamp = (int) operation.optLong("utime", 0);
            transfer.nft = nft;
            result.add(transfer);
        }
        return result;
    }

    /** The user-friendly form (non-bounceable, mainnet) of a raw "workchain:hex" address; other input comes back as is. */
    public static String friendlyAddress(String raw) {
        if (raw == null) return "";
        final String[] parts = raw.split(":");
        if (parts.length != 2 || parts[1].length() != 64) return raw;
        try {
            final byte[] bytes = new byte[36];
            bytes[0] = 0x51;
            bytes[1] = (byte) Integer.parseInt(parts[0]);
            for (int i = 0; i < 32; i++) {
                bytes[2 + i] = (byte) Integer.parseInt(parts[1].substring(i * 2, i * 2 + 2), 16);
            }
            int crc = 0;
            for (int i = 0; i < 34; i++) {
                crc ^= (bytes[i] & 0xff) << 8;
                for (int j = 0; j < 8; j++) {
                    crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) : (crc << 1);
                    crc &= 0xffff;
                }
            }
            bytes[34] = (byte) (crc >> 8);
            bytes[35] = (byte) (crc & 0xff);
            return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP | android.util.Base64.URL_SAFE);
        } catch (Exception e) {
            return raw;
        }
    }

    // endregion

    // region history rows

    /** A history row made from a tonapi transfer (no Telegram transaction behind it). */
    public static boolean isTonapiTransaction(TL_wallet.walletTransaction transaction) {
        transaction = TransactionCell.Factory.sourceOf(transaction);
        return transaction != null && transaction.id != null && transaction.id.startsWith(TRANSACTION_ID_PREFIX);
    }

    /** The on-chain transaction hash of a {@link #isTonapiTransaction} row. */
    public static String tonapiTransactionHash(TL_wallet.walletTransaction transaction) {
        transaction = TransactionCell.Factory.sourceOf(transaction);
        if (!isTonapiTransaction(transaction)) return null;
        final int end = transaction.id.indexOf('|', TRANSACTION_ID_PREFIX.length());
        return end < 0 ? null : transaction.id.substring(TRANSACTION_ID_PREFIX.length(), end);
    }

    private static TLGen_WebDocument webDocument(String url) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return null;
        // No proxy: the image loader fetches the URL itself (iOS: accessHash 0).
        final TLGen_WebDocument_webDocumentNoProxy document = new TLGen_WebDocument_webDocumentNoProxy();
        document.url = url;
        document.mime_type = "image/jpeg";
        return document;
    }

    /** The history row for a tonapi transfer: the same collectible row Telegram's own NFT transfers get. */
    static TL_wallet.walletTransaction transaction(Transfer transfer, String ownerAddress) {
        final TL_wallet.nftItem item = new TL_wallet.nftItem();
        item.collection_address = transfer.nft.collectionAddress;
        item.address = transfer.nft.address;
        item.owner_address = ownerAddress;
        item.index = "0";
        item.name = transfer.nft.name;
        item.image_small = webDocument(transfer.nft.imageUrl);
        item.image = webDocument(transfer.nft.artUrl);
        if (item.image == null) item.image = item.image_small;
        for (Map.Entry<String, String> entry : transfer.nft.attributes.entrySet()) {
            final TLGen_wallet_NftAttribute attribute = new TLGen_wallet_NftAttribute();
            attribute.trait_type = entry.getKey();
            attribute.value = entry.getValue();
            item.attributes.add(attribute);
        }
        final TL_wallet.walletTransactionPeerAddress peer = new TL_wallet.walletTransactionPeerAddress();
        peer.address = friendlyAddress(transfer.counterpartyAddress);
        peer.domain = TextUtils.isEmpty(transfer.counterpartyName) ? null : transfer.counterpartyName;

        final TL_wallet.walletTransaction transaction = new TL_wallet.walletTransaction();
        // The hash stays out of tx_hash: rows are matched by it, and Telegram's own row of the same transaction may differ.
        transaction.id = TRANSACTION_ID_PREFIX + transfer.transactionHash + "|" + transfer.nft.rawAddress;
        transaction.date = transfer.timestamp;
        transaction.incoming = transfer.incoming;
        transaction.amount = 0;
        transaction.fee = 0;
        transaction.peer = peer;
        transaction.nft = item;
        return transaction;
    }

    private static final HashMap<String, TL_wallet.walletTransaction> rowCache = new HashMap<>();

    /**
     * Telegram's history with the NFT transfers it leaves out. A transfer Telegram already lists (the same NFT within a
     * few minutes) is not repeated, and while older pages are still to load, nothing older than the loaded part is
     * added, so the list stays in order. Pending transfers stay on top, where Telegram puts them. UI thread.
     */
    public static List<TL_wallet.walletTransaction> merge(List<TL_wallet.walletTransaction> transactions, List<Transfer> transfers, String ownerAddress, boolean canLoadMore) {
        if (transfers == null || transfers.isEmpty()) return transactions;
        final HashMap<String, ArrayList<Integer>> known = new HashMap<>();
        Integer oldestLoaded = null;
        for (int i = 0; i < transactions.size(); i++) {
            final TL_wallet.walletTransaction transaction = transactions.get(i);
            if (transaction.nft != null && transaction.nft.address != null) {
                final String key = raw(transaction.nft.address);
                ArrayList<Integer> dates = known.get(key);
                if (dates == null) known.put(key, dates = new ArrayList<>());
                dates.add(transaction.date);
            }
            oldestLoaded = oldestLoaded == null ? transaction.date : Math.min(oldestLoaded, transaction.date);
        }
        final ArrayList<TL_wallet.walletTransaction> extra = new ArrayList<>();
        for (int i = 0; i < transfers.size(); i++) {
            final Transfer transfer = transfers.get(i);
            final ArrayList<Integer> dates = known.get(transfer.nft.rawAddress);
            boolean listed = false;
            if (dates != null) {
                for (int date : dates) {
                    if (Math.abs((long) date - transfer.timestamp) < 600) {
                        listed = true;
                        break;
                    }
                }
            }
            if (listed) continue;
            if (canLoadMore && oldestLoaded != null && transfer.timestamp < oldestLoaded) continue;
            // The same row object across updates, so the list diff keeps it in place.
            final String id = TRANSACTION_ID_PREFIX + transfer.transactionHash + "|" + transfer.nft.rawAddress;
            TL_wallet.walletTransaction row = rowCache.get(id);
            if (row == null) rowCache.put(id, row = transaction(transfer, ownerAddress));
            extra.add(row);
        }
        if (extra.isEmpty()) return transactions;
        Collections.sort(extra, (a, b) -> Integer.compare(b.date, a.date));
        final ArrayList<TL_wallet.walletTransaction> result = new ArrayList<>(transactions.size() + extra.size());
        int extraIndex = 0;
        for (int i = 0; i < transactions.size(); i++) {
            final TL_wallet.walletTransaction transaction = transactions.get(i);
            if (!transaction.pending) {
                while (extraIndex < extra.size() && extra.get(extraIndex).date > transaction.date) {
                    result.add(extra.get(extraIndex++));
                }
            }
            result.add(transaction);
        }
        while (extraIndex < extra.size()) result.add(extra.get(extraIndex++));
        return result;
    }

    // endregion

    // region MyTonWallet cards

    /** A MyTonWallet card NFT, by its collection's address or name. */
    public static boolean isMtwCard(String collectionAddress, String collectionName) {
        if (collectionAddress != null) {
            final String raw = raw(collectionAddress);
            for (String address : AlkuGramCardSkinStore.MTW_CARDS_COLLECTION_ADDRESSES) {
                if (address.equalsIgnoreCase(collectionAddress) || address.equalsIgnoreCase(raw)) return true;
            }
        }
        final String name = collectionName == null ? "" : collectionName.toLowerCase(Locale.ROOT);
        return name.contains("mytonwallet card") || name.contains("my wallet card");
    }

    // endregion
}
