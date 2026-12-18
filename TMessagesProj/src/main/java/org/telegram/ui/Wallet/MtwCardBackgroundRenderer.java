package org.telegram.ui.Wallet;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LruCache;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MyTonWallet's card background, drawn from a {@link MtwCardBackgroundSeed} with Canvas the way their
 * SwiftUI generator draws it: background (radial gradient through an affine transform, or metal),
 * texture paths, blurred color spots, the text-contrast overlay, the premium highlight, and the
 * border shine. Renders in the generator's 400 x 232 space; results are cached.
 */
public final class MtwCardBackgroundRenderer {

    private static final String STANDARD_TYPE = "🍀 Standard";
    private static final String GOLD = "⚜️ Gold";
    private static final String BLACK = "🗝 Black";
    private static final String PLATINUM = "💍 Platinum";
    private static final String SILVER = "🪙 Silver";

    private static final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private static final HashMap<String, Double> contrastCache = new HashMap<>();

    private MtwCardBackgroundRenderer() {
    }

    /** The complete card face (background + shine) at {@code scale} x 400 x 232 pixels. */
    public static synchronized Bitmap image(MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library, float scale, boolean showContrast) {
        final String key = seed.cardId + ":" + scale + ":" + showContrast;
        Bitmap bitmap = images.get(key);
        if (bitmap != null && !bitmap.isRecycled()) {
            return bitmap;
        }
        final double opacity = showContrast && seed.isStandard() ? contrastOpacity(seed, library) : 0;
        bitmap = Bitmap.createBitmap(Math.round(MtwCardBackgroundLibrary.WIDTH * scale), Math.round(MtwCardBackgroundLibrary.HEIGHT * scale), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        drawArtwork(canvas, seed, library, opacity, showContrast);
        drawShine(canvas, seed, library);
        images.put(key, bitmap);
        return bitmap;
    }

    // region Artwork

    private static void drawArtwork(Canvas canvas, MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library, double contrastOpacity, boolean showContrast) {
        drawBackground(canvas, seed, library);
        drawTexture(canvas, seed, library);
        drawSpots(canvas, seed, library);
        if (showContrast && seed.isStandard()) {
            drawContrast(canvas, seed, contrastOpacity);
        }
        if (!seed.isStandard()) {
            drawPremiumHighlight(canvas, seed);
        }
    }

    private static void drawBackground(Canvas canvas, MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library) {
        final String type = seed.get("Card Type");
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect = new RectF(0, 0, MtwCardBackgroundLibrary.WIDTH, MtwCardBackgroundLibrary.HEIGHT);
        if (seed.isStandard()) {
            final MtwCardBackgroundLibrary.Background background = library.backgrounds.get(seed.get("Background"));
            if (background != null && background.transform != null && background.stopColors != null) {
                fillRadial(canvas, rect, background.transform, background.stopColors, background.stopLocations, paint);
            } else {
                // "Glass" has no gradient; the generator paints it white.
                paint.setColor(MtwCardBackgroundLibrary.parseColor(background != null && background.fill != null ? background.fill : "#FFFFFF"));
                canvas.drawRect(rect, paint);
            }
        } else if (GOLD.equals(type)) {
            paint.setShader(new LinearGradient(220, 0, 220, 232, 0xffc4842b, 0xffffde5e, Shader.TileMode.CLAMP));
            canvas.drawRect(rect, paint);
        } else {
            paint.setColor(BLACK.equals(type) ? 0xff000000 : PLATINUM.equals(type) ? 0xff393a3f : 0xffc4c3c5);
            canvas.drawRect(rect, paint);
            if (BLACK.equals(type) || PLATINUM.equals(type)) {
                final boolean black = BLACK.equals(type);
                final Path ellipse = new Path();
                ellipse.addOval(new RectF(black ? -249 : -274, black ? 220 : 249, (black ? -249 : -274) + 559, (black ? 220 : 249) + 272), Path.Direction.CW);
                fillBlurred(canvas, ellipse, black ? 0xff484d68 : 0xff010627, null, 129.5f);
            }
        }
    }

    private static void drawTexture(Canvas canvas, MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library) {
        final String name = seed.get("Texture Type");
        final List<Path> paths = library.textures.get(name);
        final RectF bounds = library.textureBounds.get(name);
        if (!seed.hasTexture() || paths == null || bounds == null) {
            return;
        }
        double size;
        try {
            size = Double.parseDouble(seed.get("Texture Size"));
        } catch (NumberFormatException e) {
            size = 900;
        }
        final float scale = (float) (size / 900.0);
        final float rotationDegrees = -(float) number(seed.get("Texture Rotation"));
        final float shiftX = (float) (number(seed.get("Texture Position X")) / 100.0);
        final float shiftY = (float) (number(seed.get("Texture Position Y")) / 100.0);
        final float x = shiftX * (MtwCardBackgroundLibrary.WIDTH - bounds.width() * scale) - bounds.left * scale;
        final float y = shiftY * (MtwCardBackgroundLibrary.HEIGHT - bounds.height() * scale) - bounds.top * scale;
        final String type = seed.get("Card Type");
        String hex;
        if (seed.isStandard()) {
            final Map<String, String> textureColors = library.colors.get("Texture Color");
            hex = textureColors != null ? textureColors.get(seed.get("Texture Color")) : null;
            if (hex == null) {
                hex = "#FFFFFF";
            }
        } else {
            hex = PLATINUM.equals(type) ? "#000006" : "#FFFFFF";
        }
        final int[] colors = MtwCardBackgroundLibrary.parseColors(hex);
        final boolean filled = "Desert".equals(name) || "Moderate".equals(name);

        // Gold's opacity applies to the whole group, including where paths overlap.
        final int save = GOLD.equals(type) ? canvas.saveLayerAlpha(null, Math.round(0.75f * 255)) : canvas.save();
        canvas.translate(x + bounds.centerX() * scale, y + bounds.centerY() * scale);
        canvas.rotate(rotationDegrees);
        canvas.scale(scale, scale);
        canvas.translate(-bounds.centerX(), -bounds.centerY());
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (filled) {
            paint.setStyle(Paint.Style.FILL);
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.5f);
            paint.setStrokeMiter(10f);
        }
        final RectF box = new RectF();
        for (Path path : paths) {
            if (colors.length == 1) {
                paint.setShader(null);
                paint.setColor(colors[0]);
            } else {
                // SVG objectBoundingBox gradients are local to each path, not the group.
                MtwCardBackgroundLibrary.tightBounds(path, box);
                paint.setColor(Color.BLACK);
                paint.setShader(new LinearGradient(box.centerX(), box.top, box.centerX(), box.bottom, colors, null, Shader.TileMode.CLAMP));
            }
            canvas.drawPath(path, paint);
        }
        canvas.restoreToCount(save);
    }

