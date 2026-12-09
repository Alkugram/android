/*
 * AlkuGram "Дизайн iOS": a Liquid Glass capsule / circle for buttons that float over content — translucent fill,
 * a hairline light border and a soft shadow below (the fallback look of iOS 26 glass without a live blur).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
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
    private float inset;
    private float pressed;
    private int alkuAlpha = 255;

    public AlkuGramGlassDrawable() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1, dp(0.5f)));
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

    /** 0..1 — pressed glass is a little lighter. */
    public void setPressed(float pressed) {
        this.pressed = pressed;
        invalidateSelf();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        boolean dark = darkOverride != null ? darkOverride : Theme.isCurrentThemeDark();
        int fillColor = dark ? 0x991C1C1D : 0xD9FFFFFF;
        if (org.telegram.messenger.AlkuGramConfig.glassOpacity > 0) {
            fillColor = androidx.core.graphics.ColorUtils.setAlphaComponent(fillColor, (int) (255 * org.telegram.messenger.AlkuGramConfig.glassAlpha(1f)));
        }
        if (pressed > 0) {
            fillColor = androidx.core.graphics.ColorUtils.blendARGB(fillColor, dark ? 0xCC3A3A3C : 0xF2FFFFFF, pressed);
        }
        fill.setColor(fillColor);
        fill.setShadowLayer(dp(6), 0, dp(2), dark ? 0x40000000 : 0x1F000000);
        stroke.setColor(dark ? 0x33FFFFFF : 0x66FFFFFF);
        rect.set(getBounds());
        rect.inset(inset, inset);
        float r = Math.min(rect.width(), rect.height()) / 2f;
        canvas.drawRoundRect(rect, r, r, fill);
        if (org.telegram.messenger.AlkuGramConfig.glassBorder) {
            canvas.drawRoundRect(rect, r, r, stroke);
        }
        // NewYear Interface: the header's glass buttons are pills too.
        if (org.telegram.messenger.AlkuGramFestive.isEnabled()) {
            final Callback callback = getCallback();
            AlkuGramFestiveDecor.draw(callback instanceof android.view.View ? (android.view.View) callback : null, canvas,
                org.telegram.messenger.AlkuGramFestive.ROLE_PILL, rect.left, rect.top, rect.width(), rect.height(), -1f, alkuAlpha / 255f);
        }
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
