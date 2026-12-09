package org.telegram.messenger;

import android.content.SharedPreferences;

/**
 * AlkuGram (iOS AlkuGramEqualizer): a 10-band music equalizer. Settings live in the AlkuGram preferences; every
 * music player gets an {@link org.telegram.ui.Components.AlkuGramAudioProcessors.Equalizer} that follows changes live.
 */
public final class AlkuGramEqualizer {

    public static final float[] FREQUENCIES = {32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    public static final float MIN_GAIN = -12f, MAX_GAIN = 12f;
    public static final String CUSTOM = "custom";

    public static final class Preset {
        public final String id, titleRu, titleEn, titleZh, titleAr;
        public final float[] gains;

        Preset(String id, String titleRu, String titleEn, String titleZh, String titleAr, float... gains) {
            this.id = id;
            this.titleRu = titleRu;
            this.titleEn = titleEn;
            this.titleZh = titleZh;
            this.titleAr = titleAr;
            this.gains = gains;
        }

        public String title() {
            return AlkuGramLang.alkuL(titleRu, titleEn, titleZh, titleAr);
        }
    }

    public static final Preset[] PRESETS = {
        new Preset("flat", "Ровный", "Flat", "平坦", "مستوٍ", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        new Preset("bass", "Бас", "Bass Boost", "低音增强", "تعزيز الباس", 7, 6, 5, 3, 1, 0, 0, 0, 0, 0),
        new Preset("superbass", "Супербас", "Super Bass", "超重低音", "باس فائق", 10, 9, 7, 4, 1, 0, -1, -1, 0, 0),
        new Preset("rock", "Рок", "Rock", "摇滚", "روك", 5, 4, 3, 1, -1, -1, 1, 3, 4, 5),
        new Preset("pop", "Поп", "Pop", "流行", "بوب", -1, 0, 2, 4, 5, 4, 2, 0, -1, -1),
        new Preset("electronic", "Электроника", "Electronic", "电子", "إلكتروني", 6, 5, 2, 0, -2, 1, 1, 2, 5, 6),
        new Preset("hiphop", "Хип-хоп", "Hip-Hop", "嘻哈", "هيب هوب", 6, 5, 2, 3, -1, -1, 1, -1, 2, 3),
        new Preset("vocal", "Вокал", "Vocal", "人声", "صوت", -2, -3, -2, 1, 4, 5, 4, 2, 0, -1),
        new Preset("treble", "Высокие", "Treble Boost", "高音增强", "تعزيز الحدة", 0, 0, 0, 0, 0, 1, 3, 5, 6, 7),
        new Preset("acoustic", "Акустика", "Acoustic", "原声", "صوتي", 4, 4, 3, 1, 2, 2, 3, 3, 3, 2),
        new Preset("loudness", "Громкость", "Loudness", "响度", "جهارة", 6, 4, 0, 0, -2, 0, -1, -4, 5, 1),
    };

    private static final String KEY_ENABLED = "alkugram.equalizer.enabled";
    private static final String KEY_GAINS = "alkugram.equalizer.gains";
    private static final String KEY_PRESET = "alkugram.equalizer.preset";

    private static volatile boolean loaded;
    private static volatile boolean enabled;
    private static volatile float[] gains = new float[FREQUENCIES.length];
    private static volatile String presetId = "flat";
    /** Bumped on every change; processors recompute their filters when it moves. */
    private static volatile int version;

    private AlkuGramEqualizer() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("alkugram", 0);
    }

    private static void load() {
        if (loaded) return;
        synchronized (AlkuGramEqualizer.class) {
            if (loaded) return;
            final SharedPreferences p = prefs();
            enabled = p.getBoolean(KEY_ENABLED, false);
            presetId = p.getString(KEY_PRESET, "flat");
            final float[] g = new float[FREQUENCIES.length];
            final String stored = p.getString(KEY_GAINS, null);
            if (stored != null) {
                final String[] parts = stored.split(",");
                if (parts.length == g.length) {
                    for (int i = 0; i < g.length; i++) {
                        try {
                            g[i] = clamp(Float.parseFloat(parts[i]));
                        } catch (NumberFormatException ignore) {
                        }
                    }
                }
            }
            gains = g;
            loaded = true;
        }
    }

    public static boolean isEnabled() {
        load();
        return enabled;
    }

    public static float[] getGains() {
        load();
        return gains.clone();
    }

    public static String getPresetId() {
        load();
        return presetId;
    }

    public static int getVersion() {
        load();
        return version;
    }

    public static String presetTitle() {
        final String id = getPresetId();
        for (Preset preset : PRESETS) {
            if (preset.id.equals(id)) return preset.title();
        }
        return AlkuGramLang.alkuL("Свой", "Custom", "自定义", "مخصص");
    }

    public static void setEnabled(boolean value) {
        load();
        enabled = value;
        prefs().edit().putBoolean(KEY_ENABLED, value).apply();
        version++;
    }

    public static void applyPreset(Preset preset) {
        load();
        gains = preset.gains.clone();
        presetId = preset.id;
        persist();
    }

    public static void setGain(int band, float gain) {
        load();
        if (band < 0 || band >= FREQUENCIES.length) return;
        final float[] g = gains.clone();
        g[band] = clamp(gain);
        gains = g;
        presetId = CUSTOM;
        persist();
    }

    private static void persist() {
        final StringBuilder b = new StringBuilder();
        for (int i = 0; i < gains.length; i++) {
            if (i > 0) b.append(',');
            b.append(gains[i]);
        }
        prefs().edit().putString(KEY_GAINS, b.toString()).putString(KEY_PRESET, presetId).apply();
        version++;
    }

    private static float clamp(float v) {
        return Math.max(MIN_GAIN, Math.min(MAX_GAIN, v));
    }

    public static String frequencyLabel(int band) {
        final float f = FREQUENCIES[band];
        return f >= 1000 ? (int) (f / 1000) + "k" : String.valueOf((int) f);
    }
}
