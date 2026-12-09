/*
 * AlkuGram: anonymous usage ping (iOS AlkuGramStats). When the app comes to the front, at most every 3 hours and only
 * with a signed-in account. No Telegram ids, usernames or phone numbers: an anonymous install id, version, OS, device,
 * language and the number of accounts. Errors are ignored.
 */

package org.telegram.messenger;

import android.os.Build;

import org.json.JSONObject;

import java.util.Locale;
import java.util.UUID;

public class AlkuGramStats {

    private static final long INTERVAL_MS = 3 * 60 * 60 * 1000L;
    private static boolean inFlight;

    /**
     * One id per device (iOS keeps it in the Keychain): derived from ANDROID_ID, which Android scopes to this app's signing
     * key and keeps across reinstalls, so a reinstall doesn't show up as a new user. Only a hash of it leaves the device.
     * An id already stored by an earlier build is kept as is.
     */
    public static String installId() {
        String id = AlkuGramConfig.getPreferences().getString(AlkuGramConfig.KEY_INSTALL_ID, null);
        if (id == null || !id.matches("^[A-Fa-f0-9-]{16,64}$")) {
            id = null;
            try {
                final String androidId = android.provider.Settings.Secure.getString(ApplicationLoader.applicationContext.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
                if (androidId != null && !androidId.isEmpty() && !"9774d56d682e549c".equals(androidId)) {
                    id = UUID.nameUUIDFromBytes(("alkugram:" + androidId).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().toLowerCase(Locale.ROOT);
                }
            } catch (Exception ignore) {
            }
            if (id == null) {
                id = UUID.randomUUID().toString().toLowerCase(Locale.ROOT);
            }
            AlkuGramConfig.getPreferences().edit().putString(AlkuGramConfig.KEY_INSTALL_ID, id).apply();
        }
        return id;
    }

    /** Device name for the stats and crash reports, e.g. "Xiaomi 23078PND5G". */
    public static String device() {
        return (Build.MANUFACTURER + " " + Build.MODEL).trim();
    }

    /** Main thread, when the app comes to the front. */
    public static void onForeground() {
        if (inFlight) {
            return;
        }
        final long last = AlkuGramConfig.getPreferences().getLong(AlkuGramConfig.KEY_STATS_LAST_PING, 0);
        if (System.currentTimeMillis() - last < INTERVAL_MS) {
            return;
        }
        int accounts = 0;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                accounts++;
            }
        }
        if (accounts == 0) {
            return;
        }
        try {
            final JSONObject body = new JSONObject();
            body.put("install_id", installId());
            body.put("version", BuildVars.BUILD_VERSION_STRING);
            // The server labels builds with their platform ("Android 6" / "iOS 78") from os; platform is sent as well.
            body.put("platform", "android");
            body.put("build", String.valueOf(BuildConfig.ALKUGRAM_BUILD));
            body.put("os", "Android " + Build.VERSION.RELEASE);
            body.put("device", device());
            body.put("lang", AlkuGramLang.language());
            body.put("accounts", accounts);
            inFlight = true;
            AlkuGramShopApi.post("/v1/stats/ping", body, (result, error, code) -> {
                inFlight = false;
                if (error == null) {
                    AlkuGramConfig.getPreferences().edit().putLong(AlkuGramConfig.KEY_STATS_LAST_PING, System.currentTimeMillis()).apply();
                }
            });
        } catch (Exception ignore) {
            inFlight = false;
        }
    }
}
