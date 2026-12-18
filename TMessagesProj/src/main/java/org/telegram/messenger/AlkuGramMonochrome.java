/*
 * AlkuGram (iOS 311): the black-and-white theme of Telegram for macOS, switched on with the Monochrome card in
 * Appearance over whatever theme is chosen: the light half while that theme is light, the dark half while it is dark,
 * so the day/night switch and auto-night keep working.
 *
 * iOS rebuilds its theme with the macOS palette's accent, outgoing bubble and chat background and then turns every other
 * color gray (luma 0.299 / 0.587 / 0.114), keeping only the destructive reds. Android has no theme object to rebuild, so
 * the same palette is applied where colors are read: Theme.getColor asks color() for every key while this is on.
 */

package org.telegram.messenger;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeColors;

public class AlkuGramMonochrome {

    // The macOS palettes (monochromePalette / monochromeDarkPalette in ColorPalette.swift), as on iOS.
    private static final int ACCENT_LIGHT = 0xFF424242;
    private static final int ACCENT_DARK = 0xFFE6E6E6;
    /** Fills that carry white glyphs (buttons, counters, the floating button): iOS's light accent would hide them. */
    private static final int ACCENT_FILL_DARK = 0xFF666666;
    private static final int OUT_BUBBLE_LIGHT = 0xFFDFDFDF;
    private static final int OUT_BUBBLE_DARK = 0xFF494949;
    private static final int CHAT_BACKGROUND_LIGHT = 0xFFF5F5F5;
    private static final int CHAT_BACKGROUND_DARK = 0xFF161616;

    private static final byte KIND_GRAY = 0;
    private static final byte KIND_KEEP = 1;
    private static final byte KIND_FILL = 2;
    private static final byte KIND_LUMA = 3;
    private static final byte KIND_OUT_BUBBLE = 4;
    private static final byte KIND_OUT_BUBBLE_SELECTED = 5;
    private static final byte KIND_WALLPAPER = 6;
    private static final byte KIND_WALLPAPER_GRADIENT = 7;
    private static final byte KIND_AS_INCOMING = 8;

    private static volatile byte[] kinds;
    /** For KIND_AS_INCOMING: the incoming key whose color an outgoing key takes. */
    private static volatile int[] incomingKeys;
    private static volatile boolean configLoaded;

    public static boolean isEnabled() {
        if (!configLoaded) {
            // Theme reads colors and loads the wallpaper before LaunchActivity loads the settings.
            try {
                AlkuGramConfig.load();
                configLoaded = true;
            } catch (Throwable ignore) {
                return false;
            }
        }
        return AlkuGramConfig.monochromeTheme;
    }

    /** Turns the theme on or off and re-applies the current theme (light or dark stays as it is). */
    public static void setEnabled(boolean enabled, android.view.View from) {
        if (enabled == isEnabled()) {
            return;
        }
        AlkuGramConfig.setBoolean(AlkuGramConfig.KEY_MONOCHROME_THEME, enabled);
        AlkuGramConfig.flush();
        Theme.switchThemeWithReveal(Theme.getActiveTheme(), Theme.isCurrentThemeNight(), -1, from);
    }

    public static int chatBackground() {
        return isDark() ? CHAT_BACKGROUND_DARK : CHAT_BACKGROUND_LIGHT;
    }

    /** Light or dark half: whatever the theme under it is (null while Theme is still being set up). */
    private static boolean isDark() {
        final Theme.ThemeInfo theme = Theme.getActiveTheme();
        return theme != null && theme.isDark();
    }

    /** Preview colors of the Monochrome card: in bubble, out bubble, accent, chat background. */
    public static int[] previewColors(boolean dark) {
        return dark
            ? new int[] { gray(0xFF262628), OUT_BUBBLE_DARK, ACCENT_DARK, CHAT_BACKGROUND_DARK }
            : new int[] { 0xFFFFFFFF, OUT_BUBBLE_LIGHT, ACCENT_LIGHT, CHAT_BACKGROUND_LIGHT };
    }

    /** The color of {@code key} in the black-and-white theme. Called by Theme.getColor while the theme is on. */
    public static int color(int key, boolean[] isDefault) {
        byte[] k = kinds;
        if (k == null) {
            build();
            k = kinds;
        }
        final byte kind = key >= 0 && key < k.length ? k[key] : KIND_GRAY;
        final boolean dark = isDark();
        switch (kind) {
            case KIND_KEEP:
                return Theme.alkuBaseColor(key, isDefault);
            case KIND_OUT_BUBBLE:
            case KIND_OUT_BUBBLE_SELECTED: {
                // A gradient key left at 0 means "no gradient": keep it that way.
                final int base = Theme.alkuBaseColor(key, isDefault);
                if (base == 0) {
                    return 0;
                }
                final int bubble = dark ? OUT_BUBBLE_DARK : OUT_BUBBLE_LIGHT;
                return kind == KIND_OUT_BUBBLE ? bubble : AndroidUtilities.getOffsetColor(bubble, dark ? 0xFFFFFFFF : 0xFF000000, 0.08f, 1f);
            }
            case KIND_WALLPAPER:
                return dark ? CHAT_BACKGROUND_DARK : CHAT_BACKGROUND_LIGHT;
            case KIND_WALLPAPER_GRADIENT:
                return 0;
            case KIND_AS_INCOMING: {
                // Your own messages read like the other side's, as on macOS, where both share the text colors.
                final int incoming = incomingKeys[key];
                return map(Theme.alkuBaseColor(incoming, isDefault), k[incoming], dark);
            }
            default:
                return map(Theme.alkuBaseColor(key, isDefault), kind, dark);
        }
    }

