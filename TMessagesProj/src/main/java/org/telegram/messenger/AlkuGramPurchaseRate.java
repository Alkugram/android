package org.telegram.messenger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;

/**
 * AlkuGram (iOS AlkuGramPurchaseRate): the coin's (TON, now GRAM) price in USDT at the hour of a purchase, from KuCoin's
 * public candles (its history reaches back to 2022, unlike the free price APIs). Telegram's dollar figure for a
 * collectible is the coin amount at today's rate; this is the rate of the day it was bought. Kept in memory per hour,
 * so a screen that rebuilds asks once.
 */
public final class AlkuGramPurchaseRate {

    private AlkuGramPurchaseRate() {
    }

    public interface Callback {
        /** On the main thread; rate is null when there is none. */
        void run(Double rate);
    }

    private static final HashMap<Long, Double> cache = new HashMap<>();

    private static long hourStart(long timestamp) {
        return timestamp - timestamp % 3600;
    }

    /** Only TON (GRAM) purchases have a rate history. */
    public static boolean supports(String cryptoCurrency) {
        final String coin = cryptoCurrency == null || cryptoCurrency.isEmpty() ? "TON" : cryptoCurrency.toUpperCase(Locale.ROOT);
        return "TON".equals(coin) || "GRAM".equals(coin);
    }

    /** The rate already loaded for this hour, if any. */
    public static Double cached(long timestamp) {
        synchronized (cache) {
            return cache.get(hourStart(timestamp));
        }
    }

    /** The opening price of the hour of timestamp (seconds), delivered on the main thread. */
    public static void load(long timestamp, Callback callback) {
        final long start = hourStart(timestamp);
        final Double known = cached(timestamp);
        if (known != null) {
            AndroidUtilities.runOnUIThread(() -> callback.run(known));
            return;
        }
        AlkuGramQueues.net.postRunnable(() -> {
            Double rate = null;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL("https://api.kucoin.com/api/v1/market/candles?type=1hour&symbol=GRAM-USDT&startAt=" + start + "&endAt=" + (start + 3600)).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);
                if (connection.getResponseCode() == 200) {
                    final JSONArray candles = new JSONObject(read(connection.getInputStream())).optJSONArray("data");
                    if (candles != null && candles.length() > 0) {
                        // Newest first: [time, open, close, high, low, volume, turnover].
                        JSONArray candle = null;
                        for (int i = 0; i < candles.length(); i++) {
                            final JSONArray c = candles.optJSONArray(i);
                            if (c != null && String.valueOf(start).equals(c.optString(0))) {
                                candle = c;
                                break;
                            }
                        }
                        if (candle == null) {
                            candle = candles.optJSONArray(candles.length() - 1);
                        }
                        if (candle != null && candle.length() > 1) {
                            final double open = Double.parseDouble(candle.optString(1));
                            if (open > 0) {
                                rate = open;
                            }
                        }
                    }
                }
                connection.disconnect();
            } catch (Exception e) {
                FileLog.e(e);
            }
            if (rate != null) {
                synchronized (cache) {
                    cache.put(start, rate);
                }
            }
            final Double result = rate;
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }

    /** Dollars (in cents) the coin amount (nano) was worth at the rate. */
    public static long cents(double rate, long cryptoAmount) {
        return Math.round(rate * cryptoAmount / 1_000_000_000.0 * 100.0);
    }

    /** "$1.23" ("$0.1234" under a dollar), as iOS shows the rate. */
    public static String rateText(double rate) {
        return "$" + String.format(Locale.US, rate < 1.0 ? "%.4f" : "%.2f", rate);
    }

    private static String read(InputStream stream) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        int n;
        while ((n = stream.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        stream.close();
        return out.toString("UTF-8");
    }
}
