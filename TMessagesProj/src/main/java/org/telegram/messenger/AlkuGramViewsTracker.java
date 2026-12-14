/*
 * AlkuGram for Android — views gained by posts of the user's own channels today, since 00:00 local time (iOS AlkuGramViewsTracker).
 *
 * Telegram has no such API, so samples are taken whenever a post is displayed (the app refreshes view counts of
 * visible posts) and kept for two days in a small JSON file.
 */

package org.telegram.messenger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class AlkuGramViewsTracker {

    private static final int DAY = 24 * 60 * 60;
    private static final int SAMPLE_INTERVAL = 10 * 60;
    private static final int MAX_KEYS = 5000;

    private static final AlkuGramViewsTracker instance = new AlkuGramViewsTracker();

    public static AlkuGramViewsTracker getInstance() {
        return instance;
    }

    /** Sample: [time, views]. */
    private final HashMap<String, ArrayList<int[]>> samples = new HashMap<>();
    private volatile boolean loaded;
    private boolean loading;
    private boolean saveScheduled;
    private int midnight, nextMidnight;

    private File file() {
        return new File(ApplicationLoader.getFilesDirFixed(), "alkugram-views.json");
    }

    /**
     * Loads the samples once. Off the UI thread: a post shown before they are loaded counts 0 gained views and shows
     * the real number on its next bind.
     */
    private boolean loadIfNeeded() {
        if (loaded) {
            return true;
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            if (!loading) {
                loading = true;
                AlkuGramQueues.io.postRunnable(() -> {
                    // Read and parse without the lock; only the merge takes it.
                    final HashMap<String, ArrayList<int[]>> read = readFile();
                    synchronized (AlkuGramViewsTracker.this) {
                        if (!loaded) {
                            samples.putAll(read);
                            loaded = true;
                        }
                    }
                });
            }
            return false;
        }
        load();
        return true;
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        samples.putAll(readFile());
    }

    private HashMap<String, ArrayList<int[]>> readFile() {
        final HashMap<String, ArrayList<int[]>> samples = new HashMap<>();
        try {
            final File f = file();
            if (!f.exists()) {
                return samples;
            }
            final byte[] data = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0;
                while (off < data.length) {
                    final int r = in.read(data, off, data.length - off);
                    if (r < 0) {
                        break;
                    }
                    off += r;
                }
            }
            final JSONObject root = new JSONObject(new String(data, StandardCharsets.UTF_8));
            final Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                final String key = keys.next();
                final JSONArray arr = root.getJSONArray(key);
                final ArrayList<int[]> list = new ArrayList<>(arr.length() / 2);
                for (int i = 0; i + 1 < arr.length(); i += 2) {
                    list.add(new int[] { arr.getInt(i), arr.getInt(i + 1) });
                }
                samples.put(key, list);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return samples;
    }

    private void scheduleSave() {
        if (saveScheduled) {
            return;
        }
        saveScheduled = true;
        AlkuGramQueues.io.postRunnable(() -> {
            // A quick copy under the lock; the JSON is built outside it, so a post being bound never waits for it.
            final ArrayList<String> keys;
            final ArrayList<int[][]> values;
            synchronized (this) {
                saveScheduled = false;
                keys = new ArrayList<>(samples.size());
                values = new ArrayList<>(samples.size());
                for (Map.Entry<String, ArrayList<int[]>> e : samples.entrySet()) {
                    keys.add(e.getKey());
                    values.add(e.getValue().toArray(new int[0][]));
                }
            }
            final String json;
            try {
                final JSONObject root = new JSONObject();
                for (int k = 0; k < keys.size(); k++) {
                    final JSONArray arr = new JSONArray();
                    for (int[] s : values.get(k)) {
                        arr.put(s[0]);
                        arr.put(s[1]);
                    }
                    root.put(keys.get(k), arr);
                }
                json = root.toString();
            } catch (Exception e) {
                FileLog.e(e);
                return;
            }
            try (FileOutputStream out = new FileOutputStream(file())) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                FileLog.e(e);
            }
        }, 5000);
    }

    /** Records the current view count and returns the views gained today since 00:00 local time (0 if unknown or none). */
    public synchronized int gain(long dialogId, int messageId, int messageDate, int views) {
        final int now = (int) (System.currentTimeMillis() / 1000);
        if (!loadIfNeeded()) {
            return 0;
        }
        final String key = dialogId + ":" + messageId;

        ArrayList<int[]> list = samples.get(key);
        if (list == null) {
            list = new ArrayList<>();
        }
        boolean changed = false;
        if (list.isEmpty() || now - list.get(list.size() - 1)[0] >= SAMPLE_INTERVAL) {
            list.add(new int[] { now, views });
            changed = true;
        }
        // Keep two days of samples plus the newest one older than that (covers the baseline at midnight).
        int lastOld = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i)[0] <= now - 2 * DAY) {
                lastOld = i;
            }
        }
        if (lastOld > 0) {
            list.subList(0, lastOld).clear();
            changed = true;
        }
        if (changed) {
            samples.put(key, list);
            if (samples.size() > MAX_KEYS) {
                final Iterator<Map.Entry<String, ArrayList<int[]>>> it = samples.entrySet().iterator();
                while (it.hasNext()) {
                    final ArrayList<int[]> l = it.next().getValue();
                    if (l.isEmpty() || l.get(l.size() - 1)[0] < now - 2 * DAY) {
                        it.remove();
                    }
                }
            }
            scheduleSave();
        }

        // "Today" is the calendar day in the device's time zone, from 00:00 until now.
        if (now >= nextMidnight || now < midnight) {
            final java.util.Calendar calendar = java.util.Calendar.getInstance();
            calendar.set(java.util.Calendar.HOUR_OF_DAY, 0);
            calendar.set(java.util.Calendar.MINUTE, 0);
            calendar.set(java.util.Calendar.SECOND, 0);
            calendar.set(java.util.Calendar.MILLISECOND, 0);
            midnight = (int) (calendar.getTimeInMillis() / 1000);
            calendar.add(java.util.Calendar.DAY_OF_MONTH, 1);
            nextMidnight = (int) (calendar.getTimeInMillis() / 1000);
        }
        final int midnight = this.midnight;

        final int result;
        if (messageDate >= midnight) {
            // Posted today: all views are today's.
            result = views;
        } else {
            int[] before = null, after = null;
            for (int[] s : list) {
                if (s[0] <= midnight) {
                    before = s;
                } else if (after == null) {
                    after = s;
                }
            }
            if (before != null && after != null && after[0] > before[0]) {
                // Views at midnight, estimated between the last sample before it and the first one after.
                final double atMidnight = before[1] + (after[1] - before[1]) * (double) (midnight - before[0]) / (after[0] - before[0]);
                result = views - (int) Math.round(atMidnight);
            } else if (before != null) {
                result = views - before[1];
            } else if (after != null && after[0] <= now - 10 * 60) {
                // Not seen before midnight: gain since the post was first seen today.
                result = views - after[1];
            } else {
                return 0;
            }
        }
        return Math.max(0, result);
    }
}
