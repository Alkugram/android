/*
 * AlkuGram for Android — "Дизайн iOS": the look of the iOS 26 AlkuGram build (colors, Inter instead of SF Pro, inset
 * grouped lists, iOS switches, glass panels). Only appearance changes; switched off, everything is stock Telegram.
 *
 * 1 pt on iOS = 1 dp here. Colors are the exact values of the iOS build.
 */

package org.telegram.messenger;

import android.graphics.Typeface;
import android.util.SparseIntArray;

import org.telegram.ui.ActionBar.Theme;

public class AlkuGramIosDesign {

    public static boolean isEnabled() {
        return AlkuGramConfig.iosDesign;
    }

    // region Colors

    public static final int ACCENT_LIGHT = 0xFF0088FF;
    public static final int ACCENT_DARK = 0xFF3E88F7;
    public static final int SWITCH_ON = 0xFF34C759;

    private static SparseIntArray light;
    private static SparseIntArray dark;
    /** keys painted with the iOS accent: a built-in theme with an accent of the user's own keeps its accent */
    private static android.util.SparseBooleanArray accentKeys;

    private static void put(int key, int lightColor, int darkColor) {
        light.put(key, lightColor);
        dark.put(key, darkColor);
        if (lightColor == ACCENT_LIGHT || darkColor == ACCENT_DARK) accentKeys.put(key, true);
    }

    private static void build() {
        light = new SparseIntArray();
        dark = new SparseIntArray();
        accentKeys = new android.util.SparseBooleanArray();
        // Lists and grouped blocks.
        put(Theme.key_windowBackgroundGray, 0xFFEFEFF4, 0xFF000000);
        put(Theme.key_windowBackgroundWhite, 0xFFFFFFFF, 0xFF1C1C1D);
        put(Theme.key_listSelector, 0xFFE5E5EA, 0xFF313135);
        put(Theme.key_windowBackgroundWhiteBlackText, 0xFF000000, 0xFFFFFFFF);
        put(Theme.key_windowBackgroundWhiteGrayText, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_windowBackgroundWhiteGrayText2, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_windowBackgroundWhiteGrayText3, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_windowBackgroundWhiteValueText, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_windowBackgroundWhiteHintText, 0xFFC8C8CE, 0xFF4D4D4D);
        put(Theme.key_windowBackgroundWhiteGrayText4, 0xFF6D6D72, 0xFF8D8E93);
        put(Theme.key_windowBackgroundWhiteBlueHeader, 0xFF6D6D72, 0xFF8D8E93);
        put(Theme.key_windowBackgroundWhiteGrayIcon, 0xFFBAB9BE, 0x47FFFFFF);
        put(Theme.key_divider, 0xFFC8C7CC, 0x8C545458);
        put(Theme.key_text_RedRegular, 0xFFFF3B30, 0xFFEB5545);
        put(Theme.key_text_RedBold, 0xFFFF3B30, 0xFFEB5545);
        // Accent.
        put(Theme.key_windowBackgroundWhiteBlueText, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_windowBackgroundWhiteBlueText4, ACCENT_LIGHT, 0xFFFFFFFF);
        put(Theme.key_windowBackgroundWhiteLinkText, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_featuredStickers_addButton, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_chats_actionBackground, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_radioBackgroundChecked, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_checkboxSquareBackground, ACCENT_LIGHT, ACCENT_DARK);
        // Switches: green like iOS.
        put(Theme.key_switchTrackChecked, SWITCH_ON, SWITCH_ON);
        put(Theme.key_switchTrackBlueChecked, SWITCH_ON, SWITCH_ON);
        put(Theme.key_switchTrack, 0xFFE9E9EA, 0xFF39393D);
        put(Theme.key_switchTrackBlue, 0xFFE9E9EA, 0xFF39393D);
        // Navigation bar: the screen background, black / white glyphs.
        put(Theme.key_actionBarDefault, 0xFFEFEFF4, 0xFF000000);
        put(Theme.key_actionBarDefaultTitle, 0xFF000000, 0xFFFFFFFF);
        put(Theme.key_actionBarDefaultIcon, 0xFF000000, 0xFFFFFFFF);
        put(Theme.key_actionBarDefaultSubtitle, 0xFF8E8E93, 0xFF98989E);
        // Chat list.
        put(Theme.key_telegram_color_dialogsLogo, 0xFF000000, 0xFFFFFFFF);
        put(Theme.key_chats_name, 0xFF000000, 0xFFFFFFFF);
        put(Theme.key_chats_message, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_chats_message_threeLines, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_chats_date, 0xFF8E8E93, 0xFF98989E);
        put(Theme.key_chats_pinnedOverlay, 0xFFF7F7F7, 0xFF1C1C1D);
        put(Theme.key_chats_unreadCounter, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_chats_unreadCounterMuted, 0xFFB6B6BB, 0xFF666669);
        put(Theme.key_chats_unreadCounterText, 0xFFFFFFFF, 0xFFFFFFFF);
        put(Theme.key_chats_sentCheck, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_chats_sentReadCheck, ACCENT_LIGHT, ACCENT_DARK);
        put(Theme.key_chats_pinnedIcon, 0xFFB6B6BB, 0xFF666669);
        put(Theme.key_chats_muteIcon, 0xFFB6B6BB, 0xFF666669);
    }

