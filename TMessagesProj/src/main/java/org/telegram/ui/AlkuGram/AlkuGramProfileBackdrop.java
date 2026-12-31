/*
 * AlkuGram for Android — as on macOS 13.3 and the iOS build (PeerInfoBackdropTheme.swift): a profile with a collectible
 * status or a profile colour carries its backdrop over the whole screen, and the cards on it are tinted from the
 * backdrop's edge colour. Only in the iOS header; with no edge colour every call passes through.
 */

package org.telegram.ui.AlkuGram;

import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;

import org.telegram.ui.ActionBar.Theme;

public class AlkuGramProfileBackdrop implements Theme.ResourcesProvider {

    private final Theme.ResourcesProvider base;
    private int edge;
    private int fill, label, accent, separator, selector;

    public AlkuGramProfileBackdrop(Theme.ResourcesProvider base) {
        this.base = base;
    }

    public boolean isActive() {
        return edge != 0;
    }

    public int getEdge() {
        return edge;
    }

    /** Returns whether anything changed. 0 switches the backdrop off. */
    public boolean setEdge(int edge) {
        edge = edge == 0 ? 0 : (edge | 0xFF000000);
        if (this.edge == edge) return false;
        this.edge = edge;
        if (edge != 0) {
            int[] appearance = cardAppearance(edge);
            fill = appearance[0];
            label = appearance[1];
            accent = mix(label, Color.WHITE, 0.45f);
            separator = mix(fill, Color.WHITE, 0.15f);
            selector = 0x1AFFFFFF;
        }
        return true;
    }

    @Override
    public int getColor(int key) {
        if (edge != 0) {
            final int c = override(key);
            if (c != 0) return c;
        }
        return base != null ? base.getColor(key) : Theme.getColor(key);
    }

    private int override(int key) {
        if (key == Theme.key_windowBackgroundGray) return edge;
        if (key == Theme.key_windowBackgroundWhite) return fill;
        if (key == Theme.key_windowBackgroundWhiteBlackText || key == Theme.key_dialogTextBlack || key == Theme.key_chats_name
                || key == Theme.key_profile_tabSelectedText || key == Theme.key_sharedMedia_linkPlaceholderText
                || key == Theme.key_inappPlayerTitle || key == Theme.key_inappPlayerPerformer) {
            return Color.WHITE;
        }
        if (key == Theme.key_windowBackgroundWhiteGrayText || key == Theme.key_windowBackgroundWhiteGrayText2
                || key == Theme.key_windowBackgroundWhiteGrayText3 || key == Theme.key_windowBackgroundWhiteGrayText4
                || key == Theme.key_windowBackgroundWhiteValueText || key == Theme.key_windowBackgroundWhiteBlueHeader
                || key == Theme.key_windowBackgroundWhiteGrayText5 || key == Theme.key_windowBackgroundWhiteGrayText6
                || key == Theme.key_windowBackgroundWhiteGrayText7 || key == Theme.key_windowBackgroundWhiteGrayText8
                || key == Theme.key_chats_message || key == Theme.key_chats_date || key == Theme.key_graySectionText
                || key == Theme.key_profile_tabText || key == Theme.key_inappPlayerClose) {
            return label;
        }
        if (key == Theme.key_windowBackgroundWhiteGrayIcon) return Theme.multAlpha(label, 0.85f);
        if (key == Theme.key_windowBackgroundWhiteHintText) return Theme.multAlpha(label, 0.6f);
        if (key == Theme.key_windowBackgroundWhiteBlueText || key == Theme.key_windowBackgroundWhiteBlueText4
                || key == Theme.key_windowBackgroundWhiteLinkText || key == Theme.key_windowBackgroundWhiteBlueButton
                || key == Theme.key_windowBackgroundWhiteBlueIcon || key == Theme.key_windowBackgroundWhiteBlueText2
                || key == Theme.key_chat_messageLinkIn || key == Theme.key_telegram_color_text
                || key == Theme.key_sharedMedia_startStopLoadIcon || key == Theme.key_inappPlayerPlayPause) {
            return accent;
        }
        if (key == Theme.key_graySection) return mix(fill, Color.WHITE, 0.06f);
        if (key == Theme.key_sharedMedia_linkPlaceholder) return mix(fill, Color.WHITE, 0.1f);
        if (key == Theme.key_divider) return separator;
        if (key == Theme.key_listSelector) return selector;
        return 0;
    }

    /** Sheets, dialogs and menus have backgrounds of their own: the white text over the backdrop would be lost on them. */
    @Override
    public Theme.ResourcesProvider getWindowsProvider() {
        return Theme.getWindowsProvider(base);
    }

    @Override
    public int getColorOrDefault(int key) {
        return getColor(key);
    }

