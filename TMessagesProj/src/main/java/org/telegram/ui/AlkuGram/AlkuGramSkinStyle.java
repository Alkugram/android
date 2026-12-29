/*
 * AlkuGram for Android — the "style" of a skin: what it changes on every screen, next to the pages that replace two of
 * them. Colors for the light and the dark theme, message bubbles, the chat background, glass, the font and the icons of
 * the tab bar. See docs/loom-skins.md.
 *
 * A skin names a few colors (accent, background, card, bubbles…) and the rest of Telegram's 860 follow: a key that has
 * the theme's accent takes the skin's, a background takes the skin's background or card, a text keeps its place between
 * the text and the background. They are applied where colors are read (Theme.alkuBaseColor), as the iOS design and the
 * black-and-white theme are, so the theme under the skin stays as it was.
 *
 * The bubble corners, the glass and the font are the user's own settings: choosing the skin sets them, leaving it puts
 * back the ones the user hasn't changed since.
 */

package org.telegram.ui.AlkuGram;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.SparseIntArray;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramFonts;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeColors;
import org.telegram.ui.LaunchActivity;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import java.util.Iterator;

public final class AlkuGramSkinStyle {

    /** The colors a palette names; {@link Palette#get(String)} and the editor go by these. */
    public static final String ACCENT = "accent", BACKGROUND = "background", CARD = "card", TEXT = "text",
            SECONDARY = "secondary", SEPARATOR = "separator", ON_ACCENT = "onAccent",
            BUBBLE_IN = "bubbleIn", BUBBLE_IN_TEXT = "bubbleInText", BUBBLE_OUT = "bubbleOut", BUBBLE_OUT_TEXT = "bubbleOutText",
            WALLPAPER = "wallpaper", KEYS = "keys";
    private static final String[] SINGLE = {ACCENT, BACKGROUND, CARD, TEXT, SECONDARY, SEPARATOR, ON_ACCENT, BUBBLE_IN, BUBBLE_IN_TEXT, BUBBLE_OUT_TEXT};
    /** The tabs an icon may be given for: tab-<name>.png. */
    public static final String[] TABS = {"chats", "news", "contacts", "calls", "settings", "profile"};

    static final int MIN_OPACITY = 20, MAX_RADIUS = 17;
    /** A picture is drawn over the screen: anything larger only takes memory. */
    private static final int MAX_WALLPAPER_SIDE = 4096;

    private static final String KEY_WALLPAPER_OFF = "alkugram.skin.wallpaperOff";
    private static final String KEY_BEFORE = "alkugram.skin.before";

    public static final class Palette {
        private final java.util.HashMap<String, Integer> single = new java.util.HashMap<>();
        /** One to four colors. */
        public int[] bubbleOut, wallpaper;
        public String wallpaperFile;
        /** Telegram's own color keys, for what the names above don't reach. */
        final SparseIntArray keys = new SparseIntArray();

        /** The color, or 0 when the skin leaves it to the app. */
        public int get(String name) {
            final Integer color = single.get(name);
            return color == null ? 0 : color;
        }

        public void set(String name, int color) {
            if (color == 0) {
                single.remove(name);
            } else {
                single.put(name, color | 0xff000000);
            }
        }

        boolean isEmpty() {
            return single.isEmpty() && bubbleOut == null && wallpaper == null && wallpaperFile == null && keys.size() == 0;
        }

        boolean hasColors() {
            return !single.isEmpty() || bubbleOut != null || wallpaper != null || keys.size() > 0;
        }

        boolean hasWallpaper() {
            return wallpaper != null || wallpaperFile != null;
        }
    }

    public final Palette light = new Palette(), dark = new Palette();
    /** -1, 0 or null: the skin leaves the setting alone. */
    public int bubbleRadius = -1, glassOpacity;
    public Boolean glassBorder;
    public String font;
    /** Tab icons take the bar's colors; false for pictures with colors of their own. */
    public boolean tintTabs = true;

    // ---- The manifest ----

    static AlkuGramSkinStyle parse(JSONObject json) throws JSONException, AlkuGramSkins.SkinException {
        final AlkuGramSkinStyle style = new AlkuGramSkinStyle();
        if (json == null) {
            return style;
        }
        parsePalette(json.optJSONObject("light"), style.light);
        parsePalette(json.optJSONObject("dark"), style.dark);
        if (json.has("bubbleRadius")) {
            style.bubbleRadius = Math.max(0, Math.min(MAX_RADIUS, json.getInt("bubbleRadius")));
        }
        final JSONObject glass = json.optJSONObject("glass");
        if (glass != null) {
            if (glass.has("opacity")) {
                style.glassOpacity = Math.max(MIN_OPACITY, Math.min(100, glass.getInt("opacity")));
            }
            if (glass.has("border")) {
                style.glassBorder = glass.getBoolean("border");
            }
        }
        final String font = json.optString("font", "");
        if (!font.isEmpty()) {
            if (!knownFont(font)) {
                throw new AlkuGramSkins.SkinException("font: " + font);
            }
            style.font = font;
        }
        style.tintTabs = json.optBoolean("tintTabs", true);
        return style;
    }

