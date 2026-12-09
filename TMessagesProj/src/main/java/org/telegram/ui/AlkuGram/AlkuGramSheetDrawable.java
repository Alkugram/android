/*
 * AlkuGram "Дизайн iOS": the background of bottom sheets — 38dp top corners and a grabber, like iOS 26 sheets.
 * Tinted through its color filter exactly like the stock sheet_shadow_round nine-patch (MULTIPLY over white).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import org.telegram.ui.ActionBar.Theme;

public class AlkuGramSheetDrawable extends Drawable {

    public static final int RADIUS = 38;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grabberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float[] radii = new float[8];

    public AlkuGramSheetDrawable() {
        paint.setColor(0xFFFFFFFF);
        final float r = dp(RADIUS);
        radii[0] = radii[1] = radii[2] = radii[3] = r;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final Rect b = getBounds();
        rect.set(b.left, b.top, b.right, b.bottom + dp(RADIUS));
        path.rewind();
        path.addRoundRect(rect, radii, Path.Direction.CW);
        canvas.save();
        canvas.clipRect(b);
        canvas.drawPath(path, paint);
        canvas.restore();

        grabberPaint.setColor(Theme.isCurrentThemeDark() ? 0x4DFFFFFF : 0x4D3C3C43);
        final float w = dp(36), h = dp(5);
        rect.set(b.centerX() - w / 2f, b.top + dp(5), b.centerX() + w / 2f, b.top + dp(5) + h);
        canvas.drawRoundRect(rect, h / 2f, h / 2f, grabberPaint);
    }

    @Override
    public boolean getPadding(@NonNull Rect padding) {
        padding.set(0, dp(6), 0, 0);
        return true;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
