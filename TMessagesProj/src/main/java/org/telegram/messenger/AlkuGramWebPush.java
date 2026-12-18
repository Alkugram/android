package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;

import com.google.firebase.FirebaseApp;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AlkuGram pushes, as on iOS (AlkuGramWebPush.swift). Telegram's servers only push to Telegram's own Firebase
 * project, so they can't reach AlkuGram over FCM. Instead every account subscribes to Web Push (token_type 10,
 * like web.telegram.org) with AlkuGram's relay as the endpoint: `<relay>/push/f/<fcmToken>/<id>`. Telegram POSTs
 * RFC 8291 encrypted pushes there, the relay forwards the ciphertext to this phone over FCM with AlkuGram's own
 * Firebase project, and this class decrypts it with a key pair that never leaves the phone and hands Telegram's
 * JSON to the usual push parser.
 *
 * Needs a google-services.json of AlkuGram's own Firebase project; with Telegram's (tmessages2) FCM can't get a
 * token at all, so {@link #isAvailable()} is false and the keep-alive connection is the default instead.
 */
public class AlkuGramWebPush {

    public static final String DEFAULT_RELAY_URL = "https://push.alkugram.lol";
    public static final int TOKEN_TYPE_WEB_PUSH = 10;

    private static final String PREFS = "alkugram_webpush";
    private static final String KEY_PRIVATE = "privateKey";
    private static final String KEY_PUBLIC = "publicKey";
    private static final String KEY_AUTH = "authSecret";
    private static final String KEY_ID = "id";
    private static final String KEY_REGISTERED = "registered";
    private static final String KEY_RELAY_URL = "relayUrl";
    private static final String KEY_ENABLED = "relayEnabled";
    private static final String KEY_RESULT = "result";
    private static final String TELEGRAM_PROJECT = "tmessages2";

    private static final Object lock = new Object();
    private static PrivateKey privateKey;
    private static byte[] publicKey;
    private static byte[] authSecret;
    private static Boolean available;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Whether the app is built with AlkuGram's own Firebase project, so FCM can deliver the relay's pushes. */
    public static boolean isAvailable() {
        if (available == null) {
            boolean result = false;
            try {
                String project = FirebaseApp.getInstance().getOptions().getProjectId();
                result = !TextUtils.isEmpty(project) && !TELEGRAM_PROJECT.equals(project);
            } catch (Throwable ignore) {
            }
            available = result;
        }
        return available;
    }

    /** Default of the keep-alive service and background connection: on while pushes can't arrive. */
    public static boolean keepAliveByDefault() {
        return !isAvailable() || !isEnabled();
    }

    // region Relay settings (iOS AlkuGramPushRelayController)

    /**
     * Whether accounts subscribe through the relay. On by default: unlike iOS there's no direct path on Android
     * (Telegram can't push to AlkuGram's Firebase project), so off means the keep-alive connection only.
     */
    public static boolean isEnabled() {
        return prefs().getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** The relay's base address; the default one unless set on the push relay screen. */
    public static String relayUrl() {
        String url = prefs().getString(KEY_RELAY_URL, null);
        return TextUtils.isEmpty(url) ? DEFAULT_RELAY_URL : url;
    }

    public static void setRelayUrl(String url) {
        String value = url == null ? "" : url.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (TextUtils.isEmpty(value) || DEFAULT_RELAY_URL.equals(value)) {
            prefs().edit().remove(KEY_RELAY_URL).apply();
        } else {
            prefs().edit().putString(KEY_RELAY_URL, value).apply();
        }
    }

    /** Per-account outcome of the last registration this run: "" when it worked, the error text otherwise. */
    private static final java.util.concurrent.ConcurrentHashMap<Integer, String> results = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long resultsTime;

    /** The registration result of an account this run, or null while none came yet. */
    public static String registrationResult(int account) {
        return results.get(account);
    }

    public static long registrationResultsTime() {
        return resultsTime;
    }

    public static void clearRegistrationResults() {
        results.clear();
        resultsTime = 0;
    }

    /** Whether Telegram holds a relay subscription of this account (the last registration that succeeded). */
    public static boolean hasSubscription(int account) {
        return prefs().getString(KEY_REGISTERED + account, null) != null;
    }

    /** The last result kept across launches, for "Report a Problem": time and ok / error, nothing secret. */
    public static String lastResult(int account) {
        return prefs().getString(KEY_RESULT + account, null);
    }

    private static void noteResult(int account, String error) {
        results.put(account, error == null ? "" : error);
        resultsTime = System.currentTimeMillis();
        prefs().edit().putString(KEY_RESULT + account, new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + " " + (error == null ? "ok" : "error " + error)).apply();
    }

    /** "Through the relay": turns it on and registers every account again with the current token. */
    public static void connect() {
        setEnabled(true);
        clearRegistrationResults();
        reregister();
    }

    private static void reregister() {
        if (!TextUtils.isEmpty(SharedConfig.pushString)) {
            // Resets registeredForPush of every account, so registerForPush runs even for an unchanged token.
            PushListenerController.sendRegistrationToServer(SharedConfig.pushType, SharedConfig.pushString);
        }
    }

    /**
     * "Without the relay": removes the relay subscription of every account from Telegram, then turns the relay off,
     * so the background connection becomes the default. Also works when it's already off: it clears a subscription
     * an earlier attempt left behind. {@code done} runs on the main thread.
     */
    public static void disconnect(Runnable done) {
        final int[] pending = {1};
        final boolean[] finished = {false};
        final Runnable finish = () -> {
            if (finished[0]) {
                return;
            }
            finished[0] = true;
            setEnabled(false);
            clearRegistrationResults();
            reregister();
            ApplicationLoader.startPushService();
            if (done != null) {
                done.run();
            }
        };
        final Runnable countDown = () -> {
            if (--pending[0] == 0) {
                finish.run();
            }
        };
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            final int account = a;
            final String token = prefs().getString(KEY_REGISTERED + a, null);
            if (token == null || !UserConfig.getInstance(a).isClientActivated()) {
                continue;
            }
            pending[0]++;
            unregister(account, token, () -> AndroidUtilities.runOnUIThread(countDown));
        }
        AndroidUtilities.runOnUIThread(finish, 20_000);
        countDown.run();
    }

    private static void unregister(int account, String token, Runnable onDone) {
        TL_account.unregisterDevice req = new TL_account.unregisterDevice();
        req.token_type = TOKEN_TYPE_WEB_PUSH;
        req.token = token;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig userConfig = UserConfig.getInstance(a);
            if (a != account && userConfig.isClientActivated()) {
                req.other_uids.add(userConfig.getClientUserId());
            }
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error == null && token.equals(prefs().getString(KEY_REGISTERED + account, null))) {
                prefs().edit().remove(KEY_REGISTERED + account).apply();
            }
            if (onDone != null) {
                onDone.run();
            }
        });
    }

    // endregion

    /**
     * Asks once to leave AlkuGram out of battery optimization, so Doze doesn't cut the background connection and
     * pushes arrive on time. Android shows its own dialog; nothing happens when the app is already exempt.
     */
    public static void maybeAskBatteryOptimization(android.app.Activity activity) {
        if (activity == null || android.os.Build.VERSION.SDK_INT < 23) {
            return;
        }
        SharedPreferences preferences = prefs();
        if (preferences.getBoolean("batteryAsked", false)) {
            return;
        }
        try {
            android.os.PowerManager powerManager = (android.os.PowerManager) activity.getSystemService(Context.POWER_SERVICE);
            if (powerManager == null || powerManager.isIgnoringBatteryOptimizations(activity.getPackageName())) {
                return;
            }
            preferences.edit().putBoolean("batteryAsked", true).apply();
            android.content.Intent intent = new android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(android.net.Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    // region Keys

    private static void ensureKeys() {
        synchronized (lock) {
            if (privateKey != null) {
                return;
            }
            SharedPreferences preferences = prefs();
            try {
                String privateString = preferences.getString(KEY_PRIVATE, null);
                String publicString = preferences.getString(KEY_PUBLIC, null);
                String authString = preferences.getString(KEY_AUTH, null);
                if (privateString != null && publicString != null && authString != null) {
                    privateKey = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(privateString, Base64.NO_WRAP)));
                    publicKey = Base64.decode(publicString, Base64.NO_WRAP);
                    authSecret = Base64.decode(authString, Base64.NO_WRAP);
                    if (publicKey.length == 65 && authSecret.length == 16) {
                        return;
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
            try {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
                generator.initialize(new ECGenParameterSpec("secp256r1"));
                KeyPair pair = generator.generateKeyPair();
                privateKey = pair.getPrivate();
                publicKey = uncompressedPoint((ECPublicKey) pair.getPublic());
                authSecret = new byte[16];
                new SecureRandom().nextBytes(authSecret);
                preferences.edit()
                    .putString(KEY_PRIVATE, Base64.encodeToString(privateKey.getEncoded(), Base64.NO_WRAP))
                    .putString(KEY_PUBLIC, Base64.encodeToString(publicKey, Base64.NO_WRAP))
                    .putString(KEY_AUTH, Base64.encodeToString(authSecret, Base64.NO_WRAP))
                    .apply();
            } catch (Throwable e) {
                FileLog.e(e);
                privateKey = null;
            }
        }
    }

    private static byte[] uncompressedPoint(ECPublicKey key) {
        byte[] result = new byte[65];
        result[0] = 4;
        writeCoordinate(key.getW().getAffineX(), result, 1);
        writeCoordinate(key.getW().getAffineY(), result, 33);
        return result;
    }

    private static void writeCoordinate(BigInteger value, byte[] out, int offset) {
        byte[] bytes = value.toByteArray();
        int length = Math.min(bytes.length, 32);
        System.arraycopy(bytes, bytes.length - length, out, offset + 32 - length, length);
    }

    private static byte[] sharedSecret(byte[] senderPublicKey) throws Exception {
        if (senderPublicKey == null || senderPublicKey.length != 65 || senderPublicKey[0] != 4) {
            throw new IllegalArgumentException("sender key");
        }
        KeyFactory factory = KeyFactory.getInstance("EC");
        ECParameterSpec params = ((ECPublicKey) factory.generatePublic(new X509EncodedKeySpec(x509FromUncompressed(publicKey)))).getParams();
        byte[] x = new byte[32];
        byte[] y = new byte[32];
        System.arraycopy(senderPublicKey, 1, x, 0, 32);
        System.arraycopy(senderPublicKey, 33, y, 0, 32);
        ECPublicKeySpec spec = new ECPublicKeySpec(new ECPoint(new BigInteger(1, x), new BigInteger(1, y)), params);
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(privateKey);
        agreement.doPhase(factory.generatePublic(spec), true);
        return agreement.generateSecret();
    }

    /** SubjectPublicKeyInfo for a P-256 point, to get the curve parameters back from the stored public key. */
    private static byte[] x509FromUncompressed(byte[] point) {
        byte[] prefix = {
            0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, (byte) 0x86, 0x48, (byte) 0xce, 0x3d, 0x02, 0x01,
            0x06, 0x08, 0x2a, (byte) 0x86, 0x48, (byte) 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00
        };
        byte[] result = new byte[prefix.length + point.length];
        System.arraycopy(prefix, 0, result, 0, prefix.length);
        System.arraycopy(point, 0, result, prefix.length, point.length);
        return result;
    }

    // endregion

    // region Subscription

    /** A random number per account slot that the relay echoes back, so the push finds its account. */
    private static long accountId(int account) {
        SharedPreferences preferences = prefs();
        String key = KEY_ID + account;
        long id = preferences.getLong(key, 0);
        if (id == 0) {
            id = Math.abs(new SecureRandom().nextLong() % 1_000_000_000_000_000L) + 1;
            preferences.edit().putLong(key, id).apply();
        }
        return id;
    }

    private static int accountForId(long id) {
        SharedPreferences preferences = prefs();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (preferences.getLong(KEY_ID + a, 0) == id) {
                return a;
            }
        }
        return -1;
    }

    private static String base64Url(byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static byte[] fromBase64(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Base64.decode(value.replace('-', '+').replace('_', '/'), Base64.DEFAULT);
        } catch (Throwable e) {
            return null;
        }
    }

    /** The token Telegram stores for the subscription: canonical key order, as iOS registers it. */
    private static String subscriptionToken(int account, String fcmToken) {
        ensureKeys();
        if (privateKey == null || TextUtils.isEmpty(fcmToken) || !fcmToken.matches("[A-Za-z0-9_:\\-]+")) {
            return null;
        }
        String endpoint = relayUrl() + "/push/f/" + fcmToken + "/" + accountId(account);
        return "{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\"" + base64Url(publicKey) + "\",\"auth\":\"" + base64Url(authSecret) + "\"}}";
    }

    /**
     * Called from MessagesController.registerForPush instead of the plain FCM registration: subscribes the account
     * to Web Push on the relay. Returns false when Web Push isn't available and the caller should go on as usual.
     */
    public static boolean register(int account, String fcmToken, Runnable onDone) {
        if (!isAvailable() || !isEnabled()) {
            return false;
        }
        String token = subscriptionToken(account, fcmToken);
        if (token == null) {
            return false;
        }
        TL_account.registerDevice req = new TL_account.registerDevice();
        req.token_type = TOKEN_TYPE_WEB_PUSH;
        req.token = token;
        req.no_muted = false;
        req.app_sandbox = false;
        req.secret = new byte[0];
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig userConfig = UserConfig.getInstance(a);
            if (a != account && userConfig.isClientActivated()) {
                req.other_uids.add(userConfig.getClientUserId());
            }
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TLRPC.TL_boolTrue) {
                UserConfig userConfig = UserConfig.getInstance(account);
                userConfig.registeredForPush = true;
                SharedConfig.pushString = fcmToken;
                SharedConfig.pushType = PushListenerController.PUSH_TYPE_FIREBASE;
                userConfig.saveConfig(false);
                // A subscription to another relay address (or with an older token) would keep pushing as well.
                String previous = prefs().getString(KEY_REGISTERED + account, null);
                prefs().edit().putString(KEY_REGISTERED + account, token).apply();
                if (previous != null && !previous.equals(token)) {
                    unregister(account, previous, null);
                }
                noteResult(account, null);
            } else {
                if (error != null) {
                    FileLog.e("AlkuGram web push registration failed: " + error.text);
                }
                noteResult(account, error != null ? error.text : "no response");
            }
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(onDone);
            }
        });
        return true;
    }

    // endregion

    // region Receiving

    /** Whether an FCM message came from the relay: it carries the account id and the content encoding. */
    public static boolean isRelayMessage(Map<String, String> data) {
        return data != null && data.containsKey("a") && data.containsKey("e");
    }

    /** Handles a relayed push: decrypts it and runs it through Telegram's push parser for its account. */
    public static void onMessage(Map<String, String> data, long time) {
        int account = accountForId(Utilities.parseLong(data.get("a")));
        String json = null;
        try {
            json = decrypt(data);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        final int accountFinal = account;
        if (json == null || account < 0) {
            // Too large for FCM or undecryptable: wake the connection, the updates bring the message in.
            AndroidUtilities.runOnUIThread(() -> {
                ApplicationLoader.postInitApplication();
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    if ((accountFinal < 0 || a == accountFinal) && UserConfig.getInstance(a).isClientActivated()) {
                        ConnectionsManager.onInternalPushReceived(a);
                        ConnectionsManager.getInstance(a).resumeNetworkMaybe();
                    }
                }
            });
            return;
        }
        String converted = convert(json, account);
        if (converted != null) {
            PushListenerController.processWebPush(converted, time);
        }
    }

    /** Telegram's Web Push object in the shape of its FCM payload: `custom` as strings, `mute` as `silent`, and the account's user id. */
    private static String convert(String jsonString, int account) {
        try {
            JSONObject json = new JSONObject(jsonString);
            JSONObject custom = json.optJSONObject("custom");
            if (custom == null) {
                custom = new JSONObject();
                json.put("custom", custom);
            }
            String mute = json.optString("mute", "0");
            if (!TextUtils.isEmpty(mute) && !"0".equals(mute) && !custom.has("silent")) {
                custom.put("silent", 1);
            }
            if (!json.has("user_id")) {
                json.put("user_id", UserConfig.getInstance(account).getClientUserId());
            }
            if (!json.has("loc_args")) {
                json.put("loc_args", new JSONArray());
            }
            return json.toString();
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static String decrypt(Map<String, String> data) throws Exception {
        byte[] body = fromBase64(data.get("b"));
        if (body == null || body.length == 0) {
            return null;
        }
        ensureKeys();
        if (privateKey == null) {
            return null;
        }
        String encoding = data.get("e");
        byte[] plain;
        if ("aesgcm".equalsIgnoreCase(encoding)) {
            plain = decryptAesGcm(body, fromBase64(data.get("s")), fromBase64(data.get("k")));
        } else {
            plain = decryptAes128Gcm(body);
        }
        return plain == null ? null : new String(plain, StandardCharsets.UTF_8);
    }

    /** RFC 8291 / RFC 8188: salt(16) | rs(4) | idlen(1) | keyid (sender public key) | records. */
    private static byte[] decryptAes128Gcm(byte[] bytes) throws Exception {
        if (bytes.length <= 21) {
            return null;
        }
        byte[] salt = slice(bytes, 0, 16);
        int recordSize = (bytes[16] & 0xff) << 24 | (bytes[17] & 0xff) << 16 | (bytes[18] & 0xff) << 8 | (bytes[19] & 0xff);
        int idLength = bytes[20] & 0xff;
        if (recordSize <= 17 || bytes.length <= 21 + idLength) {
            return null;
        }
        byte[] senderPublicKey = slice(bytes, 21, 21 + idLength);
        byte[] ecdh = sharedSecret(senderPublicKey);

        byte[] keyInfo = concat("WebPush: info".getBytes(StandardCharsets.US_ASCII), new byte[]{0}, publicKey, senderPublicKey);
        byte[] ikm = hkdf(authSecret, ecdh, keyInfo, 32);
        byte[] cek = hkdf(salt, ikm, concat("Content-Encoding: aes128gcm".getBytes(StandardCharsets.US_ASCII), new byte[]{0}), 16);
        byte[] baseNonce = hkdf(salt, ikm, concat("Content-Encoding: nonce".getBytes(StandardCharsets.US_ASCII), new byte[]{0}), 12);

        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int offset = 21 + idLength;
        long sequence = 0;
        while (offset < bytes.length) {
            int end = Math.min(offset + recordSize, bytes.length);
            boolean isLast = end == bytes.length;
            byte[] record = openGcm(cek, nonce(baseNonce, sequence), slice(bytes, offset, end));
            // Plaintext is data | delimiter (2 for the last record, 1 otherwise) | zero padding.
            int length = record.length;
            while (length > 0 && record[length - 1] == 0) {
                length--;
            }
            if (length == 0 || record[length - 1] != (isLast ? 2 : 1)) {
                return null;
            }
            result.write(record, 0, length - 1);
            offset = end;
            sequence++;
        }
        return result.toByteArray();
    }

    /** draft-ietf-webpush-encryption-04 (what Telegram sends): salt and sender key in headers, 2-byte padding length per record. */
    private static byte[] decryptAesGcm(byte[] bytes, byte[] salt, byte[] senderPublicKey) throws Exception {
        if (salt == null || senderPublicKey == null) {
            return null;
        }
        byte[] ecdh = sharedSecret(senderPublicKey);
        byte[] ikm = hkdf(authSecret, ecdh, concat("Content-Encoding: auth".getBytes(StandardCharsets.US_ASCII), new byte[]{0}), 32);
        byte[] context = concat("P-256".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 0, 65}, publicKey, new byte[]{0, 65}, senderPublicKey);
        byte[] cek = hkdf(salt, ikm, concat("Content-Encoding: aesgcm".getBytes(StandardCharsets.US_ASCII), new byte[]{0}, context), 16);
        byte[] baseNonce = hkdf(salt, ikm, concat("Content-Encoding: nonce".getBytes(StandardCharsets.US_ASCII), new byte[]{0}, context), 12);

        int recordSize = 4096 + 16;
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int offset = 0;
        long sequence = 0;
        while (offset < bytes.length) {
            int end = Math.min(offset + recordSize, bytes.length);
            byte[] record = openGcm(cek, nonce(baseNonce, sequence), slice(bytes, offset, end));
            if (record.length < 2) {
                return null;
            }
            int padding = (record[0] & 0xff) << 8 | (record[1] & 0xff);
            if (2 + padding > record.length) {
                return null;
            }
            result.write(record, 2 + padding, record.length - 2 - padding);
            offset = end;
            sequence++;
        }
        return result.toByteArray();
    }

    private static byte[] hkdf(byte[] salt, byte[] ikm, byte[] info, int length) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] okm = mac.doFinal(concat(info, new byte[]{1}));
        return slice(okm, 0, length);
    }

    private static byte[] nonce(byte[] base, long sequence) {
        byte[] result = base.clone();
        for (int i = 0; i < 8; i++) {
            result[result.length - 1 - i] ^= (byte) ((sequence >> (8 * i)) & 0xff);
        }
        return result;
    }

    private static byte[] openGcm(byte[] key, byte[] nonce, byte[] sealed) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        return cipher.doFinal(sealed);
    }

    private static byte[] slice(byte[] bytes, int from, int to) {
        byte[] result = new byte[to - from];
        System.arraycopy(bytes, from, result, 0, result.length);
        return result;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    // endregion
}
