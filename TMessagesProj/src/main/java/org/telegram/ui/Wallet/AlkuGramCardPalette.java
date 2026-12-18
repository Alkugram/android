package org.telegram.ui.Wallet;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

/**
 * AlkuGram: colors taken from the selected card, the way MyTonWallet paints the rest of its app:
 * gold, silver, black and a radioactive border are fixed, a pictured card is matched to their
 * 13-color palette, and a design gives its most vivid color. Screens use {@link #accent} for buttons
 * and highlights, {@link #wash} to tint list rows ({@link #tintRow}), and {@link #buttonText} on accent.
 */
public final class AlkuGramCardPalette {

    public static final AlkuGramCardPalette TELEGRAM = new AlkuGramCardPalette(0xff0872fe, 0x00000000, 0xffffffff, false);

    /** How much of {@link #wash} goes into a tinted row (iOS {@code alkuGramCardTinted}). */
    public static final float ROW_TINT_AMOUNT = 0.62f;
    public static final int DARK_TEXT = 0xff14161a;
    public static final int DARK_SECONDARY_TEXT = 0xff3a3e46;
    public static final int LIGHT_TEXT = 0xffffffff;
    public static final int LIGHT_SECONDARY_TEXT = 0xffc3c7cf;

    private static final int[] PALETTE_DARK = {0xff3ab5cc, 0xff32d74b, 0xffff9f0b, 0xffff325a, 0xffbf5af2, 0xff7977ff, 0xff73aaed, 0xffffb07a, 0xffb76c78, 0xff9689d1, 0xffe572cc, 0xff6ba07a, 0xff338fcc};
    private static final int[] PALETTE_LIGHT = {0xff31afc7, 0xff35c759, 0xffff9500, 0xffff2c55, 0xffaf52de, 0xff5856d7, 0xff73aaed, 0xffffb07a, 0xffb76c78, 0xff9689d1, 0xffe572cc, 0xff6ba07a, 0xff338fcc};

    public final int accent;
    public final int wash;
    public final int buttonText;
    /** False for the standard card: screens keep their theme. */
    public final boolean applies;

    public AlkuGramCardPalette(int accent, int wash, int buttonText, boolean applies) {
        this.accent = accent;
        this.wash = wash;
        this.buttonText = buttonText;
        this.applies = applies;
    }

    /** The palette of the selected card. */
    public static AlkuGramCardPalette current(boolean isDark) {
        final AlkuGramCardSkinStore store = AlkuGramCardSkinStore.getInstance();
        final AlkuGramCardSkin skin = store.getCurrent();
        return of(skin, skin.kind == AlkuGramCardSkin.Kind.MTW_CARD ? store.getCachedNftArt() : null, isDark);
    }

    public static AlkuGramCardPalette of(AlkuGramCardSkin skin, Bitmap art, boolean isDark) {
        switch (skin.kind) {
            case DESIGN: {
                final AlkuGramCardDesign design = AlkuGramCardDesign.with(skin.designId);
                if (design == null) {
                    return TELEGRAM;
                }
                int vivid = design.accent;
                float best = -1f;
                for (int color : design.colors) {
                    final float chroma = chroma(color);
                    if (chroma > best) {
                        best = chroma;
                        vivid = color;
                    }
                }
                final int accent = chroma(vivid) > 0.12f ? vivid : design.accent;
                final int body = design.colors.length > 0 ? design.colors[0] : accent;
                final int buttonText = contrast(accent, Color.WHITE) >= 3.0 ? Color.WHITE : DARK_TEXT;
                return new AlkuGramCardPalette(accent, body, buttonText, true);
            }
            case MTW_CARD: {
                final int accent;
                final int wash;
                switch (skin.cardType == null ? "" : skin.cardType) {
                    case "radioactive":
                        accent = isDark ? 0xff2cd36f : 0xff1fc863;
                        wash = 0xff123d28;
                        break;
                    case "silver":
                        accent = isDark ? 0xffc3c5c6 : 0xff929395;
                        wash = 0xff3e434a;
                        break;
                    case "gold":
                        accent = isDark ? 0xffddba00 : 0xffe4b102;
                        wash = 0xff4a3810;
                        break;
                    case "black":
                    case "platinum":
                        accent = isDark ? Color.WHITE : Color.BLACK;
                        wash = 0xff16181c;
                        break;
                    default:
                        accent = matchPalette(art, isDark);
                        wash = accent;
                        break;
                }
                return new AlkuGramCardPalette(accent, wash, isLight(accent) ? Color.BLACK : Color.WHITE, true);
            }
            default:
                return TELEGRAM;
        }
    }