    private static int map(int color, byte kind, boolean dark) {
        if (kind == KIND_KEEP) {
            return color;
        }
        final int alpha = color >>> 24;
        if (alpha == 0) {
            return color;
        }
        if (kind != KIND_LUMA) {
            final int r = (color >> 16) & 0xff, g = (color >> 8) & 0xff, b = color & 0xff;
            final int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            // A vivid color is the accent or one of its kin (links, checks, buttons, online dots): the palette's accent,
            // as iOS gives the theme the macOS accent before graying the rest.
            if (max >= 77 && max - min >= 40 && (max - min) * 10 >= max * 3) {
                final int accent = dark ? (kind == KIND_FILL ? ACCENT_FILL_DARK : ACCENT_DARK) : ACCENT_LIGHT;
                return (alpha << 24) | (accent & 0x00ffffff);
            }
        }
        return gray(color);
    }

    /** The color in gray, luma 0.299 / 0.587 / 0.114 (the macOS ContentFilter.monochrome), alpha kept. */
    public static int gray(int color) {
        final int r = (color >> 16) & 0xff, g = (color >> 8) & 0xff, b = color & 0xff;
        final int y = Math.max(0, Math.min(255, Math.round(0.299f * r + 0.587f * g + 0.114f * b)));
        return (color & 0xff000000) | (y << 16) | (y << 8) | y;
    }

    /** A settings icon color: gray while the theme is on (iOS grays the Settings icons with it). */
    public static int iconColor(int color) {
        return isEnabled() ? gray(color) : color;
    }

    private static synchronized void build() {
        if (kinds != null) {
            return;
        }
        final int count = Theme.colorsCount;
        final byte[] k = new byte[count];
        final int[] in = new int[count];
        for (int key = 0; key < count; key++) {
            final String name = ThemeColors.getStringName(key);
            k[key] = kindOf(name);
            if (name != null && (k[key] == KIND_GRAY || k[key] == KIND_FILL)) {
                final int incoming = incomingKey(name);
                if (incoming >= 0 && incoming < count) {
                    in[key] = incoming;
                    k[key] = KIND_AS_INCOMING;
                }
            }
        }
        // An incoming key's own kind decides how it is grayed; it never points further.
        for (int key = 0; key < count; key++) {
            if (k[key] == KIND_AS_INCOMING && k[in[key]] == KIND_AS_INCOMING) {
                k[key] = KIND_GRAY;
            }
        }
        incomingKeys = in;
        kinds = k;
    }

    private static byte kindOf(String name) {
        if (name == null) {
            return KIND_GRAY;
        }
        if (name.equals("chat_wallpaper")) {
            return KIND_WALLPAPER;
        }
        if (name.startsWith("chat_wallpaper_gradient_to")) {
            return KIND_WALLPAPER_GRADIENT;
        }
        if (name.startsWith("chat_outBubbleGradient") && !name.contains("Overlay") || name.equals("chat_outBubble")) {
            return KIND_OUT_BUBBLE;
        }
        if (name.equals("chat_outBubbleSelected")) {
            return KIND_OUT_BUBBLE_SELECTED;
        }
        final String lower = name.toLowerCase();
        // The destructive reds stay, as on iOS and macOS.
        if (name.contains("Red") || lower.startsWith("red") || lower.contains("destructive") || lower.contains("delete")
            || lower.contains("error") || name.startsWith("wallpaperFileOffset")) {
            return KIND_KEEP;
        }
        // Placeholder avatars and name colors keep their shades of gray rather than all becoming the accent.
        if (name.startsWith("avatar_")) {
            return KIND_LUMA;
        }
        if (lower.contains("text") || lower.contains("icon") || lower.contains("link") || lower.contains("name")
            || lower.contains("title") || lower.contains("check") && !lower.contains("background")) {
            return KIND_GRAY;
        }
        if (lower.contains("background") || lower.contains("button") || lower.contains("counter") || lower.contains("track")
            || lower.contains("fill") || lower.contains("actionbar") || lower.contains("bubble")) {
            return KIND_FILL;
        }
        return KIND_GRAY;
    }

    /** chat_outX → chat_inX, chat_messageTextOut → chat_messageTextIn; -1 when there is no incoming twin. */
    private static int incomingKey(String name) {
        String incoming = null;
        if (name.startsWith("chat_out")) {
            incoming = "chat_in" + name.substring("chat_out".length());
        } else if (name.startsWith("chat_") && name.endsWith("Out")) {
            incoming = name.substring(0, name.length() - 3) + "In";
        } else if (name.startsWith("chat_") && name.contains("Out")) {
            incoming = name.replaceFirst("Out", "In");
        }
        return incoming == null ? -1 : ThemeColors.stringKeyToInt(incoming);
    }
}
