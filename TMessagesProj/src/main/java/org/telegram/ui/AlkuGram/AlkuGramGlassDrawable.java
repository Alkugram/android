/*
 * AlkuGram "Дизайн iOS": a Liquid Glass capsule / circle for buttons that float over content — translucent fill,
 * a hairline light border and a soft shadow below (the fallback look of iOS 26 glass without a live blur).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import org.telegram.ui.ActionBar.Theme;

public class AlkuGramGlassDrawable extends Drawable {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float shaderWidth = -1, shaderHeight = -1;
    private boolean shaderDark;
    private float inset;
    private float pressed;
    private int alkuAlpha = 255;

    public AlkuGramGlassDrawable() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1, dp(1f)));
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(Math.max(1, dp(0.5f)));
    }

    /**
     * Liquid glass, as the iOS 26 buttons: a light rim lit at the top left and again, weaker, at the bottom right, a sheen
     * over the upper half, a thin dark line around it on light backgrounds. Built for the size, kept until it changes.
     */
    private void updateShaders(boolean dark) {
        final float w = rect.width(), h = rect.height();
        if (w == shaderWidth && h == shaderHeight && dark == shaderDark) return;
        shaderWidth = w;
        shaderHeight = h;
        shaderDark = dark;
        stroke.setShader(new android.graphics.LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            dark ? new int[]{0x99FFFFFF, 0x1AFFFFFF, 0x14FFFFFF, 0x66FFFFFF} : new int[]{0xFFFFFFFF, 0x59FFFFFF, 0x40FFFFFF, 0xCCFFFFFF},
            new float[]{0f, 0.38f, 0.62f, 1f}, android.graphics.Shader.TileMode.CLAMP));
        sheen.setShader(new android.graphics.LinearGradient(0, rect.top, 0, rect.top + h * 0.6f,
            dark ? 0x1FFFFFFF : 0x40FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
        outline.setColor(dark ? 0x40000000 : 0x14000000);
    }

    /** Draw the glass inside the bounds shrunk by {@code inset} on every side. */
    public AlkuGramGlassDrawable setInset(float inset) {
        this.inset = inset;
        invalidateSelf();
        return this;
    }

    private Boolean darkOverride;

    /**
     * Dark or light glass regardless of the theme (null: follow the theme). The back circle turns dark when its
     * icon is light on a light theme — a screen tinted dark by the wallet card — or the icon would vanish.
     */
    public void setDarkOverride(Boolean dark) {
        if (darkOverride != dark) {
            darkOverride = dark;
            invalidateSelf();
        }
    }

    private int tint;

    /** The colour of the glass over a page of a profile's colour ({@link AlkuGramProfileBackdrop#glassButton}); 0 for none. */
    public void setTint(int color) {
        if (tint != color) {
            tint = color;
            invalidateSelf();
        }
    }

    /** 0..1 — pressed glass is a little lighter. */
    public void setPressed(float pressed) {
        this.pressed = pressed;
        invalidateSelf();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        boolean dark = darkOverride != null ? darkOverride : Theme.isCurrentThemeDark();
        int fillColor = tint != 0 ? Theme.multAlpha(tint, 0.85f) : dark ? 0x8C2C2C2E : 0xB3FFFFFF;
        if (org.telegram.messenger.AlkuGramConfig.glassOpacity > 0) {
            fillColor = androidx.core.graphics.ColorUtils.setAlphaComponent(fillColor, (int) (255 * org.telegram.messenger.AlkuGramConfig.glassAlpha(1f)));
        }
        if (pressed > 0) {
            fillColor = androidx.core.graphics.ColorUtils.blendARGB(fillColor, dark ? 0xCC3A3A3C : 0xF2FFFFFF, pressed);
        }
        fill.setColor(fillColor);
        fill.setShadowLayer(dp(6), 0, dp(2), dark ? 0x40000000 : 0x1F000000);
        rect.set(getBounds());
        rect.inset(inset, inset);
        float r = Math.min(rect.width(), rect.height()) / 2f;
        canvas.drawRoundRect(rect, r, r, fill);
        updateShaders(dark);
        sheen.setAlpha(alkuAlpha);
        canvas.drawRoundRect(rect, r, r, sheen);
        if (org.telegram.messenger.AlkuGramConfig.glassBorder) {
            final float o = outline.getStrokeWidth() / 2f;
            outline.setAlpha((int) ((shaderDark ? 0x40 : 0x14) * alkuAlpha / 255f));
            canvas.drawRoundRect(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o, r + o, r + o, outline);
            final float half = stroke.getStrokeWidth() / 2f;
            stroke.setAlpha(alkuAlpha);
            canvas.drawRoundRect(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half, r - half, r - half, stroke);
        }
        // NewYear Interface: the header's glass buttons are pills too.
        if (org.telegram.messenger.AlkuGramFestive.isEnabled()) {
            final Callback callback = getCallback();
            AlkuGramFestiveDecor.draw(callback instanceof android.view.View ? (android.view.View) callback : null, canvas,
                org.telegram.messenger.AlkuGramFestive.ROLE_PILL, rect.left, rect.top, rect.width(), rect.height(), -1f, alkuAlpha / 255f);
        }
    }

    private static AlkuGramGlassDrawable rimOnly;

    /**
     * The liquid-glass rim and sheen alone, over Telegram's own glass buttons (the action bar's back circle and menu pill),
     * so they read as the same glass as AlkuGram's.
     */
    public static void drawLiquidRim(Canvas canvas, float left, float top, float right, float bottom, int alpha) {
        if (alpha <= 0 || right - left < 1 || bottom - top < 1) return;
        if (rimOnly == null) rimOnly = new AlkuGramGlassDrawable();
        final AlkuGramGlassDrawable d = rimOnly;
        final boolean dark = Theme.isCurrentThemeDark();
        d.rect.set(left, top, right, bottom);
        final float r = Math.min(d.rect.width(), d.rect.height()) / 2f;
        d.updateShaders(dark);
        d.sheen.setAlpha(alpha);
        canvas.drawRoundRect(d.rect, r, r, d.sheen);
        final float half = d.stroke.getStrokeWidth() / 2f;
        d.stroke.setAlpha(alpha);
        canvas.drawRoundRect(left + half, top + half, right - half, bottom - half, r - half, r - half, d.stroke);
    }

    @Override
    public void setAlpha(int alpha) {
        alkuAlpha = alpha;
        fill.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
