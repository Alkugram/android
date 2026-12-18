package org.telegram.ui.Wallet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.R;

/**
 * AlkuGram's own card designs. They are drawn in code (the Kurumi sticker aside); sizes are in units
 * of a 370-wide reference card, so a design scales with the card.
 */
public final class AlkuGramCardDesign {

    public enum Pattern {
        LINES,
        GLOW,
        WAVES,
        NONE
    }

    public final String id;
    private final String[] titles;
    public final int[] colors;
    public final int accent;
    public final Pattern pattern;
    public final boolean isAvailable;

    private static AlkuGramCardDesign[] all;
    private static Bitmap kurumiSticker;

    private AlkuGramCardDesign(String id, String[] titles, int[] colors, int accent, Pattern pattern, boolean isAvailable) {
        this.id = id;
        this.titles = titles;
        this.colors = colors;
        this.accent = accent;
        this.pattern = pattern;
        this.isAvailable = isAvailable;
    }

    public String getTitle() {
        return AlkuGramLang.alkuL(titles[0], titles[1], titles[2], titles[3]);
    }

    /** All designs in picker order; the last one is the unavailable "soon" placeholder. */
    public static synchronized AlkuGramCardDesign[] all() {
        if (all == null) {
            all = new AlkuGramCardDesign[]{
                new AlkuGramCardDesign("midnight", new String[]{"Полночь", "Midnight", "午夜", "منتصف الليل"}, new int[]{0xff0b1026, 0xff1b2450, 0xff06070f}, 0xffe9c46a, Pattern.LINES, true),
                new AlkuGramCardDesign("aurora", new String[]{"Аврора", "Aurora", "极光", "الشفق"}, new int[]{0xff0f9b8e, 0xff5b3cc4, 0xffd94f9b}, 0xffffffff, Pattern.GLOW, true),
                new AlkuGramCardDesign("graphite", new String[]{"Графит", "Graphite", "石墨", "غرافيت"}, new int[]{0xff3a3d42, 0xff1d1f23, 0xff2c2f34}, 0xffc0c4cc, Pattern.WAVES, true),
                new AlkuGramCardDesign("sunset", new String[]{"Закат", "Sunset", "日落", "غروب"}, new int[]{0xffff7a18, 0xffe0315f, 0xff7b2ff7}, 0xffffffff, Pattern.GLOW, true),
                new AlkuGramCardDesign("kurumi", new String[]{"Куруми", "Kurumi", "库鲁米", "كورومي"}, new int[]{0xffffb3d9, 0xffff6fae, 0xffd63d86}, 0xffffffff, Pattern.GLOW, true),
                new AlkuGramCardDesign("soon", new String[]{"Скоро", "Soon", "即将推出", "قريبًا"}, new int[]{0xff2a2f38, 0xff2a2f38}, 0xff8a93a3, Pattern.NONE, false)
            };
        }
        return all;
    }

    /** The available design with this id, or null. */
    public static AlkuGramCardDesign with(String id) {
        for (AlkuGramCardDesign design : all()) {
            if (design.id.equals(id) && design.isAvailable) {
                return design;
            }
        }
        return null;
    }

    /** True for designs whose art must not move (the wave would bend the character). */
    public boolean isStill() {
        return "kurumi".equals(id);
    }

    public static int withAlpha(int color, float alpha) {
        return (Math.round(alpha * 255f) << 24) | (color & 0x00ffffff);
    }

    /** The design drawn at {@code width} x {@code height} pixels. */
    public Bitmap image(Context context, int width, int height) {
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        draw(context, new Canvas(bitmap), width, height);
        return bitmap;
    }

    public void draw(Context context, Canvas canvas, float width, float height) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float[] positions = new float[colors.length];
        for (int i = 0; i < colors.length; i++) {
            positions[i] = colors.length == 1 ? 0f : i / (float) (colors.length - 1);
        }
        paint.setShader(new LinearGradient(0, 0, width, height, colors.length == 1 ? new int[]{colors[0], colors[0]} : colors, colors.length == 1 ? null : positions, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);

        final float unit = width / 370f;
        switch (pattern) {
            case LINES: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(withAlpha(accent, 0.22f));
                paint.setStrokeWidth(unit);
                for (float x = -height; x < width; x += 18f * unit) {
                    canvas.drawLine(x, height, x + height, 0, paint);
                }
                paint.setColor(withAlpha(accent, 0.55f));
                paint.setStrokeWidth(1.5f * unit);
                canvas.drawOval(new RectF(width - 150f * unit, -60f * unit, width + 70f * unit, 160f * unit), paint);
                break;
            }
            case GLOW: {
                final float[][] centers = {{0.2f, 0.25f}, {0.85f, 0.8f}, {0.6f, 0.1f}};
                for (int i = 0; i < centers.length; i++) {
                    final int color = withAlpha(colors[Math.min(i, colors.length - 1)], 0.85f);
                    final float x = centers[i][0] * width;
                    final float y = centers[i][1] * height;
                    final float radius = 170f * unit;
                    paint.setShader(new RadialGradient(x, y, radius, color, color & 0x00ffffff, Shader.TileMode.CLAMP));
                    canvas.drawCircle(x, y, radius, paint);
                }
                paint.setShader(null);
                break;
            }
            case WAVES: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(withAlpha(accent, 0.12f));
                paint.setStrokeWidth(unit);
                final Path path = new Path();
                for (float y = 0; y < height + 20f * unit; y += 9f * unit) {
                    path.moveTo(0, y);
                    for (float x = 0; x <= width; x += 4f * unit) {
                        path.lineTo(x, y + (float) Math.sin(x / (34f * unit)) * 6f * unit);
                    }
                }
                canvas.drawPath(path, paint);
                break;
            }
            case NONE: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(withAlpha(accent, 0.4f));
                paint.setStrokeWidth(2f * unit);
                paint.setPathEffect(new DashPathEffect(new float[]{8f * unit, 6f * unit}, 0));
                canvas.drawRoundRect(new RectF(10f * unit, 10f * unit, width - 10f * unit, height - 10f * unit), 14f * unit, 14f * unit, paint);
                paint.setPathEffect(null);
                break;
            }
        }
        paint.setStyle(Paint.Style.FILL);

        // The pink card carries a character sticker whose outstretched hands frame the balance row:
        // the upper hand above "N GRAM", the lower one under the fiat value. Positions are in the
        // 512 x 493 art's pixels: hand tips at (3, 102) and (19, 202).
        if ("kurumi".equals(id)) {
            final Bitmap sticker = getKurumiSticker(context);
            if (sticker != null) {
                final float k = 0.66f * unit;
                final float stickerWidth = 512f * k;
                final float stickerHeight = 512f * k * sticker.getHeight() / Math.max(1f, sticker.getWidth());
                final float left = 40f * unit - 3f * k;
                final float top = 74f * unit - 102f * k;
                final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(sticker, null, new RectF(left, top, left + stickerWidth, top + stickerHeight), bitmapPaint);
            }
        }
    }

    private static synchronized Bitmap getKurumiSticker(Context context) {
        if (kurumiSticker == null) {
            final BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            kurumiSticker = BitmapFactory.decodeResource(context.getResources(), R.drawable.alkugram_card_kurumi, options);
        }
        return kurumiSticker;
    }
}
