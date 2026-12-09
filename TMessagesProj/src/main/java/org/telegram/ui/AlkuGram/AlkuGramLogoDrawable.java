/*
 * AlkuGram: the app avatar in a circle, as the AlkuGram button of the iOS chat list header.
 * Ignores tints, so the menu's icon color does not paint over the picture.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;

public class AlkuGramLogoDrawable extends Drawable {

    private static Bitmap bitmap;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final int size;

    public AlkuGramLogoDrawable(int sizeDp) {
        size = dp(sizeDp);
        if (bitmap == null) {
            bitmap = BitmapFactory.decodeResource(ApplicationLoader.applicationContext.getResources(), R.drawable.alkugram_logo);
        }
        if (bitmap != null) {
            paint.setShader(new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (bitmap == null) {
            return;
        }
        final Rect b = getBounds();
        final float d = Math.min(b.width(), b.height());
        final float cx = b.exactCenterX(), cy = b.exactCenterY();
        final float scale = d / Math.min(bitmap.getWidth(), bitmap.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate(cx - bitmap.getWidth() * scale / 2f, cy - bitmap.getHeight() * scale / 2f);
        paint.getShader().setLocalMatrix(matrix);
        canvas.drawCircle(cx, cy, d / 2f, paint);
    }

    @Override
    public int getIntrinsicWidth() {
        return size;
    }

    @Override
    public int getIntrinsicHeight() {
        return size;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // keep the picture's own colors
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