    private static void drawSpots(Canvas canvas, MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library) {
        if (!seed.isStandard()) {
            return;
        }
        for (String ordinal : new String[]{"First", "Second", "Third"}) {
            final String key = ordinal + " Spot";
            final String position = seed.get(key + " Position");
            final Map<String, String> spotColors = library.colors.get(key + " Color");
            final String hex = spotColors != null ? spotColors.get(seed.get(key + " Color")) : null;
            final Map<String, MtwCardBackgroundLibrary.Spot> positions = library.spots.get(key);
            final MtwCardBackgroundLibrary.Spot spot = positions != null ? positions.get(position) : null;
            if (hex == null || spot == null) {
                continue;
            }
            final int[] colors = MtwCardBackgroundLibrary.parseColors(hex);
            final Shader shader = colors.length == 1 ? null : new LinearGradient(134.545f, 219.305f, 425.876f, 219.305f, colors, null, Shader.TileMode.CLAMP);
            final int save = canvas.save();
            canvas.clipRect((float) spot.filter[0], (float) spot.filter[1], (float) (spot.filter[0] + spot.filter[2]), (float) (spot.filter[1] + spot.filter[3]));
            fillBlurred(canvas, spot.path, colors[0], shader, 40f);
            canvas.restoreToCount(save);
        }
    }

    private static void drawPremiumHighlight(Canvas canvas, MtwCardBackgroundSeed seed) {
        final boolean black = BLACK.equals(seed.get("Card Type"));
        final int save = canvas.save();
        if (black) {
            canvas.clipRect(116, -119, 116 + 372.769f, -119 + 242);
        } else {
            canvas.clipRect(111, -103, 111 + 306, -103 + 206);
        }
        final Path ellipse = new Path();
        final float left = black ? 220 : 194;
        final float top = black ? -15 : -11;
        ellipse.addOval(new RectF(left, top, left + 164.77f, top + 34), Path.Direction.CW);
        fillBlurred(canvas, ellipse, 0xfff8f8f8, null, black ? 52f : 45f);
        canvas.restoreToCount(save);
    }

