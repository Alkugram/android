package org.telegram.messenger;

import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.TimeZone;

/**
 * AlkuGram (same as iOS AlkuGramRegistrationEstimate + AlkuGramRegistrationCollector): a rough registration month
 * for a Telegram user ID, shown next to the ID in a profile.
 *
 * <p>Telegram does not publish registration dates. User IDs are handed out in ranges that are used up over time, so
 * the ID only brackets the date: the estimate is a linear interpolation between ID → date pairs of accounts whose
 * creation date is publicly known (community dataset github.com/jobians/telegram-id-age), made non-decreasing by
 * pool-adjacent-violators smoothing. When Telegram itself shows the month (peer settings of non-contacts), that one is
 * shown as is.
 *
 * <p>Collection (opt-out in AlkuGram ▸ Privacy): the user ID rounded down to 100 000 and "YYYY-MM", plus a hash of
 * this install's random id. Never the account's own ID, names, usernames or phone numbers. Each pair is sent once.
 */
public final class AlkuGramRegistration {

    private AlkuGramRegistration() {
    }

    /** (user ID, days since 1970-01-01), ascending in both. */
    private static final long[][] BUNDLED = {
        {0L, 15931}, {2768409L, 16010}, {7679610L, 16070}, {11538514L, 16102},
        {15835244L, 16121}, {23646077L, 16127}, {38015510L, 16130}, {44634663L, 16196},
        {46145305L, 16205}, {54845238L, 16333}, {63263518L, 16370}, {101260938L, 16500},
        {101323197L, 16507}, {103204956L, 16586}, {110306839L, 16600}, {117335818L, 16647},
        {124872445L, 16664}, {127929227L, 16697}, {133909606L, 16715}, {143445125L, 16770},
        {152663903L, 16792}, {171295414L, 16869}, {181783990L, 16901}, {222021233L, 16960},
        {225034354L, 16970}, {278941742L, 17054}, {285253072L, 17092}, {294851037L, 17124},
        {297621225L, 17151}, {328594461L, 17194}, {337808429L, 17218}, {341546272L, 17219},
        {352940995L, 17221}, {369669043L, 17256}, {400169472L, 17378}, {805158066L, 18092},
        {1974255900L, 18912}, {5027173742L, 18969}, {5045293264L, 19005}, {5058656440L, 19049},
        {5115611150L, 19050}, {5146957707L, 19051}, {5176979299L, 19064}, {5265465317L, 19079},
        {5308260177L, 19107}, {5382328014L, 19163}, {5434011049L, 19172}, {5471161531L, 19195},
        {5531055155L, 19216}, {5579299366L, 19264}, {5601951167L, 19267}, {5694304508L, 19274},
        {5760910699L, 19336}, {5830579892L, 19382}, {5924114443L, 19408}, {6138563483L, 19477},
        {6326011828L, 19545}, {6480882841L, 19664}, {6540611294L, 19722}, {6709035645L, 19744},
        {6854829938L, 19754}, {6912423865L, 19764}, {7002435197L, 19819}, {7089384263L, 19886},
        {7233152998L, 19904}, {7248991615L, 19922}, {7282395752L, 19949}, {7368140649L, 19976},
        {7454492493L, 19998}, {7701002272L, 20097}, {7827228080L, 20121}, {7864120329L, 20252},
        {8045693322L, 20280}, {8200159552L, 20343}, {8223980896L, 20344}, {8336577383L, 20388},
        {8429898446L, 20420}, {8487527062L, 20434}, {8555016753L, 20464}, {8581974293L, 20470},
        {8625334644L, 20579}, {8688956126L, 20593}, {8947299430L, 20660}, {8976922282L, 20701},
    };

    private static final String KEY_ANCHORS = "alkugram.regdates.anchors";
    private static final String KEY_ANCHORS_STAMP = "alkugram.regdates.anchorsStamp";
    private static final String KEY_ANCHORS_CHECKED = "alkugram.regdates.anchorsChecked";
    private static final String KEY_SENT = "alkugram.regdates.sent";

    private static final long BUCKET = 100_000L;
    private static final int MAX_SENT = 5000;
    private static final int MAX_PENDING = 500;
    private static final int FLUSH_BATCH = 25;
    private static final long FLUSH_DELAY_MS = 60_000L;
    private static final long ANCHORS_REFRESH_MS = 12L * 60 * 60 * 1000;

    private static final String[] MONTHS_RU = {"янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек"};
    private static final String[] MONTHS_EN = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
    private static final String[] MONTHS_ZH = {"1月", "2月", "3月", "4月", "5月", "6月", "7月", "8月", "9月", "10月", "11月", "12月"};
    private static final String[] MONTHS_AR = {"ينا", "فبر", "مار", "أبر", "ماي", "يون", "يول", "أغس", "سبت", "أكت", "نوف", "ديس"};

    private static long cachedStamp = -1;
    private static long[][] cachedAnchors;