    @Override
    public int getCurrentColor(int key) {
        return getColor(key);
    }

    @Override
    public void setAnimatedColor(int key, int color) {
        if (base != null) base.setAnimatedColor(key, color);
    }

    @Override
    public Drawable getDrawable(String drawableKey) {
        return base != null ? base.getDrawable(drawableKey) : null;
    }

    @Override
    public Paint getPaint(String paintKey) {
        return base != null ? base.getPaint(paintKey) : Theme.getThemePaint(paintKey);
    }

    @Override
    public boolean hasGradientService() {
        return base != null && base.hasGradientService();
    }

    @Override
    public boolean isDark() {
        return edge != 0 || (base != null ? base.isDark() : Theme.isCurrentThemeDark());
    }

    // Telegram 13.5: the service backgrounds (and their shader matrices) moved into Theme.ServiceBackground
    @Override
    public org.telegram.ui.ActionBar.ServiceBackground getServiceBackground() {
        return base != null ? base.getServiceBackground() : Theme.getServiceBackground();
    }

    @Override
    public ColorFilter getAnimatedEmojiColorFilter() {
        return base != null ? base.getAnimatedEmojiColorFilter() : Theme.chat_animatedEmojiTextColorFilter;
    }

    @Override
    public boolean isCompactMode() {
        return base != null ? base.isCompactMode() : org.telegram.messenger.SharedConfig.compactMode;
    }

    // region The macOS card appearance

    private static float linear(float v) {
        return v <= 0.04045f ? v / 12.92f : (float) Math.pow((v + 0.055f) / 1.055f, 2.4f);
    }

    private static float luminance(int c) {
        return 0.2126f * linear(Color.red(c) / 255f) + 0.7152f * linear(Color.green(c) / 255f) + 0.0722f * linear(Color.blue(c) / 255f);
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    private static float overlayChannel(float v, float source, float amount) {
        float o = v < 0.5f ? 2f * v * source : 1f - 2f * (1f - v) * (1f - source);
        return v + (o - v) * amount;
    }

    private static int overlay(int base, float source, float amount) {
        return Color.rgb(
                Math.round(255f * clamp(overlayChannel(Color.red(base) / 255f, source, amount))),
                Math.round(255f * clamp(overlayChannel(Color.green(base) / 255f, source, amount))),
                Math.round(255f * clamp(overlayChannel(Color.blue(base) / 255f, source, amount))));
    }

    private static float saturation(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[1];
    }

    /** The card fill [0] and the secondary label colour [1] over a backdrop edge, as macOS computes them. */
    static int[] cardAppearance(int edge) {
        float l = luminance(edge);
        float lightness = l > 0.008856f ? 116f * (float) Math.cbrt(l) - 16f : 903.3f * l;
        float x = clamp((lightness - 52f) / 14f);
        float shade = lightness < 26f ? 0f : 0.06f + 0.048f * x * x * (3f - 2f * x);
        float lift = lightness < 26f ? 0.06f : 0f;
        int fill = lift > 0f ? mix(edge, Color.WHITE, lift) : mix(overlay(edge, 0f, 0.12f), Color.BLACK, shade);
        int soft = overlay(overlay(fill, 1f, 1f), 1f, 0.5f);
        int label = soft;
        float step = 0f;
        while ((saturation(label) > 0.3f || (luminance(label) + 0.05f) / (luminance(fill) + 0.05f) < 3.5f) && step < 0.7f) {
            step += 0.02f;
            label = mix(soft, Color.WHITE, step);
        }
        return new int[]{fill, label};
    }

    // region The glass over a tinted page, measured on iPhone: over #904CD8 its bar is #9A52ED, the selected tab #7E2CE8

    private static int hsv(int color, float saturation, float value, float minValue) {
        final float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = clamp(hsv[1] * saturation);
        hsv[2] = clamp(Math.max(minValue, hsv[2] * value));
        return Color.HSVToColor(hsv);
    }

    /** The bottom bar's glass: a little brighter than the page. A grey page leaves it the neutral glass it is elsewhere. */
    public static int glassBar(int edge) {
        return mix(0xFF3A3A3A, hsv(edge, 1f, 1.13f, 0.24f), clamp((saturation(edge) - 0.05f) / 0.25f));
    }

    /** The capsule of the selected tab on that glass: of a deeper colour. */
    public static int glassSelection(int edge) {
        return mix(0xFF1C1C1E, hsv(edge, 1.25f, 1.07f, 0.16f), clamp((saturation(edge) - 0.05f) / 0.25f));
    }

    /** The round buttons in the header: a little darker than the page. */
    public static int glassButton(int edge) {
        return hsv(edge, 1f, 0.93f, 0f);
    }

    // endregion

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    // endregion
}
