/*
 * AlkuGram for Android: white sprites of the NewYear Interface (iOS AlkuGramFestiveSprites), shared by the snow and
 * the decorations, drawn once as in the plugin and tinted by a colour filter when drawn.
 */

package org.telegram.ui.AlkuGram;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.SparseArray;

final class AlkuGramFestiveSprites {

    private static AlkuGramFestiveSprites shared;

    static AlkuGramFestiveSprites get() {
        if (shared == null) {
            shared = new AlkuGramFestiveSprites();
        }
        return shared;
    }

    final Bitmap bokeh;
    final Bitmap grain;
    /** Three crystal variants. */
    final Bitmap[] crystals;
    final Bitmap sparkle;

    private final SparseArray<Paint> tintPaints = new SparseArray<>();
    private final SparseArray<Bitmap> bulbs = new SparseArray<>();

    private AlkuGramFestiveSprites() {
        bokeh = radial(96, new int[]{255, 230, 155, 78, 28, 7, 0}, new float[]{0f, 0.14f, 0.30f, 0.50f, 0.70f, 0.87f, 1f});
        grain = radial(64, new int[]{255, 245, 180, 72, 16, 0}, new float[]{0f, 0.24f, 0.44f, 0.66f, 0.84f, 1f});
        crystals = new Bitmap[]{crystal(128, 0), crystal(128, 1), crystal(128, 2)};
        sparkle = makeSparkle(32);
    }

    /** A paint drawing a white sprite in {@code color} (the plugin's LightingColorFilter(mul, 0)); its alpha is free. */
    Paint tint(int color) {
        final int rgb = color | 0xFF000000;
        Paint paint = tintPaints.get(rgb);
        if (paint == null) {
            paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            if (rgb != 0xFFFFFFFF) {
                paint.setColorFilter(new PorterDuffColorFilter(rgb, PorterDuff.Mode.SRC_IN));
            }
            tintPaints.put(rgb, paint);
        }
        return paint;
    }

    /** A garland bulb: a tinted bokeh aura, a coloured core and a white highlight. */
    Bitmap bulb(int color) {
        final int rgb = color | 0xFF000000;
        Bitmap bitmap = bulbs.get(rgb);
        if (bitmap != null) {
            return bitmap;
        }
        bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(bitmap);
        final float half = 32f;
        final float coreR = half * 0.275f;
        final Paint aura = new Paint(tint(rgb));
        aura.setAlpha(185);
        c.drawBitmap(bokeh, null, new RectF(0, 0, 64, 64), aura);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor((rgb & 0xFFFFFF) | (235 << 24));
        c.drawCircle(half, half, coreR, fill);
        fill.setColor(Color.argb(220, 255, 255, 255));
        c.drawCircle(half, half, coreR * 0.45f, fill);
        bulbs.put(rgb, bitmap);
        return bitmap;
    }

    private static Bitmap radial(int size, int[] alphas, float[] stops) {
        final Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(bitmap);
        final int[] colors = new int[alphas.length];
        for (int i = 0; i < alphas.length; i++) {
            colors[i] = Color.argb(alphas[i], 255, 255, 255);
        }
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float half = size * 0.5f;
        paint.setShader(new RadialGradient(half, half, half, colors, stops, Shader.TileMode.CLAMP));
        c.drawCircle(half, half, half, paint);
        return bitmap;
    }

    private static void crystalArm(Canvas c, Paint paint, float cx, float cy, float angle, float armLength, int variant) {
        final float ca = (float) Math.cos(angle);
        final float sa = (float) Math.sin(angle);
        c.drawLine(cx, cy, cx + ca * armLength, cy + sa * armLength, paint);
        final float[][] branches;
        switch (variant) {
            case 0:
                branches = new float[][]{{0.38f, 0.24f, 0.92f}, {0.64f, 0.21f, 0.90f}, {0.84f, 0.11f, 0.85f}};
                break;
            case 1:
                branches = new float[][]{{0.30f, 0.16f, 1.00f}, {0.50f, 0.27f, 0.92f}, {0.70f, 0.19f, 0.88f}, {0.87f, 0.10f, 0.82f}};
                break;
            default:
                branches = new float[][]{{0.44f, 0.23f, 1.02f}, {0.76f, 0.18f, 0.86f}};
                break;
        }
        for (float[] b : branches) {
            final float bx = cx + ca * armLength * b[0];
            final float by = cy + sa * armLength * b[0];
            final float bl = armLength * b[1];
            for (int sign = -1; sign <= 1; sign += 2) {
                final double a = angle + sign * b[2];
                c.drawLine(bx, by, bx + (float) Math.cos(a) * bl, by + (float) Math.sin(a) * bl, paint);
            }
        }
    }

    private static Bitmap crystal(int size, int variant) {
        final Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(bitmap);
        final float half = size * 0.5f;
        final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(half, half, half,
            new int[]{Color.argb(58, 255, 255, 255), Color.argb(26, 255, 255, 255), Color.argb(7, 255, 255, 255), 0x00FFFFFF},
            new float[]{0f, 0.35f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(half, half, half, glow);
        final float armLength = size * 0.40f;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        final int[] alphas = {65, 245};
        final float[] widths = {size * 0.062f, size * 0.025f};
        for (int pass = 0; pass < 2; pass++) {
            paint.setColor(Color.argb(alphas[pass], 255, 255, 255));
            paint.setStrokeWidth(widths[pass]);
            for (int i = 0; i < 6; i++) {
                crystalArm(c, paint, half, half, (float) (i * Math.PI / 3.0), armLength, variant);
            }
            final float ringR = armLength * (variant != 2 ? 0.26f : 0.34f);
            for (int i = 0; i < 6; i++) {
                final double a1 = i * Math.PI / 3.0;
                final double a2 = (i + 1) * Math.PI / 3.0;
                c.drawLine(half + (float) Math.cos(a1) * ringR, half + (float) Math.sin(a1) * ringR, half + (float) Math.cos(a2) * ringR, half + (float) Math.sin(a2) * ringR, paint);
            }
        }
        final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(Color.WHITE);
        c.drawCircle(half, half, size * 0.026f, dot);
        return bitmap;
    }

    private static Bitmap makeSparkle(int size) {
        final Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(bitmap);
        final float half = size * 0.5f;
        final float arm = size * 0.42f;
        final float d = arm * 0.55f;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(1f, arm * 0.22f));
        paint.setColor(Color.WHITE);
        c.drawLine(half - arm, half, half + arm, half, paint);
        c.drawLine(half, half - arm, half, half + arm, paint);
        paint.setColor(Color.argb(166, 255, 255, 255));
        c.drawLine(half - d, half - d, half + d, half + d, paint);
        c.drawLine(half - d, half + d, half + d, half - d, paint);
        return bitmap;
    }
}
