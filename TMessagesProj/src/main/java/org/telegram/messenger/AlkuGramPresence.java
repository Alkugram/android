/*
 * AlkuGram for Android — which Telegram users use AlkuGram, from AlkuGram's registry on the push relay's server.
 *
 * An account that allows it registers an Argon2id hash of its user id (password "alkugram-presence-v2:<id>", salt
 * "alkugram-presence-v2", 19 MiB, 2 iterations, parallelism 1, 32-byte tag). Clients download the whole list of hashes
 * and check people on the device, so showing a badge never costs a request and the server never learns whose profile
 * is open. Argon2id is what makes walking every Telegram id expensive; a fast hash of the same id is not.
 *
 * Registry v3 (the relay's presence.mjs, same as iOS AlkuGramPresence.swift): every request is signed with AlkuGram's
 * client key ({@code X-Alk-Sig}), and an account proves itself with signed @AlkuHelperbot web view data at
 * POST /presence/session, which registers or removes it and returns a token for GET /presence. The server derives the
 * hash from that proven id, so an account can only add or remove itself.
 */

package org.telegram.messenger;

import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import com.lambdapioneer.argon2kt.Argon2Kt;
import com.lambdapioneer.argon2kt.Argon2Mode;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class AlkuGramPresence {

    private static final String REGISTRY_URL = "https://push.alkugram.lol/presence";
    private static final long REFRESH_INTERVAL_MS = 3 * 60 * 60 * 1000L;
    private static final long REGISTRATION_INTERVAL_MS = 24 * 60 * 60 * 1000L;

    private static final String KEY_LIST = "alkugram.presence.list";
    private static final String KEY_ETAG = "alkugram.presence.etag";
    private static final String KEY_FETCHED_AT = "alkugram.presence.fetchedAt";
    /** v2 registrations (hash → time). The server drops them; only cleared now. */
    private static final String KEY_REGISTERED = "alkugram.presence.registered";
    /** JSON object: Telegram user id → time of the last successful v3 registration. */
    private static final String KEY_REGISTERED_V3 = "alkugram.presence.registeredV3";
    private static final String KEY_TOKEN = "alkugram.presence.token";
    /** Milliseconds. */
    private static final String KEY_TOKEN_EXPIRES = "alkugram.presence.tokenExpires";
    private static final String SESSION_PATH = "/presence/session";
    private static final String LIST_PATH = "/presence";

    private static final byte[] SALT = "alkugram-presence-v2".getBytes(StandardCharsets.UTF_8);
    private static final int MEMORY_KIB = 19456;
    private static final int ITERATIONS = 2;
    private static final int HASH_BYTES = 32;

    private static final DispatchQueue queue = new DispatchQueue("alkugramPresence");
    private static final ConcurrentHashMap<Long, String> hashCache = new ConcurrentHashMap<>();
    private static volatile Set<String> hashes;
    private static Argon2Kt argon2Engine;
    private static boolean refreshing;

    private static SharedPreferences prefs() {
        return AlkuGramConfig.getPreferences();
    }

    private static Set<String> loadedHashes() {
        Set<String> current = hashes;
        if (current == null) {
            HashSet<String> result = new HashSet<>();
            String list = prefs().getString(KEY_LIST, "");
            if (!TextUtils.isEmpty(list)) {
                for (String part : list.split(",")) {
                    if (part.length() == HASH_BYTES * 2) {
                        result.add(part);
                    }
                }
            }
            hashes = current = result;
        }
        return current;
    }

    private static Argon2Kt argon2() {
        Argon2Kt current = argon2Engine;
        if (current == null) {
            synchronized (AlkuGramPresence.class) {
                if (argon2Engine == null) {
                    argon2Engine = new Argon2Kt();
                }
                current = argon2Engine;
            }
        }
        return current;
    }

    /** Argon2id tag of this user id, 64 lowercase hex characters. Cached: the first call for an id is the slow one. */
    public static String hash(long userId) {
        String cached = hashCache.get(userId);
        if (cached != null) {
            return cached;
        }
        byte[] password = ("alkugram-presence-v2:" + userId).getBytes(StandardCharsets.UTF_8);
        String hex = hex(argon2().hash(Argon2Mode.ARGON2_ID, password, SALT, ITERATIONS, MEMORY_KIB, 1, HASH_BYTES).rawHashAsByteArray());
        hashCache.put(userId, hex);
        return hex;
    }

    private static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            out[i * 2] = digits[value >>> 4];
            out[i * 2 + 1] = digits[value & 0x0f];
        }
        return new String(out);
    }

    /** Whether the user with this Telegram user id uses AlkuGram. The first check of an id runs Argon2id. */
    public static boolean isAlkuGramUser(long userId) {
        Set<String> set = loadedHashes();
        return !set.isEmpty() && set.contains(hash(userId));
    }

    private static final Set<Long> hashing = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * The same check without blocking the caller: Argon2id (19 MiB, about 0.1–0.3 s) runs on the presence queue the first
     * time an id is seen, and {@code onKnown} runs on the UI thread once the answer is ready. Until then: false.
     */
    public static boolean isAlkuGramUserAsync(long userId, Runnable onKnown) {
        final String cached = hashCache.get(userId);
        if (cached != null) {
            final Set<String> set = loadedHashes();
            return !set.isEmpty() && set.contains(cached);
        }
        if (hashing.add(userId)) {
            queue.postRunnable(() -> {
                try {
                    loadedHashes();
                    hash(userId);
                } catch (Throwable e) {
                    FileLog.e(e);
                } finally {
                    hashing.remove(userId);
                }
                if (onKnown != null && hashCache.containsKey(userId)) {
                    AndroidUtilities.runOnUIThread(onKnown);
                }
            });
        }
        return false;
    }

    /** Called when the app comes to the front: refreshes the registry and the own registrations. */
    public static void onAppResumed() {
        refreshIfNeeded(false);
        updateRegistration();
    }

    /** Downloads the registry when the cached copy is older than a few hours (or always, with {@code force}). */
    public static void refreshIfNeeded(boolean force) {
        queue.postRunnable(() -> {
            if (refreshing || !force && System.currentTimeMillis() - prefs().getLong(KEY_FETCHED_AT, 0) < REFRESH_INTERVAL_MS) {
                return;
            }
            final String token = validToken();
            if (token == null) {
                // No token yet: the next registration pass gets one and refreshes then.
                return;
            }
            refreshing = true;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(REGISTRY_URL).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(20000);
                connection.setUseCaches(false);
                sign(connection, "GET", LIST_PATH);
                connection.setRequestProperty("Authorization", "Bearer " + token);
                String etag = prefs().getString(KEY_ETAG, null);
                if (etag != null && !loadedHashes().isEmpty()) {
                    connection.setRequestProperty("If-None-Match", etag);
                }
                int code = connection.getResponseCode();
                FileLog.d("AlkuGramPresence: list → " + code);
                if (code == 304) {
                    prefs().edit().putLong(KEY_FETCHED_AT, System.currentTimeMillis()).apply();
                } else if (code == 401) {
                    // The token expired or the server's secret changed: the next registration pass gets a new one.
                    prefs().edit().remove(KEY_TOKEN).remove(KEY_TOKEN_EXPIRES).apply();
                } else if (code == 200) {
                    JSONArray list = new JSONObject(readAll(connection.getInputStream())).getJSONArray("h");
                    HashSet<String> updated = new HashSet<>();
                    ArrayList<String> stored = new ArrayList<>();
                    for (int i = 0; i < list.length(); i++) {
                        String item = list.optString(i);
                        if (item.length() == HASH_BYTES * 2 && item.matches("[0-9a-f]+")) {
                            updated.add(item);
                            stored.add(item);
                        }
                    }
                    prefs().edit()
                        .putString(KEY_LIST, TextUtils.join(",", stored))
                        .putString(KEY_ETAG, connection.getHeaderField("ETag"))
                        .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                        .apply();
                    boolean changed = !updated.equals(loadedHashes());
                    hashes = updated;
                    if (changed) {
                        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged, "alkugram.presence"));
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                refreshing = false;
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    /**
     * Registers the signed-in accounts (when the setting allows it) or removes them, proving each account with
     * Telegram's signature. A registration is renewed at most once a day; an account that is turned off is removed once
     * while it is still signed in (a signed-out account cannot prove itself any more; its entry leaves the list after a
     * month without renewal). With nothing to register, one account still fetches a token, so the list can be read with
     * the badge turned off. A failed call is retried on the next resume.
     */
    public static void updateRegistration() {
        AlkuGramConfig.load();
        final boolean enabled = AlkuGramConfig.showAlkuGramPresence;
        final ArrayList<long[]> accounts = new ArrayList<>(); // {account, user id}
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig config = UserConfig.getInstance(a);
            if (config.isClientActivated() && config.getClientUserId() != 0) {
                accounts.add(new long[] { a, config.getClientUserId() });
            }
        }
        queue.postRunnable(() -> {
            // Hashes registered by builds before v3 are dropped by the server; forget them.
            prefs().edit().remove(KEY_REGISTERED).apply();
            JSONObject registered = registeredV3();
            final long now = System.currentTimeMillis();
            final HashSet<String> signedIn = new HashSet<>();
            final ArrayList<Object[]> tasks = new ArrayList<>(); // {account, user id key, action}
            for (long[] account : accounts) {
                final String key = Long.toString(account[1]);
                signedIn.add(key);
                if (enabled) {
                    if (now - registered.optLong(key, 0) > REGISTRATION_INTERVAL_MS) {
                        tasks.add(new Object[] { (int) account[0], key, ACTION_REGISTER });
                    }
                } else if (registered.has(key)) {
                    tasks.add(new Object[] { (int) account[0], key, ACTION_UNREGISTER });
                }
            }
            boolean pruned = false;
            for (Iterator<String> it = registered.keys(); it.hasNext(); ) {
                if (!signedIn.contains(it.next())) {
                    it.remove();
                    pruned = true;
                }
            }
            if (pruned) {
                prefs().edit().putString(KEY_REGISTERED_V3, registered.toString()).apply();
            }
            if (tasks.isEmpty() && validToken() == null && !accounts.isEmpty()) {
                tasks.add(new Object[] { (int) accounts.get(0)[0], Long.toString(accounts.get(0)[1]), ACTION_TOKEN });
            }
            for (Object[] task : tasks) {
                final int account = (int) task[0];
                final String key = (String) task[1];
                final int action = (int) task[2];
                AlkuGramHidden.signedInitData(account, null, initData -> queue.postRunnable(() -> {
                    if (initData == null || !session(initData, action)) {
                        return;
                    }
                    JSONObject current = registeredV3();
                    try {
                        if (action == ACTION_REGISTER) {
                            current.put(key, System.currentTimeMillis());
                        } else if (action == ACTION_UNREGISTER) {
                            current.remove(key);
                        }
                    } catch (Exception ignore) {
                    }
                    prefs().edit().putString(KEY_REGISTERED_V3, current.toString()).apply();
                    refreshIfNeeded(true);
                }));
            }
        });
    }

    private static final int ACTION_REGISTER = 0;
    private static final int ACTION_UNREGISTER = 1;
    private static final int ACTION_TOKEN = 2;

    private static JSONObject registeredV3() {
        try {
            return new JSONObject(prefs().getString(KEY_REGISTERED_V3, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** The token from the last session, unless it expires within a day. */
    private static String validToken() {
        String token = prefs().getString(KEY_TOKEN, null);
        if (TextUtils.isEmpty(token) || prefs().getLong(KEY_TOKEN_EXPIRES, 0) - System.currentTimeMillis() < REGISTRATION_INTERVAL_MS) {
            return null;
        }
        return token;
    }

    /** {@code X-Alk-Sig: <unix time>.<hex HMAC-SHA256(client key, "<METHOD>\n<path>\n<unix time>")>}. */
    private static void sign(HttpURLConnection connection, String method, String path) throws Exception {
        final String time = Long.toString(System.currentTimeMillis() / 1000);
        final byte[] key = AlkuGramClientKey.bytes();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] digest = mac.doFinal((method + "\n" + path + "\n" + time).getBytes(StandardCharsets.UTF_8));
            connection.setRequestProperty("X-Alk-Sig", time + "." + hex(digest));
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    /**
     * POST /presence/session: trades the account's signed web view data for a token, registering or removing the
     * account on the way. Returns whether the server took it. On the presence queue.
     */
    private static boolean session(String initData, int action) {
        HttpURLConnection connection = null;
        try {
            JSONObject body = new JSONObject();
            body.put("initData", initData);
            if (action == ACTION_REGISTER) {
                body.put("register", true);
            } else if (action == ACTION_UNREGISTER) {
                body.put("unregister", true);
            }
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(REGISTRY_URL + "/session").openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            sign(connection, "POST", SESSION_PATH);
            try (java.io.OutputStream out = connection.getOutputStream()) {
                out.write(data);
            }
            int code = connection.getResponseCode();
            FileLog.d("AlkuGramPresence: session " + (action == ACTION_REGISTER ? "register" : action == ACTION_UNREGISTER ? "unregister" : "token") + " → " + code);
            if (code != 200) {
                return false;
            }
            JSONObject result = new JSONObject(readAll(connection.getInputStream()));
            String token = result.optString("token", null);
            if (TextUtils.isEmpty(token)) {
                return false;
            }
            long lifetime = result.optLong("expires", 0);
            prefs().edit()
                .putString(KEY_TOKEN, token)
                .putLong(KEY_TOKEN_EXPIRES, System.currentTimeMillis() + lifetime * 1000L)
                .apply();
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream stream) throws Exception {
        try (InputStream input = stream) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
            return output.toString("UTF-8");
        }
    }
}