    private static void parsePalette(JSONObject json, Palette palette) throws JSONException, AlkuGramSkins.SkinException {
        if (json == null) {
            return;
        }
        for (String name : SINGLE) {
            if (json.has(name)) {
                palette.single.put(name, color(name, json.getString(name), false));
            }
        }
        if (json.has(BUBBLE_OUT)) {
            palette.bubbleOut = colors(BUBBLE_OUT, json.get(BUBBLE_OUT));
        }
        if (json.has(WALLPAPER)) {
            final Object value = json.get(WALLPAPER);
            if (value instanceof String && !((String) value).startsWith("#")) {
                if (!AlkuGramSkins.isPicture((String) value)) {
                    throw new AlkuGramSkins.SkinException("wallpaper: " + value);
                }
                palette.wallpaperFile = (String) value;
            } else {
                palette.wallpaper = colors(WALLPAPER, value);
            }
        }
        final JSONObject keys = json.optJSONObject(KEYS);
        if (keys != null) {
            for (Iterator<String> i = keys.keys(); i.hasNext(); ) {
                final String name = i.next();
                final int key = ThemeColors.stringKeyToInt(name);
                if (key < 0) {
                    throw new AlkuGramSkins.SkinException(AlkuGramLang.alkuL("Неизвестный цвет: ", "Unknown color: ", "未知颜色：", "لون غير معروف: ") + name);
                }
                palette.keys.put(key, color(name, keys.getString(name), true));
            }
        }
    }

