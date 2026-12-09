/*
 * AlkuGram: client of the AlkuGram shop server (shared with iOS): https://push.alkugram.lol/shop, JSON.
 * Errors come as HTTP >= 400 with {"detail": "..."}.
 */

package org.telegram.messenger;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class AlkuGramShopApi {

    public static final String BASE = "https://push.alkugram.lol/shop";

    public interface Callback {
        /** Main thread. {@code error} is null on success; {@code code} is the HTTP status (0 — network error). */
        void onResult(JSONObject result, String error, int code);
    }

    public static void get(String path, Map<String, String> headers, Callback callback) {
        request("GET", path, null, headers, callback);
    }

    public static void post(String path, JSONObject body, Callback callback) {
        request("POST", path, body, null, callback);
    }

    public static void request(String method, String path, JSONObject body, Map<String, String> headers, Callback callback) {
        Utilities.globalQueue.postRunnable(() -> {
            JSONObject result = null;
            String error = null;
            int code = 0;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(BASE + path).openConnection();
                connection.setRequestMethod(method);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("Accept", "application/json");
                if (headers != null) {
                    for (Map.Entry<String, String> e : headers.entrySet()) {
                        connection.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
                if (body != null) {
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json");
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                    }
                }
                code = connection.getResponseCode();
                final InputStream in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
                String text = "";
                if (in != null) {
                    final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    final byte[] chunk = new byte[8192];
                    int r;
                    while ((r = in.read(chunk)) > 0) {
                        buffer.write(chunk, 0, r);
                    }
                    in.close();
                    text = buffer.toString("UTF-8");
                }
                JSONObject json = null;
                try {
                    json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
                } catch (Exception ignore) {
                }
                if (code >= 400) {
                    error = json != null && json.has("detail") ? String.valueOf(json.opt("detail")) : ("HTTP " + code);
                } else if (json == null) {
                    error = AlkuGramLang.alkuL("Некорректный ответ сервера", "Invalid server response", "服务器响应无效", "استجابة الخادم غير صالحة");
                } else {
                    result = json;
                }
            } catch (Exception e) {
                error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            final JSONObject finalResult = result;
            final String finalError = error;
            final int finalCode = code;
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(finalResult, finalError, finalCode));
            }
        });
    }
}
