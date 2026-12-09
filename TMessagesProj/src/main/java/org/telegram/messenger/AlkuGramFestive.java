/*
 * AlkuGram for Android: "NewYear Interface" (iOS AlkuGramFestive). Falling snow over the app and festive decorations
 * (snow caps, garlands, icicles, frost rims, sparkles) on the tab bar, the glass buttons and fields and the profile.
 * A port of the "NewYear Interface" exteraGram plugin by @coshize; the presets are the plugin's.
 *
 * The drawing is native; the plugin (alkugram_ui.set_festive) only turns it on and passes its settings. Nothing is
 * persisted, so a plugin that is removed, disabled or fails to load leaves the interface plain. Main thread only.
 */

package org.telegram.messenger;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

import org.json.JSONObject;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.WeakHashMap;

public final class AlkuGramFestive {

    public static final int ROLE_NONE = 0;
    /** A glass button or field (back, search, menu, the message field, folders). */
    public static final int ROLE_PILL = 1;
    /** The tab bar. */
    public static final int ROLE_NAVBAR = 2;
    /** The big action buttons in a profile. */
    public static final int ROLE_PROFILE_BUTTON = 3;
    /** The avatar in a profile (a ring around it). */
    public static final int ROLE_AVATAR = 4;

    public static final class Settings {
        /** Master switch (the plugin being installed and enabled). */
        public boolean enabled;

        public boolean snowEnabled = true;
        /** 0 everywhere, 1 only in chats, 2 chat list and chats. */
        public int snowArea;

        public boolean navbarEnabled = true;
        public boolean glassPillsEnabled = true;
        public boolean profileEnabled = true;
        /** 0 snow cap + garland, 1 frosty (ice and icicles), 2 warm garland, 3 northern lights and sparkles. */
        public int decorStyle;
        /** 0 assorted, 1 warm gold, 2 ice neon. */
        public int garlandPalette;
        /** Sparkles on the buttons. */
        public boolean activeGlow = true;

        public int density = 1;
        public int speed = 1;
        public int wind = 1;
        /** 0 bokeh, 1 snowflakes, 2 mixed. */
        public int snowStyle = 2;
        public int snowSize;
        public int snowOpacity = 4;
        /** 0 auto (by theme), 1 white, 2 ice blue, 3 warm. */
        public int snowColor;

        public boolean showsSnow() {
            return enabled && snowEnabled;
        }

        private String key() {
            return enabled + "," + snowEnabled + "," + snowArea + "," + navbarEnabled + "," + glassPillsEnabled + "," + profileEnabled + ","
                + decorStyle + "," + garlandPalette + "," + activeGlow + "," + density + "," + speed + "," + wind + ","
                + snowStyle + "," + snowSize + "," + snowOpacity + "," + snowColor;
        }
    }

    public static final int[] DENSITY_COUNTS = {26, 50, 82};
    public static final float[] SPEED_MULTIPLIERS = {0.6f, 1.0f, 1.55f};
    public static final float[] WIND_STRENGTHS = {0f, 18f, 48f};
    public static final float[] SIZE_MULTIPLIERS = {0.45f, 0.70f, 1.0f, 1.35f, 1.75f};
    public static final float[] OPACITY_MULTIPLIERS = {0.25f, 0.50f, 0.75f, 1.0f, 1.35f};

    public static final int COLOR_DARK_AUTO = 0xFFF0F7FF;
    public static final int COLOR_LIGHT_AUTO = 0xFF76A5D6;
    /** 0 is auto. */
    public static final int[] COLOR_PRESETS = {0, 0xFFFFFFFF, 0xFFBCE2FF, 0xFFFFF1CC};

    public static final int[][] GARLAND_PALETTES = {
        {0xFFFFD058, 0xFFFF5662, 0xFF52E898, 0xFF6ECCFF},
        {0xFFFFD666, 0xFFFFECA8, 0xFFFFB84E},
        {0xFF80D6FF, 0xFFEBF8FF, 0xFF62EEE0}
    };

    public static int clampIndex(int length, int index) {
        return Math.max(0, Math.min(length - 1, index));
    }

    private static Settings settings = new Settings();
    private static boolean isDark;
    private static boolean themeObserved;

    /** Views that drew a decoration or the snow; redrawn when the settings or the theme change. */
    private static final WeakHashMap<View, Boolean> hosts = new WeakHashMap<>();
    private static final ArrayList<Runnable> listeners = new ArrayList<>();

    public static Settings settings() {
        return settings;
    }

    public static boolean isEnabled() {
        return settings.enabled;
    }

    public static boolean isDarkTheme() {
        return isDark;
    }

    /** Whether this role is turned on in the current settings. */
    public static boolean isActive(int role) {
        final Settings s = settings;
        if (!s.enabled) {
            return false;
        }
        switch (role) {
            case ROLE_PILL:
                return s.glassPillsEnabled;
            case ROLE_NAVBAR:
                return s.navbarEnabled;
            case ROLE_PROFILE_BUTTON:
            case ROLE_AVATAR:
                return s.profileEnabled;
            default:
                return false;
        }
    }

    public static void registerHost(View view) {
        if (view != null) {
            hosts.put(view, Boolean.TRUE);
        }
    }