    private static synchronized long[][] anchors() {
        final SharedPreferences prefs = AlkuGramConfig.getPreferences();
        final long stamp = prefs.getLong(KEY_ANCHORS_STAMP, 0);
        if (cachedAnchors != null && stamp == cachedStamp) {
            return cachedAnchors;
        }
        // (id, day, weight)
        final ArrayList<double[]> points = new ArrayList<>();
        for (long[] a : BUNDLED) {
            points.add(new double[]{a[0], a[1], 1});
        }
        try {
            final String stored = prefs.getString(KEY_ANCHORS, null);
            if (stored != null) {
                final JSONArray array = new JSONArray(stored);
                for (int i = 0; i < array.length(); i++) {
                    final JSONArray item = array.optJSONArray(i);
                    if (item == null || item.length() < 3) continue;
                    final long id = item.getLong(0);
                    final double day = item.getDouble(1);
                    final double weight = Math.min(30, Math.max(1, item.getDouble(2)));
                    if (id > 0 && day > 15000 && day < 40000) {
                        points.add(new double[]{id, day, weight});
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e(e, false);
        }
        Collections.sort(points, (x, y) -> Double.compare(x[0], y[0]));
        // merge equal IDs so interpolation never divides by zero
        final ArrayList<double[]> merged = new ArrayList<>();
        for (double[] p : points) {
            if (!merged.isEmpty() && merged.get(merged.size() - 1)[0] == p[0]) {
                final double[] last = merged.get(merged.size() - 1);
                final double weight = last[2] + p[2];
                last[1] = (last[1] * last[2] + p[1] * p[2]) / weight;
                last[2] = weight;
            } else {
                merged.add(p.clone());
            }
        }
        // weighted pool-adjacent-violators on the days: (day, weight, count)
        final ArrayList<double[]> blocks = new ArrayList<>();
        for (double[] p : merged) {
            blocks.add(new double[]{p[1], p[2], 1});
            while (blocks.size() >= 2 && blocks.get(blocks.size() - 2)[0] > blocks.get(blocks.size() - 1)[0]) {
                final double[] b = blocks.remove(blocks.size() - 1);
                final double[] a = blocks.remove(blocks.size() - 1);
                final double weight = a[1] + b[1];
                blocks.add(new double[]{(a[0] * a[1] + b[0] * b[1]) / weight, weight, a[2] + b[2]});
            }
        }
        final long[][] result = new long[merged.size()][];
        int index = 0;
        for (double[] block : blocks) {
            for (int i = 0; i < (int) block[2]; i++) {
                result[index] = new long[]{(long) merged.get(index)[0], Math.round(block[0])};
                index++;
            }
        }
        cachedStamp = stamp;
        cachedAnchors = result.length == 0 ? BUNDLED : result;
        return cachedAnchors;
    }

    private static String monthName(int month) {
        return AlkuGramLang.alkuL(MONTHS_RU[month - 1], MONTHS_EN[month - 1], MONTHS_ZH[month - 1], MONTHS_AR[month - 1]);
    }

    /** "мар 2021" for Telegram's own "MM.YYYY", or null. */
    public static String exactMonthString(String value) {
        final int[] parsed = parseMonth(value);
        return parsed == null ? null : monthName(parsed[0]) + " " + parsed[1];
    }

    /** {month, year} of "MM.YYYY". */
    private static int[] parseMonth(String value) {
        if (TextUtils.isEmpty(value)) return null;
        final String[] parts = value.split("\\.");
        if (parts.length != 2) return null;
        try {
            final int month = Integer.parseInt(parts[0].trim());
            final int year = Integer.parseInt(parts[1].trim());
            if (month < 1 || month > 12 || year < 2013 || year > 2100) return null;
            return new int[]{month, year};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "≈ янв 2020" (or "≥ сен 2026" beyond the newest known account), or null. */
    public static String monthString(long userId) {
        final long[][] anchors = anchors();
        if (userId <= 0 || anchors.length == 0) return null;
        long day;
        boolean beyond = false;
        final long[] first = anchors[0], last = anchors[anchors.length - 1];
        if (userId >= last[0]) {
            day = last[1];
            beyond = userId > last[0];
        } else if (userId <= first[0]) {
            day = first[1];
        } else {
            int low = 0, high = anchors.length - 1;
            while (high - low > 1) {
                final int mid = (low + high) >>> 1;
                if (anchors[mid][0] <= userId) low = mid; else high = mid;
            }
            final long[] a = anchors[low], b = anchors[high];
            final double fraction = (double) (userId - a[0]) / (double) (b[0] - a[0]);
            day = a[1] + Math.round((b[1] - a[1]) * fraction);
        }
        final Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        calendar.setTimeInMillis(day * 86_400_000L);
        final int month = calendar.get(Calendar.MONTH) + 1;
        final int year = calendar.get(Calendar.YEAR);
        return (beyond ? "≥ " : "≈ ") + monthName(month) + " " + year;
    }

    /** The registration text for a profile: Telegram's exact month when known, the estimate otherwise. */
    public static String profileText(long userId, String exactMonth) {
        final String exact = exactMonthString(exactMonth);
        return exact != null ? exact : monthString(userId);
    }

    // region collection

    private static final LinkedHashMap<String, String[]> pending = new LinkedHashMap<>();
    private static ArrayList<String> sent;
    private static HashSet<String> sentSet;
    private static boolean sending;
    private static boolean flushScheduled;

    private static void loadSent() {
        if (sent != null) return;
        sent = new ArrayList<>();
        sentSet = new HashSet<>();
        try {
            final String stored = AlkuGramConfig.getPreferences().getString(KEY_SENT, null);
            if (stored != null) {
                final JSONArray array = new JSONArray(stored);
                for (int i = 0; i < array.length(); i++) {
                    final String key = array.optString(i, null);
                    if (key != null && sentSet.add(key)) sent.add(key);
                }
            }
        } catch (Exception e) {
            FileLog.e(e, false);
        }
    }

    private static String reporter() {
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256").digest(("alkugram-regdates:" + AlkuGramStats.installId()).getBytes("UTF-8"));
            final StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format(Locale.US, "%02x", digest[i]));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Telegram showed the registration month "MM.YYYY" of a user (peer settings); queues the anonymized pair. */
    public static void record(long userId, String month) {
        if (userId <= 0 || !AlkuGramConfig.shareRegistrationDates) return;
        final int[] parsed = parseMonth(month);
        if (parsed == null) return;
        final String normalized = String.format(Locale.US, "%04d-%02d", parsed[1], parsed[0]);
        final long bucket = userId / BUCKET * BUCKET;
        AndroidUtilities.runOnUIThread(() -> {
            loadSent();
            final String key = bucket + "|" + normalized;
            if (sentSet.contains(key) || pending.containsKey(key) || pending.size() >= MAX_PENDING) return;
            pending.put(key, new String[]{Long.toString(bucket), normalized});
            if (pending.size() >= FLUSH_BATCH) {
                flush();
            } else if (!flushScheduled) {
                flushScheduled = true;
                AndroidUtilities.runOnUIThread(() -> {
                    flushScheduled = false;
                    flush();
                }, FLUSH_DELAY_MS);
            }
        });
    }

    private static void flush() {
        if (sending || pending.isEmpty()) return;
        final ArrayList<String> keys = new ArrayList<>();
        final JSONArray samples = new JSONArray();
        try {
            for (java.util.Map.Entry<String, String[]> entry : pending.entrySet()) {
                if (keys.size() >= 100) break;
                keys.add(entry.getKey());
                final JSONObject sample = new JSONObject();
                sample.put("id", Long.parseLong(entry.getValue()[0]));
                sample.put("month", entry.getValue()[1]);
                samples.put(sample);
            }
            final JSONObject body = new JSONObject();
            body.put("reporter", reporter());
            body.put("samples", samples);
            sending = true;
            AlkuGramShopApi.post("/v1/regdates", body, (result, error, code) -> AndroidUtilities.runOnUIThread(() -> {
                sending = false;
                if (error != null) return; // kept for the next report
                for (String key : keys) {
                    pending.remove(key);
                    if (sentSet.add(key)) sent.add(key);
                }
                while (sent.size() > MAX_SENT) sentSet.remove(sent.remove(0));
                AlkuGramConfig.getPreferences().edit().putString(KEY_SENT, new JSONArray(sent).toString()).apply();
                if (pending.size() >= FLUSH_BATCH) flush();
            }));
        } catch (Exception e) {
            sending = false;
            FileLog.e(e, false);
        }
    }

    /** Downloads the collected anchors at most every 12 hours; {@link #monthString} merges them. */
    public static void refreshAnchorsIfNeeded() {
        final SharedPreferences prefs = AlkuGramConfig.getPreferences();
        final long now = System.currentTimeMillis();
        if (now - prefs.getLong(KEY_ANCHORS_CHECKED, 0) < ANCHORS_REFRESH_MS) return;
        AlkuGramShopApi.get("/v1/regdates/anchors", null, (result, error, code) -> {
            if (error != null || result == null) return;
            prefs.edit().putLong(KEY_ANCHORS_CHECKED, now).apply();
            final JSONArray items = result.optJSONArray("anchors");
            if (items == null) return;
            final JSONArray anchors = new JSONArray();
            for (int i = 0; i < items.length(); i++) {
                final JSONArray item = items.optJSONArray(i);
                if (item == null || item.length() < 3) continue;
                try {
                    anchors.put(new JSONArray().put(item.getLong(0)).put(item.getLong(1)).put(item.getLong(2)));
                } catch (Exception ignore) {
                }
            }
            prefs.edit().putString(KEY_ANCHORS, anchors.toString()).putLong(KEY_ANCHORS_STAMP, now).apply();
        });
    }

    // endregion
}
