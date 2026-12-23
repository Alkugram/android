/*
 * AlkuGram for Android — the small "Alk" square after a profile's status when that person uses AlkuGram too
 * (iOS PeerInfoHeaderNode alkuGramPresenceBadge). In the iOS design the box has the header buttons' colour; whether
 * there is a cover under it shows in the status text's colour, so it follows the header without being told.
 */

package org.telegram.ui.AlkuGram;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;

public class AlkuGramPresenceBadgeDrawable extends Drawable {

    private static final String TEXT = "Alk";

    private final SimpleTextView owner;
    private final TextView ownerText;
    private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int width;
    private final int height;

    public AlkuGramPresenceBadgeDrawable(SimpleTextView owner) {
        this(owner, null);
    }

    public AlkuGramPresenceBadgeDrawable(TextView owner) {
        this(null, owner);
    }

    private AlkuGramPresenceBadgeDrawable(SimpleTextView owner, TextView ownerText) {
        this.owner = owner;
        this.ownerText = ownerText;
        textPaint.setTypeface(AndroidUtilities.bold());
        textPaint.setTextSize(AndroidUtilities.dp(11));
        width = (int) Math.ceil(textPaint.measureText(TEXT)) + AndroidUtilities.dp(8);
        height = AndroidUtilities.dp(16);
    }

    @Override
    public int getIntrinsicWidth() {
        return width;
    }

    @Override
    public int getIntrinsicHeight() {
        return height;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final int ownerColor = owner != null ? owner.getTextColor() : ownerText.getCurrentTextColor();
        final int color, box;
        if (!AlkuGramConfig.iosDesign) {
            color = ownerColor;
            box = ColorUtils.setAlphaComponent(color, Math.round(android.graphics.Color.alpha(color) * 0.2f));
        } else if (ColorUtils.calculateLuminance(ColorUtils.setAlphaComponent(ownerColor, 0xFF)) > 0.35) {
            // the pale status text of a cover: black 25% or white 35% over it (contentButtonBackgroundColor)
            color = 0xFFFFFFFF;
            box = Theme.isCurrentThemeDark() ? 0x40000000 : 0x59FFFFFF;
        } else {
            color = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);
            box = Theme.getColor(Theme.key_windowBackgroundWhite);
        }
        final android.graphics.Rect bounds = getBounds();
        rect.set(bounds.left, bounds.centerY() - height / 2f, bounds.left + width, bounds.centerY() + height / 2f);
        backgroundPaint.setColor(box);
        canvas.drawRoundRect(rect, AndroidUtilities.dp(4), AndroidUtilities.dp(4), backgroundPaint);
        textPaint.setColor(color);
        final Paint.FontMetrics metrics = textPaint.getFontMetrics();
        canvas.drawText(TEXT, rect.left + AndroidUtilities.dp(4), rect.centerY() - (metrics.ascent + metrics.descent) / 2f, textPaint);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