    public static void addListener(Runnable listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /** {@code alkugram_ui.set_festive / clear_festive}: missing or malformed keys keep their defaults. */
    public static void apply(boolean enabled, JSONObject values) {
        final Settings s = new Settings();
        s.enabled = enabled;
        if (values != null) {
            s.snowEnabled = bool(values, "snow_enabled", s.snowEnabled);
            s.snowArea = integer(values, "snow_area", s.snowArea);
            s.navbarEnabled = bool(values, "navbar_enabled", s.navbarEnabled);
            s.glassPillsEnabled = bool(values, "glass_pills_enabled", s.glassPillsEnabled);
            s.profileEnabled = bool(values, "profile_enabled", s.profileEnabled);
            s.decorStyle = integer(values, "decor_style", s.decorStyle);
            s.garlandPalette = integer(values, "garland_palette", s.garlandPalette);
            s.activeGlow = bool(values, "active_glow", s.activeGlow);
            s.density = integer(values, "density", s.density);
            s.speed = integer(values, "speed", s.speed);
            s.wind = integer(values, "wind", s.wind);
            s.snowStyle = integer(values, "snow_style", s.snowStyle);
            s.snowSize = integer(values, "snow_size", s.snowSize);
            s.snowOpacity = integer(values, "snow_opacity", s.snowOpacity);
            s.snowColor = integer(values, "snow_color", s.snowColor);
        }
        AndroidUtilities.runOnUIThread(() -> {
            observeTheme();
            final boolean changed = !s.key().equals(settings.key());
            settings = s;
            if (changed) {
                notifyChanged();
            }
        });
    }

    private static boolean bool(JSONObject values, String key, boolean fallback) {
        final Object v = values.opt(key);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue() != 0;
        }
        return fallback;
    }

    private static int integer(JSONObject values, String key, int fallback) {
        final Object v = values.opt(key);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof Boolean) {
            return (Boolean) v ? 1 : 0;
        }
        return fallback;
    }

    private static void observeTheme() {
        isDark = Theme.isCurrentThemeDark();
        if (themeObserved) {
            return;
        }
        themeObserved = true;
        NotificationCenter.getGlobalInstance().addObserver((id, account, args) -> {
            final boolean dark = Theme.isCurrentThemeDark();
            if (dark != isDark) {
                isDark = dark;
                if (settings.enabled) {
                    notifyChanged();
                }
            }
        }, NotificationCenter.didSetNewTheme);
    }

    private static void notifyChanged() {
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
        final ArrayList<View> views = new ArrayList<>(hosts.keySet());
        if (!settings.enabled) {
            hosts.clear();
        }
        for (View view : views) {
            if (view != null) {
                view.invalidate();
            }
        }
    }

    // region Power (iOS AlkuGramFestivePower)

    /** The normal look. */
    public static final int POWER_FULL = 0;
    /** Battery saver, Telegram's power saving or a low-end device: about 20 fps and half the particles. */
    public static final int POWER_REDUCED = 1;
    /** The phone is hot (thermal status severe or worse): no frames, what is on screen stays still. */
    public static final int POWER_PAUSED = 2;

    private static final long POWER_CHECK_MS = 2000;
    private static int powerLevel = POWER_FULL;
    private static long powerCheckedAt;
    private static boolean powerPollScheduled;
    private static final Runnable powerPoll = () -> {
        powerPollScheduled = false;
        powerLevel();
    };

    /** How much animation the festive effects may spend now; cheap to call every frame. Main thread. */
    public static int powerLevel() {
        final long now = SystemClock.elapsedRealtime();
        if (powerCheckedAt != 0 && now - powerCheckedAt < POWER_CHECK_MS) {
            return powerLevel;
        }
        powerCheckedAt = now;
        final int level = computePowerLevel();
        if (level != powerLevel) {
            powerLevel = level;
            if (settings.enabled) {
                // A paused snow or sparkle loop does not ask again by itself: wake it with the new level (not mid-draw).
                AndroidUtilities.runOnUIThread(AlkuGramFestive::notifyChanged);
            }
        }
        // While paused nothing draws, so keep asking until the phone has cooled down.
        if (powerLevel == POWER_PAUSED && settings.enabled && !powerPollScheduled) {
            powerPollScheduled = true;
            AndroidUtilities.runOnUIThread(powerPoll, POWER_CHECK_MS + 100);
        }
        return powerLevel;
    }

    private static int computePowerLevel() {
        int level = POWER_FULL;
        try {
            final Context context = ApplicationLoader.applicationContext;
            final PowerManager pm = context == null ? null : (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                if (Build.VERSION.SDK_INT >= 29) {
                    final int thermal = pm.getCurrentThermalStatus();
                    if (thermal >= PowerManager.THERMAL_STATUS_SEVERE) {
                        return POWER_PAUSED;
                    }
                    if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) {
                        level = POWER_REDUCED;
                    }
                }
                if (pm.isPowerSaveMode()) {
                    level = POWER_REDUCED;
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        // Telegram's own power saving (battery level) or particles turned off, and low-end devices.
        if (LiteMode.isPowerSaverApplied() || !LiteMode.isEnabled(LiteMode.FLAG_PARTICLES) || SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW) {
            level = Math.max(level, POWER_REDUCED);
        }
        return level;
    }

    /** The share of particles kept at this level. */
    public static float particleFactor(int level) {
        return level == POWER_FULL ? 1f : 0.5f;
    }

    // endregion

    private AlkuGramFestive() {
    }
}