    private static int[] colors(String name, Object value) throws JSONException, AlkuGramSkins.SkinException {
        if (value instanceof String) {
            return new int[]{color(name, (String) value, false)};
        }
        if (!(value instanceof JSONArray) || ((JSONArray) value).length() < 1 || ((JSONArray) value).length() > 4) {
            throw new AlkuGramSkins.SkinException(name + ": 1–4 #RRGGBB");
        }
        final JSONArray array = (JSONArray) value;
        final int[] colors = new int[array.length()];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = color(name, array.getString(i), false);
        }
        return colors;
    }

    /** #RRGGBB, and #AARRGGBB where a color may be see-through. */
    private static int color(String name, String hex, boolean alpha) throws AlkuGramSkins.SkinException {
        if (hex != null && hex.matches("#[0-9a-fA-F]{6}")) {
            return 0xff000000 | Integer.parseInt(hex.substring(1), 16);
        }
        if (alpha && hex != null && hex.matches("#[0-9a-fA-F]{8}")) {
            return (int) Long.parseLong(hex.substring(1), 16);
        }
        throw new AlkuGramSkins.SkinException(name + ": " + hex + " (" + (alpha ? "#RRGGBB, #AARRGGBB" : "#RRGGBB") + ")");
    }

    public static String hex(int color) {
        return Color.alpha(color) == 255 ? String.format(java.util.Locale.US, "#%06X", color & 0xffffff) : String.format(java.util.Locale.US, "#%08X", color);
    }

    JSONObject toJson() throws JSONException {
        final JSONObject json = new JSONObject();
        if (!light.isEmpty()) {
            json.put("light", toJson(light));
        }
        if (!dark.isEmpty()) {
            json.put("dark", toJson(dark));
        }
        if (bubbleRadius >= 0) {
            json.put("bubbleRadius", bubbleRadius);
        }
        if (glassOpacity > 0 || glassBorder != null) {
            final JSONObject glass = new JSONObject();
            if (glassOpacity > 0) {
                glass.put("opacity", glassOpacity);
            }
            if (glassBorder != null) {
                glass.put("border", (boolean) glassBorder);
            }
            json.put("glass", glass);
        }
        if (font != null) {
            json.put("font", font);
        }
        if (!tintTabs) {
            json.put("tintTabs", false);
        }
        return json;
    }

    private static JSONObject toJson(Palette palette) throws JSONException {
        final JSONObject json = new JSONObject();
        for (String name : SINGLE) {
            if (palette.get(name) != 0) {
                json.put(name, hex(palette.get(name)));
            }
        }
        if (palette.bubbleOut != null) {
            json.put(BUBBLE_OUT, toJson(palette.bubbleOut));
        }
        if (palette.wallpaperFile != null) {
            json.put(WALLPAPER, palette.wallpaperFile);
        } else if (palette.wallpaper != null) {
            json.put(WALLPAPER, toJson(palette.wallpaper));
        }
        if (palette.keys.size() > 0) {
            final JSONObject keys = new JSONObject();
            for (int i = 0; i < palette.keys.size(); i++) {
                keys.put(ThemeColors.getStringName(palette.keys.keyAt(i)), hex(palette.keys.valueAt(i)));
            }
            json.put(KEYS, keys);
        }
        return json;
    }

    private static JSONArray toJson(int[] colors) {
        final JSONArray array = new JSONArray();
        for (int color : colors) {
            array.put(hex(color));
        }
        return array;
    }

    public boolean isEmpty() {
        return light.isEmpty() && dark.isEmpty() && !hasPresets();
    }

    boolean hasPresets() {
        return bubbleRadius >= 0 || glassOpacity > 0 || glassBorder != null || font != null;
    }

    public Palette palette(boolean dark) {
        return dark ? this.dark : light;
    }

    private static boolean knownFont(String id) {
        for (String[] font : AlkuGramFonts.FONTS) {
            if (font[0].equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Throws when a picture the style names is missing, isn't one or is too large. */
    static void check(AlkuGramSkins.Skin skin) throws AlkuGramSkins.SkinException {
        for (String name : new String[]{skin.style.light.wallpaperFile, skin.style.dark.wallpaperFile}) {
            if (name != null && !fits(AlkuGramSkins.readFile(skin, name))) {
                throw new AlkuGramSkins.SkinException(AlkuGramLang.alkuL("Не подходит картинка ", "Bad picture ", "图片无效 ", "صورة غير صالحة ") + name);
            }
        }
    }

    /** Reads only the header: a small file can claim a huge picture. */
    static boolean fits(byte[] bytes) {
        if (bytes == null) {
            return false;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        return options.outWidth > 0 && options.outHeight > 0 && options.outWidth <= MAX_WALLPAPER_SIDE && options.outHeight <= MAX_WALLPAPER_SIDE;
    }

    // ---- The chosen skin's style ----

    private static volatile boolean loaded;
    private static volatile AlkuGramSkins.Skin active;
    private static volatile Table table;

    /** The chosen skin when it has a style, or null. Theme asks before the app's settings are loaded. */
    private static AlkuGramSkins.Skin active() {
        if (!loaded) {
            synchronized (AlkuGramSkinStyle.class) {
                if (!loaded) {
                    try {
                        AlkuGramConfig.load();
                        final String id = AlkuGramConfig.getPreferences().getString(AlkuGramSkins.KEY_SKIN, null);
                        // the two built-in skins have no style: nothing to read at every start
                        final AlkuGramSkins.Skin skin = id == null || AlkuGramSkins.BUILTIN.equals(id) || AlkuGramSkins.IOS.equals(id) ? null : AlkuGramSkins.find(id);
                        active = skin == null || skin.style.isEmpty() ? null : skin;
                    } catch (Throwable e) {
                        FileLog.e(e);
                        return null;
                    }
                    loaded = true;
                }
            }
        }
        return active;
    }

    /** The colors of one theme under one skin, by key. */
    public static final class Table {
        private final Palette palette;
        private final Object source;
        private final Theme.ThemeInfo theme;
        private final boolean[] set;
        private final int[] colors;

        private Table(Palette palette, Object source, Theme.ThemeInfo theme) {
            this.palette = palette;
            this.source = source;
            this.theme = theme;
            set = new boolean[Theme.colorsCount];
            colors = new int[Theme.colorsCount];
        }

        public boolean has(int key) {
            return key >= 0 && key < set.length && set[key];
        }

        public int get(int key) {
            return colors[key];
        }

        private void put(int key, int color) {
            if (key >= 0 && key < set.length) {
                set[key] = true;
                colors[key] = color;
            }
        }
    }

    /** What the skin changes in the theme on the screen, or null. Any thread. */
    public static Table table() {
        final AlkuGramSkins.Skin skin = active();
        if (skin == null) {
            return null;
        }
        final Theme.ThemeInfo theme = Theme.getActiveTheme();
        final Object source = Theme.alkuColorTable();
        if (theme == null || source == null) {
            return null; // Theme is still being set up
        }
        final Palette palette = skin.style.palette(theme.isDark());
        if (!palette.hasColors()) {
            return null;
        }
        Table table = AlkuGramSkinStyle.table;
        if (table == null || table.palette != palette || table.source != source || table.theme != theme) {
            table = new Table(palette, source, theme);
            fill(table, theme.isDark());
            AlkuGramSkinStyle.table = table;
        }
        return table;
    }

    /** The background of chats, or null for the theme's own. Any thread. */
    public static Drawable wallpaper() {
        final AlkuGramSkins.Skin skin = active();
        final Theme.ThemeInfo theme = Theme.getActiveTheme();
        if (skin == null || theme == null || !skin.style.palette(theme.isDark()).hasWallpaper()
                || AlkuGramConfig.getPreferences().getBoolean(KEY_WALLPAPER_OFF, false)) {
            return null;
        }
        final Palette palette = skin.style.palette(theme.isDark());
        if (palette.wallpaperFile != null) {
            try {
                final byte[] bytes = AlkuGramSkins.readFile(skin, palette.wallpaperFile);
                final Bitmap bitmap = fits(bytes) ? BitmapFactory.decodeByteArray(bytes, 0, bytes.length) : null;
                return bitmap == null ? null : new BitmapDrawable(ApplicationLoader.applicationContext.getResources(), bitmap);
            } catch (Throwable e) {
                FileLog.e(e);
                return null;
            }
        }
        final int[] c = palette.wallpaper;
        return c.length == 1 ? new ColorDrawable(c[0])
                : new MotionBackgroundDrawable(c[0], c[1], c.length > 2 ? c[2] : 0, c.length > 3 ? c[3] : 0, false);
    }

    /** The user picked a chat background: it wins over the skin's until the skin is chosen again. */
    public static void onWallpaperPicked() {
        if (active() != null) {
            AlkuGramConfig.getPreferences().edit().putBoolean(KEY_WALLPAPER_OFF, true).apply();
        }
    }

    /** The skin's picture for a tab, or null. */
    public static Bitmap tabIcon(String tab) {
        final AlkuGramSkins.Skin skin = AlkuGramSkins.current();
        final byte[] bytes = skin.isImported() ? AlkuGramSkins.readFile(skin, "tab-" + tab + ".png") : null;
        if (bytes == null) {
            return null;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        return options.outWidth > 512 || options.outHeight > 512 ? null : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    }

    private static boolean hasTabIcons(AlkuGramSkins.Skin skin) {
        if (skin != null && skin.isImported()) {
            for (String tab : TABS) {
                if (AlkuGramSkins.readFile(skin, "tab-" + tab + ".png") != null) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- Choosing a skin ----

    private static boolean iconsShown;

    /** Puts the skin's style on the screen; {@code from} is where the new colors grow from. Main thread. */
    static void apply(AlkuGramSkins.Skin skin, View from) {
        final boolean hadColors = active() != null && !(active.style.light.isEmpty() && active.style.dark.isEmpty());
        final boolean hadIcons = iconsShown || hasTabIcons(skin);
        active = skin == null || skin.style.isEmpty() ? null : skin;
        loaded = true;
        table = null;
        AlkuGramConfig.getPreferences().edit().remove(KEY_WALLPAPER_OFF).apply();
        restorePresets();
        if (active != null) {
            setPresets(active.style);
        }
        iconsShown = hasTabIcons(skin);
        if (hadIcons && LaunchActivity.instance != null) {
            LaunchActivity.instance.rebuildAllFragments(false);
        }
        if (hadColors || active != null && !(active.style.light.isEmpty() && active.style.dark.isEmpty())) {
            Theme.switchThemeWithReveal(Theme.getActiveTheme(), Theme.isCurrentThemeNight(), -1, from);
        }
    }

    /** The editor changed only the settings the skin sets: the colors on the screen stay. Main thread. */
    static void updatePresets(AlkuGramSkins.Skin skin) {
        active = skin == null || skin.style.isEmpty() ? null : skin;
        loaded = true;
        table = null;
        restorePresets();
        if (active != null) {
            setPresets(active.style);
        }
    }

    /** The settings a skin sets, with what they were: {"radius": [before, set], …}. */
    private static void setPresets(AlkuGramSkinStyle style) {
        if (!style.hasPresets()) {
            return;
        }
        final JSONObject before = new JSONObject();
        try {
            if (style.bubbleRadius >= 0) {
                before.put("radius", new JSONArray().put(SharedConfig.bubbleRadius).put(style.bubbleRadius));
                setBubbleRadius(style.bubbleRadius);
            }
            if (style.glassOpacity > 0) {
                before.put("opacity", new JSONArray().put(AlkuGramConfig.glassOpacity).put(style.glassOpacity));
                AlkuGramConfig.setInt(AlkuGramConfig.KEY_GLASS_OPACITY, style.glassOpacity);
            }
            if (style.glassBorder != null) {
                before.put("border", new JSONArray().put(AlkuGramConfig.glassBorder).put((boolean) style.glassBorder));
                AlkuGramConfig.setBoolean(AlkuGramConfig.KEY_GLASS_BORDER, style.glassBorder);
            }
            // a font that isn't on the phone yet is offered by the skin section, which downloads it first
            if (style.font != null && AlkuGramFonts.isDownloaded(style.font)) {
                before.put("font", new JSONArray().put(AlkuGramFonts.current()).put(style.font));
                AlkuGramFonts.setCurrent(style.font);
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
        AlkuGramConfig.getPreferences().edit().putString(KEY_BEFORE, before.toString()).apply();
    }

    private static void restorePresets() {
        final SharedPreferences preferences = AlkuGramConfig.getPreferences();
        final String saved = preferences.getString(KEY_BEFORE, null);
        if (saved == null) {
            return;
        }
        preferences.edit().remove(KEY_BEFORE).apply();
        try {
            final JSONObject before = new JSONObject(saved);
            JSONArray value = before.optJSONArray("radius");
            if (value != null && SharedConfig.bubbleRadius == value.getInt(1)) {
                setBubbleRadius(value.getInt(0));
            }
            value = before.optJSONArray("opacity");
            if (value != null && AlkuGramConfig.glassOpacity == value.getInt(1)) {
                AlkuGramConfig.setInt(AlkuGramConfig.KEY_GLASS_OPACITY, value.getInt(0));
            }
            value = before.optJSONArray("border");
            if (value != null && AlkuGramConfig.glassBorder == value.getBoolean(1)) {
                AlkuGramConfig.setBoolean(AlkuGramConfig.KEY_GLASS_BORDER, value.getBoolean(0));
            }
            value = before.optJSONArray("font");
            if (value != null && AlkuGramFonts.current().equals(value.getString(1))) {
                AlkuGramFonts.setCurrent(value.getString(0));
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
    }

    private static void setBubbleRadius(int radius) {
        SharedConfig.bubbleRadius = radius;
        MessagesController.getGlobalMainSettings().edit().putInt("bubbleRadius", radius).apply();
    }

    /** The chosen font applies with the next start. */
    public static boolean fontNeedsRestart() {
        return !TextUtils.equals(AlkuGramFonts.current(), AlkuGramFonts.startedWith());
    }

    // ---- The rest of the colors ----

    private static final int[] ACCENT_KEYS = {
            Theme.key_windowBackgroundWhiteBlueText, Theme.key_windowBackgroundWhiteBlueText4, Theme.key_windowBackgroundWhiteLinkText,
            Theme.key_featuredStickers_addButton, Theme.key_chats_actionBackground, Theme.key_radioBackgroundChecked,
            Theme.key_checkboxSquareBackground, Theme.key_chats_unreadCounter, Theme.key_chats_sentCheck, Theme.key_chats_sentReadCheck,
            Theme.key_chat_messagePanelSend, Theme.key_glass_tabSelected, Theme.key_glass_tabSelectedText,
            Theme.key_dialogTextBlue, Theme.key_dialogTextLink, Theme.key_dialogButton};
    private static final int[] ON_ACCENT_KEYS = {
            Theme.key_featuredStickers_buttonText, Theme.key_chats_actionIcon, Theme.key_chats_unreadCounterText, Theme.key_checkboxSquareCheck};
    /** Colors that mean something by themselves or lie over pictures and calls, not over the app's background. */
    private static final String[] KEEP = {"avatar_", "chat_service", "chat_wallpaper", "wallpaperFileOffset", "statisticChart",
            "voipgroup_", "premium", "color_", "topics_", "stories_", "chat_sticker", "chat_media", "code_"};

    private static void fill(Table table, boolean dark) {
        final Palette p = table.palette;
        final int accent = p.get(ACCENT);
        int background = p.get(BACKGROUND), card = p.get(CARD), text = p.get(TEXT);
        final boolean neutrals = background != 0 || card != 0 || text != 0;
        final int baseAccent = Theme.alkuThemeColor(Theme.key_windowBackgroundWhiteBlueText, null);
        final int baseCard = Theme.alkuThemeColor(Theme.key_windowBackgroundWhite, null);
        final int baseBackground = Theme.alkuThemeColor(Theme.key_windowBackgroundGray, null);
        final int baseText = Theme.alkuThemeColor(Theme.key_windowBackgroundWhiteBlackText, null);
        if (card == 0) {
            card = background == 0 ? baseCard : dark ? ColorUtils.blendARGB(background, Color.WHITE, 0.09f) : ColorUtils.blendARGB(background, Color.WHITE, 0.75f);
        }
        if (background == 0) {
            background = p.get(CARD) == 0 ? baseBackground : ColorUtils.blendARGB(card, Color.BLACK, dark ? 0.35f : 0.06f);
        }
        if (text == 0) {
            text = contrast(baseText, card) >= 7 ? baseText : on(card);
        }
        final int secondary = p.get(SECONDARY) != 0 ? p.get(SECONDARY) : ColorUtils.blendARGB(text, card, 0.45f);
        final int separator = p.get(SEPARATOR) != 0 ? p.get(SEPARATOR) : ColorUtils.blendARGB(card, text, 0.13f);

        for (int key = 0; key < Theme.colorsCount; key++) {
            final String name = ThemeColors.getStringName(key);
            if (name == null || keeps(name) || isBubble(name)) {
                continue;
            }
            final int color = Theme.alkuThemeColor(key, null);
            if (accent != 0 && isAccent(color, baseAccent)) {
                table.put(key, (color & 0xffffff) == (baseAccent & 0xffffff) ? withAlpha(accent, color) : Theme.changeColorAccent(baseAccent, accent, color, dark));
            } else if (neutrals) {
                neutral(table, key, name, color, baseCard, baseBackground, baseText, background, card, text, secondary, separator);
            }
        }
        if (neutrals) {
            table.put(Theme.key_windowBackgroundWhite, card);
            table.put(Theme.key_windowBackgroundGray, background);
            table.put(Theme.key_actionBarDefault, background);
            table.put(Theme.key_actionBarDefaultArchived, background);
            table.put(Theme.key_windowBackgroundWhiteBlackText, text);
        }
        if (accent != 0) {
            for (int key : ACCENT_KEYS) {
                table.put(key, accent);
            }
            final int onAccent = p.get(ON_ACCENT) != 0 ? p.get(ON_ACCENT) : on(accent);
            for (int key : ON_ACCENT_KEYS) {
                table.put(key, onAccent);
            }
        }

        final int bubbleIn = p.get(BUBBLE_IN) != 0 ? p.get(BUBBLE_IN) : p.get(CARD);
        if (bubbleIn != 0 || p.get(BUBBLE_IN_TEXT) != 0) {
            final int bubble = bubbleIn != 0 ? bubbleIn : Theme.alkuThemeColor(Theme.key_chat_inBubble, null);
            bubble(table, false, new int[]{bubble}, p.get(BUBBLE_IN_TEXT), accent != 0 ? accent : baseAccent);
        } else if (accent != 0) {
            for (int key = 0; key < Theme.colorsCount; key++) {
                final String name = ThemeColors.getStringName(key);
                if (name != null && isBubble(name) && !isOut(name) && !keepsMeaning(name)) {
                    final int color = Theme.alkuThemeColor(key, null);
                    if (isAccent(color, baseAccent)) {
                        table.put(key, Theme.changeColorAccent(baseAccent, accent, color, dark));
                    }
                }
            }
        }
        if (p.bubbleOut != null || accent != 0 || p.get(BUBBLE_OUT_TEXT) != 0) {
            // pale or bright, as the theme's own outgoing messages are
            final int baseOut = Theme.alkuThemeColor(Theme.key_chat_outBubble, null);
            final int[] bubble = p.bubbleOut != null ? p.bubbleOut
                    : new int[]{accent == 0 ? baseOut : luma(baseOut) > 0.8f ? ColorUtils.blendARGB(Color.WHITE, accent, 0.2f) : dark ? ColorUtils.blendARGB(accent, Color.BLACK, 0.3f) : accent};
            bubble(table, true, bubble, p.get(BUBBLE_OUT_TEXT), accent != 0 ? accent : baseAccent);
        }
        if (p.wallpaper != null) {
            table.put(Theme.key_chat_wallpaper, p.wallpaper[0]);
        }
        for (int i = 0; i < p.keys.size(); i++) {
            table.put(p.keys.keyAt(i), p.keys.valueAt(i));
        }
    }

    private static void neutral(Table table, int key, String name, int color, int baseCard, int baseBackground, int baseText,
                                int background, int card, int text, int secondary, int separator) {
        final int alpha = Color.alpha(color);
        if (alpha == 0 || name.contains("Shadow")) {
            return;
        }
        if (name.contains("divider") || name.contains("Divider")) {
            table.put(key, alpha > 0x40 ? separator : withAlpha(text, color));
            return;
        }
        if (name.startsWith("actionBarDefault") && !name.contains("Submenu")) {
            // the light theme's bar is a blue one with white titles: a bar of the skin's background needs its text
            if (name.contains("Subtitle") || name.contains("Placeholder")) {
                table.put(key, secondary);
            } else if (name.contains("Selector")) {
                table.put(key, ColorUtils.setAlphaComponent(text, 0x1a));
            } else {
                table.put(key, name.contains("Icon") || name.contains("Title") || name.contains("Search") ? text : background);
            }
            return;
        }
        if (name.equals("listSelectorSDK21") || name.equals("listSelector")) {
            table.put(key, alpha == 255 ? ColorUtils.blendARGB(card, text, 0.1f) : withAlpha(text, color));
            return;
        }
        if (name.contains("ackground") && !name.contains("Text") && !name.contains("Icon") || name.contains("Panel") && name.endsWith("Panel") || name.equals("graySection")) {
            final int toCard = distance(color, baseCard), toBackground = distance(color, baseBackground);
            if (Math.min(toCard, toBackground) <= 24) {
                final boolean isCard = toCard <= toBackground;
                table.put(key, withAlpha(shifted(isCard ? card : background, color, isCard ? baseCard : baseBackground), color));
            }
            return;
        }
        if (name.contains("Text") || name.contains("text") || name.contains("Icon") || name.contains("icon") || name.contains("Title")
                || name.contains("title") || name.contains("name") || name.contains("Name") || name.contains("Hint") || name.contains("Item")
                || name.contains("Header") || name.contains("chats_message") || name.contains("chats_date") || name.contains("glass_tabUnselected")) {
            if (saturation(color) > 0.3f) {
                return;
            }
            final float light = luma(color), toText = Math.abs(light - luma(baseText)), toCard = Math.abs(light - luma(baseCard));
            if (toCard < 0.12f) {
                return; // a text on something coloured
            }
            // a hint stays fainter than a subtitle
            final float share = toText / (toText + toCard);
            table.put(key, withAlpha(share < 0.18f ? text : share < 0.62f ? secondary : ColorUtils.blendARGB(text, card, share), color));
        }
    }

    /** Everything drawn in a bubble of these colors. */
    private static void bubble(Table table, boolean out, int[] bubble, int textColor, int accent) {
        // a gradient's text must read on each of its colors
        int middle = bubble[0];
        for (int i = 1; i < bubble.length; i++) {
            middle = ColorUtils.blendARGB(middle, bubble[i], 1f / (i + 1));
        }
        final int text = textColor != 0 ? textColor : on(middle);
        final int faint = ColorUtils.blendARGB(text, middle, 0.38f);
        final int strong = contrast(accent, middle) >= 2.6 ? accent : text;
        final int fill = ColorUtils.blendARGB(middle, strong, 0.14f);
        final String prefix = out ? "chat_out" : "chat_in", message = out ? "Out" : "In", compact = out ? "chat_compact_out" : "chat_compact_in";
        for (int key = 0; key < Theme.colorsCount; key++) {
            final String name = ThemeColors.getStringName(key);
            if (name == null || !isBubble(name) || isOut(name) != out || keepsMeaning(name)) {
                continue;
            }
            if (name.equals("chat_messageText" + message)) {
                table.put(key, text);
                continue;
            }
            if (name.equals("chat_messageLink" + message)) {
                table.put(key, strong);
                continue;
            }
            final String part;
            if (name.startsWith(prefix)) {
                part = name.substring(prefix.length());
            } else if (name.startsWith(compact)) {
                part = name.substring(compact.length());
                if (part.equals("Background")) {
                    table.put(key, middle);
                    continue;
                }
            } else {
                continue;
            }
            if (part.startsWith("Bubble")) {
                switch (part) {
                    case "Bubble": table.put(key, bubble[0]); break;
                    case "BubbleSelected": table.put(key, ColorUtils.blendARGB(bubble[0], strong, 0.12f)); break;
                    case "BubbleGradient": table.put(key, bubble.length > 1 ? bubble[1] : 0); break;
                    case "BubbleGradient2": table.put(key, bubble.length > 2 ? bubble[2] : 0); break;
                    case "BubbleGradient3": table.put(key, bubble.length > 3 ? bubble[3] : 0); break;
                    case "BubbleGradientAnimated": table.put(key, 0); break;
                    case "BubbleLocationPlaceholder": table.put(key, fill); break;
                }
            } else if (part.startsWith("ReactionButton")) {
                table.put(key, part.endsWith("TextSelected") ? on(strong) : strong);
            } else if (part.contains("Highlight") || part.contains("SelectBackground")) {
                table.put(key, ColorUtils.setAlphaComponent(strong, 0x40));
            } else if (part.contains("ReplyBackground")) {
                table.put(key, ColorUtils.setAlphaComponent(strong, 0x1a));
            } else if (part.contains("Background") || part.contains("Divider") || part.contains("Table") || part.contains("Scrollbar") || part.contains("DetailsLine")) {
                table.put(key, fill);
            } else if (part.equals("ContactIcon") || part.equals("LocationIcon") || part.startsWith("MediaIcon") || part.equals("AccentIcon")
                    || part.equals("AudioProgress") || part.equals("AudioSelectedProgress") || part.startsWith("FileProgress")) {
                table.put(key, contrast(strong, middle) >= 1.6 ? middle : on(strong)); // a glyph cut out of a circle
            } else if (part.endsWith("Seekbar") || part.endsWith("SeekbarSelected")) {
                table.put(key, ColorUtils.blendARGB(middle, strong, 0.4f));
            } else if (part.startsWith("Time") || part.startsWith("Views") || part.startsWith("SentClock") || part.startsWith("Menu") || part.contains("InfoText")
                    || part.contains("InfoSelectedText") || part.contains("Duration") || part.contains("Phone") || part.contains("Perfomer") || part.startsWith("Admin")) {
                table.put(key, faint);
            } else if (part.startsWith("ReplyMe") || part.equals("AudioTitleText")) {
                table.put(key, text);
            } else {
                table.put(key, strong);
            }
        }
    }

    private static boolean isBubble(String name) {
        return name.startsWith("chat_in") && name.length() > 7 && Character.isUpperCase(name.charAt(7)) || name.startsWith("chat_out")
                || name.startsWith("chat_messageText") || name.startsWith("chat_messageLink") || name.startsWith("chat_msgIv")
                || name.startsWith("chat_compact_in") || name.startsWith("chat_compact_out");
    }

    private static boolean isOut(String name) {
        return name.startsWith("chat_out") || name.startsWith("chat_compact_out") || name.startsWith("chat_message") && name.endsWith("Out")
                || name.startsWith("chat_msgIv") && name.contains("Out");
    }

    private static boolean keeps(String name) {
        for (String prefix : KEEP) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return keepsMeaning(name);
    }

    /** Red for deleting and errors, green for a right answer. */
    private static boolean keepsMeaning(String name) {
        final String lower = name.toLowerCase(java.util.Locale.US);
        return name.contains("Red") || name.contains("red_") || name.contains("Green") || lower.contains("destructive") || lower.contains("danger") || lower.contains("success")
                || lower.contains("delete") || lower.contains("error") || name.contains("PollCorrect") || name.contains("PollWrong") || name.contains("Psa");
    }

    /** Whether a color is the theme's accent or a shade of it. */
    private static boolean isAccent(int color, int accent) {
        if (Color.alpha(color) == 0) {
            return false;
        }
        if ((color & 0xffffff) == (accent & 0xffffff)) {
            return true;
        }
        final float[] a = new float[3], c = new float[3];
        Color.colorToHSV(accent, a);
        Color.colorToHSV(color, c);
        if (a[1] < 0.2f || c[1] < 0.35f || c[2] < 0.35f) {
            return false;
        }
        final float hue = Math.abs(a[0] - c[0]);
        return Math.min(hue, 360 - hue) <= 22;
    }

    private static int withAlpha(int color, int of) {
        return (color & 0xffffff) | (of & 0xff000000);
    }

    private static float luma(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
    }

    private static float saturation(int color) {
        final float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return hsv[1];
    }

    private static int distance(int a, int b) {
        return Math.max(Math.abs(Color.red(a) - Color.red(b)), Math.max(Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b))));
    }

    /** {@code color} moved by as much as {@code like} differs from {@code base}. */
    private static int shifted(int color, int like, int base) {
        return Color.rgb(clamp(Color.red(color) + Color.red(like) - Color.red(base)), clamp(Color.green(color) + Color.green(like) - Color.green(base)),
                clamp(Color.blue(color) + Color.blue(like) - Color.blue(base)));
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static double contrast(int a, int b) {
        return ColorUtils.calculateContrast(a | 0xff000000, b | 0xff000000);
    }

    /** Black or white, whichever reads on the color; white while it still does, as on the app's own buttons. */
    static int on(int color) {
        return AndroidUtilities.computePerceivedBrightness(color) > 0.72f ? Color.BLACK : Color.WHITE;
    }
}
