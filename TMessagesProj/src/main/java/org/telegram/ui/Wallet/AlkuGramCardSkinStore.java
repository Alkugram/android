package org.telegram.ui.Wallet;

import android.content.SharedPreferences;
import android.graphics.Bitmap;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram: the selected card look, kept on the device in AlkuGram's preferences under the iOS keys
 * ({@code alkugram.walletCardSkin}, {@code alkugram.walletCardTraits}). The NFT preview of a
 * MyTonWallet skin is kept next to them as a PNG; the card face itself is painted from the traits.
 * All methods are for the UI thread unless noted.
 */
public final class AlkuGramCardSkinStore {

    public static final String KEY_SKIN = "alkugram.walletCardSkin";
    public static final String KEY_TRAITS = "alkugram.walletCardTraits";
    private static final String ART_FILE = "alkugram-card-skin-art.png";

    /** MyTonWallet card collection, friendly and raw form. */
    public static final String[] MTW_CARDS_COLLECTION_ADDRESSES = {
        "EQCQE2L9hfwx1V8sgmF9keraHx1rNK9VmgR1ctVvINBGykyM",
        "0:901362fd85fc31d55f2c82617d91eada1f1d6b34af559a047572d56f20d046ca"
    };

    public interface Listener {
        void onCardSkinChanged(AlkuGramCardSkin skin);
    }

    private static volatile AlkuGramCardSkinStore instance;

    private AlkuGramCardSkin current;
    private Map<String, String> traits;
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private volatile Bitmap cachedNftArt;
    private String cachedNftArtKey;

    public static AlkuGramCardSkinStore getInstance() {
        if (instance == null) {
            synchronized (AlkuGramCardSkinStore.class) {
                if (instance == null) {
                    instance = new AlkuGramCardSkinStore();
                }
            }
        }
        return instance;
    }

    private AlkuGramCardSkinStore() {
        final SharedPreferences preferences = AlkuGramConfig.getPreferences();
        current = AlkuGramCardSkin.fromJson(preferences.getString(KEY_SKIN, null));
        traits = Collections.unmodifiableMap(parseTraits(preferences.getString(KEY_TRAITS, null)));
    }

    public static boolean isMtwCardsCollection(String address) {
        for (String collection : MTW_CARDS_COLLECTION_ADDRESSES) {
            if (collection.equalsIgnoreCase(address)) {
                return true;
            }
        }
        return false;
    }

    public AlkuGramCardSkin getCurrent() {
        return current;
    }

    /** Trait values of the selected MyTonWallet card (lowercased names). */
    public Map<String, String> getTraits() {
        return traits;
    }

    private File artFile() {
        return new File(ApplicationLoader.getFilesDirFixed(), ART_FILE);
    }

    /** The stored NFT preview of the current MyTonWallet skin, or null. Reads a file. */
    public File getStoredArtFile() {
        final File file = artFile();
        return file.exists() ? file : null;
    }

    /** The painted face of the current MyTonWallet skin if it was already painted, else null. */
    public Bitmap getCachedNftArt() {
        return current.kind == AlkuGramCardSkin.Kind.MTW_CARD && artKey().equals(cachedNftArtKey) ? cachedNftArt : null;
    }

    private String artKey() {
        return current.nftAddress + "|" + current.cardType + "|" + traits;
    }

    /** Paints the face of the current MyTonWallet skin off the UI thread and delivers it on the UI thread (null for other skins). */
    public void loadNftArt(Utilities.Callback<Bitmap> callback) {
        if (current.kind != AlkuGramCardSkin.Kind.MTW_CARD) {
            callback.run(null);
            return;
        }
        final Bitmap cached = getCachedNftArt();
        if (cached != null) {
            callback.run(cached);
            return;
        }
        final String key = artKey();
        final Map<String, String> traitsSnapshot = traits;
        final String cardType = current.cardType;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap art = null;
            try {
                art = AlkuGramMtwCardArtwork.image(ApplicationLoader.applicationContext, traitsSnapshot, cardType);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final Bitmap result = art;
            AndroidUtilities.runOnUIThread(() -> {
                if (key.equals(artKey())) {
                    cachedNftArt = result;
                    cachedNftArtKey = key;
                }
                callback.run(result);
            });
        });
    }

    /**
     * Selects a look. For a MyTonWallet card pass its NFT preview ({@code art}, may be null) and traits
     * (trait name -> value, as in the NFT metadata); traits stay when re-selecting the same card without them.
     */
    public void set(AlkuGramCardSkin skin, Bitmap art, Map<String, String> newTraits) {
        final SharedPreferences.Editor editor = AlkuGramConfig.getPreferences().edit();
        if (skin.kind == AlkuGramCardSkin.Kind.MTW_CARD) {
            if (newTraits != null) {
                traits = Collections.unmodifiableMap(AlkuGramMtwCardArtwork.normalized(newTraits));
                editor.putString(KEY_TRAITS, new JSONObject(traits).toString());
            } else if (current.kind == AlkuGramCardSkin.Kind.MTW_CARD && !skin.nftAddress.equals(current.nftAddress)) {
                traits = Collections.emptyMap();
                editor.remove(KEY_TRAITS);
            }
            if (art != null) {
                final File file = artFile();
                Utilities.globalQueue.postRunnable(() -> {
                    try (FileOutputStream output = new FileOutputStream(file)) {
                        art.compress(Bitmap.CompressFormat.PNG, 100, output);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                });
            }
        } else {
            traits = Collections.emptyMap();
            editor.remove(KEY_TRAITS);
            final File file = artFile();
            Utilities.globalQueue.postRunnable(file::delete);
        }
        current = skin;
        editor.putString(KEY_SKIN, skin.toJson());
        editor.apply();
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onCardSkinChanged(skin);
        }
    }

    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** "radioactive" for a radioactive shine or border, else the ASCII part of "Card Type" lowercased ("gold"…), else "standard". */
    public static String cardType(Map<String, String> attributes) {
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            final String name = entry.getKey().toLowerCase(Locale.ROOT);
            if ((name.contains("shine") || name.contains("border")) && entry.getValue().toLowerCase(Locale.ROOT).contains("radioactive")) {
                return "radioactive";
            }
        }
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            if ("card type".equals(entry.getKey().toLowerCase(Locale.ROOT))) {
                final StringBuilder ascii = new StringBuilder();
                final String value = entry.getValue();
                for (int i = 0; i < value.length(); i++) {
                    final char c = value.charAt(i);
                    if (c < 128) {
                        ascii.append(c);
                    }
                }
                return ascii.toString().trim().toLowerCase(Locale.ROOT);
            }
        }
        return "standard";
    }

    public static boolean hasDarkText(Map<String, String> attributes) {
        if ("silver".equals(cardType(attributes))) {
            return true;
        }
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            if ("text".equals(entry.getKey().toLowerCase(Locale.ROOT))) {
                return "dark".equals(entry.getValue().toLowerCase(Locale.ROOT));
            }
        }
        return false;
    }

    private static Map<String, String> parseTraits(String json) {
        final HashMap<String, String> result = new HashMap<>();
        if (json == null) {
            return result;
        }
        try {
            final JSONObject object = new JSONObject(json);
            for (Iterator<String> keys = object.keys(); keys.hasNext(); ) {
                final String key = keys.next();
                result.put(key, object.optString(key));
            }
        } catch (JSONException ignore) {
        }
        return result;
    }
}