    /** The iOS color for {@code key}, or 0 when the key is not overridden (or the design is off). */
    public static int color(int key) {
        if (!AlkuGramConfig.iosDesign) {
            return 0;
        }
        if (light == null) {
            build();
        }
        // Theme port: the iOS palette dresses Telegram's built-in themes only. A theme from a file or the cloud (MRGram,
        // AMOLED, Glassy…) keeps its own colors under the iOS layout, so no theme needs iOS colors written for it.
        final Theme.ThemeInfo theme = Theme.getActiveTheme();
        if (theme == null || theme.assetName == null || theme.info != null) {
            return 0;
        }
        if (accentKeys.get(key) && theme.themeAccents != null && !theme.themeAccents.isEmpty()
            && theme.getAccent(false) != theme.themeAccents.get(0)) {
            return 0;
        }
        SparseIntArray map = Theme.isCurrentThemeDark() ? dark : light;
        return map.get(key, 0);
    }

    // endregion

    // region Typography — Inter (OFL), the closest open font to SF Pro

    private static Typeface regular, medium, semibold, bold;

    private static Typeface load(int fontRes) {
        try {
            return androidx.core.content.res.ResourcesCompat.getFont(ApplicationLoader.applicationContext, fontRes);
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    public static Typeface regular() {
        if (AlkuGramFonts.regular() != null) return AlkuGramFonts.regular(); // AlkuGram: the chosen app font
        return interRegular();
    }

    /** Inter itself, whatever app font is chosen. */
    public static Typeface interRegular() {
        if (regular == null) regular = load(R.font.inter_regular);
        return regular;
    }

    public static Typeface interSemibold() {
        if (semibold == null) semibold = load(R.font.inter_semibold);
        return semibold;
    }

    public static Typeface medium() {
        if (AlkuGramFonts.bold() != null) return AlkuGramFonts.bold();
        if (medium == null) medium = load(R.font.inter_medium);
        return medium;
    }

    /** SF Pro "semibold" — what Telegram iOS uses for names and titles (Telegram Android's "bold" is medium Roboto). */
    public static Typeface semibold() {
        if (AlkuGramFonts.bold() != null) return AlkuGramFonts.bold();
        if (semibold == null) semibold = load(R.font.inter_semibold);
        return semibold;
    }

    public static Typeface boldTypeface() {
        if (AlkuGramFonts.bold() != null) return AlkuGramFonts.bold();
        if (bold == null) bold = load(R.font.inter_bold);
        return bold;
    }

    /**
     * Theme's shared paints (chat list, messages, dialogs) are created without a typeface, i.e. Roboto: give the ones
     * that still have none Inter Regular. Called at the end of Theme's create*Resources methods.
     */
    public static void applyToThemePaints() {
        if (!AlkuGramConfig.iosDesign && AlkuGramFonts.regular() == null) {
            return;
        }
        Typeface inter = regular();
        if (inter == null) {
            return;
        }
        for (java.lang.reflect.Field field : Theme.class.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Class<?> type = field.getType();
            try {
                if (android.graphics.Paint.class.isAssignableFrom(type)) {
                    android.graphics.Paint paint = (android.graphics.Paint) field.get(null);
                    if (paint != null && (paint.getTypeface() == null || paint.getTypeface() == Typeface.DEFAULT)) {
                        paint.setTypeface(inter);
                    }
                } else if (type.isArray() && android.graphics.Paint.class.isAssignableFrom(type.getComponentType())) {
                    Object[] paints = (Object[]) field.get(null);
                    if (paints != null) {
                        for (Object o : paints) {
                            android.graphics.Paint paint = (android.graphics.Paint) o;
                            if (paint != null && (paint.getTypeface() == null || paint.getTypeface() == Typeface.DEFAULT)) {
                                paint.setTypeface(inter);
                            }
                        }
                    }
                }
            } catch (Exception ignore) {
            }
        }
    }

    /** Letter spacing of SF Pro Text at 17 pt (-0.41 pt), in em for Paint/TextView. */
    public static final float LETTER_SPACING_17 = -0.41f / 17f;

    // endregion
}
