package org.telegram.ui.Wallet;

import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramPresence;
import org.telegram.messenger.AlkuGramQueues;
import org.telegram.messenger.AlkuGramWebPush;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram (iOS {@code AlkuGramCardAppearance.swift}): how a user decorated their wallet card — the card skin (with a
 * MyTonWallet card's traits) — published so other AlkuGram users see that card when they open this user's wallet, and
 * fetched for other users. The 13.3 wallet keeps the gifts on the card in Telegram's own card record
 * ({@code wallet.setCardStickers}), so this record carries no gifts; a "gifts" field from iOS is ignored.
 *
 * Records live next to the user registry on AlkuGram's server and are keyed, as on iOS, by the old SHA-256 user id
 * key ({@link #recordKey}), not the Argon2id presence hash; the first write sets a per-account secret, so nobody else
 * can replace a user's card. The JSON is the iOS one ({"skin": …, "traits": {…}}), so both platforms read each other's cards.
 */
public final class AlkuGramCardAppearance {

    private static String baseUrl() {
        return AlkuGramWebPush.DEFAULT_RELAY_URL + "/appearance/";
    }
    private static final long CACHE_LIFETIME_MS = 10 * 60 * 1000L;

    public final AlkuGramCardSkin skin;
    public final Map<String, String> traits;
    AlkuGramCardAppearance(AlkuGramCardSkin skin, Map<String, String> traits) {
        this.skin = skin;
        this.traits = traits;
    }

    public boolean isStandard() {
        return skin.isStandard();
    }

    JSONObject toJson() throws Exception {
        final JSONObject object = new JSONObject();
        object.put("skin", new JSONObject(skin.toJson()));
        object.put("traits", new JSONObject(traits));
        return object;
    }

    static AlkuGramCardAppearance fromJson(String json) {
        try {
            final JSONObject object = new JSONObject(json);
            final JSONObject skin = object.optJSONObject("skin");
            final HashMap<String, String> traits = new HashMap<>();
            final JSONObject traitsObject = object.optJSONObject("traits");
            if (traitsObject != null) {
                for (Iterator<String> it = traitsObject.keys(); it.hasNext(); ) {
                    final String key = it.next();
                    traits.put(key, traitsObject.optString(key));
                }
            }
            return new AlkuGramCardAppearance(AlkuGramCardSkin.fromJson(skin != null ? skin.toString() : null), traits);
        } catch (Exception e) {
            return null;
        }
    }

    // region Own card

    private static final DispatchQueue queue = AlkuGramQueues.net;
    private static final Runnable publishRunnable = AlkuGramCardAppearance::publish;
    private static boolean listening;

    private static SharedPreferences prefs() {
        return AlkuGramConfig.getPreferences();
    }

    /** iOS {@code AlkuGramPresence.hash}: the first 8 bytes of SHA-256("alkugram-presence-v1:<id>"), 16 hex digits. */
    static String recordKey(long userId) {
        try {
            final byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(("alkugram-presence-v1:" + userId).getBytes(StandardCharsets.UTF_8));
            final StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(String.format(Locale.US, "%02x", digest[i] & 0xff));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String secret(long userId) {
        final String key = "alkugram.appearance.secret." + userId;
        final String existing = prefs().getString(key, null);
        if (existing != null && existing.length() == 64) {
            return existing;
        }
        final byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        final StringBuilder value = new StringBuilder();
        for (byte b : bytes) {
            value.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        prefs().edit().putString(key, value.toString()).apply();
        return value.toString();
    }

    /** Called on resume and from settings: publishes the own cards (or removes them) a moment later. */
    public static void start() {
        if (!listening) {
            listening = true;
            AlkuGramCardSkinStore.getInstance().addListener(skin -> ownAppearanceChanged());
        }
        ownAppearanceChanged();
    }

    /** The card skin changed on this device, or the "Show That I Use AlkuGram" setting did. */
    public static void ownAppearanceChanged() {
        queue.cancelRunnable(publishRunnable);
        queue.postRunnable(publishRunnable, 2000);
    }

    private static void publish() {
        AlkuGramConfig.load();
        final boolean enabled = AlkuGramConfig.showAlkuGramPresence;
        final AlkuGramCardSkinStore store = AlkuGramCardSkinStore.getInstance();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            final UserConfig config = UserConfig.getInstance(a);
            if (!config.isClientActivated() || config.getClientUserId() == 0) {
                continue;
            }
            final long userId = config.getClientUserId();
            // The skin is per device, as on iOS.
            final AlkuGramCardAppearance appearance = new AlkuGramCardAppearance(store.getCurrent(), store.getTraits());
            final String publishedKey = "alkugram.appearance.published." + userId;
            if (!enabled || appearance.isStandard()) {
                if (prefs().getString(publishedKey, null) != null && send("DELETE", userId, null)) {
                    prefs().edit().remove(publishedKey).apply();
                }
                continue;
            }
            final String body;
            try {
                body = appearance.toJson().toString();
            } catch (Exception e) {
                continue;
            }
            final String fingerprint = Base64.encodeToString(body.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            if (fingerprint.equals(prefs().getString(publishedKey, null))) {
                continue;
            }
            if (send("PUT", userId, body)) {
                prefs().edit().putString(publishedKey, fingerprint).apply();
            }
        }
    }

    private static boolean send(String method, long userId, String body) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(baseUrl() + recordKey(userId)).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("X-Alku-Secret", secret(userId));
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            return connection.getResponseCode() == 204;
        } catch (Exception e) {
            FileLog.e(e, false);
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    // endregion

    // region Other users' cards

    private static final HashMap<Long, Object[]> cache = new HashMap<>();

    /** Another user's card (null when they use the standard one or don't use AlkuGram), on the main thread. */
    public static void load(long userId, Utilities.Callback<AlkuGramCardAppearance> callback) {
        queue.postRunnable(() -> {
            // Argon2id on the first check of an id: never on the UI thread.
            boolean user;
            try {
                user = AlkuGramPresence.isAlkuGramUser(userId);
            } catch (Throwable e) {
                user = false;
            }
            if (!user) {
                AndroidUtilities.runOnUIThread(() -> callback.run(null));
                return;
            }
            final Object[] cached = cache.get(userId);
            if (cached != null && System.currentTimeMillis() - (long) cached[1] < CACHE_LIFETIME_MS) {
                AndroidUtilities.runOnUIThread(() -> callback.run((AlkuGramCardAppearance) cached[0]));
                return;
            }
            AlkuGramCardAppearance appearance = null;
            boolean answered = false;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(baseUrl() + recordKey(userId)).openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                final int code = connection.getResponseCode();
                answered = true;
                if (code == 200) {
                    try (InputStream input = connection.getInputStream()) {
                        final ByteArrayOutputStream output = new ByteArrayOutputStream();
                        final byte[] buffer = new byte[8192];
                        int read;
                        while ((read = input.read(buffer)) > 0) {
                            output.write(buffer, 0, read);
                        }
                        appearance = fromJson(output.toString("UTF-8"));
                    }
                }
            } catch (Exception e) {
                FileLog.e(e, false);
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            if (answered) {
                cache.put(userId, new Object[]{appearance, System.currentTimeMillis()});
            }
            final AlkuGramCardAppearance result = appearance;
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }

    // endregion
}