    /** A list row (or background) color tinted toward the card. */
    public int tintRow(int themeColor) {
        return applies ? ColorUtils.blendARGB(themeColor, wash, ROW_TINT_AMOUNT) : themeColor;
    }

    /**
     * {@code primary} unless it would not read on {@code row} (contrast below 4.5); then {@link #DARK_TEXT} or
     * {@link #LIGHT_TEXT}, whichever reads better. A dark card (Midnight, black, silver…) washes the light theme's
     * background dark, where the theme's own near-black text — and dark text — would disappear.
     */
    public static int readableText(int primary, int row) {
        if (contrast(primary, row) >= 4.5) {
            return primary;
        }
        return contrast(DARK_TEXT, row) >= contrast(LIGHT_TEXT, row) ? DARK_TEXT : LIGHT_TEXT;
    }

    /** {@code secondary} while it and {@code primary} read on {@code row}, otherwise the dark or light secondary text that reads better. */
    public static int readableSecondaryText(int primary, int secondary, int row) {
        final int text = readableText(primary, row);
        if (text == primary && contrast(secondary, row) >= 3.0) {
            return secondary;
        }
        // A mid-tone wash (silver, graphite…) keeps the primary text readable but swallows the theme's grey.
        return contrast(DARK_SECONDARY_TEXT, row) >= contrast(LIGHT_SECONDARY_TEXT, row) ? DARK_SECONDARY_TEXT : LIGHT_SECONDARY_TEXT;
    }

    /**
     * The accent if it reads on {@code row}, otherwise {@code fallback}. Contrast 3.0+ (the WCAG minimum for UI and
     * large text): iOS takes 2.6, which let Midnight's navy accent through on its own mid-grey rows as unreadable links.
     */
    public int accentOn(int row, int fallback) {
        return contrast(accent, row) >= 3.0 ? accent : fallback;
    }

    /** WCAG contrast ratio of two colors (alpha ignored). */
    public static double contrast(int first, int second) {
        final double left = luminance(first);
        final double right = luminance(second);
        return (Math.max(left, right) + 0.05) / (Math.min(left, right) + 0.05);
    }

    public static double luminance(int color) {
        return 0.2126 * channel(Color.red(color) / 255.0) + 0.7152 * channel(Color.green(color) / 255.0) + 0.0722 * channel(Color.blue(color) / 255.0);
    }

    private static double channel(double value) {
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /** HSV saturation times brightness. */
    public static float chroma(int color) {
        final float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return hsv[1] * hsv[2];
    }

    static boolean isLight(int color) {
        return 0.2126f * Color.red(color) / 255f + 0.7152f * Color.green(color) / 255f + 0.0722f * Color.blue(color) / 255f > 0.72f;
    }

    /** The palette color closest to the art's most vivid pixel (art sampled at 12 x 12). */
    public static int matchPalette(Bitmap art, boolean isDark) {
        final int[] palette = isDark ? PALETTE_DARK : PALETTE_LIGHT;
        final int sample = mostVividColor(art);
        if (sample == 0) {
            return palette[0];
        }
        int best = palette[0];
        int bestDistance = Integer.MAX_VALUE;
        for (int color : palette) {
            final int dr = Color.red(color) - Color.red(sample);
            final int dg = Color.green(color) - Color.green(sample);
            final int db = Color.blue(color) - Color.blue(sample);
            final int distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = color;
            }
        }
        return best;
    }

    private static int mostVividColor(Bitmap art) {
        if (art == null || art.isRecycled()) {
            return 0;
        }
        final Bitmap small = Bitmap.createScaledBitmap(art, 12, 12, false);
        final int[] pixels = new int[144];
        small.getPixels(pixels, 0, 12, 0, 0, 12, 12);
        if (small != art) {
            small.recycle();
        }
        float bestScore = -1f;
        int best = 0;
        for (int pixel : pixels) {
            if (Color.alpha(pixel) <= 127) {
                continue;
            }
            final float red = Color.red(pixel) / 255f;
            final float green = Color.green(pixel) / 255f;
            final float blue = Color.blue(pixel) / 255f;
            final float max = Math.max(red, Math.max(green, blue));
            final float min = Math.min(red, Math.min(green, blue));
            final float saturation = max == 0f ? 0f : (max - min) / max;
            final float score = saturation * max;
            if (score > bestScore) {
                bestScore = score;
                best = pixel | 0xff000000;
            }
        }
        return best;
    }
}