    private static void drawContrast(Canvas canvas, MtwCardBackgroundSeed seed, double opacity) {
        final int color = "Dark".equals(seed.get("Text")) ? Color.WHITE : Color.BLACK;
        final int rgb = color & 0x00ffffff;
        final int[] colors = {color, 0xcc000000 | rgb, 0x80000000 | rgb, 0x33000000 | rgb, rgb};
        final float[] stops = {0f, 0.25f, 0.5f, 0.75f, 1f};
        final double[] transform = {0, 158, -269.69, 0, 200, 116};
        final RectF rect = new RectF(0, 0, MtwCardBackgroundLibrary.WIDTH, MtwCardBackgroundLibrary.HEIGHT);
        final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
        overlay.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.OVERLAY));
        overlay.setAlpha((int) Math.round(opacity * 255));
        fillRadial(canvas, rect, transform, colors, stops, overlay);
        final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
        base.setAlpha(Math.round(0.16f * 255));
        fillRadial(canvas, rect, transform, colors, stops, base);
    }

    // endregion

    /** The card border: a gradient stroke and a radial glint (or the radioactive green). */
    private static void drawShine(Canvas canvas, MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library) {
        final String type = seed.get("Card Type");
        final boolean black = BLACK.equals(type);
        final float width = black ? 3f : 2f;
        final Path ring = new Path();
        final RectF outer = new RectF(width / 2f, width / 2f, MtwCardBackgroundLibrary.WIDTH - width / 2f, MtwCardBackgroundLibrary.HEIGHT - width / 2f);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        ring.addRoundRect(outer, 28f - width / 2f, 28f - width / 2f, Path.Direction.CW);
        final Path border = new Path();
        paint.getFillPath(ring, border);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(0);

        if ("Radioactive".equals(seed.get("Shine")) && seed.isStandard()) {
            paint.setColor(0xff97ff9b);
            canvas.drawPath(border, paint);
            return;
        }
        final int[] colors;
        switch (type) {
            case BLACK:
                colors = new int[]{0x0fffffff, 0x1fffffff};
                break;
            case PLATINUM:
                colors = new int[]{0xff77777f, 0xffffffff};
                break;
            case GOLD:
                colors = new int[]{0xff4c3403, 0xffb07d1d};
                break;
            case SILVER:
                colors = new int[]{0xff272727, 0xff989898};
                break;
            default:
                colors = new int[]{0x808c94b0, 0xd9babcc2};
                break;
        }
        final boolean standard = seed.isStandard();
        final float startX = standard ? 247.799f : black ? 247.583f : 247.345f;
        final float startY = standard ? 22.2918f : black ? 22.994f : 23.796f;
        final float endX = standard ? 183.074f : black ? 183.192f : 183.326f;
        final float endY = standard ? 44.6986f : black ? 45.351f : 46.105f;
        paint.setShader(new LinearGradient(startX, startY, endX, endY, colors, null, Shader.TileMode.CLAMP));
        paint.setAlpha(standard ? 255 : black ? 255 : Math.round(0.4f * 255));
        canvas.drawPath(border, paint);
        paint.setAlpha(255);

        double[] transform = standard ? library.shines.get(seed.get("Shine")) : null;
        if (transform == null) {
            transform = standard ? new double[]{200, 0, 0, 66.9519, 0, 116.438}
                : black ? new double[]{-95.9282, 115.565, -115.144, -96.2785, 295.928, 0.869}
                : new double[]{-95.4486, 114.568, -41.6302, -31.7413, 295.448, 1.861};
        }
        fillRadialPath(canvas, border, transform, new int[]{0xffffffff, 0x00ffffff}, null, new Paint(Paint.ANTI_ALIAS_FLAG));
    }

    // region Drawing helpers

    /** Fills {@code rect} with a unit radial gradient mapped through the affine {@code transform} (a, b, c, d, tx, ty). */
    private static void fillRadial(Canvas canvas, RectF rect, double[] transform, int[] colors, float[] stops, Paint paint) {
        final Path path = new Path();
        path.addRect(rect, Path.Direction.CW);
        fillRadialPath(canvas, path, transform, colors, stops, paint);
    }

    private static void fillRadialPath(Canvas canvas, Path path, double[] transform, int[] colors, float[] stops, Paint paint) {
        final RadialGradient gradient = new RadialGradient(0, 0, 1, colors, stops, Shader.TileMode.CLAMP);
        final Matrix matrix = new Matrix();
        matrix.setValues(new float[]{(float) transform[0], (float) transform[2], (float) transform[4], (float) transform[1], (float) transform[3], (float) transform[5], 0, 0, 1});
        gradient.setLocalMatrix(matrix);
        paint.setShader(gradient);
        canvas.drawPath(path, paint);
        paint.setShader(null);
    }

    /** Fills {@code path} blurred like SwiftUI's {@code .blur(radius:)} (a Gaussian with that standard deviation). */
    private static void fillBlurred(Canvas canvas, Path path, int color, Shader shader, float sigma) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setShader(shader);
        paint.setMaskFilter(new BlurMaskFilter(Math.max(0.1f, (sigma - 0.5f) / 0.57735f), BlurMaskFilter.Blur.NORMAL));
        canvas.drawPath(path, paint);
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text.replace("%", "").replace("°", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // endregion

    /**
     * Opacity of the contrast overlay that makes the balance readable: the text area of the plain
     * artwork is averaged, then the overlay is solved for a 4.5:1 contrast (MyTonWallet contrastOverlay.ts).
     */
    private static double contrastOpacity(MtwCardBackgroundSeed seed, MtwCardBackgroundLibrary library) {
        final Double cached = contrastCache.get(seed.cardId);
        if (cached != null) {
            return cached;
        }
        if (!seed.isStandard()) {
            return 0;
        }
        final Bitmap bitmap = Bitmap.createBitmap(400, 232, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        drawArtwork(canvas, seed, library, 0, false);
        final int[] pixels = new int[252 * 60];
        bitmap.getPixels(pixels, 0, 252, 74, 68, 252, 60);
        bitmap.recycle();
        double red = 0;
        double green = 0;
        double blue = 0;
        for (int pixel : pixels) {
            red += Color.red(pixel);
            green += Color.green(pixel);
            blue += Color.blue(pixel);
        }
        final double count = 252.0 * 60.0 * 255.0;
        final double[] mean = {red / count, green / count, blue / count};
        final boolean dark = "Dark".equals(seed.get("Text"));
        final double[] text = dark ? new double[]{47 / 255.0, 50 / 255.0, 65 / 255.0} : new double[]{1, 1, 1};
        final double overlay = dark ? 1.0 : 0.0;
        final double[] base = new double[3];
        final double[] blended = new double[3];
        for (int i = 0; i < 3; i++) {
            base[i] = mean[i] * 0.84 + overlay * 0.16;
            blended[i] = base[i] < 0.5 ? 2 * base[i] * overlay : 1 - 2 * (1 - base[i]) * (1 - overlay);
        }
        final double textLuminance = luminance(text);
        double result;
        if (contrast(base, blended, 0, textLuminance) >= 4.5) {
            result = 0;
        } else if (contrast(base, blended, 1, textLuminance) < 4.5) {
            result = 1;
        } else {
            double low = 0;
            double high = 1;
            for (int i = 0; i < 24; i++) {
                final double mid = (low + high) / 2;
                if (contrast(base, blended, mid, textLuminance) >= 4.5) {
                    high = mid;
                } else {
                    low = mid;
                }
            }
            result = high;
        }
        if (contrastCache.size() >= 256) {
            contrastCache.clear();
        }
        contrastCache.put(seed.cardId, result);
        return result;
    }

    private static double contrast(double[] base, double[] blended, double opacity, double textLuminance) {
        final double[] mixed = new double[3];
        for (int i = 0; i < 3; i++) {
            mixed[i] = base[i] * (1 - opacity) + blended[i] * opacity;
        }
        final double a = luminance(mixed);
        return (Math.max(a, textLuminance) + 0.05) / (Math.min(a, textLuminance) + 0.05);
    }

    private static double luminance(double[] rgb) {
        final double[] linear = new double[3];
        for (int i = 0; i < 3; i++) {
            linear[i] = rgb[i] <= 0.04045 ? rgb[i] / 12.92 : Math.pow((rgb[i] + 0.055) / 1.055, 2.4);
        }
        return linear[0] * 0.2126 + linear[1] * 0.7152 + linear[2] * 0.0722;
    }
}
