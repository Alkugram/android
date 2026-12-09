/*
 * AlkuGram for Android — which Telegram users use AlkuGram, from AlkuGram's registry on the push relay's server.
 *
 * An account that allows it registers an Argon2id hash of its user id (password "alkugram-presence-v2:<id>", salt
 * "alkugram-presence-v2", 19 MiB, 2 iterations, parallelism 1, 32-byte tag). Clients download the whole list of hashes
 * and check people on the device, so showing a badge never costs a request and the server never learns whose profile
 * is open. Argon2id is what makes walking every Telegram id expensive; a fast hash of the same id is not.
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
    /** JSON object: hash → time of the last successful PUT (0 — a DELETE is still owed). */
    private static final String KEY_REGISTERED = "alkugram.presence.registered";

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
            refreshing = true;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(REGISTRY_URL).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(20000);
                connection.setUseCaches(false);
                String etag = prefs().getString(KEY_ETAG, null);
                if (etag != null && !loadedHashes().isEmpty()) {
                    connection.setRequestProperty("If-None-Match", etag);
                }
                int code = connection.getResponseCode();
                if (code == 304) {
                    prefs().edit().putLong(KEY_FETCHED_AT, System.currentTimeMillis()).apply();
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
     * Registers the signed-in accounts (when the setting allows it) or removes them. A registration is repeated at
     * most once a day; an account that is signed out or turned off is removed once. A failed call is retried on the
     * next resume.
     */
    public static void updateRegistration() {
        AlkuGramConfig.load();
        final boolean enabled = AlkuGramConfig.showAlkuGramPresence;
        final HashSet<String> wanted = new HashSet<>();
        if (enabled) {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                UserConfig config = UserConfig.getInstance(a);
                if (config.isClientActivated() && config.getClientUserId() != 0) {
                    wanted.add(hash(config.getClientUserId()));
                }
            }
        }
        queue.postRunnable(() -> {
            JSONObject registered;
            try {
                registered = new JSONObject(prefs().getString(KEY_REGISTERED, "{}"));
            } catch (Exception e) {
                registered = new JSONObject();
            }
            final long now = System.currentTimeMillis();
            ArrayList<String[]> requests = new ArrayList<>();
            for (String hash : wanted) {
                if (now - registered.optLong(hash, 0) > REGISTRATION_INTERVAL_MS) {
                    requests.add(new String[] { "PUT", hash });
                }
            }
            for (Iterator<String> it = registered.keys(); it.hasNext(); ) {
                String hash = it.next();
                if (!wanted.contains(hash)) {
                    requests.add(new String[] { "DELETE", hash });
                }
            }
            boolean registeredSomething = false;
            for (String[] request : requests) {
                final boolean put = "PUT".equals(request[0]);
                final boolean ok = send(request[0], request[1]);
                try {
                    if (put) {
                        if (ok) {
                            registered.put(request[1], now);
                            registeredSomething = true;
                        }
                    } else if (ok) {
                        registered.remove(request[1]);
                    } else {
                        registered.put(request[1], 0);
                    }
                } catch (Exception ignore) {
                }
            }
            if (!requests.isEmpty()) {
                prefs().edit().putString(KEY_REGISTERED, registered.toString()).apply();
            }
            if (registeredSomething) {
                refreshIfNeeded(true);
            }
        });
    }

    private static boolean send(String method, String hash) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(REGISTRY_URL + "/" + hash).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(20000);
            return connection.getResponseCode() == 204;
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
