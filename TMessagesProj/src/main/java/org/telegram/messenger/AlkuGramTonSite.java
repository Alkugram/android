/*
 * AlkuGram for Android (iOS 42f9af5c21): TON Sites straight from the TON network. TON DNS through liteservers, the
 * site's ADNL address through the DHT, HTTP over RLDP (or a TON Storage bag), in the tonsite Go module
 * (tonsite/go, built into TMessagesProj/libs/tonsite.aar by tonsite/build.sh). Telegram's HTTP gateway stays the
 * fallback: a request that fails here is left to the web view, which loads it from the gateway as stock does.
 */

package org.telegram.messenger;

import android.content.SharedPreferences;
import android.text.TextUtils;
import android.webkit.WebResourceResponse;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

public final class AlkuGramTonSite {

    private static final String KEY_DIRECT = "alkugram.tonsite.direct";

    private static Boolean available;

    /** Whether TON Sites open directly (on by default); off sends every request through the gateway. */
    public static boolean isDirect() {
        return AlkuGramConfig.getPreferences().getBoolean(KEY_DIRECT, true);
    }

    public static void setDirect(boolean direct) {
        final SharedPreferences.Editor editor = AlkuGramConfig.getPreferences().edit();
        editor.putBoolean(KEY_DIRECT, direct).apply();
        if (direct) {
            warmUp();
        }
    }

    /** The Go library is only in the builds that package it (TMessagesProj_App). */
    public static boolean isAvailable() {
        if (available == null) {
            try {
                Class.forName("org.alkugram.tonsite.Tonsite");
                available = true;
            } catch (Throwable e) {
                available = false;
            }
        }
        return available;
    }

    /** Connects to the TON network in the background, so the first page opens sooner. */
    public static void warmUp() {
        if (!isDirect() || !isAvailable()) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            try {
                org.alkugram.tonsite.Tonsite.start("");
            } catch (Throwable e) {
                FileLog.d("TonSite start failed: " + e);
            }
        });
    }

    /**
     * One request to {@code host} (a .ton, .adnl or .bag name), blocking; null when it fails or can't be made here
     * (only GET and HEAD: a web view request carries no body), so the caller falls back to the gateway.
     */
    public static WebResourceResponse fetch(String method, String host, String encodedPath, String encodedQuery, Map<String, String> requestHeaders) {
        if (TextUtils.isEmpty(host) || !isDirect() || !isAvailable()) {
            return null;
        }
        if (method == null) {
            method = "GET";
        }
        final String upper = method.toUpperCase(Locale.ROOT);
        if (!upper.equals("GET") && !upper.equals("HEAD")) {
            return null;
        }
        final StringBuilder url = new StringBuilder("http://").append(host);
        url.append(TextUtils.isEmpty(encodedPath) ? "/" : (encodedPath.startsWith("/") ? encodedPath : "/" + encodedPath));
        if (!TextUtils.isEmpty(encodedQuery)) {
            url.append('?').append(encodedQuery);
        }
        final long start = System.currentTimeMillis();
        try {
            final JSONObject headers = new JSONObject();
            if (requestHeaders != null) {
                for (Map.Entry<String, String> e : requestHeaders.entrySet()) {
                    final String key = e.getKey();
                    if (key == null) continue;
                    switch (key.toLowerCase(Locale.ROOT)) {
                        case "host":
                        case "accept-encoding":
                        case "content-length":
                        case "connection":
                            break;
                        default:
                            headers.put(key, e.getValue());
                    }
                }
            }
            final org.alkugram.tonsite.Response response = org.alkugram.tonsite.Tonsite.fetch(upper, url.toString(), headers.toString(), null);
            if (response == null) {
                return null;
            }
            final HashMap<String, String> responseHeaders = new HashMap<>();
            String contentType = null;
            try {
                final JSONObject parsed = new JSONObject(response.getHeaders());
                for (Iterator<String> it = parsed.keys(); it.hasNext(); ) {
                    final String key = it.next();
                    final String value = parsed.optString(key);
                    switch (key.toLowerCase(Locale.ROOT)) {
                        case "transfer-encoding":
                        case "content-encoding":
                        case "content-length":
                        case "connection":
                            break;
                        case "content-type":
                            contentType = value;
                            // fall through
                        default:
                            responseHeaders.put(key, value);
                    }
                }
            } catch (Exception ignore) {
            }
            final byte[] body = response.getBody() != null ? response.getBody() : new byte[0];
            String mime = "application/octet-stream";
            String charset = null;
            if (!TextUtils.isEmpty(contentType)) {
                final String[] parts = contentType.split(";");
                if (!TextUtils.isEmpty(parts[0].trim())) {
                    mime = parts[0].trim();
                }
                for (int i = 1; i < parts.length; i++) {
                    final String part = parts[i].trim();
                    if (part.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                        charset = part.substring(8).replace("\"", "");
                    }
                }
            }
            final int status = (int) response.getStatus();
            FileLog.d("TonSite direct " + url + " " + status + " in " + (System.currentTimeMillis() - start) + "ms");
            return new WebResourceResponse(mime, charset, status, reason(status), responseHeaders, new ByteArrayInputStream(body));
        } catch (Throwable e) {
            FileLog.d("TonSite direct " + url + " failed after " + (System.currentTimeMillis() - start) + "ms: " + e + "; using gateway");
            return null;
        }
    }

    /** WebResourceResponse refuses an empty reason phrase. */
    private static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 204: return "No Content";
            case 206: return "Partial Content";
            case 301: return "Moved Permanently";
            case 302: return "Found";
            case 303: return "See Other";
            case 304: return "Not Modified";
            case 307: return "Temporary Redirect";
            case 308: return "Permanent Redirect";
            case 400: return "Bad Request";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 500: return "Internal Server Error";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            default: return "Status " + status;
        }
    }

    private AlkuGramTonSite() {
    }
}
